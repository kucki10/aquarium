package ch.kidsaquarium.scanner.data

import android.graphics.Bitmap
import android.util.Base64
import ch.kidsaquarium.scanner.imaging.AnimalType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

/**
 * REST client for the aquarium server (SPEC.md section 3).
 * All calls run on Dispatchers.IO.
 */
class ApiClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    /**
     * GET /api/info — succeeds only when the server answers with app == "kids-aquarium".
     * Returns the server display name.
     */
    suspend fun checkInfo(baseUrl: String): KtResult<String> = withContext(Dispatchers.IO) {
        runCatching {
            val url = normalize(baseUrl) ?: error("Invalid URL")
            val req = Request.Builder().url("$url/api/info").get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val body = JSONObject(resp.body?.string() ?: "")
                if (body.optString("app") != "kids-aquarium") error("Not a Kids Aquarium server")
                body.optString("name", "Aquarium")
            }
        }.toKtResult()
    }

    /** POST /api/animals with {type, name, image: base64 PNG}. Returns the new animal id. */
    suspend fun sendAnimal(baseUrl: String, type: AnimalType, name: String, bitmap: Bitmap): KtResult<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = normalize(baseUrl) ?: error("Invalid URL")
                val png = ByteArrayOutputStream().also {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                }.toByteArray()
                val payload = JSONObject().apply {
                    put("type", type.id)
                    if (name.isNotBlank()) put("name", name)
                    put("image", Base64.encodeToString(png, Base64.NO_WRAP))
                }
                val req = Request.Builder()
                    .url("$url/api/animals")
                    .post(payload.toString().toRequestBody(jsonType))
                    .build()
                client.newCall(req).execute().use { resp ->
                    val text = resp.body?.string() ?: ""
                    if (resp.code != 201 && !resp.isSuccessful) {
                        val err = runCatching { JSONObject(text).optString("error") }.getOrNull()
                        error(if (err.isNullOrBlank()) "HTTP ${resp.code}" else err)
                    }
                    runCatching { JSONObject(text).optString("id") }.getOrDefault("")
                }
            }.toKtResult()
        }

    companion object {
        /** Accepts "192.168.1.23:4000" or full http(s) URLs; returns a normalized base URL. */
        fun normalize(input: String): String? {
            var s = input.trim().trimEnd('/')
            if (s.isEmpty()) return null
            if (!s.startsWith("http://") && !s.startsWith("https://")) s = "http://$s"
            return if (s.toHttpUrlOrNull() != null) s else null
        }
    }
}

/** Tiny Result wrapper so UI code doesn't juggle exceptions. */
sealed class KtResult<out T> {
    data class Ok<T>(val value: T) : KtResult<T>()
    data class Err(val message: String) : KtResult<Nothing>()
}

private fun <T> Result<T>.toKtResult(): KtResult<T> = fold(
    onSuccess = { KtResult.Ok(it) },
    onFailure = { KtResult.Err(it.message ?: it.javaClass.simpleName) },
)

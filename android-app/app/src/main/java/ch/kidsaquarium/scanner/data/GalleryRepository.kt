package ch.kidsaquarium.scanner.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import ch.kidsaquarium.scanner.imaging.AnimalType
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

data class GalleryItem(
    val id: String,
    val type: AnimalType,
    val name: String,
    val createdAt: String,
)

/**
 * Stores scans as filesDir/gallery/<uuid>.png plus a gallery.json index
 * with {id, type, name, createdAt}.
 */
class GalleryRepository(context: Context) {

    private val dir = File(context.filesDir, "gallery").apply { mkdirs() }
    private val indexFile = File(dir, "gallery.json")

    @Synchronized
    fun list(): List<GalleryItem> {
        if (!indexFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(indexFile.readText())
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.getJSONObject(i)
                val type = AnimalType.fromId(o.optString("type")) ?: return@mapNotNull null
                GalleryItem(
                    id = o.getString("id"),
                    type = type,
                    name = o.optString("name", ""),
                    createdAt = o.optString("createdAt", ""),
                )
            }.reversed() // newest first
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun add(bitmap: Bitmap, type: AnimalType, name: String): GalleryItem {
        val id = UUID.randomUUID().toString()
        imageFile(id).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }

        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date())
        val item = GalleryItem(id, type, name, iso)

        val arr = if (indexFile.exists()) try { JSONArray(indexFile.readText()) } catch (_: Exception) { JSONArray() } else JSONArray()
        arr.put(JSONObject().apply {
            put("id", item.id)
            put("type", item.type.id)
            put("name", item.name)
            put("createdAt", item.createdAt)
        })
        indexFile.writeText(arr.toString())
        return item
    }

    @Synchronized
    fun delete(id: String) {
        imageFile(id).delete()
        if (!indexFile.exists()) return
        val arr = try { JSONArray(indexFile.readText()) } catch (_: Exception) { return }
        val out = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.optString("id") != id) out.put(o)
        }
        indexFile.writeText(out.toString())
    }

    fun imageFile(id: String): File = File(dir, "$id.png")

    fun loadBitmap(id: String): Bitmap? {
        val f = imageFile(id)
        if (!f.exists()) return null
        return BitmapFactory.decodeFile(f.absolutePath)
    }
}

package ch.kidsaquarium.scanner.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import ch.kidsaquarium.scanner.imaging.AnimalType
import ch.kidsaquarium.scanner.imaging.ScanPipeline
import ch.kidsaquarium.scanner.imaging.Warp
import java.io.InputStream
import kotlin.math.max

/**
 * Android glue around the pure-Kotlin [ScanPipeline]: decodes the photo
 * (bounded to ~2000 px long edge to keep memory sane), applies the EXIF
 * rotation, hands an ARGB IntArray to the shared pipeline, and wraps the
 * result in a Bitmap. Everything that can differ between devices is logged
 * under the [TAG] tag so logcat tells the whole story.
 *
 * Note: no Canvas/Matrix drawing is involved anywhere — the perspective warp
 * runs in shared Kotlin code (software Canvas handles perspective matrices
 * unreliably on real devices; that bug class is gone for good).
 */
class ScanProcessor(private val context: Context) {

    sealed class Result {
        data class Success(val bitmap: Bitmap, val detectedType: AnimalType?) : Result()
        data class Failure(val message: String) : Result()
    }

    companion object {
        const val TAG = "KidsAquarium"
        const val MARKER_FAIL_MESSAGE =
            "Couldn't find the 4 corners — flatten the paper and make sure all 4 black squares are visible.\n" +
                "Alle 4 schwarzen Ecken müssen sichtbar sein!"
        private const val DECODE_LONG_EDGE = 2000
    }

    fun process(uri: Uri): Result {
        val t0 = SystemClock.elapsedRealtime()
        return try {
            val decoded = decodeUpright(uri)
            if (decoded == null) {
                Log.e(TAG, "still: decode FAILED for $uri")
                return Result.Failure("Couldn't read the photo. / Foto konnte nicht gelesen werden.")
            }
            Log.i(
                TAG,
                "still: decoded $uri -> ${decoded.width}x${decoded.height} " +
                    "(sampleSize=${decoded.sampleSize}, exifRotation=${decoded.rotationDegrees}°) " +
                    "in ${SystemClock.elapsedRealtime() - t0}ms"
            )

            when (val out = ScanPipeline.process(decoded.pixels, decoded.width, decoded.height) { Log.i(TAG, it) }) {
                is ScanPipeline.Outcome.Ok -> {
                    val bitmap = Bitmap.createBitmap(out.width, out.height, Bitmap.Config.ARGB_8888)
                    bitmap.setPixels(out.pixels, 0, out.width, 0, 0, out.width, out.height)
                    Log.i(
                        TAG,
                        "still: SUCCESS ${out.width}x${out.height} type=${out.detectedType?.id} " +
                            "total=${SystemClock.elapsedRealtime() - t0}ms"
                    )
                    Result.Success(bitmap, out.detectedType)
                }
                is ScanPipeline.Outcome.NoMarkers -> {
                    Log.w(
                        TAG,
                        "still: FAILED at marker detection — candidates=${out.detection.candidateCount} " +
                            "bestScore=${"%.3f".format(out.detection.bestScore)}"
                    )
                    Result.Failure(MARKER_FAIL_MESSAGE)
                }
                ScanPipeline.Outcome.Empty -> {
                    Log.w(TAG, "still: FAILED — warp/white removal left nothing to cut out")
                    Result.Failure("Nothing to cut out — is the drawing coloured in? / Nichts gefunden!")
                }
            }
        } catch (t: Throwable) { // Throwable: also catch OutOfMemoryError instead of looping blind
            Log.e(TAG, "still: pipeline CRASHED after ${SystemClock.elapsedRealtime() - t0}ms", t)
            Result.Failure("Oops: ${t.message ?: t.javaClass.simpleName}")
        }
    }

    private class Decoded(
        val pixels: IntArray,
        val width: Int,
        val height: Int,
        val sampleSize: Int,
        val rotationDegrees: Int,
    )

    /**
     * Decode a content Uri to an upright ARGB buffer at most ~2000 px on the
     * long edge. EXIF rotation is applied in pure Kotlin (Warp.rotate) — no
     * Bitmap/Canvas transforms involved.
     */
    private fun decodeUpright(uri: Uri): Decoded? {
        fun open(): InputStream? = context.contentResolver.openInputStream(uri)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // decodeStream returns null by design when inJustDecodeBounds is set —
        // only the stream-open failure matters here; bad data leaves outWidth <= 0
        (open() ?: return null).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= DECODE_LONG_EDGE) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = open()?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        if (bitmap.config != Bitmap.Config.ARGB_8888) {
            Log.w(TAG, "still: decoder returned config=${bitmap.config}; getPixels converts to ARGB ints")
        }

        val w = bitmap.width
        val h = bitmap.height
        val px = IntArray(w * h)
        bitmap.getPixels(px, 0, w, 0, 0, w, h) // yields ARGB ints regardless of the backing config
        bitmap.recycle()

        val orientation = try {
            open()?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        } catch (e: Exception) {
            Log.w(TAG, "still: EXIF read failed, assuming no rotation", e)
            null
        } ?: ExifInterface.ORIENTATION_NORMAL

        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
        val (upright, uw, uh) = Warp.rotate(px, w, h, degrees)
        return Decoded(upright, uw, uh, sample, degrees)
    }
}

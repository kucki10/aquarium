package ch.kidsaquarium.scanner.scan

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import ch.kidsaquarium.scanner.imaging.MarkerDetection
import ch.kidsaquarium.scanner.imaging.Warp
import kotlin.math.max

/** One live frame's detection outcome, in upright (display) orientation. */
class LiveScanFeedback(
    /** Marker quad (TL, TR, BL, BR) when the template was found, else null. */
    val corners: List<MarkerDetection.PointD>?,
    /** Number of square-ish dark blobs seen (rough "something is there" hint). */
    val candidateCount: Int,
    val width: Int,
    val height: Int,
)

/**
 * CameraX ImageAnalysis analyzer: runs marker detection on the (subsampled) YUV
 * Y plane of every delivered frame. Used with STRATEGY_KEEP_ONLY_LATEST and a
 * single-thread executor, so frames arriving while one is being analyzed are
 * dropped automatically; a minimum interval throttles it further.
 *
 * [onResult] is invoked on the analysis thread — marshal to the main thread
 * in the caller.
 */
class LiveMarkerAnalyzer(
    private val onResult: (LiveScanFeedback) -> Unit,
) : ImageAnalysis.Analyzer {

    /** Set to false to skip analysis (e.g. while capturing/processing). */
    @Volatile
    var enabled = true

    private var lastAnalysisAt = 0L

    override fun analyze(image: ImageProxy) {
        image.use { img ->
            if (!enabled) return
            val now = System.nanoTime() / 1_000_000
            if (now - lastAnalysisAt < MIN_INTERVAL_MS) return
            lastAnalysisAt = now

            val (gray, w, h) = extractGray(img)
            val (upright, uw, uh) = Warp.rotate(gray, w, h, img.imageInfo.rotationDegrees)
            val result = MarkerDetection.detectMarkersGray(upright, uw, uh)
            onResult(LiveScanFeedback(result.corners, result.candidateCount, uw, uh))
        }
    }

    /** Subsample the Y plane to at most ~[targetLongEdge] px on the long edge. */
    private fun extractGray(img: ImageProxy, targetLongEdge: Int = 700): Triple<IntArray, Int, Int> {
        val plane = img.planes[0]
        val buf = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val step = max(1, (max(img.width, img.height) + targetLongEdge - 1) / targetLongEdge)
        val w = img.width / step
        val h = img.height / step
        val out = IntArray(w * h)
        val limit = buf.limit()
        var i = 0
        for (y in 0 until h) {
            val rowBase = y * step * rowStride
            for (x in 0 until w) {
                val idx = rowBase + x * step * pixelStride
                out[i++] = if (idx < limit) buf.get(idx).toInt() and 0xFF else 255
            }
        }
        return Triple(out, w, h)
    }

    private companion object {
        const val MIN_INTERVAL_MS = 80L
    }
}

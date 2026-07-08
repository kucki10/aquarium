package ch.kidsaquarium.scanner.imaging

import kotlin.math.max

/**
 * The COMPLETE still-photo pipeline (SPEC.md section 2) as one pure-Kotlin
 * orchestrator: downscale for detection -> marker quad -> perspective warp ->
 * type-ID -> border erase -> white removal -> speck cleanup -> autocrop.
 *
 * Runs identically on Android (ScanProcessor) and in JVM regression tests —
 * the Android side only decodes/rotates the photo and wraps the result in a
 * Bitmap. [log] receives per-stage diagnostics.
 */
object ScanPipeline {

    private const val DETECT_LONG_EDGE = 1000

    sealed class Outcome {
        data class Ok(
            val pixels: IntArray,
            val width: Int,
            val height: Int,
            val detectedType: AnimalType?,
        ) : Outcome()

        /** Marker quad not found; [detection] carries candidate count + score. */
        data class NoMarkers(val detection: MarkerDetection.Result) : Outcome()

        /** Warp/white removal left nothing to cut out. */
        data object Empty : Outcome()
    }

    fun process(photo: IntArray, width: Int, height: Int, log: (String) -> Unit = {}): Outcome {
        val t0 = System.nanoTime()
        fun ms() = (System.nanoTime() - t0) / 1_000_000

        // 1. Downscale for detection (~1000 px long edge).
        val factor = max(1, max(width, height) / DETECT_LONG_EDGE)
        val (det, dw, dh) = Warp.boxDownscale(photo, width, height, factor)
        log("pipeline: input ${width}x$height, detecting on ${dw}x$dh (factor $factor)")

        // 2. Marker quad.
        val detection = MarkerDetection.detectMarkers(det, dw, dh)
        log(
            "pipeline: candidates=${detection.candidateCount} " +
                "bestScore=${"%.3f".format(detection.bestScore)} corners=${detection.corners} (${ms()}ms)"
        )
        val corners = detection.corners ?: return Outcome.NoMarkers(detection)

        // 3. Scale corners back to full resolution (+ half-pixel of the box filter).
        val offset = (factor - 1) / 2.0
        val srcCorners = corners.map {
            MarkerDetection.PointD(it.x * factor + offset, it.y * factor + offset)
        }

        // 4. Perspective warp to the 1068x1590 template rect.
        val ww = TemplateSpec.WARP_WIDTH
        val wh = TemplateSpec.WARP_HEIGHT
        val warped = Warp.warpToTemplate(photo, width, height, srcCorners)
        log("pipeline: warped to ${ww}x$wh (${ms()}ms)")

        // 5. Neutralise the camera colour cast: sample the actual paper colour and
        //    white-balance the warp against it, so paper is removable (and crayon
        //    colours true) regardless of the lighting. Then white point + type ID.
        val border = TemplateSpec.ERASE_BORDER_PX
        val field = WhiteRemoval.estimatePaperField(warped, ww, wh, border)
        val balanced = WhiteRemoval.whiteBalanceField(warped, ww, wh, border, field)
        val refineGains = if (balanced) WhiteRemoval.refineBalance(warped) else null
        log(
            "pipeline: paperField top=(${field.first().joinToString(",")}) " +
                "bottom=(${field.last().joinToString(",")}) " +
                (if (balanced) "white-balanced" else "whiteBalance SKIPPED (sample too dark to be paper)") +
                (refineGains?.let { g -> ", refine=(${"%.2f".format(g[0])},${"%.2f".format(g[1])},${"%.2f".format(g[2])})" }
                    ?: ", refine skipped")
        )
        val whitePoint = WhiteRemoval.estimateWhitePoint(warped, ww, wh, border)
        val type = TypeId.detectType(warped, ww, wh, whitePoint)
        log("pipeline: whitePoint=$whitePoint detectedType=${type?.id}")

        // 6. Erase border, remove paper, drop specks, autocrop.
        WhiteRemoval.eraseBorder(warped, ww, wh, border)
        WhiteRemoval.removeWhite(warped, ww, wh, whitePoint)
        Cleanup.removeSpecks(warped, ww, wh)
        val crop = Cleanup.autocrop(warped, ww, wh)
        if (crop == null) {
            log("pipeline: autocrop found no opaque pixels — result empty (${ms()}ms)")
            return Outcome.Empty
        }
        log("pipeline: done, crop ${crop.width}x${crop.height} (${ms()}ms)")
        return Outcome.Ok(crop.pixels, crop.width, crop.height, type)
    }
}

package ch.kidsaquarium.scanner.imaging

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Finds the 4 black corner markers of the template in a (downscaled) photo.
 * Pure Kotlin — operates on IntArray buffers. See SPEC.md section 2, step 2.
 *
 * Strategy (robust against real-world clutter: several sheets on the table,
 * keyboards, sticky notes, the sheet filling only ~half the frame):
 *  1. Adaptive local threshold (integral-image local mean) -> "dark" mask.
 *  2. Collect ALL square-ish dark blobs in the whole frame as candidates.
 *  3. Enumerate 4-candidate combinations and score each as a possible marker
 *     quad using the known template geometry (marker side ~6.7% of the crop
 *     rect width, crop rect aspect 265/178, similar marker sizes, convexity),
 *     with bonuses for larger and more centered quads (prefers the sheet the
 *     user is aiming at over a neighbouring sheet at the frame edge).
 *  4. Return the best quad above a minimal score, or null.
 */
object MarkerDetection {

    data class PointD(val x: Double, val y: Double)

    /**
     * [corners] are the marker centers in TL, TR, BL, BR order, or null when no
     * plausible quad was found. [candidateCount] is the number of square-ish
     * dark blobs that were considered (live-feedback hint); [bestScore] is the
     * winning quad's score, 0.0 when nothing beat the minimum (diagnostics).
     */
    data class Result(
        val corners: List<PointD>?,
        val candidateCount: Int = 0,
        val bestScore: Double = 0.0,
    )

    // Template geometry (SPEC.md): marker side 12 mm, crop rect 178 x 265 mm.
    private const val MARKER_RATIO_IDEAL = 12.0 / 178.0   // ~0.0674 of quad width
    private const val MARKER_RATIO_MIN = 0.03
    private const val MARKER_RATIO_MAX = 0.14
    private const val QUAD_ASPECT_IDEAL = 265.0 / 178.0   // ~1.489
    private const val QUAD_ASPECT_MIN = 0.9
    private const val QUAD_ASPECT_MAX = 2.3
    private const val OPPOSITE_SIDE_RATIO_MAX = 1.8
    private const val MARKER_SIZE_RATIO_MAX = 2.5
    private const val MAX_CANDIDATES = 15
    private const val MIN_QUAD_SCORE = 0.3

    /**
     * Detect the four markers. [pixels] is the full ARGB buffer of a photo that
     * has been downscaled to roughly 1000 px on the long edge.
     */
    fun detectMarkers(pixels: IntArray, width: Int, height: Int): Result =
        detectMarkersGray(Pixels.toGray(pixels), width, height)

    /**
     * Same, but on a 0..255 grayscale plane (used directly by the live camera
     * analyzer, which feeds the YUV Y plane).
     */
    fun detectMarkersGray(gray: IntArray, width: Int, height: Int): Result {
        val dark = adaptiveThreshold(gray, width, height)
        val candidates = findCandidates(dark, width, height)
        if (candidates.size < 4) return Result(null, candidates.size)
        val (quad, score) = bestQuad(candidates, width, height) ?: return Result(null, candidates.size)
        // quad is TL, TR, BR, BL -> result contract is TL, TR, BL, BR
        return Result(
            listOf(
                PointD(quad[0].cx, quad[0].cy),
                PointD(quad[1].cx, quad[1].cy),
                PointD(quad[3].cx, quad[3].cy),
                PointD(quad[2].cx, quad[2].cy),
            ),
            candidates.size,
            score,
        )
    }

    /**
     * Adaptive local-mean threshold via an integral image: a pixel is "dark" when
     * it is more than [offsetPercent]% below the mean of a window of roughly
     * 1/8 of the smaller image dimension around it. Robust against brightness
     * gradients and soft shadows; uniform areas (paper, table) stay "light".
     */
    internal fun adaptiveThreshold(
        gray: IntArray,
        width: Int,
        height: Int,
        windowFraction: Double = 1.0 / 8.0,
        offsetPercent: Int = 13,
    ): BooleanArray {
        val win = (min(width, height) * windowFraction).toInt().coerceAtLeast(15)
        val half = win / 2
        val iw = width + 1

        // Summed-area table, (width+1) x (height+1).
        val integral = LongArray(iw * (height + 1))
        for (y in 1..height) {
            var rowSum = 0L
            val srcBase = (y - 1) * width
            val dstBase = y * iw
            val prevBase = (y - 1) * iw
            for (x in 1..width) {
                rowSum += gray[srcBase + x - 1]
                integral[dstBase + x] = integral[prevBase + x] + rowSum
            }
        }

        val keep = (100 - offsetPercent).toLong()
        val dark = BooleanArray(width * height)
        for (y in 0 until height) {
            val y0 = max(0, y - half)
            val y1 = min(height, y + half + 1)
            val rowBase = y * width
            val iy0 = y0 * iw
            val iy1 = y1 * iw
            for (x in 0 until width) {
                val x0 = max(0, x - half)
                val x1 = min(width, x + half + 1)
                val area = ((x1 - x0) * (y1 - y0)).toLong()
                val sum = integral[iy1 + x1] - integral[iy0 + x1] - integral[iy1 + x0] + integral[iy0 + x0]
                // gray < mean * (1 - offset)  <=>  gray * area * 100 < sum * (100 - offset)
                dark[rowBase + x] = gray[rowBase + x].toLong() * area * 100L < sum * keep
            }
        }
        return dark
    }

    /** A square-ish dark blob: centroid, mean bbox side, pixel area, rank score. */
    internal data class Candidate(
        val cx: Double,
        val cy: Double,
        val side: Double,
        val area: Int,
        val rank: Double,
    )

    /**
     * All dark connected blobs in the frame that could be a marker viewed in
     * perspective: aspect 0.5–2.0, fill >= 0.5, side ~0.5–18% of the smaller
     * image dimension. Capped to the [MAX_CANDIDATES] best by squareness x size
     * so title text and the small type-ID squares don't blow up the quad search.
     */
    internal fun findCandidates(dark: BooleanArray, width: Int, height: Int): List<Candidate> {
        val minDim = min(width, height)
        val minSide = max(3, (0.005 * minDim).toInt())
        val maxSide = (0.18 * minDim).toInt()

        val candidates = ArrayList<Candidate>(64)
        val visited = BooleanArray(dark.size)
        val stack = IntArray(dark.size)

        for (start in dark.indices) {
            if (!dark[start] || visited[start]) continue

            var top = 0
            stack[top++] = start
            visited[start] = true
            var area = 0
            var sumX = 0L
            var sumY = 0L
            var minX = start % width; var maxX = minX
            var minY = start / width; var maxY = minY
            while (top > 0) {
                val cur = stack[--top]
                val cy = cur / width
                val cx = cur % width
                area++
                sumX += cx
                sumY += cy
                if (cx < minX) minX = cx
                if (cx > maxX) maxX = cx
                if (cy < minY) minY = cy
                if (cy > maxY) maxY = cy

                if (cx + 1 < width) { val n = cur + 1; if (dark[n] && !visited[n]) { visited[n] = true; stack[top++] = n } }
                if (cx - 1 >= 0) { val n = cur - 1; if (dark[n] && !visited[n]) { visited[n] = true; stack[top++] = n } }
                if (cy + 1 < height) { val n = cur + width; if (dark[n] && !visited[n]) { visited[n] = true; stack[top++] = n } }
                if (cy - 1 >= 0) { val n = cur - width; if (dark[n] && !visited[n]) { visited[n] = true; stack[top++] = n } }
            }

            val bw = maxX - minX + 1
            val bh = maxY - minY + 1
            if (bw < minSide || bh < minSide || bw > maxSide || bh > maxSide) continue
            val aspect = bw.toDouble() / bh
            if (aspect < 0.5 || aspect > 2.0) continue
            val fill = area.toDouble() / (bw * bh)
            if (fill < 0.5) continue

            val squareness = (if (aspect < 1.0) aspect else 1.0 / aspect) * fill
            candidates.add(
                Candidate(
                    cx = sumX.toDouble() / area,
                    cy = sumY.toDouble() / area,
                    side = (bw + bh) / 2.0,
                    area = area,
                    rank = squareness * area,
                )
            )
        }

        candidates.sortByDescending { it.rank }
        return if (candidates.size <= MAX_CANDIDATES) candidates else ArrayList(candidates.subList(0, MAX_CANDIDATES))
    }

    /** Triangular score: 1 at [ideal], falling to 0 at [lo]/[hi]. */
    private fun tri(x: Double, lo: Double, ideal: Double, hi: Double): Double = when {
        x <= lo || x >= hi -> 0.0
        x < ideal -> (x - lo) / (ideal - lo)
        else -> (hi - x) / (hi - ideal)
    }

    /**
     * Order 4 points TL, TR, BR, BL (clockwise on screen, y-down) via the angle
     * around their centroid; null when the polygon is not strictly convex.
     */
    private fun orderQuad(pts: List<Candidate>): List<Candidate>? {
        val cx = pts.sumOf { it.cx } / 4
        val cy = pts.sumOf { it.cy } / 4
        val sorted = pts.sortedBy { atan2(it.cy - cy, it.cx - cx) }
        val tlIdx = (0..3).minBy { sorted[it].cx + sorted[it].cy }
        val ordered = List(4) { sorted[(tlIdx + it) % 4] }
        for (i in 0 until 4) {
            val a = ordered[i]
            val b = ordered[(i + 1) % 4]
            val c = ordered[(i + 2) % 4]
            val cross = (b.cx - a.cx) * (c.cy - b.cy) - (b.cy - a.cy) * (c.cx - b.cx)
            if (cross <= 1.0) return null // concave or degenerate
        }
        return ordered
    }

    /** Best-scoring 4-candidate combination: ordered TL, TR, BR, BL quad + score. */
    internal fun bestQuad(candidates: List<Candidate>, width: Int, height: Int): Pair<List<Candidate>, Double>? {
        val n = candidates.size
        val frameArea = width.toDouble() * height
        val frameCx = width / 2.0
        val frameCy = height / 2.0
        val halfDiag = 0.5 * hypot(width.toDouble(), height.toDouble())

        var best: List<Candidate>? = null
        var bestScore = MIN_QUAD_SCORE

        for (i in 0 until n - 3) for (j in i + 1 until n - 2) for (k in j + 1 until n - 1) for (l in k + 1 until n) {
            val pts = listOf(candidates[i], candidates[j], candidates[k], candidates[l])

            // similar marker blob sizes
            var minS = Double.MAX_VALUE
            var maxS = 0.0
            for (p in pts) {
                if (p.side < minS) minS = p.side
                if (p.side > maxS) maxS = p.side
            }
            if (maxS / minS > MARKER_SIZE_RATIO_MAX) continue

            val q = orderQuad(pts) ?: continue

            val top = hypot(q[1].cx - q[0].cx, q[1].cy - q[0].cy)
            val right = hypot(q[2].cx - q[1].cx, q[2].cy - q[1].cy)
            val bottom = hypot(q[3].cx - q[2].cx, q[3].cy - q[2].cy)
            val left = hypot(q[0].cx - q[3].cx, q[0].cy - q[3].cy)
            if (top <= 0.0 || right <= 0.0 || bottom <= 0.0 || left <= 0.0) continue

            if (max(top, bottom) / min(top, bottom) > OPPOSITE_SIDE_RATIO_MAX) continue
            if (max(left, right) / min(left, right) > OPPOSITE_SIDE_RATIO_MAX) continue

            val meanW = (top + bottom) / 2
            val meanH = (left + right) / 2
            if (meanW < 0.10 * width || meanW > 0.98 * width) continue

            val aspect = meanH / meanW
            if (aspect < QUAD_ASPECT_MIN || aspect > QUAD_ASPECT_MAX) continue

            val meanMarkerSide = pts.sumOf { it.side } / 4
            val markerRatio = meanMarkerSide / meanW
            if (markerRatio < MARKER_RATIO_MIN || markerRatio > MARKER_RATIO_MAX) continue

            // shoelace area of the ordered quad
            var doubled = 0.0
            for (m in 0 until 4) {
                val a = q[m]
                val b = q[(m + 1) % 4]
                doubled += a.cx * b.cy - b.cx * a.cy
            }
            val quadArea = abs(doubled) / 2

            val qCx = pts.sumOf { it.cx } / 4
            val qCy = pts.sumOf { it.cy } / 4

            val sMarker = tri(markerRatio, MARKER_RATIO_MIN, MARKER_RATIO_IDEAL, MARKER_RATIO_MAX)
            val sAspect = tri(aspect, QUAD_ASPECT_MIN, QUAD_ASPECT_IDEAL, QUAD_ASPECT_MAX)
            val sArea = min(1.0, quadArea / (0.5 * frameArea))
            val sCenter = (1.0 - hypot(qCx - frameCx, qCy - frameCy) / halfDiag).coerceIn(0.0, 1.0)

            val score = 0.35 * sMarker + 0.25 * sAspect + 0.25 * sArea + 0.15 * sCenter
            if (score > bestScore) {
                bestScore = score
                best = q
            }
        }
        return best?.let { it to bestScore }
    }
}

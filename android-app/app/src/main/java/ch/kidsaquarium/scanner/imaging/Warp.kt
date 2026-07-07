package ch.kidsaquarium.scanner.imaging

/**
 * Pure-Kotlin perspective warp + pixel ops. Used by BOTH the Android still
 * pipeline and the JVM tests, so the exact same code runs everywhere.
 *
 * (Historical note: the first implementation warped via Canvas.drawBitmap with
 * a setPolyToPoly Matrix — but software/bitmap-backed Canvas handles perspective
 * matrices unreliably on real devices, producing blank output while the same
 * logic passed on JVM. Never again: the warp is now plain Kotlin.)
 */
object Warp {

    /** Rotate ARGB (or any per-pixel int) buffer by 0/90/180/270 degrees clockwise. */
    fun rotate(px: IntArray, width: Int, height: Int, degrees: Int): Triple<IntArray, Int, Int> {
        return when (((degrees % 360) + 360) % 360) {
            90 -> {
                val out = IntArray(px.size)
                for (y in 0 until width) {
                    for (x in 0 until height) {
                        out[y * height + x] = px[(height - 1 - x) * width + y]
                    }
                }
                Triple(out, height, width)
            }
            180 -> {
                val out = IntArray(px.size)
                for (i in px.indices) out[i] = px[px.size - 1 - i]
                Triple(out, width, height)
            }
            270 -> {
                val out = IntArray(px.size)
                for (y in 0 until width) {
                    val srcX = width - 1 - y
                    for (x in 0 until height) {
                        out[y * height + x] = px[x * width + srcX]
                    }
                }
                Triple(out, height, width)
            }
            else -> Triple(px, width, height)
        }
    }

    /** Integer-factor box-average downscale of an ARGB buffer. */
    fun boxDownscale(px: IntArray, width: Int, height: Int, factor: Int): Triple<IntArray, Int, Int> {
        if (factor <= 1) return Triple(px, width, height)
        val dw = width / factor
        val dh = height / factor
        val out = IntArray(dw * dh)
        val n = factor * factor
        for (y in 0 until dh) {
            for (x in 0 until dw) {
                var r = 0; var g = 0; var b = 0
                for (dy in 0 until factor) {
                    val base = (y * factor + dy) * width + x * factor
                    for (dx in 0 until factor) {
                        val p = px[base + dx]
                        r += (p ushr 16) and 0xFF
                        g += (p ushr 8) and 0xFF
                        b += p and 0xFF
                    }
                }
                out[y * dw + x] = Pixels.argb(255, r / n, g / n, b / n)
            }
        }
        return Triple(out, dw, dh)
    }

    /**
     * Warp [src] so the marker centers [cornersTlTrBlBr] land on the corners of
     * the 1068x1590 template crop rect (inverse homography + bilinear sampling).
     * Out-of-source samples become opaque white.
     */
    fun warpToTemplate(
        src: IntArray,
        srcWidth: Int,
        srcHeight: Int,
        cornersTlTrBlBr: List<MarkerDetection.PointD>,
    ): IntArray {
        val dw = TemplateSpec.WARP_WIDTH
        val dh = TemplateSpec.WARP_HEIGHT
        val dst = listOf(
            0.0 to 0.0,
            dw.toDouble() to 0.0,
            0.0 to dh.toDouble(),
            dw.toDouble() to dh.toDouble(),
        )
        val m = solveHomography(dst, cornersTlTrBlBr.map { it.x to it.y }) // dst -> src

        val out = IntArray(dw * dh)
        for (y in 0 until dh) {
            for (x in 0 until dw) {
                val d = m[6] * x + m[7] * y + 1.0
                val sx = (m[0] * x + m[1] * y + m[2]) / d
                val sy = (m[3] * x + m[4] * y + m[5]) / d
                out[y * dw + x] = bilinear(src, srcWidth, srcHeight, sx, sy)
            }
        }
        return out
    }

    /** Homography coefficients (a..h, i=1) mapping from[i] -> to[i], 4 pairs. */
    internal fun solveHomography(
        from: List<Pair<Double, Double>>,
        to: List<Pair<Double, Double>>,
    ): DoubleArray {
        // 8 equations: [x y 1 0 0 0 -ux -uy][h] = u ; [0 0 0 x y 1 -vx -vy][h] = v
        val a = Array(8) { DoubleArray(9) }
        for (i in 0 until 4) {
            val (x, y) = from[i]
            val (u, v) = to[i]
            a[i * 2] = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y, u)
            a[i * 2 + 1] = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -v * x, -v * y, v)
        }
        // Gauss-Jordan with partial pivoting
        for (col in 0 until 8) {
            var pivot = col
            for (r in col + 1 until 8) {
                if (kotlin.math.abs(a[r][col]) > kotlin.math.abs(a[pivot][col])) pivot = r
            }
            val tmp = a[col]; a[col] = a[pivot]; a[pivot] = tmp
            require(kotlin.math.abs(a[col][col]) > 1e-12) { "degenerate marker quad" }
            for (r in 0 until 8) {
                if (r == col) continue
                val f = a[r][col] / a[col][col]
                for (c in col..8) a[r][c] -= f * a[col][c]
            }
        }
        return DoubleArray(8) { a[it][8] / a[it][it] }
    }

    private fun bilinear(px: IntArray, w: Int, h: Int, sx: Double, sy: Double): Int {
        if (sx < 0 || sy < 0 || sx >= w - 1 || sy >= h - 1) return Pixels.argb(255, 255, 255, 255)
        val x0 = sx.toInt()
        val y0 = sy.toInt()
        val fx = sx - x0
        val fy = sy - y0
        val p00 = px[y0 * w + x0]
        val p10 = px[y0 * w + x0 + 1]
        val p01 = px[(y0 + 1) * w + x0]
        val p11 = px[(y0 + 1) * w + x0 + 1]

        fun ch(shift: Int): Int {
            val c00 = (p00 ushr shift) and 0xFF
            val c10 = (p10 ushr shift) and 0xFF
            val c01 = (p01 ushr shift) and 0xFF
            val c11 = (p11 ushr shift) and 0xFF
            val top = c00 + (c10 - c00) * fx
            val bot = c01 + (c11 - c01) * fx
            return (top + (bot - top) * fy).toInt().coerceIn(0, 255)
        }
        return Pixels.argb(255, ch(16), ch(8), ch(0))
    }
}

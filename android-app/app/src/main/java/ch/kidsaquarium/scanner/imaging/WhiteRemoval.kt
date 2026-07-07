package ch.kidsaquarium.scanner.imaging

/**
 * Border erase + paper-white removal on the warped bitmap (SPEC.md section 2, steps 4-5).
 * Pure Kotlin, operates in place on ARGB IntArray buffers.
 */
object WhiteRemoval {

    /** Make a [border]-px band inside all four edges fully transparent. */
    fun eraseBorder(pixels: IntArray, width: Int, height: Int, border: Int) {
        for (y in 0 until height) {
            val edgeRow = y < border || y >= height - border
            val rowBase = y * width
            if (edgeRow) {
                java.util.Arrays.fill(pixels, rowBase, rowBase + width, 0)
            } else {
                for (x in 0 until border) pixels[rowBase + x] = 0
                for (x in width - border until width) pixels[rowBase + x] = 0
            }
        }
    }

    /**
     * Estimate the paper white point (0..255 luminance) from a thin ring of pixels
     * just inside the erased border band. Uses the median for robustness.
     */
    fun estimateWhitePoint(pixels: IntArray, width: Int, height: Int, border: Int, ring: Int = 12): Int {
        val samples = ArrayList<Int>(4 * (width + height))
        val x0 = border
        val x1 = width - border
        val y0 = border
        val y1 = height - border
        for (d in 0 until ring) {
            val yTop = y0 + d
            val yBot = y1 - 1 - d
            if (yTop >= y1 || yBot < y0) break
            for (x in x0 until x1 step 3) {
                samples.add(Pixels.luminance(pixels[yTop * width + x]))
                samples.add(Pixels.luminance(pixels[yBot * width + x]))
            }
            val xL = x0 + d
            val xR = x1 - 1 - d
            for (y in y0 until y1 step 3) {
                samples.add(Pixels.luminance(pixels[y * width + xL]))
                samples.add(Pixels.luminance(pixels[y * width + xR]))
            }
        }
        if (samples.isEmpty()) return 255
        samples.sort()
        return samples[samples.size / 2].coerceAtLeast(1)
    }

    /**
     * Median paper colour (R,G,B) from the same ring of pixels [estimateWhitePoint]
     * samples. Per-channel medians are needed to neutralise a camera colour cast:
     * on a warm wooden floor auto-white-balance turns the white paper blue, which
     * the saturation threshold would otherwise keep as "colour".
     */
    fun estimatePaperColor(pixels: IntArray, width: Int, height: Int, border: Int, ring: Int = 12): IntArray {
        val cap = 4 * (width + height)
        val rs = ArrayList<Int>(cap)
        val gs = ArrayList<Int>(cap)
        val bs = ArrayList<Int>(cap)
        fun sample(p: Int) {
            rs.add(Pixels.red(p))
            gs.add(Pixels.green(p))
            bs.add(Pixels.blue(p))
        }
        val x0 = border
        val x1 = width - border
        val y0 = border
        val y1 = height - border
        for (d in 0 until ring) {
            val yTop = y0 + d
            val yBot = y1 - 1 - d
            if (yTop >= y1 || yBot < y0) break
            for (x in x0 until x1 step 3) {
                sample(pixels[yTop * width + x])
                sample(pixels[yBot * width + x])
            }
            val xL = x0 + d
            val xR = x1 - 1 - d
            for (y in y0 until y1 step 3) {
                sample(pixels[y * width + xL])
                sample(pixels[y * width + xR])
            }
        }
        if (rs.isEmpty()) return intArrayOf(255, 255, 255)
        rs.sort(); gs.sort(); bs.sort()
        return intArrayOf(
            rs[rs.size / 2].coerceAtLeast(1),
            gs[gs.size / 2].coerceAtLeast(1),
            bs[bs.size / 2].coerceAtLeast(1),
        )
    }

    /**
     * White-balance in place so [paper] maps to neutral: each channel is scaled
     * by max(paper) / paper_channel (gains clamped to 0.5..2.0). Skipped entirely
     * (returns null) when the sampled paper is implausibly dark — then the ring
     * sample isn't paper and scaling would do more harm than good.
     * Returns the applied (r,g,b) gains, for logging.
     */
    fun whiteBalance(pixels: IntArray, paper: IntArray): DoubleArray? {
        val pr = paper[0]
        val pg = paper[1]
        val pb = paper[2]
        val lum = (299 * pr + 587 * pg + 114 * pb) / 1000
        if (lum < 90) return null
        val maxC = maxOf(pr, pg, pb).coerceAtLeast(1)
        fun gain(c: Int) = (maxC.toDouble() / c.coerceAtLeast(1)).coerceIn(0.5, 2.0)
        val gr = gain(pr)
        val gg = gain(pg)
        val gb = gain(pb)
        if (gr < 1.02 && gg < 1.02 && gb < 1.02) return doubleArrayOf(gr, gg, gb) // already neutral
        for (i in pixels.indices) {
            val p = pixels[i]
            val a = Pixels.alpha(p)
            if (a == 0) continue
            val r = (Pixels.red(p) * gr).toInt().coerceAtMost(255)
            val g = (Pixels.green(p) * gg).toInt().coerceAtMost(255)
            val b = (Pixels.blue(p) * gb).toInt().coerceAtMost(255)
            pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
        return doubleArrayOf(gr, gg, gb)
    }

    /**
     * Make paper-like pixels transparent. A pixel is paper when its luminance is
     * above ~0.82x the white point AND its saturation is below ~0.18 (SPEC values);
     * alpha is feathered smoothly around those thresholds. Ink (dark) and coloured
     * pixels stay opaque. Existing transparency (erased border) is preserved.
     */
    fun removeWhite(pixels: IntArray, width: Int, height: Int, whitePoint: Int) {
        val wp = whitePoint.coerceAtLeast(1).toDouble()
        for (i in pixels.indices) {
            val p = pixels[i]
            val a = Pixels.alpha(p)
            if (a == 0) continue
            val lumRatio = Pixels.luminance(p) / wp
            val sat = Pixels.saturation(p)
            // Opacity from darkness (ink): 1 for dark, fades out as pixel gets paper-bright.
            val oDark = 1.0 - Pixels.smoothstep(0.74, 0.90, lumRatio)
            // Opacity from colour: saturated pixels are drawing, not paper.
            val oSat = Pixels.smoothstep(0.12, 0.24, sat)
            val opacity = maxOf(oDark, oSat)
            val newA = (a * opacity).toInt().coerceIn(0, 255)
            pixels[i] = (newA shl 24) or (p and 0x00FFFFFF)
        }
    }
}

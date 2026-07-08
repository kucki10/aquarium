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
     * Paper colour per horizontal band (median R,G,B of the ring pixels whose y
     * falls in the band). The colour cast is often NOT uniform — mixed lighting
     * can leave the bottom of the sheet far bluer than the top — so a single
     * global estimate under-corrects one end. Bands with too few samples borrow
     * from their nearest sampled neighbour.
     */
    fun estimatePaperField(
        pixels: IntArray,
        width: Int,
        height: Int,
        border: Int,
        bands: Int = 8,
        ring: Int = 12,
    ): Array<IntArray> {
        val x0 = border
        val x1 = width - border
        val y0 = border
        val y1 = height - border
        val bandH = (y1 - y0).toDouble() / bands
        val rs = Array(bands) { ArrayList<Int>() }
        val gs = Array(bands) { ArrayList<Int>() }
        val bs = Array(bands) { ArrayList<Int>() }
        fun sample(x: Int, y: Int) {
            val band = (((y - y0) / bandH).toInt()).coerceIn(0, bands - 1)
            val p = pixels[y * width + x]
            rs[band].add(Pixels.red(p))
            gs[band].add(Pixels.green(p))
            bs[band].add(Pixels.blue(p))
        }
        for (d in 0 until ring) {
            val yTop = y0 + d
            val yBot = y1 - 1 - d
            if (yTop >= y1 || yBot < y0) break
            for (x in x0 until x1 step 3) {
                sample(x, yTop)
                sample(x, yBot)
            }
            val xL = x0 + d
            val xR = x1 - 1 - d
            for (y in y0 until y1 step 3) {
                sample(xL, y)
                sample(xR, y)
            }
        }
        fun median(list: ArrayList<Int>): Int {
            list.sort()
            return list[list.size / 2].coerceAtLeast(1)
        }
        val field = arrayOfNulls<IntArray>(bands)
        for (i in 0 until bands) {
            if (rs[i].size >= 24) {
                field[i] = intArrayOf(median(rs[i]), median(gs[i]), median(bs[i]))
            }
        }
        // borrow from the nearest sampled band; fall back to white
        for (i in 0 until bands) {
            if (field[i] == null) {
                var d = 1
                while (field[i] == null && d < bands) {
                    field[i] = field.getOrNull(i - d) ?: field.getOrNull(i + d)
                    d++
                }
                if (field[i] == null) field[i] = intArrayOf(255, 255, 255)
            }
        }
        @Suppress("UNCHECKED_CAST")
        return field as Array<IntArray>
    }

    /**
     * White-balance in place against a per-band paper field: each row's gains are
     * linearly interpolated between the band medians so a vertically varying cast
     * (mixed lighting) is neutralised everywhere. Gains are clamped to 0.5..2.0.
     * Skipped entirely (returns false) when the overall paper sample is
     * implausibly dark — then the ring isn't paper and scaling would harm.
     */
    fun whiteBalanceField(pixels: IntArray, width: Int, height: Int, border: Int, field: Array<IntArray>): Boolean {
        val midLum = field.sumOf { (299 * it[0] + 587 * it[1] + 114 * it[2]) / 1000 } / field.size
        if (midLum < 90) return false
        val bands = field.size
        val y0 = border
        val bandH = (height - 2.0 * border) / bands
        for (y in 0 until height) {
            // band-centre interpolation position for this row
            val fb = ((y - y0) / bandH - 0.5).coerceIn(0.0, bands - 1.0)
            val i0 = fb.toInt().coerceAtMost(bands - 1)
            val i1 = (i0 + 1).coerceAtMost(bands - 1)
            val t = fb - i0
            val pr = field[i0][0] * (1 - t) + field[i1][0] * t
            val pg = field[i0][1] * (1 - t) + field[i1][1] * t
            val pb = field[i0][2] * (1 - t) + field[i1][2] * t
            val maxC = maxOf(pr, pg, pb).coerceAtLeast(1.0)
            val gr = (maxC / pr.coerceAtLeast(1.0)).coerceIn(0.5, 2.0)
            val gg = (maxC / pg.coerceAtLeast(1.0)).coerceIn(0.5, 2.0)
            val gb = (maxC / pb.coerceAtLeast(1.0)).coerceIn(0.5, 2.0)
            val rowBase = y * width
            for (x in 0 until width) {
                val p = pixels[rowBase + x]
                val a = Pixels.alpha(p)
                if (a == 0) continue
                val r = (Pixels.red(p) * gr).toInt().coerceAtMost(255)
                val g = (Pixels.green(p) * gg).toInt().coerceAtMost(255)
                val b = (Pixels.blue(p) * gb).toInt().coerceAtMost(255)
                pixels[rowBase + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return true
    }

    /**
     * Second-pass refinement: the border ring can be lit differently from the
     * sheet interior (vignetting), leaving the interior paper still tinted after
     * [whiteBalanceField]. Sample ALL bright, low-saturation pixels (near-paper
     * by definition) across the image and re-balance against their median.
     * Skipped (returns null) when near-paper pixels cover too little of the
     * sheet — e.g. a fully coloured drawing — where the median would be crayon.
     */
    fun refineBalance(pixels: IntArray, minPaperFraction: Double = 0.15): DoubleArray? {
        val histR = IntArray(256)
        val histG = IntArray(256)
        val histB = IntArray(256)
        var paperish = 0
        var considered = 0
        var i = 0
        while (i < pixels.size) {
            val p = pixels[i]
            if (Pixels.alpha(p) > 0) {
                considered++
                if (Pixels.luminance(p) > 150 && Pixels.saturation(p) < 0.35) {
                    histR[Pixels.red(p)]++
                    histG[Pixels.green(p)]++
                    histB[Pixels.blue(p)]++
                    paperish++
                }
            }
            i += 2 // sampling every other pixel is plenty
        }
        if (considered == 0 || paperish.toDouble() / considered < minPaperFraction) return null
        fun median(hist: IntArray): Int {
            val half = paperish / 2
            var acc = 0
            for (v in 0..255) {
                acc += hist[v]
                if (acc >= half) return v.coerceAtLeast(1)
            }
            return 255
        }
        val pr = median(histR)
        val pg = median(histG)
        val pb = median(histB)
        val maxC = maxOf(pr, pg, pb).coerceAtLeast(1)
        fun gain(c: Int) = (maxC.toDouble() / c.coerceAtLeast(1)).coerceIn(0.5, 2.0)
        val gr = gain(pr)
        val gg = gain(pg)
        val gb = gain(pb)
        if (gr < 1.02 && gg < 1.02 && gb < 1.02) return doubleArrayOf(gr, gg, gb) // already neutral
        for (j in pixels.indices) {
            val p = pixels[j]
            val a = Pixels.alpha(p)
            if (a == 0) continue
            val r = (Pixels.red(p) * gr).toInt().coerceAtMost(255)
            val g = (Pixels.green(p) * gg).toInt().coerceAtMost(255)
            val b = (Pixels.blue(p) * gb).toInt().coerceAtMost(255)
            pixels[j] = (a shl 24) or (r shl 16) or (g shl 8) or b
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
            // Opacity from darkness (ink): 1 for dark, fades out as pixel gets
            // paper-bright. Edges sit well below paper-shadow brightness (~0.8)
            // and well above ink (<0.5), so shadowed paper drops out cleanly.
            val oDark = 1.0 - Pixels.smoothstep(0.60, 0.78, lumRatio)
            // Opacity from colour: saturated pixels are drawing, not paper.
            // (After white balance, residual paper saturation is small.)
            val oSat = Pixels.smoothstep(0.15, 0.26, sat)
            val opacity = maxOf(oDark, oSat)
            val newA = (a * opacity).toInt().coerceIn(0, 255)
            pixels[i] = (newA shl 24) or (p and 0x00FFFFFF)
        }
    }
}

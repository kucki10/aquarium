package ch.kidsaquarium.scanner.imaging

/**
 * Small helpers for ARGB IntArray pixel buffers. Pure Kotlin, no android.* imports,
 * so everything in this package runs in plain JVM unit tests.
 */
object Pixels {

    fun alpha(argb: Int): Int = (argb ushr 24) and 0xFF
    fun red(argb: Int): Int = (argb ushr 16) and 0xFF
    fun green(argb: Int): Int = (argb ushr 8) and 0xFF
    fun blue(argb: Int): Int = argb and 0xFF

    fun argb(a: Int, r: Int, g: Int, b: Int): Int =
        (a shl 24) or (r shl 16) or (g shl 8) or b

    /** Integer luminance 0..255 (Rec. 601). */
    fun luminance(argb: Int): Int {
        val r = red(argb)
        val g = green(argb)
        val b = blue(argb)
        return (299 * r + 587 * g + 114 * b) / 1000
    }

    /** HSV-style saturation 0..1: (max - min) / max, 0 for black. */
    fun saturation(argb: Int): Double {
        val r = red(argb)
        val g = green(argb)
        val b = blue(argb)
        val max = maxOf(r, g, b)
        if (max == 0) return 0.0
        val min = minOf(r, g, b)
        return (max - min).toDouble() / max
    }

    /** Grayscale (luminance) plane of an ARGB buffer. */
    fun toGray(pixels: IntArray): IntArray = IntArray(pixels.size) { luminance(pixels[it]) }

    /** Otsu's threshold on a 0..255 gray plane. Returns the threshold value. */
    fun otsuThreshold(gray: IntArray): Int {
        val hist = IntArray(256)
        for (v in gray) hist[v]++
        val total = gray.size
        var sumAll = 0.0
        for (i in 0..255) sumAll += i.toDouble() * hist[i]

        var sumB = 0.0
        var wB = 0
        var maxVar = -1.0
        var threshold = 127
        for (t in 0..255) {
            wB += hist[t]
            if (wB == 0) continue
            val wF = total - wB
            if (wF == 0) break
            sumB += t.toDouble() * hist[t]
            val mB = sumB / wB
            val mF = (sumAll - sumB) / wF
            val between = wB.toDouble() * wF.toDouble() * (mB - mF) * (mB - mF)
            if (between > maxVar) {
                maxVar = between
                threshold = t
            }
        }
        return threshold
    }

    /** Approximate white point: the p-th percentile of the gray plane (default 95%). */
    fun whitePoint(gray: IntArray, percentile: Double = 0.95): Int {
        val hist = IntArray(256)
        for (v in gray) hist[v]++
        val target = (gray.size * percentile).toLong()
        var acc = 0L
        for (i in 0..255) {
            acc += hist[i]
            if (acc >= target) return i
        }
        return 255
    }

    fun smoothstep(edge0: Double, edge1: Double, x: Double): Double {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0.0, 1.0)
        return t * t * (3 - 2 * t)
    }
}

package ch.kidsaquarium.scanner.imaging

/**
 * Post-processing: speck removal and autocrop (SPEC.md section 2, steps 6-7).
 */
object Cleanup {

    /**
     * Remove tiny opaque connected components (noise specks) smaller than [minArea]
     * pixels by making them fully transparent. A pixel counts as opaque when its
     * alpha is >= [alphaCutoff].
     */
    fun removeSpecks(pixels: IntArray, width: Int, height: Int, minArea: Int = 40, alphaCutoff: Int = 32) {
        val visited = BooleanArray(pixels.size)
        val stack = IntArray(pixels.size.coerceAtMost(1 shl 20))
        val component = ArrayList<Int>(minArea * 4)

        for (start in pixels.indices) {
            if (visited[start] || Pixels.alpha(pixels[start]) < alphaCutoff) continue
            var top = 0
            stack[top++] = start
            visited[start] = true
            component.clear()
            var big = false
            while (top > 0) {
                val cur = stack[--top]
                if (!big) component.add(cur)
                if (component.size >= minArea) big = true
                val cy = cur / width
                val cx = cur % width
                if (cx + 1 < width) { val n = cur + 1; if (!visited[n] && Pixels.alpha(pixels[n]) >= alphaCutoff) { visited[n] = true; if (top < stack.size) stack[top++] = n } }
                if (cx - 1 >= 0) { val n = cur - 1; if (!visited[n] && Pixels.alpha(pixels[n]) >= alphaCutoff) { visited[n] = true; if (top < stack.size) stack[top++] = n } }
                if (cy + 1 < height) { val n = cur + width; if (!visited[n] && Pixels.alpha(pixels[n]) >= alphaCutoff) { visited[n] = true; if (top < stack.size) stack[top++] = n } }
                if (cy - 1 >= 0) { val n = cur - width; if (!visited[n] && Pixels.alpha(pixels[n]) >= alphaCutoff) { visited[n] = true; if (top < stack.size) stack[top++] = n } }
            }
            if (!big) {
                for (idx in component) pixels[idx] = 0
            }
        }
    }

    data class CropResult(val pixels: IntArray, val width: Int, val height: Int)

    /**
     * Crop to the bounding box of pixels with alpha > 0, plus [padding] px on each
     * side (clamped to the image). Returns null when the image is fully transparent.
     */
    fun autocrop(pixels: IntArray, width: Int, height: Int, padding: Int = 8): CropResult? {
        var minX = width; var minY = height; var maxX = -1; var maxY = -1
        for (y in 0 until height) {
            val rowBase = y * width
            for (x in 0 until width) {
                if (Pixels.alpha(pixels[rowBase + x]) > 0) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < 0) return null
        minX = (minX - padding).coerceAtLeast(0)
        minY = (minY - padding).coerceAtLeast(0)
        maxX = (maxX + padding).coerceAtMost(width - 1)
        maxY = (maxY + padding).coerceAtMost(height - 1)
        val cw = maxX - minX + 1
        val ch = maxY - minY + 1
        val out = IntArray(cw * ch)
        for (y in 0 until ch) {
            System.arraycopy(pixels, (minY + y) * width + minX, out, y * cw, cw)
        }
        return CropResult(out, cw, ch)
    }
}

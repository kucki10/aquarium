package ch.kidsaquarium.scanner.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Pure JVM tests for the imaging pipeline, run against a synthetically generated
 * template photo (SPEC.md geometry, drawn programmatically — no Android classes).
 */
class ImagingPipelineTest {

    private val white = Pixels.argb(255, 250, 250, 248) // realistic paper white
    private val black = Pixels.argb(255, 15, 15, 15)
    private val red = Pixels.argb(255, 220, 40, 30)

    /** Synthetic A4 photo at [scale] px/mm with the 4 corner markers per SPEC. */
    private fun makeTemplatePhoto(scale: Double = 4.0, skipMarker: Int = -1): Triple<IntArray, Int, Int> {
        val w = (210 * scale).toInt()
        val h = (297 * scale).toInt()
        val px = IntArray(w * h) { white }

        fun fillRectMm(xMm: Double, yMm: Double, wMm: Double, hMm: Double, color: Int) {
            val x0 = (xMm * scale).toInt()
            val y0 = (yMm * scale).toInt()
            val x1 = ((xMm + wMm) * scale).toInt()
            val y1 = ((yMm + hMm) * scale).toInt()
            for (y in y0 until y1) for (x in x0 until x1) {
                if (x in 0 until w && y in 0 until h) px[y * w + x] = color
            }
        }

        // Corner markers: 12x12 mm at (10,10), (188,10), (10,275), (188,275).
        val markers = listOf(10.0 to 10.0, 188.0 to 10.0, 10.0 to 275.0, 188.0 to 275.0)
        markers.forEachIndexed { i, (mx, my) ->
            if (i != skipMarker) fillRectMm(mx, my, 12.0, 12.0, black)
        }

        // A coloured blob in the drawing area (animal artwork), well inside the page.
        fillRectMm(60.0, 60.0, 30.0, 30.0, red)

        return Triple(px, w, h)
    }

    // ---------- marker detection ----------

    @Test
    fun `detects all four marker centers`() {
        val scale = 4.0
        val (px, w, h) = makeTemplatePhoto(scale)
        val result = MarkerDetection.detectMarkers(px, w, h)
        val corners = result.corners
        assertNotNull("markers should be found (candidates: ${result.candidateCount})", corners)
        corners!!

        // Expected centers in px: marker centers at (16,16), (194,16), (16,281), (194,281) mm.
        val expected = listOf(
            16.0 * scale to 16.0 * scale,
            194.0 * scale to 16.0 * scale,
            16.0 * scale to 281.0 * scale,
            194.0 * scale to 281.0 * scale,
        )
        assertEquals(4, corners.size)
        for (i in 0 until 4) {
            val (ex, ey) = expected[i]
            val d = hypot(corners[i].x - ex, corners[i].y - ey)
            assertTrue("corner $i off by $d px (got ${corners[i]}, want ($ex,$ey))", d < 3.0)
        }
    }

    @Test
    fun `fails gracefully when one marker is missing`() {
        val (px, w, h) = makeTemplatePhoto(skipMarker = 3) // no bottom-right square
        val result = MarkerDetection.detectMarkers(px, w, h)
        assertNull(result.corners)
    }

    @Test
    fun `central artwork does not steal a marker slot`() {
        val scale = 4.0
        val (px, w, h) = makeTemplatePhoto(scale)
        // Solid dark square blob near the image center — a valid square shape,
        // bigger than the markers, straddling all four quadrants.
        val cx = w / 2
        val cy = h / 2
        for (y in cy - 60 until cy + 60) for (x in cx - 60 until cx + 60) px[y * w + x] = black
        val result = MarkerDetection.detectMarkers(px, w, h)
        assertNotNull(result.corners)
        // all found centers must still be near the page corners, not the middle
        for (c in result.corners!!) {
            val distToCenter = hypot(c.x - cx, c.y - cy)
            assertTrue("marker $c too close to image center", distToCenter > w / 4.0)
        }
    }

    @Test
    fun `detects markers under strong lighting gradient and slight rotation`() {
        val scale = 4.0
        val w = (210 * scale).toInt()
        val h = (297 * scale).toInt()
        val theta = Math.toRadians(4.0)
        val cosT = Math.cos(theta)
        val sinT = Math.sin(theta)
        val cx = w / 2.0
        val cy = h / 2.0

        val markerOrigins = listOf(10.0 to 10.0, 188.0 to 10.0, 10.0 to 275.0, 188.0 to 275.0)
        fun templateColor(xMm: Double, yMm: Double): Int {
            for ((mx, my) in markerOrigins) {
                if (xMm >= mx && xMm < mx + 12 && yMm >= my && yMm < my + 12) return black
            }
            if (xMm in 60.0..90.0 && yMm in 60.0..90.0) return red
            return white
        }

        val px = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                // sample the template through the inverse rotation (image rotated by +theta)
                val dx = x - cx
                val dy = y - cy
                val tx = cx + dx * cosT + dy * sinT
                val ty = cy - dx * sinT + dy * cosT
                val c = templateColor(tx / scale, ty / scale)
                // strong horizontal brightness gradient: 0.55x at the left edge -> 1.0x at the right
                val f = 0.55 + 0.45 * x / (w - 1.0)
                px[y * w + x] = Pixels.argb(
                    255,
                    (Pixels.red(c) * f).toInt(),
                    (Pixels.green(c) * f).toInt(),
                    (Pixels.blue(c) * f).toInt(),
                )
            }
        }

        val result = MarkerDetection.detectMarkers(px, w, h)
        assertNotNull(
            "markers should survive gradient+rotation (candidates: ${result.candidateCount})",
            result.corners,
        )
        val corners = result.corners!!

        // expected: forward-rotated marker centers
        val expected = listOf(16.0 to 16.0, 194.0 to 16.0, 16.0 to 281.0, 194.0 to 281.0).map { (mmX, mmY) ->
            val dx = mmX * scale - cx
            val dy = mmY * scale - cy
            (cx + dx * cosT - dy * sinT) to (cy + dx * sinT + dy * cosT)
        }
        for (i in 0 until 4) {
            val (ex, ey) = expected[i]
            val d = hypot(corners[i].x - ex, corners[i].y - ey)
            assertTrue("corner $i off by $d px (got ${corners[i]}, want ($ex,$ey))", d < 4.0)
        }
    }

    // ---------- white removal ----------

    @Test
    fun `white removal keeps ink and colour, drops paper`() {
        val w = 400
        val h = 400
        val px = IntArray(w * h) { white }
        // black outline pixel block + red fill block in the middle
        for (y in 150 until 170) for (x in 100 until 300) px[y * w + x] = black
        for (y in 200 until 260) for (x in 150 until 250) px[y * w + x] = red

        val border = 40
        val wp = WhiteRemoval.estimateWhitePoint(px, w, h, border)
        assertTrue("white point should be near paper luminance, got $wp", abs(wp - Pixels.luminance(white)) <= 3)

        WhiteRemoval.eraseBorder(px, w, h, border)
        WhiteRemoval.removeWhite(px, w, h, wp)

        assertEquals("border must be transparent", 0, Pixels.alpha(px[10 * w + 10]))
        assertEquals("paper must be transparent", 0, Pixels.alpha(px[100 * w + 320]))
        assertEquals("black ink must stay opaque", 255, Pixels.alpha(px[160 * w + 200]))
        assertEquals("red colour must stay opaque", 255, Pixels.alpha(px[230 * w + 200]))
        // colour channels preserved on the kept pixels
        assertEquals(220, Pixels.red(px[230 * w + 200]))
    }

    @Test
    fun `white removal survives a blue colour cast`() =
        colourCastTest { _ -> doubleArrayOf(0.78, 0.90, 1.12) }

    @Test
    fun `white removal survives a warm colour cast`() =
        colourCastTest { _ -> doubleArrayOf(1.12, 0.95, 0.78) }

    @Test
    fun `white removal survives a vertically varying cast (mixed lighting)`() =
        colourCastTest { yFrac ->
            // neutral at the top, strongly blue at the bottom
            doubleArrayOf(1.0 - 0.25 * yFrac, 1.0 - 0.10 * yFrac, 1.0 + 0.12 * yFrac)
        }

    /** Camera white-balance miss: pixels tinted (possibly y-dependent), paper no longer neutral. */
    private fun colourCastTest(castAt: (Double) -> DoubleArray) {
        val w = 400
        val h = 400
        fun cast(color: Int, y: Int): Int {
            val c = castAt(y.toDouble() / h)
            return Pixels.argb(
                255,
                (Pixels.red(color) * c[0]).toInt().coerceIn(0, 255),
                (Pixels.green(color) * c[1]).toInt().coerceIn(0, 255),
                (Pixels.blue(color) * c[2]).toInt().coerceIn(0, 255),
            )
        }
        val px = IntArray(w * h) { cast(white, it / w) }
        for (y in 150 until 170) for (x in 100 until 300) px[y * w + x] = cast(black, y)
        for (y in 200 until 260) for (x in 150 until 250) px[y * w + x] = cast(red, y)

        val border = 40
        val field = WhiteRemoval.estimatePaperField(px, w, h, border)
        assertTrue("white balance should engage on a cast image", WhiteRemoval.whiteBalanceField(px, w, h, border, field))
        val wp = WhiteRemoval.estimateWhitePoint(px, w, h, border)
        WhiteRemoval.eraseBorder(px, w, h, border)
        WhiteRemoval.removeWhite(px, w, h, wp)

        assertEquals("cast paper (top) must be transparent", 0, Pixels.alpha(px[60 * w + 200]))
        assertEquals("cast paper (mid) must be transparent", 0, Pixels.alpha(px[100 * w + 320]))
        assertEquals("cast paper (bottom) must be transparent", 0, Pixels.alpha(px[330 * w + 200]))
        assertEquals("ink must stay opaque", 255, Pixels.alpha(px[160 * w + 200]))
        assertEquals("colour must stay opaque", 255, Pixels.alpha(px[230 * w + 200]))
    }

    @Test
    fun `slightly shaded paper is feathered or removed`() {
        val w = 200
        val h = 200
        val px = IntArray(w * h) { white }
        // a patch of slightly darker paper (shadow), still unsaturated
        val shadow = Pixels.argb(255, 233, 233, 231) // ~93% of white point
        for (y in 80 until 120) for (x in 80 until 120) px[y * w + x] = shadow
        val wp = WhiteRemoval.estimateWhitePoint(px, w, h, 20)
        WhiteRemoval.removeWhite(px, w, h, wp)
        assertTrue("shadowed paper should be mostly transparent", Pixels.alpha(px[100 * w + 100]) < 64)
    }

    // ---------- specks + autocrop ----------

    @Test
    fun `specks are removed and autocrop tightens to content`() {
        val w = 300
        val h = 300
        val px = IntArray(w * h) // all transparent
        // real content: 20x20 opaque blob at (100..119, 100..119)
        for (y in 100 until 120) for (x in 100 until 120) px[y * w + x] = red
        // noise speck: 3x3 opaque far away
        for (y in 20 until 23) for (x in 250 until 253) px[y * w + x] = black

        Cleanup.removeSpecks(px, w, h, minArea = 40)
        assertEquals("speck must be gone", 0, Pixels.alpha(px[21 * w + 251]))
        assertEquals("content must survive", 255, Pixels.alpha(px[110 * w + 110]))

        val crop = Cleanup.autocrop(px, w, h, padding = 8)
        assertNotNull(crop)
        assertEquals(20 + 16, crop!!.width)
        assertEquals(20 + 16, crop.height)
        // content centered: pixel at (8+10, 8+10) inside crop is opaque red
        assertEquals(255, Pixels.alpha(crop.pixels[(8 + 10) * crop.width + (8 + 10)]))
    }

    @Test
    fun `autocrop returns null for fully transparent image`() {
        assertNull(Cleanup.autocrop(IntArray(100 * 100), 100, 100))
    }

    // ---------- type-ID detection ----------

    /** Warped-size buffer with ID squares drawn per SPEC (y 278..284 mm, clipped at 281). */
    private fun makeWarped(vararg darkSlots: Int): IntArray {
        val w = TemplateSpec.WARP_WIDTH
        val h = TemplateSpec.WARP_HEIGHT
        val px = IntArray(w * h) { white }
        for (slot in darkSlots) {
            val cx = TemplateSpec.mmToPx(TemplateSpec.ID_SLOT_CENTERS_X_MM[slot]).toInt()
            val yTop = TemplateSpec.mmToPx(278.0).toInt()
            for (y in yTop until h) {
                for (x in cx - 18..cx + 18) px[y * w + x] = black
            }
        }
        return px
    }

    @Test
    fun `type id detection reads the one-hot slot`() {
        val w = TemplateSpec.WARP_WIDTH
        val h = TemplateSpec.WARP_HEIGHT
        val wp = Pixels.luminance(white)
        assertEquals(AnimalType.FISH, TypeId.detectType(makeWarped(0, 1), w, h, wp))
        assertEquals(AnimalType.DOLPHIN, TypeId.detectType(makeWarped(0, 2), w, h, wp))
        assertEquals(AnimalType.STARFISH, TypeId.detectType(makeWarped(0, 3), w, h, wp))
        assertEquals(AnimalType.OCTOPUS, TypeId.detectType(makeWarped(0, 4), w, h, wp))
    }

    @Test
    fun `type id detection is null when ambiguous or reference missing`() {
        val w = TemplateSpec.WARP_WIDTH
        val h = TemplateSpec.WARP_HEIGHT
        val wp = Pixels.luminance(white)
        assertNull("no reference square", TypeId.detectType(makeWarped(2), w, h, wp))
        assertNull("two type slots dark", TypeId.detectType(makeWarped(0, 1, 3), w, h, wp))
        assertNull("no type slot dark", TypeId.detectType(makeWarped(0), w, h, wp))
    }

    // ---------- end-to-end on a synthetic warped scan ----------

    @Test
    fun `full post-warp pipeline keeps the drawing only`() {
        val w = TemplateSpec.WARP_WIDTH
        val h = TemplateSpec.WARP_HEIGHT
        val px = makeWarped(0, 2) // dolphin marks in the border band
        // coloured drawing in the safe area (page mm 90..120 x 130..160)
        val x0 = TemplateSpec.mmToPx(90.0).toInt()
        val x1 = TemplateSpec.mmToPx(120.0).toInt()
        val y0 = TemplateSpec.mmToPx(130.0).toInt()
        val y1 = TemplateSpec.mmToPx(160.0).toInt()
        for (y in y0 until y1) for (x in x0 until x1) px[y * w + x] = red

        val border = TemplateSpec.ERASE_BORDER_PX
        val wp = WhiteRemoval.estimateWhitePoint(px, w, h, border)
        val type = TypeId.detectType(px, w, h, wp)
        assertEquals(AnimalType.DOLPHIN, type)

        WhiteRemoval.eraseBorder(px, w, h, border)
        WhiteRemoval.removeWhite(px, w, h, wp)
        Cleanup.removeSpecks(px, w, h)
        val crop = Cleanup.autocrop(px, w, h)
        assertNotNull(crop)
        crop!!
        // crop is the red blob + 8 px padding
        assertEquals((x1 - x0) + 16, crop.width)
        assertEquals((y1 - y0) + 16, crop.height)
        assertEquals(255, Pixels.alpha(crop.pixels[(crop.height / 2) * crop.width + crop.width / 2]))
        assertEquals(0, Pixels.alpha(crop.pixels[0]))
    }
}

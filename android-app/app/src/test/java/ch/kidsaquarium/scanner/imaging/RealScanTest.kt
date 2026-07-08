package ch.kidsaquarium.scanner.imaging

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Regression tests against REAL photos taken with the app on the user's device
 * (1280px, EXIF-baked copies in src/test/resources/realscans). Two sessions:
 *  - session 1: several printed templates side by side on a dark table,
 *    keyboard, sticky notes — detection must lock onto the CENTERED sheet,
 *    not a neighbouring sheet whose markers are also visible;
 *  - session 2: a single FISCH template, slightly rotated, scaled-down print,
 *    strong shadow + light blanket in frame — these frames previously passed
 *    the live analyzer but failed the still pipeline on-device.
 *
 * The full-pipeline test runs the EXACT production code path (ScanPipeline:
 * detection + pure-Kotlin homography warp + white removal + autocrop).
 */
class RealScanTest {

    private val fixtures = listOf(
        // session: single FISCH sheet, shadow + blanket
        "scan_160277530221399016.jpg",
        "scan_3619659745547236400.jpg",
        "scan_4331349717695535974.jpg",
        "scan_6082495367468374301.jpg",
        // session: coloured OKTOPUS sheet under different lighting/white balance
        "scan_471830483727861372.jpg", // wooden floor — strong BLUE cast on the paper
        "scan_5993412463427623215.jpg", // dark desk — near-white paper
    )

    /** Fixtures whose paper photographed with a colour cast (name -> description). */
    private val castFixtures = mapOf(
        "scan_471830483727861372.jpg" to "blue cast (wooden floor)",
        "scan_5993412463427623215.jpg" to "near-white (dark desk)",
    )

    private fun load(name: String): Triple<IntArray, Int, Int> {
        val stream = javaClass.getResourceAsStream("/realscans/$name")
        assertNotNull("fixture $name missing from test resources", stream)
        return stream!!.use { JvmImages.readArgb(it) }
    }

    private data class QuadStats(
        val corners: List<MarkerDetection.PointD>,
        val meanW: Double,
        val meanH: Double,
        val cx: Double,
        val cy: Double,
    )

    private fun detect(name: String): QuadStats {
        val (px, w, h) = load(name)
        val result = MarkerDetection.detectMarkers(px, w, h)
        assertNotNull("no marker quad found in $name (candidates: ${result.candidateCount})", result.corners)
        val q = result.corners!! // TL, TR, BL, BR
        val top = hypot(q[1].x - q[0].x, q[1].y - q[0].y)
        val bottom = hypot(q[3].x - q[2].x, q[3].y - q[2].y)
        val left = hypot(q[2].x - q[0].x, q[2].y - q[0].y)
        val right = hypot(q[3].x - q[1].x, q[3].y - q[1].y)
        val stats = QuadStats(
            corners = q,
            meanW = (top + bottom) / 2,
            meanH = (left + right) / 2,
            cx = q.sumOf { it.x } / 4,
            cy = q.sumOf { it.y } / 4,
        )
        println(
            "REALSCAN $name: " +
                q.mapIndexed { i, p -> "${listOf("TL", "TR", "BL", "BR")[i]}=(${"%.0f".format(p.x)},${"%.0f".format(p.y)})" }
                    .joinToString(" ") +
                " meanW=${"%.0f".format(stats.meanW)} meanH=${"%.0f".format(stats.meanH)}"
        )
        return stats
    }

    @Test
    fun `finds a plausible centered sheet quad in all real device photos`() {
        for (name in fixtures) {
            val (_, w, h) = load(name)
            val s = detect(name)
            val aspect = s.meanH / s.meanW
            assertTrue("$name: aspect $aspect not portrait-plausible", aspect in 1.1..2.3)
            assertTrue(
                "$name: quad width ${s.meanW} outside 15-90% of frame width $w",
                s.meanW >= 0.15 * w && s.meanW <= 0.90 * w,
            )
            assertTrue(
                "$name: quad centroid (${s.cx},${s.cy}) not within middle 60% of frame",
                abs(s.cx - w / 2.0) <= 0.30 * w && abs(s.cy - h / 2.0) <= 0.30 * h,
            )
        }
    }

    @Test
    fun `full production pipeline succeeds on every real photo`() {
        val outDir = File("build/realscan-output").apply { mkdirs() }
        for (name in fixtures) {
            val (px, w, h) = load(name)
            val outcome = ScanPipeline.process(px, w, h)
            assertTrue("$name: pipeline did not succeed: $outcome", outcome is ScanPipeline.Outcome.Ok)
            val ok = outcome as ScanPipeline.Outcome.Ok

            // Outline drawings: a decent-sized cut-out, mostly transparent but not empty.
            assertTrue("$name: crop too small ${ok.width}x${ok.height}", ok.width > 300 && ok.height > 300)
            val opaque = ok.pixels.count { Pixels.alpha(it) > 128 }
            val fraction = opaque.toDouble() / ok.pixels.size
            assertTrue("$name: opaque fraction $fraction implausible", fraction in 0.005..0.6)

            val outFile = File(outDir, name.removeSuffix(".jpg") + "-cutout.png")
            JvmImages.writePng(ok.pixels, ok.width, ok.height, outFile)
            println(
                "REALSCAN $name cutout ${ok.width}x${ok.height} " +
                    "opaque=${"%.3f".format(fraction)} type=${ok.detectedType?.id} -> ${outFile.absolutePath}"
            )
        }
    }

    @Test
    fun `paper background is removed regardless of colour cast`() {
        for ((name, desc) in castFixtures) {
            val (px, w, h) = load(name)
            val outcome = ScanPipeline.process(px, w, h)
            assertTrue("$name ($desc): pipeline did not succeed: $outcome", outcome is ScanPipeline.Outcome.Ok)
            val ok = outcome as ScanPipeline.Outcome.Ok

            // Fully-coloured octopus: real ink, but far from a solid rectangle.
            val opaque = ok.pixels.count { Pixels.alpha(it) > 128 }
            val fraction = opaque.toDouble() / ok.pixels.size
            assertTrue("$name ($desc): opaque fraction $fraction implausible", fraction in 0.02..0.6)

            // If the cast paper survived, the autocrop corners would be solid colour.
            val s = 24
            val patches = listOf(0 to 0, ok.width - s to 0, 0 to ok.height - s, ok.width - s to ok.height - s)
            for ((px0, py0) in patches) {
                var op = 0
                for (dy in 0 until s) for (dx in 0 until s) {
                    if (Pixels.alpha(ok.pixels[(py0 + dy) * ok.width + (px0 + dx)]) > 128) op++
                }
                val f = op.toDouble() / (s * s)
                assertTrue("$name ($desc): corner patch at ($px0,$py0) still ${"%.0f".format(f * 100)}% opaque — background not removed", f < 0.3)
            }
        }
    }
}

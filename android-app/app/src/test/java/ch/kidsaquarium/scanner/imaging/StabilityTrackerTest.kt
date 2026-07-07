package ch.kidsaquarium.scanner.imaging

import ch.kidsaquarium.scanner.scan.StabilityTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StabilityTrackerTest {

    private fun corners(offset: Double = 0.0) = listOf(
        MarkerDetection.PointD(100.0 + offset, 100.0),
        MarkerDetection.PointD(900.0 + offset, 100.0),
        MarkerDetection.PointD(100.0 + offset, 900.0),
        MarkerDetection.PointD(900.0 + offset, 900.0),
    )

    @Test
    fun `fires after required consecutive stable frames`() {
        val t = StabilityTracker(requiredFrames = 3, maxMovementFraction = 0.025)
        assertFalse(t.update(corners(), 1000, 1000))
        assertFalse(t.update(corners(1.0), 1000, 1000)) // tiny movement is fine (<= 25 px)
        assertTrue(t.update(corners(2.0), 1000, 1000))
    }

    @Test
    fun `warm-up grace ignores frames and restarts on reset`() {
        val t = StabilityTracker(requiredFrames = 2, maxMovementFraction = 0.025, warmUpMs = 2000)
        assertTrue(t.isWarmingUp)

        // frames during the first 2s are ignored — even perfect stable quads
        assertFalse(t.update(corners(), 1000, 1000, nowMs = 0))
        assertFalse(t.update(corners(), 1000, 1000, nowMs = 500))
        assertFalse(t.update(corners(), 1000, 1000, nowMs = 1999))
        assertTrue(t.isWarmingUp)
        assertEquals(0, t.stableFrames)

        // after the grace: a FRESH streak is required (stale detections dropped)
        assertFalse(t.update(corners(), 1000, 1000, nowMs = 2000)) // frame 1
        assertFalse(t.isWarmingUp)
        assertTrue(t.update(corners(), 1000, 1000, nowMs = 2100))  // frame 2 -> fire

        // reset() restarts the grace period at the next frame's timestamp
        t.reset()
        assertTrue(t.isWarmingUp)
        assertFalse(t.update(corners(), 1000, 1000, nowMs = 10_000))
        assertFalse(t.update(corners(), 1000, 1000, nowMs = 11_999))
        assertTrue(t.isWarmingUp)
        assertFalse(t.update(corners(), 1000, 1000, nowMs = 12_000))
        assertFalse(t.isWarmingUp)
        assertTrue(t.update(corners(), 1000, 1000, nowMs = 12_100))
    }

    @Test
    fun `no warm-up by default`() {
        val t = StabilityTracker(requiredFrames = 1)
        assertFalse(t.isWarmingUp)
        assertTrue(t.update(corners(), 1000, 1000))
    }

    @Test
    fun `large movement or lost markers reset the streak`() {
        val t = StabilityTracker(requiredFrames = 3, maxMovementFraction = 0.025)
        t.update(corners(), 1000, 1000)
        t.update(corners(), 1000, 1000)
        // jump of 100 px > 2.5% of 1000 -> streak restarts at 1
        assertFalse(t.update(corners(100.0), 1000, 1000))
        assertEquals(1, t.stableFrames)
        // markers lost -> full reset
        assertFalse(t.update(null, 1000, 1000))
        assertEquals(0, t.stableFrames)
        // needs the full streak again
        assertFalse(t.update(corners(), 1000, 1000))
        assertFalse(t.update(corners(), 1000, 1000))
        assertTrue(t.update(corners(), 1000, 1000))
    }
}

package ch.kidsaquarium.scanner.scan

import ch.kidsaquarium.scanner.imaging.MarkerDetection
import kotlin.math.hypot

/**
 * Tracks marker detections across live camera frames and decides when the
 * template is being held steadily enough to auto-capture: all 4 markers found
 * in [requiredFrames] consecutive frames, with each center moving less than
 * [maxMovementFraction] of the frame's larger dimension between frames.
 *
 * A [warmUpMs] grace period ignores all frames right after the tracker
 * (re)starts — when the camera opens or analysis resumes after a failed
 * capture — so a phone already lying on the sheet doesn't jump straight to
 * "hold still". During warm-up [isWarmingUp] is true, [update] always returns
 * false, and any state is discarded, so stale detections can never trigger
 * the moment the grace ends.
 *
 * Pure Kotlin — covered by JVM unit tests (timestamps are injectable).
 */
class StabilityTracker(
    private val requiredFrames: Int = 4,
    private val maxMovementFraction: Double = 0.025,
    private val warmUpMs: Long = 0,
) {
    private var previous: List<MarkerDetection.PointD>? = null
    private var warmUpStartedAt: Long = NOT_STARTED

    /** Consecutive frames (including the latest) with all 4 stable markers. */
    var stableFrames = 0
        private set

    /** True while frames are being ignored (camera warm-up grace period). */
    var isWarmingUp = warmUpMs > 0
        private set

    /**
     * Feed one frame's detection result. Returns true when the scene has been
     * stable for [requiredFrames] frames — time to auto-capture. [nowMs] is a
     * monotonic timestamp (defaults to the system one; tests inject their own).
     */
    fun update(
        corners: List<MarkerDetection.PointD>?,
        frameWidth: Int,
        frameHeight: Int,
        nowMs: Long = System.nanoTime() / 1_000_000,
    ): Boolean {
        if (warmUpStartedAt == NOT_STARTED) warmUpStartedAt = nowMs
        if (nowMs - warmUpStartedAt < warmUpMs) {
            isWarmingUp = true
            previous = null
            stableFrames = 0
            return false
        }
        isWarmingUp = false

        if (corners == null || corners.size != 4) {
            previous = null
            stableFrames = 0
            return false
        }
        val prev = previous
        previous = corners
        if (prev == null) {
            stableFrames = 1
            return stableFrames >= requiredFrames
        }
        val maxMove = maxMovementFraction * maxOf(frameWidth, frameHeight)
        val stable = (0 until 4).all { i ->
            hypot(corners[i].x - prev[i].x, corners[i].y - prev[i].y) <= maxMove
        }
        stableFrames = if (stable) stableFrames + 1 else 1
        return stableFrames >= requiredFrames
    }

    /** Full reset — also restarts the warm-up grace period. */
    fun reset() {
        previous = null
        stableFrames = 0
        warmUpStartedAt = NOT_STARTED
        isWarmingUp = warmUpMs > 0
    }

    private companion object {
        const val NOT_STARTED = Long.MIN_VALUE
    }
}

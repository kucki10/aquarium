package ch.kidsaquarium.scanner.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.sin

/**
 * Cheap procedural underwater decor: an ocean gradient (light surface at the
 * top, deeper blue below) plus a few softly rising bubbles. No assets, one
 * infinite float animation, ~14 circles per frame.
 */
@Composable
fun OceanBackground(
    modifier: Modifier = Modifier,
    bubbles: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0.0f to Color(0xFFE3F6FD), // surface light
                    0.5f to Color(0xFFBCE7F8),
                    1.0f to Color(0xFF83C9EC), // deeper water
                )
            ),
    ) {
        if (bubbles) RisingBubbles(Modifier.fillMaxSize())
        content()
    }
}

/** Softly rising, gently swaying translucent bubbles. */
@Composable
private fun RisingBubbles(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "bubbles")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(16000, easing = LinearEasing)),
        label = "bubblePhase",
    )
    Canvas(modifier) {
        val n = 14
        for (i in 0 until n) {
            val seed = i * 337 + 91
            val xFrac = (seed % 97) / 97f
            val speed = 0.5f + (seed % 13) / 13f * 0.9f
            val start = (seed % 29) / 29f
            val p = (phase * speed + start) % 1f
            val radius = (3 + seed % 9).dp.toPx()
            // rise from just below the bottom to just above the top
            val y = size.height * (1.06f - 1.12f * p)
            val sway = sin(p * 12f + i) * size.width * 0.012f
            val center = Offset(size.width * xFrac + sway, y)
            val alpha = 0.08f + (seed % 5) * 0.025f
            drawCircle(Color.White.copy(alpha = alpha), radius = radius, center = center)
            drawCircle(
                Color.White.copy(alpha = alpha + 0.12f),
                radius = radius,
                center = center,
                style = Stroke(width = 1.2.dp.toPx()),
            )
        }
    }
}

/** A little wavy line — used as a playful underline below screen titles. */
@Composable
fun WaveDivider(
    modifier: Modifier = Modifier,
    color: Color = OceanBlue,
    height: Dp = 10.dp,
) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height),
    ) {
        val amp = size.height * 0.35f
        val midY = size.height / 2
        val path = Path()
        path.moveTo(0f, midY)
        var x = 0f
        val step = 6.dp.toPx()
        while (x <= size.width) {
            path.lineTo(x, midY + amp * sin(x / size.width * 6f * Math.PI.toFloat()))
            x += step
        }
        drawPath(path, color, style = Stroke(width = 3.dp.toPx()))
    }
}

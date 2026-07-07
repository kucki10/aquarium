package ch.kidsaquarium.scanner.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

/**
 * Draws a light gray/white checkerboard behind the content — the classic
 * "transparent PNG" backdrop.
 */
fun Modifier.checkerboard(cell: Dp = 12.dp): Modifier = drawBehind {
    val c = cell.toPx()
    val cols = ceil(size.width / c).toInt()
    val rows = ceil(size.height / c).toInt()
    val light = Color(0xFFFFFFFF)
    val dark = Color(0xFFDCE7EC)
    for (row in 0 until rows) {
        for (col in 0 until cols) {
            drawRect(
                color = if ((row + col) % 2 == 0) light else dark,
                topLeft = Offset(col * c, row * c),
                size = Size(
                    minOf(c, size.width - col * c),
                    minOf(c, size.height - row * c),
                ),
            )
        }
    }
}

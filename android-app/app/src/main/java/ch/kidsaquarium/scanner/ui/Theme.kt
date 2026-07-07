package ch.kidsaquarium.scanner.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// Ocean palette
val DeepBlue = Color(0xFF01579B)
val OceanBlue = Color(0xFF0288D1)
val LightBlue = Color(0xFF4FC3F7)
val Foam = Color(0xFFE8F6FC)
val Sand = Color(0xFFFFE0B2)
val Coral = Color(0xFFFF7043)
val SeaGreen = Color(0xFF26A69A)

private val OceanColors = lightColorScheme(
    primary = OceanBlue,
    onPrimary = Color.White,
    primaryContainer = LightBlue,
    onPrimaryContainer = DeepBlue,
    secondary = SeaGreen,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFB2DFDB),
    onSecondaryContainer = Color(0xFF00352F),
    tertiary = Coral,
    onTertiary = Color.White,
    background = Foam,
    onBackground = Color(0xFF06304A),
    surface = Color.White,
    onSurface = Color(0xFF06304A),
    surfaceVariant = Color(0xFFD6EEF8),
    onSurfaceVariant = Color(0xFF3E5B6B),
    error = Color(0xFFC62828),
)

private val BubbleShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

@Composable
fun KidsAquariumTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = OceanColors,
        shapes = BubbleShapes,
        content = content,
    )
}

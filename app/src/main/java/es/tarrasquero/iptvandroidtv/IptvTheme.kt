package es.tarrasquero.iptvandroidtv

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.sin

private val NaturalWoodColors = lightColorScheme(
    primary = Color(0xFFB9D8B2),
    onPrimary = Color(0xFF243A27),
    primaryContainer = Color(0xFFDCEBD5),
    onPrimaryContainer = Color(0xFF263B29),
    secondary = Color(0xFF8DAE89),
    onSecondary = Color(0xFF172D1B),
    secondaryContainer = Color(0xFFE5EBDD),
    onSecondaryContainer = Color(0xFF344333),
    background = Color(0xFFF1E7D7),
    onBackground = Color(0xFF352D24),
    surface = Color(0xFFFFFAF1),
    onSurface = Color(0xFF352D24),
    surfaceVariant = Color(0xFFE9DFCF),
    onSurfaceVariant = Color(0xFF5C5145),
    outline = Color(0xFF9D8C76),
    error = Color(0xFFB34D43),
    onError = Color(0xFFFFFFFF)
)

@Composable
fun IptvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NaturalWoodColors,
        content = content
    )
}

/** Fondo cálido con veta de roble dibujada en Compose: no necesita imágenes ni permisos. */
fun Modifier.woodBackdrop(): Modifier = drawBehind {
    drawRect(Color(0xFFD9C29F))
    val lineCount = 42
    for (i in 0..lineCount) {
        val y = size.height * i / lineCount
        val wave = 5f * sin(i * 0.63f)
        val shade = if (i % 4 == 0) Color(0xFF9D7952) else Color(0xFFF1DFC0)
        val alpha = if (i % 4 == 0) 0.16f else 0.22f
        drawLine(
            color = shade.copy(alpha = alpha),
            start = Offset(0f, y + wave),
            end = Offset(size.width, y - wave * 0.55f),
            strokeWidth = if (i % 4 == 0) 2.2f else 1.1f
        )
    }
    // Nudos discretos de la madera, sin competir con los textos ni los controles.
    drawCircle(
        color = Color(0xFF9D7952).copy(alpha = 0.12f),
        radius = 24.dp.toPx(),
        center = Offset(size.width * 0.18f, size.height * 0.28f),
        style = Stroke(width = 2.dp.toPx())
    )
    drawCircle(
        color = Color(0xFF9D7952).copy(alpha = 0.10f),
        radius = 15.dp.toPx(),
        center = Offset(size.width * 0.18f, size.height * 0.28f),
        style = Stroke(width = 1.dp.toPx())
    )
    drawCircle(
        color = Color(0xFF9D7952).copy(alpha = 0.10f),
        radius = 19.dp.toPx(),
        center = Offset(size.width * 0.82f, size.height * 0.73f),
        style = Stroke(width = 1.5.dp.toPx())
    )
}

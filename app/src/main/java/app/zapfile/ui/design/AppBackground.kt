package app.zapfile.ui.design

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * The calm gradient behind a screen, with one faint coloured glow near the top so glass
 * panels have something soft to show. Drawn once per frame as two simple gradients: cheap.
 */
@Composable
fun AppBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val palette = LocalGlassPalette.current
    Box(
        modifier.drawBehind {
            drawRect(Brush.verticalGradient(listOf(palette.backgroundTop, palette.backgroundBottom)))
            drawRect(
                Brush.radialGradient(
                    colors = listOf(palette.backgroundGlow, Color.Transparent),
                    center = Offset(size.width * 0.85f, size.height * 0.08f),
                    radius = size.maxDimension * 0.6f,
                ),
            )
        },
        content = content,
    )
}

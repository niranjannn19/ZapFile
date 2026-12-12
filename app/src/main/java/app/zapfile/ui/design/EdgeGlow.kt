package app.zapfile.ui.design

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * The soft light along the edge of a glass panel, like light catching the rim of real glass.
 * Android 13+ draws it with a tiny GPU shader (AGSL). Older phones never call this
 * (they get solid panels), but if they did, a simple gradient line is drawn instead.
 */

private const val EDGE_GLOW_SHADER = """
uniform float2 size;
uniform float radius;
uniform float width;
layout(color) uniform half4 glow;

half4 main(float2 p) {
    float2 half_size = size * 0.5;
    float r = min(radius, min(half_size.x, half_size.y));
    float2 q = abs(p - half_size) - (half_size - r);
    // Distance to the rounded edge: 0 on the edge, negative inside.
    float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
    float rim = 1.0 - smoothstep(0.0, width, -d);
    // Light comes from the top: strongest along the top edge, faint at the bottom.
    float light = mix(1.0, 0.25, clamp(p.y / size.y, 0.0, 1.0));
    float a = d <= 0.0 ? rim * light : 0.0;
    return glow * a;
}
"""

/** Draws the glow over this element. [cornerRadius] must match the element's shape. */
fun Modifier.edgeGlow(cornerRadius: Dp, color: Color, width: Dp = 6.dp): Modifier = drawWithCache {
    val radiusPx = cornerRadius.toPx()
    val widthPx = width.toPx()
    val brush: Brush = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        glowBrush(size.width, size.height, radiusPx, widthPx, color)
    } else {
        Brush.verticalGradient(listOf(color, Color.Transparent), endY = widthPx * 2)
    }
    onDrawWithContent {
        drawContent()
        drawRect(brush)
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun glowBrush(width: Float, height: Float, radius: Float, glowWidth: Float, color: Color): Brush {
    val shader = RuntimeShader(EDGE_GLOW_SHADER)
    shader.setFloatUniform("size", width, height)
    shader.setFloatUniform("radius", radius)
    shader.setFloatUniform("width", glowWidth)
    shader.setColorUniform("glow", color.toArgb())
    return ShaderBrush(shader)
}

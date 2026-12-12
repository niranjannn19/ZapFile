package app.zapfile.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource

/*
 * Glass panels. THIS IS THE ONLY FILE THAT KNOWS ABOUT THE BLUR LIBRARY (Haze, Apache 2.0).
 * Screens only use GlassState, Modifier.glassBackdrop and GlassSurface / Modifier.glass,
 * so the library can be swapped later by changing this file alone.
 *
 * How it works: the content behind (a list, the background) is marked with glassBackdrop.
 * A glass panel on top blurs what is under it and lays a tint over it, so text stays readable.
 */

/** The light and dark glass colours, set by the theme. */
val LocalGlassPalette = staticCompositionLocalOf { LightGlass }

/** Shared by one screen: the content marked with [glassBackdrop] and the glass panels that blur it. */
@Stable
class GlassState internal constructor(
    internal val haze: HazeState,
    /** False when this phone gets solid panels: then nothing is recorded or blurred at all. */
    internal val enabled: Boolean,
)

@Composable
fun rememberGlassState(): GlassState {
    val effects = LocalEffects.current
    return remember(effects.blur) { GlassState(HazeState(effects.blur), effects.blur) }
}

/** Marks the content that glass panels on this screen may blur. Costs nothing when glass is off. */
fun Modifier.glassBackdrop(state: GlassState): Modifier =
    if (state.enabled) this.hazeSource(state.haze) else this

/** How see-through a glass panel is. */
enum class GlassTone(internal val blurRadius: Dp, internal val tintBoost: Float) {
    /** Bars, the search bar and floating buttons: thinner, more glassy. */
    Bar(blurRadius = 24.dp, tintBoost = 0f),
    /** Cards with text (progress, results): a little more tint, for readability. */
    Card(blurRadius = 32.dp, tintBoost = 0.12f),
}

/**
 * Makes this element a glass panel of [shape]: blurred and tinted on phones that allow it,
 * a solid slightly see-through panel otherwise, always with the same shape and outline.
 * Pass [state] = null for a panel with nothing to blur (it is then simply solid).
 */
@Composable
fun Modifier.glass(state: GlassState?, shape: Shape, cornerRadius: Dp, tone: GlassTone = GlassTone.Bar): Modifier {
    val effects = LocalEffects.current
    val palette = LocalGlassPalette.current
    val outline = Modifier.border(1.dp, palette.outline, shape)
    if (state == null || !state.enabled || !effects.blur) {
        return this.clip(shape).background(palette.solid, shape).then(outline)
    }
    val tint = palette.tint.copy(alpha = (palette.tint.alpha + tone.tintBoost).coerceAtMost(1f))
    val style = HazeStyle(
        backgroundColor = palette.solid,
        tints = listOf(HazeTint(tint)),
        blurRadius = tone.blurRadius,
        noiseFactor = 0.08f,
        fallbackTint = HazeTint(palette.solid),
    )
    return this
        .clip(shape)
        .hazeEffect(state = state.haze, style = style)
        .then(if (effects.edgeGlow) Modifier.edgeGlow(cornerRadius, palette.edge) else Modifier)
        .then(outline)
}

/** A glass panel holding [content]. See [glass]. */
@Composable
fun GlassSurface(
    state: GlassState?,
    modifier: Modifier = Modifier,
    shape: Shape = Radii.large,
    cornerRadius: Dp = Radii.largeDp,
    tone: GlassTone = GlassTone.Bar,
    content: @Composable BoxScope.() -> Unit,
) {
    // Text and icons on glass use the normal "on surface" colour, so they read well in light and dark mode.
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Box(modifier.glass(state, shape, cornerRadius, tone), content = content)
    }
}

package app.zapfile.ui.design

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

/*
 * The app's design system: one place for spacing, corner shapes, motion and the glass colours.
 * Screens use these names instead of raw numbers, so the whole look can be tuned here.
 */

/** Spacing scale. Use these instead of writing dp numbers in screens. */
object Spacing {
    val xxs = 4.dp
    val xs = 8.dp
    val s = 12.dp
    val m = 16.dp
    val l = 24.dp
    val xl = 32.dp
    /** Space at the left and right edge of every screen. */
    val screenEdge = 16.dp
}

/** Corner shapes. Glass panels use the larger, softer ones. */
object Radii {
    val small = RoundedCornerShape(12.dp)
    val icon = RoundedCornerShape(14.dp)
    val medium = RoundedCornerShape(20.dp)
    val large = RoundedCornerShape(28.dp)
    val extraLarge = RoundedCornerShape(36.dp)
    val pill = CircleShape

    val smallDp = 12.dp
    val mediumDp = 20.dp
    val largeDp = 28.dp
    val extraLargeDp = 36.dp
}

/** Material shapes for the theme, taken from [Radii]. */
val AppShapes = Shapes(
    small = Radii.small,
    medium = Radii.medium,
    large = Radii.large,
    // Dialogs use extraLarge: kept at Material's 28 dp so they look as before.
    extraLarge = Radii.large,
)

/** Text styles. Material's defaults for now, kept here so they can be tuned in one place. */
val AppTypography = Typography()

/** Spring timings: everything moves with springs, so motion feels fluid and can be interrupted. */
object Motion {
    /** Quick and a little bouncy: a card or button being pressed. */
    fun <T> press(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.55f, stiffness = 700f)
    /** Calm settle: things appearing or moving into place. */
    fun <T> enter(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
    /** Slower, smooth: big surfaces expanding (search bar, card to screen). */
    fun <T> emphasized(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.82f, stiffness = 300f)
    /** For offsets (slide-ins). */
    val enterOffset = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow, visibilityThreshold = IntOffset(1, 1))

    /** How far a pressed card shrinks. */
    const val PRESSED_SCALE = 0.96f
}

/** Colours of the glass and the calm background, for light and dark mode. */
class GlassPalette(
    /** Tint laid over the blurred content. Strong enough that text on it always reads well. */
    val tint: Color,
    /** Used instead of glass where blur is off (older or busy phones, Battery Saver, or the Settings switch). */
    val solid: Color,
    /** The soft light along the top edge of a glass panel. */
    val edge: Color,
    /** The thin outline around glass panels. */
    val outline: Color,
    /** Top and bottom of the calm gradient behind the screens. */
    val backgroundTop: Color,
    val backgroundBottom: Color,
    /** A faint coloured glow in the background, so the glass has something to show. */
    val backgroundGlow: Color,
)

val LightGlass = GlassPalette(
    tint = Color(0x8CFFFFFF),
    solid = Color(0xFAF7F5FD),
    edge = Color(0x99FFFFFF),
    outline = Color(0x1F1B1B21),
    backgroundTop = Color(0xFFEEF0FF),
    backgroundBottom = Color(0xFFFBF8FF),
    backgroundGlow = Color(0x333D5AFE),
)

val DarkGlass = GlassPalette(
    tint = Color(0x8C1B1C24),
    solid = Color(0xFA1F2027),
    edge = Color(0x40FFFFFF),
    outline = Color(0x26FFFFFF),
    backgroundTop = Color(0xFF181B30),
    backgroundBottom = Color(0xFF121318),
    backgroundGlow = Color(0x403D5AFE),
)

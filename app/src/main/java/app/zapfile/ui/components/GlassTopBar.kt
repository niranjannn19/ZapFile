package app.zapfile.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.remember
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.State
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.zapfile.ui.design.GlassState
import app.zapfile.ui.design.GlassSurface
import app.zapfile.ui.design.LocalEffects
import app.zapfile.ui.design.LocalGlassPalette
import app.zapfile.ui.design.Motion
import app.zapfile.ui.design.Radii
import app.zapfile.ui.design.Spacing

/** Height of the floating glass top bar, without the status bar. Lists start this far down. */
val GlassTopBarHeight: Dp = 56.dp

/** Space a list needs at the top so its first item starts just below the floating bar. */
val GlassTopBarSpace: Dp = GlassTopBarHeight + Spacing.xs + Spacing.s

/**
 * A floating frosted top bar: a glass pill under the status bar with an optional back button,
 * the title and actions. The list scrolls under it ([glass] must be the list's glass state).
 * Once the list has scrolled ([scrolled]), a soft veil fades in under the status bar.
 * Screens with a large title in the list show the pill ([visible]) or its title ([titleVisible])
 * only once that large title has scrolled away.
 */
@Composable
fun GlassTopBar(
    title: String,
    glass: GlassState,
    scrolled: Boolean,
    modifier: Modifier = Modifier,
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    visible: Boolean = true,
    titleVisible: Boolean = true,
) {
    val palette = LocalGlassPalette.current
    val effects = LocalEffects.current
    val titleAlpha by animateFloatAsState(if (titleVisible) 1f else 0f, animationSpec = Motion.enter(), label = "topBarTitle")
    val veil by animateFloatAsState(if (scrolled) 1f else 0f, animationSpec = Motion.enter(), label = "topBarVeil")
    Box(modifier.fillMaxWidth()) {
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer { alpha = veil.coerceIn(0f, 1f) }
                .background(
                    Brush.verticalGradient(
                        0f to palette.backgroundTop,
                        0.6f to palette.backgroundTop.copy(alpha = 0.85f),
                        1f to palette.backgroundTop.copy(alpha = 0f),
                    ),
                ),
        )
        AnimatedVisibility(
            visible = visible,
            enter = if (effects.reduceMotion) fadeIn() else fadeIn(Motion.enter()) + slideInVertically(Motion.enterOffset) { -it / 2 },
            exit = if (effects.reduceMotion) fadeOut() else fadeOut(Motion.enter()) + slideOutVertically(Motion.enterOffset) { -it / 2 },
        ) {
        GlassSurface(
            state = glass,
            modifier = Modifier
                .statusBarsPadding()
                .padding(horizontal = Spacing.screenEdge)
                .padding(top = Spacing.xs, bottom = Spacing.s)
                .fillMaxWidth()
                .height(GlassTopBarHeight),
            shape = Radii.pill,
            cornerRadius = GlassTopBarHeight / 2,
        ) {
            Row(Modifier.matchParentSize(), verticalAlignment = Alignment.CenterVertically) {
                if (navigationIcon != null) {
                    Spacer(Modifier.width(Spacing.xxs))
                    navigationIcon()
                } else {
                    Spacer(Modifier.width(Spacing.l))
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = Spacing.xxs)
                        .graphicsLayer { alpha = titleAlpha.coerceIn(0f, 1f) },
                )
                actions()
                Spacer(Modifier.width(Spacing.xxs))
            }
        }
        }
    }
}

/** The big title at the top of a list screen, with optional buttons on the right. It scrolls away. */
@Composable
fun LargeTitle(text: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(top = Spacing.xs, bottom = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = text,
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.weight(1f).padding(start = Spacing.xxs),
        )
        trailing()
    }
}

/** True once the large title (the first item) has scrolled out of view. */
@Composable
fun LazyListState.scrolledPastTitle(): State<Boolean> = remember(this) {
    derivedStateOf { firstVisibleItemIndex > 0 || firstVisibleItemScrollOffset > 48 }
}

/** Rows of one group look like one rounded card: round outer corners, small gaps between rows. */
fun groupShape(index: Int, count: Int): Shape {
    val big = Radii.largeDp
    val small = 6.dp
    return RoundedCornerShape(
        topStart = if (index == 0) big else small,
        topEnd = if (index == 0) big else small,
        bottomStart = if (index == count - 1) big else small,
        bottomEnd = if (index == count - 1) big else small,
    )
}

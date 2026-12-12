package app.zapfile.ui.design

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Shape

/*
 * "Container transform": a tapped card grows smoothly into the screen it opens, and shrinks
 * back into the card when you go back. Only looks: navigation itself is not changed.
 *
 * Every card has its own key (the same tool can show up twice on Home, in Favourites and in
 * Popular), and the tapped card's key is remembered in [CardTransition], so the tool screen
 * grows out of exactly the card that was tapped.
 */

/** Set by the app shell around all screens. Null in previews and tests: then nothing morphs. */
@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedScope = staticCompositionLocalOf<SharedTransitionScope?> { null }

/** The enter/exit animation of the screen this element is on. Set per screen by the app shell. */
val LocalScreenAnimationScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

/** Which card was tapped last, for example "pop_pdf-to-docx". Looks only; nothing else reads it. */
object CardTransition {
    var lastKey by mutableStateOf<String?>(null)

    /** The key the tool screen for [toolId] should grow from, if it was opened from a card. */
    fun keyFor(toolId: String): String? = lastKey?.takeIf { it.substringAfter('|') == toolId }

    fun key(section: String, toolId: String) = "$section|$toolId"
}

/**
 * Marks this element as one end of a morph called [key] (null: no morph). The other end is
 * the element with the same key on the next screen. With reduced motion it does nothing.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedContainer(key: String?, shape: Shape): Modifier {
    if (key == null || LocalEffects.current.reduceMotion) return this
    val shared = LocalSharedScope.current ?: return this
    val screen = LocalScreenAnimationScope.current ?: return this
    return with(shared) {
        this@sharedContainer.sharedBounds(
            sharedContentState = rememberSharedContentState(key = "container-$key"),
            animatedVisibilityScope = screen,
            enter = fadeIn(Motion.enter()),
            exit = fadeOut(Motion.enter()),
            boundsTransform = ContainerBounds,
            // Each end keeps its own layout and is only scaled while it morphs. Never squeezing a
            // screen into a card's size is both safer and lighter on the phone.
            resizeMode = SharedTransitionScope.ResizeMode.ScaleToBounds(),
            clipInOverlayDuringTransition = OverlayClip(shape),
        )
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
private val ContainerBounds = BoundsTransform { _: Rect, _: Rect -> spring(dampingRatio = 0.9f, stiffness = 380f) }

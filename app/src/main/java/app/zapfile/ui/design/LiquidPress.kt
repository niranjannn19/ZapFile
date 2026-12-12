package app.zapfile.ui.design

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role

/**
 * The "liquid press": while pressed, the element sinks a little with a soft spring and
 * gives a light tap. Pass the same [interactionSource] as the element's clickable.
 * With reduced motion it does not move; the tap follows the phone's own vibration settings.
 */
@Composable
fun Modifier.liquidPress(interactionSource: InteractionSource, pressedScale: Float = Motion.PRESSED_SCALE): Modifier {
    val effects = LocalEffects.current
    val view = LocalView.current
    val pressed by interactionSource.collectIsPressedAsState()
    LaunchedEffect(pressed) {
        if (pressed && effects.haptics) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }
    val scale by animateFloatAsState(
        targetValue = if (pressed && !effects.reduceMotion) pressedScale else 1f,
        animationSpec = Motion.press(),
        label = "liquidPress",
    )
    // The scale is read while drawing only, so pressing never recomposes the content.
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** clickable + ripple + [liquidPress] in one, for cards and tiles. */
@Composable
fun Modifier.pressClickable(
    enabled: Boolean = true,
    role: Role = Role.Button,
    onClickLabel: String? = null,
    onClick: () -> Unit,
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    return this
        .liquidPress(interaction)
        .clickable(
            interactionSource = interaction,
            indication = ripple(),
            enabled = enabled,
            role = role,
            onClickLabel = onClickLabel,
            onClick = onClick,
        )
}

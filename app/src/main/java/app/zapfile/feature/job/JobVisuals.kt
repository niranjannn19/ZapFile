package app.zapfile.feature.job

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.zapfile.R
import app.zapfile.ui.design.GlassState
import app.zapfile.ui.design.LocalEffects
import app.zapfile.ui.design.LocalGlassPalette
import app.zapfile.ui.design.glassBackdrop
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/*
 * Looks of the progress and result screen only. Nothing here talks to the conversion.
 */

/**
 * The page behind the progress and result cards: the calm gradient with two soft colour glows.
 * It is what the glass cards blur, so they look frosted. Drawn once; very cheap.
 */
@Composable
internal fun JobBackground(glass: GlassState, modifier: Modifier = Modifier) {
    val palette = LocalGlassPalette.current
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    Box(
        modifier
            .fillMaxSize()
            .glassBackdrop(glass)
            .drawBehind {
                drawRect(Brush.verticalGradient(listOf(palette.backgroundTop, palette.backgroundBottom)))
                drawCircle(
                    Brush.radialGradient(
                        listOf(primary.copy(alpha = 0.28f), Color.Transparent),
                        center = Offset(size.width * 0.2f, size.height * 0.3f),
                        radius = size.width * 0.7f,
                    ),
                    radius = size.width * 0.7f,
                    center = Offset(size.width * 0.2f, size.height * 0.3f),
                )
                drawCircle(
                    Brush.radialGradient(
                        listOf(tertiary.copy(alpha = 0.22f), Color.Transparent),
                        center = Offset(size.width * 0.85f, size.height * 0.62f),
                        radius = size.width * 0.6f,
                    ),
                    radius = size.width * 0.6f,
                    center = Offset(size.width * 0.85f, size.height * 0.62f),
                )
            },
    )
}

/**
 * A big ring that fills smoothly on a spring as the work goes on, with the percentage inside.
 * It never moves backwards. Before the first number arrives it spins, so it never looks stuck.
 */
@Composable
internal fun ProgressRing(percent: Int, modifier: Modifier = Modifier) {
    val reduceMotion = LocalEffects.current.reduceMotion
    // Hold the highest value seen, so a late or repeated update never makes the ring jump back.
    var highest by remember { mutableIntStateOf(0) }
    if (percent > highest) highest = percent.coerceAtMost(100)
    val shown by animateFloatAsState(
        targetValue = highest / 100f,
        animationSpec = if (reduceMotion) tween(0) else spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessVeryLow),
        label = "progressRing",
    )
    Box(modifier.size(168.dp), contentAlignment = Alignment.Center) {
        if (highest == 0) {
            CircularProgressIndicator(Modifier.fillMaxSize(), strokeWidth = 10.dp, strokeCap = StrokeCap.Round)
        } else {
            CircularProgressIndicator(
                progress = { shown.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxSize(),
                strokeWidth = 10.dp,
                strokeCap = StrokeCap.Round,
                trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                gapSize = 0.dp,
            )
        }
        Text(stringResource(R.string.job_percent, highest), style = MaterialTheme.typography.displaySmall)
    }
}

/**
 * The big icon at the top of a result. When [celebrate] is on, it pops in on a bouncy spring with
 * one soft ring pulse and one light "done" tap: once per result, not again on rotating the phone.
 * With reduced motion it simply appears.
 */
@Composable
internal fun ResultIcon(icon: ImageVector, tint: Color, celebrate: Boolean, modifier: Modifier = Modifier) {
    val reduceMotion = LocalEffects.current.reduceMotion
    val view = LocalView.current
    var played by rememberSaveable { mutableStateOf(false) }
    val animate = celebrate && !reduceMotion && !played
    val scale = remember { Animatable(if (animate) 0.4f else 1f) }
    val pulse = remember { Animatable(if (animate) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (celebrate && !played) {
            val feedback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.KEYBOARD_TAP
            view.performHapticFeedback(feedback)
        }
        if (animate) {
            coroutineScope {
                launch { scale.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 300f)) }
                launch { pulse.animateTo(1f, tween(700)) }
            }
        }
        played = true
    }
    Box(modifier.size(96.dp), contentAlignment = Alignment.Center) {
        // The soft ring that grows and fades around the tick.
        Canvas(Modifier.fillMaxSize()) {
            val p = pulse.value
            if (p < 1f) {
                drawCircle(
                    color = tint.copy(alpha = (1f - p) * 0.35f),
                    radius = size.minDimension / 2 * (0.6f + 0.4f * p),
                    style = Stroke(width = 6.dp.toPx()),
                )
            }
        }
        Icon(
            icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier
                .size(64.dp)
                .graphicsLayer {
                    val s = scale.value.coerceAtLeast(0f)
                    scaleX = s
                    scaleY = s
                },
        )
    }
}

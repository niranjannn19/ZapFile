package app.zapfile.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.zapfile.ui.design.GlassState
import app.zapfile.ui.design.GlassSurface
import app.zapfile.ui.design.LocalEffects
import app.zapfile.ui.design.Motion
import app.zapfile.ui.design.Radii
import app.zapfile.ui.design.Spacing
import app.zapfile.ui.design.liquidPress

/** One tab in the bottom bar. */
class NavBarItem(val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

/**
 * The floating glass bottom bar: a pill that blurs the screen behind it, with a soft
 * highlight that glides to the chosen tab on a spring. [selectedIndex] is -1 when no tab is chosen.
 */
@Composable
fun GlassNavigationBar(
    glass: GlassState,
    items: List<NavBarItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val effects = LocalEffects.current
    Box(
        modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = Spacing.m, vertical = Spacing.xs),
    ) {
        GlassSurface(
            state = glass,
            modifier = Modifier.fillMaxWidth().height(BarHeight),
            shape = Radii.pill,
            cornerRadius = BarHeight / 2,
        ) {
            BoxWithConstraints(Modifier.fillMaxSize().padding(IndicatorInset)) {
                val itemWidth = maxWidth / items.size
                // The highlight glides between tabs. With reduced motion it jumps.
                val indicatorX by animateDpAsState(
                    targetValue = itemWidth * selectedIndex.coerceAtLeast(0),
                    animationSpec = if (effects.reduceMotion) snap() else Motion.emphasized(),
                    label = "navIndicator",
                )
                if (selectedIndex >= 0) {
                    Box(
                        Modifier
                            .offset(x = indicatorX)
                            .width(itemWidth)
                            .fillMaxHeight()
                            .clip(Radii.pill)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                    )
                }
                Row(Modifier.fillMaxSize().selectableGroup()) {
                    items.forEachIndexed { index, item ->
                        NavTab(item, selected = index == selectedIndex, onClick = { onSelect(index) }, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun NavTab(item: NavBarItem, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val color by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "navTabColor",
    )
    Column(
        modifier = modifier
            .fillMaxHeight()
            .liquidPress(interaction, pressedScale = 0.92f)
            .clip(Radii.pill)
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.Tab,
                interactionSource = interaction,
                indication = ripple(),
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(if (selected) item.selectedIcon else item.icon, contentDescription = null, tint = color)
        Text(
            text = item.label,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = Spacing.xxs),
        )
    }
}

private val BarHeight = 68.dp
private val IndicatorInset = 6.dp

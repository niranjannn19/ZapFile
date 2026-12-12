package app.zapfile.feature.tools

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.zapfile.R
import app.zapfile.core.matrix.ConversionMatrix
import app.zapfile.core.model.Tool
import app.zapfile.core.model.ToolCategory
import app.zapfile.ui.FavouriteButton
import app.zapfile.ui.components.EmptyState
import app.zapfile.ui.components.GlassTopBar
import app.zapfile.ui.components.GlassTopBarSpace
import app.zapfile.ui.components.LargeTitle
import app.zapfile.ui.components.groupShape
import app.zapfile.ui.components.scrolledPastTitle
import app.zapfile.ui.components.SectionHeader
import app.zapfile.ui.components.ToolIcon
import app.zapfile.ui.components.categoryMorphKey
import app.zapfile.ui.design.AppBackground
import app.zapfile.ui.design.CardTransition
import app.zapfile.ui.design.LocalEffects
import app.zapfile.ui.design.Motion
import app.zapfile.ui.design.Radii
import app.zapfile.ui.design.Spacing
import app.zapfile.ui.design.glassBackdrop
import app.zapfile.ui.design.liquidPress
import app.zapfile.ui.design.rememberGlassState
import app.zapfile.ui.design.sharedContainer
import app.zapfile.ui.labelRes
import app.zapfile.ui.subtitleText
import app.zapfile.ui.titleText

/*
 * All Tools and one category's tools. Looks: the calm background, a large title that tucks away
 * as the list scrolls under a floating glass bar, and the tools in solid rounded groups so the
 * text stays easy to read. What is listed and what a tap does are unchanged.
 */

/** Every tool, grouped by category. [bottomPadding] keeps the last rows above the floating tab bar. */
@Composable
fun AllToolsScreen(matrix: ConversionMatrix, onToolClick: (String) -> Unit, bottomPadding: Dp = 0.dp) {
    val listState = rememberLazyListState()
    val glass = rememberGlassState()
    val scrolled by listState.scrolledPastTitle()
    val motion = rowMotion()
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().glassBackdrop(glass),
            contentPadding = PaddingValues(
                start = Spacing.screenEdge,
                end = Spacing.screenEdge,
                top = statusTop + Spacing.xs,
                bottom = bottomPadding + Spacing.m,
            ),
        ) {
            item(key = "title") { LargeTitle(stringResource(R.string.nav_all_tools)) }
            ToolCategory.entries.forEach { category ->
                val tools = matrix.toolsIn(category)
                item(key = "header_" + category.name) {
                    SectionHeader(text = stringResource(category.labelRes()), modifier = Modifier.padding(start = Spacing.xxs, top = Spacing.s))
                }
                if (tools.isEmpty()) {
                    item(key = "soon_" + category.name) {
                        Text(
                            text = stringResource(R.string.coming_soon),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = Spacing.xxs, vertical = Spacing.xs),
                        )
                    }
                } else {
                    itemsIndexed(tools, key = { _, tool -> category.name + "_" + tool.id }) { index, tool ->
                        ToolRow(
                            tool = tool,
                            onClick = { onToolClick(tool.id) },
                            sharedKey = CardTransition.key("all_" + category.name, tool.id),
                            shape = groupShape(index, tools.size),
                            modifier = Modifier.animateItem(fadeInSpec = motion.fade, placementSpec = motion.move, fadeOutSpec = motion.fade),
                        )
                    }
                }
            }
        }
        GlassTopBar(
            title = stringResource(R.string.nav_all_tools),
            glass = glass,
            scrolled = scrolled,
            visible = scrolled,
        )
    }
    }
}

/** The tools in one category, opened from the Categories row on Home. */
@Composable
fun CategoryScreen(
    matrix: ConversionMatrix,
    category: ToolCategory,
    onBack: () -> Unit,
    onToolClick: (String) -> Unit,
) {
    val tools = matrix.toolsIn(category)
    val listState = rememberLazyListState()
    val glass = rememberGlassState()
    val scrolled by listState.scrolledPastTitle()
    val motion = rowMotion()
    val title = stringResource(category.labelRes())
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    // Its own background, so it grows out of the category tile as a whole page.
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
    AppBackground(Modifier.fillMaxSize().sharedContainer(categoryMorphKey(category), Radii.medium)) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().glassBackdrop(glass),
            contentPadding = PaddingValues(
                start = Spacing.screenEdge,
                end = Spacing.screenEdge,
                top = statusTop + GlassTopBarSpace,
                bottom = navBottom + Spacing.m,
            ),
        ) {
            item(key = "title") { LargeTitle(title) }
            if (tools.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        icon = Icons.Outlined.HourglassEmpty,
                        title = stringResource(R.string.coming_soon),
                        message = stringResource(R.string.coming_soon_message),
                    )
                }
            } else {
                itemsIndexed(tools, key = { _, tool -> tool.id }) { index, tool ->
                    ToolRow(
                        tool = tool,
                        onClick = { onToolClick(tool.id) },
                        sharedKey = CardTransition.key("category", tool.id),
                        shape = groupShape(index, tools.size),
                        modifier = Modifier.animateItem(fadeInSpec = motion.fade, placementSpec = motion.move, fadeOutSpec = motion.fade),
                    )
                }
            }
        }
        GlassTopBar(
            title = title,
            glass = glass,
            scrolled = scrolled,
            titleVisible = scrolled,
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.back))
                }
            },
        )
    }
    }
}

/** Rows fade and glide into place on springs; with reduced motion they don't animate. */
private class RowMotion(val fade: FiniteAnimationSpec<Float>?, val move: FiniteAnimationSpec<IntOffset>?)

@Composable
private fun rowMotion(): RowMotion {
    val reduce = LocalEffects.current.reduceMotion
    return remember(reduce) { if (reduce) RowMotion(null, null) else RowMotion(Motion.enter(), Motion.enterOffset) }
}

/** One tool: solid, readable, with its star. Pressing sinks it a little with a light tap. */
@Composable
private fun LazyItemScope.ToolRow(tool: Tool, onClick: () -> Unit, sharedKey: String?, shape: Shape, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    ListItem(
        headlineContent = { Text(tool.titleText()) },
        supportingContent = { Text(tool.subtitleText()) },
        leadingContent = { ToolIcon(tool) },
        trailingContent = { FavouriteButton(tool.id) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = modifier
            .padding(bottom = 2.dp)
            .sharedContainer(sharedKey, shape)
            .liquidPress(interaction, pressedScale = 0.98f)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(interactionSource = interaction, indication = ripple()) {
                CardTransition.lastKey = sharedKey
                onClick()
            },
    )
}

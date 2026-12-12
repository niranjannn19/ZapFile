package app.zapfile.feature.openwith

import app.zapfile.ui.titleText
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.zapfile.R
import app.zapfile.ui.subtitleText
import app.zapfile.ui.design.sharedContainer
import app.zapfile.ui.design.rememberGlassState
import app.zapfile.ui.design.liquidPress
import app.zapfile.ui.design.glassBackdrop
import app.zapfile.ui.design.Spacing
import app.zapfile.ui.design.Radii
import app.zapfile.ui.design.Motion
import app.zapfile.ui.design.LocalEffects
import app.zapfile.ui.design.CardTransition
import app.zapfile.ui.design.AppBackground
import app.zapfile.ui.components.groupShape
import app.zapfile.ui.components.GlassTopBarSpace
import app.zapfile.ui.components.GlassTopBar
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.ripple
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ListItemDefaults
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import app.zapfile.convert.EngineRegistry
import app.zapfile.convert.FileInspector
import app.zapfile.convert.PickedFile
import app.zapfile.core.matrix.ConversionMatrix
import app.zapfile.core.model.Tool
import app.zapfile.core.options.supportsBatch
import app.zapfile.core.options.takesManyFiles
import app.zapfile.ui.components.EmptyState
import app.zapfile.ui.components.ToolIcon

/**
 * Shown when files are shared into the app ("Share" or "Open with" in another app).
 * Lists every tool that can use them, straight from the matrix.
 */
@Composable
fun OpenWithScreen(
    uris: List<String>,
    matrix: ConversionMatrix,
    engines: EngineRegistry,
    onClose: () -> Unit,
    onToolClick: (toolId: String, uris: List<String>) -> Unit,
) {
    val context = LocalContext.current
    val files by produceState<List<PickedFile>?>(null, uris) {
        value = uris.map { FileInspector.inspect(context, it.toUri()) }
    }

    // Looks: its own calm page with a floating glass bar; the file name on a solid card and the
    // tools as solid rows that grow into the tool screen when tapped. The flow itself is unchanged.
    val listState = rememberLazyListState()
    val glass = rememberGlassState()
    val reduceMotion = LocalEffects.current.reduceMotion
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
    AppBackground(Modifier.fillMaxSize()) {
        val picked = files
        if (picked == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else {
            val tools = toolsFor(picked, matrix)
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
                item(key = "file") {
                    Text(
                        text = picked.singleOrNull()?.name ?: stringResource(R.string.open_with_files, picked.size),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = Spacing.s)
                            .clip(Radii.large)
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(horizontal = Spacing.m, vertical = Spacing.s),
                    )
                }
                if (tools.isEmpty()) {
                    item(key = "none") {
                        EmptyState(
                            icon = Icons.Outlined.SearchOff,
                            title = stringResource(R.string.file_no_tools),
                            message = stringResource(
                                when {
                                    picked.any { !it.readable } -> R.string.file_unreadable
                                    picked.size > 1 -> R.string.open_with_none_for_many
                                    else -> R.string.file_unknown_type
                                },
                            ),
                        )
                    }
                } else {
                    if (picked.size > 1) {
                        item(key = "hint") {
                            Text(
                                stringResource(R.string.open_with_many_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = Spacing.xxs, bottom = Spacing.xs),
                            )
                        }
                    }
                    itemsIndexed(tools, key = { _, tool -> tool.id }) { index, tool ->
                        val shape = groupShape(index, tools.size)
                        val sharedKey = CardTransition.key("open", tool.id)
                        val interaction = remember { MutableInteractionSource() }
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            leadingContent = { ToolIcon(tool) },
                            headlineContent = { Text(tool.titleText()) },
                            supportingContent = {
                                Text(if (engines.isReady(tool)) tool.subtitleText() else stringResource(R.string.tool_coming_short))
                            },
                            modifier = Modifier
                                .then(
                                    if (reduceMotion) Modifier else Modifier.animateItem(
                                        fadeInSpec = Motion.enter(),
                                        placementSpec = Motion.enterOffset,
                                        fadeOutSpec = Motion.enter(),
                                    ),
                                )
                                .padding(bottom = 2.dp)
                                .sharedContainer(sharedKey, shape)
                                .liquidPress(interaction, pressedScale = 0.98f)
                                .clip(shape)
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .clickable(interactionSource = interaction, indication = ripple()) {
                                    CardTransition.lastKey = sharedKey
                                    onToolClick(tool.id, uris)
                                },
                        )
                    }
                }
            }
        }
        GlassTopBar(
            title = stringResource(R.string.open_with_title),
            glass = glass,
            scrolled = listState.canScrollBackward,
            navigationIcon = {
                IconButton(onClick = onClose) {
                    Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.back))
                }
            },
        )
    }
    }
}

/** Tools that accept every one of the files. With several files, only tools that take several. */
private fun toolsFor(files: List<PickedFile>, matrix: ConversionMatrix): List<Tool> {
    if (files.any { !it.readable }) return emptyList()
    val formats = files.map { it.format ?: return emptyList() }.distinct()
    val sdk = Build.VERSION.SDK_INT
    return matrix.tools
        .filter { tool -> formats.all { matrix.accepts(tool, it, sdk) } }
        .filter { files.size == 1 || it.takesManyFiles || it.supportsBatch }
}

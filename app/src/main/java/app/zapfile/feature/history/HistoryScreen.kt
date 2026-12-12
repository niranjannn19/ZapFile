package app.zapfile.feature.history

import android.content.Context
import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.zapfile.R
import app.zapfile.ui.design.rememberGlassState
import app.zapfile.ui.design.liquidPress
import app.zapfile.ui.design.glassBackdrop
import app.zapfile.ui.design.Spacing
import app.zapfile.ui.design.Radii
import app.zapfile.ui.design.Motion
import app.zapfile.ui.design.LocalEffects
import app.zapfile.ui.components.scrolledPastTitle
import app.zapfile.ui.components.LargeTitle
import app.zapfile.ui.components.GlassTopBar
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.ripple
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ListItemDefaults
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.animation.animateContentSize
import app.zapfile.history.HistoryItem
import app.zapfile.history.HistoryRepository
import app.zapfile.ui.FileActions
import app.zapfile.ui.components.EmptyState
import app.zapfile.ui.failureMessageRes
import kotlinx.coroutines.launch

/** Past conversions, newest first. Tap one to open it again. */
@Composable
fun HistoryScreen(history: HistoryRepository, bottomPadding: Dp = 0.dp) {
    val items by history.items.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { history.load() }

    // Looks: a large title that tucks into a floating glass bar; the list scrolls under it and under
    // the tab bar. Each entry is a solid rounded card.
    val listState = rememberLazyListState()
    val glass = rememberGlassState()
    val scrolled by listState.scrolledPastTitle()
    val reduceMotion = LocalEffects.current.reduceMotion
    val clearButton: @Composable () -> Unit = {
        if (items.isNotEmpty()) {
            TextButton(onClick = { confirmClear = true }) { Text(stringResource(R.string.history_clear_all)) }
        }
    }
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().glassBackdrop(glass),
            contentPadding = PaddingValues(
                start = Spacing.screenEdge,
                end = Spacing.screenEdge,
                top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + Spacing.xs,
                bottom = bottomPadding + Spacing.m,
            ),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            item(key = "title") { LargeTitle(stringResource(R.string.nav_history)) { clearButton() } }
            if (items.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        icon = Icons.Outlined.History,
                        title = stringResource(R.string.history_empty_title),
                        message = stringResource(R.string.history_empty_message),
                    )
                }
            } else {
                items(items, key = { it.id }) { item ->
                    HistoryRow(
                        item,
                        onRemove = { scope.launch { history.remove(item.id) } },
                        modifier = if (reduceMotion) Modifier else Modifier.animateItem(
                            fadeInSpec = Motion.enter(),
                            placementSpec = Motion.enterOffset,
                            fadeOutSpec = Motion.enter(),
                        ),
                    )
                }
            }
        }
        GlassTopBar(
            title = stringResource(R.string.nav_history),
            glass = glass,
            scrolled = scrolled,
            visible = scrolled,
            actions = { clearButton() },
        )
    }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.history_clear_title)) },
            text = { Text(stringResource(R.string.history_clear_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    scope.launch { history.clear() }
                }) { Text(stringResource(R.string.history_clear_all)) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** One past conversion as a solid rounded card (also used for "Recent" on Home). A batch opens up smoothly. */
@Composable
fun HistoryRow(item: HistoryItem, onRemove: (() -> Unit)?, modifier: Modifier = Modifier) {
    val reduceMotion = LocalEffects.current.reduceMotion
    val interaction = remember { MutableInteractionSource() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var menuOpen by remember { mutableStateOf(false) }
    var expanded by rememberSaveable(item.id) { mutableStateOf(false) }
    val isBatch = item.children.isNotEmpty()
    val ago = DateUtils.getRelativeTimeSpanString(item.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()

    Column(
        modifier
            .fillMaxWidth()
            .liquidPress(interaction, pressedScale = 0.98f)
            .clip(Radii.large)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .then(if (reduceMotion) Modifier else Modifier.animateContentSize(Motion.emphasized())),
    ) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = {
            if (item.success) Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            else Icon(Icons.Outlined.ErrorOutline, contentDescription = stringResource(R.string.history_failed), tint = MaterialTheme.colorScheme.error)
        },
        headlineContent = { Text(item.outputName ?: item.inputName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(
                if (item.success) stringResource(R.string.history_line, item.toolTitle, ago)
                else stringResource(failureMessageRes(item.failure)),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = if (onRemove != null) {
            {
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.history_more))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        if (item.success && !isBatch) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.open)) }, onClick = {
                                menuOpen = false
                                scope.launch { openOrSay(context, item, share = false) }
                            })
                            DropdownMenuItem(text = { Text(stringResource(R.string.share)) }, onClick = {
                                menuOpen = false
                                scope.launch { openOrSay(context, item, share = true) }
                            })
                        }
                        DropdownMenuItem(text = { Text(stringResource(R.string.history_remove)) }, onClick = {
                            menuOpen = false
                            onRemove()
                        })
                    }
                }
            }
        } else {
            null
        },
        modifier = Modifier.clickable(
            interactionSource = interaction,
            indication = ripple(),
            enabled = item.success || isBatch,
        ) {
            if (isBatch) expanded = !expanded else scope.launch { openOrSay(context, item, share = false) }
        },
    )
    // A batch opens up to show each file; tap a finished one to open it.
    if (isBatch && expanded) {
        item.children.forEach { child ->
            val childItem = item.copy(outputName = child.outputName, outputUri = child.outputUri, outputMime = child.outputMime, children = emptyList())
            ListItem(
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                leadingContent = {
                    Icon(
                        if (child.outputUri != null) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = if (child.outputUri != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                },
                headlineContent = { Text(child.outputName ?: child.inputName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = {
                    Text(
                        when {
                            child.skipped -> stringResource(R.string.batch_skipped)
                            child.failure != null -> stringResource(failureMessageRes(child.failure))
                            else -> child.inputName
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                modifier = Modifier
                    .padding(start = 32.dp)
                    .clickable(enabled = child.outputUri != null) { scope.launch { openOrSay(context, childItem, share = false) } },
            )
        }
    }
    }
}

/** Opens or shares a finished file, or says kindly that it is gone. */
private suspend fun openOrSay(context: Context, item: HistoryItem, share: Boolean) {
    val uri = item.outputUri?.toUri() ?: return
    val mime = item.outputMime ?: "*/*"
    // Folders (from Extract Archive) cannot be checked the same way, so they are just opened.
    if (mime != android.provider.DocumentsContract.Document.MIME_TYPE_DIR && !FileActions.exists(context, uri)) {
        Toast.makeText(context, R.string.file_gone, Toast.LENGTH_SHORT).show()
        return
    }
    if (share) FileActions.share(context, uri, mime) else FileActions.open(context, uri, mime)
}

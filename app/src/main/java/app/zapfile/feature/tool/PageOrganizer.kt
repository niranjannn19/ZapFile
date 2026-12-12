package app.zapfile.feature.tool

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.RotateLeft
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FirstPage
import androidx.compose.material.icons.automirrored.outlined.LastPage
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.zapfile.R
import app.zapfile.core.options.PageEdit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Small pictures of a PDF's pages, drawn only when they scroll into view and kept in a small cache,
 * so even a PDF with hundreds of pages stays light on memory. Android's PdfRenderer can draw
 * one page at a time, so drawing waits its turn.
 */
private class PageThumbnails(context: Context, uri: Uri) {
    private val descriptor: ParcelFileDescriptor? = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
    private val renderer: PdfRenderer? = descriptor?.let { runCatching { PdfRenderer(it) }.getOrNull() }
    private val lock = Mutex()
    private var closed = false

    /** About 16 MB of thumbnails at most. */
    private val cache = object : LruCache<Int, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap) = value.byteCount
    }

    val pageCount: Int get() = renderer?.pageCount ?: 0

    fun cached(page: Int): Bitmap? = cache.get(page)

    /** [page] starts at 0. */
    suspend fun load(page: Int): Bitmap? {
        cache.get(page)?.let { return it }
        return lock.withLock {
            cache.get(page)?.let { return@withLock it }
            withContext(Dispatchers.IO) {
                val pdf = renderer ?: return@withContext null
                if (closed) return@withContext null
                runCatching {
                    pdf.openPage(page).use { pdfPage ->
                        val width = THUMB_WIDTH
                        val height = (width * pdfPage.height.toFloat() / pdfPage.width.coerceAtLeast(1)).toInt().coerceIn(1, width * 3)
                        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(Color.WHITE)
                        pdfPage.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bitmap
                    }
                }.getOrNull()?.also { cache.put(page, it) }
            }
        }
    }

    suspend fun close() {
        lock.withLock {
            closed = true
            runCatching { renderer?.close() }
            runCatching { descriptor?.close() }
            cache.evictAll()
        }
    }

    companion object {
        const val THUMB_WIDTH = 240
    }
}

/**
 * Organize Pages: a full screen grid of page previews. Tap pages to select them, then move them,
 * turn them or remove them. "Done" hands back the new page list; nothing is saved until the person
 * taps the big button on the tool screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageOrganizer(
    uri: Uri,
    initial: List<PageEdit>,
    onDone: (List<PageEdit>) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val thumbnails = remember(uri) { PageThumbnails(context, uri) }
    DisposableEffect(thumbnails) {
        onDispose {
            // Closing waits for any page being drawn, off the main thread.
            CoroutineScope(Dispatchers.IO).launch { thumbnails.close() }
        }
    }
    val count = thumbnails.pageCount
    val pages = remember(uri) {
        mutableStateListOf<PageEdit>().apply {
            addAll(initial.ifEmpty { (1..count).map { PageEdit(it) } })
        }
    }
    // Selection by original page number, so it follows the page when it moves.
    val selected = remember(uri) { mutableStateListOf<Int>() }
    val haptics = LocalHapticFeedback.current
    var confirmDelete by remember { mutableStateOf(false) }

    fun isSelected(edit: PageEdit) = edit.page in selected

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            if (selected.isEmpty()) stringResource(R.string.organize_title)
                            else stringResource(R.string.organize_selected, selected.size),
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.cancel)) }
                    },
                    actions = {
                        IconButton(onClick = {
                            pages.clear()
                            pages.addAll((1..count).map { PageEdit(it) })
                            selected.clear()
                        }) { Icon(Icons.Outlined.Restore, contentDescription = stringResource(R.string.organize_reset)) }
                        TextButton(onClick = { onDone(pages.toList()) }, enabled = pages.isNotEmpty()) {
                            Text(stringResource(R.string.organize_done))
                        }
                    },
                )
            },
            bottomBar = {
                BottomAppBar {
                    val any = selected.isNotEmpty()
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        IconButton(onClick = { moveToStart(pages, selected) }, enabled = any) {
                            Icon(Icons.Outlined.FirstPage, contentDescription = stringResource(R.string.organize_move_first))
                        }
                        IconButton(onClick = { moveEarlier(pages, selected) }, enabled = any) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.organize_move_earlier))
                        }
                        IconButton(onClick = { moveLater(pages, selected) }, enabled = any) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = stringResource(R.string.organize_move_later))
                        }
                        IconButton(onClick = { moveToEnd(pages, selected) }, enabled = any) {
                            Icon(Icons.AutoMirrored.Outlined.LastPage, contentDescription = stringResource(R.string.organize_move_last))
                        }
                        IconButton(onClick = { turn(pages, selected, 270) }, enabled = any) {
                            Icon(Icons.AutoMirrored.Outlined.RotateLeft, contentDescription = stringResource(R.string.page_turn_left))
                        }
                        IconButton(onClick = { turn(pages, selected, 90) }, enabled = any) {
                            Icon(Icons.AutoMirrored.Outlined.RotateRight, contentDescription = stringResource(R.string.page_turn_right))
                        }
                        IconButton(onClick = { confirmDelete = true }, enabled = any && selected.size < pages.size) {
                            Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.organize_remove))
                        }
                    }
                }
            },
        ) { padding ->
            if (count == 0) {
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.organize_cant_preview), modifier = Modifier.padding(24.dp))
                }
                return@Scaffold
            }
            Column(Modifier.fillMaxSize().padding(padding)) {
                Text(
                    stringResource(R.string.organize_instructions),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                // Long-press a page and drag it to a new place. The grid scrolls by itself near the edges.
                val gridState = rememberLazyGridState()
                val reorder = rememberReorderableLazyGridState(gridState) { from, to ->
                    pages.add(to.index, pages.removeAt(from.index))
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 104.dp),
                    state = gridState,
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(pages, key = { _, edit -> edit.page }) { position, edit ->
                        ReorderableItem(reorder, key = edit.page) { dragging ->
                            PageCell(
                                thumbnails = thumbnails,
                                edit = edit,
                                position = position + 1,
                                selected = isSelected(edit),
                                lifted = dragging,
                                onClick = { if (edit.page in selected) selected.remove(edit.page) else selected.add(edit.page) },
                                modifier = Modifier.longPressDraggableHandle(
                                    onDragStarted = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
                                ),
                            )
                        }
                    }
                }
            }
        }

        if (confirmDelete) {
            AlertDialog(
                onDismissRequest = { confirmDelete = false },
                text = { Text(pluralStringResource(R.plurals.organize_remove_confirm, selected.size, selected.size)) },
                confirmButton = {
                    TextButton(onClick = {
                        confirmDelete = false
                        pages.removeAll { it.page in selected }
                        selected.clear()
                    }) { Text(stringResource(R.string.organize_remove)) }
                },
                dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
            )
        }
    }
}

@Composable
private fun PageCell(
    thumbnails: PageThumbnails,
    edit: PageEdit,
    position: Int,
    selected: Boolean,
    lifted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bitmap by produceState(thumbnails.cached(edit.page - 1), edit.page) {
        value = thumbnails.load(edit.page - 1)
    }
    val description = stringResource(R.string.organize_page_description, position, edit.page)
    Column(
        modifier = modifier
            .graphicsLayer {
                // A page being dragged is lifted a little, so it is clear which one moves.
                val grow = if (lifted) 1.06f else 1f
                scaleX = grow
                scaleY = grow
                alpha = if (lifted) 0.9f else 1f
            }
            .semantics { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.75f)
                .border(
                    if (selected) BorderStroke(3.dp, MaterialTheme.colorScheme.primary)
                    else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    RoundedCornerShape(8.dp),
                )
                .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(8.dp))
                .clickable(onClick = onClick)
                .padding(6.dp),
            contentAlignment = Alignment.Center,
        ) {
            val picture = bitmap
            if (picture == null) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            } else {
                Image(
                    bitmap = picture.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(if (edit.rotation % 180 != 0) 12.dp else 0.dp)
                        .rotate(edit.rotation.toFloat()),
                )
            }
            if (selected) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.TopEnd).size(26.dp),
                ) {
                    Icon(
                        Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(2.dp),
                    )
                }
            }
        }
        Text(
            if (position == edit.page) "$position" else stringResource(R.string.organize_page_was, position, edit.page),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

// ---- Moving and turning the selected pages ----

private fun moveEarlier(pages: MutableList<PageEdit>, selected: List<Int>) {
    for (i in 1 until pages.size) {
        if (pages[i].page in selected && pages[i - 1].page !in selected) pages.add(i - 1, pages.removeAt(i))
    }
}

private fun moveLater(pages: MutableList<PageEdit>, selected: List<Int>) {
    for (i in pages.size - 2 downTo 0) {
        if (pages[i].page in selected && pages[i + 1].page !in selected) pages.add(i + 1, pages.removeAt(i))
    }
}

private fun moveToStart(pages: MutableList<PageEdit>, selected: List<Int>) {
    val (chosen, others) = pages.partition { it.page in selected }
    pages.clear()
    pages.addAll(chosen + others)
}

private fun moveToEnd(pages: MutableList<PageEdit>, selected: List<Int>) {
    val (chosen, others) = pages.partition { it.page in selected }
    pages.clear()
    pages.addAll(others + chosen)
}

private fun turn(pages: MutableList<PageEdit>, selected: List<Int>, degrees: Int) {
    for (i in pages.indices) {
        if (pages[i].page in selected) pages[i] = pages[i].copy(rotation = Math.floorMod(pages[i].rotation + degrees, 360))
    }
}

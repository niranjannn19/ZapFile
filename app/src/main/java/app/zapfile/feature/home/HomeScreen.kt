package app.zapfile.feature.home

import app.zapfile.ui.design.CardTransition
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import app.zapfile.ui.design.GlassSurface
import app.zapfile.ui.design.LocalEffects
import app.zapfile.ui.design.LocalGlassPalette
import app.zapfile.ui.design.Motion
import app.zapfile.ui.design.Radii
import app.zapfile.ui.design.Spacing
import app.zapfile.ui.design.glassBackdrop
import app.zapfile.ui.design.rememberGlassState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.zapfile.R
import app.zapfile.ui.LocalFavourites
import app.zapfile.core.matrix.ConversionMatrix
import app.zapfile.core.model.ToolCategory
import app.zapfile.core.search.SearchIndex
import app.zapfile.feature.history.HistoryRow
import app.zapfile.history.HistoryRepository
import app.zapfile.settings.SearchHistoryRepository
import app.zapfile.ui.components.CategoryTile
import app.zapfile.ui.components.EmptyState
import app.zapfile.ui.components.SearchField
import app.zapfile.ui.components.SectionHeader
import app.zapfile.ui.components.ToolCard
import kotlinx.coroutines.launch

private val StickerToolIds = listOf("image-to-sticker", "video-to-sticker", "gif-to-sticker")

/** The ten cards in "Popular", in order. Each id is a tool the matrix builds. */
private val PopularToolIds = listOf(
    "image-to-sticker", "video-to-sticker", "gif-to-sticker",
    "pdf-to-docx", "docx-to-pdf", "jpg-to-png", "heic-to-jpg", "image-to-pdf",
    "compress-pdf", "compress-image",
)

/**
 * Home, top to bottom: search bar, Popular grid, Categories row, Recent files.
 * While the user types, the sections are replaced by live search results.
 */
@Composable
fun HomeScreen(
    matrix: ConversionMatrix,
    searchIndex: SearchIndex,
    searchHistory: SearchHistoryRepository,
    history: HistoryRepository,
    onToolClick: (String) -> Unit,
    onCategoryClick: (ToolCategory) -> Unit,
    bottomPadding: Dp = 0.dp,
) {
    val recentFiles by history.items.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { history.load() }
    // Two cards side by side on most phones. With very large text, cards get wider, so fewer fit per row.
    val cardMinWidth = 140.dp * LocalDensity.current.fontScale.coerceIn(1f, 2f)
    var query by rememberSaveable { mutableStateOf("") }
    val results = remember(query) { searchIndex.search(query) }
    val popular = remember(matrix) { PopularToolIds.mapNotNull { matrix.tool(it) } }
    val stickerTools = remember(matrix) { StickerToolIds.mapNotNull { matrix.tool(it) } }
    val recentSearches by searchHistory.recent.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    val favourites = LocalFavourites.current

    // Opening a tool from search remembers what was typed, for the "Recent searches" chips.
    val openFromSearch: (String) -> Unit = { toolId ->
        val typed = query
        scope.launch { searchHistory.remember(typed) }
        onToolClick(toolId)
    }

    // The title and the glass search bar float above the list. When the list scrolls, the title
    // tucks away and the cards slide under the frosted search bar.
    val gridState = rememberLazyGridState()
    val glass = rememberGlassState()
    val effects = LocalEffects.current
    val palette = LocalGlassPalette.current
    val atTop by remember { derivedStateOf { gridState.firstVisibleItemIndex == 0 && gridState.firstVisibleItemScrollOffset < 8 } }
    var searchFocused by remember { mutableStateOf(false) }
    var headerHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val headerHeightDp = with(density) { headerHeight.toDp() }
    // Cards fade and glide into place when the list changes (for example while typing a search).
    val itemFade: FiniteAnimationSpec<Float>? = if (effects.reduceMotion) null else Motion.enter()
    val itemMove: FiniteAnimationSpec<IntOffset>? = if (effects.reduceMotion) null else Motion.enterOffset

    // See-through, so the calm gradient shows; text keeps the normal colour for light and dark mode.
    Scaffold(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground) { padding ->
        Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(minSize = cardMinWidth),
            modifier = Modifier.fillMaxSize().glassBackdrop(glass),
            contentPadding = PaddingValues(
                start = Spacing.screenEdge,
                end = Spacing.screenEdge,
                top = padding.calculateTopPadding() + headerHeightDp + Spacing.s,
                bottom = padding.calculateBottomPadding() + bottomPadding + Spacing.m,
            ),
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            if (query.isNotBlank()) {
                if (results.isEmpty()) {
                    fullWidth {
                        EmptyState(
                            icon = Icons.Outlined.SearchOff,
                            title = stringResource(R.string.search_no_results_title),
                            message = stringResource(R.string.search_no_results_message),
                        )
                    }
                } else {
                    items(results, key = { "result_" + it.id }) { tool ->
                        ToolCard(tool = tool, onClick = { openFromSearch(tool.id) }, sharedKey = CardTransition.key("res", tool.id), modifier = Modifier.animateItem(fadeInSpec = itemFade, placementSpec = itemMove, fadeOutSpec = itemFade))
                    }
                }
            } else {
                fullWidth {
                    SearchChips(
                        recent = recentSearches,
                        onPick = { query = it },
                        onClear = { scope.launch { searchHistory.clear() } },
                    )
                }

                // Starred tools come first; the row is hidden until something is starred.
                val starred = favourites.ids.mapNotNull { matrix.tool(it) }
                if (starred.isNotEmpty()) {
                    fullWidth { SectionHeader(stringResource(R.string.home_favourites)) }
                    items(starred, key = { "fav_" + it.id }) { tool ->
                        ToolCard(tool = tool, onClick = { onToolClick(tool.id) }, sharedKey = CardTransition.key("fav", tool.id), modifier = Modifier.animateItem(fadeInSpec = itemFade, placementSpec = itemMove, fadeOutSpec = itemFade))
                    }
                }

                if (stickerTools.isNotEmpty()) {
                    fullWidth { SectionHeader("WhatsApp Sticker Maker") }
                    items(stickerTools, key = { "stk_" + it.id }) { tool ->
                        ToolCard(tool = tool, onClick = { onToolClick(tool.id) }, sharedKey = CardTransition.key("stk", tool.id), modifier = Modifier.animateItem(fadeInSpec = itemFade, placementSpec = itemMove, fadeOutSpec = itemFade))
                    }
                }

                fullWidth { SectionHeader(stringResource(R.string.home_popular)) }
                items(popular, key = { it.id }) { tool ->
                    ToolCard(tool = tool, onClick = { onToolClick(tool.id) }, sharedKey = CardTransition.key("pop", tool.id), modifier = Modifier.animateItem(fadeInSpec = itemFade, placementSpec = itemMove, fadeOutSpec = itemFade))
                }

                fullWidth { SectionHeader(stringResource(R.string.home_categories)) }
                fullWidth {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(ToolCategory.entries) { category ->
                            CategoryTile(category = category, onClick = { onCategoryClick(category) })
                        }
                    }
                }

                fullWidth { SectionHeader(stringResource(R.string.home_recent)) }
                val recent = recentFiles.filter { it.success }.take(3)
                if (recent.isEmpty()) {
                    fullWidth {
                        EmptyState(
                            icon = Icons.Outlined.History,
                            title = stringResource(R.string.recent_empty_title),
                            message = stringResource(R.string.recent_empty_message),
                        )
                    }
                } else {
                    recent.forEach { item ->
                        fullWidth { HistoryRow(item, onRemove = null) }
                    }
                }
            }
        }

        // A soft veil under the status bar and search bar once the list scrolls, so cards fade out behind them.
        val veil by animateFloatAsState(if (atTop) 0f else 1f, animationSpec = Motion.enter(), label = "homeVeil")
        Box(
            Modifier
                .fillMaxWidth()
                .height(padding.calculateTopPadding() + Spacing.xs + SearchBarHeight + Spacing.m)
                .graphicsLayer { alpha = veil.coerceIn(0f, 1f) }
                .background(
                    Brush.verticalGradient(
                        0f to palette.backgroundTop,
                        0.55f to palette.backgroundTop.copy(alpha = 0.9f),
                        1f to palette.backgroundTop.copy(alpha = 0f),
                    ),
                ),
        )
        // The same soft fade at the bottom, behind the floating tab bar and the phone's own buttons.
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(bottomPadding + Spacing.l)
                .background(Brush.verticalGradient(listOf(palette.backgroundBottom.copy(alpha = 0f), palette.backgroundBottom))),
        )

        Column(
            Modifier
                .padding(top = padding.calculateTopPadding())
                .padding(horizontal = Spacing.screenEdge)
                .padding(top = Spacing.xs)
                // Measured once with the title showing: the list always starts below the full header.
                .onSizeChanged { if (it.height > headerHeight) headerHeight = it.height },
        ) {
            AnimatedVisibility(
                visible = atTop,
                enter = if (effects.reduceMotion) fadeIn() else expandVertically(Motion.emphasized()) + fadeIn(Motion.enter()),
                exit = if (effects.reduceMotion) fadeOut() else shrinkVertically(Motion.emphasized()) + fadeOut(Motion.enter()),
            ) {
                Text(
                    text = stringResource(R.string.home_title),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.padding(bottom = Spacing.s),
                )
            }
            // The search bar grows a little when tapped, on a spring.
            val inset by animateDpAsState(
                if (searchFocused && !effects.reduceMotion) 0.dp else Spacing.xxs,
                animationSpec = Motion.emphasized(),
                label = "searchInset",
            )
            GlassSurface(
                state = glass,
                // A spring can overshoot a little; padding must never go below zero.
                modifier = Modifier.padding(horizontal = inset.coerceAtLeast(0.dp)).fillMaxWidth(),
                shape = Radii.pill,
                cornerRadius = SearchBarHeight / 2,
            ) {
                SearchField(
                    query = query,
                    onQueryChange = { query = it },
                    // Pressing the keyboard's search key opens the best match straight away.
                    onSearch = { results.firstOrNull()?.let { openFromSearch(it.id) } },
                    modifier = Modifier.onFocusChanged { searchFocused = it.isFocused },
                )
            }
        }
        }
    }
}

private val SearchBarHeight = 56.dp


/** One quiet row under the search bar: your recent searches, or a few ideas if you have none yet. */
@Composable
private fun SearchChips(
    recent: List<String>,
    onPick: (String) -> Unit,
    onClear: () -> Unit,
) {
    val suggestions = stringArrayResource(R.array.search_suggestions).toList()
    val showingRecent = recent.isNotEmpty()
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(if (showingRecent) R.string.search_recent else R.string.search_try),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (showingRecent) {
                TextButton(onClick = onClear) { Text(stringResource(R.string.search_clear_recent)) }
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(if (showingRecent) recent else suggestions) { text ->
                SuggestionChip(
                    onClick = { onPick(text) },
                    label = { Text(text) },
                    icon = if (showingRecent) {
                        { Icon(Icons.Outlined.History, contentDescription = null) }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

/** A grid item that spans the whole row (for headers, the search bar, and so on). */
private fun LazyGridScope.fullWidth(content: @Composable () -> Unit) {
    item(span = { GridItemSpan(maxLineSpan) }) { content() }
}

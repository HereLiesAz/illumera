package com.hereliesaz.illumera.ui.search

import com.hereliesaz.illumera.ui.navigation.openNavDrawer
import com.hereliesaz.illumera.ui.navigation.focus.FocusMemory
import com.hereliesaz.illumera.ui.navigation.focus.RestoreFocusOnResume
import com.hereliesaz.illumera.ui.navigation.focus.focusMemoryRoot
import com.hereliesaz.illumera.ui.navigation.focus.rememberFocusMemory
import com.hereliesaz.illumera.ui.navigation.focus.restorableFocus
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.MaterialTheme as TvMaterialTheme
import com.hereliesaz.illumera.data.model.stremio.MetaItem
import com.hereliesaz.illumera.data.model.ProfileEntity
import com.hereliesaz.illumera.ui.components.LumeraBackground
import com.hereliesaz.illumera.ui.components.LumeraCard
import com.hereliesaz.illumera.ui.home.ViewMoreCard
import com.hereliesaz.illumera.ui.util.rememberIsTvDevice
import com.hereliesaz.illumera.data.taste.withoutHidden
import com.hereliesaz.illumera.ui.util.touchClick
import kotlinx.coroutines.delay

private const val PREVIEW_COUNT = 3
private val RESULT_POSTER_WIDTH = 118.dp
private val RESULT_POSTER_WIDTH_TOP_NAV = 116.dp
private val RESULT_POSTER_HEIGHT = 208.dp
private val RESULT_POSTER_HEIGHT_TOP_NAV = 150.dp

@Composable
fun SearchScreen(
    entryRequester: FocusRequester, // Drawer -> Keyboard
    drawerRequester: FocusRequester, // Left -> Drawer
    viewModel: SearchViewModel = hiltViewModel(),
    currentProfile: ProfileEntity?,
    onMovieClick: (MetaItem) -> Unit,
    onViewMore: (title: String, items: List<MetaItem>) -> Unit = { _, _ -> },
    watchedIds: Set<String> = emptySet(),
    // This entry's place: the poster ("poster:<id>") or "view more" card
    // ("view_more_movies" / "view_more_series") that opened the page above it.
    focusMemory: FocusMemory = rememberFocusMemory()
) {
    val rawState by viewModel.state.collectAsStateWithLifecycle()
    val hiddenIds by viewModel.hiddenIds.collectAsStateWithLifecycle()
    val state = remember(rawState, hiddenIds) { rawState.withoutHiddenTitles(hiddenIds) }
    val keyboardController = LocalSoftwareKeyboardController.current

    // Internal Requesters
    val recentSearchesEntryRequester = remember { FocusRequester() }

    val isTopNav = currentProfile?.navPosition == "top"

    // Whether focus is in the results pane (below the search field) — TV layout only.
    var isResultsFocused by remember { mutableStateOf(false) }

    // Whether focus is on the search field — TV layout only.
    var isFieldFocused by remember { mutableStateOf(false) }

    // The first card of the first result row. The results are entered by naming it: the search
    // field lives in the same pane, so asking the pane for focus while on the field does nothing.
    val firstResultRequester = remember { FocusRequester() }

    // The rail: the top bar on a top-nav profile, the side menu otherwise.
    fun goToRail() {
        if (isTopNav) runCatching { drawerRequester.requestFocus() } else drawerRequester.openNavDrawer()
    }

    // Into the recent searches while nothing is typed, into the results otherwise.
    fun enterContent() {
        val target = if (state.query.isEmpty() && state.recentSearches.isNotEmpty()) {
            recentSearchesEntryRequester
        } else firstResultRequester
        runCatching { target.requestFocus() }
    }

    // SEARCH: with nothing typed it goes to the recent searches; with a query it runs it now
    // (no waiting for the typing debounce) and goes to the results as soon as they are in.
    var awaitedQuery by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(awaitedQuery, state.completedQuery, state.isLoading) {
        val awaited = awaitedQuery ?: return@LaunchedEffect
        // Only the results of the query that was asked for; an older query's are not them.
        if (state.isLoading || state.completedQuery != awaited) return@LaunchedEffect
        awaitedQuery = null
        if (state.results.isNotEmpty()) runCatching { firstResultRequester.requestFocus() }
    }

    // BACK: Search is a main screen, so Back first unwinds the search itself — leave the results
    // for the field, leave the field for the rail. (While the system keyboard is up, Back closes
    // it first and never reaches this handler.) Once focus is on the rail, this handler stands
    // down and the main-root Back (MainRootBackHandler) opens the menu.
    BackHandler(enabled = isResultsFocused || isFieldFocused) {
        // The field is inside the results Box, so both flags can be true while it has focus.
        // Treat field focus as the inner-most destination and leave Search from there.
        if (isFieldFocused) goToRail()
        else if (isResultsFocused) runCatching { entryRequester.requestFocus() }
        else goToRail()
    }

    // Back from a Details page or the grid lands on the card that opened it; a fresh
    // Search starts on the field.
    RestoreFocusOnResume(
        memory = focusMemory,
        fallback = entryRequester,
        enabled = !state.isLoading,
        // Posters are keyed by id: a result that is gone has no neighbour, so the field.
        neighbour = { null }
    )

    val isTv = rememberIsTvDevice()
    val topPadding = if (isTopNav) 48.dp else 0.dp
    val startPadding = if (isTopNav) 50.dp else 90.dp

    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusMemoryRoot(focusMemory)
    ) {
        LumeraBackground {
        if (!isTv) {
            TouchSearchLayout(
                state = state,
                viewModel = viewModel,
                currentProfile = currentProfile,
                onMovieClick = onMovieClick,
                watchedIds = watchedIds
            )
            return@LumeraBackground
        }
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = startPadding, end = 50.dp, bottom = 0.dp),
            horizontalArrangement = Arrangement.spacedBy(40.dp)
        ) {

            // --- RIGHT PANE: RESULTS ---
            val searchBarHeight = 48.dp
            val density = LocalDensity.current

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(top = 20.dp + topPadding)
                    .onFocusChanged { isResultsFocused = it.hasFocus }
                    .focusGroup()
            ) {
                // CONTENT AREA (behind header)
                if (state.isLoading) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                } else if (state.results.isEmpty() && state.query.isNotEmpty() && state.searchFailed) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Search failed — check your connection", color = MaterialTheme.colorScheme.onBackground.copy(0.5f))
                    }
                } else if (state.results.isEmpty() && state.query.isNotEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("No results for \"${state.query}\"", color = MaterialTheme.colorScheme.onBackground.copy(0.5f))
                    }
                } else if (state.query.isEmpty()) {
                    if (state.recentSearches.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Search for movies, series, and more", color = MaterialTheme.colorScheme.onBackground.copy(0.3f))
                        }
                    } else {
                        RecentSearchesList(
                            queries = state.recentSearches,
                            onSelect = { viewModel.selectRecentSearch(it) },
                            entryRequester = recentSearchesEntryRequester,
                            onLeft = ::goToRail,
                            headerHeight = searchBarHeight,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                } else {
                    val posterWidth = if (isTopNav) RESULT_POSTER_WIDTH_TOP_NAV else RESULT_POSTER_WIDTH
                    val posterHeight = if (isTopNav) RESULT_POSTER_HEIGHT_TOP_NAV else RESULT_POSTER_HEIGHT
                    // Results: static layout, two category rows that fill the space
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = searchBarHeight + 4.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // ═══════════════════════════════════════
                        // MOVIES SECTION
                        // ═══════════════════════════════════════
                        if (state.movies.isNotEmpty()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Movies",
                                    style = TvMaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = MaterialTheme.colorScheme.onBackground.copy(0.9f),
                                    modifier = Modifier.padding(bottom = if (isTopNav) 12.dp else 4.dp)
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(top = if (isTopNav) 6.dp else 2.dp),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    // Up from the first row goes to the search field.
                                    val blockUp = Modifier.onPreviewKeyEvent { event ->
                                        if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) {
                                            runCatching { entryRequester.requestFocus() }
                                            true
                                        } else false
                                    }
                                    val moviePreview = state.movies.take(PREVIEW_COUNT)
                                    moviePreview.forEachIndexed { index, movie ->
                                        LumeraCard(
                                            title = movie.name,
                                            posterUrl = movie.poster,
                                            onClick = { onMovieClick(movie) },
                                            mediaItem = movie,
                                            isWatched = movie.id in watchedIds,
                                            modifier = Modifier
                                                .width(posterWidth)
                                                .height(posterHeight)
                                                .then(blockUp)
                                                .then(if (index == 0) Modifier.focusRequester(firstResultRequester) else Modifier)
                                                .restorableFocus("poster:${movie.id}", focusMemory)
                                        )
                                    }

                                    // ViewMore card for Movies
                                    ViewMoreCard(
                                        onClick = { onViewMore("Movies", state.movies) },
                                        modifier = Modifier
                                            .width(posterWidth)
                                            .height(posterHeight)
                                            .then(blockUp)
                                            .restorableFocus("view_more_movies", focusMemory)
                                    )
                                }
                            }
                        }

                        // ═══════════════════════════════════════
                        // SERIES SECTION
                        // ═══════════════════════════════════════
                        if (state.series.isNotEmpty()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Series",
                                    style = TvMaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = MaterialTheme.colorScheme.onBackground.copy(0.9f),
                                    modifier = Modifier.padding(bottom = if (isTopNav) 12.dp else 4.dp)
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(top = if (isTopNav) 6.dp else 2.dp),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    val seriesPreview = state.series.take(PREVIEW_COUNT)
                                    seriesPreview.forEachIndexed { index, series ->
                                        LumeraCard(
                                            title = series.name,
                                            posterUrl = series.poster,
                                            onClick = { onMovieClick(series) },
                                            mediaItem = series,
                                            modifier = Modifier
                                                .width(posterWidth)
                                                .height(posterHeight)
                                                .then(
                                                    if (index == 0 && state.movies.isEmpty()) {
                                                        Modifier.focusRequester(firstResultRequester)
                                                    } else Modifier
                                                )
                                                .restorableFocus("poster:${series.id}", focusMemory)
                                        )
                                    }

                                    // ViewMore card for Series
                                    ViewMoreCard(
                                        onClick = { onViewMore("Series", state.series) },
                                        modifier = Modifier
                                            .width(posterWidth)
                                            .height(posterHeight)
                                            .restorableFocus("view_more_series", focusMemory)
                                    )
                                }
                            }
                        }
                    }
                }

                // ══════════════════════════════════════════════════════════════
                // FIXED SEARCH BAR HEADER - Overlays content with gradient fade
                // ══════════════════════════════════════════════════════════════
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopStart)
                        .zIndex(10f)
                        .layout { measurable, constraints ->
                            val extraPx = 20.dp.roundToPx()
                            val placeable = measurable.measure(
                                constraints.copy(maxWidth = constraints.maxWidth + extraPx * 2)
                            )
                            layout(constraints.maxWidth, placeable.height) {
                                placeable.place(-extraPx, 0)
                            }
                        }
                ) {
                    // Gradient background
                    val backgroundColor = MaterialTheme.colorScheme.background
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(searchBarHeight + 32.dp)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        backgroundColor,
                                        backgroundColor.copy(alpha = 0.95f),
                                        backgroundColor.copy(alpha = 0.7f),
                                        backgroundColor.copy(alpha = 0.3f),
                                        Color.Transparent
                                    ),
                                    startY = 0f,
                                    endY = with(density) { (searchBarHeight + 32.dp).toPx() }
                                )
                            )
                    )

                    // Search bar content
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(searchBarHeight)
                    ) {
                        Icon(
                            Icons.Default.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(16.dp))

                        val voiceSearch = rememberVoiceSearchLauncher { spoken ->
                            keyboardController?.hide()
                            viewModel.onQueryChange(spoken)
                            awaitedQuery = spoken
                            viewModel.searchNow()
                        }
                        // The system keyboard, as everywhere else in the app: OK on the field
                        // brings it up, Search on it runs the query.
                        BasicTextField(
                            value = state.query,
                            onValueChange = { viewModel.onQueryChange(it) },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(entryRequester)
                                .onFocusChanged { isFieldFocused = it.isFocused }
                                .onPreviewKeyEvent { event ->
                                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    when (event.key) {
                                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                            try { keyboardController?.show() } catch (_: Exception) { }
                                            true
                                        }
                                        Key.DirectionLeft -> { goToRail(); true }
                                        Key.DirectionUp -> {
                                            if (isTopNav) runCatching { drawerRequester.requestFocus() }
                                            true
                                        }
                                        Key.DirectionDown -> { enterContent(); true }
                                        else -> false
                                    }
                                },
                            textStyle = MaterialTheme.typography.headlineMedium.copy(
                                color = MaterialTheme.colorScheme.onBackground,
                                fontWeight = FontWeight.Normal
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.onBackground),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    keyboardController?.hide()
                                    if (state.query.isBlank()) {
                                        if (state.recentSearches.isNotEmpty()) enterContent()
                                    } else if (state.completedQuery == state.query && !state.isLoading &&
                                        state.results.isNotEmpty()
                                    ) {
                                        // Already answered: re-running would pull the row out from under focus.
                                        enterContent()
                                    } else {
                                        awaitedQuery = state.query
                                        viewModel.searchNow()
                                    }
                                }
                            ),
                            decorationBox = { innerTextField ->
                                Box(contentAlignment = Alignment.CenterStart) {
                                    if (state.query.isEmpty()) {
                                        Text(
                                            text = "Type to search...",
                                            style = MaterialTheme.typography.headlineMedium.copy(
                                                fontSize = 20.sp,
                                                fontWeight = FontWeight.Normal
                                            ),
                                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f)
                                        )
                                    }
                                    innerTextField()
                                }
                            }
                        )
                        if (voiceSearch != null) {
                            IconButton(
                                onClick = voiceSearch,
                                // Down from the mic enters the row at its start, not at whatever sits below.
                                modifier = Modifier.onPreviewKeyEvent { event ->
                                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                                        enterContent()
                                        true
                                    } else false
                                }
                            ) {
                                Icon(
                                    Icons.Default.Mic,
                                    contentDescription = "Voice search",
                                    tint = MaterialTheme.colorScheme.onBackground
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

/**
 * Touch layout for phones/tablets. The TV layout's fixed 240dp keyboard column plus its
 * paddings only fits on TV-sized canvases — on a phone it leaves no room for results. Touch
 * devices already have a system keyboard, so this drops the on-screen keyboard column
 * entirely and stacks search bar / results vertically instead.
 */
@Composable
private fun TouchSearchLayout(
    state: SearchViewModel.SearchState,
    viewModel: SearchViewModel,
    currentProfile: ProfileEntity?,
    onMovieClick: (MetaItem) -> Unit,
    watchedIds: Set<String>
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val isTopNav = currentProfile?.navPosition == "top"
    val topPadding = if (isTopNav) 48.dp else 16.dp

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 20.dp, end = 20.dp, top = topPadding)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
            Icon(
                Icons.Default.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            BasicTextField(
                value = state.query,
                onValueChange = { viewModel.onQueryChange(it) },
                modifier = Modifier.weight(1f),
                textStyle = MaterialTheme.typography.headlineSmall.copy(
                    color = MaterialTheme.colorScheme.onBackground,
                    fontWeight = FontWeight.Normal
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.onBackground),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = { keyboardController?.hide() }
                ),
                decorationBox = { innerTextField ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (state.query.isEmpty()) {
                            Text(
                                text = "Type to search...",
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f)
                            )
                        }
                        innerTextField()
                    }
                }
            )
            val voiceSearch = rememberVoiceSearchLauncher { spoken ->
                keyboardController?.hide()
                viewModel.onQueryChange(spoken)
            }
            if (voiceSearch != null) {
                IconButton(onClick = voiceSearch) {
                    Icon(
                        Icons.Default.Mic,
                        contentDescription = "Voice search",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
                state.query.isNotEmpty() && state.results.isEmpty() && state.searchFailed -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Search failed — check your connection", color = MaterialTheme.colorScheme.onBackground.copy(0.5f))
                    }
                }
                state.query.isNotEmpty() && state.results.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("No results for \"${state.query}\"", color = MaterialTheme.colorScheme.onBackground.copy(0.5f))
                    }
                }
                state.query.isNotEmpty() -> {
                    TouchResultsGrid(
                        items = state.movies + state.series,
                        watchedIds = watchedIds,
                        onItemClick = onMovieClick
                    )
                }
                state.recentSearches.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Search for movies, series, and more", color = MaterialTheme.colorScheme.onBackground.copy(0.3f))
                    }
                }
                else -> {
                    RecentSearchesList(
                        queries = state.recentSearches,
                        onSelect = { viewModel.selectRecentSearch(it) },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

@Composable
private fun TouchResultsGrid(
    items: List<MetaItem>,
    watchedIds: Set<String>,
    onItemClick: (MetaItem) -> Unit,
    onLoadMore: (() -> Unit)? = null
) {
    val gridState = rememberLazyGridState()
    val lastVisibleIndex = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
    LaunchedEffect(lastVisibleIndex, items.size) {
        if (onLoadMore != null && items.isNotEmpty() && lastVisibleIndex >= items.size - 12) {
            onLoadMore()
        }
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 110.dp),
        state = gridState,
        contentPadding = PaddingValues(bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(items, key = { it.id }) { item ->
            LumeraCard(
                title = item.name,
                posterUrl = item.poster,
                onClick = { onItemClick(item) },
                mediaItem = item,
                isWatched = item.id in watchedIds,
                modifier = Modifier.aspectRatio(2f / 3f)
            )
        }
    }
}

@Composable
private fun RecentSearchesList(
    queries: List<String>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    headerHeight: Dp = 0.dp,
    entryRequester: FocusRequester? = null,
    onLeft: (() -> Unit)? = null
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = headerHeight + 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        item {
            Text(
                text = "Recent Searches",
                style = TvMaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onBackground.copy(0.9f),
                modifier = Modifier.padding(bottom = 8.dp)
            )
        }
        itemsIndexed(queries, key = { _, query -> query }) { index, query ->
            val leftInterceptor = if (onLeft != null) {
                Modifier.onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionLeft) {
                        onLeft()
                        true
                    } else false
                }
            } else Modifier

            RecentSearchRow(
                query = query,
                onClick = { onSelect(query) },
                modifier = Modifier
                    .fillMaxWidth()
                    .then(leftInterceptor)
                    .then(if (index == 0 && entryRequester != null) Modifier.focusRequester(entryRequester) else Modifier)
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun RecentSearchRow(
    query: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = modifier.touchClick(onClick = onClick),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = MaterialTheme.colorScheme.onBackground.copy(0.05f),
            focusedContainerColor = MaterialTheme.colorScheme.onBackground.copy(0.15f)
        )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Icon(
                Icons.Default.History,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onBackground.copy(if (isFocused) 0.8f else 0.5f),
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = query,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isFocused) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onBackground.copy(0.8f)
            )
        }
    }
}

/** Search results without the titles the viewer removed with the card menu. */
internal fun SearchViewModel.SearchState.withoutHiddenTitles(hidden: Set<String>): SearchViewModel.SearchState =
    if (hidden.isEmpty()) this else copy(
        results = results.withoutHidden(hidden) { it.id },
        movies = movies.withoutHidden(hidden) { it.id },
        series = series.withoutHidden(hidden) { it.id }
    )

package com.hereliesaz.illumera.ui.home

import com.hereliesaz.illumera.data.taste.dismissedAt
import com.hereliesaz.illumera.ui.utils.CardImages
import com.hereliesaz.illumera.ui.utils.ImagePrefetcher
import com.hereliesaz.illumera.ui.utils.backdropDecodeSize
import com.hereliesaz.illumera.ui.navigation.focus.FocusMemory
import com.hereliesaz.illumera.ui.navigation.focus.LocalFocusMemory
import com.hereliesaz.illumera.ui.navigation.focus.RestoreFocusOnResume
import com.hereliesaz.illumera.ui.navigation.focus.focusMemoryRoot
import com.hereliesaz.illumera.ui.navigation.focus.rememberFocusMemory
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem as PlayerMediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.media3.ui.AspectRatioFrameLayout
import com.hereliesaz.illumera.ui.audio.rememberCinematicAudioPreferences
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.hereliesaz.illumera.R
import com.hereliesaz.illumera.data.model.ProfileEntity
import com.hereliesaz.illumera.data.model.WatchHistoryEntity
import com.hereliesaz.illumera.data.model.stremio.MetaItem
import com.hereliesaz.illumera.domain.DashboardTab
import com.hereliesaz.illumera.domain.HeroConfig
import com.hereliesaz.illumera.domain.HubGroupRow
import com.hereliesaz.illumera.domain.CategoryRow
import com.hereliesaz.illumera.domain.HomeRowItem
import com.hereliesaz.illumera.domain.ScreenGenreRows
import com.hereliesaz.illumera.domain.heroFor
import com.hereliesaz.illumera.domain.HERO_DISABLED_MARKER
import com.hereliesaz.illumera.ui.components.LumeraBackground
import com.hereliesaz.illumera.ui.components.LumeraCard
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job

/**
 * Empty genre rows stay mounted to preserve TV focus history, but cannot own
 * Hero-return focus. Only a row with an actual focusable card qualifies.
 */
internal fun firstFocusableCinematicRowIndex(
    rows: List<IndexedValue<HomeRowItem>>
): Int? = rows.firstOrNull { indexed ->
    when (val row = indexed.value) {
        is CategoryRow -> row.items.isNotEmpty()
        is HubGroupRow -> row.items.isNotEmpty()
        else -> false
    }
}?.index

/**
 * What the visible-rows loader depends on: each row's id in order (a non-category row is null).
 * Equal while rows only gain, lose or change titles, so the effect keyed on it keeps running.
 */
internal fun rowOrderKeyOf(rows: List<IndexedValue<HomeRowItem>>): List<String?> =
    rows.map { (it.value as? CategoryRow)?.id }

/**
 * What the ahead-of-focus art preload depends on: each category row's id with the ids and
 * backdrops of the first [ART_PRELOAD_ITEMS] titles. A title arriving past those, or a change to
 * the others, leaves it equal; a new backdrop for one of them does not.
 */
internal fun artPreloadKeyOf(rows: List<IndexedValue<HomeRowItem>>): List<Any?> =
    rows.map { indexed ->
        (indexed.value as? CategoryRow)?.let { row ->
            listOf(row.id) + row.items.take(ART_PRELOAD_ITEMS).flatMap { listOf(it.id, it.background) }
        }
    }

private const val DPAD_REPEAT_INTERVAL_HORIZONTAL_MS = 60L
private const val DPAD_REPEAT_INTERVAL_VERTICAL_MS = 70L
private const val PREVIEW_NAVIGATION_IDLE_MS = 750L

@Composable
fun HomeScreen(
    tab: DashboardTab,
    entryRequester: FocusRequester,
    drawerRequester: FocusRequester,
    viewModel: HomeViewModel = hiltViewModel(),
    mediaActions: com.hereliesaz.illumera.ui.components.MediaActionsViewModel = hiltViewModel(),
    currentProfile: ProfileEntity?,
    onMovieClick: (MetaItem) -> Unit,
    onViewMore: (String, List<MetaItem>, String) -> Unit = { _, _, _ -> }
) {
    // What this tab shows, ready-made: filtered, sorted and personal rows are derived once per
    // data change in the ViewModel (off the main thread), not rebuilt here on every recomposition.
    val displayFlow = remember(tab, currentProfile?.id, viewModel) {
        viewModel.displayState(tab, currentProfile?.id)
    }
    val state by displayFlow.collectAsStateWithLifecycle()
    val continueWatchingReady by viewModel.continueWatchingReady.collectAsStateWithLifecycle()
    // The remembered card is its own flow: a focus move must not re-emit the rows.
    val rememberedFocusKey by viewModel.lastFocusedKey.collectAsStateWithLifecycle()
    val personalRowSettings by viewModel.personalRowSettings.collectAsStateWithLifecycle()
    val approvedSeeds by viewModel.approvedSeeds.collectAsStateWithLifecycle()
    val seedVotes = remember(tab, approvedSeeds, viewModel, mediaActions) {
        if (tab != DashboardTab.HOME) null
        else SeedVotes(
            approvedSeeds,
            onApprove = { seed, type, title ->
                // A thumbs vote is a Like / Don't like verdict: the card menu's rating path writes
                // the local taste and the Trakt rating (queued on failure).
                val verdict = viewModel.approveSeed(seed)
                if (verdict.change) mediaActions.setTaste(com.hereliesaz.illumera.ui.components.MediaActionTarget(id = seed, type = type, title = title), verdict.taste)
            },
            onReject = { seed, type, title ->
                val verdict = viewModel.rejectSeed(seed)
                if (verdict.change) mediaActions.setTaste(com.hereliesaz.illumera.ui.components.MediaActionTarget(id = seed, type = type, title = title), verdict.taste)
            }
        )
    }
    // Sort chosen on a streaming-service row's header, by row id.
    val rowSortOrders by viewModel.rowSortOrders.collectAsStateWithLifecycle()
    val rowSorts = remember(rowSortOrders, viewModel) { RowSorts(rowSortOrders, viewModel::setRowSortOrder) }
    // Hide Watched on each row's header: the viewer's choice by row id, else the tab's default.
    val hideWatchedRows by viewModel.hideWatchedRows.collectAsStateWithLifecycle()
    val rowWatchedFilter = remember(hideWatchedRows, tab, viewModel) {
        RowWatchedFilter(hideWatchedRows, tab == DashboardTab.HOME, viewModel::setRowHideWatched)
    }
    val genreContext = LocalContext.current
    // One buffered trailer, for the title after the one now playing.
    val trailerPreloader = remember { TrailerPreloader(genreContext.applicationContext) }
    DisposableEffect(trailerPreloader) { onDispose { trailerPreloader.release() } }
    // The trailer held ready for the next title is speculation: the first thing given back when
    // memory runs short.
    DisposableEffect(trailerPreloader, viewModel) {
        val registration = viewModel.memoryMonitor.register(
            com.hereliesaz.illumera.data.memory.MemoryRank.SPECULATIVE_PREVIEW
        ) { trailerPreloader.release() }
        onDispose { registration.close() }
    }
    val displayState = state
    // All discovery tabs share the non-configurable cinematic row hierarchy:
    // inactive landscape rails and portrait cards only in the focused row.
    val layoutMode = "cinematic"
    val isTopNav = currentProfile?.navPosition == "top"
    val cinematicAudio = rememberCinematicAudioPreferences(currentProfile?.id)
    val isLandscapeContinueWatching = currentProfile?.continueWatchingShape == "landscape"
    // 120dp clears the side NavDrawer (80dp collapsed) plus a comfortable margin on a
    // wide/TV screen; on a phone that margin alone eats a third of the available width,
    // so trim it down there while still clearing the drawer.
    val isCompactHome = LocalConfiguration.current.screenWidthDp < 600
    val startPadding = when {
        isTopNav -> 50.dp
        isCompactHome -> 96.dp
        else -> 120.dp
    }

    val screenName = remember(tab) {
        when (tab) {
            DashboardTab.HOME -> "home"
            DashboardTab.MOVIES -> "movies"
            DashboardTab.SERIES -> "series"
        }
    }

    // During tab switch, ignore persisted focus/scroll until this tab is actually loaded.
    // This avoids one-frame carry-over from the previous tab.
    val isCurrentTabLoaded = state.loadedScreen == screenName && state.loadedProfileId == currentProfile?.id
    val lastFocusedKey = if (isCurrentTabLoaded) rememberedFocusKey else null
    val rowScrollPositions = if (isCurrentTabLoaded) viewModel.getRowScrollPositions(screenName) else emptyMap()
    val verticalScrollPosition = if (isCurrentTabLoaded) viewModel.getVerticalScrollPosition(screenName) else Pair(0, 0)

    // Back is the main-root Back (MainRootBackHandler): Home has no in-screen Back steps.
    // The viewer's place (focused row item, row and vertical scroll) lives in the shared
    // HomeViewModel, since rows recycle and refresh, and the rows attach entryRequester to the
    // remembered item (or its nearest neighbour, resolveRowRestoreIndex). This FocusMemory is
    // the trigger: it restores on resume, and when a refresh re-keys or drops the focused card
    // it goes back to that card's key (or the row's nearest card) before entryRequester.
    val focusMemory = rememberFocusMemory()

    // Directional input is never held hostage by network trailer extraction.
    // Mark navigation busy on the very first D-pad key event. The poster
    // artwork remains visible while all outstanding previews are cancelled;
    // only after the user stops browsing may trailer resolution begin.
    val navigationScope = rememberCoroutineScope()
    val resumePreviewJob = remember { arrayOfNulls<Job>(1) }
    var isNavigating by remember(screenName) { mutableStateOf(false) }
    DisposableEffect(screenName) {
        onDispose { resumePreviewJob[0]?.cancel() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusMemoryRoot(focusMemory)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown &&
                    event.key in setOf(Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown)
                ) {
                    isNavigating = true
                    resumePreviewJob[0]?.cancel()
                    resumePreviewJob[0] = navigationScope.launch {
                        delay(PREVIEW_NAVIGATION_IDLE_MS)
                        isNavigating = false
                    }
                }
                false // Never consume a navigation event at screen level.
            }
    ) {
        LumeraBackground {
        // One stable reference: a new lambda each pass would restart every preview.
        val startsAtMidpoint = remember(viewModel) { viewModel::startsAtMidpoint }
        CompositionLocalProvider(
            com.hereliesaz.illumera.ui.components.LocalWatchedIds provides state.watchedIds,
            // The rows tag their cards with their focus keys, so a refresh that re-keys or drops
            // the focused card can put focus back on it (or its neighbour).
            LocalFocusMemory provides focusMemory,
            LocalTrailerPreloader provides trailerPreloader,
            LocalPreviewStartsAtMidpoint provides startsAtMidpoint,
            // Thumbs up / down on the personal rows' seed titles (Home tab only).
            LocalSeedVotes provides seedVotes,
            // Sort chips on the streaming-service rows' headers.
            LocalRowSorts provides rowSorts,
            LocalRowWatchedFilter provides rowWatchedFilter
            // The shimmer clock is provided once at the app root (MainActivity).
        ) {
        // LOGIC: If we are just starting OR the ViewModel is loading, show the Loading Box.
        // This box accepts focus immediately, which forces the NavDrawer to collapse.
        if (state.isLoading || state.loadedScreen != screenName || state.loadedProfileId != currentProfile?.id) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .focusRequester(entryRequester)
                    .focusable()
            ) {
                // Something to look at while the first rows load, not a blank screen.
                androidx.compose.material3.CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center).size(36.dp),
                    color = Color.White.copy(alpha = 0.6f),
                    strokeWidth = 2.dp
                )
            }
        } else {
            // DATA IS READY: Show Content
            val hasInProgressHistory = remember(state.history, state.seriesNextUp) {
                state.history.any { !it.watched && it.hasPlaybackEvidence() } || state.seriesNextUp.any { !it.isComplete }
            }
            if (layoutMode == "cinematic") {
                val heroConfig = currentProfile?.heroFor(tab) ?: HeroConfig(null, 10, 0)
                val heroItems = remember(displayState.heroRow, displayState.rows, heroConfig.posterCount, heroConfig.categoryId) {
                    if (heroConfig.categoryId == HERO_DISABLED_MARKER) emptyList() else
                        (displayState.heroRow?.items?.takeIf { it.isNotEmpty() } ?: displayState.rows.firstOrNull { it.items.isNotEmpty() }?.items)
                            .orEmpty().take(heroConfig.posterCount)
                }
                val persistentPreview = cinematicAudio.persistentPreview
                CinematicLayout(
                    // The persistent preview replaces the Hero: it occupies the Hero's place
                    // and opens on the Hero's first title until a card takes focus.
                    heroItems = if (persistentPreview) emptyList() else heroItems,
                    persistentPreview = persistentPreview,
                    previewSeed = heroItems.firstOrNull()
                        ?: displayState.rows.firstOrNull { it.items.isNotEmpty() }?.items?.firstOrNull(),
                    heroAutoScrollSeconds = heroConfig.autoScrollSeconds,
                    resolveTrailer = viewModel::resolveTrailer,
                    autoPlayPreviews = cinematicAudio.autoPlayPreviews && !isNavigating,
                    previewSound = cinematicAudio.previewSound,
                    startPadding = startPadding,
                    isTopNav = isTopNav,
                    state = displayState,
                    continueWatchingReady = continueWatchingReady,
                    onMovieClick = onMovieClick,
                    onViewMore = onViewMore,
                    onHubClick = { hubItem ->
                        viewModel.openHub(hubItem) { title, items ->
                            onViewMore(title, items, hubItem.categoryId)
                        }
                    },
                    onLoadMore = { configId -> viewModel.requestRowItems(configId) },
                    onRowsVisible = viewModel::onRowsVisible,
                    onRowFocused = viewModel::onRowFocused,
                    onArtNeeded = viewModel::ensureMetadataFallback,
                    entryRequester = entryRequester,
                    drawerRequester = drawerRequester,
                    focusMemory = focusMemory,
                    lastFocusedKey = lastFocusedKey,
                    rowScrollPositions = rowScrollPositions,
                    verticalScrollPosition = verticalScrollPosition,
                    historyScrollAdjustment = if (viewModel.needsHistoryScrollAdjustment(hasInProgressHistory, screenName)) 1 else 0,
                    onFocusChange = { viewModel.setLastFocusedKey(it, screenName) },
                    onScrollPositionChange = { key, pos -> viewModel.setRowScrollPosition(key, pos, screenName) },
                    onVerticalScrollChange = { viewModel.setVerticalScrollPosition(it, hasInProgressHistory, screenName) },
                    onPreviewItemVisible = { viewModel.ensureMetadataFallback(it); viewModel.ensureTmdbEnrichment(it) }
                )
            } else {
                val heroConfig = currentProfile?.heroFor(tab) ?: HeroConfig(null, 10, 0)
                val heroItems = remember(displayState.heroRow, heroConfig.posterCount, heroConfig.categoryId) {
                    if (heroConfig.categoryId == HERO_DISABLED_MARKER) emptyList() else displayState.heroRow?.items?.take(heroConfig.posterCount) ?: emptyList()
                }

                SimpleLayout(
                    startPadding = startPadding,
                    isTopNav = isTopNav,
                    state = displayState,
                    continueWatchingReady = continueWatchingReady,
                    heroItems = heroItems,
                    heroAutoScrollSeconds = heroConfig.autoScrollSeconds,
                    onMovieClick = onMovieClick,
                    onViewMore = onViewMore,
                    onHubClick = { hubItem ->
                        viewModel.openHub(hubItem) { title, items ->
                            onViewMore(title, items, hubItem.categoryId)
                        }
                    },
                    onLoadMore = { configId -> viewModel.requestRowItems(configId) },
                    entryRequester = entryRequester,
                    drawerRequester = drawerRequester,
                    focusMemory = focusMemory,
                    lastFocusedKey = lastFocusedKey,
                    rowScrollPositions = rowScrollPositions,
                    verticalScrollPosition = verticalScrollPosition,
                    historyScrollAdjustment = if (
                        viewModel.needsHistoryScrollAdjustment(hasInProgressHistory, screenName) &&
                        (heroItems.isEmpty() || verticalScrollPosition.first > 0)
                    ) 1 else 0,
                    onFocusChange = { viewModel.setLastFocusedKey(it, screenName) },
                    onScrollPositionChange = { key, pos -> viewModel.setRowScrollPosition(key, pos, screenName) },
                    onVerticalScrollChange = { viewModel.setVerticalScrollPosition(it, hasInProgressHistory, screenName) },
                    onHeroItemVisible = { viewModel.ensureMetadataFallback(it); viewModel.ensureTmdbEnrichment(it) },
                    isLandscapeContinueWatching = isLandscapeContinueWatching
                )
            }
        }
        } // CompositionLocalProvider
    }
}
}

/** How long focus waits for Continue Watching's data before it gives up and settles anyway. */
internal const val CONTINUE_WATCHING_FOCUS_WAIT_MS = 2_000L

/**
 * Whether the screen may place focus yet. Rows come from a cache and are ready before watch
 * history and next-up have reported; focusing then lands on the first catalog row ("New") and
 * stays there when Continue Watching appears above it. Waits for [ready], at most
 * [CONTINUE_WATCHING_FOCUS_WAIT_MS], so a source that never reports cannot leave the screen
 * without focus.
 */
@Composable
internal fun rememberContinueWatchingFocusGate(ready: Boolean, screen: String?): Boolean {
    var waited by remember(screen) { mutableStateOf(false) }
    LaunchedEffect(screen) {
        delay(CONTINUE_WATCHING_FOCUS_WAIT_MS)
        waited = true
    }
    return ready || waited
}

/** Restore a row's portrait geometry only for its actual focus owner. */
internal fun isCinematicRowActive(
    focusedRowKey: String?,
    rowKey: String,
    restoredCardKey: String?,
    cardKeyPrefix: String
): Boolean = focusedRowKey == rowKey ||
    (focusedRowKey == null && restoredCardKey?.startsWith(cardKeyPrefix) == true)

/** Height covers the 210dp poster, its 1.05x focus scale, and a safety margin. */
internal fun cinematicRailHeight(active: Boolean): Dp = if (active) 238.dp else 116.dp

/** Reserve actual space after expanded artwork, rather than drawing onto the next heading. */
internal fun cinematicRailTrailingSpace(active: Boolean): Dp = if (active) 8.dp else 0.dp

/** Cards per row whose cinematic art is resolved and decoded ahead of focus. */
// A full-screen 1080p backdrop is ~8 MB of graphics memory; preloading dozens at once exhausted it
// on low-memory TV boxes and took the whole device down. The in-row preview now decodes only the
// ~373x210dp it covers (~0.6 MB at 1.33 density), so 3 per row x the visible rows + 1 is ~10 MB.
// Only the persistent preview fills the screen: its preload is capped at ART_PRELOAD_FULL_SIZE_MAX
// in total (2 x ~8 MB = ~16 MB), at most about half of the image cache (15% of the 256-512 MB large
// heap class is 38-77 MB), so the visible cards stay cached; it was ~15 x 8 MB = ~120 MB.
private const val ART_PRELOAD_ITEMS = 3
private const val ART_PRELOAD_FULL_SIZE_MAX = 2
private const val ART_PRELOAD_ROWS_AHEAD = 1

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun CinematicLayout(
    heroItems: List<MetaItem>,
    heroAutoScrollSeconds: Int,
    resolveTrailer: suspend (MetaItem) -> String?,
    autoPlayPreviews: Boolean,
    previewSound: Boolean,
    startPadding: androidx.compose.ui.unit.Dp,
    isTopNav: Boolean,
    state: HomeViewModel.HomeState,
    onMovieClick: (MetaItem) -> Unit,
    onViewMore: (String, List<MetaItem>, String) -> Unit,
    onHubClick: (com.hereliesaz.illumera.domain.HubItem) -> Unit,
    onLoadMore: (String) -> Unit,
    entryRequester: FocusRequester,
    drawerRequester: FocusRequester,
    focusMemory: FocusMemory,
    lastFocusedKey: String?,
    rowScrollPositions: Map<String, Pair<Int, Int>>,
    verticalScrollPosition: Pair<Int, Int>,
    historyScrollAdjustment: Int,
    onFocusChange: (String) -> Unit,
    onScrollPositionChange: (String, Pair<Int, Int>) -> Unit,
    onVerticalScrollChange: (Pair<Int, Int>) -> Unit,
    onPreviewItemVisible: (MetaItem) -> Unit,
    // Which rows are on screen (and which are next below), and which card the viewer is on:
    // what the loader follows.
    onRowsVisible: (List<String>, List<String>) -> Unit = { _, _ -> },
    onRowFocused: (String, Int) -> Unit = { _, _ -> },
    // Resolves a title's backdrop/metadata when the catalog entry lacks it.
    onArtNeeded: (MetaItem) -> Unit = {},
    // Persistent layout: rows stay landscape and the focused card's art, details and trailer
    // fill a fixed Hero-sized preview above them, instead of expanding inline.
    persistentPreview: Boolean = false,
    previewSeed: MetaItem? = null,
    continueWatchingReady: Boolean = true
) {
    // Focused title and the one after it in its row (for trailer preloading / auto-advance).
    var previewFocus by remember(state.loadedScreen) { mutableStateOf<Pair<MetaItem, MetaItem?>?>(null) }
    // The row only controls whether its active poster expands inline.
    // The Hero is an ordinary LazyColumn item, never a sticky header.
    var activeCinematicRow by remember(state.loadedScreen) { mutableStateOf<String?>(null) }

    // Cache the history items transformation to avoid allocating new list on every recomposition
    // Stable key: only rebuild when items/order/watched-state change, not when images update
    val historyKey = remember(state.history) {
        state.history.map { "${it.id}:${it.watched}:${it.lastWatched}:${it.poster != null}" }
    }
    val nextUpKey = remember(state.seriesNextUp) {
        state.seriesNextUp.map { "${it.seriesId}:${it.isComplete}:${it.nextSeason}:${it.nextEpisode}:${it.updatedAt}:${it.poster != null}" }
    }
    val historyItems = remember(historyKey, nextUpKey, state.dismissedContinueWatching) {
        buildContinueWatchingItems(state.history, state.seriesNextUp, state.dismissedContinueWatching)
    }

    // Empty genres have no focusable row. Preserve the original index for
    // persisted poster keys while assigning compact indices to LazyColumn.
    // A genre may become empty when canonical metadata moves its final title.
    // Once a row has been shown, keep its key mounted until the screen changes:
    // disposing/remounting focused LazyColumn rows produces a focus crash.
    val revealedGenres = remember(state.loadedScreen, state.loadedProfileId) {
        mutableStateListOf<String>()
    }
    state.mixedRows.forEach { row ->
        if (row is CategoryRow && row.items.isNotEmpty() && row.id !in revealedGenres) {
            revealedGenres.add(row.id)
        }
    }
    // Rows that never had content are not composed at all: they take no space and
    // cannot trap the D-pad. Their first fetch is started here instead of by the
    // (absent) row item. Revealed rows stay mounted (see above) even if emptied.
    val requestedEmptyRows = remember(state.loadedScreen, state.loadedProfileId) { mutableSetOf<String>() }
    LaunchedEffect(state.mixedRows) {
        state.mixedRows.forEach { row ->
            if (row is CategoryRow && row.items.isEmpty() &&
                row.id.startsWith("catalog-home:") && requestedEmptyRows.add(row.id)
            ) onLoadMore(row.id)
        }
    }
    // A row Hide watched emptied asks for more titles once per change: nothing focusable is left
    // in it to trigger paging, so the screen does it.
    val requestedHiddenRows = remember(state.loadedScreen, state.loadedProfileId) { mutableSetOf<String>() }
    LaunchedEffect(state.mixedRows) {
        state.mixedRows.forEach { row ->
            if (row is CategoryRow && row.items.isEmpty() && row.hiddenCount > 0 &&
                requestedHiddenRows.add("${row.id}#${row.hiddenCount}")
            ) onLoadMore(row.id)
        }
    }
    // Preserve original poster indices while ranking rows for the active profile.
    val visibleMixedRows = remember(
        state.mixedRows, state.loadedScreen, state.watchedIds, state.likedIds, revealedGenres.size
    ) {
        val original = state.mixedRows.withIndex().filter { (_, row) ->
            when (row) {
                // A row emptied by Hide watched stays (as placeholders), never drops out and back in.
                is CategoryRow -> row.items.isNotEmpty() || row.hiddenCount > 0 || row.id in revealedGenres
                is HubGroupRow -> row.items.isNotEmpty()
                else -> true
            }
        }
        if (state.loadedScreen in setOf("movies", "series")) {
            original.sortedWith(
                compareByDescending<IndexedValue<HomeRowItem>> { indexed ->
                    val row = indexed.value
                    if (row is CategoryRow) ScreenGenreRows.affinityScore(
                        row.items, state.watchedIds, state.likedIds
                    ) else if (row is HubGroupRow && row.id.startsWith("streaming_")) Int.MAX_VALUE
                    else Int.MIN_VALUE
                }.thenBy { it.index }
            )
        } else {
            // Personal rows are appended (so their indices never shift catalog rows' focus
            // keys) but shown first, right under Continue Watching.
            original.sortedBy { if (it.value.id.startsWith("personal:")) 0 else 1 }
        }
    }
    val firstFocusableRowIndex = remember(visibleMixedRows) {
        firstFocusableCinematicRowIndex(visibleMixedRows)
    }
    // With no focusable row (all genre rows still empty) nothing could take focus and the
    // screen trapped D-pad and Back. Hand focus to the navigation drawer instead.
    LaunchedEffect(firstFocusableRowIndex, state.isLoading, state.loadedScreen) {
        if (firstFocusableRowIndex == null && !state.isLoading && state.loadedScreen != null) {
            delay(1_500)
            runCatching { drawerRequester.requestFocus() }
        }
    }
    // All visible rows (including Hub spacers) participate in vertical order.
    // Only media rails register cards, so navigation into a Hub/Hero keeps its
    // original focus behavior instead of jumping over that row.
    val verticalFocusCoordinator = remember(state.loadedScreen) {
        CinematicVerticalFocusCoordinator()
    }
    val verticalRowOrder = remember(historyItems, visibleMixedRows) {
        buildList {
            if (historyItems.isNotEmpty()) add(-1)
            visibleMixedRows.forEach { add(it.index) }
        }
    }
    SideEffect {
        verticalFocusCoordinator.orderedRowIndices = verticalRowOrder
    }

    // Proactive metadata fetch for continue watching cards (posters + landscape)
    LaunchedEffect(historyItems) {
        historyItems.take(15).forEach { item -> onPreviewItemVisible(item) }
    }

    // Redirect stale continue-watching focus key after progress was cleared
    val effectiveLastFocusedKey = remember(lastFocusedKey, historyItems) {
        resolveEffectiveFocusKey(lastFocusedKey, historyItems)
    }
    val historyFocusRedirected = effectiveLastFocusedKey != lastFocusedKey

    // Focus the remembered item (entryRequester follows it) once there is something to focus:
    // on resume, and again if a refresh takes the focused card away.
    val firstRowPivotRequester = remember { FocusRequester() }
    val heroReturnRequester = remember { FocusRequester() }

    val focusGateOpen = rememberContinueWatchingFocusGate(continueWatchingReady, state.loadedScreen)
    RestoreFocusOnResume(
        memory = focusMemory,
        fallback = entryRequester,
        enabled = focusGateOpen && (heroItems.isNotEmpty() || historyItems.isNotEmpty() || visibleMixedRows.isNotEmpty()),
        neighbour = { resolveHomeFocusNeighbour(it, focusMemory.registeredKeys) }
    )

    val density = LocalDensity.current
    // Keep the preceding compact landscape rail almost entirely on-screen
    // when a newly focused portrait row reaches its vertical pivot.
    // The persistent layout pins the focused row to the top of the rows area instead. The
    // pivot positions the focused *card*, so leave room above it for the row heading and the
    // card's focus scale; at 0dp both were clipped against the preview.
    val titleHeadroomPx = remember(density, persistentPreview) {
        with(density) { (if (persistentPreview) PERSISTENT_ROW_HEADROOM else 175.dp).toPx() }
    }
    
    // Skip vertical scroll on restoration (when we have a saved focus key)
    val isVerticalRestoration = effectiveLastFocusedKey != null
    var skipVerticalScroll by remember { mutableStateOf(isVerticalRestoration) }

    // Reset skip flag after restoration is complete
    LaunchedEffect(isVerticalRestoration) {
        if (isVerticalRestoration) {
            delay(300)
            skipVerticalScroll = false
        }
    }

    val verticalPivot = remember(titleHeadroomPx) {
        FocusPivotSpec(
            customOffset = titleHeadroomPx,
            skipScrollProvider = { skipVerticalScroll },
            stiffnessProvider = { Spring.StiffnessLow }
        )
    }

    val wrappedOnFocusChange: (String) -> Unit = onFocusChange

    // Measure the actual content viewport (the top navigation chrome may consume height)
    // instead of the configuration's entire screen, so the stage is never pushed off-screen.
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // Resolve the BoxWithConstraints receiver here, before entering ColumnScope.
        // Referencing maxHeight inside the nested Column cannot access this receiver.
        val viewportHeight = maxHeight
        Column(modifier = Modifier.fillMaxSize()) {
            if (persistentPreview) {
                val focused = previewFocus?.first ?: previewSeed
                PersistentCinematicPreview(
                    item = focused?.let { state.enrichedMeta["${it.type}:${it.id}"] ?: it },
                    nextItem = previewFocus?.second,
                    availableHeight = viewportHeight,
                    resolveTrailer = resolveTrailer,
                    autoPlayPreviews = autoPlayPreviews,
                    previewSound = previewSound,
                    startPadding = startPadding
                )
            }
            // LIST SECTION
            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                CompositionLocalProvider(LocalBringIntoViewSpec provides verticalPivot) {
                    // Use persisted vertical scroll position for instant restoration.
                    // When the continue watching row first appears at index 0, all saved
                    // indices are off by 1 — adjust the initial index to compensate.
                    val verticalListState = rememberLazyListState(
                        initialFirstVisibleItemIndex = verticalScrollPosition.first + if (heroItems.isNotEmpty() && verticalScrollPosition.first == 0) 0 else historyScrollAdjustment,
                        initialFirstVisibleItemScrollOffset = verticalScrollPosition.second
                    )

                    // Both directions can target a row that is not composed yet.
                    val heroReturnScope = rememberCoroutineScope()
                    val focusFirstAvailableRow: () -> Unit = {
                        val ordinal = visibleMixedRows.indexOfFirst { it.index == firstFocusableRowIndex }
                        if (historyItems.isNotEmpty() || ordinal >= 0) {
                            heroReturnScope.launch {
                                val targetItem = if (historyItems.isNotEmpty()) 1 else 1 + ordinal
                                verticalListState.scrollToItem(targetItem)
                                repeat(10) {
                                    withFrameNanos { }
                                    if (runCatching { firstRowPivotRequester.requestFocus() }.getOrDefault(false)) return@launch
                                }
                            }
                        }
                    }
                    val returnToHeroFromFirstRow = Modifier.onPreviewKeyEvent { event ->
                        if (heroItems.isNotEmpty() &&
                            event.type == KeyEventType.KeyDown &&
                            event.key == Key.DirectionUp
                        ) {
                            // The row we leave re-lays out as the Hero takes focus; don't let
                            // focus restore read that as a removal and pull us back down.
                            focusMemory.holdRestore()
                            heroReturnScope.launch {
                                verticalListState.scrollToItem(0)
                                repeat(10) {
                                    withFrameNanos { }
                                    if (runCatching { heroReturnRequester.requestFocus() }.getOrDefault(false)) return@launch
                                }
                            }
                            true
                        } else false
                    }

                    // Global UP key debouncer to prevent accidental navbar navigation
                    val upKeyDebouncer = remember { UpKeyDebouncer() }
                    val dpadRepeatGate = remember {
                        DpadRepeatGate(
                            horizontalRepeatIntervalMs = DPAD_REPEAT_INTERVAL_HORIZONTAL_MS,
                            verticalRepeatIntervalMs = DPAD_REPEAT_INTERVAL_VERTICAL_MS
                        )
                    }

                    PersistLazyListPosition(
                        listState = verticalListState,
                        key = "cinematic_vertical",
                        minOffsetDeltaPx = 36,
                        onPositionChanged = onVerticalScrollChange
                    )

                    // Tell the loader which rows are on screen and which come next, so it loads
                    // those first. The hero (and Continue Watching) occupy the first list slots.
                    val rowSlotOffset = (if (heroItems.isNotEmpty()) 1 else 0) +
                        (if (historyItems.isNotEmpty()) 1 else 0)
                    // These effects restart on what they depend on (which rows, in what order;
                    // which first titles and their art), not on every row-list change such as a
                    // title appended to some row. The collectors read the current rows.
                    val currentVisibleRows by rememberUpdatedState(visibleMixedRows)
                    val rowOrderKey = remember(visibleMixedRows) { rowOrderKeyOf(visibleMixedRows) }
                    LaunchedEffect(verticalListState, rowOrderKey, rowSlotOffset) {
                        snapshotFlow {
                            verticalListState.layoutInfo.visibleItemsInfo.map { it.index }
                        }.collect { slots ->
                            val rows = currentVisibleRows
                            val rowSlots = slots.map { it - rowSlotOffset }.filter { it >= 0 }
                            val visibleIds = rowSlots
                                .mapNotNull { rows.getOrNull(it)?.value }
                                .filterIsInstance<CategoryRow>().map { it.id }
                            val last = rowSlots.maxOrNull() ?: -1
                            val nextIds = rows.drop(last + 1).map { it.value }
                                .filterIsInstance<CategoryRow>().take(3).map { it.id }
                            onRowsVisible(visibleIds, nextIds)
                        }
                    }

                    // Cinematic art is part of loading a row: for the first cards of every visible
                    // and next row, resolve the metadata that carries the backdrop and decode the
                    // backdrop itself ahead of focus.
                    val artContext = LocalContext.current
                    val artKey = remember(visibleMixedRows) { artPreloadKeyOf(visibleMixedRows) }
                    LaunchedEffect(verticalListState, artKey, rowSlotOffset) {
                        snapshotFlow {
                            val slots = verticalListState.layoutInfo.visibleItemsInfo.map { it.index - rowSlotOffset }
                                .filter { it >= 0 }
                            (slots.minOrNull() ?: 0) to (slots.maxOrNull() ?: -1)
                        }.collect { (first, last) ->
                            currentVisibleRows.drop(first).take(last - first + 1 + ART_PRELOAD_ROWS_AHEAD)
                                .map { it.value }.filterIsInstance<CategoryRow>()
                                .flatMap { it.items.take(ART_PRELOAD_ITEMS) }
                                .forEachIndexed { n, item ->
                                    onArtNeeded(item)
                                    if (!persistentPreview || n < ART_PRELOAD_FULL_SIZE_MAX) {
                                        ImagePrefetcher.prefetchBackdrop(
                                            artContext, item.background, fullScreen = persistentPreview
                                        )
                                    }
                                }
                        }
                    }

                    // Pre-scroll warmup: compose off-screen row to populate recycler + compile GPU shaders
                    LaunchedEffect(Unit) {
                        withFrameNanos { }
                        val idx = verticalListState.firstVisibleItemIndex
                        val off = verticalListState.firstVisibleItemScrollOffset
                        if (idx + 1 < verticalListState.layoutInfo.totalItemsCount) {
                            verticalListState.scrollToItem(idx + 1)
                            verticalListState.scrollToItem(idx, off)
                        }
                    }

                    // The Hero is part of the scrolling column, not a persistent
                    // background player. Stop fetching/playing once it leaves view.
                    val heroVisible by remember(verticalListState) {
                        derivedStateOf {
                            verticalListState.layoutInfo.visibleItemsInfo.any {
                                it.key == "cinematic_hero_carousel"
                            }
                        }
                    }

                    LazyColumn(
                        state = verticalListState,
                        modifier = Modifier
                            .fillMaxSize(), // Focus managed by items
                        contentPadding = PaddingValues(top = 5.dp, bottom = 400.dp),
                        // A negative gap placed the active poster over the next row heading.
                        verticalArrangement = Arrangement.spacedBy(20.dp)
                    ) {
                        if (heroItems.isNotEmpty()) {
                            // Ordinary list item: the Hero must scroll away entirely.
                            item(key = "cinematic_hero_carousel", contentType = "hero") {
                                HeroCarousel(
                                    items = heroItems,
                                    autoScrollSeconds = heroAutoScrollSeconds,
                                    onItemClick = onMovieClick,
                                    startPadding = startPadding,
                                    onFocusChange = {
                                        activeCinematicRow = "__hero__"
                                        wrappedOnFocusChange("hero_$it")
                                    },
                                    onCurrentItemVisible = onPreviewItemVisible,
                                    resolveTrailer = resolveTrailer,
                                    autoPlayPreviews = autoPlayPreviews,
                                    previewSound = previewSound,
                                    // Only one preview owns audio: once a row is focused,
                                    // the Hero cannot continue playing underneath it.
                                    previewVisible = heroVisible &&
                                        (activeCinematicRow == null || activeCinematicRow == "__hero__"),
                                    onNavigateDown = focusFirstAvailableRow,
                                    returnFocusRequester = heroReturnRequester,
                                    entryRequester = if (effectiveLastFocusedKey == null ||
                                        effectiveLastFocusedKey.startsWith("hero_")) entryRequester else null,
                                    drawerRequester = drawerRequester,
                                    isFirstItem = true,
                                    isTopNav = isTopNav,
                                    upKeyDebouncer = upKeyDebouncer,
                                    repeatGate = dpadRepeatGate,
                                    restoreItemId = effectiveLastFocusedKey
                                        ?.takeIf { it.startsWith("hero_") }
                                        ?.removePrefix("hero_"),
                                    tmdbEnabled = state.tmdbEnabled,
                                    tmdbEnrichedIds = state.tmdbEnrichedIds
                                )
                            }
                        }

                        if (historyItems.isNotEmpty()) {
                            item(key = "history_header", contentType = "row") {
                                Column(modifier = Modifier.then(
                                    if (heroItems.isNotEmpty()) returnToHeroFromFirstRow else Modifier
                                )) {
                                val historyRowActive = !persistentPreview && isCinematicRowActive(
                                    activeCinematicRow, "history", effectiveLastFocusedKey, "-1_"
                                )
                                // Reset scroll position when focus was redirected (cleared item removed)
                                val savedPosition = if (historyFocusRedirected) Pair(0, 0)
                                    else rowScrollPositions["history"] ?: Pair(0, 0)
                                val historyRowState = rememberLazyListState(
                                    initialFirstVisibleItemIndex = savedPosition.first,
                                    initialFirstVisibleItemScrollOffset = savedPosition.second
                                )

                                PersistLazyListPosition(
                                    listState = historyRowState,
                                    key = "cinematic_history",
                                    minOffsetDeltaPx = 36,
                                    onPositionChanged = { onScrollPositionChange("history", it) }
                                )

                                androidx.compose.runtime.CompositionLocalProvider(
 com.hereliesaz.illumera.ui.components.LocalCardRemoveContext provides com.hereliesaz.illumera.ui.components.RemoveContext.ContinueWatching
) {
InfiniteLoopRow(
                                    startPadding = startPadding,
                                    isTopNav = isTopNav,
                                    rowIndex = -1,
                                    title = "Continue Watching",
                                    items = historyItems,
                                    onMovieClick = onMovieClick,
                                    onViewMore = { onViewMore("Continue Watching", historyItems, "") },
                                    onFocused = { item: MetaItem?, key: String ->
                                        activeCinematicRow = "history"
                                        item?.let(onPreviewItemVisible)
                                        if (item != null) previewFocus = item to historyItems
                                            .indexOfFirst { it.id == item.id }
                                            .takeIf { it >= 0 }?.let { historyItems.getOrNull(it + 1) }
                                        wrappedOnFocusChange(key)
                                    },
                                    entryRequester = entryRequester,
                                    drawerRequester = drawerRequester,
                                    locallyFocusedItemId = if (effectiveLastFocusedKey?.startsWith("-1_") == true) effectiveLastFocusedKey else null,
                                    isGlobalFocusPresent = effectiveLastFocusedKey != null,
                                    isFirstRow = heroItems.isEmpty(),
                                    pivotFocusRequester = if (heroItems.isNotEmpty()) firstRowPivotRequester else null,
                                    isInfiniteLoopEnabled = false,
                                    visibleItemCount = 15,
                                    isInfiniteScrollingEnabled = true,
                                    externalListState = historyRowState,
                                    upKeyDebouncer = upKeyDebouncer,
                                    repeatGate = dpadRepeatGate,
                                    // Inactive rows are 16:9 rails; the active row uses
                                    // portrait posters and one expanded inline preview.
                                    isLandscapeCards = !historyRowActive,
                                    enrichedItems = state.enrichedMeta,
                                    rowHeight = cinematicRailHeight(historyRowActive),
                                    inlineCinematicPreview = if (persistentPreview) null else { poster ->
                                        InlineFocusedPosterPreview(
                                            poster, state, resolveTrailer, autoPlayPreviews, previewSound,
                                            nextItem = historyItems.indexOfFirst { it.id == poster.id }
                                                .takeIf { it >= 0 }?.let { historyItems.getOrNull(it + 1) }
                                        )
                                    },
                                    isInlineRowActive = historyRowActive,
                                    verticalFocusCoordinator = verticalFocusCoordinator,
                                    onRowFocusExited = {
                                        if (activeCinematicRow == "history") {
                                            activeCinematicRow = "__navigation__"
                                        }
                                    }
                                )
}
                                Spacer(Modifier.height(cinematicRailTrailingSpace(historyRowActive)))
                                }
                            }
                        }

                        itemsIndexed(
                            items = visibleMixedRows,
                            key = { _, indexed ->
                                when (val item = indexed.value) {
                                    is HubGroupRow -> "hub_row_${item.id}"
                                    is CategoryRow -> "row_${item.id}"
                                    else -> "unknown_${item.id}"
                                }
                            },
                            contentType = { _, indexed ->
                                when (indexed.value) {
                                    is HubGroupRow -> "hub_row"
                                    is CategoryRow -> "row"
                                    else -> "unknown"
                                }
                            }
                        ) { _, indexed ->
                            val index = indexed.index
                            when (val item = indexed.value) {
                                is HubGroupRow -> {
                                    Column(modifier = Modifier.then(
                                        if (heroItems.isNotEmpty() && historyItems.isEmpty() &&
                                            index == firstFocusableRowIndex
                                        ) returnToHeroFromFirstRow else Modifier
                                    )) {
                                    // Create list state with saved scroll position for this hub row
                                    // Reset when focus was redirected from a removed history item to this first row
                                    val hubKey = "hub_${item.id}"
                                    val resetScroll = historyFocusRedirected && historyItems.isEmpty() && index == firstFocusableRowIndex
                                    val savedHubPosition = if (resetScroll) null else rowScrollPositions[hubKey]
                                    val hubListState = rememberLazyListState(
                                        initialFirstVisibleItemIndex = savedHubPosition?.first ?: 0,
                                        initialFirstVisibleItemScrollOffset = savedHubPosition?.second ?: 0
                                    )

                                    PersistLazyListPosition(
                                        listState = hubListState,
                                        key = "cinematic_$hubKey",
                                        minOffsetDeltaPx = 36,
                                        onPositionChanged = { onScrollPositionChange(hubKey, it) }
                                    )

                                    HubRow(
                                        hubGroup = item,
                                        startPadding = startPadding,
                                        onHubClick = onHubClick,
                                        onFocused = { _, focusKey ->
                                            activeCinematicRow = "__hub__"
                                             wrappedOnFocusChange("hub_$focusKey")
                                        },
                                        entryRequester = entryRequester,
                                        drawerRequester = drawerRequester,
                                        locallyFocusedItemId = if (effectiveLastFocusedKey?.startsWith("hub_") == true) effectiveLastFocusedKey else null,
                                        isTopNav = isTopNav,
                                        rowIndex = index,
                                        externalListState = hubListState,
                                        upKeyDebouncer = upKeyDebouncer,
                                        repeatGate = dpadRepeatGate,
                                        isLastRow = index == visibleMixedRows.lastOrNull()?.index,
                                        isFirstRow = heroItems.isEmpty() && historyItems.isEmpty() && index == firstFocusableRowIndex,
                                        pivotFocusRequester = if (heroItems.isNotEmpty() &&
                                            historyItems.isEmpty() && index == firstFocusableRowIndex
                                        ) firstRowPivotRequester else null,
                                        isGlobalFocusPresent = effectiveLastFocusedKey != null,
                                        forceLandscape = true
                                    )
                                    }
                                }
                                is CategoryRow -> {
                                    Column(modifier = Modifier.then(
                                        if (heroItems.isNotEmpty() && historyItems.isEmpty() &&
                                            index == firstFocusableRowIndex
                                        ) returnToHeroFromFirstRow else Modifier
                                    )) {
                                    // Create list state with saved scroll position for this row
                                    // Reset when focus was redirected from a removed history item to this first row
                                    val rowKey = item.id
                                    val categoryRowActive = !persistentPreview && isCinematicRowActive(
                                        activeCinematicRow, rowKey, effectiveLastFocusedKey, "${index}_"
                                    )
                                    val resetScroll = historyFocusRedirected && historyItems.isEmpty() && index == firstFocusableRowIndex
                                    val savedPosition = if (resetScroll) null else rowScrollPositions[rowKey]

                                    val initialIndex = savedPosition?.first ?: 0
                                    val initialOffset = savedPosition?.second ?: 0

                                    val rowListState = rememberLazyListState(
                                        initialFirstVisibleItemIndex = initialIndex,
                                        initialFirstVisibleItemScrollOffset = initialOffset
                                    )

                                    PersistLazyListPosition(
                                        listState = rowListState,
                                        key = "cinematic_$rowKey",
                                        minOffsetDeltaPx = 36,
                                        onPositionChanged = { onScrollPositionChange(rowKey, it) }
                                    )
                                    
                                    // Explicit card focus, not layout measurements
                                    // emitted during a row shape switch, drives paging.
                                    val itemId = item.id
                                    val itemSize = item.items.size

                                    // A row with nothing to show takes no space and holds no focus target: it
                                    // stays composed (so its load still runs) but cannot block the D-pad.
                                    if (item.items.isNotEmpty()) {
                                        InfiniteLoopRow(
                                            startPadding = startPadding,
                                            isTopNav = isTopNav,
                                            rowIndex = index,
                                            title = item.title,
                                            items = item.items,
                                            onMovieClick = onMovieClick,
                                            onViewMore = remember(item.title, item.items, item.id, onViewMore) {
                                                { onViewMore(item.title, item.items, item.id) }
                                            },
                                            onFocused = { focusItem: MetaItem?, key: String ->
                                                activeCinematicRow = rowKey
                                                focusItem?.let(onPreviewItemVisible)
                                                if (focusItem != null) previewFocus = focusItem to item.items
                                                    .indexOfFirst { it.id == focusItem.id }
                                                    .takeIf { it >= 0 }?.let { item.items.getOrNull(it + 1) }
                                                wrappedOnFocusChange(key)
                                                val focusedIndex = key.substringAfterLast('_').toIntOrNull()
                                                if (focusItem != null && focusedIndex != null) {
                                                    onRowFocused(itemId, focusedIndex)
                                                }
                                                // A tiny genre batch is not a pagination trigger:
                                                // otherwise *every* focus/re-focus starts more
                                                // catalog requests while the row is recomposing.
                                                if (focusItem != null && itemSize >= 8 &&
                                                    focusedIndex != null &&
                                                    focusedIndex >= itemSize - 3
                                                ) onLoadMore(itemId)
                                            },
                                            entryRequester = entryRequester,
                                            drawerRequester = drawerRequester,
                                            locallyFocusedItemId = if (effectiveLastFocusedKey?.startsWith("${index}_") == true) effectiveLastFocusedKey else null,
                                            isGlobalFocusPresent = effectiveLastFocusedKey != null,
                                            isFirstRow = heroItems.isEmpty() && historyItems.isEmpty() && index == firstFocusableRowIndex,
                                            pivotFocusRequester = if (heroItems.isNotEmpty() && historyItems.isEmpty() && index == firstFocusableRowIndex) firstRowPivotRequester else null,
                                            isInfiniteLoopEnabled = item.isInfiniteLoopEnabled,
                                            visibleItemCount = item.visibleItemCount,
                                            isInfiniteScrollingEnabled = item.isInfiniteScrollingEnabled,
                                            externalListState = rowListState,
                                            upKeyDebouncer = upKeyDebouncer,
                                            repeatGate = dpadRepeatGate,
                                            isLandscapeCards = !categoryRowActive,
                                            enrichedItems = state.enrichedMeta,
                                            rowHeight = cinematicRailHeight(categoryRowActive),
                                            inlineCinematicPreview = if (persistentPreview) null else { poster ->
                                                InlineFocusedPosterPreview(
                                                poster, state, resolveTrailer, autoPlayPreviews, previewSound,
                                                nextItem = item.items.indexOfFirst { it.id == poster.id }
                                                    .takeIf { it >= 0 }?.let { item.items.getOrNull(it + 1) }
                                            )
                                            },
                                            isInlineRowActive = categoryRowActive,
                                            verticalFocusCoordinator = verticalFocusCoordinator,
                                            onRowFocusExited = {
                                                if (activeCinematicRow == rowKey) {
                                                    activeCinematicRow = "__navigation__"
                                                }
                                            }
                                        ,
                                            titleActions = rowTitleActions(item)
                                        )
                                        Spacer(Modifier.height(cinematicRailTrailingSpace(categoryRowActive)))
                                    } else if (item.hiddenCount > 0) {
                                        PlaceholderRow(item, startPadding)
                                        Spacer(Modifier.height(cinematicRailTrailingSpace(false)))
                                    }
                                    }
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
 * Render preview *inside* the focused poster's existing Surface. The Surface
 * owns D-pad, touch and long-press; this content only paints moving artwork.
 */
@Composable
private fun InlineFocusedPosterPreview(
    item: MetaItem,
    state: HomeViewModel.HomeState,
    resolveTrailer: suspend (MetaItem) -> String?,
    autoPlayPreviews: Boolean,
    previewSound: Boolean,
    nextItem: MetaItem? = null
) {
    val current = state.enrichedMeta["${item.type}:${item.id}"] ?: item
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp))) {
        // The poster the viewer was just looking at stays underneath until the backdrop has
        // decoded, so focusing a card never shows an empty frame.
        AsyncImage(
            model = current.poster?.takeIf { it.isNotBlank() },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        val previewContext = LocalContext.current
        val previewDensity = LocalDensity.current.density
        // The in-row preview box is about 373x210dp, so it decodes those pixels (the request the
        // prefetch warmed), not a full-screen 1920x1080 backdrop.
        val backdropRequest = remember(current.background, previewDensity) {
            current.background?.takeIf { it.isNotBlank() }?.let {
                CardImages.inlineBackdrop(previewContext, it, previewDensity)
            }
        }
        if (backdropRequest != null) {
            AsyncImage(
                model = backdropRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        TrailerPreview(
            item = current,
            resolveTrailer = resolveTrailer,
            autoPlay = autoPlayPreviews,
            soundEnabled = previewSound,
            modifier = Modifier.fillMaxSize(),
            nextItem = nextItem,
            // Only the focused poster composes this preview, so this moves to the next in the row.
            onEnded = { focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Right) }
        )
        Box(
            modifier = Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.35f to Color.Black.copy(alpha = 0.15f),
                    1f to Color.Black.copy(alpha = 0.9f)
                )
            )
        )
        Column(
            modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = current.name,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold, fontSize = 19.sp
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val year = extractHomePrimaryYear(current.releaseInfo)
            Text(
                text = listOf(current.type.replaceFirstChar { it.uppercase() }, year)
                    .filterNot { it == "----" }.joinToString(" · "),
                color = Color.White.copy(alpha = 0.85f),
                style = MaterialTheme.typography.bodySmall
            )
            current.description?.takeIf { it.isNotBlank() }?.let { description ->
                Text(
                    text = description,
                    color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Keep the entire cinematic stage on screen, up to the Hero's 420dp height. Only the
 * first landscape rail needs to fit beneath it; subsequent rails may be partially visible
 * until scrolled into focus. Compact TV viewports retain at least 38% for the stage.
 */
internal fun persistentPreviewHeight(screenHeight: Dp): Dp =
    (screenHeight - PERSISTENT_ROWS_RESERVE).coerceIn(screenHeight * 0.38f, 420.dp)

// One landscape rail (116dp), its smaller heading, row gap and top focus clearance (180dp),
// plus the next row's heading and the top of its cards, so there is visibly more below.
private val PERSISTENT_ROWS_RESERVE = 250.dp

// Space above a focused card in the persistent layout: row heading (~26dp) plus the
// card's 1.05x focus scale and border.
private val PERSISTENT_ROW_HEADROOM = 44.dp

/**
 * The persistent layout's Hero-sized stage. It follows focus rather than owning it: the
 * focused card's backdrop, details and trailer appear here while the rows below keep focus.
 */
@Composable
private fun PersistentCinematicPreview(
    item: MetaItem?,
    nextItem: MetaItem?,
    availableHeight: Dp,
    resolveTrailer: suspend (MetaItem) -> String?,
    autoPlayPreviews: Boolean,
    previewSound: Boolean,
    startPadding: Dp
) {
    val backgroundColor = androidx.compose.material3.MaterialTheme.colorScheme.background
    val density = LocalDensity.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val height = persistentPreviewHeight(availableHeight)
    val leftFade = remember(backgroundColor, density) {
        Brush.horizontalGradient(
            0f to backgroundColor.copy(0.95f),
            0.45f to backgroundColor.copy(0.55f),
            1f to Color.Transparent,
            endX = with(density) { 700.dp.toPx() }
        )
    }
    val bottomFade = remember(backgroundColor) {
        Brush.verticalGradient(0.55f to Color.Transparent, 1f to backgroundColor)
    }
    Box(Modifier.fillMaxWidth().height(height).clipToBounds()) {
        Crossfade(
            targetState = item,
            animationSpec = tween(500),
            label = "PersistentPreviewArt"
        ) { current ->
            if (current != null) {
                val context = LocalContext.current
                val image = current.background?.takeIf { it.isNotBlank() } ?: current.poster
                val request = remember(image) {
                    ImageRequest.Builder(context)
                        .data(image)
                        .crossfade(false)
                        .size(backdropDecodeSize(context))
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        TrailerPreview(
            item = item,
            resolveTrailer = resolveTrailer,
            modifier = Modifier.fillMaxSize(),
            autoPlay = autoPlayPreviews,
            soundEnabled = previewSound,
            nextItem = nextItem,
            // Focus stays in the rows; advancing focus advances the preview with it.
            onEnded = { focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Right) }
        )
        Spacer(
            Modifier.fillMaxSize().drawWithCache {
                onDrawWithContent {
                    drawRect(brush = leftFade)
                    drawRect(brush = bottomFade)
                }
            }
        )
        com.hereliesaz.illumera.ui.components.NoiseOverlay()
        if (item != null) {
            AnimatedContent(
                targetState = item,
                transitionSpec = { fadeIn(tween(400)).togetherWith(fadeOut(tween(200))) },
                contentKey = { "${it.type}:${it.id}" },
                label = "PersistentPreviewInfo",
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = startPadding, end = 40.dp, bottom = 24.dp)
            ) { current ->
                Column(
                    modifier = Modifier.fillMaxWidth(0.5f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!current.logo.isNullOrEmpty()) {
                        SubcomposeAsyncImage(
                            model = current.logo,
                            contentDescription = current.name,
                            contentScale = ContentScale.Fit,
                            alignment = Alignment.BottomStart,
                            modifier = Modifier.heightIn(max = 64.dp).widthIn(max = 360.dp),
                            error = { PersistentPreviewTitle(current.name) }
                        )
                    } else {
                        PersistentPreviewTitle(current.name)
                    }
                    HomeMetaStrip(current)
                    current.description?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            text = it,
                            maxLines = if (height < 280.dp) 2 else 4,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp, lineHeight = 1.3.em
                            ),
                            color = Color.White.copy(0.75f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PersistentPreviewTitle(name: String) {
    Text(
        text = name,
        style = MaterialTheme.typography.displaySmall.copy(
            fontWeight = FontWeight.ExtraBold, fontSize = 32.sp
        ),
        color = Color.White,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

/**
 * Redirect the saved continue-watching focus key when the row has changed since navigation:
 * 1. Item removed (progress cleared) → focus first remaining item, or first regular row
 * 2. Item reordered (e.g. resumed playback bumped it to front) → update to new index
 */
private fun resolveEffectiveFocusKey(
    lastFocusedKey: String?,
    historyItems: List<MetaItem>
): String? {
    if (lastFocusedKey == null || !lastFocusedKey.startsWith("-1_")) return lastFocusedKey

    val firstSep = lastFocusedKey.indexOf('_')
    if (firstSep < 0) return lastFocusedKey
    val remainder = lastFocusedKey.substring(firstSep + 1)
    val itemId = remainder.substringBeforeLast("_")
    val savedIndex = remainder.substringAfterLast("_").toIntOrNull()

    val currentIndex = historyItems.indexOfFirst { it.id == itemId }

    if (currentIndex < 0) {
        // Item was removed: redirect to its nearest remaining neighbour (same position, or
        // the new last item), or null (first regular row gets focus) if the row is gone.
        return if (historyItems.isNotEmpty()) {
            val neighbour = (savedIndex ?: 0).coerceIn(0, historyItems.lastIndex)
            "-1_${historyItems[neighbour].id}_$neighbour"
        } else {
            null
        }
    }

    // Item exists but moved position (e.g. became most-recently-watched after playback)
    if (savedIndex != null && currentIndex != savedIndex) {
        return "-1_${itemId}_${currentIndex}"
    }

    return lastFocusedKey
}

/**
 * Continue Watching holds only movies and series, one card per title. Episodes are saved
 * under their own ids and, depending on the catalog, typed "series", "tv" or "episode";
 * they all collapse into their series, shown at its most recently watched episode.
 * Any other type (channels, live TV, trailers) is left out.
 */
internal fun buildContinueWatchingItems(
    history: List<WatchHistoryEntity>,
    seriesNextUp: List<com.hereliesaz.illumera.data.model.SeriesNextUpEntity> = emptyList(),
    // Titles removed from the row, by when; they return only when watched after that.
    dismissed: Map<String, Long> = emptyMap()
): List<MetaItem> {
    val result = mutableListOf<Pair<Long, MetaItem>>()
    val seriesIdsIncluded = mutableSetOf<String>()

    // 1. In-progress items (partially watched, not completed)
    val inProgress = history.filter { !it.watched && it.hasPlaybackEvidence() }

    val seriesByCanonicalId = linkedMapOf<String, MutableList<WatchHistoryEntity>>()
    val movieById = linkedMapOf<String, WatchHistoryEntity>()

    inProgress.forEach { entry ->
        when {
            isSeriesEntry(entry) ->
                seriesByCanonicalId.getOrPut(seriesKey(entry)) { mutableListOf() }.add(entry)
            entry.type.equals("movie", ignoreCase = true) -> {
                val current = movieById[entry.id]
                if (current == null || entry.lastWatched > current.lastWatched) movieById[entry.id] = entry
            }
        }
    }

    seriesByCanonicalId.forEach { (canonicalId, entries) ->
        // The latest episode wins; a bare series entry only when no episode was saved.
        val chosen = entries.filter { isEpisodePlaybackId(it.id) }.maxByOrNull { it.lastWatched }
            ?: entries.maxByOrNull { it.lastWatched }
            ?: return@forEach
        if ((dismissed.dismissedAt(canonicalId) ?: Long.MIN_VALUE) >= chosen.lastWatched) return@forEach
        seriesIdsIncluded.add(canonicalId)
        result.add(chosen.lastWatched to MetaItem(
            id = canonicalId,
            type = "series",
            name = chosen.title,
            poster = chosen.poster ?: entries.firstNotNullOfOrNull { it.poster },
            background = chosen.background ?: entries.firstNotNullOfOrNull { it.background },
            logo = chosen.logo ?: entries.firstNotNullOfOrNull { it.logo },
            progress = chosen.progress()
        ))
    }

    movieById.values.forEach { entry ->
        if ((dismissed.dismissedAt(entry.id) ?: Long.MIN_VALUE) >= entry.lastWatched) return@forEach
        result.add(entry.lastWatched to MetaItem(
            id = entry.id,
            type = "movie",
            name = entry.title,
            poster = entry.poster,
            background = entry.background,
            logo = entry.logo,
            progress = entry.progress()
        ))
    }

    // 2. Next-up entries: series where all in-progress episodes are watched,
    //    but there's a next episode available. Only include if the episode has aired.
    val today = java.time.LocalDate.now()
    for (nextUp in seriesNextUp) {
        // Already shown as in-progress, or a duplicate next-up row
        if (!seriesIdsIncluded.add(nextUp.seriesId)) continue
        if ((dismissed.dismissedAt(nextUp.seriesId) ?: Long.MIN_VALUE) >= nextUp.updatedAt) continue

        // Check if the next episode has aired (null = assume aired)
        val released = nextUp.nextReleased
        if (!com.hereliesaz.illumera.data.model.isReleasedBy(released, today)) continue

        // Complete with no next episode date = truly done, skip
        if (nextUp.isComplete && released == null) continue

        // +1 badge: show was complete (user was caught up) and episode has now aired
        val isReturning = nextUp.isComplete || nextUp.isNewEpisode

        result.add(nextUp.updatedAt to MetaItem(
            id = nextUp.seriesId,
            type = "series",
            name = nextUp.title,
            poster = nextUp.poster,
            hasNewEpisode = isReturning
        ))
    }

    // Sort all items by most recent activity
    return result.sortedByDescending { it.first }.map { it.second }
}

/**
 * "series" and "episode" are always series. "tv" (and a mistyped "movie") count only when the
 * entry is an episode of something else; a live channel saved as "tv" is not a series.
 */
private fun isSeriesEntry(entry: WatchHistoryEntity): Boolean = when (entry.type.lowercase()) {
    "series", "episode" -> true
    "tv", "movie" -> !entry.seriesId.isNullOrBlank() && entry.seriesId != entry.id
    else -> false
}

/** The series an entry belongs to: its saved series id, else derived from an "id:season:episode" id. */
private fun seriesKey(entry: WatchHistoryEntity): String =
    entry.seriesId?.takeIf { it.isNotBlank() } ?: canonicalSeriesId(entry.id)

private fun canonicalSeriesId(playbackId: String): String {
    if (!isEpisodePlaybackId(playbackId)) return playbackId
    val parts = playbackId.split(":")
    return parts.dropLast(2).joinToString(":")
}

private fun isEpisodePlaybackId(playbackId: String): Boolean {
    val parts = playbackId.split(":")
    if (parts.size < 3) return false
    return parts[parts.lastIndex - 1].toIntOrNull() != null && parts.last().toIntOrNull() != null
}

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun SimpleLayout(
    startPadding: androidx.compose.ui.unit.Dp,
    isTopNav: Boolean,
    state: HomeViewModel.HomeState,
    heroItems: List<MetaItem> = emptyList(),
    heroAutoScrollSeconds: Int = 0,
    onMovieClick: (MetaItem) -> Unit,
    onViewMore: (String, List<MetaItem>, String) -> Unit,
    onHubClick: (com.hereliesaz.illumera.domain.HubItem) -> Unit,
    onLoadMore: (String) -> Unit,
    entryRequester: FocusRequester,
    drawerRequester: FocusRequester,
    focusMemory: FocusMemory,
    lastFocusedKey: String?,
    rowScrollPositions: Map<String, Pair<Int, Int>>,
    verticalScrollPosition: Pair<Int, Int>,
    historyScrollAdjustment: Int,
    onFocusChange: (String) -> Unit,
    onScrollPositionChange: (String, Pair<Int, Int>) -> Unit,
    onVerticalScrollChange: (Pair<Int, Int>) -> Unit,
    onHeroItemVisible: (MetaItem) -> Unit,
    isLandscapeContinueWatching: Boolean = false,
    continueWatchingReady: Boolean = true
) {
    // Stable key: only rebuild when items/order/watched-state change, not when images update
    val historyKey = remember(state.history) {
        state.history.map { "${it.id}:${it.watched}:${it.lastWatched}:${it.poster != null}" }
    }
    val nextUpKey = remember(state.seriesNextUp) {
        state.seriesNextUp.map { "${it.seriesId}:${it.isComplete}:${it.nextSeason}:${it.nextEpisode}:${it.updatedAt}:${it.poster != null}" }
    }
    val historyItems = remember(historyKey, nextUpKey, state.dismissedContinueWatching) {
        buildContinueWatchingItems(state.history, state.seriesNextUp, state.dismissedContinueWatching)
    }

    // Proactive metadata fetch for continue watching cards (posters + landscape)
    LaunchedEffect(historyItems) {
        historyItems.take(15).forEach { item -> onHeroItemVisible(item) }
    }

    // Empty rows are never composed (they would show a bare title and trap the D-pad);
    // their first fetch starts here instead of from the row item.
    val requestedEmptyRows = remember(state.loadedScreen, state.loadedProfileId) { mutableSetOf<String>() }
    LaunchedEffect(state.mixedRows) {
        state.mixedRows.forEach { row ->
            if (row is CategoryRow && row.items.isEmpty() &&
                (row.id.startsWith("catalog-home:") || row.id.startsWith("catalog-aggregate:")) &&
                requestedEmptyRows.add("${row.id}#${row.hiddenCount}")
            ) onLoadMore(row.id)
        }
    }
    val simpleRows = remember(state.mixedRows) {
        state.mixedRows.filter { row ->
            when (row) {
                is CategoryRow -> row.items.isNotEmpty() || row.hiddenCount > 0
                is HubGroupRow -> row.items.isNotEmpty()
                else -> true
            }
        }
    }

    // Redirect stale continue-watching focus key after progress was cleared
    val effectiveLastFocusedKey = remember(lastFocusedKey, historyItems) {
        resolveEffectiveFocusKey(lastFocusedKey, historyItems)
    }
    val historyFocusRedirected = effectiveLastFocusedKey != lastFocusedKey

    // Global UP key debouncer to prevent accidental navbar navigation
    val upKeyDebouncer = remember { UpKeyDebouncer() }
    val dpadRepeatGate = remember {
        DpadRepeatGate(
            horizontalRepeatIntervalMs = DPAD_REPEAT_INTERVAL_HORIZONTAL_MS,
            verticalRepeatIntervalMs = DPAD_REPEAT_INTERVAL_VERTICAL_MS
        )
    }
    // Focus requester for the first row's pivot item (used by hero carousel DOWN key)
    val firstRowPivotRequester = remember { FocusRequester() }

    // Focus the remembered item (entryRequester follows it) once there is something to focus:
    // on resume, and again if a refresh takes the focused card away.
    val focusGateOpen = rememberContinueWatchingFocusGate(continueWatchingReady, state.loadedScreen)
    RestoreFocusOnResume(
        memory = focusMemory,
        fallback = entryRequester,
        enabled = focusGateOpen && (state.rows.isNotEmpty() || historyItems.isNotEmpty()),
        neighbour = { resolveHomeFocusNeighbour(it, focusMemory.registeredKeys) }
    )

    // Smooth vertical scrolling pivot for Simple layout
    val density = LocalDensity.current

    // Skip vertical scroll on restoration (when we have a saved focus key)
    val isVerticalRestoration = effectiveLastFocusedKey != null
    var skipVerticalScroll by remember { mutableStateOf(isVerticalRestoration) }

    // Reset skip flag after restoration is complete
    LaunchedEffect(isVerticalRestoration) {
        if (isVerticalRestoration) {
            delay(300)
            skipVerticalScroll = false
        }
    }

    val verticalPivotPx = remember(density, isTopNav) { with(density) { (if (isTopNav) 91.dp else 71.dp).toPx() } }

    val verticalPivot = remember(verticalPivotPx) {
        FocusPivotSpec(
            customOffset = verticalPivotPx,
            skipScrollProvider = { skipVerticalScroll },
            stiffnessProvider = { Spring.StiffnessLow }
        )
    }

    // Wrap onFocusChange to track timing for vertical dynamic stiffness
    val wrappedOnFocusChange: (String) -> Unit = remember(onFocusChange) {
        { key ->
            onFocusChange(key)
        }
    }
    
    CompositionLocalProvider(LocalBringIntoViewSpec provides verticalPivot) {
        // Use persisted vertical scroll position for instant restoration.
        // When the continue watching row first appears at index 0, all saved
        // indices are off by 1 — adjust the initial index to compensate.
        val verticalListState = rememberLazyListState(
            initialFirstVisibleItemIndex = verticalScrollPosition.first + historyScrollAdjustment,
            initialFirstVisibleItemScrollOffset = verticalScrollPosition.second
        )

        PersistLazyListPosition(
            listState = verticalListState,
            key = "simple_vertical",
            minOffsetDeltaPx = 36,
            onPositionChanged = onVerticalScrollChange
        )

        // Pre-scroll warmup: compose off-screen row to populate recycler + compile GPU shaders
        LaunchedEffect(Unit) {
            withFrameNanos { }
            val idx = verticalListState.firstVisibleItemIndex
            val off = verticalListState.firstVisibleItemScrollOffset
            verticalListState.scrollToItem(idx + 1)
            verticalListState.scrollToItem(idx, off)
        }

        LazyColumn(
            state = verticalListState,
            modifier = Modifier.fillMaxSize(), // Focus managed by items
            contentPadding = PaddingValues(top = if (heroItems.isNotEmpty()) 0.dp else if (isTopNav) 60.dp else 40.dp, bottom = 0.dp),
            verticalArrangement = Arrangement.spacedBy(15.dp)
        ) {
            if (heroItems.isNotEmpty()) {
                item(key = "hero_carousel") {
                    HeroCarousel(
                        items = heroItems,
                        autoScrollSeconds = heroAutoScrollSeconds,
                        onItemClick = onMovieClick,
                        startPadding = startPadding,
                        onFocusChange = { wrappedOnFocusChange("hero_$it") },
                        onCurrentItemVisible = onHeroItemVisible,
                        entryRequester = if (effectiveLastFocusedKey == null || effectiveLastFocusedKey.startsWith("hero_")) entryRequester else null,
                        drawerRequester = drawerRequester,
                        isFirstItem = true,
                        isTopNav = isTopNav,
                        upKeyDebouncer = upKeyDebouncer,
                        repeatGate = dpadRepeatGate,
                        onNavigateDown = { firstRowPivotRequester.requestFocus() },
                        restoreItemId = if (effectiveLastFocusedKey?.startsWith("hero_") == true) effectiveLastFocusedKey.removePrefix("hero_") else null,
                        tmdbEnabled = state.tmdbEnabled,
                        tmdbEnrichedIds = state.tmdbEnrichedIds
                    )
                }
            }

            if (historyItems.isNotEmpty()) {
                item(key = "simple_history_header", contentType = "row") {
                    // Reset scroll position when focus was redirected (cleared item removed)
                    val savedPosition = if (historyFocusRedirected) Pair(0, 0)
                        else rowScrollPositions["history"] ?: Pair(0, 0)
                    val historyRowState = rememberLazyListState(
                        initialFirstVisibleItemIndex = savedPosition.first,
                        initialFirstVisibleItemScrollOffset = savedPosition.second
                    )

                    PersistLazyListPosition(
                        listState = historyRowState,
                        key = "simple_history",
                        minOffsetDeltaPx = 36,
                        onPositionChanged = { onScrollPositionChange("history", it) }
                    )

                    androidx.compose.runtime.CompositionLocalProvider(
 com.hereliesaz.illumera.ui.components.LocalCardRemoveContext provides com.hereliesaz.illumera.ui.components.RemoveContext.ContinueWatching
) {
InfiniteLoopRow(
                        startPadding = startPadding,
                        isTopNav = isTopNav,
                        rowIndex = -1,
                        title = "Continue Watching",
                        items = historyItems,
                        onMovieClick = onMovieClick,
                        onViewMore = { onViewMore("Continue Watching", historyItems, "") },
                        onFocused = remember(wrappedOnFocusChange) {
                            { _: MetaItem?, key: String -> wrappedOnFocusChange(key) }
                        },
                        entryRequester = entryRequester,
                        drawerRequester = drawerRequester,
                        locallyFocusedItemId = if (effectiveLastFocusedKey?.startsWith("-1_") == true) effectiveLastFocusedKey else null,
                        isGlobalFocusPresent = effectiveLastFocusedKey != null,
                        isFirstRow = heroItems.isEmpty(),
                        isInfiniteLoopEnabled = false,
                        visibleItemCount = 15,
                        isInfiniteScrollingEnabled = true,
                        externalListState = historyRowState,
                        upKeyDebouncer = upKeyDebouncer,
                        repeatGate = dpadRepeatGate,
                        pivotFocusRequester = if (heroItems.isNotEmpty()) firstRowPivotRequester else null,
                        isLandscapeCards = isLandscapeContinueWatching,
                        enrichedItems = state.enrichedMeta,
                        rowHeight = if (isLandscapeContinueWatching) 140.dp else 210.dp
                    )
}
                }
            }

            itemsIndexed(
                items = simpleRows,
                key = { _, item -> 
                    when(item) {
                        is HubGroupRow -> "simple_hub_${item.id}"
                        is CategoryRow -> "simple_row_${item.id}"
                        else -> "simple_unknown_${item.id}"
                    }
                },
                contentType = { _, item -> 
                    when(item) {
                        is HubGroupRow -> "hub_row"
                        is CategoryRow -> "row"
                        else -> "unknown"
                    }
                }
            ) { rowIndex, item ->
                if (item is CategoryRow && item.items.isEmpty()) {
                    PlaceholderRow(item, startPadding)
                } else when (item) {
                    is HubGroupRow -> {

                        // Create list state with saved scroll position for this hub row
                        // Reset when focus was redirected from a removed history item to this first row
                        val hubKey = "hub_${item.id}"
                        val resetScroll = historyFocusRedirected && historyItems.isEmpty() && rowIndex == 0
                        val savedHubPosition = if (resetScroll) null else rowScrollPositions[hubKey]
                        val hubListState = rememberLazyListState(
                            initialFirstVisibleItemIndex = savedHubPosition?.first ?: 0,
                            initialFirstVisibleItemScrollOffset = savedHubPosition?.second ?: 0
                        )

                        PersistLazyListPosition(
                            listState = hubListState,
                            key = "simple_$hubKey",
                            minOffsetDeltaPx = 36,
                            onPositionChanged = { onScrollPositionChange(hubKey, it) }
                        )

                        HubRow(
                            hubGroup = item,
                            startPadding = startPadding,
                            onHubClick = onHubClick,
                            onFocused = { _, focusKey ->
                                wrappedOnFocusChange("hub_$focusKey")
                            },
                            entryRequester = entryRequester,
                            drawerRequester = drawerRequester,
                            locallyFocusedItemId = if (effectiveLastFocusedKey?.startsWith("hub_") == true) effectiveLastFocusedKey else null,
                            isTopNav = isTopNav,
                            rowIndex = rowIndex,
                            isFirstRow = heroItems.isEmpty() && historyItems.isEmpty() && rowIndex == 0, // Only steal focus if no hero/history row
                            externalListState = hubListState,
                            upKeyDebouncer = upKeyDebouncer,
                            repeatGate = dpadRepeatGate,
                            isLastRow = rowIndex == simpleRows.lastIndex,
                            pivotFocusRequester = if (heroItems.isNotEmpty() && historyItems.isEmpty() && rowIndex == 0) firstRowPivotRequester else null,
                            isGlobalFocusPresent = effectiveLastFocusedKey != null
                        )
                    }
                    is CategoryRow -> {
                        // Create list state with saved scroll position for this row
                        // Reset when focus was redirected from a removed history item to this first row
                        val rowKey = item.id
                        val resetScroll = historyFocusRedirected && historyItems.isEmpty() && rowIndex == 0
                        val savedPosition = if (resetScroll) null else rowScrollPositions[rowKey]

                        val initialIndex = savedPosition?.first ?: 0
                        val initialOffset = savedPosition?.second ?: 0

                        val rowListState = rememberLazyListState(
                            initialFirstVisibleItemIndex = initialIndex,
                            initialFirstVisibleItemScrollOffset = initialOffset
                        )

                        PersistLazyListPosition(
                            listState = rowListState,
                            key = "simple_$rowKey",
                            minOffsetDeltaPx = 36,
                            onPositionChanged = { onScrollPositionChange(rowKey, it) }
                        )
                        
                        // Lazy pagination: load more items when scrolling near the end
                        // Use snapshotFlow to avoid reading layoutInfo during composition
                        val itemId = item.id
                        val itemSize = item.items.size
                        LaunchedEffect(rowListState, itemId, itemSize) {
                            snapshotFlow {
                                rowListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                            }.collect { lastVisibleIndex ->
                                if (itemSize > 0 && lastVisibleIndex >= itemSize - 10) {
                                    onLoadMore(itemId)
                                }
                            }
                        }
                        
                        // Custom row height: 193dp for last row in Top Nav, 210dp standard
                        val rowHeight = if (isTopNav && rowIndex == simpleRows.lastIndex) 193.dp else 210.dp

                        // STABILIZE LAMBDAS:
                        // These specific lambda instances must remain referentially equal
                        // across recompositions to allow InfiniteLoopRow to skip logic.
                        val onRowViewMore = remember(item.items, item.title, item.id, onViewMore) {
                            { onViewMore(item.title, item.items, item.id) }
                        }
                        
                        val onRowFocused = remember(wrappedOnFocusChange) {
                            { _: MetaItem?, key: String -> wrappedOnFocusChange(key) }
                        }

                        InfiniteLoopRow(
                            startPadding = startPadding,
                            isTopNav = isTopNav,
                            rowIndex = rowIndex,
                            title = item.title,
                            items = item.items,
                            onMovieClick = onMovieClick,
                            onViewMore = onRowViewMore,
                            onFocused = onRowFocused,
                            entryRequester = entryRequester,
                            drawerRequester = drawerRequester,
                            locallyFocusedItemId = if (effectiveLastFocusedKey?.startsWith("${rowIndex}_") == true) effectiveLastFocusedKey else null,
                            isGlobalFocusPresent = effectiveLastFocusedKey != null,
                            isFirstRow = heroItems.isEmpty() && historyItems.isEmpty() && rowIndex == 0,
                            isInfiniteLoopEnabled = item.isInfiniteLoopEnabled,
                            visibleItemCount = item.visibleItemCount,
                            isInfiniteScrollingEnabled = item.isInfiniteScrollingEnabled,
                            externalListState = rowListState,
                            rowHeight = rowHeight,
                            upKeyDebouncer = upKeyDebouncer,
                            repeatGate = dpadRepeatGate,
                            pivotFocusRequester = if (heroItems.isNotEmpty() && historyItems.isEmpty() && rowIndex == 0) firstRowPivotRequester else null,
                            titleActions = rowTitleActions(item)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PersistLazyListPosition(
    listState: androidx.compose.foundation.lazy.LazyListState,
    key: String,
    minOffsetDeltaPx: Int = 32,
    onPositionChanged: (Pair<Int, Int>) -> Unit
) {
    var lastIndex by remember(key, listState) { mutableIntStateOf(Int.MIN_VALUE) }
    var lastOffset by remember(key, listState) { mutableIntStateOf(Int.MIN_VALUE) }

    LaunchedEffect(key, listState) {
        snapshotFlow {
            Pair(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
        }.collect { (index, offset) ->
            val shouldEmit =
                lastIndex == Int.MIN_VALUE ||
                    index != lastIndex ||
                    kotlin.math.abs(offset - lastOffset) >= minOffsetDeltaPx

            if (shouldEmit) {
                lastIndex = index
                lastOffset = offset
                onPositionChanged(Pair(index, offset))
            }
        }
    }

    DisposableEffect(key, listState) {
        onDispose {
            val finalIndex = listState.firstVisibleItemIndex
            val finalOffset = listState.firstVisibleItemScrollOffset
            if (finalIndex != lastIndex || finalOffset != lastOffset) {
                onPositionChanged(Pair(finalIndex, finalOffset))
            }
        }
    }
}

@Composable
fun CinematicBackground(item: MetaItem?) {
    // Use the theme's actual background color
    val backgroundColor = androidx.compose.material3.MaterialTheme.colorScheme.background
    // Brush.horizontalGradient's endX is raw pixels, not dp — convert so this fade
    // covers the same physical width regardless of screen density.
    val cinematicDensity = LocalDensity.current

    // Only fade LEFT and BOTTOM edges - top/right are at screen edge
    val leftFade = Brush.horizontalGradient(
        colorStops = arrayOf(
            0.0f to backgroundColor,
            0.1f to backgroundColor.copy(0.95f),
            0.2f to backgroundColor.copy(0.85f),
            0.3f to backgroundColor.copy(0.72f),
            0.4f to backgroundColor.copy(0.55f),
            0.55f to backgroundColor.copy(0.35f),
            0.7f to backgroundColor.copy(0.18f),
            0.85f to backgroundColor.copy(0.07f),
            1.0f to Color.Transparent
        ),
        startX = 0f,
        endX = with(cinematicDensity) { 500.dp.toPx() }
    )
    
    // Bottom fade: blend into the rows area
    val bottomFade = Brush.verticalGradient(
        colorStops = arrayOf(
            0.0f to Color.Transparent,
            0.2f to backgroundColor.copy(0.05f),
            0.35f to backgroundColor.copy(0.15f),
            0.45f to backgroundColor.copy(0.25f),
            0.55f to backgroundColor.copy(0.38f),
            0.65f to backgroundColor.copy(0.52f),
            0.75f to backgroundColor.copy(0.68f),
            0.85f to backgroundColor.copy(0.82f),
            0.92f to backgroundColor.copy(0.92f),
            1.0f to backgroundColor
        )
    )

    Box(modifier = Modifier.fillMaxSize().zIndex(0f)) {
        Box(modifier = Modifier.align(Alignment.TopEnd).fillMaxWidth(0.65f).fillMaxHeight(0.65f)) {
            Crossfade(
                targetState = item, 
                animationSpec = tween(700), 
                label = "HeroBg"
            ) { currentItem ->
                if (currentItem != null) {
                    val image = currentItem.background ?: currentItem.poster
                    val context = LocalContext.current
                    val imageRequest = remember(image) {
                        ImageRequest.Builder(context)
                            .data(image)
                            .crossfade(false)
                            .size(backdropDecodeSize(context))
                            .build()
                    }

                    Box(modifier = Modifier.fillMaxSize()) {
                        AsyncImage(
                            model = imageRequest,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        // Left and bottom edge fades only
                        Spacer(
                            modifier = Modifier
                                .fillMaxSize()
                                .drawWithCache {
                                    onDrawWithContent {
                                        drawRect(brush = leftFade)
                                        drawRect(brush = bottomFade)
                                    }
                                }
                        )
                        com.hereliesaz.illumera.ui.components.NoiseOverlay()
                    }
                }
            }
        }
    }
}


@Composable
fun Badge(text: String, color: Color, textColor: Color) {
    Text(text = text, color = textColor, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), modifier = Modifier.background(color, RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 4.dp))
}

@Composable
private fun HomeMetaStrip(item: MetaItem) {
    val typeLabel = item.type.replaceFirstChar { it.uppercase() }
    val genreLabel = item.genres
        ?.firstOrNull()
        ?.replaceFirstChar { it.uppercase() }
        ?: "Unknown"
    val yearLabel = extractHomePrimaryYear(item.releaseInfo)
    val valueColor = Color.White.copy(alpha = 0.92f)
    val textStyle = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(text = typeLabel, style = textStyle, color = valueColor)
        HomeMetaDot()
        Text(text = genreLabel, style = textStyle, color = valueColor)
        HomeMetaDot()
        Text(text = yearLabel, style = textStyle, color = valueColor)

        item.runtime?.filter { it.isDigit() }?.toIntOrNull()?.let { mins ->
            HomeMetaDot()
            val hours = mins / 60
            val m = mins % 60
            val display = if (hours > 0) "${hours}h ${m}m" else "${m}m"
            Text(text = display, style = textStyle, color = valueColor)
        }

        item.imdbRating?.takeIf { it.isNotBlank() }?.let { rating ->
            HomeMetaDot()
            HomeImdbBadge()
            Text(text = rating, style = textStyle, color = valueColor)
        }
    }
}

@Composable
private fun HomeMetaDot() {
    Text(
        text = ".",
        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
        color = Color.White.copy(alpha = 0.55f)
    )
}

@Composable
private fun HomeImdbBadge() {
    Image(
        painter = painterResource(id = R.drawable.imdb_logo),
        contentDescription = "IMDb",
        modifier = Modifier.height(16.dp)
    )
}

private fun extractHomePrimaryYear(releaseInfo: String?): String {
    if (releaseInfo.isNullOrBlank()) return "----"
    return Regex("\\d{4}").find(releaseInfo)?.value ?: releaseInfo.take(4)
}

/**
 * Where focus goes when the card keyed [savedKey] ("<row>_<id>_<index>", or "hub_<group>_<index>")
 * is no longer on screen, among the tagged cards composed now ([keys]): the same title in the
 * same row (it moved), else the row's card nearest its old position. Like resolveRowRestoreIndex,
 * never "the first card" unless that is the neighbour. Null when the row has nothing composed.
 */
internal fun resolveHomeFocusNeighbour(savedKey: String, keys: Collection<String>): String? {
    val savedIndex = savedKey.substringAfterLast('_', "").toIntOrNull() ?: return null
    val group: String
    val savedId: String?
    if (savedKey.startsWith("hub_")) {
        group = savedKey.substringBeforeLast('_')
        savedId = null
    } else {
        group = savedKey.substringBefore('_')
        savedId = savedKey.removePrefix("${group}_").substringBeforeLast('_')
    }
    val candidates = keys.mapNotNull { key ->
        if (key == savedKey || key.startsWith("hub_") != savedKey.startsWith("hub_")) return@mapNotNull null
        val index = key.substringAfterLast('_', "").toIntOrNull() ?: return@mapNotNull null
        if (savedId == null) {
            if (key.substringBeforeLast('_') != group) return@mapNotNull null
            Triple(key, null as String?, index)
        } else {
            if (key.substringBefore('_') != group) return@mapNotNull null
            Triple(key, key.removePrefix("${group}_").substringBeforeLast('_'), index)
        }
    }
    val sameTitle = if (savedId != null) candidates.filter { it.second == savedId } else emptyList()
    return sameTitle.ifEmpty { candidates }
        .minWithOrNull(compareBy<Triple<String, String?, Int>> { kotlin.math.abs(it.third - savedIndex) }.thenBy { it.third })
        ?.first
}

/**
 * Measure a 16:9 video *larger* than a wide/short viewport, then clip its
 * centered overflow. A PlayerView zoom flag alone cannot fix a view measured
 * smaller than the viewport. The same geometry serves Hero and poster previews.
 */
internal fun cinematicVideoCoverSize(
    viewportWidth: Dp,
    viewportHeight: Dp
): Pair<Dp, Dp> {
    val videoRatio = 16f / 9f
    return maxOf(viewportWidth, viewportHeight * videoRatio) to
        maxOf(viewportHeight, viewportWidth / videoRatio)
}

/** Do not resolve media or start a player for a disabled/offscreen preview. */
internal fun shouldResolveCinematicPreview(autoPlay: Boolean, visible: Boolean): Boolean =
    autoPlay && visible

/**
 * Moves [player] to the middle of its video as soon as the length is known (now, if it already
 * is). Live streams have no middle and are left alone.
 */
private fun seekToMidpointWhenReady(player: ExoPlayer) {
    fun seekIfKnown(): Boolean {
        val duration = player.duration.takeIf { it != androidx.media3.common.C.TIME_UNSET } ?: return false
        if (!player.isCurrentMediaItemLive) previewMidpointMs(duration)?.let(player::seekTo)
        return true
    }
    if (player.playbackState == Player.STATE_READY && seekIfKnown()) return
    player.addListener(object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY && seekIfKnown()) player.removeListener(this)
        }
    })
}

private const val TRAILER_VOLUME = 0.3f
private const val TRAILER_ADVANCE_DELAY_MS = 3_000L
// A trailer starts loading only once the viewer has stayed on a title this long.
private const val TRAILER_DWELL_MS = 3_000L
// With this much of a trailer left (and focus unmoved) the next title's trailer is made ready.
private const val TRAILER_PRELOAD_LEAD_MS = 10_000L

/**
 * The image underneath stays visible until ExoPlayer reports that the extracted
 * trailer video is ready. Switching titles cancels resolution and disposes the player.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun TrailerPreview(
    item: MetaItem?,
    resolveTrailer: suspend (MetaItem) -> String?,
    modifier: Modifier = Modifier,
    autoPlay: Boolean = true,
    soundEnabled: Boolean = false,
    isVisible: Boolean = true,
    nextItem: MetaItem? = null,
    onEnded: () -> Unit = {}
) {
    // A title that is itself a web video plays from its halfway point rather than the start.
    val startsAtMidpoint = LocalPreviewStartsAtMidpoint.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnEnded by rememberUpdatedState(onEnded)
    val preloader = LocalTrailerPreloader.current
    val videoUrl by produceState<String?>(
        initialValue = null, item?.id, item?.type, autoPlay, isVisible
    ) {
        value = null
        if (item != null && shouldResolveCinematicPreview(autoPlay, isVisible)) {
            val itemKey = trailerKey(item)
            preloader?.discardUnless(itemKey)
            val buffered = preloader?.urlFor(itemKey)
            if (buffered != null) {
                // The previous trailer made this one ready: no wait, no lookup.
                value = buffered
            } else {
                // Only a title the viewer has stayed on gets its trailer looked up.
                delay(TRAILER_DWELL_MS)
                value = resolveTrailer(item)
            }
        }
    }
    var ready by remember(item?.id, item?.type, videoUrl) { mutableStateOf(false) }
    // A trailer plays once. When it ends, wait before moving on to the next one in the row.
    var ended by remember(item?.id, item?.type, videoUrl) { mutableStateOf(false) }
    LaunchedEffect(ended) {
        if (ended) {
            delay(TRAILER_ADVANCE_DELAY_MS)
            latestOnEnded()
        }
    }
    // Created in a DisposableEffect, not remember{}: a composition that is abandoned
    // before it commits would otherwise leak a prepared ExoPlayer that is never released.
    var player by remember(videoUrl, item?.id, item?.type) { mutableStateOf<ExoPlayer?>(null) }
    // Settings/viewport changes shouldn't dispose a player until its own URL
    // identity changes. The lifecycle observer reads the latest play condition.
    val shouldPlay by rememberUpdatedState(autoPlay && isVisible)
    val latestSoundEnabled by rememberUpdatedState(soundEnabled)
    SideEffect {
        player?.volume = if (soundEnabled) TRAILER_VOLUME else 0f
        player?.playWhenReady = shouldPlay &&
            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
    }
    DisposableEffect(videoUrl, item?.id, item?.type, lifecycleOwner) {
        val created = videoUrl?.let { url ->
            val readied = item?.let { preloader?.take(trailerKey(it)) }
            (readied ?: newPreviewPlayer(context).apply {
                setMediaItem(PlayerMediaItem.fromUri(url))
                prepare()
            }).apply {
                volume = if (latestSoundEnabled) TRAILER_VOLUME else 0f
                repeatMode = Player.REPEAT_MODE_OFF
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_ENDED) ended = true
                    }
                    override fun onRenderedFirstFrame() {
                        ready = true
                    }
                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                        ready = false
                    }
                })
                if (item?.let(startsAtMidpoint) == true) seekToMidpointWhenReady(this)
                playWhenReady = shouldPlay &&
                    lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            }
        }
        player = created
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_PAUSE -> {
                    // Pausing does not invalidate the already rendered first frame.
                    // Clearing ready here hid the video permanently on resume:
                    // onRenderedFirstFrame isn't guaranteed to fire a second time.
                    created?.pause()
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (created != null) created.playWhenReady = shouldPlay
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            player = null
            created?.release()
        }
    }
    // With 10 seconds of the trailer left and the viewer still here, the next title's trailer is
    // looked up and buffered, so it can start as soon as the gap after this one has passed.
    LaunchedEffect(player, nextItem?.let(::trailerKey)) {
        val active = player ?: return@LaunchedEffect
        val upcoming = nextItem ?: return@LaunchedEffect
        val holder = preloader ?: return@LaunchedEffect
        while (true) {
            delay(1_000L)
            val remaining = try {
                val duration = active.duration
                if (!active.isPlaying || duration == androidx.media3.common.C.TIME_UNSET) null
                else duration - active.currentPosition
            } catch (_: IllegalStateException) {
                return@LaunchedEffect
            }
            if (remaining != null && remaining <= TRAILER_PRELOAD_LEAD_MS) {
                holder.preload(upcoming, resolveTrailer)
                return@LaunchedEffect
            }
        }
    }
    if (player != null) {
        BoxWithConstraints(
            modifier = modifier.clipToBounds(),
            contentAlignment = Alignment.Center
        ) {
            val (coverWidth, coverHeight) = cinematicVideoCoverSize(maxWidth, maxHeight)
            AndroidView(
                factory = {
                    (android.view.LayoutInflater.from(it).inflate(
                        R.layout.cinematic_trailer_player, null
                    ) as PlayerView).apply {
                        // TextureView clips correctly to the centered viewport,
                        // unlike SurfaceView on some Android TV render pipelines.
                        // The preview is passive media *inside a focusable poster*.
                        // Never let its Android view steal D-pad or touch focus.
                        isFocusable = false
                        isFocusableInTouchMode = false
                        isClickable = false
                        descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                        useController = false
                        // Fill the available video box, cropping vertical excess
                        // rather than displaying letterbox bars on TV screens.
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        this.player = player
                        setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                        setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                    }
                },
                update = { it.player = player },
                // Explicitly oversize the video surface when the carousel is
                // wider than 16:9. The *center* stays visible; top and bottom
                // are cut off by the viewport's clipping bounds.
                modifier = Modifier.requiredSize(coverWidth, coverHeight)
            )
            if (!ready) {
                // Don't hide the SurfaceView: alpha=0 can prevent a first-frame
                // callback on some Android TV devices. Cover it with the poster
                // until a decoded frame has really appeared.
                AsyncImage(
                    model = item?.background ?: item?.poster,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            if (ready) {
                // Keep the artwork's legibility gradients above moving video.
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
                    colors = listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent)
                )))
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))
                )))
            }
        }
    }
}

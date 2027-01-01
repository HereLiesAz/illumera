package com.hereliesaz.illumera.ui.details

import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.hereliesaz.illumera.data.debrid.downloadingFirst
import androidx.compose.ui.window.PopupProperties

import android.view.KeyEvent
import androidx.compose.animation.*
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.hereliesaz.illumera.ui.home.DpadRepeatGate
import com.hereliesaz.illumera.ui.components.MediaActionTarget
import com.hereliesaz.illumera.ui.components.MediaCardActionMenu
import com.hereliesaz.illumera.ui.util.touchClick
import com.hereliesaz.illumera.ui.components.ButtonEmphasis
import com.hereliesaz.illumera.ui.components.buttonColors
import com.hereliesaz.illumera.data.model.stremio.MetaVideo
import com.hereliesaz.illumera.data.model.stremio.Stream
import com.hereliesaz.illumera.data.tmdb.TmdbEpisodeEnrichment
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// --- STATE & UTILS ---

// Frames to keep asking for focus on the target episode while the panel animates in.
private const val FOCUS_ATTEMPTS = 30

sealed class SidebarState {
    data object Closed : SidebarState()
    /** [initialFocusEpisodeId] is a durably-remembered "last browsed" episode (a
     *  `":$season:$episode"` suffix, matched the same way as [currentEpisodeId] in
     *  [GlassSidebar]) used only on a fresh open with nothing currently playing. */
    data class Episodes(
        val videos: List<MetaVideo>,
        val initialFocusEpisodeId: String? = null,
        val isLoading: Boolean = false
    ) : SidebarState()
    data class Sources(val streamTitle: String, val streams: List<Stream>?, val selectedStreamId: String? = null) : SidebarState()
}

// Handles Back key for sidebar dismissal. Left trapping is handled per-item via focusProperties.
private fun Modifier.dpadNavigation(onBack: () -> Unit, trapLeft: Boolean = true, repeatGate: DpadRepeatGate? = null) = this.onPreviewKeyEvent {
    if (repeatGate?.shouldConsume(it) == true) return@onPreviewKeyEvent true
    when {
        trapLeft && it.key == Key.DirectionLeft && it.type == KeyEventType.KeyDown -> true
        it.key == Key.Back && it.type == KeyEventType.KeyUp -> { onBack(); true }
        else -> false
    }
}

// --- MAIN SIDEBAR ---

@Composable
fun GlassSidebarScaffold(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    panelWidth: Dp = 500.dp,
    panelPadding: PaddingValues = PaddingValues(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 0.dp),
    overlayAlpha: Float = 0.4f,
    enter: EnterTransition = slideInHorizontally { it },
    exit: ExitTransition = slideOutHorizontally { it },
    content: @Composable ColumnScope.() -> Unit
) {
    if (visible) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = overlayAlpha))
                .clickable(onClick = onDismiss)
        )
    }

    AnimatedVisibility(
        visible = visible,
        enter = enter,
        exit = exit,
        modifier = modifier.fillMaxSize()
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
            Column(
                Modifier
                    .fillMaxHeight()
                    .width(panelWidth)
                    .background(Brush.horizontalGradient(
                        colorStops = arrayOf(
                            0.0f to Color(0xCC000000),
                            0.15f to Color(0xD2000000),
                            0.3f to Color(0xD9000000),
                            0.45f to Color(0xE1000000),
                            0.6f to Color(0xE9000000),
                            0.75f to Color(0xF0000000),
                            0.88f to Color(0xF6000000),
                            1.0f to Color(0xFA000000)
                        )
                    ))
                    .pointerInput(Unit) { detectTapGestures { } }
                    .padding(panelPadding)
            ) {
                content()
            }
        }
    }
}

@Composable
fun GlassSidebar(
    state: SidebarState,
    currentEpisodeId: String? = null,
    episodeProgressMap: Map<String, DetailsViewModel.EpisodeProgress> = emptyMap(),
    episodeEnrichmentMap: Map<String, TmdbEpisodeEnrichment> = emptyMap(),
    mediaActionTarget: MediaActionTarget? = null,
    excludedSourceIds: Set<String> = emptySet(),
    sourceListDisabled: Boolean = false,
    streamOutcomes: List<com.hereliesaz.illumera.data.repository.AddonRepository.AddonStreamOutcome> = emptyList(),
    /** Torrent sources being added to, or already in, a debrid service, by lowercase info hash. */
    debridStatuses: Map<String, com.hereliesaz.illumera.data.model.debrid.DebridSourceStatus> = emptyMap(),
    onToggleSourceExcluded: ((Stream) -> Unit)? = null,
    onToggleSourceListDisabled: (() -> Unit)? = null,
    onToggleWatched: (MetaVideo) -> Unit = {},
    onQueueEpisode: (MetaVideo) -> Unit = {},
    onEpisodeSelected: (MetaVideo) -> Unit,
    onSourceSelected: (Stream) -> Unit,
    onBack: () -> Unit,
    onDismiss: () -> Unit
) {
    val isVisible = state !is SidebarState.Closed
    val focusRequester = remember { FocusRequester() }
    val episodesListState = rememberLazyListState()
    var savedSeason by remember { mutableStateOf<Int?>(null) }
    var savedIndex by remember { mutableIntStateOf(0) }
    var previousState by remember { mutableStateOf<SidebarState>(SidebarState.Closed) }

    // Locates which season/index an episode id (or a ":$season:$episode" suffix) falls
    // at within this series' videos. Returns null if not found.
    fun locateEpisode(videos: List<MetaVideo>, episodeId: String): Pair<Int, Int>? {
        val seasonMap = episodesBySeason(videos)
        for ((season, eps) in seasonMap) {
            val idx = eps.indexOfFirst { ep ->
                ep.id == episodeId || episodeId.endsWith(":${ep.season}:${ep.episode}")
            }
            if (idx >= 0) return season to idx
        }
        return null
    }

    // When sidebar opens with episodes, auto-navigate to the currently playing episode,
    // land on the last-browsed episode if freshly opened from details (Closed→Episodes),
    // or preserve position when returning from sources (Sources→Episodes).
    // Resolved during composition, not in an effect: an effect ran after the list had
    // already composed, scrolled and focused with the previous opening's season/index.
    remember(state, currentEpisodeId) {
        if (state is SidebarState.Episodes) {
            val located = currentEpisodeId?.let { locateEpisode(state.videos, it) }
            if (located != null) {
                savedSeason = located.first
                savedIndex = located.second
            } else if (previousState is SidebarState.Closed) {
                // Fresh open from details screen — land on whatever episode was last
                // browsed for this series, if any, otherwise the very first episode.
                val remembered = state.initialFocusEpisodeId?.let { locateEpisode(state.videos, it) }
                if (remembered != null) {
                    savedSeason = remembered.first
                    savedIndex = remembered.second
                } else {
                    savedSeason = null
                    savedIndex = 0 // EpisodesContent scrolls to it.
                }
            }
            // Sources→Episodes: keep savedSeason/savedIndex from the episode click
        }
        previousState = state
        state
    }

    LaunchedEffect(state) {
        if (isVisible) { delay(200); runCatching { focusRequester.requestFocus() } }
    }

    val isEpisodes = state is SidebarState.Episodes
    GlassSidebarScaffold(
        visible = isVisible,
        onDismiss = onDismiss,
        panelWidth = 620.dp
    ) {
        Crossfade(targetState = state, label = "Sidebar") { current ->
            when (current) {
                is SidebarState.Episodes -> EpisodesContent(
                    videos = current.videos,
                    isLoading = current.isLoading,
                    listState = episodesListState,
                    savedSeason = savedSeason,
                    savedIndex = savedIndex,
                    currentEpisodeId = currentEpisodeId,
                    episodeProgressMap = episodeProgressMap,
                    episodeEnrichmentMap = episodeEnrichmentMap,
                    mediaActionTarget = mediaActionTarget,
                    onToggleWatched = onToggleWatched,
                    onQueueEpisode = onQueueEpisode,
                    focusRequester = focusRequester,
                    onEpisodeClick = { ep, s, i -> savedSeason = s; savedIndex = i; onEpisodeSelected(ep) },
                    onSeasonChange = { savedSeason = it },
                    onDismiss = onDismiss
                )
                is SidebarState.Sources -> SourcesContent(
                    title = current.streamTitle,
                    streams = current.streams,
                    selectedStreamId = current.selectedStreamId,
                    focusRequester = focusRequester,
                    excludedSourceIds = excludedSourceIds,
                    sourceListDisabled = sourceListDisabled,
                    streamOutcomes = streamOutcomes,
                    debridStatuses = debridStatuses,
                    onToggleSourceExcluded = onToggleSourceExcluded,
                    onToggleSourceListDisabled = onToggleSourceListDisabled,
                    onSourceClick = onSourceSelected,
                    onBack = onBack
                )
                else -> {}
                }
            }
        }
}

// --- CONTENT: SEASONS/EPISODES ---

/**
 * Episodes grouped by season, in season order. Addons sometimes list the same episode
 * twice; the list keys each row by season, episode and id, and a repeated key crashes
 * it, so repeats are dropped (first one wins).
 */
internal fun episodesBySeason(videos: List<MetaVideo>): java.util.SortedMap<Int, List<MetaVideo>> =
    videos.filter { it.season > 0 }
        .distinctBy { Triple(it.season, it.episode, it.id) }
        .groupBy { it.season }
        .toSortedMap()

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun EpisodesContent(
    videos: List<MetaVideo>,
    listState: LazyListState,
    savedSeason: Int?,
    savedIndex: Int,
    currentEpisodeId: String? = null,
    episodeProgressMap: Map<String, DetailsViewModel.EpisodeProgress> = emptyMap(),
    episodeEnrichmentMap: Map<String, TmdbEpisodeEnrichment> = emptyMap(),
    mediaActionTarget: MediaActionTarget? = null,
    onToggleWatched: (MetaVideo) -> Unit = {},
    onQueueEpisode: (MetaVideo) -> Unit = {},
    focusRequester: FocusRequester,
    onEpisodeClick: (MetaVideo, Int, Int) -> Unit,
    onSeasonChange: (Int) -> Unit,
    onDismiss: () -> Unit,
    isLoading: Boolean = false
) {
    val seasons = remember(videos) { episodesBySeason(videos) }
    var selectedSeason by remember(savedSeason) {
        mutableIntStateOf(savedSeason ?: seasons.keys.minOrNull() ?: 1)
    }
    val episodes = seasons[selectedSeason] ?: emptyList()

    val seasonListState = rememberLazyListState()
    val seasonRailRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val repeatGate = remember {
        DpadRepeatGate(verticalRepeatIntervalMs = 200L)
    }

    LaunchedEffect(selectedSeason) {
        onSeasonChange(selectedSeason)
        val seasonIndex = seasons.keys.indexOf(selectedSeason)
        if (seasonIndex >= 0) {
            val visible = seasonListState.layoutInfo.visibleItemsInfo.any { it.index == seasonIndex }
            if (!visible) runCatching { seasonListState.scrollToItem(seasonIndex) }
        }
    }

    // Primary target when entering the episode list: the last episode browsed in this
    // season, otherwise the first unwatched episode.
    val lastFocusedEpisodeBySeason = remember(videos) { mutableStateMapOf<Int, Int>() }
    fun primaryEpisodeIndex(season: Int): Int {
        val eps = seasons[season].orEmpty()
        if (eps.isEmpty()) return 0
        lastFocusedEpisodeBySeason[season]?.let { return it.coerceIn(0, eps.lastIndex) }
        val firstUnwatched = eps.indexOfFirst { ep ->
            episodeProgressMap["S${ep.season}:E${ep.episode}"]?.watched != true
        }
        return if (firstUnwatched >= 0) firstUnwatched else 0
    }

    val primaryEpisodeRequester = remember { FocusRequester() }
    val primaryIndex = primaryEpisodeIndex(selectedSeason)

    fun focusPrimaryEpisode(season: Int) {
        scope.launch {
            withFrameNanos { }
            val target = primaryEpisodeIndex(season)
            val visible = listState.layoutInfo.visibleItemsInfo.any { it.index == target }
            if (!visible) {
                runCatching { listState.scrollToItem(target) }
                withFrameNanos { }
            }
            runCatching { primaryEpisodeRequester.requestFocus() }
        }
    }

    // Set while the season rail drives the change; focusPrimaryEpisode owns the scroll.
    var seasonChangedByRail by remember { mutableStateOf(false) }

    LaunchedEffect(savedIndex, selectedSeason) {
        if (seasonChangedByRail) {
            seasonChangedByRail = false
            return@LaunchedEffect
        }
        if (episodes.isNotEmpty() && savedIndex in episodes.indices) {
            runCatching { listState.scrollToItem(savedIndex) }
            // Focus the target once it is laid out; the sidebar's own timed request can
            // land before the scroll does and miss an episode far down the list. While the
            // panel is still sliding in the row may not be attached yet, so keep trying.
            repeat(FOCUS_ATTEMPTS) {
                withFrameNanos { }
                if (runCatching { focusRequester.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            }
        }
    }

    Column {
        Text(
            "More Episodes",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(bottom = 16.dp)
        )

        Row(Modifier.fillMaxSize()) {
            if (seasons.isNotEmpty()) {
                // Same interaction model as the Sources sidebar: a thin left rail selects
                // the group, while the full-width list on the right contains the items.
                LazyColumn(
                    state = seasonListState,
                    modifier = Modifier
                        .width(48.dp)
                        .fillMaxHeight()
                        .focusProperties { up = FocusRequester.Cancel }
                        .dpadNavigation(
                            onBack = onDismiss,
                            trapLeft = true,
                            repeatGate = repeatGate
                        ),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(seasons.keys.toList(), key = { it }) { num ->
                        SourceColumnItem(
                            name = "Season $num",
                            isSelected = num == selectedSeason,
                            modifier = Modifier
                                .then(
                                    if (num == selectedSeason) {
                                        Modifier.focusRequester(seasonRailRequester)
                                    } else {
                                        Modifier
                                    }
                                )
                                .focusProperties { right = primaryEpisodeRequester },
                            onClick = {
                                if (num != selectedSeason) seasonChangedByRail = true
                                selectedSeason = num
                                focusPrimaryEpisode(num)
                            }
                        )
                    }
                }

                Spacer(Modifier.width(16.dp))
            }

            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .weight(1f)
                    .dpadNavigation(
                        onBack = {
                            if (seasons.isNotEmpty()) {
                                runCatching { seasonRailRequester.requestFocus() }
                            } else {
                                onDismiss()
                            }
                        },
                        trapLeft = false,
                        repeatGate = repeatGate
                    )
            ) {
                if (episodes.isEmpty()) {
                    item {
                        Text(
                            if (isLoading) "Loading episodes…" else
                                "No episodes available from the installed metadata providers.",
                            color = Color.Gray
                        )
                    }
                } else {
                    itemsIndexed(
                        episodes,
                        key = { _, ep -> "${ep.season}:${ep.episode}:${ep.id}" }
                    ) { index, ep ->
                        val isTarget = index == (if (savedIndex in episodes.indices) savedIndex else 0)
                        val mod = Modifier
                            .then(if (isTarget) Modifier.focusRequester(focusRequester) else Modifier)
                            .then(if (index == primaryIndex) Modifier.focusRequester(primaryEpisodeRequester) else Modifier)
                            .onFocusChanged {
                                if (it.isFocused) lastFocusedEpisodeBySeason[selectedSeason] = index
                            }
                            .then(
                                if (index == 0) {
                                    Modifier.focusProperties { up = FocusRequester.Cancel }
                                } else {
                                    Modifier
                                }
                            )

                        val isCurrentEpisode = currentEpisodeId != null && (
                            ep.id == currentEpisodeId ||
                                currentEpisodeId.endsWith(":${ep.season}:${ep.episode}")
                            )
                        val epKey = "S${ep.season}:E${ep.episode}"
                        val epProgress = episodeProgressMap[epKey]
                        val epEnrichment = episodeEnrichmentMap[epKey]

                        EpisodeItem(
                            episode = ep,
                            isPlaying = isCurrentEpisode,
                            progress = epProgress?.progress,
                            isWatched = epProgress?.watched ?: false,
                            enrichment = epEnrichment,
                            mediaActionTarget = mediaActionTarget?.forEpisode(ep),
                            onToggleWatched = { onToggleWatched(ep) },
                            onQueue = { onQueueEpisode(ep) },
                            leftRequester = if (seasons.isNotEmpty()) seasonRailRequester else null,
                            thumbnailModifier = mod,
                            listState = listState,
                            onClick = { onEpisodeClick(ep, selectedSeason, index) }
                        )
                    }
                }
            }
        }
    }
}

// --- CONTENT: SOURCES ---

/** "Sort by", then, once a field is chosen, "<" or ">" and the value that bounds it. */
@Composable
private fun SourceViewControls() {
    val view = com.hereliesaz.illumera.data.stream.SourceView
    val fields = com.hereliesaz.illumera.data.stream.SourceView.Field.entries
    val sortOptions = listOf("Default") + fields.map { it.label }
    FilterDropdown(view.field?.label ?: "Sort by", sortOptions, Modifier.width(132.dp)) { picked ->
        view.sortBy(fields.getOrNull(sortOptions.indexOf(picked) - 1))
    }
    val field = view.field ?: return
    SourceBoundToggle(view.moreThan) { view.moreThan = !view.moreThan }
    val limits = view.limits(field)
    val limitOptions = listOf("Any") + limits.map { it.label }
    FilterDropdown(view.limit?.label ?: "Any", limitOptions, Modifier.width(116.dp)) { picked ->
        view.limit = limits.getOrNull(limitOptions.indexOf(picked) - 1)
    }
}

/** "<" or ">", styled as the dropdowns it sits between. */
@Composable
private fun SourceBoundToggle(moreThan: Boolean, onToggle: () -> Unit) {
    var isFocused by remember { mutableStateOf(false) }
    val colors = buttonColors(focused = isFocused)
    Button(
        onClick = onToggle,
        colors = ButtonDefaults.buttonColors(containerColor = colors.container, contentColor = colors.content),
        modifier = Modifier
            .onFocusChanged { isFocused = it.isFocused }
            .border(colors.borderWidth, colors.border, RoundedCornerShape(8.dp)),
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(if (moreThan) ">" else "<", color = colors.content)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SourcesContent(
    title: String,
    streams: List<Stream>?,
    selectedStreamId: String? = null,
    focusRequester: FocusRequester,
    excludedSourceIds: Set<String> = emptySet(),
    sourceListDisabled: Boolean = false,
    streamOutcomes: List<com.hereliesaz.illumera.data.repository.AddonRepository.AddonStreamOutcome> = emptyList(),
    debridStatuses: Map<String, com.hereliesaz.illumera.data.model.debrid.DebridSourceStatus> = emptyMap(),
    onToggleSourceExcluded: ((Stream) -> Unit)? = null,
    onToggleSourceListDisabled: (() -> Unit)? = null,
    onSourceClick: (Stream) -> Unit,
    onBack: () -> Unit
) {
    val actualStreams = streams ?: emptyList()
    var filter by remember { mutableStateOf("All Addons") }

    val addonNames = remember(actualStreams) {
        listOf("All Addons") + actualStreams
            .mapNotNull { it.addonDisplayName?.takeIf(String::isNotBlank) }
            .distinct()
    }

    val downloads = com.hereliesaz.illumera.ui.components.LocalDownloadActions.current
    val view = com.hereliesaz.illumera.data.stream.SourceView
    val inAddon = remember(actualStreams, filter, downloads.removed, view.field, view.limit, view.moreThan) {
        view.order(actualStreams.filter(view::passes))
    }.let { limited ->
        limited
            .filter {
                (filter == "All Addons" || it.addonDisplayName == filter) &&
                    it.infoHash?.trim()?.lowercase() !in downloads.removed
            }
    }
    // Downloads sit on top, with their percentage.
    val filtered = inAddon.downloadingFirst(debridStatuses).sortedBy {
        val local = downloads.onDevice[it.infoHash?.trim()?.lowercase()]
        if (local != null && !local.done) 0 else 1
    }

    // The first picked download that can stream plays, unless something already is.
    LaunchedEffect(debridStatuses, downloads) {
        if (selectedStreamId != null) return@LaunchedEffect
        val ready = actualStreams.firstOrNull {
            val hash = it.infoHash?.trim()?.lowercase()
            hash in downloads.picked && (
                debridStatuses[hash]?.kind == com.hereliesaz.illumera.data.model.debrid.DebridSourceStatus.Kind.READY ||
                    downloads.onDevice[hash]?.streamable == true
                )
        } ?: return@LaunchedEffect
        downloads.picked.clear()
        onSourceClick(ready)
    }

    // -1 (not 0) when selectedStreamId doesn't appear in this filtered subset — otherwise
    // item 0 would wrongly get the "Playing" badge for a stream from a different filter.
    val selectedIndex = remember(filtered, selectedStreamId) {
        if (selectedStreamId == null) -1
        else {
            filtered.indexOfFirst { s ->
                (s.sourceSelectionId ?: s.addonTransportUrl ?: s.url) == selectedStreamId
            }
        }
    }

    // Where initial D-pad focus lands — always a real index (falls back to 0) so the list
    // is navigable even when nothing is "Playing" yet, unlike selectedIndex above.
    val focusIndex = if (selectedIndex >= 0) selectedIndex else 0

    val listState = rememberLazyListState()
    val repeatGate = remember { DpadRepeatGate(verticalRepeatIntervalMs = 200L) }

    LaunchedEffect(focusIndex, filtered) {
        if (filtered.isNotEmpty() && focusIndex > 0) {
            runCatching { listState.scrollToItem(focusIndex) }
        }
    }

    Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Select Source", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
            Spacer(Modifier.weight(1f))
            SourceViewControls()
        }
        Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        // Per addon: how many sources it gave, or why none. Makes a short list explainable.
        if (streams != null && streamOutcomes.isNotEmpty()) {
            Text(
                streamOutcomes.sortedByDescending { it.count }.joinToString(" · ") { o ->
                    o.addonName + " " + (o.problem?.let { p -> if (o.count > 0) "${o.count} ($p)" else p } ?: o.count.toString())
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
            )
        }
        Spacer(Modifier.height(16.dp))

        if (streams == null) {
            Box(
                Modifier.fillMaxSize()
                    .focusRequester(focusRequester)
                    .dpadNavigation(onBack)
                    .focusable(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(16.dp))
                    Text("Loading streams...", color = Color.LightGray)
                }
            }
        } else {
            Row(Modifier.fillMaxSize()) {
                // Left column: addon source names, sideways text, stays thin
                LazyColumn(
                    modifier = Modifier
                        .width(48.dp)
                        .fillMaxHeight()
                        .focusProperties { up = FocusRequester.Cancel }
                        .dpadNavigation(onBack, trapLeft = true),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(addonNames, key = { it }) { name ->
                        SourceColumnItem(
                            name = name,
                            isSelected = name == filter,
                            onClick = { filter = name }
                        )
                    }
                }

                Spacer(Modifier.width(16.dp))

                // Right column: results for the selected source
                LazyColumn(
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .dpadNavigation(onBack, trapLeft = false, repeatGate = repeatGate)
                ) {
                    if (filtered.isEmpty()) item {
                        Box(Modifier.fillMaxWidth().padding(top = 32.dp), contentAlignment = Alignment.Center) {
                            Text("No streams found.", color = Color.Gray, style = MaterialTheme.typography.bodyLarge)
                        }
                    } else {
                        itemsIndexed(filtered, key = { index, s -> "${index}_${s.sourceSelectionId ?: s.addonTransportUrl ?: s.url ?: index}" }) { index, s ->
                            val hash = s.infoHash?.trim()?.lowercase()
                            val status = hash?.let(debridStatuses::get)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                            RawSourceItem(
                                stream = s,
                                isPlaying = index == selectedIndex && selectedStreamId != null,
                                isExcluded = (s.sourceSelectionId ?: s.addonTransportUrl ?: s.url) in excludedSourceIds,
                                sourceListDisabled = sourceListDisabled,
                                debridStatus = s.infoHash?.trim()?.lowercase()?.let(debridStatuses::get),
                                onToggleExcluded = onToggleSourceExcluded?.let { callback -> { callback(s) } },
                                onToggleSourceListDisabled = onToggleSourceListDisabled,
                                downloadMenu = if (hash == null || !downloads.canDownload) emptyList() else buildList {
                                    val onDevice = downloads.onDevice[hash]
                                    if (startAction(downloads, onDevice, status != null) || !downloads.usesDebrid && onDevice == null) {
                                        add("Start download" to { downloads.picked.add(hash); downloads.onStart(s) })
                                    }
                                    if (onDevice != null && !onDevice.paused && !onDevice.done) {
                                        add("Pause download" to { downloads.picked.remove(hash); downloads.onPause(s) })
                                    }
                                    if (onDevice != null || status != null) {
                                        add("Remove" to { downloads.picked.remove(hash); downloads.onRemove(s) })
                                    }
                                },
                                deviceDownload = hash?.let(downloads.onDevice::get),
                                modifier = Modifier.weight(1f).then(
                                    if (index == focusIndex) Modifier.focusRequester(focusRequester) else Modifier
                                )
                            ) { onSourceClick(s) }
                            val local = hash?.let(downloads.onDevice::get)
                            if (hash != null && downloads.canDownload) {
                                val start = startAction(downloads, local, status != null)
                                val pause = local != null && !local.paused && !local.done
                                val remove = local != null || status != null &&
                                    status.kind != com.hereliesaz.illumera.data.model.debrid.DebridSourceStatus.Kind.READY
                                if (start) {
                                    IconButton(onClick = { downloads.picked.add(hash); downloads.onStart(s) }) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = "Start download", tint = MaterialTheme.colorScheme.onBackground)
                                    }
                                }
                                if (pause) {
                                    IconButton(onClick = { downloads.picked.remove(hash); downloads.onPause(s) }) {
                                        Icon(Icons.Default.Pause, contentDescription = "Pause download", tint = MaterialTheme.colorScheme.onBackground)
                                    }
                                }
                                if (remove) {
                                    IconButton(onClick = { downloads.picked.remove(hash); downloads.onRemove(s) }) {
                                        Icon(Icons.Default.Block, contentDescription = "Remove download", tint = MaterialTheme.colorScheme.onBackground)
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

// Swaps a Text's measured width/height so it reserves vertical space while rendering sideways.
private fun Modifier.verticalText() = this
    .layout { measurable, constraints ->
        val placeable = measurable.measure(Constraints())
        layout(placeable.height, placeable.width) {
            placeable.place(
                x = -(placeable.width / 2 - placeable.height / 2),
                y = -(placeable.height / 2 - placeable.width / 2)
            )
        }
    }
    .rotate(-90f)

@Composable
fun SourceColumnItem(name: String, isSelected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var isFocused by remember { mutableStateOf(false) }
    val primary = MaterialTheme.colorScheme.primary
    Box(
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { isFocused = it.isFocused }
            .clip(RoundedCornerShape(6.dp))
            .background(if (isSelected) MaterialTheme.colorScheme.onBackground.copy(alpha = 0.22f) else Color.Transparent)
            .border(if (isFocused) 2.dp else 0.dp, if (isFocused) primary else Color.Transparent, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .focusable()
            .padding(vertical = 10.dp, horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            softWrap = false,
            color = when {
                isSelected -> MaterialTheme.colorScheme.onBackground
                isFocused -> primary
                else -> Color.LightGray
            },
            modifier = Modifier.verticalText()
        )
    }
}

// --- ITEMS & UI COMPONENTS ---

@Composable
fun FilterDropdown(currentValue: String, options: List<String>, modifier: Modifier, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var isFocused by remember { mutableStateOf(false) }

    // Size calculation for symmetry
    var rowWidth by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current

    val primary = MaterialTheme.colorScheme.primary
    val colors = buttonColors(focused = isFocused)

    Box(modifier) {
        Button(
            onClick = { expanded = true },
            colors = ButtonDefaults.buttonColors(containerColor = colors.container, contentColor = colors.content),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { isFocused = it.isFocused }
                .onSizeChanged {
                    // Capture width of the button to apply to dropdown
                    rowWidth = with(density) { it.width.toDp() }
                }
                .border(colors.borderWidth, colors.border, RoundedCornerShape(8.dp)),
            shape = RoundedCornerShape(8.dp)
        ) {
            Text(currentValue, color = colors.content, modifier = Modifier.weight(1f))
            Icon(Icons.Default.ArrowDropDown, null, tint = colors.content)
        }

        // HACK: DropdownMenu in standard M3 doesn't support 'containerColor' param easily.
        // It uses the internal Surface color. To get transparency, we override the theme
        // strictly for this block to force the Surface to be transparent.
        MaterialTheme(
            colorScheme = MaterialTheme.colorScheme.copy(surface = Color.Transparent),
            shapes = MaterialTheme.shapes.copy(extraSmall = RoundedCornerShape(8.dp))
        ) {
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier
                    .width(rowWidth) // Enforce symmetry
                    // Apply the glass gradient here manually
                    .background(
                        brush = Brush.horizontalGradient(
                            colorStops = arrayOf(
                                0.0f to Color(0xCC000000),
                                0.15f to Color(0xD2000000),
                                0.3f to Color(0xD9000000),
                                0.45f to Color(0xE1000000),
                                0.6f to Color(0xE9000000),
                                0.75f to Color(0xF0000000),
                                0.88f to Color(0xF6000000),
                                1.0f to Color(0xFA000000)
                            )
                        ),
                        shape = RoundedCornerShape(8.dp)
                    )
                    // Clip ensures the background respects the rounded shape
                    .clip(RoundedCornerShape(8.dp))
                    .border(1.dp, Color.Gray.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
            ) {
                com.hereliesaz.illumera.ui.audio.FollowNavigationSounds() // Menus are their own window.
                // Calculate which item should be focused based on currentValue
                val selectedIndex = remember(options, currentValue) { options.indexOf(currentValue).coerceAtLeast(0) }

                // Create a FocusRequester for every item so we can target the specific one
                val itemRequesters = remember(options.size) { List(options.size) { FocusRequester() } }

                // Trigger focus on the selected item when the menu opens
                LaunchedEffect(Unit) {
                    delay(100)
                    runCatching { itemRequesters[selectedIndex].requestFocus() }
                }

                options.forEachIndexed { index, opt ->
                    var isItemFocused by remember { mutableStateOf(false) }

                    DropdownMenuItem(
                        text = {
                            Text(
                                text = opt,
                                color = if (isItemFocused) primary else MaterialTheme.colorScheme.onBackground
                            )
                        },
                        onClick = { onSelect(opt); expanded = false },
                        modifier = Modifier
                            .focusRequester(itemRequesters[index])
                            .onFocusChanged { isItemFocused = it.isFocused }
                    )
                }
            }
        }
    }
}

@Composable
fun SeasonTab(number: Int, isSelected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var isFocused by remember { mutableStateOf(false) }
    val primary = MaterialTheme.colorScheme.primary
    Box(
        modifier.clip(RoundedCornerShape(4.dp))
            .background(if (isFocused) primary else if (isSelected) MaterialTheme.colorScheme.onBackground.copy(alpha = 0.3f) else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.12f))
            .onFocusChanged { isFocused = it.isFocused }
            .clickable(onClick = onClick).focusable().padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text("Season $number", color = if (isFocused) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun EpisodeItem(
    episode: MetaVideo,
    isPlaying: Boolean = false,
    progress: Float? = null,
    isWatched: Boolean = false,
    enrichment: TmdbEpisodeEnrichment? = null,
    mediaActionTarget: MediaActionTarget? = null,
    onToggleWatched: () -> Unit = {},
    onQueue: () -> Unit = {},
    leftRequester: FocusRequester? = null,
    thumbnailModifier: Modifier = Modifier,
    listState: LazyListState? = null,
    onClick: () -> Unit
) {
    var thumbnailFocused by remember { mutableStateOf(false) }
    var buttonFocused by remember { mutableStateOf(false) }
    var contextMenuExpanded by remember(mediaActionTarget?.key) { mutableStateOf(false) }
    var dpadLongPressTriggered by remember { mutableStateOf(false) }
    var dpadKeyHeld by remember { mutableStateOf(false) }
    LaunchedEffect(contextMenuExpanded) {
        if (!contextMenuExpanded) {
            dpadKeyHeld = false
            dpadLongPressTriggered = false
        }
    }
    LaunchedEffect(dpadKeyHeld) {
        if (dpadKeyHeld) {
            delay(1_000L)
            if (dpadKeyHeld && !dpadLongPressTriggered && mediaActionTarget != null) {
                dpadLongPressTriggered = true
                contextMenuExpanded = true
            }
        }
    }
    val isFocused = thumbnailFocused || buttonFocused
    val primary = MaterialTheme.colorScheme.primary
    val thumbnailRequester = remember { FocusRequester() }
    val buttonRequester = remember { FocusRequester() }
    val queueRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    // Counteract BringIntoView scroll when the mark button gets focus
    LaunchedEffect(buttonFocused) {
        if (buttonFocused && listState != null) {
            val savedIndex = listState.firstVisibleItemIndex
            val savedOffset = listState.firstVisibleItemScrollOffset
            delay(50) // Wait for BringIntoView to execute
            listState.scrollToItem(savedIndex, savedOffset) // Scroll back
        }
    }

    // Use TMDB data when available, fall back to addon data
    val title = enrichment?.title
        ?: episode.title.takeIf { it.isNotBlank() && it != "Episode" }
        ?: "Episode ${episode.episode}"
    val overview = enrichment?.overview ?: episode.overview
    val thumbnail = enrichment?.thumbnail ?: episode.thumbnail
    val runtime = enrichment?.runtimeMinutes
    val releaseDate = remember(enrichment?.airDate, episode.released) {
        enrichment?.airDate ?: episode.released?.take(10)
    }

    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top
    ) {
        // Thumbnail
        Box(
            thumbnailModifier
                .width(200.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(6.dp))
                .border(
                    if (thumbnailFocused) 2.dp else 0.dp,
                    if (thumbnailFocused) primary else Color.Transparent,
                    RoundedCornerShape(6.dp)
                )
                .focusRequester(thumbnailRequester)
                .focusProperties {
                    left = leftRequester ?: FocusRequester.Cancel
                    right = queueRequester
                }
                .onFocusChanged {
                    thumbnailFocused = it.isFocused
                    if (!it.isFocused && !dpadLongPressTriggered) dpadKeyHeld = false
                }
                .touchClick(
                    onClick = onClick,
                    onLongClick = mediaActionTarget?.let { { contextMenuExpanded = true } }
                )
                .onPreviewKeyEvent { event ->
                    val native = event.nativeKeyEvent
                    val activation = native.keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                        native.keyCode == KeyEvent.KEYCODE_ENTER ||
                        native.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER ||
                        native.keyCode == KeyEvent.KEYCODE_BUTTON_A
                    if (!activation) return@onPreviewKeyEvent false
                    // No long-press menu (the player's episode list): OK is a plain click.
                    // touchClick only hears touch, so without this the remote did nothing.
                    if (mediaActionTarget == null) {
                        if (native.action == KeyEvent.ACTION_UP) onClick()
                        return@onPreviewKeyEvent true
                    }
                    when (native.action) {
                        KeyEvent.ACTION_DOWN -> {
                            dpadKeyHeld = true
                            dpadLongPressTriggered
                        }
                        KeyEvent.ACTION_UP -> {
                            dpadKeyHeld = false
                            if (dpadLongPressTriggered) {
                                // The menu already opened while held; the release is not a click.
                                dpadLongPressTriggered = false
                                true
                            } else {
                                onClick()
                                true
                            }
                        }
                        else -> false
                    }
                }
                .focusable()
        ) {
            if (thumbnail != null) {
                com.hereliesaz.illumera.ui.components.ArtImage(
                    model = thumbnail,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.onBackground.copy(0.08f)))
            }

            // Darken thumbnail for watched episodes
            if (isWatched) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(0.4f)))
            }

            // S:E label at bottom-left
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .background(Color.Black.copy(0.7f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    "S${episode.season} : E${episode.episode}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White
                )
            }

            // Progress bar floating near bottom of thumbnail
            if (mediaActionTarget != null) {
                MediaCardActionMenu(
                    target = mediaActionTarget,
                    expanded = contextMenuExpanded,
                    focusable = !dpadKeyHeld,
                    onDismissRequest = { if (!dpadKeyHeld) contextMenuExpanded = false }
                )
            }

            if (progress != null && progress > 0f && !isWatched) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(1.5.dp))
                        .background(Color.White.copy(0.3f))
                ) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progress.coerceIn(0f, 1f))
                            .clip(RoundedCornerShape(1.5.dp))
                            .background(primary)
                    )
                }
            }
        }

        Spacer(Modifier.width(14.dp))

        // Episode info with mark-as-watched button at bottom-right
        Box(Modifier.weight(1f)) {
            Column {
                // Title
                Text(
                    title,
                    color = when {
                        isWatched -> MaterialTheme.colorScheme.onBackground.copy(0.4f)
                        isFocused -> MaterialTheme.colorScheme.onBackground
                        else -> MaterialTheme.colorScheme.onBackground.copy(0.85f)
                    },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )

                // Synopsis
                if (!overview.isNullOrBlank()) {
                    Text(
                        overview,
                        color = MaterialTheme.colorScheme.onBackground.copy(0.5f),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 4,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                // Runtime + release date + status
                Row(
                    modifier = Modifier.padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (runtime != null) {
                        Text(
                            "(${runtime} min)",
                            color = MaterialTheme.colorScheme.onBackground.copy(0.4f),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (releaseDate != null) {
                        Text(
                            releaseDate,
                            color = MaterialTheme.colorScheme.onBackground.copy(0.35f),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (isPlaying) {
                        Text(
                            "Playing",
                            style = MaterialTheme.typography.labelSmall,
                            color = primary
                        )
                    }
                }
            }

            // Mark as watched button — top-right
            Row(
                modifier = Modifier.align(Alignment.TopEnd),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val queueInteraction = remember { MutableInteractionSource() }
                val queueFocused by queueInteraction.collectIsFocusedAsState()
                val queueColors = buttonColors(focused = queueFocused)
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .focusRequester(queueRequester)
                        .focusProperties { left = thumbnailRequester; right = buttonRequester }
                        .onPreviewKeyEvent { event ->
                            // Secondary control: Up/Down leave via the episode itself, so they
                            // step episode-to-episode instead of button-to-button.
                            if (event.type == KeyEventType.KeyDown &&
                                (event.key == Key.DirectionUp || event.key == Key.DirectionDown)
                            ) {
                                thumbnailRequester.requestFocus()
                            }
                            false
                        }
                        .clip(CircleShape)
                        .background(queueColors.container)
                        .border(queueColors.borderWidth, queueColors.border, CircleShape)
                        .clickable(interactionSource = queueInteraction, indication = null) { onQueue() }
                        .focusable(interactionSource = queueInteraction),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Add episode to queue", tint = queueColors.content)
                }
                WatchedToggleButton(
                    isWatched = isWatched,
                    isFocused = buttonFocused,
                    focusRequester = buttonRequester,
                    thumbnailRequester = thumbnailRequester,
                    leftRequester = queueRequester,
                    onFocusChanged = { buttonFocused = it },
                    onClick = onToggleWatched
                )
            }
        }
    }
}

@Composable
private fun WatchedToggleButton(
    isWatched: Boolean,
    isFocused: Boolean,
    focusRequester: FocusRequester,
    thumbnailRequester: FocusRequester,
    leftRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val targetWidth = if (isFocused) if (isWatched) 100.dp else 138.dp else 24.dp
    val animatedWidth by animateDpAsState(
        targetValue = targetWidth,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "watchedBtnWidth"
    )

    val colors = buttonColors(
        focused = isFocused,
        emphasis = if (isWatched) ButtonEmphasis.Selected else ButtonEmphasis.Normal
    )

    Row(
        modifier = modifier
            .width(animatedWidth)
            .height(24.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.container)
            .border(colors.borderWidth, colors.border, RoundedCornerShape(12.dp))
            .focusRequester(focusRequester)
            .focusProperties { left = leftRequester; right = FocusRequester.Cancel }
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && (event.key == Key.DirectionUp || event.key == Key.DirectionDown)) {
                    // Move to the episode first, then let the system handle up/down to adjacent episodes
                    thumbnailRequester.requestFocus()
                    false // Don't consume — let the key propagate from the thumbnail
                } else false
            }
            .onFocusChanged { onFocusChanged(it.isFocused) }
            .clickable(onClick = onClick)
            .focusable()
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Text(
            if (isWatched) "✓" else "+",
            color = colors.content,
            style = MaterialTheme.typography.labelMedium
        )

        if (isFocused) {
            Spacer(Modifier.width(4.dp))
            Text(
                if (isWatched) "Watched" else "Mark as watched",
                color = colors.content,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1
            )
        }
    }
}

/** Whether a row offers "start": always for an idle or paused device download, and in Downloader mode for debrid. */
private fun startAction(
    downloads: com.hereliesaz.illumera.ui.components.DownloadActions,
    local: com.hereliesaz.illumera.data.torrent.DeviceDownload?,
    inDebrid: Boolean
): Boolean =
    if (downloads.usesDebrid) downloads.downloaderMode && !inDebrid
    else local?.paused == true || local == null && downloads.downloaderMode

@Composable
fun RawSourceItem(
    stream: Stream,
    isPlaying: Boolean = false,
    isExcluded: Boolean = false,
    sourceListDisabled: Boolean = false,
    debridStatus: com.hereliesaz.illumera.data.model.debrid.DebridSourceStatus? = null,
    onToggleExcluded: (() -> Unit)? = null,
    onToggleSourceListDisabled: (() -> Unit)? = null,
    downloadMenu: List<Pair<String, () -> Unit>> = emptyList(),
    deviceDownload: com.hereliesaz.illumera.data.torrent.DeviceDownload? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }
    val hasContextActions = onToggleExcluded != null || onToggleSourceListDisabled != null || downloadMenu.isNotEmpty()
    var dpadLongPressTriggered by remember { mutableStateOf(false) }
    var dpadKeyHeld by remember { mutableStateOf(false) }
    LaunchedEffect(menuExpanded) {
        if (!menuExpanded) {
            dpadKeyHeld = false
            dpadLongPressTriggered = false
        }
    }
    LaunchedEffect(dpadKeyHeld) {
        if (dpadKeyHeld) {
            delay(1_000L)
            if (dpadKeyHeld && !dpadLongPressTriggered && hasContextActions) {
                dpadLongPressTriggered = true
                menuExpanded = true
            }
        }
    }
    val primary = MaterialTheme.colorScheme.primary
    val mainText = stream.description ?: stream.title ?: stream.name ?: "Unknown"
    val subText = listOfNotNull(
        stream.addonDisplayName?.takeIf { it.isNotBlank() }?.let { "[$it]" },
        stream.name?.takeIf { it.isNotBlank() }
    ).joinToString(" ")

    Box(modifier = modifier.fillMaxWidth()) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = when {
                    isExcluded -> MaterialTheme.colorScheme.onBackground.copy(0.025f)
                    isFocused -> MaterialTheme.colorScheme.onBackground.copy(0.1f)
                    else -> MaterialTheme.colorScheme.onBackground.copy(0.05f)
                }
            ),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged {
                    isFocused = it.isFocused
                    if (!it.isFocused && !dpadLongPressTriggered) dpadKeyHeld = false
                }
                .border(
                    when {
                        isFocused -> 3.dp
                        isExcluded || debridStatus?.kind == com.hereliesaz.illumera.data.model.debrid.DebridSourceStatus.Kind.READY -> 1.dp
                        else -> 0.dp
                    },
                    when {
                        isFocused -> primary
                        isExcluded -> MaterialTheme.colorScheme.onBackground.copy(0.25f)
                        // Already in a debrid account: a plain outline, never the cursor's accent.
                        debridStatus?.kind == com.hereliesaz.illumera.data.model.debrid.DebridSourceStatus.Kind.READY ->
                            MaterialTheme.colorScheme.onBackground.copy(0.5f)
                        else -> Color.Transparent
                    },
                    RoundedCornerShape(8.dp)
                )
                .touchClick(
                    onClick = onClick,
                    onLongClick = if (hasContextActions) ({ menuExpanded = true }) else null
                )
                .onPreviewKeyEvent { event ->
                    val native = event.nativeKeyEvent
                    val activation = native.keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                        native.keyCode == KeyEvent.KEYCODE_ENTER ||
                        native.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER ||
                        native.keyCode == KeyEvent.KEYCODE_BUTTON_A
                    if (!activation) return@onPreviewKeyEvent false
                    when (native.action) {
                        KeyEvent.ACTION_DOWN -> {
                            if (hasContextActions) dpadKeyHeld = true
                            dpadLongPressTriggered
                        }
                        KeyEvent.ACTION_UP -> {
                            dpadKeyHeld = false
                            if (dpadLongPressTriggered) {
                                // The menu already opened while held; the release is not a click.
                                dpadLongPressTriggered = false
                                true
                            } else {
                                onClick()
                                true
                            }
                        }
                        else -> false
                    }
                }
                .focusable()
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        mainText,
                        style = MaterialTheme.typography.bodyLarge,
                        color = when {
                            isExcluded -> MaterialTheme.colorScheme.onBackground.copy(0.35f)
                            isFocused -> MaterialTheme.colorScheme.onBackground
                            else -> Color.LightGray
                        },
                        modifier = Modifier.weight(1f)
                    )
                    deviceDownload?.let { local ->
                        Text(
                            local.label(),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground.copy(0.85f),
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                    debridStatus?.let { status ->
                        Text(
                            // Every state carries its percentage: a send that has not been
                            // accepted is 0%, a ready one is 100%.
                            when (status.kind) {
                                com.hereliesaz.illumera.data.model.debrid.DebridSourceStatus.Kind.READY -> "In debrid · 100%"
                                com.hereliesaz.illumera.data.model.debrid.DebridSourceStatus.Kind.ADDING -> "Adding to debrid · 0%"
                                com.hereliesaz.illumera.data.model.debrid.DebridSourceStatus.Kind.DOWNLOADING ->
                                    status.percent?.let { "In debrid · $it%" } ?: "In debrid · downloading"
                            },
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground.copy(0.85f),
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                    when {
                        isPlaying -> Text(
                            "Playing",
                            style = MaterialTheme.typography.labelSmall,
                            color = primary,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                        isExcluded -> Text(
                            "Excluded",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onBackground.copy(0.45f),
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                }
                if (subText.isNotEmpty() && subText != mainText) {
                    Text(
                        subText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isFocused) primary else Color.Gray,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                deviceDownload?.takeIf { !it.done }?.let { local ->
                    LinearProgressIndicator(
                        progress = { local.percent / 100f },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        color = MaterialTheme.colorScheme.onBackground.copy(0.8f),
                        trackColor = MaterialTheme.colorScheme.onBackground.copy(0.15f)
                    )
                }
                // A source on its way into a debrid service shows how far it got.
                if (debridStatus != null &&
                    debridStatus.kind != com.hereliesaz.illumera.data.model.debrid.DebridSourceStatus.Kind.READY
                ) {
                    val percent = debridStatus.percent
                    if (percent != null && debridStatus.kind == com.hereliesaz.illumera.data.model.debrid.DebridSourceStatus.Kind.DOWNLOADING) {
                        LinearProgressIndicator(
                            progress = { percent / 100f },
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            color = MaterialTheme.colorScheme.onBackground.copy(0.8f),
                            trackColor = MaterialTheme.colorScheme.onBackground.copy(0.15f)
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            color = MaterialTheme.colorScheme.onBackground.copy(0.8f),
                            trackColor = MaterialTheme.colorScheme.onBackground.copy(0.15f)
                        )
                    }
                }
            }
        }

        DropdownMenu(
            expanded = menuExpanded,
            properties = PopupProperties(focusable = !dpadKeyHeld),
            onDismissRequest = { if (!dpadKeyHeld) menuExpanded = false }
        ) {
            com.hereliesaz.illumera.ui.audio.FollowNavigationSounds() // Menus are their own window.
            com.hereliesaz.illumera.ui.components.WrappingMenuItems {
                downloadMenu.forEach { (label, action) ->
                    DropdownMenuItem(
                        text = { Text(label) },
                        onClick = {
                            menuExpanded = false
                            action()
                        }
                    )
                }
                if (onToggleExcluded != null) {
                    DropdownMenuItem(
                        text = { Text(if (isExcluded) "Include in source queue" else "Exclude from source queue") },
                        onClick = {
                            menuExpanded = false
                            onToggleExcluded()
                        }
                    )
                }
                if (onToggleSourceListDisabled != null) {
                    DropdownMenuItem(
                        text = { Text(if (sourceListDisabled) "Enable source list for this video" else "Disable source list for this video") },
                        onClick = {
                            menuExpanded = false
                            onToggleSourceListDisabled()
                        }
                    )
                }
            }
        }
    }
}

package com.hereliesaz.illumera.ui.details

import com.hereliesaz.illumera.data.taste.hidesId
import com.hereliesaz.illumera.data.taste.dislikes
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import com.hereliesaz.illumera.ui.components.toActionTarget
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.RectangleShape
import com.hereliesaz.illumera.ui.theme.LocalRoundCorners
import com.hereliesaz.illumera.ui.components.ButtonEmphasis
import com.hereliesaz.illumera.ui.components.buttonColors
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Recommend
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import com.hereliesaz.illumera.data.taste.Taste
import androidx.compose.material.icons.filled.ThumbUpOffAlt
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.ThumbDownOffAlt
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.LibraryAddCheck
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import com.hereliesaz.illumera.ui.components.shimmer
import com.hereliesaz.illumera.ui.util.longPressClick
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.hereliesaz.illumera.ui.util.openExternalLink
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import com.hereliesaz.illumera.domain.AddonSubtitle
import com.hereliesaz.illumera.domain.episodePlaybackId
import com.hereliesaz.illumera.domain.episodeStreamId
import com.hereliesaz.illumera.domain.episodeDisplayTitle
import com.hereliesaz.illumera.domain.hasAired
import com.hereliesaz.illumera.data.model.stremio.MetaVideo
import com.hereliesaz.illumera.data.queue.QueueItem
import com.hereliesaz.illumera.data.model.stremio.Stream
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.hereliesaz.illumera.R
import com.hereliesaz.illumera.ui.home.DpadRepeatGate
import com.hereliesaz.illumera.ui.home.FocusPivotSpec
import com.hereliesaz.illumera.ui.navigation.focus.FocusMemory
import com.hereliesaz.illumera.ui.navigation.focus.RestoreFocusOnResume
import com.hereliesaz.illumera.ui.navigation.focus.focusMemoryRoot
import com.hereliesaz.illumera.ui.navigation.focus.rememberFocusMemory
import com.hereliesaz.illumera.ui.navigation.focus.restorableFocus
import com.hereliesaz.illumera.data.tmdb.TmdbCastInfo
import com.hereliesaz.illumera.data.tmdb.TmdbCompanyInfo
import com.hereliesaz.illumera.data.tmdb.TmdbMetaPreview
import com.hereliesaz.illumera.data.tmdb.TmdbVideoInfo

@Composable
fun DetailsScreen(
    type: String,
    id: String,
    addonBaseUrl: String? = null,
    resumePlaybackHint: String? = null,
    autoSelectSource: Boolean = false,
    rememberSourceSelection: Boolean = true,
    onPlayClick: (String, String, String, String, String, String, Stream, List<AddonSubtitle>, List<Stream>, List<MetaVideo>, Boolean) -> Unit,
    onAddToQueue: (QueueItem) -> Unit = {},
    queueAutoPlayId: String? = null,
    onNavigateToDetails: (type: String, id: String) -> Unit = { _, _ -> },
    onNavigateToCastDetail: (personId: Int, personName: String) -> Unit = { _, _ -> },
    onNavigateToStudioDetail: (entityId: Int, entityKind: String, entityName: String, sourceType: String) -> Unit = { _, _, _, _ -> },
    onPosterResolved: (poster: String) -> Unit = {},
    onTrailerClick: (youtubeKey: String, trailerName: String) -> Unit = { _, _ -> },
    isTrailerLoading: Boolean = false,
    // Scoped to this page's back-stack entry: every Details page has its own.
    viewModel: DetailsViewModel = hiltViewModel(),
    // Love / Like / Don't like buttons and the dislike filter on this page's TMDB rows.
    tasteActions: com.hereliesaz.illumera.ui.components.MediaActionsViewModel = hiltViewModel(),
    // Torrent sources being added to, or already in, a debrid service (by lowercase info hash),
    // and a read of the accounts that keeps them current while the source list is open.
    debridStatuses: Map<String, com.hereliesaz.illumera.data.model.debrid.DebridSourceStatus> = emptyMap(),
    onRefreshDebridStatuses: (suspend () -> Unit)? = null,
    // Looks for a video behind a source that is only a web page (`externalUrl`); null where the
    // app has no resolver (tests), and such sources open in the browser as before.
    onResolveWebLink: (suspend (String) -> com.hereliesaz.illumera.data.web.ResolvedWebVideo?)? = null
) {
    LaunchedEffect(type, id, addonBaseUrl) { viewModel.loadDetails(type, id, addonBaseUrl) }
    val context = LocalContext.current

    val state by viewModel.state.collectAsStateWithLifecycle()
    val movie = state.meta
    val streamId = state.streamId(id) // Resolved IMDb ID for stream/subtitle requests
    // Include addon origin in identity so the same media ID from a different addon
    // cannot reuse another provider's resolved details state.
    val expectedContentKey = "$type:$id:${addonBaseUrl.orEmpty()}"
    val isCurrentMovie = movie != null && !state.isLoading && state.contentKey == expectedContentKey
    val showMovieContent = isCurrentMovie

    LaunchedEffect(showMovieContent) {
        if (showMovieContent) {
            movie.poster?.let { onPosterResolved(it) }
        }
    }
    val sidebarState = if (isCurrentMovie) state.sidebarState else SidebarState.Closed
    // Debrid status is read again every few seconds while the source list is open.
    val sourcesOpen = sidebarState is SidebarState.Sources
    LaunchedEffect(sourcesOpen, onRefreshDebridStatuses) {
        while (sourcesOpen && onRefreshDebridStatuses != null) {
            onRefreshDebridStatuses()
            delay(com.hereliesaz.illumera.data.debrid.DEBRID_PROGRESS_POLL_MS)
        }
    }

    val accentColor = MaterialTheme.colorScheme.primary
    val bg = MaterialTheme.colorScheme.background
    val textColor = MaterialTheme.colorScheme.onBackground
    val lifecycleOwner = LocalLifecycleOwner.current

    var showClearProgressDialog by remember { mutableStateOf(false) }
    // Soundtrack: movies list their songs; series list every episode's, grouped.
    val soundtrackImdbId = streamId.substringBefore(':').takeIf { it.matches(Regex("tt\\d+")) }
    var showSoundtrack by remember { mutableStateOf(false) }
    if (showSoundtrack && soundtrackImdbId != null) {
        com.hereliesaz.illumera.ui.soundtrack.SoundtrackDialog(
            type = if (type == "movie") "movie" else "series",
            imdbId = soundtrackImdbId,
            onDismiss = { showSoundtrack = false }
        )
    }
    var pendingPlaybackId by remember(type, id) { mutableStateOf(id) }
    var pendingPlaybackType by remember(type, id) { mutableStateOf(type) }
    var pendingPlaybackTitle by remember(type, id) { mutableStateOf("") }
    var pendingReplayFromBeginning by remember(type, id) { mutableStateOf(false) }
    val autoPlayStream = state.autoPlayStream
    val addonSubtitles = state.addonSubtitles
    val availableStreams = state.availableStreams
    val sourceListDisabled = state.sourceListDisabled
    val excludedSourceIds = state.excludedSourceIds
    val streamOutcomes by viewModel.streamOutcomes.collectAsStateWithLifecycle()

    LaunchedEffect(autoPlayStream) {
        val stream = autoPlayStream ?: return@LaunchedEffect
        val urlToPlay = com.hereliesaz.illumera.ui.playback.resolvePlayableSourceUrl(stream)
        if (!urlToPlay.isNullOrEmpty()) {
            val playbackId = pendingPlaybackId.ifBlank { movie?.id ?: id }
            val playbackType = pendingPlaybackType.ifBlank { movie?.type ?: type }
            val playbackTitle = pendingPlaybackTitle.ifBlank { movie?.name ?: "" }
            onPlayClick(
                urlToPlay,
                playbackId,
                playbackType,
                playbackTitle,
                movie?.name ?: "",
                movie?.logo ?: "",
                stream,
                addonSubtitles,
                availableStreams,
                movie?.videos ?: emptyList(),
                pendingReplayFromBeginning
            )
        }
        viewModel.consumeAutoPlayStream()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshResumeState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    BackHandler(enabled = sidebarState !is SidebarState.Closed) {
        viewModel.goBackInSidebar()
    }

    val firstButtonFocusRequester = remember { FocusRequester() }
    val episodesButtonFocusRequester = remember { FocusRequester() }
    // This page's place, kept in its back-stack entry: the hero button ("hero:<name>") or row
    // card ("<row>:<index>") that last had focus, i.e. the one that opened the player, a cast
    // or studio page, or another title.
    val focusMemory = rememberFocusMemory()

    // Track the previous sidebar state so we can restore focus to the
    // episodes button when the episodes sidebar closes.
    var previousSidebarState by remember { mutableStateOf<SidebarState>(SidebarState.Closed) }
    LaunchedEffect(sidebarState) {
        if (sidebarState is SidebarState.Closed && previousSidebarState is SidebarState.Episodes) {
            kotlinx.coroutines.delay(50)
            runCatching { episodesButtonFocusRequester.requestFocus() }
        }
        previousSidebarState = sidebarState
    }
    val listState = rememberLazyListState()

    // Hero content (title, art, description, buttons) only needs the addon meta fetch —
    // TMDB enrichment (cast, recommendations, trailer, collection) loads in the background
    // and the rows/buttons that depend on it already render progressively as it arrives,
    // so don't make the user wait on it before showing anything.
    val contentReady = showMovieContent

    // Track whether focus is inside the hero area (any button).
    // While hero has focus, suppress vertical pivot scrolling (viewport stays fixed,
    // just like the hero carousel on the home screen).
    var heroHasFocus by remember { mutableStateOf(false) }

    // Vertical pivot for smooth row-to-row scrolling (matches home screen SimpleLayout)
    val density = LocalDensity.current
    @OptIn(ExperimentalFoundationApi::class)
    val verticalPivot = remember(density) {
        val pivotPx = with(density) { 71.dp.toPx() }
        FocusPivotSpec(
            customOffset = pivotPx,
            skipScrollProvider = { heroHasFocus },
            stiffnessProvider = { Spring.StiffnessLow }
        )
    }

    // When focus returns to the hero from a row, animate back to the top
    LaunchedEffect(heroHasFocus) {
        if (heroHasFocus && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) {
            listState.animateScrollToItem(0)
        }
    }

    // First load: the Play button. Back to this page (from the player, a cast or studio page,
    // another title): the button or card that left it; a card that is gone gives way to its
    // row's nearest card, then to Play.
    RestoreFocusOnResume(
        memory = focusMemory,
        fallback = firstButtonFocusRequester,
        enabled = contentReady
    )

    // Smooth content reveal: animate alpha from 0→1 when content becomes ready
    val contentAlpha by animateFloatAsState(
        targetValue = if (contentReady) 1f else 0f,
        animationSpec = tween(durationMillis = 400),
        label = "content_reveal"
    )

    // Darken + blur the content behind the Episodes/Sources sidebar, or the
    // centered loading spinner for auto-resolve paths, while either is showing —
    // so it's unmistakable which layer is actually interactive right now.
    val sidebarOpen = sidebarState !is SidebarState.Closed
    // A web-page source being searched for its video (see onSourceSelected).
    var resolvingWebLink by remember { mutableStateOf(false) }
    var webLinkGeneration by remember { mutableIntStateOf(0) }
    var webLinkJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val webLinkScope = rememberCoroutineScope()
    LaunchedEffect(sidebarOpen, state.activeStreamRequestId, pendingPlaybackId) {
        if (!sidebarOpen || webLinkJob != null) {
            // Back/close or a different episode/source request abandons the old resolver.
            // A late result must not start playback or clear a newer request's loading state.
            webLinkGeneration++
            webLinkJob?.cancel()
            webLinkJob = null
            resolvingWebLink = false
        }
    }
    val showLoadingOverlay = (state.isLoadingStreams && sidebarState is SidebarState.Closed) || isTrailerLoading ||
        resolvingWebLink
    val backgroundBlur by animateDpAsState(
        targetValue = if (sidebarOpen || showLoadingOverlay) 16.dp else 0.dp,
        animationSpec = tween(durationMillis = 300),
        label = "details_background_blur"
    )

    Box(modifier = Modifier.fillMaxSize().background(bg).focusMemoryRoot(focusMemory)) {
        // Loading sweep — solid bg with subtle light sweep while data loads
        if (!contentReady) {
            if (state.isLoading) {
                com.hereliesaz.illumera.ui.components.DetailsLoadingSweep()
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            } else {
                Text(
                    text = "Unable to load details. Go back and try again.",
                    color = textColor,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }
        if (showMovieContent) {
            val currentMovie = requireNotNull(movie)
            val bgImage = currentMovie.background ?: currentMovie.poster
            Box(modifier = Modifier.alpha(contentAlpha).blur(backgroundBlur)) {
            AsyncImage(
                model = bgImage,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().alpha(0.6f)
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            colorStops = arrayOf(
                                0.0f to bg,
                                0.1f to bg.copy(alpha = 0.95f),
                                0.2f to bg.copy(alpha = 0.85f),
                                0.3f to bg.copy(alpha = 0.72f),
                                0.4f to bg.copy(alpha = 0.58f),
                                0.55f to bg.copy(alpha = 0.38f),
                                0.7f to bg.copy(alpha = 0.20f),
                                0.85f to bg.copy(alpha = 0.08f),
                                1.0f to Color.Transparent
                            ),
                            // Raw pixels, not dp — convert so this covers the same physical
                            // width regardless of screen density.
                            startX = 0f,
                            endX = with(density) { 1500.dp.toPx() }
                        )
                    )
            )
            com.hereliesaz.illumera.ui.components.NoiseOverlay()

            val enrichment = state.tmdbEnrichment
            val hasEnrichment = enrichment != null

            @OptIn(ExperimentalFoundationApi::class)
            CompositionLocalProvider(LocalBringIntoViewSpec provides verticalPivot) {
            // "Don't like" keeps a title out of this page's TMDB rows.
            val dislikeTastes by tasteActions.tastes.collectAsStateWithLifecycle()
            // Titles removed with the card menu's Remove stay out of these rows too.
            val hiddenTitleIds by tasteActions.hiddenIds.collectAsStateWithLifecycle()
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 0.dp, bottom = 0.dp),
                verticalArrangement = Arrangement.spacedBy(15.dp)
            ) {
            // ── Hero item (fixed height, scroll-suppressed) ──
            item(key = "hero") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(500.dp)
                    .padding(start = 48.dp, end = 48.dp, top = 60.dp, bottom = 24.dp)
                    .onFocusChanged { heroHasFocus = it.hasFocus },
                verticalArrangement = Arrangement.Bottom
            ) {
                val titleStyle = MaterialTheme.typography.displaySmall.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 32.sp,
                    lineHeight = 34.sp
                )

                if (!currentMovie.logo.isNullOrEmpty()) {
                    SubcomposeAsyncImage(
                        model = currentMovie.logo,
                        contentDescription = currentMovie.name,
                        contentScale = ContentScale.Fit,
                        alignment = Alignment.BottomStart,
                        modifier = Modifier
                            .widthIn(max = 450.dp)
                            .heightIn(max = 90.dp),
                        loading = {
                            Text(
                                text = currentMovie.name,
                                style = titleStyle,
                                color = textColor,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                softWrap = true
                            )
                        },
                        error = {
                            Text(
                                text = currentMovie.name,
                                style = titleStyle,
                                color = textColor,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                softWrap = true
                            )
                        }
                    )
                } else {
                    Text(
                        text = currentMovie.name,
                        style = titleStyle,
                        color = textColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        softWrap = true
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                val typeLabel = currentMovie.type.replaceFirstChar { it.uppercase() }
                val genreLabel = currentMovie.genres
                    ?.firstOrNull()
                    ?.replaceFirstChar { it.uppercase() }
                    ?: "Unknown"
                val yearLabel = extractPrimaryYear(currentMovie.releaseInfo)

                val ageRating = enrichment?.ageRating
                val runtimeMin = enrichment?.runtimeMinutes
                    ?: currentMovie.runtime?.filter { it.isDigit() }?.toIntOrNull()

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = typeLabel,
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        color = textColor.copy(alpha = 0.95f)
                    )
                    MetaDot(textColor)
                    Text(
                        text = genreLabel,
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        color = textColor.copy(alpha = 0.95f)
                    )
                    MetaDot(textColor)
                    Text(
                        text = yearLabel,
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        color = textColor.copy(alpha = 0.95f)
                    )

                    ageRating?.let {
                        MetaDot(textColor)
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = textColor.copy(alpha = 0.7f),
                            modifier = Modifier
                                .border(1.dp, textColor.copy(alpha = 0.3f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }

                    runtimeMin?.let {
                        MetaDot(textColor)
                        val hours = it / 60
                        val mins = it % 60
                        val display = if (hours > 0) "${hours}h ${mins}m" else "${mins}m"
                        Text(
                            text = display,
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                            color = textColor.copy(alpha = 0.95f)
                        )
                    }

                    currentMovie.imdbRating?.takeIf { it.isNotBlank() }?.let { rating ->
                        Spacer(modifier = Modifier.width(4.dp))
                        ImdbBadge()
                        Text(
                            text = rating,
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                            color = textColor.copy(alpha = 0.95f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    text = currentMovie.description ?: "",
                    style = MaterialTheme.typography.bodyLarge,
                    color = textColor,
                    maxLines = 5
                )
                Spacer(modifier = Modifier.height(32.dp))

                val firstEpisode = remember(currentMovie.id, currentMovie.videos) {
                    findFirstEpisode(currentMovie.videos)
                }
                val hintedResumePlaybackId = remember(type, id, resumePlaybackHint) {
                    when (type) {
                        "series" -> resumePlaybackHint?.takeIf { playbackIdBelongsToSeries(id, it) }
                        else -> resumePlaybackHint?.takeIf { it == id }
                    }
                }
                val resumePlaybackId = hintedResumePlaybackId ?: state.resumePlaybackId
                val resumeEpisode = remember(currentMovie.id, currentMovie.videos, resumePlaybackId) {
                    if (type == "series") {
                        resolveEpisodeForPlaybackId(currentMovie.id, currentMovie.videos, resumePlaybackId)
                    } else {
                        null
                    }
                }
                val parsedResumeSeasonEpisode = remember(resumePlaybackId) {
                    parseSeasonEpisodeFromPlaybackId(resumePlaybackId)
                }
                val firstEpisodeSeason = firstEpisode?.season?.takeIf { it > 0 } ?: 1
                val firstEpisodeNumber = firstEpisode?.episode?.takeIf { it > 0 } ?: 1

                val consumedQueueAutoPlayId by viewModel.consumedQueueAutoPlayId.collectAsStateWithLifecycle()
                val pendingQueueAutoPlayId = queueAutoPlayId?.takeIf { it != consumedQueueAutoPlayId }
                LaunchedEffect(pendingQueueAutoPlayId, currentMovie.id) {
                    val requested = pendingQueueAutoPlayId ?: return@LaunchedEffect
                    if (type == "series") {
                        val requestedEpisode = currentMovie.videos.orEmpty().firstOrNull { ep ->
                            requested == ep.id || requested.endsWith(":${ep.season}:${ep.episode}")
                        } ?: resumeEpisode ?: firstEpisode
                        if (requestedEpisode != null) {
                            val trackId = episodePlaybackId(streamId, requestedEpisode)
                            val epStreamId = episodeStreamId(streamId, requestedEpisode)
                            val epTitle = episodeDisplayTitle(requestedEpisode)
                            pendingPlaybackId = trackId
                            pendingPlaybackType = type
                            pendingPlaybackTitle = epTitle
                            viewModel.loadStreams(type, epStreamId, epTitle, sourceSelectionId = trackId, autoSelectSource = true, rememberSourceSelection = rememberSourceSelection)
                        }
                    } else {
                        pendingPlaybackId = streamId
                        pendingPlaybackType = type
                        pendingPlaybackTitle = currentMovie.name
                        viewModel.loadStreams(type, streamId, currentMovie.name, autoSelectSource = true, rememberSourceSelection = rememberSourceSelection)
                    }
                    viewModel.consumeQueueAutoPlay(requested)
                }

                // No onNavigateDown — Compose's default DOWN navigation
                // handles hero→row transitions reliably after disposal/recomposition.

                val isInWatchlist by viewModel.isInWatchlist.collectAsStateWithLifecycle()

                if (type == "series") {
                    val playLabel = if (!state.isResumeStateReady) {
                        "Loading…"
                    } else if (resumePlaybackId != null) {
                        val resumeSeason = resumeEpisode?.season?.takeIf { it > 0 } ?: parsedResumeSeasonEpisode?.first
                        val resumeNumber = resumeEpisode?.episode?.takeIf { it > 0 } ?: parsedResumeSeasonEpisode?.second
                        if (resumeSeason != null && resumeNumber != null) {
                            "Resume S${resumeSeason} E${resumeNumber}"
                        } else {
                            "Resume"
                        }
                    } else {
                        "Play S${firstEpisodeSeason} E${firstEpisodeNumber}"
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        // On a narrow phone screen this row of buttons can need more
                        // width than is available (especially with Trailer + Clear
                        // Progress both present); scrolling keeps every button reachable
                        // instead of letting the trailing ones render off-screen.
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .onPreviewKeyEvent { event ->
                                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                                    // Redirect focus to the Play button before the system
                                    // resolves the Down target, so the below-hero content
                                    // always receives focus from the same horizontal position.
                                    firstButtonFocusRequester.requestFocus()
                                }
                                false
                            }
                    ) {
                        ExpandableIconButton(
                            label = playLabel,
                            icon = Icons.Default.PlayArrow,
                            modifier = Modifier
                                .focusRequester(firstButtonFocusRequester)
                                .restorableFocus("hero:play", focusMemory),
                            onClick = {
                                if (!state.isResumeStateReady) return@ExpandableIconButton
                                val ep = resumeEpisode ?: firstEpisode ?: return@ExpandableIconButton
                                val trackId = resumePlaybackId ?: episodePlaybackId(streamId, ep)
                                val epStreamId = episodeStreamId(streamId, ep)
                                val epTitle = when {
                                    resumePlaybackId != null && resumeEpisode != null -> episodeDisplayTitle(resumeEpisode)
                                    resumePlaybackId != null && parsedResumeSeasonEpisode != null ->
                                        "S${parsedResumeSeasonEpisode.first}:E${parsedResumeSeasonEpisode.second} - ${currentMovie.name}"
                                    resumePlaybackId != null -> currentMovie.name
                                    else -> episodeDisplayTitle(ep)
                                }
                                pendingPlaybackId = trackId
                                pendingReplayFromBeginning = false
                                pendingPlaybackType = type
                                pendingPlaybackTitle = epTitle
                                viewModel.loadStreams(type, epStreamId, epTitle, sourceSelectionId = trackId, autoSelectSource = autoSelectSource, rememberSourceSelection = rememberSourceSelection)
                            }
                        )

                        ExpandableIconButton(
                            label = "Episodes",
                            icon = Icons.Default.VideoLibrary,
                            modifier = Modifier
                                .focusRequester(episodesButtonFocusRequester)
                                .restorableFocus("hero:episodes", focusMemory),
                            onClick = {
                                viewModel.openEpisodes(
                                    resumeEpisode?.takeIf { resumePlaybackId != null }?.let { episodePlaybackId(streamId, it) }
                                )
                            }
                        )

                        ExpandableIconButton(
                            label = "Add next episode to queue",
                            icon = Icons.Default.Add,
                            modifier = Modifier.restorableFocus("hero:queue_next", focusMemory),
                            onClick = {
                                val ep = resumeEpisode ?: firstEpisode ?: return@ExpandableIconButton
                                onAddToQueue(
                                    QueueItem(
                                        id = episodePlaybackId(streamId, ep),
                                        type = "episode",
                                        title = episodeDisplayTitle(ep),
                                        poster = currentMovie.poster,
                                        seriesId = streamId,
                                        season = ep.season,
                                        episode = ep.episode
                                    )
                                )
                            }
                        )

                        ExpandableIconButton(
                            label = "Queue whole show",
                            icon = Icons.Default.VideoLibrary,
                            modifier = Modifier.restorableFocus("hero:queue_show", focusMemory),
                            onClick = {
                                onAddToQueue(
                                    QueueItem(
                                        id = streamId,
                                        type = "series",
                                        title = currentMovie.name,
                                        poster = currentMovie.poster,
                                        seriesId = streamId,
                                        wholeShow = true
                                    )
                                )
                            }
                        )

                        ExpandableIconButton(
                            label = "Sources",
                            icon = Icons.Default.SwapHoriz,
                            modifier = Modifier.restorableFocus("hero:sources", focusMemory),
                            onClick = {
                                val ep = resumeEpisode ?: firstEpisode ?: return@ExpandableIconButton
                                val trackId = resumePlaybackId ?: episodePlaybackId(streamId, ep)
                                val epStreamId = episodeStreamId(streamId, ep)
                                val epTitle = when {
                                    resumePlaybackId != null && resumeEpisode != null -> episodeDisplayTitle(resumeEpisode)
                                    resumePlaybackId != null && parsedResumeSeasonEpisode != null ->
                                        "S${parsedResumeSeasonEpisode.first}:E${parsedResumeSeasonEpisode.second} - ${currentMovie.name}"
                                    resumePlaybackId != null -> currentMovie.name
                                    else -> episodeDisplayTitle(ep)
                                }
                                pendingPlaybackId = trackId
                                pendingReplayFromBeginning = false
                                pendingPlaybackType = type
                                pendingPlaybackTitle = epTitle
                                viewModel.loadStreams(type, epStreamId, epTitle, sourceSelectionId = trackId, forceSourcePicker = true)
                            }
                        )

                        val seriesTrailer = state.tmdbTrailer
                        if (seriesTrailer != null) {
                            ExpandableIconButton(
                                label = "Trailer",
                                icon = Icons.Default.Videocam,
                                modifier = Modifier.restorableFocus("hero:trailer", focusMemory),
                                onClick = { onTrailerClick(seriesTrailer.key, seriesTrailer.name) }
                            )
                        }

                        val openMoreLikeThis = com.hereliesaz.illumera.ui.components.LocalOpenMoreLikeThis.current
                        val likeId = state.resolvedId ?: state.meta?.id
                        if (openMoreLikeThis != null && likeId != null) {
                            ExpandableIconButton(
                                label = "More like this",
                                icon = Icons.Default.Recommend,
                                modifier = Modifier.restorableFocus("hero:morelikethis", focusMemory),
                                onClick = { openMoreLikeThis(type, likeId, state.meta?.name.orEmpty()) }
                            )
                        }

                        if (soundtrackImdbId != null) {
                            ExpandableIconButton(
                                label = "Soundtrack",
                                icon = Icons.Default.MusicNote,
                                modifier = Modifier.restorableFocus("hero:soundtrack", focusMemory),
                                onClick = { showSoundtrack = true }
                            )
                        }

                        ExpandableIconButton(
                            label = if (isInWatchlist) "Watchlisted" else "Add to watchlist",
                            icon = if (isInWatchlist) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                            modifier = Modifier.restorableFocus("hero:watchlist", focusMemory),
                            isActive = isInWatchlist,
                            onClick = { viewModel.toggleWatchlist() }
                        )

                        DetailsTasteButtons(
                            target = com.hereliesaz.illumera.ui.components.MediaActionTarget(
                                id = state.resolvedId ?: state.meta?.id ?: streamId,
                                type = type,
                                title = state.meta?.name.orEmpty(),
                                poster = state.meta?.poster
                            ),
                            focusMemory = focusMemory,
                            actions = tasteActions
                        )
                        DetailsTraktButtons(
                            target = com.hereliesaz.illumera.ui.components.MediaActionTarget(
                                id = state.resolvedId ?: state.meta?.id ?: streamId,
                                type = type,
                                title = state.meta?.name.orEmpty(),
                                poster = state.meta?.poster
                            ),
                            focusMemory = focusMemory,
                            actions = tasteActions
                        )

                        if (resumePlaybackId != null) {
                            ExpandableIconButton(
                                label = "Clear Progress",
                                icon = Icons.Default.Close,
                                modifier = Modifier.restorableFocus("hero:clear_progress", focusMemory),
                                onClick = { showClearProgressDialog = true }
                            )
                        }
                    }
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        // See the series-case Row above: keeps every button reachable
                        // on a narrow phone screen instead of clipping the trailing ones.
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .onPreviewKeyEvent { event ->
                                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                                    firstButtonFocusRequester.requestFocus()
                                }
                                false
                            }
                    ) {
                        ExpandableIconButton(
                            label = if (!state.isResumeStateReady) "Loading…" else if (resumePlaybackId != null) "Resume" else "Play Movie",
                            icon = Icons.Default.PlayArrow,
                            modifier = Modifier
                                .focusRequester(firstButtonFocusRequester)
                                .restorableFocus("hero:play", focusMemory),
                            onClick = {
                                if (!state.isResumeStateReady) return@ExpandableIconButton
                            pendingPlaybackId = streamId
                                pendingPlaybackType = type
                                pendingPlaybackTitle = currentMovie.name
                                viewModel.loadStreams(type, streamId, currentMovie.name, autoSelectSource = autoSelectSource, rememberSourceSelection = rememberSourceSelection)
                            }
                        )

                        ExpandableIconButton(
                            label = "Sources",
                            icon = Icons.Default.SwapHoriz,
                            modifier = Modifier.restorableFocus("hero:sources", focusMemory),
                            onClick = {
                                pendingPlaybackId = streamId
                                pendingPlaybackType = type
                                pendingPlaybackTitle = currentMovie.name
                                viewModel.loadStreams(type, streamId, currentMovie.name, forceSourcePicker = true)
                            }
                        )

                        val movieTrailer = state.tmdbTrailer
                        if (movieTrailer != null) {
                            ExpandableIconButton(
                                label = "Trailer",
                                icon = Icons.Default.Videocam,
                                modifier = Modifier.restorableFocus("hero:trailer", focusMemory),
                                onClick = { onTrailerClick(movieTrailer.key, movieTrailer.name) }
                            )
                        }

                        val openMoreLikeThis = com.hereliesaz.illumera.ui.components.LocalOpenMoreLikeThis.current
                        val likeId = state.resolvedId ?: state.meta?.id
                        if (openMoreLikeThis != null && likeId != null) {
                            ExpandableIconButton(
                                label = "More like this",
                                icon = Icons.Default.Recommend,
                                modifier = Modifier.restorableFocus("hero:morelikethis", focusMemory),
                                onClick = { openMoreLikeThis(type, likeId, state.meta?.name.orEmpty()) }
                            )
                        }

                        if (soundtrackImdbId != null) {
                            ExpandableIconButton(
                                label = "Soundtrack",
                                icon = Icons.Default.MusicNote,
                                modifier = Modifier.restorableFocus("hero:soundtrack", focusMemory),
                                onClick = { showSoundtrack = true }
                            )
                        }

                        ExpandableIconButton(
                            label = "Add to queue",
                            icon = Icons.Default.Add,
                            modifier = Modifier.restorableFocus("hero:queue", focusMemory),
                            onClick = {
                                onAddToQueue(
                                    QueueItem(
                                        id = streamId,
                                        type = "movie",
                                        title = currentMovie.name,
                                        poster = currentMovie.poster
                                    )
                                )
                            }
                        )

                        ExpandableIconButton(
                            label = if (state.isMovieWatched) "Watched" else "Mark as watched",
                            icon = if (state.isMovieWatched) Icons.Default.Check else Icons.Default.Add,
                            modifier = Modifier.restorableFocus("hero:watched", focusMemory),
                            isActive = state.isMovieWatched,
                            onClick = { viewModel.toggleMovieWatched() }
                        )

                        ExpandableIconButton(
                            label = if (isInWatchlist) "Watchlisted" else "Add to watchlist",
                            icon = if (isInWatchlist) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                            modifier = Modifier.restorableFocus("hero:watchlist", focusMemory),
                            isActive = isInWatchlist,
                            onClick = { viewModel.toggleWatchlist() }
                        )

                        DetailsTasteButtons(
                            target = com.hereliesaz.illumera.ui.components.MediaActionTarget(
                                id = state.resolvedId ?: state.meta?.id ?: streamId,
                                type = type,
                                title = state.meta?.name.orEmpty(),
                                poster = state.meta?.poster
                            ),
                            focusMemory = focusMemory,
                            actions = tasteActions
                        )
                        DetailsTraktButtons(
                            target = com.hereliesaz.illumera.ui.components.MediaActionTarget(
                                id = state.resolvedId ?: state.meta?.id ?: streamId,
                                type = type,
                                title = state.meta?.name.orEmpty(),
                                poster = state.meta?.poster
                            ),
                            focusMemory = focusMemory,
                            actions = tasteActions
                        )

                        if (resumePlaybackId != null) {
                            ExpandableIconButton(
                                label = "Clear Progress",
                                icon = Icons.Default.Close,
                                modifier = Modifier.restorableFocus("hero:clear_progress", focusMemory),
                                onClick = { showClearProgressDialog = true }
                            )
                        }

                        // Works around a Compose focus-tree bug where requestFocus()
                        // silently fails when a container has a single focusable child.
                        if (resumePlaybackId == null && !isInWatchlist) {
                            Spacer(modifier = Modifier
                                .size(0.dp)
                                .onFocusChanged {
                                    if (it.isFocused) firstButtonFocusRequester.requestFocus()
                                }
                                .focusable()
                            )
                        }
                    }
                }
            }
            } // hero item

            // ── TMDB Enrichment Sections ──
            if (hasEnrichment) {
                val castMembers = enrichment.castMembers.orEmpty()
                val directorMembers = enrichment.directorMembers.orEmpty()
                val writerMembers = enrichment.writerMembers.orEmpty()
                val companies = enrichment.productionCompanies.orEmpty()
                val networks = enrichment.networks.orEmpty()
                val tmdbRecommendations = state.tmdbRecommendations
                    .filterNot {
                        "tmdb:${it.tmdbId}".let { id -> dislikeTastes.dislikes(id) || hiddenTitleIds.hidesId(id) }
                    }
                val tmdbCollection = state.tmdbCollection
                    .filterNot { hiddenTitleIds.hidesId("tmdb:${it.tmdbId}") }

                val leadingCrew = directorMembers + writerMembers
                // Modifier applied to the first TMDB section so Up always returns to the Play button
                var firstSectionClaimed = false
                fun firstSectionModifier(): Modifier {
                    if (firstSectionClaimed) return Modifier
                    firstSectionClaimed = true
                    return Modifier.onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) {
                            firstButtonFocusRequester.requestFocus()
                            true
                        } else false
                    }
                }

                if (castMembers.isNotEmpty() || leadingCrew.isNotEmpty()) {
                    item(key = "tmdb_cast") {
                        val title = if (leadingCrew.isNotEmpty() && castMembers.isNotEmpty()) "Director & Cast"
                            else if (leadingCrew.isNotEmpty()) "Director"
                            else "Cast"
                        Column(modifier = firstSectionModifier().padding(top = 28.dp)) {
                            SectionHeader(title, textColor, Modifier.padding(start = 48.dp))
                            Spacer(modifier = Modifier.height(10.dp))
                            CastRow(
                                leadingCrew, castMembers, accentColor, textColor,
                                onPersonClick = { personId, personName, _ ->
                                    onNavigateToCastDetail(personId, personName)
                                },
                                focusMemory = focusMemory,
                                rowKey = "tmdb_cast"
                            )
                        }
                    }
                }



                val networkCompanies = networks.map { TmdbCompanyInfo(name = it.name, logo = it.logo, tmdbId = it.tmdbId) }
                val isTvShow = type == "series"

                // TV shows: Networks first, then Production. Movies: Production first, then Networks.
                val firstStudios = if (isTvShow) networkCompanies else companies
                val firstLabel = if (isTvShow) "Network" else "Production"
                val secondStudios = if (isTvShow) companies else networkCompanies
                val secondLabel = if (isTvShow) "Production" else "Network"

                val firstStudioKind = if (isTvShow) "network" else "company"
                val secondStudioKind = if (isTvShow) "company" else "network"

                if (firstStudios.isNotEmpty()) {
                    item(key = "tmdb_studios_first") {
                        Column(modifier = firstSectionModifier().padding(top = 28.dp)) {
                            SectionHeader(firstLabel, textColor, Modifier.padding(start = 48.dp))
                            Spacer(modifier = Modifier.height(10.dp))
                            StudioRow(
                                firstStudios, textColor, accentColor,
                                onStudioClick = { studioId, studioName ->
                                    onNavigateToStudioDetail(studioId, firstStudioKind, studioName, type)
                                },
                                focusMemory = focusMemory,
                                rowKey = "tmdb_studios_first"
                            )
                        }
                    }
                }

                if (secondStudios.isNotEmpty()) {
                    item(key = "tmdb_studios_second") {
                        Column(modifier = Modifier.padding(top = 28.dp)) {
                            SectionHeader(secondLabel, textColor, Modifier.padding(start = 48.dp))
                            Spacer(modifier = Modifier.height(10.dp))
                            StudioRow(
                                secondStudios, textColor, accentColor,
                                onStudioClick = { studioId, studioName ->
                                    onNavigateToStudioDetail(studioId, secondStudioKind, studioName, type)
                                },
                                focusMemory = focusMemory,
                                rowKey = "tmdb_studios_second"
                            )
                        }
                    }
                }

                if (tmdbRecommendations.isNotEmpty()) {
                    item(key = "tmdb_recs") {
                        Column(modifier = Modifier.padding(top = 28.dp)) {
                            SectionHeader("More Like This", textColor, Modifier.padding(start = 48.dp))
                            Spacer(modifier = Modifier.height(10.dp))
                            RecommendationRow(
                                        tmdbRecommendations, accentColor,
                                        rowKey = "tmdb_recs",
                                        onItemClick = { navType, navId, _, _ ->
                                            onNavigateToDetails(navType, navId)
                                        },
                                        focusMemory = focusMemory
                                    )
                        }
                    }
                }

                val collectionName = state.tmdbCollectionName
                if (tmdbCollection.isNotEmpty() && collectionName != null) {
                    item(key = "tmdb_collection") {
                        Column(modifier = Modifier.padding(top = 28.dp)) {
                            SectionHeader(collectionName, textColor, Modifier.padding(start = 48.dp))
                            Spacer(modifier = Modifier.height(10.dp))
                            RecommendationRow(
                                            tmdbCollection, accentColor,
                                            rowKey = "tmdb_collection",
                                            onItemClick = { navType, navId, _, _ ->
                                                onNavigateToDetails(navType, navId)
                                            },
                                            focusMemory = focusMemory
                                        )
                        }
                    }
                }

                item(key = "tmdb_spacer") { Spacer(modifier = Modifier.height(48.dp)) }
            }
            } // LazyColumn
            } // CompositionLocalProvider verticalPivot
            } // contentAlpha Box
        }

        GlassSidebar(
            state = sidebarState,
            debridStatuses = debridStatuses,
            episodeProgressMap = state.episodeProgressMap,
            episodeEnrichmentMap = state.episodeEnrichmentMap,
            mediaActionTarget = movie?.let { com.hereliesaz.illumera.ui.components.MediaActionTarget.fromMeta(it) },
            sourceListDisabled = sourceListDisabled,
            excludedSourceIds = excludedSourceIds,
            streamOutcomes = streamOutcomes,
            onToggleWatched = { episode -> viewModel.toggleEpisodeWatched(episode) },
            onQueueEpisode = { episode ->
                onAddToQueue(
                    QueueItem(
                        id = episodePlaybackId(streamId, episode),
                        type = "episode",
                        title = episodeDisplayTitle(episode),
                        poster = movie?.poster,
                        seriesId = streamId,
                        season = episode.season,
                        episode = episode.episode
                    )
                )
            },
            onDismiss = { viewModel.closeSidebar() },
            onBack = { viewModel.goBackInSidebar() },
            onToggleSourceListDisabled = { viewModel.toggleSourceListDisabled() },
            onToggleSourceExcluded = { stream -> viewModel.toggleSourceExcluded(stream) },
            onEpisodeSelected = { episode ->
                viewModel.rememberEpisodeBrowsePosition(streamId, episode)
                val trackId = episodePlaybackId(streamId, episode)
                val epStreamId = episodeStreamId(streamId, episode)
                val epTitle = episodeDisplayTitle(episode)
                pendingPlaybackId = trackId
                pendingReplayFromBeginning = true
                pendingPlaybackType = type
                pendingPlaybackTitle = epTitle
                viewModel.loadStreams(type, epStreamId, epTitle, sourceSelectionId = trackId, autoSelectSource = autoSelectSource, rememberSourceSelection = rememberSourceSelection)
            },
            onSourceSelected = { stream ->
                val externalUrl = stream.externalUrl
                if (!com.hereliesaz.illumera.ui.playback.resolvePlayableSourceUrl(stream).isNullOrEmpty()) {
                    viewModel.selectStreamForPlayback(stream)
                } else if (!externalUrl.isNullOrBlank()) {
                    val resolveWebLink = onResolveWebLink
                    if (resolveWebLink == null || resolvingWebLink || com.hereliesaz.illumera.data.web.isYouTubeAddress(externalUrl)) {
                        context.openExternalLink(externalUrl)
                    } else {
                        // A web page may hold a video (many sources are just that): play it in the
                        // app, as Stremio's web player does. A page with none (e.g. a song list)
                        // opens in the browser.
                        webLinkJob?.cancel()
                        val requestGeneration = ++webLinkGeneration
                        val requestedPlaybackId = pendingPlaybackId
                        val requestedStreamRequestId = state.activeStreamRequestId
                        resolvingWebLink = true
                        webLinkJob = webLinkScope.launch {
                            try {
                                val video = try {
                                    resolveWebLink(externalUrl)
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    null
                                }
                                // The episode/source may have changed while the page was resolving.
                                // Only the request that still owns the sidebar may publish a result.
                                val requestStillActive =
                                    requestGeneration == webLinkGeneration &&
                                    pendingPlaybackId == requestedPlaybackId &&
                                    viewModel.state.value.activeStreamRequestId == requestedStreamRequestId &&
                                    viewModel.state.value.sidebarState !is SidebarState.Closed
                                if (!requestStillActive) return@launch
                                if (video != null) {
                                    val hints = stream.behaviorHints ?: com.hereliesaz.illumera.data.model.stremio.StreamBehaviorHints()
                                    val proxy = hints.proxyHeaders ?: com.hereliesaz.illumera.data.model.stremio.StreamProxyHeaders()
                                    viewModel.selectStreamForPlayback(
                                        stream.copy(
                                            url = video.url,
                                            externalUrl = null,
                                            behaviorHints = hints.copy(
                                                proxyHeaders = proxy.copy(request = proxy.request.orEmpty() + video.headers)
                                            )
                                        )
                                    )
                                } else {
                                    context.openExternalLink(externalUrl)
                                }
                            } finally {
                                if (requestGeneration == webLinkGeneration) resolvingWebLink = false
                            }
                        }
                    }
                }
            }
        )

        // Centered loading spinner for auto-resolve paths (remembered source, auto-select)
        if (showLoadingOverlay) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.4f)),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = accentColor)
            }
        }

        // Clear progress confirmation dialog
        if (showClearProgressDialog) {
            com.hereliesaz.illumera.ui.audio.Dialog(
                onDismissRequest = { showClearProgressDialog = false },
                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 400.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(bg)
                            .border(1.dp, Color.White.copy(0.1f), RoundedCornerShape(16.dp))
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            "Clear Progress",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = textColor
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "This will remove all watch progress for this title, including on Trakt. This action cannot be undone.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = textColor.copy(0.7f),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                        Spacer(Modifier.height(20.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)
                        ) {
                            val cancelFocusRequester = remember { FocusRequester() }

                            DialogButton(
                                text = "Cancel",
                                modifier = Modifier.width(120.dp).focusRequester(cancelFocusRequester),
                                onClick = { showClearProgressDialog = false }
                            )
                            DialogButton(
                                text = "Clear",
                                isDestructive = true,
                                modifier = Modifier.width(120.dp),
                                onClick = {
                                    showClearProgressDialog = false
                                    viewModel.confirmClearProgress()
                                }
                            )

                            LaunchedEffect(Unit) {
                                kotlinx.coroutines.delay(200)
                                runCatching { cancelFocusRequester.requestFocus() }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * TV-style icon button that expands to reveal a text label on focus.
 * Mirrors the TopNavItem bubble-expand pattern.
 */
@Composable
private fun ExpandableIconButton(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isActive: Boolean = false
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    val showText = isFocused

    // Estimate expanded width: icon(18) + padding(12+12) + gap(8) + text
    // ~8dp per uppercase character, minimum 110dp to fit short labels like RESUME/WATCHED
    val expandedWidth = com.hereliesaz.illumera.ui.components.bubbleWidthDp(42, label).dp

    // Bubble width: icon-only → icon + label
    val bubbleWidth by animateDpAsState(
        targetValue = if (showText) expandedWidth else 42.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "bubbleWidth"
    )

    // Text fade + slide
    val textAlpha by animateFloatAsState(
        targetValue = if (showText) 1f else 0f,
        animationSpec = tween(200),
        label = "textAlpha"
    )
    val textOffset by animateDpAsState(
        targetValue = if (showText) 0.dp else (-8).dp,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "textOffset"
    )

    val colors = buttonColors(
        focused = isFocused,
        emphasis = if (isActive) ButtonEmphasis.Selected else ButtonEmphasis.Normal
    )

    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.05f else 1f,
        label = "btnScale"
    )

    Row(
        modifier = modifier
            .width(bubbleWidth)
            .height(42.dp)
            .scale(scale)
            .clip(RoundedCornerShape(21.dp))
            .background(colors.container)
            .border(colors.borderWidth, colors.border, RoundedCornerShape(21.dp))
            .clickable(interactionSource = interactionSource, indication = null) { onClick() }
            .focusable(interactionSource = interactionSource)
            .padding(start = 12.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = colors.content,
            modifier = Modifier.size(18.dp)
        )

        if (showText) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label.uppercase(),
                color = colors.content,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.graphicsLayer {
                    alpha = textAlpha
                    translationX = textOffset.toPx()
                }
            )
        }
    }
}

@Composable
private fun DialogButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isDestructive: Boolean = false
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.05f else 1f, label = "dlgBtnScale")
    val colors = buttonColors(
        focused = isFocused,
        emphasis = if (isDestructive) ButtonEmphasis.Destructive else ButtonEmphasis.Normal
    )

    Box(
        modifier = modifier
            .height(50.dp)
            .scale(scale)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.container)
            .border(colors.borderWidth, colors.border, RoundedCornerShape(8.dp))
            .clickable(interactionSource = interactionSource, indication = null) { onClick() }
            .focusable(interactionSource = interactionSource),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text.uppercase(),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            color = colors.content
        )
    }
}

@Composable
private fun MetaDot(textColor: Color) {
    Text(
        text = ".",
        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
        color = textColor.copy(alpha = 0.55f)
    )
}

@Composable
private fun ImdbBadge() {
    Image(
        painter = painterResource(id = R.drawable.imdb_logo),
        contentDescription = "IMDb",
        modifier = Modifier.height(20.dp)
    )
}

// ── TMDB Section Components ──

/** A row card's FocusMemory tag, "<row>:<index>", so Back returns to it (or its row neighbour). */
private fun rowItemFocus(memory: FocusMemory?, rowKey: String, index: Int): Modifier =
    if (memory == null) Modifier else Modifier.restorableFocus("$rowKey:$index", memory)

@Composable
private fun SectionHeader(title: String, textColor: Color, modifier: Modifier = Modifier) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        color = textColor.copy(alpha = 0.9f),
        modifier = modifier
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CastRow(
    leadingCrew: List<TmdbCastInfo>,
    cast: List<TmdbCastInfo>,
    accentColor: Color,
    textColor: Color,
    onPersonClick: (personId: Int, personName: String, rowIndex: Int) -> Unit = { _, _, _ -> },
    focusMemory: FocusMemory? = null,
    rowKey: String = "tmdb_cast"
) {
    // Nothing to show: render nothing, so the empty row neither shows nor traps focus.
    if (leadingCrew.isEmpty() && cast.isEmpty()) return
    val rowState = rememberLazyListState()
    val repeatGate = remember { DpadRepeatGate(horizontalRepeatIntervalMs = 150L) }
    val density = LocalDensity.current
    val startPad = 48.dp
    val paddingPx = remember(density) { with(density) { startPad.toPx() } }
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val endPadding = (screenWidth - startPad - 96.dp).coerceAtLeast(120.dp)

    val pivotSpec = remember(paddingPx) {
        FocusPivotSpec(
            customOffset = paddingPx,
            stiffnessProvider = { Spring.StiffnessLow }
        )
    }

    CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec) {
        LazyRow(
            state = rowState,
            horizontalArrangement = Arrangement.spacedBy(0.dp),
            contentPadding = PaddingValues(start = startPad, end = endPadding)
        ) {
            val hasDivider = leadingCrew.isNotEmpty() && cast.isNotEmpty()
            val castOffset = leadingCrew.size + if (hasDivider) 1 else 0

            // Leading crew (directors, writers)
            itemsIndexed(leadingCrew, key = { i, it -> "crew_${it.tmdbId ?: i}" }) { index, member ->
                Box(modifier = Modifier.onPreviewKeyEvent {
                    if (repeatGate.shouldConsume(it)) return@onPreviewKeyEvent true
                    if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionLeft && index == 0) true else false
                }) {
                    CastCard(
                        member, accentColor, textColor,
                        modifier = rowItemFocus(focusMemory, rowKey, index)
                    ) {
                        member.tmdbId?.let { id -> onPersonClick(id, member.name, index) }
                    }
                }
            }

            // Vertical divider between crew and cast
            if (hasDivider) {
                item(key = "cast_divider") {
                    Box(
                        modifier = Modifier.height(110.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(72.dp)
                                .background(Color.White.copy(alpha = 0.3f))
                        )
                    }
                }
            }

            // Regular cast
            itemsIndexed(cast.take(20), key = { i, it -> "cast_${it.tmdbId ?: i}" }) { index, member ->
                val isFirstOverall = leadingCrew.isEmpty() && index == 0
                val flatIndex = castOffset + index
                Box(modifier = Modifier.onPreviewKeyEvent {
                    if (repeatGate.shouldConsume(it)) return@onPreviewKeyEvent true
                    if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionLeft && isFirstOverall) true else false
                }) {
                    CastCard(
                        member, accentColor, textColor,
                        modifier = rowItemFocus(focusMemory, rowKey, flatIndex)
                    ) {
                        member.tmdbId?.let { id -> onPersonClick(id, member.name, flatIndex) }
                    }
                }
            }
        }
    }
}


@Composable
private fun CastCard(member: TmdbCastInfo, accentColor: Color, textColor: Color, modifier: Modifier = Modifier, onClick: () -> Unit = {}) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.08f else 1f, label = "castScale")

    // Wider focusable area (96dp) with 80dp visual content centered within.
    // The extra width replaces LazyRow spacing and shifts focus centers so
    // Compose's geometric search picks the correct item when navigating
    // between rows with different card widths (cast 80dp vs trailer 190dp).
    Box(
        modifier = modifier
            .width(96.dp)
            .height(110.dp)
            .scale(scale)
            .clickable(interactionSource = interactionSource, indication = null) { onClick() }
            .focusable(interactionSource = interactionSource),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(80.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(textColor.copy(0.08f))
                    .border(
                        width = if (isFocused) 2.dp else 0.dp,
                        color = if (isFocused) accentColor else Color.Transparent,
                        shape = CircleShape
                    )
            ) {
                if (member.photo != null) {
                    com.hereliesaz.illumera.ui.components.ArtImage(
                        model = member.photo,
                        contentDescription = member.name,
                        modifier = Modifier.fillMaxSize().clip(CircleShape)
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = member.name,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = if (isFocused) textColor else textColor.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            member.character?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = textColor.copy(alpha = 0.5f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StudioRow(
    studios: List<TmdbCompanyInfo>,
    textColor: Color,
    accentColor: Color,
    onStudioClick: (tmdbId: Int, name: String) -> Unit = { _, _ -> },
    focusMemory: FocusMemory? = null,
    rowKey: String = ""
) {
    // Nothing to show: render nothing, so the empty row neither shows nor traps focus.
    if (studios.isEmpty()) return
    val rowState = rememberLazyListState()
    val repeatGate = remember { DpadRepeatGate(horizontalRepeatIntervalMs = 150L) }
    val density = LocalDensity.current
    val startPad = 48.dp
    val paddingPx = remember(density) { with(density) { startPad.toPx() } }
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val endPadding = (screenWidth - startPad - 140.dp).coerceAtLeast(120.dp)

    val pivotSpec = remember(paddingPx) {
        FocusPivotSpec(
            customOffset = paddingPx,
            stiffnessProvider = { Spring.StiffnessLow }
        )
    }

    CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec) {
        LazyRow(
            state = rowState,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(start = startPad, end = endPadding)
        ) {
            itemsIndexed(studios, key = { _, it -> "${it.tmdbId}:${it.name}" }) { index, studio ->
                Box(modifier = Modifier.onPreviewKeyEvent {
                    if (repeatGate.shouldConsume(it)) return@onPreviewKeyEvent true
                    if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionLeft && index == 0) true else false
                }) {
                    StudioChip(
                        studio, textColor, accentColor,
                        modifier = rowItemFocus(focusMemory, rowKey, index)
                    ) {
                        studio.tmdbId?.let { id -> onStudioClick(id, studio.name) }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioChip(studio: TmdbCompanyInfo, textColor: Color, accentColor: Color, modifier: Modifier = Modifier, onClick: () -> Unit = {}) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.05f else 1f, label = "studioScale")

    Box(
        modifier = modifier
            .width(140.dp)
            .height(56.dp)
            .scale(scale)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White)
            .border(
                width = if (isFocused) 2.dp else 0.dp,
                color = if (isFocused) accentColor else Color.Transparent,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(interactionSource = interactionSource, indication = null) { onClick() }
            .focusable(interactionSource = interactionSource),
        contentAlignment = Alignment.Center
    ) {
        if (studio.logo != null) {
            AsyncImage(
                model = studio.logo,
                contentDescription = studio.name,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                contentScale = ContentScale.Fit
            )
        } else {
            Text(
                text = studio.name,
                style = MaterialTheme.typography.labelMedium,
                color = if (isFocused) accentColor else Color.Black,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecommendationRow(
    items: List<TmdbMetaPreview>,
    accentColor: Color,
    rowKey: String = "",
    onItemClick: (type: String, id: String, rowKey: String, index: Int) -> Unit = { _, _, _, _ -> },
    focusMemory: FocusMemory? = null
) {
    // Nothing to show: render nothing, so the empty row neither shows nor traps focus.
    if (items.isEmpty()) return
    val rowState = rememberLazyListState()
    val repeatGate = remember { DpadRepeatGate(horizontalRepeatIntervalMs = 150L) }
    val density = LocalDensity.current
    val startPad = 48.dp
    val paddingPx = remember(density) { with(density) { startPad.toPx() } }
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val endPadding = (screenWidth - startPad - 120.dp).coerceAtLeast(120.dp)

    val pivotSpec = remember(paddingPx) {
        FocusPivotSpec(
            customOffset = paddingPx,
            stiffnessProvider = { Spring.StiffnessLow }
        )
    }

    CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec) {
        LazyRow(
            state = rowState,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(start = startPad, end = endPadding)
        ) {
            itemsIndexed(items, key = { _, it -> it.tmdbId }) { index, item ->
                Box(modifier = Modifier.onPreviewKeyEvent {
                    if (repeatGate.shouldConsume(it)) return@onPreviewKeyEvent true
                    if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionLeft && index == 0) true else false
                }) {
                    RecommendationCard(
                        item, accentColor,
                        modifier = rowItemFocus(focusMemory, rowKey, index),
                        onClick = {
                            val stremioType = if (item.type == "tv") "series" else item.type
                            onItemClick(stremioType, "tmdb:${item.tmdbId}", rowKey, index)
                        }
                    )
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun RecommendationCard(item: TmdbMetaPreview, accentColor: Color, modifier: Modifier = Modifier, onClick: () -> Unit = {}) {
    val roundCorners = LocalRoundCorners.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val cardShape = if (roundCorners) RoundedCornerShape(if (isFocused) 16.dp else 12.dp) else RectangleShape
    val scale by animateFloatAsState(if (isFocused) 1.05f else 1f, label = "recScale")
    var menuExpanded by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .width(120.dp)
            .height(180.dp)
            .scale(scale)
            .clip(cardShape)
            .background(Color.White.copy(0.06f))
            .border(
                width = if (isFocused) 2.dp else 0.dp,
                color = if (isFocused) accentColor else Color.Transparent,
                shape = cardShape
            )
            // Same hold-OK mechanism as LumeraCard: combinedClickable misses a held D-pad centre key.
            .longPressClick(onClick = onClick, onLongClick = { menuExpanded = true })
            .focusable(interactionSource = interactionSource)
    ) {
        // Composed only once the menu is first opened.
        com.hereliesaz.illumera.ui.components.LazyMediaCardActionMenu(
            target = remember(item) { item.toActionTarget() },
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false }
        )
        if (item.poster != null) {
            // Shimmer on the shared clock until the art arrives (or fails); the image paints over it.
            var artSettled by remember(item.poster) { mutableStateOf(false) }
            if (!artSettled) Box(Modifier.fillMaxSize().clip(cardShape).shimmer())
            AsyncImage(
                model = item.poster,
                contentDescription = item.name,
                contentScale = ContentScale.Crop,
                onSuccess = { artSettled = true },
                onError = { artSettled = true },
                modifier = Modifier.fillMaxSize().clip(cardShape)
            )
        }
    }
}

private fun extractPrimaryYear(releaseInfo: String?): String {
    if (releaseInfo.isNullOrBlank()) return "----"
    return Regex("\\d{4}").find(releaseInfo)?.value ?: releaseInfo.take(4)
}

private fun findFirstEpisode(videos: List<MetaVideo>?): MetaVideo? {
    if (videos.isNullOrEmpty()) return null

    val numbered = videos.filter { it.season > 0 && it.episode > 0 }
    val candidates = if (numbered.isNotEmpty()) numbered else videos
    // Prefer an already-aired episode so the default Play button doesn't
    // target something not out yet; fall back to the full pool only if
    // nothing has aired (e.g. a show that hasn't premiered).
    val aired = candidates.filter { it.hasAired() }
    val pool = if (aired.isNotEmpty()) aired else candidates
    return pool.minWithOrNull(
        compareBy<MetaVideo>({ if (it.season > 0) it.season else Int.MAX_VALUE })
            .thenBy { if (it.episode > 0) it.episode else Int.MAX_VALUE }
            .thenBy { it.title }
    )
}


private fun resolveEpisodeForPlaybackId(
    seriesId: String,
    videos: List<MetaVideo>?,
    playbackId: String?
): MetaVideo? {
    val targetId = playbackId ?: return null
    val episodeList = videos ?: return null
    // Exact match (new format: seriesId:season:episode)
    episodeList.firstOrNull { episodePlaybackId(seriesId, it) == targetId }?.let { return it }
    // Fallback: match by season/episode numbers (handles old-format entries)
    val parsed = parseSeasonEpisodeFromPlaybackId(targetId) ?: return null
    return episodeList.firstOrNull { it.season == parsed.first && it.episode == parsed.second }
}

private fun parseSeasonEpisodeFromPlaybackId(playbackId: String?): Pair<Int, Int>? {
    val id = playbackId ?: return null
    val parts = id.split(":")
    if (parts.size < 3) return null
    val season = parts[parts.lastIndex - 1].toIntOrNull() ?: return null
    val episode = parts.last().toIntOrNull() ?: return null
    if (season <= 0 || episode <= 0) return null
    return season to episode
}

private fun playbackIdBelongsToSeries(seriesId: String, playbackId: String): Boolean {
    val parts = playbackId.split(":")
    if (parts.size < 3) return playbackId == seriesId
    val season = parts[parts.lastIndex - 1].toIntOrNull()
    val episode = parts.last().toIntOrNull()
    if (season == null || episode == null) return playbackId == seriesId
    return parts.dropLast(2).joinToString(":") == seriesId
}

/**
 * Trakt surfaces for this title, only while Trakt is connected and the title has a Trakt identity:
 * the Library (collection) toggle and the viewer's own Trakt rating. The Love / Like / Don't like
 * verdict beside it is that rating (10 / 8 / 2, see TraktSignalSyncer), so setting or clearing the
 * verdict there is how a rating is set or removed. The state is re-read whenever the verdict changes.
 */
@Composable
private fun DetailsTraktButtons(
    target: com.hereliesaz.illumera.ui.components.MediaActionTarget,
    focusMemory: FocusMemory,
    actions: com.hereliesaz.illumera.ui.components.MediaActionsViewModel
) {
    val tastes by actions.tastes.collectAsStateWithLifecycle()
    val taste = (tastes[target.id] ?: tastes[target.id.substringBefore(':')])?.taste
    var traktState by remember(target.id) { mutableStateOf(com.hereliesaz.illumera.ui.components.TraktTitleState()) }
    var reload by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(target.id, taste, reload) {
        traktState = try {
            actions.traktTitleState(target)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            com.hereliesaz.illumera.ui.components.TraktTitleState()
        }
    }
    if (!traktState.connected) return
    val scope = rememberCoroutineScope()
    ExpandableIconButton(
        label = if (traktState.inCollection) "In Trakt library" else "Add to Trakt library",
        icon = if (traktState.inCollection) Icons.Default.LibraryAddCheck else Icons.Default.LibraryAdd,
        modifier = Modifier.restorableFocus("hero:trakt_library", focusMemory),
        isActive = traktState.inCollection,
        onClick = {
            scope.launch {
                actions.setTraktCollection(target, !traktState.inCollection)
                reload++
            }
        }
    )
    traktState.rating?.let { rating ->
        Text(
            text = "Trakt \u2605 $rating/10",
            color = Color.White.copy(alpha = 0.8f),
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 6.dp)
        )
    }
}

/** Love / Like / Don't like for this title; choosing the active verdict again clears it. */
@Composable
private fun DetailsTasteButtons(
    target: com.hereliesaz.illumera.ui.components.MediaActionTarget,
    focusMemory: FocusMemory,
    actions: com.hereliesaz.illumera.ui.components.MediaActionsViewModel
) {
    val tastes by actions.tastes.collectAsStateWithLifecycle()
    val taste = (tastes[target.id] ?: tastes[target.id.substringBefore(':')])?.taste
    fun choose(choice: Taste) = actions.setTaste(target, choice.takeIf { it != taste })
    ExpandableIconButton(
        label = if (taste == Taste.LOVE) "Loved" else "Love",
        icon = if (taste == Taste.LOVE) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
        modifier = Modifier.restorableFocus("hero:love", focusMemory),
        isActive = taste == Taste.LOVE,
        onClick = { choose(Taste.LOVE) }
    )
    ExpandableIconButton(
        label = if (taste == Taste.LIKE) "Liked" else "Like",
        icon = if (taste == Taste.LIKE) Icons.Default.ThumbUp else Icons.Default.ThumbUpOffAlt,
        modifier = Modifier.restorableFocus("hero:like", focusMemory),
        isActive = taste == Taste.LIKE,
        onClick = { choose(Taste.LIKE) }
    )
    ExpandableIconButton(
        label = "Don't like",
        icon = if (taste == Taste.DISLIKE) Icons.Default.ThumbDown else Icons.Default.ThumbDownOffAlt,
        modifier = Modifier.restorableFocus("hero:dislike", focusMemory),
        isActive = taste == Taste.DISLIKE,
        onClick = { choose(Taste.DISLIKE) }
    )
}

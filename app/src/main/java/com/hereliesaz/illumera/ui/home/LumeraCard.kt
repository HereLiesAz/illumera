package com.hereliesaz.illumera.ui.components

import android.view.KeyEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import coil.compose.AsyncImage
import com.hereliesaz.illumera.data.model.stremio.MetaItem
import com.hereliesaz.illumera.ui.theme.LocalRoundCorners
import com.hereliesaz.illumera.ui.util.touchClick
import com.hereliesaz.illumera.ui.utils.CardImages

// One shape instance for the thin progress bar; background(shape) paints rounded ends without
// the per-card clip layer that Modifier.clip would add.
private val ProgressBarShape = RoundedCornerShape(1.5.dp)

@OptIn(ExperimentalTvMaterial3Api::class)
val LocalWatchedIds = compositionLocalOf { emptySet<String>() }

@Composable
fun LumeraCard(
    title: String,
    posterUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    progress: Float = 0f,
    isWatched: Boolean = false,
    hasNewEpisode: Boolean = false,
    onFocused: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onRemotePressChanged: ((Boolean) -> Unit)? = null,
    mediaItem: MetaItem? = null,
    inlineCinematicExpanded: Boolean = false,
    inlineCinematicWidth: Dp = 340.dp,
    inlineCinematicPreview: (@Composable (MetaItem) -> Unit)? = null,
    cardWidth: Dp = 140.dp,
    /**
     * The width the caller really lays this card out at, when it is fixed (Home rows, Watchlist).
     * The poster is then decoded at the pixels that width covers instead of the fixed legacy size.
     * Null for grids and lists whose cell width the parent decides, which keep the legacy size
     * because the card cannot know what it will be given.
     */
    knownWidth: Dp? = null
) {
    var isFocused by remember { mutableStateOf(false) }
    var dpadLongPressTriggered by remember { mutableStateOf(false) }
    var dpadKeyHeld by remember { mutableStateOf(false) }
    var contextMenuExpanded by remember(mediaItem?.id) { mutableStateOf(false) }
    val glowColor = MaterialTheme.colorScheme.primary
    val roundCorners = LocalRoundCorners.current

    val effectiveLongClick: (() -> Unit)? = onLongClick ?: mediaItem?.let {
        { contextMenuExpanded = true }
    }

    androidx.compose.runtime.LaunchedEffect(dpadKeyHeld) {
        if (dpadKeyHeld) {
            kotlinx.coroutines.delay(1_000L)
            if (dpadKeyHeld && !dpadLongPressTriggered) {
                dpadLongPressTriggered = true
                effectiveLongClick?.invoke()
            }
        }
    }

    val cardShape = if (roundCorners) RoundedCornerShape(12.dp) else RectangleShape
    val focusedCardShape = if (roundCorners) RoundedCornerShape(16.dp) else RectangleShape

    Box(
        modifier = modifier
            .width(if (inlineCinematicExpanded && inlineCinematicPreview != null) inlineCinematicWidth else cardWidth)
            .then(
                if (inlineCinematicPreview != null) Modifier.height(210.dp)
                else Modifier.aspectRatio(2f / 3f)
            )
            .zIndex(if (isFocused || contextMenuExpanded) 10f else 0f)
    ) {
        Surface(
            onClick = onClick,
            modifier = Modifier
                .fillMaxSize()
                .touchClick(onClick = onClick, onLongClick = effectiveLongClick)
                .onPreviewKeyEvent { event ->
                    if (effectiveLongClick == null) return@onPreviewKeyEvent false
                    val native = event.nativeKeyEvent
                    val isActivationKey = native.keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                        native.keyCode == KeyEvent.KEYCODE_ENTER ||
                        native.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER ||
                        native.keyCode == KeyEvent.KEYCODE_BUTTON_A
                    if (!isActivationKey) return@onPreviewKeyEvent false

                    when (native.action) {
                        KeyEvent.ACTION_DOWN -> {
                            // Track the hold; the one-second timer opens the menu independently of key repeats.
                            dpadKeyHeld = true
                            onRemotePressChanged?.invoke(true)
                            dpadLongPressTriggered
                        }
                        KeyEvent.ACTION_UP -> {
                            dpadKeyHeld = false
                            onRemotePressChanged?.invoke(false)
                            if (dpadLongPressTriggered) {
                                // The menu already opened while held; the release is not a click.
                                dpadLongPressTriggered = false
                                true
                            } else {
                                false
                            }
                        }
                        else -> false
                    }
                }
                .onFocusChanged {
                    isFocused = it.isFocused
                    if (!it.isFocused) {
                        dpadKeyHeld = false
                        if (!contextMenuExpanded) dpadLongPressTriggered = false
                    }
                    if (it.isFocused) onFocused?.invoke()
                },
            shape = ClickableSurfaceDefaults.shape(
                shape = cardShape,
                focusedShape = focusedCardShape
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = MaterialTheme.colorScheme.surface,
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                contentColor = Color.White
            ),
            border = ClickableSurfaceDefaults.border(
                focusedBorder = Border(
                    border = BorderStroke(2.dp, glowColor),
                    shape = focusedCardShape
                )
            )
        ) {
            if (inlineCinematicExpanded && inlineCinematicPreview != null && mediaItem != null) {
                // The Surface (and D-pad/long-press focus node) remains mounted
                // when artwork changes to moving cinematic preview.
                inlineCinematicPreview(mediaItem)
            } else {
            val context = LocalContext.current
            val density = LocalDensity.current.density
            // The same builder the prefetcher uses, so a prefetched poster is a memory-cache hit.
            val imageRequest = remember(posterUrl, knownWidth, density) {
                if (knownWidth != null) CardImages.poster(context, posterUrl, density, knownWidth.value)
                else CardImages.legacyPoster(context, posterUrl)
            }

            // Shimmer (the shared, draw-only clock) until art arrives or fails; the image paints over it.
            var artSettled by remember(imageRequest) { mutableStateOf(false) }
            Box(modifier = Modifier.fillMaxSize()) {
                if (!artSettled) Box(Modifier.fillMaxSize().shimmer())
                AsyncImage(
                    model = imageRequest,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    onSuccess = { artSettled = true },
                    onError = { artSettled = true },
                    // No .clip/.background here: Surface already clips its content to its
                    // shape and paints the same surface colour behind it.
                    modifier = Modifier.fillMaxSize()
                )

                if (isWatched) {
                    val badgeColor = MaterialTheme.colorScheme.primary
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(28.dp)
                            .drawWithCache {
                                // Built once per size, not once per draw.
                                val path = Path().apply {
                                    moveTo(size.width, 0f)
                                    lineTo(0f, 0f)
                                    lineTo(size.width, size.height)
                                    close()
                                }
                                onDrawBehind { drawPath(path, badgeColor) }
                            }
                    )
                    Text(
                        "✓",
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 1.dp, end = 2.dp)
                    )
                }

                if (hasNewEpisode) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            "+1",
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                        )
                    }
                }

                if (progress > 0f) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 5.dp)
                            .height(3.dp)
                            .background(Color.White.copy(0.3f), ProgressBarShape)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(progress.coerceIn(0f, 1f))
                                .background(MaterialTheme.colorScheme.primary, ProgressBarShape)
                        )
                    }
                }
            }
            }
        }

        if (mediaItem != null && onLongClick == null) {
            // Composed (and its ViewModel/Regex/effect set up) only once the menu is opened.
            LazyMediaCardActionMenu(
                target = MediaActionTarget.fromMeta(mediaItem),
                expanded = contextMenuExpanded,
                focusable = !dpadKeyHeld,
                onDismissRequest = { if (!dpadKeyHeld) contextMenuExpanded = false }
            )
        }
    }
}

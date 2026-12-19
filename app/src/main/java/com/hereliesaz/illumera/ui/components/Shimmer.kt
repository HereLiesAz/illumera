package com.hereliesaz.illumera.ui.components

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hereliesaz.illumera.ui.theme.LocalRoundCorners

/*
 * Cooperative shimmer: ONE clock per screen, read by every placeholder in the draw phase only.
 * Cards never start an animation of their own, so a screen full of them costs one transition and
 * repaints (not recomposes) in unison.
 */

/** The shared 0..1 sweep phase, or null (no provider, or the viewer turned animations off): static. */
val LocalShimmerPhase = staticCompositionLocalOf<State<Float>?> { null }

private const val SweepMillis = 1500

/** True when the system animation scale is 0 (the "remove animations" accessibility setting). */
internal fun animationsDisabled(context: Context): Boolean = try {
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
} catch (_: Exception) {
    false
}

/** The shared phase, or null when animations are off. Call once per screen host. */
@Composable
fun rememberShimmerPhase(): State<Float>? {
    val context = LocalContext.current
    val off = remember(context) { animationsDisabled(context) }
    if (off) return null
    return rememberInfiniteTransition(label = "shimmer").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(SweepMillis, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmerPhase"
    )
}

/** Provides one shared shimmer clock to [content]. */
@Composable
fun ShimmerPhaseProvider(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalShimmerPhase provides rememberShimmerPhase(), content = content)
}

/** Where the bright band's left edge is at [phase] (0..1): from fully off the left to fully off the right. */
internal fun shimmerBandStart(phase: Float, width: Float, bandWidth: Float): Float =
    -bandWidth + phase.coerceIn(0f, 1f) * (width + bandWidth)

/** The band is a third of the card, never under 48 px, so narrow cards still show a sweep. */
internal fun shimmerBandWidth(width: Float): Float = maxOf(width / 3f, 48f)

private val ShimmerBase = Color(0xFF1A1A1A)
private val ShimmerHighlight = Color(0xFF2A2A2A)

/**
 * Dark base with a soft lighter band sweeping left to right. Draw-only: it reads the shared phase
 * inside the draw lambda, so the card is neither recomposed nor remeasured while it shimmers.
 */
@Composable
fun Modifier.shimmer(): Modifier {
    val phase = LocalShimmerPhase.current
    return this.drawBehind {
        drawRect(ShimmerBase)
        val p = phase?.value ?: return@drawBehind
        val band = shimmerBandWidth(size.width)
        val start = shimmerBandStart(p, size.width, band)
        drawRect(
            Brush.horizontalGradient(
                colors = listOf(Color.Transparent, ShimmerHighlight, Color.Transparent),
                startX = start,
                endX = start + band
            )
        )
    }
}

/**
 * A card-shaped, non-focusable stand-in sized like [com.hereliesaz.illumera.ui.home.LumeraCard]
 * (2:3 poster, [width] wide) or [LumeraLandscapeCard] (16:9, 190dp wide).
 */
@Composable
fun PlaceholderCard(
    landscape: Boolean,
    modifier: Modifier = Modifier,
    width: Dp = if (landscape) PlaceholderLandscapeWidth else PlaceholderPosterWidth
) {
    val shape = if (LocalRoundCorners.current) RoundedCornerShape(12.dp) else RectangleShape
    Box(
        modifier = modifier
            .width(width)
            .aspectRatio(if (landscape) 16f / 9f else 2f / 3f)
            .clip(shape)
            .shimmer()
    )
}

/**
 * An art slot (cast photo, episode thumbnail, filmography poster...): shimmers on the shared
 * clock until the image has loaded or failed, then the image paints over it. Use this, not a
 * bare `AsyncImage`, for any title/person art that can be absent while loading.
 */
@Composable
fun ArtImage(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    var settled by remember(model) { mutableStateOf(model == null) }
    Box(modifier) {
        if (!settled) Box(Modifier.fillMaxSize().shimmer())
        AsyncImage(
            model = model,
            contentDescription = contentDescription,
            contentScale = contentScale,
            onSuccess = { settled = true },
            onError = { settled = true },
            modifier = Modifier.fillMaxSize()
        )
    }
}

val PlaceholderLandscapeWidth = 190.dp
val PlaceholderPosterWidth = 120.dp

/** How many placeholders fill a row of [availableWidth] (rounded up, 3..12) at [cardWidth] + [spacing]. */
internal fun placeholderCount(availableWidthDp: Float, cardWidthDp: Float, spacingDp: Float): Int {
    val per = (cardWidthDp + spacingDp).coerceAtLeast(1f)
    return kotlin.math.ceil(availableWidthDp / per).toInt().coerceIn(3, 12)
}

/** What a home row shows in place of cards. */
internal enum class RowPlaceholderMode { NONE, LOADING, SETTLED }

/**
 * A row with no visible cards stays on screen when titles were hidden from it ([hiddenCount] > 0,
 * i.e. Hide watched removed them): shimmering placeholders while more may arrive, then, once
 * [settled] (nothing new turned up), a quiet strip so the row does not vanish later.
 */
internal fun rowPlaceholderMode(visibleCount: Int, hiddenCount: Int, settled: Boolean): RowPlaceholderMode = when {
    visibleCount > 0 || hiddenCount <= 0 -> RowPlaceholderMode.NONE
    settled -> RowPlaceholderMode.SETTLED
    else -> RowPlaceholderMode.LOADING
}

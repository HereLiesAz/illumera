package com.hereliesaz.illumera.ui.player.base

import android.view.KeyEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.hereliesaz.illumera.data.model.stremio.MetaVideo
import com.hereliesaz.illumera.domain.episodeDisplayTitle
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/** One screen of the player's info panel. */
data class InfoPage(
    val title: String,
    /** The release date, shown directly under [title]. */
    val subtitle: String?,
    val meta: String?,
    val body: String
)

/** Characters of body text one page holds; longer text continues on the next page. */
internal const val INFO_PAGE_CHAR_BUDGET = 300

/**
 * A release date for display: "March 5, 2021" when [raw] starts with a parseable ISO date,
 * otherwise its year (or the text itself, e.g. a "2019–2022" range); null when blank.
 */
internal fun formatReleaseDate(raw: String?, locale: Locale = Locale.getDefault()): String? {
    val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (text.length >= 10) {
        try {
            val date = LocalDate.parse(text.take(10))
            return date.format(DateTimeFormatter.ofPattern("MMMM d, yyyy", locale))
        } catch (_: DateTimeParseException) {
            // Not a full date: fall through to the year.
        }
    }
    // An ISO-like date that didn't parse (or a year-month): the year is all that can be trusted.
    return if (ISO_PREFIX.matches(text)) text.take(4) else text
}

private val ISO_PREFIX = Regex("""^\d{4}-\d{2}(-\d{1,2}.*)?$""")

/** Splits [text] into chunks of at most [budget] characters, breaking at word boundaries. */
internal fun splitInfoText(text: String, budget: Int = INFO_PAGE_CHAR_BUDGET): List<String> {
    val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return emptyList()
    val limit = budget.coerceAtLeast(1)
    val chunks = mutableListOf<String>()
    val current = StringBuilder()
    for (word in words) {
        var rest = word
        // A single word longer than a page is cut rather than overflowing it.
        while (rest.length > limit) {
            if (current.isNotEmpty()) { chunks += current.toString(); current.clear() }
            chunks += rest.take(limit)
            rest = rest.drop(limit)
        }
        if (rest.isEmpty()) continue
        val needed = if (current.isEmpty()) rest.length else current.length + 1 + rest.length
        if (needed > limit) { chunks += current.toString(); current.clear() }
        if (current.isNotEmpty()) current.append(' ')
        current.append(rest)
    }
    if (current.isNotEmpty()) chunks += current.toString()
    return chunks
}

/**
 * The info panel's pages: the movie or show (its overview split across pages when long), the
 * playing [episode] of a series, and the cast and directors. Always at least one page.
 */
internal fun buildInfoPages(
    info: PlayerInfo,
    episode: MetaVideo? = null,
    charBudget: Int = INFO_PAGE_CHAR_BUDGET
): List<InfoPage> {
    val pages = mutableListOf<InfoPage>()

    val meta = listOfNotNull(
        info.ageRating?.takeIf { it.isNotBlank() },
        info.runtime?.takeIf { it.isNotBlank() },
        info.genres.filter { it.isNotBlank() }.take(3).joinToString(" / ").takeIf { it.isNotEmpty() },
        info.imdbRating?.takeIf { it.isNotBlank() }?.let { "IMDb $it" }
    ).joinToString("  \u2022  ").takeIf { it.isNotEmpty() }
    val subtitle = formatReleaseDate(info.releaseDate ?: info.year)
    val overview = splitInfoText(info.overview.orEmpty(), charBudget).ifEmpty { listOf("") }
    overview.forEach { chunk -> pages += InfoPage(info.title, subtitle, meta, chunk) }

    if (episode != null && (!episode.overview.isNullOrBlank() || !episode.released.isNullOrBlank())) {
        val episodeTitle = episodeDisplayTitle(episode)
        val episodeDate = formatReleaseDate(episode.released)
        splitInfoText(episode.overview.orEmpty(), charBudget).ifEmpty { listOf("") }
            .forEach { chunk -> pages += InfoPage(episodeTitle, episodeDate, null, chunk) }
    }

    val crew = buildString {
        val directors = info.directors.filter { it.isNotBlank() }
        val cast = info.cast.filter { it.isNotBlank() }
        if (directors.isNotEmpty()) append("Directed by ").append(directors.joinToString(", "))
        if (directors.isNotEmpty() && cast.isNotEmpty()) append(". ")
        if (cast.isNotEmpty()) append("Starring ").append(cast.joinToString(", "))
    }
    splitInfoText(crew, charBudget).forEach { chunk ->
        pages += InfoPage("Cast & crew", null, null, chunk)
    }
    return pages
}

/**
 * What is playing, over the video while the controls show. Focusable: Left/Right page through
 * it (swallowed at the ends), Down returns to [downFocusRequester] (the seek bar), Up does
 * nothing. Every key restarts the controls' hide timer through [onInteraction].
 */
@Composable
internal fun PlayerInfoPanel(
    pages: List<InfoPage>,
    pageIndex: Int,
    onPageChange: (Int) -> Unit,
    focusRequester: FocusRequester,
    downFocusRequester: FocusRequester,
    onInteraction: () -> Unit,
    onFocusChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    if (pages.isEmpty()) return
    val index = pageIndex.coerceIn(0, pages.lastIndex)
    val page = pages[index]
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val accent = MaterialTheme.colorScheme.primary

    Column(
        modifier = modifier
            .testTag("player_info_panel")
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black.copy(alpha = 0.62f))
            .border(
                BorderStroke(if (focused) 2.dp else 1.dp, if (focused) accent else Color.White.copy(alpha = 0.18f)),
                RoundedCornerShape(12.dp)
            )
            .focusRequester(focusRequester)
            .focusProperties { down = downFocusRequester }
            .onFocusChanged { onFocusChange(it.isFocused) }
            .onKeyEvent { event ->
                val action = event.nativeKeyEvent.action
                if (action == KeyEvent.ACTION_DOWN) onInteraction()
                when (event.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (action == KeyEvent.ACTION_DOWN && index > 0) onPageChange(index - 1)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (action == KeyEvent.ACTION_DOWN && index < pages.lastIndex) onPageChange(index + 1)
                        true
                    }
                    // Nothing above the panel: keep Up from leaving the controls.
                    KeyEvent.KEYCODE_DPAD_UP -> true
                    else -> false
                }
            }
            .focusable(interactionSource = interactionSource)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = page.title,
            color = Color.White,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("player_info_title")
        )
        page.subtitle?.let {
            Text(
                text = it,
                color = Color.White.copy(alpha = 0.85f),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                modifier = Modifier.testTag("player_info_release_date")
            )
        }
        page.meta?.let {
            Text(
                text = it,
                color = Color.White.copy(alpha = 0.7f),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (page.body.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = page.body,
                color = Color.White.copy(alpha = 0.92f),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 72.dp)
                    .testTag("player_info_body")
            )
        }
        if (pages.size > 1) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth().testTag("player_info_dots"),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                pages.indices.forEach { dot ->
                    Box(
                        Modifier
                            .size(if (dot == index) 8.dp else 6.dp)
                            .clip(CircleShape)
                            .background(if (dot == index) accent else Color.White.copy(alpha = 0.35f))
                    )
                }
            }
        }
    }
}

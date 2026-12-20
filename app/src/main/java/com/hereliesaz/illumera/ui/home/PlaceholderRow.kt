package com.hereliesaz.illumera.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.hereliesaz.illumera.domain.CategoryRow
import com.hereliesaz.illumera.ui.components.PlaceholderCard
import com.hereliesaz.illumera.ui.components.PlaceholderLandscapeWidth
import com.hereliesaz.illumera.ui.components.RowPlaceholderMode
import com.hereliesaz.illumera.ui.components.placeholderCount
import com.hereliesaz.illumera.ui.components.rowPlaceholderMode

private val CardSpacing = 20.dp // InfiniteLoopRow's ITEM_SPACING
private const val SettleAfterMillis = 8_000L

/**
 * What stays on screen for a row whose every title the Hide watched filter removed
 * ([CategoryRow.hiddenCount] > 0, no items): the title and its controls (so the filter can be
 * switched back) and landscape-card-sized shimmering placeholders, the shape an inactive row has.
 * Nothing here is focusable except the title controls, so it cannot trap the D-pad. After
 * [SettleAfterMillis] with nothing new, the shimmer gives way to a still strip instead of
 * letting the row vanish later.
 */
@Composable
internal fun PlaceholderRow(row: CategoryRow, startPadding: Dp) {
    var settled by remember(row.id, row.hiddenCount) { mutableStateOf(false) }
    LaunchedEffect(row.id, row.hiddenCount) {
        kotlinx.coroutines.delay(SettleAfterMillis)
        settled = true
    }
    val mode = rowPlaceholderMode(row.items.size, row.hiddenCount, settled)
    if (mode == RowPlaceholderMode.NONE) return
    val titleActions = rowTitleActions(row)
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = startPadding, bottom = 4.dp)
        ) {
            Text(
                text = row.title,
                color = Color.White.copy(0.9f),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
            )
            titleActions?.invoke()
        }
        if (mode == RowPlaceholderMode.LOADING) {
            val screenWidth = LocalConfiguration.current.screenWidthDp.toFloat()
            val count = placeholderCount(screenWidth - startPadding.value, PlaceholderLandscapeWidth.value, CardSpacing.value)
            Row(
                horizontalArrangement = Arrangement.spacedBy(CardSpacing),
                modifier = Modifier.padding(start = startPadding)
            ) {
                repeat(count) { PlaceholderCard(landscape = true) }
            }
        } else {
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .padding(start = startPadding)
                    .fillMaxWidth()
                    .height(PlaceholderLandscapeWidth * 9f / 16f)
            ) {
                Text(
                    text = "Everything here is watched",
                    color = Color.White.copy(0.45f),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}

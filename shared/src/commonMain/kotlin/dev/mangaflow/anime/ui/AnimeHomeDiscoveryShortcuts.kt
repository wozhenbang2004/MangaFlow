package dev.mangaflow.anime.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Leaderboard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.mangaflow.anime.AnimeDiscoveryFeed
import dev.mangaflow.anime.AnimeDiscoveryItem
import dev.mangaflow.ui.catalogueRowFeedback
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.platform.localDateAt
import dev.mangaflow.ui.platform.minusDays
import kotlinx.datetime.isoDayNumber

/** Discovery previews retained facts; opening the shared schedule owns its actual load. */
@Composable
internal fun AnimeHomeDiscoveryShortcuts(calendar: AnimeDiscoveryFeed?, followed: Set<String>,
    ranking: AnimeDiscoveryFeed?, active: Boolean,
    onSchedule: (() -> Unit)?, onRanking: (() -> Unit)?) {
    if (onSchedule == null && onRanking == null) return
    val clock = if (onSchedule != null && calendar?.fetchedAt != null && calendar.query.calendar &&
        calendar.items.isNotEmpty()) rememberAnimeCalendar(active) else null
    val todayItems = remember(calendar?.items, calendar?.query, calendar?.fetchedAt, clock) {
        val today = clock?.first ?: return@remember emptyList<AnimeDiscoveryItem>()
        val weekday = today.dayOfWeek.isoDayNumber
        val monday = today.minusDays((weekday - 1).toLong())
        val loadedDate = calendar?.fetchedAt?.let(::localDateAt)
        val eligible = calendar?.query?.calendar == true && loadedDate != null && loadedDate in monday..today
        if (!eligible) emptyList() else calendar?.items.orEmpty().filter { work ->
            work.airWeekday == weekday || (work.airWeekday == null && calendar?.query?.weekday == weekday)
        }.distinctBy { it.key }
    }
    // Match the canonical library identifier only. A similarly named title or remake is a different work.
    val scheduled = remember(todayItems, followed) {
        todayItems.mapNotNull { work ->
            val id = work.subject?.id ?: return@mapNotNull null
            if (id in followed) id to work.title else null
        }.distinctBy { it.first }
    }
    val scheduleCaption = when {
        scheduled.isNotEmpty() -> "在追 ${scheduled.size} 部 · " + scheduled.first().second
        todayItems.isEmpty() -> null
        todayItems.size == 1 -> todayItems.first().title
        else -> "${todayItems.size} 部 · ${todayItems.first().title}"
    }
    val description = scheduleCaption?.let { "今日放送，$it" } ?: "今日放送"
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val slot = maxWidth
        val large = 236.dp * scale
        val showTitle = scheduleCaption != null && slot >= large
        val calendarWidth = when {
            onSchedule == null -> 0.dp
            slot < 76.dp * scale -> 44.dp
            showTitle -> minOf(320.dp * scale, maxOf(large, (slot - 6.dp) / 2))
            else -> minOf(slot, 108.dp * scale)
        }
        // A retained ranking can use spare desktop space without moving either action.
        val first = ranking?.items?.firstOrNull()?.title?.takeIf { it.isNotBlank() }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (first != null && ranking != null && onRanking != null && slot - calendarWidth - 6.dp >= large) {
                val order = animeRankingOrderLabel(ranking.query.provider, ranking.query.order)
                val caption = animeDiscoveryProviderLabel(ranking.query.provider) + " " + order + " · " + first
                AnimeHomeShortcut("榜单", caption, Icons.Outlined.Leaderboard,
                    Modifier.width(minOf(320.dp * scale, slot - calendarWidth - 6.dp)), active, onRanking)
            }
            if (onSchedule != null) {
                if (calendarWidth == 44.dp) MotionIconButton(onSchedule, Modifier.size(44.dp), enabled = active,
                    tooltip = description) {
                    Icon(Icons.Outlined.CalendarMonth, description, Modifier.size(19.dp))
                } else {
                    val label = when {
                        calendarWidth < 94.dp * scale -> "今日"
                        !showTitle && todayItems.size in 1..99 &&
                            (todayItems.size < 10 || calendarWidth >= 100.dp * scale) -> "今日${todayItems.size}部"
                        else -> "今日放送"
                    }
                    AnimeHomeShortcut(label, scheduleCaption?.takeIf { showTitle }, Icons.Outlined.CalendarMonth,
                        Modifier.width(calendarWidth), active, onSchedule, description = description,
                        trailingWidth = minOf(calendarWidth, 108.dp * scale))
                }
            }
        }
    }
}

@Composable
private fun AnimeHomeShortcut(title: String, supporting: String?, icon: ImageVector,
    modifier: Modifier, active: Boolean, onClick: () -> Unit,
    description: String = listOfNotNull(title, supporting).joinToString("，"), trailingWidth: Dp? = null) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Row(modifier.clip(RoundedCornerShape(10.dp)).catalogueRowFeedback(interaction)
        .clickable(interactionSource = interaction, indication = null, enabled = active, role = Role.Button,
            onClickLabel = if (trailingWidth == null) "查看$title" else "查看今日放送", onClick = onClick)
        .semantics { contentDescription = description }
        .motionPress(interaction, enabled = active, pressedScale = 1f).heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically) {
        val label: @Composable () -> Unit = {
            Row((if (trailingWidth == null) Modifier else Modifier.width(trailingWidth))
                .clearAndSetSemantics {}.padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Icon(icon, null, Modifier.size(19.dp), tint = colors.primary)
                Text(title, style = MaterialTheme.typography.labelLarge, color = colors.onSurface,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        // The programme can appear or expire at midnight. Grow the preview towards
        // the centre, leaving the calendar at the same distance from the bookmark.
        if (trailingWidth == null) label()
        if (supporting != null) Text(supporting, Modifier.weight(1f).padding(horizontal = 4.dp).clearAndSetSemantics {},
            style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
            textAlign = if (trailingWidth == null) TextAlign.Start else TextAlign.End,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (trailingWidth != null) label()
    }
}

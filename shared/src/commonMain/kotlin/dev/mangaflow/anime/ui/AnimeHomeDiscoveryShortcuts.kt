package dev.mangaflow.anime.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.anime.AnimeDiscoveryFeed
import dev.mangaflow.ui.catalogueRowFeedback
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.platform.localDateAt
import dev.mangaflow.ui.platform.minusDays
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber

/** Discovery previews retained facts; opening the shared schedule owns its actual load. */
@Composable
internal fun AnimeHomeDiscoveryShortcuts(calendar: AnimeDiscoveryFeed?, today: LocalDate, followed: Set<String>,
    rankingCaption: String, active: Boolean,
    onSchedule: (() -> Unit)?, onRanking: (() -> Unit)?) {
    if (onSchedule == null && onRanking == null) return
    val weekday = today.dayOfWeek.isoDayNumber
    val todayItems = remember(calendar?.items, calendar?.query, calendar?.fetchedAt, today) {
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
        todayItems.isEmpty() -> "${today.monthNumber} 月 ${today.dayOfMonth} 日"
        todayItems.size == 1 -> todayItems.first().title
        else -> "${todayItems.size} 部 · ${todayItems.first().title}"
    }
    // Only an actual retained work adds a ranking preview. The workspace already has a ranking tab.
    val ranking = onRanking?.takeIf { rankingCaption.isNotBlank() }
    if (onSchedule == null && ranking == null) return
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val showRanking = ranking != null && (onSchedule == null || maxWidth >= 560.dp * LocalDensity.current.fontScale.coerceAtLeast(1f))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (onSchedule != null) AnimeHomeShortcut("今日放送", scheduleCaption,
                Icons.Outlined.CalendarMonth, Modifier.weight(1f), active, onSchedule)
            if (showRanking && ranking != null) AnimeHomeShortcut("榜单", rankingCaption,
                Icons.Outlined.Leaderboard, Modifier.weight(1f), active, ranking)
        }
    }
}

@Composable
private fun AnimeHomeShortcut(title: String, supporting: String, icon: ImageVector,
    modifier: Modifier, active: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Row(modifier.clip(RoundedCornerShape(10.dp)).catalogueRowFeedback(interaction)
        .clickable(interactionSource = interaction, indication = null, enabled = active, role = Role.Button,
            onClickLabel = "查看$title", onClick = onClick)
        .motionPress(interaction, enabled = active, pressedScale = 1f)
        .heightIn(min = 44.dp).padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, Modifier.size(19.dp), tint = colors.primary)
        BoxWithConstraints(Modifier.weight(1f)) {
            val narrow = maxWidth < 174.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            val label: @Composable () -> Unit = {
                Text(title, style = MaterialTheme.typography.labelLarge, color = colors.onSurface,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val caption: @Composable (Modifier) -> Unit = { slot ->
                Text(supporting, slot, style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (narrow) Column { label(); caption(Modifier) }
            else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                label()
                caption(Modifier.weight(1f))
            }
        }
        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
    }
}

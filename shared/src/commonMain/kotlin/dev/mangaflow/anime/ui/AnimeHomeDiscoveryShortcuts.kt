package dev.mangaflow.anime.ui

import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.glass.LocalGlassAccessibilitySettings
import dev.mangaflow.anime.AnimeDiscoveryFeed
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.platform.localDateAt
import dev.mangaflow.ui.platform.minusDays
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber

/** Discovery previews retained facts; opening the shared schedule owns its actual load. */
@Composable
internal fun AnimeHomeDiscoveryShortcuts(calendar: AnimeDiscoveryFeed?, today: LocalDate, rankingCaption: String, active: Boolean,
    onSchedule: (() -> Unit)?, onRanking: (() -> Unit)?) {
    if (onSchedule == null && onRanking == null) return
    val weekday = today.dayOfWeek.isoDayNumber
    val monday = today.minusDays((weekday - 1).toLong())
    val todayItems = remember(calendar, today) {
        val loadedDate = calendar?.fetchedAt?.let(::localDateAt)
        val eligible = calendar?.query?.calendar == true && loadedDate != null && loadedDate in monday..today
        if (!eligible) emptyList() else calendar?.items.orEmpty().filter { work ->
            work.airWeekday == weekday || (work.airWeekday == null && calendar?.query?.weekday == weekday)
        }.distinctBy { it.key }
    }
    val date = "${today.monthNumber} 月 ${today.dayOfMonth} 日"
    val scheduleCaption = when {
        todayItems.size == 1 -> "今天 · ${todayItems.first().title}"
        todayItems.size > 1 -> "今天 · ${todayItems.size} 部放送"
        else -> "$date · 今日放送"
    }
    val colors = MaterialTheme.colorScheme
    val accessibility = LocalGlassAccessibilitySettings.current
    val solid = accessibility.increaseContrast || accessibility.reduceTransparency
    BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        val phone = platformKind == PlatformKind.ANDROID && maxWidth < 580.dp
        val short = phone && maxWidth < 370.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val links: @Composable (Modifier) -> Unit = { item ->
            onSchedule?.let {
                AnimeHomeShortcut(if (short) "今日放送" else "放送日历", if (short) "" else scheduleCaption,
                    Icons.Outlined.CalendarMonth, colors.onPrimaryContainer, colors.primaryContainer,
                    item, active, solid, it)
            }
            onRanking?.let {
                AnimeHomeShortcut("番剧榜单", if (short) "" else rankingCaption, Icons.Outlined.Leaderboard,
                    colors.onTertiaryContainer, colors.tertiaryContainer, item, active, solid, it)
            }
        }
        if (onSchedule != null && onRanking != null && maxWidth < 255.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) { links(Modifier.fillMaxWidth()) }
        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            links(Modifier.weight(1f))
        }
    }
}

@Composable
private fun AnimeHomeShortcut(title: String, supporting: String, icon: ImageVector,
    ink: Color, tile: Color, modifier: Modifier, active: Boolean, solid: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    BoxWithConstraints(modifier) {
        val roomy = maxWidth >= 236.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(if (solid) colors.surface else tile.copy(alpha = .36f))
            .clickable(interactionSource = interaction, indication = null, enabled = active, role = Role.Button,
                onClickLabel = "查看$title", onClick = onClick)
            .motionPress(interaction, enabled = active, pressedScale = .985f)
            .heightIn(min = if (supporting.isEmpty()) 52.dp else 70.dp)
            .padding(horizontal = if (roomy) 16.dp else 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Box(Modifier.size(if (roomy) 40.dp else 32.dp).background(tile, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(19.dp), tint = ink)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = colors.onSurface, fontWeight = FontWeight.SemiBold)
                if (supporting.isNotEmpty()) Text(supporting, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (roomy) Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
        }
    }
}

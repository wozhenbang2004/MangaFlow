package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import dev.mangaflow.ui.motion.motionPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.daysBetween
import dev.mangaflow.ui.platform.minusDays
import dev.mangaflow.ui.platform.plusDays
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

@Composable
internal fun FootprintDates(
    first: LocalDate, durations: Map<LocalDate, Long>, chosen: LocalDate?, select: (LocalDate?) -> Unit,
) {
    val monday = first.minusDays(first.dayOfWeek.ordinal.toLong())
    val next = first.plus(1, DateTimeUnit.MONTH)
    val rows = (daysBetween(monday, next).toInt() + 6) / 7
    val colors = MaterialTheme.colorScheme
    val peak = durations.values.maxOrNull()?.coerceAtLeast(1L) ?: return
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            val time = chosen?.let { durations[it] }
            Text(if (chosen == null || time == null) "${first.monthNumber} 月 · 每日时长"
                else "${chosen.monthNumber} 月 ${chosen.dayOfMonth} 日 · ${footprintDuration(time)}",
                Modifier.weight(1f).semantics { heading(); liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (chosen != null) MotionTextButton(onClick = { select(null) }) { Text("整月") }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val minCell = maxOf(44.dp, 26.dp * scale)
            if (maxWidth < minCell * 7) {
                // Compact calendars list the actual dates. Keep every target whole even
                // when the OS font makes a seven-column grid impractical.
                val columns = (maxWidth / maxOf(80.dp, 62.dp * scale)).toInt().coerceIn(1, 4)
                val active = remember(first, durations) {
                    durations.keys.filter { it >= first && it < next && (durations[it] ?: 0L) > 0L }.sorted()
                }
                Column(Modifier.fillMaxWidth()) {
                    Text("有记录的日期 · 点选查看当天作品", style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
                    for (week in active.chunked(columns)) Row(Modifier.fillMaxWidth()) {
                        for (date in week) {
                            val current = chosen == date
                            val interaction = remember(date) { MutableInteractionSource() }
                            val millis = durations.getValue(date)
                            Column(Modifier.weight(1f).heightIn(min = 48.dp)
                                .clickable(interactionSource = interaction, indication = null,
                                    role = Role.Button, onClickLabel = if (current) "查看整月" else "查看当天作品",
                                    onClick = { select(if (current) null else date) })
                                .semantics(mergeDescendants = true) { selected = current }
                                .motionPress(interaction, pressedScale = .97f)
                                .padding(2.dp).clip(RoundedCornerShape(9.dp))
                                .background(if (current) colors.primary else
                                    colors.primary.copy(alpha = .06f + .15f * (millis.toFloat() / peak.toFloat())))
                                .padding(horizontal = 3.dp, vertical = 7.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("${date.dayOfMonth} 日 · 周${"一二三四五六日"[date.dayOfWeek.ordinal]}",
                                    color = if (current) colors.onPrimary else colors.onSurface,
                                    style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                Text(footprintDuration(millis), maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    color = if (current) colors.onPrimary else colors.onSurfaceVariant,
                                    style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        repeat(columns - week.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                return@BoxWithConstraints
            }
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth()) {
                    for (day in "一二三四五六日") Box(Modifier.weight(1f).heightIn(min = 28.dp),
                        contentAlignment = Alignment.Center) {
                        Text(day.toString(), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                    }
                }
                repeat(rows) { week ->
                    Row(Modifier.fillMaxWidth()) {
                        repeat(7) { weekday ->
                            val date = monday.plusDays(week * 7L + weekday)
                            val cell = Modifier.weight(1f).heightIn(min = 44.dp)
                            if (date < first || date >= next) Spacer(cell)
                            else {
                                val millis = durations[date] ?: 0L
                                val current = date == chosen
                                val ratio = millis.toFloat() / peak.toFloat()
                                val background = when {
                                    current -> colors.primary
                                    millis > 0 -> colors.primary.copy(alpha = .06f + .16f * ratio)
                                    else -> colors.surface.copy(alpha = 0f)
                                }
                                val interaction = remember(date) { MutableInteractionSource() }
                                val action = if (millis == 0L) Modifier else Modifier.clickable(
                                    interactionSource = interaction, indication = null, role = Role.Button,
                                    onClickLabel = if (current) "查看整月" else "查看当天作品",
                                    onClick = { select(if (current) null else date) },
                                ).motionPress(interaction, pressedScale = .96f)
                                val caption = "${date.monthNumber} 月 ${date.dayOfMonth} 日，" +
                                    if (millis > 0) footprintDuration(millis) else "无时长记录"
                                Box(cell.then(action).padding(2.dp).clip(RoundedCornerShape(10.dp)).background(background)
                                    .semantics(mergeDescendants = true) { selected = current; contentDescription = caption }
                                    .padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
                                    val ink = if (current) colors.onPrimary else if (millis > 0) colors.onSurface else colors.onSurfaceVariant
                                    Text(date.dayOfMonth.toString(), Modifier.clearAndSetSemantics { },
                                        style = MaterialTheme.typography.bodyMedium, color = ink,
                                        fontWeight = if (millis > 0) FontWeight.Bold else FontWeight.Normal)
                                }
                            }
                        }
                    }
                }
                Text("底色越浓，当天累计时间越长。点日期查看作品。", style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
            }
        }
    }
}

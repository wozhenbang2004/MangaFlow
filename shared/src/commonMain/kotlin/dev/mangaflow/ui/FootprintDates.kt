package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
                        val action = if (millis == 0L) Modifier else Modifier.clickable(
                            role = Role.Button, onClickLabel = if (current) "查看整月" else "查看当天作品",
                        ) { select(if (current) null else date) }
                        val caption = "${date.monthNumber} 月 ${date.dayOfMonth} 日，" +
                            if (millis > 0) footprintDuration(millis) else "无时长记录"
                        Box(cell.then(action).padding(2.dp).clip(RoundedCornerShape(10.dp)).background(background)
                            .semantics(mergeDescendants = true) { selected = current; contentDescription = caption }
                            .padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
                            val ink = if (current) colors.onPrimary else if (millis > 0) colors.onSurface else colors.onSurfaceVariant
                            Text(date.dayOfMonth.toString(), Modifier.clearAndSetSemantics { },
                                style = MaterialTheme.typography.bodyMedium, color = ink,
                                fontWeight = if (millis > 0) FontWeight.Bold else FontWeight.Normal)
                            if (millis > 0) Spacer(Modifier.align(Alignment.BottomCenter)
                                .fillMaxWidth(.16f + .56f * ratio).height(2.dp)
                                .background(if (current) colors.onPrimary else colors.primary, RoundedCornerShape(50)))
                        }
                    }
                }
            }
        }
        Text("横线长度表示当日时长，点选日期查看作品。", style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant)
    }
}

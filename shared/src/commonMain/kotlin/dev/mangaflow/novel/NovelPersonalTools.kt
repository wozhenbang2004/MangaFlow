package dev.mangaflow.novel

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import dev.mangaflow.ui.motion.LocalMotionSheetAcceptsCallbacks
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.CollectionTabs
import dev.mangaflow.ui.EmptyMessage
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.ManagementProgressTrack
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.platform.localToday
import dev.mangaflow.ui.platform.minusDays

@Composable
internal fun NovelLibraryTools(
    onSync: () -> Unit,
    onSources: () -> Unit,
    onCopyCloud: () -> Unit,
    onStats: () -> Unit,
    onDismiss: () -> Unit,
) {
    MotionBottomSheet(onDismissRequest = onDismiss, desktopWidth = 500.dp) { dismiss ->
        Column(Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.panelHeight)
            .padding(horizontal = 18.dp, vertical = 10.dp)) {
            NovelPanelHeading("书架工具", onClose = dismiss)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                NovelToolRow(Icons.Outlined.BarChart, "阅读统计", "本机阅读时长与作品分布", onClick = onStats)
                NovelToolRow(Icons.Outlined.Sync, "局域网同步", "在已配对设备间同步书架、记录和书签", onClick = onSync)
                NovelToolRow(Icons.Outlined.AccountCircle, "来源账号", "轻小说文库、轻之文库与 SF 轻小说", onClick = onSources)
                NovelToolRow(Icons.Outlined.CloudSync, "拷贝云书架", "查看云收藏与云历史", onClick = onCopyCloud)
            }
        }
    }
}


private fun novelDurationLabel(millis: Long): String {
    val minutes = millis / 60_000
    return when {
        millis in 1L..59999L -> "不足 1 分钟"
        minutes < 60 -> "$minutes 分钟"
        minutes % 60 == 0L -> "${minutes / 60} 小时"
        else -> "${minutes / 60} 小时 ${minutes % 60} 分钟"
    }
}

@Composable
internal fun NovelStatsSheet(
    library: NovelLibraryState, activity: NovelReadingActivity, readable: Map<NovelBookKey, NovelCheckpoint>,
    sourceLabel: (String) -> String, onOpen: (NovelBook) -> Unit, onDismiss: () -> Unit,
) {
    val duration by activity.duration.collectAsState()
    val days by activity.days.collectAsState()
    val today = localToday()
    var mode by rememberSaveable { mutableIntStateOf(0) }
    val ranking = remember(library.chapterProgress, library.bookmarks, library.downloads, mode,
        days.takeIf { mode == 3 }, today, readable.takeIf { mode == 3 }) {
        if (mode == 3) {
            val window = List(7) { today.minusDays(it.toLong()).toString() }
            return@remember readable.values.mapNotNull { point ->
                val history = days[point.book.key.homeResumeKey()] ?: return@mapNotNull null
                val amount = window.sumOf { history[it] ?: 0L }
                if (amount > 0) point.book to amount else null
            }.sortedByDescending { it.second }
        }
        val records = when (mode) {
            0 -> library.chapterProgress.asSequence().map { it.book }
            1 -> library.bookmarks.asSequence().map { it.book }
            else -> library.downloads.asSequence().map { it.book }
        }
        val counts = linkedMapOf<NovelBookKey, Pair<NovelBook, Long>>()
        for (book in records) {
            val key = book.key
            val previous = counts[key]
            counts[key] = (previous?.first ?: book) to ((previous?.second ?: 0L) + 1)
        }
        counts.values.sortedByDescending { it.second }
    }
    val total = remember(ranking) { ranking.sumOf { it.second } }
    val labels = listOf("章节", "书签", "离线", "近 7 天")
    val colors = MaterialTheme.colorScheme
    MotionBottomSheet(onDismissRequest = onDismiss, desktopWidth = 566.dp) { dismiss ->
        val accepts = LocalMotionSheetAcceptsCallbacks.current
        Column(Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.panelHeight)
            .padding(horizontal = 20.dp, vertical = 8.dp)) {
            NovelPanelHeading("阅读统计", "本机轻小说", onClose = dismiss)
            if (library.readUnavailable) {
                EmptyMessage("本机记录暂不可读", "恢复读取后会显示真实的统计数据。")
            } else LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item("duration") {
                    Column(Modifier.fillMaxWidth().background(colors.primary.copy(alpha = .07f), RoundedCornerShape(16.dp))
                        .padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.Schedule, null, Modifier.size(16.dp), tint = colors.primary)
                            Text("阅读器前台时长", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                        }
                        Text(novelDurationLabel(duration),
                            color = colors.onSurface, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("书架" to library.saved.size, "追更" to library.following.size,
                                "有记录" to library.progress.size).forEach { (label, value) ->
                                Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                                    Text(label, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                                    Text("$value 本", style = MaterialTheme.typography.titleMedium)
                                }
                            }
                        }
                    }
                }
                item("categories") {
                    CollectionTabs(labels, mode, { mode = it }, Modifier.fillMaxWidth(), enabled = accepts())
                    val metric = when (mode) {
                        0 -> "有记录的章节"
                        1 -> "段落书签"
                        2 -> "离线章节"
                        else -> "近 7 天"
                    }
                    val value = if (mode == 3) novelDurationLabel(total) else total.toString()
                    Text("$metric · $value", Modifier.padding(top = 12.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleSmall)
                    if (mode == 3) Text("按本机日期统计可续读作品，早期累计时长单独保留。",
                        Modifier.padding(top = 4.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    if (ranking.isEmpty()) Text("暂无记录", Modifier.padding(vertical = 12.dp),
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                items(ranking, key = { it.first.key.homeResumeKey() }) { (book, count) ->
                    val label = when (mode) {
                        1 -> "$count 枚"
                        3 -> novelDurationLabel(count)
                        else -> "$count 章"
                    }
                    Row(Modifier.fillMaxWidth().novelAction("查看${book.title}目录") {
                        if (accepts()) onOpen(book)
                    }.padding(vertical = 4.dp).semantics(mergeDescendants = true) {},
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        NovelCover(book, Modifier.size(36.dp, 54.dp).clip(RoundedCornerShape(6.dp)), miniature = true)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(book.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(sourceLabel(book.sourceId), color = colors.onSurfaceVariant,
                                style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            ManagementProgressTrack(count.toFloat() / total.coerceAtLeast(1L), label, colors.primary,
                                Modifier.fillMaxWidth().height(4.dp), interpolateSteps = false)
                        }
                        Text(label, style = MaterialTheme.typography.labelLarge, color = colors.primary)
                        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
internal fun NovelPanelHeading(
    title: String, subtitle: String = "", busy: Boolean = false, onRefresh: (() -> Unit)? = null, onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, Modifier.semantics { heading() }, color = colors.onSurface, style = MaterialTheme.typography.titleLarge,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onRefresh != null) MotionIconButton(onRefresh, enabled = !busy, modifier = Modifier.size(44.dp), tooltip = "刷新") {
            if (busy) MotionBusyIndicator(Modifier.size(17.dp))
            else Icon(Icons.Outlined.Refresh, "刷新", Modifier.size(20.dp), tint = colors.onSurfaceVariant)
        }
        MotionIconButton(onClose, modifier = Modifier.size(44.dp), tooltip = "关闭$title") {
            Icon(Icons.Outlined.Close, "关闭$title", Modifier.size(20.dp), tint = colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun NovelToolRow(icon: ImageVector, title: String, detail: String, external: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(14.dp))
        .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
        .motionPress(interaction, pressedScale = .986f).padding(horizontal = 6.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).background(colors.primary.copy(alpha = .08f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(20.dp), tint = colors.primary) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (!external) Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
    }
}

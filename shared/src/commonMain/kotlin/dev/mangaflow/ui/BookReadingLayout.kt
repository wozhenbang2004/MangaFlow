package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.data.Manga
import dev.mangaflow.reader.panels.PanelEngine
import dev.mangaflow.storage.LibraryStore
import dev.mangaflow.storage.ReaderPreferences
import dev.mangaflow.storage.ReadingMode
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionSwap
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.MotionTextButton

private enum class BookFormat(val label: String) {
    STRIP("条漫"), SINGLE("单页"), SPREAD("双页")
}

private fun ReaderPreferences.bookFormat() = when {
    mode == ReadingMode.VERTICAL -> BookFormat.STRIP
    doublePage -> BookFormat.SPREAD
    else -> BookFormat.SINGLE
}

/** The reader owns this preference. Keep unrelated page, panel and device settings intact on save. */
@Composable
internal fun BookReadingLayout(work: Manga, library: LibraryStore, backdrop: HazeState, close: () -> Unit) {
    val ready by library.ready.collectAsStateWithLifecycle()
    val defaults by library.preferences.collectAsStateWithLifecycle()
    val saved by library.mangaPreferences.collectAsStateWithLifecycle()
    val current = saved[work.id] ?: defaults
    val colors = MaterialTheme.colorScheme
    MotionBottomSheet(onDismissRequest = close, desktopWidth = 462.dp, backdrop = backdrop,
        containerColor = colors.surface, contentColor = colors.onSurface) { dismiss ->
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("本书排版", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            Text(work.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            if (!ready) {
                Text("正在读取本机设置")
                return@Column
            }
            key(work.id, work.sourceId, current) {
                var format by remember { mutableStateOf(current.bookFormat()) }
                var rtl by remember { mutableStateOf(
                    (if (current.mode == ReadingMode.VERTICAL) current.lastPagedMode else current.mode) == ReadingMode.RIGHT_TO_LEFT
                ) }
                var trim by remember { mutableStateOf(current.trimPageMargins) }
                var cover by remember { mutableStateOf(current.coverAlone) }
                var gap by remember { mutableStateOf(current.pageGap) }
                val pages = format != BookFormat.STRIP
                MotionSwap(format, Modifier.fillMaxWidth(), scaleContent = false) { choice ->
                    Row(Modifier.fillMaxWidth().height(104.dp).clip(RoundedCornerShape(18.dp))
                        .background(colors.surfaceContainerLow).padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically) {
                        val paper = Modifier.width(if (choice == BookFormat.STRIP) 86.dp else 56.dp)
                            .fillMaxHeight().clip(RoundedCornerShape(5.dp)).background(colors.primaryContainer)
                        if (choice == BookFormat.STRIP) Column(paper.padding(6.dp),
                            verticalArrangement = Arrangement.spacedBy(if (gap) 6.dp else 1.dp)) {
                            repeat(3) { Spacer(Modifier.fillMaxWidth().weight(1f)
                                .background(colors.onPrimaryContainer.copy(alpha = .18f), RoundedCornerShape(3.dp))) }
                        } else {
                            val spread = choice == BookFormat.SPREAD
                            repeat(if (spread) 2 else 1) { index ->
                                Box(paper, contentAlignment = Alignment.Center) {
                                    Text(if (spread && rtl) (2 - index).toString() else (1 + index).toString(),
                                        style = MaterialTheme.typography.titleMedium, color = colors.onPrimaryContainer)
                                }
                            }
                        }
                    }
                }
                MotionTabs(format.ordinal, BookFormat.entries.map { it.label }, { format = BookFormat.entries[it] },
                    Modifier.fillMaxWidth(), treatment = MotionTabTreatment.Soft, controlHeight = 48.dp)
                if (pages) MotionTabs(if (rtl) 1 else 0, listOf("从左往右", "从右往左"), { rtl = it == 1 },
                    Modifier.fillMaxWidth(), treatment = MotionTabTreatment.Underline, controlHeight = 48.dp)
                val pair = when (format) {
                    BookFormat.STRIP -> listOf("连续", "留页间距") to gap
                    BookFormat.SINGLE -> listOf("保留原边", "智能裁边") to trim
                    BookFormat.SPREAD -> listOf("首页配对", "封面独显") to cover
                }
                MotionTabs(if (pair.second) 1 else 0, pair.first, { index ->
                    when (format) {
                        BookFormat.STRIP -> gap = index == 1
                        BookFormat.SINGLE -> trim = index == 1
                        BookFormat.SPREAD -> cover = index == 1
                    }
                }, Modifier.fillMaxWidth(), treatment = MotionTabTreatment.Soft, controlHeight = 48.dp)
                if (format == BookFormat.SINGLE && trim) Text("识别对称黑白边缘，手动缩放时可查看完整原图",
                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                if (current.panelEngine != PanelEngine.OFF) Text("保存整页排版会退出本书的分镜阅读",
                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically) {
                    MotionTextButton(onClick = dismiss) { Text("取消") }
                    Spacer(Modifier.width(12.dp))
                    MotionButton(onClick = {
                        val latest = library.mangaPreferences.value[work.id] ?: library.preferences.value
                        if (library.ready.value && latest == current) {
                            val direction = if (rtl) ReadingMode.RIGHT_TO_LEFT else ReadingMode.LEFT_TO_RIGHT
                            library.updateMangaPreferences(work.id, latest.copy(
                                mode = if (pages) direction else ReadingMode.VERTICAL,
                                lastPagedMode = if (pages) direction else latest.mode.takeUnless { it == ReadingMode.VERTICAL }
                                    ?: latest.lastPagedMode,
                                doublePage = if (pages) format == BookFormat.SPREAD else latest.doublePage,
                                trimPageMargins = trim, pageGap = gap, coverAlone = cover,
                                panelEngine = PanelEngine.OFF))
                            dismiss()
                        }
                    }, modifier = Modifier.heightIn(min = 48.dp)) { Text("仅用于本书") }
                }
            }
        }
    }
}

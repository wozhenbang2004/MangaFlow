package dev.mangaflow.anime.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.anime.AnimeLibraryEntry
import dev.mangaflow.anime.AnimeController
import dev.mangaflow.anime.AnimeScreenState
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.LocalMotionSheetAcceptsCallbacks
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton

/** RecentReadingSheet's compact, task-first list; navigation waits for the shared sheet's exit. */
@Composable
internal fun AnimeRecentWatchingSheet(
    state: AnimeScreenState,
    controller: AnimeController,
    backdrop: HazeState,
    onDismiss: () -> Unit,
    onChoose: (AnimeLibraryEntry, String?) -> Unit,
    onOpenHistory: () -> Unit,
    continuationLabel: (AnimeLibraryEntry) -> String,
) {
    val entries = state.library
    val unavailable = state.libraryReadUnavailable
    val scroll = rememberLazyListState()
    val recent = remember(entries, unavailable) {
        if (unavailable) emptyList() else entries.filter { it.resume?.belongsToWatchHistory(it.subject.id) == true }
            .sortedByDescending { it.resume?.updatedAt }
    }
    val queue = if (remember(recent) { recent.any { it.resume?.localDownloadId != null } }) rememberAnimeHistoryQueue(controller)
        else AnimeHistoryQueue()
    MotionBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.background,
        backdrop = backdrop, desktopWidth = if (recent.size > 1) 900.dp else 560.dp) { dismiss ->
        val acceptsCallbacks = LocalMotionSheetAcceptsCallbacks.current
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("最近观看", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            if (!unavailable && recent.isNotEmpty()) Text("${recent.size} 部", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            MotionIconButton(onClick = dismiss, modifier = Modifier.size(44.dp), tooltip = "关闭最近观看") {
                Icon(Icons.Outlined.Close, "关闭最近观看", Modifier.size(18.dp))
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max = 480.dp).weight(1f, fill = false)) {
            val desktop = platformKind == PlatformKind.DESKTOP
            val columns = if (recent.size > 1 && maxWidth >= 700.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) 2 else 1
            val rowWidth = ((maxWidth - 24.dp - 16.dp * (columns - 1)) / columns).coerceAtLeast(0.dp)
            var lastColumns by rememberSaveable { mutableIntStateOf(columns) }
            val rows = remember(recent, columns) { recent.chunked(columns) }
            val artwork = rememberDiscoveryArtwork(!unavailable, scroll)
            val anchor = remember(columns) {
                if (lastColumns == columns) null
                else (scroll.firstVisibleItemIndex * lastColumns) to scroll.firstVisibleItemScrollOffset
            }
            LaunchedEffect(columns) {
                if (anchor != null && rows.isNotEmpty()) {
                    scroll.requestScrollToItem((anchor.first / columns).coerceAtMost(rows.lastIndex), anchor.second)
                }
                lastColumns = columns
            }
            LazyColumn(Modifier.fillMaxWidth(), state = scroll,
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (unavailable) item(key = "unavailable") {
                    AnimeMessage("观看记录暂时无法读取", "本地记录已保留。")
                } else if (recent.isEmpty()) item(key = "empty") {
                    AnimeMessage("还没有观看记录", "打开一部番剧后，随时可以从这里接着看。")
                }
                items(rows, key = { it.first().subject.id }) { row ->
                    val loadArtwork = artwork.shows(row.first().subject.id)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        row.forEach { entry -> key(entry.subject.id) {
                            val progress = entry.resume
                            val generation = progress?.let { queue.generation(entry.subject.id, it) }
                            AnimeLibraryWorkRow(entry, continuationLabel(entry), modifier = Modifier.weight(1f), rowWidth = rowWidth,
                                loadArtwork = loadArtwork,
                                historySource = progress?.let { queue.source(entry.subject.id, it, state) },
                                onOpen = {
                                    if (acceptsCallbacks()) {
                                        onChoose(entry, generation)
                                        dismiss()
                                    }
                                })
                        } }
                        if (row.size < columns) Spacer(Modifier.weight(1f))
                    }
                }
            }
            if (desktop) Box(Modifier.matchParentSize()) {
                DesktopVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.End) {
            MotionTextButton(onClick = {
                if (acceptsCallbacks()) {
                    onOpenHistory()
                    dismiss()
                }
            }, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.Outlined.History, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("全部观看历史")
            }
        }
    }
}

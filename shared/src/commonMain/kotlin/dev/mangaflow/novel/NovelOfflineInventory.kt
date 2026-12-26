package dev.mangaflow.novel

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.searchMatchText
import dev.mangaflow.ui.storageBytes
import kotlinx.coroutines.flow.collect

internal class NovelOfflineInventory(
    val chapters: Map<String, Long>,
    val imports: List<LocalNovelCopy>?,
    val error: String?,
    val refresh: () -> Unit,
    val refreshChapters: () -> Unit,
)

internal fun List<NovelDownload>.measuredBytes(sizes: Map<String, Long>): Long? {
    var total = 0L
    for (entry in this) total += sizes[entry.generation] ?: return null
    return total
}

@Composable
internal fun rememberNovelOfflineInventory(
    entries: List<NovelDownload>, active: Boolean, importRevision: Int,
): NovelOfflineInventory {
    val context = LocalMangaContext.current
    var revision by remember(context) { mutableIntStateOf(0) }
    var importRetry by remember(context) { mutableIntStateOf(0) }
    var measuredImports by remember(context) { mutableIntStateOf(-1) }
    var sizes by remember(context, revision) { mutableStateOf(emptyMap<String, Long>()) }
    var copies by remember(context) { mutableStateOf<List<LocalNovelCopy>?>(null) }
    var chapterFailed by remember(context) { mutableStateOf(false) }
    var importFailed by remember(context) { mutableStateOf(false) }
    val latest by rememberUpdatedState(entries)
    LaunchedEffect(context, revision, active) {
        if (!active) return@LaunchedEffect
        // A busy queue may publish faster than a large library can be scanned.
        // Finish the snapshot once and measure only new generations next time.
        snapshotFlow { latest }.collect { current ->
            novelResult { novelChapterBytes(context, current, sizes) }.onSuccess {
                sizes = it
                chapterFailed = false
            }.onFailure { chapterFailed = true }
        }
    }
    LaunchedEffect(context, importRetry, importRevision, active) {
        if (!active || measuredImports == importRevision) return@LaunchedEffect
        novelResult { LocalNovelSource(context).copies() }.onSuccess {
            copies = it
            measuredImports = importRevision
            importFailed = false
        }.onFailure { importFailed = true }
    }
    val error = when {
        chapterFailed && importFailed -> "部分离线文件信息暂不可用"
        chapterFailed -> "章节占用暂不可用"
        importFailed -> "本地导入清单暂不可用"
        else -> null
    }
    return NovelOfflineInventory(sizes, copies, error, refresh = {
        if (chapterFailed) revision++
        if (importFailed) importRetry++
    }, refreshChapters = { revision++ })
}

// Kept apart from download actions even when the same title is available online.
// The original file in a user's document picker is never a cleanup target.
internal fun LazyListScope.novelImportRows(
    copies: List<LocalNovelCopy>,
    expanded: Boolean,
    compact: Boolean,
    highlight: String,
    positions: Map<NovelBookKey, NovelCheckpoint>,
    shelf: Map<String, NovelBook>,
    onRestoreShelf: ((NovelBook) -> Unit)?,
    onRepairLocal: ((String) -> Unit)?,
    toggle: () -> Unit,
    onOpenBook: (NovelBook) -> Unit,
    onResume: (NovelCheckpoint) -> Unit,
) {
    if (copies.isEmpty()) return
    item("imports", contentType = "imports") {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .novelAction(if (expanded) "收起本地导入" else "展开本地导入", toggle)
            .semantics {
                heading()
                stateDescription = if (expanded) "已展开" else "已收起"
            }.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            val size = storageBytes(remember(copies) { copies.sumOf { it.bytes } })
            Column(Modifier.weight(1f)) {
                Text("本地导入 · ${copies.size} 本", style = MaterialTheme.typography.titleSmall)
                if (compact) Text(size, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            if (!compact) Text(size, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
    if (!expanded) return
    items(copies, key = { "import/" + it.id }, contentType = { "import" }) { copy ->
        val book = copy.book
        val point = book?.let { positions[it.key] }
        val title = book?.title ?: shelf[copy.id]?.title ?: "导入记录异常 · ${copy.id.take(8)}"
        val colors = MaterialTheme.colorScheme
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val open = if (book != null) Modifier.novelAction("打开本地作品目录") { onOpenBook(book) } else Modifier
            Row(Modifier.weight(1f).heightIn(min = 52.dp).then(open).padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!compact && book != null) {
                    NovelCover(book, Modifier.size(38.dp, 57.dp).mangaCoverCard(6.dp, 2.dp), miniature = true)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(searchMatchText(title, highlight, colors.primary),
                        style = MaterialTheme.typography.bodyMedium, color = if (book == null) colors.error else colors.onSurface,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull("请重选原件恢复".takeIf { book == null }, copy.format,
                        copy.chapters?.let { "$it 章" }, storageBytes(copy.bytes), book?.author?.takeIf { it.isNotBlank() },
                        point?.let { novelChapterLocation(it.chapter, it.blockIndex) }).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (book == null) {
                MotionIconButton(onClick = { onRepairLocal?.invoke(copy.id) }, enabled = onRepairLocal != null,
                    modifier = Modifier.size(44.dp), tooltip = "选择原件恢复") {
                    Icon(Icons.Outlined.FileOpen, "选择原件恢复$title", Modifier.size(19.dp))
                }
            } else if (copy.id !in shelf) {
                MotionIconButton(onClick = { onRestoreShelf?.invoke(book) }, enabled = onRestoreShelf != null,
                    modifier = Modifier.size(44.dp), tooltip = "加入书架") {
                    Icon(Icons.Outlined.BookmarkAdd, "将${book.title}加入书架", Modifier.size(19.dp))
                }
            }
            if (point != null) MotionIconButton(onClick = { onResume(point) }, modifier = Modifier.size(44.dp),
                tooltip = "继续阅读") {
                Icon(Icons.AutoMirrored.Outlined.MenuBook, "继续阅读${point.book.title}", Modifier.size(19.dp))
            }
        }
    }
}

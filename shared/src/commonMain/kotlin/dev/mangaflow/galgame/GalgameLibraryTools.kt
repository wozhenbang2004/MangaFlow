package dev.mangaflow.galgame

import dev.mangaflow.ui.motion.MotionCheckOption
import dev.mangaflow.ui.MangaFormField
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.PlatformNotices
import dev.mangaflow.ui.platform.releasePickedDocuments
import dev.mangaflow.ui.platform.rememberOpenDocumentPicker
import dev.mangaflow.ui.platform.rememberTextDocumentSaver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal enum class GalLibraryVisibility(val title: String) {
    VISIBLE("显示中的游戏"), HIDDEN("隐藏的游戏"), ALL("全部游戏"),
}

internal enum class GalLibrarySort(val title: String) {
    DEFAULT("默认顺序"), TITLE("作品名"), RECENT("最近打开"), ADDED("最近入库"), TIME("游玩时长"), SCORE("我的评分"),
}

/** A hand-off to an external app has its own timeline. It never counts as a confirmed opening. */
internal enum class GalRecentScope(val title: String) {
    ALL("最近活动"), OPENED("已打开"), REQUESTS("启动请求"),
}

internal fun GalGame.activityAt(scope: GalRecentScope): Long {
    val request = if (requestedRunner != null) lastRequestAt else 0L
    return when (scope) {
        GalRecentScope.OPENED -> lastOpenedAt
        GalRecentScope.REQUESTS -> request
        GalRecentScope.ALL -> maxOf(lastOpenedAt, request)
    }
}

internal fun GalGame.showsRequest(scope: GalRecentScope): Boolean =
    requestedRunner != null && lastRequestAt > 0L &&
        (scope == GalRecentScope.REQUESTS || scope == GalRecentScope.ALL && lastRequestAt > lastOpenedAt)

internal data class GalLibraryFilter(
    val visibility: GalLibraryVisibility = GalLibraryVisibility.VISIBLE,
    val status: GalPlayStatus? = null,
    val tag: String? = null,
    val engine: GalEngine? = null,
    val sort: GalLibrarySort = GalLibrarySort.DEFAULT,
)

private val galLibrarySearchSpace = Regex("\\s+")
private val galTagSeparators = Regex("[,，、;；\\n]")

private fun GalGame.matchesLibraryFilter(view: GalView, filter: GalLibraryFilter): Boolean {
    val inView = when (view) {
        GalView.FAVORITES -> favorite
        GalView.RECENT -> activityAt(GalRecentScope.ALL) > 0L
        GalView.DISCOVER -> false
        else -> true
    }
    val visible = when (filter.visibility) {
        GalLibraryVisibility.VISIBLE -> !hidden
        GalLibraryVisibility.HIDDEN -> hidden
        GalLibraryVisibility.ALL -> true
    }
    return inView && visible && (filter.status == null || playStatus == filter.status) &&
        (currentGalDownloadPlatform != GalDownloadPlatform.ANDROID || filter.engine == null || engine == filter.engine) &&
        (filter.tag == null || customTags.any { it.equals(filter.tag, ignoreCase = true) })
}

/** Empty-state recovery only needs the first match, never a second sorted library. */
internal fun List<GalGame>.hasGalLibraryMatch(query: String, view: GalView, filter: GalLibraryFilter? = null): Boolean {
    val terms = galSearchTerms(query)
    return any { (filter == null || it.matchesLibraryFilter(view, filter)) && it.matchesLibraryTerms(terms) }
}

internal fun galLibraryResults(
    items: List<GalGame>,
    view: GalView,
    query: String,
    filter: GalLibraryFilter,
    recentOrder: GalRecentScope = GalRecentScope.ALL,
): List<GalGame> {
    if (view == GalView.DISCOVER) return emptyList()
    val terms = galSearchTerms(query)
    val matched = items.filter { it.matchesLibraryFilter(view, filter) && it.matchesLibraryTerms(terms) }
    if (matched.size < 2) return matched
    val names = matched.associate { it.id to it.title.lowercase() }
    val byName = compareBy<GalGame> { names.getValue(it.id) }
    val ordering = when (filter.sort) {
        GalLibrarySort.TITLE -> byName
        GalLibrarySort.RECENT -> compareByDescending<GalGame> { it.lastOpenedAt }
        GalLibrarySort.ADDED -> compareByDescending<GalGame> { it.addedAt }
        GalLibrarySort.TIME -> compareByDescending<GalGame> { it.playtimeMillis }
        GalLibrarySort.SCORE -> compareByDescending<GalGame> { it.personalScore ?: 0 }
        GalLibrarySort.DEFAULT -> when (view) {
            GalView.STAGE -> compareByDescending<GalGame> { it.lastOpenedAt }.thenByDescending { it.addedAt }
            GalView.RECENT -> compareByDescending<GalGame> { it.activityAt(recentOrder) }
            else -> byName.thenByDescending { it.folderUri != null ||
                it.androidPackageName != null || it.pspDocumentUri != null }
        }
    }
    return matched.sortedWith(ordering.then(byName).thenBy { it.id })
}

private fun galSearchTerms(query: String) = if (query.isBlank()) emptyList()
    else query.trim().split(galLibrarySearchSpace).filter(String::isNotEmpty).take(12)

/** Preserve the view's sorted order while the search field changes. */
internal fun List<GalGame>.filterGalLibraryQuery(query: String): List<GalGame> {
    if (isEmpty() || query.isBlank()) return this
    val terms = galSearchTerms(query)
    return filter { it.matchesLibraryTerms(terms) }
}

private fun GalGame.matchesLibraryTerms(terms: List<String>): Boolean {
    if (terms.isEmpty()) return true
    val bangumi = bangumiId?.let { "bgm:$it Bangumi:$it" }
    return terms.all { term ->
        title.contains(term, true) || engine.title.contains(term, true) || notes.contains(term, true) ||
            requestedRunner?.title?.contains(term, true) == true || playStatus.title.contains(term, true) ||
            vndbId?.contains(term, true) == true || bangumi?.contains(term, true) == true ||
            onlineSource?.title?.contains(term, true) == true || aliases.any { it.contains(term, true) } ||
            customTags.any { it.contains(term, true) }
    }
}

internal fun galTrackedTime(millis: Long): String {
    val minutes = millis / 60_000L
    return when {
        millis <= 0 -> "0 分钟"
        minutes == 0L -> "不到 1 分钟"
        minutes < 60L -> "$minutes 分钟"
        else -> "${minutes / 60} 小时 ${minutes % 60} 分钟"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalLibraryTools(
    library: GalGameLibrary,
    filter: GalLibraryFilter,
    onFilterChange: (GalLibraryFilter) -> Unit,
    enabled: Boolean = true,
) {
    val games = library.items.orEmpty()
    val tags = remember(games, filter.tag) { (games.flatMap(GalGame::customTags) + listOfNotNull(filter.tag))
        .distinctBy { it.lowercase() }.sortedBy { it.lowercase() } }
    val engines = remember(games, filter.engine) { (games.map(GalGame::engine) + listOfNotNull(filter.engine))
        .distinct().sortedBy(GalEngine::ordinal) }
    val visible = remember(games) { games.filterNot(GalGame::hidden) }
    val totalTime = remember(visible) { visible.fold(0L) { total, game ->
        total + game.playtimeMillis.coerceAtMost(Long.MAX_VALUE - total)
    } }
    Text("${visible.size} 部游戏 · ${visible.count { it.playStatus == GalPlayStatus.PLAYING }} 部游玩中 · " +
        "${visible.count { it.playStatus == GalPlayStatus.COMPLETED }} 部通关", style = MaterialTheme.typography.bodyMedium)
    Text("已记录游玩 ${galTrackedTime(totalTime)}" +
        if (visible.size < games.size) " · ${games.size - visible.size} 部隐藏" else "", style = MaterialTheme.typography.bodySmall)

    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GalLibraryMenu(filter.visibility, GalLibraryVisibility.entries, { it.title }, enabled) {
            onFilterChange(filter.copy(visibility = it))
        }
        GalLibraryMenu(filter.status, listOf<GalPlayStatus?>(null) + GalPlayStatus.entries, { it?.title ?: "所有游玩状态" }, enabled) {
            onFilterChange(filter.copy(status = it))
        }
        GalLibraryMenu(filter.tag, listOf<String?>(null) + tags, { it ?: "所有标签" }, enabled) {
            onFilterChange(filter.copy(tag = it))
        }
        if (currentGalDownloadPlatform == GalDownloadPlatform.ANDROID && engines.any { it != GalEngine.UNKNOWN }) {
            GalLibraryMenu(filter.engine, listOf<GalEngine?>(null) + engines, { it?.title ?: "所有引擎" }, enabled) {
                onFilterChange(filter.copy(engine = it))
            }
        }
        GalLibraryMenu(filter.sort, GalLibrarySort.entries, { "排序 · ${it.title}" }, enabled) {
            onFilterChange(filter.copy(sort = it))
        }
        if (filter != GalLibraryFilter()) MotionTextButton(onClick = { onFilterChange(GalLibraryFilter()) }, enabled = enabled) {
            Text("重置筛选")
        }
    }
    GalLibraryTransferTools(library, enabled && library.loaded && !library.unreadable)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GalLibraryTransferTools(library: GalGameLibrary, enabled: Boolean) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val writer = rememberTextDocumentSaver { result ->
        busy = false
        if (result.saved) PlatformNotices.show("游戏库已导出。")
        else result.error?.let(PlatformNotices::show)
    }
    val reader = rememberOpenDocumentPicker { uri ->
        if (uri == null) return@rememberOpenDocumentPicker
        if (busy) {
            releasePickedDocuments(listOf(uri))
            return@rememberOpenDocumentPicker
        }
        busy = true
        scope.launch {
            try {
                val result = library.importLibrary(uri)
                PlatformNotices.show("新增 ${result.added} 部游戏，保留 ${result.kept} 条已有记录。")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                PlatformNotices.show(failure.message?.take(160) ?: "无法导入游戏库备份。")
            } finally {
                releasePickedDocuments(listOf(uri))
                busy = false
            }
        }
    }
    Spacer(Modifier.height(6.dp))
    Text("游戏库备份", style = MaterialTheme.typography.titleSmall)
    Text("迁移收藏、状态、标签、备注和游玩记录。游戏目录和存档可在新设备重新关联。",
        style = MaterialTheme.typography.bodySmall)
    var showFormats by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MotionTextButton(onClick = { reader.launch(arrayOf("application/json", "text/csv", "application/octet-stream")) },
            enabled = enabled && !busy) {
            Text("导入游戏库")
        }
        MotionTextButton(onClick = {
            busy = true
            scope.launch {
                try {
                    writer.launch("Kayo-Galgame-Library.json", library.exportLibraryJson())
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    busy = false
                    PlatformNotices.show(failure.message?.take(160) ?: "无法导出游戏库备份。")
                }
            }
        }, enabled = enabled && !busy) { Text("导出 JSON") }
        MotionTextButton(onClick = { showFormats = !showFormats }) { Text(if (showFormats) "收起格式" else "支持格式") }
    }
    if (showFormats) {
        Text("漫流备份 · JSON\nPotatoVN · 解压后选择 data.galgames.json\n" +
            "Vnite · gameDocs.json\nPlaynite · 导出到 LunaBox 的 JSON\nLunaBox · 旧版备份中的 games.csv",
            style = MaterialTheme.typography.bodySmall)
    }
}

// Belongs to one detail visit. A change of workspace may dispose the fields while an
// edit is in progress. Neither the form nor its notes go through a saved-state registry.
internal class GalRecordState {
    var draft by mutableStateOf<GalRecordDraft?>(null)
    val changed get() = draft?.changed == true
    val saving get() = draft?.saving == true
}

internal class GalRecordDraft(private val original: GalGame) {
    val gameId = original.id
    var status by mutableStateOf(original.playStatus)
    var tags by mutableStateOf(original.customTags.joinToString("，"))
    var notes by mutableStateOf(original.notes)
    var score by mutableStateOf(original.personalScore)
    var hidden by mutableStateOf(original.hidden)
    var locks by mutableStateOf(original.lockedMetadata)
    var saving by mutableStateOf(false)
    val normalizedTags by derivedStateOf { normalizedGalTags(tags.split(galTagSeparators)) }
    val changed by derivedStateOf {
        status != original.playStatus || normalizedTags != original.customTags || notes != original.notes ||
            score != original.personalScore || hidden != original.hidden || locks != original.lockedMetadata
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalLibraryRecordControls(
    game: GalGame, library: GalGameLibrary, record: GalRecordState, enabled: Boolean = true,
) {
    val scope = rememberCoroutineScope()
    val form = record.draft
    val allowed = enabled && !record.saving && (form == null || form.gameId == game.id)
    val changed = record.changed
    var discard by remember(game.id) { mutableStateOf(false) }
    if (discard) GalDiscardChanges("游玩记录", onCancel = { discard = false }, onDiscard = {
        discard = false
        record.draft = null
    })
    Spacer(Modifier.height(6.dp))
    MotionTextButton(onClick = {
        if (changed) discard = true else record.draft = if (form == null) GalRecordDraft(game) else null
    }, enabled = allowed) {
        Text(if (form != null) "收起游玩记录" else "游玩记录 · ${game.playStatus.title}" +
            (game.personalScore?.let { " · $it/10" } ?: "") + if (game.hidden) " · 已隐藏" else "")
    }
    if (form == null || form.gameId != game.id) return
    with(form) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            GalLibraryMenu(status, GalPlayStatus.entries, { "状态 · ${it.title}" }, allowed) { status = it }
            GalLibraryMenu(score, listOf<Int?>(null) + (1..10).toList(), { it?.let { value -> "评分 · $value/10" } ?: "未评分" }, allowed) {
                score = it
            }
            MotionCheckOption("隐藏此游戏", hidden, allowed) { hidden = it }
        }
        MangaFormField(tags, { tags = it.take(1_300) }, label = { Text("标签，用逗号分隔") }, enabled = allowed,
            singleLine = true, modifier = Modifier.fillMaxWidth())
        MangaFormField(notes, { notes = it.take(GAL_MAX_NOTES_LENGTH) }, label = { Text("游玩备注") }, enabled = allowed,
            minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth())
        Text("自动补资料时保留", style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GalMetadataField.entries.forEach { field ->
                MotionCheckOption(field.title, field in locks, allowed) { lock ->
                    locks = if (lock) locks + field else locks - field
                }
            }
        }
        MotionButton(onClick = {
            scope.launch {
                if (saving || record.draft !== form) return@launch
                saving = true
                try {
                    library.updatePlayRecord(game.id, status, normalizedTags, notes, score, hidden, locks)
                    if (record.draft === form) record.draft = null
                    PlatformNotices.show("游玩记录已保存。")
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    PlatformNotices.show(failure.message?.take(160) ?: "无法保存游玩记录。")
                } finally {
                    saving = false
                }
            }
        }, enabled = allowed && changed) { Text("保存游玩记录") }
    }
}

@Composable
private fun <T> GalLibraryMenu(selected: T, options: List<T>, label: (T) -> String, enabled: Boolean, onSelect: (T) -> Unit) {
    GalChoiceMenu(label(selected), enabled = enabled) {
        for (option in options) add(ActionMenuEntry(label(option), selected = option == selected) { onSelect(option) })
    }
}

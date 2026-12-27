package dev.mangaflow.anime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import dev.mangaflow.enhancement.VideoEnhancementVersion
import dev.mangaflow.enhancement.EnhancementTaskPhase
import dev.mangaflow.enhancement.FrameMode
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.anime.*
import dev.mangaflow.anime.downloads.*
import dev.mangaflow.anime.sources.isRetiredAnimeSource
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.*
import dev.mangaflow.ui.motion.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val AnimeDownloadEntry.canReplaceSource: Boolean
    get() = status == AnimeDownloadStatus.FAILED ||
        status == AnimeDownloadStatus.PAUSED && isRetiredAnimeSource(sourceId)

internal sealed interface AnimeDownloadSelection {
    class Local(val queue: LocalAnimeQueue, val episode: AnimeEpisode, val visit: LocalVideoVisit,
        val fromStart: Boolean) : AnimeDownloadSelection

    data class Play(
        val downloadId: String,
        val completedGeneration: String,
        val versionId: String? = null,
        val originalOnly: Boolean = false,
    ) : AnimeDownloadSelection

    data class Sources(val failed: AnimeDownloadEntry, val visit: Pair<Long, Long>) : AnimeDownloadSelection {
        fun current(controller: AnimeController): Boolean =
            controller.relatedSourceVisit == visit && failed.taskGeneration != null &&
                controller.downloads.state.value.entries.any {
                    it.id == failed.id && it.taskGeneration == failed.taskGeneration &&
                        it.status == failed.status && it.canReplaceSource && it.represents(failed.episode)
                }
    }
}

private enum class AnimeDownloadFilter(val title: String) {
    ALL("全部"), UNFINISHED("未完成"), SAVED("已下载"), FAILED("失败"), PAUSED("已暂停");

    fun includes(status: AnimeDownloadStatus) = when (this) {
        ALL -> true
        UNFINISHED -> status != AnimeDownloadStatus.COMPLETED
        SAVED -> status == AnimeDownloadStatus.COMPLETED
        FAILED -> status == AnimeDownloadStatus.FAILED
        PAUSED -> status == AnimeDownloadStatus.PAUSED
    }
}

private data class AnimeDownloadListItem(
    val id: String, val subject: AnimeSubject, val status: AnimeDownloadStatus, val generation: String?,
    val savedBytes: Long, val canRecheck: Boolean,
) {
    fun owns(entry: AnimeDownloadEntry) =
        id == entry.id && status == entry.status && generation == entry.taskGeneration
}

// A transfer sample or a new status does not change the local search index.
private data class AnimeDownloadLookup(
    val id: String, val subject: AnimeSubject, val episode: AnimeEpisode,
    val source: String, val edition: String,
)

private class AnimeDownloadActions(entries: List<AnimeDownloadEntry>, selectedWork: String?, filtered: Boolean) {
    val scope = when {
        filtered -> "查找结果 · ${entries.size} 集"
        selectedWork == null -> "当前分类 · ${entries.size} 集"
        else -> entries.firstOrNull()?.subject?.title
    }
    val running = entries.filter { it.status == AnimeDownloadStatus.QUEUED ||
        it.status == AnimeDownloadStatus.DOWNLOADING || it.status == AnimeDownloadStatus.WAITING }
    val paused = entries.filter { it.status == AnimeDownloadStatus.PAUSED && !isRetiredAnimeSource(it.sourceId) }
    val failed = entries.filter { it.status == AnimeDownloadStatus.FAILED && !isRetiredAnimeSource(it.sourceId) }
    val saved = entries.filter { it.status == AnimeDownloadStatus.COMPLETED && it.completedGeneration != null }
}

private data class AnimeSavedEnhancementTarget(val id: String, val generation: String)

@Composable
internal fun AnimeDownloadsPanel(visible: Boolean, controller: AnimeController, state: AnimeScreenState,
    backdrop: HazeState, onDismiss: () -> Unit, onPlay: (AnimeDownloadSelection) -> Unit) {
    var pendingPlayback by remember { mutableStateOf<AnimeDownloadSelection?>(null) }
    LaunchedEffect(visible) { if (visible) pendingPlayback = null }
    MotionDialog(visible, onDismissRequest = onDismiss, maximumWidth = animePanelWidth(940.dp, 640.dp), properties = animePanelDialogProperties, onClosed = {
        val request = pendingPlayback
        pendingPlayback = null
        if (request != null) onPlay(request)
    }) {
        AnimePanelSurface(backdrop) {
            Column(Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.panelHeight)) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 6.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("离线下载", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    MotionIconButton(onClick = onDismiss, modifier = Modifier.size(44.dp), tooltip = "关闭离线下载") {
                        Icon(Icons.Outlined.Close, "关闭", Modifier.size(20.dp))
                    }
                }
                AnimeDownloadsContent(controller, state, backdrop,
                    onPlay = { pendingPlayback = it; onDismiss() }, modifier = Modifier.weight(1f, fill = false))
            }
        }
    }
}

/** Shared by library and player settings, keeping actions in the panel that owns the task. */
@Composable
internal fun AnimeDownloadsContent(controller: AnimeController, screen: AnimeScreenState, backdrop: HazeState,
    onPlay: (AnimeDownloadSelection) -> Unit, modifier: Modifier = Modifier,
    initialSavedDownload: AnimeDownloadEnqueueResult.AlreadySaved? = null) {
    // Keep a targeted download handoff on the exact saved version. iOS document
    // picks are temporary copies and are not retained as local video capabilities.
    if (platformKind == PlatformKind.IOS || initialSavedDownload != null) {
        AnimeDownloadQueue(controller, screen, backdrop, onPlay, modifier, initialSavedDownload)
        return
    }
    var tab by rememberSaveable { mutableIntStateOf(if (screen.detail?.isLocalVideo == true) 1 else 0) }
    val pages = rememberSaveableStateHolder()
    Column(modifier.fillMaxWidth()) {
        MotionTabs(tab, listOf("下载任务", "本机视频"), onSelect = { tab = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
            compact = true, controlHeight = 46.dp, treatment = MotionTabTreatment.Soft,
            foreground = MaterialTheme.colorScheme.primary, indicator = MaterialTheme.colorScheme.primary.copy(alpha = .11f))
        pages.SaveableStateProvider(tab) {
            if (tab == 1) AnimeLocalVideosPane(controller, screen, backdrop, onPlay, Modifier.weight(1f, fill = false))
            else AnimeDownloadQueue(controller, screen, backdrop, onPlay, Modifier.weight(1f, fill = false), null)
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun AnimeDownloadQueue(controller: AnimeController, screen: AnimeScreenState, backdrop: HazeState,
    onPlay: (AnimeDownloadSelection) -> Unit, modifier: Modifier,
    initialSavedDownload: AnimeDownloadEnqueueResult.AlreadySaved?) {
    val queue = controller.downloads.state.collectAsStateWithLifecycle()
    val enhancement by controller.enhancements.state.collectAsStateWithLifecycle()
    var filterIndex by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    val searching = query != null
    val filter = if (searching) AnimeDownloadFilter.ALL
        else AnimeDownloadFilter.entries.getOrNull(filterIndex) ?: AnimeDownloadFilter.ALL
    var selectedSubjectId by rememberSaveable { mutableStateOf<String?>(null) }
    var largestFirst by rememberSaveable { mutableStateOf(false) }
    val orderBySize = largestFirst && filter == AnimeDownloadFilter.SAVED
    val checks = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var checkedItem by remember { mutableStateOf<AnimeDownloadListItem?>(null) }
    var checkedScope by remember { mutableStateOf("") }
    var checkResult by remember { mutableStateOf<String?>(null) }
    var available by remember { mutableStateOf<Long?>(null) }
    var collapsedSubjects by rememberSaveable { mutableStateOf(listOf<String>()) }
    var removing by remember { mutableStateOf<AnimeDownloadEntry?>(null) }
    var enhancementTarget by remember { mutableStateOf<AnimeSavedEnhancementTarget?>(null) }
    var actionsOpen by remember { mutableStateOf(false) }
    var actionsPresent by remember { mutableStateOf(false) }
    var menuTargets by remember { mutableStateOf<AnimeDownloadActions?>(null) }
    val positions = rememberSaveableStateHolder()
    // Byte samples only invalidate live rows. The store already publishes newest first.
    val entriesById by remember(queue) {
        derivedStateOf { queue.value.entries.associateBy(AnimeDownloadEntry::id) }
    }
    val directory by remember(queue) {
        derivedStateOf(structuralEqualityPolicy()) {
            queue.value.entries.map {
                AnimeDownloadListItem(it.id, it.subject, it.status, it.taskGeneration,
                    if (it.status == AnimeDownloadStatus.COMPLETED) it.downloadedBytes.coerceAtLeast(0L) else 0L,
                    it.canRecheck)
            }
        }
    }
    val readIssue by remember(queue) { derivedStateOf(structuralEqualityPolicy()) { queue.value.readIssue } }
    val notice by remember(queue) { derivedStateOf(structuralEqualityPolicy()) { queue.value.notice } }
    val loading by remember(queue) { derivedStateOf(structuralEqualityPolicy()) { queue.value.loading } }
    var exactSavedReceipt by remember(initialSavedDownload) { mutableStateOf(initialSavedDownload) }
    val exactSaved = exactSavedReceipt?.let { receipt ->
        entriesById[receipt.id]?.takeIf { it.status == AnimeDownloadStatus.COMPLETED &&
            it.completedGeneration == receipt.completedGeneration }
    }
    val savedViewKey = exactSavedReceipt?.let { "saved:${it.id}:${it.completedGeneration}" }
    val removal = removing
    val finder = remember { DesktopSearchFocus() }
    val searchField = remember { FocusRequester() }
    val findButton = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    var pendingFocus by remember { mutableStateOf(false) }
    val canFind = !actionsOpen && !actionsPresent && removal == null && enhancementTarget == null &&
        exactSavedReceipt == null
    fun startSearch() {
        if (!canFind) return
        if (!searching) query = ""
        pendingFocus = true
    }
    fun finishSearch() {
        keyboard?.hide()
        focus.clearFocus()
        query = null
        pendingFocus = platformKind == PlatformKind.DESKTOP
    }
    LaunchedEffect(pendingFocus, searching, canFind) {
        if (pendingFocus && canFind) {
            withFrameNanos { }
            val target = if (searching) searchField else findButton
            if (target.requestSearchFocus { pendingFocus && (query != null) == searching } &&
                searching && platformKind == PlatformKind.ANDROID) keyboard?.show()
            pendingFocus = false
        }
    }
    fun dismissLayer() {
        when {
            removal != null -> removing = null
            enhancementTarget != null -> enhancementTarget = null
            searching -> finishSearch()
        }
    }
    val layered = removal != null || enhancementTarget != null || searching
    SearchLayerBackHandler(layered && !actionsOpen && !actionsPresent, ::dismissLayer)
    val counts = remember(directory) {
        val totals = directory.groupingBy { it.status }.eachCount()
        val saved = totals[AnimeDownloadStatus.COMPLETED] ?: 0
        listOf(directory.size, directory.size - saved, saved,
            totals[AnimeDownloadStatus.FAILED] ?: 0, totals[AnimeDownloadStatus.PAUSED] ?: 0)
    }
    val terms = remember(query) { readingTerms(query.orEmpty()) }
    val lookup = remember(directory, terms.isNotEmpty(), screen.sourceExtensions, screen.sourceResults) {
        if (terms.isEmpty()) emptyList() else {
            val captured = entriesById
            directory.mapNotNull { item ->
                val entry = captured[item.id]?.takeIf(item::owns) ?: return@mapNotNull null
                AnimeDownloadLookup(item.id, entry.subject, entry.episode,
                    entry.sourceName.ifBlank { animeSourceName(entry.sourceId, screen) }, entry.edition)
            }
        }
    }
    val matches = rememberReadingMatches(lookup, terms, keepPrevious = false) { item ->
        buildString {
            appendLine(item.subject.title)
            appendLine(item.subject.originalTitle.orEmpty())
            item.subject.aliases.forEach { appendLine(it) }
            item.subject.year?.let { appendLine(it.toString()) }
            appendLine(animeEpisodeLabel(item.episode))
            appendLine(item.episode.title)
            appendLine(item.source)
            appendLine(item.edition)
        }
    }
    val rows = remember(directory, filter, terms, matches) {
        when {
            matches == null -> emptyList()
            terms.isNotEmpty() -> {
                val ids = matches.mapTo(mutableSetOf()) { it.id }
                directory.filter { it.id in ids }
            }
            filter == AnimeDownloadFilter.ALL -> directory
            else -> directory.filter { filter.includes(it.status) }
        }
    }
    LaunchedEffect(controller, directory, loading, checking) {
        if (!loading && !checking) available = try { controller.downloads.availableBytes().takeIf { it > 0L } }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { null }
    }
    val downloadGroups = remember(rows, orderBySize) {
        val groups = rows.groupBy { it.subject.id }
        if (!orderBySize) groups else {
            val sizes = groups.mapValues { (_, episodes) -> episodes.sumOf { it.savedBytes } }
            groups.entries.sortedByDescending { sizes.getValue(it.key) }
                .associate { (id, episodes) -> id to episodes.sortedByDescending { it.savedBytes } }
        }
    }
    // Keep a selected work scoped even on rotation or when its last matching task completes.
    val selectedWork = selectedSubjectId.takeIf { exactSaved == null && !searching }
    val shownRows = remember(rows, downloadGroups, selectedWork, savedViewKey, exactSaved != null) {
        when {
            exactSaved != null -> directory.filter { it.id == exactSaved.id }
            savedViewKey != null -> emptyList()
            selectedWork != null -> downloadGroups[selectedWork].orEmpty()
            else -> rows
        }
    }
    // Map equality ignores iteration order when every group has just one file.
    val shownGroups = remember(shownRows, downloadGroups, orderBySize) {
        if (shownRows === rows) downloadGroups else shownRows.groupBy { it.subject.id }
    }
    val savedSize = remember(shownRows) { shownRows.sumOf { it.savedBytes } }
    val checkable = remember(shownRows) {
        shownRows.filter { it.status == AnimeDownloadStatus.COMPLETED || it.canRecheck }
    }
    fun verify(single: AnimeDownloadEntry? = null) {
        if (checking || actionsPresent) return
        val live = entriesById
        val captured = checkable.mapNotNull { shown ->
            if (single == null || shown.owns(single)) live[shown.id]?.takeIf(shown::owns) else null
        }
        if (captured.isEmpty()) return
        checkedItem = single?.let { row -> checkable.singleOrNull { it.owns(row) } }
        checkedScope = when {
            single != null -> "${single.subject.title} · ${animeEpisodeLabel(single.episode)}"
            exactSaved != null -> "${exactSaved.subject.title} · ${animeEpisodeLabel(exactSaved.episode)}"
            else -> listOfNotNull(selectedWork?.let { captured.first().subject.title },
                if (terms.isNotEmpty()) "查找结果" else filter.title, "${captured.size} 集").joinToString(" · ")
        }
        checking = true
        checkResult = null
        checks.launch {
            try { checkResult = controller.downloads.verifyShown(captured) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { checkResult = "检查未完成，请确认存储位置可读后再试。" }
            finally { checking = false }
        }
    }
    val collapsible = remember(shownGroups, filter, selectedWork, searching) {
        if (searching || selectedWork != null || filter == AnimeDownloadFilter.FAILED || filter == AnimeDownloadFilter.PAUSED) emptySet()
        else shownGroups.filterValues { it.size > 1 }.keys
    }
    val folded = remember(collapsedSubjects) { collapsedSubjects.toSet() }
    val inlineCheck = checkedItem?.takeIf { target ->
        shownGroups[target.subject.id]?.any { it.id == target.id && it.generation == target.generation } == true &&
            (target.subject.id !in collapsible || target.subject.id !in folded)
    }
    val versionsByDownload = remember(enhancement.entries) { enhancement.entries.groupBy { it.downloadId } }
    fun showAll() {
        filterIndex = AnimeDownloadFilter.ALL.ordinal
        selectedSubjectId = null
        exactSavedReceipt = null
    }
    Column(modifier.fillMaxWidth().animeLocalFind(!actionsOpen && !actionsPresent, layered, canFind,
        ::startSearch, ::dismissLayer)) {
        val target = enhancementTarget
        if (target != null) {
            val saved = entriesById[target.id]?.takeIf { it.status == AnimeDownloadStatus.COMPLETED &&
                it.completedGeneration == target.generation }
            AnimeSavedEnhancementPane(target, saved, controller, onBack = {
                if (enhancementTarget == target) enhancementTarget = null
            }, onSubmit = { choice ->
                if (enhancementTarget != target) "原下载已变化，请重新选择增强"
                else controller.enhanceDownloadWithChoice(target.id, target.generation, choice).also {
                    if (it == null) enhancementTarget = null
                }
            }, modifier = Modifier.weight(1f, fill = false))
        } else if (removal != null) {
            val current = entriesById[removal.id]
            val unchanged = current != null && current.taskGeneration == removal.taskGeneration && current.status == removal.status
            val playing by controller.downloads.protectedPlayback.collectAsStateWithLifecycle()
            val leased by controller.downloads.leased.collectAsStateWithLifecycle()
            val availableToRemove = unchanged && removal.id !in playing && removal.id !in leased
            val cancel = remember { FocusRequester() }
            LaunchedEffect(removal) {
                if (platformKind == PlatformKind.DESKTOP) cancel.requestSearchFocus { removing === removal }
            }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    AnimePoster(removal.subject, Modifier.width(40.dp).height(58.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(listOfNotNull(removal.subject.title, removal.subject.year?.toString()).joinToString(" · "),
                            style = MaterialTheme.typography.titleSmall)
                        Text(listOfNotNull(animeEpisodeLabel(removal.episode),
                            animeEpisodeSubtitle(removal.episode)).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                        Text(listOf(removal.sourceName.ifBlank { animeSourceName(removal.sourceId, screen) },
                            removal.edition).filter { it.isNotBlank() }.distinct().joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
                val size = removal.downloadedBytes.takeIf { it > 0L && !removal.canRecheck }
                    ?.let { "（${animeDownloadBytes(it)}）" }.orEmpty()
                Text(when {
                    !unchanged -> "下载状态已变化，请返回列表重新选择。"
                    removal.id in playing -> "本集正在播放或打开，请先关闭播放器再移除下载。"
                    removal.id in leased -> "本集文件仍在使用，请关闭播放器或等待处理结束后再移除。"
                    else -> "移除这集的下载任务与本地视频$size。"
                }, style = MaterialTheme.typography.bodyMedium)
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
                    MotionTextButton(onClick = { removing = null },
                        modifier = Modifier.heightIn(min = 48.dp).focusRequester(cancel)) {
                        Text(if (availableToRemove) "取消" else "返回列表")
                    }
                    if (availableToRemove) MotionButton(onClick = { controller.removeShownDownload(removal); removing = null },
                        modifier = Modifier.heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError)) { Text("移除下载") }
                }
            }
        } else {
            if (savedViewKey != null) Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(if (exactSaved != null) "已下载原片" else if (loading) "正在读取原片" else "原下载已变化",
                        style = MaterialTheme.typography.titleSmall)
                    if (exactSaved != null) AnimeQuietLabel("没有重复创建下载。可在本集菜单中手动增强。")
                    else if (!loading) AnimeQuietLabel("请从下载列表重新选择对应版本。")
                }
                MotionTextButton(onClick = ::showAll, modifier = Modifier.heightIn(min = 44.dp)) {
                    Text("查看全部")
                }
            } else Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (searching) {
                    CatalogueKeywordField(query.orEmpty(), { if (canFind && query != null) query = it },
                        "片名、集数、来源或版本", canFind, Modifier.weight(1f),
                        focusRequester = searchField, paneFocus = finder)
                    MotionIconButton(onClick = ::finishSearch, enabled = canFind,
                        modifier = Modifier.size(44.dp), tooltip = "关闭查找") {
                        Icon(Icons.Outlined.Close, "关闭查找", Modifier.size(20.dp))
                    }
                } else {
                    CollectionTabs(AnimeDownloadFilter.entries.map { it.title }, filter.ordinal,
                        { filterIndex = it; selectedSubjectId = null }, Modifier.weight(1f),
                        enabled = !actionsPresent, counts = counts, unit = "集",
                        descriptions = listOf("全部下载", "未完成", "已下载", "下载失败", "已暂停"))
                    MotionIconButton(onClick = ::startSearch, enabled = canFind,
                        modifier = Modifier.size(44.dp).focusRequester(findButton), tooltip = "查找全部下载") {
                        Icon(Icons.Outlined.Search, "查找全部下载", Modifier.size(20.dp))
                    }
                }
                Box {
                    MotionIconButton(onClick = {
                        // Capture only the items under this menu at opening, never later arrivals.
                        val live = entriesById
                        menuTargets = AnimeDownloadActions(shownRows.mapNotNull { item ->
                            live[item.id]?.takeIf(item::owns)
                        }, selectedWork, terms.isNotEmpty())
                        actionsOpen = true
                    }, enabled = !actionsPresent && !actionsOpen,
                        modifier = Modifier.size(44.dp), tooltip = "下载选项") {
                        Icon(Icons.Outlined.MoreHoriz, "下载选项", Modifier.size(20.dp))
                    }
                    CompactGlassPopover(actionsOpen, backdrop, onDismiss = { actionsOpen = false },
                        actionNavigation = true, onPresenceChange = {
                            actionsPresent = it
                            if (!it) menuTargets = null
                        }) {
                        val downloads = queue.value
                        menuTargets?.let { targets ->
                            if (targets.running.isNotEmpty() || targets.paused.isNotEmpty() ||
                                targets.failed.isNotEmpty() || targets.saved.isNotEmpty()) {
                                targets.scope?.let { name ->
                                    Text(name, Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                                }
                            }
                            if (targets.running.isNotEmpty()) CompactMenuAction(Icons.Outlined.Pause,
                                "暂停下载和排队的 ${targets.running.size} 集") {
                                actionsOpen = false
                                controller.pauseShownDownloads(targets.running)
                            }
                            if (targets.paused.isNotEmpty()) CompactMenuAction(Icons.Outlined.PlayArrow,
                                "继续已暂停的 ${targets.paused.size} 集") {
                                actionsOpen = false
                                controller.resumeShownDownloads(targets.paused)
                            }
                            if (targets.failed.isNotEmpty()) CompactMenuAction(Icons.Outlined.Refresh,
                                "重试失败的 ${targets.failed.size} 集") {
                                actionsOpen = false
                                controller.resumeShownDownloads(targets.failed)
                            }
                            if (targets.saved.isNotEmpty()) CompactMenuAction(Icons.Outlined.AutoAwesome,
                                "增强已下载的 ${targets.saved.size} 集") {
                                actionsOpen = false
                                controller.enhanceShownDownloads(targets.saved)
                            }
                        }
                        AnimeQuietLabel(when {
                            controller.downloads.capabilities.systemBackgroundExecution -> "Android 可在后台继续下载。"
                            controller.downloads.capabilities.processBackgroundExecution -> "窗口在后台可继续下载，退出后可手动续传。"
                            else -> "返回应用后可以继续下载。"
                        }, Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                        val running = downloads.entries.count { it.status == AnimeDownloadStatus.DOWNLOADING }
                        val waiting = downloads.entries.count {
                            it.status == AnimeDownloadStatus.QUEUED || it.status == AnimeDownloadStatus.WAITING
                        }
                        Text("同时下载剧集", Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.titleSmall)
                        AnimeQuietLabel("全部任务 · 执行中 $running 集 · 排队 $waiting 集",
                            Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                        for (limit in animeDownloadParallelismChoices) {
                            ActionMenuRow(ActionMenuEntry(
                                if (limit == DEFAULT_ANIME_DOWNLOAD_PARALLELISM) "1 集（默认）" else "$limit 集",
                                enabled = !downloads.loading, selected = downloads.concurrentEpisodes == limit,
                                onClick = {
                                    controller.downloads.setConcurrentEpisodes(limit)
                                    actionsOpen = false
                                }))
                        }
                        AnimeQuietLabel(if (downloads.occupiedSlots > downloads.concurrentEpisodes)
                            "现有任务结束后按新集数上限启动；不会中断下载。"
                        else "只控制同时下载的集数；优先保障当前播放。",
                            Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                        Text("单集 HLS 分段并行", Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.titleSmall)
                        for (limit in animeHlsSegmentParallelismChoices) {
                            ActionMenuRow(ActionMenuEntry(
                                if (limit == DEFAULT_HLS_SEGMENTS_PER_EPISODE) "1 段（默认）" else "$limit 段",
                                enabled = !downloads.loading, selected = downloads.hlsSegmentsPerEpisode == limit,
                                onClick = {
                                    controller.downloads.setHlsSegmentsPerEpisode(limit)
                                    actionsOpen = false
                                }))
                        }
                        AnimeQuietLabel("离线媒体传输任务总上限 $ANIME_MEDIA_TRANSFER_LIMIT；下次 HLS 下载或继续时生效。普通视频文件仍不分段。",
                            Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                    }
                }
            }
            AnimePaneLayout(modifier = Modifier.weight(1f, fill = false), railWidth = 208.dp,
                selectionKey = savedViewKey ?: (filter to selectedWork),
                minimumWidth = 716.dp, showSidebar = savedViewKey == null && !searching && downloadGroups.size > 1,
                compactHeader = {
                    if (selectedWork != null) MotionTextButton(onClick = { selectedSubjectId = null },
                        modifier = Modifier.padding(start = 8.dp).heightIn(min = 44.dp), enabled = !actionsPresent) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("全部番剧")
                    }
                }, sidebar = {
                    AnimeScrollableList(Modifier.fillMaxSize(), userScrollEnabled = !actionsPresent,
                        contentPadding = PaddingValues(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        item(key = "all") {
                            AnimePaneChoice("全部番剧", selectedWork == null, { selectedSubjectId = null },
                                count = downloadGroups.size.toString(), enabled = !actionsPresent)
                        }
                        downloadGroups.forEach { (subjectId, episodes) ->
                            item(key = "work:$subjectId") {
                                val work = episodes.first().subject
                                AnimePaneChoice(work.title, selectedWork == subjectId,
                                    { selectedSubjectId = subjectId }, detail = listOfNotNull(work.year?.toString(),
                                        "${episodes.size} 集").joinToString(" · "), enabled = !actionsPresent)
                            }
                        }
                    }
                }) { wide ->
                val positionKey = if (searching) "find" else savedViewKey ?: "${filter.ordinal}:$orderBySize:" + selectedWork.orEmpty()
                AnimeDownloadViewport(positions, positionKey, terms, finder, canFind && searching) { scroll, compact, focusFor ->
                    AnimeScrollableList(Modifier.fillMaxWidth().motionInputGate(!actionsPresent), state = scroll,
                        userScrollEnabled = !actionsPresent, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        readIssue?.let { issue ->
                            item(key = "download-read-issue") {
                                when (issue) {
                                    is AnimeDownloadReadIssue.Unavailable -> AnimeDiscoveryInlineStatus(
                                        "无法读取已有离线记录", showIssue = true,
                                        detail = issue.detail + "\n现有列表可能不完整。")
                                    AnimeDownloadReadIssue.Partial -> AnimeDiscoveryInlineStatus(
                                        if (shownRows.isEmpty()) "无法确认此分类是否为空" else "部分下载记录暂不可读",
                                        showIssue = true, detail = "未能读取的记录暂不显示，原有离线文件未因读取失败而删除。")
                                }
                            }
                        }
                        notice?.let { notice ->
                            item(key = "download-notice") { AnimeDiscoveryInlineStatus(notice) }
                        }
                        enhancement.notice?.let { notice ->
                            item(key = "enhancement-notice") { AnimeDiscoveryInlineStatus(notice) }
                        }
                        if (inlineCheck == null && (checking || checkResult != null)) item(key = "check-result") {
                            AnimeDiscoveryInlineStatus(checkResult?.let { "$checkedScope · $it" } ?: "$checkedScope · 正在检查文件与大小…",
                                retry = if (checking) null else ({ checkResult = null }), retryLabel = "知道了", showIssue = false)
                        }
                        when {
                            exactSaved == null && loading && shownRows.isEmpty() -> item(key = "loading") {
                                AnimeMessage("正在读取下载任务", icon = Icons.Outlined.Download)
                            }
                            matches == null -> item(key = "filtering") { AnimeDiscoveryInlineStatus("正在查找下载任务…") }
                            savedViewKey == null && shownRows.isEmpty() && readIssue == null -> item(key = "empty") {
                                val (title, detail) = when {
                                    terms.isNotEmpty() -> "未找到匹配的下载" to "可换用片名、集数、来源或版本查找。"
                                    selectedWork != null -> "这部番剧暂无符合条件的下载" to null
                                    filter == AnimeDownloadFilter.UNFINISHED -> "没有未完成的下载" to null
                                    filter == AnimeDownloadFilter.SAVED -> "还没有可离线观看的剧集" to "下载完成的剧集会出现在这里。"
                                    filter == AnimeDownloadFilter.FAILED -> "没有失败的下载" to "重试后的任务可以在未完成中查看。"
                                    filter == AnimeDownloadFilter.PAUSED -> "没有暂停的下载" to null
                                    else -> "还没有离线下载" to "在播放器设置中选择下载当前集。"
                                }
                                val reset = terms.isNotEmpty() || selectedWork != null || filter != AnimeDownloadFilter.ALL
                                AnimeMessage(title, detail, icon = Icons.Outlined.Download,
                                    action = if (reset) "查看全部下载" else null, onAction = {
                                        if (searching) finishSearch()
                                        showAll()
                                    })
                            }
                        }
                        if (shownGroups.isNotEmpty()) item(key = "overview", contentType = "overview") {
                            FlowRow(Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
                                Column(if (compact) Modifier.fillMaxWidth() else Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(listOfNotNull("${shownGroups.size} 部 · ${shownRows.size} 集",
                                        "全部下载".takeIf { searching && terms.isEmpty() },
                                        "查找结果".takeIf { terms.isNotEmpty() },
                                        "占用优先".takeIf { orderBySize }).joinToString(" · "),
                                        style = MaterialTheme.typography.labelMedium)
                                    val space = listOfNotNull(
                                        savedSize.takeIf { it > 0L }?.let { "原片 ${animeDownloadBytes(it)}" },
                                        available?.let { "可用 ${animeDownloadBytes(it)}" }).joinToString(" · ")
                                    if (space.isNotBlank()) AnimeQuietLabel(space)
                                }
                                if (checkable.isNotEmpty()) MotionTextButton(onClick = { verify() },
                                    enabled = !checking && !actionsPresent, modifier = Modifier.heightIn(min = 44.dp)
                                        .semantics { contentDescription = "检查当前范围 ${checkable.size} 集的文件和大小" },
                                    contentPadding = PaddingValues(horizontal = 6.dp)) {
                                    Text(if (checking) "检查中" else "检查文件")
                                }
                                if (filter == AnimeDownloadFilter.SAVED && shownRows.size > 1) {
                                    val sort = if (orderBySize) "按添加时间排序" else "按原片占用从大到小排序"
                                    MotionIconButton(onClick = { largestFirst = !largestFirst }, enabled = !actionsPresent,
                                        modifier = Modifier.size(44.dp), tooltip = sort) {
                                        Icon(if (orderBySize) Icons.Outlined.Schedule else Icons.Outlined.SwapVert,
                                            sort, Modifier.size(20.dp))
                                    }
                                }
                                if (collapsible.isNotEmpty()) {
                                    val closed = folded.containsAll(collapsible)
                                    val label = if (closed) "展开全部" else "收起全部"
                                    MotionIconButton(onClick = {
                                        collapsedSubjects = if (closed) (folded - collapsible).toList()
                                            else (folded + collapsible).toList()
                                    }, modifier = Modifier.size(44.dp), tooltip = label, enabled = !actionsPresent) {
                                        Icon(if (closed) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess,
                                            label, Modifier.size(20.dp))
                                    }
                                }
                            }
                        }
                        shownGroups.forEach { (subjectId, episodes) ->
                            val canCollapse = subjectId in collapsible
                            val expanded = !canCollapse || subjectId !in folded
                            item(key = "work:$subjectId") {
                                val subject = episodes.first().subject
                                val disclosure = if (!canCollapse) Modifier else Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
                                    .clickable(enabled = !actionsPresent, role = Role.Button,
                                        onClickLabel = if (expanded) "收起${subject.title}的剧集" else "展开${subject.title}的剧集") {
                                        collapsedSubjects = if (expanded) collapsedSubjects + subjectId else collapsedSubjects - subjectId
                                    }
                                Row(Modifier.fillMaxWidth().padding(top = 8.dp).then(disclosure).padding(vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    AnimePoster(subject, Modifier.size(if (wide) 55.dp else 48.dp, if (wide) 80.dp else 72.dp))
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Text(subject.title, Modifier.semantics { heading() },
                                            style = animeWorkTitleStyle(),
                                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        val saved = episodes.count { it.status == AnimeDownloadStatus.COMPLETED }
                                        val running = episodes.count { it.status == AnimeDownloadStatus.DOWNLOADING }
                                        val failed = episodes.count { it.status == AnimeDownloadStatus.FAILED }
                                        val paused = episodes.count { it.status == AnimeDownloadStatus.PAUSED }
                                        val bytes = episodes.sumOf { it.savedBytes }
                                        AnimeQuietLabel(listOfNotNull(subject.year?.toString(), when (filter) {
                                            AnimeDownloadFilter.UNFINISHED -> "${episodes.size} 集未完成"
                                            AnimeDownloadFilter.SAVED -> "$saved 集可离线"
                                            AnimeDownloadFilter.FAILED -> "$failed 集下载失败"
                                            AnimeDownloadFilter.PAUSED -> "${episodes.size} 集已暂停"
                                            AnimeDownloadFilter.ALL -> "$saved / ${episodes.size} 集可离线"
                                        }, bytes.takeIf { it > 0 && shownGroups.size > 1 }?.let { "原片 ${animeDownloadBytes(it)}" },
                                            running.takeIf { it > 0 }?.let { "$it 集下载中" },
                                            paused.takeIf { filter != AnimeDownloadFilter.PAUSED && it > 0 }?.let { "$it 集暂停" },
                                            failed.takeIf { filter != AnimeDownloadFilter.FAILED && it > 0 }?.let { "$it 集失败" }).joinToString(" · "))
                                    }
                                    if (canCollapse) Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                        null, Modifier.padding(end = 10.dp).size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (expanded) items(episodes, key = { "download:${it.id}" }, contentType = { "episode" }) { item ->
                                val row by remember(queue, item) {
                                    derivedStateOf(structuralEqualityPolicy()) { entriesById[item.id]?.takeIf(item::owns) }
                                }
                                val entry = row ?: return@items
                                fun play(versionId: String? = null, originalOnly: Boolean = false) {
                                    val generation = entry.completedGeneration ?: return
                                    onPlay(AnimeDownloadSelection.Play(entry.id, generation, versionId, originalOnly))
                                }
                                val canChooseSource = entry.canReplaceSource && !screen.resolving &&
                                    screen.playbackTarget == null && (screen.selectedEpisodeId == null ||
                                    screen.detail?.episodesById?.get(entry.episode.id)?.let(entry::represents) == true)
                                AnimeDownloadRow(entry, screen, backdrop, compact,
                                    preferredFocus = focusFor(entry.id),
                                    onVerify = if (checking || actionsPresent) null else ({ verify(entry) }),
                                    onPlay = { play() },
                                    onSources = if (!canChooseSource) null else ({
                                        onPlay(AnimeDownloadSelection.Sources(entry, controller.relatedSourceVisit))
                                    }),
                                    onPause = { controller.pauseShownDownload(entry) },
                                    onResume = { controller.resumeShownDownloads(listOf(entry)) },
                                    onRemove = { removing = entry }, versions = versionsByDownload[entry.id].orEmpty()
                                        .filter { it.belongsToOriginal(entry) },
                                    onEnhance = { controller.enhanceShownDownloads(listOf(entry)) },
                                    onChooseEnhancement = { generation ->
                                        enhancementTarget = AnimeSavedEnhancementTarget(entry.id, generation)
                                    },
                                    onOriginal = { play(originalOnly = true) },
                                    onPlayVersion = { play(versionId = it) },
                                    onPauseVersion = controller.enhancements::pause, onResumeVersion = controller.enhancements::resume,
                                    onCancelVersion = controller.enhancements::cancelVersion,
                                    onRemoveVersion = { controller.enhancements.removeVersion(it) })
                                if (inlineCheck?.id == item.id && (checking || checkResult != null)) {
                                    AnimeDiscoveryInlineStatus(checkResult ?: "正在检查本集文件…",
                                        retry = if (checking) null else ({ checkResult = null }),
                                        retryLabel = "知道了", showIssue = false)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Keep the list position separate from the unfiltered queue. F6 enters the first
 * visible task, even when the storage summary and its buttons are still on screen. */
@Composable
private fun AnimeDownloadViewport(
    positions: SaveableStateHolder, positionKey: String, terms: List<String>, finder: DesktopSearchFocus, searching: Boolean,
    content: @Composable (LazyListState, Boolean, (String) -> FocusRequester?) -> Unit,
) {
    positions.SaveableStateProvider(positionKey) {
        val scroll = key(terms) { rememberLazyListState() }
        val firstAction = remember { FocusRequester() }
        val firstVisible = remember(scroll, searching) {
            derivedStateOf {
                if (!searching) null else scroll.layoutInfo.visibleItemsInfo.firstOrNull {
                    (it.key as? String)?.startsWith("download:") == true
                }?.key
            }
        }
        val focusFor: (String) -> FocusRequester? = remember(firstVisible) {
            { id: String -> firstAction.takeIf { firstVisible.value == "download:$id" } }
        }
        CompositionLocalProvider(LocalDesktopSearchFocus provides finder) {
            BoxWithConstraints(Modifier.fillMaxWidth().desktopSearchResultsGroup(searching, firstAction)) {
                val compact = maxWidth < 364.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
                content(scroll, compact, focusFor)
            }
        }
    }
}

/** An inline one-shot editor keeps both library and playback download panels in the same scope. */
@Composable
private fun AnimeSavedEnhancementPane(target: AnimeSavedEnhancementTarget, saved: AnimeDownloadEntry?,
    controller: AnimeController, onBack: () -> Unit,
    onSubmit: (AnimeEpisodeDownloadChoice.Enhance) -> String?, modifier: Modifier = Modifier) {
    val inventory by controller.offlineDownloadInventory.collectAsStateWithLifecycle()
    val options = remember(inventory) { inventory.animeOfflineDownloadChoices(true, true) }
    var draft by remember(target) { mutableStateOf(AnimeEpisodeDownloadChoice.Enhance(null, FrameMode.ORIGINAL, null)) }
    var failure by remember(target) { mutableStateOf<String?>(null) }
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            MotionIconButton(onClick = onBack, modifier = Modifier.size(44.dp), tooltip = "返回下载") {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回下载")
            }
            Text("离线增强", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        }
        AnimeScrollableList(Modifier.fillMaxWidth().weight(1f, fill = false),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (saved == null) {
                item { AnimeDiscoveryInlineStatus("原下载已变化，请返回下载列表重新选择", showIssue = true) }
            } else {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(saved.subject.title, style = MaterialTheme.typography.titleSmall, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                        AnimeQuietLabel(listOfNotNull(animeEpisodeLabel(saved.episode), animeEpisodeSubtitle(saved.episode),
                            saved.sourceName.takeIf(String::isNotBlank)).distinct().joinToString(" · "))
                        AnimeQuietLabel("仅处理已下载原片，另存增强版。不会更改当前播放或全局设置。")
                    }
                }
                if (options.isAvailable) item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        AnimeOfflineEnhancementFields(options, draft, enabled = true, canTryOfflineFrames = true) {
                            draft = it(draft); failure = null
                        }
                    }
                } else item { AnimeQuietLabel("尚未确认有可用的离线增强组件或模型；原片仍可播放。") }
                failure?.let { message -> item { AnimeDiscoveryInlineStatus(message, showIssue = true) } }
                item {
                    MotionButton(onClick = { failure = onSubmit(draft) },
                        enabled = options.policy(draft) != null, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("创建离线增强版")
                    }
                }
            }
        }
    }
}

@Composable
private fun AnimeDownloadRow(entry: AnimeDownloadEntry, screen: AnimeScreenState, backdrop: HazeState,
    compact: Boolean, preferredFocus: FocusRequester?, onVerify: (() -> Unit)?,
    onPlay: () -> Unit, onPause: () -> Unit, onResume: () -> Unit, onRemove: () -> Unit, onSources: (() -> Unit)?,
    versions: List<VideoEnhancementVersion>, onEnhance: () -> Unit, onChooseEnhancement: (String) -> Unit, onOriginal: () -> Unit,
    onPlayVersion: (String) -> Unit, onPauseVersion: (String) -> Unit, onResumeVersion: (String) -> Unit,
    onCancelVersion: (VideoEnhancementVersion) -> Unit, onRemoveVersion: (VideoEnhancementVersion) -> Unit) {
    val completed = entry.status == AnimeDownloadStatus.COMPLETED
    var menu by remember(entry.id, entry.taskGeneration, entry.status) { mutableStateOf(false) }
    var menuPresent by remember(entry.id) { mutableStateOf(false) }
    var removeRequested by remember(entry.id, entry.taskGeneration, entry.status) { mutableStateOf(false) }
    var originalRequested by remember(entry.id, entry.taskGeneration, completed) { mutableStateOf(false) }
    var requestedEnhancementGeneration by remember(entry.id, entry.taskGeneration, completed) { mutableStateOf<String?>(null) }
    var versionsExpanded by rememberSaveable(entry.id, entry.taskGeneration) { mutableStateOf(false) }
    var details by rememberSaveable(entry.id, entry.taskGeneration) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val desktop = platformKind == PlatformKind.DESKTOP
    val retired = isRetiredAnimeSource(entry.sourceId)
    val active = entry.status == AnimeDownloadStatus.DOWNLOADING ||
        entry.status == AnimeDownloadStatus.QUEUED || entry.status == AnimeDownloadStatus.WAITING
    val action = when {
        completed -> onPlay
        active -> onPause
        else -> onResume
    }
    val actionLabel = when {
        completed -> "播放离线视频"
        active -> "暂停下载"
        entry.status == AnimeDownloadStatus.FAILED -> "重试下载"
        else -> "继续下载"
    }
    val episodeLabel = animeEpisodeLabel(entry.episode)
    val interaction = remember(entry.id) { MutableInteractionSource() }
    val shape = RoundedCornerShape(14.dp)
    val titleAction = if (completed) Modifier.motionPress(interaction, !menuPresent)
        .clickable(enabled = !menuPresent, interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = actionLabel, onClick = action) else Modifier
    val navigation = if (preferredFocus == null) Modifier else Modifier.focusRequester(preferredFocus).focusGroup()
    Column(Modifier.fillMaxWidth().then(navigation)
        .animeLocalFind(details && !menuPresent, details, false, {}, { details = false })
        .clip(shape)
        .background(if (entry.status == AnimeDownloadStatus.FAILED) colors.errorContainer.copy(alpha = .32f)
            else colors.surfaceContainerLow)
        .padding(start = 14.dp, end = 3.dp)
        .padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.weight(1f).heightIn(min = 44.dp).then(titleAction),
                horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(listOfNotNull(episodeLabel, animeEpisodeSubtitle(entry.episode)).joinToString(" · "),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = if (details) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
                    val source = entry.sourceName.ifBlank { animeSourceName(entry.sourceId, screen) }
                    val status = if (!completed && retired) "原来源已下架" else animeDownloadStatus(entry.status)
                    val palette = mangaStatusColors()
                    val indicator = when (entry.status) {
                        AnimeDownloadStatus.COMPLETED -> palette.success
                        AnimeDownloadStatus.DOWNLOADING -> palette.activity
                        AnimeDownloadStatus.FAILED -> palette.error
                        AnimeDownloadStatus.QUEUED, AnimeDownloadStatus.WAITING -> palette.waiting
                        AnimeDownloadStatus.PAUSED -> palette.neutral
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Spacer(Modifier.size(5.dp).background(indicator, CircleShape))
                        Text(listOf(status, source, entry.edition).filter { it.isNotBlank() }.distinct().joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                            maxLines = if (details) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
                    }
                    val preparation = entry.postAction as? AnimeDownloadPostAction.Enhance
                    if (preparation != null) when (val outcome = preparation.outcome) {
                        is AnimeDownloadEnhancementOutcome.Rejected -> AnimeQuietLabel("增强未开始：${outcome.reason}")
                        is AnimeDownloadEnhancementOutcome.Accepted -> if (versions.none { it.id == outcome.versionId })
                            AnimeQuietLabel("此下载曾登记增强；未找到可展示的增强版本。") else Unit
                        null -> AnimeQuietLabel(if (completed) "原片已下载，等待登记离线增强" else "原片完成后再尝试离线增强")
                    }
                }
                if (completed) Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(32.dp).background(colors.primaryContainer, CircleShape),
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.PlayArrow, null, Modifier.size(20.dp), tint = colors.onPrimaryContainer)
                    }
                }
            }
            if (!completed && !retired) {
                val glyph = when {
                    active -> Icons.Outlined.Pause
                    entry.status == AnimeDownloadStatus.FAILED -> Icons.Outlined.Refresh
                    else -> Icons.Outlined.PlayArrow
                }
                if (compact) MotionIconButton(onClick = action, enabled = !menuPresent,
                    modifier = Modifier.size(44.dp), tooltip = actionLabel) {
                    Icon(glyph, "$actionLabel · $episodeLabel", Modifier.size(20.dp))
                } else MotionTextButton(onClick = action, enabled = !menuPresent,
                    modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "$actionLabel · $episodeLabel" },
                    contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Icon(glyph, null, Modifier.size(17.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (active) "暂停" else if (entry.status == AnimeDownloadStatus.FAILED) "重试" else "继续")
                }
            }
            Box {
                MotionIconButton(onClick = { menu = true }, enabled = !menu && !menuPresent,
                    modifier = Modifier.size(if (desktop) 36.dp else 44.dp), tooltip = "管理下载") {
                    Icon(Icons.Outlined.MoreHoriz, "管理下载 · $episodeLabel", Modifier.size(19.dp))
                }
                AnchoredActionMenu(menu, if (!menu) emptyList() else buildList {
                    if (completed) {
                        add(ActionMenuEntry("按全局设置增强此集", icon = Icons.Outlined.AutoAwesome, onClick = onEnhance))
                        entry.completedGeneration?.let { generation ->
                            add(ActionMenuEntry("选择画质与补帧", icon = Icons.Outlined.Tune) {
                                requestedEnhancementGeneration = generation
                            })
                        }
                        add(ActionMenuEntry("播放原始版", icon = Icons.Outlined.PlayArrow) { originalRequested = true })
                    }
                    add(ActionMenuEntry("移除下载", icon = Icons.Outlined.DeleteOutline, destructive = true) {
                        removeRequested = true
                    })
                }, onDismiss = { menu = false }, backdrop = backdrop, onPresenceChange = { present ->
                    menuPresent = present
                    if (!present) {
                        if (removeRequested) { removeRequested = false; onRemove() }
                        else if (originalRequested) { originalRequested = false; onOriginal() }
                        else requestedEnhancementGeneration?.let { generation ->
                            requestedEnhancementGeneration = null; onChooseEnhancement(generation)
                        }
                    }
                })
            }
        }
        val total = entry.totalBytes?.takeIf { it > 0L }
        val files = entry.totalFiles?.takeIf { it > 1 && !completed }
        val byteFraction = total?.let { (entry.downloadedBytes.toDouble() / it).toFloat().coerceIn(0f, 1f) }
        val fraction = byteFraction ?: files?.let { (entry.completedFiles.toFloat() / it).coerceIn(0f, 1f) }
        val sizeLabel = if (total != null && !completed) {
            animeDownloadBytes(entry.downloadedBytes) + " / " + animeDownloadBytes(total)
        } else entry.downloadedBytes.takeIf { it > 0L }?.let(::animeDownloadBytes)
        val progressLabel = listOfNotNull(
            total?.takeIf { !completed }?.let { "${dev.mangaflow.ui.measuredTransferPercent(entry.downloadedBytes, it)}%" },
            sizeLabel,
            files?.let { "${entry.completedFiles} / $it 个文件" },
        ).joinToString(" · ")
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                if (progressLabel.isNotBlank() && !entry.canRecheck) AnimeQuietLabel(progressLabel)
                if (entry.canRecheck) AnimeQuietLabel("可重新检查本机文件")
            }
            MotionTextButton(onClick = { details = !details }, enabled = !menuPresent,
                contentPadding = PaddingValues(horizontal = 6.dp),
                modifier = Modifier.heightIn(min = 44.dp).semantics {
                    contentDescription = "下载详情 · $episodeLabel"
                    stateDescription = if (details) "已展开" else "已收起"
                }) {
                Text(if (details) "收起" else "详情")
                Icon(if (details) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    null, Modifier.size(16.dp))
            }
        }
        if (fraction != null && !completed && !entry.canRecheck) key(entry.id, byteFraction != null, total, files) {
            AnimeDownloadProgress(fraction, if (byteFraction != null) "已接收字节" else "已保存文件",
                Modifier.padding(end = 7.dp))
        }
        val errorText = entry.error?.takeIf { it.isNotBlank() }
            ?: "本集下载失败".takeIf { entry.status == AnimeDownloadStatus.FAILED }
        if (errorText != null) AnimeDiscoveryInlineStatus(errorText, showIssue = entry.status == AnimeDownloadStatus.FAILED,
            retry = onSources?.takeUnless { menuPresent }, retryLabel = "重选来源")
        if (details) {
            Text(listOfNotNull(entry.subject.title, entry.subject.year?.toString()).joinToString(" · "),
                Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium)
            val created = remember(entry.createdAt) { animeWatchRecordTime(entry.createdAt) }
            val updated = remember(entry.updatedAt / 60_000L) { animeWatchRecordTime(entry.updatedAt) }
            AnimeQuietLabel(listOfNotNull("添加 $created", "更新 $updated".takeIf { updated != created })
                .joinToString(" · "), Modifier.padding(end = 8.dp))
            if (!completed && !retired && !entry.canRecheck && !active)
                AnimeQuietLabel("继续时会核对文件版本，来源不支持续传时从头下载。", Modifier.padding(end = 8.dp))
        }
        if (entry.missingSubtitleCount > 0) AnimeQuietLabel(
            "本地有 ${entry.missingSubtitleCount} 条外挂字幕不可用，仍可播放视频。", Modifier.padding(end = 8.dp))
        if (entry.canRecheck || completed && (details || entry.missingSubtitleCount > 0)) {
            MotionTextButton(onClick = { onVerify?.invoke() }, enabled = !menuPresent && onVerify != null,
                modifier = Modifier.heightIn(min = 44.dp).semantics { contentDescription = "只检查本机文件 · $episodeLabel" }) {
                Text(if (entry.missingSubtitleCount > 0) "复查本集字幕与视频" else "检查本集文件")
            }
        }
        if (versions.isNotEmpty()) {
            val preparing = versions.count { version ->
                version.phase == EnhancementTaskPhase.QUEUED || version.phase == EnhancementTaskPhase.WAITING ||
                    version.phase == EnhancementTaskPhase.RUNNING
            }
            val versionLabel = when {
                versionsExpanded -> "收起增强版本"
                preparing > 0 -> "增强版本 · $preparing 个处理中"
                else -> "增强版本 · ${versions.size}"
            }
            MotionTextButton(onClick = { versionsExpanded = !versionsExpanded }, enabled = !menuPresent,
                modifier = Modifier.heightIn(min = 48.dp).semantics {
                    stateDescription = if (versionsExpanded) "已展开" else "已收起"
                }) {
                Icon(if (versionsExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null,
                    Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(versionLabel)
            }
        }
        if (versionsExpanded) for (version in versions) key(version.id) {
            var versionMenuPresent by remember(version.id) { mutableStateOf(false) }
            var removeVersionRequested by remember(version.id) { mutableStateOf<VideoEnhancementVersion?>(null) }
            var cancelVersionRequested by remember(version.id) { mutableStateOf<VideoEnhancementVersion?>(null) }
            val working = version.phase in setOf(EnhancementTaskPhase.QUEUED, EnhancementTaskPhase.WAITING, EnhancementTaskPhase.RUNNING)
            val canCancel = version.canCancel
            val canClear = version.phase == EnhancementTaskPhase.COMPLETED
            // A finished task cannot turn a pressed “cancel” command into “delete”.
            var versionMenu by remember(version.id, canCancel, canClear) { mutableStateOf(false) }
            val versionAction = when {
                version.phase == EnhancementTaskPhase.COMPLETED -> "播放增强版"
                working -> "暂停增强"
                version.phase == EnhancementTaskPhase.FAILED -> "重试增强"
                else -> "继续增强"
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.weight(1f)) {
                    Text("增强 · ${version.label}", style = MaterialTheme.typography.labelMedium)
                    val phaseLabel = if (version.registeringHandoff) "正在登记增强" else version.phase.label
                    AnimeQuietLabel(phaseLabel + (version.progress?.processingFps?.let {
                        " · 处理 ${(it * 10).toInt() / 10.0} 帧/秒" } ?: ""))
                }
                if (!version.registeringHandoff && version.phase != EnhancementTaskPhase.CANCELLED) MotionIconButton(onClick = {
                    when { version.phase == EnhancementTaskPhase.COMPLETED -> onPlayVersion(version.id)
                        working -> onPauseVersion(version.id); else -> onResumeVersion(version.id) }
                }, enabled = !menuPresent && !versionMenuPresent,
                    tooltip = versionAction, modifier = Modifier.size(48.dp)) {
                    Icon(when { version.phase == EnhancementTaskPhase.COMPLETED -> Icons.Outlined.PlayArrow
                        working -> Icons.Outlined.Pause; else -> Icons.Outlined.Refresh },
                        "$versionAction · ${version.label}", Modifier.size(19.dp))
                }
                if (canCancel || canClear || versionMenuPresent) Box {
                    MotionIconButton(onClick = { versionMenu = true }, enabled = !menuPresent && !versionMenuPresent,
                        tooltip = "管理增强版本", modifier = Modifier.size(if (desktop) 36.dp else 48.dp)) {
                        Icon(Icons.Outlined.MoreHoriz, "管理增强版本 · ${version.label}", Modifier.size(18.dp))
                    }
                    AnchoredActionMenu(versionMenu, when {
                        !versionMenu -> emptyList()
                        canCancel -> listOf(ActionMenuEntry("取消增强", icon = Icons.Outlined.Close) {
                            cancelVersionRequested = version
                        })
                        canClear -> listOf(ActionMenuEntry("清理增强版", icon = Icons.Outlined.DeleteOutline,
                            destructive = true) { removeVersionRequested = version })
                        else -> emptyList()
                    }, onDismiss = { versionMenu = false }, backdrop = backdrop, onPresenceChange = { present ->
                        versionMenuPresent = present
                        if (!present) {
                            versionMenu = false
                            removeVersionRequested?.let { request ->
                                removeVersionRequested = null
                                onRemoveVersion(request)
                            } ?: cancelVersionRequested?.let { request ->
                                cancelVersionRequested = null
                                onCancelVersion(request)
                            }
                        }
                    })
                }
            }
            val completed = version.progress?.completed
            val enhancedTotal = version.progress?.total?.takeIf { it > 0 }
            if (working && completed != null && enhancedTotal != null) AnimeDownloadProgress(
                (completed.toDouble() / enhancedTotal).toFloat().coerceIn(0f, 1f), "增强进度")
            version.reason?.let { AnimeQuietLabel(it) }
        }
    }
}

@Composable
private fun AnimeDownloadProgress(fraction: Float, label: String, modifier: Modifier = Modifier) {
    AnimeProgressTrack(fraction, modifier.semantics {
        contentDescription = label
        progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
    })
}

private fun animeDownloadStatus(status: AnimeDownloadStatus): String = when (status) {
    AnimeDownloadStatus.QUEUED -> "排队中"
    AnimeDownloadStatus.DOWNLOADING -> "下载中"
    AnimeDownloadStatus.WAITING -> "等待继续"
    AnimeDownloadStatus.PAUSED -> "已暂停"
    AnimeDownloadStatus.COMPLETED -> "可离线"
    AnimeDownloadStatus.FAILED -> "下载失败"
}

internal fun animeDownloadBytes(bytes: Long): String {
    val value = bytes.coerceAtLeast(0L)
    val (unit, divisor) = when {
        value >= 1_073_741_824L -> "GB" to 1_073_741_824L
        value >= 1_048_576L -> "MB" to 1_048_576L
        value >= 1_024L -> "KB" to 1_024L
        else -> "B" to 1L
    }
    val tenths = if (divisor == 1L) value else (value.toDouble() / divisor * 10).toLong()
    return (if (divisor == 1L) tenths.toString() else (tenths / 10).toString() + "." + tenths % 10) + " " + unit
}

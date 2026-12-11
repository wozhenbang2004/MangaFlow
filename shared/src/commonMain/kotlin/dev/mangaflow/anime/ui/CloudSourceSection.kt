package dev.mangaflow.anime.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import dev.mangaflow.enhancement.ui.mediaSettingsPage
import dev.mangaflow.anime.*
import dev.mangaflow.anime.cloud.*
import dev.mangaflow.anime.downloads.AnimeDownloadStatus
import dev.mangaflow.platform.formatDecimal
import dev.mangaflow.ui.*
import dev.mangaflow.ui.motion.*
import kotlinx.coroutines.*

private fun MediaAsset.metadata(): String {
    val inferred = with(quality) {
        listOfNotNull(release, height?.let { "${it}p" }, codec, bitDepth?.let { "$it bit" },
            dynamicRange, subtitle, group).filter(String::isNotBlank).joinToString(" · ")
    }
    val size = file.size?.let { bytes ->
        if (bytes >= 1073741824L) formatDecimal(bytes / 1073741824.0, 2) + " GiB"
        else formatDecimal(bytes / 1048576.0, 1) + " MiB"
    }
    return listOfNotNull(size, inferred.takeIf { it.isNotEmpty() }?.let { "文件名推测 $it" },
        subtitles.size.takeIf { it > 0 }?.let { "$it 个外挂字幕" }).joinToString(" · ")
}

private fun MediaAsset.description(account: CloudAccount) = listOf(
    account.kind.label, account.label, when {
        confirmed -> "已确认"
        confidence == Confidence.HIGH -> "匹配度高"
        confidence == Confidence.MEDIUM -> "请核对集数"
        else -> "待确认"
    }, quality.height?.let { "推测 ${it}p" }.orEmpty()).filter(String::isNotEmpty).distinct().joinToString(" · ")

/** Scoped to the open sources panel. The account and share drafts never enter saved-state bundles. */
internal class CloudNavigation(private val shortcut: MediaAsset? = null, private val settingsOnly: Boolean = false) {
    var selected by mutableStateOf(shortcut)
    var settings by mutableStateOf(if (settingsOnly) DriveSettingsNavigation() else null)
    var tab by mutableIntStateOf(0)
    var all by mutableStateOf(false)
    val matches = LazyListState()
    val allMatches = LazyListState()
    var accountId by mutableStateOf<String?>(null)
    var folder by mutableStateOf<DriveFolder?>(null)
    val shares = LazyListState()
    var importing by mutableStateOf(false)
    var address by mutableStateOf("")
    var code by mutableStateOf("")
    var transfer by mutableStateOf<ShareHint?>(null)
    var expandedLink by mutableStateOf<String?>(null)
    var document by mutableStateOf<DocumentNavigation?>(null)

    fun openDocument(source: DocumentSource) {
        document = DocumentNavigation(source)
        address = ""
        code = ""
        importing = false
        tab = 2
    }

    fun browseDrive() {
        transfer = null
        document = null
        tab = 1
    }

    fun back(): Boolean {
        val current = settings
        val parent = folder?.parent
        when {
            current != null -> {
                if (current.back()) return true
                if (settingsOnly) return false
                settings = null
            }
            selected != null && shortcut == null -> selected = null
            transfer != null -> transfer = null
            document != null -> if (document?.back() != true) document = null
            tab == 1 && parent != null -> folder = parent
            else -> return false
        }
        return true
    }
}

internal class DriveFolder(val account: CloudAccount, val path: String, val parent: DriveFolder? = null) {
    val scroll = LazyListState()
    var contents by mutableStateOf<List<CloudFile>?>(null)
}

private fun SearchSnapshot.summary(enabled: Int, count: Int, focus: AnimeEpisode?) = listOfNotNull(
    when {
        enabled == 0 -> "添加账号后自动搜索"
        count > 0 -> "$count 个候选"
        running.isEmpty() -> if (focus == null) "暂无结果" else "本集待匹配"
        else -> null
    },
    "缓存".takeIf { cached },
    "搜索中 · ${completed.size + failures.keys.count { it != "preference" }}/$enabled".takeIf { running.isNotEmpty() },
    "${failures.size} 项未完成".takeIf { failures.isNotEmpty() }
).joinToString(" · ")

@Composable
internal fun CloudSourceSection(controller: AnimeController, detail: AnimeDetail, focus: AnimeEpisode?,
    dismiss: () -> Unit, open: (CloudNavigation) -> Unit) {
    val media = controller.cloud ?: return
    val accounts by media.accounts.accounts.collectAsStateWithLifecycle()
    val enabled = remember(accounts) { accounts.filter { it.enabled } }
    val projection by controller.driveResults.collectAsStateWithLifecycle()
    val indexed by controller.indexResults.collectAsStateWithLifecycle()
    val snapshot = projection?.takeIf { it.first == detail.subject.id }?.second ?: SearchSnapshot()
    val index = indexed?.takeIf { it.first == detail.subject.id }?.second ?: IndexState()
    val downloads by controller.downloads.state.collectAsStateWithLifecycle()
    val local = downloads.entries.firstOrNull { it.status == AnimeDownloadStatus.COMPLETED &&
        it.subject.id == detail.subject.id && it.episode.id == focus?.id }
    val relevant = remember(snapshot.items, focus?.id, enabled) {
        snapshot.items.filter { row -> (focus == null || row.episodeId == focus.id) && enabled.any { it.id == row.file.accountId } }
    }
    val shares = when {
        index.rows.isNotEmpty() -> " · ${index.rows.size} 条分享"
        index.busy -> " · 检索分享中"
        else -> ""
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        if (local != null) AnimePaneChoice("播放已下载文件", false,
            { dismiss(); controller.playDownload(local.id) }, Icons.Outlined.DownloadDone, detail = local.sourceName)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                AnimePaneChoice("网盘片源", false, { open(CloudNavigation()) }, Icons.Outlined.Cloud,
                    detail = snapshot.summary(enabled.size, relevant.size, focus) + shares)
            }
            if (snapshot.running.isNotEmpty() || index.busy) MotionBusyIndicator(Modifier.size(15.dp), strokeWidth = 1.5.dp)
            MotionTextButton(onClick = { open(CloudNavigation(settingsOnly = true)) }) { Text("账号") }
        }
        if (focus != null) relevant.firstOrNull()?.let { best ->
            enabled.firstOrNull { it.id == best.file.accountId }?.let { owner ->
                AnimePaneChoice(best.file.name, false, { open(CloudNavigation(best)) },
                    icon = Icons.Outlined.PlayCircle, detail = best.description(owner))
            }
        }
    }
}

@Composable
internal fun ColumnScope.CloudSourceBrowser(controller: AnimeController, detail: AnimeDetail, focus: AnimeEpisode?,
    media: CloudMedia, navigation: CloudNavigation, visible: Boolean,
    back: () -> Unit, returnToSources: () -> Unit, dismiss: () -> Unit) {
    val settings = navigation.settings
    if (settings != null) {
        DriveSettingsPane(media, settings, visible, embedded = true, back = back, close = dismiss)
        return
    }
    val accounts by media.accounts.accounts.collectAsStateWithLifecycle()
    val enabled = remember(accounts) { accounts.filter { it.enabled } }
    val projection by controller.driveResults.collectAsStateWithLifecycle()
    val indexed by controller.indexResults.collectAsStateWithLifecycle()
    val snapshot = projection?.takeIf { it.first == detail.subject.id }?.second ?: SearchSnapshot()
    val index = indexed?.takeIf { it.first == detail.subject.id }?.second ?: IndexState()
    val selected = navigation.selected
    val tab = navigation.tab
    fun manage() { navigation.settings = DriveSettingsNavigation() }
    fun select(file: MediaAsset) { navigation.selected = file }
    fun showMatches() {
        navigation.transfer = null
        navigation.document = null
        navigation.all = true
        navigation.tab = 0
    }
    val document = navigation.document
    val reading = document != null && selected == null && navigation.transfer == null
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        MotionIconButton(back, Modifier.size(44.dp), tooltip = "返回上一级") {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(when {
                selected != null -> "确认播放"
                navigation.transfer != null -> "转存到网盘"
                document != null -> document.source.title
                else -> "网盘片源"
            }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            AnimeQuietLabel(listOfNotNull(focus?.let { animeEpisodeLabel(it) }, detail.subject.title).joinToString(" · "))
        }
        if (selected == null && !reading) MotionTextButton(::manage) { Text("账号") }
        MotionIconButton(dismiss, Modifier.size(44.dp), tooltip = "关闭来源面板") {
            Icon(Icons.Outlined.Close, "关闭", Modifier.size(20.dp))
        }
    }
    Column(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp)
        .mediaSettingsPage(selected?.file?.key ?: tab, true)) {
        if (selected != null) {
            val owner = enabled.firstOrNull { it.id == selected.file.accountId }
            if (owner == null) AnimeMessage("账号不可用", action = "管理账号", onAction = ::manage)
            else DriveActions(detail, focus, selected, owner, snapshot.items, controller, media,
                play = { episode, copy, cache, transcode ->
                    dismiss()
                    controller.playDrive(episode, selected, copyFirst = copy, cache = cache, transcode = transcode)
                }, close = returnToSources)
            return@Column
        }
        val transfer = navigation.transfer
        if (transfer != null) {
            ShareTransferPane(media, detail, focus, transfer, enabled, navigation, visible, ::select, ::showMatches,
                play = { episode, file ->
                    dismiss()
                    controller.playDrive(episode, file)
                })
            return@Column
        }
        if (document != null) {
            key(document) { DocumentPane(document, media.index, navigation, index, detail.subject) }
            return@Column
        }
        AnimeChoiceStrip(listOf("匹配", "目录", "分享与导入"), tab, { navigation.tab = it })
        when (tab) {
            0 -> {
                val all = navigation.all || focus == null
                val files = remember(snapshot.items, all, focus?.id, enabled) {
                    snapshot.items.filter { row -> (all || row.episodeId == focus?.id) && enabled.any { it.id == row.file.accountId } }
                }
                val busy = snapshot.running.isNotEmpty()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (busy) MotionBusyIndicator(Modifier.size(15.dp), strokeWidth = 1.5.dp)
                    AnimeQuietLabel(snapshot.summary(enabled.size, files.size, focus), Modifier.weight(1f).padding(start = 6.dp))
                    if (focus != null) MotionTextButton({ navigation.all = !all }) { Text(if (all) "只看本集" else "全部文件") }
                    MotionIconButton({ controller.refreshDrives() }, Modifier.size(44.dp), enabled = !busy,
                        tooltip = "刷新网盘片源") { Icon(Icons.Outlined.Refresh, "刷新网盘片源", Modifier.size(20.dp)) }
                }
                AnimeScrollableList(Modifier.weight(1f), state = if (all) navigation.allMatches else navigation.matches,
                    contentPadding = PaddingValues(bottom = 16.dp)) {
                    snapshot.failures.forEach { (id, reason) ->
                        item(key = "failure-$id") {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                AnimeQuietLabel((accounts.firstOrNull { it.id == id }?.label ?: "网盘") + " · " + reason,
                                    Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
                                if (id != "preference") MotionTextButton({ controller.refreshDrives(id) },
                                    enabled = id !in snapshot.running) { Text("重试") }
                            }
                        }
                    }
                    if (index.fromDocuments.isNotEmpty()) item(key = "document-matches") {
                        AnimePaneChoice("文档中有 ${index.fromDocuments.size} 条相关分享", false, {
                            navigation.tab = 2
                            val first = index.fromDocuments.first().url
                            navigation.expandedLink = first
                            val documents = media.index.documents.catalog.value.sources.size
                            val headerSize = if (documents == 0) 2 else 3 + documents
                            navigation.shares.requestScrollToItem(headerSize + index.rows.indexOfFirst { it.url == first })
                        }, Icons.Outlined.Description, detail = index.fromDocuments.first().label)
                    }
                    if (files.isEmpty() && !busy && index.fromDocuments.isEmpty()) item {
                        if (enabled.isEmpty()) AnimeMessage("还没有启用网盘", "可添加本机授权账号，或从分享页导入链接。",
                            action = "管理账号", icon = Icons.Outlined.Cloud, onAction = ::manage)
                        else AnimeMessage("未找到匹配文件", "可在目录中选择视频，再指定对应集数。",
                            action = "浏览目录", icon = Icons.Outlined.Folder, onAction = { navigation.tab = 1 })
                    }
                    items(files, key = { it.file.key }) { candidate ->
                        val account = enabled.first { it.id == candidate.file.accountId }
                        AnimePaneChoice(candidate.file.name, false, { select(candidate) }, detail = candidate.description(account))
                    }
                }
            }
            1 -> DriveFolderPicker(media, detail, enabled, navigation, ::select, ::showMatches)
            else -> SharePicker(media, detail, index, navigation, retry = { media.index.watch(detail, true) },
                select = ::select, showMatches = ::showMatches)
        }
    }
}

@Composable
private fun ColumnScope.DriveActions(detail: AnimeDetail, focus: AnimeEpisode?, item: MediaAsset, owner: CloudAccount,
    candidates: List<MediaAsset>, controller: AnimeController, media: CloudMedia,
    play: (AnimeEpisode, Boolean, Boolean, Boolean) -> Unit, close: () -> Unit) {
    val episodes = detail.episodes
    var episodeId by remember(item.file.key) { mutableStateOf(item.episodeId ?: focus?.id) }
    val chosen = episodes.firstOrNull { it.id == episodeId && it.subjectId == detail.subject.id }
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    val batch = remember(item.file, candidates, detail) {
        val folder = item.file.path.substringBeforeLast('/')
        val byEpisode = candidates.filter { it.file.accountId == owner.id && it.file.path.substringBeforeLast('/') == folder &&
            it.episodeId != null && (it.confirmed || it.confidence == Confidence.HIGH) }.groupBy { it.episodeId }
        episodes.mapNotNull { ep ->
            val rows = byEpisode[ep.id].orEmpty()
            (rows.singleOrNull { it.confirmed } ?: rows.singleOrNull())?.let { ep to it }
        }
    }
    var reviewBatch by remember(batch) { mutableStateOf(false) }
    var cache by remember { mutableStateOf(controller.state.value.driveCacheRequested) }
    var inspecting by remember(item.file.key) { mutableStateOf(false) }
    var measurement by remember(item.file.key) { mutableStateOf<String?>(null) }
    val capabilities = remember(owner) { runCatching { media.accounts.provider(owner.id).capabilities }
        .getOrDefault(emptySet()) }
    val copy = owner.importDir.isNotEmpty() && CloudCapability.COPY in capabilities
    var details by remember(item.file.key) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    AnimeScrollableList(Modifier.weight(1f, fill = false)) {
        item {
            Text(item.file.name, style = MaterialTheme.typography.titleSmall, maxLines = if (details) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimeQuietLabel(item.description(owner), Modifier.weight(1f))
                MotionTextButton({ details = !details }) { Text(if (details) "收起" else "文件详情") }
            }
            if (details) {
                item.metadata().takeIf(String::isNotEmpty)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                Text(item.file.path.substringBeforeLast('/').ifEmpty { "/" }, style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            AnimeSectionTitle(chosen?.let { animeEpisodeLabel(it) } ?: "请选择这份文件对应的剧集",
                chosen?.title?.takeIf { it.isNotBlank() })
            val position = rememberLazyListState(episodes.indexOfFirst { it.id == chosen?.id }.coerceAtLeast(0))
            LazyRow(state = position) {
                items(episodes, key = { it.id }) { ep ->
                    if (ep == chosen) MotionOutlinedButton(onClick = { episodeId = ep.id }) { Text(animeEpisodeLabel(ep)) }
                    else MotionTextButton(onClick = { episodeId = ep.id }) { Text(animeEpisodeLabel(ep)) }
                }
            }
            if (episodes.isEmpty()) AnimeQuietLabel("当前作品没有可对应的剧集，待目录载入后再选择")
            if (chosen != null && item.episodeId != null && item.episodeId != chosen.id)
                AnimeQuietLabel("与当前匹配结果不同，确认后会改为所选剧集")
            if (error != null) Text(error.orEmpty(), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (chosen != null) {
            item {
                if (focus != null && focus.id != chosen.id)
                    AnimeQuietLabel("当前查看的是" + animeEpisodeLabel(focus) + "，将切换至" + animeEpisodeLabel(chosen))
                if (owner.autoImport) AnimeQuietLabel("原文件播放前自动转存至 " + owner.importDir)
                AnimeChoiceStrip(listOf("原文件流播", "边下边播"), if (cache) 1 else 0, { cache = it == 1 })
                AnimeQuietLabel(if (cache) "按需缓存原文件，方便拖动回看" else "按需读取，不写入播放器磁盘缓存",
                    Modifier.padding(vertical = 6.dp))
                MotionButton({ play(chosen, false, cache, false) }, Modifier.fillMaxWidth(), enabled = !saving) {
                    Icon(Icons.Outlined.PlayArrow, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (owner.autoImport) "转存并播放原文件" else "播放原文件")
                }
                if (CloudCapability.TRANSCODE in capabilities) AnimePaneChoice("网盘转码", false,
                    { play(chosen, false, false, true) }, Icons.Outlined.PlayCircle,
                    detail = if (owner.autoImport) "服务商提供，非原文件 · 不转存" else "服务商提供，非原文件", enabled = !saving)
                if (copy && !owner.autoImport) AnimePaneChoice("转存并播放", false,
                    { play(chosen, true, cache, false) }, Icons.Outlined.CloudUpload,
                    detail = "复制到 " + owner.importDir + "，保留原件", enabled = !saving)
                AnimePaneChoice("完整下载本集", false, {
                    controller.downloadDrive(detail, listOf(chosen to item)); close()
                }, Icons.Outlined.Download, detail = "加入番剧下载队列，同时保存匹配的外挂字幕", enabled = !saving)
                if (details) MotionTextButton(enabled = !inspecting, onClick = {
                    inspecting = true
                    scope.launch {
                        try {
                            val opened = media.resolve(detail, chosen, item)
                            val sample = withContext(Dispatchers.IO) {
                                inspectAnimeMediaBeforePlayback(opened.asset, expectedDurationMs = chosen.durationMs)
                            }
                            measurement = listOfNotNull("支持区间读取",
                                sample.headerHeight?.let { "媒体头 ${it}p" },
                                sample.sampleBytesPerSecond?.let { "抽样 " + formatDecimal(it / 1048576.0, 2) + " MiB/s" },
                                sample.failure).joinToString(" · ")
                        } catch (cancel: CancellationException) { throw cancel }
                        catch (failure: Exception) { measurement = failure.driveMessage() }
                        finally { inspecting = false }
                    }
                }) {
                    if (inspecting) MotionBusyIndicator(Modifier.size(14.dp), strokeWidth = 1.5.dp)
                    Text(if (inspecting) " 正在读取媒体信息" else "查看实际读取能力")
                }
                measurement?.let { AnimeQuietLabel(it) }
                MotionTextButton(enabled = !saving, onClick = {
                    saving = true
                    scope.launch {
                        try {
                            media.discovery.confirm(detail, chosen.id, item)
                            close()
                        } catch (cancel: CancellationException) { throw cancel }
                        catch (failure: Exception) { error = failure.driveMessage() }
                        finally { saving = false }
                    }
                }) { Text(if (saving) "正在保存" else "只保存剧集对应") }
            }
        }
        if (batch.size > 1) item {
            MotionTextButton(onClick = { reviewBatch = !reviewBatch }) {
                Text(if (reviewBatch) "收起批量下载" else "批量下载同目录的 ${batch.size} 集")
            }
        }
        if (reviewBatch) {
            items(batch) { (ep, file) -> AnimeQuietLabel(animeEpisodeLabel(ep) + " · " + file.file.name) }
            item {
                MotionOutlinedButton(onClick = { controller.downloadDrive(detail, batch); close() }) {
                    Text("确认加入下载队列")
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.DriveFolderPicker(media: CloudMedia, detail: AnimeDetail, accounts: List<CloudAccount>,
    navigation: CloudNavigation, select: (MediaAsset) -> Unit, showMatches: () -> Unit) {
    val account = accounts.firstOrNull { it.id == navigation.accountId } ?: accounts.firstOrNull()
    if (account == null) {
        AnimeMessage("请先启用网盘", action = "管理账号", icon = Icons.Outlined.Cloud,
            onAction = { navigation.settings = DriveSettingsNavigation() })
        return
    }
    if (accounts.size > 1) AnimeChoiceStrip(accounts.map { it.label }, accounts.indexOf(account),
        { navigation.accountId = accounts[it].id })
    val folder = navigation.folder?.takeIf { it.account == account } ?: remember(account) {
        DriveFolder(account, account.root)
    }
    SideEffect { if (navigation.folder !== folder) navigation.folder = folder }
    key(folder) {
        val scope = rememberCoroutineScope()
        val path = folder.path
        var retry by remember { mutableIntStateOf(0) }
        var loading by remember { mutableStateOf(true) }
        var matching by remember { mutableStateOf(false) }
        var message by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(retry) {
            loading = true
            message = null
            try {
                folder.contents = withContext(Dispatchers.Default) {
                    media.accounts.provider(account.id).list(path).files.filter { it.directory || it.isVideo || it.isSubtitle }
                        .sortedWith(compareBy<CloudFile> { !it.directory }.thenBy { it.name.lowercase() })
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) { message = failure.driveMessage() }
            finally { loading = false }
        }
        fun submit(block: suspend () -> Unit) {
            if (matching) return
            matching = true
            scope.launch {
                try { block() }
                catch (cancel: CancellationException) { throw cancel }
                catch (failure: Exception) { message = failure.driveMessage() }
                finally { matching = false }
            }
        }
        val directory = folder.contents
        val rows = remember(directory) { directory.orEmpty().filterNot { it.isSubtitle } }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (folder.parent != null) MotionTextButton({ navigation.folder = folder.parent }) { Text("上级") }
            AnimeQuietLabel(path, Modifier.weight(1f))
            if (loading || matching) Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                MotionBusyIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
            } else MotionIconButton({ retry++ }, Modifier.size(44.dp), tooltip = "刷新目录") {
                Icon(Icons.Outlined.Refresh, "刷新目录", Modifier.size(20.dp))
            }
        }
        AnimeScrollableList(Modifier.weight(1f), state = folder.scroll, contentPadding = PaddingValues(bottom = 16.dp)) {
            if (message != null) item(key = "error") {
                Text(message.orEmpty() + if (directory != null) " · 保留上次目录" else "",
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
            }
            if (directory != null) {
                if (rows.isEmpty()) item { AnimeQuietLabel("没有子目录或视频文件") }
                else item(key = "match") {
                    MotionOutlinedButton(onClick = { submit {
                        media.discovery.addFolder(detail, account.id, path)
                        showMatches()
                    } }, enabled = !matching) { Text(if (matching) "正在匹配" else "将此目录与本作匹配") }
                }
                items(rows, key = { it.path }) { file ->
                    AnimePaneChoice(file.name, false, {
                        if (file.directory) navigation.folder = DriveFolder(account, file.path, folder)
                        else submit {
                            val candidate = withContext(Dispatchers.Default) {
                                DriveMatching(detail).match(directory.filter { it.isSubtitle || it == file }, emptySet()) { true }
                                    .firstOrNull()
                            }
                            if (candidate != null && navigation.folder === folder &&
                                media.account(account.id) == account) select(candidate)
                            else message = "文件不可用，请刷新目录"
                        }
                    }, icon = if (file.directory) Icons.Outlined.Folder else Icons.Outlined.PlayCircle, enabled = !matching)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.SharePicker(media: CloudMedia, detail: AnimeDetail, results: IndexState,
    navigation: CloudNavigation, retry: () -> Unit,
    select: (MediaAsset) -> Unit, showMatches: () -> Unit) {
    val scope = rememberCoroutineScope()
    val input = navigation.address
    val code = navigation.code
    var message by remember { mutableStateOf<String?>(null) }
    var running by remember { mutableStateOf(false) }
    fun submit(block: suspend () -> Unit) {
        if (running) return
        running = true
        message = null
        scope.launch {
            try { block() }
            catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) { message = failure.driveMessage() }
            finally { running = false }
        }
    }
    fun link(url: String) = submit {
        val file = media.importMounted(detail, url.trim())
        if (file == null) showMatches() else select(file)
    }
    val manual = remember(input, code) { manualShare(detail.subject.title, input, code) }
    val saved = results.saved.mapTo(mutableSetOf()) { it.url }
    val rows = results.rows
    val catalog by media.index.documents.catalog.collectAsStateWithLifecycle()
    val isDocument = remember(manual) { isDocumentPage(manual.url) }
    fun openDocument(url: String) {
        navigation.openDocument(catalog.sources.firstOrNull { it.url == url } ?: DocumentSource(url))
    }
    AnimeScrollableList(Modifier.weight(1f), state = navigation.shares, contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item(key = "share-header") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MotionTextButton({ navigation.importing = !navigation.importing }) {
                    Text(if (navigation.importing) "收起导入" else "导入链接、目录或文档")
                }
                if (running || results.busy) MotionBusyIndicator(Modifier.size(15.dp), strokeWidth = 1.5.dp)
            }
            if (navigation.importing) {
                AnimeTextField(input, { navigation.address = it }, "分享内容或 HTTPS 地址", enabled = !running,
                    emptyHint = "粘贴金山文档、网盘分享或目录链接")
                if (isDocument) {
                    AnimeQuietLabel("金山文档 · 打开后可收录到本机，自动匹配其他番剧")
                    MotionButton({ openDocument(manual.url) }, Modifier.fillMaxWidth(), enabled = !running) { Text("打开文档") }
                } else if (input.isNotBlank()) {
                    if (manual.url != input.trim() && manual.host.isNotEmpty())
                        AnimeQuietLabel("已识别 " + manual.host + if (manual.code.isNotBlank()) " 和提取码" else "")
                    CloudSecretInput(code, "提取码（可选）", !running) { navigation.code = it }
                    if (manual.route() == null)
                        AnimeQuietLabel("此地址未识别出可用的转存方式。已授权的目录仍可匹配。")
                    Row {
                        if (manual.route() != null) MotionTextButton({ navigation.transfer = manual }, enabled = !running) {
                            Text("转存")
                        }
                        MotionTextButton(onClick = { link(manual.url) }, enabled = !running) { Text("匹配挂载") }
                        MotionTextButton(onClick = { submit {
                            media.index.bookmark(detail.subject.id, manual)
                            navigation.address = ""
                            navigation.code = ""
                            navigation.importing = false
                            message = "已保存到本机"
                        } }, enabled = !running) { Text("保存链接") }
                    }
                } else AnimeQuietLabel("支持金山文档、已挂载目录、OneDrive 分享和视频直链。" +
                    if (quarkShareAvailable) "夸克分享需授权官方工具。" else "其他链接可保存到本机。")
            }
            if (catalog.unavailable) AnimeQuietLabel("无法读取文档索引，请解锁系统凭据后重启漫流")
            message?.let { AnimeQuietLabel(it) }
        }
        if (catalog.sources.isNotEmpty()) {
            item(key = "document-heading") { AnimeSectionTitle("我的文档", "仅本机 · 打开原文可更新已加载的内容") }
            items(catalog.sources, key = { "doc-" + dev.mangaflow.anime.sources.animeHash(it.url) }) { source ->
                AnimePaneChoice(source.title, false, { navigation.openDocument(source) }, Icons.Outlined.Description,
                    count = "${source.links.size} 条")
            }
        }
        item(key = "share-results") {
            AnimeSectionTitle("分享线索", when {
                results.busy -> "正在搜索"
                results.error != null -> results.error
                results.fromDocuments.isNotEmpty() -> "文档中找到 ${results.fromDocuments.size} 条相关分享，请核对作品和季度"
                media.index.endpoint.isBlank() -> if (rows.isNotEmpty()) "已保存到本机" else "可导入金山文档，也可在网盘账号中添加 PanSou 服务"
                else -> "${results.hits.size} 条索引结果"
            }) {
                if (media.index.endpoint.isNotBlank())
                    MotionTextButton(onClick = retry, enabled = !results.busy) { Text("刷新") }
            }
        }
        items(rows, key = { dev.mangaflow.anime.sources.animeHash(it.url) }) { hit ->
            val expanded = navigation.expandedLink == hit.url
            val bookmarked = hit.url in saved
            val fromDocument = results.fromDocuments.any { it.url == hit.url }
            val document = isDocumentPage(hit.url)
            Column {
                AnimePaneChoice(hit.label.ifBlank { hit.host }, expanded, { navigation.expandedLink = if (expanded) null else hit.url },
                    detail = listOfNotNull("文档".takeIf { fromDocument }, hit.type, hit.host,
                        "已保存".takeIf { bookmarked }).joinToString(" · "))
                if (expanded) {
                    SelectionContainer {
                        Text(hit.url + if (hit.code.isBlank()) "" else "\n提取码 " + hit.code, style = MaterialTheme.typography.bodySmall)
                    }
                    val route = hit.route()
                    val supported = route != null && (route != ShareRoute.QUARK || quarkShareAvailable)
                    if (!document && !supported) AnimeQuietLabel("本机暂不支持该分享转存，已有文件可从网盘目录播放。")
                    Row {
                        if (document) MotionTextButton({ openDocument(hit.url) }, enabled = !running) { Text("打开文档") }
                        else if (supported) MotionTextButton({ navigation.transfer = hit }, enabled = !running) {
                            Text("转存")
                        }
                        if (fromDocument) MotionTextButton(navigation::browseDrive, enabled = !running) { Text("网盘目录") }
                        else if (!document) MotionTextButton(onClick = { link(hit.url) }, enabled = !running) { Text("匹配挂载") }
                        MotionTextButton(onClick = { submit {
                            media.index.bookmark(detail.subject.id, hit, remove = bookmarked)
                        } }, enabled = !running) { Text(if (bookmarked) "移除收藏" else "保存链接") }
                    }
                }
            }
        }
    }
}

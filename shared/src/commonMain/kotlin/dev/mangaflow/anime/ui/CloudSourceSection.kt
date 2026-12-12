package dev.mangaflow.anime.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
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
import dev.mangaflow.ui.motion.*
import kotlinx.coroutines.*

/** Selection and scroll state belong to this visit, including return from provider sign-in. */
internal class CloudNavigation {
    var provider by mutableStateOf<String?>(null)
    var selected by mutableStateOf<MediaAsset?>(null)
    var website by mutableStateOf<CloudShareWebsite?>(null)
    var hint by mutableStateOf<ShareHint?>(null)
    var quark by mutableStateOf<QuarkShareVisit?>(null)
    var transfer by mutableStateOf<ShareHint?>(null)
    var folder by mutableStateOf<DriveFolder?>(null)
    val resources = LazyListState()

    fun open(hint: ShareHint, website: CloudShareWebsite) {
        this.hint = hint
        this.website = website
        quark = hint.quarkLink()?.let(::QuarkShareVisit)
    }

    fun back(): Boolean {
        when {
            selected != null -> selected = null
            folder != null -> folder = folder?.parent
            transfer != null -> transfer = null
            website != null -> {
                if (quark?.back() == true) return true
                quark = null
                website = null
                hint = null
            }
            else -> return false
        }
        return true
    }
}

internal class DriveFolder(val account: CloudAccount, val path: String, val parent: DriveFolder? = null) {
    val scroll = LazyListState()
    var contents by mutableStateOf<List<CloudFile>?>(null)
}

@Composable
internal fun CloudSourceSection(controller: AnimeController, detail: AnimeDetail, focus: AnimeEpisode?,
    dismiss: () -> Unit, open: () -> Unit) {
    val projection by controller.driveResults.collectAsStateWithLifecycle()
    val indexed by controller.indexResults.collectAsStateWithLifecycle()
    val snapshot = projection?.takeIf { it.first == detail.subject.id }?.second ?: SearchSnapshot()
    val index = indexed?.takeIf { it.first == detail.subject.id }?.second ?: IndexState(busy = true)
    val downloads by controller.downloads.state.collectAsStateWithLifecycle()
    val local = downloads.entries.firstOrNull { it.status == AnimeDownloadStatus.COMPLETED &&
        it.subject.id == detail.subject.id && it.episode.id == focus?.id }
    val fileCount = remember(snapshot.items, focus?.id) {
        snapshot.items.count { focus == null || it.episodeId == focus.id && it.confidence != Confidence.LOW }
    }
    val shareCount = remember(index.rows) { index.rows.count { it.website != null } }
    val status = buildList {
        if (fileCount > 0) add(if (focus == null) "$fileCount 个文件" else "本集 $fileCount 个文件")
        if (shareCount > 0) add("$shareCount 个分享")
        if (index.busy || snapshot.running.isNotEmpty()) add("查找中")
        else if (isEmpty() && (index.error != null || snapshot.failures.isNotEmpty())) add("查找未完成，可重试")
    }.joinToString(" · ").ifBlank { null }
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        if (local != null) AnimePaneChoice("播放已下载文件", false,
            { dismiss(); controller.playDownload(local.id) }, Icons.Outlined.DownloadDone)
        AnimePaneChoice("网盘播放与下载", false, open, Icons.Outlined.Cloud, detail = status)
    }
}

@Composable
internal fun ColumnScope.CloudSourceBrowser(controller: AnimeController, detail: AnimeDetail, focus: AnimeEpisode?,
    media: CloudMedia, navigation: CloudNavigation, visible: Boolean, back: () -> Unit, dismiss: () -> Unit) {
    val accounts by media.accounts.accounts.collectAsStateWithLifecycle()
    val enabled = remember(accounts) { accounts.filter { it.enabled } }
    val projection by controller.driveResults.collectAsStateWithLifecycle()
    val indexed by controller.indexResults.collectAsStateWithLifecycle()
    val snapshot = projection?.takeIf { it.first == detail.subject.id }?.second ?: SearchSnapshot()
    val index = indexed?.takeIf { it.first == detail.subject.id }?.second ?: IndexState(busy = true)
    val selected = navigation.selected
    val folder = navigation.folder
    val website = navigation.website
    val transfer = navigation.transfer
    val hint = navigation.hint
    val quark = navigation.quark
    fun showMatches() {
        navigation.folder = null
        navigation.transfer = null
        navigation.quark = null
        navigation.website = null
        navigation.hint = null
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        MotionIconButton(back, Modifier.size(44.dp), tooltip = "返回上一级") {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(when {
                selected != null -> "网盘文件"
                folder != null -> "网盘目录"
                transfer != null -> "转存到网盘"
                website != null -> website.provider
                else -> "网盘播放与下载"
            }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            AnimeQuietLabel(listOfNotNull(focus?.let { animeEpisodeLabel(it) }, detail.subject.title).joinToString(" · "))
        }
        if (selected == null && folder == null && website == null && transfer == null) {
            if (index.busy || snapshot.running.isNotEmpty()) {
                Box(Modifier.size(44.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    contentAlignment = Alignment.Center) {
                    MotionBusyIndicator(Modifier.size(17.dp), strokeWidth = 1.5.dp)
                }
            } else MotionIconButton({ controller.refreshDrives() }, Modifier.size(44.dp), tooltip = "重新查找网盘资源") {
                Icon(Icons.Outlined.Refresh, "重新查找网盘资源", Modifier.size(20.dp))
            }
        }
        MotionIconButton(dismiss, Modifier.size(44.dp), tooltip = "关闭来源面板") {
            Icon(Icons.Outlined.Close, "关闭", Modifier.size(20.dp))
        }
    }
    Column(Modifier.fillMaxWidth().weight(1f, fill = website != null || folder != null || transfer != null)
        .padding(horizontal = 16.dp)
        .mediaSettingsPage(selected?.file?.key ?: folder ?: transfer ?: website ?: "resources", true)) {
        when {
            selected != null -> {
                val owner = enabled.firstOrNull { it.id == selected.file.accountId }
                if (owner == null) AnimeMessage("此文件暂时不可用", action = "返回资源", onAction = back)
                else CloudFileActions(detail, focus, selected, owner, controller, dismiss, back)
            }
            folder != null -> DriveFolderPicker(media, detail, folder, navigation, ::showMatches)
            transfer != null -> ShareTransferPane(media, detail, focus, transfer, enabled, navigation, visible,
                select = { navigation.selected = it }, showMatches = ::showMatches,
                play = { episode, file ->
                    dismiss()
                    controller.playDrive(episode, file)
                })
            quark != null && website != null -> QuarkSharePane(controller, detail, focus, media.quarkShares,
                quark, website, visible, dismiss)
            website != null -> CloudSharePane(controller, detail, focus, website, back, dismiss,
                onTransfer = hint?.takeIf { it.transferAccounts(enabled).isNotEmpty() }?.let { source ->
                    { navigation.transfer = source }
                })
            else -> CloudResources(detail, focus, snapshot, index, enabled, navigation,
                retry = { controller.refreshDrives(it) },
                play = { episode, file ->
                    dismiss()
                    controller.playDrive(episode, file, allowAutomaticCopy = false)
                })
        }
    }
}

@Composable
private fun ColumnScope.DriveFolderPicker(media: CloudMedia, detail: AnimeDetail, folder: DriveFolder,
    navigation: CloudNavigation, showMatches: () -> Unit) {
    val account = folder.account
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
                                media.account(account.id) == account) navigation.selected = candidate
                            else message = "文件不可用，请刷新目录"
                        }
                    }, icon = if (file.directory) Icons.Outlined.Folder else Icons.Outlined.PlayCircle, enabled = !matching)
                }
            }
        }
    }
}

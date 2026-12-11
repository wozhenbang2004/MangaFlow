package dev.mangaflow.anime.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.anime.AnimeController
import dev.mangaflow.anime.AnimeDetail
import dev.mangaflow.anime.AnimeEpisode
import dev.mangaflow.anime.cloud.*
import dev.mangaflow.anime.sources.animeHash
import dev.mangaflow.galgame.GalWebsiteContent
import dev.mangaflow.galgame.WebsiteNavigation
import dev.mangaflow.galgame.WebsiteMedia
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.openPlatformUrl
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.copyText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ColumnScope.CloudResources(detail: AnimeDetail, focus: AnimeEpisode?, snapshot: SearchSnapshot,
    index: IndexState, accounts: List<CloudAccount>, navigation: CloudNavigation, refresh: () -> Unit) {
    val owners = remember(accounts) { accounts.associateBy { it.id } }
    val files = remember(snapshot.items, owners, focus?.id) {
        snapshot.items.filter { it.file.accountId in owners }
            .sortedBy { if (focus != null && it.episodeId == focus.id) 0 else 1 }
    }
    val shares = remember(index.rows) {
        index.rows.mapNotNull { hint ->
            hint.website?.let { hint to it }
        }
    }
    val loading = index.busy || snapshot.running.isNotEmpty()
    AnimeScrollableList(Modifier.weight(1f, fill = false), state = navigation.resources,
        contentPadding = PaddingValues(bottom = 12.dp)) {
        if (files.isEmpty() && shares.isEmpty()) item {
            AnimeQuietLabel(when {
                loading -> "正在查找网盘资源…"
                index.error != null -> index.error
                else -> "暂未找到网盘资源"
            }, Modifier.padding(vertical = 12.dp))
        }
        items(files, key = { "file-" + it.file.key }) { file ->
            val owner = owners.getValue(file.file.accountId)
            val episode = detail.episodes.firstOrNull { it.id == file.episodeId }
            val caption = listOfNotNull(owner.kind.label, episode?.let(::animeEpisodeLabel),
                file.quality.height?.let { "${it}p" }).joinToString(" · ")
            AnimePaneChoice(file.file.name, false, { navigation.selected = file }, Icons.Outlined.Cloud, detail = caption)
        }
        items(shares, key = { (_, website) -> "share-" + animeHash(website.identity) }) { (hint, website) ->
            val title = hint.label.lineSequence().firstOrNull { it.isNotBlank() } ?: detail.subject.title
            AnimePaneChoice(title, false, { navigation.open(hint, website) }, Icons.Outlined.Cloud,
                detail = website.provider)
        }
        if (loading || index.error != null || files.isEmpty() && shares.isEmpty()) item {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                val status = when {
                    loading && (files.isNotEmpty() || shares.isNotEmpty()) -> "正在查找更多资源"
                    !loading && shares.isNotEmpty() && index.error != null -> "已保留可用资源"
                    else -> null
                }
                if (status != null) AnimeQuietLabel(status, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
                if (!loading) MotionTextButton(refresh) { Text("重新查找") }
            }
        }
    }
}

@Composable
internal fun ColumnScope.CloudFileActions(detail: AnimeDetail, focus: AnimeEpisode?, item: MediaAsset,
    owner: CloudAccount, controller: AnimeController, dismiss: () -> Unit, back: () -> Unit) {
    var selected by remember(item.file.key) { mutableStateOf(item.episodeId ?: focus?.id) }
    val episode = detail.episodes.firstOrNull { it.id == selected }
    AnimeScrollableList(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(bottom = 12.dp)) {
        item {
            Text(item.file.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            AnimeQuietLabel(owner.kind.label, Modifier.padding(top = 4.dp))
            CloudEpisodeChooser(detail, selected, { selected = it })
            CloudVideoActions(episode != null,
                play = {
                    episode?.let { current ->
                        dismiss()
                        controller.playDrive(current, item, allowAutomaticCopy = false)
                    }
                },
                download = {
                    episode?.let { current ->
                        controller.downloadDrive(detail, listOf(current to item))
                        back()
                    }
                })
        }
    }
}

/** Resource identity and the user's pending episode stay visible while the provider logs in. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.CloudSharePane(controller: AnimeController, detail: AnimeDetail,
    website: CloudShareWebsite, back: () -> Unit, dismiss: () -> Unit, onTransfer: (() -> Unit)? = null) {
    val context = LocalMangaContext.current
    val scope = rememberCoroutineScope()
    var loading by remember(website) { mutableStateOf(true) }
    var reload by remember(website) { mutableIntStateOf(0) }
    var webError by remember(website) { mutableStateOf<String?>(null) }
    var jump by remember(website) { mutableStateOf<WebsiteNavigation?>(null) }
    var signingIn by remember(website) { mutableStateOf(false) }
    var loginReturned by remember(website) { mutableStateOf(false) }
    var copied by remember(website) { mutableStateOf(false) }
    var video by remember(website) { mutableStateOf<SharedVideo?>(null) }
    var selected by remember(website) { mutableStateOf<String?>(null) }
    var busy by remember(website) { mutableStateOf(false) }
    var actionError by remember(website) { mutableStateOf<String?>(null) }
    val episode = detail.episodes.firstOrNull { it.id == selected }
    fun useFile(download: Boolean) {
        val file = video ?: return
        val current = episode ?: return
        if (busy) return
        busy = true
        actionError = null
        scope.launch {
            try {
                controller.useSharedVideo(current, file, website.provider, download)
                if (download) back() else dismiss()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                actionError = failure.driveMessage()
            } finally {
                busy = false
            }
        }
    }

    fun returnToResource(confirmed: Boolean) {
        loginReturned = confirmed
        signingIn = false
        webError = null
        jump = WebsiteNavigation(website.url)
    }

    val file = video
    if (file != null) {
        AnimeScrollableList(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(bottom = 12.dp)) {
            item {
                Text(file.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                CloudEpisodeChooser(detail, selected, { selected = it }, enabled = !busy)
                CloudVideoActions(episode != null && !busy, play = { useFile(false) }, download = { useFile(true) })
                if (busy) AnimeQuietLabel("正在准备视频…")
                actionError?.let { AnimeQuietLabel(it) }
                MotionTextButton({ video = null }, enabled = !busy) { Text("返回网盘页面") }
            }
        }
    } else {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (signingIn) {
                MotionTextButton({ returnToResource(false) }) { Text("返回这个资源") }
            } else if (!loginReturned || webError != null) {
                MotionTextButton({
                    signingIn = true
                    webError = null
                    jump = WebsiteNavigation(website.signInUrl)
                }) { Text("登录${website.provider}") }
            }
            if (!signingIn && website.code.isNotEmpty()) {
                MotionTextButton({
                    copied = copyText(context, "网盘提取码", website.code)
                    if (!copied) webError = "无法复制，请手动输入提取码"
                }) { Text(if (copied) "提取码已复制" else "复制提取码") }
            }
            if (webError != null || signingIn) {
                MotionTextButton({
                    val url = if (signingIn) website.signInUrl else website.url
                    if (!openPlatformUrl(context, url)) webError = "无法打开官方网盘"
                }) { Text("在官方网盘中打开") }
            }
            if (!signingIn && onTransfer != null) MotionTextButton(onTransfer) { Text("转存") }
            if (webError != null) MotionIconButton({
                webError = null
                reload++
            }, Modifier.size(44.dp), tooltip = "重试打开网页") {
                Icon(Icons.Outlined.Refresh, "重试")
            }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        webError?.let { AnimeQuietLabel(it, Modifier.padding(vertical = 4.dp)) }
    }
    // Keep the authorized page alive while the user picks an episode for its file.
    GalWebsiteContent(website.url, Modifier.fillMaxWidth().then(if (file == null) Modifier.weight(1f) else Modifier.height(1.dp)),
        backRequest = 0, reloadRequest = reload, onState = { active, _ -> loading = active },
        onDownload = { url, name, session ->
            if (!signingIn && video == null) {
                val match = DriveMatching(detail).match(listOf(CloudFile("", "/$name")), emptySet()) { false }
                    .singleOrNull()?.takeIf { it.confidence == Confidence.HIGH }
                selected = match?.episodeId ?: detail.episodes.singleOrNull()?.id
                video = SharedVideo(url, name, session?.headersFor(url).orEmpty())
            }
        }, onError = { webError = it },
        media = WebsiteMedia.ANIME,
        allowPage = website::allows,
        navigation = jump,
        onPage = { address -> if (signingIn && website.accountPage(address)) returnToResource(true) })
}

@Composable
internal fun CloudEpisodeChooser(detail: AnimeDetail, selected: String?, onSelect: (String) -> Unit, enabled: Boolean = true) {
    val episodes = detail.episodes
    var editing by remember { mutableStateOf(false) }
    val selectedEpisode = episodes.firstOrNull { it.id == selected }
    val showEpisodes = editing || selectedEpisode == null
    if (selectedEpisode != null) Row(verticalAlignment = Alignment.CenterVertically) {
        AnimeQuietLabel(animeEpisodeLabel(selectedEpisode), Modifier.weight(1f))
        if (episodes.size > 1) MotionTextButton({ editing = !editing }, enabled = enabled) {
            Text(if (editing) "收起" else "换集")
        }
    }
    if (showEpisodes) {
        if (selectedEpisode == null) AnimeQuietLabel(if (episodes.isEmpty()) "剧集列表还在加载" else "选择这个视频对应的集数")
        LazyRow(state = rememberLazyListState(episodes.indexOfFirst { it.id == selected }.coerceAtLeast(0))) {
            items(episodes, key = { it.id }) { ep ->
                MotionTextButton({ onSelect(ep.id); editing = false }, enabled = enabled) { Text(animeEpisodeLabel(ep)) }
            }
        }
    }
}

@Composable
internal fun CloudVideoActions(enabled: Boolean, play: () -> Unit, download: () -> Unit,
    playLabel: String = "在线播放", downloadLabel: String = "下载") {
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        MotionButton(play, Modifier.weight(1f), enabled) { Text(playLabel) }
        MotionTextButton(download, enabled = enabled, modifier = Modifier.heightIn(min = 44.dp)) {
            Icon(Icons.Outlined.Download, null, Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(downloadLabel)
        }
    }
}

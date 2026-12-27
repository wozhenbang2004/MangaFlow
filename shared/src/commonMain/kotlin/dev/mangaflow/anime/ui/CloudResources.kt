package dev.mangaflow.anime.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import dev.mangaflow.ui.CatalogueKeywordField
import dev.mangaflow.ui.motion.sceneArrival
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.copyText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ColumnScope.CloudResources(detail: AnimeDetail, focus: AnimeEpisode?, snapshot: SearchSnapshot,
    index: IndexState, accounts: List<CloudAccount>, navigation: CloudNavigation,
    clock: State<Float>?, quarkStatus: QuarkLoginStatus?, active: Boolean,
    quarkSignIn: (ShareHint, CloudShareWebsite) -> Unit, retryShares: () -> Unit, retryDrive: (String) -> Unit,
    browseDrive: (CloudAccount) -> Unit, editAccount: (CloudAccount) -> Unit, play: (AnimeEpisode, MediaAsset) -> Unit) {
    val owners = remember(accounts) { accounts.associateBy { it.id } }
    val episodes = detail.episodesById
    val shares = remember(index.rows) { index.rows.mapNotNull { hint -> hint.website?.let { hint to it } } }
    val providers = remember(snapshot.items, snapshot.failures, owners, shares) {
        buildSet<String> {
            snapshot.items.forEach { file -> owners[file.file.accountId]?.let { add(it.kind.label) } }
            snapshot.failures.keys.forEach { id -> owners[id]?.let { add(it.kind.label) } }
            shares.forEach { add(it.second.provider) }
        }.sorted()
    }
    val provider = navigation.provider?.takeIf { it in providers }
    val loading = index.busy || snapshot.running.isNotEmpty()
    if (providers.size > 1) {
        AnimeChoiceStrip(listOf("全部") + providers, provider?.let { providers.indexOf(it) + 1 } ?: 0, { index ->
            navigation.provider = providers.getOrNull(index - 1)
            navigation.resources.requestScrollToItem(0)
        }, Modifier.sceneArrival(clock, 1).padding(bottom = 4.dp))
    }
    val (matches, other) = remember(snapshot.items, owners, focus?.id, provider) {
        snapshot.items.filter { file ->
            val owner = owners[file.file.accountId]
            owner != null && (provider == null || owner.kind.label == provider)
        }.partition { file ->
            if (focus == null) file.confirmed else file.episodeId == focus.id && file.confidence != Confidence.LOW
        }
    }
    val visibleShares = remember(shares, provider) { shares.filter { provider == null || it.second.provider == provider } }
    val failures = remember(snapshot.failures, owners, provider) {
        snapshot.failures.mapNotNull { (id, message) ->
            owners[id]?.takeIf { provider == null || it.kind.label == provider }?.let { it to message }
        }
    }
    val empty = matches.isEmpty() && other.isEmpty() && visibleShares.isEmpty()
    fun LazyListScope.videos(files: List<MediaAsset>, start: Int) {
        itemsIndexed(files, key = { _, asset -> "file-" + asset.file.key },
            contentType = { _, _ -> "drive-file" }) { position, file ->
            val owner = owners.getValue(file.file.accountId)
            val episode = file.episodeId?.let(episodes::get)
            val caption = remember(file, episode) {
                val quality = file.quality
                listOfNotNull(episode?.let {
                    if (file.confirmed) animeEpisodeLabel(it) else "可能是" + animeEpisodeLabel(it)
                }, quality.height?.let { it.toString() + "p" }, quality.codec.takeIf(String::isNotEmpty),
                    quality.subtitle.takeIf(String::isNotEmpty), file.file.size?.takeIf { it > 0 }?.let(::animeBytes))
                    .joinToString(" · ")
            }
            CloudResourceRow(file.file.name, owner.label.ifBlank { owner.kind.label }, caption,
                action = "播放或下载", open = { navigation.selected = file },
                modifier = Modifier.sceneArrival(clock, 2 + (start + position).coerceAtMost(3)),
                trailing = if (file.confirmed && episode != null && episode.id == focus?.id) ({
                    val label = "播放已确认的" + animeEpisodeLabel(episode)
                    MotionIconButton({ play(episode, file) }, Modifier.size(48.dp), tooltip = label) {
                        Icon(Icons.Outlined.PlayArrow, label, Modifier.size(21.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                }) else null)
        }
    }
    AnimeScrollableList(Modifier.weight(1f, fill = false), state = navigation.resources,
        contentPadding = PaddingValues(bottom = 16.dp)) {
        if (accounts.isNotEmpty()) item(key = "browse-drives") {
            LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(accounts, key = { it.id }) { owner ->
                    MotionTextButton({ browseDrive(owner) }, enabled = active) {
                        Icon(Icons.Outlined.FolderOpen, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("浏览 " + owner.label.ifBlank { owner.kind.label }, Modifier.widthIn(max = 180.dp),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        // Keep partial failures visible even when another provider already has results.
        index.error?.let { issue ->
            item(key = "lookup-error") { CloudSearchIssue(issue, retryShares, enabled = !index.busy) }
        }
        items(failures, key = { "retry-" + it.first.id }) { (owner, message) ->
            val name = owner.label.ifBlank { owner.kind.label }
            Column {
                CloudSearchIssue("$name · $message", { retryDrive(owner.id) }, enabled = owner.id !in snapshot.running)
                MotionTextButton({ editAccount(owner) }, enabled = active, modifier = Modifier.semantics {
                    contentDescription = "$name 的账号设置"
                }) { Text("账号设置") }
            }
        }
        if (empty && failures.isEmpty() && index.error == null) item(key = "empty") {
            AnimeQuietLabel(when {
                loading -> "找到资源后会陆续显示"
                provider != null -> "这个网盘暂无匹配，可切换到全部"
                else -> "试试用原名或别名搜索"
            }, Modifier.sceneArrival(clock, 1).padding(horizontal = 8.dp, vertical = 12.dp))
        }
        // A share can represent an entire season. It is never counted as a confirmed episode.
        videos(matches, 0)
        if (visibleShares.isNotEmpty()) {
            item(key = "share-heading") {
                AnimeQuietLabel(if (focus == null) "打开分享后选择视频" else "打开分享后选择本集视频",
                    Modifier.sceneArrival(clock, 1).padding(start = 8.dp, top = 6.dp, bottom = 2.dp))
            }
            itemsIndexed(visibleShares, key = { _, share -> "share-" + animeHash(share.second.identity) },
                contentType = { _, _ -> "share" }) { position, (hint, website) ->
                val nativeQuark = remember(hint) { isQuarkShare(hint) }
                CloudShareRow(hint, website, detail.subject.title, "查看分享", active = true,
                    single = visibleShares.size == 1, modifier = Modifier.sceneArrival(clock, 2 + (matches.size + position).coerceAtMost(3)),
                    trailing = if (nativeQuark && quarkStatus != null) ({
                        QuarkAccountBadge(quarkStatus, enabled = active) { quarkSignIn(hint, website) }
                    }) else null) {
                    navigation.open(hint, website)
                }
            }
        }
        if (other.isNotEmpty()) {
            item(key = "other-heading") {
                AnimeQuietLabel(if (focus == null) "待确认文件" else "其他集或待确认文件",
                    Modifier.padding(start = 8.dp, top = 8.dp))
            }
            videos(other, matches.size + visibleShares.size)
        }
    }
}

@Composable
internal fun ColumnScope.CloudFileActions(detail: AnimeDetail, focus: AnimeEpisode?, item: MediaAsset,
    owner: CloudAccount, controller: AnimeController, dismiss: () -> Unit, back: () -> Unit) {
    var selected by remember(item.file.key) { mutableStateOf(item.episodeId ?: focus?.id) }
    val episode = selected?.let(detail.episodesById::get)
    AnimeScrollableList(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(bottom = 12.dp)) {
        item {
            Text(item.file.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            AnimeQuietLabel(listOfNotNull(owner.label.ifBlank { owner.kind.label },
                item.file.size?.takeIf { it >= 0L }?.let(::animeBytes),
                item.subtitles.size.takeIf { it > 0 }?.let { "$it 条匹配字幕" }).joinToString(" · "),
                Modifier.padding(top = 4.dp))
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
internal fun ColumnScope.CloudSharePane(controller: AnimeController, detail: AnimeDetail, focus: AnimeEpisode?,
    website: CloudShareWebsite, back: () -> Unit, dismiss: () -> Unit, onTransfer: (() -> Unit)? = null,
    startAtLogin: Boolean = false) {
    val context = LocalMangaContext.current
    val scope = rememberCoroutineScope()
    var loading by remember(website) { mutableStateOf(true) }
    var reload by remember(website) { mutableIntStateOf(0) }
    var webError by remember(website) { mutableStateOf<String?>(null) }
    var jump by remember(website) { mutableStateOf<WebsiteNavigation?>(null) }
    var signingIn by remember(website) { mutableStateOf(startAtLogin) }
    var returnedFromLogin by remember(website) { mutableStateOf(false) }
    var copied by remember(website) { mutableStateOf(false) }
    var video by remember(website) { mutableStateOf<SharedVideo?>(null) }
    val file = video
    var selected by remember(file) { mutableStateOf<String?>(null) }
    var matching by remember(file) { mutableStateOf(file != null) }
    LaunchedEffect(file) {
        if (file == null) return@LaunchedEffect
        val suggested = withContext(Dispatchers.Default) {
            DriveMatching(detail).match(listOf(CloudFile("", "/${file.name}")), emptySet()) { false }
                .singleOrNull()?.takeIf { it.confidence == Confidence.HIGH }?.episodeId
        }
        selected = suggested ?: focus?.id ?: detail.episodes.singleOrNull()?.id
        matching = false
    }
    var busy by remember(website) { mutableStateOf(false) }
    var actionError by remember(website) { mutableStateOf<String?>(null) }
    val episode = selected?.let(detail.episodesById::get)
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

    fun returnToResource() {
        returnedFromLogin = true
        signingIn = false
        webError = null
        jump = WebsiteNavigation(website.url)
    }

    if (file != null) {
        AnimeScrollableList(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(bottom = 12.dp)) {
            item {
                Text(file.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (matching) AnimeQuietLabel("正在匹配集数…")
                else CloudEpisodeChooser(detail, selected, { selected = it }, enabled = !busy)
                CloudVideoActions(!matching && episode != null && !busy, play = { useFile(false) }, download = { useFile(true) })
                if (busy) AnimeQuietLabel("正在准备视频…")
                actionError?.let { AnimeQuietLabel(it) }
                MotionTextButton({ video = null }, enabled = !busy) { Text("返回网盘页面") }
            }
        }
    } else {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (signingIn) {
                MotionTextButton({ returnToResource() }) { Text("返回这个资源") }
            } else {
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
    val firstPage = if (startAtLogin) website.signInUrl else website.url
    GalWebsiteContent(firstPage, Modifier.fillMaxWidth().then(if (file == null) Modifier.weight(1f) else Modifier.height(1.dp)),
        backRequest = 0, reloadRequest = reload, onState = { active, _ -> loading = active },
        onDownload = { url, name, session ->
            if (!signingIn && video == null) {
                actionError = null
                video = SharedVideo(url, name, session?.headersFor(url).orEmpty())
            }
        }, onError = { webError = it },
        media = WebsiteMedia.ANIME,
        allowPage = website::allows,
        navigation = jump,
        onPage = { address ->
            // An account URL is only a navigation hint. After either kind of
            // return to the resource, a deliberate new sign-in stays on the page.
            if (signingIn && !returnedFromLogin && website.accountPage(address)) returnToResource()
        })
}

@Composable
internal fun CloudEpisodeChooser(detail: AnimeDetail, selected: String?, onSelect: (String) -> Unit, enabled: Boolean = true) {
    val episodes = detail.episodes
    var editing by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val selectedEpisode = selected?.let(detail.episodesById::get)
    val showEpisodes = editing || selectedEpisode == null
    if (selectedEpisode != null) Row(verticalAlignment = Alignment.CenterVertically) {
        AnimeQuietLabel(animeEpisodeLabel(selectedEpisode), Modifier.weight(1f))
        if (episodes.size > 1) MotionTextButton({ editing = !editing; query = "" }, enabled = enabled) {
            Text(if (editing) "收起" else "换集")
        }
    }
    if (showEpisodes) {
        if (selectedEpisode == null) AnimeQuietLabel(if (episodes.isEmpty()) "剧集列表还在加载" else "选择这个视频对应的集数")
        if (episodes.size > 12) CatalogueKeywordField(query, { query = it }, "查找集数或标题", enabled)
        val term = if (episodes.size > 12) query.trim() else ""
        val choices = remember(episodes, term) {
            if (term.isBlank()) return@remember episodes
            val number = term.removePrefix("第").removeSuffix("集").trim().toDoubleOrNull()
            val exact = number?.let { n -> episodes.filter { it.number == n } }.orEmpty()
            exact.ifEmpty {
                episodes.filter { ep ->
                    animeEpisodeLabel(ep).contains(term, ignoreCase = true) || ep.title.contains(term, ignoreCase = true)
                }
            }
        }
        if (choices.isEmpty() && episodes.isNotEmpty()) AnimeQuietLabel("没有符合条件的剧集")
        key(term) {
            val start = if (term.isEmpty()) choices.indexOfFirst { it.id == selected }.coerceAtLeast(0) else 0
            LazyRow(state = rememberLazyListState(start)) {
                items(choices, key = { it.id }) { ep ->
                    MotionTextButton({ onSelect(ep.id); editing = false; query = "" }, enabled = enabled) {
                        Text(animeEpisodeLabel(ep))
                    }
                }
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

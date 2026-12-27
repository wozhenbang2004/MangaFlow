package dev.mangaflow.anime.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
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
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.AnchoredActionMenu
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
    browseDrive: (CloudAccount) -> Unit, editAccount: (CloudAccount) -> Unit,
    fileCurrent: (CloudAccount, MediaAsset) -> Boolean, play: (AnimeEpisode, MediaAsset) -> Unit) {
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
                action = "播放或下载", active = active,
                open = { if (fileCurrent(owner, file)) navigation.select(file, owner) },
                modifier = Modifier.sceneArrival(clock, 2 + (start + position).coerceAtMost(3)),
                trailing = if (file.confirmed && episode != null && episode.id == focus?.id) ({
                    val label = "播放已确认的" + animeEpisodeLabel(episode)
                    MotionIconButton({ if (fileCurrent(owner, file)) play(episode, file) }, Modifier.size(48.dp),
                        enabled = active, tooltip = label) {
                        Icon(Icons.Outlined.PlayArrow, label, Modifier.size(21.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                }) else null)
        }
    }
    AnimeScrollableList(Modifier.weight(1f, fill = false), state = navigation.resources,
        contentPadding = PaddingValues(bottom = 16.dp)) {
        if (accounts.isNotEmpty()) item(key = "browse-drives") {
            val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val direct = accounts.size == 1 || accounts.size <= 3 && maxWidth >= 186.dp * scale * accounts.size
                if (direct) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    accounts.forEach { owner ->
                        MotionTextButton({ browseDrive(owner) }, Modifier.weight(1f, fill = false).heightIn(min = 44.dp),
                            enabled = active, contentPadding = PaddingValues(horizontal = 6.dp)) {
                            Icon(Icons.Outlined.FolderOpen, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("浏览 " + owner.label.ifBlank { owner.kind.label }, Modifier.weight(1f, fill = false),
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                } else Box {
                    var expanded by remember(active, accounts) { mutableStateOf(false) }
                    MotionTextButton({ expanded = true }, Modifier.heightIn(min = 44.dp), enabled = active) {
                        Icon(Icons.Outlined.FolderOpen, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("浏览网盘 · ${accounts.size} 个账号", Modifier.weight(1f, fill = false),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(Icons.Outlined.ExpandMore, "选择网盘账号", Modifier.size(18.dp))
                    }
                    AnchoredActionMenu(expanded, accounts.map { owner ->
                        val label = listOf(owner.label, owner.kind.label).filter(String::isNotBlank).distinct().joinToString(" · ")
                        ActionMenuEntry(label, icon = Icons.Outlined.FolderOpen) { if (active) browseDrive(owner) }
                    }, { expanded = false }, alignToStart = true)
                }
            }
        }
        // Keep partial failures visible even when another provider already has results.
        index.error?.let { issue ->
            item(key = "lookup-error") { CloudSearchIssue(issue, retryShares, enabled = active && !index.busy) }
        }
        items(failures, key = { "retry-" + it.first.id }) { (owner, message) ->
            val name = owner.label.ifBlank { owner.kind.label }
            Column {
                CloudSearchIssue("$name · $message", { retryDrive(owner.id) }, enabled = active && owner.id !in snapshot.running)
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
                CloudShareRow(hint, website, detail.subject.title, "查看分享", active = active,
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
    owner: CloudAccount, controller: AnimeController, dismiss: () -> Unit, back: () -> Unit,
    active: Boolean, canUse: () -> Boolean) {
    val tracks = remember(item) { item.matchedSubtitles() }
    // A conflicting year, season or work may still carry a matching episode number.
    // Never let that number silently bind a different release to the current work.
    val conflict = !item.confirmed && item.confidence == Confidence.LOW && item.episodeId != null
    val suggested = if (conflict) null else item.episodeId ?: focus?.id ?: detail.episodes.singleOrNull()?.id
    var selected by remember(item.file.key) { mutableStateOf(suggested) }
    var showTracks by remember(item.file.key) { mutableStateOf(false) }
    // Null keeps the full automatic match. An empty set explicitly skips every external track.
    var subtitleKeys by remember(item.file.key, tracks) { mutableStateOf<Set<String>?>(null) }
    val episode = selected?.let(detail.episodesById::get)?.takeIf { it.subjectId == detail.subject.id }
    val selectedTracks = subtitleKeys
    val trackLabel = when {
        selectedTracks == null -> "全部匹配 · ${tracks.size} 条"
        selectedTracks.isEmpty() -> "不加载外挂"
        else -> tracks.firstOrNull { it.key in selectedTracks }?.name ?: "请重新选择"
    }
    var submitted by remember(item.file.key) { mutableStateOf(false) }
    val enabled = active && !submitted
    val position = rememberLazyListState()
    fun chooseTracks(keys: Set<String>?) {
        if (!enabled || !canUse()) return
        subtitleKeys = keys
        showTracks = false
        position.requestScrollToItem(0)
    }
    fun submit(download: Boolean) {
        val current = episode ?: return
        if (submitted || selected != current.id || subtitleKeys != selectedTracks || !canUse()) return
        submitted = true
        if (download) {
            val chosen = item.copy(subtitles = if (selectedTracks == null) tracks else tracks.filter { it.key in selectedTracks })
            controller.downloadDrive(detail, listOf(current to chosen))
            back()
        } else {
            dismiss()
            controller.playDrive(current, item, allowAutomaticCopy = false, subtitleKeys = selectedTracks)
        }
    }
    AnimeScrollableList(Modifier.weight(1f, fill = false), state = position, contentPadding = PaddingValues(bottom = 12.dp)) {
        item(key = "file") {
            Text(item.file.name, style = MaterialTheme.typography.titleSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
            AnimeQuietLabel(listOfNotNull(owner.label.ifBlank { owner.kind.label },
                item.file.size?.takeIf { it >= 0L }?.let(::animeBytes)).joinToString(" · "), Modifier.padding(top = 4.dp))
            if (conflict && selected == null) AnimeQuietLabel("文件信息与本作可能不符，请手动选择对应集数。")
            val ready = CloudEpisodeChooser(detail, selected, { selected = it }, enabled)
            if (episode != null && selected == suggested && !item.confirmed)
                AnimeQuietLabel(if (item.episodeId == null) "尚未匹配，请核对所选集数" else "根据文件名匹配，请核对集数")
            CloudVideoActions(enabled && ready && episode != null, { submit(false) }, { submit(true) })
        }
        if (tracks.isNotEmpty()) {
            item(key = "subtitles") {
                MotionTextButton({ showTracks = !showTracks }, Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    enabled = enabled, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Icon(Icons.Outlined.Subtitles, null, Modifier.size(18.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                        Text("本次外挂字幕", style = MaterialTheme.typography.labelLarge)
                        AnimeQuietLabel(trackLabel)
                    }
                    Icon(if (showTracks) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        if (showTracks) "收起字幕" else "选择字幕", Modifier.size(18.dp))
                }
            }
            if (showTracks) {
                item(key = "options") {
                    AnimePaneChoice("全部匹配", selectedTracks == null, { chooseTracks(null) }, enabled = enabled)
                    AnimePaneChoice("不加载外挂", selectedTracks?.isEmpty() == true,
                        { chooseTracks(emptySet()) }, detail = "不影响视频内嵌字幕", enabled = enabled)
                    AnimeQuietLabel("或只选一条用于本次播放或下载", Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
                }
                items(tracks, key = { it.key }) { file ->
                    val directory = file.path.substringBeforeLast('/').substringAfterLast('/')
                    val summary = listOfNotNull(directory.takeIf { it.isNotBlank() },
                        file.size?.takeIf { it >= 0L }?.let(::animeBytes)).joinToString(" · ")
                    AnimePaneChoice(file.name, selectedTracks?.contains(file.key) == true,
                        { chooseTracks(setOf(file.key)) }, detail = summary.takeIf { it.isNotBlank() }, enabled = enabled)
                }
            }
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
                val ready = !matching && CloudEpisodeChooser(detail, selected, { selected = it }, enabled = !busy)
                CloudVideoActions(ready && episode != null && !busy, play = { useFile(false) }, download = { useFile(true) })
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
internal fun CloudEpisodeChooser(
    detail: AnimeDetail, selected: String?, onSelect: (String) -> Unit, enabled: Boolean = true,
): Boolean {
    val episodes = detail.episodes
    var editing by remember(detail.subject.id) { mutableStateOf(false) }
    var query by remember(detail.subject.id) { mutableStateOf("") }
    val selectedEpisode = selected?.let(detail.episodesById::get)?.takeIf { it.subjectId == detail.subject.id }
    val showEpisodes = editing && episodes.size > 1 || selectedEpisode == null
    if (selectedEpisode != null) Row(verticalAlignment = Alignment.CenterVertically) {
        AnimeQuietLabel(listOfNotNull(animeEpisodeLabel(selectedEpisode), animeEpisodeSubtitle(selectedEpisode))
            .joinToString(" · "), Modifier.weight(1f))
        if (episodes.size > 1) MotionTextButton({ editing = !editing; query = "" }, enabled = enabled) {
            Text(if (editing) "收起" else "换集")
        }
    }
    if (!showEpisodes) return true
    if (selectedEpisode == null)
        AnimeQuietLabel(if (episodes.isEmpty()) "剧集列表还在加载" else "选择这个视频对应的集数")
    if (episodes.isEmpty()) return false
    val finder = remember(detail.subject.id) { AnimeSearchInput("", limit = 120) }
    val focus = LocalFocusManager.current
    val searchable = episodes.size > 6
    if (searchable) AnimeSearchField(query, { query = it }, "查找集数或标题",
        enabled = enabled, input = finder, onSubmit = { focus.clearFocus() },
        emptyHint = "查找集数或标题", showLabel = false, directory = true)
    val term = if (searchable) query.trim() else ""
    // Use the same displayed-number and episode-kind rules as the main catalogue.
    val lookup = rememberAnimeEpisodeLookup(episodes, enabled && term.isNotEmpty())
    var result by remember(episodes, term) { mutableStateOf<List<AnimeEpisode>?>(null) }
    LaunchedEffect(enabled, lookup, term) {
        if (enabled && term.isNotEmpty() && lookup != null && result == null)
            result = withContext(Dispatchers.Default) { lookup.find(term) }
    }
    val choices = if (term.isEmpty()) episodes else result
    if (choices.isNullOrEmpty()) {
        AnimeQuietLabel(if (choices == null) "正在查找剧集…" else "没有符合条件的剧集")
        return false
    }
    var anchor by remember(choices, selected) {
        mutableIntStateOf(choices.indexOfFirst { it.id == selected }.coerceAtLeast(0))
    }
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 460.dp * scale) 2 else 1
        val capacity = columns * 3
        val start = anchor / capacity * capacity
        val end = minOf(start + capacity, choices.size)
        Column(Modifier.fillMaxWidth()) {
            if (choices.size > capacity) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                AnimeQuietLabel("${start + 1}–$end / ${choices.size} 集", Modifier.weight(1f))
                MotionIconButton({ anchor = (start - capacity).coerceAtLeast(0) }, Modifier.size(44.dp),
                    enabled && start > 0, "上一组剧集") {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "上一组剧集", Modifier.size(18.dp))
                }
                MotionIconButton({ anchor = end.coerceAtMost(choices.lastIndex) }, Modifier.size(44.dp),
                    enabled && end < choices.size, "下一组剧集") {
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, "下一组剧集", Modifier.size(18.dp))
                }
            }
            for (row in start until end step columns) Row(Modifier.fillMaxWidth()) {
                for (i in row until row + columns) {
                    if (i >= end) Spacer(Modifier.weight(1f)) else {
                        val episode = choices[i]
                        key(episode.id) {
                            AnimePaneChoice(animeEpisodeLabel(episode), selected == episode.id, {
                                if (enabled && (if (searchable) query.trim() else "") == term) {
                                    focus.clearFocus()
                                    onSelect(episode.id)
                                    editing = false
                                    query = ""
                                }
                            }, detail = animeEpisodeSubtitle(episode), enabled = enabled && episode.subjectId == detail.subject.id,
                                modifier = Modifier.weight(1f).animeSearchResults(finder, enabled && searchable))
                        }
                    }
                }
            }
        }
    }
    // Keep the previous target from being submitted while the user is changing it.
    return false
}

@Composable
internal fun CloudVideoActions(enabled: Boolean, play: () -> Unit, download: () -> Unit,
    playLabel: String = "在线播放", downloadLabel: String = "下载") {
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val secondary: @Composable (Modifier) -> Unit = { modifier ->
        MotionTextButton(download, enabled = enabled, modifier = modifier.heightIn(min = 44.dp)) {
            Icon(Icons.Outlined.Download, null, Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(downloadLabel)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        if (maxWidth < 124.dp + 16.dp * (playLabel.length + downloadLabel.length) * scale) {
            Column(Modifier.fillMaxWidth()) {
                MotionButton(play, Modifier.fillMaxWidth().heightIn(min = 44.dp), enabled) { Text(playLabel) }
                secondary(Modifier.fillMaxWidth())
            }
        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            MotionButton(play, Modifier.weight(1f).heightIn(min = 44.dp), enabled) { Text(playLabel) }
            secondary(Modifier)
        }
    }
}

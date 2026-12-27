package dev.mangaflow.anime.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.anime.AnimeController
import dev.mangaflow.anime.AnimeDetail
import dev.mangaflow.anime.AnimeEpisode
import dev.mangaflow.anime.cloud.CloudFile
import dev.mangaflow.anime.cloud.CloudShareWebsite
import dev.mangaflow.anime.cloud.Confidence
import dev.mangaflow.anime.cloud.DriveAuthRequired
import dev.mangaflow.anime.cloud.DriveMatching
import dev.mangaflow.anime.cloud.QuarkLink
import dev.mangaflow.anime.cloud.QuarkShareEntry
import dev.mangaflow.anime.cloud.QuarkWebShares
import dev.mangaflow.anime.cloud.driveMessage
import dev.mangaflow.galgame.GalWebsiteContent
import dev.mangaflow.galgame.WebsiteMedia
import dev.mangaflow.galgame.quarkWebLoginSupported
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.openPlatformUrl
import dev.mangaflow.ui.RecoveryHint
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.MotionTextButton
import io.github.alexzhirkevich.qrose.rememberQrCodePainter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal enum class QuarkSignIn { QR, WEB }

internal class QuarkFolder(val id: String = "0", val name: String? = null, val parent: QuarkFolder? = null) {
    val filters = DriveFilters(relevance = true)
    var revision by mutableIntStateOf(0)
    var entries by mutableStateOf<List<QuarkShareEntry>>(emptyList())
    var page by mutableIntStateOf(0)
    var requestedPage by mutableIntStateOf(1)
    var more by mutableStateOf(false)
    var loginRequired by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)

    fun requireLogin() {
        for (folder in generateSequence(this) { it.parent }) {
            folder.loginRequired = true
            folder.entries = emptyList()
            folder.page = 0
            folder.requestedPage = 1
            folder.more = false
            folder.revision++
            folder.error = null
            folder.filters.clearPrivateState()
        }
    }
}

internal class QuarkFileAction(
    val file: QuarkShareEntry, val episode: AnimeEpisode, val download: Boolean, val ownerId: String?,
    val resumedAfterLogin: Boolean = false,
) {
    var started = false
}

private class QuarkMatch(val episodeId: String?, val conflicting: Boolean)

// A literal &#39; would otherwise look like an explicit #39 episode marker.
private fun quarkFilenameText(name: String) = name.replace("&#39;", "'")

internal class QuarkShareVisit(val link: QuarkLink) {
    var folder by mutableStateOf(QuarkFolder())
    var selected by mutableStateOf<QuarkShareEntry?>(null)
    var login by mutableStateOf<QuarkSignIn?>(null)
    var pending by mutableStateOf<QuarkFileAction?>(null)

    fun back(): Boolean {
        val parent = folder.parent
        when {
            login != null -> { login = null; pending = null }
            selected != null -> { selected = null; pending = null }
            folder.filters.searching -> folder.filters.clearSearch()
            parent != null -> folder = parent
            else -> return false
        }
        return true
    }
}

@Composable
internal fun ColumnScope.QuarkSharePane(controller: AnimeController, detail: AnimeDetail, focus: AnimeEpisode?,
    shares: QuarkWebShares, visit: QuarkShareVisit, website: CloudShareWebsite, visible: Boolean, dismiss: () -> Unit,
    isCurrentVisit: () -> Boolean, hostAcceptsCallbacks: () -> Boolean,
    onSignedOut: () -> Unit, onSignedIn: () -> Unit,
) {
    val context = LocalMangaContext.current
    val scope = rememberCoroutineScope()
    val latestVisitCheck by rememberUpdatedState(isCurrentVisit)
    val latestHostCheck by rememberUpdatedState(hostAcceptsCallbacks)
    val latestVisible by rememberUpdatedState(visible)
    val account by shares.auth.account.collectAsStateWithLifecycle()
    val folder = visit.folder
    val file = visit.selected
    val signIn = visit.login
    val pending = visit.pending
    var loadRequest by remember(folder) { mutableIntStateOf(0) }
    var loading by remember(folder) { mutableStateOf(false) }
    var progress by remember(file) { mutableStateOf<String?>(null) }
    var actionError by remember(file) { mutableStateOf<String?>(null) }

    var signingOut by remember(folder) { mutableStateOf(false) }
    var signOutError by remember(folder) { mutableStateOf<String?>(null) }
    fun canBrowse() = latestVisible && latestVisitCheck() && latestHostCheck() && !signingOut &&
        visit.folder === folder && visit.selected == null && visit.pending == null && visit.login == null
    val request = loadRequest
    val requested = folder.requestedPage
    LaunchedEffect(visible, folder, signIn, file, request, requested) {
        val refreshing = requested == 0
        // A failed page is retried only by the explicit button, not by re-entering
        // this visit from a file, login page or another folder.
        if (!visible || signIn != null || file != null || folder.loginRequired || folder.error != null ||
            !refreshing && folder.page >= requested) return@LaunchedEffect
        fun ownsRead() = latestVisible && latestVisitCheck() && visit.folder === folder &&
            visit.selected == null && visit.login == null && !signingOut &&
            folder.requestedPage == requested && loadRequest == request
        if (!awaitQuarkUi(::ownsRead) { latestHostCheck() }) return@LaunchedEffect
        loading = true
        val page = if (refreshing) 1 else folder.page + 1
        try {
            val reply = withTimeoutOrNull(30_000L) { shares.list(visit.link, folder.id, page) }
                ?: error("读取夸克目录超时，请稍后重试")
            val previous = folder.entries
            val next = withContext(Dispatchers.Default) {
                if (refreshing) reply.entries else (previous + reply.entries).distinctBy { it.id }
            }
            currentCoroutineContext().ensureActive()
            if (!ownsRead()) return@LaunchedEffect
            folder.entries = next
            folder.page = page
            folder.more = reply.hasMore
            if (refreshing) {
                folder.revision++
                folder.requestedPage = 1
                folder.filters.scroll.requestScrollToItem(0)
            } else if (page == 1 && !reply.hasMore) {
                visit.selected = reply.entries.singleOrNull()?.takeIf { it.video }
            }
        } catch (failure: Exception) {
            currentCoroutineContext().ensureActive()
            if (!ownsRead()) return@LaunchedEffect
            if (failure is DriveAuthRequired) folder.requireLogin()
            else folder.error = failure.driveMessage()
        } finally {
            loading = false
        }
    }

    LaunchedEffect(visible, pending, signIn) {
        if (!visible || pending == null || signIn != null) return@LaunchedEffect
        fun ownsAction() = latestVisible && latestVisitCheck() && visit.pending === pending && visit.login == null &&
            visit.folder === folder && visit.selected === pending.file
        if (!awaitQuarkUi(::ownsAction) { latestHostCheck() }) return@LaunchedEffect
        val expected = pending.ownerId
        if (expected == null || pending.started) {
            // A visibility change during a remote write is not permission to submit it again.
            actionError = "上次操作中断，请核对夸克网盘中的文件后再继续。"
            visit.pending = null
            return@LaunchedEffect
        }
        actionError = null
        pending.started = true
        progress = "正在准备视频…"
        try {
            val video = shares.video(visit.link, pending.file, expected) { step ->
                withContext(Dispatchers.Main) {
                    if (!ownsAction()) throw CancellationException("分享页面已切换")
                    progress = step
                }
            }
            // Authorization may complete just before the host starts closing.
            // Keep this result across a reversed drag without issuing another request.
            if (!awaitQuarkUi(::ownsAction) { latestHostCheck() }) return@LaunchedEffect
            check(video.file?.accountId == expected && shares.auth.account.value?.id == expected) {
                "夸克账号已变化，请核对账号后重新选择。"
            }
            controller.useSharedVideo(pending.episode, video, website.provider, pending.download)
            val stillOwned = ownsAction()
            if (visit.pending === pending) visit.pending = null
            if (stillOwned) {
                if (pending.download) visit.selected = null
                else if (latestHostCheck()) dismiss()
            }
        } catch (failure: Exception) {
            currentCoroutineContext().ensureActive()
            if (awaitQuarkUi(::ownsAction) { latestHostCheck() }) {
                if (failure is DriveAuthRequired && !pending.resumedAfterLogin) visit.login = QuarkSignIn.QR
                else {
                    actionError = if (failure is DriveAuthRequired) "夸克未接受本次登录，请核对账号后重试。"
                        else failure.driveMessage()
                    visit.pending = null
                }
            }
        } finally {
            progress = null
        }
    }

    // Keep a deliberate episode selection through provider sign-in and reuse the
    // folder's background projection instead of matching again when a file opens.
    var chosen by remember(file) { mutableStateOf<String?>(null) }
    val rows = folder.entries
    val episodes = detail.episodesById
    val matcher = remember(detail) { lazy { DriveMatching(detail) } }
    var episodeByFile by remember(folder, detail, folder.revision) { mutableStateOf(emptyMap<String, QuarkMatch>()) }
    LaunchedEffect(visible, folder, detail, folder.revision, rows) {
        if (!visible || rows.isEmpty()) return@LaunchedEffect
        val known = episodeByFile
        val added = withContext(Dispatchers.Default) {
            val pendingFiles = rows.filter { it.id !in known && it.video }.map { CloudFile(it.id, "/${it.name}") }
            if (pendingFiles.isEmpty()) return@withContext emptyMap<String, QuarkMatch>()
            matcher.value.match(pendingFiles, emptySet(), evidenceName = { quarkFilenameText(it.name) }) { true }
                .associate { match ->
                    match.file.accountId to QuarkMatch(match.episodeId?.takeIf { match.confidence == Confidence.HIGH },
                        match.episodeId != null && match.confidence == Confidence.LOW)
                }
        }
        if (added.isNotEmpty() && visit.folder === folder && folder.entries === rows)
            episodeByFile = known + added
    }

    if (signIn != null) {
        if (platformKind == PlatformKind.DESKTOP) {
            MotionTabs(if (signIn == QuarkSignIn.QR) 0 else 1, listOf("扫码登录", "官网登录"),
                onSelect = { index -> visit.login = if (index == 0) QuarkSignIn.QR else QuarkSignIn.WEB },
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                treatment = MotionTabTreatment.Soft, enabled = visible)
            if (signIn == QuarkSignIn.WEB) {
                AnimeQuietLabel("登录后回到官网分享页选择文件。扫码登录可接着上次的操作。", Modifier.padding(bottom = 6.dp))
                // Keep this visit on the provider's official page, including the return to
                // the shared resource. Only the QR flow can resume a pending native action.
                CloudSharePane(controller, detail, pending?.episode ?: focus, website,
                    back = { visit.back() }, dismiss = dismiss, startAtLogin = true)
                return
            }
        }
        QuarkSignInPane(shares, website, { visit.login }, { visit.login = it }, signIn, visible, isCurrentVisit, hostAcceptsCallbacks) {
            for (path in generateSequence(folder) { it.parent }) path.loginRequired = false
            if (pending != null && visit.pending === pending && visit.selected === pending.file) {
                val owner = shares.auth.account.value
                visit.pending = if (owner == null || pending.ownerId != null && pending.ownerId != owner.id) {
                    actionError = "登录账号已变化，请核对账号和文件后重新选择。"
                    null
                } else QuarkFileAction(pending.file, pending.episode, pending.download, owner.id, resumedAfterLogin = true)
            }
            visit.login = null
            onSignedIn()
        }
        return
    }

    if (file != null) {
        val checking = file.id !in episodeByFile && chosen == null
        val hint = episodeByFile[file.id]
        val matchedEpisode = hint?.episodeId
        val suggestedEpisode = if (hint?.conflicting == true) null else matchedEpisode ?: focus?.id ?: detail.episodes.singleOrNull()?.id
        val episode = (chosen ?: suggestedEpisode)?.let(episodes::get)?.takeIf { it.subjectId == detail.subject.id }
        val episodeHint = when {
            chosen != null -> "使用你手动选择的集数"
            matchedEpisode != null -> "根据文件名匹配到这集"
            focus != null -> "未能匹配文件集数，暂用打开资源时的集数"
            else -> "未能匹配文件集数，暂用目录中唯一一集"
        }
        fun canChoose() = latestVisible && latestVisitCheck() && latestHostCheck() && visit.folder === folder &&
            visit.selected === file && visit.pending == null && visit.login == null
        val owner = account
        fun start(download: Boolean) {
            if (episode == null || checking || !canChoose() || episode.id != (chosen ?: suggestedEpisode)) return
            if (shares.auth.account.value !== owner) {
                actionError = "登录账号已变化，请核对后重新选择。"
                return
            }
            visit.pending = QuarkFileAction(file, episode, download, owner?.id)
            if (owner == null) visit.login = QuarkSignIn.QR
        }
        val enabled = visible && pending == null
        AnimeScrollableList(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(bottom = 12.dp)) {
            item {
                Text(quarkFilenameText(file.name), style = MaterialTheme.typography.titleSmall,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                AnimeQuietLabel(listOfNotNull(file.size?.let(::animeBytes),
                    owner?.nickname?.takeIf { it.isNotBlank() }?.let { "转存账号 · $it" }
                        ?: if (owner == null) "转存前需登录夸克" else "夸克网盘").joinToString(" · "))
                if (checking) AnimeQuietLabel("正在匹配集数…")
                if (hint?.conflicting == true && chosen == null) AnimeQuietLabel("文件信息与本作可能不符，请手动选择对应集数。")
                val ready = !checking && CloudEpisodeChooser(detail, episode?.id,
                    { if (canChoose()) chosen = it }, enabled = enabled)
                if (ready && episode != null && pending == null) AnimeQuietLabel(episodeHint)
                CloudVideoActions(ready && episode != null && enabled, { start(false) }, { start(true) },
                    playLabel = "转存并播放", downloadLabel = "转存并下载")
                Text(progress ?: actionError ?: "所选视频将保存到夸克网盘的漫流文件夹",
                    Modifier.padding(top = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodySmall, color = if (actionError != null)
                        MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                if (actionError != null) MotionTextButton({
                    if (canChoose()) openPlatformUrl(context, website.url)
                }, enabled = enabled) { Text("打开夸克网盘") }
                MotionTextButton({ if (canChoose()) visit.back() }, enabled = enabled) { Text("返回分享目录") }
            }
        }
        return
    }

    val ordered = remember(rows, episodeByFile, focus?.id) {
        if (focus == null) rows else {
            val (current, rest) = rows.partition { episodeByFile[it.id]?.episodeId == focus.id }
            current + rest
        }
    }
    val trail = generateSequence(folder) { it.parent }.toList().asReversed().map { parent ->
        (parent.name?.let(::quarkFilenameText) ?: "分享目录") to { if (canBrowse()) visit.folder = parent }
    }
    val filtered = rememberDriveItems(ordered, folder.filters) {
        DriveItem(it, quarkFilenameText(it.name), if (it.directory) DriveFileType.DIRECTORY else DriveFileType.VIDEO, it.size)
    }
    val active = visible && !signingOut
    val issue = folder.error
    val refreshing = requested == 0
    fun requestPage(page: Int) {
        if (!canBrowse() || loading || folder.loginRequired || loadRequest != request ||
            folder.requestedPage != requested || folder.entries !== rows) return
        folder.error = null
        folder.requestedPage = page
        loadRequest++
    }
    if (folder.page > 0) DriveBrowserTools(folder.filters, trail,
        listOf(DriveFileType.ALL, DriveFileType.DIRECTORY, DriveFileType.VIDEO),
        active && !folder.loginRequired, loading, refresh = { requestPage(0) })
    if (rows.isNotEmpty() && issue != null) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("$issue · 已保留前 ${folder.page} 页", Modifier.weight(1f)
                .semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            MotionTextButton({ requestPage(requested) }, enabled = active && !loading) {
                Text(if (refreshing) "重试刷新" else "重试第 $requested 页")
            }
        }
    }
    if (rows.isNotEmpty() && filtered == null) {
        AnimeQuietLabel("正在整理分享文件…")
        return
    }
    val interactive = active && !folder.loginRequired && folder.filters.ready && !(loading && refreshing)
    AnimeScrollableList(Modifier.weight(1f, fill = false), state = folder.filters.scroll,
        contentPadding = PaddingValues(bottom = 12.dp)) {
        if (rows.isNotEmpty() && filtered != null) item(key = "share-summary") {
            val note = if (folder.more) " · 还有未加载的文件" else ""
            AnimeQuietLabel("已加载 ${rows.size} 项 · 显示 ${filtered.size} 项$note",
                Modifier.padding(vertical = 6.dp))
            if (filtered.isEmpty() && folder.filters.ready) {
                AnimeQuietLabel("已加载的目录中没有符合条件的文件")
                MotionTextButton({
                    if (canBrowse()) {
                        folder.filters.clearSearch()
                        folder.filters.change(type = DriveFileType.ALL)
                    }
                }, enabled = interactive) { Text("清除筛选") }
            }
        }
        items(filtered.orEmpty(), key = { "share-file-" + it.item.id }) { row ->
            val entry = row.item
            val previous = folder.filters.lastOpenedKey == entry.id
            val info = listOfNotNull("上次打开".takeIf { previous },
                episodeByFile[entry.id]?.episodeId?.let(episodes::get)?.let(::animeEpisodeLabel),
                row.size?.takeUnless { entry.directory }?.let(::animeBytes)).joinToString(" · ")
            AnimePaneChoice(row.name, previous, {
                if (canBrowse() && folder.entries === rows && !folder.loginRequired && folder.filters.ready &&
                    !(loading && folder.requestedPage == 0) && loadRequest == request) {
                    // Opening a retained row cancels an unfinished append. Returning
                    // to it must not request another page without a new user action.
                    if (loading) folder.requestedPage = folder.page
                    folder.filters.lastOpenedKey = entry.id
                    if (entry.directory) visit.folder = QuarkFolder(entry.id, entry.name, folder) else visit.selected = entry
                }
            }, if (entry.directory) Icons.Outlined.FolderOpen else Icons.Outlined.PlayCircleOutline,
                detail = info.takeIf { it.isNotEmpty() }, enabled = interactive,
                modifier = Modifier.animeSearchResults(folder.filters.input, interactive && folder.filters.searching))
        }
        item(key = "share-page") {
            when {
                loading || folder.page == 0 && issue == null && !folder.loginRequired ->
                    AnimeQuietLabel("正在读取分享目录…", Modifier.padding(vertical = 12.dp))
                folder.loginRequired -> {
                    AnimeQuietLabel("访问此分享需要重新登录夸克网盘。")
                    MotionButton({ if (canBrowse() && folder.loginRequired) visit.login = QuarkSignIn.QR },
                        Modifier.fillMaxWidth(), enabled = active) { Text("登录夸克网盘") }
                }
                issue != null -> {
                    if (rows.isEmpty()) {
                        Text(issue, Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        RecoveryHint(active)
                        MotionTextButton({ requestPage(requested) }, enabled = active) { Text("重试") }
                    }
                    MotionTextButton({ if (canBrowse()) openPlatformUrl(context, website.url) },
                        enabled = active) { Text("打开夸克网盘") }
                }
                folder.more -> MotionTextButton({ requestPage(folder.page + 1) }, enabled = active) {
                    Text(if (folder.filters.query.isBlank()) "加载更多" else "加载下一页并继续筛选")
                }
                folder.page > 0 && rows.isEmpty() -> AnimeQuietLabel("这个目录里没有视频", Modifier.padding(vertical = 12.dp))
            }
            val owner = account
            signOutError?.let { AnimeQuietLabel(it) }
            if (owner != null && folder.parent == null) MotionTextButton({
                if (canBrowse() && !loading && shares.auth.account.value === owner) {
                    signingOut = true
                    signOutError = null
                    scope.launch {
                        try {
                            shares.auth.signOut(owner)
                            if (visit.folder === folder && visit.selected == null) onSignedOut()
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (failure: Exception) {
                            if (visit.folder === folder) signOutError = failure.driveMessage()
                        } finally { signingOut = false }
                    }
                }
            }, enabled = !loading && active) { Text(if (signingOut) "正在退出…" else "退出夸克登录") }
        }
    }
}

/** A temporary closing gesture is not a new login attempt. Wait for the same
 * live owner to reopen; a discarded visit or changed mode cannot consume the result. */
private suspend fun awaitQuarkUi(ownsResult: () -> Boolean, acceptsCallbacks: () -> Boolean): Boolean {
    while (ownsResult()) {
        if (acceptsCallbacks()) return true
        snapshotFlow { !ownsResult() || acceptsCallbacks() }.first { it }
    }
    return false
}

@Composable
internal fun ColumnScope.QuarkSignInPane(shares: QuarkWebShares, website: CloudShareWebsite,
    currentMode: () -> QuarkSignIn?, switchMode: (QuarkSignIn) -> Unit, mode: QuarkSignIn, visible: Boolean, isCurrentVisit: () -> Boolean,
    hostAcceptsCallbacks: () -> Boolean, onSuccess: () -> Unit,
) {
    val context = LocalMangaContext.current
    var error by remember(mode) { mutableStateOf<String?>(null) }
    var attempt by remember(mode) { mutableIntStateOf(0) }
    var qr by remember(mode) { mutableStateOf<String?>(null) }
    var browserLogin by remember(mode) { mutableStateOf<QuarkBrowserLogin?>(null) }
    val webLogin = remember { quarkWebLoginSupported() }
    val latestVisible by rememberUpdatedState(visible)
    val latestVisitCheck by rememberUpdatedState(isCurrentVisit)
    val latestHostCheck by rememberUpdatedState(hostAcceptsCallbacks)
    fun ownsMode(expected: QuarkSignIn) = latestVisible && latestVisitCheck() && currentMode() == expected
    fun canAct(expected: QuarkSignIn) = ownsMode(expected) && latestHostCheck()

    if (mode == QuarkSignIn.WEB) {
        var verifying by remember { mutableStateOf(false) }
        var verificationIssue by remember { mutableStateOf<Pair<QuarkBrowserLogin, String>?>(null) }
        // Navigation and mode changes take effect before recomposition can cancel
        // the old effect. A changed cookie owns a different verification result.
        fun currentGrant(grant: QuarkBrowserLogin) = ownsMode(QuarkSignIn.WEB) && browserLogin === grant
        LaunchedEffect(visible, browserLogin) {
            val grant = browserLogin ?: return@LaunchedEffect
            if (!currentGrant(grant)) return@LaunchedEffect
            verifying = true
            verificationIssue = null
            try {
                val verified = shares.auth.authorizeBrowser(grant.cookie)
                if (!awaitQuarkUi({ currentGrant(grant) }) { latestHostCheck() }) return@LaunchedEffect
                if (verified) {
                    error = null
                    onSuccess()
                } else verificationIssue = grant to "网页登录尚未核验，可继续网页登录或重新核验。"
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                if (awaitQuarkUi({ currentGrant(grant) }) { latestHostCheck() }) verificationIssue = grant to failure.driveMessage()
            } finally {
                if (currentGrant(grant)) verifying = false
            }
        }
        MotionTextButton({
            if (canAct(QuarkSignIn.WEB)) {
                switchMode(QuarkSignIn.QR)
                browserLogin = null
            }
        }) { Text("改用扫码") }
        if (verifying) AnimeQuietLabel("正在核验网页登录…")
        verificationIssue?.takeIf { it.first === browserLogin }?.let { (grant, issue) ->
            AnimeQuietLabel(issue)
            MotionTextButton({
                if (!verifying && verificationIssue?.first === grant && currentGrant(grant) && latestHostCheck()) {
                    verificationIssue = null
                    // The WebView delivers only changed cookies. Retry the same
                    // credential explicitly, without reloading the sign-in page.
                    browserLogin = QuarkBrowserLogin(grant.cookie)
                }
            }, enabled = !verifying) { Text("重新核验登录") }
        }
        error?.let { AnimeQuietLabel(it) }
        GalWebsiteContent(website.signInUrl, Modifier.fillMaxWidth().weight(1f),
            backRequest = 0, reloadRequest = attempt, onState = { _, _ -> }, onDownload = { _, _, _ -> },
            onError = { if (ownsMode(QuarkSignIn.WEB)) error = it }, media = WebsiteMedia.QUARK_LOGIN,
            allowPage = { it.startsWith("https://") && website.allows(it) },
            onQuarkLogin = { cookie ->
                if (ownsMode(QuarkSignIn.WEB) && browserLogin?.cookie != cookie) browserLogin = QuarkBrowserLogin(cookie)
            })
        if (error != null) MotionTextButton({
            if (canAct(QuarkSignIn.WEB) && !verifying && error != null) {
                error = null
                attempt++
            }
        }, enabled = !verifying) { Text("重载网页登录页") }
        return
    }

    LaunchedEffect(visible, attempt) {
        val requestedAttempt = attempt
        fun ownsQr() = ownsMode(QuarkSignIn.QR) && attempt == requestedAttempt
        if (!ownsQr()) return@LaunchedEffect
        qr = null
        error = null
        try {
            shares.auth.signIn { if (ownsQr()) qr = it }
            if (awaitQuarkUi(::ownsQr) { latestHostCheck() }) onSuccess()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            if (awaitQuarkUi(::ownsQr) { latestHostCheck() }) {
                qr = null
                error = if (failure is DriveAuthRequired) "夸克未确认登录，请重新扫码" else failure.driveMessage()
            }
        }
    }
    AnimeScrollableList(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 12.dp)) {
        item {
            Column(Modifier.fillMaxWidth().padding(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val code = qr
                if (code != null) {
                    Image(rememberQrCodePainter(code), "夸克网盘登录二维码", Modifier.size(208.dp)
                        .background(Color.White, RoundedCornerShape(14.dp)).padding(14.dp))
                    AnimeQuietLabel("用夸克网盘扫一扫，确认后继续")
                    if (webLogin) MotionTextButton({
                        if (!openPlatformUrl(context, code)) error = "无法打开夸克网盘，可使用网页登录"
                    }) { Text("在夸克中确认") }
                } else AnimeQuietLabel(error ?: "正在获取登录二维码…")
                if (error != null) MotionTextButton({ if (canAct(QuarkSignIn.QR)) attempt++ }) { Text("重新获取二维码") }
                if (webLogin) MotionTextButton({ if (canAct(QuarkSignIn.QR)) switchMode(QuarkSignIn.WEB) }) { Text("网页登录") }
            }
        }
    }
}

private class QuarkBrowserLogin(val cookie: String)

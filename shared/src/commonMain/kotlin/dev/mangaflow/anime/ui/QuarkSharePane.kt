package dev.mangaflow.anime.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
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
}

internal class QuarkFileAction(val file: QuarkShareEntry, val episode: AnimeEpisode, val download: Boolean)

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
    isCurrentVisit: () -> Boolean, hostAcceptsCallbacks: () -> Boolean, onSignedIn: () -> Unit,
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

    LaunchedEffect(visible, folder, signIn, file, loadRequest, folder.requestedPage) {
        val refreshing = folder.requestedPage == 0
        if (!visible || signIn != null || file != null || folder.loginRequired ||
            !refreshing && folder.page >= folder.requestedPage) return@LaunchedEffect
        loading = true
        folder.error = null
        val page = if (refreshing) 1 else folder.page + 1
        try {
            val reply = shares.list(visit.link, folder.id, page)
            val previous = folder.entries
            val next = withContext(Dispatchers.Default) {
                if (refreshing) reply.entries else (previous + reply.entries).distinctBy { it.id }
            }
            currentCoroutineContext().ensureActive()
            if (!latestVisible || !latestVisitCheck() || visit.folder !== folder || visit.selected != null)
                return@LaunchedEffect
            folder.entries = next
            folder.page = page
            folder.more = reply.hasMore
            if (refreshing) {
                folder.revision++
                folder.requestedPage = 1
                folder.filters.scroll.requestScrollToItem(0)
            } else if (page == 1 && !reply.hasMore) visit.selected = reply.entries.singleOrNull()?.takeIf { it.video }
        } catch (required: DriveAuthRequired) {
            folder.loginRequired = true
            folder.entries = emptyList()
            folder.page = 0
            folder.requestedPage = 1
            folder.more = false
            folder.revision++
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            folder.error = failure.driveMessage()
        } finally {
            loading = false
        }
    }

    LaunchedEffect(visible, pending, signIn) {
        if (pending == null || signIn != null) return@LaunchedEffect
        fun ownsAction() = latestVisible && latestVisitCheck() && visit.pending === pending && visit.login == null
        if (!awaitQuarkUi(::ownsAction) { latestHostCheck() }) return@LaunchedEffect
        actionError = null
        progress = "正在准备视频…"
        try {
            val video = shares.video(visit.link, pending.file) { step -> withContext(Dispatchers.Main) { progress = step } }
            // Authorization may complete just before the host starts closing.
            // Keep this result across a reversed drag without issuing another request.
            if (!awaitQuarkUi(::ownsAction) { latestHostCheck() }) return@LaunchedEffect
            controller.useSharedVideo(pending.episode, video, website.provider, pending.download)
            // Consume a genuinely submitted action even if its old host is closing.
            val stillOwned = ownsAction()
            if (visit.pending === pending) visit.pending = null
            if (stillOwned) {
                if (pending.download) visit.selected = null
                else if (latestHostCheck()) dismiss()
            }
        } catch (required: DriveAuthRequired) {
            if (awaitQuarkUi(::ownsAction) { latestHostCheck() }) visit.login = QuarkSignIn.QR
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            if (awaitQuarkUi(::ownsAction) { latestHostCheck() }) {
                actionError = failure.driveMessage()
                visit.pending = null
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
    var episodeByFile by remember(folder, detail, folder.revision) { mutableStateOf(emptyMap<String, String?>()) }
    LaunchedEffect(visible, folder, detail, rows) {
        if (!visible || rows.isEmpty()) return@LaunchedEffect
        val known = episodeByFile
        val added = withContext(Dispatchers.Default) {
            val pendingFiles = rows.filter { it.id !in known && it.video }.map { CloudFile(it.id, "/${it.name}") }
            if (pendingFiles.isEmpty()) return@withContext emptyMap<String, String?>()
            matcher.value.match(pendingFiles, emptySet(), evidenceName = { quarkFilenameText(it.name) }) { true }
                .associate { match ->
                    match.file.accountId to match.episodeId?.takeIf { match.confidence == Confidence.HIGH }
                }
        }
        if (added.isNotEmpty()) episodeByFile = known + added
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
            folder.loginRequired = false
            visit.login = null
            onSignedIn()
        }
        return
    }

    if (file != null) {
        val checking = file.id !in episodeByFile && chosen == null
        val matchedEpisode = episodeByFile[file.id]
        val suggestedEpisode = matchedEpisode ?: focus?.id ?: detail.episodes.singleOrNull()?.id
        val episode = (chosen ?: suggestedEpisode)?.let(episodes::get)
        val episodeHint = when {
            chosen != null -> "使用你手动选择的集数"
            matchedEpisode != null -> "根据文件名匹配到这集"
            focus != null -> "未能匹配文件集数，暂用打开资源时的集数"
            else -> "未能匹配文件集数，暂用目录中唯一一集"
        }
        fun start(download: Boolean) {
            if (episode != null && visit.pending == null) visit.pending = QuarkFileAction(file, episode, download)
        }
        AnimeScrollableList(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(bottom = 12.dp)) {
            item {
                Text(quarkFilenameText(file.name), style = MaterialTheme.typography.titleSmall)
                if (checking) AnimeQuietLabel("正在匹配集数…")
                else {
                    CloudEpisodeChooser(detail, episode?.id, { chosen = it }, enabled = pending == null)
                    if (platformKind == PlatformKind.ANDROID && episode != null && pending == null)
                        AnimeQuietLabel(episodeHint)
                }
                CloudVideoActions(!checking && episode != null && pending == null, { start(false) }, { start(true) },
                    playLabel = "转存并播放", downloadLabel = "转存并下载")
                AnimeQuietLabel(progress ?: actionError ?: "所选视频将保存到夸克网盘的漫流文件夹", Modifier.padding(top = 6.dp))
                if (actionError != null) MotionTextButton({ openPlatformUrl(context, website.url) }) { Text("打开夸克网盘") }
            }
        }
        return
    }

    val ordered = remember(rows, episodeByFile, focus?.id) {
        if (focus == null) rows else {
            val (current, rest) = rows.partition { episodeByFile[it.id] == focus.id }
            current + rest
        }
    }
    fun canBrowse() = latestVisible && latestVisitCheck() && latestHostCheck() &&
        visit.folder === folder && visit.selected == null && visit.pending == null && visit.login == null
    val trail = generateSequence(folder) { it.parent }.toList().asReversed().map { parent ->
        (parent.name?.let(::quarkFilenameText) ?: "分享目录") to { if (canBrowse()) visit.folder = parent }
    }
    val filtered = rememberDriveItems(ordered, folder.filters) {
        DriveItem(it, quarkFilenameText(it.name), if (it.directory) DriveFileType.DIRECTORY else DriveFileType.VIDEO, it.size)
    }
    if (folder.page > 0) DriveBrowserTools(folder.filters, trail,
        listOf(DriveFileType.ALL, DriveFileType.DIRECTORY, DriveFileType.VIDEO),
        visible && !folder.loginRequired, loading, refresh = {
            if (canBrowse() && !loading) {
                if (folder.requestedPage == 0) loadRequest++ else folder.requestedPage = 0
            }
        })
    if (rows.isNotEmpty() && filtered == null) {
        AnimeQuietLabel("正在整理分享文件…")
        return
    }
    AnimeScrollableList(Modifier.weight(1f, fill = false), state = folder.filters.scroll,
        contentPadding = PaddingValues(bottom = 12.dp)) {
        if (rows.isNotEmpty() && filtered != null) item {
            val note = if (folder.more) " · 还有未加载的文件" else ""
            AnimeQuietLabel("已加载 ${rows.size} 项 · 显示 ${filtered.size} 项$note",
                Modifier.padding(vertical = 6.dp))
        }
        items(filtered.orEmpty(), key = { it.item.id }) { row ->
            val entry = row.item
            val label = episodeByFile[entry.id]?.let(episodes::get)?.let(::animeEpisodeLabel)
            AnimePaneChoice(row.name, false, {
                if (canBrowse() && folder.entries === rows && !folder.loginRequired && folder.filters.ready) {
                    if (entry.directory) visit.folder = QuarkFolder(entry.id, entry.name, folder) else visit.selected = entry
                }
            }, if (entry.directory) Icons.Outlined.FolderOpen else Icons.Outlined.PlayCircleOutline, detail = label,
                count = if (entry.directory) null else row.size?.let(::animeBytes),
                enabled = visible && !folder.loginRequired && folder.filters.ready && !(loading && folder.requestedPage == 0),
                modifier = Modifier.animeSearchResults(folder.filters.input, visible && folder.filters.searching))
        }
        item {
            when {
                loading || folder.page == 0 && folder.error == null && !folder.loginRequired ->
                    AnimeQuietLabel("正在读取分享目录…", Modifier.padding(vertical = 12.dp))
                folder.loginRequired -> MotionButton({ visit.login = QuarkSignIn.QR }, Modifier.fillMaxWidth()) { Text("登录夸克网盘") }
                folder.error != null -> {
                    AnimeQuietLabel(folder.error.orEmpty(), Modifier.padding(top = 8.dp))
                    MotionTextButton({ loadRequest++ }) { Text("重试") }
                    MotionTextButton({ openPlatformUrl(context, website.url) }) { Text("打开夸克网盘") }
                }
                folder.more -> MotionTextButton({
                    if (canBrowse() && !loading) folder.requestedPage = folder.page + 1
                }) { Text(if (folder.filters.query.isBlank()) "加载更多" else "加载下一页并继续筛选") }
                folder.page > 0 && rows.isEmpty() -> AnimeQuietLabel("这个目录里没有视频", Modifier.padding(vertical = 12.dp))
            }
            if (account != null && folder.parent == null) MotionTextButton({
                scope.launch {
                    try {
                        shares.auth.signOut(account)
                        visit.folder = QuarkFolder()
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (failure: Exception) {
                        folder.error = failure.driveMessage()
                    }
                }
            }, enabled = !loading) { Text("退出夸克登录") }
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

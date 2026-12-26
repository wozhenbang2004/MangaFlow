package dev.mangaflow.anime.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.enhancement.ui.mediaSettingsPage
import dev.mangaflow.ui.LocalMangaWindow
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
    private var signInFromResults: QuarkShareVisit? = null
    var transfer by mutableStateOf<ShareHint?>(null)
    var folder by mutableStateOf<DriveFolder?>(null)
    var accountSettings by mutableStateOf<DriveSettingsNavigation?>(null)
        private set
    var accountNote by mutableStateOf<String?>(null)
        private set
    val resources = LazyListState()

    val atRoot get() = accountSettings == null && selected == null && folder == null && transfer == null && website == null

    fun editAccount(account: CloudAccount) {
        if (!atRoot) return
        accountNote = null
        accountSettings = DriveSettingsNavigation().apply { show(DrivePage.ACCOUNT, account) }
    }

    fun savedAccount(settings: DriveSettingsNavigation, message: String) {
        if (accountSettings !== settings) return
        accountNote = message
        accountSettings = null
    }

    fun open(hint: ShareHint, website: CloudShareWebsite, signInOnly: Boolean = false) {
        val visit = hint.quarkLink()?.let(::QuarkShareVisit)
        if (signInOnly && visit == null) return
        this.hint = hint
        this.website = website
        quark = visit
        signInFromResults = visit?.takeIf { signInOnly }
        signInFromResults?.login = QuarkSignIn.QR
    }

    fun completeQuarkSignIn(visit: QuarkShareVisit) {
        if (quark === visit && signInFromResults === visit) closeShare()
    }

    fun closeShare() {
        quark = null
        signInFromResults = null
        website = null
        hint = null
    }

    fun back(): Boolean {
        val settings = accountSettings
        if (settings != null) {
            if (settings.pending) settings.scan?.cancel() else accountSettings = null
            return true
        }
        when {
            selected != null -> selected = null
            folder != null -> folder = folder?.parent
            transfer != null -> transfer = null
            website != null -> {
                if (quark !== signInFromResults && quark?.back() == true) return true
                closeShare()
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
    val fileCount = remember(snapshot.items, focus?.id) { snapshot.cloudMatchCount(focus) }
    val status = remember(index, fileCount, snapshot.running, snapshot.failures) {
        index.cloudStatus(fileCount, snapshot.running.isNotEmpty(), snapshot.failures.isNotEmpty())
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        if (local != null) AnimePaneChoice("播放已下载文件", false,
            { dismiss(); controller.playDownload(local.id) }, Icons.Outlined.DownloadDone)
        AnimePaneChoice("网盘资源", false, open, Icons.Outlined.Cloud, detail = status)
    }
}

/** Opening from the episode toolbar goes straight to the results, even on a cold search. */
@Composable
internal fun CloudSourceSheet(controller: AnimeController, detail: AnimeDetail, focus: AnimeEpisode?,
    media: CloudMedia, backdrop: HazeState, isPickerCurrent: () -> Boolean,
    panelBack: AnimeSourcePanelBack, dismiss: () -> Unit) {
    val navigation = remember(detail.subject.id, focus?.id) { CloudNavigation() }
    MotionBottomSheet(onDismissRequest = dismiss, backdrop = backdrop, desktopWidth = 800.dp) { close ->
        val acceptsCallbacks = LocalMotionSheetAcceptsCallbacks.current
        fun goBack() {
            if (acceptsCallbacks() && isPickerCurrent() && !navigation.back()) close()
        }
        panelBack.Bind(true, ::goBack)
        BackHandler(enabled = !navigation.atRoot, onBack = ::goBack)
        val window = LocalMangaWindow.current
        val frame = if (navigation.atRoot || navigation.selected != null)
            Modifier.heightIn(max = minOf(640.dp, window.panelHeight))
            else Modifier.height(window.panelHeight)
        Column(Modifier.fillMaxWidth().then(if (navigation.accountSettings != null) Modifier.imePadding() else Modifier)
            .then(frame).animeSourceBackKeys(::goBack)) {
            CloudSourceBrowser(controller, detail, focus, media, navigation, visible = true,
                back = ::goBack, dismiss = dismiss, direct = true,
                isPickerCurrent = isPickerCurrent, close = close,
                hostAcceptsCallbacks = acceptsCallbacks)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.CloudSourceBrowser(controller: AnimeController, detail: AnimeDetail, focus: AnimeEpisode?,
    media: CloudMedia, navigation: CloudNavigation, visible: Boolean, back: () -> Unit, dismiss: () -> Unit,
    direct: Boolean, isPickerCurrent: () -> Boolean, close: () -> Unit = dismiss,
    hostAcceptsCallbacks: () -> Boolean = { true }) {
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
        navigation.closeShare()
    }
    val settings = navigation.accountSettings
    val root = navigation.atRoot
    val currentVisible by rememberUpdatedState(visible)
    val currentNavigation by rememberUpdatedState(navigation)
    val mounted = remember(navigation) { mutableStateOf(false) }
    DisposableEffect(navigation) {
        mounted.value = true
        onDispose { mounted.value = false }
    }
    val currentPickerCheck by rememberUpdatedState(isPickerCurrent)
    val currentHostCheck by rememberUpdatedState(hostAcceptsCallbacks)
    fun canUseCurrentPicker() = mounted.value && currentNavigation === navigation && currentVisible &&
        isPickerCurrent() && currentPickerCheck() && currentHostCheck()
    val hasNativeQuark = remember(index.rows) {
        index.rows.any { isQuarkShare(it) && it.website != null }
    }
    val quarkAuth = if (quark != null || (root || settings != null) && hasNativeQuark) media.quarkShares.auth else null
    val quarkStatus = if (quarkAuth != null) quarkAuth.loginStatus.collectAsStateWithLifecycle().value else null
    LaunchedEffect(visible, quarkAuth) {
        if (visible) quarkAuth?.restoreLoginStatus()
    }
    fun canOpenQuarkSignIn(): Boolean {
        val status = quarkAuth?.loginStatus?.value ?: return false
        return currentVisible && status !is QuarkLoginStatus.Verified && status != QuarkLoginStatus.Checking
    }
    val clock = rememberSceneArrival(navigation, visible)
    // A cold lookup can outlive the sheet transition. Reveal its first batch once, then
    // keep the user's list and position as other channels arrive or a share closes.
    val resultsClock = rememberSceneArrival(navigation, visible && root &&
        (index.rows.isNotEmpty() || snapshot.items.isNotEmpty()))
    // The editor lives in this picker. Keep its per-visit results, provider and scroll;
    // returning is navigation only, not a retry or a new sign-in request.
    if (settings != null) {
        if (!settings.pending && accounts.none { it == settings.editing }) {
            AnimeMessage("此账号已变更，请返回资源列表", action = "返回资源", onAction = back)
        } else DriveSettingsPane(media, settings, visible, embedded = true, back = back, close = close,
            onAccountSaved = { navigation.savedAccount(settings, it) },
            canUseAccount = {
                canUseCurrentPicker() && navigation.accountSettings === settings &&
                    media.accounts.accounts.value.any { it == settings.editing }
            })
        return
    }
    val episode = focus?.let(::animeEpisodeLabel)
    val title = when {
        selected != null -> "网盘文件"
        folder != null -> "网盘目录"
        transfer != null -> "转存到网盘"
        website != null -> website.provider
        else -> listOfNotNull("网盘资源", episode).joinToString(" · ")
    }
    val status = if (root) remember(index, snapshot.items.size, snapshot.running, snapshot.failures) {
        index.cloudStatus(snapshot.items.size, snapshot.running.isNotEmpty(), snapshot.failures.isNotEmpty())
    } else episode
    CloudResultHeading(title, status, clock, close, back = back.takeUnless { root && direct },
        refresh = if (root) ({ controller.refreshDrives() }) else null,
        busy = index.busy || snapshot.running.isNotEmpty(), active = visible,
        accountBadge = if (quark != null && website != null && quark.login == null && quarkStatus != null) ({
            QuarkAccountBadge(quarkStatus, enabled = visible && quark.pending == null) {
                if (navigation.quark === quark && navigation.website === website && quark.login == null &&
                    quark.pending == null && canOpenQuarkSignIn()) quark.login = QuarkSignIn.QR
            }
        }) else null)
    Column(Modifier.fillMaxWidth().weight(1f, fill = website != null || folder != null || transfer != null)
        .padding(horizontal = 12.dp)
        .mediaSettingsPage(selected?.file?.key ?: folder ?: transfer ?: website ?: "resources", true)) {
        if (root) navigation.accountNote?.let {
            Text(it, Modifier.padding(horizontal = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (root && hasNativeQuark && quarkStatus != null) {
            FlowRow(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                AnimeQuietLabel("夸克网盘", Modifier.align(Alignment.CenterVertically))
                QuarkAccountBadge(quarkStatus, enabled = visible) {
                    if (navigation.atRoot && canOpenQuarkSignIn() && isPickerCurrent() && hostAcceptsCallbacks()) {
                        // This is account-only sign-in. Reuse an actual current share as the route,
                        // not a guessed URL or a pending media action from an earlier result.
                        val share = controller.indexResults.value?.takeIf { it.first == detail.subject.id }
                            ?.second?.rows?.firstOrNull { isQuarkShare(it) && it.website != null }
                        if (share != null) share.website?.let { navigation.open(share, it, signInOnly = true) }
                    }
                }
            }
        }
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
                quark, website, visible, dismiss,
                isCurrentVisit = { currentVisible && isPickerCurrent() &&
                    navigation.quark === quark && navigation.website === website },
                hostAcceptsCallbacks = hostAcceptsCallbacks,
                onSignedIn = { navigation.completeQuarkSignIn(quark) })
            website != null -> CloudSharePane(controller, detail, focus, website, back, dismiss,
                onTransfer = hint?.takeIf { it.transferAccounts(enabled).isNotEmpty() }?.let { source ->
                    { navigation.transfer = source }
                })
            else -> CloudResources(detail, focus, snapshot, index, enabled, navigation, resultsClock,
                quarkStatus = quarkStatus, active = visible, quarkSignIn = { share, site ->
                    if (navigation.atRoot && canOpenQuarkSignIn()) navigation.open(share, site, signInOnly = true)
                }, retryShares = { if (visible && navigation.atRoot) controller.retryShareIndex(detail.subject.id) },
                retryDrive = { controller.refreshDrives(it) },
                editAccount = { owner ->
                    if (canUseCurrentPicker() && navigation.atRoot &&
                        media.account(owner.id) == owner && controller.driveResults.value?.let { (subjectId, result) ->
                            subjectId == detail.subject.id && owner.id in result.failures
                        } == true) navigation.editAccount(owner)
                },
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

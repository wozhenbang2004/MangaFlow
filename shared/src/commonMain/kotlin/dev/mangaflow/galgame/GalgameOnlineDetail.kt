package dev.mangaflow.galgame

import dev.mangaflow.ui.MangaFormField
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.mangaflow.ui.RecoveryHint
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.ui.ManagementProgressTrack
import dev.mangaflow.ui.SearchProviderLine
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.motion.LocalMotionKeyboardFocus
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.CollectionTabs
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.PlatformNotices
import dev.mangaflow.ui.platform.copyText
import dev.mangaflow.ui.useLandscapeDestinationTabs
import dev.mangaflow.ui.motion.rememberTabLabelPixels
import dev.mangaflow.platform.monotonicTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private val galReleaseListSources = setOf(GalSource.CNGAL, GalSource.KUNGAL, GalSource.GALZY, GalSource.SHIONLIB, GalSource.TOUCHGAL)
private val galDetailSources = setOf(GalSource.KUNGAL, GalSource.VNDB, GalSource.YMGAL, GalSource.TWO_D_FAN,
    GalSource.NEXTMOE, GalSource.SHIONLIB, GalSource.TOUCHGAL, GalSource.GALZY, GalSource.BANGUMI, GalSource.CNGAL)

internal data class GalReleasePage(
    val rows: List<GalOnlineRelease>, val fetchedAt: Long, val page: String, val route: String, val owner: Any,
)
internal data class GalSourceIdentity(
    val stageId: String, val vndb: String?, val bangumi: Int?, val page: String,
    val keyword: String, val provider: GalSource?, val owner: Any,
)

private class GalSourceRequests {
    val pending = mutableStateMapOf<GalSource, Any>()
}

internal enum class GalEntryMode(val label: String, val playable: Boolean = false) {
    READY("开始游戏", true), RESUME("回到游戏", true), RUNNING("游戏运行中"),
    STARTING("正在启动游戏"), SAVING("正在处理存档"), FINISHING("正在结算游玩"), CHECKING("检查安装中"),
    MISSING("安装未确认"), CONFIGURE("选择运行方式");

    fun title(game: GalGame) = when {
        this != READY -> label
        !game.hasGalLaunchTarget() && game.browserPlayable -> "网页版游玩"
        else -> game.playLabel()
    }

    fun glyph(game: GalGame): ImageVector = when {
        this == MISSING -> Icons.Outlined.Layers
        this == CONFIGURE -> Icons.Outlined.Tune
        !playable -> Icons.Outlined.Schedule
        this == READY && game.hasWindowsFolder && resolveGalRunner(game) == GalRunner.AUTO -> Icons.Outlined.Tune
        this == READY && !game.hasGalLaunchTarget() && game.browserPlayable -> Icons.Outlined.Language
        else -> Icons.Outlined.PlayArrow
    }
}

internal fun GalGame.isListedGalEdition(device: GalDownloadPlatform?): Boolean =
    (hasGalLaunchTarget() || folderUri != null && device != null) && resolveGalRunner(this) != GalRunner.WINLATOR

internal fun GalGame.sourcesAvailable(sources: List<GalSource>) =
    (onlineSource == null || onlineSource in sources) &&
    (catalogReference == null || catalogReference.source in sources)

@Composable
internal fun galEntryMode(game: GalGame, library: GalGameLibrary, checks: GalAppChecks): GalEntryMode {
    val session = library.runningGame(game.id)
    return when {
        session?.display != null -> GalEntryMode.RESUME
        session != null -> GalEntryMode.RUNNING
        library.isStarting(game.id) -> GalEntryMode.STARTING
        library.activeSaveGame == game.id -> GalEntryMode.SAVING
        game.id in library.activeSessions -> GalEntryMode.FINISHING
        game.needsRunnerSetup() || !game.hasGalLaunchTarget() && !game.browserPlayable -> GalEntryMode.CONFIGURE
        else -> when (galInstallationState(game, checks)) {
            null -> GalEntryMode.CHECKING
            false -> GalEntryMode.MISSING
            true -> GalEntryMode.READY
        }
    }
}

private enum class GalWorkAction(val title: String, val icon: ImageVector) {
    WAIT("正在读取游戏库", Icons.Outlined.Schedule),
    PLAY("开始游戏", Icons.Outlined.PlayArrow),
    CONFIGURE("选择运行方式", Icons.Outlined.Tune),
    WEB("网页版游玩", Icons.Outlined.Language),
    DOWNLOAD("下载本机版", Icons.Outlined.Download),
    EDITIONS("查看本机版本", Icons.Outlined.Layers),
    SOURCE("打开作品页", Icons.Outlined.Language),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalOnlinePanel(
    initial: GalOnlineGame,
    initialTab: GalDetailTab,
    catalogOrigins: List<GalOnlineGame>,
    enabledSources: List<GalSource>,
    library: GalGameLibrary,
    canSave: Boolean,
    checks: GalAppChecks,
    lookup: GalGameLibrary.DiscoveryLookup,
    preferredVersion: GalVersionSelection?,
    account: Any,
    ownsVisit: () -> Boolean,
    active: Boolean,
    state: SaveableStateHolder,
    visitState: GalWorkVisitState,
    onDismiss: () -> Unit,
    onOpen: (GalOnlineGame) -> Unit,
    onRelatedWork: (GalOnlineGame) -> Unit,
    onDownload: (GalOnlineGame, GalDirectDownload) -> Unit,
    onPrepare: (GalOnlineGame, String, String?, String?) -> Unit,
    onApk: suspend (GalOnlineGame, String, GalDownloadedFile) -> Unit,
    onPlayInstalled: (GalGame) -> Unit,
    onBind: (GalOnlineGame, GalGame?) -> Unit,
    onEdit: (GalGame) -> Unit,
    onLocal: (GalGame) -> Unit,
    onSave: (GalOnlineGame, List<GalOnlineGame>) -> Unit,
    onArtwork: (GalOnlineGame, GalWorkImage, GalGame?, List<GalOnlineGame>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalMangaContext.current
    var tabName by rememberSaveable(initial.stageId) { mutableStateOf(initialTab.name) }
    val tab = GalDetailTab.entries.firstOrNull { it.name == tabName } ?: GalDetailTab.OVERVIEW
    var returnToVersions by rememberSaveable(initial.stageId) { mutableStateOf(false) }
    val chosen = visitState.choice ?: initial
    val offline = rememberGalOffline(context)
    val foreground = galInForeground()
    val detailWait = rememberGalSourceLimits(account)[chosen.source]
    val currentSources by rememberUpdatedState(enabledSources)
    val currentActive by rememberUpdatedState(active && foreground)
    if (chosen.source !in enabledSources) {
        GalPanel("来源暂不可用", onDismiss) {
            Text("请返回来源设置，检查来源是否已启用和账号授权。", style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    fun ownsWork() = ownsVisit() && account === touchGalSessionChanges.value && chosen.source in currentSources &&
        (chosen.source != GalSource.TOUCHGAL || touchGalAccessCurrent(account)) &&
        (visitState.choice ?: initial) == chosen
    var detailError by remember(chosen.stageId) { mutableStateOf(false) }
    var detailProblem by remember(chosen.stageId) { mutableStateOf<String?>(null) }
    var detailAttempt by remember(chosen.stageId) { mutableStateOf(0) }
    var detailNetworkIssue by remember(chosen.stageId) { mutableStateOf(false) }
    var settled by remember(chosen.stageId, chosen.pageUrl, detailAttempt, account) { mutableStateOf(false) }
    var detailLoading by remember(chosen.stageId) { mutableStateOf(chosen.source in galDetailSources && chosen.stageId !in visitState.completed) }
    LaunchedEffect(chosen.stageId, chosen.pageUrl, detailAttempt, account, active, foreground, offline) {
        if (!active || !foreground || settled || !ownsWork()) return@LaunchedEffect
        if (chosen.source !in galDetailSources || (chosen.stageId in visitState.completed && detailAttempt == 0)) return@LaunchedEffect
        detailNetworkIssue = offline || galOffline(context)
        if (detailNetworkIssue) {
            detailProblem = "作品资料尚未更新。".takeUnless { chosen.stageId in visitState.details }
            detailError = true
            detailLoading = false
            settled = true
            return@LaunchedEffect
        }
        detailLoading = true
        detailError = false
        detailProblem = null
        val owner = currentCoroutineContext()
        val refreshing = chosen.stageId in visitState.completed
        fun accepts(result: GalOnlineGame): Boolean =
            result.stageId == chosen.stageId && !result.galCatalogIdentityConflict(chosen) &&
                (chosen.source.kind != GalSourceKind.METADATA || result.pageUrl == chosen.pageUrl && result.matchesCatalogPage()) &&
                ownsWork()
        try {
            // A missing work is not a timeout. Keep that distinction across nullable adapters.
            var replied = false
            val detail = withTimeoutOrNull(24_000L) {
                withGalReadLimit(chosen.source, account) {
                    loadGalOnlineDetail(context, chosen, account) { partial ->
                        owner.ensureActive()
                        if (!refreshing && accepts(partial)) visitState.details = visitState.details + (chosen.stageId to partial)
                    }
                }.also { replied = true }
            }
            owner.ensureActive()
            if (!ownsWork()) return@LaunchedEffect
            if (detail != null && accepts(detail)) {
                visitState.details = visitState.details + (chosen.stageId to detail)
                visitState.completed = visitState.completed + chosen.stageId
            } else {
                detailError = true
                detailNetworkIssue = !replied || galOffline(context)
                detailProblem = when {
                    !replied -> "读取作品资料超时，请稍后重试。"
                    detail == null -> "来源未返回当前作品的资料，请在原站核对。"
                    else -> "返回的作品编号或页面不匹配，已停止更新。"
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            owner.ensureActive()
            detailNetworkIssue = failure.galConnectionFailure()
            if (ownsWork()) {
                detailProblem = galSourceFailure(failure)
                if (failure.galAccessDenied()) {
                    visitState.details = visitState.details - chosen.stageId
                    visitState.completed = visitState.completed - chosen.stageId
                    visitState.releases.keys.removeAll { it.substringAfter(':') == chosen.stageId }
                }
            }
            detailError = true
        } finally {
            detailLoading = false
        }
        settled = true
    }
    val anchor = visitState.details[initial.stageId] ?: initial
    val game = visitState.details[chosen.stageId] ?: chosen
    val summary = remember(game) { GalProfileSummary(game) }
    var description by remember(game.stageId) { mutableStateOf<GalWorkDescription?>(null) }
    val synopsis = description?.takeIf { it in summary.descriptions } ?: summary.descriptions.firstOrNull()
    var showProfile by remember(game.stageId) { mutableStateOf(false) }
    val record = visitState.record
    fun selection() = record.draft?.original?.let(::GalVersionSelection) ?: visitState.selectedBuilds[game.stageId]
        ?: preferredVersion.takeIf { chosen.stageId == initial.stageId }
    val preferred = selection()
    val preferredId = preferred?.id
    val device = currentGalDownloadPlatform
    val prelinked = remember(anchor, catalogOrigins, enabledSources) {
        (listOf(anchor) + catalogOrigins.filterNot(anchor::galCatalogIdentityConflict))
            .filter { it.source in enabledSources }.distinctBy(GalOnlineGame::stageId)
    }
    val relatedEditions = remember(prelinked, game, chosen.stageId, initial.stageId) {
        prelinked.filter { origin -> game.sameGalWork(origin) ||
            (chosen.stageId == initial.stageId && !game.galCatalogIdentityConflict(origin)) }
    }
    val origins = remember(game, relatedEditions) { (listOf(game) + relatedEditions).distinctBy(GalOnlineGame::stageId) }
    val matches = remember(lookup, origins) { lookup.visibleEditions(origins) }
    val records = remember(matches, enabledSources) { matches.filter { !it.hidden && it.sourcesAvailable(enabledSources) } }
    val recordsById = remember(records) { records.associateBy(GalGame::id) }
    val latestRecords by rememberUpdatedState(recordsById)
    val snapshot = library.items
    val canCreate = remember(lookup, origins, matches, preferredId) {
        preferredId == null && matches.isEmpty() && origins.none(lookup::mayContain)
    }
    // A record with no launch target can still own a score, progress or saves. Never
    // borrow the installed sibling's progress or silently choose the most recent one.
    val automatic = remember(records, lookup, game, origins) {
        records.singleOrNull()?.takeIf { lookup.automaticEdition(game, origins, it) }
    }
    val stored = if (preferred != null) recordsById[preferred.id]?.takeIf(preferred::matches) else automatic
    val currentStored by rememberUpdatedState(stored)
    val target = stored?.takeIf { it.isListedGalEdition(device) }
    val mode = target?.let { key(it.id) { galEntryMode(it, library, checks) } }
    val needsChoice = records.isNotEmpty() && stored == null
    val canWrite = canSave && (stored != null || canCreate)
    val imageOwner = if (needsChoice) null else stored?.takeIf { it in records }
    val images = remember(game, prelinked, imageOwner) {
        galCoverImages(game, prelinked.filter(game::sameGalWork), imageOwner)
    }
    val picture = remember(game.stageId, images) { GalCoverState(images, wide = true) }
    val savingRecord = record.saving
    var pendingTab by remember(stored?.id) { mutableStateOf<GalDetailTab?>(null) }
    var leaving by remember(stored?.id) { mutableStateOf(false) }
    fun selectTab(next: GalDetailTab) {
        if (tab == next || record.saving) return
        if (record.changed) {
            pendingTab = next
            return
        }
        record.draft = null
        if (next == GalDetailTab.SOURCES) returnToVersions = tab == GalDetailTab.EDITIONS
        tabName = next.name
    }
    fun dismissDetail() {
        if (record.saving) return
        if (record.changed) leaving = true else onDismiss()
    }
    LaunchedEffect(active, visitState.requestedTab) {
        val request = visitState.requestedTab ?: return@LaunchedEffect
        if (active && ownsWork()) {
            visitState.requestedTab = null
            selectTab(request)
        }
    }
    val guide = game.takeIf { it.source == GalSource.KUNGAL }
        ?: relatedEditions.firstOrNull { it.source == GalSource.KUNGAL }
    var entity by remember(game.stageId) { mutableStateOf<String?>(null) }
    var paneVisible by remember(visitState) { mutableStateOf(false) }
    val acceptsDetailInput = active && foreground && entity == null && !showProfile
    val reads = acceptsDetailInput && paneVisible
    val editionCatalog = rememberGalEditionCatalog(game, reads && tab == GalDetailTab.EDITIONS, offline,
        nextMoeEnabled = GalSource.NEXTMOE in enabledSources)
    val primary = target?.takeIf { mode?.playable == true }
    val configurable = target?.takeIf { mode == GalEntryMode.CONFIGURE }
    val singleFile = if (game.source == GalSource.AUTHOR && canSave)
        game.directFiles.singleOrNull(GalDirectDownload::isUsable) else null
    val fileState = singleFile?.let { library.downloads.gameState(it.key) }
    val currentFile = fileState?.takeIf { receipt ->
        receipt.work?.let { it.stageId == game.stageId && it.sameGalWork(game) } == true &&
            receipt.installedGameId?.let { it in recordsById } != false
    }
    val primaryAction = when {
        !library.loaded -> GalWorkAction.WAIT
        primary != null -> GalWorkAction.PLAY
        configurable != null -> GalWorkAction.CONFIGURE
        mode != null && mode != GalEntryMode.MISSING -> GalWorkAction.WAIT
        needsChoice || target != null -> GalWorkAction.EDITIONS
        game.browserPlayable -> GalWorkAction.WEB
        !offline && singleFile != null && library.downloads.restored && fileState == null -> GalWorkAction.DOWNLOAD
        device != null && (game.source in galReleaseListSources ||
            game.directFiles.any(GalDirectDownload::isUsable) || editionCatalog.remote ||
            editionCatalog.editions.isNotEmpty()) -> GalWorkAction.EDITIONS
        else -> GalWorkAction.SOURCE
    }
    // Keep Back and the tabs live for the discard prompt, but never leave the composition
    // through a launch, an editor or a linked work while its record is being changed.
    fun recordSettled() = !record.saving && !record.changed && !leaving && pendingTab == null
    val canOpenWork = acceptsDetailInput && recordSettled()
    val showRecord = !needsChoice
    val activity = when {
        stored != null -> galDetailProgress(stored) ?: "已入库 · 尚无游玩记录"
        needsChoice -> "库内关联 ${records.size} 个版本 · 请先核对"
        else -> null
    }
    fun currentAction(): Boolean = ownsWork() && currentActive && !showProfile && entity == null &&
        (visitState.details[chosen.stageId] ?: chosen) == game && library.items === snapshot
    fun currentVersion(candidate: GalGame): Boolean = currentAction() && recordSettled() &&
        !candidate.hidden && candidate.sourcesAvailable(currentSources) && latestRecords[candidate.id] == candidate
    fun selectVersion(version: GalGame): Boolean {
        if (!currentVersion(version)) return false
        record.draft = null
        visitState.selectedBuilds[game.stageId] = GalVersionSelection(version)
        return true
    }
    fun stillSelected(candidate: GalGame): Boolean {
        return currentStored == candidate && selection()?.matches(candidate) != false && currentVersion(candidate)
    }
    fun openProfile() {
        if (acceptsDetailInput && !leaving && pendingTab == null) showProfile = true
    }
    fun actionLabel(action: GalWorkAction, editionsVisible: Boolean): String = when {
        action == GalWorkAction.WAIT -> mode?.label ?: action.title
        action == GalWorkAction.EDITIONS && editionsVisible -> "定位版本列表"
        action == GalWorkAction.EDITIONS && needsChoice -> "选择库内版本"
        action == GalWorkAction.EDITIONS && mode == GalEntryMode.MISSING -> "查看安装版本"
        action == GalWorkAction.EDITIONS && currentFile?.fileIssue != null -> "核对下载包"
        action == GalWorkAction.EDITIONS && currentFile?.phase == GalDownloadPhase.READY -> "查看下载包"
        action == GalWorkAction.EDITIONS && currentFile != null -> "查看下载任务"
        action == GalWorkAction.EDITIONS && records.isEmpty() -> "查看版本与资源"
        action == GalWorkAction.PLAY && primary != null -> mode?.title(primary) ?: primary.playLabel()
        else -> action.title
    }

    CompositionLocalProvider(
        LocalMotionKeyboardFocus provides true,
        LocalGalDetailReads provides reads,
        LocalGalProfileLinkHandler provides { url ->
            if (!recordSettled()) {
                // Consume the link too: returning false would fall through to the web viewer.
                PlatformNotices.show("请先保存或放弃游玩记录的修改。")
                true
            } else if (!isGalKungalEntityPage(url)) false else {
                entity = url
                true
            }
        },
    ) {
        GalWorkDetailLayout(game, picture, initial.stageId, initialTab, tab, ::selectTab, ::dismissDetail,
            active && entity == null, detailLoading, state, modifier,
            profileVisible = showProfile && active, onProfile = ::openProfile, stageActivity = activity,
            onPaneVisible = { paneVisible = it },
            primaryLabel = actionLabel(primaryAction, tab == GalDetailTab.EDITIONS),
            profileSheet = { art ->
                GalProfileDataSheet(game, summary, synopsis, { description = it }, art, picture, onDismiss = { showProfile = false })
            },
            primary = { editionsVisible, openEditions ->
                val action = primaryAction
                val compact = LocalGalCompactDetail.current
                val label = actionLabel(action, editionsVisible)
                val style = MaterialTheme.typography.labelLarge
                val width = rememberTabLabelPixels(listOf(label), style.fontSize,
                    FontWeight.SemiBold, FontWeight.Medium, style).first()
                BoxWithConstraints {
                    val space = maxWidth
                    val tight = space < with(LocalDensity.current) { width.toDp() } + 72.dp
                    val icon = space >= with(LocalDensity.current) { width.toDp() } + 44.dp
                    val download = singleFile?.takeIf { action == GalWorkAction.DOWNLOAD }
                    key(game.stageId, action, target?.id, target?.addedAt, mode, download?.key) {
                        MotionButton(onClick = {
                            if (acceptsDetailInput && currentAction() && (recordSettled() || action == GalWorkAction.EDITIONS)) {
                                when (action) {
                                    GalWorkAction.WAIT -> Unit
                                    GalWorkAction.PLAY -> primary?.takeIf(::stillSelected)?.let(onPlayInstalled)
                                    GalWorkAction.CONFIGURE -> configurable?.takeIf { stillSelected(it) && selectVersion(it) }?.let(onEdit)
                                    GalWorkAction.WEB, GalWorkAction.SOURCE -> onOpen(game)
                                    GalWorkAction.EDITIONS -> openEditions()
                                    GalWorkAction.DOWNLOAD -> download?.let { file ->
                                        if (!galOffline(context) && library.downloads.restored &&
                                            library.downloads.gameState(file.key) == null) onDownload(game, file)
                                        openEditions()
                                    }
                                }
                            }
                        }, enabled = action != GalWorkAction.WAIT && (canOpenWork ||
                            action == GalWorkAction.EDITIONS && acceptsDetailInput && !savingRecord),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF5F3EF), contentColor = Color(0xFF171B25),
                                disabledContainerColor = Color(0xFF383E47), disabledContentColor = Color(0xFFD9DCE3)),
                            contentPadding = PaddingValues(horizontal = when {
                                tight -> 8.dp
                                compact -> 12.dp
                                else -> 20.dp
                            }, vertical = if (compact) 6.dp else 10.dp)) {
                            if (icon) {
                                val glyph = if (action == GalWorkAction.PLAY && primary != null && mode != null)
                                    mode.glyph(primary) else action.icon
                                Icon(glyph, null, modifier = Modifier.size(if (compact) 16.dp else 18.dp))
                                Spacer(Modifier.width(4.dp))
                            }
                            Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis, style = style)
                        }
                    }
                }
            },
            secondary = { asMenu ->
                val action = primaryAction
                key(game.stageId) {
                    GalDetailTools(asMenu, canOpenWork, canWrite, needsChoice, ::openProfile,
                        originLabel = if (action == GalWorkAction.WEB || action == GalWorkAction.SOURCE) null
                            else if (game.browserPlayable) "网页版游玩" else "打开${game.source.title}作品页",
                        onOrigin = { if (currentAction() && recordSettled()) onOpen(game) }, stored = stored != null,
                        onLibrary = {
                            if (recordSettled() && currentAction() && canWrite) {
                                if (stored == null && canCreate) onSave(game, origins)
                                else stored?.takeIf { stillSelected(it) && selectVersion(it) }?.let(onEdit)
                            }
                        })
                }
            }) {
            when (tab) {
                GalDetailTab.OVERVIEW -> {
                    if (library.loaded && !library.unreadable && preferredId != null && stored == null && !needsChoice)
                        Text("原先选择的本机版本已不可用，请重新核对游戏库。", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (stored != null || needsChoice) {
                        GalEditionSummary(stored, mode, records.size, library, canOpenWork) {
                            if (stored != null && stillSelected(stored) && selectVersion(stored)) onLocal(stored)
                            else if (stored == null && currentAction()) selectTab(GalDetailTab.EDITIONS)
                        }
                    }
                    if (canWrite && canCreate && showRecord) {
                        GalEditionActions(library, null, canOpenWork, game, origins) {
                            currentAction() && recordSettled()
                        }
                    }
                    if (stored != null && showRecord) {
                        if (stored.id in library.failedPlaytimes)
                            GalLastPlaySummary(stored, library, enabled = canSave && recordSettled())
                        GalLibraryRecordControls(stored, library, record, canSave && acceptsDetailInput) {
                            if (records.size > 1) MotionTextButton(onClick = { selectTab(GalDetailTab.EDITIONS) },
                                enabled = canOpenWork) { Text("切换版本 · ${records.size}") }
                            GalEditionActions(library, stored, canWrite && canOpenWork, game, origins, inRow = true,
                                automatic = preferred == null) {
                                stillSelected(stored)
                            }
                        }
                        if (record.changed && !savingRecord) Text("保存游玩记录后可继续启动或编辑作品。",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (detailError || game.profile.warnings.isNotEmpty()) {
                        detailProblem?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error) }
                        if (detailError && chosen.stageId in visitState.details) Text("更新失败，已保留上次读取的资料。",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        RecoveryHint(active = offline || detailNetworkIssue)
                        if (detailWait != null && detailWait.label !in detailProblem.orEmpty())
                            Text(detailWait.label, style = MaterialTheme.typography.bodySmall)
                        MotionTextButton(onClick = { if (ownsWork() && !chosen.source.paused(account)) detailAttempt++ },
                            enabled = !detailLoading && !offline && detailWait == null && acceptsDetailInput) {
                            Text(when {
                                detailLoading -> "正在更新作品资料…"
                                detailError -> "重新读取作品资料"
                                else -> "重试补充资料"
                            })
                        }
                    }
                    GalProfileSynopsis(game.stageId, synopsis, summary, showProfile, acceptsDetailInput, ::openProfile)
                    GalDetailSourceLink(game, acceptsDetailInput) { selectTab(GalDetailTab.SOURCES) }
                    if (stored != null && showRecord) {
                        if (device == GalDownloadPlatform.ANDROID && (stored.requestedRunner != null ||
                            stored.lastHostSession != null || stored.id in library.pendingHostWrites)) {
                            GalLastHostDetails(stored, library)
                        }
                    }
                    GalProfileOverview(game.stageId, summary)
                    if (stored != null && showRecord) GalTrackingControls(stored, library, canSave && recordSettled())
                }
                GalDetailTab.EDITIONS -> {
                    if (records.isNotEmpty()) {
                        // Keep the keyboard target and the point of comparison in place when
                        // selecting a version, returning from its editor or receiving a play receipt.
                        val ordered = remember(visitState, game.stageId, records, device) {
                            val prior = visitState.versionOrders[game.stageId].orEmpty()
                                .withIndex().associate { it.value to it.index }
                            records.sortedWith(compareBy<GalGame> { prior[GalVersionSelection(it)] ?: Int.MAX_VALUE }
                                .thenByDescending { it == stored }
                                .thenByDescending { it.isListedGalEdition(device) }
                                .thenByDescending { it.activityAt(GalRecentScope.ALL) })
                        }
                        val order = remember(ordered) { ordered.map { GalVersionSelection(it) } }
                        SideEffect { visitState.versionOrders[game.stageId] = order }
                        Text("游戏库 · ${records.size} 版 · 本机入口 ${ordered.count { it.isListedGalEdition(device) }}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val shown = rememberSaveable(game.stageId) { mutableStateOf(maxOf(4, ordered.indexOfFirst { it == stored } + 1)) }
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val split = ordered.size > 1 && maxWidth >= 620.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
                            val width = if (split) (maxWidth - 10.dp) / 2 else maxWidth
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (version in ordered.take(shown.value)) key(version.id, version.addedAt) {
                                    val entry = when {
                                        version == target -> mode
                                        version.isListedGalEdition(device) -> galEntryMode(version, library, checks)
                                        else -> null
                                    }
                                    GalEditionOption(version, entry, selected = version == stored,
                                        active = canOpenWork, canEdit = canSave, modifier = Modifier.width(width),
                                        association = when {
                                            version.isSameProviderWork(game) -> "同一作品页"
                                            version.vndbId != null && version.vndbId == game.catalogVndbId -> "VNDB ${version.vndbId}"
                                            version.bangumiId != null && version.bangumiId == game.bangumiId -> "Bangumi ${version.bangumiId}"
                                            else -> "关联来源"
                                        },
                                        onSelect = { if (selectVersion(version)) selectTab(GalDetailTab.OVERVIEW) },
                                        onLocal = { if (selectVersion(version)) onLocal(version) },
                                        onPlay = { if (selectVersion(version)) onPlayInstalled(version) },
                                        onEdit = { if (selectVersion(version)) onEdit(version) })
                                }
                            }
                        }
                        GalMoreVersions(shown, ordered.size, "库内版本", canOpenWork)
                        Spacer(Modifier.height(6.dp))
                    }
                    val cnGalEditionsLoaded = game.source == GalSource.CNGAL && (detailLoading || editionCatalog.editions.isNotEmpty())
                    val hasDownloads = device != null && !cnGalEditionsLoaded &&
                        (game.source in galReleaseListSources || game.directFiles.any(GalDirectDownload::isUsable))
                    if (hasDownloads) {
                        Text("${device?.title} 下载资源", style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        key(game.stageId) {
                            GalVersionList(game, library, visitState, checks, recordsById, account,
                                visible = paneVisible && canOpenWork, offline = offline, catalogIssue = editionCatalog.connectionIssue,
                                ownsPage = { ownsWork() && currentActive && tabName == GalDetailTab.EDITIONS.name &&
                                    paneVisible && entity == null && !showProfile && recordSettled() },
                                canBind = canWrite && canOpenWork && !needsChoice, canInstall = canSave && canOpenWork,
                                onDownload = { if (ownsWork() && currentActive) onDownload(game, it) },
                                onPrepare = { downloadKey, password, destination ->
                                    if (ownsWork() && currentActive) onPrepare(game, downloadKey, password, destination)
                                },
                                onApk = { downloadKey, file ->
                                    if (ownsWork() && currentActive) onApk(game, downloadKey, file)
                                },
                                onPlay = { if (selectVersion(it)) onPlayInstalled(it) },
                                onEdit = { if (selectVersion(it)) onEdit(it) }, onBind = {
                                    if (canWrite && currentAction() && recordSettled() && !needsChoice &&
                                        (stored?.let(::stillSelected) ?: canCreate)) onBind(game, stored)
                                    else PlatformNotices.show("请先核对本机版本和可见性。")
                                })
                        }
                    }
                    GalPublisherEditions(game, editionCatalog, showRecovery = !hasDownloads)
                    if (enabledSources.any { it != game.source } || prelinked.any { it.stageId != game.stageId }) {
                        MotionTextButton(onClick = { selectTab(GalDetailTab.SOURCES) }, enabled = acceptsDetailInput) {
                            Icon(Icons.Outlined.Language, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("从其他来源查找版本")
                        }
                    }
                    GalPatchControls(game.title, enabledSources, game.vndbId, game.aliases, game.bangumiId,
                        game.pageUrl.takeIf { game.source == GalSource.TWO_D_FAN }, guide?.pageUrl)
                    if (game.source == GalSource.TOUCHGAL) GalTouchGalPatchVersions(game, account, reads, offline) {
                        ownsWork() && currentActive && paneVisible && entity == null && !showProfile
                    }
                }
                GalDetailTab.PEOPLE -> GalProfilePeople(game)
                GalDetailTab.GALLERY -> {
                    val needsVersion = needsChoice || (preferredId != null && stored == null)
                    if (needsChoice || stored != null && records.size > 1) {
                        MotionTextButton(onClick = { selectTab(GalDetailTab.EDITIONS) }, enabled = acceptsDetailInput) {
                            Text(if (stored == null) "选择要更换图片的库内版本"
                                else "图片用于 · ${stored.libraryBuildLabel() ?: stored.title} · 切换版本")
                        }
                    } else if (needsVersion) {
                        Text("原版本已不可用，请重新打开对应的库记录后更换图片。",
                            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    // Dismiss an open preview if a newly found local install changes its destination.
                    key(stored?.id) {
                        GalProfileGallery(game, canWrite && canOpenWork && !needsVersion) { image ->
                            if (canWrite && canOpenWork && !needsVersion && recordSettled() && !showProfile &&
                                currentAction() && (stored == null || stillSelected(stored))) {
                                onArtwork(game, image, stored, origins)
                            }
                        }
                    }
                }
                GalDetailTab.RELATED -> GalProfileRelations(game, lookup, enabledSources, canOpenWork) { work ->
                    if (tabName == GalDetailTab.RELATED.name && canOpenWork && currentAction() && recordSettled() && work.source in currentSources &&
                        work.validWorkPage() && work.stageId != game.stageId) onRelatedWork(work)
                }
                GalDetailTab.REVIEWS -> GalWorkReviewSection(game, guide)
                GalDetailTab.GUIDES -> {
                    if (guide == null) Text("当前来源暂无可用的路线攻略。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else GalWalkthroughControls(guide.source, guide.pageUrl)
                }
                GalDetailTab.SOURCES -> {
                    GalSourceChoices(anchor, game, prelinked, enabledSources, reads, offline, visitState, account) { selected, confirmed ->
                        if (tabName == GalDetailTab.SOURCES.name && currentAction() && recordSettled() && selected.source in currentSources &&
                            selected.validWorkPage() && (selected.source != GalSource.TOUCHGAL || touchGalAccessCurrent(account))) {
                            val previous = visitState.details[selected.stageId]
                            if (previous != null && !selected.sameGalWork(previous)) {
                                PlatformNotices.show("作品页或编号已变化，请重新打开对应条目。")
                            } else {
                                if (confirmed && preferred != null && stored != null && stillSelected(stored) && selected.sameGalWork(game) &&
                                    selected.stageId !in visitState.selectedBuilds && stored in lookup.visibleEditions(listOf(selected))) {
                                    visitState.selectedBuilds[selected.stageId] = GalVersionSelection(stored)
                                }
                                visitState.choice = selected.takeUnless { it.stageId == anchor.stageId }
                                selectTab(if (confirmed && returnToVersions) GalDetailTab.EDITIONS else GalDetailTab.OVERVIEW)
                            }
                        }
                    }
                }
            }
        }
    }
    if (leaving || pendingTab != null) GalDiscardChanges("游玩记录", onCancel = {
        leaving = false
        pendingTab = null
    }, onDiscard = {
        val next = pendingTab
        record.draft = null
        pendingTab = null
        leaving = false
        if (next != null) selectTab(next) else onDismiss()
    })
    entity?.let { destination ->
        CompositionLocalProvider(LocalGalDetailReads provides (active && foreground)) {
            GalKungalEntityPage(destination, onWork = { work ->
                if (active && entity == destination && recordSettled()) {
                    entity = null
                    onRelatedWork(work)
                }
            }, onDismiss = { entity = null })
        }
    }
}

@Composable
private fun GalDetailTools(
    asMenu: Boolean,
    active: Boolean,
    canSave: Boolean,
    needsChoice: Boolean,
    onProfile: () -> Unit,
    originLabel: String?,
    onOrigin: () -> Unit,
    stored: Boolean,
    onLibrary: () -> Unit,
) {
    val libraryLabel = if (stored) "编辑库记录" else "加入游戏库"
    val libraryIcon = if (stored) Icons.Outlined.Edit else Icons.Outlined.BookmarkAdd
    val glyph = if (LocalGalCompactDetail.current) 18.dp else 21.dp
    if (needsChoice) {
        // Until an edition is selected, offer the source or profile, never a guessed library record.
        val label = originLabel ?: "作品资料"
        MotionIconButton(onClick = if (originLabel != null) onOrigin else onProfile, enabled = active, tooltip = label) {
            Icon(if (originLabel != null) Icons.Outlined.Language else Icons.Outlined.Info, label, Modifier.size(glyph))
        }
    } else if (asMenu && originLabel != null) {
        GalChoiceMenu("更多作品操作", enabled = active, overflowGlyph = glyph) {
            add(ActionMenuEntry(originLabel, icon = Icons.Outlined.Language, onClick = onOrigin))
            add(ActionMenuEntry(libraryLabel, enabled = canSave, icon = libraryIcon, onClick = onLibrary))
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!asMenu) {
                MotionTextButton(onClick = onLibrary, enabled = active && canSave,
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFF5F3EF))) {
                    Icon(libraryIcon, null, Modifier.size(glyph))
                    Spacer(Modifier.width(5.dp))
                    Text(libraryLabel, maxLines = 1)
                }
            } else MotionIconButton(onClick = onLibrary, enabled = active && canSave, tooltip = libraryLabel) {
                Icon(libraryIcon, libraryLabel, Modifier.size(glyph))
            }
            if (originLabel != null) {
                MotionIconButton(onClick = onOrigin, enabled = active, tooltip = originLabel) {
                    Icon(Icons.Outlined.Language, originLabel, Modifier.size(glyph))
                }
            }
        }
    }
}

private suspend fun loadGalOnlineDetail(
    context: PlatformContext,
    game: GalOnlineGame,
    account: Any,
    onPartial: (GalOnlineGame) -> Unit,
): GalOnlineGame? = when (game.source) {
    GalSource.KUNGAL -> loadGalKungalDetail(context, game)
    GalSource.VNDB -> loadGalVndbDetail(context, game, onPartial)
    GalSource.BANGUMI -> loadGalBangumiDetail(context, game, onPartial)
    GalSource.YMGAL -> loadGalYmgalDetail(context, game, onPartial)
    GalSource.TWO_D_FAN -> loadGal2DFanDetail(context, game)
    GalSource.NEXTMOE -> readGalNextMoeDetail(context, game)
    GalSource.SHIONLIB -> readGalShionlibDetail(context, game)
    GalSource.TOUCHGAL -> readGalTouchGalDetail(context, game, account)
    GalSource.GALZY -> readGalGalzyDetail(context, game)
    GalSource.CNGAL -> loadGalChineseDetail(context, game)
    else -> game
}

@Composable
private fun GalWorkReviewSection(game: GalOnlineGame, forum: GalOnlineGame?) {
    if (forum == null) {
        GalProfileScores(game)
        return
    }
    var tab by rememberSaveable(game.stageId, forum.stageId) { mutableStateOf(0) }
    val labels = listOf("评分与时长", "玩家评价", "讨论")
    if (useLandscapeDestinationTabs()) GalgameIconRail(tab, labels,
        listOf(Icons.Outlined.Schedule, Icons.Outlined.StarOutline, Icons.Outlined.Forum), { tab = it })
    else CollectionTabs(labels, tab, { tab = it }, Modifier.fillMaxWidth())
    when (tab) {
        1 -> GalKungalReviews(forum)
        2 -> GalKungalDiscussion(forum)
        else -> GalProfileScores(game)
    }
}

@Composable
private fun GalDetailSourceLink(game: GalOnlineGame, enabled: Boolean, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    MotionTextButton(onClick = onOpen, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurfaceVariant)) {
        Icon(Icons.Outlined.Language, null, Modifier.size(18.dp), tint = colors.primary)
        Spacer(Modifier.width(10.dp))
        Text(game.source.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text("换源", color = colors.primary, style = MaterialTheme.typography.labelLarge)
        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = colors.primary)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GalSourceChoices(
    anchor: GalOnlineGame,
    game: GalOnlineGame,
    known: List<GalOnlineGame>,
    enabledSources: List<GalSource>,
    active: Boolean,
    offline: Boolean,
    visit: GalWorkVisitState,
    account: Any,
    onSelect: (GalOnlineGame, Boolean) -> Unit,
) {
    val context = LocalMangaContext.current
    if (anchor.source !in enabledSources || anchor.source == GalSource.TOUCHGAL && !touchGalAccessCurrent(account)) {
        Text("初始来源不可用，请检查来源设置或重新打开作品。", style = MaterialTheme.typography.bodySmall)
        return
    }
    val providers = remember(enabledSources, known) {
        val knownProviders = known.mapTo(mutableSetOf(), GalOnlineGame::source)
        enabledSources.filterNot { it in knownProviders }
    }
    val names = remember(anchor) { anchor.lookupNames() }
    val keyword = visit.sourceKeyword?.takeIf { it in names } ?: names.firstOrNull().orEmpty()
    val scope = visit.sourceProvider
    val targets = remember(providers, scope) { providers.filter { scope == null || scope == it } }
    val paused = rememberGalSourceLimits(account)
    val routes = rememberGalRoutes(context, targets)
    val identity = GalSourceIdentity(anchor.stageId, anchor.vndbId, anchor.bangumiId, anchor.pageUrl, keyword, scope, account)
    val latest by rememberUpdatedState(identity)
    val currentRoutes by rememberUpdatedState(routes)
    val enabled by rememberUpdatedState(active)
    val submitted = visit.matchIdentity == identity
    val looking = submitted && visit.findingSources
    // Only an explicit action creates jobs. Leaving this tab or the foreground drops
    // outstanding work. Completed rows stay with this visit, in order of first response.
    val requests = remember(visit, identity, active, offline) { GalSourceRequests() }
    val currentRequests by rememberUpdatedState(requests)
    val pending = requests.pending
    val results = if (submitted) visit.sourceMatches.filterKeys { site ->
        site in routes && visit.matchRoutes[site] == routes[site]
    } else emptyMap()
    // A single provider changing its route or becoming unavailable must neither
    // discard a sibling's result nor authorise a new request to its replacement.
    LaunchedEffect(visit, identity, routes) {
        if (visit.matchIdentity == identity) {
            val valid = visit.matchRoutes.filter { (site, route) -> route == routes[site] }
            if (valid.size != visit.matchRoutes.size) {
                visit.matchRoutes = valid
                visit.sourceMatches = visit.sourceMatches.filterKeys { it in valid }
                pending.keys.toList().filterNot { it in valid }.forEach { pending.remove(it) }
            }
        }
    }
    fun eligible(site: GalSource) = enabled && latest == identity && account === touchGalSessionChanges.value &&
        site in targets && routes[site] == currentRoutes[site] && routes[site] == site.routeRevision() &&
        (site != GalSource.TOUCHGAL || touchGalAccessCurrent(account))
    fun request(sites: List<GalSource>) {
        if (currentRequests !== requests || keyword.isBlank() || sites.isEmpty()) return
        val ready = sites.filter { site ->
            eligible(site) && site !in pending && (site == GalSource.AUTHOR || !offline && !galOffline(context))
        }
        if (ready.isEmpty()) return
        if (visit.matchIdentity != identity) {
            visit.sourceMatches = emptyMap()
            visit.matchRoutes = emptyMap()
            visit.matchIdentity = identity
        }
        visit.sourceMatches = visit.sourceMatches.filterKeys { site -> visit.matchRoutes[site] == routes[site] }
        visit.matchRoutes = visit.matchRoutes + ready.associateWith { routes.getValue(it) }
        visit.sourceKeyword = keyword
        visit.findingSources = true
        ready.forEach { pending[it] = Any() }
    }
    if (looking && active) for (provider in targets) {
        val ticket = pending[provider]
        if (ticket != null && routes[provider] == visit.matchRoutes[provider]) key(provider) {
            LaunchedEffect(identity, ticket) {
                val prior = visit.sourceMatches[provider]
                if (!eligible(provider) || provider != GalSource.AUTHOR && galOffline(context)) {
                    if (pending[provider] === ticket) pending.remove(provider)
                } else {
                    val result = readRelatedGalSource(context, anchor, provider, account, keyword, refresh = prior != null)
                    currentCoroutineContext().ensureActive()
                    if (pending[provider] === ticket && currentRequests === requests) {
                        pending.remove(provider)
                        if (visit.matchIdentity == identity && visit.findingSources && eligible(provider)) {
                            val retain = result.error != null && !result.needsAuthorization && !result.accessDenied &&
                                result.confirmed.isEmpty() && result.candidates.isEmpty()
                            val visible = if (retain && prior != null)
                                result.copy(confirmed = prior.confirmed, candidates = prior.candidates) else result
                            visit.sourceMatches = visit.sourceMatches + (provider to visible)
                        }
                    }
                }
            }
        }
    }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(colors.primary.copy(alpha = .08f), RoundedCornerShape(16.dp))
        .padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("当前来源 · ${game.source.title}", Modifier.semantics { heading() },
            style = MaterialTheme.typography.labelLarge, color = colors.primary, fontWeight = FontWeight.Bold)
        Text(game.title, style = MaterialTheme.typography.titleMedium)
        val byline = listOfNotNull(game.info.developer, game.released, game.source.kind.title)
            .filter(String::isNotBlank).distinct().joinToString(" · ")
        if (byline.isNotBlank()) Text(byline, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        if (game.stageId != anchor.stageId) MotionTextButton(onClick = { onSelect(anchor, true) }, enabled = active) {
            Text("返回初始来源 · ${anchor.source.title}")
        }
    }
    @Composable
    fun Origin(origin: GalOnlineGame, confirmed: Boolean = true, reply: GalRelatedResults? = null) {
        if (origin.stageId != game.stageId && origin.stageId != anchor.stageId) key(origin.stageId, origin.pageUrl) {
            val evidence = when {
                !confirmed -> "名称相似 · 待核对"
                origin.catalogVndbId != null && origin.catalogVndbId == anchor.catalogVndbId -> "VNDB ${origin.catalogVndbId}"
                origin.bangumiId != null && origin.bangumiId == anchor.bangumiId -> "Bangumi ${origin.bangumiId}"
                else -> null
            }
            MotionTextButton(onClick = {
                val available = reply == null || visit.findingSources && eligible(origin.source) && visit.matchIdentity == identity &&
                    visit.sourceMatches[origin.source] === reply && origin.source !in pending
                if (available && origin.validWorkPage()) onSelect(origin, confirmed)
            }, enabled = active && origin.source !in pending,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(listOfNotNull(origin.source.title, origin.released, evidence).joinToString(" · "),
                        style = MaterialTheme.typography.labelLarge)
                    Text(origin.title, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (!confirmed) origin.info.developer?.takeIf(String::isNotBlank)?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
                Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp))
            }
        }
    }
    for (origin in known) Origin(origin)
    if (providers.isEmpty() || keyword.isBlank()) return
    val checksId = anchor.catalogVndbId != null && targets.any { it == GalSource.NEXTMOE || it == GalSource.SHIONLIB }
    Text("跨站查找 · ${anchor.source.title}", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
    Text(listOfNotNull(keyword, if (checksId) "VNDB ${anchor.catalogVndbId}" else null).joinToString(" · "),
        style = MaterialTheme.typography.bodyMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        if (names.size > 1) GalChoiceMenu("标题与别名", enabled = active) {
            names.forEach { name -> add(ActionMenuEntry(name, selected = name == keyword) {
                if (latest == identity && name != keyword) {
                    pending.clear()
                    visit.sourceKeyword = name
                }
            }) }
        }
        val rangeLabel = if (targets.isEmpty()) "切换查找范围" else scope?.title ?: "全部其余来源 · ${targets.size}"
        GalChoiceMenu(rangeLabel, enabled = active) {
            if (providers.size > 1 || targets.isEmpty()) add(ActionMenuEntry("全部其余来源 · ${providers.size}", selected = scope == null) {
                if (latest == identity && scope != null) {
                    pending.clear()
                    visit.sourceProvider = null
                }
            })
            providers.forEach { site -> add(ActionMenuEntry(site.title, selected = scope == site) {
                if (latest == identity && scope != site) {
                    pending.clear()
                    visit.sourceProvider = site
                }
            }) }
        }
        if (targets.isEmpty()) Text("原来源已不可用或已列出，请重新选择。", style = MaterialTheme.typography.bodySmall)
        else if (!submitted) MotionButton(onClick = { request(targets) },
            enabled = active && targets.any { it !in paused } && (!offline || targets.all { it == GalSource.AUTHOR })) { Text("开始查找") }
        else MotionTextButton(onClick = {
            pending.clear()
            visit.findingSources = !looking
        }, enabled = active) {
            Text(when {
                !looking -> "展开结果"
                pending.isNotEmpty() -> "停止并收起"
                else -> "收起结果"
            })
        }
    }
    RecoveryHint(active = offline || looking && results.values.any { it.connectionIssue })
    for (site in targets) {
        val wait = paused[site]
        if (wait != null && (!looking || results[site]?.error == null))
            Text("${site.title} · ${wait.label}", style = MaterialTheme.typography.bodySmall)
    }
    if (!looking || targets.isEmpty()) return
    val interrupted = targets.filter { it !in pending && it !in results }
    val failed = results.filter { (provider, result) -> result.error != null && provider !in pending }
    val retryable = (interrupted + failed.filterValues { !it.needsAuthorization && !it.accessDenied }.keys)
        .filterNot { it in paused }
    val finished = results.keys.count { it !in pending }
    val summary = listOfNotNull(
        if (pending.isNotEmpty() || interrupted.isNotEmpty()) "已返回 $finished / ${targets.size}" else "已返回 $finished 个来源",
        "${results.values.sumOf { it.confirmed.size }} 个匹配",
        "${results.values.sumOf { it.candidates.size }} 个待核对".takeIf { results.values.any { it.candidates.isNotEmpty() } },
        "${failed.size} 个异常".takeIf { failed.isNotEmpty() },
    ).joinToString(" · ")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        Text(summary, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        if (retryable.size > 1) MotionTextButton(onClick = { request(retryable) },
            enabled = active && !offline) { Text("重试 ${retryable.size} 个来源") }
    }
    for ((provider, result) in results) key(provider) {
        for (match in result.confirmed) Origin(match, reply = result)
        for (candidate in result.candidates) Origin(candidate, confirmed = false, reply = result)
        val problem = result.error
        val hint = result.hint
        if (problem != null) {
            val status = when {
                provider in pending -> "核对中…"
                result.needsAuthorization -> "请到来源设置更新授权"
                result.accessDenied -> "访问受限"
                provider in paused -> "等待重试"
                result.confirmed.isNotEmpty() || result.candidates.isNotEmpty() -> "核对未完成 · 保留条目"
                else -> "暂未完成"
            }
            SearchProviderLine(provider.title, status, problem,
                onRetry = if (active && !offline && provider !in paused && provider !in pending && !result.needsAuthorization)
                    ({ request(listOf(provider)) }) else null, actionLabel = "重试") {
                Icon(Icons.Outlined.Language, null, Modifier.size(17.dp), tint = colors.error)
            }
        } else if (hint != null) {
            Text("${provider.title} · $hint", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
    if (pending.isNotEmpty()) {
        Text("查找中 · " + targets.filter { it in pending }.joinToString("、") { it.title },
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
    for (site in interrupted) key(site) {
        val started = site in visit.matchRoutes
        SearchProviderLine(site.title, if (started) "查找已中断" else "尚未查找", null,
            onRetry = if (active && site !in paused && (!offline || site == GalSource.AUTHOR)) ({ request(listOf(site)) }) else null,
            actionLabel = if (started) "重试" else "查找") {
            Icon(Icons.Outlined.Language, null, Modifier.size(17.dp))
        }
    }
    if (finished == targets.size && results.values.all { it.error == null && it.hint == null &&
            it.confirmed.isEmpty() && it.candidates.isEmpty() }) {
        Text("没有匹配条目，可选其他标题或别名再查。", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun galGameReadyToOpen(game: GalGame): Boolean = galInstallationState(game) == true

@Composable
internal fun galInstallationState(game: GalGame, checks: GalAppChecks? = null): Boolean? {
    val packageName = game.androidPackageName ?: return true
    val context = LocalMangaContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    var installed by remember(checks, context, lifecycle, packageName, game.androidSigningKey, game.androidVersionCode) {
        mutableStateOf(checks?.cached(game))
    }
    LaunchedEffect(checks, context, lifecycle, packageName, game.androidSigningKey, game.androidVersionCode) {
        if (!lifecycle.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
        installed = try {
            checks?.installed(game) ?: isGalAppShortcutInstalled(context, packageName, game.androidSigningKey, game.androidVersionCode)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }
    return installed
}

@Composable
private fun GalMoreVersions(
    shown: MutableState<Int>, total: Int, label: String, enabled: Boolean = true,
) {
    if (shown.value < total) MotionTextButton(onClick = {
        shown.value = minOf(total, shown.value + 8)
    }, enabled = enabled) {
        Text("更多$label · ${shown.value} / $total")
    }
}

@Composable
private fun GalVersionList(
    game: GalOnlineGame,
    library: GalGameLibrary,
    visit: GalWorkVisitState,
    checks: GalAppChecks,
    recordsById: Map<String, GalGame>,
    account: Any,
    visible: Boolean,
    offline: Boolean,
    catalogIssue: Boolean,
    ownsPage: () -> Boolean,
    canBind: Boolean,
    canInstall: Boolean,
    onDownload: (GalDirectDownload) -> Unit,
    onPrepare: (String, String?, String?) -> Unit,
    onApk: suspend (String, GalDownloadedFile) -> Unit,
    onPlay: (GalGame) -> Unit,
    onEdit: (GalGame) -> Unit,
    onBind: () -> Unit,
) {
    val context = LocalMangaContext.current
    val openWebsite = LocalGalWebsiteOpener.current
    val device = currentGalDownloadPlatform ?: return
    val downloads = library.downloads
    val scope = rememberCoroutineScope()
    val cacheKey = "${device.name}:${game.stageId}"
    val wait = rememberGalSourceLimits(account)[game.source]
    val route = rememberGalRoutes(context, listOf(game.source)).getValue(game.source)
    val session = remember(visit, cacheKey, game.pageUrl, route, account) { Any() }
    val cached = visit.releases[cacheKey]?.takeIf { it.page == game.pageUrl && it.route == route && it.owner === account }
    var releases by remember(session) { mutableStateOf(cached?.rows) }
    var releaseFailed by remember(session) { mutableStateOf(false) }
    var releaseProblem by remember(session) { mutableStateOf<String?>(null) }
    var releaseAttempt by remember(session) { mutableStateOf(0) }
    var releaseSettled by remember(session, releaseAttempt) { mutableStateOf(false) }
    var releaseNetworkIssue by remember(session) { mutableStateOf(false) }
    fun currentRelease() = ownsPage() && account === touchGalSessionChanges.value && game.source.routeRevision() == route
    // Resolving a signed link is part of the tap, never queued for a later foreground session.
    // The download centre owns a transfer only after the selected row is still current.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val resolver = key(visible, offline, session, releaseAttempt) { rememberCoroutineScope() }
    var resolving by remember(resolver) { mutableStateOf<String?>(null) }
    var resolved by remember(resolver) { mutableStateOf<Map<String, GalKungalResolved>>(emptyMap()) }
    var resolveFailed by remember(resolver) { mutableStateOf<String?>(null) }
    var resolveProblem by remember(resolver) { mutableStateOf<String?>(null) }
    var resolveNetworkIssue by remember(resolver) { mutableStateOf(false) }
    val hasList = game.source in galReleaseListSources
    LaunchedEffect(session, releaseAttempt, visible, offline) {
        if (!hasList || !visible || releaseSettled) return@LaunchedEffect
        val page = cached
        if (releaseAttempt == 0 && page != null && monotonicTimeMillis() - page.fetchedAt in 0L..120_000L) {
            releaseSettled = true
            return@LaunchedEffect
        }
        releaseFailed = false
        releaseProblem = null
        releaseNetworkIssue = offline || galOffline(context)
        if (releaseNetworkIssue) {
            releaseFailed = true
            releaseSettled = true
            return@LaunchedEffect
        }
        try {
            var partial: String? = null
            var partialNetwork = false
            val result = withTimeoutOrNull(14_000L) {
                withGalReadLimit(game.source, account) {
                    when (game.source) {
                        GalSource.KUNGAL -> loadGalKungalReleases(context, game) { part, failure ->
                            partial = "$part · ${galSourceFailure(failure)}"
                            partialNetwork = failure.galConnectionFailure()
                        }
                        GalSource.GALZY -> loadGalGalzyReleases(context, game)
                        GalSource.SHIONLIB -> loadGalShionlibReleases(context, game)
                        GalSource.TOUCHGAL -> loadGalTouchGalReleases(context, game, account)
                        GalSource.CNGAL -> loadGalChineseReleases(context, game)
                        else -> emptyList()
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            if (!currentRelease()) return@LaunchedEffect
            if (result == null) {
                releaseFailed = true
                releaseNetworkIssue = true
                releaseProblem = "读取发行版本超时，请检查网络或来源线路。"
            } else {
                val rows = result.mapNotNull(GalOnlineRelease::forGalDevice)
                releases = rows
                visit.releases.remove(cacheKey)
                if (partial == null) {
                    visit.releases[cacheKey] = GalReleasePage(rows, monotonicTimeMillis(), game.pageUrl, route, account)
                    if (visit.releases.size > 6) visit.releases.remove(visit.releases.keys.first())
                } else {
                    releaseProblem = partial
                    releaseNetworkIssue = partialNetwork
                    releaseFailed = true
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            currentCoroutineContext().ensureActive()
            if (!currentRelease()) return@LaunchedEffect
            releaseProblem = galSourceFailure(failure)
            releaseNetworkIssue = failure.galConnectionFailure()
            if (failure.galAccessDenied()) {
                visit.releases.remove(cacheKey)
                releases = null
                resolved = emptyMap()
            }
            releaseFailed = true
        }
        releaseSettled = true
    }

    if (downloads.restoreFailed || downloads.saveFailed) {
        MotionTextButton(onClick = { scope.launch { downloads.retryReceipts() } }) {
            Text(if (downloads.restoreFailed) "下载记录读取失败 · 重新读取" else "下载记录未保存 · 重试保存")
        }
    }

    @Composable
    fun Actions(label: String, downloadKey: String, password: String?, needsLink: Boolean = false, start: () -> Unit) {
        val state = downloads.gameState(downloadKey)
        if (state != null && (state.work?.let { it.stageId == game.stageId && it.sameGalWork(game) } != true ||
            state.installedGameId?.let { id -> id !in recordsById && library.items?.any { it.id == id } == true } == true)) {
            Text("$label · 关联版本已变化，请在游戏下载中核对。", style = MaterialTheme.typography.bodySmall)
            return
        }
        // A receipt can outlive a rebind or a visibility change. It never establishes work identity.
        val saved = state?.installedEntry(recordsById)
        val installed = saved?.takeIf { it.hasGalLaunchTarget() && it.isListedGalEdition(device) }
        val mode = if (installed != null) galEntryMode(installed, library, checks) else null
        val registered = installed?.takeUnless { mode == GalEntryMode.MISSING }
        val configure = saved?.takeIf { mode == GalEntryMode.CONFIGURE || it.folderUri != null && registered == null }
        GalFileActions(label, state, registered, mode, onStart = {
            if (currentRelease() && (!needsLink || releaseSettled && !game.source.paused(account)) &&
                downloads.gameState(downloadKey) === state && !galOffline(context) &&
                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) start()
        }, onCancel = { downloads.cancel(downloadKey, state) }, onHold = {
            if (state != null) downloads.toggleWaiting(downloadKey, state)
        },
            installer = { file -> GalInstallerButton(downloads, downloadKey, file, canInstall, scope) { onApk(downloadKey, file) } },
            recovery = { if (state != null) GalFileRecovery(downloads, downloadKey, state) },
            onBind = onBind, canBind = canBind,
            onPrepare = { entered, destination ->
                if (downloads.gameState(downloadKey) === state) onPrepare(downloadKey, entered ?: password, destination)
            }, onPlay = { if (currentRelease() && downloads.gameState(downloadKey) === state) onPlay(it) },
            onConfigure = configure?.let { entry -> {
                if (canBind && currentRelease() && downloads.gameState(downloadKey) === state) onEdit(entry)
            } },
            resolving = resolving == downloadKey, canStart = visible && !offline && resolving == null && downloads.restored &&
                (!needsLink || releaseSettled && wait == null))
    }

    val direct = remember(game.directFiles) { game.directFiles.filter(GalDirectDownload::isUsable) }
    val transferIssue = downloads.states.values.any { it.connectionIssue && it.work?.stageId == game.stageId }
    RecoveryHint(active = offline || releaseNetworkIssue || resolveNetworkIssue || catalogIssue || transferIssue)
    val directLimit = rememberSaveable(cacheKey) { mutableStateOf(8) }
    for (item in direct.take(directLimit.value)) key(item.key) {
        Actions(item.label, item.key, item.archivePassword) { onDownload(item) }
    }
    GalMoreVersions(directLimit, direct.size, "直连资源")
    if (hasList && releases == null && !releaseFailed) Text("正在读取发行版本…")
    releaseProblem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    if (hasList && wait != null && wait.label !in releaseProblem.orEmpty() && wait.label !in resolveProblem.orEmpty())
        Text(wait.label, style = MaterialTheme.typography.bodySmall)
    if (releaseFailed) MotionTextButton(onClick = { if (currentRelease() && !game.source.paused(account)) releaseAttempt++ },
        enabled = visible && !offline && resolving == null && wait == null) {
        Text(if (releases.isNullOrEmpty()) "重试发行版本" else "已显示可用版本 · 重新核对")
    }
    if (hasList && !releaseFailed && releases?.isEmpty() == true && direct.isEmpty()) {
        Text("这个来源暂无已确认的 ${device.title} 资源。", style = MaterialTheme.typography.bodySmall)
    }
    val rows = releases.orEmpty()
    val releaseLimit = rememberSaveable(cacheKey) { mutableStateOf(8) }
    for (release in rows.take(releaseLimit.value)) {
        val resourceId = release.kungalResourceId
        val galzyFile = release.galzyFile
        val downloadKey = resourceId?.let { kungalKey(it, release.kungalKind) } ?: galzyFile?.let(::galzyKey)
        if (downloadKey == null) {
            MotionButton(onClick = {
                if (currentRelease() && release in releases.orEmpty() && !openWebsite(release.url, release.label))
                    PlatformNotices.show("无法打开发行入口。")
            }) { Text(release.label) }
        } else key(downloadKey) {
            val address = resolved[downloadKey]
            if (resolveFailed == downloadKey) Text(resolveProblem ?: "未取得可用的下载地址，请重新选择此版本。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            if (address == null || address.download != null || downloads.gameState(downloadKey) != null) {
                Actions(release.label, downloadKey, address?.archivePassword, needsLink = true) {
                    if (resolving == null && release in releases.orEmpty()) {
                        val expected = downloads.gameState(downloadKey)
                        resolving = downloadKey
                        resolved = resolved - downloadKey
                        resolveFailed = null
                        resolveProblem = null
                        resolveNetworkIssue = false
                        resolver.launch {
                            try {
                                val value = withTimeoutOrNull(16_000L) {
                                    withGalReadLimit(game.source, account) {
                                        if (resourceId != null) resolveGalKungalDownload(context, game, resourceId, release.kungalKind)
                                        else GalKungalResolved(download = galzyFile?.let { resolveGalGalzyDownload(context, it) })
                                    }
                                }
                                currentCoroutineContext().ensureActive()
                                if (!currentRelease() || resolving != downloadKey || release !in releases.orEmpty() ||
                                    downloads.gameState(downloadKey) !== expected || galOffline(context) ||
                                    !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@launch
                                if (value == null) {
                                    resolveFailed = downloadKey
                                    resolveProblem = "取得下载地址超时，未开始下载。"
                                    resolveNetworkIssue = true
                                } else {
                                    val directFile = value.download?.takeIf(GalDirectDownload::isUsable)
                                    if (directFile == null && value.links.isEmpty() && value.pageUrl == null) {
                                        resolveFailed = downloadKey
                                    } else {
                                        resolved = resolved + (downloadKey to value.copy(download = directFile))
                                        directFile?.copy(archivePassword = value.archivePassword)?.let(onDownload)
                                    }
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                currentCoroutineContext().ensureActive()
                                if (currentRelease() && resolving == downloadKey && release in releases.orEmpty()) {
                                    resolveFailed = downloadKey
                                    resolveProblem = galSourceFailure(failure)
                                    resolveNetworkIssue = failure.galConnectionFailure()
                                }
                            } finally {
                                resolving = null
                            }
                        }
                    }
                }
            }
            if (address != null) GalResourceLinks(address)
        }
        release.edition?.let { GalResourceEditionFacts(it) }
    }
    GalMoreVersions(releaseLimit, rows.size, "发行版本")
}

@Composable
private fun GalResourceEditionFacts(edition: GalWorkEdition) {
    val details = listOfNotNull(edition.released, edition.kind) + edition.platforms + edition.languages + edition.companies + edition.notes
    if (details.isNotEmpty()) Text(details.distinct().joinToString(" · "), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun GalTouchGalPatchVersions(
    game: GalOnlineGame, account: Any, visible: Boolean, offline: Boolean, ownsPage: () -> Boolean,
) {
    val context = LocalMangaContext.current
    val openWebsite = LocalGalWebsiteOpener.current
    val pause = rememberGalSourceLimits(account)[GalSource.TOUCHGAL]
    var showing by remember(game.stageId, account) { mutableStateOf(false) }
    var attempt by remember(game.stageId, account) { mutableStateOf(0) }
    var patches by remember(game.stageId, account) { mutableStateOf<List<GalOnlineRelease>?>(null) }
    var failed by remember(game.stageId, attempt, account) { mutableStateOf(false) }
    var issue by remember(game.stageId, attempt, account) { mutableStateOf<String?>(null) }
    var connectionIssue by remember(game.stageId, attempt, account) { mutableStateOf(false) }
    LaunchedEffect(game.stageId, account, showing, attempt, visible, offline) {
        if (!visible || !showing || patches != null || failed) return@LaunchedEffect
        if (offline || galOffline(context)) {
            connectionIssue = true
            failed = true
            return@LaunchedEffect
        }
        try {
            val result = withTimeoutOrNull(13_000L) {
                withGalReadLimit(GalSource.TOUCHGAL, account) { loadGalTouchGalPatchReleases(context, game, account) }
            }?.mapNotNull(GalOnlineRelease::forGalDevice)
            currentCoroutineContext().ensureActive()
            if (account !== touchGalSessionChanges.value) return@LaunchedEffect
            patches = result
            failed = patches == null
            connectionIssue = failed
            if (failed) issue = "读取 TouchGal 补丁超时。"
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (account !== touchGalSessionChanges.value) return@LaunchedEffect
            issue = galSourceFailure(failure)
            connectionIssue = failure.galConnectionFailure()
            failed = true
        }
    }
    MotionTextButton(onClick = { showing = !showing }) { Text(if (showing) "收起 TouchGal 补丁" else "查看 TouchGal 补丁") }
    if (!showing) return
    issue?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    when {
        failed -> {
            RecoveryHint(active = connectionIssue || offline)
            MotionTextButton(onClick = { if (ownsPage() && !GalSource.TOUCHGAL.paused(account)) attempt++ },
                enabled = visible && !offline && pause == null) { Text("重试 TouchGal 补丁") }
        }
        patches == null -> Text("正在读取 TouchGal 补丁…")
        patches.orEmpty().isEmpty() -> Text("TouchGal 暂无此作品的补丁记录。")
    }
    for (patch in patches.orEmpty()) {
        MotionTextButton(onClick = {
            if (showing && ownsPage() && patch in patches.orEmpty() && !openWebsite(patch.url, patch.label))
                PlatformNotices.show("无法打开补丁资源页。")
        }) { Text(patch.label) }
        patch.edition?.let { GalResourceEditionFacts(it) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GalResourceLinks(result: GalKungalResolved) {
    val context = LocalMangaContext.current
    val openWebsite = LocalGalWebsiteOpener.current
    for ((label, code) in listOf("提取码" to result.extractionCode, "解压密码" to result.archivePassword)) {
        if (!code.isNullOrBlank()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("$label  $code", modifier = Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall)
                MotionTextButton(onClick = {
                    PlatformNotices.show(if (copyText(context, label, code)) "已复制$label。" else "复制${label}失败。")
                }) { Text("复制$label") }
            }
        }
    }
    if (result.download == null) {
        for (mirror in result.links) MotionButton(onClick = {
            if (!openWebsite(mirror.url, mirror.label)) PlatformNotices.show("无法打开下载链接。")
        }) { Text(mirror.label) }
        result.pageUrl?.let { page ->
            MotionTextButton(onClick = {
                if (!openWebsite(page, "资源站资源")) PlatformNotices.show("无法打开资源页。")
            }) { Text("查看资源页") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GalFileActions(
    label: String,
    state: GalDownloadState?,
    installed: GalGame?,
    mode: GalEntryMode?,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onHold: () -> Unit,
    installer: @Composable (GalDownloadedFile) -> Unit,
    recovery: @Composable () -> Unit,
    onBind: () -> Unit,
    onPrepare: (String?, String?) -> Unit,
    onPlay: (GalGame) -> Unit,
    onConfigure: (() -> Unit)?,
    canBind: Boolean,
    resolving: Boolean = false,
    canStart: Boolean = true,
) {
    var password by remember(state?.file?.location) { mutableStateOf("") }
    var enterPassword by remember(state?.file?.location) { mutableStateOf(false) }
    if (state != null && (state.cancelling || state.registering)) {
        GalLoadingLine(if (state.cancelling) "$label · 正在取消…" else "$label · 正在入库…")
        return
    }
    when (state?.phase) {
        GalDownloadPhase.WAITING, GalDownloadPhase.TRANSFERRING -> {
            val current = requireNotNull(state)
            val total = current.total?.takeIf { it > 0 }
            if (current.file != null) {
                GalTransferRow("$label · 已下载，等待解压", "取消解压", onCancel)
                return
            }
            if (current.phase == GalDownloadPhase.WAITING) {
                Text("$label · " + if (current.held) "已暂停排队" else "排队中", style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MotionTextButton(onClick = onHold) { Text(if (current.held) "继续排队" else "暂停排队") }
                    MotionTextButton(onClick = onCancel) { Text("取消下载") }
                }
                return
            }
            if (total != null) ManagementProgressTrack((current.received.toDouble() / total).toFloat().coerceIn(0f, 1f),
                "$label · 下载进度", MaterialTheme.colorScheme.primary, Modifier.fillMaxWidth().height(3.dp), interpolateSteps = false)
            val status = "$label · ${galTransferAmount(current.received)}" +
                (total?.let { " / ${galTransferAmount(it)}" } ?: "")
            GalTransferRow(status, "取消下载", onCancel, busy = total == null)
        }
        GalDownloadPhase.PREPARING -> {
            val current = requireNotNull(state)
            if (current.verifying) GalTransferRow("$label · 正在核对下载包", "取消检查", onCancel, busy = true)
            else GalTransferRow("$label · 正在解压 · ${galTransferAmount(current.received)}", "取消解压", onCancel, busy = true)
        }
        GalDownloadPhase.READY -> state?.file?.let { file ->
            Text(if (installed == null) "已下载 · ${file.fileName}" else "已入库 · ${installed.title}",
                style = MaterialTheme.typography.bodyMedium)
            if (onConfigure != null) {
                val configure = if (currentGalDownloadPlatform == GalDownloadPlatform.WINDOWS &&
                    mode != GalEntryMode.CONFIGURE) "选择启动文件" else "选择运行方式"
                MotionButton(onClick = onConfigure, enabled = canBind) {
                    Icon(Icons.Outlined.Tune, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(configure)
                }
            } else if (installed != null && mode != null) {
                if (mode.playable) key(installed.id, installed.addedAt, mode) {
                    MotionButton(onClick = { onPlay(installed) }) {
                        Icon(mode.glyph(installed), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(mode.title(installed))
                    }
                } else Text(mode.label, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (state.fileIssue != null) {
                recovery()
                return@let
            }
            if (file.isArchive && installed == null && onConfigure == null) {
                state.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (enterPassword) MangaFormField(password, { password = it.take(200) },
                    label = { Text("解压密码") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth())
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MotionButton(onClick = {
                        onPrepare(password.takeIf(String::isNotEmpty), null)
                        password = ""
                        enterPassword = false
                    }, enabled = canBind) { Text("解压并入库") }
                    GalArchiveLocationButton(enabled = canBind) { destination ->
                        onPrepare(password.takeIf(String::isNotEmpty), destination)
                        password = ""
                        enterPassword = false
                    }
                    if (!enterPassword) MotionTextButton(onClick = { enterPassword = true }, enabled = canBind) { Text("输入解压密码") }
                }
            }
            val binary = galBinaryPlatform(file.fileName)
            if (binary != null && binary == currentGalDownloadPlatform && installed == null) {
                installer(file)
            }
            if (file.isArchive && installed == null && onConfigure == null) {
                MotionTextButton(onClick = onBind, enabled = canBind) { Text("关联已解压的游戏目录") }
            }
        }
        GalDownloadPhase.FAILED, null -> {
            if (state != null) GalTransferFailure(state)
            val waiting = state?.retryWindow.waiting()
            val action = when {
                resolving -> "获取中"
                waiting -> "等待重试"
                state?.interrupted == true -> "重新下载"
                state != null -> "重试"
                else -> "下载"
            }
            GalTransferRow(label, action, onStart, enabled = canStart && !waiting && !resolving, resource = true)
        }
    }
}

@Composable
private fun GalTransferRow(
    status: String, action: String, onAction: () -> Unit, enabled: Boolean = true, resource: Boolean = false,
    busy: Boolean = false,
) {
    val style = MaterialTheme.typography.labelLarge
    val button = rememberTabLabelPixels(listOf(action), style.fontSize, FontWeight.SemiBold, FontWeight.Medium, style).first()
    val labelStyle = if (resource) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = maxWidth
        val stack = width < with(LocalDensity.current) {
            maxOf(52.dp, button.toDp() + 20.dp) + 132.dp * fontScale.coerceAtLeast(1f) + (if (busy) 24.dp else 0.dp)
        }
        @Composable
        fun Status(frame: Modifier) {
            if (busy) Column(frame) { GalLoadingLine(status) } else Text(status, frame, style = labelStyle)
        }
        @Composable
        fun Action() {
            MotionTextButton(onClick = onAction, enabled = enabled,
                modifier = Modifier.semantics { contentDescription = "$action · $status" },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) { Text(action) }
        }
        if (stack) Column(Modifier.fillMaxWidth()) {
            Status(Modifier.fillMaxWidth())
            Action()
        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Status(Modifier.weight(1f))
            Action()
        }
    }
}

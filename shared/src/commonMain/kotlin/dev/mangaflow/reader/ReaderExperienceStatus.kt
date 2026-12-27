package dev.mangaflow.reader

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.data.ReaderNextChapterPreparation
import dev.mangaflow.data.ReaderNextChapterPreparationPhase
import dev.mangaflow.data.ReaderSourceStandby
import dev.mangaflow.data.ReaderSourceStandbyAvailability
import dev.mangaflow.data.ReaderSourceStandbyAvailabilityPhase
import dev.mangaflow.data.ReaderSourceStandbyPhase
import dev.mangaflow.data.approximateReaderPage
import dev.mangaflow.experience.ExperienceBudget
import dev.mangaflow.experience.ExperienceMemoryCacheUsage
import dev.mangaflow.experience.ExperienceOverrides
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.experience.ExperienceUsage
import dev.mangaflow.experience.PrefetchDiskState
import dev.mangaflow.experience.ReaderStatusPlacement
import dev.mangaflow.experience.SourceRecoveryMode
import dev.mangaflow.experience.UNLIMITED_PREFETCH
import dev.mangaflow.experience.prefetchPageLabel
import dev.mangaflow.enhancement.EnhancementPolicy
import dev.mangaflow.enhancement.EnhancementContent
import dev.mangaflow.enhancement.EnhancementSettingsStore
import dev.mangaflow.enhancement.EnhancementTaskPhase
import dev.mangaflow.enhancement.QualityTier
import dev.mangaflow.enhancement.ReaderEnhancementState
import dev.mangaflow.enhancement.ui.EnhancementReadouts
import dev.mangaflow.enhancement.ui.enhancementResourceReadouts
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.formatDecimal
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.BodySourceMark
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.CompactGlassPopover
import dev.mangaflow.ui.ExperienceSettingsDialog
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.experienceCacheSize
import dev.mangaflow.ui.mangaStatusColors
import dev.mangaflow.ui.motion.BackHandler
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.MotionTabContent
import dev.mangaflow.ui.motion.motionInputGate
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.StateFlow

/** Observes this reader's owners; opening reading status never starts a transfer. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReaderExperienceStatus(
    visible: Boolean,
    sessionKey: Any,
    store: ExperiencePolicyStore,
    standbys: List<ReaderSourceStandby>,
    alternativeCount: Int,
    backdrop: HazeState,
    open: Boolean,
    onClose: (restoreFocus: Boolean) -> Unit,
    onInspectingChange: (Boolean) -> Unit,
    preparationUpdates: StateFlow<ReaderPreparationState>,
    nextChapterPreparation: ReaderNextChapterPreparation? = null,
    onRetryNextManifest: ((ReaderNextChapterPreparation) -> Unit)? = null,
    standbyAvailability: ReaderSourceStandbyAvailability = ReaderSourceStandbyAvailability(),
    onOpenSources: (() -> Unit)? = null,
    onRetryStandby: ((String) -> Unit)? = null,
    onUseStandby: ((String) -> Unit)? = null,
    repairedPages: Int = 0,
    repairBusy: Boolean = false,
    repairReason: String? = null,
    chapterLoading: Boolean = false,
    chapterUnavailable: Boolean = false,
    imageVisible: Boolean = false,
    localChapter: Boolean = false,
    downloadedChapter: Boolean = false,
    onAlignPage: (() -> Unit)? = null,
    onUndoPage: (() -> Unit)? = null,
    onUndoSourceSwitch: (() -> Unit)? = null,
    enhancement: ReaderEnhancementState = ReaderEnhancementState(),
    enhancementPolicy: EnhancementPolicy = EnhancementPolicy(),
    enhancementSettings: EnhancementSettingsStore,
    enhancementContent: EnhancementContent,
    currentPage: Int?,
    onOpenEnhancement: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    // Resource/status text updates are local to this indicator, not the reader and page tree.
    val custom by store.overrides.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var changingSourceLock by remember(sessionKey) { mutableStateOf(false) }
    var sourceLockError by remember(sessionKey) { mutableStateOf<String?>(null) }
    val window = LocalMangaWindow.current
    val placement = custom.readerStatusPlacement
    val shown = visible && placement != ReaderStatusPlacement.HIDDEN
    var section by remember(sessionKey) { mutableStateOf(ReaderStatusSection.PREPARATION) }
    var parent by remember(sessionKey) { mutableStateOf(ReaderStatusSection.PREPARATION) }
    val desktop = platformKind == PlatformKind.DESKTOP
    val scrolls = remember(sessionKey) { mutableMapOf<ReaderStatusSection, ScrollState>() }
    val expandedWorks = remember(sessionKey) { mutableStateMapOf<ReaderStatusSection, ReaderWork?>() }
    var cacheView by remember(sessionKey) { mutableStateOf<ReaderWork?>(null) }
    var popoverPresent by remember { mutableStateOf(false) }
    var pendingPolicy by remember(sessionKey) { mutableStateOf(false) }
    var pendingEnhancement by remember(sessionKey) { mutableStateOf(false) }
    var pendingSources by remember(sessionKey) { mutableStateOf(false) }
    var pendingStandby by remember(sessionKey) { mutableStateOf<Pair<StandbyAction, String>?>(null) }
    var showPolicy by remember(sessionKey) { mutableStateOf(false) }
    var policyMounted by remember(sessionKey) { mutableStateOf(false) }
    val scopeHelp = remember(sessionKey) { mutableStateMapOf<ReaderStatusSection, Boolean>() }
    var expandedSource by remember(sessionKey) { mutableStateOf<String?>(null) }
    val reportInspection by rememberUpdatedState(onInspectingChange)
    val openSources by rememberUpdatedState(onOpenSources)
    val openEnhancement by rememberUpdatedState(onOpenEnhancement)
    val retryStandby by rememberUpdatedState(onRetryStandby)
    val useStandby by rememberUpdatedState(onUseStandby)
    val alignPage by rememberUpdatedState(onAlignPage)
    val undoPage by rememberUpdatedState(onUndoPage)
    val undoSourceSwitch by rememberUpdatedState(onUndoSourceSwitch)
    SideEffect { reportInspection(popoverPresent || open || policyMounted || pendingPolicy || pendingEnhancement || pendingSources || pendingStandby != null) }
    DisposableEffect(Unit) { onDispose { reportInspection(false) } }
    val close by rememberUpdatedState(onClose)
    LaunchedEffect(shown, open) {
        if (!shown) {
            if (open) close(false)
            pendingPolicy = false; pendingEnhancement = false; pendingSources = false; pendingStandby = null
            if (!visible) showPolicy = false
        }
    }
    LaunchedEffect(open, popoverPresent) {
        if (!open && !popoverPresent) {
            section = ReaderStatusSection.PREPARATION
            parent = ReaderStatusSection.PREPARATION
            expandedWorks.clear()
            scopeHelp.clear()
            cacheView = null
            expandedSource = null
        }
    }
    LaunchedEffect(pendingPolicy, popoverPresent, visible) {
        if (visible && pendingPolicy && !popoverPresent) {
            pendingPolicy = false
            policyMounted = true
            showPolicy = true
        }
    }
    LaunchedEffect(pendingSources, popoverPresent, visible) {
        if (visible && pendingSources && !popoverPresent) {
            pendingSources = false
            openSources?.invoke()
        }
    }
    LaunchedEffect(pendingEnhancement, popoverPresent, visible) {
        if (visible && pendingEnhancement && !popoverPresent) {
            pendingEnhancement = false
            openEnhancement?.invoke()
        }
    }
    LaunchedEffect(pendingStandby, popoverPresent, visible) {
        if (visible && pendingStandby != null && !popoverPresent) {
            val action = pendingStandby
            pendingStandby = null
            action?.let { (kind, id) -> when (kind) {
                StandbyAction.RETRY -> retryStandby?.invoke(id)
                StandbyAction.USE -> useStandby?.invoke(id)
                StandbyAction.ALIGN -> alignPage?.invoke()
                StandbyAction.UNDO_PAGE -> undoPage?.invoke()
                StandbyAction.UNDO_SOURCE -> undoSourceSwitch?.invoke()
            } }
        }
    }
    val viewingCache = open && shown && section == ReaderStatusSection.CACHE
    LaunchedEffect(viewingCache) {
        if (viewingCache) while (true) {
            store.refreshCacheUsage()
            delay(store.state.value.runtime.cacheSampleSeconds.coerceAtLeast(1).toLong() * 1000L)
        }
    }
    if (policyMounted) ExperienceSettingsDialog(visible = showPolicy && visible, backdrop = backdrop,
        onDismiss = { showPolicy = false }, onClosed = {
            if (!showPolicy || !visible) {
                policyMounted = false
                if (shown) close(true)
            }
        })
    if (!open && !popoverPresent) return
    val budget by store.state.collectAsStateWithLifecycle()
    val preparation by key(preparationUpdates) { preparationUpdates.collectAsStateWithLifecycle() }
    val top = placement == ReaderStatusPlacement.TOP
    val aheadPages = remember(preparation.pages) { preparation.pages.filter { it.role == ReaderPreparationRole.AHEAD } }
    val behindPages = remember(preparation.pages) { preparation.pages.filter { it.role == ReaderPreparationRole.BEHIND } }
    val visibleFailure = preparation.pages.firstOrNull { it.role == ReaderPreparationRole.VISIBLE &&
        (it.resolve.phase == ReaderPreparationPhase.FAILED || it.original.phase == ReaderPreparationPhase.FAILED) }
    val preparingBackwards = preparation.direction < 0
    val nextIndex = if (preparingBackwards) preparation.firstVisible - 1 else preparation.lastVisible + 1
    val nextPage = aheadPages.firstOrNull { it.pageIndex == nextIndex }
    val failure = (visibleFailure ?: nextPage)?.let { page ->
        listOf(page.resolve, page.original).firstOrNull { it.phase == ReaderPreparationPhase.FAILED }?.let {
            "第 ${page.pageIndex + 1} 页" + (it.reason?.let { reason -> " · $reason" } ?: "原图读取失败")
        }
    }
    val current = when {
        repairBusy -> "正在补当前页"
        chapterUnavailable -> "章节未载入"
        chapterLoading -> "正在打开章节"
        !imageVisible && visibleFailure != null -> "当前页未载入"
        !imageVisible -> "等待读取画面"
        localChapter -> "本地章节"
        downloadedChapter -> "本章已下载"
        else -> "画面已显示"
    }
    val page = when {
        preparation.lastVisible >= preparation.firstVisible && preparation.pageCount > 0 ->
            "第 ${pageRange(preparation.firstVisible, preparation.lastVisible)} 页"
        currentPage != null -> "第 ${currentPage + 1} 页"
        else -> null
    }
    val counterWidths = statusCounterWidths(preparation, enhancement, nextChapterPreparation, standbys)
    val sourceStatus = standbySummary(standbyAvailability, standbys, budget)
    fun inspect(destination: ReaderStatusSection) {
        parent = section
        section = destination
    }
    fun back() {
        section = if (section == ReaderStatusSection.MORE) ReaderStatusSection.PREPARATION else parent
        parent = ReaderStatusSection.PREPARATION
    }
    val panelOpen = shown && open
    val panelWidth = (window.width - 48.dp).coerceIn(1.dp, if (window.width >= 720.dp) 440.dp else 360.dp)
    // The anchor belongs to the viewport, so hiding the launching toolbar cannot dispose the popup.
    Box(modifier.fillMaxSize()) {
        Box(Modifier.align(if (top) Alignment.TopCenter else Alignment.BottomCenter)
            .windowInsetsPadding(readerStatusInsets().union(readerNavigationInsets()).union(WindowInsets.displayCutout)
                .union(WindowInsets.captionBar).only(if (top) WindowInsetsSides.Top else WindowInsetsSides.Bottom))
            .width(panelWidth).padding(vertical = 6.dp)) {
            CompactGlassPopover(visible = panelOpen, backdrop = backdrop, aboveAnchor = !top, alignToStart = true,
                maximumWidth = panelWidth,
                maximumHeight = if (window.height >= 460.dp) window.height * .68f else window.height,
                scrollContent = false,
                onDismiss = { close(true) }, onPresenceChange = { popoverPresent = it }) {
                BackHandler(panelOpen && section != ReaderStatusSection.PREPARATION) { back() }
                val closeButton: @Composable () -> Unit = {
                    MotionIconButton(onClick = { close(true) }, modifier = Modifier.size(48.dp),
                        enabled = panelOpen, tooltip = "关闭阅读状态") {
                        Icon(Icons.Outlined.Close, "关闭阅读状态", Modifier.size(19.dp))
                    }
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp).semantics { paneTitle = section.title }) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (section != ReaderStatusSection.PREPARATION) MotionIconButton(onClick = ::back,
                            modifier = Modifier.size(44.dp), enabled = panelOpen, tooltip = "返回上一级") {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回上一级", Modifier.size(19.dp))
                        }
                        Column(Modifier.weight(1f).padding(start = 6.dp, top = 4.dp, bottom = 4.dp)) {
                            Text(section.title, style = MaterialTheme.typography.titleSmall)
                            if (section == ReaderStatusSection.PREPARATION) Text(listOfNotNull(page, current).joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        closeButton()
                    }
                    Spacer(Modifier.height(4.dp))
                    MotionTabContent(selected = section, contentKey = { it }, order = { it.ordinal },
                        modifier = Modifier.weight(1f, fill = false), fillContent = false) { shownSection ->
                        val bodyEnabled = panelOpen && section == shownSection
                        val expandedWork = expandedWorks[shownSection]
                        fun toggle(work: ReaderWork) { if (bodyEnabled) expandedWorks[shownSection] = if (expandedWork == work) null else work }
                        val bodyPosition = if (desktop) remember(shownSection) { scrolls.getOrPut(shownSection) { ScrollState(0) } }
                            else rememberScrollState()
                        Box(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().verticalScroll(bodyPosition, enabled = bodyEnabled)
                            .padding(start = 4.dp, end = if (desktop) 10.dp else 4.dp, top = 5.dp, bottom = 5.dp)
                            .motionInputGate(bodyEnabled)) {
                            when (shownSection) {
                                ReaderStatusSection.PREPARATION -> {
                                    ReadinessRow(if (preparingBackwards) Icons.Outlined.KeyboardDoubleArrowLeft else Icons.Outlined.KeyboardDoubleArrowRight,
                                        if (preparingBackwards) "往回预读原图" else "前方原图",
                                        aheadPages,
                                        preparation.pauseReason, expandedWork == ReaderWork.AHEAD, bodyEnabled) { toggle(ReaderWork.AHEAD) }
                                    if (aheadPages.isNotEmpty()) {
                                        val sequence = if (preparingBackwards) aheadPages.asReversed() else aheadPages
                                        StatusExplanation(nextOriginalSummary(sequence, nextIndex,
                                            if (preparingBackwards) -1 else 1, preparation.pageCount))
                                    }
                                    StatusReveal(expandedWork == ReaderWork.AHEAD) {
                                        PreparationPages(aheadPages, ReaderWork.ORIGINAL)
                                    }
                                    val wait = preparation.pauseReason
                                    if (aheadPages.isEmpty() && wait == null) {
                                        val atEdge = preparation.pageCount > 0 && preparation.lastVisible >= preparation.firstVisible &&
                                            if (preparingBackwards) preparation.firstVisible == 0 else preparation.lastVisible == preparation.pageCount - 1
                                        StatusExplanation(when {
                                            preparation.pages.isEmpty() -> "预读范围尚未建立"
                                            atEdge && preparingBackwards -> "已到本章首页"
                                            atEdge -> "已到本章末页"
                                            budget.prefetchAhead == 0 -> "前方原图已关闭，可在预读设置中调整"
                                            else -> "当前窗口没有可预读页"
                                        })
                                    }
                                    if (wait != null) {
                                        val disk by store.prefetchDiskState.collectAsStateWithLifecycle()
                                        if (wait == disk.waitReason) ReaderStatusDestination(Icons.Outlined.Storage, wait, bodyEnabled) {
                                            cacheView = ReaderWork.DISK
                                            expandedWorks[ReaderStatusSection.CACHE] = ReaderWork.DISK
                                            inspect(ReaderStatusSection.CACHE)
                                        } else StatusExplanation(wait)
                                    }
                                    failure?.let { reason -> ReaderStatusDestination(Icons.Outlined.ErrorOutline, reason, bodyEnabled) {
                                        expandedWorks[ReaderStatusSection.WORK] = if (visibleFailure?.resolve?.phase == ReaderPreparationPhase.FAILED ||
                                            nextPage?.resolve?.phase == ReaderPreparationPhase.FAILED) ReaderWork.RESOLVE else ReaderWork.ORIGINAL
                                        inspect(ReaderStatusSection.WORK)
                                    } }
                                    if (behindPages.isNotEmpty()) ReadinessRow(
                                        if (preparingBackwards) Icons.Outlined.KeyboardDoubleArrowRight else Icons.Outlined.KeyboardDoubleArrowLeft,
                                        if (preparingBackwards) "后续原图" else "回看原图",
                                        behindPages,
                                        preparation.pauseReason, expandedWork == ReaderWork.BEHIND, bodyEnabled) { toggle(ReaderWork.BEHIND) }
                                    StatusReveal(expandedWork == ReaderWork.BEHIND) {
                                        PreparationPages(behindPages, ReaderWork.ORIGINAL)
                                    }
                                    nextChapterPreparation?.let { next ->
                                        NextWorkRow(next, counterWidths.workMaximum, expandedWork == ReaderWork.NEXT, bodyEnabled) { toggle(ReaderWork.NEXT) }
                                        StatusReveal(expandedWork == ReaderWork.NEXT) {
                                            NextChapterDetails(next, bodyEnabled && expandedWork == ReaderWork.NEXT, onRetryNextManifest)
                                        }
                                    }
                                    ReaderStatusDestination(Icons.Outlined.Tune, "预读设置", bodyEnabled) { pendingPolicy = true; close(false) }
                                    ReaderStatusDestination(Icons.Outlined.MoreHoriz, "更多阅读状态", bodyEnabled) { inspect(ReaderStatusSection.MORE) }
                                }
                                ReaderStatusSection.MORE -> {
                                    ReaderStatusDestination(Icons.Outlined.AccountTree, "准备任务", bodyEnabled) { inspect(ReaderStatusSection.WORK) }
                                    ReaderStatusDestination(Icons.Outlined.AutoAwesome, "画质处理", bodyEnabled) { inspect(ReaderStatusSection.QUALITY) }
                                    ReaderStatusDestination(Icons.Outlined.Layers, "来源与补页", bodyEnabled) { inspect(ReaderStatusSection.SOURCES) }
                                    ReaderStatusDestination(Icons.Outlined.Storage, "缓存与空间", bodyEnabled) {
                                        cacheView = null
                                        expandedWorks[ReaderStatusSection.CACHE] = null
                                        inspect(ReaderStatusSection.CACHE)
                                    }
                                    ReaderStatusDestination(Icons.Outlined.Info, "预读读数说明", bodyEnabled,
                                        expanded = scopeHelp[ReaderStatusSection.PREPARATION] == true) {
                                        scopeHelp[ReaderStatusSection.PREPARATION] = scopeHelp[ReaderStatusSection.PREPARATION] != true
                                    }
                                    StatusReveal(scopeHelp[ReaderStatusSection.PREPARATION] == true) {
                                        ReaderStatusLegend(ReaderStatusSection.PREPARATION, budget, custom, preparation)
                                    }
                                }
                                ReaderStatusSection.QUALITY -> {
                                    val displays by enhancementSettings.visibleMetrics.collectAsStateWithLifecycle()
                                    val metrics = displays.getValue(enhancementContent)
                                    val readings = remember(metrics, enhancement, enhancementPolicy, currentPage) {
                                        readerEnhancementReadouts(metrics, enhancement, enhancementPolicy, currentPage)
                                    } + enhancementResourceReadouts(metrics, store, bodyEnabled)
                                    if (readings.isNotEmpty()) EnhancementReadouts(readings, quiet = false,
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
                                    ReaderEnhancementWork(enhancement, enhancementPolicy,
                                        expandedWork == ReaderWork.ENHANCEMENT, bodyEnabled,
                                        onToggle = { toggle(ReaderWork.ENHANCEMENT) },
                                        onOpen = onOpenEnhancement?.let { { pendingEnhancement = true; close(false) } })
                                }
                                ReaderStatusSection.WORK -> {
                                    listOf(ReaderWork.RESOLVE, ReaderWork.ORIGINAL, ReaderWork.PREVIEW).forEach { work ->
                                        val counts = work.counts(preparation)
                                        WorkDisclosure(work.icon, work.title, counts.active.toLong(), counterWidths.workMaximum,
                                            workSummary(preparation, counts), expandedWork == work, bodyEnabled, counts.failed > 0,
                                            counts.queued.toLong(), counts.complete.toLong(), counts.deferred.toLong(), counts.failed.toLong(),
                                            known = preparation.pages.isNotEmpty(),
                                            queuedReason = workWaitReason(preparation, work, ReaderPreparationPhase.QUEUED),
                                            deferredReason = workWaitReason(preparation, work, ReaderPreparationPhase.DEFERRED)) { toggle(work) }
                                        StatusReveal(expandedWork == work) { PreparationDetails(preparation, work) }
                                    }
                                    nextChapterPreparation?.let { next ->
                                        NextWorkRow(next, counterWidths.workMaximum, expandedWork == ReaderWork.NEXT, bodyEnabled) { toggle(ReaderWork.NEXT) }
                                        StatusReveal(expandedWork == ReaderWork.NEXT) {
                                            NextChapterDetails(next, bodyEnabled && expandedWork == ReaderWork.NEXT, onRetryNextManifest)
                                        }
                                    }
                                }
                                ReaderStatusSection.SOURCES -> {
                                    sourceLockError?.let { StatusExplanation(it, error = true) }
                                    repairReason?.let { StatusExplanation(it) }
                                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        if (onAlignPage != null) MotionIconButton(onClick = {
                                            close(false); pendingStandby = StandbyAction.ALIGN to ""
                                        }, enabled = bodyEnabled, modifier = Modifier.size(44.dp), tooltip = "对齐附近来源，确认后补当前页") {
                                            Icon(Icons.Outlined.CropFree, "对齐补当前页", Modifier.size(19.dp), tint = MaterialTheme.colorScheme.primary)
                                        }
                                        if (repairBusy || repairedPages > 0) Row(Modifier.height(44.dp), verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (repairBusy) MotionBusyIndicator(Modifier.size(14.dp), strokeWidth = 1.5.dp)
                                            if (repairedPages > 0) StatusCounter(Icons.Outlined.RestorePage, repairedPages.toLong(), "已补页数",
                                                iconColor = mangaStatusColors().success)
                                        }
                                        if (onUndoPage != null) MotionIconButton(onClick = {
                                            close(false); pendingStandby = StandbyAction.UNDO_PAGE to ""
                                        }, enabled = bodyEnabled, modifier = Modifier.size(44.dp), tooltip = "撤回当前单页替换") {
                                            Icon(Icons.Outlined.RestorePage, "撤回当前单页替换", Modifier.size(18.dp))
                                        }
                                        if (onUndoSourceSwitch != null) MotionIconButton(onClick = {
                                            close(false); pendingStandby = StandbyAction.UNDO_SOURCE to ""
                                        }, enabled = bodyEnabled, modifier = Modifier.size(44.dp), tooltip = "撤销整章切源，回到原来源原页") {
                                            Icon(Icons.Outlined.Undo, "撤销整章切源，回到原来源原页", Modifier.size(18.dp))
                                        }
                                        MotionIconButton(onClick = {
                                            if (!changingSourceLock) {
                                                changingSourceLock = true; sourceLockError = null
                                                val locked = !store.overrides.value.recovery.sourceLocked
                                                scope.launch {
                                                    try { if (!store.setSourceLocked(locked)) sourceLockError = "来源锁定未保存，请重试" }
                                                    catch (cancel: CancellationException) { throw cancel }
                                                    catch (_: Exception) { sourceLockError = "来源锁定未保存，请重试" }
                                                    finally { changingSourceLock = false }
                                                }
                                            }
                                        }, enabled = bodyEnabled && !changingSourceLock, modifier = Modifier.size(44.dp),
                                            tooltip = if (custom.recovery.sourceLocked) "恢复自动补页与自动切源（全局）" else "暂停所有漫画的自动补页和整章切源；手动选择仍可用") {
                                            if (changingSourceLock) MotionBusyIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
                                            else Icon(if (custom.recovery.sourceLocked) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                                                if (custom.recovery.sourceLocked) "自动补页与切源已暂停" else "允许自动补页与切源", Modifier.size(18.dp),
                                                tint = if (custom.recovery.sourceLocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        if (alternativeCount > 0 && onOpenSources != null) MotionIconButton(
                                            onClick = { close(false); pendingSources = true }, enabled = bodyEnabled,
                                            modifier = Modifier.size(44.dp), tooltip = "选择整章来源") {
                                            Icon(Icons.Outlined.Layers, "选择整章来源", Modifier.size(19.dp))
                                        }
                                    }
                                    if (standbys.isEmpty() || !sourceStatus.hasTargets)
                                        StatusExplanation(sourceStatus.detail, error = sourceStatus.mark == ReaderStatusMark.ERROR)
                                    standbys.forEach { row -> key(row.variantId) {
                                        StandbyDetails(row, counterWidths.sourceReserve, expandedSource == row.variantId, bodyEnabled,
                                            onToggle = { if (bodyEnabled) expandedSource = if (expandedSource == row.variantId) null else row.variantId },
                                            onRetry = if (onRetryStandby != null && !row.manifestQueued && !row.manifestActive &&
                                                (row.phase in setOf(ReaderSourceStandbyPhase.FAILED, ReaderSourceStandbyPhase.DEFERRED) ||
                                                    row.failedPages > 0 || row.deferredPages > 0)) ({
                                                close(false); pendingStandby = StandbyAction.RETRY to row.variantId
                                            }) else null,
                                            onUse = if (onUseStandby != null && row.targetOriginalPresent &&
                                                preparation.pageCount > 0 && preparation.lastVisible >= preparation.firstVisible &&
                                                row.totalPages?.let { total -> total > 0 && row.targetPageIndex ==
                                                    approximateReaderPage(preparation.firstVisible, preparation.pageCount, total) } == true) ({
                                                close(false); pendingStandby = StandbyAction.USE to row.variantId
                                            }) else null)
                                    } }
                                }
                                ReaderStatusSection.CACHE -> CacheOverview(store, expandedWork, bodyEnabled,
                                    custom.contentCache.memoryIdleMinutes, custom.contentCache.imageRetentionHours,
                                    custom.memoryMiB, custom.diskMiB, owner = cacheView, onToggle = ::toggle)
                            }
                            if (shownSection == ReaderStatusSection.CACHE || shownSection == ReaderStatusSection.WORK ||
                                shownSection == ReaderStatusSection.SOURCES) {
                                ReaderStatusDestination(Icons.Outlined.Info, "读数说明", bodyEnabled,
                                    expanded = scopeHelp[shownSection] == true) { scopeHelp[shownSection] = scopeHelp[shownSection] != true }
                                StatusReveal(scopeHelp[shownSection] == true) { ReaderStatusLegend(shownSection, budget, custom, preparation) }
                            }
                        }
                        if (desktop && bodyEnabled) Box(Modifier.matchParentSize()) {
                            DesktopVerticalScrollbar(bodyPosition, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                        }
                        }
                    }
                }
            }
        }
    }
}

private data class StatusCounterWidths(val workMaximum: Long, val sourceReserve: String)

private fun statusCounterWidths(
    preparation: ReaderPreparationState,
    enhancement: ReaderEnhancementState,
    next: ReaderNextChapterPreparation?,
    standbys: List<ReaderSourceStandby>,
): StatusCounterWidths {
    var manifestPages = 0
    var readyOrFailedPages = 0
    for (row in standbys) {
        manifestPages = maxOf(manifestPages, maxOf(row.requestedPages, row.activePages, row.queuedPages))
        readyOrFailedPages = maxOf(readyOrFailedPages, maxOf(row.preparedPages, row.previewResidentPages, row.failedPages))
    }
    // A source manifest can add one task beyond the page count, including at Int.MAX_VALUE.
    val sourceReserve = "8".repeat(maxOf(manifestPages.toLong() + 1L, readyOrFailedPages.toLong()).toString().length)
    val current = maxOf(preparation.pages.size, maxOf(enhancement.running, enhancement.queued, enhancement.assets.size))
    if (next == null) return StatusCounterWidths(current.toLong(), sourceReserve)
    val nextPages = maxOf(maxOf(next.requestedPages, next.activePages, next.originalReadyPages),
        maxOf(next.queuedPages, next.failedPages, next.deferredPages))
    return StatusCounterWidths(maxOf(current.toLong(), nextPages.toLong() + 1L), sourceReserve)
}

private enum class ReaderStatusSection(val title: String) {
    PREPARATION("原图预读"), MORE("更多阅读状态"), WORK("准备任务"), QUALITY("画质处理"),
    SOURCES("来源与补页"), CACHE("缓存与空间")
}

/** Page counts in the popup and the toolbar refer to verified encoded originals only. */
private fun nextOriginalSummary(ordered: List<ReaderPreparationPage>, first: Int, step: Int, pageCount: Int): String {
    var expected = first
    var gap = -1
    for ((index, page) in ordered.withIndex()) {
        if (expected !in 0 until pageCount || page.pageIndex != expected) {
            return if (index > 0) "连续 $index 页原图已备好，之后的页码尚未核实" else "相邻页的原图尚未核实"
        }
        if (page.originalPresent != true) {
            gap = index
            break
        }
        expected += step
    }
    if (gap < 0) return "接下来的 ${ordered.size} 页原图已备好"
    val page = ordered[gap]
    val step = listOf(page.resolve, page.original).firstOrNull {
        it.phase != ReaderPreparationPhase.COMPLETE && it.phase != ReaderPreparationPhase.SKIPPED
    }
    val state = when (step?.phase) {
        ReaderPreparationPhase.ACTIVE -> if (step === page.resolve) "正在解析" else "正在加载"
        ReaderPreparationPhase.QUEUED -> "正在排队"
        ReaderPreparationPhase.DEFERRED -> "暂缓"
        ReaderPreparationPhase.FAILED -> "未载入"
        else -> if (page.originalPresent == null) "待核实" else "未缓存"
    }
    val lead = if (gap == 0) "" else "连续 $gap 页已备好 · "
    return "${lead}第 ${page.pageIndex + 1} 页$state" +
        step?.takeUnless { it.phase == ReaderPreparationPhase.FAILED }?.reason?.takeIf { it.isNotBlank() }
            ?.let { " · $it" }.orEmpty()
}

private data class ButtonReadiness(val value: String, val mark: ReaderStatusMark, val reason: String?,
    val hasPages: Boolean, val backwards: Boolean, val fraction: Float, val window: Long)

private fun ReaderPreparationState.buttonReadiness(): ButtonReadiness {
    val ahead = pages.filter { it.role == ReaderPreparationRole.AHEAD }
    return ButtonReadiness(originalReadinessValue(ahead), originalReadinessMark(ahead, pauseReason),
        pauseReason.takeUnless { ahead.isNotEmpty() && ahead.all { it.originalPresent == true } },
        ahead.isNotEmpty(), direction < 0,
        ahead.count { it.originalPresent == true }.toFloat() / ahead.size.coerceAtLeast(1), windowRevision)
}

internal enum class ReaderPrefetchTreatment { STANDARD, COPY_TOUCH, WINDOWS_DOCK }

@Composable
internal fun ReaderPrefetchButton(preparation: StateFlow<ReaderPreparationState>, enabled: Boolean, modifier: Modifier,
    treatment: ReaderPrefetchTreatment = ReaderPrefetchTreatment.STANDARD, onClick: () -> Unit) {
    val reading by key(preparation) {
        val changes = remember { preparation.map { it.buttonReadiness() }.distinctUntilChanged() }
        changes.collectAsStateWithLifecycle(initialValue = remember { preparation.value.buttonReadiness() })
    }
    val bounds = modifier.heightIn(min = 48.dp)
        .semantics(mergeDescendants = true) {
            contentDescription = "原图预读"
            val label = if (reading.backwards) "往回预读原图" else "前方原图"
            stateDescription = "$label ${reading.value}，${reading.reason ?: reading.mark.description}"
        }
    val content: @Composable () -> Unit = {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (reading.hasPages || reading.reason != null) key(preparation, reading.window) {
                    OriginalReadinessRing(reading)
                }
                Text(if (reading.backwards) "回看" else "预读", style = MaterialTheme.typography.labelMedium)
            }
            if (reading.hasPages || reading.reason != null) Row(
                horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(reading.value, style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            }
        }
    }
    if (treatment == ReaderPrefetchTreatment.COPY_TOUCH) {
        val interaction = remember { MutableInteractionSource() }
        val colors = MaterialTheme.colorScheme
        Box(bounds.androidCopyDockPress(interaction, enabled, fill = colors.onSurface.copy(alpha = .04f))
            .clickable(enabled = enabled, interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 2.dp), contentAlignment = Alignment.Center) {
            CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides
                (if (enabled) colors.primary else colors.onSurfaceVariant)) { content() }
        }
    } else MotionTextButton(onClick = onClick, enabled = enabled, modifier = if (treatment == ReaderPrefetchTreatment.WINDOWS_DOCK)
        bounds.background(MaterialTheme.colorScheme.onSurface.copy(alpha = .04f), RoundedCornerShape(8.dp)) else bounds,
        contentPadding = PaddingValues(horizontal = 2.dp)) { content() }
}

@Composable
private fun OriginalReadinessRing(reading: ButtonReadiness) {
    if (reading.mark == ReaderStatusMark.PAUSED || reading.mark == ReaderStatusMark.ERROR) {
        val mark = if (reading.mark == ReaderStatusMark.ERROR) Icons.Outlined.ErrorOutline else Icons.Outlined.Pause
        Icon(mark, null, Modifier.size(16.dp), tint = statusTone(reading.mark))
        return
    }
    val motion = LocalMotionEnabled.current
    val complete = reading.mark == ReaderStatusMark.READY
    val fraction = animateFloatAsState(reading.fraction,
        if (motion) tween(MangaMotion.Content, easing = MangaMotion.EnterEasing) else snap(),
        label = "original-ready")
    val seal = animateFloatAsState(if (complete) 1f else 0f,
        if (motion && complete) tween(MangaMotion.Enter, delayMillis = MangaMotion.Quick) else snap(),
        label = "original-window-complete")
    val ink = statusTone(reading.mark)
    Canvas(Modifier.size(16.dp).padding(1.dp)) {
        val pen = 1.5.dp.toPx()
        val stroke = Stroke(width = pen, cap = StrokeCap.Round)
        val amount = if (motion) fraction.value.coerceIn(0f, reading.fraction) else reading.fraction
        val direction = if (reading.backwards) -1f else 1f
        drawCircle(ink.copy(alpha = .24f), style = stroke)
        if (amount > 0f) drawArc(ink, -90f, direction * 360f * amount, useCenter = false, style = stroke)
        if (complete) {
            val p = if (motion) seal.value else 1f
            val start = Offset(size.width * .24f, size.height * .51f)
            val joint = Offset(size.width * .43f, size.height * .70f)
            val end = Offset(size.width * .77f, size.height * .32f)
            if (p > 0f) drawLine(ink, start, start + (joint - start) * (p / .38f).coerceAtMost(1f), pen, StrokeCap.Round)
            if (p > .38f) drawLine(ink, joint, joint + (end - joint) * ((p - .38f) / .62f), pen, StrokeCap.Round)
        } else if (reading.mark == ReaderStatusMark.ACTIVE) {
            val angle = direction * amount * 2f * kotlin.math.PI.toFloat()
            val tip = center + Offset(kotlin.math.sin(angle), -kotlin.math.cos(angle)) * (size.minDimension / 2f)
            drawCircle(ink, radius = 2.dp.toPx(), center = tip)
        }
    }
}

@Composable
private fun ReaderStatusDestination(icon: ImageVector, title: String, enabled: Boolean, expanded: Boolean? = null,
    onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    MotionTextButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 5.dp)) {
        Icon(icon, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
        Text(title, Modifier.weight(1f).padding(horizontal = 9.dp), style = MaterialTheme.typography.labelLarge,
            color = colors.onSurface)
        Icon(when (expanded) { true -> Icons.Outlined.ExpandLess; false -> Icons.Outlined.ExpandMore
            null -> Icons.Outlined.ChevronRight }, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
    }
}

private enum class StandbyAction { RETRY, USE, ALIGN, UNDO_PAGE, UNDO_SOURCE }
private enum class ReaderWork(val title: String, val icon: ImageVector) {
    RESOLVE("解析", Icons.Outlined.Link), ORIGINAL("原图", Icons.Outlined.Download),
    PREVIEW("解码", Icons.Outlined.PhotoSizeSelectLarge), ENHANCEMENT("画质处理", Icons.Outlined.AutoAwesome),
    AHEAD("前方", Icons.Outlined.KeyboardDoubleArrowRight), BEHIND("回看", Icons.Outlined.KeyboardDoubleArrowLeft),
    NEXT("下一话", Icons.AutoMirrored.Outlined.MenuBook), MEMORY("解码内存", Icons.Outlined.Memory), DISK("图片磁盘", Icons.Outlined.Storage);
    fun counts(state: ReaderPreparationState) = when (this) {
        RESOLVE -> state.resolving; ORIGINAL -> state.originals; else -> state.decoding
    }
    fun step(page: ReaderPreparationPage) = when (this) {
        RESOLVE -> page.resolve; ORIGINAL -> page.original; else -> page.decode
    }
}
private enum class ReaderStatusMark { ACTIVE, READY, QUEUED, PAUSED, UNKNOWN, ERROR, DISABLED, IDLE }

/** The existing retained transition owns both reveal lifetime and outgoing input. */
@Composable
private fun StatusReveal(expanded: Boolean, content: @Composable ColumnScope.() -> Unit) {
    MotionTabContent(selected = expanded, contentKey = { it }, order = { if (it) 1 else 0 }, fillContent = false) { shown ->
        if (shown) Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp), content = content)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReaderStatusLegend(section: ReaderStatusSection, budget: ExperienceBudget,
    custom: ExperienceOverrides, preparation: ReaderPreparationState) {
    val status = mangaStatusColors()
    FlowRow(Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(Triple(Icons.Outlined.CheckCircle, "已确认", status.success),
            Triple(Icons.Outlined.PlayArrow, "进行", status.activity),
            Triple(Icons.Outlined.Schedule, "排队", status.waiting),
            Triple(Icons.Outlined.Pause, "暂缓", status.waiting),
            Triple(Icons.Outlined.ErrorOutline, "失败", status.error),
            Triple(Icons.Outlined.HelpOutline, "未知", status.neutral)).forEach { (icon, label, color) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(icon, null, Modifier.size(14.dp), tint = color)
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (section != ReaderStatusSection.CACHE && preparation.pageCount > 0 &&
            preparation.lastVisible >= preparation.firstVisible) {
        StatusExplanation("可见 ${pageRange(preparation.firstVisible, preparation.lastVisible)} / ${preparation.pageCount} 页")
    }
    when (section) {
        ReaderStatusSection.MORE, ReaderStatusSection.QUALITY -> return
        ReaderStatusSection.PREPARATION -> {
            StatusExplanation("手动模式按章节页序分别预读和回看；智能模式跟随连续翻页。? 表示有原图待核实，内存预览和任务完成单独统计。")
            FlowRow(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusToken(Icons.Outlined.KeyboardDoubleArrowRight, "前方原图", prefetchPageLabel(budget.prefetchAhead))
                StatusToken(Icons.Outlined.KeyboardDoubleArrowLeft, "回看原图", prefetchPageLabel(budget.prefetchBehind))
                StatusToken(Icons.Outlined.SkipNext, "下一章原图", when {
                    !custom.crossChapter || custom.runtime.nextChapterPages == 0 -> "关闭"
                    !budget.crossChapter -> "暂缓"
                    else -> prefetchPageLabel(custom.runtime.nextChapterPages)
                })
                StatusToken(Icons.Outlined.PhotoSizeSelectLarge, "双向预解码合计",
                    if (custom.decodedPrefetchPages == UNLIMITED_PREFETCH) "不设上限 · 当前 ${budget.decodedPrefetchPages} 页"
                    else prefetchPageLabel(budget.decodedPrefetchPages))
            }
            if (custom.prefetchMiB == UNLIMITED_PREFETCH)
                StatusExplanation("原图额度不设上限，当前可用 ${experienceCacheSize(budget.prefetchBytes)}。计费网络和设备保护仍生效。")
            StatusExplanation(budget.reason)
            val observation = preparation.observations
            StatusExplanation("预读与回看观测：未核实 ${observation.unobserved} · 过期 ${observation.expired} · 核验不确定 ${observation.uncertain} · 未检出有效原图 ${observation.absent}")
            (observation.scanning ?: observation.recentScans.lastOrNull())?.let { scan ->
                StatusExplanation("本次阅读采样 #${scan.round} · 窗口 ${scan.startWindow}→${scan.endWindow} · 已检查 ${scan.inspected}/${scan.candidates} · ${scan.elapsedMillis} ms · " +
                    if (observation.scanning != null) "进行中" else if (scan.interrupted) "已中断" else "已结束")
            }
        }
        ReaderStatusSection.WORK -> {
            StatusExplanation("进行中只计已获名额的任务，不是线程数；0 表示此刻没有活动任务。完成按页计，不代表预览仍在内存。")
            StatusExplanation("原图依次显示排队、阶段完成、暂缓和失败。「本轮预读额度」显示这个阅读窗口已计入的原图字节和额度上限。")
            FlowRow(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusToken(Icons.Outlined.Link, "解析并发配置", "解析 ${budget.resolveRequests}")
                StatusToken(Icons.Outlined.Download, "预读并发配置", "预读 ${budget.prefetchRequests}")
                StatusToken(Icons.AutoMirrored.Outlined.MenuBook, "当前页并发配置", "当前页 ${budget.readerRequests}")
                StatusToken(Icons.Outlined.PhotoSizeSelectLarge, "解码并发配置", "解码 ${budget.decodeRequests}")
            }
            StatusExplanation("解码含本地核验；临近预解码前后共用页数额度，只从本地原图生成内存预览。下一话的完成数是已备原图。")
        }
        ReaderStatusSection.SOURCES -> {
            StatusIconValue(Icons.Outlined.CropFree, "单页", "对齐画面后补当前页")
            StatusIconValue(Icons.Outlined.Layers, "整章", "打开来源选择")
            StatusIconValue(Icons.Outlined.Lock, "自动恢复", "全局补页 / 切源开关")
            StatusExplanation("≈ 是附近页估算，补页前确认画面。绿点只对应已核实目标；失败与可用数量分别保留。")
            StatusToken(Icons.Outlined.Tune, "备用配置", "${budget.standbySources} 源 · ${budget.standbyPages} 页 / 源")
        }
        ReaderStatusSection.CACHE -> {
            StatusIconValue(Icons.Outlined.GridView, "范围", "移出范围的缓存引用单独计数")
            StatusIconValue(Icons.Outlined.Timer, "过期", "从写入 / 命中起算")
            StatusIconValue(Icons.Outlined.SwapHoriz, "淘汰", "容量不足时先移旧图")
            StatusExplanation("∞ 关闭时间过期。累计回收只计已移出的缓存引用，不代表进程内存已释放；当前画面与磁盘原图另计。")
            StatusExplanation("原图写入空间显示磁盘缓存用量。当前窗口的预读额度可在「准备任务」的「原图」中查看。")
            StatusExplanation("图片磁盘为共享缓存；独立源文件与离线用量见存储管理。")
        }
    }
}

private fun originalReadinessValue(pages: List<ReaderPreparationPage>): String = when {
    pages.isEmpty() -> "—"
    pages.all { it.originalPresent == null } -> "—/${pages.size}"
    // A partial observation is a lower bound, not a measured drop in cached pages.
    pages.any { it.originalPresent == null } -> "${pages.count { it.originalPresent == true }}/${pages.size}?"
    else -> "${pages.count { it.originalPresent == true }}/${pages.size}"
}

private fun originalReadinessMark(pages: List<ReaderPreparationPage>, pauseReason: String?): ReaderStatusMark {
    fun has(phase: ReaderPreparationPhase) = pages.any { it.originalPresent != true &&
        (it.resolve.phase == phase || it.original.phase == phase) }
    return when {
        pages.isEmpty() -> ReaderStatusMark.UNKNOWN
        pages.all { it.originalPresent == true } -> ReaderStatusMark.READY
        has(ReaderPreparationPhase.FAILED) -> ReaderStatusMark.ERROR
        has(ReaderPreparationPhase.ACTIVE) -> ReaderStatusMark.ACTIVE
        pauseReason != null || has(ReaderPreparationPhase.DEFERRED) -> ReaderStatusMark.PAUSED
        has(ReaderPreparationPhase.QUEUED) -> ReaderStatusMark.QUEUED
        pages.any { it.originalPresent == null } -> ReaderStatusMark.UNKNOWN
        else -> ReaderStatusMark.IDLE
    }
}

@Composable
private fun ReadinessRow(icon: ImageVector, label: String, pages: List<ReaderPreparationPage>,
    pauseReason: String?, expanded: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    val ready = pages.count { it.originalPresent == true }
    val mark = originalReadinessMark(pages, pauseReason)
    val colors = MaterialTheme.colorScheme
    MotionTextButton(onClick = onToggle, enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
            .background(if (expanded) colors.primary.copy(alpha = .065f) else Color.Transparent, RoundedCornerShape(12.dp))
            .semantics(mergeDescendants = true) {
            contentDescription = "$label，已核实 $ready / ${pages.size} 页原图；${pages.count { it.originalPresent == null }} 页待核实；${mark.description}；点击查看窗口"
            stateDescription = if (expanded) "已展开" else "已收起"
        }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)) {
        Icon(icon, null, Modifier.size(19.dp), tint = if (expanded) colors.primary else colors.onSurfaceVariant)
        Text(label, Modifier.weight(1f).padding(horizontal = 7.dp), style = MaterialTheme.typography.labelLarge)
        StatusNumber(originalReadinessValue(pages), color = if (expanded) colors.primary else colors.onSurface)
        StatusMark(mark, Modifier.padding(start = 6.dp).size(12.dp))
        Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null,
            Modifier.padding(start = 5.dp).size(16.dp), tint = colors.onSurfaceVariant)
    }
}

@Composable
private fun NextWorkRow(next: ReaderNextChapterPreparation, maximum: Long, expanded: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    WorkDisclosure(Icons.AutoMirrored.Outlined.MenuBook, "下一话",
        next.activePages.toLong() + if (next.manifestActive) 1L else 0L,
        maximum, nextWorkSummary(next), expanded, enabled,
        next.failedPages > 0 || next.phase == ReaderNextChapterPreparationPhase.FAILED,
        next.queuedPages.toLong() + if (next.manifestQueued) 1L else 0L,
        next.originalReadyPages.toLong().takeIf { next.requestedPages > 0 }, next.deferredPages.toLong(), next.failedPages.toLong(),
        completedLabel = "原图已备", phaseDeferred = next.phase == ReaderNextChapterPreparationPhase.DEFERRED,
        queuedReason = next.reason.takeIf { next.phase == ReaderNextChapterPreparationPhase.QUEUED },
        deferredReason = next.reason.takeIf { next.phase == ReaderNextChapterPreparationPhase.DEFERRED },
        onToggle = onToggle)
}

@Composable
private fun ReaderEnhancementWork(
    state: ReaderEnhancementState,
    policy: EnhancementPolicy,
    expanded: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
    onOpen: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val current = state.assets[state.currentPage]
    val task = state.currentTask.takeIf { policy.tier != QualityTier.ORIGINAL }
    val failure = state.currentFailure.takeIf { policy.tier != QualityTier.ORIGINAL }
        ?: task?.takeIf { it.phase == EnhancementTaskPhase.FAILED }?.reason
    val failed = failure != null || task?.phase == EnhancementTaskPhase.FAILED
    val progress = task?.let { if (it.phase == EnhancementTaskPhase.FAILED) "本页增强失败"
        else readerEnhancementTaskProgress(it) }
    val compactOriginal = platformKind == PlatformKind.ANDROID && !expanded && policy.tier == QualityTier.ORIGINAL
    val readiness = when {
        policy.tier == QualityTier.ORIGINAL -> "原图"
        failed -> "增强失败 · 沿用原图"
        state.currentEnhanced -> if (state.nextReady) "本页和下一屏增强已备" else "本页增强已备"
        else -> progress ?: "等待增强"
    }
    MotionTextButton(onClick = onToggle, enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)) {
        Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(horizontal = 7.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("画质处理", style = MaterialTheme.typography.labelLarge, color = colors.onSurface)
            if (!compactOriginal) Text(readiness, style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant)
        }
        if (compactOriginal) Text("原图", style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant)
        if (state.running > 0) StatusCounter(Icons.Outlined.PlayArrow, state.running.toLong(), "正在增强",
            iconColor = mangaStatusColors().activity)
        Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null,
            Modifier.padding(start = 6.dp).size(16.dp), tint = colors.onSurfaceVariant)
    }
    StatusReveal(expanded) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            failure?.let { StatusExplanation(it, error = true) }
            StatusExplanation("${if (policy.modelId != null) "自选模型" else "预设 ${policy.tier.label}"} · ${policy.scale}×")
            task?.takeIf { it.phase != EnhancementTaskPhase.FAILED }?.let {
                StatusExplanation(listOfNotNull(progress, it.reason ?: it.progress?.detail).joinToString(" · "))
            }
            StatusMetricSlots(maxOf(state.running, state.queued, state.assets.size, 1).toString(), count = 3) { index ->
                when (index) {
                    0 -> StatusCounter(Icons.Outlined.PlayArrow, state.running.toLong(), "正在增强的页数")
                    1 -> StatusCounter(Icons.Outlined.Schedule, state.queued.toLong(), "等待、排队或暂缓的增强页数")
                    else -> StatusCounter(Icons.Outlined.Check, state.assets.size.toLong(), "当前窗口增强文件已备页数")
                }
            }
            Text("处理中 / 等待或排队 / 窗口已备", style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant)
            if (current != null) StatusExplanation("本页增强文件 ${current.width} × ${current.height}")
            val p50 = state.elapsedP50Millis?.let { formatDecimal(it, 0) + " ms" } ?: "—"
            val p95 = state.elapsedP95Millis?.let { formatDecimal(it, 0) + " ms" } ?: "—"
            StatusExplanation(if (state.elapsedP50Millis == null) "尚无已完成整页，完成后显示处理耗时"
                else "整页处理 P50 / P95  $p50 / $p95")
            state.detail?.takeIf { it != failure }?.let { StatusExplanation("窗口处理反馈：$it") }
            StatusExplanation("已备表示增强文件可用；原图预读与增强准备分别统计。")
            onOpen?.let { open ->
                MotionTextButton(onClick = open, enabled = enabled,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                    contentPadding = PaddingValues(horizontal = 0.dp)) {
                    Text(if (failed) "查看模型与重试选项" else "画质设置", Modifier.weight(1f),
                        style = MaterialTheme.typography.labelMedium)
                    Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun StatusCounter(icon: ImageVector, value: Long?, label: String, modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant, reserve: String? = null, iconColor: Color = color) {
    Row(modifier.semantics(mergeDescendants = true) { contentDescription = label + " " + (value?.toString() ?: "未知") },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(icon, null, Modifier.size(13.dp), tint = iconColor)
        StatusNumber(value?.toString() ?: "—", if (reserve != null) Modifier.width(statusNumberWidth(reserve, 0.dp)) else Modifier,
            color = color)
    }
}

/** Metrics share axes across rows; wide values and larger type reduce the column count. */
@Composable
private fun StatusMetricSlots(reserve: String, modifier: Modifier = Modifier, count: Int = 4, item: @Composable (Int) -> Unit) {
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val minimumWidth = maxOf(56.dp * scale, statusNumberWidth(reserve, 24.dp))
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = when {
            count == 3 && maxWidth >= minimumWidth * 3 -> 3
            maxWidth >= minimumWidth * 4 -> 4
            maxWidth >= minimumWidth * 2 -> 2
            else -> 1
        }.coerceAtMost(count)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (first in 0 until count step columns) {
                Row(Modifier.fillMaxWidth()) {
                    repeat(columns) { offset -> Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (first + offset < count) item(first + offset)
                    } }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkDisclosure(icon: ImageVector, title: String, active: Long, maximum: Long, summary: String,
    expanded: Boolean, enabled: Boolean, hasFailure: Boolean, queued: Long, completed: Long?, deferred: Long,
    failed: Long, known: Boolean = true, completedLabel: String = "阶段完成",
    phaseDeferred: Boolean = false, queuedReason: String? = null, deferredReason: String? = null, onToggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val status = mangaStatusColors()
    val reserve = "8".repeat(maximum.coerceAtLeast(1L).toString().length)
    val android = platformKind == PlatformKind.ANDROID
    val compact = android && !expanded
    val queuedLabel = if (known && queued > 0L) "排队 $queued" else null
    val deferredLabel = when {
        known && deferred > 0L -> "暂缓 $deferred"
        known && phaseDeferred -> "暂缓"
        else -> null
    }
    val waiting = listOfNotNull(
        queuedLabel?.let { Icons.Outlined.Schedule to listOfNotNull(it, queuedReason).joinToString(" · ") },
        deferredLabel?.let { Icons.Outlined.Pause to listOfNotNull(it, deferredReason).joinToString(" · ") },
    )
    val presentSummary = summary.takeIf { waiting.isEmpty() || active > 0L || hasFailure }
    val rowStatus = (listOfNotNull(presentSummary) + waiting.map { it.second }).joinToString("，")
    MotionTextButton(onClick = onToggle, enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = if (android) 48.dp else 44.dp)
            .background(if (expanded) colors.primary.copy(alpha = .065f) else Color.Transparent, RoundedCornerShape(12.dp))
            .semantics(mergeDescendants = true) {
            contentDescription = title
            stateDescription = "$rowStatus，${if (expanded) "收起" else "展开"}详情"
        }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(18.dp), tint = if (expanded) colors.primary else colors.onSurfaceVariant)
                Text(title, Modifier.weight(1f).padding(horizontal = 7.dp), style = MaterialTheme.typography.labelLarge,
                    color = if (!android) Color.Unspecified else if (expanded) colors.primary else colors.onSurface)
                if (compact) {
                    when {
                        known && failed > 0L -> StatusCounter(Icons.Outlined.ErrorOutline, failed, "失败页", color = status.error)
                        hasFailure -> StatusToken(Icons.Outlined.ErrorOutline, "准备阶段", "失败", status.error)
                        !known -> StatusToken(Icons.Outlined.HelpOutline, "准备阶段", "待核实", status.neutral)
                        active > 0L -> StatusCounter(Icons.Outlined.PlayArrow, active, "进行中任务", color = status.activity)
                        waiting.isNotEmpty() -> Unit
                        completed != null && completed > 0L ->
                            StatusCounter(Icons.Outlined.Check, completed, "$completedLabel，页", iconColor = status.success)
                        completed == null -> StatusToken(Icons.Outlined.HelpOutline, "完成页数", "待核实", status.neutral)
                        else -> Text("空闲", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    }
                } else {
                    StatusCounter(Icons.Outlined.PlayArrow, active.takeIf { known }, "进行中的任务，不是线程数",
                        reserve = reserve, iconColor = if (known && active > 0L) status.activity else status.neutral)
                    Box(Modifier.width(19.dp), contentAlignment = Alignment.CenterEnd) {
                        if (hasFailure && failed == 0L) Icon(Icons.Outlined.ErrorOutline, "准备失败", Modifier.size(13.dp), tint = colors.error)
                    }
                }
                Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null,
                    Modifier.padding(start = 6.dp).size(16.dp), tint = colors.onSurfaceVariant)
            }
            if (!compact) StatusMetricSlots(reserve, Modifier.padding(start = 25.dp)) { index ->
                when (index) {
                    0 -> StatusCounter(Icons.Outlined.Schedule, queued.takeIf { known }, "排队任务", reserve = reserve,
                        iconColor = if (known && queued > 0L) status.waiting else status.neutral)
                    1 -> StatusCounter(Icons.Outlined.Check, completed.takeIf { known }, "$completedLabel，页", reserve = reserve)
                    2 -> StatusCounter(Icons.Outlined.Pause, deferred.takeIf { known }, "暂缓页数", reserve = reserve,
                        iconColor = if (known && deferred > 0L) status.waiting else status.neutral)
                    else -> StatusCounter(Icons.Outlined.ErrorOutline, failed.takeIf { known }, "失败页数", reserve = reserve,
                        iconColor = if (known && failed > 0L) status.error else status.neutral)
                }
            }
            waiting.forEach { (phaseIcon, detail) ->
                Row(Modifier.padding(start = 25.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(phaseIcon, null, Modifier.size(13.dp), tint = status.waiting)
                    Text(detail, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

private fun workSummary(state: ReaderPreparationState, counts: ReaderPreparationCounts): String = when {
    state.pages.isEmpty() -> state.pauseReason ?: "等待当前阅读窗口"
    counts.failed > 0 -> "${counts.failed} 页失败"
    counts.active > 0 -> "准备中"
    counts.complete > 0 -> "${counts.complete} 页阶段已完成"
    else -> "当前未安排此项工作"
}

private fun workWaitReason(state: ReaderPreparationState, work: ReaderWork, phase: ReaderPreparationPhase): String? {
    val steps = state.pages.map(work::step).filter { it.phase == phase }
    val reason = steps.mapNotNull { it.reason?.takeIf(String::isNotBlank) }
        .groupingBy { it }.eachCount().maxByOrNull { it.value } ?: return null
    return if (reason.value == steps.size) reason.key else "${reason.key}（${reason.value} 页）"
}

private fun nextWorkSummary(next: ReaderNextChapterPreparation): String = when {
    next.phase == ReaderNextChapterPreparationPhase.DEFERRED -> next.reason ?: "下一话准备暂缓"
    next.originalReadyPages > 0 -> "原图已备 ${next.originalReadyPages}/${next.requestedPages}" +
        if (next.failedPages > 0) " · ${next.failedPages} 页失败" else ""
    next.manifestQueued -> next.reason ?: "目录请求排队"
    next.manifestActive -> "读取目录中"
    next.queuedPages > 0 -> "排队 ${next.queuedPages} 页"
    else -> next.reason ?: nextChapterPhaseLabel(next.phase)
}

private data class StandbySummary(val value: String, val detail: String, val mark: ReaderStatusMark,
    val hasTargets: Boolean = false, val progress: Float? = null)

private fun standbySummary(availability: ReaderSourceStandbyAvailability, rows: List<ReaderSourceStandby>,
    budget: ExperienceBudget): StandbySummary {
    if (budget.sourceRecovery == SourceRecoveryMode.OFF) return StandbySummary("关闭",
        "备用准备已关闭，可在体验策略中开启", ReaderStatusMark.DISABLED)
    when (availability.phase) {
        ReaderSourceStandbyAvailabilityPhase.IDLE -> return StandbySummary("—",
            availability.reason ?: "尚未建立本章备用准备状态", ReaderStatusMark.UNKNOWN)
        ReaderSourceStandbyAvailabilityPhase.NO_ALTERNATIVES -> return StandbySummary("未关联",
            availability.reason ?: "当前没有已关联的其他来源", ReaderStatusMark.IDLE)
        ReaderSourceStandbyAvailabilityPhase.NO_MATCHING_CHAPTER -> return StandbySummary("未匹配",
            availability.reason ?: "已关联其他来源，本章还没有确认匹配的章节", ReaderStatusMark.UNKNOWN)
        ReaderSourceStandbyAvailabilityPhase.UNCONFIRMED -> return StandbySummary("待确认",
            availability.reason ?: "其他来源关联尚未确认，暂不自动准备", ReaderStatusMark.UNKNOWN)
        ReaderSourceStandbyAvailabilityPhase.DISABLED -> return StandbySummary("已停用",
            availability.reason ?: "匹配来源当前不可用，请检查来源设置", ReaderStatusMark.DISABLED)
        ReaderSourceStandbyAvailabilityPhase.ELIGIBLE -> Unit
    }
    if (budget.standbySources <= 0 || budget.standbyPrefetchBytes <= 0L) return StandbySummary("受限",
        budget.standbyPauseReason ?: budget.reason, ReaderStatusMark.PAUSED)
    val targets = rows.filter { it.requestedPages > 0 }
    if (targets.isEmpty()) {
        val failed = rows.firstOrNull { it.failedPages > 0 || it.phase == ReaderSourceStandbyPhase.FAILED }
        if (failed != null) return StandbySummary("失败", (failed.reason ?: "备用来源目录准备失败") +
            if (rows.any { it.manifestActive || it.manifestQueued }) "；其他来源仍在准备或排队" else "", ReaderStatusMark.ERROR)
        if (rows.any { it.manifestActive })
            return StandbySummary("目录中", "正在读取已确认来源的本章目录，尚未建立图片准备目标",
                ReaderStatusMark.ACTIVE)
        if (rows.any { it.manifestQueued || it.phase == ReaderSourceStandbyPhase.QUEUED }) return StandbySummary("排队",
            rows.filter { it.manifestQueued || it.phase == ReaderSourceStandbyPhase.QUEUED }.firstNotNullOfOrNull { it.reason }
                ?: "已确认备用来源，目录请求正在排队", ReaderStatusMark.QUEUED)
        val deferred = rows.firstOrNull { it.phase == ReaderSourceStandbyPhase.DEFERRED }
        if (deferred != null) return StandbySummary("暂缓", deferred.reason ?: "备用准备暂缓，等待条件恢复", ReaderStatusMark.PAUSED)
        return StandbySummary("待准备", availability.reason ?: "已确认备用来源，尚未建立图片准备目标", ReaderStatusMark.IDLE)
    }
    val ready = targets.count { it.targetOriginalPresent }
    val mark = when {
        rows.any { it.failedPages > 0 || it.phase == ReaderSourceStandbyPhase.FAILED } -> ReaderStatusMark.ERROR
        rows.any { it.activePages > 0 || it.manifestActive } -> ReaderStatusMark.ACTIVE
        rows.any { it.deferredPages > 0 || it.phase == ReaderSourceStandbyPhase.DEFERRED } -> ReaderStatusMark.PAUSED
        rows.any { it.manifestQueued || it.queuedPages > 0 || it.phase == ReaderSourceStandbyPhase.QUEUED } -> ReaderStatusMark.QUEUED
        targets.any { row -> !row.targetOriginalPresent &&
            row.windowPages.firstOrNull { it.index == row.targetPageIndex }?.cacheInspectedAtMillis == null } -> ReaderStatusMark.UNKNOWN
        ready == targets.size -> ReaderStatusMark.READY
        else -> ReaderStatusMark.IDLE
    }
    val failed = rows.count { it.failedPages > 0 || it.phase == ReaderSourceStandbyPhase.FAILED }
    return StandbySummary("$ready/${targets.size}",
        "已核实 $ready / ${targets.size} 个已建立目标的备用来源" + if (failed > 0) "；另有 $failed 源有失败，可分别重试" else "", mark,
        hasTargets = true, progress = ready.toFloat() / targets.size)
}

@Composable
private fun statusNumberWidth(reserve: String, decoration: Dp): Dp {
    val style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)
    val measurer = rememberTextMeasurer()
    val width = measurer.measure(reserve, style, maxLines = 1, softWrap = false).size.width
    return with(LocalDensity.current) { width.toDp() } + decoration
}

@Composable
private fun StatusNumber(value: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface,
    textAlign: TextAlign = TextAlign.End) {
    Text(value, modifier, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace,
        color = color, maxLines = 1, softWrap = false, textAlign = textAlign)
}

@Composable
private fun statusTone(mark: ReaderStatusMark): Color {
    val status = mangaStatusColors()
    return when (mark) {
        ReaderStatusMark.READY -> status.success
        ReaderStatusMark.ACTIVE -> status.activity
        ReaderStatusMark.QUEUED, ReaderStatusMark.PAUSED -> status.waiting
        ReaderStatusMark.ERROR -> status.error
        else -> status.neutral
    }
}

private val ReaderStatusMark.description get() = when (this) {
    ReaderStatusMark.ACTIVE -> "进行中"; ReaderStatusMark.READY -> "已确认"
    ReaderStatusMark.QUEUED -> "排队"
    ReaderStatusMark.PAUSED -> "暂缓"; ReaderStatusMark.UNKNOWN -> "待核实"
    ReaderStatusMark.ERROR -> "有失败"; ReaderStatusMark.DISABLED -> "已停用"; ReaderStatusMark.IDLE -> "待命"
}

@Composable
private fun StatusMark(mark: ReaderStatusMark, modifier: Modifier = Modifier) {
    val status = mangaStatusColors()
    when (mark) {
        ReaderStatusMark.ACTIVE -> Box(modifier, contentAlignment = Alignment.Center) {
            if (LocalMotionEnabled.current) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp),
                color = status.activity, trackColor = status.activity.copy(alpha = .15f))
            else Box(Modifier.fillMaxWidth().height(2.dp).background(status.activity, CircleShape))
        }
        ReaderStatusMark.READY -> Box(modifier.padding(1.5.dp).background(status.success, CircleShape))
        ReaderStatusMark.QUEUED -> Icon(Icons.Outlined.Schedule, null, modifier, tint = status.waiting)
        ReaderStatusMark.PAUSED -> Icon(Icons.Outlined.Pause, null, modifier, tint = status.waiting)
        ReaderStatusMark.UNKNOWN -> Icon(Icons.Outlined.HelpOutline, null, modifier, tint = status.neutral)
        ReaderStatusMark.ERROR -> Icon(Icons.Outlined.ErrorOutline, null, modifier, tint = status.error)
        ReaderStatusMark.DISABLED -> Icon(Icons.Outlined.Block, null, modifier, tint = status.neutral)
        ReaderStatusMark.IDLE -> Spacer(modifier)
    }
}

@Composable
private fun PreparationDetails(state: ReaderPreparationState, work: ReaderWork) {
    var showAllIssues by remember(state.sourceId, state.windowRevision, work) { mutableStateOf(false) }
    val pages = state.pages.filter { work.step(it).phase != ReaderPreparationPhase.SKIPPED }
    if (pages.isNotEmpty()) {
        PreparationPages(pages, work)
        val current = pages.filter { it.role == ReaderPreparationRole.VISIBLE }
        current.forEach { page ->
            if (work == ReaderWork.ORIGINAL) StatusToken(Icons.Outlined.Download, "第 ${page.pageIndex + 1} 页原图",
                "${page.pageIndex + 1} · ${presenceLabel(page.originalPresent)}",
                if (page.originalPresent == true) mangaStatusColors().success else mangaStatusColors().neutral)
            if (work == ReaderWork.PREVIEW) StatusToken(Icons.Outlined.PhotoSizeSelectLarge, "第 ${page.pageIndex + 1} 页小图",
                "${page.pageIndex + 1} · ${previewPresenceLabel(page.previewResident)}",
                if (page.previewResident == true) mangaStatusColors().success else mangaStatusColors().neutral)
            if (work == ReaderWork.ORIGINAL && page.joining) StatusExplanation("接续本页已开始的预读")
        }
        val received = state.pages.sumOf { it.receivedBytes }
        val expected = state.pages.takeIf { pages -> pages.all { it.expectedBytes != null } }
            ?.sumOf { it.expectedBytes ?: 0L }
        if (work == ReaderWork.ORIGINAL) {
            if (received > 0L)
                StatusIconValue(Icons.Outlined.CloudDownload, "已接收", transferLabel(received, expected))
            if (state.windowBytesUsed != null && state.windowBytesLimit != null)
                StatusIconValue(Icons.Outlined.DataUsage, "本轮预读额度",
                    statusCacheUsage(state.windowBytesUsed, state.windowBytesLimit))
        }
        val issues = state.pages.flatMap { page ->
            listOf(work.title to work.step(page)).mapNotNull { (stage, step) ->
                val reason = step.reason ?: if (step.phase == ReaderPreparationPhase.FAILED) "本次未返回具体原因" else null
                reason?.takeIf { step.phase == ReaderPreparationPhase.FAILED ||
                    step.phase == ReaderPreparationPhase.DEFERRED || step.phase == ReaderPreparationPhase.QUEUED }
                    ?.let { PreparationIssue(page.pageIndex, stage, step.phase, it) }
            }
        }.groupBy { Triple(it.stage, it.phase, it.reason) }
        issues.entries.sortedBy { when (it.key.second) {
            ReaderPreparationPhase.FAILED -> 0; ReaderPreparationPhase.DEFERRED -> 1; else -> 2
        } }.take(if (showAllIssues) issues.size else 3).forEach { (key, pages) ->
            StatusExplanation("第 ${pageRanges(pages.map { it.index })} 页 · ${key.first}${phaseLabel(key.second)} · ${key.third}",
                error = key.second == ReaderPreparationPhase.FAILED)
        }
        if (issues.size > 3) MotionTextButton(onClick = { showAllIssues = !showAllIssues },
            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 6.dp)) {
            Text(if (showAllIssues) "收起其他原因" else "另 ${issues.size - 3} 项原因", Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall)
            Icon(if (showAllIssues) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(16.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PreparationPages(pages: List<ReaderPreparationPage>, work: ReaderWork) {
    var showAll by remember(work, pages.map { it.pageIndex }) { mutableStateOf(false) }
    val sortedPages = pages.sortedBy { it.pageIndex }
    val desktop = platformKind == PlatformKind.DESKTOP
    val limit = if (desktop) 6 else 12
    val visiblePages = if (showAll) sortedPages else sortedPages.take(limit)
    val pageReserve = "8".repeat((pages.maxOfOrNull { it.pageIndex.toLong() + 1L } ?: 1L).toString().length)
    val pageWidth = statusNumberWidth(pageReserve, 10.dp).coerceAtLeast(32.dp)
    if (desktop) {
        val colors = MaterialTheme.colorScheme
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            visiblePages.forEach { page ->
                val step = work.step(page)
                val detail = when {
                    work == ReaderWork.ORIGINAL && step.phase == ReaderPreparationPhase.ACTIVE && page.receivedBytes > 0L ->
                        transferLabel(page.receivedBytes, page.expectedBytes)
                    work == ReaderWork.ORIGINAL -> "原图" + presenceLabel(page.originalPresent)
                    work == ReaderWork.PREVIEW -> previewPresenceLabel(page.previewResident)
                    else -> null
                }
                Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { },
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusNumber((page.pageIndex + 1).toString(), Modifier.width(pageWidth)
                        .background(colors.onSurface.copy(alpha = if (page.role == ReaderPreparationRole.VISIBLE) .075f else .035f),
                            RoundedCornerShape(6.dp)).padding(horizontal = 3.dp, vertical = 3.dp))
                    Text(roleLabel(page.role), Modifier.weight(.8f), style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant)
                    StepMark(step.phase)
                    Column(Modifier.weight(1.55f)) {
                        Text(work.title + phaseLabel(step.phase), style = MaterialTheme.typography.labelMedium)
                        detail?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant) }
                    }
                }
            }
        }
    } else FlowRow(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        visiblePages.forEach { page ->
            Column(Modifier.width(pageWidth).semantics(mergeDescendants = true) {
                contentDescription = "第 ${page.pageIndex + 1} 页，${roleLabel(page.role)}，${work.title}${phaseLabel(work.step(page).phase)}，原图${presenceLabel(page.originalPresent)}，小图${previewPresenceLabel(page.previewResident)}"
            }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                StatusNumber((page.pageIndex + 1).toString(), Modifier
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha =
                        if (page.role == ReaderPreparationRole.VISIBLE) .09f else 0f), CircleShape)
                    .padding(horizontal = 4.dp, vertical = 2.dp))
                val presence = when (work) {
                    ReaderWork.ORIGINAL -> page.originalPresent
                    ReaderWork.PREVIEW -> page.previewResident
                    else -> true
                }
                if (work.step(page).phase == ReaderPreparationPhase.COMPLETE && presence != true)
                    PresenceMark(Icons.Outlined.Check, presence)
                else StepMark(work.step(page).phase)
            }
        }
    }
    if (pages.size > limit) MotionTextButton(onClick = { showAll = !showAll }, modifier = Modifier.heightIn(min = 44.dp)) {
        Text(if (showAll) "收起页码" else "其余 ${pages.size - limit} 页", style = MaterialTheme.typography.labelSmall)
        Icon(if (showAll) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(16.dp))
    }
}

@Composable
private fun StepMark(phase: ReaderPreparationPhase) {
    val mark = when (phase) {
        ReaderPreparationPhase.ACTIVE -> ReaderStatusMark.ACTIVE
        ReaderPreparationPhase.COMPLETE -> ReaderStatusMark.READY
        ReaderPreparationPhase.DEFERRED -> ReaderStatusMark.PAUSED
        ReaderPreparationPhase.FAILED -> ReaderStatusMark.ERROR
        ReaderPreparationPhase.QUEUED -> ReaderStatusMark.QUEUED
        ReaderPreparationPhase.SKIPPED -> ReaderStatusMark.IDLE
    }
    if (phase == ReaderPreparationPhase.COMPLETE) Icon(Icons.Outlined.Check, null, Modifier.size(10.dp), tint = mangaStatusColors().success)
    else StatusMark(mark, Modifier.size(10.dp))
}

@Composable
private fun PresenceMark(icon: ImageVector, present: Boolean?) {
    val status = mangaStatusColors()
    Icon(when (present) { true -> icon; false -> Icons.Outlined.Remove; null -> Icons.Outlined.HelpOutline },
        null, Modifier.size(10.dp), tint = if (present == true) status.success else status.neutral)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StandbyDetails(row: ReaderSourceStandby, reserve: String, expanded: Boolean, enabled: Boolean, onToggle: () -> Unit,
    onRetry: (() -> Unit)?, onUse: (() -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    val status = mangaStatusColors()
    val active = row.activePages.toLong() + if (row.manifestActive) 1L else 0L
    val queued = row.queuedPages.toLong() + if (row.manifestQueued) 1L else 0L
    val targetInspected = row.windowPages.firstOrNull { it.index == row.targetPageIndex }?.cacheInspectedAtMillis != null
    val targetOriginal = row.targetOriginalPresent.takeIf { it || targetInspected }
    val targetPreview = row.targetPreviewResident.takeIf { it || targetInspected }
    val mark = when {
        row.phase == ReaderSourceStandbyPhase.FAILED || row.failedPages > 0 -> ReaderStatusMark.ERROR
        row.manifestActive || active > 0L -> ReaderStatusMark.ACTIVE
        row.deferredPages > 0 || row.phase == ReaderSourceStandbyPhase.DEFERRED -> ReaderStatusMark.PAUSED
        queued > 0L || row.phase == ReaderSourceStandbyPhase.QUEUED -> ReaderStatusMark.QUEUED
        row.targetOriginalPresent -> ReaderStatusMark.READY
        row.requestedPages > 0 && targetOriginal == null -> ReaderStatusMark.UNKNOWN
        row.phase == ReaderSourceStandbyPhase.READY -> ReaderStatusMark.IDLE
        else -> standbyMark(row.phase)
    }
    val android = platformKind == PlatformKind.ANDROID
    val original = when {
        row.requestedPages <= 0 -> "—"
        row.cacheInspectedAtMillis == null && row.preparedPages == 0 -> "—/${row.requestedPages}"
        else -> "${row.preparedPages}/${row.requestedPages}"
    }
    MotionTextButton(onClick = onToggle, modifier = Modifier.fillMaxWidth().heightIn(min = if (android) 48.dp else 44.dp)
        .background(if (expanded) colors.primary.copy(alpha = .065f) else Color.Transparent, RoundedCornerShape(12.dp))
        .semantics(mergeDescendants = true) {
            contentDescription = row.sourceName
            stateDescription = "${mark.description}，${standbyPhaseLabel(row.phase)}，目标原图${presenceLabel(targetOriginal)}；${if (expanded) "收起" else "展开"}来源详情"
        }, enabled = enabled, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                BodySourceMark(row.sourceId, row.sourceName, Modifier.size(18.dp))
                Text(row.sourceName, Modifier.weight(1f).padding(horizontal = 7.dp), style = MaterialTheme.typography.labelLarge,
                    color = if (expanded) colors.primary else colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                StatusNumber(original, Modifier.width(statusNumberWidth("$reserve/$reserve", 0.dp))
                    .semantics { contentDescription = "已核实原图 $original" },
                    color = if (expanded) colors.primary else colors.onSurface)
                Spacer(Modifier.width(6.dp))
                StatusMark(mark, Modifier.size(12.dp))
                Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null,
                    Modifier.padding(start = 6.dp).size(16.dp), tint = colors.onSurfaceVariant)
            }
            if (!android || expanded) StatusMetricSlots(reserve, Modifier.padding(start = 25.dp)) { index ->
                when (index) {
                    0 -> StatusCounter(Icons.Outlined.PhotoSizeSelectLarge,
                        row.previewResidentPages.toLong().takeIf { row.cacheInspectedAtMillis != null || it > 0L },
                        "小图实测驻留", reserve = reserve,
                        iconColor = if (row.previewResidentPages > 0) status.success else status.neutral)
                    1 -> StatusCounter(Icons.Outlined.PlayArrow, active, "实际并发",
                        color = if (active > 0) status.activity else status.neutral, reserve = reserve)
                    2 -> StatusCounter(Icons.Outlined.Schedule, queued, "排队", reserve = reserve,
                        iconColor = if (queued > 0L) status.waiting else status.neutral)
                    else -> StatusCounter(Icons.Outlined.ErrorOutline, row.failedPages.toLong(), "失败页",
                        color = if (row.failedPages > 0) status.error else status.neutral, reserve = reserve)
                }
            }
        }
    }
    StatusReveal(expanded) {
        FlowRow(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            StatusToken(Icons.Outlined.FindInPage, if (row.approximate) "附近估算页" else "目标页",
                row.targetPageIndex?.let { (if (row.approximate) "≈ " else "") + "${it + 1} / ${row.totalPages ?: "?"}" } ?: "—")
            StatusToken(Icons.Outlined.Download,
                "目标原图", presenceLabel(targetOriginal), if (targetOriginal == true) status.success else status.neutral)
            StatusToken(Icons.Outlined.PhotoSizeSelectLarge,
                "目标小图", previewPresenceLabel(targetPreview), if (targetPreview == true) status.success else status.neutral)
        }
        if (onRetry != null || onUse != null) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (onRetry != null) MotionIconButton(onRetry, enabled = enabled, modifier = Modifier.size(44.dp), tooltip = "重试此来源") {
                Icon(Icons.Outlined.Refresh, "重试${row.sourceName}", Modifier.size(19.dp), tint = colors.primary)
            }
            if (onUse != null) MotionIconButton(onUse, enabled = enabled, modifier = Modifier.size(44.dp),
                tooltip = "对齐附近备用页，确认画面后仅替换当前页") {
                Icon(Icons.Outlined.CropFree, "与${row.sourceName}对齐补当前页", Modifier.size(19.dp), tint = colors.primary)
            }
        }
        if (onUse != null) StatusExplanation("先确认画面，再补当前页。")
        FlowRow(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            StatusCounter(Icons.Outlined.Link, row.resolvingPages.toLong(), "解析中",
                iconColor = if (row.resolvingPages > 0) status.activity else status.neutral)
            StatusCounter(Icons.Outlined.Download, row.downloadingPages.toLong(), "原图传输中",
                iconColor = if (row.downloadingPages > 0) status.activity else status.neutral)
            StatusCounter(Icons.Outlined.PhotoSizeSelectLarge, row.checkingPages.toLong(), "本地核验中",
                iconColor = if (row.checkingPages > 0) status.activity else status.neutral)
            if (row.deferredPages > 0) StatusCounter(Icons.Outlined.Pause, row.deferredPages.toLong(), "暂缓", iconColor = status.waiting)
        }
        FlowRow(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (row.receivedBytes > 0L) StatusToken(Icons.Outlined.CloudDownload, "已接收", transferLabel(row.receivedBytes, row.expectedBytes))
            if (row.cachedOriginalBytes > 0L) StatusToken(Icons.Outlined.Storage, "已存原图", experienceCacheSize(row.cachedOriginalBytes))
            if (row.settlingPages > 0) StatusToken(Icons.Outlined.HourglassEmpty, "旧窗收尾", row.settlingPages.toString(), status.waiting)
        }
        val issues = row.windowPages.filter { it.phase == ReaderSourceStandbyPhase.FAILED || it.phase == ReaderSourceStandbyPhase.DEFERRED }
            .filter { it.reason != null }.groupBy { it.phase to it.reason }
        if (issues.keys.none { it.second == row.reason }) row.reason?.let {
            StatusExplanation(it, error = row.phase == ReaderSourceStandbyPhase.FAILED)
        }
        if (row.requestedPages <= 0 && row.reason == null)
            StatusExplanation(when {
                row.manifestActive -> "正在读取本章目录"
                row.manifestQueued -> "目录请求排队中"
                row.phase == ReaderSourceStandbyPhase.MANIFEST_READY -> "目录已备，等待建立图片目标"
                else -> standbyPhaseLabel(row.phase)
            }, error = row.phase == ReaderSourceStandbyPhase.FAILED)
        issues.forEach { (key, pages) ->
            StatusExplanation("第 ${pageRanges(pages.map { it.index })} 页 · ${key.second}", error = key.first == ReaderSourceStandbyPhase.FAILED)
        }
        val pageReserve = "8".repeat((row.windowPages.maxOfOrNull { it.index.toLong() + 1L } ?: 1L).toString().length)
        val pageWidth = statusNumberWidth(pageReserve, 10.dp).coerceAtLeast(32.dp)
        FlowRow(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            row.windowPages.forEach { page ->
                val originalPresent = page.originalPresent.takeIf { it || page.cacheInspectedAtMillis != null }
                val previewResident = page.previewResident.takeIf { it || page.cacheInspectedAtMillis != null }
                Column(Modifier.width(pageWidth).semantics(mergeDescendants = true) {
                    contentDescription = "估算来源第 ${page.index + 1} 页，${standbyPhaseLabel(page.phase)}，原图${presenceLabel(originalPresent)}，小图${previewPresenceLabel(previewResident)}"
                }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    StatusNumber((page.index + 1).toString())
                    StatusMark(standbyMark(page.phase), Modifier.size(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        PresenceMark(Icons.Outlined.Download, originalPresent)
                        PresenceMark(Icons.Outlined.PhotoSizeSelectLarge, previewResident)
                    }
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun NextChapterDetails(next: ReaderNextChapterPreparation, enabled: Boolean,
    retry: ((ReaderNextChapterPreparation) -> Unit)?) {
    val status = mangaStatusColors()
    val failed = next.failedPages > 0 || next.phase == ReaderNextChapterPreparationPhase.FAILED
    val active = next.manifestActive || next.activePages > 0
    val queued = next.manifestQueued || next.queuedPages > 0 || next.phase == ReaderNextChapterPreparationPhase.QUEUED
    val deferred = next.deferredPages > 0 || next.phase == ReaderNextChapterPreparationPhase.DEFERRED
    val ready = next.requestedPages > 0 && next.originalReadyPages == next.requestedPages
    val stateIcon = when {
        failed -> Icons.Outlined.ErrorOutline; active -> Icons.Outlined.PlayArrow
        deferred -> Icons.Outlined.Pause; queued -> Icons.Outlined.Schedule
        ready -> Icons.Outlined.CheckCircle; else -> Icons.Outlined.HelpOutline
    }
    val stateColor = when {
        failed -> status.error; active -> status.activity; deferred || queued -> status.waiting
        ready -> status.success; else -> status.neutral
    }
    Text(next.chapterTitle, Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
    FlowRow(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        StatusToken(stateIcon, "下一话状态", when {
            next.failedPages > 0 -> "${next.failedPages} 页失败"
            failed -> "目录或准备失败"
            next.manifestActive -> "读取目录中"; next.manifestQueued -> "目录请求排队"
            else -> nextChapterPhaseLabel(next.phase)
        }, stateColor)
        if (next.requestedPages > 0 && next.openingLayout != null) StatusToken(Icons.Outlined.PhotoSizeSelectLarge,
            next.openingLabel, "已备 ${next.openingReadyPages}/${next.openingSize}",
            if (next.openingReady) status.success else status.neutral)
        StatusToken(Icons.Outlined.Download, "下一话已备原图",
            if (next.requestedPages > 0) "${next.originalReadyPages}/${next.requestedPages}" else "—",
            if (next.originalReadyPages > 0) status.success else status.neutral)
        next.receivedBytes?.takeIf { it > 0L }?.let { StatusToken(Icons.Outlined.CloudDownload, "已接收", experienceCacheSize(it)) }
    }
    if (next.activePages > 0) FlowRow(Modifier.fillMaxWidth().padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        StatusCounter(Icons.Outlined.Link, next.resolvingPages.toLong(), "解析中",
            iconColor = if (next.resolvingPages > 0) status.activity else status.neutral)
        StatusCounter(Icons.Outlined.Download, next.downloadingPages.toLong(), "原图传输中",
            iconColor = if (next.downloadingPages > 0) status.activity else status.neutral)
        StatusCounter(Icons.Outlined.PhotoSizeSelectLarge, next.checkingPages.toLong(), "本地核验中",
            iconColor = if (next.checkingPages > 0) status.activity else status.neutral)
    }
    if (next.requestedPages in 1 until next.openingSize) {
        StatusExplanation("下一话从跨页打开。按当前上限先准备续读页，另一页在打开时读取。", error = false)
    }
    next.reason?.let { StatusExplanation(it, error = next.phase == ReaderNextChapterPreparationPhase.FAILED) }
    if (next.canRetryManifest && retry != null) androidx.compose.runtime.key(next.attemptId, next.chapterId) {
        MotionTextButton(onClick = { retry(next) }, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("重新准备下一话目录")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CacheOverview(store: ExperiencePolicyStore, expanded: ReaderWork?, enabled: Boolean,
    memoryIdleMinutes: Int, imageRetentionHours: Int, memoryMiB: Int?, diskMiB: Int?,
    owner: ReaderWork?, onToggle: (ReaderWork) -> Unit) {
    val cache = projectedCacheUsage(store)
    val scope = rememberCoroutineScope()
    var clearing by remember(store) { mutableStateOf(false) }
    var clearResult by remember(store) { mutableStateOf<String?>(null) }
    var clearError by remember(store) { mutableStateOf<String?>(null) }
    val status = mangaStatusColors()
    if (owner != ReaderWork.DISK) {
        CacheWorkRow(Icons.Outlined.Memory, "解码内存", cache.memoryBytes, cache.memoryLimit,
            expanded == ReaderWork.MEMORY, enabled) { onToggle(ReaderWork.MEMORY) }
        StatusReveal(expanded == ReaderWork.MEMORY) {
            val memory = projectedMemoryLifecycle(store)
            CacheMemoryLifecycle(memory, memoryIdleMinutes)
            val idle = memory?.idleMinutes
            FlowRow(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusToken(Icons.Outlined.GridView, "当前解码条目", memory?.entries?.let { "$it 项" } ?: "—")
                StatusToken(Icons.Outlined.Tune, "用户内存上限配置", memoryMiB?.let { "$it MB" } ?: "自动")
                StatusToken(if (idle == 0) Icons.Outlined.TimerOff else Icons.Outlined.Timer, "最近采样时最早的闲置到期时间",
                    when {
                        idle == 0 -> "∞"
                        memory == null -> "—"
                        else -> memory.nextExpiryAtMillis?.let { "约" + cacheElapsedLabel((it - memory.sampledAtMillis).coerceAtLeast(0L)) + "后到期" }
                            ?: "无待清"
                    })
            }
            StatusExplanation(when (idle) {
                null -> "等待解码缓存采样；范围移出与闲置到期分别计数"
                0 -> "闲置到期关闭；范围移出与容量淘汰仍单独计数"
                else -> "到期时间按最近采样估算；再次使用会延后，不是整批清空。"
            })
            val reclaimReserve = listOf(memory?.rangeBytes, memory?.evictedBytes, memory?.expiredBytes, memory?.clearedBytes)
                .map { it?.let(::experienceCacheSize) ?: "—" }
                .plus(listOf(memory?.rangeEntries, memory?.evictedEntries, memory?.expiredEntries, memory?.clearedEntries).map { it?.let { count -> "$count 项" } ?: "—" })
                .maxByOrNull { it.length } ?: "—"
            StatusMetricSlots(reclaimReserve, Modifier.padding(vertical = 6.dp), count = 4) { index ->
                when (index) {
                    0 -> CacheReclaimMetric(Icons.Outlined.GridView, "范围", memory?.rangeBytes, memory?.rangeEntries)
                    1 -> CacheReclaimMetric(Icons.Outlined.SwapHoriz, "淘汰", memory?.evictedBytes, memory?.evictedEntries)
                    2 -> CacheReclaimMetric(Icons.Outlined.Timer, "到期", memory?.expiredBytes, memory?.expiredEntries)
                    else -> CacheReclaimMetric(Icons.Outlined.CleaningServices, "清空", memory?.clearedBytes, memory?.clearedEntries)
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                clearResult?.let { result ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = "清理完成，已移出可复用解码缓存 $result" }) {
                        Icon(Icons.Outlined.CheckCircle, null, Modifier.size(14.dp), tint = status.success)
                        Text(result, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                MotionIconButton(onClick = {
                    if (enabled && !clearing) {
                        clearing = true; clearResult = null; clearError = null
                        scope.launch {
                            try { clearResult = "−" + experienceCacheSize(store.clearDecodedMemory().await()) }
                            catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { clearError = "未能释放，请重试" }
                            finally { clearing = false }
                        }
                    }
                }, enabled = enabled && !clearing && (cache.memoryBytes ?: 0L) > 0L, modifier = Modifier.size(44.dp),
                    tooltip = "释放可复用解码缓存，保留当前画面与磁盘原图") {
                    if (clearing) MotionBusyIndicator(Modifier.size(18.dp), color = status.activity, strokeWidth = 1.5.dp)
                    else Icon(Icons.Outlined.CleaningServices, "释放可复用解码缓存", Modifier.size(19.dp),
                        tint = MaterialTheme.colorScheme.primary)
                }
            }
            clearError?.let { StatusExplanation(it, error = true) }
        }
    }
    if (owner != ReaderWork.MEMORY) {
        val quota by store.prefetchDiskQuota.collectAsStateWithLifecycle()
        val occupancy = cacheState(quota.usedBytes, quota.limitBytes).occupancy
        val writeState = when (quota.state) {
            PrefetchDiskState.FULL -> CacheState("等待腾出空间", ReaderStatusMark.PAUSED, occupancy)
            PrefetchDiskState.NO_ALLOCATION -> CacheState("暂无可写额度", ReaderStatusMark.PAUSED, occupancy)
            PrefetchDiskState.UNAVAILABLE -> CacheState("暂不可用", ReaderStatusMark.ERROR, occupancy)
            PrefetchDiskState.AVAILABLE -> if (quota.usedBytes == null || quota.limitBytes == null)
                CacheState("待核实", ReaderStatusMark.UNKNOWN, null)
            else CacheState("可写入", ReaderStatusMark.IDLE, occupancy)
        }
        CacheWorkRow(Icons.Outlined.Storage, "原图写入空间", quota.usedBytes, quota.limitBytes,
            expanded == ReaderWork.DISK, enabled, state = writeState) { onToggle(ReaderWork.DISK) }
        StatusReveal(expanded == ReaderWork.DISK) {
            StatusIconValue(Icons.Outlined.Layers, "全部缓存 / 总预算", statusCacheUsage(cache.diskBytes, cache.diskLimit))
            StatusExplanation("原图和封面共用图片额度，番剧缓冲等缓存也占用总预算。")
            FlowRow(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusToken(Icons.Outlined.Tune, "缓存预算设置", diskMiB?.let { "手动 $it MB" } ?: "自动预算")
                StatusToken(Icons.Outlined.Timer, "原图保留", if (imageRetentionHours == 0) "按空间回收" else "$imageRetentionHours h")
            }
            if (cache.pending) StatusExplanation("共享缓存用量仍在核实。")
        }
    }
    cache.error?.let { StatusExplanation(it, error = true) }
}

@Composable
private fun CacheReclaimMetric(icon: ImageVector, label: String, bytes: Long?, entries: Long?) {
    val status = mangaStatusColors()
    Column(Modifier.semantics(mergeDescendants = true) {
        contentDescription = "本次缓存累计$label，${entries?.let { "$it 项" } ?: "条目未知"}，${bytes?.let(::experienceCacheSize) ?: "字节未知"}"
    }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icon, null, Modifier.size(14.dp),
                tint = if ((bytes ?: 0L) > 0L || (entries ?: 0L) > 0L) status.success else status.neutral)
            Text(label, style = MaterialTheme.typography.labelSmall, color = status.neutral)
        }
        StatusNumber(bytes?.let(::experienceCacheSize) ?: "—")
        Text(entries?.let { "$it 项" } ?: "—", style = MaterialTheme.typography.labelSmall, color = status.neutral)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CacheMemoryLifecycle(memory: ExperienceMemoryCacheUsage?, configuredIdleMinutes: Int) {
    val idle = memory?.idleMinutes
    val expiry = when { idle == null -> "—"; idle > 0 -> "$idle min"; else -> "∞" }
    val released = memory?.let { sample ->
        listOf(sample.rangeBytes, sample.expiredBytes, sample.evictedBytes, sample.clearedBytes).fold(0L) { total, bytes ->
            total + minOf(bytes.coerceAtLeast(0L), Long.MAX_VALUE - total)
        }
    }
    val colors = MaterialTheme.colorScheme
    val status = mangaStatusColors()
    FlowRow(Modifier.fillMaxWidth().padding(vertical = 6.dp).semantics(mergeDescendants = true) {
            contentDescription = (when {
                idle == null -> "内存缓存尚未采样；配置为" + if (configuredIdleMinutes == 0) "关闭闲置到期" else "闲置 $configuredIdleMinutes 分钟过期"
                idle == 0 -> "闲置过期关闭；容量淘汰仍生效，范围清理按设置执行"
                else -> "闲置 $idle 分钟后过期"
            }) +
                "；当前解码缓存条目 ${memory?.entries ?: "未知"}；本进程内范围、到期、容量与清空累计移出缓存引用 " +
                (released?.let(::experienceCacheSize) ?: "未知") + "；不代表进程内存已释放"
        }, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(when { idle == null -> Icons.Outlined.HelpOutline; idle > 0 -> Icons.Outlined.Timer; else -> Icons.Outlined.TimerOff },
                    null, Modifier.size(15.dp), tint = status.neutral)
                Text("闲置 $expiry", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Outlined.Cached, null, Modifier.size(15.dp), tint = if ((released ?: 0L) > 0L) status.success else status.neutral)
                Text("累计 " + (released?.let(::experienceCacheSize) ?: "—"), style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant)
            }
    }
}

private fun cacheElapsedLabel(millis: Long): String = when {
    millis < 60_000L -> "${millis / 1_000L}s"
    millis < 3_600_000L -> "${millis / 60_000L}min"
    else -> "${millis / 3_600_000L}h"
}

@Composable
private fun projectedMemoryLifecycle(store: ExperiencePolicyStore): ExperienceMemoryCacheUsage? {
    val flow = remember(store) { store.usage.map { it.memoryCache }.distinctUntilChanged() }
    val memory by flow.collectAsStateWithLifecycle(initialValue = store.usage.value.memoryCache)
    return memory
}

private data class ReaderCacheUsage(val memoryBytes: Long?, val memoryLimit: Long?, val diskBytes: Long?,
    val diskLimit: Long?, val pending: Boolean, val error: String?)
private fun ExperienceUsage.cacheProjection() = ReaderCacheUsage(memoryBytes, memoryLimit, diskBytes, diskLimit,
    diskResizePending, cacheError)

@Composable
private fun projectedCacheUsage(store: ExperiencePolicyStore): ReaderCacheUsage {
    // Admission/transfer counters never invalidate either cache-only subcomposition.
    val flow = remember(store) { store.usage.map { it.cacheProjection() }.distinctUntilChanged() }
    val cache by flow.collectAsStateWithLifecycle(initialValue = store.usage.value.cacheProjection())
    return cache
}

private data class CacheState(val label: String, val mark: ReaderStatusMark, val occupancy: Float?)
private fun cacheState(used: Long?, limit: Long?): CacheState {
    val occupancy = if (used != null && used >= 0L && limit != null && limit > 0L)
        (used.toDouble() / limit).coerceIn(0.0, 1.0).toFloat() else null
    return when {
        limit == 0L -> CacheState("已停用", ReaderStatusMark.DISABLED, null)
        used == null || limit == null || used < 0L || limit < 0L -> CacheState("用量未知", ReaderStatusMark.UNKNOWN, null)
        used >= limit -> CacheState("已达容量", ReaderStatusMark.IDLE, occupancy)
        used == 0L -> CacheState("空缓存", ReaderStatusMark.IDLE, occupancy)
        else -> CacheState("有缓存", ReaderStatusMark.IDLE, occupancy)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CacheWorkRow(icon: ImageVector, title: String, used: Long?, limit: Long?, expanded: Boolean,
    enabled: Boolean, state: CacheState = cacheState(used, limit), onToggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val accent = if (expanded) colors.primary else colors.onSurfaceVariant
    MotionTextButton(onClick = onToggle, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
        .background(if (expanded) colors.primary.copy(alpha = .065f) else Color.Transparent, RoundedCornerShape(12.dp))
        .semantics(mergeDescendants = true) {
            contentDescription = "$title，已用 ${used?.let(::experienceCacheSize) ?: "未知"}，上限 ${limit?.let(::experienceCacheSize) ?: "未知"}，${state.label}"
            stateDescription = if (expanded) "已展开" else "已收起"
        }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Icon(icon, null, Modifier.size(18.dp), tint = accent)
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.size(12.dp)) {
                    if (state.mark != ReaderStatusMark.IDLE)
                        StatusMark(state.mark, Modifier.size(12.dp))
                }
                Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FlowRow(Modifier.padding(start = 25.dp, end = 23.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                StatusNumber("已用 " + (used?.let(::experienceCacheSize) ?: "—"), color = if (expanded) colors.primary else colors.onSurface)
                Text("上限 " + (limit?.let(::experienceCacheSize) ?: "—"),
                    style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                if (platformKind != PlatformKind.ANDROID || expanded || state.mark != ReaderStatusMark.IDLE) {
                    Text(state.label, style = MaterialTheme.typography.labelSmall,
                        color = if (state.mark == ReaderStatusMark.IDLE) colors.onSurfaceVariant else statusTone(state.mark))
                }
            }
            CacheOccupancy(state.occupancy, Modifier.padding(start = 24.dp, end = 23.dp).fillMaxWidth().height(2.dp), accent)
        }
    }
}

@Composable
private fun CacheOccupancy(occupancy: Float?, modifier: Modifier, color: Color) {
    Box(modifier.background(MaterialTheme.colorScheme.onSurface.copy(alpha = if (occupancy != null) .08f else 0f), CircleShape)) {
        if (occupancy != null) Box(Modifier.fillMaxHeight().fillMaxWidth(occupancy)
            .background(color.copy(alpha = .65f), CircleShape))
    }
}

private fun nextChapterPhaseLabel(phase: ReaderNextChapterPreparationPhase) = when (phase) {
    ReaderNextChapterPreparationPhase.QUEUED -> "排队"
    ReaderNextChapterPreparationPhase.MANIFEST -> "读取目录"
    ReaderNextChapterPreparationPhase.PREPARING -> "准备原图"
    ReaderNextChapterPreparationPhase.READY -> "原图已备"
    ReaderNextChapterPreparationPhase.DEFERRED -> "暂缓"
    ReaderNextChapterPreparationPhase.FAILED -> "失败"
}

private fun standbyMark(phase: ReaderSourceStandbyPhase) = when (phase) {
    ReaderSourceStandbyPhase.PREPARING, ReaderSourceStandbyPhase.RESOLVING,
    ReaderSourceStandbyPhase.DOWNLOADING, ReaderSourceStandbyPhase.CHECKING -> ReaderStatusMark.ACTIVE
    ReaderSourceStandbyPhase.READY -> ReaderStatusMark.READY
    ReaderSourceStandbyPhase.FAILED -> ReaderStatusMark.ERROR
    ReaderSourceStandbyPhase.DEFERRED -> ReaderStatusMark.PAUSED
    ReaderSourceStandbyPhase.QUEUED -> ReaderStatusMark.QUEUED
    ReaderSourceStandbyPhase.MANIFEST_READY -> ReaderStatusMark.IDLE
}

private fun standbyPhaseLabel(phase: ReaderSourceStandbyPhase) = when (phase) {
    ReaderSourceStandbyPhase.PREPARING -> "目录中"
    ReaderSourceStandbyPhase.MANIFEST_READY -> "目录已备"
    ReaderSourceStandbyPhase.QUEUED -> "排队"
    ReaderSourceStandbyPhase.RESOLVING -> "解析"
    ReaderSourceStandbyPhase.DOWNLOADING -> "原图中"
    ReaderSourceStandbyPhase.CHECKING -> "检查中"
    ReaderSourceStandbyPhase.READY -> "目标已备"
    ReaderSourceStandbyPhase.FAILED -> "失败"
    ReaderSourceStandbyPhase.DEFERRED -> "暂缓"
}
private fun roleLabel(role: ReaderPreparationRole) = when (role) {
    ReaderPreparationRole.VISIBLE -> "当前"; ReaderPreparationRole.AHEAD -> "前方"; ReaderPreparationRole.BEHIND -> "回翻"
    ReaderPreparationRole.NEARBY -> "仅近页预解码"
}
private fun phaseLabel(phase: ReaderPreparationPhase) = when (phase) {
    ReaderPreparationPhase.QUEUED -> "排队"; ReaderPreparationPhase.ACTIVE -> "进行中"
    ReaderPreparationPhase.COMPLETE -> "阶段完成"; ReaderPreparationPhase.DEFERRED -> "暂缓"
    ReaderPreparationPhase.FAILED -> "失败"; ReaderPreparationPhase.SKIPPED -> "未安排"
}
private fun presenceLabel(present: Boolean?) = when (present) { true -> "已备"; false -> "未备"; null -> "待核实" }
private fun previewPresenceLabel(present: Boolean?) = when (present) { true -> "预览在内存"; false -> "预览不在内存"; null -> "内存待核实" }
private data class PreparationIssue(val index: Int, val stage: String, val phase: ReaderPreparationPhase, val reason: String)
private fun pageRanges(indices: List<Int>): String {
    val pages = indices.distinct().sorted()
    if (pages.isEmpty()) return ""
    var first = pages.first()
    var last = first
    val ranges = mutableListOf<String>()
    pages.drop(1).forEach { index ->
        if (index == last + 1) last = index else {
            ranges += pageRange(first, last)
            first = index
            last = index
        }
    }
    ranges += pageRange(first, last)
    return ranges.joinToString("、")
}
private fun pageRange(first: Int, last: Int) = if (first == last) "${first + 1}" else "${first + 1}–${last + 1}"
private fun transferLabel(received: Long, expected: Long?) = experienceCacheSize(received) +
    (expected?.takeIf { it > 0L }?.let { " / ${experienceCacheSize(it)}" } ?: "")

/** Compact facts reuse the existing icon/value language; explanations stay in scoped Info. */
@Composable
private fun StatusToken(icon: ImageVector, label: String, value: String,
    iconColor: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Row(Modifier.semantics(mergeDescendants = true) { contentDescription = "$label，$value" },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Icon(icon, null, Modifier.size(15.dp), tint = iconColor)
        Text(value, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun StatusIconValue(icon: ImageVector, label: String, value: String,
    iconColor: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).semantics(mergeDescendants = true) {
        contentDescription = "$label，$value"
    }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, Modifier.size(17.dp), tint = iconColor)
        Text(label, Modifier.weight(.7f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(1.4f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun StatusExplanation(value: String, error: Boolean = false) {
    Text(value, Modifier.fillMaxWidth().padding(vertical = 5.dp), style = MaterialTheme.typography.labelSmall,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun statusCacheUsage(used: Long?, limit: Long?) =
    (used?.let(::experienceCacheSize) ?: "未知") + " / " + (limit?.let(::experienceCacheSize) ?: "未知")

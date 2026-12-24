package dev.mangaflow.enhancement.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.anime.player.AnimePlayerState
import dev.mangaflow.anime.player.AnimeVideoEnhancementPhase
import dev.mangaflow.anime.ui.desktopMotionStatus
import dev.mangaflow.anime.ui.AnimeTextField
import dev.mangaflow.anime.ui.currentEnhancementProtection
import dev.mangaflow.anime.ui.currentPictureSubmission
import dev.mangaflow.enhancement.*
import dev.mangaflow.enhancement.engine.*
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.formatDecimal
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.windowsPlatform
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.PreferenceNotice
import dev.mangaflow.ui.PreferenceNoticeKind
import dev.mangaflow.ui.PreferenceOperationFeedback
import dev.mangaflow.ui.SettingsToggle
import dev.mangaflow.ui.motion.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val EnhancementPage.supportsScopeSelection: Boolean
    get() = this == EnhancementPage.QUALITY || this == EnhancementPage.FRAME || this == EnhancementPage.PREPARATION

/** Defaults have two media categories; contextual records retain their actual content identity. */
@Composable
internal fun EnhancementCenterPanel(
    visible: Boolean,
    backdrop: HazeState?,
    initialContent: EnhancementContent = EnhancementContent.MANGA,
    sessionKey: String? = null,
    allowMediaSwitch: Boolean = true,
    onDismiss: () -> Unit,
    onClosed: (() -> Unit)? = null,
    onCompare: (() -> Unit)? = null,
    readerState: ReaderEnhancementState? = null,
    onRetryTask: ((String) -> Boolean)? = null,
    onCancelTask: ((String) -> Boolean)? = null,
    readerDisplays: ReaderEnhancementDisplays? = null,
) {
    val canSwitchMedia = allowMediaSwitch && sessionKey == null
    val mediaCategories = listOf(EnhancementContent.MANGA, EnhancementContent.ANIME)
    var content by remember(initialContent, sessionKey, canSwitchMedia) {
        mutableStateOf(if (canSwitchMedia) initialContent.settingsOwner else initialContent)
    }
    val navigation = remember(content, sessionKey) { EnhancementNavigation() }
    val primaryPages = enhancementPrimaryPages(content)
    // Keep the editor target for this live session only; a restored reader has a new session.
    val readerEditSession = if (sessionKey != null && readerState != null &&
        content != EnhancementContent.ANIME && platformKind != PlatformKind.IOS)
        remember(content, sessionKey) { mutableStateOf(true) } else null
    val editorState = rememberSaveableStateHolder()
    val editorKey = "enhancement:${content.name}:${sessionKey ?: "defaults"}"
    DisposableEffect(editorKey) { onDispose { editorState.removeState(editorKey) } }
    val scrolls = remember(content, sessionKey) { mutableMapOf<EnhancementPage, ScrollState>() }
    val scroll = remember(content, sessionKey, navigation.page) {
        scrolls.getOrPut(navigation.page) { ScrollState(0) }
    }
    var compareAfterClose by remember { mutableStateOf(false) }
    fun navigate(next: EnhancementPage) {
        if (next in setOf(EnhancementPage.MODEL_DETAIL, EnhancementPage.ENGINE_DETAIL, EnhancementPage.IMPORT))
            scrolls[next] = ScrollState(0)
        navigation.open(next)
    }
    val desktop = platformKind == PlatformKind.DESKTOP
    EnhancementPanelHost(visible, backdrop, onDismiss, maximumWidth = if (desktop) 784.dp else 440.dp,
        onWindowBack = { if (!desktop || !navigation.back()) onDismiss() },
        onClosed = {
            onClosed?.invoke()
            if (compareAfterClose) { compareAfterClose = false; onCompare?.invoke() }
        }) {
        val window = LocalMangaWindow.current
        val split = desktop && window.width >= 580.dp * window.fontScale && window.height >= 300.dp * window.fontScale
        val railWidth = (146.dp * window.fontScale).coerceAtMost(204.dp)
        val bounds = if (split) Modifier.fillMaxWidth().height(minOf(window.height, 696.dp))
            else Modifier.fillMaxWidth().heightIn(max = minOf(window.panelHeight, 560.dp))
        // Leave the original scrolling placement available when a fixed row would crowd the editor.
        val pinReaderScope = readerEditSession != null && navigation.page.supportsScopeSelection &&
            window.panelHeight >= 320.dp * window.fontScale.coerceAtLeast(1f)
        MotionBackHandler(visible && navigation.parent != null, state = null, onBack = { navigation.back() })
        Column(bounds) {
            val actionSize = if (desktop) 36.dp else 44.dp
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                navigation.parent?.let { parent ->
                    val backLabel = "返回${parent.titleFor(sessionKey != null)}"
                    MotionIconButton({ navigation.back() }, Modifier.size(actionSize), tooltip = backLabel) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, backLabel, Modifier.size(20.dp))
                    }
                }
                Column(Modifier.weight(1f).padding(start = if (navigation.parent == null) 8.dp else 0.dp)) {
                    val title = when {
                        navigation.page.isPrimary && !canSwitchMedia -> "${content.settingsLabel}增强"
                        navigation.page.isPrimary -> "画质与增强"
                        canSwitchMedia && content.settingsOwner == EnhancementContent.MANGA &&
                            navigation.page == EnhancementPage.CACHE -> "缓存预算"
                        else -> navigation.page.title
                    }
                    Text(title, Modifier.semantics { heading() }, style = if (desktop) MaterialTheme.typography.titleMedium
                        else MaterialTheme.typography.headlineSmall)
                    if (!navigation.page.isPrimary)
                        Text(content.settingsLabel, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (split && canSwitchMedia)
                    MotionTabs(mediaCategories.indexOf(content.settingsOwner), mediaCategories.map { it.settingsLabel },
                        onSelect = { content = mediaCategories[it] }, modifier = Modifier.width(158.dp * window.fontScale),
                        controlHeight = 38.dp, treatment = MotionTabTreatment.Soft)
                MotionIconButton(onDismiss, Modifier.size(actionSize), tooltip = "关闭增强设置") {
                    Icon(Icons.Outlined.Close, "关闭", Modifier.size(20.dp))
                }
            }
            if (!split && navigation.page.isPrimary) {
                if (canSwitchMedia) MotionTabs(mediaCategories.indexOf(content.settingsOwner), mediaCategories.map { it.settingsLabel },
                    onSelect = { content = mediaCategories[it] },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                    controlHeight = 44.dp, treatment = MotionTabTreatment.Soft)
                MotionTabs(primaryPages.indexOf(navigation.page), primaryPages.map { it.titleFor(sessionKey != null) },
                    onSelect = { navigate(primaryPages[it]) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                    controlHeight = 44.dp, treatment = MotionTabTreatment.Underline)
            }
            val destinations = remember(primaryPages, sessionKey != null) {
                primaryPages.map { page ->
                    val icon = when (page) {
                        EnhancementPage.QUALITY -> Icons.Outlined.HighQuality
                        EnhancementPage.FRAME -> Icons.Outlined.Speed
                        EnhancementPage.PREPARATION -> Icons.Outlined.Layers
                        else -> Icons.Outlined.QueryStats
                    }
                    MediaSettingsDestination(page, page.titleFor(sessionKey != null), icon)
                }
            }
            MediaSettingsWorkspace(split, destinations, navigation.primary, ::navigate, railWidth,
                Modifier.weight(1f, fill = split)) {
                if (pinReaderScope && readerEditSession != null) {
                    Box(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp)) {
                        EnhancementScope(content, readerEditSession.value, readerEditor = true) {
                            readerEditSession.value = it
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().weight(1f, fill = split)) {
                    Column(Modifier.fillMaxWidth().mediaSettingsPage(content to navigation.page, desktop)
                        .verticalScroll(scroll).padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp)) {
                        editorState.SaveableStateProvider(editorKey) {
                            EnhancementSettingsContent(content, sessionKey, page = navigation.page, onPageChange = ::navigate,
                                showContentRecords = !canSwitchMedia,
                                readerState = readerState, readerDisplays = readerDisplays,
                                readerEditSession = readerEditSession, readerScopePinned = pinReaderScope,
                                onRetryTask = onRetryTask, onCancelTask = onCancelTask,
                                onCompare = onCompare?.let { { compareAfterClose = true; onDismiss() } })
                        }
                    }
                    if (desktop) DesktopVerticalScrollbar(scroll,
                        Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 4.dp))
                }
            }
        }
    }
}

private class PolicyEditorDraftState(initial: EnhancementPolicy) {
    val draft = mutableStateOf(initial)
    val revision = mutableLongStateOf(0L)
    val pending = mutableIntStateOf(0)
    val saveError = mutableStateOf<String?>(null)
}

/** Shared by the reader, global settings and the existing playback settings flow. */
@Composable
internal fun EnhancementSettingsContent(
    content: EnhancementContent,
    sessionKey: String? = null,
    animePlayback: AnimePlayerState? = null,
    onCompare: (() -> Unit)? = null,
    page: EnhancementPage,
    onPageChange: (EnhancementPage) -> Unit,
    qualityFooter: (@Composable () -> Unit)? = null,
    showContentRecords: Boolean = true,
    readerState: ReaderEnhancementState? = null,
    onRetryTask: ((String) -> Boolean)? = null,
    onCancelTask: ((String) -> Boolean)? = null,
    readerDisplays: ReaderEnhancementDisplays? = null,
    usePlaybackEnhancementOverview: Boolean = false,
    readerEditSession: MutableState<Boolean>? = null,
    readerScopePinned: Boolean = false,
) {
    val context = LocalMangaContext.current
    val center = remember(context) { EnhancementCenter.get(context) }
    val saved by center.settings.state.collectAsStateWithLifecycle()
    val sessions by center.settings.sessions.collectAsStateWithLifecycle()
    val visibleMetrics by center.settings.visibleMetrics.collectAsStateWithLifecycle()
    val inventory by center.inventory.collectAsStateWithLifecycle()
    val progress by center.engineProgress.collectAsStateWithLifecycle()
    val needsCache = showContentRecords && (page == EnhancementPage.PREPARATION || page == EnhancementPage.CACHE)
    val tasks = if (needsCache || page == EnhancementPage.TASKS || page == EnhancementPage.STATUS)
        center.scheduler.state.collectAsStateWithLifecycle().value else emptyList()
    val videoPreparation = if (needsCache && content == EnhancementContent.ANIME) {
        val attached by center.videoPreparation.collectAsStateWithLifecycle()
        remember(context, attached) { attached ?: dev.mangaflow.MangaApplicationServices.get(context).anime.enhancements }
    } else null
    val videoState = videoPreparation?.state?.collectAsStateWithLifecycle()?.value
    val telemetry by center.telemetry.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val editSession: MutableState<Boolean> =
        readerEditSession ?: rememberSaveable(content, sessionKey) { mutableStateOf(sessionKey != null) }
    var animeStatusScope by rememberSaveable(content, sessionKey) { mutableIntStateOf(0) }
    var modelKey by rememberSaveable(content, sessionKey) { mutableStateOf<String?>(null) }
    var editingPreset by rememberSaveable(content, sessionKey) { mutableStateOf<String?>(null) }
    var presetStyleName by rememberSaveable(content, sessionKey) { mutableStateOf(ImageStyle.MONOCHROME.name) }
    var engineId by rememberSaveable(content, sessionKey) { mutableStateOf<String?>(null) }
    val activeKey = sessionKey.takeIf { editSession.value }
    // Retain both editor scopes while a save receipt is pending, even when its scope is hidden.
    val defaultEditor = remember(center, content.settingsOwner) {
        PolicyEditorDraftState(center.settings.policy(content))
    }
    val workEditor = remember(center, content, sessionKey) {
        sessionKey?.let { PolicyEditorDraftState(center.settings.policy(content, it)) }
    }
    val editor = workEditor?.takeIf { activeKey != null } ?: defaultEditor
    var draft by editor.draft
    var revision by editor.revision
    var pending by editor.pending
    var saveError by editor.saveError
    var manualVideoSettings by rememberSaveable(content, activeKey) { mutableStateOf(false) }
    var combinedExpanded by rememberSaveable(content, activeKey) { mutableStateOf(false) }
    var frameReadingsExpanded by rememberSaveable(content, sessionKey) { mutableStateOf(false) }
    var beforeCombined by remember(content, activeKey) { mutableStateOf<EnhancementPolicy?>(null) }
    var notice by remember(content, activeKey, page) { mutableStateOf<String?>(null) }
    var cacheUsage by remember(content) { mutableStateOf<EnhancedAssetUsage?>(null) }
    var cacheBusy by remember(content) { mutableStateOf(false) }
    var fpsDraft by remember(content, activeKey, draft.customFps) { mutableStateOf(draft.customFps.toString()) }
    var cacheDraft by remember(content, activeKey, draft.cacheMiB) { mutableStateOf(draft.cacheMiB.toString()) }
    val observed = sessionKey?.let { telemetry.sessions[it] }?.takeIf { it.content == content }
    // Offline video work belongs to the content namespace, not the transient player session.
    val scopedTasks = remember(tasks, content, sessionKey) {
        tasks.filter { it.content == content &&
            (content == EnhancementContent.ANIME || sessionKey == null || it.sessionKey == sessionKey) }
    }
    val activeTasks = remember(scopedTasks) {
        scopedTasks.filter { it.phase == EnhancementTaskPhase.QUEUED || it.phase == EnhancementTaskPhase.WAITING ||
            it.phase == EnhancementTaskPhase.RUNNING || it.phase == EnhancementTaskPhase.PAUSED }
    }
    DisposableEffect(center, sessionKey, showContentRecords) {
        val release = if (sessionKey != null && showContentRecords) center.resources.startObserving() else null
        onDispose { release?.invoke() }
    }
    LaunchedEffect(saved, sessions, defaultEditor, workEditor) {
        if (defaultEditor.pending.intValue == 0) defaultEditor.draft.value = center.settings.policy(content)
        if (workEditor != null && workEditor.pending.intValue == 0) {
            workEditor.draft.value = center.settings.policy(content, sessionKey)
        }
    }
    // The cache inventory takes the same lock as acquisition. Keep it out of the quality chooser.
    LaunchedEffect(content, needsCache, scopedTasks.count { it.phase == EnhancementTaskPhase.COMPLETED }, videoPreparation,
        videoState?.entries?.count { it.phase == EnhancementTaskPhase.COMPLETED }, videoState?.entries?.size, videoState?.loading) {
        if (!needsCache) { cacheUsage = null; return@LaunchedEffect }
        try { cacheUsage = readEnhancementUsage(context, content, videoPreparation) }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { cacheUsage = null }
    }
    fun change(request: EnhancementPolicy) {
        val manual = draft.adaptiveVideoScale && (request.tier != draft.tier || request.modelId != draft.modelId ||
            request.scale != draft.scale || request.frameMode != draft.frameMode || request.frameQuality != draft.frameQuality ||
            request.realtimeEnhancementEnabled != draft.realtimeEnhancementEnabled ||
            request.realtimeInterpolationEnabled != draft.realtimeInterpolationEnabled ||
            request.animePresetModels != draft.animePresetModels)
        val next = if (manual) request.copy(adaptiveVideoScale = false) else request
        draft = next
        val currentRevision = ++revision
        pending++
        notice = null
        saveError = null
        val receipt = center.savePolicy(content, next, activeKey)
        scope.launch {
            try {
                if (!receipt.await() && currentRevision == revision) saveError = "未能保存设置，请重试或检查存储空间。"
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) {
                if (currentRevision == revision) saveError = error.message ?: "未能保存设置。"
            } finally {
                pending--
                if (pending == 0) draft = center.settings.policy(content, activeKey)
            }
        }
    }
    fun openModel(key: String) { modelKey = key; onPageChange(EnhancementPage.MODEL_DETAIL) }
    fun openEngine(id: String) { engineId = id; onPageChange(EnhancementPage.ENGINE_DETAIL) }
    val anime = content == EnhancementContent.ANIME
    val compactPlayback = usePlaybackEnhancementOverview && anime && platformKind == PlatformKind.ANDROID
    val windowsPlaybackOverview = usePlaybackEnhancementOverview && anime && windowsPlatform
    val dashboardPlayback = animePlayback?.takeIf { (compactPlayback || windowsPlaybackOverview) &&
        sessionKey != null && it.assetKey != null &&
        sessionKey == animeEnhancementSessionKey(it) }
    val modelArrival = rememberModelArrival(
        draft.modelId ?: if (anime) draft.animePresetModels else draft.mangaPresetModels, content to activeKey)
    val signals = if (anime && sessionKey != null && animePlayback?.assetKey != null &&
        sessionKey == animeEnhancementSessionKey(animePlayback) &&
        (page == EnhancementPage.QUALITY || page == EnhancementPage.FRAME)) {
        val applied = sessions[sessionKey]?.takeIf { it.content == content }?.policy ?: saved.getValue(content)
        animeEnhancementSignals(rememberUpdatedState(animePlayback), sessionKey, applied)
    } else null
    val presetTier = QualityTier.entries.firstOrNull { it.name == editingPreset }
    val presetStyle = mangaStyles.firstOrNull { it.name == presetStyleName } ?: ImageStyle.MONOCHROME
    val modelDraft = when {
        presetTier == null -> draft
        anime -> draft.copy(tier = presetTier, modelId = draft.animePresetModels[presetTier])
        else -> draft.copy(tier = presetTier, style = presetStyle, modelId = draft.mangaPresetModels[presetTier]?.get(presetStyle))
    }
    fun selectModel(selection: EnhancementPolicy) {
        if (selection.scale !in enhancementOutputScales(content, selection, center.inventory.value)) {
            notice = "模型能力已更新，请重新选择模型与倍率。"
            return
        }
        val selectedModel = selection.modelId
        change(when {
            presetTier == null || selectedModel == null -> selection
            anime -> draft.copy(scale = selection.scale, animePresetModels = draft.animePresetModels + (presetTier to selectedModel))
            else -> draft.withMangaModel(presetTier, presetStyle, selectedModel).copy(
                preparation = draft.preparation + PreparationMode.IMMEDIATE)
        })
        editingPreset = null
        onPageChange(EnhancementPage.QUALITY)
    }
    val confirmedPolicy = sessionKey?.let { sessions[it] }?.takeIf { it.content == content }?.policy ?: saved.getValue(content)
    val frameSummary = if (compactPlayback) dashboardPlayback?.androidDashboardMotionStatus(confirmedPolicy, signals?.frames) else null
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!readerScopePinned && sessionKey != null &&
            (page.supportsScopeSelection || (compactPlayback || windowsPlaybackOverview) && page == EnhancementPage.STATUS))
            EnhancementScope(content, editSession.value, compactPlayer = compactPlayback || windowsPlaybackOverview, readerEditor = readerEditSession != null) {
                editSession.value = it; notice = null
            }
        else if (page in setOf(EnhancementPage.QUALITY_OPTIONS, EnhancementPage.FRAME_OPTIONS,
                EnhancementPage.MODELS, EnhancementPage.MODEL_DETAIL))
            EnhancementQuiet(if (activeKey != null) if (anime) "应用于这部番剧，换集和重开后保留" else "应用于这部漫画，切章和重开后保留"
                else "应用于${content.settingsLabel}默认设置")
        if (draft.tier == QualityTier.ORIGINAL &&
            page in setOf(EnhancementPage.MODELS, EnhancementPage.MODEL_DETAIL))
            EnhancementQuiet(if (anime) "画质增强当前关闭；选用模型后，可在画质页开启。"
                else "选用模型后开启增强，按模型支持的倍率处理。")
        val saving = rememberDelayedBusy(pending > 0)
        if (saving || saveError != null) {
            PreferenceOperationFeedback(saveError?.let { PreferenceNotice(it, PreferenceNoticeKind.ERROR) }
                ?: PreferenceNotice("正在保存设置", PreferenceNoticeKind.WORKING))
        }
        when (page) {
            EnhancementPage.QUALITY -> {
                if (sessionKey != null && !editSession.value && sessions[sessionKey]?.content == content) {
                    EnhancementQuiet(if (anime) "这部番剧有单独设置，更改默认值不会改变当前播放。"
                        else "整本漫画有单独设置，更改默认值不会改变当前画面。")
                }
                if (!anime && sessionKey != null) {
                    val actual = center.settings.policy(content, sessionKey)
                    ReaderQualityStatus(actual, readerState, readerDisplays, inventory, onCompare, onRetryTask,
                        onChanged = { notice = "当前任务已变化，请查看最新进度。" })
                    if (actual.tier != QualityTier.ORIGINAL && editSession.value &&
                        PreparationMode.IMMEDIATE !in actual.preparation && PreparationMode.SMART !in actual.preparation) {
                        MotionTextButton(onClick = {
                            change(draft.copy(preparation = draft.preparation + PreparationMode.SMART))
                        }, enabled = pending == 0, contentPadding = PaddingValues(horizontal = 0.dp)) {
                            Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("开启新页面增强")
                        }
                    }
                }
                if (compactPlayback) AndroidPlaybackEnhancementDashboard(draft, inventory,
                    pictureStatus = dashboardPlayback?.androidDashboardPictureStatus(signals?.picture),
                    motionStatus = frameSummary,
                    onPicture = { onPageChange(EnhancementPage.QUALITY_OPTIONS) },
                    onFrames = { onPageChange(EnhancementPage.FRAME) })
                if (windowsPlaybackOverview) WindowsPlaybackEnhancementOverview(draft, confirmedPolicy, dashboardPlayback, signals, inventory)
                if (anime && animePlayback != null && signals != null) {
                    if (!compactPlayback && !windowsPlaybackOverview) {
                        EnhancementSignalValue("当前画质", signals.picture, signals.picture.label)
                        if (signals.frames.enabled) EnhancementSignalValue("当前补帧", signals.frames, signals.frames.label, frames = true)
                    }
                    val effect = animePlayback.videoEnhancement
                    val protection = animePlayback.currentEnhancementProtection()?.takeIf { it.picture }
                    val reason = when {
                        !signals.picture.enabled || animePlayback.preEnhanced || signals.picture.showing -> null
                        effect.phase == AnimeVideoEnhancementPhase.FAILED ||
                            effect.phase == AnimeVideoEnhancementPhase.UNAVAILABLE -> effect.detail
                        signals.picture == EnhancementSignal.SUSPENDED -> protection?.description
                        effect.phase == AnimeVideoEnhancementPhase.OFF -> observed?.reason
                        else -> null
                    }
                    if (!reason.isNullOrBlank()) EnhancementQuiet(reason, error = effect.phase == AnimeVideoEnhancementPhase.FAILED)
                }
                if (!anime) MangaStart(center, draft, inventory, progress, pending == 0, ::change)
                if (anime && platformKind == PlatformKind.DESKTOP)
                    DesktopCombination(draft, inventory, progress, pending == 0, { center.installEngine(it) }, ::change)
                val mobileVideo = animePlayback?.takeIf { current ->
                    anime && platformKind == PlatformKind.ANDROID && activeKey != null && current.assetKey != null &&
                        activeKey == animeEnhancementSessionKey(current)
                }
                val combined: @Composable (AnimePlayerState) -> Unit = { current ->
                    AndroidCombinedPlayback(current, draft, inventory, progress, pending == 0, beforeCombined, signals,
                        onInstall = { center.installEngine(it) },
                        onApply = { choice ->
                            beforeCombined = draft
                            change(choice)
                        },
                        onRestore = { previous -> beforeCombined = null; change(previous) })
                }
                if (mobileVideo != null && !compactPlayback) {
                    combined(mobileVideo)
                    val mode = when {
                        !draft.realtimeEnhancementEnabled || draft.tier == QualityTier.ORIGINAL -> "原画"
                        draft.adaptiveVideoScale -> "自适应"
                        draft.modelId != null -> "自选模型"
                        else -> draft.tier.label
                    }
                    EnhancementDetailToggle(manualVideoSettings, { manualVideoSettings = !manualVideoSettings },
                        "手动调整画质 · $mode")
                }
                if (compactPlayback || mobileVideo == null || manualVideoSettings) EnhancementQuality(content, draft, inventory, ::change,
                    modelArrival = modelArrival, compactPlayer = compactPlayback,
                    onOpenModels = { editingPreset = null; onPageChange(EnhancementPage.MODELS) },
                    onOpenOptions = { onPageChange(EnhancementPage.QUALITY_OPTIONS) },
                    onEditPreset = {
                        editingPreset = it.name
                        presetStyleName = draft.style.takeUnless { style -> style == ImageStyle.AUTO }?.name
                            ?: ImageStyle.MONOCHROME.name
                        onPageChange(EnhancementPage.MODELS)
                    })
                if (compactPlayback && mobileVideo != null) {
                    EnhancementDetailToggle(combinedExpanded, { combinedExpanded = !combinedExpanded }, "组合方案 · 清晰 + 流畅")
                    if (combinedExpanded) combined(mobileVideo)
                }
                qualityFooter?.invoke()
                if (editSession.value && sessionKey != null && sessions[sessionKey]?.content == content)
                    AnimeEnhancementNavigation(Icons.Outlined.RestartAlt, "恢复跟随默认设置", onClick = {
                        beforeCombined = null
                        val currentRevision = ++revision
                        pending++
                        saveError = null
                        val receipt = center.resetSessionPolicy(sessionKey)
                        draft = center.settings.policy(content)
                        scope.launch {
                            try {
                                if (!receipt.await() && currentRevision == revision)
                                    saveError = "未能恢复默认设置，请重试。"
                            } catch (cancel: CancellationException) { throw cancel }
                            catch (error: Exception) { if (currentRevision == revision) saveError = error.message ?: "未能保存设置。" }
                            finally {
                                pending--
                                if (pending == 0) draft = center.settings.policy(content, activeKey)
                            }
                        }
                        notice = null
                    })
            }
            EnhancementPage.QUALITY_OPTIONS -> EnhancementQualityOptions(content, draft, inventory, ::change)
            EnhancementPage.FRAME -> {
                if (compactPlayback) EnhancementSignalValue("本番补帧", signals?.frames,
                    frameSummary ?: "暂无播放回执", frames = true)
                AnimeEnhancementFrames(draft, inventory, progress, ::change,
                    onInstallEngine = { center.installEngine(it) },
                    onOpenEngines = { onPageChange(EnhancementPage.FRAME_ENGINES) },
                    onOpenQuality = { onPageChange(EnhancementPage.FRAME_OPTIONS) }, compactPlayer = compactPlayback) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f)) { AnimeTextField(fpsDraft, { fpsDraft = it }, "自定义 FPS") }
                        MotionTextButton(onClick = {
                            val fps = fpsDraft.toIntOrNull()
                            val ceiling = if (platformKind == PlatformKind.ANDROID) 120 else 240
                            if (fps == null || fps <= 0) notice = "帧率须为大于零的整数。"
                            else if (draft.realtimeInterpolationEnabled && fps > ceiling)
                                notice = "实时补帧最高支持 $ceiling FPS。仅离线处理可关闭播放时补帧后保存。"
                            else change(draft.copy(customFps = fps))
                        }) { Text("保存") }
                    }
                }
                val framePlayback = if (compactPlayback || windowsPlaybackOverview) dashboardPlayback else animePlayback?.takeIf {
                    activeKey != null && it.assetKey != null && activeKey == animeEnhancementSessionKey(it)
                }
                framePlayback?.let { current ->
                    if (!compactPlayback) {
                        val currentPolicy = if (windowsPlaybackOverview) confirmedPolicy else center.settings.policy(content, activeKey)
                        val motion = current.realtimeMotion
                        EnhancementDivider()
                        Text("当前播放", style = MaterialTheme.typography.titleSmall)
                        EnhancementSignalValue("补帧状态", signals?.frames, when {
                            windowsPlaybackOverview -> current.windowsMotionReceipt(currentPolicy, signals?.frames)
                            !currentPolicy.realtimeInterpolationEnabled -> "已关闭"
                            currentPolicy.frameMode == FrameMode.ORIGINAL -> "原始帧率"
                            platformKind == PlatformKind.DESKTOP && signals != null && !signals.frames.showing &&
                                motion?.phase == AnimeVideoEnhancementPhase.ACTIVE ->
                                signals.frames.label
                            platformKind == PlatformKind.DESKTOP -> current.desktopMotionStatus()
                            else -> current.mobileMotionStatus(signals?.frames)
                        }, frames = true)
                    } else {
                        EnhancementDetailToggle(frameReadingsExpanded, { frameReadingsExpanded = !frameReadingsExpanded }, "补帧运行详情")
                    }
                    if (!compactPlayback || frameReadingsExpanded) AnimeFrameReadings(current)
                }
            }
            EnhancementPage.FRAME_OPTIONS -> EnhancementFrameOptions(draft, ::change)
            EnhancementPage.PREPARATION -> {
                val currentIssue = animePlayback?.takeIf { activeKey != null &&
                    activeKey == animeEnhancementSessionKey(it) }?.preparedVideoIssue
                EnhancementPreparation(content, draft, inventory, ::change, currentIssue, compactPlayer = compactPlayback)
                EnhancementDivider()
                Text("下载后", style = MaterialTheme.typography.titleSmall)
                if (activeKey == null) {
                    SettingsToggle("新下载完成后自动增强", draft.enhanceAfterDownload, Icons.Outlined.Download,
                        onCheckedChange = { change(draft.copy(enhanceAfterDownload = it)) })
                    EnhancementQuiet(when {
                        !draft.enhanceAfterDownload -> if (anime) "已下载的整集可在下载中心手动增强。"
                            else "已下载的整章可在下载中心手动增强。"
                        draft.tier == QualityTier.ORIGINAL && (!anime || draft.frameMode == FrameMode.ORIGINAL) ->
                            if (anime) "当前使用原画和原始帧率；先选择画质增强或补帧目标。"
                            else "当前使用原图；选择增强档位后才会自动处理新下载的整章。"
                        anime && draft.frameMode == FrameMode.AUTO -> "离线补帧需要 2× 或固定帧率；自动跟随屏幕用于实时播放。"
                        anime -> "之后下载完成的整集按默认画质和补帧设置处理；已有下载保持不变。"
                        else -> "之后下载完成的整章按默认画质设置处理；已有下载保持不变。"
                    })
                } else AnimeEnhancementNavigation(Icons.Outlined.Download, "新下载完成后自动增强",
                    if (saved.getValue(content).enhanceAfterDownload) "已开启 · 点此调整默认设置" else "已关闭 · 点此调整默认设置",
                    onClick = { editSession.value = false; notice = null })
                if (showContentRecords) {
                    EnhancementDivider()
                    AnimeEnhancementNavigation(Icons.Outlined.Layers, "增强任务",
                        if (activeTasks.isEmpty()) "查看处理记录" else "${activeTasks.size} 项未完成",
                        onClick = { onPageChange(EnhancementPage.TASKS) })
                    AnimeEnhancementNavigation(Icons.Outlined.Storage, "增强缓存",
                        cacheUsage?.let { "${enhancementBytes(it.completedBytes)} · ${it.entries} 份" } ?: "查看用量与清理",
                        onClick = { onPageChange(EnhancementPage.CACHE) })
                    if (sessionKey == null) AnimeEnhancementNavigation(Icons.Outlined.QueryStats, "性能记录",
                        "查看已保存的性能记录", onClick = { onPageChange(EnhancementPage.TRIALS) })
                } else if (!anime) {
                    EnhancementDivider()
                    AnimeEnhancementNavigation(Icons.Outlined.Storage, "缓存预算", "${draft.cacheMiB} MiB",
                        onClick = { onPageChange(EnhancementPage.CACHE) })
                }
            }
            EnhancementPage.STATUS -> {
                if (sessionKey == null) EnhancementDisplayControls(content)
                else {
                    val usage by center.resources.usage.collectAsStateWithLifecycle()
                    val count = visibleMetrics.getValue(content).size
                    AnimeEnhancementNavigation(Icons.Outlined.Visibility, "观看时显示",
                        if (count == 0) "增强读数已隐藏" else "已选 $count 项 · ${if (anime) "画面" else "阅读状态栏"}中直接显示",
                        onClick = { onPageChange(EnhancementPage.DISPLAY) })
                    EnhancementDivider()
                    EnhancementLiveStatus(content, observed, animePlayback, usage.resources, activeTasks.size,
                        onOpenTasks = { onPageChange(EnhancementPage.TASKS) }, showHeading = false,
                        animeScope = animeStatusScope, onAnimeScopeChange = { animeStatusScope = it },
                        readerState = readerState, inventory = inventory,
                        policy = sessions[sessionKey]?.takeIf { it.content == content }?.policy ?: saved.getValue(content))
                    if (showContentRecords) AnimeEnhancementNavigation(Icons.Outlined.QueryStats, "性能记录", "记录当前档位的实际表现",
                        onClick = { onPageChange(EnhancementPage.TRIALS) })
                }
            }
            EnhancementPage.DISPLAY -> EnhancementDisplayControls(content)
            EnhancementPage.MODELS -> EnhancementModelList(inventory, progress, content, modelDraft,
                onSelectModel = ::selectModel, onOpenModel = ::openModel,
                onUsePresets = {
                    change(when {
                        presetTier == null -> draft.copy(modelId = null)
                        anime -> draft.copy(animePresetModels = draft.animePresetModels - presetTier)
                        else -> draft.withMangaModel(presetTier, presetStyle, null)
                    })
                    editingPreset = null
                    onPageChange(EnhancementPage.QUALITY)
                },
                onOpenEngines = { onPageChange(EnhancementPage.ENGINES) },
                onImport = { onPageChange(EnhancementPage.IMPORT) }, onRefresh = { center.refreshInventory() },
                presetTier = presetTier, onStyle = { presetStyleName = it.name })
            EnhancementPage.MODEL_DETAIL -> EnhancementModelDetail(inventory, progress, content, modelKey,
                modelDraft, onSelectModel = ::selectModel,
                center = center, onOpenEngine = ::openEngine, mangaTier = !anime && presetTier != null)
            EnhancementPage.ENGINES, EnhancementPage.FRAME_ENGINES -> EnhancementEngineList(inventory, progress, content,
                frames = page == EnhancementPage.FRAME_ENGINES, onOpenEngine = ::openEngine,
                onImport = { onPageChange(EnhancementPage.IMPORT) }, onRefresh = { center.refreshInventory() })
            EnhancementPage.ENGINE_DETAIL -> EnhancementEngineDetail(inventory, progress, engineId,
                onInstall = { center.installEngine(it) }, onImport = { onPageChange(EnhancementPage.IMPORT) })
            EnhancementPage.IMPORT -> EnhancementModelImport(center, video = anime)
            EnhancementPage.CACHE -> {
                if (showContentRecords) {
                    EnhancementValue("增强结果", cacheUsage?.let { "${enhancementBytes(it.completedBytes)} · ${it.entries} 份" } ?: "—")
                    EnhancementValue("临时工作文件", cacheUsage?.let { enhancementBytes(it.temporaryBytes) } ?: "—")
                    EnhancementValue("模型文件", inventory.modelBytes.takeIf { inventory.engines.isNotEmpty() }
                        ?.let(::enhancementBytes) ?: "—")
                    if ((cacheUsage?.leasedEntries ?: 0) > 0) EnhancementQuiet("${cacheUsage?.leasedEntries} 份正在使用，清理时保留。")
                    if (cacheUsage == null) EnhancementQuiet("尚未取得缓存用量。")
                    EnhancementDivider()
                }
                if (anime) {
                    EnhancementValue("缓存预算", "跟随共享磁盘预算")
                    EnhancementQuiet("在设置 → 体验策略 → 缓存中调整。")
                } else {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f)) { AnimeTextField(cacheDraft, { cacheDraft = it }, "增强缓存 MiB") }
                        MotionTextButton(onClick = {
                            val size = cacheDraft.toIntOrNull()
                            if (size == null || size < 0) notice = "缓存预算须为非负整数。"
                            else change(draft.copy(cacheMiB = size))
                        }) { Text("保存") }
                    }
                    if (draft.cacheMiB == 0) EnhancementQuiet("当前页可即时增强。0 MiB 会关闭后续页和整章的增强缓存。")
                }
                if (showContentRecords) {
                    Spacer(Modifier.height(8.dp))
                    MotionOutlinedButton(onClick = {
                        if (!cacheBusy) {
                            cacheBusy = true
                            scope.launch {
                                try {
                                    val freed = withContext(NonCancellable) {
                                        EnhancedAssetCache.get(context).clear(content.directory) +
                                            if (anime) checkNotNull(videoPreparation) { "视频增强缓存尚未就绪，请重新打开设置" }.clear() else 0L
                                    }
                                    cacheUsage = readEnhancementUsage(context, content, videoPreparation)
                                    notice = "已释放 ${enhancementBytes(freed)}。"
                                } catch (cancel: CancellationException) { throw cancel }
                                catch (error: Exception) { notice = error.message ?: "清理未完成。" }
                                finally { cacheBusy = false }
                            }
                        }
                    }, enabled = !cacheBusy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Icon(Icons.Outlined.CleaningServices, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (cacheBusy) "正在清理" else "清理增强结果")
                    }
                    EnhancementQuiet("保留原始下载、模型和正在使用的结果。")
                }
            }
            EnhancementPage.TASKS -> {
                if (anime) EnhancementQuiet("全部番剧的增强任务，包含下载后的离线处理。")
                EnhancementTasks(scopedTasks, center, onRetryTask, onCancelTask,
                    readerState?.manuallyStoppedTaskIds.orEmpty())
            }
            EnhancementPage.TRIALS -> {
                val recording = telemetry.activeTrial?.sessionKey == sessionKey && sessionKey != null
                val canRecord = sessionKey != null && telemetry.activeTrial == null && (!anime ||
                    animePlayback?.let { it.isPlaying && !it.playbackSuppressed && !it.isBuffering } == true)
                MotionButton(onClick = {
                    if (sessionKey != null) try { center.startTrial(content, sessionKey) }
                    catch (error: Exception) { notice = error.message ?: "无法开始记录。" }
                }, enabled = canRecord, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(if (recording) "正在记录 · 15 秒" else "记录当前表现 · 15 秒")
                }
                EnhancementQuiet(if (sessionKey == null || anime && animePlayback?.isPlaying != true)
                    "打开实际内容后可记录性能；已有记录仍可查看。"
                    else "记录真实内容的短时表现，不代表长时间稳定性。")
                if (anime) {
                    if (onCompare != null) AnimeEnhancementNavigation(Icons.Outlined.Compare, "同帧原画 / 增强", onClick = onCompare)
                    else EnhancementQuiet("当前播放器尚不支持同帧画面对比。")
                }
                EnhancementDivider()
                EnhancementTrials(telemetry.trials.filter { it.content == content })
            }
        }
        notice?.let { EnhancementQuiet(it) }
        telemetry.persistenceErrors[content]?.let { EnhancementQuiet(it, error = true) }
    }
}

@Composable
private fun EnhancementTasks(
    tasks: List<EnhancementTask>,
    center: EnhancementCenter,
    onRetryTask: ((String) -> Boolean)?,
    onCancelTask: ((String) -> Boolean)?,
    manuallyStoppedTaskIds: Set<String>,
) {
    if (tasks.isEmpty()) { EnhancementQuiet("当前范围没有增强任务。"); return }
    var showFinished by remember { mutableStateOf(false) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var actionRevision by remember { mutableLongStateOf(0L) }
    val currentTasks by rememberUpdatedState(tasks)
    val scope = rememberCoroutineScope()
    fun isFinished(task: EnhancementTask) = task.phase == EnhancementTaskPhase.COMPLETED ||
        task.phase == EnhancementTaskPhase.CANCELLED && task.id !in manuallyStoppedTaskIds
    val finished = tasks.filter(::isFinished)
        .sortedByDescending { it.createdAtMillis }
    val current = tasks.filterNot(::isFinished)
        .sortedWith(compareBy<EnhancementTask> { it.phase in setOf(EnhancementTaskPhase.FAILED, EnhancementTaskPhase.CANCELLED) }
            .thenByDescending { it.createdAtMillis })
    actionError?.let { EnhancementQuiet(it, error = true) }
    if (current.isEmpty()) EnhancementQuiet("当前没有正在处理或等待恢复的增强任务。")
    val visibleTasks = current + if (showFinished) finished.take(30) else emptyList()
    visibleTasks.forEachIndexed { index, task ->
        if (showFinished && index == current.size) EnhancementDetailToggle(true, { showFinished = false },
            "已结束记录 · ${finished.size} 项")
        key(task.id) {
            EnhancementSection(task.title ?: task.content.label,
                if (task.phase == EnhancementTaskPhase.FAILED) Icons.Outlined.ErrorOutline else Icons.Outlined.Layers,
                task.readableStatus()) {
                task.output?.let { output -> EnhancementValue("已验证结果", "${output.width} × ${output.height} · ${enhancementBytes(output.bytes)}") }
                if (task.phase == EnhancementTaskPhase.RUNNING) task.progress?.detail?.let { EnhancementQuiet(it) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (task.phase == EnhancementTaskPhase.FAILED ||
                        task.phase == EnhancementTaskPhase.CANCELLED && task.id in manuallyStoppedTaskIds) MotionTextButton({
                        actionRevision++
                        actionError = null
                        if (VideoPreparationStore.isVideoTask(task)) {
                            if (center.videoPreparation.value?.retryTask(task) != true)
                                actionError = "原任务已过期，请从对应内容重新开始增强。"
                        } else if (onRetryTask != null) {
                            if (!onRetryTask(task.id)) actionError = "原任务已过期，请回到需要增强的页面后重新处理。"
                        } else if (center.scheduler.retry(task.id) == null)
                            actionError = "原任务已过期，请从对应内容重新开始增强。"
                    }) { Text("重试") }
                    if (task.phase == EnhancementTaskPhase.PAUSED) MotionTextButton({
                        actionRevision++
                        center.scheduler.resume(task.id)
                    }) { Text("继续") }
                    if (task.phase in setOf(EnhancementTaskPhase.QUEUED, EnhancementTaskPhase.WAITING, EnhancementTaskPhase.RUNNING))
                        MotionTextButton({
                            actionRevision++
                            center.scheduler.pause(task.id)
                        }) { Text("暂停") }
                    if (task.phase in setOf(EnhancementTaskPhase.QUEUED, EnhancementTaskPhase.WAITING,
                        EnhancementTaskPhase.RUNNING, EnhancementTaskPhase.PAUSED))
                        MotionTextButton({
                            val revision = ++actionRevision
                            actionError = null
                            if (VideoPreparationStore.isVideoTask(task)) {
                                val cancellation = center.videoPreparation.value?.cancelTask(task)
                                if (cancellation == null) actionError = "任务状态已变化，请查看当前处理状态。"
                                else scope.launch {
                                    fun report(error: String) {
                                        if (actionRevision == revision && currentTasks.any { live ->
                                                live.sameSubmission(task)
                                            }) actionError = error
                                    }
                                    try { cancellation.await()?.let(::report) }
                                    catch (cancel: CancellationException) { throw cancel }
                                    catch (error: Exception) { report(error.message ?: "取消未完成，请查看任务状态。") }
                                }
                            } else if (onCancelTask != null) {
                                if (!onCancelTask(task.id)) actionError = "任务状态已变化，请查看当前处理状态。"
                            } else center.scheduler.cancel(task.id)
                        }) { Text("取消") }
                }
            }
            EnhancementDivider()
        }
    }
    if (!showFinished && finished.isNotEmpty()) EnhancementDetailToggle(false, { showFinished = true },
        "已结束记录 · ${finished.size} 项")
}

@Composable
private fun EnhancementTrials(trials: List<EnhancementTrial>) {
    if (trials.isEmpty()) { EnhancementQuiet("尚无本机试用记录。请在阅读或播放时选择档位，开始一次性能试用。"); return }
    var expanded by remember { mutableStateOf<String?>(null) }
    EnhancementQuiet("各次内容、模型和时间可能不同；只有同条件结果适合直接比较。")
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("档位", Modifier.weight(.8f), style = MaterialTheme.typography.labelSmall)
        Text("实际输出", Modifier.weight(1.2f), style = MaterialTheme.typography.labelSmall)
        Text("GPU P95", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
        Text("丢帧", Modifier.weight(.6f), style = MaterialTheme.typography.labelSmall)
    }
    trials.sortedByDescending { it.startedAt }.forEach { trial ->
        MotionTextButton({ expanded = if (expanded == trial.id) null else trial.id },
            modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${trial.tier.label}\n${trial.scale}×", Modifier.weight(.8f), style = MaterialTheme.typography.bodySmall)
                Text(trial.outputLabel ?: "不可用", Modifier.weight(1.2f), style = MaterialTheme.typography.bodySmall)
                Text(trial.gpuP95Millis?.let { formatDecimal(it, 2) + " ms" } ?: "不可用",
                    Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                Text(trial.droppedFrames?.toString() ?: "—", Modifier.weight(.6f), style = MaterialTheme.typography.bodySmall)
            }
        }
        if (expanded == trial.id) Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            EnhancementQuiet(formatInstantMillis(trial.startedAt, "MM-dd HH:mm") + " · " + trial.confidence.label)
            EnhancementValue("处理样本", "${trial.samples} · ${formatDecimal(trial.durationMillis / 1000.0, 1)} 秒")
            EnhancementValue("整页处理 P95", trial.processingP95Millis?.let { formatDecimal(it, 1) + " ms" } ?: "不可用")
            EnhancementValue("实际呈现 / 丢帧", (trial.presentedFps?.let { formatDecimal(it, 1) + " FPS" } ?: "不可用") +
                " / " + (trial.droppedFrames?.toString() ?: "不可用"))
            EnhancementValue("热压力", thermalLabel(trial.thermalStart) + " → " + thermalLabel(trial.thermalEnd))
            trial.modelDigest?.let { EnhancementValue("模型摘要", it.take(16)) }
            trial.reason?.let { EnhancementQuiet(it) }
        }
        EnhancementDivider()
    }
}

internal fun thermalLabel(value: Int?): String = when (value) {
    0 -> "正常"
    1 -> "升高"
    2 -> "严重"
    3 -> "紧急"
    else -> "不可用"
}

private suspend fun readEnhancementUsage(context: PlatformContext, content: EnhancementContent,
    video: VideoPreparationStore?): EnhancedAssetUsage? {
    val image = EnhancedAssetCache.get(context).usage(content.directory)
    if (content != EnhancementContent.ANIME) return image
    val media = checkNotNull(video) { "视频增强缓存尚未就绪" }.usage()
    return EnhancedAssetUsage(image.completedBytes + media.completedBytes,
        image.temporaryBytes + media.temporaryBytes, image.entries + media.entries, image.leasedEntries + media.leasedEntries)
}

@Composable
private fun ReaderQualityStatus(
    policy: EnhancementPolicy, state: ReaderEnhancementState?, displays: ReaderEnhancementDisplays?,
    inventory: EngineInventory,
    onCompare: (() -> Unit)?, onRetry: ((String) -> Boolean)?, onChanged: () -> Unit,
) {
    val enabled = policy.tier != QualityTier.ORIGINAL
    val signal = when {
        !enabled -> EnhancementSignal.OFF
        state != null -> displays?.signal(state)
        else -> null
    }
    val task = state?.currentTask?.takeIf { enabled }
    val failure = task?.takeIf { it.phase == EnhancementTaskPhase.FAILED }
    val stopped = task?.takeIf { it.id in state?.manuallyStoppedTaskIds.orEmpty() }
    val page = state?.let { it.assets[it.currentPage] }
    val single = state != null && (state.visiblePages.isEmpty() ||
        (state.visiblePages.size == 1 && state.currentPage in state.visiblePages))
    val status = when {
        !enabled -> "原图 · 增强已关闭"
        signal == EnhancementSignal.SHOWN && single && page != null -> "正在显示 · ${page.appliedEnhancementLabel}"
        signal == EnhancementSignal.UNCHANGED -> "像素未变化 · 保留原图"
        signal != null && (signal.showing || signal == EnhancementSignal.ORIGINAL ||
            signal == EnhancementSignal.READY) -> signal.label
        state?.currentEnhanced == true -> "增强已备，等待显示"
        failure != null || state?.currentFailure != null -> "增强未完成 · 原图可读"
        stopped != null -> "增强已停止 · 原图可读"
        task?.phase == EnhancementTaskPhase.RUNNING -> "${task.title ?: "当前页"} · 正在增强"
        task?.phase == EnhancementTaskPhase.WAITING || task?.phase == EnhancementTaskPhase.PAUSED -> "暂缓处理 · 原图可读"
        task?.phase == EnhancementTaskPhase.QUEUED -> "等待处理 · 原图可读"
        !state?.detail.isNullOrBlank() -> state?.detail.orEmpty()
        else -> "原图可读 · 等待增强"
    }
    EnhancementSignalValue("当前画面", signal, status)
    if (!enabled) return
    if (onCompare != null && page != null && !page.originalUnchanged && state != null) {
        val scale = page.identity.scale
        val timing = if (page.cacheHit) "缓存" else "${page.elapsedMillis} ms"
        val model = inventory.models.firstOrNull {
            it.id == page.identity.modelId && it.sha256 == page.identity.modelDigest
        }?.title
        val dimensions = if (scale == 1) "${page.width} × ${page.height} · 原尺寸"
            else "${page.width / scale} × ${page.height / scale} → ${page.width} × ${page.height}"
        AnimeEnhancementNavigation(Icons.Outlined.Compare,
            if (single) "对比原图与增强图" else "对比第 ${state.currentPage + 1} 页 · ${page.appliedEnhancementLabel}",
            listOfNotNull(model, dimensions, timing).joinToString(" · "), onClick = onCompare)
    }
    val retry = failure ?: stopped
    if (retry != null || state?.currentFailure != null) {
        (state?.currentFailure ?: state?.detail ?: task?.reason ?: task?.progress?.detail)
            ?.takeIf { it.isNotBlank() }?.let { EnhancementQuiet(it, error = stopped == null) }
        if (retry != null && onRetry != null) MotionTextButton(onClick = {
            if (!onRetry(retry.id)) onChanged()
        }, contentPadding = PaddingValues(horizontal = 0.dp)) {
            Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("重试${retry.title ?: "当前页"}增强")
        }
    }
}

@Composable
private fun EnhancementSignalValue(name: String, signal: EnhancementSignal?, value: String, frames: Boolean = false) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (signal != null) EnhancementReceipt(signal, frames = frames)
        Box(Modifier.weight(1f)) { EnhancementValue(name, value) }
    }
}

@Composable
private fun AnimeFrameReadings(current: AnimePlayerState) {
    val motion = current.realtimeMotion
    val flowing = current.isPlaying && !current.isBuffering && !current.playbackSuppressed &&
        current.hasVideoTracks != false && current.firstFrameRendered != false
    motion?.detail?.takeIf { detail ->
        detail.isNotBlank() && (platformKind != PlatformKind.DESKTOP || motion.phase != AnimeVideoEnhancementPhase.ACTIVE)
    }?.let { EnhancementQuiet(it, error = motion.phase == AnimeVideoEnhancementPhase.FAILED) }
    motion?.let { state ->
        state.outputInterpolatedFrames?.takeIf { it >= 0L }?.let { output ->
            EnhancementValue("插值帧 · 累计", "已生成 ${state.synthesizedFrames} / 视频输出 $output")
        }
    }
    if (motion?.inputWidth != null && motion.inputHeight != null) {
        EnhancementValue("补帧输入", "${motion.inputWidth} × ${motion.inputHeight}")
        current.currentPictureSubmission()?.dimensions?.let { EnhancementValue("画质提交尺寸", it) }
        if (platformKind == PlatformKind.ANDROID) EnhancementQuiet(ANDROID_COMBINED_MOTION_HELP)
    }
    motion?.targetFps?.takeIf { it.isFinite() && it > 0.0 }?.let {
        EnhancementValue("补帧目标", formatDecimal(it, 1) + " FPS")
    }
    current.frameMetrics?.outputFps?.takeIf { flowing && it.isFinite() && it >= 0.0 }?.let {
        EnhancementValue("实时输出帧率", formatDecimal(it, 1) + " FPS")
    }
}

private fun AnimePlayerState.androidDashboardPictureStatus(signal: EnhancementSignal?): String = when {
    preEnhanced -> "播放离线增强版"
    hasVideoTracks == false -> "无视频轨道"
    videoEnhancement.renderedOriginalFallback -> "已恢复原画"
    else -> when (signal) {
        EnhancementSignal.OFF -> "原画"
        EnhancementSignal.WAITING -> "等待增强帧"
        EnhancementSignal.SUSPENDED -> "保护中"
        EnhancementSignal.INACTIVE -> "当前未运行"
        EnhancementSignal.PAUSED -> "暂停测量"
        EnhancementSignal.SUBMITTED -> "已提交增强帧"
        else -> signal?.label ?: "暂无播放回执"
    }
}

private fun AnimePlayerState.androidDashboardMotionStatus(confirmed: EnhancementPolicy, signal: EnhancementSignal?): String = when {
    preEnhanced -> "播放离线增强版"
    hasVideoTracks == false -> "无视频轨道"
    !confirmed.realtimeInterpolationEnabled || confirmed.frameMode == FrameMode.ORIGINAL -> "原始帧率"
    else -> mobileMotionStatus(signal)
}

private fun AnimePlayerState.mobileMotionStatus(signal: EnhancementSignal?): String {
    val motion = realtimeMotion
    val flowing = isPlaying && !isBuffering && !playbackSuppressed && hasVideoTracks != false && firstFrameRendered != false
    return when {
        currentEnhancementProtection()?.motion == true -> "保护中，使用原帧率"
        motion?.phase == AnimeVideoEnhancementPhase.FAILED -> "未成功"
        motion?.phase == AnimeVideoEnhancementPhase.UNAVAILABLE -> "使用原帧率"
        motion?.phase == AnimeVideoEnhancementPhase.WAITING -> "正在准备"
        motion?.phase == AnimeVideoEnhancementPhase.CONFIGURED -> "已配置，等待输出"
        motion?.phase == AnimeVideoEnhancementPhase.ACTIVE && !flowing -> "已接通，等待播放"
        motion?.phase == AnimeVideoEnhancementPhase.ACTIVE && signal?.showing == true -> "已有补帧输出"
        motion?.phase == AnimeVideoEnhancementPhase.ACTIVE && (motion.graphFps ?: 0.0) > 0.0 &&
            (motion.synthesizedFrames == 0L || motion.generationFps == 0.0) -> "保留原帧"
        motion?.phase == AnimeVideoEnhancementPhase.ACTIVE && motion.synthesizedFrames > 0L &&
            motion.outputInterpolatedFrames != null -> "已生成，等待视频输出"
        motion?.phase == AnimeVideoEnhancementPhase.ACTIVE && motion.synthesizedFrames > 0L -> "已生成插值帧"
        else -> "尚无运行回执"
    }
}

/** This action changes only the active title. Installing a component never silently changes the policy. */
@Composable
private fun AndroidCombinedPlayback(
    playback: AnimePlayerState,
    policy: EnhancementPolicy,
    inventory: EngineInventory,
    progress: Map<String, EngineProgress>,
    canSave: Boolean,
    previous: EnhancementPolicy?,
    signals: AnimeEnhancementSignals?,
    onInstall: (String) -> Unit,
    onApply: (EnhancementPolicy) -> Unit,
    onRestore: (EnhancementPolicy) -> Unit,
) {
    val width = playback.videoWidth
    val height = playback.videoHeight
    val limitation = when {
        playback.preEnhanced -> "正在播放离线增强版。切回原片可使用实时增强。"
        playback.hasVideoTracks == false -> "当前没有视频轨道"
        playback.videoEnhancement.renderedOriginalFallback -> "本次已恢复原画，重新打开视频后可再试。"
        width == null || height == null || width <= 0 || height <= 0 -> "等待片源尺寸，视频可继续播放"
        maxOf(width, height) > 1920 || width.toLong() * height > 1920L * 1080 -> "片源超过 1080p，换成较低清晰度可开启实时补帧。"
        (playback.sourceFps ?: 0.0) > 60.5 -> "片源超过 60 FPS，保留原帧率。"
        else -> null
    }
    if (limitation != null) {
        EnhancementQuiet(limitation)
        return
    }
    val engine = inventory.engines.firstOrNull { it.id == EnhancementEngineIds.ANDROID_RIFE_VULKAN } ?: return
    if (inventory.realtimePlaybackFrameModel(FrameQuality.BALANCED) == null) {
        EnhancementQuiet(engine.detail)
        if (engine.canInstall) EnhancementEngineInstall(engine, progress[engine.id], "准备实时补帧组件") {
            onInstall(engine.id)
        }
        return
    }
    val choice = remember(policy) {
        policy.copy(
            tier = QualityTier.LIGHT, scale = 2, adaptiveVideoScale = true,
            modelId = EnhancementEngineIds.ANIME4K_SMALL.takeIf { QualityTier.LIGHT in policy.animePresetModels },
            frameMode = FrameMode.AUTO, frameQuality = FrameQuality.BALANCED, detectScenes = true,
            realtimeEnhancementEnabled = true, realtimeInterpolationEnabled = true,
            preparation = policy.preparation + PreparationMode.IMMEDIATE,
        )
    }
    val scales = remember(choice, inventory) { enhancementOutputScales(EnhancementContent.ANIME, choice, inventory) }
    if (choice.scale !in scales || 1 !in scales) return
    if (policy == choice) {
        Text(if (canSave) "清晰 + 流畅 · 已选择" else "清晰 + 流畅 · 正在保存", style = MaterialTheme.typography.titleSmall)
        if (signals?.picture?.showing == true && playback.currentPictureSubmission()?.dimensions != null &&
            playback.videoEnhancement.outputWidth == playback.videoEnhancement.inputWidth) {
            EnhancementQuiet("当前按原尺寸修复，优先保持播放流畅。")
        }
        playback.realtimeMotion?.takeIf { it.phase == AnimeVideoEnhancementPhase.UNAVAILABLE ||
            it.phase == AnimeVideoEnhancementPhase.FAILED }?.let { EnhancementQuiet(it.detail) }
        MotionTextButton(onClick = {
            onRestore(previous ?: policy.copy(tier = QualityTier.ORIGINAL, modelId = null, frameMode = FrameMode.ORIGINAL,
                adaptiveVideoScale = false,
                realtimeEnhancementEnabled = false, realtimeInterpolationEnabled = false))
        }, enabled = canSave) { Text(if (previous == null) "恢复原画和原帧率" else "撤销组合设置") }
    } else {
        MotionButton(onClick = { onApply(choice) }, enabled = canSave, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("清晰 + 流畅")
        }
        EnhancementQuiet("本番自动补帧。Anime4K S/S + RIFE 4.6。720p 及以下尝试放大 2×，更高清或持续掉帧时改为原尺寸修复。")
    }
    EnhancementDivider()
}

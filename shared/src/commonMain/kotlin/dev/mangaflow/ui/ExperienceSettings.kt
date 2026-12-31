package dev.mangaflow.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import dev.mangaflow.ui.motion.rememberTabLabelPixels
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.MangaApplicationServices
import dev.mangaflow.anime.AnimePlaybackSettings
import dev.mangaflow.enhancement.EnhancementCenter
import dev.mangaflow.enhancement.EnhancementContent
import dev.mangaflow.enhancement.EnhancementPolicy
import dev.mangaflow.enhancement.FrameMode
import dev.mangaflow.enhancement.QualityTier
import dev.mangaflow.enhancement.ui.EnhancementNavigation
import dev.mangaflow.enhancement.ui.EnhancementSettingsContent
import dev.mangaflow.enhancement.ui.enhancementPrimaryPages
import dev.mangaflow.enhancement.ui.titleFor
import dev.mangaflow.experience.*
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionSlider
import dev.mangaflow.ui.motion.MotionDialog
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.MotionSwap
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionBackHandler
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.rememberDelayedBusy
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal enum class ExperienceSettingsStart { OVERVIEW, DOWNLOAD_PARALLELISM }

private enum class ExperienceWorkspace { OVERVIEW, TUNING, RESOURCES }
private enum class ExperienceSaveIndicator { QUIET, SAVING, SAVED }
private const val INVALID_EXPERIENCE_VALUE = "请修正当前数值，或取消该项编辑"

/** One retained workspace saves each accepted edit, with a single serialized latest-value writer. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun ExperienceSettingsDialog(visible: Boolean, backdrop: HazeState?, onDismiss: () -> Unit,
    onOpenStorage: (() -> Unit)? = null, onOpenNetwork: (() -> Unit)? = null,
    onOpenSourceChecks: (() -> Unit)? = null, onClosed: (() -> Unit)? = null,
    start: ExperienceSettingsStart = ExperienceSettingsStart.OVERVIEW) {
    if (platformKind == PlatformKind.DESKTOP && onClosed == null && !retainAfterFirstOpen(visible)) return
    val context = LocalMangaContext.current
    val store = remember(context) { ExperiencePolicyStore.get(context) }
    val savedBudget by store.state.collectAsStateWithLifecycle()
    val savedCustom by store.overrides.collectAsStateWithLifecycle()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    var applying by remember { mutableStateOf(false) }
    var savedAt by remember { mutableStateOf<Long?>(null) }
    var showSaveReceipt by remember { mutableStateOf(false) }
    val applyScope = rememberCoroutineScope()
    val latestVisible by rememberUpdatedState(visible)
    var hostAlive by remember { mutableStateOf(true) }
    DisposableEffect(Unit) { onDispose { hostAlive = false } }
    val active = visible && lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    val desktop = platformKind == PlatformKind.DESKTOP
    var baseline by remember(store) { mutableStateOf(store.overrides.value) }
    var baselineMode by remember(store) { mutableStateOf(store.state.value.mode) }
    var draft by remember(store) { mutableStateOf(store.overrides.value) }
    var draftMode by remember(store) { mutableStateOf(store.state.value.mode) }
    val fromDownloads = start == ExperienceSettingsStart.DOWNLOAD_PARALLELISM
    val initialWorkspace = if (fromDownloads) ExperienceWorkspace.TUNING else ExperienceWorkspace.OVERVIEW
    val initialCategory = if (fromDownloads) "parallel" else "reading"
    var workspace by rememberSaveable { mutableStateOf(initialWorkspace) }
    var report by rememberSaveable { mutableStateOf("device") }
    var expanded by rememberSaveable { mutableStateOf(initialCategory) }
    var showLegend by rememberSaveable { mutableStateOf(false) }
    var pendingExit by remember { mutableStateOf<String?>(null) }
    var handoff by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    val editor = remember { ExperienceEditor() }
    val dirty = draft != baseline || draftMode != baselineMode || editor.pending
    val conflict = !applying && (store.overrides.value != baseline || store.state.value.mode != baselineMode)
    val preview = remember(draft, draftMode, savedBudget) { store.previewBudget(draft, draftMode) }
    val overviewScroll = rememberScrollState()
    val optionScroll = rememberScrollState()
    val detailScroll = if (workspace == ExperienceWorkspace.OVERVIEW) overviewScroll else optionScroll
    val navigationScroll = rememberScrollState()
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    val statusColors = mangaStatusColors()
    fun reload() {
        baseline = store.overrides.value
        baselineMode = store.state.value.mode
        draft = baseline
        draftMode = baselineMode
        notice = null
        pendingExit = null
        editor.clear()
        focus.clearFocus(force = true)
    }
    fun settleEditor(): Boolean {
        if (editor.pending && editor.accept?.invoke() != true) {
            notice = INVALID_EXPERIENCE_VALUE
            return false
        }
        editor.clear()
        return true
    }
    fun finishExit(destination: String?) {
        handoff = destination?.takeIf { it != "close" }
        pendingExit = null
        focus.clearFocus(force = true)
        onDismiss()
    }
    fun saveChanges() {
        if (applying || (draft == baseline && draftMode == baselineMode)) return
        if (store.overrides.value != baseline || store.state.value.mode != baselineMode) {
            notice = "设置已在其他入口改变，请重新载入"
            return
        }
        notice = null
        savedAt = null
        applying = true
        applyScope.launch(start = CoroutineStart.UNDISPATCHED) {
            // Accepted slider steps survive a host/navigation disposal while disk IO is in flight.
            withContext(NonCancellable) {
                try {
                    // Dragging can produce newer values while persistence is suspended. Keep only
                    // the newest complete configuration and never launch competing disk writes.
                    while (draft != baseline || draftMode != baselineMode) {
                        val candidate = draft
                        val candidateMode = draftMode
                        val saved = store.applyConfiguration(candidateMode, candidate,
                            expectedMode = baselineMode, expectedOverrides = baseline)
                        if (!saved) {
                            notice = "设置已在其他入口改变，请重新载入"
                            return@withContext
                        }
                        baseline = candidate
                        baselineMode = candidateMode
                    }
                    if (hostAlive && latestVisible) {
                        savedAt = monotonicTimeMillis()
                        pendingExit?.let(::finishExit)
                    }
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { notice = "设置未保存，请重试" }
                finally { applying = false }
            }
        }
    }
    fun change(value: ExperienceOverrides) {
        draft = value
        saveChanges()
    }
    fun changeMode(value: ExperienceMode) {
        draftMode = value
        saveChanges()
    }
    fun requestExit(destination: String = "close") {
        if (!active || !settleEditor()) return
        focus.clearFocus(force = true)
        if (applying || draft != baseline || draftMode != baselineMode) {
            pendingExit = destination
            saveChanges()
        } else finishExit(destination)
    }
    fun selectWorkspace(next: ExperienceWorkspace) {
        if (!active || pendingExit != null || !settleEditor()) return
        focus.clearFocus(force = true)
        workspace = next
    }
    fun openReport(section: String) {
        if (!active || pendingExit != null || !settleEditor()) return
        focus.clearFocus(force = true)
        report = section
        workspace = ExperienceWorkspace.RESOURCES
    }
    fun selectCategory(category: String) {
        if (!active || pendingExit != null || !settleEditor()) return
        focus.clearFocus(force = true)
        workspace = ExperienceWorkspace.TUNING
        expanded = category
    }
    LaunchedEffect(visible) {
        if (visible) {
            // A host can hide/reopen this retained dialog without taking our close path.
            // Do not replace newer accepted edits while their writer is still draining.
            pendingExit = null
            if (!applying && !dirty) reload()
            workspace = initialWorkspace
            expanded = initialCategory
            showLegend = false
            overviewScroll.scrollTo(0)
            if (fromDownloads) optionScroll.scrollTo(0)
        }
    }
    LaunchedEffect(savedCustom, savedBudget.mode) {
        if (visible && !applying && !dirty && editor.field == null) reload()
    }
    LaunchedEffect(workspace, expanded, report) {
        if (workspace != ExperienceWorkspace.OVERVIEW) optionScroll.scrollTo(0)
    }
    LaunchedEffect(editor.field) { if (editor.field == null && notice == INVALID_EXPERIENCE_VALUE) notice = null }
    LaunchedEffect(savedAt, visible) {
        showSaveReceipt = false
        if (!visible) savedAt = null
        else if (savedAt != null) {
            // Coalesce a slider drag into one confirmation after the last accepted write.
            delay(MangaMotion.Quick.toLong())
            showSaveReceipt = true
            delay(1_100L)
            showSaveReceipt = false
        }
    }
    val hostWindow = LocalMangaWindow.current
    val compactPortrait = platformKind == PlatformKind.ANDROID &&
        hostWindow.width < 600.dp && hostWindow.height > hostWindow.width
    MotionDialog(visible, onDismissRequest = {
        if (pendingExit != null) pendingExit = null
        else requestExit()
    }, properties = DialogProperties(usePlatformDefaultWidth = false),
        maximumWidth = 1040.dp * hostWindow.fontScale,
        onClosed = {
            val destination = handoff
            handoff = null
            when (destination) {
                "storage" -> onOpenStorage?.invoke()
                "network" -> onOpenNetwork?.invoke()
                "source-checks" -> onOpenSourceChecks?.invoke()
            }
            onClosed?.invoke()
        }) {
        val window = LocalMangaWindow.current
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = if (window.width < 600.dp) 0.dp else 12.dp),
            contentAlignment = Alignment.Center) {
            // Use the host's actual safe/IME constraints, not a 560dp dialog in a tall reader.
            val wide = maxWidth - 32.dp >= 840.dp * window.fontScale
            val shownCategory = when (workspace) {
                ExperienceWorkspace.OVERVIEW -> "overview"
                ExperienceWorkspace.TUNING -> expanded
                ExperienceWorkspace.RESOURCES -> "report-$report"
            }
            val interactive = active && pendingExit == null
            val motion = LocalMotionEnabled.current
            val saving = rememberDelayedBusy(applying)
            val saveIndicator = when {
                saving -> ExperienceSaveIndicator.SAVING
                !applying && !dirty && !conflict && notice == null && showSaveReceipt -> ExperienceSaveIndicator.SAVED
                else -> ExperienceSaveIndicator.QUIET
            }
            val arrival = remember { Animatable(1f) }
            var previousCategory by remember { mutableStateOf(shownCategory) }
            LaunchedEffect(shownCategory, motion, visible) {
                val changed = previousCategory != shownCategory
                previousCategory = shownCategory
                if (changed && motion && visible) {
                    arrival.snapTo(0f)
                    arrival.animateTo(1f, tween(MangaMotion.Content, easing = MangaMotion.EnterEasing))
                } else arrival.snapTo(1f)
            }
            LaunchedEffect(wide) { focus.clearFocus(force = true) }
            // Spend only spare width on the gutter: keep the normal 16dp padding on both sides
            // and room for the tab labels before taking width away from the text at larger sizes.
            val sparePortraitWidth = maxWidth - 32.dp - 256.dp * window.fontScale.coerceAtLeast(1f)
            val portraitGutter = when {
                !compactPortrait -> 0.dp
                sparePortraitWidth >= 24.dp -> 12.dp
                sparePortraitWidth >= 16.dp -> 8.dp
                sparePortraitWidth >= 8.dp -> 4.dp
                else -> 0.dp
            }
            val panelWidth = if (wide) maxWidth else minOf(maxWidth - portraitGutter * 2, 640.dp * window.fontScale)
            val maximumHeight = minOf(maxHeight, window.height * .96f, if (wide) 780.dp else window.height)
                .coerceAtLeast(1.dp)
            val radius = if (window.width < 600.dp) 16.dp else 22.dp
            val panel: @Composable () -> Unit = {
                Column(Modifier.fillMaxWidth().height(maximumHeight)
                    .padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                        PreferenceHeading("体验策略", Modifier.weight(1f))
                        if (desktop && wide && (applying || editor.pending || savedAt != null)) {
                            val stateLabel = when {
                                conflict || notice != null -> "有修改待确认"
                                applying -> "正在保存"
                                editor.pending -> "输入待确认"
                                else -> "修改已保存"
                            }
                            Text(stateLabel, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                        }
                        // A stable header slot replaces the permanently empty bottom action row.
                        MotionSwap(saveIndicator, Modifier.size(24.dp)) { indicator ->
                            when (indicator) {
                                ExperienceSaveIndicator.SAVING -> MotionBusyIndicator(Modifier.size(16.dp).semantics {
                                    contentDescription = "正在保存设置"
                                }, strokeWidth = 1.5.dp)
                                ExperienceSaveIndicator.SAVED -> Icon(Icons.Outlined.Check, "设置已保存",
                                    Modifier.size(18.dp), tint = statusColors.success)
                                ExperienceSaveIndicator.QUIET -> Spacer(Modifier.size(18.dp))
                            }
                        }
                        MotionIconButton(onClick = { showLegend = !showLegend }, enabled = interactive,
                            modifier = Modifier.size(44.dp), tooltip = "图标与数值说明") {
                            Icon(Icons.Outlined.Info, "图标与数值说明", Modifier.size(20.dp),
                                tint = if (showLegend) colors.primary else colors.onSurfaceVariant)
                        }
                        if (onOpenStorage != null) MotionIconButton(onClick = { requestExit("storage") }, enabled = active,
                            modifier = Modifier.size(44.dp), tooltip = "管理与清理缓存") {
                            Icon(Icons.Outlined.CleaningServices, "管理与清理缓存", Modifier.size(20.dp))
                        }
                        MotionIconButton(onClick = { requestExit() }, enabled = active,
                            modifier = Modifier.size(44.dp), tooltip = "关闭体验策略") {
                            Icon(Icons.Outlined.Close, "关闭体验策略", Modifier.size(20.dp))
                        }
                    }
                    val destinations = listOf(
                        Triple(ExperienceWorkspace.OVERVIEW, "概览", Icons.Outlined.Dashboard),
                        Triple(ExperienceWorkspace.TUNING, "配置", Icons.Outlined.Tune)) +
                        if (desktop || platformKind == PlatformKind.ANDROID)
                            listOf(Triple(ExperienceWorkspace.RESOURCES, "资源", Icons.Outlined.Memory)) else emptyList()
                    ExperienceIconChoices(destinations,
                        workspace, enabled = interactive, selectedLabel = true, navigation = true, onSelected = ::selectWorkspace)
                    Spacer(Modifier.height(8.dp))
                    if (!wide && workspace == ExperienceWorkspace.TUNING)
                        ExperienceCategoryNavigation(expanded, draft, interactive) { selectCategory(it) }
                    if (workspace == ExperienceWorkspace.RESOURCES) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                ExperienceIconChoices(listOf(Triple("device", "设备", Icons.Outlined.Devices),
                                    Triple("forecast", "预算", Icons.Outlined.Calculate),
                                    Triple("cache", "缓存", Icons.Outlined.Storage)),
                                    report, enabled = interactive, selectedLabel = true, onSelected = ::openReport)
                            }
                            MotionIconButton(onClick = store::refreshResources, enabled = interactive, tooltip = "刷新资源采样",
                                modifier = Modifier.size(44.dp)) { Icon(Icons.Outlined.Refresh, "刷新资源采样", Modifier.size(18.dp)) }
                        }
                    }
                    Row(Modifier.weight(1f).fillMaxWidth().padding(top = if (compactPortrait) 8.dp else 6.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(if (wide) 24.dp else 0.dp)) {
                        if (wide && workspace == ExperienceWorkspace.TUNING) Column(
                            Modifier.width(176.dp * window.fontScale).fillMaxHeight().verticalScroll(navigationScroll)) {
                            ExperienceCategoryNavigation(expanded, draft, interactive, vertical = true) { selectCategory(it) }
                        }
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                        Column(Modifier.fillMaxSize().then(if (desktop) Modifier.padding(end = 12.dp) else Modifier).graphicsLayer {
                            alpha = .76f + .24f * arrival.value
                            translationY = 7.dp.toPx() * (1f - arrival.value)
                        }.verticalScroll(detailScroll)) {
                            ExperienceReveal(showLegend) { ExperienceNavigationLegend() }
                            val resources: @Composable () -> Unit = {
                                val usage by store.usage.collectAsStateWithLifecycle()
                                ExperienceResourceOverview(usage, savedBudget, preview,
                                    draft != baseline || draftMode != baselineMode, interactive, editor.pending,
                                    onOpen = ::openReport)
                            }
                            if (workspace == ExperienceWorkspace.OVERVIEW) {
                                ExperienceOverview(preview, savedBudget, draft, savedCustom, interactive,
                                    applying = applying, backdrop = backdrop, compactPortrait = compactPortrait,
                                    resourceSummary = if (desktop) resources else null,
                                    onMode = { mode ->
                                        if (interactive && settleEditor()) {
                                            changeMode(mode)
                                            focus.clearFocus(force = true)
                                        }
                                    }, onCategory = { selectCategory(it) })
                            }
                            if (workspace == ExperienceWorkspace.RESOURCES) {
                                val usage by store.usage.collectAsStateWithLifecycle()
                                val draftBudget = draft != baseline || draftMode != baselineMode
                                LaunchedEffect(active) { if (active) store.refreshResources() }
                                ExperienceResourceReport(report, usage, savedBudget, preview, draftBudget, interactive,
                                    onConfigure = ::selectCategory)
                            } else if (workspace == ExperienceWorkspace.TUNING) when (shownCategory) {
                                "manga-enhancement", "anime-enhancement" -> ExperienceEnhancementSettings(
                                    if (shownCategory == "anime-enhancement") EnhancementContent.ANIME else EnhancementContent.MANGA,
                                    interactive)
                                "playback" -> ExperiencePlaybackSettings(interactive, editor)
                                else -> ExperienceSettings(interactive, shownCategory,
                                    store, preview, savedBudget, editor, draft, ::change,
                                    currentDraft = { draft },
                                    mode = draftMode,
                                    onOpenNetwork = onOpenNetwork?.let { { requestExit("network") } },
                                    onOpenSourceChecks = onOpenSourceChecks?.let { { requestExit("source-checks") } },
                                    downloadControlsFirst = fromDownloads)
                            }
                        }
                        if (desktop) DesktopVerticalScrollbar(detailScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                        }
                    }
                    // Successful saves do not resize the body. Only actionable failures get a footer.
                    if (notice != null || conflict) {
                        Text(notice ?: "设置已在其他入口改变，请重新载入",
                            Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (conflict) statusColors.waiting else statusColors.error)
                        FlowRow(Modifier.fillMaxWidth().heightIn(min = 44.dp), horizontalArrangement = Arrangement.End) {
                            if (!applying) {
                                if (desktop && notice == INVALID_EXPERIENCE_VALUE) {
                                    MotionTextButton(onClick = {
                                        editor.clear()
                                        focus.clearFocus(force = true)
                                        notice = null
                                    }) { Text("取消本项输入") }
                                }
                                if (pendingExit != null) MotionTextButton(onClick = {
                                    val destination = pendingExit
                                    reload()
                                    finishExit(destination)
                                }) { Text("放弃未保存修改") }
                                MotionTextButton(onClick = {
                                    if (conflict) reload() else if (settleEditor()) saveChanges()
                                }) { Text(if (conflict) "重新载入" else if (notice == INVALID_EXPERIENCE_VALUE) "确认数值" else "重试保存") }
                            }
                        }
                    }
                }
            }
            Box(Modifier.width(panelWidth)) {
                FloatingPanel(Modifier.fillMaxWidth(), backdrop,
                    surfaceColor = if (backdrop == null) colors.surfaceContainerLow else colors.surface,
                    cornerRadius = radius, content = panel)
            }
        }
    }
}

/** The left column owns mode selection. Every shortcut describes the last applied budget. */
@Composable
private fun ExperienceOverview(preview: ExperienceBudget, applied: ExperienceBudget, custom: ExperienceOverrides,
    saved: ExperienceOverrides, enabled: Boolean, applying: Boolean, backdrop: HazeState?, compactPortrait: Boolean,
    resourceSummary: (@Composable () -> Unit)?, onMode: (ExperienceMode) -> Unit, onCategory: (String) -> Unit) {
    val customized = remember(custom) { buildList {
        if (experienceReadingCustom(custom)) add("阅读")
        if (experienceParallelCustom(custom)) add("并行")
        if (experienceSourceCustom(custom)) add("多源")
        if (experienceDownloadCustom(custom)) add("后台")
        if (runtimeModified(custom.runtime, ExperienceRuntimeGroup.DISCOVERY)) add("发现与榜单")
        if (experienceCacheCustom(custom)) add("缓存")
        if (experienceDeviceCustom(custom)) add("设备保护")
    } }
    val context = LocalMangaContext.current
    val settings = remember(context) { EnhancementCenter.get(context).settings }
    val defaults by settings.state.collectAsStateWithLifecycle()
    var showUsage by rememberSaveable { mutableStateOf(false) }
    PreferenceWorkspace(splitWidth = 660.dp, preview = {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            PreferenceSectionLabel("运行模式", if (compactPortrait) Modifier.padding(top = 8.dp, bottom = 4.dp)
                else Modifier.padding(vertical = 6.dp))
            ExperienceStrategyPanel(preview, applied, custom, saved, customized, enabled, applying, backdrop, onMode)
            if (resourceSummary != null) SettingsDisclosure("资源占用", "内存与缓存", Icons.Outlined.Memory,
                showUsage, { showUsage = !showUsage }, compact = true) {
                if (showUsage) resourceSummary()
            }
        }
    }, controls = {
        Column(Modifier.fillMaxWidth().then(if (compactPortrait) Modifier.padding(top = 8.dp) else Modifier),
            verticalArrangement = Arrangement.spacedBy(if (compactPortrait) 0.dp else 2.dp)) {
            PreferenceSectionLabel("常用设置", Modifier.padding(vertical = if (compactPortrait) 4.dp else 6.dp))
            val next = when {
                !saved.crossChapter || saved.runtime.nextChapterPages == 0 -> "关闭"
                !applied.crossChapter -> "暂缓"
                else -> prefetchPageLabel(applied.runtime.nextChapterPages)
            }
            val back = if (applied.prefetchBehind == 0 && !(saved.prefetchMode == PrefetchMode.MANUAL && saved.behind == 0))
                "暂缓" else prefetchPageLabel(applied.prefetchBehind)
            SettingsLinkRow("阅读与预读", if (saved.prefetchMode == PrefetchMode.OFF) "预读已关闭"
                else "回看 $back · 下一章 $next", Icons.Outlined.AutoStories, enabled = enabled) { onCategory("reading") }
            SettingsLinkRow("播放缓冲", "前方可播时长 · 缓存容量 · 下一集准备",
                Icons.Outlined.DataUsage, enabled = enabled) { onCategory("playback") }
            SettingsLinkRow("漫画增强", defaults.getValue(EnhancementContent.MANGA).defaultQualitySummary(false),
                Icons.Outlined.AutoAwesome, enabled = enabled) { onCategory("manga-enhancement") }
            SettingsLinkRow("番剧增强与补帧", defaults.getValue(EnhancementContent.ANIME).defaultQualitySummary(true),
                Icons.Outlined.SlowMotionVideo, enabled = enabled) { onCategory("anime-enhancement") }
            PreferenceSectionLabel("任务与设备", if (compactPortrait) Modifier.padding(top = 12.dp, bottom = 4.dp)
                else Modifier.padding(vertical = 6.dp))
            SettingsLinkRow("并行调度", "预读上限 ${applied.prefetchRequests} 个 · 解码上限 ${applied.decodeRequests} 个",
                Icons.Outlined.AccountTree, enabled = enabled) { onCategory("parallel") }
            SettingsLinkRow("多源补页", if (applied.standbySources > 0) "可预热 ${applied.standbySources} 个备用源"
                else if (applied.sourceRecovery == SourceRecoveryMode.OFF) "按需切源" else "备用预热暂缓",
                Icons.Outlined.Layers, enabled = enabled) { onCategory("sources") }
            SettingsLinkRow("网络与后台任务", when {
                applied.downloadsYieldingToReader -> "正在为当前页让行"
                !saved.allowBackgroundDownloads -> "退到后台暂停下载"
                saved.yieldToReading -> "后台继续下载 · 阅读优先"
                else -> "退到后台继续下载"
            }, Icons.Outlined.Download, enabled = enabled) { onCategory("downloads") }
            SettingsLinkRow("缓存", "磁盘预算 ${experienceCacheSize(applied.diskCacheBytes)} · 保留规则",
                Icons.Outlined.Storage, enabled = enabled) { onCategory("cache") }
            SettingsLinkRow("设备保护", "流量 · 电量 · 刷新率",
                Icons.Outlined.Shield, enabled = enabled) { onCategory("resources") }
        }
    })
}

/** Saved defaults are independent from a title's overrides and its actual output. */
private fun EnhancementPolicy.defaultQualitySummary(anime: Boolean): String {
    val picture = when {
        tier == QualityTier.ORIGINAL || anime && !realtimeEnhancementEnabled -> if (anime) "原画" else "原图"
        modelId != null -> "自选模型"
        else -> tier.label
    }
    if (!anime) return "整本默认 · $picture"
    val frames = when {
        !realtimeInterpolationEnabled || frameMode == FrameMode.ORIGINAL -> "原帧率"
        frameMode == FrameMode.CUSTOM -> "目标 $customFps FPS"
        frameMode == FrameMode.FPS60 || frameMode == FrameMode.FPS120 -> "目标 ${frameMode.label}"
        else -> "${frameMode.label}补帧"
    }
    return "播放默认 · $picture · $frames"
}

/** Reuse the reader/player editor in the same retained experience surface. */
@Composable
private fun ExperienceEnhancementSettings(content: EnhancementContent, active: Boolean) {
    val navigation = remember(content) { EnhancementNavigation() }
    val primary = enhancementPrimaryPages(content)
    MotionBackHandler(active && navigation.parent != null, state = null, onBack = { navigation.back() })
    Column(Modifier.fillMaxWidth().motionInputGate(active), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        navigation.parent?.let { parent ->
            MotionTextButton(onClick = { navigation.back() }, modifier = Modifier.heightIn(min = 44.dp)) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("返回${parent.titleFor(false)}")
            }
            Text(navigation.page.titleFor(false), style = MaterialTheme.typography.titleSmall)
        }
        if (navigation.page.isPrimary) MotionTabs(primary.indexOf(navigation.page), primary.map { it.titleFor(false) },
            onSelect = { navigation.open(primary[it]) }, modifier = Modifier.fillMaxWidth(),
            controlHeight = 44.dp, treatment = MotionTabTreatment.Soft)
        EnhancementSettingsContent(content, page = navigation.page, onPageChange = navigation::open,
            showContentRecords = false)
    }
}

/** These controls keep the existing playback settings owner and update a running player in place. */
@Composable
private fun ExperiencePlaybackSettings(active: Boolean, editor: ExperienceEditor) {
    val context = LocalMangaContext.current
    val controller = remember(context) { MangaApplicationServices.get(context).anime }
    val state by controller.state.collectAsStateWithLifecycle()
    val settings = state.settings
    val budget = controller.preparationBudget(settings)
    val defaults = remember { AnimePlaybackSettings() }
    var details by rememberSaveable { mutableStateOf(false) }
    var nextDetails by rememberSaveable { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    fun update(change: (AnimePlaybackSettings) -> AnimePlaybackSettings) {
        if (!active) return
        try {
            change(controller.state.value.settings).validate()
            notice = null
            controller.updatePlaybackSettings(change)
        } catch (error: IllegalArgumentException) {
            notice = error.message ?: "数值组合无效，请检查缓冲范围。"
        }
    }
    fun settle(): Boolean {
        if (editor.pending && editor.accept?.invoke() != true) return false
        editor.clear()
        return true
    }
    Column(Modifier.fillMaxWidth().motionInputGate(active), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("前方可播放内容", style = MaterialTheme.typography.titleSmall)
        SettingsToggle("及时补充", settings.bufferRefillNearTarget, Icons.Outlined.Sync, enabled = active) { enabled ->
            if (settle()) update { it.copy(bufferRefillNearTarget = enabled) }
        }
        ExperienceHint(if (settings.bufferRefillNearTarget)
            "接近目标时就开始补充，尽量保持前方可播时长；片段下载完成后读数仍会小幅跳动。"
            else "下降到补充阈值后再继续读取，读数会在阈值与目标之间变化。")
        ExperienceDurationNumber("前方缓冲目标", settings.bufferMaxMs, defaults.bufferMaxMs,
            settings.bufferMinMs.coerceAtLeast(1), Int.MAX_VALUE, 600, editor, active) { value ->
            update { it.copy(bufferMaxMs = value) }
        }
        if (!settings.bufferRefillNearTarget) ExperienceDurationNumber("继续读取的阈值", settings.bufferMinMs,
            defaults.bufferMinMs, maxOf(settings.bufferStartMs, settings.bufferRebufferMs), settings.bufferMaxMs,
            300, editor, active) { value -> update { it.copy(bufferMinMs = value) } }
        ExperienceLiveNumber("前方缓冲容量", settings.bufferForwardMiB,
            (budget.forwardBytes / (1024L * 1024L)).toInt(), 1..512, "MiB", editor, active) { value ->
            update { it.copy(bufferForwardMiB = value) }
        }
        ExperienceHint("时长目标与容量共同约束原片缓冲。容量先满、网络较慢或临近片尾时，实际可播时长可能低于目标。")
        SettingsDisclosure("缓冲细节", "起播、恢复与回看", Icons.Outlined.Tune,
            expanded = details, compact = true, onToggle = { if (active && settle()) details = !details }) {
            if (settings.bufferRefillNearTarget) ExperienceDurationNumber("关闭及时补充后的阈值", settings.bufferMinMs,
                defaults.bufferMinMs, maxOf(settings.bufferStartMs, settings.bufferRebufferMs), settings.bufferMaxMs,
                300, editor, active && details) { value -> update { it.copy(bufferMinMs = value) } }
            ExperienceDurationNumber("起播所需缓冲", settings.bufferStartMs, defaults.bufferStartMs,
                0, settings.bufferMinMs, 10, editor, active && details) { value -> update { it.copy(bufferStartMs = value) } }
            ExperienceDurationNumber("卡顿后恢复所需", settings.bufferRebufferMs, defaults.bufferRebufferMs,
                0, settings.bufferMinMs, 15, editor, active && details) { value -> update { it.copy(bufferRebufferMs = value) } }
            ExperienceLiveNumber("回看缓冲容量", settings.bufferBackMiB,
                (budget.backBytes / (1024L * 1024L)).toInt(), 0..128, "MiB", editor, active && details) { value ->
                update { it.copy(bufferBackMiB = value) }
            }
            ExperienceLiveNumber("单线路重试", settings.automaticRecoveryAttempts, defaults.automaticRecoveryAttempts,
                0..8, "次", editor, active && details, automaticLabel = "默认值") { value ->
                update { it.copy(automaticRecoveryAttempts = value ?: defaults.automaticRecoveryAttempts) }
            }
            ExperienceHint("支持的参数会立即更新当前播放；平台限制和实际用量在播放器状态中说明。")
        }
        Spacer(Modifier.height(8.dp))
        SettingsToggle("提前准备下一集", settings.prepareNextEpisode, Icons.Outlined.SkipNext, enabled = active) { enabled ->
            if (settle()) update { it.copy(prepareNextEpisode = enabled) }
        }
        ExperienceHint("先读取下一集原片，可另选解码首帧；这与画质增强、补帧是独立的准备步骤。")
        if (settings.prepareNextEpisode) SettingsDisclosure("下一集准备范围", "开始时间、容量与首帧",
            Icons.Outlined.Tune, expanded = nextDetails, compact = true,
            onToggle = { if (active && settle()) nextDetails = !nextDetails }) {
            ExperienceLiveNumber("片尾前开始", settings.nextEpisodeLeadSeconds,
                (budget.nextEpisodeLeadMs / 1000L).toInt(), 0..180, "秒", editor, active && nextDetails) { value ->
                update { it.copy(nextEpisodeLeadSeconds = value) }
            }
            ExperienceLiveNumber("下一集原片时长", settings.nextEpisodeBufferSeconds,
                (budget.nextEpisodeDurationMs / 1000L).toInt(), 0..120, "秒", editor, active && nextDetails) { value ->
                update { it.copy(nextEpisodeBufferSeconds = value) }
            }
            ExperienceLiveNumber("下一集原片容量", settings.nextEpisodeCacheMiB,
                (budget.nextEpisodeBytes / (1024L * 1024L)).toInt(), 0..128, "MiB", editor, active && nextDetails) { value ->
                update { it.copy(nextEpisodeCacheMiB = value) }
            }
            SettingsToggle("提前解码起播首帧", settings.predecodeNextEpisode, Icons.Outlined.PlayCircleOutline,
                enabled = active && nextDetails) { enabled ->
                if (settle()) update { it.copy(predecodeNextEpisode = enabled) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("增强片段准备", style = MaterialTheme.typography.titleSmall)
        ExperienceLiveNumber("每段目标时长", settings.onlinePreparationSeconds,
            (budget.onlineWindowMs / 1000L).toInt(), 1..30, "秒", editor, active) { value ->
            update { it.copy(onlinePreparationSeconds = value) }
        }
        ExperienceHint("在“番剧增强 → 提前准备”开启。原片缓冲优先，设备忙时增强任务等待；开关不删除原片或已有增强缓存。")
        notice?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall) }
        state.notice?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) }
    }
}

/** Keep exact millisecond values; whole-second values use a shorter seconds control. */
@Composable
private fun ExperienceDurationNumber(title: String, valueMillis: Int, defaultMillis: Int,
    minimumMillis: Int, maximumMillis: Int, shortcutSeconds: Int, editor: ExperienceEditor, active: Boolean,
    onChange: (Int) -> Unit) {
    val factor = if (valueMillis % 1000 == 0 && defaultMillis % 1000 == 0) 1000 else 1
    val minimum = ((minimumMillis.toLong() + factor - 1L) / factor).toInt()
    val maximum = maximumMillis / factor
    val shortcut = (shortcutSeconds.toLong() * 1000L / factor).toInt().coerceIn(minimum, maximum)
    ExperienceLiveNumber(title, valueMillis / factor, defaultMillis / factor, minimum..shortcut,
        if (factor == 1000) "秒" else "ms", editor, active, automaticLabel = "默认值", semanticMaximum = maximum) { value ->
        onChange(if (value == null) defaultMillis else (value.toLong() * factor).toInt())
    }
}

/** Keep configuration categories visible at both window widths. */
@Composable
private fun ExperienceCategoryNavigation(selectedCategory: String, custom: ExperienceOverrides,
    enabled: Boolean, vertical: Boolean = false, onSelect: (String) -> Unit) {
    val entries = listOf(
        Triple("reading", "阅读", Icons.Outlined.AutoStories),
        Triple("playback", "播放缓冲", Icons.Outlined.DataUsage),
        Triple("manga-enhancement", "漫画增强", Icons.Outlined.AutoAwesome),
        Triple("anime-enhancement", "番剧增强", Icons.Outlined.SlowMotionVideo),
        Triple("parallel", "并行", Icons.Outlined.AccountTree),
        Triple("sources", "多源", Icons.Outlined.Layers),
        Triple("downloads", "网络", Icons.Outlined.Download),
        Triple("cache", "缓存", Icons.Outlined.Storage),
        Triple("resources", "设备", Icons.Outlined.Shield))
    fun modified(id: String) = when (id) {
        "reading" -> experienceReadingCustom(custom)
        "parallel" -> experienceParallelCustom(custom)
        "sources" -> experienceSourceCustom(custom)
        "downloads" -> experienceDownloadCustom(custom) || runtimeModified(custom.runtime, ExperienceRuntimeGroup.DISCOVERY)
        "resources" -> experienceDeviceCustom(custom)
        "manga-enhancement", "anime-enhancement", "playback" -> false
        else -> experienceCacheCustom(custom)
    }
    if (vertical) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        entries.forEach { (id, title, icon) ->
            val selected = selectedCategory == id
            MotionTextButton(onClick = { onSelect(id) }, enabled = enabled,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = if (selected) .10f else 0f), RoundedCornerShape(12.dp))
                    .semantics {
                        stateDescription = listOfNotNull("已选中".takeIf { selected }, "已自定义".takeIf { modified(id) })
                            .joinToString("，")
                    },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
                Icon(icon, null, Modifier.size(19.dp))
                Text(title, Modifier.weight(1f).padding(start = 10.dp), style = MaterialTheme.typography.labelLarge)
                if (selected) Icon(Icons.Outlined.Check, null, Modifier.size(16.dp))
                else if (modified(id)) Box(Modifier.size(4.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
            }
        }
    } else ExperienceIconChoices(entries, selectedCategory, enabled = enabled,
        stackedLabels = true, navigation = true, modified = ::modified, onSelected = onSelect)
}

@Composable
private fun <T> ExperienceIconChoices(choices: List<Triple<T, String, ImageVector>>, selectedValue: T,
    enabled: Boolean = true, selectedLabel: Boolean = false, modified: ((T) -> Boolean)? = null,
    stackedLabels: Boolean = false, navigation: Boolean = false, onSelected: (T) -> Unit) {
    val colors = MaterialTheme.colorScheme
    if (choices.isEmpty()) return
    val density = androidx.compose.ui.platform.LocalDensity.current
    val fontScale = density.fontScale.coerceAtLeast(1f)
    val labels = choices.map { it.second }
    val style = if (stackedLabels) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium
    val pixels = rememberTabLabelPixels(labels, style.fontSize, FontWeight.SemiBold, FontWeight.Normal)
    val textWidth = with(density) { (pixels.maxOrNull() ?: 0f).toDp() }
    val textSlot = maxOf(44.dp, textWidth + 16.dp)
    val index = choices.indexOfFirst { it.first == selectedValue }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val room = maxWidth / choices.size
        val showIcons = !selectedLabel || room >= textSlot + 28.dp
        val minimum = if (stackedLabels || selectedLabel) textSlot else 44.dp
        if (room < minimum) {
            // Never crop the current setting or make users discover a hidden row by
            // dragging sideways. A single trigger exposes the full list at large type.
            var open by remember(enabled, labels) { mutableStateOf(false) }
            val current = choices.getOrNull(index)
            val changed = current?.let { modified?.invoke(it.first) } == true
            val entries = choices.mapIndexed { i, (id, name, icon) ->
                val title = if (modified?.invoke(id) == true) "$name · 已自定义" else name
                ActionMenuEntry(title, enabled = enabled, icon = icon, selected = i == index) {
                    open = false
                    if (enabled) onSelected(id)
                }
            }
            Box(Modifier.fillMaxWidth()) {
                MotionTextButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    enabled = enabled, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
                    if (current != null) Icon(current.third, null, Modifier.size(19.dp))
                    Text(current?.second ?: "选择项目", Modifier.weight(1f).padding(horizontal = 10.dp),
                        style = MaterialTheme.typography.titleSmall)
                    if (changed) Text("已自定义", style = MaterialTheme.typography.labelMedium)
                    Icon(Icons.Outlined.ExpandMore, "展开选择", Modifier.size(18.dp))
                }
                AnchoredActionMenu(open && enabled, entries, { open = false }, alignToStart = true)
            }
        } else {
            MotionTabs(selected = index, labels = choices.map { it.second }, enabled = enabled,
                onSelect = { if (enabled) onSelected(choices[it].first) }, role = if (navigation) Role.Tab else Role.RadioButton,
                modifier = Modifier.fillMaxWidth().motionInputGate(enabled),
                foreground = colors.primary, muted = colors.onSurfaceVariant,
                track = colors.onSurface.copy(alpha = if (navigation) 0f else .025f),
                indicator = colors.primary.copy(alpha = if (navigation) .85f else .10f),
                fullWidthIndicator = !navigation, controlHeight = if (stackedLabels) 56.dp * fontScale else 48.dp,
                treatment = if (navigation) MotionTabTreatment.Underline else MotionTabTreatment.Soft,
                itemContent = { item, selected, color ->
                    val (id, title, icon) = choices[item]
                    val labelModifier = Modifier.semantics {
                        contentDescription = title
                        stateDescription = if (modified?.invoke(id) == true) "已自定义" else ""
                    }
                    val glyph: @Composable () -> Unit = {
                        Box(Modifier.size(23.dp), contentAlignment = Alignment.Center) {
                            Icon(if (!navigation && selected) Icons.Outlined.Check else icon, null, Modifier.size(18.dp), tint = color)
                            if (modified?.invoke(id) == true) Box(Modifier.align(Alignment.TopEnd).size(4.dp)
                                .background(colors.primary, CircleShape))
                        }
                    }
                    if (stackedLabels) Column(labelModifier, horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        glyph()
                        Text(title, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
                    } else Row(labelModifier, verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        if (showIcons) glyph()
                        if (selectedLabel) Text(title, style = MaterialTheme.typography.labelMedium,
                            color = color, maxLines = 1)
                    }
                })
        }
    }
}

@Composable
private fun ExperienceNavigationLegend() {
    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ResourceValue(Icons.Outlined.AutoMode, "自动", "随设备调整")
        ResourceValue(Icons.Outlined.BatterySaver, "节能", "减少预取与后台工作")
        ResourceValue(Icons.Outlined.Speed, "流畅", "提前准备更多内容")
        ResourceValue(Icons.Outlined.AutoAwesome, "漫画增强", "画质与提前增强")
        ResourceValue(Icons.Outlined.SlowMotionVideo, "番剧增强", "画质、补帧与提前准备")
        ResourceValue(Icons.Outlined.DataUsage, "播放缓冲", "前方原片与下一集准备")
        ResourceValue(Icons.Outlined.AutoStories, "阅读", "预读与回看")
        ResourceValue(Icons.Outlined.AccountTree, "并行", "请求与解码数量")
        ResourceValue(Icons.Outlined.Layers, "多源", "备用、补页与切源")
        ResourceValue(Icons.Outlined.Download, "后台", "下载与任务让行")
        ResourceValue(Icons.Outlined.Storage, "缓存", "容量、时效与清理")
        ResourceValue(Icons.Outlined.Shield, "设备", "流量、电量与刷新率")
        ExperienceHint("圆点表示已自定义，自动图标表示跟随策略。拖动即保存，键盘输入点勾或回车保存。")
    }
}

/** One named category shares the same focused page on both widths. */
@Composable
private fun ExperienceCategorySection(title: String, icon: ImageVector, modified: Boolean,
    content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            if (modified) Box(Modifier.size(4.dp).background(MaterialTheme.colorScheme.primary, CircleShape)
                .semantics { contentDescription = "已自定义" })
        }
        content()
    }
}

/** Existing Ovio selection and retained rows keep one reading-first workspace. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun ExperienceSettings(active: Boolean, expanded: String,
    store: ExperiencePolicyStore, budget: ExperienceBudget, appliedBudget: ExperienceBudget, editor: ExperienceEditor, custom: ExperienceOverrides,
    onChange: (ExperienceOverrides) -> Unit, currentDraft: () -> ExperienceOverrides,
    mode: ExperienceMode,
    onOpenNetwork: (() -> Unit)?, onOpenSourceChecks: (() -> Unit)?, downloadControlsFirst: Boolean) {
    val usage by store.usage.collectAsStateWithLifecycle()
    val appliedCustom by store.overrides.collectAsStateWithLifecycle()
    val automaticMemoryBudget = remember(custom, mode, appliedBudget) {
        store.previewBudget(custom.copy(memoryMiB = null), mode)
    }
    val automaticMemoryBytes = estimateExperienceResources(automaticMemoryBudget, usage).imageMemoryBudgetBytes
    val focus = LocalFocusManager.current
    var detail by rememberSaveable { mutableStateOf<String?>(null) }
    var cacheTab by rememberSaveable { mutableStateOf("images") }
    var cacheKind by rememberSaveable { mutableStateOf(ContentCacheKind.SEARCH) }
    fun closeEditor() {
        editor.clear()
        focus.clearFocus(force = true)
    }
    fun finishEditor(): Boolean {
        if (editor.pending && editor.accept?.invoke() != true) return false
        closeEditor()
        return true
    }
    fun change(value: ExperienceOverrides) {
        if (!active) return
        onChange(value)
    }
    fun toggleDetail(key: String) {
        if (!active) return
        if (editor.pending && editor.accept?.invoke() != true) return
        closeEditor()
        detail = if (detail == key) null else key
    }
    LaunchedEffect(active, expanded) {
        closeEditor()
    }
    LaunchedEffect(expanded) { detail = null }
    LaunchedEffect(active, expanded) {
        if (active && expanded == "resources") store.refreshResources()
    }
    Column(Modifier.fillMaxWidth().motionInputGate(active)) {
        Spacer(Modifier.height(4.dp))

        if (expanded == "reading") ExperienceCategorySection("阅读", Icons.Outlined.AutoStories,
            modified = experienceReadingCustom(custom)) {
            Text("预读方式", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ExperienceIconChoices(listOf(
                Triple(PrefetchMode.SMART, "智能", Icons.Outlined.AutoMode),
                Triple(PrefetchMode.OFF, "关闭", Icons.Outlined.Block),
                Triple(PrefetchMode.MANUAL, "手动", Icons.Outlined.Tune),
            ), custom.prefetchMode, selectedLabel = true) {
                if (finishEditor()) change(currentDraft().copy(prefetchMode = it))
            }
            ExperienceReveal(custom.prefetchMode == PrefetchMode.MANUAL) {
                val manual = active && expanded == "reading" && custom.prefetchMode == PrefetchMode.MANUAL
                ExperienceLiveNumber("前方原图", custom.ahead, budget.goal.prefetchAhead, 0..40, "页",
                    editor, manual, effective = appliedBudget.prefetchAhead, allowUnlimited = true) {
                    change(custom.copy(ahead = it))
                }
                ExperienceLiveNumber("回看原图", custom.behind, budget.goal.prefetchBehind, 0..8, "页",
                    editor, manual, effective = appliedBudget.prefetchBehind, allowUnlimited = true) {
                    change(custom.copy(behind = it))
                }
                ExperienceHint(if (custom.ahead == UNLIMITED_PREFETCH || custom.behind == UNLIMITED_PREFETCH)
                    "不设上限的方向会按本章实际页数准备，优先当前画面和附近几页。"
                    else "点开页数可选自动、关闭或不设上限，前方和回看分别生效。")
            }
            ExperienceReveal(custom.prefetchMode != PrefetchMode.OFF) {
                val reading = active && expanded == "reading" && custom.prefetchMode != PrefetchMode.OFF
                ExperienceLiveNumber("双向预解码合计", custom.decodedPrefetchPages, budget.goal.decodedPrefetchPages, 0..8, "页",
                    editor, reading, effective = appliedBudget.decodedPrefetchPages, allowUnlimited = true) {
                    change(custom.copy(decodedPrefetchPages = it))
                }
                if (custom.decodedPrefetchPages == UNLIMITED_PREFETCH) ExperienceHint(
                    if (budget.decodedPrefetchPages > 0) "按可用内存和近期单页大小，当前最多预热 ${budget.decodedPrefetchPages} 页本地预览。"
                    else "当前预解码暂缓。可用内存或设备负载变化后会自动调整。")
                SettingsToggle("提前准备下一章", custom.crossChapter, Icons.Outlined.SkipNext) {
                    if (finishEditor()) change(currentDraft().copy(crossChapter = it))
                }
                ExperienceReveal(custom.crossChapter) {
                    ExperienceLiveNumber("下一章准备", custom.runtime.nextChapterPageLimit, DEFAULT_NEXT_CHAPTER_PAGES, 0..24, "页",
                        editor, reading && custom.crossChapter, effective = appliedBudget.runtime.nextChapterPages,
                        allowUnlimited = true) {
                        change(custom.copy(runtime = custom.runtime.copy(nextChapterPageLimit = it)))
                    }
                }
                ExperienceHint(when {
                    !custom.crossChapter || custom.runtime.nextChapterPages == 0 -> "翻到下一章时再加载。"
                    custom.runtime.nextChapterPages == UNLIMITED_PREFETCH -> "按下一章实际页数准备，前方和回看页数不会限制下一章。"
                    else -> "准备下一章前 ${custom.runtime.nextChapterPages} 页原图，单独计算页数。"
                })
                ExperienceHint(when {
                    custom.prefetchMiB == 0 -> "联网预读已关闭。可在「缓存」调整原图预读额度。"
                    custom.prefetchMiB == UNLIMITED_PREFETCH -> "原图额度不设上限，当前可用 ${experienceCacheSize(budget.prefetchBytes)}，仍受流量和设备保护。"
                    else -> "当前原图预读额度 ${experienceCacheSize(budget.prefetchBytes)}，可在「缓存」调整。"
                })
            }
            SettingsToggle("浏览时提前准备", custom.browseWarmup, Icons.Outlined.AutoStories) { change(custom.copy(browseWarmup = it)) }
            Text("预读入口位置", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            ExperienceIconChoices(listOf(Triple(ReaderStatusPlacement.TOP, "顶部", Icons.Outlined.VerticalAlignTop),
                Triple(ReaderStatusPlacement.BOTTOM, "底部", Icons.Outlined.VerticalAlignBottom),
                Triple(ReaderStatusPlacement.HIDDEN, "隐藏", Icons.Outlined.VisibilityOff)),
                custom.readerStatusPlacement, selectedLabel = true) {
                if (finishEditor()) change(currentDraft().copy(readerStatusPlacement = it))
            }
            ExperienceTools("reading", "阅读与预取", active && expanded == "reading", detail, ::toggleDetail,
                experienceReadingCustom(custom), onRestore = {
                    closeEditor()
                    change(custom.copy(prefetchMode = PrefetchMode.SMART, ahead = null, behind = null,
                        crossChapter = true, browseWarmup = true, decodedPrefetchPages = null, readerStatusPlacement = ReaderStatusPlacement.BOTTOM,
                        runtime = resetExperienceRuntime(custom.runtime, ExperienceRuntimeGroup.READING)))
                }, extra = {
                    ExperienceRuntimeSettings(ExperienceRuntimeGroup.READING, custom, budget, appliedBudget, usage, store,
                        editor, active && expanded == "reading" && detail == "reading-advanced", ::change)
                }) {
                ExperienceBudgetRow("当前窗口", "前方 ${prefetchPageLabel(budget.prefetchAhead)} · 回看 ${prefetchPageLabel(budget.prefetchBehind)}")
                ExperienceHint("前方和回看控制磁盘原图的准备范围。手动模式按章节页序，智能模式跟随翻页方向。")
                ExperienceHint("预解码只读取本地原图，前后共用一份内存预览额度。奇数页优先主方向，章首尾余量给另一侧，双页不拆组。")
                ExperienceHint("已备表示核实了原图，预览表示图像已解码。缓存范围、容量和过期时间可在「缓存」设置。")
                ExperienceHint("点开数值可选择自动、关闭或不设上限。每一项单独保存，并发、计费网络和设备保护仍生效。")
                ExperienceHint("点一下漫画可以显示工具栏。点击「预读」可查看前方原图和等待原因。")
            }
        }

        if (expanded == "parallel") ExperienceCategorySection("并行", Icons.Outlined.AccountTree,
            modified = experienceParallelCustom(custom)) {
            val desktopForeground = platformKind == PlatformKind.DESKTOP
            val foregroundAutomaticLabel = if (desktopForeground) "桌面默认策略" else "模式目标"
            val foregroundAutomaticDisplay = "不限".takeIf { desktopForeground }
            val downloadControls: @Composable () -> Unit = {
                if (downloadControlsFirst) {
                    Text("漫画下载", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    ExperienceHint("并行按章节和图片请求计算，不会把一张图分段。每源预算也用于原有阅读策略。")
                }
                ExperienceLiveNumber("下载页面", custom.downloadPages, budget.goal.backgroundPages, 1..maximumBackgroundPageParallelism, "任务",
                    editor, active && expanded == "parallel", effective = appliedBudget.backgroundPages) { change(custom.copy(downloadPages = it)) }
                if (downloadControlsFirst) ExperienceDownloadBudget(custom.downloadPages, appliedBudget.backgroundPages, "页")
                ExperienceLiveNumber("每源请求", custom.sourcePages, budget.goal.sourceParallelism, 1..8, "任务",
                    editor, active && expanded == "parallel", effective = appliedBudget.sourceParallelism) { change(custom.copy(sourcePages = it)) }
                if (downloadControlsFirst) ExperienceDownloadBudget(custom.sourcePages, appliedBudget.sourceParallelism, "请求")
                ExperienceLiveNumber("下载章节", custom.chapters, budget.goal.chapterParallelism, 1..4, "章",
                    editor, active && expanded == "parallel", effective = appliedBudget.chapterParallelism) { change(custom.copy(chapters = it)) }
                if (downloadControlsFirst) ExperienceDownloadBudget(custom.chapters, appliedBudget.chapterParallelism, "话")
            }
            if (downloadControlsFirst) {
                downloadControls()
                Text("阅读与图片处理", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ExperienceHint("同时处理的任务上限，不是提前准备的页数。")
            ExperienceLiveNumber("当前页请求", custom.readerRequests, budget.goal.readerRequests.takeUnless { desktopForeground }, 1..4, "任务",
                editor, active && expanded == "parallel", effective = appliedBudget.readerRequests.takeUnless { desktopForeground },
                automaticLabel = foregroundAutomaticLabel, automaticDisplay = foregroundAutomaticDisplay) { change(custom.copy(readerRequests = it)) }
            ExperienceLiveNumber(if (desktopForeground) "当前图址解析" else "图址解析", custom.resolveRequests,
                budget.goal.resolveRequests.takeUnless { desktopForeground }, 1..8, "任务", editor, active && expanded == "parallel",
                effective = appliedBudget.resolveRequests.takeUnless { desktopForeground },
                automaticLabel = foregroundAutomaticLabel, automaticDisplay = foregroundAutomaticDisplay) { change(custom.copy(resolveRequests = it)) }
            ExperienceLiveNumber("原图预取", custom.prefetchRequests, budget.goal.prefetchRequests, 1..12, "任务",
                editor, active && expanded == "parallel", effective = appliedBudget.prefetchRequests) { change(custom.copy(prefetchRequests = it)) }
            ExperienceLiveNumber("图片解码", custom.decodeRequests, budget.goal.decodeRequests, 1..4, "任务",
                editor, active && expanded == "parallel", effective = appliedBudget.decodeRequests) { change(custom.copy(decodeRequests = it)) }
            if (!downloadControlsFirst) downloadControls()
            ExperienceTools("parallel", "并行", active && expanded == "parallel", detail, ::toggleDetail,
                experienceParallelCustom(custom), onRestore = {
                    closeEditor(); change(custom.copy(readerRequests = null, resolveRequests = null, prefetchRequests = null,
                        decodeRequests = null, downloadPages = null, sourcePages = null, chapters = null,
                        runtime = resetExperienceRuntime(custom.runtime, ExperienceRuntimeGroup.PARALLEL)))
                }, extra = {
                    ExperienceRuntimeSettings(ExperienceRuntimeGroup.PARALLEL, custom, budget, appliedBudget, usage, store,
                        editor, active && expanded == "parallel" && detail == "parallel-advanced", ::change)
                }) {
                ExperienceHint("数字是各阶段允许同时执行的任务数。一个请求不等于一条系统线程，也不保证占满一个CPU核心。")
                ExperienceHint("自动项按设备与来源反馈调整；手动值保留。限流、系统暂停和存储故障会显示真实等待原因。")
                if (desktopForeground) ExperienceHint("桌面可见加载默认不限，手动上限仍有效。自动每源并发用于预取和下载。")
            }
        }

        if (expanded == "sources") ExperienceCategorySection("多源", Icons.Outlined.Layers,
            modified = experienceSourceCustom(custom)) {
            ExperienceIconChoices(listOf<Triple<SourceRecoveryMode?, String, ImageVector>>(
                Triple(null, "跟随", Icons.Outlined.Sync), Triple(SourceRecoveryMode.OFF, "关闭", Icons.Outlined.Block),
                Triple(SourceRecoveryMode.BALANCED, "稳健", Icons.Outlined.Shield),
                Triple(SourceRecoveryMode.AGGRESSIVE, "积极", Icons.Outlined.Speed)), custom.sourceRecovery, selectedLabel = true) {
                if (finishEditor()) change(currentDraft().copy(sourceRecovery = it))
            }
            if (custom.sourceRecovery == null) ExperienceBudgetRow("预览", sourceRecoveryLabel(budget.sourceRecovery))
            ExperienceBudgetRow("预热预算", budget.standbySources.toString() + " 源 · " + experienceCacheSize(budget.standbyPrefetchBytes))
            ExperienceLiveNumber("同时备用来源", custom.standbySources,
                if (budget.sourceRecovery == SourceRecoveryMode.AGGRESSIVE) 2 else 1, 1..4, "源",
                editor, active && expanded == "sources", effective = appliedBudget.standbySources, automaticLabel = "预热模式") {
                change(custom.copy(standbySources = it))
            }
            ExperienceLiveNumber("每源附近预热", custom.standbyPages, 3, 1..12, "页",
                editor, active && expanded == "sources", effective = appliedBudget.standbyPages) { change(custom.copy(standbyPages = it ?: 3)) }
            ExperienceLiveNumber("备用原图窗口", custom.standbyMiB,
                (budget.goal.prefetchBytes / 4L / EXPERIENCE_MIB).toInt(), 1..128, "MB",
                editor, active && expanded == "sources", effective = (appliedBudget.standbyPrefetchBytes / EXPERIENCE_MIB).toInt()) {
                change(custom.copy(standbyMiB = it))
            }
            SettingsToggle("备用小图存入内存", custom.standbyMemoryWarmup, Icons.Outlined.Memory) {
                change(custom.copy(standbyMemoryWarmup = it))
            }
            ExperienceHint(if (custom.standbyMemoryWarmup) "原图 → 磁盘 · 小图 → 内存；受实际解码预算限制"
                else "原图 → 磁盘；切换时再解码，不预先占用解码内存")
            SettingsToggle("先补坏页", custom.recovery.autoRepair, Icons.Outlined.Healing) {
                change(custom.copy(recovery = custom.recovery.copy(autoRepair = it)))
            }
            SettingsToggle("连续失败切整章", custom.recovery.autoSwitch, Icons.Outlined.SwapHoriz) {
                change(custom.copy(recovery = custom.recovery.copy(autoSwitch = it)))
            }
            SettingsToggle("暂停自动补页与自动切源（全局）", custom.recovery.sourceLocked, Icons.Outlined.Lock) {
                change(custom.copy(recovery = custom.recovery.copy(sourceLocked = it)))
            }
            ExperienceTools("sources", "多源与补页", active && expanded == "sources", detail, ::toggleDetail,
                experienceSourceCustom(custom), onRestore = {
                    closeEditor(); change(custom.copy(sourceRecovery = null, standbySources = null, standbyMiB = null,
                        standbyPages = 3, standbyMemoryWarmup = true,
                        runtime = resetExperienceRuntime(custom.runtime, ExperienceRuntimeGroup.SOURCES),
                        recovery = dev.mangaflow.reader.ReaderRecoveryPreferences()))
                }, extra = {
                    ExperienceRuntimeSettings(ExperienceRuntimeGroup.SOURCES, custom, budget, appliedBudget, usage, store,
                        editor, active && expanded == "sources" && detail == "sources-advanced", ::change)
                    ExperienceRecoverySettings(custom, appliedBudget, editor,
                        active && expanded == "sources" && detail == "sources-advanced", ::change)
                }) {
                ExperienceBudgetRow("模式目标", "备用至多 " + budget.goal.standbySources + " 源")
                ExperienceHint("备用源先准备附近原图。坏页只使用已确认的同页关系替换；页数比例只帮助定位，不能证明画面相同。人工对齐与撤销在阅读器中完成。")
                ExperienceHint("不同来源并行准备，当前位置优先；限流或预算用尽会显示原因。磁盘原图与内存预览遵循“缓存与离线”的独立保留策略。")
                ExperienceHint("未指定容量时自动分配备用窗口；手动容量按输入独立保留。翻页后只释放已退出窗口且结束的任务额度；磁盘旧原图仍按缓存策略回收。")
            }
        }

        if (expanded == "downloads") ExperienceCategorySection("网络与后台", Icons.Outlined.Download,
            modified = experienceDownloadCustom(custom) || runtimeModified(custom.runtime, ExperienceRuntimeGroup.DISCOVERY)) {
            val discoveryCustom = runtimeModified(custom.runtime, ExperienceRuntimeGroup.DISCOVERY)
            SettingsDisclosure("发现与榜单", if (discoveryCustom) "自定义请求策略" else "默认请求策略",
                Icons.Outlined.NetworkCheck, expanded = detail == "discovery-network", compact = true,
                onToggle = { toggleDetail("discovery-network") }) {
                ExperienceHint("漫画、番剧、轻小说与游戏的元数据等待和并发独立配置。图片与数据缓存保留在缓存设置；现有来源权限、服务器冷却、失败旧数据及分页规则不变。")
                ExperienceRuntimeSettings(ExperienceRuntimeGroup.DISCOVERY, custom, budget, appliedBudget, usage, store,
                    editor, active && expanded == "downloads" && detail == "discovery-network", ::change)
                if (discoveryCustom) MotionTextButton(onClick = {
                    closeEditor()
                    change(custom.copy(runtime = resetExperienceRuntime(custom.runtime, ExperienceRuntimeGroup.DISCOVERY)))
                }, enabled = active && detail == "discovery-network") { Text("恢复发现与榜单默认值") }
            }
            SettingsToggle("阅读时下载让路", custom.yieldToReading, Icons.Outlined.AutoStories) { change(custom.copy(yieldToReading = it)) }
            ExperienceHint(when {
                !custom.yieldToReading -> "阅读与下载同时进行。"
                else -> "当前页等图时暂停新下载，已开始的传输继续。"
            })
            SettingsToggle("允许后台下载", custom.allowBackgroundDownloads, Icons.Outlined.Download) { change(custom.copy(allowBackgroundDownloads = it)) }
            if (onOpenNetwork != null || onOpenSourceChecks != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (onOpenNetwork != null) MotionTextButton(onClick = onOpenNetwork, enabled = active && expanded == "downloads",
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp)) {
                    Icon(Icons.Outlined.NetworkCheck, null, Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp)); Text("线路检查", style = MaterialTheme.typography.labelLarge)
                }
                if (onOpenSourceChecks != null) MotionTextButton(onClick = onOpenSourceChecks, enabled = active && expanded == "downloads",
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp)) {
                    Icon(Icons.Outlined.Sync, null, Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp)); Text("来源检查", style = MaterialTheme.typography.labelLarge)
                }
            }
            ExperienceTools("downloads", "下载与后台", active && expanded == "downloads", detail, ::toggleDetail,
                experienceDownloadCustom(custom), onRestore = {
                    closeEditor()
                    change(custom.copy(yieldToReading = true, allowBackgroundDownloads = true,
                        runtime = resetExperienceRuntime(custom.runtime, ExperienceRuntimeGroup.BACKGROUND)))
                }, extra = {
                    ExperienceRuntimeSettings(ExperienceRuntimeGroup.BACKGROUND, custom, budget, appliedBudget, usage, store,
                        editor, active && expanded == "downloads" && detail == "downloads-advanced", ::change)
                }) {
                ExperienceHint("未指定每源并发时按真实反馈调整；手动并发直接生效。服务端限流时按实际回执等待，正在传输的页面继续完成。")
                ExperienceHint(when (platformKind) {
                    PlatformKind.DESKTOP -> "退出应用后停止下载，重新打开后核对并续传。"
                    PlatformKind.IOS -> "在系统允许的延长执行时段内继续；系统暂停或强制退出后，重新打开续传。"
                    else -> "后台下载受系统任务配额和通知权限限制；中断后保留可用断点。"
                })
            }
        }

        if (expanded == "cache") ExperienceCategorySection("缓存", Icons.Outlined.Storage,
            modified = experienceCacheCustom(custom)) {
            ExperienceIconChoices(listOf(Triple("images", "图片缓存", Icons.Outlined.Photo),
                Triple("data", "数据缓存", Icons.Outlined.Storage)),
                cacheTab, selectedLabel = true, navigation = true) {
                if (finishEditor()) cacheTab = it
            }
            if (cacheTab == "images") {
            Text("内存缓存", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            ExperienceLiveNumber("内存缓存上限", custom.memoryMiB, automaticMemoryBytes?.let { (it / EXPERIENCE_MIB).coerceAtMost(Int.MAX_VALUE.toLong()).toInt() }, 1..512, "MB",
                editor, active && expanded == "cache", automaticLabel = "模式预算") {
                change(custom.copy(memoryMiB = it))
            }
            SettingsDisclosure("清理规则", if (custom.contentCache.memoryOutsideWindowCleanup) "范围外清理 · 满额淘汰" else "不按范围清理 · 满额淘汰",
                Icons.Outlined.Tune, expanded = detail == "cache-memory-rules", compact = true,
                onToggle = { toggleDetail("cache-memory-rules") }) {
            SettingsToggle("范围外清理解码缓存", custom.contentCache.memoryOutsideWindowCleanup, Icons.Outlined.FilterCenterFocus) {
                if (active && detail == "cache-memory-rules") change(custom.copy(contentCache = custom.contentCache.copy(memoryOutsideWindowCleanup = it)))
            }
            ExperienceHint(if (custom.contentCache.memoryOutsideWindowCleanup)
                "离开阅读范围且无人使用时清理；当前画面与其他会话保留项不强制释放。"
                else "范围外缓存保留，仍受容量上限与闲置过期限制。")
            ResourceValue(Icons.Outlined.Sort, "容量淘汰", "达到上限时，先清最久未用")
            ExperienceLiveNumber("闲置多久过期", custom.contentCache.memoryIdleMinutes, ContentCachePreferences().memoryIdleMinutes, 0..120, "分钟",
                editor, active && expanded == "cache" && detail == "cache-memory-rules", effective = appliedCustom.contentCache.memoryIdleMinutes,
                automaticLabel = "默认值") {
                change(custom.copy(contentCache = custom.contentCache.copy(memoryIdleMinutes = it ?: ContentCachePreferences().memoryIdleMinutes)))
            }
            ExperienceHint("0 分钟：关闭时间过期，不关闭范围清理或容量淘汰。")
            }
            Text("磁盘缓存", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            ExperienceLiveNumber("磁盘缓存预算", custom.diskMiB, (budget.goal.diskCacheBytes / EXPERIENCE_MIB).toInt(), 1..8192, "MB",
                editor, active && expanded == "cache", effective = (appliedBudget.diskCacheBytes / EXPERIENCE_MIB).toInt()) {
                change(custom.copy(diskMiB = it))
            }
            SettingsDisclosure("清理规则", (if (custom.contentCache.diskOutsideWindowCleanup) "范围外清理" else "不按范围清理") +
                if (custom.runtime.automaticCleanup) " · 容量整理 · 自动过期" else " · 容量整理 · 不自动过期",
                Icons.Outlined.Tune, expanded = detail == "cache-disk-rules", compact = true,
                onToggle = { toggleDetail("cache-disk-rules") }) {
            SettingsToggle("自动清理过期缓存", custom.runtime.automaticCleanup, Icons.Outlined.CleaningServices) {
                if (active && detail == "cache-disk-rules") change(custom.copy(runtime = custom.runtime.copy(automaticCleanup = it)))
            }
            ExperienceHint(if (custom.runtime.automaticCleanup) "按闲置时间清理过期缓存；容量整理与范围清理独立生效。"
                else "不按时间自动删除；容量整理仍生效，范围外清理单独设置。")
            ExperienceHint("磁盘容量是共享缓存的整理目标，不是强制硬上限。当前阅读、播放与在途内容受保护时可能暂时超额，释放后继续整理。")
            SettingsToggle("范围外清理原图", custom.contentCache.diskOutsideWindowCleanup, Icons.Outlined.FilterCenterFocus) {
                if (active && detail == "cache-disk-rules") change(custom.copy(contentCache = custom.contentCache.copy(diskOutsideWindowCleanup = it)))
            }
            ExperienceHint(if (custom.contentCache.diskOutsideWindowCleanup)
                "范围外且无人使用的原图可清理；远距离回看可能重新联网。在途、离线和其他会话保留项不删除。"
                else "不因离开阅读范围主动删除；仍受容量、已开启的到期与手动清理影响。")
            val evictionChoices = listOf(
                Triple(CacheEvictionOrder.UNUSED_FIRST, "未使用", Icons.Outlined.VisibilityOff),
                Triple(CacheEvictionOrder.LEAST_RECENT, "最久未用", Icons.Outlined.History),
                Triple(CacheEvictionOrder.LARGEST_FIRST, "较大优先", Icons.Outlined.PhotoSizeSelectLarge))
            Text("达到容量预算时优先清理", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            ExperienceIconChoices(evictionChoices, custom.runtime.evictionOrder,
                enabled = active && detail == "cache-disk-rules", selectedLabel = true) {
                if (finishEditor()) {
                    val latest = currentDraft()
                    change(latest.copy(runtime = latest.runtime.copy(evictionOrder = it)))
                }
            }
            ExperienceHint("淘汰顺序仅用于容量不足，不决定范围清理或闲置过期。")
            ExperienceLiveNumber("图片闲置多久过期", custom.contentCache.imageRetentionHours, 0, 0..720, "小时",
                editor, active && expanded == "cache" && detail == "cache-disk-rules", effective = appliedCustom.contentCache.imageRetentionHours,
                automaticLabel = "默认值") { change(custom.copy(contentCache = custom.contentCache.copy(imageRetentionHours = it ?: 0))) }
            if (custom.contentCache.imageRetentionHours == 0) ExperienceHint(if (custom.runtime.automaticCleanup) "0 小时：不过期，满额时仍按所选顺序淘汰。" else "0 小时：不过期；容量整理、范围清理仍独立生效。")
            }
            ExperienceLiveNumber("原图预读额度", custom.prefetchMiB, (budget.goal.prefetchBytes / EXPERIENCE_MIB).toInt(), 0..512, "MiB",
                editor, active && expanded == "cache", effective = (appliedBudget.prefetchBytes / EXPERIENCE_MIB).toInt(),
                allowUnlimited = true) { change(custom.copy(prefetchMiB = it)) }
            ExperienceHint(when (custom.prefetchMiB) {
                0 -> "不再联网预读原图，当前页照常加载。已缓存原图仍可生成预览。"
                UNLIMITED_PREFETCH -> "按磁盘缓存可用额度准备，当前预算 ${experienceCacheSize(budget.prefetchBytes)}。计费网络、磁盘留空和系统保护仍生效。"
                null -> "自动跟随模式。原图页数不设上限时，可按当前磁盘缓存额度扩大。"
                else -> "固定原图预读额度，前方、回看和下一章共用。"
            })
            ExperienceBudgetRow("邻页 / 跨章 / 备用", experienceCacheSize(budget.adjacentPrefetchBytes) + " / " +
                experienceCacheSize(budget.nextChapterPrefetchBytes) + " / " + experienceCacheSize(budget.standbyPrefetchBytes))
            } else {
                val cache = custom.contentCache
                Text("保存位置", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                ExperienceIconChoices(listOf(Triple(ContentCacheStorage.MEMORY_AND_DISK, "内存＋盘", Icons.Outlined.Storage),
                    Triple(ContentCacheStorage.MEMORY_ONLY, "仅内存", Icons.Outlined.Memory),
                    Triple(ContentCacheStorage.DISABLED, "关闭", Icons.Outlined.Block)), cache.storage, selectedLabel = true) {
                    if (finishEditor()) {
                        val latest = currentDraft()
                        change(latest.copy(contentCache = latest.contentCache.copy(storage = it)))
                    }
                }
                SettingsToggle("打开页面即更新", cache.refreshOnOpen, Icons.Outlined.Refresh) {
                    change(custom.copy(contentCache = cache.copy(refreshOnOpen = it)))
                }
                ExperienceIconChoices(listOf(
                    Triple(ContentCacheKind.SEARCH, "搜索", Icons.Outlined.Search),
                    Triple(ContentCacheKind.DISCOVERY, "发现", Icons.Outlined.Explore),
                    Triple(ContentCacheKind.RANKING, "榜单", Icons.Outlined.Leaderboard),
                    Triple(ContentCacheKind.DETAILS, "目录", Icons.Outlined.MenuBook),
                    Triple(ContentCacheKind.PAGE_MANIFEST, "图址", Icons.Outlined.Link),
                    Triple(ContentCacheKind.METRICS, "评分", Icons.Outlined.StarOutline),
                    Triple(ContentCacheKind.POPULARITY, "热度", Icons.Outlined.LocalFireDepartment),
                    Triple(ContentCacheKind.COMMENTS, "评论", Icons.Outlined.ChatBubbleOutline)), cacheKind, navigation = true) {
                    if (finishEditor()) cacheKind = it
                }
                val minutes = when (cacheKind) {
                    ContentCacheKind.SEARCH -> cache.searchMinutes; ContentCacheKind.DISCOVERY -> cache.discoveryMinutes
                    ContentCacheKind.RANKING -> cache.rankingMinutes; ContentCacheKind.DETAILS -> cache.detailMinutes
                    ContentCacheKind.PAGE_MANIFEST -> cache.manifestMinutes; ContentCacheKind.METRICS -> cache.scoreMinutes
                    ContentCacheKind.POPULARITY -> cache.popularityMinutes; ContentCacheKind.COMMENTS -> cache.commentMinutes
                }
                val defaultMinutes = (ContentCachePreferences().freshMillis(cacheKind) / 60_000L).toInt()
                val currentMinutes = (appliedCustom.contentCache.freshMillis(cacheKind) / 60_000L).toInt()
                ExperienceLiveNumber(when (cacheKind) {
                    ContentCacheKind.SEARCH -> "搜索间隔"; ContentCacheKind.DISCOVERY -> "发现间隔"
                    ContentCacheKind.RANKING -> "榜单间隔"; ContentCacheKind.DETAILS -> "目录间隔"
                    ContentCacheKind.PAGE_MANIFEST -> "图址间隔"; ContentCacheKind.METRICS -> "评分间隔"
                    ContentCacheKind.POPULARITY -> "热度时效上限"; ContentCacheKind.COMMENTS -> "评论间隔"
                },
                    minutes, defaultMinutes, 0..10_080, "分钟", editor, active && expanded == "cache",
                    effective = currentMinutes, automaticLabel = "默认值") { value ->
                    val next = value ?: defaultMinutes
                    change(custom.copy(contentCache = when (cacheKind) {
                        ContentCacheKind.SEARCH -> cache.copy(searchMinutes = next); ContentCacheKind.DISCOVERY -> cache.copy(discoveryMinutes = next)
                        ContentCacheKind.RANKING -> cache.copy(rankingMinutes = next); ContentCacheKind.DETAILS -> cache.copy(detailMinutes = next)
                        ContentCacheKind.PAGE_MANIFEST -> cache.copy(manifestMinutes = next); ContentCacheKind.METRICS -> cache.copy(scoreMinutes = next)
                        ContentCacheKind.POPULARITY -> cache.copy(popularityMinutes = next); ContentCacheKind.COMMENTS -> cache.copy(commentMinutes = next)
                    }))
                }
                val effectiveMinutes = cache.freshMillis(cacheKind) / 60_000L
                ExperienceBudgetRow("更新规则", if (effectiveMinutes == 0L) "每次请求更新" else "访问时超过 $effectiveMinutes 分钟再更新")
                if (cacheKind == ContentCacheKind.POPULARITY) ExperienceHint("热度随列表与详情返回，此上限同时约束这些资料的复用时间；不为每张卡单独请求热度。")
                else if (effectiveMinutes < minutes && cache.enabled && !cache.refreshOnOpen)
                    ExperienceHint("同时受热度资料时效上限约束。")
                ExperienceLiveNumber("失败结果重试间隔", cache.failureMinutes, 1, 0..60, "分钟", editor, active && expanded == "cache",
                    effective = appliedCustom.contentCache.failureMinutes, automaticLabel = "默认值") {
                    change(custom.copy(contentCache = cache.copy(failureMinutes = it ?: 1)))
                }
                ExperienceLiveNumber("快照最长保留", cache.retentionHours, 168, 1..720, "小时", editor, active && expanded == "cache",
                    effective = appliedCustom.contentCache.retentionHours, automaticLabel = "默认值") {
                    change(custom.copy(contentCache = cache.copy(retentionHours = it ?: 168)))
                }
                ExperienceLiveNumber("列表快照上限", cache.snapshotMemoryEntries, 24, 1..64, "份", editor, active && expanded == "cache",
                    effective = appliedCustom.contentCache.snapshotMemoryEntries, automaticLabel = "默认值") {
                    change(custom.copy(contentCache = cache.copy(snapshotMemoryEntries = it ?: 24)))
                }
                ExperienceLiveNumber("列表磁盘上限", cache.snapshotDiskMiB, 8, 1..128, "MB", editor, active && expanded == "cache",
                    effective = appliedCustom.contentCache.snapshotDiskMiB, automaticLabel = "默认值") {
                    change(custom.copy(contentCache = cache.copy(snapshotDiskMiB = it ?: 8)))
                }
            }
            ExperienceTools("cache", "缓存与离线", active && expanded == "cache", detail, ::toggleDetail,
                experienceCacheCustom(custom), onRestore = {
                    closeEditor(); change(custom.copy(memoryMiB = null, diskMiB = null, prefetchMiB = null, contentCache = ContentCachePreferences(),
                        runtime = resetExperienceRuntime(custom.runtime, ExperienceRuntimeGroup.CACHE)
                            .copy(automaticCleanup = true, evictionOrder = CacheEvictionOrder.UNUSED_FIRST)))
                }, extra = {
                    ExperienceRuntimeSettings(ExperienceRuntimeGroup.CACHE, custom, budget, appliedBudget, usage, store,
                        editor, active && expanded == "cache" && detail == "cache-advanced", ::change)
                }) {
                ExperienceHint("内存缓存留给可复用的解码图像。磁盘缓存可回收，离线章节独立保存。用量及清理在存储管理查看。")
                ExperienceHint("闲置时间 0 仅关闭时间过期；范围清理与容量策略独立。内存到期只移除可复用缓存引用，不强行释放当前画面；磁盘图片过期也适用于封面。")
                ExperienceHint("自动磁盘预算会为设备预留空闲空间；手动值按输入保留。共享磁盘包含图片、目录、列表和番剧缓冲，不含离线章节。")
                ExperienceHint("范围清理、容量淘汰与闲置过期是独立触发条件。内存默认清理范围外缓存；磁盘默认不因离窗删除原图。自动过期开关不关闭范围清理或容量整理；正在使用的内容可能使磁盘暂时超额。")
                ExperienceHint("页面资料间隔 0＝不复用已完成结果，进行中的请求仍合并。允许先显示旧快照再更新；更新失败保留旧内容。关闭资料缓存不会删除历史、收藏和离线章节。")
                ExperienceHint("预读调度与缓存删除不同：离开窗口取消未完成任务；已完成图片仅在相应清理策略允许且无人使用时移除。范围清理不等于立刻清空用量，阅读记录、收藏和离线章节不受影响。")
            }
        }

        if (expanded == "resources") ExperienceCategorySection("设备保护", Icons.Outlined.Shield,
            modified = experienceDeviceCustom(custom)) {
            SettingsToggle("计费网络也可预取", custom.allowMeteredPrefetch, Icons.Outlined.NetworkCheck) { change(custom.copy(allowMeteredPrefetch = it)) }
            SettingsToggle("低电量减少后台工作", custom.batteryProtection, Icons.Outlined.BatterySaver) { change(custom.copy(batteryProtection = it)) }
            val manualRates = if (platformKind == PlatformKind.ANDROID) usage.resources.supportedRefreshRates else emptyList()
            val choices = listOf<Pair<RefreshPreference?, String>>(
                null to "自动", RefreshPreference.SYSTEM to "系统", RefreshPreference.INTERACTION to "交互") +
                if (manualRates.isNotEmpty() || custom.refresh == RefreshPreference.MANUAL) listOf(RefreshPreference.MANUAL to "指定") else emptyList()
            SettingsChoices(choices, custom.refresh) { change(custom.copy(refresh = it)) }
            ExperienceReveal(custom.refresh == RefreshPreference.MANUAL) {
                if (manualRates.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    manualRates.forEach { rate ->
                        MotionTextButton(onClick = { change(custom.copy(refreshHz = rate)) },
                            enabled = active && custom.refresh == RefreshPreference.MANUAL,
                            modifier = Modifier.heightIn(min = 44.dp)) {
                            Text(rate.toString() + " Hz" + if (custom.refreshHz == rate) " ✓" else "")
                        }
                    }
                } else ExperienceHint("设备暂未提供可选刷新率，已保留指定请求")
            }
            ExperienceBudgetRow("预览刷新请求", budget.refreshHz?.let { it.toString() + " Hz" }
                ?: if (budget.preferHighRefresh) "优先高刷" else "跟随系统")

            ExperienceHint("实际刷新率由设备和系统决定。")
            ExperienceTools("resources", "设备与资源", active && expanded == "resources", detail, ::toggleDetail,
                experienceDeviceCustom(custom), onRestore = {
                    closeEditor(); change(custom.copy(allowMeteredPrefetch = false, batteryProtection = true, refresh = null, refreshHz = null,
                        runtime = resetExperienceRuntime(custom.runtime, ExperienceRuntimeGroup.DEVICE)))
                }, extra = {
                    ExperienceRuntimeSettings(ExperienceRuntimeGroup.DEVICE, custom, budget, appliedBudget, usage, store,
                        editor, active && expanded == "resources" && detail == "resources-advanced", ::change)
                }) {
                ExperienceHint("自动策略根据设备能力和系统资源调整，手动设置会保存。")
            }
        }
    }
}

@Composable
private fun ExperienceRuntimeSettings(group: ExperienceRuntimeGroup, custom: ExperienceOverrides,
    budget: ExperienceBudget, currentBudget: ExperienceBudget, usage: ExperienceUsage, store: ExperiencePolicyStore,
    editor: ExperienceEditor, active: Boolean, onChange: (ExperienceOverrides) -> Unit) {
    ExperienceRuntimeField.entries.filter { it.group == group && it != ExperienceRuntimeField.NEXT_CHAPTER }.forEach { field ->
        key(field) {
            val section = when (field) {
                ExperienceRuntimeField.PREDICTION -> "自动窗口"
                ExperienceRuntimeField.PREFETCH_RETRIES -> "失败后重试"
                ExperienceRuntimeField.PREVIEW_WIDTH -> "预览尺寸"
                ExperienceRuntimeField.ANIME_DISCOVERY_READ -> "番剧与榜单"
                ExperienceRuntimeField.MANGA_LIST_READ -> "漫画"
                ExperienceRuntimeField.DOUBAN_SEARCH_READ -> "豆瓣"
                ExperienceRuntimeField.GAL_CATALOG_READ -> "游戏发现与榜单"
                ExperienceRuntimeField.NOVEL_FEED_READ -> "轻小说"
                else -> null
            }
            if (section != null) Text(section, Modifier.padding(top = 12.dp, bottom = 2.dp),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val supported = platformKind != PlatformKind.ANDROID ||
                field != ExperienceRuntimeField.TILE_DECODES && field != ExperienceRuntimeField.FALLBACK_PIXELS
            val automaticBudget = remember(custom, budget, field) {
                store.previewBudget(custom.copy(runtime = field.withValue(custom.runtime, null)), budget.mode)
            }
            val default = field.effectiveValue(automaticBudget, usage)
            val shortcut = field.semanticMaximum ?: when (field.unit) {
                "px" -> 2048; "MiB" -> 1024; "Mpx" -> 64; "秒" -> 120; "毫秒" -> 60_000; "分钟" -> 60; "页" -> 24; else -> 16
            }
            ExperienceLiveNumber(field.label, field.value(custom.runtime), default,
                field.minimum..maxOf(field.minimum, shortcut), field.unit, editor, active && supported,
                effective = field.effectiveValue(currentBudget, usage), automaticLabel = if (field.followsAutomatic) "自动预算" else "默认值",
                semanticMaximum = field.semanticMaximum) { value ->
                onChange(custom.copy(runtime = field.withValue(custom.runtime, value)))
            }
            if (!supported) ExperienceHint("Android由原生图片引擎管理；保留其他平台的配置。")
            if (editor.field == field.label) ExperienceHint(field.help)
            when (field) {
                ExperienceRuntimeField.IMAGE_CONNECT -> ExperienceTransportLimit(custom.runtime.imageConnectSeconds.toLong() * 1_000L)
                ExperienceRuntimeField.IMAGE_TOTAL -> ExperienceTransportLimit(custom.runtime.imageTotalMinutes.toLong() * 60_000L)
                else -> Unit
            }
        }
    }
}

@Composable
private fun ExperienceRecoverySettings(custom: ExperienceOverrides, currentBudget: ExperienceBudget,
    editor: ExperienceEditor, active: Boolean, onChange: (ExperienceOverrides) -> Unit) {
    val p = custom.recovery
    val actual = currentBudget.recovery
    fun update(value: dev.mangaflow.reader.ReaderRecoveryPreferences) = onChange(custom.copy(recovery = value))
    ExperienceLiveNumber("连续失败", p.consecutiveFailures, 3, 1..12, "页", editor, active,
        effective = actual.consecutiveFailures) { update(p.copy(consecutiveFailures = it ?: 3)) }
    ExperienceLiveNumber("失败观察窗口", p.failureWindow, 6, 1..24, "页", editor, active,
        effective = actual.failureWindow) { update(p.copy(failureWindow = it ?: 6)) }
    ExperienceLiveNumber("窗口内失败", p.failuresInWindow, 3, 1..12, "页", editor, active,
        effective = actual.failuresInWindow) { update(p.copy(failuresInWindow = it ?: 3)) }
    if (p.failuresInWindow > p.failureWindow) ExperienceHint("窗口阈值大于窗口页数，此条件不会触发；连续失败条件仍独立生效。")
    ExperienceLiveNumber("切源冷却", p.switchCooldownSeconds, 60, 0..300, "秒", editor, active,
        effective = actual.switchCooldownSeconds) { update(p.copy(switchCooldownSeconds = it ?: 60)) }
    ExperienceLiveNumber("备用重试", p.standbyRetryCount, 2, 0..8, "次", editor, active,
        effective = actual.standbyRetryCount) { update(p.copy(standbyRetryCount = it ?: 2)) }
    ExperienceLiveNumber("备用重试间隔", p.standbyRetryDelaySeconds, 30, 0..120, "秒", editor, active,
        effective = actual.standbyRetryDelaySeconds) { update(p.copy(standbyRetryDelaySeconds = it ?: 30)) }
    ExperienceLiveNumber("备用目录等待", p.manifestTimeoutSeconds, 25, 1..120, "秒", editor, active,
        effective = actual.manifestTimeoutSeconds) { update(p.copy(manifestTimeoutSeconds = it ?: 25)) }
    ExperienceLiveNumber("图片无新字节等待", p.imageTimeoutSeconds, 45, 1..180, "秒", editor, active,
        effective = (effectiveImageTransportTimeoutMillis(actual.imageTimeoutSeconds.toLong() * 1_000L) / 1_000L).toInt()) {
        update(p.copy(imageTimeoutSeconds = it ?: 45))
    }
    ExperienceTransportLimit(p.imageTimeoutSeconds.toLong() * 1_000L)
    ExperienceLiveNumber("慢加载提示", p.slowLoadSeconds, 8, 1..60, "秒", editor, active,
        effective = actual.slowLoadSeconds) { update(p.copy(slowLoadSeconds = it ?: 8)) }
    ExperienceHint("自动补页使用已经确认的同页关系。排队、取消和资源暂停不计坏页；未对齐的版本先手动确认。整章自动切源还要求目标图可显示。")
}

@Composable
private fun ExperienceTransportLimit(requestedMillis: Long) {
    val limit = imageTransportTimeoutLimitMillis
    if (limit != null && requestedMillis > limit)
        ExperienceHint("保留输入值；此平台图片网络接口实际使用上限 ${limit}ms（约24.9天）。")
}

private fun resetExperienceRuntime(value: ExperienceRuntimePreferences, group: ExperienceRuntimeGroup): ExperienceRuntimePreferences =
    ExperienceRuntimeField.entries.filter { it.group == group }.fold(value) { current, field -> field.withValue(current, null) }

private fun runtimeModified(value: ExperienceRuntimePreferences, group: ExperienceRuntimeGroup): Boolean =
    ExperienceRuntimeField.entries.any { it.group == group && it.value(value) != it.value(ExperienceRuntimePreferences()) }


internal class ExperienceEditor {
    var field by mutableStateOf<String?>(null)
    var pending by mutableStateOf(false)
    var accept: (() -> Boolean)? = null
    // One edit buffer survives changes between the narrow and wide workspace.
    val input = mutableStateOf("")
    val position = mutableFloatStateOf(0f)
    var sliderMaximum by mutableIntStateOf(0)
    val invalidInput = mutableStateOf(false)
    fun clear() { field = null; pending = false; accept = null }
}

/** The same retained reveal/measurement owner used by SettingsDisclosure. */
@Composable
internal fun ExperienceReveal(expanded: Boolean, content: @Composable ColumnScope.() -> Unit) {
    val motion = LocalMotionEnabled.current
    val reveal = animateFloatAsState(if (expanded) 1f else 0f,
        if (motion) tween(MangaMotion.Content, easing = MangaMotion.EnterEasing) else snap(), label = "experience-edit")
    Column(Modifier.fillMaxWidth().clipToBounds().motionInputGate(expanded)
        .layout { measurable, constraints ->
            if (reveal.value <= 0f) layout(constraints.minWidth.coerceAtLeast(0), 0) {}
            else {
                val body = measurable.measure(constraints.copy(minHeight = 0))
                layout(body.width, (body.height * reveal.value).toInt().coerceAtLeast(0)) { body.placeRelative(0, 0) }
            }
        }.graphicsLayer { alpha = reveal.value },
        verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
}

@Composable
private fun ExperienceDownloadBudget(configured: Int?, applied: Int, unit: String) {
    val setting = configured?.let { "手动 $it $unit" } ?: "跟随自动"
    ExperienceHint("$setting · 生效预算 $applied $unit")
}

/** The experience dialog saves immediately; other consumers retain explicit numeric acceptance. */
@Composable
private fun ExperienceLiveNumber(title: String, value: Int?, automatic: Int?, range: IntRange, unit: String,
    editor: ExperienceEditor, active: Boolean, effective: Int? = null, automaticLabel: String = "模式目标",
    semanticMaximum: Int? = null, automaticDisplay: String? = null, allowUnlimited: Boolean = false,
    onChange: (Int?) -> Unit) {
    ExperienceNumber(title, value, automatic, range, unit, editor, active, effective, automaticLabel,
        semanticMaximum, liveSlider = true, automaticDisplay = automaticDisplay, allowUnlimited = allowUnlimited, onChange = onChange)
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun ExperienceNumber(title: String, value: Int?, automatic: Int?, range: IntRange, unit: String,
    editor: ExperienceEditor, active: Boolean, effective: Int? = null, automaticLabel: String = "模式目标",
    semanticMaximum: Int? = null, liveSlider: Boolean = false, automaticDisplay: String? = null,
    allowUnlimited: Boolean = false, onChange: (Int?) -> Unit) {
    val colors = MaterialTheme.colorScheme
    // The unlimited marker never enters a draft text field or the slider's floating-point scale.
    val unlimited = allowUnlimited && value == UNLIMITED_PREFETCH
    val selected = if (unlimited) null else (value ?: effective?.takeUnless { allowUnlimited && it == UNLIMITED_PREFETCH } ?: automatic)
    // An automatic byte budget can be fractional; do not truncate 30.7 MB into a competing 30 MB label.
    val displayed = if (value == null) automaticDisplay ?: selected?.toString() else selected?.toString()
    val displayedWithUnit = when {
        unlimited -> "不设上限"
        allowUnlimited && value == 0 -> "关闭"
        allowUnlimited && value == null && selected == 0 -> if (automatic == 0) "自动 · 关闭" else "自动 · 暂缓"
        selected == null -> displayed
        else -> displayed?.let { "$it $unit" }
    }
    // A stronger desktop or phone profile can exceed the original slider shortcuts.
    val shortcutEnd = if (allowUnlimited && automatic != null && automatic != UNLIMITED_PREFETCH)
        maxOf(range.last, automatic) else range.last
    val current = when {
        unlimited -> shortcutEnd
        allowUnlimited -> (selected ?: range.first).coerceIn(range.first, shortcutEnd)
        else -> (selected ?: range.first).coerceAtLeast(range.first)
    }
    val editing = active && editor.field == title
    val desktop = platformKind == PlatformKind.DESKTOP
    val fieldFocus = remember { FocusRequester() }
    val valueFocus = remember { FocusRequester() }
    LaunchedEffect(desktop, editing) {
        if (desktop && editing) {
            withFrameNanos { }
            fieldFocus.requestFocus()
        }
    }
    // Freeze the shortcut scale for this edit: saving a step must not move the thumb's
    // coordinate system, especially after a manually entered value exceeds the shortcut.
    val sliderMaximum = if (editing) maxOf(range.last, editor.sliderMaximum) else maxOf(shortcutEnd, current)
    val focus = LocalFocusManager.current
    var draft by editor.input
    var sliding by editor.position
    var invalid by editor.invalidInput
    fun acceptsInput() = active && editor.field == title
    fun choosePreset(choice: Int?) {
        if (!acceptsInput()) return
        editor.clear()
        focus.clearFocus(force = true)
        onChange(choice)
    }
    fun commit(): Boolean {
        if (!acceptsInput()) return false
        val parsed = draft.toIntOrNull()
        if (!editor.pending && parsed == selected) {
            editor.clear()
            focus.clearFocus(force = true)
            return true
        }
        if (parsed == null || parsed < range.first || (semanticMaximum != null && parsed > semanticMaximum)) { invalid = true; return false }
        if (allowUnlimited && parsed == UNLIMITED_PREFETCH) {
            draft = ""
            choosePreset(UNLIMITED_PREFETCH)
            return true
        }
        val accepted = parsed
        draft = accepted.toString()
        sliding = accepted.toFloat()
        invalid = false
        onChange(accepted)
        editor.clear()
        focus.clearFocus(force = true)
        return true
    }
    SideEffect { if (editing) editor.accept = { commit() } }
    Column(Modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val availableWidth = maxWidth
            val stacked = availableWidth < 300.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
            val valueControl: @Composable () -> Unit = {
                MotionTextButton(onClick = {
                    if (active && (editing || !editor.pending || editor.accept?.invoke() == true)) {
                        focus.clearFocus(force = true)
                        if (editing) editor.clear() else {
                            draft = selected?.toString().orEmpty()
                            sliding = current.toFloat()
                            editor.sliderMaximum = maxOf(shortcutEnd, current)
                            invalid = false
                            editor.clear()
                            editor.field = title
                        }
                    }
                }, enabled = active, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    modifier = Modifier.widthIn(max = availableWidth).heightIn(min = 44.dp).focusRequester(valueFocus)
                        .semantics(mergeDescendants = true) {
                        contentDescription = title + "，" + (displayedWithUnit ?: "自动值尚未知") +
                            (if (value == null) "，跟随" + automaticLabel else "，手动值") +
                            (if (editing) "，点击收起编辑" else "，点击编辑")
                    }) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(displayedWithUnit ?: "—", Modifier.weight(1f, fill = false),
                                style = MaterialTheme.typography.bodyMedium, color = if (editing || value != null) colors.primary else colors.onSurface)
                            Icon(if (editing) Icons.Outlined.Close else if (value == null) (if (liveSlider) Icons.Outlined.AutoMode else Icons.Outlined.Sync) else Icons.Outlined.ChevronRight,
                                null, Modifier.size(14.dp), tint = if (editing || value != null) colors.primary else colors.onSurfaceVariant)
                        }
                    }
                }
            }
            if (stacked) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.bodyMedium)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { valueControl() }
                }
            } else Row(Modifier.fillMaxWidth().heightIn(min = 44.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                valueControl()
            }
        }
        ExperienceReveal(editing) {
            if (allowUnlimited) FlowRow(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf<Pair<Int?, String>>(null to "自动", 0 to "关闭", UNLIMITED_PREFETCH to "不设上限").forEach { (choice, label) ->
                    val currentChoice = value == choice
                    MotionTextButton(onClick = { choosePreset(choice) }, enabled = editing,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.heightIn(min = 44.dp).semantics(mergeDescendants = true) {
                            contentDescription = "$title，$label"
                            stateDescription = if (currentChoice) "已选择" else "未选择"
                        }) {
                        if (currentChoice) Icon(Icons.Outlined.Check, null, Modifier.size(16.dp))
                        Text(label, style = MaterialTheme.typography.labelLarge,
                            color = if (currentChoice) colors.primary else colors.onSurfaceVariant)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BasicTextField(draft, onValueChange = {
                    if (acceptsInput() && it.length <= Int.MAX_VALUE.toString().length && it.all(Char::isDigit)) {
                        draft = it; invalid = false; editor.pending = draft != selected?.toString().orEmpty()
                    }
                }, singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                    cursorBrush = SolidColor(colors.primary),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { commit() }),
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp).focusRequester(fieldFocus)
                        .onPreviewKeyEvent { event ->
                            if (!desktop || !editing || event.type != KeyEventType.KeyDown) false else when (event.key) {
                                Key.Enter -> { if (commit()) valueFocus.requestFocus(); true }
                                Key.Escape -> { editor.clear(); valueFocus.requestFocus(); true }
                                else -> false
                            }
                        }.clip(RoundedCornerShape(10.dp))
                        .background(colors.onSurface.copy(alpha = .045f)).padding(horizontal = 10.dp, vertical = 12.dp)
                        .semantics { contentDescription = title + "数值，单位" + unit },
                    decorationBox = { input ->
                        Box {
                            if (draft.isEmpty()) Text("输入数值", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                            input()
                        }
                    })
                Text(unit, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                MotionTextButton(onClick = { commit() }, enabled = editing,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    modifier = Modifier.heightIn(min = 44.dp).semantics {
                        contentDescription = "保存" + title + "数值"
                    }) {
                    Icon(Icons.Outlined.Check, "保存数值", Modifier.size(18.dp))
                }
                if (!allowUnlimited) MotionIconButton(onClick = { choosePreset(null) },
                    enabled = editing, modifier = Modifier.size(44.dp), tooltip = "恢复" + title + "跟随" + automaticLabel) {
                    Icon(Icons.Outlined.Sync, "恢复" + title + "跟随" + automaticLabel, Modifier.size(18.dp))
                }
            }
            if (semanticMaximum != null) Text(range.first.toString() + "–" + semanticMaximum + " " + unit,
                style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            if (invalid) Text(if (semanticMaximum != null) "请输入 " + range.first + "–" + semanticMaximum + " 的整数"
                else "请输入不小于 " + range.first + " 的有效整数", style = MaterialTheme.typography.labelSmall,
                color = colors.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            MotionSlider(sliding, onValueChange = {
                if (acceptsInput()) {
                    val accepted = it.roundToInt().coerceAtLeast(range.first)
                    sliding = accepted.toFloat()
                    draft = accepted.toString()
                    invalid = false
                    editor.pending = !liveSlider && draft != selected?.toString().orEmpty()
                    if (liveSlider) onChange(accepted)
                }
            }, valueRange = range.first.toFloat()..sliderMaximum.toFloat(), onValueChangeFinished = {
                // Live experience steps are already saved. Other consumers retain their local
                // numeric buffer until the check/IME Done action accepts it.
            }, formatValue = { it.roundToInt().toString() + " " + unit },
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = title + "滑块" })
            if (liveSlider) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(range.first.toString() + " " + unit, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                Text(sliderMaximum.toString() + " " + unit, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
            if (liveSlider) ExperienceHint(if (semanticMaximum == null) "拖动即保存，也可输入更大的数值。" else "拖动即保存。")
        }
    }
}

/** Existing icon presses and retained disclosure share one local, fixed-height tool row. */
@Composable
private fun ExperienceTools(key: String, title: String, active: Boolean, detail: String?, onDetail: (String) -> Unit,
    modified: Boolean, onRestore: () -> Unit, extraLabel: String = "高级参数",
    extraIcon: ImageVector = Icons.Outlined.Tune, extra: (@Composable ColumnScope.() -> Unit)? = null,
    help: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val helpOpen = detail == key + "-help"
    val extraOpen = detail == key + "-advanced"
    Column(Modifier.fillMaxWidth().motionInputGate(active)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            MotionTextButton(onClick = { onDetail(key + "-help") }, enabled = active,
                modifier = Modifier.heightIn(min = 44.dp).semantics { stateDescription = if (helpOpen) "已展开" else "已收起" },
                contentPadding = PaddingValues(horizontal = 6.dp)) {
                Icon(Icons.Outlined.Info, null, Modifier.size(16.dp))
                Text("说明", Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelSmall)
            }
            if (extra != null) MotionTextButton(onClick = { onDetail(key + "-advanced") }, enabled = active,
                modifier = Modifier.heightIn(min = 44.dp).semantics { stateDescription = if (extraOpen) "已展开" else "已收起" },
                contentPadding = PaddingValues(horizontal = 6.dp)) {
                Icon(extraIcon, null, Modifier.size(16.dp))
                Text(extraLabel, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelSmall)
                Icon(if (extraOpen) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(14.dp))
            }
            Spacer(Modifier.weight(1f))
            MotionSwap(modified, Modifier.size(44.dp)) { shown ->
                if (shown) MotionIconButton(onClick = onRestore, enabled = active && modified,
                    modifier = Modifier.size(44.dp), tooltip = "恢复" + title + "默认设置") {
                    Icon(Icons.Outlined.RestartAlt, "恢复" + title + "默认设置", Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                }
            }
        }
        ExperienceReveal(extraOpen) { extra?.invoke(this) }
        ExperienceReveal(helpOpen, help)
    }
}

private fun experienceReadingCustom(value: ExperienceOverrides) =
    value.prefetchMode != PrefetchMode.SMART || value.ahead != null || value.behind != null ||
        !value.crossChapter || !value.browseWarmup || value.decodedPrefetchPages != null || value.readerStatusPlacement != ReaderStatusPlacement.BOTTOM || runtimeModified(value.runtime, ExperienceRuntimeGroup.READING)

private fun experienceParallelCustom(value: ExperienceOverrides) =
    value.readerRequests != null || value.resolveRequests != null || value.prefetchRequests != null ||
        value.decodeRequests != null || value.downloadPages != null || value.sourcePages != null || value.chapters != null || runtimeModified(value.runtime, ExperienceRuntimeGroup.PARALLEL)

private fun experienceDownloadCustom(value: ExperienceOverrides) = !value.yieldToReading || !value.allowBackgroundDownloads ||
    runtimeModified(value.runtime, ExperienceRuntimeGroup.BACKGROUND)

private fun experienceCacheCustom(value: ExperienceOverrides) = value.memoryMiB != null || value.diskMiB != null || value.prefetchMiB != null ||
    value.contentCache != ContentCachePreferences() || !value.runtime.automaticCleanup || value.runtime.evictionOrder != CacheEvictionOrder.UNUSED_FIRST ||
    runtimeModified(value.runtime, ExperienceRuntimeGroup.CACHE)

private fun experienceSourceCustom(value: ExperienceOverrides) = value.sourceRecovery != null || value.standbySources != null ||
    value.standbyMiB != null || value.standbyPages != 3 || !value.standbyMemoryWarmup ||
    value.recovery != dev.mangaflow.reader.ReaderRecoveryPreferences() || runtimeModified(value.runtime, ExperienceRuntimeGroup.SOURCES)

private fun experienceDeviceCustom(value: ExperienceOverrides) = value.allowMeteredPrefetch || !value.batteryProtection || value.refresh != null ||
    value.refreshHz != null || runtimeModified(value.runtime, ExperienceRuntimeGroup.DEVICE)

private fun sourceRecoveryLabel(value: SourceRecoveryMode) = when (value) {
    SourceRecoveryMode.OFF -> "按需切源"
    SourceRecoveryMode.BALANCED -> "稳健预热"
    SourceRecoveryMode.AGGRESSIVE -> "积极预热"
}

@Composable
private fun ExperienceBudgetRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(1.25f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
    }
}
@Composable
private fun ExperienceHint(value: String) = Text(value, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
internal fun experienceModeLabel(mode: ExperienceMode) = when (mode) { ExperienceMode.AUTO -> "自动"; ExperienceMode.ECO -> "节能"; ExperienceMode.PERFORMANCE -> "流畅优先" }
internal fun experienceCacheSize(bytes: Long): String = when {
    bytes >= 1024L * EXPERIENCE_MIB -> ((bytes.toDouble() / (1024L * EXPERIENCE_MIB) * 10).roundToInt() / 10.0).toString() + " GB"
    bytes >= EXPERIENCE_MIB -> ((bytes.toDouble() / EXPERIENCE_MIB * 10).roundToInt() / 10.0).toString() + " MB"
    else -> (bytes.coerceAtLeast(0L) / 1024L).toString() + " KB"
}

package dev.mangaflow.enhancement.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.anime.player.AnimePlayerState
import dev.mangaflow.anime.player.AnimeVideoEnhancementPhase
import dev.mangaflow.anime.ui.AnimeGlassIcon
import dev.mangaflow.anime.ui.AnimeGlassLabel
import dev.mangaflow.anime.ui.AnimeTextField
import dev.mangaflow.anime.ui.desktopMotionStatus
import dev.mangaflow.enhancement.*
import dev.mangaflow.enhancement.engine.EnhancementEngineIds
import dev.mangaflow.enhancement.engine.EngineInventory
import dev.mangaflow.experience.PlaybackDeviceReading
import dev.mangaflow.experience.playbackDeviceReadings
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.windowsPlatform
import dev.mangaflow.ui.CompactGlassPopover
import dev.mangaflow.ui.CompactMenuAction
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionSwitchThumb
import dev.mangaflow.ui.motion.MotionTabContent
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class DockEffect { PICTURE, FRAMES }

@Composable
internal fun AnimeEnhancementDock(
    observations: State<AnimePlayerState>, sessionKey: String, backdrop: HazeState, interactive: Boolean,
    onInteraction: () -> Unit, onHoldControls: (Boolean) -> Unit, onPopupShortcut: (KeyEvent) -> Boolean,
) {
    val context = LocalMangaContext.current
    val center = remember(context) { EnhancementCenter.get(context) }
    val defaults by center.settings.state.collectAsStateWithLifecycle()
    val sessions by center.settings.sessions.collectAsStateWithLifecycle()
    val policy = remember(center, defaults, sessions, sessionKey) { center.settings.policy(EnhancementContent.ANIME, sessionKey) }
    val scope = rememberCoroutineScope()
    var pending by remember(sessionKey) { mutableStateOf(false) }
    var notice by remember(sessionKey) { mutableStateOf<String?>(null) }
    var expanded by remember(sessionKey) { mutableStateOf<DockEffect?>(null) }
    var editingFps by remember(sessionKey) { mutableStateOf(false) }
    val reportHold by rememberUpdatedState(onHoldControls)
    LaunchedEffect(interactive) { if (!interactive) expanded = null }
    DisposableEffect(expanded != null && interactive) {
        reportHold(expanded != null && interactive)
        onDispose { reportHold(false) }
    }

    fun change(update: (EnhancementPolicy) -> EnhancementPolicy) {
        if (!interactive || pending || animeEnhancementSessionKey(observations.value) != sessionKey) return
        onInteraction()
        val saved = center.settings.policy(EnhancementContent.ANIME, sessionKey)
        val next = update(saved)
        if (next == saved) return
        pending = true
        notice = null
        val receipt = center.savePolicy(EnhancementContent.ANIME, next, sessionKey)
        scope.launch {
            try {
                if (!receipt.await()) notice = "设置未保存，请重试"
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                notice = "设置未保存，请重试"
            } finally {
                pending = false
            }
        }
    }

    val pictureOn = policy.realtimeEnhancementEnabled && policy.tier != QualityTier.ORIGINAL
    val framesOn = policy.realtimeInterpolationEnabled && policy.frameMode != FrameMode.ORIGINAL
    val signals = animeEnhancementSignals(observations, sessionKey, policy)
    val pictureScale by remember(observations, sessionKey, signals.picture) {
        derivedStateOf {
            val playback = observations.value
            val effect = playback.videoEnhancement
            if (!signals.picture.showing || animeEnhancementSessionKey(playback) != sessionKey || playback.playbackSuppressed ||
                effect.phase != AnimeVideoEnhancementPhase.ACTIVE) null
            else effect.shaderScale ?: effect.outputWidth?.takeIf { it > 0 }?.let { outputWidth ->
                val width = effect.inputWidth?.takeIf { it > 0 } ?: return@let null
                (outputWidth / width).takeIf { it > 0 && outputWidth % width == 0 }
            }
        }
    }
    val pictureStatus by remember(observations, sessionKey, signals.picture) {
        derivedStateOf {
            val playback = observations.value
            val effect = playback.videoEnhancement
            when {
                animeEnhancementSessionKey(playback) != sessionKey -> ""
                signals.picture.showing -> effect.detail ?: signals.picture.label
                effect.phase == AnimeVideoEnhancementPhase.UNAVAILABLE -> effect.detail ?: "当前画质增强未生效"
                effect.phase == AnimeVideoEnhancementPhase.FAILED -> effect.detail ?: "画质增强失败"
                else -> signals.picture.label
            }
        }
    }
    val frameStatus by remember(observations, sessionKey, signals.frames, policy) {
        derivedStateOf {
            val playback = observations.value
            if (animeEnhancementSessionKey(playback) != sessionKey) ""
            else {
                val result = playback.realtimeMotion
                when (result?.phase) {
                    AnimeVideoEnhancementPhase.UNAVAILABLE, AnimeVideoEnhancementPhase.FAILED ->
                        result.detail ?: playback.desktopMotionStatus()
                    else -> when {
                        windowsPlatform -> playback.windowsMotionReceipt(policy, signals.frames)
                        signals.frames.showing -> playback.desktopMotionStatus()
                        else -> signals.frames.label
                    }
                }
            }
        }
    }
    val outputRate by remember(observations, sessionKey, signals.frames) {
        derivedStateOf {
            val playback = observations.value
            playback.frameMetrics?.outputFps?.takeIf {
                signals.frames.showing && it.isFinite() && it > 0.0 &&
                    animeEnhancementSessionKey(playback) == sessionKey && playback.isPlaying &&
                    !playback.playbackSuppressed && playback.realtimeMotion?.phase == AnimeVideoEnhancementPhase.ACTIVE
            }?.roundToInt()
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        DockEffectControl(
            label = "画质增强", on = pictureOn, signal = signals.picture,
            status = if (pictureOn) pictureStatus else "已关闭",
            enabled = interactive && !pending, settingsEnabled = interactive, expanded = expanded == DockEffect.PICTURE,
            backdrop = backdrop, onPopupShortcut = onPopupShortcut, onToggle = {
                change { saved -> saved.copy(
                    tier = if (!pictureOn && saved.tier == QualityTier.ORIGINAL) QualityTier.BALANCED else saved.tier,
                    realtimeEnhancementEnabled = !pictureOn,
                    preparation = if (pictureOn) saved.preparation else saved.preparation + PreparationMode.IMMEDIATE,
                ) }
            }, onExpand = {
                onInteraction()
                expanded = DockEffect.PICTURE.takeUnless { expanded == it }
            }, onDismiss = { if (expanded == DockEffect.PICTURE) expanded = null },
        ) {
            val inventory by center.inventory.collectAsStateWithLifecycle()
            DockPictureOptions(policy, inventory, pictureOn, pictureStatus, pictureScale, notice, pending, ::change)
        }
        Spacer(Modifier.width(3.dp))
        DockEffectControl(
            label = "补帧", on = framesOn, signal = signals.frames, frames = true,
            status = if (framesOn) frameStatus else "已关闭",
            enabled = interactive && !pending, settingsEnabled = interactive, expanded = expanded == DockEffect.FRAMES,
            backdrop = backdrop, onPopupShortcut = { !editingFps && onPopupShortcut(it) }, onToggle = {
                change { saved -> saved.copy(
                    frameMode = if (!framesOn && saved.frameMode == FrameMode.ORIGINAL) FrameMode.DOUBLE else saved.frameMode,
                    realtimeInterpolationEnabled = !framesOn,
                    preparation = if (framesOn) saved.preparation else saved.preparation + PreparationMode.IMMEDIATE,
                ) }
            }, onExpand = {
                onInteraction()
                expanded = DockEffect.FRAMES.takeUnless { expanded == it }
            }, onDismiss = { if (expanded == DockEffect.FRAMES) expanded = null },
        ) {
            val inventory by center.inventory.collectAsStateWithLifecycle()
            DockFrameOptions(policy, inventory, framesOn, frameStatus, outputRate, notice, pending, ::change,
                onFpsFocus = { editingFps = it })
        }
        PlaybackUsageMeter(interactive, Modifier.padding(start = 8.dp, end = 4.dp))
    }
}

@Composable
private fun PlaybackUsageMeter(active: Boolean, modifier: Modifier = Modifier) {
    val samples = remember(active) { if (active) playbackDeviceReadings() else emptyFlow() }
    val reading by samples.collectAsStateWithLifecycle(initialValue = PlaybackDeviceReading())
    val meterStyle = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
    val cpu = reading.cpuPercent?.let { "${it.roundToInt()}%" } ?: "—"
    val gpu = reading.gpu?.percent?.let { "${it.roundToInt()}%" } ?: "—"
    Column(modifier.widthIn(min = 58.dp).semantics {
        contentDescription = "Kayo 进程 CPU $cpu，GPU ${reading.gpu?.name.orEmpty()} $gpu"
    }, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        AnimeGlassLabel("CPU $cpu", style = meterStyle, maxLines = 1)
        AnimeGlassLabel("GPU $gpu", style = meterStyle, maxLines = 1)
    }
}

@Composable
private fun DockEffectControl(
    label: String, on: Boolean, signal: EnhancementSignal, status: String, enabled: Boolean,
    frames: Boolean = false,
    settingsEnabled: Boolean, expanded: Boolean, backdrop: HazeState, onToggle: () -> Unit,
    onExpand: () -> Unit, onDismiss: () -> Unit, onPopupShortcut: (KeyEvent) -> Boolean,
    options: @Composable ColumnScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Box {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.clip(RoundedCornerShape(8.dp))
                .toggleable(on, enabled = enabled, role = Role.Switch, interactionSource = interaction,
                    indication = null, onValueChange = { onToggle() })
                .motionPress(interaction, enabled = enabled, pressedScale = .98f)
                .heightIn(min = 42.dp).padding(horizontal = 4.dp)
                .semantics { stateDescription = status },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AnimeGlassLabel(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                MotionSwitchThumb(on, interaction)
            }
            val description = "${label}设置，" + when {
                !on -> "已关闭"
                windowsPlatform && frames -> status.ifBlank { signal.label }
                else -> signal.label
            }
            Box {
                MotionIconButton(onClick = onExpand, enabled = settingsEnabled, tooltip = description,
                    modifier = Modifier.width(32.dp).height(42.dp), releaseAccent = !windowsPlatform) {
                    AnimeGlassIcon(Icons.Outlined.ExpandMore, description, Modifier.size(17.dp))
                }
                EnhancementReceipt(signal, Modifier.align(Alignment.TopEnd).padding(top = 1.dp, end = 1.dp), frames)
            }
        }
        CompactGlassPopover(visible = expanded && settingsEnabled, backdrop = backdrop,
            onDismiss = onDismiss, aboveAnchor = true, maximumWidth = 310.dp, maximumHeight = 446.dp,
            onPopupShortcut = onPopupShortcut, content = options)
    }
}

@Composable
private fun DockPictureOptions(
    policy: EnhancementPolicy, inventory: EngineInventory, enabled: Boolean, status: String, scale: Int?,
    notice: String?, pending: Boolean, change: ((EnhancementPolicy) -> EnhancementPolicy) -> Unit,
) {
    var choosingModel by remember { mutableStateOf(false) }
    val selectedModel = policy.forAnimePlayback(inventory).modelId
    val modelArrival = rememberModelArrival(policy.modelId ?: policy.animePresetModels)
    val selected = inventory.models.firstOrNull { it.id == selectedModel }?.title
        ?: inventory.engines.firstOrNull { it.id == selectedModel }?.title
        ?: if (selectedModel == null) policy.tier.label else "所选模型不可用"
    DockModelPage(choosingModel) { showModels ->
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (showModels) {
                CompactMenuAction(Icons.Outlined.ArrowBack, "画质模型") { choosingModel = false }
                AnimeQuickPictureModelChoices(inventory, policy, !pending) { id ->
                    change { saved -> selectPictureModel(saved, inventory, id) ?: saved }
                    choosingModel = false
                }
            } else {
                Text("画质增强", style = MaterialTheme.typography.titleSmall)
                EnhancementQuiet("所选模型按这部番剧保存")
                EnhancementQuiet(if (!enabled) "已关闭" else listOfNotNull(status, scale?.let { "实测 $it×" }).joinToString(" · "))
                Box(modelArrival) {
                    AnimeEnhancementNavigation(Icons.Outlined.Memory, "所选模型", selected, enabled = !pending) { choosingModel = true }
                }
                val center = EnhancementCenter.get(LocalMangaContext.current)
                val progress by center.engineProgress.collectAsStateWithLifecycle()
                DesktopCombination(policy, inventory, progress, !pending, { center.installEngine(it) }) { choice ->
                    change { saved -> if (saved == policy) choice else saved }
                }
                val scales = enhancementOutputScales(EnhancementContent.ANIME, policy, inventory)
                if (scales.isNotEmpty()) {
                    Text("倍率", style = MaterialTheme.typography.labelMedium)
                    EnhancementChoices(scales, policy.scale, label = { "$it×" }, onSelect = { requested ->
                        change { it.copy(scale = requested) }
                    }, description = "画质倍率")
                }
                if (enabled) EnhancementQuiet("帧预算按片源帧率自动计算，持续超预算会降低处理负载。")
            }
            notice?.let { EnhancementQuiet(it, error = true) }
        }
    }
}

@Composable
internal fun playbackGpuLabel(): String {
    val samples = remember { playbackDeviceReadings() }
    val reading by samples.collectAsStateWithLifecycle(initialValue = PlaybackDeviceReading())
    return reading.gpu?.let { "${it.percent.roundToInt()}% · ${it.name}" } ?: "—"
}

private fun selectPictureModel(policy: EnhancementPolicy, inventory: EngineInventory, id: String?): EnhancementPolicy? {
    val wanted = policy.copy(
        tier = policy.tier.takeUnless { it == QualityTier.ORIGINAL } ?: QualityTier.BALANCED,
        realtimeEnhancementEnabled = true,
        preparation = policy.preparation + PreparationMode.IMMEDIATE,
    )
    return enhancementModelSelectionPolicy(EnhancementContent.ANIME, wanted, inventory, id)
}

@Composable
private fun DockFrameOptions(
    policy: EnhancementPolicy, inventory: EngineInventory, enabled: Boolean, status: String, fps: Int?,
    notice: String?, pending: Boolean, change: ((EnhancementPolicy) -> EnhancementPolicy) -> Unit,
    onFpsFocus: (Boolean) -> Unit,
) {
    var choosingModel by remember { mutableStateOf(false) }
    var requestedFps by remember(policy.customFps) { mutableStateOf(policy.customFps.toString()) }
    val models = FrameQuality.entries.filter { inventory.realtimePlaybackFrameModel(it) != null }
    val currentModel = inventory.realtimePlaybackFrameModel(policy.frameQuality)
    val modelArrival = rememberModelArrival(policy.frameQuality)
    DockModelPage(choosingModel) { showModels ->
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (showModels) {
                var explained by remember { mutableStateOf<FrameQuality?>(null) }
                CompactMenuAction(Icons.Outlined.ArrowBack, "补帧模型") { choosingModel = false }
                models.forEach { quality ->
                    key(quality) {
                        val model = checkNotNull(inventory.realtimePlaybackFrameModel(quality))
                        val guidance = desktopFrameModelGuidance(quality)
                        GuidedPlaybackModelRow(model.title, quality.label, guidance.summary, guidance.detail,
                            expanded = explained == quality, selected = quality == policy.frameQuality, enabled = !pending,
                            onExplain = { explained = quality.takeUnless { explained == it } },
                            onSelect = {
                                change { it.copy(frameQuality = quality) }
                                choosingModel = false
                            })
                    }
                }
            } else {
                Text("补帧", style = MaterialTheme.typography.titleSmall)
                EnhancementQuiet(if (!enabled) "已关闭" else listOfNotNull(status, fps?.let {
                    if (windowsPlatform) "视频输出 $it FPS" else "$it FPS"
                }).joinToString(" · "))
                Box(modelArrival) {
                    AnimeEnhancementNavigation(Icons.Outlined.Memory, "所选模型", currentModel?.title ?: "实时补帧模型未就绪",
                        enabled = models.isNotEmpty() && !pending) { choosingModel = true }
                }
                Text("目标帧率", style = MaterialTheme.typography.labelMedium)
                EnhancementChoices(FrameMode.entries, policy.frameMode, label = { it.label }, onSelect = { mode ->
                    change { saved -> saved.copy(
                        frameMode = mode, detectScenes = true, realtimeInterpolationEnabled = mode != FrameMode.ORIGINAL,
                        preparation = if (mode == FrameMode.ORIGINAL) saved.preparation else saved.preparation + PreparationMode.IMMEDIATE,
                    ) }
                }, description = "补帧目标")
                if (policy.frameMode == FrameMode.CUSTOM) Row(verticalAlignment = Alignment.CenterVertically) {
                    DisposableEffect(Unit) { onDispose { onFpsFocus(false) } }
                    val fps = requestedFps.toIntOrNull()?.takeIf { it in 1..240 }
                    Box(Modifier.weight(1f)) {
                        AnimeTextField(requestedFps, { requestedFps = it }, "FPS",
                            inputModifier = Modifier.onFocusChanged { onFpsFocus(it.isFocused) })
                    }
                    MotionTextButton(onClick = { fps?.let { value -> change { it.copy(customFps = value) } } },
                        enabled = fps != null && !pending) { Text("确定") }
                }
            }
            notice?.let { EnhancementQuiet(it, error = true) }
        }
    }
}

@Composable
private fun DockModelPage(choosingModel: Boolean, content: @Composable (Boolean) -> Unit) {
    MotionTabContent(choosingModel, Modifier.fillMaxWidth(), contentKey = { it },
        order = { if (it) 1 else 0 }, fillContent = false, soft = true, content = content)
}

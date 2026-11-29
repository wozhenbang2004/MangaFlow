package dev.mangaflow.enhancement.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.SlowMotionVideo
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.anime.player.AnimePlayerState
import dev.mangaflow.anime.player.AnimeVideoEnhancementPhase
import dev.mangaflow.anime.ui.currentEnhancementProtection
import dev.mangaflow.anime.ui.AnimeGlassIcon
import dev.mangaflow.anime.ui.AnimeGlassLabel
import dev.mangaflow.anime.ui.AnimeTextField
import dev.mangaflow.anime.ui.desktopMotionStatus
import dev.mangaflow.enhancement.*
import dev.mangaflow.enhancement.engine.EnhancementEngineIds
import dev.mangaflow.enhancement.engine.EngineInventory
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.ui.CompactGlassPopover
import dev.mangaflow.ui.CompactMenuAction
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class DockEffect { PICTURE, FRAMES }

@Composable
internal fun AnimeEnhancementDock(
    observations: State<AnimePlayerState>, sessionKey: String, backdrop: HazeState, interactive: Boolean,
    onInteraction: () -> Unit, onHoldControls: (Boolean) -> Unit,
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
    val pictureScale by remember(observations, sessionKey) {
        derivedStateOf {
            val playback = observations.value
            val effect = playback.videoEnhancement
            if (animeEnhancementSessionKey(playback) != sessionKey || playback.playbackSuppressed ||
                effect.phase != AnimeVideoEnhancementPhase.ACTIVE) null
            else effect.shaderScale ?: effect.outputWidth?.takeIf { it > 0 }?.let { outputWidth ->
                val width = effect.inputWidth?.takeIf { it > 0 } ?: return@let null
                (outputWidth / width).takeIf { it > 0 && outputWidth % width == 0 }
            }
        }
    }
    val pictureStatus by remember(observations, sessionKey) {
        derivedStateOf {
            val playback = observations.value
            val effect = playback.videoEnhancement
            when {
                animeEnhancementSessionKey(playback) != sessionKey -> ""
                playback.currentEnhancementProtection()?.picture == true -> "画质增强暂缓"
                effect.phase == AnimeVideoEnhancementPhase.ACTIVE -> "画质增强已生效"
                effect.phase == AnimeVideoEnhancementPhase.UNAVAILABLE -> "当前画质增强未生效"
                effect.phase == AnimeVideoEnhancementPhase.FAILED -> "画质增强失败"
                else -> "等待画质增强输出"
            }
        }
    }
    val frameStatus by remember(observations, sessionKey) {
        derivedStateOf {
            observations.value.takeIf { animeEnhancementSessionKey(it) == sessionKey }?.desktopMotionStatus().orEmpty()
        }
    }
    val outputRate by remember(observations, sessionKey) {
        derivedStateOf {
            val playback = observations.value
            playback.frameMetrics?.outputFps?.takeIf {
                animeEnhancementSessionKey(playback) == sessionKey && playback.isPlaying &&
                    !playback.playbackSuppressed && playback.realtimeMotion?.phase == AnimeVideoEnhancementPhase.ACTIVE
            }?.roundToInt()
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        DockEffectControl(
            icon = Icons.Outlined.AutoAwesome, label = "画质增强", on = pictureOn,
            live = pictureScale?.let { "$it×" }, status = if (pictureOn) pictureStatus else "已关闭",
            enabled = interactive && !pending, settingsEnabled = interactive, expanded = expanded == DockEffect.PICTURE,
            backdrop = backdrop, onToggle = {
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
            icon = Icons.Outlined.SlowMotionVideo, label = "补帧", on = framesOn,
            live = outputRate?.let { "$it FPS" }, status = if (framesOn) frameStatus else "已关闭",
            enabled = interactive && !pending, settingsEnabled = interactive, expanded = expanded == DockEffect.FRAMES,
            backdrop = backdrop, onToggle = {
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
            DockFrameOptions(policy, inventory, framesOn, frameStatus, outputRate, notice, pending, ::change)
        }
    }
}

@Composable
private fun DockEffectControl(
    icon: ImageVector, label: String, on: Boolean, live: String?, status: String, enabled: Boolean,
    settingsEnabled: Boolean, expanded: Boolean, backdrop: HazeState, onToggle: () -> Unit,
    onExpand: () -> Unit, onDismiss: () -> Unit, options: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Box {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val toggleLabel = (if (on) "关闭" else "开启") + label
            MotionIconButton(onClick = onToggle, enabled = enabled, tooltip = "$toggleLabel · $status",
                modifier = Modifier.size(36.dp).semantics { stateDescription = status }) {
                AnimeGlassIcon(icon, toggleLabel, Modifier.size(17.dp),
                    tint = if (on) colors.primary else colors.onSurfaceVariant.copy(alpha = .75f))
            }
            MotionTextButton(onClick = onExpand, enabled = settingsEnabled,
                modifier = Modifier.heightIn(min = 38.dp).widthIn(min = 30.dp)
                    .semantics { contentDescription = "${label}设置 · $status" },
                contentPadding = PaddingValues(horizontal = 3.dp, vertical = 0.dp)) {
                if (live != null && on) AnimeGlassLabel(live,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), maxLines = 1)
                AnimeGlassIcon(Icons.Outlined.ExpandMore, null, Modifier.size(14.dp))
            }
        }
        CompactGlassPopover(visible = expanded && settingsEnabled, backdrop = backdrop,
            onDismiss = onDismiss, aboveAnchor = true, maximumWidth = 310.dp, maximumHeight = 446.dp,
            content = options)
    }
}

@Composable
private fun DockPictureOptions(
    policy: EnhancementPolicy, inventory: EngineInventory, enabled: Boolean, status: String, scale: Int?,
    notice: String?, pending: Boolean, change: ((EnhancementPolicy) -> EnhancementPolicy) -> Unit,
) {
    var choosingModel by remember { mutableStateOf(false) }
    val selected = inventory.models.firstOrNull { it.id == policy.modelId }?.title
        ?: inventory.engines.firstOrNull { it.id == policy.modelId }?.title
        ?: if (policy.modelId == null) policy.tier.label else "所选模型不可用"
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (choosingModel) {
            CompactMenuAction(Icons.Outlined.ArrowBack, "画质模型") { choosingModel = false }
            AnimeQuickPictureModelChoices(inventory, policy, !pending) { id ->
                change { saved -> selectPictureModel(saved, inventory, id) ?: saved }
                choosingModel = false
            }
        } else {
            Text("画质增强", style = MaterialTheme.typography.titleSmall)
            EnhancementQuiet(if (!enabled) "已关闭" else listOfNotNull(status, scale?.let { "实测 $it×" }).joinToString(" · "))
            AnimeEnhancementNavigation(Icons.Outlined.Memory, "模型", selected, enabled = !pending) { choosingModel = true }
            val scales = enhancementOutputScales(EnhancementContent.ANIME, policy, inventory)
            if (scales.isNotEmpty()) {
                Text("倍率", style = MaterialTheme.typography.labelMedium)
                EnhancementChoices(scales, policy.scale, label = { "$it×" }, onSelect = { requested ->
                    change { it.copy(scale = requested) }
                }, description = "画质倍率")
            }
        }
        notice?.let { EnhancementQuiet(it, error = true) }
    }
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
) {
    var choosingModel by remember { mutableStateOf(false) }
    var requestedFps by remember(policy.customFps) { mutableStateOf(policy.customFps.toString()) }
    val models = FrameQuality.entries.filter { inventory.realtimePlaybackFrameModel(it) != null }
    val currentModel = inventory.realtimePlaybackFrameModel(policy.frameQuality)
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (choosingModel) {
            CompactMenuAction(Icons.Outlined.ArrowBack, "补帧模型") { choosingModel = false }
            models.forEach { quality ->
                val model = checkNotNull(inventory.realtimePlaybackFrameModel(quality))
                ModelChoiceRow(model.title, quality.label, quality == policy.frameQuality, !pending, onClick = {
                    change { it.copy(frameQuality = quality) }
                    choosingModel = false
                })
            }
        } else {
            Text("补帧", style = MaterialTheme.typography.titleSmall)
            EnhancementQuiet(if (!enabled) "已关闭" else listOfNotNull(status, fps?.let { "$it FPS" }).joinToString(" · "))
            AnimeEnhancementNavigation(Icons.Outlined.Memory, "模型", currentModel?.title ?: "实时补帧模型未就绪",
                enabled = models.isNotEmpty() && !pending) { choosingModel = true }
            Text("目标帧率", style = MaterialTheme.typography.labelMedium)
            EnhancementChoices(FrameMode.entries, policy.frameMode, label = { it.label }, onSelect = { mode ->
                change { saved -> saved.copy(
                    frameMode = mode, detectScenes = true, realtimeInterpolationEnabled = mode != FrameMode.ORIGINAL,
                    preparation = if (mode == FrameMode.ORIGINAL) saved.preparation else saved.preparation + PreparationMode.IMMEDIATE,
                ) }
            }, description = "补帧目标")
            if (policy.frameMode == FrameMode.CUSTOM) Row(verticalAlignment = Alignment.CenterVertically) {
                val fps = requestedFps.toIntOrNull()?.takeIf { it in 1..240 }
                Box(Modifier.weight(1f)) { AnimeTextField(requestedFps, { requestedFps = it }, "FPS") }
                MotionTextButton(onClick = { fps?.let { value -> change { it.copy(customFps = value) } } },
                    enabled = fps != null && !pending) { Text("确定") }
            }
        }
        notice?.let { EnhancementQuiet(it, error = true) }
    }
}

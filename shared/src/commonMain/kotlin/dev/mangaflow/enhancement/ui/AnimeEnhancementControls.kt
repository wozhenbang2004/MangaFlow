package dev.mangaflow.enhancement.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.enhancement.*
import dev.mangaflow.enhancement.engine.*
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.SettingsToggle
import dev.mangaflow.ui.motion.*

/** Destinations share one retained surface and one policy editor. */
internal enum class EnhancementPage(val title: String) {
    QUALITY("画质"), FRAME("补帧"), PREPARATION("提前准备"), STATUS("状态"),
    QUALITY_OPTIONS("输出与策略"), FRAME_OPTIONS("补帧质量"), DISPLAY("观看时显示"),
    MODELS("画质模型"), MODEL_DETAIL("模型详情"), ENGINES("运行组件"),
    FRAME_ENGINES("补帧组件"), ENGINE_DETAIL("组件详情"), IMPORT("导入模型"),
    CACHE("增强缓存"), TASKS("增强任务"), TRIALS("性能记录"),
    ;

    val isPrimary: Boolean get() = this in listOf(QUALITY, FRAME, PREPARATION, STATUS)
}

internal fun enhancementPrimaryPages(content: EnhancementContent): List<EnhancementPage> =
    listOfNotNull(EnhancementPage.QUALITY, EnhancementPage.FRAME.takeIf { content == EnhancementContent.ANIME },
        EnhancementPage.PREPARATION, EnhancementPage.STATUS)

internal fun EnhancementPage.titleFor(hasSession: Boolean): String =
    if (this == EnhancementPage.STATUS && !hasSession) "显示" else title

/** Remember the actual parent, including model → component → import journeys. */
@Stable
internal class EnhancementNavigation(initial: EnhancementPage = EnhancementPage.QUALITY) {
    var page by mutableStateOf(initial)
        private set
    private var history by mutableStateOf(initialHistory(initial))
    val parent: EnhancementPage? get() = history.lastOrNull()
    val primary: EnhancementPage get() = history.firstOrNull { it.isPrimary } ?: page

    fun open(next: EnhancementPage) {
        if (next == page) return
        history = if (next.isPrimary) emptyList() else history + page
        page = next
    }

    fun back(): Boolean {
        val previous = history.lastOrNull() ?: return false
        history = history.dropLast(1)
        page = previous
        return true
    }

    fun reset(next: EnhancementPage = EnhancementPage.QUALITY) {
        history = initialHistory(next)
        page = next
    }

    private fun initialHistory(page: EnhancementPage): List<EnhancementPage> = when (page) {
        EnhancementPage.QUALITY, EnhancementPage.FRAME, EnhancementPage.PREPARATION, EnhancementPage.STATUS -> emptyList()
        EnhancementPage.FRAME_OPTIONS, EnhancementPage.FRAME_ENGINES -> listOf(EnhancementPage.FRAME)
        EnhancementPage.DISPLAY, EnhancementPage.TRIALS -> listOf(EnhancementPage.STATUS)
        EnhancementPage.CACHE, EnhancementPage.TASKS -> listOf(EnhancementPage.PREPARATION)
        else -> listOf(EnhancementPage.QUALITY)
    }
}

@Composable
internal fun EnhancementScope(content: EnhancementContent, editSession: Boolean, compactPlayer: Boolean = false,
    readerEditor: Boolean = false, onSelect: (Boolean) -> Unit) {
    val scopeLabel = if (readerEditor) "编辑范围" else "应用范围"
    val sessionLabel = when {
        readerEditor -> "本作"
        compactPlayer -> "本番"
        content == EnhancementContent.ANIME -> "这部番剧"
        else -> "整本漫画"
    }
    val defaultLabel = if (compactPlayer || readerEditor) "全局默认" else "默认设置"
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val stacked = maxWidth < 280.dp * scale
        if (stacked) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            EnhancementQuiet(scopeLabel)
            ScopeChoices(sessionLabel, defaultLabel, editSession, onSelect)
        } else Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(scopeLabel, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Box(Modifier.width(188.dp * scale)) { ScopeChoices(sessionLabel, defaultLabel, editSession, onSelect) }
        }
    }
}

@Composable
private fun ScopeChoices(sessionLabel: String, defaultLabel: String, editSession: Boolean, onSelect: (Boolean) -> Unit) {
    MotionTabs(if (editSession) 0 else 1, listOf(sessionLabel, defaultLabel),
        onSelect = { onSelect(it == 0) }, modifier = Modifier.fillMaxWidth(), controlHeight = 44.dp,
        treatment = MotionTabTreatment.Soft, fullWidthIndicator = true,
        track = MaterialTheme.colorScheme.onSurface.copy(alpha = .035f), role = Role.RadioButton)
}

@Composable
internal fun AnimeEnhancementNavigation(icon: ImageVector, title: String, value: String? = null,
    enabled: Boolean = true, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    MotionTextButton(onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)) {
        Icon(icon, null, Modifier.size(19.dp), tint = colors.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurface.copy(alpha = if (enabled) 1f else .45f))
            if (!value.isNullOrBlank()) Text(value, style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
    }
}

@Composable
internal fun EnhancementQuality(content: EnhancementContent, policy: EnhancementPolicy, inventory: EngineInventory,
    onChange: (EnhancementPolicy) -> Unit, onOpenModels: () -> Unit, onOpenOptions: () -> Unit,
    modelArrival: Modifier = Modifier, compactPlayer: Boolean = false,
    onEditPreset: (QualityTier) -> Unit) {
    val anime = content == EnhancementContent.ANIME
    val model = inventory.models.firstOrNull { it.id == policy.modelId }
    val builtIn = inventory.engines.firstOrNull { it.id == policy.modelId &&
        it.id in setOf(EnhancementEngineIds.ANIME4K_SMALL, EnhancementEngineIds.ANIME4K_MEDIUM) &&
        it.readiness == EngineReadiness.BUILT_IN }
    val selectedTitle = model?.title ?: builtIn?.title
    val supportedScales = remember(content, policy, inventory) { enhancementOutputScales(content, policy, inventory) }
    val custom = policy.modelId != null
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (custom) "固定模型" else "画质档位", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        // Model selection opens a chooser. Only selecting a model changes the saved policy.
        MotionTextButton(onClick = {
            if (custom) onChange(policy.copy(modelId = null)) else onOpenModels()
        }, contentPadding = PaddingValues(horizontal = 4.dp), modifier = Modifier.heightIn(min = 44.dp)) {
            Text(if (custom) "改用档位" else "选择固定模型", style = MaterialTheme.typography.labelMedium)
            if (!custom) Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp))
        }
    }
    if (custom) {
        Box(modelArrival) {
            AnimeEnhancementNavigation(Icons.Outlined.Memory, "所选模型",
                selectedTitle ?: "所选模型不可用 · 点此检查", onClick = onOpenModels)
        }
        if (!compactPlayer) EnhancementQuiet("按固定模型处理兼容的内容，倍率在下方调整。")
        SettingsToggle(if (anime) "播放时画质增强" else "阅读时画质增强",
            policy.tier != QualityTier.ORIGINAL && (!anime || policy.realtimeEnhancementEnabled),
            Icons.Outlined.AutoAwesome, onCheckedChange = { enabled ->
                onChange(policy.copy(
                    tier = if (enabled) policy.tier.takeUnless { it == QualityTier.ORIGINAL } ?: QualityTier.BALANCED
                        else if (anime) policy.tier else QualityTier.ORIGINAL,
                    realtimeEnhancementEnabled = if (anime) enabled else policy.realtimeEnhancementEnabled,
                    preparation = if (anime && enabled) policy.preparation + PreparationMode.IMMEDIATE else policy.preparation,
                ))
            })
        if (!compactPlayer) EnhancementQuiet(if (anime) "关闭后显示原画，保留模型、倍率和已备结果。补帧独立设置。"
            else "关闭后显示原图，模型、倍率与已完成的增强结果保留。")
        if (!anime && policy.tier != QualityTier.ORIGINAL &&
            PreparationMode.IMMEDIATE !in policy.preparation && PreparationMode.SMART !in policy.preparation)
            EnhancementQuiet("当前仅显示已备结果；需要处理新页面时，可在提前准备中开启。")
    } else {
        // Keep manual output independent of presets. Show any necessary change before a tap.
        val tierScales = remember(content, policy, inventory) {
            QualityTier.entries.associateWith { tier ->
                if (anime || tier == QualityTier.ORIGINAL || tier == policy.tier) policy.scale
                else {
                    val options = enhancementOutputScales(content, policy.copy(tier = tier), inventory)
                    when {
                        policy.scale in options -> policy.scale
                        2 in options -> 2
                        else -> options.firstOrNull() ?: policy.scale
                    }
                }
            }
        }
        EnhancementChoices(QualityTier.entries, policy.tier, columns = 6,
            label = { tier ->
                val scale = tierScales.getValue(tier)
                when {
                    !anime && tier == QualityTier.ORIGINAL -> "原图"
                    scale != policy.scale -> "${tier.label} ${scale}×"
                    else -> tier.label
                }
            },
            onSelect = { tier ->
                onChange(policy.copy(tier = tier, modelId = null, scale = tierScales.getValue(tier),
                    realtimeEnhancementEnabled = if (anime) tier != QualityTier.ORIGINAL else policy.realtimeEnhancementEnabled,
                    preparation = if (anime && tier != QualityTier.ORIGINAL)
                        policy.preparation + PreparationMode.IMMEDIATE else policy.preparation))
            }, description = "选择画质档位，优先保留兼容的输出倍率")
        val preset = remember(content, policy, inventory) { enhancementPresetDescription(content, policy, inventory) }
        val presetId = policy.animePresetModels[policy.tier].takeIf { anime }
        val usesPresetModel = presetId != null && policy.forAnimePlayback(inventory).modelId == presetId
        if (anime && policy.tier != QualityTier.ORIGINAL) {
            val presetTitle = inventory.models.firstOrNull { it.id == presetId }?.title
                ?: inventory.engines.firstOrNull { it.id == presetId }?.title
            val currentModel = when {
                presetId == null -> preset.algorithm
                usesPresetModel -> presetTitle ?: presetId.orEmpty()
                else -> "所选模型暂不可用 · 备用方案 ${preset.algorithm}"
            }
            PresetModelRow(policy, currentModel, preset.detail.takeUnless { usesPresetModel }, modifier = modelArrival,
                showReason = !compactPlayer && (preset.unavailable || (platformKind == PlatformKind.ANDROID &&
                    (policy.tier == QualityTier.FINE || policy.tier == QualityTier.ULTRA))),
                onEdit = onEditPreset)
        } else if (!anime && policy.tier != QualityTier.ORIGINAL) {
            val overrides = policy.activeMangaModels.size
            val summary = when {
                overrides > 0 -> "已为 $overrides 类页面指定首选模型"
                policy.style == ImageStyle.AUTO && preset.algorithm.length > 36 -> "整本自动匹配 · 按类型选模型"
                else -> preset.algorithm
            }
            PresetModelRow(policy, summary, preset.detail, modifier = modelArrival, algorithm = preset.algorithm.takeUnless { it == summary },
                showReason = preset.unavailable || '\n' in preset.detail, onEdit = onEditPreset)
        } else if (!compactPlayer) EnhancementQuiet(preset.detail)
        if (preset.unavailable && !usesPresetModel) {
            if (anime && platformKind == PlatformKind.DESKTOP && policy.scale !in supportedScales && supportedScales.isNotEmpty()) {
                val scales = supportedScales.joinToString(" / ") { "${it}×" }
                EnhancementQuiet("当前 ${policy.scale}× 无法用于此预设。可在「输出与策略」选择 $scales。")
            } else {
                AnimeEnhancementNavigation(Icons.Outlined.Memory, "准备兼容模型",
                    "查看模型与运行组件", onClick = { onEditPreset(policy.tier) })
            }
        }
    }
    if (anime && !custom && policy.tier != QualityTier.ORIGINAL) {
        SettingsToggle("播放时画质增强", policy.realtimeEnhancementEnabled, Icons.Outlined.AutoAwesome,
            onCheckedChange = { onChange(policy.copy(realtimeEnhancementEnabled = it,
                preparation = if (it) policy.preparation + PreparationMode.IMMEDIATE else policy.preparation)) })
        if (!compactPlayer) EnhancementQuiet("只控制画质，补帧独立设置。关闭后显示原画，已备结果保留。")
    }
    AnimeEnhancementNavigation(Icons.Outlined.Tune, "输出与策略",
        listOfNotNull(when {
            !anime && policy.activeMangaModels.isNotEmpty() -> "按类型 · 默认 ${policy.scale}×"
            policy.scale !in supportedScales -> "${policy.scale}× · 当前不可用"
            anime && policy.adaptiveVideoScale -> "自适应 · 最高 2×"
            policy.scale == 1 -> "1× 原尺寸修复"
            else -> "${policy.scale}×"
        },
            policy.style.label.takeUnless { anime }, "固定模型".takeIf {
                anime && policy.modelId == null && policy.tier == QualityTier.AUTO && policy.locked
            }).joinToString(" · "),
        onClick = onOpenOptions)
}

@Composable
private fun PresetModelRow(policy: EnhancementPolicy, summary: String, detail: String?,
    algorithm: String? = null, modifier: Modifier = Modifier, showReason: Boolean, onEdit: (QualityTier) -> Unit) {
    var expanded by remember(policy.tier, policy.modelId, policy.style) { mutableStateOf(false) }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            AnimeEnhancementNavigation(Icons.Outlined.Memory, "${policy.tier.label}档模型", summary,
                onClick = { onEdit(policy.tier) })
        }
        if (algorithm != null || detail != null && !showReason) {
            val label = if (expanded) "收起档位说明" else "查看档位说明"
            MotionIconButton(onClick = { expanded = !expanded }, modifier = Modifier.size(44.dp), tooltip = label) {
                Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.Info, label, Modifier.size(18.dp))
            }
        }
    }
    if (expanded && !algorithm.isNullOrBlank()) EnhancementQuiet(algorithm)
    if (detail != null && (expanded || showReason)) EnhancementQuiet(detail)
}

@Composable
internal fun EnhancementQualityOptions(content: EnhancementContent, policy: EnhancementPolicy,
    inventory: EngineInventory, onChange: (EnhancementPolicy) -> Unit) {
    val anime = content == EnhancementContent.ANIME
    val supported = enhancementOutputScales(content, policy, inventory)
    val hasOverrides = !anime && policy.activeMangaModels.isNotEmpty()
    Text(if (hasOverrides) "默认输出倍率" else "输出倍率", style = MaterialTheme.typography.titleSmall)
    if (hasOverrides) EnhancementQuiet("仅用于自动匹配。已指定的模型保留各自的倍率。")
    val adaptive = anime && policy.adaptiveVideoScale
    if (adaptive) EnhancementQuiet("正在按片源和播放负载选择倍率，选择下方倍率可改为固定输出。")
    if (supported.isNotEmpty()) EnhancementChoices(supported, if (adaptive) 0 else policy.scale,
        label = { if (it == 1) "1× 修复" else "$it×" },
        onSelect = { onChange(policy.copy(scale = it, adaptiveVideoScale = false)) }, description = "模型支持的输出倍率")
    if (policy.scale !in supported) EnhancementQuiet(when {
        supported.isEmpty() -> "已保留 ${policy.scale}× 设置；当前模型与运行组件没有可用倍率，请返回画质模型检查安装或重新选择。"
        else -> "已保留 ${policy.scale}× 设置，当前不支持；请选择上方可用倍率。"
    })
    if (supported.isNotEmpty()) {
        val enlarged = supported.firstOrNull { it > 1 }
        EnhancementQuiet(listOfNotNull(
            "1× 保持原宽高，只做修复。".takeIf { 1 in supported },
            enlarged?.let { "${it}× 将宽和高各扩大 $it 倍，像素总量为 ${it.toLong() * it} 倍。" },
            if (anime) "倍率改变输出分辨率，不改变帧率、播放速度或画面适应方式。" else "倍率改变输出分辨率。",
        ).joinToString(""))
    }
    if (policy.tier == QualityTier.ORIGINAL) EnhancementQuiet(if (anime)
        "当前仍播放原画；开启画质增强后使用这个倍率。" else "当前仍显示原图；开启画质增强后使用这个倍率。")
    if (!anime) {
        Spacer(Modifier.height(12.dp))
        Text("漫画类型", style = MaterialTheme.typography.titleSmall)
        EnhancementChoices(ImageStyle.entries, policy.style, label = { it.label },
            onSelect = { onChange(policy.copy(style = it)) }, description = "漫画内容类型", columns = 2)
    }
    if (anime && policy.modelId == null && policy.tier == QualityTier.AUTO) {
        Spacer(Modifier.height(12.dp))
        EnhancementDivider()
        SettingsToggle("固定自动方案模型", policy.locked, Icons.Outlined.Lock,
            onCheckedChange = { onChange(policy.copy(locked = it)) })
        EnhancementQuiet("开启后固定使用 Anime4K M/M，不因处理变慢切到 S/S；内存或温度保护仍会暂用原画。")
    }
}

@Composable
internal fun AnimeEnhancementFrames(policy: EnhancementPolicy, inventory: EngineInventory,
    progress: Map<String, EngineProgress>, onChange: (EnhancementPolicy) -> Unit,
    onInstallEngine: (String) -> Unit, onOpenEngines: () -> Unit, onOpenQuality: () -> Unit,
    compactPlayer: Boolean = false, customFps: @Composable () -> Unit) {
    Text("目标帧率", style = MaterialTheme.typography.titleSmall)
    EnhancementChoices(FrameMode.entries, policy.frameMode,
        label = { if (it == FrameMode.ORIGINAL) "原始帧率" else it.label },
        onSelect = { mode -> onChange(policy.copy(frameMode = mode, detectScenes = true,
            realtimeInterpolationEnabled = mode != FrameMode.ORIGINAL,
            preparation = if (mode != FrameMode.ORIGINAL) policy.preparation + PreparationMode.IMMEDIATE
                else policy.preparation)) }, description = "补帧目标")
    if (policy.frameMode == FrameMode.CUSTOM) customFps()
    val ready = inventory.engines.filter { it.isFrameInterpolationEngine() &&
        it.readiness in setOf(EngineReadiness.BUILT_IN, EngineReadiness.READY_FOR_TRIAL) }
    val desktopRife = inventory.engines.firstOrNull { it.id == EnhancementEngineIds.DESKTOP_REALTIME_RIFE }
    val androidRife = inventory.engines.firstOrNull { it.id == EnhancementEngineIds.ANDROID_RIFE_VULKAN }
    val missingRuntime = desktopRife?.canInstall == true || androidRife?.canInstall == true
    val realtimeModel = inventory.realtimePlaybackFrameModel(policy.frameQuality)
    val guidance = when {
        policy.frameMode == FrameMode.ORIGINAL -> "按文件原始帧率播放。"
        missingRuntime && policy.frameQuality.supportsRealtimePlayback() && realtimeModel == null ->
            "当前档位的实时补帧模型尚未就绪，目标已保留。"
        androidRife?.readiness == EngineReadiness.UNSUPPORTED -> androidRife.detail
        ready.isEmpty() -> "补帧组件尚未就绪，目标已保留。"
        ready.none { it.realtime && it.videoOutput == null } -> "当前支持离线补帧，可从离线任务打开处理后的版本。"
        !policy.frameQuality.supportsRealtimePlayback() -> if (platformKind == PlatformKind.DESKTOP)
            "轻量和均衡档可实时补帧，当前档位用于离线处理。"
            else "实时补帧仅在均衡档开启；当前所选质量用于离线处理。"
        !policy.realtimeInterpolationEnabled -> "播放时补帧已关闭，目标帧率保留。"
        policy.frameMode == FrameMode.AUTO -> "按屏幕刷新率与片源帧率选择目标。"
        else -> "目标已保存，当前输出帧率可在观看时显示。"
    }
    if (!compactPlayer) EnhancementQuiet(guidance)
    if (policy.frameMode != FrameMode.ORIGINAL) {
        SettingsToggle("播放时补帧", policy.realtimeInterpolationEnabled, Icons.Outlined.SlowMotionVideo,
            onCheckedChange = { onChange(policy.copy(realtimeInterpolationEnabled = it,
                preparation = if (it) policy.preparation + PreparationMode.IMMEDIATE else policy.preparation)) })
        if (!compactPlayer) EnhancementQuiet("只控制帧率，不改画质；关闭后按原始帧率播放。")
    }
    Spacer(Modifier.height(8.dp))
    AnimeEnhancementNavigation(Icons.Outlined.Tune, "补帧质量", policy.frameQuality.label,
        onClick = onOpenQuality)
    if (androidRife != null && androidRife.canInstall) {
        if (!compactPlayer) EnhancementQuiet(androidRife.detail)
        EnhancementEngineInstall(androidRife, progress[androidRife.id], "准备实时补帧组件") { onInstallEngine(androidRife.id) }
    }
    if (platformKind == PlatformKind.ANDROID && policy.frameMode != FrameMode.ORIGINAL &&
        !policy.frameQuality.supportsRealtimePlayback() && inventory.realtimePlaybackFrameModel(FrameQuality.BALANCED) != null) {
        MotionTextButton(onClick = { onChange(policy.copy(frameQuality = FrameQuality.BALANCED,
            realtimeInterpolationEnabled = true, preparation = policy.preparation + PreparationMode.IMMEDIATE)) }) {
            Text("切到均衡档并开启实时补帧")
        }
    }
    val pending = desktopRife?.let { progress[it.id] }
    if (desktopRife != null && (desktopRife.canInstall || pending?.stage == EngineStage.COMPLETE)) {
        if (desktopRife.canInstall) {
            val size = desktopRife.downloadBytes?.takeIf { it > 0L }?.let { "待下载 ${enhancementBytes(it)}" }
            EnhancementQuiet(listOfNotNull("自动准备 RIFE v4.22、Lite 与播放内核", size).joinToString(" · "))
        }
        EnhancementEngineInstall(desktopRife, pending, "安装实时补帧组件") { onInstallEngine(desktopRife.id) }
    }
    AnimeEnhancementNavigation(Icons.Outlined.Memory, "补帧组件",
        if (ready.isEmpty() || missingRuntime) "查看安装与支持情况" else ready.joinToString(" · ") { it.title },
        onClick = onOpenEngines)
    if (compactPlayer) {
        var expanded by rememberSaveable { mutableStateOf(false) }
        EnhancementDetailToggle(expanded, { expanded = !expanded }, "补帧方式说明")
        if (expanded) {
            EnhancementQuiet(guidance)
            if (androidRife?.canInstall == true) EnhancementQuiet(androidRife.detail)
        }
    }
}

@Composable
internal fun EnhancementFrameOptions(policy: EnhancementPolicy, onChange: (EnhancementPolicy) -> Unit) {
    Text("插帧质量", style = MaterialTheme.typography.titleSmall)
    EnhancementChoices(FrameQuality.entries, policy.frameQuality, label = { it.label },
        onSelect = { onChange(policy.copy(frameQuality = it)) }, description = "插帧质量", columns = 4)
    if (platformKind == PlatformKind.DESKTOP) {
        val guidance = desktopFrameModelGuidance(policy.frameQuality)
        EnhancementQuiet(guidance.summary)
        EnhancementQuiet(guidance.detail)
    } else EnhancementQuiet("只有均衡档可开启实时补帧；其他档位用于兼容的离线处理。")
    Spacer(Modifier.height(12.dp))
    EnhancementValue("切镜保护", "始终启用")
    EnhancementQuiet("识别场景切换，避免在不同镜头之间生成过渡画面。")
}

internal data class FrameModelGuidance(val summary: String, val detail: String)

internal fun desktopFrameModelGuidance(quality: FrameQuality): FrameModelGuidance = when (quality) {
    FrameQuality.LIGHT -> FrameModelGuidance("优先流畅 · 最高 2× 帧率",
        "RIFE v4.22 Lite 计算较轻。1080p 需要 NVIDIA 硬解，可搭配 Anime4K 或 ArtCNN；DirectML 路径限 720p。")
    FrameQuality.BALANCED -> FrameModelGuidance("完整模型 · 侧重运动细节",
        "RIFE v4.22 更适合比较快速动作和边缘的稳定性，计算开销也更高。支持 1080p SDR，可搭配 AnimeJaNai；流畅度取决于片源和显卡。")
    FrameQuality.FINE, FrameQuality.ULTRA -> FrameModelGuidance("用于离线补帧",
        "先生成处理后的视频再播放，适合能接受等待、希望比较离线效果时使用。实时观看可选轻量或均衡。")
}

@Composable
internal fun EnhancementPreparation(content: EnhancementContent, policy: EnhancementPolicy,
    inventory: EngineInventory, onChange: (EnhancementPolicy) -> Unit, currentIssue: String? = null,
    compactPlayer: Boolean = false) {
    val anime = content == EnhancementContent.ANIME
    fun setMode(mode: PreparationMode, enabled: Boolean) {
        onChange(policy.copy(preparation = if (enabled) policy.preparation + mode else policy.preparation - mode))
    }
    if (!anime) {
        val selected = when {
            PreparationMode.SMART in policy.preparation -> PreparationMode.SMART
            PreparationMode.IMMEDIATE in policy.preparation -> PreparationMode.IMMEDIATE
            else -> null
        }
        Text("阅读时增强", style = MaterialTheme.typography.titleSmall)
        EnhancementChoices(listOf(null, PreparationMode.IMMEDIATE, PreparationMode.SMART), selected,
            label = { when (it) {
                PreparationMode.IMMEDIATE -> "当前页"
                PreparationMode.SMART -> "提前增强"
                else -> "仅用已备"
            } }, onSelect = { mode ->
                val preparation = policy.preparation - PreparationMode.IMMEDIATE - PreparationMode.SMART
                onChange(policy.copy(preparation = if (mode == null) preparation else preparation + mode))
            }, description = "阅读时的增强处理方式")
        EnhancementQuiet(if (policy.tier == QualityTier.ORIGINAL) "当前使用原图；选择增强档位后按此方式处理。"
            else when (selected) {
                PreparationMode.IMMEDIATE -> "原图先显示，只处理正在阅读的页面。"
                PreparationMode.SMART -> "先增强当前页，再准备接下来要看的页面；原图先显示。"
                else -> "不生成新的增强图片；已有增强结果仍可直接显示。"
            })
        return
    }

    if (!compactPlayer) Text("当前播放", style = MaterialTheme.typography.titleSmall)
    if (platformKind !in setOf(PlatformKind.ANDROID, PlatformKind.DESKTOP)) {
        EnhancementQuiet("当前平台尚未接入播放时增强与提前处理。")
        return
    }
    if (!compactPlayer) {
        EnhancementValue("画质增强", if (policy.realtimeEnhancementEnabled && policy.tier != QualityTier.ORIGINAL)
            "${policy.tier.label} · ${policy.scale}×" else "已关闭")
        EnhancementValue("补帧", if (policy.realtimeInterpolationEnabled && policy.frameMode != FrameMode.ORIGINAL)
            policy.frameMode.label else "已关闭")
        EnhancementQuiet("画质与补帧在各自页面独立开关。原片缓冲只准备可播放内容，不代表已增强。")
        Spacer(Modifier.height(12.dp))
    }
    Text("接下来要看的片段", style = MaterialTheme.typography.titleSmall)
    val onlineEngines = if (platformKind == PlatformKind.ANDROID)
        setOf(EnhancementEngineIds.ANDROID_CUGAN_VIDEO, EnhancementEngineIds.ANDROID_VIDEO_ONNX)
        else setOf(EnhancementEngineIds.VIDEOJANAI)
    val compatible = inventory.models.any { model ->
        model.engineId in onlineEngines && EngineContent.VIDEO in model.contents &&
            model.nativeScale == policy.scale && (policy.modelId == null || model.id == policy.modelId) &&
            inventory.engines.any { it.id == model.engineId &&
                it.readiness in setOf(EngineReadiness.BUILT_IN, EngineReadiness.READY_FOR_TRIAL) }
    }
    val realtimeFrames = policy.realtimeInterpolationEnabled && policy.frameMode != FrameMode.ORIGINAL &&
        inventory.realtimePlaybackFrameModel(policy.frameQuality) != null &&
        (policy.frameMode != FrameMode.CUSTOM || policy.customFps in 1..(if (platformKind == PlatformKind.ANDROID) 120 else 240))
    val androidRealtimeModel = platformKind == PlatformKind.ANDROID && compatible &&
        (policy.modelId != null || policy.tier in setOf(QualityTier.FINE, QualityTier.ULTRA))
    val desktopRealtimeModelId = policy.modelId ?: when (policy.tier) {
        QualityTier.FINE -> if (inventory.models.any { it.id == "animejanai-live:performance" })
            "animejanai-live:performance" else "artcnn:C4F16"
        QualityTier.ULTRA -> if (inventory.models.any { it.id == "animejanai-live:balanced" })
            "animejanai-live:balanced" else "artcnn:C4F32"
        else -> null
    }
    val desktopRealtimeModel = platformKind == PlatformKind.DESKTOP && inventory.models.any { model ->
        model.engineId in setOf(EnhancementEngineIds.DESKTOP_ARTCNN, EnhancementEngineIds.DESKTOP_REALTIME,
            EnhancementEngineIds.DESKTOP_ANIME4K_CASCADE) &&
            model.nativeScale == policy.scale && model.id == desktopRealtimeModelId
    }
    val realtimeModel = androidRealtimeModel || desktopRealtimeModel
    val lightRealtimeOnly = policy.tier == QualityTier.LIGHT && policy.modelId == null
    val canPrepare = compatible && policy.tier != QualityTier.ORIGINAL && !lightRealtimeOnly &&
        policy.realtimeEnhancementEnabled && !realtimeFrames && !realtimeModel
    val requested = PreparationMode.SMART in policy.preparation
    SettingsToggle("提前增强后续片段", requested, Icons.Outlined.AutoAwesome,
        onCheckedChange = { setMode(PreparationMode.SMART, it) }, enabled = canPrepare || requested)
    EnhancementQuiet(when {
        policy.tier == QualityTier.ORIGINAL -> "当前使用原画；选择增强档位后才会准备增强片段。"
        !policy.realtimeEnhancementEnabled -> "播放时画质增强已关闭，提前增强暂停；原片缓冲继续。"
        realtimeFrames -> "当前实时补帧与提前增强不能同时运行；优先补帧，原片缓冲继续。"
        realtimeModel -> "当前模型在播放时直接增强，暂不同时准备增强片段；原片缓冲继续。"
        lightRealtimeOnly -> "轻量自动档只做播放时增强；提前增强可在均衡或更高档位使用。"
        currentIssue != null -> "当前：$currentIssue"
        !compatible -> if (policy.modelId == null) "尚无兼容的已安装模型；可在画质模型中选择，当前继续实时处理或原画。"
            else "所选模型不提供此倍率的在线片段处理；可更换模型，或使用实时／离线增强。"
        !requested -> "已关闭提前增强；当前画面仍按画质页选择处理。"
        else -> "后台准备后续画面，当前播放优先；负载高或缓冲不足时等待，不保证同时运行。"
    })
    val cacheNote = "同一画面优先使用已备增强结果，不重复增强；未备好时使用可用的实时增强或原画。原片和增强结果分别缓存，关闭效果不会清空缓存。"
    if (compactPlayer) {
        var expanded by rememberSaveable { mutableStateOf(false) }
        EnhancementDetailToggle(expanded, { expanded = !expanded }, "提前准备说明")
        if (expanded) {
            EnhancementQuiet("原片缓冲只准备可播放内容，不代表已增强。画质与补帧在各自页面独立开关。")
            EnhancementQuiet(cacheNote)
        }
    } else EnhancementQuiet(cacheNote)
}

package dev.mangaflow.enhancement.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.enhancement.EnhancementContent
import dev.mangaflow.enhancement.EnhancementPolicy
import dev.mangaflow.enhancement.FrameMode
import dev.mangaflow.enhancement.QualityTier
import dev.mangaflow.enhancement.engine.EngineInventory
import dev.mangaflow.enhancement.enhancementPresetDescription
import dev.mangaflow.enhancement.realtimePlaybackFrameModel
import dev.mangaflow.ui.motion.MotionTextButton

/** Editing a default never changes the meaning of the separately observed current-title status. */
@Composable
internal fun AndroidPlaybackEnhancementDashboard(
    draft: EnhancementPolicy,
    inventory: EngineInventory,
    pictureStatus: String?,
    motionStatus: String?,
    onPicture: () -> Unit,
    onFrames: () -> Unit,
) {
    val imageSetting = remember(draft, inventory) {
        val model = draft.modelId ?: draft.animePresetModels[draft.tier]
        val modelTitle = inventory.models.firstOrNull { it.id == model }?.title
            ?: inventory.engines.firstOrNull { it.id == model }?.title
        if (draft.tier == QualityTier.ORIGINAL) listOfNotNull("原画", modelTitle?.let { "保留 $it" }).joinToString(" · ")
        else listOfNotNull(
            "已关闭".takeUnless { draft.realtimeEnhancementEnabled },
            if (draft.adaptiveVideoScale) "自适应 · 最高 2×" else "${draft.scale}×",
            modelTitle ?: if (model != null) "已选模型" else
                enhancementPresetDescription(EnhancementContent.ANIME, draft, inventory).algorithm,
        ).joinToString(" · ")
    }
    val frameSetting = remember(draft, inventory) {
        if (draft.frameMode == FrameMode.ORIGINAL) "原始帧率"
        else listOfNotNull(
            "已关闭".takeUnless { draft.realtimeInterpolationEnabled },
            if (draft.frameMode == FrameMode.CUSTOM) "${draft.customFps} FPS" else draft.frameMode.label,
            inventory.realtimePlaybackFrameModel(draft.frameQuality)?.title ?: draft.frameQuality.label,
        ).joinToString(" · ")
    }
    val picture: @Composable (Modifier) -> Unit = { modifier ->
        EnhancementOverviewCard("画质", imageSetting, pictureStatus, "输出与策略", onPicture, modifier)
    }
    val frames: @Composable (Modifier) -> Unit = { modifier ->
        EnhancementOverviewCard("补帧", frameSetting, motionStatus, "调整补帧", onFrames, modifier)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 336.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                picture(Modifier.weight(1f))
                frames(Modifier.weight(1f))
            }
        } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            picture(Modifier.fillMaxWidth())
            frames(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun EnhancementOverviewCard(title: String, configured: String, observed: String?,
    action: String, onClick: () -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.background(colors.surfaceContainerLow, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        Text("设置：$configured", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text("本番：${observed ?: "暂无播放回执"}", color = colors.onSurface, style = MaterialTheme.typography.bodySmall)
        MotionTextButton(onClick, modifier = Modifier.heightIn(min = 44.dp), contentPadding = PaddingValues(0.dp)) {
            Text(action, style = MaterialTheme.typography.labelMedium)
        }
    }
}

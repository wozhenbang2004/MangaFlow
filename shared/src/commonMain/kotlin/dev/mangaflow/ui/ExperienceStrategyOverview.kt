package dev.mangaflow.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.experience.*
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionSwap
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.MotionTextButton

private data class ModeChange(val from: ExperienceMode, val goal: ExperienceGoalBudget, val to: ExperienceMode)

private fun ExperienceMode.hint(desktop: Boolean) = when (this) {
    ExperienceMode.AUTO -> "随设备负载调节预读"
    ExperienceMode.ECO -> if (desktop) "减少预读和后台任务" else "少做后台准备，节省电量"
    ExperienceMode.PERFORMANCE -> if (desktop) "多备原图，优先连续翻页" else "多备原图，可能增加耗电"
}

/** Only a deliberate selection captures a comparison. Sensor updates never become a mode switch. */
@Composable
internal fun ExperienceStrategyPanel(preview: ExperienceBudget, applied: ExperienceBudget,
    custom: ExperienceOverrides, saved: ExperienceOverrides, customized: List<String>,
    enabled: Boolean, applying: Boolean, backdrop: HazeState?, onMode: (ExperienceMode) -> Unit) {
    var change by remember { mutableStateOf<ModeChange?>(null) }
    var details by remember { mutableStateOf(false) }
    val mode = preview.mode
    val before = change?.takeIf { it.to == mode }
    val pending = mode != applied.mode || custom != saved
    val desktop = platformKind == PlatformKind.DESKTOP
    val status = mangaStatusColors()
    val colors = MaterialTheme.colorScheme
    val modes = listOf(ExperienceMode.AUTO, ExperienceMode.ECO, ExperienceMode.PERFORMANCE)
    val labels = listOf("自动", "节能", "流畅")
    val icons = listOf(Icons.Outlined.AutoMode, Icons.Outlined.BatterySaver, Icons.Outlined.Speed)
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val stacked = maxWidth < 238.dp * fontScale
            MotionTabs(selected = modes.indexOf(mode), labels = labels, enabled = enabled,
                role = Role.RadioButton, treatment = MotionTabTreatment.Soft,
                foreground = colors.primary, muted = colors.onSurfaceVariant,
                track = colors.onSurface.copy(alpha = .045f), indicator = colors.primary.copy(alpha = .11f),
                fullWidthIndicator = true, selectionBackdrop = backdrop,
                controlHeight = if (stacked) 34.dp + 24.dp * fontScale else 50.dp,
                tooltips = if (desktop) modes.map { it.hint(desktop) } else null,
                onSelect = { index ->
                    val next = modes[index]
                    if (enabled && next != mode) {
                        change = if (next == applied.mode) null else ModeChange(applied.mode, applied.goal, next)
                        onMode(next)
                    }
                }, itemContent = { index, selected, color ->
                    val glyph: @Composable () -> Unit = {
                        MotionSwap(selected, Modifier.size(19.dp)) { checked ->
                            Icon(if (checked) Icons.Outlined.Check else icons[index], null, tint = color)
                        }
                    }
                    val title: @Composable () -> Unit = {
                        Text(labels[index], style = MaterialTheme.typography.labelLarge, color = color,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
                    }
                    if (stacked) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        glyph()
                        title()
                    } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        glyph()
                        title()
                    }
                })
        }
        val appliedLabel = experienceModeLabel(applied.mode)
        val summary = when {
            pending -> "当前 $appliedLabel · " + (if (applying) "正在保存" else "更改尚未生效")
            before != null -> "${experienceModeLabel(before.from)} → $appliedLabel · 已生效"
            else -> "${mode.hint(desktop)} · 当前已生效"
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            MotionSwap(pending, Modifier.size(17.dp)) { waiting ->
                Icon(if (waiting) Icons.Outlined.Schedule else Icons.Outlined.CheckCircle, null,
                    tint = if (waiting) status.waiting else status.success)
            }
            Text(summary, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall, color = colors.onSurface)
        }
        val off = saved.prefetchMode == PrefetchMode.OFF
        val manual = saved.prefetchMode == PrefetchMode.MANUAL
        val goal = preview.goal
        val previous = before?.goal
        val noWindow = manual && saved.ahead == 0 && saved.behind == 0 &&
            (!saved.crossChapter || saved.runtime.nextChapterPages == 0)
        val networkOff = off || noWindow || saved.prefetchMiB == 0
        fun window(value: Int, setting: Int?) = if (value == 0 && !off && !(manual && setting == 0)) "暂缓"
            else prefetchPageLabel(value)
        val decodePaused = !off && (saved.decodedPrefetchPages ?: applied.goal.decodedPrefetchPages) > 0 &&
            applied.decodedPrefetchPages == 0
        val reason = when {
            off -> "预读已关闭，当前页按需加载"
            noWindow -> "前方、回看和下一章的原图预读均已关闭"
            networkOff -> "联网预读已关闭，本地原图仍可预解码"
            applied.protections.isNotEmpty() -> applied.protections.first()
            applied.downloadsYieldingToReader -> "正在优先加载当前页"
            applied.prefetchBytes == 0L -> "当前没有可用的原图预读额度"
            decodePaused -> "当前没有可用的预解码额度"
            else -> null
        }
        val ahead = window(applied.prefetchAhead, saved.ahead)
        val decoded = if (decodePaused) "暂缓" else prefetchPageLabel(applied.decodedPrefetchPages)
        if (!off && !noWindow) {
            val original = if (networkOff) "关闭" else ahead
            Text("当前上限 · 前方 $original · 预解码 $decoded",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (reason != null) Row(Modifier.fillMaxWidth().padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Icon(if (networkOff) Icons.Outlined.Block else Icons.Outlined.Shield, null, Modifier.size(16.dp),
                tint = if (networkOff) colors.onSurfaceVariant else status.waiting)
            Text(reason, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        val rotation = animateFloatAsState(if (details) 180f else 0f,
            if (LocalMotionEnabled.current) tween(MangaMotion.Quick) else snap(), label = "experience-budget-details")
        MotionTextButton(onClick = { details = !details }, enabled = enabled,
            contentPadding = PaddingValues(horizontal = 3.dp, vertical = 5.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics(mergeDescendants = true) {
                stateDescription = if (details) "已展开" else "已收起"
            }) {
            Text(if (details) "收起策略明细" else "策略明细", style = MaterialTheme.typography.labelLarge)
            Text(if (customized.isEmpty()) "跟随模式" else "保留 ${customized.size} 组自定义",
                Modifier.weight(1f).padding(horizontal = 6.dp), textAlign = TextAlign.End,
                style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            Icon(Icons.Outlined.ExpandMore, null, Modifier.size(19.dp).graphicsLayer { rotationZ = rotation.value })
        }
        ExperienceReveal(details) {
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = .42f))
            if (pending) Text("保存后预计 · 前方 ${prefetchPageLabel(preview.prefetchAhead)} · 预解码 ${prefetchPageLabel(preview.decodedPrefetchPages)}",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            StrategyLine("阅读", if (previous == null) "模式目标" else "目标变化", "当前生效", heading = true)
            StrategyLine("前方原图", pageTarget(previous?.prefetchAhead, goal.prefetchAhead),
                ahead, manual && saved.ahead != null)
            StrategyLine("回看原图", pageTarget(previous?.prefetchBehind, goal.prefetchBehind),
                window(applied.prefetchBehind, saved.behind), manual && saved.behind != null)
            StrategyLine("预解码", pageTarget(previous?.decodedPrefetchPages, goal.decodedPrefetchPages),
                decoded, saved.decodedPrefetchPages != null)
            StrategyLine("原图额度", byteTarget(previous?.prefetchBytes, goal.prefetchBytes), when {
                networkOff -> "关闭"
                applied.prefetchBytes == 0L -> "暂缓"
                else -> shortSize(applied.prefetchBytes)
            }, saved.prefetchMiB != null)
            StrategyLine("预读并发", countTarget(previous?.prefetchRequests, goal.prefetchRequests),
                "${applied.prefetchRequests} 个", saved.prefetchRequests != null)
            StrategyLine("解码并发", countTarget(previous?.decodeRequests, goal.decodeRequests),
                "${applied.decodeRequests} 个", saved.decodeRequests != null)
            StrategyLine("后台下载", countTarget(previous?.backgroundPages, goal.backgroundPages),
                "${applied.backgroundPages} 个", saved.downloadPages != null)
            StrategyLine("磁盘预算", byteTarget(previous?.diskCacheBytes, goal.diskCacheBytes),
                shortSize(applied.diskCacheBytes), saved.diskMiB != null)
            Text("目标按模式和设备计算。生效值是当前可用上限，已备页数请在阅读器查看。",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            if (customized.isNotEmpty()) Text("切换模式会保留${customized.joinToString("、")}的自定义设置。标有铅笔的项目使用手动值。",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            if (saved.prefetchMiB == UNLIMITED_PREFETCH || saved.decodedPrefetchPages == UNLIMITED_PREFETCH)
                Text("不设上限时，原图按可用缓存分配，预解码按内存余量分配。",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            val others = applied.protections.filterNot { it == reason }
            if (others.isNotEmpty()) Text("设备与网络 · ${others.joinToString(" · ")}",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

private fun pageTarget(old: Int?, now: Int) = when {
    old == null || old == now -> prefetchPageLabel(now)
    old == UNLIMITED_PREFETCH || now == UNLIMITED_PREFETCH -> "${prefetchPageLabel(old)} → ${prefetchPageLabel(now)}"
    else -> "$old → $now 页"
}
private fun countTarget(old: Int?, now: Int) = if (old == null || old == now) "$now 个" else "$old → $now 个"
private fun shortSize(bytes: Long) = experienceCacheSize(bytes).replace(".0 ", " ")

private fun byteTarget(old: Long?, now: Long): String {
    val target = shortSize(now)
    if (old == null || old == now) return target
    val unit = target.substringAfterLast(' ')
    return shortSize(old).removeSuffix(" $unit") + " → $target"
}

@Composable
private fun StrategyLine(label: String, target: String, effective: String, manual: Boolean = false,
    heading: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val meaning = if (heading) "$label，$target，$effective" else
        "$label，模式目标${target.replace(" → ", "变为")}，当前生效$effective" + if (manual) "，手动设置" else ""
    BoxWithConstraints(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = meaning }) {
        val narrow = maxWidth < 254.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val name: @Composable (Modifier) -> Unit = { modifier ->
            Text(label, modifier, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        }
        val live: @Composable (Modifier) -> Unit = { modifier ->
            Row(modifier, verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.End)) {
                if (manual) Icon(Icons.Outlined.Edit, null, Modifier.size(13.dp), tint = colors.primary)
                Text(effective, Modifier.weight(1f, fill = false), textAlign = TextAlign.End,
                    style = if (heading) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                    color = if (heading) colors.onSurfaceVariant else if (manual) colors.primary else colors.onSurface)
            }
        }
        if (narrow && !heading) Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                name(Modifier.weight(1f))
                live(Modifier.weight(1.2f))
            }
            Text("目标 $target", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        } else if (!narrow) Row(Modifier.fillMaxWidth().heightIn(min = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            name(Modifier.weight(.87f))
            Text(target, Modifier.weight(1.26f), style = if (heading) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.End, color = colors.onSurfaceVariant)
            live(Modifier.weight(1f))
        }
    }
}

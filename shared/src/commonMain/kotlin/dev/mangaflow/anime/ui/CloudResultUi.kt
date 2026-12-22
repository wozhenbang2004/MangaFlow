package dev.mangaflow.anime.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.anime.AnimeEpisode
import dev.mangaflow.anime.animeDeclaredHeight
import dev.mangaflow.anime.cloud.*
import dev.mangaflow.ui.motion.*
import dev.mangaflow.ui.rememberSearchReceipt
import dev.mangaflow.ui.searchReceipt

/** A share is a lead for the work. Only an actual file can be matched to this episode. */
internal fun SearchSnapshot.cloudMatchCount(focus: AnimeEpisode?): Int =
    items.count { focus == null || it.episodeId == focus.id && it.confidence != Confidence.LOW }

internal val IndexState.cloudShareCount: Int get() = rows.count { it.website != null }

internal fun IndexState.cloudStatus(files: Int = 0, scanning: Boolean = false, accountFailed: Boolean = false): String {
    val shares = cloudShareCount
    val pending = busy || scanning
    val failed = error != null || accountFailed
    return buildList {
        if (files > 0) add("$files 个文件")
        if (shares > 0) add("$shares 条分享")
        if (files == 0 && shares == 0 && !pending && !failed) add("暂未找到匹配")
        when {
            total > 0 && searched < total && busy -> add("已查 $searched/$total 个渠道")
            reading -> add(if (scanned > 0) "已核对 $scanned 条索引" else "继续查找中")
            pending -> add("查找中")
            failed -> add(if (isEmpty()) "查找未完成" else "部分未完成")
            total > 0 -> add("已查 $total 个渠道")
        }
    }.joinToString(" · ")
}

@Composable
internal fun CloudResultHeading(
    title: String, subtitle: String?, clock: State<Float>?, close: () -> Unit,
    back: (() -> Unit)? = null, refresh: (() -> Unit)? = null, busy: Boolean = false,
    active: Boolean = true, accountBadge: (@Composable () -> Unit)? = null,
) {
    val size = if (LocalCompactCommands.current) 36.dp else 48.dp
    val receipt = rememberSearchReceipt(title, subtitle.takeIf { !busy && refresh != null }, active)
    Row(Modifier.fillMaxWidth().sceneArrival(clock).padding(start = if (back == null) 20.dp else 6.dp,
        end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (back != null) MotionIconButton(back, Modifier.size(size), enabled = active, tooltip = "返回上一级") {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回上一级", Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f).padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, Modifier.searchReceipt(receipt).semantics {
                if (!busy) liveRegion = LiveRegionMode.Polite
            }, style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (refresh != null) {
            if (busy) Box(Modifier.size(size).semantics { contentDescription = "正在查找网盘资源" },
                contentAlignment = Alignment.Center) {
                MotionBusyIndicator(Modifier.size(17.dp), strokeWidth = 1.5.dp)
            } else MotionIconButton(refresh, Modifier.size(size), enabled = active, tooltip = "重新查找网盘资源") {
                Icon(Icons.Outlined.Refresh, "重新查找网盘资源", Modifier.size(20.dp))
            }
        }
        accountBadge?.invoke()
        MotionIconButton(close, Modifier.size(size), tooltip = "关闭网盘") {
            Icon(Icons.Outlined.Close, "关闭网盘", Modifier.size(20.dp))
        }
    }
}

/** Account state belongs only to Quark's native share route, not to a public directory response. */
@Composable
internal fun QuarkAccountBadge(status: QuarkLoginStatus, enabled: Boolean, onSignIn: () -> Unit) {
    val text = when (status) {
        QuarkLoginStatus.Unknown -> "登录状态未知"
        QuarkLoginStatus.Checking -> "正在核对登录"
        QuarkLoginStatus.SignedOut -> "点击登录"
        QuarkLoginStatus.Restored -> "登录待核验"
        is QuarkLoginStatus.Verified -> status.nickname.takeIf(String::isNotBlank)?.let { "已登录 · $it" } ?: "已登录"
        QuarkLoginStatus.Expired -> "过期 · 重新登录"
    }
    val passive = status is QuarkLoginStatus.Verified || status == QuarkLoginStatus.Checking
    val color = MaterialTheme.colorScheme.run { if (passive) onSurfaceVariant else primary }
    val label: @Composable () -> Unit = {
        Icon(Icons.Outlined.AccountCircle, null, Modifier.size(17.dp), tint = color)
        Text(text, Modifier.widthIn(max = 116.dp).padding(start = 4.dp),
            style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (passive) {
        Row(Modifier.padding(horizontal = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically) { label() }
    } else MotionTextButton(onSignIn, enabled = enabled, modifier = Modifier.heightIn(min = 44.dp).semantics {
        contentDescription = "夸克网盘：$text；点击进入登录"
    }, contentPadding = PaddingValues(horizontal = 8.dp)) { label() }
}

/** Errors and good rows may coexist. An in-flight retry must not remove the usable rows. */
@Composable
internal fun CloudSearchIssue(message: String, retry: () -> Unit, enabled: Boolean) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(message, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        if (enabled) MotionTextButton(retry) { Text("重试") }
    }
}

private val shareAddress = Regex(DOCUMENT_ADDRESS, RegexOption.IGNORE_CASE)
private val shareCode = Regex(DOCUMENT_CODE)
private val shareSpaces = Regex("""\s+""")

/** Use the same label for the same share regardless of which lookup returned it first. */
@Composable
internal fun CloudShareRow(
    hint: ShareHint, site: CloudShareWebsite, fallback: String, action: String, active: Boolean,
    modifier: Modifier = Modifier, external: Boolean = false, single: Boolean = false,
    trailing: (@Composable () -> Unit)? = null, open: () -> Unit,
) {
    val title = remember(hint.label, fallback) {
        hint.label.replace(shareAddress, "").replace(shareCode, "").replace(shareSpaces, " ").trim().ifBlank { fallback }
    }
    val info = remember(title, site.code, external, hint.partialTitle) {
        listOfNotNull("片名部分匹配".takeIf { hint.partialTitle },
            animeDeclaredHeight(title)?.let { "标注 " + it + "p" },
            "有提取码".takeIf { site.code.isNotEmpty() && !external }).joinToString(" · ")
    }
    CloudResourceRow(title, site.provider, info, action, open, modifier, active = active, external = external,
        titleLines = if (single) 4 else 2, trailing = trailing)
}

/** Narrow windows stack the provider above the title. Wide results align provider names down a rail. */
@Composable
internal fun CloudResourceRow(
    title: String, provider: String, info: String, action: String, open: () -> Unit,
    modifier: Modifier = Modifier, active: Boolean = true, external: Boolean = false, titleLines: Int = 2,
    trailing: (@Composable () -> Unit)? = null,
) {
    val input = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        BoxWithConstraints(Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
            .clickable(interactionSource = input, indication = null, role = Role.Button,
                enabled = active, onClickLabel = action, onClick = open)
            .motionPress(input, active, pressedScale = .985f)
            .padding(horizontal = 8.dp, vertical = 10.dp)) {
            val wide = maxWidth >= 510.dp * scale
            val providerName: @Composable () -> Unit = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(Icons.Outlined.Cloud, null, Modifier.size(16.dp), tint = colors.primary)
                    Text(provider, style = MaterialTheme.typography.labelMedium, color = colors.primary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (wide) Box(Modifier.width(112.dp * scale)) { providerName() }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (!wide) providerName()
                    Text(title, style = MaterialTheme.typography.titleSmall, color = colors.onSurface, maxLines = titleLines,
                        overflow = TextOverflow.Ellipsis)
                    if (info.isNotEmpty()) Text(info, style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (wide) Text(action, style = MaterialTheme.typography.labelMedium, color = colors.primary)
                Icon(if (external) Icons.Outlined.OpenInNew else Icons.Outlined.ChevronRight, null,
                    Modifier.size(16.dp), tint = colors.onSurfaceVariant)
            }
        }
        trailing?.invoke()
    }
}

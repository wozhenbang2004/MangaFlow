package dev.mangaflow.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.platformKind
import dev.mangaflow.typography.MangaFontScene
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.platform.copyText
import dev.mangaflow.ui.platform.showPlatformMessage

internal fun copyMediaName(context: PlatformContext, title: String, label: String = "作品名") {
    val copied = copyText(context, label, title)
    showPlatformMessage(context, if (copied) "已复制$label" else "复制失败，可在作品资料中选中文字")
}

@Composable
private fun rememberCopyTitle(title: String, label: String = "作品名"): () -> Unit {
    val context = LocalMangaContext.current
    return remember(context, title, label) { { copyMediaName(context, title, label) } }
}

@Composable
internal fun MediaDetailName(text: String, copyLabel: String = "作品名") {
    val copy = rememberCopyTitle(text, copyLabel)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) {
            SelectionContainer { Text(text, style = MaterialTheme.typography.bodyMedium, lineHeight = 22.sp) }
        }
        MotionIconButton(onClick = copy, modifier = Modifier.size(44.dp), tooltip = "复制$copyLabel") {
            Icon(Icons.Outlined.ContentCopy, "复制$copyLabel，$text", Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun MediaDetailNames(label: String, names: List<String>, copyLabel: String = "作品名") {
    if (names.isEmpty()) return
    var expanded by remember(label, names) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Text(label, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary)
        val visible = if (expanded) names.size else minOf(3, names.size)
        for (i in 0 until visible) MediaDetailName(names[i], copyLabel)
        if (names.size > 3) MotionTextButton(onClick = { expanded = !expanded },
            modifier = Modifier.heightIn(min = 44.dp)) {
            Text(if (expanded) "收起$label" else "查看其余 ${names.size - 3} 个名称")
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MediaDetailTitle(
    title: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface,
    compact: Boolean = false, enabled: Boolean = true, maxLines: Int = 3, style: TextStyle? = null,
    onOpen: () -> Unit,
) {
    val interaction = remember(title) { MutableInteractionSource() }
    val typography = style ?: when {
        compact || LocalDensity.current.fontScale > 1.2f -> browseTitleStyle(22.sp, 28.sp, FontWeight.Bold)
        platformKind == PlatformKind.DESKTOP -> browseTitleStyle(30.sp, 38.sp)
        else -> browseTitleStyle(26.sp, 33.sp, FontWeight.Bold)
    }
    val copy = rememberCopyTitle(title)
    Text(title, style = typography, color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
        modifier = modifier.semantics { heading() }.combinedClickable(
            interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button,
            onClickLabel = "查看完整作品资料", onLongClickLabel = "复制作品名",
            onLongClick = if (title.isNotBlank()) copy else null, onClick = onOpen)
            .motionPress(interaction, enabled = enabled, pressedScale = .985f))
}

private val SynopsisSpace = Regex("[\\s\\u00a0\\u3000]+")

@Composable
internal fun MediaDetailSynopsis(
    text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface,
    lines: Int = 2, enabled: Boolean = true, onOpen: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    // A source can put an entire chapter here. Shape a bounded preview, keep the original in the sheet.
    val preview = remember(text) {
        val excerpt = text.take(640).trimEnd { it.isHighSurrogate() }.replace(SynopsisSpace, " ").trim()
        when {
            excerpt.isEmpty() -> "查看作品资料"
            text.length > 640 -> "$excerpt…"
            else -> excerpt
        }
    }
    Row(modifier.fillMaxWidth().heightIn(min = 44.dp)
        .clickable(enabled = enabled, role = Role.Button, interactionSource = interaction, indication = null,
            onClickLabel = "展开简介与作品资料", onClick = onOpen)
        .motionPress(interaction, enabled = enabled, pressedScale = .985f).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(preview, fontFamily = mangaFontFamily(MangaFontScene.READING), color = color.copy(alpha = .84f),
            fontSize = 14.sp, lineHeight = 22.sp, maxLines = lines, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f))
        Icon(Icons.Outlined.ChevronRight, null, tint = color.copy(alpha = .64f), modifier = Modifier.size(16.dp))
    }
}

/** One scroll owner keeps long titles, a full synopsis and source-specific actions reachable at any scale. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MediaDetailSheet(
    title: String, synopsis: String, onDismiss: () -> Unit, backdrop: HazeState? = null,
    byline: String = "", cover: (@Composable (Modifier) -> Unit)? = null,
    headerAction: (@Composable (dismiss: () -> Unit) -> Unit)? = null,
    identityExtra: (@Composable () -> Unit)? = null, overview: (@Composable () -> Unit)? = null,
    facts: @Composable (dismiss: () -> Unit) -> Unit = {},
) {
    val desktop = platformKind == PlatformKind.DESKTOP
    val colors = MaterialTheme.colorScheme
    val copy = rememberCopyTitle(title)
    MotionBottomSheet(onDismissRequest = onDismiss, desktopWidth = 816.dp, backdrop = backdrop,
        containerColor = colors.surface, contentColor = colors.onSurface) { dismiss ->
        val scroll = rememberScrollState()
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max = if (desktop) 644.dp else 600.dp)) {
            val split = maxWidth >= 660.dp * scale
            val pinHeader = maxHeight >= 260.dp * scale
            val showCover = cover != null && maxWidth >= 324.dp * scale
            val moveAction = headerAction != null && maxWidth < 320.dp * scale
            val header: @Composable () -> Unit = {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("作品资料", Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!moveAction) headerAction?.invoke(dismiss)
                    if (title.isNotBlank()) MotionIconButton(onClick = copy, modifier = Modifier.size(48.dp),
                        tooltip = "复制作品名") {
                        Icon(Icons.Outlined.ContentCopy, "复制作品名", Modifier.size(19.dp))
                    }
                    MotionIconButton(onClick = dismiss, modifier = Modifier.size(48.dp), tooltip = "关闭作品资料") {
                        Icon(Icons.Outlined.Close, "关闭作品资料", Modifier.size(20.dp))
                    }
                }
            }
            val description: @Composable () -> Unit = {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("简介", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall,
                        color = colors.primary)
                    SelectionContainer {
                        Text(synopsis.ifBlank { "暂无简介" }, fontFamily = mangaFontFamily(MangaFontScene.READING),
                            fontSize = 16.sp, lineHeight = 28.sp,
                            color = if (synopsis.isBlank()) colors.onSurfaceVariant else colors.onSurface)
                    }
                }
            }
            Column(Modifier.fillMaxWidth()) {
                if (pinHeader) header()
                Box(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Column(Modifier.fillMaxWidth().verticalScroll(scroll)) {
                        if (!pinHeader) header()
                        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = if (desktop) 28.dp else 20.dp,
                            top = 8.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    if (cover != null && showCover) {
                                        val width = if (split) 96.dp else 72.dp
                                        cover(Modifier.size(width, width * 1.44f))
                                    }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        if (byline.isNotBlank()) Text(byline, style = MaterialTheme.typography.labelLarge,
                                            color = colors.onSurfaceVariant)
                                        SelectionContainer {
                                            Text(title, Modifier.semantics { heading() },
                                                style = if (split) browseTitleStyle(30.sp, 38.sp) else browseTitleStyle(23.sp, 30.sp))
                                        }
                                    }
                                }
                                identityExtra?.invoke()
                                if (moveAction) headerAction?.invoke(dismiss)
                            }
                            overview?.invoke()
                            if (split) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                                Box(Modifier.weight(1.55f)) { description() }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) { facts(dismiss) }
                            } else {
                                description()
                                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) { facts(dismiss) }
                            }
                        }
                    }
                    if (desktop) Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
                        DesktopVerticalScrollbar(scroll, Modifier.fillMaxHeight())
                    }
                }
            }
        }
    }
}

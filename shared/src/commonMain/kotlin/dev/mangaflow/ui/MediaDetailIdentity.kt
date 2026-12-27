package dev.mangaflow.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import kotlinx.coroutines.launch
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
    val contrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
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
        Text(preview, fontFamily = mangaFontFamily(MangaFontScene.READING), color = color.copy(alpha = if (contrast) 1f else .88f),
            fontSize = 14.sp, lineHeight = 22.sp, maxLines = lines, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f))
        Icon(Icons.Outlined.ChevronRight, null, tint = color.copy(alpha = if (contrast) 1f else .72f), modifier = Modifier.size(16.dp))
    }
}

// Keep one bounded piece in the text layout. Prefer a paragraph or sentence end and
// keep UTF-16 pairs intact, even for provider samples without any line breaks.
private fun synopsisEnd(text: String, start: Int): Int {
    if (text.length - start <= 2048) return text.length
    val end = start + 2048
    for (index in end - 1 downTo end - 384) if (text[index] == '\n') return index + 1
    for (index in end - 1 downTo end - 192) if (text[index] in "。！？.!? ") return index + 1
    return if (text[end].isLowSurrogate()) end - 1 else end
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ProfileSynopsis(text: String, split: Boolean, heading: String = "简介", active: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    var expanded by remember(text) { mutableStateOf(false) }
    var truncated by remember(text, split) { mutableStateOf(false) }
    val starts = remember(text) { mutableListOf(0) }
    var page by remember(text) { mutableIntStateOf(0) }
    val start = starts[page]
    val end = remember(text, start) { synopsisEnd(text, start) }
    val piece = remember(text, start, end) { text.substring(start, end) }
    val preview = remember(text) { text.take(720).trimEnd { it.isHighSurrogate() } }
    val revealHeading = remember(text) { BringIntoViewRequester() }
    var reveal by remember(text) { mutableIntStateOf(0) }
    LaunchedEffect(reveal, revealHeading, active) {
        if (!active) reveal = 0
        else if (reveal > 0) {
            withFrameNanos { }
            revealHeading.bringIntoView()
        }
    }
    val more = end < text.length
    val paged = page > 0 || more
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (expanded && paged) "$heading · 第 ${page + 1} 部分" else heading,
            Modifier.bringIntoViewRequester(revealHeading).semantics { this.heading() },
            style = MaterialTheme.typography.titleSmall, color = colors.primary)
        SelectionContainer {
            val displayed = if (expanded) piece else preview
            Text(displayed.ifBlank { if (text.length > preview.length) "展开查看内容" else "暂无$heading" },
                fontFamily = mangaFontFamily(MangaFontScene.READING), fontSize = 16.sp, lineHeight = 28.sp,
                color = if (displayed.isBlank()) colors.onSurfaceVariant else colors.onSurface,
                maxLines = if (expanded) Int.MAX_VALUE else if (split) 12 else 6,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (!expanded) truncated = it.hasVisualOverflow })
        }
        key(page, expanded) {
            if (expanded && paged) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MotionTextButton({ if (page > 0) { page--; reveal++ } }, enabled = active && page > 0,
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp)) { Text("上一部分") }
                MotionTextButton({
                    if (more && starts[page] == start) {
                        if (starts.size == page + 1) starts.add(end)
                        page++
                        reveal++
                    }
                }, enabled = active && more, modifier = Modifier.weight(1f).heightIn(min = 44.dp)) { Text("下一部分") }
            }
            if (truncated || expanded || text.length > preview.length) MotionTextButton(
                onClick = {
                    expanded = !expanded
                    if (!expanded) page = 0
                    reveal++
                }, enabled = active, modifier = Modifier.heightIn(min = 44.dp)) {
                Text(if (expanded) "收起$heading" else if (paged) "分段查看$heading" else "展开完整$heading")
            }
        }
    }
}

@Composable
private fun Modifier.profilePaper(pigment: Color?, image: coil3.Image?): Modifier {
    val access = LocalPlatformAccessibilityPreferences.current
    if (access.increaseContrast || access.reduceTransparency) return this
    val colors = MaterialTheme.colorScheme
    val swatch by key(image, pigment == null) {
        produceState<Color?>(null, image) {
            if (pigment == null && image != null) value = withContext(Dispatchers.Default) { FeaturedCoverColors.sample(image) }
        }
    }
    val tint = animateColorAsState(pigment ?: swatch ?: colors.primary,
        if (LocalMotionEnabled.current) tween(MangaMotion.Enter, easing = MangaMotion.EnterEasing) else snap(),
        label = "detail-cover-tone")
    return drawWithCache {
        val paper = colors.surface.copy(alpha = 1f)
        val ink = tint.value
        val wash = Brush.linearGradient(listOf(lerp(paper, ink, .24f), lerp(paper, ink, .085f), paper))
        val fade = Brush.verticalGradient(listOf(Color.Transparent, paper),
            startY = size.height * .68f, endY = size.height.coerceAtLeast(1f))
        onDrawBehind { drawRect(wash); drawRect(fade) }
    }
}

/** One scroll owner keeps long titles, a full synopsis and source-specific actions reachable at any scale. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MediaDetailSheet(
    title: String, synopsis: String, onDismiss: () -> Unit, backdrop: HazeState? = null,
    byline: String = "", cover: (@Composable (Modifier) -> Unit)? = null,
    section: MediaCoverSection, pigment: Color? = null, image: coil3.Image? = null, landscape: Boolean = false,
    headerAction: (@Composable (dismiss: () -> Unit) -> Unit)? = null,
    identityExtra: (@Composable () -> Unit)? = null, overview: (@Composable () -> Unit)? = null,
    facts: @Composable (dismiss: () -> Unit) -> Unit = {},
) {
    val desktop = platformKind == PlatformKind.DESKTOP
    val colors = MaterialTheme.colorScheme
    val copy = rememberCopyTitle(title)
    val sectionName = when (section) {
        MediaCoverSection.MANGA -> "漫画"
        MediaCoverSection.ANIME -> "番剧"
        MediaCoverSection.NOVEL -> "轻小说"
        MediaCoverSection.GALGAME -> "Galgame"
    }
    MotionBottomSheet(onDismissRequest = onDismiss, desktopWidth = 920.dp, backdrop = backdrop,
        containerColor = colors.surface, contentColor = colors.onSurface) { dismiss ->
        val scroll = rememberScrollState()
        val scope = rememberCoroutineScope()
        val motion = LocalMotionEnabled.current
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max = if (desktop) 736.dp else 680.dp)) {
            val split = maxWidth >= 660.dp * scale
            val pinHeader = maxHeight >= 260.dp * scale
            val showCover = cover != null && maxWidth >= 256.dp * scale
            val inset = if (split) 28.dp else 18.dp
            val portrait = when {
                split -> 122.dp
                maxWidth - inset * 2 < 260.dp * scale -> 68.dp
                else -> 90.dp
            }
            val stack = showCover && (if (landscape) !split else
                maxWidth - inset * 2 - portrait - 16.dp < 150.dp * scale)
            val moveAction = headerAction != null && maxWidth < 410.dp * scale
            val collapsed by remember(scroll) {
                derivedStateOf { scroll.value > scroll.viewportSize / 3 && scroll.value > 0 }
            }
            val header: @Composable () -> Unit = {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    // The copy and close targets never exchange places with a scroll action.
                    val back = pinHeader && collapsed
                    val goToTop = if (!back) Modifier else Modifier.clickable(
                        role = Role.Button, onClickLabel = "回到资料顶部") {
                        scope.launch { if (motion) scroll.animateScrollTo(0) else scroll.scrollTo(0) }
                    }
                    Row(Modifier.weight(1f).heightIn(min = 48.dp).then(goToTop),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (back) Icon(Icons.Outlined.KeyboardArrowUp, null, Modifier.size(22.dp))
                        Text(if (back) title else "${sectionName}资料", Modifier.weight(1f).semantics { heading() },
                            style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (!moveAction) headerAction?.invoke(dismiss)
                    if (title.isNotBlank())
                        MotionIconButton(onClick = copy, modifier = Modifier.size(48.dp),
                        tooltip = "复制作品名") {
                        Icon(Icons.Outlined.ContentCopy, "复制作品名", Modifier.size(19.dp))
                    }
                    MotionIconButton(onClick = dismiss, modifier = Modifier.size(48.dp), tooltip = "关闭作品资料") {
                        Icon(Icons.Outlined.Close, "关闭作品资料", Modifier.size(20.dp))
                    }
                }
            }
            val titleBlock: @Composable () -> Unit = {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (byline.isNotBlank()) Text(byline, style = MaterialTheme.typography.labelLarge,
                        color = colors.onSurfaceVariant)
                    SelectionContainer {
                        Text(title, Modifier.semantics { heading() },
                            style = if (split) browseTitleStyle(32.sp, 40.sp) else browseTitleStyle(24.sp, 31.sp))
                    }
                    if (split) identityExtra?.invoke()
                }
            }
            Column(Modifier.fillMaxWidth()) {
                if (pinHeader) header()
                Box(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Column(Modifier.fillMaxWidth().verticalScroll(scroll)) {
                        if (!pinHeader) header()
                        Column(Modifier.fillMaxWidth().profilePaper(pigment, image)
                            .padding(horizontal = inset, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (stack) {
                                titleBlock()
                                if (landscape) cover?.invoke(Modifier.fillMaxWidth().height(132.dp))
                                else Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    cover?.invoke(Modifier.size(100.dp, 146.dp))
                                }
                            } else {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(if (split) 24.dp else 16.dp)) {
                                    if (cover != null && showCover) {
                                        cover(if (landscape) Modifier.size(224.dp, 132.dp)
                                            else Modifier.size(portrait, portrait * 1.46f))
                                    }
                                    Box(Modifier.weight(1f)) { titleBlock() }
                                }
                            }
                            if (!split) identityExtra?.invoke()
                            if (moveAction) headerAction?.invoke(dismiss)
                        }
                        Column(Modifier.fillMaxWidth().padding(start = inset, end = inset, bottom = 28.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            if (overview != null) Box(Modifier.fillMaxWidth()
                                .background(colors.surfaceContainerLow, RoundedCornerShape(16.dp))
                                .padding(horizontal = 14.dp, vertical = 8.dp)) { overview() }
                            if (split) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                                Box(Modifier.weight(1.4f)) { ProfileSynopsis(synopsis, true) }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) { facts(dismiss) }
                            } else {
                                ProfileSynopsis(synopsis, false)
                                Spacer(Modifier.fillMaxWidth().height(1.dp).background(colors.outlineVariant))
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

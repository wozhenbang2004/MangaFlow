package dev.mangaflow.novel

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.ArtworkMoreButton
import dev.mangaflow.ui.DesktopContextMenuArea
import dev.mangaflow.ui.ResumeSpotlight
import dev.mangaflow.ui.browseTitleStyle
import dev.mangaflow.ui.copyMediaName
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.searchMatchText

/** One real edition replaces the first row, keeping the same lazy key and focus target.
 * A measured in-paragraph percentage is separate from the unknown chapter length. */
@Composable
internal fun NovelResumeSpotlight(
    book: NovelBook, point: NovelCheckpoint, source: String, active: Boolean,
    onOpen: () -> Unit, onResume: (NovelCheckpoint) -> Unit, modifier: Modifier = Modifier, status: String? = null,
    loadCover: Boolean = active, volume: String? = null,
) {
    val time = remember(point.updatedAt) {
        if (point.updatedAt > 0L) formatInstantMillis(point.updatedAt, "MM-dd HH:mm") else null
    }
    val origin = listOfNotNull("上次阅读", source.takeIf(String::isNotBlank), status, time).joinToString(" · ")
    val location = listOfNotNull(point.paragraphPosition(), point.chapter.withVolume(volume).takeIf(String::isNotBlank))
        .joinToString("  ·  ")
    key(point.location) {
        NovelBookCommands(book, active, false, onOpen, point, null, onResume, null, null) { _, _ ->
            ResumeSpotlight(book.title, origin, location, "继续阅读", { onResume(point) },
                cover = { NovelCover(book, it, load = loadCover) }, modifier = modifier, enabled = active,
                secondaryLabel = "目录", onSecondary = onOpen)
        }
    }
}

/** Saving always targets the labelled representative, never an alternative with a reading position. */
internal fun NovelBrowseReading.saveAction(book: NovelBook, source: String): ActionMenuEntry? {
    val save = add ?: return null
    val held = saved[book.key]
    val label = when {
        held == null -> "加入书架"
        held.sameReadingEdition(book) -> "已在书架"
        else -> "书架保留旧版"
    }
    return ActionMenuEntry("$label · $source", enabled = held == null, icon = Icons.Outlined.BookmarkAdd) {
        if (held == null) save(book)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.novelWorkClick(
    input: MutableInteractionSource, enabled: Boolean, label: String, onOpen: () -> Unit, onManage: () -> Unit,
) = combinedClickable(interactionSource = input, indication = null, role = Role.Button,
    enabled = enabled, onClickLabel = label, onClick = onOpen,
    onLongClickLabel = "轻小说操作", onLongClick = onManage)
    .motionPress(input, enabled = enabled, pressedScale = .985f)

/** A single command list serves touch, a secondary pointer click and Shift+F10. */
@Composable
internal fun NovelBookCommands(
    book: NovelBook, active: Boolean, artwork: Boolean, onOpen: () -> Unit,
    point: NovelCheckpoint?, resumeSource: String?, onResume: (NovelCheckpoint) -> Unit,
    action: ActionMenuEntry?, save: ActionMenuEntry?,
    showButton: Boolean = save != null || action != null && point != null,
    content: @Composable (manage: () -> Unit, more: @Composable () -> Unit) -> Unit,
) {
    val context = LocalMangaContext.current
    val desktop = platformKind == PlatformKind.DESKTOP
    val label = "《${book.title}》操作"
    var expanded by remember(book.key, point?.location, action?.label, active) { mutableStateOf(false) }
    val manage: () -> Unit = { if (active) expanded = true }
    val choices: List<ActionMenuEntry> = if (!desktop && (!active || !expanded)) emptyList() else buildList {
        add(ActionMenuEntry("查看作品目录", icon = Icons.AutoMirrored.Outlined.MenuBook, onClick = onOpen))
        if (point != null) add(ActionMenuEntry(listOfNotNull("继续阅读", resumeSource).joinToString(" · "),
            icon = Icons.Outlined.PlayArrow) { onResume(point) })
        if (action != null) add(action)
        if (save != null) add(save)
        if (book.title.isNotBlank()) add(ActionMenuEntry("复制书名", icon = Icons.Outlined.ContentCopy) {
            copyMediaName(context, book.title, "书名")
        })
    }
    val more: @Composable () -> Unit = {
        val trigger = remember(book.key) { FocusRequester() }
        Box(Modifier.focusRequester(trigger)) {
            if (showButton || expanded && artwork && save != null) {
                if (artwork) ArtworkMoreButton(label, expanded, active, manage)
                else MotionIconButton(manage, Modifier.size(44.dp), enabled = active, tooltip = label) {
                    Icon(Icons.Outlined.MoreHoriz, label, Modifier.size(18.dp))
                }
            }
            NovelActionMenu(trigger, expanded, active, choices, { expanded = false })
        }
    }
    DesktopContextMenuArea(if (desktop) choices else emptyList(), enabled = active && !expanded) {
        content(manage, more)
    }
}

/** The wall and the shelf share title baselines and one secondary hit area. Images never own navigation. */
@Composable
internal fun NovelBookCard(
    book: NovelBook, byline: String, note: String?, point: NovelCheckpoint?,
    wide: Boolean, active: Boolean, onOpen: () -> Unit, onResume: (NovelCheckpoint) -> Unit,
    modifier: Modifier = Modifier, highlight: String = "", accent: Boolean = false, error: Boolean = false,
    resumeSource: String? = null, action: ActionMenuEntry? = null, save: ActionMenuEntry? = null,
    chooseBeforeResume: Boolean = false, loadCover: Boolean = active,
) {
    val colors = MaterialTheme.colorScheme
    val input = remember(book.key) { MutableInteractionSource() }
    val desktop = platformKind == PlatformKind.DESKTOP
    var focus by remember(book.key) { mutableStateOf(false) }
    val hovered = if (desktop) input.collectIsHoveredAsState().value else false
    val fill = when {
        focus -> colors.primary.copy(alpha = .12f)
        hovered -> colors.onSurface.copy(alpha = .06f)
        else -> Color.Transparent
    }
    val ink = when {
        error -> colors.error
        accent -> colors.primary
        else -> colors.onSurfaceVariant
    }
    val reveal = action != null && point != null || save != null && (!desktop || focus || hovered)
    NovelBookCommands(book, active, true, onOpen, point, resumeSource, onResume, action, save, reveal) { manage, more ->
        Column(modifier.fillMaxWidth().background(fill, RoundedCornerShape(10.dp))
            .onFocusChanged { focus = it.hasFocus }
            .novelWorkClick(input, active, "查看《${book.title}》目录", onOpen, manage)) {
            Box(Modifier.fillMaxWidth()) {
                NovelCover(book, Modifier.fillMaxWidth().aspectRatio(2f / 3f).mangaCoverCard(10.dp, 5.dp),
                    canRetry = active, load = loadCover)
                Box(Modifier.align(Alignment.TopEnd)) { more() }
            }
            Text(searchMatchText(book.title, highlight, colors.primary), Modifier.fillMaxWidth().padding(top = 8.dp),
                style = if (wide) browseTitleStyle(16.sp, 22.sp) else browseTitleStyle(14.sp, 19.sp),
                color = colors.onSurface, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(searchMatchText(byline, highlight, colors.primary), Modifier.padding(top = 3.dp),
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (point != null || action != null || !note.isNullOrBlank()) key(point?.location, action?.label) {
                val directResume = point?.takeUnless { (error || chooseBeforeResume) && action != null }
                val primary = when {
                    directResume != null -> "续读 · " + (resumeSource ?: directResume.paragraphPosition())
                    else -> action?.label
                }
                val detail = when {
                    chooseBeforeResume -> resumeSource
                    directResume != null && resumeSource != null -> directResume.chapterPosition()
                    directResume != null -> listOfNotNull(note, directResume.chapter.title.takeIf(String::isNotBlank))
                        .joinToString(" · ")
                    else -> note
                }
                val direct = when {
                    !active -> Modifier
                    directResume != null -> Modifier.novelAction("继续阅读${directResume.book.title}，" +
                        directResume.chapterPosition()) { onResume(directResume) }
                    action != null && action.enabled -> Modifier.novelAction(action.label, action.onClick)
                    else -> Modifier
                }
                Column(Modifier.fillMaxWidth().heightIn(min = 44.dp).then(direct).padding(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (primary != null) Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        val glyph = if (directResume != null) Icons.Outlined.PlayArrow else action?.icon
                        val color = if (directResume != null || !error) colors.primary else colors.error
                        if (glyph != null) Icon(glyph, null, Modifier.size(15.dp), tint = color)
                        Text(primary, color = color, style = MaterialTheme.typography.labelMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (!detail.isNullOrBlank()) Text(searchMatchText(detail, highlight, colors.primary),
                        color = ink, style = MaterialTheme.typography.labelMedium,
                        maxLines = if (primary == null || directResume != null && note != null) 2 else 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

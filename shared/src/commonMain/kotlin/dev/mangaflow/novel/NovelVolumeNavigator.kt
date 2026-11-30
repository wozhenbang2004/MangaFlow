package dev.mangaflow.novel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.DetailForeground
import dev.mangaflow.ui.DetailSecondary
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress
import kotlinx.coroutines.flow.first

@Composable
internal fun NovelVolumeNavigator(
    volumes: List<NovelVolume>, selected: String?, readingVolume: String?, width: Dp,
    focusActive: Boolean, onFocusHandled: () -> Unit, onSelect: (String) -> Unit, onEnter: (String) -> Unit, onShowAll: () -> Unit,
) {
    val active = volumes.indexOfFirst { it.id == selected }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = active.coerceAtLeast(0))
    val focus = remember { FocusRequester() }
    val towardChapters = if (LocalLayoutDirection.current == LayoutDirection.Ltr) Key.DirectionRight else Key.DirectionLeft
    val colors = MaterialTheme.colorScheme
    LaunchedEffect(selected, active, list) {
        if (active < 0) return@LaunchedEffect
        val visible = snapshotFlow { list.layoutInfo.visibleItemsInfo }.first { it.isNotEmpty() }
        if (visible.none { it.key == selected }) list.scrollToItem(active)
    }
    LaunchedEffect(focusActive, selected, active) {
        if (!focusActive || active < 0) return@LaunchedEffect
        if (list.layoutInfo.visibleItemsInfo.none { it.key == selected }) list.scrollToItem(active)
        snapshotFlow { list.layoutInfo.visibleItemsInfo.any { it.key == selected } }.first { it }
        withFrameNanos {}
        if (list.layoutInfo.visibleItemsInfo.any { it.key == selected }) runCatching { focus.requestFocus() }
        onFocusHandled()
    }
    Column(Modifier.width(width).fillMaxHeight().semantics { paneTitle = "分卷目录" }) {
        MotionTextButton(onShowAll, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            contentPadding = PaddingValues(horizontal = 10.dp)) {
            Text("分卷", Modifier.weight(1f).semantics { heading() }, color = DetailSecondary,
                style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Outlined.ExpandMore, "展开全部分卷", Modifier.size(17.dp), tint = DetailSecondary)
        }
        Row(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(Modifier.weight(1f).fillMaxHeight().selectableGroup(), state = list,
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                itemsIndexed(volumes, key = { _, volume -> volume.id }) { index, volume ->
                    val current = selected == volume.id
                    val interaction = remember { MutableInteractionSource() }
                    val shape = RoundedCornerShape(8.dp)
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .then(if (current) Modifier.focusRequester(focus) else Modifier)
                        .clip(shape).then(if (current) Modifier.background(colors.primaryContainer, shape) else Modifier)
                        .onPreviewKeyEvent { event ->
                            if (event.key != towardChapters) false else {
                                if (event.type == KeyEventType.KeyDown) onEnter(volume.id)
                                true
                            }
                        }
                        .selectable(current, interactionSource = interaction, indication = null, role = Role.Tab, onClick = { onSelect(volume.id) })
                        .motionPress(interaction, pressedScale = .99f)
                        .padding(start = 8.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (current) Box(Modifier.width(3.dp).height(18.dp).background(colors.onPrimaryContainer, shape))
                        Text(volume.title.ifBlank { "第 ${index + 1} 卷" }, Modifier.weight(1f),
                            color = if (current) colors.onPrimaryContainer else DetailForeground,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (volume.id == readingVolume) Icon(Icons.Filled.Bookmark, "上次阅读的分卷", Modifier.size(13.dp),
                            tint = if (current) colors.onPrimaryContainer else DetailSecondary)
                    }
                }
            }
            DesktopVerticalScrollbar(list, Modifier.fillMaxHeight().width(10.dp))
        }
    }
}

@Composable
internal fun NovelCompactIdentity(
    book: NovelBook, onBack: () -> Unit, onInfo: () -> Unit, onActions: () -> Unit,
    readDock: (@Composable (Modifier) -> Unit)?, dockWidth: Dp, modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        MotionIconButton(onBack, Modifier.size(44.dp), tooltip = "返回") { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", Modifier.size(19.dp)) }
        MotionTextButton(onInfo, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 2.dp)) {
            NovelCover(book, Modifier.size(width = 25.dp, height = 34.dp).clip(RoundedCornerShape(3.dp)))
            Text(book.title, Modifier.weight(1f).padding(start = 7.dp).semantics { heading() },
                color = DetailForeground, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Outlined.ChevronRight, "作品资料", Modifier.size(15.dp), tint = DetailSecondary)
        }
        readDock?.invoke(Modifier.widthIn(max = dockWidth))
        MotionIconButton(onActions, Modifier.size(44.dp), tooltip = "作品操作") { Icon(Icons.Outlined.MoreHoriz, "作品操作", Modifier.size(19.dp)) }
    }
}

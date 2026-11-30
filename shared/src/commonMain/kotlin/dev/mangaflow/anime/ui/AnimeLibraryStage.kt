package dev.mangaflow.anime.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.anime.AnimeLibraryEntry
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberKeyboardNavigation

/** A stable series owns the artwork and its explicit resume action. Browsing only changes the preview. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AnimeLibraryStage(
    entries: List<AnimeLibraryEntry>, entry: AnimeLibraryEntry, active: Boolean, compact: Boolean,
    actionLabel: String?, backdrop: HazeState, onSelect: (String) -> Unit,
    onPrimary: () -> Unit, onDetails: () -> Unit, onHistory: (() -> Unit)?, onManage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val workId = entry.subject.id
    val rail = rememberLazyListState()
    val index = remember(entries, workId) { entries.indexOfFirst { it.subject.id == workId } }
    val primary = remember { FocusRequester() }
    val details = remember { FocusRequester() }
    val episodes = remember { FocusRequester() }
    val manage = remember { FocusRequester() }
    val cover = remember { FocusRequester() }
    val keyboard = rememberKeyboardNavigation()
    var returnWork by rememberSaveable { mutableStateOf<String?>(null) }
    var returnControl by rememberSaveable { mutableStateOf<String?>(null) }
    fun activate(control: String, action: () -> Unit) {
        if (!active) return
        returnWork = workId.takeIf { keyboard() }
        returnControl = control.takeIf { returnWork != null }
        action()
    }
    // A return can recompose this route from saved state or reactivate the same one after a sheet.
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        val requester = if (returnWork == workId && keyboard()) when (returnControl) {
            "primary" -> primary
            "details" -> if (actionLabel != null) details else primary
            "history" -> if (onHistory != null) episodes else primary
            "manage" -> manage
            "cover" -> if (entries.size > 1) cover else primary
            else -> null
        } else null
        if (requester != null) {
            if (requester === cover && index >= 0 && rail.layoutInfo.visibleItemsInfo.none { it.key == workId })
                rail.scrollToItem(index)
            withFrameNanos { }
            if (keyboard()) runCatching { requester.requestFocus() }
        }
        returnControl = null
        returnWork = null
    }
    LaunchedEffect(workId, index, active, entries.size) {
        if (active && index >= 0 && entries.size > 1 &&
            rail.layoutInfo.visibleItemsInfo.none { it.key == workId }) rail.scrollToItem(index)
    }
    val motion = LocalMotionEnabled.current
    val colors = MaterialTheme.colorScheme
    val record = entry.resume?.takeIf { it.belongsToWatchHistory(workId) }
    Column(modifier.fillMaxSize().motionInputGate(active)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AnimeDetailStage(subject = entry.subject, metadata = entry.nativeMetadata, scores = emptyList(),
                backdrop = backdrop, topInset = 0.dp, stageHeight = 0.dp, compact = compact, active = active,
                collapsed = false, artworkPane = true,
                caption = {
                    if (record != null) {
                        val location = remember(workId, entry.catalogDetail, record) { animeWatchLocation(entry, record) }
                        Text(location, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (actionLabel == null) Text(AnimeHistoryPlayback.UNAVAILABLE.label, color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (!record.completed) animeWatchFraction(record)?.let { fraction ->
                            AnimeWatchProgressLine(fraction, Modifier.widthIn(max = 196.dp).fillMaxWidth().padding(vertical = 3.dp))
                        }
                    } else {
                        val facts = listOfNotNull(animeDetailFacts(entry.subject, entry.nativeMetadata).takeIf(String::isNotBlank),
                            animeStatusLabel(entry.status).takeIf { entry.followed }).joinToString(" · ")
                        if (facts.isNotBlank()) Text(facts, color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (!compact) AnimeSubjectRatings(entry.subject, enabled = active)
                }, play = { placement ->
                    key(workId, record?.episodeId, actionLabel) {
                        MotionButton({ activate("primary", onPrimary) }, modifier = placement.focusRequester(primary).heightIn(min = 48.dp),
                            enabled = active) {
                            Icon(if (actionLabel == null) Icons.Outlined.ViewList else Icons.Outlined.PlayArrow, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(actionLabel ?: "详情与选集", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }, follow = {
                    key(workId) {
                        Row(Modifier.focusGroup(), verticalAlignment = Alignment.CenterVertically) {
                            if (actionLabel != null) MotionIconButton({ activate("details", onDetails) },
                                modifier = Modifier.focusRequester(details).size(48.dp), enabled = active, tooltip = "详情与选集") {
                                Icon(Icons.Outlined.ViewList, "详情与选集", Modifier.size(19.dp))
                            }
                            if (onHistory != null) MotionIconButton({ activate("history", onHistory) },
                                modifier = Modifier.focusRequester(episodes).size(48.dp), enabled = active, tooltip = "逐集观看记录") {
                                Icon(Icons.Outlined.History, "逐集观看记录", Modifier.size(19.dp))
                            }
                            MotionIconButton({ activate("manage", onManage) }, modifier = Modifier.focusRequester(manage).size(48.dp),
                                enabled = active, tooltip = "管理这部番剧") {
                                Icon(Icons.Outlined.MoreHoriz, "管理这部番剧", Modifier.size(19.dp))
                            }
                        }
                    }
                })
        }
        if (entries.size > 1) {
            val paged = platformKind == PlatformKind.DESKTOP && (rail.canScrollBackward || rail.canScrollForward)
            val height = if (compact) 56.dp else 84.dp
            Row(Modifier.fillMaxWidth().padding(horizontal = if (compact) 8.dp else 20.dp, vertical = if (compact) 3.dp else 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (paged) {
                    MotionIconButton({ entries.getOrNull(index - 1)?.let { onSelect(it.subject.id) } },
                        enabled = active && index > 0, modifier = Modifier.size(48.dp), tooltip = "上一部番剧") {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "上一部番剧", Modifier.size(18.dp))
                    }
                }
                LazyRow(Modifier.weight(1f).selectableGroup().focusGroup(), state = rail, userScrollEnabled = active,
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp)) {
                    items(entries, key = { it.subject.id }, contentType = { "library-cover" }) { item ->
                        val id = item.subject.id
                        val current = id == workId
                        val interaction = remember(id) { MutableInteractionSource() }
                        var armed by remember(id, active) { mutableStateOf<Key?>(null) }
                        val shape = RoundedCornerShape(if (compact) 8.dp else 10.dp)
                        val border by animateColorAsState(if (current) colors.primary else Color.Transparent,
                            if (motion) tween(MangaMotion.Quick) else snap(), label = "library-cover-selection")
                        Box(Modifier.size(width = if (compact) 48.dp else 62.dp, height = height)
                            .then(if (current) Modifier.focusRequester(cover) else Modifier)
                            .onFocusChanged {
                                if (!it.isFocused) armed = null
                                else if (active && !current && keyboard()) onSelect(id)
                            }.onPreviewKeyEvent { event ->
                                val confirm = event.key == Key.Enter || event.key == Key.NumPadEnter ||
                                    event.key == Key.DirectionCenter || event.key == Key.ButtonA || event.key == Key.Spacebar
                                if (!active || !confirm || event.isAltPressed || event.isCtrlPressed ||
                                    event.isMetaPressed || event.isShiftPressed) false else {
                                    if (event.type == KeyEventType.KeyDown) armed = event.key
                                    else if (event.type == KeyEventType.KeyUp) {
                                        val owned = armed == event.key
                                        armed = null
                                        if (owned) {
                                            if (current) activate("cover", onPrimary) else onSelect(id)
                                        }
                                    }
                                    true
                                }
                            }.clip(shape).combinedClickable(interactionSource = interaction, indication = null, enabled = active,
                                role = Role.Tab, onClickLabel = "预览这部番剧", onClick = { onSelect(id) },
                                onDoubleClick = { if (current) activate("cover", onPrimary) else onSelect(id) })
                            .motionPress(interaction, enabled = active, pressedScale = .975f)
                            .semantics { selected = current; contentDescription = item.subject.title }
                            .border(2.dp, border, shape).padding(3.dp)) {
                            val jacket = item.nativeMetadata?.takeIf { item.subject.coverUrl.isBlank() && it.coverUrl.isNotBlank() }
                                ?: item.subject
                            AnimePoster(jacket.coverUrl, Modifier.fillMaxSize().clearAndSetSemantics { }, animePosterSourceId(jacket),
                                title = item.subject.title)
                        }
                    }
                }
                if (paged) {
                    MotionIconButton({ entries.getOrNull(index + 1)?.let { onSelect(it.subject.id) } },
                        enabled = active && index < entries.lastIndex, modifier = Modifier.size(48.dp), tooltip = "下一部番剧") {
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, "下一部番剧", Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

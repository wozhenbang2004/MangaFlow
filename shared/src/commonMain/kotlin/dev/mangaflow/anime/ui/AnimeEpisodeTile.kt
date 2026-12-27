package dev.mangaflow.anime.ui

import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mangaflow.anime.AnimeEpisode
import dev.mangaflow.anime.AnimeEpisodeKind
import dev.mangaflow.anime.AnimeEpisodeAvailability
import dev.mangaflow.anime.AnimeWatchProgress
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.DesktopContextMenuArea
import dev.mangaflow.ui.DesktopMenuAction
import dev.mangaflow.ui.mangaMetricValueStyle
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionSwap
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.rememberFeelFeedback

/** A requested episode must not inherit the previous episode's play glyph. */
internal enum class AnimeEpisodeDelivery(val label: String, val waiting: Boolean = false) {
    REQUESTED("已点选", true),
    SEARCHING("查找来源", true),
    SWITCHING("切换来源", true),
    OPENING("正在打开", true),
    BUFFERING("缓冲中", true),
    CONFIRM("等待确认"),
    FAILED("播放未完成"),
    AUDIO("仅音频"),
    READY("播放器就绪"),
    FRAME("画面已显示"),
    ENDED("已结束"),
}

internal fun animeEpisodeGridColumns(available: Dp, fontScale: Float, wide: Boolean = false): Int {
    val gap = 8.dp
    val minimum = (if (wide) 98.dp else 64.dp) * fontScale.coerceAtLeast(1f)
    return ((available + gap) / (minimum + gap)).toInt().coerceIn(1, if (wide) 7 else 4)
}

/** Only the selected catalogue participates. A completed special never advances the main series. */
@Composable
internal fun AnimeEpisodeCount(
    episodes: List<AnimeEpisode>,
    completed: Set<String>,
    modifier: Modifier = Modifier,
) {
    val watched = remember(episodes, completed) {
        if (completed.isEmpty()) 0 else episodes.count { it.id in completed }
    }
    val count = episodes.size
    val caption = when {
        count == 0 -> "全部剧集"
        watched == 0 -> "共 $count 集"
        else -> "已看 $watched / $count 集"
    }
    val colors = MaterialTheme.colorScheme
    Column(modifier.semantics(mergeDescendants = true) { heading() }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(caption, style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
            color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (watched > 0) Box(Modifier.widthIn(max = 148.dp).fillMaxWidth().height(3.dp)
            .clip(RoundedCornerShape(50)).background(colors.surfaceVariant)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(watched.toFloat() / count).background(colors.primary))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AnimeEpisodeTile(
    episode: AnimeEpisode,
    availability: AnimeEpisodeAvailability,
    progress: AnimeWatchProgress?,
    watched: Boolean,
    selectionLabel: String?,
    enabled: Boolean,
    onPlay: () -> Unit,
    onSources: () -> Unit,
    modifier: Modifier = Modifier,
    listRow: Boolean = false,
    onMore: (() -> Unit)? = null,
    titleFirst: Boolean = false,
    mobileDirectory: Boolean = false,
    numberGrid: Boolean = false,
    delivery: AnimeEpisodeDelivery? = null,
    localAvailable: Boolean? = null,
    narrowIdentity: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember(episode.id) { MutableInteractionSource() }
    val feedback = rememberFeelFeedback()
    val selectedEpisode = selectionLabel != null
    val motion = LocalMotionEnabled.current
    val selection = key(episode.subjectId, episode.id) {
        animateFloatAsState(if (selectedEpisode) 1f else 0f,
            if (motion) spring(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness) else snap(),
            label = "episode-selection")
    }
    val showPlayMark by remember(selection) { derivedStateOf { selection.value > .005f } }
    val label = animeEpisodeLabel(episode)
    val showNumber = !listRow && episode.kind == AnimeEpisodeKind.MAIN && !episode.subjectId.startsWith("native:")
    val subtitle = animeEpisodeSubtitle(episode)
    val desktopRow = listRow && platformKind == PlatformKind.DESKTOP
    // On a narrow row the number is part of the caption, leaving the title
    // the whole text column beside the source action.
    val ordinal = if (!narrowIdentity && (desktopRow || mobileDirectory && listRow) &&
        subtitle != null && episode.kind == AnimeEpisodeKind.MAIN &&
        !episode.subjectId.startsWith("native:") && episode.number.isFinite() && episode.number > 0)
        animeEpisodeNumber(episode.number) else null
    val sourceState = if (localAvailable == true) "可离线" else if (localAvailable == false &&
        availability != AnimeEpisodeAvailability.UPCOMING) "选择来源" else when (availability) {
        AnimeEpisodeAvailability.UPCOMING -> "尚未放送"
        AnimeEpisodeAvailability.RECENTLY_FAILED -> "来源未就绪"
        AnimeEpisodeAvailability.CHECKING -> "正在查找来源"
        AnimeEpisodeAvailability.UNMATCHED -> "暂无匹配来源"
        AnimeEpisodeAvailability.MATCHED -> null
    }
    val headline = if (titleFirst || ordinal != null) subtitle ?: label else if (showNumber) animeEpisodeNumber(episode.number) else label
    val caption = if ((mobileDirectory || narrowIdentity) && listRow) {
        val position = progress?.takeIf { !watched && !it.completed && it.positionMs > 0 }?.let { "看至 " + animeTime(it.positionMs) }
        val identity = label.takeIf { subtitle != null && ordinal == null }
        val availabilityNote = when (availability) {
            AnimeEpisodeAvailability.CHECKING -> null
            AnimeEpisodeAvailability.RECENTLY_FAILED -> "上次播放失败"
            else -> sourceState
        }
        listOfNotNull(identity, selectionLabel, position, availabilityNote).joinToString(" · ").takeIf(String::isNotEmpty)
    } else if (ordinal != null) {
        val position = progress?.takeIf { !watched && !it.completed && it.positionMs > 0 }?.let { "看至 " + animeTime(it.positionMs) }
        listOfNotNull(selectionLabel, sourceState, position).joinToString(" · ").takeIf(String::isNotEmpty)
    } else if (titleFirst && subtitle != null) listOfNotNull(label, sourceState ?: selectionLabel).joinToString(" · ")
    else when (availability) {
        AnimeEpisodeAvailability.UPCOMING, AnimeEpisodeAvailability.RECENTLY_FAILED -> sourceState
        else -> subtitle ?: selectionLabel ?: sourceState.takeIf { listRow }
    }
    val menuLabel = if (onMore != null) "本集操作" else "选择本集来源"
    val menu = onMore ?: onSources
    val actionLabel = if (localAvailable == true) "离线播放 $label" else if (localAvailable == false)
        "选择 $label 的来源" else when (availability) {
        AnimeEpisodeAvailability.UPCOMING -> "查看 $label 的放送与来源"
        AnimeEpisodeAvailability.CHECKING, AnimeEpisodeAvailability.UNMATCHED -> "查找 $label 的片源并播放"
        AnimeEpisodeAvailability.RECENTLY_FAILED -> "尝试播放 $label"
        AnimeEpisodeAvailability.MATCHED -> "播放 $label"
    }
    val ink = when {
        selectedEpisode -> if (desktopRow) colors.onSurface else colors.onPrimaryContainer
        watched -> colors.onSurfaceVariant
        else -> colors.onSurface
    }
    val shape = RoundedCornerShape(12.dp)
    val surface = if (listRow) Color.Transparent else lerp(colors.surface, colors.onSurface, if (mobileDirectory) .055f else .035f)
    val selectedSurface = if (desktopRow) lerp(colors.surface, colors.primary, .105f) else colors.primaryContainer
    val markInk = when {
        delivery == AnimeEpisodeDelivery.FAILED -> colors.error
        desktopRow -> colors.primary
        else -> colors.onPrimaryContainer
    }
    val playMark: @Composable (Dp) -> Unit = { side ->
        if (showPlayMark) MotionSwap(delivery, Modifier.size(if (listRow) 17.dp else side).graphicsLayer {
            val amount = selection.value.coerceIn(0f, 1f)
            alpha = amount
            scaleX = .72f + .28f * amount
            scaleY = scaleX
        }.clearAndSetSemantics { }) { stage ->
            when {
                stage?.waiting == true -> MotionBusyIndicator(Modifier.fillMaxSize(), markInk, 1.5.dp)
                stage == AnimeEpisodeDelivery.FAILED -> Icon(Icons.Outlined.ErrorOutline, null, Modifier.fillMaxSize(), tint = markInk)
                stage == AnimeEpisodeDelivery.CONFIRM -> Icon(Icons.Outlined.Schedule, null, Modifier.fillMaxSize(), tint = markInk)
                else -> Icon(Icons.Filled.PlayArrow, null, Modifier.fillMaxSize(), tint = markInk)
            }
        }
    }
    val sourcesLabel = "选择本集来源"
    Box(modifier) {
        DesktopContextMenuArea(if (!enabled || platformKind != PlatformKind.DESKTOP) emptyList() else buildList {
            add(DesktopMenuAction(sourcesLabel, icon = Icons.Outlined.Tune, onClick = onSources))
            if (onMore != null) add(DesktopMenuAction(menuLabel, icon = Icons.Outlined.MoreHoriz, onClick = onMore))
        }) {
            Box(Modifier.fillMaxWidth().motionPress(interaction, enabled = enabled, pressedScale = .98f)
                .clip(shape).drawBehind {
                    drawRect(surface)
                    val amount = selection.value.coerceIn(0f, 1f)
                    if (amount > 0f) {
                        val width = size.width * amount
                        drawRoundRect(selectedSurface,
                            topLeft = Offset(if (layoutDirection == LayoutDirection.Ltr) size.width - width else 0f, 0f),
                            size = Size(width, size.height), cornerRadius = CornerRadius(12.dp.toPx()), alpha = amount)
                        if (delivery == AnimeEpisodeDelivery.FAILED) drawRect(colors.error, alpha = .09f * amount)
                        else if (delivery?.waiting == true) drawRect(markInk, alpha = .055f * amount)
                    }
                }
                .combinedClickable(interactionSource = interaction, indication = null, enabled = enabled,
                    role = Role.Button, onClickLabel = actionLabel,
                    onClick = {
                        feedback.perform(FeelEvent.Selection)
                        if (availability == AnimeEpisodeAvailability.UPCOMING) onSources() else onPlay()
                    },
                    onLongClickLabel = menuLabel, onLongClick = menu)
                .semantics(mergeDescendants = true) {
                    selected = selectedEpisode
                    contentDescription = listOfNotNull(label, subtitle).joinToString("，")
                    stateDescription = listOfNotNull(selectionLabel, animeWatchProgressDescription(progress, watched),
                        sourceState).joinToString("，")
                    if (enabled) customActions = listOf(CustomAccessibilityAction(sourcesLabel) { onSources(); true })
                }
                .heightIn(min = if (desktopRow || mobileDirectory && listRow) 58.dp else if (listRow) 52.dp else 48.dp)
                .padding(horizontal = if (listRow && !narrowIdentity) 12.dp else 8.dp, vertical = 6.dp),
                contentAlignment = Alignment.CenterStart) {
                val hasProgress = watched || progress != null
                val details: @Composable (Modifier) -> Unit = { textArea ->
                    Column(textArea, verticalArrangement = Arrangement.spacedBy(if (desktopRow) 4.dp else 2.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(headline, Modifier.weight(1f),
                                style = if (showNumber) mangaMetricValueStyle(19.sp, 24.sp)
                                    else if (desktopRow || mobileDirectory && listRow) MaterialTheme.typography.titleSmall
                                    else MaterialTheme.typography.labelLarge,
                                fontWeight = if (selectedEpisode) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = if (titleFirst || ordinal != null || episode.subjectId.startsWith("native:")) 2 else 1,
                                color = ink, overflow = TextOverflow.Ellipsis)
                            if (localAvailable == true) Icon(Icons.Outlined.DownloadForOffline, null,
                                Modifier.size(14.dp), tint = if (selectedEpisode && !desktopRow) colors.onPrimaryContainer else colors.primary)
                            if (listRow) playMark(12.dp)
                            if (listRow && hasProgress) AnimeWatchProgressMark(progress, watched,
                                Modifier.clearAndSetSemantics { }, size = 12.dp)
                        }
                        if (caption != null || !listRow && (hasProgress || delivery != null)) Row(Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            if (caption != null) Text(caption, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
                                color = if (selectedEpisode && !desktopRow) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                maxLines = if (narrowIdentity) 2 else 1, overflow = TextOverflow.Ellipsis)
                            else Spacer(Modifier.weight(1f))
                            if (!listRow) playMark(10.dp)
                            if (!listRow && hasProgress) AnimeWatchProgressMark(progress, watched,
                                Modifier.clearAndSetSemantics { }, size = 11.dp)
                        }
                    }
                }
                if ((mobileDirectory || numberGrid) && !listRow && showNumber) {
                    // Give numbers a stable centre. Long titles stay available in list view and
                    // the long-press menu, instead of leaving one truncated character per tile.
                    Box(Modifier.fillMaxWidth().heightIn(min = 38.dp), contentAlignment = Alignment.Center) {
                        Text(headline, style = mangaMetricValueStyle(if (headline.length > 3) 15.sp else 18.sp, 23.sp),
                            fontWeight = if (selectedEpisode) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (!selectedEpisode && availability == AnimeEpisodeAvailability.UPCOMING)
                                colors.onSurfaceVariant else ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Box(Modifier.align(Alignment.TopEnd)) {
                            when {
                                selectedEpisode -> playMark(11.dp)
                                availability == AnimeEpisodeAvailability.UPCOMING ->
                                    Icon(Icons.Outlined.Schedule, null, Modifier.size(11.dp), tint = colors.onSurfaceVariant)
                                availability == AnimeEpisodeAvailability.RECENTLY_FAILED ->
                                    Icon(Icons.Outlined.Refresh, null, Modifier.size(11.dp), tint = colors.error)
                            }
                        }
                        if (localAvailable == true) Icon(Icons.Outlined.DownloadForOffline, null,
                            Modifier.align(Alignment.TopStart).size(11.dp), tint = colors.primary)
                        if (hasProgress) AnimeWatchProgressMark(progress, watched,
                            Modifier.align(Alignment.BottomEnd).clearAndSetSemantics { }, size = 11.dp)
                    }
                } else if (ordinal != null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text(ordinal, Modifier.widthIn(min = 35.dp, max = 66.dp).clearAndSetSemantics { },
                        style = mangaMetricValueStyle(20.sp, 26.sp), fontWeight = FontWeight.Medium,
                        color = if (selectedEpisode) colors.primary else colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    details(Modifier.weight(1f))
                } else details(Modifier.fillMaxWidth())
            }
        }
    }
}

package dev.mangaflow.anime.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.LocalGlassAccessibilitySettings
import dev.mangaflow.anime.AnimeController
import dev.mangaflow.anime.AnimeEpisode
import dev.mangaflow.anime.AnimeLibraryEntry
import dev.mangaflow.anime.AnimeScreenState
import dev.mangaflow.anime.isHandoff
import dev.mangaflow.anime.downloads.AnimeDownloadEntry
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.CollectionTabs
import dev.mangaflow.ui.ChoiceMenu
import dev.mangaflow.ui.DesktopContextMenuArea
import dev.mangaflow.ui.DesktopMenuAction
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.ResumeSpotlight
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberTabLabelPixels
import dev.mangaflow.ui.platform.PlatformNotices
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal enum class AnimeHomeShelf(val title: String) {
    PUBLIC("推荐"), PICKS("为你选"), WATCH("继续观看"),
}

internal enum class AnimeWatchSubset(val label: String) {
    ALL("全部进度"), IN_EPISODE("本集未完"), NEXT("有下一集"), OFFLINE("离线进度"),
}

/** The public grid and the private shelves share navigation, never their scroll or data source. */
@Composable
internal fun AnimeHomeShelves(shelf: AnimeHomeShelf, picksEnabled: Boolean, active: Boolean,
    onSelect: (AnimeHomeShelf) -> Unit, onOpenFollowed: () -> Unit, shortcuts: (@Composable () -> Unit)?) {
    val shelves = remember(picksEnabled) { AnimeHomeShelf.entries.filter { picksEnabled || it != AnimeHomeShelf.PICKS } }
    val full = remember(shelves) { shelves.map { it.title } }
    val compact = remember(shelves) { shelves.map { if (it == AnimeHomeShelf.WATCH) "续看" else it.title } }
    val selected = shelves.indexOf(shelf).coerceAtLeast(0)
    val pixels = rememberTabLabelPixels(full + compact + "我的追番", 14.sp, FontWeight.SemiBold, FontWeight.Medium)
    val density = LocalDensity.current
    val cells = remember(pixels, density) { with(density) { pixels.map { maxOf(44.dp, it.toDp() + 12.dp) } } }
    val fullWidth = cells.take(full.size).fold(0.dp) { sum, cell -> sum + cell }
    val compactCells = cells.drop(full.size).take(compact.size)
    val compactWidth = compactCells.fold(0.dp) { sum, cell -> sum + cell }
    val scale = density.fontScale.coerceAtLeast(1f)
    val choose: (Int) -> Unit = { if (active) onSelect(shelves[it]) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // The calendar and bookmark keep their targets even if a retained preview arrives.
        // Only a width change can collapse a label. Never budget from the active tab alone.
        val minimumActions = if (shortcuts == null) 50.dp else 94.dp
        val separate = maxWidth < compactCells.maxOf { it } + 22.dp + 6.dp + minimumActions
        val calendar = when {
            shortcuts == null -> 6.dp
            maxWidth >= fullWidth + 56.dp + 94.dp * scale -> 94.dp * scale + 6.dp
            maxWidth >= compactWidth + 56.dp + 76.dp * scale -> 76.dp * scale + 6.dp
            else -> 50.dp
        }
        val followLabel = cells.last() + 32.dp
        val followWidth = if (maxWidth >= fullWidth + calendar + followLabel + 6.dp) followLabel else 44.dp
        val room = if (separate) maxWidth else maxWidth - calendar - followWidth - 6.dp
        val long = room >= fullWidth
        val width = minOf(room, (if (long) fullWidth else compactWidth) + 18.dp * scale * shelves.size)
        val tabs: @Composable () -> Unit = {
            CollectionTabs(if (long) full else compact, selected, choose, Modifier.width(width),
                enabled = active, descriptions = full)
        }
        val actions: @Composable RowScope.() -> Unit = {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                shortcuts?.invoke()
            }
            if (followWidth == 44.dp) {
                MotionIconButton(onOpenFollowed, Modifier.size(44.dp), enabled = active, tooltip = "我的追番") {
                    Icon(Icons.Outlined.Bookmarks, "我的追番", Modifier.size(20.dp))
                }
            } else MotionTextButton(onOpenFollowed, enabled = active,
                contentPadding = PaddingValues(horizontal = 8.dp), modifier = Modifier.width(followWidth).heightIn(min = 44.dp)) {
                Icon(Icons.Outlined.Bookmarks, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("我的追番", maxLines = 1, style = MaterialTheme.typography.labelLarge)
            }
        }
        Column(Modifier.fillMaxWidth()) {
            if (separate) tabs()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!separate) tabs()
                actions()
            }
        }
    }
}

/** What the card actually offered. A replacement file or remapped successor requires a fresh choice. */
internal data class AnimeDiscoveryResume(
    val entry: AnimeLibraryEntry,
    val next: AnimeEpisode? = null,
    val generation: String? = null,
    val offlineNext: AnimeController.OfflineContinuation? = null,
) {
    val action: String get() = next?.let { "下一集 · " + animeEpisodeLabel(it) } ?: "继续观看"

    fun current(controller: AnimeController, epoch: Long): AnimeLibraryEntry? {
        val live = controller.state.value
        if (live.libraryRestoreEpoch != epoch || controller.libraryRestoreEpoch != epoch || live.libraryReadUnavailable) return null
        val owner = live.library.firstOrNull { it.subject.id == entry.subject.id && it.resume == entry.resume } ?: return null
        val originals = if (owner.resume?.localDownloadId == null) emptyList() else controller.downloads.state.value.entries
        val now = live.discoveryResume(owner, controller, originals)
        return owner.takeIf { now == copy(entry = owner) }
    }
}

internal fun AnimeScreenState.discoveryResume(entry: AnimeLibraryEntry, controller: AnimeController,
    originals: List<AnimeDownloadEntry>): AnimeDiscoveryResume? {
    val row = entry.resume ?: return null
    val id = entry.subject.id
    if (libraryReadUnavailable || id.isBlank() || !row.belongsToWatchHistory(id) ||
        row.updatedAt <= (dismissedResume[id] ?: -1L)) return null
    if (row.completed) {
        if (row.localDownloadId != null) {
            val continuation = controller.offlineContinuation(id, row, originals) ?: return null
            return AnimeDiscoveryResume(entry, continuation.next.episode, offlineNext = continuation)
        }
        val next = controller.continuationTarget(id, row)?.takeIf { it.followsCompleted } ?: return null
        return AnimeDiscoveryResume(entry, next.episode)
    }
    if (row.positionMs <= 0L) return null
    if (row.localDownloadId == null) return AnimeDiscoveryResume(entry)
    val generation = controller.historyDownloadGeneration(id, row, originals) ?: return null
    return AnimeDiscoveryResume(entry, generation = generation)
}

@Composable
internal fun AnimeDiscoveryWatchShelf(
    state: AnimeScreenState, controller: AnimeController, scrolls: AnimeDiscoveryScrolls, backdrop: HazeState, active: Boolean,
    top: Dp, bottom: Dp, navigation: @Composable (Boolean) -> Unit, onOpenHistory: () -> Unit,
    onChooseSubset: (AnimeWatchSubset) -> Unit,
    onEpisodeHistory: (AnimeLibraryEntry) -> Unit, onResume: (AnimeLibraryEntry) -> Unit,
) {
    val offline = remember(state.library, state.libraryReadUnavailable, state.dismissedResume) {
        !state.libraryReadUnavailable && state.library.any { entry ->
            val row = entry.resume
            row?.localDownloadId != null && row.belongsToWatchHistory(entry.subject.id) &&
                row.updatedAt > (state.dismissedResume[entry.subject.id] ?: -1L)
        }
    }
    // Progress bytes and source discovery events do not invalidate this local list.
    val originals = if (offline) controller.downloads.playable.collectAsStateWithLifecycle().value else emptyList()
    val bySubject = remember(originals) { originals.groupBy { it.subject.id } }
    val scroll = scrolls.watchHistory
    val artwork = rememberDiscoveryArtwork(active, scroll)
    val selected = scrolls.watchSubset
    val all = remember(controller, state.library, state.libraryReadUnavailable, state.libraryRestoreEpoch,
        state.detail, state.dismissedResume, state.episodeProgress, bySubject) {
        if (state.libraryReadUnavailable) emptyList() else state.library.mapNotNull { entry ->
            state.discoveryResume(entry, controller, bySubject[entry.subject.id].orEmpty())
        }.sortedByDescending { it.entry.resume?.updatedAt }
    }
    val subsets = remember(all) {
        mapOf(AnimeWatchSubset.ALL to all, AnimeWatchSubset.IN_EPISODE to all.filter { it.next == null },
            AnimeWatchSubset.NEXT to all.filter { it.next != null },
            AnimeWatchSubset.OFFLINE to all.filter { it.entry.resume?.localDownloadId != null })
    }
    val entries = subsets.getValue(selected)
    val latest = entries.firstOrNull()
    val remaining = remember(entries) { entries.drop(1) }
    fun choose(item: AnimeDiscoveryResume, action: (AnimeLibraryEntry) -> Unit) {
        if (!active) return
        val current = item.current(controller, state.libraryRestoreEpoch)
        if (current != null) action(current) else PlatformNotices.show("观看记录或离线文件已变化，请重新选择。")
    }
    fun commands(item: AnimeDiscoveryResume) = if (platformKind == PlatformKind.DESKTOP) listOf(
        DesktopMenuAction(item.action, icon = Icons.Filled.PlayArrow) { choose(item, onResume) },
        DesktopMenuAction("逐集观看记录", icon = Icons.Outlined.History) { choose(item, onEpisodeHistory) },
    ) else emptyList()
    BoxWithConstraints(Modifier.fillMaxSize().mangaHazeSource(backdrop).motionInputGate(active)) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val inset = animeDiscoveryInset(maxWidth, state.discoveryColumns, animeDiscoveryColumns(maxWidth, state.discoveryColumns))
        val width = (maxWidth - inset * 2).coerceAtLeast(1.dp)
        val wide = width >= 600.dp * scale
        val gap = if (wide) 14.dp else 8.dp
        val columns = if (wide && remaining.size > 1) ((width + gap) / (224.dp * scale + gap)).toInt()
            .coerceIn(2, 6) else 1
        val cardWidth = (width - gap * (columns - 1)) / columns
        LazyVerticalGrid(GridCells.Fixed(columns), state = scroll, modifier = Modifier.fillMaxSize(),
            userScrollEnabled = active, contentPadding = PaddingValues(start = inset, end = inset, top = top + 4.dp, bottom = bottom),
            verticalArrangement = Arrangement.spacedBy(gap), horizontalArrangement = Arrangement.spacedBy(gap)) {
            item(key = "watch-shelves", span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    navigation(active)
                    if (all.isNotEmpty()) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        val labels = AnimeWatchSubset.entries.map { "${it.label} · ${subsets.getValue(it).size} 部" }
                        ChoiceMenu(labels, selected.ordinal, { onChooseSubset(AnimeWatchSubset.entries[it]) },
                            active, Modifier.weight(1f))
                        if (width < 260.dp * scale) MotionIconButton(onOpenHistory, Modifier.size(44.dp),
                            enabled = active, tooltip = "全部观看历史") {
                            Icon(Icons.Outlined.History, "全部观看历史", Modifier.size(19.dp))
                        } else MotionTextButton(onOpenHistory, enabled = active, contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text("全部历史", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
            if (latest == null) item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                val check = if (offline) {
                    val downloads = controller.downloads.state
                    val readiness = remember(downloads) {
                        downloads.map { it.loading to (it.readIssue != null) }.distinctUntilChanged()
                    }
                    readiness.collectAsStateWithLifecycle(initialValue =
                        downloads.value.loading to (downloads.value.readIssue != null)).value
                } else null
                when {
                    state.libraryReadUnavailable -> AnimeMessage("观看记录暂时无法读取", "本地记录已保留。")
                    check?.first == true -> AnimeQuietLabel("正在核对离线剧集")
                    check?.second == true -> AnimeMessage("离线记录暂时无法读取", "观看历史仍可查看。",
                        action = "全部观看历史", onAction = onOpenHistory)
                    all.isNotEmpty() && selected != AnimeWatchSubset.ALL -> AnimeMessage("「${selected.label}」暂无记录",
                        action = "查看全部进度", onAction = { onChooseSubset(AnimeWatchSubset.ALL) })
                    else -> AnimeMessage("暂无可续看的番剧", "看过的剧集和已隐藏的进度可在观看历史中查找。",
                        action = "全部观看历史", onAction = onOpenHistory)
                }
            } else {
                item(key = "latest:" + latest.entry.subject.id, span = { GridItemSpan(maxLineSpan) }) {
                    val entry = latest.entry
                    val progress = entry.resume ?: return@item
                    val title = entry.subject.title.ifBlank { entry.subject.originalTitle.ifBlank { "未命名番剧" } }
                    val whenSeen = remember(progress.updatedAt) { animeWatchRecordTime(progress.updatedAt) }
                    val source = when {
                        progress.isHandoff -> "跨端接力"
                        progress.localDownloadId != null -> "离线"
                        else -> animeSourceName(progress.sourceId, state)
                    }
                    DesktopContextMenuArea(commands(latest), enabled = active) {
                        ResumeSpotlight(title, listOf(whenSeen, source).filter(String::isNotBlank).joinToString(" · "),
                            animeWatchLocation(entry, progress), latest.action, onResume = { choose(latest, onResume) },
                            cover = { modifier -> AnimeCoverImage(rememberLibraryPosters(entry), title,
                                modifier.clearAndSetSemantics { }, fade = true,
                                loadArtwork = artwork.shows("latest:" + entry.subject.id)) },
                            enabled = active, progress = animeWatchFraction(progress.takeUnless { it.completed }),
                            secondaryLabel = "逐集记录", onSecondary = { choose(latest, onEpisodeHistory) })
                    }
                }
                items(remaining, key = { "resume:" + it.entry.subject.id }) { item ->
                    val entry = item.entry
                    DesktopContextMenuArea(commands(item), enabled = active) {
                        AnimeDiscoveryResumeCard(entry, item.action, active, wide, solo = wide && columns == 1,
                            loadArtwork = artwork.shows("resume:" + entry.subject.id),
                            reflow = cardWidth < 220.dp * scale, onEpisodeHistory = { choose(item, onEpisodeHistory) },
                            onResume = { choose(item, onResume) })
                    }
                }
            }
        }
        if (platformKind == PlatformKind.DESKTOP) DesktopVerticalScrollbar(scroll,
            Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 2.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun AnimeDiscoveryResumeCard(entry: AnimeLibraryEntry, action: String, active: Boolean,
    wide: Boolean, solo: Boolean, reflow: Boolean, loadArtwork: Boolean, onEpisodeHistory: () -> Unit, onResume: () -> Unit) {
    val progress = entry.resume ?: return
    val colors = MaterialTheme.colorScheme
    val accessibility = LocalGlassAccessibilitySettings.current
    val opaque = accessibility.increaseContrast || accessibility.reduceTransparency
    val interaction = remember(entry.subject.id) { MutableInteractionSource() }
    val motion = LocalMotionEnabled.current
    val title = entry.subject.title.ifBlank { entry.subject.originalTitle.ifBlank { "未命名番剧" } }
    val click = Modifier.fillMaxWidth().clip(RoundedCornerShape(if (wide) 12.dp else 16.dp))
        .combinedClickable(interactionSource = interaction, indication = null,
            enabled = active, role = Role.Button, onClickLabel = action, onClick = onResume,
            onLongClickLabel = "逐集观看记录", onLongClick = onEpisodeHistory)
        .motionPress(interaction, enabled = active, pressedScale = .985f)
    val historyButton: @Composable () -> Unit = {
        MotionIconButton(onClick = onEpisodeHistory, enabled = active, modifier = Modifier.size(44.dp),
            tooltip = "逐集观看记录") {
            Icon(Icons.Outlined.History, "《${title}》逐集观看记录", Modifier.size(20.dp), tint = colors.onSurfaceVariant)
        }
    }
    if (solo) {
        val position = animeWatchLocation(entry, progress)
        Row(click.background(colors.surfaceContainerLow).semantics(mergeDescendants = true) {
            stateDescription = position
        }.padding(start = 10.dp, end = 18.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            AnimeResumePoster(entry, title, Modifier.width(144.dp).aspectRatio(16f / 9f), wide = true, loadArtwork = loadArtwork)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(position, Modifier.clearAndSetSemantics { }, color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!progress.completed) animeWatchFraction(progress)?.let { fraction ->
                    key(progress.episodeId) { AnimeWatchProgressLine(fraction, Modifier.widthIn(max = 340.dp)) }
                }
            }
            historyButton()
            Row(Modifier.widthIn(max = 168.dp * LocalDensity.current.fontScale.coerceAtLeast(1f))
                .background(colors.primaryContainer, RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.PlayArrow, null, Modifier.size(20.dp), tint = colors.onPrimaryContainer)
                Text(action, color = colors.onPrimaryContainer, style = MaterialTheme.typography.labelLarge,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        return
    }
    if (!wide && platformKind != PlatformKind.DESKTOP) {
        val savedEpisode = animeWatchedEpisodeName(entry, progress)
        val position = animeWatchPosition(progress)
        Row(click.background(colors.surfaceContainerLow).semantics(mergeDescendants = true) {
            stateDescription = "$savedEpisode，$position"
        }.padding(10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!reflow) Box(Modifier.width(52.dp).aspectRatio(2f / 3f)) {
                AnimeResumePoster(entry, title, Modifier.fillMaxSize(), wide = false, loadArtwork = loadArtwork)
                Box(Modifier.align(Alignment.BottomEnd).padding(3.dp).size(20.dp)
                    .background(colors.primaryContainer, RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.PlayArrow, null, Modifier.size(14.dp), tint = colors.onPrimaryContainer)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = animeWorkTitleStyle(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(if (progress.completed) action else savedEpisode, Modifier.clearAndSetSemantics { },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (progress.completed) colors.primary else colors.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!progress.completed) {
                    Text(position, Modifier.clearAndSetSemantics { }, color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    animeWatchFraction(progress)?.let { fraction ->
                        key(progress.episodeId) { AnimeWatchProgressLine(fraction, Modifier.padding(top = 3.dp)) }
                    }
                } else if (!reflow) Text("$savedEpisode · $position", Modifier.clearAndSetSemantics { },
                    style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            historyButton()
        }
        return
    }
    if (wide) {
        val hovered by interaction.collectIsHoveredAsState()
        val focused by interaction.collectIsFocusedAsState()
        val pressed by interaction.collectIsPressedAsState()
        val keyboard = LocalInputModeManager.current.inputMode == InputMode.Keyboard
        val highlighted = active && (pressed || hovered || focused && keyboard)
        val highlight = animateFloatAsState(if (highlighted) 1f else 0f,
            if (!motion) snap() else if (highlighted) tween(MangaMotion.Content, easing = MangaMotion.EnterEasing)
            else tween(MangaMotion.Quick, easing = MangaMotion.ExitEasing), label = "resume-art-focus")
        val episode = animeWatchedEpisodeName(entry, progress)
        Column(click.semantics { stateDescription = episode + "，" + animeWatchPosition(progress) },
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(2.04f).clip(RoundedCornerShape(11.dp))) {
                AnimeResumePoster(entry, title, Modifier.matchParentSize().graphicsLayer {
                    val scale = if (motion && !opaque) 1f + .025f * highlight.value else 1f
                    scaleX = scale
                    scaleY = scale
                }, wide = true, loadArtwork = loadArtwork)
                Box(Modifier.align(Alignment.TopStart).padding(8.dp).size(30.dp).graphicsLayer {
                    alpha = highlight.value
                    if (motion) translationY = (1f - highlight.value) * 3.dp.toPx()
                }.background(colors.surface, RoundedCornerShape(50)).clearAndSetSemantics { },
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp), tint = colors.onSurface)
                }
                Text(if (progress.completed) "已看完" else "看到 " + animeTime(progress.positionMs),
                    Modifier.align(Alignment.BottomEnd).padding(7.dp).clearAndSetSemantics { }
                        .background(colors.surface.copy(alpha = if (opaque) 1f else .93f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    color = colors.onSurface, style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!progress.completed) animeWatchFraction(progress)?.let { fraction ->
                    key(progress.episodeId) {
                        AnimeWatchProgressLine(fraction, Modifier.align(Alignment.BottomStart).background(colors.surface))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(title, style = animeWorkTitleStyle(), color = colors.onSurface,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(if (progress.completed) action else episode, Modifier.clearAndSetSemantics { },
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                historyButton()
            }
        }
        return
    }
    val details: @Composable () -> Unit = {
        Text(animeWatchedEpisodeName(entry, progress), color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall, maxLines = if (reflow) 2 else 1, overflow = TextOverflow.Ellipsis)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Icon(Icons.Filled.PlayArrow, null, Modifier.size(15.dp), tint = colors.primary)
                Text(action, color = colors.primary, style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold)
            }
            Text(animeWatchPosition(progress), color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"))
        }
        if (!progress.completed) animeWatchFraction(progress)?.let { fraction ->
            key(progress.episodeId) { AnimeWatchProgressLine(fraction, Modifier.padding(top = 2.dp)) }
        }
    }
    Column(click.background(colors.surfaceContainerLow.copy(alpha = if (opaque) 1f else .77f))
        .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            if (!reflow) AnimeResumePoster(entry, title, Modifier.width(55.dp).aspectRatio(2f / 3f), wide = false,
                loadArtwork = loadArtwork)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = animeWorkTitleStyle(), color = colors.onSurface,
                    maxLines = if (reflow) 3 else 2, overflow = TextOverflow.Ellipsis)
                if (!reflow) details()
            }
            historyButton()
        }
        if (reflow) details()
    }
}

@Composable
private fun AnimeResumePoster(entry: AnimeLibraryEntry, title: String, modifier: Modifier, wide: Boolean, loadArtwork: Boolean) {
    AnimeCoverImage(rememberLibraryPosters(entry), title, modifier.clearAndSetSemantics { }
        .clip(RoundedCornerShape(if (wide) 11.dp else 9.dp)), fade = true, loadArtwork = loadArtwork)
}

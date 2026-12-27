package dev.mangaflow.anime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.anime.AnimeController
import dev.mangaflow.anime.AnimeScreenState
import dev.mangaflow.anime.AnimeDetail
import dev.mangaflow.anime.AnimeEpisode
import dev.mangaflow.anime.AnimeLibraryEntry
import dev.mangaflow.anime.AnimeWatchProgress
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.LocalMotionSheetAcceptsCallbacks
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.platform.PlatformNotices
import dev.mangaflow.ui.platform.localDateAt
import dev.mangaflow.ui.platform.localToday

internal fun AnimeWatchProgress.belongsToWatchHistory(subjectId: String): Boolean =
    episodeId.isNotBlank() && (this.subjectId.isBlank() || this.subjectId == subjectId)

/** Completed works remain in History. Only a known next episode earns a continuation slot. */
internal fun AnimeScreenState.canContinueWatching(entry: AnimeLibraryEntry, controller: AnimeController): Boolean {
    val progress = entry.resume ?: return false
    val id = entry.subject.id
    if (libraryReadUnavailable || !progress.belongsToWatchHistory(id) ||
        progress.updatedAt <= (dismissedResume[id] ?: -1L)) return false
    if (!progress.completed) return progress.positionMs > 0L
    return controller.continuationTarget(id, progress)?.followsCompleted == true
}

internal fun AnimeScreenState.playCurrentHistoryEpisode(subjectId: String, choice: AnimeWatchProgress,
    expectedEpoch: Long, onResume: (AnimeLibraryEntry, AnimeWatchProgress) -> Unit) {
    fun changed() { PlatformNotices.show("观看记录已变化，请重新选择。") }
    if (libraryReadUnavailable || libraryRestoreEpoch != expectedEpoch || !choice.belongsToWatchHistory(subjectId))
        return changed()
    val owner = library.firstOrNull { it.subject.id == subjectId } ?: return changed()
    val current = episodeProgress[choice.episodeId]?.takeIf { it.subjectId == subjectId }
        ?: owner.resume?.takeIf { it.episodeId == choice.episodeId && it.belongsToWatchHistory(subjectId) }
        ?: return changed()
    if (current != choice && current.copy(subjectId = subjectId) != choice.copy(subjectId = subjectId)) return changed()
    if (animeHistoryPlayback(owner, current, episodeProgress, detail) == AnimeHistoryPlayback.UNAVAILABLE) return changed()
    onResume(owner, current)
}

internal enum class AnimeHistoryPlayback(val label: String) {
    RESUME("续看本集"),
    REPLAY("重看本集"),
    UNAVAILABLE("本集暂不可直接播放"),
}

/** Only the controller's exact progress can supply a resume offset; an old catalogue can prove a replay target. */
internal fun animeHistoryPlayback(
    entry: AnimeLibraryEntry,
    record: AnimeWatchProgress,
    progress: Map<String, AnimeWatchProgress>,
    currentDetail: AnimeDetail?,
    queue: AnimeHistoryQueue? = null,
): AnimeHistoryPlayback {
    val subjectId = entry.subject.id
    if (!record.belongsToWatchHistory(subjectId) ||
        record.localDownloadId != null && queue != null && queue.generation(subjectId, record) == null)
        return AnimeHistoryPlayback.UNAVAILABLE
    val checkpoint = progress[record.episodeId]?.takeIf { it.subjectId == subjectId }
    if (checkpoint != null) return if (checkpoint.completed) AnimeHistoryPlayback.REPLAY else AnimeHistoryPlayback.RESUME
    if (!record.completed) return AnimeHistoryPlayback.UNAVAILABLE
    val catalogue = currentDetail?.takeIf { it.subject.id == subjectId } ?: entry.catalogDetail
    return if (catalogue?.episodes?.any { it.id == record.episodeId && it.subjectId == subjectId } == true)
        AnimeHistoryPlayback.REPLAY else AnimeHistoryPlayback.UNAVAILABLE
}

internal fun animeWatchRecordTime(timestamp: Long): String {
    if (timestamp <= 0L) return "早期记录"
    return formatInstantMillis(timestamp, if (localDateAt(timestamp).year == localToday().year) "MM-dd HH:mm" else "yyyy-MM-dd")
}

@Composable
internal fun AnimeHistoryActionLine(playback: AnimeHistoryPlayback, updatedAt: Long, source: String? = null) {
    val colors = MaterialTheme.colorScheme
    val time = remember(updatedAt) { animeWatchRecordTime(updatedAt) }
    val playable = playback != AnimeHistoryPlayback.UNAVAILABLE
    val ink = if (playable) colors.primary else colors.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (playable) Icon(if (playback == AnimeHistoryPlayback.REPLAY) Icons.Outlined.Replay else Icons.Outlined.PlayArrow,
            null, Modifier.size(14.dp), tint = ink)
        Text(listOfNotNull(playback.label, time, source?.takeIf(String::isNotBlank)).joinToString(" · "),
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Saved native fields and exact catalogue IDs only; a display name never establishes identity. */
internal fun animeWatchedEpisodeName(
    entry: AnimeLibraryEntry,
    progress: AnimeWatchProgress,
    catalogued: AnimeEpisode? = entry.catalogDetail?.takeIf { it.subject.id == entry.subject.id }
        ?.episodes?.firstOrNull { it.id == progress.episodeId && it.subjectId == entry.subject.id },
): String {
    if (progress.subjectId.isNotBlank() && progress.subjectId != entry.subject.id) return "观看记录"
    val episode = catalogued ?: progress.episodeNumber?.takeIf { it.isFinite() }?.let { number ->
        progress.episodeKind?.let { kind ->
            AnimeEpisode(progress.episodeId, entry.subject.id, progress.episodeTitle, number, kind)
        }
    }
    if (episode == null) return progress.episodeTitle.trim().ifBlank { "上次观看的剧集" }
    return listOfNotNull(animeEpisodeLabel(episode), animeEpisodeSubtitle(episode)).joinToString(" · ")
}

internal fun animeWatchLocation(entry: AnimeLibraryEntry, progress: AnimeWatchProgress? = entry.resume): String {
    if (progress == null) return "尚未观看"
    if (progress.subjectId.isNotBlank() && progress.subjectId != entry.subject.id) return "观看位置暂不可用"
    return animeWatchedEpisodeName(entry, progress) + " · " + animeWatchPosition(progress)
}

internal fun animeWatchPosition(progress: AnimeWatchProgress): String =
    if (progress.completed) "已看完" else animeTime(progress.positionMs) +
        progress.durationMs.takeIf { it > 0L }?.let { " / " + animeTime(it) }.orEmpty()

internal fun animeWatchElapsed(milliseconds: Long): String {
    val seconds = milliseconds / 1_000L
    return when {
        seconds >= 3_600L -> "${seconds / 3_600L} 小时 ${seconds / 60L % 60L} 分钟"
        seconds >= 60L -> "${seconds / 60L} 分钟 ${seconds % 60L} 秒"
        seconds > 0L -> "$seconds 秒"
        else -> "不足 1 秒"
    }
}

internal fun animeContinuationLabel(entry: AnimeLibraryEntry, controller: AnimeController): String {
    val progress = entry.resume ?: return "查看详情与选集"
    if (!progress.completed) return "继续观看"
    val target = controller.continuationTarget(entry.subject.id, progress) ?: return "查看后续剧集"
    return if (target.followsCompleted) "下一集 · " + animeEpisodeLabel(target.episode) else "重看本集"
}

@Composable
private fun historyRows(entry: AnimeLibraryEntry, subjectRecords: List<AnimeWatchProgress>) =
    remember(entry.subject.id, entry.resume, subjectRecords) {
        val fallback = entry.resume?.takeIf { resume ->
            resume.belongsToWatchHistory(entry.subject.id) && subjectRecords.none { it.episodeId == resume.episodeId }
        }
        (if (fallback == null) subjectRecords else subjectRecords + fallback)
            .sortedWith(compareByDescending<AnimeWatchProgress> { it.updatedAt }.thenBy { it.episodeId })
    }

@Composable
private fun historyCatalogue(entry: AnimeLibraryEntry) = remember(entry.subject.id, entry.catalogDetail) {
    buildMap<String, AnimeEpisode> {
        entry.catalogDetail?.takeIf { it.subject.id == entry.subject.id }?.episodes?.forEach { episode ->
            if (episode.subjectId == entry.subject.id && episode.id !in this) put(episode.id, episode)
        }
    }
}

@Composable
internal fun AnimeDesktopLibraryPreview(entry: AnimeLibraryEntry, subjectRecords: List<AnimeWatchProgress>, state: AnimeScreenState,
    queue: AnimeHistoryQueue, active: Boolean, actionLabel: String?, onPlay: () -> Unit, onOpen: () -> Unit,
    onEpisode: (AnimeWatchProgress) -> Unit, modifier: Modifier) {
    val subject = entry.subject
    val rows = historyRows(entry, subjectRecords)
    val catalogue = historyCatalogue(entry)
    val position = rememberLazyListState()
    val colors = MaterialTheme.colorScheme
    val facts = listOfNotNull(animeSubjectSummary(subject).takeIf { it.isNotBlank() && it != subject.originalTitle },
        animeStatusLabel(entry.status).takeIf { entry.followed }, entry.folder.takeIf(String::isNotBlank)).joinToString(" · ")
    BoxWithConstraints(modifier.motionInputGate(active)) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val wide = maxWidth >= 400.dp * scale
        val maxWidthForActions = maxWidth - 16.dp
        val cover = if (wide) 126.dp else if (maxWidth >= 310.dp * scale) 102.dp else 80.dp
        val title = subject.title.ifBlank { subject.originalTitle.ifBlank { "未命名番剧" } }
        LazyColumn(Modifier.fillMaxSize(), state = position, userScrollEnabled = active,
            contentPadding = PaddingValues(start = 4.dp, top = 12.dp, end = 12.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)) {
            item(key = "work") {
                Row(Modifier.fillMaxWidth().padding(bottom = 7.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.Top) {
                    AnimePoster(entry, Modifier.width(cover).aspectRatio(2f / 3f))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(title, Modifier.semantics { heading() }, style = animeWorkTitleStyle(large = true),
                            maxLines = 3, overflow = TextOverflow.Ellipsis)
                        if (subject.originalTitle.isNotBlank() && subject.originalTitle != title)
                            Text(subject.originalTitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                                maxLines = if (wide) 2 else 1, overflow = TextOverflow.Ellipsis)
                        if (facts.isNotBlank()) AnimeQuietLabel(facts)
                        entry.resume?.let { record ->
                            if (record.belongsToWatchHistory(subject.id)) {
                                AnimeShelfBookmark(animeWatchedEpisodeName(entry, record, catalogue[record.episodeId]), record)
                                if (!record.completed) animeWatchFraction(record)?.let {
                                    AnimeWatchProgressLine(it, Modifier.widthIn(max = 224.dp))
                                }
                            }
                            AnimeQuietLabel(queue.source(subject.id, record, state))
                        }
                        AnimeSubjectRatings(subject, enabled = active)
                    }
                }
            }
            item(key = "actions") {
                val stack = actionLabel != null && (!wide && actionLabel.length > 6 || maxWidthForActions < 286.dp * scale)
                val buttons: @Composable (Modifier) -> Unit = { button ->
                    if (actionLabel != null) MotionButton(onClick = onPlay, modifier = button, enabled = active) {
                        Icon(Icons.Outlined.PlayArrow, null, Modifier.size(17.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(actionLabel, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (actionLabel != null) MotionTextButton(onClick = onOpen, enabled = active,
                        modifier = if (stack) button else Modifier) { Text("详情与选集") }
                    else MotionButton(onClick = onOpen, enabled = active, modifier = button) { Text("详情与选集") }
                }
                if (stack) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    buttons(Modifier.fillMaxWidth())
                } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) { buttons(Modifier.weight(1f)) }
            }
            if (subject.description.isNotBlank()) item(key = "description") {
                Text(subject.description.trim(), Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
            if (rows.isNotEmpty()) item(key = "episodes") {
                Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("逐集观看记录", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                    AnimeQuietLabel("${rows.size} 集")
                }
            }
            items(rows, key = { "record:" + it.episodeId }) { record ->
                AnimeEpisodeHistoryRow(entry, record, catalogue[record.episodeId],
                    animeHistoryPlayback(entry, record, state.episodeProgress, state.detail, queue), queue.source(subject.id, record, state),
                    preview = true, onOpen = { if (active) onEpisode(record) })
            }
        }
        if (platformKind == PlatformKind.DESKTOP)
            DesktopVerticalScrollbar(position, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

@Composable
internal fun AnimeEpisodeHistorySheet(
    entry: AnimeLibraryEntry,
    state: AnimeScreenState,
    controller: AnimeController,
    backdrop: HazeState,
    onDismiss: () -> Unit,
    onContinue: (AnimeWatchProgress) -> Unit,
    shownRecords: List<AnimeWatchProgress>? = null,
    shownQueue: AnimeHistoryQueue? = null,
    cover: (@Composable (Modifier) -> Unit)? = null,
) {
    val progress = state.episodeProgress
    val currentDetail = state.detail
    val id = entry.subject.id
    val resume = entry.resume?.takeIf { current ->
        current.belongsToWatchHistory(id) && (shownRecords == null || shownRecords.any { it.episodeId == current.episodeId })
    }
    val hidden = resume != null && resume.updatedAt <= (state.dismissedResume[id] ?: -1L)
    val canHide = state.canContinueWatching(entry, controller)
    val epoch = state.libraryRestoreEpoch
    var selected by remember(id, epoch) { mutableStateOf<Pair<AnimeWatchProgress, String?>?>(null) }
    val subjectRecords = shownRecords ?: remember(id, progress) { progress.values.filter { it.subjectId == id } }
    val rows = historyRows(if (entry.resume == resume) entry else entry.copy(resume = resume), subjectRecords)
    val queue = shownQueue ?: if (remember(rows) { rows.any { it.localDownloadId != null } })
        rememberAnimeHistoryQueue(controller) else AnimeHistoryQueue()
    val catalogue = historyCatalogue(entry)
    val scroll = rememberLazyListState()
    MotionBottomSheet(onDismissRequest = {
        val chosen = selected
        selected = null
        onDismiss()
        chosen?.let { (record, generation) ->
            if (controller.historyChoiceCurrent(id, record, epoch) &&
                controller.historyDownloadGeneration(id, record) == generation) onContinue(record)
            else PlatformNotices.show("观看记录或离线文件已变化，请重新选择。")
        }
    }, backdrop = backdrop) { dismiss ->
        val acceptsCallbacks = LocalMotionSheetAcceptsCallbacks.current
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val poster = Modifier.width(38.dp).height(54.dp)
                if (cover != null) cover(poster) else AnimePoster(entry, poster)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("逐集观看记录", style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() })
                    Text(entry.subject.title, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (entry.visibleWatchMillis > 0L)
                        AnimeQuietLabel("整部累计 ${animeWatchElapsed(entry.visibleWatchMillis)}")
                }
                MotionIconButton(onClick = dismiss, modifier = Modifier.size(44.dp), tooltip = "关闭观看记录") {
                    Icon(Icons.Outlined.Close, "关闭观看记录", Modifier.size(20.dp))
                }
            }
            LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth().heightIn(max = 480.dp).navigationBarsPadding(), state = scroll,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (resume != null && (hidden || canHide)) item(contentType = "resume-visibility") {
                    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                        MotionTextButton(onClick = {
                            if (selected == null && acceptsCallbacks())
                                controller.setResumeHidden(id, resume, state.libraryRestoreEpoch, hidden = !hidden)
                        }, enabled = !state.libraryReadUnavailable, contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Icon(if (hidden) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (hidden) "恢复到继续观看" else "从继续观看隐藏")
                        }
                        AnimeQuietLabel(if (hidden) "已隐藏这次进度，观看历史仍保留。"
                            else "仅隐藏当前进度，继续播放后自动恢复。", Modifier.padding(horizontal = 8.dp))
                    }
                }
                if (rows.isEmpty()) item(key = "empty") { AnimeMessage("还没有逐集观看记录") }
                items(rows, key = { it.episodeId }, contentType = { "episode-history" }) { record ->
                    val playback = animeHistoryPlayback(entry, record, progress, currentDetail, queue)
                    AnimeEpisodeHistoryRow(entry, record, catalogue[record.episodeId],
                        playback = playback, source = queue.source(id, record, state),
                        onOpen = {
                            if (selected == null && acceptsCallbacks()) {
                                selected = record to queue.generation(id, record)
                                dismiss()
                            }
                        })
                }
            }
        }
    }
}


@Composable
private fun AnimeEpisodeHistoryRow(
    entry: AnimeLibraryEntry,
    record: AnimeWatchProgress,
    catalogued: AnimeEpisode?,
    playback: AnimeHistoryPlayback,
    source: String,
    preview: Boolean = false,
    onOpen: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember(record.episodeId) { MutableInteractionSource() }
    val current = entry.resume?.episodeId == record.episodeId && (preview || !record.completed)
    val name = remember(entry.subject.id, record, catalogued) { animeWatchedEpisodeName(entry, record, catalogued) }
    val shape = RoundedCornerShape(14.dp)
    Row(Modifier.fillMaxWidth().clip(shape)
        .then(if (current) Modifier.background(colors.primaryContainer) else Modifier)
        .then(if (playback != AnimeHistoryPlayback.UNAVAILABLE) Modifier.motionPress(interaction, pressedScale = .985f)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                onClickLabel = playback.label, onClick = onOpen) else Modifier)
        .heightIn(min = 56.dp).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(name, style = MaterialTheme.typography.titleMedium,
                color = if (current) colors.onPrimaryContainer else colors.onSurface,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(
                (if (preview) "当前选择" else "上次看到").takeIf { current },
                animeWatchPosition(record),
            ).joinToString(" · "), style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = colors.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!record.completed && record.durationMs > 0L) AnimeWatchProgressLine(
                (record.positionMs.toFloat() / record.durationMs).coerceIn(0f, 1f), Modifier.widthIn(max = 192.dp))
            AnimeHistoryActionLine(playback, record.updatedAt, source)
        }
    }
}

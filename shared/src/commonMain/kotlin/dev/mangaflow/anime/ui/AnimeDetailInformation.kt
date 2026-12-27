package dev.mangaflow.anime.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.anime.AnimeEpisode
import dev.mangaflow.anime.AnimeLibraryEntry
import dev.mangaflow.anime.AnimeScreenState
import dev.mangaflow.anime.AnimeSourceScore
import dev.mangaflow.anime.AnimeSubject
import dev.mangaflow.anime.canonicalBangumiId
import dev.mangaflow.anime.canonicalDoubanId
import dev.mangaflow.ui.DetailTag
import dev.mangaflow.ui.MediaDetailNames
import dev.mangaflow.ui.MediaDetailSheet
import dev.mangaflow.ui.MediaCoverSection
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.motion.LocalMotionSheetAcceptsCallbacks
import dev.mangaflow.ui.motion.MotionTextButton

/** A single work profile for the title, synopsis, catalogue and compact play menu. */
@Composable
internal fun AnimeDetailInformation(
    subject: AnimeSubject,
    metadata: AnimeSubject?,
    synopsis: AnimeSynopsisText,
    tagOwner: AnimeSubject?,
    state: AnimeScreenState,
    entry: AnimeLibraryEntry?,
    watchedEpisode: AnimeEpisode?,
    scores: List<AnimeSourceScore>,
    backdrop: HazeState,
    cover: (@Composable (Modifier) -> Unit)?,
    pigment: androidx.compose.ui.graphics.Color?,
    onDismiss: () -> Unit,
    onHistory: (() -> Unit)?,
    onMetadata: (() -> Unit)?,
    onTag: (AnimeSubject, String) -> Unit,
) {
    val title = subject.title.ifBlank { subject.originalTitle }
    val provider = when {
        "native-source" in subject.externalIds -> subject.externalIds["native-source"]?.let { animeSourceName(it, state) }
        subject.canonicalDoubanId() != null -> "豆瓣"
        subject.canonicalBangumiId() != null -> "Bangumi"
        subject.id.startsWith("anilist:") -> "AniList"
        else -> null
    }
    val facts = remember(subject, metadata) { animeDetailFacts(subject, metadata) }
    val aliases = remember(subject, metadata) {
        (listOfNotNull(subject.originalTitle, metadata?.originalTitle, metadata?.title) +
            subject.aliases + metadata?.aliases.orEmpty()).map(String::trim)
            .filter { it.isNotEmpty() && it != title.trim() }.distinct()
    }
    val tags = remember(tagOwner?.tags) {
        tagOwner?.tags.orEmpty().map(String::trim).filter(String::isNotBlank).distinct()
    }
    val progress = entry?.resume?.takeIf { onHistory != null }
    val sourceNote = listOfNotNull(
        synopsis.attribution,
        "原文简介".takeIf { synopsis.original },
        "正在核对简介".takeIf { synopsis.text.isBlank() && (state.detailInformationLoading || state.detailLoading) },
    ).joinToString(" · ")
    val colors = MaterialTheme.colorScheme
    val currentTagOwner by rememberUpdatedState(tagOwner)
    val currentTagAction by rememberUpdatedState(onTag)
    val currentMetadata by rememberUpdatedState(onMetadata)
    val currentHistory by rememberUpdatedState(onHistory)
    var next by remember(subject.id) { mutableStateOf<(() -> Unit)?>(null) }
    fun handoff(dismiss: () -> Unit, accepts: () -> Boolean, action: () -> Unit) {
        if (next != null || !accepts()) return
        next = action
        dismiss()
    }
    // Hand off only after the sheet has released its Back and keyboard owners.
    MediaDetailSheet(title, synopsis.text, section = MediaCoverSection.ANIME, pigment = pigment, onDismiss = {
        val action = next
        next = null
        onDismiss()
        action?.invoke()
    }, backdrop = backdrop, cover = cover, byline = listOfNotNull(provider, facts.takeIf(String::isNotBlank)).joinToString(" · "),
        headerAction = if (onHistory == null) null else ({ dismiss ->
            val accepts = LocalMotionSheetAcceptsCallbacks.current
            MotionTextButton({ handoff(dismiss, accepts) { currentHistory?.invoke() } },
                enabled = accepts() && next == null, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.Outlined.History, null, Modifier.size(18.dp))
                Spacer(Modifier.width(5.dp))
                Text("逐集记录")
            }
        }),
        identityExtra = {
            if (scores.isNotEmpty()) AnimeRatingBadges(subject.id, scores, Modifier.fillMaxWidth())
            if (sourceNote.isNotBlank()) AnimeQuietLabel(sourceNote)
        },
        overview = if (progress == null) null else ({
            val label = watchedEpisode?.let(::animeEpisodeLabel)
                ?: progress.episodeTitle.takeIf(String::isNotBlank) ?: "上次观看集"
            val duration = entry?.visibleWatchMillis?.takeIf { it > 0L }?.let { "累计观看 ${animeWatchElapsed(it)}" }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AnimeWatchProgressMark(progress, progress.completed, size = 19.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("上次观看 · $label", style = MaterialTheme.typography.titleSmall)
                    AnimeQuietLabel(listOfNotNull(animeWatchProgressDescription(progress), duration).joinToString(" · "))
                }
            }
        }),
        facts = { dismiss ->
            val sheetActive = LocalMotionSheetAcceptsCallbacks.current
            val accepts = sheetActive() && next == null
            if (onMetadata != null) {
                val reference = metadata?.canonicalBangumiId()
                Text("资料关联", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall,
                    color = colors.primary)
                if (reference != null) AnimeQuietLabel("Bangumi #$reference" +
                    if (entry?.nativeMetadata?.canonicalBangumiId() == reference) " · 手动确认" else "")
                MotionTextButton({ handoff(dismiss, sheetActive) { currentMetadata?.invoke() } }, enabled = accepts,
                    modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Icon(Icons.Outlined.Link, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(if (reference == null) "查找补充资料" else "管理关联")
                }
            }
            if (tagOwner != null && tags.isNotEmpty()) {
                Text("相关标签", Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleSmall, color = colors.primary)
                var expanded by remember(tagOwner.id) { mutableStateOf(false) }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val visible = if (expanded) tags else tags.take(8)
                    visible.forEachIndexed { index, tag ->
                        DetailTag(tag, index, enabled = accepts, largeTouchTarget = true, onClickLabel = "搜索${tag}番剧") {
                            handoff(dismiss, sheetActive) {
                                val owner = currentTagOwner
                                if (owner != null && owner.id == tagOwner.id && owner.tags.any { it.trim() == tag })
                                    currentTagAction(owner, tag)
                            }
                        }
                    }
                    if (tags.size > 8) DetailTag(if (expanded) "收起" else "+${tags.size - 8}", tags.size,
                        enabled = accepts, largeTouchTarget = true, onClickLabel = if (expanded) "收起标签" else "展开标签") {
                        expanded = !expanded
                    }
                }
            }
            if (aliases.isNotEmpty()) MediaDetailNames("其他名称", aliases)
        })
}

@Composable
internal fun AnimeDetailArt.ProfilePoster(modifier: Modifier) {
    Image(painter, contentDescription = null, contentScale = ContentScale.Fit,
        modifier = modifier.mangaCoverCard(8.dp, shadowRadius = 4.dp))
}

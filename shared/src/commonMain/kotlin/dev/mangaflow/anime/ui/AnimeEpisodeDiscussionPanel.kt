package dev.mangaflow.anime.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.anime.AnimeController
import dev.mangaflow.anime.AnimeEpisode
import dev.mangaflow.anime.AnimeSubject
import dev.mangaflow.anime.canonicalBangumiId
import dev.mangaflow.anime.sources.AnimeEpisodeDiscussion
import dev.mangaflow.data.ReviewPage
import dev.mangaflow.ui.CommunityPanel
import dev.mangaflow.ui.ReviewSourceMark
import dev.mangaflow.ui.DetailAction
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.motionInputGate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Inline and expanded watching panes share the same exact episode request. */
@Composable
internal fun AnimeEpisodeDiscussionContent(visible: Boolean, episode: AnimeEpisode, catalogue: List<AnimeEpisode>,
    metadata: AnimeSubject?, backdrop: HazeState, controller: AnimeController, modifier: Modifier = Modifier,
    canRecheck: Boolean = false, checkingReference: Boolean = false, referenceError: String? = null) {
    val discussion by controller.discussion.state.collectAsStateWithLifecycle()
    val confirming = discussion.subjectId == episode.subjectId && discussion.workReferencePending
    val reference = metadata?.canonicalBangumiId()
    val referenceId = metadata?.id.takeIf { reference != null }
    val contextKey = discussion.episodeContextKey.takeIf {
        reference != null && discussion.workContext?.let { it.subjectId == episode.subjectId && it.referenceId == reference } == true
    }
    // Playback retains its opening snapshot. Display-only catalogue updates must not erase the same exact episode.
    val currentEpisode = remember(catalogue, episode.id, episode.subjectId, episode.kind) {
        catalogue.singleOrNull { it.id == episode.id && it.subjectId == episode.subjectId && it.kind == episode.kind }
    }
    val exactReference = currentEpisode?.metadataEpisodeId?.let { id ->
        id.removePrefix("bangumi:").toIntOrNull()?.takeIf { it > 0 && id == "bangumi:$it" }
    } != null && currentEpisode?.metadataSubjectId == referenceId
    val target = currentEpisode?.takeIf { referenceId != null && contextKey != null &&
        (!it.subjectId.startsWith("douban:") || exactReference) }
    val canRead = target != null
    val requestKey = listOf(episode.subjectId, episode.id, referenceId, contextKey, target?.kind?.name,
        target?.metadataEpisodeId, target?.metadataSubjectId)
    // Only source-native numbering needs the other episodes to prove a unique match.
    val matchingCatalogue = if (target != null && target.subjectId != referenceId &&
        !target.subjectId.startsWith("douban:")) catalogue else null
    var result by remember(requestKey, matchingCatalogue) { mutableStateOf<AnimeEpisodeDiscussion?>(null) }
    var loading by remember(requestKey, matchingCatalogue) { mutableStateOf(canRead) }
    var error by remember(requestKey, matchingCatalogue) { mutableStateOf<String?>(null) }
    var revision by remember(requestKey) { mutableIntStateOf(0) }
    var consumedRefresh by remember(requestKey) { mutableIntStateOf(0) }
    var filterOpen by rememberSaveable(requestKey) { mutableStateOf(false) }
    var filterChanged by rememberSaveable(requestKey) { mutableStateOf(false) }

    LaunchedEffect(visible, requestKey, matchingCatalogue, revision) {
        if (!visible || target == null) return@LaunchedEffect
        val force = revision != consumedRefresh
        consumedRefresh = revision
        loading = true
        error = null
        try {
            val incoming = controller.discussion.readEpisode(target, catalogue, force) { saved ->
                if (result == null) result = saved
            }
            currentCoroutineContext().ensureActive()
            if (incoming != null) result = incoming
            else if (result != null) error = "没有取得新的本集评论，已保留上次内容。"
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            error = failure.message ?: "暂时无法读取本集讨论。"
        } finally { loading = false }
    }

    val hasComments = result?.source?.reviews?.isNotEmpty() == true
    LaunchedEffect(visible, hasComments) { if (!visible || !hasComments) filterOpen = false }
    Column(modifier.motionInputGate(visible)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val shownEpisode = currentEpisode ?: episode
            val loadedSource = result?.source
            if (loadedSource != null) {
                ReviewSourceMark(loadedSource.id, size = 20.dp)
            }
            Column(Modifier.weight(1f).padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val title = animeEpisodeLabel(shownEpisode)
                Text(listOfNotNull(title, animeEpisodeSubtitle(shownEpisode)?.takeUnless { it == title }).joinToString(" · "),
                    Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (loadedSource != null) {
                    val provider = loadedSource.name.ifBlank { "Bangumi" }
                    val caption = when {
                        loading -> "$provider · 正在刷新评论"
                        error != null && hasComments -> "$provider · 刷新失败，保留已加载评论"
                        error != null -> "$provider · 刷新失败"
                        else -> "$provider · ${loadedSource.reviews.size} 条评论"
                    }
                    AnimeQuietLabel(caption, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
            }
            if (canRead) {
                if (hasComments) DetailAction(
                    icon = Icons.Outlined.FilterList,
                    description = if (filterOpen) "收起评论筛选" else if (filterChanged) "筛选评论，筛选已生效" else "筛选评论",
                    selected = filterOpen || filterChanged, enabled = visible,
                    onClick = { filterOpen = !filterOpen })
                MotionIconButton(onClick = { revision++ }, enabled = visible && !loading,
                    modifier = Modifier.size(44.dp).semantics { contentDescription = "刷新本集讨论" },
                    tooltip = "刷新本集讨论") {
                    if (loading && hasComments) MotionBusyIndicator(Modifier.size(16.dp))
                    else Icon(Icons.Outlined.Refresh, null, Modifier.size(19.dp))
                }
            }
        }
        val comments = result
        val failure = error
        if (!canRead || comments == null) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val minimum = minOf(maxHeight, 208.dp)
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = minimum).padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    when {
                    failure != null -> AnimeDiscoveryInlineStatus(failure, retry = if (visible) ({ revision++ }) else null)
                    canRead && loading -> Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MotionBusyIndicator(Modifier.size(16.dp))
                        AnimeQuietLabel("正在读取本集评论")
                    }
                    !canRead && (confirming || checkingReference) -> AnimeDiscoveryLoading("正在核对本集评论来源")
                    else -> AnimeMessage(when {
                        referenceId == null -> "本集评论暂无对应资料"
                        contextKey == null -> "本集评论来源尚未就绪"
                        else -> "尚未核对到同一集的评论"
                    }, when {
                        !canRead && referenceError != null -> referenceError
                        referenceId == null -> "也可在作品详情里关联同一季度的 Bangumi 条目。"
                        else -> null
                    }, action = if (visible && (canRead || canRecheck)) "重新核对" else null,
                        icon = Icons.Outlined.ChatBubbleOutline,
                        onAction = {
                            if (visible && controller.state.value.detail?.subject?.id == episode.subjectId) {
                                if (canRead) revision++
                                else if (canRecheck) controller.retryDetailInformation(episode.subjectId)
                            }
                        })
                    }
                }
            }
        } else {
            val source = comments.source.copy(loadingMore = loading, reviewsError = failure)
            CommunityPanel(mangaId = "anime-episode:${episode.subjectId}:${episode.id}:$contextKey",
                sources = listOf(source), loading = loading, onMore = {}, onRetry = { revision++ },
                onMatch = { _, _ -> }, onRelink = {},
                loadReplies = { requested, review, page ->
                    ReviewPage(if (page == 0 && requested.id == comments.source.id &&
                        requested.subjectId == comments.source.subjectId)
                        comments.replies[review.id].orEmpty() else emptyList())
                }, modifier = Modifier.weight(1f), backdrop = backdrop, captureBackdrop = false, active = visible,
                filterOpen = filterOpen, onFilterDismiss = { filterOpen = false },
                onFilterChanged = { filterChanged = it },
                inlineReplies = { requested, review ->
                    if (requested.id == comments.source.id && requested.subjectId == comments.source.subjectId)
                        comments.replies[review.id].orEmpty() else null
                })
        }
    }
}

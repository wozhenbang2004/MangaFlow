package dev.mangaflow.novel

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.ui.ChapterSourceLogo
import dev.mangaflow.ui.DetailForeground
import dev.mangaflow.ui.DetailSecondary
import dev.mangaflow.ui.MediaDetailTrail
import dev.mangaflow.ui.discoveryPaper
import dev.mangaflow.ui.MediaDetailName
import dev.mangaflow.ui.MediaDetailNames
import dev.mangaflow.ui.MediaDetailSheet
import dev.mangaflow.ui.MediaCoverSection
import dev.mangaflow.ui.MediaDetailSynopsis
import dev.mangaflow.ui.MediaDetailTitle
import dev.mangaflow.ui.browseTitleStyle
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.motion.LocalMotionSheetAcceptsCallbacks
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.sceneArrival

/** Counts always describe the current volume and edition, independent of directory filters. */
internal data class NovelDetailFacts(
    val source: String,
    val editions: Int,
    val volumes: Int,
    val volume: String,
    val chapters: Int?,
    val recorded: Int,
    val downloads: Int,
    val bookmarks: Int,
    val checkpoint: NovelCheckpoint?,
    val otherResume: NovelCheckpoint?,
    val otherSource: String,
    val readingVolume: String,
    val sameVolume: Boolean,
    val complete: Boolean,
    val local: Boolean,
    val partial: Boolean,
    val partialVolumes: Boolean,
) {
    val catalogue = listOfNotNull(
        if (volumes > 1) (if (partialVolumes) "离线 $volumes 卷" else "$volumes 卷") else null,
        chapters?.let { count ->
            when {
                partial -> "已存 $count 章"
                volumes > 1 -> "本卷 $count 章"
                else -> "$count 章"
            }
        },
    ).joinToString(" · ").ifBlank { "章节目录" }
    val latestLabel get() = if (local) "末章" else "最新"
    val activity = listOfNotNull(
        if (!local && !partial && downloads > 0) "已存 $downloads 章" else null,
        if (bookmarks > 0) "全书 $bookmarks 枚书签" else null,
    ).joinToString(" · ")
    val coverage = when {
        recorded == 0 -> ""
        complete && chapters != null && chapters > 0 -> "本卷 $recorded / $chapters 章有记录"
        partial -> "离线章节中 $recorded 章有记录"
        else -> "本卷 $recorded 章有记录"
    }
}

@Composable
internal fun NovelDetailHero(
    book: NovelBook, facts: NovelDetailFacts, cover: NovelDetailCover,
    coverHeight: Dp, compact: Boolean, small: Boolean, short: Boolean, split: Boolean,
    synopsisLines: Int, arrival: State<Float>?, active: Boolean, onIntroduction: () -> Unit,
    onCatalogue: (() -> Unit)?, onSources: (() -> Unit)?, onLocate: (() -> Unit)?, onLatest: (() -> Unit)?,
    remoteFavorite: Boolean?, remoteFavoriteLoading: Boolean, remoteFavoriteRequiresLogin: Boolean,
    onRemoteFavorite: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val title: @Composable () -> Unit = {
        MediaDetailTitle(book.title, Modifier.fillMaxWidth(), color = DetailForeground, enabled = active,
            compact = compact, maxLines = if (short || small) 2 else 3, style = when {
                compact -> browseTitleStyle(22.sp, 28.sp, FontWeight.Bold)
                split -> browseTitleStyle(27.sp, 34.sp, FontWeight.Bold)
                else -> browseTitleStyle(26.sp, 33.sp, FontWeight.Bold)
            }, onOpen = onIntroduction)
    }
    val sources: @Composable () -> Unit = {
        val choose = onSources != null && facts.editions > 1
        val sourceAction = if (choose && active) Modifier.novelAction("切换阅读版本", checkNotNull(onSources))
            else Modifier
        Row(Modifier.heightIn(min = if (choose) 44.dp else 20.dp).then(sourceAction),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ChapterSourceLogo(book.sourceId, facts.source, Modifier.size(16.dp))
            Text(facts.source, Modifier.weight(1f, fill = false), color = if (choose) colors.primary else DetailSecondary,
                style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (choose) {
                Text(if (small) "换版" else "${facts.editions} 版", style = MaterialTheme.typography.labelMedium,
                    color = colors.primary, maxLines = 1, fontWeight = FontWeight.SemiBold)
                Icon(Icons.Outlined.ExpandMore, null, Modifier.size(16.dp), tint = colors.primary)
            }
        }
    }
    val catalogue: @Composable () -> Unit = {
        val action = if (onCatalogue != null && active) Modifier.novelAction("转到章节目录", onCatalogue) else Modifier
        Row(Modifier.heightIn(min = if (onCatalogue != null) 44.dp else 20.dp).then(action),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(facts.catalogue, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (onCatalogue != null) colors.primary else DetailSecondary)
            if (onCatalogue != null) Icon(Icons.Outlined.ExpandMore, null, Modifier.size(16.dp), tint = colors.primary)
        }
    }
    Column(Modifier.fillMaxWidth().padding(top = if (short) 0.dp else 6.dp),
        verticalArrangement = Arrangement.spacedBy(if (short) 4.dp else if (compact) 8.dp else 12.dp)) {
        // Keep the full width for tall type instead of stacking a full-size
        // jacket above the title. The source switch remains next to the cover.
        val color = cover.pigment.value
        val margin = when {
            small || short -> 8.dp
            compact -> 12.dp
            else -> 16.dp
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(if (compact) 14.dp else 18.dp))
            .discoveryPaper(color).padding(margin),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (small) title()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 18.dp),
                verticalAlignment = Alignment.CenterVertically) {
                val open = if (active) Modifier.semantics { contentDescription = "《${book.title}》封面" }
                    .novelAction("查看作品资料", onIntroduction) else Modifier
                cover.draw(Modifier.size(coverHeight * (2f / 3f), coverHeight).sceneArrival(arrival, 1)
                    .mangaCoverCard(if (compact) 9.dp else 12.dp, shadowRadius = if (compact) 6.dp else 10.dp).then(open))
                Column(Modifier.weight(1f).sceneArrival(arrival, 2),
                    verticalArrangement = Arrangement.spacedBy(if (compact || short) 3.dp else 7.dp)) {
                    sources()
                    if (!small) title()
                    if (book.author.isNotBlank()) Text(book.author, color = DetailSecondary,
                        style = MaterialTheme.typography.bodyMedium, maxLines = if (compact) 1 else 2,
                        overflow = TextOverflow.Ellipsis)
                    if (!short) catalogue()
                }
            }
        }
        if (facts.checkpoint != null || facts.recorded > 0) {
            NovelReadingOverview(facts, onLocate.takeIf { active }, Modifier.sceneArrival(arrival, 2), split)
        } else if (facts.otherResume != null && onSources != null) {
            MediaDetailTrail(MediaCoverSection.NOVEL, "其他版本有进度 · " + facts.otherSource,
                facts.otherResume.chapterPosition(), Modifier.sceneArrival(arrival, 2), ink = DetailForeground,
                enabled = active, actionLabel = "核对版本与阅读位置", onClick = onSources)
        }
        if (book.summary.isNotBlank() && !short) MediaDetailSynopsis(
            book.summary, Modifier.sceneArrival(arrival, 2), color = DetailForeground,
            enabled = active, lines = synopsisLines, onOpen = onIntroduction,
        )
        if ((!short && (book.latest.isNotBlank() || book.updated.isNotBlank())) || onRemoteFavorite != null ||
            onLatest != null) {
            val updates: @Composable (Modifier) -> Unit = { modifier ->
                val open = if (onLatest != null && active) Modifier.novelAction("定位到${facts.latestLabel}章节", onLatest)
                    else Modifier
                Row(modifier.heightIn(min = if (onLatest != null) 44.dp else 0.dp).then(open),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        if (book.latest.isNotBlank()) Text("${facts.latestLabel} · ${book.latest}",
                            color = DetailForeground, style = MaterialTheme.typography.labelLarge,
                            maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
                        if (book.updated.isNotBlank() && book.updated != book.latest &&
                            (!compact || book.latest.isBlank())) Text(book.updated, color = DetailSecondary,
                            style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (onLatest != null) Icon(Icons.Outlined.MyLocation, null, Modifier.size(16.dp), tint = colors.primary)
                }
            }
            val favorite: @Composable () -> Unit = {
                if (onRemoteFavorite != null) {
                    val label = when {
                        remoteFavoriteRequiresLogin -> "重新登录拷贝"
                        remoteFavoriteLoading -> "正在核对"
                        remoteFavorite == true -> "取消云收藏"
                        remoteFavorite == false -> "加入云收藏"
                        else -> "查看云收藏"
                    }
                    MotionTextButton(onRemoteFavorite, enabled = active && !remoteFavoriteLoading,
                        modifier = Modifier.semantics { stateDescription = label },
                        contentPadding = PaddingValues(horizontal = 4.dp)) {
                        if (remoteFavoriteLoading) MotionBusyIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
                        else if (remoteFavoriteRequiresLogin) Icon(Icons.Outlined.AccountCircle, null, Modifier.size(16.dp))
                        else Icon(if (remoteFavorite == true) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                            null, Modifier.size(16.dp))
                        Text(label, Modifier.padding(start = 4.dp), maxLines = 1,
                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            if (small && onRemoteFavorite != null) {
                if (book.latest.isNotBlank() || book.updated.isNotBlank()) updates(Modifier.fillMaxWidth())
                favorite()
            } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                updates(Modifier.weight(1f))
                favorite()
            }
        }
    }
}

@Composable
private fun NovelReadingOverview(
    facts: NovelDetailFacts, locate: (() -> Unit)?, modifier: Modifier = Modifier, showDate: Boolean = true,
) {
    val point = facts.checkpoint
    val date = remember(point?.updatedAt, showDate) {
        point?.updatedAt?.takeIf { showDate && it > 0 }?.let { formatInstantMillis(it, "MM-dd HH:mm") }
    }
    val scope = point == null || facts.sameVolume
    val total = facts.chapters?.takeIf { scope && facts.complete && facts.recorded in 1..it }
    val title = if (point == null) facts.volume.ifBlank { "本卷阅读记录" }
        else listOf("上次阅读", facts.readingVolume, point.chapter.title).filter(String::isNotBlank).joinToString(" · ")
    val detail = listOfNotNull(facts.coverage.takeIf { scope && it.isNotBlank() }, point?.paragraphPosition(), date)
        .joinToString(" · ")
    key(point?.location) {
        MediaDetailTrail(MediaCoverSection.NOVEL, title, detail, modifier,
            fraction = total?.let { facts.recorded.toFloat() / it }, ink = DetailForeground,
            actionLabel = "定位到上次阅读的章节", onClick = locate)
    }
}

@Composable
internal fun NovelInformationSheet(
    book: NovelBook, facts: NovelDetailFacts, backdrop: HazeState, cover: NovelDetailCover,
    saved: Boolean, following: Boolean, editionTitles: List<String>, enabled: Boolean,
    onDismiss: () -> Unit, onEditions: (() -> Unit)?,
    onLocate: ((NovelCheckpoint) -> Unit)?,
) {
    // Defer navigation until the sheet has relinquished input. Revalidate the
    // original cursor on dismissal, including a restore during an exit animation.
    var editions by remember(book.key) { mutableStateOf(false) }
    var locate by remember(book.key) { mutableStateOf<NovelCheckpoint?>(null) }
    MediaDetailSheet(title = book.title, synopsis = book.summary, byline = facts.source,
        section = MediaCoverSection.NOVEL, pigment = cover.pigment.value,
        backdrop = backdrop, cover = { cover.draw(it.mangaCoverCard(8.dp, 4.dp)) },
        onDismiss = {
            val point = locate
            onDismiss()
            if (enabled) {
                if (editions) onEditions?.invoke()
                else if (point != null && point == facts.checkpoint) onLocate?.invoke(point)
            }
        },
        headerAction = if (onEditions != null) ({ dismiss ->
            val accepts = LocalMotionSheetAcceptsCallbacks.current
            MotionTextButton({
                if (enabled && accepts()) {
                    editions = true
                    dismiss()
                }
            }, enabled = enabled) { Text("${facts.editions} 个版本") }
        }) else null,
        identityExtra = {
            if (book.author.isNotBlank()) MediaDetailName(book.author, "作者")
        },
    ) { dismiss ->
        val accepts = LocalMotionSheetAcceptsCallbacks.current
        Text("目录与阅读", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary)
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(facts.catalogue, style = MaterialTheme.typography.bodyMedium)
                if (facts.activity.isNotBlank()) Text(facts.activity, style = MaterialTheme.typography.bodyMedium)
                if (!facts.sameVolume && facts.checkpoint != null && facts.coverage.isNotBlank())
                    Text(facts.coverage, style = MaterialTheme.typography.bodySmall, color = DetailSecondary)
                if (facts.volumes > 1 && facts.volume.isNotBlank()) Text("当前卷 · ${facts.volume}",
                    style = MaterialTheme.typography.bodyMedium)
                if (book.latest.isNotBlank()) Text("${facts.latestLabel} · ${book.latest}", style = MaterialTheme.typography.bodyMedium)
                if (book.updated.isNotBlank() && book.updated != book.latest)
                    Text(book.updated, style = MaterialTheme.typography.bodySmall, color = DetailSecondary)
                if (saved || following) Text(listOfNotNull("已加入书架".takeIf { saved },
                    "追更中".takeIf { following }).joinToString(" · "),
                    style = MaterialTheme.typography.labelLarge, color = DetailSecondary)
            }
        }
        if (facts.checkpoint != null || facts.recorded > 0) {
            val point = facts.checkpoint
            val action: (() -> Unit)? = if (point != null && onLocate != null && enabled) ({
                if (accepts()) {
                    locate = point
                    dismiss()
                }
            }) else null
            NovelReadingOverview(facts, action)
        }
        MediaDetailNames("其他版本书名", editionTitles)
    }
}

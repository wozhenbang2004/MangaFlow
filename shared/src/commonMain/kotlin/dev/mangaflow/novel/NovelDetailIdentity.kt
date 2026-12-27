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
import androidx.compose.ui.platform.LocalDensity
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

/** The source has one stable owner above the jacket, including while a directory is scrolled.
 * Keep the version affordance separate from the long-press-to-copy title. */
@Composable
internal fun NovelDetailHeading(
    book: NovelBook, facts: NovelDetailFacts, showTitle: Boolean, active: Boolean,
    editionModifier: Modifier, titleModifier: Modifier,
    onIntroduction: () -> Unit, onSources: (() -> Unit)?,
) {
    val choose = onSources != null && facts.editions > 1
    val colors = MaterialTheme.colorScheme
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val includeTitle = showTitle && (!choose || maxWidth >= 56.dp + 86.dp * scale)
        val showCount = includeTitle || maxWidth >= 126.dp * scale
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (includeTitle) {
                MediaDetailTitle(book.title, Modifier.weight(1f).then(titleModifier), color = DetailForeground, enabled = active,
                    maxLines = 1, style = MaterialTheme.typography.titleSmall, onOpen = onIntroduction)
            }
            if (!includeTitle || choose) {
                val switch = if (choose && active) editionModifier.semantics {
                    stateDescription = "当前版本 · ${facts.source}，共 ${facts.editions} 版"
                }.novelAction("切换阅读版本", checkNotNull(onSources)) else Modifier
                Row(Modifier.heightIn(min = 44.dp).then(switch).padding(horizontal = 3.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (!includeTitle) {
                        ChapterSourceLogo(book.sourceId, facts.source, Modifier.size(17.dp))
                        Text(facts.source, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge,
                            color = DetailForeground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (choose) {
                        if (showCount) Text("${facts.editions} 版", color = colors.primary, fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(Icons.Outlined.ExpandMore, null, Modifier.size(16.dp), tint = colors.primary)
                    }
                }
            }
        }
    }
}

@Composable
internal fun NovelDetailHero(
    book: NovelBook, facts: NovelDetailFacts, cover: NovelDetailCover,
    coverHeight: Dp, compact: Boolean, small: Boolean, short: Boolean, split: Boolean,
    synopsisLines: Int, arrival: State<Float>?, active: Boolean, onIntroduction: () -> Unit,
    titleModifier: Modifier, onCatalogue: (() -> Unit)?, onSources: (() -> Unit)?,
    onLocate: (() -> Unit)?, onLatest: (() -> Unit)?,
    remoteFavorite: Boolean?, remoteFavoriteLoading: Boolean, remoteFavoriteRequiresLogin: Boolean,
    onRemoteFavorite: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val margin = if (short || small) 8.dp else if (compact) 10.dp else 14.dp
    val gap = if (compact || short) 10.dp else 16.dp
    val artWidth = coverHeight * (2f / 3f)
    val topics = remember(book.topics) {
        book.topics.asSequence().map { it.trim() }.filter(String::isNotBlank).distinct().take(3).joinToString(" · ")
    }
    val hasTrail = facts.checkpoint != null || facts.recorded > 0
    val other = !hasTrail && facts.otherResume != null && onSources != null
    val showTrail = !short && (split || synopsisLines >= 2 || other || !facts.sameVolume)
    val preview: @Composable () -> Unit = {
        MediaDetailSynopsis(book.summary, color = DetailForeground, enabled = active,
            lines = synopsisLines, onOpen = onIntroduction)
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 10.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // A wide single column can keep a readable excerpt next to the cover. A phone or
            // a side pane gives the paragraphs the full measure below the byline instead.
            val measure = maxWidth - margin * 2 - artWidth - gap
            val inline = !short && book.summary.isNotBlank() && measure >= 312.dp * scale
            val lineLimit = when {
                short -> 2
                split || measure < 218.dp * scale -> 3
                else -> 2
            }
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(if (compact) 12.dp else 16.dp))
                    .discoveryPaper(cover.pigment.value).padding(margin),
                    horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
                    val open = if (active) Modifier.semantics { contentDescription = "《${book.title}》封面" }
                        .novelAction("查看作品资料", onIntroduction) else Modifier
                    cover.draw(Modifier.size(artWidth, coverHeight).sceneArrival(arrival, 1)
                        .mangaCoverCard(if (compact) 8.dp else 11.dp, shadowRadius = if (compact) 5.dp else 9.dp).then(open))
                    Column(Modifier.weight(1f).sceneArrival(arrival, 2),
                        verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 7.dp)) {
                        val titleStyle = when {
                            small || short -> browseTitleStyle(20.sp, 26.sp, FontWeight.Bold)
                            compact || measure < 210.dp * scale -> browseTitleStyle(22.sp, 28.sp, FontWeight.Bold)
                            split -> browseTitleStyle(26.sp, 33.sp, FontWeight.Bold)
                            else -> browseTitleStyle(28.sp, 35.sp, FontWeight.Bold)
                        }
                        MediaDetailTitle(book.title, Modifier.fillMaxWidth().then(titleModifier), color = DetailForeground,
                            enabled = active, compact = compact, maxLines = lineLimit, style = titleStyle, onOpen = onIntroduction)
                        if (book.author.isNotBlank()) Text(book.author, color = DetailSecondary,
                            style = MaterialTheme.typography.bodyMedium, maxLines = if (split && !compact) 2 else 1,
                            overflow = TextOverflow.Ellipsis)
                        if (!short && topics.isNotEmpty() && (split || inline || book.author.isBlank())) {
                            Text(topics, color = DetailSecondary, style = MaterialTheme.typography.labelMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (inline) preview()
                        if (!short && !small && !inline && synopsisLines >= 2 && onCatalogue != null) {
                            val action = if (active) Modifier.novelAction("转到章节目录", onCatalogue) else Modifier
                            Row(Modifier.heightIn(min = 44.dp).then(action),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(facts.catalogue, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.primary)
                                Icon(Icons.Outlined.ExpandMore, null, Modifier.size(16.dp), tint = colors.primary)
                            }
                        }
                    }
                }
                if (!inline && !short && book.summary.isNotBlank() &&
                    (synopsisLines >= 2 || !showTrail || !hasTrail && !other)) {
                    Box(Modifier.sceneArrival(arrival, 2)) { preview() }
                }
            }
        }
        if (showTrail && hasTrail) {
            NovelReadingOverview(facts, onLocate.takeIf { active }, Modifier.sceneArrival(arrival, 2), split)
        } else if (other && facts.otherResume != null && onSources != null) {
            if (short) MotionTextButton(onSources, enabled = active,
                contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text("其他版本有进度 · " + facts.otherSource, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else MediaDetailTrail(MediaCoverSection.NOVEL, "其他版本有进度 · " + facts.otherSource,
                facts.otherResume.chapterPosition(), Modifier.sceneArrival(arrival, 2), ink = DetailForeground,
                enabled = active, actionLabel = "核对版本与阅读位置", onClick = onSources)
        }
        val showUpdate = !short && (!small || onRemoteFavorite == null) && (split || !showTrail || !hasTrail && !other) &&
            (book.latest.isNotBlank() || book.updated.isNotBlank())
        if (showUpdate || onRemoteFavorite != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (showUpdate) {
                    val open = if (onLatest != null && active) Modifier.novelAction("定位到${facts.latestLabel}章节", onLatest)
                        else Modifier
                    Row(Modifier.weight(1f).heightIn(min = if (onLatest != null) 44.dp else 0.dp).then(open),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        val label = if (book.latest.isNotBlank()) "${facts.latestLabel} · ${book.latest}" else book.updated
                        Text(label, Modifier.weight(1f, fill = false), color = DetailSecondary, style = MaterialTheme.typography.labelLarge,
                            maxLines = if (split) 2 else 1, overflow = TextOverflow.Ellipsis)
                        if (onLatest != null) Icon(Icons.Outlined.MyLocation, null, Modifier.size(16.dp), tint = colors.primary)
                    }
                }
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
                if (book.topics.isNotEmpty()) Text(book.topics.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = DetailSecondary)
                if (facts.activity.isNotBlank()) Text(facts.activity, style = MaterialTheme.typography.bodyMedium)
                if (!facts.sameVolume && facts.checkpoint != null && facts.coverage.isNotBlank())
                    Text(facts.coverage, style = MaterialTheme.typography.bodySmall, color = DetailSecondary)
                if (facts.volume.isNotBlank() && (facts.volumes > 1 ||
                    facts.volume !in setOf(book.title, "目录", "章节目录", "第 1 卷"))) Text("当前卷 · ${facts.volume}",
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

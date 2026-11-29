package dev.mangaflow.novel

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.data.Chapter
import dev.mangaflow.experience.sourceNetwork
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.imagePlatformContext
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.ChapterSearchField
import dev.mangaflow.ui.ChapterSourceLogo
import dev.mangaflow.ui.DetailAction
import dev.mangaflow.ui.DetailActionDock
import dev.mangaflow.ui.DetailBackground
import dev.mangaflow.ui.DetailDockContent
import dev.mangaflow.ui.DetailDockOption
import dev.mangaflow.ui.DetailForeground
import dev.mangaflow.ui.DetailLine
import dev.mangaflow.ui.DetailSecondary
import dev.mangaflow.ui.EmptyMessage
import dev.mangaflow.ui.MangaLayout
import dev.mangaflow.ui.PageTitleHeader
import dev.mangaflow.ui.QuietLoading
import dev.mangaflow.ui.browseTitleStyle
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.mangaCoverCard
import dev.mangaflow.ui.motion.BackHandler
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.rememberMatchingChapters
import kotlinx.coroutines.launch

private enum class NovelDetailSheet { SOURCES, VOLUMES, INTRODUCTION }

@Composable
internal fun NovelDetailPane(
    detail: NovelDetail,
    alternatives: List<NovelBook>,
    openVolume: String?,
    chapters: List<NovelChapter>,
    chapterLoading: Boolean,
    chapterError: String?,
    saved: Boolean,
    following: Boolean,
    resume: NovelCheckpoint?,
    downloaded: Set<String>,
    downloading: Set<String>,
    onBack: () -> Unit,
    onSource: (NovelBook) -> Unit,
    onVolume: (String) -> Unit,
    onRead: (NovelChapter) -> Unit,
    onResume: () -> Unit,
    onDownload: (NovelChapter) -> Unit,
    onSave: () -> Unit,
    onFollow: () -> Unit,
    sourceLabel: (String) -> String = { it },
    onRetryVolume: (() -> Unit)? = null,
    downloadErrors: Map<String, String> = emptyMap(),
    onDownloadVolume: ((List<NovelChapter>) -> Unit)? = null,
    remoteFavorite: Boolean? = null,
    remoteFavoriteLoading: Boolean = false,
    onRemoteFavorite: (() -> Unit)? = null,
    comments: List<NovelComment> = emptyList(),
    commentsLoading: Boolean = false,
    commentsError: String? = null,
    onLoadComments: (() -> Unit)? = null,
) {
    val book = detail.book
    val sourceName = sourceLabel(book.sourceId)
    val owner = remember(book.sourceId, book.id) { "novel:${book.sourceId}:${book.id}" }
    val bookSources = remember(book, alternatives) { (listOf(book) + alternatives).distinctBy { it.sourceId to it.id } }
    val activeVolume = detail.volumes.firstOrNull { it.id == openVolume }
    val checkpoint = resume?.takeIf { it.book.sourceId == book.sourceId && it.book.id == book.id }
    // The shared catalogue matcher uses only display titles and ordinals. The
    // novel controller stays authoritative for opening and downloading chapters.
    val searchable = remember(chapters, activeVolume?.title) {
        chapters.mapIndexed { index, chapter -> Chapter(chapter.id, chapter.title, index, activeVolume?.title.orEmpty()) }
    }
    var query by rememberSaveable(owner, openVolume) { mutableStateOf("") }
    var searchOpen by rememberSaveable(owner) { mutableStateOf(false) }
    var searchFocus by remember(owner) { mutableIntStateOf(0) }
    var sheet by remember(owner) { mutableStateOf<NovelDetailSheet?>(null) }
    val matching = rememberMatchingChapters(searchable, query)
    val visible = remember(query, matching, chapters) {
        if (query.isBlank()) chapters else matching.map { chapters[it.index] }
    }
    val hasDiscussion = onLoadComments != null
    var discussionSelected by rememberSaveable(owner) { mutableStateOf(false) }
    val showingDiscussion = hasDiscussion && discussionSelected
    val loadDiscussion by rememberUpdatedState(onLoadComments)
    LaunchedEffect(owner, showingDiscussion) { if (showingDiscussion) loadDiscussion?.invoke() }
    val chapterList = key(owner, "chapters") { rememberLazyListState() }
    val discussionList = key(owner, "discussion") { rememberLazyListState() }
    val list = if (showingDiscussion) discussionList else chapterList
    val showHeaderTitle by remember(list) { derivedStateOf { list.firstVisibleItemIndex > 0 } }
    val scope = rememberCoroutineScope()
    val backdrop = rememberHazeState()
    val first = chapters.firstOrNull { !it.locked || it.id in downloaded }
    val pendingVolume = if (onDownloadVolume == null) emptyList() else chapters.filter {
        !it.locked && it.id !in downloaded && it.id !in downloading
    }
    val jumpToCatalogue: () -> Unit = {
        discussionSelected = false
        scope.launch { chapterList.animateScrollToItem(1) }
    }
    val pickVolume: (String) -> Unit = { id ->
        if (id != openVolume) {
            query = ""
            onVolume(id)
            scope.launch { chapterList.scrollToItem(1) }
        }
    }
    val chooseSearch: () -> Unit = {
        searchOpen = !searchOpen
        if (searchOpen) searchFocus++ else query = ""
    }
    val readTarget = checkpoint?.chapter ?: first
    val readerAction: () -> Unit = { if (checkpoint != null) onResume() else first?.let(onRead) }
    val desktop = platformKind == PlatformKind.DESKTOP
    BackHandler(searchOpen && sheet == null) { chooseSearch() }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(DetailBackground).onPreviewKeyEvent { event ->
            if (!desktop || !event.isCtrlPressed || event.key != Key.F) false
            else {
                if (event.type == KeyEventType.KeyDown) {
                    searchOpen = true
                    searchFocus++
                    jumpToCatalogue()
                }
                true
            }
        },
        contentAlignment = Alignment.TopCenter,
    ) {
        val inset = MangaLayout.sidePadding(maxWidth)
        Column(Modifier.widthIn(max = MangaLayout.DetailWidth).fillMaxSize()) {
            PageTitleHeader(
                title = book.title,
                backdrop = backdrop,
                modifier = Modifier.padding(horizontal = inset, vertical = 6.dp),
                navigation = {
                    MotionIconButton(onBack, tooltip = "返回") {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", Modifier.size(20.dp))
                    }
                },
                summary = if (showHeaderTitle) ({
                    Text(book.title, color = DetailForeground, style = MaterialTheme.typography.titleSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }) else null,
                actions = {
                    DetailAction(
                        if (saved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                        if (saved) "移出书架" else "加入书架", selected = saved, onClick = onSave,
                    )
                    DetailAction(
                        Icons.Outlined.NotificationsNone,
                        if (following) "取消追更" else "追更", selected = following, onClick = onFollow,
                    )
                },
            )
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().mangaHazeSource(backdrop),
                state = list,
                contentPadding = PaddingValues(start = inset, end = inset, top = 6.dp, bottom = 12.dp),
            ) {
                item("summary") {
                    NovelDetailHero(
                        book, sourceName, bookSources.size, desktop,
                        onSources = { sheet = NovelDetailSheet.SOURCES }.takeIf { bookSources.size > 1 },
                        onIntroduction = { sheet = NovelDetailSheet.INTRODUCTION },
                        remoteFavorite = remoteFavorite, remoteFavoriteLoading = remoteFavoriteLoading,
                        onRemoteFavorite = onRemoteFavorite,
                    )
                }
                item("catalogue") {
                    HorizontalDivider(Modifier.padding(top = 15.dp, bottom = 4.dp), color = DetailLine)
                    if (hasDiscussion) {
                        MotionTabs(
                            selected = if (showingDiscussion) 1 else 0,
                            labels = listOf("章节", "评论"),
                            onSelect = { index ->
                                discussionSelected = index == 1
                                if (discussionSelected && searchOpen) chooseSearch()
                            },
                            modifier = Modifier.widthIn(max = 150.dp),
                            compact = true,
                            treatment = MotionTabTreatment.Underline,
                        )
                    }
                    if (!showingDiscussion) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 44.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (!hasDiscussion) Text("章节", Modifier.semantics { heading() }, color = DetailForeground,
                                style = MaterialTheme.typography.titleSmall)
                            if (chapters.isNotEmpty()) {
                                Text(if (hasDiscussion) "${chapters.size} 章" else chapters.size.toString(), color = DetailSecondary,
                                    style = MaterialTheme.typography.labelSmall)
                            }
                            Spacer(Modifier.weight(1f))
                            if (detail.volumes.size > 1) {
                                MotionTextButton(onClick = { sheet = NovelDetailSheet.VOLUMES },
                                    modifier = Modifier.widthIn(max = 176.dp),
                                    contentPadding = PaddingValues(horizontal = 6.dp)) {
                                    Text(activeVolume?.title?.ifBlank { "分卷" } ?: "选择分卷",
                                        Modifier.weight(1f, fill = false), color = DetailSecondary,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Icon(Icons.Outlined.ExpandMore, null, Modifier.size(16.dp), tint = DetailSecondary)
                                }
                            } else if (activeVolume?.title?.isNotBlank() == true) {
                                Text(activeVolume.title, Modifier.widthIn(max = 138.dp), color = DetailSecondary,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                            }
                            DetailAction(Icons.Outlined.Search, "查找章节", selected = searchOpen,
                                enabled = chapters.isNotEmpty() || searchOpen, onClick = chooseSearch)
                            if (onDownloadVolume != null && pendingVolume.isNotEmpty()) {
                                DetailAction(Icons.Outlined.Download, "下载本卷", onClick = { onDownloadVolume(pendingVolume) })
                            }
                        }
                        if (searchOpen) {
                            val firstMatch = visible.firstOrNull { !it.locked || it.id in downloaded }
                            ChapterSearchField(query, { query = it }, searchFocus, active = true,
                                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                                onOpenMatch = firstMatch?.let { target -> { onRead(target) } },
                                showKeyboardOnOpen = !desktop, showFindShortcut = desktop)
                        }
                    }
                }
                if (showingDiscussion) {
                    if (commentsLoading || commentsError != null || comments.isEmpty()) {
                        item("discussion-status") {
                            when {
                                commentsLoading -> QuietLoading("正在读取${sourceName}评论")
                                commentsError != null -> EmptyMessage("评论读取失败", commentsError, "重试") {
                                    onLoadComments?.invoke()
                                }
                                else -> EmptyMessage("暂无评论", "这部作品还没有公开评论。")
                            }
                        }
                    }
                    itemsIndexed(comments, key = { index, comment -> "discussion:$index:${comment.id}" }) { _, comment ->
                        NovelDiscussionRow(comment)
                    }
                } else {
                    if (chapterLoading || chapterError != null || visible.isEmpty()) {
                        item("catalogue-status") {
                            when {
                                chapterLoading -> QuietLoading("正在读取${sourceName}目录")
                                chapterError != null -> {
                                    val retry = onRetryVolume ?: openVolume?.let { id -> { onVolume(id) } }
                                    EmptyMessage("章节读取失败", chapterError, "重试".takeIf { retry != null }) { retry?.invoke() }
                                }
                                query.isNotBlank() -> EmptyMessage("未匹配到章节", "试试卷号、章号或其他标题关键词。")
                                detail.volumes.isNotEmpty() && openVolume == null ->
                                    EmptyMessage("请选择分卷", "选择后查看对应章节。", "选择分卷") { sheet = NovelDetailSheet.VOLUMES }
                                else -> EmptyMessage("暂无章节", "${sourceName}暂未提供这一卷的章节。")
                            }
                        }
                    }
                    items(visible.distinctBy(NovelChapter::id), key = { chapter -> "chapter:${chapter.id}" }) { chapter ->
                        val isDownloaded = chapter.id in downloaded
                        val isDownloading = chapter.id in downloading
                        val error = downloadErrors[chapter.id]
                        NovelChapterRow(
                            chapter, isDownloaded, isDownloading, error,
                            isCurrent = checkpoint?.volumeId == openVolume && checkpoint?.chapter?.id == chapter.id,
                            onRead = { onRead(chapter) }, onDownload = { onDownload(chapter) },
                        )
                    }
                }
            }
            if (readTarget != null) {
                val actionTitle = if (checkpoint != null) "继续阅读" else "开始阅读"
                val options = buildList {
                    if (checkpoint != null && first != null && first.id != checkpoint.chapter.id) {
                        add(DetailDockOption("从本卷第一章开始", onClick = { onRead(first) }))
                    }
                    add(DetailDockOption("章节列表", onClick = jumpToCatalogue))
                }
                Box(Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 6.dp)) {
                    DetailActionDock(owner, backdrop,
                        DetailDockContent(actionTitle, if (checkpoint != null) "继续" else "阅读", readTarget.title,
                            "$actionTitle，${readTarget.title}"),
                        canActivate = true, active = sheet == null, persistent = desktop,
                        optionsLabel = "阅读选项", options = options, onActivate = readerAction)
                }
            }
        }
    }

    sheet?.let { current ->
        MotionBottomSheet(onDismissRequest = { sheet = null }, backdrop = backdrop, desktopCloseButton = true) { dismiss ->
            val sheetTitle = when (current) {
                NovelDetailSheet.SOURCES -> "阅读来源"
                NovelDetailSheet.VOLUMES -> "分卷目录"
                NovelDetailSheet.INTRODUCTION -> "作品简介"
            }
            Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 18.dp)) {
                Text(sheetTitle, Modifier.padding(top = 4.dp, bottom = 10.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge, color = DetailForeground)
                when (current) {
                    NovelDetailSheet.SOURCES -> LazyColumn(Modifier.heightIn(max = 384.dp)) {
                        items(bookSources, key = { "${it.sourceId}:${it.id}" }) { source ->
                            val title = sourceLabel(source.sourceId)
                            val selected = source.sourceId == book.sourceId && source.id == book.id
                            val subtitle = if (source.title != book.title) source.title
                                else if (bookSources.count { it.sourceId == source.sourceId } > 1)
                                    listOf(source.author, source.latest).filter(String::isNotBlank).joinToString(" · ").ifBlank { null }
                                else null
                            NovelDetailChoice(title, subtitle, selected, source.sourceId,
                                onClick = {
                                    dismiss()
                                    if (!selected) onSource(source)
                                },
                            )
                        }
                    }
                    NovelDetailSheet.VOLUMES -> LazyColumn(Modifier.heightIn(max = 416.dp)) {
                        items(detail.volumes.distinctBy(NovelVolume::id), key = NovelVolume::id) { volume ->
                            val selected = volume.id == openVolume
                            NovelDetailChoice(volume.title.ifBlank { "章节" },
                                volume.chapters.takeIf { it.isNotEmpty() }?.let { "${it.size} 章" }, selected,
                                onClick = {
                                    dismiss()
                                    pickVolume(volume.id)
                                })
                        }
                    }
                    NovelDetailSheet.INTRODUCTION -> SelectionContainer {
                        Text(book.summary, Modifier.fillMaxWidth().heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState()), color = DetailForeground,
                            style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 24.sp))
                    }
                }
            }
        }
    }
}

@Composable
private fun NovelDetailHero(
    book: NovelBook,
    sourceName: String,
    sourceCount: Int,
    desktop: Boolean,
    onSources: (() -> Unit)?,
    onIntroduction: () -> Unit,
    remoteFavorite: Boolean?,
    remoteFavoriteLoading: Boolean,
    onRemoteFavorite: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
        val cover = novelCoverUrl(book)
        val context = LocalMangaContext.current
        val request = remember(context, book.sourceId, cover) {
            cover?.let { ImageRequest.Builder(imagePlatformContext(context)).data(it).sourceNetwork(novelRouteId(book.sourceId)).build() }
        }
        Box(
            Modifier.size(width = if (desktop) 116.dp else 84.dp, height = if (desktop) 166.dp else 120.dp)
                .mangaCoverCard(8.dp, shadowRadius = 6.dp).background(colors.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(26.dp), tint = DetailSecondary)
            if (request != null) AsyncImage(model = request, contentDescription = null,
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(book.title, Modifier.semantics { heading() }, color = DetailForeground,
                style = if (desktop) browseTitleStyle(28.sp, 35.sp) else browseTitleStyle(22.sp, 28.sp),
                maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (book.author.isNotBlank()) {
                Text(book.author, color = DetailSecondary, style = MaterialTheme.typography.bodySmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val sourceText = if (sourceCount > 1) "$sourceName · $sourceCount 个来源" else sourceName
            val sourceBadge: @Composable RowScope.() -> Unit = {
                ChapterSourceLogo(book.sourceId, sourceName, Modifier.size(15.dp))
                Text(sourceText, Modifier.weight(1f, fill = false).padding(start = 5.dp), color = DetailSecondary,
                    style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (onSources != null) Icon(Icons.Outlined.ChevronRight, null, Modifier.size(15.dp), tint = DetailSecondary)
            }
            if (onSources == null) Row(verticalAlignment = Alignment.CenterVertically) { sourceBadge() }
            else MotionTextButton(onSources, contentPadding = PaddingValues(horizontal = 0.dp)) { sourceBadge() }
            if (book.latest.isNotBlank()) {
                Text("更新 · ${book.latest}", color = DetailSecondary, style = MaterialTheme.typography.labelMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (onRemoteFavorite != null) {
                val favoriteStatus = when {
                    remoteFavoriteLoading -> "正在同步"
                    remoteFavorite == true -> "已收藏"
                    remoteFavorite == false -> "未收藏"
                    else -> "状态不可用"
                }
                MotionTextButton(
                    onRemoteFavorite,
                    enabled = !remoteFavoriteLoading,
                    modifier = Modifier.semantics { stateDescription = favoriteStatus },
                    contentPadding = PaddingValues(horizontal = 0.dp),
                ) {
                    if (remoteFavoriteLoading) MotionBusyIndicator(Modifier.size(15.dp), strokeWidth = 1.5.dp)
                    else Icon(if (remoteFavorite == true) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                        null, Modifier.size(15.dp))
                    Text(if (remoteFavorite == null && !remoteFavoriteLoading) "查询拷贝收藏" else "拷贝收藏",
                        Modifier.padding(start = 6.dp), maxLines = 1,
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                }
            }
            if (book.summary.isNotBlank()) {
                val interaction = remember { MutableInteractionSource() }
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp)
                    .clickable(interaction, indication = null, role = Role.Button, onClickLabel = "展开简介", onClick = onIntroduction)
                    .motionPress(interaction, pressedScale = .985f),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(book.summary, Modifier.weight(1f), color = DetailSecondary,
                        style = MaterialTheme.typography.bodySmall, maxLines = if (desktop) 3 else 2,
                        overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp), tint = DetailSecondary)
                }
            }
        }
    }
}

@Composable
private fun NovelDiscussionRow(comment: NovelComment) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (comment.author.isNotBlank() || comment.created.isNotBlank()) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(comment.author, Modifier.weight(1f), color = DetailSecondary,
                    style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (comment.created.isNotBlank()) Text(comment.created, color = DetailSecondary,
                    style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        SelectionContainer {
            Text(comment.text, color = DetailForeground,
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp))
        }
    }
    HorizontalDivider(color = DetailLine)
}

@Composable
private fun NovelDetailChoice(
    title: String,
    subtitle: String?,
    selected: Boolean,
    sourceId: String? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(9.dp))
        .selectable(selected, interactionSource = interaction, indication = null, role = Role.RadioButton, onClick = onClick)
        .motionPress(interaction, pressedScale = .99f)
        .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        if (sourceId != null) ChapterSourceLogo(sourceId, title, Modifier.size(18.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = if (selected) colors.primary else DetailForeground, style = MaterialTheme.typography.bodyMedium)
            if (subtitle != null) Text(subtitle, color = DetailSecondary,
                style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (selected) Icon(Icons.Outlined.Check, "当前选择", Modifier.size(18.dp), tint = colors.primary)
    }
}

@Composable
private fun NovelChapterRow(
    chapter: NovelChapter,
    downloaded: Boolean,
    downloading: Boolean,
    downloadError: String?,
    isCurrent: Boolean,
    onRead: () -> Unit,
    onDownload: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val readable = !chapter.locked || downloaded
    val status = when {
        downloading -> "下载中"
        downloaded -> "已下载，可离线阅读"
        downloadError != null -> downloadError
        chapter.locked -> "来源限制此章"
        isCurrent -> "读到这里"
        else -> null
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clip(RoundedCornerShape(9.dp))
            .clickable(interaction, indication = null, enabled = readable, role = Role.Button,
                onClickLabel = "阅读${chapter.title}", onClick = onRead)
            .motionPress(interaction, enabled = readable, pressedScale = .99f)
            .padding(vertical = 8.dp)) {
            Text(chapter.title, color = when {
                !readable -> DetailSecondary
                isCurrent -> colors.primary
                else -> DetailForeground
            }, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal)
            if (status != null) Text(status, color = if (downloadError != null && !downloading && !downloaded) colors.error
                else DetailSecondary, style = MaterialTheme.typography.labelSmall,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        when {
            downloading -> Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                MotionBusyIndicator(Modifier.size(15.dp), strokeWidth = 1.5.dp)
            }
            downloaded -> Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Check, null, Modifier.size(17.dp), tint = colors.primary)
            }
            chapter.locked -> Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Lock, null, Modifier.size(17.dp), tint = DetailSecondary)
            }
            downloadError != null -> DetailAction(Icons.Outlined.Refresh, "重试下载${chapter.title}", onClick = onDownload)
            else -> DetailAction(Icons.Outlined.Download, "下载${chapter.title}", onClick = onDownload)
        }
    }
    HorizontalDivider(color = DetailLine)
}

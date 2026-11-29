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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sync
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.data.Chapter
import dev.mangaflow.platform.PlatformKind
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
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.rememberMatchingChapters
import dev.mangaflow.ui.screenFitContentInsets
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
    onOpenComments: (() -> Unit)? = null,
    onOpenTracking: (() -> Unit)? = null,
    findRequest: Int = 0,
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
    var consumedFind by remember(owner) { mutableIntStateOf(findRequest) }
    var sheet by remember(owner) { mutableStateOf<NovelDetailSheet?>(null) }
    val matching = rememberMatchingChapters(searchable, query)
    val visible = remember(query, matching, chapters) {
        if (query.isBlank()) chapters else matching.map { chapters[it.index] }
    }
    val chapterList = key(owner, "chapters") { rememberLazyListState() }
    val overviewScroll = key(owner, "overview") { rememberScrollState() }
    val scope = rememberCoroutineScope()
    val backdrop = rememberHazeState()
    val first = chapters.firstOrNull { !it.locked || it.id in downloaded }
    val pendingVolume = if (onDownloadVolume == null) emptyList() else chapters.filter {
        !it.locked && it.id !in downloaded && it.id !in downloading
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
        Modifier.fillMaxSize().background(DetailBackground).windowInsetsPadding(screenFitContentInsets()),
        contentAlignment = Alignment.TopCenter,
    ) {
        val width = minOf(maxWidth, MangaLayout.DetailWidth)
        val inset = MangaLayout.sidePadding(width)
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val short = maxHeight < 416.dp
        // Keep search and chapter state in one list as the overview moves beside it.
        // Choose the arrangement before IME padding so opening search cannot move its field.
        val split = platformKind == PlatformKind.ANDROID && short && width > maxHeight * 1.35f &&
            width >= 620.dp + 140.dp * (scale - 1f)
        val overviewWidth = (width * .36f).coerceIn(232.dp, 340.dp)
        val paneGap = 18.dp
        val catalogueWidth = width - inset * 2 - (if (split) overviewWidth + paneGap else 0.dp)
        val compactTools = catalogueWidth < 435.dp * scale
        val wideArtwork = !short && width >= 740.dp * scale
        val catalogueIndex = if (split) 0 else 1
        val showHeaderTitle by remember(chapterList, split) {
            derivedStateOf { !split && chapterList.firstVisibleItemIndex > 0 }
        }
        val jumpToCatalogue: () -> Unit = {
            scope.launch { chapterList.animateScrollToItem(catalogueIndex) }
        }
        LaunchedEffect(findRequest, catalogueIndex) {
            if (findRequest != consumedFind) {
                consumedFind = findRequest
                searchOpen = true
                searchFocus++
                jumpToCatalogue()
            }
        }
        val pickVolume: (String) -> Unit = { id ->
            if (id != openVolume) {
                query = ""
                onVolume(id)
                scope.launch { chapterList.scrollToItem(catalogueIndex) }
            }
        }
        val coverHeight = when {
            split -> (maxHeight * .39f).coerceIn(88.dp, 132.dp)
            short -> 100.dp
            wideArtwork && maxHeight >= 630.dp -> 226.dp
            wideArtwork -> 176.dp
            else -> 142.dp
        }
        val overview: @Composable () -> Unit = {
            NovelDetailHero(
                book, sourceName, bookSources.size, coverHeight, wideArtwork, short,
                onSources = { sheet = NovelDetailSheet.SOURCES }.takeIf { bookSources.size > 1 },
                onIntroduction = { sheet = NovelDetailSheet.INTRODUCTION },
                remoteFavorite = remoteFavorite, remoteFavoriteLoading = remoteFavoriteLoading,
                onRemoteFavorite = onRemoteFavorite,
            )
        }
        Column(Modifier.widthIn(max = MangaLayout.DetailWidth).fillMaxSize().imePadding().onPreviewKeyEvent { event ->
            if (!desktop || !event.isCtrlPressed || event.key != Key.F) false
            else {
                if (event.type == KeyEventType.KeyDown) {
                    searchOpen = true
                    searchFocus++
                    jumpToCatalogue()
                }
                true
            }
        }) {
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
                    onOpenTracking?.let { action ->
                        DetailAction(Icons.Outlined.Sync, "小说追踪", onClick = action)
                    }
                },
            )
            Row(
                Modifier.weight(1f).fillMaxWidth().mangaHazeSource(backdrop)
                    .padding(start = if (split) inset else 0.dp),
                horizontalArrangement = Arrangement.spacedBy(if (split) paneGap else 0.dp),
            ) {
                if (split) {
                    Box(Modifier.width(overviewWidth).fillMaxHeight().verticalScroll(overviewScroll)
                        .padding(top = 6.dp, bottom = 12.dp)) { overview() }
                }
                LazyColumn(
                    Modifier.weight(1f).fillMaxHeight(),
                    state = chapterList,
                    contentPadding = PaddingValues(start = if (split) 0.dp else inset, end = inset,
                        top = 6.dp, bottom = 12.dp),
                ) {
                    if (!split) item("summary") { overview() }
                    item("catalogue") {
                        if (!split) HorizontalDivider(Modifier.padding(top = 15.dp, bottom = 4.dp), color = DetailLine)
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 44.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text("章节", Modifier.semantics { heading() }, color = DetailForeground,
                                style = MaterialTheme.typography.titleSmall, maxLines = 1)
                            if (chapters.isNotEmpty()) {
                                Text(chapters.size.toString(), color = DetailSecondary,
                                    style = MaterialTheme.typography.labelSmall)
                            }
                            onOpenComments?.let { action ->
                                if (compactTools) DetailAction(Icons.Outlined.ChatBubbleOutline, "评论", onClick = action)
                                else MotionTextButton(onClick = action, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("评论") }
                            }
                            Spacer(Modifier.weight(1f))
                            if (detail.volumes.size > 1) {
                                MotionTextButton(onClick = { sheet = NovelDetailSheet.VOLUMES },
                                    modifier = Modifier.widthIn(max = if (compactTools) 108.dp else 176.dp),
                                    contentPadding = PaddingValues(horizontal = 6.dp)) {
                                    Text(activeVolume?.title?.ifBlank { "分卷" } ?: "选择分卷",
                                        Modifier.weight(1f, fill = false), color = DetailSecondary,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Icon(Icons.Outlined.ExpandMore, null, Modifier.size(16.dp), tint = DetailSecondary)
                                }
                            } else if (activeVolume?.title?.isNotBlank() == true) {
                                Text(activeVolume.title, Modifier.widthIn(max = if (compactTools) 92.dp else 138.dp),
                                    color = DetailSecondary,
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
}

@Composable
private fun NovelDetailHero(
    book: NovelBook,
    sourceName: String,
    sourceCount: Int,
    coverHeight: Dp,
    wideArtwork: Boolean,
    short: Boolean,
    onSources: (() -> Unit)?,
    onIntroduction: () -> Unit,
    remoteFavorite: Boolean?,
    remoteFavoriteLoading: Boolean,
    onRemoteFavorite: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val cover: @Composable () -> Unit = {
        NovelCover(book, Modifier.size(width = coverHeight * (2f / 3f), height = coverHeight)
            .mangaCoverCard(8.dp, shadowRadius = 6.dp), contentScale = ContentScale.Fit)
    }
    val tonalField = if (wideArtwork) Modifier.background(Brush.horizontalGradient(listOf(
        colors.background, lerp(colors.background, colors.surfaceVariant, .46f), colors.background,
    ))).padding(horizontal = 18.dp, vertical = 12.dp) else Modifier
    Row(Modifier.fillMaxWidth().then(tonalField),
        horizontalArrangement = Arrangement.spacedBy(if (wideArtwork) 24.dp else 12.dp),
        verticalAlignment = if (wideArtwork) Alignment.CenterVertically else Alignment.Top) {
        if (!wideArtwork) cover()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (short) 3.dp else 5.dp)) {
            Text(book.title, Modifier.semantics { heading() }, color = DetailForeground,
                style = if (wideArtwork) browseTitleStyle(32.sp, 39.sp) else browseTitleStyle(22.sp, 28.sp),
                maxLines = if (short) 2 else 3, overflow = TextOverflow.Ellipsis)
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
                        style = MaterialTheme.typography.bodySmall, maxLines = if (short) 1 else if (wideArtwork) 3 else 2,
                        overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp), tint = DetailSecondary)
                }
            }
        }
        if (wideArtwork) cover()
    }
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

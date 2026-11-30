package dev.mangaflow.reader

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Scale
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.data.Page
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.experience.readerPageRequest
import dev.mangaflow.experience.readerPreviewSize
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.novel.NovelBlock
import dev.mangaflow.novel.NovelDocument
import dev.mangaflow.novel.isNovelLandscapeWorkspace
import dev.mangaflow.novel.novelMediaUrl
import dev.mangaflow.novel.novelRouteId
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.storage.getSharedPreferences
import dev.mangaflow.storage.ReaderTheme
import dev.mangaflow.ui.CatalogueKeywordField
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.GlassSurfaceRole
import dev.mangaflow.ui.LiquidGlassSurface
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionDialog
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.screenFitViewportInsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private data class NovelReadingAppearance(
    val textSize: Int,
    val leading: Int,
    val theme: ReaderTheme?,
    val keepScreenOn: Boolean,
    val screenPaging: Boolean,
)

private val novelTextSizes = listOf(15, 18, 21, 25, 30)
private val novelLineSpacings = listOf("紧凑", "常规", "宽松")
private val novelReadingThemes = listOf(null, ReaderTheme.PAPER, ReaderTheme.SEPIA, ReaderTheme.INK)

private enum class NovelInspector { SETTINGS, SEARCH, BOOKMARKS }

private data class NovelFindMatch(val index: Int, val start: Int)

private data class NovelFindResults(val query: String, val matches: List<NovelFindMatch>)

private data class NovelFindOrigin(
    val readingBlock: Int,
    val visualBlock: Int,
    val visualOffset: Int,
    val viewport: IntSize,
    val textSize: Int,
    val leading: Int,
)

private data class NovelFindReturn(val origin: NovelFindOrigin, val revision: Int)

private class NovelRailInput(val revision: Int, var observedBlock: Int, val viewport: IntSize) {
    var valid = true
}

@Composable
internal fun NovelReaderPane(
    bookTitle: String,
    chapterTitle: String,
    document: NovelDocument,
    position: Int,
    onPosition: (Int) -> Unit,
    onBack: () -> Unit,
    onDirectory: () -> Unit,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?,
    onDownload: () -> Unit,
    bookmarkedPositions: Set<Int> = emptySet(),
    onBookmark: ((Int, Boolean) -> Unit)? = null,
    findRequest: Int = 0,
    canDownload: Boolean = true,
    sourceId: String = "",
    onChapterRead: (() -> Unit)? = null,
    loadingChapterDirection: Int = 0,
) {
    val context = LocalMangaContext.current
    val preferences = remember(context) { context.getSharedPreferences("novel-reading-appearance") }
    var appearance by remember(preferences) {
        val textSize = preferences.getInt("text_size", 18).takeIf { it in novelTextSizes } ?: 18
        val theme = ReaderTheme.entries.firstOrNull { it.name == preferences.getString("theme") }
        mutableStateOf(NovelReadingAppearance(textSize, preferences.getInt("leading", 1).coerceIn(0, 2),
            theme, preferences.getBoolean("keep_screen_on"), preferences.getBoolean("screen_paging")))
    }
    var saveFailed by remember(preferences) { mutableStateOf(false) }
    val updateAppearance: (NovelReadingAppearance) -> Unit = { next ->
        appearance = next
        saveFailed = !runCatching {
            preferences.edit().putInt("text_size", next.textSize).putInt("leading", next.leading)
                .putString("theme", next.theme?.name).putBoolean("keep_screen_on", next.keepScreenOn)
                .putBoolean("screen_paging", next.screenPaging).commit()
        }.getOrDefault(false)
    }
    // The workspace supplies the book/chapter key. Keep the potentially large document out of
    // Compose's compound-key hashing while still resetting when a new body replaces it.
    val documentKey = remember(document) { Any() }
    key(documentKey) {
        NovelChapterReadingSurface(bookTitle, chapterTitle, document, position, appearance, saveFailed,
            updateAppearance, onPosition, onBack, onDirectory, onPrevious, onNext, onDownload,
            bookmarkedPositions, onBookmark, findRequest, canDownload, sourceId, onChapterRead, loadingChapterDirection)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NovelChapterReadingSurface(
    bookTitle: String,
    chapterTitle: String,
    document: NovelDocument,
    position: Int,
    appearance: NovelReadingAppearance,
    saveFailed: Boolean,
    updateAppearance: (NovelReadingAppearance) -> Unit,
    onPosition: (Int) -> Unit,
    onBack: () -> Unit,
    onDirectory: () -> Unit,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?,
    onDownload: () -> Unit,
    bookmarkedPositions: Set<Int>,
    onBookmark: ((Int, Boolean) -> Unit)?,
    findRequest: Int,
    canDownload: Boolean,
    sourceId: String,
    onChapterRead: (() -> Unit)?,
    loadingChapterDirection: Int,
) {
    val colors = MaterialTheme.colorScheme
    val paper = when (appearance.theme) {
        ReaderTheme.PAPER -> Color(0xFFF7F6F2)
        ReaderTheme.SEPIA -> Color(0xFFECE4D5)
        ReaderTheme.INK -> Color(0xFF101012)
        null -> colors.background
    }
    val ink = when (appearance.theme) {
        ReaderTheme.PAPER, ReaderTheme.SEPIA -> Color(0xFF242426)
        ReaderTheme.INK -> Color.White
        null -> colors.onBackground
    }
    val lineHeight = appearance.textSize * (1.6f + appearance.leading * .23f)
    val desktop = platformKind == PlatformKind.DESKTOP
    val keyboardReading = desktop || LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val imageContext = LocalMangaContext.current
    val imagePolicy = remember(imageContext) { ExperiencePolicyStore.get(imageContext) }
    val imageLimit by remember(imagePolicy) {
        imagePolicy.state.map { IntSize(it.runtime.previewWidthPx, it.runtime.previewHeightPx) }.distinctUntilChanged()
    }.collectAsState(initial = imagePolicy.state.value.runtime.let { IntSize(it.previewWidthPx, it.previewHeightPx) })
    val lastIndex = document.blocks.lastIndex.coerceAtLeast(0)
    val entryBlock = position.coerceIn(0, lastIndex)
    val list = rememberLazyListState(entryBlock)
    val visibleBlock by remember(list) { derivedStateOf { list.firstVisibleItemIndex } }
    val atChapterEnd by remember(list) { derivedStateOf {
        list.layoutInfo.totalItemsCount > 0 && !list.canScrollForward && !list.isScrollInProgress
    } }
    var completed by remember { mutableStateOf(false) }
    fun completeChapter() {
        if (atChapterEnd && !completed && onChapterRead != null) {
            completed = true
            onChapterRead()
        }
    }
    val scope = rememberCoroutineScope()
    val reportPosition by rememberUpdatedState(onPosition)
    val screenPaging by rememberUpdatedState(appearance.screenPaging)
    val edgePagingMotion by rememberUpdatedState(LocalMotionEnabled.current)
    var lastReported by remember(list) { mutableIntStateOf(-1) }
    var readingBlock by remember(list) { mutableIntStateOf(entryBlock) }
    var scrollRevision by remember(list) { mutableIntStateOf(0) }
    var railInput by remember(list) { mutableStateOf<NovelRailInput?>(null) }
    var controlsVisible by remember { mutableStateOf(true) }
    var inspector by remember { mutableStateOf<NovelInspector?>(null) }
    // Keep the content mounted while the shared desktop and dialog surfaces close.
    var lastInspector by remember { mutableStateOf(NovelInspector.SETTINGS) }
    var findFocusRequest by remember { mutableIntStateOf(0) }
    var appliedFindRequest by remember { mutableIntStateOf(findRequest) }
    var findQuery by remember { mutableStateOf("") }
    var findStart by remember { mutableStateOf<NovelFindOrigin?>(null) }
    var returnAfterFind by remember { mutableStateOf<NovelFindOrigin?>(null) }
    var pendingFindReturn by remember { mutableStateOf<NovelFindReturn?>(null) }
    var selectedImage by remember { mutableStateOf<NovelBlock.Image?>(null) }
    var pendingSeek by remember { mutableStateOf<Float?>(null) }
    val focus = remember { FocusRequester() }
    var bodyFocused by remember { mutableStateOf(false) }
    val backdrop = rememberHazeState()
    val titleInteraction = remember { MutableInteractionSource() }
    val toolsInteraction = remember { MutableInteractionSource() }
    val chromeContacts = remember { MutableInteractionSource() }
    val needle = findQuery.trim()
    val highlight = if (paper.luminance() > .5f) Color(0xFFF4D98D) else Color(0xFF653F10)
    val textPositions = remember(document) {
        document.blocks.indices.filter { document.blocks[it] is NovelBlock.Text }
    }
    val currentParagraph = remember(textPositions, visibleBlock) {
        val index = textPositions.binarySearch(visibleBlock)
        if (index >= 0) textPositions[index]
        else textPositions.getOrNull(-index - 1) ?: textPositions.lastOrNull()
    }
    val found by produceState<NovelFindResults?>(null, document, needle) {
        value = if (needle.isEmpty()) NovelFindResults(needle, emptyList())
        else {
            delay(160)
            withContext(Dispatchers.Default) {
                val matches = buildList {
                    document.blocks.forEachIndexed { index, block ->
                        if (index % 128 == 0) ensureActive()
                        val text = (block as? NovelBlock.Text)?.text ?: return@forEachIndexed
                        val start = text.indexOf(needle, ignoreCase = true)
                        if (start >= 0) add(NovelFindMatch(index, start))
                    }
                }
                NovelFindResults(needle, matches)
            }
        }
    }

    fun findOrigin(): NovelFindOrigin? {
        if (list.layoutInfo.visibleItemsInfo.isEmpty()) return null
        return NovelFindOrigin(readingBlock, list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset,
            list.layoutInfo.viewportSize, appearance.textSize, appearance.leading)
    }
    fun showInspector(next: NovelInspector) {
        if (next == NovelInspector.SEARCH && inspector != NovelInspector.SEARCH && returnAfterFind == null) {
            // Opening the desktop inspector or software keyboard can reflow the reader.
            findStart = findOrigin()
        }
        inspector = next
        lastInspector = next
        controlsVisible = true
        if (next == NovelInspector.SEARCH) findFocusRequest++
    }
    fun toggleInspector(next: NovelInspector) {
        if (inspector == next) inspector = null else showInspector(next)
    }
    fun saveReadingBlock(index: Int) {
        if (index in document.blocks.indices && index != lastReported) {
            lastReported = index
            reportPosition(index)
        }
    }
    fun recordViewportMove(from: Int) {
        val index = list.firstVisibleItemIndex
        if (index != from && index in document.blocks.indices) readingBlock = index
    }
    fun recordRailMove(input: NovelRailInput) {
        if (input.viewport != list.layoutInfo.viewportSize) input.valid = false
        if (!input.valid || input.revision != scrollRevision) return
        recordViewportMove(input.observedBlock)
        input.observedBlock = list.firstVisibleItemIndex
    }
    fun isBlockVisible(index: Int): Boolean {
        val viewport = list.layoutInfo
        return viewport.visibleItemsInfo.any { item ->
            item.index == index && item.offset < viewport.viewportEndOffset &&
                item.offset + item.size > viewport.viewportStartOffset
        }
    }
    fun goToBlock(index: Int, offset: Int = 0, checkpoint: Int = index, onArrival: () -> Unit = {}) {
        if (index !in document.blocks.indices || checkpoint !in document.blocks.indices) return
        val revision = ++scrollRevision
        scope.launch {
            if (scrollRevision != revision) return@launch
            list.scrollToItem(index, offset)
            if (scrollRevision != revision) return@launch
            if ((index != checkpoint || offset != 0) && !isBlockVisible(checkpoint)) {
                // A backfilled pixel origin is not allowed to hide the exact saved block.
                list.scrollToItem(checkpoint)
            }
            if (scrollRevision != revision || !isBlockVisible(checkpoint)) return@launch
            readingBlock = checkpoint
            saveReadingBlock(checkpoint)
            onArrival()
        }
    }
    fun moveByUser(delta: Float, animated: Boolean) {
        val revision = ++scrollRevision
        scope.launch {
            if (scrollRevision != revision) return@launch
            list.scroll {
                if (scrollRevision != revision) return@scroll
                fun move(step: Float): Float {
                    if (scrollRevision != revision) return 0f
                    val from = list.firstVisibleItemIndex
                    val consumed = scrollBy(step)
                    if (consumed != 0f) recordViewportMove(from)
                    return consumed
                }
                if (animated) {
                    var travelled = 0f
                    AnimationState(0f).animateTo(delta, animationSpec = tween(MangaMotion.Enter, easing = MangaMotion.EnterEasing)) {
                        when {
                            scrollRevision != revision -> cancelAnimation()
                            !edgePagingMotion -> {
                                move(delta - travelled)
                                cancelAnimation()
                            }
                            else -> travelled += move(value - travelled)
                        }
                    }
                } else move(delta)
            }
        }
    }
    val nativeScroll = remember(list) {
        object : NestedScrollConnection {
            private var before: Int? = null
            private var flinging = false

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                before = if (available.y != 0f && (source == NestedScrollSource.UserInput ||
                        source == NestedScrollSource.SideEffect && flinging)) list.firstVisibleItemIndex else null
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val from = before
                before = null
                if (from != null && consumed.y != 0f &&
                    (source == NestedScrollSource.UserInput || source == NestedScrollSource.SideEffect && flinging)) {
                    if (source == NestedScrollSource.UserInput) scrollRevision++
                    recordViewportMove(from)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                flinging = available.y != 0f
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                flinging = false
                return Velocity.Zero
            }
        }
    }
    fun jumpTo(index: Int, fromSearch: Boolean) {
        if (index !in document.blocks.indices) return
        if (fromSearch && returnAfterFind == null) {
            returnAfterFind = findStart?.takeIf { it.readingBlock == readingBlock } ?: findOrigin()
        }
        inspector = null
        goToBlock(index)
    }
    fun returnToSearchStart() {
        val origin = returnAfterFind ?: return
        inspector = null
        pendingFindReturn = NovelFindReturn(origin, ++scrollRevision)
    }
    fun restoreFindOrigin(origin: NovelFindOrigin) {
        val sameMetrics = origin.viewport == list.layoutInfo.viewportSize &&
            origin.textSize == appearance.textSize && origin.leading == appearance.leading
        val index = if (sameMetrics) origin.visualBlock else origin.readingBlock
        goToBlock(index, if (sameMetrics) origin.visualOffset else 0, origin.readingBlock) {
            if (returnAfterFind == origin) {
                returnAfterFind = null
                findStart = null
                findQuery = ""
            }
        }
    }
    fun applyAppearance(next: NovelReadingAppearance) {
        if (next.textSize != appearance.textSize || next.leading != appearance.leading) {
            scrollRevision++
            list.requestScrollToItem(readingBlock)
        }
        updateAppearance(next)
    }

    LaunchedEffect(list) {
        snapshotFlow {
            // Layout is a readiness gate, not the source of the logical reading position.
            readingBlock.takeIf { list.layoutInfo.visibleItemsInfo.isNotEmpty() }
        }.filterNotNull().collectLatest { block ->
            if (lastReported >= 0) delay(160)
            if (block == readingBlock) saveReadingBlock(block)
        }
    }
    fun saveAtExit() {
        if (list.layoutInfo.visibleItemsInfo.isEmpty()) return
        railInput?.let(::recordRailMove)
        saveReadingBlock(readingBlock)
    }
    DisposableEffect(list) {
        onDispose { saveAtExit() }
    }
    LaunchedEffect(keyboardReading, inspector, selectedImage) {
        if (keyboardReading && inspector == null && selectedImage == null) focus.requestFocus()
    }
    LaunchedEffect(findRequest) {
        if (findRequest != appliedFindRequest) {
            appliedFindRequest = findRequest
            if (findRequest > 0 && textPositions.isNotEmpty()) showInspector(NovelInspector.SEARCH)
        }
    }
    fun leave(action: () -> Unit) {
        saveAtExit()
        action()
    }
    ReaderWindow(appearance.keepScreenOn, controlsVisible || inspector != null || selectedImage != null,
        paper.luminance() > .5f)

    val inspectorContent: @Composable () -> Unit = {
        when (lastInspector) {
            NovelInspector.SETTINGS -> NovelReadingSettings(appearance, saveFailed, ::applyAppearance, onClose = { inspector = null })
            NovelInspector.SEARCH -> NovelFindPanel(document, findQuery, { findQuery = it }, found?.takeIf { it.query == needle }, findFocusRequest,
                active = inspector == NovelInspector.SEARCH, onJump = { jumpTo(it, fromSearch = true) }, onClose = { inspector = null })
            NovelInspector.BOOKMARKS -> NovelBookmarkPanel(document, bookmarkedPositions, currentParagraph, onBookmark,
                onJump = { jumpTo(it, fromSearch = false) }, onClose = { inspector = null })
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(paper)) {
        val density = LocalDensity.current
        val direction = LocalLayoutDirection.current
        val cutout = WindowInsets.displayCutout
        val headingInsets = readerStatusInsets().union(cutout)
            .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        val dockInsets = readerNavigationInsets().union(cutout)
            .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
        val safeInsets = headingInsets.union(dockInsets)
        val remainingInsets = safeInsets.exclude(screenFitViewportInsets())
        val safeWidth = maxWidth - with(density) {
            (remainingInsets.getLeft(this, direction) + remainingInsets.getRight(this, direction)).toDp()
        }
        val topInset = with(density) { remainingInsets.getTop(this).toDp() }
        val bottomInset = with(density) { remainingInsets.getBottom(this).toDp() }
        val safeHeight = maxHeight - topInset - bottomInset
        val compactLandscape = platformKind == PlatformKind.ANDROID &&
            isNovelLandscapeWorkspace(safeWidth, safeHeight, density.fontScale)
        // Keyboard insets can reduce the reader's height while its search field is focused.
        val dockMobileInspector = compactLandscape &&
            safeWidth >= 570.dp + 64.dp * (density.fontScale - 1f).coerceIn(0f, 1f)
        val canDock = (desktop && maxWidth >= 920.dp) || dockMobileInspector
        val panelWidth = if (dockMobileInspector) (safeWidth * .35f).coerceIn(196.dp, 276.dp) else 314.dp
        ReaderWorkspace(canDock, inspector != null, panelWidth, panel = {
            if (dockMobileInspector) {
                Box(Modifier.fillMaxSize().windowInsetsPadding(
                    safeInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Bottom + WindowInsetsSides.End),
                ).imePadding()) { inspectorContent() }
            } else inspectorContent()
        }) { inspectorMounted ->
            val readingSides = if (dockMobileInspector && inspectorMounted) WindowInsetsSides.Start
                else WindowInsetsSides.Horizontal
            LaunchedEffect(inspectorMounted, inspector, pendingFindReturn) {
                val request = pendingFindReturn ?: return@LaunchedEffect
                if (inspectorMounted || inspector != null) return@LaunchedEffect
                // Restore the reading position after the inspector releases its column.
                withFrameNanos { }
                if (pendingFindReturn == request) {
                    pendingFindReturn = null
                    if (scrollRevision == request.revision) restoreFindOrigin(request.origin)
                }
            }
            Box(Modifier.fillMaxSize().background(paper)) {
                Box(Modifier.fillMaxSize().mangaHazeSource(backdrop)
                    .focusRequester(focus).onFocusChanged { bodyFocused = it.isFocused }.onPreviewKeyEvent { event ->
                        if (!keyboardReading || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        if (event.key == Key.F && event.isCtrlPressed && textPositions.isNotEmpty()) {
                            showInspector(NovelInspector.SEARCH)
                            return@onPreviewKeyEvent true
                        }
                        if (!bodyFocused || event.isCtrlPressed) return@onPreviewKeyEvent false
                        val viewport = list.novelViewportHeight()
                        val step = when (event.key) {
                            Key.DirectionUp -> -viewport * .12f
                            Key.DirectionDown -> viewport * .12f
                            Key.DirectionLeft, Key.PageUp -> -viewport * .88f
                            Key.DirectionRight, Key.PageDown, Key.Spacebar -> viewport * .88f
                            Key.MoveHome -> { goToBlock(0); return@onPreviewKeyEvent true }
                            Key.MoveEnd -> { goToBlock(lastIndex); return@onPreviewKeyEvent true }
                            else -> return@onPreviewKeyEvent false
                        }
                        moveByUser(step, animated = false)
                        true
                    }.focusable(enabled = keyboardReading)
                    .pointerInput(list) {
                        detectTapGestures { tap ->
                            val direction = when {
                                !screenPaging -> 0
                                tap.x < size.width * .3f -> -1
                                tap.x > size.width * .7f -> 1
                                else -> 0
                            }
                            if (direction == 0) controlsVisible = !controlsVisible
                            else moveByUser(direction * list.novelViewportHeight() * .88f, animated = edgePagingMotion)
                        }
                    },
                    contentAlignment = Alignment.TopCenter) {
                    val sidePadding = if (desktop) 38.dp else if (compactLandscape) 20.dp else 24.dp
                    val textWidth = (appearance.textSize * 39 + if (desktop) 76 else 48).dp
                    LazyColumn(
                        modifier = Modifier.windowInsetsPadding(cutout.only(readingSides))
                            .widthIn(max = textWidth).fillMaxSize().nestedScroll(nativeScroll),
                        state = list,
                        contentPadding = PaddingValues(start = sidePadding, end = sidePadding,
                            top = if (compactLandscape) topInset + 58.dp else 90.dp,
                            bottom = if (compactLandscape) bottomInset + 58.dp else 120.dp),
                        verticalArrangement = Arrangement.spacedBy((8 + appearance.leading * 4).dp),
                    ) {
                        itemsIndexed(document.blocks, key = { index, _ -> index }) { index, block ->
                            when (block) {
                                is NovelBlock.Text -> Box(Modifier.fillMaxWidth()) {
                                    val textStyle = MaterialTheme.typography.bodyLarge.copy(
                                        fontSize = appearance.textSize.sp, lineHeight = lineHeight.sp)
                                    if (needle.isEmpty()) {
                                        Text(block.text, color = ink, style = textStyle, modifier = Modifier.fillMaxWidth())
                                    } else {
                                        val body = remember(block, needle, highlight) { markedNovelText(block.text, needle, highlight) }
                                        Text(body, color = ink, style = textStyle, modifier = Modifier.fillMaxWidth())
                                    }
                                    if (index in bookmarkedPositions) Icon(Icons.Filled.Bookmark, "已加书签",
                                        Modifier.align(Alignment.TopEnd).offset(x = 18.dp, y = 5.dp).size(13.dp),
                                        tint = ink.copy(alpha = .72f))
                                }
                                is NovelBlock.Image -> NovelIllustration(block, sourceId, imageLimit, onOpen = { selectedImage = block })
                            }
                        }
                        if (document.blocks.isEmpty()) item {
                            Text("这一章没有可显示的内容", color = ink, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (desktop) DesktopVerticalScrollbar(list, Modifier.align(Alignment.CenterEnd).fillMaxHeight().pointerInput(list) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            // The desktop scrollbar uses its own adapter rather than nested scroll.
                            val input = NovelRailInput(++scrollRevision, list.firstVisibleItemIndex, list.layoutInfo.viewportSize)
                            railInput = input
                            try {
                                do {
                                    val event = awaitPointerEvent(PointerEventPass.Final)
                                    recordRailMove(input)
                                } while (event.changes.any { it.pressed })
                            } finally {
                                if (railInput == input) railInput = null
                            }
                            scope.launch {
                                withFrameNanos { }
                                recordRailMove(input)
                            }
                        }
                    })
                }
                val chrome = updateTransition(controlsVisible, label = "novel-reader-chrome")
                ReaderToolPresence(chrome, top = true, modifier = Modifier.align(Alignment.TopCenter)) { interactive ->
                    val heading = Modifier.windowInsetsPadding(headingInsets.only(WindowInsetsSides.Top + readingSides))
                        .widthIn(max = 1120.dp).fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = if (compactLandscape) 3.dp else 8.dp)
                    val utilityGlyph = if (compactLandscape) 16.dp else 21.dp
                    val identity: @Composable RowScope.() -> Unit = {
                        NovelReaderAction(Icons.AutoMirrored.Rounded.ArrowBack, "返回", interactive,
                            glyphSize = if (compactLandscape) 17.dp else 21.dp) { leave(onBack) }
                        Column(Modifier.weight(1f, fill = !desktop).padding(end = 8.dp)) {
                            Text(chapterTitle, color = colors.onSurface, fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (!compactLandscape || bookTitle != chapterTitle) {
                                Text(bookTitle, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    val tools: @Composable RowScope.() -> Unit = {
                        NovelReaderAction(Icons.Outlined.Search, "查找章内正文", interactive && textPositions.isNotEmpty(),
                            glyphSize = utilityGlyph) { toggleInspector(NovelInspector.SEARCH) }
                        if (onBookmark != null) NovelReaderAction(
                            if (currentParagraph != null && currentParagraph in bookmarkedPositions) Icons.Filled.Bookmark
                            else Icons.Outlined.BookmarkBorder,
                            "段落书签", interactive && textPositions.isNotEmpty(), glyphSize = utilityGlyph,
                        ) { toggleInspector(NovelInspector.BOOKMARKS) }
                        NovelReaderAction(Icons.Rounded.Tune, "阅读设置", interactive, glyphSize = utilityGlyph) {
                            toggleInspector(NovelInspector.SETTINGS)
                        }
                    }
                    if (compactLandscape) {
                        Box(heading) {
                            LiquidGlassSurface(backdrop, Modifier.matchParentSize()
                                .padding(vertical = if (density.fontScale > 1.25f) 2.dp else 6.dp),
                                cornerRadius = 15.dp, role = GlassSurfaceRole.READING_DOCK,
                                elevation = 0.dp, preferSource = true) {}
                            Row(Modifier.fillMaxWidth().motionInputGate(interactive).readerControlContact(chromeContacts),
                                verticalAlignment = Alignment.CenterVertically) {
                                identity()
                                tools()
                            }
                        }
                    } else ReaderHeadingBar(desktop, backdrop, interactive, titleInteraction, toolsInteraction, chromeContacts,
                        modifier = heading, identity = identity, tools = tools)
                }
                ReaderToolPresence(chrome, top = false, modifier = Modifier.align(Alignment.BottomCenter)) { interactive ->
                    val dock = Modifier.windowInsetsPadding(dockInsets.only(WindowInsetsSides.Bottom + readingSides))
                        .widthIn(max = 820.dp).fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = if (compactLandscape) 6.dp else 12.dp)
                    val dockContent: @Composable () -> Unit = {
                        val progress: @Composable () -> Unit = {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                if (lastIndex > 0) {
                                    ReaderSeekBar(pendingSeek ?: readingBlock.toFloat(),
                                        onValueChange = { pendingSeek = it },
                                        onValueChangeFinished = {
                                            val destination = pendingSeek?.roundToInt()?.coerceIn(0, lastIndex)
                                            pendingSeek = null
                                            if (destination != null) goToBlock(destination)
                                        }, modifier = Modifier.weight(1f), label = "章内阅读进度", enabled = interactive,
                                        valueRange = 0f..lastIndex.toFloat(),
                                        valueLabel = { "${it.roundToInt() + 1} / ${lastIndex + 1}" })
                                }
                                if (returnAfterFind != null) {
                                    if (compactLandscape) NovelReaderAction(Icons.AutoMirrored.Rounded.ArrowBack,
                                        "返回查找前", interactive, glyphSize = 16.dp, onClick = ::returnToSearchStart)
                                    else MotionTextButton(onClick = ::returnToSearchStart, enabled = interactive) {
                                        Text("返回查找前")
                                    }
                                }
                            }
                        }
                        val actions: @Composable () -> Unit = {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                                NovelReaderAction(Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                    if (loadingChapterDirection < 0) "正在读取上一卷目录" else "上一章",
                                    interactive && onPrevious != null, emphasized = compactLandscape, busy = loadingChapterDirection < 0) {
                                    onPrevious?.let { leave(it) }
                                }
                                NovelReaderAction(Icons.AutoMirrored.Outlined.MenuBook, "章节目录", interactive,
                                    glyphSize = if (compactLandscape) 18.dp else 21.dp) { leave(onDirectory) }
                                if (canDownload) NovelReaderAction(Icons.Outlined.FileDownload, "下载本章", interactive,
                                    glyphSize = if (compactLandscape) 16.dp else 21.dp, onClick = onDownload)
                                if (onNext != null) {
                                    NovelReaderAction(Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        if (loadingChapterDirection > 0) "正在读取下一卷目录" else "下一章", interactive,
                                        emphasized = compactLandscape, busy = loadingChapterDirection > 0) {
                                        completeChapter()
                                        leave(onNext)
                                    }
                                } else if (onChapterRead != null && atChapterEnd) {
                                    NovelReaderAction(Icons.Outlined.Check,
                                        if (completed) "已请求追踪" else "记录读完", interactive && !completed,
                                        emphasized = compactLandscape, onClick = ::completeChapter)
                                }
                            }
                        }
                        val inputs = Modifier.motionInputGate(interactive).readerControlContact(chromeContacts)
                        if (compactLandscape) {
                            val hasProgress = lastIndex > 0 || returnAfterFind != null
                            val actionCount = 2 + (if (canDownload) 1 else 0) +
                                (if (onNext != null || onChapterRead != null && atChapterEnd) 1 else 0)
                            Row(inputs.fillMaxWidth().pointerInput(Unit) {}.padding(horizontal = 6.dp, vertical = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                if (hasProgress) Box(Modifier.weight(1f)) { progress() }
                                Box(if (hasProgress) Modifier.width(ReaderDockActionSize * actionCount)
                                    else Modifier.fillMaxWidth()) { actions() }
                            }
                        } else ReaderDockGroups(desktop, inputs, progress, actions)
                    }
                    if (compactLandscape) {
                        Box(dock) {
                            LiquidGlassSurface(backdrop, Modifier.matchParentSize().padding(vertical = 7.dp),
                                cornerRadius = 16.dp, role = GlassSurfaceRole.READING_DOCK,
                                elevation = 0.dp, preferSource = true) {}
                            dockContent()
                        }
                    } else LiquidGlassSurface(backdrop, dock, cornerRadius = 28.dp, role = GlassSurfaceRole.READING_DOCK,
                        trackPointer = true, softCard = true, preferSource = true) { dockContent() }
                }
            }
        }
        MotionDialog(visible = inspector != null && !canDock, onDismissRequest = { inspector = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)) {
            ReaderDialogSurface(Modifier.padding(horizontal = 16.dp).widthIn(max = 460.dp).fillMaxWidth(), backdrop) {
                inspectorContent()
            }
        }
        selectedImage?.let { image ->
            Dialog(onDismissRequest = { selectedImage = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                ConfigureReaderDialogWindow(.84f)
                BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF101012))) {
                    val density = LocalDensity.current
                    val preview = with(density) {
                        readerPreviewSize(maxWidth.roundToPx(), maxHeight.roundToPx(), imageLimit.width, imageLimit.height)
                    }
                    val request = rememberNovelIllustrationRequest(image, sourceId, preview)
                    ReaderZoomableImage(request, "章节插图", Modifier.fillMaxSize(), onClick = { selectedImage = null })
                    MotionTextButton(onClick = { selectedImage = null }, modifier = Modifier.align(Alignment.TopEnd)
                        .windowInsetsPadding(headingInsets).padding(12.dp)) { Text("关闭插图", color = Color.White) }
                }
            }
        }
    }
}

private fun LazyListState.novelViewportHeight(): Float =
    (layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset).coerceAtLeast(1).toFloat()

private fun markedNovelText(text: String, query: String, highlight: Color): AnnotatedString =
    buildAnnotatedString {
        append(text)
        if (query.isEmpty()) return@buildAnnotatedString
        val style = SpanStyle(background = highlight)
        var start = text.indexOf(query, ignoreCase = true)
        while (start >= 0) {
            val end = start + query.length
            addStyle(style, start, end)
            start = text.indexOf(query, startIndex = end, ignoreCase = true)
        }
    }

private fun novelMatchPreview(text: String, match: NovelFindMatch, query: String, highlight: SpanStyle): AnnotatedString =
    buildAnnotatedString {
        val start = (match.start - 28).coerceAtLeast(0)
        val end = (start + 102).coerceAtMost(text.length)
        if (start > 0) append('…')
        val markerStart = length + match.start - start
        append(text.substring(start, end))
        addStyle(highlight, markerStart, markerStart + query.length.coerceAtMost(end - match.start))
        if (end < text.length) append('…')
    }

@Composable
private fun NovelFindPanel(
    document: NovelDocument,
    query: String,
    onQuery: (String) -> Unit,
    results: NovelFindResults?,
    focusRequest: Int,
    active: Boolean,
    onJump: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val matchHighlight = SpanStyle(color = colors.onTertiaryContainer, background = colors.tertiaryContainer)
    LaunchedEffect(active, focusRequest) {
        if (active) {
            withFrameNanos { }
            focus.requestFocus()
            if (platformKind == PlatformKind.ANDROID) keyboard?.show()
        }
    }
    Column(Modifier.fillMaxWidth().heightIn(max = 530.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ReaderPanelHeading("章内查找", "关闭章内查找", onClose)
        CatalogueKeywordField(query, onQuery, hint = "查找章内正文", enabled = active,
            modifier = Modifier.focusRequester(focus).onPreviewKeyEvent { event ->
                if (event.key != Key.Enter || !active) return@onPreviewKeyEvent false
                val first = results?.matches?.firstOrNull() ?: return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyUp) onJump(first.index)
                true
            })
        val summary = when {
            query.isBlank() -> "输入关键词，查找本章的文字内容"
            results == null -> "正在查找"
            results.matches.isEmpty() -> "本章没有匹配的段落"
            else -> "匹配到 ${results.matches.size} 段"
        }
        Text(summary, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
        if (results != null && results.matches.isNotEmpty()) {
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                items(results.matches, key = { it.index }) { match ->
                    val text = (document.blocks[match.index] as NovelBlock.Text).text
                    val preview = remember(match, text, results.query, matchHighlight) {
                        novelMatchPreview(text, match, results.query, matchHighlight)
                    }
                    NovelLocationRow(preview, active) { onJump(match.index) }
                }
            }
        }
    }
}

@Composable
private fun NovelBookmarkPanel(
    document: NovelDocument,
    bookmarkedPositions: Set<Int>,
    currentParagraph: Int?,
    onBookmark: ((Int, Boolean) -> Unit)?,
    onJump: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val bookmarks = remember(document, bookmarkedPositions) {
        bookmarkedPositions.sorted().mapNotNull { index ->
            val paragraph = document.blocks.getOrNull(index) as? NovelBlock.Text ?: return@mapNotNull null
            val sample = paragraph.text.trim()
            index to (sample.take(100) + if (sample.length > 100) "…" else "")
        }
    }
    Column(Modifier.fillMaxWidth().heightIn(max = 530.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ReaderPanelHeading("段落书签", "关闭段落书签", onClose)
        if (currentParagraph != null && onBookmark != null) {
            val bookmarked = currentParagraph in bookmarkedPositions
            MotionTextButton(onClick = { onBookmark(currentParagraph, !bookmarked) }) {
                Text(if (bookmarked) "移除当前段落的书签" else "为当前段落加书签")
            }
        }
        if (bookmarks.isEmpty()) Text("本章还没有书签", color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp))
        else LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            items(bookmarks, key = { it.first }) { (index, sample) ->
                NovelLocationRow(AnnotatedString(sample), enabled = true) { onJump(index) }
            }
        }
    }
}

@Composable
private fun NovelLocationRow(text: AnnotatedString, enabled: Boolean, onClick: () -> Unit) {
    Text(text, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium,
        maxLines = 3, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().heightIn(min = ReaderDockActionSize).clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp))
}

@Composable
private fun NovelReadingSettings(
    appearance: NovelReadingAppearance,
    saveFailed: Boolean,
    update: (NovelReadingAppearance) -> Unit,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().heightIn(max = 540.dp).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)) {
        ReaderPanelHeading("阅读设置", "关闭阅读设置", onClose)
        Text("字号", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
        MotionTabs(novelTextSizes.indexOf(appearance.textSize), novelTextSizes.map(Int::toString),
            onSelect = { update(appearance.copy(textSize = novelTextSizes[it])) }, modifier = Modifier.fillMaxWidth(),
            controlHeight = 42.dp)
        Text("行距", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
        MotionTabs(appearance.leading, novelLineSpacings, onSelect = { update(appearance.copy(leading = it)) },
            modifier = Modifier.fillMaxWidth(), controlHeight = 42.dp)
        Text("背景", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
        MotionTabs(novelReadingThemes.indexOf(appearance.theme), listOf("应用", "纸白", "暖色", "夜间"),
            onSelect = { update(appearance.copy(theme = novelReadingThemes[it])) }, modifier = Modifier.fillMaxWidth(),
            controlHeight = 42.dp)
        ReaderToggle("屏幕翻页", appearance.screenPaging, "点左右两侧各翻一屏，点中间显示工具栏。") {
            update(appearance.copy(screenPaging = it))
        }
        if (platformKind == PlatformKind.ANDROID) ReaderToggle("保持常亮", appearance.keepScreenOn) {
            update(appearance.copy(keepScreenOn = it))
        }
        if (saveFailed) Text("阅读设置未能保存", color = colors.error, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun NovelReaderAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    glyphSize: Dp = 21.dp,
    emphasized: Boolean = false,
    busy: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tint = if (emphasized) colors.onSurface else colors.onSurfaceVariant
    MotionIconButton(onClick, modifier = Modifier.size(ReaderDockActionSize), enabled = enabled && !busy, tooltip = label) {
        if (busy) MotionBusyIndicator(Modifier.size(glyphSize).semantics { contentDescription = label }, color = tint, strokeWidth = 2.dp)
        else Icon(icon, label, Modifier.size(glyphSize), tint = tint)
    }
}

@Composable
private fun rememberNovelIllustrationRequest(
    image: NovelBlock.Image,
    sourceId: String,
    preview: IntSize,
    attempt: Int = 0,
): ImageRequest? {
    val context = LocalMangaContext.current
    val motion = LocalMotionEnabled.current
    return remember(context, image, sourceId, preview, attempt, motion) {
        val address = novelMediaUrl(image.url, "")?.toHttpUrlOrNull()
        val model = address?.toString() ?: image.url.takeIf { it.startsWith("file:///") } ?: return@remember null
        val source = sourceId.takeIf { it.isNotBlank() }?.let(::novelRouteId).orEmpty()
        val referrer = if (address != null) novelMediaUrl(image.referer, "")?.toHttpUrlOrNull()?.let {
            if (it.host == address.host && it.port == address.port) {
                val builder = it.newBuilder()
                it.queryParameterNames.forEach { name -> builder.removeAllQueryParameters(name) }
                builder.build().toString()
            } else "https://${it.host}${if (it.port == 443) "" else ":${it.port}"}/"
        } else null
        val headers = referrer?.let { mapOf("Referer" to it) }.orEmpty()
        readerPageRequest(context, Page(0, model, headers = headers, sourceRouteId = source), emptyMap())
            .size(preview.width, preview.height).scale(Scale.FIT).crossfade(if (motion) MangaMotion.Quick else 0).build()
    }
}

@Composable
private fun NovelIllustration(image: NovelBlock.Image, sourceId: String, limit: IntSize, onOpen: () -> Unit) {
    var attempt by remember(image) { mutableIntStateOf(0) }
    var displayReady by remember(image, attempt) { mutableStateOf(false) }
    var failed by remember(image, attempt) { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val preview = with(density) {
            readerPreviewSize(maxWidth.roundToPx(), 560.dp.roundToPx(), limit.width, limit.height)
        }
        val request = rememberNovelIllustrationRequest(image, sourceId, preview, attempt)
        if (request == null) {
            Text("这个插图地址不可用", Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
        } else {
            key(attempt) {
                AsyncImage(request, "章节插图", modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 560.dp),
                    contentScale = ContentScale.Fit, onSuccess = { displayReady = true; failed = false },
                    onError = { displayReady = false; failed = true })
            }
            if (failed) MotionTextButton(onClick = { attempt++ }) { Text("重试插图") }
            else if (displayReady) MotionTextButton(onClick = onOpen, modifier = Modifier.align(Alignment.BottomEnd)) { Text("放大") }
        }
    }
}

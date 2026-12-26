package dev.mangaflow.reader

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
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
import dev.mangaflow.novel.NovelBookBackEffect
import dev.mangaflow.novel.NovelDocument
import dev.mangaflow.novel.novelMediaUrl
import dev.mangaflow.novel.novelRouteId
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.storage.getSharedPreferences
import dev.mangaflow.storage.ReaderTheme
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.AnchoredActionMenu
import dev.mangaflow.ui.CatalogueKeywordField
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.GlassSurfaceRole
import dev.mangaflow.ui.LiquidGlassSurface
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.mangaMetricValueStyle
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalTouchExplorationEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionDialog
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.GlyphMotion
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberDelayedBusy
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
    val lineWidth: Int,
    val serif: Boolean,
    val indent: Boolean,
    val autoHide: Boolean,
)

private val novelLineWidths = listOf(30, 38, 48)
private val novelTextSizes = listOf(15, 18, 21, 25, 30)
private val novelLineSpacings = listOf("紧凑", "常规", "宽松")
private val novelReadingThemes = listOf(null, ReaderTheme.PAPER, ReaderTheme.SEPIA, ReaderTheme.INK)

private fun NovelReadingAppearance.sameTypesetting(other: NovelReadingAppearance) =
    textSize == other.textSize && leading == other.leading && lineWidth == other.lineWidth &&
        serif == other.serif && indent == other.indent

@Composable
private fun novelPaper(theme: ReaderTheme?): Color = when (theme) {
    ReaderTheme.PAPER -> Color(0xFFF9F8F4)
    ReaderTheme.SEPIA -> Color(0xFFEFE6D3)
    ReaderTheme.INK -> Color(0xFF17191D)
    null -> MaterialTheme.colorScheme.surface.copy(alpha = 1f)
}

@Composable
private fun novelInk(theme: ReaderTheme?): Color = when (theme) {
    ReaderTheme.PAPER -> Color(0xFF23252A)
    ReaderTheme.SEPIA -> Color(0xFF3A3026)
    ReaderTheme.INK -> Color(0xFFE2E5EB)
    null -> MaterialTheme.colorScheme.onSurface
}

private enum class NovelInspector { SETTINGS, SEARCH, BOOKMARKS }

private data class NovelFindMatch(val index: Int, val start: Int)

private data class NovelFindResults(val query: String, val matches: List<NovelFindMatch>) {
    fun neighbour(position: Int, backwards: Boolean): NovelFindMatch? {
        if (matches.isEmpty()) return null
        val found = matches.binarySearchBy(position) { it.index }
        val insertion = if (found < 0) -found - 1 else found
        return if (backwards) matches.getOrNull(insertion - 1) ?: matches.last()
            else matches.getOrNull(if (found < 0) insertion else found + 1) ?: matches.first()
    }
}

private data class NovelFindOrigin(
    val readingBlock: Int,
    val visualBlock: Int,
    val visualOffset: Int,
    val viewport: IntSize,
    val appearance: NovelReadingAppearance,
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
    offlineDirectory: Boolean = false,
    onLayerBackChange: ((() -> Unit)?) -> Unit = {},
) {
    val context = LocalMangaContext.current
    val preferences = remember(context) { context.getSharedPreferences("novel-reading-appearance") }
    var appearance by remember(preferences) {
        val textSize = preferences.getInt("text_size", 18).takeIf { it in novelTextSizes } ?: 18
        val theme = ReaderTheme.entries.firstOrNull { it.name == preferences.getString("theme") }
        mutableStateOf(NovelReadingAppearance(textSize, preferences.getInt("leading", 1).coerceIn(0, 2),
            theme, preferences.getBoolean("keep_screen_on"), preferences.getBoolean("screen_paging"),
            preferences.getInt("line_width", 1).coerceIn(novelLineWidths.indices),
            preferences.getBoolean("serif"), preferences.getBoolean("indent"),
            preferences.getBoolean("auto_hide", true)))
    }
    var saveFailed by remember(preferences) { mutableStateOf(false) }
    val updateAppearance: (NovelReadingAppearance) -> Unit = { next ->
        appearance = next
        saveFailed = !runCatching {
            preferences.edit().putInt("text_size", next.textSize).putInt("leading", next.leading)
                .putString("theme", next.theme?.name).putBoolean("keep_screen_on", next.keepScreenOn)
                .putBoolean("screen_paging", next.screenPaging).putInt("line_width", next.lineWidth)
                .putBoolean("serif", next.serif).putBoolean("indent", next.indent)
                .putBoolean("auto_hide", next.autoHide).commit()
        }.getOrDefault(false)
    }
    // The workspace supplies the book/chapter key. Keep the potentially large document out of
    // Compose's compound-key hashing while still resetting when a new body replaces it.
    val documentKey = remember(document) { Any() }
    key(documentKey) {
        NovelChapterReadingSurface(bookTitle, chapterTitle, document, position, appearance, saveFailed,
            updateAppearance, onPosition, onBack, onDirectory, onPrevious, onNext, onDownload,
            bookmarkedPositions, onBookmark, findRequest, canDownload, sourceId, onChapterRead, loadingChapterDirection,
            offlineDirectory, onLayerBackChange)
    }
}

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
    offlineDirectory: Boolean,
    onLayerBackChange: ((() -> Unit)?) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val paper = novelPaper(appearance.theme)
    val ink = novelInk(appearance.theme)
    val lineHeight = appearance.textSize * (1.6f + appearance.leading * .23f)
    val baseStyle = MaterialTheme.typography.bodyLarge
    val textStyle = baseStyle.copy(fontSize = appearance.textSize.sp, lineHeight = lineHeight.sp,
        fontFamily = if (appearance.serif) FontFamily.Serif else baseStyle.fontFamily)
    val paragraphStyle = if (appearance.indent) textStyle.copy(
        textIndent = TextIndent(firstLine = (appearance.textSize * 2).sp)) else textStyle
    val touchExploration = LocalTouchExplorationEnabled.current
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
    val atChapterStart by remember(list) { derivedStateOf { !list.canScrollBackward } }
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
    val turning = loadingChapterDirection != 0
    val scope = rememberCoroutineScope()
    val reportPosition by rememberUpdatedState(onPosition)
    val screenPaging by rememberUpdatedState(appearance.screenPaging)
    val edgePagingMotion by rememberUpdatedState(LocalMotionEnabled.current)
    var lastReported by remember(list) { mutableIntStateOf(-1) }
    var readingBlock by remember(list) { mutableIntStateOf(entryBlock) }
    var scrollRevision by remember(list) { mutableIntStateOf(0) }
    var railInput by remember(list) { mutableStateOf<NovelRailInput?>(null) }
    var controlsVisible by remember { mutableStateOf(true) }
    LaunchedEffect(touchExploration, turning) { if (touchExploration || turning) controlsVisible = true }
    var toolsExpanded by remember { mutableStateOf(false) }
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
    val dismissLayer: () -> Unit = {
        when {
            selectedImage != null -> selectedImage = null
            toolsExpanded -> toolsExpanded = false
            else -> inspector = null
        }
    }
    NovelBookBackEffect(toolsExpanded || selectedImage != null || inspector != null, onLayerBackChange, dismissLayer)
    var pendingSeek by remember { mutableStateOf<Float?>(null) }
    val seekInteraction = remember { MutableInteractionSource() }
    val previewBlock by remember { derivedStateOf { pendingSeek?.roundToInt()?.coerceIn(0, lastIndex) } }
    LaunchedEffect(seekInteraction) {
        seekInteraction.interactions.collectLatest { event ->
            if (event is DragInteraction.Cancel) pendingSeek = null
        }
    }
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
    val currentParagraph = remember(textPositions, readingBlock) {
        val index = textPositions.binarySearch(readingBlock)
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
            list.layoutInfo.viewportSize, appearance)
    }
    fun showInspector(next: NovelInspector) {
        if (next == NovelInspector.SEARCH && inspector != NovelInspector.SEARCH && returnAfterFind == null) {
            // Opening the desktop inspector or software keyboard can reflow the reader.
            findStart = findOrigin()
        }
        toolsExpanded = false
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
    val currentFind = found?.takeIf { it.query == needle && needle.isNotEmpty() }
    fun visitMatch(backwards: Boolean) {
        val match = currentFind?.neighbour(readingBlock, backwards) ?: return
        controlsVisible = true
        jumpTo(match.index, fromSearch = true)
    }
    fun returnToSearchStart() {
        val origin = returnAfterFind ?: return
        inspector = null
        pendingFindReturn = NovelFindReturn(origin, ++scrollRevision)
    }
    fun restoreFindOrigin(origin: NovelFindOrigin) {
        val sameMetrics = origin.viewport == list.layoutInfo.viewportSize &&
            origin.appearance.sameTypesetting(appearance)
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
        if (!next.sameTypesetting(appearance)) {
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
    LaunchedEffect(list) {
        var measured = false
        snapshotFlow { list.layoutInfo.viewportSize }.collectLatest { size ->
            if (size.width == 0 || size.height == 0) return@collectLatest
            if (!measured) {
                measured = true
                return@collectLatest
            }
            // A jump near the end can backfill several earlier paragraphs. A shorter
            // window may then hide the requested paragraph while retaining the first one.
            val revision = scrollRevision
            withFrameNanos { }
            if (revision == scrollRevision && !list.isScrollInProgress && railInput == null &&
                pendingSeek == null && pendingFindReturn == null && readingBlock in document.blocks.indices &&
                !isBlockVisible(readingBlock)) {
                list.requestScrollToItem(readingBlock)
            }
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
            NovelInspector.SETTINGS -> NovelReadingSettings(appearance, saveFailed,
                sample = currentParagraph?.let { (document.blocks[it] as? NovelBlock.Text)?.text } ?: chapterTitle,
                update = ::applyAppearance, onClose = { inspector = null })
            NovelInspector.SEARCH -> NovelFindPanel(document, findQuery, { findQuery = it }, found?.takeIf { it.query == needle }, findFocusRequest,
                active = inspector == NovelInspector.SEARCH, position = readingBlock,
                onJump = { jumpTo(it, fromSearch = true) }, onClose = { inspector = null })
            NovelInspector.BOOKMARKS -> NovelBookmarkPanel(document, bookmarkedPositions, currentParagraph, onBookmark,
                onJump = { jumpTo(it, fromSearch = false) }, onClose = { inspector = null })
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(paper).onPreviewKeyEvent { event ->
        if (keyboardReading && event.key == Key.F3 && !event.isCtrlPressed && !event.isAltPressed &&
            !event.isMetaPressed && selectedImage == null && pendingSeek == null && pendingFindReturn == null &&
            (inspector == null || inspector == NovelInspector.SEARCH) && !currentFind?.matches.isNullOrEmpty()) {
            if (event.type == KeyEventType.KeyUp) visitMatch(event.isShiftPressed)
            true
        } else if (desktop && event.key == Key.Escape && (turning || inspector != null) && selectedImage == null) {
            if (event.type == KeyEventType.KeyUp) {
                if (turning) onBack() else dismissLayer()
            }
            true
        } else false
    }) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val windowWidth = maxWidth
        val inspectorWidth = (368.dp * scale).coerceAtMost(480.dp)
        val canDock = desktop && maxWidth >= inspectorWidth + 560.dp * scale
        val compactLandscape = maxWidth >= 640.dp && maxWidth > maxHeight * 1.15f && maxHeight < 480.dp
        val spreadChrome = (desktop || compactLandscape) && maxWidth >= 420.dp
        val compactTools = maxWidth < 224.dp + 118.dp * scale
        val tiny = maxWidth < 248.dp
        LaunchedEffect(compactTools, controlsVisible) {
            if (!compactTools || !controlsVisible) toolsExpanded = false
        }
        val density = LocalDensity.current
        val overlap by rememberUpdatedState(with(density) { lineHeight.sp.toPx() })
        val headingInsets = readerStatusInsets().union(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        val dockInsets = readerNavigationInsets().union(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
        var headingHeight by remember { mutableIntStateOf(0) }
        var dockHeight by remember { mutableIntStateOf(0) }
        fun pageStep(): Float {
            // The list extends *under* both glass bars. Advancing by the whole viewport
            // would skip the obscured lines, especially in landscape and at large font sizes.
            val top = if (controlsVisible) headingHeight else headingInsets.getTop(density)
            val bottom = if (controlsVisible) dockHeight else dockInsets.getBottom(density)
            val clear = (list.novelViewportHeight() - top - bottom).coerceAtLeast(1f)
            return clear - overlap.coerceIn(clear * .1f, clear * .45f)
        }
        ReaderWorkspace(canDock, inspector != null, inspectorWidth, panel = inspectorContent) { inspectorMounted ->
            LaunchedEffect(inspectorMounted, inspector, pendingFindReturn) {
                val request = pendingFindReturn ?: return@LaunchedEffect
                if (inspectorMounted || inspector != null) return@LaunchedEffect
                // Wait until the reader regains the space occupied by the desktop inspector.
                withFrameNanos { }
                if (pendingFindReturn == request) {
                    pendingFindReturn = null
                    if (scrollRevision == request.revision) restoreFindOrigin(request.origin)
                }
            }
            val edgeReveal = if (desktop && !touchExploration && inspector == null)
                Modifier.readerMouseEdgeReveal(1120.dp, 820.dp) { controlsVisible = true } else Modifier
            val margin = if (desktop) lerp(paper, ink, .035f) else paper
            Box(Modifier.fillMaxSize().background(margin)) {
                Box(Modifier.fillMaxSize().then(edgeReveal).mangaHazeSource(backdrop)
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
                            Key.DirectionLeft, Key.PageUp -> -pageStep()
                            Key.DirectionRight, Key.PageDown, Key.Spacebar -> pageStep()
                            Key.MoveHome -> { goToBlock(0); return@onPreviewKeyEvent true }
                            Key.MoveEnd -> { goToBlock(lastIndex); return@onPreviewKeyEvent true }
                            Key.Enter -> {
                                if (!touchExploration && inspector == null) controlsVisible = !controlsVisible
                                return@onPreviewKeyEvent true
                            }
                            else -> return@onPreviewKeyEvent false
                        }
                        moveByUser(step, animated = false)
                        true
                    }.focusable(enabled = keyboardReading)
                    .pointerInput(list, touchExploration, inspector, density, headingInsets, dockInsets) {
                        detectTapGestures { tap ->
                            if (touchExploration || inspector != null) return@detectTapGestures
                            val direction = when {
                                !screenPaging -> 0
                                tap.x < size.width * .3f -> -1
                                tap.x > size.width * .7f -> 1
                                else -> 0
                            }
                            if (direction == 0) controlsVisible = !controlsVisible
                            else moveByUser(direction * pageStep(), animated = edgePagingMotion)
                        }
                    },
                    contentAlignment = Alignment.TopCenter) {
                    val bodyWidth = if (inspectorMounted) windowWidth - inspectorWidth else windowWidth
                    val basePadding = when {
                        bodyWidth < 354.dp * scale -> 18.dp
                        desktop && bodyWidth >= 610.dp -> 38.dp
                        compactLandscape -> 28.dp
                        else -> 24.dp
                    }
                    val widthFactor = novelLineWidths[appearance.lineWidth]
                    // On phones even the narrowest desktop measure can exceed the viewport.
                    val sidePadding = (basePadding + 8.dp * (1 - appearance.lineWidth)).coerceAtLeast(14.dp)
                    val textWidth = (appearance.textSize * widthFactor).dp * scale + sidePadding * 2
                    val safeTop = headingInsets.asPaddingValues().calculateTopPadding()
                    val safeBottom = dockInsets.asPaddingValues().calculateBottomPadding()
                    val hideOnScroll = appearance.autoHide && !touchExploration && inspector == null && selectedImage == null
                    LazyColumn(
                        modifier = Modifier.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                            .widthIn(max = textWidth).fillMaxSize().background(paper)
                            .readerArtworkGesture(hideOnScroll) { if (pendingSeek == null) controlsVisible = false }
                            .nestedScroll(nativeScroll),
                        state = list,
                        contentPadding = PaddingValues(start = sidePadding, end = sidePadding,
                            top = safeTop + if (compactLandscape) 72.dp else 84.dp,
                            bottom = safeBottom + if (desktop && bodyWidth >= 680.dp * scale) 84.dp else 124.dp),
                        verticalArrangement = Arrangement.spacedBy((8 + appearance.leading * 4).dp),
                    ) {
                        itemsIndexed(document.blocks, key = { index, _ -> index }) { index, block ->
                            // Keep every scroll, find and bookmark index tied to its original document block.
                            Column(Modifier.fillMaxWidth()) {
                                val titleInText = index == 0 && chapterTitle.isNotBlank() && block is NovelBlock.Text &&
                                    block.text.trim() == chapterTitle.trim()
                                if (index == 0 && !titleInText) {
                                    NovelChapterHeading(chapterTitle, ink, compactLandscape)
                                }
                                when (block) {
                                    is NovelBlock.Text -> Box(Modifier.fillMaxWidth()) {
                                        val style = when {
                                            titleInText -> MaterialTheme.typography.headlineSmall.copy(
                                                fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold)
                                            block.text.firstOrNull()?.isWhitespace() == true -> textStyle
                                            else -> paragraphStyle
                                        }
                                        if (needle.isEmpty()) {
                                            Text(block.text, color = ink, style = style, modifier = Modifier.fillMaxWidth())
                                        } else {
                                            val body = remember(block, needle, highlight) { markedNovelText(block.text, needle, highlight) }
                                            Text(body, color = ink, style = style, modifier = Modifier.fillMaxWidth())
                                        }
                                        if (index in bookmarkedPositions) Icon(Icons.Filled.Bookmark, "已加书签",
                                            Modifier.align(Alignment.TopEnd).offset(x = 14.dp, y = 5.dp).size(13.dp),
                                            tint = ink.copy(alpha = .72f))
                                    }
                                    is NovelBlock.Image -> NovelIllustration(block, sourceId, imageLimit, ink,
                                        onOpen = { selectedImage = block })
                                }
                                if (index == lastIndex) NovelChapterEnd(
                                    ink, offlineDirectory, loadingChapterDirection != 0, onDirectory = { leave(onDirectory) },
                                    onNext = if (onNext == null) null else ({ completeChapter(); leave(onNext) }),
                                    onRecord = if (onChapterRead != null && onNext == null && !completed && atChapterEnd)
                                        ::completeChapter else null,
                                )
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
                    ReaderHeadingBar(spreadChrome, backdrop, interactive, titleInteraction, toolsInteraction, chromeContacts,
                        modifier = Modifier.onSizeChanged { headingHeight = it.height }
                            .windowInsetsPadding(headingInsets).widthIn(max = 1120.dp).fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        identity = {
                            NovelReaderAction(Icons.AutoMirrored.Rounded.ArrowBack,
                                if (turning) "取消切章" else if (inspector != null) "关闭阅读面板" else "返回", interactive) {
                                when {
                                    turning -> onBack()
                                    inspector != null -> dismissLayer()
                                    else -> leave(onBack)
                                }
                            }
                            Column(Modifier.weight(1f, fill = !desktop).padding(end = 8.dp)) {
                                Text(if (atChapterStart && !compactTools) bookTitle else chapterTitle,
                                    color = colors.onSurface, fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val runningTitle = when {
                                    loadingChapterDirection < 0 -> "读取上一章 · 返回取消"
                                    loadingChapterDirection > 0 -> "读取下一章 · 返回取消"
                                    atChapterStart && document.blocks.isNotEmpty() -> "全章 ${document.blocks.size} 段"
                                    atChapterStart && !compactTools -> chapterTitle
                                    else -> bookTitle
                                }
                                Text(if (offlineDirectory && !turning) "离线目录 · $runningTitle" else runningTitle,
                                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }, tools = {
                            if (!compactTools) NovelReaderAction(Icons.Outlined.Search, "查找章内正文", interactive && textPositions.isNotEmpty(),
                                active = inspector == NovelInspector.SEARCH) {
                                toggleInspector(NovelInspector.SEARCH)
                            }
                            if (!tiny && onBookmark != null) NovelReaderAction(
                                if (currentParagraph != null && currentParagraph in bookmarkedPositions) Icons.Filled.Bookmark
                                else Icons.Outlined.BookmarkBorder,
                                "段落书签", interactive && textPositions.isNotEmpty(),
                                active = inspector == NovelInspector.BOOKMARKS ||
                                    (currentParagraph != null && currentParagraph in bookmarkedPositions)
                            ) { toggleInspector(NovelInspector.BOOKMARKS) }
                            if (compactTools) {
                                Box(Modifier.semantics { stateDescription = if (toolsExpanded) "已展开" else "已收起" }) {
                                    NovelReaderAction(Icons.Outlined.MoreHoriz, "阅读工具", interactive, active = toolsExpanded) {
                                        toolsExpanded = !toolsExpanded
                                    }
                                    AnchoredActionMenu(toolsExpanded && interactive, buildList {
                                        add(ActionMenuEntry("查找章内正文", enabled = textPositions.isNotEmpty(), icon = Icons.Outlined.Search) {
                                            showInspector(NovelInspector.SEARCH)
                                        })
                                        if (tiny && onBookmark != null) add(ActionMenuEntry("段落书签",
                                            enabled = textPositions.isNotEmpty(), icon = Icons.Outlined.BookmarkBorder) {
                                            showInspector(NovelInspector.BOOKMARKS)
                                        })
                                        add(ActionMenuEntry("阅读设置", icon = Icons.Rounded.Tune) { showInspector(NovelInspector.SETTINGS) })
                                        if (tiny && canDownload) add(ActionMenuEntry("下载本章", icon = Icons.Outlined.FileDownload, onClick = onDownload))
                                    }, onDismiss = { toolsExpanded = false }, backdrop = backdrop)
                                }
                            } else NovelReaderAction(Icons.Rounded.Tune, "阅读设置", interactive,
                                active = inspector == NovelInspector.SETTINGS) { toggleInspector(NovelInspector.SETTINGS) }
                        })
                }
                ReaderToolPresence(chrome, top = false, modifier = Modifier.align(Alignment.BottomCenter)) { interactive ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        previewBlock?.let { index ->
                            document.blocks.getOrNull(index)?.let { block ->
                                NovelSeekPreview(index, block, index in bookmarkedPositions)
                            }
                        }
                        LiquidGlassSurface(backdrop, Modifier.onSizeChanged { dockHeight = it.height }
                            .windowInsetsPadding(dockInsets).widthIn(max = 820.dp)
                            .fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                            cornerRadius = 28.dp, role = GlassSurfaceRole.READING_DOCK, trackPointer = true,
                            softCard = true, preferSource = true) {
                            ReaderDockGroups(spreadChrome, Modifier.motionInputGate(interactive).readerControlContact(chromeContacts),
                                progress = {
                                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                                        val cycleMatches = returnAfterFind != null && (currentFind?.matches?.size ?: 0) > 1 &&
                                            maxWidth >= 272.dp * scale
                                        // Keep a usable scrub target between the counter and the match buttons.
                                        val showPosition = document.blocks.isNotEmpty() &&
                                            (lastIndex == 0 || maxWidth >= (if (cycleMatches) 380.dp else 184.dp) * scale)
                                        val showReturnLabel = maxWidth >= (if (cycleMatches) 472.dp else 368.dp) * scale
                                        val counterWidth = maxWidth * .36f
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            if (showPosition) {
                                                // The seek bubble previews a destination. This counter stays at the saved position.
                                                Text("${readingBlock + 1} / ${lastIndex + 1}",
                                                    Modifier.widthIn(max = counterWidth).padding(horizontal = 6.dp)
                                                        .semantics { contentDescription = "第 ${readingBlock + 1} 段，共 ${lastIndex + 1} 段" },
                                                    style = mangaMetricValueStyle(), color = colors.onSurfaceVariant,
                                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            if (lastIndex > 0) {
                                                ReaderSeekBar(pendingSeek ?: readingBlock.toFloat(),
                                                    onValueChange = { pendingSeek = it },
                                                    onValueChangeFinished = {
                                                        val destination = pendingSeek?.roundToInt()?.coerceIn(0, lastIndex)
                                                        pendingSeek = null
                                                        if (destination != null) goToBlock(destination)
                                                    }, modifier = Modifier.weight(1f), label = "章内阅读进度", enabled = interactive,
                                                    valueRange = 0f..lastIndex.toFloat(), paragraphCount = document.blocks.size,
                                                    interactions = seekInteraction,
                                                    valueLabel = { "${it.roundToInt() + 1} / ${lastIndex + 1}" })
                                            }
                                            if (cycleMatches) {
                                                val canCycle = interactive && pendingSeek == null && pendingFindReturn == null && inspector == null
                                                NovelReaderAction(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "上一处匹配", canCycle) {
                                                    visitMatch(true)
                                                }
                                                NovelReaderAction(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "下一处匹配", canCycle) {
                                                    visitMatch(false)
                                                }
                                            }
                                            if (returnAfterFind != null) {
                                                val canReturn = interactive && pendingSeek == null && pendingFindReturn == null && inspector == null
                                                if (showReturnLabel) MotionTextButton(onClick = ::returnToSearchStart, enabled = canReturn) {
                                                    Text("返回查找前", maxLines = 1)
                                                } else NovelReaderAction(Icons.Outlined.Undo, "返回查找前", canReturn,
                                                    onClick = ::returnToSearchStart)
                                            }
                                        }
                                    }
                                }, actions = {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                                        NovelReaderAction(Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                            if (loadingChapterDirection < 0) "正在读取上一章"
                                            else if (offlineDirectory) "上一个离线章节" else "上一章",
                                            interactive && !turning && onPrevious != null, busy = loadingChapterDirection < 0) {
                                            onPrevious?.let { leave(it) }
                                        }
                                        NovelReaderAction(Icons.AutoMirrored.Outlined.MenuBook, "章节目录", interactive) { leave(onDirectory) }
                                        if (!tiny && canDownload) NovelReaderAction(Icons.Outlined.FileDownload, "下载本章", interactive, onClick = onDownload)
                                        if (onNext != null || turning) {
                                            NovelReaderAction(Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                                if (loadingChapterDirection > 0) "正在读取下一章"
                                                else if (offlineDirectory) "下一个离线章节" else "下一章",
                                                interactive && !turning && onNext != null, busy = loadingChapterDirection > 0) {
                                                onNext?.let { completeChapter(); leave(it) }
                                            }
                                        } else if (onChapterRead != null && atChapterEnd) {
                                            NovelReaderAction(Icons.Outlined.Check,
                                                if (completed) "已请求追踪" else "记录读完",
                                                interactive && !completed, onClick = ::completeChapter)
                                        }
                                    }
                                })
                        }
                    }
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

@Composable
private fun NovelChapterHeading(title: String, ink: Color, compact: Boolean) {
    if (title.isBlank()) return
    Column(Modifier.fillMaxWidth().padding(top = if (compact) 4.dp else 16.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(title, Modifier.semantics { heading() }, color = ink, fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.SemiBold, fontSize = if (compact) 22.sp else 28.sp,
            lineHeight = if (compact) 30.sp else 38.sp)
        Spacer(Modifier.width(38.dp).height(2.dp).background(ink.copy(alpha = .52f), RoundedCornerShape(1.dp)))
    }
}

@Composable
private fun NovelChapterEnd(
    ink: Color, offline: Boolean, busy: Boolean, onDirectory: () -> Unit,
    onNext: (() -> Unit)?, onRecord: (() -> Unit)?,
) {
    Column(Modifier.fillMaxWidth().padding(top = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Spacer(Modifier.fillMaxWidth().height(1.dp).background(ink.copy(alpha = .14f)))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = maxWidth < 272.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                if (compact) MotionIconButton(onDirectory, Modifier.size(48.dp), tooltip = "章节目录") {
                    Icon(Icons.AutoMirrored.Outlined.MenuBook, "章节目录", Modifier.size(20.dp), tint = ink)
                } else MotionTextButton(onClick = onDirectory, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(18.dp), tint = ink)
                    Text("目录", Modifier.padding(start = 6.dp), color = ink, maxLines = 1)
                }
                val action = onNext ?: onRecord
                if (action != null) MotionButton(onClick = action, enabled = !busy,
                    modifier = Modifier.weight(1f, fill = false).heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = if (compact) 10.dp else 16.dp, vertical = 8.dp)) {
                    val label = when {
                        busy -> "读取中"
                        onNext == null -> "记录读完"
                        offline -> "下一章 · 离线"
                        else -> "下一章"
                    }
                    Text(if (compact && offline && !busy && onNext != null) "下一章" else label,
                        Modifier.weight(1f, fill = false).semantics { contentDescription = label },
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (onNext != null && !compact) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(20.dp))
                } else Text("本章完", color = ink.copy(alpha = .72f), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun NovelSeekPreview(index: Int, block: NovelBlock, bookmarked: Boolean) {
    val colors = MaterialTheme.colorScheme
    val excerpt = remember(block) {
        when (block) {
            is NovelBlock.Image -> "章节插图"
            is NovelBlock.Text -> block.text.take(112).trim()
        }
    }
    Column(Modifier.widthIn(max = 460.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
        .background(colors.surface.copy(alpha = 1f), RoundedCornerShape(16.dp))
        .border(1.dp, colors.outlineVariant, RoundedCornerShape(16.dp)).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(if (bookmarked) "第 ${index + 1} 段 · 已加书签" else "第 ${index + 1} 段",
            style = MaterialTheme.typography.labelMedium, color = colors.primary)
        Text(excerpt, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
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
    position: Int,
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
        val finding = rememberDelayedBusy(query.isNotBlank() && results == null)
        val matchNumber = remember(results, position) {
            results?.matches?.binarySearchBy(position) { it.index }?.takeIf { it >= 0 }?.plus(1)
        }
        val summary = when {
            query.isBlank() -> "输入关键词，查找本章的文字内容"
            results == null -> if (finding) "正在查找" else ""
            results.matches.isEmpty() -> "本章没有匹配的段落"
            matchNumber != null -> "当前第 $matchNumber 处 · 共 ${results.matches.size} 段"
            else -> "匹配到 ${results.matches.size} 段"
        }
        val matches = results?.matches.orEmpty()
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(summary, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp, vertical = 4.dp))
            if (results != null && matches.isNotEmpty()) {
                NovelReaderAction(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "上一处匹配", active) {
                    results.neighbour(position, true)?.let { onJump(it.index) }
                }
                NovelReaderAction(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "下一处匹配", active) {
                    results.neighbour(position, false)?.let { onJump(it.index) }
                }
            }
        }
        if (results != null && results.matches.isNotEmpty()) {
            val list = rememberLazyListState()
            LaunchedEffect(results.query) {
                list.scrollToItem((matchNumber ?: 1) - 1)
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), state = list,
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(results.matches, key = { it.index }) { match ->
                    val text = (document.blocks[match.index] as NovelBlock.Text).text
                    val preview = remember(match, text, results.query, matchHighlight) {
                        novelMatchPreview(text, match, results.query, matchHighlight)
                    }
                    NovelLocationRow(match.index, preview, active, current = position == match.index) { onJump(match.index) }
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
        ReaderPanelHeading(if (bookmarks.isEmpty()) "段落书签" else "段落书签 · ${bookmarks.size}", "关闭段落书签", onClose)
        if (currentParagraph != null && onBookmark != null) {
            val bookmarked = currentParagraph in bookmarkedPositions
            MotionButton(onClick = { onBookmark(currentParagraph, !bookmarked) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.primaryContainer,
                    contentColor = colors.onPrimaryContainer),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
                Icon(if (bookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                    null, Modifier.size(18.dp))
                Text((if (bookmarked) "移除书签" else "添加书签") + " · 第 ${currentParagraph + 1} 段",
                    Modifier.padding(start = 6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (bookmarks.isEmpty()) Text("本章还没有书签", color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp))
        else LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(bookmarks, key = { it.first }) { (index, sample) ->
                NovelLocationRow(index, AnnotatedString(sample), enabled = true, current = index == currentParagraph) {
                    onJump(index)
                }
            }
        }
    }
}

@Composable
private fun NovelLocationRow(index: Int, text: AnnotatedString, enabled: Boolean, current: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Column(Modifier.fillMaxWidth().heightIn(min = ReaderDockActionSize).clip(RoundedCornerShape(10.dp))
        .background(if (current) colors.primary.copy(alpha = .095f) else colors.onSurface.copy(alpha = .035f))
        .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
        .motionPress(interaction, enabled = enabled, pressedScale = .99f)
        .padding(horizontal = 12.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(if (current) "第 ${index + 1} 段 · 当前" else "第 ${index + 1} 段",
            color = if (current) colors.primary else colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        Text(text, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium,
            maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun NovelReadingSettings(
    appearance: NovelReadingAppearance,
    saveFailed: Boolean,
    sample: String,
    update: (NovelReadingAppearance) -> Unit,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var page by remember { mutableIntStateOf(0) }
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    Column(Modifier.fillMaxWidth().heightIn(max = 680.dp).padding(horizontal = 16.dp, vertical = 8.dp)) {
        ReaderPanelHeading("阅读设置", "关闭阅读设置", onClose)
        MotionTabs(page, listOf("排版", "纸张与操作"), onSelect = { page = it }, modifier = Modifier.fillMaxWidth(),
            controlHeight = 42.dp * scale, foreground = colors.onSurface, muted = colors.onSurfaceVariant,
            selectedFontWeight = FontWeight.SemiBold, treatment = MotionTabTreatment.Underline)
        if (saveFailed) Text("阅读设置未能保存", Modifier.padding(vertical = 4.dp),
            color = colors.error, style = MaterialTheme.typography.bodySmall)
        key(page) {
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())
                .padding(top = 14.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                // Preview only the current paragraph. No duplicate text layout of the whole chapter.
                val shape = RoundedCornerShape(14.dp)
                Box(Modifier.fillMaxWidth().background(novelPaper(appearance.theme), shape)
                    .border(1.dp, colors.outlineVariant, shape).padding(14.dp)) {
                    Text(sample.take(180).trim(), color = novelInk(appearance.theme),
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontFamily = if (appearance.serif) FontFamily.Serif else MaterialTheme.typography.bodyLarge.fontFamily,
                            fontSize = appearance.textSize.sp,
                            lineHeight = (appearance.textSize * (1.6f + appearance.leading * .23f)).sp,
                            textIndent = TextIndent(firstLine = if (appearance.indent) (appearance.textSize * 2).sp else 0.sp)),
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (page == 0) {
                    NovelTypeChoice("字号", novelTextSizes.indexOf(appearance.textSize), novelTextSizes.map(Int::toString)) {
                        update(appearance.copy(textSize = novelTextSizes[it]))
                    }
                    NovelTypeChoice("字体", if (appearance.serif) 1 else 0, listOf("默认", "衬线")) {
                        update(appearance.copy(serif = it == 1))
                    }
                    NovelTypeChoice("行距", appearance.leading, novelLineSpacings) {
                        update(appearance.copy(leading = it))
                    }
                    NovelTypeChoice("正文宽度", appearance.lineWidth, listOf("窄", "适中", "宽")) {
                        update(appearance.copy(lineWidth = it))
                    }
                    ReaderToggle("首行缩进", appearance.indent, "为没有前导空格的段落缩进两字。") {
                        update(appearance.copy(indent = it))
                    }
                } else {
                    NovelPaperSwatches(appearance.theme) { update(appearance.copy(theme = it)) }
                    ReaderToggle("滚动时隐藏工具栏", appearance.autoHide,
                        if (platformKind == PlatformKind.DESKTOP) "移动到窗口上沿或下沿可重新显示。"
                        else "轻点正文中间可重新显示。") { update(appearance.copy(autoHide = it)) }
                    ReaderToggle("屏幕翻页", appearance.screenPaging, "点左右两侧各翻一屏，点中间显示工具栏。") {
                        update(appearance.copy(screenPaging = it))
                    }
                    if (platformKind == PlatformKind.ANDROID) ReaderToggle("保持常亮", appearance.keepScreenOn) {
                        update(appearance.copy(keepScreenOn = it))
                    }
                }
            }
        }
    }
}

@Composable
private fun NovelTypeChoice(label: String, selection: Int, options: List<String>, choose: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
        MotionTabs(selection, options, onSelect = choose, modifier = Modifier.fillMaxWidth(),
            foreground = colors.onSurface, muted = colors.onSurfaceVariant, track = colors.onSurface.copy(alpha = .045f),
            indicator = colors.primary.copy(alpha = .13f), treatment = MotionTabTreatment.Soft,
            selectedFontWeight = FontWeight.SemiBold, fullWidthIndicator = true, role = Role.RadioButton,
            controlHeight = 44.dp * LocalDensity.current.fontScale.coerceAtLeast(1f))
    }
}

@Composable
private fun NovelPaperSwatches(theme: ReaderTheme?, choose: (ReaderTheme?) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val labels = listOf("应用", "纸白", "暖色", "夜间")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        novelReadingThemes.forEachIndexed { index, candidate ->
            val chosen = theme == candidate
            val interaction = remember { MutableInteractionSource() }
            val shape = RoundedCornerShape(13.dp)
            Column(Modifier.weight(1f).clip(shape)
                .clickable(interaction, indication = null, role = Role.RadioButton, onClick = { choose(candidate) })
                .semantics { selected = chosen }.motionPress(interaction),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.fillMaxWidth().heightIn(min = 50.dp).background(novelPaper(candidate), shape)
                    .border(if (chosen) 2.dp else 1.dp, if (chosen) colors.primary else colors.outlineVariant, shape),
                    contentAlignment = Alignment.Center) {
                    if (chosen) Icon(Icons.Outlined.Check, null, Modifier.size(20.dp), tint = novelInk(candidate))
                    else Text("文", fontFamily = FontFamily.Serif, fontSize = 19.sp, color = novelInk(candidate))
                }
                Text(labels[index], color = if (chosen) colors.primary else colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun NovelReaderAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    busy: Boolean = false,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tint = if (active) colors.primary else colors.onSurfaceVariant
    val glyph = when (icon) {
        Icons.AutoMirrored.Rounded.ArrowBack, Icons.AutoMirrored.Rounded.KeyboardArrowLeft, Icons.Outlined.Undo -> GlyphMotion.Back
        Icons.AutoMirrored.Rounded.KeyboardArrowRight -> GlyphMotion.Forward
        Icons.Outlined.Search -> GlyphMotion.Search
        Icons.Rounded.Tune -> GlyphMotion.Filter
        Icons.AutoMirrored.Outlined.MenuBook -> GlyphMotion.Bookmark
        Icons.Outlined.FileDownload -> GlyphMotion.Download
        else -> GlyphMotion.Lift
    }
    MotionIconButton(onClick, modifier = Modifier.size(ReaderDockActionSize).then(if (active)
        Modifier.background(colors.primary.copy(alpha = .12f), RoundedCornerShape(50)) else Modifier), enabled = enabled && !busy,
        tooltip = label, glyphMotion = glyph) {
        if (busy) MotionBusyIndicator(Modifier.size(21.dp).semantics { contentDescription = label }, color = tint, strokeWidth = 2.dp)
        else Icon(icon, label, Modifier.size(21.dp), tint = tint)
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
private fun NovelIllustration(image: NovelBlock.Image, sourceId: String, limit: IntSize, ink: Color, onOpen: () -> Unit) {
    var attempt by remember(image) { mutableIntStateOf(0) }
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val preview = with(density) {
            readerPreviewSize(maxWidth.roundToPx(), 560.dp.roundToPx(), limit.width, limit.height)
        }
        val request = rememberNovelIllustrationRequest(image, sourceId, preview, attempt)
        if (request == null) {
            Text("这个插图地址不可用", Modifier.padding(12.dp), color = ink, style = MaterialTheme.typography.bodySmall)
        } else {
            val reservedHeight = (maxWidth * .94f).coerceIn(154.dp, 360.dp)
            key(request, attempt) {
                var displayReady by remember { mutableStateOf(false) }
                var failed by remember { mutableStateOf(false) }
                val busy = rememberDelayedBusy(!displayReady && !failed)
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        val size = if (displayReady || failed) Modifier.heightIn(min = 96.dp, max = 560.dp)
                            else Modifier.height(reservedHeight)
                        AsyncImage(request, "章节插图", modifier = Modifier.fillMaxWidth().then(size),
                            contentScale = ContentScale.Fit, onSuccess = { displayReady = true; failed = false },
                            onError = { displayReady = false; failed = true })
                        if (busy) MotionBusyIndicator(Modifier.size(22.dp).semantics { contentDescription = "正在载入插图" },
                            color = ink, strokeWidth = 2.dp)
                        if (failed) MotionTextButton(onClick = { attempt++ }) { Text("插图读取失败 · 重试", color = ink) }
                    }
                    // Keep the image unobscured and its outer thirds available for tap-to-page.
                    if (displayReady) MotionTextButton(onClick = onOpen) {
                        Text("放大插图", color = ink, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

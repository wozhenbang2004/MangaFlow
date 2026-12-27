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
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.structuralEqualityPolicy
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
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Scale
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.data.Page
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.experience.readerPageRequest
import dev.mangaflow.experience.readerPreviewSize
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.MangaApplicationServices
import dev.mangaflow.novel.LocalNovelCoversAttached
import dev.mangaflow.novel.NovelAdjacentChapter
import dev.mangaflow.novel.NovelChapterChoice
import dev.mangaflow.novel.NovelReaderChapters
import dev.mangaflow.novel.NovelBlock
import dev.mangaflow.novel.NovelBookBackEffect
import dev.mangaflow.novel.NovelDocument
import dev.mangaflow.novel.NovelSaveIssue
import dev.mangaflow.novel.NovelReadingClock
import dev.mangaflow.novel.novelMediaUrl
import dev.mangaflow.novel.novelParagraphPosition
import dev.mangaflow.novel.novelRouteId
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.windowsPlatform
import dev.mangaflow.platform.storage.getSharedPreferences
import dev.mangaflow.storage.ReaderTheme
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.AnchoredActionMenu
import dev.mangaflow.ui.CatalogueKeywordField
import dev.mangaflow.ui.ChoiceMenu
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.GlassSurfaceRole
import dev.mangaflow.ui.FittedChoiceTabs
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
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberDelayedBusy
import dev.mangaflow.ui.platform.showPlatformMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class NovelReadingAppearance(
    val textSize: Int,
    val leading: Int,
    val theme: ReaderTheme?,
    val keepScreenOn: Boolean,
    val screenPaging: Boolean,
    val lineWidth: Int,
    val serif: Boolean,
    val indent: Boolean,
    val autoHide: Boolean,
    val paragraphGap: Int,
    val justify: Boolean,
    val paperTurn: Boolean = false,
    val speechRate: Int = 0,
)

private val novelLineWidths = listOf(30, 38, 48)
private val novelTextSizes = 15..30
private val novelSizePresets = listOf(15, 18, 21, 25, 30)
private val novelLineSpacings = listOf("紧凑", "常规", "宽松")
private val novelReadingThemes = listOf(null, ReaderTheme.PAPER, ReaderTheme.SEPIA, ReaderTheme.INK)

private fun NovelReadingAppearance.sameTypesetting(other: NovelReadingAppearance) =
    textSize == other.textSize && leading == other.leading && lineWidth == other.lineWidth &&
        serif == other.serif && indent == other.indent && paragraphGap == other.paragraphGap &&
        justify == other.justify

/** One ordered writer survives chapter changes. While a commit is in flight,
 *  only the latest complete appearance needs to be queued. */
internal class NovelReadingAppearanceStore(context: PlatformContext, scope: CoroutineScope) {
    private val preferences = context.getSharedPreferences("novel-reading-appearance")
    private val changes = Channel<NovelReadingAppearance>(Channel.CONFLATED)
    var appearance by mutableStateOf(load())
        private set
    var saveFailed by mutableStateOf(false)
        private set

    private fun load(): NovelReadingAppearance {
        val textSize = preferences.getInt("text_size", 18).takeIf { it in novelTextSizes } ?: 18
        val savedTheme = preferences.getString("theme")
        val theme = ReaderTheme.entries.firstOrNull { it.name == savedTheme }
        val leading = preferences.getInt("leading", 1).coerceIn(0, 2)
        return NovelReadingAppearance(textSize, leading, theme,
            preferences.getBoolean("keep_screen_on"), preferences.getBoolean("screen_paging"),
            preferences.getInt("line_width", 1).coerceIn(novelLineWidths.indices),
            preferences.getBoolean("serif"), preferences.getBoolean("indent"),
            preferences.getBoolean("auto_hide", true), preferences.getInt("paragraph_gap", leading).coerceIn(0, 2),
            preferences.getBoolean("justify"), preferences.getBoolean("paper_turn"),
            preferences.getInt("speech_rate", 0).coerceIn(-1, 2))
    }

    init {
        scope.launch {
            for (next in changes) {
                val saved = withContext(Dispatchers.IO) {
                    runCatching {
                        preferences.edit().putInt("text_size", next.textSize).putInt("leading", next.leading)
                            .putString("theme", next.theme?.name).putBoolean("keep_screen_on", next.keepScreenOn)
                            .putBoolean("screen_paging", next.screenPaging).putInt("line_width", next.lineWidth)
                            .putBoolean("serif", next.serif).putBoolean("indent", next.indent)
                            .putBoolean("auto_hide", next.autoHide).putInt("paragraph_gap", next.paragraphGap)
                            .putBoolean("justify", next.justify).putBoolean("paper_turn", next.paperTurn)
                            .putInt("speech_rate", next.speechRate).commit()
                    }.getOrDefault(false)
                }
                if (next == appearance) saveFailed = !saved
            }
        }
    }

    fun update(next: NovelReadingAppearance) {
        if (next == appearance && !saveFailed) return
        appearance = next
        saveFailed = changes.trySend(next).isFailure
    }
}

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

private enum class NovelInspector { SETTINGS, SEARCH, BOOKMARKS, SAVE, CHAPTERS }

private class NovelChosenChapter(val source: NovelReaderChapters, val row: NovelChapterChoice, val revision: Int)

private data class NovelReadingPosition(
    val readingBlock: Int,
    val textOffset: Int,
    val visualBlock: Int,
    val visualOffset: Int,
    val viewport: IntSize,
    val appearance: NovelReadingAppearance,
    val density: Float,
    val fontScale: Float,
) {
    fun sameLayout(other: NovelReadingPosition) = viewport == other.viewport &&
        density == other.density && fontScale == other.fontScale && appearance.sameTypesetting(other.appearance)

    fun sameLocation(other: NovelReadingPosition) = readingBlock == other.readingBlock && textOffset == other.textOffset &&
        (!sameLayout(other) || visualBlock == other.visualBlock && visualOffset == other.visualOffset)
}

private class NovelReturnPoint(val position: NovelReadingPosition, val revision: Int)

/** One physical slider owns a preview and its eventual release. Replacing it
 * retires both the Compose pointer stream and any queued release callback. */
private class NovelSeekInput {
    val interactions = MutableInteractionSource()
    val preview = mutableStateOf<Float?>(null)
    var start: NovelReturnPoint? = null
    var release: Any? = null
    var width = 0

    fun clear() {
        preview.value = null
        start = null
        release = null
    }
}

private class NovelJump(
    val target: Int,
    val origin: NovelReadingPosition,
    val revision: Int,
    val match: NovelFindMatch? = null,
    val offset: Int = match?.start ?: 0,
    val restoring: Boolean = false,
    val preview: Boolean = false,
)

private class IllustrationVisit(val startPage: Int)

private class NovelRailInput(val revision: Int, var observedBlock: Int, var observedOffset: Int, val viewport: IntSize) {
    var valid = true
}

@Composable
internal fun NovelReaderPane(
    bookTitle: String,
    chapterTitle: String,
    document: NovelDocument,
    position: Int,
    textOffset: Int,
    allowEntrySave: Boolean,
    saveIssue: NovelSaveIssue?,
    onPosition: (Int, Int, NovelSaveIssue?) -> Boolean,
    onBack: () -> Unit,
    onDirectory: () -> Unit,
    onPrevious: NovelAdjacentChapter?,
    onNext: NovelAdjacentChapter?,
    startListening: () -> Boolean,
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
    active: Boolean = true,
    onOpenEditions: (() -> Unit)? = null,
    readingClock: NovelReadingClock? = null,
    onUseSaved: ((NovelSaveIssue) -> Unit)? = null,
    ownsPosition: () -> Boolean = { true },
    prepared: NovelTextRuler? = null,
    chapters: NovelReaderChapters? = null,
    loadingChoice: String? = null,
) {
    val context = LocalMangaContext.current
    val settings = remember(context) { MangaApplicationServices.get(context).novelReadingAppearance }
    // The workspace supplies the book/chapter key. Keep the potentially large document out of
    // Compose's compound-key hashing while still resetting when a new body replaces it.
    val ruler = prepared?.takeIf { it.document === document } ?: remember(document) { NovelTextRuler(document) }
    key(sourceId, ruler) {
        NovelChapterReadingSurface(bookTitle, chapterTitle, ruler, position, textOffset, allowEntrySave, saveIssue,
            settings.appearance, settings.saveFailed,
            settings::update, onPosition, onBack, onDirectory, onPrevious, onNext, startListening, onDownload,
            bookmarkedPositions, onBookmark, findRequest, canDownload, sourceId, onChapterRead, loadingChapterDirection,
            offlineDirectory, onLayerBackChange, active, onOpenEditions, readingClock, onUseSaved, ownsPosition,
            chapters, loadingChoice)
    }
}

@Composable
private fun NovelChapterReadingSurface(
    bookTitle: String,
    chapterTitle: String,
    ruler: NovelTextRuler,
    position: Int,
    textOffset: Int,
    allowEntrySave: Boolean,
    saveIssue: NovelSaveIssue?,
    appearance: NovelReadingAppearance,
    saveFailed: Boolean,
    updateAppearance: (NovelReadingAppearance) -> Unit,
    onPosition: (Int, Int, NovelSaveIssue?) -> Boolean,
    onBack: () -> Unit,
    onDirectory: () -> Unit,
    onPrevious: NovelAdjacentChapter?,
    onNext: NovelAdjacentChapter?,
    startListening: () -> Boolean,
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
    active: Boolean,
    onOpenEditions: (() -> Unit)?,
    readingClock: NovelReadingClock?,
    onUseSaved: ((NovelSaveIssue) -> Unit)?,
    ownsPosition: () -> Boolean,
    chapters: NovelReaderChapters?,
    loadingChoice: String?,
) {
    val colors = MaterialTheme.colorScheme
    val paper = novelPaper(appearance.theme)
    val ink = novelInk(appearance.theme)
    val lineHeight = appearance.textSize * (1.6f + appearance.leading * .23f)
    val baseStyle = MaterialTheme.typography.bodyLarge
    val textStyle = baseStyle.copy(fontSize = appearance.textSize.sp, lineHeight = lineHeight.sp,
        textAlign = if (appearance.justify) TextAlign.Justify else TextAlign.Start,
        fontFamily = if (appearance.serif) FontFamily.Serif else baseStyle.fontFamily)
    val paragraphStyle = if (appearance.indent) textStyle.copy(
        textIndent = TextIndent(firstLine = (appearance.textSize * 2).sp)) else textStyle
    val touchExploration = LocalTouchExplorationEnabled.current
    val desktop = platformKind == PlatformKind.DESKTOP
    val window = LocalWindowInfo.current
    val windowFocused = window.isWindowFocused
    val keyboardReading = desktop || LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val imageContext = LocalMangaContext.current
    val imagePolicy = remember(imageContext) { ExperiencePolicyStore.get(imageContext) }
    val imageLimit by remember(imagePolicy) {
        imagePolicy.state.map { IntSize(it.runtime.previewWidthPx, it.runtime.previewHeightPx) }.distinctUntilChanged()
    }.collectAsState(initial = imagePolicy.state.value.runtime.let { IntSize(it.previewWidthPx, it.previewHeightPx) })
    val document = ruler.document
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
    val paperTurn by rememberUpdatedState(appearance.screenPaging && appearance.paperTurn && novelPaperTurnAllowed())
    val turnProgress = remember(list) { mutableFloatStateOf(0f) }
    val cursor = remember(list) { NovelReadingCursor(entryBlock, textOffset) }
    val readingBlock by remember(cursor) { derivedStateOf { cursor.block } }
    var scrollRevision by remember(list) { mutableIntStateOf(0) }
    var railInput by remember(list) { mutableStateOf<NovelRailInput?>(null) }
    var controlsVisible by remember { mutableStateOf(true) }
    var headingHeight by remember { mutableIntStateOf(0) }
    var dockHeight by remember { mutableIntStateOf(0) }
    val headingInsets = readerStatusInsets().union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    val dockInsets = readerNavigationInsets().union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
    LaunchedEffect(touchExploration, turning, saveIssue) {
        if (touchExploration || turning || saveIssue != null) controlsVisible = true
    }
    var toolsExpanded by remember { mutableStateOf(false) }
    var toolsPresent by remember { mutableStateOf(false) }
    var returningFocus by remember { mutableStateOf(false) }
    LaunchedEffect(toolsPresent, windowFocused) {
        if (toolsPresent) returningFocus = true
        else {
            if (returningFocus && !windowFocused) delay(200)
            returningFocus = false
        }
    }
    var inspector by remember { mutableStateOf<NovelInspector?>(null) }
    var inspected by remember { mutableStateOf<NovelReaderChapters?>(null) }
    var chosen by remember { mutableStateOf<NovelChosenChapter?>(null) }
    var dialogShowing by remember { mutableStateOf(false) }
    // A queued confirmation is not yet a successful save. Keep its review visible
    // through disk errors and newer handoffs, without closing a different inspector.
    var savingIssue by remember { mutableStateOf<NovelSaveIssue?>(null) }
    LaunchedEffect(inspector, saveIssue, savingIssue) {
        val requested = savingIssue ?: return@LaunchedEffect
        if (inspector != NovelInspector.SAVE || requested !== saveIssue) {
            savingIssue = null
            if (inspector == NovelInspector.SAVE && saveIssue == null) inspector = null
        }
    }
    // Keep the content mounted while the shared desktop and dialog surfaces close.
    var lastInspector by remember { mutableStateOf(NovelInspector.SETTINGS) }
    var findFocusRequest by remember { mutableIntStateOf(0) }
    var appliedFindRequest by remember { mutableIntStateOf(findRequest) }
    var findQuery by remember { mutableStateOf("") }
    var inspectorStart by remember { mutableStateOf<NovelReturnPoint?>(null) }
    var returnPoint by remember { mutableStateOf<NovelReturnPoint?>(null) }
    var pendingJump by remember { mutableStateOf<NovelJump?>(null) }
    var selectedImage by remember { mutableStateOf<IllustrationVisit?>(null) }
    val focus = remember { FocusRequester() }
    var bodyFocused by remember { mutableStateOf(false) }
    var focusRevision by remember { mutableIntStateOf(0) }
    LaunchedEffect(controlsVisible) {
        // Hidden toolbar buttons no longer own keyboard navigation. Revealing
        // them via mouse hover must not take focus away from the reader.
        if (!controlsVisible) focusRevision++
    }
    var seekOwner by remember { mutableStateOf(NovelSeekInput()) }
    val seek = seekOwner
    var pendingSeek by seek.preview
    val pressed = key(seek) { seek.interactions.collectIsPressedAsState() }
    val dragged = key(seek) { seek.interactions.collectIsDraggedAsState() }
    val seeking by remember(seek) {
        derivedStateOf { pendingSeek != null || pressed.value || dragged.value }
    }
    val canTurn by rememberUpdatedState(active && windowFocused && !turning && !seeking && selectedImage == null &&
        inspector == null && chosen == null && !toolsExpanded && railInput == null && pendingJump == null)
    val seekEnabled = active && windowFocused && controlsVisible && !turning && inspector == null &&
        selectedImage == null && chosen == null && !toolsExpanded && railInput == null && pendingJump?.restoring != true
    val canSeekNow by rememberUpdatedState(seekEnabled)
    fun cancelSeek() {
        if (seekOwner !== seek) return
        seek.clear()
        seekOwner = NovelSeekInput()
        focusRevision++
    }
    val dismissLayer: () -> Unit = {
        when {
            chosen != null -> chosen = null
            seeking -> cancelSeek()
            selectedImage != null -> selectedImage = null
            toolsExpanded -> toolsExpanded = false
            else -> inspector = null
        }
    }
    NovelBookBackEffect(seeking || toolsExpanded || selectedImage != null || inspector != null || chosen != null,
        onLayerBackChange, dismissLayer)
    LaunchedEffect(seek) {
        seek.interactions.interactions.collect { event ->
            if (event is DragInteraction.Cancel) cancelSeek()
        }
    }
    LaunchedEffect(seekEnabled) {
        // Even a press which has not yet moved loses ownership when the rail
        // becomes unavailable. Re-enabling must start with a fresh pointer stream.
        if (!seekEnabled && seekOwner === seek) {
            seek.clear()
            seekOwner = NovelSeekInput()
        }
    }
    LaunchedEffect(seek, seeking, scrollRevision) {
        if (seeking && seek.start?.revision?.let { it != scrollRevision } == true) cancelSeek()
    }
    val backdrop = rememberHazeState()
    val titleInteraction = remember { MutableInteractionSource() }
    val toolsInteraction = remember { MutableInteractionSource() }
    val chromeContacts = remember { MutableInteractionSource() }
    val needle = findQuery.trim()
    val highlight = if (paper.luminance() > .5f) Color(0xFFF4D98D) else Color(0xFF653F10)
    // An address can occur repeatedly. Only the original block identifies where to return.
    val illustrationBlocks = ruler.illustrationBlocks
    val images = illustrationBlocks.size
    val speech = remember { NovelSpeech(appearance.speechRate) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateAsState()
    val artworkAttached = LocalNovelCoversAttached.current && lifecycleState.isAtLeast(Lifecycle.State.STARTED)
    val artworkRetired = active && lifecycleState.isAtLeast(Lifecycle.State.RESUMED) && !artworkAttached
    if (artworkRetired && selectedImage != null) LaunchedEffect(Unit) {
        selectedImage = null
        showPlatformMessage(imageContext, "账号或线路已变化，请返回目录后重新打开插图。")
    }
    fun openIllustrations(block: Int) {
        if (images == 0 || !active || seeking || turning || selectedImage != null ||
            pendingJump != null || railInput != null) return
        if (!artworkAttached) {
            if (artworkRetired) showPlatformMessage(imageContext, "账号或线路已变化，请返回目录后重新打开插图。")
            return
        }
        val result = illustrationBlocks.binarySearch(block)
        val start = if (result >= 0) result else (-result - 1).coerceAtMost(images - 1)
        speech.pause()
        toolsExpanded = false
        selectedImage = IllustrationVisit(start)
    }
    val hasText = images < document.blocks.size
    val changeRate = {
        speech.changeRate()
        updateAppearance(appearance.copy(speechRate = speech.speed))
    }
    val lastSpokenBlock = ruler.lastSpokenBlock
    val audioControls = lastSpokenBlock >= 0 && (windowsPlatform || platformKind == PlatformKind.ANDROID)
    val canNarrate = audioControls && (speech.playing || readingBlock <= lastSpokenBlock)
    val positionChanged = saveIssue?.changed != null
    LaunchedEffect(positionChanged) {
        if (positionChanged) {
            speech.pause()
            speech.dismissEnd()
        }
    }
    val speechAvailable = active && !positionChanged && lifecycleState.isAtLeast(Lifecycle.State.RESUMED) &&
        (windowFocused || toolsExpanded || toolsPresent || returningFocus) && !seeking && !turning &&
        inspector == null && chosen == null && selectedImage == null && pendingJump == null && railInput == null
    readingClock?.Observe(active && windowFocused && !turning && selectedImage == null && inspector == null &&
        chosen == null && !dialogShowing && !toolsExpanded &&
        !toolsPresent && !seeking && pendingJump == null)
    speech.Bind(imageContext, document, speechAvailable, scrollRevision,
        onNarration = { readingClock?.narration(it) },
        owns = { revision -> active && ownsPosition() && revision == scrollRevision && inspector == null && selectedImage == null &&
            pendingJump == null && !seeking && !turning && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            (window.isWindowFocused || toolsExpanded || toolsPresent || returningFocus) }) { index, offset ->
        if (list.layoutInfo.visibleItemsInfo.none { it.index == index }) list.requestScrollToItem(index)
        cursor.move(index, offset)
        cursor.align(scrollRevision, follow = true, sentenceEnd = speech.sentence?.end)
    }
    val toggleSpeech: () -> Unit = {
        toolsExpanded = false
        if (speech.playing || speechAvailable && canNarrate) speech.toggle(readingBlock, scrollRevision, cursor.offset)
    }
    fun stepSpeech(backwards: Boolean) {
        if (speechAvailable && window.isWindowFocused && !toolsExpanded && !toolsPresent &&
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) speech.step(backwards, scrollRevision)
    }
    // A listening turn is one explicit intent for this new body. Never queue a start
    // behind a modal, a lost window, a restored session or the first user scroll.
    LaunchedEffect(Unit) {
        if (startListening() && speechAvailable && window.isWindowFocused && scrollRevision == 0 &&
            !speech.playing && saveIssue == null && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            if (canNarrate) speech.toggle(readingBlock, 0, cursor.offset)
            else showPlatformMessage(imageContext, "从这个位置起没有可朗读的正文")
        }
    }
    val speechEnded = speech.finishedAt == scrollRevision
    val speechPaused = speech.pausedAt(readingBlock, scrollRevision, cursor.offset)
    LaunchedEffect(speechEnded) {
        if (speechEnded) controlsVisible = true
    }
    val bookmarkMarks = remember(bookmarkedPositions, document) {
        bookmarkedPositions.asSequence().filter { document.blocks.getOrNull(it) is NovelBlock.Text }
            .map { PageSpread(ruler.stop(it, 0)) }.toSet()
    }
    val currentParagraph = remember(document, readingBlock) {
        // Most books are all text. Avoid allocating an index for every paragraph.
        if (!hasText) return@remember null
        (readingBlock..lastIndex).firstOrNull { document.blocks[it] is NovelBlock.Text }
            ?: (readingBlock - 1 downTo 0).firstOrNull { document.blocks[it] is NovelBlock.Text }
    }
    val found by produceState<NovelFindResults?>(null, document, needle) {
        value = if (needle.isEmpty()) NovelFindResults(needle, emptyList())
        else {
            delay(160)
            withContext(Dispatchers.Default) { document.findOccurrences(needle) }
        }
    }
    val currentFind = found?.takeIf { it.query == needle && needle.isNotEmpty() }
    val layoutDensity = LocalDensity.current
    fun readingPosition(): NovelReadingPosition? {
        if (list.layoutInfo.visibleItemsInfo.isEmpty()) return null
        return NovelReadingPosition(readingBlock, cursor.offset, list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset,
            list.layoutInfo.viewportSize, appearance, layoutDensity.density, layoutDensity.fontScale)
    }
    fun showInspector(next: NovelInspector) {
        if (!active || turning || chosen != null || selectedImage != null || pendingJump != null || seeking) return
        speech.pause()
        if (inspector == null) {
            // Opening the inspector can reflow the page. Navigation inside it
            // retains the original visual offset until the user moves the body.
            inspectorStart = readingPosition()?.let { NovelReturnPoint(it, scrollRevision) }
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
    fun isBlockVisible(index: Int): Boolean {
        val viewport = list.layoutInfo
        return viewport.visibleItemsInfo.any { item ->
            item.index == index && item.offset < viewport.viewportEndOffset &&
                item.offset + item.size > viewport.viewportStartOffset
        }
    }
    fun recordViewportMove(from: Int) {
        val index = list.firstVisibleItemIndex
        // Near the end, a jump can land on a short paragraph below a very
        // long one. Scrolling back can hide it without changing the top index.
        if (index in document.blocks.indices && (index != from || index == readingBlock ||
                !isBlockVisible(readingBlock))) cursor.viewport(list, index)
    }
    fun recordRailMove(input: NovelRailInput) {
        if (input.viewport != list.layoutInfo.viewportSize) input.valid = false
        if (!input.valid || input.revision != scrollRevision) return
        if (input.observedBlock == list.firstVisibleItemIndex &&
            input.observedOffset == list.firstVisibleItemScrollOffset) return
        recordViewportMove(input.observedBlock)
        input.observedBlock = list.firstVisibleItemIndex
        input.observedOffset = list.firstVisibleItemScrollOffset
    }
    fun moveByUser(delta: Float, animated: Boolean, wholePage: Boolean) {
        // A swipe measures the viewport on pointer-down, even for a tap. Only
        // a confirmed page gesture can clear the bars in a very short window.
        if (wholePage && delta == 0f) {
            if (!touchExploration && inspector == null) controlsVisible = false
            return
        }
        if (wholePage && (delta > 0f && !list.canScrollForward || delta < 0f && !list.canScrollBackward)) {
            controlsVisible = true
            return
        }
        speech.pause()
        val revision = ++scrollRevision
        scope.launch {
            if (scrollRevision != revision) return@launch
            list.scroll {
                if (scrollRevision != revision) return@scroll
                if (delta > 0f && !list.canScrollForward || delta < 0f && !list.canScrollBackward) return@scroll
                fun move(step: Float): Float {
                    if (scrollRevision != revision) return 0f
                    val from = list.firstVisibleItemIndex
                    val consumed = scrollBy(step)
                    if (consumed != 0f) recordViewportMove(from)
                    return consumed
                }
                val fold = wholePage && paperTurn && canTurn
                if (animated || fold) {
                    var travelled = 0f
                    val viewport = list.layoutInfo.viewportSize
                    try {
                        AnimationState(0f).animateTo(delta, animationSpec = tween(MangaMotion.Enter, easing = MangaMotion.EnterEasing)) {
                            when {
                                scrollRevision != revision || !canTurn || list.layoutInfo.viewportSize != viewport -> cancelAnimation()
                                !edgePagingMotion || fold && !paperTurn -> {
                                    move(delta - travelled)
                                    cancelAnimation()
                                }
                                else -> {
                                    val step = value - travelled
                                    val consumed = move(step)
                                    travelled += consumed
                                    if (fold && consumed != 0f) turnProgress.floatValue = (travelled / abs(delta)).coerceIn(-1f, 1f)
                                    if (consumed == 0f && abs(step) > .5f) cancelAnimation()
                                }
                            }
                        }
                    } finally {
                        // Reset inside the list's scroll mutation, before another turn can take ownership.
                        if (fold) turnProgress.floatValue = 0f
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
                    if (source == NestedScrollSource.UserInput) {
                        if (speech.playing) speech.pause()
                        scrollRevision++
                    }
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
    fun jumpTo(index: Int, match: NovelFindMatch? = null, from: NovelReadingPosition? = null,
        offset: Int = 0, preview: Boolean = match != null) {
        if (index !in document.blocks.indices || turning || selectedImage != null || pendingSeek != null ||
            pendingJump?.restoring == true || railInput != null) return
        if (match != null && (found?.query != findQuery.trim() || found?.owns(match) != true || index != match.index)) return
        speech.pause()
        // Repeated F3, scrubs and bookmark hops form one trip. A physical scroll
        // changes the revision, so a later trip starts where reading resumed.
        val origin = pendingJump?.takeIf { it.revision == scrollRevision }?.origin
            ?: returnPoint?.takeIf { it.revision == scrollRevision }?.position
            ?: inspectorStart?.takeIf { inspector != null && it.revision == scrollRevision }?.position
            ?: from ?: readingPosition() ?: return
        controlsVisible = true
        inspector = null
        pendingJump = NovelJump(index, origin, ++scrollRevision, match, match?.start ?: offset, preview = preview)
    }
    fun changeSeek(value: Float) {
        if (seekOwner !== seek || !canSeekNow || !window.isWindowFocused || !value.isFinite()) return
        if (seek.start == null) {
            val start = readingPosition() ?: return
            speech.pause()
            seek.start = NovelReturnPoint(start, scrollRevision)
        }
        seek.release = null
        pendingSeek = value.coerceIn(0f, ruler.last.toFloat())
    }
    fun finishSeek() {
        if (seekOwner !== seek) return
        val start = seek.start ?: return
        val stop = pendingSeek?.roundToInt()?.coerceIn(0, ruler.last) ?: return
        val target = ruler.block(stop)
        val offset = ruler.offset(stop)
        val release = Any()
        seek.release = release
        scope.launch {
            // Material may invoke its finish callback while a drag is being cancelled.
            // Give Cancel, loss of focus and replacement input a chance to retire it.
            withFrameNanos { }
            if (seekOwner !== seek || seek.release !== release) return@launch
            val current = readingPosition()
            seek.clear()
            if (canSeekNow && window.isWindowFocused && !list.isScrollInProgress && start.revision == scrollRevision &&
                (target != readingBlock || offset != cursor.offset) && current != null && current.sameLayout(start.position) &&
                current.sameLocation(start.position)) jumpTo(target, from = start.position, offset = offset)
        }
    }
    fun adjacentMatch(backwards: Boolean): NovelFindMatch? {
        val from = pendingJump?.takeIf { it.revision == scrollRevision }?.match
        return currentFind?.neighbour(from?.index ?: readingBlock, from?.start ?: cursor.offset, backwards)
    }
    fun visitMatch(backwards: Boolean) {
        val match = adjacentMatch(backwards) ?: return
        jumpTo(match.index, match)
    }
    fun returnToReading() {
        val origin = returnPoint?.position ?: return
        if (inspector != null || toolsExpanded || selectedImage != null || turning ||
            pendingJump != null || pendingSeek != null || railInput != null) return
        speech.pause()
        controlsVisible = true
        pendingJump = NovelJump(origin.readingBlock, origin, ++scrollRevision, restoring = true)
    }
    suspend fun landJump(request: NovelJump, contextLine: Float) {
        fun ownsJump() = pendingJump === request && scrollRevision == request.revision
        val before = readingPosition() ?: return
        if (!ownsJump()) return
        val target = request.target
        val origin = request.origin
        if (request.restoring && origin.sameLayout(before)) {
            list.scrollToItem(origin.visualBlock, origin.visualOffset)
            if (!ownsJump()) return
            if (!isBlockVisible(target)) list.scrollToItem(target)
        } else {
            list.scrollToItem(target)
            if (request.offset > 0 && ownsJump()) {
                // Wait for this exact block's measured text, after the inspector has closed.
                val y = cursor.linePosition(target, request.offset) ?: return
                if (!ownsJump()) return
                if (y > contextLine) list.scrollToItem(target, (y - contextLine).roundToInt())
            }
        }
        if (!ownsJump() || !isBlockVisible(target)) return
        if (request.preview) cursor.report(reportPosition)
        val returning = request.restoring || request.preview && target == origin.readingBlock && request.offset == origin.textOffset
        cursor.move(target, if (request.restoring) origin.textOffset else request.offset,
            preview = request.preview, restoring = returning)
        if (request.restoring && !origin.sameLayout(before)) cursor.align(scrollRevision)
        cursor.report(reportPosition)
        val landed = readingPosition() ?: return
        if (request.restoring) {
            returnPoint = null
            findQuery = ""
        } else if (!before.sameLocation(landed) || returnPoint?.position === origin) {
            returnPoint = if (origin.sameLocation(landed)) null else NovelReturnPoint(origin, request.revision)
        }
    }
    fun applyAppearance(next: NovelReadingAppearance) {
        if (!next.sameTypesetting(appearance)) {
            cursor.beforeReflow(list, ++scrollRevision)
        }
        updateAppearance(next)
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
                seekOwner.preview.value == null && pendingJump == null && readingBlock in document.blocks.indices &&
                (!isBlockVisible(readingBlock) || cursor.offset > 0)) {
                if (!isBlockVisible(readingBlock)) list.requestScrollToItem(readingBlock)
                cursor.align(revision, follow = true, sentenceEnd = speech.sentence?.takeIf { it.block == readingBlock }?.end)
            }
        }
    }
    fun saveAtExit() {
        if (saveIssue != null) return
        if (list.layoutInfo.visibleItemsInfo.isNotEmpty()) railInput?.let(::recordRailMove)
        cursor.report(reportPosition)
    }
    cursor.Observe(list, { scrollRevision }, active && windowFocused && inspector == null && selectedImage == null &&
        chosen == null && !dialogShowing &&
        !turning && !seeking && pendingJump == null && railInput == null && !toolsExpanded && saveIssue == null,
        allowEntrySave, onPosition, margins = {
            val top = headingInsets.getTop(layoutDensity)
            val bottom = dockInsets.getBottom(layoutDensity)
            if (controlsVisible) maxOf(headingHeight, top) to maxOf(dockHeight, bottom) else top to bottom
        }) {
        speech.pause()
        saveAtExit()
    }
    LaunchedEffect(active, windowFocused) {
        if (!active || !windowFocused) saveAtExit()
    }
    LaunchedEffect(findRequest) {
        if (findRequest != appliedFindRequest) {
            appliedFindRequest = findRequest
            if (findRequest > 0 && hasText && !toolsExpanded) showInspector(NovelInspector.SEARCH)
        }
    }
    fun leave(action: () -> Unit) {
        if (seeking) {
            cancelSeek()
            return
        }
        speech.pause()
        saveAtExit()
        action()
    }
    fun showEditions() {
        val open = onOpenEditions ?: return
        if (!active || turning || seeking || selectedImage != null || inspector != null ||
            pendingJump != null || railInput != null) return
        toolsExpanded = false
        leave(open)
    }
    fun showChapters() {
        if (!active || turning || seeking || chosen != null || selectedImage != null ||
            pendingJump != null || railInput != null) return
        toolsExpanded = false
        if (chapters == null || positionChanged) leave(onDirectory)
        else {
            inspected = chapters
            toggleInspector(NovelInspector.CHAPTERS)
        }
    }
    LaunchedEffect(inspector, chapters, positionChanged) {
        if (inspector == NovelInspector.CHAPTERS && (inspected !== chapters || positionChanged)) {
            inspector = null
            if (active) showPlatformMessage(imageContext, "目录或进度已变化，请重新核对。")
        }
    }
    fun advance(listen: Boolean) {
        val next = onNext ?: return
        if (!canTurn || !window.isWindowFocused || listen && (!speechEnded || !next.canListen || saveIssue != null)) return
        if (!ownsPosition()) {
            if (positionChanged) showInspector(NovelInspector.SAVE)
            return
        }
        leave {
            if (!listen && !cursor.reviewing) completeChapter()
            next.open(listen)
        }
    }
    ReaderWindow(appearance.keepScreenOn, controlsVisible || inspector != null || selectedImage != null,
        paper.luminance() > .5f)

    val inspectorContent: @Composable () -> Unit = {
        when (lastInspector) {
            NovelInspector.CHAPTERS -> inspected?.let { offered ->
                key(offered) {
                    val shown = active && !turning && inspector == NovelInspector.CHAPTERS && offered === chapters
                    NovelChapterPicker(offered, shown, onChoose = { row ->
                        if (shown && inspector == NovelInspector.CHAPTERS && ownsPosition() && chosen == null) {
                            chosen = NovelChosenChapter(offered, row, scrollRevision)
                            inspector = null
                        }
                    }, onDirectory = { if (shown && inspector == NovelInspector.CHAPTERS) leave(onDirectory) },
                        onClose = { inspector = null })
                }
            }
            NovelInspector.SAVE -> NovelSavePanel(saveIssue, chapterTitle, readingBlock, cursor.offset,
                (document.blocks.getOrNull(readingBlock) as? NovelBlock.Text)?.text?.length ?: 0,
                onRetry = { issue ->
                    if (active && inspector == NovelInspector.SAVE && issue === saveIssue &&
                        cursor.report(reportPosition, retry = issue)) savingIssue = issue
                }, onUseSaved = onUseSaved?.let { restore ->
                    { issue: NovelSaveIssue ->
                        if (active && inspector == NovelInspector.SAVE && issue === saveIssue) restore(issue)
                    }
                }, onDirectory = { if (active && inspector == NovelInspector.SAVE) leave(onDirectory) },
                onClose = { inspector = null })
            NovelInspector.SETTINGS -> NovelReadingSettings(appearance, saveFailed,
                sample = currentParagraph?.let { index ->
                    val text = (document.blocks[index] as? NovelBlock.Text)?.text ?: return@let null
                    val start = if (index == readingBlock) cursor.offset.coerceIn(0, text.length) else 0
                    text.substring(start, start + minOf(text.length - start, 180)).trimEnd { it.isHighSurrogate() }
                }?.takeIf(String::isNotBlank) ?: chapterTitle.take(180),
                update = ::applyAppearance, onClose = { inspector = null })
            NovelInspector.SEARCH -> NovelFindPanel(document, findQuery, { findQuery = it }, found?.takeIf { it.query == needle }, findFocusRequest,
                active = active && inspector == NovelInspector.SEARCH, position = readingBlock, offset = cursor.offset,
                onJump = { if (active && inspector == NovelInspector.SEARCH) jumpTo(it.index, it) },
                onGoTo = { index ->
                    if (active && inspector == NovelInspector.SEARCH && findQuery.trim().toIntOrNull() == index + 1) {
                        findQuery = ""
                        jumpTo(index)
                    }
                }, onClose = { inspector = null })
            NovelInspector.BOOKMARKS -> NovelBookmarkPanel(document, bookmarkedPositions, currentParagraph, onBookmark,
                active = active && inspector == NovelInspector.BOOKMARKS,
                onJump = { if (active && inspector == NovelInspector.BOOKMARKS && it in bookmarkedPositions) jumpTo(it) },
                onClose = { inspector = null })
        }
    }

    var armedReturn by remember(returnPoint, inspector, selectedImage, active, windowFocused, toolsExpanded, seeking) {
        mutableStateOf<NovelReturnPoint?>(null)
    }
    var armedMatch by remember(currentFind, inspector, selectedImage, active, windowFocused, toolsExpanded, seeking) {
        mutableStateOf<NovelFindMatch?>(null)
    }
    var armedBookmark by remember(currentParagraph, bookmarkedPositions, inspector, selectedImage, active,
        windowFocused, toolsExpanded, seeking, turning, pendingJump, railInput) { mutableStateOf<Int?>(null) }
    var armedSpeech by remember(active, windowFocused, speechAvailable, toolsExpanded, scrollRevision) {
        mutableStateOf<Boolean?>(null)
    }
    var armedStep by remember(active, windowFocused, speechAvailable, speech.playing, toolsExpanded, scrollRevision) {
        mutableStateOf<Pair<Key, NovelSentence>?>(null)
    }
    var escapeHeld by remember(active, windowFocused) { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize().background(paper).onPreviewKeyEvent { event ->
        if (!active || !windowFocused) return@onPreviewKeyEvent false
        if (event.key == Key.Escape && (escapeHeld || seeking)) {
            if (!escapeHeld && seeking) cancelSeek()
            escapeHeld = event.type != KeyEventType.KeyUp
            true
        } else if (keyboardReading && (event.key == Key.DirectionLeft || event.key == Key.DirectionRight) &&
            (event.isCtrlPressed || event.type == KeyEventType.KeyUp && armedStep?.first == event.key) &&
            !event.isAltPressed && !event.isShiftPressed && !event.isMetaPressed && speechAvailable &&
            speech.playing && !toolsExpanded) {
            if (event.type == KeyEventType.KeyDown && armedStep == null)
                armedStep = speech.sentence?.let { event.key to it }
            if (event.type == KeyEventType.KeyUp) {
                val pressedStep = armedStep
                armedStep = null
                if (pressedStep != null && pressedStep.first == event.key && pressedStep.second === speech.sentence)
                    stepSpeech(event.key == Key.DirectionLeft)
            }
            true
        } else if (keyboardReading && event.key == Key.R && canNarrate &&
            (event.isCtrlPressed || event.type == KeyEventType.KeyUp && armedSpeech != null) &&
            !event.isAltPressed && !event.isShiftPressed && !event.isMetaPressed && speechAvailable && !toolsExpanded) {
            if (event.type == KeyEventType.KeyDown && armedSpeech == null) armedSpeech = speech.playing
            if (event.type == KeyEventType.KeyUp) {
                val confirmed = armedSpeech == speech.playing
                armedSpeech = null
                if (confirmed && window.isWindowFocused) toggleSpeech()
            }
            true
        } else if (keyboardReading && event.key == Key.L && event.isCtrlPressed &&
            !event.isAltPressed && !event.isShiftPressed && !event.isMetaPressed &&
            inspector == null && !toolsExpanded && selectedImage == null) {
            if (event.type == KeyEventType.KeyDown) showChapters()
            true
        } else if (keyboardReading && images > 0 && event.key == Key.I && event.isCtrlPressed &&
            !event.isAltPressed && !event.isShiftPressed && !event.isMetaPressed &&
            inspector == null && !toolsExpanded && selectedImage == null) {
            if (event.type == KeyEventType.KeyDown) openIllustrations(readingBlock)
            true
        } else if (keyboardReading && event.key == Key.D &&
            (event.isCtrlPressed || event.type == KeyEventType.KeyUp && armedBookmark != null) && !event.isAltPressed &&
            !event.isShiftPressed && !event.isMetaPressed && inspector == null && selectedImage == null &&
            !seeking && !turning && !toolsExpanded && pendingJump == null && railInput == null &&
            currentParagraph != null && onBookmark != null) {
            if (event.type == KeyEventType.KeyDown) armedBookmark = currentParagraph
            if (event.type == KeyEventType.KeyUp) {
                val confirmed = armedBookmark == currentParagraph
                armedBookmark = null
                if (confirmed) {
                    onBookmark(currentParagraph, currentParagraph !in bookmarkedPositions)
                    controlsVisible = true
                }
            }
            true
        } else if (!seeking && keyboardReading && event.key == Key.Z && event.isCtrlPressed && !event.isAltPressed &&
            !event.isShiftPressed && !event.isMetaPressed && inspector == null && !toolsExpanded &&
            selectedImage == null && returnPoint != null) {
            if (event.type == KeyEventType.KeyDown) armedReturn = returnPoint
            if (event.type == KeyEventType.KeyUp) {
                val confirmed = armedReturn === returnPoint
                armedReturn = null
                if (confirmed) returnToReading()
            }
            true
        } else if (keyboardReading && event.key == Key.F3 && !event.isCtrlPressed && !event.isAltPressed &&
            !event.isMetaPressed && selectedImage == null && !seeking && pendingJump?.restoring != true &&
            !turning && !toolsExpanded &&
            (inspector == null || inspector == NovelInspector.SEARCH) && !currentFind?.matches.isNullOrEmpty()) {
            if (event.type == KeyEventType.KeyDown) armedMatch = adjacentMatch(event.isShiftPressed)
            if (event.type == KeyEventType.KeyUp) {
                val match = armedMatch
                armedMatch = null
                if (match != null) jumpTo(match.index, match)
            }
            true
        } else if (keyboardReading && event.key == Key.Escape && (turning || inspector != null || chosen != null) && selectedImage == null) {
            if (event.type == KeyEventType.KeyUp) {
                if (turning) onBack() else dismissLayer()
            }
            true
        } else false
    }) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val windowWidth = maxWidth
        val windowHeight = maxHeight
        val inspectorWidth = (368.dp * scale).coerceAtMost(480.dp)
        val canDock = desktop && maxWidth >= inspectorWidth + 560.dp * scale
        LaunchedEffect(inspector, canDock) {
            if (inspector != null && !canDock) dialogShowing = true
        }
        val compactLandscape = maxWidth > maxHeight * 1.15f && maxHeight < 480.dp
        val headingSize = maxOf(if (compactLandscape) 22 else 26, appearance.textSize + 4)
        val headingStyle = MaterialTheme.typography.headlineSmall.copy(
            fontSize = headingSize.sp, lineHeight = (headingSize * 1.36f).sp,
            fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold)
        val spreadChrome = (desktop || compactLandscape) && maxWidth >= 420.dp
        val compactEnd = windowHeight < 446.dp * scale || windowWidth < 290.dp * scale
        val nextAudio = onNext?.takeIf { speechEnded && it.canListen && saveIssue == null }
        val density = LocalDensity.current
        val overlap by rememberUpdatedState(with(density) { lineHeight.sp.toPx() })
        fun pageStep(): Float {
            // The list extends *under* both glass bars. Advancing by the whole viewport
            // would skip the obscured lines, especially in landscape and at large font sizes.
            val top = if (controlsVisible) headingHeight else headingInsets.getTop(density)
            val bottom = if (controlsVisible) dockHeight else dockInsets.getBottom(density)
            val clear = (list.novelViewportHeight() - top - bottom).coerceAtLeast(1f)
            if (controlsVisible && clear < overlap * 2 && !touchExploration && inspector == null) return 0f
            return clear - overlap.coerceIn(clear * .1f, clear * .45f)
        }
        ReaderWorkspace(canDock, inspector != null, inspectorWidth, panel = inspectorContent) { inspectorMounted ->
            val bodyWidth = if (inspectorMounted) windowWidth - inspectorWidth else windowWidth
            val extraTools = (if (images > 0) 1 else 0) + (if (audioControls) 1 else 0) +
                (if (onOpenEditions != null) 1 else 0) + (if (canDownload) 1 else 0) + (if (saveIssue != null) 1 else 0)
            val compactTools = bodyWidth < 246.dp + 118.dp * scale + ReaderDockActionSize * extraTools
            val tiny = bodyWidth < 154.dp + 94.dp * scale + (if (saveIssue != null) ReaderDockActionSize else 0.dp)
            LaunchedEffect(compactTools, controlsVisible) {
                if (!compactTools || !controlsVisible) toolsExpanded = false
            }
            // A modal owns window focus until its exit transition finishes. Only the
            // single confirmed selection may cross that boundary, never a voice intent.
            LaunchedEffect(chosen, active, chapters, inspector, inspectorMounted, dialogShowing,
                scrollRevision, selectedImage, turning, seeking, toolsExpanded, positionChanged) {
                if (inspector != NovelInspector.CHAPTERS && !dialogShowing && !inspectorMounted) inspected = null
                val picked = chosen ?: return@LaunchedEffect
                if (!active || picked.source !== chapters || picked.revision != scrollRevision || inspector != null ||
                    selectedImage != null || turning || seeking || toolsExpanded || positionChanged) {
                    chosen = null
                    return@LaunchedEffect
                }
                if (dialogShowing || inspectorMounted) return@LaunchedEffect
                withFrameNanos { }
                if (chosen !== picked) return@LaunchedEffect
                chosen = null
                if (!window.isWindowFocused || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
                    scrollRevision != picked.revision || !ownsPosition() || pendingJump != null || railInput != null)
                    return@LaunchedEffect
                saveAtExit()
                if (!picked.source.open(picked.row)) showPlatformMessage(imageContext, "目录或来源已变化，请重新选择。")
            }
            LaunchedEffect(active, windowFocused, keyboardReading, touchExploration, inspectorMounted, inspector,
                selectedImage, toolsExpanded, focusRevision) {
                if (active && windowFocused && keyboardReading && !touchExploration &&
                    !inspectorMounted && inspector == null && selectedImage == null && !toolsExpanded) {
                    withFrameNanos { }
                    if (!seeking && !bodyFocused) focus.requestFocus()
                }
            }
            val request = pendingJump
            LaunchedEffect(inspectorMounted, inspector, request, turning, selectedImage) {
                if (pendingJump !== request) return@LaunchedEffect
                if (turning || selectedImage != null) {
                    pendingJump = null
                    return@LaunchedEffect
                }
                if (inspectorMounted || inspector != null) return@LaunchedEffect
                val entry = inspectorStart
                inspectorStart = null
                if (request == null) {
                    // A cancelled inspector may have shortened or narrowed the page.
                    // Restore the pre-panel offset only if no reading input intervened.
                    if (entry == null) return@LaunchedEffect
                    withFrameNanos { }
                    val current = readingPosition() ?: return@LaunchedEffect
                    val original = entry.position
                    if (scrollRevision == entry.revision && pendingSeek == null && !list.isScrollInProgress &&
                        original.sameLayout(current) && !original.sameLocation(current)) {
                        list.scrollToItem(original.visualBlock, original.visualOffset)
                    }
                    return@LaunchedEffect
                }
                try {
                    // Both the target and the origin belong to the full reading viewport.
                    if (entry != null) withFrameNanos { }
                    landJump(request, overlap)
                } finally {
                    if (pendingJump === request) pendingJump = null
                }
            }
            val edgeReveal = if (desktop && !touchExploration && inspector == null)
                Modifier.readerMouseEdgeReveal(1120.dp, 820.dp) { controlsVisible = true } else Modifier
            val margin = if (desktop) lerp(paper, ink, .035f) else paper
            Box(Modifier.fillMaxSize().background(margin)) {
                Box(Modifier.fillMaxSize().then(edgeReveal).mangaHazeSource(backdrop)
                    .focusRequester(focus).onFocusChanged { bodyFocused = it.isFocused }.onPreviewKeyEvent { event ->
                        if (!active || !windowFocused || !keyboardReading || seeking || selectedImage != null ||
                            event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        if (event.key == Key.F && event.isCtrlPressed && hasText) {
                            showInspector(NovelInspector.SEARCH)
                            return@onPreviewKeyEvent true
                        }
                        if (!bodyFocused || event.isCtrlPressed || event.isAltPressed || event.isMetaPressed ||
                            turning) return@onPreviewKeyEvent false
                        val viewport = list.novelViewportHeight()
                        val step = when (event.key) {
                            Key.DirectionUp -> -viewport * .12f
                            Key.DirectionDown -> viewport * .12f
                            Key.DirectionLeft, Key.PageUp -> -pageStep()
                            Key.DirectionRight, Key.PageDown -> pageStep()
                            Key.Spacebar -> if (event.isShiftPressed) -pageStep() else pageStep()
                            Key.MoveHome -> { jumpTo(0); return@onPreviewKeyEvent true }
                            Key.MoveEnd -> { jumpTo(lastIndex, offset = ruler.offset(ruler.last)); return@onPreviewKeyEvent true }
                            Key.Enter -> {
                                if (!touchExploration && inspector == null) controlsVisible = !controlsVisible
                                return@onPreviewKeyEvent true
                            }
                            else -> return@onPreviewKeyEvent false
                        }
                        moveByUser(step, animated = false, wholePage = event.key != Key.DirectionUp && event.key != Key.DirectionDown)
                        true
                    }.focusable(enabled = keyboardReading)
                    .pointerInput(list, touchExploration, inspector, density, headingInsets, dockInsets,
                        active, windowFocused, keyboardReading, seek, turning) {
                        detectTapGestures { tap ->
                            if (!active || !windowFocused || touchExploration || inspector != null ||
                                turning || seeking) return@detectTapGestures
                            if (keyboardReading && !bodyFocused) focus.requestFocus()
                            val direction = when {
                                !screenPaging -> 0
                                tap.x < size.width * .3f -> -1
                                tap.x > size.width * .7f -> 1
                                else -> 0
                            }
                            if (direction == 0) controlsVisible = !controlsVisible
                            else moveByUser(direction * pageStep(), animated = edgePagingMotion, wholePage = true)
                        }
                    },
                    contentAlignment = Alignment.TopCenter) {
                    val basePadding = when {
                        bodyWidth < 354.dp * scale -> 18.dp
                        desktop && bodyWidth >= 610.dp -> 38.dp
                        compactLandscape -> 28.dp
                        else -> 24.dp
                    }
                    val widthFactor = novelLineWidths[appearance.lineWidth]
                    // On phones even the narrowest desktop measure can exceed the viewport.
                    val sidePadding = (basePadding + 8.dp * (1 - appearance.lineWidth)).coerceAtLeast(14.dp)
                    val textWidth = with(density) { appearance.textSize.sp.toDp() } * widthFactor + sidePadding * 2
                    val safeTop = headingInsets.asPaddingValues().calculateTopPadding()
                    val safeBottom = dockInsets.asPaddingValues().calculateBottomPadding()
                    val hideOnScroll = appearance.autoHide && !touchExploration && inspector == null && selectedImage == null
                    LazyColumn(
                        modifier = Modifier.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                            .widthIn(max = textWidth).fillMaxSize().background(paper)
                            .then(if (paperTurn) Modifier.novelPaperTurn(paper, ink, turnProgress) else Modifier)
                            .readerArtworkGesture(hideOnScroll) { if (!seeking) controlsVisible = false }
                            .novelPageSwipe(appearance.screenPaging && !touchExploration && canTurn && !inspectorMounted,
                                pageStep = ::pageStep) { delta ->
                                if (canTurn && window.isWindowFocused && !list.isScrollInProgress)
                                    moveByUser(delta, animated = edgePagingMotion, wholePage = true)
                            }
                            .nestedScroll(nativeScroll),
                        state = list,
                        userScrollEnabled = active && !seeking && !turning && selectedImage == null,
                        contentPadding = PaddingValues(start = sidePadding, end = sidePadding,
                            top = safeTop + if (compactLandscape) 72.dp else 84.dp,
                            bottom = safeBottom + if (desktop && bodyWidth >= 680.dp * scale) 84.dp else 124.dp),
                        verticalArrangement = Arrangement.spacedBy((8 + appearance.paragraphGap * 4).dp),
                    ) {
                        itemsIndexed(document.blocks, key = { index, _ -> index },
                            contentType = { _, block -> block is NovelBlock.Image }) { index, block ->
                            // Keep every scroll, find and bookmark index tied to its original document block.
                            Column(Modifier.fillMaxWidth()) {
                                val titleInText = index == 0 && chapterTitle.isNotBlank() && block is NovelBlock.Text &&
                                    block.text.trim() == chapterTitle.trim()
                                if (index == 0 && !titleInText) {
                                    NovelChapterHeading(chapterTitle, ink, compactLandscape, headingStyle,
                                        Modifier.onSizeChanged { cursor.headingHeight = it.height })
                                }
                                when (block) {
                                    is NovelBlock.Text -> Box(Modifier.fillMaxWidth()) {
                                        val style = when {
                                            titleInText -> headingStyle
                                            block.text.firstOrNull()?.isWhitespace() == true -> textStyle
                                            else -> paragraphStyle
                                        }
                                        val bodyModifier = if (titleInText) Modifier.fillMaxWidth().semantics { heading() }
                                            else Modifier.fillMaxWidth()
                                        DisposableEffect(cursor, index) { onDispose { cursor.forget(index) } }
                                        Text(block.text, color = ink, style = style,
                                            modifier = bodyModifier.novelTextHighlights(index, cursor, speech, currentFind, highlight, ink),
                                            onTextLayout = { cursor.measured(index, it) })
                                        if (index in bookmarkedPositions) Icon(Icons.Filled.Bookmark, "已加书签",
                                            Modifier.align(Alignment.TopEnd).offset(x = 14.dp, y = 5.dp).size(13.dp),
                                            tint = ink.copy(alpha = .72f))
                                    }
                                    is NovelBlock.Image -> NovelIllustration(block, sourceId, imageLimit, ink, windowHeight,
                                        illustrationBlocks.binarySearch(index) + 1, images,
                                        list, index, artworkAttached, active && !turning && selectedImage == null,
                                        onOpen = { openIllustrations(index) })
                                }
                                if (index == lastIndex) NovelChapterEnd(
                                    ink, offlineDirectory, loadingChapterDirection != 0, onDirectory = { leave(onDirectory) },
                                    destination = onNext, onNext = if (onNext == null) null else ({ advance(false) }),
                                    onReview = if (positionChanged) ({ showInspector(NovelInspector.SAVE) }) else null,
                                    onRecord = if (onChapterRead != null && onNext == null && !completed && atChapterEnd && !cursor.reviewing)
                                        ({ if (active && !seeking) completeChapter() }) else null,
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
                            speech.pause()
                            val input = NovelRailInput(++scrollRevision, list.firstVisibleItemIndex,
                                list.firstVisibleItemScrollOffset, list.layoutInfo.viewportSize)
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
                                if (seeking) "取消进度预览" else if (turning) "取消切章"
                                else if (inspector != null) "关闭阅读面板" else "返回", interactive) {
                                when {
                                    seeking -> cancelSeek()
                                    turning -> onBack()
                                    inspector != null || chosen != null -> dismissLayer()
                                    else -> leave(onBack)
                                }
                            }
                            if (saveIssue != null) NovelReaderAction(Icons.Outlined.ErrorOutline,
                                saveIssue.message + "，查看进度", interactive && active && !seeking && !turning,
                                active = inspector == NovelInspector.SAVE) { toggleInspector(NovelInspector.SAVE) }
                            Column(Modifier.weight(1f, fill = !desktop).padding(end = 8.dp)) {
                                Text(if (atChapterStart && !compactTools) bookTitle else chapterTitle,
                                    color = colors.onSurface, fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val runningTitle = when {
                                    seeking -> if (keyboardReading) "预览中 · Esc 取消" else "预览中 · 返回取消"
                                    loadingChoice != null -> "读取所选章节 · $loadingChoice"
                                    loadingChapterDirection < 0 -> "读取上一章 · 返回取消"
                                    loadingChapterDirection > 0 -> "读取下一章 · 返回取消"
                                    saveIssue != null -> saveIssue.message
                                    cursor.reviewing && !speech.playing -> "临时查阅 · 翻页或朗读后更新进度"
                                    nextAudio != null && compactEnd -> "听下一章 · ${nextAudio.description}"
                                    speechEnded -> "本章朗读结束"
                                    speech.playing -> if (speech.highlighted < 0) "正在启动系统语音"
                                        else "朗读第 ${speech.highlighted + 1} 段 · ${speech.rateLabel}"
                                    speechPaused -> "暂停在第 ${readingBlock + 1} 段 · ${speech.rateLabel}"
                                    cursor.offset > 0 -> novelParagraphPosition(readingBlock, cursor.offset,
                                        (document.blocks.getOrNull(readingBlock) as? NovelBlock.Text)?.text?.length ?: 0)
                                    atChapterStart && images > 0 -> "全章 ${document.blocks.size} 段 · 含 $images 张插图"
                                    atChapterStart && document.blocks.isNotEmpty() -> "全章 ${document.blocks.size} 段"
                                    atChapterStart && !compactTools -> chapterTitle
                                    else -> bookTitle
                                }
                                Text(if (offlineDirectory && !turning && !seeking) "离线目录 · $runningTitle" else runningTitle,
                                    modifier = if (saveIssue == null) Modifier else Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                    color = if (saveIssue != null) colors.error else colors.onSurfaceVariant,
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }, tools = {
                            val toolsEnabled = interactive && active && !seeking && !turning && chosen == null
                            val editionsEnabled = toolsEnabled && pendingJump == null && railInput == null &&
                                inspector == null && selectedImage == null
                            val rateTitle = "语速 ${speech.rateLabel} · 切换"
                            if (canDownload && !compactTools) NovelReaderAction(Icons.Outlined.FileDownload,
                                "下载本章", toolsEnabled, onClick = onDownload)
                            if (audioControls && !compactTools) NovelReaderAction(Icons.Outlined.Speed, rateTitle, toolsEnabled,
                                active = speech.speed != 0, onClick = changeRate)
                            val galleryLabel = if (keyboardReading) "本章插图 · $images 张 · Ctrl+I" else "本章插图 · $images 张"
                            if (images > 0 && !compactTools) NovelReaderAction(Icons.Outlined.Collections,
                                galleryLabel, toolsEnabled && pendingJump == null) { openIllustrations(readingBlock) }
                            if (!compactTools) NovelReaderAction(Icons.Outlined.Search,
                                if (keyboardReading) "查找章内正文 · Ctrl+F" else "查找章内正文", toolsEnabled && hasText,
                                active = inspector == NovelInspector.SEARCH) {
                                toggleInspector(NovelInspector.SEARCH)
                            }
                            if (!tiny && onBookmark != null) NovelReaderAction(
                                if (currentParagraph != null && currentParagraph in bookmarkedPositions) Icons.Filled.Bookmark
                                else Icons.Outlined.BookmarkBorder,
                                if (keyboardReading) "段落书签 · Ctrl+D 切换" else "段落书签", toolsEnabled && hasText,
                                active = inspector == NovelInspector.BOOKMARKS ||
                                    (currentParagraph != null && currentParagraph in bookmarkedPositions)
                            ) { toggleInspector(NovelInspector.BOOKMARKS) }
                            if (!compactTools && onOpenEditions != null) NovelReaderAction(
                                Icons.Outlined.SwapHoriz, "切换版本", editionsEnabled, onClick = ::showEditions)
                            if (compactTools) {
                                Box(Modifier.semantics { stateDescription = if (toolsExpanded) "已展开" else "已收起" }) {
                                    NovelReaderAction(Icons.Outlined.MoreHoriz, "阅读工具", toolsEnabled, active = toolsExpanded) {
                                        toolsExpanded = !toolsExpanded
                                    }
                                    AnchoredActionMenu(toolsExpanded && interactive, buildList {
                                        if (audioControls) add(ActionMenuEntry(rateTitle, icon = Icons.Outlined.Speed, onClick = changeRate))
                                        if (tiny) add(ActionMenuEntry(if (chapters == null || positionChanged) "完整目录" else "本卷选章",
                                            icon = Icons.AutoMirrored.Outlined.MenuBook, onClick = ::showChapters))
                                        if (images > 0) add(ActionMenuEntry(galleryLabel,
                                            enabled = pendingJump == null, icon = Icons.Outlined.Collections) {
                                            openIllustrations(readingBlock)
                                        })
                                        add(ActionMenuEntry("查找章内正文", enabled = hasText, icon = Icons.Outlined.Search) {
                                            showInspector(NovelInspector.SEARCH)
                                        })
                                        if (tiny && onBookmark != null) add(ActionMenuEntry("段落书签",
                                            enabled = hasText, icon = Icons.Outlined.BookmarkBorder) {
                                            showInspector(NovelInspector.BOOKMARKS)
                                        })
                                        if (onOpenEditions != null) add(ActionMenuEntry("切换版本",
                                            enabled = editionsEnabled, icon = Icons.Outlined.SwapHoriz, onClick = ::showEditions))
                                        add(ActionMenuEntry("阅读设置", icon = Icons.Rounded.Tune) { showInspector(NovelInspector.SETTINGS) })
                                        if (canDownload) add(ActionMenuEntry("下载本章", icon = Icons.Outlined.FileDownload, onClick = onDownload))
                                    }, onDismiss = { toolsExpanded = false }, backdrop = backdrop,
                                        onPresenceChange = { toolsPresent = it })
                                }
                            } else NovelReaderAction(Icons.Rounded.Tune, "阅读设置", toolsEnabled,
                                active = inspector == NovelInspector.SETTINGS) { toggleInspector(NovelInspector.SETTINGS) }
                        })
                }
                ReaderToolPresence(chrome, top = false, modifier = Modifier.align(Alignment.BottomCenter)) { interactive ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                        if (!desktop && platformKind != PlatformKind.ANDROID) pendingSeek?.roundToInt()?.let { stop ->
                            val index = ruler.block(stop)
                            // A growing excerpt must never squeeze or move the ruler under a finger.
                            val clearance = with(density) { dockHeight.toDp() } + 68.dp * scale
                            val room = windowHeight - with(density) { headingHeight.toDp() } - clearance
                            document.blocks.getOrNull(index)?.let { block ->
                                if (room >= 56.dp * scale) Box(Modifier.padding(bottom = clearance).heightIn(max = room)) {
                                    NovelSeekPreview(block, ruler.offset(stop), compact = room < 92.dp * scale,
                                        modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth()
                                            .padding(horizontal = 20.dp)
                                            .background(colors.surface, RoundedCornerShape(16.dp))
                                            .padding(horizontal = 16.dp, vertical = 8.dp))
                                }
                            }
                        }
                        if (!compactEnd && nextAudio != null &&
                            !turning && !seeking && inspector == null && selectedImage == null && !toolsExpanded) {
                            val clearance = with(density) { dockHeight.toDp() } + 6.dp
                            NovelSpeechNext(nextAudio, interactive && canTurn,
                                Modifier.padding(bottom = clearance).widthIn(max = 560.dp).fillMaxWidth()
                                    .padding(horizontal = 14.dp).motionInputGate(interactive),
                                onContinue = { advance(true) }, onDismiss = speech::dismissEnd)
                        }
                        LiquidGlassSurface(backdrop, Modifier.onSizeChanged { dockHeight = it.height }
                            .windowInsetsPadding(dockInsets).widthIn(max = 820.dp)
                            .fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                            cornerRadius = 28.dp, role = GlassSurfaceRole.READING_DOCK, trackPointer = true,
                            softCard = true, preferSource = true) {
                            ReaderDockGroups(spreadChrome, Modifier.motionInputGate(interactive).readerControlContact(chromeContacts),
                                progress = {
                                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                                        val origin = returnPoint?.position
                                        val digits = document.blocks.size.toString().length
                                        val counterWidth = (36 + digits * 16).dp * scale
                                        val labelWidth = (92 + digits * 9 + if ((origin?.textOffset ?: 0) > 0) 92 else 0).dp * scale
                                        val minRuler = if (ruler.last == 0) 0.dp else 108.dp
                                        val extra = maxWidth - minRuler - if (origin != null) ReaderDockActionSize else 0.dp
                                        val cycleMatches = (currentFind?.matches?.size ?: 0) > 1 && extra >= ReaderDockActionSize * 2
                                        val left = extra - if (cycleMatches) ReaderDockActionSize * 2 else 0.dp
                                        val showPosition = document.blocks.isNotEmpty() && left >= counterWidth
                                        val showReturnLabel = left + ReaderDockActionSize >= counterWidth + labelWidth
                                        val canJump = interactive && active && !seeking && pendingJump == null &&
                                            inspector == null && !turning
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            if (showPosition) {
                                                // The seek bubble previews a destination. This counter stays at the saved position.
                                                Text("${readingBlock + 1} / ${lastIndex + 1}",
                                                    Modifier.width(counterWidth).padding(horizontal = 6.dp)
                                                        .semantics { contentDescription = "第 ${readingBlock + 1} 段，共 ${lastIndex + 1} 段" },
                                                    style = mangaMetricValueStyle(), color = colors.onSurfaceVariant, textAlign = TextAlign.Center,
                                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            if (ruler.last > 0) {
                                                key(seek) {
                                                    val currentStop = ruler.stop(readingBlock, cursor.offset)
                                                    val targetStop = pendingJump?.let { ruler.stop(it.target, it.offset) }
                                                    ReaderSeekBar(pendingSeek ?: (targetStop ?: currentStop).toFloat(),
                                                        onValueChange = ::changeSeek, onValueChangeFinished = ::finishSeek,
                                                        modifier = Modifier.weight(1f).onSizeChanged {
                                                            if (seek.width != 0 && seek.width != it.width && seeking) cancelSeek()
                                                            seek.width = it.width
                                                        }, label = "章内阅读进度",
                                                        enabled = interactive && seekEnabled && !inspectorMounted,
                                                        valueRange = 0f..ruler.last.toFloat(), paragraphCount = ruler.last + 1,
                                                        interactions = seek.interactions, currentPage = currentStop, collections = bookmarkMarks,
                                                        inspectionUnit = if (ruler.expanded) "格" else null,
                                                        valueLabel = { ruler.label(it.roundToInt()) },
                                                        previewContent = { stop ->
                                                            document.blocks.getOrNull(ruler.block(stop))?.let { block ->
                                                                NovelSeekPreview(block, ruler.offset(stop), compact = windowHeight < 480.dp * scale,
                                                                    modifier = Modifier.width(minOf(248.dp,
                                                                        (windowWidth - 52.dp).coerceAtLeast(48.dp))))
                                                            }
                                                        })
                                                }
                                            }
                                            if (cycleMatches) {
                                                NovelReaderAction(Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                                    if (desktop) "上一处匹配 · Shift+F3" else "上一处匹配", canJump) {
                                                    visitMatch(true)
                                                }
                                                NovelReaderAction(Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                                    if (desktop) "下一处匹配 · F3" else "下一处匹配", canJump) {
                                                    visitMatch(false)
                                                }
                                            }
                                            if (origin != null) {
                                                val label = "回到" + novelParagraphPosition(origin.readingBlock, origin.textOffset,
                                                    (document.blocks.getOrNull(origin.readingBlock) as? NovelBlock.Text)?.text?.length ?: 0)
                                                if (showReturnLabel) MotionTextButton(onClick = ::returnToReading, enabled = canJump,
                                                    modifier = Modifier.width(labelWidth), contentPadding = PaddingValues(horizontal = 4.dp)) {
                                                    Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                } else NovelReaderAction(Icons.Outlined.Undo,
                                                    if (desktop) "$label · Ctrl+Z" else label, canJump, onClick = ::returnToReading)
                                            }
                                        }
                                    }
                                }, actions = {
                                    val available = interactive && active && !seeking && chosen == null
                                    val navigation = available && !turning && !positionChanged && canTurn
                                    val stepping = available && speechAvailable && !toolsExpanded && !toolsPresent
                                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                                        val unit = ReaderDockActionSize
                                        val slots = (maxWidth / unit).toInt()
                                        val arrows = slots >= 3
                                        val directory = !audioControls || !arrows || slots >= 4
                                        val preferred = 42.dp + 34.dp * scale
                                        val rate = audioControls && compactTools && maxWidth >= unit * 3 + preferred + 60.dp * scale
                                        val room = maxWidth - (if (arrows) unit * 2 else 0.dp) -
                                            (if (directory) unit else 0.dp) - (if (rate) 60.dp * scale else 0.dp)
                                        val primary = minOf(preferred, room)
                                        val labelled = primary >= 12.dp + 44.dp * scale && scale <= 1.65f
                                        // Keep one action under the thumb even as the first utterance
                                        // starts, the voice is paused, or the final chapter is reached.
                                        val chooseChapter: @Composable () -> Unit = {
                                            NovelReaderAction(Icons.AutoMirrored.Outlined.MenuBook,
                                                (if (chapters == null || positionChanged) "完整目录" else "本卷选章") +
                                                    (if (keyboardReading) " · Ctrl+L" else ""),
                                                available && !turning, busy = loadingChoice != null,
                                                active = inspector == NovelInspector.CHAPTERS, onClick = ::showChapters)
                                        }
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically) {
                                            if (directory && audioControls) chooseChapter()
                                            if (arrows) {
                                                if (speech.playing) NovelReaderAction(Icons.Outlined.SkipPrevious,
                                                    if (keyboardReading) "上一句 · Ctrl+←" else "上一句",
                                                    stepping && speech.hasPrevious) { stepSpeech(true) }
                                                else {
                                                    val busy = loadingChoice == null && loadingChapterDirection < 0
                                                    NovelReaderAction(Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                                        if (busy) "正在读取上一章"
                                                        else onPrevious?.let { "上一章 · " + it.description } ?: "上一章",
                                                        navigation && onPrevious != null, busy = busy) {
                                                        onPrevious?.let { previous ->
                                                            if (canTurn && ownsPosition()) leave { previous.open(false) }
                                                        }
                                                    }
                                                }
                                            }
                                            if (!audioControls) chooseChapter()
                                            else {
                                                val follow = nextAudio != null && compactEnd
                                                val action = when {
                                                    follow -> "听下章"
                                                    speech.playing -> "暂停"
                                                    speechPaused -> "续听"
                                                    else -> "听书"
                                                }
                                                val description = when {
                                                    follow -> "继续听下一章，${nextAudio?.description.orEmpty()}"
                                                    !canNarrate -> "后面没有可朗读的正文"
                                                    speech.playing -> "暂停朗读"
                                                    speechPaused -> "从暂停处继续朗读"
                                                    else -> "从当前位置朗读"
                                                } + (if (!follow && keyboardReading) " · Ctrl+R" else "")
                                                val glyph = when {
                                                    follow -> Icons.Outlined.SkipNext
                                                    speech.playing -> Icons.Outlined.Pause
                                                    else -> Icons.Outlined.VolumeUp
                                                }
                                                val enabled = if (follow) navigation else available &&
                                                    (speech.playing || speechAvailable && canNarrate)
                                                val selectAudio: () -> Unit = { if (follow) advance(true) else toggleSpeech() }
                                                // A release from the last spoken word cannot opt into the next chapter.
                                                key(follow) {
                                                    if (labelled) MotionButton(selectAudio, enabled = enabled,
                                                        modifier = Modifier.width(primary).heightIn(min = unit)
                                                            .semantics { contentDescription = description },
                                                        colors = ButtonDefaults.buttonColors(containerColor = colors.primaryContainer,
                                                            contentColor = colors.onPrimaryContainer),
                                                        contentPadding = PaddingValues(horizontal = 4.dp)) {
                                                        if (!follow && primary >= preferred) {
                                                            Icon(glyph, null, Modifier.size(18.dp))
                                                            Spacer(Modifier.width(5.dp))
                                                        }
                                                        Text(action, style = MaterialTheme.typography.labelLarge,
                                                            fontWeight = FontWeight.SemiBold, maxLines = 1)
                                                    } else NovelReaderAction(glyph, description, enabled,
                                                        active = speech.playing || follow, onClick = selectAudio)
                                                }
                                            }
                                            if (arrows) {
                                                if (speech.playing) NovelReaderAction(Icons.Outlined.SkipNext,
                                                    if (keyboardReading) "下一句 · Ctrl+→" else "下一句",
                                                    stepping && speech.hasNext) { stepSpeech(false) }
                                                else if (onNext == null && !turning && onChapterRead != null && atChapterEnd && !cursor.reviewing) {
                                                    NovelReaderAction(Icons.Outlined.Check,
                                                        if (completed) "已请求追踪" else "记录读完",
                                                        navigation && !completed, onClick = ::completeChapter)
                                                } else {
                                                    val busy = loadingChoice == null && loadingChapterDirection > 0
                                                    NovelReaderAction(Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                                        if (busy) "正在读取下一章"
                                                        else onNext?.let { "下一章 · " + it.description } ?: "下一章",
                                                        navigation && onNext != null, busy = busy) { advance(false) }
                                                }
                                            }
                                            if (rate) MotionTextButton(changeRate, enabled = available && !turning,
                                                modifier = Modifier.width(60.dp * scale).heightIn(min = unit)
                                                    .semantics { contentDescription = "语速 ${speech.rateLabel}，点击切换" },
                                                contentPadding = PaddingValues(horizontal = 2.dp)) {
                                                Text(speech.rateLabel, style = MaterialTheme.typography.labelLarge
                                                    .copy(fontFeatureSettings = "tnum"), maxLines = 1)
                                            }
                                        }
                                    }
                                })
                        }
                    }
                }
            }
        }
        MotionDialog(visible = inspector != null && !canDock, onDismissRequest = { inspector = null },
            properties = DialogProperties(usePlatformDefaultWidth = false), onClosed = { dialogShowing = false }) {
            ReaderDialogSurface(Modifier.padding(horizontal = 16.dp).widthIn(max = 460.dp).fillMaxWidth(), backdrop) {
                inspectorContent()
            }
        }
        selectedImage?.let { visit ->
            key(visit) {
                NovelIllustrationGallery(chapterTitle, document, illustrationBlocks, visit.startPage,
                    sourceId, imageLimit, artworkAttached && active && !turning,
                    onDismiss = { if (selectedImage === visit) selectedImage = null },
                    onLocate = { index ->
                        if (active && !turning && selectedImage === visit && document.blocks.getOrNull(index) is NovelBlock.Image) {
                            selectedImage = null
                            jumpTo(index, preview = true)
                        }
                    })
            }
        }
    }
}

@Composable
private fun NovelChapterHeading(title: String, ink: Color, compact: Boolean, style: TextStyle, modifier: Modifier) {
    if (title.isBlank()) return
    Text(title, modifier.fillMaxWidth().padding(top = if (compact) 4.dp else 16.dp,
        bottom = if (compact) 14.dp else 24.dp).semantics { heading() }, color = ink, style = style)
}

@Composable
private fun NovelSpeechNext(
    next: NovelAdjacentChapter, enabled: Boolean, modifier: Modifier,
    onContinue: () -> Unit, onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.background(colors.surfaceContainerHigh, RoundedCornerShape(18.dp)).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        MotionTextButton(onClick = onContinue, enabled = enabled, modifier = Modifier.weight(1f)
            .heightIn(min = 52.dp).semantics { contentDescription = "继续听下一章，${next.description}" }) {
            Icon(Icons.Outlined.VolumeUp, null, Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text("继续听下一章", style = MaterialTheme.typography.labelLarge, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                Text(next.description, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        MotionIconButton(onDismiss, Modifier.size(48.dp), enabled = enabled, tooltip = "关闭继续朗读提示") {
            Icon(Icons.Outlined.Close, "关闭继续朗读提示", Modifier.size(18.dp))
        }
    }
}

@Composable
private fun NovelChapterEnd(
    ink: Color, offline: Boolean, busy: Boolean, onDirectory: () -> Unit,
    destination: NovelAdjacentChapter?, onNext: (() -> Unit)?, onRecord: (() -> Unit)?,
    onReview: (() -> Unit)?,
) {
    Column(Modifier.fillMaxWidth().padding(top = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (destination != null) Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("接下来 · ${destination.title}", color = ink, style = MaterialTheme.typography.titleSmall,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (destination.detail.isNotBlank()) Text(destination.detail, color = ink.copy(alpha = .82f),
                style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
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
                val action = onReview ?: onNext ?: onRecord
                if (action != null) MotionButton(onClick = action, enabled = !busy,
                    modifier = Modifier.weight(1f, fill = false).heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = if (compact) 10.dp else 16.dp, vertical = 8.dp)) {
                    val label = when {
                        busy -> "读取中"
                        onReview != null -> "核对进度"
                        onNext == null -> "记录读完"
                        offline -> "下一章 · 离线"
                        else -> "下一章"
                    }
                    Text(if (compact && offline && !busy && onReview == null && onNext != null) "下一章" else label,
                        Modifier.weight(1f, fill = false).semantics { contentDescription = label },
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (onReview == null && onNext != null && !compact)
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(20.dp))
                } else Text("本章完", color = ink.copy(alpha = .72f), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun NovelSeekPreview(block: NovelBlock, offset: Int, compact: Boolean, modifier: Modifier) {
    val excerpt = remember(block, offset) {
        when (block) {
            is NovelBlock.Image -> "章节插图"
            is NovelBlock.Text -> {
                val text = block.text
                val start = offset.coerceAtMost((text.length - 60).coerceAtLeast(0))
                val excerpt = text.substring(start, (start + 112).coerceAtMost(text.length))
                    .trimStart { it.isLowSurrogate() }.trimEnd { it.isHighSurrogate() }
                    .replace('\n', ' ').replace('\r', ' ').trim().ifBlank { "空白段落" }
                if (start > 0) "…$excerpt" else excerpt
            }
        }
    }
    val lines = if (compact) 1 else 2
    Text(excerpt, modifier.padding(bottom = 3.dp), color = MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
        minLines = lines, maxLines = lines, overflow = TextOverflow.Ellipsis)
}

private fun LazyListState.novelViewportHeight(): Float =
    (layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset).coerceAtLeast(1).toFloat()

private fun novelMatchPreview(text: String, match: NovelFindMatch, query: String, highlight: SpanStyle): AnnotatedString =
    buildAnnotatedString {
        var start = (match.start - 28).coerceAtLeast(0)
        if (start > 0 && text[start].isLowSurrogate()) start--
        var end = (start + 102).coerceAtMost(text.length)
        if (end < text.length && text[end].isLowSurrogate()) end--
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
    position: Int, offset: Int,
    onJump: (NovelFindMatch) -> Unit,
    onGoTo: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val matchHighlight = SpanStyle(color = colors.onTertiaryContainer, background = colors.tertiaryContainer)
    val focusedWindow = LocalWindowInfo.current.isWindowFocused
    var pressedMatch by remember(active, results, focusedWindow, focusRequest) { mutableStateOf<NovelFindMatch?>(null) }
    val nearest = results?.nearestIndex(position, offset) ?: 0
    val matches = results?.matches.orEmpty()
    val first = matches.getOrNull(nearest)
    val finding = rememberDelayedBusy(query.isNotBlank() && results == null)
    val requested = query.trim().toIntOrNull()
    val number = requested?.takeIf { it in 1..document.blocks.size }
    var pressedNumber by remember(active, number, focusedWindow, focusRequest) { mutableStateOf<Int?>(null) }
    val summary = when {
        query.isBlank() -> "本章共 ${document.blocks.size} 段，输入段号可直接跳转"
        results == null -> if (finding) "正在查找" else ""
        matches.isEmpty() && requested != null && number == null -> "未找到正文，段号范围 1–${document.blocks.size}"
        matches.isEmpty() && number != null -> "正文无匹配，可按段号跳转"
        matches.isEmpty() -> "本章没有匹配的正文"
        results.limited -> "仅列出前 ${matches.size} 处，请缩小查找范围"
        first?.index == position && first.start == offset -> "第 ${nearest + 1} 处 · 共 ${matches.size} 处"
        else -> "匹配到 ${matches.size} 处"
    }
    val input = LocalInputModeManager.current
    LaunchedEffect(active, focusRequest) {
        if (active) {
            withFrameNanos { }
            if (focus.requestFocus() && platformKind == PlatformKind.ANDROID &&
                input.inputMode != InputMode.Keyboard) keyboard?.show()
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max = 530.dp)) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val short = maxHeight < 300.dp * scale
        val tight = maxHeight < 188.dp * scale
        val showArrows = number == null || maxWidth >= 360.dp * scale
        Column(Modifier.fillMaxWidth().padding(horizontal = if (short) 10.dp else 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(if (short) 4.dp else 8.dp)) {
            if (!short) ReaderPanelHeading("章内查找", "关闭章内查找", onClose)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                CatalogueKeywordField(query, onQuery, hint = "查找正文或输入段号", enabled = active, focusRequester = focus,
                    modifier = Modifier.weight(1f), shortcut = handleKey@{ event ->
                        if ((event.key != Key.Enter && event.key != Key.NumPadEnter) || !active || !focusedWindow ||
                            event.isAltPressed || event.isShiftPressed || event.isMetaPressed) return@handleKey false
                        if (number != null && (event.isCtrlPressed || pressedNumber != null)) {
                            if (event.type == KeyEventType.KeyDown) pressedNumber = number
                            if (event.type == KeyEventType.KeyUp) {
                                val confirmed = pressedNumber == number
                                pressedNumber = null
                                if (confirmed) onGoTo(number - 1)
                            }
                            return@handleKey true
                        }
                        if (first == null || event.isCtrlPressed) return@handleKey false
                        if (event.type == KeyEventType.KeyDown) pressedMatch = first
                        if (event.type == KeyEventType.KeyUp) {
                            val confirmed = pressedMatch === first
                            pressedMatch = null
                            if (confirmed) onJump(first)
                        }
                        true
                    })
                if (short) NovelReaderAction(Icons.Outlined.Close, "关闭章内查找", active, onClick = onClose)
            }
            if (!tight || matches.isEmpty() || number != null || results?.limited == true) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (number != null) MotionTextButton(onClick = { onGoTo(number - 1) }, enabled = active,
                    modifier = Modifier.heightIn(min = 44.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("转到第 $number 段", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Column(Modifier.weight(1f).padding(horizontal = 4.dp, vertical = 4.dp)) {
                    Text(summary, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                        maxLines = if (short) 1 else 2, overflow = TextOverflow.Ellipsis)
                    if (!short && platformKind == PlatformKind.DESKTOP) {
                        val hint = if (number != null) "Ctrl+Enter 按段号跳转" else first?.let { "回车定位第 ${it.index + 1} 段" }
                        if (hint != null) Text(hint, color = colors.primary, style = MaterialTheme.typography.labelSmall)
                    }
                }
                if (results != null && matches.size > 1 && showArrows) {
                    NovelReaderAction(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "上一处匹配", active) {
                        results.neighbour(position, offset, true)?.let(onJump)
                    }
                    NovelReaderAction(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "下一处匹配", active) {
                        results.neighbour(position, offset, false)?.let(onJump)
                    }
                }
            }
            if (results != null && matches.isNotEmpty()) key(results.query) {
                val list = rememberLazyListState(initialFirstVisibleItemIndex = nearest)
                LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), state = list,
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(matches, key = { _, hit -> (hit.index.toLong() shl 32) or hit.start.toLong() }) { ordinal, match ->
                        val text = (document.blocks[match.index] as NovelBlock.Text).text
                        val preview = remember(match, text, results.query, matchHighlight) {
                            novelMatchPreview(text, match, results.query, matchHighlight)
                        }
                        NovelLocationRow(match.index, preview, active, current = position == match.index && offset == match.start,
                            compact = short, occurrence = ordinal + 1) { onJump(match) }
                    }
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
    active: Boolean,
    onJump: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val bookmarks = remember(document, bookmarkedPositions) {
        bookmarkedPositions.filter { document.blocks.getOrNull(it) is NovelBlock.Text }.sorted()
    }
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max = 530.dp)) {
        val short = maxHeight < 300.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        Column(Modifier.fillMaxWidth().padding(horizontal = if (short) 10.dp else 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val title = if (bookmarks.isEmpty()) "段落书签" else "段落书签 · ${bookmarks.size}"
            if (!short) ReaderPanelHeading(title, "关闭段落书签", onClose)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (currentParagraph != null && onBookmark != null) {
                    val bookmarked = currentParagraph in bookmarkedPositions
                    MotionButton(onClick = { onBookmark(currentParagraph, !bookmarked) }, enabled = active,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.primaryContainer,
                            contentColor = colors.onPrimaryContainer),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
                        Icon(if (bookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                            null, Modifier.size(18.dp))
                        Text((if (bookmarked) "移除书签" else "添加书签") + " · 第 ${currentParagraph + 1} 段",
                            Modifier.padding(start = 6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                } else if (short) Text(title, Modifier.weight(1f))
                if (short) NovelReaderAction(Icons.Outlined.Close, "关闭段落书签", active, onClick = onClose)
            }
            if (bookmarks.isEmpty()) Text("本章还没有书签", color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp))
            else {
                val nearby = bookmarks.binarySearch(currentParagraph ?: 0)
                val start = (if (nearby >= 0) nearby else -nearby - 1).coerceAtMost(bookmarks.lastIndex)
                val list = rememberLazyListState(initialFirstVisibleItemIndex = start)
                LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), state = list,
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(bookmarks, key = { it }) { index ->
                        val sample = remember(index) {
                            val text = (document.blocks[index] as NovelBlock.Text).text
                            AnnotatedString(text.take(100).trim() + if (text.length > 100) "…" else "")
                        }
                        NovelLocationRow(index, sample, enabled = active, current = index == currentParagraph,
                            compact = short) { onJump(index) }
                    }
                }
            }
        }
    }
}

@Composable
private fun NovelLocationRow(index: Int, text: AnnotatedString, enabled: Boolean, current: Boolean, compact: Boolean,
    occurrence: Int? = null, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Column(Modifier.fillMaxWidth().heightIn(min = ReaderDockActionSize).clip(RoundedCornerShape(10.dp))
        .background(if (current) colors.primary.copy(alpha = .095f) else colors.onSurface.copy(alpha = .035f))
        .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
        .motionPress(interaction, enabled = enabled, pressedScale = .99f)
        .padding(horizontal = 12.dp, vertical = if (compact) 6.dp else 12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        val label = listOfNotNull("第 ${index + 1} 段", occurrence?.let { "第 $it 处" }, "当前".takeIf { current })
            .joinToString(" · ")
        Text(label,
            color = if (current) colors.primary else colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        Text(text, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium,
            maxLines = if (compact) 2 else 3, overflow = TextOverflow.Ellipsis)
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
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val short = maxHeight < 320.dp * scale
            Column(Modifier.fillMaxWidth()) {
                if (!short) ReaderPanelHeading("阅读设置", "关闭阅读设置", onClose)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    FittedChoiceTabs(listOf("排版", "纸张与操作"), page, { page = it }, true, Modifier.weight(1f),
                        height = maxOf(44.dp, 32.dp * scale), treatment = MotionTabTreatment.Underline)
                    if (short) NovelReaderAction(Icons.Outlined.Close, "关闭阅读设置", true, onClick = onClose)
                }
            }
        }
        key(page) {
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())
                .padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(if (page == 0) 8.dp else 16.dp)) {
                if (saveFailed) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("阅读设置未能保存", Modifier.weight(1f), color = colors.error, style = MaterialTheme.typography.bodySmall)
                    MotionTextButton(onClick = { update(appearance) }) { Text("重试") }
                }
                // The stepper stays above the live sample so a larger font cannot
                // push its buttons away from the user's finger on repeated taps.
                if (page == 0) NovelSizeStepper(appearance.textSize) { update(appearance.copy(textSize = it)) }
                val shape = RoundedCornerShape(12.dp)
                Box(Modifier.fillMaxWidth().background(novelPaper(appearance.theme), shape)
                    .border(1.dp, colors.outlineVariant, shape).padding(16.dp)) {
                    Text(sample.trim(), color = novelInk(appearance.theme),
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontFamily = if (appearance.serif) FontFamily.Serif else MaterialTheme.typography.bodyLarge.fontFamily,
                            fontSize = appearance.textSize.sp,
                            textAlign = if (appearance.justify) TextAlign.Justify else TextAlign.Start,
                            lineHeight = (appearance.textSize * (1.6f + appearance.leading * .23f)).sp,
                            textIndent = TextIndent(firstLine = if (appearance.indent) (appearance.textSize * 2).sp else 0.sp)),
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (page == 0) {
                    NovelTypeChoice("字体", if (appearance.serif) 1 else 0, listOf("默认", "衬线")) {
                        update(appearance.copy(serif = it == 1))
                    }
                    NovelTypeChoice("行距", appearance.leading, novelLineSpacings) {
                        update(appearance.copy(leading = it))
                    }
                    NovelTypeChoice("段距", appearance.paragraphGap, novelLineSpacings) {
                        update(appearance.copy(paragraphGap = it))
                    }
                    NovelTypeChoice("对齐", if (appearance.justify) 1 else 0, listOf("自然", "两端")) {
                        update(appearance.copy(justify = it == 1))
                    }
                    NovelTypeChoice("正文宽度", appearance.lineWidth, listOf("窄", "适中", "宽")) {
                        update(appearance.copy(lineWidth = it))
                    }
                    ReaderToggle("首行缩进", appearance.indent, "为没有前导空格的段落缩进两字。") {
                        update(appearance.copy(indent = it))
                    }
                    val defaults = appearance.copy(textSize = 18, leading = 1, paragraphGap = 1, lineWidth = 1,
                        serif = false, indent = false, justify = false)
                    MotionTextButton(onClick = { update(defaults) }, enabled = defaults != appearance,
                        modifier = Modifier.align(Alignment.End).heightIn(min = 44.dp)) {
                        Text("恢复默认排版")
                    }
                } else {
                    NovelPaperSwatches(appearance.theme) { update(appearance.copy(theme = it)) }
                    ReaderToggle("滚动时隐藏工具栏", appearance.autoHide,
                        if (platformKind == PlatformKind.DESKTOP) "移动到窗口上沿或下沿可重新显示。"
                        else "轻点正文中间可重新显示。") { update(appearance.copy(autoHide = it)) }
                    ReaderToggle("屏幕翻页", appearance.screenPaging, "轻点左右两侧或横向滑动翻一屏。点中间显示工具栏，纵向仍可滚动。") {
                        update(appearance.copy(screenPaging = it))
                    }
                    if (appearance.screenPaging) ReaderToggle("仿真翻页", appearance.paperTurn,
                        if (novelPaperTurnAllowed()) "翻屏时显示纸页卷边，竖向拖动和滚轮仍可连续滚动。"
                        else "当前辅助功能设置已暂停卷页动效。") {
                        update(appearance.copy(paperTurn = it))
                    }
                    if (platformKind == PlatformKind.DESKTOP) Text(
                        "空格翻一屏，Shift+空格向前翻。Ctrl+L 选章。Ctrl+D 切换书签。Ctrl+F 查找正文或输入段号。F3 下一处，Shift+F3 上一处。Ctrl+Z 回到跳转前。",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    if (platformKind == PlatformKind.DESKTOP) Text(
                        (if (windowsPlatform) "Ctrl+R 开始或暂停朗读。朗读时 Ctrl+← / → 切换句子。" else "") +
                            "Ctrl+I 看本章插图，Z 放大或还原。",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    if (platformKind == PlatformKind.ANDROID) ReaderToggle("保持常亮", appearance.keepScreenOn) {
                        update(appearance.copy(keepScreenOn = it))
                    }
                }
            }
        }
    }
}

@Composable
private fun NovelSizeStepper(size: Int, choose: (Int) -> Unit) {
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val steps = maxWidth >= ReaderDockActionSize * 2 + 66.dp * scale
        val values = remember(steps, size) {
            if (steps) (novelSizePresets + size).distinct().sorted() else novelTextSizes.toList()
        }
        val menuWidth = (76.dp * scale).coerceAtMost(if (steps) maxWidth - ReaderDockActionSize * 2 else maxWidth)
        val stack = maxWidth < menuWidth + 58.dp * scale + (if (steps) ReaderDockActionSize * 2 else 0.dp)
        val heading: @Composable (Modifier) -> Unit = { modifier ->
            Text("字号", modifier, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        }
        Column(Modifier.fillMaxWidth()) {
            if (stack) heading(Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center) {
                if (!stack) heading(Modifier.weight(1f))
                if (steps) NovelReaderAction(Icons.Outlined.Remove, "减小字号", size > novelTextSizes.first) {
                    choose((size - 1).coerceIn(novelTextSizes))
                }
                ChoiceMenu(values.map(Int::toString), values.indexOf(size), { choose(values[it]) }, true,
                    Modifier.width(menuWidth), captions = values.map { "字号 $it" }, height = 44.dp * scale)
                if (steps) NovelReaderAction(Icons.Outlined.Add, "增大字号", size < novelTextSizes.last) {
                    choose((size + 1).coerceIn(novelTextSizes))
                }
            }
        }
    }
}

@Composable
private fun NovelTypeChoice(label: String, selection: Int, options: List<String>, choose: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val controls: @Composable (Modifier) -> Unit = { modifier ->
        FittedChoiceTabs(options, selection, choose, true, modifier, height = 44.dp * scale,
            treatment = MotionTabTreatment.Underline, indicator = colors.primary, fontSize = 14.sp)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 316.dp * scale) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.width(80.dp * scale), style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                controls(Modifier.weight(1f))
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label, style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                controls(Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun NovelPaperSwatches(theme: ReaderTheme?, choose: (ReaderTheme?) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val labels = listOf("应用", "纸白", "暖色", "夜间")
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val columns = if (maxWidth >= 24.dp + maxOf(46.dp, 32.dp * scale) * 4) 4 else 2
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            novelReadingThemes.indices.chunked(columns).forEach { indices ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    indices.forEach { index ->
                        val candidate = novelReadingThemes[index]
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
    val tint = when {
        !enabled && !busy -> colors.onSurface.copy(alpha = .38f)
        active || busy -> colors.primary
        else -> colors.onSurfaceVariant
    }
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
internal fun rememberNovelIllustrationRequest(
    image: NovelBlock.Image,
    sourceId: String,
    preview: IntSize,
    attempt: Int = 0,
    failure: MutableState<Boolean>? = null,
    attached: Boolean = true,
): ImageRequest? {
    val context = LocalMangaContext.current
    val motion = LocalMotionEnabled.current
    // Only a user retry may bypass an existing entry. A later resize of a
    // successful retry should reuse the fresh original like a normal request.
    val refresh = remember(image, sourceId, attempt) { mutableStateOf(attempt > 0) }
    if (!attached) return null
    return remember(context, image, sourceId, preview, attempt, motion, failure) {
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
            .size(preview.width, preview.height).scale(Scale.FIT).crossfade(if (motion) MangaMotion.Quick else 0)
            .apply {
                if (refresh.value) {
                    memoryCachePolicy(CachePolicy.WRITE_ONLY)
                    if (address != null) diskCachePolicy(CachePolicy.WRITE_ONLY)
                }
                if (failure != null || attempt > 0) listener(
                    // A retry belongs to one actual load, not every later attachment
                    // of the same pager cell after backgrounding or a resize.
                    onStart = { refresh.value = false },
                    onError = { _, _ -> failure?.value = true },
                )
            }
            .build()
    }
}

@Composable
private fun NovelIllustration(
    image: NovelBlock.Image, sourceId: String, limit: IntSize, ink: Color, windowHeight: Dp,
    number: Int, count: Int, list: LazyListState, index: Int, attached: Boolean, interactive: Boolean, onOpen: () -> Unit,
) {
    var attempt by remember(image, sourceId) { mutableIntStateOf(0) }
    // LazyColumn also composes off-screen neighbours. Measure their exact slots
    // without creating requests or assigning them visible reader priority.
    val visible by remember(list, index) {
        derivedStateOf(structuralEqualityPolicy()) {
            val layout = list.layoutInfo
            layout.visibleItemsInfo.any { it.index == index && it.offset < layout.viewportEndOffset &&
                it.offset + it.size > layout.viewportStartOffset }
        }
    }
    val shown = attached && visible
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val viewport = with(density) { readerDecodeViewport(maxWidth.roundToPx(), 560.dp.roundToPx()) }
        val preview = readerPreviewSize(viewport.width, viewport.height, limit.width, limit.height)
        // An off-screen measurement, a failed request and the decoded image all
        // reserve the same height. Never let a decoder move the paragraph below.
        val reservedHeight = (maxWidth * 1.22f).coerceIn(150.dp, minOf(560.dp, windowHeight * .68f).coerceAtLeast(150.dp))
        val wide = maxWidth >= 220.dp * density.fontScale.coerceAtLeast(1f)
        key(image, sourceId, attempt) {
            var displayReady by remember(preview, shown) { mutableStateOf(false) }
            var failed by remember(preview) { mutableStateOf(false) }
            val decode = shown && !failed && (interactive || displayReady)
            val request = rememberNovelIllustrationRequest(image, sourceId, preview, attempt, attached = decode)
            val invalid = decode && request == null
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(reservedHeight), contentAlignment = Alignment.Center) {
                    if (request != null) {
                        AsyncImage(request, "本章第 ${number} 张插图，共 ${count} 张", modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit, onSuccess = { displayReady = true },
                            onError = { displayReady = false; failed = true })
                        if (rememberDelayedBusy(!displayReady))
                            MotionBusyIndicator(Modifier.size(22.dp).semantics { contentDescription = "正在载入插图" },
                                color = ink, strokeWidth = 2.dp)
                    } else if (interactive && !attached) {
                        Text("账号或线路已变化，请返回目录后重新打开插图。", Modifier.padding(12.dp),
                            color = ink, style = MaterialTheme.typography.bodySmall)
                    } else if (failed) Text("插图读取失败", color = ink, style = MaterialTheme.typography.bodySmall)
                    else if (invalid) Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(36.dp), tint = ink)
                }
                MotionTextButton(onClick = { if (failed) attempt++ else if (displayReady) onOpen() },
                    enabled = shown && interactive && (failed || displayReady), modifier = Modifier.heightIn(min = 48.dp)) {
                    if (wide) {
                        Icon(if (failed || invalid) Icons.Outlined.ErrorOutline else Icons.Outlined.ZoomIn, null,
                            Modifier.size(17.dp), tint = ink)
                        Spacer(Modifier.width(6.dp))
                    }
                    val caption = when {
                        interactive && !attached -> "已停止载入"
                        invalid -> "插图地址不可用"
                        failed -> "重试插图"
                        displayReady -> "放大插图"
                        else -> "正在载入"
                    }
                    Text(if (wide && count > 1) "$number / $count · $caption" else caption, color = ink,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

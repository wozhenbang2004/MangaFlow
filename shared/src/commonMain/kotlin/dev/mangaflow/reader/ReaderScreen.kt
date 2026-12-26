@file:OptIn(me.saket.telephoto.ExperimentalTelephotoApi::class)

package dev.mangaflow.reader

import dev.mangaflow.ui.MangaFormField
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import me.saket.telephoto.zoomable.ZoomableState
import me.saket.telephoto.zoomable.rememberZoomableState
import me.saket.telephoto.zoomable.zoomable
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import dev.mangaflow.storage.swipeRightForNext

import dev.mangaflow.typography.MangaFontScene
import dev.mangaflow.ui.mangaFontFamily
import dev.mangaflow.ui.chapterGroupLabel
import dev.mangaflow.ui.mangaNumberText
import dev.mangaflow.ui.ChapterSourceLogo
import dev.mangaflow.enhancement.*
import dev.mangaflow.enhancement.ui.EnhancementCenterPanel
import androidx.compose.material.icons.rounded.AutoAwesome
import dev.mangaflow.ui.motion.MotionSlider

import dev.mangaflow.data.chapterSourceMangaId
import dev.mangaflow.data.SourceKeys
import dev.mangaflow.data.ReaderSourceStandby
import dev.mangaflow.data.ReaderSourceStandbyPhase
import dev.mangaflow.data.sources.JmPageLimit
import dev.mangaflow.data.sources.JmPageLimitExceeded
import dev.mangaflow.data.sources.materializeJmPage
import dev.mangaflow.data.sources.prefetchJmPage
import dev.mangaflow.data.plugins.resolveScriptPage
import dev.mangaflow.data.plugins.materializeScriptPage
import dev.mangaflow.data.plugins.prefetchScriptPage
import dev.mangaflow.data.plugins.invalidateScriptImage
import dev.mangaflow.data.plugins.discardFailedScriptImage

import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.MangaLayout
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.ChapterSearchField
import dev.mangaflow.ui.rememberMatchingChapters
import dev.mangaflow.ui.rememberPagerItems
import dev.mangaflow.platform.LocalWindowFullscreen
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.windowsPlatform
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.safeDrawing

import dev.mangaflow.ui.motion.BackHandler
import dev.mangaflow.ui.motion.MotionBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Source
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import dev.mangaflow.ui.motion.MotionBusyIndicator as CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import dev.mangaflow.ui.motion.MotionTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.DontMemoize
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import dev.mangaflow.platform.LocalMangaContext as LocalContext
import dev.mangaflow.platform.imagePlatformContext
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.storage.StorageFile
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import coil3.compose.AsyncImage
import coil3.compose.asPainter
import coil3.annotation.ExperimentalCoilApi
import coil3.decode.BlackholeDecoder
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.Disposable
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.crossfade
import coil3.size.Scale
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.glass.LocalDesktopLiveGlass
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.data.Chapter
import dev.mangaflow.data.ChapterSemantics
import dev.mangaflow.data.ChapterVariant
import dev.mangaflow.data.CopyCommunityRepository
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.data.Page
import dev.mangaflow.data.sourceDisplayName
import dev.mangaflow.storage.DownloadEntry
import dev.mangaflow.storage.ReadingProgress
import dev.mangaflow.storage.BodySourceRegistry
import dev.mangaflow.storage.DownloadStorageException
import dev.mangaflow.storage.DownloadStatus
import dev.mangaflow.storage.DownloadStore
import dev.mangaflow.storage.DownloadProgress
import dev.mangaflow.experience.*
import dev.mangaflow.storage.DownloadStore.Companion.LOCAL_SOURCE_URL
import dev.mangaflow.storage.LibraryStore
import dev.mangaflow.storage.PageCollection
import dev.mangaflow.storage.PrivateChapterKey
import dev.mangaflow.storage.ReaderPreferences
import dev.mangaflow.reader.panels.GuidedPanelReader
import dev.mangaflow.reader.panels.PanelEngine
import dev.mangaflow.reader.panels.PanelReadingAvailable
import dev.mangaflow.reader.panels.PanelModelsDialog
import dev.mangaflow.reader.panels.panelLayoutKey
import dev.mangaflow.storage.ReaderTheme
import dev.mangaflow.storage.ReadingMode
import dev.mangaflow.ui.LiquidGlassSurface
import dev.mangaflow.ui.LibraryRestoreStatus
import dev.mangaflow.ui.ChapterReadMark
import dev.mangaflow.ui.PopupAnchor
import dev.mangaflow.ui.ChapterDownloadMark
import dev.mangaflow.ui.chapterDownloadLabel
import dev.mangaflow.ui.chapterTitlesNeedRoom
import dev.mangaflow.ui.detailReadingFraction
import dev.mangaflow.ui.detailReadingPage
import dev.mangaflow.ui.detailReadingPercent
import dev.mangaflow.ui.CompactGlassPopover
import dev.mangaflow.ui.ChapterSourcePicker
import dev.mangaflow.ui.ReaderSourceStack
import dev.mangaflow.ui.CompactMenuAction
import dev.mangaflow.ui.DesktopIconTooltip
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.rememberChapterPositions
import dev.mangaflow.ui.GlassSurfaceRole
import dev.mangaflow.ui.motion.BottomPullLoadState
import dev.mangaflow.ui.motion.bottomPullLoad
import dev.mangaflow.ui.motion.rememberBottomPullLoadState
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.rememberFeelFeedback
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.MotionDialog
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.GlyphMotion
import dev.mangaflow.ui.motion.desktopGlyphMotion
import dev.mangaflow.ui.motion.MotionSwap
import dev.mangaflow.ui.CompactDownloadIcon
import dev.mangaflow.ui.CompactDownloadState
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.MotionTabContent
import dev.mangaflow.ui.motion.rememberDelayedBusy
import kotlin.math.roundToInt
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import dev.mangaflow.reader.ReaderZoomableImage as ZoomableAsyncImage
import dev.mangaflow.reader.rememberReaderImageState as rememberZoomableImageState

/** Only policy fields that change the reader's behavior belong to its root composition. */
private data class ReaderBehaviorBudget(
    val standbySources: Int,
    val crossChapter: Boolean,
    val nextChapterPages: Int,
    val recovery: ReaderRecoveryPreferences,
    val enhancementAhead: Int,
    val enhancementProtected: Boolean,
)

private fun ExperienceBudget.readerBehaviorBudget() = ReaderBehaviorBudget(
    standbySources, crossChapter,
    // The requested size of the next chapter is independent of when to begin fetching it.
    if (runtime.nextChapterPages == Int.MAX_VALUE) goal.prefetchAhead.coerceAtLeast(1) else runtime.nextChapterPages,
    recovery, prefetchAhead, protections.isNotEmpty(),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReaderScreen(
    manga: Manga,
    chapters: List<Chapter>,
    initialChapterId: String,
    initialCollection: PageCollection? = null,
    repository: MangaRepository,
    libraryStore: LibraryStore,
    downloadStore: DownloadStore,
    communityRepository: CopyCommunityRepository,
    reviewRepository: dev.mangaflow.data.ReviewRepository,
    onBack: () -> Unit,
    adultProfile: Boolean = false,
    adultSourceIds: Set<String> = emptySet(),
    onRequestNotificationPermission: () -> Unit = {},
    onChapterVisible: (Manga, Chapter) -> Unit = { _, _ -> },
    onReadingProgress: (Manga, Chapter, Int, Int) -> Unit = { _, _, _, _ -> },
    onNearChapterEnd: (Manga, Chapter) -> Unit = { _, _ -> },
    chaptersLoading: Boolean = false,
    chaptersError: String? = null,
    onRetryChapters: () -> Unit = {},
    active: Boolean = true,
    startAtBeginning: Boolean = false,
    onReadVariant: (Chapter, ChapterVariant, Int, Int) -> Unit = { _, _, _, _ -> },
    onQuickReadVariant: (Chapter, ChapterVariant, Int, Int) -> Unit = { _, _, _, _ -> },
    sourceSwitchName: String = "",
    onSetPreferredSource: (String) -> Unit = {},
    onClearChapterSource: (Chapter) -> Unit = {},
    onCancelSourceSelection: () -> Unit = {},
    sourceLoading: Boolean = false,
    sourceError: String? = null,
    initialPageIndex: Int? = null,
    sourceResumePolicy: String = "ask",
    onSourceResumePolicy: (String) -> Unit = {},
    sourceStandbys: List<ReaderSourceStandby> = emptyList(),
    standbyAvailability: dev.mangaflow.data.ReaderSourceStandbyAvailability = dev.mangaflow.data.ReaderSourceStandbyAvailability(),
    nextChapterPreparation: dev.mangaflow.data.ReaderNextChapterPreparation? = null,
    onWarmSourceStandbys: (Chapter, Int, Int, Int) -> Unit = { _, _, _, _ -> },
    onRetryStandby: (Chapter, String) -> Unit = { _, _ -> },
    onRescueSourceStandbys: (Chapter, Boolean) -> Unit = { _, _ -> },
    onVerifiedSourceSwitch: (Chapter, ChapterVariant, Int, String) -> Unit = { _, _, _, _ -> },
    canUndoSourceSwitch: Boolean = false,
    onUndoSourceSwitch: () -> Unit = {},
    onPrefetchPageFailed: (Chapter, Page) -> Unit = { _, _ -> },
    onCancelSourceStandbys: () -> Unit = {},
    desktopFindRequest: Int = 0,
    onDesktopFindHandled: (Int) -> Unit = {},
    downloadedRead: DownloadedMangaReadTarget? = null,
    offlineSourceRegistry: BodySourceRegistry? = null,
    sourceSwitchRequest: Long = 0L,
    onDismissSourceSwitch: (Long) -> Unit = { onCancelSourceSelection() },
) {
    val libraryReady by libraryStore.ready.collectAsStateWithLifecycle()
    val adultImageContext = LocalContext.current
    val experience = remember(adultImageContext) { ExperiencePolicyStore.get(adultImageContext) }
    val readerBudget = remember(experience) {
        experience.state.map { it.readerBehaviorBudget() }.distinctUntilChanged()
    }
    val experienceBudget by readerBudget.collectAsStateWithLifecycle(
        initialValue = experience.state.value.readerBehaviorBudget(),
    )
    if (!libraryReady) {
        BackHandler(enabled = active, onBack = onBack)
        LibraryRestoreStatus(libraryStore)
        return
    }
    var chapterId by rememberSaveable(manga.id, initialChapterId, initialCollection?.key) { mutableStateOf(initialChapterId) }
    var collectionPresentation by rememberSaveable(manga.id, initialCollection?.key) { mutableStateOf(initialCollection != null) }
    var collectionPositionApplied by rememberSaveable(manga.id, initialCollection?.key) { mutableStateOf(false) }
    val presentedCollection = initialCollection?.takeIf { collectionPresentation && it.chapter.id == chapterId }
    val globalPreferences by libraryStore.preferences.collectAsStateWithLifecycle()
    val mangaPreferences by libraryStore.mangaPreferences.collectAsStateWithLifecycle()
    val savedPreferences = remember(globalPreferences, mangaPreferences, manga.id) {
        (mangaPreferences[manga.id] ?: globalPreferences).copy(pageTurnGesture = globalPreferences.pageTurnGesture)
    }
    var collectionLayout by remember(manga.id, initialCollection?.key) { mutableStateOf<ReaderPreferences?>(null) }
    val preferences = remember(savedPreferences, presentedCollection, collectionLayout) {
        val layout = presentedCollection?.let {
            savedPreferences.copy(mode = collectionLayout?.mode ?: it.mode,
                doublePage = collectionLayout?.doublePage ?: it.spread,
                coverAlone = collectionLayout?.coverAlone ?: it.coverAlone)
        } ?: savedPreferences
        if (PanelReadingAvailable) layout else layout.copy(panelEngine = PanelEngine.OFF, panelLearnedOrder = false)
    }
    val pageCollections by libraryStore.pageCollections.collectAsStateWithLifecycle()
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val readerForeground = active && lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    DisposableEffect(experience, readerForeground) {
        val release = if (readerForeground) experience.startReading() else ({})
        onDispose { release() }
    }
    var restartPending by rememberSaveable(manga.id, initialChapterId, initialCollection?.key) {
        mutableStateOf(startAtBeginning && initialCollection == null)
    }
    var sourcePagePending by rememberSaveable(manga.id, initialChapterId, initialPageIndex, initialCollection?.key) {
        mutableStateOf(initialPageIndex != null && initialCollection == null)
    }
    LaunchedEffect(chapterId) {
        if (initialCollection?.chapter?.id != chapterId) collectionPresentation = false
    }
    val chapter = remember(chapters, chapterId, manga.id, libraryStore) {
        chapters.firstOrNull { it.id == chapterId }
            ?: Chapter(chapterId, libraryStore.progressFor(manga.id)?.takeIf { it.chapterId == chapterId }?.chapterTitle ?: "正在阅读", 0)
    }
    val chapterRead = downloadedRead?.takeIf { it.appliesTo(manga, chapter) }
    val latestChapterRead by rememberUpdatedState(chapterRead)
    val chapterDownload = remember(downloadStore, manga.id, chapterId) { downloadStore.observeChapter(manga.id, chapterId) }
    val initialDownload = remember(downloadStore, manga.id, chapterId) {
        downloadStore.entries.value.firstOrNull { it.manga.id == manga.id && it.chapter.id == chapterId }
    }
    val activeDownload by chapterDownload.collectAsStateWithLifecycle(initialValue = initialDownload)
    val exactDownload = chapterRead?.let { read -> activeDownload?.takeIf(read::matches) }
    val lostExactDownload = chapterRead != null && exactDownload == null
    val localImport = manga.sourceUrl == LOCAL_SOURCE_URL
    val discussionState = if (!adultProfile) rememberChapterDiscussionState(manga, chapter, communityRepository, reviewRepository) else null
    val privateDiscussionKey = if (adultProfile && !localImport) remember(manga.id, chapter, adultSourceIds) {
        PrivateChapterKey.from(manga, chapter, adultSourceIds)
    } else null
    val privateDiscussion = privateDiscussionKey?.let { rememberPrivateChapterDiscussionState(it) }
    val commentsAvailable = !localImport && (discussionState != null || privateDiscussion != null)
    val siblings = remember(chapters, chapter, chaptersLoading, chaptersError) {
        ChapterSemantics.readingSequence(chapters, chapter,
            catalogComplete = !chaptersLoading && chaptersError == null)
    }
    val hasMultipleGroups = remember(chapters) { chapters.map(Chapter::group).distinct().size > 1 }
    val chapterIndex = remember(siblings, chapterId) { siblings.indexOfFirst { it.id == chapterId } }
    var retry by remember(chapterId) { mutableIntStateOf(0) }
    var currentPageRetrySerial by remember(chapterId) { mutableIntStateOf(0) }
    var currentPageRetryIndex by remember(chapterId) { mutableIntStateOf(-1) }
    var pages by remember(chapterId, chapterRead, lostExactDownload) { mutableStateOf<List<Page>>(emptyList()) }
    var loading by remember(chapterId, chapterRead, lostExactDownload) { mutableStateOf(true) }
    var error by remember(chapterId, chapterRead, lostExactDownload) { mutableStateOf<String?>(null) }
    val chapterLoadAttempt = remember(manga.id, chapterId, chapter.sourceId, chapter.sourceMangaId,
        retry, initialCollection?.key, initialPageIndex, chapterRead, lostExactDownload) { ReaderLoadAttempt() }
    val latestChapterLoadAttempt by rememberUpdatedState(chapterLoadAttempt)
    var chapterLoadStage by remember(chapterLoadAttempt) { mutableStateOf("检查本机章节") }
    var chapterSlowLoading by remember(chapterLoadAttempt) { mutableStateOf(false) }
    var chapterWaitClock by remember(chapterLoadAttempt) { mutableStateOf<TimeMark?>(null) }
    DisposableEffect(chapterLoadAttempt) { onDispose { chapterLoadAttempt.active = false } }
    var pageIndex by remember(chapterId) { mutableIntStateOf(0) }
    // Pixel offsets are a resume cursor, not UI state. Publishing every scroll delta
    // here used to recompose ReaderScreen and ChapterPages for every animation frame.
    val cursor = remember(chapterId) { ReaderCursor() }
    var targetLocation by remember(chapterId) { mutableStateOf<ReaderReturnLocation?>(null) }
    var deferredStripJump by remember(chapterId) { mutableStateOf<ReaderDeferredStripJump?>(null) }
    val targetPage = targetLocation?.pageIndex
    var returnLocation by remember(chapterId) { mutableStateOf<ReaderReturnLocation?>(null) }
    var showPageNavigator by remember(chapterId) { mutableStateOf(false) }
    var numbersOnly by rememberSaveable(manga.id) { mutableStateOf(false) }
    var pageFocusRequest by remember(chapterId) { mutableIntStateOf(0) }
    var showReaderActions by remember(chapterId) { mutableStateOf(false) }
    var readerActionsPresent by remember(chapterId) { mutableStateOf(false) }
    var sourcePickerRequest by remember(manga.id) { mutableStateOf<ReaderSourcePickerRequest?>(null) }
    // The source fan leaves the actual progress-row stack (or the visible error action).
    // ChapterSourcePicker retains this screen-coordinate origin through its closing flight.
    var sourceTriggerAnchor by remember(chapterId) { mutableStateOf<Rect?>(null) }
    var sourceCloseRequested by remember(manga.id) { mutableStateOf(false) }
    var sourcePickerPresent by remember(manga.id) { mutableStateOf(false) }
    val sourcePickerBlocking = sourcePickerRequest != null || sourcePickerPresent
    val canChooseSource = !localImport && chapter.variants.size > 1
    val alternativeSources = remember(chapter.id, chapter.variants) {
        chapter.variants.filterNot { it.storageId == chapter.id }.distinctBy { it.storageId }
    }
    val pageRecoverySources = if (chapterRead == null) alternativeSources else emptyList()
    val currentSourceName = chapter.variants.firstOrNull { it.storageId == chapter.id }?.sourceName
    val sourceSwitchWait = remember(sourceLoading, sourceSwitchName, sourceSwitchRequest) { ReaderLoadAttempt() }
    var controlsVisible by rememberSaveable { mutableStateOf(false) }
    val fullscreen = LocalWindowFullscreen.current
    val immersive = fullscreen?.active == true
    val windowGlass = LocalDesktopLiveGlass.current && !immersive
    val hideAmbientChrome = immersive && !controlsVisible
    var bottomControlsHeightPx by remember { mutableIntStateOf(0) }
    var topControlsHeightPx by remember { mutableIntStateOf(0) }
    var readerStatusInspecting by remember(chapterId) { mutableStateOf(false) }
    var readerStatusOpen by remember(chapterId) { mutableStateOf(false) }
    var restoreStatusFocus by remember(chapterId) { mutableStateOf(false) }
    val statusControlFocus = remember { FocusRequester() }
    val placementFlow = remember(experience) { experience.overrides.map { it.readerStatusPlacement }.distinctUntilChanged() }
    val statusPlacement by placementFlow.collectAsStateWithLifecycle(initialValue = experience.overrides.value.readerStatusPlacement)
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showEnhancement by rememberSaveable { mutableStateOf(false) }
    var comparisonTarget by remember(chapterId) { mutableStateOf<ReaderComparisonTarget?>(null) }
    val enhancementDivider = remember(chapterId) { mutableFloatStateOf(.5f) }
    var showPanelModels by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (!PanelReadingAvailable) showPanelModels = false }
    var showComments by remember(chapterId) { mutableStateOf(false) }
    val discussionButton = remember(chapterId) { PopupAnchor() }
    val discussionEnd = remember(chapterId) { PopupAnchor() }
    var discussionOrigin by remember(chapterId) { mutableStateOf<Rect?>(null) }
    fun openDiscussion(anchor: PopupAnchor) {
        discussionOrigin = anchor.bounds()
        showComments = true
    }
    LaunchedEffect(commentsAvailable) { if (!commentsAvailable) showComments = false }
    var showSpreadAdjustment by remember(chapterId) { mutableStateOf(false) }
    var manualSingles by remember(manga.id, chapterId, presentedCollection?.key) {
        mutableStateOf(presentedCollection?.singlePages ?: libraryStore.spreadSinglesFor(manga.id, chapterId))
    }
    var atChapterEnd by remember(chapterId, preferences.mode == ReadingMode.VERTICAL, preferences.doublePage, preferences.coverAlone, manualSingles,
        preferences.panelLayoutKey) {
        mutableStateOf(false)
    }
    var chapterChangeRequested by remember(chapterId) { mutableStateOf(false) }
    var showChapters by rememberSaveable { mutableStateOf(false) }
    var chapterDetails by rememberSaveable(manga.id) { mutableStateOf<Boolean?>(null) }
    var chaptersQuery by rememberSaveable(manga.id) { mutableStateOf("") }
    var handledFindRequest by rememberSaveable(manga.id) { mutableIntStateOf(0) }
    var focusReadingAfterSelection by remember(manga.id) { mutableStateOf(false) }
    val desktop = platformKind == PlatformKind.DESKTOP
    val readerWindow = LocalMangaWindow.current
    val readerFontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val dockedPanels = desktop && readerWindow.width >= 960.dp * readerFontScale &&
        readerWindow.height >= 480.dp
    val panelWidth = (if (readerWindow.width >= 1280.dp * readerFontScale) 336.dp else 304.dp) * readerFontScale
    val inspectorOpen = showSettings || showChapters || showPageNavigator
    val panelBlocksReading = !dockedPanels && (showSettings || showChapters)
    val pageNavigatorBlocking = showPageNavigator && !dockedPanels
    var retainedInspector by remember { mutableStateOf(ReaderInspector.CHAPTERS) }
    val inspector = when {
        showSettings -> ReaderInspector.SETTINGS
        showPageNavigator -> ReaderInspector.PAGES
        showChapters -> ReaderInspector.CHAPTERS
        else -> retainedInspector
    }
    SideEffect { if (inspectorOpen) retainedInspector = inspector }
    val titleInteraction = remember { MutableInteractionSource() }
    val toolsInteraction = remember { MutableInteractionSource() }
    val bottomChromeInteraction = remember { MutableInteractionSource() }
    val chromeContacts = remember { MutableInteractionSource() }
    val chromePressed by chromeContacts.collectIsPressedAsState()
    val titleHovered by titleInteraction.collectIsHoveredAsState()
    val toolsHovered by toolsInteraction.collectIsHoveredAsState()
    val bottomChromeHovered by bottomChromeInteraction.collectIsHoveredAsState()
    var topChromeFocused by remember { mutableStateOf(false) }
    var bottomChromeFocused by remember { mutableStateOf(false) }
    val chromeEngaged = desktop && (titleHovered || toolsHovered || bottomChromeHovered || topChromeFocused || bottomChromeFocused)
    var keyboardFocusRestore by remember { mutableIntStateOf(0) }
    var actionReceipt by remember(manga.id, chapterId, chapter.sourceId, chapter.sourceMangaId) {
        mutableStateOf<ReaderCommandReceipt?>(null)
    }
    var progressInteracting by remember(chapterId) { mutableStateOf(false) }
    val dimPreview = remember { mutableStateOf<Float?>(null) }
    var imageVisible by remember(chapterId) { mutableStateOf(false) }
    var recentConfirmed by remember(manga.id, chapterId) { mutableStateOf(false) }
    var chapterVisibilityReported by remember(manga.id, chapterId) { mutableStateOf(false) }
    var leavingReader by remember { mutableStateOf(false) }
    val nextChapter = siblings.getOrNull(chapterIndex + 1).takeIf { chapterIndex >= 0 }
    // The directory may reveal a different successor while the same last page stays visible.
    val nextTarget = remember(nextChapter?.id, nextChapter?.sourceId, nextChapter?.sourceMangaId) {
        nextChapter?.let { ReaderNextChapterTarget(it.id, it.sourceId, it.sourceMangaId) }
    }
    val prefetchTarget = nextTarget.takeIf {
        !localImport && chapterRead == null && experienceBudget.crossChapter && chapterVisibilityReported &&
            readerForeground && !leavingReader && !sourcePickerBlocking && !chapterChangeRequested
    }
    val nextChapterPages = if (prefetchTarget != null) experienceBudget.nextChapterPages else 0
    var nextChapterPrefetched by remember(manga.id, chapterId, chapter.sourceId, chapter.sourceMangaId, nextTarget) {
        mutableStateOf(false)
    }
    val upcomingPreparation = nextChapterPreparation?.takeIf { state ->
        chapterRead == null && nextChapter != null && state.workId == manga.id &&
            state.currentChapterId == chapter.id && state.chapterId == nextChapter.id &&
            state.sourceMangaId == chapterSourceMangaId(manga.id, nextChapter) &&
            state.sourceId == SourceKeys.decodeChapter(state.sourceMangaId, nextChapter.id).sourceId
    }
    val previousChapter = siblings.getOrNull(chapterIndex - 1).takeIf { chapterIndex > 0 }
    val openPreviousChapter: (() -> Unit)? = previousChapter?.let { previous ->
        {
            if (active && !leavingReader && !sourcePickerBlocking && !chapterChangeRequested && chapterId == chapter.id) {
                onCancelSourceSelection()
                chapterChangeRequested = true
                chapterId = previous.id
            }
        }
    }
    val openNextChapter: (() -> Unit)? = nextChapter?.let { next ->
        {
            if (active && !leavingReader && !sourcePickerBlocking && !chapterChangeRequested && chapterId == chapter.id) {
                onCancelSourceSelection()
                chapterChangeRequested = true
                chapterId = next.id
            }
        }
    }
    val chapterVisible by rememberUpdatedState(onChapterVisible)
    val readingProgress by rememberUpdatedState(onReadingProgress)
    val nearChapterEnd by rememberUpdatedState(onNearChapterEnd)
    val prepareSuccessor: () -> Unit = {
        if (prefetchTarget != null && nextChapterPages > 0 && nextChapter != null &&
            !nextChapterPrefetched && chapterId == chapter.id && !chapterChangeRequested && !leavingReader) {
            nextChapterPrefetched = true
            nearChapterEnd(manga, nextChapter)
        }
    }
    val scope = rememberCoroutineScope()
    val sourceIdentity = chapter.readerSourceIdentity()
    val enhancementContent = if (adultProfile) EnhancementContent.ADULT_MANGA else EnhancementContent.MANGA
    // A catalogue projection can refresh the selected work's source metadata in this same session.
    // Only exact local ownership authorizes cached pixels; losing it must not start live inference.
    val registry = offlineSourceRegistry?.takeIf { chapterRead?.preparedTask != null }
    val sourceEntries = if (registry != null) registry.entries.collectAsStateWithLifecycle().value else emptyList()
    val preparedRead = exactDownload?.takeIf { registry != null && offlineMangaContent(it, sourceEntries) == enhancementContent }?.let { current ->
        chapterRead?.takeIf { it.ownsChapter(manga, chapter) }?.preparedFor(current, enhancementContent)
    }
    val enhancementCenter = remember(adultImageContext) { EnhancementCenter.get(adultImageContext) }
    val enhancement = remember(manga.id, sourceIdentity, enhancementContent, scope, chapterRead, preparedRead) {
        ReaderEnhancementController(adultImageContext, enhancementContent, manga.id, chapterId, chapter.sourceId, scope,
            workSourceId = manga.sourceId,
            preparedChapter = preparedRead?.let {
                PreparedMangaReaderSource(downloadStore, it, chapter.sourceId, checkNotNull(exactDownload), checkNotNull(registry))
            })
    }
    DisposableEffect(enhancement) { onDispose { enhancement.close() } }
    val enhancementDefaults by enhancementCenter.settings.state.collectAsStateWithLifecycle()
    val enhancementOverrides by enhancementCenter.settings.sessions.collectAsStateWithLifecycle()
    val enhancementPolicy = remember(enhancementDefaults, enhancementOverrides, enhancement.sessionKey, enhancementContent,
        chapterRead, preparedRead) {
        if (chapterRead != null) preparedRead?.policy?.copy(preparation = setOf(PreparationMode.COMPLETE)) ?: EnhancementPolicy()
        else enhancementCenter.settings.policy(enhancementContent, enhancement.sessionKey)
    }
    val enhancementState by enhancement.state.collectAsStateWithLifecycle()
    val originalPeek = remember(enhancement, pageIndex, enhancementPolicy) { mutableStateOf(false) }
    val originalFocused = remember(enhancement) { mutableStateOf(false) }
    val latestComparisonOwner by rememberUpdatedState(enhancement to pageIndex)
    val latestScopedComparisonPolicy by rememberUpdatedState(enhancementPolicy.takeIf { chapterRead != null })
    val compareEnhancement = comparisonTarget?.matches(enhancement, pageIndex,
        enhancementState.assets[pageIndex], enhancementPolicy) == true
    val readerToolsVisible = controlsVisible && !readerStatusInspecting && !readerStatusOpen && !panelBlocksReading &&
        !showPanelModels && !showEnhancement && !compareEnhancement && !showSpreadAdjustment && !showComments && !pageNavigatorBlocking
    val warmSourceStandbys by rememberUpdatedState(onWarmSourceStandbys)
    val prefetchedPageFailed by rememberUpdatedState(onPrefetchPageFailed)
    val cancelSourceStandbys by rememberUpdatedState(onCancelSourceStandbys)
    val currentSourceStandbys = remember(sourceStandbys, manga.id, chapter.id) {
        sourceStandbys.filter { it.workId == manga.id && it.chapterId == chapter.id }
    }
    val readySourceVariants = remember(currentSourceStandbys) {
        currentSourceStandbys.filter { it.targetPageIndex != null && it.targetPrepared }.associateBy { it.variantId }
    }
    val standbyActive = chapterRead == null && readerForeground && !leavingReader && !chapterChangeRequested
    DisposableEffect(sourceIdentity, standbyActive) {
        if (!standbyActive) cancelSourceStandbys()
        onDispose { cancelSourceStandbys() }
    }
    val latestReadingIdentity by rememberUpdatedState(manga.id to sourceIdentity)
    var headers by remember(manga.id, chapterId, chapter.sourceId, chapter.sourceMangaId, repository, localImport, chapterRead) {
        mutableStateOf(if (localImport || chapterRead != null) emptyMap() else
            repository.imageHeaders(chapterSourceMangaId(manga.id, chapter), chapterId).toMap())
    }
    val modeHandoff = remember(manga.id, sourceIdentity, pages, headers) { ReaderModeHandoff(pages, headers) }
    val isolatedPanelLayout = if (preferences.panelEngine == PanelEngine.OFF) null else
        listOf(preferences.mode, preferences.panelLayoutKey, preferences.doublePage, preferences.coverAlone)
    val preparationTracker = remember(sourceIdentity, pages, headers) { ReaderPreparationTracker(chapter.sourceId, pages.size) }
    val sharedPrefetchRequests = remember(sourceIdentity, pages, headers) { mutableStateMapOf<Int, ReaderPagePrefetch>() }
    val sharedPrefetchFailures = remember(sourceIdentity, pages, headers) { mutableStateMapOf<Int, ReaderPrefetchFailure>() }
    val enhancementSources = remember(sourceIdentity, pages, headers) {
        mutableStateMapOf<Int, ReaderEnhancementSourceReceipt>()
    }
    val preparationWindow by key(preparationTracker) {
        val windows = remember {
            preparationTracker.state.map { it.readingWindow() }.distinctUntilChanged()
        }
        windows.collectAsStateWithLifecycle(initialValue = remember { preparationTracker.state.value.readingWindow() })
    }
    val comparisonSnapshot = comparisonTarget
    LaunchedEffect(comparisonSnapshot, compareEnhancement) {
        if (!compareEnhancement && comparisonTarget == comparisonSnapshot) comparisonTarget = null
    }
    val androidComparisonBack = platformKind == PlatformKind.ANDROID && compareEnhancement
    BackHandler(enabled = active && compareEnhancement && !androidComparisonBack) { comparisonTarget = null }
    val standbyAttached = standbyAvailability.workId == manga.id && standbyAvailability.chapterId == chapter.id
    LaunchedEffect(sourceIdentity, chapter, pageIndex, pages, standbyActive, loading, error,
        sourcePickerBlocking, standbyAttached, experienceBudget.standbySources, preparationWindow.direction) {
        // A stalled or failed visible image is exactly when spare sources matter. Do not
        // gate standby preparation on the visible image reaching READY.
        if (!standbyActive || pages.isEmpty() || localImport) return@LaunchedEffect
        // The standby owner already applies the user's hedge delay. Attach a new chapter or
        // a newly configured source immediately, and coalesce only subsequent cursor motion.
        if (standbyAttached && !sourcePickerBlocking) delay(90L)
        warmSourceStandbys(chapter, pageIndex.coerceIn(pages.indices), pages.size, preparationWindow.direction)
    }
    val storageCache = remember(adultImageContext) { dev.mangaflow.storage.StorageCacheStore.get(adultImageContext) }
    val cacheRangeOwner = remember(storageCache, manga.id, sourceIdentity, pages, headers) { Any() }
    // The retained reader owns this chapter even while settings are overlaid or the app is paused.
    DisposableEffect(storageCache, manga.id, chapterId, active, cacheRangeOwner) {
        val release = if (active) storageCache.protectReading(manga.id, chapterId, chapterSourceMangaId(manga.id, chapter), cacheRangeOwner) else ({})
        onDispose { release() }
    }
    LaunchedEffect(cacheRangeOwner, active) {
        if (active && pages.isNotEmpty()) storageCache.registerPages(manga.id, chapterId,
            dev.mangaflow.data.SourceKeys.decodeChapter(chapterSourceMangaId(manga.id, chapter), chapterId).sourceId,
            pages, headers, rangeOwner = cacheRangeOwner)
    }
    val background = preferences.theme.background()
    val colors = MaterialTheme.colorScheme
    val lightChrome = colors.surface.luminance() > .5f
    val readerBackdrop = key(manga.id) { rememberHazeState() }
    val readingChapterId = chapterId
    val resolvePage: ReaderPageResolver = remember(manga.id, chapterId, chapter.sourceId,
        chapter.sourceMangaId, downloadStore, adultImageContext, chapterRead) {
        resolve@{ page, onBytes ->
            if (chapterRead != null) return@resolve downloadStore.pageForOfflineRead(chapterRead.owner, page)
                ?: throw DownloadStorageException(LOCAL_DOWNLOADED_IMAGE_UNAVAILABLE)
            val work = currentCoroutineContext()[ReaderPreparationWorkContext]?.work
            val local = if (work == null) downloadStore.resolveReaderPage(manga.id, readingChapterId, page)
                else work.during(PrefetchStage.RESOLVING) {
                    experience.withResolveAdmission({ true }, { work.admission(PrefetchStage.RESOLVING, it) }) {
                        downloadStore.resolveReaderPage(manga.id, readingChapterId, page)
                    }
                }
            if (local.url.startsWith("file:")) local else {
                val owner = chapterSourceMangaId(manga.id, chapter)
                val resolved = resolveScriptPage(adultImageContext, owner, readingChapterId, local, work = work)
                val materialized = materializeScriptPage(adultImageContext, owner, readingChapterId, resolved, onBytes = onBytes, work = work)
                if (dev.mangaflow.data.SourceKeys.decodeChapter(owner, readingChapterId).sourceId == "jmcomic")
                    materializeJmPage(adultImageContext, owner, readingChapterId, materialized, onBytes = onBytes) ?: materialized
                else materialized
            }
        }
    }
    val observePageTransfer: (Page) -> Flow<DownloadProgress?> = remember(downloadStore, manga.id, readingChapterId, chapterRead) {
        { page -> if (chapterRead != null) flowOf(null)
            else downloadStore.observePageTransfer(manga.id, readingChapterId, page.index, expectedPage = page) }
    }
    val prefetchPage: suspend (Page) -> Page? = remember(manga.id, sourceIdentity, downloadStore, adultImageContext) {
        val owner = chapterSourceMangaId(manga.id, chapter)
        val source = dev.mangaflow.data.SourceKeys.decodeChapter(owner, readingChapterId)
        val resolve: suspend (Page) -> Page? = { page ->
            resolveReaderPrefetchPage(adultImageContext, downloadStore, manga.id, owner, readingChapterId, source.sourceId, page)
        }
        resolve
    }
    val scriptPrefetch: suspend (Page, PrefetchByteBudget, PrefetchWork) -> Page? =
        remember(manga.id, chapterId, chapter.sourceId, chapter.sourceMangaId, downloadStore, adultImageContext) {
            { page, budget, work ->
                val local = downloadStore.resolvePrefetchPage(manga.id, readingChapterId, page)
                    ?: throw ReaderPrefetchDownloadOwned()
                if (local.url.startsWith("file:")) {
                    // A download can finish after resolution but before this attempt starts.
                    // This shortcut has no script/JM receipt, so charge its actual local size.
                    val bytes = withContext(Dispatchers.IO) {
                        readerFilePath(local.url)?.let { StorageFile(it).length().takeIf { size -> size > 0L } }
                    }
                    if (bytes != null) work.ifOptional { budget.acceptCached(bytes) }
                    local
                } else {
                    val owner = chapterSourceMangaId(manga.id, chapter)
                    if (dev.mangaflow.data.SourceKeys.decodeChapter(owner, readingChapterId).sourceId == "jmcomic")
                        prefetchJmPage(adultImageContext, owner, readingChapterId, local, budget, work)
                    else prefetchScriptPage(adultImageContext, owner, readingChapterId, local, budget, work)
                }
            }
        }
    val retryPage: ReaderPageResolver = remember(manga.id, chapterId, sourceIdentity, repository, downloadStore, adultImageContext, chapterRead) {
        retryPage@{ sourcePage, onBytes ->
            if (chapterRead != null) return@retryPage downloadStore.pageForOfflineRead(chapterRead.owner, sourcePage)
                ?: throw DownloadStorageException(LOCAL_DOWNLOADED_IMAGE_UNAVAILABLE)
            val work = currentCoroutineContext()[ReaderPreparationWorkContext]?.work
            val requestedIdentity = manga.id to sourceIdentity
            if (localImport) throw IllegalStateException("本地文件已损坏，请删除后重新导入")
            val expectedEntry = downloadStore.entryFor(manga.id, readingChapterId)
            invalidateScriptImage(chapterSourceMangaId(manga.id, chapter), readingChapterId, sourcePage.sourceImageToken)
            val retried = if (expectedEntry?.needsSourceRefresh == true) {
                val route = downloadStore.routeForReadingDownload(manga.id, readingChapterId, expectedEntry)
                val prepared = dev.mangaflow.data.foregroundRequest("刷新下载图片地址") {
                    repository.prepareDownload(adultImageContext, chapterSourceMangaId(manga.id, chapter),
                        readingChapterId, route, forceRefresh = true)
                }
                val replacement = prepared.pages.firstOrNull { it.index == sourcePage.index }
                    ?: throw IllegalStateException("刷新后没有找到这一页，请重新打开章节")
                val saved = downloadStore.refreshReadingDownload(manga, chapter, prepared.pages,
                    prepared.headers, expectedEntry, route = route)
                if (!saved) throw CancellationException("下载任务已变化，请重新操作。")
                if (chapterId == readingChapterId && latestReadingIdentity == requestedIdentity) {
                    headers = prepared.headers.toMap()
                    pages = prepared.pages
                    pageIndex = pageIndex.coerceIn(0, prepared.pages.lastIndex)
                }
                downloadStore.resolveReaderPage(manga.id, readingChapterId, replacement)
            } else downloadStore.retryReaderPage(manga.id, readingChapterId, sourcePage)
            if (retried.url.startsWith("file:")) retried else {
                val owner = chapterSourceMangaId(manga.id, chapter)
                val resolved = resolveScriptPage(adultImageContext, owner, readingChapterId, retried, work = work)
                val materialized = materializeScriptPage(adultImageContext, owner, readingChapterId, resolved,
                    onBytes = onBytes, work = work, retry = true)
                if (dev.mangaflow.data.SourceKeys.decodeChapter(owner, readingChapterId).sourceId == "jmcomic")
                    materializeJmPage(adultImageContext, owner, readingChapterId, materialized,
                        onBytes = onBytes, retry = true) ?: materialized
                else materialized
            }
        }
    }
    val latestRepairActive by rememberUpdatedState(chapterRead == null && readerForeground && !leavingReader && !chapterChangeRequested)
    val latestPrimaryPages by rememberUpdatedState(pages)
    val repairDensity = LocalDensity.current
    val repairViewportWidth = with(repairDensity) { readerWindow.width.roundToPx() }
    val repairViewportHeight = with(repairDensity) { readerWindow.height.roundToPx() }
    val repairs = remember(manga.id, sourceIdentity, pages, headers, repository, downloadStore) {
        val ownedPages = pages
        ReaderPageRepairController(adultImageContext, manga.id, chapter, ownedPages, headers,
            repository, downloadStore, scope, repairViewportWidth, repairViewportHeight,
            onManualResult = { if (desktop) actionReceipt = it }) {
            latestReadingIdentity == (manga.id to sourceIdentity) && latestPrimaryPages === ownedPages && latestRepairActive
        }
    }
    SideEffect { repairs.updatePresentation(chapter, repairViewportWidth, repairViewportHeight) }
    val repairState by repairs.state.collectAsStateWithLifecycle()
    val preferredRepairVariants by rememberUpdatedState(readySourceVariants)
    val openPageRepair: (Int) -> Unit = remember(repairs, pageRecoverySources) {
        { index ->
            val variant = repairs.state.value.replacements[index]?.variant
                ?.takeIf { selected -> pageRecoverySources.any { it.storageId == selected.storageId } }
                ?: pageRecoverySources.firstOrNull { it.storageId in preferredRepairVariants }
                ?: pageRecoverySources.firstOrNull()
            if (variant != null) repairs.select(index, variant)
        }
    }
    val rescueStandbys by rememberUpdatedState(onRescueSourceStandbys)
    val rescuePages = remember(sourceIdentity) { mutableStateMapOf<Int, Boolean>() }
    val visibleRepairPages = remember(pageIndex, preparationWindow.visible, pages.size) {
        if (pageIndex !in pages.indices) emptyList()
        else if (pageIndex in preparationWindow.visible)
            listOf(pageIndex) + preparationWindow.visible.filter { it in pages.indices && it != pageIndex }
        else listOf(pageIndex)
    }
    val latestVisibleRepairPages by rememberUpdatedState(visibleRepairPages)
    val verifiedSourceSwitch by rememberUpdatedState(onVerifiedSourceSwitch)
    DisposableEffect(repairs) { onDispose { repairs.close() } }
    LaunchedEffect(repairs, readerForeground) { if (!readerForeground) repairs.pause() }
    LaunchedEffect(repairs, experienceBudget.recovery) {
        if (experienceBudget.recovery.sourceLocked || !experienceBudget.recovery.autoRepair && !experienceBudget.recovery.autoSwitch)
            repairs.suspendAutomatic()
    }
    LaunchedEffect(repairs, repairState.busy, repairState.selection, visibleRepairPages, readerForeground, experienceBudget.recovery, chapterRead) {
        if (chapterRead == null && readerForeground && !repairState.busy && repairState.selection == null) repairs.recoverVisible(visibleRepairPages)
    }
    LaunchedEffect(repairs, readerForeground) {
        if (!readerForeground) return@LaunchedEffect
        while (true) {
            repairs.inspectOwnership()
            delay(experience.state.value.runtime.cacheSampleSeconds.coerceAtLeast(1).toLong() * 1000L)
        }
    }
    LaunchedEffect(repairState.switchReady, visibleRepairPages, sourceIdentity, readerForeground, sourceLoading, sourcePickerBlocking,
        leavingReader, chapterChangeRequested, experienceBudget.recovery.sourceLocked, experienceBudget.recovery.autoSwitch) {
        val failedPage = repairState.switchReady?.alignment?.primaryIndex ?: return@LaunchedEffect
        if (readerForeground && !sourceLoading && !sourcePickerBlocking && !leavingReader && !chapterChangeRequested &&
            failedPage in visibleRepairPages && !experience.state.value.recovery.sourceLocked && experience.state.value.recovery.autoSwitch) {
            val ready = repairs.consumeSwitch(failedPage) ?: return@LaunchedEffect
            verifiedSourceSwitch(chapter, ready.variant, ready.alignment.targetIndex, ready.alignment.targetManifest)
        }
    }
    LaunchedEffect(rescuePages.keys.toList(), readerForeground, sourceIdentity, standbyAvailability, sourceStandbys.isNotEmpty(), chapterRead) {
        rescueStandbys(chapter, chapterRead == null && readerForeground && rescuePages.isNotEmpty())
    }
    DisposableEffect(sourceIdentity) { onDispose { rescueStandbys(chapter, false) } }
    val reportPrefetchFailure = remember(manga.id, sourceIdentity, repairs, chapterRead) {
        { page: Page ->
            if (chapterRead == null && latestReadingIdentity == (manga.id to sourceIdentity) && pages.any { it == page }) {
                prefetchedPageFailed(chapter, page)
                repairs.failed(page.index)
                repairs.recoverVisible(latestVisibleRepairPages)
            }
        }
    }
    val motionEnabled = LocalMotionEnabled.current
    val sourceArrival = remember(manga.id) { Animatable(1f) }
    var lastVisibleSource by remember(manga.id) { mutableStateOf<ReaderSourceIdentity?>(null) }
    var sourceArrivalPending by remember(manga.id) { mutableStateOf(false) }
    LaunchedEffect(sourceIdentity, motionEnabled) {
        val previous = lastVisibleSource
        sourceArrivalPending = (desktop || motionEnabled) && previous != null &&
            (previous.sourceId != sourceIdentity.sourceId || previous.sourceMangaId != sourceIdentity.sourceMangaId ||
                (previous.logicalId == sourceIdentity.logicalId && previous.chapterId != sourceIdentity.chapterId))
        sourceArrival.snapTo(if (!desktop && sourceArrivalPending) 0f else 1f)
    }
    LaunchedEffect(sourceIdentity, imageVisible, loading, error, motionEnabled) {
        if ((!desktop && !motionEnabled) || error != null) {
            sourceArrival.snapTo(1f)
            sourceArrivalPending = false
        } else if (imageVisible && !loading) {
            lastVisibleSource = sourceIdentity
            if (sourceArrivalPending) {
                if (desktop) {
                    val name = currentSourceName.orEmpty().ifBlank { sourceDisplayName(chapter.sourceId) }
                    actionReceipt = ReaderCommandReceipt(ReaderCommandKind.SOURCE, "当前来源 · $name")
                } else sourceArrival.animateTo(1f, tween(MangaMotion.Content, easing = MangaMotion.EnterEasing))
                sourceArrivalPending = false
            }
        }
    }
    val readerDockWidth = if (desktop) 820.dp else 440.dp
    val touchExploration = rememberReaderTouchExploration()
    val chapterWaitVisible = readerForeground && !leavingReader && !panelBlocksReading && !showPanelModels &&
        !showComments && !showSpreadAdjustment && !pageNavigatorBlocking && !sourcePickerBlocking
    LaunchedEffect(chapterLoadAttempt, chapterWaitVisible, loading, error) {
        chapterSlowLoading = false
        if (chapterWaitVisible && loading && error == null && chapterLoadAttempt.acceptsResult) {
            chapterWaitClock = TimeSource.Monotonic.markNow()
            val slow = experience.state.value.recovery.slowLoadSeconds.coerceAtLeast(1).toLong() * 1000L
            val limit = experience.state.value.recovery.manifestTimeoutSeconds.coerceAtLeast(1).toLong() * 1000L
            delay(minOf(slow, limit))
            chapterSlowLoading = true
            delay((limit - slow).coerceAtLeast(0L))
            if (chapterWaitVisible && loading && error == null && latestChapterLoadAttempt === chapterLoadAttempt &&
                chapterLoadAttempt.acceptsResult) {
                chapterLoadAttempt.stopped = true
                error = "打开章节超时"
                loading = false
            }
        }
    }
    // Old page panes may save their own cursor while a source switch disposes them.
    val chapterPageCount = pages.size

    val clock = rememberReaderClock(readerToolsVisible && readerForeground && !leavingReader)
    val readingEligible = active && !leavingReader && !loading && error == null && imageVisible && pages.isNotEmpty() &&
        !panelBlocksReading && !showPanelModels && !showComments && !showSpreadAdjustment && !pageNavigatorBlocking &&
        !showReaderActions && !readerActionsPresent && !sourcePickerBlocking && !readerStatusInspecting &&
        repairState.selection == null
    RecordReaderActivity(manga, readingEligible, libraryStore, chapterId) { owner, confirmedChapter ->
        if (owner == manga.id && confirmedChapter == chapterId && readingEligible) {
            recentConfirmed = true
            if (preferences.mode == ReadingMode.VERTICAL && preferences.panelEngine == PanelEngine.OFF &&
                (cursor.stripManifest !== pages || modeHandoff.settledPage?.invoke() != pageIndex))
                return@RecordReaderActivity
            val paged = preferences.mode != ReadingMode.VERTICAL && preferences.panelEngine == PanelEngine.OFF
            // During a swipe the counter follows the nearest page. Only a measured,
            // settled page may replace the resume position when the dwell timer fires.
            val savedPage = if (paged) {
                if (!modeHandoff.matches(pages, headers)) return@RecordReaderActivity
                modeHandoff.settledPage?.invoke() ?: return@RecordReaderActivity
            } else pageIndex
            if (savedPage !in pages.indices) return@RecordReaderActivity
            libraryStore.saveProgress(manga, chapter, savedPage, chapterPageCount, if (paged) 0 else cursor.scrollOffset,
                scrollViewportWidth = if (paged) 0 else cursor.viewportWidth,
                panelIndex = if (preferences.panelEngine != PanelEngine.OFF) cursor.panelIndex else -1,
                panelLayout = if (preferences.panelEngine != PanelEngine.OFF) preferences.panelLayoutKey else "")
        }
    }
    // The renderer's end state includes the second page of a spread and the last guided panel.
    // Imported/LAN progress and offscreen prefetches never produce this user-reading event.
    LaunchedEffect(manga.id, chapterId, chapterPageCount, atChapterEnd, readingEligible, readerForeground, recentConfirmed) {
        if (!adultProfile && readingEligible && readerForeground && recentConfirmed && atChapterEnd && chapterPageCount > 0) {
            delay(750L)
            readingProgress(manga, chapter, chapterPageCount - 1, chapterPageCount)
        }
    }
    // A displayed/preloaded image is not itself a confirmed reading event. The cloud
    // chapter follows the same deliberate navigation/dwell confirmation as local recent.
    LaunchedEffect(manga.id, chapterId, recentConfirmed, readingEligible, readerForeground) {
        if (recentConfirmed && readingEligible && readerForeground && chapterId == chapter.id && !chapterVisibilityReported) {
            chapterVisibilityReported = true
            chapterVisible(manga, chapter)
        }
    }
    fun updatePreferences(next: ReaderPreferences) {
        if (next.mode != preferences.mode || next.doublePage != preferences.doublePage) {
            val toStrip = next.mode == ReadingMode.VERTICAL
            val fromStrip = preferences.mode == ReadingMode.VERTICAL
            val changesGrouping = toStrip != fromStrip || !toStrip && preferences.doublePage != next.doublePage
            modeHandoff.landing = if (changesGrouping && preferences.panelEngine == PanelEngine.OFF &&
                next.panelEngine == PanelEngine.OFF && presentedCollection == null && targetLocation == null &&
                active && !leavingReader && !chapterChangeRequested && chapterId == chapter.id &&
                latestReadingIdentity == (manga.id to sourceIdentity) && modeHandoff.matches(pages, headers)) {
                modeHandoff.settledPage?.invoke()?.let { ReaderModeLanding(next.mode, next.doublePage, it) }
            } else null
        }
        // Persist only settings the user actually changed, never the collection's temporary layout.
        val saved = savedPreferences.copy(
            mode = if (next.mode != preferences.mode) next.mode else savedPreferences.mode,
            lastPagedMode = if (next.mode != preferences.mode) {
                next.mode.takeUnless { it == ReadingMode.VERTICAL }
                    ?: preferences.mode.takeUnless { it == ReadingMode.VERTICAL } ?: savedPreferences.lastPagedMode
            } else savedPreferences.lastPagedMode,
            theme = if (next.theme != preferences.theme) next.theme else savedPreferences.theme,
            keepScreenOn = if (next.keepScreenOn != preferences.keepScreenOn) next.keepScreenOn else savedPreferences.keepScreenOn,
            pageGap = if (next.pageGap != preferences.pageGap) next.pageGap else savedPreferences.pageGap,
            doublePage = if (next.doublePage != preferences.doublePage) next.doublePage else savedPreferences.doublePage,
            coverAlone = if (next.coverAlone != preferences.coverAlone) next.coverAlone else savedPreferences.coverAlone,
            trimPageMargins = next.trimPageMargins,
            dimAmount = if (next.dimAmount != preferences.dimAmount) next.dimAmount else savedPreferences.dimAmount,
            panelEngine = next.panelEngine,
            panelDirection = next.panelDirection,
            panelLearnedOrder = next.panelLearnedOrder,
        )
        if (next.panelLayoutKey != preferences.panelLayoutKey) cursor.panelIndex = 0
        if (presentedCollection != null) collectionLayout = next
        libraryStore.updateMangaPreferences(manga.id, saved)
    }
    val measurements = remember(manga.id, sourceIdentity, pages, headers) { ReaderChapterMeasurements() }
    val detectSpreads = presentedCollection == null && preferences.mode != ReadingMode.VERTICAL &&
        preferences.panelEngine == PanelEngine.OFF && preferences.doublePage
    // Freeze the spread map at a layout boundary. A prefetch finishing mid-swipe
    // must never move the reader, change the saved cursor or split a collected pair.
    var detectedSingles by remember(measurements, detectSpreads) {
        mutableStateOf(if (detectSpreads) measurements.additionalSingles(pages) else emptySet())
    }
    val newWidePages by remember(showSpreadAdjustment, detectSpreads, measurements, detectedSingles, manualSingles) {
        derivedStateOf {
            if (showSpreadAdjustment && detectSpreads)
                (measurements.additionalSingles(pages) - detectedSingles - manualSingles).sorted()
            else emptyList()
        }
    }
    val layoutSingles = remember(manualSingles, detectedSingles) {
        if (detectedSingles.isEmpty()) manualSingles else manualSingles + detectedSingles
    }
    fun picture(first: Int, last: Int = first): PageCollection? {
        if (first !in pages.indices || last !in first..pages.lastIndex) return null
        return PageCollection(manga, chapter, first, last,
            previewUrls = (first..last).map { pages[it].url }, mode = preferences.mode,
            coverAlone = preferences.coverAlone, singlePages = layoutSingles)
    }
    val spreadGroups = remember(pages, preferences.mode, preferences.doublePage, preferences.coverAlone, layoutSingles,
        preferences.panelEngine) {
        if (preferences.panelEngine == PanelEngine.OFF && preferences.mode != ReadingMode.VERTICAL && preferences.doublePage)
            pageSpreads(pages, preferences.coverAlone, layoutSingles) else emptyList()
    }
    val currentSpread = remember(pages, spreadGroups, pageIndex) {
        if (pages.isEmpty()) null
        else if (spreadGroups.isNotEmpty()) spreadGroups.getOrNull(spreadGroups.indexOfReaderPage(pageIndex))
        else PageSpread(pageIndex.coerceIn(pages.indices))
    }
    // Membership is chapter-local. Do not rebuild a timestamped collection or scan the whole
    // library during every transfer, overlay animation or cursor change.
    val collectedPictures = remember(pageCollections, manga.id, chapterId) {
        pageCollections.asSequence().filter { it.manga.id == manga.id && it.chapter.id == chapterId }
            .map { picture -> PageSpread(picture.firstPage, picture.lastPage.takeIf { picture.spread }) }.toSet()
    }
    val currentPictureCollected = currentSpread != null && currentSpread in collectedPictures
    fun togglePicture(first: Int, last: Int = first) {
        picture(first, last)?.let { collection ->
            val existed = libraryStore.pageCollections.value.any { it.key == collection.key }
            libraryStore.togglePageCollection(collection)
            val collected = libraryStore.pageCollections.value.any { it.key == collection.key }
            if (collected != existed) {
                val page = if (collection.spread) "第 ${collection.firstPage + 1}–${collection.lastPage + 1} 页"
                    else "第 ${collection.firstPage + 1} 页"
                actionReceipt = ReaderCommandReceipt(ReaderCommandKind.COLLECTION,
                    if (collected) "已收藏$page" else "已取消收藏$page", collected = collected)
            }
        }
    }

    fun requestReadingPosition(target: ReaderReturnLocation, from: ReaderReturnLocation) {
        if (targetLocation == target) return
        if (preferences.mode == ReadingMode.VERTICAL && preferences.panelEngine == PanelEngine.OFF) {
            // At the end of a strip, a different thumbnail can already share this viewport.
            // Commit one return point only after a real move, even if another scrub supersedes it.
            val pending = deferredStripJump?.takeIf { it.target === targetLocation }
            deferredStripJump = ReaderDeferredStripJump(target, pending?.initialOrigin ?: from)
        } else {
            deferredStripJump = null
            if (targetLocation == null) returnLocation = from
        }
        targetLocation = target
    }

    fun returnToReadingPosition() {
        val previous = returnLocation ?: return
        val spreadOwner = if (presentedCollection == null && preferences.panelEngine == PanelEngine.OFF &&
            preferences.mode != ReadingMode.VERTICAL && preferences.doublePage && modeHandoff.matches(pages, headers))
            modeHandoff.activeSpreadResume?.owner else null
        val target = if (spreadOwner != null) previous.copy(explicitSpreadOwner = spreadOwner) else previous
        requestReadingPosition(target, cursor.location(pageIndex))
        keyboardFocusRestore++
    }
    fun closeReaderSettings() {
        dimPreview.value?.takeIf { it != preferences.dimAmount }?.let { amount ->
            updatePreferences(preferences.copy(dimAmount = amount))
        }
        showSettings = false
        keyboardFocusRestore++
    }
    fun toggleReaderSettings() {
        if (showSettings) closeReaderSettings() else {
            showChapters = false
            showPageNavigator = false
            showSettings = true
            controlsVisible = true
        }
    }
    fun toggleReaderChapters() {
        if (showSettings) closeReaderSettings()
        showPageNavigator = false
        showChapters = !showChapters
        controlsVisible = true
        if (!showChapters) keyboardFocusRestore++
    }
    fun openPageNavigator() {
        if (pages.isEmpty() || !active || leavingReader) return
        if (showSettings) closeReaderSettings()
        showChapters = false
        showPageNavigator = true
        pageFocusRequest++
        controlsVisible = true
    }
    fun closePageNavigator() {
        showPageNavigator = false
        keyboardFocusRestore++
    }
    LaunchedEffect(active, desktopFindRequest) {
        if (desktop && active && desktopFindRequest > 0 && desktopFindRequest != handledFindRequest) {
            if (!sourcePickerBlocking && !showComments && !showPanelModels && !showSpreadAdjustment &&
                !pageNavigatorBlocking && repairState.selection == null) {
                if (showSettings) closeReaderSettings()
                handledFindRequest = desktopFindRequest
                showPageNavigator = false
                focusReadingAfterSelection = false
                showChapters = true
                controlsVisible = true
            }
            onDesktopFindHandled(desktopFindRequest)
        }
    }
    val pagePanel: @Composable (Boolean) -> Unit = { embedded ->
        ReaderPageNavigatorDialog(
            visible = showPageNavigator, embedded = embedded, focusRequest = pageFocusRequest,
            numbersOnly = numbersOnly, onNumbersOnly = { numbersOnly = it },
            pages = pages,
            headers = headers,
            sourceId = chapter.sourceId,
            resolvePage = resolvePage,
            retryPage = retryPage,
            currentPage = pageIndex,
            pageInformation = {
                ReaderPageResolutionInfo(pages, headers, chapter.sourceId, pageIndex, currentSpread,
                    enhancementEnabled = enhancementPolicy.tier != QualityTier.ORIGINAL, enhancement = enhancementState,
                    replacements = repairState.replacements, enhancementSources = enhancementSources)
            },
            collectedPictures = collectedPictures,
            onToggleCollection = { togglePicture(it) },
            backdrop = readerBackdrop,
            onSelect = { destination, explicitJump ->
                // An explicit "Go" can mean the top of the current long image. The
                // selected thumbnail, by contrast, should leave the live position alone.
                val numericStrip = explicitJump && preferences.mode == ReadingMode.VERTICAL &&
                    preferences.panelEngine == PanelEngine.OFF
                val jumpWithinPage = numericStrip && destination == pageIndex && cursor.scrollOffset > 0
                if (jumpWithinPage || destination != pageIndex && currentSpread?.contains(destination) != true) {
                    requestReadingPosition(ReaderReturnLocation(destination, 0), cursor.location(pageIndex))
                }
                if (!embedded) showPageNavigator = false
                focusReadingAfterSelection = embedded
                keyboardFocusRestore++
            },
            onDismiss = ::closePageNavigator,
        )
    }
    val settingsPanel: @Composable (Boolean) -> Unit = { embedded ->
        ReaderSettingsDialog(
            visible = showSettings && !showPanelModels, preferences = preferences, backdrop = readerBackdrop,
            onModels = { showPanelModels = true }, embedded = embedded,
            sourceResumePolicy = sourceResumePolicy, onSourceResumePolicy = onSourceResumePolicy,
            onPageTurnGestureChange = { gesture ->
                if (gesture != globalPreferences.pageTurnGesture) libraryStore.updatePageTurnGesture(gesture)
            },
            onDimPreview = { dimPreview.value = it }, update = { next ->
                if (next.mode != preferences.mode || next.doublePage != preferences.doublePage ||
                    next.coverAlone != preferences.coverAlone) cursor.scrollOffset = 0
                updatePreferences(next)
            }, onDismiss = ::closeReaderSettings,
        )
    }
    val chaptersPanel: @Composable (Boolean) -> Unit = { embedded ->
        ReaderChaptersDialog(
            visible = showChapters, chapters = chapters, currentId = chapterId, backdrop = readerBackdrop,
            details = chapterDetails ?: embedded, onDetails = { chapterDetails = it },
            manga = manga, library = libraryStore,
            downloadStore = downloadStore, loading = chaptersLoading, error = chaptersError, onRetry = onRetryChapters,
            embedded = embedded,
            query = chaptersQuery, onQuery = { chaptersQuery = it }, focusRequest = handledFindRequest,
            onSelect = {
                onCancelSourceSelection()
                if (it != chapterId) { chapterChangeRequested = true; chapterId = it }
                if (!dockedPanels) showChapters = false
                focusReadingAfterSelection = dockedPanels
                controlsVisible = true
                keyboardFocusRestore++
            },
            onDismiss = { showChapters = false; keyboardFocusRestore++ },
        )
    }

    ReaderPageRepairDialog(repairState, pages, headers, chapter.sourceId, alternativeSources, readerBackdrop, repairs)

    if (active) ReaderWindow(preferences.keepScreenOn, controlsVisible || showSettings || showPanelModels || showChapters || showSpreadAdjustment || showComments || sourcePickerBlocking || repairState.selection != null, lightChrome)
    val leaveReader = { onCancelSourceSelection(); leavingReader = true; onBack() }
    MotionBackHandler(enabled = active && !androidComparisonBack, onBack = leaveReader)
    // The inline comparison closes before the Android route can preview leaving the reader.
    BackHandler(enabled = active && androidComparisonBack) { comparisonTarget = null }
    LaunchedEffect(active) { leavingReader = !active }
    LaunchedEffect(initialChapterId) {
        if (sourcePickerRequest != null && sourcePickerRequest?.chapter?.id != initialChapterId) sourceCloseRequested = true
    }
    LaunchedEffect(active, leavingReader) {
        if ((!active || leavingReader) && sourcePickerRequest != null && !sourceCloseRequested) {
            onCancelSourceSelection()
            sourcePickerRequest = null
        }
    }

    LaunchedEffect(chapterId, chapter.sourceId, chapter.sourceMangaId, retry, initialCollection?.key, initialPageIndex,
        chapterLoadAttempt, chapterLoadAttempt.stopped) {
        if (!chapterLoadAttempt.acceptsResult) return@LaunchedEffect
        val requestedAttempt = chapterLoadAttempt
        val requestedManga = manga
        val requestedChapterId = chapterId
        val requestedChapter = chapter
        loading = true
        error = null
        try {
            val loaded = if (chapterRead != null) {
                // A new exact download view cannot substitute a remote manifest or a replacement generation.
                downloadStore.chapterManifestForOfflineRead(chapterRead.owner)
                    ?: throw DownloadStorageException(LOCAL_DOWNLOADED_IMAGE_UNAVAILABLE)
            } else {
                val stored = downloadStore.storedPages(requestedManga.id, requestedChapterId)
                stored ?: if (localImport) {
                    throw IllegalStateException("本地章节不存在，请重新导入")
                } else dev.mangaflow.data.foregroundRequest("章节图片") {
                    chapterLoadStage = "获取图片目录"
                    repository.readerPages(chapterSourceMangaId(requestedManga.id, requestedChapter), requestedChapterId, forceRefresh = retry > 0)
                }
            }
            currentCoroutineContext().ensureActive()
            if (chapterId != requestedChapterId || latestChapterLoadAttempt !== requestedAttempt ||
                !requestedAttempt.acceptsResult) return@LaunchedEffect
            if (loaded.isEmpty()) throw IllegalStateException("这一章还没有可读取的图片")
            chapterLoadStage = "恢复阅读位置"
            val sourcePage = initialPageIndex?.takeIf {
                sourcePagePending && requestedChapterId == initialChapterId && initialCollection == null
            }
            val restarting = restartPending && chapterId == initialChapterId && initialCollection == null && sourcePage == null
            val saved = if (restarting || sourcePage != null) null else withContext(Dispatchers.IO) {
                libraryStore.progressFor(requestedManga.id, requestedChapterId)
            }
            val collection = initialCollection?.takeIf { collectionPresentation && !collectionPositionApplied && it.chapter.id == chapterId }
            val loadedPage = (sourcePage ?: collection?.firstPage ?: saved?.pageIndex ?: 0).coerceIn(0, loaded.lastIndex)
            // A shorter manifest can move a saved page onto its new last page.
            // The discarded page's within-page coordinates do not belong to that fallback.
            val savedLocation = saved?.takeIf { sourcePage == null && collection == null && it.pageIndex == loadedPage }
            val restartSaved = !restarting || withContext(Dispatchers.IO) {
                try {
                    libraryStore.saveProgress(requestedManga, requestedChapter, 0, loaded.size,
                        clearLegacyLongImagePosition = true)
                    true
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { false }
            }
            currentCoroutineContext().ensureActive()
            if (chapterId != requestedChapterId || latestChapterLoadAttempt !== requestedAttempt ||
                !requestedAttempt.acceptsResult) return@LaunchedEffect
            // A retry, source switch or timeout can supersede a suspended progress read.
            // Install the complete cursor only after the owning attempt has been rechecked.
            pageIndex = loadedPage
            cursor.stripManifest = null
            cursor.scrollOffset = savedLocation?.scrollOffset ?: 0
            cursor.viewportWidth = if (cursor.scrollOffset > 0) savedLocation?.scrollViewportWidth ?: 0 else 0
            cursor.panelIndex = savedLocation?.takeIf { it.panelLayout == preferences.panelLayoutKey }
                ?.panelIndex?.coerceAtLeast(0) ?: 0
            if (collection != null) collectionPositionApplied = true
            cursor.spreadResume = savedLocation?.takeIf { initialCollection == null && it.pageCount > 0 && it.scrollOffset == 0 &&
                preferences.mode != ReadingMode.VERTICAL && preferences.doublePage &&
                preferences.panelEngine == PanelEngine.OFF }?.let { ReaderSpreadResume(it.pageIndex) }
            pages = loaded
            if (sourcePage != null) sourcePagePending = false
            restartPending = false
            if (!restartSaved) actionReceipt = ReaderCommandReceipt(ReaderCommandKind.ISSUE, "阅读位置暂未保存，可继续阅读")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (latestChapterLoadAttempt === requestedAttempt && requestedAttempt.acceptsResult)
                error = failure.message ?: "章节暂时无法读取"
        } finally {
            if (latestChapterLoadAttempt === requestedAttempt && requestedAttempt.acceptsResult) loading = false
        }
    }

    // Legacy picture migration is auxiliary persistence: valid chapter images must
    // render even if this disk write is slow or fails. Original markers are retained.
    LaunchedEffect(manga.id, chapterId, pages, libraryStore) {
        val migrationManga = manga
        val migrationChapter = chapter
        val migrationPages = pages
        if (migrationPages.isEmpty()) return@LaunchedEffect
        try {
            withContext(Dispatchers.IO) {
                libraryStore.migratePageBookmarks(migrationManga, migrationChapter, migrationPages)
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { actionReceipt = ReaderCommandReceipt(ReaderCommandKind.ISSUE, "旧画面收藏暂未迁移，原记录已保留") }
    }

    LaunchedEffect(chapterId, pageIndex, pages.isNotEmpty(), chapterRead) {
        if (chapterRead == null && latestChapterRead == null && pages.isNotEmpty())
            downloadStore.prioritizeReadingPage(manga.id, chapterId, pageIndex)
    }

    val toolsMayRetreat = readerToolsVisible && readerForeground && !leavingReader && !inspectorOpen &&
        !showReaderActions && !readerActionsPresent && !sourcePickerBlocking && !sourceLoading &&
        !chapterChangeRequested && repairState.selection == null && !loading && error == null && imageVisible &&
        !progressInteracting && !touchExploration && !chromePressed && !originalPeek.value
    val idleTools = toolsMayRetreat && !chromeEngaged
    val accessibility = LocalAccessibilityManager.current
    LaunchedEffect(idleTools, chapterId, accessibility) {
        if (idleTools) {
            delay(accessibility?.calculateRecommendedTimeoutMillis(5000L, containsIcons = true,
                containsText = true, containsControls = true) ?: 5000L)
            controlsVisible = false
        }
    }
    val dismissReadingTools: () -> Unit = remember(desktop) {
        {
            controlsVisible = false
            if (desktop) keyboardFocusRestore++
        }
    }
    LaunchedEffect(controlsVisible, active, leavingReader) {
        if (!controlsVisible || !active || leavingReader) showReaderActions = false
    }
    LaunchedEffect(preferences.dimAmount) { dimPreview.value = null }
    LaunchedEffect(immersive, active) {
        if (immersive && active && !touchExploration) {
            controlsVisible = false
            keyboardFocusRestore++
        }
    }
    LaunchedEffect(touchExploration) { if (touchExploration) controlsVisible = true }
    LaunchedEffect(discussionState, pageIndex, pages.size, readerForeground, leavingReader, localImport) {
        if (!localImport && readerForeground && !leavingReader && pages.isNotEmpty() && pageIndex >= pages.lastIndex - 3) {
            discussionState?.ensureLoaded()
        }
    }
    // Only arrival at the chapter edge can dismiss the bars. Releasing a scrub or editor
    // on the last page starts the normal idle countdown instead of taking the tools away.
    LaunchedEffect(chapterId, atChapterEnd) {
        if (atChapterEnd && idleTools) controlsVisible = false
    }

    val keyboard = LocalReaderKeyboard.current
    val keyboardFocus = remember { FocusRequester() }
    var keyboardSerial by remember(sourceIdentity) { mutableIntStateOf(0) }
    var keyboardRequests by remember(sourceIdentity) { mutableStateOf(emptyList<ReaderKeyboardRequest>()) }
    var waitingAtVerticalEnd by remember(sourceIdentity, pages, headers, preferences.mode, preferences.panelEngine) {
        mutableStateOf(false)
    }
    fun requestTurn(action: ReaderKeyboardAction) {
        if (chapterChangeRequested || chapterId != chapter.id) return
        keyboardRequests = keyboardRequests + ReaderKeyboardRequest(++keyboardSerial, action, keyboardRequests.isEmpty())
    }
    val requestedLocation = targetLocation
    val consumeRequestedPage: () -> Boolean = {
        val owned = requestedLocation != null && targetLocation === requestedLocation
        if (requestedLocation != null && deferredStripJump?.target === requestedLocation) deferredStripJump = null
        if (owned) targetLocation = null
        owned
    }
    val canvasReady = readerForeground && !leavingReader && !panelBlocksReading &&
        !showPanelModels && !showEnhancement && !compareEnhancement && !showComments && !showSpreadAdjustment &&
        !pageNavigatorBlocking && !showReaderActions && !readerActionsPresent && !sourcePickerBlocking &&
        !readerStatusOpen && !readerStatusInspecting && !progressInteracting && repairState.selection == null
    val desktopCanvasReady = desktop && canvasReady
    // Focusing the canvas and retrying the last strip need no decoded image. A regular
    // turn still requires the existing reading proof.
    val keyboardReady = keyboard != null && desktopCanvasReady
    val keyboardTurnOwned = keyboardReady && !sourceLoading && !chapterChangeRequested &&
        !loading && error == null && pages.isNotEmpty() && preferences.panelEngine == PanelEngine.OFF
    LaunchedEffect(keyboardTurnOwned) {
        if (!keyboardTurnOwned) keyboardRequests = emptyList()
    }
    LaunchedEffect(keyboardReady, keyboardFocusRestore, readerStatusInspecting, inspector) {
        // Let closing chrome settle first. An open inspector keeps its own focused editor.
        if (restoreStatusFocus && readerToolsVisible && readerForeground && !leavingReader &&
            statusPlacement != ReaderStatusPlacement.HIDDEN) {
            withFrameNanos { }
            statusControlFocus.requestFocus()
            restoreStatusFocus = false
        } else if (keyboardReady && (!inspectorOpen || focusReadingAfterSelection)) {
            withFrameNanos { }
            keyboardFocus.requestFocus()
            focusReadingAfterSelection = false
        }
    }
    var heldToolKey by remember(sourceIdentity, keyboardReady) { mutableStateOf<Pair<Key, ReaderKeyboardAction>?>(null) }
    val handleReadingKey by rememberUpdatedState<(KeyEvent) -> Boolean>(handle@{ event ->
        if (keyboard == null || !keyboardReady) return@handle false
        if (originalFocused.value && (event.key == Key.Spacebar || event.key == Key.Enter ||
                event.key == Key.NumPadEnter || event.key == Key.DirectionCenter || event.key == Key.ButtonA))
            return@handle false
        val action = keyboard.actionFor(event, preferences.mode != ReadingMode.VERTICAL &&
            preferences.swipeRightForNext(desktop = true))
        val held = heldToolKey
        if (event.type == KeyEventType.KeyUp) {
            if (held == null || held.first != event.key) return@handle false
            heldToolKey = null
            if (action == held.second) {
                if (action == ReaderKeyboardAction.TOGGLE_CONTROLS) controlsVisible = !controlsVisible
                else if (pages.isNotEmpty() && !chapterChangeRequested) openPageNavigator()
            }
            true
        } else if (event.type != KeyEventType.KeyDown || action == null) false
        else if (action == ReaderKeyboardAction.TOGGLE_CONTROLS || action == ReaderKeyboardAction.PAGE_NAVIGATOR) {
            if (held == null) heldToolKey = event.key to action
            true
        } else if (keyboardTurnOwned) {
            // An image waiting on a slow source must not lock navigation. Reading
            // time and completion still require a visible image.
            requestTurn(action)
            true
        } else false
    })
    // Window preview precedes focused buttons and the slider. An open inspector keeps
    // its own editors, while the reading pane can still handle its descendants' keys.
    val windowKeys = keyboard?.windowKeys?.takeIf { keyboardReady && !inspectorOpen }
    DisposableEffect(windowKeys) {
        val dispatch: (KeyEvent) -> Boolean = { handleReadingKey(it) }
        if (windowKeys != null) windowKeys.handler = dispatch
        onDispose { if (windowKeys != null && windowKeys.handler === dispatch) windowKeys.handler = null }
    }
    val keyboardModifier = if (keyboard == null) Modifier else Modifier
        .focusRequester(keyboardFocus)
        .onFocusChanged { if (!it.hasFocus) heldToolKey = null }
        .onPreviewKeyEvent { windowKeys == null && handleReadingKey(it) }
        .focusable(enabled = keyboardReady)

    val desktopMouseRevealAllowed = desktopCanvasReady && !inspectorOpen && !touchExploration
    val revealDesktopTools by rememberUpdatedState<() -> Unit> {
        if (desktopMouseRevealAllowed && !controlsVisible) controlsVisible = true
    }
    val mouseReveal = if (desktopMouseRevealAllowed)
        Modifier.readerMouseEdgeReveal(readerDockWidth, readerDockWidth) { revealDesktopTools() }
    else Modifier

    val presentationAssets = rememberUpdatedState(enhancementState.assets)
    val comparisonPage = pageIndex.takeIf { compareEnhancement }
    val pagePresentation = remember(enhancement, presentationAssets, comparisonPage, enhancementDivider, originalPeek) {
        ReaderEnhancementPresentation(enhancement, presentationAssets,
            originalPeek = originalPeek,
            comparisonFraction = enhancementDivider.takeIf { comparisonPage != null },
            comparisonPageIndex = comparisonPage,
            onComparisonFractionChange = { enhancementDivider.floatValue = it.coerceIn(0f, 1f) })
    }
    CompositionLocalProvider(LocalReaderActionFinished provides { if (desktop) keyboardFocusRestore++ },
        LocalReaderEnhancement provides enhancement,
        LocalReaderEnhancementSources provides enhancementSources,
        LocalReaderEnhancementPresentation provides pagePresentation,
        LocalReaderPreparationTracker provides preparationTracker,
        LocalReaderCacheRangeOwner provides cacheRangeOwner,
        LocalReaderPageRepair provides ReaderRepairRenderContext(repairState, repairs) { index, waiting ->
            if (waiting) rescuePages[index] = true else rescuePages.remove(index)
        }) {
    ReaderWorkspace(
        canDock = dockedPanels, panelVisible = inspectorOpen,
        panelWidth = panelWidth,
        panel = {
            val closeInspector: () -> Unit = {
                if (showSettings) closeReaderSettings()
                else if (showPageNavigator) closePageNavigator()
                else { showChapters = false; keyboardFocusRestore++ }
            }
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val destinations = if (pages.isNotEmpty() || showPageNavigator) ReaderInspector.entries
                        else listOf(ReaderInspector.CHAPTERS, ReaderInspector.SETTINGS)
                    MotionTabs(destinations.indexOf(inspector).coerceAtLeast(0), destinations.map { it.label }, onSelect = { index ->
                        val target = destinations[index]
                        if (target != inspector) when (target) {
                            ReaderInspector.CHAPTERS -> toggleReaderChapters()
                            ReaderInspector.PAGES -> openPageNavigator()
                            ReaderInspector.SETTINGS -> toggleReaderSettings()
                        }
                    }, modifier = Modifier.weight(1f), controlHeight = 40.dp * readerFontScale,
                        treatment = MotionTabTreatment.Soft,
                        foreground = colors.onSurface, muted = colors.onSurfaceVariant,
                        track = colors.onSurface.copy(alpha = .035f), indicator = colors.surface,
                        fullWidthIndicator = true, selectedFontWeight = FontWeight.SemiBold,
                        tooltips = destinations.map { it.description })
                    ReaderIcon(Icons.Rounded.Close, "关闭" + inspector.label, interactive = inspectorOpen,
                        buttonSize = 40.dp, onClick = closeInspector)
                }
                MotionTabContent(selected = inspector, modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentKey = { it }, order = { it.ordinal }, soft = true) { target ->
                    when (target) {
                        ReaderInspector.CHAPTERS -> chaptersPanel(true)
                        ReaderInspector.PAGES -> pagePanel(true)
                        ReaderInspector.SETTINGS -> settingsPanel(true)
                    }
                }
            }
            BackHandler(active && inspectorOpen) { closeInspector() }
        },
    ) { inspectorMounted ->
    val readerPaneWidth = readerWindow.width - (if (inspectorMounted) panelWidth else 0.dp)
    val wideReaderChrome = desktop && readerPaneWidth >= 790.dp * readerFontScale
    val compactDesktop = desktop && readerPaneWidth < 520.dp * readerFontScale
    val cutout = WindowInsets.displayCutout
    Box(Modifier.fillMaxSize().then(keyboardModifier).then(mouseReveal).drawBehind {
        // A full page already paints its paper. Only gutters and the brief handoff expose this backing.
        if (!windowGlass &&
            (sourceArrival.value < 1f || cutout.getLeft(this, layoutDirection) > 0 || cutout.getRight(this, layoutDirection) > 0)) {
            drawRect(Color.Black.copy(alpha = dimPreview.value ?: preferences.dimAmount).compositeOver(background))
        }
    }) {
        // Exactly one viewport owns the page sample. Record its final pan, handoff and dim,
        // leaving chapter-edge controls, scrollbars and the guided-mode dock outside the layer.
        val artworkModifier = Modifier.readerArtworkGesture(toolsMayRetreat, dismissReadingTools)
            .mangaHazeSource(readerBackdrop).graphicsLayer {
            alpha = .90f + .10f * sourceArrival.value
            translationX = (1f - sourceArrival.value) * 6.dp.toPx()
        }.background(if (windowGlass) background.copy(alpha = .88f) else background).drawWithContent {
            drawContent()
            val dim = dimPreview.value ?: preferences.dimAmount
            if (dim > 0f) drawRect(Color.Black.copy(alpha = dim))
        }
        Box(Modifier.fillMaxSize().then(if (loading || error != null) Modifier.clickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null,
                onClickLabel = "显示或收起阅读工具",
                onClick = { controlsVisible = !controlsVisible },
            ) else Modifier)) {
            var preparationViewport: ReaderPrefetchViewport? = null
            if (loading || error != null || pages.isEmpty()) Box(Modifier.matchParentSize().then(artworkModifier))
            when {
                loading || error != null -> if (chapterWaitVisible) ReaderImageRecovery(
                    index = null, failure = error.orEmpty(), pending = loading,
                    slow = chapterSlowLoading, stage = chapterLoadStage,
                    sourceName = currentSourceName.orEmpty(), attempt = chapterLoadAttempt,
                    startedAt = chapterWaitClock ?: chapterLoadAttempt.startedAt,
                    foreground = preferences.theme.foreground(), modifier = Modifier.align(Alignment.Center),
                    alternatives = pageRecoverySources,
                    readySourceVariants = readySourceVariants,
                    onRetry = { chapterLoadAttempt.stopped = true; retry++ },
                    onSwitch = { variant -> onReadVariant(chapter, variant, pageIndex, pages.size) },
                    onMore = { anchor ->
                        sourceTriggerAnchor = anchor
                        sourceCloseRequested = false; sourcePickerRequest = ReaderSourcePickerRequest(chapter); controlsVisible = true
                    },
                    onControls = { controlsVisible = true },
                    onStop = {
                        chapterLoadAttempt.stopped = true
                        error = "已停止等待"; loading = false
                    },
                )
                pages.isNotEmpty() -> key(chapterId, sourceIdentity, isolatedPanelLayout,
                    manualSingles.takeIf { preferences.panelEngine != PanelEngine.OFF }) {
                    if (preferences.panelEngine != PanelEngine.OFF) SideEffect { cursor.spreadResume?.retire() }
                    preparationViewport = if (preferences.panelEngine != PanelEngine.OFF) GuidedPanelReader(
                        pages = pages, headers = headers, resolvePage = resolvePage, retryPage = retryPage,
                        observePageTransfer = observePageTransfer,
                        sourceId = chapter.sourceId, prefetchRequests = sharedPrefetchRequests, prefetchFailures = sharedPrefetchFailures,
                        sourceName = currentSourceName.orEmpty(), sourceAlternatives = pageRecoverySources,
                        readySourceVariants = readySourceVariants, onPrefetchFailure = reportPrefetchFailure,
                        externalRetrySerial = currentPageRetrySerial,
                        onShowControls = { controlsVisible = true },
                        recoveryForeground = preferences.theme.foreground(),
                        onQuickSwitch = { failedIndex, variant -> repairs.select(failedIndex, variant) },
                        onRepairPage = openPageRepair,
                        onMoreSources = { anchor ->
                            sourceTriggerAnchor = anchor
                            sourceCloseRequested = false; sourcePickerRequest = ReaderSourcePickerRequest(chapter); controlsVisible = true
                        },
                        nextChapterTarget = prefetchTarget, nextChapterPages = nextChapterPages,
                        preferences = preferences, initialPage = pageIndex, initialPanel = cursor.panelIndex,
                        targetPage = targetPage,
                        onTargetConsumed = { consumeRequestedPage() },
                        onLocation = { index, panel -> pageIndex = index; cursor.panelIndex = panel; cursor.scrollOffset = 0 },
                        onSave = { index, panel -> libraryStore.saveProgress(manga, chapter, index, chapterPageCount,
                            updateRecent = recentConfirmed && chapterId == chapter.id && active && !leavingReader,
                            panelIndex = panel, panelLayout = preferences.panelLayoutKey) },
                        onReadingNavigation = { if (chapterId == chapter.id && readingEligible) recentConfirmed = true },
                        onVisibleImageChanged = { visible ->
                            imageVisible = visible
                        },
                        onNearEnd = prepareSuccessor,
                        onAtEndChanged = { atChapterEnd = it },
                        onTap = { controlsVisible = !controlsVisible }, onNext = openNextChapter,
                        onDisable = { updatePreferences(preferences.copy(panelEngine = PanelEngine.OFF)) },
                        active = readerForeground && !leavingReader && !panelBlocksReading && !showPanelModels &&
                            !showSpreadAdjustment && !showComments && !pageNavigatorBlocking && !sourcePickerBlocking &&
                            repairState.selection == null && !chapterChangeRequested,
                        backdrop = readerBackdrop, artworkModifier = artworkModifier,
                        bottomClearancePx = if (controlsVisible) bottomControlsHeightPx else 0,
                    ) else ChapterPages(
                        artworkModifier = artworkModifier,
                        spreadGroups = spreadGroups,
                        stripGutter = if (desktop) (readerPaneWidth * .015f).coerceIn(4.dp, 14.dp) else 0.dp,
                        pages = pages, sourceId = chapter.sourceId, prefetchRequests = sharedPrefetchRequests, prefetchFailures = sharedPrefetchFailures,
                        headers = headers,
                        resolvePage = resolvePage,
                        retryPage = retryPage,
                        observePageTransfer = observePageTransfer,
                        sourceAlternatives = pageRecoverySources,
                        readySourceVariants = readySourceVariants, onPrefetchFailure = reportPrefetchFailure,
                        sourceName = currentSourceName.orEmpty(),
                        onShowControls = { controlsVisible = true },
                        retryTargetIndex = currentPageRetryIndex, retryPulse = currentPageRetrySerial,
                        nextChapterTarget = prefetchTarget, nextChapterPages = nextChapterPages,
                        onQuickSwitch = { failedIndex, variant -> repairs.select(failedIndex, variant) },
                        onRepairPage = openPageRepair,
                        onMoreSources = { slot, anchor ->
                            sourceTriggerAnchor = anchor
                            sourceCloseRequested = false
                            sourcePickerRequest = ReaderSourcePickerRequest(chapter, slot)
                            controlsVisible = true
                        },
                        preferences = preferences,
                        manualSingles = layoutSingles,
                        measurements = measurements,
                        initialPage = if (preferences.mode != ReadingMode.VERTICAL && !preferences.doublePage &&
                            targetLocation == null) cursor.spreadResume?.singlePageFrom(pageIndex) ?: pageIndex else pageIndex,
                        savedSpreadResume = cursor.spreadResume,
                        modeHandoff = modeHandoff,
                        initialViewportWidth = cursor.viewportWidth,
                        initialOffset = cursor.scrollOffset,
                        target = requestedLocation,
                        trackDeferredStripJump = requestedLocation != null && deferredStripJump?.target === requestedLocation,
                        onDeferredStripJumpLanded = { request ->
                            val owner = deferredStripJump?.takeIf { it.target === request }
                            if (targetLocation === request && owner != null && active && !leavingReader &&
                                chapterId == chapter.id && !chapterChangeRequested) {
                                // The cursor may already know a saved offset that the list hasn't restored yet.
                                returnLocation = owner.initialOrigin
                                true
                            } else false
                        },
                        keyboardRequests = if (keyboardTurnOwned) keyboardRequests else emptyList(),
                        onKeyboardConsumed = { serial, count ->
                            if (keyboardRequests.firstOrNull()?.serial == serial) keyboardRequests = keyboardRequests.drop(count)
                        },
                        onPositioned = { span, origin ->
                            if (active && !leavingReader && chapterId == chapter.id && !chapterChangeRequested &&
                                (desktop || returnLocation != null)) {
                                if (origin != null) returnLocation = origin
                                val range = if (span.second == null) "${span.first + 1}" else "${span.first + 1}–${span.last + 1}"
                                actionReceipt = ReaderCommandReceipt(ReaderCommandKind.POSITION, "已定位到第 $range 页")
                            }
                        },
                        onBoundary = { last ->
                            if (desktop && active && !leavingReader) actionReceipt = ReaderCommandReceipt(
                                ReaderCommandKind.EDGE, if (last) "已到本章末页" else "已到本章首页")
                        },
                        onWaitingAtEnd = { waitingAtVerticalEnd = it },
                        onBlockedEnd = { failedIndex ->
                            if (failedIndex != null) {
                                currentPageRetryIndex = failedIndex
                                currentPageRetrySerial++
                            }
                            actionReceipt = ReaderCommandReceipt(ReaderCommandKind.EDGE,
                                if (failedIndex == null) "正在等待末屏图片加载" else "正在重试第 ${failedIndex + 1} 页")
                        },
                        onTargetConsumed = consumeRequestedPage,
                        isSpreadReturnOwnerCurrent = {
                            active && !leavingReader && !chapterChangeRequested && chapterId == chapter.id &&
                                latestReadingIdentity == (manga.id to sourceIdentity) && modeHandoff.matches(pages, headers)
                        },
                        onLocation = { at, manifest ->
                            if (manifest == null || manifest === pages) {
                                cursor.stripManifest = manifest
                                cursor.scrollOffset = at.scrollOffset
                                cursor.viewportWidth = at.viewportWidth
                                pageIndex = at.pageIndex
                            }
                        },
                        onSave = { at, manifest ->
                            if (manifest == null || manifest === pages) {
                                libraryStore.saveProgress(manga, chapter, at.pageIndex, chapterPageCount, at.scrollOffset,
                                    scrollViewportWidth = at.viewportWidth,
                                    clearLegacyLongImagePosition = preferences.mode == ReadingMode.VERTICAL,
                                    updateRecent = recentConfirmed && chapterId == chapter.id && active && !leavingReader)
                            }
                        },
                        onReadingNavigation = {
                            if (chapterId == chapter.id && readingEligible) recentConfirmed = true
                            if (actionReceipt?.kind == ReaderCommandKind.POSITION || actionReceipt?.kind == ReaderCommandKind.EDGE)
                                actionReceipt = null
                        },
                        longImagePosition = { index -> libraryStore.longImagePositionFor(manga.id, chapter.id, index) },
                        onVisibleImageChanged = { visible ->
                            imageVisible = visible
                        },
                        onNearEnd = prepareSuccessor,
                        onTap = {
                            if (keyboardReady) keyboardFocus.requestFocus()
                            controlsVisible = !controlsVisible
                        },
                        active = readerForeground && !leavingReader && !panelBlocksReading &&
                            !showSpreadAdjustment && !showComments && !sourcePickerBlocking &&
                            repairState.selection == null && !chapterChangeRequested,
                        onAtEndChanged = { atChapterEnd = it },
                        onNext = openNextChapter,
                        onPrevious = openPreviousChapter,
                        startContent = { pull ->
                            ChapterEndFooter(pull, previousChapter ?: chapter,
                                when {
                                    chaptersLoading -> "正在读取目录"
                                    chaptersError != null -> "目录暂未更新"
                                    chapterIndex < 0 -> "目录暂不可用"
                                    else -> "已到第一话"
                                }, colors.onSurface, openPreviousChapter,
                                onRetryChapters.takeIf { !chaptersLoading && (chaptersError != null || chapterIndex < 0) },
                                backdrop = readerBackdrop, previous = true)
                        },
                        endContent = { pull ->
                            val pulling by remember(pull) { derivedStateOf { pull.progress > 0f } }
                            if (!controlsVisible && (!immersive || pulling) &&
                                !showComments && !showSettings && !showChapters && !showSpreadAdjustment) {
                                ChapterEndFooter(
                                    pull = pull,
                                    actionChapter = nextChapter ?: chapter,
                                    preparing = upcomingPreparation,
                                    unavailableMessage = when {
                                        chaptersLoading -> "正在读取目录"
                                        chaptersError != null -> "目录暂未更新"
                                        chapterIndex < 0 -> "目录暂不可用"
                                        else -> "已到最后一话"
                                    },
                                    foreground = colors.onSurface, backdrop = readerBackdrop,
                                    onNext = openNextChapter,
                                    onRetry = onRetryChapters.takeIf { !chaptersLoading && (chaptersError != null || chapterIndex < 0) },
                                )
                            }

                        },
                    )
                }
            }

            // One primary-source preparation owner outlives either visual renderer.
            // The descriptor is returned synchronously from the selected branch above.
            val latestPreparationViewport by rememberUpdatedState(preparationViewport)
            LaunchedEffect(experience, readerForeground, leavingReader, loading, imageVisible, pages) {
                snapshotFlow {
                    val viewport = latestPreparationViewport
                    readerForeground && !leavingReader && (loading || viewport?.active == true &&
                        (viewport.foregroundPending || !imageVisible && !viewport.visibleRange().let { (first, last) ->
                            readerRangeSettled(pages, first, last, viewport.loaded, viewport.failedLoads)
                        }))
                }.collect { experience.setReaderWaiting(it) }
            }
            // Use the renderer's actual spread/window, including covers, wide artwork and
            // manual singles. The saved cursor alone describes only one half of a spread.
            val enhancementViewport by rememberUpdatedState(preparationViewport)
            val enhancementCursor by rememberUpdatedState(pageIndex)
            LaunchedEffect(enhancement, pages, preparationWindow.direction, readerForeground,
                leavingReader, chapterChangeRequested, enhancementPolicy,
                experienceBudget.enhancementAhead, experienceBudget.enhancementProtected) {
                snapshotFlow {
                    val viewport = enhancementViewport
                    val range = viewport?.visibleRange?.invoke()
                    val visible = range?.let { (first, last) ->
                        (first..last).filter { it in pages.indices }.toSet()
                    }.orEmpty()
                    // Share prefetch's established reading intent. A brief backward glance
                    // must not turn enhancement around while original preparation stays ahead.
                    val direction = if (preparationWindow.direction < 0) -1 else 1
                    val next = range?.let { (first, last) ->
                        readerDirectionalPages(first, last, pages.size, 1, direction,
                            viewport?.groups, completeSpreads = true).toSet()
                    }.orEmpty()
                    val ahead = range?.takeIf { enhancementPolicy.tier != QualityTier.ORIGINAL &&
                        PreparationMode.SMART in enhancementPolicy.preparation }?.let { (first, last) ->
                        readerDirectionalPages(first, last, pages.size, experienceBudget.enhancementAhead,
                            direction, viewport?.groups, completeSpreads = true).toSet()
                    }.orEmpty()
                    ReaderEnhancementWindow(enhancementCursor.takeIf { it in visible }
                        ?: visible.minOrNull() ?: enhancementCursor, direction, visible, next, ahead)
                }.distinctUntilChanged().collect { window ->
                    enhancement.updateWindow(window.page, window.direction, pages.size,
                        readerForeground && !leavingReader && !chapterChangeRequested && window.visible.isNotEmpty(),
                        enhancementPolicy, experience.state.value, visiblePages = window.visible,
                        nextVisiblePages = window.next, aheadWindow = window.ahead)
                }
            }
            preparationViewport?.takeIf { chapterRead == null }?.let { viewport ->
                AdjacentPagePrefetch(pages, headers, preferences.mode, viewport.composed, viewport.loaded,
                    sharedPrefetchRequests, prefetchPage, scriptPrefetch = scriptPrefetch,
                    enabled = viewport.active, foregroundActive = viewport.active, sourceId = chapter.sourceId,
                    viewportWidth = viewport.width, viewportHeight = viewport.height,
                    onPageFailure = viewport.failed, onPageRecovered = viewport.recovered,
                    onOriginalVerified = { index ->
                        if (sharedPrefetchFailures[index] == ReaderPrefetchFailure.Source)
                            sharedPrefetchFailures.remove(index)
                    },
                    onPageDimensions = viewport.dimensions, position = viewport.position, groups = viewport.groups,
                    scrollDirection = viewport.scrollDirection, directionAnchor = viewport.directionAnchor,
                    directionBaseline = viewport.directionBaseline, layoutKey = viewport.layoutKey,
                    retainOriginalsAcrossLayouts = true,
                    prepareEnhancementAhead = enhancementPolicy.tier != QualityTier.ORIGINAL &&
                        PreparationMode.SMART in enhancementPolicy.preparation,
                    failedLoads = viewport.failedLoads, download = activeDownload, visibleRange = viewport.visibleRange)
            }
        }

        val toolsPresence = updateTransition(readerToolsVisible, label = "reader-tools")
        val liveSwitchNotice: ReaderSwitchNotice? = remember(
            manga.id, chapterId, sourceIdentity, sourceLoading, sourceSwitchName, sourceSwitchWait, sourceError,
        ) {
            when {
                sourceLoading && sourceSwitchName.isNotBlank() ->
                    ReaderSwitchNotice.Preparing(sourceSwitchName, sourceSwitchWait.startedAt)
                sourceError != null -> ReaderSwitchNotice.Failed(sourceError)
                else -> null
            }
        }
        val latestSwitchNotice by rememberUpdatedState(liveSwitchNotice)
        var lastSwitchNotice by remember(manga.id) { mutableStateOf<ReaderSwitchNotice?>(null) }
        if (liveSwitchNotice != null && lastSwitchNotice !== liveSwitchNotice)
            SideEffect { lastSwitchNotice = liveSwitchNotice }
        val switchPresence = remember(manga.id) { MutableTransitionState(false) }
        switchPresence.targetState = liveSwitchNotice != null
        val switchPresent = switchPresence.currentState || switchPresence.targetState || !switchPresence.isIdle
        // The switch and command surfaces share the measured top clearance. Keep
        // this space through toolbar exit to avoid crossing an active title button.
        val clearToolbar = (readerToolsVisible || toolsPresence.currentState) && topControlsHeightPx > 0
        val noticeSlot = Modifier.align(if (desktop) Alignment.TopEnd else Alignment.TopCenter)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(if (clearToolbar) WindowInsetsSides.Horizontal
                else WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(start = 12.dp, end = 14.dp, top = if (clearToolbar)
                with(LocalDensity.current) { topControlsHeightPx.toDp() } + 5.dp else 15.dp)
        AnimatedVisibility(switchPresence, modifier = noticeSlot,
            enter = fadeIn(tween(if (motionEnabled) MangaMotion.Quick else 0)),
            exit = fadeOut(tween(if (motionEnabled) MangaMotion.Quick else 0))) {
            // The operation can finish before the fade. Keep its last real content, not an invented error.
            val notice = liveSwitchNotice ?: lastSwitchNotice ?: return@AnimatedVisibility
            val live = notice === liveSwitchNotice && readerForeground && !leavingReader
            LiquidGlassSurface(readerBackdrop, Modifier.widthIn(max = 420.dp)
                .motionInputGate(live),
                role = GlassSurfaceRole.POPOVER, cornerRadius = 18.dp, softCard = true) {
                Row(Modifier.padding(start = 13.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (notice is ReaderSwitchNotice.Preparing) CircularProgressIndicator(Modifier.size(13.dp), strokeWidth = 1.4.dp,
                        color = colors.onSurfaceVariant)
                    Column(Modifier.weight(1f, fill = false)) {
                        Text(when (notice) {
                            is ReaderSwitchNotice.Preparing -> "准备来源 · ${notice.name}"
                            is ReaderSwitchNotice.Failed -> readerPageErrorLabel(notice.error) + " · 已保留当前页"
                        },
                            fontSize = 12.sp, color = colors.onSurface, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                        if (notice is ReaderSwitchNotice.Preparing) ReaderWaitCaption(notice.startedAt, true, colors.onSurfaceVariant)
                    }
                    if (notice is ReaderSwitchNotice.Failed) TextButton(enabled = live, onClick = {
                        if (latestSwitchNotice !== notice) return@TextButton
                        sourceCloseRequested = false; sourcePickerRequest = ReaderSourcePickerRequest(chapter); controlsVisible = true
                    }) { Text("其他来源", fontSize = 11.sp, color = colors.onSurface) }
                    ReaderIcon(Icons.Rounded.Close, if (notice is ReaderSwitchNotice.Preparing) "停止换源" else "关闭换源提示",
                        interactive = active && !leavingReader && live, onClick = {
                            if (latestSwitchNotice === notice) onDismissSourceSwitch(sourceSwitchRequest)
                        })
                }
            }
        }

        if (commentsAvailable && !hideAmbientChrome && active && !leavingReader && atChapterEnd && !loading && error == null &&
            !showComments && !showSettings && !showChapters && !showSpreadAdjustment &&
            !showReaderActions && !readerActionsPresent && !pageNavigatorBlocking && !sourcePickerBlocking &&
            !readerStatusInspecting && !progressInteracting) {
            val bottom = if (controlsVisible) with(LocalDensity.current) {
                (bottomControlsHeightPx - dev.mangaflow.reader.readerNavigationInsets().getBottom(this)).coerceAtLeast(0).toDp()
            } else 0.dp
            val anchor = Modifier.align(Alignment.BottomStart)
                .windowInsetsPadding(dev.mangaflow.reader.readerNavigationInsets().union(WindowInsets.displayCutout)
                    .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
            if (discussionState != null) ChapterEndComments(chapterId = chapterId, state = discussionState,
                backdrop = readerBackdrop, bottomClearance = bottom, touchExploration = touchExploration,
                onOpen = { openDiscussion(discussionEnd) }, modifier = anchor, buttonModifier = discussionEnd.modifier)
            else PrivateChapterDiscussionButton(readerBackdrop, onOpen = { openDiscussion(discussionEnd) },
                modifier = anchor.readerChapterEndClearance(bottom).then(discussionEnd.modifier))
        }

        val statusAvailable = readerForeground && !leavingReader && !panelBlocksReading && !showPanelModels &&
            !showEnhancement && !compareEnhancement && !showSpreadAdjustment && !showComments && !pageNavigatorBlocking &&
            !sourcePickerBlocking && !chapterChangeRequested && !showReaderActions && !readerActionsPresent &&
            repairState.selection == null
        key(enhancement) {
            ReaderEnhancementPulse(enhancementPolicy, enhancementState, pageIndex,
                visible = statusAvailable && !controlsVisible && !readerStatusOpen && !inspectorOpen &&
                    !touchExploration && !sourceLoading && sourceError == null,
                modifier = Modifier.align(Alignment.TopEnd)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.End))
                    .padding(14.dp))
        }
        // Give both status slots their own room. In very short/split windows or at large text sizes
        // the familiar single rows keep their original dimensions and actions.
        val copyDock = platformKind == PlatformKind.ANDROID && manga.sourceId == "copy" &&
            readerPaneWidth >= 330.dp * readerFontScale && readerWindow.height >= 350.dp
        val windowsCopyDock = windowsPlatform && manga.sourceId == "copy" && readerPaneWidth >= 360.dp * readerFontScale
        val windowsPrefetchWidth = (72.dp * readerFontScale).coerceAtMost(104.dp)
        val statusButton: @Composable (ReaderPrefetchTreatment) -> Unit = { treatment ->
            val bounds = when (treatment) {
                ReaderPrefetchTreatment.COPY_TOUCH -> Modifier.width(64.dp * readerFontScale)
                ReaderPrefetchTreatment.WINDOWS_DOCK -> Modifier.width(windowsPrefetchWidth)
                ReaderPrefetchTreatment.STANDARD -> Modifier.widthIn(min = 48.dp, max = (68.dp * readerFontScale).coerceAtMost(100.dp))
            }
            ReaderPrefetchButton(preparationTracker.state, enabled = readerToolsVisible && statusAvailable,
                modifier = bounds.focusRequester(statusControlFocus), treatment = treatment) {
                restoreStatusFocus = false
                readerStatusOpen = true
            }
        }
        val canToggleSpread = preferences.panelEngine == PanelEngine.OFF &&
            preferences.mode in setOf(ReadingMode.RIGHT_TO_LEFT, ReadingMode.LEFT_TO_RIGHT)
        val toggleSpread: () -> Unit = {
            cursor.scrollOffset = 0
            updatePreferences(preferences.copy(doublePage = !preferences.doublePage))
            keyboardFocusRestore++
        }
        val openQuality: () -> Unit = { showEnhancement = true; controlsVisible = true }
        val repairActions = chapterRead == null && statusPlacement == ReaderStatusPlacement.HIDDEN &&
            repairState.replacements.containsKey(pageIndex)
        // Compact Android already exposes the same spread setting in Reader Settings.
        // Don't reserve an overflow slot for it; that slot can fit the chapter discussion.
        val compactPhone = platformKind == PlatformKind.ANDROID && readerPaneWidth < 460.dp * readerFontScale
        val moreReadingTools = compactPhone && repairActions
        ReaderToolPresence(toolsPresence, top = true, modifier = Modifier.align(Alignment.TopCenter)
            .onSizeChanged { topControlsHeightPx = it.height }) { interactive ->
            ReaderHeadingBar(desktop, readerBackdrop, interactive, titleInteraction, toolsInteraction, chromeContacts,
                modifier = (if (desktop) Modifier.onFocusChanged { topChromeFocused = it.hasFocus }.focusGroup() else Modifier)
                    .windowInsetsPadding(dev.mangaflow.reader.readerStatusInsets().union(WindowInsets.displayCutout)
                        .union(WindowInsets.captionBar).only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .then(if (desktop) Modifier.padding(horizontal = 12.dp, vertical = 8.dp).widthIn(max = readerDockWidth).fillMaxWidth()
                        else Modifier.widthIn(max = MangaLayout.ListWidth).fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)),
                identity = {
                    ReaderIcon(Icons.AutoMirrored.Rounded.ArrowBack,
                        if (downloadedRead != null) "返回下载" else "返回漫画详情", interactive = readerToolsVisible,
                        buttonSize = ReaderDockActionSize, onClick = leaveReader)
                    val headingText = chapter.title.ifBlank { manga.title }
                    val pageSource = repairState.replacements[pageIndex]?.let {
                        "补页 · ${it.variant.sourceName} 第 ${it.page.index + 1} 页"
                    } ?: currentSourceName?.takeIf { chapter.variants.size > 1 }
                    val context = listOfNotNull(
                        pageSource, manga.title, chapter.group.takeIf { hasMultipleGroups },
                        clock.takeUnless { wideReaderChrome },
                    ).filter { it.isNotBlank() && it != headingText }.distinct().joinToString(" · ")
                    Column(Modifier.weight(1f, fill = !desktop)
                        .padding(start = if (desktop) 4.dp else 3.dp, end = if (desktop) 12.dp else 4.dp, top = 5.dp, bottom = 5.dp)) {
                        Text(headingText, modifier = Modifier.semantics { heading() },
                            fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE), color = colors.onSurface,
                            fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (context.isNotBlank()) Text(mangaNumberText(context),
                            color = colors.onSurfaceVariant, fontSize = 12.sp, lineHeight = 16.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (wideReaderChrome && clock.isNotBlank()) Text(mangaNumberText(clock),
                        modifier = Modifier.padding(end = 12.dp), color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }, tools = {
                    if (!desktop && !compactPhone && canToggleSpread) {
                        TextButton(enabled = readerToolsVisible, onClick = toggleSpread, contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text(if (preferences.doublePage) "双页" else "单页", color = colors.onSurface, fontSize = 12.sp)
                        }
                    }
                    if (!desktop && !compactPhone && repairActions) {
                        ReaderIcon(Icons.Rounded.Refresh, "恢复本页原图", interactive = readerToolsVisible,
                            onClick = { repairs.undo(pageIndex) })
                        ReaderIcon(Icons.Rounded.Tune, "调整本页备用来源与对齐", interactive = readerToolsVisible,
                            onClick = { openPageRepair(pageIndex) })
                    }
                    if (statusPlacement == ReaderStatusPlacement.TOP) statusButton(ReaderPrefetchTreatment.STANDARD)
                    if (wideReaderChrome) {
                        TextButton(onClick = ::toggleReaderChapters, enabled = readerToolsVisible,
                            modifier = Modifier.clip(RoundedCornerShape(12.dp))
                                .background(if (showChapters) colors.onSurface.copy(alpha = .065f) else Color.Transparent),
                            contentPadding = PaddingValues(horizontal = 9.dp)) {
                            Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(16.dp),
                                tint = if (showChapters) colors.onSurface else colors.onSurfaceVariant)
                            Spacer(Modifier.width(5.dp))
                            Text("目录", color = colors.onSurface, style = MaterialTheme.typography.labelMedium)
                        }
                    } else if (desktop) ReaderIcon(Icons.AutoMirrored.Outlined.MenuBook,
                        if (showChapters) "收起章节目录" else "章节目录", interactive = readerToolsVisible,
                        buttonSize = 42.dp, emphasis = if (showChapters) 1f else .82f, onClick = ::toggleReaderChapters)
                    Box {
                        val signal = visibleEnhancementSignal(enhancementPolicy, enhancementState, pageIndex)
                        ReaderIcon(Icons.Rounded.AutoAwesome, "画质与性能，${signal.label}", interactive = readerToolsVisible,
                            buttonSize = if (desktop) 42.dp else 48.dp,
                            emphasis = if (signal.showing || showEnhancement) 1f else .82f, onClick = openQuality)
                        EnhancementSignalMark(signal, Modifier.align(Alignment.TopEnd).padding(4.dp))
                    }
                    if (!compactDesktop) ReaderIcon(Icons.Rounded.Tune, if (desktop) "阅读设置与快捷键" else "阅读设置",
                        interactive = readerToolsVisible, emphasis = if (showSettings) 1f else .82f,
                        buttonSize = if (desktop) 42.dp else 48.dp,
                        onClick = ::toggleReaderSettings)
                    if (!compactDesktop && fullscreen != null) ReaderIcon(
                        if (immersive) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                        if (immersive) "退出全屏（Esc）" else "沉浸全屏（F11）",
                        interactive = readerToolsVisible, buttonSize = if (desktop) 42.dp else 48.dp,
                        onClick = { fullscreen.setActive(!immersive) },
                    )
                })
        }

        ReaderToolPresence(toolsPresence, top = false, modifier = Modifier.align(Alignment.BottomCenter)
            .onSizeChanged { bottomControlsHeightPx = it.height }) { interactive ->
            Box((if (desktop) Modifier.onFocusChanged { bottomChromeFocused = it.hasFocus }.focusGroup() else Modifier)
                .windowInsetsPadding(dev.mangaflow.reader.readerNavigationInsets().union(WindowInsets.displayCutout)
                    .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 12.dp)
                .widthIn(max = readerDockWidth).fillMaxWidth()) {
                LiquidGlassSurface(
                    state = readerBackdrop,
                    role = GlassSurfaceRole.READING_DOCK,
                    preferSource = true,
                    trackPointer = true,
                    interactionSource = bottomChromeInteraction,
                    softCard = true,
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = if (desktop) 20.dp else 28.dp,
                ) {
                    Column(Modifier.fillMaxWidth().motionInputGate(interactive).readerControlContact(chromeContacts)
                        .hoverable(bottomChromeInteraction, enabled = desktop && interactive)) {
                    val quality: (@Composable () -> Unit)? = if (enhancementPolicy.tier != QualityTier.ORIGINAL && pages.isNotEmpty()) ({
                        ReaderEnhancementReceipt(enhancementPolicy, enhancementState, pageIndex,
                            peek = originalPeek, focused = originalFocused, onDetails = openQuality,
                            compactDock = copyDock, windowsDock = windowsCopyDock,
                            interactive = interactive && readerToolsVisible && statusAvailable && !sourceLoading)
                    }) else null
                    if (copyDock) AndroidCopyReaderDockStatus(quality,
                        if (statusPlacement == ReaderStatusPlacement.BOTTOM) ({ statusButton(ReaderPrefetchTreatment.COPY_TOUCH) }) else null)
                    else quality?.invoke()
                    ReaderDockGroups(desktop, Modifier, progress = {
                        if (pages.isNotEmpty()) key(manga.id, sourceIdentity, pages.size) {
                            val canSeek = readerToolsVisible && readerForeground && !leavingReader &&
                                (!desktop || LocalWindowInfo.current.isWindowFocused) &&
                                !chapterChangeRequested && !sourcePickerBlocking && !sourceLoading && chapterId == chapter.id
                            val showPageSteps = wideReaderChrome && preferences.panelEngine == PanelEngine.OFF
                            val showSourceControl = canChooseSource || sourceLoading
                            // Reserve real rail width after the current controls, not after the outer dock estimate.
                            val windowsAuxAfterCounter = if (windowsCopyDock && statusPlacement == ReaderStatusPlacement.BOTTOM)
                                windowsPrefetchWidth + 5.dp + (if (showPageSteps) ReaderDockActionSize * 2 else 0.dp) +
                                    (if (showSourceControl) 44.dp else 0.dp) + 12.dp + 84.dp * readerFontScale
                            else null
                            ReaderProgressSlider(
                                pageIndex = pageIndex, pages = pages, pendingPage = targetPage, currentSpread = currentSpread,
                                collections = collectedPictures,
                                showSpreadRange = preferences.panelEngine == PanelEngine.OFF &&
                                    preferences.doublePage && preferences.mode != ReadingMode.VERTICAL,
                                enabled = canSeek,
                                onSeek = { destination ->
                                    if (canSeek && destination in pages.indices) {
                                        val from = cursor.location(pageIndex)
                                        // Scrubbing back to this visible page restores the exact vertical offset.
                                        val target = if (destination == pageIndex || currentSpread?.contains(destination) == true)
                                            from else ReaderReturnLocation(destination, 0)
                                        requestReadingPosition(target, from)
                                    }
                                },
                                onOpenNavigator = ::openPageNavigator,
                                onInteractionChanged = { engaged ->
                                    progressInteracting = engaged
                                    if (desktop && !engaged) keyboardFocusRestore++
                                },
                                compactDock = copyDock, windowsAuxAfterCounter = windowsAuxAfterCounter,
                                statusContent = if (!copyDock && statusPlacement == ReaderStatusPlacement.BOTTOM) ({ fixed ->
                                    if (fixed) Row(verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Box(Modifier.width(1.dp).height(24.dp).background(colors.onSurface.copy(alpha = .12f)))
                                        statusButton(ReaderPrefetchTreatment.WINDOWS_DOCK)
                                    } else statusButton(ReaderPrefetchTreatment.STANDARD)
                                }) else null,
                                pageControls = { counter ->
                                    val mayTurn = readerToolsVisible && keyboardTurnOwned
                                    ReaderPageStepButtons(
                                        showSteps = showPageSteps,
                                        forwardOnLeft = preferences.mode != ReadingMode.VERTICAL && preferences.swipeRightForNext(desktop = true),
                                        previousEnabled = mayTurn && (currentSpread?.first ?: pageIndex) > 0,
                                        nextEnabled = mayTurn && (waitingAtVerticalEnd ||
                                            if (preferences.mode == ReadingMode.VERTICAL) !atChapterEnd
                                            else (currentSpread?.last ?: pageIndex) < pages.lastIndex),
                                        counter = counter,
                                    ) { action -> requestTurn(action) }
                                },
                                sourceContent = {
                                    if (showSourceControl) Box(
                                        Modifier.width(44.dp).heightIn(min = 44.dp)
                                            .onGloballyPositioned { coordinates ->
                                                val origin = coordinates.localToScreen(Offset.Zero)
                                                if (origin.isSpecified) sourceTriggerAnchor = Rect(origin,
                                                    Size(coordinates.size.width.toFloat(), coordinates.size.height.toFloat()))
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (sourceLoading) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 1.4.dp)
                                        else ReaderSourceStack(
                                            chapter = chapter,
                                            enabled = readerToolsVisible && active && !leavingReader,
                                            onOpen = {
                                                sourceCloseRequested = false
                                                sourcePickerRequest = ReaderSourcePickerRequest(chapter)
                                            },
                                        )
                                    }
                                },
                            )
                        }
                        if (pages.isEmpty() && !copyDock && statusPlacement == ReaderStatusPlacement.BOTTOM) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                statusButton(if (windowsCopyDock) ReaderPrefetchTreatment.WINDOWS_DOCK else ReaderPrefetchTreatment.STANDARD)
                            }
                        }
                    }, actions = {
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val canCorrectSpread = preferences.panelEngine == PanelEngine.OFF && preferences.doublePage &&
                                preferences.mode in setOf(ReadingMode.RIGHT_TO_LEFT, ReadingMode.LEFT_TO_RIGHT)
                            val buttonSlots = with(LocalDensity.current) {
                                constraints.maxWidth / ReaderDockActionSize.roundToPx().coerceAtLeast(1)
                            }
                            val reserveSecondarySlot = desktop || moreReadingTools || buttonSlots < 6 || canCorrectSpread ||
                                returnLocation != null || (canChooseSource && pages.isEmpty())
                            val finalSlots = if (reserveSecondarySlot) 2 else 1
                            val chapterGroupSlots = if (desktop) 2 else 3
                            val inlineChapterNavigation = buttonSlots >= chapterGroupSlots + finalSlots
                            val inlineCatalog = !desktop && buttonSlots >= 1 + finalSlots
                            val chapterSlots = if (inlineChapterNavigation) chapterGroupSlots else if (inlineCatalog) 1 else 0
                            val extraSlots = (buttonSlots - chapterSlots - finalSlots).coerceIn(0, 2)
                            val inlinePicture = extraSlots >= 1
                            val inlineComments = extraSlots >= 2
                            val pictureLabel = if (currentPictureCollected) "取消画面收藏"
                                else if (currentSpread?.second != null) "收藏当前跨页" else "收藏当前画面"
                            val pictureIcon = if (currentPictureCollected) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder
                            val toggleCurrentPicture: () -> Unit = {
                                currentSpread?.let { togglePicture(it.first, it.last) }
                            }
                            val openPrevious: () -> Unit = {
                                openPreviousChapter?.invoke()
                            }
                            val canChangeChapter = active && !leavingReader && !sourcePickerBlocking &&
                                !chapterChangeRequested && chapterId == chapter.id
                            val canGoPrevious = canChangeChapter && openPreviousChapter != null
                            val canGoNext = canChangeChapter && openNextChapter != null
                            val commentsLabel = when {
                                privateDiscussion != null -> "本话私有讨论"
                                commentsAvailable -> "本章评论"
                                else -> "本章暂未提供讨论"
                            }
                            var savingChapter by remember(chapterId) { mutableStateOf(false) }
                            val downloaded = activeDownload?.status == DownloadStatus.COMPLETED
                            val downloading = activeDownload?.status in listOf(DownloadStatus.QUEUED, DownloadStatus.RUNNING, DownloadStatus.WAITING)
                            val downloadLabel = when {
                                savingChapter -> "正在准备本章下载"
                                activeDownload?.status == DownloadStatus.QUEUED -> "下载排队中，点击暂停"
                                activeDownload?.status == DownloadStatus.WAITING -> "等待恢复下载，点击暂停"
                                downloading -> activeDownload?.let { entry ->
                                    if (entry.totalPages > 0) "下载 ${entry.completedPages} / ${entry.totalPages} 页，点击暂停"
                                    else "正在获取本章页数，点击暂停"
                                } ?: "正在下载本章，点击暂停"
                                downloaded -> "本章已下载"
                                localImport -> "本地章节无需下载"
                                activeDownload?.status == DownloadStatus.PAUSED -> "下载已暂停，点击继续"
                                activeDownload?.status == DownloadStatus.FAILED -> "重试下载"
                                else -> "保存本章"
                            }
                            val secondaryActions = desktop || moreReadingTools || !inlineChapterNavigation || (!inlineCatalog && !desktop) ||
                                (!inlinePicture && currentSpread != null) ||
                                (!inlineComments && pages.isNotEmpty() && commentsAvailable) ||
                                (canChooseSource && pages.isEmpty()) || canCorrectSpread || returnLocation != null
                            LaunchedEffect(secondaryActions) {
                                if (!secondaryActions) showReaderActions = false
                            }
                            val saveChapter: () -> Unit = {
                                if (downloading) activeDownload?.let { downloadStore.pause(it.id) }
                                else if (!savingChapter) {
                                    savingChapter = true
                                    val expectedEntry = activeDownload
                                    val chapterToSave = chapter
                                    onRequestNotificationPermission()
                                    scope.launch {
                                        try {
                                            val route = downloadStore.routeForReadingDownload(manga.id, chapterToSave.id,
                                                expectedEntry, useLatestDefaults = expectedEntry?.status != DownloadStatus.PAUSED)
                                            val prepared = dev.mangaflow.data.foregroundRequest("下载章节图片") {
                                                repository.prepareDownload(adultImageContext,
                                                    chapterSourceMangaId(manga.id, chapterToSave), chapterToSave.id,
                                                    route, forceRefresh = expectedEntry?.needsSourceRefresh == true)
                                            }
                                            val saved = if (expectedEntry != null)
                                                downloadStore.refreshReadingDownload(manga, chapterToSave, prepared.pages,
                                                    prepared.headers, expectedEntry, route = route)
                                            else { downloadStore.enqueue(manga, chapterToSave, prepared.pages,
                                                prepared.headers, route = route); true }
                                            if (saved) actionReceipt = ReaderCommandReceipt(ReaderCommandKind.DOWNLOAD, "正在保存本章，可继续阅读")
                                        } catch (cancelled: CancellationException) { throw cancelled }
                                        catch (failure: Exception) {
                                            actionReceipt = ReaderCommandReceipt(ReaderCommandKind.ISSUE, failure.message ?: "无法保存本章")
                                        }
                                        finally { savingChapter = false }
                                    }
                                }
                            }
                            val usedSlots = chapterSlots + extraSlots + if (secondaryActions) 2 else 1
                            val catalogWidth = ReaderDockActionSize + 32.dp * readerFontScale
                            val labelCatalog = inlineCatalog && maxWidth >=
                                ReaderDockActionSize * (usedSlots - 1).toFloat() + catalogWidth + 4.dp
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                if (inlineChapterNavigation) ReaderIcon(
                                    if (desktop) Icons.Outlined.SkipPrevious else Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "上一章",
                                    enabled = canGoPrevious, interactive = readerToolsVisible,
                                    buttonSize = ReaderDockActionSize, onClick = openPrevious)
                                if (labelCatalog) TextButton(onClick = ::toggleReaderChapters, enabled = readerToolsVisible,
                                    modifier = Modifier.width(catalogWidth).heightIn(min = ReaderDockActionSize),
                                    contentPadding = PaddingValues(horizontal = 6.dp)) {
                                    Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(18.dp),
                                        tint = colors.onSurfaceVariant)
                                    Spacer(Modifier.width(5.dp))
                                    Text("目录", style = MaterialTheme.typography.labelMedium,
                                        color = colors.onSurface, maxLines = 1)
                                } else if (inlineCatalog) ReaderIcon(
                                    Icons.AutoMirrored.Outlined.MenuBook, "章节目录", interactive = readerToolsVisible,
                                    buttonSize = ReaderDockActionSize, onClick = ::toggleReaderChapters)
                                if (inlineChapterNavigation) ReaderIcon(
                                    if (desktop) Icons.Outlined.SkipNext else Icons.AutoMirrored.Rounded.KeyboardArrowRight, "下一章",
                                    enabled = canGoNext, interactive = readerToolsVisible, buttonSize = ReaderDockActionSize,
                                    onClick = { openNextChapter?.invoke() })
                                Spacer(Modifier.weight(1f))
                                if (inlinePicture) {
                                    val finished = LocalReaderActionFinished.current
                                    MotionIconButton(onClick = { toggleCurrentPicture(); finished() },
                                        enabled = currentSpread != null && readerToolsVisible,
                                        modifier = Modifier.size(ReaderDockActionSize), tooltip = pictureLabel) {
                                        // Page changes replace the glyph, never the button/focus owner.
                                        key(sourceIdentity, currentSpread) {
                                            ReaderCollectionMark(currentPictureCollected, pictureLabel, 21.dp)
                                        }
                                    }
                                }
                                if (inlineComments) Box(discussionButton.modifier) {
                                    ReaderIcon(Icons.Outlined.Forum, commentsLabel, enabled = pages.isNotEmpty() && commentsAvailable,
                                        interactive = readerToolsVisible, buttonSize = ReaderDockActionSize,
                                        onClick = { openDiscussion(discussionButton) })
                                }
                                key(chapterId) {
                                    Box {
                                        if (secondaryActions) ReaderIcon(Icons.Outlined.MoreHoriz, "其他阅读操作", interactive = readerToolsVisible,
                                            buttonSize = ReaderDockActionSize) { showReaderActions = !showReaderActions }
                                        CompactGlassPopover(
                                            visible = secondaryActions && showReaderActions && readerToolsVisible && active && !leavingReader,
                                            backdrop = readerBackdrop, aboveAnchor = true,
                                            sizeToContent = desktop, actionNavigation = desktop,
                                            maximumWidth = if (desktop) 264.dp * readerFontScale.coerceAtMost(1.5f) else 264.dp,
                                            onDismiss = { showReaderActions = false },
                                            onPresenceChange = { readerActionsPresent = it },
                                        ) {
                                            if (compactDesktop) {
                                                CompactMenuAction(Icons.Rounded.Tune, "阅读设置与快捷键", enabled = showReaderActions) {
                                                    showReaderActions = false
                                                    toggleReaderSettings()
                                                }
                                                if (fullscreen != null) CompactMenuAction(
                                                    if (immersive) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                                                    if (immersive) "退出全屏（Esc）" else "沉浸全屏（F11）", enabled = showReaderActions) {
                                                    showReaderActions = false
                                                    fullscreen.setActive(!immersive)
                                                }
                                            }
                                            if (desktop && canToggleSpread) CompactMenuAction(Icons.AutoMirrored.Outlined.MenuBook,
                                                if (preferences.doublePage) "切换到单页" else "切换到双页", enabled = showReaderActions) {
                                                showReaderActions = false
                                                toggleSpread()
                                            }
                                            if (desktop) CompactMenuAction(Icons.Rounded.AutoAwesome, "画质与性能", enabled = showReaderActions) {
                                                showReaderActions = false
                                                openQuality()
                                            }
                                            if (!inlineChapterNavigation) {
                                                CompactMenuAction(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "上一章",
                                                    enabled = showReaderActions && canGoPrevious) {
                                                    showReaderActions = false
                                                    openPrevious()
                                                }
                                            }
                                            if (!inlineCatalog && !desktop) CompactMenuAction(Icons.AutoMirrored.Outlined.MenuBook, "章节目录",
                                                enabled = showReaderActions) {
                                                showReaderActions = false
                                                toggleReaderChapters()
                                            }
                                            if (!inlineChapterNavigation) {
                                                CompactMenuAction(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "下一章",
                                                    enabled = showReaderActions && canGoNext) {
                                                    showReaderActions = false
                                                    openNextChapter?.invoke()
                                                }
                                            }
                                            if (!inlinePicture) CompactMenuAction(pictureIcon, pictureLabel,
                                                enabled = showReaderActions && currentSpread != null) {
                                                showReaderActions = false
                                                toggleCurrentPicture()
                                            }
                                            if (!inlineComments && (!desktop || pages.isNotEmpty() && commentsAvailable)) {
                                                Box(discussionButton.modifier) {
                                                    CompactMenuAction(Icons.Outlined.Forum, commentsLabel,
                                                        enabled = showReaderActions && pages.isNotEmpty() && commentsAvailable) {
                                                        openDiscussion(discussionButton)
                                                        showReaderActions = false
                                                    }
                                                }
                                            }
                                            if (canChooseSource && pages.isEmpty()) {
                                                CompactMenuAction(Icons.Outlined.Source, "本章来源", enabled = showReaderActions) {
                                                    showReaderActions = false
                                                    sourceCloseRequested = false
                                                    sourcePickerRequest = ReaderSourcePickerRequest(chapter)
                                                }
                                            }
                                            if (canCorrectSpread) {
                                                CompactMenuAction(Icons.Rounded.Tune, "校正双页", enabled = showReaderActions) {
                                                    showReaderActions = false
                                                    showSpreadAdjustment = true
                                                }
                                            }
                                            if ((desktop || compactPhone) && repairActions) {
                                                CompactMenuAction(Icons.Rounded.Refresh, "恢复本页原图", enabled = showReaderActions) {
                                                    showReaderActions = false
                                                    repairs.undo(pageIndex)
                                                }
                                                CompactMenuAction(Icons.Rounded.Tune, "调整本页备用来源与对齐", enabled = showReaderActions) {
                                                    showReaderActions = false
                                                    openPageRepair(pageIndex)
                                                }
                                            }
                                            if (returnLocation != null) {
                                                CompactMenuAction(Icons.AutoMirrored.Rounded.Undo, "返回刚才的位置", enabled = showReaderActions) {
                                                    showReaderActions = false
                                                    returnToReadingPosition()
                                                }
                                            }
                                        }
                                    }
                                }
                                ReaderDownloadAction(
                                    chapterId = chapterId, entry = activeDownload, submitting = savingChapter,
                                    label = downloadLabel,
                                    enabled = pages.isNotEmpty() && !downloaded && !localImport && !savingChapter,
                                    interactive = readerToolsVisible && active && !leavingReader,
                                    onClick = saveChapter,
                                )
                            }
                        }
                    })
                    }
                }
            }
        }

        ReaderExperienceStatus(
            visible = statusAvailable,
            open = readerStatusOpen,
            onClose = { restoreFocus ->
                restoreStatusFocus = restoreFocus
                readerStatusOpen = false
            },
            sessionKey = sourceIdentity, store = experience,
            standbys = if (chapterRead == null) currentSourceStandbys else emptyList(),
            alternativeCount = alternativeSources.size, backdrop = readerBackdrop,
            preparationUpdates = preparationTracker.state,
            enhancement = enhancementState, enhancementPolicy = enhancementPolicy,
            enhancementSettings = enhancementCenter.settings, enhancementContent = enhancementContent,
            currentPage = pageIndex.takeIf { pages.isNotEmpty() && !loading && error == null },
            onOpenEnhancement = { showEnhancement = true; controlsVisible = true },
            chapterLoading = loading, chapterUnavailable = error != null,
            imageVisible = imageVisible, localChapter = localImport,
            downloadedChapter = activeDownload?.status == DownloadStatus.COMPLETED,
            repairedPages = repairState.replacements.size, repairBusy = repairState.busy, repairReason = repairState.reason,
            onAlignPage = if (pageRecoverySources.isNotEmpty() && pageIndex in pages.indices)
                ({ if (latestChapterRead == null) openPageRepair(pageIndex) }) else null,
            onUndoPage = repairState.replacements[pageIndex]?.takeIf { chapterRead == null }
                ?.let { { if (latestChapterRead == null) repairs.undo(pageIndex) } },
            onUndoSourceSwitch = onUndoSourceSwitch.takeIf { canUndoSourceSwitch },
            standbyAvailability = standbyAvailability.takeIf { chapterRead == null && it.workId == manga.id && it.chapterId == chapter.id }
                ?: dev.mangaflow.data.ReaderSourceStandbyAvailability(),
            nextChapterPreparation = upcomingPreparation,
            onInspectingChange = { readerStatusInspecting = it },
            onOpenSources = if (alternativeSources.isEmpty()) null else ({
                sourceTriggerAnchor = null
                sourceCloseRequested = false; sourcePickerRequest = ReaderSourcePickerRequest(chapter); controlsVisible = true
            }),
            onRetryStandby = if (chapterRead == null) ({ variantId: String ->
                val failed = currentSourceStandbys.any { it.variantId == variantId &&
                    !it.manifestQueued && !it.manifestActive &&
                    (it.phase in setOf(ReaderSourceStandbyPhase.FAILED, ReaderSourceStandbyPhase.DEFERRED) ||
                        it.failedPages > 0 || it.deferredPages > 0) }
                if (latestChapterRead == null && latestReadingIdentity == (manga.id to sourceIdentity) && readerForeground &&
                    failed && chapter.variants.any { it.storageId == variantId && it.storageId != chapter.id })
                    onRetryStandby(chapter, variantId)
            }) else null,
            onUseStandby = if (chapterRead == null) ({ variantId: String ->
                if (latestChapterRead == null && latestReadingIdentity == (manga.id to sourceIdentity) && readerForeground) {
                    val prepared = currentSourceStandbys.firstOrNull { row ->
                        row.variantId == variantId && row.targetOriginalPresent && row.totalPages?.let { count ->
                            count > 0 && row.targetPageIndex == dev.mangaflow.data.approximateReaderPage(pageIndex, pages.size, count)
                        } == true
                    }
                    val variant = chapter.variants.firstOrNull { it.storageId == variantId && it.storageId != chapter.id }
                    if (prepared != null && variant != null)
                        repairs.select(pageIndex, variant)
                }
            }) else null,
        )

        if (compareEnhancement && enhancementState.assets[pageIndex] != null) {
            LiquidGlassSurface(state = readerBackdrop, role = GlassSurfaceRole.READING_DOCK, preferSource = true, softCard = true,
                modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(readerNavigationInsets())
                    .padding(horizontal = 20.dp, vertical = 12.dp).widthIn(max = 400.dp).fillMaxWidth()) {
                ReaderComparisonControls(enhancementDivider) { comparisonTarget = null }
            }
        }
        if (switchPresent) {
            // Source selection owns this slot until its exit settles. A stale jump
            // must not return after a switch, even if the new source failed.
            val pending = actionReceipt
            if (pending?.kind == ReaderCommandKind.POSITION || pending?.kind == ReaderCommandKind.EDGE)
                SideEffect { if (actionReceipt === pending) actionReceipt = null }
        } else key(manga.id, sourceIdentity) {
            val returnPage = returnLocation?.pageIndex?.takeIf { it in pages.indices }
            val canReturn = canvasReady && !sourceLoading && !chapterChangeRequested && targetLocation == null &&
                chapterId == chapter.id && returnPage != null
            ReaderCommandNotice(actionReceipt, active = readerForeground && !leavingReader, desktop = desktop,
                backdrop = readerBackdrop, modifier = noticeSlot,
                onExpire = { if (actionReceipt === it) actionReceipt = null },
                returnPage = returnPage, onReturn = if (canReturn) ::returnToReadingPosition else null)
        }
    }
    }
    // The modal navigator needs the same repair selection as the docked inspector.
    if (!dockedPanels) pagePanel(false)
    }
    if (!dockedPanels) settingsPanel(false)
    EnhancementCenterPanel(
        visible = showEnhancement, backdrop = readerBackdrop, initialContent = enhancementContent,
        sessionKey = enhancement.sessionKey, onDismiss = { showEnhancement = false },
        readerState = enhancementState, readerDisplays = enhancement.displays,
        onRetryTask = enhancement::retryTask, onCancelTask = enhancement::cancelTask,
        onClosed = { keyboardFocusRestore++ },
        onCompare = enhancementState.assets[pageIndex]?.takeUnless { it.originalUnchanged }?.let { result ->
            val target = ReaderComparisonTarget(enhancement, pageIndex, result, enhancementPolicy)
            return@let {
                val (owner, index) = latestComparisonOwner
                val selected = latestScopedComparisonPolicy
                    ?: enhancementCenter.settings.policy(enhancementContent, owner.sessionKey)
                if (target.matches(owner, index, owner.state.value.assets[index], selected)) {
                    comparisonTarget = target
                    enhancementDivider.floatValue = .5f
                    controlsVisible = false
                }
            }
        },
    )
    PanelModelsDialog(visible = showPanelModels, backdrop = readerBackdrop) { showPanelModels = false }
    ReaderSpreadDialog(
        visible = showSpreadAdjustment && pages.isNotEmpty(),
        pages = pages,
        currentPage = pageIndex,
        preferences = preferences,
        manualSingles = manualSingles,
        detectedSingles = detectedSingles,
        newWidePages = newWidePages,
        onApplyWidePages = {
            if (detectSpreads && active && !leavingReader && !chapterChangeRequested && chapterId == chapter.id) {
                val currentWide = measurements.additionalSingles(pages)
                detectedSingles = detectedSingles + newWidePages.filter { it in currentWide }
            }
        },
        backdrop = readerBackdrop,
        onCoverChange = { cover ->
            cursor.scrollOffset = 0
            updatePreferences(preferences.copy(coverAlone = cover))
        },
        onCorrection = correction@{ page, single ->
            val preview = presentedCollection
            if (preview != null && (!active || leavingReader || chapterChangeRequested ||
                    chapterId != chapter.id || page !in pages.indices)) return@correction
            cursor.scrollOffset = 0
            manualSingles = if (single) manualSingles + page else manualSingles - page
            if (preview == null) {
                libraryStore.saveSpreadSingles(manga.id, chapterId, manualSingles)
            } else {
                val sameChapter = preview.manga.id == manga.id && preview.chapter.id == chapter.id &&
                    localImport == (preview.manga.sourceUrl == LOCAL_SOURCE_URL) && (localImport || runCatching {
                        SourceKeys.decodeChapter(chapterSourceMangaId(manga.id, chapter), chapter.id) ==
                            SourceKeys.decodeChapter(chapterSourceMangaId(preview.manga.id, preview.chapter), preview.chapter.id)
                    }.getOrDefault(false))
                if (!sameChapter || !libraryStore.setSpreadSinglePage(manga.id, chapter.id, page, single))
                    actionReceipt = ReaderCommandReceipt(ReaderCommandKind.ISSUE, "本页已调整预览，未确认保存到章节")
            }
        },
        onClearCorrections = {
            cursor.scrollOffset = 0
            manualSingles = emptySet()
            libraryStore.saveSpreadSingles(manga.id, chapterId, emptySet())
        },
        onDismiss = { showSpreadAdjustment = false },
    )
    if (!dockedPanels) chaptersPanel(false)
    val sourcePositions = rememberChapterPositions(manga, libraryStore, active = sourcePickerBlocking)
    val sourceDownloads = if (sourcePickerBlocking) {
        val flow = remember(downloadStore, manga.id) { downloadStore.observeManga(manga.id) }
        val initial = remember(downloadStore, manga.id) {
            downloadStore.mangaEntries(manga.id)
        }
        val entries by flow.collectAsStateWithLifecycle(initialValue = initial)
        remember(entries) { entries.associateBy { it.chapter.id } }
    } else emptyMap()
    ChapterSourcePicker(
        chapter = sourcePickerRequest?.chapter, backdrop = readerBackdrop,
        repository = repository, workMangaId = manga.id,
        onDismiss = { sourcePickerRequest = null; sourceCloseRequested = false },
        onCancelSelection = onCancelSourceSelection,
        onReadVariant = selectSource@{ selected, variant ->
            // Always close the orbit after a real selection; the old reader stays interactive
            // while the target source prepares off the UI thread.
            sourceCloseRequested = true
            val request = sourcePickerRequest
            val slot = request?.retrySlot
            if (request != null && slot != null && request.chapter.readerSourceIdentity() != sourceIdentity &&
                (variant.storageId == request.chapter.id || variant.storageId == chapter.id)) return@selectSource
            if (variant.storageId == chapter.id) {
                val retryChapter = loading || error != null || pages.isEmpty()
                // The source orbit can open from the second image of a spread or a
                // lower strip image while the main cursor still points to the first.
                if (!retryChapter && slot != null) {
                    val original = pages.getOrNull(slot.index) ?: return@selectSource
                    if (original.index != slot.nativeIndex ||
                        readerPageCacheKey(original, headers, chapter.sourceId) != slot.cacheKey ||
                        repairState.replacements[original.index] !== slot.replacement) return@selectSource
                }
                onCancelSourceSelection()
                if (retryChapter) {
                    chapterLoadAttempt.stopped = true
                    retry++
                } else {
                    currentPageRetryIndex = slot?.index ?: pageIndex
                    currentPageRetrySerial++
                }
            } else {
                onReadVariant(selected, variant, pageIndex, pages.size)
            }
        },
        onSetPreferredSource = onSetPreferredSource,
        onClearChapterSource = onClearChapterSource,
        chapters = chapters,
        allowCorrections = false,
        downloaded = sourceDownloads, chapterPositions = sourcePositions,
        anchor = sourceTriggerAnchor, closeRequested = sourceCloseRequested,
        loading = sourceLoading, error = sourceError,
        onPresenceChange = { sourcePickerPresent = it },
    )
    if (showComments) {
        if (discussionState != null) ChapterDiscussion(chapter, colors.background, colors.onSurface,
            onClose = { showComments = false }, state = discussionState, origin = discussionOrigin)
        else if (privateDiscussion != null) {
            val name = chapter.variants.firstOrNull { it.sourceId == chapter.sourceId &&
                it.mangaId == chapter.sourceMangaId && it.chapterId == chapter.sourceChapterId }?.sourceName?.takeIf { it.isNotBlank() }
                ?: manga.sourceName.takeIf { chapter.sourceId == manga.sourceId && it.isNotBlank() }
                ?: sourceDisplayName(chapter.sourceId)
            PrivateChapterDiscussion(chapter.title, name, privateDiscussion, colors.background, colors.onSurface,
                onClose = { showComments = false }, origin = discussionOrigin)
        }
    }
}

// Two requests can fail with identical captions. Only the current request can
// own a cancel or reopen action, including during an interrupted transition.
private sealed interface ReaderSwitchNotice {
    class Preparing(val name: String, val startedAt: TimeMark) : ReaderSwitchNotice
    class Failed(val error: String) : ReaderSwitchNotice
}

private data class ReaderComparisonTarget(
    val owner: ReaderEnhancementController,
    val pageIndex: Int,
    val asset: ReaderEnhancedPage,
    val policy: EnhancementPolicy,
) {
    fun matches(owner: ReaderEnhancementController, pageIndex: Int, asset: ReaderEnhancedPage?,
        policy: EnhancementPolicy): Boolean = this.owner === owner && this.pageIndex == pageIndex &&
        asset != null && !asset.originalUnchanged && asset.identity == this.asset.identity &&
        asset.sourceCacheIdentity == this.asset.sourceCacheIdentity &&
        this.policy.tier == policy.tier && this.policy.scale == policy.scale &&
        this.policy.style == policy.style && this.policy.modelId == policy.modelId &&
        this.policy.activeMangaModels == policy.activeMangaModels
}

/** Only this small control and the comparison drawing read the changing fraction. */
@Composable
private fun ReaderComparisonControls(divider: MutableFloatState, onClose: () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("左侧原图", style = MaterialTheme.typography.labelMedium, maxLines = 1)
            MotionSlider(divider.floatValue, { divider.floatValue = it },
                Modifier.weight(1f).padding(horizontal = 12.dp)
                    .semantics { contentDescription = "当前页原图与增强的分界位置" },
                valueRange = 0f..1f, formatValue = { "原图 ${(it * 100f).roundToInt()}%" })
            Text("右侧增强", style = MaterialTheme.typography.labelMedium, maxLines = 1)
            ReaderIcon(Icons.Rounded.Close, "结束当前页比较", onClick = onClose)
        }
    }
}

@OptIn(FlowPreview::class, ExperimentalLayoutApi::class)
@Composable
private fun ChapterPages(
    pages: List<Page>,
    spreadGroups: List<PageSpread>,
    artworkModifier: Modifier,
    stripGutter: Dp,
    sourceId: String,
    prefetchRequests: MutableMap<Int, ReaderPagePrefetch>,
    prefetchFailures: MutableMap<Int, ReaderPrefetchFailure>,
    headers: Map<String, String>,
    resolvePage: ReaderPageResolver,
    retryPage: ReaderPageResolver,
    observePageTransfer: (Page) -> Flow<DownloadProgress?>,
    sourceAlternatives: List<ChapterVariant>,
    readySourceVariants: Map<String, ReaderSourceStandby>,
    onPrefetchFailure: (Page) -> Unit,
    sourceName: String,
    onShowControls: () -> Unit,
    retryTargetIndex: Int,
    retryPulse: Int,
    onQuickSwitch: (Int, ChapterVariant) -> Unit,
    onRepairPage: (Int) -> Unit,
    onMoreSources: (ReaderSourceRetrySlot, Rect?) -> Unit,
    preferences: ReaderPreferences,
    manualSingles: Set<Int>,
    measurements: ReaderChapterMeasurements,
    initialPage: Int,
    savedSpreadResume: ReaderSpreadResume?,
    modeHandoff: ReaderModeHandoff,
    initialOffset: Int,
    initialViewportWidth: Int,
    target: ReaderReturnLocation?,
    trackDeferredStripJump: Boolean,
    onDeferredStripJumpLanded: (ReaderReturnLocation) -> Boolean,
    keyboardRequests: List<ReaderKeyboardRequest>,
    onKeyboardConsumed: (firstSerial: Int, count: Int) -> Unit,
    onPositioned: (PageSpread, ReaderReturnLocation?) -> Unit,
    onBoundary: (last: Boolean) -> Unit,
    onWaitingAtEnd: (Boolean) -> Unit,
    onBlockedEnd: (failedIndex: Int?) -> Unit,
    onTargetConsumed: () -> Boolean,
    isSpreadReturnOwnerCurrent: () -> Boolean,
    onLocation: (ReaderReturnLocation, List<Page>?) -> Unit,
    onSave: (ReaderReturnLocation, List<Page>?) -> Unit,
    onReadingNavigation: () -> Unit,
    longImagePosition: (Int) -> Float?,
    onVisibleImageChanged: (Boolean) -> Unit,
    onNearEnd: () -> Unit,
    nextChapterTarget: ReaderNextChapterTarget?,
    nextChapterPages: Int,
    onTap: () -> Unit,
    active: Boolean,
    onAtEndChanged: (Boolean) -> Unit,
    onNext: (() -> Unit)?,
    onPrevious: (() -> Unit)?,
    startContent: @Composable (BottomPullLoadState) -> Unit,
    endContent: @Composable (BottomPullLoadState) -> Unit,
): ReaderPrefetchViewport {
    val save by rememberUpdatedState(onSave)
    val readingNavigation by rememberUpdatedState(onReadingNavigation)
    val positioned by rememberUpdatedState(onPositioned)
    val deferredStripJumpLanded by rememberUpdatedState(onDeferredStripJumpLanded)
    val boundary by rememberUpdatedState(onBoundary)
    val keyboardRequest = keyboardRequests.firstOrNull()
    val singleKeyTurn = keyboardRequest?.startsBurst == true && keyboardRequests.size == 1
    fun keyboardEdge(request: ReaderKeyboardRequest, last: Boolean) {
        val adjacent = if (last) onNext else onPrevious
        // A repeat sent before the preceding turn landed belongs to the current chapter.
        if (request.startsBurst && adjacent != null) adjacent() else boundary(last)
    }
    val location by rememberUpdatedState(onLocation)
    val visibleImageChanged by rememberUpdatedState(onVisibleImageChanged)
    val nearEnd by rememberUpdatedState(onNearEnd)
    val atEndChanged by rememberUpdatedState(onAtEndChanged)
    val currentPages by rememberUpdatedState(pages)
    fun openImageSources(index: Int, page: Page, replacement: ReaderPageReplacement?, anchor: Rect?) {
        onMoreSources(ReaderSourceRetrySlot(index, page.index, readerPageCacheKey(page, headers, sourceId), replacement), anchor)
    }
    val vertical = preferences.mode == ReadingMode.VERTICAL
    val layoutKey = remember(vertical, preferences.doublePage, preferences.coverAlone, manualSingles) { Any() }
    val loadedPages = remember(pages, headers, sourceId, layoutKey) { mutableStateMapOf<Int, String>() }
    val failedLoads = remember(pages, headers, sourceId, layoutKey) { mutableStateMapOf<Int, String>() }
    val composedPages = remember(pages, headers, sourceId, layoutKey) { mutableStateMapOf<Int, Boolean>() }
    // A provider can reuse a URL with a different token, request header or transform.
    val pageDimensions = measurements.dimensions
    val pendingModeLanding = modeHandoff.landing?.takeIf {
        it.mode == preferences.mode && it.doublePage == preferences.doublePage
    }
    val modeLanding = remember(layoutKey) { pendingModeLanding.takeIf { target == null } }
    val startPage = remember(layoutKey) { (modeLanding?.pageIndex ?: initialPage).coerceIn(0, pages.lastIndex) }
    val startLocation = remember(layoutKey) {
        if (modeLanding != null) ReaderReturnLocation(startPage, 0)
        else ReaderReturnLocation(startPage, initialOffset, initialViewportWidth)
    }
    val carriedPage = remember(layoutKey, modeHandoff) {
        modeLanding?.takeIf { !vertical && preferences.doublePage && it === pendingModeLanding }
            ?.pageIndex
    }
    val legacySpread = savedSpreadResume.takeIf { carriedPage == null }
    val currentModeHandoff by rememberUpdatedState(modeHandoff)
    SideEffect {
        if (pendingModeLanding != null && modeHandoff.landing === pendingModeLanding) {
            modeHandoff.landing = null
        }
    }
    val endRevealPx = with(LocalDensity.current) { 24.dp.roundToPx() }
    val previewHeightPx = with(LocalDensity.current) { LocalMangaWindow.current.height.roundToPx() }
    var contentWidthPx by remember { mutableIntStateOf(0) }
    val decodeViewport = readerDecodeViewport(contentWidthPx, previewHeightPx)
    val keyboardMotion = LocalMotionEnabled.current
    var prefetchViewport: ReaderPrefetchViewport? = null
    key(layoutKey) {
    if (vertical) {
        SideEffect { savedSpreadResume?.retire() }
        val list = rememberLazyListState(initialFirstVisibleItemIndex = startPage)
        // The keys still keep the user's scroll anchor. The shared content type is reported by
        // the measured item, including when old keys and item count happen to be unchanged.
        val stripContentType = remember(pages, headers, sourceId) { ReaderStripLayout(pages) }
        val currentStripContentType by rememberUpdatedState(stripContentType)
        val endLayoutReady = {
            val layout = list.layoutInfo
            val width = layout.viewportSize.width
            width > 0 && layout.viewportSize.height > 0 && stripContentType.sizes[pages.lastIndex]?.width == width &&
                layout.visibleItemsInfo.all {
                    it.index !in pages.indices || it.contentType === stripContentType &&
                        stripContentType.sizes[it.index] == IntSize(width, it.size) && failedLoads[it.index] != pages[it.index].url
                }
        }
        val legacyLongPosition = remember {
            if (modeLanding == null) longImagePosition(startPage)?.takeIf { it > 0f } else null
        }
        var restoring by remember { mutableStateOf(startLocation.scrollOffset > 0 || legacyLongPosition != null) }
        var verticalDirection by remember { mutableIntStateOf(1) }
        var verticalIntentAnchor by remember { mutableIntStateOf(startPage) }
        var verticalLayoutShift by remember { mutableStateOf(0L) }
        var directionBaseline by remember { mutableStateOf(0L to startPage.toLong()) }
        var navigationGeneration by remember { mutableStateOf(0L) }
        var directionSuppression by remember { mutableIntStateOf(0) }
        fun rebaseDirection() {
            verticalIntentAnchor = list.firstVisibleItemIndex.coerceIn(currentPages.indices)
            directionBaseline = (directionBaseline.first + 1L) to (verticalIntentAnchor.toLong() - verticalLayoutShift)
        }
        suspend fun withoutScrollDirection(rebase: Boolean = true, block: suspend () -> Unit) {
            val generation = navigationGeneration
            directionSuppression++
            var completed = false
            try { block(); completed = true } finally {
                if ((rebase || !completed) && generation == navigationGeneration) rebaseDirection()
                directionSuppression--
            }
        }
        fun recordNavigation(index: Int, offset: Int = 0) {
            navigationGeneration++
            verticalIntentAnchor = index
            val current = list.firstVisibleItemIndex
            verticalDirection = when {
                index > current || index == current && offset > list.firstVisibleItemScrollOffset -> 1
                index < current || index == current && offset < list.firstVisibleItemScrollOffset -> -1
                else -> verticalDirection
            }
        }
        LaunchedEffect(list) {
            var wasScrolling = false
            snapshotFlow {
                val direction = if (restoring || directionSuppression > 0 || !list.isScrollInProgress) 0
                    else if (list.lastScrolledForward) 1 else if (list.lastScrolledBackward) -1 else 0
                Triple(direction, list.firstVisibleItemIndex.coerceIn(currentPages.indices),
                    !restoring && directionSuppression == 0 && !list.isScrollInProgress)
            }.distinctUntilChanged().collect { (direction, anchor, idle) ->
                if (direction != 0) {
                    verticalDirection = direction
                    verticalIntentAnchor = anchor
                } else if (idle && wasScrolling) {
                    // Preserve the last real scroll sample if its final anchor and the
                    // transition to idle arrive together in one Compose snapshot.
                    val finalDirection = anchor.compareTo(verticalIntentAnchor)
                    if (finalDirection != 0) verticalDirection = finalDirection
                    verticalIntentAnchor = anchor
                } else if (idle && anchor != verticalIntentAnchor) {
                    // A layout correction translates coordinates; it is neither another
                    // reversed page nor a reason to forget a genuine one-page glance.
                    verticalLayoutShift += anchor.toLong() - verticalIntentAnchor
                    verticalIntentAnchor = anchor
                }
                wasScrolling = direction != 0
            }
        }
        val pull = rememberBottomPullLoadState(
            key = list,
            enabled = active && !restoring && onNext != null,
            loading = false,
            // An unresolved long last image can make its placeholder look like the end.
            canScrollForward = { list.canScrollForward || loadedPages[pages.lastIndex] != pages.last().url || !endLayoutReady() },
            onLoadMore = { onNext?.invoke() },
            actionLabel = "进入下一话",
        )
        val previousPull = rememberBottomPullLoadState(
            key = list,
            enabled = active && !restoring && onPrevious != null,
            loading = false,
            canScrollForward = { list.canScrollBackward || stripContentType.sizes[0]?.width != list.layoutInfo.viewportSize.width ||
                loadedPages[0] != pages[0].url },
            onLoadMore = { onPrevious?.invoke() },
            actionLabel = "返回上一话",
            towardStart = true,
        )
        val atEnd by remember(list, pages, headers, sourceId, endRevealPx) {
            derivedStateOf {
                val layout = list.layoutInfo
                !restoring && endLayoutReady() && loadedPages[pages.lastIndex] == pages.last().url && layout.visibleItemsInfo.any {
                    it.index == pages.lastIndex && it.offset < layout.viewportEndOffset &&
                        it.offset + it.size <= layout.viewportEndOffset + endRevealPx
                }
            }
        }
        LaunchedEffect(atEnd) { atEndChanged(atEnd) }
        // The last visible placeholder can fill the whole window. It is an actionable edge,
        // never a completed page. A failed restoration must also keep a retry path.
        val waitingAtEnd by remember(list, pages, headers, sourceId, endRevealPx) {
            derivedStateOf {
                !list.canScrollForward && !atEnd && list.layoutInfo.visibleItemsInfo.any { it.index == pages.lastIndex }
            }
        }
        LaunchedEffect(list, pages, headers, sourceId, waitingAtEnd) { onWaitingAtEnd(waitingAtEnd) }
        val dragging by list.interactionSource.collectIsDraggedAsState()
        val manualScroll by remember(list) {
            derivedStateOf {
                // A wheel tick or scrollbar jump can start and finish between frames
                // without a DragInteraction. Only the initial restore needs this fallback.
                dragging || restoring && directionSuppression == 0 &&
                    (list.isScrollInProgress || list.lastScrolledForward || list.lastScrolledBackward)
            }
        }
        val restoreFailed = restoring && pages.getOrNull(startPage)?.let { failedLoads[startPage] == it.url } == true
        LaunchedEffect(restoring, list, stripContentType, restoreFailed) {
            // Retry can resume the original offset unless the user navigates first.
            if (!restoring || restoreFailed || startPage !in pages.indices) return@LaunchedEffect
            // Rotation or a split-pane resize can separate the image's measurement
            // from the list's next layout. Never combine two different pixel scales.
            val size = snapshotFlow {
                val layout = list.layoutInfo
                stripContentType.sizes[startPage]?.takeIf { measured ->
                    layout.viewportSize.height > 0 && measured.width == layout.viewportSize.width &&
                        layout.visibleItemsInfo.any { item ->
                            item.index == startPage && item.contentType === stripContentType && item.size == measured.height
                        }
                }
            }.filterNotNull().first()
            if (!restoring || manualScroll || currentStripContentType !== stripContentType ||
                failedLoads[startPage] == pages[startPage].url) return@LaunchedEffect
            // Old vertical reading kept long-image pan separately from the list offset.
            val offset = (startLocation.offsetAtWidth(size.width) + (legacyLongPosition ?: 0f) * size.height).roundToInt()
            withoutScrollDirection { list.scrollToItem(startPage, offset.coerceIn(0, size.height - 1)) }
            restoring = false
        }
        LaunchedEffect(manualScroll) { if (manualScroll) {
            navigationGeneration++
            if (restoring || directionSuppression > 0) rebaseDirection()
            restoring = false; readingNavigation()
        } }
        LaunchedEffect(list, pages, headers, sourceId, active, nextChapterTarget, nextChapterPages) {
            snapshotFlow {
                val layout = list.layoutInfo
                if (restoring) -1 else layout.visibleItemsInfo.lastOrNull { item ->
                    item.index in pages.indices && loadedPages[item.index] == pages[item.index].url && item.size > 0 &&
                        item.offset < layout.viewportEndOffset &&
                        item.offset + item.size > layout.viewportStartOffset
                }?.index ?: -1
            }.distinctUntilChanged().collect { index ->
                visibleImageChanged(index >= 0)
                if (index >= 0) {
                    if (nextChapterPages > 0 && index.toLong() >= pages.lastIndex.toLong() - nextChapterPages.toLong()) nearEnd()
                }
            }
        }
        fun currentLocation(): ReaderReturnLocation {
            val last = currentPages.lastIndex
            val first = list.firstVisibleItemIndex
            val offset = if (first <= last) list.firstVisibleItemScrollOffset else 0
            return ReaderReturnLocation(first.coerceAtMost(last), offset, list.layoutInfo.viewportSize.width)
        }
        val measuredLocation by remember(list) {
            derivedStateOf {
                val live = currentPages
                val layout = list.layoutInfo
                val first = list.firstVisibleItemIndex
                val page = live.getOrNull(first) ?: return@derivedStateOf null
                // A download can refresh this manifest without replacing the lazy state. Until
                // the new item provider is measured, old coordinates cannot describe the new list.
                val key = readerStripItemKey(first, page)
                val contentType = currentStripContentType
                if (layout.viewportSize.width <= 0 || layout.viewportSize.height <= 0 || layout.totalItemsCount != live.size ||
                    layout.visibleItemsInfo.none { it.index == first && it.size > 0 && it.key == key && it.contentType === contentType })
                    return@derivedStateOf null
                ReaderStripObservation(ReaderReturnLocation(first, list.firstVisibleItemScrollOffset,
                    layout.viewportSize.width), live, contentType)
            }
        }
        val confirmedLocation by remember(list) {
            derivedStateOf {
                if (restoring) return@derivedStateOf null
                val sample = measuredLocation ?: return@derivedStateOf null
                val index = sample.location.pageIndex
                val size = currentStripContentType.sizes[index] ?: return@derivedStateOf null
                sample.takeIf { size.width == sample.location.viewportWidth &&
                    list.layoutInfo.visibleItemsInfo.any { item -> item.index == index && item.size == size.height } }
            }
        }
        DisposableEffect(list, modeHandoff) {
            val release = modeHandoff.bind {
                if (restoring || list.isScrollInProgress) null
                else confirmedLocation?.takeIf { it.manifest === modeHandoff.manifest }?.location?.pageIndex
            }
            onDispose { release() }
        }
        LaunchedEffect(list) {
            var previous: ReaderStripObservation? = null
            var resizeOrigin: ReaderReturnLocation? = null
            snapshotFlow { measuredLocation }.filterNotNull().distinctUntilChanged().collect { sample ->
                val old = previous
                previous = sample
                val current = sample.location
                val oldLocation = old?.location
                if (!restoring && old != null && oldLocation != null &&
                    oldLocation.viewportWidth > 0 && current.viewportWidth > 0 &&
                    oldLocation.viewportWidth != current.viewportWidth &&
                    old.contentType === currentStripContentType && sample.contentType === currentStripContentType &&
                    !list.isScrollInProgress && directionSuppression == 0) {
                    // Keep the unrounded coordinate over a drag only while it names the same image.
                    val origin = resizeOrigin?.takeIf {
                        it.pageIndex == oldLocation.pageIndex && it.offsetAtWidth(oldLocation.viewportWidth) == oldLocation.scrollOffset
                    } ?: oldLocation
                    val offset = origin.offsetAtWidth(current.viewportWidth)
                    resizeOrigin = origin
                    if (current.pageIndex != origin.pageIndex || current.scrollOffset != offset) {
                        // A new gesture can cancel the adjustment without stopping the
                        // observer that must also handle the next rotation.
                        val generation = navigationGeneration
                        val adjustment = launch {
                            if (generation == navigationGeneration && currentStripContentType === sample.contentType &&
                                list.layoutInfo.viewportSize.width == current.viewportWidth && !list.isScrollInProgress) {
                                withoutScrollDirection { list.scrollToItem(origin.pageIndex, offset) }
                            }
                        }
                        adjustment.join()
                        if (adjustment.isCancelled || navigationGeneration != generation) {
                            resizeOrigin = null
                            previous = measuredLocation
                            return@collect
                        }
                    }
                    previous = old.copy(location = ReaderReturnLocation(origin.pageIndex, offset, current.viewportWidth))
                } else if (old != sample) {
                    resizeOrigin = null
                }
            }
        }
        LaunchedEffect(list) {
            snapshotFlow { if (restoring) null else measuredLocation }
                .distinctUntilChanged().collect { if (it != null && it.manifest === currentPages) location(it.location, it.manifest) }
        }
        LaunchedEffect(list) {
            snapshotFlow { confirmedLocation?.forPersistence() }
                .onEach { sample -> if (sample != null) sample.contentType.lastConfirmed = sample.location }
                .debounce(450).distinctUntilChanged().collect {
                    if (it != null && it.manifest === currentPages && it == confirmedLocation?.forPersistence())
                        save(it.location, it.manifest)
                }
        }
        LaunchedEffect(target) {
            val requested = target ?: return@LaunchedEffect
            try {
                readingNavigation()
                restoring = false
                val origin = if (trackDeferredStripJump) currentLocation() else null
                val viewport = if (origin != null) list.layoutInfo.viewportSize else null
                val index = requested.pageIndex.coerceIn(0, pages.lastIndex)
                val offset = if (requested.scrollOffset > 0 && requested.viewportWidth > 0) {
                    val width = snapshotFlow { list.layoutInfo.viewportSize.width }.first { it > 0 }
                    requested.offsetAtWidth(width)
                } else requested.scrollOffset.coerceAtLeast(0)
                recordNavigation(index, offset)
                val navigation = navigationGeneration
                withoutScrollDirection(rebase = false) {
                    if (platformKind == PlatformKind.DESKTOP && keyboardMotion && offset == 0 &&
                        index != list.firstVisibleItemIndex && list.layoutInfo.visibleItemsInfo.any { item -> item.index == index })
                        list.animateScrollToItem(index)
                    else list.scrollToItem(index, offset)
                }
                if (origin == null) positioned(PageSpread(index), null)
                else {
                    // At the tail the layout backfills earlier short pages. A request for a page
                    // already in that final viewport is not a new return point or a completed jump.
                    currentCoroutineContext().ensureActive()
                    val landed = currentLocation()
                    val layout = list.layoutInfo
                    val targetVisible = layout.visibleItemsInfo.any { item ->
                        item.index == index && item.size > 0 && item.offset < layout.viewportEndOffset &&
                            item.offset + item.size > layout.viewportStartOffset
                    }
                    val exactTarget = landed.pageIndex == index && landed.scrollOffset == offset
                    if (navigationGeneration == navigation && targetVisible && (layout.viewportSize == viewport || exactTarget) &&
                        (landed.pageIndex != origin.pageIndex || landed.scrollOffset != origin.scrollOffset) &&
                        deferredStripJumpLanded(requested)) positioned(PageSpread(index), null)
                }
            } finally { onTargetConsumed() }
        }
        LaunchedEffect(keyboardRequest?.serial, active) {
            val request = keyboardRequest ?: return@LaunchedEffect
            if (!active) return@LaunchedEffect
            if (waitingAtEnd && (request.action == ReaderKeyboardAction.NEXT_PAGE ||
                    request.action == ReaderKeyboardAction.SCROLL_DOWN)) {
                if (request.startsBurst) {
                    val failed = list.layoutInfo.visibleItemsInfo.lastOrNull { item ->
                        item.index in pages.indices && failedLoads[item.index] == pages[item.index].url
                    }
                    onBlockedEnd(failed?.index)
                }
                onKeyboardConsumed(request.serial, 1)
                return@LaunchedEffect
            }
            if (restoring) {
                rebaseDirection()
                restoring = false
            }
            try {
                readingNavigation()
                suspend fun moveTo(index: Int, jump: Boolean = false) {
                    val target = index.coerceIn(0, pages.lastIndex)
                    val origin = ReaderReturnLocation(list.firstVisibleItemIndex.coerceIn(pages.indices),
                        list.firstVisibleItemScrollOffset, list.layoutInfo.viewportSize.width)
                    recordNavigation(target)
                    withoutScrollDirection(rebase = false) {
                        if (keyboardMotion && singleKeyTurn && (!jump || list.layoutInfo.visibleItemsInfo.any { it.index == target }))
                            list.animateScrollToItem(target)
                        else list.scrollToItem(target)
                    }
                    if (jump) {
                        if (list.firstVisibleItemIndex != origin.pageIndex || list.firstVisibleItemScrollOffset != origin.scrollOffset)
                            positioned(PageSpread(target), origin)
                        else boundary(request.action == ReaderKeyboardAction.LAST_PAGE)
                    }
                }
                when (request.action) {
                    ReaderKeyboardAction.FIRST_PAGE -> moveTo(0, jump = true)
                    ReaderKeyboardAction.LAST_PAGE -> moveTo(pages.lastIndex, jump = true)
                    ReaderKeyboardAction.PREVIOUS_PAGE -> when {
                        list.firstVisibleItemScrollOffset > 0 -> moveTo(list.firstVisibleItemIndex)
                        list.firstVisibleItemIndex > 0 -> moveTo(list.firstVisibleItemIndex - 1)
                        else -> keyboardEdge(request, false)
                    }
                    ReaderKeyboardAction.NEXT_PAGE -> when {
                        // Several short images may fit below the first visible item. Trying to
                        // align each one to the top can leave the cursor stuck at the same edge.
                        !list.canScrollForward -> { if (atEnd) keyboardEdge(request, true) }
                        list.firstVisibleItemIndex < pages.lastIndex -> moveTo(list.firstVisibleItemIndex + 1)
                        else -> {
                            val step = (list.layoutInfo.viewportEndOffset - list.layoutInfo.viewportStartOffset) * .85f
                            if (keyboardMotion && singleKeyTurn) list.animateScrollBy(step) else list.scrollBy(step)
                        }
                    }
                    ReaderKeyboardAction.SCROLL_UP, ReaderKeyboardAction.SCROLL_DOWN -> {
                        val forward = request.action == ReaderKeyboardAction.SCROLL_DOWN
                        if (if (forward) list.canScrollForward else list.canScrollBackward) {
                            val step = (list.layoutInfo.viewportEndOffset - list.layoutInfo.viewportStartOffset) * .85f * if (forward) 1 else -1
                            if (keyboardMotion && singleKeyTurn) list.animateScrollBy(step) else list.scrollBy(step)
                        } else if (!forward || atEnd) keyboardEdge(request, forward)
                    }
                    ReaderKeyboardAction.TOGGLE_CONTROLS, ReaderKeyboardAction.PAGE_NAVIGATOR -> Unit
                }
            } finally { onKeyboardConsumed(request.serial, 1) }
        }
        DisposableEffect(list) {
            onDispose {
                visibleImageChanged(false)
                // Rotation can dispose a temporarily empty viewport inside the debounce
                // window. The fallback belongs to this exact measured manifest only.
                val owner = currentStripContentType
                val last = confirmedLocation?.forPersistence()?.location ?: owner.lastConfirmed
                if (!restoring && last != null && owner.manifest === currentPages && last.pageIndex in currentPages.indices)
                    save(last, owner.manifest)
            }
        }
        prefetchViewport = ReaderPrefetchViewport(
            scrollDirection = { verticalDirection },
            directionAnchor = { verticalIntentAnchor.toLong() - verticalLayoutShift },
            directionBaseline = { directionBaseline },
            position = {
                val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == list.firstVisibleItemIndex }
                list.firstVisibleItemIndex + list.firstVisibleItemScrollOffset.toFloat() / (item?.size ?: 1).coerceAtLeast(1)
            }, visibleRange = {
                val layout = list.layoutInfo
                val anchor = list.firstVisibleItemIndex.coerceAtMost(pages.lastIndex)
                var first = -1
                var last = -1
                for (item in layout.visibleItemsInfo) {
                    if (item.index !in pages.indices || item.size <= 0 || item.offset >= layout.viewportEndOffset ||
                        item.offset + item.size <= layout.viewportStartOffset) continue
                    if (first < 0) first = item.index
                    last = item.index
                }
                if (first < 0) anchor to anchor else first to last
            })
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .bottomPullLoad(pull).bottomPullLoad(previousPull)) {
            val desktop = platformKind == PlatformKind.DESKTOP
            LazyColumn(state = list, modifier = Modifier.matchParentSize().then(artworkModifier)
                .padding(horizontal = stripGutter)
                .wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = MangaLayout.ReaderPageWidth)
                .fillMaxSize().onSizeChanged { contentWidthPx = it.width },
                verticalArrangement = Arrangement.spacedBy(if (preferences.pageGap) 6.dp else 0.dp)) {
                itemsIndexed(pages, key = ::readerStripItemKey, contentType = { _, _ -> stripContentType }) { index, page ->
                    ReaderPage(
                        page, headers, sourceId = sourceId, resolvePage = resolvePage, retryPage = retryPage,
                        observePageTransfer = observePageTransfer, paged = false, onTap = onTap,
                        sourceAlternatives = sourceAlternatives, sourceName = sourceName,
                        readySourceVariants = readySourceVariants, prefetchFailure = prefetchFailures[index],
                        pageCount = pages.size, foreground = preferences.theme.foreground(), onShowControls = onShowControls,
                        onQuickSwitch = { variant -> onQuickSwitch(index, variant) },
                        onMoreSources = { replacement, anchor -> openImageSources(index, page, replacement, anchor) },
                        onRepairPage = { onRepairPage(index) },
                        externalRetrySerial = if (index == retryTargetIndex) retryPulse else 0,
                        onLoadChanged = { ready ->
                            if (currentPages.getOrNull(index)?.url == page.url) {
                                if (ready) loadedPages[index] = page.url
                                else if (loadedPages[index] == page.url) loadedPages.remove(index)
                                if (ready) prefetchFailures.remove(index)
                            }
                        },
                        onLoadFailed = { failed ->
                            if (currentPages.getOrNull(index)?.url == page.url) {
                                if (failed) failedLoads[index] = page.url else failedLoads.remove(index)
                            }
                        },
                        onComposed = { present -> if (present) composedPages[index] = true else composedPages.remove(index) },
                        prefetch = prefetchRequests[index],
                        knownDimensions = pageDimensions[index],
                        onDimensionsKnown = { pageDimensions[index] = it },
                        deferResize = { list.isScrollInProgress },
                        visibleWindow = {
                            val layout = list.layoutInfo
                            layout.visibleItemsInfo.firstOrNull { it.index == index }?.let { item ->
                                VerticalPageWindow((layout.viewportStartOffset - item.offset).coerceAtLeast(0),
                                    (layout.viewportEndOffset - item.offset).coerceIn(0, item.size))
                            }
                        },
                        isVisible = {
                            active && list.layoutInfo.let { layout ->
                                layout.visibleItemsInfo.any { item ->
                                    item.index == index && item.offset < layout.viewportEndOffset &&
                                        item.offset + item.size > layout.viewportStartOffset
                                }
                            }
                        },
                        onLayoutReady = { size ->
                            if (stripContentType.sizes[index] != size) {
                                if (size == null) stripContentType.sizes.remove(index) else stripContentType.sizes[index] = size
                            }
                        },
                    )
                }
            }
            if (desktop && active) MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(onSurface = preferences.theme.foreground())) {
                DesktopVerticalScrollbar(list, Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 3.dp))
            }
            ChapterEdgeControls(atEnd, previousPull, pull, startContent, endContent)
        }
    } else {
        val groups = if (spreadGroups.isNotEmpty()) spreadGroups else remember(pages) { pages.indices.map { PageSpread(it) } }
        val startingGroup = remember(groups, startPage) {
            groups.indexOfReaderPage(startPage).coerceAtLeast(0)
        }
        val pagerItems = rememberPagerItems(groups) { "image:${it.first}" }
        val pager = rememberPagerState(initialPage = startingGroup, pageCount = pagerItems.pageCount)
        val initialSpread = groups.getOrNull(startingGroup)
        val currentGroups by rememberUpdatedState(groups)
        val liveSpread = remember(pager, modeHandoff) {
            ReaderLiveSpreadResume(initialSpread?.takeIf { carriedPage != null && it.second == carriedPage }) {
                pagerItems.itemAt(pager.settledPage, currentGroups)
            }
        }
        fun measuredGroup(index: Int): Boolean {
            val layout = pager.layoutInfo
            return index in currentGroups.indices && layout.pageSize > 0 &&
                layout.viewportSize.width > 0 && layout.viewportSize.height > 0 &&
                layout.visiblePagesInfo.any { it.index == index && it.key == pagerItems.pageKey(index) }
        }
        fun measuredSettledGroup(index: Int): Boolean = !pager.isScrollInProgress &&
            pager.currentPage == index && pager.settledPage == index && measuredGroup(index)
        val currentLegacySpread by rememberUpdatedState(legacySpread)
        DisposableEffect(pager, modeHandoff) {
            val release = modeHandoff.bind {
                if (measuredSettledGroup(pager.settledPage)) {
                    liveSpread.retainedPage() ?: currentLegacySpread?.retainedPage()
                        ?: pagerItems.itemAt(pager.settledPage, currentGroups)?.first
                } else null
            }
            onDispose { release() }
        }
        LaunchedEffect(keyboardRequest?.serial, active) {
            val request = keyboardRequest ?: return@LaunchedEffect
            if (!active) return@LaunchedEffect
            var count = 1
            try {
                readingNavigation()
                // The head remains stable through its scroll; the next input starts from this landing.
                val from = pager.currentPage.coerceIn(groups.indices)
                val step = request.action.pagedStep
                val rawDestination = when (request.action) {
                    ReaderKeyboardAction.FIRST_PAGE -> 0
                    ReaderKeyboardAction.LAST_PAGE -> groups.lastIndex
                    else -> from + step
                }
                val origin = pager.settledPage.coerceIn(groups.indices)
                // Opposite buffered turns cancel only if the first could land inside this chapter.
                // No intermediate artwork is painted and a real chapter-edge action is never discarded.
                if (step != 0 && keyboardRequests.getOrNull(1)?.action?.pagedStep == -step &&
                    rawDestination in groups.indices && from == origin && !pager.isScrollInProgress) {
                    count = 2
                    return@LaunchedEffect
                }
                // Finish landing at the boundary before a separate input can open a different chapter.
                val destination = when {
                    rawDestination < 0 && origin > 0 -> 0
                    rawDestination > groups.lastIndex && origin < groups.lastIndex -> groups.lastIndex
                    else -> rawDestination
                }
                val jump = request.action == ReaderKeyboardAction.FIRST_PAGE || request.action == ReaderKeyboardAction.LAST_PAGE
                when {
                    destination < 0 -> keyboardEdge(request, false)
                    destination > groups.lastIndex -> keyboardEdge(request, true)
                    else -> {
                        val destinationSpread = pagerItems.itemAt(destination, groups) ?: return@LaunchedEffect
                        if (keyboardMotion && singleKeyTurn && kotlin.math.abs(destination - origin) <= 1)
                            pager.animateScrollToPage(destination)
                        else pager.scrollToPage(destination)
                        if (jump && pager.settledPage == destination && pagerItems.itemAt(destination, groups) == destinationSpread) {
                            if (origin != destination) pagerItems.itemAt(origin, groups)?.let {
                                positioned(destinationSpread, ReaderReturnLocation(it.first, 0))
                            } else boundary(request.action == ReaderKeyboardAction.LAST_PAGE)
                        }
                    }
                }
            } finally { onKeyboardConsumed(request.serial, count) }
        }
        val dragging by pager.interactionSource.collectIsDraggedAsState()
        LaunchedEffect(dragging) { if (dragging) readingNavigation() }
        val swipeReadyPages = remember { mutableStateMapOf<Int, Boolean>() }
        val spreadCameras = remember { mutableStateMapOf<Int, ZoomableState>() }
        val spreadPinches = remember { mutableStateMapOf<Int, ZoomableState>() }
        fun spreadZoomed(index: Int): Boolean = spreadPinches.containsKey(index) || spreadCameras[index]?.let {
            (it.zoomFraction ?: 0f) > .001f || it.isAnimationRunning
        } == true
        val pageLayoutDirection = LocalLayoutDirection.current
        val desktop = platformKind == PlatformKind.DESKTOP
        val swipeRightNext = preferences.swipeRightForNext(desktop)
        val atEnd by remember(pager, groups, pages, headers, sourceId) {
            derivedStateOf {
                pager.settledPage == groups.lastIndex && pager.currentPage == groups.lastIndex && measuredGroup(groups.lastIndex) &&
                    kotlin.math.abs(pager.currentPageOffsetFraction) < .01f && loadedPages[pages.lastIndex] == pages.last().url
            }
        }
        val atStart by remember(pager, groups, pages, headers, sourceId) {
            derivedStateOf {
                pager.settledPage == 0 && pager.currentPage == 0 && measuredGroup(0) &&
                    kotlin.math.abs(pager.currentPageOffsetFraction) < .01f && loadedPages[0] == pages.first().url
            }
        }
        fun PageSpread.swipeReady() = swipeReadyPages[first] == true && (second == null || swipeReadyPages[second] == true)
        val startReady = atStart && groups.first().swipeReady() && !spreadZoomed(0)
        val endReady = atEnd && groups.last().swipeReady() && !spreadZoomed(groups.lastIndex)
        val pull = rememberBottomPullLoadState(
            key = pager,
            enabled = active && onNext != null && endReady,
            loading = false,
            canScrollForward = { !endReady },
            onLoadMore = { onNext?.invoke() },
            actionLabel = "进入下一话",
            orientation = Orientation.Horizontal,
            towardStart = swipeRightNext,
        )
        val previousPull = rememberBottomPullLoadState(
            key = pager,
            enabled = active && onPrevious != null && startReady,
            loading = false,
            canScrollForward = { !startReady },
            onLoadMore = { onPrevious?.invoke() },
            actionLabel = "返回上一话",
            orientation = Orientation.Horizontal,
            towardStart = !swipeRightNext,
        )
        val mouseScope = rememberCoroutineScope()
        val currentZoomed by remember(pager) {
            derivedStateOf { spreadZoomed(pager.currentPage) }
        }
        val mouseSwipeEnabled by rememberUpdatedState(!currentZoomed)
        val onMouseSwipe by rememberUpdatedState<(Int, Boolean) -> Unit> { step, longSwipe ->
            if (!pager.isScrollInProgress && mouseSwipeEnabled) {
                val destination = pager.settledPage + step
                if (destination in groups.indices) {
                    readingNavigation()
                    mouseScope.launch {
                        if (pagerItems.itemAt(destination, groups) == null) return@launch
                        if (keyboardMotion) pager.animateScrollToPage(destination) else pager.scrollToPage(destination)
                    }
                } else if (step > 0 && longSwipe && endReady) {
                    onNext?.invoke() ?: boundary(true)
                } else if (step < 0 && longSwipe && startReady) {
                    onPrevious?.invoke() ?: boundary(false)
                } else if (step < 0 && destination < 0 && onPrevious == null) {
                    boundary(false)
                }
            }
        }
        val mouseSwipe = if (desktop && active) Modifier.pointerInput(pager, swipeRightNext) {
            // Foundation's pager already owns touch and trackpad scroll. Add primary-button drags.
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (down.type != PointerType.Mouse || !currentEvent.buttons.isPrimaryPressed || !mouseSwipeEnabled || pager.isScrollInProgress)
                    return@awaitEachGesture
                val origin = pager.settledPage
                val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                    ?: return@awaitEachGesture
                var last = drag.position
                val released = horizontalDrag(drag.id) { change ->
                    last = change.position
                    change.consume()
                }
                val dx = last.x - down.position.x
                val distance = kotlin.math.abs(dx)
                if (released && origin == pager.settledPage && distance >= 48.dp.toPx() && distance > kotlin.math.abs(last.y - down.position.y)) {
                    onMouseSwipe(if ((dx > 0f) == swipeRightNext) 1 else -1, distance >= 96.dp.toPx())
                }
            }
        } else Modifier
        LaunchedEffect(atEnd) { atEndChanged(atEnd) }
        LaunchedEffect(pager, groups) {
            snapshotFlow {
                val index = pager.currentPage
                if (measuredGroup(index)) pagerItems.itemAt(index, groups)?.first else null
            }.filterNotNull().distinctUntilChanged().collect { index -> location(ReaderReturnLocation(index, 0), null) }
        }
        fun saveSpread(spread: PageSpread) {
            if (modeHandoff !== currentModeHandoff || currentPages !== modeHandoff.manifest) return
            val livePage = liveSpread.pageIn(spread)
            val savedPage = livePage ?: legacySpread?.savedPage(initialSpread, spread) ?: spread.first
            if (savedPage in currentPages.indices) save(ReaderReturnLocation(savedPage, 0), modeHandoff.manifest)
        }
        fun settledSpread(): PageSpread? = pager.settledPage.takeIf(::measuredSettledGroup)
            ?.let { pagerItems.itemAt(it, groups) }
        LaunchedEffect(pager, groups, liveSpread, legacySpread) {
            // Ignore the transient null between measurements. A cancelled drag or a
            // narrow/wide resize on the same spread must not generate another save.
            snapshotFlow { settledSpread() }.filterNotNull().distinctUntilChanged().collect { spread ->
                liveSpread.settled(spread)
                legacySpread?.settled(initialSpread, spread, preferences.doublePage)
                saveSpread(spread)
            }
        }
        LaunchedEffect(pager, groups, pages, headers, sourceId, active, nextChapterTarget, nextChapterPages) {
            snapshotFlow {
                fun loaded(index: Int) = loadedPages[index]?.let { it == pages.getOrNull(index)?.url } == true
                pagerItems.itemAt(pager.currentPage, groups)?.takeIf { measuredGroup(pager.currentPage) }?.let { group ->
                    if (loaded(group.first) || group.second?.let(::loaded) == true) group.last
                    else -1
                } ?: -1
            }.distinctUntilChanged().collect { lastVisible ->
                visibleImageChanged(lastVisible >= 0)
                if (lastVisible >= 0) {
                    if (nextChapterPages > 0 && lastVisible.toLong() >= pages.lastIndex.toLong() - nextChapterPages.toLong()) nearEnd()
                }
            }
        }
        LaunchedEffect(target, groups) {
            val request = target ?: return@LaunchedEffect
            val imageIndex = request.pageIndex
            val ownExplicitReturn = request.explicitSpreadOwner === liveSpread.owner
            val origin = if (ownExplicitReturn && measuredSettledGroup(pager.settledPage))
                pagerItems.itemAt(pager.settledPage, groups) else null
            var landed: PageSpread? = null
            try {
                readingNavigation()
                val groupIndex = groups.indexOfReaderPage(imageIndex.coerceIn(0, pages.lastIndex))
                if (groupIndex >= 0) {
                    if (desktop && keyboardMotion && kotlin.math.abs(pager.settledPage - groupIndex) == 1)
                        pager.animateScrollToPage(groupIndex)
                    else pager.scrollToPage(groupIndex)
                    if (pager.settledPage == groupIndex) pagerItems.itemAt(groupIndex, groups)?.let {
                        positioned(it, null)
                        landed = it
                    }
                }
            } finally {
                val consumed = onTargetConsumed()
                val destination = landed
                if (consumed && destination != null && preferences.doublePage &&
                    currentCoroutineContext().isActive && currentModeHandoff === modeHandoff &&
                    currentPages === modeHandoff.manifest && modeHandoff.activeSpreadResume === liveSpread &&
                    measuredSettledGroup(pager.settledPage) && pagerItems.itemAt(pager.settledPage, groups) == destination) {
                    if (imageIndex == destination.first && liveSpread.retainedPage() != null) {
                        // An explicit return to the first image counts even if the spread key didn't change.
                        liveSpread.keep(null)
                        save(ReaderReturnLocation(imageIndex, 0), modeHandoff.manifest)
                    } else if (ownExplicitReturn && origin == destination && imageIndex == destination.second &&
                        legacySpread?.retainedPage() != imageIndex && isSpreadReturnOwnerCurrent()) {
                        // Only the explicit reading-position return can choose a spread's second image.
                        legacySpread?.retire()
                        liveSpread.keep(destination)
                        save(ReaderReturnLocation(imageIndex, 0), modeHandoff.manifest)
                    }
                }
            }
        }
        DisposableEffect(pager, groups, liveSpread, legacySpread) {
            if (preferences.doublePage) {
                legacySpread?.bind(initialSpread) { pagerItems.itemAt(pager.settledPage, groups) }
                modeHandoff.activeSpreadResume = liveSpread
            }
            onDispose {
                visibleImageChanged(false)
                settledSpread()?.let(::saveSpread)
                if (modeHandoff.activeSpreadResume === liveSpread)
                    modeHandoff.activeSpreadResume = null
            }
        }
        prefetchViewport = ReaderPrefetchViewport(groups = groups,
            // During a drag, currentPage is only the page nearest the snap point. Do not
            // change the long-window direction for a turn that the user hasn't settled.
            directionAnchor = { pager.settledPage.toLong() },
            position = { pager.currentPage + pager.currentPageOffsetFraction }, visibleRange = {
                val shown = groups.getOrNull(pager.currentPage) ?: groups.getOrNull(pager.settledPage)
                    ?: groups.getOrNull(groups.indexOfReaderPage(initialPage)) ?: groups[startingGroup]
                shown.first to shown.last
            })
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .then(mouseSwipe)
            .bottomPullLoad(pull).bottomPullLoad(previousPull)) {
            // Physical swipe direction is a user preference, not the OS layout direction.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            HorizontalPager(
                state = pager,
                modifier = Modifier.fillMaxSize().then(artworkModifier).onSizeChanged { contentWidthPx = it.width },
                reverseLayout = swipeRightNext,
                userScrollEnabled = active && !currentZoomed,
                // The separate bounded warmer owns offscreen previews; the pager composes only its viewport.
                beyondViewportPageCount = 0,
                key = pagerItems.pageKey,
            ) { index ->
                val group = pagerItems.itemAt(index, groups) ?: return@HorizontalPager
                val firstPage = pages.getOrNull(group.first) ?: return@HorizontalPager
                val secondPage = group.second?.let { pages.getOrNull(it) }
                if (group.second != null && secondPage == null) return@HorizontalPager
                val replacements = LocalReaderPageRepair.current?.state?.replacements
                key(sourceId, headers, firstPage, secondPage,
                    replacements?.get(group.first), group.second?.let { replacements?.get(it) }) {
                    val second = group.second
                    val rtl = preferences.mode == ReadingMode.RIGHT_TO_LEFT
                    // A camera aimed at one half is not valid once the two originals trade sides.
                    val spreadZoom = key(second != null && rtl) { rememberZoomableState() }
                    var spreadViewport by remember { mutableStateOf(IntSize.Zero) }
                    val leftPage = if (rtl && second != null) second else group.first
                    val rightPage = if (rtl) group.first else second ?: group.first
                    val leftImage = if (rtl) secondPage ?: firstPage else firstPage
                    val rightImage = if (rtl) firstPage else secondPage ?: firstPage
                    if (desktop && second != null) {
                        fun imageSize(index: Int, original: Page): IntSize {
                            val replacement = replacements?.get(index)?.page
                            if (replacement != null) return IntSize(replacement.width, replacement.height)
                            return pageDimensions[index] ?: IntSize(original.width, original.height)
                        }
                        RetainDesktopSpreadFocus(spreadZoom, spreadViewport, imageSize(leftPage, leftImage), imageSize(rightPage, rightImage))
                    }
                    DisposableEffect(index, second, spreadZoom) {
                        spreadCameras[index] = spreadZoom
                        onDispose {
                            if (spreadCameras[index] === spreadZoom) spreadCameras.remove(index)
                            if (spreadPinches[index] === spreadZoom) spreadPinches.remove(index)
                        }
                    }
                    val renderImage: @Composable (Int, Page, Modifier, Alignment) -> Unit = { imageIndex, page, modifier, alignment ->
                        Box(modifier) {
                            CompositionLocalProvider(LocalLayoutDirection provides pageLayoutDirection) {
                            ReaderPage(
                                page, headers, sourceId = sourceId, resolvePage = resolvePage, retryPage = retryPage,
                                observePageTransfer = observePageTransfer, paged = true, pagedAlignment = alignment, onTap = onTap,
                                trimMargins = preferences.trimPageMargins && !preferences.doublePage,
                                singleCamera = if (second == null) spreadZoom else null,
                                spreadViewport = if (second != null) ReaderSpreadViewport(spreadZoom, spreadViewport,
                                    spreadViewport.spreadSlot(right = imageIndex == rightPage)) else null,
                                sourceAlternatives = sourceAlternatives, sourceName = sourceName,
                                readySourceVariants = readySourceVariants, prefetchFailure = prefetchFailures[imageIndex],
                                pageCount = pages.size, foreground = preferences.theme.foreground(), onShowControls = onShowControls,
                                onQuickSwitch = { variant -> onQuickSwitch(imageIndex, variant) },
                                onMoreSources = { replacement, anchor -> openImageSources(imageIndex, page, replacement, anchor) },
                                onRepairPage = { onRepairPage(imageIndex) },
                                externalRetrySerial = if (imageIndex == retryTargetIndex) retryPulse else 0,
                                onLoadChanged = { ready ->
                                    val url = page.url
                                    if (currentPages.getOrNull(imageIndex)?.url == url) {
                                        if (ready) loadedPages[imageIndex] = url
                                        else if (loadedPages[imageIndex] == url) loadedPages.remove(imageIndex)
                                        if (ready) prefetchFailures.remove(imageIndex)
                                    }
                                },
                                onLoadFailed = { failed ->
                                    val url = page.url
                                    if (currentPages.getOrNull(imageIndex)?.url == url) {
                                        if (failed) failedLoads[imageIndex] = url else failedLoads.remove(imageIndex)
                                    }
                                },
                                onComposed = { present -> if (present) composedPages[imageIndex] = true else composedPages.remove(imageIndex) },
                                prefetch = prefetchRequests[imageIndex],
                                knownDimensions = pageDimensions[imageIndex],
                                onDimensionsKnown = { pageDimensions[imageIndex] = it },
                                isVisible = { active && pager.currentPage == index },
                                onChapterSwipeReadyChanged = { ready ->
                                    if (ready) swipeReadyPages[imageIndex] = true else swipeReadyPages.remove(imageIndex)
                                },
                            )
                            }
                        }
                    }
                    // Observe the second contact without consuming either pointer.
                    // Telephoto still owns zoom and pan until every finger is lifted.
                    val watchPinch = Modifier.pointerInput(spreadZoom, active, index) {
                        if (active) awaitEachGesture {
                            try {
                                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                do {
                                    if (currentEvent.changes.count { it.pressed } >= 2) spreadPinches[index] = spreadZoom
                                    if (currentEvent.changes.none { it.pressed }) break
                                    awaitPointerEvent(PointerEventPass.Initial)
                                } while (true)
                            } finally {
                                if (spreadPinches[index] === spreadZoom) spreadPinches.remove(index)
                            }
                        }
                    }
                    if (second != null) {
                        // Pair the image edges at the spine, leaving unused space outside the spread.
                        // Reading direction, rather than the system locale, selects the physical sides.
                        ReaderSpreadRow(
                            Modifier.fillMaxSize().clipToBounds().onSizeChanged { spreadViewport = it }
                                .then(watchPinch)
                                .zoomable(spreadZoom, enabled = active && pager.currentPage == index, onClick = { onTap() }),
                        ) {
                            key(leftPage) { renderImage(leftPage, leftImage, Modifier.fillMaxSize(), AbsoluteAlignment.CenterRight) }
                            key(rightPage) { renderImage(rightPage, rightImage, Modifier.fillMaxSize(), AbsoluteAlignment.CenterLeft) }
                        }
                    } else {
                        renderImage(group.first, firstPage, Modifier.fillMaxSize().then(watchPinch), Alignment.Center)
                    }
                }
            }
            }
            ChapterEdgeControls(atEnd, previousPull, pull, startContent, endContent)
        }
    }
    }
    // Layout-specific state is returned, never published by an asynchronous effect.
    return checkNotNull(prefetchViewport).copy(
        composed = composedPages, loaded = loadedPages, failedLoads = failedLoads,
        width = { decodeViewport.width }, height = decodeViewport.height,
        active = active, layoutKey = layoutKey,
        failed = { index, failure ->
            prefetchFailures.recordPrefetchFailure(index, failure)
            onPrefetchFailure(pages[index])
        },
        recovered = { index -> prefetchFailures.remove(index) },
        dimensions = { index, size -> pageDimensions[index] = size })
}

@Composable
private fun BoxScope.ChapterEdgeControls(
    atEnd: Boolean, previous: BottomPullLoadState, next: BottomPullLoadState,
    startContent: @Composable (BottomPullLoadState) -> Unit,
    endContent: @Composable (BottomPullLoadState) -> Unit,
) {
    val returning by remember(previous) { derivedStateOf { previous.progress > 0f } }
    if (atEnd && !returning) Box(Modifier.align(Alignment.BottomCenter)
        .windowInsetsPadding(readerNavigationInsets().union(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
        .padding(start = 72.dp, end = 16.dp, bottom = 12.dp)) { endContent(next) }
    if (returning) Box(Modifier.align(Alignment.TopCenter)
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
        .padding(start = 16.dp, end = 16.dp, top = 64.dp)) { startContent(previous) }
}

internal data class ReaderPrefetchViewport(
    val visibleRange: () -> Pair<Int, Int>, val position: () -> Float,
    val groups: List<PageSpread>? = null, val scrollDirection: (() -> Int)? = null,
    val directionAnchor: (() -> Long)? = null, val directionBaseline: (() -> Pair<Long, Long>)? = null,
    val composed: Map<Int, Boolean> = emptyMap(), val loaded: Map<Int, String> = emptyMap(),
    val failedLoads: Map<Int, String> = emptyMap(),
    val width: () -> Int = { 0 }, val height: Int = 0, val active: Boolean = false,
    val foregroundPending: Boolean = false, val layoutKey: Any? = null,
    val failed: (Int, ReaderPrefetchFailure) -> Unit = { _, _ -> }, val recovered: (Int) -> Unit = {},
    val dimensions: (Int, IntSize) -> Unit = { _, _ -> },
)

private fun readerRangeSettled(pages: List<Page>, first: Int, last: Int, loaded: Map<Int, String>,
    failed: Map<Int, String>): Boolean {
    // A visible image already lets the user read. If all visible loads have stopped
    // with errors, they no longer need to reserve the starting turn for other pages.
    val visible = maxOf(first, 0)..minOf(last, pages.lastIndex)
    return visible.any { loaded[it] == pages[it].url } ||
        !visible.isEmpty() && visible.all { failed[it] == pages[it].url }
}

private data class ReaderEnhancementWindow(
    val page: Int, val direction: Int, val visible: Set<Int>, val next: Set<Int>, val ahead: Set<Int>,
)

/** A live image request proves a materialized/download URL belongs to this exact original. */
private data class ReaderEnhancementSourceReceipt(val originalKey: String, val resolvedKey: String)
private val LocalReaderEnhancementSources =
    staticCompositionLocalOf<MutableMap<Int, ReaderEnhancementSourceReceipt>?> { null }

/** Original preparation and enhancement must agree on every page in a requested spread. */
private fun readerDirectionalPages(
    first: Int, last: Int, pageCount: Int, count: Int, step: Int,
    groups: List<PageSpread>?, completeSpreads: Boolean,
): List<Int> {
    if (count <= 0 || pageCount <= 0) return emptyList()
    val edge = if (step > 0) last else first
    if (edge !in 0 until pageCount) return emptyList()
    if (groups == null) {
        val available = if (step > 0) pageCount - 1 - edge else edge
        return (1..minOf(count, available)).map { edge + step * it }
    }
    val owner = groups.indexOfReaderPage(edge)
    if (owner < 0) return emptyList()
    val selected = mutableListOf<Int>()
    for (offset in 1..minOf(count, groups.size)) {
        if (selected.size >= count) break
        val spread = groups.getOrNull(owner + step * offset) ?: break
        val second = spread.second
        if (!completeSpreads && selected.isNotEmpty() && second != null && count - selected.size < 2) break
        selected += spread.first
        if (second != null) selected += second
    }
    return selected
}

internal data class ReaderNextChapterTarget(val chapterId: String, val sourceId: String, val sourceMangaId: String)

private data class ReaderSourceIdentity(val logicalId: String, val chapterId: String,
    val sourceId: String, val sourceMangaId: String)

private fun Chapter.readerSourceIdentity() = ReaderSourceIdentity(logicalId.ifBlank { id }, id, sourceId, sourceMangaId)

private data class ReaderSourcePickerRequest(val chapter: Chapter, val retrySlot: ReaderSourceRetrySlot? = null)
private data class ReaderSourceRetrySlot(
    val index: Int, val nativeIndex: Int, val cacheKey: String, val replacement: ReaderPageReplacement?,
)

private class ReaderCursor(var scrollOffset: Int = 0, var panelIndex: Int = 0, var viewportWidth: Int = 0) {
    var stripManifest: List<Page>? = null
    var spreadResume: ReaderSpreadResume? = null
    fun location(pageIndex: Int) = ReaderReturnLocation(pageIndex, scrollOffset, viewportWidth)
}

private data class ReaderModeLanding(val mode: ReadingMode, val doublePage: Boolean, val pageIndex: Int)

/** The live layout supplies a settled logical page before the mode change, never on disposal. */
private class ReaderModeHandoff(val manifest: List<Page>, private val headers: Map<String, String>) {
    var landing: ReaderModeLanding? = null
    var activeSpreadResume: ReaderLiveSpreadResume? = null
    var settledPage: (() -> Int?)? = null
        private set

    fun matches(pages: List<Page>, headers: Map<String, String>) = manifest === pages && this.headers == headers

    fun bind(read: () -> Int?): () -> Unit {
        settledPage = read
        return { if (settledPage === read) settledPage = null }
    }
}

/** A second-image position is owned only by the currently mounted, settled spread. */
private class ReaderLiveSpreadResume(private var anchor: PageSpread?, private val readSettled: () -> PageSpread?) {
    val owner = Any()
    fun retainedPage(): Int? = anchor?.takeIf { it == readSettled() }?.second
    fun pageIn(spread: PageSpread): Int? = anchor?.takeIf { it == spread }?.second
    fun keep(spread: PageSpread?) { anchor = spread }
    fun settled(spread: PageSpread) { if (anchor != spread) anchor = null }
}

/** The left/right drawing anchor is not a new reading position before the first settled turn. */
private class ReaderSpreadResume(private val page: Int) {
    private var retired = false
    private var mounted: PageSpread? = null
    private var settledPage: (() -> PageSpread?)? = null

    fun retainedPage(): Int? = page.takeIf { !retired && mounted != null && settledPage?.invoke() == mounted }

    fun singlePageFrom(drawingPage: Int): Int? = retainedPage()?.takeIf { mounted?.contains(drawingPage) == true }

    fun bind(initial: PageSpread?, readSettled: () -> PageSpread?) {
        if (!retired && initial?.second == page && (mounted == null || mounted == initial)) {
            mounted = initial
            settledPage = readSettled
        }
    }

    fun settled(initial: PageSpread?, current: PageSpread, doublePage: Boolean) {
        if (retired) return
        if (doublePage && current == initial && current.second == page && (mounted == null || mounted == current)) {
            return
        } else if (!doublePage && current.first == page) {
            // A layout handoff onto the same page is not a turn, but the old pager no longer owns dwell.
            mounted = null
            settledPage = null
        } else retire()
    }

    fun savedPage(initial: PageSpread?, current: PageSpread): Int =
        if (!retired && current == initial && current.second == page && (mounted == null || mounted == current)) page
        else current.first

    fun retire() {
        retired = true
        mounted = null
        settledPage = null
    }
}

// A byte-progress update does not change which store can supply an original.
private data class ReadingWindow(val visible: IntRange, val direction: Int)

private fun ReaderPreparationState.readingWindow() = ReadingWindow(firstVisible..lastVisible, direction)

private data class ReaderDownloadAvailability(val generation: String, val status: DownloadStatus,
    val completed: Int, val routeFallback: Boolean, val needsSourceRefresh: Boolean)

private data class PrefetchWindow(
    val first: Int, val last: Int, val composed: Set<Int>, val inFlight: Set<Int>, val enabled: Boolean,
    val visibleReady: Boolean, val ahead: Int, val behind: Int, val prefetchMode: PrefetchMode,
    val position: Float, val bytes: Long, val parallel: Int, val decoded: Int,
    val viewport: IntSize, val checking: Set<Int>, val resolving: Set<Int>, val resolvedCount: Int,
    val resolveParallel: Int, val decodeParallel: Int, val decodeEnabled: Boolean, val foregroundActive: Boolean,
    val runtime: ExperienceRuntimePreferences,
    val scrollDirection: Int?, val directionAnchor: Long?, val directionBaseline: Pair<Long, Long>?,
    val groups: List<PageSpread>?, val layoutKey: Any?, val originalCacheRevision: Long, val diskWaitReason: String?,
    val prepareEnhancementAhead: Boolean, val download: ReaderDownloadAvailability?, val rightToLeft: Boolean,
)

/** Only navigation and policy change membership. A transfer starting or completing does
 * not rebuild the original/preview queues, even for an entire unbounded chapter. */
private data class ReaderPrefetchBounds(
    val first: Int, val last: Int, val direction: Int, val groups: List<PageSpread>?,
    val ahead: Int, val behind: Int, val decoded: Int,
    val enabled: Boolean, val originals: Boolean, val saved: Boolean,
)

private class ReaderPrefetchPlan(val bounds: ReaderPrefetchBounds, pages: List<Page>, sourceId: String) {
    val ahead = with(bounds) {
        readerDirectionalPages(first, last, pages.size, bounds.ahead, direction, groups, completeSpreads = true)
    }
    val behind = with(bounds) {
        readerDirectionalPages(first, last, pages.size, bounds.behind, -direction, groups, completeSpreads = false)
    }
    private fun eligible(page: Page, sourceId: String): Boolean =
        page.url.startsWith("file:") || page.url.startsWith("https:") || page.url.startsWith("http:") ||
            sourceId.startsWith("js_") && page.sourceImageToken.isNotBlank()

    val originals = buildSet {
        if (bounds.enabled && bounds.originals) {
            for (index in ahead) if (eligible(pages[index], sourceId)) add(index)
            for (index in behind) if (eligible(pages[index], sourceId)) add(index)
        }
    }
    val previews = with(bounds) {
        if (enabled) readerNearbyPreviewPages(first, last, pages.size, decoded, direction, groups).toSet()
        else emptySet()
    }
    val memory = if (bounds.saved) previews else previews.filterTo(linkedSetOf()) { eligible(pages[it], sourceId) }
    val next = with(bounds) {
        // Only the immediate navigation unit can be rewarmed on eviction.
        val edge = if (direction > 0) last + 1 else first - 1
        val spread = if (edge in pages.indices && memory.isNotEmpty() && groups != null)
            groups.getOrNull(groups.indexOfReaderPage(edge)) else null
        when {
            memory.isEmpty() -> emptySet()
            spread != null -> buildSet {
                if (spread.first in memory) add(spread.first)
                spread.second?.let { if (it in memory) add(it) }
            }
            edge in memory -> setOf(edge)
            else -> emptySet()
        }
    }
    // Network lead can span the whole chapter. Decoders must first fill the
    // smaller visible-size window before inspecting distant originals.
    val decodeOrder: Set<Int> = when {
        memory.isEmpty() -> originals
        originals.isEmpty() -> memory
        else -> buildSet {
            addAll(next)
            addAll(memory)
            addAll(originals)
        }
    }
    // A change in reading speed reorders work within one stable set of targets.
    // Keep the same observation sets, byte accounting and layout until membership changes.
    class Order(val lead: Int, val desired: Set<Int>, val resolve: Set<Int>)
    private var lastOrder: Order? = null

    fun order(requestedLead: Int): Order {
        val lead = if (memory.isEmpty()) 0 else minOf(requestedLead, originals.size)
        lastOrder?.takeIf { it.lead == lead }?.let { return it }
        val desired = if (memory.isEmpty()) originals else buildSet {
            addAll(next)
            originals.asSequence().take(lead).forEach { add(it) }
            addAll(memory)
            addAll(originals)
        }
        val resolve = if (bounds.saved) buildSet {
            addAll(desired)
            addAll(ahead)
            addAll(behind)
        } else desired
        return Order(lead, desired, resolve).also { lastOrder = it }
    }
    val observation = buildSet {
        addAll(ahead); addAll(behind)
        for (i in bounds.first..bounds.last) if (i in pages.indices) add(i)
    }
    val inspect = previews + observation
    val background = inspect.filterTo(linkedSetOf()) { it !in bounds.first..bounds.last }
}

private data class PrefetchedReaderPage(val page: Page, val diskCacheKey: String?)

private fun Page.isReaderRemoteImage() = url.startsWith("https:") || url.startsWith("http:")

private fun Page.hasInspectableReaderOriginal(sourceId: String): Boolean {
    val source = sourceRouteId.ifBlank { sourceId }
    return url.startsWith("file:") || (source != "jmcomic" && !source.startsWith("js_") &&
        sourceImageToken.isBlank() && isReaderRemoteImage())
}

private data class PrefetchRecoveryKey(val bytes: Long, val parallel: Int, val resolve: Int,
    val decode: Int, val writable: Boolean, val foreground: Boolean)

/** One exact image request retains its body observer through promotion into the visible page. */
internal data class ReaderPagePrefetch(val request: Disposable, val transfer: ReaderTransferObserver, val work: PrefetchWork)

private class ReaderWindowShortfall(val owner: PrefetchByteBudget, val replayBytes: Long?) {
    fun fits(window: PrefetchByteBudget): Boolean =
        window.remaining.let { remaining -> remaining > 0L &&
            (replayBytes?.let { it <= remaining } ?: (owner !== window)) }
}

private fun JmPageLimitExceeded.limitRaised(runtime: ExperienceRuntimePreferences): Boolean = when (limit) {
    JmPageLimit.ENCODED_BYTES -> runtime.maxImageBytes > maximum
    JmPageLimit.RESTORED_PIXELS -> runtime.scriptDecodeMiPixels.toLong() * 1_048_576L > maximum
}

/** Failure to prepare a page is not evidence that its retained bytes are invalid. */
internal sealed interface ReaderPrefetchFailure {
    data object Source : ReaderPrefetchFailure
    data class CachedOriginal(val key: String) : ReaderPrefetchFailure
}

internal fun MutableMap<Int, ReaderPrefetchFailure>.recordPrefetchFailure(index: Int, failure: ReaderPrefetchFailure) {
    if (get(index) !is ReaderPrefetchFailure.CachedOriginal || failure is ReaderPrefetchFailure.CachedOriginal)
        put(index, failure)
}

internal class ReaderPrefetchCacheRecovery(var recovered: Boolean = false)

/** A download took ownership after initial resolution; only a local lookup may retry. */
private class ReaderPrefetchDownloadOwned : Exception("已有下载负责本页")

private data class LoadedReaderImage(val diskCacheKey: String?, val previewSize: IntSize, val requestedSize: IntSize,
    val memoryCacheKey: coil3.memory.MemoryCache.Key?, val attempt: ReaderLoadAttempt, val resource: Page,
    val desktopImage: coil3.Image?) {
    fun resizedPlaceholder(owner: ReaderLoadAttempt, page: Page, size: IntSize) =
        desktopImage?.takeIf { attempt === owner && resource == page && requestedSize != size }
}

private fun IntSize.readerAspectRatio(): Float = (width.toFloat() / height).coerceAtLeast(.005f)

/** Telephoto preloads tiles inside an image, not upcoming comic pages. */
@OptIn(ExperimentalCoilApi::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@Composable
internal fun AdjacentPagePrefetch(
    pages: List<Page>, headers: Map<String, String>, mode: ReadingMode,
    composedPages: Map<Int, Boolean>, loadedPages: Map<Int, String>,
    requests: MutableMap<Int, ReaderPagePrefetch>, resolvePage: suspend (Page) -> Page?,
    scriptPrefetch: suspend (Page, PrefetchByteBudget, PrefetchWork) -> Page?,
    enabled: Boolean, sourceId: String = "", foregroundActive: Boolean = enabled,
    viewportWidth: () -> Int, viewportHeight: Int,
    onPageDimensions: (Int, IntSize) -> Unit = { _, _ -> },
    onPageFailure: (Int, ReaderPrefetchFailure) -> Unit = { _, _ -> },
    onPageRecovered: (Int) -> Unit = {},
    onOriginalVerified: (Int) -> Unit = {},
    position: (() -> Float)? = null, groups: List<PageSpread>? = null,
    scrollDirection: (() -> Int)? = null,
    directionAnchor: (() -> Long)? = null,
    directionBaseline: (() -> Pair<Long, Long>)? = null,
    layoutKey: Any? = null, retainOriginalsAcrossLayouts: Boolean = false,
    prepareEnhancementAhead: Boolean = false,
    failedLoads: Map<Int, String> = emptyMap(), download: DownloadEntry? = null,
    visibleRange: () -> Pair<Int, Int>,
) {
    val context = LocalContext.current
    val imageLoader = SingletonImageLoader.get(imagePlatformContext(context))
    val experience = remember(context) { ExperiencePolicyStore.get(context) }
    val tracker = LocalReaderPreparationTracker.current
    val enhancement = LocalReaderEnhancement.current
    val cacheRangeOwner = LocalReaderCacheRangeOwner.current
    val rangeStore = remember(context) { dev.mangaflow.storage.StorageCacheStore.get(context) }
    val budget by experience.state.collectAsStateWithLifecycle()
    val overrides by experience.overrides.collectAsStateWithLifecycle()
    val diskState by experience.prefetchDiskState.collectAsStateWithLifecycle()
    val currentBudget by rememberUpdatedState(budget)
    val currentOverrides by rememberUpdatedState(overrides)
    val visible by rememberUpdatedState(visibleRange)
    val currentPosition by rememberUpdatedState(position)
    val currentScrollDirection by rememberUpdatedState(scrollDirection)
    val currentDirectionAnchor by rememberUpdatedState(directionAnchor)
    val currentDirectionBaseline by rememberUpdatedState(directionBaseline)
    val dimensionsKnown by rememberUpdatedState(onPageDimensions)
    val pageFailed by rememberUpdatedState(onPageFailure)
    val pageRecovered by rememberUpdatedState(onPageRecovered)
    val originalVerified by rememberUpdatedState(onOriginalVerified)
    val currentViewportWidth by rememberUpdatedState(viewportWidth)
    val currentComposed by rememberUpdatedState(composedPages)
    val currentLoaded by rememberUpdatedState(loadedPages)
    val currentFailedLoads by rememberUpdatedState(failedLoads)
    val prefetchEnabled by rememberUpdatedState(enabled)
    val readerActive by rememberUpdatedState(foregroundActive)
    val currentGroups by rememberUpdatedState(groups)
    val currentRtl by rememberUpdatedState(mode == ReadingMode.RIGHT_TO_LEFT)
    val currentHeight by rememberUpdatedState(viewportHeight)
    val currentLayout by rememberUpdatedState(layoutKey)
    val currentEnhancementAhead by rememberUpdatedState(prepareEnhancementAhead)
    val currentDownload by rememberUpdatedState(download?.let {
        ReaderDownloadAvailability(it.progress.generation, it.status, it.completedPages, it.routingError, it.needsSourceRefresh)
    })
    LaunchedEffect(pages, headers, if (retainOriginalsAcrossLayouts) null else mode, imageLoader,
        resolvePage, scriptPrefetch, sourceId, if (retainOriginalsAcrossLayouts) null else groups,
        if (retainOriginalsAcrossLayouts) null else viewportHeight,
        if (retainOriginalsAcrossLayouts) null else layoutKey, tracker, cacheRangeOwner, rangeStore, enhancement) {
        val owner = Any()
        val requestScope = this
        val resolvedAttempts = mutableSetOf<Int>()
        val resolvedPages = mutableStateMapOf<Int, Page>()
        val resolutionJobs = mutableStateMapOf<Int, Job>()
        val resolutionTokens = mutableMapOf<Int, PrefetchWork>()
        val waitingForDownload = mutableSetOf<Int>()
        var previousDownload = currentDownload
        var requestedDiskRecheck = false
        val originalFinished = mutableSetOf<Int>()
        var originalCacheRevision by mutableLongStateOf(0L)
        val retryAttempts = mutableMapOf<Pair<Int, PrefetchStage>, Long>()
        val retryAfter = mutableStateMapOf<Pair<Int, PrefetchStage>, Long>()
        val resourceDeferred = mutableSetOf<Pair<Int, PrefetchStage>>()
        val diskDeferred = mutableSetOf<Int>()
        // The concrete byte-window owner is the retry generation, including a promoted
        // request that finishes after a newer optional window has already been installed.
        val budgetDeferred = mutableMapOf<Int, ReaderWindowShortfall>()
        val transientDeferred = mutableStateMapOf<Pair<Int, PrefetchStage>, PrefetchResourceBusy>()
        val capacityDeferred = mutableStateMapOf<Pair<Int, PrefetchStage>, PrefetchCapacityExceeded>()
        val pageLimits = mutableMapOf<Pair<Int, PrefetchStage>, JmPageLimitExceeded>()
        val capacityWake = snapshotFlow {
            prefetchEnabled && readerActive && (transientDeferred.isNotEmpty() || capacityDeferred.isNotEmpty())
        }.flatMapLatest { blocked -> if (blocked) experience.prefetchCapacityChanges else flowOf(0L) }
        var windowReplayPage: Int? = null
        var recoveryKey: PrefetchRecoveryKey? = null
        val workTokens = mutableMapOf<Int, PrefetchWork>()
        val allTickets = mutableMapOf<Pair<Int, PrefetchStage>, Long>()
        val memoryKeys = mutableMapOf<Int, coil3.memory.MemoryCache.Key>()
        var plan: ReaderPrefetchPlan? = null
        var previousPromoted = emptySet<Int>()
        var previousComposed = emptySet<Int>()
        var inspectTargets = emptySet<Int>()
        var inspectVisible = emptySet<Int>()
        var nextPreviewPages = emptySet<Int>()
        val rewarmedNextPreviews = mutableSetOf<Int>()
        fun token(index: Int, stage: PrefetchStage): PrefetchWork {
            pageLimits.remove(index to stage)
            transientDeferred.remove(index to stage)
            capacityDeferred.remove(index to stage)
            if (stage == PrefetchStage.DOWNLOADING) {
                budgetDeferred.remove(index)
                diskDeferred.remove(index)
            }
            val ticket = tracker?.begin(index, stage, owner) ?: 0L
            allTickets[index to stage] = ticket
            return PrefetchWork(experience::wakeAdmissions, observe = {
                tracker?.observe(index, ticket, it)
                tracker?.transfer(index, ticket, it)
            })
        }
        fun end(index: Int, stage: PrefetchStage, phase: ReaderPreparationPhase, reason: String? = null) {
            allTickets[index to stage]?.let { tracker?.end(index, it, stage, phase, reason) }
        }
        fun failed(index: Int, stage: PrefetchStage, failure: Throwable, windowBudget: PrefetchByteBudget? = null) {
            val key = index to stage
            val sourceFailure = isReaderPrefetchFailure(failure)
            transientDeferred.remove(key)
            capacityDeferred.remove(key)
            pageLimits.remove(key)
            var diskQuotaDeferred = false
            var isBudgetStop = false
            var replayBytes: Long? = null
            var cause: Throwable? = failure
            repeat(8) {
                val reason = cause
                if (reason is PrefetchBudgetExceeded) isBudgetStop = true
                when (reason) {
                    is PrefetchResourceBusy -> transientDeferred[key] = reason
                    is PrefetchCapacityExceeded -> capacityDeferred[key] = reason
                    is JmPageLimitExceeded -> pageLimits[key] = reason
                    is PrefetchDiskQuotaDeferred -> diskQuotaDeferred = true
                    is PrefetchWindowShortage -> replayBytes = reason.replayBytes
                    else -> Unit
                }
                cause = reason?.cause
            }
            if (stage == PrefetchStage.DOWNLOADING) {
                budgetDeferred.remove(index)
                if (diskQuotaDeferred) diskDeferred += index else diskDeferred.remove(index)
                if (isBudgetStop && windowBudget != null && !diskQuotaDeferred &&
                    key !in transientDeferred && key !in capacityDeferred && key !in pageLimits) {
                    budgetDeferred[index] = ReaderWindowShortfall(windowBudget, replayBytes)
                }
            }
            val reason = readerPrefetchErrorLabel(failure)
            end(index, stage, if (sourceFailure) ReaderPreparationPhase.FAILED else ReaderPreparationPhase.DEFERRED, reason)
            if (sourceFailure) { resourceDeferred -= key; pageFailed(index, ReaderPrefetchFailure.Source) }
            else if (key in capacityDeferred || key in transientDeferred || key in pageLimits ||
                stage == PrefetchStage.DOWNLOADING && index in budgetDeferred) resourceDeferred -= key
            else resourceDeferred += key
            val attempts = (retryAttempts[key] ?: 0L) + if (sourceFailure) 1L else 0L
            if (sourceFailure) retryAttempts[key] = attempts
            // Local protection is not a source retry. It resumes only after a real budget change;
            // real failures have the user's finite extra attempts within this exact live window.
            val runtime = currentBudget.runtime
            if (diskQuotaDeferred) {
                retryAfter[key] = monotonicTimeMillis() + runtime.prefetchRetryBaseSeconds.coerceAtLeast(1).toLong() * 1_000L
            } else if (sourceFailure && attempts <= runtime.prefetchRetries.coerceAtLeast(0).toLong() &&
                canRetryReaderImage(failure)) {
                val base = runtime.prefetchRetryBaseSeconds.coerceAtLeast(1).toLong()
                val maximum = runtime.prefetchRetryMaxSeconds.coerceAtLeast(1).toLong()
                val exponent = (attempts - 1L).coerceIn(0L, 31L).toInt()
                val scaled = (base * (1L shl exponent)).coerceAtMost(maximum)
                retryAfter[key] = monotonicTimeMillis() + scaled * 1000L
            } else retryAfter.remove(key)
        }
        val scriptRequests = mutableStateMapOf<Int, Job>()
        val checks = mutableStateMapOf<Int, Job>()
        val checkTokens = mutableMapOf<Int, PrefetchWork>()
        val retainedPages = mutableMapOf<Int, PrefetchedReaderPage>()
        val originalEpochs = mutableMapOf<Int, Int>()
        val originalStamps = mutableMapOf<Int, ReaderOriginalStamp>()
        val originalBytes = mutableMapOf<Int, Long>()
        val verifiedOriginals = mutableSetOf<Int>()
        // Some responses can be displayed but never retained. Repeat their local resolution
        // only once per live window, until we actually observe a reusable original again.
        val retriedMissingOriginals = mutableSetOf<Int>()
        val newlyAvailable = mutableSetOf<Int>()
        val inspected = mutableMapOf<Int, Int>()
        // An attempted cache-only check is not a claim that a preview remains resident.
        val previewChecks = mutableMapOf<Int, Pair<IntSize, Int>>()
        val deferredChecks = mutableStateMapOf<Int, Long>()
        // A whole window shares one retry timer, independent of the user's statistics interval.
        val retryWake = snapshotFlow {
            if (prefetchEnabled && readerActive) (retryAfter.values + deferredChecks.values).distinct().sorted()
            else emptyList()
        }.flatMapLatest { deadlines ->
            flow {
                var lastWake = Long.MIN_VALUE
                for (deadline in deadlines) {
                    if (deadline <= lastWake) continue
                    delay((deadline - monotonicTimeMillis()).coerceAtLeast(0L))
                    lastWake = monotonicTimeMillis()
                    emit(Unit)
                }
            }
        }.onStart { emit(Unit) }
        fun transfers(): Set<Int> = (requests.keys + scriptRequests.keys).toSet()
        fun transferring(index: Int) = index in requests || index in scriptRequests
        fun pending(): Set<Int> = transfers() + resolutionJobs.keys
        fun isPending(index: Int) = transferring(index) || index in resolutionJobs
        fun originalReady(index: Int, page: Page, diskKey: String?, bytes: Long? = null) {
            enhancement?.originalReady(index, page, headers, page.sourceRouteId.ifBlank { sourceId }, diskKey)
            cacheRangeOwner?.let { rangeStore.registerReadingResource(it, index, page, diskKey) }
            retainedPages[index] = PrefetchedReaderPage(page, diskKey)
            originalEpochs[index] = (originalEpochs[index] ?: 0) + 1
            originalStamps.remove(index)
            originalBytes.remove(index)
            verifiedOriginals.remove(index)
            bytes?.takeIf { it > 0L }?.let { originalBytes[index] = it }
            newlyAvailable.add(index)
            inspected.remove(index)
            previewChecks.remove(index)
            deferredChecks.remove(index)
        }
        fun stop(index: Int) {
            // Retain ownership until each cancelled child has actually settled. A fast return
            // to this page must not start a duplicate transport while the old one releases.
            tracker?.retire(index)
            resolutionJobs[index]?.cancel()
            requests[index]?.request?.dispose()
            scriptRequests[index]?.cancel()
            checks[index]?.cancel()
        }
        val readingIntent = ReaderPrefetchDirection()
        var previousLayout: Any? = currentLayout
        var previousPreviewViewport: IntSize? = null
        var observedBaseline: Pair<Any?, Long>? = null
        var intentEpoch = 0L
        var previousPosition = Float.NaN
        var previousTime = monotonicTimeMillis()
        var lastMove = previousTime
        var speed = 0f
        var direction = 1
        var budgetOwner: Set<Int> = emptySet()
        var carriedWindow = false
        var budgetLimit = -1L
        var byteWindow = PrefetchByteBudget(0L)
        val accountedOriginals = mutableSetOf<Int>()
        fun accountCachedOriginal(index: Int, bytes: Long?) {
            if (bytes == null || index !in budgetOwner || index in accountedOriginals) return
            byteWindow.acceptCached(bytes)
            accountedOriginals += index
        }
        fun publishOriginalObservation(index: Int, artifact: ReaderPreparedArtifacts, started: Long) {
            // The visible renderer publishes its own exact source, including per-page repairs.
            if (index in inspectTargets && index !in inspectVisible) {
                tracker?.artifact(index, artifact.originalPresent, artifact.originalBytes, null,
                    freshnessMillis = currentBudget.runtime.cacheSampleSeconds.coerceAtLeast(1).toLong() * 2_000L,
                    owner = owner, startedAt = started)
            }
        }
        fun acceptCachedOriginal(index: Int, page: Page, diskKey: String, artifact: ReaderPreparedArtifacts) {
            if (transferring(index)) return
            val retained = retainedPages[index]
            if (retained == null || retained.page != page || retained.diskCacheKey != diskKey || index !in originalFinished) {
                originalReady(index, page, diskKey, artifact.originalBytes)
                originalFinished += index
                val key = index to PrefetchStage.DOWNLOADING
                retryAttempts.remove(key); retryAfter.remove(key); resourceDeferred.remove(key)
                budgetDeferred.remove(index); diskDeferred.remove(index); transientDeferred.remove(key); capacityDeferred.remove(key)
                pageLimits.remove(key)
                tracker?.localOriginal(index, owner)
                originalCacheRevision++
            } else if (index !in verifiedOriginals || artifact.originalStamp != originalStamps[index]) {
                enhancement?.originalReady(index, page, headers, page.sourceRouteId.ifBlank { sourceId }, diskKey)
            }
            accountCachedOriginal(index, artifact.originalBytes)
            verifiedOriginals += index
            retriedMissingOriginals.remove(index)
            artifact.originalStamp?.let { originalStamps[index] = it }
            originalVerified(index)
        }
        // Cache inspection can suspend once per original. Keep progress, wait reasons
        // and stale-observation expiry independent of a long disk scan.
        val progressSampler = requestScope.launch {
            val observer = tracker ?: return@launch
            fun sample(stage: PrefetchStage, tokens: Map<Int, PrefetchWork>) {
                tokens.forEach { (index, work) ->
                    val ticket = allTickets[index to stage] ?: return@forEach
                    val snapshot = work.snapshot()
                    observer.observe(index, ticket, snapshot)
                    observer.transfer(index, ticket, snapshot)
                }
            }
            while (true) {
                if (!prefetchEnabled || !readerActive) snapshotFlow { prefetchEnabled && readerActive }.first { it }
                sample(PrefetchStage.RESOLVING, resolutionTokens)
                sample(PrefetchStage.DOWNLOADING, workTokens)
                sample(PrefetchStage.CHECKING, checkTokens)
                observer.sample()
                delay(250L)
            }
        }
        val artifactSampler = requestScope.launch {
            var cacheAt = 0L
            var previousScanMillis = 0L
            var lastTargets = emptySet<Int>()
            while (true) {
                if (!prefetchEnabled || !readerActive) {
                    lastTargets = emptySet()
                    snapshotFlow { prefetchEnabled && readerActive }.first { it }
                }
                val now = monotonicTimeMillis()
                val targets = plan?.background.orEmpty()
                val fullScan = now - cacheAt >= currentBudget.runtime.cacheSampleSeconds.coerceAtLeast(1).toLong() * 1000L
                val scanTargets = when {
                    fullScan -> targets
                    targets === lastTargets -> newlyAvailable.intersect(targets)
                    else -> (targets - lastTargets) + newlyAvailable.intersect(targets)
                }
                lastTargets = targets
                if (scanTargets.isNotEmpty()) {
                    if (fullScan) cacheAt = now
                    newlyAvailable.removeAll(scanTargets)
                    val freshnessMillis = currentBudget.runtime.cacheSampleSeconds.coerceAtLeast(1).toLong() * 2_000L +
                        previousScanMillis * 2L
                    val scanLayout = currentLayout
                    val scanViewport = IntSize(currentViewportWidth(), currentHeight)
                    val scan = tracker?.beginObservationScan(owner, scanTargets.size)
                    var scanCompleted = false
                    try {
                        for (index in scanTargets) {
                            if (!prefetchEnabled || !readerActive) break
                            if (index !in inspectTargets || index in inspectVisible) continue
                            val retained = retainedPages[index]
                            // Resolution/transfer already inspects its exact original before
                            // publishing it. Skip a parallel speculative lookup of the URL.
                            if (retained == null && isPending(index)) continue
                            val resolved = resolvedPages[index]
                            val epoch = originalEpochs[index]
                            val previewKey = memoryKeys[index]
                            val resource = retained?.page ?: (resolved ?: pages.getOrNull(index))
                                ?.takeIf { it.hasInspectableReaderOriginal(sourceId) } ?: continue
                            val started = monotonicTimeMillis()
                            val artifact = inspectReaderPreparedArtifacts(context, resource, headers, sourceId,
                                retained?.diskCacheKey, previewKey, previousOriginal = originalStamps[index])
                            if (!prefetchEnabled || !readerActive) break
                            tracker?.inspectedObservation(owner, scan)
                            if (index in inspectTargets && index !in inspectVisible && originalEpochs[index] == epoch &&
                                retainedPages[index] === retained && resolvedPages[index] == resolved) {
                                // The exact remote cache hit is useful before resolution. A miss may
                                // still have a downloaded/materialized alias; only resolved misses count.
                                val original = artifact.originalPresent.takeIf { it == true || retained != null ||
                                    resolved != null || resource.url.startsWith("file:") }
                                if (original == true) {
                                    val diskKey = retained?.diskCacheKey ?: readerPageCacheKey(resource, headers, sourceId)
                                    acceptCachedOriginal(index, resource, diskKey, artifact)
                                } else if (artifact.missingFile && retained != null && index in originalFinished &&
                                    !isPending(index) && index !in checks && !pages[index].url.startsWith("file:")) {
                                    // A previous transfer is not proof that Coil or a materializer
                                    // still owns the bytes. Repeat the exact download lookup first.
                                    val retry = retriedMissingOriginals.add(index)
                                    retainedPages.remove(index)
                                    originalEpochs[index] = (epoch ?: 0) + 1
                                    verifiedOriginals.remove(index)
                                    originalBytes.remove(index)
                                    if (retry) {
                                        originalFinished.remove(index)
                                        resolvedAttempts.remove(index)
                                        resolvedPages.remove(index)
                                    }
                                    tracker?.missingOriginal(index, owner, retry)
                                    originalCacheRevision++
                                }
                                if (artifact.originalStamp != null) originalStamps[index] = artifact.originalStamp
                                else if (artifact.originalPresent == false) originalStamps.remove(index)
                                artifact.originalBytes?.let { originalBytes[index] = it }
                                val preview = artifact.previewResident.takeIf { scanLayout === currentLayout &&
                                    memoryKeys[index] == previewKey &&
                                    scanViewport == IntSize(currentViewportWidth(), currentHeight) }
                                // Rewarm an evicted next page from disk once per approach. Larger
                                // sets can exceed the LRU and continuously displace one another.
                                if (preview == false && original == true && index in nextPreviewPages &&
                                    index !in checks && index in previewChecks && rewarmedNextPreviews.add(index)) {
                                    previewChecks.remove(index)
                                    originalCacheRevision++
                                }
                                tracker?.artifact(index, original, artifact.originalBytes,
                                    preview, freshnessMillis = freshnessMillis, owner = owner, startedAt = started)
                            }
                        }
                        scanCompleted = prefetchEnabled && readerActive
                    } finally { tracker?.finishObservationScan(owner, scan, interrupted = !scanCompleted) }
                    if (fullScan) previousScanMillis = monotonicTimeMillis() - now
                }
                delay(250L)
            }
        }
        try {
            snapshotFlow {
                val (first, last) = visible()
                PrefetchWindow(first, last, currentComposed.keys.toSet(), transfers(), prefetchEnabled,
                    readerRangeSettled(pages, first, last, currentLoaded, currentFailedLoads),
                    currentBudget.prefetchAhead, currentBudget.prefetchBehind, currentOverrides.prefetchMode,
                    ((currentPosition?.invoke() ?: first.toFloat()) * 10f).roundToInt() / 10f,
                    currentBudget.adjacentPrefetchBytes, currentBudget.prefetchRequests,
                    currentBudget.decodedPrefetchPages, IntSize(currentViewportWidth(), currentHeight),
                    checks.keys.toSet(), resolutionJobs.keys.toSet(), resolvedPages.size,
                    currentBudget.resolveRequests, currentBudget.decodeRequests, experience.canDecodePrefetch(), readerActive,
                    currentBudget.runtime, currentScrollDirection?.invoke(), currentDirectionAnchor?.invoke(),
                    currentDirectionBaseline?.invoke(), currentGroups, currentLayout, originalCacheRevision, diskState.waitReason,
                    currentEnhancementAhead, currentDownload, currentRtl)
            }.distinctUntilChanged().combine(snapshotFlow {
                prefetchEnabled && (currentBudget.prefetchBytes > 0L ||
                    currentBudget.decodedPrefetchPages > 0 && experience.canDecodePrefetch())
            }.distinctUntilChanged().flatMapLatest { running -> flow {
                emit(monotonicTimeMillis())
                if (running) while (true) {
                    delay(currentBudget.runtime.cacheSampleSeconds.coerceAtLeast(1).toLong() * 1000L)
                    emit(monotonicTimeMillis())
                }
            } }) { window, _ -> window }.combine(retryWake) { window, _ -> window }
                .combine(capacityWake) { window, _ -> window }.collectLatest { window ->
                val now = monotonicTimeMillis()
                val hasViewport = window.viewport.width > 0 && window.viewport.height > 0
                if (previousLayout !== window.layoutKey || hasViewport && previousPreviewViewport != window.viewport) {
                    previousLayout = window.layoutKey
                    previousPreviewViewport = window.viewport
                    val retiredChecks = checks.values.toList()
                    checks.clear(); checkTokens.clear()
                    retiredChecks.forEach { it.cancel() }
                    val retiredCheckTickets = allTickets.filterKeys { it.second == PrefetchStage.CHECKING }.values.toSet()
                    allTickets.keys.filter { it.second == PrefetchStage.CHECKING }.toList().forEach { key ->
                        allTickets.remove(key)?.let { tracker?.finish(it) }
                    }
                    tracker?.invalidateLayoutPreviews(retiredCheckTickets)
                    // Header inspection belongs to an exact original epoch. A resized
                    // preview does not require a new header scan of every distant page.
                    memoryKeys.clear(); previewChecks.clear(); deferredChecks.clear()
                    rewarmedNextPreviews.clear()
                    previousPosition = Float.NaN; speed = 0f
                }
                val groups = window.groups
                val visiblePages = (window.first..window.last).filter { it in pages.indices }.toSet()
                // Composition may include many future pages. Only actual visibility promotes work.
                val foreground = if (window.foregroundActive) visiblePages else emptySet()
                foreground.forEach {
                    workTokens[it]?.promote()
                    resolutionTokens[it]?.promote()
                    checkTokens[it]?.promote()
                }
                val promoted = if (window.foregroundActive) buildSet<Int> {
                    for ((index, work) in workTokens) if (work.isForeground) add(index)
                    for ((index, work) in resolutionTokens) if (work.isForeground) add(index)
                    for ((index, work) in checkTokens) if (work.isForeground) add(index)
                } else emptySet()
                // The long preparation window follows sustained reading intent, not a
                // one-page glance backwards. A spread is one navigation unit; panels
                // inside the same image never count as additional reversed pages.
                val logicalPage = window.directionAnchor ?: (groups?.indexOfReaderPage(window.first)
                    ?.takeIf { it >= 0 } ?: window.first).toLong()
                val baseline = window.layoutKey to (window.directionBaseline?.first ?: 0L)
                if (observedBaseline != baseline) { observedBaseline = baseline; intentEpoch++ }
                val intentDirection = readingIntent.update(logicalPage, window.scrollDirection, intentEpoch,
                    window.directionBaseline?.second ?: logicalPage)
                // Manual "待读" and "回看" have separate limits in chapter order. Looking
                // back must not exchange them (or cancel still-needed forward originals).
                val manual = window.prefetchMode == PrefetchMode.MANUAL
                val nextDirection = if (manual) 1 else intentDirection
                if (nextDirection != direction) speed = 0f
                direction = nextDirection
                // Do not cancel overlapping work merely for a direction change. The
                // desired-window filter below still cancels all genuinely departed work,
                // and budget shrink retains its independent cancellation/admission gate.
                if (previousPosition.isFinite() && window.position != previousPosition) {
                    val delta = window.position - previousPosition
                    val sample = kotlin.math.abs(delta) * 1000f / (now - previousTime).coerceAtLeast(100L)
                    speed = if (speed == 0f) sample else speed * .65f + sample * .35f
                    lastMove = now
                }
                if (window.position != previousPosition) previousTime = now
                previousPosition = window.position
                val seconds = window.runtime.predictionSeconds ?: when (currentBudget.mode) {
                    ExperienceMode.ECO -> 2; ExperienceMode.AUTO -> 5; ExperienceMode.PERFORMANCE -> 8 }
                val readyLead = maxOf(1, window.decoded, window.parallel)
                // Explicit advance enhancement needs the same original window. The original
                // cache, byte budget and admission owners still decide when work can start.
                val ahead = if (window.prepareEnhancementAhead || manual) window.ahead else
                    minOf(window.ahead.toLong(), if (now - lastMove > window.runtime.idleWindowSeconds.coerceAtLeast(1).toLong() * 1000L)
                        readyLead.toLong() else if (speed == 0f) readyLead.toLong() * 2L else
                        maxOf(readyLead.toLong(), kotlin.math.ceil(speed.toDouble() * seconds.toDouble()).toLong()))
                        .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                val bounds = ReaderPrefetchBounds(window.first, window.last, direction, groups, window.ahead,
                    window.behind, window.decoded, window.enabled,
                    window.bytes > 0L, window.enabled && (window.download?.completed ?: 0) > 0)
                val previousPlan = plan
                val targets = previousPlan?.takeIf { it.bounds == bounds }
                    ?: ReaderPrefetchPlan(bounds, pages, sourceId).also { plan = it }
                val aheadTargets = targets.ahead
                val behindTargets = targets.behind
                val networkDesired = targets.originals
                val previewTargets = targets.previews
                val memoryWindow = targets.memory
                nextPreviewPages = targets.next
                rewarmedNextPreviews.retainAll(nextPreviewPages)
                val order = targets.order(maxOf(window.parallel, ahead, 1))
                val desired = order.desired
                val resolveDesired = order.resolve
                val writable = window.diskWaitReason == null && window.bytes > 0L
                val recovery = PrefetchRecoveryKey(window.bytes, window.parallel, window.resolveParallel,
                    window.decodeParallel, writable, window.foregroundActive)
                if (recoveryKey != null && recoveryKey != recovery) resourceDeferred.forEach { key ->
                    retryAfter[key] = now
                }
                recoveryKey = recovery
                if (window.download != previousDownload) {
                    val old = previousDownload
                    val download = window.download
                    // Completion count alone can advance in any order. Recheck only pages
                    // already waiting on this writer. A changed owner also retires unused URLs.
                    val ownerChanged = download == null || old == null || old.copy(completed = download.completed) != download
                    for (index in resolveDesired) {
                        if (transferring(index) || index in resolutionJobs) continue
                        if (index in waitingForDownload) {
                            retryAfter.remove(index to PrefetchStage.RESOLVING)
                            resolvedAttempts.remove(index)
                        } else if (ownerChanged && index !in retainedPages && resolvedPages.remove(index) != null) {
                            resolvedAttempts.remove(index)
                        }
                    }
                    previousDownload = download
                }
                // Admission can pause while a newly visible page is loading. That does not
                // remove the overlapping target window or its completed cache evidence.
                val observationWindow = targets.observation
                inspectTargets = targets.inspect
                inspectVisible = visiblePages
                // A remounted current image can temporarily be unready. Keep existing
                // original resolution and transfers within the same observation window;
                // cancelling their local lookup on every turn can starve the transfer queue.
                // A turn pauses new admissions without clearing targets, counters or jobs
                // whose original or preview is still inside the live window.
                val retainedOriginals = if (retainOriginalsAcrossLayouts && window.enabled &&
                    window.foregroundActive && window.bytes > 0L) pending().intersect(observationWindow) else emptySet()
                (pending() + checks.keys).filter { it !in desired && it !in foreground &&
                    it !in promoted && it !in retainedOriginals && !(it in resolutionJobs && it in resolveDesired)
                }.forEach(::stop)
                // Preview preparation can extend beyond the original-image window when
                // its independent decoded-page setting is larger. Keep that admitted work's
                // exact resources without inflating the original-readiness target count.
                val membershipChanged = targets !== previousPlan || promoted != previousPromoted
                val retained = if (promoted.isEmpty()) targets.inspect else targets.inspect + promoted
                if (membershipChanged || window.composed != previousComposed) {
                    cacheRangeOwner?.let { rangeStore.updateReadingRange(it, retained + window.composed) }
                    previousComposed = window.composed
                }
                if (membershipChanged) {
                    previousPromoted = promoted
                    resolvedAttempts.retainAll(retained)
                    waitingForDownload.retainAll(retained)
                    resolvedPages.keys.retainAll(retained)
                    originalFinished.retainAll(retained)
                    retainedPages.keys.retainAll(retained)
                    originalEpochs.keys.retainAll(retained)
                    originalStamps.keys.retainAll(retained)
                    originalBytes.keys.retainAll(retained)
                    verifiedOriginals.retainAll(retained)
                    retriedMissingOriginals.retainAll(retained)
                    newlyAvailable.retainAll(retained)
                    memoryKeys.keys.retainAll(retained)
                    inspected.keys.retainAll(retained)
                    previewChecks.keys.retainAll(retained)
                    deferredChecks.keys.retainAll(retained)
                    retryAttempts.keys.removeAll { it.first !in retained }
                    retryAfter.keys.removeAll { it.first !in retained }
                    resourceDeferred.removeAll { it.first !in retained }
                    diskDeferred.retainAll(retained)
                    budgetDeferred.keys.retainAll(retained)
                    transientDeferred.keys.removeAll { it.first !in retained }
                    capacityDeferred.keys.removeAll { it.first !in retained }
                    pageLimits.keys.removeAll { it.first !in retained }
                }
                if (window.bytes < budgetLimit) {
                    transfers().filter { it !in foreground && it !in promoted }.forEach(::stop)
                }
                val liveTransfers = transfers().any { it !in foreground && it !in promoted }
                val movingWindow = networkDesired != budgetOwner
                val resetWindow = (movingWindow || window.bytes != budgetLimit || carriedWindow) && !liveTransfers
                if (resetWindow) {
                    budgetOwner = networkDesired
                    budgetLimit = window.bytes
                    byteWindow = PrefetchByteBudget(window.bytes)
                    carriedWindow = false
                    accountedOriginals.clear()
                } else if (movingWindow && window.bytes == budgetLimit) {
                    // One slow overlapping request must not idle every free transfer slot.
                    // Keep charging the same receipt, including departed pages, until all
                    // optional transfers settle. Never grant another allowance on a turn.
                    budgetOwner = networkDesired
                    carriedWindow = true
                }
                if (movingWindow || resetWindow) {
                    for (index in budgetOwner) if (index in originalFinished && index in retainedPages)
                        accountCachedOriginal(index, originalBytes[index])
                }
                val waitingForOriginal = byteWindow.remaining <= 0L && networkDesired.any {
                    it !in originalFinished || it in budgetDeferred || (it to PrefetchStage.DOWNLOADING) in retryAfter
                }
                val waitingForWrite = window.visibleReady && window.foregroundActive && window.parallel > 0 &&
                    window.diskWaitReason != null && byteWindow.remaining > 0L &&
                    networkDesired.any { index ->
                        !transferring(index) && index !in resolutionJobs && index !in waitingForDownload &&
                            resolvedPages[index]?.url?.startsWith("file:") == false &&
                            (index !in originalFinished || index in diskDeferred)
                    }
                if (window.diskWaitReason == null) requestedDiskRecheck = false
                else if (waitingForWrite && !requestedDiskRecheck) {
                    requestedDiskRecheck = true
                    experience.recheckPrefetchDiskQuota()
                }
                tracker?.window(owner, window.first, window.last, direction, aheadTargets, behindTargets,
                    networkDesired, memoryWindow, previewTargets, window.foregroundActive,
                    when { !window.enabled -> "阅读暂缓"; !window.visibleReady -> "当前页优先"
                        window.bytes <= 0L && currentOverrides.prefetchMiB == 0 -> "原图预读额度设为 0"
                        window.bytes <= 0L -> currentBudget.reason
                        waitingForWrite -> window.diskWaitReason
                        byteWindow.remaining <= 0L && waitingForOriginal ->
                            "本轮原图预读额度已用尽"
                        else -> null }, windowBytesUsed = byteWindow.used.coerceAtMost(budgetLimit.coerceAtLeast(0L)),
                    windowBytesLimit = budgetLimit.coerceAtLeast(0L))
                // A sibling may release working bytes or abandon a partial transfer without
                // moving the chapter window. Keep the whole replay demand until real dispatch.
                budgetDeferred.forEach { (index, shortage) ->
                    if (index in networkDesired && !isPending(index) && writable &&
                        window.foregroundActive && shortage.fits(byteWindow)) originalFinished.remove(index)
                }
                for ((key, limit) in pageLimits) {
                    if (!isPending(key.first) && limit.limitRaised(window.runtime)) {
                        if (key.second == PrefetchStage.RESOLVING) resolvedAttempts.remove(key.first)
                        else if (key.second == PrefetchStage.DOWNLOADING) originalFinished.remove(key.first)
                    }
                }
                // Self-release cannot authorize another request. Each failed attempt waits
                // for a foreign release from a blocked pool plus full replay headroom; its
                // one scheduled retry is delayed and still passes normal window admission.
                for ((key, failure) in transientDeferred.toMap()) {
                    if (key.first in desired && !isPending(key.first) && window.visibleReady &&
                        window.foregroundActive && writable && experience.canRetryPrefetchResource(failure)) {
                        transientDeferred.remove(key)
                        retryAfter[key] = maxOf(retryAfter[key] ?: 0L,
                            now + window.runtime.prefetchRetryBaseSeconds.coerceAtLeast(1).toLong() * 1_000L)
                    }
                }
                // Known empty-pool insufficiency is not restarted by a direction, parallelism
                // or arbitrary budget change. Keep the demand until a real attempt begins,
                // and recheck at dispatch so a cap shrink during the delay cannot bypass it.
                for ((key, failure) in capacityDeferred) {
                    if (key.first in desired && !isPending(key.first) && key !in retryAfter &&
                        window.visibleReady && window.foregroundActive && writable &&
                        experience.canRetryPrefetchCapacity(failure)) {
                        retryAfter[key] = now + window.runtime.prefetchRetryBaseSeconds.coerceAtLeast(1).toLong() * 1_000L
                    }
                }
                for ((key, readyAt) in retryAfter.toMap()) {
                    val (index, stage) = key
                    val wanted = if (stage == PrefetchStage.RESOLVING) index in resolveDesired else index in desired
                    if (now < readyAt || !wanted || !window.visibleReady ||
                        !window.foregroundActive || stage == PrefetchStage.DOWNLOADING && !writable || isPending(index)) continue
                    if (capacityDeferred[key]?.let { !experience.canRetryPrefetchCapacity(it) } == true) continue
                    when (stage) {
                        PrefetchStage.RESOLVING -> resolvedAttempts.remove(index)
                        PrefetchStage.DOWNLOADING -> originalFinished.remove(index)
                        else -> Unit
                    }
                    retryAfter.remove(key)
                }
                if (!window.visibleReady) return@collectLatest
                // Resolution owns a small independent queue and never suspends this window collector.
                for (index in resolveDesired) {
                    if (resolutionJobs.size >= window.resolveParallel) break
                    if (index in resolvedAttempts || index in resolutionJobs) continue
                    if (pageLimits[index to PrefetchStage.RESOLVING]?.limitRaised(window.runtime) == false) continue
                    if (capacityDeferred[index to PrefetchStage.RESOLVING]?.let {
                            !experience.canRetryPrefetchCapacity(it)
                        } == true) continue
                    val token = token(index, PrefetchStage.RESOLVING)
                    val job = requestScope.launch(start = CoroutineStart.LAZY) {
                        val owned = currentCoroutineContext()[Job]
                        try {
                            val resource = token.during(PrefetchStage.RESOLVING) {
                                experience.withResolveAdmission({ token.isForeground },
                                    { token.admission(PrefetchStage.RESOLVING, it) }) { resolvePage(pages[index]) }
                            }
                            currentCoroutineContext().ensureActive()
                            if (resolutionJobs[index] !== owned) return@launch
                            if (resource != null) {
                                if (index !in verifiedOriginals && resource.hasInspectableReaderOriginal(sourceId)) {
                                    // Look up the exact saved/Coil original before publishing a URL
                                    // for transport. Otherwise a fast turn can join an unnecessary GET.
                                    val key = readerPageCacheKey(resource, headers, sourceId)
                                    val started = monotonicTimeMillis()
                                    val artifact = inspectReaderPreparedArtifacts(context, resource, headers, sourceId,
                                        key, previousOriginal = originalStamps[index])
                                    currentCoroutineContext().ensureActive()
                                    if (resolutionJobs[index] !== owned) return@launch
                                    if (artifact.originalPresent == true) {
                                        acceptCachedOriginal(index, resource, key, artifact)
                                    } else if (resource.url.startsWith("file:")) {
                                        // The decode stage can still identify a format that the
                                        // optional header reader could not verify. Never GET a file URL.
                                        originalReady(index, resource, key)
                                        originalFinished += index
                                    }
                                    publishOriginalObservation(index, artifact, started)
                                }
                                if (window.download != currentDownload && !resource.url.startsWith("file:") &&
                                    index !in retainedPages) return@launch
                                resolvedPages[index] = resource
                            }
                            end(index, PrefetchStage.RESOLVING, if (resource != null) ReaderPreparationPhase.COMPLETE
                                else ReaderPreparationPhase.DEFERRED, if (resource == null) "已有下载负责本页" else null)
                            val key = index to PrefetchStage.RESOLVING
                            if (resource == null) {
                                waitingForDownload += index
                                // This is only DownloadStore's local ownership lookup. Revisit it
                                // after the real download settles, without starting a duplicate.
                                retryAfter[key] = if (window.download != currentDownload) monotonicTimeMillis() else
                                    monotonicTimeMillis() + currentBudget.runtime.prefetchRetryBaseSeconds.coerceAtLeast(1).toLong() * 1000L
                            } else {
                                waitingForDownload.remove(index)
                                retryAttempts.remove(key); retryAfter.remove(key); resourceDeferred.remove(key)
                            }
                            resolvedAttempts += index
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (pressure: OutOfMemoryError) {
                            if (resolutionJobs[index] === owned) {
                                failed(index, PrefetchStage.RESOLVING, pressure)
                                resolvedAttempts += index
                            }
                        }
                        catch (failure: Exception) {
                            if (resolutionJobs[index] === owned) {
                                failed(index, PrefetchStage.RESOLVING, failure)
                                resolvedAttempts += index
                            }
                        } finally {
                            if (resolutionJobs[index] === owned) { resolutionJobs.remove(index); resolutionTokens.remove(index)
                                allTickets[index to PrefetchStage.RESOLVING]?.let { tracker?.finish(it) } }
                        }
                    }
                    resolutionJobs[index] = job
                    resolutionTokens[index] = token
                    job.start()
                }
                // When parallel bodies competed for the same bytes, let the nearest
                // affordable replay finish before inviting more optional transfers.
                val replay = budgetDeferred.takeIf { it.isNotEmpty() }?.let { waits ->
                    networkDesired.firstOrNull { index -> index !in originalFinished && !transferring(index) &&
                        resolvedPages[index] != null && waits[index]?.let { it.replayBytes != null && it.fits(byteWindow) } == true }
                }
                val optionalTransfers = transfers() - foreground - promoted
                if (windowReplayPage?.let { it in optionalTransfers } != true) windowReplayPage = null
                val currentWindow = budgetOwner == networkDesired && budgetLimit == window.bytes
                val transferTargets = if (replay == null) networkDesired else setOf(replay)
                for (index in transferTargets) {
                    // A changed capacity still waits for the preceding receipt to settle.
                    if (!writable || !currentWindow || windowReplayPage != null ||
                        replay != null && optionalTransfers.isNotEmpty()) break
                    if (requests.size + scriptRequests.size >= window.parallel || byteWindow.remaining <= 0L) break
                    if (index in originalFinished || transferring(index)) continue
                    val resource = resolvedPages[index] ?: continue
                    // A due retry may have waited for a request slot after clearing finished.
                    // Keep its demand authoritative until this actual dispatch, not just the timer.
                    if (capacityDeferred[index to PrefetchStage.DOWNLOADING]?.let {
                            !experience.canRetryPrefetchCapacity(it)
                        } == true) continue
                    if (pageLimits[index to PrefetchStage.DOWNLOADING]?.limitRaised(window.runtime) == false ||
                        budgetDeferred[index]?.fits(byteWindow) == false) continue
                    val windowBytes = byteWindow
                    if (replay == index) windowReplayPage = index
                    val token = token(index, PrefetchStage.DOWNLOADING)
                    if (sourceId.startsWith("js_") || sourceId == "jmcomic") {
                        val job = requestScope.launch(start = CoroutineStart.LAZY) {
                            val owned = currentCoroutineContext()[Job]
                            try {
                                val local = scriptPrefetch(pages[index], windowBytes, token)
                                currentCoroutineContext().ensureActive()
                                if (scriptRequests[index] !== owned) return@launch
                                if (local != null) {
                                    val cacheKey = readerPageCacheKey(local, headers, sourceId)
                                    val bytes = inspectReaderPreparedArtifacts(context, local, headers, sourceId, cacheKey).originalBytes
                                    currentCoroutineContext().ensureActive()
                                    if (scriptRequests[index] !== owned) return@launch
                                    originalReady(index, local, cacheKey, bytes)
                                    if (bytes != null) originalVerified(index)
                                    // Script/JM receipts already charged the actual transfer or cache hit.
                                    if (windowBytes === byteWindow) accountedOriginals += index
                                    // A recovered script/JM original is complete, not a pending
                                    // resource failure to restart when another budget changes.
                                    val key = index to PrefetchStage.DOWNLOADING
                                    retryAttempts.remove(key); retryAfter.remove(key); resourceDeferred.remove(key)
                                }
                                end(index, PrefetchStage.DOWNLOADING, if (local != null) ReaderPreparationPhase.COMPLETE
                                    else ReaderPreparationPhase.DEFERRED, if (local == null) "原图尚未准备" else null)
                                originalFinished += index
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: ReaderPrefetchDownloadOwned) {
                                if (scriptRequests[index] === owned) {
                                    // Retry enters scriptPrefetch's local ownership lookup first.
                                    // Never bypass the download's frozen route or count this as a
                                    // source failure; its record can finish or disappear later.
                                    end(index, PrefetchStage.DOWNLOADING, ReaderPreparationPhase.DEFERRED,
                                        "已有下载负责本页")
                                    originalFinished += index
                                    retryAfter[index to PrefetchStage.DOWNLOADING] = monotonicTimeMillis() +
                                        currentBudget.runtime.prefetchRetryBaseSeconds.coerceAtLeast(1).toLong() * 1000L
                                }
                            }
                            catch (pressure: OutOfMemoryError) {
                                if (scriptRequests[index] === owned) {
                                    failed(index, PrefetchStage.DOWNLOADING, pressure, windowBytes)
                                    originalFinished += index
                                }
                            }
                            catch (deferred: PrefetchBudgetExceeded) {
                                if (scriptRequests[index] === owned) {
                                    failed(index, PrefetchStage.DOWNLOADING, deferred, windowBytes)
                                    originalFinished += index
                                }
                            } catch (failure: Exception) {
                                if (scriptRequests[index] === owned) {
                                    failed(index, PrefetchStage.DOWNLOADING, failure, windowBytes)
                                    originalFinished += index
                                }
                            } finally {
                                if (scriptRequests[index] === owned) { scriptRequests.remove(index); workTokens.remove(index)
                                    allTickets[index to PrefetchStage.DOWNLOADING]?.let { tracker?.finish(it) } }
                            }
                        }
                        scriptRequests[index] = job
                        workTokens[index] = token
                        job.start()
                        continue
                    }
                    // A canonical source may explicitly supply HTTP image URLs. Do not
                    // discard them after eligibility already admitted them; this does not
                    // downgrade an HTTPS URL or bypass the active source route.
                    if (!resource.url.startsWith("https:") && !resource.url.startsWith("http:")) {
                        end(index, PrefetchStage.DOWNLOADING, ReaderPreparationPhase.DEFERRED, "此来源需进入阅读后准备")
                        allTickets[index to PrefetchStage.DOWNLOADING]?.let { tracker?.finish(it) }
                        originalFinished += index
                        continue
                    }
                    val transfer = ReaderTransferObserver()
                    val request = imageLoader.enqueue(readerImageRequest(context, resource, headers, sourceId)
                        .readerTransferProgress(transfer)
                        .prefetchPriority(windowBytes, resource.sourceRouteId.ifBlank {
                            sourceId.ifBlank { experienceOrigin(resource.url) }
                        }, token)
                        .size(1).memoryCachePolicy(CachePolicy.DISABLED).diskCachePolicy(CachePolicy.ENABLED)
                        .decoderFactory(BlackholeDecoder.Factory()).build())
                    val ownedRequest = ReaderPagePrefetch(request, transfer, token)
                    requests[index] = ownedRequest
                    workTokens[index] = token
                    requestScope.launch {
                        try {
                            val result = request.job.await()
                            currentCoroutineContext().ensureActive()
                            if (requests[index] !== ownedRequest || index !in inspectTargets && !token.isForeground) return@launch
                            if (result is SuccessResult) {
                                val started = monotonicTimeMillis()
                                val diskKey = result.diskCacheKey ?: readerPageCacheKey(resource, headers, sourceId)
                                val artifact = inspectReaderPreparedArtifacts(context, resource, headers, sourceId,
                                    diskKey, previousOriginal = originalStamps[index])
                                currentCoroutineContext().ensureActive()
                                if (requests[index] !== ownedRequest || index !in inspectTargets && !token.isForeground) return@launch
                                originalReady(index, resource, diskKey,
                                    artifact.originalBytes ?: transfer.snapshot().receivedBytes.takeIf { it > 0L })
                                if (artifact.originalPresent == true) {
                                    verifiedOriginals += index
                                    retriedMissingOriginals.remove(index)
                                    artifact.originalStamp?.let { originalStamps[index] = it }
                                    originalVerified(index)
                                }
                                publishOriginalObservation(index, artifact, started)
                                if (result.dataSource != coil3.decode.DataSource.NETWORK) token.ifOptional {
                                    val cachedBytes = artifact.originalBytes
                                    if (cachedBytes != null) windowBytes.acceptCached(cachedBytes)
                                }
                                if (windowBytes === byteWindow) accountedOriginals += index
                                val key = index to PrefetchStage.DOWNLOADING
                                retryAttempts.remove(key); retryAfter.remove(key); resourceDeferred.remove(key)
                                end(index, PrefetchStage.DOWNLOADING, ReaderPreparationPhase.COMPLETE)
                            } else if (result is ErrorResult) {
                                failed(index, PrefetchStage.DOWNLOADING, result.throwable, windowBytes)
                            }
                            originalFinished += index
                        } catch (cancelled: CancellationException) {
                            currentCoroutineContext().ensureActive()
                        } finally {
                            if (requests[index] === ownedRequest) { requests.remove(index); workTokens.remove(index)
                                allTickets[index to PrefetchStage.DOWNLOADING]?.let { tracker?.finish(it) } }
                        }
                    }
                }
                // Inspect existing originals, then warm the exact preview when the decode
                // budget allows it. Unresolved network pages do not occupy decoder slots.
                for (index in targets.decodeOrder) {
                    if (checks.size >= window.decodeParallel) break
                    val retainedPage = retainedPages[index] ?: continue
                    val resource = retainedPage.page
                    val epoch = originalEpochs[index] ?: 0
                    val warmMemory = window.decodeEnabled && index in memoryWindow && hasViewport
                    if (index in checks || (!warmMemory && inspected[index] == epoch) ||
                        now < (deferredChecks[index] ?: 0L)) continue
                    val spread = groups?.let { it.getOrNull(it.indexOfReaderPage(index)) }
                    val width = if (spread?.second != null) {
                        val right = (index == spread.first) == window.rightToLeft
                        window.viewport.spreadSlot(right).width
                    } else window.viewport.width
                    if (warmMemory && width <= 0) continue
                    val size = readerPreviewSize(
                        width,
                        window.viewport.height, maxWidthPx = window.runtime.previewWidthPx,
                        maxHeightPx = window.runtime.previewHeightPx)
                    if (warmMemory && previewChecks[index] == (size to epoch)) continue
                    val token = token(index, PrefetchStage.CHECKING)
                    val check = requestScope.launch(start = CoroutineStart.LAZY) {
                        val owned = currentCoroutineContext()[Job]
                        try {
                            val result = preflightReaderPage(context, resource, headers, sourceId,
                                size.width, size.height, retainedPage.diskCacheKey ?: readerPageCacheKey(resource, headers, sourceId),
                                warmMemory, token)
                            currentCoroutineContext().ensureActive()
                            if (checks[index] !== owned || (originalEpochs[index] ?: 0) != epoch) return@launch
                            result.dimensions?.let {
                                ReaderDimensionCache.put(readerPageCacheKey(pages[index], headers, sourceId), it)
                                dimensionsKnown(index, it)
                            }
                            result.memoryCacheKey?.let { memoryKeys[index] = it }
                            if (result.status == ReaderPagePreflightStatus.READY) pageRecovered(index)
                            end(index, PrefetchStage.CHECKING, when (result.status) {
                                ReaderPagePreflightStatus.READY -> ReaderPreparationPhase.COMPLETE
                                ReaderPagePreflightStatus.UNVERIFIED -> if (warmMemory) ReaderPreparationPhase.DEFERRED else ReaderPreparationPhase.SKIPPED
                                ReaderPagePreflightStatus.DEFERRED -> ReaderPreparationPhase.DEFERRED
                                ReaderPagePreflightStatus.FAILED -> ReaderPreparationPhase.FAILED
                            }, when (result.status) {
                                ReaderPagePreflightStatus.DEFERRED -> "等待可用解码资源"
                                ReaderPagePreflightStatus.FAILED -> result.failure?.let(::readerPrefetchErrorLabel)
                                    ?: "图片预读未完成"
                                else -> null
                            })
                            when (result.status) {
                                ReaderPagePreflightStatus.READY, ReaderPagePreflightStatus.UNVERIFIED,
                                ReaderPagePreflightStatus.FAILED -> {
                                    deferredChecks.remove(index)
                                    inspected[index] = epoch
                                    if (warmMemory) previewChecks[index] = size to epoch
                                    if (result.status == ReaderPagePreflightStatus.FAILED &&
                                        result.failure?.let(::isReaderPrefetchFailure) == true) {
                                        val rejected = result.diskCacheKey?.takeIf { resource.isReaderRemoteImage() }
                                        pageFailed(index, rejected?.let { ReaderPrefetchFailure.CachedOriginal(it) }
                                            ?: ReaderPrefetchFailure.Source)
                                    }
                                }
                                ReaderPagePreflightStatus.DEFERRED -> deferredChecks[index] = monotonicTimeMillis() +
                                    currentBudget.runtime.prefetchRetryBaseSeconds.coerceAtLeast(1).toLong() * 1000L
                            }
                        } catch (cancelled: CancellationException) { throw cancelled }
                        finally { if (checks[index] === owned) { checks.remove(index); checkTokens.remove(index)
                            allTickets[index to PrefetchStage.CHECKING]?.let { tracker?.finish(it) } } }
                    }
                    checks[index] = check
                    checkTokens[index] = token
                    check.start()
                }
            }
        } finally {
            progressSampler.cancel()
            artifactSampler.cancel()
            tracker?.close(owner)
            val pendingResolutions = resolutionJobs.values.toList()
            resolutionJobs.clear()
            pendingResolutions.forEach { it.cancel() }
            val pendingChecks = checks.values.toList()
            checks.clear()
            pendingChecks.forEach { it.cancel() }
            val scriptPending = scriptRequests.values.toList()
            scriptRequests.clear()
            scriptPending.forEach { it.cancel() }
            val pendingRequests = requests.values.toList()
            requests.clear()
            pendingRequests.forEach { it.request.dispose() }
        }
    }
}

private fun readerImageRequest(context: dev.mangaflow.platform.PlatformContext, page: Page, headers: Map<String, String>, sourceId: String = ""): ImageRequest.Builder =
    readerPageRequest(context, page, headers, sourceId)

@Composable
private fun ReaderPage(
    page: Page,
    headers: Map<String, String>,
    sourceId: String = "",
    resolvePage: ReaderPageResolver,
    retryPage: ReaderPageResolver,
    observePageTransfer: (Page) -> Flow<DownloadProgress?>,
    paged: Boolean,
    pagedAlignment: Alignment = Alignment.Center,
    trimMargins: Boolean = false,
    singleCamera: ZoomableState? = null,
    spreadViewport: ReaderSpreadViewport? = null,
    onTap: () -> Unit,
    onShowControls: () -> Unit,
    sourceName: String,
    pageCount: Int,
    foreground: Color,
    sourceAlternatives: List<ChapterVariant> = emptyList(),
    readySourceVariants: Map<String, ReaderSourceStandby> = emptyMap(),
    prefetchFailure: ReaderPrefetchFailure? = null,
    onQuickSwitch: (ChapterVariant) -> Unit = {},
    onMoreSources: (ReaderPageReplacement?, Rect?) -> Unit,
    onRepairPage: () -> Unit = {},
    externalRetrySerial: Int = 0,
    onLoadChanged: (Boolean) -> Unit,
    onComposed: (Boolean) -> Unit = {},
    prefetch: ReaderPagePrefetch? = null,
    knownDimensions: IntSize? = null,
    onDimensionsKnown: (IntSize) -> Unit = {},
    deferResize: () -> Boolean = { false },
    visibleWindow: () -> VerticalPageWindow? = { null },
    isVisible: () -> Boolean,
    onLayoutReady: (IntSize?) -> Unit = {},
    onChapterSwipeReadyChanged: (Boolean) -> Unit = {},
    onLoadFailed: (Boolean) -> Unit = {},
) {
    val repair = LocalReaderPageRepair.current
    val repairController = repair?.controller
    val replacement = repair?.state?.replacements?.get(page.index)
    val effectivePage = replacement?.page ?: page
    val effectiveHeaders = if (effectivePage.sourceRouteId.isNotBlank()) emptyMap() else replacement?.headers ?: headers
    val effectiveSource = effectivePage.sourceRouteId.ifBlank { replacement?.variant?.sourceId ?: sourceId }
    // Stable owners keep recomposition from cancelling an existing request or transfer observer.
    val effectiveResolve: ReaderPageResolver = remember(page, repairController, replacement, resolvePage) {
        if (replacement == null || repairController == null)
            { input, bytes -> resolvePage(input, bytes).also { repairController?.primaryResource(page.index, page, it) } }
        else { _, bytes -> repairController.resolveReplacement(replacement, false, bytes) }
    }
    val effectiveRetry: ReaderPageResolver = remember(page, repairController, replacement, retryPage) {
        if (replacement == null || repairController == null)
            { input, bytes -> retryPage(input, bytes).also { repairController?.primaryResource(page.index, page, it) } }
        else { _, bytes -> repairController.resolveReplacement(replacement, true, bytes) }
    }
    val effectiveTransfer: (Page) -> Flow<DownloadProgress?> = remember(repairController, replacement, observePageTransfer) {
        if (replacement == null || repairController == null) observePageTransfer
        else { _ -> repairController.observeTransfer(replacement) }
    }
    DisposableEffect(page.index, repair?.controller, replacement) {
        val release = repair?.onRescue
        onDispose { release?.invoke(page.index, false) }
    }
    Box(if (paged) Modifier.fillMaxSize() else Modifier.fillMaxWidth()) {
        // The primary preparation ledger must never report a backup's bytes as primary cache hits.
        CompositionLocalProvider(LocalReaderPreparationTracker provides
            if (replacement == null) LocalReaderPreparationTracker.current else null) {
            ReaderPageImage(effectivePage, effectiveHeaders, effectiveSource, effectiveResolve, effectiveRetry,
                effectiveTransfer, paged, pagedAlignment, onTap, onShowControls,
                replacement?.variant?.sourceName ?: sourceName, pageCount, foreground,
                sourceAlternatives, readySourceVariants, prefetchFailure.takeIf { replacement == null },
                onQuickSwitch, { anchor -> onMoreSources(replacement, anchor) }, onRepairPage, externalRetrySerial,
                allowManualCacheRefresh = replacement == null,
                onLoadChanged = { ready ->
                    if (ready) {
                        repair?.onRescue?.invoke(page.index, false)
                        if (replacement == null) repair?.controller?.succeeded(page.index)
                    }
                    onLoadChanged(ready)
                },
                onComposed = onComposed,
                prefetch = prefetch.takeIf { replacement == null },
                knownDimensions = knownDimensions.takeIf { replacement == null },
                onDimensionsKnown = { dimensions -> if (replacement == null) onDimensionsKnown(dimensions) },
                deferResize = deferResize, visibleWindow = visibleWindow, isVisible = isVisible,
                onLayoutReady = onLayoutReady, onChapterSwipeReadyChanged = onChapterSwipeReadyChanged,
                onLoadFailed = onLoadFailed,
                logicalPageIndex = page.index, spreadViewport = spreadViewport, trimMargins = trimMargins,
                singleCamera = singleCamera,
                onSourceFailure = { failure ->
                    if (replacement == null && failure != null && isReaderPrefetchFailure(failure)) {
                        repair?.controller?.failed(page.index)
                        if (isVisible()) repair?.controller?.recover(page.index)
                    }
                    repair?.onRescue?.invoke(page.index, isVisible())
                },
                onSlowWaiting = { waiting -> repair?.onRescue?.invoke(page.index, waiting && isVisible()) },
            )
        }
        if (replacement != null && repair != null) {
            TextButton(onClick = { repair.controller.select(page.index, replacement.variant) },
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).heightIn(min = 44.dp)) {
                ChapterSourceLogo(replacement.variant.sourceId, replacement.variant.sourceName, Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text("补 ${page.index + 1}", fontSize = 11.sp, color = foreground)
            }
        }
    }
}

// Keep this cache group out of the viewport's large Compose lambda. In the Windows
// package its inlined branch emitted an invalid JVM stack frame before any page I/O.
@Composable
private fun rememberReaderPageRequest(
    resource: Page?,
    headers: Map<String, String>,
    attempt: ReaderLoadAttempt,
    previewSize: IntSize,
    build: (Page) -> ImageRequest,
): ImageRequest? = remember(resource, headers, attempt, previewSize) {
    resource?.let(build)
}

@Composable
private fun ReaderPageImage(
    page: Page,
    headers: Map<String, String>,
    sourceId: String = "",
    resolvePage: ReaderPageResolver,
    retryPage: ReaderPageResolver,
    observePageTransfer: (Page) -> Flow<DownloadProgress?>,
    paged: Boolean,
    pagedAlignment: Alignment = Alignment.Center,
    onTap: () -> Unit,
    onShowControls: () -> Unit,
    sourceName: String,
    pageCount: Int,
    foreground: Color,
    sourceAlternatives: List<ChapterVariant> = emptyList(),
    readySourceVariants: Map<String, ReaderSourceStandby> = emptyMap(),
    prefetchFailure: ReaderPrefetchFailure? = null,
    onQuickSwitch: (ChapterVariant) -> Unit = {},
    onMoreSources: (Rect?) -> Unit = {},
    onRepairPage: () -> Unit = {},
    externalRetrySerial: Int = 0,
    allowManualCacheRefresh: Boolean,
    onLoadChanged: (Boolean) -> Unit,
    onComposed: (Boolean) -> Unit = {},
    prefetch: ReaderPagePrefetch? = null,
    knownDimensions: IntSize? = null,
    onDimensionsKnown: (IntSize) -> Unit = {},
    deferResize: () -> Boolean = { false },
    visibleWindow: () -> VerticalPageWindow? = { null },
    isVisible: () -> Boolean,
    onLayoutReady: (IntSize?) -> Unit = {},
    onChapterSwipeReadyChanged: (Boolean) -> Unit = {},
    logicalPageIndex: Int = page.index,
    spreadViewport: ReaderSpreadViewport? = null,
    trimMargins: Boolean = false,
    singleCamera: ZoomableState? = null,
    onLoadFailed: (Boolean) -> Unit,
    onSourceFailure: (Throwable?) -> Unit = {},
    onSlowWaiting: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val preparationTracker = LocalReaderPreparationTracker.current
    val enhancementPresentation = LocalReaderEnhancementPresentation.current
    val enhancementSources = LocalReaderEnhancementSources.current
    val imageRangeOwner = LocalReaderCacheRangeOwner.current
    val imageRangeStore = remember(context) { dev.mangaflow.storage.StorageCacheStore.get(context) }
    val experience = remember(context) { ExperiencePolicyStore.get(context) }
    val imageRuntime by remember(experience) { experience.state.map { it.runtime }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(initialValue = experience.state.value.runtime)
    val density = LocalDensity.current
    val screenHeight = LocalMangaWindow.current.height
    // Request callbacks retain their own page/URL owner even if a later manifest replaces this slot.
    val loadChanged = onLoadChanged
    val loadFailed = onLoadFailed
    val resolve by rememberUpdatedState(resolvePage)
    val retrySource by rememberUpdatedState(retryPage)
    val composed by rememberUpdatedState(onComposed)
    val dimensionsMeasured by rememberUpdatedState(onDimensionsKnown)
    val resizeDeferred by rememberUpdatedState(deferResize)
    val layoutReady by rememberUpdatedState(onLayoutReady)
    val chapterSwipeReadyChanged by rememberUpdatedState(onChapterSwipeReadyChanged)
    val visible by rememberUpdatedState(isVisible)
    val pageVisible by remember { derivedStateOf { visible() } }
    val sourceFailure by rememberUpdatedState(onSourceFailure)
    val slowWaiting by rememberUpdatedState(onSlowWaiting)
    LaunchedEffect(pageVisible) { if (!pageVisible) slowWaiting(false) }
    // Lazy layout recycling must not collapse a measured page back to its placeholder height.
    val originalCacheIdentity = remember(page, headers, sourceId) { readerPageCacheKey(page, headers, sourceId) }
    val cachedDimensions = remember(originalCacheIdentity) { ReaderDimensionCache.get(originalCacheIdentity) }
    var aspect by rememberSaveable(originalCacheIdentity) { mutableFloatStateOf(
        (knownDimensions ?: cachedDimensions)?.readerAspectRatio()
            ?: if (page.width > 0 && page.height > 0) page.width.toFloat() / page.height else 0.7f) }
    var hasDimensions by rememberSaveable(originalCacheIdentity) {
        mutableStateOf(knownDimensions != null || cachedDimensions != null || (page.width > 0 && page.height > 0))
    }
    var observedDimensions by remember(originalCacheIdentity) { mutableStateOf<IntSize?>(null) }
    var measuredSize by remember { mutableStateOf(IntSize.Zero) }
    var reload by remember(originalCacheIdentity) { mutableIntStateOf(0) }
    var manualCacheRefreshReload by remember(originalCacheIdentity) { mutableIntStateOf(-1) }
    LaunchedEffect(enhancementPresentation?.controller, logicalPageIndex, reload) {
        if (reload > 0) enhancementPresentation?.controller?.invalidate(logicalPageIndex)
    }
    var fileRecoveryAttempted by remember(originalCacheIdentity) { mutableStateOf(false) }
    var failedMaterializedUrl by remember(originalCacheIdentity) { mutableStateOf<String?>(null) }
    // Latch an exact rejected original only when this page is visible. Optional network
    // failures cannot cancel a foreground load or bypass an already usable local copy.
    val rejectedCacheKey = (prefetchFailure as? ReaderPrefetchFailure.CachedOriginal)?.key
    var bypassPrefetchCache by remember(originalCacheIdentity) { mutableStateOf<String?>(null) }
    val prefetchCacheRecovery = remember(originalCacheIdentity) { ReaderPrefetchCacheRecovery() }
    val attempt = remember(page, headers, sourceId, reload, bypassPrefetchCache) { ReaderLoadAttempt() }
    val transferObserver = remember(attempt) { ReaderTransferObserver() }
    var transportProgress by remember(attempt) { mutableStateOf(transferObserver.snapshot()) }
    val latestPrefetch by rememberUpdatedState(prefetch)
    var pendingPrefetch by remember(attempt) { mutableStateOf<ReaderPagePrefetch?>(null) }
    var handoffCaptured by remember(attempt) { mutableStateOf(false) }
    val attemptPrefetch = pendingPrefetch.takeIf { reload == 0 }
    var joiningPrefetch by remember(attempt) { mutableStateOf(false) }
    var preparationTicket by remember(attempt, preparationTracker) { mutableStateOf<Long?>(null) }
    val preparationWork = remember(attempt, preparationTracker) {
        PrefetchWork(experience::wakeAdmissions, observe = { snapshot ->
            preparationTicket?.let {
                preparationTracker?.observe(page.index, it, snapshot)
                preparationTracker?.transfer(page.index, it, snapshot)
            }
        })
    }
    DisposableEffect(attempt, preparationTracker) {
        onDispose { preparationTicket?.let { preparationTracker?.finish(it) } }
    }
    LaunchedEffect(attempt, pageVisible) {
        if (pageVisible && attempt.acceptsResult) {
            preparationTicket = preparationTracker?.begin(page.index, PrefetchStage.QUEUED)
            preparationWork.promote()
            if (!handoffCaptured) {
                // A composed future page may acquire a prefetch after its first composition.
                // Freeze the exact request at first visibility, including explicit retry settlement.
                pendingPrefetch = latestPrefetch
                joiningPrefetch = pendingPrefetch != null
                if (reload == 0) pendingPrefetch?.work?.promote()
                handoffCaptured = true
            }
        } else {
            preparationTicket?.let { preparationTracker?.finish(it) }
            preparationTicket = null
        }
    }
    var handedOffPrefetchProgress by remember(attempt) { mutableStateOf<ReaderTransferSnapshot?>(null) }
    var error by remember(attempt) { mutableStateOf<String?>(null) }
    var failedDirectOriginal by remember(attempt) { mutableStateOf(false) }
    var loading by remember(attempt) { mutableStateOf(true) }
    var automaticRetries by remember(originalCacheIdentity) { mutableIntStateOf(0) }
    var retryPending by remember(attempt) { mutableStateOf(false) }
    val remoteOriginal = page.sourceImageToken.isNotEmpty() || page.url.startsWith("https:") || page.url.startsWith("http:")
    fun queueImageRetry(failure: Throwable? = null): Boolean {
        if (!remoteOriginal || !pageVisible || !attempt.acceptsResult || automaticRetries >= 2 ||
            failure != null && !canRetryReaderImage(failure)) return false
        attempt.stopped = true
        retryPending = true
        error = null
        loading = true
        return true
    }
    LaunchedEffect(attempt, retryPending, pageVisible) {
        if (!retryPending || !pageVisible) return@LaunchedEffect
        delay(if (automaticRetries == 0) 400L else 1_000L)
        if (attempt.active && retryPending && visible()) {
            automaticRetries++
            reload++
        }
    }
    LaunchedEffect(attempt, pageVisible, loading, error) {
        loadFailed(pageVisible && !loading && error != null)
    }
    var slowLoading by remember(attempt) { mutableStateOf(false) }
    var recoveryStage by remember(attempt) { mutableStateOf(PrefetchStage.QUEUED) }
    var recoveryWait by remember(attempt) { mutableStateOf<String?>(null) }
    LaunchedEffect(attempt, pageVisible, slowLoading) {
        if (pageVisible && slowLoading) slowWaiting(true)
    }
    var waitClock by remember(attempt) { mutableStateOf<TimeMark?>(null) }
    var resolvedPage by remember(attempt) { mutableStateOf<Page?>(null) }
    // A local image can decode while the old remote job is still settling. Both long-lived
    // samplers must follow the same live wait condition as the image and recovery controls.
    val localDecode by remember(attempt) { derivedStateOf { resolvedPage?.url?.startsWith("file:") == true } }
    val awaitingPrefetch by remember(attempt) { derivedStateOf { joiningPrefetch && !localDecode } }
    var loadedImage by remember(originalCacheIdentity, reload) { mutableStateOf<LoadedReaderImage?>(null) }
    val pageTransfer by rememberReaderPageTransfer(attempt, page, observePageTransfer,
        enabled = pageVisible && loading && error == null && resolvedPage == null)
    LaunchedEffect(attempt, pageVisible, handoffCaptured, loading) {
        if (!pageVisible || !handoffCaptured) return@LaunchedEffect
        if (!loading) {
            preparationTracker?.handoff(page.index, false)
            return@LaunchedEffect
        }
        while (true) {
            val value = if (awaitingPrefetch) attemptPrefetch?.work?.snapshot() else preparationWork.snapshot()
            val ticket = preparationTicket
            if (value != null && ticket != null) {
                preparationTracker?.observe(page.index, ticket, value)
                preparationTracker?.transfer(page.index, ticket, value)
            }
            if (ticket != null && !awaitingPrefetch && resolvedPage == null)
                pageTransfer?.let { preparationTracker?.download(page.index, ticket, it) }
            preparationTracker?.handoff(page.index, awaitingPrefetch)
            preparationTracker?.sample()
            delay(250L)
        }
    }
    DisposableEffect(attempt) {
        onDispose { attempt.active = false; loadFailed(false) }
    }
    LaunchedEffect(rejectedCacheKey, attempt, pageVisible, resolvedPage) {
        val resolved = resolvedPage
        if (rejectedCacheKey != null && pageVisible && attempt.acceptsResult && loadedImage == null &&
            bypassPrefetchCache == null && resolved != null && resolved.isReaderRemoteImage() &&
            readerPageCacheKey(resolved, headers, sourceId) == rejectedCacheKey) {
            attempt.stopped = true
            bypassPrefetchCache = rejectedCacheKey
        }
    }
    // Capture finishes in a separate effect after first visibility. Start this sampler in the
    // same composition as the join, so it sees that exact request even on a fast page turn.
    LaunchedEffect(attempt, pageVisible, handoffCaptured, loading, error) {
        slowLoading = false
        // Composition can prepare an offscreen page; only a visible foreground wait owns this deadline.
        if (pageVisible && handoffCaptured && loading && error == null && attempt.acceptsResult) {
            val visibleSince = TimeSource.Monotonic.markNow()
            val visibleAt = monotonicTimeMillis()
            val initialPrefetch = if (awaitingPrefetch) attemptPrefetch?.transfer?.snapshot() else null
            var observedPrefetchBytes = initialPrefetch?.receivedBytes ?: 0L
            var observedPrefetchAt = initialPrefetch?.lastProgressAt
            var inheritedProgressAt: Long? = null
            waitClock = visibleSince
            while (pageVisible && loading && error == null && attempt.acceptsResult) {
                val transport = transferObserver.snapshot()
                val inherited = when {
                    localDecode -> {
                        inheritedProgressAt = null
                        null
                    }
                    awaitingPrefetch -> attemptPrefetch?.transfer?.snapshot()
                    else -> handedOffPrefetchProgress
                }
                // Headers and bytes received before this page became visible cannot renew its
                // clock. Only this exact promoted request's later positive body writes count.
                if (inherited != null) {
                    val latest = inherited.lastProgressAt
                    if (latest != null && latest >= visibleAt &&
                        (inherited.receivedBytes > observedPrefetchBytes || latest != observedPrefetchAt))
                        inheritedProgressAt = maxOf(inheritedProgressAt ?: latest, latest)
                    observedPrefetchBytes = inherited.receivedBytes
                    observedPrefetchAt = inherited.lastProgressAt
                }
                // The final body write can renew the idle clock once. A finished or failed
                // prefetch must not keep showing its bytes as the new foreground transfer.
                transportProgress = if (awaitingPrefetch && transport.receivedBytes == 0L && inherited != null)
                    inherited else transport
                val observed = if (awaitingPrefetch) attemptPrefetch?.work?.snapshot() else preparationWork.snapshot()
                recoveryStage = observed?.stage ?: PrefetchStage.QUEUED
                recoveryWait = observed?.takeIf { !it.admitted && !it.settled }?.wait?.reason?.let(::preparationWaitLabel)
                val latestByte = listOfNotNull(transport.lastProgressAt, inheritedProgressAt).maxOrNull()
                val idle = attempt.idleMillis(visibleSince, latestByte)
                val recovery = experience.state.value.recovery
                val waitLimit = recovery.imageTimeoutSeconds.coerceAtLeast(1).toLong() * 1000L
                slowLoading = idle >= recovery.slowLoadSeconds.coerceAtLeast(1).toLong() * 1000L
                if (idle >= waitLimit) {
                    // Stop only this page's captured optional Coil transfer. Its owner
                    // retains the request and permits until cancellation settles.
                    if (awaitingPrefetch) pendingPrefetch?.request?.dispose()
                    val sourceTimeout = !localDecode && readerTimeoutIsSource(observed, pageTransfer)
                    if (sourceTimeout && queueImageRetry()) break
                    attempt.stopped = true
                    error = if (sourceTimeout) "本页连接超时" else "本页准备等待超时"
                    sourceFailure(if (sourceTimeout)
                        IllegalStateException("本页连接超时") else null)
                    preparationTicket?.let { preparationTracker?.end(page.index, it, preparationWork.snapshot().stage,
                        if (sourceTimeout) ReaderPreparationPhase.FAILED else ReaderPreparationPhase.DEFERRED,
                        if (sourceTimeout) "本页连接超时" else "等待可用资源超时") }
                    loading = false
                    loadChanged(false)
                    break
                }
                delay(minOf(1_000L, waitLimit - idle))
            }
        }
    }
    fun restartPage(refreshOriginal: Boolean) {
        retryPending = false
        automaticRetries = 0
        attempt.stopped = true
        if (refreshOriginal) manualCacheRefreshReload = reload + 1
        reload++
    }
    var previousRetrySerial by remember(originalCacheIdentity) { mutableIntStateOf(externalRetrySerial) }
    LaunchedEffect(externalRetrySerial) {
        if (externalRetrySerial > previousRetrySerial) {
            // Retrying a failed page through its source or keyboard action should not
            // decode the same suspect bytes again. A healthy page still uses its cache.
            restartPage(refreshOriginal = error != null && failedDirectOriginal)
        }
        previousRetrySerial = externalRetrySerial
    }
    var detailStatus by remember(originalCacheIdentity, reload) { mutableStateOf<ReaderDetailStatus?>(null) }
    var detailRetry by remember(originalCacheIdentity, reload) { mutableIntStateOf(0) }
    LaunchedEffect(attempt, attempt.stopped, pageVisible, handoffCaptured) {
        if (!attempt.acceptsResult || !pageVisible || !handoffCaptured || resolvedPage != null) return@LaunchedEffect
        loadChanged(false)
        loading = true
        error = null
        resolvedPage = null
        try {
            failedMaterializedUrl?.let { discardFailedScriptImage(context, it) }
            failedMaterializedUrl = null
            val receiveBytes: (Long) -> Unit = { count -> if (attempt.acceptsResult) transferObserver.onBytes(count) }
            val resource = withContext(ReaderPreparationWorkContext(preparationWork)) {
                if (reload > 0) retrySource(page, receiveBytes) else resolve(page, receiveBytes)
            }
            preparationTicket?.let { preparationTracker?.end(page.index, it, PrefetchStage.RESOLVING, ReaderPreparationPhase.COMPLETE) }
            currentCoroutineContext().ensureActive()
            if (!attempt.acceptsResult) return@LaunchedEffect
            // Start the image immediately; original-size IO can finish alongside its decode.
            resolvedPage = resource
            if (localDecode) {
                handedOffPrefetchProgress = null
                transportProgress = transferObserver.snapshot()
                preparationTracker?.handoff(page.index, false)
            }
            readerImageDimensions(SingletonImageLoader.get(imagePlatformContext(context)), resource,
                diskCacheKey = readerPageCacheKey(resource, headers, sourceId),
                originalPage = page.takeIf { reload == 0 || resource.url == page.url },
                originalCacheIdentity = originalCacheIdentity, runtime = experience.state.value.runtime)?.let {
                currentCoroutineContext().ensureActive()
                if (attempt.acceptsResult) {
                    observedDimensions = it
                    dimensionsMeasured(it)
                }
            }
        } catch (failure: Exception) {
            // A download generation change rejects this attempt while the visible page is
            // still active. Leave its retry control available without counting a source failure.
            currentCoroutineContext().ensureActive()
            // Retry through the same resolver used by “重试本页”, after the old attempt ends.
            if (attempt.acceptsResult && (failure is CancellationException || !queueImageRetry(failure))) {
                loading = false
                error = failure.message ?: "图片暂时无法读取"
                if (failure !is CancellationException) sourceFailure(failure)
                preparationTicket?.let { preparationTracker?.end(page.index, it, preparationWork.snapshot().stage,
                    if (isReaderPrefetchFailure(failure)) ReaderPreparationPhase.FAILED else ReaderPreparationPhase.DEFERRED,
                    readerPrefetchErrorLabel(failure)) }
            }
        }
    }
    // A decoded preview may guide layout if header parsing is unavailable. It is never
    // published as an original-file measurement or passed to the original tile decoder.
    val layoutDimensions = knownDimensions ?: observedDimensions ?: cachedDimensions ?: loadedImage?.previewSize
    LaunchedEffect(layoutDimensions) {
        val size = layoutDimensions ?: return@LaunchedEffect
        val measuredAspect = size.readerAspectRatio()
        if (!paged && measuredAspect != aspect) {
            // Do not move the scroll anchor when original dimensions arrive during a drag/fling.
            snapshotFlow { resizeDeferred() }.first { deferred -> !deferred }
        }
        aspect = measuredAspect
        hasDimensions = true
    }
    LaunchedEffect(attempt, pendingPrefetch, attempt.stopped, handoffCaptured) {
        if (!attempt.acceptsResult || !handoffCaptured) return@LaunchedEffect
        val oldPrefetch = pendingPrefetch
        if (oldPrefetch != null) {
            // An explicit retry owns a fresh request after this exact old transfer releases.
            if (reload > 0) oldPrefetch.request.dispose()
            try {
                // This suspends only this page's handoff; other prefetch jobs keep their own lanes.
                // Join completion, including cancellation cleanup, before permitting the
                // replacement image request. Never infer owner release from dispose().
                oldPrefetch.request.job.join()
                currentCoroutineContext().ensureActive()
                if (!attempt.acceptsResult) return@LaunchedEffect
                // Optional failure only releases the handoff. The foreground image request reports its own result.
            } catch (cancelled: CancellationException) {
                // A superseded background prefetch may be cancelled while this page is still active.
                currentCoroutineContext().ensureActive()
            }
        }
        if (!attempt.acceptsResult) return@LaunchedEffect
        if (!localDecode) {
            handedOffPrefetchProgress = attemptPrefetch?.transfer?.snapshot()
            transportProgress = transferObserver.snapshot()
        }
        joiningPrefetch = false
    }
    DisposableEffect(originalCacheIdentity) {
        val releaseLoad = onLoadChanged
        composed(true)
        onDispose { composed(false); releaseLoad(false) }
    }
    BoxWithConstraints(if (paged) Modifier.fillMaxSize() else Modifier.fillMaxWidth()) {
        val viewportWidthPx = with(density) { maxWidth.roundToPx() }
        val decodeViewport = readerDecodeViewport(viewportWidthPx, with(density) { screenHeight.roundToPx() })
        val previewSize = readerPreviewSize(decodeViewport.width, decodeViewport.height,
            maxWidthPx = imageRuntime.previewWidthPx, maxHeightPx = imageRuntime.previewHeightPx)
        val currentPreviewSize by rememberUpdatedState(previewSize)
        val resource = resolvedPage
        val resolvedImage = loadedImage?.takeIf { it.attempt === attempt && it.resource == resource }
        val resolvedCacheKey = remember(resource, resolvedImage?.diskCacheKey, headers, sourceId) {
            resource?.let { resolvedImage?.diskCacheKey ?: readerPageCacheKey(it, headers, sourceId) }
        }
        val enhancementController = enhancementPresentation?.controller
        val enhancementSource = remember(resolvedImage, originalCacheIdentity, resolvedCacheKey) {
            if (resolvedImage != null && resolvedCacheKey != null)
                ReaderEnhancementSourceReceipt(originalCacheIdentity, resolvedCacheKey) else null
        }
        DisposableEffect(enhancementSources, logicalPageIndex, enhancementSource) {
            if (enhancementSource != null) enhancementSources?.set(logicalPageIndex, enhancementSource)
            onDispose {
                if (enhancementSource != null && enhancementSources?.get(logicalPageIndex) === enhancementSource)
                    enhancementSources?.remove(logicalPageIndex)
            }
        }
        val request = rememberReaderPageRequest(resource?.takeIf { decodeViewport.width > 0 && decodeViewport.height > 0 },
            headers, attempt, previewSize,
            build = @DontMemoize { requested ->
                val previousPixels = { loadedImage?.resizedPlaceholder(attempt, requested, previewSize) }
                val rejected = bypassPrefetchCache != null && requested.isReaderRemoteImage() &&
                    readerPageCacheKey(requested, headers, sourceId) == bypassPrefetchCache
                // A direct original can still resolve to the same URL after a user retry. Keep
                // that request's identity and route, but do not decode the same cached bytes again.
                val directOriginal = allowManualCacheRefresh && requested.url == page.url &&
                    (requested.url.startsWith("https:") || requested.url.startsWith("http:")) &&
                    requested.hasInspectableReaderOriginal(sourceId)
                val manualCacheRefresh = directOriginal && reload == manualCacheRefreshReload
                readerImageRequest(context, requested, headers, sourceId)
                .readerTransferProgress(transferObserver)
                .readerPreparationWork(preparationWork)
                .apply {
                    // Retry a suspect cached original until a foreground network decode succeeds.
                    // Never evict a key that another visible request may already have replaced.
                    if (platformKind == PlatformKind.DESKTOP) {
                        placeholder { previousPixels() }
                        error { previousPixels() }
                    }
                    if (manualCacheRefresh || (rejected && !prefetchCacheRecovery.recovered)) {
                        diskCachePolicy(CachePolicy.WRITE_ONLY)
                        memoryCachePolicy(CachePolicy.DISABLED)
                    }
                }
                // The preview need only fit this viewport. Telephoto keeps the original
                // disk file for full-quality visible tiles and pinch zoom.
                .size(previewSize.width, previewSize.height)
                .scale(Scale.FIT)
                .crossfade(false)
                .listener(
                    onStart = {
                        if (attempt.acceptsResult && currentPreviewSize == previewSize && loadedImage == null) {
                            loading = true; error = null; loadChanged(false)
                        }
                    },
                    onSuccess = { _, result -> if (attempt.acceptsResult && currentPreviewSize == previewSize) {
                        val width = result.image.width
                        val height = result.image.height
                        if (width > 0 && height > 0) {
                            automaticRetries = 0
                            failedDirectOriginal = false
                            loadedImage = LoadedReaderImage(result.diskCacheKey, IntSize(width, height), previewSize,
                                result.memoryCacheKey, attempt, requested,
                                result.image.takeIf { platformKind == PlatformKind.DESKTOP })
                        }
                        loading = false
                        if (width > 0 && height > 0 && result.dataSource == coil3.decode.DataSource.NETWORK) {
                            if (rejected) prefetchCacheRecovery.recovered = true
                            if (manualCacheRefresh) manualCacheRefreshReload = -1
                        }
                        loadChanged(true)
                    } },
                    onError = failed@{ _, result -> if (attempt.acceptsResult && currentPreviewSize == previewSize) {
                        if (previousPixels() != null) {
                            loading = false
                            return@failed
                        }
                        loadChanged(false)
                        if (isReaderAdmissionDeferred(result.throwable)) {
                            // A resource wait must not trigger missing-file recovery or
                            // source failure. Keep the original; retry remains explicit.
                            loading = false
                            error = "本页资源等待超时，请重试"
                            preparationTicket?.let { preparationTracker?.end(page.index, it,
                                PrefetchStage.CHECKING, ReaderPreparationPhase.DEFERRED, error) }
                        } else if (requested.localArtifactGeneration.isNotBlank()) {
                            loading = false
                            error = LOCAL_DOWNLOADED_IMAGE_UNAVAILABLE
                        } else if (requested.url.startsWith("file:") &&
                            (page.isReaderRemoteImage() || page.sourceImageToken.isNotEmpty()) && !fileRecoveryAttempted) {
                            // Files can be removed by the download screen while this image is visible.
                            // Recover just this image from its retained source address.
                            fileRecoveryAttempted = true
                            failedMaterializedUrl = requested.url
                            loadedImage = null
                            attempt.stopped = true
                            reload++
                        } else if (queueImageRetry(result.throwable)) {
                            if (requested.url.startsWith("file:")) failedMaterializedUrl = requested.url
                        } else {
                            loading = false
                            error = readerPrefetchErrorLabel(result.throwable)
                            val actualFailure = isReaderPrefetchFailure(result.throwable)
                            failedDirectOriginal = directOriginal && actualFailure
                            sourceFailure(result.throwable)
                            preparationTicket?.let { ticket ->
                                preparationTracker?.end(page.index, ticket, preparationWork.snapshot().stage,
                                    if (actualFailure) ReaderPreparationPhase.FAILED else ReaderPreparationPhase.DEFERRED, error)
                            }
                        }
                    } },
                )
                .build()
            },
        )
        LaunchedEffect(resource, attempt, resolvedImage != null, resolvedCacheKey, enhancementController, imageRangeOwner) {
            if (resolvedImage == null || resource == null || resolvedCacheKey == null || !attempt.acceptsResult) return@LaunchedEffect
            enhancementController?.originalReady(logicalPageIndex, resource, headers, sourceId, resolvedCacheKey)
            imageRangeOwner?.let { imageRangeStore.registerReadingResource(it, logicalPageIndex, resource, resolvedCacheKey) }
            readerImageDimensions(SingletonImageLoader.get(imagePlatformContext(context)), resource, resolvedCacheKey,
                originalPage = page.takeIf { reload == 0 || resource.url == page.url }, refresh = true,
                originalCacheIdentity = originalCacheIdentity, runtime = experience.state.value.runtime)?.let { size ->
                observedDimensions = size
                dimensionsMeasured(size)
            }
        }
        LaunchedEffect(attempt, resource, resolvedImage, resolvedCacheKey, pageVisible, previewSize, enhancementController) {
            if (!pageVisible || resource == null || resolvedCacheKey == null) return@LaunchedEffect
            var originalStamp: ReaderOriginalStamp? = null
            var hadOriginal = false
            while (attempt.acceptsResult) {
                val started = monotonicTimeMillis()
                val interval = experience.state.value.runtime.cacheSampleSeconds.coerceAtLeast(1).toLong() * 1000L
                val artifact = inspectReaderPreparedArtifacts(context, resource, headers, sourceId,
                    resolvedCacheKey, resolvedImage?.takeIf { it.requestedSize == previewSize }?.memoryCacheKey,
                    previousOriginal = originalStamp)
                if (attempt.acceptsResult && pageVisible && resolvedPage == resource) {
                    // A memory preview can precede the original returning to disk. Wake its waiting
                    // enhancement exactly when the existing reader observes those bytes again.
                    if (artifact.originalPresent == true && (!hadOriginal || artifact.originalStamp != originalStamp) &&
                        (resolvedCacheKey != rejectedCacheKey || prefetchCacheRecovery.recovered)) {
                        enhancementController?.originalReady(logicalPageIndex, resource, headers, sourceId, resolvedCacheKey)
                    }
                    artifact.originalPresent?.let { hadOriginal = it }
                    originalStamp = artifact.originalStamp
                    preparationTracker?.artifact(page.index, artifact.originalPresent, artifact.originalBytes, artifact.previewResident,
                        freshnessMillis = (interval + monotonicTimeMillis() - started) * 2L, startedAt = started)
                    preparationTracker?.sample()
                }
                delay(interval)
            }
        }
        val imageError = error
        val pendingRecovery = loading && imageError == null
        val naturalHeight = maxWidth / aspect
        val naturalHeightPx = with(density) { naturalHeight.roundToPx() }
        val pendingAspect = layoutDimensions?.readerAspectRatio()
        if (!paged) {
            val readySize = measuredSize.takeIf {
                hasDimensions && (pendingAspect == null || pendingAspect == aspect) &&
                    it.width == viewportWidthPx && it.height == naturalHeightPx && it.width > 0 && it.height > 0
            }
            SideEffect { layoutReady(readySize) }
        }
        // Vertical reading uses one continuous scroll surface for pages and long strips.
        val pageModifier = if (paged) Modifier.fillMaxSize() else Modifier.fillMaxWidth().height(naturalHeight)
            .onSizeChanged { measuredSize = it }
        val pageAssets = enhancementPresentation?.assets
        val preparedEnhancement by remember(pageAssets, logicalPageIndex) {
            derivedStateOf { pageAssets?.value?.get(logicalPageIndex) }
        }
        val enhancedAsset = preparedEnhancement?.takeIf { enhanced ->
            // A cached enhancement can arrive before the preview after a layout switch.
            // Never offer a hold-to-compare surface over an empty original layer.
            resolvedImage != null && (paged || hasDimensions) && enhanced.sourceCacheIdentity == resolvedCacheKey
        }
        val comparison = enhancementPresentation?.takeIf { it.comparisonPageIndex == logicalPageIndex }
        Box(pageModifier.clipToBounds(), contentAlignment = Alignment.Center) {
            if (request != null && !awaitingPrefetch && imageError == null && (pageVisible || loadedImage != null)) key(reload) {
                if (paged) {
                    val imageState = if (singleCamera != null) rememberZoomableImageState(singleCamera)
                        else rememberZoomableImageState()
                    val edgeFit = if (trimMargins && spreadViewport == null) {
                        val atRest by remember(imageState) {
                            derivedStateOf {
                                (imageState.zoomableState.zoomFraction ?: 0f) <= .001f &&
                                    !imageState.zoomableState.isAnimationRunning
                            }
                        }
                        rememberReaderEdgeFit(imageState.isImageDisplayed && resolvedImage != null,
                            pageVisible, atRest && comparison == null, resource, resolvedCacheKey,
                            experience, SingletonImageLoader.get(imagePlatformContext(context)))
                    } else Modifier
                    LaunchedEffect(imageState, spreadViewport?.zoom) {
                        snapshotFlow {
                            imageState.isImageDisplayed &&
                                ((spreadViewport?.zoom ?: imageState.zoomableState).zoomFraction ?: 0f) <= .001f &&
                                !(spreadViewport?.zoom ?: imageState.zoomableState).isAnimationRunning
                        }.distinctUntilChanged().collect { chapterSwipeReadyChanged(it) }
                    }
                    DisposableEffect(imageState) { onDispose { chapterSwipeReadyChanged(false) } }
                    key(detailRetry) {
                        if (spreadViewport != null) PortableReaderZoomableImage(
                            model = request, contentDescription = "第 ${logicalPageIndex + 1} 页", modifier = Modifier.fillMaxSize(),
                            state = imageState, alignment = pagedAlignment, contentScale = ContentScale.Fit,
                            gesturesEnabled = false, onClick = null, spread = spreadViewport,
                        ) else ZoomableAsyncImage(
                            model = request,
                            state = imageState,
                            contentDescription = "第 ${logicalPageIndex + 1} 页",
                            modifier = Modifier.fillMaxSize().then(edgeFit),
                            contentScale = ContentScale.Fit,
                            alignment = pagedAlignment,
                            // Until the preview arrives, the containing page owns the tap for chrome.
                            gesturesEnabled = !loading,
                            onClick = { onTap() },
                        )
                    }
                    ReaderEnhancedLayer(enhancedAsset?.takeIf { imageState.isImageDisplayed },
                        Modifier.matchParentSize().then(edgeFit), pagedAlignment,
                        pageIndex = logicalPageIndex, pageVisible = pageVisible,
                        pagePreviewSize = loadedImage?.requestedSize ?: previewSize,
                        zoom = imageState.zoomableState, spread = spreadViewport,
                        comparisonFraction = comparison?.comparisonFraction,
                        onComparisonFractionChange = comparison?.onComparisonFractionChange)
                    imageState.detailNotice?.takeIf { imageState.detailError == null }?.let { message ->
                        Text(message, Modifier.align(Alignment.BottomCenter).padding(16.dp),
                            color = Color.Gray, fontSize = 11.sp)
                    }
                    imageState.detailError?.let { message ->
                        Column(Modifier.align(Alignment.BottomCenter).padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(message, color = Color.Gray, fontSize = 11.sp)
                            TextButton(onClick = {
                                imageState.detailError = null
                                imageState.detailNotice = null
                                detailRetry++
                            }) { Text("重试原图细节", color = Color.Gray) }
                        }
                    }
                } else {
                    val tapSource = remember(page.url) { MutableInteractionSource() }
                    AsyncImage(
                        model = request,
                        contentDescription = "第 ${logicalPageIndex + 1} 页",
                        modifier = Modifier.fillMaxSize()
                            .alpha(if (hasDimensions) 1f else 0f)
                            .clickable(
                                interactionSource = tapSource,
                                indication = null,
                                onClick = onTap,
                            ),
                        contentScale = ContentScale.Fit,
                        alignment = Alignment.TopCenter,
                    )
                    val originalSize = knownDimensions ?: observedDimensions
                        ?: page.takeIf { it.width > 0 && it.height > 0 }?.let { IntSize(it.width, it.height) }
                    if (hasDimensions && originalSize != null && naturalHeightPx > previewSize.height * 2 &&
                        originalSize.readerAspectRatio() == aspect && loadedImage != null) {
                        key(resource?.url, detailRetry) {
                            VerticalReaderTiles(requireNotNull(resource), loadedImage?.diskCacheKey,
                                originalSize, viewportWidthPx, naturalHeightPx, visibleWindow,
                                onDetailStatus = { detailStatus = it })
                        }
                    }
                    ReaderEnhancedLayer(enhancedAsset, Modifier.matchParentSize(), Alignment.TopCenter,
                        pageIndex = logicalPageIndex, pageVisible = pageVisible,
                        pagePreviewSize = loadedImage?.requestedSize ?: previewSize,
                        visibleWindow = visibleWindow, comparisonFraction = comparison?.comparisonFraction,
                        onComparisonFractionChange = comparison?.onComparisonFractionChange)
                }
            }
            if (!paged) detailStatus?.let { status ->
                Column(Modifier.align(Alignment.TopCenter).offset {
                    IntOffset(0, (visibleWindow()?.top ?: 0) + 64.dp.roundToPx())
                }.padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(status.message, color = Color.Gray, fontSize = 11.sp)
                    if (status.retryable) TextButton(onClick = { detailStatus = null; detailRetry++ }) { Text("重试原图细节", color = Color.Gray) }
                }
            }
            if (loading || awaitingPrefetch || imageError != null) {
                // This page-local sibling sits ABOVE Telephoto while it has no usable image.
                // Its click cancels on drag, so the containing pager/list still owns scrolling.
                Box(Modifier.matchParentSize().clickable(
                    interactionSource = remember(page.url) { MutableInteractionSource() }, indication = null,
                    onClickLabel = "显示或收起阅读工具", onClick = onTap,
                ))
            }
            // Avoid mounting the recovery surface for a fast cache hit. The actual
            // request, tap surface, deadline and explicit failure remain immediate.
            val waitingVisible = rememberDelayedBusy(pageVisible && pendingRecovery)
            if (pageVisible && (imageError != null || pendingRecovery && (waitingVisible || retryPending || slowLoading))) {
                var feedbackHeight by remember { mutableIntStateOf(0) }
                val feedbackPosition = if (paged) Modifier.align(Alignment.Center)
                else Modifier.align(Alignment.TopCenter).offset {
                    val window = visibleWindow()
                    val top = window?.top ?: 0
                    val height = window?.let { it.bottom - it.top } ?: naturalHeightPx
                    IntOffset(0, top + ((height - feedbackHeight) / 2).coerceAtLeast(0))
                }
                val waitingFor = recoveryWait
                val currentTransfer = when {
                    localDecode || retryPending -> null
                    resolvedPage == null && pageTransfer != null -> pageTransfer
                    waitingFor != null || recoveryStage == PrefetchStage.CHECKING -> null
                    else -> transportProgress.takeIf { it.receivedBytes > 0L }?.let {
                        DownloadProgress(phase = dev.mangaflow.storage.DownloadPhase.TRANSFERRING,
                            pageIndex = logicalPageIndex, activePages = 1,
                            receivedBytes = it.receivedBytes, expectedBytes = it.expectedBytes)
                    }
                }
                ReaderImageRecovery(
                    index = logicalPageIndex, pageCount = pageCount, sourceName = sourceName,
                    failure = imageError.orEmpty(), pending = pendingRecovery, slow = slowLoading,
                    transferProgress = currentTransfer,
                    stage = when {
                        retryPending -> "即将重试本页 · 第 ${automaticRetries + 1} 次"
                        localDecode -> "解码本机图片"
                        awaitingPrefetch && reload > 0 -> "正在结束本页旧请求"
                        waitingFor != null -> waitingFor
                        recoveryStage == PrefetchStage.CHECKING -> "解码本页图片"
                        awaitingPrefetch -> "接续本页预读"
                        prefetchFailure != null && transportProgress.receivedBytes == 0L -> "预读未完成 · 正在载入本页"
                        recoveryStage == PrefetchStage.RESOLVING -> "解析本页并检查本机缓存"
                        resource == null -> "检查本机与已有下载"
                        else -> "请求图片"
                    },
                    attempt = attempt, startedAt = waitClock ?: attempt.startedAt, foreground = foreground,
                    modifier = feedbackPosition.onSizeChanged { feedbackHeight = it.height },
                    alternatives = sourceAlternatives,
                    readySourceVariants = readySourceVariants,
                    onRetry = { restartPage(refreshOriginal = true) },
                    onSwitch = onQuickSwitch, onMore = onMoreSources,
                    onRepairPage = onRepairPage,
                    onControls = onShowControls,
                    onStop = {
                        retryPending = false
                        attempt.stopped = true; error = "已停止等待"; loading = false; loadChanged(false)
                        if (awaitingPrefetch) pendingPrefetch?.request?.dispose()
                    },
                )
            }
        }
    }
}

private enum class ReaderInspector(val label: String, val description: String) {
    CHAPTERS("章节", "章节目录"), PAGES("书页", "定位书页"), SETTINGS("设置", "阅读设置"),
}

@Composable
private fun ReaderPageStepButtons(showSteps: Boolean, forwardOnLeft: Boolean, previousEnabled: Boolean, nextEnabled: Boolean,
    counter: @Composable () -> Unit, onTurn: (ReaderKeyboardAction) -> Unit) {
    val step: @Composable (Boolean, ImageVector) -> Unit = { forward, icon ->
        ReaderIcon(icon, if (forward) "下一页" else "上一页", enabled = if (forward) nextEnabled else previousEnabled,
            buttonSize = ReaderDockActionSize) { onTurn(if (forward) ReaderKeyboardAction.NEXT_PAGE else ReaderKeyboardAction.PREVIOUS_PAGE) }
    }
    val forwardAtStart = if (LocalLayoutDirection.current == LayoutDirection.Ltr) forwardOnLeft else !forwardOnLeft
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (showSteps) step(forwardAtStart, Icons.AutoMirrored.Rounded.KeyboardArrowLeft)
        counter()
        if (showSteps) step(!forwardAtStart, Icons.AutoMirrored.Rounded.KeyboardArrowRight)
    }
}

private data class ReaderDeferredStripJump(
    val target: ReaderReturnLocation,
    val initialOrigin: ReaderReturnLocation,
)

private fun readerStripItemKey(index: Int, page: Page) = "${page.index}:$index"

/** Identity is also the lazy item content type, isolating measurements from a previous source. */
private class ReaderStripLayout(val manifest: List<Page>) {
    val sizes = mutableStateMapOf<Int, IntSize>()
    var lastConfirmed: ReaderReturnLocation? = null
}

private data class ReaderStripObservation(val location: ReaderReturnLocation, val manifest: List<Page>, val contentType: ReaderStripLayout) {
    // A width-only change at the top of an image is not new saved progress.
    fun forPersistence(): ReaderStripObservation = if (location.scrollOffset > 0 || location.viewportWidth == 0) this
        else copy(location = location.copy(viewportWidth = 0))
}

private data class ReaderReturnLocation(val pageIndex: Int, val scrollOffset: Int, val viewportWidth: Int = 0,
    val explicitSpreadOwner: Any? = null) {
    fun offsetAtWidth(width: Int): Int = if (viewportWidth > 0 && width > 0)
        (scrollOffset.toDouble() * width / viewportWidth).roundToInt().coerceAtLeast(0) else scrollOffset.coerceAtLeast(0)
}

@Composable
private fun ReaderPageNavigatorDialog(
    visible: Boolean,
    numbersOnly: Boolean,
    onNumbersOnly: (Boolean) -> Unit,
    embedded: Boolean,
    focusRequest: Int,
    pages: List<Page>,
    headers: Map<String, String>,
    sourceId: String,
    resolvePage: ReaderPageResolver,
    retryPage: ReaderPageResolver,
    currentPage: Int,
    pageInformation: @Composable () -> Unit,
    collectedPictures: Set<PageSpread>,
    onToggleCollection: (Int) -> Unit,
    backdrop: HazeState,
    onSelect: (destination: Int, explicitJump: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val desktop = platformKind == PlatformKind.DESKTOP
    val panel: @Composable () -> Unit = {
        ReaderDialogSurface(
            if (embedded) Modifier.fillMaxSize().motionInputGate(visible)
            else Modifier.padding(horizontal = 16.dp).widthIn(max = 560.dp).fillMaxWidth()
                .heightIn(max = LocalMangaWindow.current.panelHeight),
            backdrop, dialogWindow = !embedded,
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
                if (embedded) Spacer(Modifier.height(10.dp))
                else Row(Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (desktop) "书页" else "页导航", Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Box(Modifier.weight(1f).padding(top = 8.dp)) { pageInformation() }
                    ReaderIcon(Icons.Rounded.Close, "关闭页导航", interactive = visible, onClick = onDismiss)
                }
                val currentIndex = currentPage.coerceIn(0, pages.lastIndex.coerceAtLeast(0))
                val collectedPages = remember(collectedPictures) {
                    collectedPictures.mapNotNullTo(mutableSetOf()) { if (it.second == null) it.first else null }
                }
                val spreadPages = remember(collectedPictures) {
                    buildSet<Int> {
                        for (pair in collectedPictures) if (pair.second != null) {
                            add(pair.first)
                            add(pair.last)
                        }
                    }
                }
                // A saved spread contributes both images, but the heart on a thumbnail
                // always edits just that single page. Keep the original manifest indices.
                val favorites = remember(pages, collectedPages, spreadPages) {
                    if (collectedPages.isEmpty() && spreadPages.isEmpty()) emptyList()
                    else pages.filter { it.index in collectedPages || it.index in spreadPages }
                }
                var favoritesOnly by remember(resolvePage, visible, favorites.isEmpty()) { mutableStateOf(false) }
                val shownPages = if (favoritesOnly) favorites else pages
                val allGrid = rememberLazyGridState(initialFirstVisibleItemIndex = currentIndex)
                val favoriteGrid = rememberLazyGridState()
                val grid = if (favoritesOnly) favoriteGrid else allGrid
                val scrolling = remember(grid) { { grid.isScrollInProgress } }
                // A large inspector can fit dozens of pages. Limit materialization and Coil
                // together, leaving room for the actual reader in a docked workspace.
                val previewSlots = remember(context, resolvePage) {
                    val budget = ExperiencePolicyStore.get(context).state.value
                    Semaphore((budget.readerRequests - 1).coerceAtLeast(1))
                }
                val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
                val resumed = lifecycle.isAtLeast(Lifecycle.State.RESUMED)
                val showPreviews = visible && resumed && !numbersOnly
                // Browsing a candidate keeps the actual reading selection and cursor intact.
                // A second click on the same target restarts its highlight.
                var focusTarget by remember(resolvePage, visible, numbersOnly) {
                    mutableStateOf<Pair<Int, Any>?>(null)
                }
                val motion = LocalMotionEnabled.current
                val highlight = remember(focusTarget) { Animatable(0f) }
                val target = focusTarget
                LaunchedEffect(target, motion) {
                    if (target == null) return@LaunchedEffect
                    highlight.snapTo(1f)
                    if (motion) highlight.animateTo(0f, tween(900, easing = MangaMotion.ExitEasing))
                    else delay(700L)
                    if (focusTarget === target) focusTarget = null
                }
                fun locatePage(index: Int, emphasize: Boolean = false) {
                    if (!visible || index !in pages.indices) return
                    favoritesOnly = false
                    val layout = allGrid.layoutInfo
                    val item = layout.visibleItemsInfo.firstOrNull { it.index == index && it.key == pages[index].index }
                    if (allGrid.isScrollInProgress || item == null ||
                        item.offset.y < layout.viewportStartOffset || item.offset.y + item.size.height > layout.viewportEndOffset) {
                        allGrid.requestScrollToItem(index)
                    }
                    if (emphasize) focusTarget = index to Any()
                }
                LaunchedEffect(visible, focusRequest, sourceId, pages.isNotEmpty()) {
                    if (visible && pages.isNotEmpty()) locatePage(currentIndex)
                }
                val jumpControl: @Composable () -> Unit = {
                    if (pages.isNotEmpty()) ReaderPageJump(visible, desktop, focusRequest, currentIndex, pages.size,
                        onJump = { destination ->
                            onSelect(destination, true)
                            if (embedded) locatePage(destination)
                        }, onLocate = { locatePage(it, emphasize = true) })
                }
                if (desktop) jumpControl()
                if (embedded) pageInformation()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    MotionTabs(selected = if (numbersOnly) 1 else 0,
                        labels = listOf("缩略图", "页码"), enabled = visible,
                        tooltips = listOf("显示书页预览", "只看页码，暂停缩略图加载"),
                        compact = true, controlHeight = 48.dp, fontSize = 12.sp,
                        modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        onSelect = { choice ->
                            val compact = choice == 1
                            if (compact != numbersOnly) {
                                // Retain the first visible page as columns change. Neither
                                // this nor the favorites filter changes reading progress.
                                grid.requestScrollToItem(grid.firstVisibleItemIndex)
                                onNumbersOnly(compact)
                            }
                        })

                    if (favorites.isNotEmpty()) TextButton(
                        enabled = visible, onClick = { focusTarget = null; favoritesOnly = !favoritesOnly },
                        modifier = Modifier.heightIn(min = 48.dp).semantics {
                            contentDescription = if (favoritesOnly) "显示本章全部书页" else "只看本章收藏的 ${favorites.size} 页"
                        }, contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Text(if (favoritesOnly) "全部页" else "收藏页 ${favorites.size}",
                            style = MaterialTheme.typography.labelMedium)
                    }
                }
                Box(Modifier.fillMaxWidth().weight(1f, fill = embedded)) {
                    LazyVerticalGrid(
                        state = grid,
                        columns = GridCells.Adaptive((when {
                            numbersOnly -> 52.dp
                            embedded -> 86.dp
                            else -> 76.dp
                        }) * LocalDensity.current.fontScale.coerceAtLeast(1f)),
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(end = if (desktop) 8.dp else 0.dp, bottom = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                        verticalArrangement = Arrangement.spacedBy(if (numbersOnly) 6.dp else 13.dp),
                    ) {
                        items(count = shownPages.size, key = { shownPages[it].index }) { slot ->
                            val page = shownPages[slot]
                            val selected = page.index == currentPage
                            val colors = MaterialTheme.colorScheme
                            val pulse = if (target?.first == page.index) Modifier.drawWithContent {
                                drawContent()
                                val alpha = highlight.value
                                if (alpha > 0f) {
                                    drawRect(colors.primary.copy(alpha = .22f * alpha))
                                    drawRect(colors.primary.copy(alpha = alpha),
                                        style = androidx.compose.ui.graphics.drawscope.Stroke(5.dp.toPx()))
                                }
                            } else Modifier
                            if (numbersOnly) {
                                ReaderNumberCell(page.index, selected, visible, pulse,
                                    single = page.index in collectedPages, spread = page.index in spreadPages,
                                    onSelect = { onSelect(page.index, false) })
                                return@items
                            }
                            // A filter can remap the same slot to a different original.
                            // Only the row entering/leaving the viewport changes state.
                            val measured by remember(grid, slot, page.index) {
                                derivedStateOf {
                                    val items = grid.layoutInfo.visibleItemsInfo
                                    val offset = slot - (items.firstOrNull()?.index ?: 0)
                                    val item = items.getOrNull(offset)
                                    if (item?.index == slot) item.key == page.index
                                    else items.any { it.index == slot && it.key == page.index }
                                }
                            }
                            val pointer = remember(page) { MutableInteractionSource() }
                            val hovered = desktop && pointer.collectIsHoveredAsState().value
                            var focused by remember(page) { mutableStateOf(false) }
                            val cell = if (desktop) Modifier.onFocusChanged { focused = it.hasFocus }.focusGroup() else Modifier
                            val shape = RoundedCornerShape(10.dp)
                            Column(cell.clip(shape).then(pulse)
                                .then(when {
                                    selected -> Modifier.background(colors.primary.copy(alpha = .18f))
                                    hovered -> Modifier.background(colors.onSurface.copy(alpha = .06f))
                                    else -> Modifier
                                })
                                .selectable(selected, enabled = visible, role = Role.RadioButton, interactionSource = pointer,
                                    indication = null, onClick = { onSelect(page.index, false) })
                                .motionPress(pointer, enabled = visible, pressedScale = .98f)
                                .padding(3.dp)) {
                                Box(Modifier.fillMaxWidth().aspectRatio(.7f)
                                    .clip(RoundedCornerShape(8.dp)).background(colors.surfaceVariant)) {
                                    ReaderNavigatorPreview(page, headers, sourceId, resolvePage, retryPage, previewSlots,
                                        active = showPreviews && measured, resumed = resumed, scrolling = scrolling)
                                    if (!desktop || selected || hovered || focused || page.index in collectedPages) {
                                        MotionIconButton(onClick = { onToggleCollection(page.index) }, enabled = visible,
                                            modifier = Modifier.align(Alignment.TopEnd).size(48.dp)) {
                                            Box(Modifier.size(25.dp).background(colors.surface, CircleShape),
                                                contentAlignment = Alignment.Center) {
                                                ReaderCollectionMark(page.index in collectedPages,
                                                    if (page.index in collectedPages) "取消这一页的收藏" else "单独收藏这一页", 15.dp)
                                            }
                                        }
                                    }
                                }
                                Row(Modifier.padding(start = 2.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    if (selected) Icon(Icons.Rounded.Check, "当前阅读页", Modifier.size(14.dp), tint = colors.primary)
                                    Text(mangaNumberText("${page.index + 1}"), fontFamily = mangaFontFamily(MangaFontScene.NUMBERS),
                                        fontSize = 13.sp, lineHeight = 17.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) colors.onSurface else colors.onSurfaceVariant)
                                    if (page.index in spreadPages) Text("跨页",
                                        Modifier.semantics { contentDescription = "已收藏所在跨页" },
                                        style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    if (desktop) Box(Modifier.matchParentSize()) {
                        DesktopVerticalScrollbar(grid, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                    }
                }
                if (platformKind == PlatformKind.ANDROID) jumpControl()
            }
        }
    }
    if (embedded) panel() else MotionDialog(visible = visible, onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)) { panel() }
}

/** Number-only navigation does not mount a thumbnail request, decoder or retry owner. */
@Composable
private fun ReaderNumberCell(index: Int, selected: Boolean, enabled: Boolean, highlight: Modifier,
    single: Boolean, spread: Boolean, onSelect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember(index) { MutableInteractionSource() }
    val hover = platformKind == PlatformKind.DESKTOP && interaction.collectIsHoveredAsState().value
    val fill = when {
        selected -> colors.primary
        hover -> colors.onSurface.copy(alpha = .11f)
        else -> colors.onSurface.copy(alpha = .05f)
    }
    val ink = if (selected) colors.onPrimary else colors.onSurface
    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).then(highlight).background(fill)
        .selectable(selected, enabled = enabled, role = Role.RadioButton, interactionSource = interaction,
            indication = null, onClick = onSelect)
        .motionPress(interaction, enabled = enabled, pressedScale = .97f),
        contentAlignment = Alignment.Center) {
        Text(mangaNumberText("${index + 1}"), Modifier.padding(vertical = 10.dp),
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (single || spread) Icon(Icons.Rounded.Favorite,
            if (single) "已收藏此页" else "已收藏所在跨页",
            Modifier.align(Alignment.TopEnd).padding(4.dp).size(10.dp),
            tint = if (selected) ink else colors.tertiary)
    }
}

@Composable
private fun ReaderNavigatorPreview(
    page: Page, headers: Map<String, String>, sourceId: String, resolvePage: ReaderPageResolver,
    retryPage: ReaderPageResolver, slots: Semaphore, active: Boolean, resumed: Boolean, scrolling: () -> Boolean,
) {
    val isScrolling by rememberUpdatedState(scrolling)
    val context = LocalContext.current
    val android = platformKind == PlatformKind.ANDROID
    val paused = android && !resumed
    val repair = LocalReaderPageRepair.current
    val replacement = repair?.state?.replacements?.get(page.index)
    val label = "第 ${page.index + 1} 页"
    key(page, headers, sourceId, resolvePage, retryPage, repair?.controller, replacement) {
        var image by remember { mutableStateOf<coil3.Image?>(null) }
        var failed by remember { mutableStateOf(false) }
        var retry by remember { mutableIntStateOf(0) }
        var handledRetry by remember { mutableIntStateOf(0) }
        var settledRetry by remember { mutableIntStateOf(0) }
        val size = with(LocalDensity.current) { IntSize(96.dp.roundToPx(), 144.dp.roundToPx()) }
        LaunchedEffect(active, retry, paused) {
            val requestedRetry = retry
            if (paused) {
                if (requestedRetry != 0 && requestedRetry != settledRetry && image == null && !failed) {
                    // The interrupted request may have already reached the source. Offer the
                    // same retry again; don't reissue it or silently read the ordinary cache.
                    handledRetry = requestedRetry
                    settledRetry = requestedRetry
                    failed = true
                }
                return@LaunchedEffect
            }
            if (!active) {
                // Keep the existing off-screen behavior: an admitted refresh leaves
                // only an ordinary load for the next scroll back, not a pending manual retry.
                if (android && handledRetry == requestedRetry) settledRetry = requestedRetry
                return@LaunchedEffect
            }
            if (image != null || failed) return@LaunchedEffect
            // A fast fling crosses many rows before an image request can pay off.
            // Wait outside the permits. Slow scrolling still gets previews, and neither
            // a manual retry nor an already admitted request waits for the grid to stop.
            if (requestedRetry == handledRetry && isScrolling()) {
                withTimeoutOrNull(160L) { snapshotFlow { isScrolling() }.first { !it } }
                currentCoroutineContext().ensureActive()
            }
            val loaded = try {
                val result = slots.withPermit {
                    dev.mangaflow.data.foregroundRequest("书页预览") {
                        // A visibility change may restart a preview, but only a click may refresh the source.
                        val refresh = retry != handledRetry
                        handledRetry = retry
                        val resource = if (replacement != null && repair != null)
                            repair.controller.resolveReplacement(replacement, retry = refresh, onBytes = null)
                        else if (refresh) retryPage(page, null)
                        else resolvePage(page, null)
                        val route = (replacement?.page ?: page).sourceRouteId
                        val request = readerImageRequest(context, resource,
                            if (route.isNotBlank()) emptyMap() else replacement?.headers ?: headers,
                            route.ifBlank { replacement?.variant?.sourceId ?: sourceId })
                            .size(size.width, size.height).scale(Scale.FIT)
                            // A small tile may share the original, never replace a warmed reader-size preview.
                            .memoryCachePolicy(if (refresh) CachePolicy.DISABLED else CachePolicy.READ_ONLY)
                            .apply {
                                if (refresh && (resource.url.startsWith("https:") || resource.url.startsWith("http:")))
                                    diskCachePolicy(CachePolicy.WRITE_ONLY)
                            }.build()
                        SingletonImageLoader.get(imagePlatformContext(context)).execute(request)
                    }
                }
                (result as? SuccessResult)?.image
            } catch (_: Exception) {
                // A superseded download can decline a refresh without cancelling this preview's job.
                currentCoroutineContext().ensureActive()
                null
            }
            currentCoroutineContext().ensureActive()
            if (android) {
                if (retry != requestedRetry) return@LaunchedEffect
                settledRetry = requestedRetry
            }
            image = loaded
            failed = loaded == null
        }
        val loaded = image
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (loaded != null) {
                val painter = remember(context, loaded) { loaded.asPainter(imagePlatformContext(context)) }
                Image(painter, label, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            } else if (failed) {
                MotionIconButton(onClick = { failed = false; retry++ }, enabled = active,
                    modifier = Modifier.align(Alignment.BottomCenter).size(48.dp)) {
                    Icon(Icons.Rounded.Refresh, "重试${label}预览", Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else if (active) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private const val ReaderPageInputLimit = 48

/** Accept the same page notation displayed by the reader and copied page counters.
 * Only use a pasted denominator when it matches this chapter. */
private fun readerJumpIndex(input: String, pageCount: Int): Int? {
    if (input.isBlank() || input.length > ReaderPageInputLimit || pageCount < 1) return null
    val text = dev.mangaflow.platform.normalizeNfkc(input).trim()
    val ordinal = when {
        text.endsWith('%') -> {
            val percent = text.dropLast(1).trim().toIntOrNull()?.takeIf { it in 0..100 } ?: return null
            (pageCount * (percent / 100.0)).roundToInt().coerceAtLeast(1)
        }
        '/' in text -> {
            if (text.substringAfter('/').trim().toIntOrNull() != pageCount) return null
            text.substringBefore('/').trim().toIntOrNull()
        }
        else -> text.removePrefix("第").removeSuffix("页").trim().toIntOrNull()
    }
    return ordinal?.takeIf { it in 1..pageCount }?.minus(1)
}

private data class ReaderJumpPress(val key: Key, val text: String, val destination: Int?)

@Composable
private fun ReaderPageJump(
    visible: Boolean, desktop: Boolean, focusRequest: Int, currentIndex: Int, pageCount: Int,
    onJump: (Int) -> Unit, onLocate: (Int) -> Unit,
) {
    var input by remember(visible) { mutableStateOf("") }
    val destination = remember(input, pageCount) { readerJumpIndex(input, pageCount) }
    val numberFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    LaunchedEffect(visible, focusRequest) {
        if (desktop && visible) {
            withFrameNanos { }
            numberFocus.requestFocus()
        }
    }
    val go: () -> Unit = {
        if (visible && destination != null) {
            input = ""
            if (!desktop) keyboard?.hide()
            onJump(destination)
        }
    }
    var heldJump by remember(visible) { mutableStateOf<ReaderJumpPress?>(null) }
    val enter = if (desktop) Modifier.onFocusChanged { if (!it.isFocused) heldJump = null }.onPreviewKeyEvent { event ->
        if (event.key != Key.Enter && event.key != Key.NumPadEnter) return@onPreviewKeyEvent false
        if (!visible || event.isAltPressed || event.isCtrlPressed || event.isMetaPressed || event.isShiftPressed) {
            heldJump = null
            return@onPreviewKeyEvent false
        }
        val press = heldJump
        if (event.type == KeyEventType.KeyDown && press == null) heldJump = ReaderJumpPress(event.key, input, destination)
        if (event.type == KeyEventType.KeyUp) {
            heldJump = null
            if (press != null && press.key == event.key && press.text == input &&
                press.destination != null && press.destination == destination) go()
        }
        true
    } else Modifier
    val invalid = input.isNotEmpty() && destination == null
    // Retain the editing session when a narrow inspector or large text moves the actions below it.
    Layout(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp), content = {
        // Preserve one over-limit character so a long paste cannot turn into a valid prefix.
        MangaFormField(value = input, onValueChange = { input = it.trim().take(ReaderPageInputLimit + 1) },
            modifier = Modifier.focusRequester(numberFocus).then(enter), enabled = visible, singleLine = true, isError = invalid,
            label = { Text(when {
                invalid -> "页码 1–$pageCount 或 0–100%"
                destination != null -> "跳到第 ${destination + 1} 页"
                else -> "页码或百分比"
            }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            placeholder = { Text("${currentIndex + 1} / $pageCount") }, textStyle = MaterialTheme.typography.bodyMedium,
            shape = RoundedCornerShape(12.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { go() }))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!desktop) {
                // Number keyboards may omit %. Keep the numeric keypad and offer the suffix here.
                val percent = input.endsWith('%') || input.endsWith('％')
                val label = if (percent) "改用页码" else "按百分比定位"
                TextButton(onClick = { input = if (percent) input.dropLast(1).trimEnd() else "$input%" },
                    enabled = visible && (percent || input.toIntOrNull()?.let { it in 0..100 } == true),
                    modifier = Modifier.size(48.dp).semantics { contentDescription = label },
                    contentPadding = PaddingValues(0.dp)) { Text(if (percent) "页" else "%") }
            }
            TextButton(onClick = go, enabled = visible && destination != null) { Text("前往") }
            val locate = {
                if (!desktop) {
                    focus.clearFocus()
                    keyboard?.hide()
                }
                onLocate(destination ?: currentIndex)
            }
            if (destination == null) ReaderIcon(Icons.Outlined.MyLocation, "在页导航中定位当前页", enabled = visible,
                onClick = locate)
            else TextButton(onClick = locate, enabled = visible, contentPadding = PaddingValues(0.dp),
                modifier = Modifier.size(48.dp).semantics { contentDescription = "在页导航中查看第 ${destination + 1} 页" }) {
                Text("查看", maxLines = 1)
            }
        }
    }) { children, bounds ->
        val loose = bounds.copy(minWidth = 0, minHeight = 0)
        val actions = children[1].measure(loose)
        val beside = bounds.maxWidth - actions.width - 6.dp.roundToPx()
        val inline = beside >= (150.dp * fontScale.coerceAtLeast(1f)).roundToPx()
        val fieldWidth = if (inline) beside else bounds.maxWidth
        val field = children[0].measure(loose.copy(minWidth = fieldWidth, maxWidth = fieldWidth,
            maxHeight = if (inline) bounds.maxHeight else (bounds.maxHeight - actions.height).coerceAtLeast(0)))
        val height = (if (inline) maxOf(field.height, actions.height) else field.height + actions.height)
            .coerceIn(bounds.minHeight, bounds.maxHeight)
        layout(bounds.maxWidth, height) {
            field.placeRelative(0, if (inline) (height - field.height) / 2 else 0)
            actions.placeRelative(bounds.maxWidth - actions.width, if (inline) (height - actions.height) / 2 else field.height)
        }
    }
}

/** A turn may publish its page before the renderer publishes the corresponding window. */
@Composable
private fun visibleEnhancementSignal(policy: EnhancementPolicy, state: ReaderEnhancementState, page: Int): EnhancementSignal {
    if (policy.tier == QualityTier.ORIGINAL) return EnhancementSignal.OFF
    if (page != state.currentPage && page !in state.visiblePages) return EnhancementSignal.ENABLED
    return readerEnhancementSignal(policy, state)
}

private fun displayedEnhancement(state: ReaderEnhancementState, page: Int): String {
    val applied = state.assets[page]?.takeIf { state.visiblePages.size <= 1 && !it.originalUnchanged }?.appliedEnhancementLabel
    return if (applied != null) "已显示 $applied" else "已显示增强图"
}

/** Only the visible layers can confirm that the reader has actually drawn an output. */
@Composable
private fun ReaderEnhancementReceipt(
    policy: EnhancementPolicy, state: ReaderEnhancementState, page: Int, peek: MutableState<Boolean>,
    focused: MutableState<Boolean>, interactive: Boolean, onDetails: () -> Unit, compactDock: Boolean = false,
    windowsDock: Boolean = false,
) {
    val current = page == state.currentPage || page in state.visiblePages
    val signal = visibleEnhancementSignal(policy, state, page)
    val holding = peek.value
    val canCompare = signal.showing || holding || signal == EnhancementSignal.ORIGINAL
    val failure = current && state.currentFailure != null && !canCompare
    val label = when {
        signal == EnhancementSignal.ORIGINAL -> "原图"
        signal == EnhancementSignal.UNCHANGED -> signal.label
        signal == EnhancementSignal.SOME_PAGES -> "部分页面已增强"
        signal == EnhancementSignal.COMPARISON -> "正在对比"
        signal == EnhancementSignal.SHOWN -> displayedEnhancement(state, page)
        signal == EnhancementSignal.READY -> "已处理，等待显示"
        failure -> "增强失败，显示原图"
        !current -> "已开启，等待处理"
        state.currentTask?.phase == EnhancementTaskPhase.RUNNING -> "正在增强"
        state.currentTask?.phase == EnhancementTaskPhase.QUEUED -> "等待增强"
        state.currentTask?.phase == EnhancementTaskPhase.PAUSED -> "增强已暂停"
        state.currentTask?.phase == EnhancementTaskPhase.CANCELLED -> "增强已停止"
        else -> "已开启，尚未增强"
    }
    val colors = MaterialTheme.colorScheme
    val motion = LocalMotionEnabled.current
    val detailInteraction = remember { MutableInteractionSource() }
    val hover = remember { MutableInteractionSource() }
    val amount = animateFloatAsState(if (holding) 1f else 0f,
        if (motion) spring(MangaMotion.PressDamping, MangaMotion.PressStiffness) else snap(),
        label = "original-hold")
    val desktop = platformKind == PlatformKind.DESKTOP
    val signalInk = when {
        failure -> colors.error
        signal.showing && !desktop -> colors.primary
        else -> colors.onSurfaceVariant
    }
    DisposableEffect(focused, canCompare) { onDispose { focused.value = false } }
    BoxWithConstraints(Modifier.fillMaxWidth().then(if (compactDock) Modifier
        else Modifier.padding(start = 15.dp, end = 10.dp, top = 4.dp))) {
        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val holdWidth = minOf((if (desktop || compactDock) 96.dp else 116.dp) * fontScale, maxWidth * .50f)
        val receiptHeight = if (desktop) 34.dp else ReaderDockActionSize
        val dimension = state.assets[page]?.takeIf {
            signal == EnhancementSignal.SHOWN && state.visiblePages.size <= 1 &&
                it.width > 0 && it.height > 0 && maxWidth > 396.dp * fontScale
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.weight(1f).heightIn(min = receiptHeight)
                .then(if (!canCompare) Modifier else Modifier.clickable(
                    interactionSource = detailInteraction, indication = null, enabled = interactive,
                    role = Role.Button, onClickLabel = "查看画质与性能", onClick = onDetails)
                    .then(if (compactDock) Modifier.androidCopyDockPress(detailInteraction, interactive)
                        else Modifier.motionPress(detailInteraction, enabled = interactive, pressedScale = .985f))),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(Modifier.size(19.dp).desktopGlyphMotion(detailInteraction, interactive && canCompare),
                    contentAlignment = Alignment.Center) {
                    if (compactDock && failure) Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(16.dp), tint = colors.error)
                    else EnhancementSignalMark(signal)
                }
                if (compactDock || windowsDock) Text(label, Modifier.weight(1f, fill = false),
                    color = if (compactDock && failure) colors.onSurface else signalInk,
                    style = if (windowsDock) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                else MotionSwap(label, modifier = Modifier.weight(1f, fill = false), scaleContent = false) { text ->
                    Text(text, color = signalInk, style = if (desktop) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (dimension != null) Text(mangaNumberText("${dimension.width} × ${dimension.height}"),
                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
            if (canCompare) {
                Box(Modifier.width(holdWidth).heightIn(min = receiptHeight)
                    .onFocusChanged { focused.value = it.hasFocus }
                    .hoverable(hover, enabled = interactive)
                    .readerHoldOriginal(peek, enabled = interactive),
                    contentAlignment = Alignment.Center) {
                    val hovered by hover.collectIsHoveredAsState()
                    Box(Modifier.fillMaxWidth().graphicsLayer {
                        scaleX = 1f - amount.value * .045f
                        scaleY = scaleX
                    }.clip(RoundedCornerShape(18.dp))
                        .background(if (holding) colors.inverseSurface else
                            colors.primary.copy(alpha = if (hovered || focused.value) .19f else if (desktop) .06f else .105f))
                        .padding(horizontal = 6.dp, vertical = if (desktop) 5.dp else 7.dp), contentAlignment = Alignment.Center) {
                        Text(if (holding) "松开恢复" else "按住看原图",
                            color = if (holding) colors.inverseOnSurface else colors.primary,
                            style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            } else if (compactDock) {
                val reasonPress = remember { MutableInteractionSource() }
                val ink = if (failure) colors.error else colors.primary
                Box(Modifier.heightIn(min = ReaderDockActionSize).widthIn(min = 48.dp)
                    .androidCopyDockPress(reasonPress, interactive, ink = ink)
                    .clickable(enabled = interactive, role = Role.Button, interactionSource = reasonPress,
                        indication = null, onClick = onDetails).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                    Text(if (failure) "查看原因" else "画质设置", color = if (interactive) ink else colors.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium)
                }
            } else TextButton(enabled = interactive, onClick = onDetails, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text(if (failure) "查看原因" else "画质设置", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** When controls are tucked away, acknowledge a real transition once. A fast
 * page turn must not flash a pending badge between two already enhanced pages. */
@Composable
private fun ReaderEnhancementPulse(policy: EnhancementPolicy, state: ReaderEnhancementState, page: Int,
    visible: Boolean, modifier: Modifier) {
    val signal = visibleEnhancementSignal(policy, state, page)
    val motion = LocalMotionEnabled.current
    val pulseOpacity = remember { Animatable(0f) }
    var previous by remember { mutableStateOf(EnhancementSignal.OFF) }
    var shown by remember { mutableStateOf(EnhancementSignal.OFF) }
    LaunchedEffect(signal, visible, motion) {
        if (!visible || !signal.enabled) {
            previous = signal
            shown = EnhancementSignal.OFF
            pulseOpacity.snapTo(0f)
            return@LaunchedEffect
        }
        if (!signal.showing) delay(320L)
        if (previous.showing != signal.showing || previous.partial != signal.partial || !previous.enabled ||
            (signal == EnhancementSignal.UNCHANGED && previous != signal)) {
            previous = signal
            shown = signal
            if (motion) pulseOpacity.animateTo(1f, tween(MangaMotion.Quick)) else pulseOpacity.snapTo(1f)
            delay(if (shown.showing) 1450L else 850L)
        }
        if (motion) pulseOpacity.animateTo(0f, tween(MangaMotion.Content)) else pulseOpacity.snapTo(0f)
        shown = EnhancementSignal.OFF
    }
    if (visible && shown.enabled && shown == signal) {
        val colors = MaterialTheme.colorScheme
        Row(modifier.graphicsLayer {
            val p = pulseOpacity.value
            alpha = p
            translationY = (p - 1f) * 9.dp.toPx()
            scaleX = .92f + p * .08f
            scaleY = scaleX
        }.background(colors.surface.copy(alpha = .94f), RoundedCornerShape(16.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            EnhancementSignalMark(shown)
            Text(when (shown) {
                EnhancementSignal.SHOWN -> displayedEnhancement(state, page)
                EnhancementSignal.UNCHANGED -> shown.label
                EnhancementSignal.SOME_PAGES -> "部分页面已增强"
                EnhancementSignal.READY -> "增强图已就绪"
                EnhancementSignal.ORIGINAL -> "原图"
                else -> "增强已开启"
            }, color = colors.onSurface, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

@Composable
private fun ReaderProgressSlider(
    pageIndex: Int,
    pages: List<Page>,
    pendingPage: Int?,
    currentSpread: PageSpread?,
    collections: Set<PageSpread>,
    showSpreadRange: Boolean,
    enabled: Boolean,
    onSeek: (Int) -> Unit,
    onOpenNavigator: () -> Unit,
    onInteractionChanged: (Boolean) -> Unit,
    pageControls: @Composable (@Composable () -> Unit) -> Unit,
    sourceContent: (@Composable () -> Unit)? = null,
    statusContent: (@Composable (Boolean) -> Unit)? = null,
    compactDock: Boolean = false, windowsAuxAfterCounter: Dp? = null,
) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    var cancelRevision by remember { mutableIntStateOf(0) }
    val interactions = remember(cancelRevision) { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val dragged by interactions.collectIsDraggedAsState()
    val interactionChanged by rememberUpdatedState(onInteractionChanged)
    val feedback = rememberFeelFeedback()
    var preview by remember { mutableStateOf<Float?>(null) }
    val pageCount = pages.size
    val lastPage = (pageCount - 1).coerceAtLeast(0)
    val desktop = platformKind == PlatformKind.DESKTOP
    val shown = (preview ?: pendingPage?.toFloat() ?: pageIndex.toFloat()).coerceIn(0f, lastPage.toFloat())
    val spread = currentSpread?.takeIf {
        showSpreadRange && it.second != null && it.contains(pageIndex) && preview == null && pendingPage == null
    }
    val pageLabel = if (spread != null) "${spread.first + 1}–${spread.last + 1}" else "${shown.roundToInt() + 1}"
    val colors = MaterialTheme.colorScheme
    val labelStyle = MaterialTheme.typography.labelLarge.copy(fontFamily = mangaFontFamily(MangaFontScene.NUMBERS),
        fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")
    val totalStyle = SpanStyle(color = colors.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.Normal)
    val reserve = "8".repeat(pageCount.toString().length)
    val reservePage = if (showSpreadRange) "$reserve–$reserve" else reserve
    val reserveLabel = buildAnnotatedString {
        append(reservePage)
        withStyle(totalStyle) { append(" / $reserve") }
    }
    val measurer = rememberTextMeasurer()
    val labelPixels = remember(measurer, reserveLabel, labelStyle) {
        measurer.measure(reserveLabel, labelStyle, maxLines = 1).size.width
    }
    // Measure the ruler's own slot after the desktop inspector and dock actions.
    // Size for the widest spread throughout a drag to keep pointer travel unchanged.
    val fullWidth = with(LocalDensity.current) { labelPixels.toDp() } + 12.dp
    val stacked = fullWidth > maxWidth * .36f
    val pageStyle = if (stacked) labelStyle.copy(fontSize = 14.sp, lineHeight = 18.sp) else labelStyle
    val labelWidth = if (stacked) {
        val pagePixels = remember(measurer, reservePage, pageStyle) {
            maxOf(measurer.measure(reservePage, pageStyle, maxLines = 1).size.width,
                measurer.measure("/ $reserve", pageStyle.copy(fontSize = 11.sp), maxLines = 1).size.width)
        }
        (with(LocalDensity.current) { pagePixels.toDp() } + 12.dp)
            .coerceIn(48.dp, (maxWidth * .42f).coerceAtLeast(48.dp))
    } else fullWidth.coerceAtLeast(48.dp)
    val showWindowsAux = windowsAuxAfterCounter?.let { maxWidth >= labelWidth + it } == true
    val position = when {
        preview != null -> "预览第 $pageLabel 页"
        pendingPage != null -> "正在定位第 $pageLabel 页"
        else -> "第 $pageLabel 页"
    } + "，共 $pageCount 页"

    val engaged = enabled && (pressed || dragged)
    // Back/Escape during a scrub cancels this preview before leaving the reader.
    // Replacing the input owner also retires an outstanding mouse release.
    BackHandler(engaged) {
        preview = null
        cancelRevision++
    }
    DisposableEffect(engaged) {
        if (engaged) interactionChanged(true)
        onDispose { if (engaged) interactionChanged(false) }
    }
    LaunchedEffect(enabled) { if (!enabled) preview = null }
    LaunchedEffect(interactions) {
        interactions.interactions.collect { interaction ->
            if (interaction is DragInteraction.Cancel) preview = null
        }
    }

    val counter: @Composable () -> Unit = {
        val counterInteraction = remember { MutableInteractionSource() }
        val adjusting = pendingPage != null || preview != null
        val counterFill = when {
            adjusting -> colors.primary.copy(alpha = .13f)
            desktop || compactDock -> colors.onSurface.copy(alpha = .055f)
            else -> Color.Transparent
        }
        val counterEnabled = enabled && pageCount > 0
        Box(Modifier.width(labelWidth).heightIn(min = ReaderDockActionSize)
            .then(if (compactDock) Modifier.androidCopyDockPress(counterInteraction, counterEnabled, fill = counterFill)
                else Modifier.clip(RoundedCornerShape(10.dp)).background(counterFill))
            .clickable(enabled = counterEnabled, role = Role.Button, interactionSource = counterInteraction,
                indication = null,
                onClickLabel = "打开页面导航", onClick = onOpenNavigator)
            .then(if (compactDock) Modifier else Modifier.motionPress(counterInteraction, enabled = counterEnabled, pressedScale = .97f))
            .semantics { contentDescription = position }
            .padding(horizontal = 4.dp, vertical = 5.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(buildAnnotatedString {
                    append(pageLabel)
                    if (!stacked) withStyle(totalStyle) { append(" / $pageCount") }
                }, color = if (adjusting) colors.primary else colors.onSurface, style = pageStyle,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                if (stacked) Text(mangaNumberText("/ $pageCount"), color = colors.onSurfaceVariant,
                    fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
            if (desktop) DesktopIconTooltip("定位书页", counterInteraction, enabled && pageCount > 0)
        }
    }
    // Keep the native slider mounted when only the window changes across the compact threshold.
    Column {
        ReaderProgressLane(leading = {
            if (desktop) pageControls(counter) else if (compactDock) counter() else sourceContent?.invoke()
        }, trailing = {
            if (desktop || compactDock) sourceContent?.invoke() else counter()
            statusContent?.invoke(showWindowsAux)
        }) {
            key(cancelRevision) { ReaderSeekBar(
                value = shown,
                onValueChange = { if (enabled) preview = it },
                onValueChangeFinished = {
                    preview?.let {
                        val destination = it.roundToInt().coerceIn(0, lastPage)
                        val changed = if (pendingPage != null) destination != pendingPage
                            else destination != pageIndex && currentSpread?.contains(destination) != true
                        if (enabled && pageCount > 1 && changed) {
                            feedback.perform(FeelEvent.Selection)
                            onSeek(destination)
                        }
                    }
                    preview = null
                },
                valueRange = 0f..lastPage.coerceAtLeast(1).toFloat(),
                modifier = Modifier.fillMaxWidth().padding(start = if (compactDock) 8.dp else if (desktop) 6.dp else 0.dp, end = 4.dp),
                enabled = enabled && pageCount > 1,
                interactions = interactions,
                pageCount = pageCount,
                currentPage = pageIndex,
                collections = collections,
                label = "阅读进度，$position",
            ) }
        }
        if (compactDock) AndroidCopyReaderDockDivider()
    }
}

@Composable
private fun ReaderPageResolutionInfo(pages: List<Page>, headers: Map<String, String>, sourceId: String,
    pageIndex: Int, spread: PageSpread?, enhancementEnabled: Boolean, enhancement: ReaderEnhancementState,
    replacements: Map<Int, ReaderPageReplacement>, enhancementSources: Map<Int, ReaderEnhancementSourceReceipt>) {
    if (pageIndex !in pages.indices) return
    val shownIndices = spread?.takeIf { it.second != null && it.contains(pageIndex) }
        ?.let { listOf(it.first, it.last) } ?: listOf(pageIndex)
    val dimensionRevision by ReaderDimensionCache.revision.collectAsStateWithLifecycle()
    val sourceReceipts = shownIndices.associateWith { enhancementSources[it] }
    val resolutions = remember(shownIndices, pages, headers, sourceId, dimensionRevision,
        enhancement.assets, enhancementEnabled, replacements, sourceReceipts) {
        shownIndices.map { index ->
            val replacement = replacements[index]
            val page = replacement?.page ?: pages.getOrNull(index)
            val ownedHeaders = if (page?.sourceRouteId?.isNotBlank() == true) emptyMap()
                else replacement?.headers ?: headers
            val ownedSource = page?.sourceRouteId?.ifBlank { replacement?.variant?.sourceId ?: sourceId } ?: sourceId
            val originalKey = page?.let { readerPageCacheKey(it, ownedHeaders, ownedSource) }
            val resolvedKey = sourceReceipts[index]?.takeIf { it.originalKey == originalKey }?.resolvedKey ?: originalKey
            val originalSize = resolvedKey?.let(ReaderDimensionCache::get)
                ?: originalKey?.let(ReaderDimensionCache::get)
                ?: page?.takeIf { it.width > 0 && it.height > 0 }?.let { IntSize(it.width, it.height) }
            val asset = enhancement.assets[index]?.takeIf {
                // A matching source version alone cannot prove a URL alias. Use the same
                // resolved cache identity as the live image, including repaired pages.
                enhancementEnabled && page != null && it.identity.pageId == index.toString() &&
                    it.identity.sourceId == ownedSource && it.identity.sourceVersion == readerEnhancementSourceVersion(page) &&
                    it.sourceCacheIdentity == resolvedKey
            }
            index to readerEnhancementResolution(index, originalSize, asset)
        }
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        resolutions.forEach { (index, resolution) ->
            val value = when {
                resolution.enhanced && resolution.originalLabel != null -> "原图 ${resolution.originalLabel} · ${resolution.label}"
                resolution.valueLabel == "—" -> "尺寸待核实"
                else -> resolution.label
            }
            Text("第 ${index + 1} 页 · $value", modifier = Modifier.semantics { contentDescription = resolution.description },
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun rememberReaderTouchExploration(): Boolean =
    dev.mangaflow.ui.motion.LocalTouchExplorationEnabled.current

@Composable
private fun ReaderSpreadDialog(
    visible: Boolean,
    pages: List<Page>,
    currentPage: Int,
    preferences: ReaderPreferences,
    manualSingles: Set<Int>,
    detectedSingles: Set<Int>,
    newWidePages: List<Int>,
    onApplyWidePages: () -> Unit,
    backdrop: HazeState,
    onCoverChange: (Boolean) -> Unit,
    onCorrection: (page: Int, single: Boolean) -> Unit,
    onClearCorrections: () -> Unit,
    onDismiss: () -> Unit,
) {
    val first = currentPage.coerceIn(0, pages.lastIndex.coerceAtLeast(0))
    val original = pages.getOrNull(first)
    val wide = first in detectedSingles || original != null && wideReaderImage(original.width, original.height)
    val colors = MaterialTheme.colorScheme
    MotionDialog(visible = visible, onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val availableHeight = LocalMangaWindow.current.panelHeight
        ReaderDialogSurface(Modifier.padding(horizontal = 16.dp).widthIn(max = 520.dp).fillMaxWidth(), backdrop) {
            Column(Modifier.heightIn(max = availableHeight).padding(horizontal = 18.dp)) {
                ReaderPanelHeading("错页校正", "关闭校正", onDismiss)
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                    .padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("当前从第 ${first + 1} 页开始", color = colors.onSurface, fontSize = 13.sp)
                    Text("把这一页设为独页，后续两页重新配对。原始图片顺序保持不变。",
                        color = colors.onSurfaceVariant, fontSize = 12.sp)
                    if (newWidePages.isNotEmpty()) {
                        val examples = newWidePages.take(3).joinToString("、") { (it + 1).toString() }
                        val suffix = if (newWidePages.size > 3) " 等" else ""
                        Text("按原图尺寸识别出宽幅画面 · 第 $examples 页$suffix",
                            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { onApplyWidePages(); onDismiss() },
                            modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("将 ${newWidePages.size} 张宽幅图独立显示")
                        }
                    }
                    ReaderToggle("封面独页", preferences.coverAlone) { onCoverChange(it); onDismiss() }
                    if (first == 0 && preferences.coverAlone) {
                        Text("封面已经独立。关闭上方开关可让第一页参与拼页。", color = colors.onSurfaceVariant, fontSize = 12.sp)
                    } else if (wide) {
                        Text("这一页是宽幅原图，保持整页显示。", color = colors.onSurfaceVariant, fontSize = 12.sp)
                    } else {
                        TextButton(onClick = {
                            onCorrection(first, first !in manualSingles)
                            onDismiss()
                        }) {
                            Text(if (first in manualSingles) "恢复第 ${first + 1} 页的自动拼接"
                                else "第 ${first + 1} 页独立，后续重新配对", color = colors.onSurface, fontSize = 13.sp)
                        }
                    }
                    if (manualSingles.isNotEmpty()) TextButton(onClick = { onClearCorrections(); onDismiss() }) {
                        Text("清除本章调整", color = colors.onSurfaceVariant, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

private fun DownloadEntry.readerCatalogDownload(): String {
    val phase = when (status) {
        DownloadStatus.PAUSED -> "下载暂停"
        DownloadStatus.WAITING -> "等待恢复"
        DownloadStatus.FAILED -> "下载失败"
        else -> return chapterDownloadLabel(this, null)
    }
    return if (completedPages > 0 && totalPages > 0) "$phase · 已存 $completedPages/$totalPages 页" else phase
}

private class ReaderDirectoryDownloads(entries: List<DownloadEntry>) {
    val byChapter = entries.associateBy { it.chapter.id }
    val completed = buildSet<String> {
        for ((id, entry) in byChapter) if (entry.status == DownloadStatus.COMPLETED) add(id)
    }
}

/** Keep changes to the current or downloading chapter local to the affected row. */
@Composable
private fun ReaderChapterCell(
    chapter: Chapter, selected: Boolean, active: Boolean, list: Boolean, expanded: Boolean,
    groupLabel: String?, progress: ReadingProgress?, historyKnown: Boolean, download: DownloadEntry?,
    highlight: Modifier, onSelect: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val desktop = platformKind == PlatformKind.DESKTOP
    val interaction = remember(chapter.id) { MutableInteractionSource() }
    val hovered = desktop && interaction.collectIsHoveredAsState().value
    val reading = when {
        selected -> "正在读"
        !list && !expanded -> null
        detailReadingFraction(progress) == 1f -> "已读完"
        progress != null && list -> detailReadingPage(progress)?.let { "读至 $it/${progress.pageCount} 页" }
        else -> detailReadingPercent(progress)?.let { "$it%" }
    }
    val metadata = remember(groupLabel, reading, download, list) {
        val saved = if (list) download?.readerCatalogDownload() else null
        listOfNotNull(groupLabel, reading, saved).joinToString(" · ")
    }
    val fill = when {
        selected -> colors.primary.copy(alpha = if (hovered) .18f else .13f)
        hovered -> colors.onSurface.copy(alpha = .075f)
        list -> Color.Transparent
        else -> colors.onSurface.copy(alpha = .042f)
    }
    Row(Modifier.fillMaxWidth().heightIn(min = if (list && !desktop) 56.dp else 48.dp)
        .clip(RoundedCornerShape(12.dp)).background(fill).then(highlight)
        .selectable(selected = selected, enabled = active, role = Role.RadioButton,
            interactionSource = interaction, indication = null, onClick = { onSelect(chapter.id) })
        .motionPress(interaction, enabled = active, pressedScale = .985f)
        .padding(start = if (list) 5.dp else 3.dp, end = if (list) 12.dp else 6.dp,
            top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(if (list) 12.dp else 6.dp), contentAlignment = Alignment.CenterStart) {
            if (selected) Spacer(Modifier.size(3.dp, 19.dp).background(colors.primary, CircleShape))
        }
        Column(Modifier.weight(1f)) {
            Text(mangaNumberText(chapter.title), color = if (selected) colors.primary else colors.onSurface,
                fontSize = if (list) 15.sp else 13.sp, lineHeight = if (list) 21.sp else 18.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = if (list) 3 else 2, overflow = TextOverflow.Ellipsis)
            if ((list || expanded) && metadata.isNotEmpty()) Text(mangaNumberText(metadata),
                color = colors.onSurfaceVariant, fontSize = 11.sp, lineHeight = 16.sp,
                maxLines = if (list) 2 else 1, overflow = TextOverflow.Ellipsis)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            ChapterReadMark(progress, known = historyKnown)
            if (download != null) ChapterDownloadMark(download, showDownload = false, size = 13.dp)
        }
        if (list && !desktop) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null,
            Modifier.padding(start = 8.dp).size(18.dp), tint = colors.onSurfaceVariant)
    }
}

@Composable
private fun ReaderChaptersDialog(
    visible: Boolean,
    details: Boolean,
    onDetails: (Boolean) -> Unit,
    backdrop: HazeState,
    manga: Manga,
    library: LibraryStore,
    chapters: List<Chapter>,
    currentId: String,
    downloadStore: DownloadStore,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onSelect: (String) -> Unit,
    embedded: Boolean = false,
    query: String,
    onQuery: (String) -> Unit,
    focusRequest: Int,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val desktop = platformKind == PlatformKind.DESKTOP
    val android = platformKind == PlatformKind.ANDROID
    val groupPositions = key(manga.id, if (embedded) null else currentId) { rememberSaveableStateHolder() }
    val positions = rememberChapterPositions(manga, library, active = visible)
    val catalogBusy = rememberDelayedBusy(visible && loading)
    var searchExpanded by rememberSaveable(manga.id) { mutableStateOf(false) }
    var mobileFindRequest by rememberSaveable(manga.id) { mutableIntStateOf(0) }
    val searchVisible = desktop || android && searchExpanded
    val search = query.trim().takeIf { searchVisible }.orEmpty()
    val searching = search.isNotEmpty()
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val panel: @Composable () -> Unit = {
        // Project only while the catalog is mounted. A group switch reuses membership
        // and only orders the groups that are actually displayed.
        val grouped = remember(chapters) { chapters.groupBy(Chapter::group) }
        val groups = remember(chapters) { grouped.keys.toList() }
        val groupLabels = remember(groups) { groups.map(::chapterGroupLabel) }
        val currentGroup = remember(chapters, currentId) { chapters.firstOrNull { it.id == currentId }?.group }
        val results = rememberMatchingChapters(chapters, search)
        val openMatch = if (desktop) results?.singleOrNull() else null
        val focus = LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current
        val stackHeading = android && (LocalMangaWindow.current.width < 390.dp || fontScale > 1.2f)
        val headingActionSize = if (embedded) 36.dp else if (desktop) 40.dp else 48.dp
        var selectedGroup by rememberSaveable(manga.id, currentId) { mutableStateOf<String?>(null) }
        var locateCurrent by remember(manga.id, currentId, currentGroup, visible) { mutableStateOf<Any?>(null) }
        val group = selectedGroup?.takeIf { it in groups } ?: currentGroup ?: groups.firstOrNull().orEmpty()
        var completedOnly by remember(manga.id, visible, group) { mutableStateOf(false) }
        val downloadFlow = remember(downloadStore, manga.id) {
            // This read-only list displays chapter state and saved pages. Byte ticks and
            // speed samples still reach the download tools without rebuilding this grid.
            downloadStore.observeManga(manga.id).distinctUntilChanged { before, after ->
                before.size == after.size && before.indices.all { index ->
                    val old = before[index]
                    val new = after[index]
                    old === new || old.chapter.id == new.chapter.id && old.status == new.status &&
                        old.completedPages == new.completedPages && old.totalPages == new.totalPages
                }
            }.map { ReaderDirectoryDownloads(it) }.flowOn(Dispatchers.Default)
        }
        val initialDownloads = remember(downloadStore, manga.id) {
            ReaderDirectoryDownloads(downloadStore.mangaEntries(manga.id))
        }
        val downloads by downloadFlow.collectAsStateWithLifecycle(initialValue = initialDownloads)
        val saved = downloads.byChapter
        val completedIds = downloads.completed
        val members = grouped[group].orEmpty()
        val completedCount = remember(members, completedIds) {
            if (completedIds.isEmpty()) 0 else members.count { it.id in completedIds }
        }
        val visibleCount = if (completedOnly) completedCount else members.size
        val surface = if (embedded) Modifier.fillMaxSize().motionInputGate(visible)
            else Modifier.padding(horizontal = 16.dp).widthIn(max = 600.dp).fillMaxWidth()
        ReaderDialogSurface(surface, backdrop, dialogWindow = !embedded) {
            Column((if (embedded) Modifier.fillMaxSize() else Modifier.heightIn(max = LocalMangaWindow.current.panelHeight))
                .padding(horizontal = if (embedded) 14.dp else 16.dp, vertical = if (embedded) 2.dp else 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val countLabel = when {
                        chapters.isEmpty() && loading -> "正在读取"
                        chapters.isEmpty() && error != null -> "读取失败"
                        results == null -> "正在查找"
                        searching && loading && results.isEmpty() -> "正在补全目录"
                        android && searching -> "找到 ${results.size} 章"
                        searching -> "${results.size} 章"
                        else -> "$visibleCount 章"
                    }
                    if (embedded) Text(mangaNumberText(countLabel), Modifier.weight(1f).padding(start = 2.dp),
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    else if (stackHeading) Column(Modifier.weight(1f).padding(end = 4.dp)) {
                        Text("章节", style = MaterialTheme.typography.titleLarge, maxLines = 1)
                        Text(countLabel, color = colors.onSurfaceVariant, fontSize = 11.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else {
                        Text("章节", Modifier.semantics { heading() },
                            style = if (desktop) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                            fontWeight = if (desktop) FontWeight.SemiBold else null)
                        Text(mangaNumberText(countLabel), Modifier.weight(1f).padding(start = 8.dp),
                            color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if ((!desktop && !android) || catalogBusy) Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                        if (catalogBusy) CircularProgressIndicator(Modifier.size(13.dp)
                            .semantics { contentDescription = "正在补全章节目录" }, color = colors.onSurfaceVariant, strokeWidth = 1.5.dp)
                    }
                    if (android && (chapters.isNotEmpty() || searchExpanded)) {
                        val searchLabel = if (searchExpanded) "收起章节搜索" else "查找章节"
                        ReaderIcon(if (searchExpanded) Icons.Rounded.ExpandLess else Icons.Outlined.Search,
                            searchLabel, interactive = visible) {
                            if (searchExpanded) {
                                keyboard?.hide()
                                focus.clearFocus(force = true)
                                onQuery("")
                                searchExpanded = false
                            } else {
                                searchExpanded = true
                                mobileFindRequest++
                            }
                        }
                    }
                    ReaderIcon(Icons.Outlined.MyLocation, "定位当前话", enabled = currentGroup != null,
                        interactive = visible, buttonSize = headingActionSize) {
                        if (android && searchExpanded) {
                            keyboard?.hide()
                            focus.clearFocus(force = true)
                            searchExpanded = false
                        }
                        onQuery("")
                        completedOnly = false
                        selectedGroup = null
                        locateCurrent = Any()
                    }
                    ReaderIcon(Icons.Rounded.Refresh, "刷新目录", enabled = !loading, interactive = visible,
                        buttonSize = headingActionSize, onClick = onRetry)
                    if (!embedded) ReaderIcon(Icons.Rounded.Close, "关闭目录", buttonSize = headingActionSize, onClick = onDismiss)
                }
                if (searchVisible) ChapterSearchField(
                    query, { locateCurrent = null; onQuery(it) }, if (android) mobileFindRequest else focusRequest, visible,
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    onOpenMatch = openMatch?.let { match -> { onSelect(match.id) } },
                    openMatchKey = openMatch,
                    showKeyboardOnOpen = android,
                    acceptNumpadEnter = desktop,
                )
                if (groups.size > 1 && !searching) MotionTabs(
                    selected = groups.indexOf(group), labels = groupLabels, enabled = visible, onSelect = {
                        locateCurrent = null
                        selectedGroup = groups[it]
                    },
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    compact = true, controlHeight = 48.dp, underline = true,
                    indicator = colors.onSurface.copy(alpha = .75f), fontSize = 12.sp,
                )
                if (!searching && chapters.isNotEmpty()) Row(Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically) {
                    MotionTabs(selected = if (details) 1 else 0,
                        labels = listOf("网格", "列表"), enabled = visible,
                        tooltips = listOf("紧凑章节网格", "列表显示阅读和下载进度"),
                        compact = true, controlHeight = 48.dp, fontSize = 12.sp,
                        modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        onSelect = { choice ->
                            locateCurrent = null
                            onDetails(choice == 1)
                        })
                    if (completedCount > 0 || completedOnly) {
                        val label = if (completedOnly) "显示本组全部章节" else "只看本组已下载的 $completedCount 章"
                        TextButton(onClick = { locateCurrent = null; completedOnly = !completedOnly },
                            enabled = visible, modifier = Modifier.heightIn(min = 48.dp)
                                .semantics { contentDescription = label },
                            contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Icon(if (completedOnly) Icons.Rounded.Check else Icons.Rounded.Download,
                                null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (completedOnly) "显示全部" else "已下载 $completedCount",
                                style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (!loading && error != null) Text(error, Modifier.padding(vertical = 6.dp),
                    color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                MotionTabContent(
                    selected = group,
                    modifier = (if (embedded) Modifier.weight(1f).fillMaxWidth()
                        else Modifier.weight(1f, fill = false).fillMaxWidth().heightIn(max = 450.dp)),
                    contentKey = { it }, order = { groups.indexOf(it) },
                    fillContent = embedded,
                ) { targetGroup -> groupPositions.SaveableStateProvider(targetGroup) {
                    val active = visible && targetGroup == group
                    val groupChapters = remember(grouped[targetGroup]) {
                        val members = grouped[targetGroup].orEmpty()
                        if ((1 until members.size).any { members[it - 1].index > members[it].index })
                            members.sortedBy(Chapter::index)
                        else members
                    }
                    // Search stays global. A filter is local to the group and never
                    // changes the source, variant or chapter opened by a row.
                    val targetChapters = when {
                        searching -> results
                        completedOnly -> remember(groupChapters, completedIds) {
                            groupChapters.filter { it.id in completedIds }
                        }
                        else -> groupChapters
                    }
                    // Both layouts share one keyed grid, so changing the density
                    // keeps the visible chapter instead of returning to the current one.
                    val listResults = searching || details
                    val longTitles = !listResults && remember(groupChapters) {
                        chapterTitlesNeedRoom(groupChapters.asSequence())
                    }
                    val precedingItems = if (listResults || longTitles) 2 else 6
                    val initialIndex = remember(groupChapters, currentId) { groupChapters.indexOfFirst { it.id == currentId } }
                    val catalogPosition = rememberLazyGridState(
                        initialFirstVisibleItemIndex = (initialIndex - precedingItems).coerceAtLeast(0))
                    val searchPosition = rememberLazyGridState()
                    val completedPosition = rememberLazyGridState()
                    val state = when {
                        searching -> searchPosition
                        completedOnly -> completedPosition
                        else -> catalogPosition
                    }
                    var positioned by rememberSaveable { mutableStateOf(initialIndex >= 0) }
                    var appliedSearch by rememberSaveable { mutableStateOf("") }
                    val currentIndex by rememberUpdatedState(initialIndex)
                    val motion = LocalMotionEnabled.current
                    val request = locateCurrent
                    val highlight = remember(request, active, searching) { Animatable(0f) }
                    LaunchedEffect(active, request, searching, completedOnly, motion) {
                        if (!active) {
                            state.stopScroll()
                        } else if (completedOnly) {
                            // The full-directory anchor belongs only to catalogPosition.
                            return@LaunchedEffect
                        } else if (!searching && request != null && currentIndex >= 0) {
                            positioned = true
                            val layout = state.layoutInfo
                            val row = layout.visibleItemsInfo.firstOrNull { it.key == currentId && it.index == currentIndex }
                            if (state.isScrollInProgress || row == null || row.offset.y < layout.viewportStartOffset ||
                                row.offset.y + row.size.height > layout.viewportEndOffset) {
                                state.requestScrollToItem(currentIndex)
                            }
                            highlight.snapTo(1f)
                            if (motion) highlight.animateTo(0f, tween(640, easing = MangaMotion.ExitEasing))
                            else delay(420)
                            if (locateCurrent === request) locateCurrent = null
                        } else if (!searching && !positioned) {
                            // Locate a chapter that arrives late only while the reader is still at the top.
                            // After this first placement the keyed grid owns its scroll anchor.
                            val (moved, index) = snapshotFlow {
                                val moved = state.isScrollInProgress || state.firstVisibleItemIndex != 0 ||
                                    state.firstVisibleItemScrollOffset != 0
                                moved to currentIndex
                            }.first { (moved, index) -> moved || index >= 0 }
                            positioned = true
                            if (moved) {
                                if (selectedGroup == null) selectedGroup = targetGroup
                            } else state.requestScrollToItem((index - precedingItems).coerceAtLeast(0))
                        }
                    }
                    LaunchedEffect(active, search, targetChapters != null) {
                        if (active && targetChapters != null && search != appliedSearch) {
                            appliedSearch = search
                            if (searching) searchPosition.requestScrollToItem(0)
                        }
                    }
                    // Keep the input still and the previous scroll state detached while matching.
                    Box(if (searching) Modifier.fillMaxSize() else Modifier.fillMaxWidth()) {
                    if (targetChapters == null) return@Box
                    LazyVerticalGrid(
                        columns = if (listResults) GridCells.Fixed(1) else
                            GridCells.Adaptive((if (longTitles) 126.dp else 72.dp) * fontScale), state = state,
                        modifier = Modifier.fillMaxWidth().padding(end = if (desktop) 10.dp else 0.dp),
                        userScrollEnabled = active,
                        contentPadding = PaddingValues(top = 10.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(if (desktop && listResults) 2.dp else 6.dp),
                    ) {
                        if (searching && targetChapters.isEmpty() && !loading && (error == null || chapters.isNotEmpty())) item(span = {
                            androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan)
                        }) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("没有符合条件的章节", color = colors.onSurfaceVariant, fontSize = 12.sp,
                                    modifier = Modifier.weight(1f).padding(vertical = 12.dp))
                                TextButton(onClick = { onQuery("") }, enabled = active) { Text("清除搜索") }
                            }
                        }
                        if (!searching && targetChapters.isEmpty() && !loading && error == null) item(span = {
                            androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan)
                        }) {
                            Text(if (completedOnly) "本组暂无已下载的章节" else "暂无章节",
                                color = colors.onSurfaceVariant, fontSize = 13.sp,
                                modifier = Modifier.padding(vertical = 12.dp))
                        }
                        items(targetChapters, key = Chapter::id, span = if (listResults) {
                            { _ -> androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }
                        } else null) { chapter ->
                            val selected = chapter.id == currentId
                            ReaderChapterCell(
                                chapter = chapter, selected = selected, active = active,
                                list = listResults, expanded = longTitles,
                                groupLabel = if (searching && groups.size > 1) chapterGroupLabel(chapter.group) else null,
                                progress = positions?.get(chapter.id), historyKnown = positions != null,
                                download = saved[chapter.id],
                                highlight = if (selected && request != null && active && !searching) Modifier.drawBehind {
                                    drawRect(colors.primary.copy(alpha = .16f * highlight.value))
                                } else Modifier,
                                onSelect = onSelect,
                            )
                        }
                    }
                    DesktopVerticalScrollbar(state, Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 2.dp))
                    }
                } }
            }
        }
    }
    if (embedded) panel()
    else MotionDialog(visible = visible, onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        onClosed = if (android) ({
            searchExpanded = false
            onQuery("")
        }) else null,
        content = panel)
}

@Composable
internal fun ReaderPanelHeading(title: String, closeLabel: String, onDismiss: () -> Unit) {
    val desktop = platformKind == PlatformKind.DESKTOP
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, color = MaterialTheme.colorScheme.onSurface,
            style = if (desktop) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
            fontWeight = if (desktop) FontWeight.SemiBold else null)
        ReaderIcon(Icons.Rounded.Close, closeLabel, buttonSize = if (desktop) 40.dp else 48.dp, onClick = onDismiss)
    }
}

/** The reader owns the action; the shared micro icon observes the existing download entry. */
@Composable
private fun ReaderDownloadAction(
    chapterId: String,
    entry: DownloadEntry?,
    submitting: Boolean,
    label: String,
    enabled: Boolean,
    interactive: Boolean,
    onClick: () -> Unit,
) {
    val state = when {
        submitting -> CompactDownloadState.DOWNLOADING
        entry?.status == DownloadStatus.QUEUED || entry?.status == DownloadStatus.WAITING -> CompactDownloadState.WAITING
        entry?.status == DownloadStatus.RUNNING -> CompactDownloadState.DOWNLOADING
        entry?.status == DownloadStatus.PAUSED -> CompactDownloadState.PAUSED
        entry?.status == DownloadStatus.COMPLETED -> CompactDownloadState.COMPLETE
        entry?.status == DownloadStatus.FAILED -> CompactDownloadState.ERROR
        else -> CompactDownloadState.AVAILABLE
    }
    val progress = entry?.takeIf { it.totalPages > 0 }?.let {
        it.completedPages.toFloat() / it.totalPages
    }
    val actionFinished = LocalReaderActionFinished.current
    MotionIconButton({ onClick(); actionFinished() }, enabled = enabled && interactive,
        modifier = Modifier.size(ReaderDockActionSize), tooltip = label) {
        key(chapterId) {
            CompactDownloadIcon(state, progress = if (submitting) null else progress,
                contentDescription = label,
                activeIcon = if (submitting) Icons.Rounded.Download else Icons.Rounded.Pause)
        }
    }
}

@Composable
private fun ReaderIcon(icon: ImageVector, label: String, enabled: Boolean = true, interactive: Boolean = true,
    emphasis: Float = .82f, buttonSize: Dp = 48.dp, onClick: () -> Unit) {
    // MotionIconButton supplies the disabled opacity for the entire glyph.
    val tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled && interactive) emphasis else 1f)
    val actionFinished = LocalReaderActionFinished.current
    val glyph = when (icon) {
        Icons.AutoMirrored.Rounded.ArrowBack, Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
        Icons.Outlined.SkipPrevious -> GlyphMotion.Back
        Icons.AutoMirrored.Rounded.KeyboardArrowRight, Icons.Outlined.SkipNext -> GlyphMotion.Forward
        Icons.Rounded.Refresh, Icons.Rounded.AutoAwesome -> GlyphMotion.Rotate
        Icons.Outlined.Search -> GlyphMotion.Search
        Icons.AutoMirrored.Outlined.MenuBook -> GlyphMotion.Bookmark
        else -> GlyphMotion.Lift
    }
    MotionIconButton(onClick = { onClick(); actionFinished() }, enabled = enabled && interactive,
        modifier = Modifier.size(buttonSize), tooltip = label, glyphMotion = glyph) {
        Icon(icon, label, Modifier.size(21.dp), tint = tint)
    }
}

private fun ReaderTheme.background() = when (this) { ReaderTheme.INK -> Color(0xFF101012); ReaderTheme.PAPER -> Color(0xFFF7F6F2); ReaderTheme.SEPIA -> Color(0xFFECE4D5) }
private fun ReaderTheme.foreground() = if (this == ReaderTheme.INK) Color.White else Color(0xFF242426)

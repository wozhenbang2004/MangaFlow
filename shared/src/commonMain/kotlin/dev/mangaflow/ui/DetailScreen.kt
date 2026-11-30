package dev.mangaflow.ui

import dev.mangaflow.experience.sourceNetwork

import dev.mangaflow.typography.MangaFontScene

import dev.mangaflow.ui.platform.*

import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding

import coil3.Image as CoilImage
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.zIndex
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import dev.mangaflow.platform.LocalMangaContext as LocalContext
import dev.mangaflow.platform.*
import dev.mangaflow.platform.storage.applicationContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.IntOffset
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Constraints
import coil3.compose.rememberAsyncImagePainter
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.data.Chapter
import dev.mangaflow.data.sourceDisplayName
import dev.mangaflow.data.ChapterVariant
import dev.mangaflow.net.DownloadRouteMode
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaTag
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.data.MangaDetail
import dev.mangaflow.data.Page
import dev.mangaflow.data.MangaReview
import dev.mangaflow.data.ReviewPage
import dev.mangaflow.data.ReviewSource
import dev.mangaflow.storage.DownloadEntry
import dev.mangaflow.storage.DetailAppearanceStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.storage.DownloadStatus
import dev.mangaflow.storage.ChapterPreparationState
import dev.mangaflow.storage.ReadingProgress
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.BackHandler
import dev.mangaflow.ui.motion.rememberKeyboardNavigation
import dev.mangaflow.ui.motion.motionFocusVisible
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionTextButton
import androidx.compose.foundation.layout.PaddingValues
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionSwap
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTabContent
import dev.mangaflow.ui.motion.motionPress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal val DetailBackground: Color @Composable get() = MaterialTheme.colorScheme.background
internal val DetailSurface: Color @Composable get() = MaterialTheme.colorScheme.surfaceVariant
private val LandscapeWorkColors = darkColorScheme(
    primary = Color(0xFFE5DCE9),
    onPrimary = Color(0xFF242027),
    primaryContainer = Color(0xFF39313F),
    onPrimaryContainer = Color(0xFFF1E7F3),
    background = Color(0xFF151920),
    onBackground = Color(0xFFFDFBF8),
    surface = Color(0xFF1C2028),
    onSurface = Color(0xFFFDFBF8),
    surfaceVariant = Color(0xFF30343D),
    onSurfaceVariant = Color(0xFFCAC7CD),
    outline = Color(0xFF777680),
    outlineVariant = Color(0xFF464953),
    surfaceContainerLow = Color(0xFF1B1F26),
    surfaceContainer = Color(0xFF22262E),
    surfaceContainerHigh = Color(0xFF292D36),
    surfaceContainerHighest = Color(0xFF333741),
)

internal val DetailForeground: Color @Composable get() = MaterialTheme.colorScheme.onSurface
internal val DetailSecondary: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
internal val DetailMuted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .85f)
internal val DetailLine: Color @Composable get() = MaterialTheme.colorScheme.onSurface.copy(alpha = .08f)

private data class DetailSectionPlacement(
    val modifier: Modifier,
    val bottomPadding: Dp,
    val interactive: Boolean = true,
    val closeFocus: FocusRequester? = null,
    val onClose: (() -> Unit)? = null,
    val onSearch: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    manga: Manga,
    detail: MangaDetail?,
    loading: Boolean,
    error: String?,
    reviews: List<ReviewSource>,
    reviewsLoading: Boolean,
    isFavorite: Boolean,
    progress: ReadingProgress?,
    chapterPositions: Map<String, ReadingProgress>?,
    downloadEntries: List<DownloadEntry>,
    loadVolumeCover: suspend (Chapter, Boolean) -> Page,
    volumeImageHeaders: (Chapter) -> Map<String, String>,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRead: (Chapter) -> Unit,
    onContinue: (ReadingProgress) -> Unit,
    onDownload: (Chapter, DownloadRouteMode?) -> Unit,
    onDownloadVariant: (Chapter, ChapterVariant, DownloadRouteMode?) -> Unit,
    onAuthor: ((Manga, String) -> Unit)? = { _, _ -> },
    onTag: ((Manga, String) -> Unit)? = { _, _ -> },
    onReviewMore: (String) -> Unit = {},
    onReviewRetry: (String) -> Unit = {},
    onReviewMatch: (String, String) -> Unit = { _, _ -> },
    onReviewRelink: (String) -> Unit = {},
    loadReplies: suspend (ReviewSource, MangaReview, Int) -> ReviewPage = { _, _, _ -> ReviewPage(emptyList()) },
    active: Boolean = true,
    onRestart: (Chapter) -> Unit = onRead,
    wallpaper: @Composable () -> Unit = {},
    onReadVariant: (Chapter, ChapterVariant) -> Unit = { _, _ -> },
    onSetPreferredSource: (String) -> Unit = {},
    onClearChapterSource: (Chapter) -> Unit = {},
    onSplitVariant: (Chapter, ChapterVariant) -> Unit = { _, _ -> },
    onRelinkVariant: (Chapter, ChapterVariant, Chapter) -> Unit = { _, _, _ -> },
    onManageSources: () -> Unit = {},
    onCancelSourceSelection: () -> Unit = {},
    sourceLoading: Boolean = false,
    sourceError: String? = null,
    sourcesChecking: Boolean = false,
    pendingSourceCount: Int = 0,
    repository: MangaRepository? = null,
    commentsAvailable: Boolean = true,
    sourceCommentsContent: (@Composable (Modifier, Dp, Int, Boolean) -> Unit)? = null,
    downloadPreparations: List<ChapterPreparationState> = emptyList(),
    cloudProgress: CopyProgressHintState? = null,
    onAdoptCloudProgress: (() -> Unit)? = null,
    onRetryCloudProgress: (() -> Unit)? = null,
    preferredResumeChapter: Chapter? = null,
    onContinuePreferred: (() -> Unit)? = null,
    onOriginal: (MangaTag) -> Unit = {},
    adultProfile: Boolean = false,
    onOpenTracking: (() -> Unit)? = null,
    desktopFindRequest: Int = 0,
    onDesktopFindHandled: (Int) -> Unit = {},
    onFavoriteResult: (((Boolean) -> Unit) -> Unit)? = null,
) {
    val current = detail?.manga ?: manga
    // Layout parity is independent of provider capability; restricted metadata actions
    // still use the same explicit profile gates as the catalogue and introduction.
    val window = LocalMangaWindow.current
    val artworkFirst = platformKind != PlatformKind.IOS || window.width > window.height
    var batchChapterIds by remember(current.id) { mutableStateOf<Set<String>?>(null) }
    var pendingDownload by remember(current.id) { mutableStateOf<Chapter?>(null) }
    var pendingDownloadAnchor by remember(current.id) { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val downloadSourceEntries = remember(downloadEntries) { downloadEntries.associateBy { it.chapter.id } }
    val preparingSources = remember(downloadPreparations, current.id) {
        downloadPreparations.filter { it.manga.id == current.id }.associateBy { it.chapter.id }
    }
    LaunchedEffect(active, current.id) {
        if (!active) {
            pendingDownload = null
            batchChapterIds = null
        }
    }
    val downloaded = remember(downloadEntries, manga.id) {
        downloadEntries.filter { it.manga.id == manga.id }.associateBy { it.chapter.id }
    }
    val chapters = remember(detail, downloaded) {
        detail?.chapters ?: downloaded.values.filter { it.status == DownloadStatus.COMPLETED }
            .map(DownloadEntry::chapter).distinctBy(Chapter::id).sortedBy(Chapter::index)
    }
    val sourceCount = remember(chapters) {
        chapters.asSequence().flatMap { it.variants.asSequence() }.map { it.sourceId }
            .filter(String::isNotBlank).distinct().count()
    }
    val resume = progress?.takeIf { it.manga.id == manga.id && it.chapterId.isNotBlank() }
    val copyProgress = cloudProgress?.takeIf { it.mangaId == current.id && it.owner != null }
    var landscapePanelChoice by rememberSaveable(manga.id) { mutableStateOf<Boolean?>(null) }
    var section by rememberSaveable(manga.id) { mutableIntStateOf(0) }
    var handledFindRequest by rememberSaveable(manga.id) { mutableIntStateOf(0) }
    var chapterLocateRevision by rememberSaveable(manga.id) { mutableIntStateOf(0) }
    var chapterDownloadMode by rememberSaveable(manga.id) { mutableStateOf(false) }
    val sections = rememberSaveableStateHolder()
    val activeSection = if (commentsAvailable) section.coerceIn(0, 1) else 0

    var fullIntroduction by rememberSaveable(manga.id) { mutableStateOf(false) }
    var fullRatings by rememberSaveable(manga.id) { mutableStateOf(false) }
    var commentFilterOpen by remember(manga.id) { mutableStateOf(false) }
    var commentFilterChanged by remember(manga.id) { mutableStateOf(false) }
    var dockHidden by remember(manga.id) { mutableStateOf(false) }
    val dockTravel = remember(manga.id) { floatArrayOf(0f) }
    var commentsList by remember(manga.id) { mutableStateOf<LazyListState?>(null) }
    var commentsOpenRevision by remember(manga.id) { mutableIntStateOf(0) }
    val commentCount = detailCommentCount(reviews)
    LaunchedEffect(active, desktopFindRequest) {
        if (active && desktopFindRequest > 0 && desktopFindRequest != handledFindRequest) {
            handledFindRequest = desktopFindRequest
            landscapePanelChoice = true
            section = 0
            commentFilterOpen = false
            onDesktopFindHandled(desktopFindRequest)
        }
    }
    LaunchedEffect(commentsAvailable) {
        if (!commentsAvailable) {
            section = 0
            commentFilterOpen = false
            commentsList = null
            dockHidden = false
            dockTravel[0] = 0f
        }
    }
    var coverFailed by remember(current.sourceId, current.id, current.coverUrl) { mutableStateOf(false) }
    var coverRetry by remember(current.sourceId, current.id, current.coverUrl) { mutableIntStateOf(0) }
    var coverBitmap by remember(current.sourceId, current.id, current.coverUrl) { mutableStateOf<CoilImage?>(null) }
    var extractedCoverColor by remember(current.coverUrl) {
        mutableStateOf(FeaturedCoverColors.get(current.coverUrl))
    }
    val context = LocalContext.current
    val appearanceStore = remember(context) { DetailAppearanceStore.get(context) }
    val appearance by appearanceStore.state.collectAsStateWithLifecycle()
    val motion = LocalMotionEnabled.current
    LaunchedEffect(current.coverUrl, coverBitmap) {
        val bitmap = coverBitmap ?: return@LaunchedEffect
        val color = FeaturedCoverColors.get(current.coverUrl)
            ?: withContext(Dispatchers.Default) { FeaturedCoverColors.extract(current.coverUrl, bitmap) }
        if (color != null) extractedCoverColor = color
    }
    val coverColor = extractedCoverColor ?: DetailSurface
    val atmosphereColor by animateColorAsState(lerp(DetailBackground, coverColor, .48f),
        animationSpec = if (motion) tween(420, easing = MangaMotion.EnterEasing) else snap(),
        label = "detail-artwork-atmosphere")
    val informationTone by animateColorAsState(lerp(DetailBackground, coverColor,
        if (DetailBackground.luminance() > .5f) .035f else .07f),
        animationSpec = if (motion) tween(420, easing = MangaMotion.EnterEasing) else snap(),
        label = "detail-information-tone")
    val lightDetail = DetailBackground.luminance() > .5f
    val accessibility = LocalPlatformAccessibilityPreferences.current
    val opaqueInformation = accessibility.reduceTransparency || accessibility.increaseContrast
    val dockDensity = LocalDensity.current
    val landscapeTools = artworkFirst && window.width > window.height
    val compactLandscape = landscapeTools && isCompactLandscapeViewport(window.width, window.height)
    var measuredDockHeight by remember(current.id, dockDensity, compactLandscape) { mutableIntStateOf(0) }
    val requestedCoverWidth = with(dockDensity) { (window.width * .5f).roundToPx() }.coerceIn(320, 1024)
    // Resize the artwork continuously, but do not restart Coil for every window pixel.
    // Round decode requests upward so the existing detail requirement is never reduced.
    val bookDecodeWidth = if (platformKind == PlatformKind.DESKTOP || artworkFirst)
        ((requestedCoverWidth + 127) / 128 * 128).coerceAtMost(1024) else requestedCoverWidth
    val stagePixels = with(dockDensity) { window.width.roundToPx() }.coerceIn(320, 2048)
    val coverDecodeWidth = if (landscapeTools) (stagePixels + 127) / 128 * 128 else bookDecodeWidth
    val coverDecodeHeight = bookDecodeWidth * 3 / 2
    val coverIdentity = repository?.let { mangaCoverIdentity(current, it) }
    val coverKey = coverIdentity?.cacheKey ?: current.coverUrl
    val coverRequest = remember(context, current.coverUrl, current.sourceUrl, current.id, coverIdentity, coverRetry,
        coverDecodeWidth, coverDecodeHeight) {
        ImageRequest.Builder(imagePlatformContext(context)).data(coverIdentity?.url ?: current.coverUrl)
            .sourceNetwork(dev.mangaflow.data.SourceKeys.decodeManga(current.id).sourceId)
            .softwareBitmap()
            .size(coverDecodeWidth, coverDecodeHeight)
            .httpHeaders(NetworkHeaders.Builder().apply {
                coverIdentity?.headers?.forEach { (name, value) -> set(name, value) }
            }.build())
            .crossfade(0)
            .diskCacheKey(coverKey)
            .placeholderMemoryCacheKey("manga-cover:" + coverKey)
            .memoryCacheKey("detail-cover:$coverKey:$coverRetry").build()
    }
    // Fitted cover and any cover-derived environment share one request and one decoded image.
    val coverPainter = if (current.coverUrl.isBlank()) ColorPainter(DetailSurface) else key(current.sourceId, current.id, coverKey) {
        rememberAsyncImagePainter(coverRequest, contentScale = ContentScale.Fit,
            onError = { coverFailed = true }, onSuccess = { result ->
                coverFailed = false
                coverBitmap = result.result.image
            })
    }
    val atmosphereBlur = remember(appearance.blur) {
        HazeBlurStyle {
            blurRadius(appearance.blur.dp)
            backgroundColor(Color.Transparent)
            colorEffects(emptyList())
            noiseFactor(0f)
            blurredEdgeTreatment(BlurredEdgeTreatment.Unbounded)
        }
    }
    val scope = rememberCoroutineScope()
    var contentsJump by remember { mutableStateOf<Job?>(null) }
    var catalogGrid by remember(current.id) { mutableStateOf<LazyGridState?>(null) }
    val artworkBackdrop = rememberHazeState()
    val readingBackdrop = rememberHazeState()

    LaunchedEffect(active, activeSection) {
        if (active && activeSection == 1) {
            contentsJump?.cancel()
            catalogGrid?.stopScroll()
        }
    }

    // Both layouts keep one catalogue/comment implementation and the same saved section state.
    val sectionPane: @Composable (DetailSectionPlacement) -> Unit = { placement ->
        val paneActive = active && placement.interactive
        val paneTools = landscapeTools || placement.onClose != null
        val paneBottomPadding = placement.bottomPadding
        Column(placement.modifier.motionInputGate(paneActive)) {
            DetailSections(
                selected = activeSection, onClose = placement.onClose, closeFocus = placement.closeFocus,
                active = paneActive,
                compactLandscape = compactLandscape, landscapeTools = paneTools,
                commentsAvailable = commentsAvailable, sourceComments = sourceCommentsContent != null,
                chapterCount = chapters.size, commentCount = commentCount,
                onSelect = { target ->
                    if (paneActive && target != activeSection && (target == 0 || commentsAvailable)) {
                        if (target == 1) {
                            // Do not restore a previously scrolled comment position on a new visit.
                            // The pane may still be transitioning, so also notify its own list state.
                            commentsOpenRevision++
                            commentsList?.requestScrollToItem(0)
                        }
                        section = target
                        commentFilterOpen = false
                        dockHidden = false
                        dockTravel[0] = 0f
                    }
                },
                filterOpen = commentFilterOpen, filterChanged = commentFilterChanged,
                onToggleFilter = { if (commentsAvailable) commentFilterOpen = !commentFilterOpen },
                downloadMode = chapterDownloadMode,
                onToggleDownload = { chapterDownloadMode = !chapterDownloadMode },
                sourceId = current.sourceId,
                sourceName = current.sourceName.ifBlank { sourceDisplayName(current.sourceId) },
                sourceCount = sourceCount, sourceLoading = sourceLoading,
                sourcesChecking = sourcesChecking, pendingSourceCount = pendingSourceCount,
                onManageSources = onManageSources,
            )
            // Let content draw behind the floating dock to the physical bottom edge.
            // Reserve its stable clearance inside each list so the last item stays reachable.
            MotionTabContent(activeSection, Modifier.weight(1f).fillMaxWidth(),
                contentKey = { it }, order = { it }, soft = true) { targetSection ->
                sections.SaveableStateProvider(targetSection) {
                    when (targetSection) {
                        0 -> DetailCatalog(
                            mangaId = current.id, chapters = chapters, downloaded = downloaded,
                            repository = repository,
                            progress = resume, chapterPositions = chapterPositions,
                            locateRevision = chapterLocateRevision,
                            onLocate = { chapterLocateRevision++ },
                            onLocateSources = onManageSources,
                            loading = loading, error = error,
                            active = paneActive && targetSection == activeSection,
                            onScrollTarget = { catalogGrid = it },
                            onRetry = onRetry, onRead = onRead,
                            onDownload = { chapter, anchor -> if (paneActive) {
                                pendingDownloadAnchor = anchor
                                pendingDownload = chapter
                            } },
                            loadVolumeCover = loadVolumeCover, volumeImageHeaders = volumeImageHeaders,
                            bottomPadding = paneBottomPadding,
                            downloadMode = chapterDownloadMode,
                            backdrop = readingBackdrop,
                            onReadVariant = onReadVariant,
                            onSetPreferredSource = onSetPreferredSource,
                            onClearChapterSource = onClearChapterSource,
                            onSplitVariant = onSplitVariant,
                            onRelinkVariant = onRelinkVariant,
                            onCancelSourceSelection = onCancelSourceSelection,
                            sourceLoading = sourceLoading, sourceError = sourceError,
                            desktopFindRequest = handledFindRequest,
                            onOpenMobileSearch = placement.onSearch, landscapeTools = paneTools,
                            onBatchDownload = { scoped ->
                                if (paneActive) batchChapterIds = scoped.mapTo(linkedSetOf(), Chapter::id)
                            },
                        )
                        else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                            val discussionWidth = if (platformKind == PlatformKind.DESKTOP)
                                Modifier.widthIn(max = 736.dp).fillMaxSize() else Modifier.fillMaxSize()
                            if (sourceCommentsContent != null) {
                                sourceCommentsContent(discussionWidth, paneBottomPadding, commentsOpenRevision,
                                    paneActive && targetSection == activeSection)
                            } else if (commentsAvailable) Box(discussionWidth) {
                                CommunityPanel(
                                    mangaId = current.id, sources = reviews, loading = reviewsLoading,
                                    openRevision = commentsOpenRevision,
                                    onMore = onReviewMore, onRetry = onReviewRetry, onMatch = onReviewMatch,
                                    onRelink = onReviewRelink, loadReplies = loadReplies,
                                    onScrollTarget = { commentsList = it }, backdrop = readingBackdrop,
                                    captureBackdrop = false,
                                    active = paneActive && targetSection == activeSection, bottomPadding = paneBottomPadding,
                                    filterOpen = commentFilterOpen, onFilterDismiss = { commentFilterOpen = false },
                                    onFilterChanged = { commentFilterChanged = it },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    val currentSectionPane by rememberUpdatedState(sectionPane)
    val placeSection = remember(current.id) {
        movableContentOf<DetailSectionPlacement> { placement ->
            currentSectionPane(placement)
        }
    }

    val intrinsic = coverPainter.intrinsicSize
    val coverAspect = if (current.coverUrl.isNotBlank() && intrinsic != Size.Unspecified &&
        intrinsic.width.isFinite() && intrinsic.width > 0f && intrinsic.height.isFinite() && intrinsic.height > 0f)
        intrinsic.width / intrinsic.height else null
    val panoramic = coverAspect != null && coverAspect >= 1.16f
    val workColors = if (opaqueInformation) MaterialTheme.colorScheme else LandscapeWorkColors
    val sceneBase = workColors.background
    var fixedSceneFrame by remember(current.id) { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().drawBehind {
        drawRect(if (fixedSceneFrame) sceneBase else informationTone)
    }) {
    BoxWithConstraints(
        Modifier.fillMaxSize().align(Alignment.TopCenter)
            .screenFitViewport().windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Horizontal))
            .imePadding(),
    ) {
        val density = LocalDensity.current
        val viewportWidth = minOf(maxWidth, MangaLayout.DetailWidth)
        val androidEditorial = platformKind == PlatformKind.ANDROID && !adultProfile
        val fontScale = density.fontScale.coerceAtLeast(1f)
        val imeBottom = WindowInsets.ime.getBottom(density)
        val keyboardVisible = platformKind != PlatformKind.DESKTOP && imeBottom > 0
        val directoryKeyboard = keyboardVisible && activeSection == 0
        val sceneWidth = maxWidth
        // Retain the largest real dock clearance: condensing must not move the last chapter rows.
        val bottomInset = screenFitContentInsets().asPaddingValues().calculateBottomPadding()
        val readingInsetFloor = if (compactLandscape) 48f else 56f
        val readingInset = maxOf(((if (compactLandscape) 33f else 38f) * fontScale + 10f).coerceAtLeast(readingInsetFloor).dp,
            with(density) { measuredDockHeight.toDp() }) + (if (compactLandscape) 10.dp else 16.dp) + bottomInset
        val statusInset = screenFitContentInsets().asPaddingValues().calculateTopPadding()
        val availableHeight = (maxHeight - statusInset).coerceAtLeast(0.dp)
        // The keyboard may shorten the actual catalogue, but must not move it to a different
        // layout as the user types. A real split-screen resize has no IME inset to add back.
        val unobscuredHeight = if (keyboardVisible) maxOf(maxHeight,
            minOf(window.height, maxHeight + with(density) { imeBottom.toDp() })) else maxHeight
        val stageBottomInset = if (keyboardVisible) WindowInsets.navigationBars.union(WindowInsets.displayCutout)
            .exclude(screenFitViewportInsets()).asPaddingValues().calculateBottomPadding() else bottomInset
        val stageHeight = unobscuredHeight - statusInset - stageBottomInset
        val androidLandscape = platformKind == PlatformKind.ANDROID && maxWidth > unobscuredHeight
        val stageGutter = when {
            compactLandscape -> 12.dp
            sceneWidth >= 1100.dp -> 30.dp
            else -> 18.dp
        }
        val largeText = (fontScale - 1f).coerceIn(0f, 1f)
        val minimumCatalogue = 288.dp + 64.dp * largeText
        val landscapeScene = sceneWidth > unobscuredHeight && artworkFirst
        val fixedDetail = landscapeScene && sceneWidth >= 320.dp && stageHeight >= 194.dp + 22.dp * largeText
        val modalCatalogue = compactLandscape || sceneWidth < 900.dp + 110.dp * largeText || stageHeight < 440.dp
        val panelOpen = fixedDetail && (landscapePanelChoice ?: !modalCatalogue)
        val catalogueWidth = if (modalCatalogue) {
            (sceneWidth * .66f).coerceIn(minimumCatalogue.coerceAtMost(sceneWidth), (530.dp + 84.dp * largeText).coerceAtMost(sceneWidth))
        } else {
            (sceneWidth * .32f).coerceIn(minimumCatalogue, 496.dp + 48.dp * largeText)
        }
        val panelReveal by animateFloatAsState(if (panelOpen) 1f else 0f,
            animationSpec = if (motion) spring(dampingRatio = 1f, stiffness = 410f) else snap(),
            label = "detail-catalogue-reveal")
        val reveal = if (motion) panelReveal.coerceIn(0f, 1f) else if (panelOpen) 1f else 0f
        val panelPresent = fixedDetail && (panelOpen || reveal > .001f)
        val artworkWidth = if (fixedDetail && !modalCatalogue) sceneWidth - catalogueWidth * reveal else sceneWidth
        val modalOpen = fixedDetail && modalCatalogue && panelOpen
        val toolbarSections = fixedDetail && (stageHeight / fontScale < 250.dp || artworkWidth / fontScale < 330.dp)
        val keyboardInput = rememberKeyboardNavigation()
        val focus = LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current
        val chaptersFocus = remember(current.id) { FocusRequester() }
        val commentsFocus = remember(current.id) { FocusRequester() }
        val panelFocus = remember(current.id) { FocusRequester() }
        var moveFocus by remember(current.id) { mutableStateOf<FocusRequester?>(null) }
        var returnToComments by rememberSaveable(current.id) { mutableStateOf(false) }
        val openSection: (Int) -> Unit = { destination ->
            if (active && (destination == 0 || commentsAvailable)) {
                if (destination == 1 && activeSection != 1) {
                    commentsOpenRevision++
                    commentsList?.requestScrollToItem(0)
                }
                returnToComments = destination == 1
                section = destination
                commentFilterOpen = false
                dockHidden = false
                dockTravel[0] = 0f
                landscapePanelChoice = true
                if (keyboardInput()) moveFocus = panelFocus
            }
        }
        val closePanel: () -> Unit = {
            if (active) {
                commentFilterOpen = false
                keyboard?.hide()
                focus.clearFocus()
                landscapePanelChoice = false
                if (keyboardInput()) moveFocus = if (returnToComments && commentsAvailable) commentsFocus else chaptersFocus
            }
        }
        LaunchedEffect(moveFocus, panelOpen, panelPresent, toolbarSections, modalCatalogue, fixedDetail, active) {
            val target = moveFocus
            val attached = target === panelFocus || !toolbarSections || !modalCatalogue || !panelPresent
            if (target != null && attached && fixedDetail && active && (target === panelFocus) == panelOpen) {
                withFrameNanos { }
                if (keyboardInput()) runCatching { target.requestFocus() }
                if (moveFocus === target) moveFocus = null
            }
        }
        BackHandler(active && panelOpen && !fullIntroduction && !fullRatings && batchChapterIds == null && pendingDownload == null) {
            closePanel()
        }
        // The safe-area matte follows the measured scene even when screen-fit adds padding.
        SideEffect { fixedSceneFrame = fixedDetail }
        val compactHero = availableHeight < 600.dp
        val shortArtworkFloor = if (androidLandscape) 286.dp else 330.dp
        val shortArtwork = artworkFirst && !fixedDetail && !directoryKeyboard &&
            availableHeight >= shortArtworkFloor && availableHeight < 420.dp &&
            maxWidth >= 560.dp && fontScale <= 1.65f
        val collapsedHero = !fixedDetail && availableHeight < 420.dp && !shortArtwork
        // In the fixed scene ratings sit with the optional work tools. In the scrollable
        // layout the shortcut appears only when there is no inline ratings strip.
        val ratingsInToolbar = !adultProfile && (fixedDetail || maxWidth >= 560.dp && (shortArtwork || collapsedHero))
        val seamHeight = if (collapsedHero) 0.dp else 6.dp
        // Safety belongs to the artwork's content, not a clipped viewport below the toolbar.
        val toolbarClearance = statusInset + (if (compactLandscape) 48.dp else 56.dp)
        val toolbarPixels = with(density) { toolbarClearance.roundToPx() }
        val artworkHeadroom = toolbarClearance + when {
            androidEditorial -> 0.dp
            compactHero -> 8.dp
            else -> 16.dp
        }
        val naturalHeroHeight = remember(current.id, viewportWidth, density) { mutableIntStateOf(0) }
        val posterHeightPx = remember(current.id, viewportWidth, density) { mutableIntStateOf(0) }
        // Foreground measurement publishes this frame's actual height. Background layers
        // measure afterwards and draw behind it, without a zero-height first-frame handoff.
        val header = key(current.id) { rememberTopAppBarState(initialHeightOffsetLimit = 0f) }
        var chapterHeaderOffset by remember(current.id) { mutableFloatStateOf(0f) }
        var commentsOwnHeader by remember(current.id) { mutableStateOf(false) }
        var contentsRequestedWhileInComments by remember(current.id) { mutableStateOf(false) }
        var headerFlight by remember(header) { mutableStateOf<Job?>(null) }
        val headerVelocity = remember(header) { floatArrayOf(0f) }
        fun takeChapterHeader() {
            headerFlight?.cancel()
            headerVelocity[0] = 0f
            commentsOwnHeader = false
            contentsRequestedWhileInComments = false
        }
        LaunchedEffect(active, activeSection, header, naturalHeroHeight.intValue, fixedDetail, motion) {
            if (!active || fixedDetail || naturalHeroHeight.intValue <= 0) {
                headerVelocity[0] = 0f
                return@LaunchedEffect
            }
            if (activeSection == 1 && !commentsOwnHeader) {
                chapterHeaderOffset = header.heightOffset
                commentsOwnHeader = true
            }
            if (activeSection != 1 && !commentsOwnHeader) return@LaunchedEffect
            val destination = (if (activeSection == 1 || contentsRequestedWhileInComments)
                header.heightOffsetLimit else chapterHeaderOffset).coerceIn(header.heightOffsetLimit, 0f)
            val start = header.heightOffset.coerceIn(header.heightOffsetLimit, 0f)
            val flight = currentCoroutineContext()[Job]
            headerFlight = flight
            try {
                if (motion && start != destination) {
                    animate(start, destination, initialVelocity = headerVelocity[0],
                        animationSpec = spring(MangaMotion.NavigationDamping, 240f)) { value, velocity ->
                        header.heightOffset = value.coerceIn(header.heightOffsetLimit, 0f)
                        headerVelocity[0] = velocity
                    }
                }
                header.heightOffset = destination
                headerVelocity[0] = 0f
                if (activeSection == 0) {
                    commentsOwnHeader = false
                    contentsRequestedWhileInComments = false
                }
            } finally {
                if (headerFlight === flight) headerFlight = null
            }
        }
        val dockScrollTravel = with(density) { 96.dp.toPx() }
        val dockCollapse by remember(header, activeSection, catalogGrid, dockScrollTravel, naturalHeroHeight, fixedDetail) {
            derivedStateOf {
                if (fixedDetail || activeSection != 0) 0f else {
                    // Start with the first actual pixel; an unmeasured header is not a scroll.
                    val heroPixels = naturalHeroHeight.intValue.toFloat()
                    val coverTravel = if (heroPixels > 0f)
                        (-header.heightOffset).coerceIn(0f, heroPixels) else 0f
                    val coverProgress = (coverTravel / dockScrollTravel).coerceIn(0f, 1f)
                    val catalogProgress = catalogGrid?.let { grid ->
                        if (grid.firstVisibleItemIndex > 0) 1f
                        else (grid.firstVisibleItemScrollOffset / dockScrollTravel).coerceIn(0f, 1f)
                    } ?: 0f
                    maxOf(coverProgress, catalogProgress)
                }
            }
        }
        val behavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
            state = header, snapAnimationSpec = null, flingAnimationSpec = rememberSplineBasedDecay(),
        )
        val scrolling = remember(behavior, header) {
            object : NestedScrollConnection by behavior.nestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (source == NestedScrollSource.UserInput && available.y != 0f) {
                        contentsJump?.cancel()
                        if (headerFlight != null || commentsOwnHeader) takeChapterHeader()
                    }
                    return behavior.nestedScrollConnection.onPreScroll(available, source)
                }
            }
        }
        // Chapter gestures are allowed to collapse the artwork. Comments are an
        // independent reading surface: never forward their drag/fling into this header.
        val chapterScrollConnection = if (activeSection == 0) Modifier.nestedScroll(scrolling) else Modifier
        val emptyCatalogScroll = rememberScrollableState { 0f }
        val artworkScroll: ScrollableState = catalogGrid ?: emptyCatalogScroll
        fun collapseChapterHeader() {
            contentsJump?.cancel()
            contentsJump = scope.launch {
                animate(header.heightOffset, header.heightOffsetLimit,
                    animationSpec = tween(if (motion) 320 else 0, easing = MangaMotion.EnterEasing)) { value, _ ->
                    header.heightOffset = value
                }
            }
        }
        val openContents: () -> Unit = {
            val fromComments = activeSection == 1
            if (!fromComments) takeChapterHeader()
            // Opening the chapter catalogue from comments goes to the collapsed
            // chapter header; tapping its ordinary tab restores the prior hero.
            contentsRequestedWhileInComments = fromComments
            if (fixedDetail) openSection(0) else section = 0
            if (resume != null) chapterLocateRevision++
            dockHidden = false
            if (!fixedDetail && !fromComments) collapseChapterHeader() else contentsJump?.cancel()
        }
        val dock: @Composable (Modifier, Boolean) -> Unit = { dockModifier, permanent ->
            DetailReadingDock(mangaId = current.id, backdrop = readingBackdrop,
                resume = resume, firstChapter = chapters.firstOrNull(), loading = loading,
                hidden = !permanent && (dockHidden || directoryKeyboard), collapseProgress = { dockCollapse }, active = active && !modalOpen,
                persistent = permanent, modifier = dockModifier, compactLandscape = compactLandscape,
                scenePrimary = permanent && fixedDetail,
                onHeightChanged = { if (!permanent) measuredDockHeight = maxOf(measuredDockHeight, it) },
                onContinue = onContinue, onRead = onRead, onRestart = onRestart,
                onContents = openContents.takeIf {
                    if (fixedDetail) !panelOpen || activeSection != 0 else !landscapeTools || !collapsedHero
                },
                preferredResumeChapter = preferredResumeChapter, onContinuePreferred = onContinuePreferred,
                cloudProgress = copyProgress, onAdoptCloudProgress = onAdoptCloudProgress,
                onRetryCloudProgress = onRetryCloudProgress)
        }
        // Floating controls sample the final composed scene through the existing Haze source.
        val toolbarWidth = Modifier.widthIn(max = MangaLayout.DetailWidth).fillMaxWidth()
        val browseSections: @Composable () -> Unit = {
            DetailStageSections(chapters.size, commentsAvailable, active && !modalOpen, compactLandscape,
                toolbarSections, activeSection.takeIf { panelOpen }, chaptersFocus, commentsFocus) { target ->
                if (panelOpen && activeSection == target) closePanel() else openSection(target)
            }
        }
        Box(Modifier.fillMaxSize().clipToBounds().mangaHazeSource(readingBackdrop)
            .background(if (fixedDetail) sceneBase else informationTone)) {
            if (fixedDetail) {
                val sceneAccent by animateColorAsState(
                    extractedCoverColor?.let { lerp(sceneBase, it, appearance.strength * .44f) } ?: sceneBase,
                    animationSpec = if (motion) tween(420, easing = MangaMotion.EnterEasing) else snap(),
                    label = "work-scene-colour",
                )
                val bottomClearance = if (keyboardVisible) 0.dp else bottomInset
                MaterialTheme(colorScheme = workColors) {
                    LandscapeWorkScene(
                        manga = current, cover = coverPainter, coverAspect = coverAspect, panoramic = panoramic,
                        sceneColor = if (opaqueInformation) sceneBase else sceneAccent,
                        opaque = opaqueInformation, compact = compactLandscape,
                        gutter = stageGutter, topClearance = toolbarClearance, bottomClearance = bottomClearance,
                        modifier = Modifier.align(Alignment.CenterStart).width(artworkWidth).fillMaxHeight()
                            .motionInputGate(active && !modalOpen),
                        readAction = { position -> if (!directoryKeyboard || !modalCatalogue) dock(position, true) },
                        browseActions = { if (!toolbarSections) browseSections() },
                    )
                }
                if (panelPresent) {
                    if (modalCatalogue) {
                        val outside = remember { MutableInteractionSource() }
                        Box(Modifier.matchParentSize()
                            .then(if (active && panelOpen) Modifier.clickable(interactionSource = outside, indication = null,
                                onClick = closePanel) else Modifier).clearAndSetSemantics { })
                    }
                    val sheet = RoundedCornerShape(topStart = if (modalCatalogue) 22.dp else 0.dp,
                        bottomStart = if (modalCatalogue) 22.dp else 0.dp)
                    val panelEdge = MaterialTheme.colorScheme.outline.copy(alpha = if (opaqueInformation) .85f else .38f)
                    placeSection(DetailSectionPlacement(
                        Modifier.align(Alignment.CenterEnd).width(catalogueWidth).fillMaxHeight()
                            .offset { IntOffset((catalogueWidth.roundToPx() * (1f - reveal)).roundToInt(), 0) }
                            .clip(sheet).background(informationTone).drawBehind {
                                val x = if (layoutDirection == LayoutDirection.Ltr) 0f else size.width
                                drawLine(panelEdge, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                            }.semantics { paneTitle = if (activeSection == 1) "作品评论" else "章节目录" }
                            .padding(top = statusInset + if (compactLandscape) 2.dp else 8.dp),
                        bottomClearance + 12.dp, interactive = panelOpen, closeFocus = panelFocus, onClose = closePanel,
                    ))
                }
            } else {
                Column(Modifier.widthIn(max = MangaLayout.DetailWidth).fillMaxSize()
                    .align(Alignment.TopCenter).then(chapterScrollConnection)) {
                    Box(
                        Modifier.fillMaxWidth()
                            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                            .drawWithContent {
                                drawContent()
                                if (size.height > 0f) {
                                    // The sharp poster passes behind the controls and fades only at the window edge.
                                    drawRect(Brush.verticalGradient(
                                        colors = listOf(Color.Transparent, Color.Black),
                                        endY = minOf(size.height, 28.dp.toPx()).coerceAtLeast(1f),
                                    ), blendMode = BlendMode.DstIn)
                                }
                            }
                            .scrollable(artworkScroll, Orientation.Vertical,
                                reverseDirection = true, enabled = active && activeSection == 0)
                            .layout { measurable, constraints ->
                                // Read the moving offset during layout, without recomposing the whole detail.
                                // Measure the actual book content independently of the previous
                                // header height. Long titles/type remain reachable by this scroll.
                                val foreground = measurable.measure(
                                    constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity),
                                )
                                val expanded = if (collapsedHero) 0 else foreground.height
                                if (naturalHeroHeight.intValue != expanded) naturalHeroHeight.intValue = expanded
                                val limit = -expanded.toFloat()
                                if (header.heightOffsetLimit != limit) {
                                    contentsJump?.cancel()
                                    val offset = header.heightOffset.coerceIn(limit, 0f)
                                    header.heightOffsetLimit = limit
                                    header.heightOffset = offset
                                }
                                // Every frame of the section handoff shares one measured
                                // height and offset. The comment list moves up with the
                                // shrinking hero; it cannot pull on the hero by nested scroll.
                                val offset = header.heightOffset.roundToInt().coerceIn(-expanded, 0)
                                val visibleHeight = maxOf(toolbarPixels, expanded + offset)
                                    .coerceIn(constraints.minHeight, constraints.maxHeight)
                                layout(foreground.width, visibleHeight) {
                                    foreground.placeRelative(0, offset)
                                }
                            },
                    ) {
                        if (!collapsedHero) {
                            key(current.id, viewportWidth, density) {
                                HeroBookInformation(current, coverPainter, artworkBackdrop, informationTone,
                                    compact = compactHero, artworkHeadroom = artworkHeadroom, adultProfile = adultProfile,
                                    interactive = active, compactLandscape = compactLandscape,
                                    shortArtwork = shortArtwork,
                                    onPosterHeight = { posterHeightPx.intValue = it },
                                    onRatings = if (adultProfile) null else ({ fullRatings = true }),
                                    onAuthor = onAuthor?.let { action -> { name -> action(current, name) } },
                                    onTag = onTag?.let { action -> { tag -> action(current, tag) } },
                                    collapse = { header.collapsedFraction })
                            }
                        }
                    }
                    Column(
                        Modifier.weight(1f).fillMaxWidth().background(informationTone)
                            // Share the grid's scroll mutex as well as its position: a new drag
                            // on the surrounding surface must cancel an existing grid fling.
                            .scrollable(artworkScroll, Orientation.Vertical,
                                reverseDirection = true, enabled = active && activeSection == 0),
                    ) {
                        Spacer(Modifier.fillMaxWidth().layout { _, constraints ->
                            val seam = (if (collapsedHero) 0f else
                                seamHeight.toPx() * (1f - header.collapsedFraction)).roundToInt()
                                .coerceIn(0, constraints.maxHeight)
                            layout(constraints.maxWidth, seam) {}
                        })
                        val pane = DetailSectionPlacement(Modifier.weight(1f).fillMaxWidth(),
                            if (directoryKeyboard) 12.dp else readingInset + 16.dp) {
                            takeChapterHeader()
                            collapseChapterHeader()
                        }
                        if (artworkFirst) placeSection(pane)
                        else sectionPane(pane)
                    }
                }
            }
            // Record the title's contrast veil with the scene so the controls see the same artwork.
            if (!fixedDetail) Box(toolbarWidth.height(toolbarClearance + 24.dp).align(Alignment.TopCenter).drawBehind {
                val reveal = when {
                    collapsedHero -> 1f
                    else -> ((header.collapsedFraction - .68f) / .32f).coerceIn(0f, 1f)
                }
                val end = size.height.coerceAtLeast(1f)
                val solidEnd = (toolbarClearance.toPx() / end).coerceIn(0f, .99f)
                drawRect(Brush.verticalGradient(
                    0f to informationTone.copy(alpha = reveal),
                    solidEnd to informationTone.copy(alpha = reveal),
                    1f to informationTone.copy(alpha = 0f),
                ))
            })
            // Measure after the foreground, paint before it and its toolbar.
            if (!fixedDetail) Box(
                Modifier.fillMaxWidth().zIndex(-1f)
                    .layout { measurable, constraints ->
                        val height = (naturalHeroHeight.intValue + seamHeight.roundToPx())
                            .coerceIn(constraints.minHeight, constraints.maxHeight)
                        val layer = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
                        layout(layer.width, layer.height) { layer.placeRelative(0, 0) }
                    }
                    .graphicsLayer { clip = true }
                    .mangaHazeSource(artworkBackdrop).background(atmosphereColor),
                contentAlignment = Alignment.TopCenter,
            ) {
                if (!artworkFirst && !opaqueInformation && coverBitmap == null) {
                    Icon(Icons.AutoMirrored.Outlined.MenuBook, null, tint = DetailMuted.copy(alpha = .3f),
                        modifier = Modifier.align(Alignment.Center).size(48.dp))
                }
                if (!artworkFirst && !opaqueInformation && current.coverUrl.isNotBlank()) Image(
                    painter = coverPainter, contentDescription = null,
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        scaleX = 1.12f; scaleY = 1.12f
                        alpha = appearance.strength
                    }.then(if (appearance.blur > 0f && modernPlatformBlur)
                        Modifier.hazeBlur(input = HazeInput.Content, style = atmosphereBlur) else Modifier),
                    contentScale = ContentScale.Crop,
                )
                if (artworkFirst) Box(Modifier.matchParentSize().drawWithCache {
                    val fieldWidth = viewportWidth.toPx()
                    val focalX = (size.width - fieldWidth) / 2f + fieldWidth * .45f
                    val accent = if (opaqueInformation) informationTone else
                        lerp(informationTone, coverColor, appearance.strength * .36f)
                    val field = Brush.radialGradient(
                        colors = listOf(accent, informationTone),
                        center = Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - focalX else focalX,
                            size.height * .25f),
                        radius = maxOf(1f, fieldWidth * (.52f + appearance.blur * .012f)),
                    )
                    onDrawBehind { drawRect(field) }
                }) else Box(Modifier.matchParentSize().drawWithCache {
                    // The sharp poster keeps the colour of its surroundings. The copy sits on paper.
                    val bookWidth = viewportWidth.toPx()
                    val start = (size.width - bookWidth) / 2f
                    fun absoluteX(fraction: Float): Float {
                        val x = start + bookWidth * fraction
                        return if (layoutDirection == LayoutDirection.Rtl) size.width - x else x
                    }
                    val side = Brush.linearGradient(
                        0f to informationTone.copy(alpha = if (lightDetail) .14f else .23f),
                        .48f to informationTone.copy(alpha = if (lightDetail) .46f else .55f),
                        1f to informationTone.copy(alpha = if (lightDetail) .86f else .90f),
                        start = Offset(absoluteX(.15f), 0f), end = Offset(absoluteX(.59f), 0f),
                    )
                    val height = size.height.coerceAtLeast(1f)
                    val posterTop = artworkHeadroom + (if (androidEditorial) 8.dp else 12.dp)
                    val fadeEnd = if (posterHeightPx.intValue > 0)
                        (posterTop.toPx() + posterHeightPx.intValue).coerceIn(1f, height) else height
                    val foot = Brush.verticalGradient(
                        colors = listOf(informationTone.copy(alpha = .06f), informationTone),
                        startY = (fadeEnd - 80.dp.toPx()).coerceAtLeast(0f), endY = fadeEnd,
                    )
                    onDrawBehind {
                        if (opaqueInformation || bookWidth <= 0f) drawRect(informationTone) else {
                            drawRect(side)
                            val shift = (-header.heightOffset).coerceIn(0f, fadeEnd)
                            if (shift >= fadeEnd) drawRect(informationTone) else {
                                translate(top = -shift) { drawRect(foot) }
                                if (shift > 0f) drawRect(informationTone, topLeft = Offset(0f, size.height - shift),
                                    size = Size(size.width, shift))
                            }
                        }
                    }
                })
            }
            // The catalogue's surface rises over the stationary atmosphere, including wide-window gutters.
            if (!fixedDetail) Box(Modifier.matchParentSize().zIndex(-1f).drawBehind {
                val chapterTop = maxOf(toolbarPixels.toFloat(),
                    naturalHeroHeight.intValue + header.heightOffset).coerceIn(0f, size.height)
                drawRect(informationTone, topLeft = Offset(0f, chapterTop),
                    size = Size(size.width, size.height - chapterTop))
            })
        }
        // Both overlays sample the artwork, poster and moving content; neither is part of its own source.
        val toolbar: @Composable () -> Unit = {
            ArtworkToolbar(header, compact = fixedDetail || collapsedHero, fixedArtwork = fixedDetail,
                compactLandscape = compactLandscape,
                groupWorkInfo = fixedDetail && artworkWidth - stageGutter * 2 < (if (toolbarSections) 328.dp else 232.dp),
                quickSections = { if (toolbarSections) browseSections() },
                manga = current, backdrop = readingBackdrop, favorite = isFavorite,
                coverFailed = coverFailed, active = active,
                coverLight = if (fixedDetail) workColors.surface.luminance() > .5f else lightDetail,
                onBack = if (panelOpen) closePanel else onBack, onIntroduction = { fullIntroduction = true },
                onOpenRatings = if (ratingsInToolbar) ({ fullRatings = true }) else null,
                onOpenTracking = onOpenTracking?.takeUnless { adultProfile },
                onToggleFavorite = { changed ->
                    if (onFavoriteResult != null) onFavoriteResult(changed) else onToggleFavorite()
                },
                onRetryCover = { coverFailed = false; coverRetry++ })
        }
        if (fixedDetail) {
            val lightBars = sceneBase.luminance() > .5f
            // Keep platform glyphs readable across both surfaces without tinting the artwork.
            if (statusInset > 0.dp) Spacer(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(statusInset).background(sceneBase))
            if (!keyboardVisible && bottomInset > 0.dp) Spacer(Modifier.align(Alignment.BottomCenter)
                .fillMaxWidth().height(bottomInset).background(sceneBase))
            SystemBarAppearance(lightBars, lightBars, active)
        }
        if (fixedDetail && !(modalCatalogue && panelPresent)) Box(Modifier.width(artworkWidth).align(Alignment.TopStart)
            .padding(horizontal = (stageGutter - 8.dp).coerceAtLeast(0.dp))) {
            MaterialTheme(colorScheme = workColors) { toolbar() }
        } else if (!fixedDetail) Box(toolbarWidth.align(Alignment.TopCenter)) { toolbar() }
        if (!fixedDetail) Box(Modifier.fillMaxWidth().align(Alignment.BottomCenter)
            .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Bottom))
            .padding(horizontal = 16.dp, vertical = 8.dp), contentAlignment = Alignment.BottomStart) {
            dock(Modifier, false)
        }
    }
    }
    if (fullIntroduction) DetailIntroduction(current, backdrop = readingBackdrop, adultProfile = adultProfile,
        onAuthor = onAuthor?.let { action -> { name -> fullIntroduction = false; action(current, name) } },
        onTag = onTag?.let { action -> { tag -> fullIntroduction = false; action(current, tag) } },
        onOriginal = { original -> if (active) { fullIntroduction = false; onOriginal(original) } },
        ratingsAvailable = !adultProfile && active,
        onDismiss = { ratingsRequested ->
            fullIntroduction = false
            if (ratingsRequested && active && !adultProfile) fullRatings = true
        })
    if (!adultProfile && fullRatings && !fullIntroduction)
        DetailRatingSheet(current, backdrop = readingBackdrop) { fullRatings = false }
    batchChapterIds?.takeIf { active }?.let { ids ->
        val scoped = remember(chapters, ids) { chapters.filter { it.id in ids }.distinctBy(Chapter::id) }
        ChapterBatchDownloadSheet(current, scoped, downloadSourceEntries, preparingSources, readingBackdrop,
            onSubmit = { targets, route ->
                if (active && batchChapterIds == ids) targets.forEach { (chapter, variant) ->
                    if (chapter.variants.isEmpty()) onDownload(chapter, route) else onDownloadVariant(chapter, variant, route)
                }
            }, onDismiss = { batchChapterIds = null })
    }
    pendingDownload?.takeIf { active }?.let { pending ->
        key(current.id, pending.logicalId, pending.id) {
            ChapterDownloadSourceSheet(current, pending, downloadSourceEntries, readingBackdrop,
                preparations = preparingSources,
                onSelect = { variant, route ->
                    if (active && pendingDownload == pending) {
                        if (pending.variants.isEmpty()) onDownload(pending, route)
                        else onDownloadVariant(pending, variant, route)
                    }
                },
                onDismiss = { if (pendingDownload == pending) { pendingDownload = null; pendingDownloadAnchor = null } },
                anchor = pendingDownloadAnchor, repository = repository)
        }
    }
}

/** Wide artwork fills the stage. A book cover keeps its full composition using the same source request. */
@Composable
private fun LandscapeWorkScene(
    manga: Manga,
    cover: Painter,
    coverAspect: Float?,
    panoramic: Boolean,
    sceneColor: Color,
    opaque: Boolean,
    compact: Boolean,
    gutter: Dp,
    topClearance: Dp,
    bottomClearance: Dp,
    modifier: Modifier,
    readAction: @Composable (Modifier) -> Unit,
    browseActions: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier.clipToBounds().background(sceneColor)) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val width = maxWidth
        val height = maxHeight
        val clearRoom = (height - topClearance - bottomClearance).coerceAtLeast(0.dp) / scale
        val hasCover = manga.coverUrl.isNotBlank()
        val ratio = coverAspect ?: 2f / 3f
        val tight = width < 252.dp + 62.dp * (scale - 1f).coerceAtMost(1f)
        val inset = gutter.coerceAtMost(width * .065f)
        val posterWidth = minOf(width * .50f, height * .88f * ratio)
        val posterMargin = (width * .045f).coerceIn(inset, maxOf(inset, 46.dp))
        val copyWidth = when {
            !hasCover || tight -> width - inset * 2
            panoramic -> (width * .64f - inset).coerceAtLeast(136.dp)
            else -> (width - posterWidth - posterMargin - inset * 2).coerceAtLeast(120.dp)
        }.coerceIn(1.dp, minOf(640.dp, width - inset * 2).coerceAtLeast(1.dp))
        val titleSize = when {
            clearRoom < 116.dp -> 17.sp
            tight || copyWidth / scale < 150.dp -> 20.sp
            compact -> 28.sp
            copyWidth / scale < 245.dp -> 32.sp
            copyWidth / scale < 440.dp -> 42.sp
            else -> 52.sp
        }
        val byline = listOf(manga.authors.firstOrNull(String::isNotBlank).orEmpty(),
            manga.status.trim().ifBlank { manga.latestChapter.trim() }).filter(String::isNotBlank).joinToString(" · ")
        val summary = manga.description.trim().takeIf { it.isNotBlank() && it != manga.title.trim() }
        val titleBlock: @Composable (Modifier) -> Unit = { placement ->
            Column(placement, verticalArrangement = Arrangement.spacedBy(if (compact || tight) 4.dp else 9.dp)) {
                Text(manga.title, Modifier.semantics { heading() },
                    style = browseTitleStyle(titleSize, (titleSize.value * 1.15f).sp), color = DetailForeground,
                    maxLines = if (tight || clearRoom < 140.dp) 1 else 2, overflow = TextOverflow.Ellipsis)
                if (byline.isNotEmpty() && clearRoom >= (if (tight) 155.dp else 125.dp)) {
                    Text(byline, style = MaterialTheme.typography.labelMedium, color = DetailSecondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (summary != null && !tight && clearRoom >= 290.dp && copyWidth / scale >= 212.dp) {
                    Text(summary, style = MaterialTheme.typography.bodyMedium, color = DetailSecondary,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                readAction(Modifier.widthIn(max = if (compact) 260.dp else 308.dp).fillMaxWidth())
                browseActions()
            }
        }
        val art: @Composable (Modifier, ContentScale) -> Unit = { placement, contentScale ->
            Box(placement.mangaSharedCover(manga.id), contentAlignment = Alignment.Center) {
                if (coverAspect == null) Icon(Icons.AutoMirrored.Outlined.MenuBook, null,
                    modifier = Modifier.size(26.dp), tint = DetailMuted)
                Image(cover, null, Modifier.fillMaxSize(), contentScale = contentScale)
            }
        }
        if (tight) {
            Column(Modifier.fillMaxSize().padding(top = topClearance, bottom = bottomClearance + 4.dp)) {
                if (hasCover) BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val fitted = minOf(maxWidth, maxHeight * ratio)
                    art(Modifier.size(fitted, fitted / ratio), ContentScale.Fit)
                } else Spacer(Modifier.weight(1f))
                titleBlock(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = inset))
            }
        } else {
            if (hasCover && !panoramic && !opaque) {
                Image(cover, null, Modifier.matchParentSize().graphicsLayer { alpha = .15f },
                    contentScale = ContentScale.Crop, alignment = Alignment.CenterEnd)
            }
            if (hasCover && panoramic) art(Modifier.matchParentSize(), ContentScale.Crop)
            if (hasCover && (panoramic || !opaque)) {
                Box(Modifier.matchParentSize().drawWithCache {
                    // Only the text side receives a backing. The far side keeps
                    // the original chroma and contrast, even on a bright cover.
                    val tint = if (opaque) sceneColor else lerp(LandscapeWorkColors.background, sceneColor, .62f)
                    val rtl = layoutDirection == LayoutDirection.Rtl
                    val span = size.width.coerceAtLeast(1f)
                    val fade = Brush.horizontalGradient(
                        0f to tint, .42f to tint.copy(alpha = if (opaque) 1f else .94f),
                        .67f to tint.copy(alpha = if (opaque) 1f else .68f), 1f to Color.Transparent,
                        startX = if (rtl) span else 0f, endX = if (rtl) 0f else span,
                    )
                    onDrawBehind { drawRect(fade) }
                })
            }
            if (hasCover && !panoramic) {
                art(Modifier.align(Alignment.CenterEnd).padding(end = posterMargin).size(posterWidth, posterWidth / ratio)
                    .clip(RoundedCornerShape(if (compact) 6.dp else 10.dp)), ContentScale.Fit)
            }
            // Align the copy and the real continuation to the lower leading
            // corner, independently of the chapter catalogue and comments on the trailing side.
            val lowerGutter = (height * .07f).coerceIn(8.dp, 42.dp)
            Box(Modifier.fillMaxSize().padding(start = inset, end = inset,
                top = topClearance, bottom = bottomClearance + lowerGutter), contentAlignment = Alignment.BottomStart) {
                titleBlock(Modifier.width(copyWidth).verticalScroll(rememberScrollState()))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailStageSections(chapters: Int, comments: Boolean, enabled: Boolean, compact: Boolean, iconsOnly: Boolean,
    selected: Int?, chaptersFocus: FocusRequester, commentsFocus: FocusRequester, onSelect: (Int) -> Unit) {
    val ink = DetailForeground
    val shape = RoundedCornerShape(50)
    val action: @Composable (Int, String, ImageVector, FocusRequester) -> Unit = { target, name, icon, focus ->
        val interaction = remember { MutableInteractionSource() }
        val focused by interaction.collectIsFocusedAsState()
        val chosen = selected == target
        val verb = if (chosen) "收起" else "打开"
        val label = if (target == 0 && chapters > 0) "$name，$chapters 章" else name
        Box(Modifier.focusRequester(focus).sizeIn(minWidth = 48.dp, minHeight = 48.dp).clickable(interactionSource = interaction,
            indication = null, enabled = enabled, role = Role.Button, onClickLabel = "$verb$name", onClick = { onSelect(target) })
            .motionPress(interaction, enabled = enabled, pressedScale = .975f)
            .semantics(mergeDescendants = true) { stateDescription = if (chosen) "已展开" else "已收起" },
            contentAlignment = if (iconsOnly) Alignment.Center else Alignment.CenterStart) {
            Row(Modifier.background(ink.copy(alpha = if (chosen) .18f else .07f), shape)
                .border(if (enabled && motionFocusVisible(focused)) 2.dp else 1.dp,
                    ink.copy(alpha = if (enabled && motionFocusVisible(focused)) 1f else .35f), shape)
                .padding(horizontal = if (iconsOnly) 8.dp else if (compact) 11.dp else 14.dp,
                    vertical = if (iconsOnly) 8.dp else if (compact) 6.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(icon, if (iconsOnly) label else null, Modifier.size(if (compact) 15.dp else 17.dp), tint = ink)
                if (!iconsOnly) {
                    Text(name, color = ink, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (target == 0 && chapters > 0) Text(chapters.toString(), color = ink.copy(alpha = .8f),
                        style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
            if (iconsOnly) DesktopIconTooltip(label, interaction, enabled = enabled)
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(if (iconsOnly) 0.dp else 8.dp)) {
        action(0, "章节", Icons.AutoMirrored.Outlined.MenuBook, chaptersFocus)
        if (comments) action(1, "评论", Icons.Outlined.Forum, commentsFocus)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArtworkToolbar(
    header: TopAppBarState,
    compact: Boolean,
    fixedArtwork: Boolean,
    compactLandscape: Boolean,
    groupWorkInfo: Boolean,
    quickSections: @Composable () -> Unit,
    manga: Manga,
    backdrop: HazeState,
    favorite: Boolean,
    coverFailed: Boolean,
    active: Boolean,
    coverLight: Boolean,
    onBack: () -> Unit,
    onIntroduction: () -> Unit,
    onToggleFavorite: ((Boolean) -> Unit) -> Unit,
    onRetryCover: () -> Unit,
    onOpenRatings: (() -> Unit)? = null,
    onOpenTracking: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val progress = if (compact) 1f else ((header.collapsedFraction - .68f) / .32f).coerceIn(0f, 1f)
    val glassAlpha = if (fixedArtwork) 1f else 1f - progress
    val artworkTint = if (coverLight) Color(0xFF242426) else Color.White
    val tint = lerp(artworkTint, DetailForeground, progress)
    val glassTone = if (coverLight) Color(0xFFFCFCFA) else Color(0xFF202023)
    val lightSurface = colors.surface.luminance() > .5f
    val lightStatusBars by remember(header, lightSurface, compact, coverLight) {
        derivedStateOf {
            if (compact || header.collapsedFraction > .9f) lightSurface else coverLight
        }
    }
    if (!fixedArtwork) SystemBarAppearance(lightStatusBars, lightSurface, active)
    Row(Modifier.fillMaxWidth()
        .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Top))
        .heightIn(min = if (compactLandscape) 48.dp else 56.dp).motionInputGate(active)
        .padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        ArtworkAction(Icons.AutoMirrored.Outlined.ArrowBack, "返回", backdrop, glassAlpha, tint, glassTone, onBack,
            enabled = active, compactLandscape = compactLandscape)
        val introduction: @Composable (Float) -> Unit = { alpha ->
            ArtworkAction(Icons.Outlined.Info, "作品资料", backdrop, alpha, tint, glassTone, onIntroduction,
                enabled = active, compactLandscape = compactLandscape)
        }
        val bookmark: @Composable (Float) -> Unit = { alpha ->
            key(manga.sourceId, manga.id) {
                ArtworkFavoriteAction(favorite, active, backdrop, alpha, tint, glassTone, compactLandscape, onToggleFavorite)
            }
        }
        if (fixedArtwork) {
            quickSections()
            Spacer(Modifier.weight(1f))
            Box(contentAlignment = Alignment.Center) {
                LiquidGlassSurface(backdrop, Modifier.matchParentSize().padding(vertical = if (compactLandscape) 8.dp else 5.dp),
                    cornerRadius = 23.dp, elevation = 0.dp, role = GlassSurfaceRole.ARTWORK,
                    preferSource = true, surfaceColor = colors.surface, contentColor = tint) {}
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!groupWorkInfo) introduction(0f)
                    bookmark(0f)
                    if (groupWorkInfo || coverFailed || onOpenRatings != null || onOpenTracking != null) Box {
                        var toolsOpen by remember(manga.id) { mutableStateOf(false) }
                        LaunchedEffect(active) { if (!active) toolsOpen = false }
                        ArtworkAction(Icons.Outlined.MoreHoriz, "作品操作", backdrop, 0f, tint, glassTone,
                            onClick = { toolsOpen = !toolsOpen }, enabled = active, compactLandscape = compactLandscape)
                        CompactGlassPopover(visible = toolsOpen && active, backdrop = backdrop,
                            onDismiss = { toolsOpen = false }, maximumWidth = 208.dp) {
                            if (groupWorkInfo) CompactMenuAction(Icons.Outlined.Info, "作品资料") {
                                toolsOpen = false
                                onIntroduction()
                            }
                            if (coverFailed) CompactMenuAction(Icons.Outlined.Refresh, "重新加载封面") {
                                toolsOpen = false
                                onRetryCover()
                            }
                            onOpenRatings?.let { open -> CompactMenuAction(Icons.Outlined.StarOutline, "各站评分") {
                                toolsOpen = false
                                open()
                            } }
                            onOpenTracking?.let { open -> CompactMenuAction(Icons.Outlined.CloudSync, "漫画账号进度") {
                                toolsOpen = false
                                open()
                            } }
                        }
                    }
                }
            }
        } else {
            Text(manga.title, Modifier.weight(1f).padding(horizontal = 8.dp)
                .graphicsLayer { alpha = progress }
                .then(if (progress > .7f) Modifier else Modifier.clearAndSetSemantics { }),
                fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE), color = DetailForeground,
                fontSize = if (compactLandscape) 13.sp else 15.sp,
                lineHeight = if (compactLandscape) 18.sp else 20.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            introduction(glassAlpha)
            if (coverFailed) ArtworkAction(Icons.Outlined.Refresh, "重新加载封面", backdrop, glassAlpha, tint, glassTone,
                onRetryCover, enabled = active, compactLandscape = compactLandscape)
            onOpenRatings?.let { open ->
                ArtworkAction(Icons.Outlined.StarOutline, "各站评分", backdrop, glassAlpha, tint, glassTone, open,
                    enabled = active, compactLandscape = compactLandscape)
            }
            onOpenTracking?.let { open ->
                ArtworkAction(Icons.Outlined.CloudSync, "漫画账号进度", backdrop, glassAlpha, tint, glassTone, open,
                    enabled = active, compactLandscape = compactLandscape)
            }
            bookmark(glassAlpha)
        }
    }
}

@Composable
private fun ArtworkAction(icon: ImageVector, description: String, backdrop: HazeState, glassAlpha: Float,
    tint: Color, glassTone: Color, onClick: () -> Unit, enabled: Boolean = true,
    compactLandscape: Boolean = false,
    glyph: (@Composable () -> Unit)? = null) {
    val interaction = remember { MutableInteractionSource() }
    val disc = if (compactLandscape) 30.dp else 40.dp
    val glyphSize = if (compactLandscape) 16.dp else 21.dp
    val focused by interaction.collectIsFocusedAsState()
    val focusRing = enabled && glassAlpha <= 0f && motionFocusVisible(focused)
    Box(Modifier.size(48.dp)
        .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
        .motionPress(interaction, enabled = enabled, pressedScale = .965f), contentAlignment = Alignment.Center) {
        Box(Modifier.size(disc).then(if (focusRing) Modifier.border(1.5.dp, tint, RoundedCornerShape(disc / 2f))
            else Modifier), contentAlignment = Alignment.Center) {
            if (glassAlpha > 0f) LiquidGlassSurface(backdrop,
                Modifier.matchParentSize().graphicsLayer {
                    alpha = glassAlpha
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }, cornerRadius = disc / 2f, elevation = 0.dp, role = GlassSurfaceRole.ARTWORK,
                interactionSource = interaction, preferSource = true, surfaceColor = glassTone, contentColor = tint,
                softCard = false) {}
            if (glyph != null) glyph()
            else MotionSwap(icon, Modifier.size(glyphSize)) { shown ->
                Icon(shown, description, tint = tint, modifier = Modifier.size(glyphSize))
            }
        }
        DesktopIconTooltip(description, interaction, enabled = enabled)
    }
}

private data class BookmarkChange(val sequence: Int, val saved: Boolean, val start: Float)

@Composable
private fun ArtworkFavoriteAction(saved: Boolean, active: Boolean, backdrop: HazeState, glassAlpha: Float,
    tint: Color, glassTone: Color, compactLandscape: Boolean, toggle: ((Boolean) -> Unit) -> Unit) {
    val motion = LocalMotionEnabled.current
    val feedback = dev.mangaflow.ui.motion.rememberFeelFeedback()
    val scope = rememberCoroutineScope()
    val activeNow by rememberUpdatedState(active)
    var sequence by remember { mutableIntStateOf(0) }
    var change by remember { mutableStateOf<BookmarkChange?>(null) }
    val confirmed = change
    val phase = remember(confirmed) { Animatable(0f) }
    val acknowledge = active && motion && confirmed != null && confirmed.saved == saved
    val ink: () -> Float = {
        val end = if (saved) 1f else 0f
        if (acknowledge && confirmed != null) confirmed.start + (end - confirmed.start) * phase.value else end
    }
    DisposableEffect(active) {
        onDispose { sequence++; change = null }
    }
    LaunchedEffect(confirmed, active, motion) {
        if (confirmed != null && active && motion)
            phase.animateTo(1f, spring(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness,
                visibilityThreshold = .01f))
        if (change == confirmed) change = null
    }
    val label = if (saved) "从书架移除" else "加入书架"
    ArtworkAction(if (saved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
        label, backdrop, glassAlpha, tint, glassTone, enabled = active, compactLandscape = compactLandscape, onClick = {
            val request = ++sequence
            val start = ink()
            toggle { added ->
                scope.launch {
                    if (!activeNow || request != sequence) return@launch
                    feedback.perform(if (added) dev.mangaflow.ui.motion.FeelEvent.Confirm else dev.mangaflow.ui.motion.FeelEvent.Selection)
                    change = BookmarkChange(request, added, start)
                }
            }
        }) {
        ArtworkBookmark(saved, label, tint, if (compactLandscape) 16.dp else 21.dp, ink) {
            val p = phase.value
            if (acknowledge) 4f * p * (1f - p) * (if (saved) 1f else -1f) else 0f
        }
    }
}

@Composable
private fun ArtworkBookmark(saved: Boolean, label: String, tint: Color, glyphSize: Dp, fill: () -> Float, travel: () -> Float) {
    Box(Modifier.size(glyphSize).graphicsLayer { translationY = 2.dp.toPx() * travel() }.clearAndSetSemantics {
        contentDescription = label
        stateDescription = if (saved) "已加入书架" else "未加入书架"
    }) {
        Icon(Icons.Outlined.BookmarkBorder, null, Modifier.matchParentSize().drawWithContent {
            val edge = size.height * (1f - fill())
            if (edge > 0f) clipRect(bottom = edge) { this@drawWithContent.drawContent() }
        }, tint = tint)
        Icon(Icons.Filled.Bookmark, null, Modifier.matchParentSize().drawWithContent {
            val edge = size.height * (1f - fill())
            if (edge < size.height) clipRect(top = edge) { this@drawWithContent.drawContent() }
        }, tint = tint)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeroBookInformation(
    manga: Manga,
    cover: Painter,
    backdrop: HazeState,
    informationTone: Color,
    compact: Boolean,
    artworkHeadroom: Dp,
    onPosterHeight: (Int) -> Unit,
    onRatings: (() -> Unit)?,
    onAuthor: ((String) -> Unit)?,
    onTag: ((String) -> Unit)?,
    collapse: () -> Float,
    modifier: Modifier = Modifier,
    adultProfile: Boolean = false,
    interactive: Boolean = true,
    shortArtwork: Boolean = false,
    compactLandscape: Boolean = false,
) {
    val infoVisible by remember(collapse, interactive) { derivedStateOf { interactive && collapse() < .98f } }
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val coverSize = cover.intrinsicSize
    val actualAspect = if (coverSize != Size.Unspecified && coverSize.width.isFinite() && coverSize.height.isFinite() &&
        coverSize.width > 0f && coverSize.height > 0f) coverSize.width / coverSize.height else null
    val coverHost = LocalMangaCoverTransition.current
    val route = coverHost?.visibility?.transition
    val copyArrival = if (route != null && coverHost?.selected?.mangaId == manga.id && LocalMotionEnabled.current)
        route.animateFloat(transitionSpec = {
            if (targetState == EnterExitState.Visible) tween(MangaMotion.Content, easing = MangaMotion.EnterEasing)
            else tween(MangaMotion.Quick, easing = MangaMotion.ExitEasing)
        }, label = "cover-to-title") { if (it == EnterExitState.Visible) 1f else 0f }
    else null
    val arrived = route == null || route.currentState == EnterExitState.Visible &&
        route.targetState == EnterExitState.Visible && !route.isRunning
    var targetAspect by remember(manga.id, manga.coverUrl) { mutableFloatStateOf(actualAspect ?: 2f / 3f) }
    LaunchedEffect(actualAspect, arrived) {
        if (arrived && actualAspect != null) targetAspect = actualAspect
    }
    // Late intrinsic dimensions may change the fitted frame only after the cover lands.
    // Keep the whole image visible and settle to its real ratio without a layout snap.
    val posterAspect by animateFloatAsState(targetAspect,
        if (LocalMotionEnabled.current) tween(MangaMotion.Enter, easing = MangaMotion.EnterEasing) else snap(),
        label = "detail-poster-aspect")
    val ink = DetailForeground
    val titleDirection = if (LocalLayoutDirection.current == LayoutDirection.Ltr) -1f else 1f
    val editorial = platformKind == PlatformKind.ANDROID && !adultProfile
    val titleStyle = when {
        compactLandscape && shortArtwork -> browseTitleStyle(19.sp, 24.sp)
        compact -> browseTitleStyle(23.sp, 30.sp)
        else -> browseTitleStyle(27.sp, 34.sp)
    }
    val contentGap = if (compactLandscape) 10.dp else if (compact) 14.dp else 18.dp
    val headerGap = if (compactLandscape) 4.dp else if (editorial) 8.dp else 12.dp
    BoxWithConstraints(modifier.fillMaxWidth().wrapContentHeight(unbounded = true)
        .padding(horizontal = if (compactLandscape) 12.dp else 20.dp)
        .padding(top = headerGap + artworkHeadroom, bottom = if (compactLandscape) 3.dp else if (editorial) 6.dp else 2.dp)
        .then(if (infoVisible) Modifier else Modifier.clearAndSetSemantics { })) {
        val contentWidth = maxWidth
        val posterShare = when {
            density.fontScale >= 1.4f -> .34f
            editorial -> .40f
            else -> .38f
        }
        val posterWidth = if (shortArtwork) minOf(76.dp, contentWidth * .42f) else
            minOf(contentWidth * posterShare, if (editorial) 260.dp else 224.dp,
                (contentWidth - 136.dp).coerceAtLeast(72.dp))
        val infoWidth = with(density) {
            (contentWidth.roundToPx() - posterWidth.roundToPx() - contentGap.roundToPx()).coerceAtLeast(1).toDp()
        }
        val stacked = if (shortArtwork) false else remember(manga.title, titleStyle, infoWidth, density) {
            val lines = measurer.measure(manga.title, style = titleStyle,
                constraints = Constraints(maxWidth = with(density) { infoWidth.roundToPx() }))
                .lineCount
            infoWidth < 112.dp || lines > (if (density.fontScale >= 1.4f) 3 else 5)
        }
        // Measure the content independently of the display-height floor so long text
        // can expand through the existing scroll without a size-feedback loop.
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = if (stacked) 1 else 2,
                horizontalArrangement = Arrangement.spacedBy(contentGap),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.width(posterWidth).onSizeChanged { onPosterHeight(it.height) }.mangaSharedCover(manga.id)) {
                    LiquidGlassSurface(backdrop, Modifier.fillMaxWidth(), cornerRadius = 12.dp,
                        role = GlassSurfaceRole.ARTWORK, elevation = 0.dp, softCard = false) {
                        Box(Modifier.fillMaxWidth().padding(1.dp), contentAlignment = Alignment.Center) {
                            Icon(Icons.AutoMirrored.Outlined.MenuBook, null,
                                tint = ink.copy(alpha = .16f), modifier = Modifier.size(36.dp))
                            Box(Modifier.fillMaxWidth()
                                .then(if (shortArtwork) Modifier.height(92.dp) else Modifier.aspectRatio(posterAspect))
                                .clip(RoundedCornerShape(11.dp))) {
                                if (manga.coverUrl.isNotBlank())
                                    Image(cover, contentDescription = null, contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize())
                            }
                        }
                    }
                }
                Column(Modifier.width(if (stacked) contentWidth else infoWidth).align(Alignment.CenterVertically)
                    .graphicsLayer {
                        val remaining = 1f - (copyArrival?.value ?: 1f)
                        alpha = 1f - .32f * remaining
                        translationY = if (stacked) 6.dp.toPx() * remaining else 0f
                        translationX = if (stacked) 0f else titleDirection * 8.dp.toPx() * remaining
                    },
                    verticalArrangement = Arrangement.spacedBy(if (compactLandscape) 5.dp else 9.dp)) {
                    if (adultProfile) MangaBrowseSource(manga, foreground = ink.copy(alpha = .75f))
                    Text(manga.title, color = ink, style = titleStyle,
                        maxLines = if (shortArtwork) 2 else Int.MAX_VALUE,
                        overflow = if (shortArtwork) TextOverflow.Ellipsis else TextOverflow.Clip,
                        modifier = Modifier.fillMaxWidth().semantics { heading() })
                    val state = listOf(manga.status, manga.latestChapter.takeIf(String::isNotBlank)
                        ?.let { "更新 · $it" }.orEmpty()).filter(String::isNotBlank).joinToString(" · ")
                    val showAuthors = !shortArtwork && manga.authors.any(String::isNotBlank)
                    if (showAuthors || state.isNotBlank()) {
                        Column(verticalArrangement = Arrangement.spacedBy(if (editorial) 2.dp else 6.dp)) {
                            if (!shortArtwork) AuthorNames(manga.authors, ink, enabled = infoVisible, onAuthor = onAuthor)
                            if (state.isNotBlank()) Text(mangaNumberText(state), color = lerp(ink, informationTone, .24f),
                                fontSize = if (compactLandscape) 11.sp else 12.sp,
                                lineHeight = if (compactLandscape) 15.sp else 18.sp,
                                maxLines = if (shortArtwork) 1 else 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            if (!shortArtwork) {
                HeroSynopsis(manga, ink)
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    DetailTags(manga, includeState = false, enabled = infoVisible, onTag = onTag,
                        largeTouchTarget = adultProfile,
                        maximumVisible = if (editorial) 4 else if (adultProfile) 6 else Int.MAX_VALUE)
                    if (onRatings != null) DetailRatingStrip(manga, ink.copy(alpha = .86f), enabled = infoVisible,
                        compact = true, onExpand = onRatings)
                    else if (!adultProfile) MangaBrowseSource(manga, Modifier.padding(top = 6.dp), foreground = ink.copy(alpha = .80f))
                }
            }
        }
    }
}

@Composable
private fun HeroSynopsis(manga: Manga, ink: Color, lines: Int = 2) {
    if (manga.description.isBlank()) return
    Text(manga.description, Modifier.fillMaxWidth().padding(vertical = 2.dp),
        fontFamily = mangaFontFamily(MangaFontScene.READING), color = ink.copy(alpha = .82f),
        fontSize = 14.sp, lineHeight = 22.sp, maxLines = lines, overflow = TextOverflow.Ellipsis)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailTags(manga: Manga, modifier: Modifier = Modifier, onArtwork: Boolean = false,
    includeState: Boolean = true, enabled: Boolean = true, onTag: ((String) -> Unit)?,
    largeTouchTarget: Boolean = false, maximumVisible: Int = Int.MAX_VALUE,
    wrap: Boolean = false) {
    val tags = remember(manga.status, manga.tags, manga.latestChapter, includeState) {
        buildList<Pair<String, Boolean>> {
            val status = manga.status.trim()
            val update = manga.latestChapter.takeIf(String::isNotBlank)?.let { "更新 · $it" }
            if (includeState && status.isNotEmpty()) add(status to false)
            manga.tags.map(String::trim).filter { it.isNotBlank() && it != status && it != update }
                .distinct().forEach { add(it to true) }
            if (includeState && update != null) add(update to false)
        }.distinctBy { it.first }
    }
    if (tags.isEmpty()) return
    val labels: @Composable () -> Unit = {
        tags.take(maximumVisible.coerceAtLeast(1)).forEachIndexed { index, (tag, topic) ->
            DetailTag(tag, index, onArtwork, enabled, largeTouchTarget = largeTouchTarget,
                onClick = if (topic) onTag?.let { action -> { action(tag) } } else null)
        }
    }
    if (wrap) FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp)) { labels() }
    else Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = if (onArtwork) 0.dp else 3.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { labels() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailIntroduction(manga: Manga, backdrop: HazeState, onAuthor: ((String) -> Unit)?,
    onTag: ((String) -> Unit)?, onOriginal: (MangaTag) -> Unit, adultProfile: Boolean = false,
    ratingsAvailable: Boolean, onDismiss: (ratingsRequested: Boolean) -> Unit) {
    var ratingsRequested by remember(manga.sourceId, manga.id) { mutableStateOf(false) }
    val dismissIntroduction = { onDismiss(ratingsRequested) }
    val ratingsAction: @Composable (dismiss: () -> Unit) -> Unit = { dismiss ->
        if (ratingsAvailable) MotionTextButton(onClick = { ratingsRequested = true; dismiss() }) {
            Icon(Icons.Outlined.StarOutline, null, Modifier.size(18.dp))
            Text("各站评分", Modifier.padding(start = 6.dp))
        }
    }
    if (platformKind == PlatformKind.DESKTOP) {
        val colors = MaterialTheme.colorScheme
        val scroll = rememberScrollState()
        MotionBottomSheet(onDismissRequest = dismissIntroduction, desktopWidth = 816.dp, backdrop = backdrop,
            containerColor = colors.surface, contentColor = colors.onSurface) { dismiss ->
            BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max = 590.dp)) {
                val split = maxWidth >= 660.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
                val aliases = remember(manga.alternativeTitles, manga.title) {
                    manga.alternativeTitles.map(String::trim).filter { it.isNotBlank() && it != manga.title }.distinct()
                }
                val metadata: @Composable () -> Unit = {
                    Column(Modifier.fillMaxWidth().background(colors.onSurface.copy(alpha = .045f), RoundedCornerShape(13.dp))
                        .padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        MangaBrowseSource(manga)
                        if (aliases.isNotEmpty()) {
                            Text("其他书名", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                            SelectionContainer { Text(aliases.joinToString(" / "), style = MaterialTheme.typography.bodyMedium) }
                        }
                        DetailTags(manga, onTag = onTag, wrap = true)
                        DetailSourceMetadata(manga, onOriginal)
                        if (!adultProfile) MangaMetricBadges(manga, Modifier.fillMaxWidth(), foreground = DetailSecondary, plain = true)
                    }
                }
                val synopsis: @Composable () -> Unit = {
                    SelectionContainer {
                        Text(manga.description.ifBlank { "来源暂无简介" }, fontFamily = mangaFontFamily(MangaFontScene.READING),
                            fontSize = 16.sp, lineHeight = 28.sp, color = if (manga.description.isBlank()) DetailSecondary else DetailForeground)
                    }
                }
                Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(start = 20.dp, end = 26.dp, top = 12.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(13.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            SelectionContainer { Text(manga.title, style = browseTitleStyle(24.sp, 31.sp), color = DetailForeground) }
                            AuthorNames(manga.authors, DetailSecondary, onAuthor = onAuthor)
                            ratingsAction(dismiss)
                        }
                        MotionIconButton(onClick = dismiss, modifier = Modifier.size(36.dp), tooltip = "关闭作品介绍") {
                            Icon(Icons.Outlined.Close, "关闭作品介绍", Modifier.size(18.dp))
                        }
                    }
                    if (split) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                        Box(Modifier.weight(1.52f)) { synopsis() }
                        Box(Modifier.weight(1f)) { metadata() }
                    } else {
                        synopsis()
                        metadata()
                    }
                }
                Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
                    DesktopVerticalScrollbar(scroll, Modifier.fillMaxHeight())
                }
            }
        }
        return
    }
    MotionBottomSheet(
        onDismissRequest = dismissIntroduction,
        backdrop = backdrop, desktopCloseButton = true,
        containerColor = MaterialTheme.colorScheme.surface, contentColor = DetailForeground,
    ) { dismiss ->
        SelectionContainer {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 540.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp).padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(manga.title, style = browseTitleStyle(24.sp, 31.sp), color = DetailForeground)
                    AuthorNames(manga.authors, DetailSecondary, onAuthor = onAuthor)
                    ratingsAction(dismiss)
                }
                Text(manga.description.ifBlank { "来源暂无简介" },
                    fontFamily = mangaFontFamily(MangaFontScene.READING), fontSize = 16.sp, lineHeight = 27.sp,
                    color = if (manga.description.isBlank()) DetailSecondary else DetailForeground)
                if (adultProfile) MangaBrowseSource(manga)
                DetailTags(manga, onTag = onTag, largeTouchTarget = adultProfile)
                DetailSourceMetadata(manga, onOriginal)
                if (!adultProfile) MangaMetricBadges(manga, Modifier.fillMaxWidth(), foreground = DetailSecondary, plain = true)
            }
        }
    }
}

/** Source-provided relationships live in the existing expanded information surface. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailSourceMetadata(manga: Manga, onOriginal: (MangaTag) -> Unit) {
    val originals = remember(manga.originals) {
        manga.originals.filter { it.name.isNotBlank() }.distinctBy { it.name to it.path }
    }
    val clubs = remember(manga.clubs) { manga.clubs.map(String::trim).filter(String::isNotBlank).distinct() }
    if (originals.isEmpty() && clubs.isEmpty() && manga.contentType.isBlank()) return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (originals.isNotEmpty()) Row(Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            Text("原作", color = DetailSecondary, fontSize = 11.sp, lineHeight = 18.sp,
                modifier = Modifier.padding(vertical = 4.dp))
            FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                originals.forEach { original ->
                    val canBrowse = manga.sourceId == "copy" && CopyOriginalPath.matches(original.path)
                    val interaction = remember(original.name, original.path) { MutableInteractionSource() }
                    Text(original.name, color = if (canBrowse) DetailForeground else DetailSecondary,
                        fontSize = 12.sp, lineHeight = 18.sp,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp))
                            .then(if (canBrowse) Modifier.clickable(
                                interactionSource = interaction, indication = null, role = Role.Button,
                                onClickLabel = "查看原作${original.name}的作品") { onOriginal(original) }
                                .motionPress(interaction) else Modifier)
                            .padding(vertical = 4.dp))
                }
            }
        }
        if (clubs.isNotEmpty()) Row(Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            Text("社团", color = DetailSecondary, fontSize = 11.sp, lineHeight = 18.sp)
            Text(clubs.joinToString(" · "), color = DetailSecondary, fontSize = 12.sp, lineHeight = 18.sp,
                modifier = Modifier.weight(1f))
        }
        if (manga.contentType.isNotBlank()) Row(Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            Text("类型", color = DetailSecondary, fontSize = 11.sp, lineHeight = 18.sp)
            Text(manga.contentType, color = DetailSecondary, fontSize = 12.sp, lineHeight = 18.sp,
                modifier = Modifier.weight(1f))
        }
    }
}

private val CopyOriginalPath = Regex("[A-Za-z0-9_-]{1,160}")

@Composable
internal fun DetailTag(label: String, index: Int, onArtwork: Boolean = false,
    enabled: Boolean = true, largeTouchTarget: Boolean = false,
    onClickLabel: String = "搜索${label}漫画", onClick: (() -> Unit)? = null) {
    val onDark = onArtwork || DetailForeground.luminance() > .5f
    val accent = when (index % 4) {
        0 -> if (onDark) Color(0xFFD9B49E) else Color(0xFF805C43)
        1 -> if (onDark) Color(0xFFAFC4E2) else Color(0xFF486481)
        2 -> if (onDark) Color(0xFFC7B0DC) else Color(0xFF75588A)
        else -> if (onDark) Color(0xFFD5AFBB) else Color(0xFF865B6B)
    }
    val interaction = remember(label) { MutableInteractionSource() }
    val touchHeight = if (largeTouchTarget) 44.dp else 32.dp
    if (onArtwork) {
        Box(Modifier.heightIn(min = touchHeight).then(if (onClick != null)
            Modifier.clickable(interactionSource = interaction, indication = null, enabled = enabled,
                role = Role.Button, onClickLabel = onClickLabel, onClick = onClick)
                .motionPress(interaction, enabled = enabled) else Modifier).padding(horizontal = 3.dp),
            contentAlignment = Alignment.Center) {
            Text(label, modifier = Modifier.clip(RoundedCornerShape(6.dp))
                .background(accent.copy(alpha = .12f)).padding(horizontal = 6.dp, vertical = 3.dp),
                color = accent, fontSize = 12.sp, lineHeight = 18.sp,
                maxLines = 1)
        }
        return
    }
    Box(
        modifier = if (onClick != null) Modifier.heightIn(min = touchHeight).widthIn(min = touchHeight)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled,
                role = Role.Button, onClickLabel = onClickLabel, onClick = onClick)
            .motionPress(interaction, enabled = enabled)
            else Modifier,
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            modifier = Modifier.clip(RoundedCornerShape(7.dp))
                .background(accent.copy(alpha = if (onArtwork) .18f else if (onDark) .12f else .085f))
                .padding(horizontal = 7.dp, vertical = 4.dp),
            color = accent, fontSize = 12.sp, lineHeight = 18.sp, maxLines = 1,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AuthorNames(authors: List<String>, color: Color, enabled: Boolean = true,
    onAuthor: ((String) -> Unit)?) {
    if (authors.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        authors.filter(String::isNotBlank).distinct().forEach { name ->
            val interaction = remember(name) { MutableInteractionSource() }
            Text(name, color = color, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(6.dp))
                    .then(if (onAuthor != null) Modifier.clickable(enabled = enabled, role = Role.Button,
                        interactionSource = interaction, indication = null,
                        onClickLabel = "查看${name}的漫画") { onAuthor(name) }
                        .motionPress(interaction, enabled = enabled) else Modifier)
                    .padding(vertical = 4.dp))
        }
    }
}

/** One section row owns navigation and the actions relevant to the selected section. */
@Composable
private fun DetailSections(
    selected: Int, chapterCount: Int, commentCount: String?, onSelect: (Int) -> Unit, active: Boolean,
    compactLandscape: Boolean, landscapeTools: Boolean,
    filterOpen: Boolean, filterChanged: Boolean, onToggleFilter: () -> Unit,
    downloadMode: Boolean, onToggleDownload: () -> Unit,
    sourceId: String, sourceName: String, sourceCount: Int,
    sourceLoading: Boolean, sourcesChecking: Boolean, pendingSourceCount: Int,
    onManageSources: () -> Unit,
    commentsAvailable: Boolean,
    sourceComments: Boolean = false,
    onClose: (() -> Unit)? = null, closeFocus: FocusRequester? = null,
) {
    val labels = if (commentsAvailable) listOf("章节", "评论") else listOf("章节")
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val countStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp)
    val headingSize = if (compactLandscape) 14.sp else 15.sp
    val countInk = if (compactLandscape) mangaMetricValueStyle(10.sp, 14.sp)
        else mangaMetricValueStyle(12.sp, 16.sp)
    BoxWithConstraints(Modifier.fillMaxWidth().motionInputGate(active)
        .padding(horizontal = if (compactLandscape) 8.dp else 16.dp).padding(bottom = 2.dp)) {
        val availableWidth = maxWidth
        val scale = density.fontScale.coerceAtLeast(1f)
        val desktopLabels = !landscapeTools && platformKind == PlatformKind.DESKTOP && availableWidth >= 425.dp * scale
        val compactSource = landscapeTools
        val sourceLabel = if (pendingSourceCount > 0) "待确认 $pendingSourceCount"
            else if (desktopLabels) "来源 $sourceCount" else sourceCount.toString()
        val sourceLabelWidth = if (compactSource) 0.dp else with(density) {
            measurer.measure(sourceLabel, countStyle, maxLines = 1).size.width.toDp()
        }
        val comments = commentsAvailable && selected == 1
        val sourceWidth = if (compactSource) 48.dp else (sourceLabelWidth + 46.dp).coerceAtLeast(48.dp)
            .coerceAtMost((availableWidth - 120.dp).coerceAtLeast(48.dp))
        // Keep action width and the tab track continuous while the whole
        // section rail travels with the shrinking artwork above it.
        val touchSize = if (platformKind == PlatformKind.DESKTOP) 44.dp else 48.dp
        val toolWidth = if (desktopLabels) maxOf(92.dp * scale, touchSize) else touchSize
        val chapterActionsWidth = sourceWidth + toolWidth + 4.dp
        val actionsWidth by animateDpAsState(
            targetValue = if (comments) { if (sourceComments) 0.dp else toolWidth } else chapterActionsWidth,
            animationSpec = if (LocalMotionEnabled.current)
                spring(dampingRatio = MangaMotion.NavigationDamping, stiffness = 430f)
                else snap(),
            label = "detail-section-actions-width",
        )
        // Keep targets full size when a split-phone window cannot fit both groups.
        // Base the decision on the widest actual section, not its animating width.
        val stack = availableWidth < touchSize * labels.size + chapterActionsWidth + 16.dp
        val preferredTabsWidth = ((if (commentsAvailable) 164f else 82f) * scale).dp
        val tabWidth = preferredTabsWidth.coerceAtMost(if (stack) availableWidth
            else (availableWidth - actionsWidth - 16.dp).coerceAtLeast(0.dp))
        val tabs: @Composable () -> Unit = {
            if (!commentsAvailable) Row(Modifier.width(tabWidth).height(touchSize),
                horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("章节", Modifier.semantics { heading() }, color = DetailForeground,
                    fontSize = headingSize, fontWeight = FontWeight.SemiBold, maxLines = 1)
                if (chapterCount > 0) Text(chapterCount.toString(), color = DetailSecondary,
                    style = countInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else MotionTabs(if (comments) 1 else 0, labels, { index -> if (active) onSelect(index) },
                modifier = Modifier.width(tabWidth),
                foreground = DetailForeground, muted = DetailSecondary,
                track = Color.Transparent, indicator = DetailForeground.copy(alpha = .85f),
                compact = !compactSource || tabWidth >= 140.dp * scale, controlHeight = touchSize, fontSize = 13.sp,
                treatment = MotionTabTreatment.Underline,
                itemContent = { index, chosen, color ->
                    val count = if (index == 0) chapterCount.takeIf { it > 0 }?.toString() else commentCount
                    Row(Modifier.semantics(mergeDescendants = true) {
                        contentDescription = listOfNotNull(labels[index], count).joinToString("，")
                    }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(labels[index], color = color, fontSize = headingSize,
                            fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        count?.let { Text(it, Modifier.weight(1f, fill = false),
                            color = if (compactLandscape) DetailSecondary else color.copy(alpha = .80f), style = countInk,
                            maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                })
        }
        val tools: @Composable () -> Unit = {
            MotionSwap(comments, Modifier.width(actionsWidth).height(touchSize), scaleContent = false) { showingComments ->
                Row(Modifier.fillMaxWidth().motionInputGate(active && showingComments == comments),
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (!showingComments) DetailSourceAction(
                        sourceId, sourceName, sourceCount, pendingSourceCount, sourceLabel,
                        sourceLoading, sourcesChecking, sourceWidth, touchSize, compactSource, active, onManageSources)
                    if (!showingComments || !sourceComments) {
                        val icon = if (showingComments) Icons.Outlined.FilterList
                            else if (downloadMode) Icons.Outlined.Check else Icons.Outlined.Download
                        val label = if (showingComments) {
                            if (filterOpen) "收起筛选" else "筛选评论"
                        } else if (downloadMode) "退出下载" else "下载章节"
                        val action = if (showingComments) onToggleFilter else onToggleDownload
                        val chosen = if (showingComments) filterOpen || filterChanged else downloadMode
                        if (desktopLabels) MotionTextButton(onClick = action, enabled = active, modifier = Modifier.width(toolWidth),
                            contentPadding = PaddingValues(horizontal = 6.dp)) {
                            val tint = if (chosen) MaterialTheme.colorScheme.primary else DetailSecondary
                            Icon(icon, null, Modifier.size(16.dp), tint = tint)
                            Spacer(Modifier.width(5.dp))
                            Text(label, color = tint, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        } else DetailAction(icon, if (showingComments) {
                            if (filterOpen) "收起评论筛选" else "筛选评论"
                        } else if (downloadMode) "退出连续下载" else "连续下载章节", selected = chosen,
                            enabled = active, hitSize = touchSize, compactGlyph = landscapeTools, onClick = action)
                    }
                }
            }
        }
        if (landscapeTools) {
            val sectionName = if (comments) "评论" else "章节"
            val count = if (comments) commentCount else chapterCount.takeIf { it > 0 }?.toString()
            val sectionHeading: @Composable (Modifier) -> Unit = { placement ->
                Row(placement.clearAndSetSemantics {
                    heading()
                    contentDescription = listOfNotNull(sectionName, count).joinToString("，")
                }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(sectionName, color = DetailForeground, fontSize = headingSize, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (count != null) Text(count, Modifier.weight(1f, fill = false), style = countInk,
                        color = DetailSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            val switchSection: @Composable () -> Unit = {
                if (commentsAvailable) {
                    val destination = if (comments) "查看章节" else "查看评论"
                    val icon = if (comments) Icons.AutoMirrored.Outlined.MenuBook else Icons.Outlined.Forum
                    MotionIconButton(onClick = { onSelect(if (comments) 0 else 1) }, enabled = active,
                        modifier = Modifier.size(touchSize).semantics { stateDescription = "当前显示$sectionName" },
                        tooltip = destination) {
                        Icon(icon, destination, Modifier.size(16.dp), tint = DetailSecondary)
                    }
                }
            }
            val close: @Composable () -> Unit = {
                if (onClose != null) {
                    val label = if (comments) "收起评论" else "收起目录"
                    MotionIconButton(onClick = onClose, enabled = active, tooltip = label,
                        modifier = Modifier.size(touchSize).then(if (closeFocus == null) Modifier else Modifier.focusRequester(closeFocus))) {
                        Icon(Icons.Outlined.Close, label, Modifier.size(19.dp), tint = DetailForeground)
                    }
                }
            }
            val switchWidth = if (commentsAvailable) touchSize else 0.dp
            val headingRoom = availableWidth - chapterActionsWidth - switchWidth - if (onClose == null) 0.dp else touchSize
            if (headingRoom >= 6.dp + with(density) { headingSize.toDp() * 2 }) {
                Row(Modifier.fillMaxWidth().heightIn(min = touchSize), verticalAlignment = Alignment.CenterVertically) {
                    close()
                    sectionHeading(Modifier.weight(1f).padding(end = 6.dp))
                    switchSection()
                    tools()
                }
            } else {
                Column(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().heightIn(min = touchSize), verticalAlignment = Alignment.CenterVertically) {
                        close()
                        sectionHeading(Modifier.weight(1f))
                        switchSection()
                    }
                    if (actionsWidth > 0.dp) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) { tools() }
                }
            }
        } else if (stack) {
            Column(Modifier.fillMaxWidth()) {
                tabs()
                if (actionsWidth > 0.dp) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) { tools() }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                tabs()
                Spacer(Modifier.weight(1f))
                tools()
            }
        }
    }
}

@Composable
private fun DetailSourceAction(
    sourceId: String, sourceName: String, sourceCount: Int, pendingSourceCount: Int, label: String,
    sourceLoading: Boolean, sourcesChecking: Boolean, width: Dp, height: Dp,
    compact: Boolean, active: Boolean, onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pending = pendingSourceCount > 0
    val color = DetailSecondary
    Row(Modifier.width(width).height(height).clip(RoundedCornerShape(10.dp))
        .clickable(interactionSource = interaction, indication = null, role = Role.Button,
            enabled = active, onClickLabel = "管理漫画来源", onClick = onClick)
        .motionPress(interaction, enabled = active, pressedScale = .96f)
        .semantics(mergeDescendants = true) {
            contentDescription = "${sourceName}，漫画来源"
            stateDescription = listOfNotNull(
                "目录包含 ${sourceCount} 个来源",
                "待确认 ${pendingSourceCount} 个来源".takeIf { pending },
                "正在准备来源".takeIf { sourceLoading },
                "正在检查来源".takeIf { sourcesChecking },
            ).joinToString("，")
        }.padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp, if (compact) Alignment.CenterHorizontally else Alignment.Start)) {
        BodySourceMark(sourceId, sourceName, Modifier.size(if (compact) 14.dp else 17.dp), muted = true)
        if (!compact) Text(label,
            Modifier.weight(1f), color = color, fontSize = 10.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!compact || pending || sourceLoading || sourcesChecking) Box(Modifier.size(13.dp), contentAlignment = Alignment.Center) {
            when {
                pending -> Icon(Icons.Outlined.Info, null, Modifier.size(13.dp), tint = mangaStatusColors().waiting)
                sourceLoading || sourcesChecking -> MotionBusyIndicator(Modifier.size(11.dp),
                    color = color, strokeWidth = 1.2.dp)
                else -> Icon(Icons.Outlined.ChevronRight, null, Modifier.size(13.dp), tint = color)
            }
        }
    }
}

@Composable
internal fun DetailAction(
    icon: ImageVector,
    description: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    hitSize: Dp = 44.dp,
    compactGlyph: Boolean = false,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier.size(hitSize)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                enabled = enabled, onClick = onClick)
            .motionPress(interaction, enabled = enabled, pressedScale = .94f)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected && !compactGlyph) DetailForeground.copy(alpha = .10f) else Color.Transparent),
        contentAlignment = Alignment.Center,
    ) {
        if (selected && compactGlyph) Box(Modifier.size(28.dp)
            .background(DetailForeground.copy(alpha = .10f), RoundedCornerShape(8.dp)))
        val glyphSize = if (compactGlyph) 16.dp else 19.dp
        MotionSwap(icon, Modifier.size(glyphSize)) { currentIcon ->
            Icon(currentIcon, description,
                tint = if (!enabled) DetailMuted.copy(alpha = .3f) else if (selected) DetailForeground else DetailSecondary,
                modifier = Modifier.size(glyphSize))
        }
        DesktopIconTooltip(description, interaction, enabled = enabled)
    }
}

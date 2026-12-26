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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.statusBars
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
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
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
import dev.mangaflow.data.ChapterSemantics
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
import dev.mangaflow.storage.DownloadStore.Companion.LOCAL_SOURCE_URL
import dev.mangaflow.storage.DetailAppearanceStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mangaflow.storage.DownloadStatus
import dev.mangaflow.storage.ChapterDownloadPostAction
import dev.mangaflow.storage.ChapterDownloadSelectionOwner
import dev.mangaflow.storage.ChapterPreparationState
import dev.mangaflow.storage.ReadingProgress
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.sceneArrival
import dev.mangaflow.ui.motion.rememberSceneArrival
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
internal val DetailForeground: Color @Composable get() = MaterialTheme.colorScheme.onSurface
internal val DetailSecondary: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
internal val DetailMuted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .85f)
internal val DetailLine: Color @Composable get() = MaterialTheme.colorScheme.onSurface.copy(alpha = .08f)

private data class DetailSectionPlacement(
    val modifier: Modifier,
    val bottomPadding: Dp,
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
    preferredResumeRowKey: String? = null,
    onContinuePreferred: (() -> Unit)? = null,
    onOriginal: (MangaTag) -> Unit = {},
    adultProfile: Boolean = false,
    onOpenTracking: (() -> Unit)? = null,
    desktopFindRequest: Int = 0,
    onDesktopFindHandled: (Int) -> Unit = {},
    onFavoriteResult: (((Boolean) -> Unit) -> Unit)? = null,
    onBatchDownload: ((List<Pair<Chapter, ChapterVariant>>, DownloadRouteMode?) -> Unit)? = null,
    onConfiguredDownload: ((Chapter, ChapterVariant, DownloadRouteMode?, ChapterDownloadPostAction, ChapterDownloadSelectionOwner) -> Unit)? = null,
    readingLibrary: dev.mangaflow.storage.LibraryStore? = null,
    followDirectory: List<Chapter> = emptyList(),
    onFollow: ((Manga, Chapter, (Boolean) -> Unit) -> Unit)? = null,
    onReadDownloaded: (DownloadEntry, Boolean) -> Unit = { entry, restart ->
        if (restart) onRestart(entry.chapter) else onRead(entry.chapter)
    },
) {
    val current = detail?.manga ?: manga
    // Source details, late chapter batches and a change of layout all belong to the same visit.
    val scene = rememberSceneArrival(manga.id, active)
    // Layout parity is independent of provider capability; restricted metadata actions
    // still use the same explicit profile gates as the catalogue and introduction.
    val artworkFirst = platformKind == PlatformKind.ANDROID || platformKind == PlatformKind.DESKTOP
    var batchChapterScope by remember(current.id) { mutableStateOf<Map<String, String>?>(null) }
    var pendingDownload by remember(current.id) { mutableStateOf<Chapter?>(null) }
    var pendingDownloadAnchor by remember(current.id) { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    // The store keys a download by both the work and chapter, including unqualified local IDs.
    val downloaded = remember(downloadEntries, current.id) {
        downloadEntries.asSequence().filter { it.manga.id == current.id }.associateBy { it.chapter.id }
    }
    val preparingSources = remember(downloadPreparations, current.id) {
        downloadPreparations.asSequence().filter { it.manga.id == current.id }.associateBy { it.chapter.id }
    }
    LaunchedEffect(active, current.id) {
        if (!active) {
            pendingDownload = null
            batchChapterScope = null
        }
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
    val preferredChapterId = preferredResumeChapter?.id?.takeIf { onContinuePreferred != null }
    val copyProgress = cloudProgress?.takeIf { it.mangaId == current.id && it.owner != null }
    var section by rememberSaveable(manga.id) { mutableIntStateOf(0) }
    var handledFindRequest by rememberSaveable(manga.id) { mutableIntStateOf(0) }
    var chapterLocateRevision by rememberSaveable(manga.id) { mutableIntStateOf(0) }
    var chapterDownloadMode by rememberSaveable(manga.id) { mutableStateOf(false) }
    val sections = rememberSaveableStateHolder()
    val activeSection = if (commentsAvailable) section.coerceIn(0, 1) else 0

    var fullIntroduction by rememberSaveable(manga.id) { mutableStateOf(false) }
    var layoutSheet by remember(current.sourceId, current.id, active) { mutableStateOf(false) }
    var fullRatings by rememberSaveable(manga.id) { mutableStateOf(false) }
    var commentFilterOpen by remember(manga.id) { mutableStateOf(false) }
    var commentFilterChanged by remember(manga.id) { mutableStateOf(false) }
    var dockHidden by remember(manga.id) { mutableStateOf(false) }
    val dockTravel = remember(manga.id) { floatArrayOf(0f) }
    var commentsList by remember(manga.id) { mutableStateOf<LazyListState?>(null) }
    var commentsOpenRevision by remember(manga.id) { mutableIntStateOf(0) }
    val commentTab = remember(manga.id) { PopupAnchor() }
    var commentOrigin by remember(manga.id) { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val commentCount = detailCommentCount(reviews)
    LaunchedEffect(active, desktopFindRequest) {
        if (active && desktopFindRequest > 0 && desktopFindRequest != handledFindRequest) {
            handledFindRequest = desktopFindRequest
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
    val atmosphereColor = animateColorAsState(lerp(DetailBackground, coverColor, .48f),
        animationSpec = if (motion) tween(420, easing = MangaMotion.EnterEasing) else snap(),
        label = "detail-artwork-atmosphere")
    val informationTone = animateColorAsState(lerp(DetailBackground, coverColor,
        if (DetailBackground.luminance() > .5f) .035f else .07f),
        animationSpec = if (motion) tween(420, easing = MangaMotion.EnterEasing) else snap(),
        label = "detail-information-tone")
    val drawPalette = platformKind == PlatformKind.ANDROID && !adultProfile
    val lightDetail = DetailBackground.luminance() > .5f
    val accessibility = LocalPlatformAccessibilityPreferences.current
    val opaqueInformation = accessibility.reduceTransparency || accessibility.increaseContrast
    val dockDensity = LocalDensity.current
    var measuredDockHeight by remember(current.id, dockDensity) { mutableIntStateOf(0) }
    val window = LocalMangaWindow.current
    var chapterEditor by remember(current.id) { mutableStateOf(false) }
    val detailIme = WindowInsets.ime
    val sceneInsets = screenFitSceneInsets().asPaddingValues()
    val sceneViewport = screenFitSceneViewportInsets().asPaddingValues()
    val stableTop = sceneInsets.calculateTopPadding() + sceneViewport.calculateTopPadding()
    val margins = LocalScreenFit.current.marginDp.dp * 2
    // Collapse controls at most once per breakpoint. Do not remove the live search field or
    // reparent its list while the IME animates. Back restores actions before leaving the query.
    val editorSpace by remember(current.id, window, detailIme, dockDensity, stableTop, margins) {
        derivedStateOf {
            val keyboard = detailIme.getBottom(dockDensity)
            if (platformKind != PlatformKind.ANDROID || keyboard == 0 || !chapterEditor) 0
            else {
                val usable = window.height - stableTop - margins - with(dockDensity) { keyboard.toDp() }
                val scale = dockDensity.fontScale.coerceIn(1f, 1.6f)
                when {
                    usable < 166.dp * scale -> 3
                    usable < 230.dp * scale -> 2
                    usable < 340.dp * scale -> 1
                    else -> 0
                }
            }
        }
    }
    val compactChapterSearch = activeSection == 0 && editorSpace > 0
    val requestedCoverWidth = with(dockDensity) { (window.width * .5f).roundToPx() }.coerceIn(320, 1024)
    // Resize the artwork continuously, but do not restart Coil for every window pixel.
    // Round decode requests upward so the existing detail requirement is never reduced.
    val coverDecodeWidth = if (platformKind == PlatformKind.DESKTOP || artworkFirst)
        ((requestedCoverWidth + 127) / 128 * 128).coerceAtMost(1024) else requestedCoverWidth
    val coverIdentity = repository?.let { mangaCoverIdentity(current, it) }
    val coverKey = coverIdentity?.cacheKey ?: current.coverUrl
    val coverRequest = remember(context, current.coverUrl, current.sourceUrl, current.id, coverIdentity, coverRetry, coverDecodeWidth) {
        ImageRequest.Builder(imagePlatformContext(context)).data(coverIdentity?.url ?: current.coverUrl)
            .sourceNetwork(dev.mangaflow.data.SourceKeys.decodeManga(current.id).sourceId)
            .softwareBitmap()
            .size(coverDecodeWidth, coverDecodeWidth * 3 / 2)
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
    val sectionPane: @Composable (Modifier, Dp, () -> Unit) -> Unit = { paneModifier, paneBottomPadding, openMobileSearch ->
        Column(paneModifier) {
            if (!compactChapterSearch) DetailSections(
                modifier = Modifier.sceneArrival(scene, 4, 8.dp),
                selected = activeSection,
                active = active,
                commentsAvailable = commentsAvailable, sourceComments = sourceCommentsContent != null,
                commentTab = commentTab,
                chapterCount = chapters.size, commentCount = commentCount,
                onSelect = { target ->
                    if (active && target != activeSection && (target == 0 || commentsAvailable)) {
                        if (target == 1) {
                            // Do not restore a previously scrolled comment position on a new visit.
                            // The pane may still be transitioning, so also notify its own list state.
                            commentOrigin = commentTab.bounds()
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
                localImport = current.sourceUrl == LOCAL_SOURCE_URL,
                sourceCount = sourceCount, sourceLoading = sourceLoading,
                sourcesChecking = sourcesChecking, pendingSourceCount = pendingSourceCount,
                onManageSources = onManageSources,
            )
            if (!compactChapterSearch && onFollow != null && current.sourceUrl != LOCAL_SOURCE_URL) {
                DownloadFollowControl(current, followDirectory, adultProfile,
                    visible = activeSection == 0 && chapterDownloadMode,
                    ready = active && !loading && detail != null && error == null && followDirectory.isNotEmpty() &&
                        !sourcesChecking && !sourceLoading && sourceError == null,
                    onFollow = onFollow)
            }
            // Let content draw behind the floating dock to the physical bottom edge.
            // Reserve its stable clearance inside each list so the last item stays reachable.
            MotionTabContent(activeSection, Modifier.weight(1f).fillMaxWidth()
                .sceneArrival(scene.takeIf { activeSection == 0 }, 5),
                contentKey = { it }, order = { it }, soft = true) { targetSection ->
                sections.SaveableStateProvider(targetSection) {
                    when (targetSection) {
                        0 -> DetailCatalog(
                            mangaId = current.id, chapters = chapters, downloaded = downloaded, preparations = preparingSources,
                            repository = repository,
                            progress = resume, chapterPositions = chapterPositions,
                            locateRevision = chapterLocateRevision,
                            liveLocateRevision = { chapterLocateRevision },
                            preferredChapterId = preferredChapterId, preferredResumeRowKey = preferredResumeRowKey,
                            onLocate = { openMobileSearch(); chapterLocateRevision++ },
                            onLocateSources = onManageSources,
                            loading = loading, error = error,
                            active = active && targetSection == activeSection,
                            onScrollTarget = { catalogGrid = it },
                            onRetry = onRetry, onRead = onRead, onContinue = onContinue, onRestart = onRestart,
                            onReadDownloaded = onReadDownloaded,
                            onDownload = { chapter, anchor -> if (active) {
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
                            onOpenMobileSearch = openMobileSearch,
                            onMobileSearchVisibility = { chapterEditor = it },
                            compactSearch = editorSpace >= 3,
                            onBatchDownload = if (onBatchDownload == null && platformKind != PlatformKind.DESKTOP) null else { scoped ->
                                if (active) batchChapterScope = scoped.associate { it.id to it.logicalId.ifBlank { it.id } }
                            },
                        )
                        else -> Box(Modifier.fillMaxSize().commentEntrance(commentOrigin, fromBottom = false,
                            visible = targetSection == activeSection), contentAlignment = Alignment.TopCenter) {
                            val discussionWidth = if (platformKind == PlatformKind.DESKTOP)
                                Modifier.widthIn(max = 736.dp).fillMaxSize() else Modifier.fillMaxSize()
                            if (sourceCommentsContent != null) {
                                sourceCommentsContent(discussionWidth, paneBottomPadding, commentsOpenRevision,
                                    active && targetSection == activeSection)
                            } else if (commentsAvailable) Box(discussionWidth) {
                                CommunityPanel(
                                    mangaId = current.id, sources = reviews, loading = reviewsLoading,
                                    openRevision = commentsOpenRevision,
                                    onMore = onReviewMore, onRetry = onReviewRetry, onMatch = onReviewMatch,
                                    onRelink = onReviewRelink, loadReplies = loadReplies,
                                    onScrollTarget = { commentsList = it }, backdrop = readingBackdrop,
                                    captureBackdrop = false,
                                    active = active && targetSection == activeSection, bottomPadding = paneBottomPadding,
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
            currentSectionPane(placement.modifier, placement.bottomPadding, placement.onSearch)
        }
    }

    Box(Modifier.fillMaxSize().detailPaletteBackground(informationTone, drawPalette)) {
    BoxWithConstraints(
        Modifier.fillMaxSize().align(Alignment.TopCenter)
            .screenFitViewport().imePadding(),
    ) {
        val density = LocalDensity.current
        val viewportWidth = minOf(maxWidth, MangaLayout.DetailWidth)
        val androidEditorial = platformKind == PlatformKind.ANDROID && !adultProfile
        val fontScale = density.fontScale.coerceAtLeast(1f)
        val imeBottom = detailIme.getBottom(density)
        val directoryKeyboard = platformKind != PlatformKind.DESKTOP && activeSection == 0 && imeBottom > 0
        val desktopWidth = minOf(maxWidth, 1440.dp)
        val desktopMargin = if (desktopWidth >= 1100.dp) 28.dp else 16.dp
        val columnGap = if (desktopWidth >= 1040.dp) 24.dp else 12.dp
        val summaryWidth = (desktopWidth * .30f).coerceIn(242.dp * fontScale.coerceAtMost(1.4f), 388.dp)
        // Retain the largest real dock clearance: condensing must not move the last chapter rows.
        val sceneBottom = sceneInsets.calculateBottomPadding()
        val bottomInset = if (directoryKeyboard) 0.dp else sceneBottom
        val readingInset = maxOf((38f * fontScale + 10f).coerceAtLeast(56f).dp,
            with(density) { measuredDockHeight.toDp() }) + 16.dp + bottomInset
        val statusInset = sceneInsets.calculateTopPadding()
        val availableHeight = (maxHeight - statusInset).coerceAtLeast(0.dp)
        // The keyboard may shorten the actual catalogue, but must not move it to a different
        // layout as the user types. A real split-screen resize has no IME inset to add back.
        val unobscuredHeight = if (directoryKeyboard) maxOf(maxHeight,
            minOf(window.height, maxHeight + with(density) { imeBottom.toDp() } -
                sceneViewport.calculateBottomPadding())) else maxHeight
        val stageGutter = if (desktopWidth >= 1100.dp) 28.dp else 20.dp
        // Allow a wider chapter row without spending space reserved for the cover and title.
        val catalogueWidth = (desktopWidth * .40f).coerceIn(324.dp, 540.dp)
        val artworkWidth = desktopWidth - catalogueWidth - stageGutter * 2 - columnGap
        val artworkStage = artworkFirst && desktopWidth >= 840.dp &&
            unobscuredHeight - statusInset - sceneBottom >= 446.dp &&
            (platformKind == PlatformKind.DESKTOP || maxWidth > unobscuredHeight) &&
            artworkWidth >= 390.dp * fontScale && catalogueWidth >= 306.dp * fontScale
        // Retain the restricted edition's existing desktop fallback while the
        // larger shared artwork stage is unavailable.
        val desktopDetail = adultProfile && !artworkStage && platformKind == PlatformKind.DESKTOP &&
            maxWidth >= 768.dp * fontScale.coerceAtMost(1.65f) && maxHeight >= 390.dp
        val fixedDetail = desktopDetail || artworkStage
        val desktopHeroHeight = if (desktopDetail && desktopWidth >= 920.dp * fontScale &&
            availableHeight >= 610.dp * fontScale) (availableHeight * .31f).coerceIn(195.dp, 246.dp) else null
        val compactHero = fixedDetail || availableHeight < 600.dp
        val shortArtwork = artworkFirst && !fixedDetail && !directoryKeyboard &&
            availableHeight >= 330.dp && availableHeight < 420.dp &&
            maxWidth >= 560.dp && fontScale <= 1.65f
        val collapsedHero = !fixedDetail && availableHeight < 420.dp && !shortArtwork
        // Preserve the full-rating entry when the short hero omits its metrics or the
        // desktop fallback can scroll them away. The information sheet covers narrower widths.
        val ratingsInToolbar = !adultProfile && !artworkStage && maxWidth >= 560.dp &&
            (shortArtwork || collapsedHero || platformKind == PlatformKind.DESKTOP)
        val seamHeight = if (collapsedHero) 0.dp else 6.dp
        // Safety belongs to the artwork's content, not a clipped viewport below the toolbar.
        val hideToolbar = compactChapterSearch && editorSpace >= 2
        val toolbarClearance = statusInset + if (hideToolbar) 0.dp else 56.dp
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
            section = 0
            if (resume != null || preferredChapterId != null) chapterLocateRevision++
            dockHidden = false
            if (!fixedDetail && !fromComments) collapseChapterHeader() else contentsJump?.cancel()
        }
        val bookLocator = remember(chapters.size, preferredChapterId, resume, fixedDetail, activeSection) {
            val continuing = preferredChapterId != null || resume != null
            val cursor = resume?.takeIf { preferredChapterId == null && it.pageIndex in 0 until it.pageCount }
            if (chapters.isEmpty() || fixedDetail && activeSection == 0 && !continuing) null
            else BookLocator(chapters.size, continuing, detailReadingFraction(cursor), detailReadingPercent(cursor))
        }
        val nextUnread = if (resume != null && resume.pageCount > 1 && resume.pageIndex == resume.pageCount - 1 &&
            preferredChapterId == null && chapterPositions != null && detail != null && !loading && error == null &&
            !sourceLoading && !sourcesChecking) {
            rememberNextUnreadChapter(detail.chapters, resume.chapterId, chapterPositions)
        } else null
        val dock: @Composable (Modifier, Boolean) -> Unit = { dockModifier, permanent ->
            DetailReadingDock(mangaId = current.id, backdrop = readingBackdrop,
                resume = resume, firstChapter = chapters.firstOrNull(), loading = loading, nextUnread = nextUnread,
                hidden = !permanent && (dockHidden || directoryKeyboard), collapseProgress = { dockCollapse }, active = active,
                persistent = permanent, modifier = dockModifier.sceneArrival(scene, 6, 14.dp),
                onHeightChanged = { if (!permanent) measuredDockHeight = maxOf(measuredDockHeight, it) },
                onContinue = onContinue, onRead = onRead, onRestart = onRestart, onContents = openContents,
                preferredResumeChapter = preferredResumeChapter, onContinuePreferred = onContinuePreferred,
                cloudProgress = copyProgress, onAdoptCloudProgress = onAdoptCloudProgress,
                onRetryCloudProgress = onRetryCloudProgress,
                onBookLayout = if (readingLibrary != null && current.id.isNotBlank()) ({ layoutSheet = true }) else null)
        }
        // A fixed atmosphere sits behind the moving book and opaque catalogue plane.
        // Floating controls sample the final composed scene through the existing Haze source.
        val toolbarWidth = if (fixedDetail) Modifier.width(desktopWidth)
            else Modifier.widthIn(max = MangaLayout.DetailWidth).fillMaxWidth()
        Box(Modifier.fillMaxSize().mangaHazeSource(readingBackdrop).detailPaletteBackground(informationTone, drawPalette)) {
            val summaryScroll = rememberScrollState()
            if (artworkStage) {
                // The catalogue is its own reading plane. No oversized glass slab sits over the cover.
                Row(Modifier.width(desktopWidth).fillMaxHeight().align(Alignment.TopCenter)
                    .padding(start = stageGutter, end = stageGutter,
                        top = toolbarClearance + 8.dp, bottom = bottomInset + 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(columnGap)) {
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            Column(Modifier.fillMaxSize().verticalScroll(summaryScroll)
                                .padding(start = 4.dp, end = 12.dp, bottom = 10.dp),
                                verticalArrangement = Arrangement.Center) {
                                HeroBookInformation(current, coverPainter, artworkBackdrop, informationTone, scene,
                                    locator = bookLocator, openContents = openContents,
                                    compact = false, artworkHeadroom = 0.dp, desktopSummary = true,
                                    interactive = active,
                                    artworkStageHeight = (availableHeight * .48f).coerceIn(152.dp, 390.dp),
                                    adultProfile = adultProfile,
                                    onPosterHeight = { posterHeightPx.intValue = it },
                                    onIntroduction = { fullIntroduction = true },
                                    onRatings = if (adultProfile) null else ({ fullRatings = true }),
                                    onAuthor = onAuthor?.let { action -> { name -> action(current, name) } },
                                    onTag = onTag?.let { action -> { tag -> action(current, tag) } }, collapse = { 0f })
                            }
                            if (platformKind == PlatformKind.DESKTOP)
                                DesktopVerticalScrollbar(summaryScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                        }
                        if (!directoryKeyboard) Box(Modifier.fillMaxWidth().padding(top = 8.dp, start = 4.dp, end = 12.dp)) {
                            dock(Modifier.widthIn(max = 480.dp).fillMaxWidth(), true)
                        }
                    }
                    placeSection(DetailSectionPlacement(
                        Modifier.width(catalogueWidth).fillMaxHeight().detailPaletteBackground(informationTone, drawPalette), 12.dp,
                    ))
                }
            } else if (desktopDetail) {
                val book: @Composable () -> Unit = {
                    HeroBookInformation(current, coverPainter, artworkBackdrop, informationTone, scene,
                        locator = bookLocator, openContents = openContents,
                        compact = true, artworkHeadroom = 0.dp, adultProfile = adultProfile, desktopSummary = true,
                        interactive = active,
                        desktopHeroHeight = desktopHeroHeight, desktopReadAction = {
                            dock(Modifier.widthIn(max = 350.dp).fillMaxWidth(), true)
                        }, onPosterHeight = { posterHeightPx.intValue = it }, onIntroduction = { fullIntroduction = true },
                        onRatings = if (adultProfile) null else ({ fullRatings = true }),
                        onAuthor = onAuthor?.let { action -> { name -> action(current, name) } },
                        onTag = onTag?.let { action -> { tag -> action(current, tag) } }, collapse = { 0f })
                }
                val frame = Modifier.width(desktopWidth).fillMaxHeight().align(Alignment.TopCenter)
                    .padding(start = desktopMargin, end = desktopMargin, top = toolbarClearance + 8.dp,
                        bottom = 10.dp + bottomInset)
                if (desktopHeroHeight != null) {
                    Column(frame, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        book()
                        sectionPane(Modifier.fillMaxWidth().weight(1f).background(informationTone.value,
                            RoundedCornerShape(16.dp)).padding(top = 8.dp), 14.dp) {}
                    }
                } else Row(frame, horizontalArrangement = Arrangement.spacedBy(columnGap)) {
                    Column(Modifier.width(summaryWidth).fillMaxHeight()) {
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            Column(Modifier.fillMaxSize().verticalScroll(summaryScroll)
                                .padding(end = 10.dp, bottom = 8.dp)) { book() }
                            DesktopVerticalScrollbar(summaryScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                        }
                        Box(Modifier.fillMaxWidth().padding(top = 8.dp, end = 8.dp)) {
                            dock(Modifier.fillMaxWidth(), true)
                        }
                    }
                    sectionPane(Modifier.weight(1f).fillMaxHeight().background(informationTone.value,
                        RoundedCornerShape(16.dp)).padding(top = 8.dp), 12.dp) {}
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
                                HeroBookInformation(current, coverPainter, artworkBackdrop, informationTone, scene,
                                    locator = bookLocator, openContents = openContents,
                                    compact = compactHero, artworkHeadroom = artworkHeadroom, adultProfile = adultProfile,
                                    interactive = active,
                                    shortArtwork = shortArtwork,
                                    onPosterHeight = { posterHeightPx.intValue = it },
                                    onIntroduction = { fullIntroduction = true },
                                    onRatings = if (adultProfile) null else ({ fullRatings = true }),
                                    onAuthor = onAuthor?.let { action -> { name -> action(current, name) } },
                                    onTag = onTag?.let { action -> { tag -> action(current, tag) } },
                                    collapse = { header.collapsedFraction })
                            }
                        }
                    }
                    Column(
                        Modifier.weight(1f).fillMaxWidth().detailPaletteBackground(informationTone, drawPalette)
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
                        else sectionPane(pane.modifier, pane.bottomPadding, pane.onSearch)
                    }
                }
            }
            // Record the title's contrast veil with the scene so the controls see the same artwork.
            Box(toolbarWidth.height(toolbarClearance + 24.dp).align(Alignment.TopCenter).drawBehind {
                val reveal = when {
                    fixedDetail -> .48f
                    collapsedHero -> 1f
                    else -> ((header.collapsedFraction - .68f) / .32f).coerceIn(0f, 1f)
                }
                val end = size.height.coerceAtLeast(1f)
                val solidEnd = (toolbarClearance.toPx() / end).coerceIn(0f, .99f)
                val paper = informationTone.value
                drawRect(Brush.verticalGradient(
                    0f to paper.copy(alpha = reveal),
                    solidEnd to paper.copy(alpha = reveal),
                    1f to paper.copy(alpha = 0f),
                ))
            })
            // Measure after the foreground, paint before it and its toolbar.
            Box(
                Modifier.fillMaxWidth().zIndex(-1f)
                    .layout { measurable, constraints ->
                        val height = if (fixedDetail) constraints.maxHeight
                            else (naturalHeroHeight.intValue + seamHeight.roundToPx())
                                .coerceIn(constraints.minHeight, constraints.maxHeight)
                        val layer = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
                        layout(layer.width, layer.height) { layer.placeRelative(0, 0) }
                    }
                    .graphicsLayer { clip = true }
                    .mangaHazeSource(artworkBackdrop).detailPaletteBackground(atmosphereColor, drawPalette),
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
                    // Manga supplies one cover here, not a second landscape asset. The original
                    // appears once, fitted; the rest of the scene gets its colour, not a blown-up crop.
                    val fieldWidth = if (artworkStage) (artworkWidth + stageGutter * 2).toPx()
                        else viewportWidth.toPx()
                    val left = if (artworkStage) (size.width - desktopWidth.toPx()) / 2f
                        else (size.width - fieldWidth) / 2f
                    val focalX = left + fieldWidth * .45f
                    val paper = informationTone.value
                    val accent = if (opaqueInformation) paper else lerp(paper, coverColor, appearance.strength * .36f)
                    val field = Brush.radialGradient(
                        colors = listOf(accent, paper),
                        center = Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - focalX else focalX,
                            size.height * (if (artworkStage) .38f else .25f)),
                        radius = maxOf(1f, fieldWidth * (.52f + appearance.blur * .012f)),
                    )
                    onDrawBehind { drawRect(field) }
                }) else Box(Modifier.matchParentSize().drawWithCache {
                    // The sharp poster keeps the colour of its surroundings. The copy sits on paper.
                    val sceneWidth = if (desktopDetail) desktopWidth.toPx() else viewportWidth.toPx()
                    val bookWidth = if (desktopDetail) summaryWidth.toPx() else sceneWidth
                    val start = (size.width - sceneWidth) / 2f
                    fun absoluteX(fraction: Float): Float {
                        val x = start + bookWidth * fraction
                        return if (layoutDirection == LayoutDirection.Rtl) size.width - x else x
                    }
                    val paper = informationTone.value
                    val side = Brush.linearGradient(
                        0f to paper.copy(alpha = if (lightDetail) .14f else .23f),
                        .48f to paper.copy(alpha = if (lightDetail) .46f else .55f),
                        1f to paper.copy(alpha = if (lightDetail) .86f else .90f),
                        start = Offset(absoluteX(.15f), 0f), end = Offset(absoluteX(.59f), 0f),
                    )
                    val height = size.height.coerceAtLeast(1f)
                    val posterTop = if (desktopDetail) toolbarClearance + 20.dp
                        else artworkHeadroom + if (androidEditorial) 8.dp else 12.dp
                    val fadeEnd = if (posterHeightPx.intValue > 0)
                        (posterTop.toPx() + posterHeightPx.intValue).coerceIn(1f, height) else height
                    val foot = Brush.verticalGradient(
                        colors = listOf(paper.copy(alpha = .06f), paper),
                        startY = (fadeEnd - 80.dp.toPx()).coerceAtLeast(0f), endY = fadeEnd,
                    )
                    onDrawBehind {
                        if (opaqueInformation || bookWidth <= 0f) drawRect(paper) else {
                            drawRect(side)
                            val travel = if (desktopDetail) summaryScroll.value.toFloat() else -header.heightOffset
                            val shift = travel.coerceIn(0f, fadeEnd)
                            if (shift >= fadeEnd) drawRect(paper) else {
                                translate(top = -shift) { drawRect(foot) }
                                if (shift > 0f) drawRect(paper, topLeft = Offset(0f, size.height - shift),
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
                drawRect(informationTone.value, topLeft = Offset(0f, chapterTop),
                    size = Size(size.width, size.height - chapterTop))
            })
        }
        // Both overlays sample the artwork, poster and moving content; neither is part of its own source.
        if (!hideToolbar) Box(toolbarWidth.align(Alignment.TopCenter).sceneArrival(scene, 0, 6.dp)) {
            ArtworkToolbar(header, compact = fixedDetail || collapsedHero, fixedArtwork = fixedDetail,
                showInfoAction = artworkStage || desktopHeroHeight != null,
                manga = current, backdrop = readingBackdrop, favorite = isFavorite,
                coverFailed = coverFailed, active = active, coverLight = lightDetail,
                comments = activeSection == 1, commentCount = commentCount,
                onBack = onBack, onIntroduction = { fullIntroduction = true },
                onOpenRatings = if (ratingsInToolbar) ({ fullRatings = true }) else null,
                onOpenTracking = onOpenTracking?.takeUnless { adultProfile },
                onToggleFavorite = { changed ->
                    if (onFavoriteResult != null) onFavoriteResult(changed) else onToggleFavorite()
                },
                onRetryCover = { coverFailed = false; coverRetry++ })
        }
        if (!fixedDetail) Box(Modifier.fillMaxWidth().align(Alignment.BottomCenter)
            .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Bottom))
            .padding(horizontal = 16.dp, vertical = 8.dp), contentAlignment = Alignment.BottomStart) {
            dock(Modifier, false)
        }
    }
    }
    if (active && layoutSheet && readingLibrary != null) {
        BookReadingLayout(current, readingLibrary, readingBackdrop) { layoutSheet = false }
    }
    if (fullIntroduction) DetailIntroduction(current, cover = coverPainter, backdrop = readingBackdrop, adultProfile = adultProfile,
        readingOverview = {
            if (detail != null) CatalogReadingOverview(detail.chapters, chapterPositions, resume,
                enabled = active && !sourceLoading,
                onResume = { record ->
                    if (active && !sourceLoading && record.manga.id == current.id && fullIntroduction) {
                        fullIntroduction = false
                        onContinue(record)
                    }
                },
                onUnread = { chapter ->
                    if (active && !sourceLoading && fullIntroduction) {
                        fullIntroduction = false
                        onRead(chapter)
                    }
                })
        },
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
    batchChapterScope?.takeIf { active }?.let { scope ->
        val scoped = remember(chapters, scope) { chapterBatchRows(chapters, scope) }
        ChapterBatchDownloadSheet(current, scoped, downloaded, preparingSources, readingBackdrop,
            onSubmit = { targets, route ->
                if (active && batchChapterScope == scope) {
                    if (onBatchDownload != null) onBatchDownload(targets, route)
                    else targets.forEach { (chapter, variant) ->
                        if (chapter.variants.isEmpty()) onDownload(chapter, route) else onDownloadVariant(chapter, variant, route)
                    }
                }
            }, onDismiss = { batchChapterScope = null })
    }
    pendingDownload?.takeIf { active }?.let { pending ->
        key(current.id, pending.logicalId, pending.id) {
            ChapterDownloadSourceSheet(current, pending, downloaded, readingBackdrop,
                preparations = preparingSources,
                onSelect = { variant, route ->
                    if (active && pendingDownload == pending) {
                        if (pending.variants.isEmpty()) onDownload(pending, route)
                        else onDownloadVariant(pending, variant, route)
                    }
                },
                onDismiss = { if (pendingDownload == pending) { pendingDownload = null; pendingDownloadAnchor = null } },
                onSelectConfigured = onConfiguredDownload?.takeIf {
                    platformKind == PlatformKind.ANDROID || platformKind == PlatformKind.DESKTOP
                }?.let { submit ->
                    { variant, route, action, owner ->
                        if (active && pendingDownload == pending) submit(pending, variant, route, action, owner)
                    }
                },
                enhancementContent = if (adultProfile) dev.mangaflow.enhancement.EnhancementContent.ADULT_MANGA
                    else dev.mangaflow.enhancement.EnhancementContent.MANGA,
                anchor = pendingDownloadAnchor, repository = repository)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArtworkToolbar(
    header: TopAppBarState,
    compact: Boolean,
    fixedArtwork: Boolean,
    showInfoAction: Boolean,
    manga: Manga,
    backdrop: HazeState,
    favorite: Boolean,
    coverFailed: Boolean,
    active: Boolean,
    coverLight: Boolean,
    comments: Boolean,
    commentCount: String?,
    onBack: () -> Unit,
    onIntroduction: () -> Unit,
    onToggleFavorite: ((Boolean) -> Unit) -> Unit,
    onRetryCover: () -> Unit,
    onOpenRatings: (() -> Unit)? = null,
    onOpenTracking: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val titleInteraction = remember(manga.id) { MutableInteractionSource() }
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
    SystemBarAppearance(lightStatusBars, lightSurface, active)
    Row(Modifier.fillMaxWidth()
        .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Top))
        .heightIn(min = 56.dp).motionInputGate(active).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        ArtworkAction(Icons.AutoMirrored.Outlined.ArrowBack, "返回", backdrop, glassAlpha, tint, glassTone, onBack, enabled = active)
        if (showInfoAction && !comments) {
            Spacer(Modifier.weight(1f))
            ArtworkAction(Icons.Outlined.Info, "完整作品资料", backdrop, glassAlpha, tint, glassTone, onIntroduction, enabled = active)
        } else Column(Modifier.weight(1f).heightIn(min = 48.dp).padding(horizontal = 8.dp).graphicsLayer { alpha = progress }
            .then(if (active && progress > .7f) Modifier else Modifier.clearAndSetSemantics { })
            .clickable(enabled = active && progress > .7f, role = Role.Button,
                interactionSource = titleInteraction, indication = null,
                onClickLabel = "查看作品信息", onClick = onIntroduction)
            .motionPress(titleInteraction, enabled = active && progress > .7f, pressedScale = .985f),
            verticalArrangement = Arrangement.Center) {
            // The small toolbar title crosses into its Comments identity instead
            // of swapping two different text baselines on the first tap frame.
            MotionSwap(comments, Modifier.fillMaxWidth().heightIn(min = 38.dp), scaleContent = false) { showComments ->
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.Center) {
                    if (showComments) Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("评论", color = DetailForeground, fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold)
                        commentCount?.let { Text(it, color = DetailSecondary, fontSize = 11.sp) }
                    }
                    Text(manga.title, fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE),
                        color = if (showComments) DetailSecondary else DetailForeground,
                        fontSize = if (showComments) 11.sp else 15.sp,
                        lineHeight = if (showComments) 15.sp else 20.sp,
                        fontWeight = FontWeight.Medium, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        if (coverFailed) ArtworkAction(Icons.Outlined.Refresh, "重新加载封面", backdrop, glassAlpha, tint, glassTone,
            onRetryCover, enabled = active)
        onOpenRatings?.let { open ->
            ArtworkAction(Icons.Outlined.StarOutline, "各站评分", backdrop, glassAlpha, tint, glassTone, open, enabled = active)
        }
        onOpenTracking?.let { open ->
            ArtworkAction(Icons.Outlined.CloudSync, "漫画账号进度", backdrop, glassAlpha, tint, glassTone, open, enabled = active)
        }
        key(manga.sourceId, manga.id) {
            ArtworkFavoriteAction(favorite, active, backdrop, glassAlpha, tint, glassTone, onToggleFavorite)
        }
    }
}

@Composable
private fun ArtworkAction(icon: ImageVector, description: String, backdrop: HazeState, glassAlpha: Float,
    tint: Color, glassTone: Color, onClick: () -> Unit, enabled: Boolean = true,
    glyph: (@Composable () -> Unit)? = null) {
    val interaction = remember { MutableInteractionSource() }
    Box(Modifier.size(48.dp)
        .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
        .motionPress(interaction, enabled = enabled, pressedScale = .965f), contentAlignment = Alignment.Center) {
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            if (glassAlpha > 0f) LiquidGlassSurface(backdrop,
                Modifier.matchParentSize().graphicsLayer {
                    alpha = glassAlpha
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }, cornerRadius = 20.dp, elevation = 0.dp, role = GlassSurfaceRole.ARTWORK,
                interactionSource = interaction, preferSource = true, surfaceColor = glassTone, contentColor = tint,
                softCard = false) {}
            if (glyph != null) glyph()
            else MotionSwap(icon, Modifier.size(21.dp)) { shown ->
                Icon(shown, description, tint = tint, modifier = Modifier.size(21.dp))
            }
        }
        DesktopIconTooltip(description, interaction, enabled = enabled)
    }
}

private data class BookmarkChange(val sequence: Int, val saved: Boolean, val start: Float)

@Composable
private fun ArtworkFavoriteAction(saved: Boolean, active: Boolean, backdrop: HazeState, glassAlpha: Float,
    tint: Color, glassTone: Color, toggle: ((Boolean) -> Unit) -> Unit) {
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
        label, backdrop, glassAlpha, tint, glassTone, enabled = active, onClick = {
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
        ArtworkBookmark(saved, label, tint, ink) {
            val p = phase.value
            if (acknowledge) 4f * p * (1f - p) * (if (saved) 1f else -1f) else 0f
        }
    }
}

@Composable
private fun ArtworkBookmark(saved: Boolean, label: String, tint: Color, fill: () -> Float, travel: () -> Float) {
    Box(Modifier.size(21.dp).graphicsLayer { translationY = 2.dp.toPx() * travel() }.clearAndSetSemantics {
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

// Remember the draw node by its colour state, not its current animation value.
@Composable
private fun Modifier.detailPaletteBackground(color: State<Color>, drawOnly: Boolean): Modifier =
    if (drawOnly) then(remember(color) { Modifier.drawBehind { drawRect(color.value) } }) else background(color.value)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeroBookInformation(
    manga: Manga,
    cover: Painter,
    backdrop: HazeState,
    informationTone: State<Color>,
    scene: State<Float>?,
    compact: Boolean,
    artworkHeadroom: Dp,
    onPosterHeight: (Int) -> Unit,
    onIntroduction: () -> Unit,
    onRatings: (() -> Unit)?,
    onAuthor: ((String) -> Unit)?,
    onTag: ((String) -> Unit)?,
    collapse: () -> Float,
    modifier: Modifier = Modifier,
    adultProfile: Boolean = false,
    interactive: Boolean = true,
    shortArtwork: Boolean = false,
    desktopSummary: Boolean = false,
    desktopHeroHeight: Dp? = null,
    artworkStageHeight: Dp? = null,
    locator: BookLocator?,
    openContents: () -> Unit,
    desktopReadAction: @Composable () -> Unit = {},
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
    // The shared poster has its own geometry and the title already follows that flight.
    val directEntry = scene.takeIf { copyArrival == null }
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
    if (desktopSummary) {
        DesktopBookSummary(manga, cover, posterAspect, informationTone, adultProfile, onPosterHeight,
            onIntroduction, onRatings, onAuthor, onTag, desktopHeroHeight, artworkStageHeight, desktopReadAction,
            interactive = interactive, scene = scene, copyArrival = copyArrival,
            locator = locator, openContents = openContents)
        return
    }
    val ink = DetailForeground
    val titleInteraction = remember(manga.id) { MutableInteractionSource() }
    val titleDirection = if (LocalLayoutDirection.current == LayoutDirection.Ltr) -1f else 1f
    val editorial = platformKind == PlatformKind.ANDROID && !adultProfile
    val phone = platformKind == PlatformKind.ANDROID && LocalMangaWindow.current.width < 600.dp
    val titleStyle = when {
        compact || phone && density.fontScale > 1.15f -> browseTitleStyle(23.sp, 30.sp)
        phone -> browseTitleStyle(26.sp, 33.sp, FontWeight.Bold)
        else -> browseTitleStyle(27.sp, 34.sp)
    }
    val contentGap = if (compact || phone) 14.dp else 18.dp
    val headerGap = if (editorial) 8.dp else 12.dp
    BoxWithConstraints(modifier.fillMaxWidth().wrapContentHeight(unbounded = true)
        .padding(horizontal = 20.dp).padding(top = headerGap + artworkHeadroom, bottom = if (editorial) 6.dp else 2.dp)
        .then(if (infoVisible) Modifier else Modifier.clearAndSetSemantics { })) {
        val contentWidth = maxWidth
        val posterShare = when {
            density.fontScale >= 1.4f -> .34f
            editorial -> .40f
            else -> .38f
        }
        val posterLimit = if (phone) {
            // A tall artwork or a wide phone should still leave room to choose a chapter.
            val maxHeight = (LocalMangaWindow.current.height * .255f).coerceIn(136.dp, 232.dp)
            (maxHeight * posterAspect).coerceIn(56.dp, 164.dp)
        } else if (editorial) 260.dp else 224.dp
        val posterWidth = if (shortArtwork) 76.dp else
            minOf(contentWidth * posterShare, posterLimit, (contentWidth - 136.dp).coerceAtLeast(72.dp))
        val infoWidth = with(density) {
            (contentWidth.roundToPx() - posterWidth.roundToPx() - contentGap.roundToPx()).coerceAtLeast(1).toDp()
        }
        val stacked = if (shortArtwork) false else if (phone) infoWidth < 112.dp * density.fontScale.coerceIn(1f, 1.5f)
        else remember(manga.title, titleStyle, infoWidth, density) {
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
                Box(Modifier.width(posterWidth).onSizeChanged { onPosterHeight(it.height) }
                    .sceneArrival(directEntry, 0, 8.dp).mangaSharedCover(manga.id)) {
                    LiquidGlassSurface(backdrop, Modifier.fillMaxWidth(), cornerRadius = 12.dp,
                        role = GlassSurfaceRole.ARTWORK, elevation = 0.dp, softCard = false) {
                        Box(Modifier.fillMaxWidth().padding(1.dp), contentAlignment = Alignment.Center) {
                            Icon(Icons.AutoMirrored.Outlined.MenuBook, null,
                                tint = ink.copy(alpha = .16f), modifier = Modifier.size(36.dp))
                            // Bound the frame even for unusually tall covers. Fit retains the full work.
                            val heightLimit = if (phone) (LocalMangaWindow.current.height * .27f).coerceIn(136.dp, 240.dp)
                                else 386.dp
                            Box(Modifier.fillMaxWidth()
                                .then(if (shortArtwork) Modifier.height(92.dp)
                                    else Modifier.height(((posterWidth - 2.dp) / posterAspect).coerceIn(40.dp, heightLimit)))
                                .clip(RoundedCornerShape(11.dp))) {
                                if (manga.coverUrl.isNotBlank())
                                    Image(cover, contentDescription = null, contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize())
                            }
                        }
                    }
                }
                Column(Modifier.width(if (stacked) contentWidth else infoWidth).align(Alignment.CenterVertically)
                    .then(if (copyArrival == null) Modifier.sceneArrival(directEntry, 1) else Modifier.graphicsLayer {
                        val remaining = 1f - copyArrival.value
                        alpha = 1f - .32f * remaining
                        translationY = if (stacked) 6.dp.toPx() * remaining else 0f
                        translationX = if (stacked) 0f else titleDirection * 8.dp.toPx() * remaining
                    }),
                    verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    if (adultProfile) MangaBrowseSource(manga, foreground = ink.copy(alpha = .75f))
                    Text(manga.title, color = ink, style = titleStyle,
                        maxLines = when { shortArtwork -> 2; phone -> 3; else -> Int.MAX_VALUE },
                        overflow = if (shortArtwork || phone) TextOverflow.Ellipsis else TextOverflow.Clip,
                        modifier = Modifier.fillMaxWidth().semantics { heading() }.clickable(enabled = infoVisible,
                            interactionSource = titleInteraction, indication = null,
                            role = Role.Button, onClickLabel = "查看完整作品信息", onClick = onIntroduction)
                            .motionPress(titleInteraction, enabled = infoVisible, pressedScale = .985f))
                    val showAuthors = !shortArtwork && manga.authors.any(String::isNotBlank)
                    if (showAuthors) AuthorNames(manga.authors, ink, enabled = infoVisible, onAuthor = onAuthor)
                    BookPublication(manga, ink, shortArtwork, informationTone = informationTone)
                    if (!shortArtwork && locator != null) ChapterLocator(locator, ink, infoVisible, openContents)
                }
            }
            if (!shortArtwork) {
                HeroSynopsis(manga, ink, infoVisible, onIntroduction, lines = if (phone && compact) 1 else 2,
                    modifier = Modifier.sceneArrival(scene, 2))
                Column(Modifier.fillMaxWidth().sceneArrival(scene, 3, 10.dp)) {
                    DetailTags(manga, includeState = false, enabled = infoVisible, onTag = onTag,
                        largeTouchTarget = adultProfile || phone,
                        maximumVisible = if (editorial) 4 else if (adultProfile) 6 else Int.MAX_VALUE,
                        onMore = if (adultProfile || editorial) onIntroduction else null)
                    if (onRatings != null) DetailRatingStrip(manga, ink.copy(alpha = .86f), enabled = infoVisible,
                        compact = true, onExpand = onRatings)
                    else if (!adultProfile) MangaBrowseSource(manga, Modifier.padding(top = 6.dp), foreground = ink.copy(alpha = .80f))
                }
            }
        }
    }
}

/** Use the reader's own adjacency, never visual order or the subset of downloaded chapters. */
@Composable
private fun rememberNextUnreadChapter(
    chapters: List<Chapter>, completedId: String, positions: Map<String, ReadingProgress>,
): Chapter? {
    val candidate = remember(chapters, completedId) { mutableStateOf<Chapter?>(null) }
    LaunchedEffect(candidate) {
        candidate.value = withContext(Dispatchers.Default) {
            val current = chapters.singleOrNull { it.id == completedId } ?: return@withContext null
            val sequence = ChapterSemantics.readingSequence(chapters, current, catalogComplete = true)
            val index = sequence.indexOfFirst { it.id == current.id }
            if (index < 0) return@withContext null
            sequence.getOrNull(index + 1)?.takeIf { next ->
                next.id.isNotBlank() && next.id != completedId && next.title.isNotBlank() &&
                    next.sourceId == current.sourceId && next.sourceMangaId == current.sourceMangaId &&
                    (next.logicalId.isBlank() || next.logicalId != current.logicalId) &&
                    chapters.count { it.id == next.id } == 1
            }
        }
    }
    return candidate.value?.takeIf { next ->
        next.id !in positions && next.variants.none { it.storageId in positions }
    }
}

private data class BookLocator(val count: Int, val resume: Boolean, val fraction: Float?, val percent: Int?)

@Composable
private fun ChapterLocator(info: BookLocator, ink: Color, enabled: Boolean, jump: () -> Unit) {
    val action = if (info.resume) "定位续读" else "查看目录"
    val interaction = remember { MutableInteractionSource() }
    val contrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val progress = animateFloatAsState(info.fraction ?: 0f,
        if (LocalMotionEnabled.current) tween(MangaMotion.Content, easing = MangaMotion.EnterEasing) else snap(),
        label = "detail-location")
    Row(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp))
        .background(ink.copy(alpha = if (contrast) .14f else .07f))
        .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button,
            onClickLabel = action, onClick = jump)
        .motionPress(interaction, enabled = enabled, pressedScale = .975f)
        .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (info.fraction != null) {
            androidx.compose.foundation.Canvas(Modifier.size(22.dp)) {
                val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx(),
                    cap = androidx.compose.ui.graphics.StrokeCap.Round)
                drawArc(ink.copy(alpha = .20f), -90f, 360f, false, style = stroke)
                drawArc(ink, -90f, progress.value.coerceIn(0f, 1f) * 360f, false, style = stroke)
            }
        }
        Column(Modifier.weight(1f, fill = false)) {
            Text(action, style = MaterialTheme.typography.labelLarge, color = ink)
            val page = info.percent?.let { " · 本章 $it%" }.orEmpty()
            Text(mangaNumberText("目录 ${info.count} 章$page"), color = ink.copy(alpha = if (contrast) 1f else .78f),
                style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Outlined.ChevronRight, null, tint = ink, modifier = Modifier.size(16.dp))
    }
}

/** Publication and catalogue progress have different owners. Keep them visually separate. */
@Composable
private fun BookPublication(manga: Manga, ink: Color, compact: Boolean = false, modifier: Modifier = Modifier,
    informationTone: State<Color>? = null) {
    val status = manga.status.trim()
    val latest = manga.latestChapter.trim().takeUnless { it == status }.orEmpty()
    if (status.isEmpty() && latest.isEmpty()) return
    val line = listOfNotNull(status.takeIf(String::isNotEmpty),
        latest.takeIf(String::isNotEmpty)?.let { "更新至 $it" }).joinToString("  ·  ")
    val color = informationTone?.let { lerp(ink, it.value, .24f) } ?: ink
    Text(mangaNumberText(line), modifier, color = color, style = MaterialTheme.typography.bodySmall,
        lineHeight = 18.sp, maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun DesktopBookSummary(
    manga: Manga, cover: Painter, aspect: Float, paper: State<Color>, adultProfile: Boolean, onPosterHeight: (Int) -> Unit,
    onIntroduction: () -> Unit, onRatings: (() -> Unit)?, onAuthor: ((String) -> Unit)?, onTag: ((String) -> Unit)?,
    heroHeight: Dp?, artworkStageHeight: Dp?, readAction: @Composable () -> Unit, scene: State<Float>?,
    copyArrival: State<Float>?, interactive: Boolean,
    locator: BookLocator?, openContents: () -> Unit,
) {
    val directEntry = scene.takeIf { copyArrival == null }
    val window = LocalMangaWindow.current
    val colors = MaterialTheme.colorScheme
    val ink = DetailForeground
    val titleInteraction = remember(manga.id) { MutableInteractionSource() }
    val poster: @Composable (Modifier) -> Unit = { frame ->
        BoxWithConstraints(frame, contentAlignment = Alignment.Center) {
            val width = minOf(maxWidth, maxHeight * aspect)
            Box(Modifier.size(width, width / aspect).onSizeChanged { onPosterHeight(it.height) }
                .sceneArrival(directEntry, 0, 8.dp).mangaSharedCover(manga.id).mangaCoverCard(8.dp, shadowRadius = 7.dp)
                .background(colors.surfaceVariant), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(32.dp), tint = colors.onSurfaceVariant)
                if (manga.coverUrl.isNotBlank())
                    Image(cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            }
        }
    }
    val identity: @Composable () -> Unit = {
        if (adultProfile) MangaBrowseSource(manga, Modifier.sceneArrival(scene, 0, 6.dp), foreground = DetailSecondary)
        val titleArrival = if (copyArrival == null) Modifier.sceneArrival(directEntry, 1) else Modifier.graphicsLayer {
            val rest = 1f - copyArrival.value
            alpha = 1f - rest * .25f
            translationY = 6.dp.toPx() * rest
        }
        Text(manga.title, style = if (heroHeight != null || artworkStageHeight != null) browseTitleStyle(30.sp, 38.sp)
            else browseTitleStyle(25.sp, 32.sp), maxLines = 3, overflow = TextOverflow.Ellipsis,
            color = ink, modifier = titleArrival.semantics { heading() }.clickable(enabled = interactive, role = Role.Button,
                interactionSource = titleInteraction, indication = null, onClickLabel = "完整作品资料", onClick = onIntroduction)
                .motionPress(titleInteraction, enabled = interactive, pressedScale = .985f))
        if (manga.authors.any(String::isNotBlank)) AuthorNames(manga.authors, ink, enabled = interactive,
            modifier = Modifier.sceneArrival(scene, 1, 8.dp), onAuthor = onAuthor)
        BookPublication(manga, DetailSecondary, modifier = Modifier.sceneArrival(scene, 1, 8.dp))
        if (locator != null) ChapterLocator(locator, ink, interactive, openContents)
    }
    val details: @Composable () -> Unit = {
        HeroSynopsis(manga, ink, interactive, onIntroduction, lines = if (heroHeight != null || artworkStageHeight != null) 3 else 4,
            modifier = Modifier.sceneArrival(scene, 2))
        DetailTags(manga, Modifier.sceneArrival(scene, 3, 10.dp), includeState = false, enabled = interactive,
            onTag = onTag, maximumVisible = 5, largeTouchTarget = adultProfile, onMore = onIntroduction)
        if (onRatings != null) DetailRatingStrip(manga, ink, enabled = interactive, compact = true,
            modifier = Modifier.sceneArrival(scene, 3, 10.dp), onExpand = onRatings)
        else if (!adultProfile) MangaBrowseSource(manga, Modifier.sceneArrival(scene, 3, 10.dp), foreground = DetailSecondary)
    }
    if (artworkStageHeight != null) {
        // Reserve the same slot before and after the cover arrives. Reflow only for a
        // real change in available space, never for an image or rating callback.
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val posterWidth = minOf(maxWidth * .38f, artworkStageHeight * .78f)
            val parallel = maxWidth - posterWidth - 24.dp >= 275.dp * scale
            if (parallel) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    poster(Modifier.width(posterWidth).height(artworkStageHeight))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        identity()
                        Spacer(Modifier.height(2.dp))
                        details()
                    }
                }
            } else {
                val compactWidth = minOf(164.dp, maxWidth * .34f)
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        poster(Modifier.width(compactWidth).height(minOf(artworkStageHeight, compactWidth * 1.54f)))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) { identity() }
                    }
                    details()
                }
            }
        }
    } else if (heroHeight != null) {
        val color = paper.value
        Row(Modifier.fillMaxWidth().height(heroHeight).background(Brush.horizontalGradient(listOf(
            color.copy(alpha = .26f), color.copy(alpha = .94f), color)), RoundedCornerShape(16.dp))
            .padding(horizontal = 18.dp, vertical = 11.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            poster(Modifier.width(heroHeight * .71f).fillMaxHeight())
            Column(Modifier.weight(1.15f).fillMaxHeight()) {
                val identityScroll = rememberScrollState()
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    Column(Modifier.fillMaxSize().verticalScroll(identityScroll).padding(end = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) { identity() }
                    DesktopVerticalScrollbar(identityScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
                Spacer(Modifier.height(8.dp))
                readAction()
            }
            val detailScroll = rememberScrollState()
            Box(Modifier.weight(1f).fillMaxHeight()) {
                Column(Modifier.fillMaxSize().verticalScroll(detailScroll).padding(start = 3.dp, end = 13.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)) { details() }
                DesktopVerticalScrollbar(detailScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    } else {
        val height = if (window.shortHeight) 143.dp else (window.height * .25f).coerceIn(154.dp, 230.dp)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            poster(Modifier.fillMaxWidth().height(height))
            Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                identity()
                details()
            }
        }
    }
}

@Composable
private fun HeroSynopsis(manga: Manga, ink: Color, enabled: Boolean, onIntroduction: () -> Unit, lines: Int = 2,
    modifier: Modifier = Modifier) {
    val interaction = remember(manga.id) { MutableInteractionSource() }
    Row(modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(enabled = enabled, role = Role.Button,
        interactionSource = interaction, indication = null,
        onClickLabel = "展开简介与作品信息", onClick = onIntroduction)
        .motionPress(interaction, enabled = enabled, pressedScale = .985f).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(manga.description.ifBlank { "作品信息" }, fontFamily = mangaFontFamily(MangaFontScene.READING), color = ink.copy(alpha = .82f),
            fontSize = 14.sp, lineHeight = 22.sp, maxLines = lines, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f))
        Icon(Icons.Outlined.ChevronRight, null, tint = ink.copy(alpha = .55f), modifier = Modifier.size(16.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailTags(manga: Manga, modifier: Modifier = Modifier, onArtwork: Boolean = false,
    includeState: Boolean = true, enabled: Boolean = true, onTag: ((String) -> Unit)?,
    largeTouchTarget: Boolean = false, maximumVisible: Int = Int.MAX_VALUE, onMore: (() -> Unit)? = null,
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
        if (tags.size > maximumVisible && onMore != null) DetailTag("+${tags.size - maximumVisible}",
            maximumVisible, onArtwork, enabled, largeTouchTarget = largeTouchTarget, onClickLabel = "查看全部标签", onClick = onMore)
    }
    if (wrap) FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp)) { labels() }
    else Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = if (onArtwork) 0.dp else 3.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { labels() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailIntroduction(manga: Manga, cover: Painter, backdrop: HazeState, readingOverview: @Composable () -> Unit,
    onAuthor: ((String) -> Unit)?,
    onTag: ((String) -> Unit)?, onOriginal: (MangaTag) -> Unit, adultProfile: Boolean = false,
    ratingsAvailable: Boolean, onDismiss: (ratingsRequested: Boolean) -> Unit) {
    val desktop = platformKind == PlatformKind.DESKTOP
    val colors = MaterialTheme.colorScheme
    val aliases = remember(manga.title, manga.alternativeTitles) {
        manga.alternativeTitles.map(String::trim).filter { it.isNotEmpty() && it != manga.title.trim() }.distinct()
    }
    var ratingsRequested by remember(manga.sourceId, manga.id) { mutableStateOf(false) }
    val dismissIntroduction = { onDismiss(ratingsRequested) }
    MotionBottomSheet(onDismissRequest = dismissIntroduction, desktopWidth = 816.dp, backdrop = backdrop,
        containerColor = colors.surface, contentColor = colors.onSurface) { dismiss ->
        val scroll = rememberScrollState()
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max = if (desktop) 620.dp else 600.dp)) {
            val split = maxWidth >= 660.dp * scale
            val pinHeader = maxHeight >= 260.dp * scale
            val showCover = manga.coverUrl.isNotBlank() && maxWidth >= 300.dp * scale
            val header: @Composable () -> Unit = {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("作品资料", Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (ratingsAvailable) MotionTextButton(onClick = { ratingsRequested = true; dismiss() },
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        Icon(Icons.Outlined.StarOutline, null, Modifier.size(18.dp))
                        Text("各站评分", Modifier.padding(start = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    MotionIconButton(onClick = dismiss, modifier = Modifier.size(48.dp), tooltip = "关闭作品资料") {
                        Icon(Icons.Outlined.Close, "关闭作品资料", Modifier.size(20.dp))
                    }
                }
            }
            val identity: @Composable () -> Unit = {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (showCover) {
                        // Reuse the visible poster so this sheet never starts another image request.
                        val width = if (split) 96.dp else 72.dp
                        Image(cover, contentDescription = null, contentScale = ContentScale.Fit,
                            modifier = Modifier.size(width, width * 1.44f).mangaCoverCard(8.dp, shadowRadius = 4.dp)
                                .background(colors.surfaceContainerLow))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        MangaBrowseSource(manga, foreground = colors.onSurfaceVariant)
                        SelectionContainer {
                            Text(manga.title, Modifier.semantics { heading() },
                                style = if (split) browseTitleStyle(30.sp, 38.sp) else browseTitleStyle(23.sp, 30.sp))
                        }
                        BookPublication(manga, colors.onSurfaceVariant)
                    }
                }
                AuthorNames(manga.authors, colors.primary, onAuthor = onAuthor, spacious = !desktop)
            }
            val synopsis: @Composable () -> Unit = {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("简介", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall,
                        color = colors.primary)
                    SelectionContainer {
                        Text(manga.description.ifBlank { "来源暂无简介" }, fontFamily = mangaFontFamily(MangaFontScene.READING),
                            fontSize = 16.sp, lineHeight = 28.sp,
                            color = if (manga.description.isBlank()) colors.onSurfaceVariant else colors.onSurface)
                    }
                }
            }
            val metadata: @Composable () -> Unit = {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (aliases.isNotEmpty()) {
                        Text("其他书名", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall,
                            color = colors.primary)
                        SelectionContainer {
                            Text(aliases.joinToString("\n"), style = MaterialTheme.typography.bodyMedium, lineHeight = 22.sp)
                        }
                    }
                    DetailTags(manga, includeState = false, onTag = onTag, wrap = true, largeTouchTarget = !desktop)
                    DetailSourceMetadata(manga, onOriginal)
                    if (!adultProfile) MangaMetricBadges(manga, Modifier.fillMaxWidth(),
                        foreground = colors.onSurfaceVariant, plain = true)
                }
            }
            Column(Modifier.fillMaxWidth()) {
                if (pinHeader) header()
                Box(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Column(Modifier.fillMaxWidth().verticalScroll(scroll)) {
                        if (!pinHeader) header()
                        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = if (desktop) 28.dp else 20.dp,
                            top = 8.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) { identity() }
                            readingOverview()
                            if (split) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                                Box(Modifier.weight(1.55f)) { synopsis() }
                                Box(Modifier.weight(1f)) { metadata() }
                            } else {
                                synopsis()
                                metadata()
                            }
                        }
                    }
                    if (desktop) Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
                        DesktopVerticalScrollbar(scroll, Modifier.fillMaxHeight())
                    }
                }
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
    val touchHeight = if (largeTouchTarget) 48.dp else 32.dp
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
    modifier: Modifier = Modifier, onAuthor: ((String) -> Unit)?, spacious: Boolean = false) {
    if (authors.none(String::isNotBlank)) return
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        authors.filter(String::isNotBlank).distinct().forEach { name ->
            val interaction = remember(name) { MutableInteractionSource() }
            Text(name, color = color, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(6.dp))
                    .then(if (onAuthor != null) Modifier.clickable(enabled = enabled, role = Role.Button,
                        interactionSource = interaction, indication = null,
                        onClickLabel = "查看${name}的漫画") { onAuthor(name) }
                        .motionPress(interaction, enabled = enabled) else Modifier)
                    .padding(vertical = if (spacious && onAuthor != null) 14.dp else 4.dp))
        }
    }
}

/** One section row owns navigation and the actions relevant to the selected section. */
@Composable
private fun DetailSections(
    modifier: Modifier, selected: Int, chapterCount: Int, commentCount: String?, onSelect: (Int) -> Unit, active: Boolean,
    filterOpen: Boolean, filterChanged: Boolean, onToggleFilter: () -> Unit,
    downloadMode: Boolean, onToggleDownload: () -> Unit,
    sourceId: String, sourceName: String, sourceCount: Int, localImport: Boolean,
    sourceLoading: Boolean, sourcesChecking: Boolean, pendingSourceCount: Int,
    onManageSources: () -> Unit,
    commentsAvailable: Boolean,
    commentTab: PopupAnchor,
    sourceComments: Boolean = false,
) {
    val labels = if (commentsAvailable) listOf("章节", "评论") else listOf("章节")
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val mobile = platformKind == PlatformKind.ANDROID
    val countStyle = MaterialTheme.typography.labelSmall.copy(fontSize = if (mobile) 12.sp else 10.sp)
    BoxWithConstraints(modifier.fillMaxWidth().motionInputGate(active).padding(horizontal = 16.dp).padding(bottom = 2.dp)) {
        val availableWidth = maxWidth
        val scale = density.fontScale.coerceAtLeast(1f)
        val desktopLabels = platformKind == PlatformKind.DESKTOP && availableWidth >= 425.dp * scale
        val sourceLabel = when {
            localImport -> "本地导入"
            pendingSourceCount > 0 -> "待确认 $pendingSourceCount"
            sourceCount == 0 -> "来源"
            desktopLabels || mobile && availableWidth >= 294.dp * scale -> "来源 $sourceCount"
            else -> sourceCount.toString()
        }
        val sourceLabelWidth = with(density) {
            measurer.measure(sourceLabel, countStyle, maxLines = 1).size.width.toDp()
        }
        val comments = commentsAvailable && selected == 1
        val sourceWidth = (sourceLabelWidth + if (localImport) 29.dp else 46.dp).coerceAtLeast(48.dp)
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
            MotionTabs(if (comments) 1 else 0, labels, { index -> if (active) onSelect(index) },
                modifier = Modifier.width(tabWidth),
                foreground = DetailForeground, muted = DetailSecondary,
                track = Color.Transparent, indicator = DetailForeground.copy(alpha = .85f),
                compact = true, controlHeight = touchSize, fontSize = 13.sp,
                treatment = MotionTabTreatment.Underline,
                itemContent = { index, chosen, color ->
                    val count = if (index == 0) chapterCount.takeIf { it > 0 }?.toString() else commentCount
                    Row(Modifier.then(if (index == 1) commentTab.modifier else Modifier).semantics(mergeDescendants = true) {
                        contentDescription = listOfNotNull(labels[index], count).joinToString("，")
                    }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(labels[index], color = color, fontSize = 15.sp,
                            fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        count?.let { Text(it, Modifier.weight(1f, fill = false),
                            color = color.copy(alpha = .80f), style = mangaMetricValueStyle(12.sp, 16.sp),
                            maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                })
        }
        val tools: @Composable () -> Unit = {
            MotionSwap(comments, Modifier.width(actionsWidth).height(touchSize), scaleContent = false) { showingComments ->
                Row(Modifier.fillMaxWidth().motionInputGate(active && showingComments == comments),
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (!showingComments) {
                        if (localImport) Row(
                            Modifier.width(sourceWidth).height(touchSize).padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(17.dp), tint = DetailSecondary)
                            Text(sourceLabel, Modifier.weight(1f), color = DetailSecondary, style = countStyle,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        } else DetailSourceAction(
                            sourceId, sourceName, sourceCount, pendingSourceCount, sourceLabel,
                            sourceLoading, sourcesChecking, sourceWidth, touchSize, active, onManageSources)
                    }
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
                            enabled = active, hitSize = touchSize, onClick = action)
                    }
                }
            }
        }
        if (stack) {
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
    sourceLoading: Boolean, sourcesChecking: Boolean, width: Dp, height: Dp, active: Boolean, onClick: () -> Unit,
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
                "目录包含 ${sourceCount} 个来源".takeIf { sourceCount > 0 },
                "待确认 ${pendingSourceCount} 个来源".takeIf { pending },
                "正在准备来源".takeIf { sourceLoading },
                "正在检查来源".takeIf { sourcesChecking },
            ).joinToString("，")
        }.padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        BodySourceMark(sourceId, sourceName, Modifier.size(17.dp), muted = true)
        Text(label,
            Modifier.weight(1f), color = color, style = MaterialTheme.typography.labelSmall,
            fontSize = if (platformKind == PlatformKind.ANDROID) 12.sp else 10.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(Modifier.size(13.dp), contentAlignment = Alignment.Center) {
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
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier.size(hitSize)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                enabled = enabled, onClick = onClick)
            .motionPress(interaction, enabled = enabled, pressedScale = .94f)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) DetailForeground.copy(alpha = .10f) else Color.Transparent),
        contentAlignment = Alignment.Center,
    ) {
        MotionSwap(icon, Modifier.size(19.dp)) { currentIcon ->
            Icon(currentIcon, description,
                tint = if (!enabled) DetailMuted.copy(alpha = .3f) else if (selected) DetailForeground else DetailSecondary,
                modifier = Modifier.size(19.dp))
        }
        DesktopIconTooltip(description, interaction, enabled = enabled)
    }
}

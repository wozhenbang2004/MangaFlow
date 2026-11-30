package dev.mangaflow.ui

import androidx.compose.material.icons.outlined.ViewList
import dev.mangaflow.APP_DISPLAY_NAME
import dev.mangaflow.BrowseState
import dev.mangaflow.anime.ui.AnimeWorkspace
import dev.mangaflow.anime.AnimeLibraryStore
import dev.mangaflow.anime.ui.animeWatchLocation
import dev.mangaflow.anime.ui.animeArtwork
import dev.mangaflow.anime.ui.animePosterSourceId
import dev.mangaflow.experience.sourceNetwork
import dev.mangaflow.novel.novelCoverUrl
import dev.mangaflow.novel.novelRouteId
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.imagePlatformContext
import dev.mangaflow.storage.ReadingProgress
import coil3.request.ImageRequest
import dev.mangaflow.novel.homeResumeCheckpoints
import dev.mangaflow.novel.homeResumeKey
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.AutoStories
import dev.mangaflow.galgame.GalGameLibrary
import dev.mangaflow.galgame.GalgameWorkspace
import dev.mangaflow.galgame.galPlatformAvailable
import dev.mangaflow.anime.ui.AnimeWorkspaceDestination
import dev.mangaflow.novel.NovelWorkspace
import dev.mangaflow.novel.NovelSceneGround
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.SportsEsports

import dev.mangaflow.data.sources.SourceFeature
import dev.mangaflow.data.sources.BodySourceInfo
import dev.mangaflow.account.CopyShelfSyncState
import dev.chrisbanes.haze.HazeState

import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.union

import dev.mangaflow.data.chapterSourceMangaId
import dev.mangaflow.ui.platform.*

import kotlinx.coroutines.isActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import dev.mangaflow.ui.motion.BackHandler
import dev.mangaflow.ui.motion.MotionBackHandler
import dev.mangaflow.ui.motion.MotionBackState
import dev.mangaflow.ui.motion.LocalMotionBackState
import dev.mangaflow.ui.motion.motionBackPreview
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Leaderboard
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Check
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.mangaflow.data.SearchTarget
import dev.mangaflow.data.Manga
import dev.mangaflow.ui.motion.MotionBottomSheet
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DrawerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onSizeChanged
import dev.mangaflow.platform.LocalMangaContext as LocalContext
import dev.mangaflow.platform.*
import dev.mangaflow.platform.storage.applicationContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.mangaflow.experience.ExperiencePolicyStore
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.CancellationException
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.mangaflow.storage.WallpaperStore
import dev.mangaflow.DetailState
import dev.mangaflow.MangaViewModel
import dev.mangaflow.ReadingSession
import dev.mangaflow.data.DiscoveryMode
import dev.mangaflow.reader.ReaderScreen
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalDesktopKeyboardFocus
import dev.mangaflow.ui.motion.LocalMotionKeyboardFocus
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.HistoryActionIcon
import dev.mangaflow.ui.motion.MotionNavigationColumn
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.rememberKeyboardNavigation
import dev.mangaflow.ui.motion.rememberWindowHistoryBack
import dev.mangaflow.ui.motion.rememberFeelFeedback
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.update.UpdatePhase
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal enum class KayoHomeModule(val title: String, val icon: ImageVector) {
    MANGA("漫画", Icons.AutoMirrored.Outlined.MenuBook),
    ADULT("成人漫", Icons.Outlined.AutoStories),
    ANIME("番剧", Icons.Outlined.Tv),
    GALGAME("Galgame", Icons.Outlined.SportsEsports),
    NOVEL("轻小说", Icons.AutoMirrored.Outlined.Article),
}

internal data class KayoHomeItem(
    val key: String,
    val title: String,
    val artworkUrl: String?,
    val detail: String?,
    val actionLabel: String,
    val updatedAt: Long,
    val manga: Manga? = null,
    val module: KayoHomeModule,
    val targetId: String,
    val resumeChapterId: String? = null,
    val artworkSource: String? = null,
    val canResume: Boolean = true,
)

private data class KayoHomeSnapshot(
    val items: List<KayoHomeItem>,
    val recent: List<KayoHomeItem> = emptyList(),
    val recommendations: List<KayoHomeItem> = emptyList(),
    val loading: Boolean = false,
    val unavailable: Set<KayoHomeModule> = emptySet(),
)

@Composable
private fun kayoHomeRecords(
    context: PlatformContext,
    games: GalGameLibrary,
    model: MangaViewModel,
    mangaHistory: List<ReadingProgress>,
    mangaReady: Boolean,
    adultSources: Set<String>,
    recommendations: BrowseState,
    adultRecommendations: BrowseState,
): KayoHomeSnapshot {
    val animeLibrary = remember(context) { AnimeLibraryStore.get(context) }
    val novelServices = model.services.novels
    val animeState by animeLibrary.state.collectAsStateWithLifecycle()
    val novelState by novelServices.library.state.collectAsStateWithLifecycle()
    var mediaReady by remember(animeLibrary, novelServices, games) { mutableStateOf(false) }
    LaunchedEffect(animeLibrary, novelServices, games) {
        coroutineScope {
            launch { animeLibrary.awaitLoaded() }
            launch { novelServices.library.awaitLoaded() }
            launch { games.load() }
        }
        mediaReady = true
    }
    // A slow collection load must not hold back a usable checkpoint from another section.
    val readyHistory = if (mangaReady) mangaHistory else emptyList()
    val loadingHistory = !mediaReady || !mangaReady
    val gameItems = games.items
    val gameHistoryUnavailable = games.unreadable
    return remember(readyHistory, loadingHistory, adultSources, animeState, novelState, gameItems,
        gameHistoryUnavailable, recommendations, adultRecommendations) {
        val records = buildList {
            readyHistory.forEach { point ->
                val work = point.manga
                if (work.id.isBlank() || point.chapterId.isBlank() || point.pageIndex < 0 || point.updatedAt <= 0L)
                    return@forEach
                val module = if (work.sourceId in adultSources) KayoHomeModule.ADULT else KayoHomeModule.MANGA
                add(KayoHomeItem(
                    key = "${module.name}:${work.id}", title = work.title,
                    artworkUrl = work.coverUrl,
                    detail = listOf(point.chapterTitle, "第 ${point.pageIndex + 1} 页").filter(String::isNotBlank).joinToString(" · "),
                    actionLabel = "继续阅读", updatedAt = point.updatedAt, manga = work, module = module,
                    targetId = work.id, resumeChapterId = point.chapterId,
                ))
            }
            if (!animeState.readUnavailable) animeState.entries.values.forEach { entry ->
                val point = entry.resume ?: return@forEach
                val id = entry.subject.id
                val bound = animeState.progress[point.episodeId]
                val cleared = animeState.clearedHistoryAt[id] ?: -1L
                val dismissed = animeState.dismissedResume[id] ?: -1L
                val checkpoint = bound?.takeIf { it.subjectId == id } ?: animeState.legacyResumeOffsets[point.episodeId]
                val current = checkpoint ?: point.takeIf { it.subjectId == id && it.completed } ?: return@forEach
                if (id.isBlank() || current.updatedAt <= maxOf(cleared, 0L)) return@forEach
                val resumable = checkpoint != null && !checkpoint.completed && checkpoint.positionMs > 0L &&
                    checkpoint.updatedAt > dismissed
                add(KayoHomeItem(
                    key = "anime:$id", title = entry.subject.title, artworkUrl = entry.subject.coverUrl,
                    detail = animeWatchLocation(entry, current),
                    actionLabel = if (resumable) "继续观看" else "查看观看历史", updatedAt = current.updatedAt,
                    module = KayoHomeModule.ANIME, targetId = id, artworkSource = animePosterSourceId(entry.subject),
                    canResume = resumable,
                ))
            }
            novelServices.homeResumeCheckpoints(novelState).forEach { point ->
                val id = point.book.key.homeResumeKey()
                add(KayoHomeItem(
                    key = "novel:$id", title = point.book.title, artworkUrl = novelCoverUrl(point.book),
                    detail = point.chapter.title, actionLabel = "继续阅读", updatedAt = point.updatedAt,
                    module = KayoHomeModule.NOVEL, targetId = id, artworkSource = point.book.sourceId,
                ))
            }
            gameItems.orEmpty().filterNot { it.hidden }.forEach { game ->
                if (game.id.isBlank() || game.lastOpenedAt <= 0L) return@forEach
                add(KayoHomeItem(
                    key = "gal:${game.id}", title = game.title, artworkUrl = game.artwork ?: game.cover,
                    detail = "最近启动", actionLabel = "查看游戏", updatedAt = game.lastOpenedAt,
                    module = KayoHomeModule.GALGAME, targetId = game.id,
                ))
            }
        }.filter { it.title.isNotBlank() }
            .sortedWith(compareByDescending<KayoHomeItem> { it.updatedAt }.thenBy { it.key })
            .distinctBy(KayoHomeItem::key)
        val recentKeys = records.asSequence().map { it.key }.toHashSet()
        fun availableRecommendations(feed: BrowseState, module: KayoHomeModule): List<KayoHomeItem> {
            if (feed.mode != DiscoveryMode.RECOMMENDED || feed.isSearch) return emptyList()
            return feed.items.asSequence().filter { work ->
                work.title.isNotBlank() && work.id.isNotBlank() &&
                    (work.sourceId in adultSources) == (module == KayoHomeModule.ADULT) &&
                    "${module.name}:${work.id}" !in recentKeys
            }.distinctBy(Manga::id).take(3).map { work ->
                KayoHomeItem(key = "featured:${module.name}:${work.id}", title = work.title, artworkUrl = work.coverUrl,
                    detail = "${module.title}精选", actionLabel = "查看作品", updatedAt = 0L, manga = work,
                    module = module, targetId = work.id)
            }.toList()
        }
        val feeds = listOf(
            recommendations.updatedAt to availableRecommendations(recommendations, KayoHomeModule.MANGA),
            adultRecommendations.updatedAt to availableRecommendations(adultRecommendations, KayoHomeModule.ADULT),
        ).filter { it.second.isNotEmpty() }
            .sortedWith(compareByDescending<Pair<Long, List<KayoHomeItem>>> { it.first }
                .thenBy { it.second.first().title })
        // Each available catalogue contributes at the same rank before any moves to the next.
        val picks = (0 until (feeds.maxOfOrNull { it.second.size } ?: 0)).flatMap { rank ->
            feeds.mapNotNull { (_, feed) -> feed.getOrNull(rank) }
        }
        // An actual continuation goes first. Recently launched games remain available as
        // previews, with no promise about loading their external save. Completed/dismissed
        // anime stays visible in history without displacing a real reading/watch checkpoint.
        val continuations = records.filter { it.canResume && it.module != KayoHomeModule.GALGAME }
        val gamePreviews = records.filter { it.module == KayoHomeModule.GALGAME }
        val selected = (continuations + gamePreviews + picks).take(8)
        val unreadable = buildSet {
            if (animeState.readUnavailable) add(KayoHomeModule.ANIME)
            if (novelState.readUnavailable) add(KayoHomeModule.NOVEL)
            if (gameHistoryUnavailable) add(KayoHomeModule.GALGAME)
        }
        KayoHomeSnapshot(selected, records, picks, loading = loadingHistory || selected.isEmpty() && recommendations.loading,
            unavailable = unreadable)
    }
}

private val kayoHomeAvailable: Boolean
    get() = platformKind == PlatformKind.ANDROID || (platformKind == PlatformKind.DESKTOP && galPlatformAvailable)

private val KayoHomeModule.profile: ContentProfile
    get() = when (this) {
        KayoHomeModule.ADULT -> ContentProfile.RESTRICTED
        KayoHomeModule.ANIME -> ContentProfile.ANIME
        KayoHomeModule.GALGAME -> ContentProfile.GALGAME
        KayoHomeModule.MANGA, KayoHomeModule.NOVEL -> ContentProfile.ORDINARY
    }

private val KayoHomeModule.section: Section
    get() = when (this) {
        KayoHomeModule.MANGA, KayoHomeModule.ADULT -> Section.DISCOVER
        KayoHomeModule.ANIME -> Section.ANIME
        KayoHomeModule.GALGAME -> Section.GALGAME
        KayoHomeModule.NOVEL -> Section.NOVEL
    }

private enum class Section(val title: String, val icon: ImageVector) {
    HOME("首页", Icons.Outlined.Home),
    DISCOVER("漫画", Icons.Outlined.Explore), ANIME("番剧", Icons.Outlined.Tv),
    NOVEL("轻小说", KayoHomeModule.NOVEL.icon),
    GALGAME("Galgame 游戏库", Icons.Outlined.SportsEsports),
    BOARDS("漫画榜单", Icons.Outlined.Leaderboard), LIBRARY("书架", Icons.Outlined.Bookmarks),
    DOWNLOADS("下载", Icons.Outlined.FileDownload), ACCOUNT("账号", Icons.Outlined.AccountCircle),
    SETTINGS("设置", Icons.Outlined.Settings),
}
private data class RootPage(val profile: ContentProfile, val section: Section, val anime: AnimeWorkspaceDestination? = null) {
    val module: KayoHomeModule? get() = when (section) {
        Section.HOME, Section.SETTINGS -> null
        Section.ANIME -> KayoHomeModule.ANIME
        Section.NOVEL -> KayoHomeModule.NOVEL
        Section.GALGAME -> KayoHomeModule.GALGAME
        else -> if (profile == ContentProfile.RESTRICTED) KayoHomeModule.ADULT else KayoHomeModule.MANGA
    }

    fun encode() = listOf(profile.name, section.name, anime?.name.orEmpty()).joinToString("/")

    companion object {
        fun home(profile: ContentProfile) = if (kayoHomeAvailable) RootPage(ContentProfile.ORDINARY, Section.HOME)
            else RootPage(profile, profile.homeSection(), AnimeWorkspaceDestination.HOME.takeIf { profile == ContentProfile.ANIME })

        fun decode(value: String): RootPage? {
            val parts = value.split('/')
            if (parts.size != 3) return null
            val profile = ContentProfile.entries.firstOrNull { it.name == parts[0] } ?: return null
            val section = Section.entries.firstOrNull { it.name == parts[1] && it.availableIn(profile) } ?: return null
            val anime = if (section == Section.ANIME) AnimeWorkspaceDestination.entries.firstOrNull {
                it.name == parts[2] && it.desktopPage() == it
            } ?: return null else null
            return RootPage(profile, section, anime)
        }
    }
}

/** Only committed pages enter history. Each explicit module launch starts its own path at Home. */
private class RootSectionTrail(initial: RootPage) {
    private var pages by mutableStateOf(listOf(RootPage.home(initial.profile), initial).distinct())
    private var cursor by mutableIntStateOf(pages.lastIndex)
    private var requested: Int? = null

    fun target(step: Int): RootPage? = pages.getOrNull(cursor + step)

    fun request(step: Int): RootPage? {
        val destination = target(step) ?: return null
        requested = cursor + step
        return destination
    }

    fun start(page: RootPage) {
        pages = listOf(RootPage.home(page.profile), page).distinct()
        cursor = pages.lastIndex
        requested = null
    }

    fun arrive(page: RootPage, replaceAnimeTab: Boolean = false) {
        val current = pages[cursor]
        val replay = requested
        when {
            replay != null && pages.getOrNull(replay) == page -> cursor = replay
            page == current -> return
            page.section == Section.HOME -> start(page)
            replaceAnimeTab && current.section == Section.ANIME && page.section == Section.ANIME ->
                pages = pages.toMutableList().also { it[cursor] = page }
            else -> {
                val visited = pages.take(cursor + 1) + page
                pages = if (visited.size <= 32) visited else listOf(visited.first()) + visited.takeLast(31)
                cursor = pages.lastIndex
            }
        }
        requested = null
    }

    fun moduleAt(page: RootPage): KayoHomeModule? {
        if (page.section != Section.SETTINGS) return page.module
        val previous = pages.take(cursor + 1).lastOrNull { it.section != Section.SETTINGS }
        return previous?.takeIf { it.profile == page.profile }?.module ?: when (page.profile) {
            ContentProfile.ANIME -> KayoHomeModule.ANIME
            ContentProfile.GALGAME -> KayoHomeModule.GALGAME
            ContentProfile.RESTRICTED -> KayoHomeModule.ADULT
            ContentProfile.ORDINARY -> null
        }
    }

    fun cancelReplay() { requested = null }

    companion object {
        val saver = Saver<RootSectionTrail, ArrayList<String>>(
            save = { trail -> ArrayList(listOf(trail.cursor.toString()) + trail.pages.map { it.encode() }) },
            restore = { saved ->
                val position = saved.firstOrNull()?.toIntOrNull()
                val entries = saved.drop(1).mapNotNull { RootPage.decode(it) }
                if (position == null || position !in entries.indices || entries.size != saved.size - 1) null
                else RootSectionTrail(entries.first()).also { it.pages = entries; it.cursor = position }
            },
        )
    }
}

private val Section.usesCatalogueVeil: Boolean
    get() = this == Section.DISCOVER || this == Section.ANIME || this == Section.NOVEL || this == Section.LIBRARY || this == Section.BOARDS

private fun Section.availableIn(profile: ContentProfile): Boolean = when {
    this == Section.HOME -> kayoHomeAvailable && profile == ContentProfile.ORDINARY
    else -> when (profile) {
    ContentProfile.ANIME -> this == Section.ANIME || this == Section.SETTINGS
    ContentProfile.GALGAME -> galPlatformAvailable && (this == Section.GALGAME || this == Section.SETTINGS)
    ContentProfile.RESTRICTED -> this != Section.ANIME && this != Section.BOARDS && this != Section.GALGAME && this != Section.NOVEL
    ContentProfile.ORDINARY -> this != Section.ANIME && this != Section.GALGAME &&
        (this != Section.NOVEL || platformKind != PlatformKind.IOS)
    }
}

private fun ContentProfile.homeSection(): Section = when (this) {
    ContentProfile.ANIME -> Section.ANIME
    ContentProfile.GALGAME -> Section.GALGAME
    else -> Section.DISCOVER
}
private fun Section.navigationTitle(restricted: Boolean): String =
    when {
        this == Section.ACCOUNT && !restricted -> "拷贝账号"
        this == Section.DISCOVER && restricted -> "成人漫画"
        this == Section.LIBRARY && restricted -> "成人书架"
        else -> title
    }
private data class SidebarDestination(
    val section: Section,
    val anime: AnimeWorkspaceDestination? = null,
    val experience: Boolean = false,
    val module: KayoHomeModule? = null,
) {
    val icon: ImageVector get() = module?.icon ?: if (experience) Icons.Outlined.Tune else anime?.icon ?: section.icon
    fun title(profile: ContentProfile): String = module?.title ?: if (experience) "体验策略" else anime?.label
        ?: if (profile == ContentProfile.ANIME && section == Section.SETTINGS) "应用设置"
        else section.navigationTitle(profile == ContentProfile.RESTRICTED)
}

private data class KayoLandscapeRoutes(
    val modules: List<LandscapeRouteItem>,
    val actions: List<LandscapeRouteItem>,
    val cutoutUpper: LandscapeRouteItem,
    val cutoutLower: LandscapeRouteItem,
)

/** Each item owns a destination. A real cutout relocates two of these items without duplicating them. */
private fun kayoLandscapeRoutes(
    page: RootPage,
    owningModule: KayoHomeModule?,
    destinations: List<SidebarDestination>,
    useCutout: Boolean,
    openModule: (KayoHomeModule) -> Unit,
    openSection: (Section) -> Unit,
    openAnime: (AnimeWorkspaceDestination) -> Unit,
    openHistory: () -> Unit,
    openSearch: () -> Unit,
    goBack: () -> Unit,
): KayoLandscapeRoutes {
    fun route(section: Section): LandscapeRouteItem = LandscapeRouteItem(
        section.name, section.navigationTitle(page.profile == ContentProfile.RESTRICTED), section.icon,
        selected = section == page.section,
    ) { if (section != page.section) openSection(section) }
    val home = route(Section.HOME)
    val shelf = route(Section.LIBRARY)
    val back = LandscapeRouteItem("back", "返回", Icons.AutoMirrored.Outlined.ArrowBack, onClick = goBack)
    val recent = LandscapeRouteItem("recent", "最近阅读", Icons.Outlined.History, onClick = openHistory)
    val atHome = page.section == Section.HOME
    val upper = if (atHome) recent else home
    val lower = if (atHome) shelf else back
    val modules = buildList {
        if (!useCutout) add(home)
        KayoHomeModuleOrder.forEach { module ->
            add(LandscapeRouteItem("module-" + module.name, module.title, module.icon,
                selected = module == owningModule) {
                if (page.section != module.section || page.profile != module.profile ||
                    module == KayoHomeModule.ANIME && page.anime != AnimeWorkspaceDestination.HOME) openModule(module)
            })
        }
    }
    val actions = buildList {
        val manga = atHome || owningModule == null ||
            owningModule == KayoHomeModule.MANGA || owningModule == KayoHomeModule.ADULT
        if (!atHome && !useCutout) add(back)
        if (page.section != Section.DISCOVER && (manga || page.section == Section.SETTINGS)) {
            val scope = owningModule?.title ?: KayoHomeModule.MANGA.title
            add(LandscapeRouteItem("search", "搜索" + scope, Icons.Outlined.Search, onClick = openSearch))
            if (manga && (!atHome || !useCutout)) add(recent)
        }
        destinations.forEach { destination ->
            val section = destination.section
            val anime = destination.anime
            if (anime != null) {
                // The other anime destinations already have first-level tabs in the workspace.
                if (anime == AnimeWorkspaceDestination.SOURCES || anime == AnimeWorkspaceDestination.TRACKING) {
                    add(LandscapeRouteItem("anime-" + anime.name, anime.label, anime.icon) { openAnime(anime) })
                }
            } else if (section != Section.HOME && section != Section.DISCOVER && destination.module == null &&
                !destination.experience && !(atHome && useCutout && section == Section.LIBRARY)) {
                add(if (section == Section.LIBRARY) shelf else route(section))
            }
        }
    }
    return KayoLandscapeRoutes(modules, actions, upper, lower)
}

private data class KayoDockLayout(val placement: LandscapeDockPlacement, val desktopPane: Boolean, val expandLabels: Boolean)

@Composable
private fun kayoDockLayout(
    window: State<MangaWindowSize>, routes: KayoLandscapeRoutes, cutout: CutoutRailPlacement?, desktopMode: Int,
): KayoDockLayout {
    val safe = landscapeDockSafeInsets(cutout)
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val moduleCount = routes.modules.size
    val actionCount = routes.actions.size
    val layout by remember(window, density, direction, safe, cutout, moduleCount, actionCount, desktopMode) {
        derivedStateOf {
            val size = window.value
            val width = size.width - with(density) { (safe.getLeft(this, direction) + safe.getRight(this, direction)).toDp() }
            val height = size.height - with(density) { (safe.getTop(this) + safe.getBottom(this)).toDp() }
            val count = moduleCount + actionCount
            val desktop = platformKind == PlatformKind.DESKTOP
            // Choose the edge from the window, not the active section. The largest manga workspace
            // has seven utility targets; the camera pair relocates Home and Back out of the strip.
            val hasCamera = cutout != null
            val primarySlots = KayoHomeModuleOrder.size + if (hasCamera) 0 else 1
            val fullRowSlots = primarySlots + if (hasCamera) 6 else 7
            val top = height < 48.dp * primarySlots ||
                !desktop && height < 400.dp && width >= 48.dp * fullRowSlots + 12.dp
            val desktopPane = desktop && !top && height >= 48.dp * (count + 1) + 20.dp
            val expandLabels = desktopPane && size.canExpandDesktopNavigation() && desktopMode == 1
            val extent = when {
                top -> 48.dp
                desktopPane -> desktopKayoRoutePaneWidth(expandLabels, size.fontScale)
                else -> landscapeRouteDockWidth(moduleCount, actionCount, height)
            }
            KayoDockLayout(LandscapeDockPlacement(if (top) LandscapeDockAxis.Top else LandscapeDockAxis.Side,
                cutout?.onLeft ?: (direction == LayoutDirection.Ltr), extent), desktopPane, expandLabels)
        }
    }
    return layout
}

private data class AnimeSidebarGroup(val title: String, val destinations: List<SidebarDestination>)

private fun animeSidebarGroup(title: String, vararg destinations: AnimeWorkspaceDestination) =
    AnimeSidebarGroup(title, destinations.map { SidebarDestination(Section.ANIME, it) })

private val animeSidebarGroups = listOf(
    animeSidebarGroup("浏览", AnimeWorkspaceDestination.HOME, AnimeWorkspaceDestination.CALENDAR,
        AnimeWorkspaceDestination.DIRECTORY),
    animeSidebarGroup("我的番剧", AnimeWorkspaceDestination.LIBRARY, AnimeWorkspaceDestination.HISTORY,
        AnimeWorkspaceDestination.DOWNLOADS),
    animeSidebarGroup("管理", AnimeWorkspaceDestination.TRACKING),
)
private val animeSidebarHeadings = animeSidebarGroups.associate { it.destinations.first() to it.title }
private val mangaSidebarHeadings = mapOf(
    SidebarDestination(Section.DISCOVER) to "浏览",
    SidebarDestination(Section.LIBRARY) to "我的漫画",
)

/** These destinations are real pages. Downloads, account settings and sources in Anime are overlays. */
private fun AnimeWorkspaceDestination.desktopPage(): AnimeWorkspaceDestination? = when (this) {
    AnimeWorkspaceDestination.SEASON -> AnimeWorkspaceDestination.CALENDAR
    AnimeWorkspaceDestination.DOWNLOADS, AnimeWorkspaceDestination.TRACKING, AnimeWorkspaceDestination.SOURCES,
    AnimeWorkspaceDestination.GENRES -> null
    else -> this
}

// Saved/programmatic destinations can outlive their individual sidebar entries.
private fun AnimeWorkspaceDestination.sidebarEntry(): AnimeWorkspaceDestination? = when (this) {
    AnimeWorkspaceDestination.SEASON -> AnimeWorkspaceDestination.CALENDAR
    AnimeWorkspaceDestination.RANKING -> AnimeWorkspaceDestination.HOME
    AnimeWorkspaceDestination.GENRES, AnimeWorkspaceDestination.SOURCES -> null
    else -> this
}

private val SidebarDestination.isAppShortcut: Boolean
    get() = module == null && anime == null && !experience && (section == Section.HOME || section == Section.SETTINGS)

@Composable
private fun DrawerDestinationLink(
    destination: SidebarDestination, profile: ContentProfile, selected: Boolean, enabled: Boolean,
    modifier: Modifier, compact: Boolean = false, dense: Boolean = false, command: Boolean = false,
    tile: Boolean = false, iconOnly: Boolean = false,
    onSelect: (SidebarDestination) -> Unit,
) {
    val interactions = remember(destination) { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    val highContrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val selectedInk = if (highContrast) colors.onSurface else colors.primary
    val small = compact || dense || command || destination.module != null
    val fill = if (selected && (compact || dense) && (!command || iconOnly))
        selectedInk.copy(alpha = if (highContrast) .20f else .10f) else Color.Transparent
    val label = destination.title(profile)
    val activate = { onSelect(destination) }
    val action = if (command) {
        Modifier.clickable(interactionSource = interactions, indication = null, enabled = enabled,
            role = Role.Button, onClick = activate).then(if (selected) Modifier.semantics {
                stateDescription = if (destination.module != null) "当前分区" else "当前页面"
            } else Modifier)
    } else Modifier.selectable(selected = selected, enabled = enabled, role = Role.Tab,
        interactionSource = interactions, indication = null, onClick = activate)
    if (tile) {
        val caption = when {
            destination.module != null || destination.anime != null -> label
            destination.section == Section.BOARDS -> "榜单"
            destination.section == Section.LIBRARY -> "书架"
            else -> label
        }
        Box(modifier.heightIn(min = 54.dp).clip(RoundedCornerShape(10.dp)).then(action)
            .semantics { contentDescription = label }.motionPress(interactions, enabled = enabled, pressedScale = .96f)
            .padding(horizontal = 3.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
            Column(Modifier.clearAndSetSemantics { }, verticalArrangement = Arrangement.spacedBy(1.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(26.dp).then(if (selected) Modifier.background(
                    selectedInk.copy(alpha = if (highContrast) .24f else .12f), CircleShape) else Modifier),
                    contentAlignment = Alignment.Center) {
                    Icon(destination.icon, null, Modifier.size(18.dp),
                        tint = if (selected) selectedInk else colors.onSurface)
                }
                Text(caption, style = MaterialTheme.typography.labelMedium, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected || highContrast) colors.onSurface else colors.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        return
    }
    Row(modifier.heightIn(min = if (small) 48.dp else 50.dp).clip(RoundedCornerShape(if (small) 10.dp else 14.dp))
        .background(fill).then(action).motionPress(interactions, enabled = enabled, pressedScale = .985f)
        .then(if (iconOnly) Modifier.semantics { contentDescription = label } else Modifier)
        .padding(horizontal = if (compact || dense || command) 8.dp else 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (compact) Arrangement.Center else Arrangement.Start) {
        Icon(destination.icon, null, Modifier.size(if (command) 17.dp else if (small) 19.dp else 22.dp),
            tint = if (selected) selectedInk else if (highContrast) colors.onSurface else colors.onSurfaceVariant)
        if (!iconOnly) {
            Spacer(Modifier.width(if (command) 5.dp else if (small) 8.dp else 11.dp))
            Text(label, Modifier.weight(1f, fill = command && !compact),
                style = if (command) MaterialTheme.typography.labelMedium else if (small) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (command && !selected && !highContrast) colors.onSurfaceVariant else colors.onSurface,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (command && selected && !iconOnly) {
            Spacer(Modifier.width(4.dp))
            Icon(Icons.Outlined.Check, null, Modifier.size(15.dp), tint = selectedInk)
        }
    }
}

@Composable
private fun EdgeAnchoredNavigationDrawer(
    onLeft: Boolean?, modifier: Modifier, drawerState: DrawerState, gesturesEnabled: Boolean,
    scrimColor: Color, drawerContent: @Composable () -> Unit, content: @Composable () -> Unit,
) {
    val appDirection = LocalLayoutDirection.current
    val anchorDirection = when (onLeft) {
        true -> LayoutDirection.Ltr
        false -> LayoutDirection.Rtl
        null -> appDirection
    }
    // Material anchors its sheet at logical start. Only its positioning node follows the camera side.
    CompositionLocalProvider(LocalLayoutDirection provides anchorDirection) {
        ModalNavigationDrawer(drawerState = drawerState, modifier = modifier, gesturesEnabled = gesturesEnabled,
            scrimColor = scrimColor,
            drawerContent = { CompositionLocalProvider(LocalLayoutDirection provides appDirection, content = drawerContent) },
            content = { CompositionLocalProvider(LocalLayoutDirection provides appDirection, content = content) })
    }
}

@Composable
private fun LandscapeToolsPanel(
    tools: List<SidebarDestination>, modules: List<SidebarDestination>, profile: ContentProfile,
    selection: SidebarDestination, currentModule: SidebarDestination?, backdrop: HazeState,
    cutout: CutoutRailPlacement?, gutter: Dp, scroll: ScrollState, enabled: Boolean, onClose: () -> Unit,
    onSelect: (SidebarDestination) -> Unit, onPanelPlaced: (LayoutCoordinates) -> Unit,
    onActionPlaced: (SidebarDestination, Rect) -> Unit, onActionRemoved: (SidebarDestination) -> Unit,
) {
    val (shortcuts, commands) = remember(tools) { tools.partition { it.isAppShortcut } }
    val entries = remember(modules, commands) { modules + commands }
    val landing = selection.takeIf { it in entries || it in shortcuts }
        ?: currentModule?.takeIf { it in entries } ?: entries.firstOrNull() ?: shortcuts.firstOrNull()
    val landingFocus = remember { FocusRequester() }
    val keyboard = rememberKeyboardNavigation()
    var viewport by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var landingRow by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val colors = MaterialTheme.colorScheme
    val accessibility = LocalPlatformAccessibilityPreferences.current
    val density = LocalDensity.current
    val scale = density.fontScale.coerceAtLeast(1f)
    val direction = LocalLayoutDirection.current
    val onLeft = cutout?.onLeft ?: (direction == LayoutDirection.Ltr)
    val startSide = onLeft == (direction == LayoutDirection.Ltr)
    val safe = WindowInsets.safeDrawing
    val title = "导航"
    var insetTop by remember { mutableFloatStateOf(0f) }
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(safe.only(WindowInsetsSides.Top + WindowInsetsSides.Bottom))
        .padding(start = if (startSide) gutter else 0.dp, end = if (startSide) 0.dp else gutter)
        .onGloballyPositioned { insetTop = it.localToRoot(Offset.Zero).y }) {
        val paneHeight = if (maxHeight >= 240.dp && scale < 1.5f)
            minOf(maxHeight, maxOf(206.dp, maxHeight * .76f)) else maxHeight
        val pinHeader = paneHeight >= 174.dp + 36.dp * (scale - 1f)
        val pinFooter = paneHeight >= 112.dp
        LaunchedEffect(enabled, landing, viewport, landingRow, pinFooter) {
            val row = landingRow ?: return@LaunchedEffect
            if (!enabled) return@LaunchedEffect
            withFrameNanos { }
            if (!row.isAttached || scroll.isScrollInProgress) return@LaunchedEffect
            val port = viewport
            if (landing != null && (landing !in shortcuts || !pinFooter) && port?.isAttached == true) {
                val top = row.localToRoot(Offset.Zero).y - port.localToRoot(Offset.Zero).y
                val end = top + row.size.height - port.size.height
                val delta = when {
                    top < 0f || row.size.height >= port.size.height -> top
                    end > 0f -> end
                    else -> 0f
                }.roundToInt()
                if (delta != 0) scroll.scrollTo((scroll.value + delta).coerceIn(0, scroll.maxValue))
            }
            if (keyboard()) {
                runCatching { landingFocus.requestFocus() }
            }
        }
        val itemWidth = 62.dp + 36.dp * (scale - 1f)
        val columns = ((maxWidth - 12.dp) / itemWidth).toInt().coerceIn(1, 3)
        val iconFooter = (76.dp + 38.dp * (scale - 1f)) * shortcuts.size > maxWidth - 12.dp
        val anchorTop = cutout?.let { it.upper.center.y - insetTop.roundToInt() - with(density) { 24.dp.roundToPx() } } ?: 0
        val atTrigger = remember(anchorTop, onLeft) { Alignment { child, space, _ ->
            IntOffset(if (onLeft) 0 else space.width - child.width, anchorTop.coerceIn(0, (space.height - child.height).coerceAtLeast(0)))
        } }
        val header: @Composable () -> Unit = {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f).padding(start = 8.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                MotionIconButton(onClick = onClose, modifier = Modifier.size(48.dp), enabled = enabled, tooltip = "关闭菜单") {
                    Icon(Icons.Outlined.Close, "关闭菜单", Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                }
            }
        }
        val link: @Composable (SidebarDestination, Modifier, Boolean) -> Unit = { destination, position, footer ->
            key(destination) {
                DisposableEffect(destination) { onDispose { onActionRemoved(destination) } }
                DrawerDestinationLink(destination, profile,
                    selected = if (destination.module != null) destination == currentModule else destination == selection,
                    enabled = enabled, modifier = position
                        .then(if (destination == landing) Modifier.focusRequester(landingFocus) else Modifier)
                        .onGloballyPositioned {
                            if (destination == landing) landingRow = it
                            onActionPlaced(destination, it.boundsInRoot())
                        }, compact = footer, command = true, tile = !footer, iconOnly = footer && iconFooter,
                    onSelect = onSelect)
            }
        }
        val footer: @Composable () -> Unit = {
            if (shortcuts.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(horizontal = 7.dp), color = colors.outlineVariant.copy(
                    alpha = if (accessibility.increaseContrast) 1f else .45f))
                Row(Modifier.fillMaxWidth().focusGroup()) {
                    shortcuts.forEach { link(it, Modifier.weight(1f), true) }
                }
            }
        }
        LiquidGlassSurface(backdrop, Modifier.align(atTrigger).fillMaxWidth().heightIn(max = paneHeight)
            .onGloballyPositioned(onPanelPlaced).semantics { paneTitle = title },
            cornerRadius = 16.dp, role = GlassSurfaceRole.POPOVER, elevation = 6.dp, softCard = true, preferSource = true) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 3.dp)) {
                if (pinHeader) header()
                Column(Modifier.fillMaxWidth().weight(1f, fill = false)
                    .onGloballyPositioned { viewport = it }.verticalScroll(scroll)) {
                    if (!pinHeader) header()
                    Column(Modifier.fillMaxWidth().focusGroup().padding(bottom = 3.dp)) {
                        entries.chunked(columns).forEach { group ->
                            Row(Modifier.fillMaxWidth()) {
                                group.forEach { link(it, Modifier.weight(1f), false) }
                                repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                    if (!pinFooter) footer()
                }
                if (pinFooter) footer()
            }
        }
    }
}

/** A new reference owns the motion; cancellation cannot replay a stale destination. */
private class DrawerAction(val target: DrawerValue, val destination: Section? = null,
    val profile: ContentProfile? = null, val animeDestination: AnimeWorkspaceDestination? = null,
    val openExperience: Boolean = false, val startBranch: Boolean = false) {
    var rootCommitted by mutableStateOf(false)
    var pickedRow: SidebarDestination? = null
}

/** Observe before the native drawer takes the event, without intercepting drags. */
@Composable
private fun Modifier.drawerTapInput(
    targets: Map<SidebarDestination, Rect>,
    canSelect: () -> Boolean,
    catchAnimatingTap: () -> Boolean,
    onSelect: (SidebarDestination) -> Unit,
    catchScrimTap: () -> Boolean,
    outsideDrawer: (Offset) -> Boolean,
    onScrimTap: () -> Unit,
): Modifier {
    val latestCanSelect by rememberUpdatedState(canSelect)
    val latestCatchAnimatingTap by rememberUpdatedState(catchAnimatingTap)
    val latestOnSelect by rememberUpdatedState(onSelect)
    val latestCatchScrimTap by rememberUpdatedState(catchScrimTap)
    val latestOutsideDrawer by rememberUpdatedState(outsideDrawer)
    val latestOnScrimTap by rememberUpdatedState(onScrimTap)
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    return onGloballyPositioned { coordinates = it }.pointerInput(targets) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val touch = down.type == PointerType.Touch || down.type == PointerType.Stylus
            val primaryMouse = down.type == PointerType.Mouse && currentEvent.buttons.isPrimaryPressed
            if (down.isConsumed || (!touch && !primaryMouse)) return@awaitEachGesture
            val catchRow = touch && latestCanSelect() && latestCatchAnimatingTap()
            val catchScrim = latestCatchScrimTap()
            if (!catchRow && !catchScrim) return@awaitEachGesture
            val layout = coordinates?.takeIf { it.isAttached } ?: return@awaitEachGesture
            val origin = layout.localToRoot(down.position)
            val target = if (catchRow) targets.entries.firstOrNull { it.value.contains(origin) } else null
            val scrimTap = target == null && catchScrim && latestOutsideDrawer(origin)
            if (target == null && !scrimTap) return@awaitEachGesture
            val destination = target?.key
            val hitBounds = target?.value
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                val currentLayout = coordinates?.takeIf { it.isAttached } ?: break
                val point = currentLayout.localToRoot(change.position)
                val stillOnTarget = if (scrimTap) latestOutsideDrawer(point)
                    else latestCanSelect() && hitBounds?.contains(point) == true
                // Root coordinates keep drawer travel out of the actual finger displacement.
                // Never consume DOWN or MOVE: a real swipe still belongs to the native drawer.
                if (!stillOnTarget || event.changes.any {
                        it.id != down.id && (it.pressed || it.previousPressed)
                    } || (point - origin).getDistance() > viewConfiguration.touchSlop) break
                if (!change.pressed) {
                    // Consume only a genuine UP, not a synthetic CANCEL. The covered page
                    // and Material scrim must not handle this same completed tap.
                    if (change.changedToUp()) {
                        change.consume()
                        if (scrimTap) latestOnScrimTap() else destination?.let(latestOnSelect)
                    }
                    break
                }
            }
        }
    }
}

private sealed interface Frame {
    val key: String
    val profile: String
    data class Root(val section: Section, override val profile: String) : Frame {
        override val key = "root-$profile-${section.name}"
    }
    data object CopyExplore : Frame {
        override val key = "copy-explore"
        override val profile = "ordinary"
    }
    class Detail(private val snapshot: State<DetailState>, override val profile: String) : Frame {
        val state: DetailState get() = snapshot.value
        override val key = "detail-${snapshot.value.manga.id}"
    }
    data class Reader(val session: ReadingSession, override val profile: String) : Frame {
        override val key = "reader-${session.manga.id}-${session.collection?.key.orEmpty()}"
    }
}

private val Frame.depth: Int get() = when (this) {
    is Frame.Root -> 0
    Frame.CopyExplore -> 1
    is Frame.Detail -> 2
    is Frame.Reader -> 3
}

/** Only the new section body is mounted. Sidebar shortcuts, pointer clicks and Back/Forward
 * all arrive here through the committed destination, after the shell has chosen its owner. */
@Composable
private fun Modifier.desktopSectionArrival(profile: String, index: Int, available: Boolean): Modifier {
    if (platformKind != PlatformKind.DESKTOP || index < 0) return this
    val motion = LocalMotionEnabled.current
    var previous by remember(profile) { mutableIntStateOf(index) }
    val travel = remember(profile, index) {
        Animatable(if (motion && available) index.compareTo(previous).toFloat() else 0f)
    }
    SideEffect { previous = index }
    LaunchedEffect(travel, motion, available) {
        if (!motion || !available) travel.snapTo(0f)
        else if (travel.value != 0f) travel.animateTo(0f, tween(MangaMotion.Content, easing = MangaMotion.EnterEasing))
    }
    val moving by remember(travel) { derivedStateOf { travel.value != 0f } }
    return if (!motion || !available || !moving) this else graphicsLayer {
        val fraction = travel.value
        translationY = 10.dp.toPx() * fraction
        alpha = 1f - .18f * kotlin.math.abs(fraction)
    }
}

/** Keep the last drawn snapshot while its page is covered; resubscription receives current data. */
@Composable
private fun <T> StateFlow<T>.collectVisibleAsState(visible: Boolean): State<T> {
    val source = this
    val visibleFlow = remember(source, visible) { flow { if (visible) emitAll(source) } }
    return visibleFlow.collectAsStateWithLifecycle(initialValue = source.value)
}

@Composable
fun MangaFlowApp(openUpdatesRequest: Int, openDownloadsRequest: Int, onRequestNotifications: () -> Unit, model: MangaViewModel = rememberMangaViewModel()) {
    // The window publishes every resize step. Keep the app's subscriptions and route owners
    // in a separate restart scope, with exact sizes read only where a surface needs them.
    val window = rememberUpdatedState(LocalMangaWindow.current)
    MangaFlowContent(openUpdatesRequest, openDownloadsRequest, onRequestNotifications, model, window)
}

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MangaFlowContent(
    openUpdatesRequest: Int, openDownloadsRequest: Int, onRequestNotifications: () -> Unit,
    model: MangaViewModel, window: State<MangaWindowSize>,
) {
    val wallpaperContext = LocalContext.current.applicationContext
    val appVersion = remember(wallpaperContext) { platformVersion(wallpaperContext) }
    val experience = remember(wallpaperContext) { ExperiencePolicyStore.get(wallpaperContext) }
    val highRefreshPreference = remember(experience) {
        experience.state.map { it.preferHighRefresh && it.refreshHz == null }.distinctUntilChanged()
    }
    val preferHighRefresh by highRefreshPreference.collectAsStateWithLifecycle(
        initialValue = experience.state.value.let { it.preferHighRefresh && it.refreshHz == null },
    )
    val experienceLifecycle = LocalLifecycleOwner.current.lifecycle
    val desktopReadingSync = model.services.lanReadingSync.takeIf { platformKind == PlatformKind.DESKTOP }
    LaunchedEffect(experience, experienceLifecycle, desktopReadingSync) {
        experienceLifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val release = experience.startObserving()
            // Desktop dialogs take focus from the main window while both windows remain visible.
            desktopReadingSync?.setForeground(true)
            try { awaitCancellation() } finally {
                desktopReadingSync?.setForeground(false)
                release()
            }
        }
    }
    LaunchedEffect(experience, experienceLifecycle) {
        experienceLifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val release = experience.startForeground()
            try { awaitCancellation() } finally { release() }
        }
    }
    val wallpaperStore = remember(wallpaperContext) { WallpaperStore.get(wallpaperContext) }
    val wallpaperState = wallpaperStore.state.collectAsStateWithLifecycle()
    val hasWallpaper by remember(wallpaperState) {
        derivedStateOf { wallpaperState.value.let { it.mediaPath != null && it.strength > 0f } }
    }
    val metricState = remember(model) { MangaMetricState(model.metrics, model::retainMetrics, model::releaseMetrics) }
    val detail by model.detail.collectAsStateWithLifecycle()
    val authorWorks by model.authorWorks.collectAsStateWithLifecycle()
    val reading by model.reading.collectAsStateWithLifecycle()
    val sourceManagement by model.sourceManagement.collectAsStateWithLifecycle()
    val sourceOperation by model.chapterSourceOperation.collectAsStateWithLifecycle()
    val sourceStandbys by model.readerSourceStandbys.collectAsStateWithLifecycle()
    val standbyAvailability by model.readerSourceStandbyAvailability.collectAsStateWithLifecycle()
    val sourceSwitchUndoAvailable by model.readerSourceSwitchUndoAvailable.collectAsStateWithLifecycle()
    val nextChapterPreparation by model.nextChapterPreparation.collectAsStateWithLifecycle()
    val sourceResumeChoice by model.sourceResumeChoice.collectAsStateWithLifecycle()
    val sourceResumePolicy by model.sourceResumePolicy.collectAsStateWithLifecycle()
    val sourceCatalogErrors by model.repository.sourceErrors.collectAsStateWithLifecycle()
    val sourceDiscovery by model.repository.sourceDiscovery.collectAsStateWithLifecycle()
    val libraryOpening by model.libraryOpening.collectAsStateWithLifecycle()
    val refreshingDownloads by model.refreshingDownloads.collectAsStateWithLifecycle()
    val chapterPreparations by model.chapterPreparations.collectAsStateWithLifecycle()
    val account by model.account.collectAsStateWithLifecycle()
    val copyShelfSyncSnapshot = model.copyShelfSync.state.collectAsStateWithLifecycle()
    val copyShelfSync by copyShelfSyncSnapshot
    val copyShelfOwner by remember(copyShelfSyncSnapshot) { derivedStateOf { copyShelfSyncSnapshot.value.owner } }
    val siteSyncSnapshots = model.services.adultShelfSync.mapValues { (id, controller) ->
        androidx.compose.runtime.key(id) { controller.state.collectAsStateWithLifecycle() }
    }
    val copyShelfRemote by model.copyShelfRemote.collectAsStateWithLifecycle()
    val copyProgress by model.copyProgress.collectAsStateWithLifecycle()
    val adoptedResumeTargets by model.library.resumeTargets.collectAsStateWithLifecycle()
    var copySyncOpen by rememberSaveable { mutableStateOf(false) }
    var lanReadingSyncOpen by remember { mutableStateOf(false) }
    var mangaTrackingOpen by remember { mutableStateOf(false) }
    val mangaTrackingState by model.services.mangaTracking.state.collectAsStateWithLifecycle()
    val lanReadingSyncState by model.services.lanReadingSync.state.collectAsStateWithLifecycle()
    var shelfSyncSource by rememberSaveable { mutableStateOf<String?>(null) }
    var adultProgressOpen by remember { mutableStateOf(false) }
    var openWebDavSettings by remember { mutableStateOf(false) }
    var shelfSyncAfterLogin by remember { mutableStateOf<String?>(null) }
    var copySyncFocus by remember { mutableStateOf<String?>(null) }
    fun openCopyComparison(mangaId: String? = null) {
        copySyncFocus = mangaId
        copySyncOpen = true
        model.copyShelfSync.check()
    }
    LaunchedEffect(account.profile?.username) { copySyncOpen = false; copySyncFocus = null }
    val update by model.updates.state.collectAsStateWithLifecycle()
    var profileName by rememberSaveable { mutableStateOf(ContentProfile.ORDINARY.name) }
    val contentProfile = ContentProfile.entries.firstOrNull {
        it.name == profileName && (it != ContentProfile.GALGAME || galPlatformAvailable)
    } ?: ContentProfile.ORDINARY
    val galMode = contentProfile == ContentProfile.GALGAME
    val galContext = LocalContext.current
    val galLibrary = remember(galContext) { lazy { GalGameLibrary(galContext) } }
    var galSearchRequest by rememberSaveable { mutableIntStateOf(0) }
    val restrictedMode = contentProfile == ContentProfile.RESTRICTED
    val animeMode = contentProfile == ContentProfile.ANIME
    var copyExploreOpen by rememberSaveable { mutableStateOf(false) }
    var copyExploreReturnManga by remember { mutableStateOf<Manga?>(null) }
    val closeCopyExplore: () -> Unit = {
        val returnManga = copyExploreReturnManga
        copyExploreReturnManga = null
        copyExploreOpen = false
        if (returnManga != null) model.openManga(returnManga)
    }
    val backFromCopyExplore: () -> Unit = {
        if (model.copyExplore.state.value.topic != null) model.copyExplore.closeTopic()
        else closeCopyExplore()
    }
    LaunchedEffect(restrictedMode) { if (restrictedMode) model.starterSources.start() }
    var profileSourcesOpen by remember { mutableStateOf(false) }
    var sourceDetailsId by remember { mutableStateOf<String?>(null) }
    var sourceDetailsManga by remember { mutableStateOf<Manga?>(null) }
    var sourceDetailsLogin by remember { mutableStateOf(false) }
    var sourceLoginBrowseTarget by remember { mutableStateOf<String?>(null) }
    var profileAccountTarget by remember { mutableStateOf<String?>(null) }
    var profileSiteRequest by remember { mutableStateOf<String?>(null) }
    var profileAccountRevision by remember { mutableIntStateOf(0) }
    var sourceSettingsOpen by remember { mutableStateOf(false) }
    val profileKey = contentProfile.key
    val ordinarySection = rememberSaveable {
        mutableStateOf(if (kayoHomeAvailable) Section.HOME.name else Section.DISCOVER.name)
    }
    val restrictedSection = rememberSaveable { mutableStateOf(Section.DISCOVER.name) }
    val animeSection = rememberSaveable { mutableStateOf(Section.ANIME.name) }
    val galSection = rememberSaveable { mutableStateOf(Section.GALGAME.name) }
    var sectionName by when (contentProfile) {
        ContentProfile.ORDINARY -> ordinarySection
        ContentProfile.RESTRICTED -> restrictedSection
        ContentProfile.ANIME -> animeSection
        ContentProfile.GALGAME -> galSection
    }
    val section = Section.entries.firstOrNull {
        it.name == sectionName && it.availableIn(contentProfile)
    } ?: contentProfile.homeSection()
    var animeDestinationName by rememberSaveable { mutableStateOf(AnimeWorkspaceDestination.HOME.name) }
    val animeDestination = AnimeWorkspaceDestination.entries.firstOrNull { it.name == animeDestinationName }
        ?.sidebarEntry() ?: AnimeWorkspaceDestination.HOME
    var animeRequestedDestinationName by rememberSaveable { mutableStateOf(AnimeWorkspaceDestination.HOME.name) }
    val animeRequestedDestination = AnimeWorkspaceDestination.entries.firstOrNull { it.name == animeRequestedDestinationName }
        ?: AnimeWorkspaceDestination.HOME
    var animeNavigationRequest by rememberSaveable { mutableIntStateOf(0) }
    val rootPage = RootPage(contentProfile, section, if (section == Section.ANIME)
        AnimeWorkspaceDestination.entries.firstOrNull { it.name == animeDestinationName }?.desktopPage()
            ?: AnimeWorkspaceDestination.HOME else null)
    val rootTrail = rememberSaveable(saver = RootSectionTrail.saver) { RootSectionTrail(rootPage) }
    // Anime reports after its workspace has resolved the requested or restored destination.
    LaunchedEffect(contentProfile, section) {
        if (section != Section.ANIME) rootTrail.arrive(rootPage)
    }
    LaunchedEffect(restrictedMode, section) {
        if (restrictedMode && section == Section.LIBRARY && shelfSyncSource == null)
            model.services.adultShelfSync["jmcomic"]?.check()
        if (!restrictedMode) shelfSyncSource = null
    }
    LaunchedEffect(account.profile?.username, account.busy, reading == null, detail == null,
        restrictedMode, copySyncOpen, experienceLifecycle) {
        if (restrictedMode || account.profile == null || account.busy || reading != null || detail != null || copySyncOpen)
            return@LaunchedEffect
        experienceLifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val release = model.services.retainPassiveSync()
            try { awaitCancellation() } finally { release() }
        }
    }
    LaunchedEffect(account.profile?.username, account.busy, section, reading == null, detail == null, restrictedMode) {
        if (!restrictedMode && (section == Section.ACCOUNT || section == Section.LIBRARY) &&
            reading == null && detail == null && account.profile != null && !account.busy)
            model.refreshCopyShelfMetadata()
        else model.cancelCopyShelfMetadata()
    }
    LaunchedEffect(detail?.manga?.id, account.profile?.username, account.busy, reading == null, restrictedMode) {
        val work = detail?.manga
        if (!restrictedMode && work != null && reading == null && !account.busy) model.refreshCopyProgress(work)
        else model.clearCopyProgress()
    }
    LaunchedEffect(detail?.detail, adoptedResumeTargets) { model.reconcileCopyProgress() }
    LaunchedEffect(account.profile?.username, copyShelfOwner, section, restrictedMode) {
        if (!restrictedMode && section == Section.LIBRARY && account.profile != null &&
            copyShelfSync.owner == account.profile?.username && !copyShelfSync.favoritesReady &&
            !copyShelfSync.busy) model.copyShelfSync.checkInBackground()
    }
    val displayedAccount by remember(account, copyShelfSyncSnapshot) {
        derivedStateOf {
            val sync = copyShelfSyncSnapshot.value
            if (account.profile != null && sync.owner == account.profile?.username && sync.favoritesReady)
                account.copy(favorites = sync.cloudFavorites, favoritesHasMore = false,
                    favoritesLoading = sync.checking, favoritesRefreshing = sync.checking)
            else account
        }
    }
    val restrictedMetrics = remember(model) { MangaMetricState(model.metrics, { _ -> }, { _ -> }) }
    val displayedMetrics = if (restrictedMode) restrictedMetrics else metricState
    var drawerAction by remember { mutableStateOf<DrawerAction?>(null) }
    var homeRequest by remember { mutableStateOf<KayoHomeItem?>(null) }
    var homeReturnRequest by rememberSaveable { mutableIntStateOf(0) }
    fun goHome() {
        if (section != Section.HOME) homeReturnRequest++
        homeRequest = null
        if (animeMode) {
            model.services.anime.closePlayback()
            model.services.anime.closeDetail()
        }
        model.cancelLibraryReading()
        drawerAction = DrawerAction(DrawerValue.Closed, Section.HOME, ContentProfile.ORDINARY)
    }
    fun openHomeModule(module: KayoHomeModule, item: KayoHomeItem? = null, startBranch: Boolean = true) {
        if (item != null && item.module != module) return
        val animeHistory = module == KayoHomeModule.ANIME && item?.canResume == false
        homeRequest = item.takeUnless { animeHistory }
        copyExploreOpen = false
        copyExploreReturnManga = null
        model.cancelLibraryReading()
        drawerAction = DrawerAction(DrawerValue.Closed, module.section, module.profile,
            if (module != KayoHomeModule.ANIME) null
            else if (animeHistory) AnimeWorkspaceDestination.HISTORY else AnimeWorkspaceDestination.HOME,
            startBranch = startBranch)
    }
    var experienceOpen by remember { mutableStateOf(false) }
    var drawerRootTransition by remember { mutableStateOf<Section?>(null) }
    val rootOpacity = remember { Animatable(1f) }
    val rootHandoff by remember {
        derivedStateOf { drawerAction?.let { (it.destination != null || it.profile != null) && !it.rootCommitted } == true }
    }
    val changeSection: (Section) -> Unit = change@{ destination ->
        if (destination == Section.HOME) {
            goHome()
            return@change
        }
        homeRequest = null
        copyExploreOpen = false
        copyExploreReturnManga = null
        val animeTarget = if (animeMode) when (destination) {
            Section.DISCOVER -> AnimeWorkspaceDestination.HOME
            Section.DOWNLOADS -> AnimeWorkspaceDestination.DOWNLOADS
            else -> null
        } else null
        val target = if (animeTarget != null) Section.ANIME else destination
        val targetProfile = when {
            target == Section.ANIME -> ContentProfile.ANIME
            target == Section.GALGAME && galPlatformAvailable -> ContentProfile.GALGAME
            target.availableIn(contentProfile) -> contentProfile
            else -> ContentProfile.ORDINARY
        }
        if (section == Section.ANIME && target != Section.ANIME) model.services.anime.closePlayback()
        model.cancelLibraryReading()
        // Root pages share one shell, so every entry must use its interruptible handoff.
        drawerAction = DrawerAction(DrawerValue.Closed, target, targetProfile, animeTarget)
    }
    val navigateAnime: (AnimeWorkspaceDestination) -> Unit = { destination ->
        homeRequest = null
        copyExploreOpen = false
        copyExploreReturnManga = null
        model.cancelLibraryReading()
        model.closeReader()
        model.closeDetail()
        drawerAction = DrawerAction(DrawerValue.Closed, Section.ANIME, ContentProfile.ANIME, destination)
    }
    val openProfileAccount: (String?) -> Unit = { id ->
        profileAccountTarget = id
        changeSection(Section.ACCOUNT)
    }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val drawerScroll = rememberScrollState()
    val drawerBackdrop = rememberHazeState()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val savedState = rememberSaveableStateHolder()
    val ordinarySearch = rememberSaveable { mutableStateOf(false) }
    val restrictedSearch = rememberSaveable { mutableStateOf(false) }
    var searchExpanded by (if (restrictedMode) restrictedSearch else ordinarySearch)
    val retainAndroidSearch = platformKind == PlatformKind.ANDROID && !restrictedMode
    var androidSearchReturnedFromDetail by rememberSaveable { mutableStateOf(false) }
    var desktopNavigationMode by rememberSaveable { mutableIntStateOf(0) }
    var desktopSearchRequest by remember { mutableIntStateOf(0) }
    // A root search field is recreated after details; consumed requests belong to the app.
    var desktopSearchAppliedRequest by remember { mutableIntStateOf(0) }
    var desktopFindRequest by remember { mutableIntStateOf(0) }
    var desktopFindOwner by remember { mutableStateOf<String?>(null) }
    fun finishDesktopFind(owner: String, request: Int) {
        if (desktopFindOwner == owner && desktopFindRequest == request) desktopFindOwner = null
    }
    var animeSearchRequest by rememberSaveable { mutableIntStateOf(0) }
    var animeBrowseRequest by rememberSaveable { mutableIntStateOf(0) }
    var animeBackRequest by rememberSaveable { mutableIntStateOf(0) }
    var animeImmersive by remember { mutableStateOf(false) }
    var animeNestedBack by remember(section, contentProfile) { mutableStateOf(false) }
    var novelNestedBack by remember(section, contentProfile) { mutableStateOf(false) }
    var galNestedBack by remember(section, contentProfile) { mutableStateOf(false) }
    var novelBackRequest by remember { mutableIntStateOf(0) }
    var novelSearchRequest by remember { mutableIntStateOf(0) }
    var novelFindRequest by remember { mutableIntStateOf(0) }
    var novelFindAvailable by remember(section, contentProfile) { mutableStateOf(false) }
    var tagSearchVisible by rememberSaveable { mutableStateOf(false) }
    var recentReadingOpen by rememberSaveable { mutableStateOf(false) }
    val ordinaryBrowse = remember(model) { StandardBrowseActions(model) }
    val scopedBrowseSaver = remember(model, scope) {
        Saver<ScopedBrowseController, ArrayList<String>>(
            save = { ArrayList(it.savedSelection()) },
            restore = { saved ->
                ScopedBrowseController(model.repository, scope).apply { restoreSelection(saved) }
            },
        )
    }
    val scopedBrowse = rememberSaveable(saver = scopedBrowseSaver) {
        ScopedBrowseController(model.repository, scope)
    }
    val browseActions: BrowseUiActions = if (restrictedMode) scopedBrowse else ordinaryBrowse
    val openScopedTagSearch: (String) -> Unit = { tag ->
        if (restrictedMode) {
            scopedBrowse.openSearch(SearchTarget.TAG, tags = listOf(dev.mangaflow.data.MangaTag(
                tag, "label:" + dev.mangaflow.data.normalizedBodySourceTitle(tag))))
            searchExpanded = true
        }
    }
    val browse by androidx.compose.runtime.key(profileKey) {
        // Switching flows must install the new profile's initial state before drawing it.
        browseActions.state.collectVisibleAsState(
            reading == null && detail == null || tagSearchVisible ||
                searchExpanded && platformKind != PlatformKind.DESKTOP)
    }
    val copyGroupSearch = !restrictedMode && browse.searchTarget == SearchTarget.TRANSLATION_GROUP
    val copyGroupTerms by model.recentCopyGroupTerms.collectVisibleAsState(copyGroupSearch && searchExpanded)
    val copyGroupEnabled = copyGroupSearch && "copy" in model.repository.enabledSources()
    val favorites by model.library.favorites.collectVisibleAsState(reading == null)
    val favoriteIds = remember(favorites) { favorites.mapTo(HashSet(favorites.size), Manga::id) }
    val history by model.library.history.collectVisibleAsState(reading == null || recentReadingOpen)
    LaunchedEffect(favorites, history, adoptedResumeTargets, account.profile?.username) {
        model.copyShelfSync.onLocalReadingChanged()
    }
    val accountChapterHistoryRevision by model.library.chapterHistoryRevision.collectVisibleAsState(
        reading == null && detail == null && section == Section.ACCOUNT && !restrictedMode)
    val preferences by model.library.preferences.collectVisibleAsState(reading == null)
    val sourceEntries by model.bodySources.entries.collectAsStateWithLifecycle()
    val privateSourceIds = remember(sourceEntries) { sourceEntries.filter { it.adult }.map { it.source.id }.toSet() }
    val ordinaryFavorites = remember(favorites, privateSourceIds, restrictedMode) {
        favorites.filter { (it.sourceId in privateSourceIds) == restrictedMode }
    }
    val ordinaryHistory = remember(history, privateSourceIds, restrictedMode) {
        history.filter { (it.manga.sourceId in privateSourceIds) == restrictedMode }
    }
    val historyReady by model.library.ready.collectAsStateWithLifecycle()
    LaunchedEffect(homeRequest, drawerAction, section, contentProfile, historyReady, sourceEntries) {
        val request = homeRequest ?: return@LaunchedEffect
        if (drawerAction != null) return@LaunchedEffect
        if (section != request.module.section || contentProfile != request.module.profile) {
            homeRequest = null
            return@LaunchedEffect
        }
        val work = request.manga ?: return@LaunchedEffect // Other workspace owners consume their own request.
        if (!historyReady) return@LaunchedEffect
        val restrictedWork = work.sourceId in privateSourceIds
        val sourceStillMatches = restrictedWork == restrictedMode
        val saved = model.library.progressFor(work.id)
        homeRequest = null
        if (!sourceStillMatches) return@LaunchedEffect
        when {
            request.resumeChapterId == null -> {
                if (section == Section.DISCOVER) model.openManga(work)
            }
            saved != null && saved.manga.sourceId == work.sourceId && saved.chapterId == request.resumeChapterId ->
                model.continueReading(saved)
            else -> recentReadingOpen = true
        }
    }
    val profileIncludes = if (restrictedMode) privateSourceIds else null
    val profileExcludes = if (restrictedMode) emptySet() else privateSourceIds
    val sourceSignedIn by model.picacgSource.signedIn.collectAsStateWithLifecycle()
    val profileEntries = remember(sourceEntries, restrictedMode) {
        sourceEntries.filter { it.adult == restrictedMode }
    }
    val profileInstalledSources = remember(profileEntries) {
        profileEntries.filter { it.enabled && it.isInstalled && !it.removed }.map { it.source }
    }
    val profileSiteSources by produceState(emptyList<BodySourceInfo>(), restrictedMode, profileInstalledSources) {
        value = emptyList()
        if (restrictedMode) supervisorScope {
            val supported = mutableSetOf<String>()
            for (source in profileInstalledSources) launch {
                try {
                    val capabilities = model.repository.sourceCapabilities(source.id)
                    if (capabilities.supports(SourceFeature.ACCOUNT) && capabilities.supports(SourceFeature.FAVORITES)) {
                        supported.add(source.id)
                        value = profileInstalledSources.filter { it.id in supported }
                    }
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { /* One source's capability lookup cannot hide the other tabs. */ }
            }
        }
    }
    val usableScopedSources = remember(sourceEntries, sourceSignedIn) {
        // A built-in PicACG catalogue needs a verified account. Keep it in account/source
        // settings, but never let a signed-out source poison the anonymous aggregated feed.
        sourceEntries.filter { entry ->
            entry.adult && entry.enabled && entry.isInstalled && !entry.removed &&
                (entry.source.id != "picacg" || sourceSignedIn)
        }.map { it.source }
    }
    val scopedUnavailableReason = remember(sourceEntries, sourceSignedIn, usableScopedSources) {
        val registered = sourceEntries.filter { it.adult && !it.removed }
        val enabled = registered.filter { it.enabled }
        val installed = enabled.filter { it.isInstalled }
        when {
            usableScopedSources.isNotEmpty() -> null
            registered.isEmpty() -> "此分区还没有来源，请先添加来源。"
            enabled.isEmpty() -> "此分区的来源尚未启用，请在来源设置中开启。"
            installed.isEmpty() -> "此分区的来源尚未安装，请先完成安装。"
            installed.any { it.source.id == "picacg" } && !sourceSignedIn ->
                "当前来源需要登录，请先到账号页登录后重试。"
            else -> "此分区暂时没有已就绪的来源，请查看来源状态。"
        }
    }
    SideEffect {
        ordinaryBrowse.setActive(contentProfile == ContentProfile.ORDINARY)
        scopedBrowse.updateSources(usableScopedSources, unavailableReason = scopedUnavailableReason)
        scopedBrowse.setActive(restrictedMode && (section == Section.DISCOVER || tagSearchVisible) &&
            reading == null && (detail == null || tagSearchVisible))
    }
    LaunchedEffect(usableScopedSources, sourceLoginBrowseTarget, restrictedMode) {
        val destination = sourceLoginBrowseTarget ?: return@LaunchedEffect
        if (restrictedMode && usableScopedSources.any { it.id == destination }) {
            scopedBrowse.selectSource(destination, keepSearch = searchExpanded || tagSearchVisible)
            sourceLoginBrowseTarget = null
        }
    }
    DisposableEffect(scopedBrowse, ordinaryBrowse) {
        onDispose { scopedBrowse.dispose(); ordinaryBrowse.setActive(false) }
    }
    var selectedCover by remember { mutableStateOf<MangaCoverKey?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current
    val motion = LocalMotionEnabled.current
    val feedback = rememberFeelFeedback()

    LaunchedEffect(drawerAction, motion) {
        val action = drawerAction
        if (action == null) {
            rootOpacity.snapTo(1f)
            return@LaunchedEffect
        }
        try {
            val destination = action.destination
            val destinationProfile = action.profile ?: contentProfile
            val destinationState = when (destinationProfile) {
                ContentProfile.ORDINARY -> ordinarySection
                ContentProfile.RESTRICTED -> restrictedSection
                ContentProfile.ANIME -> animeSection
                ContentProfile.GALGAME -> galSection
            }
            val destinationSection = (destination ?: Section.entries.firstOrNull {
                it.name == destinationState.value
            })?.takeIf { it.availableIn(destinationProfile) }
                ?: destinationProfile.homeSection()
            val changesRoot = (destinationProfile != contentProfile || destinationSection != section) &&
                reading == null && detail == null
            if (changesRoot) {
                // Show the selection before moving its surface. Never wait for a whole spring.
                if (motion && drawer.isOpen) withFrameNanos { }
                if (drawerAction !== action || reading != null || detail != null) return@LaunchedEffect
                model.cancelLibraryReading()
                drawerRootTransition = destinationSection
                if (motion) rootOpacity.snapTo(minOf(rootOpacity.value, MangaMotion.RootEntryAlpha))
                // A click commits its content scope before the shared foreground settles.
                ordinaryBrowse.setActive(destinationProfile == ContentProfile.ORDINARY)
                scopedBrowse.setActive(destinationProfile == ContentProfile.RESTRICTED && destinationSection == Section.DISCOVER)
                destinationState.value = destinationSection.name
                profileName = destinationProfile.name
            }
            if (action.startBranch && reading == null && detail == null) {
                val page = if (destinationSection == Section.ANIME)
                    action.animeDestination?.desktopPage() ?: AnimeWorkspaceDestination.HOME else null
                rootTrail.start(RootPage(destinationProfile, destinationSection, page))
            }
            action.animeDestination?.let {
                animeRequestedDestinationName = it.name
                animeNavigationRequest++
            }
            coroutineScope {
                launch {
                    if (!motion) drawer.snapTo(action.target)
                    else if (action.target == DrawerValue.Open) drawer.open() else drawer.close()
                }
                if (changesRoot && motion) {
                    snapshotFlow {
                        action.rootCommitted || reading != null || detail != null
                    }.first { it }
                }
                if (drawerAction === action) {
                    if (motion) rootOpacity.animateTo(1f,
                        tween(MangaMotion.RootFadeIn, easing = MangaMotion.EnterEasing))
                    else rootOpacity.snapTo(1f)
                }
            }
            if (drawerAction === action && action.openExperience) experienceOpen = true
        } finally {
            if (drawerAction === action && currentCoroutineContext().isActive) {
                rootOpacity.snapTo(1f)
                drawerAction = null
            }
        }
    }

    LaunchedEffect(model, snackbar) { model.events.presentMangaNotices(snackbar) }
    LaunchedEffect(snackbar) { PlatformNotices.messages.presentMangaNotices(snackbar) }
    LaunchedEffect(openUpdatesRequest) {
        if (openUpdatesRequest > 0) {
            tagSearchVisible = false
            if (!animeMode) browseActions.clearSearch()
            model.closeReader()
            model.closeDetail()
            changeSection(Section.SETTINGS)
        }
    }
    LaunchedEffect(openDownloadsRequest) {
        if (openDownloadsRequest > 0) {
            tagSearchVisible = false
            if (!animeMode) browseActions.clearSearch()
            model.closeReader()
            model.closeDetail()
            changeSection(Section.DOWNLOADS)
        }
    }
    // Loading, catalogue and review updates belong to this route, not its navigation target.
    val detailFrame = detail?.let { state ->
        androidx.compose.runtime.key(state.manga.id) {
            val snapshot = rememberUpdatedState(state)
            remember(snapshot, profileKey) { Frame.Detail(snapshot, profileKey) }
        }
    }
    val frame: Frame = reading?.let { Frame.Reader(it, profileKey) } ?: detailFrame ?:
        if (copyExploreOpen && !restrictedMode) Frame.CopyExplore else Frame.Root(section, profileKey)
    val frameOrientationReady = AppOrientation(readingManga = frame is Frame.Reader)
    LaunchedEffect(frame.key) {
        if (desktopFindOwner != frame.key) desktopFindOwner = null
    }
    val desktop = platformKind == PlatformKind.DESKTOP
    val landscapeWindow by remember(window) { derivedStateOf {
        val viewport = window.value
        viewport.width > viewport.height * 1.10f
    } }
    val landscapeTools = platformKind == PlatformKind.ANDROID && landscapeWindow
    val canDock by remember(window) { derivedStateOf { window.value.canDockDesktopNavigation() } }
    val canExpand by remember(window) { derivedStateOf { window.value.canExpandDesktopNavigation() } }
    val useKayoNavigation = kayoHomeAvailable
    val landscapeLauncher = useKayoNavigation && landscapeWindow
    var shellSize by remember { mutableStateOf(IntSize.Zero) }
    val cutoutPlacement = if (landscapeLauncher && landscapeTools && frame is Frame.Root)
        rememberCutoutRailPlacement()?.takeIf { it.windowSize == shellSize } else null
    val cutoutMenuOnLeft = cutoutPlacement?.onLeft
    val compactLandscape = if (platformKind == PlatformKind.ANDROID) {
        val direction = LocalLayoutDirection.current
        val insetDensity = LocalDensity.current
        // Stable system insets leave the browse chrome in place while the search IME is open.
        val bars = WindowInsets.systemBars
        val cutout = WindowInsets.displayCutout
        val margin = LocalScreenFit.current.marginDp.dp * 2
        val compact by remember(window, direction, insetDensity, bars, cutout, margin) {
            val safe = bars.union(cutout)
            derivedStateOf {
                val size = window.value
                val horizontal = safe.getLeft(insetDensity, direction) + safe.getRight(insetDensity, direction)
                val vertical = safe.getTop(insetDensity) + safe.getBottom(insetDensity)
                with(insetDensity) {
                    isCompactLandscapeViewport(size.width - horizontal.toDp() - margin, size.height - vertical.toDp() - margin)
                }
            }
        }
        compact
    } else false
    val desktopNavigationVisible = !useKayoNavigation && desktop && reading == null && canDock &&
        section != Section.HOME && section != Section.GALGAME &&
        !(section == Section.ANIME && animeImmersive)
    val desktopWorkspaceBackdrop = if (desktop) rememberHazeState() else drawerBackdrop
    val desktopRoot = desktopNavigationVisible && frame is Frame.Root
    val desktopNavigationCanExpand = desktopNavigationVisible && canExpand
    val desktopNavigationWide = desktopNavigationCanExpand && desktopNavigationMode != 2
    val density = LocalDensity.current
    val desktopNavigationWidth = if (desktopNavigationWide) desktopNavigationLabelWidth(density.fontScale.coerceAtLeast(1f))
        else DesktopNavigationRailWidth
    val animeWorkspaceTabs = section == Section.ANIME &&
        (animeDestinationName == AnimeWorkspaceDestination.HOME.name ||
            animeDestinationName == AnimeWorkspaceDestination.CALENDAR.name)
    val owningModule = rootTrail.moduleAt(rootPage)
    val profileSections = remember(contentProfile, section, owningModule, desktop, useKayoNavigation, animeWorkspaceTabs) {
        if (useKayoNavigation) buildList {
            if (section != Section.HOME) add(SidebarDestination(Section.HOME))
            when {
                section == Section.HOME || section == Section.SETTINGS && owningModule == null -> {
                    add(SidebarDestination(Section.LIBRARY))
                    add(SidebarDestination(Section.DOWNLOADS))
                    if (desktop) add(SidebarDestination(Section.ACCOUNT))
                }
                owningModule == KayoHomeModule.NOVEL || contentProfile == ContentProfile.GALGAME -> Unit
                contentProfile == ContentProfile.ANIME -> {
                    animeSidebarGroups.flatMap(AnimeSidebarGroup::destinations).forEach { destination ->
                        val inWorkspaceTabs = animeWorkspaceTabs && (destination.anime == AnimeWorkspaceDestination.HOME ||
                            destination.anime == AnimeWorkspaceDestination.CALENDAR)
                        if (!inWorkspaceTabs) add(destination)
                    }
                    add(SidebarDestination(Section.ANIME, AnimeWorkspaceDestination.SOURCES))
                }
                else -> Section.entries.filter { destination ->
                    destination != Section.HOME && destination != Section.NOVEL && destination != Section.SETTINGS &&
                        (destination != Section.DISCOVER || section != Section.DISCOVER) &&
                        (destination != Section.ACCOUNT || desktop || restrictedMode) &&
                        destination.availableIn(contentProfile)
                }.forEach { add(SidebarDestination(it)) }
            }
            add(SidebarDestination(Section.SETTINGS))
        } else if (contentProfile == ContentProfile.ANIME) {
            animeSidebarGroups.flatMap(AnimeSidebarGroup::destinations) +
                listOf(SidebarDestination(Section.SETTINGS, experience = true), SidebarDestination(Section.SETTINGS))
        } else {
            Section.entries.filter { it.availableIn(contentProfile) && (restrictedMode || it != Section.ACCOUNT) }
                .flatMap { if (it == Section.SETTINGS)
                    listOf(SidebarDestination(it, experience = true), SidebarDestination(it)) else listOf(SidebarDestination(it)) }
        }
    }
    // Section tools keep their native profile and source. The five launch destinations own no work data.
    val moduleShortcuts = remember(landscapeLauncher) {
        if (landscapeLauncher)
            KayoHomeModuleOrder.map { SidebarDestination(it.section, module = it) }
        else emptyList()
    }
    val landscapeDestinations = remember(profileSections, moduleShortcuts) {
        if (moduleShortcuts.isEmpty()) profileSections else profileSections.filterNot {
            it.section == Section.DISCOVER || it.anime == AnimeWorkspaceDestination.HOME
        }
    }
    val currentModule = moduleShortcuts.firstOrNull { it.module == owningModule }
    val highlightedSection = when {
        animeMode && section == Section.ANIME -> SidebarDestination(Section.ANIME, animeDestination)
        !useKayoNavigation && !restrictedMode && section == Section.ACCOUNT -> SidebarDestination(Section.LIBRARY)
        else -> SidebarDestination(section)
    }
    val pendingSidebarDestination = drawerAction?.takeIf {
        it.destination != null && (it.profile == null || it.profile == contentProfile)
    }?.let { action ->
        SidebarDestination(action.destination!!, if (action.destination == Section.ANIME)
            action.animeDestination?.sidebarEntry() ?: animeDestination
            else null)
    }
    val sidebarHeadings = when {
        useKayoNavigation -> emptyMap()
        animeMode -> animeSidebarHeadings
        else -> mangaSidebarHeadings
    }
    val desktopSections = remember(desktop, profileSections, contentProfile, useKayoNavigation) {
        when {
            !desktop || useKayoNavigation -> emptyList()
            contentProfile == ContentProfile.ORDINARY -> profileSections + SidebarDestination(Section.ACCOUNT)
            else -> profileSections
        }
    }
    val desktopAccountName = if (desktop && contentProfile == ContentProfile.ORDINARY)
        account.profile?.let { it.nickname.ifBlank { it.username } }?.takeIf { it.isNotBlank() } else null
    val desktopDestinations = remember(desktopSections, contentProfile, desktopAccountName) {
        desktopSections.map { destination ->
            val accountEntry = destination.section == Section.ACCOUNT || destination.anime == AnimeWorkspaceDestination.TRACKING
            val title = when {
                destination.section == Section.DISCOVER -> "发现"
                destination.section == Section.ACCOUNT && restrictedMode -> "来源账号"
                else -> destination.title(contentProfile)
            }
            DesktopDestination(title, destination.icon, sidebarHeadings[destination],
                utility = destination.section == Section.SETTINGS || accountEntry, account = accountEntry,
                accountName = if (accountEntry) desktopAccountName else null)
        }
    }
    val desktopSelection = pendingSidebarDestination ?: if (section == Section.ACCOUNT) SidebarDestination(Section.ACCOUNT)
        else highlightedSection
    CopyShelfSyncOverlay(
        model = model, snapshot = copyShelfSyncSnapshot,
        visible = copySyncOpen && account.profile != null && !restrictedMode,
        accountOwner = account.profile?.username, backdrop = drawerBackdrop,
        onDismiss = { copySyncOpen = false }, focusMangaId = copySyncFocus,
    )
    ExperienceSettingsDialog(experienceOpen, drawerBackdrop, onDismiss = { experienceOpen = false })
    sourceManagement?.let { state ->
        val checkPreferences by model.services.sourceChecks.preferences.collectAsStateWithLifecycle()
        val checkSchedule by model.services.sourceChecks.state.collectAsStateWithLifecycle()
        UnifiedSourceManager(state, drawerBackdrop, onDismiss = model::closeSourceManagement,
            onSearch = model::searchBodySource, onAttach = { candidate -> model.attachBodySource(state.work.id, candidate) },
            onRetryAll = model::retrySourceDiscovery, onChooseDomain = model::chooseSourceDomain,
            onDetach = if (restrictedMode) model::detachBodySource else null,
            onAlignChapter = if (restrictedMode) model::alignManagedChapter else null,
            onChooseSource = model::chooseBodySource,
            checkPreferences = checkPreferences, checkSchedule = checkSchedule,
            onCheckPreferences = model.services.sourceChecks::updatePreferences,
            onRetrySource = model::retrySourceCheck)
    }
    sourceResumeChoice?.let { choice ->
        SourceResumePrompt(choice, drawerBackdrop, onChoose = model::confirmSourceResumeChoice,
            onDismiss = model::cancelSourceResumeChoice)
    }
    val focus = LocalFocusManager.current
    LaunchedEffect(frame.key) { focus.clearFocus(force = true); keyboard?.hide() }
    val commitProfile: (ContentProfile) -> Unit = { profile ->
        if (profile != contentProfile) {
            homeRequest = null
            copyExploreOpen = false
            copyExploreReturnManga = null
            if (animeMode) {
                model.services.anime.closePlayback()
                model.services.anime.closeDetail()
            }
            model.cancelLibraryReading()
            model.closeReader()
            model.closeDetail()
            model.closeAuthor()
            model.closeSourceManagement()
            model.cancelSourceResumeChoice()
            tagSearchVisible = false
            recentReadingOpen = false
            profileSourcesOpen = false
            sourceSettingsOpen = false
            sourceDetailsId = null
            sourceDetailsManga = null
            sourceDetailsLogin = false
            sourceLoginBrowseTarget = null
            profileAccountTarget = null
            profileSiteRequest = null
            copySyncOpen = false
            lanReadingSyncOpen = false
            mangaTrackingOpen = false
            copySyncFocus = null
            shelfSyncSource = null
            shelfSyncAfterLogin = null
            adultProgressOpen = false
            openWebDavSettings = false
            model.services.adultProgressSync.dismiss()
            selectedCover = null
            keyboard?.hide()
            focus.clearFocus(force = true)
            drawerAction = DrawerAction(DrawerValue.Closed,
                destination = profile.homeSection().takeIf { profile == ContentProfile.ANIME || profile == ContentProfile.GALGAME },
                profile = profile, startBranch = true)
        }
    }
    val requestProfile: (ContentProfile) -> Unit = commitProfile
    val manageProfileSources: () -> Unit = {
        when (contentProfile) {
            ContentProfile.ANIME -> navigateAnime(AnimeWorkspaceDestination.SOURCES)
            ContentProfile.RESTRICTED -> profileSourcesOpen = true
            ContentProfile.ORDINARY -> sourceSettingsOpen = true
            ContentProfile.GALGAME -> Unit
        }
    }
    val profileSourceChanged: (String) -> Unit = { id ->
        profileAccountRevision++
        scopedBrowse.invalidateSource(id)
        model.services.adultShelfSync[id]?.accountChanged()
    }
    val recoverProfileAccount: (String) -> Unit = { id ->
        sourceDetailsLogin = true
        sourceDetailsManga = null
        sourceDetailsId = id
    }
    shelfSyncSource?.takeIf { restrictedMode }?.let { id ->
        val controller = model.services.adultShelfSync[id]
        val syncState = siteSyncSnapshots[id]?.value
        if (controller != null && syncState != null) androidx.compose.runtime.key(id) {
            AdultShelfSyncSheet(state = syncState, sourceName = controller.provider.label, backdrop = drawerBackdrop,
                onCheck = controller::check, onApply = controller::apply, onCancel = controller::cancel,
                onDismiss = { shelfSyncSource = null; profileAccountRevision++ },
                onOpenAccount = { shelfSyncAfterLogin = id; recoverProfileAccount(id) })
        }
    }
    if (restrictedMode && adultProgressOpen) AdultProgressSyncSheet(
        controller = model.services.adultProgressSync, backdrop = drawerBackdrop,
        sourceName = { id -> sourceEntries.firstOrNull { it.source.id == id }?.source?.name ?: id },
        onDismiss = { adultProgressOpen = false },
        onConfigure = { openWebDavSettings = true; changeSection(Section.SETTINGS) },
    )
    if (!restrictedMode && lanReadingSyncOpen) LanReadingSyncSheet(
        controller = model.services.lanReadingSync, onDismiss = { lanReadingSyncOpen = false })
    MangaTrackingSheet(visible = mangaTrackingOpen && !restrictedMode,
        state = mangaTrackingState, controller = model.services.mangaTracking,
        onContinueRead = { manga, chapter ->
            mangaTrackingOpen = false
            model.continueTrackedManga(manga, chapter)
        }, onDismiss = { mangaTrackingOpen = false })
    if (profileSourcesOpen) ContentProfileSourceSheet(
        entries = profileEntries, selectedId = scopedBrowse.sourceId, backdrop = drawerBackdrop,
        onSelect = { id -> scopedBrowse.selectSource(id, keepSearch = searchExpanded || tagSearchVisible) },
        onManage = { sourceSettingsOpen = true },
        onDismiss = { profileSourcesOpen = false },
        onInspect = { id -> sourceDetailsManga = null; sourceDetailsId = id },
        onAccount = { openProfileAccount(null) },
        accountRequiredIds = if (sourceSignedIn) emptySet() else setOf("picacg"),
        onOpenSourceAccount = { id -> sourceLoginBrowseTarget = id; recoverProfileAccount(id) },
    )
    if (sourceSettingsOpen) BodySourceSettingsSheet(
        model.bodySources, drawerBackdrop, model.sourcePlugins,
        onDismiss = { sourceSettingsOpen = false }, importAsAdult = restrictedMode,
        repository = model.repository,
        starters = model.starterSources,
    )
    val sourceDetailsEntry = sourceDetailsId?.let { id -> sourceEntries.firstOrNull {
        it.source.id == id && it.adult == restrictedMode && it.isInstalled && !it.removed
    } }
    sourceDetailsEntry?.let { entry ->
        val id = entry.source.id
        SourceCapabilityDetailsSheet(entry.source, model.repository, model.sourcePlugins, drawerBackdrop,
            manga = sourceDetailsManga?.takeIf { it.sourceId == id },
            onDismiss = {
                sourceDetailsId = null; sourceDetailsManga = null; sourceDetailsLogin = false
                if (usableScopedSources.none { it.id == id }) sourceLoginBrowseTarget = null
                if (shelfSyncAfterLogin == id) {
                    shelfSyncAfterLogin = null
                    scope.launch {
                        val signedIn = try { model.repository.sourceAccountState(id).signedIn }
                        catch (cancel: CancellationException) { throw cancel }
                        catch (_: Exception) { false }
                        if (restrictedMode && section == Section.LIBRARY && signedIn && sourceDetailsId == null) {
                            shelfSyncSource = id
                            model.services.adultShelfSync[id]?.check()
                        }
                    }
                }
            },
            onSourceChanged = { profileSourceChanged(id) }, initiallyShowLogin = sourceDetailsLogin)
    }
    val openWorkspaceSearch: () -> Unit = {
        rootTrail.cancelReplay()
        if (galMode) {
            if (section != Section.GALGAME) changeSection(Section.GALGAME)
            galSearchRequest++
        } else if (animeMode) {
            if (section != Section.ANIME) changeSection(Section.ANIME)
            animeSearchRequest++
        } else if (owningModule == KayoHomeModule.NOVEL) {
            if (section != Section.NOVEL) changeSection(Section.NOVEL)
            novelSearchRequest++
        } else {
            // The regular reader/detail close paths retain their own positions and cancellation.
            copyExploreOpen = false
            copyExploreReturnManga = null
            if (section == Section.ANIME) model.services.anime.closePlayback()
            model.closeReader()
            model.closeDetail()
            tagSearchVisible = false
            recentReadingOpen = false
            drawerAction = null
            sectionName = Section.DISCOVER.name
            browseActions.resumeBrowseSearch()
            searchExpanded = true
            desktopSearchRequest++
        }
    }
    if (recentReadingOpen) androidx.compose.runtime.key(restrictedMode) {
        RecentReadingSheet(ordinaryHistory, model.repository, model.library,
            onDismiss = { recentReadingOpen = false },
            onContinue = { model.continueReading(it) },
            onRemoveHistory = model::removeHistory, backdrop = drawerBackdrop,
            ordinaryCovers = !restrictedMode && (desktop || platformKind == PlatformKind.ANDROID))
    }
    authorWorks?.let { author ->
        androidx.compose.runtime.key(author.manga.id, author.name) {
            AuthorWorksSheet(author, model.repository, onDismiss = model::closeAuthor,
                onMore = model::moreAuthor, onRetry = model::retryAuthor,
                onOpen = { model.openManga(it) })
        }
    }
    if (tagSearchVisible) {
        CompositionLocalProvider(LocalMangaMetrics provides displayedMetrics) {
        val panelHeight = (window.value.height * .72f - 60.dp).coerceAtLeast(1.dp)
        val closeTags: () -> Unit = { tagSearchVisible = false; browseActions.clearSearch() }
        MotionBottomSheet(onDismissRequest = closeTags) { dismiss ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("标签筛选", Modifier.weight(1f), fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                    MotionIconButton(onClick = dismiss, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Outlined.Close, "关闭标签筛选", Modifier.size(20.dp))
                    }
                }
                DiscoverySearchResults(browse, expanded = true, active = true,
                    translationGroupAvailable = !restrictedMode,
                    sourceControls = if (restrictedMode) { { onPresence -> SourceCapabilityBrowseControls(scopedBrowse,
                        model.repository, manageProfileSources, { id -> sourceDetailsManga = null; sourceDetailsId = id }, model.starterSources,
                        backdrop = drawerBackdrop, onSearchTag = openScopedTagSearch,
                        onPresenceChange = onPresence, onOpenSourceAccount = recoverProfileAccount) } } else null,
                    maxHeight = panelHeight, repository = model.repository,
                    onRetry = browseActions::retryBrowse, onMore = browseActions::loadMore,
                    onOpen = { manga -> selectedCover = null; dismiss(); model.openManga(manga) },
                    onTarget = { browseActions.setSearchTarget(SearchTarget.TAG) }, onTag = browseActions::toggleSearchTag,
                    onRetryTags = browseActions::retrySearchTags, tagsOnly = true, onTagQuery = browseActions::setQuery,
                    backdrop = drawerBackdrop)
            }
        }
        }
    }
    val darkSystem = isSystemInDarkTheme()
    var discoveryArtworkVisible by remember { mutableStateOf(false) }
    var animeArtworkVisible by remember { mutableStateOf(false) }
    var novelArtworkVisible by remember { mutableStateOf(false) }
    var novelSceneVisible by remember { mutableStateOf(false) }
    val artworkUnderSystemBars = when (section) {
        Section.DISCOVER -> discoveryArtworkVisible
        Section.ANIME -> animeArtworkVisible
        Section.NOVEL -> novelArtworkVisible
        else -> false
    }
    val lightRootBars = !darkSystem && section != Section.GALGAME && section != Section.HOME && !artworkUnderSystemBars
    SystemBarAppearance(lightStatus = lightRootBars, lightNavigation = lightRootBars,
        active = frame is Frame.Root && !(section == Section.ANIME && animeImmersive))

    val landscapeToolScroll = key(contentProfile, landscapeDestinations) { rememberScrollState() }
    val drawerDirection = LocalLayoutDirection.current
    val safeDrawing = WindowInsets.safeDrawing
    val menuGutter by remember(landscapeLauncher, cutoutPlacement, drawerDirection, density, safeDrawing) { derivedStateOf {
        if (!landscapeLauncher) 0.dp else {
            val onLeft = cutoutPlacement?.onLeft ?: (drawerDirection == LayoutDirection.Ltr)
            val inset = if (onLeft) safeDrawing.getLeft(density, drawerDirection) else safeDrawing.getRight(density, drawerDirection)
            with(density) { maxOf(inset, cutoutPlacement?.laneWidth ?: 0).toDp() }
        }
    } }
    val drawerWidth by remember(window, compactLandscape, landscapeLauncher, menuGutter) { derivedStateOf {
        val size = window.value
        val maxWidth = (size.width - 24.dp).coerceAtLeast(1.dp)
        if (landscapeLauncher) {
            val growth = size.fontScale.coerceAtLeast(1f) - 1f
            val faceWidth = 224.dp + 56.dp * growth
            (faceWidth + menuGutter + 8.dp).coerceAtMost(maxWidth)
        } else if (compactLandscape) {
            val toolWidth = 348.dp + 48.dp * (size.fontScale - 1f)
            toolWidth.coerceAtMost(minOf(maxWidth, size.width * .68f, 416.dp))
        } else {
            (296.dp + 48.dp * (size.fontScale - 1f)).coerceAtMost(minOf(maxWidth, 360.dp))
        }
    } }
    var measuredDrawerWidth by remember { mutableFloatStateOf(0f) }
    var drawerSheet by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val drawerWidthPx = measuredDrawerWidth.takeIf { it > 0f } ?: with(density) { drawerWidth.toPx() }
    LaunchedEffect(desktopNavigationVisible) {
        if (desktopNavigationVisible) drawer.snapTo(DrawerValue.Closed)
    }
    val drawerVisible by remember(drawer, drawerWidthPx, desktopNavigationVisible) {
        derivedStateOf {
            val offset = drawer.currentOffset
            !desktopNavigationVisible && (drawer.isOpen || drawer.targetValue == DrawerValue.Open ||
                (offset.isFinite() && offset > -drawerWidthPx + .5f))
        }
    }
    val drawerExposed by remember(drawer, drawerWidthPx, desktopNavigationVisible) {
        derivedStateOf {
            !desktopNavigationVisible && drawer.currentOffset.let { it.isFinite() && it > -drawerWidthPx + .5f }
        }
    }
    val drawerCanSelect = frame is Frame.Root && drawerExposed
    val drawerTargets = remember { mutableMapOf<SidebarDestination, Rect>() }
    DisposableEffect(drawerVisible, profileSections, moduleShortcuts) {
        onDispose { drawerTargets.clear() }
    }
    val canSelectDrawer: () -> Boolean = {
        frame is Frame.Root && drawer.currentOffset.let { it.isFinite() && it > -drawerWidthPx + .5f }
    }
    val selectDrawer: (SidebarDestination) -> Unit = selectDrawer@{ destination ->
        if (!canSelectDrawer() || drawerAction?.pickedRow == destination) return@selectDrawer
        val module = destination.module
        if (module != null && destination in moduleShortcuts) {
            rootTrail.cancelReplay()
            if (destination == currentModule && section == module.section) {
                drawerAction = DrawerAction(DrawerValue.Closed).also { it.pickedRow = destination }
                return@selectDrawer
            }
            if (animeMode && module != KayoHomeModule.ANIME) {
                model.services.anime.closePlayback()
                model.services.anime.closeDetail()
            }
            feedback.perform(FeelEvent.Selection)
            openHomeModule(module, startBranch = section == Section.HOME)
        } else if (destination in profileSections) {
            if ((pendingSidebarDestination ?: highlightedSection) != destination)
                feedback.perform(FeelEvent.Selection)
            else if (useKayoNavigation) {
                drawerAction = DrawerAction(DrawerValue.Closed).also { it.pickedRow = destination }
                return@selectDrawer
            }
            rootTrail.cancelReplay()
            if (destination.experience) drawerAction = DrawerAction(DrawerValue.Closed, openExperience = true)
            else if (destination.anime != null) navigateAnime(destination.anime)
            else changeSection(destination.section)
        } else return@selectDrawer
        // A second activation of this row may arrive before its drawer has settled.
        // Another visible row can still replace this request using the normal route handoff.
        drawerAction?.takeIf { it.target == DrawerValue.Closed }?.pickedRow = destination
    }
    BackHandler(drawerVisible || libraryOpening != null) {
        if (drawerVisible) drawerAction = DrawerAction(DrawerValue.Closed)
        else model.cancelLibraryReading()
    }
    val routeTravel = with(density) { (if (desktop) 18.dp else 34.dp).roundToPx() }
    val forwardSign = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    CompositionLocalProvider(
        LocalMangaMetrics provides displayedMetrics,
        LocalWallpaperActive provides (frame is Frame.Root && section != Section.HOME && hasWallpaper &&
            !(section == Section.ANIME && animeImmersive)),
        LocalMotionKeyboardFocus provides (platformKind == PlatformKind.ANDROID && landscapeWindow &&
            frame !is Frame.Reader && !animeImmersive),
    ) {
    var settingsFindRequest by remember(section, frame.key) { mutableIntStateOf(0) }
    var downloadFindRequest by remember { mutableIntStateOf(0) }
    var downloadFindAvailable by remember(frame.key) { mutableStateOf(false) }
    val shellOverlayOpen = sourceManagement != null || sourceResumeChoice != null || authorWorks != null ||
        recentReadingOpen || tagSearchVisible || experienceOpen || profileSourcesOpen || sourceSettingsOpen ||
        sourceDetailsEntry != null || copySyncOpen || lanReadingSyncOpen || mangaTrackingOpen || adultProgressOpen
    val desktopShortcutsActive = desktop && !drawerVisible && !rootHandoff && !shellOverlayOpen
    val previousSection = rootTrail.target(-1)
    val nextSection = rootTrail.target(1)
    val animeOwnsBack = section == Section.ANIME && (animeNestedBack || animeImmersive)
    val novelOwnsBack = section == Section.NOVEL && novelNestedBack
    val galOwnsBack = section == Section.GALGAME && galNestedBack
    val canReturnDesktop = reading != null || detail != null || copyExploreOpen || animeOwnsBack || novelOwnsBack ||
        galOwnsBack || section == Section.DISCOVER && searchExpanded || previousSection != null
    val canAdvanceDesktop = frame is Frame.Root && !animeOwnsBack && !novelOwnsBack && !galOwnsBack &&
        (section != Section.DISCOVER || !searchExpanded) && nextSection != null
    fun revisitRoot(step: Int) {
        val page = rootTrail.request(step) ?: return
        if (page.section == Section.HOME) {
            goHome()
        } else {
            homeRequest = null
            copyExploreOpen = false
            copyExploreReturnManga = null
            if (animeMode && page.section != Section.ANIME) {
                model.services.anime.closePlayback()
                model.services.anime.closeDetail()
            }
            model.cancelLibraryReading()
            drawerAction = DrawerAction(DrawerValue.Closed, page.section, page.profile, page.anime)
        }
    }
    val desktopBack: () -> Unit = {
        when {
            reading != null -> model.returnToMangaDetail()
            detail != null -> model.closeDetail()
            copyExploreOpen -> backFromCopyExplore()
            animeOwnsBack -> animeBackRequest++
            novelOwnsBack -> novelBackRequest++
            section == Section.DISCOVER && searchExpanded -> {
                searchExpanded = false
                browseActions.suspendBrowseSearch()
                focus.clearFocus(force = true)
            }
            else -> revisitRoot(-1)
        }
    }
    val desktopForward: () -> Unit = { revisitRoot(1) }
    val desktopBackAction = desktopBack.takeIf { desktopShortcutsActive && canReturnDesktop }
    val windowHistoryBack = rememberWindowHistoryBack()
    val desktopHistoryBack = when {
        desktopBackAction == null -> null
        // Anime keeps its player, episode picker and detail history in a single workspace.
        section == Section.ANIME && frame is Frame.Root -> desktopBackAction
        else -> windowHistoryBack ?: desktopBackAction
    }
    val desktopForwardAction = desktopForward.takeIf { desktopShortcutsActive && canAdvanceDesktop }
    val desktopNavigation: @Composable (State<Float>, Boolean) -> Unit = { labels, floating ->
        DesktopNavigationPane(labels, contentProfile, desktopDestinations, desktopSections.indexOf(desktopSelection),
            onSelectProfile = requestProfile, onNavigate = navigate@{ index ->
                val destination = desktopSections[index]
                if (destination == pendingSidebarDestination) return@navigate
                if (destination == desktopSelection && frame is Frame.Root && !destination.experience && !animeOwnsBack && !novelOwnsBack) {
                    if (section == Section.DISCOVER && searchExpanded) desktopBack()
                    if (floating) drawerAction = DrawerAction(DrawerValue.Closed)
                    return@navigate
                }
                rootTrail.cancelReplay()
                if (destination.experience) {
                    if (floating) drawerAction = DrawerAction(DrawerValue.Closed, openExperience = true)
                    else experienceOpen = true
                } else {
                    copyExploreOpen = false
                    copyExploreReturnManga = null
                    model.closeDetail()
                    tagSearchVisible = false
                    recentReadingOpen = false
                    if (destination.anime != null) navigateAnime(destination.anime)
                    else {
                        if (!animeMode) searchExpanded = destination.section == Section.DISCOVER && browse.isSearch
                        changeSection(destination.section)
                    }
                }
            }, onManageSources = if (galMode) null else ({
                if (floating) drawerAction = DrawerAction(DrawerValue.Closed)
                manageProfileSources()
            }),
            onSearch = if (!floating && frame is Frame.Root &&
                (section == Section.DISCOVER || section == Section.ANIME && !animeOwnsBack)) null else ({
                openWorkspaceSearch()
                if (floating && drawerAction?.target != DrawerValue.Closed) drawerAction = DrawerAction(DrawerValue.Closed)
            }),
            onBack = desktopHistoryBack, onForward = desktopForwardAction,
            showHistory = !floating,
            toggleLabel = when { floating -> "关闭导航"; !desktopNavigationCanExpand -> null
                desktopNavigationWide -> "收起导航"; else -> "展开导航" },
            onToggle = { if (floating) drawerAction = DrawerAction(DrawerValue.Closed)
                else desktopNavigationMode = if (desktopNavigationWide) 2 else 1 },
            floating = floating, enabled = !floating || drawerCanSelect)
    }
    DesktopNavigationWorkspace(
        visible = desktopNavigationVisible, expanded = desktopNavigationWide, sidebarWidth = desktopNavigationWidth,
        backdrop = drawerBackdrop, workspaceBackdrop = desktopWorkspaceBackdrop,
        wallpaper = {
            if (desktopRoot && hasWallpaper) AppWallpaper(wallpaperStore, Modifier.fillMaxSize(),
                active = !recentReadingOpen && !tagSearchVisible, underCatalogue = section.usesCatalogueVeil)
        }, navigation = { desktopNavigation(it, false) },
        modifier = Modifier.desktopHistoryButtons(desktopHistoryBack, desktopForwardAction).then(if (!preferHighRefresh) Modifier else
            Modifier.preferredFrameRate(FrameRateCategory.High)).pointerInput(experience) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    if (event.type == PointerEventType.Scroll || event.changes.any { it.pressed }) experience.noteInteraction()
                }
            }
        }.onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyDown) experience.noteInteraction()
            if (desktopShortcutsActive && event.isCtrlPressed && !event.isAltPressed && !event.isShiftPressed && !event.isMetaPressed &&
                (event.key == Key.K || event.key == Key.F)) {
                if (event.type == KeyEventType.KeyDown) {
                    val findInBook = event.key == Key.F && (frame is Frame.Reader ||
                        frame is Frame.Detail && frame.state.rankedWork == null)
                    if (event.key == Key.F && frame is Frame.Root && section == Section.SETTINGS) {
                        settingsFindRequest++
                    } else if (event.key == Key.F && frame is Frame.Root && section == Section.DOWNLOADS && downloadFindAvailable) {
                        downloadFindRequest++
                    } else if (event.key == Key.F && section == Section.NOVEL && novelFindAvailable) {
                        novelFindRequest++
                    } else if (findInBook) {
                        desktopFindOwner = frame.key
                        desktopFindRequest++
                    } else openWorkspaceSearch()
                }
                true
            } else false
        }.onKeyEvent { event ->
            // A focused control or temporary popup gets first refusal.
            val historyKey = desktopShortcutsActive && event.isAltPressed && !event.isCtrlPressed &&
                !event.isShiftPressed && !event.isMetaPressed
            when {
                historyKey && event.key == Key.DirectionLeft && desktopHistoryBack != null -> {
                    if (event.type == KeyEventType.KeyUp) desktopHistoryBack()
                    true
                }
                historyKey && event.key == Key.DirectionRight && desktopForwardAction != null -> {
                    if (event.type == KeyEventType.KeyUp) desktopForwardAction()
                    true
                }
                else -> false
            }
        },
    ) {
    val landscapeBrowseOwnsSwipes = landscapeWindow &&
        (section == Section.HOME || section == Section.DISCOVER)
    val drawerAcceptsSwipes = !useKayoNavigation && frame is Frame.Root && !desktopNavigationVisible &&
        section != Section.ANIME && section != Section.GALGAME && !landscapeBrowseOwnsSwipes
    EdgeAnchoredNavigationDrawer(onLeft = cutoutMenuOnLeft,
        modifier = Modifier.fillMaxSize().then(if (desktopRoot) Modifier
            else Modifier.background(MaterialTheme.colorScheme.surfaceVariant))
            .drawerTapInput(drawerTargets, canSelectDrawer,
                { drawer.isAnimationRunning && !(if (landscapeLauncher) landscapeToolScroll else drawerScroll).isScrollInProgress }, selectDrawer,
                // Material couples its scrim dismissal to horizontal gestures and only
                // installs the native tap target after Open.
                catchScrimTap = { !desktopNavigationVisible && canSelectDrawer() &&
                    (!drawerAcceptsSwipes || !drawer.isOpen) },
                outsideDrawer = { point ->
                    !desktopNavigationVisible && canSelectDrawer() &&
                        drawerSheet?.takeIf { it.isAttached }?.boundsInRoot()?.contains(point) == false
                },
                onScrimTap = {
                    // The tap cannot replace a destination or restart a close already in flight.
                    if (drawerAction?.target != DrawerValue.Closed &&
                        (drawerAction?.target == DrawerValue.Open || drawer.targetValue == DrawerValue.Open))
                        drawerAction = DrawerAction(DrawerValue.Closed)
                }),
        drawerState = drawer,
        gesturesEnabled = drawerAcceptsSwipes,
        scrimColor = MaterialTheme.colorScheme.scrim.copy(alpha = when {
            LocalPlatformAccessibilityPreferences.current.increaseContrast -> .32f
            landscapeLauncher -> if (darkSystem) .09f else .06f
            darkSystem -> .20f
            else -> .13f
        }),
        drawerContent = {
            val useGlassTools = useKayoNavigation || !desktop
            val closeLabel = if (useKayoNavigation) "关闭工具" else "关闭导航"
            val panelRadius = if (landscapeLauncher) 16.dp else if (compactLandscape) 20.dp else 26.dp
            val panelInset = if (compactLandscape) 6.dp else 10.dp
            val marginAtStart = cutoutMenuOnLeft == null || cutoutMenuOnLeft == (LocalLayoutDirection.current == LayoutDirection.Ltr)
            ModalDrawerSheet(
                modifier = Modifier.width(drawerWidth).onSizeChanged { measuredDrawerWidth = it.width.toFloat() }
                    .then(if (useGlassTools) Modifier.padding(start = if (marginAtStart) 8.dp else 0.dp,
                        end = if (marginAtStart) 0.dp else 8.dp, top = panelInset, bottom = panelInset) else Modifier),
                drawerShape = RoundedCornerShape(if (useGlassTools) panelRadius else 0.dp),
                drawerContainerColor = Color.Transparent,
                drawerTonalElevation = 0.dp,
                windowInsets = WindowInsets(0, 0, 0, 0),
            ) {
                // The full-size shell keeps the native swipe anchors even while its contents are off-screen.
                if (!useGlassTools && drawerVisible && frame is Frame.Root) {
                    Box(Modifier.fillMaxSize().onGloballyPositioned { drawerSheet = it }) {
                        desktopNavigation(remember { mutableFloatStateOf(1f) }, true)
                    }
                } else if (landscapeLauncher && drawerVisible && frame is Frame.Root) {
                    LandscapeToolsPanel(landscapeDestinations, moduleShortcuts, contentProfile,
                        pendingSidebarDestination ?: highlightedSection, currentModule, drawerBackdrop, cutoutPlacement,
                        menuGutter, landscapeToolScroll, drawerCanSelect,
                        onClose = { drawerAction = DrawerAction(DrawerValue.Closed) }, onSelect = selectDrawer,
                        onPanelPlaced = { drawerSheet = it }, onActionPlaced = { destination, bounds ->
                            drawerTargets[destination] = bounds
                        }, onActionRemoved = { drawerTargets.remove(it) })
                } else if (drawerVisible && frame is Frame.Root) {
                    LiquidGlassSurface(drawerBackdrop, Modifier.fillMaxSize()
                        .onGloballyPositioned { drawerSheet = it }, cornerRadius = panelRadius,
                        role = GlassSurfaceRole.DRAWER, elevation = 0.dp) {
                        val selection = pendingSidebarDestination ?: highlightedSection
                        val (destinations, tools) = remember(profileSections, useKayoNavigation) {
                            if (useKayoNavigation) profileSections to emptyList()
                            else profileSections.partition { it.section != Section.SETTINGS }
                        }
                        val rows = remember(destinations, sidebarHeadings) {
                            sidebarNavigationRows(destinations.map { sidebarHeadings[it] })
                        }
                        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
                            .semantics { paneTitle = if (useKayoNavigation) "工具" else "${contentProfile.title}导航" }
                            .then(if (drawerCanSelect) Modifier else Modifier.clearAndSetSemantics { }
                                .focusProperties { canFocus = false })
                            .padding(horizontal = if (compactLandscape) 8.dp else 12.dp,
                                vertical = if (compactLandscape) 4.dp else 8.dp)) {
                            Row(Modifier.fillMaxWidth().padding(start = if (compactLandscape) 8.dp else 14.dp,
                                bottom = if (compactLandscape) 0.dp else 6.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                if (useKayoNavigation) Text("工具", Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleMedium)
                                else Column(Modifier.weight(1f)) {
                                    Text(APP_DISPLAY_NAME, style = MaterialTheme.typography.titleLarge,
                                        fontSize = 24.sp, lineHeight = 29.sp, letterSpacing = (-.6f).sp,
                                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(appVersion, style = mangaMetricValueStyle(), color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                MotionIconButton(modifier = Modifier.size(if (compactLandscape) 44.dp else 48.dp), enabled = drawerCanSelect,
                                    onClick = { drawerAction = DrawerAction(DrawerValue.Closed) }, tooltip = closeLabel) {
                                    Icon(Icons.Outlined.Close, closeLabel, Modifier.size(18.dp))
                                }
                            }
                            if (!useKayoNavigation) ContentProfileSwitch(contentProfile, requestProfile, manageProfileSources.takeUnless { galMode },
                                modifier = Modifier.padding(bottom = 3.dp),
                                enabled = drawerCanSelect && !rootHandoff)
                            val listBounds = Modifier.weight(1f).fillMaxWidth().verticalScroll(drawerScroll)
                            if (compactLandscape) BoxWithConstraints(listBounds) {
                                val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                                val columns = if (maxWidth >= 230.dp + 92.dp * (scale - 1f)) 2 else 1
                                val grouped = remember(destinations, columns) { destinations.chunked(columns) }
                                Column(Modifier.fillMaxWidth()) {
                                    grouped.forEach { group ->
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            group.forEach { destination ->
                                                key(destination) {
                                                    DrawerDestinationLink(destination, contentProfile, destination == selection,
                                                        drawerCanSelect, Modifier.weight(1f).onGloballyPositioned {
                                                            drawerTargets[destination] = it.boundsInRoot()
                                                        }, dense = true, onSelect = selectDrawer)
                                                }
                                            }
                                            if (group.size < columns) Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            } else Column(listBounds) {
                                val selectedRow = rows.indexOf(SidebarNavigationRow.Destination(destinations.indexOf(selection)))
                                MotionNavigationColumn(selected = selectedRow, itemCount = rows.size,
                                    selectionVisible = selectedRow >= 0, routeMarker = true) { index, itemModifier ->
                                    when (val row = rows[index]) {
                                        is SidebarNavigationRow.Heading -> SidebarGroupLabel(row.title, itemModifier)
                                        is SidebarNavigationRow.Destination -> {
                                            val destination = destinations[row.index]
                                            DrawerDestinationLink(destination, contentProfile, destination == selection,
                                                drawerCanSelect, itemModifier.fillMaxWidth().onGloballyPositioned {
                                                    drawerTargets[destination] = it.boundsInRoot()
                                                }, onSelect = selectDrawer)
                                        }
                                    }
                                }
                            }
                            if (tools.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 6.dp)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = .065f), RoundedCornerShape(16.dp))
                                .padding(horizontal = 3.dp, vertical = 2.dp)) {
                                tools.forEach { destination ->
                                    DrawerDestinationLink(destination, contentProfile, destination == selection,
                                        drawerCanSelect, Modifier.weight(1f).onGloballyPositioned {
                                            drawerTargets[destination] = it.boundsInRoot()
                                        }, compact = true, onSelect = selectDrawer)
                                }
                            }
                        }
                    }
                } else Spacer(Modifier.fillMaxSize())
            }
        },
    ) {
        Scaffold(
            // On desktop the enclosing workspace is the source and includes the rail.
            modifier = if (desktopNavigationVisible) Modifier else Modifier.mangaHazeSource(drawerBackdrop),
            containerColor = if (desktopRoot) Color.Transparent else MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { MangaSnackbarHost(snackbar, Modifier.navigationBarsPadding()) },
        ) { innerPadding ->
            Box(Modifier.fillMaxSize().padding(innerPadding).onSizeChanged { shellSize = it }) {
            SharedTransitionLayout {
            val coverScope = this
            val backPreviews = remember { mutableMapOf<String, MotionBackState>() }
            AnimatedContent(
                targetState = frame,
                // Root destinations share the shell; only their body owns a section save-state key.
                contentKey = { if (it is Frame.Root) "root-shell" else it.key },
                transitionSpec = {
                    val transform = if (!motion || initialState.profile != targetState.profile ||
                        (initialState is Frame.Root && targetState is Frame.Root &&
                        (targetState as Frame.Root).section == drawerRootTransition))
                        (fadeIn(snap()) togetherWith fadeOut(snap())).using(null)
                    else if (targetState.depth < initialState.depth && backPreviews[initialState.key]?.completed == true) {
                        // The outgoing page is already travelling with the user's edge gesture.
                        // Reveal its actual destination underneath while that same preview settles.
                        (fadeIn(snap()) togetherWith fadeOut(tween(MangaMotion.Exit, easing = MangaMotion.ExitEasing))).using(null)
                    }
                    else if (((initialState is Frame.Root || initialState is Frame.CopyExplore) && targetState is Frame.Detail ||
                        initialState is Frame.Detail && (targetState is Frame.Root || targetState is Frame.CopyExplore)) &&
                        selectedCover?.mangaId == ((targetState as? Frame.Detail)?.state?.manga?.id
                            ?: (initialState as? Frame.Detail)?.state?.manga?.id)) {
                        // The matched cover owns the spatial journey; a second route slide
                        // would move its landing target while the cover is already in flight.
                        (fadeIn(tween(MangaMotion.Enter, easing = MangaMotion.EnterEasing)) togetherWith
                            fadeOut(tween(MangaMotion.Enter, easing = MangaMotion.EnterEasing))).using(null)
                    } else {
                        val forward = targetState.depth >= initialState.depth
                        val enterFrom = forwardSign * if (forward) routeTravel else -routeTravel / 3
                        val exitTo = forwardSign * if (forward) -routeTravel / 3 else routeTravel
                        ((fadeIn(tween(MangaMotion.NavigationFade, easing = MangaMotion.EnterEasing)) +
                            slideInHorizontally(spring(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness)) { enterFrom }) togetherWith
                            (fadeOut(tween(MangaMotion.Exit, easing = MangaMotion.ExitEasing)) +
                                slideOutHorizontally(tween(MangaMotion.Exit, easing = MangaMotion.EnterEasing)) { exitTo }))
                            .using(null)
                    }
                    transform.apply { targetContentZIndex = targetState.depth.toFloat() }
                },
                contentAlignment = Alignment.TopStart,
                label = "page",
                modifier = Modifier.fillMaxSize(),
            ) { current ->
                // Saveable route state can be retained after this content leaves the screen.
                // Its covers, search results and inspection panes must retire with its profile.
                if (current.profile != profileKey) return@AnimatedContent
                val pendingDrawerSelection = drawerAction
                LaunchedEffect(current.key, pendingDrawerSelection, motion, frameOrientationReady) {
                    val selection = pendingDrawerSelection ?: return@LaunchedEffect
                    if (frameOrientationReady && current is Frame.Root && current.key == frame.key &&
                        (selection.destination == null || selection.destination == current.section) &&
                        (selection.profile == null || selection.profile.key == current.profile)) {
                        // Only the foreground reveal waits for a committed target frame.
                        // Native drawer travel has already started independently.
                        if (motion) withFrameNanos { }
                        selection.rootCommitted = true
                    }
                }
                // Retain the outgoing search cover until its real route transition finishes.
                val entry = transition
                LaunchedEffect(current.key, entry.currentState, entry.isRunning) {
                    if (current is Frame.Detail && current.key == frame.key &&
                        entry.currentState == EnterExitState.Visible && !entry.isRunning &&
                        !desktop && !restrictedMode && !retainAndroidSearch && searchExpanded &&
                        selectedCover?.placement?.startsWith("search-") == true) {
                        searchExpanded = false
                        browseActions.clearSearch()
                    }
                }
                val currentBack = remember(current.key) { MotionBackState() }
                DisposableEffect(current.key, currentBack) {
                    backPreviews[current.key] = currentBack
                    onDispose { if (backPreviews[current.key] === currentBack) backPreviews.remove(current.key) }
                }
                MotionBackHandler(
                    enabled = current.key == frame.key && !drawerVisible && !rootHandoff && libraryOpening == null &&
                        !shellOverlayOpen && !galOwnsBack &&
                        (if (desktop) desktopBackAction != null && (current !is Frame.Root || !animeOwnsBack)
                         else reading != null || detail != null || copyExploreOpen || novelOwnsBack ||
                             (previousSection != null || current is Frame.Root && landscapeLauncher && section != Section.HOME) &&
                                 !animeOwnsBack && !(current is Frame.Root && section == Section.DISCOVER && searchExpanded)),
                    state = currentBack,
                ) {
                    when {
                        desktop -> desktopBackAction?.invoke()
                        reading != null -> model.returnToMangaDetail()
                        detail != null -> model.closeDetail()
                        copyExploreOpen -> backFromCopyExplore()
                        novelOwnsBack -> novelBackRequest++
                        previousSection != null -> revisitRoot(-1)
                        else -> goHome()
                    }
                }
                CompositionLocalProvider(LocalMangaCoverTransition provides
                    MangaCoverTransition(coverScope, this, selectedCover) { selectedCover = it },
                    LocalMotionBackState provides currentBack) {
                Box(Modifier.fillMaxSize().motionBackPreview(currentBack)
                    .motionInputGate(frameOrientationReady && current.key == frame.key &&
                        !currentBack.gesturing && !currentBack.completed)) {
                if (!frameOrientationReady && current.key == frame.key && current !is Frame.Reader) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                        contentAlignment = Alignment.Center) { QuietLoading("正在切回横屏") }
                } else when (current) {
                    Frame.CopyExplore -> savedState.SaveableStateProvider(current.key) {
                        CopyExploreScreen(
                            controller = model.copyExplore, repository = model.repository,
                            active = current.key == frame.key && !currentBack.gesturing && !currentBack.completed,
                            onBack = closeCopyExplore,
                            onOpen = { model.openManga(it) },
                            isFavorite = { manga -> manga.id in favoriteIds },
                            onToggleFavorite = model::toggleFavorite,
                        )
                    }
                    is Frame.Reader -> {
                        var mounted by remember(current.key) { mutableStateOf(false) }
                        if (mounted || current.key == frame.key && frameOrientationReady) {
                            SideEffect { if (!mounted) mounted = true }
                            ReaderScreen(
                                manga = current.session.manga, chapters = current.session.chapters,
                                adultProfile = current.session.manga.sourceId in privateSourceIds,
                                adultSourceIds = privateSourceIds,
                                initialChapterId = current.session.chapterId,
                                initialCollection = current.session.collection,
                                startAtBeginning = current.session.startAtBeginning,
                                initialPageIndex = current.session.initialPageIndex,
                                sourceResumePolicy = sourceResumePolicy,
                                onSourceResumePolicy = model::setSourceResumePolicy,
                                repository = model.repository, libraryStore = model.library, downloadStore = model.downloads,
                                communityRepository = model.community,
                                reviewRepository = model.reviews,
                                onBack = model::returnToMangaDetail, onRequestNotificationPermission = onRequestNotifications,
                                onChapterVisible = model::onChapterVisible,
                                onReadingProgress = model::onMangaReadingProgress,
                                onNearChapterEnd = model::prefetchNextChapter,
                                chaptersLoading = current.session.chaptersLoading,
                                chaptersError = current.session.chaptersError,
                                onRetryChapters = model::retryReadingChapters,
                                active = current.key == frame.key && sourceManagement == null && sourceResumeChoice == null,
                                onReadVariant = model::readReaderChapterVariant,
                                onQuickReadVariant = model::quickReadReaderChapterVariant,
                                onVerifiedSourceSwitch = { chapter, variant, index, fingerprint ->
                                    if (model.reading.value === current.session)
                                        model.verifiedReadReaderChapterVariant(chapter, variant, index, fingerprint)
                                },
                                onRescueSourceStandbys = { chapter, enabled ->
                                    if (model.reading.value === current.session) model.rescueReaderSourceStandbys(chapter, enabled)
                                },
                                canUndoSourceSwitch = sourceSwitchUndoAvailable,
                                onUndoSourceSwitch = model::undoReaderSourceSwitch,
                                sourceStandbys = sourceStandbys,
                                standbyAvailability = standbyAvailability,
                                nextChapterPreparation = nextChapterPreparation,
                                onRetryStandby = { chapter, variantId ->
                                    if (model.reading.value === current.session)
                                        model.retryReaderSourceStandby(current.session.manga, chapter, variantId)
                                },
                                onWarmSourceStandbys = { chapter, index, count, direction ->
                                    if (model.reading.value === current.session)
                                        model.warmReaderSourceStandbys(current.session.manga, chapter, index, count, direction)
                                },
                                onPrefetchPageFailed = { chapter, page ->
                                    if (model.reading.value === current.session)
                                        model.onPrefetchPageFailed(current.session.manga, chapter, page)
                                },
                                onCancelSourceStandbys = {
                                    if (model.reading.value === current.session) model.cancelReaderSourceStandbys()
                                },
                                sourceSwitchName = sourceOperation.targetSource,
                                desktopFindRequest = desktopFindRequest.takeIf { desktopFindOwner == current.key } ?: 0,
                                onDesktopFindHandled = { finishDesktopFind(current.key, it) },
                                onSetPreferredSource = model::preferBodySource,
                                onClearChapterSource = model::clearChapterSource,
                                onCancelSourceSelection = model::cancelSourceSelection,
                                sourceLoading = sourceOperation.loading, sourceError = sourceOperation.error,
                            )
                        } else Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                            contentAlignment = Alignment.Center) {
                            QuietLoading("正在打开漫画")
                        }
                    }
                    is Frame.Detail -> savedState.SaveableStateProvider(current.key) {
                        if (current.state.rankedWork != null) {
                            RankedWorkDetailScreen(current.state, repository = model.repository, onBack = model::closeDetail,
                                onSearch = model::searchRankedSources,
                                onUseSource = { workKey, manga ->
                                    selectedCover = null
                                    model.useRankedSource(workKey, manga)
                                },
                                onClearSource = model::clearRankedSource,
                                onConfirmSource = model::confirmRankedSource, onCancelPreview = model::cancelRankedSourcePreview,
                                active = current.key == frame.key && !currentBack.gesturing && !currentBack.completed,
                                wallpaper = {
                                    if (hasWallpaper) AppWallpaper(wallpaperStore, Modifier.fillMaxSize(),
                                        active = current.key == frame.key)
                                })
                        } else {
                        val downloadFlow = remember(model, current.state.manga.id) {
                            model.downloads.observeManga(current.state.manga.id)
                        }
                        val initialDownloads = remember(model, current.state.manga.id) {
                            model.downloads.entries.value.filter { it.manga.id == current.state.manga.id }
                        }
                        val downloads by downloadFlow.collectAsStateWithLifecycle(initialValue = initialDownloads)
                        val chapterPositions = rememberChapterPositions(current.state.manga, model.library,
                            active = current.key == frame.key)
                        val discussionWorks = if (restrictedMode) {
                            val linkRevision by model.unifiedChapters.revision.collectAsStateWithLifecycle()
                            val work = current.state.manga
                            val candidates = remember(work, profileInstalledSources, linkRevision) {
                                (listOf(work) + model.repository.confirmedLinkedWorks(work)).distinctBy { it.id }.mapNotNull { manga ->
                                    profileInstalledSources.firstOrNull { it.id == manga.sourceId }?.let { manga to it }
                                }
                            }
                            val loaded by produceState(emptyList<SourceCommentWork>(), candidates) {
                                value = emptyList()
                                supervisorScope {
                                    candidates.map { (manga, provider) -> async {
                                        try {
                                            val capabilities = model.repository.sourceCapabilities(provider.id)
                                            if (capabilities.supports(SourceFeature.COMMENTS))
                                                SourceCommentWork(manga, provider, capabilities.commentReplies) else null
                                        } catch (cancel: CancellationException) { throw cancel }
                                        catch (_: Exception) { null }
                                    } }.awaitAll().filterNotNull().let { value = it }
                                }
                            }
                            loaded.filter { (it.manga to it.source) in candidates }
                        } else emptyList()
                        CompositionLocalProvider(LocalWallpaperActive provides hasWallpaper) {
                            DetailScreen(
                                manga = current.state.manga, detail = current.state.detail,
                                desktopFindRequest = desktopFindRequest.takeIf { desktopFindOwner == current.key } ?: 0,
                                onDesktopFindHandled = { finishDesktopFind(current.key, it) },
                                repository = model.repository,
                                adultProfile = restrictedMode,
                                loading = current.state.loading, error = current.state.error,
                                reviews = current.state.reviews, reviewsLoading = current.state.reviewsLoading,
                                commentsAvailable = !restrictedMode || discussionWorks.isNotEmpty(),
                                sourceCommentsContent = if (restrictedMode && discussionWorks.isNotEmpty()) {
                                    { modifier, bottom, _, paneActive -> SourceCapabilityComments(model.repository,
                                        discussionWorks, modifier, bottom, paneActive && sourceDetailsId == null,
                                        profileAccountRevision, recoverProfileAccount) }
                                } else null,
                                isFavorite = current.state.manga.id in favoriteIds,
                                progress = history.firstOrNull { it.manga.id == current.state.manga.id },
                                chapterPositions = chapterPositions,
                                cloudProgress = copyProgress?.takeIf { it.mangaId == current.state.manga.id &&
                                    it.owner == account.profile?.username },
                                onAdoptCloudProgress = { openCopyComparison(current.state.manga.id) },
                                onRetryCloudProgress = { model.refreshCopyProgress(current.state.manga) },
                                onOpenTracking = if (!restrictedMode && current.state.manga.sourceUrl != dev.mangaflow.storage.DownloadStore.LOCAL_SOURCE_URL) ({
                                    model.services.mangaTracking.openWork(current.state.detail?.manga ?: current.state.manga,
                                        current.state.detail?.chapters.orEmpty())
                                    mangaTrackingOpen = true
                                }) else null,
                                preferredResumeChapter = adoptedResumeTargets[current.state.manga.id]
                                    ?.takeIf { it.accountOwner == account.profile?.username }
                                    ?.let { target -> current.state.detail?.chapters?.firstOrNull { it.id == target.chapterId } },
                                onContinuePreferred = { model.continuePreferredResume(current.state.manga) },
                                downloadEntries = downloads,
                                downloadPreparations = chapterPreparations,
                                loadVolumeCover = { chapter, refresh -> model.volumeCover(current.state.manga.id, chapter, refresh) },
                                volumeImageHeaders = { chapter -> model.repository.imageHeaders(chapterSourceMangaId(current.state.manga.id, chapter), chapter.id) },
                                onBack = model::closeDetail, onRetry = model::retryDetail,
                                onToggleFavorite = { model.toggleFavorite(current.state.manga) },
                                onFavoriteResult = { changed -> model.toggleFavorite(current.state.manga, changed) },
                                onRead = model::readChapter, onAuthor = { _, name ->
                                    model.closeDetail()
                                    changeSection(Section.DISCOVER)
                                    if (restrictedMode) {
                                        scopedBrowse.openSearch(SearchTarget.AUTHOR, name)
                                        searchExpanded = true
                                        desktopSearchRequest++
                                    } else {
                                        browseActions.setSearchTarget(SearchTarget.AUTHOR)
                                        browseActions.setQuery(name)
                                        searchExpanded = true
                                    }
                                },
                                onOriginal = { original ->
                                    if (!restrictedMode && original.path.isNotBlank()) {
                                        if (!copyExploreOpen) copyExploreReturnManga = current.state.manga
                                        model.copyExplore.openOriginal(original)
                                        copyExploreOpen = true
                                        selectedCover = null
                                        model.closeDetail()
                                    }
                                },
                                onReadVariant = model::readChapterVariant,
                                onSetPreferredSource = model::preferBodySource,
                                onClearChapterSource = model::clearChapterSource,
                                onSplitVariant = model::splitChapterSource,
                                onRelinkVariant = model::relinkChapterSource,
                                onManageSources = model::manageSources,
                                onCancelSourceSelection = model::cancelSourceSelection,
                                sourceLoading = sourceOperation.loading,
                                pendingSourceCount = sourceDiscovery[current.state.manga.id]?.values?.count {
                                    it.status == dev.mangaflow.data.SourceDiscoveryStatus.NEEDS_CONFIRMATION
                                } ?: 0,
                                sourcesChecking = sourceDiscovery[current.state.manga.id]?.values?.any {
                                    it.status in setOf(dev.mangaflow.data.SourceDiscoveryStatus.QUEUED,
                                        dev.mangaflow.data.SourceDiscoveryStatus.SEARCHING,
                                        dev.mangaflow.data.SourceDiscoveryStatus.RETRYING)
                                } == true,
                                sourceError = sourceOperation.error ?: sourceCatalogErrors[current.state.manga.id]
                                    ?.values?.takeIf { it.isNotEmpty() }?.joinToString("；"),
                                onTag = { manga, tag ->
                                    if (restrictedMode) {
                                        scopedBrowse.openSearch(SearchTarget.TAG, tags = listOf(dev.mangaflow.data.MangaTag(
                                            tag, "label:" + dev.mangaflow.data.normalizedBodySourceTitle(tag))))
                                    } else model.openTagSearch(manga, tag)
                                    tagSearchVisible = true
                                },
                                onRestart = model::restartChapter,
                                onContinue = model::continueReading,
                                onDownload = { chapter, route -> onRequestNotifications(); model.downloadChapter(chapter, route) },
                                onDownloadVariant = { chapter, variant, route ->
                                    onRequestNotifications()
                                    model.downloadChapterVariant(current.state.manga, chapter, variant, route)
                                },
                                onReviewMore = model::moreReviews, onReviewRetry = model::retryReviews,
                                onReviewMatch = model::matchReviews, onReviewRelink = model::relinkReviews,
                                loadReplies = model::reviewReplies,
                                active = current.key == frame.key && authorWorks == null && !tagSearchVisible &&
                                    sourceManagement == null && sourceResumeChoice == null,
                                wallpaper = {
                                    if (hasWallpaper) AppWallpaper(wallpaperStore, Modifier.fillMaxSize(),
                                        active = current.key == frame.key && authorWorks == null && !tagSearchVisible)
                                },
                            )
                        }
                        }
                    }
                    is Frame.Root -> {
                        val searchBackdrop = if (desktopRoot) desktopWorkspaceBackdrop else rememberHazeState()
                        val playerOwnsScreen = current.section == Section.ANIME && animeImmersive
                        var browseRoutesVisible by remember(current.key) { mutableStateOf(false) }
                        var searchPresent by remember { mutableStateOf(searchExpanded) }
                        val searchVisible = !animeMode && !galMode &&
                            (if (desktop) searchExpanded else searchExpanded || searchPresent)
                        val imeVisible = platformKind == PlatformKind.ANDROID && WindowInsets.ime.getBottom(LocalDensity.current) > 0
                        val showDirectRoutes = landscapeLauncher && !playerOwnsScreen && !imeVisible && when (current.section) {
                            Section.NOVEL, Section.GALGAME, Section.ANIME -> browseRoutesVisible
                            Section.DISCOVER -> !searchVisible
                            else -> true
                        }
                        val edgePlacement = cutoutPlacement.takeIf { showDirectRoutes }
                        val routes = if (showDirectRoutes) kayoLandscapeRoutes(
                            page = rootPage, owningModule = owningModule, destinations = profileSections,
                            useCutout = edgePlacement != null,
                            openModule = { module ->
                                rootTrail.cancelReplay()
                                if (animeMode && module != KayoHomeModule.ANIME) {
                                    model.services.anime.closePlayback()
                                    model.services.anime.closeDetail()
                                }
                                openHomeModule(module, startBranch = current.section == Section.HOME)
                            },
                            openSection = { next ->
                                rootTrail.cancelReplay()
                                changeSection(next)
                            },
                            openAnime = { destination ->
                                rootTrail.cancelReplay()
                                navigateAnime(destination)
                            },
                            openHistory = { recentReadingOpen = true },
                            openSearch = openWorkspaceSearch,
                            goBack = {
                                when {
                                    desktop && desktopHistoryBack != null -> desktopHistoryBack()
                                    !desktop && windowHistoryBack != null -> windowHistoryBack()
                                    previousSection != null -> revisitRoot(-1)
                                    else -> goHome()
                                }
                            },
                        ) else null
                        val dock = routes?.let { kayoDockLayout(window, it, edgePlacement, desktopNavigationMode) }
                        CompositionLocalProvider(LocalCutoutRoutes provides edgePlacement, LocalLandscapeDock provides dock?.placement) {
                        val rootWallpaperActive = current.key == frame.key && !recentReadingOpen && !tagSearchVisible
                        val chromeDensity = LocalDensity.current
                        val chromeInsets = screenFitContentInsets().asPaddingValues()
                        val chromeTopInset = chromeInsets.calculateTopPadding()
                        val discoveryBackground = browseActions.browseBackground(browse)
                        val displayedDiscovery = if (!browse.isSearch) browse else discoveryBackground
                        val discoveryModes = DiscoveryMode.entries
                        val discoveryLabels = discoveryModes.map { if (restrictedMode && it == DiscoveryMode.RANKING) "榜单" else it.label }
                        val rankingPage = !restrictedMode && displayedDiscovery.mode == DiscoveryMode.RANKING
                        val rankingExpanded = rankingPage && !landscapeTools
                        var rankFiltersOpen by remember(current.profile) { mutableStateOf(false) }
                        var retainedRankingState by remember { mutableStateOf(displayedDiscovery) }
                        SideEffect { if (rankingExpanded) retainedRankingState = displayedDiscovery }
                        var rankingEmphasis by remember { mutableStateOf<State<Float>?>(null) }
                        var rankingAnchor by remember { mutableStateOf(Rect.Zero) }
                        var chromeHeightPx by remember(current.section, chromeDensity, chromeTopInset) {
                            mutableIntStateOf(with(chromeDensity) { (48.dp + chromeTopInset).roundToPx() })
                        }
                        val discoveryTabFontSize = if (landscapeTools) 12.sp else 14.sp
                        val discoveryTabsWidth = if (landscapeTools) destinationTabsWidth(discoveryLabels) + 8.dp
                        else with(chromeDensity) {
                            val labelSlot = maxOf(52.dp, discoveryTabFontSize.toDp() * 2 + 24.dp)
                            labelSlot * discoveryModes.size + 8.dp
                        }
                        val discoveryArtwork = current.section == Section.DISCOVER && discoveryArtworkVisible
                        val artworkChrome = discoveryArtwork && (!desktop || !searchVisible)
                        val sceneBacking = when {
                            discoveryArtwork -> DiscoverySceneBase
                            current.section == Section.ANIME && animeArtworkVisible -> DiscoverySceneBase
                            current.section == Section.NOVEL && novelSceneVisible -> NovelSceneGround
                            else -> null
                        }
                        val phoneChromeInset = if (!desktop && current.section == Section.DISCOVER && landscapeWindow)
                            discoverySceneGutter(window.value.width) else 8.dp
                        val desktopSearchContent = !animeMode && !galMode && desktop && searchExpanded && (restrictedMode || browse.query.isNotBlank() ||
                            browse.selectedTags.isNotEmpty() || browse.searchTarget == SearchTarget.TAG || copyGroupSearch)
                        var searchForeground by remember { mutableStateOf<State<Float>?>(null) }
                        val chromeReady by remember {
                            derivedStateOf { desktop || !searchExpanded && (searchForeground?.value ?: 0f) <= .02f }
                        }
                        val rootActive = current.key == frame.key && !drawerVisible && !rootHandoff && !recentReadingOpen && authorWorks == null && !tagSearchVisible &&
                            !lanReadingSyncOpen && !mangaTrackingOpen &&
                            !currentBack.gesturing && !currentBack.completed
                        val discoveryInputActive = rootActive && !shellOverlayOpen && !rankFiltersOpen
                        val rankingFilterReady = current.section == Section.DISCOVER && landscapeTools &&
                            rootActive && !shellOverlayOpen && chromeReady && !searchVisible && rankingPage
                        LaunchedEffect(rankingFilterReady) { if (!rankingFilterReady) rankFiltersOpen = false }
                        val closeSearch: () -> Unit = {
                            keyboard?.hide()
                            focus.clearFocus(force = true)
                            searchExpanded = false
                            if (retainAndroidSearch) androidSearchReturnedFromDetail = false
                            if (desktop) browseActions.suspendBrowseSearch() else browseActions.clearSearch()
                        }
                        val toolsFocus = remember(current.key) { FocusRequester() }
                        var returnToolsFocus by remember(current.key) { mutableStateOf(false) }
                        val inputMode = LocalInputModeManager.current
                        val desktopKeyboard = LocalDesktopKeyboardFocus.current
                        val toolsWindow = LocalWindowInfo.current
                        fun usingKeys() = desktopKeyboard?.value ?: (inputMode.inputMode == InputMode.Keyboard)
                        LaunchedEffect(drawerVisible, drawerAction, shellOverlayOpen, rootActive) {
                            if (returnToolsFocus && !drawerVisible && drawerAction == null) {
                                if (rootActive && !shellOverlayOpen) {
                                    withFrameNanos { }
                                    if (usingKeys() && toolsWindow.isWindowFocused) runCatching { toolsFocus.requestFocus() }
                                }
                                returnToolsFocus = false
                            }
                        }
                        val openNavigation: () -> Unit = {
                            returnToolsFocus = usingKeys()
                            if (!animeMode) closeSearch()
                            model.cancelLibraryReading()
                            drawerAction = DrawerAction(DrawerValue.Open)
                        }
                        // The backdrop reaches every edge; only foreground controls
                        // consume the system/cutout safe area.
                        Box(Modifier.fillMaxSize()) {
                        // The persistent lower source holds the real media; foreground page
                        // sources and headers sample it without owning the player lifecycle.
                        if (!desktopRoot) Box(Modifier.fillMaxSize().mangaHazeSource(searchBackdrop, zIndex = -1f)
                            .background(sceneBacking ?: MaterialTheme.colorScheme.background)) {
                            if (!playerOwnsScreen && hasWallpaper && sceneBacking == null &&
                                current.section != Section.HOME && current.section != Section.GALGAME) {
                                AppWallpaper(wallpaperStore, Modifier.fillMaxSize(), active = rootWallpaperActive,
                                    underCatalogue = current.section.usesCatalogueVeil &&
                                        !(current.section == Section.DISCOVER && landscapeTools && displayedDiscovery.items.isEmpty()))
                            }
                        }
                        val contentBounds = when {
                            playerOwnsScreen || landscapeTools || current.section == Section.GALGAME || current.section == Section.HOME -> Modifier
                            desktop && landscapeWindow && (current.section == Section.ANIME || current.section == Section.NOVEL ||
                                current.section == Section.DISCOVER && !searchVisible) -> Modifier
                            desktop && current.section == Section.DISCOVER -> Modifier.desktopBrowseWidth(window)
                            desktop || current.section == Section.ANIME ->
                                Modifier.widthIn(max = MangaLayout.DesktopWorkspaceWidth)
                            else -> Modifier.widthIn(max = when (current.section) {
                                Section.SETTINGS -> MangaLayout.SettingsWidth
                                Section.ACCOUNT -> MangaLayout.AccountWidth
                                Section.DOWNLOADS -> MangaLayout.ListWidth
                                else -> MangaLayout.BrowseWidth
                            })
                        }
                        // The rank affordance has a reserved slot so the navigation rail and search never move.
                        val landscapeRankSlot = landscapeTools && !restrictedMode
                        val hasRecentAction = dock != null || restrictedMode || ordinaryHistory.isNotEmpty()
                        val discoveryActionsWidth = (if (hasRecentAction) 88.dp else 44.dp) +
                            (if (landscapeRankSlot) 44.dp else 0.dp) + 16.dp
                        val stackHeaderBelow = if (desktop || current.section != Section.DISCOVER) null else {
                            val direction = LocalLayoutDirection.current
                            val sideInsets = chromeInsets.calculateLeftPadding(direction) + chromeInsets.calculateRightPadding(direction)
                            val menuSlot = if (dock == null) 56.dp else 6.dp
                            phoneChromeInset * 2 + sideInsets + menuSlot + discoveryTabsWidth + discoveryActionsWidth
                        }
                        val keepLandscapeControlsClear = (landscapeTools || dock != null) &&
                            when (current.section) {
                                Section.BOARDS, Section.LIBRARY, Section.DOWNLOADS,
                                Section.ACCOUNT, Section.SETTINGS -> true
                                else -> false
                            }
                        val interactiveInsets = if (keepLandscapeControlsClear)
                            Modifier.windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Horizontal))
                        else Modifier
                        CatalogueViewport(Modifier
                            .screenFitViewport().then(interactiveInsets)
                            .then(contentBounds).fillMaxSize().align(Alignment.TopCenter).graphicsLayer {
                            // Only the incoming foreground settles; the real backdrop never disappears.
                            alpha = rootOpacity.value
                            translationY = ((1f - rootOpacity.value) / (1f - MangaMotion.RootEntryAlpha))
                                .coerceIn(0f, 1f) * 6.dp.toPx()
                        }.motionInputGate(!rootHandoff), stackHeaderBelow) { discoveryStacked ->
                            val discoveryTabHeight = if (landscapeTools) destinationTabsHeight() else with(chromeDensity) {
                                val lines = if (!artworkChrome && fontScale > 1.3f) 2.6f else 1.3f
                                maxOf(44.dp, discoveryTabFontSize.toDp() * lines + 16.dp)
                            }
                            val discoveryChromeBase = (if (discoveryStacked) 44.dp + 4.dp + discoveryTabHeight
                                else maxOf(44.dp, discoveryTabHeight)) + 4.dp + chromeTopInset
                            val chromePadding = (if (desktop) with(chromeDensity) { chromeHeightPx.toDp() }
                            else if (current.section == Section.DISCOVER) {
                                // Recommendation/update content must not follow the old ranking
                                // subbar's exit measurement or a first-frame header estimate.
                                if (rankingExpanded) maxOf(discoveryChromeBase, with(chromeDensity) { chromeHeightPx.toDp() })
                                else discoveryChromeBase
                            } else with(chromeDensity) { chromeHeightPx.toDp() }) + HeaderContentGap
                            val hasUpdate = update.phase in setOf(UpdatePhase.AVAILABLE, UpdatePhase.READY)
                            val inlineNavigation: @Composable () -> Unit = {
                                if (!desktopNavigationVisible) Box {
                                    val showUpdate = hasUpdate && current.section == Section.DISCOVER
                                    val label = when {
                                        moduleShortcuts.isNotEmpty() -> "分区与工具"
                                        useKayoNavigation -> "工具"
                                        else -> "打开导航"
                                    }
                                    val description = if (showUpdate) "$label，有新版本" else label
                                    val homeInteraction = if (current.section == Section.HOME) remember { MutableInteractionSource() } else null
                                    val target = if (current.section == Section.HOME) {
                                        kayoHomeFocusTarget(KayoHomeToolsFocus,
                                            rootActive && !shellOverlayOpen && libraryOpening == null, openNavigation,
                                            interaction = homeInteraction)
                                    } else Modifier
                                    MotionIconButton(modifier = Modifier.size(if (current.section == Section.HOME) 48.dp else 44.dp)
                                        .focusRequester(toolsFocus).then(target),
                                        tooltip = description, interactionSource = homeInteraction,
                                        onClick = openNavigation) {
                                        Icon(if (useKayoNavigation) Icons.Outlined.Apps else Icons.Outlined.Menu,
                                            description, Modifier.size(if (landscapeTools) 17.dp else 22.dp),
                                            tint = if (artworkChrome) DiscoverySceneInk else androidx.compose.material3.LocalContentColor.current)
                                    }
                                    if (showUpdate) Box(
                                        Modifier.align(Alignment.TopEnd).padding(if (landscapeTools) 10.dp else 8.dp)
                                            .size(if (landscapeTools) 4.dp else 5.dp)
                                            .background(if (artworkChrome) DiscoverySceneInk else MaterialTheme.colorScheme.onSurface,
                                                CircleShape))
                                }
                            }
                            val navigation = if (dock != null || current.section == Section.DISCOVER && landscapeLauncher && searchVisible) EdgeHostedNavigation else inlineNavigation
                            val toolbar: @Composable (@Composable () -> Unit) -> Unit = { actions ->
                            Row(Modifier.padding(horizontal = 4.dp).height(44.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                actions()
                            }
                            }
                            val rootCapturesBackground = current.section == Section.SETTINGS ||
                                current.section == Section.ACCOUNT && restrictedMode
                            Box(Modifier.fillMaxSize().then(if (rootCapturesBackground)
                                Modifier.mangaHazeSource(searchBackdrop)
                                else Modifier)) {
                                // The full backdrop includes the pixels beneath the menu button.
                                // Settings reserves chrome inside its scrolling content, so it
                                // can pass beneath the floating header without an inset clip.
                                Box(Modifier.fillMaxSize().desktopSectionArrival(current.profile,
                                    desktopSections.indexOfFirst { it.section == current.section && !it.experience },
                                    available = desktopNavigationVisible && !rootHandoff && !playerOwnsScreen)) {
                                // Discovery retains its own complete per-query grid keys. Replacing
                                // this host for every feed/filter discarded its in-flight UI state.
                                savedState.SaveableStateProvider(current.key) {
                                when (current.section) {
                                    Section.HOME -> {
                                        val homeActive = rootActive && !shellOverlayOpen && libraryOpening == null
                                        val scopedHomeState by scopedBrowse.state.collectAsStateWithLifecycle()
                                        val homeRecords = kayoHomeRecords(galContext, galLibrary.value, model, history,
                                            historyReady, privateSourceIds, discoveryBackground, scopedBrowse.browseBackground(scopedHomeState))
                                        val homeWorks = remember(homeRecords) {
                                            (homeRecords.items.take(4) + homeRecords.recent.take(6) +
                                                homeRecords.recommendations.take(4) + homeRecords.items)
                                                .distinctBy { it.module to it.targetId }
                                        }
                                        KayoHomeScreen(items = homeWorks, loading = homeRecords.loading, mangaRepository = model.repository,
                                            active = homeActive, returnRequest = homeReturnRequest,
                                            onOpen = { item -> if (homeActive) openHomeModule(item.module, item) },
                                            modifier = Modifier.fillMaxSize().motionInputGate(homeActive),
                                            artworkRequest = { item ->
                                                remember(galContext, item.key, item.artworkUrl, item.artworkSource) {
                                                    val art = item.artworkUrl
                                                    if (art.isNullOrBlank() || item.manga != null) null else {
                                                        val request = ImageRequest.Builder(imagePlatformContext(galContext))
                                                        when (item.module) {
                                                            KayoHomeModule.ANIME -> request.animeArtwork(art, item.artworkSource).build()
                                                            KayoHomeModule.NOVEL -> item.artworkSource?.let {
                                                                request.data(art).sourceNetwork(novelRouteId(it)).build()
                                                            }
                                                            KayoHomeModule.GALGAME -> request.data(art).build()
                                                            else -> null
                                                        }
                                                    }
                                                }
                                            },
                                            moduleBar = { layout ->
                                                KayoHomeOverview(homeRecords.recent, active = homeActive, loading = homeRecords.loading,
                                                    unavailable = homeRecords.unavailable,
                                                    layout = layout,
                                                    onOpenModule = { module -> if (homeActive) openHomeModule(module) })
                                            },
                                            externalRoutes = dock != null,
                                            navigation = if (desktopNavigationVisible || dock != null) null else navigation)
                                    }
                                    Section.DISCOVER -> {
                                        val gallery: @Composable () -> Unit = {
                                            val sourceControls = if (restrictedMode) scopedBrowse.controls.collectAsStateWithLifecycle().value else null
                                            val retrySourceFilters: (() -> Unit)? = if (!browse.isSearch && sourceControls?.error != null &&
                                                !sourceControls.loading) scopedBrowse::refresh else null
                                            DiscoverScreen(
                                                state = browse, repository = model.repository,
                                                discoverColumns = if (platformKind == PlatformKind.DESKTOP)
                                                    preferences.desktopDiscoverColumns else preferences.discoverColumns,
                                                updateColumns = if (platformKind == PlatformKind.DESKTOP)
                                                    preferences.desktopUpdateColumns else preferences.updateColumns,
                                                onDiscoverColumnsChange = { columns ->
                                                    val current = model.library.preferences.value
                                                    model.library.updatePreferences(if (platformKind == PlatformKind.DESKTOP)
                                                        current.copy(desktopDiscoverColumns = columns) else current.copy(discoverColumns = columns))
                                                },
                                                onUpdateColumnsChange = { columns ->
                                                    val current = model.library.preferences.value
                                                    model.library.updatePreferences(if (platformKind == PlatformKind.DESKTOP)
                                                        current.copy(desktopUpdateColumns = columns) else current.copy(updateColumns = columns))
                                                },
                                                backgroundState = discoveryBackground,
                                                searchExpanded = if (desktop) false else searchVisible,
                                                searchBackdrop = searchBackdrop,
                                                backgroundInParent = true,
                                                contentTopPadding = chromePadding,
                                                active = discoveryInputActive && (!desktop || !searchVisible),
                                                canAutoAdvance = discoveryInputActive && !searchVisible,
                                                onRefresh = browseActions::refresh,
                                                onRetry = browseActions::retryBrowse, onMore = browseActions::loadMore,
                                                prepareNextPage = if (restrictedMode) null else model::prepareDiscoveryPage,
                                                onManageSources = if (restrictedMode) manageProfileSources else null,
                                                onExplore = if (restrictedMode) null else {
                                                    {
                                                        selectedCover = null
                                                        copyExploreReturnManga = null
                                                        copyExploreOpen = true
                                                        searchExpanded = false
                                                    }
                                                },
                                                adultProfile = restrictedMode,
                                                sourceControls = if (restrictedMode) { { paneActive, onPresence ->
                                                    SourceCapabilityBrowseControls(scopedBrowse,
                                                        model.repository, manageProfileSources, { id -> sourceDetailsManga = null; sourceDetailsId = id }, model.starterSources,
                                                        backdrop = searchBackdrop, active = paneActive && !searchVisible,
                                                        onSearchTag = openScopedTagSearch, onPresenceChange = onPresence,
                                                        onOpenSourceAccount = recoverProfileAccount, compactHomeToolbar = true)
                                                } } else null,
                                                onRetrySourceFilters = retrySourceFilters,
                                                onArtworkVisibility = { shown -> discoveryArtworkVisible = shown },
                                                onOpen = { model.openManga(it) },
                                                isFavorite = { manga -> manga.id in favoriteIds },
                                                onToggleFavorite = model::toggleFavorite,
                                            )
                                        }
                                        if (desktop) DesktopDiscoveryWorkspace(desktopSearchContent, browse = gallery, results = {
                                            BoxWithConstraints(Modifier.fillMaxSize().padding(top = chromePadding)
                                                .mangaHazeSource(searchBackdrop)) {
                                                DiscoverySearchResults(
                                                    state = browse, expanded = true, active = discoveryInputActive,
                                                    sourceControls = if (restrictedMode) { { onPresence -> SourceCapabilityBrowseControls(scopedBrowse,
                                                        model.repository, manageProfileSources, { id -> sourceDetailsManga = null; sourceDetailsId = id }, model.starterSources,
                                                        backdrop = searchBackdrop, active = discoveryInputActive, onSearchTag = openScopedTagSearch,
                                                        onPresenceChange = onPresence, inSearch = true,
                                                        onOpenSourceAccount = recoverProfileAccount) } } else null,
                                                    maxHeight = maxHeight, repository = model.repository,
                                                    backdrop = searchBackdrop, scopeInToolbar = true, translationGroupAvailable = !restrictedMode,
                                                    recentCopyGroupTerms = if (copyGroupEnabled) copyGroupTerms else emptyList(),
                                                    onCopyGroupTerm = if (copyGroupEnabled) model::chooseRecentCopyGroupTerm else null,
                                                    onClearCopyGroupTerms = if (copyGroupEnabled) model::clearRecentCopyGroupTerms else null,
                                                    desktopMainContent = true, onEditQuery = { desktopSearchRequest++ },
                                                    desktopActions = { manga -> listOf(
                                                        DesktopMenuAction("详情与目录", icon = Icons.Outlined.ViewList, onClick = {
                                                            if (copyGroupEnabled) model.noteCopyGroupResultOpened(manga)
                                                            model.openManga(manga)
                                                        }),
                                                        desktopShelfAction(manga.id in favoriteIds) { model.toggleFavorite(manga) },
                                                    ) },
                                                    onRetry = browseActions::retryBrowse, onMore = browseActions::loadMore,
                                                    onTarget = browseActions::setSearchTarget, onTag = browseActions::toggleSearchTag,
                                                    onRetryTags = browseActions::retrySearchTags,
                                                    onOpen = { manga ->
                                                        if (copyGroupEnabled) model.noteCopyGroupResultOpened(manga)
                                                        keyboard?.hide()
                                                        focus.clearFocus(force = true)
                                                        model.openManga(manga)
                                                    },
                                                )
                                            }
                                        }) else gallery()
                                    }
                                    Section.NOVEL -> NovelWorkspace(
                                        services = model.services.novels, tracking = model.services.novelTracking,
                                        readingActivity = model.services.novelReadingActivity,
                                        onOpenLanSync = { lanReadingSyncOpen = true },
                                        onManageTrackingAccounts = {
                                            model.services.mangaTracking.openWork(null)
                                            mangaTrackingOpen = true
                                        },
                                        onOpenCopyAccount = { changeSection(Section.ACCOUNT) },
                                        active = rootActive,
                                        backRequest = novelBackRequest, searchRequest = novelSearchRequest, findRequest = novelFindRequest,
                                        navigation = navigation, onNestedBackChange = { novelNestedBack = it },
                                        onBrowseRoutesVisible = { browseRoutesVisible = it },
                                        onArtworkVisibility = { shown -> novelArtworkVisible = shown },
                                        onSceneVisibility = { shown -> novelSceneVisible = shown },
                                        onFindAvailable = { novelFindAvailable = it },
                                        homeResumeBookKey = homeRequest?.takeIf { it.module == KayoHomeModule.NOVEL }?.targetId,
                                        onHomeResumeConsumed = { if (homeRequest?.module == KayoHomeModule.NOVEL) homeRequest = null },
                                        onExitHomeResume = { revisitRoot(-1) },
                                    )
                                    Section.GALGAME -> GalgameWorkspace(
                                        library = galLibrary.value,
                                        onNavigate = { drawerAction = DrawerAction(DrawerValue.Open) },
                                        searchRequest = galSearchRequest, active = rootActive,
                                        modifier = Modifier.fillMaxSize(),
                                        homeGameId = homeRequest?.takeIf { it.module == KayoHomeModule.GALGAME }?.targetId,
                                        onHomeGameConsumed = { if (homeRequest?.module == KayoHomeModule.GALGAME) homeRequest = null },
                                        onExitToParent = { revisitRoot(-1) },
                                        onNestedBackChange = { galNestedBack = it },
                                        onBrowseRoutesVisible = { browseRoutesVisible = it },
                                    )
                                    Section.ANIME -> AnimeWorkspace(
                                        controller = model.services.anime,
                                        backdrop = searchBackdrop, navigation = navigation, active = rootActive,
                                        navigationVisible = !desktopNavigationVisible && dock == null,
                                        searchRequest = animeSearchRequest, backRequest = animeBackRequest,
                                        browseRequest = animeBrowseRequest, onBrowseRequestConsumed = { animeBrowseRequest = 0 },
                                        requestedDestination = animeRequestedDestination,
                                        navigationRequest = animeNavigationRequest,
                                        homeResumeId = homeRequest?.takeIf { it.module == KayoHomeModule.ANIME }?.targetId,
                                        onHomeResumeConsumed = { if (homeRequest?.module == KayoHomeModule.ANIME) homeRequest = null },
                                        onDestinationChange = {
                                            if (it != AnimeWorkspaceDestination.SOURCES) animeDestinationName = it.name
                                            it.desktopPage()?.let { page ->
                                                if (current.key == frame.key) rootTrail.arrive(
                                                    RootPage(ContentProfile.ANIME, Section.ANIME, page), replaceAnimeTab = !desktop)
                                            }
                                        },
                                        onNestedBackChange = { animeNestedBack = it },
                                        onBrowseRoutesVisible = { browseRoutesVisible = it },
                                        onArtworkVisibility = { shown -> animeArtworkVisible = shown },
                                        onPlaybackVisibility = { animeImmersive = it },
                                        onOpenMangaDownloads = {
                                            model.services.anime.closePlayback()
                                            drawerAction = DrawerAction(DrawerValue.Closed, Section.DOWNLOADS, ContentProfile.ORDINARY)
                                        },
                                    )
                                    Section.BOARDS -> {
                                        if (restrictedMode) Box(Modifier.fillMaxSize()) {
                                            Box(Modifier.fillMaxSize().padding(top = chromePadding)) {
                                                EmptyMessage("当前范围暂无站点榜单", "已接入的站点尚不提供此内容范围的榜单。")
                                            }
                                            PageTitleHeader("漫画榜单", searchBackdrop, navigation,
                                                modifier = Modifier.align(Alignment.TopCenter)
                                                    .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Top))
                                                    .padding(horizontal = 8.dp, vertical = 2.dp))
                                        } else SiteRankingsScreen(
                                            controller = model.siteRankings, backdrop = searchBackdrop,
                                            navigation = navigation, active = rootActive,
                                            onOpen = model::openRankedWork, onInspect = model::inspectRankedWork,
                                        )
                                    }
                                    Section.LIBRARY -> LibraryScreen(
                                        cloudFavorites = if (!restrictedMode && account.profile != null) {
                                            if (copyShelfSync.owner == account.profile?.username && copyShelfSync.favoritesReady)
                                                copyShelfSync.cloudFavorites else account.favorites
                                        } else emptyList(),
                                        cloudMetadata = copyShelfRemote.items.takeIf {
                                            !restrictedMode && copyShelfRemote.owner == account.profile?.username
                                        }.orEmpty(),
                                        cloudLoading = !restrictedMode && account.profile != null &&
                                            (copyShelfSync.checking || account.favoritesLoading),
                                        cloudHasMore = !restrictedMode && account.profile != null &&
                                            !copyShelfSync.favoritesReady && account.favoritesHasMore,
                                        cloudError = copyShelfSync.favoritesError ?: account.favoritesError,
                                        cloudComplete = restrictedMode || account.profile == null ||
                                            copyShelfSync.owner == account.profile?.username && copyShelfSync.favoritesReady,
                                        onAddCloudFavorite = if (restrictedMode || account.profile == null) null
                                            else model::addCloudMangaToLibrary,
                                        onMoreCloudFavorites = model::moreCloudFavorites,
                                        onRefreshCloudFavorites = {
                                            model.refreshCloudFavorites()
                                            model.copyShelfSync.checkInBackground()
                                            model.refreshCopyShelfMetadata()
                                        },
                                        preferredResumeTargets = if (restrictedMode) emptyMap() else
                                            adoptedResumeTargets.filterValues { it.accountOwner == account.profile?.username },
                                        copySyncState = copyShelfSync.takeIf { !restrictedMode &&
                                            account.profile != null && it.owner == account.profile?.username },
                                        onCopySync = if (restrictedMode) null else {
                                            { if (account.profile == null) changeSection(Section.ACCOUNT) else openCopyComparison() }
                                        },
                                        onImportCopy = if (restrictedMode) null else {
                                            { openCopyComparison() }
                                        },
                                        onOpenAccount = if (restrictedMode) { { openProfileAccount(null) } }
                                            else { { changeSection(Section.ACCOUNT) } },
                                        copyShelfAvailable = !restrictedMode,
                                        adultProfile = restrictedMode,
                                        siteSources = if (restrictedMode) profileSiteSources.filter { it.id in privateSourceIds && it in profileInstalledSources }
                                            else emptyList(),
                                        siteAccountRevision = profileAccountRevision,
                                        requestedSite = profileSiteRequest.takeIf { restrictedMode },
                                        onSiteRequestHandled = { profileSiteRequest = null },
                                        onOpenSiteAccount = recoverProfileAccount,
                                        onAddSiteFavorite = { manga ->
                                            if (restrictedMode && manga.sourceId in privateSourceIds && model.library.ready.value)
                                                model.library.mergeFavorites(listOf(manga))
                                        },
                                        siteSyncStates = if (restrictedMode) siteSyncSnapshots.mapValues { it.value.value } else emptyMap(),
                                        onAdultProgressSync = if (restrictedMode) ({ adultProgressOpen = true }) else null,
                                        onSiteSync = if (restrictedMode) {
                                            { id -> shelfSyncSource = id; model.services.adultShelfSync[id]?.check() }
                                        } else null,
                                        favorites = ordinaryFavorites, history = ordinaryHistory,
                                        libraryStore = model.library, onOpenPageCollection = model::openPageCollection,
                                        repository = model.repository, opening = libraryOpening, active = rootActive && !shellOverlayOpen,
                                        backdrop = searchBackdrop, navigation = navigation, toolbar = toolbar,
                                        backgroundInParent = true,
                                        onOpen = model::readFromLibrary, onDetails = { model.openManga(it) },
                                        onContinue = model::continueReading,
                                        onRemoveFavorite = model::removeFavorite,
                                        onRemoveHistory = model::removeHistory,
                                        onDiscover = { changeSection(Section.DISCOVER) },
                                        onRetryOpen = model::retryLibraryReading, onCancelOpen = model::cancelLibraryReading,
                                        includedSourceIds = profileIncludes, excludedSourceIds = profileExcludes,
                                    )
                                    Section.DOWNLOADS -> DownloadsScreen(store = model.downloads, repository = model.repository, onRead = model::openDownload,
                                        adultProfile = restrictedMode,
                                        onRetry = model::retryDownload, onDetails = model::openManga,
                                        onRetryUsingLatestRoute = model::retryDownloadUsingLatestRoute,
                                        onRefreshForQueue = model::refreshDownloadForQueue,
                                        onRetryForQueue = model.downloads::retryCommand,
                                        backdrop = searchBackdrop, navigation = navigation, toolbar = toolbar,
                                        backgroundInParent = true,
                                        active = rootActive && !shellOverlayOpen && !searchVisible, refreshingIds = refreshingDownloads,
                                        chapterFindRequest = downloadFindRequest,
                                        onChapterFindAvailable = { available ->
                                            if (current.key == frame.key) downloadFindAvailable = available
                                        },
                                        history = ordinaryHistory, excludedSourceIds = profileExcludes,
                                        includedSourceIds = profileIncludes,
                                        preparations = chapterPreparations,
                                        onCancelPreparation = model::cancelChapterPreparation,
                                        onRetryPreparation = model::retryChapterPreparation,
                                        onRetryPreparationUsingLatestRoute = model::retryChapterPreparationUsingLatestRoute)
                                    Section.ACCOUNT -> if (restrictedMode) ContentProfileAccountScreen(
                                        repository = model.repository,
                                        sources = profileInstalledSources,
                                        active = rootActive, onSources = manageProfileSources,
                                        onSessionChange = profileSourceChanged,
                                        initialSourceId = profileAccountTarget,
                                        onOpenShelf = { id -> profileSiteRequest = id; changeSection(Section.LIBRARY) },
                                        onInspect = { id -> sourceDetailsManga = null; sourceDetailsId = id },
                                        contentTopPadding = chromePadding,
                                    ) else AccountScreen(
                                        state = displayedAccount, repository = model.repository,
                                        active = rootActive && !searchVisible,
                                        backdrop = searchBackdrop, navigation = navigation,
                                        onSearch = if (desktop && !useKayoNavigation && !desktopNavigationVisible) openWorkspaceSearch else null,
                                        localFavorites = ordinaryFavorites, localHistory = ordinaryHistory,
                                        chapterHistoryRevision = accountChapterHistoryRevision,
                                        readChapterProgress = { mangaId, chapterId ->
                                            withContext(Dispatchers.IO) {
                                                model.library.awaitReady()
                                                model.library.progressFor(mangaId, chapterId)
                                            }
                                        },
                                        onAddToLibrary = model::addCloudMangaToLibrary, onContinueLocal = model::continueReading,
                                        onRefreshFavorites = {
                                            model.copyShelfSync.check()
                                            model.refreshCopyShelfMetadata()
                                        }, onRefreshHistory = model::refreshCloudHistory,
                                        cloudMetadata = copyShelfRemote.takeIf { it.owner == account.profile?.username }?.items.orEmpty(),
                                        metadataLoading = copyShelfRemote.loading,
                                        metadataError = copyShelfRemote.error,
                                        onRetryMetadata = model::refreshCopyShelfMetadata,
                                        onOpenSync = { openCopyComparison() },
                                        onGoShelf = { changeSection(Section.LIBRARY) },
                                        onLoginWithPassword = model::loginWithPassword,
                                        onBeginWebsiteLogin = model::beginWebsiteLogin,
                                        onCancelWebsiteLogin = model::cancelWebsiteLogin,
                                        onWebsiteCredential = model::loginWithWebsiteToken,
                                        onCancelLogin = model::cancelAccountLogin,
                                        onLogout = model::logout,
                                        onRefresh = model::refreshAccount,
                                        onMoreFavorites = model::moreCloudFavorites, onMoreHistory = model::moreCloudHistory,
                                        onOpen = { model.openManga(it) }, onContinue = model::continueCloudHistory,
                                        onSetFavorite = model::setCloudFavorite,
                                        onRetrySync = model::retryAccountSync,
                                    )
                                    Section.SETTINGS -> SettingsScreen(model.updates, model.library, onRequestNotifications,
                                        desktopFindRequest = settingsFindRequest,
                                        compactLandscape = compactLandscape,
                                        appearancePreview = if (current.profile == profileKey && !animeMode && !galMode) {
                                            ordinaryHistory.firstOrNull { it.manga.coverUrl.isNotBlank() }?.manga
                                                ?: ordinaryFavorites.firstOrNull { it.coverUrl.isNotBlank() }
                                        } else null,
                                        openWebDavSettings = openWebDavSettings,
                                        onWebDavSettingsOpened = { openWebDavSettings = false },
                                        onWebDavSettingsClosed = {
                                            if (restrictedMode) { changeSection(Section.LIBRARY); adultProgressOpen = true }
                                        },
                                        clearBrowseCache = model::clearBrowseCache, clearMetadataCache = model::clearMetadataCache,
                                        contentTopPadding = chromePadding,
                                        sourceBackdrop = searchBackdrop, sourceRegistry = model.bodySources,
                                        sourcePlugins = model.sourcePlugins, sourceRepository = model.repository,
                                        onOpenBodySources = if (useKayoNavigation) ({
                                            if (restrictedMode) profileSourcesOpen = true else sourceSettingsOpen = true
                                        }) else null,
                                        animeController = model.services.anime,
                                        onBrowseAnime = { provider ->
                                            model.services.anime.closePlayback()
                                            model.services.anime.closeDetail()
                                            model.services.anime.configureDiscovery(dev.mangaflow.anime.AnimeDiscoveryTab.RANKING,
                                                dev.mangaflow.anime.AnimeDiscoveryQuery(provider = provider,
                                                    order = when (provider) {
                                                        dev.mangaflow.anime.AnimeDiscoveryProvider.DOUBAN -> dev.mangaflow.anime.AnimeDiscoveryOrder.POPULARITY
                                                        dev.mangaflow.anime.AnimeDiscoveryProvider.BANGUMI -> dev.mangaflow.anime.AnimeDiscoveryOrder.RANK
                                                        dev.mangaflow.anime.AnimeDiscoveryProvider.ANILIST -> dev.mangaflow.anime.AnimeDiscoveryOrder.TRENDING
                                                    }))
                                            animeBrowseRequest++
                                            changeSection(Section.ANIME)
                                        },
                                        active = rootActive && !searchVisible,
                                        onOpenDownloads = {
                                            drawerAction = DrawerAction(DrawerValue.Closed, Section.DOWNLOADS,
                                                if (contentProfile == ContentProfile.RESTRICTED) ContentProfile.RESTRICTED else ContentProfile.ORDINARY)
                                        },
                                        onOpenLanReadingSync = if (!restrictedMode) ({ lanReadingSyncOpen = true }) else null,
                                        lanReadingConflictCount = if (!restrictedMode) lanReadingSyncState.conflicts.size else 0,
                                        onOpenMangaTracking = if (!restrictedMode) ({
                                            model.services.mangaTracking.openWork(null)
                                            mangaTrackingOpen = true
                                        }) else null,
                                        onOpenAnimeDownloads = { navigateAnime(AnimeWorkspaceDestination.DOWNLOADS) })
                                }
                                }
                                }
                            }
                            if (current.section == Section.SETTINGS || current.section == Section.ACCOUNT && restrictedMode) {
                                if (desktop) DesktopManagementToolbar(
                                    title = when (current.section) {
                                        Section.ACCOUNT -> "来源账号"; else -> "设置"
                                    },
                                    modifier = Modifier.align(Alignment.TopCenter)
                                        .onSizeChanged { chromeHeightPx = it.height }
                                        .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Top)),
                                    navigation = navigation,
                                ) {
                                    Spacer(Modifier.weight(1f))
                                    if (!useKayoNavigation && !desktopNavigationVisible) MotionIconButton(
                                        onClick = openWorkspaceSearch, modifier = Modifier.size(36.dp),
                                        tooltip = "搜索 · Ctrl+K",
                                    ) { Icon(Icons.Outlined.Search, "搜索", Modifier.size(20.dp)) }
                                } else PageTitleHeader(when (current.section) {
                                        Section.ACCOUNT -> "账号"; else -> "设置"
                                    },
                                    searchBackdrop, navigation,
                                    summary = if (current.section == Section.ACCOUNT) ({
                                        Text("来源账号", style = MaterialTheme.typography.titleMedium)
                                    }) else null,
                                    modifier = Modifier.align(Alignment.TopCenter).onSizeChanged { chromeHeightPx = it.height }
                                        .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Top))
                                        .padding(horizontal = 8.dp, vertical = 2.dp))
                            } else if (current.section == Section.DISCOVER && desktop) {
                                val editSearch: () -> Unit = {
                                    if (!searchExpanded) {
                                        browseActions.resumeBrowseSearch()
                                        searchExpanded = true
                                    }
                                }
                                DesktopDiscoveryHeader(
                                    title = if (restrictedMode) "成人漫画" else "发现漫画",
                                    editingSearch = searchVisible, tabLabels = discoveryLabels, backdrop = searchBackdrop,
                                    overArtwork = artworkChrome,
                                    selectedTab = discoveryModes.indexOf(displayedDiscovery.mode).coerceAtLeast(0),
                                    onSelectTab = { index ->
                                        if (discoveryModes[index] != displayedDiscovery.mode) {
                                            if (searchVisible) closeSearch()
                                            browseActions.selectDiscovery(discoveryModes[index], clearQuery = true)
                                        }
                                    }, onEnterSearch = { editSearch(); desktopSearchRequest++ },
                                    onLeaveSearch = closeSearch, navigation = navigation,
                                    input = { inputModifier ->
                                        DesktopSearchField(
                                            query = browse.query, target = browse.searchTarget,
                                            copyOnly = false,
                                            active = rootActive,
                                            focusRequest = desktopSearchRequest.takeIf { it > desktopSearchAppliedRequest } ?: 0,
                                            takeFocusRequest = { request ->
                                                (request == desktopSearchRequest && request > desktopSearchAppliedRequest).also {
                                                    if (it) desktopSearchAppliedRequest = request
                                                }
                                            },
                                            modifier = inputModifier,
                                            showScopeSelector = true, translationGroupAvailable = !restrictedMode,
                                            onOpen = editSearch,
                                            onQuery = browseActions::setQuery,
                                            onSubmit = browseActions::submitSearch,
                                            onTarget = browseActions::setSearchTarget,
                                            onClear = browseActions::clearSearch,
                                        )
                                    },
                                    recent = {
                                        if (hasRecentAction) MotionIconButton(
                                            modifier = Modifier.size(36.dp), tooltip = "最近阅读",
                                            onClick = { feedback.perform(FeelEvent.Selection); recentReadingOpen = true },
                                        ) {
                                            HistoryActionIcon(active = recentReadingOpen, description = "最近阅读",
                                                modifier = Modifier.size(21.dp),
                                                tint = if (artworkChrome) DiscoverySceneInk else MaterialTheme.colorScheme.onSurface)
                                        }
                                    },
                                    ranking = {
                                        if (rankingExpanded) RankingControls(displayedDiscovery,
                                            onPeriod = { browseActions.selectDiscovery(DiscoveryMode.RANKING, period = it) },
                                            onAudience = { browseActions.selectDiscovery(DiscoveryMode.RANKING, audience = it) },
                                            onRefresh = browseActions::refresh, backdrop = searchBackdrop,
                                            active = rootActive && rankingExpanded)
                                    },
                                    modifier = Modifier.align(Alignment.TopCenter)
                                        .onSizeChanged { chromeHeightPx = it.height }
                                        .motionInputGate(rootActive)
                                        .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
                                )
                            } else if (current.section == Section.DISCOVER) {
                                val chooseDiscovery: (DiscoveryMode) -> Unit = { mode ->
                                    rankFiltersOpen = false
                                    closeSearch()
                                    browseActions.selectDiscovery(mode, clearQuery = true)
                                }
                                val rankingFilters: @Composable () -> Unit = {
                                    RankingControls(displayedDiscovery,
                                        onPeriod = { browseActions.selectDiscovery(DiscoveryMode.RANKING, period = it) },
                                        onAudience = { browseActions.selectDiscovery(DiscoveryMode.RANKING, audience = it) },
                                        onRefresh = browseActions::refresh, backdrop = searchBackdrop,
                                        active = rankingFilterReady && rankFiltersOpen)
                                }
                                SegmentedGlassHeader(searchBackdrop, navigation,
                                    controlsWidth = discoveryTabsWidth,
                                    actionsWidth = discoveryActionsWidth,
                                    tabInk = if (landscapeTools) null else rememberBrowseTabInk(discoveryLabels, discoveryTabFontSize),
                                    actionInset = 8.dp,
                                    centeredTabs = compactLandscape,
                                    overArtwork = artworkChrome,
                                    quietShadow = platformKind == PlatformKind.ANDROID && !restrictedMode,
                                    modifier = Modifier.align(Alignment.TopCenter).onSizeChanged { chromeHeightPx = it.height }
                                        .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                                        .padding(horizontal = phoneChromeInset, vertical = 2.dp),
                                    controlsAlpha = {
                                        if (current.section != Section.DISCOVER) 1f
                                        else 1f - (searchForeground?.value ?: 0f).coerceIn(0f, 1f)
                                    },
                                    actions = {
                                        Row(Modifier.padding(horizontal = 8.dp).height(44.dp)
                                            .motionInputGate(rootActive && chromeReady),
                                            verticalAlignment = Alignment.CenterVertically) {
                                            if (landscapeRankSlot) {
                                                if (rankingPage) Box {
                                                    val rankFilterLabel = "榜单筛选，${displayedDiscovery.period.label}，${displayedDiscovery.audience.label}"
                                                    MotionIconButton(onClick = { rankFiltersOpen = true },
                                                        enabled = rankingFilterReady, modifier = Modifier.size(44.dp),
                                                        tooltip = rankFilterLabel) {
                                                        Icon(Icons.Outlined.Tune, rankFilterLabel, Modifier.size(17.dp),
                                                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                                    }
                                                    CompactGlassPopover(rankingFilterReady && rankFiltersOpen, searchBackdrop,
                                                        onDismiss = { rankFiltersOpen = false }, maximumWidth = 348.dp,
                                                        content = { rankingFilters() })
                                                } else Spacer(Modifier.size(44.dp))
                                            }
                                            if (hasRecentAction) MotionIconButton(modifier = Modifier.size(44.dp), onClick = {
                                                feedback.perform(FeelEvent.Selection)
                                                closeSearch()
                                                recentReadingOpen = true
                                            }) {
                                                HistoryActionIcon(active = recentReadingOpen, description = "最近阅读",
                                                    modifier = Modifier.size(if (landscapeTools) 17.dp else 22.dp),
                                                    tint = when {
                                                        artworkChrome -> DiscoverySceneInk
                                                        landscapeTools -> MaterialTheme.colorScheme.onSurfaceVariant
                                                        else -> MaterialTheme.colorScheme.onSurface
                                                    })
                                            }
                                            // Match the fixed search trigger's 8dp inset in the root overlay.
                                            Spacer(Modifier.size(44.dp))
                                        }
                                    },
                                    secondary = if (landscapeTools) null else ({
                                        RankingsFromTab(searchBackdrop, rankingExpanded, rankingAnchor,
                                            enabled = rootActive && chromeReady && rankingExpanded,
                                            onEmphasisState = { rankingEmphasis = it }) {
                                            RankingControls(if (rankingExpanded) displayedDiscovery else retainedRankingState,
                                                onPeriod = { browseActions.selectDiscovery(DiscoveryMode.RANKING, period = it) },
                                                onAudience = { browseActions.selectDiscovery(DiscoveryMode.RANKING, audience = it) },
                                                onRefresh = browseActions::refresh, backdrop = searchBackdrop,
                                                active = rootActive && chromeReady && rankingExpanded)
                                        }
                                    })) {
                                    if (landscapeTools) DiscoveryModeRail(displayedDiscovery.mode, discoveryLabels, artworkChrome,
                                        Modifier.fillMaxWidth().padding(horizontal = 4.dp).motionInputGate(rootActive && chromeReady),
                                        onSelect = chooseDiscovery)
                                    else BrowseTabs(discoveryModes.indexOf(browse.mode).coerceAtLeast(0), discoveryLabels, searchBackdrop,
                                        Modifier.fillMaxWidth().padding(horizontal = 4.dp)
                                            .graphicsLayer { alpha = 1f - .24f * (rankingEmphasis?.value ?: 0f) }
                                            .onGloballyPositioned { coordinates ->
                                                // BrowseTabs uses equal, stationary hit cells; measure the actual middle cell.
                                                val bounds = coordinates.boundsInRoot()
                                                val slot = bounds.width / discoveryModes.size
                                                val left = bounds.left + slot * discoveryModes.indexOf(DiscoveryMode.RANKING).coerceAtLeast(0)
                                                rankingAnchor = Rect(left, bounds.top, left + slot, bounds.bottom)
                                            }.motionInputGate(rootActive && chromeReady),
                                        fontSize = discoveryTabFontSize, overArtwork = artworkChrome) { chooseDiscovery(discoveryModes[it]) }
                                }
                            }
                        if (current.section == Section.DISCOVER && !desktop) ExpandingSearchBar(
                            expanded = searchExpanded,
                            query = browse.query,
                            placeholder = when (browse.searchTarget) {
                                SearchTarget.TRANSLATION_GROUP -> "搜索汉化组名称"
                                SearchTarget.AUTHOR -> "搜索作者"
                                SearchTarget.TAG -> "筛选标签"
                                SearchTarget.TITLE -> if (restrictedMode) "搜索成人漫画" else "搜索作品"
                            },
                            searchTarget = browse.searchTarget,
                            scopeCopyOnly = false,
                            translationGroupAvailable = !restrictedMode,
                            showEmptyResults = restrictedMode || copyGroupSearch,
                            onSearchTarget = browseActions::setSearchTarget,
                            active = discoveryInputActive,
                            backdrop = searchBackdrop,
                            onExpandedChange = { expanded ->
                                if (expanded) {
                                    if (retainAndroidSearch) androidSearchReturnedFromDetail = false
                                    searchExpanded = true
                                } else closeSearch()
                            },
                            focusInputOnExpand = !retainAndroidSearch || !androidSearchReturnedFromDetail,
                            landscapeWorkspace = platformKind == PlatformKind.ANDROID && landscapeWindow,
                            splitResultsWhileTyping = true,
                            collapsedTriggerInk = DiscoverySceneInk.takeIf { discoveryArtwork },
                            onPresenceChange = { searchPresent = it },
                            onForegroundState = { searchForeground = it },
                            onQuery = browseActions::setQuery,
                            onSearch = browseActions::submitSearch,
                            modifier = Modifier.fillMaxSize()
                                .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                                .padding(horizontal = phoneChromeInset, vertical = 2.dp),
                        ) { maxHeight, searchActive ->
                            DiscoverySearchResults(
                                sourceControls = if (restrictedMode) { { onPresence -> SourceCapabilityBrowseControls(scopedBrowse,
                                    model.repository, manageProfileSources, { id -> sourceDetailsManga = null; sourceDetailsId = id }, model.starterSources,
                                    backdrop = searchBackdrop, active = searchActive, onSearchTag = openScopedTagSearch,
                                    onPresenceChange = onPresence, inSearch = true,
                                    onOpenSourceAccount = recoverProfileAccount) } } else null,
                                state = browse, expanded = searchExpanded, active = searchActive,
                                scopeInToolbar = true, translationGroupAvailable = !restrictedMode,
                                recentCopyGroupTerms = if (copyGroupEnabled) copyGroupTerms else emptyList(),
                                onCopyGroupTerm = if (copyGroupEnabled) model::chooseRecentCopyGroupTerm else null,
                                onClearCopyGroupTerms = if (copyGroupEnabled) model::clearRecentCopyGroupTerms else null,
                                maxHeight = maxHeight, repository = model.repository,
                                backdrop = searchBackdrop,
                                onRetry = browseActions::retryBrowse, onMore = browseActions::loadMore,
                                onTarget = browseActions::setSearchTarget, onTag = browseActions::toggleSearchTag,
                                onRetryTags = browseActions::retrySearchTags,
                                onOpen = { manga ->
                                    if (copyGroupEnabled) model.noteCopyGroupResultOpened(manga)
                                    if (retainAndroidSearch) androidSearchReturnedFromDetail = true
                                    keyboard?.hide()
                                    focus.clearFocus(force = true)
                                    model.openManga(manga)
                                },
                            )
                        }
                        }
                        if (dock != null && routes != null && current.key == frame.key && !drawerVisible &&
                            !shellOverlayOpen && libraryOpening == null && frameOrientationReady) {
                            val overArt = current.section == Section.HOME || artworkChrome || current.section == Section.GALGAME ||
                                current.section == Section.ANIME && animeArtworkVisible ||
                                current.section == Section.NOVEL && novelSceneVisible
                            val allowInput = rootActive && !rankFiltersOpen
                            val bounds = landscapeDockBounds(dock.placement, edgePlacement).motionInputGate(allowInput)
                            if (dock.desktopPane) DesktopKayoRoutePane(routes.modules, routes.actions, dock.expandLabels,
                                onToggle = if (canExpand) ({
                                    desktopNavigationMode = if (dock.expandLabels) 2 else 1
                                }) else null, overArtwork = overArt, modifier = bounds)
                            else LandscapeRouteDock(routes.modules, routes.actions, dock.placement.axis, overArt, bounds)
                            if (edgePlacement != null) CutoutRouteControls(edgePlacement,
                                upper = routes.cutoutUpper, lower = routes.cutoutLower, overArtwork = overArt,
                                modifier = Modifier.matchParentSize().motionInputGate(allowInput))
                        }
                        }
                        }
                    }
                }
                }
                }
            }
            }
        }
    }
}
}
}
}

@Composable
private fun CopyShelfSyncOverlay(
    model: MangaViewModel,
    snapshot: State<CopyShelfSyncState>,
    visible: Boolean,
    accountOwner: String?,
    backdrop: HazeState,
    onDismiss: () -> Unit,
    focusMangaId: String?,
) {
    // Background merge/progress updates belong to this retained overlay, not the app shell.
    val sync by snapshot
    CopyShelfSyncSheet(
        visible = visible && accountOwner != null && sync.owner == accountOwner,
        state = sync, repository = model.repository, backdrop = backdrop,
        onCheck = { model.copyShelfSync.check() }, onRetry = { model.copyShelfSync.check(it) },
        onRetryWork = model.copyShelfSync::checkProgress, onCancel = model.copyShelfSync::cancel,
        onImport = model.copyShelfSync::importFavorites,
        onApply = model.copyShelfSync::applyMerge, onDismiss = onDismiss,
        focusMangaId = focusMangaId,
    )
}

@Composable
private fun rememberMangaViewModel(): MangaViewModel {
    val context = LocalContext.current
    return viewModel { MangaViewModel(context) }
}

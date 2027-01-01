package dev.mangaflow.ui

import androidx.compose.material.icons.outlined.ViewList
import dev.mangaflow.ui.motion.rememberSceneArrival
import dev.mangaflow.ui.motion.sceneArrival
import dev.mangaflow.APP_DISPLAY_NAME
import dev.mangaflow.anime.AnimeController
import dev.mangaflow.anime.canonicalBangumiId
import dev.mangaflow.anime.canonicalDoubanId
import dev.mangaflow.anime.AnimeWatchProgress
import dev.mangaflow.novel.NovelCheckpoint
import dev.mangaflow.anime.ui.AnimeMiniPlaybackHost
import dev.mangaflow.anime.ui.AnimeWorkspace
import androidx.compose.material.icons.outlined.AutoStories
import dev.mangaflow.galgame.GalgameWorkspace
import dev.mangaflow.galgame.galPlatformAvailable
import dev.mangaflow.anime.ui.AnimeWorkspaceDestination
import dev.mangaflow.novel.NovelWorkspace
import dev.mangaflow.novel.NovelTab
import dev.mangaflow.novel.canOpenOnlineBook
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.SportsEsports

import dev.mangaflow.data.sources.SourceFeature
import dev.mangaflow.data.sources.BodySourceInfo
import dev.mangaflow.account.CopyShelfSyncState
import dev.chrisbanes.haze.HazeState

import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union

import dev.mangaflow.data.chapterSourceMangaId
import dev.mangaflow.ui.platform.*

import kotlinx.coroutines.isActive
import kotlinx.coroutines.currentCoroutineContext
import dev.mangaflow.platform.monotonicTimeMillis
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Leaderboard
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.FileDownload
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
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DrawerState
import androidx.compose.material3.ExperimentalMaterial3Api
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
import dev.mangaflow.platform.storage.preferences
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
import dev.mangaflow.storage.ReadingProgress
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
import dev.mangaflow.ui.motion.MotionBottomSheet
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
import dev.mangaflow.ui.glass.LocalDesktopLiveGlass
import dev.mangaflow.ui.glass.LocalInterfaceGradient
import dev.mangaflow.ui.glass.PersonaBackdrop
import dev.mangaflow.ui.glass.WashDepth
import dev.mangaflow.ui.glass.interfaceWash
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

private enum class ContentModule(val title: String, val icon: ImageVector) {
    MANGA("漫画", Icons.AutoMirrored.Outlined.MenuBook),
    ADULT("成人漫", Icons.Outlined.AutoStories),
    ANIME("番剧", Icons.Outlined.Tv),
    GALGAME("Galgame", Icons.Outlined.SportsEsports),
    NOVEL("轻小说", Icons.AutoMirrored.Outlined.Article),
}

private val isAndroidOrWindows: Boolean
    get() = platformKind == PlatformKind.ANDROID || (platformKind == PlatformKind.DESKTOP && galPlatformAvailable)

private val ContentModule.profile: ContentProfile
    get() = when (this) {
        ContentModule.ADULT -> ContentProfile.RESTRICTED
        ContentModule.ANIME -> ContentProfile.ANIME
        ContentModule.GALGAME -> ContentProfile.GALGAME
        ContentModule.MANGA, ContentModule.NOVEL -> ContentProfile.ORDINARY
    }

private val ContentModule.section: Section
    get() = when (this) {
        ContentModule.MANGA, ContentModule.ADULT -> Section.DISCOVER
        ContentModule.ANIME -> Section.ANIME
        ContentModule.GALGAME -> Section.GALGAME
        ContentModule.NOVEL -> Section.NOVEL
    }

private enum class Section(val title: String, val icon: ImageVector) {
    DISCOVER("漫画", Icons.Outlined.Explore), ANIME("番剧", Icons.Outlined.Tv),
    NOVEL("轻小说", ContentModule.NOVEL.icon),
    GALGAME("Galgame 游戏库", Icons.Outlined.SportsEsports),
    BOARDS("漫画榜单", Icons.Outlined.Leaderboard), LIBRARY("书架", Icons.Outlined.Bookmarks),
    DOWNLOADS("下载", Icons.Outlined.FileDownload), ACCOUNT("账号", Icons.Outlined.AccountCircle),
    SETTINGS("设置", Icons.Outlined.Settings),
}
private data class RootPage(
    val profile: ContentProfile, val section: Section,
    val anime: AnimeWorkspaceDestination? = null, val novel: NovelTab? = null,
) {
    val module: ContentModule? get() = when (section) {
        Section.SETTINGS -> null
        Section.ANIME -> ContentModule.ANIME
        Section.NOVEL -> ContentModule.NOVEL
        Section.GALGAME -> ContentModule.GALGAME
        else -> if (profile == ContentProfile.RESTRICTED) ContentModule.ADULT else ContentModule.MANGA
    }

    // The last slot belongs to the active module. Existing three-part entries remain valid.
    fun encode() = listOf(profile.name, section.name, (novel?.name ?: anime?.name).orEmpty()).joinToString("/")

    companion object {
        fun startPage(profile: ContentProfile): RootPage {
            val startProfile = if (isAndroidOrWindows) ContentProfile.ORDINARY else profile
            return RootPage(startProfile, startProfile.homeSection(),
                AnimeWorkspaceDestination.HOME.takeIf { startProfile == ContentProfile.ANIME })
        }

        fun decode(value: String): RootPage? {
            val parts = value.split('/')
            if (parts.size != 3) return null
            val profile = ContentProfile.entries.firstOrNull { it.name == parts[0] } ?: return null
            // Saved navigation from before removal of the dashboard still returns to Discover.
            val name = if (parts[1] == "HOME" && profile == ContentProfile.ORDINARY) Section.DISCOVER.name else parts[1]
            val section = Section.entries.firstOrNull { it.name == name && it.availableIn(profile) } ?: return null
            val anime = if (section == Section.ANIME) AnimeWorkspaceDestination.entries.firstOrNull {
                it.name == parts[2] && it.desktopPage() == it
            } ?: return null else null
            val novel = if (section == Section.NOVEL && platformKind == PlatformKind.DESKTOP)
                NovelTab.entries.firstOrNull { it.name == parts[2] } ?: NovelTab.DISCOVER else null
            return RootPage(profile, section, anime, novel)
        }
    }
}

/** Only committed pages enter history. Profile switches start from the platform's default destination. */
private class RootSectionTrail(initial: RootPage) {
    private var pages by mutableStateOf(listOf(RootPage.startPage(initial.profile), initial).distinct())
    private var cursor by mutableIntStateOf(pages.lastIndex)
    private var requested: Int? = null

    fun target(step: Int): RootPage? = pages.getOrNull(cursor + step)

    fun request(step: Int): RootPage? {
        val destination = target(step) ?: return null
        requested = cursor + step
        return destination
    }

    fun start(page: RootPage) {
        pages = listOf(RootPage.startPage(page.profile), page).distinct()
        cursor = pages.lastIndex
        requested = null
    }

    fun arrive(page: RootPage, replaceAnimeTab: Boolean = false) {
        val current = pages[cursor]
        val replay = requested
        when {
            replay != null && pages.getOrNull(replay) == page -> cursor = replay
            page == current -> return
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

    fun moduleAt(page: RootPage): ContentModule? {
        if (page.section != Section.SETTINGS) return page.module
        val previous = pages.take(cursor + 1).lastOrNull { it.section != Section.SETTINGS }
        return previous?.takeIf { it.profile == page.profile }?.module ?: when (page.profile) {
            ContentProfile.ANIME -> ContentModule.ANIME
            ContentProfile.GALGAME -> ContentModule.GALGAME
            ContentProfile.RESTRICTED -> ContentModule.ADULT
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
                else {
                    val indices = entries.indices.filter { index -> entries[index] != entries.getOrNull(index - 1) }
                    RootSectionTrail(entries.first()).also {
                        it.pages = indices.map(entries::get)
                        it.cursor = indices.indexOfLast { index -> index <= position }
                    }
                }
            },
        )
    }
}

private val Section.usesCatalogueVeil: Boolean
    get() = this == Section.DISCOVER || this == Section.ANIME || this == Section.NOVEL || this == Section.LIBRARY || this == Section.BOARDS

private fun Section.availableIn(profile: ContentProfile): Boolean = when (profile) {
    ContentProfile.ANIME -> this == Section.ANIME || this == Section.SETTINGS
    ContentProfile.GALGAME -> galPlatformAvailable && (this == Section.GALGAME || this == Section.SETTINGS)
    ContentProfile.RESTRICTED -> this != Section.ANIME && this != Section.BOARDS && this != Section.GALGAME && this != Section.NOVEL
    ContentProfile.ORDINARY -> this != Section.ANIME && this != Section.GALGAME &&
        (this != Section.NOVEL || platformKind != PlatformKind.IOS)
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
    val module: ContentModule? = null,
    val novel: NovelTab? = null,
    val today: Boolean = false,
) {
    val icon: ImageVector get() = if (today) Icons.Outlined.CalendarMonth
        else module?.icon ?: novel?.navigationIcon ?: if (experience) Icons.Outlined.Tune
        else anime?.icon ?: section.icon
    fun title(profile: ContentProfile): String = if (today) "我的今天"
        else module?.title ?: novel?.label ?: if (experience) "体验策略" else anime?.label
        ?: if (profile == ContentProfile.ANIME && section == Section.SETTINGS) "应用设置"
        else section.navigationTitle(profile == ContentProfile.RESTRICTED)
}

private val todayShortcut = SidebarDestination(Section.SETTINGS, today = true)

private val TodayKind.module: ContentModule get() = when (this) {
    TodayKind.MANGA -> ContentModule.MANGA
    TodayKind.ANIME -> ContentModule.ANIME
    TodayKind.NOVEL -> ContentModule.NOVEL
    TodayKind.GAME -> ContentModule.GALGAME
}

/** In-memory, single-use requests. Work IDs never become saved route or query history. */
private sealed class TodayVisit(val module: ContentModule) {
    class Comic(val book: Manga, val point: ReadingProgress?, val target: MangaAgendaTarget?) : TodayVisit(ContentModule.MANGA)
    class Novel(val key: String, val resume: Boolean, val point: NovelCheckpoint?, val eventKey: String?) : TodayVisit(ContentModule.NOVEL)
    class Anime(val id: String, val resume: Boolean, val point: AnimeWatchProgress?, val nextId: String?, val event: AgendaEvent?) :
        TodayVisit(ContentModule.ANIME)
    class Game(val id: String, val addedAt: Long) : TodayVisit(ContentModule.GALGAME)
    class Online(val work: OnlineWork) : TodayVisit(work.kind.module)
    class Downloads(val kind: TodayKind, val gameStorage: Boolean) : TodayVisit(kind.module)
}

private class WorkVisit(val module: ContentModule, val results: WorkCenterReturn) {
    var entered = false
}

// Cross-zone search has a narrower set of public sources than the personal library.
// A route retains the typed result, never the display label or a title-based lookup.
internal fun OnlineWork.canVisit(model: MangaViewModel, context: PlatformContext): Boolean = when (this) {
    is OnlineWork.Comic -> manga.sourceId in onlineComicSources &&
        model.repository.sourceRequestAllowed(manga.sourceId, adult = false) &&
        manga.todayVisible(model.bodySources.entries.value, emptyList())
    is OnlineWork.Show -> title.isNotBlank() &&
        (subject.canonicalBangumiId() != null || subject.canonicalDoubanId() != null)
    is OnlineWork.Book -> model.services.novels.canOpenOnlineBook(book)
    is OnlineWork.Game -> {
        val hidden = preferences(context, "galgame_discovery_v1").getStringSet("hidden", emptySet()).orEmpty()
        game.onlineVisible(model.galLibrary.value.items, hidden)
    }
}

private fun TodayVisit.Comic.open(model: MangaViewModel) {
    val sources = model.bodySources.entries.value
    val downloads = model.downloads.queue.value.directory
    fun matches(value: Manga) = value.sourceId == book.sourceId && value.id == book.id
    val current = model.library.progressFor(book.id)?.takeIf { book.sameTodayEdition(it.manga) }
    val work = model.library.favorites.value.firstOrNull(::matches) ?: current?.manga
    if (!model.library.ready.value || model.library.restoreError.value != null ||
        work == null || !work.sameTodayEdition(book) || !work.todayVisible(sources, downloads)) {
        PlatformNotices.show("作品或来源已变更，请重新查看书架。")
        return
    }
    if (point == null) {
        if (target != null) model.openAgendaDirectory(work, target) else model.openMangaDirectory(work)
        return
    }
    if (current == null || current.chapterId.isBlank() || current != point || !work.sameTodayEdition(current.manga)) {
        PlatformNotices.show("阅读位置已变化，请重新选择。")
        return
    }
    if (!current.todayReadable(sources, downloads)) {
        PlatformNotices.show("上次阅读的章节来源已不可用，请在作品详情里重新选择。")
        return
    }
    model.continueReading(current)
}

private data class KayoLandscapeRoutes(
    val modules: List<LandscapeRouteItem>,
    val actions: List<LandscapeRouteItem>,
    val cutoutUpper: LandscapeRouteItem,
    val cutoutLower: LandscapeRouteItem,
)

/** The same physical order in every launcher, including the compact gaming dock.
 * Cutout placement relocates the manga shortcut but preserves the others' order. */
private val moduleOrder = listOf(ContentModule.MANGA, ContentModule.ANIME,
    ContentModule.GALGAME, ContentModule.NOVEL, ContentModule.ADULT)

/** Each item owns a destination. A real cutout relocates two of these items without duplicating them. */
private fun galgameLandscapeRoutes(
    useCutout: Boolean,
    openModule: (ContentModule) -> Unit,
    openSettings: () -> Unit,
    goBack: () -> Unit,
): KayoLandscapeRoutes {
    val back = LandscapeRouteItem("back", "返回", Icons.AutoMirrored.Outlined.ArrowBack, onClick = goBack)
    val settings = LandscapeRouteItem(Section.SETTINGS.name, Section.SETTINGS.title, Section.SETTINGS.icon,
        onClick = openSettings)
    fun moduleRoute(module: ContentModule) = LandscapeRouteItem(
        "module-" + module.name, module.title, module.icon, selected = module == ContentModule.GALGAME,
    ) { if (module != ContentModule.GALGAME) openModule(module) }

    val modules = moduleOrder.filterNot { useCutout && it == ContentModule.MANGA }.map(::moduleRoute)
    val actions = if (useCutout) listOf(settings) else listOf(back, settings)
    return KayoLandscapeRoutes(modules, actions, moduleRoute(ContentModule.MANGA), back)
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
            // The camera slots can host the manga shortcut and Back.
            val hasCamera = cutout != null
            val primarySlots = moduleOrder.size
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

private val NovelTab.navigationIcon: ImageVector
    get() = when (this) {
        NovelTab.DISCOVER -> Icons.Outlined.Explore
        NovelTab.LATEST -> Icons.Outlined.Schedule
        NovelTab.POPULAR -> Icons.Outlined.Leaderboard
        NovelTab.SHELF -> Icons.Outlined.Bookmarks
        NovelTab.HISTORY -> Icons.Outlined.History
        NovelTab.DOWNLOADS -> Icons.Outlined.FileDownload
    }

private val novelSidebarHeadings = mapOf(
    SidebarDestination(Section.NOVEL, novel = NovelTab.DISCOVER) to "浏览",
    SidebarDestination(Section.NOVEL, novel = NovelTab.SHELF) to "我的轻小说",
)

private val animeSidebarGroups = listOf(
    animeSidebarGroup("浏览", AnimeWorkspaceDestination.HOME, AnimeWorkspaceDestination.CALENDAR,
        AnimeWorkspaceDestination.RANKING, AnimeWorkspaceDestination.DIRECTORY),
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
    AnimeWorkspaceDestination.GENRES, AnimeWorkspaceDestination.SOURCES -> null
    else -> this
}

private val SidebarDestination.isAppShortcut: Boolean
    get() = module == null && anime == null && !experience && !today && section == Section.SETTINGS

@Composable
private fun UpdateDrawerLink(update: UpdateShortcut, sample: State<dev.mangaflow.update.UpdateState>,
    enabled: Boolean, onOpen: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val ink = MaterialTheme.colorScheme.primary
    Row(Modifier.fillMaxWidth().padding(top = 6.dp)
        .clip(RoundedCornerShape(14.dp)).background(ink.copy(alpha = .09f))
        .clickable(interactionSource = interaction, indication = null, enabled = enabled,
            role = Role.Button, onClickLabel = "查看软件更新", onClick = onOpen)
        .motionPress(interaction, enabled = enabled, pressedScale = .985f)
        .padding(horizontal = 14.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(update.icon, null, Modifier.size(18.dp), tint = ink)
        Text("${update.status} ${update.version}", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        val action = if (update.phase == UpdatePhase.DOWNLOADING) {
            val percent by remember(sample) {
                derivedStateOf(androidx.compose.runtime.structuralEqualityPolicy<String?>()) {
                    val state = sample.value
                    if (state.phase == UpdatePhase.DOWNLOADING && state.total > 0L && state.downloaded > 0L)
                        "${measuredTransferPercent(state.downloaded, state.total)}%" else null
                }
            }
            percent ?: "查看"
        } else "查看"
        Text(action, color = ink, style = MaterialTheme.typography.labelLarge)
    }
}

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
    val label = when {
        destination.module == null && destination.section == Section.DISCOVER && !tile -> "发现"
        destination.module == null && destination.section == Section.LIBRARY && !tile -> "书架"
        else -> destination.title(profile)
    }
    val activate = { onSelect(destination) }
    val action = if (command || destination.today) {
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
                Spacer(Modifier.height(6.dp))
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
    val openExperience: Boolean = false, val startBranch: Boolean = false,
    val novelDestination: NovelTab? = null, val openToday: Boolean = false,
    val todayVisit: TodayVisit? = null) {
    var revealUpdates = false
    var revealGalStorage = false
    var rootCommitted by mutableStateOf(false)
    var pickedRow: SidebarDestination? = null
    var zoneSelectionAt: Long? = null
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
        alpha = 1f - .08f * kotlin.math.abs(fraction)
    }
}

/** Changes to another book's discovery must not invalidate the current detail pane. */
@Composable
private fun <T> StateFlow<Map<String, T>>.collectWorkState(workId: String): State<T?> {
    val source = this
    return key(source, workId) {
        val changes = remember { source.map { it[workId] }.distinctUntilChanged() }
        changes.collectAsStateWithLifecycle(initialValue = source.value[workId])
    }
}

/** Keep the last drawn snapshot while its page is covered; resubscription receives current data. */
@Composable
private fun <T> StateFlow<T>.collectVisibleAsState(visible: Boolean): State<T> {
    val source = this
    // Recreate the collector on return. A retained produceState would draw its old
    // value once, before the resumed flow can deliver the current page or selection.
    return androidx.compose.runtime.key(source) {
        if (visible) source.collectAsStateWithLifecycle()
        else remember { mutableStateOf(source.value) }
    }
}

/** The title stays anchored when a tag, a page or one more provider changes the results. */
@Composable
private fun TagSearchSheet(
    backdrop: HazeState,
    onDismiss: () -> Unit,
    results: @Composable (Dp, () -> Unit) -> Unit,
) {
    val desktop = platformKind == PlatformKind.DESKTOP
    val mobileHeight = if (desktop) 0.dp else (LocalMangaWindow.current.height * .72f - 60.dp).coerceAtLeast(1.dp)
    MotionBottomSheet(onDismissRequest = onDismiss, backdrop = backdrop.takeIf { desktop },
        desktopWidth = if (desktop) 900.dp else MangaLayout.PanelWidth) { dismiss ->
        val window = LocalMangaWindow.current
        val bounds = if (desktop) {
            val height = if (window.shortHeight) window.height else minOf(780.dp, window.height * .91f)
            Modifier.height(height).padding(horizontal = if (window.width < 460.dp) 12.dp else 16.dp)
                .padding(bottom = 8.dp)
        } else Modifier.padding(horizontal = 20.dp).navigationBarsPadding()
        Column(Modifier.fillMaxWidth().then(bounds).semantics { paneTitle = "标签筛选" }) {
            Row(Modifier.fillMaxWidth().heightIn(min = if (desktop && window.shortHeight) 38.dp else 48.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (desktop) Icon(Icons.Outlined.Tune, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Text("标签筛选", Modifier.weight(1f).semantics { heading() }, fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                val closeSize = if (desktop && !LocalPlatformAccessibilityPreferences.current.touchExploration) 32.dp else 44.dp
                MotionIconButton(onClick = dismiss, tooltip = "关闭标签筛选", modifier = Modifier.size(closeSize)) {
                    Icon(Icons.Outlined.Close, "关闭标签筛选", Modifier.size(if (desktop) 17.dp else 20.dp))
                }
            }
            if (desktop) BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                results(maxHeight.coerceAtLeast(1.dp), dismiss)
            } else results(mobileHeight, dismiss)
        }
    }
}

@Composable
fun MangaFlowApp(openUpdatesRequest: Int, openDownloadsRequest: Int, onRequestNotifications: () -> Unit,
    model: MangaViewModel = rememberMangaViewModel(), localVideoPath: String? = null, openAgendaRequest: Int = 0) {
    // The window publishes every resize step. Keep the app's subscriptions and route owners
    // in a separate restart scope, with exact sizes read only where a surface needs them.
    LaunchedEffect(model.services) {
        // Frame callbacks run before drawing. Allow one complete presentation opportunity
        // before starting process-owned services that are unrelated to the initial route.
        withFrameNanos { }
        withFrameNanos { }
        model.services.onWindowDrawn()
    }
    val anime by model.services.initializedAnimeController.collectAsStateWithLifecycle()
    val readerSnapshot = model.reading.collectAsStateWithLifecycle()
    val inReader by remember(readerSnapshot) { derivedStateOf { readerSnapshot.value != null } }
    AnimeMiniPlaybackHost(anime, inReader) {
        MangaAdaptiveLayout {
            val window = rememberUpdatedState(LocalMangaWindow.current)
            val backdrop = rememberHazeState()
            CompositionLocalProvider(
                LocalPickExclusions provides rememberPickExclusions(),
                LocalDesktopSceneBackdrop provides backdrop.takeIf { platformKind == PlatformKind.DESKTOP },
            ) {
                MangaFlowContent(openUpdatesRequest, openDownloadsRequest, onRequestNotifications, model,
                    window, anime, localVideoPath, backdrop, openAgendaRequest, readerSnapshot)
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MangaFlowContent(
    openUpdatesRequest: Int, openDownloadsRequest: Int, onRequestNotifications: () -> Unit,
    model: MangaViewModel, window: State<MangaWindowSize>, compactController: AnimeController?,
    localVideoPath: String?, drawerBackdrop: HazeState, openAgendaRequest: Int,
    readerSnapshot: State<ReadingSession?>,
) {
    val wallpaperContext = LocalContext.current.applicationContext
    val experience = remember(wallpaperContext) { ExperiencePolicyStore.get(wallpaperContext) }
    val highRefreshPreference = remember(experience) {
        experience.state.map { it.preferHighRefresh && it.refreshHz == null }.distinctUntilChanged()
    }
    val preferHighRefresh by highRefreshPreference.collectAsStateWithLifecycle(
        initialValue = experience.state.value.let { it.preferHighRefresh && it.refreshHz == null },
    )
    val experienceLifecycle = LocalLifecycleOwner.current.lifecycle
    val zoneDraw = remember { ZoneDrawTiming() }
    val visibleReadingSync = model.services.lanReadingSync.takeIf { platformKind != PlatformKind.IOS }
    LaunchedEffect(experience, experienceLifecycle, visibleReadingSync) {
        experienceLifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val release = experience.startObserving()
            // A permission dialog, split screen or a desktop modal can take focus while the app is still visible.
            visibleReadingSync?.setForeground(true)
            try { awaitCancellation() } finally {
                zoneDraw.cancel()
                visibleReadingSync?.setForeground(false)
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
    val configuredWallpaper by remember(wallpaperState) {
        derivedStateOf { wallpaperState.value.let { it.mediaPath != null && it.strength > 0f } }
    }
    val desktopGlass = LocalDesktopLiveGlass.current
    val hasWallpaper = configuredWallpaper && !desktopGlass
    val hasWash = !hasWallpaper && !desktopGlass && LocalInterfaceGradient.current?.depth != WashDepth.FLAT &&
        !LocalPlatformAccessibilityPreferences.current.increaseContrast &&
        !LocalPlatformAccessibilityPreferences.current.reduceTransparency
    val metricState = remember(model) { MangaMetricState(model.metrics, model::retainMetrics, model::releaseMetrics) }
    val detail by model.detail.collectAsStateWithLifecycle()
    val authorWorks by model.authorWorks.collectAsStateWithLifecycle()
    val reading by readerSnapshot
    val sourceManagement by model.sourceManagement.collectAsStateWithLifecycle()
    val sourceOperation by model.chapterSourceOperation.collectAsStateWithLifecycle()
    val sourceResumeChoice by model.sourceResumeChoice.collectAsStateWithLifecycle()
    val libraryOpening by model.libraryOpening.collectAsStateWithLifecycle()
    val account by model.account.collectAsStateWithLifecycle()
    val copyShelfSyncSnapshot = model.copyShelfSync.state.collectAsStateWithLifecycle()
    val copyShelfSync by copyShelfSyncSnapshot
    val copyShelfOwner by remember(copyShelfSyncSnapshot) { derivedStateOf { copyShelfSyncSnapshot.value.owner } }
    val copyShelfRemote by model.copyShelfRemote.collectAsStateWithLifecycle()
    val copyProgress by model.copyProgress.collectAsStateWithLifecycle()
    val adoptedResumeTargets by model.library.resumeTargets.collectAsStateWithLifecycle()
    var copySyncOpen by rememberSaveable { mutableStateOf(false) }
    var lanReadingSyncOpen by remember { mutableStateOf(false) }
    var mangaTrackingOpen by remember { mutableStateOf(false) }
    // Peer discovery, transfer progress and the comparison table belong to the open sheet.
    // Only a new invitation or a change to the settings badge affects the rest of the app.
    val lan = model.services.lanReadingSync.state
    val invitation by remember(lan) { lan.map { it.invitation }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(initialValue = lan.value.invitation)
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
    // A changing byte counter belongs to the transfer meter, never to the whole navigation shell.
    val updateSample = model.updates.state.collectAsStateWithLifecycle()
    val updateOffer by remember(updateSample) {
        derivedStateOf(androidx.compose.runtime.structuralEqualityPolicy<UpdateShortcut?>()) {
            updateSample.value.navigationShortcut()
        }
    }
    var openUpdateSettings by rememberSaveable { mutableStateOf(false) }
    var profileName by rememberSaveable { mutableStateOf(ContentProfile.ORDINARY.name) }
    val contentProfile = ContentProfile.entries.firstOrNull {
        it.name == profileName && (it != ContentProfile.GALGAME || galPlatformAvailable)
    } ?: ContentProfile.ORDINARY
    val galMode = contentProfile == ContentProfile.GALGAME
    val galLibrary = model.galLibrary
    var galSearchRequest by rememberSaveable { mutableIntStateOf(0) }
    val galNavigation = remember { dev.mangaflow.galgame.GalNavigationState() }
    val restrictedMode = contentProfile == ContentProfile.RESTRICTED
    val siteSyncSnapshots = if (!restrictedMode) emptyMap() else model.services.adultShelfSync.mapValues { (id, controller) ->
        androidx.compose.runtime.key(id) { controller.state.collectAsStateWithLifecycle() }
    }
    val animeMode = contentProfile == ContentProfile.ANIME
    var copyExploreOpen by rememberSaveable { mutableStateOf(false) }
    var copyExploreReturnManga by remember { mutableStateOf<Manga?>(null) }
    val closeCopyExplore: () -> Unit = {
        val returnManga = copyExploreReturnManga
        copyExploreReturnManga = null
        copyExploreOpen = false
        if (returnManga != null) model.openManga(returnManga)
    }
    var copyLayerBack by remember(model, copyExploreOpen) { mutableStateOf<(() -> Unit)?>(null) }
    val backFromCopyExplore: () -> Unit = {
        val nested = copyLayerBack
        if (nested != null) nested()
        else if (model.copyExplore.state.value.topic != null) model.copyExplore.closeTopic()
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
    val ordinarySection = rememberSaveable { mutableStateOf(Section.DISCOVER.name) }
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
    // A tool may own the highlight while the page behind it still owns Back/Forward.
    var animeDestinationName by rememberSaveable { mutableStateOf(AnimeWorkspaceDestination.HOME.name) }
    var animePageName by rememberSaveable { mutableStateOf(animeDestinationName) }
    val animeDestination = AnimeWorkspaceDestination.entries.firstOrNull { it.name == animeDestinationName }
        ?.sidebarEntry() ?: AnimeWorkspaceDestination.HOME
    var animeRequestedDestinationName by rememberSaveable { mutableStateOf(AnimeWorkspaceDestination.HOME.name) }
    val animeRequestedDestination = AnimeWorkspaceDestination.entries.firstOrNull { it.name == animeRequestedDestinationName }
        ?: AnimeWorkspaceDestination.HOME
    var animeNavigationRequest by rememberSaveable { mutableIntStateOf(0) }
    var novelDestinationName by rememberSaveable { mutableStateOf(NovelTab.DISCOVER.name) }
    val novelDestination = NovelTab.entries.firstOrNull { it.name == novelDestinationName } ?: NovelTab.DISCOVER
    var requestedNovelName by rememberSaveable { mutableStateOf<String?>(null) }
    val pendingNovel = NovelTab.entries.firstOrNull { it.name == requestedNovelName }
    var novelNavigationRequest by rememberSaveable { mutableIntStateOf(0) }
    fun requestNovelTab(tab: NovelTab) {
        requestedNovelName = tab.name
        novelNavigationRequest++
    }
    val desktopNovel = platformKind == PlatformKind.DESKTOP && section == Section.NOVEL
    val rootPage = RootPage(contentProfile, section, if (section == Section.ANIME)
        AnimeWorkspaceDestination.entries.firstOrNull { it.name == animePageName }?.desktopPage()
            ?: AnimeWorkspaceDestination.HOME else null, novelDestination.takeIf { desktopNovel })
    val rootTrail = rememberSaveable(saver = RootSectionTrail.saver) { RootSectionTrail(rootPage) }
    // Workspaces report after they resolve requested or restored destinations.
    LaunchedEffect(contentProfile, section) {
        if (section != Section.ANIME && !desktopNovel) rootTrail.arrive(rootPage)
    }
    LaunchedEffect(contentProfile, section == Section.DISCOVER) {
        if (contentProfile == ContentProfile.ORDINARY && section == Section.DISCOVER) model.revalidateDiscoveryOnEntry()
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
    var todayOpen by remember(contentProfile, section) { mutableStateOf(false) }
    var todayVisit by remember { mutableStateOf<TodayVisit?>(null) }
    var workVisit by remember { mutableStateOf<WorkVisit?>(null) }
    var workResults by remember { mutableStateOf<WorkCenterReturn?>(null) }
    var novelReturnPage by remember { mutableStateOf<RootPage?>(null) }
    fun openContentModule(module: ContentModule) {
        copyExploreOpen = false
        copyExploreReturnManga = null
        model.cancelLibraryReading()
        drawerAction = DrawerAction(DrawerValue.Closed, module.section, module.profile,
            AnimeWorkspaceDestination.HOME.takeIf { module == ContentModule.ANIME })
    }
    var experienceOpen by remember { mutableStateOf(false) }
    var drawerRootTransition by remember { mutableStateOf<Section?>(null) }
    val rootOpacity = remember { Animatable(1f) }
    val rootHandoff by remember {
        derivedStateOf { drawerAction?.let { (it.destination != null || it.profile != null) && !it.rootCommitted } == true }
    }
    val changeSection: (Section) -> Unit = { destination ->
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
        if (section == Section.ANIME && target != Section.ANIME) model.services.anime.minimizePlayback()
        model.cancelLibraryReading()
        // Root pages share one shell, so every entry must use its interruptible handoff.
        drawerAction = DrawerAction(DrawerValue.Closed, target, targetProfile, animeTarget)
    }
    fun showUpdates() {
        changeSection(Section.SETTINGS)
        drawerAction?.revealUpdates = true
    }
    val navigateAnime: (AnimeWorkspaceDestination) -> Unit = { destination ->
        copyExploreOpen = false
        copyExploreReturnManga = null
        model.cancelLibraryReading()
        model.closeReader()
        model.closeDetail()
        drawerAction = DrawerAction(DrawerValue.Closed, Section.ANIME, ContentProfile.ANIME, destination)
    }
    val restoringAnimeVideo = compactController?.restorePlaybackView?.collectAsStateWithLifecycle()?.value == true
    LaunchedEffect(compactController, restoringAnimeVideo, reading, detail, section) {
        if (restoringAnimeVideo) {
            todayOpen = false
            todayVisit = null
        }
        if (!restoringAnimeVideo || section == Section.ANIME && reading == null && detail == null) return@LaunchedEffect
        copyExploreOpen = false
        copyExploreReturnManga = null
        model.cancelLibraryReading()
        if (reading != null || detail != null) {
            model.closeReader()
            model.closeDetail()
        } else {
            drawerAction = DrawerAction(DrawerValue.Closed, Section.ANIME, ContentProfile.ANIME)
        }
    }
    val openProfileAccount: (String?) -> Unit = { id ->
        profileAccountTarget = id
        changeSection(Section.ACCOUNT)
    }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val drawerScroll = key(contentProfile) { rememberScrollState() }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val savedState = rememberSaveableStateHolder()
    val ordinarySearch = rememberSaveable { mutableStateOf(false) }
    val restrictedSearch = rememberSaveable { mutableStateOf(false) }
    var searchExpanded by (if (restrictedMode) restrictedSearch else ordinarySearch)
    val retainAndroidSearch = platformKind == PlatformKind.ANDROID
    // A detail return is local to the originating search. Never retain its query in this flag.
    val ordinarySearchReturn = rememberSaveable { mutableStateOf(false) }
    val restrictedSearchReturn = rememberSaveable { mutableStateOf(false) }
    var androidSearchReturnedFromDetail by (if (restrictedMode) restrictedSearchReturn else ordinarySearchReturn)
    var desktopNavigationMode by rememberSaveable { mutableIntStateOf(0) }
    var mangaSearchRequest by remember { mutableIntStateOf(0) }
    var desktopSearchReturnedFromDetail by remember { mutableStateOf(false) }
    val mangaSearchHistory = rememberMangaSearchHistory()
    var desktopFindRequest by remember { mutableIntStateOf(0) }
    var desktopFindOwner by remember { mutableStateOf<String?>(null) }
    fun finishDesktopFind(owner: String, request: Int) {
        if (desktopFindOwner == owner && desktopFindRequest == request) desktopFindOwner = null
    }
    var animeSearchRequest by rememberSaveable { mutableIntStateOf(0) }
    var animeBrowseRequest by rememberSaveable { mutableIntStateOf(0) }
    var animeBackRequest by rememberSaveable { mutableIntStateOf(0) }
    var animeImmersive by remember { mutableStateOf(false) }
    var animeFullscreen by remember(section, contentProfile) { mutableStateOf(false) }
    var animeNestedBack by remember(section, contentProfile) { mutableStateOf(false) }
    var animeNestedContent by remember(section, contentProfile) { mutableStateOf(false) }
    var novelNestedContent by remember(section, contentProfile) { mutableStateOf(false) }
    var gameWorkOpen by remember(section, contentProfile) { mutableStateOf(false) }
    var animeWorkOpen by remember(section, contentProfile) { mutableStateOf(false) }
    var novelNestedBack by remember(section, contentProfile) { mutableStateOf(false) }
    var galNestedBack by remember(section, contentProfile) { mutableStateOf(false) }
    var novelBackRequest by remember { mutableIntStateOf(0) }
    var novelSearchRequest by rememberSaveable { mutableIntStateOf(0) }
    var novelFindRequest by remember { mutableIntStateOf(0) }
    var novelFindAvailable by remember(section, contentProfile) { mutableStateOf(false) }
    var tagSearchVisible by rememberSaveable { mutableStateOf(false) }
    // A blank key opens all history. A work key opens its chapter list in the same sheet.
    var recentReadingSelection by rememberSaveable(restrictedMode) { mutableStateOf<String?>(null) }
    val recentReadingOpen = recentReadingSelection != null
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
    val mangaSearchVisible = searchExpanded && !animeMode && !galMode && section != Section.NOVEL &&
        (platformKind != PlatformKind.DESKTOP || reading == null && detail == null)
    val browseVisible = section == Section.DISCOVER && reading == null && detail == null ||
        tagSearchVisible || mangaSearchVisible
    val browse by androidx.compose.runtime.key(profileKey) {
        // Switching flows must install the new profile's initial state before drawing it.
        browseActions.state.collectVisibleAsState(browseVisible)
    }
    val copyGroupSearch = browseVisible && !restrictedMode && browse.searchTarget == SearchTarget.TRANSLATION_GROUP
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
        scopedBrowse.setActive(restrictedMode && (section == Section.DISCOVER || tagSearchVisible ||
            platformKind == PlatformKind.DESKTOP && searchExpanded) &&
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
    val desktop = platformKind == PlatformKind.DESKTOP

    LaunchedEffect(drawerAction, motion) {
        val action = drawerAction
        if (action == null) {
            rootOpacity.snapTo(1f)
            return@LaunchedEffect
        }
        zoneDraw.cancel()
        try {
            if (action.destination != null || action.profile != null || action.target == DrawerValue.Open || action.openToday) {
                todayOpen = false
                todayVisit = null
                if (action.todayVisit == null) {
                    workVisit = null
                    workResults = null
                }
            }
            val destination = action.destination
            val destinationProfile = action.profile ?: contentProfile
            val destinationState = when (destinationProfile) {
                ContentProfile.ORDINARY -> ordinarySection
                ContentProfile.RESTRICTED -> restrictedSection
                ContentProfile.ANIME -> animeSection
                ContentProfile.GALGAME -> galSection
            }
            val rememberedSection = Section.entries.firstOrNull {
                it.name == destinationState.value
            }
            val restoredSection = if (desktop && action.startBranch) when (rememberedSection) {
                Section.ACCOUNT -> Section.LIBRARY
                Section.SETTINGS, Section.NOVEL -> destinationProfile.homeSection()
                else -> rememberedSection
            } else rememberedSection
            val destinationSection = (destination ?: restoredSection)?.takeIf { it.availableIn(destinationProfile) }
                ?: destinationProfile.homeSection()
            // Closing a detail updates the model before the collected frame changes.
            // Recheck the live owners after suspending as another detail can also have opened.
            fun rootAvailable() = model.reading.value == null && model.detail.value == null
            val changesRoot = (destinationProfile != contentProfile || destinationSection != section) && rootAvailable()
            if (changesRoot) {
                // Show the selection before moving its surface. Never wait for a whole spring.
                if (motion && drawer.isOpen) withFrameNanos { }
                if (drawerAction !== action || !rootAvailable()) return@LaunchedEffect
                model.cancelLibraryReading()
                drawerRootTransition = destinationSection
                if (motion && !desktop) rootOpacity.snapTo(minOf(rootOpacity.value, MangaMotion.RootEntryAlpha))
                // A click commits its content scope before the shared foreground settles.
                ordinaryBrowse.setActive(destinationProfile == ContentProfile.ORDINARY)
                scopedBrowse.setActive(destinationProfile == ContentProfile.RESTRICTED && destinationSection == Section.DISCOVER)
                if (experienceLifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    action.zoneSelectionAt?.let { start ->
                        zoneDraw.begin(Frame.Root(destinationSection, destinationProfile.key).key, start)
                        action.zoneSelectionAt = null
                    }
                }
                destinationState.value = destinationSection.name
                profileName = destinationProfile.name
            }
            if (action.startBranch && rootAvailable()) {
                val page = if (destinationSection == Section.ANIME)
                    action.animeDestination?.desktopPage() ?: AnimeWorkspaceDestination.HOME else null
                val bookTab = if (desktop && destinationSection == Section.NOVEL)
                    action.novelDestination ?: novelDestination else null
                rootTrail.start(RootPage(destinationProfile, destinationSection, page, bookTab))
            }
            if (action.destination != null && rootAvailable()) {
                openUpdateSettings = action.revealUpdates && destinationSection == Section.SETTINGS
                // Hand off only after this exact route has won the interruptible transition.
                todayVisit = action.todayVisit?.takeIf {
                    it.module.profile == destinationProfile && destinationSection == destination
                }
            }
            if (destinationSection != Section.NOVEL) requestedNovelName = null
            action.novelDestination?.let(::requestNovelTab)
            if (action.revealGalStorage && destinationSection == Section.GALGAME && galPlatformAvailable && rootAvailable()) {
                galNavigation.requestStorage()
            }
            action.animeDestination?.let {
                animeRequestedDestinationName = it.name
                animeNavigationRequest++
            }
            // Desktop buttons already sit outside the drawer. Commit the new route now,
            // leaving the drawer and its frame barrier to actual drawer gestures.
            if (desktop && action.target == DrawerValue.Closed && !drawer.isOpen &&
                !drawer.isAnimationRunning && drawer.targetValue == DrawerValue.Closed) {
                action.rootCommitted = true
                if (action.openExperience) experienceOpen = true
                if (action.openToday && rootAvailable() && !restrictedMode) todayOpen = true
                return@LaunchedEffect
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
            if (drawerAction === action && action.openToday && rootAvailable() && !restrictedMode) todayOpen = true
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
            if (!animeMode) {
                if (retainAndroidSearch) searchExpanded = false
                browseActions.clearSearch()
            }
            model.closeReader()
            model.closeDetail()
            showUpdates()
        }
    }
    LaunchedEffect(openDownloadsRequest) {
        if (openDownloadsRequest > 0) {
            tagSearchVisible = false
            if (!animeMode) {
                if (retainAndroidSearch) searchExpanded = false
                browseActions.clearSearch()
            }
            model.closeReader()
            model.closeDetail()
            changeSection(Section.DOWNLOADS)
        }
    }
    val currentVideoSection by rememberUpdatedState(section)
    LaunchedEffect(localVideoPath) {
        val path = localVideoPath ?: return@LaunchedEffect
        todayOpen = false
        todayVisit = null
        if (currentVideoSection != Section.ANIME) {
            changeSection(Section.ANIME)
            snapshotFlow { currentVideoSection }.first { it == Section.ANIME }
        }
        model.services.anime.playLocalVideo(path)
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
    val galgameRoot = frame is Frame.Root && section == Section.GALGAME
    val animeRoot = frame is Frame.Root && section == Section.ANIME
    // Keep the session mounted while its fullscreen player requests rotation.
    val frameOrientationReady = AppOrientation(
        landscape = galgameRoot || animeRoot && animeFullscreen,
        immersiveLandscape = galgameRoot,
        awaitViewport = !animeRoot,
    )
    LaunchedEffect(frame.key) {
        if (desktopFindOwner != frame.key) desktopFindOwner = null
    }
    val landscapeWindow by remember(window) { derivedStateOf {
        val viewport = window.value
        viewport.width > viewport.height * 1.10f
    } }
    val canExpand by remember(window) { derivedStateOf { window.value.canExpandDesktopNavigation() } }
    val galgameNavigation = section == Section.GALGAME
    val landscapeLauncher = galgameNavigation && landscapeWindow
    var shellSize by remember { mutableStateOf(IntSize.Zero) }
    val cutoutPlacement = if (landscapeLauncher && platformKind == PlatformKind.ANDROID && frame is Frame.Root)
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
    val exteriorNavigationHost = LocalDesktopExteriorNavigationHost.current.takeIf {
        desktop && reading == null && !(section == Section.ANIME && animeImmersive)
    }
    // The single-row header has its own overflow menu. Even a narrow window needs the
    // medium picker: the legacy profile drawer cannot distinguish novels from manga.
    val desktopNavigationVisible = desktop && reading == null &&
        section != Section.GALGAME &&
        !(section == Section.ANIME && animeImmersive)
    val desktopWorkspaceBackdrop = if (desktop) rememberHazeState() else drawerBackdrop
    val desktopRoot = desktopNavigationVisible && frame is Frame.Root
    val desktopNavigationCanExpand = desktopNavigationVisible && canExpand
    val desktopNavigationWide = desktopNavigationCanExpand && desktopNavigationMode != 2
    val density = LocalDensity.current
    val desktopNavigationWidth = if (desktopNavigationWide) desktopNavigationLabelWidth(density.fontScale.coerceAtLeast(1f))
        else DesktopNavigationRailWidth
    val owningModule = rootTrail.moduleAt(rootPage)
    val profileSections = remember(contentProfile, owningModule, galgameNavigation, landscapeLauncher, restrictedMode) {
        val sections = if (galgameNavigation) {
            buildList {
                if (!landscapeLauncher) add(SidebarDestination(Section.DISCOVER))
                add(SidebarDestination(Section.SETTINGS))
            }
        } else if (owningModule == ContentModule.NOVEL) {
            NovelTab.entries.map { SidebarDestination(Section.NOVEL, novel = it) } +
                listOf(SidebarDestination(Section.SETTINGS, experience = true), SidebarDestination(Section.SETTINGS))
        } else if (contentProfile == ContentProfile.ANIME) {
            animeSidebarGroups.flatMap(AnimeSidebarGroup::destinations) +
                listOf(SidebarDestination(Section.SETTINGS, experience = true), SidebarDestination(Section.SETTINGS))
        } else {
            Section.entries.filter { it.availableIn(contentProfile) && (restrictedMode || it != Section.ACCOUNT) }
                .flatMap { if (it == Section.SETTINGS)
                    listOf(SidebarDestination(it, experience = true), SidebarDestination(it)) else listOf(SidebarDestination(it)) }
        }
        if (restrictedMode) sections else listOf(todayShortcut) + sections
    }
    // Section tools keep their native profile and source. The five launch destinations own no work data.
    val moduleShortcuts = remember(landscapeLauncher) {
        if (landscapeLauncher)
            moduleOrder.map { SidebarDestination(it.section, module = it) }
        else emptyList()
    }
    val currentModule = moduleShortcuts.firstOrNull { it.module == owningModule }
    val highlightedSection = when {
        animeMode && section == Section.ANIME -> SidebarDestination(Section.ANIME, animeDestination)
        section == Section.NOVEL -> SidebarDestination(Section.NOVEL, novel = pendingNovel ?: novelDestination)
        !galgameNavigation && !restrictedMode && section == Section.ACCOUNT -> SidebarDestination(Section.LIBRARY)
        else -> SidebarDestination(section)
    }
    val pendingSidebarDestination = drawerAction?.takeIf {
        it.destination != null && (it.profile == null || it.profile == contentProfile)
    }?.let { action ->
        SidebarDestination(action.destination!!, if (action.destination == Section.ANIME)
            action.animeDestination?.sidebarEntry() ?: animeDestination
            else null, novel = action.novelDestination)
    }
    val sidebarHeadings = when {
        galgameNavigation -> emptyMap()
        animeMode -> animeSidebarHeadings
        owningModule == ContentModule.NOVEL -> novelSidebarHeadings
        else -> mangaSidebarHeadings
    }
    val desktopSections = remember(desktop, profileSections, contentProfile, galgameNavigation, owningModule) {
        val localSections = profileSections.filterNot { it.section == Section.NOVEL }
        when {
            !desktop -> emptyList()
            galgameNavigation ->
                listOf(todayShortcut, SidebarDestination(Section.SETTINGS, experience = true), SidebarDestination(Section.SETTINGS))
            owningModule == ContentModule.NOVEL ->
                NovelTab.entries.map { SidebarDestination(Section.NOVEL, novel = it) } +
                    listOf(todayShortcut, SidebarDestination(Section.SETTINGS, experience = true), SidebarDestination(Section.SETTINGS))
            contentProfile == ContentProfile.ORDINARY -> localSections + SidebarDestination(Section.ACCOUNT)
            else -> localSections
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
                accountName = if (accountEntry) desktopAccountName else null, today = destination.today)
        }
    }
    val desktopSelection = pendingSidebarDestination ?: when {
        desktopNovel -> SidebarDestination(Section.NOVEL, novel = pendingNovel ?: novelDestination)
        section == Section.ACCOUNT -> SidebarDestination(Section.ACCOUNT)
        else -> highlightedSection
    }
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
    fun commitProfile(profile: ContentProfile, entry: Section? = null) {
        if (profile != contentProfile) {
            copyExploreOpen = false
            copyExploreReturnManga = null
            if (animeMode) {
                val anime = model.services.anime
                if (!anime.minimizePlayback()) anime.closeDetail()
            }
            model.cancelLibraryReading()
            model.closeReader()
            model.closeDetail()
            model.closeAuthor()
            model.closeSourceManagement()
            model.cancelSourceResumeChoice()
            tagSearchVisible = false
            recentReadingSelection = null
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
                destination = entry ?: profile.homeSection().takeIf { profile == ContentProfile.ANIME || profile == ContentProfile.GALGAME },
                profile = profile, startBranch = true)
        }
    }
    val requestProfile: (ContentProfile) -> Unit = { commitProfile(it) }
    val zones = remember {
        moduleOrder.filter { (it != ContentModule.GALGAME || galPlatformAvailable) &&
                (it != ContentModule.NOVEL || platformKind != PlatformKind.IOS) }
    }
    val zoneChoices = remember(zones) { zones.map { zone ->
        GlassTabChoice(if (zone == ContentModule.ADULT) "成人漫画" else zone.title, zone.icon)
    } }
    // A zone selects a medium, not simply a storage profile. Both devices can restore
    // a shelf in that medium, but must not reopen another medium or its settings.
    fun zoneStart(target: ContentModule): Long? =
        if (restrictedMode || target == ContentModule.ADULT || target == owningModule || rootPage.module == null) null
        else monotonicTimeMillis()
    fun selectZone(target: ContentModule) {
        val start = zoneStart(target)
        val previous = drawerAction
        rootTrail.cancelReplay()
        when {
            desktop && target == rootPage.module && section == Section.ACCOUNT -> changeSection(Section.LIBRARY)
            target == rootPage.module -> if (!desktop) drawerAction = DrawerAction(DrawerValue.Closed)
            target.profile == contentProfile -> {
                if (target == ContentModule.NOVEL && model.detail.value != null) model.closeDetail()
                openContentModule(target)
            }
            target == ContentModule.NOVEL -> commitProfile(target.profile, Section.NOVEL)
            target == ContentModule.MANGA && (ordinarySection.value == Section.NOVEL.name ||
                ordinarySection.value == Section.SETTINGS.name) -> commitProfile(target.profile, Section.DISCOVER)
            target == ContentModule.ADULT && restrictedSection.value == Section.SETTINGS.name ->
                commitProfile(target.profile, Section.DISCOVER)
            else -> commitProfile(target.profile)
        }
        if (drawerAction !== previous) drawerAction?.zoneSelectionAt = start
    }
    val desktopZones = if (desktop) zones.map { module ->
        val label = when {
            module == ContentModule.ADULT -> "成人漫画"
            module == ContentModule.GALGAME && galLibrary.value.activeSessions.any { galLibrary.value.runningGame(it)?.display != null } ->
                "${module.title} · 运行中"
            else -> module.title
        }
        DesktopZone(label, module.icon, module == owningModule, activity = {
            CoreActivity(model.downloads, compactController, profileIncludes, profileExcludes)
        }) { selectZone(module) }
    } else emptyList()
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
    LanReadingInvitationDialog(invitation, model.services.lanReadingSync::answerInvitation)
    MangaTrackingSheet(visible = mangaTrackingOpen && !restrictedMode,
        controller = model.services.mangaTracking,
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
    val openWorkspaceSearch: () -> Unit = search@{
        if (section == Section.GALGAME && !galNavigation.canSearch) return@search
        todayVisit = null
        workVisit = null
        workResults = null
        rootTrail.cancelReplay()
        if (galMode) {
            if (section != Section.GALGAME) changeSection(Section.GALGAME)
            galSearchRequest++
        } else if (animeMode) {
            if (section != Section.ANIME) changeSection(Section.ANIME)
            animeSearchRequest++
        } else if (owningModule == ContentModule.NOVEL) {
            requestedNovelName = null
            if (section != Section.NOVEL) changeSection(Section.NOVEL)
            novelSearchRequest++
        } else {
            // The regular reader/detail close paths retain their own positions and cancellation.
            copyExploreOpen = false
            copyExploreReturnManga = null
            if (section == Section.ANIME) model.services.anime.minimizePlayback()
            model.closeReader()
            model.closeDetail()
            tagSearchVisible = false
            recentReadingSelection = null
            drawerAction = null
            // A desktop search floats above the section that opened it.
            if (!desktop || frame !is Frame.Root) sectionName = Section.DISCOVER.name
            if (desktop && restrictedMode) scopedBrowse.setActive(true)
            if (!searchExpanded) browseActions.resumeBrowseSearch()
            desktopSearchReturnedFromDetail = false
            if (retainAndroidSearch) androidSearchReturnedFromDetail = false
            searchExpanded = true
            mangaSearchRequest++
        }
    }
    if (recentReadingOpen) androidx.compose.runtime.key(restrictedMode) {
        RecentReadingSheet(ordinaryHistory, model.repository, model.library,
            initialBook = recentReadingSelection?.takeIf(String::isNotEmpty),
            onDismiss = { recentReadingSelection = null },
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
            TagSearchSheet(backdrop = drawerBackdrop,
                onDismiss = { tagSearchVisible = false; browseActions.clearSearch() }) { panelHeight, dismiss ->
                val open: (Manga) -> Unit = { manga ->
                    selectedCover = null
                    dismiss()
                    model.openManga(manga)
                }
                DiscoverySearchResults(browse, expanded = true, active = true,
                    translationGroupAvailable = !restrictedMode,
                    sourceControls = if (restrictedMode) { { onPresence -> SourceCapabilityBrowseControls(scopedBrowse,
                        model.repository, manageProfileSources, { id -> sourceDetailsManga = null; sourceDetailsId = id }, model.starterSources,
                        backdrop = drawerBackdrop, onSearchTag = openScopedTagSearch,
                        onPresenceChange = onPresence, onOpenSourceAccount = recoverProfileAccount) } } else null,
                    maxHeight = panelHeight, repository = model.repository, onRefresh = browseActions::refresh,
                    onRetry = browseActions::retryBrowse, onRetrySource = browseActions::retrySearchSource,
                    onMore = browseActions::loadMore, onOpen = open,
                    onTarget = { browseActions.setSearchTarget(SearchTarget.TAG) }, onTag = browseActions::toggleSearchTag,
                    onRetryTags = browseActions::retrySearchTags, tagsOnly = true, onTagQuery = browseActions::setQuery,
                    history = if (desktop && !restrictedMode) ordinaryHistory else emptyList(),
                    onContinue = if (desktop && !restrictedMode) { record ->
                        dismiss()
                        model.continueReading(record)
                    } else null,
                    desktopActions = if (desktop && !restrictedMode) { manga -> listOf(
                        DesktopMenuAction("详情与目录", icon = Icons.Outlined.ViewList) { open(manga) },
                        desktopShelfAction(manga.id in favoriteIds) { model.toggleFavorite(manga) },
                    ) } else null,
                    backdrop = drawerBackdrop)
            }
        }
    }
    val darkSystem = desktopGlass || isSystemInDarkTheme()
    val lightRootBars = !darkSystem && section != Section.GALGAME
    SystemBarAppearance(lightStatus = lightRootBars, lightNavigation = lightRootBars,
        active = frame is Frame.Root && !(section == Section.ANIME && animeImmersive))

    val landscapeToolScroll = key(contentProfile, profileSections) { rememberScrollState() }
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
            (314.dp + 58.dp * (size.fontScale - 1f)).coerceAtMost(minOf(maxWidth, 392.dp))
        }
    } }
    var measuredDrawerWidth by remember { mutableFloatStateOf(0f) }
    var drawerSheet by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val drawerWidthPx = measuredDrawerWidth.takeIf { it > 0f } ?: with(density) { drawerWidth.toPx() }
    // Both ends of a swipe read the drawer position in their draw phase only.
    val navigationFold = remember(drawer, drawerWidthPx, motion) {
        derivedStateOf {
            val offset = drawer.currentOffset
            if (!motion || !offset.isFinite() || drawerWidthPx <= 0f) 0f
            else (1f + offset / drawerWidthPx).coerceIn(0f, 1f)
        }
    }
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
            val start = zoneStart(module)
            rootTrail.cancelReplay()
            if (destination == currentModule && section == module.section) {
                drawerAction = DrawerAction(DrawerValue.Closed).also { it.pickedRow = destination }
                return@selectDrawer
            }
            if (animeMode && module != ContentModule.ANIME) {
                val anime = model.services.anime
                if (!anime.minimizePlayback()) anime.closeDetail()
            }
            feedback.perform(FeelEvent.Selection)
            openContentModule(module)
            drawerAction?.zoneSelectionAt = start
        } else if (destination in profileSections) {
            if ((pendingSidebarDestination ?: highlightedSection) != destination)
                feedback.perform(FeelEvent.Selection)
            else if (galgameNavigation) {
                drawerAction = DrawerAction(DrawerValue.Closed).also { it.pickedRow = destination }
                return@selectDrawer
            }
            rootTrail.cancelReplay()
            if (destination.today && !restrictedMode) drawerAction = DrawerAction(DrawerValue.Closed, openToday = true)
            else if (destination.experience) drawerAction = DrawerAction(DrawerValue.Closed, openExperience = true)
            else if (destination.anime != null) navigateAnime(destination.anime)
            else if (destination.novel != null) {
                drawerAction = DrawerAction(DrawerValue.Closed, Section.NOVEL, ContentProfile.ORDINARY,
                    novelDestination = destination.novel)
            } else changeSection(destination.section)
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
        LocalWallpaperActive provides (frame is Frame.Root && (hasWallpaper || desktopGlass ||
            (hasWash && section != Section.GALGAME)) &&
            !(section == Section.ANIME && animeImmersive)),
        LocalMotionKeyboardFocus provides (platformKind == PlatformKind.ANDROID && frame !is Frame.Reader && !animeImmersive),
    ) {
    var settingsFindRequest by remember(section, frame.key) { mutableIntStateOf(0) }
    var downloadFindRequest by remember { mutableIntStateOf(0) }
    val shellOverlayOpen = todayOpen || sourceManagement != null || sourceResumeChoice != null || authorWorks != null ||
        recentReadingOpen || tagSearchVisible || experienceOpen || profileSourcesOpen || sourceSettingsOpen ||
        sourceDetailsEntry != null || copySyncOpen || lanReadingSyncOpen || mangaTrackingOpen || adultProgressOpen
    var copyFindRequest by remember(frame.key) { mutableIntStateOf(0) }
    var libraryFindRequest by remember(section, frame.key, contentProfile) { mutableIntStateOf(0) }
    val desktopShortcutsActive = desktop && !drawerVisible && !rootHandoff && !shellOverlayOpen
    val previousSection = rootTrail.target(-1)
    val nextSection = rootTrail.target(1)
    val animeOwnsBack = section == Section.ANIME && (animeNestedBack || animeImmersive)
    val novelOwnsBack = section == Section.NOVEL && novelNestedBack
    val galOwnsBack = section == Section.GALGAME && galNestedBack
    val desktopSearchExpanded = desktop && searchExpanded && !animeMode && !galMode && section != Section.NOVEL
    val desktopSearchOpen = desktopSearchExpanded && frame is Frame.Root
    // Keep the grid outside the retiring root while a detail or reader covers it.
    // Private search keys stay in memory and retire with this profile's search.
    val searchPositions = if (desktopSearchExpanded ||
        retainAndroidSearch && section == Section.DISCOVER && searchExpanded) {
        key(profileKey) {
            rememberSearchPositions(inMemoryOnly = restrictedMode)
        }
    } else null
    val canReturnDesktop = reading != null || detail != null || copyExploreOpen || animeOwnsBack || novelOwnsBack ||
        galOwnsBack || desktopSearchOpen || previousSection != null
    val canAdvanceDesktop = frame is Frame.Root && !animeOwnsBack && !novelOwnsBack && !galOwnsBack &&
        !desktopSearchOpen && nextSection != null
    fun revisitRoot(step: Int) {
        val page = rootTrail.request(step) ?: return
        copyExploreOpen = false
        copyExploreReturnManga = null
        if (animeMode && page.section != Section.ANIME) {
            val anime = model.services.anime
            if (!anime.minimizePlayback()) anime.closeDetail()
        }
        model.cancelLibraryReading()
        drawerAction = DrawerAction(DrawerValue.Closed, page.section, page.profile, page.anime,
            novelDestination = page.novel)
    }
    val todayAvailable = frame is Frame.Root && !restrictedMode && !animeImmersive && !animeFullscreen &&
        !restoringAnimeVideo && libraryOpening == null
    var agendaTicket by remember { mutableIntStateOf(0) }
    DesktopAgendaReminder(todayAvailable && !todayOpen && !drawerVisible && !rootHandoff)
    LaunchedEffect(openAgendaRequest) {
        if (openAgendaRequest <= 0) return@LaunchedEffect
        if (!todayAvailable || drawerVisible || rootHandoff || drawerAction != null ||
            recentReadingOpen || tagSearchVisible || desktopSearchOpen || !todayOpen && shellOverlayOpen) {
            PlatformNotices.show("可从「我的今天」查看追更日历。")
        } else {
            agendaTicket = openAgendaRequest
            todayOpen = true
        }
    }
    if (!todayOpen && agendaTicket != 0) SideEffect { agendaTicket = 0 }
    if (todayOpen && !todayAvailable) SideEffect { todayOpen = false }
    val returningWork = workVisit
    if (returningWork != null) {
        val nested = when (returningWork.module) {
            ContentModule.MANGA -> detail != null || reading != null
            ContentModule.ANIME -> animeWorkOpen || animeImmersive
            ContentModule.NOVEL -> novelNestedContent
            ContentModule.GALGAME -> gameWorkOpen
            ContentModule.ADULT -> false
        }
        val ready = drawerAction == null && !rootHandoff && !drawerVisible && todayVisit == null
        val blocked = restrictedMode || restoringAnimeVideo || localVideoPath != null || todayOpen
        LaunchedEffect(returningWork, ready, nested, blocked, rootPage.module, todayAvailable, shellOverlayOpen) {
            if (blocked || ready && returningWork.module != rootPage.module) {
                if (workVisit === returningWork) workVisit = null
            } else if (ready && nested) {
                returningWork.entered = true
            } else if (ready && returningWork.entered && todayAvailable && !shellOverlayOpen) {
                // A committed return to the root must outlive the frame between a reader and its directory.
                withFrameNanos { }
                if (workVisit === returningWork && drawerAction == null && todayVisit == null &&
                    model.detail.value == null && model.reading.value == null) {
                    workResults = returningWork.results
                    workVisit = null
                    todayOpen = true
                }
            }
        }
    }
    if (todayOpen && todayAvailable) {
        val visit: (TodayVisit) -> Unit = open@{ target ->
            if (!todayOpen) return@open
            todayOpen = false
            val results = workResults
            workResults = null
            if (drawerAction != null || restrictedMode || target.module !in zones ||
                model.detail.value != null || model.reading.value != null) return@open
            if (target is TodayVisit.Online && !target.work.canVisit(model, wallpaperContext)) {
                PlatformNotices.show("作品或来源已变化，请重新搜索。")
                return@open
            }
            if (target is TodayVisit.Game && galLibrary.value.items.orEmpty().none {
                    it.id == target.id && it.addedAt == target.addedAt && !it.hidden
                }) {
                PlatformNotices.show("游戏库记录已变化，请重新选择。")
                return@open
            }
            workVisit = results?.takeUnless { target is TodayVisit.Downloads }?.let { WorkVisit(target.module, it) }
            rootTrail.cancelReplay()
            copyExploreOpen = false
            copyExploreReturnManga = null
            model.cancelLibraryReading()
            selectedCover = null
            focus.clearFocus(force = true)
            keyboard?.hide()
            if (section == Section.ANIME && target.module != ContentModule.ANIME) {
                val anime = model.services.anime
                if (!anime.minimizePlayback()) anime.closeDetail()
            }
            if (target is TodayVisit.Downloads) {
                if (searchExpanded) {
                    searchExpanded = false
                    browseActions.suspendBrowseSearch()
                }
                novelReturnPage = null
                drawerAction = DrawerAction(DrawerValue.Closed,
                    if (target.kind == TodayKind.MANGA) Section.DOWNLOADS else target.module.section,
                    target.module.profile,
                    animeDestination = AnimeWorkspaceDestination.DOWNLOADS.takeIf { target.kind == TodayKind.ANIME },
                    novelDestination = NovelTab.DOWNLOADS.takeIf { target.kind == TodayKind.NOVEL },
                    todayVisit = target.takeIf { target.kind == TodayKind.GAME && !target.gameStorage }
                ).apply { revealGalStorage = target.gameStorage }
                return@open
            }
            // Keep a same-zone page on Back. For a cross-zone comic, return to Discover
            // for an online match or the library for a personal entry.
            val destination = if (target.module == ContentModule.MANGA) {
                if (searchExpanded) {
                    searchExpanded = false
                    browseActions.suspendBrowseSearch()
                }
                when {
                    rootPage.module == ContentModule.MANGA -> section
                    target is TodayVisit.Online -> Section.DISCOVER
                    else -> Section.LIBRARY
                }
            } else target.module.section
            novelReturnPage = rootPage.takeIf {
                results == null && target is TodayVisit.Novel && target.resume && it.section != Section.NOVEL
            }
            drawerAction = DrawerAction(DrawerValue.Closed, destination, target.module.profile,
                animeDestination = AnimeWorkspaceDestination.HOME.takeIf { target.module == ContentModule.ANIME },
                todayVisit = target)
        }
        TodayHub(model, ordinaryFavorites, ordinaryHistory, drawerBackdrop,
            agendaTicket = agendaTicket,
            returning = workResults,
            onLeaveWorks = { workResults = it },
            onDismiss = { todayOpen = false; workResults = null },
            onManga = { book, point, target -> visit(TodayVisit.Comic(book, point, target)) },
            onNovel = { id, resume, point, event -> visit(TodayVisit.Novel(id, resume, point, event)) },
            onAnime = { id, resume, point, next, event -> visit(TodayVisit.Anime(id, resume, point, next, event)) },
            onGame = { id, addedAt -> visit(TodayVisit.Game(id, addedAt)) },
            onLocal = { kind, gameStorage -> visit(TodayVisit.Downloads(kind, gameStorage)) },
            onOnline = { work -> visit(TodayVisit.Online(work)) })
    }
    // The retiring page can remain composed during the transition. Only the new root can
    // consume this instance, and a delayed callback cannot consume a subsequent request.
    val pendingVisit = todayVisit
    fun finishVisit() {
        if (todayVisit === pendingVisit) todayVisit = null
    }
    fun rejectWorkVisit() {
        if (returningWork != null && workVisit === returningWork && pendingVisit?.module == returningWork.module) {
            workVisit = null
            if (todayAvailable && !restrictedMode && drawerAction == null && !shellOverlayOpen) {
                workResults = returningWork.results
                todayOpen = true
            }
        }
    }
    if (pendingVisit != null) LaunchedEffect(pendingVisit, frame.key, rootHandoff, drawerAction, restoringAnimeVideo) {
        if (rootHandoff || drawerAction != null || todayVisit !== pendingVisit) return@LaunchedEffect
        if (restrictedMode || frame !is Frame.Root || pendingVisit.module != rootPage.module || restoringAnimeVideo ||
            model.detail.value != null || model.reading.value != null) {
            if (workVisit === returningWork) workVisit = null
            finishVisit()
        } else if (pendingVisit is TodayVisit.Comic) {
            returningWork?.entered = true
            finishVisit()
            pendingVisit.open(model)
        } else if (pendingVisit is TodayVisit.Online) {
            val work = pendingVisit.work as? OnlineWork.Comic ?: return@LaunchedEffect
            returningWork?.entered = true
            finishVisit()
            if (work.canVisit(model, wallpaperContext)) model.openMangaDirectory(work.manga)
            else PlatformNotices.show("漫画来源已变化，请重新搜索。")
        }
    }
    val desktopBack: () -> Unit = {
        when {
            reading != null -> model.returnToMangaDetail()
            detail != null -> model.closeDetail()
            copyExploreOpen -> backFromCopyExplore()
            animeOwnsBack -> animeBackRequest++
            novelOwnsBack -> novelBackRequest++
            desktopSearchOpen -> {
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
        // Each workspace handles its own nested reader, player or detail before root history.
        (section == Section.ANIME || desktopNovel) && frame is Frame.Root -> desktopBackAction
        else -> windowHistoryBack ?: desktopBackAction
    }
    val desktopForwardAction = desktopForward.takeIf { desktopShortcutsActive && canAdvanceDesktop }
    val navigateDesktop: (Int, Boolean) -> Unit = navigate@{ index, floating ->
        val destination = desktopSections.getOrNull(index) ?: return@navigate
        if (destination == pendingSidebarDestination) return@navigate
        if (destination == desktopSelection && frame is Frame.Root && !destination.experience && !animeOwnsBack && !novelOwnsBack) {
            if (desktopSearchOpen) desktopBack()
            if (floating) drawerAction = DrawerAction(DrawerValue.Closed)
            return@navigate
        }
        rootTrail.cancelReplay()
        if (destination.today) {
            if (!restrictedMode && frame is Frame.Root && !shellOverlayOpen && !animeImmersive && !animeFullscreen)
                drawerAction = DrawerAction(DrawerValue.Closed, openToday = true)
        } else if (destination.novel != null) {
            if (desktopNovel && !floating && drawerAction == null) requestNovelTab(destination.novel)
            else drawerAction = DrawerAction(DrawerValue.Closed, Section.NOVEL, ContentProfile.ORDINARY,
                novelDestination = destination.novel)
        } else if (destination.experience) {
            if (floating) drawerAction = DrawerAction(DrawerValue.Closed, openExperience = true)
            else experienceOpen = true
        } else {
            copyExploreOpen = false
            copyExploreReturnManga = null
            model.closeDetail()
            tagSearchVisible = false
            recentReadingSelection = null
            if (destination.anime != null) navigateAnime(destination.anime)
            else {
                if (!animeMode) searchExpanded = destination.section == Section.DISCOVER && browseActions.state.value.isSearch
                // Local tabs can switch in the input event itself. Cross-profile switches,
                // open drawers and pending route changes still use the coordinated handoff.
                if (desktopRoot && !floating && !animeMode && !galMode && !drawerVisible &&
                    drawerAction == null && destination.section.availableIn(contentProfile)) {
                    model.cancelLibraryReading()
                    sectionName = destination.section.name
                } else changeSection(destination.section)
            }
        }
    }
    val openDesktopUpdates: () -> Unit = {
        if (desktopShortcutsActive && updateOffer != null) {
            rootTrail.cancelReplay()
            tagSearchVisible = false
            recentReadingSelection = null
            model.closeDetail()
            if (section == Section.SETTINGS) openUpdateSettings = true else showUpdates()
        }
    }
    val openDesktopSettings: () -> Unit = {
        val index = desktopSections.indexOfFirst { it.isAppShortcut }
        if (index >= 0) navigateDesktop(index, false) else changeSection(Section.SETTINGS)
    }
    val desktopNavigation: @Composable (State<Float>, Boolean) -> Unit = { labels, floating ->
        DesktopNavigationPane(labels, contentProfile, desktopDestinations, desktopSections.indexOf(desktopSelection),
            onSelectProfile = requestProfile, onNavigate = { navigateDesktop(it, floating) },
            onManageSources = if (galMode || owningModule == ContentModule.NOVEL) null else ({
                if (floating) drawerAction = DrawerAction(DrawerValue.Closed)
                manageProfileSources()
            }),
            onSearch = if (section == Section.GALGAME && !galNavigation.canSearch ||
                !floating && frame is Frame.Root &&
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
    val exteriorNavigation: (@Composable () -> Unit)? = exteriorNavigationHost?.let { host ->
        @Composable {
            host(desktopShortcutsActive) { open, toggle, dismiss ->
                DesktopExteriorNavigation(desktopZones, onOpenSettings = openDesktopSettings, open = open,
                    update = updateOffer, onOpenUpdates = openDesktopUpdates,
                    toggle = toggle, dismiss = dismiss)
            }
        }
    }
    val sharedZoneNavigation = owningModule == ContentModule.MANGA || owningModule == ContentModule.ADULT ||
        owningModule == ContentModule.ANIME || desktopNovel
    val canPickZone = desktopShortcutsActive && exteriorNavigationHost == null &&
        (desktopNavigationVisible || galgameRoot) && LocalWindowInfo.current.isWindowFocused
    val zoneKeyboardRequest = remember(frame.key, canPickZone) { mutableStateOf(false) }
    var zoneShortcutDown by remember(zoneKeyboardRequest) { mutableStateOf(false) }
    val localDesktopNavigation: (@Composable () -> Unit)? =
        if (desktopNavigationVisible && sharedZoneNavigation && frame is Frame.Root &&
            section != Section.SETTINGS && section != Section.ACCOUNT && !animeNestedContent &&
            !(desktopNovel && novelNestedContent)) {
            @Composable {
                DesktopLocalNavigation(desktopDestinations, desktopSections.indexOf(desktopSelection),
                    enabled = desktopShortcutsActive, zones = if (exteriorNavigation == null) desktopZones else emptyList(),
                    backdrop = desktopWorkspaceBackdrop, keyboardRequest = zoneKeyboardRequest,
                    onNavigate = { navigateDesktop(it, false) }, onSearch = openWorkspaceSearch,
                    searchLabel = when { desktopNovel -> "搜索轻小说"; animeMode -> "搜索番剧"; else -> "搜索漫画" },
                    sourcesLabel = if (animeMode) "管理片源" else "管理漫画来源",
                    onManageSources = if (desktopNovel) null else manageProfileSources,
                    onBack = desktopHistoryBack, onForward = desktopForwardAction)
            }
        } else null
    DesktopNavigationWorkspace(
        visible = desktopNavigationVisible, expanded = desktopNavigationWide, sidebarWidth = desktopNavigationWidth,
        backdrop = drawerBackdrop, workspaceBackdrop = desktopWorkspaceBackdrop,
        wallpaper = {
            if (desktopRoot && hasWallpaper) AppWallpaper(wallpaperStore, Modifier.fillMaxSize(),
                active = !todayOpen && !recentReadingOpen && !tagSearchVisible, underCatalogue = section.usesCatalogueVeil)
            else if (desktopRoot && desktopNovel)
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface.copy(alpha = 1f)))
            else if (desktopRoot && !desktopGlass && section != Section.GALGAME && !(section == Section.ANIME && animeImmersive))
                Box(Modifier.fillMaxSize().interfaceWash())
            if (desktopRoot && !hasWallpaper && !desktopNovel && section != Section.GALGAME && !animeImmersive) {
                PersonaBackdrop(section)
            }
        }, navigation = { desktopNavigation(it, false) },
        exteriorNavigation = exteriorNavigation,
        localNavigation = localDesktopNavigation,
        topNavigation = {
            DesktopEditorialNavigation(desktopZones, onOpenSettings = openDesktopSettings, backdrop = desktopWorkspaceBackdrop,
                update = updateOffer, onOpenUpdates = openDesktopUpdates,
                keyboardRequest = zoneKeyboardRequest, enabled = desktopShortcutsActive)
        },
        // DesktopPerformance already observes the window's wheel, drag and key events.
        // Do not take the policy lock a second time on each Compose pointer sample.
        modifier = Modifier.desktopHistoryButtons(desktopHistoryBack, desktopForwardAction).then(if (!preferHighRefresh) Modifier else
            Modifier.preferredFrameRate(FrameRateCategory.High)).then(if (desktop) Modifier else Modifier.pointerInput(experience) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    if (event.type == PointerEventType.Scroll || event.changes.any { it.pressed }) experience.noteInteraction()
                }
            }
        }).onPreviewKeyEvent { event ->
            if (!desktop && event.type == KeyEventType.KeyDown) experience.noteInteraction()
            // Match the exterior window. Releasing Alt before N still completes the chord.
            if (canPickZone && event.key == Key.N && (zoneShortcutDown || event.type == KeyEventType.KeyDown &&
                    event.isAltPressed && !event.isCtrlPressed && !event.isShiftPressed && !event.isMetaPressed)) {
                zoneShortcutDown = event.type != KeyEventType.KeyUp
                if (!zoneShortcutDown) zoneKeyboardRequest.value = true
                true
            } else if (desktopShortcutsActive && frame is Frame.Root && !restrictedMode && !desktopSearchOpen &&
                !animeImmersive && !animeFullscreen && !animeOwnsBack && !novelOwnsBack &&
                (section != Section.GALGAME || galNavigation.canSearch) &&
                event.key == Key.K && event.isCtrlPressed && event.isShiftPressed && !event.isAltPressed && !event.isMetaPressed) {
                if (event.type == KeyEventType.KeyUp) drawerAction = DrawerAction(DrawerValue.Closed, openToday = true)
                true
            } else if (desktopShortcutsActive && !desktopSearchOpen &&
                (frame is Frame.CopyExplore && copyLayerBack == null ||
                    frame is Frame.Root && !copyExploreOpen && (section == Section.DISCOVER || section == Section.BOARDS && !restrictedMode)) &&
                !event.isAltPressed && !event.isShiftPressed && !event.isMetaPressed &&
                (event.key == Key.F5 && !event.isCtrlPressed || event.key == Key.R && event.isCtrlPressed)) {
                if (event.type == KeyEventType.KeyUp) {
                    if (frame is Frame.CopyExplore) {
                        val pane = model.copyExplore.state.value
                        if (!pane.loading && !pane.loadingMore && !pane.refreshing) model.copyExplore.refresh()
                    } else if (section == Section.BOARDS) model.siteRankings.refresh() else browseActions.refresh()
                }
                true
            } else if (desktopShortcutsActive && event.isCtrlPressed && !event.isAltPressed && !event.isShiftPressed && !event.isMetaPressed &&
                (section != Section.GALGAME || galNavigation.canSearch) &&
                (event.key == Key.K || event.key == Key.F &&
                    (desktopSearchOpen || section != Section.ANIME || frame !is Frame.Root))) {
                if (event.type == KeyEventType.KeyDown) {
                    val findInBook = event.key == Key.F && (frame is Frame.Reader ||
                        frame is Frame.Detail && frame.state.rankedWork == null)
                    if (desktopSearchOpen) {
                        desktopSearchReturnedFromDetail = false
                        mangaSearchRequest++
                    } else if (event.key == Key.F && frame is Frame.CopyExplore) {
                        copyFindRequest++
                    } else if (event.key == Key.F && frame is Frame.Root && section == Section.SETTINGS) {
                        settingsFindRequest++
                    } else if (event.key == Key.F && frame is Frame.Root && section == Section.LIBRARY) {
                        libraryFindRequest++
                    } else if (event.key == Key.F && frame is Frame.Root && section == Section.DOWNLOADS) {
                        downloadFindRequest++
                    } else if (event.key == Key.F && section == Section.NOVEL &&
                        (novelNestedContent || novelFindAvailable || (pendingNovel ?: novelDestination).feed == null)) {
                        // A loading or modal directory still owns Ctrl+F. Never replace it with a global search.
                        if (novelFindAvailable) novelFindRequest++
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
                // The focused episode list or library gets Ctrl+F before workspace search.
                desktopShortcutsActive && section == Section.ANIME && frame is Frame.Root &&
                    event.key == Key.F && event.isCtrlPressed && !event.isShiftPressed &&
                    !event.isAltPressed && !event.isMetaPressed -> {
                    if (event.type == KeyEventType.KeyUp) openWorkspaceSearch()
                    true
                }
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
    val drawerAcceptsSwipes = frame is Frame.Root && !desktopNavigationVisible && !todayOpen &&
        section != Section.ANIME && section != Section.GALGAME &&
        (drawerVisible || platformKind != PlatformKind.ANDROID ||
            !(section == Section.DISCOVER && searchExpanded || novelOwnsBack))
    EdgeAnchoredNavigationDrawer(onLeft = cutoutMenuOnLeft,
        modifier = Modifier.fillMaxSize().then(
            // A windowed player hides the navigation rail, but still uses the live window backing.
            if (desktopRoot || desktopGlass) Modifier else Modifier.background(MaterialTheme.colorScheme.surfaceVariant))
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
            val useGlassTools = galgameNavigation || !desktop
            val closeLabel = if (landscapeLauncher) "关闭工具" else "关闭导航"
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
                    LandscapeToolsPanel(profileSections, moduleShortcuts, contentProfile,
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
                        val drawerScene = rememberSceneArrival(Unit, drawerVisible)
                        val selection = pendingSidebarDestination ?: highlightedSection
                        val (destinations, tools) = remember(profileSections, galgameNavigation) {
                            profileSections.filterNot {
                                it.section == Section.NOVEL && it.novel == null || galgameNavigation && it.section == Section.DISCOVER
                            }.partition { it.today || it.section != Section.SETTINGS }
                        }
                        val rows = remember(destinations, sidebarHeadings) {
                            sidebarNavigationRows(destinations.map { sidebarHeadings[it] })
                        }
                        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
                            .semantics { paneTitle = if (galgameNavigation) "工具" else "${contentProfile.title}导航" }
                            .then(if (drawerCanSelect) Modifier else Modifier.clearAndSetSemantics { }
                                .focusProperties { canFocus = false })
                            .padding(horizontal = if (compactLandscape) 8.dp else 12.dp,
                                vertical = if (compactLandscape) 4.dp else 8.dp)) {
                            Row(Modifier.fillMaxWidth().sceneArrival(drawerScene, 0, 6.dp)
                                .padding(start = if (compactLandscape) 8.dp else 12.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                KayoMark(LocalPlatformAccessibilityPreferences.current.increaseContrast, unfold = navigationFold)
                                Spacer(Modifier.width(8.dp))
                                Text(APP_DISPLAY_NAME, Modifier.weight(1f).semantics { heading() },
                                    style = MaterialTheme.typography.titleLarge, letterSpacing = (-.5f).sp,
                                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (!galMode && owningModule != ContentModule.NOVEL) {
                                    val sourcesLabel = if (animeMode) "管理片源" else "管理当前漫画来源"
                                    MotionIconButton(modifier = Modifier.size(44.dp),
                                        enabled = drawerCanSelect && !rootHandoff, onClick = manageProfileSources,
                                        tooltip = sourcesLabel) {
                                        Icon(Icons.Outlined.Tune, sourcesLabel, Modifier.size(19.dp))
                                    }
                                }
                                MotionIconButton(modifier = Modifier.size(44.dp), enabled = drawerCanSelect,
                                    onClick = { drawerAction = DrawerAction(DrawerValue.Closed) }, tooltip = closeLabel) {
                                    Icon(Icons.Outlined.Close, closeLabel, Modifier.size(19.dp))
                                }
                            }
                            val moduleChoices = remember(zones) { zones.map { zone ->
                                GlassTabChoice(when (zone) {
                                    ContentModule.GALGAME -> "游戏"
                                    ContentModule.ADULT -> "成人"
                                    ContentModule.NOVEL -> "小说"
                                    else -> zone.title
                                }, zone.icon)
                            } }
                            val moduleTabs: @Composable () -> Unit = {
                                Box(Modifier.fillMaxWidth().sceneArrival(drawerScene, 1, 8.dp)) {
                                    DrawerModuleTabs(moduleChoices, zones.indexOfFirst { it == owningModule }, compactLandscape,
                                        enabled = drawerCanSelect && !rootHandoff, onSelect = { selectZone(zones[it]) })
                                }
                            }
                            val toolsRow: @Composable () -> Unit = {
                                if (!desktop) updateOffer?.let { offer ->
                                    UpdateDrawerLink(offer, updateSample, drawerCanSelect && !rootHandoff) {
                                        if (canSelectDrawer()) {
                                            rootTrail.cancelReplay()
                                            showUpdates()
                                        }
                                    }
                                }
                                if (tools.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    tools.forEach { destination ->
                                        DrawerDestinationLink(destination, contentProfile, destination == selection,
                                            drawerCanSelect, Modifier.weight(1f).onGloballyPositioned {
                                                drawerTargets[destination] = it.boundsInRoot()
                                            }, compact = true, onSelect = selectDrawer)
                                    }
                                }
                            }
                            // Keep at least one full destination reachable on short, split-screen
                            // and large-type windows. In those cases the tools travel with the list.
                            val pinTools = !compactLandscape && window.value.height >= 400.dp * density.fontScale.coerceAtLeast(1f)
                            if (pinTools) moduleTabs()
                            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(drawerScroll)) {
                                if (!pinTools) moduleTabs()
                                val listBounds = Modifier.fillMaxWidth()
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
                                        val arrived = itemModifier.sceneArrival(drawerScene, 2 + index / 2, 9.dp)
                                        when (val row = rows[index]) {
                                            is SidebarNavigationRow.Heading -> SidebarGroupLabel(row.title, arrived)
                                            is SidebarNavigationRow.Destination -> {
                                                val destination = destinations[row.index]
                                                DrawerDestinationLink(destination, contentProfile, destination == selection,
                                                    drawerCanSelect, arrived.fillMaxWidth().onGloballyPositioned {
                                                        drawerTargets[destination] = it.boundsInRoot()
                                                    }, onSelect = selectDrawer)
                                            }
                                        }
                                    }
                                }
                                if (!pinTools) toolsRow()
                            }
                            if (pinTools) toolsRow()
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
                        if (motion && !desktop) withFrameNanos { }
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
                         else reading != null || detail != null || copyExploreOpen ||
                             (previousSection != null || current is Frame.Root && landscapeLauncher) &&
                                 !animeOwnsBack && !novelOwnsBack &&
                                 !(current is Frame.Root && section == Section.DISCOVER && searchExpanded)),
                    state = currentBack,
                ) {
                    when {
                        desktop -> desktopBackAction?.invoke()
                        reading != null -> model.returnToMangaDetail()
                        detail != null -> model.closeDetail()
                        copyExploreOpen -> backFromCopyExplore()
                        previousSection != null -> revisitRoot(-1)
                        else -> changeSection(Section.DISCOVER)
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
                        contentAlignment = Alignment.Center) {
                            QuietLoading(if (galgameRoot) "正在打开 Galgame" else "正在切回竖屏")
                        }
                } else when (current) {
                    Frame.CopyExplore -> savedState.SaveableStateProvider(current.key) {
                        val visibleVisit = current.key == frame.key
                        val interactive = visibleVisit && !currentBack.gesturing && !currentBack.completed
                        CopyExploreScreen(
                            controller = model.copyExplore, repository = model.repository,
                            history = if (restrictedMode) emptyList() else ordinaryHistory,
                            onContinue = { record ->
                                if (interactive && !restrictedMode && model.library.progressFor(record.manga.id) == record)
                                    model.continueReading(record)
                            },
                            findRequest = copyFindRequest,
                            onNestedBack = { copyLayerBack = it },
                            active = interactive,
                            // An Android back preview blocks input but does not open a new visit when cancelled.
                            visitActive = if (platformKind == PlatformKind.ANDROID) visibleVisit else interactive,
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
                            val sourceStandbys by model.readerSourceStandbys.collectAsStateWithLifecycle()
                            val standbyAvailability by model.readerSourceStandbyAvailability.collectAsStateWithLifecycle()
                            val sourceSwitchUndoAvailable by model.readerSourceSwitchUndoAvailable.collectAsStateWithLifecycle()
                            val nextChapterPreparation by model.nextChapterPreparation.collectAsStateWithLifecycle()
                            val sourceResumePolicy by model.sourceResumePolicy.collectAsStateWithLifecycle()
                            ReaderScreen(
                                manga = current.session.manga, chapters = current.session.chapters,
                                adultProfile = current.session.manga.sourceId in privateSourceIds,
                                adultSourceIds = privateSourceIds,
                                initialChapterId = current.session.chapterId,
                                initialCollection = current.session.collection,
                                startAtBeginning = current.session.startAtBeginning,
                                initialPageIndex = current.session.initialPageIndex,
                                resumeRecent = current.session.resumeRecent,
                                downloadedRead = current.session.downloadedRead,
                                offlineSourceRegistry = model.bodySources,
                                sourceResumePolicy = sourceResumePolicy,
                                onSourceResumePolicy = model::setSourceResumePolicy,
                                repository = model.repository, libraryStore = model.library, downloadStore = model.downloads,
                                communityRepository = model.community,
                                reviewRepository = model.reviews,
                                onBack = model::returnToMangaDetail, onRequestNotificationPermission = onRequestNotifications,
                                onChapterVisible = model::onChapterVisible,
                                cloudOwner = account.profile?.username?.takeUnless { account.busy || restrictedMode },
                                onConfirmedCloudChapter = model::onConfirmedCloudChapter,
                                onReadingProgress = model::onMangaReadingProgress,
                                onNearChapterEnd = model::prefetchNextChapter,
                                onRetryNextManifest = model::retryNextChapterManifest,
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
                                sourceSwitchRequest = sourceOperation.requestId,
                                onDismissSourceSwitch = { request ->
                                    if (model.reading.value === current.session &&
                                        model.chapterSourceOperation.value.requestId == request) model.cancelSourceSelection()
                                },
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
                        val workId = current.state.manga.id
                        val sourceCatalogErrors by model.repository.sourceErrors.collectWorkState(workId)
                        val sourceDiscovery by model.repository.sourceDiscovery.collectWorkState(workId)
                        val chapterPreparations by key(model, workId) {
                            val initial = remember { model.chapterPreparations.value.filter { it.manga.id == workId } }
                            val workPreparations = remember {
                                model.chapterPreparations.map { tasks -> tasks.filter { it.manga.id == workId } }
                                    .distinctUntilChanged()
                            }
                            workPreparations.collectAsStateWithLifecycle(initialValue = initial)
                        }
                        val downloadFlow = remember(model, current.state.manga.id) {
                            model.downloads.observeManga(current.state.manga.id)
                        }
                        val initialDownloads = remember(model, current.state.manga.id) {
                            model.downloads.mangaEntries(current.state.manga.id)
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
                        val adoptedResume = adoptedResumeTargets[workId]
                            ?.takeIf { it.accountOwner == account.profile?.username }
                        val primaryAdoptedChapter = adoptedResume?.let { target ->
                            current.state.detail?.chapters?.firstOrNull { it.id == target.chapterId }
                        }
                        val desktopAdoptedVariant = remember(model, desktop, adoptedResume, primaryAdoptedChapter,
                            current.state.manga, current.state.detail) {
                            adoptedResume?.takeIf { desktop && primaryAdoptedChapter == null }
                                ?.let { model.adoptedCopyVariant(current.state, it) }
                        }
                        CompositionLocalProvider(LocalWallpaperActive provides hasWallpaper) {
                            DetailScreen(
                                manga = current.state.manga, detail = current.state.detail,
                                readingLibrary = model.library,
                                followDirectory = current.state.followDirectory, onFollow = model::downloadFollow,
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
                                preferredResumeChapter = primaryAdoptedChapter ?: desktopAdoptedVariant,
                                preferredResumeRowKey = desktopAdoptedVariant?.logicalId,
                                agendaTarget = current.state.agendaTarget,
                                onContinuePreferred = {
                                    if (desktopAdoptedVariant != null && adoptedResume != null)
                                        model.continueAdoptedCopyVariant(adoptedResume)
                                    else model.continuePreferredResume(current.state.manga)
                                },
                                downloadEntries = downloads,
                                downloadPreparations = chapterPreparations,
                                loadVolumeCover = { chapter, refresh -> model.volumeCover(current.state.manga.id, chapter, refresh) },
                                volumeImageHeaders = { chapter -> model.repository.imageHeaders(chapterSourceMangaId(current.state.manga.id, chapter), chapter.id) },
                                onBack = model::closeDetail,
                                onRetry = model::retryDetail,
                                onToggleFavorite = { model.toggleFavorite(current.state.manga) },
                                onFavoriteResult = { changed -> model.toggleFavorite(current.state.manga, changed) },
                                onReadDownloaded = model::readCatalogDownload,
                                onRead = model::readChapter, onAuthor = { _, name ->
                                    model.closeDetail()
                                    changeSection(Section.DISCOVER)
                                    if (retainAndroidSearch) androidSearchReturnedFromDetail = true
                                    if (restrictedMode) {
                                        scopedBrowse.openSearch(SearchTarget.AUTHOR, name)
                                        searchExpanded = true
                                        mangaSearchRequest++
                                    } else {
                                        browseActions.setSearchTarget(SearchTarget.AUTHOR)
                                        browseActions.setQuery(name)
                                        searchExpanded = true
                                    }
                                },
                                onOriginal = { original ->
                                    if (!restrictedMode && original.path.isNotBlank()) {
                                        if (!copyExploreOpen) copyExploreReturnManga = current.state.manga
                                        model.copyExplore.openOriginal(original,
                                            preserveGeneralNavigation = true)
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
                                pendingSourceCount = sourceDiscovery?.values?.count {
                                    it.status == dev.mangaflow.data.SourceDiscoveryStatus.NEEDS_CONFIRMATION
                                } ?: 0,
                                sourcesChecking = sourceDiscovery?.values?.any {
                                    it.status in setOf(dev.mangaflow.data.SourceDiscoveryStatus.QUEUED,
                                        dev.mangaflow.data.SourceDiscoveryStatus.SEARCHING,
                                        dev.mangaflow.data.SourceDiscoveryStatus.RETRYING)
                                } == true,
                                sourceError = sourceOperation.error ?: sourceCatalogErrors
                                    ?.values?.takeIf { it.isNotEmpty() }?.joinToString("；"),
                                onTag = { manga, tag ->
                                    if (restrictedMode) {
                                        scopedBrowse.openSearch(SearchTarget.TAG, tags = listOf(dev.mangaflow.data.MangaTag(
                                            tag, "label:" + dev.mangaflow.data.normalizedBodySourceTitle(tag))))
                                    } else model.openTagSearch(manga, tag)
                                    tagSearchVisible = true
                                },
                                onRestart = model::restartChapter,
                                onContinue = model::continueFromDetail,
                                onDownload = { chapter, route -> onRequestNotifications(); model.downloadChapter(chapter, route) },
                                onDownloadVariant = { chapter, variant, route ->
                                    onRequestNotifications()
                                    model.downloadChapterVariant(current.state.manga, chapter, variant, route)
                                },
                                onBatchDownload = { targets, route ->
                                    onRequestNotifications()
                                    model.downloadChapterBatch(current.state.manga, targets, route)
                                },
                                onConfiguredDownload = { chapter, variant, route, action, owner ->
                                    onRequestNotifications()
                                    model.downloadConfiguredChapter(current.state.manga, chapter, variant, route, action, owner)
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
                        var searchPresent by remember { mutableStateOf(false) }
                        val searchVisible = !animeMode && !galMode && current.section != Section.NOVEL &&
                            (desktop || current.section == Section.DISCOVER) && (searchExpanded || searchPresent)
                        val showDirectRoutes = !desktop && current.section == Section.GALGAME &&
                            landscapeLauncher && browseRoutesVisible &&
                            (platformKind != PlatformKind.ANDROID || !searchKeyboardVisible())
                        val edgePlacement = cutoutPlacement.takeIf { showDirectRoutes }
                        val routes = if (showDirectRoutes) galgameLandscapeRoutes(
                            useCutout = edgePlacement != null,
                            openModule = { module ->
                                rootTrail.cancelReplay()
                                openContentModule(module)
                            },
                            openSettings = {
                                rootTrail.cancelReplay()
                                changeSection(Section.SETTINGS)
                            },
                            goBack = {
                                when {
                                    desktop && desktopHistoryBack != null -> desktopHistoryBack()
                                    !desktop && windowHistoryBack != null -> windowHistoryBack()
                                    previousSection != null -> revisitRoot(-1)
                                    else -> changeSection(Section.DISCOVER)
                                }
                            },
                        ) else null
                        val dock = routes?.let { kayoDockLayout(window, it, edgePlacement, desktopNavigationMode) }
                        val searchScenes = remember(current.key) { mutableIntStateOf(0) }
                        CompositionLocalProvider(LocalCutoutRoutes provides edgePlacement, LocalLandscapeDock provides dock?.placement,
                            LocalSearchScenes provides searchScenes) {
                        val rootWallpaperActive = current.key == frame.key && !todayOpen && !recentReadingOpen && !tagSearchVisible
                        val chromeDensity = LocalDensity.current
                        val chromeTopInset = screenFitContentInsets().asPaddingValues().calculateTopPadding()
                        val discoveryBackground = browseActions.browseBackground(browse)
                        val displayedDiscovery = if (!browse.isSearch) browse else discoveryBackground
                        val discoveryModes = DiscoveryMode.entries
                        val discoveryLabels = discoveryModes.map { if (restrictedMode && it == DiscoveryMode.RANKING) "榜单" else it.label }
                        val rankingExpanded = !restrictedMode && displayedDiscovery.mode == DiscoveryMode.RANKING
                        var retainedRankingState by remember { mutableStateOf(displayedDiscovery) }
                        SideEffect { if (rankingExpanded) retainedRankingState = displayedDiscovery }
                        var rankingEmphasis by remember { mutableStateOf<State<Float>?>(null) }
                        var rankingAnchor by remember { mutableStateOf(Rect.Zero) }
                        var chromeHeightPx by remember(current.section, chromeDensity, chromeTopInset) {
                            mutableIntStateOf(with(chromeDensity) { (48.dp + chromeTopInset).roundToPx() })
                        }
                        val discoveryInk = if (!desktop && current.section == Section.DISCOVER)
                            rememberBrowseTabInk(discoveryLabels).copy(wraps = false) else null
                        var searchForeground by remember { mutableStateOf<State<Float>?>(null) }
                        val chromeReady by remember {
                            derivedStateOf { !searchExpanded && (searchForeground?.value ?: 0f) <= .02f }
                        }
                        val rootActive = current.key == frame.key && !todayOpen && !drawerVisible && !rootHandoff && !recentReadingOpen && authorWorks == null && !tagSearchVisible &&
                            !lanReadingSyncOpen && !mangaTrackingOpen &&
                            !currentBack.gesturing && !currentBack.completed
                        val workspaceInputActive = rootActive && !shellOverlayOpen
                        val visit = pendingVisit?.takeIf { current.key == frame.key && !restrictedMode && !restoringAnimeVideo &&
                            current.section == it.module.section && drawerAction == null }
                        val online = (visit as? TodayVisit.Online)?.work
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
                            .background(MaterialTheme.colorScheme.background)) {
                            if (!playerOwnsScreen && hasWallpaper && current.section != Section.GALGAME) {
                                AppWallpaper(wallpaperStore, Modifier.fillMaxSize(), active = rootWallpaperActive,
                                    underCatalogue = current.section.usesCatalogueVeil)
                            } else if (desktop && current.section == Section.NOVEL) {
                                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface.copy(alpha = 1f)))
                            } else if (!playerOwnsScreen && !desktopGlass && current.section != Section.GALGAME) {
                                Box(Modifier.fillMaxSize().interfaceWash())
                                PersonaBackdrop(current.section)
                            }
                        }
                        val contentBounds = when {
                            playerOwnsScreen || current.section == Section.GALGAME || desktop -> Modifier
                            current.section == Section.ANIME ->
                                Modifier.widthIn(max = MangaLayout.DesktopWorkspaceWidth)
                            else -> Modifier.widthIn(max = when (current.section) {
                                Section.SETTINGS -> MangaLayout.SettingsWidth
                                Section.ACCOUNT -> MangaLayout.AccountWidth
                                Section.DOWNLOADS -> MangaLayout.ListWidth
                                else -> MangaLayout.BrowseWidth
                            })
                        }
                        val discoveryToolsReserve = 104.dp
                        val discoveryActionsWidth = if (restrictedMode || ordinaryHistory.isNotEmpty()) discoveryToolsReserve else 60.dp
                        CatalogueViewport(Modifier
                            .then(if (current.key == frame.key) zoneDraw.observe(current.key) else Modifier)
                            .screenFitViewport()
                            .then(contentBounds).fillMaxSize().align(Alignment.TopCenter).graphicsLayer {
                            // Only the incoming foreground settles; the real backdrop never disappears.
                            alpha = rootOpacity.value
                            translationY = ((1f - rootOpacity.value) / (1f - MangaMotion.RootEntryAlpha))
                                .coerceIn(0f, 1f) * 6.dp.toPx()
                        }.motionInputGate(!rootHandoff), discoveryInk, discoveryToolsReserve) { rail ->
                            val discoveryChromeBase = (if (rail.stacked) 44.dp + 4.dp + rail.height
                                else maxOf(44.dp, rail.height)) + 4.dp + chromeTopInset
                            val chromePadding = (if (desktop) with(chromeDensity) { chromeHeightPx.toDp() }
                            else if (current.section == Section.DISCOVER) {
                                // Recommendation/update content must not follow the old ranking
                                // subbar's exit measurement or a first-frame header estimate.
                                if (rankingExpanded) maxOf(discoveryChromeBase, with(chromeDensity) { chromeHeightPx.toDp() })
                                else discoveryChromeBase
                            } else with(chromeDensity) { chromeHeightPx.toDp() }) + HeaderContentGap
                            val hasUpdate = updateOffer != null
                            val navigation: @Composable () -> Unit = {
                                if (!desktopNavigationVisible && exteriorNavigationHost == null) Box {
                                    val showUpdate = hasUpdate && current.section != Section.SETTINGS
                                    val description = if (showUpdate) "打开导航，${updateOffer?.description.orEmpty()}" else "打开导航"
                                    if (platformKind == PlatformKind.ANDROID) {
                                        KayoZoneTrigger(description, zoneChoices, zones.indexOf(owningModule),
                                            workspaceInputActive && drawerAction == null && !searchExpanded,
                                            toolsFocus, navigationFold, searchBackdrop, openNavigation) { index ->
                                            val zone = zones.getOrNull(index)
                                            if (zone != null && workspaceInputActive && drawerAction == null && !searchExpanded) {
                                                if (!animeMode) closeSearch()
                                                selectZone(zone)
                                            }
                                        }
                                    } else MotionIconButton(modifier = Modifier.size(44.dp).focusRequester(toolsFocus)
                                        .semantics { contentDescription = description },
                                        tooltip = description, onClick = openNavigation) {
                                        KayoMark(LocalPlatformAccessibilityPreferences.current.increaseContrast, navigationFold)
                                    }
                                    if (showUpdate) Box(
                                        Modifier.align(Alignment.TopEnd).padding(8.dp).size(5.dp)
                                            .background(MaterialTheme.colorScheme.onSurface, CircleShape))
                                }
                            }
                            val toolbar: @Composable (@Composable () -> Unit) -> Unit = { actions ->
                                androidx.compose.foundation.layout.FlowRow(Modifier.padding(horizontal = 4.dp),
                                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End,
                                    itemVerticalAlignment = Alignment.CenterVertically) {
                                    actions()
                                }
                            }
                            val rootCapturesBackground = current.section == Section.SETTINGS ||
                                current.section == Section.ACCOUNT && restrictedMode
                            Box(Modifier.fillMaxSize().motionInputGate(!desktop || !searchVisible).then(if (rootCapturesBackground)
                                Modifier.mangaHazeSource(searchBackdrop)
                                else Modifier)) {
                                // The full backdrop includes the pixels beneath the menu button.
                                // Settings reserves chrome inside its scrolling content, so it
                                // can pass beneath the floating header without an inset clip.
                                Box(Modifier.fillMaxSize().desktopSectionArrival(current.profile,
                                    desktopSections.indexOfFirst { it.section == current.section && !it.experience },
                                    // The other destinations animate their own first visible groups.
                                    available = desktopNavigationVisible && !rootHandoff && !playerOwnsScreen &&
                                        (current.section == Section.ACCOUNT || current.section == Section.BOARDS))) {
                                // Discovery retains its own complete per-query grid keys. Replacing
                                // this host for every feed/filter discarded its in-flight UI state.
                                savedState.SaveableStateProvider(current.key) {
                                when (current.section) {
                                    Section.DISCOVER -> {
                                        val sourceControls = if (restrictedMode) scopedBrowse.controls.collectAsStateWithLifecycle().value else null
                                        val retrySourceFilters: (() -> Unit)? = if (!browse.isSearch && sourceControls?.error != null &&
                                            !sourceControls.loading) scopedBrowse::refresh else null
                                        DiscoverScreen(
                                            state = if (desktop) displayedDiscovery else browse, repository = model.repository,
                                            history = if (restrictedMode) emptyList() else ordinaryHistory,
                                            favorites = if (restrictedMode) emptyList() else ordinaryFavorites,
                                            onContinue = { record ->
                                                if (workspaceInputActive && model.library.progressFor(record.manga.id) == record)
                                                    model.continueReading(record)
                                            },
                                            onChapterHistory = { record ->
                                                if (workspaceInputActive && !restrictedMode &&
                                                    model.library.progressFor(record.manga.id) == record)
                                                    recentReadingSelection = record.historyBookKey()
                                            },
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
                                            active = workspaceInputActive && (!desktop || !searchVisible),
                                            canAutoAdvance = workspaceInputActive && !searchVisible,
                                            onRefresh = browseActions::refresh,
                                            onRetry = browseActions::retryBrowse, onMore = browseActions::loadMore,
                                            prepareNextPage = if (restrictedMode) null else model::prepareDiscoveryPage,
                                            onReconnect = if (restrictedMode) null else ordinaryBrowse::resumeDiscovery,
                                            onManageSources = if (restrictedMode) manageProfileSources else null,
                                            onExplore = if (restrictedMode) null else {
                                                {
                                                    selectedCover = null
                                                    copyExploreReturnManga = null
                                                    model.copyExplore.openGeneral()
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
                                                    onOpenSourceAccount = recoverProfileAccount)
                                            } } else null,
                                            onRetrySourceFilters = retrySourceFilters,
                                            onOpen = { model.openManga(it) },
                                            isFavorite = { manga -> manga.id in favoriteIds },
                                            onToggleFavorite = model::toggleFavorite,
                                        )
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
                                        active = workspaceInputActive,
                                        homeResumeBookKey = (visit as? TodayVisit.Novel)?.key,
                                        homeResumePosition = (visit as? TodayVisit.Novel)?.point,
                                        homeAgendaEventKey = (visit as? TodayVisit.Novel)?.eventKey,
                                        homeOnlineBook = (online as? OnlineWork.Book)?.book,
                                        homeOnlineEditions = (online as? OnlineWork.Book)?.editions.orEmpty(),
                                        resumeFromHome = (visit as? TodayVisit.Novel)?.resume == true,
                                        onHomeResumeConsumed = { finishVisit() },
                                        onHomeOpenRejected = { rejectWorkVisit() },
                                        onExitHomeResume = {
                                            val source = novelReturnPage
                                            novelReturnPage = null
                                            if (source != null && source == rootTrail.target(-1)) revisitRoot(-1)
                                        },
                                        backRequest = novelBackRequest, searchRequest = novelSearchRequest, findRequest = novelFindRequest,
                                        navigationVisible = !desktopNavigationVisible,
                                        requestedDestination = pendingNovel,
                                        destinationRequest = novelNavigationRequest,
                                        onDestinationChange = { tab ->
                                            if (section == Section.NOVEL && current.key == frame.key && rootActive &&
                                                (requestedNovelName == null || requestedNovelName == tab.name)) {
                                                requestedNovelName = null
                                                novelDestinationName = tab.name
                                                if (desktopNovel) rootTrail.arrive(RootPage(ContentProfile.ORDINARY, Section.NOVEL, novel = tab))
                                            }
                                        },
                                        onNestedContentChange = { novelNestedContent = it },
                                        navigation = if (desktopNavigationVisible) EdgeHostedNavigation else navigation,
                                        onNestedBackChange = { novelNestedBack = it },
                                        onFindAvailable = { novelFindAvailable = it },
                                    )
                                    Section.GALGAME -> GalgameWorkspace(
                                        library = galLibrary.value,
                                        homeGameId = (visit as? TodayVisit.Game)?.id,
                                        homeGameAddedAt = (visit as? TodayVisit.Game)?.addedAt,
                                        homeDownloads = visit is TodayVisit.Downloads,
                                        homeOnlineGame = (online as? OnlineWork.Game)?.game,
                                        onHomeGameConsumed = { finishVisit() },
                                        onHomeOpenRejected = { rejectWorkVisit() },
                                        onNestedContentChange = { if (workspaceInputActive) gameWorkOpen = it },
                                        onNavigate = { drawerAction = DrawerAction(DrawerValue.Open) },
                                        navigation = galNavigation, searchRequest = galSearchRequest, active = workspaceInputActive,
                                        modifier = Modifier.fillMaxSize(),
                                        onExitToParent = { revisitRoot(-1) },
                                        onNestedBackChange = { galNestedBack = it },
                                        onBrowseRoutesVisible = { browseRoutesVisible = it },
                                        desktopProfileNavigation = if (desktop) ({
                                            BoxWithConstraints {
                                                DesktopProfileNavigation(desktopZones, backdrop = drawerBackdrop,
                                                    compact = maxWidth <= 52.dp,
                                                    keyboardRequest = zoneKeyboardRequest, enabled = desktopShortcutsActive)
                                            }
                                        }) else null,
                                    )
                                    Section.ANIME -> AnimeWorkspace(
                                        controller = model.services.anime,
                                        homeResumeId = (visit as? TodayVisit.Anime)?.id,
                                        homeOnlineSubject = (online as? OnlineWork.Show)?.subject,
                                        homeResumeProgress = (visit as? TodayVisit.Anime)?.point,
                                        homeAgendaEvent = (visit as? TodayVisit.Anime)?.event,
                                        homeContinuationId = (visit as? TodayVisit.Anime)?.nextId,
                                        returningToWorks = returningWork?.module == ContentModule.ANIME,
                                        resumeFromHome = (visit as? TodayVisit.Anime)?.resume == true,
                                        onHomeResumeConsumed = { finishVisit() },
                                        onHomeOpenRejected = { rejectWorkVisit() },
                                        backdrop = searchBackdrop, navigation = navigation, active = workspaceInputActive,
                                        navigationVisible = !desktopNavigationVisible,
                                        searchRequest = animeSearchRequest, backRequest = animeBackRequest,
                                        browseRequest = animeBrowseRequest, onBrowseRequestConsumed = { animeBrowseRequest = 0 },
                                        requestedDestination = animeRequestedDestination,
                                        navigationRequest = animeNavigationRequest,
                                        onDestinationChange = {
                                            if (current.key == frame.key) {
                                                if (it.sidebarEntry() != null) animeDestinationName = it.name
                                                it.desktopPage()?.let { page ->
                                                    animePageName = page.name
                                                    rootTrail.arrive(RootPage(ContentProfile.ANIME, Section.ANIME, page),
                                                        replaceAnimeTab = !desktop)
                                                }
                                            }
                                        },
                                        onNestedBackChange = { animeNestedBack = it },
                                        onNestedContentChange = {
                                            animeNestedContent = it
                                            if (workspaceInputActive) animeWorkOpen = it
                                        },
                                        onPlaybackVisibility = { animeImmersive = it },
                                        onFullscreenOrientationChange = { animeFullscreen = it },
                                        onOpenMangaDownloads = {
                                            model.services.anime.minimizePlayback()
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
                                    Section.LIBRARY -> {
                                        val copyOwner = account.profile?.username?.takeUnless { restrictedMode }
                                        val syncOwnsCopyShelf = copyOwner != null && copyShelfSync.owner == copyOwner &&
                                            model.copyShelfSync.ownsDisplay(copyOwner)
                                        val verifiedCopyShelf = syncOwnsCopyShelf && copyShelfSync.favoritesReady
                                        val hasRenderedCompleteCopyShelf = verifiedCopyShelf &&
                                            (!copyShelfSync.projecting || copyShelfSync.cloudFavorites.isNotEmpty())
                                        val cachedCopyShelf = if (hasRenderedCompleteCopyShelf || copyOwner == null) null
                                            else {
                                                val cache by model.copyShelfSync.displayCache.collectAsStateWithLifecycle()
                                                model.copyShelfSync.displayFavoritesFor(cache, copyOwner)
                                            }
                                        val copyComplete = verifiedCopyShelf && cachedCopyShelf == null
                                        val liveCopyShelf = when {
                                            copyOwner == null -> emptyList()
                                            copyComplete -> copyShelfSync.cloudFavorites
                                            else -> account.favorites
                                        }
                                        val shownCopyShelf = remember(liveCopyShelf, cachedCopyShelf) {
                                            if (cachedCopyShelf == null) liveCopyShelf
                                            else (liveCopyShelf + cachedCopyShelf).distinctBy(Manga::id)
                                        }
                                        val cachedOnly = remember(liveCopyShelf, cachedCopyShelf) {
                                            if (cachedCopyShelf == null) emptySet() else {
                                                val liveIds = liveCopyShelf.mapTo(mutableSetOf(), Manga::id)
                                                cachedCopyShelf.mapNotNullTo(mutableSetOf()) { book ->
                                                    book.id.takeUnless(liveIds::contains)
                                                }
                                            }
                                        }
                                        LibraryScreen(
                                        desktopFindRequest = libraryFindRequest,
                                        cloudFavorites = shownCopyShelf,
                                        cloudShowingCache = cachedCopyShelf != null,
                                        cloudCachedOnlyIds = cachedOnly,
                                        cloudMetadata = copyShelfRemote.items.takeIf {
                                            !restrictedMode && copyShelfRemote.owner == account.profile?.username
                                        }.orEmpty(),
                                        cloudLoading = copyOwner != null &&
                                            (syncOwnsCopyShelf && copyShelfSync.checking || account.favoritesLoading),
                                        cloudHasMore = copyOwner != null && !verifiedCopyShelf && account.favoritesHasMore,
                                        cloudError = copyShelfSync.favoritesError.takeIf { syncOwnsCopyShelf } ?: account.favoritesError,
                                        cloudComplete = copyOwner == null || copyComplete,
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
                                        onOpen = model::readFromLibrary,
                                        onDetails = { manga ->
                                            if (desktop) model.openMangaDirectory(manga) else model.openManga(manga)
                                        },
                                        onContinue = model::continueReading,
                                        onRemoveFavorite = model::removeFavorite,
                                        onRemoveHistory = model::removeHistory,
                                        onDiscover = { changeSection(Section.DISCOVER) },
                                        onRetryOpen = model::retryLibraryReading, onCancelOpen = model::cancelLibraryReading,
                                        onOpenCopyShelfBook = model::readFirstChapterFromCopyShelf,
                                        onRetryCopyShelfBook = model::retryCopyShelfFirstChapter,
                                        onDismissCopyShelfBook = model::dismissCopyShelfFirstChapter,
                                        includedSourceIds = profileIncludes, excludedSourceIds = profileExcludes,
                                        )
                                    }
                                    Section.DOWNLOADS -> DownloadsScreen(store = model.downloads, repository = model.repository, onRead = model::openDownload,
                                        adultProfile = restrictedMode,
                                        onRetry = model::retryDownload, onDetails = model::openManga,
                                        onRetryUsingLatestRoute = model::retryDownloadUsingLatestRoute,
                                        onRefreshForQueue = model::refreshDownloadForQueue,
                                        onRetryForQueue = model.downloads::retryCommand,
                                        backdrop = searchBackdrop, navigation = navigation, toolbar = toolbar,
                                        backgroundInParent = true,
                                        active = rootActive && !shellOverlayOpen && !searchVisible,
                                        refreshingIds = model.refreshingDownloads.collectAsStateWithLifecycle().value,
                                        findRequest = downloadFindRequest,
                                        history = ordinaryHistory, excludedSourceIds = profileExcludes,
                                        includedSourceIds = profileIncludes,
                                        preparations = model.chapterPreparations.collectAsStateWithLifecycle().value,
                                        onCancelPreparation = model::cancelChapterPreparation,
                                        onRetryPreparation = model::retryChapterPreparation,
                                        onRetryPreparationUsingLatestRoute = model::retryChapterPreparationUsingLatestRoute,
                                        onReadWithChoice = model::openDownloadWithChoice,
                                        offlineSourceRegistry = model.bodySources)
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
                                        access = model.services.accountRepository.access.collectAsStateWithLifecycle().value,
                                        active = rootActive && !searchVisible,
                                        backdrop = searchBackdrop, navigation = navigation,
                                        onSearch = if (desktop && !galgameNavigation && !desktopNavigationVisible) openWorkspaceSearch else null,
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
                                        onLoginWithToken = model::loginWithCookie,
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
                                        accountModel = model.takeUnless { restrictedMode },
                                        onOpenCopyAccount = { changeSection(Section.ACCOUNT) },
                                        onOpenAnimeAccounts = { navigateAnime(AnimeWorkspaceDestination.TRACKING) },
                                        appearancePreview = if (current.profile == profileKey && !animeMode && !galMode) {
                                            ordinaryHistory.firstOrNull { it.manga.coverUrl.isNotBlank() }?.manga
                                                ?: ordinaryFavorites.firstOrNull { it.coverUrl.isNotBlank() }
                                        } else null,
                                        openUpdates = openUpdateSettings,
                                        onUpdatesOpened = { openUpdateSettings = false },
                                        openWebDavSettings = openWebDavSettings,
                                        onWebDavSettingsOpened = { openWebDavSettings = false },
                                        onWebDavSettingsClosed = {
                                            if (restrictedMode) { changeSection(Section.LIBRARY); adultProgressOpen = true }
                                        },
                                        clearBrowseCache = model::clearBrowseCache, clearMetadataCache = model::clearMetadataCache,
                                        contentTopPadding = chromePadding,
                                        sourceBackdrop = searchBackdrop, sourceRegistry = model.bodySources,
                                        sourcePlugins = model.sourcePlugins, sourceRepository = model.repository,
                                        onOpenBodySources = if (isAndroidOrWindows) ({
                                            if (restrictedMode) profileSourcesOpen = true else sourceSettingsOpen = true
                                        }) else null,
                                        animeController = model.services.anime,
                                        onBrowseAnime = { provider ->
                                            val anime = model.services.anime
                                            if (!anime.minimizePlayback()) anime.closeDetail()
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
                                        lanReadingConflictCount = if (restrictedMode) 0 else remember(lan) {
                                            lan.map { it.conflicts.size }.distinctUntilChanged()
                                        }.collectAsStateWithLifecycle(initialValue = lan.value.conflicts.size).value,
                                        onOpenMangaTracking = if (!restrictedMode) ({
                                            model.services.mangaTracking.openWork(null)
                                            mangaTrackingOpen = true
                                        }) else null,
                                        onOpenAnimeDownloads = { navigateAnime(AnimeWorkspaceDestination.DOWNLOADS) },
                                        onOpenNovelDownloads = if (platformKind == PlatformKind.IOS) null else ({
                                            drawerAction = DrawerAction(DrawerValue.Closed, Section.NOVEL, ContentProfile.ORDINARY,
                                                novelDestination = NovelTab.DOWNLOADS)
                                        }),
                                        onOpenGalStorage = if (!galPlatformAvailable) null else ({
                                            drawerAction = DrawerAction(DrawerValue.Closed, Section.GALGAME,
                                                ContentProfile.GALGAME).apply { revealGalStorage = true }
                                        }))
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
                                        .motionInputGate(!searchVisible)
                                        .onSizeChanged { chromeHeightPx = it.height }
                                        .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Top)),
                                    navigation = {
                                        navigation()
                                        if ((desktopNavigationVisible || exteriorNavigationHost != null) && desktopHistoryBack != null)
                                            MotionIconButton(onClick = desktopHistoryBack, modifier = Modifier.size(40.dp),
                                                tooltip = "返回 · Alt+←") {
                                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", Modifier.size(20.dp))
                                            }
                                    },
                                ) {
                                    Spacer(Modifier.weight(1f))
                                    if (!galgameNavigation && !desktopNavigationVisible) MotionIconButton(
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
                                DesktopDiscoveryHeader(
                                    title = if (restrictedMode) "成人漫画" else "发现漫画",
                                    tabLabels = discoveryLabels,
                                    selectedTab = discoveryModes.indexOf(displayedDiscovery.mode).coerceAtLeast(0),
                                    onSelectTab = { index ->
                                        if (discoveryModes[index] != displayedDiscovery.mode)
                                            browseActions.selectDiscovery(discoveryModes[index], clearQuery = true)
                                    }, onEnterSearch = openWorkspaceSearch, navigation = navigation,
                                    searchInTopBar = localDesktopNavigation != null,
                                    recent = {
                                        if (restrictedMode || ordinaryHistory.isNotEmpty()) MotionIconButton(
                                            modifier = Modifier.size(36.dp), tooltip = "最近阅读",
                                            onClick = { feedback.perform(FeelEvent.Selection); recentReadingSelection = "" },
                                        ) {
                                            HistoryActionIcon(active = recentReadingOpen, description = "最近阅读",
                                                modifier = Modifier.size(21.dp),
                                                tint = MaterialTheme.colorScheme.onSurface)
                                        }
                                    },
                                    ranking = {
                                        if (rankingExpanded) RankingControls(displayedDiscovery,
                                            onPeriod = { browseActions.selectDiscovery(DiscoveryMode.RANKING, period = it) },
                                            onAudience = { browseActions.selectDiscovery(DiscoveryMode.RANKING, audience = it) },
                                            onRefresh = browseActions::refresh, backdrop = searchBackdrop,
                                            active = rootActive && rankingExpanded && !searchVisible)
                                    },
                                    modifier = Modifier.align(Alignment.TopCenter)
                                        .onSizeChanged { chromeHeightPx = it.height }
                                        .motionInputGate(rootActive && !searchVisible)
                                        .graphicsLayer {
                                            alpha = 1f - (searchForeground?.value ?: 0f).coerceIn(0f, 1f)
                                        }
                                        .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
                                )
                            } else if (current.section == Section.DISCOVER) {
                                SegmentedGlassHeader(searchBackdrop, navigation,
                                    controlsWidth = rail.width,
                                    actionsWidth = discoveryActionsWidth,
                                    // Restoring recent history may add a button after the first frame.
                                    actionsReserve = discoveryToolsReserve,
                                    tabInk = discoveryInk.takeUnless { rail.menu }, actionInset = 8.dp,
                                    quietShadow = platformKind == PlatformKind.ANDROID && !restrictedMode,
                                    modifier = Modifier.align(Alignment.TopCenter).onSizeChanged { chromeHeightPx = it.height }
                                        .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                    controlsAlpha = {
                                        if (current.section != Section.DISCOVER) 1f
                                        else 1f - (searchForeground?.value ?: 0f).coerceIn(0f, 1f)
                                    },
                                    actions = {
                                        Row(Modifier.padding(horizontal = 8.dp).height(44.dp)
                                            .motionInputGate(rootActive && chromeReady),
                                            verticalAlignment = Alignment.CenterVertically) {
                                            if (restrictedMode || ordinaryHistory.isNotEmpty()) MotionIconButton(modifier = Modifier.size(44.dp), onClick = {
                                                feedback.perform(FeelEvent.Selection)
                                                closeSearch()
                                                recentReadingSelection = ""
                                            }) {
                                                HistoryActionIcon(active = recentReadingOpen, description = "最近阅读",
                                                    modifier = Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurface)
                                            }
                                            // Match the fixed search trigger's 8dp inset in the root overlay.
                                            Spacer(Modifier.size(44.dp))
                                        }
                                    },
                                    secondary = {
                                        RankingsFromTab(searchBackdrop, rankingExpanded, rankingAnchor,
                                            enabled = rootActive && chromeReady && rankingExpanded,
                                            onEmphasisState = { rankingEmphasis = it }) {
                                            RankingControls(if (rankingExpanded) displayedDiscovery else retainedRankingState,
                                                onPeriod = { browseActions.selectDiscovery(DiscoveryMode.RANKING, period = it) },
                                                onAudience = { browseActions.selectDiscovery(DiscoveryMode.RANKING, audience = it) },
                                                onRefresh = browseActions::refresh, backdrop = searchBackdrop,
                                                active = rootActive && chromeReady && rankingExpanded)
                                        }
                                    }) {
                                    BrowseTabs(discoveryModes.indexOf(displayedDiscovery.mode).coerceAtLeast(0),
                                        discoveryLabels, searchBackdrop, rail = rail, enabled = rootActive && chromeReady,
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
                                            .graphicsLayer { alpha = 1f - .24f * (rankingEmphasis?.value ?: 0f) }
                                            .onGloballyPositioned { coordinates ->
                                                // BrowseTabs uses equal, stationary hit cells; measure the actual middle cell.
                                                val bounds = coordinates.boundsInRoot()
                                                val slot = if (rail.menu) bounds.width else bounds.width / discoveryModes.size
                                                val left = if (rail.menu) bounds.left else bounds.left +
                                                    slot * discoveryModes.indexOf(DiscoveryMode.RANKING).coerceAtLeast(0)
                                                rankingAnchor = Rect(left, bounds.top, left + slot, bounds.bottom)
                                            }.motionInputGate(rootActive && chromeReady)) { index ->
                                        closeSearch()
                                        browseActions.selectDiscovery(discoveryModes[index], clearQuery = true)
                                    }
                                }
                            }
                        // All three libraries use the same in-place search surface. Desktop navigation
                        // stays mounted while the field and results reveal below it.
                        val mangaOverlay = if (desktop) desktopSearchOpen && rootActive && !shellOverlayOpen
                            else searchExpanded
                        val mountSearch = if (desktop) !animeMode && !galMode && current.section != Section.NOVEL &&
                            (mangaOverlay || searchPresent) else current.section == Section.DISCOVER
                        if (mountSearch) {
                            val target = browse.searchTarget
                            val plainSearch = !restrictedMode && browse.selectedTags.isEmpty() &&
                                (target == SearchTarget.TITLE || target == SearchTarget.AUTHOR)
                            fun recordSearch(term: String = browse.query) {
                                if (plainSearch) mangaSearchHistory.record(target, term)
                            }
                            fun leaveResults() {
                                recordSearch()
                                if (desktop) {
                                    desktopSearchReturnedFromDetail = true
                                    selectedCover = null
                                }
                                if (retainAndroidSearch) androidSearchReturnedFromDetail = true
                                keyboard?.hide()
                                focus.clearFocus(force = true)
                            }
                            fun openResult(manga: Manga) {
                                if (copyGroupEnabled) model.noteCopyGroupResultOpened(manga)
                                leaveResults()
                                model.openManga(manga)
                            }
                            ExpandingSearchBar(
                                expanded = mangaOverlay, externalTrigger = desktop,
                                query = browse.query,
                                placeholder = when (target) {
                                    SearchTarget.TRANSLATION_GROUP -> "搜索汉化组名称"
                                    SearchTarget.AUTHOR -> "搜索作者"
                                    SearchTarget.TAG -> "筛选标签"
                                    SearchTarget.TITLE -> if (restrictedMode) "搜索成人漫画" else "搜索漫画"
                                },
                                searchTarget = target,
                                translationGroupAvailable = !restrictedMode,
                                showEmptyResults = true,
                                onSearchTarget = browseActions::setSearchTarget,
                                active = workspaceInputActive && (!desktop || mangaOverlay),
                                backdrop = searchBackdrop,
                                onExpandedChange = { expanded ->
                                    if (expanded) {
                                        if (retainAndroidSearch) androidSearchReturnedFromDetail = false
                                        searchExpanded = true
                                    } else closeSearch()
                                },
                                focusInputOnExpand = if (desktop) !desktopSearchReturnedFromDetail
                                    else !retainAndroidSearch || !androidSearchReturnedFromDetail,
                                focusRequest = if (desktop || retainAndroidSearch) mangaSearchRequest else 0,
                                onPresenceChange = { searchPresent = it },
                                onForegroundState = { searchForeground = it },
                                onQuery = browseActions::setQuery,
                                onSearch = { submitted ->
                                    recordSearch(submitted)
                                    browseActions.submitSearch()
                                },
                                modifier = Modifier.fillMaxSize()
                                    .windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                                    .padding(horizontal = if (desktop) 0.dp else 8.dp, vertical = 2.dp),
                            ) { maxHeight, searchActive ->
                                if (maxHeight <= 0.dp) return@ExpandingSearchBar
                                // Retain the current pane throughout dismissal, even if clearing the query
                                // has already restored the discovery feed in the view model.
                                val awaitingFirstHit = browse.items.isEmpty() && browse.error == null &&
                                    (browse.loading || browse.refreshing || browse.emptySearchRecheckPending) &&
                                    browse.searchSources.isEmpty()
                                val draft = if (plainSearch && (browse.query.isBlank() || awaitingFirstHit))
                                    target to browse.query else null
                                var retainedDraft by remember { mutableStateOf(draft) }
                                SideEffect { if (mangaOverlay) retainedDraft = draft }
                                val shownDraft = if (mangaOverlay) draft else retainedDraft
                                if (shownDraft != null) {
                                    val (draftTarget, draftQuery) = shownDraft
                                    MangaSearchDraft(draftTarget, mangaSearchHistory, displayedDiscovery.items,
                                        searchActive, maxHeight, draftQuery) { term ->
                                        if (searchActive && plainSearch && target == draftTarget && browse.query == draftQuery) {
                                            mangaSearchHistory.record(draftTarget, term)
                                            if (term == draftQuery.trim()) browseActions.submitSearch()
                                            else model.chooseSearchSuggestion(term)
                                            if (desktop) {
                                                desktopSearchReturnedFromDetail = false
                                                mangaSearchRequest += 1
                                            } else {
                                                keyboard?.hide()
                                                focus.clearFocus(force = true)
                                            }
                                        }
                                    }
                                } else CompositionLocalProvider(
                                    LocalMangaCoverTransition provides if (desktop) null else LocalMangaCoverTransition.current,
                                ) {
                                    DiscoverySearchResults(
                                        sourceControls = if (restrictedMode) { { onPresence -> SourceCapabilityBrowseControls(scopedBrowse,
                                            model.repository, manageProfileSources, { id -> sourceDetailsManga = null; sourceDetailsId = id }, model.starterSources,
                                            backdrop = searchBackdrop, active = searchActive, onSearchTag = openScopedTagSearch,
                                            onPresenceChange = onPresence, inSearch = true,
                                            onOpenSourceAccount = recoverProfileAccount) } } else null,
                                        state = browse, expanded = mangaOverlay, active = searchActive,
                                        onRefresh = browseActions::refresh, history = ordinaryHistory,
                                        onContinue = { record ->
                                            leaveResults()
                                            model.continueReading(record)
                                        },
                                        scopeInToolbar = true, translationGroupAvailable = !restrictedMode,
                                        recentCopyGroupTerms = if (copyGroupEnabled) copyGroupTerms else emptyList(),
                                        onCopyGroupTerm = if (copyGroupEnabled) model::chooseRecentCopyGroupTerm else null,
                                        onClearCopyGroupTerms = if (copyGroupEnabled) model::clearRecentCopyGroupTerms else null,
                                        maxHeight = maxHeight, repository = model.repository,
                                        backdrop = searchBackdrop,
                                        desktopMainContent = desktop, searchPositions = searchPositions,
                                        onEditQuery = if (desktop) ({
                                            desktopSearchReturnedFromDetail = false
                                            mangaSearchRequest += 1
                                        }) else null,
                                        desktopActions = if (desktop) ({ manga: Manga -> listOf(
                                            DesktopMenuAction("详情与目录", icon = Icons.Outlined.ViewList, onClick = { openResult(manga) }),
                                            desktopShelfAction(manga.id in favoriteIds) { model.toggleFavorite(manga) },
                                        ) }) else null,
                                        onRetry = browseActions::retryBrowse, onMore = browseActions::loadMore,
                                        onTarget = browseActions::setSearchTarget, onTag = browseActions::toggleSearchTag,
                                        onRetrySource = browseActions::retrySearchSource,
                                        onRetryTags = browseActions::retrySearchTags, onOpen = ::openResult,
                                    )
                                }
                            }
                        }
                        }
                        if (rootActive && !shellOverlayOpen && current.section != Section.LIBRARY) {
                            LibraryOpeningNotice(libraryOpening?.takeIf {
                                (it.manga.sourceId in privateSourceIds) == restrictedMode
                            }, model::retryLibraryReading, model::cancelLibraryReading,
                                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp).widthIn(max = 480.dp))
                        }
                        if (dock != null && routes != null && current.key == frame.key && !drawerVisible &&
                            !shellOverlayOpen && libraryOpening == null && frameOrientationReady) {
                            val bounds = landscapeDockBounds(dock.placement, edgePlacement).motionInputGate(rootActive)
                            if (dock.desktopPane) DesktopKayoRoutePane(routes.modules, routes.actions, dock.expandLabels,
                                onToggle = if (canExpand) ({
                                    desktopNavigationMode = if (dock.expandLabels) 2 else 1
                                }) else null, overArtwork = true, modifier = bounds)
                            else LandscapeRouteDock(routes.modules, routes.actions, dock.placement.axis, overArtwork = true, modifier = bounds)
                            if (edgePlacement != null) CutoutRouteControls(edgePlacement,
                                upper = routes.cutoutUpper, lower = routes.cutoutLower, overArtwork = true,
                                modifier = Modifier.matchParentSize().motionInputGate(rootActive))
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
    if (platformKind == PlatformKind.DESKTOP && !retainAfterFirstOpen(visible)) return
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

/** Delay subscriptions and scroll state until first use, then keep drafts through exits. */
@Composable
internal fun retainAfterFirstOpen(visible: Boolean): Boolean {
    var opened by remember { mutableStateOf(false) }
    if (visible && !opened) SideEffect { opened = true }
    return visible || opened
}

@Composable
private fun rememberMangaViewModel(): MangaViewModel {
    val context = LocalContext.current
    return viewModel { MangaViewModel(context) }
}

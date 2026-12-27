package dev.mangaflow.galgame

import androidx.compose.animation.core.animateFloatAsState
import dev.mangaflow.ui.platform.softwareBitmap
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.imagePlatformContext
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.MediaCoverRetry
import dev.mangaflow.ui.MediaDetailTitle
import dev.mangaflow.ui.coverDecodeSize
import dev.mangaflow.ui.destinationTabsWidth
import dev.mangaflow.ui.glass.MangaHazeRuntime
import dev.mangaflow.ui.isCompactLandscapeViewport
import dev.mangaflow.ui.motion.BackHandler
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.rememberKeyboardNavigation
import dev.mangaflow.ui.motion.rememberSceneArrival
import dev.mangaflow.ui.motion.sceneArrival
import dev.mangaflow.ui.KeepSearchSceneStable
import dev.mangaflow.ui.screenFitContentInsets
import dev.mangaflow.ui.screenFitSceneInsets
import dev.mangaflow.ui.searchKeyboardVisible
import dev.mangaflow.ui.useLandscapeDestinationTabs
import dev.mangaflow.ui.motion.rememberTabLabelPixels
import kotlin.math.roundToInt

private val DetailSceneNight = Color(0xFF171B25)
private val DetailSceneInk = Color(0xFFF8F7F4)
internal val LocalGalCompactDetail = staticCompositionLocalOf { false }

internal enum class GalDetailTab(val title: String, val icon: ImageVector) {
    OVERVIEW("概览", Icons.Outlined.Info), EDITIONS("版本", Icons.Outlined.Layers),
    PEOPLE("人物", Icons.Outlined.PersonOutline), GALLERY("图集", Icons.Outlined.Image),
    RELATED("关联", Icons.Outlined.Link), REVIEWS("评价", Icons.Outlined.StarOutline),
    GUIDES("攻略", Icons.AutoMirrored.Outlined.MenuBook), SOURCES("来源", Icons.Outlined.Language),
}

internal class GalWorkVisitState {
    val record = GalRecordState()
    val selectedBuilds = mutableStateMapOf<String, GalVersionSelection>()
    val versionOrders = mutableMapOf<String, List<GalVersionSelection>>()
    var requestedTab by mutableStateOf<GalDetailTab?>(null)
    var choice by mutableStateOf<GalOnlineGame?>(null)
    var details by mutableStateOf<Map<String, GalOnlineGame>>(emptyMap())
    var completed by mutableStateOf<Set<String>>(emptySet())
    // Visit-local catalogue metadata only. Resolved downloads, passwords and entered text stay
    // with their current operation and never enter the saved navigation state.
    val releases = linkedMapOf<String, GalReleasePage>()
    var findingSources by mutableStateOf(false)
    var sourceKeyword by mutableStateOf<String?>(null)
    var sourceProvider by mutableStateOf<GalSource?>(null)
    var sourceMatches by mutableStateOf<Map<GalSource, GalRelatedResults>>(emptyMap())
    var matchRoutes by mutableStateOf<Map<GalSource, String>>(emptyMap())
    var matchIdentity by mutableStateOf<GalSourceIdentity?>(null)

    fun clearSourceLookup() {
        sourceKeyword = null
        sourceProvider = null
        findingSources = false
        sourceMatches = emptyMap()
        matchRoutes = emptyMap()
        matchIdentity = null
    }
}

@Composable
internal fun GalWorkDetailLayout(
    game: GalOnlineGame,
    picture: GalCoverState,
    visitId: String,
    initialTab: GalDetailTab,
    tab: GalDetailTab,
    onSelectTab: (GalDetailTab) -> Unit,
    onBack: () -> Unit,
    active: Boolean,
    loading: Boolean,
    state: SaveableStateHolder,
    modifier: Modifier,
    profileVisible: Boolean,
    onProfile: () -> Unit,
    profileSheet: @Composable (GalDetailArt?) -> Unit,
    stageActivity: String?,
    primaryLabel: String,
    primary: @Composable (editionsVisible: Boolean, openEditions: () -> Unit) -> Unit,
    secondary: @Composable (asMenu: Boolean) -> Unit,
    body: @Composable () -> Unit,
) {
    // A software keyboard must never turn a portrait detail into a closed landscape panel.
    KeepSearchSceneStable(active)
    val typing = active && searchKeyboardVisible()
    var paneChoice by rememberSaveable(visitId) { mutableStateOf<Boolean?>(null) }
    // Keep one arrival across the narrow/wide layout breakpoint and tab changes.
    val entrance = rememberSceneArrival(visitId, active)
    val currentPrimary by rememberUpdatedState(primary)
    val primaryFocus = remember { FocusRequester() }
    val placePrimary = remember { movableContentOf<Boolean, () -> Unit> { visible, open ->
        Box(Modifier.focusRequester(primaryFocus)) { currentPrimary(visible, open) }
    } }
    val currentSecondary by rememberUpdatedState(secondary)
    val placeSecondary = remember { movableContentOf<Boolean> { menu -> currentSecondary(menu) } }
    val currentTabs by rememberUpdatedState<@Composable (Boolean, Boolean) -> Unit> { landscape, interactive ->
        val enabled = active && interactive && !profileVisible
        GalDetailTabs(tab, { if (enabled) onSelectTab(it) }, landscape, enabled)
    }
    val placeTabs = remember { movableContentOf<Boolean, Boolean> { landscape, interactive -> currentTabs(landscape, interactive) } }
    val tabArrival = galPaneArrival(tab, tab.ordinal, 9.dp, active)
    var locateVersions by remember(game.stageId) { mutableStateOf(false) }
    val keyboardInput = rememberKeyboardNavigation()
    val currentWorkspace by rememberUpdatedState<@Composable (Modifier) -> Unit> { frame ->
        state.SaveableStateProvider("${game.stageId}:${tab.name}") {
            val compact = LocalGalCompactDetail.current
            val scroll = rememberScrollState()
            val first = remember { FocusRequester() }
            LaunchedEffect(locateVersions, active, tab, profileVisible) {
                if (locateVersions) {
                    if (active && !profileVisible && tab == GalDetailTab.EDITIONS) {
                        scroll.scrollTo(0)
                        if (keyboardInput()) runCatching { first.requestFocus() }
                    }
                    locateVersions = false
                }
            }
            Column(frame.then(tabArrival).sceneArrival(entrance, 4).verticalScroll(scroll)
                .focusRequester(first).focusGroup().padding(
                    top = if (compact) 8.dp else 16.dp, bottom = if (compact) 16.dp else 24.dp,
                ), verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)) {
                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) { body() }
                if (loading) Text("正在补全作品资料…", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    val placeWorkspace = remember { movableContentOf<Modifier> { frame -> currentWorkspace(frame) } }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val insets = screenFitContentInsets()
        val padding = screenFitSceneInsets().asPaddingValues()
        val direction = LocalLayoutDirection.current
        val startInset = padding.calculateStartPadding(direction)
        val usableWidth = (maxWidth - startInset - padding.calculateEndPadding(direction)).coerceAtLeast(0.dp)
        val usableHeight = (maxHeight - padding.calculateTopPadding() - padding.calculateBottomPadding()).coerceAtLeast(0.dp)
        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val landscape = usableWidth >= 360.dp && usableHeight > 0.dp && usableWidth >= usableHeight * 1.12f
        val defaultPane = initialTab != GalDetailTab.OVERVIEW || usableWidth >= 960.dp && usableHeight >= 430.dp
        val paneOpen = landscape && (paneChoice ?: defaultPane)
        var paneVisited by rememberSaveable(visitId) { mutableStateOf(false) }
        SideEffect { if ((paneOpen || !landscape) && !paneVisited) paneVisited = true }
        val focus = LocalFocusManager.current
        var paneFocused by remember(visitId) { mutableStateOf(false) }
        val expandFocus = remember { FocusRequester() }
        val collapseFocus = remember { FocusRequester() }
        var openedByPrimary by remember(visitId) { mutableStateOf(false) }
        var pendingFocus by remember(visitId) { mutableStateOf<Boolean?>(null) }
        fun setPane(open: Boolean, fromPrimary: Boolean = false) {
            if (active && !profileVisible && landscape && open != paneOpen) {
                if (open) openedByPrimary = fromPrimary
                if (keyboardInput()) {
                    pendingFocus = open
                }
                if (!open && paneFocused) focus.clearFocus(force = true)
                paneChoice = open
            }
        }
        LaunchedEffect(landscape, paneOpen) {
            if (landscape && !paneOpen && paneFocused) focus.clearFocus(force = true)
        }
        val openEditions: () -> Unit = {
            if (active && !profileVisible) {
                // Re-activating the same control locates the version list. It must
                // never silently turn into a website link or a download.
                if (tab == GalDetailTab.EDITIONS && (!landscape || paneOpen)) locateVersions = true
                else {
                    setPane(true, fromPrimary = true)
                    onSelectTab(GalDetailTab.EDITIONS)
                }
            }
        }
        LaunchedEffect(pendingFocus, paneOpen, active, landscape) {
            val target = pendingFocus
            if (active && landscape && target != null && target == paneOpen) {
                withFrameNanos { }
                if (keyboardInput()) {
                    val requester = when {
                        target -> collapseFocus
                        openedByPrimary -> primaryFocus
                        else -> expandFocus
                    }
                    runCatching { requester.requestFocus() }
                }
            }
            pendingFocus = null
        }
        val closesPane = paneOpen && paneChoice == true
        val back: () -> Unit = {
            if (active && !profileVisible) {
                if (closesPane) setPane(false) else onBack()
            }
        }
        BackHandler(enabled = active && !profileVisible, onBack = back)
        val compact = isCompactLandscapeViewport(usableWidth, usableHeight)
        val short = usableHeight < 350.dp
        val typography = MaterialTheme.typography
        val bodyTypography = remember(typography, compact) {
            if (compact) typography.copy(
                headlineSmall = typography.headlineSmall.copy(fontSize = 20.sp, lineHeight = 25.sp),
                titleLarge = typography.titleLarge.copy(fontSize = 18.sp, lineHeight = 23.sp),
                titleMedium = typography.titleMedium.copy(fontSize = 15.sp, lineHeight = 20.sp),
                bodyLarge = typography.bodyLarge.copy(fontSize = 14.sp, lineHeight = 20.sp),
                labelLarge = typography.labelLarge.copy(fontSize = 12.sp, lineHeight = 17.sp),
            ) else typography
        }
        // Keep one image request alive through tab and keyboard changes. The profile sheet
        // draws this painter too, so it never needs to fetch a second copy of the same picture.
        val sceneHeight = (usableHeight * .39f).coerceIn(
            minOf(192.dp * fontScale, usableHeight * .48f, 340.dp), 388.dp)
        val artwork = rememberGalDetailArt(picture, maxWidth,
            if (landscape) maxHeight else sceneHeight, active)
        Surface(Modifier.fillMaxSize().motionInputGate(active && !profileVisible), color = DetailSceneNight) {
            CompositionLocalProvider(LocalGalCompactDetail provides compact) {
                MaterialTheme(typography = bodyTypography) {
                    val edge = when {
                        compact -> 14.dp
                        usableWidth < 460.dp -> 16.dp
                        short -> 18.dp
                        else -> 28.dp
                    }
                    if (landscape) {
                        val largeType = fontScale - 1f
                        val minReader = 284.dp + 120.dp * largeType
                        val minStage = 240.dp + 110.dp * largeType
                        val fullReader = usableWidth < minReader + minStage
                        val readerWidth = if (fullReader) usableWidth else
                            (usableWidth * if (compact) .48f else .44f)
                                .coerceIn(minReader, minOf(maxOf(800.dp, minReader), usableWidth - minStage))
                        val accessibility = LocalPlatformAccessibilityPreferences.current
                        val solid = accessibility.increaseContrast || accessibility.reduceTransparency
                        GalDetailLandscapeFrame(
                            modifier = Modifier.fillMaxSize().windowInsetsPadding(insets),
                            paneOpen = paneOpen, paneVisited = paneVisited, fullReader = fullReader, readerWidth = readerWidth,
                            stage = {
                                GalDetailScene(game, picture, artwork, compact, short, edge,
                                    active && !(fullReader && paneOpen), profileVisible, onProfile,
                                    Modifier.fillMaxSize().sceneArrival(entrance, 0, 5.dp),
                                    activity = stageActivity.takeUnless { paneOpen },
                                    controls = {
                                        GalDetailStageControls(back, closesPane, compact, paneOpen, solid, expandFocus, { setPane(true) }) {
                                            placeSecondary(true)
                                        }
                                    }) {
                                    Box(Modifier.sceneArrival(entrance, 2, 4.dp)) {
                                        placePrimary(paneOpen && tab == GalDetailTab.EDITIONS, openEditions)
                                    }
                                }
                            },
                            panel = {
                                val margin = if (compact || fullReader) 4.dp else 14.dp
                                GalDetailPanel(
                                    modifier = Modifier.fillMaxSize().padding(
                                        start = if (fullReader) margin else 0.dp, top = margin, end = margin, bottom = margin)
                                        .onFocusChanged { paneFocused = it.hasFocus }.focusGroup(),
                                    compact = compact, solid = solid, collapseFocus = collapseFocus,
                                    onCollapse = { setPane(false) }, historyBack = back.takeIf { fullReader && !closesPane },
                                    tabs = { placeTabs(true, paneOpen) }, workspace = placeWorkspace,
                                    title = if (fullReader && !typing && usableHeight >= 196.dp * fontScale) ({
                                        GalProfileTarget(game.stageId, profileVisible, active && paneOpen, onProfile) { frame, open ->
                                            MediaDetailTitle(game.title, frame.fillMaxWidth(), compact = true, maxLines = 1,
                                                enabled = active && paneOpen && !profileVisible,
                                                style = MaterialTheme.typography.titleMedium, onOpen = open)
                                        }
                                    }) else null,
                                )
                            },
                        )
                    } else {
                        val labelStyle = MaterialTheme.typography.labelLarge
                        val textWidths = rememberTabLabelPixels(listOf(primaryLabel, "加入游戏库", "编辑库记录"),
                            labelStyle.fontSize, FontWeight.Bold, FontWeight.Medium, labelStyle)
                        // Reserve both button paddings, icons and the independent source shortcut.
                        val fullActions = with(LocalDensity.current) {
                            (textWidths[0] + maxOf(textWidths[1], textWidths[2])).toDp()
                        } + 174.dp
                        val narrow = usableWidth - edge * 2 < fullActions
                        val reading = tab != GalDetailTab.OVERVIEW
                        val stageHeight = if (reading) minOf(sceneHeight, 300.dp,
                            maxOf(usableHeight * .29f, minOf(156.dp * fontScale, usableHeight * .42f))) else sceneHeight
                        Column(Modifier.fillMaxSize().windowInsetsPadding(insets)) {
                            Row(Modifier.fillMaxWidth().background(DetailSceneNight).padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                GalDetailBack(back, compact)
                                Box(Modifier.weight(1f)) {
                                    CompositionLocalProvider(LocalContentColor provides DetailSceneInk) { placeTabs(false, true) }
                                }
                                if (typing) CompositionLocalProvider(LocalContentColor provides DetailSceneInk) {
                                    placeSecondary(true)
                                }
                            }
                            // Give the active editor the full remaining height. The workspace and
                            // its scroll state stay mounted throughout the IME animation.
                            if (!typing) GalDetailScene(game, picture, artwork, compact, short || reading,
                                edge, active, profileVisible, onProfile,
                                modifier = Modifier.fillMaxWidth().height(stageHeight).sceneArrival(entrance, 0, 5.dp)) {
                                Row(Modifier.fillMaxWidth().sceneArrival(entrance, 2, 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.weight(1f, fill = false)) {
                                        placePrimary(tab == GalDetailTab.EDITIONS, openEditions)
                                    }
                                    placeSecondary(narrow)
                                }
                            }
                            Box(Modifier.fillMaxWidth().weight(1f).background(MaterialTheme.colorScheme.surface),
                                contentAlignment = Alignment.TopCenter) {
                                placeWorkspace(Modifier.widthIn(max = 760.dp).fillMaxWidth().fillMaxHeight()
                                    .padding(horizontal = edge))
                            }
                        }
                    }
                }
            }
        }
        if (profileVisible) profileSheet(artwork)
    }
}

/** Only the pane reveal moves. Measure the title and action once at their final width. */
@Composable
private fun GalDetailLandscapeFrame(
    modifier: Modifier,
    paneOpen: Boolean,
    paneVisited: Boolean,
    fullReader: Boolean,
    readerWidth: Dp,
    stage: @Composable () -> Unit,
    panel: @Composable () -> Unit,
) {
    val target = if (paneOpen) 1f else 0f
    val reveal = if (LocalMotionEnabled.current) {
        animateFloatAsState(target,
            tween(if (paneOpen) MangaMotion.Content else MangaMotion.Quick,
                easing = if (paneOpen) MangaMotion.EnterEasing else MangaMotion.ExitEasing),
            label = "gal-detail-panel-reveal")
    } else rememberUpdatedState(target)
    Box(modifier.clipToBounds()) {
        Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().layout { measurable, constraints ->
            val occupied = if (fullReader || !paneOpen) 0 else readerWidth.roundToPx()
            val width = (constraints.maxWidth - occupied).coerceIn(0, constraints.maxWidth)
            val child = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
            layout(width, child.height) { child.placeRelative(0, 0) }
        }.motionInputGate(!(fullReader && paneOpen)), propagateMinConstraints = true) { stage() }
        if (paneOpen || paneVisited) {
            Box(Modifier.align(Alignment.CenterEnd).width(readerWidth).fillMaxHeight().drawWithContent {
                if (paneOpen) drawContent()
                else if (reveal.value > 0f) {
                    // The retiring controls are parked beyond the viewport. Translate only their drawing
                    // so the exposed stage accepts taps immediately, even during a reversal.
                    val shift = size.width * reveal.value * if (layoutDirection == LayoutDirection.Rtl) 1f else -1f
                    translate(left = shift) { this@drawWithContent.drawContent() }
                }
            }.layout { measurable, constraints ->
                val child = measurable.measure(constraints)
                layout(child.width, child.height) {
                    val progress = reveal.value
                    if (paneOpen || progress > 0f) {
                        val x = if (paneOpen) ((1f - progress) * child.width).roundToInt() else child.width
                        child.placeRelativeWithLayer(x, 0)
                    }
                }
            }.motionInputGate(paneOpen), propagateMinConstraints = true) { panel() }
        }
    }
}

@Composable
private fun GalDetailStageControls(
    onBack: () -> Unit,
    closesPane: Boolean,
    compact: Boolean,
    paneOpen: Boolean,
    solid: Boolean,
    expandFocus: FocusRequester,
    onExpand: () -> Unit,
    tools: @Composable () -> Unit,
) {
    val controlColor = DetailSceneNight.copy(alpha = if (solid) 1f else .83f)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        GalDetailBack(onBack, compact, if (closesPane) "返回作品舞台" else "返回上一页")
        BoxWithConstraints(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            if (!paneOpen) {
                val width = maxWidth
                val brief = width < 128.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
                MotionTextButton(onClick = onExpand, modifier = Modifier.focusRequester(expandFocus),
                    colors = ButtonDefaults.textButtonColors(containerColor = controlColor, contentColor = DetailSceneInk),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp)) {
                    Icon(Icons.Outlined.Info, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (brief) "详情" else "详情与版本", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Box(contentAlignment = Alignment.Center) {
            Box(Modifier.size(if (compact) 28.dp else 32.dp).background(controlColor, CircleShape))
            CompositionLocalProvider(LocalContentColor provides DetailSceneInk) { tools() }
        }
    }
}

@Composable
private fun GalDetailPanel(
    modifier: Modifier,
    compact: Boolean,
    solid: Boolean,
    collapseFocus: FocusRequester,
    onCollapse: () -> Unit,
    historyBack: (() -> Unit)?,
    tabs: @Composable () -> Unit,
    workspace: @Composable (Modifier) -> Unit,
    title: (@Composable () -> Unit)?,
) {
    Surface(modifier.semantics { paneTitle = "作品详情" }, shape = RoundedCornerShape(if (compact) 15.dp else 22.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = if (solid) 1f else .97f),
        contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = if (compact) 4.dp else 10.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (historyBack != null) {
                    MotionIconButton(onClick = historyBack, tooltip = "返回上一页") {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回上一页", Modifier.size(18.dp))
                    }
                }
                Box(Modifier.weight(1f)) { tabs() }
                MotionIconButton(onClick = onCollapse, modifier = Modifier.focusRequester(collapseFocus),
                    tooltip = "收起作品详情") {
                    Icon(Icons.Outlined.Close, "收起作品详情", Modifier.size(18.dp))
                }
            }
            if (title != null) Box(Modifier.fillMaxWidth().padding(horizontal = if (compact) 13.dp else 22.dp)) {
                title()
            }
            Spacer(Modifier.height(4.dp))
            workspace(Modifier.fillMaxWidth().weight(1f).padding(horizontal = if (compact) 13.dp else 22.dp))
        }
    }
}

/**
 * Reserve the title and action row before image delivery. Keep the portrait
 * intact and anchor a wide scene to the visible stage.
 */
@Composable
private fun GalDetailScene(
    game: GalOnlineGame, picture: GalCoverState, art: GalDetailArt?,
    compact: Boolean, short: Boolean, edge: Dp, active: Boolean, profileVisible: Boolean,
    onProfile: () -> Unit, modifier: Modifier, activity: String? = null,
    controls: (@Composable () -> Unit)? = null, actions: @Composable () -> Unit,
) {
    val access = LocalPlatformAccessibilityPreferences.current
    val opaque = access.increaseContrast || access.reduceTransparency
    val landscape = controls != null
    BoxWithConstraints(modifier.clipToBounds().background(DetailSceneNight)) {
        val density = LocalDensity.current
        val scale = density.fontScale.coerceAtLeast(1f)
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val available = (maxWidth - edge * 2).coerceAtLeast(0.dp)
        val gap = if (compact || available < 400.dp) 8.dp else 16.dp
        val hasImage = !picture.images.cover.isNullOrBlank() || !picture.images.artwork.isNullOrBlank()
        val pictureWidth = minOf(available * if (landscape) .46f else .38f, available - gap - 144.dp * scale)
            .takeIf { hasImage && it >= 56.dp } ?: 0.dp
        val titleWidth = minOf(716.dp, if (pictureWidth > 0.dp) available - pictureWidth - gap else available)
        val panoramic = art != null && art.wide
        val alignment = if (rtl) .20f else .80f
        Box(Modifier.matchParentSize().drawWithCache {
            val wash = art?.pigment?.let { pigment -> Brush.radialGradient(listOf(
                lerp(DetailSceneNight, pigment, .26f), DetailSceneNight),
                center = Offset(size.width * alignment, size.height * .46f),
                radius = maxOf(size.width * .84f, size.height * .7f, 1f)) }
            onDrawBehind { if (wash != null) drawRect(wash) }
        })
        if (art != null && panoramic && pictureWidth > 0.dp) {
            val crop = galSceneArtworkFillsFrame(art.ratio, maxWidth / maxHeight.coerceAtLeast(1.dp), inPane = true)
            art.Draw(Modifier.matchParentSize(), if (crop) ContentScale.Crop else ContentScale.Fit)
            // Never use a sampled hue for ink. The dark field extends beyond the
            // final glyph even for a pure white image and for RTL layouts.
            Box(Modifier.matchParentSize().drawWithCache {
                val field = ((edge + titleWidth).toPx() / size.width.coerceAtLeast(1f)).coerceIn(.05f, .92f)
                val end = (field + .20f).coerceAtMost(1f)
                val clear = DetailSceneNight.copy(alpha = 0f)
                val guard = DetailSceneNight.copy(alpha = if (opaque) 1f else .84f)
                val side = Brush.horizontalGradient(0f to DetailSceneNight, (field / end) to guard, 1f to clear,
                    startX = if (rtl) size.width else 0f,
                    endX = if (rtl) size.width * (1f - end) else size.width * end)
                val foot = Brush.verticalGradient(listOf(clear, guard, DetailSceneNight),
                    startY = (size.height - 136.dp.toPx()).coerceAtLeast(0f), endY = size.height.coerceAtLeast(1f))
                onDrawBehind {
                    drawRect(side)
                    drawRect(foot)
                }
            })
        }
        Column(Modifier.fillMaxSize().padding(horizontal = edge).padding(
            top = if (compact || short) 4.dp else 12.dp, bottom = when {
                compact || short -> 4.dp
                landscape -> 24.dp
                else -> 12.dp
            }), verticalArrangement = Arrangement.spacedBy(if (compact || short) 4.dp else 8.dp)) {
            controls?.invoke()
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.BottomStart) {
                val room = maxHeight
                // A late cover error cannot insert its retry ahead of the title in keyboard order.
                GalDetailCaption(game, activity, active, profileVisible, onProfile, titleWidth, room,
                    compact || short, landscape, access.increaseContrast)
                if (!panoramic && pictureWidth > 0.dp) {
                    val frame = Modifier.align(Alignment.CenterEnd).width(pictureWidth).fillMaxHeight()
                    if (art != null) art.Draw(frame, ContentScale.Fit, "作品封面")
                    else if (picture.canRetry && room >= 44.dp) Box(frame, contentAlignment = Alignment.Center) {
                        MediaCoverRetry(title = game.title, enabled = active && !profileVisible, onRetry = picture::retry)
                    }
                }
            }
            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                CompositionLocalProvider(LocalContentColor provides DetailSceneInk) { actions() }
            }
        }
    }
}

@Composable
private fun GalDetailCaption(
    game: GalOnlineGame, activity: String?, active: Boolean, profileVisible: Boolean, onProfile: () -> Unit,
    width: Dp, height: Dp, compact: Boolean, landscape: Boolean, highContrast: Boolean,
) {
    val density = LocalDensity.current
    val scale = density.fontScale.coerceAtLeast(1f)
    val typography = MaterialTheme.typography
    val title = when {
        height < 60.dp * scale || width < 164.dp * scale -> typography.titleMedium.copy(fontSize = 18.sp, lineHeight = 24.sp)
        compact || width < 244.dp * scale -> typography.titleLarge.copy(fontSize = 21.sp, lineHeight = 27.sp)
        landscape && width >= 388.dp * scale && height >= 212.dp * scale ->
            typography.headlineLarge.copy(fontSize = 32.sp, lineHeight = 40.sp)
        else -> typography.headlineSmall.copy(fontSize = 25.sp, lineHeight = 32.sp)
    }
    val line = with(density) { title.lineHeight.toDp() }
    val note = with(density) { typography.bodySmall.lineHeight.toDp() } + 4.dp
    val lines = when {
        height >= line * 3 + note -> 3
        height >= line * 2 -> 2
        else -> 1
    }
    val spare = height - line * lines
    val byline = remember(game) { galWorkByline(game) }
    val alternate = remember(game.title, game.aliases) {
        game.aliases.firstOrNull { it.isNotBlank() && !it.equals(game.title, ignoreCase = true) }
    }
    val muted = if (highContrast) DetailSceneInk else DetailSceneInk.copy(alpha = .86f)
    Column(Modifier.width(width), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // Supplementary names arrive late and grow upwards from the title.
        if (!compact && alternate != null && spare >= note * 3 && width >= 220.dp * scale)
            Text(alternate, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = typography.bodySmall)
        if (activity != null && spare >= note * 2) Text(activity, color = DetailSceneInk, maxLines = 1,
            overflow = TextOverflow.Ellipsis, style = typography.bodySmall.copy(fontWeight = FontWeight.SemiBold))
        GalProfileTarget(game.stageId, profileVisible, active, onProfile) { frame, open ->
            MediaDetailTitle(game.title, frame.fillMaxWidth(), color = DetailSceneInk,
                enabled = active && !profileVisible, maxLines = lines, style = title.copy(fontWeight = FontWeight.Bold),
                onOpen = open)
        }
        if (spare >= note) Text(if (activity != null && spare < note * 2) activity else byline,
            color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = typography.bodySmall)
    }
}

internal class GalDetailArt(
    val painter: Painter, val ratio: Float, val opacity: State<Float>, private val tone: GalDiscoveryTone?,
) {
    val wide get() = ratio >= 1.35f
    val pigment get() = tone?.color

    @Composable
    fun Draw(modifier: Modifier, scale: ContentScale, description: String? = null) {
        Image(painter, contentDescription = description, modifier = modifier.graphicsLayer { alpha = opacity.value },
            contentScale = scale)
    }
}

@Composable
internal fun rememberGalDetailArt(picture: GalCoverState, width: Dp, height: Dp, visible: Boolean = true): GalDetailArt? {
    val source = picture.source ?: return null
    val context = LocalMangaContext.current
    val density = LocalDensity.current
    val targetWidth = with(density) { coverDecodeSize(width, 1f).width }
        .coerceAtMost(if (MangaHazeRuntime.isLowRamDevice) 1088 else 1600)
    val targetHeight = with(density) { coverDecodeSize(height, 1f).height }
        .coerceAtMost(if (MangaHazeRuntime.isLowRamDevice) 896 else 1200)
    val revision = picture.revision
    val request = remember(context, picture, source, targetWidth, targetHeight, revision) {
        picture.request(ImageRequest.Builder(imagePlatformContext(context)).size(targetWidth, targetHeight).softwareBitmap(), source)
    }
    key(picture, request, revision) {
        rememberAsyncImagePainter(request, contentScale = ContentScale.Fit, onSuccess = { result ->
            val image = result.result.image
            picture.accept(source, revision, result.painter, image.width, image.height, image)
        }, onError = { picture.reject(source, revision) })
    }
    val image = picture.decoded
    // The stage and the sheet use one sample from this decoded source. Keep the
    // local jacket out of the discovery cache, including on a failed-source retry.
    val access = LocalPlatformAccessibilityPreferences.current
    val tone = if (image != null && !access.increaseContrast && !access.reduceTransparency)
        remember(picture, image.source) { GalDiscoveryTone() } else null
    if (visible) tone?.Sample(image)
    val motion = LocalMotionEnabled.current
    val opacity = animateFloatAsState(if (image == null) 0f else 1f, if (motion)
        tween(MangaMotion.Content, easing = MangaMotion.EnterEasing) else snap(), label = "gal-detail-artwork")
    return if (image == null) null else remember(image, opacity, tone) { GalDetailArt(image.painter, image.aspect, opacity, tone) }
}

@Composable
private fun GalDetailBack(onBack: () -> Unit, compact: Boolean, label: String = "返回上一页") {
    val highContrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    MotionIconButton(onClick = onBack, tooltip = label) {
        Box(Modifier.size(if (compact) 26.dp else 30.dp)
            .background(DetailSceneNight.copy(alpha = if (highContrast) .88f else .63f), CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = label, tint = DetailSceneInk,
                modifier = Modifier.size(if (compact) 15.dp else 18.dp))
        }
    }
}

@Composable
private fun GalDetailTabs(
    tab: GalDetailTab,
    onSelectTab: (GalDetailTab) -> Unit,
    landscape: Boolean,
    active: Boolean,
) {
    val tabs = GalDetailTab.entries
    val labels = remember { tabs.map(GalDetailTab::title) }
    val selected = tabs.indexOf(tab)
    val highContrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val ink = LocalContentColor.current
    val compact = LocalGalCompactDetail.current
    val tabSize = 12.sp
    val pixels = rememberTabLabelPixels(labels, tabSize, FontWeight.Bold, FontWeight.Medium)
    val cell = maxOf(36.dp, with(LocalDensity.current) { pixels.max().toDp() } + 8.dp)
    val width = cell * tabs.size
    val preferIcons = landscape || useLandscapeDestinationTabs()
    val iconWidth = if (preferIcons) destinationTabsWidth(labels) else null
    val menu = if (platformKind == PlatformKind.DESKTOP) 34.dp else 48.dp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Only offer icons when the shared rail fits the actual inline glyphs,
        // labels and padding. Otherwise keep the text before spending a row on icons.
        if (iconWidth != null && maxWidth >= iconWidth) {
            GalgameIconRail(selected, labels, remember { tabs.map(GalDetailTab::icon) }, { onSelectTab(tabs[it]) },
                enabled = active, foreground = ink, muted = ink.copy(alpha = .70f))
        } else {
            val overflow = maxWidth < width
            val slots = if (overflow) ((maxWidth - menu) / cell).toInt().coerceIn(0, tabs.size) else tabs.size
            // Keep the active destination visible even when the side panel only fits a few tabs.
            val visible = remember(slots, selected) {
                when {
                    slots < 2 -> emptyList()
                    selected < slots -> tabs.take(slots)
                    else -> tabs.take(slots - 1) + tab
                }
            }
            Row(Modifier.fillMaxWidth().focusGroup(), verticalAlignment = Alignment.CenterVertically) {
                if (visible.isNotEmpty()) {
                    MotionTabs(visible.indexOf(tab), visible.map(GalDetailTab::title), { i -> visible.getOrNull(i)?.let(onSelectTab) },
                        enabled = active, modifier = Modifier.weight(1f), foreground = ink,
                        muted = ink.copy(alpha = if (highContrast) .94f else .70f),
                        treatment = MotionTabTreatment.Underline, indicator = ink,
                        selectedFontWeight = FontWeight.Bold, fontSize = tabSize,
                        controlHeight = if (compact) 44.dp else 48.dp)
                }
                if (overflow) GalChoiceMenu(if (visible.isEmpty()) tab.title else "全部作品栏目",
                    enabled = active, restoreSelection = true, overflowGlyph = if (visible.isEmpty()) null else 20.dp) {
                    for (item in tabs) add(ActionMenuEntry(item.title, icon = item.icon, selected = item == tab) {
                        onSelectTab(item)
                    })
                }
            }
        }
    }
}

private fun galWorkByline(game: GalOnlineGame): String =
    listOfNotNull(game.source.title, game.released, game.info.developer)
        .filter(String::isNotBlank).distinct().joinToString(" · ")

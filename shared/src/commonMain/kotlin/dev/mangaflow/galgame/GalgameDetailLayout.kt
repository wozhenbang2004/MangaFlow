package dev.mangaflow.galgame

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.LocalTextStyle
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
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
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.imagePlatformContext
import dev.mangaflow.ui.MediaDetailTitle
import dev.mangaflow.ui.coverDecodeSize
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
import kotlin.math.roundToInt

private val DetailSceneNight = Color(0xFF171B25)
private val DetailSceneInk = Color(0xFFF8F7F4)
internal val LocalGalCompactDetail = staticCompositionLocalOf { false }
internal val GalCompactTabGap = 22.dp
private val GalCompactTabEdge = 10.dp

/** Match the controlled-height, compact underlined MotionTabs used by both Galgame rails. */
@Composable
internal fun measureGalCompactTabs(
    labels: List<String>,
    fontSize: TextUnit,
    selectedWeight: FontWeight = FontWeight.Medium,
): List<Dp> {
    val measure = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = LocalTextStyle.current.copy(fontSize = fontSize, fontWeight = FontWeight.Medium)
    return remember(measure, labels, density, style, selectedWeight) {
        val selectedStyle = style.copy(fontWeight = selectedWeight)
        labels.map { label ->
            val normal = measure.measure(label, style, maxLines = 1).size.width
            val pixels = if (selectedStyle == style) normal else maxOf(normal,
                measure.measure(label, selectedStyle, maxLines = 1).size.width)
            // Each cell adds 3dp of outer and 2dp of text padding to both sides.
            with(density) { pixels.toDp() } + 10.dp
        }
    }
}

internal fun galCompactTabsWidth(widths: List<Dp>): Dp =
    widths.fold(0.dp) { total, width -> total + width } +
        GalCompactTabGap * widths.lastIndex.coerceAtLeast(0) + GalCompactTabEdge * 2 + 4.dp

internal enum class GalDetailTab(val title: String, val icon: ImageVector) {
    OVERVIEW("概览", Icons.Outlined.Info), EDITIONS("版本", Icons.Outlined.Layers),
    PEOPLE("人物", Icons.Outlined.PersonOutline), GALLERY("图集", Icons.Outlined.Image),
    RELATED("关联", Icons.Outlined.Link), REVIEWS("评价", Icons.Outlined.StarOutline),
    GUIDES("攻略", Icons.AutoMirrored.Outlined.MenuBook), SOURCES("来源", Icons.Outlined.Language),
}

internal class GalWorkVisitState {
    val record = GalRecordState()
    val selectedBuilds = mutableStateMapOf<String, String>()
    var choice by mutableStateOf<GalOnlineGame?>(null)
    var details by mutableStateOf<Map<String, GalOnlineGame>>(emptyMap())
    var completed by mutableStateOf<Set<String>>(emptySet())
    // Visit-local catalogue metadata only. Resolved downloads, passwords and entered text stay
    // with their current operation and never enter the saved navigation state.
    val releases = linkedMapOf<String, GalReleasePage>()
    var findingSources by mutableStateOf(false)
    var sourceMatches by mutableStateOf<Map<GalSource, GalRelatedResults>>(emptyMap())
    var matchIdentity by mutableStateOf<GalSourceIdentity?>(null)
}

@Composable
internal fun GalWorkDetailLayout(
    game: GalOnlineGame,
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
    primary: @Composable (editionsVisible: Boolean, openEditions: () -> Unit) -> Unit,
    secondary: @Composable (asMenu: Boolean, editionsVisible: Boolean) -> Unit,
    body: @Composable () -> Unit,
) {
    // A software keyboard must never turn a portrait detail into a closed landscape panel.
    KeepSearchSceneStable(active)
    val typing = active && searchKeyboardVisible()
    var paneChoice by rememberSaveable(visitId) { mutableStateOf<Boolean?>(null) }
    // Keep one arrival across the narrow/wide layout breakpoint and tab changes.
    val entrance = rememberSceneArrival(visitId, active)
    val currentPrimary by rememberUpdatedState(primary)
    val placePrimary = remember { movableContentOf<Boolean, () -> Unit> { visible, open -> currentPrimary(visible, open) } }
    val currentSecondary by rememberUpdatedState(secondary)
    val placeSecondary = remember { movableContentOf<Boolean, Boolean> { menu, visible -> currentSecondary(menu, visible) } }
    val currentTabs by rememberUpdatedState<@Composable (Boolean, Boolean) -> Unit> { landscape, interactive ->
        val enabled = active && interactive && !profileVisible
        GalDetailTabs(tab, { if (enabled) onSelectTab(it) }, loading, landscape, enabled)
    }
    val placeTabs = remember { movableContentOf<Boolean, Boolean> { landscape, interactive -> currentTabs(landscape, interactive) } }
    val tabArrival = galPaneArrival(tab, tab.ordinal, 9.dp, active)
    val currentWorkspace by rememberUpdatedState<@Composable (Modifier) -> Unit> { frame ->
        state.SaveableStateProvider("${game.stageId}:${tab.name}") {
            val compact = LocalGalCompactDetail.current
            Column(frame.then(tabArrival).sceneArrival(entrance, 4).verticalScroll(rememberScrollState()).padding(
                top = if (compact) 9.dp else 16.dp, bottom = if (compact) 14.dp else 24.dp,
            ), verticalArrangement = Arrangement.spacedBy(if (compact) 7.dp else 12.dp)) {
                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) { body() }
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
        val keyboardInput = rememberKeyboardNavigation()
        val expandFocus = remember { FocusRequester() }
        val collapseFocus = remember { FocusRequester() }
        var pendingFocus by remember(visitId) { mutableStateOf<Boolean?>(null) }
        fun setPane(open: Boolean) {
            if (active && !profileVisible && landscape && open != paneOpen) {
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
                setPane(true)
                onSelectTab(GalDetailTab.EDITIONS)
            }
        }
        LaunchedEffect(pendingFocus, paneOpen, active, landscape) {
            val target = pendingFocus
            if (active && landscape && target != null && target == paneOpen) {
                withFrameNanos { }
                if (keyboardInput()) {
                    val requester = if (target) collapseFocus else expandFocus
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
            minOf(174.dp * fontScale, usableHeight * .44f, 266.dp), 364.dp)
        val artwork = rememberGalDetailArt(game.stageId, game.artwork, game.cover, maxWidth,
            if (landscape) maxHeight else sceneHeight)
        Surface(Modifier.fillMaxSize().motionInputGate(active && !profileVisible), color = DetailSceneNight) {
            CompositionLocalProvider(LocalGalCompactDetail provides compact) {
                MaterialTheme(typography = bodyTypography) {
                    val edge = when {
                        compact -> 14.dp
                        usableWidth < 460.dp -> 16.dp
                        short -> 18.dp
                        else -> 28.dp
                    }
                    val showMetadata = usableHeight >= 255.dp && (!short || fontScale <= 1.35f)
                    if (landscape) {
                        val largeType = fontScale - 1f
                        val minReader = 260.dp + 102.dp * largeType
                        val minStage = 210.dp + 68.dp * largeType
                        val fullReader = usableWidth < minReader + minStage
                        val readerWidth = if (fullReader) usableWidth else
                            (usableWidth * if (compact) .47f else .40f)
                                .coerceIn(minReader, minOf(maxOf(680.dp, minReader), usableWidth - minStage))
                        val accessibility = LocalPlatformAccessibilityPreferences.current
                        val solid = accessibility.increaseContrast || accessibility.reduceTransparency
                        GalLandscapeDetailBackdrop(artwork, maxWidth / maxHeight.coerceAtLeast(1.dp), solid)
                        GalDetailLandscapeFrame(
                            modifier = Modifier.fillMaxSize().windowInsetsPadding(insets),
                            paneOpen = paneOpen, paneVisited = paneVisited, fullReader = fullReader, readerWidth = readerWidth,
                            stage = {
                                Column(Modifier.fillMaxSize().sceneArrival(entrance, 0, 5.dp).padding(
                                    start = edge, end = if (compact) edge else 24.dp,
                                    top = if (compact) 2.dp else 12.dp, bottom = if (compact) 4.dp else 20.dp,
                                )) {
                                    GalDetailStageControls(back, closesPane, compact, paneOpen, solid, expandFocus, { setPane(true) }) {
                                        placeSecondary(true, paneOpen && tab == GalDetailTab.EDITIONS)
                                    }
                                    GalLandscapeDetailStage(game, artwork, compact, short || usableHeight < 370.dp * fontScale,
                                        showMetadata, active && !profileVisible, onProfile,
                                        stageActivity.takeIf { !paneOpen && usableHeight >= 300.dp * fontScale },
                                        Modifier.fillMaxWidth().weight(1f)) {
                                        Box(Modifier.sceneArrival(entrance, 2, 4.dp)) {
                                            placePrimary(paneOpen && tab == GalDetailTab.EDITIONS, openEditions)
                                        }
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
                                    title = if (fullReader && !typing && usableHeight >= 270.dp * fontScale) ({
                                        MediaDetailTitle(game.title, compact = true, maxLines = 1,
                                            enabled = active && paneOpen && !profileVisible,
                                            style = MaterialTheme.typography.titleMedium, onOpen = onProfile)
                                    }) else null,
                                )
                            },
                        )
                    } else {
                        val narrow = usableWidth - edge * 2 < 330.dp * fontScale
                        val reading = tab != GalDetailTab.OVERVIEW
                        val stageHeight = if (reading) minOf(sceneHeight, 270.dp,
                            maxOf(usableHeight * .29f, minOf(154.dp * fontScale, usableHeight * .4f))) else sceneHeight
                        Column(Modifier.fillMaxSize().windowInsetsPadding(insets)) {
                            Row(Modifier.fillMaxWidth().background(DetailSceneNight).padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                GalDetailBack(back, compact)
                                Box(Modifier.weight(1f)) {
                                    CompositionLocalProvider(LocalContentColor provides DetailSceneInk) { placeTabs(false, true) }
                                }
                                if (narrow) CompositionLocalProvider(LocalContentColor provides DetailSceneInk) {
                                    placeSecondary(true, tab == GalDetailTab.EDITIONS)
                                }
                            }
                            // Give the active editor the full remaining height. The workspace and
                            // its scroll state stay mounted throughout the IME animation.
                            if (!typing) GalDetailScene(game, artwork, compact, short || narrow || reading,
                                showMetadata && stageHeight >= 177.dp * fontScale, edge, active && !profileVisible, onProfile,
                                modifier = Modifier.fillMaxWidth().height(stageHeight).sceneArrival(entrance, 0, 5.dp)) {
                                Row(Modifier.sceneArrival(entrance, 2, 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    placePrimary(tab == GalDetailTab.EDITIONS, openEditions)
                                    if (!narrow) placeSecondary(false, tab == GalDetailTab.EDITIONS)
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

/** Keep the panel at its reading width while the stage gives up or reclaims the exposed space. */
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
            val occupied = if (fullReader) 0 else (readerWidth * reveal.value).roundToPx()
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
        Spacer(Modifier.weight(1f))
        if (!paneOpen) {
            MotionTextButton(onClick = onExpand, modifier = Modifier.focusRequester(expandFocus),
                colors = ButtonDefaults.textButtonColors(containerColor = controlColor, contentColor = DetailSceneInk),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp)) {
                Icon(Icons.Outlined.Info, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("详情与版本", maxLines = 1, overflow = TextOverflow.Ellipsis)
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

@Composable
private fun GalDetailScene(
    game: GalOnlineGame,
    art: GalDetailArt?,
    compact: Boolean,
    short: Boolean,
    showMetadata: Boolean,
    edge: Dp,
    active: Boolean,
    onProfile: () -> Unit,
    modifier: Modifier,
    actions: @Composable () -> Unit,
) {
    val accessibility = LocalPlatformAccessibilityPreferences.current
    val solid = accessibility.increaseContrast || accessibility.reduceTransparency
    BoxWithConstraints(modifier.clipToBounds().background(DetailSceneNight), contentAlignment = Alignment.BottomStart) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        // Keep a portrait cover intact. A landscape scene can carry a shaded caption below.
        if (art != null && !art.wide && maxWidth >= 284.dp * scale && maxHeight >= 162.dp * scale) {
            val posterWidth = minOf((maxWidth - edge * 2) * .34f, maxHeight * .64f)
            Column(Modifier.fillMaxSize().padding(horizontal = edge, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    art.Draw(Modifier.width(posterWidth).fillMaxHeight(), ContentScale.Fit)
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        MediaDetailTitle(game.title, color = DetailSceneInk, enabled = active, maxLines = if (short) 2 else 3,
                            style = (if (short) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall)
                                .copy(fontWeight = FontWeight.SemiBold), onOpen = onProfile)
                        if (showMetadata) Text(galWorkByline(game), color = DetailSceneInk.copy(alpha = .85f),
                            maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Box(Modifier.heightIn(min = 48.dp).horizontalScroll(rememberScrollState())) {
                    CompositionLocalProvider(LocalContentColor provides DetailSceneInk) { actions() }
                }
            }
            return@BoxWithConstraints
        }
        if (art != null) {
            val scenic = art.wide && galSceneArtworkFillsFrame(art.ratio, maxWidth / maxHeight.coerceAtLeast(1.dp), inPane = true)
            val frame = if (scenic) Modifier.fillMaxSize() else Modifier.align(Alignment.TopCenter)
                .fillMaxWidth().fillMaxHeight(.86f).padding(top = 6.dp)
            art.Draw(frame, if (scenic) ContentScale.Crop else ContentScale.Fit)
        }
        GalDetailSceneFooter(game, actions, Modifier.fillMaxWidth().background(Brush.verticalGradient(
            0f to Color.Transparent,
            .30f to DetailSceneNight.copy(alpha = if (solid) .94f else .70f),
            1f to DetailSceneNight.copy(alpha = if (solid) 1f else .86f),
        )).verticalScroll(rememberScrollState(), reverseScrolling = true).padding(
            start = edge, end = edge, top = if (short) 18.dp else 36.dp,
            bottom = if (compact || short) 8.dp else 22.dp,
        ), short, showMetadata, active, onProfile, null)
    }
}

internal class GalDetailArt(val painter: Painter, val ratio: Float, val opacity: State<Float>) {
    val wide get() = ratio >= 1.35f

    @Composable
    fun Draw(modifier: Modifier, scale: ContentScale, description: String? = null) {
        Image(painter, contentDescription = description, modifier = modifier.graphicsLayer { alpha = opacity.value },
            contentScale = scale)
    }
}

@Composable
internal fun rememberGalDetailArt(
    owner: String, preferred: String?, fallback: String?, width: Dp, height: Dp,
): GalDetailArt? {
    val context = LocalMangaContext.current
    val artwork = preferred?.takeUnless(String::isBlank)
    val cover = fallback?.takeUnless(String::isBlank)
    var artworkFailed by remember(owner, artwork) { mutableStateOf(false) }
    val source = artwork?.takeUnless { artworkFailed } ?: cover ?: return null
    val density = LocalDensity.current
    val targetWidth = with(density) { coverDecodeSize(width, 1f).width }
        .coerceAtMost(if (MangaHazeRuntime.isLowRamDevice) 1088 else 1600)
    val targetHeight = with(density) { coverDecodeSize(height, 1f).height }
        .coerceAtMost(if (MangaHazeRuntime.isLowRamDevice) 896 else 1200)
    val request = remember(context, source, targetWidth, targetHeight) {
        ImageRequest.Builder(imagePlatformContext(context)).data(source)
            .size(targetWidth, targetHeight).crossfade(0).build()
    }
    return key(owner, request) {
        var decoded by remember { mutableStateOf(false) }
        val painter = rememberAsyncImagePainter(request, contentScale = ContentScale.Fit,
            onSuccess = { decoded = true }, onError = {
                decoded = false
                if (source == artwork && cover != source) artworkFailed = true
            })
        val size = painter.intrinsicSize
        val ratio = if (decoded && size.isSpecified && size.width > 0f && size.height > 0f &&
            size.width.isFinite() && size.height.isFinite()) size.width / size.height else 0f
        val motion = LocalMotionEnabled.current
        val opacity = animateFloatAsState(if (ratio > 0f) 1f else 0f, if (motion)
            tween(MangaMotion.Content, easing = MangaMotion.EnterEasing) else snap(), label = "gal-detail-artwork")
        if (ratio > 0f) remember(painter, ratio, opacity) { GalDetailArt(painter, ratio, opacity) } else null
    }
}

@Composable
private fun GalLandscapeDetailBackdrop(art: GalDetailArt?, frameRatio: Float, solid: Boolean) {
    Box(Modifier.fillMaxSize().clipToBounds().background(Brush.horizontalGradient(
        listOf(DetailSceneNight, Color(0xFF384654), Color(0xFF242D39)),
    ))) {
        if (art?.wide == true) {
            val crop = galSceneArtworkFillsFrame(art.ratio, frameRatio, inPane = true)
            art.Draw(Modifier.matchParentSize(), if (crop) ContentScale.Crop else ContentScale.Fit)
            val scrim = listOf(DetailSceneNight.copy(alpha = if (solid) .66f else .44f), Color.Transparent)
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            Box(Modifier.matchParentSize().background(Brush.horizontalGradient(if (rtl) scrim.reversed() else scrim)))
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                0f to DetailSceneNight.copy(alpha = .25f), .36f to Color.Transparent,
                1f to DetailSceneNight.copy(alpha = if (solid) .99f else .86f),
            )))
        }
    }
}

@Composable
private fun GalLandscapeDetailStage(
    game: GalOnlineGame,
    art: GalDetailArt?,
    compact: Boolean,
    short: Boolean,
    showMetadata: Boolean,
    active: Boolean,
    onProfile: () -> Unit,
    activity: String?,
    modifier: Modifier,
    primary: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.BottomStart) {
        val poster = art?.takeUnless { it.wide }
        val splitPoster = poster != null && maxWidth >= 460.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val footer: @Composable (Modifier) -> Unit = { frame ->
            GalDetailSceneFooter(game, primary,
                frame.verticalScroll(rememberScrollState(), reverseScrolling = true)
                    .padding(bottom = if (compact) 3.dp else 10.dp), short, showMetadata, active, onProfile, activity)
        }
        when {
            poster == null -> footer(Modifier.widthIn(max = 760.dp).fillMaxWidth().align(Alignment.BottomStart))
            splitPoster -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 28.dp),
                verticalAlignment = Alignment.Bottom) {
                footer(Modifier.weight(1.1f))
                poster.Draw(Modifier.weight(1f).fillMaxHeight().padding(vertical = if (compact) 5.dp else 18.dp),
                    ContentScale.Fit)
            }
            else -> {
                val titleHeight = maxHeight * if (short) .75f else .56f
                Column(Modifier.fillMaxSize()) {
                    poster.Draw(Modifier.fillMaxWidth().weight(1f).padding(vertical = if (compact) 3.dp else 10.dp),
                        ContentScale.Fit)
                    footer(Modifier.fillMaxWidth().heightIn(max = titleHeight))
                }
            }
        }
    }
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
    loading: Boolean,
    landscape: Boolean,
    active: Boolean,
) {
    val tabs = GalDetailTab.entries
    val labels = remember { tabs.map(GalDetailTab::title) }
    val selected = tabs.indexOf(tab)
    val highContrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val ink = LocalContentColor.current
    Column(Modifier.fillMaxWidth()) {
        if (landscape || useLandscapeDestinationTabs()) {
            GalgameIconRail(selected, labels, remember { tabs.map(GalDetailTab::icon) }, { onSelectTab(tabs[it]) },
                enabled = active, foreground = ink, muted = ink.copy(alpha = .70f))
        } else {
            val compact = LocalGalCompactDetail.current
            val tabSize = if (compact) 11.sp else 12.sp
            val naturalWidth = maxOf(if (compact) 40.dp else 44.dp,
                measureGalCompactTabs(labels, tabSize, FontWeight.Bold).max()) * tabs.size
            val scroll = rememberScrollState()
            val density = LocalDensity.current
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val viewport = maxWidth
                val railWidth = maxOf(viewport, naturalWidth)
                val cell = railWidth / tabs.size
                LaunchedEffect(selected, viewport, cell, scroll.maxValue) {
                    val target = with(density) {
                        val left = (cell * selected).roundToPx()
                        val right = (cell * (selected + 1)).roundToPx()
                        scroll.value.coerceIn((right - viewport.roundToPx()).coerceIn(0, left), left)
                            .coerceIn(0, scroll.maxValue)
                    }
                    if (target != scroll.value) scroll.scrollTo(target)
                }
                Box(Modifier.fillMaxWidth().horizontalScroll(scroll)) {
                    MotionTabs(selected, labels, { onSelectTab(tabs[it]) }, enabled = active,
                        modifier = Modifier.width(railWidth).focusGroup(), foreground = ink,
                        muted = ink.copy(alpha = if (highContrast) .94f else .70f),
                        treatment = MotionTabTreatment.Underline, indicator = ink,
                        selectedFontWeight = FontWeight.Bold, fontSize = tabSize,
                        controlHeight = maxOf(if (compact) 44.dp else 48.dp, 24.dp * density.fontScale))
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(if (landscape) Color.Transparent
            else ink.copy(alpha = if (highContrast) .25f else .09f))) {
            if (loading) GalBusyLine(Modifier.fillMaxSize(),
                color = ink, trackColor = Color.Transparent)
        }
    }
}

private fun galWorkByline(game: GalOnlineGame): String =
    listOfNotNull(game.info.developer, game.released, game.source.title)
        .filter(String::isNotBlank).distinct().joinToString(" · ")

@Composable
private fun GalDetailSceneFooter(
    game: GalOnlineGame,
    actions: @Composable () -> Unit,
    modifier: Modifier,
    short: Boolean,
    showMetadata: Boolean,
    active: Boolean,
    onProfile: () -> Unit,
    activity: String?,
) {
    val compact = LocalGalCompactDetail.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 7.dp)) {
        val titleStyle = when {
            short -> MaterialTheme.typography.titleLarge
            compact -> MaterialTheme.typography.headlineSmall
            else -> MaterialTheme.typography.headlineMedium
        }
        MediaDetailTitle(game.title, color = DetailSceneInk, enabled = active, maxLines = 2,
            style = titleStyle.copy(fontWeight = FontWeight.SemiBold, shadow = Shadow(DetailSceneNight, Offset(0f, 2f), 9f)),
            onOpen = onProfile)
        if (showMetadata) Text(galWorkByline(game), color = DetailSceneInk.copy(alpha = .85f), maxLines = 1,
            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
        if (activity != null) Text(activity, color = DetailSceneInk, maxLines = 1,
            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
        Box(Modifier.heightIn(min = 48.dp).horizontalScroll(rememberScrollState())) {
            CompositionLocalProvider(LocalContentColor provides DetailSceneInk) { actions() }
        }
    }
}

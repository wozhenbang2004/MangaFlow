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
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.imagePlatformContext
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
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.screenFitContentInsets
import dev.mangaflow.ui.useQuietLandscapeHeader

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
    return labels.map { label ->
        val pixels = maxOf(
            measure.measure(label, style, maxLines = 1).size.width,
            measure.measure(label, style.copy(fontWeight = selectedWeight), maxLines = 1).size.width,
        )
        // Each cell adds 3dp of outer and 2dp of text padding to both sides.
        with(density) { pixels.toDp() } + 10.dp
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
    var choice by mutableStateOf<GalOnlineGame?>(null)
    var details by mutableStateOf<Map<String, GalOnlineGame>>(emptyMap())
    var completed by mutableStateOf<Set<String>>(emptySet())
}

@Composable
internal fun GalWorkDetailLayout(
    game: GalOnlineGame,
    tab: GalDetailTab,
    onSelectTab: (GalDetailTab) -> Unit,
    onBack: () -> Unit,
    active: Boolean,
    loading: Boolean,
    state: SaveableStateHolder,
    modifier: Modifier,
    actions: @Composable () -> Unit,
    body: @Composable () -> Unit,
) {
    BackHandler(enabled = active, onBack = onBack)
    val currentActions by rememberUpdatedState(actions)
    val placeActions = remember { movableContentOf { currentActions() } }
    val currentTabs by rememberUpdatedState<@Composable (Boolean) -> Unit> { landscape ->
        GalDetailTabs(tab, { if (active) onSelectTab(it) }, loading, landscape)
    }
    val placeTabs = remember { movableContentOf<Boolean> { landscape -> currentTabs(landscape) } }
    val tabArrival = galPaneArrival(tab, tab.ordinal, 9.dp, active)
    val currentWorkspace by rememberUpdatedState<@Composable (Modifier) -> Unit> { frame ->
        state.SaveableStateProvider("${game.stageId}:${tab.name}") {
            val compact = LocalGalCompactDetail.current
            Column(frame.then(tabArrival).verticalScroll(rememberScrollState()).padding(
                top = if (compact) 9.dp else 16.dp, bottom = if (compact) 14.dp else 24.dp,
            ), verticalArrangement = Arrangement.spacedBy(if (compact) 7.dp else 12.dp)) {
                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) { body() }
            }
        }
    }
    val placeWorkspace = remember { movableContentOf<Modifier> { frame -> currentWorkspace(frame) } }
    Surface(modifier.fillMaxSize().motionInputGate(active), color = DetailSceneNight) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val insets = screenFitContentInsets()
            val padding = insets.asPaddingValues()
            val direction = LocalLayoutDirection.current
            val startInset = padding.calculateStartPadding(direction)
            val usableWidth = (maxWidth - startInset - padding.calculateEndPadding(direction)).coerceAtLeast(0.dp)
            val usableHeight = (maxHeight - padding.calculateTopPadding() - padding.calculateBottomPadding()).coerceAtLeast(0.dp)
            val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val minReader = 235.dp + 96.dp * (fontScale - 1f)
            val minStage = 205.dp + 58.dp * (fontScale - 1f)
            val landscape = usableWidth >= maxOf(480.dp, minReader + minStage) &&
                usableHeight > 0.dp && usableWidth >= usableHeight * 1.12f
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
            CompositionLocalProvider(LocalGalCompactDetail provides compact) {
                MaterialTheme(typography = bodyTypography) {
                    val edge = if (compact) 14.dp else if (short) 18.dp else 28.dp
                    val showMetadata = usableHeight >= 255.dp && (!short || fontScale <= 1.35f)
                    val back: () -> Unit = { if (active) onBack() }
                    if (landscape) {
                        val readerWidth = (usableWidth * if (compact) .46f else .41f)
                            .coerceIn(minReader, maxOf(minReader, minOf(840.dp, usableWidth - minStage)))
                        val artworkWidth = usableWidth - readerWidth + startInset
                        val vertical = WindowInsetsSides.Top + WindowInsetsSides.Bottom
                        Row(Modifier.fillMaxSize()) {
                            GalDetailScene(game, back, placeActions, compact, short, showMetadata, edge,
                                modifier = Modifier.width(artworkWidth).fillMaxHeight(),
                                chrome = Modifier.windowInsetsPadding(insets.only(vertical + WindowInsetsSides.Start)))
                            Column(Modifier.weight(1f).fillMaxHeight().background(MaterialTheme.colorScheme.surface)
                                .windowInsetsPadding(insets.only(vertical + WindowInsetsSides.End))
                                .padding(horizontal = edge), horizontalAlignment = Alignment.CenterHorizontally) {
                                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                                    placeTabs(true)
                                    placeWorkspace(Modifier.weight(1f).widthIn(max = 760.dp).fillMaxWidth())
                                }
                            }
                        }
                    } else {
                        Column(Modifier.fillMaxSize().windowInsetsPadding(insets)) {
                            Row(Modifier.fillMaxWidth().background(DetailSceneNight).padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                GalDetailBack(back, compact)
                                Box(Modifier.weight(1f)) {
                                    CompositionLocalProvider(LocalContentColor provides DetailSceneInk) { placeTabs(false) }
                                }
                            }
                            GalDetailScene(game, null, placeActions, compact, short, showMetadata, edge,
                                modifier = Modifier.fillMaxWidth().height((usableHeight * .38f).coerceAtMost(360.dp)))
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
    }
}

@Composable
private fun GalDetailScene(
    game: GalOnlineGame,
    back: (() -> Unit)?,
    actions: @Composable () -> Unit,
    compact: Boolean,
    short: Boolean,
    showMetadata: Boolean,
    edge: Dp,
    modifier: Modifier,
    chrome: Modifier = Modifier,
) {
    val accessibility = LocalPlatformAccessibilityPreferences.current
    val solid = accessibility.increaseContrast || accessibility.reduceTransparency
    Box(modifier.clipToBounds()) {
        GalDetailArtwork(game, Modifier.matchParentSize())
        Column(Modifier.fillMaxSize().then(chrome)) {
            if (back != null) GalDetailBack(back, compact, Modifier.padding(
                start = edge, top = if (compact) 2.dp else 8.dp))
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomStart) {
                GalDetailSceneFooter(game, actions, Modifier.fillMaxWidth().background(Brush.verticalGradient(
                    0f to Color.Transparent,
                    .30f to DetailSceneNight.copy(alpha = if (solid) .94f else .70f),
                    1f to DetailSceneNight.copy(alpha = if (solid) 1f else .86f),
                )).verticalScroll(rememberScrollState(), reverseScrolling = true).padding(
                    start = edge, end = edge, top = if (short) 18.dp else 36.dp,
                    bottom = if (compact || short) 8.dp else 22.dp,
                ), short, showMetadata)
            }
        }
    }
}

@Composable
private fun GalDetailArtwork(game: GalOnlineGame, modifier: Modifier) {
    val context = LocalMangaContext.current
    val artwork = game.artwork?.takeUnless(String::isBlank)
    val cover = game.cover?.takeUnless(String::isBlank)
    var artworkFailed by remember(game.stageId, artwork) { mutableStateOf(false) }
    val source = artwork?.takeUnless { artworkFailed } ?: cover
    BoxWithConstraints(modifier.clipToBounds().background(
        Brush.horizontalGradient(listOf(DetailSceneNight, Color(0xFF394451))),
    )) {
        if (source != null) {
            val density = LocalDensity.current
            val targetWidth = with(density) { coverDecodeSize(maxWidth, 1f).width }
                .coerceAtMost(if (MangaHazeRuntime.isLowRamDevice) 1088 else 1600)
            val targetHeight = with(density) { coverDecodeSize(maxHeight, 1f).height }
                .coerceAtMost(if (MangaHazeRuntime.isLowRamDevice) 896 else 1200)
            val frameRatio = maxWidth / maxHeight.coerceAtLeast(1.dp)
            val request = remember(context, source, targetWidth, targetHeight) {
                ImageRequest.Builder(imagePlatformContext(context)).data(source)
                    .size(targetWidth, targetHeight).crossfade(0).build()
            }
            key(game.stageId, request) {
                var decoded by remember { mutableStateOf(false) }
                val painter = rememberAsyncImagePainter(request, contentScale = ContentScale.Fit,
                    onSuccess = { decoded = true }, onError = {
                        decoded = false
                        if (source == artwork && cover != source) artworkFailed = true
                    })
                val intrinsic = painter.intrinsicSize
                val ratio = if (decoded && intrinsic.isSpecified && intrinsic.width > 0 && intrinsic.height > 0 &&
                    intrinsic.width.isFinite() && intrinsic.height.isFinite()) intrinsic.width / intrinsic.height else 0f
                val motion = LocalMotionEnabled.current
                val opacity = animateFloatAsState(if (ratio > 0f) 1f else 0f, if (motion)
                    tween(MangaMotion.Content, easing = MangaMotion.EnterEasing) else snap(), label = "gal-detail-artwork")
                if (ratio > 0f) {
                    val scenic = source == artwork && galSceneArtworkFillsFrame(ratio, frameRatio, inPane = true)
                    val frame = if (scenic) Modifier.fillMaxSize() else Modifier.align(Alignment.TopCenter)
                        .fillMaxWidth().fillMaxHeight(.86f).padding(top = 6.dp)
                    Image(painter, contentDescription = null, modifier = frame.graphicsLayer { alpha = opacity.value },
                        contentScale = if (scenic) ContentScale.Crop else ContentScale.Fit,
                        alignment = Alignment.Center)
                }
            }
        }
    }
}

@Composable
private fun GalDetailBack(onBack: () -> Unit, compact: Boolean, modifier: Modifier = Modifier) {
    val highContrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    MotionIconButton(onClick = onBack, modifier = modifier, tooltip = "返回") {
        Box(Modifier.size(if (compact) 26.dp else 30.dp)
            .background(DetailSceneNight.copy(alpha = if (highContrast) .88f else .63f), CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回", tint = DetailSceneInk,
                modifier = Modifier.size(if (compact) 15.dp else 18.dp))
        }
    }
}

@Composable
private fun GalDetailTabs(tab: GalDetailTab, onSelectTab: (GalDetailTab) -> Unit, loading: Boolean, landscape: Boolean) {
    val tabs = GalDetailTab.entries
    val labels = tabs.map(GalDetailTab::title)
    val selected = tabs.indexOf(tab)
    val highContrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val ink = LocalContentColor.current
    Column(Modifier.fillMaxWidth()) {
        if (landscape || useQuietLandscapeHeader()) {
            GalgameIconRail(selected, labels, tabs.map(GalDetailTab::icon), { onSelectTab(tabs[it]) }, slot = 48.dp,
                foreground = ink, muted = ink.copy(alpha = .70f))
        } else {
            val compact = LocalGalCompactDetail.current
            val density = LocalDensity.current
            val tabSize = if (compact) 11.sp else 12.sp
            val slotWidth = maxOf(if (compact) 40.dp else 44.dp, measureGalCompactTabs(labels, tabSize, FontWeight.Bold).max())
            val scroll = rememberScrollState()
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val viewport = maxWidth
                val railWidth = maxOf(viewport, slotWidth * tabs.size)
                val cell = railWidth / tabs.size
                LaunchedEffect(selected, viewport, cell) {
                    val target = with(density) {
                        val left = (cell * selected).roundToPx()
                        val right = (cell * (selected + 1)).roundToPx()
                        when {
                            left < scroll.value -> left
                            right > scroll.value + viewport.roundToPx() -> right - viewport.roundToPx()
                            else -> scroll.value
                        }.coerceAtLeast(0)
                    }
                    if (target != scroll.value) scroll.scrollTo(target)
                }
                Box(Modifier.horizontalScroll(scroll)) {
                    MotionTabs(selected, labels, { onSelectTab(tabs[it]) },
                        modifier = Modifier.width(railWidth).focusGroup(),
                        foreground = ink, muted = ink.copy(alpha = if (highContrast) .94f else .70f),
                        treatment = MotionTabTreatment.Underline, indicator = ink,
                        selectedFontWeight = FontWeight.Bold,
                        fontSize = tabSize, controlHeight = if (compact) 44.dp else 48.dp)
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(ink.copy(alpha = if (highContrast) .25f else .09f))) {
            if (loading) GalBusyLine(Modifier.fillMaxSize(),
                color = ink, trackColor = Color.Transparent)
        }
    }
}

@Composable
private fun GalDetailSceneFooter(
    game: GalOnlineGame,
    actions: @Composable () -> Unit,
    modifier: Modifier,
    short: Boolean,
    showMetadata: Boolean,
) {
    val compact = LocalGalCompactDetail.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 7.dp)) {
        val titleStyle = if (short) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineLarge
        Text(game.title, Modifier.semantics { heading() }, color = DetailSceneInk, maxLines = 2,
            overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, style = titleStyle.copy(
                shadow = Shadow(DetailSceneNight, Offset(0f, 2f), 9f),
            ))
        val context = listOfNotNull(game.info.developer, game.released, game.source.title).distinct().joinToString(" · ")
        if (showMetadata) Text(context, color = DetailSceneInk.copy(alpha = .85f), maxLines = 1,
            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
        Box(Modifier.heightIn(min = 48.dp).horizontalScroll(rememberScrollState())) {
            CompositionLocalProvider(LocalContentColor provides DetailSceneInk) { actions() }
        }
    }
}

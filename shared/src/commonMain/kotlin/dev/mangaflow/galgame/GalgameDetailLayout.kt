package dev.mangaflow.galgame

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.GlassSurfaceRole
import dev.mangaflow.ui.LiquidGlassSurface
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.isCompactLandscapeViewport
import dev.mangaflow.ui.motion.BackHandler
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.screenFitContentInsets
import kotlinx.coroutines.launch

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

internal enum class GalDetailTab(val title: String) {
    OVERVIEW("概览"), EDITIONS("版本"), PEOPLE("人物"), GALLERY("图集"), RELATED("关联"),
    REVIEWS("评价"), GUIDES("攻略"), SOURCES("来源"),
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
    actions: @Composable () -> Unit,
    body: @Composable () -> Unit,
) {
    BackHandler(enabled = active, onBack = onBack)
    val currentActions by rememberUpdatedState(actions)
    val placeActions = remember { movableContentOf { currentActions() } }
    val backdrop = rememberHazeState()
    Surface(Modifier.fillMaxSize().motionInputGate(active), color = DetailSceneNight) {
        Box(Modifier.fillMaxSize()) {
            GalDetailArtwork(game, Modifier.matchParentSize().mangaHazeSource(backdrop))
            BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(screenFitContentInsets())) {
                val compact = platformKind == PlatformKind.ANDROID && isCompactLandscapeViewport(maxWidth, maxHeight)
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
                        Column(Modifier.fillMaxSize()) {
                            GalDetailNavigation(tab, { if (active) onSelectTab(it) }, { if (active) onBack() }, backdrop)
                            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().height(if (compact) 1.dp else 2.dp),
                                color = DetailSceneInk, trackColor = Color.Transparent)
                            state.SaveableStateProvider("${game.stageId}:${tab.name}") {
                                if (tab == GalDetailTab.OVERVIEW) {
                                    GalDetailOverview(game, backdrop, placeActions, body, Modifier.weight(1f).fillMaxWidth())
                                } else {
                                    GalDetailInformation(game, backdrop, placeActions, body, Modifier.weight(1f).fillMaxWidth())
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
private fun GalDetailArtwork(game: GalOnlineGame, modifier: Modifier) {
    val artwork = game.artwork?.takeUnless(String::isBlank)
    val cover = game.cover?.takeUnless(String::isBlank)
    var artworkFailed by remember(game.stageId, artwork) { mutableStateOf(false) }
    val image = artwork?.takeUnless { artworkFailed } ?: cover
    var ratio by remember(game.stageId, image) { mutableFloatStateOf(0f) }
    BoxWithConstraints(modifier.background(Brush.horizontalGradient(listOf(DetailSceneNight, Color(0xFF394451))))) {
        val viewportRatio = maxWidth / maxHeight.coerceAtLeast(1.dp)
        val scenic = image == artwork && ratio >= 1.35f && ratio / viewportRatio in .72f..1.42f
        if (image != null) AsyncImage(
            model = image, contentDescription = null, modifier = Modifier.fillMaxSize(),
            contentScale = if (scenic) ContentScale.Crop else ContentScale.Fit,
            alignment = if (scenic) Alignment.Center else BiasAlignment(.65f, 0f),
            onSuccess = { success ->
                val decoded = success.result.image
                ratio = if (decoded.width > 0 && decoded.height > 0) decoded.width.toFloat() / decoded.height else 0f
            },
            onError = {
                ratio = 0f
                if (image == artwork && cover != image) artworkFailed = true
            },
        )
    }
}

@Composable
private fun GalDetailNavigation(
    tab: GalDetailTab,
    onSelectTab: (GalDetailTab) -> Unit,
    onBack: () -> Unit,
    backdrop: HazeState,
) {
    val tabs = GalDetailTab.entries
    val labels = tabs.map(GalDetailTab::title)
    val compact = LocalGalCompactDetail.current
    val density = LocalDensity.current
    val tabSize = if (compact) 12.sp else 13.sp
    val tabWidths = measureGalCompactTabs(labels, tabSize)
    val selected = tabs.indexOf(tab)
    val labelWidth = galCompactTabsWidth(tabWidths)
    Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(
        listOf(DetailSceneNight.copy(alpha = .83f), DetailSceneNight.copy(alpha = .36f), Color.Transparent),
    )).padding(start = if (compact) 8.dp else 10.dp, end = if (compact) 8.dp else 10.dp,
        top = if (compact) 1.dp else 4.dp, bottom = if (compact) 2.dp else 4.dp),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        GalDetailGlass(backdrop, cornerRadius = if (compact) 18.dp else 22.dp) {
            MotionIconButton(onClick = onBack, tooltip = "返回") {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回",
                    modifier = Modifier.size(if (compact) 18.dp else 24.dp))
            }
        }
        BoxWithConstraints(Modifier.weight(1f)) {
            val viewport = maxWidth
            val scroll = rememberScrollState()
            val left = tabWidths.take(selected).fold(GalCompactTabEdge) { offset, width -> offset + width + GalCompactTabGap }
            val right = left + tabWidths[selected] + GalCompactTabEdge
            LaunchedEffect(selected, viewport, left, right) {
                val target = with(density) {
                    when {
                        left.roundToPx() < scroll.value -> left.roundToPx()
                        right.roundToPx() > scroll.value + viewport.roundToPx() -> (right - viewport).roundToPx()
                        else -> scroll.value
                    }.coerceAtLeast(0)
                }
                if (target != scroll.value) scroll.scrollTo(target)
            }
            Box(Modifier.horizontalScroll(scroll)) {
                MotionTabs(selected, labels, { onSelectTab(tabs[it]) },
                    modifier = Modifier.width(labelWidth),
                    foreground = DetailSceneInk, muted = DetailSceneInk.copy(alpha = .72f),
                    compact = true, treatment = MotionTabTreatment.Underline, indicator = DetailSceneInk,
                    fontSize = tabSize, controlHeight = if (compact) 42.dp else 48.dp)
            }
        }
    }
}

@Composable
private fun GalDetailOverview(
    game: GalOnlineGame,
    backdrop: HazeState,
    actions: @Composable () -> Unit,
    body: @Composable () -> Unit,
    modifier: Modifier,
) {
    BoxWithConstraints(modifier) {
        val compactLandscape = LocalGalCompactDetail.current
        val compact = maxHeight < 350.dp || compactLandscape
        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val sceneHeight = maxOf(maxHeight, (if (compactLandscape) 104.dp else 124.dp) * fontScale)
        val edge = if (compactLandscape) {
            if (maxWidth >= 760.dp) 18.dp else 14.dp
        } else if (maxWidth < 610.dp) 16.dp else 28.dp
        val showMetadata = !compactLandscape || (maxHeight >= 252.dp && fontScale <= 1.35f)
        val scroll = rememberLazyListState()
        val motion = LocalMotionEnabled.current
        val coroutine = rememberCoroutineScope()
        LazyColumn(Modifier.fillMaxSize(), state = scroll) {
            item("scene") {
                Box(Modifier.fillMaxWidth().height(sceneHeight), contentAlignment = Alignment.BottomStart) {
                    GalDetailFooterShade(Modifier.fillMaxWidth().fillMaxHeight(if (compactLandscape) .43f else .58f)
                        .align(Alignment.BottomCenter))
                    Row(Modifier.fillMaxWidth().padding(horizontal = edge, vertical = if (compactLandscape) 7.dp else edge),
                        horizontalArrangement = Arrangement.spacedBy(if (compactLandscape) 4.dp else 8.dp),
                        verticalAlignment = Alignment.Bottom) {
                        GalDetailSceneFooter(game, backdrop, actions, Modifier.weight(1f), compact,
                            showTitle = true, showMetadata = showMetadata)
                        GalDetailGlass(backdrop, cornerRadius = if (compactLandscape) 18.dp else 22.dp) {
                            MotionIconButton(onClick = {
                                coroutine.launch {
                                    if (motion) scroll.animateScrollToItem(1) else scroll.scrollToItem(1)
                                }
                            }, tooltip = "作品资料") {
                                Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "作品资料",
                                    modifier = Modifier.size(if (compactLandscape) 18.dp else 24.dp))
                            }
                        }
                    }
                }
            }
            item("information") {
                Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface),
                    contentAlignment = Alignment.TopCenter) {
                    Column(Modifier.widthIn(max = 940.dp).fillMaxWidth().padding(horizontal = edge,
                        vertical = if (compactLandscape) 10.dp else 20.dp),
                        verticalArrangement = Arrangement.spacedBy(if (compactLandscape) 8.dp else 12.dp)) {
                        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) { body() }
                    }
                }
            }
        }
    }
}

@Composable
private fun GalDetailInformation(
    game: GalOnlineGame,
    backdrop: HazeState,
    actions: @Composable () -> Unit,
    body: @Composable () -> Unit,
    modifier: Modifier,
) {
    BoxWithConstraints(modifier) {
        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val compactLandscape = LocalGalCompactDetail.current
        val split = if (compactLandscape) maxWidth >= 570.dp + 124.dp * (fontScale - 1f)
            else maxWidth >= 630.dp * fontScale && maxWidth > maxHeight * 1.05f
        val compact = maxHeight < 340.dp || compactLandscape
        val showMetadata = !compactLandscape || (maxHeight >= 252.dp && fontScale <= 1.35f)
        val stageFraction = if (compactLandscape) .37f else .39f
        val scroll = rememberScrollState()
        val surface = MaterialTheme.colorScheme.surface
        val information by rememberUpdatedState<@Composable (Modifier) -> Unit> { bounds ->
            Column(bounds.background(surface.copy(alpha = .96f))
                .verticalScroll(scroll).padding(horizontal = if (compactLandscape) 12.dp else 20.dp,
                    vertical = if (compactLandscape) 8.dp else 14.dp),
                verticalArrangement = Arrangement.spacedBy(if (compactLandscape) 6.dp else 10.dp)) {
                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) { body() }
            }
        }
        val placeInformation = remember { movableContentOf<Modifier> { bounds -> information(bounds) } }
        if (split) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(stageFraction).fillMaxHeight(), contentAlignment = Alignment.BottomStart) {
                    GalDetailFooterShade(Modifier.fillMaxWidth().fillMaxHeight(if (compactLandscape) .48f else .64f)
                        .align(Alignment.BottomCenter))
                    GalDetailSceneFooter(game, backdrop, actions,
                        Modifier.padding(horizontal = if (compactLandscape) 12.dp else 18.dp,
                            vertical = if (compactLandscape) 7.dp else 18.dp), compact,
                        showTitle = true, showMetadata = showMetadata)
                }
                placeInformation(Modifier.weight(1f - stageFraction).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                placeInformation(Modifier.weight(1f).fillMaxWidth())
                GalDetailSceneFooter(game, backdrop, actions, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp),
                    compact = true, showTitle = false, showMetadata = false)
            }
        }
    }
}

@Composable
private fun GalDetailSceneFooter(
    game: GalOnlineGame,
    backdrop: HazeState,
    actions: @Composable () -> Unit,
    modifier: Modifier,
    compact: Boolean,
    showTitle: Boolean,
    showMetadata: Boolean,
) {
    val compactLandscape = LocalGalCompactDetail.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(if (compactLandscape) 3.dp else 5.dp)) {
        if (showTitle) {
            Text(game.title, Modifier.semantics { heading() }, color = DetailSceneInk, maxLines = if (compact) 1 else 2,
                overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold,
                style = if (compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineLarge)
            val context = listOfNotNull(game.info.developer, game.released, game.source.title).distinct().joinToString(" · ")
            if (showMetadata) Text(context, color = DetailSceneInk.copy(alpha = .85f),
                maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
        }
        GalDetailGlass(backdrop, cornerRadius = if (compactLandscape) 20.dp else 24.dp) {
            Box(Modifier.heightIn(min = 44.dp).horizontalScroll(rememberScrollState())
                .padding(if (compactLandscape) 1.dp else 3.dp)) { actions() }
        }
    }
}

@Composable
private fun GalDetailGlass(backdrop: HazeState, cornerRadius: Dp, content: @Composable () -> Unit) {
    LiquidGlassSurface(backdrop, cornerRadius = cornerRadius, role = GlassSurfaceRole.ARTWORK,
        surfaceColor = DetailSceneNight, contentColor = DetailSceneInk, elevation = 0.dp, preferSource = true) {
        content()
    }
}

@Composable
private fun GalDetailFooterShade(modifier: Modifier) {
    Box(modifier.background(Brush.verticalGradient(
        0f to Color.Transparent, .60f to DetailSceneNight.copy(alpha = .46f), 1f to DetailSceneNight.copy(alpha = .87f),
    )))
}

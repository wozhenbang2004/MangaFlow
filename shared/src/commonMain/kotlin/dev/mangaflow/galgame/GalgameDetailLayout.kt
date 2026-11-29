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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.ui.GlassSurfaceRole
import dev.mangaflow.ui.LiquidGlassSurface
import dev.mangaflow.ui.glass.mangaHazeSource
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
            Column(Modifier.fillMaxSize().windowInsetsPadding(screenFitContentInsets())) {
                GalDetailNavigation(tab, { if (active) onSelectTab(it) }, { if (active) onBack() }, backdrop)
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp),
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
    val measure = rememberTextMeasurer()
    val density = LocalDensity.current
    val textStyle = LocalTextStyle.current.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium)
    val labelWidth = tabs.fold(0.dp) { total, item ->
        val pixels = measure.measure(item.title, textStyle, maxLines = 1).size.width
        total + with(density) { pixels.toDp() } + 6.dp
    }
    Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(
        listOf(DetailSceneNight.copy(alpha = .83f), DetailSceneNight.copy(alpha = .36f), Color.Transparent),
    )).padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        GalDetailGlass(backdrop, cornerRadius = 22.dp) {
            MotionIconButton(onClick = onBack, tooltip = "返回") {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
            }
        }
        Box(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
            MotionTabs(tabs.indexOf(tab), tabs.map(GalDetailTab::title), { onSelectTab(tabs[it]) },
                modifier = Modifier.width(labelWidth + 22.dp * (tabs.size - 1) + 24.dp),
                foreground = DetailSceneInk, muted = DetailSceneInk.copy(alpha = .72f),
                compact = true, treatment = MotionTabTreatment.Underline, indicator = DetailSceneInk,
                controlHeight = 48.dp)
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
        val compact = maxHeight < 350.dp
        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val sceneHeight = maxOf(maxHeight, 124.dp * fontScale)
        val edge = if (maxWidth < 610.dp) 16.dp else 28.dp
        val scroll = rememberLazyListState()
        val motion = LocalMotionEnabled.current
        val coroutine = rememberCoroutineScope()
        LazyColumn(Modifier.fillMaxSize(), state = scroll) {
            item("scene") {
                Box(Modifier.fillMaxWidth().height(sceneHeight), contentAlignment = Alignment.BottomStart) {
                    GalDetailFooterShade(Modifier.fillMaxWidth().fillMaxHeight(.58f).align(Alignment.BottomCenter))
                    Row(Modifier.fillMaxWidth().padding(edge),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                        GalDetailSceneFooter(game, backdrop, actions, Modifier.weight(1f), compact, showTitle = true)
                        GalDetailGlass(backdrop, cornerRadius = 22.dp) {
                            MotionIconButton(onClick = {
                                coroutine.launch {
                                    if (motion) scroll.animateScrollToItem(1) else scroll.scrollToItem(1)
                                }
                            }, tooltip = "作品资料") {
                                Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "作品资料")
                            }
                        }
                    }
                }
            }
            item("information") {
                Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface),
                    contentAlignment = Alignment.TopCenter) {
                    Column(Modifier.widthIn(max = 940.dp).fillMaxWidth().padding(horizontal = edge, vertical = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
        val split = maxWidth >= 630.dp * fontScale && maxWidth > maxHeight * 1.05f
        val compact = maxHeight < 340.dp
        val scroll = rememberScrollState()
        val surface = MaterialTheme.colorScheme.surface
        val information by rememberUpdatedState<@Composable (Modifier) -> Unit> { bounds ->
            Column(bounds.background(surface.copy(alpha = .96f))
                .verticalScroll(scroll).padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) { body() }
            }
        }
        val placeInformation = remember { movableContentOf<Modifier> { bounds -> information(bounds) } }
        if (split) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(.39f).fillMaxHeight(), contentAlignment = Alignment.BottomStart) {
                    GalDetailFooterShade(Modifier.fillMaxWidth().fillMaxHeight(.64f).align(Alignment.BottomCenter))
                    GalDetailSceneFooter(game, backdrop, actions, Modifier.padding(18.dp), compact, showTitle = true)
                }
                placeInformation(Modifier.weight(.61f).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                placeInformation(Modifier.weight(1f).fillMaxWidth())
                GalDetailSceneFooter(game, backdrop, actions, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp),
                    compact = true, showTitle = false)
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
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (showTitle) {
            Text(game.title, Modifier.semantics { heading() }, color = DetailSceneInk, maxLines = if (compact) 1 else 2,
                overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold,
                style = if (compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineLarge)
            val context = listOfNotNull(game.info.developer, game.released, game.source.title).distinct().joinToString(" · ")
            Text(context, color = DetailSceneInk.copy(alpha = .85f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall)
        }
        GalDetailGlass(backdrop, cornerRadius = 24.dp) {
            Box(Modifier.heightIn(min = 44.dp).horizontalScroll(rememberScrollState()).padding(3.dp)) { actions() }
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

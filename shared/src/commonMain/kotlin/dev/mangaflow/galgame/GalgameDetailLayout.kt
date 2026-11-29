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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.mangaflow.ui.motion.BackHandler
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.screenFitContentInsets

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
    val tabItems = GalDetailTab.entries
    val currentPane by rememberUpdatedState<@Composable (Modifier) -> Unit> { pane ->
        GalDetailTabPane(game, tab, tabItems, onSelectTab, loading, state, pane, body)
    }
    val placePane = remember { movableContentOf<Modifier> { pane -> currentPane(pane) } }
    val currentActions by rememberUpdatedState(actions)
    val placeActions = remember { movableContentOf { currentActions() } }
    Surface(Modifier.fillMaxSize().motionInputGate(active), color = MaterialTheme.colorScheme.surface) {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(screenFitContentInsets())) {
            val extra = LocalDensity.current.fontScale.coerceAtLeast(1f) - 1f
            val split = maxWidth >= 740.dp + 120.dp * extra ||
                (maxWidth >= 565.dp + 80.dp * extra && maxWidth > maxHeight * 1.2f)
            val short = maxHeight < 440.dp
            val heroWidth = if (maxWidth >= 1100.dp || short) .39f else .36f
            val stackedHero = (maxHeight * (if (short) .52f else .40f))
                .coerceAtMost(if (short) 186.dp else 242.dp)
            if (split) {
                Row(Modifier.fillMaxSize()) {
                    GalDetailHero(game, onBack, placeActions, Modifier.weight(heroWidth).fillMaxHeight(), compact = short)
                    placePane(Modifier.weight(1f - heroWidth).fillMaxHeight())
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    GalDetailHero(game, onBack, placeActions, Modifier.fillMaxWidth().height(stackedHero), compact = short)
                    placePane(Modifier.fillMaxWidth().weight(1f))
                }
            }
        }
    }
}

@Composable
private fun GalDetailHero(
    game: GalOnlineGame,
    onBack: () -> Unit,
    actions: @Composable () -> Unit,
    modifier: Modifier,
    compact: Boolean,
) {
    val artwork = game.artwork?.takeUnless(String::isBlank)
    val cover = game.cover?.takeUnless(String::isBlank)
    var artworkFailed by remember(game.stageId, artwork) { mutableStateOf(false) }
    val image = artwork?.takeUnless { artworkFailed } ?: cover
    var ratio by remember(game.stageId, image) { mutableFloatStateOf(0f) }
    val hasArtwork = ratio > 0f
    val foreground = if (hasArtwork) Color.White else MaterialTheme.colorScheme.onSurface
    val context = listOfNotNull(game.info.developer, game.released, game.source.title).distinct().joinToString(" · ")
    val footerScroll = rememberScrollState()
    BoxWithConstraints(modifier.background(MaterialTheme.colorScheme.surfaceContainer)) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val actionsInHeader = maxHeight < 196.dp * scale && maxWidth >= 195.dp * scale
        val actionWidth = maxWidth * .69f
        val padding = if (compact) 12.dp else 22.dp
        val viewportRatio = maxWidth / maxHeight.coerceAtLeast(1.dp)
        val scenic = image == artwork && ratio >= 1.35f && ratio / viewportRatio in .72f..1.42f
        if (image != null) AsyncImage(
            model = image, contentDescription = null, modifier = Modifier.fillMaxSize(),
            contentScale = if (scenic) ContentScale.Crop else ContentScale.Fit,
            alignment = if (!scenic && actionsInHeader) BiasAlignment(.74f, 0f) else Alignment.Center,
            onSuccess = { success ->
                val decoded = success.result.image
                ratio = if (decoded.width > 0 && decoded.height > 0) decoded.width.toFloat() / decoded.height else 0f
            },
            onError = {
                ratio = 0f
                if (image == artwork && cover != image) artworkFailed = true
            },
        )
        if (hasArtwork) {
            Box(Modifier.fillMaxWidth().fillMaxHeight(.67f).align(Alignment.BottomCenter).background(Brush.verticalGradient(
                0f to Color.Transparent, .52f to Color(0x70141924), 1f to Color(0xE0191D27),
            )))
        }
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 9.dp, end = 9.dp, top = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                MotionIconButton(onClick = onBack, tooltip = "返回",
                    modifier = Modifier.background(
                        if (hasArtwork) Color(0x9C171C26) else MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape,
                    )) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回", tint = foreground)
                }
                if (actionsInHeader) Box(Modifier.widthIn(max = actionWidth)) { actions() }
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(footerScroll)
                .padding(start = padding, end = padding, top = 4.dp, bottom = padding),
                verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.Bottom)) {
                Text(game.title, Modifier.semantics { heading() }, color = foreground,
                    maxLines = if (actionsInHeader) 1 else if (compact) 2 else 3, overflow = TextOverflow.Ellipsis,
                    style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold)
                if (!actionsInHeader) {
                    Text(context, color = foreground.copy(alpha = .88f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall)
                    actions()
                }
            }
        }
    }
}

@Composable
private fun GalDetailTabPane(
    game: GalOnlineGame,
    tab: GalDetailTab,
    tabs: List<GalDetailTab>,
    onSelectTab: (GalDetailTab) -> Unit,
    loading: Boolean,
    state: SaveableStateHolder,
    modifier: Modifier,
    body: @Composable () -> Unit,
) {
    Column(modifier.background(MaterialTheme.colorScheme.surface)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val measure = rememberTextMeasurer()
            val density = LocalDensity.current
            val textStyle = LocalTextStyle.current.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium)
            val labelWidth = tabs.fold(0.dp) { total, item ->
                val pixels = measure.measure(item.title, textStyle, maxLines = 1).size.width
                total + with(density) { pixels.toDp() } + 6.dp
            }
            val width = maxOf(maxWidth, labelWidth + 22.dp * (tabs.size - 1) + 24.dp)
            Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                MotionTabs(tabs.indexOf(tab), tabs.map(GalDetailTab::title), { onSelectTab(tabs[it]) },
                    modifier = Modifier.width(width), compact = true, treatment = MotionTabTreatment.Underline,
                    indicator = MaterialTheme.colorScheme.primary, controlHeight = 44.dp)
            }
        }
        if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp)) else HorizontalDivider()
        state.SaveableStateProvider("${game.stageId}:${tab.name}") {
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                body()
            }
        }
    }
}

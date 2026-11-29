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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
    Surface(Modifier.fillMaxSize().motionInputGate(active), color = MaterialTheme.colorScheme.surface) {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(screenFitContentInsets())) {
            val split = maxWidth >= 740.dp || (maxWidth >= 565.dp && maxWidth > maxHeight * 1.2f)
            val heroWidth = if (maxWidth >= 1100.dp) .39f else .35f
            val short = maxHeight < 440.dp
            if (split) {
                Row(Modifier.fillMaxSize()) {
                    GalDetailHero(game, onBack, actions, Modifier.weight(heroWidth).fillMaxHeight(), compact = short)
                    placePane(Modifier.weight(1f - heroWidth).fillMaxHeight())
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    GalDetailHero(game, onBack, actions, Modifier.fillMaxWidth().height(if (short) 158.dp else 216.dp), compact = short)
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
    val image = game.artwork ?: game.cover
    val foreground = if (image == null) MaterialTheme.colorScheme.onSurface else Color.White
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainer), contentAlignment = Alignment.BottomStart) {
        if (image != null) {
            AsyncImage(model = image, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxWidth().fillMaxHeight(.67f).align(Alignment.BottomCenter).background(Brush.verticalGradient(
                0f to Color.Transparent, .52f to Color(0x70141924), 1f to Color(0xE0191D27),
            )))
        }
        MotionIconButton(onClick = onBack, tooltip = "返回",
            modifier = Modifier.align(Alignment.TopStart).padding(10.dp).background(
                if (image == null) MaterialTheme.colorScheme.surfaceContainerHighest else Color(0x6C171C26), CircleShape,
            )) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回", tint = foreground)
        }
        Column(Modifier.fillMaxWidth().padding(if (compact) 14.dp else 24.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(game.title, color = foreground, maxLines = if (compact) 2 else 3, overflow = TextOverflow.Ellipsis,
                style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold)
            val context = listOfNotNull(game.info.developer, game.released, game.source.title).distinct().joinToString(" · ")
            Text(context, color = foreground.copy(alpha = .88f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall)
            actions()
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
            val width = maxOf(maxWidth, (tabs.size * 54).dp)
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

package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.platform.localDateAt
import dev.mangaflow.ui.platform.localToday

private val DockInk = Color(0xFF202932)
private val DockPaper = Color(0xFFF7F8F5)
internal val KayoHomeModuleOrder = listOf(KayoHomeModule.MANGA, KayoHomeModule.ADULT, KayoHomeModule.NOVEL,
    KayoHomeModule.ANIME, KayoHomeModule.GALGAME)

internal enum class KayoHomeModuleLayout { RAIL, STRIP, INLINE, LAUNCHER }

internal data class KayoHomeDockSize(val stripWidth: Dp, val railWidth: Dp, val cellHeight: Dp)

@Composable
private fun launcherLabelStyle() = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium)

/** Measure the same glyph and label that the launcher draws, including the user's font. */
@Composable
internal fun rememberKayoHomeDockSize(): KayoHomeDockSize {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val style = launcherLabelStyle()
    return remember(density, measurer, style) {
        with(density) {
            val labels = KayoHomeModuleOrder.map { measurer.measure(it.title, style, maxLines = 1).size }
            val widths = labels.map { maxOf(48.dp, it.width.toDp() + 10.dp) }
            KayoHomeDockSize(widths.fold(6.dp) { width, cell -> width + cell }, widths.max() + 4.dp,
                maxOf(48.dp, labels.maxOf { it.height }.toDp() + 28.dp))
        }
    }
}

/** The home route offers five launch actions. Only the work strip has a persistent selection. */
@Composable
internal fun KayoHomeOverview(
    items: List<KayoHomeItem>,
    active: Boolean,
    loading: Boolean,
    onOpenModule: (KayoHomeModule) -> Unit,
    modifier: Modifier = Modifier,
    unavailable: Set<KayoHomeModule> = emptySet(),
    layout: KayoHomeModuleLayout = KayoHomeModuleLayout.INLINE,
) {
    val launchModule = rememberHomeModuleLauncher(onOpenModule)
    val latest = remember(items) {
        items.asSequence().filter { it.updatedAt > 0L && it.title.isNotBlank() }
            .groupBy(KayoHomeItem::module)
            .mapValues { (_, records) -> records.maxWithOrNull(compareBy<KayoHomeItem> { it.updatedAt }.thenBy { it.key }) }
    }
    val rail = layout == KayoHomeModuleLayout.RAIL
    val inline = layout == KayoHomeModuleLayout.INLINE
    val content: @Composable () -> Unit = {
        KayoHomeModuleOrder.forEach { module -> key(module) {
            val item = latest[module]
            val activity = when {
                item != null -> {
                    val time = remember(item.updatedAt) { kayoHomeActivityTime(item.updatedAt) }
                    listOfNotNull(item.title, item.detail, time).joinToString(" · ")
                }
                module in unavailable -> "上次记录暂时无法读取"
                loading -> "正在读取记录"
                else -> null
            }
            val interaction = remember { MutableInteractionSource() }
            val open: () -> Unit = { if (active) launchModule(module) }
            val ink = if (inline) DockPaper else DockInk
            Box(Modifier.then(if (rail) Modifier.fillMaxWidth() else Modifier.widthIn(min = 48.dp))
                .heightIn(min = 48.dp)
                .then(kayoHomeFocusTarget("module:${module.name}", active, open, interaction = interaction))
                .clickable(enabled = active, interactionSource = interaction, indication = null, role = Role.Button,
                    onClickLabel = "进入${module.title}", onClick = open)
                .semantics {
                    contentDescription = module.title
                    if (activity != null) stateDescription = activity
                }.motionPress(interaction, enabled = active, pressedScale = .96f), contentAlignment = Alignment.Center) {
                val caption: @Composable () -> Unit = {
                    Text(module.title, Modifier.clearAndSetSemantics { }, color = ink, style = launcherLabelStyle(),
                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
                if (inline) {
                    Row(Modifier.padding(horizontal = 9.dp), horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(module.icon, null, Modifier.size(17.dp), tint = ink)
                        caption()
                    }
                } else {
                    Column(Modifier.padding(horizontal = 5.dp, vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Icon(module.icon, null, Modifier.size(18.dp), tint = ink)
                        caption()
                    }
                }
                DesktopIconTooltip(activity, interaction, active)
            }
        } }
    }
    if (rail) {
        Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).focusGroup().padding(vertical = 3.dp),
            horizontalAlignment = Alignment.CenterHorizontally) { content() }
    } else {
        val surface = if (layout == KayoHomeModuleLayout.LAUNCHER) Modifier.background(DockPaper, RoundedCornerShape(20.dp))
            else Modifier
        Row(modifier.then(surface).horizontalScroll(rememberScrollState()).focusGroup().padding(horizontal = 3.dp),
            verticalAlignment = Alignment.CenterVertically) { content() }
    }
}

internal fun kayoHomeActivityTime(stamp: Long): String {
    val pattern = if (localDateAt(stamp).year == localToday().year) "MM-dd HH:mm" else "yyyy-MM-dd HH:mm"
    return formatInstantMillis(stamp, pattern)
}

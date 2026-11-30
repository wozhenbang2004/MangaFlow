package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.ui.motion.FeelEvent
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.rememberFeelFeedback
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.platform.localDateAt
import dev.mangaflow.ui.platform.localToday

private val DockInk = Color(0xFF202932)
private val DockPaper = Color(0xFFF7F8F5)
internal val KayoHomeModuleOrder = listOf(KayoHomeModule.MANGA, KayoHomeModule.ADULT, KayoHomeModule.NOVEL,
    KayoHomeModule.ANIME, KayoHomeModule.GALGAME)

/** All three placements open the same five destinations and expose the same real local activity. */
@Composable
internal fun KayoHomeOverview(
    items: List<KayoHomeItem>,
    active: Boolean,
    loading: Boolean,
    onOpenModule: (KayoHomeModule) -> Unit,
    modifier: Modifier = Modifier,
    unavailable: Set<KayoHomeModule> = emptySet(),
    overArtwork: Boolean = false,
    selectedModule: KayoHomeModule? = null,
) {
    val feedback = rememberFeelFeedback()
    val latest = remember(items) {
        items.asSequence().filter { it.updatedAt > 0L && it.title.isNotBlank() }
            .groupBy(KayoHomeItem::module)
            .mapValues { (_, records) -> records.maxWithOrNull(compareBy<KayoHomeItem> { it.updatedAt }.thenBy { it.key }) }
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val dock = overArtwork && maxWidth <= 64.dp
        val cell: @Composable (KayoHomeModule) -> Unit = { module ->
            key(module) {
                val item = latest[module]
                val time = item?.let { remember(it.updatedAt) { kayoHomeActivityTime(it.updatedAt) } }
                val caption = when {
                    item != null -> listOfNotNull(item.title, item.detail, time).joinToString(" · ")
                    module in unavailable -> "上次记录暂时无法读取"
                    loading -> "正在读取记录"
                    else -> "暂无活动"
                }
                KayoHomeModuleCell(module, caption, active, dock, launcher = !overArtwork,
                    current = selectedModule == module, onClick = {
                        if (active) {
                            feedback.perform(FeelEvent.Confirm)
                            onOpenModule(module)
                        }
                    })
            }
        }
        if (dock) {
            // This is normally 5 × 48dp. In a shallow resized window focus can still reveal every entry.
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 3.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                KayoHomeModuleOrder.forEach { cell(it) }
            }
        } else {
            Row(Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(if (overArtwork) 3.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                KayoHomeModuleOrder.forEach { cell(it) }
            }
        }
    }
}

@Composable
private fun KayoHomeModuleCell(module: KayoHomeModule, caption: String, active: Boolean, dock: Boolean,
    launcher: Boolean, current: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val contrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val label = module.title
    val hitArea = (if (dock) Modifier.size(48.dp) else Modifier.heightIn(min = 48.dp))
        .then(kayoHomeFocusTarget("module:${module.name}", active, onClick, interaction = interaction))
        .clickable(enabled = active, interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = "打开$label", onClick = onClick)
        .semantics {
            if (dock) contentDescription = label
            stateDescription = if (current) "当前作品所在分区，$caption" else caption
        }.motionPress(interaction, enabled = active, pressedScale = .96f)
    Box(hitArea, contentAlignment = Alignment.Center) {
        when {
            dock -> {
                Box(Modifier.size(32.dp).then(if (current) Modifier.background(DockInk, CircleShape) else Modifier),
                    contentAlignment = Alignment.Center) {
                    Icon(module.icon, null, Modifier.size(18.dp), tint = if (current) DockPaper else DockInk)
                }
                DesktopIconTooltip(label, interaction, active)
            }
            launcher -> {
                val shape = RoundedCornerShape(20.dp)
                Column(Modifier.widthIn(min = 70.dp).background(DockPaper.copy(alpha = if (contrast) 1f else .9f), shape)
                    .padding(horizontal = 12.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(module.icon, null, Modifier.size(22.dp), tint = DockInk)
                    Text(label, color = DockInk, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, softWrap = false)
                }
            }
            else -> {
                val shape = RoundedCornerShape(20.dp)
                Row(Modifier.then(if (current) Modifier.border(1.dp, DockPaper.copy(alpha = .65f), shape) else Modifier)
                    .padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(module.icon, null, Modifier.size(16.dp), tint = DockPaper)
                    Text(label, color = DockPaper, style = MaterialTheme.typography.labelLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

internal fun kayoHomeActivityTime(stamp: Long): String {
    val pattern = if (localDateAt(stamp).year == localToday().year) "MM-dd HH:mm" else "yyyy-MM-dd HH:mm"
    return formatInstantMillis(stamp, pattern)
}

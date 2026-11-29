package dev.mangaflow.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.platform.localDateAt
import dev.mangaflow.ui.platform.localToday

private val HomeOverviewInk = Color(0xFFF9F7F4)
private val HomeOverviewQuiet = Color(0xFFC5CAD4)
private val HomeDock = Color(0xFF191D25)
private val HomeModuleOrder = listOf(KayoHomeModule.MANGA, KayoHomeModule.ADULT, KayoHomeModule.NOVEL,
    KayoHomeModule.ANIME, KayoHomeModule.GALGAME)

/** A single navigation row; no second feed or vertical scroll surface. */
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
    val latest = remember(items) {
        items.asSequence().filter { it.updatedAt > 0L && it.title.isNotBlank() }
            .groupBy(KayoHomeItem::module)
            .mapValues { (_, records) ->
                records.maxWithOrNull(compareBy<KayoHomeItem> { it.updatedAt }.thenBy { it.key })
            }
    }
    BoxWithConstraints(modifier.fillMaxWidth().then(if (overArtwork) Modifier else Modifier.background(HomeDock)),
        contentAlignment = if (overArtwork) Alignment.CenterStart else Alignment.Center) {
        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val showActivity = !overArtwork && maxWidth >= 900.dp * fontScale && maxHeight >= 480.dp
        val minWidth = (if (overArtwork) 74.dp else 62.dp) * fontScale
        val needsScroll = maxWidth < minWidth * HomeModuleOrder.size
        val maxCellWidth = when {
            overArtwork -> 100.dp * fontScale
            showActivity -> 230.dp
            else -> 146.dp
        }
        val cellWidth = if (needsScroll) minWidth else (maxWidth / HomeModuleOrder.size).coerceAtMost(maxCellWidth)
        val row = if (needsScroll) Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()) else Modifier
        Row(row, horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            HomeModuleOrder.forEach { module ->
                key(module) {
                    val item = latest[module]
                    val time = item?.let { point -> remember(point.updatedAt) { kayoOverviewTime(point.updatedAt) } }
                    val caption = when {
                        item != null -> listOfNotNull(item.title, item.detail, time).joinToString(" · ")
                        module in unavailable -> "上次记录暂时无法读取"
                        loading -> "正在读取记录"
                        else -> "暂无活动"
                    }
                    KayoHomeModuleCell(module, caption, cellWidth, showActivity, active, overArtwork,
                        isCurrentWorkModule = module == selectedModule) { onOpenModule(module) }
                }
            }
        }
    }
}

@Composable
private fun KayoHomeModuleCell(
    module: KayoHomeModule,
    caption: String,
    width: Dp,
    showActivity: Boolean,
    active: Boolean,
    overArtwork: Boolean,
    isCurrentWorkModule: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hitArea = Modifier.width(width).heightIn(min = 48.dp).then(kayoHomeFocusTarget("module:${module.name}"))
        .clickable(enabled = active, interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = "打开${module.title}", onClick = onClick)
        .semantics {
            if (!showActivity) stateDescription = if (isCurrentWorkModule) "当前作品所在分区，$caption" else caption
        }
        .motionPress(interaction, enabled = active, pressedScale = .96f)
    if (overArtwork) {
        val accessibility = LocalPlatformAccessibilityPreferences.current
        Box(hitArea, contentAlignment = Alignment.Center) {
            val highlighted = if (isCurrentWorkModule) {
                val tint = if (accessibility.reduceTransparency || accessibility.increaseContrast) HomeDock
                    else HomeOverviewInk.copy(alpha = .18f)
                Modifier.background(tint, RoundedCornerShape(18.dp))
            } else Modifier
            Text(module.title, highlighted.padding(horizontal = 9.dp, vertical = 7.dp),
                color = HomeOverviewInk, style = MaterialTheme.typography.labelLarge,
                fontWeight = if (isCurrentWorkModule) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    } else {
        Column(hitArea.padding(horizontal = 3.dp, vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            Icon(module.icon, null, Modifier.size(17.dp), tint = HomeOverviewQuiet)
            Text(module.title, color = HomeOverviewInk, style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (showActivity) Text(caption, color = HomeOverviewQuiet, style = MaterialTheme.typography.labelSmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun kayoOverviewTime(stamp: Long): String {
    val pattern = if (localDateAt(stamp).year == localToday().year) "MM-dd HH:mm" else "yyyy-MM-dd HH:mm"
    return formatInstantMillis(stamp, pattern)
}

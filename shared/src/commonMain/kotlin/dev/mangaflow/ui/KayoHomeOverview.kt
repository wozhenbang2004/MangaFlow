package dev.mangaflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.formatInstantMillis
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.platform.localDateAt
import dev.mangaflow.ui.platform.localToday

private val HomeOverviewInk = Color(0xFFF9F7F4)
private val HomeOverviewQuiet = Color(0xFFC5CAD4)
private val HomeOverviewRule = Color(0x1EF9F7F4)

/** A quiet register of the latest activity in each destination, not a second set of hero cards. */
@Composable
internal fun KayoHomeOverview(
    items: List<KayoHomeItem>,
    loading: Boolean,
    onOpenModule: (KayoHomeModule) -> Unit,
    modifier: Modifier = Modifier,
    unavailable: Set<KayoHomeModule> = emptySet(),
) {
    val latest = remember(items) {
        items.asSequence().filter { it.updatedAt > 0L && it.title.isNotBlank() }
            .groupBy(KayoHomeItem::module)
            .mapValues { (_, records) ->
                records.maxWithOrNull(compareBy<KayoHomeItem> { it.updatedAt }.thenBy { it.key })
            }
    }
    Column(modifier.fillMaxWidth()) {
        KayoOverviewHeading("我的分区")
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val timeOnSide = maxWidth >= 300.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            Column(Modifier.fillMaxWidth()) {
                KayoHomeModule.entries.forEachIndexed { index, module ->
                    key(module) {
                        val item = latest[module]
                        val time = item?.let { point ->
                            remember(point.updatedAt) { "上次 · " + kayoHomeActivityTime(point.updatedAt) }
                        }
                        val caption = if (item != null) {
                            val location = item.detail?.takeIf { it.isNotBlank() && it != "最近启动" }
                            listOfNotNull(item.title, location).joinToString(" · ")
                        } else when {
                            module in unavailable -> "上次记录暂时无法读取"
                            loading -> "正在读取记录"
                            else -> "暂无可显示的活动"
                        }
                        KayoOverviewRow(focusId = "module:${module.name}", icon = module.icon, action = "打开${module.title}",
                            title = module.title, subtitle = caption, time = time,
                            timeOnSide = timeOnSide, onClick = { onOpenModule(module) })
                    }
                    if (index != KayoHomeModule.entries.lastIndex) KayoOverviewRule()
                }
            }
        }
    }
}

/** Host owns scrolling and routing. Only the host's actual history and discovery supply these rows. */
@Composable
internal fun KayoHomeShelves(
    recent: List<KayoHomeItem>,
    recommendations: List<KayoHomeItem>,
    onOpen: (KayoHomeItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val recentRows = remember(recent) {
        recent.asSequence()
            .filter { it.updatedAt > 0L && it.title.isNotBlank() }
            .sortedWith(compareByDescending<KayoHomeItem> { it.updatedAt }.thenBy { it.key })
            .distinctBy { it.module to it.targetId }.take(6).toList()
    }
    val suggestionRows = remember(recent, recommendations) {
        val recorded = recent.asSequence().filter { it.updatedAt > 0L }
            .map { it.module to it.targetId }.toSet()
        recommendations.asSequence()
            .filter { it.updatedAt == 0L && it.title.isNotBlank() && (it.module to it.targetId) !in recorded }
            .distinctBy { it.module to it.targetId }.take(4).toList()
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        KayoOverviewShelf("最近记录", recentRows, onOpen,
            emptyText = "暂无可继续的作品。")
        if (suggestionRows.isNotEmpty()) KayoOverviewShelf("发现推荐", suggestionRows, onOpen)
    }
}

@Composable
private fun KayoOverviewShelf(
    title: String,
    items: List<KayoHomeItem>,
    onOpen: (KayoHomeItem) -> Unit,
    emptyText: String? = null,
) {
    Column(Modifier.fillMaxWidth()) {
        KayoOverviewHeading(title)
        if (items.isEmpty() && emptyText != null) {
            Text(emptyText, color = HomeOverviewQuiet, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 8.dp, bottom = 5.dp))
        } else BoxWithConstraints(Modifier.fillMaxWidth()) {
            val timeOnSide = maxWidth >= 430.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            Column(Modifier.fillMaxWidth()) {
                items.forEachIndexed { index, item ->
                    key(item.key) {
                        val detail = item.detail?.takeIf { it.isNotBlank() && it != "最近启动" }
                        val subtitle = listOfNotNull(item.module.title, detail).joinToString(" · ")
                        val time = if (item.updatedAt > 0L) remember(item.updatedAt) { kayoHomeActivityTime(item.updatedAt) } else null
                        KayoOverviewRow(focusId = "shelf:${item.key}", icon = item.module.icon, action = item.actionLabel, title = item.title,
                            subtitle = subtitle, time = time, timeOnSide = timeOnSide, onClick = { onOpen(item) })
                    }
                    if (index != items.lastIndex) KayoOverviewRule()
                }
            }
        }
    }
}

@Composable
private fun KayoOverviewHeading(title: String) {
    Text(title, color = HomeOverviewInk,
        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(bottom = 7.dp).semantics { heading() })
}

@Composable
private fun KayoOverviewRule() {
    Spacer(Modifier.fillMaxWidth().padding(start = 34.dp).height(1.dp).background(HomeOverviewRule))
}

@Composable
private fun KayoOverviewRow(
    focusId: String,
    icon: ImageVector,
    action: String,
    title: String,
    subtitle: String,
    time: String?,
    timeOnSide: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).then(kayoHomeFocusTarget(focusId))
        .clickable(interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = action, onClick = onClick)
        .motionPress(interaction, pressedScale = .985f)
        .padding(horizontal = 4.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Icon(icon, null, Modifier.size(19.dp), tint = HomeOverviewQuiet)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, color = HomeOverviewInk, style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = HomeOverviewQuiet, style = MaterialTheme.typography.bodySmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!timeOnSide && time != null)
                Text(time, color = HomeOverviewQuiet, style = MaterialTheme.typography.labelSmall)
        }
        if (timeOnSide && time != null)
            Text(time, color = HomeOverviewQuiet, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(14.dp), tint = HomeOverviewQuiet)
    }
}

internal fun kayoHomeActivityTime(stamp: Long): String {
    val pattern = if (localDateAt(stamp).year == localToday().year) "MM-dd HH:mm" else "yyyy-MM-dd HH:mm"
    return formatInstantMillis(stamp, pattern)
}

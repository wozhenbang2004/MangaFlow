package dev.mangaflow.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTabs

@Composable
internal fun DesktopLocalNavigation(
    destinations: List<DesktopDestination>,
    selectedIndex: Int,
    enabled: Boolean,
    reserveCaption: Boolean,
    onNavigate: (Int) -> Unit,
    onSearch: () -> Unit,
) {
    val pages = destinations.indices.filter { !destinations[it].utility }
    val titles = pages.map { destinations[it].title }
    val current = pages.indexOf(selectedIndex)
    val minimum = desktopTabContentWidth(titles)
    val colors = MaterialTheme.colorScheme
    val contrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val captionVisible = reserveCaption && LocalDesktopWindowControlsPresent.current
    BoxWithConstraints(Modifier.fillMaxWidth().semantics { paneTitle = "专区导航" }) {
        val inset = MangaLayout.sidePadding(maxWidth)
        val end = if (captionVisible) maxOf(inset, 122.dp) else inset
        val available = (maxWidth - inset - end - 44.dp).coerceAtLeast(1.dp)
        val tabWidth = minimum.coerceAtMost(available)
        Row(Modifier.fillMaxWidth().height(44.dp).padding(start = inset, end = end),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            SectionTabViewport(current, titles.size, minimum, Modifier.width(tabWidth), enabled = enabled) { width ->
                MotionTabs(current.coerceAtLeast(0), titles, { onNavigate(pages[it]) }, Modifier.width(width),
                    indicator = colors.onSurface.copy(alpha = if (contrast) .26f else .13f),
                    selectionVisible = current >= 0, controlHeight = 38.dp, fontSize = 13.sp,
                    treatment = MotionTabTreatment.Soft, enabled = enabled)
            }
            MotionIconButton(onSearch, enabled = enabled, modifier = Modifier.size(36.dp),
                tooltip = "搜索本区 · Ctrl+K") {
                Icon(Icons.Outlined.Search, "搜索本区", Modifier.size(19.dp), tint = colors.onSurface)
            }
        }
    }
}

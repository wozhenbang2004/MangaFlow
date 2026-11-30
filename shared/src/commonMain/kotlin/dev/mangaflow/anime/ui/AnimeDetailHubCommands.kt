package dev.mangaflow.anime.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.ui.GlassSurfaceRole
import dev.mangaflow.ui.CompactGlassPopover
import dev.mangaflow.ui.CompactMenuAction
import dev.mangaflow.ui.GlassTabChoice
import dev.mangaflow.ui.LiquidGlassSurface
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.motionFocusVisible

@Composable
internal fun AnimeDetailHubCommands(destinations: List<GlassTabChoice>, backdrop: HazeState, enabled: Boolean,
    requesters: List<FocusRequester>, restoreFocus: Int?, keyboardNavigation: () -> Boolean, onFocusRestored: () -> Unit,
    onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    LiquidGlassSurface(backdrop, modifier, cornerRadius = 20.dp, role = GlassSurfaceRole.NAVIGATION, elevation = 1.dp) {
        Column(Modifier.fillMaxWidth().focusGroup().verticalScroll(rememberScrollState()).padding(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            destinations.forEachIndexed { index, section ->
                val interaction = remember(index) { MutableInteractionSource() }
                val focused by interaction.collectIsFocusedAsState()
                val ring = if (motionFocusVisible(focused)) colors.onSurface else Color.Transparent
                MotionTextButton(onClick = { onSelect(index) }, enabled = enabled, shape = shape,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                        .focusRequester(requesters[index]).border(1.5.dp, ring, shape),
                    interactionSource = interaction,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurface)) {
                    Icon(section.icon, null, Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(section.label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    LaunchedEffect(enabled, restoreFocus) {
        if (enabled && restoreFocus != null) {
            if (keyboardNavigation()) requesters.getOrNull(restoreFocus)?.requestFocus()
            onFocusRestored()
        }
    }
}

@Composable
internal fun AnimeDetailCatalogueTools(backdrop: HazeState, enabled: Boolean, canSearch: Boolean,
    searching: Boolean, reversed: Boolean, onLocate: (() -> Unit)?, onSearch: () -> Unit, onReverse: () -> Unit) {
    if (!canSearch && onLocate == null) return
    var menuOpen by remember { mutableStateOf(false) }
    LaunchedEffect(enabled) { if (!enabled) menuOpen = false }
    Box {
        MotionIconButton(onClick = { menuOpen = true }, enabled = enabled, modifier = Modifier.size(44.dp), tooltip = "集数选项") {
            Icon(Icons.Outlined.MoreHoriz, "集数选项", Modifier.size(18.dp))
        }
        CompactGlassPopover(menuOpen && enabled, backdrop, onDismiss = { menuOpen = false }, maximumWidth = 192.dp) {
            if (onLocate != null) CompactMenuAction(Icons.Outlined.MyLocation, "定位上次观看集", onClick = { menuOpen = false; onLocate() })
            if (canSearch) {
                CompactMenuAction(if (searching) Icons.Outlined.Close else Icons.Outlined.Search,
                    if (searching) "关闭集数查找" else "查找集数", onClick = { menuOpen = false; onSearch() })
                CompactMenuAction(Icons.Outlined.SwapVert, if (reversed) "改为正序" else "改为倒序",
                    onClick = { menuOpen = false; onReverse() })
            }
        }
    }
}

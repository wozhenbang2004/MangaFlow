package dev.mangaflow.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.outlined.Close
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton

internal fun mediaSearchFitsTwoColumns(width: Dp, height: Dp, fontScale: Float): Boolean =
    width >= 760.dp * fontScale && height >= 246.dp * fontScale

/** Each workspace supplies its own history and suggestions and owns any resulting query. */
@Composable
internal fun MediaSearchDraft(
    term: String, recents: List<String>, suggestions: List<String>,
    hint: String, discoverLabel: String, clearLabel: String,
    active: Boolean, onSubmit: (String) -> Unit, onClear: () -> Unit,
    onRemove: ((String) -> Unit)? = null,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    val wide = maxWidth >= 680.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    if (wide && term.isEmpty() && recents.isNotEmpty() && suggestions.isNotEmpty()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(Modifier.weight(1f)) {
                MediaSearchTerms("最近搜过", recents, active, onSubmit, clearLabel, onClear, onRemove)
            }
            Column(Modifier.weight(1f)) { MediaSearchTerms(discoverLabel, suggestions, active, onSubmit) }
        }
    } else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (term.isNotEmpty()) {
            MotionTextButton(onClick = { onSubmit(term) }, enabled = active,
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp), shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp), colors = ButtonDefaults.textButtonColors(
                    containerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = .06f),
                    contentColor = MaterialTheme.colorScheme.onSurface)) {
                Icon(Icons.Outlined.Search, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("搜索「$term」", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp))
            }
        } else if (recents.isEmpty()) {
            if (hint.isNotBlank()) Text(hint, Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            MediaSearchTerms("最近搜过", recents, active, onSubmit, clearLabel, onClear, onRemove)
        }
        if (suggestions.isNotEmpty()) MediaSearchTerms(
            if (term.isEmpty()) discoverLabel else "相关搜索", suggestions, active, onSubmit)
    }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MediaSearchTerms(
    title: String, terms: List<String>, active: Boolean, onSubmit: (String) -> Unit,
    clearLabel: String = "", onClear: (() -> Unit)? = null, onRemove: ((String) -> Unit)? = null,
) {
    val unique = remember(terms) {
        terms.asSequence().filter(String::isNotBlank).distinctBy { it.lowercase() }.toList()
    }
    var editing by remember(clearLabel) { mutableStateOf(false) }
    val deleting = editing && onRemove != null
    if (unique.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(start = 4.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (onRemove != null) MotionTextButton({ editing = !editing },
                Modifier.heightIn(min = 44.dp), enabled = active) {
                Text(if (editing) "完成" else "管理", style = MaterialTheme.typography.labelMedium)
            }
            if (onClear != null && (onRemove == null || deleting)) MotionIconButton(onClick = onClear, enabled = active,
                modifier = Modifier.size(44.dp), tooltip = clearLabel) {
                Icon(Icons.Outlined.DeleteOutline, clearLabel, Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (term in unique) key(term) {
                val interaction = remember { MutableInteractionSource() }
                val hovered by interaction.collectIsHoveredAsState()
                val colors = MaterialTheme.colorScheme
                val emphasized = hovered && active
                MotionTextButton(onClick = {
                    if (deleting) onRemove?.invoke(term) else onSubmit(term)
                }, enabled = active, interactionSource = interaction,
                    modifier = Modifier.widthIn(max = 240.dp).heightIn(min = 44.dp)
                        .semantics { if (deleting) contentDescription = "移除记录，$term" },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.textButtonColors(
                        containerColor = if (emphasized) colors.primary.copy(alpha = .12f) else colors.onSurface.copy(alpha = .045f),
                        contentColor = if (emphasized) colors.primary else colors.onSurface),
                    contentPadding = PaddingValues(horizontal = 10.dp)) {
                    if (deleting) {
                        Icon(Icons.Outlined.Close, null, Modifier.size(16.dp), tint = colors.error)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(term, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

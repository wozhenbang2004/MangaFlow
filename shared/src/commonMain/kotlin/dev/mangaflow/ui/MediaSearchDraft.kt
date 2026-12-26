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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
            MediaSearchTerms("最近搜过", recents, active, onSubmit, clearLabel, onClear)
        }
        if (suggestions.isNotEmpty()) MediaSearchTerms(
            if (term.isEmpty()) discoverLabel else "相关搜索", suggestions, active, onSubmit)
    }
}

@Composable
private fun MediaSearchTerms(
    title: String, terms: List<String>, active: Boolean, onSubmit: (String) -> Unit,
    clearLabel: String = "", onClear: (() -> Unit)? = null,
) {
    val unique = remember(terms) { terms.filter(String::isNotBlank).distinct() }
    if (unique.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(start = 4.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = if (onClear == null) 26.dp else 44.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (onClear != null) MotionIconButton(onClick = onClear, enabled = active,
                modifier = Modifier.size(44.dp), tooltip = clearLabel) {
                Icon(Icons.Outlined.DeleteOutline, clearLabel, Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        LazyRow(Modifier.fillMaxWidth(), userScrollEnabled = active,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(unique, key = { it }) { term ->
                val interaction = remember { MutableInteractionSource() }
                val hovered by interaction.collectIsHoveredAsState()
                val colors = MaterialTheme.colorScheme
                val emphasized = hovered && active
                MotionTextButton(onClick = { onSubmit(term) }, enabled = active, interactionSource = interaction,
                    modifier = Modifier.widthIn(max = 210.dp).heightIn(min = 44.dp), shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.textButtonColors(
                        containerColor = if (emphasized) colors.primary.copy(alpha = .12f) else colors.onSurface.copy(alpha = .045f),
                        contentColor = if (emphasized) colors.primary else colors.onSurface),
                    contentPadding = PaddingValues(horizontal = 10.dp)) {
                    Text(term, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

package dev.mangaflow.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.motion.MotionTextButton
import kotlinx.coroutines.launch

@Composable
internal fun TodayPickControls(
    prefs: PickPreferences, kinds: List<TodayKind>, wide: Boolean, expanded: Boolean, toggle: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val values = prefs.value
    val colors = MaterialTheme.colorScheme
    val problem = prefs.problem
    if (problem != null) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(problem, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall, color = colors.error)
            MotionTextButton(onClick = { scope.launch { prefs.reload() } },
                enabled = !prefs.saving) { Text("重新读取") }
        }
    }
    if (values == null) return
    val enabled = kinds.count(values::enabled)
    val summary = if (enabled == 0) "已暂停" else "${values.focus.label} · $enabled 区"
    SettingsDisclosure("推荐偏好", summary, Icons.Outlined.Tune, expanded, toggle, compact = true) {
        Text("在「我的今天」优先显示", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
        CollectionTabs(PickFocus.entries.map { it.label }, values.focus.ordinal, { choice ->
            scope.launch { prefs.change { it.copy(focus = PickFocus.entries[choice]) } }
        }, enabled = !prefs.saving && enabled > 0)
        Text("关闭某一区后，这里和该区首页都停用该区的个性化推荐。收藏、历史和继续入口会保留。",
            Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        val columns = if (wide) 2 else 1
        for (line in kinds.chunked(columns)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            for (kind in line) key(kind) {
                val icon = when (kind) {
                    TodayKind.MANGA -> Icons.AutoMirrored.Outlined.MenuBook
                    TodayKind.ANIME -> Icons.Outlined.Tv
                    TodayKind.NOVEL -> Icons.AutoMirrored.Outlined.Article
                    TodayKind.GAME -> Icons.Outlined.SportsEsports
                }
                Box(Modifier.weight(1f)) {
                    SettingsToggle(kind.label, values.enabled(kind), icon, enabled = !prefs.saving) { active ->
                        scope.launch {
                            prefs.change { it.copy(disabled = if (active) it.disabled - kind.name else it.disabled + kind.name) }
                        }
                    }
                }
            }
            if (line.size < columns) Spacer(Modifier.weight(1f))
        }
        if (values.disabled.isNotEmpty() || values.focus != PickFocus.BALANCED) {
            MotionTextButton(onClick = {
                scope.launch { prefs.change { it.copy(disabled = emptySet(), focus = PickFocus.BALANCED) } }
            }, enabled = !prefs.saving) { Text("恢复默认偏好") }
        }
    }
}

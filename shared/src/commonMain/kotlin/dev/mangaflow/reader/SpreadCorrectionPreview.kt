package dev.mangaflow.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.mangaflow.data.Page
import dev.mangaflow.storage.ReaderPreferences
import dev.mangaflow.storage.ReadingMode
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton

/** Preview actual pair boundaries without requesting images or moving the live pager. */
@Composable
internal fun SpreadCorrectionPreview(
    pages: List<Page>, groups: List<PageSpread>, current: Int, preferences: ReaderPreferences,
    detected: Set<Int>, manual: Set<Int>, onCommit: (Int, Boolean) -> Unit,
) {
    if (current !in pages.indices) return
    val colors = MaterialTheme.colorScheme
    var selected by remember(pages, current) { mutableIntStateOf(current) }
    val index = selected.coerceIn(pages.indices)
    val group = groups.indexOfReaderPage(index)
    val start = groups.getOrNull((group - 1).coerceAtLeast(0))?.first ?: index
    val page = pages[index]
    val fixed = when {
        index == 0 && preferences.coverAlone -> "封面已独立，关闭下方开关可让第一页参与拼页。"
        index in detected || wideReaderImage(page.width, page.height) -> "这张宽幅原图会完整显示。"
        else -> null
    }
    val rtl = preferences.mode == ReadingMode.RIGHT_TO_LEFT
    val separate = index !in manual
    val proposed = remember(pages, start, index, manual, detected, preferences.coverAlone) {
        spreadWindow(pages, preferences.coverAlone, start, 5) { number ->
            number in detected || if (number == index) separate else number in manual
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        MotionTextButton(onClick = { selected = index - 1 }, enabled = index > 0,
            modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 6.dp)) { Text("上一页") }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Text("第 ${index + 1} 页", style = MaterialTheme.typography.titleMedium)
        }
        MotionTextButton(onClick = { selected = index + 1 }, enabled = index < pages.lastIndex,
            modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 6.dp)) { Text("下一页") }
    }
    if (group >= 0) {
        Text(if (rtl) "当前拼页 · 从右向左" else "当前拼页 · 从左向右",
            style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        PairingStrip(groups.subList((group - 1).coerceAtLeast(0), minOf(groups.size, group + 3)), index, rtl)
    }
    if (fixed != null) {
        Text(fixed, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
    } else {
        Text("调整后", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        PairingStrip(proposed, index, rtl)
        MotionButton(onClick = { onCommit(index, separate) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(if (separate) "第 ${index + 1} 页独立，后续重新配对" else "恢复第 ${index + 1} 页的自动拼接")
        }
    }
}

@Composable
private fun PairingStrip(groups: List<PageSpread>, selected: Int, rtl: Boolean) {
    val colors = MaterialTheme.colorScheme
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val digits = (groups.lastOrNull()?.last?.plus(1) ?: 1).toString().length
        val groupWidth = (48 + 16 * digits).dp * scale
        val count = (maxWidth / groupWidth).toInt().coerceIn(1, 4)
        val focus = groups.indexOfFirst { it.contains(selected) }.coerceAtLeast(0)
        val start = minOf((focus - if (count > 2) 1 else 0).coerceAtLeast(0), (groups.size - count).coerceAtLeast(0))
        val visible = groups.drop(start).take(count)
        val description = visible.joinToString("，") { pair ->
            if (pair.second == null) "第 ${pair.first + 1} 页独立" else "第 ${pair.first + 1}、${pair.last + 1} 页拼接"
        }
        CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description },
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (pair in visible) {
                    Row(Modifier.weight(1f).background(colors.surfaceContainerHigh, RoundedCornerShape(9.dp))
                        .padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        for (page in pair.first..pair.last) {
                            val active = selected == page
                            Box(Modifier.weight(1f).heightIn(min = 42.dp)
                                .background(if (active) colors.primary else colors.surface, RoundedCornerShape(6.dp))
                                .padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                                Text((page + 1).toString(), color = if (active) colors.onPrimary else colors.onSurface,
                                    style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        }
    }
}

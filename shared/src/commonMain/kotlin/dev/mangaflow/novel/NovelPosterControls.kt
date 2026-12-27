package dev.mangaflow.novel

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mangaflow.ui.ActionMenuEntry
import dev.mangaflow.ui.mangaMetricValueStyle
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton

/** Metadata has a single line. The batch command stays at the trailing edge
 * regardless of a title's length or whether the provider supplied a topic. */
@Composable
internal fun NovelPosterHeading(
    reason: String?, topic: String?, page: Int, pages: Int, active: Boolean,
    onTopic: (String) -> Unit, onNext: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val roomy = maxWidth >= 460.dp * scale
        val iconOnly = maxWidth < 212.dp * scale
        val showTopic = topic != null && (reason == null || roomy && !reason.contains(topic, ignoreCase = true))
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (showTopic && topic != null) {
                    MotionTextButton({ onTopic(topic) }, enabled = active,
                        modifier = Modifier.widthIn(max = if (roomy) 175.dp * scale else 166.dp * scale)
                            .semantics { contentDescription = "查看已载入的同类作品，$topic" },
                        contentPadding = PaddingValues(horizontal = 0.dp)) {
                        Text(topic, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.SemiBold)
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.padding(start = 4.dp).size(14.dp))
                    }
                }
                if (reason != null || !showTopic) Text(reason ?: "书源精选", Modifier.weight(1f),
                    color = if (showTopic) colors.onSurfaceVariant else colors.primary,
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (pages > 1) {
                if (roomy) Text("${page + 1} / $pages", color = colors.onSurfaceVariant,
                    style = mangaMetricValueStyle(12.sp, 16.sp), maxLines = 1)
                val next = "换一批，当前第 ${page + 1} 批，共 $pages 批"
                if (iconOnly) MotionIconButton(onNext, Modifier.size(44.dp), enabled = active, tooltip = next) {
                    Icon(Icons.Outlined.Refresh, next, Modifier.size(18.dp))
                } else MotionTextButton(onNext, enabled = active, contentPadding = PaddingValues(horizontal = 4.dp),
                    modifier = Modifier.heightIn(min = 44.dp).semantics { contentDescription = next }) {
                    Icon(Icons.Outlined.Refresh, null, Modifier.size(16.dp))
                    Text("换一批", Modifier.padding(start = 5.dp), maxLines = 1)
                }
            }
        }
    }
}

/** Size the action using the actual text column, including after a font or
 * window change. Keep the common primary target fixed for all books in a batch. */
@Composable
internal fun NovelPosterActions(
    book: NovelBook, point: NovelCheckpoint?, chooseVersion: Boolean, active: Boolean,
    editionAction: ActionMenuEntry?, saveAction: ActionMenuEntry?,
    onOpen: () -> Unit, onChoose: () -> Unit, onResume: (NovelCheckpoint) -> Unit,
    modifier: Modifier = Modifier,
) {
    // A grouped title cannot silently save the representative edition.
    val shortcut = if (chooseVersion) null else editionAction ?: saveAction
    val action = when {
        point == null -> "查看详情"
        chooseVersion -> "选版续读"
        else -> "继续阅读"
    }
    BoxWithConstraints(modifier) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val full = maxWidth >= 84.dp + 64.dp * scale
        val labels = maxWidth >= 230.dp * scale
        val details = point != null && maxWidth >= 310.dp * scale
        val buttonWidth = if (full) 28.dp + 64.dp * scale else 22.dp + 32.dp * scale
        val fitsShortcut = maxWidth >= buttonWidth + 50.dp
        val caption = when {
            full -> action
            point == null -> "详情"
            chooseVersion -> "选版"
            else -> "续读"
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            key(book.key, point?.location, chooseVersion) {
                MotionButton({
                    when {
                        point == null -> onOpen()
                        chooseVersion -> onChoose()
                        else -> onResume(point)
                    }
                }, enabled = active, modifier = Modifier.width(buttonWidth).heightIn(min = 48.dp)
                    .semantics { contentDescription = "$action，${book.title}" },
                    contentPadding = PaddingValues(horizontal = if (full) 12.dp else 8.dp, vertical = 8.dp)) {
                    Text(caption, maxLines = 1)
                }
                if (details) MotionTextButton(onOpen, enabled = active, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text("详情", maxLines = 1)
                }
                if (shortcut != null && fitsShortcut) key(shortcut.label, shortcut.enabled) {
                    val icon = when {
                        editionAction != null -> Icons.Outlined.Layers
                        shortcut.enabled -> Icons.Outlined.BookmarkAdd
                        else -> Icons.Filled.Bookmark
                    }
                    if (!labels) MotionIconButton(shortcut.onClick, Modifier.size(44.dp),
                        enabled = active && shortcut.enabled, tooltip = shortcut.label) {
                        Icon(icon, shortcut.label, Modifier.size(20.dp))
                    } else MotionTextButton(shortcut.onClick, enabled = active && shortcut.enabled,
                        contentPadding = PaddingValues(horizontal = 6.dp),
                        modifier = Modifier.semantics { contentDescription = shortcut.label }) {
                        Icon(icon, null, Modifier.size(17.dp))
                        Text(when {
                            editionAction != null -> "选版本"
                            shortcut.enabled -> "加入书架"
                            else -> "已在书架"
                        }, Modifier.padding(start = 5.dp), maxLines = 1)
                    }
                }
            }
        }
    }
}

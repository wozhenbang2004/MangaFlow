package dev.mangaflow.reader

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.compose.asPainter
import dev.mangaflow.data.Page
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.imagePlatformContext
import dev.mangaflow.ui.motion.motionPress
import kotlinx.coroutines.delay
import dev.mangaflow.storage.ReaderPreferences
import dev.mangaflow.storage.ReadingMode
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton

/** Preview actual pair boundaries without requesting images or moving the live pager. */
@Composable
internal fun SpreadCorrectionPreview(
    pages: List<Page>, groups: List<PageSpread>, current: Int, preferences: ReaderPreferences,
    detected: Set<Int>, manual: Set<Int>, tracker: ReaderPreparationTracker, replaced: Set<Int>,
    onCommit: (Int, Boolean) -> Unit,
) {
    if (current !in pages.indices) return
    val colors = MaterialTheme.colorScheme
    var selected by remember(tracker, current) { mutableIntStateOf(current) }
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
            Text("第 ${index + 1} / ${pages.size} 页", style = MaterialTheme.typography.titleMedium)
        }
        MotionTextButton(onClick = { selected = index + 1 }, enabled = index < pages.lastIndex,
            modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 6.dp)) { Text("下一页") }
    }
    val before = groups.getOrNull(group)
    val after = proposed.firstOrNull { it.contains(index) }
    if (fixed == null && before != null && after != null && before != after) {
        CorrectionArtwork(before, after, index, rtl, tracker, replaced)
    }
    if (group >= 0) {
        Text(if (rtl) "当前拼页 · 从右向左" else "当前拼页 · 从左向右",
            style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        PairingStrip(groups.subList((group - 1).coerceAtLeast(0), minOf(groups.size, group + 3)), index, rtl) {
            selected = it
        }
    }
    if (fixed != null) {
        Text(fixed, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
    } else {
        Text("调整后", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        PairingStrip(proposed, index, rtl) { selected = it }
        key(tracker, index, separate) {
            MotionButton(onClick = { onCommit(index, separate) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(if (separate) "第 ${index + 1} 页独立，后续重新配对" else "恢复第 ${index + 1} 页的自动拼接")
            }
        }
    }
}

/** Read at most three original previews. Never start a decode or display half
 * an unavailable pair. Both sides keep their footprint when the cache is empty. */
@Composable
private fun CorrectionArtwork(
    before: PageSpread, after: PageSpread, page: Int, rtl: Boolean,
    tracker: ReaderPreparationTracker, replaced: Set<Int>,
) {
    val required = remember(before, after) { (before.first..before.last).toSet() + (after.first..after.last) }
    val context = LocalMangaContext.current
    val blocked = required.any { it in replaced }
    val artwork = key(tracker, context, required, blocked) {
        var settled by remember { mutableStateOf(false) }
        if (!blocked) LaunchedEffect(Unit) { delay(125L); settled = true }
        if (!settled) null else remember {
            val platform = imagePlatformContext(context)
            val cache = SingletonImageLoader.get(platform).memoryCache ?: return@remember null
            val painters = mutableMapOf<Int, Painter>()
            for (index in required) {
                val id = tracker.decodedPreview(index) ?: return@remember null
                val image = cache[id]?.image ?: return@remember null
                painters[index] = image.asPainter(platform)
            }
            painters
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CorrectionFrame("当前", before, page, rtl, artwork, Modifier.weight(1f))
        CorrectionFrame("调整后", after, page, rtl, artwork, Modifier.weight(1f))
    }
}

@Composable
private fun CorrectionFrame(
    label: String, spread: PageSpread, page: Int, rtl: Boolean,
    artwork: Map<Int, Painter>?, modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val range = if (spread.second == null) "第 ${spread.first + 1} 页"
        else "第 ${spread.first + 1}–${spread.last + 1} 页"
    Column(modifier.clip(RoundedCornerShape(10.dp)).background(colors.surfaceContainerHigh)
        .padding(6.dp).semantics { contentDescription = "$label，$range" },
        horizontalAlignment = Alignment.CenterHorizontally) {
        CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth().height(114.dp), horizontalArrangement = Arrangement.Center) {
                for (index in spread.first..spread.last) {
                    val painter = artwork?.get(index)
                    if (painter == null) Box(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 1.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (page == index) colors.primaryContainer else colors.surface),
                        contentAlignment = Alignment.Center) {
                        Text((index + 1).toString(), style = MaterialTheme.typography.titleLarge,
                            color = if (page == index) colors.onPrimaryContainer else colors.onSurfaceVariant)
                    } else {
                        val align = when {
                            spread.second == null -> Alignment.Center
                            index == spread.first -> Alignment.CenterEnd
                            else -> Alignment.CenterStart
                        }
                        Image(painter, contentDescription = null, modifier = Modifier.weight(1f).fillMaxHeight(),
                            alignment = align, contentScale = ContentScale.Fit)
                    }
                }
            }
        }
        Text("$label · $range", Modifier.padding(top = 5.dp), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun PairingStrip(groups: List<PageSpread>, current: Int, rtl: Boolean, onChoose: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val digits = (groups.lastOrNull()?.last?.plus(1) ?: 1).toString().length
        val groupWidth = maxOf(110.dp, (48 + 16 * digits).dp * scale)
        val count = (maxWidth / groupWidth).toInt().coerceIn(1, 4)
        val focus = groups.indexOfFirst { it.contains(current) }.coerceAtLeast(0)
        val start = minOf((focus - if (count > 2) 1 else 0).coerceAtLeast(0), (groups.size - count).coerceAtLeast(0))
        val visible = groups.drop(start).take(count)
        CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (pair in visible) {
                    Row(Modifier.weight(1f).background(colors.surfaceContainerHigh, RoundedCornerShape(9.dp))
                        .padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        for (page in pair.first..pair.last) {
                            key(page) {
                                val active = current == page
                                val interaction = remember { MutableInteractionSource() }
                                val description = if (pair.second == null) "第 ${page + 1} 页独立"
                                    else "第 ${page + 1} 页，与第 ${(if (page == pair.first) pair.last else pair.first) + 1} 页拼接"
                                Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(6.dp))
                                    .background(if (active) colors.primary else colors.surface)
                                    .semantics { contentDescription = description; selected = active }
                                    .clickable(interactionSource = interaction, indication = null, role = Role.Button,
                                        onClickLabel = "查看此页的校正预览", onClick = { onChoose(page) })
                                    .motionPress(interaction)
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
}

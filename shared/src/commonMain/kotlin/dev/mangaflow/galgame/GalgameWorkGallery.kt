package dev.mangaflow.galgame

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.imagePlatformContext
import dev.mangaflow.platform.openPlatformUrl
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionDialog
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalProfileGallery(
    game: GalOnlineGame,
    canUse: Boolean,
    onUse: (GalWorkImage) -> Unit,
) {
    val compact = LocalGalCompactDetail.current
    val context = LocalMangaContext.current
    val images = remember(game.stageId, game.profile.images, game.artwork, game.cover, game.info.screenshots) {
        buildList {
            addAll(game.profile.images)
            game.artwork?.let { add(GalWorkImage(it, GalWorkImageKind.ARTWORK, source = game.source.title)) }
            game.cover?.let { add(GalWorkImage(it, GalWorkImageKind.COVER, source = game.source.title)) }
            game.info.screenshots.forEach { add(GalWorkImage(it, GalWorkImageKind.SCREENSHOT, source = game.source.title)) }
        }.mapNotNull { image -> galPublicWorkUrl(image.url)?.let { image.copy(url = it) } }
            .distinctBy { it.kind to it.url }
    }
    var preview by remember(game.stageId) { mutableStateOf<GalWorkImage?>(null) }
    if (images.isEmpty()) {
        Text("当前来源暂无可以显示的原画或截图。", color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val byKind = images.groupBy(GalWorkImage::kind)
    for (kind in GalWorkImageKind.entries) {
        val group = byKind[kind] ?: continue
        Text(kind.title, style = MaterialTheme.typography.titleMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 9.dp)) {
            items(group, key = GalWorkImage::url) { image ->
                val portrait = kind == GalWorkImageKind.COVER
                val width = if (compact) { if (portrait) 78.dp else 154.dp }
                    else if (portrait) 110.dp else 228.dp
                val height = if (compact) { if (portrait) 104.dp else 86.dp }
                    else if (portrait) 149.dp else 128.dp
                Column(Modifier.width(width)) {
                    AsyncImage(model = galGalleryImageRequest(image), contentDescription = image.label ?: kind.title,
                        contentScale = if (compact && portrait) ContentScale.Fit else ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().height(height)
                            .clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
                            .clickable(role = Role.Button, onClickLabel = "查看原图") { preview = image })
                    val caption = listOfNotNull(image.label, image.source).distinct().joinToString(" · ")
                    if (caption.isNotEmpty()) Text(caption, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    preview?.let { image ->
        val index = images.indexOf(image)
        if (index < 0) return@let
        fun step(direction: Int) { images.getOrNull(index + direction)?.let { preview = it } }
        MotionDialog(visible = true, onDismissRequest = { preview = null }, maximumWidth = 1160.dp,
            properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxWidth().padding(if (compact) 6.dp else 10.dp), shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow) {
                BoxWithConstraints(Modifier.fillMaxWidth().padding(if (compact) 6.dp else 10.dp)) {
                    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                    val previewHeight = if (compact) (maxHeight - 102.dp * fontScale).coerceIn(50.dp, 300.dp)
                        else (maxHeight * .68f).coerceIn(112.dp, 660.dp)
                    Column(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(image.label ?: image.kind.title, style = MaterialTheme.typography.titleMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            MotionIconButton(onClick = { preview = null }, tooltip = "关闭原图") {
                                Icon(Icons.Outlined.Close, contentDescription = "关闭原图")
                            }
                        }
                        Box(Modifier.fillMaxWidth().height(previewHeight), contentAlignment = Alignment.Center) {
                            AsyncImage(model = galGalleryImageRequest(image), contentDescription = image.label ?: image.kind.title,
                                modifier = Modifier.fillMaxWidth().height(previewHeight),
                                contentScale = ContentScale.Fit)
                        }
                        @Composable
                        fun PreviewActions() {
                            MotionTextButton(onClick = { step(-1) }, enabled = index > 0) { Text("上一张") }
                            MotionTextButton(onClick = { step(1) }, enabled = index < images.lastIndex) { Text("下一张") }
                            MotionTextButton(onClick = { openPlatformUrl(context, image.url) }) { Text("打开原图") }
                            if (image.referer == null && image.kind != GalWorkImageKind.GALLERY) MotionButton(onClick = { onUse(image) }, enabled = canUse) {
                                Text(if (image.kind == GalWorkImageKind.COVER) "设为库封面" else "设为库横版图")
                            }
                        }
                        if (compact) {
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                verticalAlignment = Alignment.CenterVertically) { PreviewActions() }
                        } else FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) { PreviewActions() }
                    }
                }
            }
        }
    }
}

@Composable
private fun galGalleryImageRequest(image: GalWorkImage): Any {
    val context = LocalMangaContext.current
    return remember(context, image.url, image.referer) {
        val referer = image.referer?.let(::gal2DFanWorkPage)
        if (referer == null) image.url else ImageRequest.Builder(imagePlatformContext(context)).data(image.url)
            .httpHeaders(NetworkHeaders.Builder().apply { set("Referer", referer) }.build()).build()
    }
}

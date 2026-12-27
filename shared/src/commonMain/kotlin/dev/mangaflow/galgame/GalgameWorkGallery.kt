package dev.mangaflow.galgame

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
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
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionDialog
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.motionPress

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalProfileGallery(
    game: GalOnlineGame,
    canUse: Boolean,
    onUse: (GalWorkImage) -> Unit,
) {
    val compact = LocalGalCompactDetail.current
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
                val interaction = remember { MutableInteractionSource() }
                Column(Modifier.width(width)) {
                    AsyncImage(model = galGalleryImageRequest(image), contentDescription = image.label ?: kind.title,
                        contentScale = if (compact && portrait) ContentScale.Fit else ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().height(height)
                            .clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
                            .clickable(interaction, indication = null, role = Role.Button, onClickLabel = "查看原图") { preview = image }
                            .motionPress(interaction, pressedScale = .98f))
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
        fun step(direction: Int) {
            if (preview == image) images.getOrNull(index + direction)?.let { preview = it }
        }
        MotionDialog(visible = true, onDismissRequest = { preview = null }, maximumWidth = 1160.dp,
            properties = DialogProperties(usePlatformDefaultWidth = false)) {
            GalPanelSurface(compact, gallery = true) {
                BoxWithConstraints(Modifier.fillMaxWidth().padding(if (compact) 6.dp else 10.dp).onPreviewKeyEvent { event ->
                    if (images.size < 2 || event.isAltPressed || event.isCtrlPressed || event.isMetaPressed || event.isShiftPressed ||
                        event.key != Key.DirectionLeft && event.key != Key.DirectionRight) false
                    else {
                        if (event.type == KeyEventType.KeyDown) step(if (event.key == Key.DirectionLeft) -1 else 1)
                        true
                    }
                }) {
                    val sideControls = maxWidth >= 440.dp && maxWidth >= maxHeight * 1.25f
                    @Composable
                    fun Header() {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(image.label ?: image.kind.title, style = MaterialTheme.typography.titleMedium,
                                maxLines = if (sideControls) 2 else 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (images.size > 1) {
                                Text("${index + 1} / ${images.size}", Modifier.padding(horizontal = 6.dp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                            }
                            GalPanelClose(onDismiss = { preview = null }, label = "关闭原图")
                        }
                    }
                    @Composable
                    fun PreviewImage(modifier: Modifier) {
                        Box(modifier, contentAlignment = Alignment.Center) {
                            AsyncImage(model = galGalleryImageRequest(image), contentDescription = image.label ?: image.kind.title,
                                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                        }
                    }
                    @Composable
                    fun PreviewActions() {
                        if (images.size > 1) Row {
                            MotionIconButton(onClick = { step(-1) }, enabled = index > 0, tooltip = "上一张") {
                                Icon(Icons.Outlined.ChevronLeft, "上一张")
                            }
                            MotionIconButton(onClick = { step(1) }, enabled = index < images.lastIndex, tooltip = "下一张") {
                                Icon(Icons.Outlined.ChevronRight, "下一张")
                            }
                        }
                        if (image.referer == null && image.kind != GalWorkImageKind.GALLERY) {
                            MotionButton(onClick = { if (preview == image && canUse) onUse(image) }, enabled = canUse) {
                                Text(if (image.kind == GalWorkImageKind.COVER) "设为库封面" else "设为库横版图")
                            }
                        }
                    }
                    if (sideControls) {
                        val controlsWidth = (maxWidth * .30f).coerceIn(140.dp, 220.dp)
                        Row(Modifier.fillMaxWidth().height(maxHeight.coerceAtMost(680.dp)),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PreviewImage(Modifier.weight(1f).fillMaxHeight())
                            Column(Modifier.width(controlsWidth).fillMaxHeight()) {
                                Header()
                                GalPanelColumn(Modifier.weight(1f).fillMaxWidth(), rememberScrollState(), 3.dp) { PreviewActions() }
                            }
                        }
                    } else {
                        Column(Modifier.fillMaxWidth().height(maxHeight.coerceAtMost(740.dp))) {
                            Header()
                            PreviewImage(Modifier.weight(1f).fillMaxWidth())
                            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly,
                                itemVerticalAlignment = Alignment.CenterVertically) { PreviewActions() }
                        }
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

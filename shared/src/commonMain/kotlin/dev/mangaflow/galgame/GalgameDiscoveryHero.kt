package dev.mangaflow.galgame

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.DiscoveryFrame
import dev.mangaflow.ui.FeaturedCoverColors
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The home poster and keyboard actions share the same visible order. Keep only
 * provider keys within the current source selection, never a card or a decoded image. */
internal class GalDiscoveryDeck {
    private var origins = emptyList<String>()
    var visible = emptyList<String>()
        private set
    var hasPoster by mutableStateOf(false)
        private set
    val first get() = origins.firstOrNull()

    fun arrange(
        games: List<GalGame>, current: GalGame, cards: GalCatalogCards?,
        capacity: Int, atStart: Boolean,
    ): List<GalGame> {
        if (capacity <= 0 || cards == null || !current.hasDiscoveryArt) return emptyList()
        // A late source can merge a card under a different group id. Resolve the
        // original provider keys against the latest authorised groups only.
        val retained = if (origins.isEmpty()) emptyList() else {
            val bySource = buildMap<String, GalGame> {
                for (game in games) {
                    for (source in cards.byId[game.id]?.group?.origins.orEmpty()) {
                        if (source.stageId in origins && game.hasDiscoveryArt) put(source.stageId, game)
                    }
                    if (size == origins.size) break
                }
            }
            origins.mapNotNull(bySource::get).distinctBy(GalGame::id)
        }
        if (!atStart && (visible.isEmpty() || retained.none { it.id == current.id })) return emptyList()
        val chosen = retained.take(capacity).toMutableList()
        if (chosen.none { it.id == current.id }) {
            if (chosen.size == capacity) chosen.removeAt(chosen.lastIndex)
            chosen.add(current)
        }
        // Never promote a card out of the directory while the reader is in it.
        if (atStart) for (game in games) {
            if (chosen.size >= capacity) break
            if (game.hasDiscoveryArt && chosen.none { it.id == game.id }) chosen.add(game)
        }
        return chosen
    }

    fun presented(games: List<GalGame>, cards: GalCatalogCards?) {
        hasPoster = games.isNotEmpty()
        if (games.size == visible.size && games.indices.all { i ->
                val game = games[i]
                game.id == visible[i] && cards?.byId?.get(game.id)?.group?.origins?.any {
                    it.stageId == origins.getOrNull(i)
                } == true
            }) return
        visible = games.map(GalGame::id)
        if (games.isNotEmpty()) origins = games.mapNotNull { game ->
            cards?.byId?.get(game.id)?.group?.let { group ->
                group.origins.firstOrNull { it.stageId in origins }?.stageId ?: group.main.stageId
            }
        }
    }
}

/** Owned by the visible feature, never entered in a shared URL/filename cache. */
internal class GalDiscoveryTone {
    var color by mutableStateOf<Color?>(null)
        private set
    private var sampled: String? = null

    @Composable
    fun Sample(art: GalPreviewArt?) {
        val source = art?.source ?: return
        val decoded = art.detailImage ?: return
        LaunchedEffect(this, source, decoded) {
            if (sampled == source) return@LaunchedEffect
            color = withContext(Dispatchers.Default) { FeaturedCoverColors.sample(decoded) }
            sampled = source
        }
    }
}

/** Keep the title and primary action anchored independently. On phones the controls can
 * occupy the foot of the image without forcing the title to run over the characters. */
@Composable
internal fun GalDiscoveryHero(
    game: GalGame, images: GalCoverImages?, frame: DiscoveryFrame, height: Dp, modifier: Modifier,
    art: @Composable (Modifier, GalDiscoveryTone?) -> Unit,
    caption: @Composable (Modifier, Dp) -> Unit,
) {
    val access = LocalPlatformAccessibilityPreferences.current
    val colorAllowed = !access.increaseContrast && !access.reduceTransparency
    val tone = if (colorAllowed && LocalGalFeatureVisible.current)
        remember(game.id, game.onlineSource, game.onlinePage, images) { GalDiscoveryTone() } else null
    val night = if (access.increaseContrast) Color(0xFF10141C) else Color(0xFF19212D)
    val target = tone?.color?.let { lerp(night, it, .23f) } ?: night
    val paper = animateColorAsState(target,
        if (tone != null && LocalMotionEnabled.current && !access.touchExploration)
            tween(MangaMotion.Content, easing = MangaMotion.EnterEasing) else snap(), label = "gal-discovery-tone")
    val edge = if (frame.compact) 14.dp else 20.dp
    BoxWithConstraints(modifier.clip(RoundedCornerShape(if (frame.compact) 15.dp else 20.dp)).drawWithCache {
        val wash = paper.value
        val stops = if (layoutDirection == LayoutDirection.Ltr) listOf(night, wash, wash) else listOf(wash, wash, night)
        val field = Brush.horizontalGradient(stops)
        onDrawBehind { drawRect(field) }
    }) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val body = (maxWidth - edge * 2).coerceAtLeast(1.dp)
        val stacked = game.hasDiscoveryArt && body < 126.dp + 128.dp * scale
        val title = if (stacked || !game.hasDiscoveryArt) body
            else maxOf(body * (if (frame.compact) .52f else .44f), 144.dp * scale).coerceAtMost(body * .62f)
        val span = title < 184.dp + 64.dp * scale
        if (stacked) {
            Column(Modifier.fillMaxWidth()) {
                art(Modifier.fillMaxWidth().height(frame.jacketHeight.coerceIn(106.dp, 164.dp)), tone)
                caption(Modifier.fillMaxWidth().padding(horizontal = edge, vertical = 12.dp), title)
            }
        } else {
            val inset = if (frame.compact) 14.dp else 24.dp
            val minHeight = (height - inset * 2).coerceAtLeast(0.dp)
            // A release with only a landscape scene can use the whole phone canvas.
            // Jacket and title positions do not move when the image finishes decoding.
            val panoramic = span && game.cover.isNullOrBlank() && !game.artwork.isNullOrBlank()
            val bleed = if (panoramic) title + edge else (maxWidth * .06f).coerceIn(12.dp, 42.dp)
            val imageWidth = if (panoramic) maxWidth else maxWidth - title - edge + bleed
            Box(Modifier.fillMaxWidth()) {
                if (game.hasDiscoveryArt) Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
                    art(Modifier.width(imageWidth).fillMaxHeight().drawWithCache {
                        val rtl = layoutDirection == LayoutDirection.Rtl
                        val color = paper.value
                        val clear = color.copy(alpha = 0f)
                        val fade = (bleed.toPx() * if (panoramic) 1.44f else 2.4f).coerceAtLeast(1f)
                        // Keep the darkest part of the fade behind the final title glyph.
                        val end = if (panoramic) .70f else .44f
                        val guard = if (colorAllowed) color.copy(alpha = .91f) else color
                        val seam = if (rtl) Brush.horizontalGradient(
                            0f to clear, (1f - end) to guard, 1f to color,
                            startX = size.width - fade, endX = size.width,
                        ) else Brush.horizontalGradient(
                            0f to color, end to guard, 1f to clear, endX = fade,
                        )
                        val footer = if (span) Brush.verticalGradient(
                            listOf(clear, color.copy(alpha = .96f), color),
                            startY = (size.height - 116.dp.toPx()).coerceAtLeast(0f),
                            endY = size.height.coerceAtLeast(1f),
                        ) else null
                        onDrawWithContent {
                            drawContent()
                            drawRect(seam)
                            if (footer != null) drawRect(footer)
                        }
                    }, tone)
                }
                caption(Modifier.padding(horizontal = edge, vertical = inset)
                    .width(if (span) body else title).heightIn(min = minHeight), title)
            }
        }
    }
}

package dev.mangaflow.galgame

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress

private const val PICKS_PER_PAGE = 4

@Composable
internal fun GalShelfJacket(game: GalGame, modifier: Modifier, wide: Boolean = false, miniature: Boolean = true) {
    val art = remember(game.cover, game.artwork, wide) {
        GalCoverState(GalCoverImages(game.cover, game.artwork), wide = wide)
    }
    Box(modifier.clip(RoundedCornerShape(if (miniature) 6.dp else 12.dp))) {
        GalCoverPicture(art, game.title, Modifier.fillMaxSize(), miniature = miniature, cacheOnly = true)
    }
}

@Composable
internal fun GalPickDeck(
    items: List<GalGame>, running: Set<String>, hidden: Set<String>, authorized: Boolean,
    catalog: List<GalCatalogGroup>, enabled: Boolean, onOpen: (GalPick) -> Unit,
) {
    var results by remember(items, running, hidden, authorized, catalog) { mutableStateOf<List<GalPick>?>(null) }
    LaunchedEffect(items, running, hidden, authorized, catalog) {
        results = gamePicks(items, running, hidden, authorized, catalog)
    }
    val picks = results
    if (picks.isNullOrEmpty()) {
        Text(if (picks == null) "正在整理游戏库…" else if (items.isEmpty()) "游戏库还是空的。添加游戏或标记想玩后，可在这里挑选下一部。"
            else "暂无合适的待玩作品。可在作品详情标记「想玩」，或为喜欢的游戏添加标签。",
            style = MaterialTheme.typography.bodyMedium)
        return
    }
    val colors = MaterialTheme.colorScheme
    var position by remember(picks) { mutableIntStateOf(0) }
    val page = position / PICKS_PER_PAGE
    val pages = (picks.size + PICKS_PER_PAGE - 1) / PICKS_PER_PAGE
    val selected = picks[position]
    val reveal = remember { BringIntoViewRequester() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var previewed by remember(picks) { mutableStateOf(false) }
    LaunchedEffect(position, previewed) {
        if (previewed) {
            withFrameNanos { }
            reveal.bringIntoView()
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth().bringIntoViewRequester(reveal), verticalAlignment = Alignment.CenterVertically) {
            val caption = if (picks.any { it.group != null }) "游戏库与已加载目录" else "游戏库里的待玩作品"
            Text(caption, Modifier.weight(1f), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (pages > 1) MotionTextButton(onClick = { position = (page + 1) % pages * PICKS_PER_PAGE },
                enabled = enabled, contentPadding = PaddingValues(horizontal = 6.dp)) {
                Icon(Icons.Outlined.Refresh, null, Modifier.size(17.dp))
                Spacer(Modifier.width(5.dp))
                Text("换一批  ${page + 1}/$pages", maxLines = 1)
            }
        }
        val selection = Modifier.semantics { stateDescription = "第 ${position + 1} 部，共 ${picks.size} 部" }
            .onPreviewKeyEvent { event ->
                if (!enabled || event.isAltPressed || event.isShiftPressed || event.isCtrlPressed || event.isMetaPressed)
                    return@onPreviewKeyEvent false
                val next = when (event.key) {
                    Key.DirectionLeft -> position + if (rtl) 1 else -1
                    Key.DirectionRight -> position + if (rtl) -1 else 1
                    Key.MoveHome -> 0
                    Key.MoveEnd -> picks.lastIndex
                    else -> return@onPreviewKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) position = next.coerceIn(picks.indices)
                true
            }
        GalPickPoster(selected, enabled, selection) {
            if (picks.getOrNull(position) === selected) onOpen(selected)
        }
        for (index in page * PICKS_PER_PAGE until minOf((page + 1) * PICKS_PER_PAGE, picks.size)) {
            if (index == position) continue
            val pick = picks[index]
            key(index, pick.game.id) {
                MotionTextButton(onClick = { previewed = true; position = index }, enabled = enabled, modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)) {
                    GalShelfJacket(pick.game, Modifier.size(width = 38.dp, height = 50.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(pick.game.title, color = colors.onSurface, style = MaterialTheme.typography.titleSmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val provider = pick.group?.main?.source?.title ?: "库内"
                        Text("$provider · ${pick.reason}", color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Text("预览", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

/** The poster opens details only. Even a locally configured entry has to be chosen there. */
@Composable
private fun GalPickPoster(pick: GalPick, enabled: Boolean, modifier: Modifier, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    var focused by remember { mutableStateOf(false) }
    val game = pick.game
    val shape = RoundedCornerShape(16.dp)
    val action = if (pick.group == null) "查看本机记录" else "查看${pick.group.main.source.title}作品页"
    BoxWithConstraints(modifier.fillMaxWidth().clip(shape)
        .background(Brush.horizontalGradient(listOf(colors.primaryContainer.copy(alpha = .56f), colors.surfaceVariant)))
        .then(if (focused) Modifier.border(2.dp, colors.primary, shape) else Modifier)
        .onFocusChanged { focused = it.isFocused }
        .clickable(interactionSource = interaction, indication = null, enabled = enabled,
            role = Role.Button, onClickLabel = action, onClick = onOpen)
        .motionPress(interaction, enabled = enabled, pressedScale = .99f)
        .padding(12.dp)) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val wide = !game.artwork.isNullOrBlank()
        val stacked = maxWidth < (if (wide) 380.dp else 260.dp) * scale
        val jacket = if (stacked && wide) Modifier.fillMaxWidth().height((maxWidth * .5f).coerceIn(88.dp, 158.dp))
            else if (wide) Modifier.width(maxWidth * .46f).height(154.dp)
            else Modifier.size(width = 96.dp, height = 140.dp)
        @Composable fun Description(frame: Modifier) {
            Column(frame, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(pick.group?.main?.source?.title ?: galLibraryLocationLabel(game),
                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(game.title, color = colors.onSurface, fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(pick.reason, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(action, Modifier.weight(1f, fill = false), color = colors.primary,
                        style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(18.dp), tint = colors.primary)
                }
            }
        }
        if (stacked) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            GalShelfJacket(game, jacket.align(Alignment.CenterHorizontally), wide, miniature = false)
            Description(Modifier.fillMaxWidth())
        } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            GalShelfJacket(game, jacket, wide, miniature = false)
            Description(Modifier.weight(1f))
        }
    }
}

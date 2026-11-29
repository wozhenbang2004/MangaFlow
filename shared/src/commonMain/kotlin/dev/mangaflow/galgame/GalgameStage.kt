package dev.mangaflow.galgame

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import dev.mangaflow.ui.motion.BackHandler
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.screenFitContentInsets
import coil3.compose.AsyncImage
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.motionPress
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

private val GalNight = Color(0xFF11151D)
private val GalInk = Color(0xFFF9F6EE)
private val GalMuted = Color(0xFFCFCCD0)
private val GalAccent = Color(0xFFF2DEBF)
private val GalOnAccent = Color(0xFF302218)
private val GalPanel = Color(0xE921252D)

private val GalViews = GalView.entries
private val GalViewLabels = listOf("舞台", "游戏库", "最近", "收藏")

/**
 * Artwork and cover-strip hierarchy references Gal Launcher Cinema (MIT, 21dfa549).
 * https://github.com/KamiNeko-pre/gal-launcher/blob/21dfa5497d622b4d2aa5416a8952319c1e1bd73f/src/layouts/CinemaLayout.tsx
 * The stage uses MangaFlow's artwork pipeline and existing Ovio tabs and motion controls.
 */
@Composable
internal fun GalgameStage(
    games: List<GalGame>,
    selected: GalGame?,
    view: GalView,
    query: String,
    busy: Boolean,
    onNavigate: () -> Unit,
    onView: (GalView) -> Unit,
    onQuery: (String) -> Unit,
    onImport: () -> Unit,
    onSelect: (String) -> Unit,
    onPlay: (GalGame) -> Unit,
    onDetails: (GalGame) -> Unit,
    onToggleFavorite: (GalGame) -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = true,
    searchRequest: Int = 0,
    loadingLibrary: Boolean = false,
) {
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var handledSearch by rememberSaveable { mutableStateOf(0) }
    LaunchedEffect(active, searchRequest) {
        if (active && searchRequest != 0 && searchRequest != handledSearch) {
            handledSearch = searchRequest
            searchOpen = true
        }
    }
    val showSearch = searchOpen || query.isNotEmpty()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val closeSearch = {
        searchOpen = false
        onQuery("")
        keyboard?.hide()
        focusManager.clearFocus()
    }
    BackHandler(enabled = active && showSearch, onBack = closeSearch)

    BoxWithConstraints(modifier.fillMaxSize().background(GalNight).motionInputGate(active)) {
        val wideStage = maxWidth >= 660.dp || maxWidth > maxHeight * 1.18f
        val short = maxHeight < 430.dp
        val wideHeader = maxWidth >= 730.dp || short && maxWidth >= 610.dp
        val side = when {
            maxWidth >= 1100.dp -> 46.dp
            maxWidth >= 680.dp -> 28.dp
            else -> 16.dp
        }
        val current = selected?.takeIf { game -> games.any { it.id == game.id } } ?: games.firstOrNull()
        val stageWithGame = view == GalView.STAGE && current != null
        val cardHeight = when {
            short -> (maxHeight * .30f).coerceIn(80.dp, 126.dp)
            wideStage -> (maxHeight * .24f).coerceIn(126.dp, 224.dp)
            else -> (maxWidth * .38f).coerceIn(118.dp, 170.dp)
        }
        val artHeight = if (wideStage) maxHeight else (maxHeight - cardHeight * .45f).coerceAtLeast(0.dp)

        if (stageWithGame) {
            GalStageBackdrop(current, wideStage, Modifier.fillMaxWidth().height(artHeight))
        }

        Column(Modifier.fillMaxSize().windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Vertical))) {
            GalStageHeader(
                view, query, showSearch, wideHeader, busy, side, active, handledSearch,
                onNavigate, onView, onQuery, onImport,
                onOpenSearch = { searchOpen = true },
                onCloseSearch = closeSearch,
            )

            when {
                current == null -> GalStageEmpty(view, query, busy, loadingLibrary, onImport, { onQuery("") }, { onView(GalView.LIBRARY) },
                    Modifier.weight(1f).fillMaxWidth().padding(horizontal = side))
                view != GalView.STAGE -> GalGameGrid(
                    games, current.id, side, onSelect, onDetails, Modifier.weight(1f).fillMaxWidth(),
                )
                else -> {
                    Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = side),
                        contentAlignment = Alignment.BottomStart) {
                        GalStageTitle(
                            current, wideStage, short, busy,
                            onPlay = { onPlay(current) },
                            onDetails = { onDetails(current) },
                            onToggleFavorite = { onToggleFavorite(current) },
                            modifier = Modifier.fillMaxWidth().padding(bottom = if (short) 8.dp else 18.dp),
                        )
                    }
                    GalCoverShelf(
                        games, current.id, cardHeight, side, short, busy, onSelect, onPlay,
                        Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun GalStageHeader(
    view: GalView,
    query: String,
    showSearch: Boolean,
    wide: Boolean,
    busy: Boolean,
    side: Dp,
    active: Boolean,
    searchRequest: Int,
    onNavigate: () -> Unit,
    onView: (GalView) -> Unit,
    onQuery: (String) -> Unit,
    onImport: () -> Unit,
    onOpenSearch: () -> Unit,
    onCloseSearch: () -> Unit,
) {
    val searchFocus = remember { FocusRequester() }

    @Composable
    fun Tabs(modifier: Modifier = Modifier) {
        MotionTabs(
            selected = view.ordinal,
            labels = GalViewLabels,
            onSelect = { index -> onView(GalViews[index]) },
            modifier = modifier,
            foreground = GalInk,
            muted = GalMuted,
            track = GalPanel.copy(alpha = .80f),
            indicator = GalInk.copy(alpha = .16f),
            controlHeight = 42.dp,
        )
    }

    Column(Modifier.fillMaxWidth().padding(start = side, end = side, top = 8.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            GalStageIcon("打开导航", onNavigate) { Icon(Icons.Outlined.Menu, "打开导航", tint = GalInk) }
            if (!showSearch || wide) {
                Text("Galgame", color = GalInk, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold, maxLines = 1)
            }
            if (wide) {
                if (showSearch) Spacer(Modifier.weight(1f))
                else Tabs(Modifier.weight(1f).padding(horizontal = 8.dp))
            } else if (!showSearch) {
                Spacer(Modifier.weight(1f))
            }
            if (showSearch) {
                BasicTextField(
                    value = query,
                    onValueChange = { onQuery(it.take(200)) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = GalInk),
                    cursorBrush = SolidColor(GalAccent),
                    modifier = (if (wide) Modifier.width(210.dp) else Modifier.weight(1f))
                        .focusRequester(searchFocus),
                    decorationBox = { textInput ->
                        Box(Modifier.fillMaxWidth().heightIn(min = 42.dp).clip(RoundedCornerShape(14.dp))
                            .background(GalPanel).padding(horizontal = 12.dp, vertical = 8.dp),
                            contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) Text("搜索游戏", color = GalMuted,
                                style = MaterialTheme.typography.bodyMedium)
                            textInput()
                        }
                    },
                )
                GalStageIcon("关闭搜索", onCloseSearch) { Icon(Icons.Outlined.Close, "关闭搜索", tint = GalInk) }
            } else {
                GalStageIcon("搜索游戏", onOpenSearch) { Icon(Icons.Outlined.Search, "搜索游戏", tint = GalInk) }
            }
            GalStageIcon("添加游戏", onImport, enabled = !busy) {
                Icon(Icons.Outlined.Add, "添加游戏", tint = GalInk)
            }
        }
        if (!wide || showSearch) Tabs()
    }
    LaunchedEffect(showSearch, active, searchRequest) {
        if (showSearch && active) searchFocus.requestFocus()
    }
}

@Composable
private fun GalStageIcon(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    MotionIconButton(onClick = onClick, enabled = enabled, tooltip = label,
        modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(GalPanel), content = content)
}

private data class GalStageArt(val artwork: String?, val cover: String?)

@Composable
private fun GalStageBackdrop(game: GalGame?, wide: Boolean, modifier: Modifier) {
    val motion = LocalMotionEnabled.current
    val highContrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val art = GalStageArt(game?.artwork?.takeUnless { it.isBlank() }, game?.cover?.takeUnless { it.isBlank() })
    Box(modifier.clip(RectangleShape)) {
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF344452), GalNight))))
        Crossfade(
            targetState = art,
            modifier = Modifier.fillMaxSize(),
            animationSpec = if (motion) tween(MangaMotion.Enter, easing = MangaMotion.EnterEasing) else snap(),
            label = "gal-stage-art",
        ) { source ->
            var artworkFailed by remember(source) { mutableStateOf(false) }
            val useArtwork = source.artwork != null && !artworkFailed
            val image = if (useArtwork) source.artwork else source.cover
            if (image != null) {
                AsyncImage(model = image, contentDescription = null, contentScale = ContentScale.Crop,
                    onError = { if (useArtwork) artworkFailed = true },
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        alpha = if (useArtwork) 1f else if (wide) .58f else .84f
                    })
            }
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0.00f to GalNight.copy(alpha = if (highContrast) .95f else .78f),
            .26f to GalNight.copy(alpha = .10f),
            .43f to Color.Transparent,
            .68f to GalNight.copy(alpha = if (highContrast) .82f else .52f),
            .92f to GalNight,
        )))
        if (wide) Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
            0f to GalNight.copy(alpha = if (highContrast) .80f else .57f),
            .54f to Color.Transparent,
        )))
    }
}

@Composable
private fun GalStageTitle(
    game: GalGame,
    wide: Boolean,
    short: Boolean,
    busy: Boolean,
    onPlay: () -> Unit,
    onDetails: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier,
) {
    @Composable
    fun Title(modifier: Modifier = Modifier) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(if (short) 2.dp else 5.dp)) {
            val style = when {
                short -> MaterialTheme.typography.headlineMedium
                wide -> MaterialTheme.typography.displayMedium
                else -> MaterialTheme.typography.headlineLarge
            }
            Text(game.title, color = GalInk, style = style, fontWeight = FontWeight.Bold,
                maxLines = if (short) 1 else 2, overflow = TextOverflow.Ellipsis)
            val subtitle = listOf(game.engine.title, game.runner.title).filter { it.isNotBlank() }.distinct()
            if (subtitle.isNotEmpty()) {
                Text(subtitle.joinToString("  ·  "), color = GalMuted,
                    style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    @Composable
    fun Actions() {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            MotionButton(
                onClick = onPlay, enabled = !busy,
                colors = ButtonDefaults.buttonColors(containerColor = GalAccent, contentColor = GalOnAccent,
                    disabledContainerColor = GalPanel, disabledContentColor = GalMuted),
                contentPadding = PaddingValues(horizontal = if (wide) 22.dp else 16.dp, vertical = 10.dp),
            ) {
                Icon(Icons.Outlined.PlayArrow, null, Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text("开始游戏", maxLines = 1)
            }
            GalStageIcon("作品详情", onDetails) { Icon(Icons.Outlined.Info, "作品详情", tint = GalInk) }
            val action = if (game.favorite) "取消收藏" else "收藏"
            GalStageIcon(action, onToggleFavorite) {
                Icon(if (game.favorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                    action, tint = if (game.favorite) GalAccent else GalInk)
            }
        }
    }

    if (wide) {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Title(Modifier.weight(1f))
            Actions()
        }
    } else {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(if (short) 6.dp else 12.dp)) {
            Title(Modifier.fillMaxWidth())
            Actions()
        }
    }
}

@Composable
private fun GalCoverShelf(
    games: List<GalGame>,
    selectedId: String,
    height: Dp,
    side: Dp,
    short: Boolean,
    busy: Boolean,
    onSelect: (String) -> Unit,
    onPlay: (GalGame) -> Unit,
    modifier: Modifier,
) {
    val motion = LocalMotionEnabled.current
    val selectedIndex = games.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
    val pager = rememberPagerState(initialPage = selectedIndex) { games.size }
    val currentGames by rememberUpdatedState(games)
    val currentSelect by rememberUpdatedState(onSelect)
    val idOrder = remember(games) { games.map { it.id } }

    LaunchedEffect(pager, idOrder, selectedId, motion) {
        val target = idOrder.indexOf(selectedId)
        if (target >= 0 && pager.currentPage != target && !pager.layoutInfo.visiblePagesInfo.any { it.index == target }) {
            if (motion) pager.animateScrollToPage(target, animationSpec = tween(MangaMotion.Content,
                easing = MangaMotion.EnterEasing))
            else pager.scrollToPage(target)
        }
    }

    // User drag owns the selected work until the pager settles. Reordering the saved library
    // or restoring a filtered list may also scroll the pager and must not choose another work.
    LaunchedEffect(pager) {
        pager.interactionSource.interactions.collectLatest { drag ->
            if (drag is DragInteraction.Stop) {
                withFrameNanos { }
                val landed = snapshotFlow {
                    if (pager.isScrollInProgress) null
                    else pager.layoutInfo.visiblePagesInfo
                        .firstOrNull { it.index == pager.settledPage }?.key as? String
                }.filterNotNull().first()
                if (currentGames.any { it.id == landed }) currentSelect(landed)
            }
        }
    }

    HorizontalPager(
        state = pager,
        pageSize = PageSize.Fixed(height * .73f),
        pageSpacing = if (short) 8.dp else 12.dp,
        contentPadding = PaddingValues(start = side, end = side, top = 5.dp,
            bottom = if (short) 8.dp else 16.dp),
        beyondViewportPageCount = 1,
        flingBehavior = if (motion) PagerDefaults.flingBehavior(pager)
            else PagerDefaults.flingBehavior(pager, snapAnimationSpec = snap()),
        key = { index -> games[index].id },
        modifier = modifier.height(height + if (short) 13.dp else 21.dp).focusGroup(),
    ) { index ->
        val game = games[index]
        GalCover(
            game = game,
            selected = game.id == selectedId,
            onSelect = { onSelect(game.id) },
            onKeyboardFocus = { onSelect(game.id) },
            onActivate = { if (!busy) onPlay(game) },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun GalGameGrid(
    games: List<GalGame>,
    selectedId: String,
    side: Dp,
    onSelect: (String) -> Unit,
    onDetails: (GalGame) -> Unit,
    modifier: Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(108.dp),
        modifier = modifier.focusGroup(),
        contentPadding = PaddingValues(start = side, end = side, top = 14.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(games, key = { it.id }) { game ->
            val open = {
                onSelect(game.id)
                onDetails(game)
            }
            GalCover(game, game.id == selectedId, onSelect = open, onKeyboardFocus = { onSelect(game.id) },
                onActivate = open, modifier = Modifier.fillMaxWidth().aspectRatio(.73f))
        }
    }
}

@Composable
private fun GalCover(
    game: GalGame,
    selected: Boolean,
    onSelect: () -> Unit,
    onKeyboardFocus: () -> Unit,
    onActivate: () -> Unit,
    modifier: Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    val interaction = remember { MutableInteractionSource() }
    val input = LocalInputModeManager.current
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }

    Box(modifier
        .onFocusChanged {
            focused = it.isFocused && input.inputMode == InputMode.Keyboard
            if (focused) onKeyboardFocus()
        }
        .onPreviewKeyEvent { event ->
            if (event.isAltPressed || event.isCtrlPressed || event.isMetaPressed) return@onPreviewKeyEvent false
            val direction = when (event.key) {
                Key.DirectionLeft -> FocusDirection.Left
                Key.DirectionRight -> FocusDirection.Right
                Key.DirectionUp -> FocusDirection.Up
                Key.DirectionDown -> FocusDirection.Down
                else -> null
            }
            if (direction != null && event.type == KeyEventType.KeyDown) {
                return@onPreviewKeyEvent focusManager.moveFocus(direction)
            }
            when (event.key) {
                Key.Enter, Key.NumPadEnter, Key.DirectionCenter, Key.ButtonA -> {
                    if (event.type == KeyEventType.KeyUp) onActivate()
                    true
                }
                else -> false
            }
        }
        .clip(shape)
        .background(Color(0xFF272D39))
        .selectable(selected = selected, interactionSource = interaction, indication = null,
            role = Role.Button, onClick = onSelect)
        .motionPress(interaction)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.SportsEsports, null, Modifier.size(24.dp), tint = GalMuted)
        }
        val image = game.cover?.takeUnless { it.isBlank() } ?: game.artwork?.takeUnless { it.isBlank() }
        if (image != null) {
            AsyncImage(model = image, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize())
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            .44f to Color.Transparent, 1f to GalNight.copy(alpha = .96f),
        )))
        Text(game.title, color = GalInk, style = MaterialTheme.typography.labelLarge, maxLines = 2,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.BottomStart)
                .fillMaxWidth().padding(start = 9.dp, end = 9.dp, bottom = 9.dp))
        if (game.favorite) {
            Box(Modifier.align(Alignment.TopEnd).padding(7.dp).size(25.dp)
                .clip(RoundedCornerShape(10.dp)).background(GalPanel), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Favorite, "已收藏", Modifier.size(14.dp), tint = GalAccent)
            }
        }
        if (focused || selected) {
            Box(Modifier.fillMaxSize().border(if (focused) 3.dp else 2.dp, GalAccent, shape))
        }
    }
}

@Composable
private fun GalStageEmpty(
    view: GalView,
    query: String,
    busy: Boolean,
    loadingLibrary: Boolean,
    onImport: () -> Unit,
    onClearQuery: () -> Unit,
    onOpenLibrary: () -> Unit,
    modifier: Modifier,
) {
    val hasQuery = query.isNotBlank()
    val title = when {
        loadingLibrary -> "正在读取游戏库…"
        hasQuery -> "没有匹配的游戏"
        view == GalView.RECENT -> "还没有最近启动的游戏"
        view == GalView.FAVORITES -> "还没有收藏的游戏"
        else -> "添加你的第一部 Galgame"
    }
    val action = when {
        hasQuery -> "清除搜索"
        view == GalView.RECENT || view == GalView.FAVORITES -> "打开游戏库"
        else -> "添加游戏"
    }
    val onClick = when {
        hasQuery -> onClearQuery
        view == GalView.RECENT || view == GalView.FAVORITES -> onOpenLibrary
        else -> onImport
    }

    Box(modifier, contentAlignment = Alignment.Center) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = GalInk, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            if (!loadingLibrary) MotionButton(onClick = onClick, enabled = !busy,
                colors = ButtonDefaults.buttonColors(containerColor = GalAccent, contentColor = GalOnAccent)) {
                Text(action)
            }
        }
    }
}

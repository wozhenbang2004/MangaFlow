package dev.mangaflow.galgame

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.withTransform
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.motionPress
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

private val GalNight = Color(0xFF10141C)
private val GalInk = Color(0xFFFDFBF6)
private val GalMuted = Color(0xFFE2DFDA)
private val GalAccent = Color(0xFFF4ECDB)
private val GalOnAccent = Color(0xFF2C2821)
private val GalPanel = Color(0xDB181D24)
private val GalTitleShadow = Shadow(Color.Black.copy(alpha = .78f), Offset(0f, 2f), 10f)

private val GalViews = listOf(GalView.DISCOVER, GalView.STAGE, GalView.LIBRARY, GalView.RECENT, GalView.FAVORITES)
private val GalViewLabels = listOf("发现", "舞台", "游戏库", "最近", "收藏")

/**
 * Cinema art-to-control hierarchy and Ubiquity's artwork/cover separation are layout references.
 * Gal Launcher Cinema (MIT, 21dfa549):
 * https://github.com/KamiNeko-pre/gal-launcher/blob/21dfa5497d622b4d2aa5416a8952319c1e1bd73f/src/layouts/CinemaLayout.tsx
 * Playnite Ubiquity (e98f358): https://github.com/RedSchism/ubiquity/tree/e98f3583639b1c437f539c7b8919b268ae58a0a0
 * A shared Compose layout keeps MangaFlow's motion, safe areas, and focus behavior.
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
    primaryLabel: @Composable (GalGame) -> String = { "开始游戏" },
    sourceTools: (@Composable () -> Unit)? = null,
    emptyMessage: String? = null,
    onRetryEmpty: (() -> Unit)? = null,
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

    val discover = view == GalView.DISCOVER
    val scenic = discover || view == GalView.STAGE
    val highContrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    val current = selected?.takeIf { game -> games.any { it.id == game.id } } ?: games.firstOrNull()

    ObserveGalController(active && !busy && !showSearch) { action ->
        when (action) {
            GalControllerAction.BACK -> if (view != GalView.STAGE && view != GalView.DISCOVER) onView(GalView.STAGE) else onNavigate()
            GalControllerAction.CONFIRM -> current?.let { if (discover) onDetails(it) else onPlay(it) }
            else -> if (current != null && games.isNotEmpty()) {
                val from = games.indexOfFirst { it.id == current.id }.coerceAtLeast(0)
                val step = if (action == GalControllerAction.LEFT || action == GalControllerAction.UP) -1 else 1
                onSelect(games[(from + step).coerceIn(games.indices)].id)
            }
        }
    }

    BoxWithConstraints(modifier.fillMaxSize().background(GalNight).motionInputGate(active)) {
        val wideStage = maxWidth >= 660.dp || maxWidth > maxHeight * 1.18f
        val short = maxHeight < 430.dp
        val wideHeader = maxWidth >= 795.dp || short && maxWidth >= 650.dp
        val side = when {
            maxWidth >= 1100.dp -> 46.dp
            maxWidth >= 680.dp -> 27.dp
            else -> 16.dp
        }
        val hasStage = scenic && current != null
        val cardHeight = when {
            short -> (maxHeight * .25f).coerceIn(58.dp, 108.dp)
            wideStage -> (maxHeight * .22f).coerceIn(115.dp, 208.dp)
            else -> (maxWidth * .35f).coerceIn(102.dp, 158.dp)
        }
        val shelfHeight = cardHeight + if (short) 12.dp else 20.dp
        val contentInsets = screenFitContentInsets()
        val density = LocalDensity.current
        val direction = LocalLayoutDirection.current
        val availableWidth = maxWidth - with(density) {
            (contentInsets.getLeft(density, direction) + contentInsets.getRight(density, direction)).toDp()
        }
        val availableHeight = maxHeight - with(density) {
            (contentInsets.getTop(density) + contentInsets.getBottom(density)).toDp()
        }
        val typeScale = density.fontScale.coerceAtLeast(1f)
        val upperShelf = availableWidth >= 900.dp * typeScale && availableHeight >= 500.dp * typeScale &&
            availableWidth > availableHeight

        if (hasStage) {
            GalStageBackdrop(current, wideStage, Modifier.fillMaxSize())
        }

        Column(Modifier.fillMaxSize()) {
            GalStageHeader(
                view = view,
                query = query,
                showSearch = showSearch,
                wide = wideHeader,
                busy = busy,
                side = side,
                active = active,
                searchRequest = handledSearch,
                hasArtwork = hasStage,
                highContrast = highContrast,
                sourceTools = sourceTools,
                onNavigate = onNavigate,
                onView = onView,
                onQuery = onQuery,
                onImport = onImport,
                onOpenSearch = { searchOpen = true },
                onCloseSearch = closeSearch,
                modifier = Modifier.windowInsetsPadding(contentInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
            )

            when {
                current == null -> GalStageEmpty(view, query, busy, loadingLibrary, emptyMessage,
                    onImport, { onQuery("") }, { onView(GalView.LIBRARY) }, onRetryEmpty,
                    Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(contentInsets.only(
                        WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(horizontal = side))
                !scenic -> GalGameGrid(games, current.id, side, onSelect, onDetails,
                    Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(contentInsets.only(
                        WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)))
                else -> {
                    val currentShelf by rememberUpdatedState<@Composable (Modifier) -> Unit> { frame ->
                        GalCoverShelf(games, current.id, cardHeight, side, short, view == GalView.DISCOVER, onSelect, onDetails, frame)
                    }
                    // Move the same pager and focus group instead of recreating them on resize.
                    val placeShelf = remember { movableContentOf<Modifier> { frame -> currentShelf(frame) } }
                    if (upperShelf) {
                        placeShelf(Modifier.fillMaxWidth().windowInsetsPadding(contentInsets.only(WindowInsetsSides.Horizontal)))
                    }
                    Spacer(Modifier.weight(1f))
                    Column(Modifier.fillMaxWidth().galStageFooterShade(
                        if (upperShelf) 0.dp else shelfHeight, wideStage, highContrast)
                        .windowInsetsPadding(contentInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))) {
                        GalStageTitle(
                            game = current,
                            wide = wideStage,
                            short = short,
                            busy = busy,
                            discover = discover,
                            primaryLabel = primaryLabel(current),
                            onPlay = { onPlay(current) },
                            onDetails = { onDetails(current) },
                            onToggleFavorite = { onToggleFavorite(current) },
                            modifier = Modifier.fillMaxWidth().padding(
                                start = side, end = side,
                                top = if (short) 9.dp else 16.dp,
                                bottom = if (short) 5.dp else 11.dp,
                            ),
                        )
                        if (!upperShelf) placeShelf(Modifier.fillMaxWidth())
                    }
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
    hasArtwork: Boolean,
    highContrast: Boolean,
    sourceTools: (@Composable () -> Unit)?,
    onNavigate: () -> Unit,
    onView: (GalView) -> Unit,
    onQuery: (String) -> Unit,
    onImport: () -> Unit,
    onOpenSearch: () -> Unit,
    onCloseSearch: () -> Unit,
    modifier: Modifier,
) {
    val searchFocus = remember { FocusRequester() }

    @Composable
    fun Tabs(modifier: Modifier = Modifier) {
        MotionTabs(
            selected = GalViews.indexOf(view),
            labels = GalViewLabels,
            onSelect = { index -> onView(GalViews[index]) },
            modifier = modifier,
            foreground = GalInk,
            muted = GalMuted,
            track = Color.Transparent,
            indicator = GalAccent,
            compact = true,
            controlHeight = 40.dp,
            treatment = MotionTabTreatment.Underline,
            selectedFontWeight = FontWeight.Bold,
        )
    }

    val protection = if (hasArtwork) Modifier.background(Brush.verticalGradient(
        0f to GalNight.copy(alpha = if (highContrast) .86f else .69f),
        .48f to GalNight.copy(alpha = if (highContrast) .62f else .44f),
        1f to Color.Transparent,
    )) else Modifier

    Column(Modifier.fillMaxWidth().then(protection).then(modifier)
        .padding(start = side, end = side, top = 4.dp, bottom = if (wide && !showSearch) 6.dp else 4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically) {
            GalStageIcon("打开导航", onNavigate) { Icon(Icons.Outlined.Menu, "打开导航", tint = GalInk) }
            if (!showSearch || wide) {
                Text("Galgame", color = GalInk, style = MaterialTheme.typography.titleMedium.copy(shadow = GalTitleShadow),
                    fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            if (wide) {
                if (showSearch) Spacer(Modifier.weight(1f))
                else Box(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp)) {
                    Tabs(Modifier.widthIn(max = 430.dp))
                }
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
                        Box(Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(RoundedCornerShape(10.dp))
                            .background(GalPanel.copy(alpha = .68f)).padding(horizontal = 11.dp, vertical = 7.dp),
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
            sourceTools?.invoke()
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
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    MotionIconButton(
        onClick = onClick,
        enabled = enabled,
        tooltip = label,
        modifier = Modifier.onFocusChanged { focused = it.isFocused }
            .then(if (focused) Modifier.border(1.5.dp, GalAccent, shape) else Modifier),
        content = content,
    )
}

private data class GalStageArt(val artwork: String?, val cover: String?)

@Composable
private fun GalStageBackdrop(game: GalGame?, wide: Boolean, modifier: Modifier) {
    val motion = LocalMotionEnabled.current
    val art = GalStageArt(game?.artwork?.takeUnless { it.isBlank() }, game?.cover?.takeUnless { it.isBlank() })
    Box(modifier.clip(RectangleShape)) {
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF566571), GalNight))))
        Crossfade(
            targetState = art,
            modifier = Modifier.fillMaxSize(),
            animationSpec = if (motion) tween(MangaMotion.Enter, easing = MangaMotion.EnterEasing) else snap(),
            label = "gal-stage-art",
        ) { source ->
            var artworkFailed by remember(source) { mutableStateOf(false) }
            val useArtwork = source.artwork != null && !artworkFailed
            val image = if (useArtwork) source.artwork else source.cover
            if (image != null) Box(Modifier.fillMaxSize()) {
                val picture = when {
                    useArtwork && wide -> Modifier.fillMaxSize()
                    useArtwork -> Modifier.fillMaxWidth().aspectRatio(1.22f)
                    wide -> Modifier.align(Alignment.CenterEnd).fillMaxWidth(.58f).fillMaxHeight(.88f)
                    else -> Modifier.align(Alignment.TopCenter).fillMaxWidth(.84f).fillMaxHeight(.64f)
                }
                AsyncImage(
                    model = image,
                    contentDescription = null,
                    contentScale = if (useArtwork) ContentScale.Crop else ContentScale.Fit,
                    alignment = if (wide) Alignment.Center else BiasAlignment(0f, -.20f),
                    onError = { if (useArtwork) artworkFailed = true },
                    modifier = picture,
                )
                if (useArtwork && !wide) Box(picture.background(Brush.verticalGradient(
                    .68f to Color.Transparent, 1f to GalNight,
                )))
            }
        }
    }
}

/** Fade only beneath the title/actions and the cover footline. The artwork center stays untouched. */
private fun Modifier.galStageFooterShade(shelfHeight: Dp, wide: Boolean, highContrast: Boolean): Modifier =
    drawWithCache {
        val titleHeight = (size.height - shelfHeight.toPx()).coerceAtLeast(1f)
        val midpoint = titleHeight * .60f
        val radius = midpoint.coerceAtLeast(1f)
        val center = Offset(0f, midpoint)
        val titleProtection = Brush.radialGradient(
            0f to GalNight.copy(alpha = if (highContrast) .91f else .72f),
            .53f to GalNight.copy(alpha = if (highContrast) .66f else .45f),
            1f to Color.Transparent,
            center = center,
            radius = radius,
        )
        val shelfTop = titleHeight.coerceAtMost(size.height)
        val rail = if (shelfTop < size.height) Brush.verticalGradient(
            0f to Color.Transparent,
            .43f to GalNight.copy(alpha = if (highContrast) .40f else .18f),
            1f to GalNight.copy(alpha = if (highContrast) .73f else .46f),
            startY = shelfTop,
            endY = size.height,
        ) else null
        val titleWidth = size.width * if (wide) .70f else 1.35f
        onDrawBehind {
            val scaleX = (titleWidth / radius).coerceAtLeast(1f)
            withTransform({ scale(scaleX, 1f, center) }) {
                drawCircle(titleProtection, radius = radius, center = center)
            }
            if (rail != null) drawRect(rail, topLeft = Offset(0f, shelfTop),
                size = Size(size.width, size.height - shelfTop))
        }
    }

@Composable
private fun GalStageTitle(
    game: GalGame,
    wide: Boolean,
    short: Boolean,
    busy: Boolean,
    discover: Boolean,
    primaryLabel: String,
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
            }.copy(shadow = GalTitleShadow)
            Text(game.title, color = GalInk, style = style, fontWeight = FontWeight.Bold,
                maxLines = if (short) 1 else 2, overflow = TextOverflow.Ellipsis)
            if (!discover && game.engine != GalEngine.UNKNOWN) {
                Text(game.engine.title, color = GalMuted, style = MaterialTheme.typography.labelLarge
                    .copy(shadow = GalTitleShadow), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    @Composable
    fun Actions() {
        var playFocused by remember { mutableStateOf(false) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            MotionButton(
                onClick = onPlay, enabled = !busy,
                modifier = Modifier.onFocusChanged { playFocused = it.isFocused },
                shape = RoundedCornerShape(24.dp),
                border = if (playFocused) BorderStroke(2.dp, GalOnAccent) else null,
                colors = ButtonDefaults.buttonColors(containerColor = GalAccent, contentColor = GalOnAccent,
                    disabledContainerColor = GalPanel, disabledContentColor = GalMuted),
                contentPadding = PaddingValues(horizontal = if (wide) 23.dp else 17.dp, vertical = 10.dp),
            ) {
                if (!discover) {
                    Icon(Icons.Outlined.PlayArrow, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(5.dp))
                }
                Text(primaryLabel, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!discover) {
                GalStageIcon("作品详情", onDetails, enabled = !busy) {
                    Icon(Icons.Outlined.Info, "作品详情", tint = GalInk)
                }
            }
            val action = if (game.favorite) "取消收藏" else "收藏"
            GalStageIcon(action, onToggleFavorite, enabled = !busy) {
                Icon(if (game.favorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                    action, tint = if (game.favorite) GalAccent else GalInk)
            }
        }
    }

    if (wide) {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.Bottom) {
            Title(Modifier.weight(1f))
            Actions()
        }
    } else {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(if (short) 4.dp else 9.dp)) {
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
    openOnTap: Boolean,
    onSelect: (String) -> Unit,
    onDetails: (GalGame) -> Unit,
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
        pageSize = PageSize.Fixed(height * .75f),
        pageSpacing = if (short) 8.dp else 12.dp,
        contentPadding = PaddingValues(start = side, end = side, top = 5.dp,
            bottom = if (short) 7.dp else 15.dp),
        beyondViewportPageCount = 1,
        flingBehavior = if (motion) PagerDefaults.flingBehavior(pager)
            else PagerDefaults.flingBehavior(pager, snapAnimationSpec = snap()),
        key = { index -> games[index].id },
        modifier = modifier.height(height + if (short) 12.dp else 20.dp).focusGroup(),
    ) { index ->
        val game = games[index]
        val open = {
            onSelect(game.id)
            onDetails(game)
        }
        GalCover(
            game = game,
            selected = game.id == selectedId,
            onSelect = if (openOnTap) open else ({ onSelect(game.id) }),
            onKeyboardFocus = { onSelect(game.id) },
            onActivate = open,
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
    val shape = RoundedCornerShape(9.dp)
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
            .60f to Color.Transparent, 1f to GalNight.copy(alpha = .88f),
        )))
        Text(game.title, color = GalInk, style = MaterialTheme.typography.labelLarge.copy(shadow = GalTitleShadow), maxLines = 2,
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
    emptyMessage: String?,
    onImport: () -> Unit,
    onClearQuery: () -> Unit,
    onOpenLibrary: () -> Unit,
    onRetry: (() -> Unit)?,
    modifier: Modifier,
) {
    val hasQuery = query.isNotBlank()
    val title = emptyMessage?.takeIf(String::isNotBlank) ?: when {
        loadingLibrary -> "正在读取游戏库…"
        hasQuery -> "没有匹配的游戏"
        view == GalView.DISCOVER -> "暂时没有发现作品"
        view == GalView.RECENT -> "还没有最近启动的游戏"
        view == GalView.FAVORITES -> "还没有收藏的游戏"
        else -> "添加你的第一部 Galgame"
    }
    val action = when {
        onRetry != null -> "重试来源"
        hasQuery -> "清除搜索"
        view == GalView.DISCOVER -> null
        view == GalView.RECENT || view == GalView.FAVORITES -> "打开游戏库"
        else -> "添加游戏"
    }
    val onClick = when {
        onRetry != null -> onRetry
        hasQuery -> onClearQuery
        view == GalView.RECENT || view == GalView.FAVORITES -> onOpenLibrary
        else -> onImport
    }

    Box(modifier, contentAlignment = Alignment.Center) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = GalInk,
                style = if (emptyMessage == null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 440.dp))
            if (!loadingLibrary && action != null) MotionButton(onClick = onClick, enabled = !busy,
                colors = ButtonDefaults.buttonColors(containerColor = GalAccent, contentColor = GalOnAccent)) {
                Text(action)
            }
        }
    }
}

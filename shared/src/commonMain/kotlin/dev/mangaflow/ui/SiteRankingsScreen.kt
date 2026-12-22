@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package dev.mangaflow.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.rememberHazeState
import dev.mangaflow.DetailState
import dev.mangaflow.SiteRankingsController
import dev.mangaflow.SiteRankingsState
import dev.mangaflow.data.*
import dev.mangaflow.platform.*
import dev.mangaflow.typography.MangaFontScene
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.motion.*
import dev.mangaflow.ui.platform.*

/** Give rankings, awards and the work record the same title and action alignment. */
@Composable
internal fun RankingCatalogueHeader(title: String, backdrop: HazeState, navigation: @Composable () -> Unit,
    summary: (@Composable () -> Unit)?, actions: @Composable () -> Unit) {
    val top = Modifier.windowInsetsPadding(screenFitContentInsets().only(WindowInsetsSides.Top))
    if (platformKind == PlatformKind.DESKTOP) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        DesktopManagementToolbar(title, top, navigation,
            minimumToolsWidth = if (summary != null) 400.dp else 250.dp) {
            if (summary != null) Box(Modifier.width(130.dp * scale)) { summary() }
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) { actions() }
        }
    } else PageTitleHeader(title, backdrop, navigation, top.padding(horizontal = 8.dp, vertical = 2.dp),
        summary = summary ?: { Text(title, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }, actions = actions)
}

/** One catalogue surface: visible source comparison, one retained filter workspace. */
@Composable
internal fun SiteRankingsScreen(
    controller: SiteRankingsController,
    backdrop: HazeState,
    navigation: @Composable () -> Unit,
    active: Boolean,
    onOpen: (SiteRankedWork) -> Unit,
    onInspect: (SiteRankedWork) -> Unit,
) {
    val state by controller.state.collectAsStateWithLifecycle()
    var awards by rememberSaveable { mutableStateOf(false) }
    DisposableEffect(controller, active, awards) {
        controller.setVisible(active && !awards)
        onDispose { controller.setVisible(false) }
    }
    var filtersVisible by remember { mutableStateOf(false) }
    var filtersPresent by remember { mutableStateOf(false) }
    var infoVisible by remember { mutableStateOf(false) }
    var infoPresent by remember { mutableStateOf(false) }
    var panelSelection by remember { mutableStateOf(state.selection) }
    var panelFetchedAt by remember { mutableLongStateOf(0L) }
    LaunchedEffect(active) {
        if (!active) {
            filtersVisible = false
            infoVisible = false
        }
    }
    val colors = MaterialTheme.colorScheme
    val positions = rememberSaveableStateHolder()
    val ready = active && !state.restoringSelection
    val contentReady = ready && !filtersPresent && !infoPresent
    val openFilters: () -> Unit = {
        panelSelection = state.selection
        filtersPresent = true
        filtersVisible = true
    }
    val sectionTabs: @Composable () -> Unit = tabs@{
        val enabled = active && !filtersPresent && !infoPresent
        if (platformKind == PlatformKind.DESKTOP) {
            DesktopSectionTabs(if (awards) 1 else 0, listOf("榜单", "获奖"), { if (enabled) awards = it == 1 },
                Modifier.fillMaxWidth().motionInputGate(enabled))
            return@tabs
        }
        val density = LocalDensity.current
        val scroll = rememberScrollState()
        val minimumCell = with(density) { 13.sp.toDp() * 2 + 24.dp }.coerceAtLeast(44.dp)
        BoxWithConstraints(Modifier.fillMaxWidth().motionInputGate(enabled)) {
            val width = maxWidth.coerceAtLeast(minimumCell * 2)
            LaunchedEffect(awards, width, maxWidth, density, scroll.maxValue) {
                val cell = with(density) { width.toPx() / 2 }
                val viewport = with(density) { maxWidth.toPx() }
                val start = if (awards) cell else 0f
                val end = start + cell
                val target = when {
                    start < scroll.value -> start.toInt()
                    end > scroll.value + viewport -> (end - viewport).toInt()
                    else -> scroll.value
                }.coerceIn(0, scroll.maxValue)
                scroll.scrollTo(target)
            }
            Box(Modifier.horizontalScroll(scroll, enabled = enabled)) {
                MotionTabs(if (awards) 1 else 0, listOf("榜单", "获奖"), onSelect = {
                    if (enabled) awards = it == 1
                }, treatment = MotionTabTreatment.Soft, controlHeight = 44.dp,
                    modifier = Modifier.width(width), singleAndroidTouchFeedback = true)
            }
        }
    }
    if (awards) {
        positions.SaveableStateProvider("award-catalogue") {
            MangaAwardsScreen(controller.repository, backdrop, navigation, active,
                onBack = { awards = false }, onOpen = onOpen, sectionTabs = sectionTabs)
        }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val indexed = fitsDesktopIndex(maxWidth, 900.dp)
    val compactRows = maxWidth < 154.dp + 190.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    RankingPageFrame(Modifier.fillMaxSize().rankingCanvas()
        .semantics { paneTitle = "漫画榜单" }, header = {
        Column {
            RankingCatalogueHeader("漫画榜单", backdrop,
                navigation = { Box(Modifier.motionInputGate(contentReady)) { navigation() } },
                summary = sectionTabs,
                actions = {
                    MotionIconButton(onClick = {
                        panelSelection = state.selection
                        panelFetchedAt = state.fetchedAt
                        infoPresent = true
                        infoVisible = true
                    }, enabled = contentReady, modifier = Modifier.size(44.dp), tooltip = "榜单口径与更新时间") {
                        Icon(Icons.Outlined.Info, "榜单口径与更新时间", Modifier.size(18.dp))
                    }
                    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                        if (state.refreshing) MotionBusyIndicator(Modifier.size(17.dp))
                        else MotionIconButton(onClick = controller::refresh,
                            enabled = contentReady && !state.loading && !state.loadingMore,
                            modifier = Modifier.size(44.dp), tooltip = "刷新当前榜单", glyphMotion = GlyphMotion.Rotate) {
                            Icon(Icons.Outlined.Refresh, "刷新当前榜单", Modifier.size(19.dp))
                        }
                    }
                })
            val selection = state.selection
            val conditionCount = selection.activeFilterCount
            val orderLabel = if (selection.site == RankingSite.BANGUMI && selection.filters.query.isNotBlank())
                "搜索匹配" else selection.kind.label
            if (!indexed) Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RankingSourceTabs(selection.site, contentReady, !state.restoringSelection,
                    onSelect = controller::selectSite, modifier = Modifier.weight(1f))
                val filterInteraction = remember { MutableInteractionSource() }
                MotionTextButton(onClick = openFilters, enabled = contentReady, interactionSource = filterInteraction,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    colors = ButtonDefaults.textButtonColors(
                        containerColor = colors.onSurface.copy(alpha = if (conditionCount == 0) .06f else .11f),
                        contentColor = colors.onSurface),
                    modifier = Modifier.heightIn(min = 48.dp).semantics {
                        contentDescription = "筛选与排序"
                        stateDescription = if (state.restoringSelection) "正在恢复筛选"
                            else "$orderLabel，${selection.scopeLabel}，${conditionCount} 项附加条件"
                    }) {
                    Icon(Icons.Outlined.FilterList, null, Modifier.size(16.dp)
                        .desktopGlyphMotion(filterInteraction, contentReady, GlyphMotion.Filter))
                    Text(if (conditionCount > 0 && !state.restoringSelection) "筛选 $conditionCount" else "筛选",
                        Modifier.padding(start = 5.dp), style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium, maxLines = 1)
                }
            }
            if (!indexed && !state.restoringSelection) Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f).padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("$orderLabel · ${selection.scopeLabel}", Modifier.semantics { heading() },
                        style = browseTitleStyle(17.sp, 22.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (conditionCount > 0) Text(selection.filterSummary, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant)
                }
                if (conditionCount == 0 && !compactRows && state.entries.isNotEmpty())
                    Text(mangaNumberText("已载入 ${state.entries.size} 部"), style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant, maxLines = 1)
                if (conditionCount > 0) MotionTextButton(onClick = {
                    controller.applySelection(selection.copy(filters = SiteRankingFilters()))
                }, enabled = contentReady, modifier = Modifier.heightIn(min = 44.dp).semantics {
                    contentDescription = "清除已应用的附加条件，保留排序和站点"
                }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurfaceVariant)) {
                    Text("清除条件", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
            state.preferenceError?.let { error ->
                Text(error, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.labelSmall, color = colors.error)
            }
        }
    }) {
        Row(Modifier.fillMaxSize()) {
        if (indexed) DesktopRankingSidebar(state, controller, contentReady, openFilters,
            Modifier.width(214.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)))
        MotionTabContent(selected = state, contentKey = { it.selection.key },
            order = { it.selection.site.ordinal * 100 + it.selection.kind.ordinal * 10 + it.selection.scope.ordinal },
            soft = true, modifier = Modifier.weight(1f).fillMaxHeight()) { pane ->
            positions.SaveableStateProvider(pane.selection.key) {
                RankingPane(pane, backdrop, 0.dp, indexed,
                    active = contentReady && pane.selection == state.selection,
                    compactRows = compactRows, onFilters = openFilters,
                    onRetry = controller::retry, onMore = controller::more, onOpen = onOpen, onInspect = onInspect)
            }
        }
        }
    }
    }
    SiteRankingFiltersDialog(visible = filtersVisible && active, selection = panelSelection,
        active = active, backdrop = backdrop, onApply = {
            controller.applySelection(it)
            filtersVisible = false
        }, onDismiss = { filtersVisible = false }, onClosed = {
            if (!filtersVisible) filtersPresent = false
        })
    MotionDialog(visible = infoVisible && active, onDismissRequest = { infoVisible = false },
        maximumWidth = 360.dp, onClosed = { if (!infoVisible) infoPresent = false }) {
        FloatingPanel(Modifier.fillMaxWidth(), backdrop, cornerRadius = 22.dp) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    ReviewSourceMark(panelSelection.site.id, size = 20.dp)
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(panelSelection.site.title + " · " + panelSelection.kind.label,
                            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                        Text(panelSelection.scopeLabel, style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant)
                    }
                    MotionIconButton(onClick = { infoVisible = false }, modifier = Modifier.size(44.dp),
                        tooltip = "关闭榜单说明") {
                        Icon(Icons.Outlined.Close, "关闭榜单说明", Modifier.size(18.dp))
                    }
                }
                Text(panelSelection.explanation, Modifier.padding(vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                if (panelFetchedAt > 0) Text("本机获取 · " + formatInstantMillis(panelFetchedAt, "MM-dd HH:mm"),
                    Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun DesktopRankingSidebar(state: SiteRankingsState, controller: SiteRankingsController, enabled: Boolean,
    onFilters: () -> Unit, modifier: Modifier) {
    val selection = state.selection
    val year = remember { formatInstantMillis(wallTimeMillis(), "yyyy").toIntOrNull() }
    DesktopCatalogueSidebar(modifier) {
        Column {
            DesktopFilterHeading("榜单站点")
            val sites = RankingSite.entries
            MotionNavigationColumn(sites.indexOf(selection.site), sites.size,
                selectionVisible = !state.restoringSelection) { index, cell ->
                val site = sites[index]
                RankingMenuChoice(site.title, !state.restoringSelection && selection.site == site, enabled,
                    sourceId = site.id, modifier = cell) { controller.selectSite(site) }
            }
        }
        val kinds = selection.availableKinds
        DesktopFilterOptions("排序", kinds.map { it.label }, kinds.indexOf(selection.kind), enabled) {
            controller.selectKind(kinds[it])
        }
        val scopes = selection.availableScopes
        if (scopes.size > 1) DesktopFilterOptions("作品范围", scopes.map { it.label }, scopes.indexOf(selection.scope), enabled) {
            controller.selectScope(scopes[it])
        } else DesktopIndexNote("作品范围 · ${selection.scopeLabel}")
        if (year != null) {
            val years = (listOf<Int?>(null, year, year - 1, year - 2) + listOfNotNull(selection.filters.year)).distinct()
            DesktopFilterOptions("首发年份", years.map { it?.toString() ?: "不限" }, years.indexOf(selection.filters.year), enabled) {
                val chosen = years[it]
                controller.applySelection(selection.copy(filters = selection.filters.copy(year = chosen,
                    month = selection.filters.month.takeIf { chosen != null })))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val filterInteraction = remember { MutableInteractionSource() }
            MotionTextButton(onClick = onFilters, enabled = enabled, interactionSource = filterInteraction,
                contentPadding = PaddingValues(horizontal = 5.dp)) {
                Icon(Icons.Outlined.FilterList, null, Modifier.size(17.dp)
                    .desktopGlyphMotion(filterInteraction, enabled, GlyphMotion.Filter))
                Text("详细筛选", Modifier.padding(start = 6.dp), style = MaterialTheme.typography.bodyMedium)
            }
            if (selection.activeFilterCount > 0) {
                Text(selection.filterSummary, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                MotionTextButton(onClick = { controller.applySelection(selection.copy(filters = SiteRankingFilters())) },
                    enabled = enabled, contentPadding = PaddingValues(horizontal = 5.dp)) { Text("清除条件") }
            }
        }
    }
}

/** Direct source comparison uses the existing Ovio cells and source marks. */
@Composable
private fun RankingSourceTabs(
    selected: RankingSite,
    enabled: Boolean,
    selectionVisible: Boolean,
    onSelect: (RankingSite) -> Unit,
    modifier: Modifier = Modifier,
) {
    val sites = RankingSite.entries
    val labels = sites.map { if (it == RankingSite.MYANIMELIST) "MAL" else it.title }
    val density = LocalDensity.current
    val scale = density.fontScale.coerceAtLeast(1f)
    val scroll = rememberScrollState()
    val index = sites.indexOf(selected)
    val desktop = platformKind == PlatformKind.DESKTOP
    val selectionColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (desktop) .085f else .52f)
    BoxWithConstraints(modifier) {
        val width = maxWidth.coerceAtLeast(78.dp * scale * sites.size)
        LaunchedEffect(index, width, maxWidth, density, scroll.maxValue) {
            val cell = with(density) { width.toPx() / sites.size }
            val viewport = with(density) { maxWidth.toPx() }
            val start = index * cell
            val end = start + cell
            val target = when {
                start < scroll.value -> start.toInt()
                end > scroll.value + viewport -> (end - viewport).toInt()
                else -> scroll.value
            }.coerceIn(0, scroll.maxValue)
            if (target != scroll.value) scroll.scrollTo(target)
        }
        Box(Modifier.horizontalScroll(scroll, enabled = enabled)) {
            MotionTabs(index, labels, onSelect = { if (enabled) onSelect(sites[it]) },
                modifier = Modifier.width(width).motionInputGate(enabled),
                treatment = if (desktop) MotionTabTreatment.Soft else MotionTabTreatment.Underline,
                indicator = selectionColor, controlHeight = 44.dp, fontSize = 12.sp,
                role = Role.Tab, selectionVisible = selectionVisible, enabled = enabled,
                tooltips = sites.map { it.title }, singleAndroidTouchFeedback = true,
                leadingIcon = { index, interaction, _ ->
                    ReviewSourceMark(sites[index].id, Modifier.desktopGlyphMotion(interaction, enabled), size = 15.dp)
                },
                itemContent = { index, chosen, color ->
                    Text(labels[index], style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Medium,
                        color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
                })
        }
    }
}

/** Adapt CompactMenuAction's press/material row, with actual single-choice semantics. */
@Composable
internal fun RankingMenuChoice(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    sourceId: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
        .then(if (selected && sourceId == null) Modifier.background(colors.onSurface.copy(alpha = .07f)) else Modifier)
        .selectable(selected, enabled = enabled, role = Role.RadioButton,
            interactionSource = interaction, indication = null, onClick = onClick)
        .motionPress(interaction, enabled, pressedScale = .98f)
        .heightIn(min = 44.dp).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (sourceId != null) {
            ReviewSourceMark(sourceId, Modifier.desktopGlyphMotion(interaction, enabled, GlyphMotion.Bookmark), size = 18.dp)
            Spacer(Modifier.width(10.dp))
        }
        Text(label, Modifier.weight(1f), fontSize = 13.sp, lineHeight = 19.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            maxLines = 2, overflow = TextOverflow.Ellipsis, color = colors.onSurface)
        Box(Modifier.padding(start = 8.dp).size(18.dp), contentAlignment = Alignment.Center) {
            MotionSwap(selected) { checked ->
                if (checked) Icon(Icons.Outlined.Check, null, Modifier.size(17.dp), tint = colors.primary)
            }
        }
    }
}

/** DesktopNavigationWorkspace already paints the palette or veiled wallpaper under all three regions. */
@Composable
internal fun Modifier.rankingCanvas(): Modifier =
    if (platformKind == PlatformKind.DESKTOP) this else background(MaterialTheme.colorScheme.background.copy(alpha = .97f))

/** Adapt AccountScreen's same-pass header/content measurement, without a deferred inset update. */
@Composable
internal fun RankingPageFrame(
    modifier: Modifier = Modifier,
    header: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    Layout(modifier = modifier, content = {
        Box(Modifier.fillMaxWidth()) { header() }
        Box(Modifier.fillMaxSize()) { content() }
    }) { measurables, constraints ->
        val head = measurables[0].measure(constraints.copy(minHeight = 0))
        val remaining = (constraints.maxHeight - head.height).coerceAtLeast(0)
        val body = measurables[1].measure(constraints.copy(minHeight = remaining, maxHeight = remaining))
        layout(constraints.maxWidth, constraints.maxHeight) {
            body.placeRelative(0, head.height)
            head.placeRelative(0, 0)
        }
    }
}

@Composable
private fun RankingPane(state: SiteRankingsState, backdrop: HazeState,
    top: Dp, indexed: Boolean, active: Boolean, compactRows: Boolean, onFilters: () -> Unit,
    onRetry: () -> Unit, onMore: () -> Unit,
    onOpen: (SiteRankedWork) -> Unit, onInspect: (SiteRankedWork) -> Unit,
) {
    val selectionKey = remember(state.selection) { state.selection.key }
    var lastWork by rememberSaveable(selectionKey) { mutableStateOf<String?>(null) }
    val enter: (SiteRankedWork) -> Unit = { work ->
        if (active) {
            lastWork = work.key
            onOpen(work)
        }
    }
    val inspect: (SiteRankedWork) -> Unit = { work ->
        if (active) {
            lastWork = work.key
            onInspect(work)
        }
    }
    val observed = remember(state.fetchedAt) {
        state.fetchedAt.takeIf { it > 0 }?.let { formatInstantMillis(it, "MM-dd HH:mm") }
    }
    val savedGrid = rememberLazyGridState()
    val grid = if (state.entries.isEmpty()) remember(selectionKey) { LazyGridState() } else savedGrid
    val motion = LocalMotionEnabled.current
    val placement = remember(motion) {
        if (motion) spring<IntOffset>(MangaMotion.NavigationDamping, MangaMotion.GestureStiffness,
            visibilityThreshold = IntOffset(1, 1)) else snap()
    }
    val desktop = platformKind == PlatformKind.DESKTOP
    val comparisonCoverHeight = when {
        indexed || compactRows -> null
        desktop -> 102.dp
        platformKind == PlatformKind.ANDROID -> 90.dp
        else -> null
    }
    val empty = state.entries.isEmpty()
    val firstError = state.error?.takeIf { empty || (state.failedPage ?: 0) == 0 }
    val fetching = empty && (state.loading || state.restoringSelection)
    val digits = remember(state.entries) {
        (state.entries.maxOfOrNull { it.position } ?: 0).toString().length.coerceAtLeast(2)
    }
    val ordinalStyle = mangaMetricValueStyle(16.sp, 22.sp).copy(fontWeight = FontWeight.SemiBold)
    val widest = metricSlotWidth(remember(digits) { "8".repeat(digits) }, ordinalStyle)
    val ordinalWidth = (widest + 9.dp).coerceAtLeast(if (indexed) 44.dp else 0.dp)
    val tail = remember(state.entries) { browsePageTail(state.entries) { it.work.key } }
    BrowseGridPagination(grid, selectionKey, state.fetchedAt, state.entries.size, tail, "native-ranking",
        enabled = active && state.hasMore && !state.loading && !state.loadingMore && !state.refreshing &&
            state.error == null && state.failedPage == null, fillViewport = true, onMore = onMore)
    // The header is present during loading. Never restart it on the network response.
    val sequence = rememberSceneArrival(selectionKey, active).takeIf { indexed }
    Column(Modifier.fillMaxSize().mangaHazeSource(backdrop).motionInputGate(active)) {
        val selection = state.selection
        if (indexed) Column(Modifier.fillMaxWidth().sceneArrival(sequence, 0).padding(start = 20.dp, end = 26.dp, top = 12.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 6.dp, bottom = 9.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    DesktopIndexNote(selection.scopeLabel)
                    val order = if (selection.site == RankingSite.BANGUMI && selection.filters.query.isNotBlank())
                        "搜索匹配" else selection.kind.label + "榜"
                    Text(selection.site.title + " · " + order, Modifier.semantics { heading() },
                        style = browseTitleStyle(25.sp, 32.sp))
                }
                if (!empty) Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    DesktopIndexNote("已载入 ${state.entries.size} 部")
                    if (observed != null && firstError == null && !state.refreshing) DesktopIndexNote("$observed 获取")
                }
            }
            DesktopIndexLabels(rankingValueLabel(selection.kind),
                if (selection.kind == SiteRankingKind.NEWEST) "站点评分" else "首发日期", ordinalWidth)
        }
        Box(Modifier.weight(1f).fillMaxWidth().sceneArrival(sequence, 2, 5.dp)) {
        LazyVerticalGrid(columns = if (indexed) GridCells.Fixed(1)
            else GridCells.Adaptive(344.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)),
            state = grid, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = if (indexed) 20.dp else 16.dp, end = if (indexed) 26.dp else if (desktop) 24.dp else 16.dp,
                top = if (indexed) top else top + 6.dp, bottom = 24.dp + screenFitContentInsets().asPaddingValues().calculateBottomPadding()),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
            verticalArrangement = Arrangement.spacedBy(when {
                indexed -> 0.dp
                comparisonCoverHeight != null && platformKind == PlatformKind.ANDROID -> 8.dp
                else -> 6.dp
            })) {
            if (empty || state.refreshing || firstError != null) item(key = "rank-status", span = { GridItemSpan(maxLineSpan) }) {
                val site = state.selection.site.title
                Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 9.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (fetching) MotionBusyIndicator(Modifier.size(16.dp))
                        Text(when {
                            state.restoringSelection -> "正在恢复榜单选择"
                            fetching -> "正在读取$site 榜单"
                            firstError != null && empty -> "$site 榜单暂未载入"
                            firstError != null -> observed?.let { "更新未完成 · 显示 $it 的结果" } ?: "更新未完成 · 显示上次结果"
                            state.refreshing -> "正在更新 · 显示已载入结果"
                            state.loadingMore -> "正在读取下一页"
                            else -> "当前条件没有匹配作品"
                        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (firstError != null) {
                        Text(firstError, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        MotionTextButton(onClick = onRetry, enabled = active) { Text("重试") }
                    } else if (empty && !fetching && !state.loadingMore) {
                        if (state.hasMore) MotionTextButton(onClick = onMore, enabled = active) { Text("继续读取") }
                        else MotionTextButton(onClick = onFilters, enabled = active, modifier = Modifier.heightIn(min = 48.dp)) {
                            Icon(Icons.Outlined.FilterList, null, Modifier.size(18.dp))
                            Text("调整筛选", Modifier.padding(start = 6.dp))
                        }
                    }
                }
            }
            items(state.entries, key = { it.work.key }, contentType = { "native-ranking" }) { entry ->
                val item = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null, placementSpec = placement)
                val marked = lastWork == entry.work.key
                if (indexed) DesktopRankingRow(entry, selection.kind, selectionKey, entry.work.key in state.linkedIds, ordinalWidth,
                    marked, enter, inspect, item)
                else SiteRankingRow(entry, selection.kind, entry.work.key in state.linkedIds, ordinalWidth,
                    selectionKey, marked, compactRows, comparisonCoverHeight, enter, inspect, modifier = item)
            }
            if (!empty && (state.loadingMore || state.error != null && firstError == null ||
                    state.hasMore && firstError == null)) item(
                key = "rank-footer", span = { GridItemSpan(maxLineSpan) }
            ) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (state.loadingMore) MotionBusyIndicator(Modifier.padding(16.dp).size(20.dp))
                    else if (state.error != null) {
                        Text(state.error, Modifier.padding(vertical = 10.dp),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        MotionTextButton(onClick = onRetry, enabled = active) { Text("重试") }
                    } else if (state.hasMore) MotionTextButton(onClick = onMore,
                        enabled = active && !state.loading && !state.refreshing) { Text("加载更多作品") }
                }
            }
        }
        if (desktop) DesktopVerticalScrollbar(grid, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(7.dp))
        }
    }
}

@Composable
private fun DesktopRankingRow(entry: SiteRankingEntry, kind: SiteRankingKind, selectionKey: String, linked: Boolean,
    ordinalWidth: Dp, marked: Boolean,
    onOpen: (SiteRankedWork) -> Unit, onInspect: (SiteRankedWork) -> Unit, modifier: Modifier) {
    val work = entry.work
    val colors = MaterialTheme.colorScheme
    val interaction = remember(work.key) { MutableInteractionSource() }
    val transition = LocalMangaCoverTransition.current
    val placement = "ranking-site-$selectionKey"
    val inspect = {
        transition?.select?.invoke(MangaCoverKey(work.manga.id, placement))
        onInspect(work)
    }
    val open = {
        transition?.select?.invoke(if (linked) null else MangaCoverKey(work.manga.id, placement))
        onOpen(work)
    }
    val score = work.score?.let { "${it.toString().removeSuffix(".0")} / ${work.scoreScale}" }
    val mainValue = when (kind) {
        SiteRankingKind.SCORE -> score
        SiteRankingKind.FAVOURITES -> work.favourites?.let(::rankingCount)
        SiteRankingKind.TRENDING -> work.trending?.let(::rankingCount)
        SiteRankingKind.POPULARITY -> work.popularity?.let(::rankingCount)
        SiteRankingKind.NEWEST -> work.publishedDate
    }
    Column(modifier.fillMaxWidth()) {
        DesktopContextMenuArea(listOf(DesktopMenuAction("打开作品", onClick = open),
            DesktopMenuAction("作品资料与阅读来源", onClick = inspect))) {
            DesktopIndexColumns(Modifier.catalogueRowFeedback(interaction, chosen = marked)
                .then(if (marked) Modifier.semantics { stateDescription = "上次选择" } else Modifier)
                .combinedClickable(role = Role.Button, interactionSource = interaction,
                indication = null, onClickLabel = "打开${work.manga.title}", onLongClickLabel = "作品资料与阅读来源",
                onLongClick = inspect, onClick = open).motionPress(interaction, pressedScale = 1f).padding(vertical = 9.dp),
                ordinalWidth = ordinalWidth,
                ordinal = { Text(entry.position.toString().padStart(2, '0'),
                    Modifier.fillMaxWidth().padding(end = 9.dp).semantics { contentDescription = "第${entry.position}位" },
                    textAlign = TextAlign.End, style = mangaMetricValueStyle(16.sp, 22.sp), maxLines = 1,
                    fontWeight = if (entry.position in 1..3) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (entry.position in 1..3) colors.primary else colors.onSurfaceVariant) },
                work = { DesktopIndexWork(work.manga, cover = { frame ->
                    CatalogueCover(work.manga, frame.mangaSharedCover(work.manga.id, placement)
                        .desktopGlyphMotion(interaction, true, GlyphMotion.Cover).mangaCoverCard(5.dp))
                }, subtitle = work.manga.authors.take(3).joinToString(" / ")) },
                detail = {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(mainValue ?: "—", style = mangaMetricValueStyle(15.sp, 20.sp), maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        if (kind == SiteRankingKind.SCORE && work.ratingCount != null)
                            DesktopIndexNote(rankingCount(work.ratingCount.toLong()) + " 人评分")
                    }
                },
                figure = { DesktopIndexNote((if (kind == SiteRankingKind.NEWEST) score else work.publishedDate) ?: "—") },
                action = { MotionIconButton(onClick = inspect, modifier = Modifier.size(34.dp),
                    tooltip = if (linked) "已关联 · 查看或更换阅读来源" else "作品资料与阅读来源") {
                    Icon(if (linked) Icons.Outlined.Link else Icons.Outlined.Info, "作品资料与阅读来源",
                        Modifier.size(17.dp), tint = if (linked) colors.primary else colors.onSurfaceVariant)
                } })
        }
    }
}

private fun rankingValueLabel(kind: SiteRankingKind): String = when (kind) {
    SiteRankingKind.SCORE -> "站点评分"
    SiteRankingKind.POPULARITY -> "加入书单"
    SiteRankingKind.TRENDING -> "趋势热度"
    SiteRankingKind.FAVOURITES -> "收藏人数"
    SiteRankingKind.NEWEST -> "首发日期"
}

@Composable
private fun SiteRankingRow(entry: SiteRankingEntry, kind: SiteRankingKind, linked: Boolean, ordinalWidth: Dp,
    selectionKey: String, marked: Boolean, compact: Boolean, comparisonCoverHeight: Dp?,
    onOpen: (SiteRankedWork) -> Unit, onInspect: (SiteRankedWork) -> Unit, modifier: Modifier) {
    val w = entry.work
    val colors = MaterialTheme.colorScheme
    val alignedComparison = comparisonCoverHeight != null
    // Emphasize the leading ordinal without changing the cover or text comparison axes.
    val lead = !alignedComparison && entry.position == 1
    val coverHeight = if (comparisonCoverHeight != null) comparisonCoverHeight else {
        val coverEmphasis by animateFloatAsState(if (lead) 1f else 0f, if (LocalMotionEnabled.current)
            spring(MangaMotion.NavigationDamping, MangaMotion.GestureStiffness) else snap(), label = "rank-cover-size")
        if (compact) 90.dp + 12.dp * coverEmphasis else 102.dp + 30.dp * coverEmphasis
    }
    val coverWidth = coverHeight * (2f / 3f)
    val interaction = remember { MutableInteractionSource() }
    val transition = LocalMangaCoverTransition.current
    val placement = "ranking-site-" + selectionKey
    val inspect = {
        transition?.select?.invoke(MangaCoverKey(w.manga.id, placement))
        onInspect(w)
    }
    val data = when (kind) {
        SiteRankingKind.SCORE -> w.score?.toString()?.removeSuffix(".0")
        SiteRankingKind.POPULARITY -> w.popularity?.let(::rankingCount)
        SiteRankingKind.TRENDING -> w.trending?.let(::rankingCount)
        SiteRankingKind.FAVOURITES -> w.favourites?.let(::rankingCount)
        SiteRankingKind.NEWEST -> w.publishedDate
    }
    val caption = when {
        data == null -> if (kind == SiteRankingKind.SCORE) "暂无评分" else "暂无数据"
        kind == SiteRankingKind.SCORE -> "/ ${w.scoreScale}"
        else -> rankingValueLabel(kind)
    }
    val figures: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(),
            verticalAlignment = if (alignedComparison) Alignment.Top else Alignment.CenterVertically) {
            FlowRow(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (data != null) Text(mangaNumberText(data), Modifier.alignByBaseline(),
                    style = mangaMetricValueStyle(if (lead && kind != SiteRankingKind.NEWEST) 18.sp else 15.sp, 22.sp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(caption, Modifier.alignByBaseline(), style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (kind == SiteRankingKind.SCORE && w.ratingCount != null)
                    Text(rankingCount(w.ratingCount.toLong()) + " 人评分", Modifier.alignByBaseline(),
                        style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1)
            }
            val hint = if (linked) "已关联 · 查看或更换阅读来源" else "作品资料与阅读来源"
            MotionIconButton(onClick = inspect, modifier = Modifier.size(48.dp), tooltip = hint) {
                Icon(if (linked) Icons.Outlined.Link else Icons.Outlined.Info, hint, Modifier.size(19.dp),
                    tint = if (linked) colors.primary else colors.onSurfaceVariant)
            }
        }
    }
    Column(modifier.fillMaxWidth().catalogueRowFeedback(interaction, chosen = marked)
        .then(if (marked) Modifier.semantics { stateDescription = "上次选择" } else Modifier)
        .combinedClickable(role = Role.Button, interactionSource = interaction, indication = null,
            onClickLabel = "打开${w.manga.title}", onLongClickLabel = "作品资料与阅读来源",
            onLongClick = inspect, onClick = {
                transition?.select?.invoke(if (linked) null else MangaCoverKey(w.manga.id, placement))
                onOpen(w)
            }).motionPress(interaction, pressedScale = .985f).padding(vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Text(entry.position.toString().padStart(2, '0'),
                Modifier.width(ordinalWidth).padding(end = 7.dp, top = 2.dp)
                    .semantics { contentDescription = "第${entry.position}位" },
                style = mangaMetricValueStyle(16.sp, 22.sp), textAlign = TextAlign.End, maxLines = 1,
                fontWeight = if (entry.position <= 3) FontWeight.SemiBold else FontWeight.Normal,
                color = if (entry.position <= 3) colors.primary else colors.onSurfaceVariant)
            CatalogueCover(w.manga, Modifier.width(coverWidth).height(coverHeight)
                .desktopGlyphMotion(interaction, true, GlyphMotion.Cover)
                .mangaSharedCover(w.manga.id, placement).mangaCoverCard(9.dp, shadowRadius = 7.dp))
            Column(Modifier.weight(1f).padding(start = when {
                alignedComparison && platformKind == PlatformKind.ANDROID -> 12.dp
                compact -> 10.dp
                else -> 14.dp
            }).heightIn(min = coverHeight),
                verticalArrangement = when {
                    alignedComparison -> Arrangement.spacedBy(8.dp)
                    compact -> Arrangement.Center
                    else -> Arrangement.SpaceBetween
                }) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(w.manga.title, style = if (lead) browseTitleStyle(20.sp, 25.sp) else browseTitleStyle(17.sp, 22.sp),
                        maxLines = if (compact) 3 else 2, overflow = TextOverflow.Ellipsis)
                    if (w.manga.authors.isNotEmpty()) Text(w.manga.authors.take(2).joinToString(" / "),
                        style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = colors.onSurfaceVariant)
                }
                if (!compact) figures()
            }
        }
        if (compact) Box(Modifier.fillMaxWidth().padding(start = ordinalWidth)) { figures() }
    }
}

/** Same anonymous cover cache and quiet fallback as MangaCover, without readable-source headers. */
@Composable
internal fun CatalogueCover(manga: Manga, modifier: Modifier) {
    val context = LocalMangaContext.current
    val motion = LocalMotionEnabled.current
    val request = remember(context, manga.coverUrl, motion) {
        manga.coverUrl.takeIf(String::isNotBlank)?.let {
            ImageRequest.Builder(imagePlatformContext(context)).data(it)
                .memoryCacheKey("manga-cover:" + it).crossfade(if (motion) MangaMotion.Quick else 0).build()
        }
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(25.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .35f))
        if (request != null) AsyncImage(request, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    }
}

@Composable
internal fun RankedWorkDetailScreen(
    state: DetailState, repository: MangaRepository, onBack: () -> Unit,
    onSearch: (String, String) -> Unit, onUseSource: (String, Manga) -> Unit,
    onClearSource: (String) -> Unit, onConfirmSource: (String, String, Long) -> Unit,
    onCancelPreview: (String, Long) -> Unit, active: Boolean, wallpaper: @Composable () -> Unit = {},
) {
    val work = state.rankedWork ?: return
    val backdrop = rememberHazeState()
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    var query by rememberSaveable(work.key) { mutableStateOf(work.manga.title.take(120)) }
    var info by remember(work.key) { mutableStateOf(false) }
    var failures by remember(work.key) { mutableStateOf(false) }
    var otherResults by rememberSaveable(work.key) { mutableStateOf(false) }
    var expandedGroup by rememberSaveable(work.key) { mutableStateOf<String?>(null) }
    LaunchedEffect(active) { if (!active) { info = false; failures = false } }
    val candidates = remember(state.rankedSources, state.rankedLinkedSource) {
        val linked = state.rankedLinkedSource?.let(::federatedMangaIdentity)
        state.rankedSources.filterNot { federatedMangaIdentity(it.manga) == linked }
    }
    val primary = remember(candidates) { candidates.filter { it.relevant } }
    val secondary = remember(candidates, primary) { candidates.filterNot { it in primary } }
    val rows = if (otherResults || !state.rankedSourcesLoading && primary.isEmpty()) candidates else primary
    val groups = remember(state.rankedLinkedSource, rows) {
        val matches = listOfNotNull(state.rankedLinkedSource) + rows.map { it.manga }
        val order = matches.mapIndexed { index, manga -> federatedMangaIdentity(manga) to index }.toMap()
        groupFederatedSearch(matches).sortedBy { group -> group.matches.minOf { order.getValue(federatedMangaIdentity(it)) } }
    }
    val verified = remember(state.rankedSources) {
        state.rankedSources.filter { it.verified }.mapTo(hashSetOf()) { federatedMangaIdentity(it.manga) }
    }
    val sourceReady = active && state.rankedOpeningSourceId == null
    val discloseWithMotion = LocalMotionEnabled.current && !LocalTouchExplorationEnabled.current
    val sourceEnter = if (discloseWithMotion) fadeIn(tween(MangaMotion.Content)) +
        expandVertically(spring(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness),
            expandFrom = Alignment.Top) else EnterTransition.None
    val sourceExit = if (discloseWithMotion) fadeOut(tween(MangaMotion.Quick)) +
        shrinkVertically(tween(MangaMotion.Quick), shrinkTowards = Alignment.Top) else ExitTransition.None
    val submit = {
        if (active && query.isNotBlank()) {
            focus.clearFocus(); otherResults = false; failures = false; expandedGroup = null
            onSearch(work.key, query)
        }
    }
    Box(Modifier.fillMaxSize().background(colors.background).screenFitViewport().motionInputGate(active)) {
        // Wallpaper supplies atmosphere; dense text never shares its contrast with the artwork.
        Box(Modifier.matchParentSize().graphicsLayer { alpha = .08f }) { wallpaper() }
        RankingPageFrame(Modifier.widthIn(max = 880.dp).fillMaxSize().align(Alignment.TopCenter)
            .background(colors.background.copy(alpha = .96f)).semantics { paneTitle = work.manga.title },
            header = {
                RankingCatalogueHeader("作品资料", backdrop, navigation = {
                    MotionIconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回榜单", Modifier.size(21.dp))
                    }
                }, summary = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        ReviewSourceMark(work.site.id, size = 17.dp)
                        Text(work.site.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                }, actions = {
                    Box {
                        MotionIconButton(onClick = { info = !info }, enabled = active, modifier = Modifier.size(44.dp),
                            tooltip = "作品资料与评分说明") {
                            Icon(Icons.Outlined.Info, "作品资料与评分说明", Modifier.size(19.dp))
                        }
                        CompactGlassPopover(info, backdrop, onDismiss = { info = false }, maximumWidth = 320.dp) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(work.manga.title, fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE),
                                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(work.site.title + " · " + work.scoreScale + "分制",
                                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                work.ratingRank?.let { Text("原站评分排名 #" + it, style = MaterialTheme.typography.bodySmall) }
                                work.popularity?.let { Text(rankingCount(it) + "人加入书单", style = MaterialTheme.typography.bodySmall) }
                                work.favourites?.let { Text(rankingCount(it) + "人标记最爱", style = MaterialTheme.typography.bodySmall) }
                                if (work.manga.description.isNotBlank()) Text(work.manga.description,
                                    fontFamily = mangaFontFamily(MangaFontScene.READING),
                                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                                Text("榜单资料与阅读来源分别保留。选择来源只关联作品，不合并章节编号。",
                                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            }
                        }
                    }
                })
            }) {
            val scroll = rememberLazyListState()
            val previewIdentity = state.rankedSourcePreview?.selected?.let(::federatedMangaIdentity)
            LaunchedEffect(previewIdentity, active) {
                if (active && previewIdentity != null && !scroll.isScrollInProgress) {
                    val group = groups.firstOrNull { group -> group.matches.any { federatedMangaIdentity(it) == previewIdentity } }
                    val view = scroll.layoutInfo
                    val row = view.visibleItemsInfo.firstOrNull { it.key == group?.let(::rankedSourceGroupKey) }
                    if (row != null) {
                        val top = row.offset - view.viewportStartOffset
                        val bottom = row.offset + row.size - view.viewportEndOffset
                        val delta = when {
                            row.size > view.viewportEndOffset - view.viewportStartOffset -> top
                            top < 0 -> top
                            bottom > 0 -> bottom
                            else -> 0
                        }.toFloat()
                        if (delta != 0f) {
                            if (discloseWithMotion) scroll.animateScrollBy(delta,
                                spring(MangaMotion.NavigationDamping, MangaMotion.GestureStiffness))
                            else scroll.scrollBy(delta)
                        }
                    }
                }
            }
            val bottom = screenFitContentInsets().asPaddingValues().calculateBottomPadding()
            Box(Modifier.fillMaxSize()) {
                LazyColumn(state = scroll, modifier = Modifier.fillMaxSize().mangaHazeSource(backdrop),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 24.dp + bottom),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item(key = "catalogue-work") {
                        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
                            CatalogueCover(work.manga, Modifier.width(92.dp).height(134.dp)
                                .mangaSharedCover(work.manga.id).mangaCoverCard(11.dp, shadowRadius = 8.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                Text(work.manga.title, style = browseTitleStyle(23.sp, 30.sp),
                                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                                if (work.manga.authors.isNotEmpty()) Text(work.manga.authors.take(2).joinToString(" / "),
                                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    work.score?.let {
                                        Text(it.toString().removeSuffix(".0"), Modifier.alignByBaseline(),
                                            style = mangaMetricValueStyle(18.sp, 24.sp))
                                        Text("/ " + work.scoreScale, Modifier.alignByBaseline(),
                                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                    }
                                    work.ratingCount?.let { Text(rankingCount(it.toLong()) + "人评分", Modifier.alignByBaseline(),
                                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
                                }
                            }
                        }
                    }
                    item(key = "source-search") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("阅读来源", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold)
                                if (state.rankedSourcesLoading) MotionBusyIndicator(Modifier.size(16.dp))
                                if (state.rankedLinkedSource != null) MotionTextButton(
                                    onClick = { onClearSource(work.key) }, enabled = sourceReady,
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)) {
                                    Text("取消关联", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                }
                            }
                            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp))
                                .background(colors.onSurface.copy(alpha = .045f)).padding(start = 12.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                BasicTextField(query, onValueChange = { query = it.take(120) }, enabled = active,
                                    modifier = Modifier.weight(1f).semantics { contentDescription = "用完整书名或别名查找阅读来源" },
                                    singleLine = true, textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                                    cursorBrush = SolidColor(colors.onSurface),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = { submit() }))
                                MotionIconButton(onClick = submit, enabled = active && query.isNotBlank(), modifier = Modifier.size(44.dp)) {
                                    Icon(Icons.Outlined.Search, "查找阅读来源", Modifier.size(19.dp))
                                }
                            }
                            if (state.rankedOpeningSourceId != null) Text("正在核对来源资料…",
                                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            state.rankedSourceError?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = colors.error,
                                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                                MotionTextButton(onClick = submit, enabled = active && query.isNotBlank(),
                                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)) {
                                    Text("重新查找", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    items(groups, key = ::rankedSourceGroupKey, contentType = { "reading-source" }) { group ->
                        val groupKey = rankedSourceGroupKey(group)
                        val identities = remember(group.matches) { group.matches.mapTo(hashSetOf(), ::federatedMangaIdentity) }
                        val linked = state.rankedLinkedSource?.let(::federatedMangaIdentity)?.takeIf(identities::contains)
                        val preview = state.rankedSourcePreview?.takeIf { federatedMangaIdentity(it.selected) in identities }
                        val opening = group.matches.any { it.id == state.rankedOpeningSourceId }
                        val showChoices = group.matches.size > 1
                        val expanded = showChoices && (expandedGroup == groupKey || preview != null || opening)
                        Column {
                            RankedSourceRow(if (showChoices) group.manga else preview?.canonical ?: group.manga, repository,
                                matched = preview == null && !showChoices && identities.any(verified::contains),
                                linked = linked != null, opening = opening, enabled = sourceReady && preview == null,
                                showAction = showChoices || preview == null, choices = group.matches.takeIf { showChoices }.orEmpty(),
                                expanded = expanded, onClick = {
                                    if (showChoices) expandedGroup = groupKey.takeUnless { expanded }
                                    else onUseSource(work.key, group.manga)
                                })
                            if (showChoices) AnimatedVisibility(visible = expanded,
                                enter = sourceEnter, exit = sourceExit, label = "ranked-reading-sources") {
                                // Grow the real row bounds below the trigger. Retained exit visuals
                                // cannot select a source or keep a confirmation action active.
                                val canChoose = expanded && sourceReady
                                Column(Modifier.fillMaxWidth().motionInputGate(expanded && active)) {
                                    val counts = remember(group.matches) { group.matches.groupingBy { it.sourceId }.eachCount() }
                                    group.matches.forEach { manga ->
                                        val identity = federatedMangaIdentity(manga)
                                        key(identity) {
                                            val selected = preview?.takeIf { federatedMangaIdentity(it.selected) == identity }
                                            RankedSourceChoice(manga, linked = identity == linked, matched = identity in verified,
                                                selected = selected != null, repeated = (counts[manga.sourceId] ?: 0) > 1,
                                                opening = manga.id == state.rankedOpeningSourceId,
                                                enabled = canChoose && selected == null,
                                                onClick = { onUseSource(work.key, manga) })
                                            if (selected != null) RankedSourceConfirmation(work, selected, backdrop,
                                                enabled = canChoose, onConfirm = {
                                                    onConfirmSource(work.key, selected.canonical.id, selected.request)
                                                }, onCancel = { onCancelPreview(work.key, selected.request) })
                                        }
                                    }
                                }
                            } else if (preview != null) {
                                RankedSourceConfirmation(work, preview, backdrop, enabled = sourceReady,
                                    onConfirm = { onConfirmSource(work.key, preview.canonical.id, preview.request) },
                                    onCancel = { onCancelPreview(work.key, preview.request) })
                            }
                        }
                    }
                    if (secondary.isNotEmpty() && (primary.isNotEmpty() || state.rankedSourcesLoading)) item(key = "other-results") {
                        MotionTextButton(onClick = { otherResults = !otherResults }, enabled = active,
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)) {
                            Text(if (otherResults) "收起其他结果" else "其他搜索结果",
                                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            Icon(Icons.Outlined.ExpandMore, null, Modifier.padding(start = 5.dp).size(16.dp))
                        }
                    }
                    if (!state.rankedSourcesLoading && candidates.isEmpty() && state.rankedLinkedSource == null)
                        item(key = "source-empty") {
                            Text("暂未找到阅读来源，试试作品的短书名或别名。",
                                Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant)
                        }
                    state.rankedSourcesError?.let { error ->
                        item(key = "source-failures") {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) {
                                    MotionTextButton(onClick = { failures = !failures }, enabled = active,
                                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 6.dp)) {
                                        Icon(Icons.Outlined.Info, null, Modifier.size(16.dp))
                                        Text("部分来源暂不可用", Modifier.padding(start = 6.dp),
                                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                    }
                                    CompactGlassPopover(failures, backdrop, onDismiss = { failures = false }, maximumWidth = 320.dp) {
                                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text("来源状态", style = MaterialTheme.typography.titleSmall)
                                            SelectionContainer { Text(error, style = MaterialTheme.typography.bodySmall,
                                                color = colors.onSurfaceVariant) }
                                        }
                                    }
                                }
                                MotionTextButton(onClick = submit, enabled = active && query.isNotBlank()) { Text("重试") }
                            }
                        }
                    }
                }
                if (platformKind == PlatformKind.DESKTOP) DesktopVerticalScrollbar(scroll,
                    Modifier.align(Alignment.CenterEnd).padding(bottom = bottom))
            }
        }
    }
}

@Composable
private fun RankedSourceConfirmation(work: SiteRankedWork, preview: dev.mangaflow.RankedSourcePreview,
    backdrop: HazeState, enabled: Boolean, onConfirm: () -> Unit, onCancel: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var evidence by remember(work.key, preview.request) { mutableStateOf(false) }
    LaunchedEffect(enabled) { if (!enabled) evidence = false }
    // The candidate above already owns the cover/title/author. Only the decision is disclosed here.
    Row(Modifier.fillMaxWidth().padding(start = 54.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("核对作品", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Box {
            MotionIconButton(onClick = { evidence = !evidence }, enabled = enabled,
                modifier = Modifier.size(44.dp), tooltip = "查看两站作品资料") {
                Icon(Icons.Outlined.Info, "查看两站作品资料", Modifier.size(16.dp), tint = colors.onSurfaceVariant)
            }
            CompactGlassPopover(evidence && enabled, backdrop, onDismiss = { evidence = false }, maximumWidth = 288.dp) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    RankedConfirmationEvidence(work.site.title, work.manga)
                    RankedConfirmationEvidence(preview.canonical.sourceName.ifBlank {
                        sourceDisplayName(preview.canonical.sourceId)
                    }, preview.canonical)
                }
            }
        }
        MotionIconButton(onClick = onCancel, enabled = enabled, modifier = Modifier.size(44.dp),
            tooltip = "取消本次关联") {
            Icon(Icons.Outlined.Close, "取消本次关联", Modifier.size(17.dp), tint = colors.onSurfaceVariant)
        }
        MotionTextButton(onClick = onConfirm, enabled = enabled,
            modifier = Modifier.heightIn(min = 44.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
            Icon(Icons.Outlined.Check, null, Modifier.size(16.dp))
            Text("确认打开", Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun RankedConfirmationEvidence(source: String, manga: Manga) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(source, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        Text((listOf(manga.title) + manga.alternativeTitles).filter(String::isNotBlank).distinct().take(6).joinToString(" / "),
            fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE), style = MaterialTheme.typography.bodySmall)
        Text(manga.authors.take(4).joinToString(" / ").ifBlank { "作者资料未提供" },
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

private fun rankedSourceGroupKey(group: FederatedSearchGroup): String =
    normalizedBodySourceTitle(group.manga.title).takeIf(String::isNotBlank)?.let { "work:$it" }
        ?: federatedMangaIdentity(group.manga).let { (source, id) -> "native:${source.length}:$source:$id" }

@Composable
private fun RankedSourceRow(manga: Manga, repository: MangaRepository, matched: Boolean,
    linked: Boolean, opening: Boolean, enabled: Boolean, showAction: Boolean = true,
    choices: List<Manga> = emptyList(), expanded: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hasChoices = choices.isNotEmpty()
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .clickable(enabled = enabled, role = Role.Button, interactionSource = interaction,
            indication = null, onClickLabel = when {
                !hasChoices -> "核对来源资料并打开"
                expanded -> "收起阅读来源"
                else -> "展开阅读来源"
            }, onClick = onClick)
        .motionPress(interaction, enabled, pressedScale = .988f).heightIn(min = 76.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        MangaCover(manga, repository, Modifier.width(42.dp).height(60.dp).mangaCoverCard(8.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(manga.title, fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE),
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (hasChoices) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val count = choices.distinctBy { federatedMangaIdentity(it).first }.size
                SearchSourceMarks(choices, Modifier.width((count * 18).coerceAtMost(82).dp))
                if (linked) Icon(Icons.Outlined.Link, "组内有已关联来源", Modifier.size(14.dp), tint = colors.onSurfaceVariant)
                Text(if (count == 1) "${choices.size} 个条目" else "$count 个来源",
                    style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1)
            } else {
                val source = manga.sourceName.ifBlank { sourceDisplayName(manga.sourceId) }
                Text(listOf(source, manga.authors.take(2).joinToString(" / ")).filter(String::isNotBlank).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
            }
        }
        if (showAction) Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
            if (opening) MotionBusyIndicator(Modifier.size(17.dp), strokeWidth = 1.6.dp)
            else if (hasChoices) Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
            else RankedSourceStatus(linked, matched)
        }
    }
}

@Composable
private fun RankedSourceChoice(manga: Manga, linked: Boolean, matched: Boolean, selected: Boolean,
    repeated: Boolean, opening: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val name = manga.sourceName.ifBlank { sourceDisplayName(manga.sourceId) }
    val interaction = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth().padding(start = 54.dp).clip(RoundedCornerShape(10.dp))
        .background(if (selected) colors.surfaceContainerHigh else androidx.compose.ui.graphics.Color.Transparent)
        .semantics {
            if (selected) stateDescription = "等待确认"
        }
        .clickable(enabled = enabled, role = Role.Button, interactionSource = interaction, indication = null,
            onClickLabel = "核对${name}的${manga.title}", onClick = onClick)
        .motionPress(interaction, enabled, pressedScale = .99f)
        .heightIn(min = 44.dp).padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ChapterSourceLogo(manga.sourceId, name, Modifier.size(16.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (repeated) {
                val (_, id) = federatedMangaIdentity(manga)
                val details = listOf(manga.authors.take(2).joinToString(" / "), manga.latestChapter, id)
                    .filter(String::isNotBlank).joinToString(" · ")
                Text(details, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (opening) MotionBusyIndicator(Modifier.size(16.dp))
        else if (!selected) RankedSourceStatus(linked, matched)
    }
}

@Composable
private fun RankedSourceStatus(linked: Boolean, matched: Boolean) {
    Icon(if (linked) Icons.Outlined.Link else if (matched) Icons.Outlined.Check else Icons.Outlined.ChevronRight,
        if (linked) "已关联的来源" else if (matched) "作品信息匹配" else null,
        Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun rankingCount(value: Long): String = when {
    value >= 100_000_000 -> (value / 10_000_000 / 10.0).toString().removeSuffix(".0") + "亿"
    value >= 10_000 -> (value / 1_000 / 10.0).toString().removeSuffix(".0") + "万"
    else -> value.toString()
}

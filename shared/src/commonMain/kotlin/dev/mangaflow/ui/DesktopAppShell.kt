package dev.mangaflow.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Source
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ViewSidebar
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.areAnyPressed
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.isForwardPressed
import androidx.compose.ui.input.pointer.indexOfFirstPressed
import androidx.compose.ui.input.pointer.indexOfLastPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.glass.mangaHazeSource
import dev.mangaflow.ui.glass.LocalDesktopLiveGlass
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.LocalPlatformAccessibilityPreferences
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.GlyphMotion
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.MotionNavigationColumn
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.motionInputGate
import kotlinx.coroutines.delay

internal data class DesktopDestination(
    val title: String, val icon: ImageVector, val groupHeading: String? = null, val utility: Boolean = false,
    val account: Boolean = false, val accountName: String? = null, val today: Boolean = false,
)

internal data class DesktopZone(
    val title: String, val icon: ImageVector, val selected: Boolean,
    val activity: (@Composable () -> Unit)? = null, val onOpen: () -> Unit,
)

internal val DesktopNavigationRailWidth = 64.dp

/** The search field and its result list live in separate slots of this window. */
internal class DesktopSearchFocus {
    var editing by mutableStateOf(false)
    var field by mutableStateOf<FocusRequester?>(null)
    var results by mutableStateOf<(() -> Boolean)?>(null)
}

internal val LocalDesktopSearchFocus = staticCompositionLocalOf<DesktopSearchFocus?> { null }
internal val LocalDesktopWindowDragArea =
    staticCompositionLocalOf<(@Composable (Modifier, @Composable () -> Unit) -> Unit)?> { null }

@Composable
internal fun DesktopWindowDragArea(modifier: Modifier, content: @Composable () -> Unit = {}) {
    val dragArea = LocalDesktopWindowDragArea.current
    if (dragArea == null) Box(modifier) { content() }
    else dragArea(modifier, content)
}

internal fun Modifier.desktopSearchPaneKey(target: (() -> Boolean)?): Modifier = if (target == null) this else
    onPreviewKeyEvent { event ->
        if (event.key != Key.F6 || event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) false
        else if (event.type == KeyEventType.KeyUp) target() else true
    }

/** F6 or down-arrow enters a visible group without a retained per-item focus map.
 * Registering the group does not request focus, including on Android touch screens. */
@Composable
internal fun Modifier.desktopSearchResultsGroup(enabled: Boolean, preferred: FocusRequester? = null): Modifier {
    if (!enabled || (platformKind != PlatformKind.DESKTOP && platformKind != PlatformKind.ANDROID)) return this
    val focus = LocalDesktopSearchFocus.current ?: return this
    val requester = remember { FocusRequester() }
    val visible by rememberUpdatedState(preferred)
    DisposableEffect(focus, requester) {
        val enter: () -> Boolean = { visible?.tryAttachedFocus() == true || requester.tryAttachedFocus() }
        focus.results = enter
        onDispose { if (focus.results === enter) focus.results = null }
    }
    return desktopSearchPaneKey(focus.field?.let { field -> { field.tryAttachedFocus() } })
        .focusRequester(requester).focusGroup()
}

internal fun desktopNavigationLabelWidth(fontScale: Float): Dp =
    (218.dp + 66.dp * (fontScale - 1f)).coerceIn(218.dp, 276.dp)

/** Keep enough of the actual workspace for a dock, and protect the existing desktop
 * detail/management layout before disclosing labels. A user's compact choice still wins. */
internal fun MangaWindowSize.canDockDesktopNavigation(): Boolean = width - DesktopNavigationRailWidth >= maxOf(398.dp, 350.dp * fontScale.coerceIn(1f, 1.5f))

internal fun MangaWindowSize.canExpandDesktopNavigation(): Boolean =
    width - desktopNavigationLabelWidth(fontScale) >= maxOf(720.dp, 650.dp * fontScale.coerceIn(1f, 1.65f))

/** A Windows mouse's dedicated side buttons follow the same route owner as Alt+Left/Right. */
@Composable
internal fun Modifier.desktopHistoryButtons(onBack: (() -> Unit)?, onForward: (() -> Unit)?): Modifier {
    if (platformKind != PlatformKind.DESKTOP) return this
    val back by rememberUpdatedState(onBack)
    val forward by rememberUpdatedState(onForward)
    return pointerInput(Unit) {
        awaitPointerEventScope {
            var goingBack: Boolean? = null
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.none { it.type == PointerType.Mouse }) continue
                val buttons = event.buttons
                if (buttons.indexOfFirstPressed() != buttons.indexOfLastPressed() || event.type == PointerEventType.Exit) {
                    goingBack = null
                    continue
                }
                if (event.type == PointerEventType.Press && goingBack == null) {
                    goingBack = when {
                        buttons.isBackPressed && back != null -> true
                        buttons.isForwardPressed && forward != null -> false
                        else -> null
                    }
                    if (goingBack != null) event.changes.forEach { it.consume() }
                } else if (event.type == PointerEventType.Release && !buttons.areAnyPressed && goingBack != null) {
                    val action = if (goingBack == true) back else forward
                    goingBack = null
                    event.changes.forEach { it.consume() }
                    action?.invoke()
                }
            }
        }
    }
}

/** Headers occupy space in the one motion column, but never own a route or a tap target. */
internal sealed interface SidebarNavigationRow {
    data class Heading(val title: String) : SidebarNavigationRow
    data class Destination(val index: Int) : SidebarNavigationRow
}

internal fun sidebarNavigationRows(headingsByDestination: List<String?>): List<SidebarNavigationRow> = buildList {
    headingsByDestination.forEachIndexed { index, heading ->
        if (heading != null) add(SidebarNavigationRow.Heading(heading))
        add(SidebarNavigationRow.Destination(index))
    }
}

@Composable
internal fun SidebarGroupLabel(title: String, modifier: Modifier = Modifier, compact: Boolean = false) {
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    if (compact) Box(modifier.fillMaxWidth().height(13.dp).semantics {
        heading()
        contentDescription = title
    }) else Text(title, modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 16.dp)
        .semantics { heading() }, style = MaterialTheme.typography.labelMedium,
        color = ink, letterSpacing = .35.sp, fontWeight = FontWeight.Medium)
}

@Composable
private fun Modifier.revealDesktopNavigationLabel(progress: State<Float>): Modifier {
    val start = if (LocalLayoutDirection.current == LayoutDirection.Ltr) -4.dp else 4.dp
    return graphicsLayer {
        alpha = progress.value.coerceIn(0f, 1f)
        translationX = start.toPx() * (1f - alpha)
    }
}

/** Groups span the full navigation canvas. Only interactive controls receive a shape. */
@Composable
private fun DesktopNavigationAction(
    title: String, icon: ImageVector, labels: State<Float>, onClick: () -> Unit,
    modifier: Modifier = Modifier, current: Boolean? = null, subtitle: String? = null,
    shortcut: String? = null, identity: Boolean = false, keyboardFocus: Boolean,
) {
    val showText by remember(labels) { derivedStateOf { labels.value > .04f } }
    val showShortcut by remember(labels) { derivedStateOf { labels.value > .80f } }
    var clippedLabel by remember(title, subtitle) { mutableStateOf(false) }
    val interactions = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    val selectedInk = if (LocalPlatformAccessibilityPreferences.current.increaseContrast) colors.onSurface else colors.primary
    val hint = listOfNotNull(title, subtitle, shortcut).joinToString(" · ")
    val shape = RoundedCornerShape(if (identity) 13.dp else 10.dp)
    Box(modifier.fillMaxWidth().clip(shape)
        .then(if (identity) Modifier.background(if (current == true) colors.primaryContainer else colors.surface) else Modifier)
        .clickable(role = Role.Button, interactionSource = interactions, indication = null, onClick = onClick)
        .motionPress(interactions, showKeyboardFocus = keyboardFocus).semantics {
            contentDescription = hint
            if (current != null) selected = current
        }, contentAlignment = Alignment.CenterStart) {
        Row(Modifier.fillMaxWidth().heightIn(min = if (identity) 50.dp else 38.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(44.dp), contentAlignment = Alignment.Center) {
                if (identity) {
                    val initial = remember(subtitle) { subtitle?.trim()?.firstOrNull()?.takeIf { it.isLetterOrDigit() }?.uppercaseChar() }
                    Box(Modifier.size(30.dp).background(colors.primaryContainer, CircleShape).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
                        if (initial != null) Text(initial.toString(), fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                            color = colors.onPrimaryContainer, maxLines = 1)
                        else Icon(icon, null, Modifier.size(17.dp), tint = colors.onPrimaryContainer)
                    }
                } else Icon(icon, null, Modifier.size(19.dp), tint = if (current == true) selectedInk else colors.onSurfaceVariant)
            }
            if (showText) {
                Column(Modifier.weight(1f).padding(end = 4.dp, top = 5.dp, bottom = 5.dp)
                    .revealDesktopNavigationLabel(labels).clearAndSetSemantics {}) {
                    Text(subtitle ?: title, color = if (current == true) selectedInk else colors.onSurface,
                        style = MaterialTheme.typography.bodyMedium.copy(letterSpacing = .05.sp),
                        fontWeight = if (current == true || subtitle != null) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                        onTextLayout = { clippedLabel = it.hasVisualOverflow })
                    if (subtitle != null) Text(title, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (shortcut != null && showShortcut) DesktopShortcutHint(shortcut,
                    Modifier.padding(end = 8.dp).revealDesktopNavigationLabel(labels))
            }
        }
        DesktopIconTooltip(hint.takeIf { !showText || subtitle != null || clippedLabel }, interactions,
            enabled = true, showOnFocus = keyboardFocus)
    }
}

@Composable
internal fun DesktopShortcutHint(label: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Text(label, modifier.clearAndSetSemantics { }
        .padding(horizontal = 5.dp, vertical = 1.dp), style = MaterialTheme.typography.labelSmall,
        color = colors.onSurfaceVariant, maxLines = 1, softWrap = false)
}

@Composable
internal fun DesktopNavigationWorkspace(
    visible: Boolean, expanded: Boolean, sidebarWidth: Dp,
    backdrop: HazeState, workspaceBackdrop: HazeState,
    wallpaper: @Composable () -> Unit, modifier: Modifier = Modifier,
    topNavigation: (@Composable () -> Unit)? = null,
    exteriorNavigation: (@Composable () -> Unit)? = null,
    localNavigation: (@Composable () -> Unit)? = null,
    navigation: @Composable (State<Float>) -> Unit, content: @Composable () -> Unit,
) {
    Box(modifier.fillMaxSize().then(if (visible) Modifier.mangaHazeSource(backdrop) else Modifier)) {
        if (platformKind != PlatformKind.DESKTOP) {
            content()
        } else {
            val motion = LocalMotionEnabled.current
            val labels = animateFloatAsState(if (expanded) 1f else 0f,
                if (motion) spring(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness) else snap(),
                label = "desktop-navigation-labels")
            val wideRail = desktopNavigationLabelWidth(LocalDensity.current.fontScale.coerceAtLeast(1f))
            if (visible) Box(Modifier.matchParentSize().mangaHazeSource(workspaceBackdrop, zIndex = -1f)
                .background(MaterialTheme.colorScheme.background)) { wallpaper() }
            val searchFocus = remember { DesktopSearchFocus() }
            val showRail = visible && exteriorNavigation == null && topNavigation == null
            // Changing the available navigation must keep the active workspace and video surface mounted.
            CompositionLocalProvider(LocalDesktopSearchFocus provides searchFocus,
                LocalDesktopExteriorNavigationActive provides (exteriorNavigation != null)) {
                Column(Modifier.fillMaxSize().padding(start = if (showRail) sidebarWidth else 0.dp).clipToBounds()) {
                    // A local bar already includes the zone picker when the exterior window is hidden.
                    if (visible && exteriorNavigation == null && localNavigation == null) topNavigation?.invoke()
                    localNavigation?.invoke()
                    Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) { MangaAdaptiveLayout(content) }
                }
            }
            exteriorNavigation?.invoke()
            if (showRail) Box(Modifier.align(Alignment.CenterStart).layout { measurable, bounds ->
                val live = DesktopNavigationRailWidth + (wideRail - DesktopNavigationRailWidth) * labels.value.coerceIn(0f, 1f)
                val width = live.roundToPx().coerceIn(bounds.minWidth, bounds.maxWidth)
                val rail = measurable.measure(bounds.copy(minWidth = width, maxWidth = width))
                layout(width, rail.height) { rail.placeRelative(0, 0) }
            }.fillMaxHeight().clipToBounds().pointerInput(Unit) {}) { navigation(labels) }
        }
    }
}


/** Same left anchor, artwork and keyboard menu for the main workspace and game library. */
@Composable
internal fun DesktopProfileNavigation(
    zones: List<DesktopZone>,
    backdrop: HazeState?,
    keyboardRequest: MutableState<Boolean>,
    compact: Boolean = false,
    dismissRequest: Int = 0,
    enabled: Boolean = true,
) {
    if (zones.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    val access = LocalPlatformAccessibilityPreferences.current
    val scale = LocalDensity.current.fontScale
    val width = if (compact) 48.dp else exteriorTriggerWidth(scale).dp - 12.dp
    val current = zones.firstOrNull { it.selected }
    val title = current?.title ?: "Kayo"
    val triggerSource = remember { MutableInteractionSource() }
    val panelSource = remember { MutableInteractionSource() }
    val trigger = remember { FocusRequester() }
    val overTrigger by triggerSource.collectIsHoveredAsState()
    val overPanel by panelSource.collectIsHoveredAsState()
    var locked by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(false) }
    var suppressed by remember { mutableStateOf(false) }
    var restore by remember { mutableStateOf(false) }
    fun dismiss() {
        locked = false
        visible = false
        suppressed = overTrigger || overPanel
    }
    LaunchedEffect(dismissRequest, enabled) {
        if (visible) dismiss()
    }
    LaunchedEffect(keyboardRequest, keyboardRequest.value) {
        if (keyboardRequest.value) {
            keyboardRequest.value = false
            if (enabled) {
                locked = true
                visible = true
                suppressed = false
            }
        }
    }
    if (restore) LaunchedEffect(Unit) {
        withFrameNanos { }
        if (enabled && !visible) trigger.requestFocus()
        restore = false
    }
    // Hover previews never move keyboard focus out of the current workspace.
    LaunchedEffect(overTrigger, overPanel, locked, enabled, access.touchExploration) {
        if (locked || !enabled || access.touchExploration) return@LaunchedEffect
        if (!overTrigger && !overPanel) {
            suppressed = false
            if (visible) {
                delay(190)
                visible = false
            }
        } else if (!visible && !suppressed) {
            delay(140)
            visible = true
        }
    }
    val motion = LocalMotionEnabled.current && !access.touchExploration && !access.increaseContrast
    val unfold = animateFloatAsState(if (visible || overTrigger && !suppressed) 1f else 0f,
        if (motion) tween(MangaMotion.Quick) else snap(), label = "zone-mark-fold")
    val rotation = animateFloatAsState(if (visible) 180f else 0f,
        if (motion) tween(MangaMotion.Quick) else snap(), label = "zone-picker-chevron")
    Box {
        MotionTextButton(onClick = {
            if (locked) dismiss() else {
                suppressed = false
                locked = true
                visible = true
            }
        }, modifier = Modifier.width(width).height(42.dp).focusRequester(trigger)
            .hoverable(triggerSource, enabled = enabled).semantics {
                contentDescription = "Kayo，当前$title，切换专区 · Alt+N"
                stateDescription = if (visible) "已展开" else "已收起"
            }, enabled = enabled, shape = RoundedCornerShape(11.dp),
            colors = ButtonDefaults.textButtonColors(
                containerColor = when {
                    visible -> colors.primary.copy(alpha = .12f)
                    overTrigger -> colors.onSurface.copy(alpha = .065f)
                    else -> Color.Transparent
                }),
            contentPadding = PaddingValues(horizontal = if (compact) 3.dp else 6.dp)) {
            Box(Modifier.size(if (compact) 26.dp else 32.dp), contentAlignment = Alignment.Center) {
                KayoMark(access.increaseContrast, unfold)
                current?.activity?.invoke()
            }
            if (!compact) {
                Spacer(Modifier.width(5.dp))
                Text(title, Modifier.weight(1f).clearAndSetSemantics { },
                    color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Outlined.ExpandMore, null, Modifier.size(if (compact) 14.dp else 16.dp)
                .graphicsLayer { rotationZ = rotation.value }, tint = colors.onSurfaceVariant)
        }
        AnchoredActionMenu(visible && enabled, zones.map { zone ->
            DesktopMenuAction(zone.title, icon = zone.icon, selected = zone.selected, onClick = zone.onOpen)
        }, ::dismiss, backdrop = backdrop, alignToStart = true, takeFocus = locked,
            panelModifier = Modifier.hoverable(panelSource), glassRole = GlassSurfaceRole.NAVIGATION,
            onKeyboardDismiss = { dismiss(); restore = true })
    }
}

/** The in-window fallback shares the exterior rail's global zones and Settings. */
@Composable
internal fun DesktopEditorialNavigation(
    zones: List<DesktopZone>,
    onOpenSettings: () -> Unit,
    update: UpdateShortcut?,
    onOpenUpdates: () -> Unit,
    backdrop: HazeState,
    keyboardRequest: MutableState<Boolean>,
    enabled: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val accessibility = LocalPlatformAccessibilityPreferences.current
    val glass = LocalDesktopLiveGlass.current && !accessibility.increaseContrast && !accessibility.reduceTransparency
    val paper = if (glass) Color.Transparent else colors.background
    var dismissZones by remember { mutableIntStateOf(0) }
    val windowControlsPresent = LocalDesktopWindowControlsPresent.current
    BoxWithConstraints(Modifier.fillMaxWidth().background(paper).semantics { paneTitle = "工作区导航" }) {
        val inset = MangaLayout.sidePadding(maxWidth)
        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val rightInset = if (windowControlsPresent) maxOf(inset, 122.dp) else inset
        val usableWidth = maxWidth - inset - rightInset
        val actionSize = if (usableWidth < 230.dp) 32.dp else 36.dp
        Row(Modifier.fillMaxWidth().heightIn(min = 53.dp).padding(start = inset, end = rightInset),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (usableWidth < 230.dp) 3.dp else 6.dp)) {
            DesktopProfileNavigation(zones, backdrop, keyboardRequest,
                compact = usableWidth < 190.dp * fontScale, dismissRequest = dismissZones, enabled = enabled)
            DesktopWindowDragArea(Modifier.weight(1f).height(41.dp))
            if (update != null && usableWidth >= 238.dp * fontScale) {
                DesktopUpdateButton(update, enabled, Modifier.size(actionSize)) {
                    dismissZones++
                    onOpenUpdates()
                }
            }
            MotionIconButton(onClick = {
                dismissZones++
                onOpenSettings()
            }, modifier = Modifier.size(actionSize), enabled = enabled, tooltip = "设置") {
                Icon(Icons.Outlined.Settings, "设置", Modifier.size(19.dp))
            }
        }
    }
}

@Composable
internal fun DesktopNavigationPane(
    labels: State<Float>, profile: ContentProfile, destinations: List<DesktopDestination>, selectedIndex: Int,
    onSelectProfile: (ContentProfile) -> Unit, onNavigate: (Int) -> Unit,
    onManageSources: (() -> Unit)?, onSearch: (() -> Unit)?, onBack: (() -> Unit)?, onForward: (() -> Unit)?,
    showHistory: Boolean, toggleLabel: String?, onToggle: () -> Unit, floating: Boolean, enabled: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val roomy by remember(labels) { derivedStateOf { labels.value > .74f } }
    val railHover = remember { MutableInteractionSource() }
    val keyboardPulse = remember { mutableIntStateOf(0) }
    var keyboardFocus by remember { mutableStateOf(true) }
    val scroll = rememberScrollState()
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val motion = LocalMotionEnabled.current
    val paper = if (LocalDesktopLiveGlass.current && !floating) colors.surfaceContainerLow.copy(alpha = .12f)
        else colors.surfaceContainerLow
    val pages = remember(destinations) { destinations.indices.filter { !destinations[it].utility } }
    val pageFocus = remember(profile, pages) { List(pages.size) { FocusRequester() } }
    val utilities = remember(destinations) { destinations.indices.filter { destinations[it].utility && !destinations[it].account } }
    val accountIndex = destinations.indexOfFirst { it.account }
    val rows = remember(destinations, pages) { sidebarNavigationRows(pages.map { destinations[it].groupHeading }) }
    val selectedRow = rows.indexOf(SidebarNavigationRow.Destination(pages.indexOf(selectedIndex)))
    val management: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val sourceTitle = if (profile == ContentProfile.ANIME) "管理片源" else "管理来源"
            if (roomy) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (onManageSources != null) {
                        DesktopUtilityAction(sourceTitle, Icons.Outlined.Source, onManageSources, Modifier.weight(1f),
                            labelled = true, keyboardFocus = keyboardFocus)
                    }
                    utilities.forEach { route ->
                        val target = destinations[route]
                        DesktopUtilityAction(target.title, target.icon, { onNavigate(route) }, Modifier.weight(1f),
                            labelled = true, current = route == selectedIndex, keyboardFocus = keyboardFocus)
                    }
                }
            } else {
                if (onManageSources != null) {
                    DesktopUtilityAction(sourceTitle, Icons.Outlined.Source, onManageSources, keyboardFocus = keyboardFocus)
                }
                utilities.forEach { route ->
                    val target = destinations[route]
                    DesktopUtilityAction(target.title, target.icon, { onNavigate(route) }, current = route == selectedIndex, keyboardFocus = keyboardFocus)
                }
            }
            if (accountIndex >= 0) {
                val account = destinations[accountIndex]
                Spacer(Modifier.height(11.dp))
                DesktopNavigationAction(account.title, account.icon, labels, { onNavigate(accountIndex) },
                    subtitle = account.accountName, current = selectedIndex == accountIndex, identity = true, keyboardFocus = keyboardFocus)
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(paper).hoverable(railHover)
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type == PointerEventType.Press && event.changes.any { it.type == PointerType.Mouse })
                        keyboardFocus = false
                }
            }
        }
        .onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyDown) {
                keyboardFocus = true
                keyboardPulse.intValue++
            }
            false
        }
        .onFocusChanged { if (it.hasFocus) keyboardPulse.intValue++ else keyboardFocus = true }.focusGroup()
        .semantics { paneTitle = "${profile.title}导航" }.motionInputGate(enabled)) {
        val pinTools = maxHeight >= 570.dp * fontScale.coerceAtMost(1.6f)
        Column(Modifier.fillMaxSize().padding(horizontal = 9.dp, vertical = 10.dp)) {
            val scopeHeader: @Composable () -> Unit = {
                // Change row structure only once the rail can show both labels and controls.
                Column(Modifier.fillMaxWidth().then(if (motion) Modifier.animateContentSize(
                    spring(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness)) else Modifier)) {
                    val toggle: @Composable () -> Unit = {
                        if (toggleLabel != null) MotionIconButton(onClick = onToggle, modifier = Modifier.size(36.dp), tooltip = toggleLabel) {
                            Icon(if (floating) Icons.Outlined.Close else Icons.Outlined.ViewSidebar, toggleLabel, Modifier.size(17.dp))
                        }
                    }
                    val historyButtons: @Composable () -> Unit = {
                        MotionIconButton(onClick = { onBack?.invoke() }, enabled = onBack != null, modifier = Modifier.size(36.dp),
                            tooltip = "后退 · Alt+←") { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "后退", Modifier.size(17.dp)) }
                        MotionIconButton(onClick = { onForward?.invoke() }, enabled = onForward != null, modifier = Modifier.size(36.dp),
                            tooltip = "前进 · Alt+→") { Icon(Icons.AutoMirrored.Outlined.ArrowForward, "前进", Modifier.size(17.dp)) }
                    }
                    if (roomy && (showHistory || toggleLabel != null)) Row(Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (showHistory) historyButtons()
                        DesktopWindowDragArea(Modifier.weight(1f).height(36.dp))
                        toggle()
                    } else if (!roomy && toggleLabel != null) Box(Modifier.align(Alignment.CenterHorizontally)) { toggle() }
                    ContentProfileSwitch(profile, onSelectProfile, onManage = null, compact = !roomy, enabled = enabled,
                        modifier = Modifier.padding(top = 5.dp, bottom = if (roomy) 9.dp else 5.dp))
                    if (!roomy && showHistory && pinTools) Column(Modifier.align(Alignment.CenterHorizontally)) {
                        historyButtons()
                    } else if (!roomy && showHistory) Box(Modifier.align(Alignment.CenterHorizontally)) {
                        var historyOpen by remember { mutableStateOf(false) }
                        MotionIconButton(onClick = { historyOpen = true }, enabled = onBack != null || onForward != null,
                            modifier = Modifier.size(36.dp), tooltip = "导航历史") {
                            Icon(Icons.Outlined.History, "导航历史", Modifier.size(17.dp))
                        }
                        DesktopActionPopup(historyOpen, listOf(
                            DesktopMenuAction("后退 · Alt+←", enabled = onBack != null, icon = Icons.AutoMirrored.Outlined.ArrowBack) {
                                onBack?.invoke()
                            },
                            DesktopMenuAction("前进 · Alt+→", enabled = onForward != null, icon = Icons.AutoMirrored.Outlined.ArrowForward) {
                                onForward?.invoke()
                            },
                        ), onDismiss = { historyOpen = false }, alignToStart = true)
                    }
                    if (onSearch != null) DesktopNavigationAction("搜索", Icons.Outlined.Search, labels, onSearch,
                        shortcut = "Ctrl+K", keyboardFocus = keyboardFocus)
                }
            }
            if (pinTools) scopeHeader()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(end = 3.dp)) {
                    if (!pinTools) scopeHeader()
                    MotionNavigationColumn(selectedRow, rows.size, selectionVisible = selectedRow >= 0) { index, bounds ->
                        when (val row = rows[index]) {
                            is SidebarNavigationRow.Heading -> SidebarGroupLabel(row.title, bounds, compact = !roomy)
                            is SidebarNavigationRow.Destination -> {
                                val route = pages[row.index]
                                val page = destinations[route]
                                DesktopNavigationAction(page.title, page.icon, labels, { onNavigate(route) },
                                    modifier = bounds.focusRequester(pageFocus[row.index])
                                        .onPreviewKeyEvent { event ->
                                            if (!enabled || event.isAltPressed || event.isCtrlPressed || event.isMetaPressed || event.isShiftPressed)
                                                return@onPreviewKeyEvent false
                                            val next = when (event.key) {
                                                Key.DirectionUp -> row.index - 1
                                                Key.DirectionDown -> row.index + 1
                                                Key.MoveHome -> 0
                                                Key.MoveEnd -> pages.lastIndex
                                                else -> return@onPreviewKeyEvent false
                                            }
                                            if (next !in pages.indices) return@onPreviewKeyEvent false
                                            if (event.type == KeyEventType.KeyDown && next != row.index) pageFocus[next].requestFocus()
                                            true
                                        }, current = selectedIndex == route, keyboardFocus = keyboardFocus)
                            }
                        }
                    }
                    if (!pinTools) management()
                }
                DesktopNavigationRailThumb(scroll, railHover, keyboardPulse)
            }
            if (pinTools) management()
        }
    }
}

@Composable
private fun DesktopUtilityAction(title: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier,
    labelled: Boolean = false, current: Boolean = false, keyboardFocus: Boolean) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val ink = if (current) colors.onPrimaryContainer else colors.onSurfaceVariant
    val shape = RoundedCornerShape(10.dp)
    Box(modifier.then(if (labelled) Modifier.heightIn(min = 44.dp) else Modifier.size(38.dp))
        .clip(shape).then(if (current) Modifier.background(colors.primaryContainer) else Modifier)
        .clickable(role = Role.Button, interactionSource = interaction, indication = null, onClick = onClick)
        .motionPress(interaction, showKeyboardFocus = keyboardFocus).semantics { contentDescription = title; selected = current }, contentAlignment = Alignment.Center) {
        Column(Modifier.padding(horizontal = 2.dp, vertical = 4.dp).clearAndSetSemantics { },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Icon(icon, null, Modifier.size(17.dp), tint = ink)
            if (labelled) Text(title, style = MaterialTheme.typography.labelSmall, color = ink,
                maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center, overflow = TextOverflow.Ellipsis)
        }
        DesktopIconTooltip(title, interaction, enabled = true, showOnFocus = keyboardFocus)
    }
}

/** Keep one real scrollbar mounted so thumb dragging is never lost during a fade. */
@Composable
private fun BoxScope.DesktopNavigationRailThumb(scroll: ScrollState, hover: MutableInteractionSource,
    keyboardPulse: State<Int>) {
    val hovered by hover.collectIsHoveredAsState()
    val active = hovered || scroll.isScrollInProgress
    val motion = LocalMotionEnabled.current
    val strongContrast = LocalPlatformAccessibilityPreferences.current.increaseContrast
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(active, keyboardPulse.value) {
        if (active || keyboardPulse.value != 0) shown = true
        if (!active && shown) {
            delay(650)
            shown = false
        }
    }
    val opacity = animateFloatAsState(if (shown || active || strongContrast) 1f else 0f,
        animationSpec = if (motion && !strongContrast) tween(MangaMotion.Quick) else snap(),
        label = "navigation-scrollbar-visibility")
    CompositionLocalProvider(LocalDesktopNavigationScrollbar provides true) {
        DesktopVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(10.dp)
            .graphicsLayer { alpha = opacity.value })
    }
}

@Composable
internal fun Modifier.desktopFieldFocusLine(focused: Boolean, accent: Color): Modifier {
    val amount = animateFloatAsState(if (focused) 1f else 0f,
        if (LocalMotionEnabled.current) tween(MangaMotion.Quick) else snap(), label = "field-focus")
    val ink = if (LocalPlatformAccessibilityPreferences.current.increaseContrast) MaterialTheme.colorScheme.onSurface else accent
    return drawBehind {
        val progress = amount.value.coerceIn(0f, 1f)
        if (progress > 0f) {
            val width = (size.width - 18.dp.toPx()).coerceAtLeast(0f) * progress
            val stroke = 2.dp.toPx()
            drawRoundRect(ink.copy(alpha = progress), Offset((size.width - width) / 2f, size.height - stroke),
                Size(width, stroke), CornerRadius(stroke / 2f))
        }
    }
}

/** The affordance changes inside its own slot, preserving caret and pointer positions. */
@Composable
internal fun DesktopFieldClear(visible: Boolean, enabled: Boolean, label: String, extent: Dp, onClick: () -> Unit) {
    val motion = LocalMotionEnabled.current
    Box(Modifier.size(extent), contentAlignment = Alignment.Center) {
        AnimatedVisibility(visible,
            enter = fadeIn(if (motion) tween(MangaMotion.Quick) else snap()) +
                scaleIn(if (motion) spring(MangaMotion.PressDamping, MangaMotion.PressStiffness) else snap(), initialScale = .82f),
            exit = fadeOut(if (motion) tween(MangaMotion.Quick) else snap()) +
                scaleOut(if (motion) tween(MangaMotion.Quick) else snap(), targetScale = .88f)) {
            MotionIconButton(onClick = onClick, enabled = enabled && visible, tooltip = label,
                modifier = Modifier.size(extent).motionInputGate(visible)) {
                Icon(Icons.Outlined.Close, label, Modifier.size(17.dp))
            }
        }
    }
}

@Composable
internal fun DesktopPageHeading(title: String, modifier: Modifier = Modifier) {
    val window = LocalMangaWindow.current
    val compact = window.shortHeight || window.width < 560.dp
    Text(title, modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface,
        fontSize = if (compact) 21.sp else 24.sp, lineHeight = if (compact) 27.sp else 31.sp, letterSpacing = (-.35f).sp,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun desktopTabContentWidth(labels: List<String>): Dp {
    val style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    val measure = rememberTextMeasurer()
    val density = LocalDensity.current
    // Font resolution can change after first layout. Retain the snapshot dependency
    // without measuring every label again on unrelated shell updates.
    val width by remember(labels, measure, density, style) {
        derivedStateOf {
            val longest = labels.maxOfOrNull { measure.measure(it, style, maxLines = 1).size.width } ?: 0
            with(density) { maxOf(48.dp, longest.toDp() + 22.dp) * labels.size }
        }
    }
    return width
}

@Composable
internal fun DesktopSectionTabs(selected: Int, labels: List<String>, onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier, minimumWidth: Dp? = null) {
    if (labels.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    val access = LocalPlatformAccessibilityPreferences.current
    val contrast = access.increaseContrast
    val minimum = minimumWidth ?: desktopTabContentWidth(labels)
    SectionTabViewport(selected, labels.size, minimum, modifier) { rail ->
        MotionTabs(selected, labels, onSelect, Modifier.width(rail), treatment = MotionTabTreatment.Soft,
            fullWidthIndicator = false, controlHeight = 34.dp, fontSize = 13.sp,
            track = Color.Transparent,
            foreground = colors.onSurface,
            muted = if (contrast) colors.onSurface else colors.onSurfaceVariant,
            indicator = if (contrast || access.reduceTransparency) colors.primaryContainer else colors.onSurface.copy(alpha = .075f),
            selectedFontWeight = FontWeight.SemiBold, unselectedFontWeight = FontWeight.Normal)
    }
}

/** Equal hit areas stay in place as pages change. A narrow pane reveals the selected cell. */
@Composable
internal fun SectionTabViewport(selected: Int, tabCount: Int, minimum: Dp, modifier: Modifier, enabled: Boolean = true,
    centerSelection: Boolean = false, content: @Composable (Dp) -> Unit) {
    if (tabCount <= 0) return
    val motion = LocalMotionEnabled.current
    BoxWithConstraints(modifier) {
        val viewport = if (constraints.hasBoundedWidth) maxWidth else minimum
        val rail = maxOf(minimum, viewport)
        val overflow = rail > viewport
        val density = LocalDensity.current
        val slot = rail / tabCount
        val index = selected.coerceIn(0, tabCount - 1)
        // Remounted tabs must show the destination in their first frame. Restoring an
        // older page's raw scroll offset before correcting it visibly jumps on resize.
        val scroll = if (centerSelection) remember(index, viewport, rail, density, tabCount) {
            val start = (slot * (index + .5f) - viewport / 2).coerceIn(0.dp, rail - viewport)
            ScrollState(with(density) { start.roundToPx() })
        } else rememberScrollState()
        if (!centerSelection && enabled && overflow) LaunchedEffect(index, viewport, rail, density, tabCount, motion, scroll.maxValue) {
            val leading = with(density) { (slot * index).roundToPx() }
            val trailing = with(density) { (slot * (index + 1) - viewport).roundToPx() }
            val target = scroll.value.coerceIn(trailing.coerceAtMost(leading), leading).coerceIn(0, scroll.maxValue)
            if (target != scroll.value) {
                if (motion) scroll.animateScrollTo(target) else scroll.scrollTo(target)
            }
        }
        val scrollable = if (overflow) Modifier.fillMaxWidth().horizontalScroll(scroll, enabled = enabled) else Modifier
        val hint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha =
            if (LocalPlatformAccessibilityPreferences.current.increaseContrast) .85f else .40f)
        val track = if (!overflow) Modifier else Modifier.drawWithContent {
            drawContent()
            // The viewport owns this mark. Its travel follows real scroll, including RTL.
            val distance = scroll.maxValue
            if (distance > 0 && distance != Int.MAX_VALUE && size.width > 0f) {
                val width = (size.width * size.width / (size.width + distance))
                    .coerceIn(minOf(18.dp.toPx(), size.width), size.width)
                val travel = size.width - width
                val x = travel * (scroll.value.toFloat() / distance).coerceIn(0f, 1f)
                val h = 1.5.dp.toPx()
                drawRoundRect(hint, Offset(if (layoutDirection == LayoutDirection.Rtl) travel - x else x, size.height - h),
                    Size(width, h), cornerRadius = CornerRadius(h / 2f))
            }
        }
        Box(track.then(scrollable).focusGroup()) {
            content(rail)
        }
    }
}

@Composable
internal fun DesktopDiscoveryHeader(
    title: String, tabLabels: List<String>, selectedTab: Int, onSelectTab: (Int) -> Unit,
    onEnterSearch: () -> Unit, navigation: @Composable () -> Unit,
    recent: @Composable () -> Unit, ranking: @Composable () -> Unit, modifier: Modifier = Modifier,
    searchInTopBar: Boolean = false,
) {
    val tabWidth = desktopTabContentWidth(tabLabels)
    BoxWithConstraints(modifier.fillMaxWidth().pointerInput(Unit) {}) {
        Column(Modifier.fillMaxWidth().padding(horizontal = MangaLayout.sidePadding(maxWidth), vertical = 4.dp)
            .semantics { paneTitle = title }) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (!searchInTopBar) navigation()
                Box(Modifier.weight(1f)) {
                    DesktopSectionTabs(selectedTab, tabLabels, onSelectTab,
                        Modifier.width(tabWidth + 8.dp), minimumWidth = tabWidth)
                }
                if (!searchInTopBar) MotionIconButton(onClick = onEnterSearch, modifier = Modifier.size(36.dp),
                    tooltip = "搜索 · Ctrl+K", glyphMotion = GlyphMotion.Search) {
                    Icon(Icons.Outlined.Search, "搜索漫画", Modifier.size(19.dp))
                }
                recent()
            }
            ranking()
        }
    }
}

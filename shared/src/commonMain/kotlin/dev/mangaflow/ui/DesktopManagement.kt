package dev.mangaflow.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionNavigationColumn
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionInputGate

/** Desktop page tools share one baseline rather than a separate floating phone capsule. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun DesktopManagementToolbar(
    title: String,
    modifier: Modifier = Modifier,
    navigation: @Composable () -> Unit = {},
    minimumToolsWidth: Dp? = null,
    horizontalInset: Dp? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val inset = horizontalInset ?: MangaLayout.sidePadding(maxWidth)
        val stacked = minimumToolsWidth?.let { maxWidth < it * fontScale } == true
        if (stacked) {
            Column(Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    navigation()
                    DesktopPageHeading(title)
                }
                // A narrower desktop still has a keyboard and a pointer. Keep every
                // tool on a complete line, with the heading and navigation anchored.
                FlowRow(Modifier.fillMaxWidth(), itemVerticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    content()
                }
            }
        } else Row(Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            navigation()
            DesktopPageHeading(title)
            content()
        }
    }
}

internal class DesktopSettingsLink(val category: Int, val title: String, val terms: String,
    val shortcutIcon: androidx.compose.ui.graphics.vector.ImageVector? = null, val open: () -> Unit)

internal val settingsCategoryNames = listOf("阅读", "外观", "数据", "应用")

internal fun matchingSettings(links: List<DesktopSettingsLink>, words: List<String>): List<DesktopSettingsLink> =
    if (words.isEmpty()) links else links.filter { link ->
        val text = settingsCategoryNames[link.category] + " " + link.title + " " + link.terms
        words.all { text.contains(it, ignoreCase = true) }
    }.sortedBy { link ->
        // The original category order breaks ties within each group.
        when {
            link.title.equals(words.singleOrNull(), ignoreCase = true) -> 0
            words.all { link.title.contains(it, ignoreCase = true) } -> 1
            else -> 2
        }
    }

@Composable
internal fun DesktopSettingsLayout(
    selected: Int,
    onSelected: (Int) -> Unit,
    topPadding: Dp,
    links: List<DesktopSettingsLink>,
    findRequest: Int,
    content: @Composable (Dp) -> Unit,
) {
    val pages = listOf("阅读" to Icons.AutoMirrored.Outlined.MenuBook, "外观" to Icons.Outlined.Palette,
        "数据" to Icons.Outlined.Storage, "应用" to Icons.Outlined.Tune)
    val labels = pages.map { it.first }
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val colors = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    val words = remember(query) { readingTerms(query) }
    val finding = words.isNotEmpty()
    val matches = if (finding) matchingSettings(links, words) else emptyList()
    var resultIndex by remember(query) { mutableIntStateOf(0) }
    val activeResult = resultIndex.coerceIn(0, matches.lastIndex.coerceAtLeast(0))
    val resultList = rememberLazyListState()
    val searchFocus = remember { FocusRequester() }
    var handledFind by remember { mutableIntStateOf(0) }
    LaunchedEffect(query, activeResult, matches.size) {
        if (matches.isNotEmpty() && resultList.layoutInfo.visibleItemsInfo.none { it.index == activeResult })
            resultList.scrollToItem(activeResult)
    }
    val focus = LocalFocusManager.current
    fun openSetting(link: DesktopSettingsLink) {
        query = ""
        focus.clearFocus()
        onSelected(link.category)
        link.open()
    }
    val inputInteraction = remember { MutableInteractionSource() }
    val focused by inputInteraction.collectIsFocusedAsState()
    val motion = LocalMotionEnabled.current
    val finderPaper = animateColorAsState(
        if (focused) colors.primary.copy(alpha = .10f) else colors.onSurface.copy(alpha = .045f),
        if (motion) tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing) else snap(),
        label = "settings-finder-focus",
    )
    val finder: @Composable () -> Unit = {
        LaunchedEffect(findRequest) {
            if (findRequest > handledFind) {
                withFrameNanos { }
                searchFocus.requestFocus()
                handledFind = findRequest
            }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 42.dp)
            .background(finderPaper.value, RoundedCornerShape(11.dp))
            .desktopFieldFocusLine(focused, colors.primary)
            .padding(start = 10.dp, end = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Search, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
            BasicTextField(query, { query = it }, Modifier.weight(1f).focusRequester(searchFocus)
                .padding(horizontal = 8.dp, vertical = 8.dp)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown || query.isBlank()) false else when (event.key) {
                        Key.Escape -> { query = ""; true }
                        Key.DirectionDown -> if (matches.isNotEmpty()) { resultIndex = (activeResult + 1).coerceAtMost(matches.lastIndex); true } else false
                        Key.DirectionUp -> if (matches.isNotEmpty()) { resultIndex = (activeResult - 1).coerceAtLeast(0); true } else false
                        Key.Enter -> matches.getOrNull(activeResult)?.let { openSetting(it); true } ?: false
                        else -> false
                    }
                }.semantics {
                    contentDescription = "查找设置，Ctrl+F"
                    if (matches.isNotEmpty()) stateDescription = "第 ${activeResult + 1} 项，共 ${matches.size} 项，${matches[activeResult].title}"
                }, singleLine = true, interactionSource = inputInteraction,
                textStyle = MaterialTheme.typography.bodySmall.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { matches.getOrNull(activeResult)?.let(::openSetting) }),
                decorationBox = { input -> Box {
                    if (query.isEmpty()) Text("查找设置", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    input()
                } })
            if (query.isNotEmpty()) DesktopFieldClear(true, true, "清空查找", 32.dp) {
                query = ""
                searchFocus.requestFocus()
            } else if (!focused) DesktopShortcutHint("Ctrl+F", Modifier.padding(end = 6.dp))
        }
    }
    val results: @Composable (Modifier) -> Unit = { modifier ->
      Box(modifier) {
        if (matches.isEmpty()) Text("没有匹配的设置", Modifier.padding(horizontal = 10.dp, vertical = 13.dp),
            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        else LazyColumn(Modifier.fillMaxWidth().padding(end = 10.dp), state = resultList) {
          itemsIndexed(matches, key = { _, link -> link.title }) { index, link ->
            val chosen = focused && activeResult == index
            MotionTextButton(onClick = { openSetting(link) }, modifier = Modifier.fillMaxWidth().semantics { this.selected = chosen },
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.textButtonColors(
                    containerColor = if (chosen) colors.primary.copy(alpha = .12f) else Color.Transparent),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp)) {
                Text(link.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurface, fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal)
                Text(labels[link.category], Modifier.padding(start = 10.dp),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
          }
        }
        if (matches.isNotEmpty()) DesktopVerticalScrollbar(resultList,
            Modifier.align(Alignment.CenterEnd).fillMaxHeight())
      }
    }
    val latestContent by rememberUpdatedState(content)
    val retainedPane = remember { movableContentOf { inset: Dp -> latestContent(inset) } }
    val latestFinder by rememberUpdatedState(finder)
    val retainedFinder = remember { movableContentOf { latestFinder() } }
    BoxWithConstraints(Modifier.fillMaxSize().padding(top = topPadding)) {
        val inset = MangaLayout.sidePadding(maxWidth)
        if (maxWidth - inset * 2 >= 660.dp * fontScale) {
            val rail = (maxWidth * .17f).coerceIn(142.dp * fontScale, 186.dp * fontScale)
            Row(Modifier.fillMaxSize().padding(horizontal = inset), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Column(Modifier.width(rail).fillMaxHeight().padding(top = 15.dp).verticalScroll(rememberScrollState())) {
                    MotionNavigationColumn(selected, labels.size, Modifier.fillMaxWidth()) { index, itemModifier ->
                        val chosen = index == selected
                        MotionTextButton(onClick = {
                            query = ""
                            onSelected(index)
                        },
                            modifier = itemModifier.fillMaxWidth().semantics { this.selected = chosen },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = if (chosen) MaterialTheme.colorScheme.primary
                                    else colors.onSurface),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)) {
                            Icon(pages[index].second, null, Modifier.size(18.dp))
                            Text(labels[index], Modifier.weight(1f).padding(start = 12.dp),
                                fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                    Text("常用", Modifier.padding(start = 8.dp, top = 24.dp, bottom = 8.dp).semantics { heading() },
                        style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                    links.forEach { link ->
                        link.shortcutIcon?.let { icon ->
                            MotionTextButton(onClick = { openSetting(link) }, modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp),
                                shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp)) {
                                Icon(icon, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                                Text(link.title, Modifier.weight(1f).padding(start = 12.dp),
                                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
                            }
                        }
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    Column(Modifier.widthIn(max = 480.dp * fontScale).fillMaxWidth().padding(horizontal = 10.dp)) {
                        retainedFinder()
                        if (finding) results(Modifier.fillMaxWidth().heightIn(max = 192.dp))
                    }
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopStart) {
                        Box(Modifier.widthIn(max = 720.dp * fontScale).fillMaxSize()) { retainedPane(10.dp) }
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxSize().padding(horizontal = inset)) {
                Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                    retainedFinder()
                    if (finding) results(Modifier.fillMaxWidth().heightIn(max = 142.dp))
                    MotionTabs(selected, labels, { index ->
                        query = ""
                        onSelected(index)
                    },
                        modifier = Modifier.fillMaxWidth(), treatment = MotionTabTreatment.Soft, controlHeight = 42.dp)
                }
                Box(Modifier.weight(1f).fillMaxWidth()) { retainedPane(4.dp) }
            }
        }
    }
}

/** Retain import/font/wallpaper composition and work when switching category; hide only its layout. */
@Composable
internal fun RetainedSettingsCategory(index: Int, selected: Int?, content: @Composable () -> Unit) {
    if (selected == null) {
        content()
        return
    }
    val visible = index == selected
    val motion = LocalMotionEnabled.current
    val arrival = animateFloatAsState(if (visible) 1f else 0f,
        if (motion && visible) tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing) else snap(),
        label = "active-settings-arrival")
    Box(Modifier.fillMaxWidth().motionInputGate(visible).layout { measurable, bounds ->
            if (!visible) {
                layout(bounds.minWidth, 0) {}
            } else {
                val body = measurable.measure(bounds.copy(minHeight = 0))
                // Only the selected category paints; its previous neighbour keeps its state
                // without drawing text underneath the incoming settings.
                layout(body.width, body.height) {
                    body.placeRelativeWithLayer(0, 0) {
                        val progress = if (motion) arrival.value else 1f
                        alpha = .87f + .13f * progress
                        translationY = 4.dp.toPx() * (1f - progress)
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    }
                }
            }
        }) { content() }
}

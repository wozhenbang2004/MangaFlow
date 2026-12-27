package dev.mangaflow.ui

import dev.mangaflow.platform.*

import dev.mangaflow.ui.platform.*

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import dev.mangaflow.typography.MangaFontScene
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaMetric
import dev.mangaflow.data.ReviewProviders
import kotlinx.coroutines.delay
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** A single metadata stream feeds every representation of the same manga. */
internal data class MangaMetricState(
    val values: StateFlow<Map<String, List<MangaMetric>>> = MutableStateFlow(emptyMap()),
    val request: (Manga) -> Unit = {},
    val release: (String) -> Unit = {},
)

internal val LocalMangaMetrics = compositionLocalOf { MangaMetricState() }
internal val LocalMangaMetricsVisible = compositionLocalOf { true }

/** Subscribe at the score's own scope; another book's response must not redraw the app. */
@Composable
internal fun observedMangaMetrics(manga: Manga, requestDelay: Long = 180L): List<MangaMetric> {
    val state = LocalMangaMetrics.current
    if (!LocalMangaMetricsVisible.current) {
        // Keep the last ink during an exit transition without holding a provider lease.
        return remember(state, manga.id) { state.values.value[manga.id].orEmpty() }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return key(state, manga.id) {
        LaunchedEffect(manga, lifecycle, requestDelay) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                delay(requestDelay)
                state.request(manga)
                try { awaitCancellation() } finally { state.release(manga.id) }
            }
        }
        // The first frame of a recycled cell belongs to this work, even before collection starts.
        val updates = remember { state.values.map { it[manga.id].orEmpty() }.distinctUntilChanged() }
        val initial = remember { state.values.value[manga.id].orEmpty() }
        updates.collectAsStateWithLifecycle(initialValue = initial).value
    }
}

private data class MetricToken(
    val value: String,
    val fullValue: String,
    val description: String,
    val sourceId: String,
    val popularity: Long? = null,
)

private data class StackedMetric(val token: MetricToken, val leftPx: Int, val widthPx: Int,
    val clipStartPx: Int, val markSize: Dp)

/** One metadata line: width-fitting values followed by actual, unbacked source marks. */
@Composable
internal fun MangaMetricBadges(
    manga: Manga,
    modifier: Modifier = Modifier,
    foreground: Color = MaterialTheme.colorScheme.onSurface,
    heatLabel: String = "热",
    compact: Boolean = false,
    maxScores: Int = Int.MAX_VALUE,
    showMore: Boolean = !compact,
    plain: Boolean = false,
    valueSize: TextUnit? = null,
    periodHeat: Boolean = false,
    wrapSearchValues: Boolean = false,
    protectSearchHeat: Boolean = false,
    onExpand: (() -> Unit)? = null,
) {
    SourceMetricBadges(
        identity = manga.id,
        metrics = observedMangaMetrics(manga),
        modifier = modifier,
        foreground = foreground,
        heatLabel = heatLabel,
        compact = compact,
        maxScores = maxScores,
        showMore = showMore,
        plain = plain,
        valueSize = valueSize,
        popularity = manga.popularity,
        totalPopularity = manga.totalPopularity,
        periodHeat = periodHeat || manga.rank != null,
        wrapSearchValues = wrapSearchValues,
        protectSearchHeat = protectSearchHeat,
        onExpand = onExpand,
    )
}

/** Manga and anime share the same measured values, source-mark stack and disclosure. */
@Composable
internal fun SourceMetricBadges(
    identity: String,
    metrics: List<MangaMetric>,
    modifier: Modifier = Modifier,
    foreground: Color = MaterialTheme.colorScheme.onSurface,
    heatLabel: String = "热",
    compact: Boolean = false,
    maxScores: Int = Int.MAX_VALUE,
    showMore: Boolean = !compact,
    plain: Boolean = false,
    valueSize: TextUnit? = null,
    popularity: Long? = null,
    totalPopularity: Long? = null,
    periodHeat: Boolean = false,
    sourceOrder: List<String> = emptyList(),
    wrapSearchValues: Boolean = false,
    protectSearchHeat: Boolean = false,
    onExpand: (() -> Unit)? = null,
) {
    val fan = LocalMetricSourceFan.current
    val anchorKey = remember(identity) { Any() }
    DisposableEffect(fan, anchorKey) {
        onDispose { if (fan != null && fan.request?.key === anchorKey) fan.clear() }
    }
    val ownFan by remember(fan, anchorKey) { derivedStateOf {
        fan?.request?.takeIf { it.key === anchorKey }
    } }
    val displayedMetrics = ownFan?.metrics ?: metrics
    val heat = if (periodHeat) popularity
        else totalPopularity ?: displayedMetrics.firstOrNull { it.sourceId == "copy" }?.popularity ?: popularity
    val heatToken = remember(heat, heatLabel) {
        heat?.let { MetricToken(metricCount(it), metricCount(it), "$heatLabel $it", "copy", popularity = it) }
    }
    val scores = remember(displayedMetrics, compact, sourceOrder) { displayedMetrics.filter { it.score?.let { value -> value.isFinite() && value > 0 } == true }
        .sortedWith(compareBy<MangaMetric> { sourceOrder.indexOf(it.sourceId).takeIf { index -> index >= 0 } ?: sourceOrder.size }
            .thenBy { ReviewProviders.order(it.sourceId) }).map { metric ->
            val score = requireNotNull(metric.score)
            val nativeScore = metricScore(score) +
                (if (metric.scoreScale > 0 && (!compact || metric.scoreScale != 10)) "/${metric.scoreScale}" else "")
            MetricToken(nativeScore, metricScore(score) + (if (metric.scoreScale > 0) "/${metric.scoreScale}" else ""),
                "${metric.name}，${metric.scoreLabel}${metricScore(score)} 分" +
                    (if (metric.scoreScale > 0) "，满分 ${metric.scoreScale}" else "，原站满分未知") +
                    (metric.ratingCount?.let { "，$it 人评分" } ?: ""), metric.sourceId)
        } }
    val textStyle = mangaMetricValueStyle(valueSize ?: 12.sp)
    if (wrapSearchValues) {
        SearchMetricGroups(listOfNotNull(heatToken) + scores, modifier, foreground, textStyle)
        return
    }
    val unitFamily = mangaFontFamily(MangaFontScene.INTERFACE)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val tokenPadding = with(density) { (if (plain) 0.dp else 2.dp).roundToPx().toFloat() }
    val innerGap = with(density) { 3.dp.roundToPx().toFloat() }
    val groupGap = if (compact) 8.dp else 11.dp
    val outerGap = with(density) { groupGap.roundToPx().toFloat() }
    val fontScale = density.fontScale.coerceAtLeast(1f)
    val sourceWidth = metricSourceWidth()
    val sourceWidths = remember(scores, sourceWidth) { scores.associate { it.sourceId to sourceWidth } }
    val heatSeparation = with(density) { 5.dp.toPx() }
    val heatMarkSize = 14.dp * fontScale
    val heatMarkWidth = with(density) { heatMarkSize.roundToPx().toFloat() }
    val lineHeight = 22.dp * fontScale
    fun tokenWidth(token: MetricToken): Float {
        val sourceWidth = if (token.sourceId == "copy") heatMarkWidth else with(density) { requireNotNull(sourceWidths[token.sourceId]).toPx() }
        return sourceWidth + innerGap + measurer.measure(metricValueText(token.value, textStyle.fontSize, unitFamily = unitFamily), textStyle, maxLines = 1).size.width + tokenPadding * 2f
    }
    if (heatToken == null && scores.isEmpty()) return

    val showOverflow = compact || showMore
    val interaction = remember(identity) { MutableInteractionSource() }
    val stackAnchor = remember(identity) { PopupAnchor() }
    BoxWithConstraints(modifier) {
        val availableWidth = with(density) { maxWidth.roundToPx() }
        val opened = ownFan
        if (opened != null) DisposableEffect(opened, availableWidth, density.fontScale) {
            onDispose { if (fan != null && fan.request === opened) fan.clear() }
        }
        val narrow = compact && maxWidth < 120.dp * fontScale
        val scoreLimit = maxScores.coerceIn(0, scores.size)
        val fittedHeatMark = minOf(heatMarkWidth, availableWidth * .20f).coerceAtLeast(0f)
        val heatTextRoom = (availableWidth - fittedHeatMark - innerGap - tokenPadding * 2f - 1f).coerceAtLeast(1f)
        // Compact only the displayed decimal unit; retain the full native value in semantics/details.
        val fittedHeat = heatToken?.let { token ->
            if (measurer.measure(metricValueText(token.value, textStyle.fontSize, unitFamily = unitFamily), textStyle, maxLines = 1).size.width > heatTextRoom)
                token.copy(value = token.value.replace(Regex("\\.[0-9]+(?=[万亿]$)"), ""))
            else token
        }
        val heatStyle = textStyle
        val fullHeatWidth = fittedHeat?.let { fittedHeatMark + innerGap + tokenPadding * 2f +
            measurer.measure(metricValueText(it.value, heatStyle.fontSize, unitFamily = unitFamily), heatStyle, maxLines = 1).size.width } ?: 0f
        val showHeatValue = !protectSearchHeat || fullHeatWidth <= availableWidth
        val heatWidth = if (showHeatValue) fullHeatWidth else fittedHeatMark + tokenPadding * 2f
        val widths = remember(scores, textStyle, unitFamily, density, tokenPadding, innerGap, sourceWidths, heatMarkWidth, measurer) {
            scores.map(::tokenWidth)
        }
        val baseStackSize = if (narrow) 12.dp else 15.dp
        val baseStackWidth = with(density) { (baseStackSize * 1.25f * fontScale).roundToPx() }
        fun stackFor(start: Int, room: Float): List<StackedMetric> {
            if (!showOverflow) return emptyList()
            val hidden = scores.drop(start).distinctBy { it.sourceId }
            if (hidden.isEmpty() || room < with(density) { (8.dp * fontScale).toPx() }) return emptyList()
            val peek = with(density) { (3.5.dp * fontScale).toPx() }
            if (room < baseStackWidth * .8f + peek * (hidden.size - 1)) return emptyList()
            // Reserve a visible edge for every rear mark before sizing the front mark.
            val rearSpace = minOf(peek * (hidden.size - 1), room * .45f)
            val width = minOf(baseStackWidth, (room - rearSpace).toInt()).coerceAtLeast(1)
            val markSize = baseStackSize * (width.toFloat() / baseStackWidth.coerceAtLeast(1))
            val step = if (hidden.size == 1) 0f else
                minOf(width * .55f, (room - width) / (hidden.size - 1)).coerceAtLeast(0f)
            val seam = with(density) { (.5.dp * fontScale).roundToPx() }
            return hidden.mapIndexed { index, token ->
                val left = (index * step).toInt()
                val previousEnd = ((index - 1) * step).toInt() + width
                StackedMetric(token, left, width,
                    if (index == 0) 0 else (previousEnd - left + seam).coerceAtMost(width), markSize)
            }
        }
        var count = scoreLimit
        var stack = emptyList<StackedMetric>()
        while (true) {
            val groups = count + if (heatToken != null) 1 else 0
            val fullWidth = heatWidth + widths.take(count).sum() + outerGap * (groups - 1).coerceAtLeast(0) +
                if (heatToken != null && count > 0) heatSeparation else 0f
            val room = availableWidth - fullWidth - (if (groups > 0) outerGap else 0f) -
                (if (heatToken != null && count == 0) heatSeparation else 0f)
            stack = if (count < scores.size) stackFor(count, room) else emptyList()
            if (fullWidth <= availableWidth && (count == scores.size || !showOverflow || stack.isNotEmpty())) break
            if (count == 0) break
            count--
        }
        val disclose = onExpand
        val expandStack = onExpand?.let { details ->
            {
                val bounds = stackAnchor.bounds()
                if (fan != null && stack.isNotEmpty() && bounds != null) {
                    fan.open(MetricSourceFanRequest(anchorKey, displayedMetrics, bounds,
                        stack.map { item ->
                            MetricSourceFanItem(item.token.sourceId, item.token.fullValue, item.token.description,
                                item.leftPx, item.widthPx, item.clipStartPx, item.markSize)
                        }, lineHeight, foreground, details))
                } else details()
            }
        }
        if (heatToken == null && count == 0 && stack.isEmpty()) return@BoxWithConstraints
        Row(Modifier.fillMaxWidth().heightIn(min = lineHeight)
            .then(if (disclose != null) Modifier.clickable(interactionSource = interaction, indication = null,
                role = Role.Button, onClickLabel = "查看完整来源评分", onClick = disclose) else Modifier)
            .semantics(mergeDescendants = true) { },
            horizontalArrangement = Arrangement.spacedBy(groupGap), verticalAlignment = Alignment.CenterVertically) {
            fittedHeat?.let {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MetricBadge(it, foreground, heatStyle, plain, compact,
                        heatIconSize = with(density) { fittedHeatMark.toDp() }, showValue = showHeatValue)
                    if (count > 0 || stack.isNotEmpty())
                        androidx.compose.foundation.layout.Spacer(Modifier.width(with(density) { heatSeparation.toDp() }))
                }
            }
            scores.take(count).forEach {
                MetricBadge(it, if (compact) foreground.copy(alpha = .76f) else foreground,
                    textStyle, plain, compact)
            }
            if (stack.isNotEmpty()) MetricSourceStack(stack, foreground, lineHeight,
                Modifier.then(if (expandStack != null) Modifier.clickable(
                    interactionSource = remember(identity) { MutableInteractionSource() }, indication = null,
                    role = Role.Button, onClickLabel = "展开其余来源评分", onClick = expandStack)
                    .clearAndSetSemantics {
                        contentDescription = stack.joinToString("；") { it.token.description }
                        role = Role.Button
                        onClick("展开其余来源评分") { expandStack(); true }
                    } else Modifier)
                    .then(if (fan != null && expandStack != null) stackAnchor.modifier else Modifier)
                    .graphicsLayer {
                        val request = fan?.request
                        alpha = if (request != null && request.key === anchorKey && request.popupOrigin != null) 0f else 1f
                    })
        }
    }
}

/** Android search rows wrap whole source/value groups instead of clipping score digits. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchMetricGroups(tokens: List<MetricToken>, modifier: Modifier, ink: Color, style: TextStyle) {
    if (tokens.isEmpty()) return
    val measurer = rememberTextMeasurer()
    val family = mangaFontFamily(MangaFontScene.INTERFACE)
    val density = LocalDensity.current
    val heatMark = 14.dp * density.fontScale.coerceAtLeast(1f)
    val sourceMark = metricSourceWidth()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val available = constraints.maxWidth
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (token in tokens) {
                val heat = token.popularity != null
                val flame = token.sourceId == "copy"
                fun valueWidth(value: String): Int = measurer.measure(
                    metricValueText(value, style.fontSize, unitFamily = family),
                    style, maxLines = 1, softWrap = false).size.width
                val gapPx = with(density) { 3.dp.roundToPx() }
                val markPx = with(density) { (if (flame) heatMark else sourceMark).roundToPx() }
                val rawWidth = valueWidth(token.value)
                val fittedMark = if (heat && rawWidth + markPx + gapPx > available)
                    minOf(markPx, maxOf(with(density) { 8.dp.roundToPx() }, (available * .20f).toInt()), available)
                    else markPx
                // Keep the existing compact heat notation if a complete line can still fit.
                val shortened = if (heat && rawWidth + fittedMark + gapPx > available) token.copy(
                    value = token.value.replace(Regex("\\.[0-9]+(?=[万亿]$)"), "")) else token
                val shortenedWidth = if (shortened == token) rawWidth else valueWidth(shortened.value)
                val inlineWidth = shortenedWidth + fittedMark + gapPx
                val inline = inlineWidth <= available
                val shown = if (!inline && rawWidth <= available) token else shortened
                val shownWidth = if (shown == token) rawWidth else shortenedWidth
                // At unusually large type, keep source and score together rather than showing an orphan number.
                val stacked = !inline && maxOf(shownWidth, fittedMark) <= available
                val width = if (inline) inlineWidth else if (stacked) maxOf(shownWidth, fittedMark) else fittedMark
                MetricBadge(shown, ink, style, plain = true, compact = true,
                    modifier = if (width <= available) Modifier.width(with(density) { width.toDp() }) else Modifier,
                    heatIconSize = if (flame) with(density) { fittedMark.toDp() } else null,
                    showValue = inline || stacked, stackValue = stacked)
            }
        }
    }
}

/** Front mark is complete; rear marks peek through transparent cutouts, never a painted plate. */
@Composable
private fun MetricSourceStack(items: List<StackedMetric>, foreground: Color, height: Dp,
    modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val width = with(density) { (items.last().leftPx + items.last().widthPx).toDp() }
    val onDark = foreground.luminance() > .5f
    Box(modifier.width(width).height(height)) {
        items.indices.reversed().forEach { index ->
            val item = items[index]
            ReviewSourceMark(item.token.sourceId,
                Modifier.offset { IntOffset(item.leftPx, 0) }
                    .width(with(density) { item.widthPx.toDp() }).height(height)
                    .drawWithContent {
                        if (layoutDirection == LayoutDirection.Ltr) clipRect(left = item.clipStartPx.toFloat()) {
                            this@drawWithContent.drawContent()
                        } else clipRect(right = size.width - item.clipStartPx) { this@drawWithContent.drawContent() }
                    },
                size = item.markSize, onDark = onDark,
                alignment = if (index == 0) Alignment.Center else Alignment.CenterEnd)
        }
    }
}

@Composable
private fun MetricBadge(
    token: MetricToken,
    foreground: Color,
    textStyle: TextStyle,
    plain: Boolean,
    compact: Boolean,
    modifier: Modifier = Modifier,
    heatIconSize: Dp? = null,
    showValue: Boolean = true,
    stackValue: Boolean = false,
) {
    val onDark = foreground.luminance() > .5f
    val group = modifier.semantics(mergeDescendants = true) { contentDescription = token.description }
        .padding(horizontal = if (plain) 0.dp else 2.dp)
    val mark: @Composable () -> Unit = {
        if (token.sourceId == "copy") {
            val size = heatIconSize ?: 14.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            MangaHeatFlame(token.popularity ?: 0L,
                Modifier.size(width = size, height = size * (16f / 14f)), onDark = onDark)
        } else ReviewSourceMark(token.sourceId, Modifier.width(metricSourceWidth()), size = 15.dp, onDark = onDark)
    }
    val value: @Composable () -> Unit = {
        if (showValue) Text(metricValueText(token.value, textStyle.fontSize, foreground.copy(alpha = foreground.alpha * .56f),
                unitFamily = mangaFontFamily(MangaFontScene.INTERFACE)),
            color = foreground.copy(alpha = foreground.alpha * .90f), style = textStyle,
            maxLines = 1, softWrap = false)
    }
    if (stackValue) Column(group, horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        mark()
        value()
    } else Row(group, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        mark()
        value()
    }
}

/** Measure and render the same native value; denominators are visually secondary. */
private fun metricValueText(value: String, size: TextUnit, denominator: Color = Color.Unspecified,
    unitFamily: FontFamily? = null) =
    buildAnnotatedString {
        val slash = value.indexOf('/')
        if (slash < 0) append(value) else {
            append(value.substring(0, slash))
            withStyle(SpanStyle(fontSize = (size.value * .74f).coerceAtLeast(12f).sp, fontWeight = FontWeight.Normal, color = denominator)) {
                append(value.substring(slash))
            }
        }
        if (unitFamily != null) value.forEachIndexed { index, character ->
            if (character == '万' || character == '亿')
                addStyle(SpanStyle(fontFamily = unitFamily), index, index + 1)
        }
    }

@Composable
private fun metricSourceWidth(): Dp = reviewSourceMarkWidth(15.dp, LocalDensity.current.fontScale)

private fun metricScore(value: Double): String =
    if (value == value.toInt().toDouble()) value.toInt().toString() else formatDecimal(value, 1)

private fun metricCount(value: Long): String = when {
    value >= 100_000_000 -> formatDecimal(value / 100_000_000.0, 1) + "亿"
    value >= 10_000 -> formatDecimal(value / 10_000.0, 1) + "万"
    else -> value.toString()
}

package dev.mangaflow.anime.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import coil3.Image
import coil3.request.ImageRequest
import dev.mangaflow.anime.*
import dev.mangaflow.anime.sources.BANGUMI_PROVIDER
import dev.mangaflow.anime.sources.DOUBAN_PROVIDER
import dev.mangaflow.anime.sources.AnimeHttp
import dev.mangaflow.anime.sources.lanerc.lanercArtworkUrl
import dev.mangaflow.experience.sourceNetwork
import dev.mangaflow.net.DownloadCategory
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import dev.mangaflow.platform.normalizeNfkc
import dev.mangaflow.ui.FeaturedCoverColors
import dev.chrisbanes.haze.glass.LocalGlassAccessibilitySettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import dev.mangaflow.ui.mangaFontFamily
import dev.mangaflow.typography.MangaFontScene
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.DesktopFloatingSurface
import dev.mangaflow.ui.GlassSurfaceRole
import dev.mangaflow.ui.LiquidGlassSurface
import dev.mangaflow.ui.SectionTabViewport
import dev.mangaflow.ui.rememberBrowseTabInk
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.MotionTabTreatment
import dev.mangaflow.ui.motion.motionInputGate
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion

internal fun animeEpisodeNumber(value: Double): String =
    if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()

private val episodeOrdinalTitle = Regex("""(?:第|EP(?:ISODE)?\.?)?([0-9]+(?:\.[0-9]+)?)(?:集|话|話)?""",
    RegexOption.IGNORE_CASE)

private val namedEpisodeNumber = Regex("""(?:第|ep(?:isode)?\.?|特别篇|片头|片尾|预告|其他|^#?)([0-9]+(?:\.[0-9]+)?)(?=$|[集话話:·、(-])""")

private val scopedEpisodeNumber = Regex("""^(正片|特别篇|sp|片头|op|片尾|ed|预告|pv|其他)第?([0-9]+(?:\.[0-9]+)?)(?:集|话|話)?(?=$|[:·、(-])""")

/** A numeric lookup uses the displayed number, never the provider's synthetic row index. */
internal class AnimeEpisodeLookup(episodes: List<AnimeEpisode>) {
    private class Row(val episode: AnimeEpisode, val text: String, val kind: AnimeEpisodeKind)
    private fun compact(text: String) = normalizeNfkc(text).filterNot(Char::isWhitespace).lowercase()
    private fun kind(prefix: String) = when (prefix) {
        "正片" -> AnimeEpisodeKind.MAIN
        "特别篇", "sp" -> AnimeEpisodeKind.SPECIAL
        "片头", "op" -> AnimeEpisodeKind.OPENING
        "片尾", "ed" -> AnimeEpisodeKind.ENDING
        "预告", "pv" -> AnimeEpisodeKind.TRAILER
        else -> AnimeEpisodeKind.OTHER
    }
    // Built with the text index off the UI thread. Preserve all equal ordinals so Enter
    // cannot choose a regular episode when the user may have meant a special.
    private val numbered = mutableMapOf<Double, MutableList<Row>>()
    private val rows = episodes.map { episode ->
        val label = compact(animeEpisodeLabel(episode))
        val title = compact(episode.title)
        val scoped = scopedEpisodeNumber.find(label)
        val number = (scoped?.groupValues?.get(2) ?: namedEpisodeNumber.find(label)?.groupValues?.get(1))
            ?.toDoubleOrNull()?.takeIf { it.isFinite() }
        val row = Row(episode, "$label\n$title", scoped?.let { kind(it.groupValues[1]) } ?: episode.kind)
        if (number != null) numbered.getOrPut(number) { mutableListOf() }.add(row)
        row
    }
    fun find(query: String): List<AnimeEpisode> {
        val term = compact(query)
        val scoped = scopedEpisodeNumber.matchEntire(term)
        val number = (scoped?.groupValues?.get(2) ?: episodeOrdinalTitle.matchEntire(term)?.groupValues?.get(1))
            ?.toDoubleOrNull()
        if (number != null) {
            val requested = scoped?.let { kind(it.groupValues[1]) }
            return numbered[number].orEmpty().mapNotNull { row ->
                row.episode.takeIf { requested == null || row.kind == requested }
            }
        }
        return rows.mapNotNull { row -> row.episode.takeIf { term in row.text } }
    }
}

/** Build only on demand and keep the same catalogue identity during query edits or width changes. */
@Composable
internal fun rememberAnimeEpisodeLookup(episodes: List<AnimeEpisode>, enabled: Boolean): AnimeEpisodeLookup? {
    var lookup by remember(episodes) { mutableStateOf<AnimeEpisodeLookup?>(null) }
    if (enabled && lookup == null && episodes.isNotEmpty()) LaunchedEffect(episodes) {
        lookup = withContext(Dispatchers.Default) { AnimeEpisodeLookup(episodes) }
    }
    return lookup
}

/** Discard an ordinal alias only when it describes this exact numbered episode. */
internal fun animeEpisodeSubtitle(episode: AnimeEpisode): String? {
    val title = episode.title.trim().ifEmpty { return null }
    val compact = title.filterNot(Char::isWhitespace)
    if (compact == animeEpisodeLabel(episode).filterNot(Char::isWhitespace)) return null
    if (episode.kind == AnimeEpisodeKind.MAIN &&
        episodeOrdinalTitle.matchEntire(compact)?.groupValues?.get(1)?.toDoubleOrNull() == episode.number) return null
    return title
}

internal fun animeEpisodeLabel(episode: AnimeEpisode): String =
    if (episode.subjectId.startsWith("native:") || episode.subjectId.startsWith("douban:") &&
        episode.kind == AnimeEpisodeKind.OTHER && episode.number <= 0.0 && episode.metadataEpisodeId == null)
        episode.title.ifBlank { "来源剧集" }
    else when (episode.kind) {
    AnimeEpisodeKind.MAIN -> "第 " + animeEpisodeNumber(episode.number) + " 集"
    AnimeEpisodeKind.SPECIAL -> "特别篇 " + animeEpisodeNumber(episode.number)
    AnimeEpisodeKind.OPENING -> "片头 " + animeEpisodeNumber(episode.number)
    AnimeEpisodeKind.ENDING -> "片尾 " + animeEpisodeNumber(episode.number)
    AnimeEpisodeKind.TRAILER -> "预告 " + animeEpisodeNumber(episode.number)
    AnimeEpisodeKind.OTHER -> "其他 " + animeEpisodeNumber(episode.number)
}

internal fun animeStatusLabel(status: AnimeWatchStatus?): String = when (status) {
    AnimeWatchStatus.WISH -> "想看"
    AnimeWatchStatus.WATCHING -> "在看"
    AnimeWatchStatus.COMPLETED -> "看过"
    AnimeWatchStatus.ON_HOLD -> "搁置"
    AnimeWatchStatus.DROPPED -> "弃番"
    null -> "未追番"
}

internal fun animeSourceName(id: String): String = when (id) {
    DOUBAN_PROVIDER, "anime-lanerc-douban", "douban" -> "豆瓣"
    "anime-tvtfun" -> "TvTFun"
    "anime-age" -> "AGE 动漫"
    "anime-girigiri" -> "GiriGiriLove"
    "anime-lmm" -> "LMM 动漫"
    else -> id.removePrefix("anime-")
}

internal fun animeSourceName(id: String, state: AnimeScreenState): String =
    state.sourceExtensions.firstOrNull { it.id == id }?.name
        ?: state.sourceResults.firstOrNull { it.providerId == id }?.name
        ?: animeSourceName(id)

internal fun animeProviderName(id: String): String = when (id) {
    DOUBAN_PROVIDER, "anime-lanerc-douban", "douban" -> "豆瓣"
    "anime-bangumi", "bangumi" -> "Bangumi"
    "anime-anilist", "anilist" -> "AniList"
    else -> id
}

internal fun animeTime(milliseconds: Long): String {
    if (milliseconds < 0L) return "--:--"
    val seconds = milliseconds / 1000L
    val minutes = seconds / 60L
    return if (minutes >= 60L) (minutes / 60L).toString() + ":" +
        (minutes % 60L).toString().padStart(2, '0') + ":" + (seconds % 60L).toString().padStart(2, '0')
    else minutes.toString() + ":" + (seconds % 60L).toString().padStart(2, '0')
}

internal fun animePosterSourceId(subject: AnimeSubject): String? = subject.externalIds["native-source"] ?: when {
    subject.canonicalDoubanId() != null -> DOUBAN_PROVIDER
    subject.canonicalBangumiId() != null -> BANGUMI_PROVIDER
    else -> null
}

internal fun ImageRequest.Builder.animeArtwork(url: String, sourceId: String?): ImageRequest.Builder {
    val imageUrl = sourceId?.let { lanercArtworkUrl(it, url) } ?: url
    data(imageUrl)
    if (sourceId != null) sourceNetwork(sourceId, DownloadCategory.ANIME)
    val host = imageUrl.toHttpUrlOrNull()?.takeIf { it.isHttps }?.host
    if (sourceId in setOf(DOUBAN_PROVIDER, "anime-lanerc-douban", "anime-lanerc-lanerc") &&
        (host == "doubanio.com" || host?.endsWith(".doubanio.com") == true)) {
        httpHeaders(NetworkHeaders.Builder().apply {
            set("Referer", "https://movie.douban.com/")
            set("User-Agent", AnimeHttp.USER_AGENT)
        }.build())
    }
    return this
}

/** A programme title keeps its own typeface in the catalogue, library and search results. */
@Composable
internal fun animeWorkTitleStyle(large: Boolean = false): TextStyle =
    MaterialTheme.typography.titleMedium.copy(
        fontFamily = mangaFontFamily(MangaFontScene.WORK_TITLE), fontWeight = FontWeight.SemiBold,
        fontSize = if (large) 21.sp else 17.sp, lineHeight = if (large) 27.sp else 23.sp,
        letterSpacing = (-.2f).sp, lineBreak = LineBreak.Heading,
    )

/** Reuse the bounded hero decode, keyed with its source because two providers may share a URL. */
@Composable
internal fun rememberAnimePosterTint(url: String, source: String?, image: Image?): Color? {
    val access = LocalGlassAccessibilitySettings.current
    if (url.isBlank() || access.reduceTransparency || access.increaseContrast) return null
    val identity = remember(source, url) { "anime:${source.orEmpty()}\n$url" }
    var hue by remember(identity) { mutableStateOf(FeaturedCoverColors.get(identity)) }
    LaunchedEffect(identity, image) {
        if (hue == null && image != null) hue = withContext(Dispatchers.Default) {
            FeaturedCoverColors.extract(identity, image)
        }
    }
    return hue
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AnimeSubjectRow(
    subject: AnimeSubject,
    subtitle: String,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit,
    supporting: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    ratings: (@Composable () -> Unit)? = null,
    onOpenLabel: String = "查看详情",
    loadArtwork: Boolean = true,
    onLongClick: (() -> Unit)? = null,
) {
    val interaction = remember(subject.id) { MutableInteractionSource() }
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
        .motionPress(interaction, pressedScale = .99f)
        .combinedClickable(interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = onOpenLabel, onClick = onOpen,
            onLongClickLabel = if (onLongClick != null) "番剧操作" else null, onLongClick = onLongClick)
        .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        AnimePoster(subject, Modifier.size(56.dp, 84.dp), loadArtwork = loadArtwork)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(subject.title, style = animeWorkTitleStyle(),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            ratings?.invoke()
            if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            supporting?.invoke()
        }
        if (trailing != null) trailing()
    }
}

/** The existing frosted shell stays, with a readable body over moving video and captions. */
@Composable
internal fun AnimePanelSurface(
    backdrop: HazeState,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val body: @Composable () -> Unit = {
        Box(Modifier.fillMaxWidth(), propagateMinConstraints = true, content = content)
    }
    if (platformKind == PlatformKind.DESKTOP) {
        DesktopFloatingSurface(modifier, backdrop = backdrop, content = body)
    } else LiquidGlassSurface(backdrop, modifier, cornerRadius = cornerRadius,
        role = GlassSurfaceRole.PANEL, softCard = true, preferSource = true) { body() }
}

/** Equal targets use the widest *rendered* label in either weight. In particular, a
 * numeric episode range is substantially narrower than the same number of ideographs. */
@Composable
internal fun animeTabWidth(labels: List<String>, size: TextUnit = 13.sp, padding: Dp = 10.dp): Dp {
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val sample = remember(labels) {
        if (labels.size <= 20) labels else labels.take(8) + labels.takeLast(8) + labels.maxBy { it.length }
    }
    val cells = rememberBrowseTabInk(sample, size)
    val ink = cells.ink.maxOfOrNull { it.width } ?: 0.dp
    return maxOf(44.dp, ink.coerceAtMost(112.dp * scale) + padding) * labels.size
}

/** Ovio's stationary hit cells, kept readable when a source supplies many long category names. */
@Composable
internal fun AnimeChoiceStrip(
    labels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = true,
) {
    if (labels.isEmpty()) return
    val index = selected.coerceIn(labels.indices)
    SectionTabViewport(index, labels.size, animeTabWidth(labels),
        modifier.fillMaxWidth().motionInputGate(active), enabled = active) { width ->
        MotionTabs(index, labels, onSelect = onSelect, modifier = Modifier.width(width),
            controlHeight = 44.dp, treatment = MotionTabTreatment.Soft, enabled = active,
            fullWidthIndicator = true, selectionVisible = selected in labels.indices, tooltips = labels,
            selectedFontWeight = FontWeight.SemiBold, unselectedFontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun AnimeMessage(
    title: String,
    detail: String? = null,
    modifier: Modifier = Modifier,
    action: String? = null,
    icon: ImageVector = Icons.Outlined.Tv,
    onAction: () -> Unit = {},
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 28.dp)
        .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val colors = MaterialTheme.colorScheme
        Box(Modifier.size(48.dp).background(lerp(colors.surface, colors.primary, .075f),
            RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(24.dp), tint = colors.primary)
        }
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        if (!detail.isNullOrBlank()) Text(detail, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (action != null) MotionTextButton(onClick = onAction, modifier = Modifier.heightIn(min = 44.dp)) { Text(action) }
    }
}

@Composable
internal fun AnimeSectionTitle(title: String, subtitle: String? = null, modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp, lineHeight = 24.sp),
                fontWeight = FontWeight.SemiBold)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (action != null) action()
    }
}

@Composable
internal fun AnimeSelection(
    title: String,
    detail: String? = null,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    titleMaxLines: Int = 2,
    detailMaxLines: Int = 3,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val choice = animateFloatAsState(if (selected) 1f else 0f,
        if (LocalMotionEnabled.current) spring(MangaMotion.NavigationDamping, MangaMotion.NavigationStiffness) else snap(),
        label = "anime-choice")
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
        .drawBehind {
            val amount = choice.value.coerceIn(0f, 1f)
            if (amount > 0f) drawRect(colors.primaryContainer, alpha = amount)
        }
        .motionPress(interaction, enabled = enabled, pressedScale = .99f)
        .clickable(enabled = enabled, interactionSource = interaction, indication = null,
            role = Role.RadioButton, onClick = onClick)
        .semantics { this.selected = selected }
        .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = (if (selected) colors.onPrimaryContainer else colors.onSurface).copy(alpha = if (enabled) 1f else .45f),
                maxLines = titleMaxLines, overflow = TextOverflow.Ellipsis)
            if (!detail.isNullOrBlank()) Text(detail, style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant, maxLines = detailMaxLines, overflow = TextOverflow.Ellipsis)
        }
        Canvas(Modifier.size(18.dp).clearAndSetSemantics { }) {
            val amount = choice.value.coerceIn(0f, 1f)
            if (amount > 0f) {
                val start = Offset(size.width * .16f, size.height * .51f)
                val bend = Offset(size.width * .40f, size.height * .74f)
                val end = Offset(size.width * .86f, size.height * .25f)
                val stroke = 1.8.dp.toPx()
                drawLine(colors.onPrimaryContainer, start, start + (bend - start) * (amount / .34f).coerceAtMost(1f),
                    stroke, StrokeCap.Round)
                if (amount > .34f) drawLine(colors.onPrimaryContainer, bend, bend + (end - bend) * ((amount - .34f) / .66f),
                    stroke, StrokeCap.Round)
            }
        }
    }
}

/** When this pane owns focus, handle local find before the desktop workspace fallback. */
internal fun Modifier.animeLocalFind(
    active: Boolean,
    searching: Boolean,
    canFind: Boolean,
    onFind: () -> Unit,
    onDismiss: () -> Unit,
): Modifier {
    if (platformKind != PlatformKind.DESKTOP || !active) return this
    return onKeyEvent { event ->
        when {
            event.isAltPressed || event.isMetaPressed || event.isShiftPressed -> false
            searching && event.key == Key.Escape -> {
                if (event.type == KeyEventType.KeyUp) onDismiss()
                true
            }
            canFind && event.isCtrlPressed && event.key == Key.F -> {
                if (event.type == KeyEventType.KeyUp) onFind()
                true
            }
            else -> false
        }
    }
}

@Composable
internal fun AnimeTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    secret: Boolean = false,
    enabled: Boolean = true,
    onSubmit: (() -> Unit)? = null,
    emptyHint: String? = null,
    inputModifier: Modifier = Modifier,
    showLabel: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (showLabel) Text(placeholder, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        BasicTextField(value = value, onValueChange = onValueChange, enabled = enabled, singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = if (secret) KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false,
            imeAction = ImeAction.Done) else KeyboardOptions(imeAction = if (onSubmit != null) ImeAction.Search else ImeAction.Done),
        keyboardActions = KeyboardActions(onSearch = { onSubmit?.invoke() }, onDone = { onSubmit?.invoke() }),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(colors.onSurface),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
            .background(colors.onSurface.copy(alpha = .045f)).padding(horizontal = 14.dp, vertical = 13.dp)
            .semantics { contentDescription = placeholder }.then(inputModifier),
        decorationBox = { field ->
            Box {
                if (value.isEmpty() && emptyHint != null) Text(emptyHint,
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                    maxLines = if (showLabel) Int.MAX_VALUE else 1, overflow = if (showLabel) TextOverflow.Clip else TextOverflow.Ellipsis)
                field()
            }
        })
    }
}

@Composable
internal fun AnimeQuietLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

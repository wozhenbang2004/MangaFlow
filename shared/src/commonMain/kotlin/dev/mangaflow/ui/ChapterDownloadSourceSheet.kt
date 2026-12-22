package dev.mangaflow.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.data.Chapter
import dev.mangaflow.data.ChapterVariant
import dev.mangaflow.data.Manga
import dev.mangaflow.data.MangaRepository
import dev.mangaflow.data.SourceKeys
import dev.mangaflow.data.chapterSourceMangaId
import dev.mangaflow.data.sourceDisplayName
import dev.mangaflow.enhancement.EnhancementCenter
import dev.mangaflow.enhancement.EnhancementContent
import dev.mangaflow.enhancement.EnhancementPolicy
import dev.mangaflow.enhancement.ImageStyle
import dev.mangaflow.enhancement.QualityTier
import dev.mangaflow.enhancement.activeMangaModels
import dev.mangaflow.enhancement.enhancementOutputScales
import dev.mangaflow.enhancement.enhancementPresetDescription
import dev.mangaflow.enhancement.engine.EngineContent
import dev.mangaflow.enhancement.mangaStyles
import dev.mangaflow.enhancement.pageContent
import dev.mangaflow.enhancement.readyOfflineMangaPin
import dev.mangaflow.enhancement.ui.EnhancementChoices
import dev.mangaflow.net.DownloadCategory
import dev.mangaflow.net.DownloadRouteMode
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.randomUuid
import dev.mangaflow.storage.DownloadEntry
import dev.mangaflow.storage.DownloadStatus
import dev.mangaflow.storage.ChapterDownloadPostAction
import dev.mangaflow.storage.ChapterDownloadSelectionOwner
import dev.mangaflow.storage.ChapterOfflineRecipe
import dev.mangaflow.storage.ChapterPreparationPhase
import dev.mangaflow.storage.ChapterPreparationState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The exact available variants fan out at the chapter, with one-tap queue semantics. */
@Composable
internal fun ChapterDownloadSourceSheet(
    manga: Manga,
    chapter: Chapter,
    entries: Map<String, DownloadEntry>,
    backdrop: HazeState,
    onSelect: (ChapterVariant, DownloadRouteMode?) -> Unit,
    onDismiss: () -> Unit,
    onSelectConfigured: ((ChapterVariant, DownloadRouteMode?, ChapterDownloadPostAction, ChapterDownloadSelectionOwner) -> Unit)? = null,
    enhancementContent: EnhancementContent = EnhancementContent.MANGA,
    anchor: Rect? = null,
    repository: MangaRepository? = null,
    preparations: Map<String, ChapterPreparationState> = emptyMap(),
) {
    val variants = remember(manga.id, manga.sourceName, chapter) { downloadSourceVariants(manga, chapter) }
    var submitted by remember(manga.id, chapter.logicalId, chapter.id) { mutableStateOf(false) }
    var inspected by remember(manga.id, chapter.logicalId, chapter.id) { mutableStateOf<String?>(null) }
    var route by remember(manga.id, chapter.logicalId, chapter.id) { mutableStateOf<DownloadRouteMode?>(null) }
    var quality by remember(manga.id, manga.sourceId, chapter.logicalId, chapter.id, enhancementContent) {
        mutableStateOf<ChapterDownloadQuality?>(null)
    }
    val colors = MaterialTheme.colorScheme
    ChapterSourceOrbit("download:${manga.id}:${chapter.logicalId.ifBlank { chapter.id }}",
        "下载来源", chapter.title, anchor, backdrop, variants.size, onDismiss,
        hasStatus = true, statusHeight = if (onSelectConfigured != null) 120.dp else 72.dp,
        status = { routeActive ->
            TaskDownloadRouteControl(DownloadCategory.CHAPTERS, route, { route = it },
                enabled = routeActive && !submitted, backdrop = backdrop)
            if (onSelectConfigured != null && variants.isNotEmpty()) ChapterDownloadQualityControl(manga, enhancementContent,
                quality, routeActive && !submitted, backdrop) { quality = it }
            if (variants.isEmpty()) Text("本章暂无可用来源，更新目录后重试。",
                color = colors.onSurfaceVariant, fontSize = 12.sp, lineHeight = 18.sp)
            inspected?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 11.sp, lineHeight = 17.sp) }
        }) { index, modifier, dismiss, reveal, sourceActive ->
        val variant = variants[index]
        val entry = entries[variant.storageId]
        val preparation = preparations[variant.storageId]
        val preparing = preparation != null && preparation.phase != ChapterPreparationPhase.FAILED
        val sourceMangaId = remember(variant.sourceId, variant.mangaId) {
            runCatching { SourceKeys.manga(variant.sourceId, variant.mangaId) }.getOrNull()
        }
        val resolution = rememberChapterResolution(
            repository = repository.takeIf { sourceMangaId != null },
            mangaId = sourceMangaId.orEmpty(), chapterId = variant.storageId,
            entry = entry, declaredPages = variant.pageCount,
            autoMeasure = true, active = sourceActive)
        val enabled = chapterDownloadAvailable(entry, preparation) && !submitted
        val name = variant.sourceName.ifBlank { sourceDisplayName(variant.sourceId) }
        val status = chapterDownloadLabel(entry, preparation)
        val peers = variants.filter { it.sourceId == variant.sourceId }
        val sameSource = peers.size > 1
        val edition = listOfNotNull(
            variant.language.takeIf { sameSource && it.isNotBlank() },
            variant.edition.takeIf { sameSource && it.isNotBlank() },
            variant.scanlator.takeIf { sameSource && it.isNotBlank() },
            variant.title.takeIf { sameSource && it.isNotBlank() && it != chapter.title },
        ).distinct().joinToString(" · ")
        val details = listOf(edition, status, resolution.detail).filter(String::isNotBlank).joinToString(" · ")
        val secondary = when {
            sameSource -> listOf(chapterVariantDistinction(variant, peers), status)
                .filter(String::isNotBlank).joinToString(" · ")
            status.isNotBlank() -> status
            else -> (entry?.totalPages?.takeIf { it > 0 } ?: variant.pageCount)?.let { "$it 页" }.orEmpty()
        }
        ChapterSourceDisc(variant.copy(sourceName = name), backdrop, modifier,
            selected = variant.storageId == chapter.id, enabled = enabled,
            details = details, secondary = secondary, entry = entry, resolution = resolution,
            revealProgress = reveal,
            actionLabel = "从${name}下载${chapter.title}",
            onInspect = { inspected = "$name · $details" },
            onClick = {
                if (!submitted && !preparing) {
                    submitted = true
                    val action = quality?.action()
                    if (action != null && onSelectConfigured != null) onSelectConfigured(variant, route, action,
                        ChapterDownloadSelectionOwner(entry?.progress?.generation, preparation?.generation))
                    else onSelect(variant, route)
                    dismiss()
                }
            })
    }
}

private enum class ChapterDownloadQualityMode(val title: String, val short: String) {
    DEFAULT("沿用默认", "默认"), ORIGINAL("仅下载原图", "仅原图"), ENHANCE("下载后离线增强", "离线增强"),
}

private data class ChapterDownloadQuality(val mode: ChapterDownloadQualityMode, val recipe: ChapterOfflineRecipe? = null) {
    fun action(): ChapterDownloadPostAction = when (mode) {
        ChapterDownloadQualityMode.DEFAULT -> ChapterDownloadPostAction.FollowDefaults
        ChapterDownloadQualityMode.ORIGINAL -> ChapterDownloadPostAction.OriginalOnly
        ChapterDownloadQualityMode.ENHANCE -> ChapterDownloadPostAction.Enhance(randomUuid(), checkNotNull(recipe))
    }
}

@Composable
private fun ChapterDownloadQualityControl(manga: Manga, content: EnhancementContent, current: ChapterDownloadQuality?,
    enabled: Boolean, backdrop: HazeState, onApply: (ChapterDownloadQuality) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf(false) }
    var draftMode by remember { mutableStateOf(ChapterDownloadQualityMode.DEFAULT) }
    var policy by remember { mutableStateOf(EnhancementPolicy()) }
    val colors = MaterialTheme.colorScheme
    LaunchedEffect(enabled) { if (!enabled) open = false }
    val context = LocalMangaContext.current
    val center = remember(context) { EnhancementCenter.get(context) }
    Box(Modifier.fillMaxWidth()) {
        MotionTextButton(onClick = {
            if (!enabled) return@MotionTextButton
            draftMode = current?.mode ?: ChapterDownloadQualityMode.DEFAULT
            val saved = current?.recipe?.offlinePolicy()
                ?: center.settings.policyForWork(content, manga.id, manga.sourceId)
            policy = if (saved.tier == QualityTier.ORIGINAL) saved.copy(tier = QualityTier.AUTO) else saved
            opened = true
            open = true
        }, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
            Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
            Text("画质 · ${current?.mode?.short ?: "默认"}", Modifier.padding(start = 4.dp),
                style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (opened) CompactGlassPopover(visible = open && enabled, backdrop = backdrop, onDismiss = { open = false },
            maximumWidth = 340.dp, alignToStart = true) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("本次下载画质", style = MaterialTheme.typography.titleSmall)
                Text("原图保留。仅本次下载生效，不改变阅读时或默认画质。", style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
                EnhancementChoices(ChapterDownloadQualityMode.entries, draftMode, label = { it.title },
                    onSelect = { if (open && enabled) draftMode = it }, description = "仅本次下载的处理方式", columns = 1)
                val configuring = draftMode == ChapterDownloadQualityMode.ENHANCE
                val canApply = if (configuring) {
                    val inventory by center.inventory.collectAsStateWithLifecycle()
                    val scales = enhancementOutputScales(content, policy, inventory)
                    val considered = if (policy.style == ImageStyle.AUTO) mangaStyles else listOf(policy.style)
                    val unavailable = considered.filter { kind ->
                        val model = policy.activeMangaModels[kind] ?: return@filter false
                        readyOfflineMangaPin(inventory, model, kind.pageContent(EngineContent.COLOR)) == null
                    }
                    val allUnavailable = unavailable.size == considered.size
                    fun choose(value: EnhancementPolicy) {
                        val available = enhancementOutputScales(content, value, inventory)
                        policy = if (available.isEmpty() || value.scale in available) value
                            else value.copy(scale = 2.takeIf { it in available } ?: available.first())
                    }
                    EnhancementChoices(QualityTier.entries.filterNot { it == QualityTier.ORIGINAL },
                        if (policy.modelId == null) policy.tier else QualityTier.ORIGINAL, label = { it.label },
                        onSelect = { if (open && enabled) choose(policy.copy(tier = it, modelId = null)) },
                        description = "下载完成后使用的增强档位")
                    if (scales.isNotEmpty()) EnhancementChoices(scales, policy.scale, label = { "${it}×" },
                        onSelect = { if (open && enabled) choose(policy.copy(scale = it)) },
                        description = if (policy.activeMangaModels.isEmpty()) "离线输出倍率" else "无首选模型时的离线倍率")
                    val help = when {
                        policy.cacheMiB == 0 -> "本作增强缓存为 0 MiB。可先仅下载原图，之后再手动增强。"
                        allUnavailable -> "所需的首选模型不可用。可改选档位，或先仅下载原图。"
                        scales.isEmpty() -> "当前没有可用的离线增强配置，仍可下载原图。"
                        policy.scale !in scales -> "请选择本机可用的倍率。"
                        unavailable.isNotEmpty() -> "${unavailable.joinToString("、") { it.label }}的首选模型不可用；如遇这类页面会保留原图，其他页面仍按本次设置增强。"
                        policy.activeMangaModels.isNotEmpty() -> "已有首选模型保留自身倍率；未指定模型的页面按本次档位处理。"
                        else -> enhancementPresetDescription(content, policy, inventory).algorithm
                    }
                    Text(help, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    policy.cacheMiB > 0 && policy.scale in scales && !allUnavailable
                } else true
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End)) {
                    MotionTextButton(onClick = { open = false }, enabled = enabled && open) { Text("取消") }
                    MotionButton(onClick = {
                        if (enabled && open && canApply) {
                            onApply(ChapterDownloadQuality(draftMode,
                                if (configuring) ChapterOfflineRecipe.from(policy) else null))
                            open = false
                        }
                    }, enabled = enabled && open && canApply) { Text("用于本次") }
                }
            }
        }
    }
}

private fun downloadSourceVariants(manga: Manga, chapter: Chapter): List<ChapterVariant> {
    if (chapter.variants.isNotEmpty()) return chapter.variants.filter { variant ->
        runCatching { variant.storageId.isNotBlank() }.getOrDefault(false)
    }.distinctBy { it.storageId }
    val ref = runCatching {
        SourceKeys.decodeChapter(chapterSourceMangaId(manga.id, chapter), chapter.id)
    }.getOrNull() ?: return emptyList()
    val source = if (chapter.sourceId == "local") "local" else ref.sourceId
    val variant = ChapterVariant(
        sourceId = source,
        sourceName = manga.sourceName.takeIf { source == manga.sourceId && it.isNotBlank() }
            ?: sourceDisplayName(source),
        mangaId = chapter.sourceMangaId.ifBlank { ref.mangaId },
        chapterId = chapter.sourceChapterId.ifBlank { ref.chapterId },
        title = chapter.title,
        language = "", edition = "",
    )
    return if (runCatching { variant.storageId == chapter.id }.getOrDefault(false)) listOf(variant) else emptyList()
}

private fun chapterDownloadAvailable(entry: DownloadEntry?, preparation: ChapterPreparationState?): Boolean =
    (preparation == null || preparation.phase == ChapterPreparationPhase.FAILED) && when (entry?.status) {
        DownloadStatus.COMPLETED, DownloadStatus.RUNNING, DownloadStatus.QUEUED, DownloadStatus.WAITING -> false
        else -> true
    }

internal fun chapterDownloadLabel(entry: DownloadEntry?, preparation: ChapterPreparationState?): String =
    when (preparation?.phase) {
        ChapterPreparationPhase.WAITING -> "等待准备"
        ChapterPreparationPhase.PREPARING -> "准备中"
        ChapterPreparationPhase.COMMITTING -> "加入下载中"
        ChapterPreparationPhase.FAILED -> "准备失败 · 重试"
        null -> when (entry?.status) {
            DownloadStatus.COMPLETED -> "已下载"
            DownloadStatus.QUEUED -> "已排队"
            DownloadStatus.RUNNING -> entry?.takeIf { it.totalPages > 0 }?.let { "下载中 ${it.completedPages}/${it.totalPages}" } ?: "下载中"
            DownloadStatus.WAITING -> "等待中"
            DownloadStatus.PAUSED -> "可继续"
            DownloadStatus.FAILED -> "下载失败 · 重试"
            null -> ""
        }
    }

internal data class ChapterBatchRow(val chapter: Chapter, val openedId: String) {
    val replacedDefault: Boolean get() = chapter.id != openedId
}

internal fun chapterBatchRows(chapters: List<Chapter>, opened: Map<String, String>): List<ChapterBatchRow> {
    val exact = chapters.filter { it.id in opened }.distinctBy(Chapter::id)
    if (platformKind != PlatformKind.ANDROID || exact.size == opened.size)
        return exact.map { ChapterBatchRow(it, it.id) }

    fun Chapter.rowIdentity() = logicalId.ifBlank { id }
    val exactIds = exact.mapTo(mutableSetOf(), Chapter::id)
    val unmatched = opened.entries.filterNot { it.key in exactIds }.groupBy({ it.value }, { it.key })
    val replacementCounts = chapters.asSequence().filter { it.id !in exactIds && it.rowIdentity() in unmatched }
        .groupingBy { it.rowIdentity() }.eachCount()
    // Keep exact rows first by identity (not by display position). A merged or split row
    // must not move a selection already owned by another exact row.
    return chapters.mapNotNull { chapter ->
        val openedId = if (chapter.id in exactIds) chapter.id else {
            val logical = chapter.rowIdentity()
            unmatched[logical]?.singleOrNull()?.takeIf { replacementCounts[logical] == 1 }
        }
        openedId?.let { ChapterBatchRow(chapter, it) }
    }.distinctBy(ChapterBatchRow::openedId)
}

private class ChapterDownloadChoice(val row: ChapterBatchRow, val variants: List<ChapterVariant>) {
    val chapter get() = row.chapter
    val openedId get() = row.openedId
    val replacedDefault get() = row.replacedDefault
    // Some storage keys encode both native IDs. Build them once, not for every queue progress event.
    val byId = variants.associateBy { it.storageId }
    private val defaultId = chapter.id.takeIf { it in byId } ?: byId.keys.singleOrNull()
    fun currentId(chosen: Map<String, String>, selected: Map<String, String>): String? {
        val explicit = chosen[openedId]
        return if (replacedDefault) (explicit ?: selected[openedId] ?: openedId).takeIf { it in byId }
        else explicit?.takeIf { it in byId } ?: defaultId
    }
}

@Composable
internal fun ChapterBatchDownloadSheet(
    manga: Manga, rows: List<ChapterBatchRow>, entries: Map<String, DownloadEntry>, preparations: Map<String, ChapterPreparationState>,
    backdrop: HazeState, onSubmit: (List<Pair<Chapter, ChapterVariant>>, DownloadRouteMode?) -> Unit, onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var route by remember(manga.id) { mutableStateOf<DownloadRouteMode?>(null) }
    var chosenVariants by remember(manga.id) { mutableStateOf(mapOf<String, String>()) }
    var selected by remember(manga.id) { mutableStateOf(mapOf<String, String>()) }
    var submitted by remember(manga.id) { mutableStateOf(false) }
    val list = rememberLazyListState()
    val desktop = platformKind == PlatformKind.DESKTOP
    val actionSize = if (desktop) 36.dp else 48.dp
    var options by remember(manga.id, manga.sourceName, rows) {
        mutableStateOf<List<ChapterDownloadChoice>?>(null)
    }
    LaunchedEffect(manga.id, manga.sourceName, rows) {
        options = withContext(Dispatchers.Default) {
            rows.map { ChapterDownloadChoice(it, downloadSourceVariants(manga, it.chapter)) }
        }
    }
    val candidates = options.orEmpty()
    val hasReplacements = remember(candidates) { candidates.any { it.replacedDefault } }
    val retainedSelections = if (hasReplacements) selected else emptyMap()
    // Page counts can change many times while the sheet is open. They update visible progress
    // labels without rebuilding the whole selectable catalogue for every downloaded page.
    val unavailable = remember(entries, preparations) {
        buildSet {
            for ((id, entry) in entries) if (!chapterDownloadAvailable(entry, null)) add(id)
            for ((id, state) in preparations) if (!chapterDownloadAvailable(null, state)) add(id)
        }
    }
    val choices = remember(candidates, chosenVariants, retainedSelections, unavailable) {
        if (!hasReplacements) candidates else {
            val exactVariants = candidates.asSequence().filterNot { it.replacedDefault }
                .mapNotNull { it.currentId(chosenVariants, retainedSelections) }.toSet()
            candidates.filter { choice ->
                !choice.replacedDefault || choice.currentId(chosenVariants, retainedSelections)
                    ?.let { it !in unavailable && it !in exactVariants } == true
            }
        }
    }
    val showGroups = remember(choices) {
        val firstGroup = choices.firstOrNull()?.chapter?.group
        choices.any { it.chapter.group != firstGroup }
    }
    val eligible = remember(choices, chosenVariants, retainedSelections, unavailable) {
        val seen = mutableSetOf<String>()
        val byChapter = mutableMapOf<String, String>()
        for (row in choices) {
            val id = row.currentId(chosenVariants, retainedSelections) ?: continue
            if (id !in unavailable && seen.add(id)) {
                byChapter[row.openedId] = id
            }
        }
        byChapter
    }
    val picked = remember(choices, eligible, selected) {
        choices.mapNotNull { row ->
            val id = selected[row.openedId] ?: return@mapNotNull null
            if (eligible[row.openedId] != id) return@mapNotNull null
            row.byId[id]?.let { row.chapter to it }
        }
    }
    MotionBottomSheet(onDismissRequest = onDismiss, desktopWidth = 704.dp, backdrop = backdrop,
        containerColor = colors.surface, contentColor = colors.onSurface) { dismiss ->
        Column(Modifier.fillMaxWidth().heightIn(max = 674.dp).padding(horizontal = 16.dp, vertical = 9.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("多选下载", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(manga.title, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                MotionIconButton(onClick = dismiss, modifier = Modifier.size(actionSize), tooltip = "关闭多选下载") {
                    Icon(Icons.Outlined.Close, "关闭多选下载", Modifier.size(18.dp))
                }
            }
            Box(Modifier.weight(1f, fill = false).fillMaxWidth().onPreviewKeyEvent { event ->
                if (!submitted && eligible.isNotEmpty() && event.type == KeyEventType.KeyDown && event.key == Key.A && event.isCtrlPressed) {
                    selected = eligible
                    true
                } else false
            }) {
                LazyColumn(state = list, contentPadding = PaddingValues(top = 6.dp, end = if (desktop) 14.dp else 0.dp, bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    item("route") {
                        TaskDownloadRouteControl(DownloadCategory.CHAPTERS, route, { route = it },
                            enabled = !submitted, backdrop = backdrop)
                    }
                    item("scope") {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(when {
                                options == null -> "正在整理章节"
                                choices.isEmpty() -> "目录已变化，请返回重新选择"
                                else -> "共 ${choices.size} 章 · 当前可选 ${eligible.size}"
                            }, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                                color = colors.onSurfaceVariant)
                            val allChosen = picked.isNotEmpty() && picked.size == eligible.size
                            MotionTextButton(onClick = { selected = if (allChosen) emptyMap() else eligible },
                                enabled = !submitted && eligible.isNotEmpty()) {
                                Text(if (allChosen) "清除选择" else "全选")
                            }
                        }
                    }
                    items(choices, key = { it.openedId }) { row ->
                        val chapterId = row.openedId
                        val id = row.currentId(chosenVariants, retainedSelections)
                        val variant = id?.let { row.byId[it] }
                        val checked = id != null && selected[chapterId] == id && eligible[chapterId] == id
                        val available = !submitted && id != null && eligible[chapterId] == id
                        val interaction = remember(row.openedId) { MutableInteractionSource() }
                        val source = variant?.let { it.sourceName.ifBlank { sourceDisplayName(it.sourceId) } }
                        val edition = variant?.let { item -> chapterVariantDistinction(item, row.variants.filter { it.sourceId == item.sourceId }) }
                        val status = if (id == null) "" else chapterDownloadLabel(entries[id], preparations[id])
                        val detail = listOfNotNull(source, edition?.takeIf(String::isNotBlank), status.takeIf(String::isNotBlank))
                            .joinToString(" · ").ifBlank { if (row.variants.isEmpty()) "暂无来源" else "请选择具体版本" }
                        val message = if (showGroups) "${chapterGroupLabel(row.chapter.group)} · $detail" else detail
                        val fill = animateColorAsState(if (checked) colors.primary.copy(alpha = .095f) else colors.onSurface.copy(alpha = .028f),
                            if (LocalMotionEnabled.current) tween(MangaMotion.Quick) else snap(), label = "chapter-batch-selection")
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp)).drawBehind { drawRect(fill.value) }.padding(end = 3.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).toggleable(value = checked, enabled = available,
                                interactionSource = interaction, indication = null, role = Role.Checkbox, onValueChange = { on ->
                                    if (id != null) selected = if (on) selected + (chapterId to id) else selected - chapterId
                                }).motionPress(interaction, enabled = available, pressedScale = .995f)
                                .heightIn(min = 52.dp).padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                ChapterBatchCheck(checked, available)
                                Column(Modifier.weight(1f)) {
                                    Text(row.chapter.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(message, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (row.variants.size > 1) {
                                var open by remember(row.openedId) { mutableStateOf(false) }
                                val actions = if (!open) emptyList() else row.byId.map { (other, candidate) ->
                                    val qualified = chapterVariantDistinction(candidate, row.variants.filter { it.sourceId == candidate.sourceId })
                                    val info = chapterDownloadLabel(entries[other], preparations[other])
                                    val label = listOf(candidate.sourceName.ifBlank { sourceDisplayName(candidate.sourceId) }, qualified, info)
                                        .filter(String::isNotBlank).joinToString(" · ")
                                    DesktopMenuAction(label, enabled = !submitted && chapterDownloadAvailable(entries[other], preparations[other]),
                                        selected = other == id) {
                                        chosenVariants = chosenVariants + (chapterId to other)
                                        selected = if (checked) selected + (chapterId to other) else selected - chapterId
                                    }
                                }
                                Box {
                                    MotionIconButton(onClick = { open = true }, enabled = !submitted, modifier = Modifier.size(actionSize),
                                        tooltip = "为${row.chapter.title}选择来源版本") {
                                        Icon(Icons.Outlined.KeyboardArrowDown, "选择来源版本", Modifier.size(18.dp))
                                    }
                                    DesktopActionPopup(open && !submitted, actions, { open = false })
                                }
                            }
                        }
                    }
                }
                Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
                    DesktopVerticalScrollbar(list, Modifier.fillMaxHeight())
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChapterBatchCount(picked.size, choices.size, Modifier.weight(1f))
                MotionButton(onClick = {
                    if (!submitted && picked.isNotEmpty()) {
                        submitted = true
                        onSubmit(picked, route)
                        dismiss()
                    }
                }, enabled = !submitted && picked.isNotEmpty()) { Text("加入下载") }
            }
        }
    }
}

/** Only the check stroke moves. The row owns the single checkbox action and accessible state. */
@Composable
private fun ChapterBatchCheck(checked: Boolean, available: Boolean) {
    val colors = MaterialTheme.colorScheme
    val motion = LocalMotionEnabled.current
    val amount = animateFloatAsState(if (checked) 1f else 0f,
        if (motion) tween(MangaMotion.Quick, easing = MangaMotion.EnterEasing) else snap(), label = "batch-check")
    Canvas(Modifier.size(19.dp)) {
        val fraction = if (motion) amount.value else if (checked) 1f else 0f
        val base = colors.onSurface.copy(alpha = if (available) .11f else .045f)
        drawRoundRect(lerp(base, colors.primary, fraction), cornerRadius = CornerRadius(6.dp.toPx()))
        val start = Offset(size.width * .23f, size.height * .50f)
        val joint = Offset(size.width * .43f, size.height * .69f)
        val end = Offset(size.width * .78f, size.height * .32f)
        val stroke = 1.8.dp.toPx()
        if (fraction > 0f) drawLine(colors.onPrimary, start, start + (joint - start) * (fraction / .36f).coerceAtMost(1f),
            strokeWidth = stroke, cap = StrokeCap.Round)
        if (fraction > .36f) drawLine(colors.onPrimary, joint, joint + (end - joint) * ((fraction - .36f) / .64f),
            strokeWidth = stroke, cap = StrokeCap.Round)
    }
}

@Composable
private fun ChapterBatchCount(count: Int, total: Int, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val label = MaterialTheme.typography.labelLarge
    val number = label.copy(fontFeatureSettings = "tnum")
    Row(modifier.clearAndSetSemantics {
        contentDescription = "已选 ${count} 章"
        liveRegion = LiveRegionMode.Polite
    }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("已选", style = label, color = colors.onSurfaceVariant)
        Box(Modifier.clipToBounds(), contentAlignment = Alignment.CenterEnd) {
            // Reserve the real count's maximum number of digits so adjacent controls keep their position.
            Text("0".repeat(total.toString().length), style = number, color = Color.Transparent)
            if (!LocalMotionEnabled.current) Text(count.toString(), style = number, color = colors.onSurface)
            else AnimatedContent(count, contentAlignment = Alignment.CenterEnd, transitionSpec = {
                val direction = targetState.compareTo(initialState)
                ((slideInVertically(tween(MangaMotion.Content, easing = MangaMotion.EnterEasing)) { direction * it / 2 } +
                    fadeIn(tween(MangaMotion.Quick))) togetherWith
                    (slideOutVertically(tween(MangaMotion.Quick)) { -direction * it / 2 } + fadeOut(tween(MangaMotion.Quick)))).using(null)
            }, label = "selected-chapter-count") { shown ->
                Text(shown.toString(), style = number, color = colors.onSurface)
            }
        }
        Text("章", style = label, color = colors.onSurfaceVariant)
    }
}

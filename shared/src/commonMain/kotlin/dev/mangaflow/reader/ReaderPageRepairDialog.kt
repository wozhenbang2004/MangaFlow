@file:OptIn(me.saket.telephoto.ExperimentalTelephotoApi::class)

package dev.mangaflow.reader

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.ImageNotSupported
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.compose.asPainter
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.data.ChapterVariant
import dev.mangaflow.data.Page
import dev.mangaflow.experience.ExperiencePolicyStore
import dev.mangaflow.experience.readerCacheOnly
import dev.mangaflow.experience.readerPageRequest
import dev.mangaflow.experience.readerPreviewSize
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.imagePlatformContext
import dev.mangaflow.ui.ChapterSourceLogo
import dev.mangaflow.ui.DesktopVerticalScrollbar
import dev.mangaflow.ui.ExperienceReveal
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionDialog
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTabContent
import dev.mangaflow.ui.FittedChoiceTabs
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionCheckOption
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.motionPress
import me.saket.telephoto.zoomable.ZoomableContentLocation
import me.saket.telephoto.zoomable.ZoomableState
import me.saket.telephoto.zoomable.rememberZoomableState
import me.saket.telephoto.zoomable.zoomable

private enum class RepairImageSide { REFERENCE, BACKUP }

/** Uses the retained reader PANEL and existing source/press controls; ratios are navigation only. */
@Composable
internal fun ReaderPageRepairDialog(
    state: ReaderRepairState,
    primaryPages: List<Page>,
    primaryHeaders: Map<String, String>,
    primarySource: String,
    alternatives: List<ChapterVariant>,
    backdrop: HazeState,
    controller: ReaderPageRepairController,
) {
    val selection = state.selection
    var retained by remember(controller) { mutableStateOf<ReaderRepairSelection?>(null) }
    SideEffect { if (selection != null) retained = selection }
    val content = selection ?: retained
    var inspecting by remember(controller, content?.primaryIndex) { mutableStateOf(false) }
    var referenceIndex by remember(controller, content?.primaryIndex) {
        mutableIntStateOf(content?.primaryIndex ?: 0)
    }
    var side by remember(controller, content?.primaryIndex) { mutableStateOf(RepairImageSide.REFERENCE) }
    val comparisonScroll = rememberScrollState()
    val panelScroll = rememberScrollState()
    LaunchedEffect(controller, content?.primaryIndex) {
        comparisonScroll.scrollTo(0)
        panelScroll.scrollTo(0)
    }
    val dismiss = { if (inspecting) inspecting = false else controller.dismiss() }
    MotionDialog(visible = selection != null, onDismissRequest = dismiss,
        maximumWidth = 960.dp, properties = DialogProperties(usePlatformDefaultWidth = false),
        onClosed = { retained = null; controller.selectionClosed() }) {
        if (content != null) {
            val window = LocalMangaWindow.current
            val desktop = platformKind == PlatformKind.DESKTOP
            val focus = LocalFocusManager.current
            val undoing = state.undoing == content.primaryIndex
            val interactive = selection != null && !undoing && content.phase != ReaderRepairPhase.SAVING
            var targetText by remember(content.primaryIndex, content.variant.storageId, content.targetIndex) {
                mutableStateOf((content.targetIndex + 1).toString())
            }
            val target = remember(targetText, content.pages.size) { readerJumpIndex(targetText, content.pages.size) }
            val targetMatchesPreview = target == content.targetIndex
            val next = state.nextFailure
            var continueAfter by remember(controller, content.primaryIndex, next) { mutableStateOf(false) }
            val reviewNext = next?.takeIf { continueAfter }
            val keyboardFocus = remember { FocusRequester() }
            val revealBackup = remember { BringIntoViewRequester() }
            var requestBackup by remember { mutableIntStateOf(0) }
            var previewSeen by remember(controller, content.primaryIndex, content.variant.storageId,
                content.targetIndex, content.preview) { mutableStateOf(false) }
            val showBackup: (Int) -> Unit = { index ->
                if (interactive && index in content.pages.indices) {
                    focus.clearFocus(force = true)
                    targetText = (index + 1).toString()
                    if (index != content.targetIndex) controller.moveTo(index)
                    side = RepairImageSide.BACKUP
                    requestBackup++
                }
            }
            LaunchedEffect(controller, content.primaryIndex, desktop) {
                if (desktop) {
                    withFrameNanos { }
                    keyboardFocus.requestFocus()
                }
            }
            LaunchedEffect(requestBackup) {
                if (requestBackup > 0) {
                    withFrameNanos { }
                    revealBackup.bringIntoView()
                }
            }
            // A ready bitmap can still be off screen or behind the reference tab.
            // Never turn the first tap on an unseen alternative into a write.
            val previewModifier = Modifier.bringIntoViewRequester(revealBackup).onGloballyPositioned { bounds ->
                if (!previewSeen && content.phase == ReaderRepairPhase.READY && content.preview != null &&
                    bounds.isAttached && bounds.size.height > 0 && bounds.size.width > 0) {
                    val clipped = bounds.boundsInWindow()
                    if (clipped.height >= bounds.size.height * .45f && clipped.width >= bounds.size.width * .5f)
                        previewSeen = true
                }
            }
            val referenceState = key(referenceIndex, state.primaryReferences[referenceIndex],
                primaryPages.getOrNull(referenceIndex), primaryHeaders, primarySource) { rememberReaderImageState() }
            val backupZoom = key(content.variant.storageId, content.targetIndex, content.environment, content.preview?.page) {
                rememberZoomableState()
            }
            val inspect: (RepairImageSide) -> Unit = {
                focus.clearFocus(force = true)
                side = it
                inspecting = true
            }
            ReaderDialogSurface(Modifier.padding(horizontal = 12.dp).fillMaxWidth()
                .height(window.panelHeight.coerceAtMost(860.dp)), backdrop) {
                BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
                val wideDesktop = desktop && maxWidth >= 660.dp * window.fontScale
                val short = maxHeight < 456.dp * window.fontScale
                val compactHeight = maxHeight.coerceAtLeast(280.dp)
                val shortcutKeys = if (!desktop) Modifier else Modifier.onPreviewKeyEvent { event ->
                    if (!interactive || event.isAltPressed || event.isCtrlPressed || event.isMetaPressed ||
                        event.isShiftPressed || event.key != Key.PageUp && event.key != Key.PageDown) false
                    else {
                        if (event.type == KeyEventType.KeyDown)
                            showBackup(content.targetIndex + if (event.key == Key.PageUp) -1 else 1)
                        true
                    }
                }.focusRequester(keyboardFocus).focusable()
                Column(Modifier.fillMaxSize().then(shortcutKeys).then(if (short) Modifier.verticalScroll(panelScroll) else Modifier)) {
                    if (undoing || content.phase == ReaderRepairPhase.SAVING)
                        Text(if (undoing) "正在恢复原第 ${content.primaryIndex + 1} 页"
                            else "正在保存第 ${content.primaryIndex + 1} 页的对齐", Modifier.padding(vertical = 12.dp),
                            style = MaterialTheme.typography.titleMedium)
                    else ReaderPanelHeading("对齐 · 原页 ${content.primaryIndex + 1}", "关闭单页对齐", controller::dismiss)
                    val comparison = if (short) Modifier.height(compactHeight) else Modifier.weight(1f)
                    BoxWithConstraints(comparison.fillMaxWidth()) {
                        val wide = maxWidth >= 660.dp * window.fontScale
                        val imageHeight = (maxHeight - (if (wideDesktop) 150.dp else if (wide) 174.dp else 202.dp) * window.fontScale)
                            .coerceIn(180.dp, 520.dp)
                        MotionTabContent(selected = inspecting, contentKey = { it }, order = { if (it) 1 else 0 },
                            modifier = Modifier.fillMaxSize()) { enlarged ->
                            if (enlarged) {
                                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        MotionIconButton({ inspecting = false }, tooltip = "返回对照") {
                                            Icon(Icons.Outlined.ArrowBack, "返回对照", Modifier.size(19.dp))
                                        }
                                        RepairSideTabs(side, referenceIndex, content.primaryIndex, content.targetIndex,
                                            { side = it }, Modifier.weight(1f))
                                    }
                                    Box(Modifier.weight(1f).fillMaxWidth()) {
                                        RepairComparisonImage(side, referenceIndex, content, state.primaryReferences,
                                            primaryPages, primaryHeaders, primarySource, referenceState, backupZoom, true, interactive,
                                            Modifier.fillMaxSize().then(if (side == RepairImageSide.BACKUP) previewModifier else Modifier),
                                            onInspect = null)
                                    }
                                    Text(if (side == RepairImageSide.REFERENCE) "本机参考 · 缩放 / 拖动查看"
                                        else "备用预览 · 缩放 / 拖动查看", style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            } else {
                                Column(Modifier.fillMaxSize().verticalScroll(comparisonScroll),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    RepairSourcePicker(content, alternatives, interactive) { variant ->
                                        focus.clearFocus(force = true)
                                        side = RepairImageSide.BACKUP
                                        controller.select(content.primaryIndex, variant)
                                    }
                                    if (wide) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            RepairImageSide.entries.forEach { imageSide ->
                                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    RepairImageHeading(imageSide, referenceIndex, content, primarySource)
                                                    RepairComparisonImage(imageSide, referenceIndex, content,
                                                        state.primaryReferences, primaryPages, primaryHeaders, primarySource, referenceState, backupZoom,
                                                        false, interactive, Modifier.fillMaxWidth().height(imageHeight)
                                                            .then(if (imageSide == RepairImageSide.BACKUP) previewModifier else Modifier),
                                                        onInspect = { inspect(imageSide) })
                                                    if (wideDesktop) {
                                                        if (imageSide == RepairImageSide.REFERENCE)
                                                            RepairReferenceStrip(content.primaryIndex, referenceIndex, state.primaryReferences,
                                                                primaryPages, primaryHeaders, primarySource, interactive,
                                                                onSelect = { referenceIndex = it; side = RepairImageSide.REFERENCE })
                                                        else RepairTargetNavigation(content, targetText, { targetText = it }, target, interactive, showBackup)
                                                    }
                                                }
                                            }
                                        }
                                    } else {
                                        RepairSideTabs(side, referenceIndex, content.primaryIndex, content.targetIndex,
                                            { side = it }, Modifier.fillMaxWidth())
                                        RepairComparisonImage(side, referenceIndex, content, state.primaryReferences,
                                            primaryPages, primaryHeaders, primarySource, referenceState, backupZoom, false, interactive,
                                            Modifier.fillMaxWidth().height(imageHeight)
                                                .then(if (side == RepairImageSide.BACKUP) previewModifier else Modifier),
                                            onInspect = { inspect(side) })
                                    }
                                    if (!wideDesktop) RepairReferenceStrip(content.primaryIndex, referenceIndex, state.primaryReferences,
                                        primaryPages, primaryHeaders, primarySource, interactive,
                                        onSelect = { referenceIndex = it; side = RepairImageSide.REFERENCE })
                                }
                            }
                        }
                    }
                    if (!inspecting && !wideDesktop) RepairTargetNavigation(content, targetText, { targetText = it }, target, interactive, showBackup)
                    if (next != null && !inspecting) {
                        MotionCheckOption("补好后查看另一处缺页 · 第 ${next + 1} 页", continueAfter, interactive) {
                            continueAfter = it
                        }
                    }
                    (content.reason ?: state.reason)?.let {
                        Text(it, Modifier.fillMaxWidth().heightIn(max = 64.dp).verticalScroll(rememberScrollState()),
                            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                    }
                    val summary: @Composable () -> Unit = {
                    state.lastConfirmed?.let {
                        Text("已补第 ${it + 1} 页", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                    }
                    Text("${primarySource} · ${content.primaryIndex + 1} ← ${content.variant.sourceName} · ${content.targetIndex + 1}",
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(top = 4.dp).semantics {
                            contentDescription = "仅替换原来源 $primarySource 第 ${content.primaryIndex + 1} 页，" +
                                "使用 ${content.variant.sourceName} 第 ${content.targetIndex + 1} 页"
                        })
                    Text(when {
                        content.pages.isEmpty() -> if (content.phase == ReaderRepairPhase.DIRECTORY) "正在读取备用版本…" else "可重试或更换版本。"
                        target == null -> "备用页范围为 1–${content.pages.size}，也可输入百分比。"
                        !targetMatchesPreview -> "先打开输入的备用页，再确认画面。"
                        !previewSeen -> "查看备用页后可确认替换。"
                        referenceIndex != content.primaryIndex ->
                            "当前参考第 ${referenceIndex + 1} 页。确认后只替换原第 ${content.primaryIndex + 1} 页。"
                        content.estimateFromNearby -> "根据前后已对齐的页码推算，请核对画面。"
                        else -> "请核对两张图，确认后只替换这一页。"
                    },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val actions: @Composable () -> Unit = {
                    FlowRow(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                        itemVerticalAlignment = Alignment.CenterVertically) {
                        if (state.replacements.containsKey(content.primaryIndex)) MotionIconButton(
                            { controller.undo(content.primaryIndex) }, enabled = interactive, tooltip = "撤回这一页的替换") {
                            Icon(Icons.Outlined.Undo, "撤回这一页的替换", Modifier.size(19.dp))
                        }
                        if (content.phase == ReaderRepairPhase.ERROR || content.phase == ReaderRepairPhase.DEFERRED)
                            MotionTextButton(controller::retrySelection, enabled = interactive) {
                                Icon(Icons.Outlined.Refresh, null, Modifier.size(17.dp))
                                Spacer(Modifier.width(5.dp)); Text("重试")
                            }
                        // Changing the comparison cancels a held pointer or keyboard confirm.
                        val ready = interactive && content.phase == ReaderRepairPhase.READY
                        val saving = undoing || content.phase == ReaderRepairPhase.SAVING
                        val needsPreview = !previewSeen || !targetMatchesPreview
                        key(content.primaryIndex, referenceIndex, content.variant.storageId, content.targetIndex,
                            content.preview, target, needsPreview, reviewNext) {
                            MotionButton({
                                if (needsPreview) target?.let(showBackup)
                                else controller.confirm(content, reviewNext)
                            }, Modifier.heightIn(min = 44.dp),
                                enabled = if (needsPreview) interactive && target != null &&
                                    (ready || !targetMatchesPreview) else ready,
                                contentPadding = PaddingValues(horizontal = 13.dp, vertical = 8.dp)) {
                                when {
                                    saving -> MotionBusyIndicator(Modifier.size(17.dp), strokeWidth = 2.dp)
                                    needsPreview -> Icon(Icons.Outlined.ArrowForward, null, Modifier.size(17.dp))
                                    else -> Icon(Icons.Outlined.Check, null, Modifier.size(17.dp))
                                }
                                Spacer(Modifier.width(5.dp))
                                Text(when {
                                    undoing -> "正在恢复"
                                    saving -> "正在保存"
                                    needsPreview -> "查看备用页"
                                    reviewNext != null -> "补好并查看第 ${reviewNext + 1} 页"
                                    desktop -> "确认替换此页"
                                    else -> "补这一页"
                                })
                            }
                        }
                    }
                    }
                    if (wideDesktop) Row(Modifier.fillMaxWidth().padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) { summary() }
                        actions()
                    } else {
                        summary()
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) { actions() }
                    }
                }
                }
            }
        }
    }
}

@Composable
private fun RepairSourcePicker(content: ReaderRepairSelection, alternatives: List<ChapterVariant>,
    enabled: Boolean, onChoose: (ChapterVariant) -> Unit) {
    var expanded by remember(content.primaryIndex, content.variant.storageId) { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val colors = MaterialTheme.colorScheme
    val variant = content.variant
    val summary = listOf(variant.sourceName, variant.edition, variant.scanlator).filter(String::isNotBlank).joinToString(" · ")
    Column(Modifier.fillMaxWidth()) {
        MotionTextButton({ expanded = !expanded }, enabled = enabled && alternatives.size > 1,
            modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
            ChapterSourceLogo(variant.sourceId, variant.sourceName, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(summary, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
            if (alternatives.size > 1) {
                Text(if (expanded) "收起" else "换版本", style = MaterialTheme.typography.labelMedium)
                Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.size(17.dp).graphicsLayer {
                    rotationZ = if (expanded) 180f else 0f
                })
            }
        }
        ExperienceReveal(expanded) {
            Box(Modifier.fillMaxWidth().heightIn(max = 176.dp)) {
                Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(end = 8.dp)) {
                    alternatives.forEach { choice -> key(choice.storageId) {
                        val chosen = choice.storageId == variant.storageId
                        MotionTextButton({
                            expanded = false
                            if (!chosen) onChoose(choice)
                        }, enabled = enabled, modifier = Modifier.fillMaxWidth().semantics { selected = chosen },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                            ChapterSourceLogo(choice.sourceId, choice.sourceName, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(choice.sourceName, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
                                Text(listOf(choice.language, choice.edition, choice.scanlator, choice.title)
                                    .filter(String::isNotBlank).joinToString(" · "), color = colors.onSurfaceVariant,
                                    style = MaterialTheme.typography.labelSmall)
                            }
                            if (chosen) Icon(Icons.Outlined.Check, "当前备用版本", Modifier.size(16.dp))
                        }
                    } }
                }
                DesktopVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun RepairSideTabs(side: RepairImageSide, referenceIndex: Int, primaryIndex: Int, targetIndex: Int,
    onSelect: (RepairImageSide) -> Unit, modifier: Modifier) {
    FittedChoiceTabs(selected = side.ordinal,
        labels = listOf("${if (referenceIndex == primaryIndex) "原页" else "邻页"} ${referenceIndex + 1}", "备用 ${targetIndex + 1}"),
        choose = { onSelect(RepairImageSide.entries[it]) }, modifier = modifier, enabled = true)
}

@Composable
private fun RepairImageHeading(side: RepairImageSide, referenceIndex: Int,
    content: ReaderRepairSelection, primarySource: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val reference = side == RepairImageSide.REFERENCE
        ChapterSourceLogo(if (reference) primarySource else content.variant.sourceId,
            if (reference) primarySource else content.variant.sourceName, Modifier.size(18.dp))
        Text(if (reference) "${if (referenceIndex == content.primaryIndex) "原页" else "邻页参考"} ${referenceIndex + 1}"
            else "${content.variant.sourceName} · ${content.targetIndex + 1}", style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun RepairComparisonImage(side: RepairImageSide, referenceIndex: Int, content: ReaderRepairSelection,
    references: Map<Int, Page>, pages: List<Page>, headers: Map<String, String>, source: String,
    referenceState: ReaderImageState, backupZoom: ZoomableState,
    enlarged: Boolean, interactive: Boolean, modifier: Modifier, onInspect: (() -> Unit)?) {
    val interaction = remember { MutableInteractionSource() }
    val inspect = if (onInspect != null) Modifier.clickable(enabled = interactive,
        interactionSource = interaction, indication = null, role = Role.Button,
        onClickLabel = "放大查看", onClick = onInspect).motionPress(interaction, interactive) else Modifier
    Box(modifier.then(inspect).clip(RoundedCornerShape(9.dp))
        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = .04f)), contentAlignment = Alignment.Center) {
        if (side == RepairImageSide.REFERENCE) {
            val page = references[referenceIndex] ?: pages.getOrNull(referenceIndex)
            if (page != null) key(page, headers, source) {
                RepairReferenceImage(page, headers, source, referenceIndex, referenceState, enlarged, interactive)
            } else RepairMissingReference()
        } else {
            content.preview?.let { preview -> key(preview) {
                val context = LocalMangaContext.current
                val painter = remember(preview, context) { preview.image.asPainter(imagePlatformContext(context)) }
                if (enlarged) {
                    // Use the same Telephoto painter/gesture wiring as PortableReaderZoomableImage.
                    // This is the prepared preview; inspecting it never starts another source request.
                    val zoom = backupZoom
                    zoom.contentScale = ContentScale.Fit
                    zoom.contentAlignment = Alignment.Center
                    zoom.setContentLocation(ZoomableContentLocation.scaledInsideAndCenterAligned(painter.intrinsicSize))
                    Image(painter, "备用来源 ${content.variant.sourceName} 第 ${content.targetIndex + 1} 页预览",
                        Modifier.fillMaxSize().zoomable(zoom, enabled = interactive),
                        contentScale = ContentScale.Inside)
                } else Image(painter, "备用来源 ${content.variant.sourceName} 第 ${content.targetIndex + 1} 页预览",
                    Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            } }
            if (content.phase == ReaderRepairPhase.DIRECTORY || content.phase == ReaderRepairPhase.IMAGE) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MotionBusyIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    if (platformKind == PlatformKind.DESKTOP) Text(
                        if (content.phase == ReaderRepairPhase.DIRECTORY) "正在读取备用目录" else "正在准备备用预览",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else if (content.preview == null) Icon(Icons.Outlined.ImageNotSupported, "备用页尚不可用",
                Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (onInspect != null) Icon(Icons.Outlined.OpenInFull, null,
            Modifier.align(Alignment.TopEnd).padding(10.dp).size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun RepairReferenceImage(page: Page, headers: Map<String, String>, source: String,
    index: Int, image: ReaderImageState, enlarged: Boolean, interactive: Boolean) {
    val context = LocalMangaContext.current
    val policy = remember(context) { ExperiencePolicyStore.get(context) }
    val budget by policy.state.collectAsState()
    var unavailable by remember(page, headers, source, enlarged) { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val size = readerPreviewSize(with(density) { maxWidth.roundToPx() }, with(density) { maxHeight.roundToPx() },
            budget.runtime.previewWidthPx, budget.runtime.previewHeightPx)
        val request = remember(page, headers, source, size, enlarged) {
            readerPageRequest(context, page, headers, source).readerCacheOnly().size(size.width, size.height)
                .listener(onSuccess = { _, _ -> unavailable = false }, onError = { _, _ -> unavailable = true }).build()
        }
        if (enlarged) {
            ReaderZoomableImage(request, "原来源 $source 第 ${index + 1} 页，本机参考",
                Modifier.fillMaxSize(), image, gesturesEnabled = interactive && !unavailable)
            (image.detailError ?: image.detailNotice)?.let { message ->
                Text(message, Modifier.align(Alignment.BottomCenter).padding(8.dp),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else AsyncImage(request, "原来源 $source 第 ${index + 1} 页，本机参考",
            Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        if (unavailable) RepairMissingReference()
    }
}

@Composable
private fun RepairMissingReference() {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(Icons.Outlined.ImageNotSupported, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("本机无参考图", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun RepairReferenceStrip(primaryIndex: Int, selectedIndex: Int, references: Map<Int, Page>, pages: List<Page>,
    headers: Map<String, String>, source: String, enabled: Boolean, onSelect: (Int) -> Unit) {
    val context = LocalMangaContext.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Top) {
        listOf(primaryIndex - 1, primaryIndex, primaryIndex + 1).filter { it in pages.indices }.forEach { index ->
            val page = references[index] ?: pages[index]
            key(index, page, headers, source) {
                val interaction = remember { MutableInteractionSource() }
                var unavailable by remember { mutableStateOf(false) }
                val request = remember(page, headers, source) {
                    readerPageRequest(context, page, headers, source).readerCacheOnly().size(160, 256).build()
                }
                val shape = RoundedCornerShape(9.dp)
                val outline = if (index == selectedIndex) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, shape)
                    else Modifier
                Column(Modifier.weight(1f).clip(shape).then(outline)
                    .clickable(enabled = enabled, interactionSource = interaction, indication = null, role = Role.Button,
                        onClickLabel = "查看本机参考", onClick = { onSelect(index) }).motionPress(interaction, enabled)
                    .semantics { selected = index == selectedIndex }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(60.dp)
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = .04f)), contentAlignment = Alignment.Center) {
                        AsyncImage(request, "原来源 $source 第 ${index + 1} 页，本机参考", Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit, onSuccess = { unavailable = false }, onError = { unavailable = true })
                        if (unavailable) Icon(Icons.Outlined.ImageNotSupported, "本机无参考图", Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(Modifier.heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("${index + 1}${if (index == primaryIndex) " · 原页" else ""}",
                            style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center,
                            color = if (index == selectedIndex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun RepairTargetNavigation(content: ReaderRepairSelection, targetText: String, onTargetText: (String) -> Unit,
    target: Int?, enabled: Boolean, onShow: (Int) -> Unit) {
    val desktop = platformKind == PlatformKind.DESKTOP
    val colors = MaterialTheme.colorScheme
    val count = content.pages.size
    val canEdit = enabled && count > 0
    var held by remember(content.primaryIndex, content.variant.storageId, count) { mutableStateOf<ReaderJumpPress?>(null) }
    val enter = if (!desktop) Modifier else Modifier.onFocusChanged { if (!it.isFocused) held = null }
        .onPreviewKeyEvent { event ->
            if (event.key != Key.Enter && event.key != Key.NumPadEnter) return@onPreviewKeyEvent false
            if (!canEdit || event.isAltPressed || event.isCtrlPressed || event.isMetaPressed || event.isShiftPressed) {
                held = null
                return@onPreviewKeyEvent false
            }
            val press = held
            if (event.type == KeyEventType.KeyDown && press == null) held = ReaderJumpPress(event.key, targetText, target)
            if (event.type == KeyEventType.KeyUp) {
                held = null
                if (press != null && press.key == event.key && press.text == targetText && target != null &&
                    press.destination == target) onShow(target)
            }
            true
        }
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val showTotal = maxWidth >= 228.dp * LocalDensity.current.fontScale
        val previous = if (desktop) "前一张备用页 · PgUp" else "前一张备用页"
        val following = if (desktop) "后一张备用页 · PgDn" else "后一张备用页"
        Row(Modifier.widthIn(max = 336.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        MotionIconButton({ onShow(content.targetIndex - 1) }, modifier = Modifier.size(44.dp),
            enabled = canEdit && content.targetIndex > 0, tooltip = previous) {
            Icon(Icons.Outlined.ArrowBack, previous, Modifier.size(19.dp))
        }
        val invalid = count > 0 && target == null
        Row(Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
            .background((if (invalid) colors.error else colors.onSurface).copy(alpha = .06f)),
            verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(if (count == 0) "" else targetText,
                { onTargetText(it.trim().take(ReaderPageInputLimit + 1)) }, enabled = canEdit, singleLine = true,
                modifier = Modifier.weight(1f).then(enter).heightIn(min = 44.dp)
                    .padding(vertical = 12.dp, horizontal = 6.dp)
                    .semantics { contentDescription = "备用页码，共 ${count} 页" },
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    textAlign = TextAlign.Center, color = if (invalid) colors.error else colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { if (canEdit) target?.let(onShow) }))
            if (showTotal) Text("/ ${count.takeIf { it > 0 } ?: "—"}", Modifier.padding(end = 10.dp),
                style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        }
        MotionIconButton({ onShow(content.targetIndex + 1) }, modifier = Modifier.size(44.dp),
            enabled = canEdit && content.targetIndex < content.pages.lastIndex, tooltip = following) {
            Icon(Icons.Outlined.ArrowForward, following, Modifier.size(19.dp))
        }
        }
    }
}

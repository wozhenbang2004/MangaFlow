package dev.mangaflow.novel

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.tracking.MangaTrackingProgress
import dev.mangaflow.tracking.MangaTrackingProvider
import dev.mangaflow.tracking.MangaTrackingStatus
import dev.mangaflow.ui.AccountReviewList
import dev.mangaflow.ui.DesktopSectionTabs
import dev.mangaflow.ui.LocalMangaWindow
import dev.mangaflow.ui.PreferenceHeading
import dev.mangaflow.ui.accountReviewRow
import dev.mangaflow.ui.motion.MotionBottomSheet
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionOutlinedButton
import dev.mangaflow.ui.motion.MotionTabs
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.settingsInputColors

@Composable
internal fun NovelTrackingSheet(
    controller: NovelTrackingController,
    book: NovelBook,
    volume: NovelVolume?,
    chapters: List<NovelChapter>,
    resume: NovelCheckpoint?,
    onContinueReading: (String, String) -> Unit,
    onManageAccounts: () -> Unit,
    onDismiss: () -> Unit,
) {
    DisposableEffect(controller, book.key) {
        controller.open(book.key)
        onDispose { controller.close(book.key) }
    }
    val state by controller.state.collectAsState()
    val accountState by controller.accountState.collectAsState()
    val colors = MaterialTheme.colorScheme
    val uri = LocalUriHandler.current
    val desktop = platformKind == PlatformKind.DESKTOP
    var providerIndex by remember(book.key, state.ready, accountState.ready) {
        val initial = state.bindings.firstOrNull {
            it.book == book.key && accountState.accounts[it.provider]?.ownerId == it.owner
        }?.provider ?: MangaTrackingProvider.entries.firstOrNull { it in accountState.accounts }
        mutableIntStateOf(initial?.ordinal ?: 0)
    }
    val provider = MangaTrackingProvider.entries[providerIndex]
    val account = accountState.accounts[provider]
    val bound = account?.let { active -> state.bindings.firstOrNull { it.matches(book.key, provider, active.ownerId) } }
    val review = state.reviews[provider]?.takeIf { state.book == book.key && it.remote.ownerId == account?.ownerId }
    val comparison = review?.takeIf { it.remote.subject.id == bound?.subject?.id }
    val version = review?.takeUnless { it === comparison }
    val candidates = state.candidates[provider]?.takeIf { state.book == book.key && it.owner == account?.ownerId }?.results.orEmpty()
    val enabled = state.ready && state.book == book.key && !state.busy && account != null
    val otherAccountHasRecords = state.bindings.any {
        it.book == book.key && it.provider == provider && it.owner != account?.ownerId &&
            (it.pending != null || it.automatic?.issue != null || it.automatic?.completed?.isNotEmpty() == true)
    }

    LaunchedEffect(book.key, state.ready, provider, account?.ownerId, bound?.subject?.id) {
        if (enabled && bound != null && review == null) controller.review(provider)
    }

    var showSearch by remember(book.key, provider, bound?.subject?.id) { mutableStateOf(bound == null) }
    var query by remember(book.key, provider) { mutableStateOf(book.title) }
    var subjectId by remember(book.key, provider) { mutableStateOf("") }
    var linkFailure by remember(book.key, provider) { mutableStateOf(false) }
    var chapterText by remember(comparison?.token, bound?.local) { mutableStateOf(bound?.local?.chapters?.toString().orEmpty()) }
    var volumeText by remember(comparison?.token, bound?.local) { mutableStateOf(bound?.local?.volumes?.toString().orEmpty()) }
    var status by remember(comparison?.token, bound?.local) {
        mutableStateOf(bound?.local?.status ?: comparison?.remote?.progress?.status ?: MangaTrackingStatus.READING)
    }
    val availableChapters = remember(volume?.id, chapters) {
        chapters.filterNot(NovelChapter::locked).distinctBy(NovelChapter::id)
    }
    val recent = resume?.takeIf { it.book.key == book.key && it.volumeId == volume?.id }?.chapter
        ?.let { saved -> availableChapters.firstOrNull { it.id == saved.id } }
    var selectingAnchor by remember(comparison?.token, volume?.id) { mutableStateOf(false) }
    var chapterQuery by remember(comparison?.token, volume?.id) { mutableStateOf("") }
    val matchingChapters = remember(availableChapters, chapterQuery) {
        availableChapters.filter { it.title.contains(chapterQuery.trim(), ignoreCase = true) }
    }
    var anchorId by remember(comparison?.token, volume?.id) { mutableStateOf<String?>(null) }
    var confirmPush by remember(comparison?.token) { mutableStateOf(false) }
    var confirmUnlink by remember(bound?.subject?.id, provider) { mutableStateOf(false) }
    var confirmAuto by remember(bound?.subject?.id, provider, account?.ownerId, comparison?.token) { mutableStateOf(false) }
    val anchor = volume?.let { current ->
        availableChapters.firstOrNull { it.id == anchorId }?.let { chapter ->
            NovelTrackingPosition(current.id, chapter.id, chapter.title)
        }
    }
    val draft = chapterText.toIntOrNull()?.let { readChapters ->
        volumeText.toIntOrNull()?.let { readVolumes -> MangaTrackingProgress(status, readChapters, readVolumes) }
    }
    val limit = comparison?.remote?.subject
    val draftAllowed = draft != null && !(
        (limit?.chapters?.let { draft.chapters > it } == true) ||
            (limit?.volumes?.let { draft.volumes > it } == true) ||
            (provider == MangaTrackingProvider.BANGUMI && status == MangaTrackingStatus.REPEATING))
    val knownPosition = bound?.let { it.anchorFor(it.local)?.position }
    val changeProvider: (Int) -> Unit = { providerIndex = it; linkFailure = false }
    val submitSearch: () -> Unit = { if (enabled && query.isNotBlank()) controller.search(provider, query) }

    MotionBottomSheet(onDismissRequest = onDismiss, desktopWidth = 740.dp,
        containerColor = colors.surface.copy(alpha = 1f)) { dismiss ->
        val window = LocalMangaWindow.current
        Column(Modifier.fillMaxWidth().heightIn(max = if (desktop) window.height.coerceAtMost(760.dp) else window.panelHeight)) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 6.dp, top = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    PreferenceHeading("轻小说进度同步")
                    Text(book.title, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
                }
                MotionIconButton(onClick = dismiss, modifier = Modifier.size(48.dp), tooltip = "关闭轻小说进度同步") {
                    Icon(Icons.Outlined.Close, "关闭", Modifier.size(20.dp))
                }
            }
            AccountReviewList(Modifier.weight(1f, fill = false),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item(key = "provider") {
                    val labels = MangaTrackingProvider.entries.map { it.label }
                    if (desktop) DesktopSectionTabs(providerIndex, labels, changeProvider, Modifier.fillMaxWidth())
                    else MotionTabs(providerIndex, labels, onSelect = changeProvider,
                        modifier = Modifier.fillMaxWidth(), controlHeight = 46.dp, fullWidthIndicator = true,
                        track = colors.onSurface.copy(alpha = .045f))
                }
                if (state.busy) item(key = "busy") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                        MotionBusyIndicator(Modifier.size(18.dp))
                        NovelTrackingHint("正在核对服务进度…")
                    }
                }
                val feedback = if (linkFailure) "无法打开原站，请检查默认浏览器。" else state.error ?: state.message
                if (feedback != null) item(key = "feedback") {
                    Text(feedback, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (linkFailure || state.error != null) colors.error else colors.onSurfaceVariant)
                }
                item(key = "account") {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(account?.displayName ?: provider.label, style = MaterialTheme.typography.titleSmall)
                            NovelTrackingHint(if (account == null) "尚未连接账号" else provider.label + " · 账号 " + account.ownerId)
                        }
                        MotionTextButton(onClick = { onDismiss(); onManageAccounts() }, enabled = !state.busy) {
                            Text(if (account == null) "连接账号" else "管理账号")
                        }
                    }
                }
                if (otherAccountHasRecords) item(key = "other-account-pending") {
                    NovelTrackingHint("其他已连接过的账号保留了此作品的待核对记录。重新连接该账号即可查看。")
                }
                if (account != null && state.ready) {
                    if (bound != null) item(key = "bound") {
                        Row(Modifier.fillMaxWidth().accountReviewRow(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(bound.subject.title, style = MaterialTheme.typography.titleSmall)
                                NovelTrackingHint(bound.subject.subtitle)
                            }
                            MotionIconButton(onClick = {
                                linkFailure = runCatching { uri.openUri(bound.subject.url) }.isFailure
                            }, modifier = Modifier.size(44.dp), tooltip = "打开绑定的小说条目") {
                                Icon(Icons.Outlined.OpenInNew, "打开原站", Modifier.size(18.dp))
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MotionOutlinedButton(onClick = { controller.review(provider) }, enabled = enabled,
                                modifier = Modifier.weight(1f).heightIn(min = 44.dp)) { Text("重新对照") }
                            MotionTextButton(onClick = { showSearch = !showSearch }, enabled = enabled) {
                                Text(if (showSearch) "收起搜索" else "更换条目")
                            }
                        }
                        bound.pending?.let { pending ->
                            NovelTrackingHint("待核对的提交 · " + novelProgressLabel(pending))
                        }
                    }
                    if (showSearch || bound == null) {
                        item(key = "lookup") {
                            NovelTrackingInput(query, { query = it.take(200) }, "搜索小说名称", enabled,
                                modifier = Modifier.fillMaxWidth(), submit = submitSearch)
                            MotionOutlinedButton(onClick = submitSearch, enabled = enabled && query.isNotBlank(),
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("搜索 " + provider.label + " 小说") }
                        }
                        if (state.candidates[provider]?.owner == account.ownerId && candidates.isEmpty() && !state.busy) {
                            item(key = "empty-result") { NovelTrackingHint("未找到匹配的小说，可尝试原名或输入条目 ID。") }
                        }
                        items(candidates, key = { "novel-" + provider.id + "-" + it.id }) { result ->
                            MotionTextButton(onClick = { controller.review(provider, result.id) }, enabled = enabled,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
                                Column(Modifier.fillMaxWidth().accountReviewRow(version?.remote?.subject?.id == result.id)) {
                                    Text(result.title, color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    NovelTrackingHint(result.subtitle)
                                }
                            }
                        }
                        item(key = "id") {
                            val canRead = enabled && subjectId.toIntOrNull()?.let { it > 0 } == true
                            val read: () -> Unit = { if (canRead) controller.review(provider, subjectId) }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                NovelTrackingInput(subjectId, { subjectId = it.digits() }, "原站小说条目 ID", enabled,
                                    modifier = Modifier.weight(1f), number = true, submit = read)
                                MotionTextButton(onClick = read, enabled = canRead) { Text("读取") }
                            }
                        }
                    }
                    if (version != null) item(key = "version") {
                        Column(Modifier.fillMaxWidth().accountReviewRow(selected = true),
                            verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("确认小说版本", style = MaterialTheme.typography.titleSmall)
                            Text(version.remote.subject.title, style = MaterialTheme.typography.bodyLarge)
                            NovelTrackingHint(version.remote.subject.subtitle)
                            NovelTrackingHint("云端 · " + novelProgressLabel(version.remote.progress))
                            MotionTextButton(onClick = {
                                linkFailure = runCatching { uri.openUri(version.remote.subject.url) }.isFailure
                            }) { Text("查看原站条目") }
                        }
                        MotionButton(onClick = {
                            controller.bind(provider, version.token)
                            showSearch = false
                        }, enabled = enabled && bound?.pending == null, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text("绑定这本小说与此版本")
                        }
                    }
                    if (bound != null && comparison != null) {
                        item(key = "compare") {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                NovelTrackingComparison("本机追踪", bound.local, Modifier.weight(1f))
                                NovelTrackingComparison(provider.label + " 云端", comparison.remote.progress, Modifier.weight(1f))
                            }
                            val totals = listOfNotNull(limit?.chapters?.let { "全 $it 章" }, limit?.volumes?.let { "全 $it 卷" })
                            if (totals.isNotEmpty()) NovelTrackingHint(totals.joinToString(" · "))
                        }
                        item(key = "draft") {
                            Text("所选进度", style = MaterialTheme.typography.titleSmall)
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                                MangaTrackingStatus.entries.filter {
                                    provider != MangaTrackingProvider.BANGUMI || it != MangaTrackingStatus.REPEATING
                                }.forEach { option ->
                                    MotionTextButton(onClick = { status = option; confirmPush = false }, enabled = enabled,
                                        modifier = Modifier.semantics { selected = status == option },
                                        colors = ButtonDefaults.textButtonColors(
                                            contentColor = if (status == option) colors.primary else colors.onSurfaceVariant)) {
                                        Text(option.label, fontWeight = if (status == option) FontWeight.SemiBold else FontWeight.Normal)
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                NovelTrackingInput(chapterText, { chapterText = it.digits(); confirmPush = false },
                                    "已读章数", enabled, Modifier.weight(1f), number = true)
                                NovelTrackingInput(volumeText, { volumeText = it.digits(); confirmPush = false },
                                    "已读卷数", enabled, Modifier.weight(1f), number = true)
                            }
                            if (draft != null && !draftAllowed) NovelTrackingHint("所选进度超过此版本的总章数或总卷数。")
                        }
                        item(key = "anchor") {
                            if (volume != null && availableChapters.isNotEmpty()) {
                                Text("对应本机章节", style = MaterialTheme.typography.titleSmall)
                                NovelTrackingHint(volume.title)
                                if (anchor != null) NovelTrackingHint("所选位置 · " + anchor.title)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (recent != null) MotionTextButton(onClick = {
                                        anchorId = recent.id; selectingAnchor = false; confirmPush = false
                                    }, enabled = enabled) { Text("标记上次阅读") }
                                    MotionTextButton(onClick = { selectingAnchor = !selectingAnchor }, enabled = enabled) {
                                        Text(if (selectingAnchor) "收起章节" else "选择章节")
                                    }
                                    if (anchorId != null) MotionTextButton(onClick = { anchorId = null; confirmPush = false },
                                        enabled = enabled) { Text("清除选择") }
                                }
                            } else NovelTrackingHint("在作品目录打开一卷后，可将此进度关联到其中一章。")
                        }
                        if (selectingAnchor) {
                            item(key = "anchor-query") {
                                NovelTrackingInput(chapterQuery, { chapterQuery = it.take(150) }, "查找本卷章节", enabled)
                            }
                            if (matchingChapters.isEmpty()) item(key = "anchor-empty") { NovelTrackingHint("本卷没有匹配章节。") }
                            items(matchingChapters, key = { "anchor-" + it.id }) { chapter ->
                                MotionTextButton(onClick = {
                                    anchorId = chapter.id; selectingAnchor = false; confirmPush = false
                                }, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
                                    Text(chapter.title, Modifier.fillMaxWidth(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        item(key = "apply") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (confirmPush && draft != null) {
                                    NovelTrackingHint("将写入 " + provider.label + " · " + novelProgressLabel(draft))
                                }
                                MotionButton(onClick = {
                                    if (draft != null && draftAllowed) {
                                        if (!confirmPush) confirmPush = true
                                        else {
                                            confirmPush = false
                                            controller.push(provider, comparison.token, draft, anchor)
                                        }
                                    }
                                }, enabled = enabled && draftAllowed, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                    Text(if (confirmPush) "确认写入 " + provider.label else "回写到 " + provider.label)
                                }
                                MotionOutlinedButton(onClick = {
                                    confirmPush = false; controller.adoptRemote(provider, comparison.token)
                                }, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp)) {
                                    Text("采用云端进度")
                                }
                                MotionTextButton(onClick = {
                                    if (draft != null && draftAllowed) controller.keepLocal(provider, comparison.token, draft, anchor)
                                }, enabled = enabled && draftAllowed) { Text("只保存本机进度") }
                            }
                        }
                    }
                    if (bound != null) item(key = "automatic") {
                        HorizontalDivider(color = colors.outline.copy(alpha = .12f))
                        Text("自动回写进度", style = MaterialTheme.typography.titleSmall)
                        val automatic = bound.automatic
                        if (automatic == null) {
                            val hasAnchor = bound.anchors.any {
                                (it.chapters > 0 || it.volumes > 0) &&
                                    bound.anchorAt(it.position.volumeId, it.position.chapterId) == it
                            }
                            NovelTrackingHint(if (hasAnchor) "读完已关联且连续的下一章或卷后，回写到 " + provider.label + "。"
                                else "先将已读章卷关联到真实目录位置，并保存本机进度。")
                            if (confirmAuto) NovelTrackingHint("将仅为当前账号和已绑定的小说启用。")
                            MotionOutlinedButton(onClick = {
                                if (!confirmAuto) confirmAuto = true
                                else {
                                    confirmAuto = false
                                    controller.setAutomatic(provider, true, comparison?.token)
                                }
                            }, enabled = enabled && hasAnchor && comparison != null && bound.pending == null) {
                                Text(if (confirmAuto) "确认开启自动回写" else "开启自动回写")
                            }
                        } else {
                            NovelTrackingHint("已开启 · 云端基线 " + novelProgressLabel(automatic.remote))
                            if (automatic.completed.isNotEmpty()) {
                                NovelTrackingHint("已记录 " + automatic.completed.size + " 个待推进的目录位置。")
                            }
                            automatic.issue?.let { NovelTrackingHint(it) }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (automatic.issue != null && bound.pending == null) {
                                    MotionOutlinedButton(onClick = { controller.retryAutomatic(provider) },
                                        enabled = enabled) { Text("重试") }
                                }
                                MotionTextButton(onClick = { controller.setAutomatic(provider, false, null) }, enabled = enabled) {
                                    Text("关闭自动回写")
                                }
                            }
                        }
                    }
                    if (bound != null) item(key = "more") {
                        if (knownPosition != null) MotionTextButton(onClick = {
                            onDismiss(); onContinueReading(knownPosition.volumeId, knownPosition.chapterId)
                        }, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
                            Text("打开已确认位置 · " + knownPosition.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        HorizontalDivider(color = colors.outline.copy(alpha = .12f))
                        MotionTextButton(onClick = {
                            if (!confirmUnlink) confirmUnlink = true
                            else { confirmUnlink = false; controller.unlink(provider) }
                        }, enabled = enabled && bound.pending == null) {
                            Text(if (confirmUnlink) "确认解除本机绑定" else "解除本机绑定")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NovelTrackingInput(
    value: String, onValue: (String) -> Unit, label: String, enabled: Boolean,
    modifier: Modifier = Modifier.fillMaxWidth(), number: Boolean = false, submit: (() -> Unit)? = null,
) {
    OutlinedTextField(value, onValue, modifier = modifier, enabled = enabled, singleLine = true,
        label = { Text(label) }, shape = RoundedCornerShape(16.dp), colors = settingsInputColors(),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false,
            imeAction = if (submit == null) ImeAction.Default else ImeAction.Done,
            keyboardType = if (number) KeyboardType.Number else KeyboardType.Text),
        keyboardActions = if (submit != null) KeyboardActions(onDone = { if (enabled) submit() }) else KeyboardActions.Default)
}

@Composable
private fun NovelTrackingHint(value: String) {
    Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun NovelTrackingComparison(label: String, progress: MangaTrackingProgress, modifier: Modifier) {
    Column(modifier.accountReviewRow(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        NovelTrackingHint(label)
        Text(novelProgressLabel(progress), style = MaterialTheme.typography.bodyMedium)
    }
}

private fun novelProgressLabel(value: MangaTrackingProgress): String =
    (value.status?.label ?: "未收藏") + " · " + value.chapters + " 章 · " + value.volumes + " 卷"

private fun String.digits(): String = filter { it in '0'..'9' }.take(10)

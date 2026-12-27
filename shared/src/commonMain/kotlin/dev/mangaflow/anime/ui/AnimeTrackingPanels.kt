package dev.mangaflow.anime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.anime.*
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.tracking.MangaTrackingAuthorization
import dev.mangaflow.tracking.MangaTrackingProvider
import dev.mangaflow.ui.*
import dev.mangaflow.ui.motion.*
import dev.mangaflow.ui.platform.NativeTrackingWebsiteLogin
import dev.mangaflow.ui.platform.trackingWebsiteLoginSupported

@Composable
internal fun AnimeTrackingPanel(visible: Boolean, state: AnimeScreenState, controller: AnimeController,
    backdrop: HazeState, onDismiss: () -> Unit, onReview: () -> Unit) {
    var providerIndex by remember { mutableIntStateOf(0) }
    val provider = if (providerIndex == 0) "anime-bangumi" else "anime-anilist"
    val account = state.accounts.firstOrNull { it.providerId == provider }
    var token by remember(provider) { mutableStateOf("") }
    var manualCredential by remember(provider) { mutableStateOf(false) }
    var websiteError by remember(provider) { mutableStateOf<String?>(null) }
    var authorization by remember(controller) { mutableStateOf<MangaTrackingAuthorization?>(null) }
    val loginVisible by rememberUpdatedState(visible)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val websiteSupported = trackingWebsiteLoginSupported()
    val websiteConfigured = controller.trackingWebsiteConfigured(provider)
    fun closeWebsite(id: String) {
        controller.cancelTrackingWebsite(id)
        if (authorization?.id == id) authorization = null
    }
    fun openWebsite(registering: Boolean) {
        authorization?.let { closeWebsite(it.id) }
        websiteError = null
        manualCredential = false
        token = ""
        authorization = controller.beginTrackingWebsite(provider, registering)
    }
    val dismiss: () -> Unit = {
        authorization?.let { closeWebsite(it.id) }
        token = ""
        manualCredential = false
        websiteError = null
        onDismiss()
    }
    var remoteId by remember(provider, state.detail?.subject?.id) { mutableStateOf("") }
    var requestedReview by remember { mutableStateOf(false) }
    var previousReviewIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val accountName = animeProviderName(provider)
    LaunchedEffect(visible) {
        if (!visible) {
            authorization?.let { closeWebsite(it.id) }
            token = ""
            manualCredential = false
            websiteError = null
            requestedReview = false
        }
    }
    DisposableEffect(controller, lifecycle, authorization?.id) {
        val opened = authorization
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && opened != null && authorization?.id == opened.id)
                closeWebsite(opened.id)
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            opened?.let { controller.cancelTrackingWebsite(it.id) }
        }
    }
    LaunchedEffect(state.syncing, state.reviews) {
        if (requestedReview && !state.syncing) {
            requestedReview = false
            if (state.reviews.any { it.id !in previousReviewIds &&
                    it.providerId == provider && it.subjectId == state.detail?.subject?.id }) {
                onDismiss()
                onReview()
            }
        }
    }
    val website = authorization.takeIf { visible }
    MotionDialog(visible, onDismissRequest = dismiss, maximumWidth = animePanelWidth(if (website == null) 816.dp else 920.dp, 540.dp),
        properties = animePanelDialogProperties) {
        val detail = state.detail
        val reviewBlock = detail?.let { trackingReviewBlock(it, state, provider) }
        AnimePanelSurface(backdrop) {
            val availableHeight = LocalMangaWindow.current.panelHeight
            Column(Modifier.fillMaxWidth().then(if (website != null) Modifier.height(availableHeight.coerceAtMost(720.dp))
                else Modifier.heightIn(max = availableHeight))) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 6.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (website != null) MotionIconButton(onClick = { closeWebsite(website.id) },
                        modifier = Modifier.size(44.dp), tooltip = "返回追番账号") {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", Modifier.size(20.dp))
                    }
                    val title = when {
                        website != null -> (if (website.registering) "注册 " else "登录 ") + website.provider.label
                        detail == null -> "追番账号"
                        else -> "追番同步"
                    }
                    Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    MotionIconButton(onClick = dismiss, modifier = Modifier.size(44.dp), tooltip = "关闭追番账号") {
                        Icon(Icons.Outlined.Close, "关闭", Modifier.size(20.dp))
                    }
                }
                if (website != null) {
                    key(website.id) {
                        var loading by remember { mutableStateOf(true) }
                        val domain = when (website.provider) {
                            MangaTrackingProvider.BANGUMI -> if (website.registering) "bgm.tv" else "next.bgm.tv"
                            MangaTrackingProvider.ANILIST -> "anilist.co"
                        }
                        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (loading) MotionBusyIndicator(Modifier.size(16.dp))
                            AnimeQuietLabel(if (loading) "正在打开 $domain" else "官方页面 · $domain", Modifier.weight(1f))
                            if (website.registering && websiteConfigured) {
                                MotionTextButton(onClick = { openWebsite(false) }, modifier = Modifier.heightIn(min = 44.dp)) {
                                    Text("注册后登录")
                                }
                            }
                        }
                        NativeTrackingWebsiteLogin(authorization = website,
                            onCancel = ::closeWebsite,
                            onCredential = { id, credential ->
                                if (loginVisible && authorization?.id == id) {
                                    controller.completeTrackingWebsite(id, credential)
                                    authorization = null
                                } else controller.cancelTrackingWebsite(id)
                            },
                            onLoading = { if (authorization?.id == website.id) loading = it },
                            onError = { message ->
                                if (loginVisible && authorization?.id == website.id) {
                                    websiteError = message
                                    closeWebsite(website.id)
                                }
                            }, modifier = Modifier.fillMaxWidth().weight(1f).padding(12.dp))
                    }
                    return@Column
                }
                val services = listOf("Bangumi", "AniList")
                val selectService: (Int) -> Unit = { providerIndex = it; requestedReview = false }
                AnimePaneLayout(Modifier.weight(1f, fill = false), selectionKey = provider, compactHeader = {
                    MotionTabs(providerIndex, services, onSelect = selectService,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).motionInputGate(!state.syncing),
                        controlHeight = 44.dp)
                }, sidebar = {
                    services.forEachIndexed { index, name ->
                        val id = if (index == 0) "anime-bangumi" else "anime-anilist"
                        val identity = state.accounts.firstOrNull { it.providerId == id }
                        AnimePaneChoice(name, providerIndex == index, { selectService(index) },
                            detail = identity?.let { it.displayName.ifBlank { it.ownerId } } ?: "未连接", enabled = !state.syncing)
                    }
                }) { wide ->
                    key(provider) {
                        AnimeScrollableList(Modifier.fillMaxWidth().weight(1f, fill = false),
                            contentPadding = PaddingValues(start = if (wide) 6.dp else 20.dp, end = 20.dp, top = 14.dp, bottom = 18.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            if (wide && detail != null) item(key = "subject") {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    AnimePoster(detail.subject, Modifier.size(44.dp, 64.dp))
                                    Text(detail.subject.title, style = animeWorkTitleStyle(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            item {
                                Text("同步追番状态和已看集数。播放位置保存在这台设备。",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (reviewBlock != null && account == null) item {
                                AnimeSectionTitle(reviewBlock.first, reviewBlock.second)
                            }
                            websiteError?.let { message -> item(key = "website-login-error") {
                                Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            } }
                            if (account == null) {
                                item {
                                    AnimeSectionTitle("连接 $accountName", if (detail == null)
                                        "连接后，可从支持的番剧详情核对进度" else null)
                                }
                                if (websiteSupported && websiteConfigured) item {
                                    MotionButton(onClick = { openWebsite(false) }, enabled = !state.syncing,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                        Text(if (state.syncing) "正在核对账号" else "登录 $accountName")
                                    }
                                    AnimeQuietLabel(if (providerIndex == 0) "在官方页面登录并确认创建授权后，会返回这里核对账号。"
                                        else "在官方页面授权后，会返回这里核对账号。", Modifier.padding(top = 6.dp))
                                } else item {
                                    AnimeQuietLabel(if (websiteSupported) "当前安装包的 AniList 登录尚未配置。"
                                        else "当前设备的网页授权窗口不可用，可使用已有访问令牌连接。")
                                }
                                item {
                                    if (websiteSupported) MotionTextButton(onClick = { openWebsite(true) }, enabled = !state.syncing,
                                        modifier = Modifier.heightIn(min = 44.dp)) { Text("注册 $accountName") }
                                    MotionTextButton(onClick = {
                                        manualCredential = !manualCredential
                                        token = ""
                                    }, enabled = !state.syncing, modifier = Modifier.heightIn(min = 44.dp)) {
                                        Text("使用已有访问令牌")
                                        Icon(if (manualCredential) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                            if (manualCredential) "收起" else "展开", Modifier.size(17.dp))
                                    }
                                }
                                if (manualCredential) item {
                                    AnimeTextField(token, { token = it }, "$accountName 访问令牌", secret = true,
                                        enabled = !state.syncing)
                                    MotionButton(onClick = {
                                        controller.connectTracking(provider, token)
                                        token = ""
                                        websiteError = null
                                    }, enabled = token.isNotBlank() && !state.syncing,
                                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp)) {
                                        Text(if (state.syncing) "正在核对账号" else "连接并核对账号")
                                    }
                                }
                            } else {
                                item {
                                    Row(
                                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                            .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(Icons.Outlined.AccountCircle, null, Modifier.size(22.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(account.displayName.ifBlank { account.ownerId }, style = MaterialTheme.typography.titleMedium)
                                            AnimeQuietLabel(accountName + " · 已连接")
                                        }
                                        MotionTextButton(onClick = { controller.disconnectTracking(provider) },
                                            enabled = !state.syncing, modifier = Modifier.heightIn(min = 44.dp)) { Text("断开") }
                                    }
                                }
                                if (websiteSupported && websiteConfigured) item(key = "website-reauthorize") {
                                    MotionTextButton(onClick = { openWebsite(false) }, enabled = !state.syncing,
                                        modifier = Modifier.heightIn(min = 44.dp)) { Text("重新登录 $accountName") }
                                }
                                if (detail == null) item {
                                    AnimeSectionTitle("同步在番剧详情中进行", "打开一部番剧，再选择核对进度。")
                                } else if (reviewBlock != null) item {
                                    AnimeSectionTitle(reviewBlock.first, reviewBlock.second)
                                } else if (state.detailLoading || detail.episodes.isEmpty()) item {
                                    AnimeSectionTitle(if (state.detailLoading) "正在载入剧集目录" else "还没有可核对的剧集",
                                        detail.subject.title)
                                } else {
                                    item { AnimeSectionTitle("核对进度", if (wide) null else detail.subject.title) }
                                    if (providerIndex == 1) item {
                                        AnimeTextField(remoteId, { remoteId = it.filter(Char::isDigit) }, "AniList 动画条目 ID（首次关联必填）")
                                        AnimeQuietLabel("只关联你指定的动画条目。已关联后可留空沿用；请先核对季度和版本。",
                                            Modifier.padding(top = 8.dp))
                                    }
                                    item {
                                        MotionButton(onClick = {
                                            previousReviewIds = state.reviews.mapTo(mutableSetOf()) { it.id }
                                            requestedReview = true
                                            controller.reviewTracking(provider, remoteId.trim().takeIf { it.isNotBlank() })
                                        }, enabled = !state.syncing,
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                            Text(if (state.syncing) "正在读取远端进度" else "查看进度差异")
                                        }
                                    }
                                }
                            }
                            if (state.notice != null) item {
                                Text(state.notice, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Show only deterministic limitations; the controller still admits every real review. */
private fun trackingReviewBlock(detail: AnimeDetail, state: AnimeScreenState, provider: String): Pair<String, String>? {
    if (state.libraryReadUnavailable)
        return "本机进度暂不可读取" to "本地文件仍保留。恢复记录后再核对。"
    if (detail.subject.externalIds["native-source"] != null)
        return "这部番的进度仅保存在本机" to "当前是片源独有条目，还不能同追番平台核对。"
    if (detail.subject.canonicalDoubanId() == null) return null
    if (provider == "anime-anilist")
        return "这部番暂不支持 AniList 核对" to "豆瓣条目可以使用已确认同季资料的 Bangumi 记录。"
    val saved = state.library.firstOrNull { it.subject.id == detail.subject.id }
    val reference = saved?.nativeMetadata ?: detail.metadataSubject.takeUnless { saved?.metadataAutoMatchDisabled == true }
    return if (reference?.canonicalBangumiId() == null)
        "先确认同季的 Bangumi 资料" to "返回番剧详情，核对 Bangumi 的作品与季度后再同步。"
    else null
}

@Composable
internal fun AnimeProgressReviewPanel(visible: Boolean, state: AnimeScreenState, controller: AnimeController,
    backdrop: HazeState, onDismiss: () -> Unit, onConnect: () -> Unit,
    onRecheck: (AnimeTrackingReview) -> Unit) {
    MotionDialog(visible, onDismissRequest = onDismiss, maximumWidth = animePanelWidth(816.dp, 760.dp), properties = animePanelDialogProperties) {
        AnimePanelSurface(backdrop) {
            Column(Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.panelHeight)) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 6.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("核对追番进度", style = MaterialTheme.typography.titleLarge)
                    }
                    if (state.canUndo) MotionIconButton(onClick = controller::undo, modifier = Modifier.size(44.dp),
                        tooltip = "撤销本机改动") {
                        Icon(Icons.Outlined.Undo, "撤销本机改动", Modifier.size(19.dp))
                    }
                    MotionIconButton(onClick = onDismiss, modifier = Modifier.size(44.dp), tooltip = "关闭进度差异") {
                        Icon(Icons.Outlined.Close, "关闭", Modifier.size(20.dp))
                    }
                }
                AnimeScrollableList(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(20.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    item {
                        Text("选择要保留的追番状态和已看集数，然后应用到本机或同时同步到远端。",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (state.syncing) item { AnimeQuietLabel("正在核对所选内容，请稍候。") }
                    if (state.reviews.isEmpty() && !state.syncing) item {
                        AnimeMessage("目前没有待复核项",
                            if (state.accounts.isEmpty()) "连接追番账号后，从番剧详情发起核对。"
                            else "从番剧详情读取远端进度后，差异会出现在这里。读取失败不表示远端已删除。",
                            action = if (state.accounts.isEmpty()) "连接账号" else "追番账号", onAction = onConnect)
                    }
                    items(state.reviews, key = { it.id }) { review ->
                        AnimeReviewItem(review, !state.syncing, onRecheck = { onRecheck(review) }, onApply = { status, episodes, publish ->
                            controller.applyReview(review.id, status, episodes, publish)
                        })
                    }
                    if (state.notice != null) item {
                        Text(state.notice, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun AnimeReviewItem(review: AnimeTrackingReview, enabled: Boolean, onRecheck: () -> Unit,
    onApply: (AnimeSyncChoice, AnimeSyncChoice, Boolean) -> Unit) {
    // A refreshed evidence set clears the draft. A transient network failure does not fabricate another row.
    var status by remember(review.id, review.localRevision, review.localStatus, review.remoteStatus) {
        mutableStateOf<AnimeSyncChoice?>(null)
    }
    var episodes by remember(review.id, review.localRevision, review.localNumbers, review.remoteNumbers) {
        mutableStateOf<AnimeSyncChoice?>(null)
    }
    var expandedNumbers by remember(review.id) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(review.subjectTitle, style = animeWorkTitleStyle(large = true))
            AnimeQuietLabel(animeProviderName(review.providerId) + " · 条目 " + review.remoteSubjectId)
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val scale = LocalMangaWindow.current.fontScale
            val table = platformKind == PlatformKind.DESKTOP && maxWidth >= 558.dp * scale
            val labelWidth = 92.dp * scale
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (table) Row(Modifier.fillMaxWidth().padding(bottom = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Spacer(Modifier.width(labelWidth))
                    Text("本机", Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.titleSmall)
                    Text(animeProviderName(review.providerId), Modifier.weight(1f).padding(start = 12.dp),
                        style = MaterialTheme.typography.titleSmall)
                } else AnimeQuietLabel("追番状态")
                Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (table) AnimeQuietLabel("追番状态", Modifier.width(labelWidth))
                    listOf(AnimeSyncChoice.LOCAL, AnimeSyncChoice.REMOTE).forEach { choice ->
                        val local = choice == AnimeSyncChoice.LOCAL
                        val label = animeStatusLabel(if (local) review.localStatus else review.remoteStatus)
                        val origin = if (local) "本机" else "远端"
                        Box(Modifier.weight(1f)) {
                            AnimeSelection(if (table) label else "$origin · $label", selected = status == choice,
                                onClick = { status = choice }, enabled = enabled)
                        }
                    }
                }
                if (!table) AnimeQuietLabel("正片已完成集")
                Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (table) AnimeQuietLabel("已看正片", Modifier.width(labelWidth))
                    listOf(AnimeSyncChoice.LOCAL, AnimeSyncChoice.REMOTE).forEach { choice ->
                        val local = choice == AnimeSyncChoice.LOCAL
                        val origin = if (local) "本机" else "远端"
                        val numbers = if (local) review.localNumbers else review.remoteNumbers
                        val other = if (local) review.remoteNumbers else review.localNumbers
                        val count = "${numbers.size} 集"
                        Box(Modifier.weight(1f)) {
                            AnimeSelection(if (table) count else "$origin · $count", "$origin 独有 ${(numbers - other).size} 集",
                                selected = episodes == choice, onClick = { episodes = choice }, enabled = enabled)
                        }
                    }
                }
                Box(if (table) Modifier.padding(start = labelWidth + 8.dp) else Modifier) {
                    AnimeSelection("合并两边的已看正片", "合并后共 ${(review.localNumbers + review.remoteNumbers).size} 集",
                        selected = episodes == AnimeSyncChoice.MERGE,
                        onClick = { episodes = AnimeSyncChoice.MERGE }, enabled = enabled)
                }
            }
        }
        MotionTextButton(onClick = { expandedNumbers = !expandedNumbers }, modifier = Modifier.heightIn(min = 44.dp)) {
            Text(if (expandedNumbers) "收起集号" else "查看具体集号")
        }
        if (expandedNumbers) {
            Text("本机：" + animeNumbers(review.localNumbers), style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant)
            Text("远端：" + animeNumbers(review.remoteNumbers), style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant)
        }
        val selectedStatus = if (status == AnimeSyncChoice.REMOTE) review.remoteStatus else review.localStatus
        if (status != null && selectedStatus == null) AnimeQuietLabel("所选状态为未追番；应用后保留本机观看记录。")
        val canApply = enabled && status != null && episodes != null
        if (status != null && episodes != null) Text("将采用" +
            (if (status == AnimeSyncChoice.LOCAL) "本机状态" else "远端状态") + "与" +
            when (episodes) { AnimeSyncChoice.LOCAL -> "本机正片已完成集"
                AnimeSyncChoice.REMOTE -> "远端正片已完成集"; else -> "两边合并的正片已完成集" } + "。",
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        MotionButton(onClick = { status?.let { s -> episodes?.let { e -> onApply(s, e, false) } } },
            enabled = canApply, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("应用到本机") }
        MotionTextButton(onClick = { status?.let { s -> episodes?.let { e -> onApply(s, e, true) } } },
            enabled = canApply, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
            Text("应用并回写 " + animeProviderName(review.providerId))
        }
        MotionTextButton(onClick = onRecheck, enabled = enabled, modifier = Modifier.heightIn(min = 44.dp)) {
            Text("重新核对这部番剧")
        }
        AnimeQuietLabel("撤销只恢复本机的上一步；已回写远端的内容需重新核对后再调整。")
    }
}

private fun animeNumbers(numbers: Set<Double>): String =
    if (numbers.isEmpty()) "没有已完成集" else numbers.sorted().joinToString("、", transform = ::animeEpisodeNumber)

private fun AnimePlaybackChoice.previousLocation(): String {
    val origin = if (handoff) "其他设备" else animeSourceName(previousSourceId).ifBlank { "上次观看" }
    val duration = previousDurationMs.takeIf { it > 0L }?.let { " / " + animeTime(it) }.orEmpty()
    return (if (liveSwitch) "选线时 · " else "") + "$origin · ${animeTime(previousPositionMs)}$duration"
}

private fun AnimePlaybackChoice.targetVersion() =
    listOf(option.sourceName, option.episode.group, option.episode.edition)
        .filter(String::isNotBlank).distinct().joinToString(" · ")

private fun AnimePlaybackChoice.resumeTitle() = when {
    liveSwitch -> "换线后从哪里继续？"
    handoff -> "从其他设备接着看？"
    else -> "从哪里继续？"
}

private fun AnimePlaybackChoice.resumeHint() = if (liveSwitch)
    "以确认时的播放位置为准。不同线路的剪辑可能有偏差。"
else "不同线路的片头或剪辑可能有差异，原时间点可能偏移。"

private fun AnimePlaybackChoice.resumeAction() = if (liveSwitch) "接着当前进度" else "从 ${animeTime(previousPositionMs)} 继续"

@Composable
internal fun AnimeResumePanel(choice: AnimePlaybackChoice?, backdrop: HazeState,
    onChoose: (AnimePlaybackChoice, Boolean) -> Unit, onDismiss: () -> Unit) {
    var retained by remember { mutableStateOf<AnimePlaybackChoice?>(null) }
    SideEffect { if (choice != null) retained = choice }
    MotionDialog(choice != null, onDismissRequest = onDismiss, maximumWidth = animePanelWidth(424.dp, 480.dp),
        properties = animePanelDialogProperties, onClosed = { retained = null }) {
        val shown = choice ?: retained
        if (shown != null) AnimePanelSurface(backdrop) {
            if (platformKind == PlatformKind.DESKTOP) key(shown) {
                DesktopResumeChoice(shown, choice != null, { onChoose(shown, it) }, onDismiss)
            } else Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(shown.resumeTitle(), style = MaterialTheme.typography.titleLarge)
                Text(animeEpisodeLabel(shown.episode), style = MaterialTheme.typography.titleSmall)
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = .045f)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AnimeQuietLabel(shown.previousLocation())
                    Text("切换到 · ${shown.targetVersion()}", style = MaterialTheme.typography.bodyMedium)
                }
                Text(shown.resumeHint(),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                MotionButton(onClick = { onChoose(shown, true) }, enabled = choice != null,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(shown.resumeAction())
                }
                MotionTextButton(onClick = { onChoose(shown, false) }, enabled = choice != null,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
                    Text("从头播放")
                }
                MotionTextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
                    Text(if (shown.liveSwitch) "留在当前线路" else "取消")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopResumeChoice(choice: AnimePlaybackChoice, active: Boolean, onChoose: (Boolean) -> Unit, onDismiss: () -> Unit) {
    val focus = remember { FocusRequester() }
    val explore = LocalPlatformAccessibilityPreferences.current.touchExploration
    val scroll = rememberScrollState()
    val colors = MaterialTheme.colorScheme
    LaunchedEffect(active, explore) {
        if (active && !explore) {
            withFrameNanos { }
            focus.requestFocus()
        }
    }
    Box(Modifier.fillMaxWidth().heightIn(max = LocalMangaWindow.current.panelHeight)) {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(start = 18.dp, end = 14.dp, top = 10.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(choice.resumeTitle(),
                    Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                MotionIconButton(onDismiss, Modifier.size(34.dp), enabled = active, tooltip = "取消") {
                    Icon(Icons.Outlined.Close, "取消", Modifier.size(17.dp))
                }
            }
            Text(animeEpisodeLabel(choice.episode), style = MaterialTheme.typography.titleSmall)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Icon(Icons.Outlined.SwapHoriz, null, Modifier.size(17.dp), tint = colors.primary)
                Text(choice.previousLocation() + "\n切换到 · " + choice.targetVersion(),
                    style = MaterialTheme.typography.bodyMedium)
            }
            Text(choice.resumeHint(),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                MotionTextButton({ onChoose(false) }, enabled = active) { Text("从头播放") }
                MotionButton({ onChoose(true) }, Modifier.focusRequester(focus), enabled = active,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
                    Icon(Icons.Outlined.PlayArrow, null, Modifier.size(17.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(choice.resumeAction())
                }
            }
        }
        Box(Modifier.matchParentSize().padding(vertical = 12.dp)) {
            DesktopVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
}

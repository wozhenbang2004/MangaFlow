package dev.mangaflow.galgame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import coil3.compose.AsyncImage
import dev.mangaflow.platform.LocalMangaContext
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.openPlatformUrl
import dev.mangaflow.platform.platformKind
import dev.mangaflow.ui.motion.MotionButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.platform.PlatformNotices
import dev.mangaflow.ui.platform.copyText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private val galReleaseListSources = setOf(GalSource.CNGAL, GalSource.KUNGAL, GalSource.GALZY, GalSource.SHIONLIB, GalSource.TOUCHGAL)
private val galDetailSources = setOf(GalSource.KUNGAL, GalSource.VNDB, GalSource.YMGAL, GalSource.TWO_D_FAN,
    GalSource.NEXTMOE, GalSource.SHIONLIB, GalSource.TOUCHGAL)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GalOnlinePanel(
    initial: GalOnlineGame,
    catalogOrigins: List<GalOnlineGame>,
    enabledSources: List<GalSource>,
    library: GalGameLibrary,
    canSave: Boolean,
    onDismiss: () -> Unit,
    onOpen: (GalOnlineGame) -> Unit,
    onDownload: (GalOnlineGame, GalDirectDownload) -> Unit,
    onPrepare: (GalOnlineGame, String, String?) -> Unit,
    onApk: suspend (GalOnlineGame, String, GalDownloadedFile) -> Unit,
    onPlayInstalled: (GalGame) -> Unit,
    onBind: (GalOnlineGame) -> Unit,
    onEdit: (GalGame) -> Unit,
    onSave: (GalOnlineGame) -> Unit,
) {
    val context = LocalMangaContext.current
    var choice by remember(initial.stageId) { mutableStateOf<GalOnlineGame?>(null) }
    var details by remember(initial.stageId) { mutableStateOf<Map<String, GalOnlineGame>>(emptyMap()) }
    var detailError by remember(initial.stageId, choice?.stageId) { mutableStateOf(false) }
    var detailAttempt by remember(initial.stageId, choice?.stageId) { mutableStateOf(0) }
    val chosen = choice ?: initial
    LaunchedEffect(chosen.stageId, detailAttempt) {
        if (chosen.stageId in details || chosen.source !in galDetailSources) return@LaunchedEffect
        detailError = false
        try {
            val detail = withTimeoutOrNull(12_000L) { loadGalOnlineDetail(context, chosen) }
            if (detail != null) details = details + (chosen.stageId to detail) else detailError = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            detailError = true
        }
    }
    val anchor = details[initial.stageId] ?: initial
    val game = details[chosen.stageId] ?: chosen
    val stored = library.onlineEntry(game)
    val prelinked = (listOf(anchor) + catalogOrigins).distinctBy(GalOnlineGame::stageId)
    val relatedEditions = prelinked.filter { origin -> game.sameGalWork(origin) ||
        (chosen.stageId == initial.stageId && origin.stageId != initial.stageId) }

    val sources by rememberUpdatedState<@Composable () -> Unit> {
        GalSourceChoices(anchor, game, prelinked, enabledSources) { choice = it.takeUnless { row -> row.stageId == anchor.stageId } }
        if (game.title != initial.title) Text(game.title, style = MaterialTheme.typography.titleMedium)
    }
    val summary by rememberUpdatedState<@Composable () -> Unit> {
        if (detailError) MotionTextButton(onClick = { detailAttempt++ }) { Text("作品资料暂不可用 · 重试") }
        GalWorkInformation(game)
    }
    val sourceActions by rememberUpdatedState<@Composable () -> Unit> {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!game.browserPlayable) MotionTextButton(onClick = { onOpen(game) }) { Text("打开${game.source.title}作品页") }
            if (stored == null) MotionTextButton(onClick = { onSave(game) }, enabled = canSave) { Text("加入游戏库") }
            else MotionTextButton(onClick = { onEdit(stored) }, enabled = canSave) { Text("编辑库记录") }
        }
    }
    val playAndDownloads by rememberUpdatedState<@Composable () -> Unit> {
        val installed = (listOfNotNull(stored) + relatedEditions.mapNotNull(library::onlineEntry))
            .distinctBy(GalGame::id).filter { !it.hidden && it.hasGalLaunchTarget() }
        for (version in installed) {
            if (galGameReadyToOpen(version)) MotionButton(onClick = { onPlayInstalled(version) }) { Text("启动 · ${version.title}") }
        }
        if (game.browserPlayable) MotionButton(onClick = { onOpen(game) }) { Text("网页版游玩") }
        key(game.stageId) {
            GalVersionList(game, library, canSave, onDownload = { onDownload(game, it) },
                onPrepare = { downloadKey, password -> onPrepare(game, downloadKey, password) },
                onApk = { downloadKey, file -> onApk(game, downloadKey, file) },
                onPlay = onPlayInstalled, onBind = { onBind(game) })
        }
    }
    val utilities by rememberUpdatedState<@Composable () -> Unit> {
        GalPatchControls(game.title, game.vndbId, game.aliases, game.bangumiId,
            game.pageUrl.takeIf { game.source == GalSource.TWO_D_FAN })
        val guide = game.takeIf { it.source == GalSource.KUNGAL }
            ?: relatedEditions.firstOrNull { it.source == GalSource.KUNGAL } ?: game
        GalWalkthroughControls(guide.source, guide.pageUrl)
        if (stored != null) {
            GalLibraryRecordControls(stored, library, canSave)
            GalTrackingControls(stored, library, canSave)
        }
    }
    // Keep provider search, release content, and disclosed information attached when the panel reflows.
    val placeSources = remember(initial.stageId) { movableContentOf { sources() } }
    val placeSummary = remember(initial.stageId) { movableContentOf { summary() } }
    val placeSourceActions = remember(initial.stageId) { movableContentOf { sourceActions() } }
    val placePlayAndDownloads = remember(initial.stageId) { movableContentOf { playAndDownloads() } }
    val placeUtilities = remember(initial.stageId) { movableContentOf { utilities() } }
    val overviewScroll = key(initial.stageId) { rememberScrollState() }
    val versionsScroll = key(game.stageId) { rememberScrollState() }
    val compactScroll = key(initial.stageId) { rememberScrollState() }

    GalPanel(initial.title, onDismiss, maximumWidth = 900.dp, scrollContent = false) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val split = maxWidth >= 540.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            val artHeight = (maxHeight * .47f).coerceIn(76.dp, 208.dp)
            if (split) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                    Column(Modifier.weight(.42f).verticalScroll(overviewScroll),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        placeSources()
                        placeSourceActions()
                        val art = game.cover?.takeUnless(String::isBlank) ?: game.artwork?.takeUnless(String::isBlank)
                        if (art != null) AsyncImage(model = art, contentDescription = null, contentScale = ContentScale.Fit,
                            alignment = Alignment.CenterStart, modifier = Modifier.fillMaxWidth().height(artHeight))
                        placeSummary()
                    }
                    Column(Modifier.weight(.58f).verticalScroll(versionsScroll),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        placePlayAndDownloads()
                        placeUtilities()
                    }
                }
            } else {
                Column(Modifier.fillMaxWidth().verticalScroll(compactScroll),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    placeSources()
                    placePlayAndDownloads()
                    placeSourceActions()
                    placeSummary()
                    placeUtilities()
                }
            }
        }
    }
}

private suspend fun loadGalOnlineDetail(context: PlatformContext, game: GalOnlineGame): GalOnlineGame? = when (game.source) {
    GalSource.KUNGAL -> loadGalKungalDetail(context, game)
    GalSource.VNDB -> loadGalVndbDetail(context, game)
    GalSource.YMGAL -> loadGalYmgalDetail(context, game)
    GalSource.TWO_D_FAN -> loadGal2DFanDetail(context, game)
    GalSource.NEXTMOE -> readGalNextMoeDetail(context, game)
    GalSource.SHIONLIB -> readGalShionlibDetail(context, game)
    GalSource.TOUCHGAL -> readGalTouchGalDetail(context, game)
    else -> game
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GalSourceChoices(
    anchor: GalOnlineGame,
    game: GalOnlineGame,
    known: List<GalOnlineGame>,
    enabledSources: List<GalSource>,
    onSelect: (GalOnlineGame) -> Unit,
) {
    val context = LocalMangaContext.current
    var looking by remember(anchor.stageId) { mutableStateOf(false) }
    var related by remember(anchor.stageId, anchor.vndbId, anchor.bangumiId) { mutableStateOf<Map<GalSource, GalRelatedResults>>(emptyMap()) }
    var retry by remember(anchor.stageId) { mutableStateOf(0) }
    var retryProvider by remember(anchor.stageId) { mutableStateOf<GalSource?>(null) }
    val knownProviders = known.mapTo(mutableSetOf(), GalOnlineGame::source)
    val targets = enabledSources.filterNot { it in knownProviders }
    LaunchedEffect(looking, anchor.stageId, anchor.vndbId, anchor.bangumiId, anchor.aliases, targets, retry) {
        if (!looking) return@LaunchedEffect
        val allowed = targets.filter { it !in related || it == retryProvider }
        retryProvider?.let { related = related - it }
        browseRelatedGalSources(context, anchor, allowed) { provider, result -> related = related + (provider to result) }
    }

    val available = (known + related.values.flatMap(GalRelatedResults::confirmed)).distinctBy(GalOnlineGame::stageId)
        .sortedWith(compareBy<GalOnlineGame> { it.source.ordinal }.thenBy { it.title })
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (origin in available) {
            if (origin.stageId == game.stageId) MotionButton(onClick = { onSelect(origin) }) { Text(origin.source.title) }
            else MotionTextButton(onClick = { onSelect(origin) }) { Text(origin.source.title) }
        }
        if (targets.isNotEmpty()) MotionTextButton(onClick = { looking = !looking }) { Text(if (looking) "收起跨站搜索" else "跨站找资源") }
    }
    if (!looking) return
    if (targets.any { it !in related }) Text("正在核对其他来源…", style = MaterialTheme.typography.bodySmall)
    val possible = related.values.flatMap(GalRelatedResults::candidates).distinctBy(GalOnlineGame::stageId)
    if (possible.isNotEmpty()) {
        Text("待核对的条目", style = MaterialTheme.typography.titleSmall)
        for (candidate in possible) MotionTextButton(onClick = { onSelect(candidate) }) {
            Text(listOfNotNull(candidate.source.title, candidate.title, candidate.released).joinToString(" · "))
        }
    }
    for ((provider, result) in related) if (result.error != null) {
        MotionTextButton(onClick = { retryProvider = provider; retry++ }) { Text("${provider.title} · 重试") }
    }
    if (targets.all { related[it]?.error == null && it in related } && available.size <= 1 && possible.isEmpty()) {
        Text("其他来源暂未找到匹配条目。", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun GalWorkInformation(game: GalOnlineGame) {
    val info = game.info
    val facts = listOfNotNull(game.released, info.developer, game.aliases.firstOrNull { it != game.title })
    if (facts.isNotEmpty()) Text(facts.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
    if (info.ratings.isNotEmpty()) Text(info.ratings.joinToString(" · ") { rating ->
        "${rating.source} ${rating.value}/${rating.scale}（${rating.votes} 人）"
    }, style = MaterialTheme.typography.bodySmall)
    if (info.tags.isNotEmpty()) Text(info.tags.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
    if (game.synopsis.isNotBlank()) Text(game.synopsis.take(1800))
    if (info.credits.isEmpty() && info.screenshots.isEmpty()) return
    var expanded by remember(game.stageId) { mutableStateOf(false) }
    MotionTextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "收起作品资料" else "制作人员与截图") }
    if (!expanded) return
    for (credit in info.credits.take(20)) Text(credit, style = MaterialTheme.typography.bodySmall)
    if (info.screenshots.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(info.screenshots.take(8).distinct(), key = { it }) { screenshot ->
            AsyncImage(model = screenshot, contentDescription = "游戏截图", modifier = Modifier.width(220.dp).height(124.dp),
                contentScale = ContentScale.Fit)
        }
    }
}

@Composable
internal fun galGameReadyToOpen(game: GalGame): Boolean {
    val packageName = game.androidPackageName ?: return true
    val context = LocalMangaContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    var installed by remember(game.id, packageName, game.androidSigningKey) { mutableStateOf(false) }
    LaunchedEffect(context, packageName, game.androidSigningKey, lifecycle) {
        if (lifecycle.isAtLeast(Lifecycle.State.RESUMED)) installed = isGalAppShortcutInstalled(context, packageName, game.androidSigningKey)
    }
    return installed
}

@Composable
private fun GalVersionList(
    game: GalOnlineGame,
    library: GalGameLibrary,
    canBind: Boolean,
    onDownload: (GalDirectDownload) -> Unit,
    onPrepare: (String, String?) -> Unit,
    onApk: suspend (String, GalDownloadedFile) -> Unit,
    onPlay: (GalGame) -> Unit,
    onBind: () -> Unit,
) {
    val context = LocalMangaContext.current
    val downloads = library.downloads
    val scope = rememberCoroutineScope()
    var releases by remember { mutableStateOf<List<GalOnlineRelease>?>(null) }
    var releaseFailed by remember { mutableStateOf(false) }
    var releaseAttempt by remember { mutableStateOf(0) }
    var resolving by remember { mutableStateOf<String?>(null) }
    var resolved by remember { mutableStateOf<Map<String, GalKungalResolved>>(emptyMap()) }
    val hasList = game.source in galReleaseListSources
    LaunchedEffect(game.stageId, releaseAttempt) {
        if (!hasList) return@LaunchedEffect
        releaseFailed = false
        try {
            val result = withTimeoutOrNull(14_000L) {
                when (game.source) {
                    GalSource.KUNGAL -> loadGalKungalReleases(context, game)
                    GalSource.GALZY -> loadGalGalzyReleases(context, game)
                    GalSource.SHIONLIB -> loadGalShionlibReleases(context, game)
                    GalSource.TOUCHGAL -> loadGalTouchGalReleases(context, game)
                    GalSource.CNGAL -> loadGalChineseReleases(context, game)
                    else -> emptyList()
                }
            }
            if (result == null) releaseFailed = true else releases = result
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            releaseFailed = true
        }
    }

    fun openDownloaded(key: String, file: GalDownloadedFile) {
        scope.launch {
            try {
                if (!galDownloadedFileAvailable(context, file)) {
                    downloads.forget(key)
                    PlatformNotices.show("下载文件已移动或删除，可以重新下载。")
                } else if (platformKind == PlatformKind.ANDROID && file.fileName.endsWith(".apk", ignoreCase = true)) {
                    onApk(key, file)
                } else if (!openGalDownloadedFile(context, file)) PlatformNotices.show("系统无法打开这个下载文件。")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                PlatformNotices.show(failure.message?.take(140) ?: "无法读取 APK 安装包。")
            }
        }
    }

    @Composable
    fun Actions(label: String, downloadKey: String, password: String?, start: () -> Unit) {
        val state = downloads.states[downloadKey]
        val saved = state?.installedGameId?.let { id -> library.items.orEmpty().firstOrNull { it.id == id } }
        val installed = saved?.takeIf { it.hasGalLaunchTarget() }
        val playable = if (installed != null && galGameReadyToOpen(installed)) installed else null
        GalFileActions(label, state, playable, onStart = start, onCancel = { downloads.cancel(downloadKey) },
            onOpen = { openDownloaded(downloadKey, it) }, onBind = onBind, canBind = canBind,
            onPrepare = { onPrepare(downloadKey, it ?: password) }, onPlay = onPlay,
            resolving = resolving == downloadKey, canStart = resolving == null)
    }

    val direct = game.directFiles.filter(GalDirectDownload::isUsable)
    if (hasList || direct.isNotEmpty()) HorizontalDivider()
    for (item in direct) key(item.key) {
        val viaWinlator = platformKind == PlatformKind.ANDROID && item.platform == GalDownloadPlatform.WINDOWS
        val label = if (viaWinlator) "${item.label} · Winlator" else item.label
        Actions(label, item.key, item.archivePassword) { onDownload(item) }
    }
    if (game.directFiles.isNotEmpty() && direct.isEmpty()) Text("当前平台可在作品页查看发行版本。")
    if (hasList && releases == null && !releaseFailed) Text("正在读取发行版本…")
    if (releaseFailed) MotionTextButton(onClick = { releaseAttempt++ }) { Text("发行版本暂时无法读取 · 重试") }
    for (release in releases.orEmpty()) {
        val resourceId = release.kungalResourceId
        val galzyFile = release.galzyFile
        val downloadKey = resourceId?.let { kungalKey(it, release.kungalKind) } ?: galzyFile?.let(::galzyKey)
        if (downloadKey == null) {
            MotionButton(onClick = {
                if (!openPlatformUrl(context, release.url)) PlatformNotices.show("无法打开发行入口。")
            }) { Text(release.label) }
        } else key(downloadKey) {
            val address = resolved[downloadKey]
            if (address == null || address.download != null || downloadKey in downloads.states) {
                Actions(release.label, downloadKey, address?.archivePassword) {
                    if (resolving == null) {
                        resolving = downloadKey
                        scope.launch {
                            try {
                                val value = withTimeoutOrNull(16_000L) {
                                    if (resourceId != null) resolveGalKungalDownload(context, resourceId, release.kungalKind)
                                    else GalKungalResolved(download = galzyFile?.let { resolveGalGalzyDownload(context, it) }, pageUrl = release.url)
                                }
                                if (value == null) PlatformNotices.show("资源站暂时没有返回下载地址。")
                                else {
                                    val directFile = value.download?.takeIf(GalDirectDownload::isUsable)
                                    resolved = resolved + (downloadKey to value.copy(download = directFile))
                                    directFile?.copy(archivePassword = value.archivePassword)?.let(onDownload)
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                PlatformNotices.show("暂时拿不到下载地址，请重试或打开原站。")
                            } finally {
                                resolving = null
                            }
                        }
                    }
                }
            }
            if (address != null) GalResourceLinks(address, release.url)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GalResourceLinks(result: GalKungalResolved, sourcePage: String) {
    val context = LocalMangaContext.current
    for ((label, code) in listOf("提取码" to result.extractionCode, "解压密码" to result.archivePassword)) {
        if (!code.isNullOrBlank()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("$label  $code", modifier = Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall)
                MotionTextButton(onClick = {
                    PlatformNotices.show(if (copyText(context, label, code)) "已复制$label。" else "复制${label}失败。")
                }) { Text("复制$label") }
            }
        }
    }
    if (result.download == null) {
        for (mirror in result.links) MotionButton(onClick = {
            if (!openPlatformUrl(context, mirror.url)) PlatformNotices.show("无法打开下载链接。")
        }) { Text(mirror.label) }
        MotionTextButton(onClick = {
            if (!openPlatformUrl(context, result.pageUrl ?: sourcePage)) PlatformNotices.show("无法打开资源页。")
        }) { Text("打开原站资源页") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GalFileActions(
    label: String,
    state: GalDownloadState?,
    installed: GalGame?,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onOpen: (GalDownloadedFile) -> Unit,
    onBind: () -> Unit,
    onPrepare: (String?) -> Unit,
    onPlay: (GalGame) -> Unit,
    canBind: Boolean,
    resolving: Boolean = false,
    canStart: Boolean = true,
) {
    var password by remember(state?.file?.location) { mutableStateOf("") }
    var enterPassword by remember(state?.file?.location) { mutableStateOf(false) }
    fun amount(bytes: Long): String = when {
        bytes >= 1024L * 1024 -> "${bytes / (1024L * 1024)} MB"
        else -> "${bytes / 1024L} KB"
    }
    when (state?.phase) {
        GalDownloadPhase.WAITING, GalDownloadPhase.TRANSFERRING -> {
            val current = requireNotNull(state)
            val total = current.total?.takeIf { it > 0 }
            if (total != null) LinearProgressIndicator(progress = { (current.received.toDouble() / total).toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(if (current.phase == GalDownloadPhase.WAITING) "$label · 排队中" else "$label · ${amount(current.received)}" +
                (total?.let { " / ${amount(it)}" } ?: ""), style = MaterialTheme.typography.bodySmall)
            MotionTextButton(onClick = onCancel) { Text("取消下载") }
        }
        GalDownloadPhase.PREPARING -> {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text("正在解压并入库 · ${amount(requireNotNull(state).received)}", style = MaterialTheme.typography.bodySmall)
            MotionTextButton(onClick = onCancel) { Text("取消解压") }
        }
        GalDownloadPhase.READY -> state?.file?.let { file ->
            Text(if (installed == null) "已下载 · ${file.fileName}" else "已入库 · ${installed.title}",
                style = MaterialTheme.typography.bodyMedium)
            if (installed != null) MotionButton(onClick = { onPlay(installed) }) { Text("开始游戏") }
            if (file.isArchive && installed == null) {
                state.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (enterPassword) OutlinedTextField(password, { password = it.take(200) },
                    label = { Text("解压密码") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth())
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MotionButton(onClick = {
                        onPrepare(password.takeIf(String::isNotEmpty))
                        password = ""
                        enterPassword = false
                    }, enabled = canBind) { Text("解压并入库") }
                    if (!enterPassword) MotionTextButton(onClick = { enterPassword = true }, enabled = canBind) { Text("输入解压密码") }
                }
            }
            MotionTextButton(onClick = { onOpen(file) }) {
                Text(when {
                    platformKind == PlatformKind.DESKTOP -> "打开下载目录"
                    file.fileName.endsWith(".apk", ignoreCase = true) -> "安装 APK"
                    else -> "打开下载文件"
                })
            }
            if (installed == null && !file.fileName.endsWith(".apk", ignoreCase = true)) {
                MotionTextButton(onClick = onBind, enabled = canBind) { Text("关联已解压的游戏目录") }
            }
        }
        GalDownloadPhase.FAILED, null -> {
            if (state?.message != null) Text(state.message, color = MaterialTheme.colorScheme.error)
            MotionButton(onClick = onStart, enabled = canStart && !resolving) {
                Text(if (resolving) "正在获取下载地址…" else if (state?.phase == GalDownloadPhase.FAILED) "重新下载 · $label" else "下载 · $label")
            }
        }
    }
}

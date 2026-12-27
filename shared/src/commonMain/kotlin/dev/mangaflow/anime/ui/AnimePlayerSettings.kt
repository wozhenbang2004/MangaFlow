package dev.mangaflow.anime.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import dev.chrisbanes.haze.HazeState
import dev.mangaflow.anime.*
import dev.mangaflow.anime.player.*
import dev.mangaflow.anime.downloads.AnimeDownloadEnqueueResult
import dev.mangaflow.anime.downloads.AnimeEpisodeDownloadTarget
import dev.mangaflow.anime.downloads.animeOfflineDownloadChoices
import dev.mangaflow.enhancement.EnhancementContent
import dev.mangaflow.enhancement.animeEnhancementSessionKey
import dev.mangaflow.enhancement.ui.MediaSettingsWorkspace
import dev.mangaflow.enhancement.ui.MediaSettingsDestination
import dev.mangaflow.enhancement.ui.mediaSettingsPage
import dev.mangaflow.enhancement.ui.EnhancementPage
import dev.mangaflow.enhancement.ui.EnhancementNavigation
import dev.mangaflow.enhancement.ui.EnhancementSettingsContent
import dev.mangaflow.enhancement.ui.titleFor
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.platform.windowsPlatform
import dev.mangaflow.ui.*
import dev.mangaflow.ui.glass.DesktopGlassMaterialSettings
import dev.mangaflow.ui.glass.LocalDesktopGlassAppearance
import dev.mangaflow.ui.motion.*
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

internal enum class AnimePlayerPanel {
    GENERAL, ADVANCED, VIDEO, VIDEO_SOURCE, VIDEO_PREFERENCE, AUDIO, SUBTITLES, SPEED, SLEEP, SKIP, SEEK_STEP, PREPARATION, BUFFER, NEXT_PREPARATION, DOWNLOADS, DOWNLOAD_OPTIONS,
    DANMAKU, DANMAKU_SEARCH, DANMAKU_DISPLAY, DANMAKU_ACCESS,
}

private data class AnimePictureInPictureTarget(
    val subjectId: String, val episodeId: String, val assetKey: String,
    val session: Long, val timeline: Long, val fullscreen: Boolean,
)

private fun AnimePlayerState.pictureInPictureTarget(
    screen: AnimeScreenState, visibleFullscreen: Boolean?,
): AnimePictureInPictureTarget? {
    val fullscreen = visibleFullscreen ?: return null
    val subjectId = screen.detail?.subject?.id ?: return null
    val episode = episodeId ?: return null
    val asset = assetKey ?: return null
    if (AnimePlayerCapability.PICTURE_IN_PICTURE !in capabilities || inPictureInPicture ||
        phase != AnimePlayerPhase.READY || error != null || firstFrameRendered != true || hasVideoTracks == false ||
        screen.selectedEpisodeId != episode || screen.resolving || screen.playbackTarget != null ||
        screen.pendingPlayback != null) return null
    return AnimePictureInPictureTarget(subjectId, episode, asset, sessionGeneration, timelineGeneration, fullscreen)
}

private data class AnimeReadingDockTarget(
    val subjectId: String, val episodeId: String, val assetKey: String, val session: Long, val timeline: Long,
)

private fun AnimePlayerState.readingDockTarget(screen: AnimeScreenState): AnimeReadingDockTarget? {
    val subject = screen.detail?.subject?.id ?: return null
    val episode = episodeId ?: return null
    val asset = assetKey ?: return null
    if (inPictureInPicture || phase == AnimePlayerPhase.IDLE || phase == AnimePlayerPhase.RELEASED ||
        screen.selectedEpisodeId != episode || screen.resolving || screen.playbackTarget != null ||
        screen.pendingPlayback != null) return null
    return AnimeReadingDockTarget(subject, episode, asset, sessionGeneration, timelineGeneration)
}

/** One retained panel owns all playback disclosures; no dialog-on-dialog navigation. */
@Composable
internal fun AnimePlayerSettings(
    visible: Boolean,
    initialSection: AnimePlayerPanel,
    controller: AnimeController,
    player: AnimePlayer,
    state: AnimeScreenState,
    playback: AnimePlayerState,
    backdrop: HazeState,
    artwork: HazeState?,
    overVideo: Boolean,
    pictureInPictureFullscreen: Boolean?,
    onDismiss: () -> Unit,
    onClosed: () -> Unit,
    onPlayDownload: (AnimeDownloadSelection) -> Unit,
    onSources: (AnimeEpisode) -> Unit,
    initialEnhancementPage: EnhancementPage = EnhancementPage.QUALITY,
    onStorage: () -> Unit = {},
    countdownPaneActive: Boolean = false,
    readingsVisible: Boolean = false,
    onReadingsVisible: (Boolean) -> Unit = {},
) {
    val localVideo = state.detail?.isLocalVideo == true
    var section by remember { mutableStateOf(initialSection) }
    val enhancementNavigation = remember { EnhancementNavigation(initialEnhancementPage) }
    val enhancementPage = enhancementNavigation.page
    val enhancementTabs = listOf(EnhancementPage.QUALITY, EnhancementPage.FRAME,
        EnhancementPage.PREPARATION, EnhancementPage.STATUS)
    var speedDraft by remember { mutableStateOf("") }
    var holdDraft by remember { mutableStateOf("") }
    var minutesDraft by remember { mutableStateOf("") }
    var seekStepDraft by remember { mutableStateOf("") }
    var minimumDraft by remember { mutableStateOf("") }
    var maximumDraft by remember { mutableStateOf("") }
    var startDraft by remember { mutableStateOf("") }
    var rebufferDraft by remember { mutableStateOf("") }
    var retryDraft by remember { mutableStateOf("") }
    var forwardDraft by remember { mutableStateOf("") }
    var backDraft by remember { mutableStateOf("") }
    var leadDraft by remember { mutableStateOf("") }
    var nextSecondsDraft by remember { mutableStateOf("") }
    var nextCacheDraft by remember { mutableStateOf("") }
    var onlineDraft by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingDownload by remember { mutableStateOf<AnimeDownloadSelection?>(null) }
    var downloadTarget by remember { mutableStateOf<AnimeEpisodeDownloadTarget?>(null) }
    var downloadEnqueueOwner by remember { mutableStateOf<Any?>(null) }
    var existingDownload by remember { mutableStateOf<AnimeDownloadEnqueueResult.AlreadySaved?>(null) }
    val stillVisible by rememberUpdatedState(visible)
    var pendingSourceEpisode by remember { mutableStateOf<AnimeEpisode?>(null) }
    var pendingStorage by remember { mutableStateOf(false) }
    var pendingPictureInPicture by remember { mutableStateOf<AnimePictureInPictureTarget?>(null) }
    var pendingReadingDock by remember { mutableStateOf<AnimeReadingDockTarget?>(null) }
    var videoReturnSection by remember { mutableStateOf(AnimePlayerPanel.GENERAL) }
    var sourceReturnSection by remember { mutableStateOf(AnimePlayerPanel.GENERAL) }
    var downloadReturnSection by remember { mutableStateOf(AnimePlayerPanel.ADVANCED) }
    LaunchedEffect(visible, initialSection, initialEnhancementPage) {
        if (visible) {
            section = initialSection; error = null; pendingDownload = null; pendingSourceEpisode = null
            downloadTarget = null; downloadEnqueueOwner = null; existingDownload = null
            pendingStorage = false; videoReturnSection = AnimePlayerPanel.GENERAL
            pendingPictureInPicture = null
            pendingReadingDock = null
            sourceReturnSection = AnimePlayerPanel.GENERAL
            downloadReturnSection = AnimePlayerPanel.ADVANCED
            enhancementNavigation.reset(initialEnhancementPage)
            speedDraft = playback.speed.toString(); holdDraft = state.settings.longPressSpeed.toString()
            seekStepDraft = state.settings.seekStepSeconds.toString()
            minimumDraft = bufferSeconds(state.settings.bufferMinMs); maximumDraft = bufferSeconds(state.settings.bufferMaxMs)
            startDraft = bufferSeconds(state.settings.bufferStartMs); rebufferDraft = bufferSeconds(state.settings.bufferRebufferMs)
            retryDraft = state.settings.automaticRecoveryAttempts.toString(); minutesDraft = ""
            forwardDraft = state.settings.bufferForwardMiB?.toString().orEmpty()
            backDraft = state.settings.bufferBackMiB?.toString().orEmpty()
            leadDraft = state.settings.nextEpisodeLeadSeconds?.toString().orEmpty()
            nextSecondsDraft = state.settings.nextEpisodeBufferSeconds?.toString().orEmpty()
            nextCacheDraft = state.settings.nextEpisodeCacheMiB?.toString().orEmpty()
            onlineDraft = state.settings.onlinePreparationSeconds?.toString().orEmpty()
        }
    }
    val capabilities = playback.capabilities
    val preparationBudget = controller.preparationBudget()
    val target = state.playbackTarget
    val currentMedia = playback.takeIf {
        target == null && state.selectedEpisodeId != null && it.episodeId == state.selectedEpisodeId && it.assetKey != null
    }
    val trackKind = when (section) {
        AnimePlayerPanel.AUDIO -> AnimeTrackKind.AUDIO
        AnimePlayerPanel.SUBTITLES -> AnimeTrackKind.SUBTITLE
        else -> null
    }
    val announcedTracks = remember(trackKind, currentMedia?.tracks) {
        if (trackKind == null) emptyList() else currentMedia?.tracks.orEmpty().filter { it.kind == trackKind }
    }
    val selectableTracks = remember(announcedTracks) {
        val counts = announcedTracks.groupingBy { it.id }.eachCount()
        announcedTracks.filter { it.id.isNotBlank() && counts[it.id] == 1 }
    }
    val sharedTrackLabels = remember(selectableTracks) {
        selectableTracks.groupingBy { it.label.trim() }.eachCount().filterValues { it > 1 }.keys
    }
    val customSkips = remember(state.library, state.detail?.subject?.id, localVideo) {
        if (localVideo) null else state.library.firstOrNull { it.subject.id == state.detail?.subject?.id }?.episodeSkips
    }
    fun chooseTrack(kind: AnimeTrackKind, id: String?) {
        val shown = currentMedia ?: return
        val now = player.state.value
        val screen = controller.state.value
        if (!stillVisible || now.inPictureInPicture || screen.resolving || screen.playbackTarget != null ||
            screen.pendingPlayback != null || screen.libraryRestoreEpoch != state.libraryRestoreEpoch ||
            screen.detail?.subject?.id != state.detail?.subject?.id || screen.selectedEpisodeId != shown.episodeId ||
            now.sessionGeneration != shown.sessionGeneration || now.episodeId != shown.episodeId ||
            now.assetKey != shown.assetKey || now.tracks != shown.tracks) {
            error = "播放内容或轨道已切换，请重新选择。"
            return
        }
        error = null
        if (kind == AnimeTrackKind.SUBTITLE) {
            if (!controller.chooseSubtitle(shown, id)) error = "字幕轨道已变化，请重新选择。"
        } else player.selectTrack(kind, id)
    }
    val trackChoices = if ((section == AnimePlayerPanel.VIDEO_SOURCE || section == AnimePlayerPanel.AUDIO) &&
        currentMedia != null) {
        val choices = (player as? AnimeTrackMenuChoiceSource)?.trackMenuChoices
        val receipt = choices?.collectAsStateWithLifecycle()?.value
        // A queued composition cannot reuse a receipt invalidated by a replacement engine.
        receipt?.takeIf { it === choices?.value }?.forSnapshot(currentMedia)
    } else null
    var showVideoInfo by remember(currentMedia?.assetKey) { mutableStateOf(false) }
    val episode = target?.episode ?: state.detail?.episodes?.firstOrNull { it.id == state.selectedEpisodeId }
    val enhancementSessionKey = currentMedia?.let(::animeEnhancementSessionKey)
    val protection = currentMedia?.currentEnhancementProtection()
    val enhancementSavedState = rememberSaveableStateHolder()
    val enhancementStateKey = "anime-enhancement:${enhancementSessionKey ?: "defaults"}"
    DisposableEffect(enhancementStateKey) {
        onDispose { enhancementSavedState.removeState(enhancementStateKey) }
    }
    val sectionScrolls = remember { mutableMapOf<String, LazyListState>() }
    val scrollKey = if (section == AnimePlayerPanel.VIDEO) "video:${enhancementPage.name}" else section.name
    val sectionScroll = remember(scrollKey) { sectionScrolls.getOrPut(scrollKey) { LazyListState() } }
    fun show(next: AnimePlayerPanel) {
        if (section == AnimePlayerPanel.DOWNLOAD_OPTIONS && next != section) {
            downloadTarget = null
            downloadEnqueueOwner = null
        }
        if (next == AnimePlayerPanel.DOWNLOADS && section != next) {
            downloadReturnSection = if (section == AnimePlayerPanel.DOWNLOAD_OPTIONS) AnimePlayerPanel.GENERAL else section
        } else if (next != AnimePlayerPanel.DOWNLOADS) existingDownload = null
        if (next == AnimePlayerPanel.SEEK_STEP) seekStepDraft = state.settings.seekStepSeconds.toString()
        if (next == AnimePlayerPanel.VIDEO_SOURCE && section != AnimePlayerPanel.VIDEO_PREFERENCE)
            sourceReturnSection = if (section == AnimePlayerPanel.VIDEO) AnimePlayerPanel.VIDEO else AnimePlayerPanel.GENERAL
        if (next == AnimePlayerPanel.VIDEO && section != AnimePlayerPanel.VIDEO_SOURCE) {
            videoReturnSection = when (section) {
                AnimePlayerPanel.PREPARATION, AnimePlayerPanel.ADVANCED -> section
                else -> AnimePlayerPanel.GENERAL
            }
            if (section == AnimePlayerPanel.GENERAL || section == AnimePlayerPanel.ADVANCED) enhancementNavigation.reset()
        }
        section = next; error = null
    }
    fun navigateEnhancement(next: EnhancementPage) {
        if (next in setOf(EnhancementPage.MODEL_DETAIL, EnhancementPage.ENGINE_DETAIL, EnhancementPage.IMPORT))
            sectionScrolls["video:${next.name}"] = LazyListState()
        enhancementNavigation.open(next)
        error = null
    }
    val enhancementParent = enhancementNavigation.parent
    val atEnhancementRoot = section == AnimePlayerPanel.VIDEO && initialSection == AnimePlayerPanel.VIDEO &&
        enhancementParent == null && videoReturnSection == AnimePlayerPanel.GENERAL
    val backLabel = when {
        section in setOf(AnimePlayerPanel.BUFFER, AnimePlayerPanel.NEXT_PREPARATION) -> "返回播放准备"
        section == AnimePlayerPanel.VIDEO_SOURCE && sourceReturnSection == AnimePlayerPanel.VIDEO -> "返回画质"
        section == AnimePlayerPanel.VIDEO_PREFERENCE -> "返回片源与显示"
        section == AnimePlayerPanel.DOWNLOAD_OPTIONS ||
            section == AnimePlayerPanel.DOWNLOADS && downloadReturnSection == AnimePlayerPanel.GENERAL -> "返回播放设置"
        section == AnimePlayerPanel.VIDEO && enhancementParent != null -> "返回${enhancementParent.titleFor(enhancementSessionKey != null)}"
        section == AnimePlayerPanel.VIDEO && videoReturnSection == AnimePlayerPanel.PREPARATION -> "返回播放准备"
        (section == AnimePlayerPanel.VIDEO && videoReturnSection == AnimePlayerPanel.ADVANCED) ||
            section in setOf(AnimePlayerPanel.SLEEP, AnimePlayerPanel.SKIP, AnimePlayerPanel.SEEK_STEP,
                AnimePlayerPanel.DOWNLOADS, AnimePlayerPanel.PREPARATION) -> "返回更多播放设置"
        section in setOf(AnimePlayerPanel.DANMAKU_SEARCH, AnimePlayerPanel.DANMAKU_DISPLAY,
            AnimePlayerPanel.DANMAKU_ACCESS) -> "返回弹幕设置"
        else -> "返回播放设置"
    }
    fun back() {
        when {
            section in setOf(AnimePlayerPanel.BUFFER, AnimePlayerPanel.NEXT_PREPARATION) -> show(AnimePlayerPanel.PREPARATION)
            section == AnimePlayerPanel.VIDEO_PREFERENCE -> show(AnimePlayerPanel.VIDEO_SOURCE)
            section == AnimePlayerPanel.VIDEO_SOURCE -> show(sourceReturnSection)
            section == AnimePlayerPanel.DOWNLOADS -> show(downloadReturnSection)
            section == AnimePlayerPanel.VIDEO && enhancementParent != null -> { enhancementNavigation.back(); error = null }
            atEnhancementRoot -> onDismiss()
            section == AnimePlayerPanel.VIDEO -> show(videoReturnSection)
            section in setOf(AnimePlayerPanel.SLEEP, AnimePlayerPanel.SKIP, AnimePlayerPanel.SEEK_STEP,
                AnimePlayerPanel.PREPARATION) -> show(AnimePlayerPanel.ADVANCED)
            section in setOf(AnimePlayerPanel.DANMAKU_SEARCH, AnimePlayerPanel.DANMAKU_DISPLAY,
                AnimePlayerPanel.DANMAKU_ACCESS) -> show(AnimePlayerPanel.DANMAKU)
            else -> show(AnimePlayerPanel.GENERAL)
        }
    }
    val desktop = platformKind == PlatformKind.DESKTOP
    val hostWindow = LocalMangaWindow.current
    val compactHome = platformKind == PlatformKind.ANDROID &&
        hostWindow.height > hostWindow.width &&
        initialSection == AnimePlayerPanel.GENERAL && section == AnimePlayerPanel.GENERAL
    // The same full-player visibility flag allows an app-only dock without system PiP permission.
    val canOfferReadingDock = platformKind == PlatformKind.ANDROID && pictureInPictureFullscreen == false
    val hasGlassChoice = LocalDesktopGlassAppearance.current != null
    AnimePlaybackPanel(visible, overVideo, artwork, onDismiss,
        maximumWidth = if (desktop) 684.dp else 456.dp,
        inlineDesktop = desktop,
        onWindowBack = { if (desktop && section != AnimePlayerPanel.GENERAL) back() else onDismiss() },
        onClosed = {
        val request = pendingDownload
        val sourceEpisode = pendingSourceEpisode
        val storage = pendingStorage
        val pictureInPicture = pendingPictureInPicture
        val readingDock = pendingReadingDock
        pendingDownload = null
        pendingSourceEpisode = null
        pendingStorage = false
        pendingPictureInPicture = null
        pendingReadingDock = null
        onClosed()
        if (request != null) onPlayDownload(request)
        else if (sourceEpisode != null) onSources(sourceEpisode)
        else if (storage) onStorage()
        else if (pictureInPicture != null) {
            val player = controller.player
            // The retained dialog is gone. A different episode, seek or Back must not take over this handoff.
            if (player.state.value.pictureInPictureTarget(controller.state.value, pictureInPictureFullscreen) == pictureInPicture)
                player.enterPictureInPicture()
        } else if (readingDock != null && canOfferReadingDock &&
            controller.playbackPresentation.value == AnimePlaybackPresentation.FULL &&
            player.state.value.readingDockTarget(controller.state.value) == readingDock) {
            controller.setCompactPlaybackPresentation(AnimePlaybackPresentation.DOCKED)
        }
    }) {
            MotionBackHandler(visible && section != AnimePlayerPanel.GENERAL, state = null, onBack = ::back)
            val window = LocalMangaWindow.current
            val split = desktop && window.width >= 548.dp * window.fontScale && window.height >= 320.dp * window.fontScale
            val railWidth = (124.dp * window.fontScale).coerceAtMost(170.dp)
            // The dialog still owns the whole window; only the overview surface wraps its body
            // within the host's safe/IME-aware height limit.
            val panelHeight = if (compactHome) Modifier.heightIn(max = window.height) else Modifier.height(window.height)
            Column(Modifier.fillMaxWidth().then(panelHeight)) {
                Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, top = 3.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (section != AnimePlayerPanel.GENERAL && !atEnhancementRoot) MotionIconButton(onClick = ::back,
                        modifier = Modifier.size(44.dp), tooltip = backLabel) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, backLabel, Modifier.size(20.dp))
                    }
                    val panelTitle = when (section) {
                        AnimePlayerPanel.GENERAL -> "播放设置"
                        AnimePlayerPanel.ADVANCED -> "更多播放设置"
                        AnimePlayerPanel.VIDEO -> when {
                            enhancementPage !in enhancementTabs -> enhancementPage.title
                            platformKind == PlatformKind.ANDROID -> "画质与补帧"
                            else -> "番剧体验策略"
                        }
                        AnimePlayerPanel.VIDEO_SOURCE -> "片源与显示"
                        AnimePlayerPanel.VIDEO_PREFERENCE -> "开播清晰度偏好"
                        AnimePlayerPanel.AUDIO -> "声音"
                        AnimePlayerPanel.SUBTITLES -> "字幕"
                        AnimePlayerPanel.SPEED -> "播放速度"
                        AnimePlayerPanel.SLEEP -> "睡眠计时"
                        AnimePlayerPanel.SKIP -> "片头与片尾"
                        AnimePlayerPanel.SEEK_STEP -> "快进／快退步长"
                        AnimePlayerPanel.BUFFER -> "缓冲与恢复"
                        AnimePlayerPanel.PREPARATION -> "播放准备"
                        AnimePlayerPanel.NEXT_PREPARATION -> "下一集准备"
                        AnimePlayerPanel.DOWNLOADS -> "离线下载"
                        AnimePlayerPanel.DOWNLOAD_OPTIONS -> "下载此集"
                        AnimePlayerPanel.DANMAKU -> "弹幕"
                        AnimePlayerPanel.DANMAKU_SEARCH -> "匹配本集弹幕"
                        AnimePlayerPanel.DANMAKU_DISPLAY -> "弹幕显示与时间"
                        AnimePlayerPanel.DANMAKU_ACCESS -> "弹幕服务配置"
                    }
                    Text(panelTitle, Modifier.weight(1f).padding(start = if (section == AnimePlayerPanel.GENERAL || atEnhancementRoot) 8.dp else 0.dp)
                        .semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    MotionIconButton(onClick = onDismiss, modifier = Modifier.size(44.dp), tooltip = "关闭播放设置") {
                        Icon(Icons.Outlined.Close, "关闭", Modifier.size(20.dp))
                    }
                }
                MediaSettingsWorkspace(split, remember(capabilities, localVideo) { playbackDestinations(capabilities, localVideo) },
                    (if (section == AnimePlayerPanel.DOWNLOADS) downloadReturnSection else section).desktopDestination,
                    onSelect = { next ->
                        if (next != section || next == AnimePlayerPanel.VIDEO && enhancementPage != EnhancementPage.QUALITY) {
                            show(next)
                            if (next == AnimePlayerPanel.VIDEO) {
                                enhancementNavigation.reset()
                                videoReturnSection = AnimePlayerPanel.GENERAL
                            }
                            if (next == AnimePlayerPanel.VIDEO_SOURCE) sourceReturnSection = AnimePlayerPanel.GENERAL
                        }
                    }, railWidth = railWidth, modifier = Modifier.weight(1f, fill = !compactHome)) {
                if (section == AnimePlayerPanel.VIDEO && enhancementPage in enhancementTabs) {
                    AnimeChoiceStrip(enhancementTabs.map { it.titleFor(enhancementSessionKey != null) }, enhancementTabs.indexOf(enhancementPage),
                        onSelect = { navigateEnhancement(enhancementTabs[it]) },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp), active = visible)
                }
                if (section == AnimePlayerPanel.DOWNLOADS) AnimeDownloadsContent(controller, state, backdrop,
                    onPlay = { pendingDownload = it; onDismiss() }, modifier = Modifier.weight(1f, fill = false),
                    initialSavedDownload = existingDownload)
                else if (section in setOf(AnimePlayerPanel.DANMAKU, AnimePlayerPanel.DANMAKU_SEARCH,
                    AnimePlayerPanel.DANMAKU_DISPLAY, AnimePlayerPanel.DANMAKU_ACCESS)) AnimeDanmakuPane(section, controller, state,
                    onSection = ::show, modifier = Modifier.weight(1f, fill = false))
                else PlaybackSettingsList(sectionScroll, section == AnimePlayerPanel.GENERAL, desktop,
                    Modifier.weight(1f, fill = !compactHome)
                        .mediaSettingsPage(scrollKey, desktop || platformKind == PlatformKind.ANDROID),
                    wrapHeight = compactHome) {
                    when (section) {
                        AnimePlayerPanel.GENERAL -> {
                            if (split && episode != null) item {
                                Column(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    AnimeQuietLabel(animeEpisodeLabel(episode))
                                    episode.title.takeIf { it.isNotBlank() && it != animeEpisodeLabel(episode) }?.let {
                                        Text(it, style = MaterialTheme.typography.titleMedium)
                                    }
                                }
                            }
                            item { AnimeQuickPlaybackSpeed(playback.speed, visible, labelled = compactHome, onChange = { speed ->
                                speedDraft = speed.toString()
                                controller.player.setSpeed(speed)
                            }, onMore = { show(AnimePlayerPanel.SPEED) }) }
                            if (localVideo) item {
                                AnimePlayerSettingLink(Icons.Outlined.PlayCircleOutline, "本机视频", "选择文件或目录") {
                                    downloadReturnSection = AnimePlayerPanel.GENERAL
                                    show(AnimePlayerPanel.DOWNLOADS)
                                }
                            } else if (episode != null) item {
                                val sourceLabel = when {
                                    currentMedia != null && state.selectedPlaybackOption?.sourceId == dev.mangaflow.anime.cloud.CLOUD_SOURCE ->
                                        state.selectedPlaybackOption.sourceName + " · " + state.selectedPlaybackOption.episode.edition
                                    currentMedia != null -> state.selectedPlaybackOption?.sourceName ?: "离线播放"
                                    state.resolving -> target?.sourceName?.let { "正在连接 $it" }
                                    else -> null
                                }
                                AnimePlayerSettingLink(Icons.Outlined.SwapHoriz, "播放来源", sourceLabel.orEmpty()) {
                                    pendingSourceEpisode = episode
                                    onDismiss()
                                }
                            }
                            if (currentMedia != null && state.selectedPlaybackOption?.sourceId == dev.mangaflow.anime.cloud.CLOUD_SOURCE)
                                item(key = "drive-mode") {
                                    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                                        val modes = if (state.driveCanTranscode) listOf("原文件", "边下边播", "网盘转码")
                                            else listOf("原文件", "边下边播")
                                        val mode = when {
                                            state.driveTranscoded -> 2
                                            state.driveCacheRequested -> 1
                                            else -> 0
                                        }
                                        AnimeChoiceStrip(modes, mode,
                                            { controller.setDriveMode(cache = it == 1, transcode = it == 2) },
                                            active = visible && !state.resolving)
                                        AnimeQuietLabel(when {
                                            state.resolving -> "正在切换，保留当前播放位置"
                                            state.driveTranscoded -> "当前播放网盘转码版本，离线下载仍使用原文件"
                                            state.driveCacheRequested -> "按需缓存原文件，离线观看需另选下载"
                                            else -> "直接读取原文件，不写入视频缓存"
                                        })
                                    }
                                }
                            if ((platformKind == PlatformKind.ANDROID || windowsPlatform) &&
                                controller.canOfferCurrentDownload(state, playback)) item(key = "download-current-episode") {
                                AnimePlayerSettingLink(Icons.Outlined.Download, currentEpisodeDownloadLabel(state), "") {
                                    if (visible && section == AnimePlayerPanel.GENERAL) {
                                        controller.currentEpisodeDownloadTarget(playback)?.let {
                                            downloadTarget = it
                                            show(AnimePlayerPanel.DOWNLOAD_OPTIONS)
                                        }
                                    }
                                }
                            }
                            if (protection != null) item(key = "active-enhancement-protection") {
                                AnimePlayerSettingLink(protection.symbol, protection.actionLabel, protection.reasonLabel) {
                                    show(AnimePlayerPanel.VIDEO)
                                    if (!protection.picture) navigateEnhancement(EnhancementPage.FRAME)
                                }
                            }
                            if (split) item {
                                SettingsToggle("本次显示播放读数", readingsVisible, Icons.Outlined.QueryStats,
                                    onCheckedChange = onReadingsVisible)
                            }
                            if (!split) item { AnimePlayerSettingLink(Icons.Outlined.HighQuality, "清晰度与画面",
                                currentMedia?.let { media ->
                                    state.playbackResolutions.firstOrNull { it.id == state.selectedResolutionId }?.label
                                        ?: media.videoHeight?.takeIf { it > 0 }?.let { "${it}p" }
                                }.orEmpty()) {
                                show(AnimePlayerPanel.VIDEO_SOURCE)
                            } }
                            if (!split && (AnimePlayerCapability.VOLUME in capabilities || AnimePlayerCapability.AUDIO_TRACKS in capabilities)) item {
                                val soundSummary = listOfNotNull(
                                    if (AnimePlayerCapability.VOLUME in capabilities) (playback.volume * 100).roundToInt().toString() + "%" else null,
                                    if (AnimePlayerCapability.AUDIO_TRACKS in capabilities)
                                        playback.tracks.firstOrNull { it.kind == AnimeTrackKind.AUDIO && it.selected }?.label ?: "自动音轨"
                                    else null,
                                ).joinToString(" · ")
                                AnimePlayerSettingLink(Icons.Outlined.VolumeUp, "声音", soundSummary) {
                                    show(AnimePlayerPanel.AUDIO)
                                }
                            }
                            if (!split && AnimePlayerCapability.SUBTITLE_TRACKS in capabilities) item {
                                AnimePlayerSettingLink(Icons.Outlined.Subtitles, "字幕",
                                    playback.tracks.firstOrNull { it.kind == AnimeTrackKind.SUBTITLE && it.selected }?.label
                                        ?: if (playback.tracks.any { it.kind == AnimeTrackKind.SUBTITLE }) "已关闭" else "暂无可选字幕") {
                                    show(AnimePlayerPanel.SUBTITLES)
                                }
                            }
                            if (!split && !localVideo) item { AnimePlayerSettingLink(Icons.Outlined.ChatBubbleOutline, "弹幕", "") {
                                show(AnimePlayerPanel.DANMAKU)
                            } }
                            if (!split) item { AnimePlayerSettingLink(Icons.Outlined.Tune, "更多播放设置", "增强、连播与下载") {
                                show(AnimePlayerPanel.ADVANCED)
                            } }
                        }
                        AnimePlayerPanel.ADVANCED -> {
                            item { AnimePlayerSettingsSection("观看习惯") }
                            item(key = SleepTimerSettingKey.takeIf { windowsPlatform }) {
                                AnimeSleepTimerSetting(state.sleepDeadlineMs, state.sleepAtEpisodeEnd,
                                    visible && countdownPaneActive, sectionScroll) { show(AnimePlayerPanel.SLEEP) }
                            }
                            item { AnimePlayerSettingLink(Icons.Outlined.SkipNext, "片头与片尾",
                                (if (customSkips == null) "全局 · " else "本番 · ") +
                                    (customSkips ?: state.settings.defaultSkips).skipSummary()) { show(AnimePlayerPanel.SKIP) } }
                            item { AnimePlayerSettingLink(Icons.Outlined.FastForward, "快进／快退步长",
                                state.settings.seekStepSeconds.toString() + " 秒") { show(AnimePlayerPanel.SEEK_STEP) } }
                            item { AnimePlayerSettingsSection("连续播放") }
                            item { SettingsToggle("自动播放下一集", state.settings.autoPlayNext, Icons.Outlined.PlayCircleOutline,
                                onCheckedChange = { enabled -> controller.updatePlaybackSettings { it.copy(autoPlayNext = enabled) } }) }
                            if (state.settings.autoPlayNext && currentMedia != null && !state.sleepAtEpisodeEnd &&
                                currentMedia.phase == AnimePlayerPhase.READY) item {
                                val hold by controller.advanceHold.collectAsStateWithLifecycle()
                                val held = hold == currentMedia.sessionGeneration
                                SettingsToggle("仅本集播完后停止", held, Icons.Outlined.Pause,
                                    enabled = visible && !state.resolving && state.pendingPlayback == null &&
                                        !currentMedia.awaitingSeek) { stop ->
                                    if (stillVisible && controller.advanceHold.value == hold) {
                                        error = if (controller.holdAutoAdvance(currentMedia, stop)) null
                                        else "当前播放已变化，请重新选择。"
                                    }
                                }
                            }
                            item { AnimePlayerSettingLink(Icons.Outlined.DataUsage, "播放准备",
                                "当前缓冲、下一集与增强片段") { show(AnimePlayerPanel.PREPARATION) } }
                            item { SettingsToggle("失败后尝试已确认的来源", state.settings.automaticSourceRecovery, Icons.Outlined.SwapHoriz,
                                onCheckedChange = { enabled -> controller.updatePlaybackSettings { it.copy(automaticSourceRecovery = enabled) } }) }
                            if (AnimePlayerCapability.BACKGROUND_AUDIO in capabilities) item {
                                SettingsToggle("后台播放声音", state.settings.backgroundAudio, Icons.Outlined.Headphones,
                                    onCheckedChange = { enabled -> controller.updatePlaybackSettings { it.copy(backgroundAudio = enabled) } })
                            }
                            if (canOfferReadingDock) playback.readingDockTarget(state)?.let { target ->
                                item {
                                    AnimePlayerSettingLink(Icons.Outlined.ViewSidebar, "阅读时停靠", "切为阅读时的小窗") {
                                        if (visible && controller.playbackPresentation.value == AnimePlaybackPresentation.FULL &&
                                            player.state.value.readingDockTarget(controller.state.value) == target) {
                                            pendingReadingDock = target
                                            onDismiss()
                                        }
                                    }
                                }
                            }
                            if (AnimePlayerCapability.PICTURE_IN_PICTURE in capabilities) item {
                                val eligible = playback.pictureInPictureTarget(state, pictureInPictureFullscreen)
                                val label = when {
                                    eligible != null -> "进入画中画"
                                    playback.hasVideoTracks == false -> "画中画 · 当前线路只有音频"
                                    else -> "画中画 · 出画后可用"
                                }
                                CompactMenuAction(Icons.Outlined.PictureInPictureAlt, label, enabled = eligible != null,
                                    onClick = {
                                        val current = controller.player.state.value.pictureInPictureTarget(
                                            controller.state.value, pictureInPictureFullscreen)
                                        if (current != null && current == eligible) {
                                            pendingPictureInPicture = current
                                            onDismiss()
                                        }
                                    })
                            }
                            item { AnimePlayerSettingsSection("画质与读数") }
                            item { AnimePlayerSettingLink(Icons.Outlined.AutoAwesome, "画质增强与补帧", protection?.reasonLabel.orEmpty()) {
                                show(AnimePlayerPanel.VIDEO)
                            } }
                            item { SettingsToggle("本次显示播放读数", readingsVisible, Icons.Outlined.QueryStats,
                                onCheckedChange = onReadingsVisible) }
                            item { AnimePlayerSettingLink(Icons.Outlined.Tune, "选择播放读数", "") {
                                show(AnimePlayerPanel.VIDEO)
                                navigateEnhancement(EnhancementPage.DISPLAY)
                            } }
                            item { AnimePlayerSettingsSection("离线") }
                            item { CompactMenuAction(Icons.Outlined.Download, currentEpisodeDownloadLabel(state),
                                enabled = !state.resolving && state.selectedEpisodeId != null &&
                                    playback.phase in setOf(AnimePlayerPhase.READY, AnimePlayerPhase.ENDED),
                                onClick = { controller.downloadCurrent(); show(AnimePlayerPanel.DOWNLOADS) }) }
                            item { AnimePlayerSettingLink(Icons.Outlined.DownloadForOffline, "离线任务", "查看") {
                                show(AnimePlayerPanel.DOWNLOADS)
                            } }
                        }
                        AnimePlayerPanel.VIDEO -> {
                            if (protection != null && (enhancementPage == EnhancementPage.STATUS ||
                                    enhancementPage == EnhancementPage.QUALITY && protection.picture ||
                                    enhancementPage == EnhancementPage.FRAME && protection.motion)) {
                                item(key = "enhancement-protection-reason") {
                                    Row(Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                        Icon(protection.symbol, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.primary)
                                        Text(protection.reasonLabel + " · " + protection.actionLabel,
                                            style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                            item(key = "enhancement-center") {
                                enhancementSavedState.SaveableStateProvider(enhancementStateKey) {
                                    EnhancementSettingsContent(EnhancementContent.ANIME,
                                        sessionKey = enhancementSessionKey,
                                        animePlayback = currentMedia, page = enhancementPage, onPageChange = ::navigateEnhancement,
                                        usePlaybackEnhancementOverview = true,
                                        qualityFooter = {
                                            val resolution = currentMedia?.let {
                                                state.playbackResolutions.firstOrNull { it.id == state.selectedResolutionId }?.label
                                            }
                                            AnimePlayerSettingLink(Icons.Outlined.AspectRatio, "片源与显示",
                                                listOfNotNull(resolution, animeScaleLabel(playback.videoScale)).joinToString(" · ")) {
                                                show(AnimePlayerPanel.VIDEO_SOURCE)
                                            }
                                        })
                                }
                            }
                        }
                        AnimePlayerPanel.VIDEO_SOURCE -> {
                            if (hasGlassChoice) item { DesktopGlassMaterialSettings() }
                            if (currentMedia != null && state.playbackResolutions.isNotEmpty()) {
                                item { AnimeSectionTitle("本集片源清晰度") }
                                items(state.playbackResolutions, key = { "resolution:" + it.id }) { resolution ->
                                    AnimeSelection(resolution.label, selected = resolution.id == state.selectedResolutionId,
                                        onClick = { controller.selectResolution(resolution.id) })
                                }
                            }
                            val videoTracks = currentMedia?.tracks.orEmpty().filter { it.kind == AnimeTrackKind.VIDEO }
                            if (currentMedia != null && videoTracks.isNotEmpty() && AnimePlayerCapability.VIDEO_TRACKS in capabilities) {
                                item { AnimeSectionTitle("当前媒体的视频轨道") }
                                item { AnimeSelection("自动选择", selected = trackChoices?.video == AnimeTrackMenuChoice.Automatic,
                                    onClick = { chooseTrack(AnimeTrackKind.VIDEO, null) }) }
                                val fixedTrack = (trackChoices?.video as? AnimeTrackMenuChoice.Fixed)?.trackId
                                items(videoTracks, key = { "video:" + it.id }) { track ->
                                    AnimeSelection(track.label, selected = fixedTrack == track.id,
                                        onClick = { chooseTrack(track.kind, track.id) })
                                }
                            }
                            if (currentMedia == null) item {
                                AnimeQuietLabel("开播后可查看本集的清晰度与轨道。")
                            } else if (state.playbackResolutions.isEmpty() && videoTracks.isEmpty()) item {
                                AnimeQuietLabel("当前来源没有列出可切换的清晰度。")
                            }
                            item {
                                val preferred = state.settings.preferredSourceHeight
                                AnimePlayerSettingLink(Icons.Outlined.HighQuality, "以后开播的清晰度偏好",
                                    if (preferred == 0) "自动" else "优先 ${preferred}p") {
                                    show(AnimePlayerPanel.VIDEO_PREFERENCE)
                                }
                            }
                            if (AnimePlayerCapability.VIDEO_SCALE in capabilities) item {
                                AnimeSectionTitle("画面适配")
                                AnimeChoiceStrip(listOf("适应", "拉伸", "填满"), playback.videoScale.ordinal,
                                    onSelect = { controller.player.setVideoScale(AnimeVideoScale.entries[it]) },
                                    modifier = Modifier.fillMaxWidth())
                            }
                            if (currentMedia != null) item {
                                MotionTextButton(onClick = { showVideoInfo = !showVideoInfo },
                                    modifier = Modifier.heightIn(min = 44.dp)) {
                                    Text(if (showVideoInfo) "收起解码信息" else "查看解码信息")
                                    Icon(if (showVideoInfo) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                        null, Modifier.size(17.dp))
                                }
                                if (showVideoInfo) {
                                    val width = currentMedia.videoWidth
                                    val height = currentMedia.videoHeight
                                    val dimensions = if (width != null && height != null && width > 0 && height > 0)
                                        "$width × $height" else "尚未报告"
                                    val decoded = if (currentMedia.preEnhanced == true) "增强文件解码" else "当前视频解码"
                                    AnimeQuietLabel("$decoded · $dimensions")
                                    currentMedia.currentPictureSubmission()?.dimensions?.let {
                                        AnimeQuietLabel("当前增强提交 · $it")
                                    }
                                }
                            }
                        }
                        AnimePlayerPanel.VIDEO_PREFERENCE -> {
                            item {
                                AnimeSectionTitle("以后开播优先选择")
                                val heights = listOf(0, 480, 720, 1080, 2160)
                                AnimeChoiceStrip(heights.map { if (it == 0) "自动" else "${it}p" },
                                    heights.indexOf(state.settings.preferredSourceHeight), onSelect = {
                                        val height = heights[it]
                                        controller.updatePlaybackSettings { it.copy(preferredSourceHeight = height) }
                                    }, modifier = Modifier.fillMaxWidth())
                                AnimeQuietLabel("重新开播时优先选择目标高度内的最高档。自适应线路会随网速选档，来源只提供更高画质时沿用可用档位。")
                                AnimeQuietLabel("1080p 和 2160p 表示片源画面的高度。需要进一步放大时，可调整画质增强的输出倍率。")
                            }
                        }
                        AnimePlayerPanel.AUDIO, AnimePlayerPanel.SUBTITLES -> {
                            val kind = if (section == AnimePlayerPanel.AUDIO) AnimeTrackKind.AUDIO else AnimeTrackKind.SUBTITLE
                            if (kind == AnimeTrackKind.AUDIO && AnimePlayerCapability.VOLUME in capabilities) item {
                                AnimeSectionTitle("播放音量", (playback.volume * 100).roundToInt().toString() + "%")
                                MotionSlider(playback.volume, onValueChange = controller.player::setVolume,
                                    valueRange = 0f..1f, formatValue = { (it * 100).roundToInt().toString() + "%" },
                                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "播放音量" })
                            }
                            val supportsTracks = if (kind == AnimeTrackKind.AUDIO)
                                AnimePlayerCapability.AUDIO_TRACKS in capabilities else AnimePlayerCapability.SUBTITLE_TRACKS in capabilities
                            if (currentMedia == null) item { AnimeQuietLabel("开播后可选择当前视频的轨道。") }
                            else if (supportsTracks) {
                                val automaticAudio = kind == AnimeTrackKind.AUDIO &&
                                    AnimePlayerCapability.AUTOMATIC_AUDIO_TRACK in capabilities
                                if (kind == AnimeTrackKind.AUDIO) item { AnimeSectionTitle("音轨") }
                                if (kind == AnimeTrackKind.SUBTITLE && !localVideo) item {
                                    AnimeSubtitleContinuity(controller, currentMedia, visible && !state.resolving &&
                                        state.pendingPlayback == null) { error = it }
                                }
                                if (kind == AnimeTrackKind.SUBTITLE && announcedTracks.isNotEmpty() || automaticAudio) item {
                                    AnimeSelection(if (kind == AnimeTrackKind.SUBTITLE) "关闭字幕" else "自动选择",
                                        selected = if (automaticAudio) trackChoices?.audio == AnimeTrackMenuChoice.Automatic
                                            else announcedTracks.none { it.selected },
                                        onClick = { chooseTrack(kind, null) })
                                }
                                if (selectableTracks.size != announcedTracks.size) item {
                                    AnimeQuietLabel("部分轨道缺少唯一标识，暂时无法单独选择。")
                                }
                                val fixedAudio = (trackChoices?.audio as? AnimeTrackMenuChoice.Fixed)?.trackId
                                itemsIndexed(selectableTracks, key = { _, track -> track.id }) { index, track ->
                                    // Local ordinals distinguish identical names but never participate in continuity.
                                    val name = track.label.trim()
                                    val language = track.language?.trim()?.takeUnless {
                                        it.isBlank() || it == "und" || name.split(" · ").contains(it)
                                    }
                                    val ordinal = "轨道 ${index + 1}"
                                    val subtitle = listOfNotNull(language, ordinal.takeIf { name in sharedTrackLabels &&
                                        name.isNotBlank() }).joinToString(" · ")
                                    AnimeSelection(name.ifBlank { ordinal }, subtitle,
                                        selected = if (automaticAudio) fixedAudio == track.id else track.selected,
                                        onClick = { chooseTrack(kind, track.id) })
                                }
                                if (announcedTracks.isEmpty()) item { AnimeQuietLabel("当前资源尚未提供可选择的轨道。") }
                            } else if (kind == AnimeTrackKind.SUBTITLE) item { AnimeQuietLabel("当前播放器没有可选字幕。") }
                        }
                        AnimePlayerPanel.SPEED -> {
                            item {
                                val presets = animePlaybackSpeedPresets
                                val speeds = if (playback.speed in presets) presets else presets + playback.speed
                                AnimeChoiceStrip(speeds.map(::animeSpeedLabel), speeds.indexOf(playback.speed), onSelect = {
                                        val speed = speeds[it]
                                        speedDraft = speed.toString(); controller.player.setSpeed(speed)
                                    }, modifier = Modifier.fillMaxWidth())
                            }
                            item { AnimeSectionTitle("自定义速度") }
                            item { AnimeTextField(speedDraft, { speedDraft = it; error = null }, "播放倍速") }
                            item { AnimeTextField(holdDraft, { holdDraft = it; error = null }, "长按时的倍速") }
                            item { AnimeQuietLabel("按住视频临时加速，松开恢复原速度。") }
                            item { MotionButton(onClick = {
                                val speed = speedDraft.trim().toFloatOrNull()
                                val hold = holdDraft.trim().toFloatOrNull()
                                if (speed == null || !speed.isFinite() || speed <= 0f || hold == null || !hold.isFinite() || hold <= 0f)
                                    error = "倍速必须是大于零的数字。"
                                else {
                                    controller.player.setSpeed(speed)
                                    controller.updatePlaybackSettings { it.copy(longPressSpeed = hold) }; error = null
                                }
                            }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("应用速度") } }
                        }
                        AnimePlayerPanel.SLEEP -> {
                            item { AnimeSelection("关闭计时", selected = state.sleepDeadlineMs == null && !state.sleepAtEpisodeEnd,
                                onClick = { controller.setSleepTimer(null) }) }
                            item { AnimeSelection("本集结束后暂停", selected = state.sleepAtEpisodeEnd,
                                onClick = { controller.setSleepTimer(null, atEpisodeEnd = true) }) }
                            item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(15, 30, 60).forEach { minutes -> MotionTextButton(onClick = { controller.setSleepTimer(minutes) },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("$minutes 分钟") } }
                            } }
                            item { AnimeTextField(minutesDraft, { minutesDraft = it; error = null }, "自定义分钟数") }
                            item { MotionButton(onClick = {
                                val minutes = minutesDraft.trim().toIntOrNull()
                                if (minutes == null || minutes <= 0) error = "请输入大于零的分钟数。"
                                else { controller.setSleepTimer(minutes); error = null }
                            }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("开始计时") } }
                        }
                        AnimePlayerPanel.SKIP -> item(key = "episode-skips") {
                            AnimeSkipEditor(controller, state, currentMedia, customSkips, visible)
                        }
                        AnimePlayerPanel.SEEK_STEP -> {
                            val savedSeconds = state.settings.seekStepSeconds
                            fun saveStep(seconds: Int) {
                                seekStepDraft = seconds.toString()
                                controller.setSeekStepSeconds(seconds)
                                error = null
                            }
                            item {
                                AnimeSectionTitle("单次跳转", "$savedSeconds 秒")
                                AnimeQuietLabel(if (desktop) "用于播放器内的左右方向键。"
                                    else "用于双击画面左右两侧，也适用于实体键盘的左右方向键。")
                            }
                            item {
                                val presets = listOf(5, 10, 15, 30)
                                AnimeChoiceStrip(presets.map { "$it 秒" }, presets.indexOf(savedSeconds),
                                    onSelect = { saveStep(presets[it]) }, active = visible)
                            }
                            item { AnimeTextField(seekStepDraft, { seekStepDraft = it; error = null }, "自定义秒数") }
                            item { MotionButton(onClick = {
                                val seconds = seekStepDraft.trim().toIntOrNull()
                                if (seconds == null || seconds <= 0) error = "请输入大于零的整数秒数。"
                                else saveStep(seconds)
                            }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("应用步长") } }
                        }
                        AnimePlayerPanel.PREPARATION -> {
                            item { AnimePlayerSettingLink(Icons.Outlined.DataUsage, "当前缓冲与恢复",
                                currentMedia?.bufferedAheadMs?.takeIf { it >= 0L }?.let { "已缓冲 ${animeTime(it)}" }
                                    ?: "查看真实缓冲与容量") { show(AnimePlayerPanel.BUFFER) } }
                            item { AnimePlayerSettingLink(Icons.Outlined.SkipNext, "下一集准备",
                                state.nextEpisodePreparation?.let(::animePreparationLabel)
                                    ?: if (state.settings.prepareNextEpisode) "播放接近结尾时准备" else "已关闭") {
                                show(AnimePlayerPanel.NEXT_PREPARATION)
                            } }
                            item { AnimePlayerSettingLink(Icons.Outlined.Layers, "提前增强后续片段",
                                currentMedia?.preparedVideoWindow?.let { "已备 ${animeTime(it.endMs - it.startMs)}" }
                                    ?: currentMedia?.preparedVideoIssue ?: "选择播放时处理方式") {
                                enhancementNavigation.reset(EnhancementPage.PREPARATION)
                                show(AnimePlayerPanel.VIDEO)
                            } }
                            item { AnimePlayerSettingLink(Icons.Outlined.Storage, "缓存管理", "原片、增强结果与离线下载") {
                                pendingStorage = true; onDismiss()
                            } }
                            item { AnimeSectionTitle("在线增强窗口") }
                            item { AnimeTextField(onlineDraft, { onlineDraft = it; error = null }, "每段目标时长（秒）",
                                emptyHint = "自动 · ${preparationBudget.onlineWindowMs / 1000L}") }
                            item { AnimeQuietLabel("清空使用自动值。实际处理受所选模型、输出尺寸和内核能力限制，原因显示在增强状态中。") }
                            item { MotionButton(onClick = {
                                val value = onlineDraft.trim().takeIf { it.isNotEmpty() }?.toIntOrNull()
                                if (onlineDraft.isNotBlank() && (value == null || value <= 0)) error = "时长须为正整数，或清空使用自动。"
                                else { controller.updatePlaybackSettings { it.copy(onlinePreparationSeconds = value) }; error = null }
                            }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("保存窗口时长") } }
                        }
                        AnimePlayerPanel.NEXT_PREPARATION -> {
                            item { SettingsToggle("提前准备下一集", state.settings.prepareNextEpisode, Icons.Outlined.DownloadForOffline,
                                onCheckedChange = { enabled -> controller.updatePlaybackSettings { it.copy(prepareNextEpisode = enabled) } }) }
                            if (state.settings.prepareNextEpisode && currentMedia != null) item {
                                val hold by controller.advanceHold.collectAsStateWithLifecycle()
                                if (state.sleepAtEpisodeEnd || hold == currentMedia.sessionGeneration)
                                    AnimeQuietLabel("已设置本集播完后停止，暂停准备下一集。")
                            }
                            state.nextEpisodePreparation?.let { preparation -> item {
                                AnimeSectionTitle("当前准备", state.detail?.episodes?.firstOrNull {
                                    it.id == preparation.episodeId }?.let(::animeEpisodeLabel))
                                AnimeQuietLabel(listOfNotNull(preparation.sourceName?.takeIf { it.isNotBlank() },
                                    animePreparationLabel(preparation)).joinToString(" · "))
                                if (preparation.addressResolved) AnimeQuietLabel(buildList {
                                    add("从 ${animeTime(preparation.positionMs)} 准备")
                                    if (preparation.cachedBytes > 0L) add("原片 ${animeBytes(preparation.cachedBytes)}")
                                    preparation.bufferedDurationMs?.takeIf { it > 0L }?.let { add("连续可播 ${animeTime(it)}") }
                                }.joinToString(" · "))
                                preparation.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                if ((preparation.canRetryAddress || preparation.canRetryMedia) && currentMedia != null) {
                                    RecoveryHint(active = stillVisible)
                                    MotionTextButton(onClick = {
                                        if (stillVisible) controller.retryNextPreparation(currentMedia, preparation)
                                    }, modifier = Modifier.heightIn(min = 44.dp), enabled = stillVisible) {
                                        Text(if (preparation.canRetryAddress) "重新获取本线路地址" else "重试下一集预读")
                                    }
                                }
                            } }
                            item { AnimeTextField(leadDraft, { leadDraft = it; error = null }, "片尾前多久开始（秒）",
                                emptyHint = "自动 · ${preparationBudget.nextEpisodeLeadMs / 1000L}") }
                            item { AnimeTextField(nextSecondsDraft, { nextSecondsDraft = it; error = null }, "原片目标时长（秒）",
                                emptyHint = "自动 · ${preparationBudget.nextEpisodeDurationMs / 1000L}") }
                            item { AnimeTextField(nextCacheDraft, { nextCacheDraft = it; error = null }, "原片缓存容量（MiB）",
                                emptyHint = "自动 · ${preparationBudget.nextEpisodeBytes / (1024L * 1024L)}") }
                            item { SettingsToggle("提前解码起播首帧", state.settings.predecodeNextEpisode, Icons.Outlined.SlowMotionVideo,
                                enabled = player.startupFrameSupported,
                                onCheckedChange = { enabled -> controller.updatePlaybackSettings { it.copy(predecodeNextEpisode = enabled) } }) }
                            item { AnimeQuietLabel(if (player.startupFrameSupported)
                                "清空使用自动值。按下一集续看位置预读原片、准备首帧，当前播放优先。"
                                else "清空使用自动值。当前输出不支持首帧预解码，保留设置和原片预读。") }
                            item { MotionButton(onClick = {
                                fun optional(raw: String) = raw.trim().takeIf { it.isNotEmpty() }?.toIntOrNull()
                                val lead = optional(leadDraft); val seconds = optional(nextSecondsDraft); val capacity = optional(nextCacheDraft)
                                val invalid = listOf(leadDraft to lead, nextSecondsDraft to seconds, nextCacheDraft to capacity)
                                    .any { (raw, value) -> raw.isNotBlank() && (value == null || value < 0) }
                                if (invalid) error = "请输入非负整数，或清空使用自动。"
                                else { controller.updatePlaybackSettings { it.copy(nextEpisodeLeadSeconds = lead,
                                    nextEpisodeBufferSeconds = seconds, nextEpisodeCacheMiB = capacity) }; error = null }
                            }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("保存下一集准备") } }
                        }
                        AnimePlayerPanel.BUFFER -> {
                            item {
                                AnimeSectionTitle("本集诊断", episode?.let(::animeEpisodeLabel))
                                val source = target?.sourceName ?: target?.failure?.sourceName
                                    ?: state.selectedPlaybackOption?.sourceName.takeIf { currentMedia != null }
                                val route = state.playbackRouteMode?.takeIf { currentMedia != null }?.let(::downloadRouteLabel)
                                val stage = when {
                                    state.resolving && state.autoMatching -> "正在查找来源"
                                    state.resolving -> "正在解析播放地址"
                                    target?.error != null -> target.failure?.stage ?: "取址未完成"
                                    currentMedia?.phase == AnimePlayerPhase.OPENING -> "正在打开媒体"
                                    currentMedia?.phase == AnimePlayerPhase.ERROR -> "媒体打开或播放失败"
                                    currentMedia?.playbackSuppressed == true -> "播放暂时被系统挂起"
                                    currentMedia?.isBuffering == true -> "正在缓冲"
                                    currentMedia?.isPlaying == true -> "正在播放"
                                    currentMedia?.ended == true -> "本集已播完"
                                    currentMedia?.phase == AnimePlayerPhase.READY -> "已暂停"
                                    else -> "等待媒体"
                                }
                                AnimeQuietLabel(listOfNotNull(stage, source, route).joinToString(" · "))
                                (target?.failure?.reason ?: target?.error ?: currentMedia?.error)?.let { AnimeQuietLabel(it) }
                                val firstFrame = state.playbackFirstFrameMs.takeIf { currentMedia != null }?.let { "$it ms" }
                                val intentFirstFrame = state.playbackIntentFirstFrameMs.takeIf { currentMedia != null }
                                val buffered = currentMedia?.bufferedAheadMs?.takeIf { it >= 0 }?.let { animeTime(it) }
                                val speed = currentMedia?.downloadBytesPerSecond?.takeIf { it >= 0 }?.let(::animeSourceRate)
                                AnimeQuietLabel("打开至首帧 ${firstFrame ?: "—"} · 前方已缓冲 ${buffered ?: "—"}")
                                intentFirstFrame?.let { AnimeQuietLabel("发起播放至首帧 $it ms") }
                                AnimeQuietLabel("实播传输速率 · ${speed ?: "—"}")
                                AnimeQuietLabel("前方缓冲目标 · ${bufferSeconds(state.settings.bufferMaxMs)} 秒")
                                AnimeQuietLabel(if (state.settings.bufferRefillNearTarget)
                                    "接近目标时及时补充，尽量稳定前方可播时长；容量、网速或片尾可能限制实际时长。"
                                    else "达到目标后暂停读取，降至 ${bufferSeconds(state.settings.bufferMinMs)} 秒再补充；容量或片尾可能限制实际时长。")
                                currentMedia?.bufferMetrics?.let { metrics ->
                                    AnimeQuietLabel("已分配缓冲 · ${metrics.allocatedBytes?.let(::animeBytes) ?: "—"}")
                                    if (metrics.forwardBytes != null || metrics.backBytes != null)
                                        AnimeQuietLabel("前方 ${metrics.forwardBytes?.let(::animeBytes) ?: "—"} · 回看 ${metrics.backBytes?.let(::animeBytes) ?: "—"}")
                                    if (metrics.targetForwardBytes != null || metrics.targetBackBytes != null)
                                        AnimeQuietLabel("内核容量目标 · 前方 ${metrics.targetForwardBytes?.let(::animeBytes) ?: "—"} · 回看 ${metrics.targetBackBytes?.let(::animeBytes) ?: "—"}")
                                    metrics.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                }
                                if (episode != null) MotionTextButton(onClick = {
                                    pendingSourceEpisode = episode
                                    onDismiss()
                                }, modifier = Modifier.heightIn(min = 44.dp)) { Text("查看本集来源") }
                            }
                            val configureBuffer = AnimePlayerCapability.BUFFER_CONTROL in capabilities ||
                                currentMedia == null || playback.phase in setOf(AnimePlayerPhase.OPENING, AnimePlayerPhase.ERROR)
                            if (configureBuffer) {
                                item { AnimeQuietLabel("缓冲目标会保存，实际缓存量随内核、媒体与可用预算变化。") }
                                item { SettingsToggle("及时补充", state.settings.bufferRefillNearTarget, Icons.Outlined.Sync,
                                    onCheckedChange = { value -> controller.updatePlaybackSettings {
                                        it.copy(bufferRefillNearTarget = value)
                                    } }) }
                                if (!state.settings.bufferRefillNearTarget)
                                    item { AnimeTextField(minimumDraft, { minimumDraft = it; error = null }, "继续读取的补充阈值（秒）") }
                                item { AnimeTextField(maximumDraft, { maximumDraft = it; error = null }, "前方缓冲目标上限（秒）") }
                                item { AnimeTextField(startDraft, { startDraft = it; error = null }, "起播需要的缓冲（秒）") }
                                item { AnimeTextField(rebufferDraft, { rebufferDraft = it; error = null }, "卡顿后恢复需要（秒）") }
                                item { AnimeTextField(forwardDraft, { forwardDraft = it; error = null }, "前方缓冲容量（MiB）",
                                    emptyHint = "自动 · ${preparationBudget.forwardBytes / (1024L * 1024L)}") }
                                item { AnimeTextField(backDraft, { backDraft = it; error = null }, "回看缓冲容量（MiB）",
                                    emptyHint = "自动 · ${preparationBudget.backBytes / (1024L * 1024L)}") }
                                item { AnimeQuietLabel(if (platformKind == PlatformKind.ANDROID)
                                    "回看容量会换算为保留时长，下次打开视频时生效。容量留空使用自动值。"
                                else "容量留空使用自动值。支持的参数会直接更新当前播放，内核限制见本集诊断。") }
                            } else item { AnimeQuietLabel("当前内核自行管理缓冲，可调整单线路重试次数。") }
                            item { AnimeTextField(retryDraft, { retryDraft = it; error = null }, "单线路重试次数，0 关闭自动恢复") }
                            item { MotionButton(onClick = {
                                val minimum = bufferMillis(minimumDraft); val maximum = bufferMillis(maximumDraft)
                                val start = bufferMillis(startDraft); val rebuffer = bufferMillis(rebufferDraft)
                                val retries = retryDraft.trim().toIntOrNull()
                                val forward = forwardDraft.trim().takeIf { it.isNotEmpty() }?.toIntOrNull()
                                val back = backDraft.trim().takeIf { it.isNotEmpty() }?.toIntOrNull()
                                if (minimum == null || maximum == null || start == null || rebuffer == null || retries == null ||
                                    retries < 0 || maximum <= 0 || maximum < minimum || minimum < start || minimum < rebuffer ||
                                    forwardDraft.isNotBlank() && (forward == null || forward <= 0) ||
                                    backDraft.isNotBlank() && (back == null || back < 0))
                                    error = "最大缓冲 ≥ 最小缓冲 ≥ 起播及恢复缓冲，恢复次数不能为负。"
                                else { controller.updatePlaybackSettings { it.copy(bufferMinMs = minimum,
                                    bufferMaxMs = maximum, bufferStartMs = start, bufferRebufferMs = rebuffer,
                                    bufferForwardMiB = forward, bufferBackMiB = back,
                                    automaticRecoveryAttempts = retries) }; error = null }
                            }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("应用缓冲设置") } }
                        }
                        AnimePlayerPanel.DOWNLOAD_OPTIONS -> item(key = "download-options") {
                            downloadTarget?.let { target ->
                                val inventory by controller.offlineDownloadInventory.collectAsStateWithLifecycle()
                                val choices = remember(inventory, target.canTryOfflineEnhancement, target.canTryOfflineFrames) {
                                    inventory.animeOfflineDownloadChoices(target.canTryOfflineEnhancement, target.canTryOfflineFrames)
                                }
                                AnimeEpisodeDownloadChoices(target, choices,
                                    current = visible && target.matches(playback) && controller.canOfferCurrentDownload(state, playback),
                                    submitting = downloadEnqueueOwner != null) { choice ->
                                    if (!stillVisible || section != AnimePlayerPanel.DOWNLOAD_OPTIONS ||
                                        downloadTarget !== target || downloadEnqueueOwner != null) return@AnimeEpisodeDownloadChoices
                                    val receiptOwner = Any()
                                    downloadEnqueueOwner = receiptOwner
                                    error = null
                                    controller.downloadEpisodeWithChoice(target, choice) callback@{ result ->
                                        if (!stillVisible || section != AnimePlayerPanel.DOWNLOAD_OPTIONS ||
                                            downloadTarget !== target || downloadEnqueueOwner !== receiptOwner) return@callback
                                        downloadEnqueueOwner = null
                                        result.fold(onSuccess = { receipt ->
                                            existingDownload = receipt as? AnimeDownloadEnqueueResult.AlreadySaved
                                            show(AnimePlayerPanel.DOWNLOADS)
                                        }, onFailure = { failure -> error = failure.message ?: "下载还未登记，请重试。" })
                                    }
                                }
                            }
                        }
                        AnimePlayerPanel.DOWNLOADS -> Unit
                        AnimePlayerPanel.DANMAKU, AnimePlayerPanel.DANMAKU_SEARCH,
                        AnimePlayerPanel.DANMAKU_DISPLAY, AnimePlayerPanel.DANMAKU_ACCESS -> Unit
                    }
                    if (error != null) item { Text(error.orEmpty(), color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall) }
                    if (state.notice != null) item { AnimeQuietLabel(state.notice) }
                }
                }
            }
    }
}

@Composable
private fun AnimeSubtitleContinuity(controller: AnimeController, shown: AnimePlayerState, active: Boolean,
    onError: (String?) -> Unit) {
    val saved by controller.subtitleChoice.collectAsStateWithLifecycle()
    val expected = saved
    val current = remember(shown.phase, shown.capabilities, shown.tracks) { AnimeSubtitleChoice.current(shown) }
    val hasSubtitles = shown.tracks.any { it.kind == AnimeTrackKind.SUBTITLE }
    if (expected == null && !hasSubtitles) return
    val match = remember(expected, shown.tracks) { expected?.match(shown.tracks) }
    val canChange = active && (shown.phase == AnimePlayerPhase.READY || shown.ended && expected != null) &&
        (current != null || expected != null)
    Column(Modifier.fillMaxWidth()) {
        SettingsToggle("本次连播沿用字幕选择", expected != null, Icons.Outlined.Subtitles, enabled = canChange) { enabled ->
            onError(if (controller.retainSubtitles(shown, expected, enabled)) null else "字幕轨道已变化，请重新选择。")
        }
        AnimeQuietLabel(when {
            shown.ended && expected != null -> "本集已播完。关闭沿用后，下集使用播放器默认字幕设置。"
            shown.phase != AnimePlayerPhase.READY -> "开播后可选择连播时使用的字幕。"
            expected != null && !hasSubtitles -> "当前视频暂无可选字幕，下次切集或换源仍会沿用你的选择。"
            expected?.disabled == true && current != expected -> "已记住关闭字幕，当前视频仍在显示字幕。"
            expected?.disabled == true -> "本番切集或换源时关闭字幕，手动改选后取消沿用。"
            expected != null && match == null -> "未找到语言和名称都匹配的唯一字幕「${expected.label}」，保留当前选择。"
            expected != null && expected != current -> "已记住「${expected.label}」，当前视频未选用这条字幕。"
            expected != null -> "本番切集或换源时沿用「${expected.label}」，手动改选后取消沿用。"
            current == null -> "当前字幕缺少明确的语言或唯一名称，仅可单集选择。"
            current.disabled -> "开启后，本番切集或换源时继续关闭字幕。"
            else -> "本番切集或换源时，仅沿用语言和名称都匹配的唯一字幕。"
        }, Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        if (!shown.ended && hasSubtitles && expected != null && current != expected && (expected.disabled || match != null)) {
            MotionTextButton(onClick = {
                val applied = controller.subtitleChoice.value == expected && controller.chooseSubtitle(shown, match?.id)
                onError(if (applied) null else "字幕轨道已变化，请重新选择。")
            }, enabled = canChange, modifier = Modifier.heightIn(min = 44.dp)) {
                Text(if (expected.disabled) "现在关闭字幕" else "使用已记住的字幕")
            }
        }
    }
}

private fun currentEpisodeDownloadLabel(state: AnimeScreenState) =
    if (state.driveTranscoded && state.selectedPlaybackOption?.sourceId == dev.mangaflow.anime.cloud.CLOUD_SOURCE)
        "下载本集原文件" else "下载当前集"

private val AnimePlayerPanel.desktopDestination: AnimePlayerPanel
    get() = when (this) {
        AnimePlayerPanel.SPEED, AnimePlayerPanel.DOWNLOAD_OPTIONS -> AnimePlayerPanel.GENERAL
        AnimePlayerPanel.VIDEO_PREFERENCE -> AnimePlayerPanel.VIDEO_SOURCE
        AnimePlayerPanel.DANMAKU_SEARCH, AnimePlayerPanel.DANMAKU_ACCESS, AnimePlayerPanel.DANMAKU_DISPLAY -> AnimePlayerPanel.DANMAKU
        AnimePlayerPanel.SLEEP, AnimePlayerPanel.SKIP, AnimePlayerPanel.SEEK_STEP, AnimePlayerPanel.BUFFER,
        AnimePlayerPanel.PREPARATION, AnimePlayerPanel.NEXT_PREPARATION, AnimePlayerPanel.DOWNLOADS -> AnimePlayerPanel.ADVANCED
        else -> this
    }

private fun playbackDestinations(capabilities: Set<AnimePlayerCapability>, localVideo: Boolean) = buildList {
    add(MediaSettingsDestination(AnimePlayerPanel.GENERAL, "播放", Icons.Outlined.PlayCircleOutline))
    add(MediaSettingsDestination(AnimePlayerPanel.VIDEO_SOURCE, "画面", Icons.Outlined.AspectRatio))
    if (AnimePlayerCapability.VOLUME in capabilities || AnimePlayerCapability.AUDIO_TRACKS in capabilities)
        add(MediaSettingsDestination(AnimePlayerPanel.AUDIO, "声音", Icons.Outlined.VolumeUp))
    if (AnimePlayerCapability.SUBTITLE_TRACKS in capabilities)
        add(MediaSettingsDestination(AnimePlayerPanel.SUBTITLES, "字幕", Icons.Outlined.Subtitles))
    if (!localVideo) add(MediaSettingsDestination(AnimePlayerPanel.DANMAKU, "弹幕", Icons.Outlined.ChatBubbleOutline))
    add(MediaSettingsDestination(AnimePlayerPanel.VIDEO, "增强", Icons.Outlined.AutoAwesome))
    add(MediaSettingsDestination(AnimePlayerPanel.ADVANCED, "更多", Icons.Outlined.Tune))
}

@Composable
private fun PlaybackSettingsList(scroll: LazyListState, overview: Boolean, desktop: Boolean,
    modifier: Modifier, wrapHeight: Boolean, content: LazyListScope.() -> Unit) {
    Box(modifier.fillMaxWidth()) {
        LazyColumn(if (wrapHeight) Modifier.fillMaxWidth() else Modifier.fillMaxSize(), state = scroll,
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 5.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(if (overview) 1.dp else 5.dp), content = content)
        if (desktop) DesktopVerticalScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 3.dp))
    }
}

@Composable
private fun AnimeQuickPlaybackSpeed(speed: Float, active: Boolean, labelled: Boolean,
    onChange: (Float) -> Unit, onMore: () -> Unit) {
    val presets = remember(speed) {
        val common = listOf(1f, 1.25f, 1.5f, 2f)
        if (speed in common) common else (common + speed).sorted()
    }
    val choices: @Composable (Modifier) -> Unit = { modifier ->
        AnimeChoiceStrip(presets.map(::animeSpeedLabel), presets.indexOf(speed), onSelect = { onChange(presets[it]) },
            modifier = modifier.semantics { contentDescription = "播放倍速" }, active = active)
    }
    if (labelled) {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("播放倍速", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleSmall)
                MotionTextButton(onClick = onMore, enabled = active,
                    modifier = Modifier.heightIn(min = 44.dp).semantics { contentDescription = "更多倍速与长按设置" },
                    contentPadding = PaddingValues(horizontal = 8.dp)) { Text("更多") }
            }
            choices(Modifier.fillMaxWidth())
        }
        return
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        MotionIconButton(onClick = onMore, enabled = active, modifier = Modifier.size(44.dp),
            tooltip = "更多倍速与长按设置") {
            Icon(Icons.Outlined.Speed, "更多倍速与长按设置", Modifier.size(19.dp))
        }
        choices(Modifier.weight(1f))
    }
}

@Composable
private fun AnimePlayerSettingsSection(title: String) {
    Text(title, Modifier.padding(start = 8.dp, top = 14.dp, bottom = 3.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface)
}

private const val SleepTimerSettingKey = "sleep-timer-summary"

@Composable
private fun AnimeSleepTimerSetting(
    deadlineMs: Long?, atEpisodeEnd: Boolean, panelActive: Boolean, scroll: LazyListState, onClick: () -> Unit,
) {
    val summary = when {
        atEpisodeEnd -> "本集结束"
        deadlineMs == null -> "关闭"
        else -> {
            val refresh = if (windowsPlatform && panelActive) {
                // A visible window need not be focused; minimizing moves its lifecycle below STARTED.
                val started = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value
                    .isAtLeast(Lifecycle.State.STARTED)
                val inViewport by remember(scroll) { derivedStateOf {
                    val layout = scroll.layoutInfo
                    layout.visibleItemsInfo.any {
                        it.key == SleepTimerSettingKey && it.offset < layout.viewportEndOffset &&
                            it.offset + it.size > layout.viewportStartOffset
                    }
                } }
                started && inViewport
            } else false
            val remaining = if (refresh) {
                var left by remember(deadlineMs) {
                    mutableLongStateOf((deadlineMs - wallTimeMillis()).coerceAtLeast(0L))
                }
                LaunchedEffect(deadlineMs) {
                    while (true) {
                        val current = (deadlineMs - wallTimeMillis()).coerceAtLeast(0L)
                        left = current
                        // Keep animeTime's floor-to-seconds formatting and stop on its displayed zero.
                        if (current < 1_000L) break
                        delay(current % 1_000L + 1L)
                    }
                }
                left
            } else (deadlineMs - wallTimeMillis()).coerceAtLeast(0L)
            animeTime(remaining)
        }
    }
    AnimePlayerSettingLink(Icons.Outlined.Bedtime, "睡眠计时", summary, onClick)
}

@Composable
private fun AnimePlayerSettingLink(icon: ImageVector, title: String, value: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    val window = LocalMangaWindow.current
    val inlineValue = value.isNotBlank() && value.length <= 14 && window.width >= 264.dp * window.fontScale
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
        .motionPress(interaction, pressedScale = .98f).heightIn(min = 46.dp)
        .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Box(Modifier.size(27.dp), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(19.dp), tint = colors.onSurfaceVariant)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = colors.onSurface)
            if (!inlineValue && value.isNotBlank()) Text(value, style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (inlineValue) Text(value, Modifier.widthIn(max = window.width * .38f),
            style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(14.dp), tint = colors.onSurfaceVariant)
    }
}

internal fun animeScaleLabel(scale: AnimeVideoScale): String = when (scale) {
    AnimeVideoScale.FIT -> "适应"
    AnimeVideoScale.FILL -> "拉伸"
    AnimeVideoScale.ZOOM -> "填满"
}

internal val animePlaybackSpeedPresets = listOf(.75f, 1f, 1.25f, 1.5f, 2f)

internal fun animeSpeedLabel(speed: Float): String =
    (if (speed % 1f == 0f) speed.toInt().toString() else speed.toString()) + "×"

private fun bufferSeconds(milliseconds: Int): String = if (milliseconds % 1000 == 0) (milliseconds / 1000).toString()
    else (milliseconds / 1000.0).toString()

private fun bufferMillis(seconds: String): Int? = seconds.trim().toDoubleOrNull()?.takeIf {
    it.isFinite() && it >= 0 && it * 1000.0 <= Int.MAX_VALUE
}?.let { (it * 1000.0).toInt() }

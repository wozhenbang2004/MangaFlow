package dev.mangaflow.reader

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mangaflow.data.ChapterVariant
import dev.mangaflow.data.Page
import dev.mangaflow.data.ReaderSourceStandby
import dev.mangaflow.data.approximateReaderPage
import dev.mangaflow.experience.PrefetchBudgetExceeded
import dev.mangaflow.experience.PrefetchCapacityExceeded
import dev.mangaflow.experience.PrefetchDiskQuotaDeferred
import dev.mangaflow.experience.PrefetchResourceBusy
import dev.mangaflow.experience.PrefetchWindowShortage
import dev.mangaflow.experience.PrefetchPromoted
import dev.mangaflow.experience.ExperienceAdmissionDeferred
import dev.mangaflow.experience.PrefetchWorkSnapshot
import dev.mangaflow.experience.PrefetchStage
import dev.mangaflow.experience.PrefetchImageInactivityException
import coil3.network.HttpException
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.net.NetworkFailureKind
import dev.mangaflow.net.networkFailureKind
import dev.mangaflow.data.plugins.ScriptImageRefreshRequired
import dev.mangaflow.data.sources.JmImageRefreshRequired
import dev.mangaflow.data.sources.JmPageLimit
import dev.mangaflow.data.sources.JmPageLimitExceeded
import dev.mangaflow.ui.experienceCacheSize
import dev.mangaflow.storage.DownloadStorageException
import dev.mangaflow.storage.DownloadPhase
import dev.mangaflow.platform.wallTimeMillis
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind
import dev.mangaflow.platform.monotonicTimeMillis
import dev.mangaflow.platform.storage.StorageLock
import dev.mangaflow.storage.DownloadProgress
import dev.mangaflow.storage.downloadHttpStatus
import dev.mangaflow.storage.downloadRetryDelayMillis
import kotlinx.atomicfu.locks.synchronized
import dev.mangaflow.ui.ChapterSourceLogo
import dev.mangaflow.ui.motion.MotionBusyIndicator
import dev.mangaflow.ui.motion.MotionIconButton
import dev.mangaflow.ui.motion.MotionTextButton
import dev.mangaflow.ui.motion.LocalMotionEnabled
import dev.mangaflow.ui.motion.MangaMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlin.time.TimeMark
import kotlin.time.TimeSource

internal typealias ReaderPageResolver = suspend (Page, ((Long) -> Unit)?) -> Page

/** A decoder queue deadline does not invalidate already downloaded original bytes. */
internal fun isReaderAdmissionDeferred(failure: Throwable): Boolean {
    var cause: Throwable? = failure
    repeat(8) {
        val current = cause ?: return false
        if (current is ExperienceAdmissionDeferred) return true
        cause = current.cause
    }
    return false
}

private val readerStorageFull = Regex("(?i)ENOSPC|no space left|disk full|磁盘空间不足|存储空间不足")

/** An optional budget, cancellation or foreground promotion says nothing about source health. */
internal fun isReaderPrefetchFailure(failure: Throwable): Boolean {
    var cause: Throwable? = failure
    repeat(8) {
        val current = cause ?: return true
        if (current is CancellationException || current is PrefetchBudgetExceeded || current is PrefetchPromoted ||
            current is ExperienceAdmissionDeferred || current is OutOfMemoryError || current is DownloadRouteException ||
            current is ScriptImageRefreshRequired || current is JmImageRefreshRequired || current is DownloadStorageException) return false
        if (current is PrefetchImageInactivityException && !current.sourceFailure) return false
        if (readerStorageFull.containsMatchIn(current.message.orEmpty())) return false
        cause = current.cause
    }
    return true
}

private val readerImageHttpStatus = Regex("""(?i)\bHTTP\s+(\d{3})\b""")
private val readerImageUserAction = Regex("(?i)登录|验证码|人机验证|限流|拒绝|forbidden|captcha|unauthorized")

/** Page retries stay on the chosen source and stop when access or local resources need attention. */
internal fun canRetryReaderImage(failure: Throwable): Boolean {
    if (!isReaderPrefetchFailure(failure) || networkFailureKind(failure) == NetworkFailureKind.TLS) return false
    var cause: Throwable? = failure
    repeat(8) {
        val current = cause ?: return true
        val status = if (current is HttpException) {
            if (current.response.headers["Retry-After"] != null) return false
            current.response.code
        } else (current as? Exception)?.downloadHttpStatus()
            ?: readerImageHttpStatus.find(current.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
        if ((current as? Exception)?.downloadRetryDelayMillis()?.let { it > 0L } == true) return false
        if (status != null && status != 408 && status !in 500..599) return false
        if (readerImageUserAction.containsMatchIn(current.message.orEmpty())) return false
        cause = current.cause
    }
    return true
}

/** Local lookup, decode and an existing download's queue are not evidence of a failing source. */
internal fun readerTimeoutIsSource(work: PrefetchWorkSnapshot?, shared: DownloadProgress?): Boolean {
    if (work?.stage == PrefetchStage.CHECKING) return false
    if (shared != null) return shared.phase in setOf(DownloadPhase.CONNECTING,
        DownloadPhase.FIRST_BYTE_WAIT, DownloadPhase.TRANSFERRING) && shared.waitingReason == null
    return work?.admitted == true && work.stage == PrefetchStage.DOWNLOADING
}

/** Keep local optional-work stops distinct from a failed image or unreachable source. */
internal fun readerPrefetchErrorLabel(failure: Throwable): String {
    var cause: Throwable? = failure
    val chain = mutableListOf<Throwable>()
    repeat(8) {
        val current = cause ?: return@repeat
        chain += current
        cause = current.cause
    }
    chain.firstNotNullOfOrNull { cause ->
        when (cause) {
            is PrefetchDiskQuotaDeferred -> "原图写入空间暂不可用"
            is PrefetchWindowShortage -> "本轮预读剩余额度不足以容纳本页"
            is JmPageLimitExceeded -> when (cause.limit) {
                JmPageLimit.ENCODED_BYTES -> "单页图片大小超过 ${experienceCacheSize(cause.maximum)} 上限"
                JmPageLimit.RESTORED_PIXELS -> "单页还原超过 ${cause.maximum} 像素上限"
            }
            is PrefetchResourceBusy -> when {
                cause.streamingGeneration != null && cause.materializationGeneration != null -> "等待原图传输和图片处理额度释放"
                cause.streamingGeneration != null -> "等待原图传输额度释放"
                cause.materializationGeneration != null -> "等待图片处理内存释放"
                else -> "等待预读资源释放"
            }
            is PrefetchCapacityExceeded -> {
                val streaming = cause.streamingLimitBytes
                val processing = cause.materializationLimitBytes
                when {
                    streaming != null && processing != null -> "单页所需资源超过传输和图片处理上限"
                    streaming != null -> "单页需要的传输额度超过 ${experienceCacheSize(streaming)}"
                    processing != null -> "单页需要的处理内存超过 ${experienceCacheSize(processing)}"
                    cause.streamingBytes == 0L && cause.materializationBytes > 0L -> "单页需要的内存超过图片处理上限"
                    cause.materializationBytes == 0L && cause.streamingBytes > 0L -> "单页需要的传输额度超过上限"
                    else -> "单页所需资源超过预读上限"
                }
            }
            else -> null
        }
    }?.let { return it }
    return when {
        chain.any { it is PrefetchBudgetExceeded } -> "预读达到当前资源上限"
        chain.any { it is ExperienceAdmissionDeferred } -> "资源保护暂缓"
        chain.any { it is PrefetchPromoted } -> "交由当前页继续"
        chain.any { it is OutOfMemoryError } -> "内存保护暂缓"
        chain.any { it is DownloadRouteException } -> "线路配置暂不可用"
        chain.any { it is ScriptImageRefreshRequired || it is JmImageRefreshRequired } -> "来源版本已变化，请重新读取"
        chain.any { it is DownloadStorageException } -> "本机存储暂不可用"
        chain.filterIsInstance<PrefetchImageInactivityException>().firstOrNull()?.sourceFailure == false -> "准备资源等待超时"
        chain.any { it is PrefetchImageInactivityException } -> "等待图片新数据超时"
        chain.any { it is CancellationException } -> "预读已取消"
        else -> chain.asReversed().map { readerPageErrorLabel(it.message.orEmpty()) }
            .firstOrNull { it != "暂时无法加载" } ?: "图片预读未完成"
    }
}

/** One foreground wait owns its cancellation; shared downloads retain their own owner. */
internal class ReaderLoadAttempt {
    val startedAt: TimeMark = TimeSource.Monotonic.markNow()
    private val createdAt = wallTimeMillis()
    private var observedTransfer: String? = null
    private var observedBytes = 0L
    private var byteProgress: TimeMark? = null
    private val byteLock = StorageLock()
    var stopped by mutableStateOf(false)
    var active = true
    val acceptsResult: Boolean get() = active && !stopped

    /** A new download request never revives the old reader attempt which had awaited another one. */
    fun observeTransfer(progress: DownloadProgress): Boolean = synchronized(byteLock) {
        if (!acceptsResult || progress.transferId.isEmpty()) return@synchronized false
        val first = observedTransfer == null
        if (first) observedTransfer = progress.transferId
        if (observedTransfer != progress.transferId) return@synchronized false
        val bytes = progress.transferredBytes
        if (bytes > observedBytes && progress.lastProgressAt != null &&
            (!first || progress.lastProgressAt >= createdAt)) byteProgress = TimeSource.Monotonic.markNow()
        observedBytes = maxOf(observedBytes, bytes)
        true
    }

    /** Visibility starts a fresh bounded wait; only new bytes in this request move its idle clock. */
    fun idleMillis(visibleSince: TimeMark, transportProgressAt: Long? = null): Long = synchronized(byteLock) {
        minOf(visibleSince.elapsedNow().inWholeMilliseconds,
            byteProgress?.elapsedNow()?.inWholeMilliseconds ?: Long.MAX_VALUE,
            transportProgressAt?.let { monotonicTimeMillis() - it } ?: Long.MAX_VALUE).coerceAtLeast(0L)
    }
}

@Composable
internal fun rememberReaderPageTransfer(attempt: ReaderLoadAttempt, page: Page,
    observer: (Page) -> Flow<DownloadProgress?>, enabled: Boolean): State<DownloadProgress?> {
    val progress = remember(attempt) { mutableStateOf<DownloadProgress?>(null) }
    LaunchedEffect(attempt, page, observer, enabled) {
        progress.value = null
        if (!enabled || !attempt.acceptsResult) return@LaunchedEffect
        observer(page).collect { current ->
            progress.value = current?.takeIf { attempt.observeTransfer(it) }
        }
    }
    return progress
}

internal const val LOCAL_DOWNLOADED_IMAGE_UNAVAILABLE = "本地原图不可用，请返回下载查看"

/** Do not present transport URLs, request keys or raw exception chains as reading UI. */
internal fun readerPageErrorLabel(raw: String): String = when {
    raw == LOCAL_DOWNLOADED_IMAGE_UNAVAILABLE -> raw
    raw == "已停止等待" || raw == "章节请求已中断，请重新读取" -> raw
    // A transport error can already have been reduced to a safe caption. Preserve
    // that diagnosis through the second pass, without exposing arbitrary messages.
    raw == "来源暂时限制访问" || raw == "图片地址可能已失效" || raw == "安全连接未能建立" ||
        raw == "暂时无法连接来源" || raw == "准备资源等待超时" || raw == "资源暂缓" ||
        raw == "图片线路暂不可用，重试本页" || raw == "图片清单已更新，请重新打开本章" ||
        raw == "本机文件暂时无法读取" -> raw
    readerStorageFull.containsMatchIn(raw) -> "本机存储空间不足"
    raw.contains("登录") || raw.contains("unauthorized", true) -> "来源要求登录"
    raw.contains("验证码") || raw.contains("人机验证") || raw.contains("captcha", true) -> "来源要求人机验证"
    raw.contains("准备等待超时") || raw.contains("资源等待超时") -> "准备资源等待超时"
    raw.contains("等待下载资源") || raw.contains("资源保护暂缓") || raw.contains("内存保护暂缓") -> "资源暂缓"
    raw.contains("timeout", true) || raw.contains("timed out", true) || raw.contains("超时") -> "连接超时"
    raw.contains("UnknownHost", true) || raw.contains("resolve host", true) || raw.contains("DNS", true) -> "暂时无法连接来源"
    raw.contains("429") || raw.contains("限流") -> "来源暂时限制访问"
    raw.contains("401") || raw.contains("403") || raw.contains("拒绝") || raw.contains("forbidden", true) -> "来源拒绝了请求"
    raw.contains("404") || raw.contains("not found", true) -> "图片地址可能已失效"
    raw.contains("SSL", true) || raw.contains("certificate", true) || raw.contains("TLS", true) -> "安全连接未能建立"
    raw.contains("禁漫图片线路") -> "图片线路暂不可用，重试本页"
    raw.contains("图片还原") -> "图片还原失败"
    raw.contains("图片清单已变化") -> "图片清单已更新，请重新打开本章"
    raw.contains("decode", true) || raw.contains("解码") -> "图片解码失败"
    raw.contains("本机存储") || raw.contains("本地") -> "本机文件暂时无法读取"
    raw.contains("来源版本已变化") -> "来源版本已变化，请重新读取"
    raw.contains("线路配置") -> "线路配置暂不可用"
    raw.contains("没有可") || raw.contains("还没有可") -> "这一章暂时没有可读图片"
    raw.contains("连接") || raw.contains("socket", true) -> "连接已中断"
    else -> "暂时无法加载"
}

/** Only this caption ticks; elapsed time never masquerades as byte progress. */
@Composable
internal fun ReaderWaitCaption(startedAt: TimeMark, waiting: Boolean, color: Color) {
    var seconds by remember(startedAt, waiting) {
        mutableIntStateOf(startedAt.elapsedNow().inWholeSeconds.toInt().coerceAtLeast(0))
    }
    LaunchedEffect(startedAt, waiting) {
        while (waiting) {
            seconds = startedAt.elapsedNow().inWholeSeconds.toInt().coerceAtLeast(0)
            delay(1_000)
        }
    }
    if (seconds > 0) Text("${seconds}秒", fontSize = 11.sp, color = color, maxLines = 1)
}

/** Keep the reading canvas clear. The progress ring is also the cancel target.
 * A screen reader can still query the real stage, location and transfer counters. */
@Composable
private fun ReaderPendingImage(
    foreground: Color, label: String, startedAt: TimeMark, transfer: DownloadProgress?, onStop: () -> Unit,
) {
    val expected = transfer?.let { live -> live.expectedBytes?.takeIf { it > 0L && live.receivedBytes in 0L..it } }
    val fraction = if (transfer != null && expected != null && transfer.phase == DownloadPhase.TRANSFERRING &&
        transfer.activePages == 1 && transfer.waitingReason == null)
        (transfer.receivedBytes.toDouble() / expected).toFloat() else null
    val status = if (transfer == null) label else buildString {
        append(label)
        append("，").append(transfer.waitingReason?.label ?: transfer.phase.label)
        if (transfer.receivedBytes > 0L) {
            append("，").append(readerTransferBytes(transfer.receivedBytes))
            expected?.let { append(" / ").append(readerTransferBytes(it)) }
        }
    }
    MotionIconButton(onClick = onStop, modifier = Modifier.size(48.dp)) {
        Box(Modifier.semantics {
            val seconds = startedAt.elapsedNow().inWholeSeconds
            contentDescription = status + (if (seconds > 0L) "，已等待 ${seconds} 秒" else "") + "，停止等待"
        }, contentAlignment = Alignment.Center) {
            val ink = foreground.copy(alpha = .68f)
            if (fraction == null) MotionBusyIndicator(Modifier.size(26.dp), color = ink, strokeWidth = 1.6.dp)
            else MotionBusyIndicator(progress = { fraction }, modifier = Modifier.size(26.dp),
                color = ink, strokeWidth = 1.6.dp, trackColor = foreground.copy(alpha = .12f))
            Icon(Icons.Outlined.Close, null, Modifier.size(12.dp), tint = ink)
        }
    }
}

/** Adapt existing page-local recovery; disclose alternatives only for slow/failed waits. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReaderImageRecovery(
    modifier: Modifier = Modifier,
    index: Int?,
    failure: String,
    alternatives: List<ChapterVariant>,
    onRetry: () -> Unit,
    onSwitch: (ChapterVariant) -> Unit,
    onMore: (Rect?) -> Unit,
    onControls: () -> Unit,
    attempt: ReaderLoadAttempt,
    startedAt: TimeMark = attempt.startedAt,
    pending: Boolean = false,
    slow: Boolean = false,
    stage: String = "请求图片",
    pageCount: Int = 0,
    sourceName: String = "",
    transferProgress: DownloadProgress? = null,
    readySourceVariants: Map<String, ReaderSourceStandby> = emptyMap(),
    foreground: Color = MaterialTheme.colorScheme.onSurface,
    onStop: () -> Unit = {},
    onRepairPage: (() -> Unit)? = null,
    chapterTitle: String? = null,
    returnChapter: String? = null,
    onReturnChapter: (() -> Unit)? = null,
) {
    // Multiple editions from one provider must be selected explicitly, not guessed.
    val direct = remember(alternatives, index, pending) {
        when {
            pending -> emptyList()
            index != null -> alternatives.take(2) // Opens explicit artwork confirmation.
            else -> alternatives.groupBy { it.sourceId }.values.mapNotNull { it.singleOrNull() }.take(2)
        }
    }
    val hasMore = alternatives.size > direct.size
    val desktop = platformKind == PlatformKind.DESKTOP
    var moreAnchor by remember { mutableStateOf<Rect?>(null) }
    val scroll = if (index == null) Modifier.verticalScroll(rememberScrollState()) else Modifier
    Column(modifier.widthIn(max = if (desktop) 420.dp else 300.dp)
        .animateContentSize(tween(if (LocalMotionEnabled.current) MangaMotion.Quick else 0))
        .then(scroll)
        .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        val location = if (index == null) chapterTitle?.takeIf { it.isNotBlank() } ?: "当前章节"
            else if (pageCount > 0) "第 ${index + 1} / $pageCount 页"
            else "第 ${index + 1} 页"
        val origin = listOf(location, sourceName).filter { it.isNotBlank() }.joinToString(" · ")
        if (pending) {
            ReaderPendingImage(foreground, "$origin，$stage", startedAt,
                transferProgress?.takeIf { attempt.acceptsResult }, onStop)
            if (slow) FlowRow(horizontalArrangement = Arrangement.Center) {
                MotionIconButton(onRetry, Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Refresh, if (index == null) "重新读取" else "重试本页",
                        Modifier.size(20.dp), tint = foreground)
                }
                if (index != null && alternatives.isNotEmpty() && onRepairPage != null)
                    MotionIconButton(onRepairPage, Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Check, "补此页", Modifier.size(19.dp), tint = foreground)
                    }
                if (alternatives.isNotEmpty()) MotionIconButton({ onMore(moreAnchor) },
                    Modifier.size(48.dp).onGloballyPositioned { coordinates ->
                        val point = coordinates.localToScreen(Offset.Zero)
                        if (point.isSpecified) moreAnchor = Rect(point, Size(coordinates.size.width.toFloat(),
                            coordinates.size.height.toFloat()))
                    }) {
                    Icon(Icons.Outlined.MoreHoriz, "选择来源", Modifier.size(19.dp), tint = foreground)
                }
                MotionIconButton(onControls, Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Tune, "显示阅读工具", Modifier.size(19.dp), tint = foreground)
                }
                if (index == null && returnChapter != null && onReturnChapter != null)
                    MotionIconButton(onReturnChapter, Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回 $returnChapter", Modifier.size(19.dp), tint = foreground)
                    }
            }
        } else {
            Text(readerPageErrorLabel(failure), fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium,
                color = foreground, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(origin, fontSize = 11.sp, color = foreground.copy(alpha = .64f), maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            if (attempt.acceptsResult) dev.mangaflow.ui.RecoveryHint(active = true, tint = foreground.copy(alpha = .78f))
            FlowRow(horizontalArrangement = Arrangement.Center, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                MotionTextButton(onClick = onRetry,
                    colors = ButtonDefaults.textButtonColors(containerColor = foreground.copy(alpha = .08f))) {
                    Icon(Icons.Outlined.Refresh, null, Modifier.size(16.dp), tint = foreground)
                    Spacer(Modifier.width(5.dp))
                    Text(if (index == null) "重新读取" else "重试本页", fontSize = 12.sp, color = foreground)
                }
                if (index != null && alternatives.isNotEmpty() && onRepairPage != null)
                    MotionTextButton(onClick = onRepairPage) {
                        Icon(Icons.Outlined.Check, null, Modifier.size(15.dp), tint = foreground)
                        Spacer(Modifier.width(5.dp))
                        Text("补此页", fontSize = 12.sp, color = foreground)
                    }
                MotionTextButton(onClick = onControls, modifier = if (desktop) Modifier else Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Tune, if (desktop) null else "显示阅读工具", Modifier.size(16.dp), tint = foreground)
                    if (desktop) {
                        Spacer(Modifier.width(5.dp))
                        Text("阅读工具", fontSize = 12.sp, color = foreground)
                    }
                }
            }
            if (index == null && returnChapter != null && onReturnChapter != null) {
                MotionTextButton(onClick = onReturnChapter) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, Modifier.size(16.dp), tint = foreground)
                    Spacer(Modifier.width(6.dp))
                    Text("返回 $returnChapter", color = foreground, fontSize = 13.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (alternatives.isNotEmpty()) {
                FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center,
                    verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    for (variant in direct) {
                        MotionTextButton(onClick = { onSwitch(variant) }) {
                            ChapterSourceLogo(variant.sourceId, variant.sourceName, Modifier.size(17.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(variant.sourceName, fontSize = 11.sp, maxLines = 1, color = foreground,
                                overflow = TextOverflow.Ellipsis)
                            val standby = readySourceVariants[variant.storageId]?.takeIf { prepared ->
                                index != null && pageCount > 0 && prepared.totalPages != null && prepared.totalPages > 0 &&
                                    prepared.targetPageIndex == approximateReaderPage(index, pageCount, prepared.totalPages)
                            }
                            if (standby != null) {
                                val target = standby.targetPageIndex
                                Spacer(Modifier.width(3.dp))
                                Icon(Icons.Outlined.Check, "备用已预热" +
                                    (target?.let { "，约第 ${it + 1} 页" } ?: "") + "；确认相同画面后补当前页",
                                    Modifier.size(12.dp), tint = foreground.copy(alpha = .65f))
                            }
                        }
                    }
                    if (hasMore || index != null) MotionTextButton(onClick = { onMore(moreAnchor) },
                        modifier = Modifier.onGloballyPositioned { coordinates ->
                            val point = coordinates.localToScreen(Offset.Zero)
                            if (point.isSpecified) moreAnchor = Rect(point,
                                Size(coordinates.size.width.toFloat(), coordinates.size.height.toFloat()))
                        }) {
                        Icon(Icons.Outlined.MoreHoriz, null, Modifier.size(17.dp), tint = foreground)
                        Text(if (index == null) "更多源" else "整章来源", fontSize = 11.sp, color = foreground)
                    }
                }
                Text(if (index == null) "换源按相近进度续读，分图可能不同" else "点来源对齐单页 · 附近位置仅为估算", fontSize = 10.sp,
                    color = foreground.copy(alpha = .55f), maxLines = 2)
            }
        }
    }
}

private fun readerTransferBytes(bytes: Long): String = if (bytes >= 1_048_576L) {
    val tenths = bytes / 1_048_576L * 10L + bytes % 1_048_576L * 10L / 1_048_576L
    "${tenths / 10}.${tenths % 10} MiB"
} else if (bytes >= 1024L) "${bytes / 1024L} KiB" else "$bytes B"

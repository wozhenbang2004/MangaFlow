package dev.mangaflow.update

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.AtomicFile
import android.util.Base64
import dev.mangaflow.APP_DISPLAY_NAME
import dev.mangaflow.reader.panels.PanelRuntimeId
import dev.mangaflow.reader.panels.PanelRuntimeStore
import dev.mangaflow.net.DownloadCategory
import dev.mangaflow.net.DownloadRouteException
import dev.mangaflow.net.DownloadRoutingStore
import dev.mangaflow.net.DownloadRouteSnapshot
import dev.mangaflow.net.openDownloadConnection
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.URL
import java.security.DigestInputStream
import java.security.MessageDigest
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.interfaces.RSAPublicKey
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.UUID
import javax.net.ssl.SSLException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private val ApplicationTransferStatus.interruption: UpdateInterruption?
    get() = when (this) {
        ApplicationTransferStatus.FAILED -> UpdateInterruption.FAILED
        ApplicationTransferStatus.PAUSED -> UpdateInterruption.PAUSED
        else -> null
    }

internal actual suspend fun UpdateManager.backgroundSchedule(): UpdateSchedule =
    withContext(Dispatchers.IO) { schedule() }

internal actual fun UpdateManager.openBackgroundSettings(): Boolean = showSystemSettings()

private const val UPDATE_JOB_ID = 84217

internal fun updateSettingsIntent(context: Context): PendingIntent? {
    val intent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
    intent.putExtra("open_updates", true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    return PendingIntent.getActivity(context, UPDATE_JOB_ID, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
}

/** An APK release is trusted by the certificate that signed the installed app. */
actual class UpdateManager private constructor(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val preferences = context.getSharedPreferences("app_updates", Context.MODE_PRIVATE)
    private val root = File(context.cacheDir, "updates")
    private val metadata = AtomicFile(File(context.noBackupFilesDir, "app-update.json"))
    private val operation = AtomicBoolean(false)
    private val cancelled = AtomicBoolean(false)
    private val started = AtomicBoolean(false)
    private val foregroundCheck = ForegroundUpdateCheck(preferences.getLong("check_retry_at", 0L)) { deadline ->
        preferences.edit().putLong("check_retry_at", deadline).apply()
    }
    private val _state = MutableStateFlow(UpdateState(lastChecked = preferences.getLong("last_check", 0)))
    actual val state: StateFlow<UpdateState> = _state.asStateFlow()
    @Volatile private var connection: HttpURLConnection? = null
    @Volatile private var scheduledWork: String? = null
    // Keep only identity in memory. A missing receipt can end the visible wait,
    // but can never recreate a route, authorize a download or start a check.
    private class QueuedApk(task: ApplicationTransferIntent) {
        val requestId = task.requestId
        val workId = task.workId
        val sha256 = task.payload.optString("sha256")
        val versionCode = task.payload.optLong("versionCode")
    }
    @Volatile private var queued: QueuedApk? = null
    private val queuedRequest get() = queued?.requestId
    private val checkLock = Any()
    private val reminderLock = Any()
    private var checkToken: String? = null
    private var checkJob: Job? = null
    private val installLock = Any()
    private var installationNotice: Pair<Int, String>? = null
    private var heldInstallConfirmation: Triple<Int, String, PendingIntent>? = null
    internal val installationEvents = MutableStateFlow(0L)

    actual val automatic: Boolean get() = preferences.getBoolean("automatic", true)

    actual fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            // JobScheduler may reject registration. Existing transfers and a foreground
            // version check must still be recoverable on this launch.
            schedule()
            recover()
            val workId = queued?.workId
            runCatching {
                if (workId == null) AndroidTransferIntents.read(context, ApplicationTransferKind.UPDATE, "apk")
                else AndroidTransferIntents.readQueuedUpdate(context, workId)
            }.onFailure { if (workId != null && it is IOException) publishQueueFailure(workId, storageError = true) }
                .getOrNull()?.takeIf { it.resumable }?.let { enqueueUpdate(it) }
            if (PanelRuntimeId.entries.any { id -> runCatching {
                    AndroidTransferIntents.read(context, ApplicationTransferKind.RUNTIME, id.name)?.resumable == true
                }.getOrDefault(false) }) PanelRuntimeStore.get(context)
            // A cold start can discover a new publication without scheduling extra wakeups.
            val lastCheck = preferences.getLong("last_check", 0)
            val installedChanged = automatic && runCatching {
                versionCode(installed()) != preferences.getLong("last_check_version", -1L)
            }.getOrDefault(false)
            if (automatic && (installedChanged || updateCheckDue(lastCheck))) {
                check(manual = false)
            } else retryDeferredReminder()
        }
    }

    actual fun onForeground() {
        if (!started.get() || !automatic) return
        // Some devices drop pending jobs when background activity is restricted. Repair
        // the existing ID, leaving the independent network cooldown intact.
        scope.launch {
            schedule()
            if (foregroundCheck.due(_state.value)) check(manual = false) else retryDeferredReminder()
        }
    }

    actual fun setAutomatic(enabled: Boolean) {
        preferences.edit().putBoolean("automatic", enabled).apply()
        scope.launch {
            schedule()
            if (!enabled) clearUpdateReminder(onlyIfDisabled = true)
        }
        if (enabled) check(manual = false)
    }

    internal actual fun checkDelayMillis(forDownload: Boolean): Long =
        if (forDownload) 0L else foregroundCheck.remainingMillis()

    actual fun check(manual: Boolean, onComplete: (() -> Unit)?) {
        startCheck(manual, onComplete)
    }

    internal fun startScheduledCheck(onComplete: () -> Unit): String? = startCheck(false, onComplete)

    internal fun stopScheduledCheck(token: String) {
        synchronized(checkLock) {
            if (checkToken != token) return
            checkToken = null
            checkJob?.cancel()
            connection?.disconnect()
        }
    }

    private fun startCheck(manual: Boolean, onComplete: (() -> Unit)?): String? {
        if ((!manual && !automatic) || foregroundCheck.remainingMillis() > 0L) {
            complete(onComplete)
            return null
        }
        if (!operation.compareAndSet(false, true)) {
            complete(onComplete)
            return null
        }
        val beforeCheck = _state.value
        // A WorkManager transfer can own the visible download before its worker
        // acquires operation. Do not let a periodic check overwrite its controls.
        if (beforeCheck.busy) {
            operation.set(false)
            complete(onComplete)
            return null
        }
        foregroundCheck.attempted()
        val token = UUID.randomUUID().toString()
        synchronized(checkLock) { checkToken = token }
        _state.value = beforeCheck.copy(phase = UpdatePhase.CHECKING, message = "正在检查新版本…")
        scope.launch {
            try {
                val owner = currentCoroutineContext()
                synchronized(checkLock) {
                    if (checkToken != token) throw CancellationException("检查已停止")
                    checkJob = owner[Job]
                }
                val existingInstall = pendingInstallRequest()
                if (existingInstall != null && beforeCheck.release?.versionCode == existingInstall.versionCode &&
                    beforeCheck.phase == UpdatePhase.READY) {
                    _state.value = beforeCheck.copy(message = "请先处理当前系统安装请求，再检查下一版本")
                    return@launch
                }
                owner.ensureActive()
                val route = DownloadRoutingStore.get(context).snapshot(DownloadCategory.UPDATES)
                val bytes = readBytes(MANIFEST_URL, MAX_MANIFEST_BYTES, route)
                owner.ensureActive()
                val manifest = readVerifiedManifest(bytes)
                foregroundCheck.succeeded()
                val release = manifest.release
                val current = installed()
                val now = System.currentTimeMillis()
                val known = beforeCheck.release
                if (known != null && known.versionCode > versionCode(current) && known.versionCode > release.versionCode) {
                    // A lagging latest redirect must not erase a newer verified release or its receipt.
                    _state.value = beforeCheck.copy(message = "发布页暂未同步，已保留 ${known.versionName} 的更新")
                    return@launch
                }
                if (release.versionCode <= versionCode(current)) {
                    metadata.delete()
                    clearUpdateReminder()
                    val published = "公开版本 v${release.versionName}"
                    val status = if (release.versionCode == versionCode(current)) "已是最新版本" else "当前版本较新"
                    _state.value = UpdateState(UpdatePhase.CURRENT,
                        message = installationMessage(versionCode(current), "$status · $published"), lastChecked = now)
                } else {
                    if (release.minSdk > Build.VERSION.SDK_INT) throw UpdateFileFailure("新版本需要 Android API ${release.minSdk} 或更新系统")
                    val ready = readyFile(release)
                    val pending = existingInstall?.takeIf { it.versionCode == release.versionCode }
                    val cached = pending == null && ready.isFile && runCatching { validateApk(ready, release) }.isSuccess
                    val sameOffer = known != null && known.versionCode == release.versionCode && known.sha256 == release.sha256
                    val stopped = if (sameOffer && !cached && pending == null) {
                        AndroidTransferIntents.read(context, ApplicationTransferKind.UPDATE, "apk")?.takeIf {
                            it.matches(release) && (it.status == ApplicationTransferStatus.PAUSED ||
                                it.status == ApplicationTransferStatus.FAILED)
                        }
                    } else null
                    val delta = if (cached || pending != null || stopped != null) null else installedBase(manifest, current)?.first
                    owner.ensureActive()
                    val output = metadata.startWrite()
                    try {
                        output.write(bytes)
                        metadata.finishWrite(output)
                    } catch (failure: Exception) {
                        metadata.failWrite(output)
                        throw failure
                    }
                    _state.value = if (stopped != null) {
                        // A successful recheck of the same APK should not erase why the task stopped.
                        beforeCheck.copy(phase = UpdatePhase.AVAILABLE, release = release, lastChecked = now,
                            interruption = stopped.status.interruption, message = stopped.message.ifBlank { beforeCheck.message })
                    } else UpdateState(
                        phase = if (cached || pending != null) UpdatePhase.READY else UpdatePhase.AVAILABLE,
                        release = release,
                        downloaded = if (cached) release.bytes else 0,
                        total = delta?.bytes ?: release.bytes,
                        message = when {
                            pending != null -> installationMessage(release.versionCode, "还有一个系统安装请求，可继续处理")
                            cached -> installationMessage(release.versionCode, "新版本已下载，可继续安装")
                            delta != null -> "发现新版本 ${release.versionName} · 增量更新"
                            else -> "发现新版本 ${release.versionName}"
                        },
                        lastChecked = now,
                    )
                    if (cached) runCatching { notifyReady(release) }
                    else if (!manual && automatic && stopped == null && pending == null)
                        runCatching { notifyAvailable(release) }
                }
                preferences.edit().putLong("last_check", now)
                    .putLong("last_check_version", versionCode(current)).apply()
            } catch (failure: Exception) {
                if (!currentCoroutineContext().isActive || failure is CancellationException) {
                    _state.value = beforeCheck
                    return@launch
                }
                _state.value = beforeCheck.copy(
                    phase = when {
                        beforeCheck.phase == UpdatePhase.READY -> UpdatePhase.READY
                        beforeCheck.release != null -> UpdatePhase.AVAILABLE
                        else -> UpdatePhase.ERROR
                    },
                    message = updateFailureMessage(failure, "检查失败，请稍后重试"),
                )
            } finally {
                val deliver = synchronized(checkLock) {
                    val owned = checkToken == token
                    checkToken = null
                    checkJob = null
                    connection = null
                    owned
                }
                operation.set(false)
                if (deliver && currentCoroutineContext().isActive) complete(onComplete)
            }
        }
        return token
    }

    actual fun download() {
        val before = _state.value
        val release = before.release ?: return
        if (before.phase != UpdatePhase.AVAILABLE || !operation.compareAndSet(false, true)) return
        if (_state.value !== before) {
            operation.set(false)
            return
        }
        scope.launch {
            val task = try {
                val previous = AndroidTransferIntents.read(context, ApplicationTransferKind.UPDATE, "apk")
                val matching = previous?.takeIf { it.matches(release) }
                val accepted = if (matching?.resumable == true && before.interruption == null) matching else {
                    val envelope = envelopeFor(release)
                    if (previous?.resumable == true) AndroidTransferIntents.pause(context, previous)
                    AndroidTransferIntents.create(context, ApplicationTransferKind.UPDATE, "apk",
                        // A manual retry is a new request. Automatic retries still
                        // use the original receipt's exact route and relay grant.
                        DownloadRoutingStore.get(context).snapshot(DownloadCategory.UPDATES),
                        JSONObject().put("envelope", Base64.encodeToString(envelope, Base64.NO_WRAP))
                            .put("sha256", release.sha256).put("versionCode", release.versionCode))
                }
                queued = QueuedApk(accepted)
                _state.value = before.copy(phase = UpdatePhase.DOWNLOADING, interruption = null, message = "等待网络或系统调度")
                clearUpdateReminder(downloading = release)
                accepted
            } catch (failure: Exception) {
                _state.value = before.copy(interruption = UpdateInterruption.FAILED, message = updateFailureMessage(failure, "后台下载未能排队，请重试"))
                return@launch
            } finally {
                operation.set(false)
            }
            enqueueUpdate(task)
        }
    }

    private fun ApplicationTransferIntent.matches(release: AppRelease) =
        payload.optString("sha256") == release.sha256 && payload.optLong("versionCode") == release.versionCode

    internal fun publishQueueFailure(workId: String, storageError: Boolean, retry: Boolean = false) {
        val owner = queued?.takeIf { it.workId == workId } ?: return
        _state.update { state ->
            val release = state.release
            if (queued !== owner || scheduledWork != null || state.phase != UpdatePhase.DOWNLOADING ||
                release == null || release.versionCode != owner.versionCode || release.sha256 != owner.sha256) state
            else if (retry) state.copy(message = "暂时无法读取下载记录，等待系统重试")
            else state.copy(phase = UpdatePhase.AVAILABLE, interruption = UpdateInterruption.FAILED,
                message = if (storageError) "无法读取下载记录，请检查本机存储后重试" else "下载任务记录已失效，请重新下载")
        }
    }

    private fun enqueueUpdate(task: ApplicationTransferIntent) {
        var workId = task.workId
        try {
            val scheduled = AndroidTransferIntents.schedule(context, task) { next ->
                workId = next.workId
                if (queued?.workId == task.workId && queuedRequest == next.requestId) queued = QueuedApk(next)
            }
            if (scheduled == null) {
                AndroidTransferIntents.readQueuedUpdate(context, task.workId) ?: return
                AndroidTransferIntents.withCurrent(context, task) { owned ->
                    if (owned.status == ApplicationTransferStatus.PAUSED || owned.status == ApplicationTransferStatus.FAILED)
                        publishStopped(owned)
                }
            }
        } catch (_: Exception) {
            // Enqueue may have timed out after WorkManager accepted a new execution ID.
            // Retire only the unclaimed request. A late worker then fails its durable claim.
            if (queuedRequest != task.requestId || queued?.workId != workId || scheduledWork != null) return
            val failed = try {
                val owned = AndroidTransferIntents.readQueuedUpdate(context, workId)
                    ?.takeIf { it.workId == workId && it.requestId == task.requestId } ?: return
                AndroidTransferIntents.update(context, owned) {
                    if (it.resumable && scheduledWork == null)
                        it.copy(status = ApplicationTransferStatus.FAILED, message = "后台下载未能排队，点下载重试")
                    else it
                }
            } catch (_: Exception) {
                _state.update { state ->
                    if (queuedRequest == task.requestId && queued?.workId == workId && state.phase == UpdatePhase.DOWNLOADING &&
                        state.release?.let { task.matches(it) } == true && scheduledWork == null)
                        state.copy(message = "尚未确认后台下载状态，可暂停后重试") else state
                }
                return
            }
            if (failed?.status == ApplicationTransferStatus.FAILED) publishStopped(failed)
        }
    }

    internal fun publishPaused(task: ApplicationTransferIntent) {
        if (task.status == ApplicationTransferStatus.PAUSED) publishStopped(task)
    }

    private fun publishStopped(task: ApplicationTransferIntent) {
        _state.update { state ->
            if (queuedRequest == task.requestId && state.release?.let { task.matches(it) } == true &&
                (state.phase == UpdatePhase.DOWNLOADING || state.phase == UpdatePhase.VERIFYING)) {
                state.copy(phase = UpdatePhase.AVAILABLE, interruption = task.status.interruption, message = task.message)
            } else state
        }
    }

    internal suspend fun runScheduledDownload(task: ApplicationTransferIntent, attempt: Int): ApplicationTransferResult = withContext(Dispatchers.IO) {
        val current = try {
            AndroidTransferIntents.read(context, task.kind, task.owner)
        } catch (_: IOException) {
            val retry = attempt < 2
            publishQueueFailure(task.workId, storageError = true, retry = retry)
            return@withContext if (retry) ApplicationTransferResult.RETRY else ApplicationTransferResult.FAILED
        }
        if (current?.workId != task.workId || !current.resumable) return@withContext ApplicationTransferResult.OBSOLETE
        if (!operation.compareAndSet(false, true)) return@withContext ApplicationTransferResult.RETRY
        cancelled.set(false)
        scheduledWork = task.workId
        var partial: File? = null
        try {
            if (AndroidTransferIntents.claim(context, task) == null) return@withContext ApplicationTransferResult.OBSOLETE
            queued = QueuedApk(task)
            requireNotCancelled()
            val route = task.route
            val manifest = task.verifiedManifest()
            val release = manifest.release
            val currentPackage = installed()
            val installedVersion = versionCode(currentPackage)
            if (release.versionCode <= installedVersion) {
                // WorkManager can reopen a previously accepted request after the
                // package was upgraded by Android. It is no longer downloadable.
                runCatching { AndroidTransferIntents.update(context, task) {
                    if (it.resumable) it.copy(status = ApplicationTransferStatus.COMPLETED, message = "") else it
                } }
                _state.update { visible ->
                    if ((visible.release?.versionCode ?: 0L) > installedVersion) visible
                    else UpdateState(UpdatePhase.CURRENT, message = "已安装 ${currentPackage.versionName}，旧下载任务已结束",
                        lastChecked = visible.lastChecked)
                }
                return@withContext ApplicationTransferResult.OBSOLETE
            }
            _state.value = UpdateState(UpdatePhase.DOWNLOADING, release, total = release.bytes,
                message = "正在后台下载安装包…", lastChecked = _state.value.lastChecked)
            if (!root.isDirectory && !root.mkdirs()) throw UpdateFileFailure("无法创建更新目录")
            val target = readyFile(release)
            if (target.isFile && runCatching { validateApk(target, release) }.isSuccess) {
                _state.value = _state.value.copy(phase = UpdatePhase.READY, downloaded = release.bytes, total = release.bytes, message = "新版本已下载，可继续安装")
                return@withContext ApplicationTransferResult.COMPLETED
            }
            val incoming = File(root, release.sha256 + ".part")
            val validator = File(root, release.sha256 + ".validator")
            partial = incoming
            // A previously verified APK may still be held by the package installer
            // through a FileProvider URI from an older installed build. Do not sweep
            // other versions here: the OS may open the granted file after handoff.
            // Finished APKs are discarded on confirmed upgrade recovery; the cache
            // directory also remains reclaimable under system storage pressure.
            if (incoming.length() > release.bytes) incoming.delete()
            if (incoming.length() == release.bytes) {
                if (runCatching { validateApk(incoming, release) }.isSuccess) {
                    if (target.exists() && !target.delete()) throw UpdateFileFailure("无法替换旧安装包")
                    if (!incoming.renameTo(target)) throw UpdateFileFailure("无法保存安装包")
                    _state.value = _state.value.copy(phase = UpdatePhase.READY, downloaded = release.bytes, total = release.bytes, message = "新版本已下载，可继续安装")
                    return@withContext ApplicationTransferResult.COMPLETED
                }
                incoming.delete()
            }
            val base = installedBase(manifest, currentPackage)
            if (base != null && incoming.length() == 0L) {
                val (delta, installedApk) = base
                val patch = File(root, delta.sha256 + ".delta.part")
                val patchValidator = File(root, delta.sha256 + ".delta.validator")
                val reconstructed = File(root, release.sha256 + ".reconstructed.apk")
                partial = patch
                try {
                    val remaining = delta.bytes - patch.length().coerceIn(0, delta.bytes)
                    if (root.usableSpace < release.bytes + remaining + 16L * 1024 * 1024) throw UpdateFileFailure("存储空间不足")
                    _state.value = _state.value.copy(total = delta.bytes, downloaded = delta.bytes - remaining,
                        message = "正在后台下载增量更新…")
                    downloadUpdateAsset(delta.url, delta.sha256, delta.bytes, patch, patchValidator, route)
                    requireNotCancelled()
                    require(sha256(patch) == delta.sha256) { "增量更新摘要不一致" }
                    _state.value = _state.value.copy(phase = UpdatePhase.VERIFYING, message = "正在合成并校验安装包…")
                    try {
                        reconstructApk(installedApk, patch, reconstructed, release.bytes, ::requireNotCancelled)
                    } catch (_: java.io.EOFException) {
                        throw UnusableApkBytes("增量安装数据不完整")
                    } catch (_: java.util.zip.ZipException) {
                        throw UnusableApkBytes("增量安装数据损坏")
                    }
                    validateApk(reconstructed, release)
                    requireNotCancelled()
                    if (target.exists() && !target.delete()) throw UpdateFileFailure("无法替换旧安装包")
                    if (!reconstructed.renameTo(target)) throw UpdateFileFailure("无法保存安装包")
                    patch.delete()
                    patchValidator.delete()
                    _state.value = _state.value.copy(phase = UpdatePhase.READY, downloaded = delta.bytes,
                        total = delta.bytes, message = "增量更新已就绪，安装后保留书架和阅读进度")
                    return@withContext ApplicationTransferResult.COMPLETED
                } catch (failure: CancellationException) {
                    throw failure
                } catch (failure: Exception) {
                    requireNotCancelled()
                    // A disconnected network or service limit also affects the larger APK.
                    // Keep its smaller partial patch and validator for the same request.
                    if (failure.isInterruptedTransfer() || failure is SSLException || failure is DownloadRouteException) throw failure
                    patch.delete()
                    patchValidator.delete()
                    // Remember this exact unusable patch even when the full download
                    // fails before its first byte. Another signed delta is independent.
                    if (failure is IllegalArgumentException || failure is UnusableApkBytes ||
                        failure is UpdateHttpError && failure.status in setOf(404, 410))
                        preferences.edit().putString("rejected_delta", delta.sha256).apply()
                    _state.value = _state.value.copy(phase = UpdatePhase.DOWNLOADING, downloaded = 0,
                        total = release.bytes, message = "增量更新不可用，正在下载安装包…")
                } finally {
                    reconstructed.delete()
                    connection?.disconnect()
                    connection = null
                }
            }
            partial = incoming
            downloadUpdateAsset(release.url, release.sha256, release.bytes, incoming, validator, route)
            requireNotCancelled()
            _state.value = _state.value.copy(phase = UpdatePhase.VERIFYING, message = "正在核对安装包…")
            try { validateApk(incoming, release) } catch (invalid: Exception) { incoming.delete(); throw invalid }
            requireNotCancelled()
            if (target.exists() && !target.delete()) throw UpdateFileFailure("无法替换旧安装包")
            if (!incoming.renameTo(target)) throw UpdateFileFailure("无法保存安装包")
            validator.delete()
            _state.value = _state.value.copy(phase = UpdatePhase.READY, downloaded = release.bytes, total = release.bytes, message = "已准备好，安装后保留书架和阅读进度")
            ApplicationTransferResult.COMPLETED
        } catch (failure: Exception) {
            // The same OS request owns retries. Never schedule a second request or
            // turn a durable user pause into a retry during a disconnect race.
            val stopped = cancelled.get() || failure is CancellationException || !currentCoroutineContext().isActive
            val retry = stopped || attempt < 3 && failure.canRetryTransfer()
            val reason = when {
                stopped -> "等待系统恢复后台下载"
                retry -> "连接中断，等待自动重试（${attempt + 1}/3）"
                else -> updateFailureMessage(failure, "下载失败，请重试")
            }
            val saved = try {
                AndroidTransferIntents.update(context, task) {
                    if (!it.resumable) it else it.copy(status = if (retry) ApplicationTransferStatus.WAITING_SYSTEM
                        else ApplicationTransferStatus.FAILED, message = reason)
                }
            } catch (_: Exception) {
                _state.value = _state.value.copy(phase = UpdatePhase.AVAILABLE, interruption = UpdateInterruption.FAILED,
                    message = "下载状态未能保存，请检查存储空间后重试")
                if (failure is CancellationException) throw failure
                return@withContext ApplicationTransferResult.FAILED
            }
            if (saved != null) AndroidTransferIntents.withCurrent(context, saved) { owned ->
                _state.update { visible ->
                    if (queuedRequest != owned.requestId || visible.release?.let { owned.matches(it) } != true) visible
                    else visible.copy(
                        phase = if (owned.resumable) UpdatePhase.DOWNLOADING else UpdatePhase.AVAILABLE,
                        interruption = owned.status.interruption, downloaded = partial?.length() ?: 0L,
                        message = owned.message,
                    )
                }
            }
            if (failure is CancellationException) throw failure
            when {
                saved == null || saved.status == ApplicationTransferStatus.PAUSED -> ApplicationTransferResult.OBSOLETE
                saved.resumable -> ApplicationTransferResult.RETRY
                else -> ApplicationTransferResult.FAILED
            }
        } finally {
            try {
                val ready = _state.value.takeIf { it.phase == UpdatePhase.READY }?.release
                if (ready != null && task.matches(ready)) {
                    val completed = try {
                        AndroidTransferIntents.update(context, task) {
                            if (it.resumable) it.copy(status = ApplicationTransferStatus.COMPLETED, message = "") else it
                        }
                    } catch (_: Exception) {
                        // A failure recording completion does not invalidate a verified APK.
                        _state.update { if (it.phase == UpdatePhase.READY && it.release == ready)
                            it.copy(message = "更新已就绪，但下载状态未保存。可直接安装或重启后重新核对。") else it }
                        null
                    }
                    if (completed?.status == ApplicationTransferStatus.COMPLETED) runCatching { notifyReady(ready) }
                }
            } finally {
                connection = null
                scheduledWork = null
                operation.set(false)
            }
        }
    }

    private fun downloadUpdateAsset(
        url: String, sha256: String, size: Long, incoming: File, validator: File, route: DownloadRouteSnapshot,
    ) {
        if (incoming.length() > size) incoming.delete()
        if (incoming.isFile && incoming.length() == size) return
        val saved = runCatching { JSONObject(validator.readText()) }.getOrNull()
        val tag = saved?.optString("etag")?.takeIf { it.startsWith('"') && it.endsWith('"') && !it.startsWith("W/") }
        val resumeMatches = tag != null && saved != null && saved.optString("sha256") == sha256 &&
            saved.optString("url") == url
        if (incoming.length() > 0L && !resumeMatches) { incoming.delete(); validator.delete() }
        val offset = incoming.length()
        if (root.usableSpace < size - offset + 16L * 1024 * 1024) throw UpdateFileFailure("存储空间不足，请清理后重试")
        requireNotCancelled()
        val active = try { open(url, offset, route, tag) }
        catch (failure: UpdateHttpError) {
            if (offset > 0L && failure.status == 416) {
                // Make at most one clean request if a server no longer accepts
                // the saved range. No partial data can be appended to a new body.
                if (!incoming.delete()) throw UpdateFileFailure("无法清理旧下载，请检查存储空间")
                validator.delete()
                return downloadUpdateAsset(url, sha256, size, incoming, validator, route)
            }
            throw failure
        }
        connection = active
        val deadline = System.nanoTime() + 20L * 60 * 1_000_000_000
        try {
            val start = if (active.responseCode == 206) {
                val range = Regex("bytes (\\d+)-(\\d+)/(\\d+)").matchEntire(active.getHeaderField("Content-Range").orEmpty())
                    ?: run { validator.delete(); throw UpdateFileFailure("更新服务返回了无效的续传信息") }
                val end = range.groupValues[2].toLongOrNull()
                if (range.groupValues[1].toLongOrNull() != offset || end == null || end != size - 1 ||
                    range.groupValues[3].toLongOrNull() != size || offset > 0L &&
                    active.getHeaderField("ETag")?.let { it != tag } == true) {
                    validator.delete()
                    throw UpdateFileFailure("更新服务返回了不匹配的续传信息")
                }
                offset
            } else 0L
            // Keep the existing part and validator until we know this reply can replace them.
            val advertised = active.getHeaderField("Content-Length")
            if (advertised != null && advertised.trim().toLongOrNull() != size - start)
                throw UpdateFileFailure("安装包大小与发布信息不一致")
            if (start == 0L && offset > 0L && !incoming.delete()) throw UpdateFileFailure("无法替换旧下载，请检查存储空间")
            val currentTag = active.getHeaderField("ETag")?.takeIf { it.startsWith('"') && it.endsWith('"') && !it.startsWith("W/") }
                ?: tag?.takeIf { start > 0L }
            if (currentTag != null) {
                val atomic = AtomicFile(validator)
                val savedOutput = atomic.startWrite()
                try {
                    savedOutput.write(JSONObject().put("etag", currentTag).put("sha256", sha256)
                        .put("url", url).toString().toByteArray())
                    atomic.finishWrite(savedOutput)
                } catch (failure: Exception) { atomic.failWrite(savedOutput); throw failure }
            } else validator.delete()
            active.inputStream.use { input ->
                FileOutputStream(incoming, start > 0).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var received = start
                    var lastEmission = 0L
                    while (true) {
                        requireNotCancelled()
                        if (System.nanoTime() > deadline) throw SocketTimeoutException("下载超时，请重试")
                        val count = input.read(buffer)
                        if (count < 0) break
                        received += count
                        if (received > size) throw UpdateFileFailure("下载内容超出声明大小")
                        output.write(buffer, 0, count)
                        val now = System.currentTimeMillis()
                        if (now - lastEmission >= 200 || received == size) {
                            _state.value = _state.value.copy(downloaded = received, total = size)
                            lastEmission = now
                        }
                    }
                    if (received != size) throw java.io.EOFException("下载未完成，请重试")
                }
            }
        } finally {
            active.disconnect()
            connection = null
        }
    }

    internal suspend fun publishScheduledWait(task: ApplicationTransferIntent, reason: String, terminal: Boolean) = withContext(Dispatchers.IO) {
        if (!operation.compareAndSet(false, true)) return@withContext
        try {
            val release = task.verifiedManifest().release
            AndroidTransferIntents.withCurrent(context, task) { owned ->
                if (owned.resumable || terminal && owned.status == ApplicationTransferStatus.FAILED && owned.message == reason) {
                    queued = QueuedApk(owned)
                    _state.value = UpdateState(if (terminal) UpdatePhase.AVAILABLE else UpdatePhase.DOWNLOADING,
                        release, total = release.bytes, message = reason, lastChecked = _state.value.lastChecked,
                        interruption = if (terminal) UpdateInterruption.FAILED else null)
                }
            }
        } catch (_: Exception) {
            AndroidTransferIntents.withCurrent(context, task) { owned ->
                if (owned.resumable || terminal && owned.status == ApplicationTransferStatus.FAILED && owned.message == reason)
                    _state.value = _state.value.copy(phase = UpdatePhase.ERROR, message = "后台传输状态未能恢复，请重新检查更新")
            }
        } finally { operation.set(false) }
    }

    internal fun stopScheduledDownload(workId: String) {
        if (scheduledWork == workId) { cancelled.set(true); connection?.disconnect() }
    }

    actual fun cancelDownload() {
        val state = _state.value
        if (state.phase != UpdatePhase.DOWNLOADING && state.phase != UpdatePhase.VERIFYING) return
        val expected = queuedRequest ?: return
        scope.launch {
            try {
                AndroidTransferIntents.pauseUpdate(context, expected)
                if (queuedRequest == expected && AndroidTransferIntents.read(context, ApplicationTransferKind.UPDATE, "apk") == null) {
                    val running = scheduledWork
                    if (running != null && queuedRequest == expected) stopScheduledDownload(running)
                    _state.update { visible ->
                        if (queuedRequest == expected && visible.release == state.release &&
                            visible.phase in setOf(UpdatePhase.DOWNLOADING, UpdatePhase.VERIFYING))
                            visible.copy(phase = UpdatePhase.AVAILABLE, interruption = UpdateInterruption.FAILED,
                                message = "下载任务记录已失效，请重新下载")
                        else visible
                    }
                }
            } catch (_: Exception) {
                _state.update { current ->
                    if (queuedRequest == expected && current.release == state.release &&
                        current.phase == UpdatePhase.DOWNLOADING)
                        current.copy(phase = UpdatePhase.AVAILABLE, interruption = UpdateInterruption.FAILED,
                            message = "暂停记录未能保存，请重新检查更新")
                    else current
                }
            }
        }
    }

    actual fun install(context: Context) {
        val activity = generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }
            .filterIsInstance<Activity>().firstOrNull()
        if (activity == null) {
            _state.value = _state.value.copy(message = "请在应用窗口中继续安装")
            return
        }
        val expected = _state.value.release ?: return
        if (_state.value.phase != UpdatePhase.READY || !operation.compareAndSet(false, true)) return
        scope.launch {
            try {
                installRelease(activity, expected)
            } catch (failure: Exception) {
                _state.update { state ->
                    if (state.phase == UpdatePhase.READY && state.release == expected)
                        state.copy(message = updateFailureMessage(failure, "无法打开安装程序，请重试")) else state
                }
            } finally {
                operation.set(false)
            }
        }
    }

    private suspend fun installRelease(activity: Activity, expected: AppRelease) {
        try {
            clearUpdateReminder()
            val previous = pendingInstallRequest()
            if (previous != null && previous.versionCode != expected.versionCode) {
                withContext(Dispatchers.Main) {
                    showInstallRequest(activity, previous.id, previous.token, recoverOnly = true)
                }
                return
            }
            val release = verifyManifest(envelopeFor(expected))
            val current = installed()
            if (versionCode(current) >= release.versionCode) {
                replaceInstallReadyState(expected, current)
                return
            }
            if (previous?.sha256 != null && previous.sha256 != release.sha256) {
                withContext(Dispatchers.Main) {
                    showInstallRequest(activity, previous.id, previous.token, recoverOnly = true, cancelOnly = true)
                }
                return
            }
            val staged = previous?.takeIf { it.sha256 == release.sha256 }
            val apk = readyFile(release)
            if (staged == null) validateApk(apk, release)
            withContext(Dispatchers.Main) {
                if (activity.isFinishing || activity.isDestroyed) return@withContext
                if (!context.packageManager.canRequestPackageInstalls()) {
                    _state.value = _state.value.copy(message = "请允许 $APP_DISPLAY_NAME 安装应用，返回后再次点击安装")
                    activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
                } else {
                    // Session owns its copy; cache cleanup cannot revoke the installer's APK.
                    val sessionId = staged?.id ?: withContext(Dispatchers.IO) { prepareInstallSession(apk, release) }
                    if (activity.isFinishing || activity.isDestroyed) {
                        _state.value = _state.value.copy(message = "安装包已准备好，请返回应用后继续安装")
                        return@withContext
                    }
                    val token = staged?.token ?: preferences.getString("install_token", "").orEmpty()
                    if (showInstallRequest(activity, sessionId, token) && previous == null) {
                        _state.update { state ->
                            if (state.phase == UpdatePhase.READY && state.release == expected)
                                state.copy(message = "等待系统安装确认；安装结果将在此保留") else state
                        }
                    }
                }
            }
        } catch (unusable: UnusableApkBytes) {
            val previous = pendingInstallRequest()?.takeIf { it.versionCode == expected.versionCode }
            if (previous != null) {
                // A sealed session can only continue its original system confirmation.
                // An unverified legacy copy must not be committed from this entry.
                withContext(Dispatchers.Main) {
                    showInstallRequest(activity, previous.id, previous.token,
                        recoverOnly = true, cancelOnly = !previous.sealed)
                }
            } else replaceInstallReadyState(expected, installed(), unusable.message)
        }
    }

    private data class OwnedInstallRequest(
        val id: Int, val token: String, val versionCode: Long, val sha256: String?, val sealed: Boolean,
    )

    private fun pendingInstallRequest(): OwnedInstallRequest? {
        val request = synchronized(installLock) {
            val id = preferences.getInt("install_session", -1)
            val token = preferences.getString("install_token", "").orEmpty()
            val code = preferences.getLong("install_version", -1)
            if (!ownsInstallSession(id, token) || code <= 0 || preferences.getInt("install_status", -1) >= 0) return null
            OwnedInstallRequest(id, token, code, preferences.getString("install_sha256", null), sealed = false)
        }
        val session = context.packageManager.packageInstaller.getSessionInfo(request.id) ?: return null
        if (session.installerPackageName != context.packageName || session.appPackageName != context.packageName) return null
        return synchronized(installLock) {
            request.copy(sealed = session.isSealed).takeIf {
                ownsInstallSession(it.id, it.token) && preferences.getInt("install_status", -1) < 0
            }
        }
    }

    private fun showInstallRequest(activity: Activity, id: Int, token: String,
        recoverOnly: Boolean = false, cancelOnly: Boolean = false): Boolean {
        if (activity.isFinishing || activity.isDestroyed || installRequestTerminal(id, token)) return false
        activity.startActivity(Intent(activity, UpdateInstallActivity::class.java)
            .putExtra("session_id", id).putExtra("install_token", token)
            .putExtra("recover_only", recoverOnly).putExtra("cancel_only", cancelOnly))
        return true
    }

    private fun replaceInstallReadyState(expected: AppRelease, current: PackageInfo, unusable: String? = null) {
        _state.update { state ->
            if (state.phase != UpdatePhase.READY || state.release != expected) state
            else if (versionCode(current) >= expected.versionCode)
                UpdateState(UpdatePhase.CURRENT, message = "当前已安装 ${current.versionName}", lastChecked = state.lastChecked)
            else if (unusable != null) state.copy(phase = UpdatePhase.AVAILABLE, downloaded = 0,
                interruption = UpdateInterruption.FAILED,
                total = expected.bytes, message = unusable)
            else state
        }
    }

    private fun prepareInstallSession(apk: File, release: AppRelease): Int {
        val installer = context.packageManager.packageInstaller
        val previousIdentity = synchronized(installLock) {
            preferences.getInt("install_session", -1) to preferences.getString("install_token", "").orEmpty()
        }
        val previous = previousIdentity.first
        if (previous >= 0 && installer.getSessionInfo(previous) != null) {
            require(preferences.getLong("install_version", -1) == release.versionCode) {
                "另一个版本仍在系统安装器中，请先完成或取消它"
            }
            require(!installRequestTerminal(previous, previousIdentity.second)) {
                "系统正在处理上次安装请求的结果，请稍后重试"
            }
            return previous
        }
        if (previous >= 0) clearInstallConfirmation(previous, previousIdentity.second)
        // Session allocation may make Android reclaim our cache. Pin the source file
        // before that allocation and verify the exact bytes flowing to the session.
        return openUpdateApk(apk).use { input -> stageInstallSession(installer, input, release, previousIdentity) }
    }

    private fun stageInstallSession(installer: PackageInstaller, input: InputStream, release: AppRelease,
        previousIdentity: Pair<Int, String>): Int {
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(release.bytes)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, release.bytes).use { output ->
                    val digest = MessageDigest.getInstance("SHA-256")
                    val copied = DigestInputStream(input, digest).copyTo(output)
                    if (copied != release.bytes || digest.digest().hex() != release.sha256)
                        throw UnusableApkBytes("安装包复制时校验不一致，请重新下载")
                    session.fsync(output)
                }
            }
            synchronized(installLock) {
                kotlin.check(preferences.getInt("install_session", -1) == previousIdentity.first &&
                    preferences.getString("install_token", "").orEmpty() == previousIdentity.second) {
                    "安装请求已变化，请返回软件更新重试"
                }
                kotlin.check(preferences.edit().putInt("install_session", id)
                    .putString("install_token", UUID.randomUUID().toString())
                    .putLong("install_version", release.versionCode).remove("install_status")
                    .putString("install_sha256", release.sha256)
                    .putString("install_result", "等待系统安装确认")
                    .putLong("install_result_version", release.versionCode).commit()) { "无法保存安装会话，请重试" }
                installationNotice = null
            }
            return id
        } catch (failure: Exception) {
            runCatching { installer.abandonSession(id) }
            throw failure
        }
    }

    internal fun ownsInstallSession(id: Int, token: String): Boolean = synchronized(installLock) {
        id >= 0 && token.isNotBlank() && preferences.getInt("install_session", -1) == id &&
            preferences.getString("install_token", null) == token
    }

    internal fun installationResult(id: Int, token: String, status: Int, detail: String?): String? = synchronized(installLock) {
        if (!ownsInstallSession(id, token)) return@synchronized null
        installedUpdateMessage(id, token)?.let { return@synchronized it }
        // Terminal receipts are idempotent. Delayed callbacks cannot reverse a completed request.
        if (preferences.getInt("install_status", -1) >= 0) return@synchronized installationDisplayMessage(id, token)
        if (status < 0 && status != PackageInstaller.STATUS_PENDING_USER_ACTION) return@synchronized null
        val code = preferences.getLong("install_version", -1)
        val label = when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> "请在系统界面确认安装"
            PackageInstaller.STATUS_SUCCESS -> "系统已确认安装成功"
            PackageInstaller.STATUS_FAILURE_ABORTED -> "安装已取消或被系统中止；安装包已保留，可重试"
            PackageInstaller.STATUS_FAILURE_STORAGE -> "存储空间不足，安装包已保留；请腾出空间后重试"
            PackageInstaller.STATUS_FAILURE_CONFLICT -> "安装与已有应用冲突，旧应用和数据未删除"
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "系统报告安装包与此设备不兼容"
            PackageInstaller.STATUS_FAILURE_INVALID -> "系统报告安装包无效，请重新下载"
            PackageInstaller.STATUS_FAILURE_BLOCKED -> "安装被系统策略或安全检查阻止"
            else -> "系统安装失败，安装包和原有数据已保留"
        }
        val safeDetail = detail.orEmpty().filter { !it.isISOControl() }.take(500)
        val message = if (status == PackageInstaller.STATUS_PENDING_USER_ACTION || status == PackageInstaller.STATUS_SUCCESS) label
            else "$label（状态 $status）" + safeDetail.takeIf { it.isNotBlank() }?.let { "\n$it" }.orEmpty()
        val editor = preferences.edit().putString("install_result", message).putLong("install_result_version", code)
            .putInt("install_status", status)
        // Keep ownership even if disk persistence fails, so a later receipt/retry can recover.
        val saved = editor.commit()
        val visible = if (saved) message else "$message\n安装结果未能保存，关闭应用后可能无法恢复此提示"
        installationNotice = id to visible
        _state.value = if (status == PackageInstaller.STATUS_SUCCESS) UpdateState(UpdatePhase.CURRENT, message = visible,
            lastChecked = _state.value.lastChecked) else _state.value.copy(message = visible)
        installationEvents.value += 1
        return@synchronized visible
    }

    internal fun installationLaunchFailed(id: Int, token: String, detail: String): String? = synchronized(installLock) {
        if (!ownsInstallSession(id, token)) return@synchronized null
        installedUpdateMessage(id, token)?.let { return@synchronized it }
        if (preferences.getInt("install_status", -1) >= 0) return@synchronized installationDisplayMessage(id, token)
        // Never call an uncertain handoff a cancellation or installation failure.
        val message = "未能继续系统安装确认：${detail.take(300)}。安装结果未知，请返回软件更新重试"
        val saved = preferences.edit().putString("install_result", message)
            .putLong("install_result_version", preferences.getLong("install_version", -1)).commit()
        val visible = if (saved) message else "$message\n此提示未能保存；会话身份仍保留，可再次查看"
        installationNotice = id to visible
        _state.value = _state.value.copy(message = visible)
        installationEvents.value += 1
        return@synchronized visible
    }

    internal fun installedUpdateMessage(id: Int, token: String): String? = synchronized(installLock) {
        if (!ownsInstallSession(id, token)) return@synchronized null
        val requested = preferences.getLong("install_version", -1)
        val current = installed()
        if (requested <= 0 || versionCode(current) < requested) return@synchronized null
        clearInstallConfirmation(id, token)
        val message = "当前已安装 ${current.versionName}，无需重新安装"
        installationNotice = id to message
        _state.value = UpdateState(UpdatePhase.CURRENT, message = message, lastChecked = _state.value.lastChecked)
        return@synchronized message
    }

    internal fun installationDisplayMessage(id: Int, token: String): String? = synchronized(installLock) {
        if (!ownsInstallSession(id, token)) return@synchronized null
        installedUpdateMessage(id, token)?.let { return@synchronized it }
        return@synchronized installationNotice?.takeIf { it.first == id }?.second
            ?: preferences.getString("install_result", "等待系统安装结果")
    }

    internal fun installRequestTerminal(id: Int, token: String): Boolean = synchronized(installLock) {
        !ownsInstallSession(id, token) || installedUpdateMessage(id, token) != null ||
            preferences.getInt("install_status", -1) >= 0
    }

    internal fun receiveInstallationStatus(result: Intent): Unit = synchronized(installLock) {
        val id = result.getIntExtra("session_id", -1)
        val token = result.getStringExtra("install_token").orEmpty()
        if (!ownsInstallSession(id, token) || result.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1) != id ||
            !result.hasExtra(PackageInstaller.EXTRA_STATUS)) return@synchronized
        if (installRequestTerminal(id, token)) {
            clearInstallConfirmation(id, token)
            installationEvents.value += 1
            return@synchronized
        }
        val status = result.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status < 0 && status != PackageInstaller.STATUS_PENDING_USER_ACTION) return@synchronized
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val confirmation = if (Build.VERSION.SDK_INT >= 33)
                result.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            else result.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            if (confirmation == null) {
                installationLaunchFailed(id, token, "系统未返回安装确认界面")
                return@synchronized
            }
            // Held by the OS, not persisted as an unsafe parcel. Only a foreground user action
            // or the resumed installer activity can consume this one-shot capability.
            val pending = PendingIntent.getActivity(context, id,
                UpdateInstallActivity.confirmationIntent(context, id, token).putExtra(Intent.EXTRA_INTENT, confirmation),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE)
            heldInstallConfirmation = Triple(id, token, pending)
            runCatching { notifyInstallConfirmation(pending) }
        } else {
            clearInstallConfirmation(id, token)
        }
        installationResult(id, token, status, result.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
    }

    internal fun pendingInstallConfirmation(id: Int, token: String): PendingIntent? = synchronized(installLock) {
        if (installRequestTerminal(id, token)) return@synchronized null
        return@synchronized heldInstallConfirmation?.takeIf { it.first == id && it.second == token }?.third
            ?: PendingIntent.getActivity(context, id, UpdateInstallActivity.confirmationIntent(context, id, token),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE)
    }

    internal fun releaseInstallConfirmation(id: Int, token: String): Unit = synchronized(installLock) {
        if (heldInstallConfirmation?.let { it.first == id && it.second == token } == true) heldInstallConfirmation = null
    }

    private fun clearInstallConfirmation(id: Int, token: String): Unit = synchronized(installLock) {
        if (!ownsInstallSession(id, token)) return@synchronized
        heldInstallConfirmation?.takeIf { it.first == id && it.second == token }?.third?.cancel()
        releaseInstallConfirmation(id, token)
        PendingIntent.getActivity(context, id, UpdateInstallActivity.confirmationIntent(context, id, token),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE)?.cancel()
        context.getSystemService(NotificationManager::class.java)?.cancel(JOB_ID + 1)
    }

    private fun notifyInstallConfirmation(pending: PendingIntent) {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "应用更新", NotificationManager.IMPORTANCE_DEFAULT))
        manager.notify(JOB_ID + 1, Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("继续确认 $APP_DISPLAY_NAME 更新")
            .setContentText("轻触打开系统安装确认；不会自动安装")
            .setContentIntent(pending).setAutoCancel(true).build())
    }

    internal fun cancelInstallRequest(id: Int, token: String): String? {
        synchronized(installLock) {
            if (!ownsInstallSession(id, token)) return null
            installedUpdateMessage(id, token)?.let { return it }
            if (preferences.getInt("install_status", -1) >= 0) return installationDisplayMessage(id, token)
        }
        // This binder operation touches only the captured old session, never a replacement.
        context.packageManager.packageInstaller.abandonSession(id)
        synchronized(installLock) {
            if (!ownsInstallSession(id, token)) return null
            clearInstallConfirmation(id, token)
            return installationResult(id, token, PackageInstaller.STATUS_FAILURE_ABORTED,
                "用户取消此次安装请求，可返回软件更新重新安装")
        }
    }

    private fun installationMessage(code: Long, fallback: String): String = synchronized(installLock) {
        if (preferences.getLong("install_result_version", -1) != code) return@synchronized fallback
        val current = installed()
        // Self-update may kill the process before its callback. PackageManager is authoritative.
        if (versionCode(current) >= code) return@synchronized "当前已安装 ${current.versionName}"
        return@synchronized preferences.getString("install_result", null) ?: fallback
    }


    private suspend fun recover() {
        if (!operation.compareAndSet(false, true)) return
        try {
            installedUpdateMessage(preferences.getInt("install_session", -1),
                preferences.getString("install_token", "").orEmpty())
            val requested = preferences.getLong("install_result_version", -1)
            val currentVersion = versionCode(installed())
            if (requested > 0 && currentVersion >= requested) {
                _state.value = UpdateState(UpdatePhase.CURRENT,
                    message = "已确认当前安装版本 $currentVersion 达到此次更新版本",
                    lastChecked = _state.value.lastChecked)
            }
            val task = AndroidTransferIntents.read(context, ApplicationTransferKind.UPDATE, "apk")
            val acceptedManifest = task?.let { receipt ->
                try {
                    receipt.verifiedManifest()
                } catch (_: Exception) {
                    // Reject this execution while still allowing recovery from
                    // an independent, signed manifest in the metadata store.
                    if (receipt.resumable) AndroidTransferIntents.update(context, receipt) {
                        if (it.resumable) it.copy(status = ApplicationTransferStatus.FAILED,
                            message = "下载记录校验失败，请重新检查更新") else it
                    }
                    null
                }
            }
            val acceptedRelease = acceptedManifest?.release
            if (task != null && acceptedRelease != null && acceptedRelease.versionCode <= currentVersion &&
                task.status != ApplicationTransferStatus.COMPLETED) {
                runCatching { AndroidTransferIntents.update(context, task) { it.copy(status = ApplicationTransferStatus.COMPLETED) } }
            }
            val install = pendingInstallRequest()
            // Preserve an accepted live transfer or OS install session. A paused, failed
            // or completed task must not hide a newer signed check across process restarts.
            val accepted = acceptedRelease?.takeIf { it.versionCode > currentVersion }
            val pinned = accepted != null && (task?.resumable == true || install?.versionCode == accepted.versionCode)
            val discovered = if (!pinned && metadata.baseFile.exists()) try {
                verifyManifest(metadata.readFully()).takeIf { it.minSdk <= Build.VERSION.SDK_INT }
            } catch (failure: Exception) {
                if (accepted == null) throw failure
                null
            } else null
            val release = when {
                discovered != null && (accepted == null || discovered.versionCode > accepted.versionCode) -> discovered
                accepted != null -> accepted
                else -> return
            }
            if (release.versionCode <= currentVersion) {
                _state.value = UpdateState(UpdatePhase.CURRENT, message = installationMessage(currentVersion, "已是最新版本"), lastChecked = _state.value.lastChecked)
                clearUpdateReminder()
                metadata.delete()
                root.listFiles()?.forEach { it.delete() }
                return
            }
            val ready = readyFile(release)
            val pending = install?.takeIf { it.versionCode == release.versionCode }
            val valid = pending == null && ready.isFile && runCatching { validateApk(ready, release) }.isSuccess
            val ownedTask = task?.takeIf { acceptedManifest != null && it.matches(release) }
            if (valid || pending != null) {
                if (ownedTask?.resumable == true) runCatching { AndroidTransferIntents.update(context, ownedTask) {
                    if (it.resumable) it.copy(status = ApplicationTransferStatus.COMPLETED) else it
                } }
                _state.value = _state.value.copy(
                    phase = UpdatePhase.READY, release = release, total = release.bytes,
                    downloaded = if (valid) release.bytes else 0,
                    message = installationMessage(release.versionCode,
                        if (pending != null) "还有一个系统安装请求，可继续处理" else "新版本已下载，可继续安装"),
                )
                if (valid) runCatching { notifyReady(release) }
                return
            }
            // Present the retained byte count only for the exact accepted offer.
            // The worker rechecks the strong ETag before resuming any of these bytes.
            val apkBytes = if (ownedTask == null) 0L else File(root, release.sha256 + ".part").length()
                .takeIf { it in 1L..release.bytes } ?: 0L
            val partialDelta = if (ownedTask == null || apkBytes > 0L) null else acceptedManifest?.deltas?.firstOrNull {
                it.baseVersionCode == currentVersion && it.sha256 != preferences.getString("rejected_delta", null) &&
                    File(root, it.sha256 + ".delta.part").length() in 1L..it.bytes
            }
            val available = _state.value.copy(phase = UpdatePhase.AVAILABLE, release = release,
                total = partialDelta?.bytes ?: release.bytes,
                downloaded = partialDelta?.let { File(root, it.sha256 + ".delta.part").length() } ?: apkBytes,
                message = "发现新版本 ${release.versionName}")
            // A notification can pause this request while manifest and file verification
            // are in progress. Publish a transfer only under the same lock as that pause.
            if (ownedTask != null) {
                var restored = false
                AndroidTransferIntents.withCurrent(context, ownedTask) { owned ->
                    queued = QueuedApk(owned)
                    _state.value = available.copy(
                        phase = if (owned.resumable) UpdatePhase.DOWNLOADING else UpdatePhase.AVAILABLE,
                        interruption = owned.status.interruption,
                        message = owned.message.ifBlank {
                            if (owned.resumable) "等待系统恢复后台下载" else available.message
                        },
                    )
                    restored = true
                }
                if (restored) return
            }
            _state.value = available
        } catch (_: Exception) {
            runCatching { AndroidTransferIntents.read(context, ApplicationTransferKind.UPDATE, "apk")?.let { task ->
                AndroidTransferIntents.update(context, task) { if (it.resumable) it.copy(status = ApplicationTransferStatus.FAILED) else it }
            } }
            _state.value = _state.value.copy(phase = UpdatePhase.ERROR, message = "更新下载记录未能恢复，请重新检查更新")
        } finally {
            operation.set(false)
        }
    }

    private fun envelopeFor(expected: AppRelease): ByteArray {
        val task = AndroidTransferIntents.read(context, ApplicationTransferKind.UPDATE, "apk")
        if (task != null && task.matches(expected)) {
            try {
                val envelope = Base64.decode(task.payload.getString("envelope"), Base64.DEFAULT)
                val stored = verifyManifest(envelope)
                if (task.matches(stored) && stored.minSdk <= Build.VERSION.SDK_INT) return envelope
            } catch (_: Exception) {
                // The signed result of a later check can repair a damaged receipt.
            }
        }
        val bytes = metadata.readFully()
        val release = verifyManifest(bytes)
        requireUpdate(release.sha256 == expected.sha256 && release.versionCode == expected.versionCode &&
            release.minSdk <= Build.VERSION.SDK_INT) {
            "更新任务已变化，请重新检查更新后再安装"
        }
        return bytes
    }

    private data class VerifiedManifest(val release: AppRelease, val deltas: List<ApkDelta>)

    private fun ApplicationTransferIntent.verifiedManifest(): VerifiedManifest {
        val manifest = readVerifiedManifest(Base64.decode(payload.getString("envelope"), Base64.DEFAULT))
        requireUpdate(matches(manifest.release) && manifest.release.minSdk <= Build.VERSION.SDK_INT) {
            "下载记录与更新版本不匹配"
        }
        return manifest
    }

    private fun verifyManifest(envelope: ByteArray): AppRelease = readVerifiedManifest(envelope).release

    private fun installedBase(manifest: VerifiedManifest, current: PackageInfo): Pair<ApkDelta, File>? {
        val version = versionCode(current)
        val rejected = preferences.getString("rejected_delta", null)
        val candidates = manifest.deltas.filter { it.baseVersionCode == version && it.sha256 != rejected }
        if (candidates.isEmpty()) return null
        val source = current.applicationInfo?.sourceDir?.let(::File) ?: return null
        if (source.length() !in 1L..MAX_DELTA_APK_BYTES) return null
        val digest = try { sha256(source) } catch (_: IOException) { return null }
        val delta = candidates.firstOrNull { it.baseSha256 == digest } ?: return null
        return delta to source
    }

    private fun readVerifiedManifest(envelope: ByteArray): VerifiedManifest {
        requireUpdate(envelope.size in 1..MAX_MANIFEST_BYTES) { "更新信息大小无效" }
        val wrapper = JSONObject(envelope.toString(Charsets.UTF_8))
        requireUpdate(wrapper.getString("algorithm") == "SHA256withRSA") { "更新签名格式不支持" }
        val payload = Base64.decode(wrapper.getString("payload"), Base64.DEFAULT)
        val signature = Base64.decode(wrapper.getString("signature"), Base64.DEFAULT)
        requireUpdate(payload.size <= 48 * 1024 && signature.size in 256..1024) { "更新签名大小无效" }
        val authenticated = signatures(installed()).any { certificateBytes ->
            val key = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(certificateBytes)).publicKey
            key is RSAPublicKey && key.modulus.bitLength() >= 2048 && Signature.getInstance("SHA256withRSA").run {
                initVerify(key)
                update(payload)
                verify(signature)
            }
        }
        if (!authenticated) throw UpdateSignatureMismatch()
        val data = JSONObject(payload.toString(Charsets.UTF_8))
        requireUpdate(data.getInt("schema") == 1 && data.getString("packageName") == context.packageName) { "更新应用身份不匹配" }
        val apk = data.getJSONObject("apk")
        val code = data.getLong("versionCode")
        val name = data.getString("versionName")
        val notes = data.optString("notes")
        val bytes = apk.getLong("bytes")
        val hash = apk.getString("sha256")
        val url = apk.getString("url")
        val minSdk = data.getInt("minSdk")
        requireUpdate(code in 1..2_100_000_000L && name.length in 1..80 && notes.length <= 6000) { "更新版本信息无效" }
        requireUpdate(bytes in 1..MAX_APK_BYTES && hash.matches(Regex("[a-f0-9]{64}"))) { "更新安装包信息无效" }
        requireUpdate(minSdk in 26..100) { "更新系统要求无效" }
        val parsed = Uri.parse(url)
        requireUpdate(parsed.scheme == "https" && parsed.host == "github.com" && parsed.userInfo == null && parsed.fragment == null && parsed.query == null && parsed.path?.startsWith("/$REPOSITORY/releases/download/") == true && parsed.path?.endsWith(".apk") == true) { "更新下载地址无效" }
        val release = AppRelease(code, name, notes, url, hash, bytes, minSdk, data.optString("sourceCommit"))
        val entries = data.optJSONArray("apkDeltas")
        val deltas = if (entries == null || entries.length() !in 1..8 || bytes > MAX_DELTA_APK_BYTES ||
            !name.matches(Regex("0[.]1[.][0-9]+"))) emptyList() else (0 until entries.length()).mapNotNull { index ->
            val entry = entries.optJSONObject(index) ?: return@mapNotNull null
            val baseCode = entry.optLong("baseVersionCode")
            val baseSha = entry.optString("baseSha256")
            val deltaSha = entry.optString("sha256")
            val deltaBytes = entry.optLong("bytes")
            val base = baseCode - 10_000
            val deltaUrl = "https://github.com/$REPOSITORY/releases/download/v$name/MangaFlow-0.1.$base-to-$name.apk.delta"
            if (entry.optString("format") != "mfd1" || baseCode !in 10_001L until code ||
                !baseSha.matches(Regex("[a-f0-9]{64}")) || !deltaSha.matches(Regex("[a-f0-9]{64}")) ||
                deltaBytes !in 1L until bytes || entry.optString("url") != deltaUrl) return@mapNotNull null
            ApkDelta(baseCode, baseSha, deltaUrl, deltaBytes, deltaSha)
        }
        return VerifiedManifest(release, deltas)
    }

    private class UnusableApkBytes(message: String) : IOException(message)

    private fun openUpdateApk(file: File) = try {
        file.inputStream()
    } catch (failure: FileNotFoundException) {
        if (!file.isFile) throw UnusableApkBytes("已下载的安装包不再可用，请重新下载")
        throw failure
    }

    private fun validateApk(file: File, release: AppRelease) {
        if (!file.isFile) throw UnusableApkBytes("已下载的安装包不再可用，请重新下载")
        if (file.length() != release.bytes) throw UnusableApkBytes("安装包不完整，请重新下载")
        if (openUpdateApk(file).use { sha256(it) } != release.sha256)
            throw UnusableApkBytes("安装包摘要不匹配，请重新下载")
        val candidate = context.packageManager.getPackageArchiveInfo(file.absolutePath, signatureFlags()) ?: run {
            if (!file.isFile) throw UnusableApkBytes("已下载的安装包不再可用，请重新下载")
            throw UpdateFileFailure("无法读取安装包")
        }
        val current = installed()
        requireUpdate(candidate.packageName == context.packageName && versionCode(candidate) == release.versionCode && candidate.versionName == release.versionName) { "安装包版本或应用身份不匹配" }
        val candidateVersion = versionCode(candidate)
        val installedVersion = versionCode(current)
        requireUpdate(candidateVersion > installedVersion) {
            if (candidateVersion == installedVersion) "此更新版本已安装"
            else "安装包版本低于当前版本，已阻止降级；请重新检查更新"
        }
        val before = signatures(current).map { it.toList() }.toSet()
        val after = signatures(candidate).map { it.toList() }.toSet()
        requireUpdate(before.isNotEmpty() && before == after) { "安装包签名与当前应用不一致" }
    }

    @Suppress("DEPRECATION")
    private fun installed(): PackageInfo = context.packageManager.getPackageInfo(context.packageName, signatureFlags())

    @Suppress("DEPRECATION")
    private fun signatureFlags(): Int = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun signatures(info: PackageInfo): List<ByteArray> = (if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures)?.map { it.toByteArray() }.orEmpty()

    @Suppress("DEPRECATION")
    private fun versionCode(info: PackageInfo): Long = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()

    private fun readyFile(release: AppRelease): File = File(root, release.sha256 + ".apk")

    private fun sha256(file: File): String = file.inputStream().use { sha256(it) }

    private fun sha256(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
        return digest.digest().hex()
    }

    private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun readBytes(url: String, limit: Int, route: DownloadRouteSnapshot): ByteArray {
        val active = open(url, route = route)
        connection = active
        return try {
            active.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (output.size() + count > limit) throw UpdateFileFailure("更新信息过大")
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
        } finally {
            active.disconnect()
        }
    }

    private fun open(initial: String, offset: Long = 0, route: DownloadRouteSnapshot, validator: String? = null): HttpURLConnection {
        var url = URL(initial)
        repeat(6) {
            requireUpdate(url.protocol == "https" && url.userInfo == null && url.port in setOf(-1, 443) && url.host in ALLOWED_HOSTS) { "更新服务重定向地址无效" }
            val active = route.openDownloadConnection(url).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "MangaFlow-Android")
                // Do not reuse a stale redirect to an expired, signed release asset.
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("Accept-Encoding", "identity")
                if (offset > 0 && validator != null) {
                    setRequestProperty("Range", "bytes=$offset-")
                    setRequestProperty("If-Range", validator)
                }
                useCaches = false
            }
            connection = active
            if (scheduledWork != null) requireNotCancelled()
            val status = try { active.responseCode } catch (failure: Exception) { active.disconnect(); throw failure }
            if (status in setOf(301, 302, 303, 307, 308)) {
                val location = active.getHeaderField("Location")
                active.disconnect()
                if (location.isNullOrBlank()) throw UpdateFileFailure("更新服务返回了无效跳转")
                url = URL(url, location)
            } else {
                if (status !in 200..299) {
                    val retryAfter = active.getHeaderField("Retry-After")
                    val remaining = active.getHeaderField("X-RateLimit-Remaining")
                    val reset = active.getHeaderField("X-RateLimit-Reset")
                    val serverDate = active.getHeaderField("Date")
                    active.disconnect()
                    throw UpdateHttpError(status, retryAfter, when (status) {
                        404 -> if (initial == MANIFEST_URL) "还没有可下载的新版本" else "更新文件暂不可用（404），请重新检查版本"
                        else -> updateServiceError("GitHub 更新服务", status, retryAfter, remaining, reset,
                            foregroundCheck.takeIf { initial == MANIFEST_URL }, serverDate)
                    })
                }
                val partial = status == 206 && initial != MANIFEST_URL && offset > 0L && validator != null
                val complete = status == 200 && active.getHeaderField("Content-Range") == null
                if ((!partial && !complete) || active.getHeaderField("Content-Encoding")?.let {
                        !it.equals("identity", ignoreCase = true)
                    } == true) {
                    active.disconnect()
                    throw UpdateFileFailure("更新服务返回的文件范围或编码无效（HTTP $status）")
                }
                return active
            }
        }
        throw UpdateFileFailure("更新服务跳转次数过多")
    }

    // Only app-authored messages are safe in the UI or persisted transfer receipts.
    // Platform I/O and parsers can include signed redirects and payload fragments.
    private class UpdateFileFailure(message: String) : IOException(message)
    private class UpdateSignatureMismatch : SecurityException("更新签名不匹配，已停止更新")
    private class InvalidUpdate(message: String) : IllegalArgumentException(message)
    private inline fun requireUpdate(valid: Boolean, reason: () -> String) {
        if (!valid) throw InvalidUpdate(reason())
    }

    private class UpdateHttpError(val status: Int, val retryAfter: String?, message: String) : IOException(message)

    private fun Exception.canRetryTransfer(): Boolean = when (this) {
        is UpdateHttpError -> status in setOf(408, 500, 502, 503, 504) && retryAfter == null
        is SocketTimeoutException, is UnknownHostException, is SocketException, is java.io.EOFException -> true
        else -> false
    }

    private fun Exception.isInterruptedTransfer(): Boolean =
        canRetryTransfer() || this is UpdateHttpError && status !in setOf(404, 410)

    private fun requireNotCancelled() {
        if (cancelled.get()) throw CancellationException("下载已取消")
    }

    private fun updateFailureMessage(failure: Exception, fallback: String): String {
        val causes = generateSequence<Throwable>(failure) { it.cause }.take(8).toList()
        return when {
            causes.any { it is UnknownHostException } -> "无法连接更新服务，请切换网络或检查代理后重试"
            causes.any { it is SocketTimeoutException } -> "连接更新服务超时，请稍后重试"
            causes.any { it is ConnectException || it is NoRouteToHostException } -> "更新服务暂时连接不上，请切换网络后重试"
            causes.any { it is SSLException } -> "更新服务安全连接失败，请稍后重试"
            failure is UpdateHttpError || failure is UpdateFileFailure || failure is InvalidUpdate ||
                failure is DownloadRouteException || failure is UnusableApkBytes || failure is UpdateSignatureMismatch -> failure.message ?: fallback
            failure is SecurityException -> "未能确认更新安全性，已停止更新"
            failure is org.json.JSONException -> "无法识别更新信息，请稍后重试"
            else -> fallback
        }
    }

    @Synchronized
    internal fun schedule(): UpdateSchedule {
        return try {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return UpdateSchedule.UNAVAILABLE
            if (!automatic) {
                scheduler.cancel(JOB_ID)
                return UpdateSchedule.DISABLED
            }
            val restricted = Build.VERSION.SDK_INT >= 28 &&
                context.getSystemService(ActivityManager::class.java)?.isBackgroundRestricted == true
            val service = ComponentName(context, UpdateJobService::class.java)
            val current = scheduler.getPendingJob(JOB_ID)
            val registered = if (current != null && current.service == service && current.isPeriodic) true else {
                val job = JobInfo.Builder(JOB_ID, service)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(CHECK_INTERVAL)
                    .setPersisted(true)
                    .setRequiresBatteryNotLow(true)
                    .build()
                scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS
            }
            when {
                restricted -> UpdateSchedule.RESTRICTED
                registered -> UpdateSchedule.REGISTERED
                else -> UpdateSchedule.REJECTED
            }
        } catch (_: RuntimeException) {
            UpdateSchedule.UNAVAILABLE
        }
    }

    internal fun showSystemSettings(): Boolean = runCatching {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    private fun clearUpdateReminder(onlyIfDisabled: Boolean = false, downloading: AppRelease? = null) = synchronized(reminderLock) {
        if (onlyIfDisabled && automatic) return@synchronized
        val edit = preferences.edit().remove(DEFERRED_REMINDER)
        if (downloading != null && automatic) edit.putString(READY_REMINDER, downloading.sha256)
        else edit.remove(READY_REMINDER)
        edit.apply()
        runCatching { context.getSystemService(NotificationManager::class.java)?.cancel(JOB_ID) }
        Unit
    }

    // The permission UI can return during the normal check cooldown. Reuse only the exact
    // verified offer that missed an automatic alert, without another network request.
    private fun retryDeferredReminder() {
        if (!automatic || operation.get()) return
        val ready = _state.value.takeIf { it.phase == UpdatePhase.READY }?.release
        if (ready != null) {
            runCatching { notifyReady(ready) }
            return
        }
        val offer = _state.value.takeIf { it.phase == UpdatePhase.AVAILABLE } ?: return
        val release = offer.release ?: return
        if (preferences.getString(DEFERRED_REMINDER, null) != release.sha256) return
        runCatching {
            val task = AndroidTransferIntents.read(context, ApplicationTransferKind.UPDATE, "apk")
            if (task?.matches(release) == true || pendingInstallRequest() != null) return
            if (!operation.get() && _state.value === offer && versionCode(installed()) < release.versionCode)
                notifyAvailable(release)
        }
    }

    // A completed WorkManager foreground notification disappears immediately.
    // Keep a separate, one-use reminder until notification access is available.
    // A notification always opens settings; only the user can request installation.
    private fun notifyReady(release: AppRelease): Unit = synchronized(reminderLock) {
        if (!automatic || preferences.getString(READY_REMINDER, null) != release.sha256) return@synchronized
        val current = _state.value
        if (current.phase != UpdatePhase.READY || current.release != release || current.downloaded <= 0L ||
            readyFile(release).length() != release.bytes || versionCode(installed()) >= release.versionCode ||
            pendingInstallRequest() != null) return@synchronized
        val task = AndroidTransferIntents.read(context, ApplicationTransferKind.UPDATE, "apk")
        if (task != null && (!task.matches(release) || task.status == ApplicationTransferStatus.PAUSED)) return@synchronized
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED) return@synchronized
        val manager = reminderManager() ?: return@synchronized
        val pending = updateSettingsIntent(context) ?: return@synchronized
        manager.notify(JOB_ID, Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("$APP_DISPLAY_NAME ${release.versionName} 已下载")
            .setContentText("安装包已校验，轻触返回软件更新确认安装")
            .setContentIntent(pending).setAutoCancel(true).build())
        preferences.edit().remove(READY_REMINDER).apply()
    }

    private fun reminderManager(): NotificationManager? {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return null
        if (!manager.areNotificationsEnabled()) return null
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "应用更新", NotificationManager.IMPORTANCE_DEFAULT))
        val channel = manager.getNotificationChannel(CHANNEL) ?: return null
        return manager.takeIf { channel.importance != NotificationManager.IMPORTANCE_NONE }
    }

    private fun notifyAvailable(release: AppRelease): Unit = synchronized(reminderLock) {
        val current = _state.value
        if (!automatic || current.phase != UpdatePhase.AVAILABLE || current.release != release ||
            preferences.getLong("last_notified", 0) == release.versionCode) return@synchronized
        fun defer() {
            if (preferences.getString(DEFERRED_REMINDER, null) != release.sha256)
                preferences.edit().putString(DEFERRED_REMINDER, release.sha256).apply()
        }
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED) return@synchronized defer()
        val manager = reminderManager() ?: return@synchronized defer()
        val pending = updateSettingsIntent(context) ?: return@synchronized defer()
        manager.notify(
            JOB_ID,
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("$APP_DISPLAY_NAME ${release.versionName} 已发布")
                .setContentText("轻触查看更新内容并下载安装")
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build(),
        )
        preferences.edit().putLong("last_notified", release.versionCode).remove(DEFERRED_REMINDER).apply()
    }

    private fun complete(callback: (() -> Unit)?) {
        if (callback != null) Handler(Looper.getMainLooper()).post { callback() }
    }

    actual companion object {
        actual const val REPOSITORY = "wozhenbang2004/MangaFlow"
        actual const val MANIFEST_URL = "https://github.com/$REPOSITORY/releases/latest/download/latest.json"
        private const val CHECK_INTERVAL = 6L * 60 * 60 * 1000
        private const val MAX_MANIFEST_BYTES = 96 * 1024
        private const val MAX_DELTA_APK_BYTES = 32L * 1024 * 1024
        private const val MAX_APK_BYTES = 512L * 1024 * 1024
        private const val JOB_ID = UPDATE_JOB_ID
        internal const val CHANNEL = "app_updates"
        private const val DEFERRED_REMINDER = "muted_update_sha256"
        private const val READY_REMINDER = "pending_ready_sha256"
        private val ALLOWED_HOSTS = setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com", "github-releases.githubusercontent.com")
        @Volatile private var instance: UpdateManager? = null

        actual fun get(context: Context): UpdateManager = instance ?: synchronized(this) {
            instance ?: UpdateManager(context.applicationContext).also { instance = it }
        }
    }
}

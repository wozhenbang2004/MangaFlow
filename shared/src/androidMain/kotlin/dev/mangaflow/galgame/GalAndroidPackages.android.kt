package dev.mangaflow.galgame

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.core.content.FileProvider
import dev.mangaflow.platform.PlatformContext
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val sourceExtra = "galSource"
private const val ticketExtra = "galTicket"
private const val hashExtra = "galPinnedSha256"
private const val installRequest = 121
private const val permissionRequest = 122
private const val submittedPackage = "submittedPackage"
private const val submittedSigner = "submittedSigner"
private const val submittedVersion = "submittedVersion"
private const val submittedTitle = "submittedTitle"

internal actual fun openGalInspectedApk(context: PlatformContext, app: GalAppShortcut): Boolean {
    val ticket = app.stagedId ?: return false
    if (verifiedApkFile(context, ticket)?.isFile != true) return false
    return startInstallReview(context, Intent(context, GalAndroidInstallActivity::class.java).putExtra(ticketExtra, ticket)
        .putExtra("expectedPackage", app.packageName).putExtra("expectedSigner", app.signingKey)
        .putExtra("expectedVersion", app.versionCode ?: -1L))
}

internal fun startGalPackageInspection(context: Context, uri: Uri, expectedHash: String? = null): Boolean =
    uri.scheme == "content" && startInstallReview(context, Intent(context, GalAndroidInstallActivity::class.java)
        .putExtra(sourceExtra, uri.toString()).putExtra(hashExtra, expectedHash))

private fun startInstallReview(context: Context, intent: Intent): Boolean = runCatching {
    if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
    true
}.getOrDefault(false)

private fun verifiedApkFile(context: Context, id: String?): File? {
    val ticket = id?.takeIf { runCatching { UUID.fromString(it).toString() == it }.getOrDefault(false) } ?: return null
    return File(File(context.cacheDir, "gal_verified_apks"), "$ticket.apk")
}

private fun Context.installReceipts() = getSharedPreferences("gal_apk_install_results", Context.MODE_PRIVATE)

// A submission keeps its verified identity separately from the reclaimable staged bytes.
private fun submittedApp(name: String?, signer: String?, version: Long, title: String?, ticket: String): GalAppShortcut? {
    val packageName = galAndroidPackageName(name) ?: return null
    val signingKey = galAndroidSigningKey(signer) ?: return null
    if (version < 0) return null
    return GalAppShortcut(packageName, title?.take(200)?.takeIf { it.isNotBlank() } ?: packageName,
        signingKey, versionCode = version, stagedId = ticket)
}

private fun Context.restoreInstall(ticket: String, state: Bundle?): GalAppShortcut? {
    if (state != null) {
        submittedApp(state.getString(submittedPackage), state.getString(submittedSigner),
            state.getLong(submittedVersion, -1L), state.getString(submittedTitle), ticket)?.let { return it }
    }
    val receipts = installReceipts()
    val key = receipts.getString("request/$ticket", null) ?: return null
    if (receipts.getString("$key/ticket", null) != ticket) return null
    return submittedApp(key.substringBefore('/'), key.substringAfter('/'), receipts.getLong("$key/version", -1L),
        receipts.getString("$key/title", null), ticket)
}

internal fun galAndroidInstallReceipt(context: Context, name: String, signingKey: String, version: Long?): String? {
    val receipt = context.installReceipts()
    val key = "$name/$signingKey"
    if (version != null && receipt.getLong("$key/version", -1L) != version) return null
    return receipt.getString("$key/message", null)?.let { "上次安装交接 · $it" }
}

/** Own the exact inspected file until control returns from the OS. An installer result alone is not library readiness. */
class GalAndroidInstallActivity : Activity() {
    private val work = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var app: GalAppShortcut? = null
    private var ticket: String? = null
    private var awaiting = 0
    private var result: Int? = null
    private var installerUnavailable = false
    private var submitted = false
    private var review: Job? = null
    private var dialog: AlertDialog? = null

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        ticket = saved?.getString(ticketExtra) ?: intent.getStringExtra(ticketExtra)
        awaiting = saved?.getInt("awaiting") ?: 0
        result = saved?.takeIf { it.containsKey("result") }?.getInt("result")
        installerUnavailable = saved?.getBoolean("installerUnavailable") == true
        val restored = ticket?.let { restoreInstall(it, saved) }
        if (restored != null) {
            app = restored
            submitted = true
            showReview()
            return
        }
        if (awaiting == 0) display("检查游戏包", "正在核对应用 ID、签名、版本和 ABI。", null)
        work.launch {
            try {
                val staged = verifiedApkFile(this@GalAndroidInstallActivity, ticket)
                val reviewed = if (staged != null) withContext(Dispatchers.IO) {
                    require(staged.isFile) { "已检查的副本已失效，请重新选择游戏包。" }
                    inspectStagedGalApk(this@GalAndroidInstallActivity, staged, requireNotNull(ticket))
                } else {
                    val source = Uri.parse(requireNotNull(intent.getStringExtra(sourceExtra)))
                    check(source.scheme == "content") { "游戏包地址无效。" }
                    inspectGalApk(this@GalAndroidInstallActivity, source, intent.getStringExtra(hashExtra))
                }
                intent.getStringExtra("expectedPackage")?.let { expected ->
                    check(reviewed.packageName == expected && reviewed.signingKey == intent.getStringExtra("expectedSigner") &&
                        reviewed.versionCode == intent.getLongExtra("expectedVersion", -1L)) { "安装副本与入库时核验的发行版不同。" }
                }
                app = reviewed
                ticket = reviewed.stagedId ?: ticket
                showReview()
            } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { terminal(failure.message ?: "游戏包检查失败，请重新选择。") }
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString(ticketExtra, ticket)
        out.putInt("awaiting", awaiting)
        result?.let { out.putInt("result", it) }
        out.putBoolean("installerUnavailable", installerUnavailable)
        if (submitted) app?.let {
            out.putString(submittedPackage, it.packageName)
            out.putString(submittedSigner, it.signingKey)
            out.putLong(submittedVersion, it.versionCode ?: -1L)
            out.putString(submittedTitle, it.title)
        }
    }

    override fun onPostResume() {
        super.onPostResume()
        // The calling activity can be recreated after the installer has gone away without a result.
        if (submitted && awaiting == installRequest && result == null) showReview(observePending = true)
        if (awaiting == permissionRequest) {
            awaiting = 0
            showReview()
        }
    }

    private fun showReview(observePending: Boolean = false) {
        val reviewed = app ?: return
        val code = result
        if (awaiting != 0 && code == null && !observePending) return
        review?.cancel()
        review = work.launch {
            val runtimePackage = intent.getStringExtra(hashExtra) != null
            val installed = withContext(Dispatchers.IO) { packageManager.galInstalledPackage(reviewed.packageName) }
            val versionMatches = installed != null && installed.galSigningKey() == reviewed.signingKey &&
                installed.galVersionCode() >= (reviewed.versionCode ?: 0L)
            val ready = versionMatches && (runtimePackage || withContext(Dispatchers.IO) {
                findGalAppIntent(this@GalAndroidInstallActivity, reviewed.packageName) != null
            })
            if (isFinishing || isDestroyed) return@launch
            if (submitted) {
                val system = when {
                    installerUnavailable -> "系统安装器未能打开。"
                    code == Activity.RESULT_OK -> "系统安装器报告已完成。"
                    code == Activity.RESULT_CANCELED -> "系统安装已取消或未完成。"
                    code == null -> "尚未收到系统安装结果，交接可能已中断。"
                    else -> "系统安装器报告失败。"
                }
                val device = when {
                    ready && runtimePackage -> "已核验本机运行器的签名和版本。"
                    ready -> "已核验本机游戏的签名、版本和启动入口。"
                    versionMatches -> "已核验本机签名和版本，此应用没有可启动的游戏入口。"
                    installed == null -> "目前未发现该应用。"
                    installed.galSigningKey() != reviewed.signingKey -> "本机同名应用的签名不同。"
                    else -> "本机已安装版本低于本次确认的版本。"
                }
                terminal("$system\n$device", receiptMessage = system, finalResult = code != null || installerUnavailable)
                return@launch
            }
            when {
                ready -> terminal(if (runtimePackage) "已核验运行器的安装签名和版本。"
                    else "已核验已安装的签名和版本，可以从作品库启动。")
                installed != null && installed.galVersionCode() > (reviewed.versionCode ?: 0L) ->
                    terminal("本机已安装较高版本，当前没有可启动的游戏入口。")
                !packageManager.canRequestPackageInstalls() -> display(reviewed.title,
                    reviewText(reviewed) + "\n\nAndroid 需要先允许本应用请求安装。", "打开来源设置") {
                    systemStep(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")), permissionRequest)
                }
                else -> display(reviewed.title, reviewText(reviewed), "进入系统安装") { install(reviewed) }
            }
        }
    }

    private fun reviewText(value: GalAppShortcut): String = buildString {
        append(value.packageName)
        append("\n版本 ").append(value.versionName.orEmpty()).append(" (").append(value.versionCode).append(')')
        append("\nAPK 原生库 ").append(value.nativeAbis.joinToString().ifEmpty { "未声明" })
        append("\n设备 ABI ").append(android.os.Build.SUPPORTED_ABIS.joinToString())
        append("\n当前签名 SHA-256\n").append(value.currentSigners.joinToString("\n"))
    }

    @Suppress("DEPRECATION")
    private fun install(value: GalAppShortcut) {
        val file = verifiedApkFile(this, ticket)?.takeIf(File::isFile)
            ?: return terminal("已检查的副本已失效，请重新选择游戏包。")
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.updates", file)
            val request = Intent(Intent.ACTION_INSTALL_PACKAGE).setDataAndType(uri, "application/vnd.android.package-archive")
                .putExtra(Intent.EXTRA_RETURN_RESULT, true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            request.clipData = ClipData.newRawUri("已核验的 APK", uri)
            val handler = packageManager.queryIntentActivities(request, PackageManager.MATCH_SYSTEM_ONLY or PackageManager.MATCH_DEFAULT_ONLY)
                .mapNotNull { it.activityInfo }.firstOrNull { it.exported && it.enabled && it.applicationInfo.enabled }
                ?: return terminal("本机没有可用的系统安装器。")
            val key = "${value.packageName}/${value.signingKey}"
            val id = requireNotNull(ticket)
            val receipts = installReceipts()
            val previous = receipts.getString("$key/ticket", null)
            val edit = receipts.edit()
            if (previous != null && previous != id) edit.remove("request/$previous")
            edit.putString("request/$id", key).putString("$key/ticket", id)
                .putString("$key/title", value.title).putLong("$key/version", requireNotNull(value.versionCode))
                .putString("$key/message", "已确认交给系统安装器，尚未收到完成回执。").apply()
            submitted = true
            systemStep(request.setClassName(handler.packageName, handler.name), installRequest)
        } catch (_: Exception) { terminal("无法将已检查的游戏包交给系统安装器。") }
    }

    @Suppress("DEPRECATION")
    private fun systemStep(request: Intent, step: Int) {
        awaiting = step
        try { startActivityForResult(request, step) } catch (_: Exception) {
            awaiting = 0
            if (step == installRequest) {
                installerUnavailable = true
                showReview()
            } else terminal("系统来源设置无法打开。")
        }
    }

    @Deprecated("Android activity result contract")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != installRequest && requestCode != permissionRequest) return
        awaiting = 0
        if (requestCode == installRequest) result = resultCode
        showReview()
    }

    private fun terminal(message: String, receiptMessage: String = message, finalResult: Boolean = true) {
        val value = app
        if (value != null && ticket != null) {
            val key = "${value.packageName}/${value.signingKey}"
            val receipts = installReceipts()
            if (receipts.getString("$key/ticket", null) == ticket) {
                val edit = receipts.edit().putString("$key/message", receiptMessage)
                if (finalResult) edit.remove("request/$ticket")
                edit.apply()
            }
        }
        display(value?.title ?: "Android 游戏包", message, "返回作品库", canCancel = false) { finish() }
    }

    private fun display(title: String, message: String, label: String?, canCancel: Boolean = true, action: () -> Unit = {}) {
        if (isFinishing || isDestroyed) return
        dialog?.dismiss()
        dialog = AlertDialog.Builder(this).setTitle(title).setMessage(message)
            .setOnCancelListener { finish() }
            .apply {
                if (canCancel) setNegativeButton("关闭") { _, _ -> finish() }
                if (label != null) setPositiveButton(label) { _, _ -> action() }
            }.show()
    }

    override fun onDestroy() {
        work.cancel()
        dialog?.dismiss()
        if (isFinishing && awaiting == 0) verifiedApkFile(this, ticket)?.delete()
        super.onDestroy()
    }
}

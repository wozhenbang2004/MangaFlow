package dev.mangaflow.anime.cloud

import dev.mangaflow.net.HttpUrl.Companion.toHttpUrlOrNull
import dev.mangaflow.platform.PlatformContext

/** Exists only between inspection and confirmation. A mounted username is not a Quark identity. */
internal class QuarkShareTarget(
    internal val account: CloudAccount,
    internal val root: String,
    internal val mount: String,
    internal val fid: String,
    val owner: String,
    val destination: String,
    val notice: String?,
) {
    val accountId get() = account.id
}

internal class QuarkShareReceipt(
    val directory: String,
    val reused: Boolean,
    val notice: String?,
    // Nearby videos, sidecars and season folders pending explicit selection. The official task
    // result identifies the destination, not the entries. Even one new file can be an unrelated write.
    val files: List<CloudFile> = emptyList(),
)

internal class QuarkLink(val id: String, val passcode: String) {
    val url get() = "https://pan.quark.cn/s/$id"
}

// Only the resource ID and an optional extraction code are handed to the official client.
internal fun ShareHint.quarkLink(): QuarkLink? {
    val link = url.toHttpUrlOrNull() ?: return null
    if (!link.isHttps || link.host != "pan.quark.cn" || link.port != 443 ||
        link.username.isNotEmpty() || link.password.isNotEmpty()) return null
    val id = Regex("/s/([a-zA-Z0-9_-]{1,128})/?").matchEntire(link.encodedPath)?.groupValues?.get(1) ?: return null
    val passcode = code.trim().ifEmpty { link.queryParameter("pwd").orEmpty() }
    if (passcode.isNotEmpty() && !passcode.matches(Regex("[a-zA-Z0-9]{1,32}"))) return null
    return QuarkLink(id, passcode)
}

internal fun isQuarkShare(hint: ShareHint): Boolean = hint.quarkLink() != null

internal interface QuarkShareClient {
    suspend fun inspect(account: CloudAccount, mount: String, destination: String, cliRoot: String): QuarkShareTarget
    suspend fun reconcile(context: PlatformContext, account: CloudAccount, target: QuarkShareTarget,
        link: QuarkLink, allowSubmit: Boolean): QuarkShareReceipt
}

internal expect val quarkShareClient: QuarkShareClient?
internal val quarkShareAvailable get() = quarkShareClient != null

private fun client() = checkNotNull(quarkShareClient) { "夸克官方命令行转存需要 Windows 子系统 WSL" }

internal suspend fun inspectQuarkShare(account: CloudAccount, mount: String, destination: String, cliRoot: String = "") =
    client().inspect(account, mount, destination, cliRoot)

internal suspend fun importQuarkShare(context: PlatformContext, account: CloudAccount,
    target: QuarkShareTarget, hint: ShareHint): QuarkShareReceipt {
    val link = requireNotNull(hint.quarkLink()) { "请核对夸克分享地址或提取码" }
    return client().reconcile(context, account, target, link, allowSubmit = true)
}

/** Refresh a previously confirmed transfer without granting permission to submit another one. */
internal suspend fun recheckQuarkShare(context: PlatformContext, account: CloudAccount,
    target: QuarkShareTarget, hint: ShareHint): QuarkShareReceipt {
    val link = requireNotNull(hint.quarkLink()) { "请核对夸克分享地址或提取码" }
    return client().reconcile(context, account, target, link, allowSubmit = false)
}

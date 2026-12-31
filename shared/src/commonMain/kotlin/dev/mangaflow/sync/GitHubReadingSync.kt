@file:OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)

package dev.mangaflow.sync

import dev.mangaflow.json.JSONObject
import dev.mangaflow.net.HttpUrl
import dev.mangaflow.net.HttpUrl.Companion.toHttpUrl
import dev.mangaflow.net.NetworkClient
import dev.mangaflow.net.NetworkResponse
import dev.mangaflow.net.Request
import dev.mangaflow.net.RequestBody
import kotlinx.coroutines.CancellationException
import kotlin.io.encoding.Base64

/** Never write credentials, repository contents or plaintext to logs/preferences. */
internal class GitHubReadingSyncFailure(message: String) : IllegalStateException(message)

internal expect val githubReadingSyncAvailable: Boolean
internal expect fun newGitHubReadingKey(): String
internal expect fun sealGitHubReading(key: String, associated: ByteArray, plaintext: ByteArray): ByteArray
internal expect fun openGitHubReading(key: String, associated: ByteArray, ciphertext: ByteArray): ByteArray

private const val GITHUB_FILE = "kayo-reading/ledger-v1.bin"
private const val GITHUB_FILE_BYTES = 1024 * 1024 // GitHub contents JSON/base64 contract.
internal const val GITHUB_PLAINTEXT_BYTES = GITHUB_FILE_BYTES - 64
private val gitSha = Regex("[a-f0-9]{40}")
private val ownerPattern = Regex("[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})")
private val repositoryPattern = Regex("[A-Za-z0-9._-]{1,100}")

internal class GitHubReadingDocument(val payload: String?, val sha: String?)

private data class GitHubPrivateRepository(val id: Long, val branch: String)

/** Explicit per-session authorization. Uses only api.github.com, never redirects, and checks
 * repository identity and privacy on every write. The file SHA is the compare-and-swap guard. */
internal class GitHubReadingSession(repository: String, private val token: String, private val key: String) {
    private val repositoryName = repository.trim().split('/').also { name ->
        if (name.size != 2 || !ownerPattern.matches(name[0]) || !repositoryPattern.matches(name[1]) ||
            name[1] == "." || name[1] == "..") throw GitHubReadingSyncFailure("请填写已有私有仓库的 owner/repo。")
    }
    init {
        if (!githubReadingSyncAvailable) throw GitHubReadingSyncFailure("此平台暂不支持 GitHub 加密同步。")
        if (!Regex("[A-Za-z0-9_-]{43}").matches(key.trim()))
            throw GitHubReadingSyncFailure("同步密钥无效，请使用应用生成的完整密钥。")
        if (token.isBlank() || token.length > 4096 || token.any { it <= ' ' || it >= '\u007f' })
            throw GitHubReadingSyncFailure("请填写此私有仓库的 GitHub 访问令牌。")
    }
    private val root: HttpUrl = "https://api.github.com/repos".toHttpUrl().newBuilder().apply {
        repositoryName.forEach { addPathSegment(it) }
    }.build()
    private val client = NetworkClient(observeRelayTraffic = false)
    private var verified: GitHubPrivateRepository? = null
    private var closed = false

    fun close() { closed = true; client.close() }

    private fun fileUrl(repo: GitHubPrivateRepository, read: Boolean): HttpUrl = root.newBuilder()
        .addPathSegment("contents").addPathSegments(GITHUB_FILE).apply {
            if (read) addQueryParameter("ref", repo.branch)
        }.build()

    private suspend fun request(url: HttpUrl, method: String = "GET", json: JSONObject? = null): NetworkResponse {
        check(!closed)
        check(url.isHttps && url.host == "api.github.com" && url.port == 443)
        val body = json?.let { RequestBody(it.toString().encodeToByteArray(), "application/json") }
        val request = Request.Builder().url(url)
            .header("Accept", "application/vnd.github+json")
            .header("Authorization", "Bearer $token")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "Kayo-Reading-Sync")
            .method(method, body).build()
        return try { client.execute(request, maximumBytes = 2L * 1024 * 1024) }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { throw GitHubReadingSyncFailure("GitHub 同步连接中断或响应过大，请检查网络后重试。") }
    }

    private fun fail(code: Int): Nothing = throw GitHubReadingSyncFailure(when (code) {
        401, 403 -> "GitHub 未批准请求，请核对令牌有效期、仓库权限或服务限额。"
        404 -> "未找到该私有仓库或文件，请核对仓库名称、初始化状态与令牌权限。"
        409, 422 -> "远端记录或分支已更新，同步未覆盖它，请重新同步。"
        429 -> "GitHub 请求受限，请稍后重试。"
        else -> "GitHub 未完成同步（HTTP $code），请稍后重试。"
    })

    private suspend fun verify(): GitHubPrivateRepository {
        val result = request(root)
        if (!result.isSuccessful) fail(result.code)
        val repo = try { JSONObject(result.text()) }
            catch (_: Exception) { throw GitHubReadingSyncFailure("GitHub 仓库返回的数据无法识别。") }
        val exactName = repositoryName.joinToString("/")
        if (!repo.optString("full_name").equals(exactName, true) || !repo.optBoolean("private") ||
            repo.optString("visibility") != "private" || repo.optBoolean("archived") || repo.optBoolean("disabled")) {
            throw GitHubReadingSyncFailure("同步只使用本人明确选择的可写私有仓库；不会在公开、内部共享、归档或重定向仓库写入。")
        }
        val id = repo.optLong("id")
        val branch = repo.optString("default_branch")
        if (id <= 0L || branch.isBlank()) throw GitHubReadingSyncFailure("请先初始化此私有仓库。")
        val current = GitHubPrivateRepository(id, branch)
        if (verified != null && verified != current) throw GitHubReadingSyncFailure("同步期间仓库或默认分支已变化，请重试。")
        verified = current
        return current
    }

    private fun aad(repo: GitHubPrivateRepository) = "Kayo:reading:v1:${repo.id}:$GITHUB_FILE".encodeToByteArray()

    suspend fun read(): GitHubReadingDocument {
        val repo = verify()
        val response = request(fileUrl(repo, read = true))
        if (response.code == 404) return GitHubReadingDocument(null, null)
        if (!response.isSuccessful) fail(response.code)
        try {
            val item = JSONObject(response.text())
            val sha = item.getString("sha")
            require(item.getString("type") == "file" && item.getString("path") == GITHUB_FILE &&
                item.getString("encoding") == "base64" && gitSha.matches(sha) &&
                item.getLong("size") in 1..GITHUB_FILE_BYTES.toLong())
            val bytes = Base64.decode(item.getString("content").filterNot(Char::isWhitespace))
            require(bytes.size.toLong() == item.getLong("size"))
            val plain = openGitHubReading(key, aad(repo), bytes)
            try {
                require(plain.size <= GITHUB_PLAINTEXT_BYTES)
                return GitHubReadingDocument(plain.decodeToString(throwOnInvalidSequence = true), sha)
            } finally { plain.fill(0) }
        } catch (failure: GitHubReadingSyncFailure) { throw failure }
        catch (_: Exception) {
            throw GitHubReadingSyncFailure("远端文件不是可识别的 Kayo 加密记录，或同步密钥不匹配；不会覆盖现有文件。")
        }
    }

    suspend fun write(payload: String, expected: GitHubReadingDocument, stillAllowed: () -> Boolean) {
        val repo = verify()
        if (!stillAllowed()) throw GitHubReadingSyncFailure("同步范围已变化，未向 GitHub 写入，请重试。")
        val plain = payload.encodeToByteArray()
        val ciphertext = try {
            if (plain.size > GITHUB_PLAINTEXT_BYTES)
                throw GitHubReadingSyncFailure("当前加密同步记录超过 GitHub 文件接口的 1 MiB 限额；保留本机及远端记录，可继续使用局域网同步。")
            sealGitHubReading(key, aad(repo), plain)
        } finally { plain.fill(0) }
        if (ciphertext.size > GITHUB_FILE_BYTES) throw GitHubReadingSyncFailure("加密记录超过 GitHub 文件接口的大小限额。")
        val body = JSONObject().put("message", "Update encrypted Kayo reading data")
            .put("branch", repo.branch).put("content", Base64.encode(ciphertext))
        expected.sha?.let { body.put("sha", it) }
        if (!stillAllowed()) throw GitHubReadingSyncFailure("同步范围已变化，未向 GitHub 写入，请重试。")
        val response = request(fileUrl(repo, read = false), "PUT", body)
        if (!response.isSuccessful) fail(response.code)
        // Only report success for an acknowledged commit and the expected path.
        val reply = try { JSONObject(response.text()) } catch (_: Exception) {
            throw GitHubReadingSyncFailure("GitHub 已响应写入，未能确认提交凭据；请重新读取核对。")
        }
        if (reply.optJSONObject("content")?.optString("path") != GITHUB_FILE ||
            !gitSha.matches(reply.optJSONObject("commit")?.optString("sha").orEmpty()))
            throw GitHubReadingSyncFailure("GitHub 未返回明确的同步提交凭据，请重新读取核对。")
    }
}

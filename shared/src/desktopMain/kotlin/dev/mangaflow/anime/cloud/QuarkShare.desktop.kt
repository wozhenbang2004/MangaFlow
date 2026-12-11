package dev.mangaflow.anime.cloud

import dev.mangaflow.anime.sources.animeHash
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.storage.Preferences
import dev.mangaflow.platform.storage.preferences
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

internal actual val quarkShareClient: QuarkShareClient? by lazy {
    val windows = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
    val wsl = System.getenv("SystemRoot")?.let { File(it, "System32/wsl.exe") }
    if (windows && wsl != null && wsl.isFile) QuarkWsl(wsl) else null
}

private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
private fun JsonObject.child(key: String) = this[key] as? JsonObject ?: JsonObject(emptyMap())

private class Reply(val result: JsonObject) {
    val code = result.text("code").toIntOrNull()
    val data = result.child("data")
    val notice = result.child("notice").text("text").takeIf { it.isNotBlank() }

    fun requireSuccess() {
        check(code == 0) {
            when (code) {
                -104 -> "官方 CLI 未授权当前运行环境，请使用已支持的客户端"
                -1106, -1107 -> "请检查分享有效期和提取码"
                32003 -> "夸克网盘空间不足"
                32004 -> "此文件超过当前账号的大小上限"
                41035, 41014 -> "本次转存数量超过账号权益"
                else -> "夸克官方 CLI 未完成请求，请检查本机授权和目录权限" + (code?.let { "（$it）" } ?: "")
            }
        }
    }
}

/** The mount can lag behind the CLI, including after a restart. Only keep hashes in the journal.
 * Once matching entries appear, pin their identities instead of collecting future unrelated writes.
 * A directory's ETag changes as episodes arrive. Re-open the same folder but recheck individual files.
 */
private class TransferEntries(private val journal: Preferences, receipt: String) {
    private val before = "before.$receipt"
    private val after = "after.$receipt"

    private fun CloudFile.identity() = if (directory) animeHash("dir\u0000$path") else key
    private fun CloudFile.relevant() = directory || isVideo || isSubtitle

    fun snapshot(files: List<CloudFile>) = journal.edit().putStringSet(before,
        files.asSequence().filter { it.relevant() }.map { animeHash(it.name) }.toSet())

    fun discard() = journal.edit().remove(before).remove(after)

    fun candidates(files: List<CloudFile>): List<CloudFile> {
        val previous = journal.getStringSet(after)
        if (previous != null) return files.filter { it.relevant() && it.identity() in previous }
        val baseline = journal.getStringSet(before) ?: return emptyList()
        val pending = files.filter { it.relevant() && animeHash(it.name) !in baseline }
        if (pending.none { it.directory || it.isVideo }) return emptyList()
        journal.edit().putStringSet(after, pending.mapTo(mutableSetOf()) { it.identity() }).remove(before).apply()
        return pending
    }
}

private class QuarkWsl(private val executable: File) : QuarkShareClient {
    private val transfers = Mutex()

    override suspend fun inspect(account: CloudAccount, mount: String, destination: String, cliRoot: String) =
        withContext(Dispatchers.IO) {
            require(account.enabled && !account.kind.nativeApi) { "请启用本人夸克账号的 WebDAV 或 OpenList 挂载" }
            require(mount.startsWith('/') && destination.startsWith('/')) { "请填写挂载根目录和完整转存路径" }
            val base = davPath(mount)
            val folder = davPath(destination)
            require(folder.underRoot(base) && folder.underRoot(account.root)) { "目标目录不在已授权的夸克挂载范围内" }
            val root = cliRoot.trim().trimEnd('/')
            require(root.isEmpty() || root.startsWith('/') && root.none(Char::isISOControl) && ".." !in root.split('/')) {
                "请使用 WSL 中已安装的夸克官方工具目录"
            }
            val info = request(root, listOf("get-user-info"))
            val owner = ownerId(info)
            val installation = info.result.text("installation")
            check(installation.startsWith('/')) { "无法确认官方 CLI 的安装目录" }
            var fid = "0"
            // A path may contain several folders with identical leaf names elsewhere in the drive.
            // Resolve one direct descendant at a time. Never let saveas choose a default location.
            for (name in folder.removePrefix(base).split('/').filter(String::isNotEmpty)) {
                val page = browse(installation, fid, name)
                fid = page.data.text("match")
                check(fid.matches(Regex("[a-zA-Z0-9_-]{1,160}"))) { "未在当前夸克账号找到唯一对应目录，请核对挂载路径" }
            }
            QuarkShareTarget(account, installation, base, fid, owner, folder, info.notice)
        }

    private fun ownerId(reply: Reply): String {
        reply.requireSuccess()
        val id = reply.data.text("user_id")
        check(id.isNotBlank() && id.length <= 128 && id.none(Char::isISOControl)) {
            "官方工具没有提供账号标识，无法核对本人授权"
        }
        return id
    }

    override suspend fun reconcile(context: PlatformContext, account: CloudAccount,
        target: QuarkShareTarget, link: QuarkLink, allowSubmit: Boolean): QuarkShareReceipt = withContext(Dispatchers.IO) {
        transfers.withLock {
            val accounts = driveAccounts(context) ?: throw DriveAuthRequired()
            fun current() {
                check(account.enabled && account == target.account && accounts.accounts.value.any { it == account }) {
                    "挂载账号有变动，请重新确认"
                }
            }
            current()
            val dav = accounts.provider(account.id)
            val journal = preferences(context, "anime_quark_transfers")
            val binding = animeHash(listOf(account.id, account.root, target.mount).joinToString("\u0000"))
            val owner = animeHash(target.owner)
            val boundOwner = journal.getString(binding)
            check(boundOwner == null || boundOwner == owner) { "当前夸克账号与之前确认的挂载不一致，请单独添加账号" }
            val receipt = animeHash(listOf(owner, target.fid, link.id).joinToString("\u0000"))
            val state = journal.getString(receipt)
            val entries = TransferEntries(journal, receipt)
            val root = target.root
            suspend fun verifyOwner(): Reply {
                val info = request(root, listOf("get-user-info"))
                check(ownerId(info) == target.owner) { "当前夸克授权账号已经更换，请重新确认" }
                current()
                return info
            }
            // Rechecking a stale mount is strictly read-only. A lost acknowledgement can be
            // recovered from the official history even before DAV catches up with the changed folder.
            if (!allowSubmit || state == "done" || state == "pending") {
                check(boundOwner == owner && (state == "done" || state == "pending")) {
                    "当前挂载和目录没有已确认的转存记录，请先核对账号及目标目录"
                }
                val ownerInfo = verifyOwner()
                if (state == "pending") {
                    val history = request(root, listOf("get-share-saved-dir", "--url", link.url))
                    if (history.code == -104) history.requireSuccess()
                    verifyOwner()
                    check(history.code == 0 && history.data.text("pdir_fid") == target.fid) {
                        "上次转存结果尚未确认，请稍后重查，未重复提交"
                    }
                    journal.edit().putString(receipt, "done").apply()
                }
                val refreshed = dav.list(target.destination).files
                current()
                return@withLock QuarkShareReceipt(target.destination, reused = true,
                    notice = ownerInfo.notice, files = entries.candidates(refreshed))
            }
            val before = dav.list(target.destination).files
            val directory = browse(root, target.fid)
            val sample = directory.data["sample"] as? JsonArray ?: error("无法核对夸克目录")
            val byName = before.associateBy { it.name }
            check((sample.isEmpty() == before.isEmpty()) && sample.all { raw ->
                val row = raw.jsonObject
                val file = byName[row.text("name")] ?: return@all false
                val size = row.text("size").toLongOrNull()
                file.directory == (row.text("dir") == "true") &&
                    (file.directory || file.size == null || size == null || file.size == size)
            }) { "夸克与挂载目录内容不一致，请核对账号或等待挂载刷新" }
            val history = request(root, listOf("get-share-saved-dir", "--url", link.url))
            if (history.code == -104) history.requireSuccess()
            verifyOwner()
            val inFolder = history.code == 0 && history.data.text("pdir_fid") == target.fid
            if (inFolder) {
                journal.edit().putString(binding, owner).putString(receipt, "done").apply()
                return@withLock QuarkShareReceipt(target.destination, reused = true, notice = history.notice,
                    files = entries.candidates(before))
            }
            val args = buildList {
                add("saveas")
                add("--url"); add(link.url)
                add("--to-pdir-fid"); add(target.fid)
                if (link.passcode.isNotBlank()) { add("--passcode"); add(link.passcode) }
            }
            currentCoroutineContext().ensureActive()
            // FilePreferences.apply is asynchronous. The intent must reach disk before the side effect.
            if (!entries.snapshot(before).putString(binding, owner).putString(receipt, "pending").commit()) {
                entries.discard().remove(receipt).apply()
                error("无法保存转存记录，本次没有提交")
            }
            val saved = request(root, args)
            if (saved.code != 0) {
                // Never re-submit after a timeout, an ambiguous partial transfer or a lost acknowledgement.
                if (saved.code in setOf(-104, -1106, -1107, 32003, 32004, 41035, 41014) &&
                    saved.data.text("task_id").isEmpty()) entries.discard().remove(receipt).apply()
                saved.requireSuccess()
            }
            check(saved.data.text("status") == "2" && saved.data.child("save_as").text("to_pdir_fid") == target.fid) {
                "夸克尚未确认目标目录，未重复转存"
            }
            check(journal.edit().putString(receipt, "done").commit()) {
                "转存已完成，本机记录暂未保存，请稍后重新核对"
            }
            current()
            val refreshed = try { dav.list(target.destination).files }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { emptyList() }
            current()
            QuarkShareReceipt(target.destination, reused = false, notice = saved.notice,
                files = entries.candidates(refreshed))
        }
    }

    private suspend fun browse(root: String, fid: String, name: String? = null): Reply {
        val args = listOf("browse", "--parent-fid", fid) +
            if (name == null) listOf("--page-size", "5") else listOf("--all")
        return request(root, args, name).also { it.requireSuccess() }
    }

    private suspend fun request(root: String, args: List<String>, name: String? = null): Reply {
        val input = buildJsonObject {
            put("root", root)
            put("args", buildJsonArray { args.forEach { add(it) } })
            if (name != null) put("name", name)
        }.toString().encodeToByteArray()
        val process = try {
            ProcessBuilder(executable.absolutePath, "--exec", "node", "-e", QUARK_RUNNER)
                .redirectError(ProcessBuilder.Redirect.DISCARD).start()
        } catch (_: IOException) { error("无法启动 WSL，请确认已安装官方夸克工具和 Node.js") }
        try {
            process.outputStream.use { it.write(input) }
            val timeout = if (args.first() == "saveas") 930_000L else 75_000L
            val output = coroutineScope {
                val reader = async(Dispatchers.IO) { process.inputStream.use { it.readNBytes(64 * 1024) } }
                try {
                    val finished = withTimeoutOrNull(timeout) {
                        while (!process.waitFor(200, TimeUnit.MILLISECONDS)) currentCoroutineContext().ensureActive()
                        true
                    }
                    check(finished == true) { "夸克工具没有及时返回，请稍后核对转存记录" }
                    reader.await()
                } finally {
                    if (process.isAlive) process.destroyForcibly()
                }
            }
            val response = runCatching { Json.parseToJsonElement(output.decodeToString()).jsonObject }.getOrNull()
            check(response != null) { "请在默认 WSL 中安装夸克官方 CLI、完成本人授权并确认环境受支持" }
            return Reply(response)
        } catch (_: IOException) { error("夸克工具未返回有效结果，请检查 WSL 和官方授权") }
        finally {
            input.fill(0)
            if (process.isAlive) process.destroyForcibly()
            process.inputStream.close()
        }
    }
}

// The official WSL package uses a Node entrypoint and JSONL output. Pass arguments over stdin to
// that entrypoint in memory. Neither the OS command line nor a shell receives a link or passcode.
// Keep browse artifacts in a private per-request directory. Only a direct folder ID or at most
// five visible names leave WSL. No token files, login exports or private service APIs are used.
// Reference: quark-clouddrive/quarkclouddrive_offical, references/file-ops.md and file-saveas.md.
private val QUARK_RUNNER = """
const fs = require('node:fs'), path = require('node:path'), os = require('node:os');
const {spawnSync} = require('node:child_process');
const request = JSON.parse(fs.readFileSync(0, 'utf8'));
const roots = request.root ? [request.root] : [
    '.quarkclouddrive', '.agents/skills/quarkclouddrive', '.codex/skills/quarkclouddrive',
    '.claude/skills/quarkclouddrive', '.openclaw/skills/quarkclouddrive'
].map(p => path.join(os.homedir(), p));
const root = roots.find(dir => {
    const descriptor = path.join(dir,'SKILL.md');
    return fs.existsSync(path.join(dir,'scripts/quark-drive.cjs')) && fs.existsSync(descriptor) &&
        fs.readFileSync(descriptor,'utf8').includes('quarkclouddrive_816db00f');
});
if (!root) process.exit(1);
const entry = path.join(root,'scripts/quark-drive.cjs');
const args = request.args;
const dir = fs.mkdtempSync(path.join(os.tmpdir(),'mangaflow-quark-'));
function launch() {
    const input = JSON.parse(require('node:fs').readFileSync(0,'utf8'));
    process.argv = [process.execPath, input.entry, ...input.args];
    require('node:module').runMain(input.entry);
}
async function run() {
    if (args[0] === 'browse') args.push('--task-dir',dir);
    const child = spawnSync(process.execPath, ['-e','(' + launch.toString() + ')()'], {
        cwd:dir, input: JSON.stringify({entry,args}), encoding:'utf8', maxBuffer:1024*1024,
        timeout:args[0] === 'saveas' ? 915000 : 65000, stdio:['pipe','pipe','ignore']
    });
    if (child.error) throw child.error;
    let result;
    for (const line of child.stdout.split(/\r?\n/)) {
        if (!line.trim()) continue;
        const row = JSON.parse(line);
        if (row.type === 'result' && (row.action === args[0] || row.action === 'runtime')) result = row;
    }
    if (!result || (child.status !== 0 && result.code === 0)) throw Error('No confirmation');
    let data = result.data || {};
    if (args[0] === 'browse' && result.code === 0) {
        const artifact = fs.realpathSync(data.file_path);
        if (!artifact.startsWith(fs.realpathSync(dir) + path.sep) || !artifact.endsWith('.jsonl')) throw Error('Folder');
        const rows = require('node:readline').createInterface({input:fs.createReadStream(artifact),crlfDelay:Infinity});
        const sample = [], matches = new Set();
        for await (const line of rows) {
            if (!line.trim()) continue;
            const row = JSON.parse(line);
            const folder = row.category === 0 || String(row.file_type) === '0';
            if (request.name && folder && row.filename === request.name && row.fid) matches.add(row.fid);
            if (!request.name && sample.length < 5) sample.push({name:row.filename,dir:folder,size:row.size});
        }
        data = {sample,match:matches.size === 1 ? [...matches][0] : null};
    }
    // Preserve only identifiers required for reconciliation. Avoid forwarding unrelated profile,
    // storage, share link or authentication fields in the CLI response.
    if (args[0] === 'get-user-info') {
        const identities = [data,data.user_info,data.userInfo,data.user].filter(Boolean);
        const id = identities.map(user => user.user_id ?? user.userId ?? user.uid)
            .find(value => (typeof value === 'string' && value.length) || Number.isSafeInteger(value));
        data = {user_id:id};
    } else if (args[0] === 'get-share-saved-dir') {
        data = {pdir_fid:data.pdir_fid};
    } else if (args[0] === 'saveas') {
        data = {task_id:data.task_id,status:data.status,save_as:{to_pdir_fid:data.save_as?.to_pdir_fid}};
    } else if (result.code !== 0) data = {};
    const output = JSON.stringify({code:result.code,data,installation:fs.realpathSync(root),notice:result.notice});
    if (Buffer.byteLength(output)>60000) throw Error('Response');
    process.stdout.write(output);
}
run().catch(() => { process.exitCode=1; }).finally(() => fs.rmSync(dir,{recursive:true,force:true}));
""".trimIndent()

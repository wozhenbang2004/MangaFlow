package dev.mangaflow.galgame

import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.sha256

internal enum class GalExitBackup { NONE, SAVED, FAILED }

/** Local display receipt only. It never increments the lifetime or daily counters. */
internal data class GalPlaySettlement(
    val binding: String, val openedAt: Long, val duration: Long?, val backup: GalExitBackup,
    val interrupted: Boolean = false,
) {
    fun encode(): JSONObject = JSONObject().put("binding", binding).put("opened", openedAt)
        .put("duration", duration).put("backup", backup.name)
        .apply { if (interrupted) put("interrupted", true) }

    val failure: String? get() = when {
        backup != GalExitBackup.FAILED -> null
        duration == null -> "未能确认游戏退出。请退出游戏后手动备份。"
        else -> "请检查存档目录、权限与可用空间后手动备份。"
    }
}

internal fun JSONObject.readGalSettlement(): GalPlaySettlement? {
    val row = optJSONObject("lastSettlement") ?: return null
    val opened = row.optLong("opened").takeIf { it > 0L } ?: return null
    val outcome = GalExitBackup.entries.firstOrNull { it.name == row.optString("backup") } ?: return null
    val duration = row.optLong("duration", -1L).takeIf { it >= 0L }
    if (duration == null && outcome != GalExitBackup.FAILED) return null
    val binding = row.optString("binding").takeIf { it.length == 64 } ?: return null
    return GalPlaySettlement(binding, opened, duration, outcome,
        interrupted = outcome == GalExitBackup.NONE && row.optBoolean("interrupted"))
}

internal fun galEvidenceHash(vararg fields: String) =
    sha256(fields.joinToString("\u0000").encodeToByteArray()).galCloudHex()

internal fun GalGame.settlementBinding(): String {
    val route = resolveGalRunner(this)
    return galEvidenceHash(saveBinding(), engine.name, route.name, androidEdition?.renpyVersion.orEmpty(),
        androidEdition?.htmlEntry.orEmpty(), androidEdition?.htmlIdentity.orEmpty(),
        localeLauncherUri?.takeIf { route == GalRunner.WINDOWS_JAPANESE }.orEmpty())
}

internal fun GalGame.validateSettlement(): GalGame {
    val last = lastSettlement ?: return this
    return if (last.binding == settlementBinding()) this else copy(lastSettlement = null)
}

internal fun GalGame.clearBackupIssue(): GalGame {
    val last = lastSettlement?.takeIf { it.backup == GalExitBackup.FAILED } ?: return this
    return copy(lastSettlement = if (last.duration == null) null else last.copy(backup = GalExitBackup.NONE))
}

/** Same fields as GalEvidenceDevice.session. A late receipt can still settle the existing
 * counters, but it must not present another directory or another core as this version's last run. */
internal fun GalGame.matchesHostEntry(receipt: GalHostReceipt): Boolean {
    val folder = folderUri ?: return false
    if (receipt.gameId != id || (receipt.firstFrameAt ?: receipt.closedAt ?: lastRequestAt) < addedAt) return false
    val route = resolveGalRunner(this)
    val entry = when (route) {
        GalRunner.RENPY -> androidEdition?.renpyVersion ?: return false
        GalRunner.LOCAL_HTML -> galEvidenceHash(androidEdition?.htmlEntry ?: return false, androidEdition?.htmlIdentity ?: return false)
        GalRunner.KIRIKIRI_NATIVE, GalRunner.ONS_NATIVE, GalRunner.KIRIKIRI_WEB -> ""
        else -> return false
    }
    return receipt.directoryBinding == galEvidenceHash(folder, route.name, entry)
}

internal fun GalGame.confirmedHostPlay(receipt: GalHostReceipt, duration: Long): GalPlaySettlement? {
    val opened = receipt.firstFrameAt ?: return null
    if ((receipt.closedAt == null && !receipt.interrupted) || opened < lastOpenedAt || !matchesHostEntry(receipt)) return null
    return GalPlaySettlement(settlementBinding(), opened, duration, GalExitBackup.NONE, receipt.interrupted)
}

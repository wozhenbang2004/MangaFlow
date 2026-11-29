package dev.mangaflow.galgame

import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.secureRandomBytes
import dev.mangaflow.platform.sha256

internal data class GalCloudSaveVersion(val name: String, val uploadedAt: Long, val size: Long?)

internal data class GalCloudSaveListing(val versions: List<GalCloudSaveVersion>, val connection: String)

private val galCloudPairingPattern = Regex("[a-f0-9]{64}")

internal fun normalizedGalCloudPairing(value: String?): String? =
    value?.trim()?.lowercase()?.takeIf(galCloudPairingPattern::matches)

internal fun defaultGalCloudPairing(game: GalGame): String {
    val work = normalizedGalVndbId(game.vndbId)?.let { "vndb:$it" }
        ?: game.bangumiId?.takeIf { it > 0 }?.let { "bangumi:$it" }
        ?: "entry:${game.id}"
    return sha256("kayo-galgame-saves-v1:$work".encodeToByteArray()).galCloudHex()
}

internal fun newGalCloudPairing(): String = secureRandomBytes(32).galCloudHex()

internal fun ByteArray.galCloudHex(): String = joinToString("") { it.toUByte().toString(16).padStart(2, '0') }

internal expect suspend fun listGalCloudSaves(context: PlatformContext, pairing: String): GalCloudSaveListing

internal expect suspend fun uploadGalCloudSave(
    context: PlatformContext, game: GalGame, backupId: String, pairing: String,
)

internal expect suspend fun importGalCloudSave(
    context: PlatformContext, game: GalGame, listing: GalCloudSaveListing, version: GalCloudSaveVersion, pairing: String,
): GalSaveBackup

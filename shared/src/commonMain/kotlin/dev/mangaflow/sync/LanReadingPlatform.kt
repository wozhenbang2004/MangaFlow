package dev.mangaflow.sync

import androidx.compose.runtime.Composable
import dev.mangaflow.platform.PlatformContext
import kotlinx.coroutines.CoroutineScope

internal data class LanReadingDevice(
    val id: String, val name: String, val online: Boolean, val trusted: Boolean, val supportsInvitations: Boolean = false,
)
internal enum class LanReadingDirection { TO_RECEIVER, TO_INVITER, MERGE }

/** Only the connection stage can be retried without a decision about a previous transfer. */
internal data class LanInviteAttempt(val deviceId: String, val message: String, val failed: Boolean = false)

internal data class LanReadingInvitation(
    val session: String,
    val deviceName: String,
    val code: String,
    val incoming: Boolean,
    val direction: LanReadingDirection? = null,
    val accepted: Boolean = false,
)
internal data class LanReadingPairing(
    val session: String, val name: String, val code: String, val confirmedHere: Boolean = false,
)
/** A source/authorization lease is rechecked immediately before handing metadata to the socket. */
internal data class LanReadingDocument(val payload: String, val stillAllowed: () -> Boolean)

internal interface LanReadingTransport {
    val supported: Boolean
    suspend fun identity(): String
    suspend fun start()
    fun stop()
    fun openPairing()
    fun closePairing()
    fun pair(deviceId: String)
    fun confirm(session: String)
    fun reject(session: String)
    fun receiveInvitations(value: Boolean) = Unit
    fun invite(deviceId: String, refresh: Boolean = false) = Unit
    fun answerInvitation(session: String, direction: LanReadingDirection?) = Unit
    fun synchronize(force: Boolean = false)
    suspend fun forget(deviceId: String)
    fun isTrusted(deviceId: String): Boolean
}

internal interface LanReadingTransportListener {
    fun devices(value: List<LanReadingDevice>)
    fun pairing(value: LanReadingPairing?)
    fun pairingOpen(value: Boolean)
    fun activity(deviceId: String?, busy: Boolean, error: String? = null)
    fun synchronized(deviceId: String)
    fun inviteAttempt(value: LanInviteAttempt?)
    fun invitation(value: LanReadingInvitation?)
    fun pushed()
    suspend fun document(deviceId: String): LanReadingDocument
    suspend fun merge(deviceId: String, payload: String): LanReadingDocument
    suspend fun pushDocument(allowed: () -> Boolean): LanReadingDocument
    suspend fun acceptPush(payload: String, allowed: () -> Boolean)
}

internal expect fun createLanReadingTransport(
    context: PlatformContext, scope: CoroutineScope, listener: LanReadingTransportListener,
): LanReadingTransport

@Composable
internal expect fun LanBackgroundReceiveSetting(controller: LanReadingSyncController, state: LanReadingSyncState)

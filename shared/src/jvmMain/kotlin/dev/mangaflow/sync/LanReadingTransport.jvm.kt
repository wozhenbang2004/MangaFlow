package dev.mangaflow.sync

import dev.mangaflow.APP_DISPLAY_NAME
import dev.mangaflow.json.JSONArray
import dev.mangaflow.json.JSONObject
import dev.mangaflow.platform.PlatformContext
import dev.mangaflow.platform.storage.preferences
import dev.mangaflow.platform.storage.readSecret
import dev.mangaflow.platform.storage.writeSecret
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.BindException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.UUID
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate

internal data class LanLocalAddress(
    val address: Inet4Address, val prefix: Int, val interfaceName: String,
    val bind: (Socket) -> Unit,
) {
    fun contains(destination: Inet4Address): Boolean {
        if (prefix !in 1..32 || destination.isAnyLocalAddress || destination.isLoopbackAddress || destination.isMulticastAddress)
            return false
        val source = address.address
        val target = destination.address
        var remaining = prefix
        for (index in source.indices) {
            if (remaining <= 0) return true
            val bits = minOf(8, remaining)
            val mask = (255 shl (8 - bits)) and 255
            if ((source[index].toInt() and mask) != (target[index].toInt() and mask)) return false
            remaining -= bits
        }
        return true
    }
}

internal data class LanReadingEndpoint(
    val id: String, val name: String, val address: Inet4Address, val port: Int, val supportsInvitations: Boolean = false,
) {
    val key: String get() = "$id@${address.hostAddress}:$port"
}

internal interface LanServiceDiscovery : AutoCloseable {
    fun start(port: Int, id: String, name: String, found: (LanReadingEndpoint) -> Unit, lost: (String) -> Unit,
        failed: (String) -> Unit)
}

/** TLS is provided by JSSE/Android; OkHttp TLS supplies the persisted self-signed device identity. */
internal class JvmLanReadingTransport(
    private val context: PlatformContext,
    private val owner: CoroutineScope,
    private val listener: LanReadingTransportListener,
    deviceName: String,
    private val localAddresses: () -> List<LanLocalAddress>,
    private val newDiscovery: () -> LanServiceDiscovery,
) : LanReadingTransport {
    override val supported = true
    private val name = cleanName(deviceName)
    private val disk = preferences(context, "mangaflow_lan_reading_peers")
    private val initialization = Mutex()
    private val trustChanges = Mutex()
    private val guard = Any()
    private val random = SecureRandom()
    @Volatile private var certificate: HeldCertificate? = null
    @Volatile private var ownId = ""
    @Volatile private var trusted: Map<String, String> = emptyMap()
    @Volatile private var runtime: CoroutineScope? = null
    @Volatile private var generation = 0L
    @Volatile private var pairingUntil = 0L
    @Volatile private var discoveryFailed = false
    @Volatile private var acceptingInvitations = false
    private var lastListeningPort = 0
    private var discovery: LanServiceDiscovery? = null
    private val sockets = mutableMapOf<Closeable, String?>()
    private val endpoints = linkedMapOf<String, LanReadingEndpoint>()
    private val outgoing = mutableSetOf<String>()
    private val retries = mutableMapOf<String, Pair<Int, Long>>()
    private var pending: PendingPairing? = null
    private var pendingInvitation: PendingInvitation? = null
    private var lastIncomingInvitationAt: Long? = null

    override suspend fun identity(): String = initialization.withLock {
        if (certificate == null) {
            val saved = readSecret(context, "lan-reading-identity-v1")
            val held = if (saved == null) {
                val now = System.currentTimeMillis()
                HeldCertificate.Builder().commonName("MangaFlow LAN")
                    .validityInterval(now - 86_400_000L, now + 10L * 365 * 86_400_000L).ecdsa256().build().also {
                        writeSecret(context, "lan-reading-identity-v1", it.certificatePem() + it.privateKeyPkcs8Pem())
                    }
            } else HeldCertificate.decode(saved)
            held.certificate.checkValidity()
            val encodedPeers = disk.getString("peers", "[]") ?: "[]"
            val rows = JSONArray(encodedPeers)
            val peers = linkedMapOf<String, String>()
            for (index in 0 until rows.length()) {
                val row = rows.getJSONObject(index)
                val id = row.getString("id")
                require(ID.matches(id) && id !in peers) { "已配对设备的记录损坏，请检查本机存储。" }
                peers[id] = cleanName(row.getString("name"))
            }
            ownId = fingerprint(held.certificate)
            trusted = peers - ownId
            certificate = held
            publishDevices()
        }
        ownId
    }

    override suspend fun start() {
        identity()
        if (runtime != null) return
        val scope = CoroutineScope(owner.coroutineContext + SupervisorJob(owner.coroutineContext[Job]) + Dispatchers.IO)
        val ticket = synchronized(guard) { generation++; runtime = scope; generation }
        try {
            val server = sslContext { id -> isTrusted(id) || pairingAllowed() || acceptingInvitations }.serverSocketFactory
                .createServerSocket() as SSLServerSocket
            own(server, null, ticket)
            server.reuseAddress = true
            server.needClientAuth = true
            server.enabledProtocols = server.supportedProtocols.filter { it == "TLSv1.3" || it == "TLSv1.2" }.toTypedArray()
            val anyIpv4 = InetAddress.getByName("0.0.0.0")
            // Reuse the port across foreground changes so an already discovered address stays usable.
            try {
                server.bind(InetSocketAddress(anyIpv4, lastListeningPort))
            } catch (inUse: BindException) {
                if (lastListeningPort == 0) throw inUse
                server.bind(InetSocketAddress(anyIpv4, 0))
            }
            lastListeningPort = server.localPort
            server.soTimeout = 1000
            startDiscovery(server.localPort, ticket)
            val admission = Semaphore(4)
            scope.launch {
                while (isActive && active(ticket)) {
                    val socket = try { server.accept() as SSLSocket }
                    catch (_: SocketTimeoutException) { continue }
                    catch (failure: Exception) {
                        if (active(ticket)) listener.activity(null, false, "局域网连接已中断，重新启用同步后可恢复。")
                        break
                    }
                    if (!onPhysicalLan(socket) || !admission.tryAcquire()) { socket.close(); continue }
                    if (!active(ticket)) { socket.close(); admission.release(); break }
                    own(socket, null, ticket)
                    scope.launch {
                        try { serve(socket, ticket) }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) {
                            val peer = synchronized(guard) { sockets[socket] }
                            if (active(ticket) && peer != null && isTrusted(peer))
                                listener.activity(peer, false, readableFailure(failure))
                        } finally { release(socket) }
                    }.invokeOnCompletion { release(socket); admission.release() }
                }
            }
            scope.launch {
                var network = networkKey()
                while (isActive && active(ticket)) {
                    delay(15_000L)
                    if (pairingUntil > 0L && !pairingAllowed()) closePairing()
                    val now = networkKey()
                    if (now != network || discoveryFailed) {
                        network = now
                        restartDiscovery(server.localPort, ticket)
                    }
                    synchronize()
                }
            }
        } catch (failure: Exception) { stop(); throw failure }
    }

    override fun stop() {
        val closing = synchronized(guard) {
            generation++
            runtime?.cancel()
            runtime = null
            pending?.approval?.complete(false)
            pending = null
            pendingInvitation?.choice?.complete(null)
            pendingInvitation?.confirmation?.complete(false)
            pendingInvitation = null
            pairingUntil = 0L
            endpoints.clear()
            outgoing.clear()
            retries.clear()
            sockets.keys.toList().also { sockets.clear() }
        }
        discovery?.let { runCatching { it.close() } }
        discovery = null
        closing.forEach { runCatching { it.close() } }
        listener.pairing(null)
        listener.invitation(null)
        listener.pairingOpen(false)
        publishDevices()
    }

    override fun openPairing() {
        if (runtime == null) return
        pairingUntil = System.currentTimeMillis() + PAIRING_MILLIS
        listener.pairingOpen(true)
    }

    override fun closePairing() {
        pairingUntil = 0L
        val cancelled = synchronized(guard) { pending?.also { it.approval.complete(false) } }
        cancelled?.let { runCatching { it.socket.close() } }
        listener.pairingOpen(false)
    }

    override fun pair(deviceId: String) {
        val endpoint = endpoint(deviceId) ?: return listener.activity(deviceId, false, "设备已离开当前局域网。")
        if (isTrusted(deviceId)) { queueSync(endpoint, force = true); return }
        openPairing()
        launchConnection(endpoint, pairing = true, force = true)
    }

    override fun receiveInvitations(value: Boolean) {
        acceptingInvitations = value
        if (value) return
        val request = synchronized(guard) {
            pendingInvitation?.also {
                it.choice.complete(null)
                it.confirmation.complete(false)
            }
        }
        request?.let { runCatching { it.socket.close() } }
    }

    override fun invite(deviceId: String) {
        val endpoint = endpoint(deviceId, inviting = true)
            ?: return listener.activity(deviceId, false, "这台设备暂时无法接收同步邀请。")
        launchConnection(endpoint, pairing = false, force = true, invitation = true)
    }

    override fun answerInvitation(session: String, direction: LanReadingDirection?) {
        val closing = synchronized(guard) {
            val request = pendingInvitation?.takeIf { it.view.session == session } ?: return
            if (request.view.incoming && acceptingInvitations) {
                if (request.choice.complete(direction) && direction != null) {
                    request.view = request.view.copy(direction = direction, accepted = true)
                    listener.invitation(request.view)
                }
                null
            } else if (!request.view.incoming && direction != null && request.view.direction == direction) {
                if (request.confirmation.complete(true)) {
                    request.view = request.view.copy(accepted = true)
                    listener.invitation(request.view)
                }
                null
            } else if (direction == null) {
                request.confirmation.complete(false)
                request.socket
            } else null
        }
        closing?.let { runCatching { it.close() } }
    }

    override fun confirm(session: String) {
        synchronized(guard) { pending?.takeIf { it.session == session }?.let { pairing ->
            pairing.approval.complete(true)
            listener.pairing(pairing.view.copy(confirmedHere = true))
        } }
    }

    override fun reject(session: String) {
        val cancelled = synchronized(guard) {
            pending?.takeIf { it.session == session }?.also { it.approval.complete(false) }
        }
        cancelled?.let { runCatching { it.socket.close() } }
    }

    override fun synchronize(force: Boolean) {
        if (runtime == null) return
        val discovered = synchronized(guard) { endpoints.values.map { it.id }.distinct() }
        discovered.filter(::isTrusted).forEach { id -> endpoint(id)?.let { queueSync(it, force = force) } }
    }

    override suspend fun forget(deviceId: String) = trustChanges.withLock {
        val next = trusted - deviceId
        persistPeers(next)
        trusted = next
        val closing = synchronized(guard) { sockets.filterValues { it == deviceId }.keys.toList() }
        closing.forEach { runCatching { it.close() } }
        publishDevices()
    }

    override fun isTrusted(deviceId: String): Boolean = deviceId in trusted

    private fun queueSync(endpoint: LanReadingEndpoint, force: Boolean) {
        if (isTrusted(endpoint.id) && synchronized(guard) { pendingInvitation?.deviceId != endpoint.id })
            launchConnection(endpoint, pairing = false, force = force)
    }

    private fun launchConnection(endpoint: LanReadingEndpoint, pairing: Boolean, force: Boolean, invitation: Boolean = false) {
        val scope = runtime ?: return
        val ticket = generation
        val admitted = synchronized(guard) {
            if (!active(ticket) || endpoint.id in outgoing || !force && (retries[endpoint.id]?.second ?: 0L) > System.currentTimeMillis()) false
            else { outgoing += endpoint.id; true }
        }
        if (!admitted) return
        listener.activity(endpoint.id, true)
        scope.launch {
            try {
                connect(endpoint, pairing, invitation, ticket)
                synchronized(guard) { if (active(ticket)) retries.remove(endpoint.id) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                if (active(ticket)) {
                    synchronized(guard) {
                        val count = ((retries[endpoint.id]?.first ?: 0) + 1).coerceAtMost(6)
                        retries[endpoint.id] = count to (System.currentTimeMillis() + minOf(60_000L, 1000L shl count))
                    }
                    val error = if ((pairing || invitation) && failure is SocketTimeoutException)
                        "等待配对响应超时，请重新发起配对。"
                    else readableFailure(failure)
                    listener.activity(endpoint.id, false, error)
                }
            } finally {
                synchronized(guard) { if (active(ticket)) outgoing.remove(endpoint.id) }
                if (active(ticket)) listener.activity(endpoint.id, synchronized(guard) { outgoing.isNotEmpty() })
            }
        }
    }

    private suspend fun connect(endpoint: LanReadingEndpoint, pairing: Boolean, invitation: Boolean, ticket: Long) {
        check(active(ticket)) { "局域网同步已暂停。" }
        val physical = route(endpoint.address) ?: error("该设备已不在当前可达的物理局域网。")
        val raw = own(Socket(Proxy.NO_PROXY), endpoint.id, ticket)
        var secure: SSLSocket? = null
        try {
            try {
                physical.bind(raw)
                raw.connect(InetSocketAddress(endpoint.address, endpoint.port), 8_000)
            } catch (failure: IOException) {
                throw LanConnectionFailure("已发现「${cleanName(endpoint.name)}」，但无法连接其局域网端口。请确认两台设备所在的网络允许互访。", failure)
            }
            raw.soTimeout = 15_000
            secure = sslContext { id -> id == endpoint.id && (invitation || pairing && pairingAllowed() || isTrusted(id)) }
                .socketFactory.createSocket(raw, endpoint.address.hostAddress, endpoint.port, true) as SSLSocket
            own(secure, endpoint.id, ticket)
            secure.useClientMode = true
            secure.enabledProtocols = secure.supportedProtocols.filter { it == "TLSv1.3" || it == "TLSv1.2" }.toTypedArray()
            secure.soTimeout = 15_000
            secure.startHandshake()
            check(peerId(secure) == endpoint.id && active(ticket) && onPhysicalLan(secure)) { "对端设备身份或局域网已改变。" }
            if (invitation) {
                val clientNonce = nonce()
                send(secure, JSONObject().put("op", "invite").put("version", 1).put("name", name).put("nonce", clientNonce).toString())
                val answer = JSONObject(receive(secure, HELLO_BYTES))
                check(answer.getString("op") == "invite-hello" && answer.getInt("version") == 1)
                exchangeInvitation(secure, endpoint.id, cleanName(answer.getString("name")), clientNonce,
                    checkedNonce(answer.getString("nonce")), incoming = false, ticket = ticket)
            } else if (pairing) {
                val nonce = nonce()
                send(secure, JSONObject().put("op", "pair").put("version", 1).put("name", name).put("nonce", nonce).toString())
                val answer = JSONObject(receive(secure, HELLO_BYTES))
                check(answer.getString("op") == "pair-hello" && answer.getInt("version") == 1)
                finishPairing(secure, endpoint.id, cleanName(answer.getString("name")), nonce,
                    checkedNonce(answer.getString("nonce")), client = true, ticket = ticket)
            } else {
                check(isTrusted(endpoint.id)) { "此设备的配对已移除。" }
                send(secure, JSONObject().put("op", "sync").put("version", 1).toString())
                exchangeReading(secure, endpoint.id, ticket, incoming = false)
            }
        } finally { secure?.let(::release); release(raw) }
    }

    private suspend fun serve(socket: SSLSocket, ticket: Long) {
        socket.soTimeout = 15_000
        socket.useClientMode = false
        socket.needClientAuth = true
        socket.startHandshake()
        val id = peerId(socket)
        synchronized(guard) { if (sockets.containsKey(socket)) sockets[socket] = id }
        check(active(ticket) && onPhysicalLan(socket))
        val hello = JSONObject(receive(socket, HELLO_BYTES))
        require(hello.getInt("version") == 1) { "两台设备上的 $APP_DISPLAY_NAME 使用了不同的局域网协议版本。" }
        when (hello.getString("op")) {
            "invite" -> {
                check(acceptingInvitations) { "对端暂时未开启邀请接收。" }
                val serverNonce = nonce()
                exchangeInvitation(socket, id, cleanName(hello.getString("name")), checkedNonce(hello.getString("nonce")),
                    serverNonce, incoming = true, ticket = ticket)
            }
            "pair" -> {
                check(pairingAllowed()) { "请先在另一台设备打开添加设备。" }
                val clientNonce = checkedNonce(hello.getString("nonce"))
                val serverNonce = nonce()
                send(socket, JSONObject().put("op", "pair-hello").put("version", 1).put("name", name)
                    .put("nonce", serverNonce).toString())
                finishPairing(socket, id, cleanName(hello.getString("name")), clientNonce, serverNonce,
                    client = false, ticket = ticket)
            }
            "sync" -> {
                check(isTrusted(id)) { "请先在两台设备确认配对。" }
                exchangeReading(socket, id, ticket, incoming = true)
            }
            else -> error("不支持的局域网请求。")
        }
    }

    private suspend fun exchangeReading(socket: SSLSocket, id: String, ticket: Long, incoming: Boolean) {
        fun allowed() = active(ticket) && isTrusted(id) && onPhysicalLan(socket)
        if (incoming) {
            val document = receive(socket, LanReadingCodec.MAX_BYTES)
            check(allowed())
            val response = listener.merge(id, document)
            check(allowed() && response.stillAllowed())
            send(socket, response.payload)
            check(JSONObject(receive(socket, HELLO_BYTES)).getString("op") == "ack" && allowed())
        } else {
            val document = listener.document(id)
            check(allowed() && document.stillAllowed())
            send(socket, document.payload)
            val response = receive(socket, LanReadingCodec.MAX_BYTES)
            check(allowed())
            listener.merge(id, response)
            check(allowed())
            send(socket, JSONObject().put("op", "ack").toString())
        }
        listener.synchronized(id)
    }

    private suspend fun exchangeInvitation(socket: SSLSocket, id: String, remoteName: String, clientNonce: String,
        serverNonce: String, incoming: Boolean, ticket: Long) {
        val clientId = if (incoming) id else ownId
        val serverId = if (incoming) ownId else id
        val code = digest("mangaflow-lan-invite-v1\n$clientId\n$serverId\n$clientNonce\n$serverNonce".toByteArray())
            .take(32).uppercase().chunked(4).joinToString(" ")
        val request = PendingInvitation(socket, id, LanReadingInvitation(UUID.randomUUID().toString(), remoteName, code, incoming))
        synchronized(guard) {
            check(active(ticket) && pendingInvitation == null && pending == null) { "已有局域网请求正在处理。" }
            if (incoming) {
                val now = System.nanoTime()
                check(acceptingInvitations && lastIncomingInvitationAt?.let { now - it < 8_000_000_000L } != true) {
                    "对端暂时无法接收新的邀请。"
                }
                lastIncomingInvitationAt = now
            }
            pendingInvitation = request
        }
        fun allowed() = active(ticket) && !socket.isClosed && (!incoming || acceptingInvitations) &&
            synchronized(guard) { pendingInvitation === request } && onPhysicalLan(socket)
        try {
            check(allowed()) { "局域网邀请已取消。" }
            socket.soTimeout = PAIRING_MILLIS.toInt()
            if (incoming) send(socket, JSONObject().put("op", "invite-hello").put("version", 1)
                .put("name", name).put("nonce", serverNonce).toString())
            synchronized(guard) {
                check(active(ticket) && pendingInvitation === request && (!incoming || acceptingInvitations)) {
                    "局域网邀请已取消。"
                }
                listener.invitation(request.view)
            }
            val direction = if (incoming) {
                chooseIncomingDirection(request, ::allowed) ?: return
            } else {
                val choice = JSONObject(receive(socket, HELLO_BYTES))
                require(choice.getString("op") == "invite-choice")
                val directionName = choice.getString("direction")
                check(directionName.isNotEmpty()) { "对方拒绝了邀请或邀请已过期。" }
                LanReadingDirection.valueOf(directionName)
            }
            check(allowed()) { "局域网邀请已取消。" }
            if (!incoming) {
                val approved = if (isTrusted(id)) true else {
                    synchronized(guard) {
                        check(active(ticket) && pendingInvitation === request) { "局域网邀请已取消。" }
                        request.view = request.view.copy(direction = direction)
                        listener.invitation(request.view)
                    }
                    withTimeoutOrNull(PAIRING_MILLIS) { request.confirmation.await() } == true
                }
                check(allowed()) { "局域网邀请已取消。" }
                send(socket, JSONObject().put("op", "invite-confirm").put("direction", direction.name)
                    .put("approved", approved).toString())
                check(approved) { "邀请确认已超时。" }
            }
            check(allowed()) { "局域网邀请已取消。" }
            socket.soTimeout = 30_000
            if (direction == LanReadingDirection.MERGE) {
                send(socket, JSONObject().put("op", "invite-ready").toString())
                check(JSONObject(receive(socket, HELLO_BYTES)).getString("op") == "invite-ready")
                val alreadyTrusted = isTrusted(id)
                saveTrustedPeer(id, remoteName, ::allowed)
                try {
                    send(socket, JSONObject().put("op", "pair-ready").toString())
                    check(JSONObject(receive(socket, HELLO_BYTES)).getString("op") == "pair-ready" && allowed())
                } catch (failure: Exception) {
                    if (!alreadyTrusted) withContext(NonCancellable) {
                        runCatching { forget(id) }.exceptionOrNull()?.let(failure::addSuppressed)
                    }
                    throw failure
                }
                publishDevices()
                exchangeReading(socket, id, ticket, incoming)
                return
            }
            val sending = if (incoming) direction == LanReadingDirection.TO_INVITER
                else direction == LanReadingDirection.TO_RECEIVER
            if (sending) {
                val document = listener.pushDocument(::allowed)
                check(allowed() && document.stillAllowed()) { "推送邀请或同步范围已改变。" }
                send(socket, document.payload)
                check(JSONObject(receive(socket, HELLO_BYTES)).getString("op") == "push-ack" && allowed())
            } else {
                val document = receive(socket, LanReadingCodec.MAX_BYTES)
                check(allowed()) { "局域网邀请已取消。" }
                listener.acceptPush(document, ::allowed)
                check(allowed()) { "局域网邀请已取消。" }
                send(socket, JSONObject().put("op", "push-ack").toString())
            }
            listener.pushed()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (incoming && allowed()) listener.activity(id, false, readableFailure(failure))
            throw failure
        } finally {
            synchronized(guard) {
                if (pendingInvitation === request) {
                    pendingInvitation = null
                    listener.invitation(null)
                }
            }
        }
    }

    private suspend fun chooseIncomingDirection(request: PendingInvitation, allowed: () -> Boolean): LanReadingDirection? =
        coroutineScope {
            val socket = request.socket
            // This is the only reader until invite-confirm arrives. An EOF also ends the pending UI.
            val confirmation = async { JSONObject(receive(socket, HELLO_BYTES)) }
            try {
                val direction = withTimeoutOrNull(PAIRING_MILLIS) {
                    select {
                        confirmation.onAwait { error("邀请方在选择方向前发送了确认。") }
                        request.choice.onAwait { it }
                    }
                }
                check(allowed()) { "局域网邀请已取消。" }
                send(socket, JSONObject().put("op", "invite-choice").put("direction", direction?.name.orEmpty()).toString())
                if (direction == null) return@coroutineScope null
                val receipt = confirmation.await()
                require(receipt.getString("op") == "invite-confirm" &&
                    receipt.getString("direction") == direction.name && receipt.getBoolean("approved")) {
                    "邀请方未确认这次传输。"
                }
                direction
            } finally {
                if (!confirmation.isCompleted) {
                    runCatching { socket.close() }
                    confirmation.cancel()
                }
            }
        }

    private suspend fun finishPairing(socket: SSLSocket, id: String, remoteName: String, clientNonce: String,
        serverNonce: String, client: Boolean, ticket: Long) {
        val clientId = if (client) ownId else id
        val serverId = if (client) id else ownId
        val code = digest("mangaflow-lan-pair-v1\n$clientId\n$serverId\n$clientNonce\n$serverNonce".toByteArray())
            .take(32).uppercase().chunked(4).joinToString(" ")
        val request = PendingPairing(UUID.randomUUID().toString(), remoteName, code, socket)
        synchronized(guard) {
            check(pending == null && pendingInvitation == null && pairingAllowed()) { "已有配对请求，请先处理当前请求。" }
            pending = request
        }
        listener.pairing(request.view)
        try {
            socket.soTimeout = PAIRING_MILLIS.toInt()
            val approved = withTimeout(PAIRING_MILLIS) { request.approval.await() }
            send(socket, JSONObject().put("op", "pair-confirm").put("approved", approved).toString())
            check(approved && active(ticket)) { "配对已取消。" }
            val confirmation = JSONObject(receive(socket, HELLO_BYTES))
            check(confirmation.getString("op") == "pair-confirm" && confirmation.getBoolean("approved")) { "另一台设备取消了配对。" }
            check(active(ticket) && onPhysicalLan(socket)) { "局域网已变化，请重新配对。" }
            saveTrustedPeer(id, remoteName) {
                active(ticket) && pairingAllowed() && !socket.isClosed && synchronized(guard) { pending === request }
            }
            send(socket, JSONObject().put("op", "pair-ready").toString())
            check(JSONObject(receive(socket, HELLO_BYTES)).getString("op") == "pair-ready")
            pairingUntil = 0L
            listener.pairingOpen(false)
            publishDevices()
            runtime?.launch { delay(250L); endpoint(id)?.let { queueSync(it, force = true) } }
        } finally {
            val removed = synchronized(guard) { if (pending === request) { pending = null; true } else false }
            if (removed) listener.pairing(null)
        }
    }

    private suspend fun saveTrustedPeer(id: String, remoteName: String, allowed: () -> Boolean) = trustChanges.withLock {
        check(allowed()) { "配对已取消。" }
        val next = trusted + (id to remoteName)
        persistPeers(next)
        trusted = next
    }

    private fun sslContext(accept: (String) -> Boolean): SSLContext {
        val held = certificate ?: error("设备身份尚未准备好。")
        val keyManager = HandshakeCertificates.Builder().heldCertificate(held).build().keyManager
        val pins = object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = checkChain(chain)
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = checkChain(chain)
            private fun checkChain(chain: Array<out X509Certificate>?) {
                if (chain == null || chain.size != 1) throw CertificateException("设备证书格式不正确。")
                val leaf = chain[0]
                leaf.checkValidity()
                leaf.verify(leaf.publicKey)
                if (!accept(fingerprint(leaf))) throw CertificateException("此设备尚未配对，或设备证书已改变。")
            }
        }
        return SSLContext.getInstance("TLS").apply { init(arrayOf(keyManager), arrayOf<TrustManager>(pins), random) }
    }

    private fun peerId(socket: SSLSocket) = fingerprint(socket.session.peerCertificates.single() as X509Certificate)
    private fun active(ticket: Long) = runtime != null && generation == ticket
    private fun pairingAllowed() = runtime != null && System.currentTimeMillis() < pairingUntil
    private fun route(address: Inet4Address) = localAddresses().firstOrNull { it.contains(address) }
    private fun onPhysicalLan(socket: Socket): Boolean {
        val remote = socket.inetAddress as? Inet4Address ?: return false
        return localAddresses().any { it.address == socket.localAddress && it.contains(remote) }
    }
    private fun networkKey() = localAddresses().map { "${it.interfaceName}:${it.address.hostAddress}/${it.prefix}" }.sorted().joinToString("|")
    private fun endpoint(id: String, inviting: Boolean = false) = synchronized(guard) {
        endpoints.values.firstOrNull { it.id == id && (!inviting || it.supportsInvitations) && route(it.address) != null }
    }

    private fun startDiscovery(port: Int, ticket: Long) {
        val next = newDiscovery()
        synchronized(guard) {
            if (!active(ticket)) { next.close(); return }
            discovery = next
            discoveryFailed = false
        }
        next.start(port, ownId, name, found = { endpoint ->
            if (active(ticket) && endpoint.id != ownId && ID.matches(endpoint.id) && endpoint.port in 1..65535 && route(endpoint.address) != null) {
                synchronized(guard) {
                    if (active(ticket) && (endpoint.key in endpoints || endpoints.size < 128))
                        endpoints[endpoint.key] = endpoint.copy(name = cleanName(endpoint.name))
                }
                publishDevices()
                if (isTrusted(endpoint.id)) queueSync(endpoint, force = false)
            }
        }, lost = { key ->
            if (active(ticket)) { synchronized(guard) { endpoints.remove(key) }; publishDevices() }
        }, failed = { error -> if (active(ticket)) {
            discoveryFailed = true
            listener.activity(null, false, error)
        } })
        if (!active(ticket)) next.close()
    }

    private fun restartDiscovery(port: Int, ticket: Long) {
        discovery?.let { runCatching { it.close() } }
        synchronized(guard) { endpoints.clear(); retries.clear(); pending?.approval?.complete(false) }
        publishDevices()
        if (active(ticket)) runCatching { startDiscovery(port, ticket) }
            .onFailure {
                discoveryFailed = true
                listener.activity(null, false, "当前网络无法发现设备，将在网络恢复后重试。")
            }
    }

    private fun publishDevices() {
        val found = synchronized(guard) { endpoints.values.groupBy { it.id } }
        val devices = (trusted.keys + found.keys).map { id ->
            val reachable = found[id].orEmpty().filter { route(it.address) != null }
            LanReadingDevice(id, trusted[id] ?: found.getValue(id).first().name, reachable.isNotEmpty(),
                id in trusted, reachable.any { it.supportsInvitations })
        }.sortedWith(compareByDescending<LanReadingDevice> { it.trusted }.thenByDescending { it.online }.thenBy { it.name })
        listener.devices(devices)
    }

    private fun persistPeers(peers: Map<String, String>) {
        val json = JSONArray(peers.entries.sortedBy { it.key }.map { JSONObject().put("id", it.key).put("name", it.value) }).toString()
        check(disk.edit().putString("peers", json).commit()) { "无法保存设备配对，请检查存储空间。" }
    }

    private fun <T : Closeable> own(socket: T, id: String?, ticket: Long): T {
        val accepted = synchronized(guard) {
            if (active(ticket)) { sockets[socket] = id; true } else false
        }
        if (!accepted) { runCatching { socket.close() }; error("局域网同步已暂停。") }
        return socket
    }
    private fun release(socket: Closeable) { synchronized(guard) { sockets.remove(socket) }; runCatching { socket.close() } }
    private fun nonce() = ByteArray(32).also(random::nextBytes).let { Base64.getEncoder().encodeToString(it) }
    private fun checkedNonce(value: String): String {
        require(value.length == 44 && Base64.getDecoder().decode(value).size == 32) { "配对挑战无效。" }
        return value
    }

    private fun send(socket: SSLSocket, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        require(bytes.size in 1..LanReadingCodec.MAX_BYTES) { "阅读同步数据过大。" }
        DataOutputStream(socket.outputStream).apply { writeInt(bytes.size); write(bytes); flush() }
    }

    private fun receive(socket: SSLSocket, limit: Int): String {
        val input = DataInputStream(socket.inputStream)
        val size = input.readInt()
        require(size in 1..limit) { "局域网数据长度无效。" }
        val bytes = ByteArray(size)
        input.readFully(bytes)
        return Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
    }

    private class PendingPairing(val session: String, val name: String, val code: String, val socket: SSLSocket) {
        val approval = CompletableDeferred<Boolean>()
        val view get() = LanReadingPairing(session, name, code)
    }

    private class PendingInvitation(val socket: SSLSocket, val deviceId: String, var view: LanReadingInvitation) {
        val choice = CompletableDeferred<LanReadingDirection?>()
        val confirmation = CompletableDeferred<Boolean>()
    }

    private class LanConnectionFailure(message: String, cause: IOException) : IOException(message, cause)

    private companion object {
        val ID = Regex("[a-f0-9]{64}")
        const val HELLO_BYTES = 16 * 1024
        const val PAIRING_MILLIS = 120_000L
        fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
        fun fingerprint(certificate: X509Certificate) = digest(certificate.encoded)
        fun cleanName(value: String) = value.filterNot(Char::isISOControl).trim().take(80).ifBlank { "$APP_DISPLAY_NAME 设备" }
        fun readableFailure(failure: Exception): String = when (failure) {
            is SocketTimeoutException -> "设备暂未响应。请在两台设备上保持 $APP_DISPLAY_NAME 打开，连接恢复后会自动重试。"
            is java.net.SocketException, is java.io.EOFException -> "局域网连接已断开，恢复后会自动重试。"
            is javax.net.ssl.SSLException -> "无法核验设备；首次连接请在两端打开添加设备并确认同一校验码。"
            else -> failure.message ?: "局域网同步暂未完成，将自动重试。"
        }
    }
}

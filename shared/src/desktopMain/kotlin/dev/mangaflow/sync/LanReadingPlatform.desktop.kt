package dev.mangaflow.sync

import androidx.compose.runtime.Composable
import dev.mangaflow.APP_DISPLAY_NAME

import dev.mangaflow.platform.PlatformContext
import java.io.Closeable
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import javax.jmdns.JmDNS
import javax.jmdns.ServiceEvent
import javax.jmdns.ServiceInfo
import javax.jmdns.ServiceListener
import kotlinx.coroutines.CoroutineScope

internal actual fun createLanReadingTransport(
    context: PlatformContext, scope: CoroutineScope, listener: LanReadingTransportListener,
): LanReadingTransport = JvmLanReadingTransport(context, scope, listener,
    System.getenv("COMPUTERNAME")?.takeIf(String::isNotBlank) ?: "Windows $APP_DISPLAY_NAME",
    localAddresses = ::desktopLanAddresses, newDiscovery = { DesktopLanServiceDiscovery() })

@Composable
internal actual fun LanBackgroundReceiveSetting(controller: LanReadingSyncController, state: LanReadingSyncState) = Unit

/** Bind to physical, directly connected adapters; VPN/default proxy settings are not inherited. */
private fun desktopLanAddresses(): List<LanLocalAddress> =
    NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().flatMap { network ->
        val description = (network.name + " " + network.displayName).lowercase()
        val excluded = listOf("vpn", "tun", "tap", "wireguard", "tailscale", "zerotier", "teredo", "hamachi",
            "virtual", "vmware", "hyper-v", "docker", "wsl", "loopback")
        val usable = runCatching { network.isUp && !network.isLoopback && !network.isVirtual &&
            !network.isPointToPoint && network.supportsMulticast() && excluded.none { it in description } }.getOrDefault(false)
        if (!usable) emptyList() else network.interfaceAddresses.mapNotNull { link ->
            val address = link.address as? Inet4Address ?: return@mapNotNull null
            val prefix = link.networkPrefixLength.toInt()
            if (prefix !in 1..32 || address.isLoopbackAddress || address.isAnyLocalAddress) null else
                LanLocalAddress(address, prefix, network.name) { socket -> socket.bind(InetSocketAddress(address, 0)) }
        }
    }

/** JmDNS 3.6.5 owns mDNS parsing, probing, registration and service-cache expiry on Windows. */
private class DesktopLanServiceDiscovery : LanServiceDiscovery {
    private val services = CopyOnWriteArrayList<JmDNS>()
    private val peers = ConcurrentHashMap<Pair<JmDNS, String>, String>()
    @Volatile private var closed = false

    override fun start(port: Int, id: String, name: String, found: (LanReadingEndpoint) -> Unit,
        lost: (String) -> Unit, failed: (String) -> Unit, requested: (LanReturnSignal) -> Unit) {
        desktopLanAddresses().forEach { local ->
            var service: JmDNS? = null
            try {
                val host = "mangaflow-${id.take(12)}-${local.interfaceName.filter(Char::isLetterOrDigit).take(16)}"
                val dns = JmDNS.create(local.address, host)
                service = dns
                services += dns
                if (closed) { services.remove(dns); dns.close(); return@forEach }
                val resolved = mutableMapOf<String, List<String>>()
                dns.addServiceListener(TYPE, object : ServiceListener {
                    override fun serviceAdded(event: ServiceEvent) {
                        if (!closed) dns.requestServiceInfo(event.type, event.name, true)
                    }
                    override fun serviceRemoved(event: ServiceEvent) {
                        peers.remove(dns to event.name)
                        val keys = synchronized(resolved) { resolved.remove(event.name).orEmpty() }
                        if (!closed) keys.forEach(lost)
                    }
                    override fun serviceResolved(event: ServiceEvent) {
                        if (closed) return
                        val info = event.info
                        if (info.getPropertyString("v") == "return1") {
                            requested(LanReturnSignal(info.getPropertyString("id").orEmpty(),
                                info.getPropertyString("token").orEmpty(), info.getPropertyString("target").orEmpty()))
                            return
                        }
                        if (info.getPropertyString("v") != "1") return
                        val otherId = info.getPropertyString("id").orEmpty()
                        if (otherId != id) peers[dns to event.name] = otherId
                        val otherName = info.getPropertyString("name").orEmpty()
                        val invites = info.getPropertyString("invite") == "1"
                        val returns = info.getPropertyString("return") == "1"
                        val endpoints = info.inet4Addresses.filter { local.contains(it) }.map {
                            LanReadingEndpoint(otherId, otherName, it, info.port, invites, returns)
                        }
                        val before = synchronized(resolved) { resolved.put(event.name, endpoints.map { it.key }).orEmpty() }
                        before.filter { key -> endpoints.none { it.key == key } }.forEach(lost)
                        endpoints.forEach(found)
                    }
                })
                dns.registerService(ServiceInfo.create(TYPE, "MangaFlow-${id.take(12)}-$port", port, 0, 0,
                    mapOf("id" to id, "name" to name, "v" to "1", "invite" to "1", "return" to "1")))
                if (closed) { services.remove(dns); dns.close() }
            } catch (_: Exception) {
                service?.let { services.remove(it); runCatching { it.close() } }
            }
        }
        if (services.isEmpty() && !closed) failed("等待可用的局域网；请连接同一 Wi-Fi 或有线网络，并允许 $APP_DISPLAY_NAME 通过专用网络防火墙。")
    }

    override fun refresh(deviceId: String) {
        for ((service, id) in peers) {
            if (deviceId == id && !closed) runCatching { service.first.requestServiceInfo(TYPE, service.second, true) }
        }
    }

    override fun advertiseReturn(port: Int, signal: LanReturnSignal): Closeable? {
        val records = services.mapNotNull { dns ->
            if (closed) return@mapNotNull null
            val info = ServiceInfo.create(TYPE, signal.serviceName, port, 0, 0, signal.fields)
            runCatching { dns.registerService(info); dns to info }.getOrNull()
        }
        if (records.isEmpty()) return null
        return Closeable {
            records.forEach { (dns, info) -> if (!closed) runCatching { dns.unregisterService(info) } }
        }
    }

    override fun close() {
        closed = true
        peers.clear()
        services.forEach { service -> runCatching { service.unregisterAllServices(); service.close() } }
        services.clear()
    }

    private companion object { const val TYPE = "_mangaflow._tcp.local." }
}

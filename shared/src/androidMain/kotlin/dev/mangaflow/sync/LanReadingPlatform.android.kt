package dev.mangaflow.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.ext.SdkExtensions
import dev.mangaflow.platform.PlatformContext
import java.io.Closeable
import java.net.Inet4Address
import kotlinx.coroutines.CoroutineScope

internal actual fun createLanReadingTransport(
    context: PlatformContext, scope: CoroutineScope, listener: LanReadingTransportListener,
): LanReadingTransport {
    val application = context.applicationContext
    val connectivity = application.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    return JvmLanReadingTransport(application, scope, listener, Build.MODEL,
        localAddresses = {
            connectivity?.allNetworks.orEmpty().flatMap { network ->
                val capabilities = connectivity?.getNetworkCapabilities(network)
                val links = connectivity?.getLinkProperties(network)
                if (capabilities == null || links == null ||
                    !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) ||
                    !(capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) emptyList()
                else links.linkAddresses.mapNotNull { link ->
                    val address = link.address as? Inet4Address ?: return@mapNotNull null
                    if (address.isLoopbackAddress || link.prefixLength !in 1..32) null else
                        LanLocalAddress(address, link.prefixLength, links.interfaceName.orEmpty()) { socket ->
                            // Preserve the physical network, including local-only Wi-Fi; never alter process VPN routing.
                            network.bindSocket(socket)
                        }
                }
            }
        }, newDiscovery = { AndroidLanServiceDiscovery(application) })
}

/** DNS-SD registration/resolution belongs to Android, including its multicast and interface handling. */
private class AndroidLanServiceDiscovery(private val application: Context) : LanServiceDiscovery {
    private val manager = application.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val lock = Any()
    @Volatile private var closed = false
    private var discovery: NsdManager.DiscoveryListener? = null
    private var registration: NsdManager.RegistrationListener? = null
    private var multicast: WifiManager.MulticastLock? = null
    private val waiting = ArrayDeque<NsdServiceInfo>()
    private val present = mutableMapOf<String, NsdServiceInfo>()
    private val resolved = mutableMapOf<String, List<String>>()
    private var resolving = false
    private var foundCallback: ((LanReadingEndpoint) -> Unit)? = null
    private var lostCallback: ((String) -> Unit)? = null
    private var returnCallback: ((LanReturnSignal) -> Unit)? = null
    private val announcements = mutableSetOf<NsdManager.RegistrationListener>()

    override fun start(port: Int, id: String, name: String, found: (LanReadingEndpoint) -> Unit,
        lost: (String) -> Unit, failed: (String) -> Unit, requested: (LanReturnSignal) -> Unit) {
        foundCallback = found
        lostCallback = lost
        returnCallback = requested
        if (closed) return
        // T extensions 7+ manages reception while foreground; earlier Android needs an explicit lock.
        if (Build.VERSION.SDK_INT < 33 || SdkExtensions.getExtensionVersion(Build.VERSION_CODES.TIRAMISU) < 7) {
            multicast = (application.getSystemService(Context.WIFI_SERVICE) as? WifiManager)
                ?.createMulticastLock("mangaflow-reading-sync")?.apply { setReferenceCounted(false); acquire() }
        }
        val registrationListener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                if (!closed) failed("局域网设备广播暂不可用，将自动重试。")
            }
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
        }
        registration = registrationListener
        val service = NsdServiceInfo().apply {
            serviceType = TYPE
            serviceName = "MangaFlow-${id.take(12)}-$port"
            setPort(port)
            setAttribute("id", id)
            setAttribute("name", name)
            setAttribute("v", "1")
            setAttribute("invite", "1")
            setAttribute("return", "1")
        }
        manager.registerService(service, NsdManager.PROTOCOL_DNS_SD, registrationListener)
        val discoveryListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                if (!closed) failed("局域网设备发现暂不可用，将自动重试。")
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (closed || serviceInfo.serviceType.trimEnd('.') != TYPE.trimEnd('.')) return
                synchronized(lock) {
                    if (present.size < 128 && serviceInfo.serviceName !in present) {
                        present[serviceInfo.serviceName] = serviceInfo
                        waiting.addLast(serviceInfo)
                    }
                }
                resolveNext()
            }
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                val keys = synchronized(lock) {
                    present.remove(serviceInfo.serviceName)
                    waiting.removeAll { it.serviceName == serviceInfo.serviceName }
                    resolved.remove(serviceInfo.serviceName).orEmpty()
                }
                if (!closed) keys.forEach(lost)
            }
        }
        discovery = discoveryListener
        manager.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
    }

    override fun refresh(deviceId: String) {
        synchronized(lock) {
            resolved.forEach { (service, keys) ->
                val info = present[service] ?: return@forEach
                if (keys.any { it.startsWith("$deviceId@") } && info !in waiting) waiting.addFirst(info)
            }
        }
        resolveNext()
    }

    override fun advertiseReturn(port: Int, signal: LanReturnSignal): Closeable? {
        val registration = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                synchronized(lock) { announcements.remove(this) }
            }
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
        }
        val service = NsdServiceInfo().apply {
            serviceType = TYPE
            serviceName = signal.serviceName
            setPort(port)
            signal.fields.forEach { (key, value) -> setAttribute(key, value) }
        }
        synchronized(lock) {
            if (closed) return null
            try { manager.registerService(service, NsdManager.PROTOCOL_DNS_SD, registration) }
            catch (_: Exception) { return null }
            announcements += registration
        }
        return Closeable {
            if (synchronized(lock) { announcements.remove(registration) })
                runCatching { manager.unregisterService(registration) }
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveNext() {
        val next = synchronized(lock) {
            if (closed || resolving || waiting.isEmpty()) null
            else waiting.removeFirst().also { resolving = true }
        } ?: return
        val callback = object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                synchronized(lock) {
                    resolving = false
                    if (next.serviceName !in resolved && present[next.serviceName] === next) present.remove(next.serviceName)
                }
                resolveNext()
            }
            override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                val stillPresent = synchronized(lock) { present[next.serviceName] === next && !closed }
                fun field(key: String) = serviceInfo.attributes[key]?.decodeToString().orEmpty()
                if (stillPresent && field("v") == "return1") {
                    returnCallback?.invoke(LanReturnSignal(field("id"), field("token"), field("target")))
                } else if (stillPresent && field("v") == "1") {
                    val id = field("id")
                    val name = field("name")
                    val hosts = if (Build.VERSION.SDK_INT >= 34) serviceInfo.hostAddresses else listOfNotNull(serviceInfo.host)
                    val endpoints = hosts.filterIsInstance<Inet4Address>().map {
                        LanReadingEndpoint(id, name, it, serviceInfo.port, field("invite") == "1", field("return") == "1")
                    }
                    val keys = endpoints.map { it.key }
                    val prior = synchronized(lock) { resolved.put(next.serviceName, keys).orEmpty() }
                    if (!closed) {
                        endpoints.forEach { foundCallback?.invoke(it) }
                        (prior - keys.toSet()).forEach { lostCallback?.invoke(it) }
                    }
                }
                synchronized(lock) { resolving = false }
                resolveNext()
            }
        }
        try { manager.resolveService(next, callback) }
        catch (_: Exception) {
            synchronized(lock) {
                resolving = false
                if (next.serviceName !in resolved && present[next.serviceName] === next) present.remove(next.serviceName)
            }
            resolveNext()
        }
    }

    override fun close() {
        closed = true
        discovery?.let { runCatching { manager.stopServiceDiscovery(it) } }
        registration?.let { runCatching { manager.unregisterService(it) } }
        val pending = synchronized(lock) { announcements.toList().also { announcements.clear() } }
        pending.forEach { runCatching { manager.unregisterService(it) } }
        multicast?.let { if (it.isHeld) runCatching { it.release() } }
        multicast = null
        synchronized(lock) { waiting.clear(); present.clear(); resolved.clear() }
        foundCallback = null
        lostCallback = null
        returnCallback = null
    }

    private companion object { const val TYPE = "_mangaflow._tcp." }
}

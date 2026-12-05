package dev.mangaflow.experience

import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.NativeLibrary
import com.sun.jna.platform.win32.COM.WbemcliUtil.WmiQuery
import dev.mangaflow.platform.PlatformContext
import java.io.File
import java.nio.file.Files
import java.lang.management.ManagementFactory
import com.sun.management.OperatingSystemMXBean
import dev.mangaflow.net.DownloadRouteSnapshot
import coil3.network.ktor3.asNetworkClient
import dev.mangaflow.net.platformHttpClient
import io.ktor.client.plugins.HttpTimeout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import oshi.SystemInfo
import oshi.util.gpu.NvmlUtilJNA
import oshi.util.platform.windows.WmiQueryHandler
import oshi.util.platform.windows.WmiUtil

/** OSHI's memoized hardware/native adapters are reused, without an independent monitor. */
private val desktopSystemInfo by lazy { runCatching { SystemInfo() }.getOrNull() }

internal actual fun playbackDeviceReadings(): Flow<PlaybackDeviceReading> = flow {
    val os = ManagementFactory.getOperatingSystemMXBean() as? OperatingSystemMXBean
    val cards = runCatching { desktopSystemInfo?.hardware?.graphicsCards.orEmpty() }.getOrDefault(emptyList())
    val nvidia = cards.mapNotNull { card ->
        if (!card.name.contains("NVIDIA", ignoreCase = true)) return@mapNotNull null
        runCatching { NvmlUtilJNA.findDeviceByName(card.name)?.takeIf { it.isNotBlank() }?.let { card.name to it } }.getOrNull()
    }
    val sessions = cards.mapNotNull { card ->
        runCatching { card.name to card.createStatsSession() }.getOrNull()
    }
    fun reading(name: String, load: Double?) =
        load?.takeIf { it.isFinite() && it in 0.0..100.0 }?.let { PlaybackGpuReading(name, it) }
    try {
        while (true) {
            val driverReadings = nvidia.mapNotNull { (name, device) ->
                reading(name, runCatching { NvmlUtilJNA.getGpuUtilization(device) }.getOrNull())
            }
            val otherReadings = sessions.mapNotNull { (name, stats) ->
                if (driverReadings.any { it.name == name }) null
                else reading(name, runCatching { stats.gpuUtilization }.getOrNull())
            }
            val cpu = os?.cpuLoad?.takeIf { it.isFinite() && it in 0.0..1.0 }?.times(100.0)
            val gpu = (driverReadings + otherReadings).maxByOrNull { it.percent } ?: windowsPlaybackGpuReading()
            emit(PlaybackDeviceReading(cpu, gpu))
            delay(1_500L)
        }
    } finally {
        sessions.forEach { (_, session) -> runCatching { session.close() } }
    }
}.flowOn(Dispatchers.IO)

private enum class WindowsGpuCounter { NAME, UTILIZATIONPERCENTAGE }

/** WDDM exposes one row per process and engine; sum each physical engine before taking the maximum. */
private fun windowsPlaybackGpuReading(): PlaybackGpuReading? = runCatching {
    val query = WmiQuery("Win32_PerfFormattedData_GPUPerformanceCounters_GPUEngine", WindowsGpuCounter::class.java)
    val counters = WmiQueryHandler.createInstance().queryWMI(query)
    val engines = mutableMapOf<String, Long>()
    for (index in 0 until counters.resultCount) {
        val name = WmiUtil.getString(counters, WindowsGpuCounter.NAME, index)
        val engine = name.substringAfter("_luid_", "").takeIf { it.contains("_eng_") } ?: continue
        val percent = WmiUtil.getUint64(counters, WindowsGpuCounter.UTILIZATIONPERCENTAGE, index)
        if (percent in 0L..100L) engines[engine] = (engines[engine] ?: 0L) + percent
    }
    engines.values.maxOrNull()?.let { PlaybackGpuReading("Windows GPU 引擎", it.coerceAtMost(100L).toDouble()) }
}.getOrNull()

private val desktopDeviceInfo by lazy {
    val hardware = runCatching { desktopSystemInfo?.hardware }.getOrNull()
    val processor = runCatching { hardware?.processor }.getOrNull()
    val computer = runCatching { hardware?.computerSystem }.getOrNull()
    ExperienceDeviceInfo(
        platformName = experienceHardwareLabel(System.getProperty("os.name")),
        osVersion = experienceHardwareLabel(System.getProperty("os.version")),
        deviceModel = listOfNotNull(
            runCatching { experienceHardwareLabel(computer?.manufacturer) }.getOrNull(),
            runCatching { experienceHardwareLabel(computer?.model) }.getOrNull(),
        ).distinct().joinToString(" ").ifEmpty { null },
        processorName = runCatching { experienceHardwareLabel(processor?.processorIdentifier?.name) }.getOrNull(),
        processorArchitecture = experienceHardwareLabel(System.getProperty("os.arch")),
        physicalProcessorCount = runCatching { processor?.physicalProcessorCount?.takeIf { it > 0 } }.getOrNull(),
        logicalProcessorCount = runCatching { processor?.logicalProcessorCount?.takeIf { it > 0 } }.getOrNull(),
        processorMaxFrequencyHz = runCatching { processor?.maxFreq?.takeIf { it > 0L } }.getOrNull(),
    )
}

private data class WindowsInternetHint(val available: Boolean?, val metered: Boolean?)

// Looking up the export once also handles systems older than Windows 10 build 19041.
private val windowsConnectivityQuery by lazy {
    if (!System.getProperty("os.name", "").startsWith("Windows", ignoreCase = true)) null
    else runCatching {
        val windows = System.getenv("SystemRoot") ?: return@runCatching null
        NativeLibrary.getInstance(File(windows, "System32/iphlpapi.dll").absolutePath)
            .getFunction("GetNetworkConnectivityHint", Function.ALT_CONVENTION)
    }.getOrNull()
}

private fun readWindowsInternetHint(): WindowsInternetHint? {
    val query = windowsConnectivityQuery ?: return null
    return runCatching {
        // NL_NETWORK_CONNECTIVITY_HINT in nldef.h holds two 32-bit enums, three BOOLEAN bytes and tail padding.
        Memory(12L).use { hint ->
            hint.clear()
            if (query.invokeInt(arrayOf(hint)) != 0) return@use null
            val available = when (hint.getInt(0L)) {
                1 -> false // None.
                3 -> true  // InternetAccess.
                else -> null // LAN-only, a captive portal or an unknown hint may still permit a user route.
            }
            val cost = hint.getInt(4L)
            val constrained = hint.getByte(8L).toInt() != 0 || hint.getByte(9L).toInt() != 0 ||
                hint.getByte(10L).toInt() != 0 // ApproachingDataLimit, OverDataLimit, Roaming.
            val metered = when {
                constrained || cost == 2 || cost == 3 -> true // Fixed or variable cost.
                available == true && cost == 1 -> false // Unrestricted internet.
                else -> null
            }
            WindowsInternetHint(available, metered)
        }
    }.getOrNull()
}

internal actual fun readExperienceResources(context: PlatformContext): ExperienceResources {
    val runtime = Runtime.getRuntime()
    val os = runCatching { ManagementFactory.getOperatingSystemMXBean() as? OperatingSystemMXBean }.getOrNull()
    val physical = runCatching { desktopSystemInfo?.hardware?.memory }.getOrNull()
    val totalMemory = runCatching { physical?.total?.takeIf { it > 0L } }.getOrNull()
        ?: runCatching { os?.totalMemorySize?.takeIf { it > 0L } }.getOrNull()
    val disk = runCatching {
        generateSequence(File(context.cacheRoot).absoluteFile) { it.parentFile }
            .firstOrNull { it.exists() }?.let { Files.getFileStore(it.toPath()) }
    }.getOrNull()
    val resident = runCatching {
        desktopSystemInfo?.operatingSystem?.let { system ->
            system.getProcess(system.processId)?.residentMemory?.takeIf { it > 0L }
        }
    }.getOrNull()
    val internet = readWindowsInternetHint()
    return ExperienceResources(
        device = desktopDeviceInfo,
        sampledAtMillis = System.currentTimeMillis(),
        processResidentBytes = resident,
        processCpuLoad = runCatching { os?.processCpuLoad?.takeIf { it.isFinite() && it in 0.0..1.0 } }.getOrNull(),
        // Heap load and physical availability remain separately named measurements.
        processHeapBytes = runtime.totalMemory() - runtime.freeMemory(),
        processHeapLimitBytes = runtime.maxMemory(),
        totalMemoryBytes = totalMemory,
        processorCount = runtime.availableProcessors().takeIf { it > 0 },
        // OSHI reports availability, including reclaimable memory where the OS provides it.
        // JDK freeMemorySize is only free memory and is not silently relabelled as available.
        availableMemoryBytes = runCatching { physical?.available?.takeIf { it >= 0L } }.getOrNull(),
        lowMemoryDevice = totalMemory?.let { it < 4L * 1024 * EXPERIENCE_MIB },
        cpuLoad = runCatching { os?.cpuLoad?.takeIf { it.isFinite() && it in 0.0..1.0 } }.getOrNull(),
        freeDiskBytes = runCatching { disk?.usableSpace?.takeIf { it >= 0L } }.getOrNull(),
        totalDiskBytes = runCatching { disk?.totalSpace?.takeIf { it > 0L } }.getOrNull(),
        networkAvailable = internet?.available,
        metered = internet?.metered,
    )
}

/** No portable event source for desktop OS power/thermal state; leave those values unknown. */
internal actual fun observeExperienceResources(context: PlatformContext, changed: (Boolean) -> Unit): () -> Unit = {}

internal actual fun createExperienceNetworkClient(route: DownloadRouteSnapshot?, timeouts: ExperienceImageTimeouts): ExperienceNetworkTransport {
    val effective = timeouts.forCurrentPlatform()
    val client = platformHttpClient(false, route, observeRelayTraffic = true) {
        install(HttpTimeout) {
            connectTimeoutMillis = effective.connectMillis
            socketTimeoutMillis = effective.idleMillis
            requestTimeoutMillis = effective.totalMillis
        }
    }
    return ExperienceNetworkTransport(client.asNetworkClient()) { client.close() }
}

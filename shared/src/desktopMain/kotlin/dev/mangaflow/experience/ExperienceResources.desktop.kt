package dev.mangaflow.experience

import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.COM.WbemcliUtil.WmiQuery
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinNT.HANDLE
import com.sun.jna.win32.StdCallLibrary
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.shareIn
import oshi.SystemInfo
import oshi.util.platform.windows.WmiQueryHandler
import oshi.util.platform.windows.WmiUtil

/** OSHI's memoized hardware/native adapters are reused, without an independent monitor. */
private val desktopSystemInfo by lazy { runCatching { SystemInfo() }.getOrNull() }

internal actual fun playbackDeviceReadings(): Flow<PlaybackDeviceReading> = sharedDeviceReadings

// All visible meters read the same process. Stop polling when the last one leaves,
// and restart with a fresh pair of WDDM timestamps on the next subscription.
private val sharedDeviceReadings by lazy {
    deviceReadings().shareIn(CoroutineScope(SupervisorJob() + Dispatchers.IO),
        SharingStarted.WhileSubscribed(replayExpirationMillis = 0), replay = 1)
}

private fun deviceReadings(): Flow<PlaybackDeviceReading> = flow {
    val os = ManagementFactory.getOperatingSystemMXBean() as? OperatingSystemMXBean
    val pid = ProcessHandle.current().pid()
    val prefix = "pid_${pid}_"
    var previous = emptyMap<String, GpuEngineTicks>()
    while (true) {
        val current = windowsPlaybackGpuTicks(prefix)
        val gpu = current.mapNotNull { (name, sample) ->
            val before = previous[name] ?: return@mapNotNull null
            val elapsed = sample.timestamp - before.timestamp
            val busy = sample.running - before.running
            if (elapsed <= 0L || busy !in 0L..elapsed) return@mapNotNull null
            val engine = when (val kind = name.substringAfter("_engtype_", "")) {
                "VideoDecode" -> "视频解码"
                "VideoEncode" -> "视频编码"
                "Copy" -> "复制"
                "" -> "GPU 引擎"
                else -> kind
            }
            PlaybackGpuReading(engine, busy.toDouble() / elapsed * 100.0)
        }.maxByOrNull { it.percent }
        previous = current
        val cpu = os?.processCpuLoad?.takeIf { it.isFinite() && it in 0.0..1.0 }?.times(100.0)
        val workingSet = windowsCurrentWorkingSetBytes()
        emit(PlaybackDeviceReading(cpu, gpu, workingSet))
        delay(1_500L)
    }
}

internal interface WindowsProcessMemoryApi : StdCallLibrary {
    fun GetProcessMemoryInfo(process: HANDLE, counters: Pointer, length: Int): Boolean
}

private val windowsMemoryApi by lazy {
    if (!System.getProperty("os.name", "").startsWith("Windows")) null
    else runCatching { Native.load("psapi", WindowsProcessMemoryApi::class.java) }.getOrNull()
}

private fun windowsCurrentWorkingSetBytes(): Long? = runCatching {
    val api = windowsMemoryApi ?: return null
    // PROCESS_MEMORY_COUNTERS starts with two DWORDs followed by eight SIZE_T fields.
    val counterLength = Integer.BYTES * 2 + Native.SIZE_T_SIZE * 8
    Memory(counterLength.toLong()).use { counters ->
        counters.clear()
        counters.setInt(0, counterLength)
        if (!api.GetProcessMemoryInfo(Kernel32.INSTANCE.GetCurrentProcess(), counters, counterLength)) return null
        val offset = (Integer.BYTES * 2 + Native.SIZE_T_SIZE).toLong()
        val value = if (Native.SIZE_T_SIZE == Long.SIZE_BYTES) counters.getLong(offset)
            else counters.getInt(offset).toLong() and 0xffffffffL
        value.takeIf { it > 0L }
    }
}.getOrNull()

private enum class WindowsGpuCounter { NAME, RUNNINGTIME, TIMESTAMP_SYS100NS }
private data class GpuEngineTicks(val running: Long, val timestamp: Long)

/** WDDM running time and timestamp are both in 100 ns units. Keep only this process's engines. */
private fun windowsPlaybackGpuTicks(prefix: String): Map<String, GpuEngineTicks> = runCatching {
    val query = WmiQuery(
        "Win32_PerfRawData_GPUPerformanceCounters_GPUEngine WHERE Name LIKE '${prefix}%'",
        WindowsGpuCounter::class.java,
    )
    val counters = WmiQueryHandler.createInstance().apply { wmiTimeout = 1_000 }.queryWMI(query)
    buildMap {
        for (index in 0 until counters.resultCount) {
            val name = WmiUtil.getString(counters, WindowsGpuCounter.NAME, index)
            if (!name.startsWith(prefix)) continue
            val running = WmiUtil.getUint64(counters, WindowsGpuCounter.RUNNINGTIME, index)
            val timestamp = WmiUtil.getUint64(counters, WindowsGpuCounter.TIMESTAMP_SYS100NS, index)
            if (running >= 0L && timestamp > 0L) put(name, GpuEngineTicks(running, timestamp))
        }
    }
}.getOrElse { emptyMap() }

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
    // The playback sampler already has a single-process Windows counter. OSHI's
    // Windows process lookup builds a much larger process snapshot on each tick.
    val resident = windowsCurrentWorkingSetBytes() ?: runCatching {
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

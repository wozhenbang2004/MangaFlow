package dev.mangaflow.enhancement.engine

import dev.mangaflow.enhancement.EnhancedAssetIdentity
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.openani.mediamp.mpv.MPVHandle

/** Downloads the official host and keeps it isolated from the bundled Mediamp runtime. */
internal class DesktopAnimeJaNai(private val root: File) {
    private val native = File(root, "animejanai-player-$HOST_VERSION")
    private val previousNative = File(root, "animejanai-player-3.12.3")
    private val frameIdNative = File(root, "animejanai-frame-ids-3e5c98b6d")
    private val rife = File(root, "rife-v4.22")
    private val previousRife = File(root, "animejanai-player-rife-3.12.3")

    private fun installedHost(digest: (File) -> String = ::engineSha256): File? = when {
        available(native, runtimeFiles, digest) -> native
        available(previousNative, previousRuntimeFiles, digest) -> previousNative
        else -> null
    }

    private fun installedFrameIdRuntime(): File? = frameIdNative.takeIf { folder ->
        available(folder, frameIdRuntimeFiles) &&
            folder.resolve("animejanai/inference").listFiles()?.all {
                !it.extension.equals("dll", ignoreCase = true) || "animejanai/inference/${it.name}" in frameIdRuntimeFiles
            } == true
    }

    fun models(digest: (File) -> String): List<EngineModel> {
        val host = installedHost(digest) ?: return emptyList()
        return videoWeights.filterValues { host == native || it.path in previousRuntimeFiles }.map { (key, weight) ->
            EngineModel("animejanai-live:$key", EnhancementEngineIds.DESKTOP_REALTIME, weight.title,
                File(host, weight.path).absolutePath, weight.sha256, weight.scale, setOf(EngineContent.VIDEO),
                if (weight.temporal) "Apache-2.0 · 上游随包许可" else "上游 AnimeJaNai 权重许可", VERSION, weight.bytes)
        }
    }

    private fun installedRife(weight: RifeWeight, digest: (File) -> String = ::engineSha256): File? =
        listOf(rife, previousRife).firstOrNull { available(it, mapOf(weight.path to weight.sha256), digest) }

    fun frames(digest: (File) -> String): List<EngineModel> = rifeWeights.mapNotNull { (id, weight) ->
        val file = installedRife(weight, digest)?.resolve(weight.path) ?: return@mapNotNull null
        EngineModel(id, EnhancementEngineIds.DESKTOP_REALTIME_RIFE, weight.title,
            file.absolutePath, weight.sha256, 1, setOf(EngineContent.VIDEO),
            "上游 RIFE 权重许可", VERSION, file.length())
    }

    fun runtimeDescriptor(supported: Boolean, models: List<EngineModel>): EngineDescriptor {
        val complete = models.any { it.id == "animejanai-live:temporalfix-s1" }
        return EngineDescriptor(
            EnhancementEngineIds.DESKTOP_REALTIME, "AnimeJaNai 实时超分 · DirectML", VERSION,
            "mpv GPL-2.0+；推理与权重按各自上游许可", SOURCE,
            readiness(supported, models.isNotEmpty()),
            if (models.isNotEmpty() && !complete) "已有内核可继续超分和补帧，更新组件可增加 TemporalFix。"
            else "可选 Direct3D 11 播放内核。安装后选择模型并重新打开应用；在实际视频获得输出后显示运行状态。",
            setOf(1, 2), setOf(EngineContent.VIDEO), canInstall = supported && !complete,
            realtime = true, downloadBytes = if (complete) 0L else portable.bytes,
            bundledModels = videoWeights.map { (key, weight) ->
                EngineBundledModel("animejanai-live:$key", weight.title, weight.scale)
            },
        )
    }

    fun frameDescriptor(supported: Boolean, hostInstalled: Boolean, frameModels: List<EngineModel>): EngineDescriptor {
        val missing = rifeWeights.filterKeys { id -> frameModels.none { it.id == id } }
        val needsPack = missing.values.any { weight -> frameModels.none {
            it.engineId == EnhancementEngineIds.VIDEOJANAI && it.sha256 == weight.sha256 &&
                File(it.path).name == File(weight.path).name
        } }
        return EngineDescriptor(
            EnhancementEngineIds.DESKTOP_REALTIME_RIFE, "RIFE v4.22 / Lite 实时补帧 · DirectML", VERSION,
            "上游 RIFE 权重许可", SOURCE, readiness(supported, hostInstalled && missing.size < rifeWeights.size),
            when {
                !hostInstalled -> "首次安装播放内核后需重新打开应用。"
                missing.isNotEmpty() -> "可补齐剩余的补帧模型，已就绪的档位仍可使用。"
                else -> "轻量档使用 RIFE v4.22 Lite，DirectML 支持至 720p，兼容的 NVIDIA 硬解路径支持至 1080p。均衡档使用完整模型。"
            },
            setOf(1), setOf(EngineContent.VIDEO), canInstall = supported && (!hostInstalled || missing.isNotEmpty()),
            supportsInterpolation = true, realtime = true,
            downloadBytes = (if (hostInstalled) 0L else portable.bytes) + (if (needsPack) rifePack.bytes else 0L),
        )
    }

    suspend fun install(withRife: Boolean, progress: (EngineProgress) -> Unit): Unit = installLock.withLock {
        if (!withRife || installedHost() == null)
            installPack(portable, native, runtimeFiles, "mpv-upscale-2x_animejanai-v$VERSION/", progress)
        if (withRife) {
            val download = rifeWeights.values.filter { weight ->
                installedRife(weight) == null && !reuseOfflineRife(weight, progress)
            }
            if (download.isNotEmpty())
                installPack(rifePack, rife, download.associate { it.path to it.sha256 }, "", progress)
        }
    }

    private suspend fun reuseOfflineRife(model: RifeWeight, progress: (EngineProgress) -> Unit): Boolean {
        val offline = DesktopEngineRuntime(root).folder(DesktopEnginePackages.video)
        if (!offline.isDirectory || !owned(offline)) return false
        val weight = offline.walkTopDown().maxDepth(9).onEnter(::owned).firstOrNull {
            it.name == File(model.path).name && it.isFile && owned(it) && engineSha256(it) == model.sha256
        } ?: return false
        val staging = Files.createTempDirectory(root.toPath(), "rife-weight-").toFile()
        try {
            progress(EngineProgress(EngineStage.INSTALL, detail = "复用已校验的 ${model.title} 权重"))
            val output = staging.resolve(model.path)
            check(output.parentFile.mkdirs())
            Files.copy(weight.toPath(), output.toPath())
            check(engineSha256(output) == model.sha256) { "补帧权重校验失败" }
            currentCoroutineContext().ensureActive()
            publish(staging, rife, mapOf(model.path to model.sha256))
            return true
        } finally { staging.deleteRecursively() }
    }

    /** Mediamp loads this process-wide before its first player. A failed launch returns to stock on the next boot. */
    fun configureProcess() = synchronized(processLock) {
        if (processStarted) return@synchronized
        processStarted = true
        if (!isWindows()) return@synchronized
        val started = File(root, "animejanai-$HOST_VERSION-starting")
        if (started.exists()) {
            started.delete()
            processIssue = "上次原生内核未取得首帧，本次使用原有播放内核"
            return@synchronized
        }
        // Both spatial and motion options can be enabled after the first player has opened.
        val host = installedHost()
        if (host == null) {
            if (native.exists() || previousNative.exists()) processIssue = "播放内核校验未通过，请在增强组件中修复"
            return@synchronized
        }
        try {
            var accelerated = installedFrameIdRuntime()
            val player = try {
                accelerated?.let { preparePlayerDirectory(it, mpvDigest = frameIdRuntimeFiles.getValue("libmpv-2.dll")) }
                    ?: preparePlayerDirectory(host)
            } catch (failure: Exception) {
                if (accelerated == null) throw failure
                accelerated = null
                preparePlayerDirectory(host)
            }
            check(started.createNewFile())
            MPVHandle.setRuntimeLibraryDirectory(player.absolutePath, extractRuntimeLibrary = false)
            selectedFrameIdRuntime = accelerated
            selectedNative = host
            pendingReceipt = started
        } catch (_: LinkageError) {
            started.delete()
            processIssue = "无法载入 Direct3D 11 内核，请检查 Windows 运行库"
        } catch (_: Exception) {
            started.delete()
            processIssue = "AnimeJaNai 内核无法载入，继续使用原有内核"
        }
    }

    fun confirmFirstFrame() = synchronized(processLock) {
        pendingReceipt?.let { if (it.delete() || !it.exists()) pendingReceipt = null }
    }

    fun usesNativeRuntime() = selectedNative == native || selectedNative == previousNative

    fun unavailableReason() = processIssue ?: "AnimeJaNai 内核需在重新打开应用后启用"

    fun onlineWindowUnavailableReason(): String? = when {
        usesNativeRuntime() -> null
        !isWindows() -> "当前平台没有在线增强窗口的播放内核"
        !native.isDirectory && !previousNative.isDirectory -> "在线增强的播放需要已安装的 AnimeJaNai 播放内核。当前使用原画或实时增强。"
        else -> processIssue ?: "重新打开应用后可启用支持在线增强窗口的 AnimeJaNai 内核"
    }

    // The CUDA renderer must be wired into the same MediaMP artifact as the player.
    // Stock MediaMP does not have the WGL readback consumer.
    private fun hasCudaReadbackAdapter(): Boolean = runCatching {
        val handleClass = MPVHandle::class.java
        val loader = handleClass.classLoader
        val source = handleClass.protectionDomain.codeSource?.location ?: return@runCatching false
        val player = Class.forName("org.openani.mediamp.mpv.MpvMediampPlayer", false, loader)
        val renderer = Class.forName(
            "org.openani.mediamp.mpv.internal.WindowsCudaReadbackSurfaceBackend", false, loader,
        )
        val readback = Class.forName("org.openani.mediamp.mpv.internal.MpvReadbackBackend", false, loader)
        player.protectionDomain.codeSource?.location == source &&
            renderer.protectionDomain.codeSource?.location == source &&
            readback.isAssignableFrom(renderer) &&
            player.declaredFields.any { it.name == "cudaReadback" && it.type == renderer }
    }.getOrDefault(false)

    // Reuse the matching CUDA inference stack already installed by VideoJaNai.
    private val cudaInference by lazy {
        if (!isWindows()) return@lazy null
        val video = DesktopEngineRuntime(root).folder(DesktopEnginePackages.video)
        val candidate = video.resolve("animejanai")
        val verified = cudaPackFiles.all { (path, digest) ->
            val file = candidate.resolve(path)
            file.isFile && owned(file) && engineSha256(file) == digest
        } && cudaRuntimeSizes.all { (path, size) ->
            val file = candidate.resolve(path)
            file.isFile && owned(file) && file.length() == size
        }
        candidate.takeIf { verified }
    }

    private val cudaReadbackAdapter by lazy { hasCudaReadbackAdapter() }

    private val cudaPerformanceWeight by lazy {
        val weight = videoWeights.getValue("performance")
        val file = cudaInference?.resolve("onnx/${File(weight.path).name}") ?: return@lazy false
        file.isFile && owned(file) && engineSha256(file) == weight.sha256
    }

    fun canUseCudaVulkan() = usesNativeRuntime() && (selectedFrameIdRuntime != null || cudaPerformanceWeight)

    fun canUseCudaRife() = cudaReadbackAdapter && usesNativeRuntime() && cudaInference != null

    fun session(model: EngineModel?, frame: EngineModel?, fraction: Pair<Int, Int>?,
        cuda: Boolean = false, vulkanOutput: Boolean = false): FilterSession? {
        val host = selectedNative?.takeIf { usesNativeRuntime() } ?: return null
        if (model == null && frame == null) return null
        val weight = model?.let { value -> videoWeights.entries.find { "animejanai-live:${it.key}" == value.id }?.value }
        if (model != null && (weight == null || weight.sha256 != model.sha256 ||
                host == previousNative && weight.path !in previousRuntimeFiles)) return null
        val motion = frame?.let { requested ->
            rifeWeights[requested.id]?.takeIf { it.sha256 == requested.sha256 && fraction != null } ?: return null
        }
        val frameHost = motion?.let { installedRife(it) ?: return null }
        val accelerated = selectedFrameIdRuntime?.takeIf { cuda && vulkanOutput &&
            weight == videoWeights.getValue("performance") && motion != null }
        val packedPerformance = accelerated != null && frame?.id == DesktopRealtimeRifeModels.LITE_ID &&
            fraction != null && fraction.first > 2 * fraction.second
        val inference = if (cuda && accelerated == null) {
            if (!vulkanOutput && (model != null || frame?.id != DesktopRealtimeRifeModels.LITE_ID)) return null
            val runtime = cudaInference ?: return null
            if (weight != null) {
                val cudaWeight = runtime.resolve("onnx/${File(weight.path).name}")
                if (!cudaWeight.isFile || !owned(cudaWeight) || engineSha256(cudaWeight) != weight.sha256) return null
            }
            runtime
        } else host.resolve("animejanai")
        val temporary = Files.createTempDirectory("mangaflow-animejanai-").toFile()
        return try {
            val conf = File(temporary, "animejanai.conf")
            conf.writeText(buildString {
                appendLine("[global]")
                appendLine("config_version=3")
                appendLine(when {
                    accelerated != null -> "backend=CUDA"
                    cuda -> "backend=TensorRT"
                    else -> "backend=DirectML"
                })
                if (cuda) appendLine("native=on")
                appendLine("logging=yes")
                appendLine("default_slot=1")
                appendLine("[slot_1]")
                appendLine("profile_name=MangaFlow")
                if (packedPerformance) {
                    // libaji selects the packed SPANF3 body only when the active CUDA device supports it.
                    appendLine("native_span_precision=fp8")
                }
                appendLine("chain_1_max_resolution=1920x1080")
                appendLine("chain_1_max_fps=61")
                val modelName = weight?.let { File(it.path).nameWithoutExtension }
                if (weight != null && !weight.temporal) appendLine("chain_1_model_1_name=$modelName")
                else appendLine("chain_1_upscale=no")
                if (weight?.temporal == true) {
                    appendLine("chain_1_temporal_fix_model=$modelName")
                    appendLine("chain_1_temporal_fix_scene_threshold=0.150")
                }
                if (motion != null && fraction != null) {
                    appendLine("chain_1_rife=yes")
                    appendLine("chain_1_rife_factor_numerator=${fraction.first}")
                    appendLine("chain_1_rife_factor_denominator=${fraction.second}")
                    appendLine("chain_1_rife_model=${motion.code}")
                    appendLine("chain_1_rife_ensemble=no")
                    appendLine("chain_1_rife_before_upscale=yes")
                    appendLine("chain_1_rife_scene_detect_threshold=0.150")
                }
            })
            val stats = File(temporary, "stats.log")
            // mpv fixed-length UTF-8 quoting handles drive letters, %, spaces and filter delimiters.
            fun path(file: File): String {
                val value = file.absolutePath.replace('\\', '/')
                return "%${value.toByteArray(Charsets.UTF_8).size}%$value"
            }
            val filterLabel = "@${temporary.name}"
            val library = accelerated?.resolve("animejanai/inference/aji.dll") ?: inference.resolve("inference/aji.dll")
            val filter = buildString {
                append("$filterLabel:animejanai:slot=1:lib=${path(library)}")
                append(":conf=${path(conf)}:model-dir=${path(inference.resolve("onnx"))}")
                frameHost?.let { append(":rife-model-dir=${path(it.resolve("animejanai/rife"))}") }
                append(":stats=${path(stats)}")
                // Keep source chroma on the device instead of expanding 4:2:0 input to three 16-bit planes.
                if (packedPerformance) append(":output-444=no")
            }
            FilterSession(temporary, filterLabel, filter, stats, weight?.let { File(it.path).nameWithoutExtension },
                weight?.scale ?: 1, weight?.temporal == true, motion?.code,
                motion?.let { File(it.path).nameWithoutExtension }, cuda && !vulkanOutput, vulkanOutput)
        } catch (failure: Throwable) {
            temporary.deleteRecursively()
            throw failure
        }
    }

    private suspend fun installPack(pack: DesktopEnginePackage, target: File, files: Map<String, String>, prefix: String,
        progress: (EngineProgress) -> Unit) {
        if (available(target, files)) {
            if (target == native) preparePlayerDirectory(target)
            return
        }
        check(isWindows() && (root.isDirectory || root.mkdirs()))
        check(owned(target)) { "组件目录已重定向" }
        val systemRoot = System.getenv("SystemRoot") ?: error("未找到 Windows 系统目录")
        val tar = File(systemRoot, "System32/tar.exe").canonicalFile
        check(tar.isFile) { "此 Windows 版本缺少系统组件 tar.exe" }
        DesktopEngineRuntime(root).withVerifiedArchive(pack, progress, { available(target, files) }) { archive ->
            val staging = Files.createTempDirectory(root.toPath(), "${pack.id}-").toFile()
            try {
                progress(EngineProgress(EngineStage.INSTALL, detail = "展开播放器和模型所需文件"))
                runEngineProcess(tar, listOf("-xf", archive.absolutePath, "-C", staging.absolutePath) +
                    files.keys.map { prefix + it }, staging, timeoutMillis = 180_000L)
                if (prefix.isNotEmpty()) {
                    val extracted = File(staging, prefix.removeSuffix("/"))
                    val player = File(staging, "player").apply { check(mkdir()) }
                    check(extracted.resolve("libmpv-2.dll").renameTo(player.resolve("libmpv-2.dll")))
                    check(extracted.resolve("License.txt").renameTo(staging.resolve("License.txt")))
                    check(extracted.resolve("animejanai").renameTo(staging.resolve("animejanai")))
                    check(extracted.delete())
                    preparePlayerDirectory(staging, fresh = true)
                }
                progress(EngineProgress(EngineStage.VERIFY, detail = "校验展开的组件文件"))
                check(available(staging, files)) { "展开的原生文件校验失败" }
                currentCoroutineContext().ensureActive()
                publish(staging, target, files)
            } finally { staging.deleteRecursively() }
        }
    }

    private fun owned(file: File): Boolean {
        val base = root.canonicalFile.toPath()
        val expected = base.resolve(file.absoluteFile.relativeTo(root.absoluteFile).path).normalize()
        return expected.startsWith(base) && expected == file.canonicalFile.toPath() &&
            !Files.isSymbolicLink(file.toPath()) && (!file.exists() || file.toPath().toRealPath() == expected)
    }

    private fun member(folder: File, path: String) =
        folder.resolve(if (path == "libmpv-2.dll") "player/$path" else path)

    private fun available(folder: File, files: Map<String, String>, digest: (File) -> String = ::engineSha256) = runCatching {
        folder.isDirectory && owned(folder) && files.all { (path, expected) ->
            val file = member(folder, path)
            file.isFile && owned(file) && digest(file) == expected
        }
    }.getOrDefault(false)

    // Preserve valid members if a previous installation was interrupted or an unrelated file exists.
    private fun publish(staging: File, target: File, files: Map<String, String>): Unit = synchronized(processLock) {
        check(owned(target)) { "组件目录已重定向" }
        if (!target.exists()) {
            try {
                Files.move(staging.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
                return@synchronized
            } catch (failure: java.nio.file.FileSystemException) {
                if (!target.isDirectory || !owned(target)) throw failure
            }
        }
        check(target.isDirectory) { "组件目录不可用" }
        for ((path, digest) in files) {
            val output = member(target, path)
            check(owned(output)) { "组件文件已重定向" }
            if (output.isFile && engineSha256(output) == digest) continue
            check(output.parentFile.isDirectory || output.parentFile.mkdirs())
            Files.move(member(staging, path).toPath(), output.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }
        if (target == native) preparePlayerDirectory(target)
    }

    // These DLLs belong to the app, while patched libmpv and the model weights belong to the pinned upstream.
    private fun preparePlayerDirectory(folder: File, fresh: Boolean = false,
        mpvDigest: String = runtimeFiles.getValue("libmpv-2.dll")): File = synchronized(processLock) {
        val original = folder.resolve("player")
        val mpv = "libmpv-2.dll"
        val expected = bundledLibraries + (mpv to mpvDigest)
        fun knownDlls(directory: File) = directory.listFiles()?.all {
            !it.extension.equals("dll", ignoreCase = true) || it.name in expected
        } == true
        fun sameLibrary(name: String, digest: String, allowMissing: Boolean = false): Boolean {
            val file = original.resolve(name)
            return owned(file) && if (file.exists()) file.isFile && engineSha256(file) == digest else allowMissing
        }
        // Earlier processes may still be using the old DLL set. Leave it available to them.
        val player = if (fresh) original else {
            val known = knownDlls(original)
            if (known && bundledLibraries.all { (name, digest) -> sameLibrary(name, digest) }) {
                return@synchronized original
            }
            if (folder == frameIdNative && known &&
                bundledLibraries.all { (name, digest) -> sameLibrary(name, digest, allowMissing = true) }) original
            else folder.resolve("player-$bundledIdentity").also {
                check(owned(it) && (it.isDirectory || it.mkdir() || it.isDirectory) && knownDlls(it)) { "播放器依赖目录不可用" }
            }
        }
        for ((name, digest) in expected) {
            val installed = File(player, name)
            check(owned(installed)) { "播放器依赖已重定向" }
            if (installed.isFile && engineSha256(installed) == digest) continue
            val part = Files.createTempFile(player.toPath(), ".mangaflow-", ".tmp")
            try {
                val input = if (name == mpv) original.resolve(name).inputStream() else resource(name)
                input.use { Files.copy(it, part, StandardCopyOption.REPLACE_EXISTING) }
                check(engineSha256(part.toFile()) == digest) { "播放器依赖校验失败：$name" }
                Files.move(part, installed.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } finally { Files.deleteIfExists(part) }
        }
        player
    }

    private val bundledIdentity by lazy {
        EnhancedAssetIdentity.digest(bundledLibraries.toSortedMap().entries.joinToString("|") { "${it.key}=${it.value}" }).take(24)
    }

    private val bundledLibraries by lazy {
        checkNotNull(MPVHandle::class.java.classLoader.getResourceAsStream("mpv-natives-windows-x64.txt"))
            .bufferedReader().useLines { lines ->
                lines.map(String::trim).filter { it.isNotEmpty() }.onEach {
                    check(Regex("[A-Za-z0-9_.+-]+\\.dll").matches(it))
                }.filter { it != "libmpv-2.dll" }.toList()
            }.also { check("mediampv.dll" in it) }.associateWith { name ->
                val digest = MessageDigest.getInstance("SHA-256")
                resource(name).use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val length = input.read(buffer)
                        if (length < 0) break
                        digest.update(buffer, 0, length)
                    }
                }
                digest.digest().joinToString("") { "%02x".format(it) }
            }
    }

    private fun resource(name: String) = MPVHandle::class.java.classLoader.getResourceAsStream(name)
        ?: error("安装包缺少播放器依赖 $name")

    private fun readiness(platform: Boolean, installed: Boolean) = when {
        !platform -> EngineReadiness.UNSUPPORTED
        installed -> EngineReadiness.READY_FOR_TRIAL
        else -> EngineReadiness.NOT_INSTALLED
    }

    enum class ExecutionBackend(val title: String) {
        CUDA_KERNELS("原生 CUDA"), TENSORRT("TensorRT 回退"), DIRECT_ML("DirectML"), UNKNOWN("计算后端未确认"),
    }

    data class FilterReceipt(
        val gpuName: String?,
        val spatial: ExecutionBackend?,
        val motion: ExecutionBackend?,
        val buildingTensorRtEngine: Boolean,
    )

    class FilterSession(
        val directory: File,
        val label: String,
        val filter: String,
        val stats: File,
        val weightName: String?,
        val scale: Int,
        val temporal: Boolean,
        val rifeCode: Int?,
        private val rifeWeightName: String?,
        val cudaReadback: Boolean,
        val vulkanOutput: Boolean = false,
    ) : AutoCloseable {
        /** The stats file belongs to this filter. Match the actual input and each ONNX basename. */
        fun receipt(text: String?, width: Int, height: Int): FilterReceipt? {
            val sourceLines = text?.lines() ?: return null
            val lines = sourceLines.map { it.trim().replaceFirst(statsStepPrefix, "") }
            if (lines.none { it.startsWith("Original Video Resolution: ${width}x$height;") }) return null
            val gpu = lines.firstOrNull { it.startsWith("GPU: ") }
                ?.removePrefix("GPU: ")?.filterNot(Char::isISOControl)?.take(100)?.takeIf(String::isNotBlank)
            fun backend(name: String, application: Int): ExecutionBackend = when {
                !cudaReadback && !vulkanOutput -> ExecutionBackend.DIRECT_ML
                sourceLines.getOrNull(application + 1)?.trimStart()?.startsWith("native kernels: ") == true ->
                    ExecutionBackend.CUDA_KERNELS
                lines.any { it.startsWith("Native kernels: $name (") } -> ExecutionBackend.CUDA_KERNELS
                lines.any { it.startsWith("Native kernels not used for $name: ") && it.endsWith("; using TensorRT") } ->
                    ExecutionBackend.TENSORRT
                else -> ExecutionBackend.UNKNOWN
            }
            val spatial = weightName?.let { name ->
                val applied = if (temporal) "Applied Temporal Model: $name (" else "Applied Model: $name;"
                val index = lines.indexOfFirst { it.startsWith(applied) }
                if (index >= 0) backend(name, index) else null
            }
            val motion = rifeWeightName?.let { name ->
                val applied = "Applied RIFE v$rifeCode Interpolation "
                val index = lines.indexOfFirst { line ->
                    line.startsWith(applied, ignoreCase = true) ||
                        line.startsWith("Padded to ") && line.substringAfter(", ").startsWith(applied, ignoreCase = true)
                }
                if (index >= 0) backend(name, index) else null
            }
            return FilterReceipt(gpu, spatial, motion, lines.any { it.contains("Building TensorRT engine") })
        }

        override fun close() { directory.deleteRecursively() }

        private companion object {
            // The pinned filter numbers each applied step, including native-kernel receipts.
            val statsStepPrefix = Regex("^\\d+\\.\\s+")
        }
    }

    private data class Weight(val path: String, val title: String, val bytes: Long, val sha256: String,
        val scale: Int = 2, val temporal: Boolean = false)
    private data class RifeWeight(val code: Int, val path: String, val title: String, val sha256: String)

    companion object {
        const val VERSION = "3.12.3"
        const val RIFE_ID = DesktopRealtimeRifeModels.FULL_ID
        private const val HOST_VERSION = "$VERSION-2"
        const val SOURCE = "https://github.com/the-database/mpv-AnimeJaNai/releases/tag/$VERSION"
        private const val downloads = "https://github.com/the-database/mpv-AnimeJaNai/releases/download/$VERSION"
        private val portable = DesktopEnginePackage(EnhancementEngineIds.DESKTOP_REALTIME, VERSION, "",
            "$downloads/mpv-upscale-2x_animejanai-full-package-$VERSION.7z.001",
            "3f6466aca9da824735e6455fe025f7de3505c8e95012590b3539101814509413", 229_331_542)
        private val rifePack = DesktopEnginePackage(EnhancementEngineIds.DESKTOP_REALTIME_RIFE, VERSION, "",
            "$downloads/component-rife.7z", "ad673f26e4d5922448d128f19307c6609998a0cf64deea54b31f9e0959cfa99e", 462_444_574)
        private val videoWeights = linkedMapOf(
            "performance" to Weight("animejanai/onnx/2x_AnimeJaNai_HD_V3.1_Performance_SPANF3_b5f48_unshuffle_fp16.onnx",
                "AnimeJaNai HD V3.1 Performance", 740_318, "7b804d87320f37b7269d6e27796046fbd975e95e2aa1f65d5557f52a36282716"),
            "balanced" to Weight("animejanai/onnx/2x_AnimeJaNai_HD_V3.1_Balanced_SPANF3_b8f64_unshuffle_fp16.onnx",
                "AnimeJaNai HD V3.1 Balanced", 1_971_970, "b308e93c3dda3c4f9f968295b2b7b8d1c0583a711bca53a08d51134d9d1cbd5c"),
            "temporalfix-s1" to Weight("animejanai/onnx/temporalfix_s1_v1.1_op18_fp16.onnx",
                "TemporalFix S1 v1.1 · 1×", 1_200_722, "90deed0d4b672c918e112a760107455a9a1689db22b5b45311b23953ab3dd35f",
                scale = 1, temporal = true),
        )
        private val rifeWeights = linkedMapOf(
            RIFE_ID to RifeWeight(422, "animejanai/rife/rife_v4.22.onnx", "RIFE v4.22",
                "77700a2395ac91d88bf1b886fb144e14cfbca9daf9312f2a460ddd2e7e0d0f8e"),
            DesktopRealtimeRifeModels.LITE_ID to RifeWeight(4221, "animejanai/rife/rife_v4.22_lite.onnx", "RIFE v4.22 Lite",
                "a1e22fb7e6efdfdbdf1179c7f203428a1d808083479f0b23fb923ed6467b3995"),
        )
        private val cudaPackFiles = mapOf(
            "inference/aji.dll" to "8f980e8aead754040331d8a0d13ca02f954b8033f2a811831079baf48e653a34",
            "inference/aji_trt.dll" to "21b1d17ae47e85e7aba904fb026706f43e942ac060ada8adfcdbc5c876dc0a53",
            "inference/aji-runtime.json" to "781e535d09b3a58c128ef2ecfdba6c21df91bfd5e8b51fb2aec3bee35bd43bfe",
            "runtime/packs/trt-runtime/11.4.0.106-cuda13.4/.pack.json" to
                "b07d23ff04efc5a8815004a4cb191851e50118d372a635522432ddbc1b42e507",
            "runtime/packs/trt-sm120/11.4.0.106/.pack.json" to
                "7c7a72432782834b5ca0944ca8efa01f343d5a15ae4193d0f9b7c954bf910855",
        )
        private val cudaRuntimeSizes = mapOf(
            "runtime/packs/trt-runtime/11.4.0.106-cuda13.4/cudart64_13.dll" to 551024L,
            "runtime/packs/trt-runtime/11.4.0.106-cuda13.4/nvinfer_11.dll" to 394814576L,
            "runtime/packs/trt-runtime/11.4.0.106-cuda13.4/nvinfer_plugin_11.dll" to 45633136L,
            "runtime/packs/trt-runtime/11.4.0.106-cuda13.4/nvonnxparser_11.dll" to 2241648L,
            "runtime/packs/trt-runtime/11.4.0.106-cuda13.4/trtexec.exe" to 981104L,
            "runtime/packs/trt-sm120/11.4.0.106/nvinfer_builder_resource_sm120_11.dll" to 269390448L,
        )
        private val frameIdRuntimeFiles = mapOf(
            "libmpv-2.dll" to "cd1268612465c643d7cb6b7963cecabd95745ad11ac3a0db6171e0fce9771acf",
            "animejanai/inference/aji.dll" to "20b439b2a1181fa5ae60d747c1b90ab356c9883a762ddd42523db55160d7e078",
            "animejanai/inference/aji_cuda.dll" to "dd3bc141ca57657cb5464ceae4bff370a7b92ce4773a96af3939301085192cae",
            "animejanai/inference/cudart64_13.dll" to "05bfafcb97bd53b0089568a96e1e5bd6921637bd0853ff7f5342bd31a6a16890",
        )
        private val runtimeFiles = mapOf(
            "libmpv-2.dll" to "e4cecd94750a9eb23a8686fdd9e4a8dfcc8b63fbdcd6cfdcb03698193e9c9c58",
            "License.txt" to "af12b683565da402c7c5936c7c965229e5255002d5d5ffdd4ac5323b4d975558",
            "animejanai/inference/aji.dll" to "8f980e8aead754040331d8a0d13ca02f954b8033f2a811831079baf48e653a34",
            "animejanai/inference/aji_dml.dll" to "b6ff6f05bf9909074b97b481083fbd05e93a11573b351cb48b0c7c801729c02a",
            "animejanai/inference/DirectML.dll" to "9c9e6d822561c6c41b90e6994b3e8857cf1d66dbfb1e0c4c799c7c89b4e92da1",
            "animejanai/inference/DirectML_LICENSE.txt" to "a05138e3a085ff60a44881eedfa58dccb03ecc1d7b1f6ae888418e8c2fec4b8d",
            "animejanai/inference/onnxruntime.dll" to "e7eedec6a6f26dc39dc948276a75ef6d2bee3fff944d874ceed0bbd3b97bff40",
            "animejanai/onnx/vs_temporalfix_LICENSE.txt" to "e9069d4929f3d56d8b0722cc38f55106f32570b3ca67f2bbcc6c1f139e2557ea",
        ) + videoWeights.values.associate { it.path to it.sha256 }
        // The originally shipped 3.12.3 host predates the TemporalFix component and its license additions.
        private val previousRuntimeFiles = runtimeFiles - setOf("License.txt", "animejanai/inference/DirectML_LICENSE.txt",
            "animejanai/onnx/vs_temporalfix_LICENSE.txt", videoWeights.getValue("temporalfix-s1").path)
        private val installLock = Mutex()
        private val processLock = Any()
        private var processStarted = false
        @Volatile private var selectedNative: File? = null
        @Volatile private var selectedFrameIdRuntime: File? = null
        @Volatile private var processIssue: String? = null
        private var pendingReceipt: File? = null

        private fun isWindows() = System.getProperty("os.name", "").startsWith("Windows", ignoreCase = true) &&
            System.getProperty("os.arch") in setOf("amd64", "x86_64")
    }
}

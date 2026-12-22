package dev.mangaflow.enhancement.engine

import dev.mangaflow.enhancement.FrameQuality
import dev.mangaflow.platform.storage.StorageFile

/** Live player models are not interchangeable with installed offline video weights. */
internal fun EngineInventory.offlineVideoFrameModel(
    descriptor: EngineDescriptor, quality: FrameQuality,
): EngineModel? {
    val version = when (quality) {
        FrameQuality.LIGHT -> "4.25-lite"
        FrameQuality.BALANCED, FrameQuality.FINE -> "4.22"
        FrameQuality.ULTRA -> "4.26"
    }
    val ensemble = quality == FrameQuality.FINE || quality == FrameQuality.ULTRA
    val file = "rife_v${version.replace("-lite", "_lite")}${if (ensemble) "_ensemble" else ""}.onnx"
    return frameModels.firstOrNull { model ->
        if (descriptor.videoOutput == EngineVideoContainer.MP4)
            model.engineId == EnhancementEngineIds.ANDROID_RIFE && model.version == version
        else model.engineId == descriptor.id && StorageFile(model.path).name == file
    }
}

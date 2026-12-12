#include "interop.h"
#include <android/hardware_buffer.h>
#include <EGL/eglext.h>
#include <GLES2/gl2ext.h>
#include <GLES3/gl3.h>
#include <algorithm>
#include <array>
#include <chrono>
#include <cstring>
#include <memory>
#include <string_view>

namespace rife {
namespace {
// ncnn's compact Vulkan headers omit VK_QUEUE_FAMILY_FOREIGN_EXT.
constexpr uint32_t foreignFamily = ~2u;
constexpr EGLTimeKHR glFenceBudgetNanos = 50'000'000;
using Clock = std::chrono::steady_clock;

int64_t elapsedNanos(Clock::time_point start) {
    return std::chrono::duration_cast<std::chrono::nanoseconds>(Clock::now() - start).count();
}

bool supportsEglFence(EGLDisplay display) {
    const char* extensions = eglQueryString(display, EGL_EXTENSIONS);
    if (!extensions) return false;
    std::string_view tokens(extensions);
    constexpr std::string_view fence = "EGL_KHR_fence_sync";
    while (!tokens.empty()) {
        const size_t space = tokens.find(' ');
        if (tokens.substr(0, space) == fence) return true;
        if (space == std::string_view::npos) break;
        tokens.remove_prefix(space + 1);
    }
    return false;
}

template<class F>
F extension(const char* name) {
    return reinterpret_cast<F>(eglGetProcAddress(name));
}

bool bindTexture(EGLDisplay display, AHardwareBuffer* buffer, GLuint texture) {
    const auto clientBuffer = extension<PFNEGLGETNATIVECLIENTBUFFERANDROIDPROC>("eglGetNativeClientBufferANDROID");
    const auto createImage = extension<PFNEGLCREATEIMAGEKHRPROC>("eglCreateImageKHR");
    const auto destroyImage = extension<PFNEGLDESTROYIMAGEKHRPROC>("eglDestroyImageKHR");
    const auto bindImage = extension<PFNGLEGLIMAGETARGETTEXTURE2DOESPROC>("glEGLImageTargetTexture2DOES");
    if (!clientBuffer || !createImage || !destroyImage || !bindImage) return false;
    const auto client = clientBuffer(buffer);
    if (!client) return false;
    const EGLImageKHR sibling = createImage(display, EGL_NO_CONTEXT, EGL_NATIVE_BUFFER_ANDROID, client, nullptr);
    if (sibling == EGL_NO_IMAGE_KHR) return false;
    GLint original = 0;
    glGetIntegerv(GL_TEXTURE_BINDING_2D, &original);
    glBindTexture(GL_TEXTURE_2D, texture);
    bindImage(GL_TEXTURE_2D, sibling);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    glBindTexture(GL_TEXTURE_2D, original);
    // Both the texture sibling and the dedicated Vulkan memory hold their own references.
    destroyImage(display, sibling);
    return glGetError() == GL_NO_ERROR;
}
}

Interop::Interop(const ncnn::VulkanDevice* device, const ncnn::Pipeline& unpack, const ncnn::Pipeline& decide)
    : device(device), unpack(unpack), decide(decide), logical(device->vkdevice()), family(device->info.compute_queue_family_index()),
      context(eglGetCurrentContext()), display(eglGetCurrentDisplay()) {}

Interop::~Interop() {
    if (context != EGL_NO_CONTEXT && context == eglGetCurrentContext()) {
        if (readFbo) glDeleteFramebuffers(1, &readFbo);
        if (input) glDeleteTextures(1, &input);
    }
    if (pool) ncnn::vkDestroyCommandPool(logical, pool, nullptr);
    if (descriptors) ncnn::vkDestroyDescriptorPool(logical, descriptors, nullptr);
    if (fence) ncnn::vkDestroyFence(logical, fence, nullptr);
    for (auto* surface : {&fromGL, &toGL}) {
        if (surface->image) ncnn::vkDestroyImage(logical, surface->image, nullptr);
        if (surface->memory) ncnn::vkFreeMemory(logical, surface->memory, nullptr);
    }
}

bool Interop::allocate(Image& target, GLuint texture, VkImageUsageFlags usage) {
    AHardwareBuffer_Desc desc{};
    desc.width = extent.width;
    desc.height = extent.height;
    desc.layers = 1;
    desc.format = AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM;
    desc.usage = AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE | AHARDWAREBUFFER_USAGE_GPU_COLOR_OUTPUT;
    AHardwareBuffer* buffer = nullptr;
    if (AHardwareBuffer_allocate(&desc, &buffer) != 0 || !buffer) return false;
    std::unique_ptr<AHardwareBuffer, decltype(&AHardwareBuffer_release)> owner(buffer, AHardwareBuffer_release);

    VkAndroidHardwareBufferFormatPropertiesANDROID format{VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_FORMAT_PROPERTIES_ANDROID};
    VkAndroidHardwareBufferPropertiesANDROID props{VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_PROPERTIES_ANDROID};
    props.pNext = &format;
    if (device->vkGetAndroidHardwareBufferPropertiesANDROID(logical, buffer, &props) != VK_SUCCESS ||
        !props.memoryTypeBits || format.format != VK_FORMAT_R8G8B8A8_UNORM) return false;
    VkExternalMemoryImageCreateInfo external{VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_IMAGE_CREATE_INFO};
    external.handleTypes = VK_EXTERNAL_MEMORY_HANDLE_TYPE_ANDROID_HARDWARE_BUFFER_BIT_ANDROID;
    VkImageCreateInfo image{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
    image.pNext = &external;
    image.imageType = VK_IMAGE_TYPE_2D;
    image.format = format.format;
    image.extent = extent;
    image.mipLevels = image.arrayLayers = 1;
    image.samples = VK_SAMPLE_COUNT_1_BIT;
    image.tiling = VK_IMAGE_TILING_OPTIMAL;
    image.usage = usage | VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT;
    image.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    image.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    if (ncnn::vkCreateImage(logical, &image, nullptr, &target.image) != VK_SUCCESS) return false;
    // AHB import uses the queried allocation, not vkGetImageMemoryRequirements
    // (which must not be called on an unbound Android hardware buffer image).
    VkImportAndroidHardwareBufferInfoANDROID import{VK_STRUCTURE_TYPE_IMPORT_ANDROID_HARDWARE_BUFFER_INFO_ANDROID};
    import.buffer = buffer;
    VkMemoryDedicatedAllocateInfo dedicated{VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO};
    dedicated.pNext = &import;
    dedicated.image = target.image;
    VkMemoryAllocateInfo allocation{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
    allocation.pNext = &dedicated;
    allocation.allocationSize = props.allocationSize;
    allocation.memoryTypeIndex = device->find_memory_index(props.memoryTypeBits, 0, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT, 0);
    return allocation.memoryTypeIndex < 32 &&
        ncnn::vkAllocateMemory(logical, &allocation, nullptr, &target.memory) == VK_SUCCESS &&
        ncnn::vkBindImageMemory(logical, target.image, target.memory, 0) == VK_SUCCESS &&
        bindTexture(display, buffer, texture);
}

bool Interop::configure(int width, int height, GLuint output) {
    if (context == EGL_NO_CONTEXT || display == EGL_NO_DISPLAY || !output ||
        !device->info.support_VK_ANDROID_external_memory_android_hardware_buffer() ||
        !device->info.support_VK_EXT_queue_family_foreign() || !device->vkGetAndroidHardwareBufferPropertiesANDROID)
        return false;
    const char* version = reinterpret_cast<const char*>(glGetString(GL_VERSION));
    es3 = version && std::strstr(version, "OpenGL ES 3.");
    if (supportsEglFence(display)) {
        createGlFence = extension<PFNEGLCREATESYNCKHRPROC>("eglCreateSyncKHR");
        waitGlFence = extension<PFNEGLCLIENTWAITSYNCKHRPROC>("eglClientWaitSyncKHR");
        destroyGlFence = extension<PFNEGLDESTROYSYNCKHRPROC>("eglDestroySyncKHR");
    }
    extent = {static_cast<uint32_t>(width), static_cast<uint32_t>(height), 1};
    sampleStepX = std::max(1, width / 48);
    sampleStepY = std::max(1, height / 48);
    sampleCount = ((width + sampleStepX - 1) / sampleStepX) * ((height + sampleStepY - 1) / sampleStepY);
    glGenTextures(1, &input);
    glGenFramebuffers(1, &readFbo);
    if (!input || !readFbo || !allocate(fromGL, input, VK_IMAGE_USAGE_TRANSFER_SRC_BIT) ||
        !allocate(toGL, output, VK_IMAGE_USAGE_TRANSFER_DST_BIT)) return false;

    // Match ncnn's descriptor layout flags. Older drivers bind two reusable
    // sets; KHR_push_descriptor layouts cannot be allocated from a pool.
    if (device->info.support_VK_KHR_push_descriptor()) {
        if (!device->vkCmdPushDescriptorSetKHR) return false;
    } else {
        const VkDescriptorPoolSize size{VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 6};
        VkDescriptorPoolCreateInfo info{VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO};
        info.maxSets = 2;
        info.poolSizeCount = 1;
        info.pPoolSizes = &size;
        if (ncnn::vkCreateDescriptorPool(logical, &info, nullptr, &descriptors) != VK_SUCCESS) return false;
        const VkDescriptorSetLayout layouts[] = {unpack.descriptorset_layout(), decide.descriptorset_layout()};
        VkDescriptorSetAllocateInfo bindings{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO};
        bindings.descriptorPool = descriptors;
        bindings.descriptorSetCount = 2;
        bindings.pSetLayouts = layouts;
        if (ncnn::vkAllocateDescriptorSets(logical, &bindings, sets) != VK_SUCCESS) return false;
    }
    VkCommandPoolCreateInfo poolInfo{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO};
    poolInfo.queueFamilyIndex = family;
    if (ncnn::vkCreateCommandPool(logical, &poolInfo, nullptr, &pool) != VK_SUCCESS) return false;
    VkCommandBufferAllocateInfo allocate{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};
    allocate.commandPool = pool;
    allocate.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
    allocate.commandBufferCount = 1;
    VkFenceCreateInfo sync{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
    return ncnn::vkAllocateCommandBuffers(logical, &allocate, &cmd) == VK_SUCCESS &&
        ncnn::vkCreateFence(logical, &sync, nullptr, &fence) == VK_SUCCESS;
}

bool Interop::capture(GLuint source, ncnn::VkMat& packed, const Capture& pair, HandoffTiming& timing) {
    if (eglGetCurrentContext() != context || !source) return false;
    const auto copyStart = Clock::now();
    const GLenum target = es3 ? GL_READ_FRAMEBUFFER : GL_FRAMEBUFFER;
    GLint oldFbo = 0, oldTexture = 0;
    glGetIntegerv(es3 ? GL_READ_FRAMEBUFFER_BINDING : GL_FRAMEBUFFER_BINDING, &oldFbo);
    glGetIntegerv(GL_TEXTURE_BINDING_2D, &oldTexture);
    glBindFramebuffer(target, readFbo);
    glFramebufferTexture2D(target, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, source, 0);
    const bool complete = glCheckFramebufferStatus(target) == GL_FRAMEBUFFER_COMPLETE;
    if (complete) {
        glBindTexture(GL_TEXTURE_2D, input);
        glCopyTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, 0, 0, extent.width, extent.height);
        glBindTexture(GL_TEXTURE_2D, oldTexture);
    }
    glFramebufferTexture2D(target, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, 0, 0);
    glBindFramebuffer(target, oldFbo);
    timing.submitNanos += elapsedNanos(copyStart);
    return complete && glGetError() == GL_NO_ERROR && transfer(packed, &pair, timing);
}

bool Interop::publish(ncnn::VkMat& packed, HandoffTiming& timing) {
    return eglGetCurrentContext() == context && transfer(packed, nullptr, timing);
}

namespace {
void transition(VkCommandBuffer cmd, ncnn::VkMat& mat, VkPipelineStageFlags stage, VkAccessFlags access) {
    VkBufferMemoryBarrier barrier{VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER};
    barrier.srcAccessMask = mat.data->access_flags;
    barrier.dstAccessMask = access;
    barrier.srcQueueFamilyIndex = barrier.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    barrier.buffer = mat.buffer();
    barrier.offset = mat.buffer_offset();
    barrier.size = mat.buffer_capacity();
    ncnn::vkCmdPipelineBarrier(cmd, mat.data->stage_flags, stage, 0, 0, nullptr, 1, &barrier, 0, nullptr);
    // Keep ncnn's automatic barriers valid for the next extractor/packer.
    mat.data->access_flags = access;
    mat.data->stage_flags = stage;
}

template<size_t N>
void bindBuffers(VkCommandBuffer cmd, const ncnn::Pipeline& pipeline, VkDescriptorSet set,
    const std::array<const ncnn::VkMat*, N>& mats) {
    std::array<VkDescriptorBufferInfo, N> buffers{};
    std::array<VkWriteDescriptorSet, N> writes{};
    for (uint32_t i = 0; i < N; ++i) {
        const auto& mat = *mats[i];
        buffers[i] = {mat.buffer(), mat.buffer_offset(), mat.buffer_capacity()};
        writes[i].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
        writes[i].dstSet = set;
        writes[i].dstBinding = i;
        writes[i].descriptorCount = 1;
        writes[i].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
        writes[i].pBufferInfo = &buffers[i];
    }
    ncnn::vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_COMPUTE, pipeline.pipeline());
    if (set) {
        ncnn::vkUpdateDescriptorSets(pipeline.vkdev->vkdevice(), N, writes.data(), 0, nullptr);
        ncnn::vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_COMPUTE, pipeline.pipeline_layout(),
            0, 1, &set, 0, nullptr);
    } else {
        pipeline.vkdev->vkCmdPushDescriptorSetKHR(cmd, VK_PIPELINE_BIND_POINT_COMPUTE,
            pipeline.pipeline_layout(), 0, N, writes.data());
    }
}
}

// Use the capture command buffer for all three stages. ncnn::VkCompute has no
// public host-read barrier API without also enqueueing a host copy.
void Interop::classify(ncnn::VkMat& packed, const Capture& pair) {
    constexpr auto compute = VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT;
    transition(cmd, packed, compute, VK_ACCESS_SHADER_READ_BIT);
    transition(cmd, pair.current, compute, VK_ACCESS_SHADER_WRITE_BIT);
    transition(cmd, pair.previous, compute, VK_ACCESS_SHADER_READ_BIT);
    transition(cmd, pair.stats, compute, VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_SHADER_WRITE_BIT);
    bindBuffers<4>(cmd, unpack, sets[0], {&packed, &pair.current, &pair.previous, &pair.stats});
    const int32_t shape[] = {packed.w, packed.h, pair.current.w, pair.current.h,
        static_cast<int32_t>(pair.current.cstep), pair.compare ? 1 : 0, sampleStepX, sampleStepY};
    ncnn::vkCmdPushConstants(cmd, unpack.pipeline_layout(), VK_SHADER_STAGE_COMPUTE_BIT, 0, sizeof(shape), shape);
    const uint32_t x = unpack.local_size_x(), y = unpack.local_size_y();
    // unpack.comp consumes two rows per invocation with a single workgroup motion vote.
    const uint32_t rows = y * 2;
    ncnn::vkCmdDispatch(cmd, (pair.current.w + x - 1) / x, (pair.current.h + rows - 1) / rows, 1);
    if (!pair.compare) return;

    transition(cmd, pair.stats, compute, VK_ACCESS_SHADER_READ_BIT);
    transition(cmd, pair.decision, compute, VK_ACCESS_SHADER_WRITE_BIT);
    bindBuffers<2>(cmd, decide, sets[1], {&pair.stats, &pair.decision});
    ncnn::vkCmdPushConstants(cmd, decide.pipeline_layout(), VK_SHADER_STAGE_COMPUTE_BIT,
        0, sizeof(sampleCount), &sampleCount);
    ncnn::vkCmdDispatch(cmd, 1, 1, 1);
    transition(cmd, pair.decision, VK_PIPELINE_STAGE_HOST_BIT, VK_ACCESS_HOST_READ_BIT);
}

bool Interop::waitForGl(HandoffTiming& timing) {
    if (createGlFence && waitGlFence && destroyGlFence) {
        const EGLSyncKHR sync = createGlFence(display, EGL_SYNC_FENCE_KHR, nullptr);
        if (sync != EGL_NO_SYNC_KHR) {
            const EGLint result = waitGlFence(display, sync, EGL_SYNC_FLUSH_COMMANDS_BIT_KHR, glFenceBudgetNanos);
            const EGLBoolean destroyed = destroyGlFence(display, sync);
            if (destroyed != EGL_TRUE) return false;
            // No Vulkan commands have been submitted on this path when GL is late.
            if (result == EGL_TIMEOUT_EXPIRED_KHR) {
                timing.glFenceTimedOut = true;
                return false;
            }
            if (result == EGL_CONDITION_SATISFIED_KHR) return true;
        }
        // Preserve the synchronous path on drivers that cannot create/client-wait
        // this fence despite advertising it. Try the extension only once there.
        eglGetError();
        createGlFence = nullptr;
    }
    glFinish();
    return true;
}

bool Interop::transfer(ncnn::VkMat& packed, const Capture* pair, HandoffTiming& timing) {
    // Media3 returns the preceding output before accepting a new input. Its draws and
    // the new input copy are ordered in this GL context, so the capture fence covers
    // both. No new consumer can see toGL until the first publish returns. Subsequent
    // ticks in the same pair must still fence each use of that shared output texture.
    const bool capture = pair != nullptr;
    const bool wait = capture || !outputCoveredByCapture;
    outputCoveredByCapture = false;
    if (wait) {
        const auto glWaitStarted = Clock::now();
        const bool glReady = waitForGl(timing);
        timing.waitNanos += elapsedNanos(glWaitStarted);
        if (!glReady) return false;
    }
    const auto submitStarted = Clock::now();
    if (glGetError() != GL_NO_ERROR || ncnn::vkResetCommandPool(logical, pool, 0) != VK_SUCCESS ||
        ncnn::vkResetFences(logical, 1, &fence) != VK_SUCCESS) return false;
    VkCommandBufferBeginInfo begin{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
    begin.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    if (ncnn::vkBeginCommandBuffer(cmd, &begin) != VK_SUCCESS) return false;
    const VkImageLayout layout = capture ? VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL : VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
    const VkAccessFlags imageAccess = capture ? VK_ACCESS_TRANSFER_READ_BIT : VK_ACCESS_TRANSFER_WRITE_BIT;
    VkImageMemoryBarrier image{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
    image.image = capture ? fromGL.image : toGL.image;
    image.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
    image.srcQueueFamilyIndex = foreignFamily;
    image.dstQueueFamilyIndex = family;
    image.oldLayout = capture ? VK_IMAGE_LAYOUT_GENERAL : VK_IMAGE_LAYOUT_UNDEFINED;
    image.newLayout = layout;
    image.dstAccessMask = imageAccess;
    ncnn::vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
        0, 0, nullptr, 0, nullptr, 1, &image);

    transition(cmd, packed, VK_PIPELINE_STAGE_TRANSFER_BIT,
        capture ? VK_ACCESS_TRANSFER_WRITE_BIT : VK_ACCESS_TRANSFER_READ_BIT);
    VkBufferImageCopy region{};
    region.bufferOffset = packed.buffer_offset();
    region.imageSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
    region.imageExtent = extent;
    if (capture) {
        if (pair->compare) {
            transition(cmd, pair->stats, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_WRITE_BIT);
            ncnn::vkCmdFillBuffer(cmd, pair->stats.buffer(), pair->stats.buffer_offset(), 8, 0);
        }
        ncnn::vkCmdCopyImageToBuffer(cmd, image.image, layout, packed.buffer(), 1, &region);
    } else {
        ncnn::vkCmdCopyBufferToImage(cmd, packed.buffer(), image.image, layout, 1, &region);
    }
    image.srcQueueFamilyIndex = family;
    image.dstQueueFamilyIndex = foreignFamily;
    image.oldLayout = layout;
    image.newLayout = VK_IMAGE_LAYOUT_GENERAL;
    image.srcAccessMask = imageAccess;
    image.dstAccessMask = 0;
    ncnn::vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT,
        0, 0, nullptr, 0, nullptr, 1, &image);
    if (pair) classify(packed, *pair);
    if (ncnn::vkEndCommandBuffer(cmd) != VK_SUCCESS) return false;
    VkSubmitInfo work{VK_STRUCTURE_TYPE_SUBMIT_INFO};
    work.commandBufferCount = 1;
    work.pCommandBuffers = &cmd;
    VkQueue queue = device->acquire_queue(family);
    if (!queue) return false;
    const auto submitted = ncnn::vkQueueSubmit(queue, 1, &work, fence);
    device->reclaim_queue(family, queue);
    timing.submitNanos += elapsedNanos(submitStarted);
    if (submitted != VK_SUCCESS) return false;
    const auto vkWaitStarted = Clock::now();
    const auto result = ncnn::vkWaitForFences(logical, 1, &fence, VK_TRUE, UINT64_MAX);
    timing.waitNanos += elapsedNanos(vkWaitStarted);
    outputCoveredByCapture = capture && result == VK_SUCCESS;
    return result == VK_SUCCESS;
}
}

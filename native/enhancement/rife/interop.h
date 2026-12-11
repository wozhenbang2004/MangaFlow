#pragma once

#if !defined(__ANDROID__) || __ANDROID_API__ < 26
#error "Shared RIFE textures require an Android target of API 26 or later"
#endif

#include <gpu.h>
#include <pipeline.h>
#include <EGL/egl.h>
#include <GLES2/gl2.h>

namespace rife {

struct Capture {
    ncnn::VkMat& current;
    ncnn::VkMat& previous;
    ncnn::VkMat& stats;
    ncnn::VkMat& decision;
    uint32_t samples;
    bool compare;
};

// The player owns the output GL texture. Only the input texture and the
// temporary read framebuffer below are owned by this GL context.
class Interop final {
public:
    Interop(const ncnn::VulkanDevice* device, const ncnn::Pipeline& unpack, const ncnn::Pipeline& decide);
    ~Interop();
    Interop(const Interop&) = delete;
    Interop& operator=(const Interop&) = delete;

    bool configure(int width, int height, GLuint output);
    bool capture(GLuint source, ncnn::VkMat& packed, const Capture& pair);
    bool publish(ncnn::VkMat& packed);

private:
    struct Image {
        VkImage image = VK_NULL_HANDLE;
        VkDeviceMemory memory = VK_NULL_HANDLE;
    };
    bool allocate(Image& image, GLuint texture, VkImageUsageFlags usage);
    bool transfer(ncnn::VkMat& packed, const Capture* pair);
    void classify(ncnn::VkMat& packed, const Capture& pair);

    const ncnn::VulkanDevice* device;
    const ncnn::Pipeline& unpack;
    const ncnn::Pipeline& decide;
    const VkDevice logical;
    const uint32_t family;
    const EGLContext context;
    const EGLDisplay display;
    GLuint input = 0;
    GLuint readFbo = 0;
    VkExtent3D extent{};
    Image fromGL, toGL;
    VkDescriptorPool descriptors = VK_NULL_HANDLE;
    VkDescriptorSet sets[2]{};
    VkCommandPool pool = VK_NULL_HANDLE;
    VkCommandBuffer cmd = VK_NULL_HANDLE;
    VkFence fence = VK_NULL_HANDLE;
    bool es3 = false;
};
}

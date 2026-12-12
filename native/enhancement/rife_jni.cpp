// RIFE v4.6 flownet and Warp shader contract from nihui/rife-ncnn-vulkan
// a7532fc3f9f8f008cd6eecd6f2ffe2a9698e0cf7, MIT.
#include <jni.h>
#include <algorithm>
#include <chrono>

#include <memory>
#include <new>
#include <vector>
#include <command.h>
#include <gpu.h>
#include <layer.h>
#include <net.h>
#include <pipeline.h>

#include "rife/interop.h"
#include "rife_warp_shader.h"
#include "rife_unpack_shader.h"
#include "rife_decide_shader.h"
#include "rife_time_shader.h"
#include "rife_pack_shader.h"

const ncnn::VulkanDevice* mangaflow_vulkan_device();

namespace {
// RIFE's inputs are padded dynamically; retain full source pixels within the
// admitted 1080p envelope shared with AndroidLiveRifeVulkan.
constexpr int kMaximumPixels = 1920 * 1080;
constexpr int kMaximumSide = 1920;
using Clock = std::chrono::steady_clock;

int64_t elapsedNanos(Clock::time_point start) {
    return std::chrono::duration_cast<std::chrono::nanoseconds>(Clock::now() - start).count();
}

// These receipts belong to the GL caller that issued the last native operation.
// Reading them is optional, so older Kotlin/native combinations keep playing.
struct StageTiming {
    enum class Stage : jlong { None = 0, Capture = 1, Output = 2 };
    Stage stage = Stage::None;
    rife::HandoffTiming handoff;
    int64_t inferenceRecordNanos = -1;
    int64_t inferenceSubmitWaitNanos = -1;
    int64_t pairKind = -1;
};

thread_local StageTiming lastStage;

class Warp final : public ncnn::Layer {
public:
    Warp() {
        support_vulkan = true;
        support_vulkan_packing = false;
    }

    int create_pipeline(const ncnn::Option& options) override {
        if (!vkdev) return -1;
        std::vector<uint32_t> spirv;
        if (ncnn::compile_spirv_module(kRifeWarpShader, options, spirv) != 0 || spirv.empty()) return -1;
        auto candidate = std::unique_ptr<ncnn::Pipeline>(new (std::nothrow) ncnn::Pipeline(vkdev));
        if (!candidate) return -1;
        candidate->set_optimal_local_size_xyz();
        std::vector<ncnn::vk_specialization_type> specializations;
        const int result = candidate->create(spirv.data(), spirv.size() * sizeof(uint32_t), specializations);
        if (result == 0) pipeline = std::move(candidate);
        return result;
    }

    int destroy_pipeline(const ncnn::Option&) override {
        pipeline.reset();
        return 0;
    }

    int forward(const std::vector<ncnn::VkMat>& source, std::vector<ncnn::VkMat>& results,
        ncnn::VkCompute& commands, const ncnn::Option& options) const override {
        if (!pipeline || source.size() != 2 || results.size() != 1) return -1;
        const auto& image = source[0];
        const auto& flow = source[1];
        if (image.dims != 3 || flow.dims != 3 || image.w != flow.w || image.h != flow.h ||
            image.cstep != flow.cstep || image.elempack != 1 || flow.elempack != 1 || flow.c < 2) return -1;

        auto& output = results[0];
        output.create(image.w, image.h, image.c, image.elemsize, image.elempack, options.blob_vkallocator);
        if (output.empty() || output.cstep != image.cstep) return -100;
        std::vector<ncnn::VkMat> bindings{image, flow, output};
        std::vector<ncnn::vk_constant_type> constants(4);
        constants[0].i = output.w;
        constants[1].i = output.h;
        constants[2].i = output.c;
        constants[3].i = output.cstep;
        commands.record_pipeline(pipeline.get(), bindings, constants, output);
        return 0;
    }

private:
    std::unique_ptr<ncnn::Pipeline> pipeline;
};

ncnn::Layer* create_warp(void*) {
    return new (std::nothrow) Warp;
}

struct Frames {
    explicit Frames(const ncnn::VulkanDevice* device)
        : unpack(device), decide(device), time(device), pack(device), bridge(device, unpack, decide),
          timeConstants(3), packConstants(4) {}

    static bool compile(ncnn::Pipeline& pipeline, const char* shader, const ncnn::Option& options,
        bool scalar = false) {
        std::vector<uint32_t> spirv;
        if (ncnn::compile_spirv_module(shader, options, spirv) != 0 || spirv.empty()) return false;
        if (scalar) pipeline.set_local_size_xyz(1, 1, 1);
        else pipeline.set_optimal_local_size_xyz(8, 8, 1);
        return pipeline.create(spirv.data(), spirv.size() * sizeof(uint32_t), {}) == 0;
    }

    bool configure(int width, int height, GLuint output, const ncnn::Option& options) {
        if (!compile(unpack, kUnpackShader, options) || !compile(decide, kDecideShader, options, true) ||
            !compile(time, kTimeShader, options) || !compile(pack, kPackShader, options) ||
            !bridge.configure(width, height, output)) return false;
        const int paddedWidth = (width + 31) & ~31;
        const int paddedHeight = (height + 31) & ~31;
        timeConstants[0].i = paddedWidth;
        timeConstants[1].i = paddedHeight;
        packConstants[0].i = width;
        packConstants[1].i = height;
        packConstants[2].i = paddedWidth;
        auto* allocator = options.blob_vkallocator;
        for (auto& frame : rgb)
            frame.create(paddedWidth, paddedHeight, 3, size_t{4}, 1, allocator);
        timestep.create(paddedWidth, paddedHeight, 1, size_t{4}, 1, allocator);
        packed.create(width, height, size_t{4}, 1, allocator);
        stats.create(2, size_t{4}, 1, allocator);
        // 20261020 VkStagingAllocator allocates mapped STORAGE_BUFFERs with
        // HOST_VISIBLE | HOST_COHERENT. No image, tensor or counter is staged.
        decision.create(1, size_t{4}, 1, options.staging_vkallocator);
        return !rgb[0].empty() && !rgb[1].empty() && !timestep.empty() && !packed.empty() && !stats.empty() &&
            !decision.empty() && decision.allocator->mappable && decision.allocator->coherent &&
            decision.data->mapped_ptr != nullptr;
    }

    ncnn::Pipeline unpack, decide, time, pack;
    ncnn::VkMat rgb[2], packed, timestep, stats, decision;
    rife::Interop bridge;
    std::vector<ncnn::vk_constant_type> timeConstants, packConstants;
    float completedFraction = -1.f;
    bool valid[2]{};
};

struct Model {
    explicit Model(const ncnn::VulkanDevice* value) : device(value),
        blob(device->acquire_blob_allocator()), staging(device->acquire_staging_allocator()) {}
    ~Model() {
        frames.reset();
        net.clear();
        if (blob) device->reclaim_blob_allocator(blob);
        if (staging) device->reclaim_staging_allocator(staging);
    }

    const ncnn::VulkanDevice* device;
    ncnn::VkAllocator* blob;
    ncnn::VkAllocator* staging;
    ncnn::Net net;
    std::unique_ptr<Frames> frames;
};

struct ScopedPath {
    JNIEnv* env;
    jstring string;
    const char* value;
    ScopedPath(JNIEnv* env, jstring string)
        : env(env), string(string), value(env->GetStringUTFChars(string, nullptr)) {}
    ~ScopedPath() { if (value) env->ReleaseStringUTFChars(string, value); }
};

}

extern "C" JNIEXPORT jlong JNICALL
Java_dev_mangaflow_enhancement_engine_AndroidRifeVulkanJni_open(
    JNIEnv* env, jobject, jstring graph, jstring weights) {
    ScopedPath params(env, graph);
    ScopedPath coefficients(env, weights);
    if (!params.value || !coefficients.value) return 0;

    const auto* device = mangaflow_vulkan_device();
    if (!device) return 0;
    auto model = std::unique_ptr<Model>(new (std::nothrow) Model(device));
    if (!model || !model->blob || !model->staging) return 0;
    model->net.opt.use_vulkan_compute = true;
    model->net.opt.blob_vkallocator = model->blob;
    model->net.opt.workspace_vkallocator = model->blob;
    model->net.opt.staging_vkallocator = model->staging;
    model->net.opt.use_fp16_packed = false;
    model->net.opt.use_fp16_storage = false;
    model->net.opt.use_fp16_arithmetic = false;
    model->net.opt.use_fp16_uniform = false;
    model->net.opt.use_int8_storage = false;
    model->net.opt.use_int8_arithmetic = false;
    model->net.opt.use_int8_inference = false;
    model->net.opt.num_threads = 1;
    model->net.set_vulkan_device(device);
    if (model->net.register_custom_layer("rife.Warp", create_warp) != 0 ||
        model->net.load_param(params.value) != 0 || model->net.load_model(coefficients.value) != 0) return 0;
    for (const auto* layer : model->net.layers()) {
        if (!layer || (!layer->support_vulkan && layer->type != "Input" && layer->type != "Split")) return 0;
    }
    return reinterpret_cast<jlong>(model.release());
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_mangaflow_enhancement_engine_AndroidRifeVulkanJni_configureTextures(
    JNIEnv*, jobject, jlong handle, jint width, jint height, jint outputTexture) {
    if (!handle || !outputTexture || width <= 0 || height <= 0 ||
        width > kMaximumSide || height > kMaximumSide || width * height > kMaximumPixels) return -1;
    auto& model = *reinterpret_cast<Model*>(handle);
    model.frames.reset();
    auto frames = std::unique_ptr<Frames>(new (std::nothrow) Frames(model.device));
    if (!frames || !frames->configure(width, height, outputTexture, model.net.opt)) return -2;
    model.frames = std::move(frames);
    return 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_mangaflow_enhancement_engine_AndroidRifeVulkanJni_pushTexture(
    JNIEnv*, jobject, jlong handle, jint inputTexture, jint slot) {
    lastStage = {};
    lastStage.stage = StageTiming::Stage::Capture;
    if (!handle || !inputTexture || slot < 0 || slot > 1) return -1;
    auto& model = *reinterpret_cast<Model*>(handle);
    if (!model.frames) return -1;
    auto& f = *model.frames;
    f.valid[slot] = false;
    const int other = 1 - slot;
    const rife::Capture pair{f.rgb[slot], f.rgb[other], f.stats, f.decision, f.valid[other]};
    if (!f.bridge.capture(inputTexture, f.packed, pair, lastStage.handoff)) return -2;
    f.valid[slot] = true;
    if (!pair.compare) return 0;
    // capture has completed the shader -> host dependency and waited its fence.
    lastStage.pairKind = *static_cast<const uint32_t*>(f.decision.mapped_ptr());
    return lastStage.pairKind != 0 ? 1 : 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_mangaflow_enhancement_engine_AndroidRifeVulkanJni_inferTexture(
    JNIEnv*, jobject, jlong handle, jint previousSlot, jfloat fraction) {
    lastStage = {};
    lastStage.stage = StageTiming::Stage::Output;
    if (!handle || previousSlot < 0 || previousSlot > 1 || !(fraction >= 0.f && fraction < 1.f)) return -1;
    auto& model = *reinterpret_cast<Model*>(handle);
    if (!model.frames) return -1;
    auto& f = *model.frames;
    if (!f.valid[previousSlot] || (fraction > 0.f && !f.valid[1 - previousSlot])) return -1;
    const auto recordStarted = Clock::now();
    ncnn::VkMat output;
    ncnn::VkCompute commands(model.device);
    auto extractor = model.net.create_extractor();
    if (fraction == 0.f) {
        // Drain an original kept past the GL input lease. Never count it as synthesis.
        output = f.rgb[previousSlot];
    } else {
        // The full padded plane is constant at a repeated midpoint. Only trust an
        // exact match from a completed submission whose last tensor access was read-only.
        // Keep a failed extraction or submission from priming a subsequent seek.
        const bool reuseTime = fraction == f.completedFraction &&
            f.timestep.data->access_flags == VK_ACCESS_SHADER_READ_BIT;
        f.completedFraction = -1.f;
        if (!reuseTime) {
            f.timeConstants[2].f = fraction;
            commands.record_pipeline(&f.time, std::vector<ncnn::VkMat>{f.timestep}, f.timeConstants, f.timestep);
        }
        extractor.set_blob_vkallocator(model.blob);
        extractor.set_workspace_vkallocator(model.blob);
        extractor.set_staging_vkallocator(model.staging);
        if (extractor.input("in0", f.rgb[previousSlot]) != 0 ||
            extractor.input("in1", f.rgb[1 - previousSlot]) != 0 ||
            extractor.input("in2", f.timestep) != 0 || extractor.extract("out0", output, commands) != 0)
            return -3;
    }
    if (output.empty() || output.dims != 3 || output.c != 3 || output.elempack != 1 ||
        output.elemsize != 4u || output.w != f.timestep.w || output.h != f.timestep.h) return -4;
    f.packConstants[3].i = output.cstep;
    commands.record_pipeline(&f.pack, std::vector<ncnn::VkMat>{output, f.packed}, f.packConstants, f.packed);
    const auto submitStarted = Clock::now();
    const auto recordNanos = elapsedNanos(recordStarted);
    const auto submitted = commands.submit_and_wait();
    const auto submitWaitNanos = elapsedNanos(submitStarted);
    if (fraction > 0.f) {
        lastStage.inferenceRecordNanos = recordNanos;
        lastStage.inferenceSubmitWaitNanos = submitWaitNanos;
    } else {
        lastStage.handoff.submitNanos = recordNanos;
        lastStage.handoff.waitNanos = submitWaitNanos;
    }
    if (submitted != 0) return -3;
    if (fraction > 0.f) f.completedFraction = fraction;
    return f.bridge.publish(f.packed, lastStage.handoff) ? 0 : -2;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_dev_mangaflow_anime_player_AndroidLiveRifeStageJni_readStageTiming(
    JNIEnv* env, jobject, jlongArray values) {
    constexpr jsize size = 8;
    if (!values || env->GetArrayLength(values) != size || lastStage.stage == StageTiming::Stage::None) return JNI_FALSE;
    const jlong timing[size] = {
        1, static_cast<jlong>(lastStage.stage), lastStage.handoff.submitNanos, lastStage.handoff.waitNanos,
        lastStage.inferenceRecordNanos, lastStage.inferenceSubmitWaitNanos, lastStage.pairKind,
        lastStage.handoff.glFenceTimedOut ? 1 : 0
    };
    env->SetLongArrayRegion(values, 0, size, timing);
    lastStage = {};
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_dev_mangaflow_enhancement_engine_AndroidRifeVulkanJni_releaseTextures(
    JNIEnv*, jobject, jlong handle) {
    if (handle) reinterpret_cast<Model*>(handle)->frames.reset();
}

extern "C" JNIEXPORT void JNICALL
Java_dev_mangaflow_enhancement_engine_AndroidRifeVulkanJni_close(JNIEnv*, jobject, jlong handle) {
    delete reinterpret_cast<Model*>(handle);
}

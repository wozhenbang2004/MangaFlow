cmake_minimum_required(VERSION 3.22.1)
project(mangaflow_vulkan_enhancement LANGUAGES C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# The upstream android-vulkan release builds for API 21. ncnn compiles the
# device extension for importing AHardwareBuffer only at API 26 and higher.
# The NDK toolchain can report a CMake system version distinct from the
# target API. Check the compiler's __ANDROID_API__ in the bridge instead.
include(FetchContent)
set(NCNN_VERSION 20261020 CACHE STRING "" FORCE)
set(NCNN_VULKAN ON CACHE BOOL "" FORCE)
set(NCNN_SIMPLEVK ON CACHE BOOL "" FORCE)
set(NCNN_SHARED_LIB OFF CACHE BOOL "" FORCE)
# These models run on Vulkan, with no CPU fallback for interpolation. Keep
# baseline CPU operators, but omit optional multiversion CPU kernels.
set(NCNN_AVX OFF CACHE BOOL "" FORCE)
set(NCNN_ARM82 OFF CACHE BOOL "" FORCE)
set(NCNN_VFPV4 OFF CACHE BOOL "" FORCE)
set(NCNN_OPENMP OFF CACHE BOOL "" FORCE)
set(NCNN_INSTALL_SDK OFF CACHE BOOL "" FORCE)
set(NCNN_PLATFORM_API ON CACHE BOOL "" FORCE)
set(NCNN_DISABLE_RTTI OFF CACHE BOOL "" FORCE)
set(NCNN_BUILD_BENCHMARK OFF CACHE BOOL "" FORCE)
set(NCNN_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(NCNN_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(NCNN_SYSTEM_GLSLANG OFF CACHE BOOL "" FORCE)
FetchContent_Declare(ncnn
    # Only source files are shared across ABIs. Generated headers and objects
    # must be compiled for the current NDK target.
    BINARY_DIR "${CMAKE_CURRENT_BINARY_DIR}/ncnn-build"
    GIT_REPOSITORY https://github.com/Tencent/ncnn.git
    GIT_TAG 7e36d25cb153092ba87a60530455c7376fedf452
    GIT_SUBMODULES glslang
    GIT_SUBMODULES_RECURSE FALSE
    TLS_VERIFY TRUE)
FetchContent_MakeAvailable(ncnn)

function(embed_rife_shader name symbol)
    set(path "${CMAKE_CURRENT_SOURCE_DIR}/rife/${name}.comp")
    set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${path}")
    file(READ "${path}" shader)
    string(FIND "${shader}" "#version" start)
    string(SUBSTRING "${shader}" ${start} -1 shader)
    file(WRITE "${CMAKE_CURRENT_BINARY_DIR}/rife_${name}_shader.h"
        "static constexpr char ${symbol}[] = R\"MF_SHADER(${shader})MF_SHADER\";\n")
endfunction()
embed_rife_shader(warp kRifeWarpShader)
embed_rife_shader(unpack kUnpackShader)
embed_rife_shader(decide kDecideShader)
embed_rife_shader(time kTimeShader)
embed_rife_shader(pack kPackShader)

add_library(mangaflow_cugan SHARED cugan_jni.cpp rife_jni.cpp rife/interop.cpp)
target_include_directories(mangaflow_cugan PRIVATE "${CMAKE_CURRENT_BINARY_DIR}")
target_link_libraries(mangaflow_cugan PRIVATE ncnn android EGL GLESv2)
target_link_options(mangaflow_cugan PRIVATE "-Wl,-z,max-page-size=16384")

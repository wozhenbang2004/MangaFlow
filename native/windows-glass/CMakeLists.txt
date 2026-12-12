cmake_minimum_required(VERSION 3.22)
project(KayoDesktopGlass LANGUAGES CXX)

add_library(kayo_glass SHARED desktop_glass.cpp gpu_meter.cpp)
target_compile_features(kayo_glass PRIVATE cxx_std_20)
target_compile_definitions(kayo_glass PRIVATE WINVER=0x0A00 _WIN32_WINNT=0x0A00)
target_compile_options(kayo_glass PRIVATE /W4 /utf-8 /permissive-)
target_link_libraries(kayo_glass PRIVATE dwmapi CoreMessaging RuntimeObject windowsapp pdh)
set_property(TARGET kayo_glass PROPERTY MSVC_RUNTIME_LIBRARY "MultiThreaded$<$<CONFIG:Debug>:Debug>")

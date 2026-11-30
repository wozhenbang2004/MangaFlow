# Kayo 的 Android 原生游戏组件

Kayo 分别发布 `dev.mangaflow.gal.kirikiri` 和 `dev.mangaflow.gal.ons`。组件使用主应用的 Android 签名。它们在 Android 应用沙盒中执行，无网络、共享存储或安装权限。公开的启动页另受 Kayo 的签名权限保护。核心 Activity 只在组件内调用。

吉里吉里组件使用 Kirikiroid2Yuri 的 Enginehost 构建 151，源码版本为 `33b54398057fd9647a9156cebe374f1221fb6b7a`。Kayo 保留其 Cocos2d-x/TJS2、原生库、DEX 和资源，替换启动、权限和文件交接。该组合按 GPL-3.0 发行。原项目的 BSD 声明、FFmpeg 的 LGPL-2.1-or-later 和其他作者声明随制品提供。此固定 Kiri ELF 的 PT_LOAD 为 4 KiB，对应 Android 4 KiB 内存页系统。Kiri 需要根目录中可识别的 startup.tjs 或 data.xp3。其余 XP3 和资源按原有目录层级交给引擎。部分作品使用特定加密或 Windows 插件，依赖这些功能的作品仍可能无法运行。

ONS 组件使用 OnscripterYuri 0.7.7beta 的 Android ARM64 原生库和同一版本的 SDL2 Android Java 宿主。源码版本为 `08f744b31cc1907b66a15f0402e62321a131ed81`。Kayo 使用无 AppCompat 依赖的框架 Activity、明确的 --root/--save-dir 以及本地视频回调。八个 ARM64 ELF 的 PT_LOAD 均支持 16 KiB 对齐，可在 4 KiB 和 16 KiB 页系统运行。ONScripter 适用 GPL-2.0 或后续版本，SDL 等依赖保留各自原有许可。Kayo 的独立组件交接代码按 GPL-2.0-or-later 提供。

安装包旁的源码包含原版引擎、宿主、构建脚本和依赖源码。组件重新签名后，调用方也必须使用同一签名。源码构建版可用自有签名同时签署主程序与组件。环境需要 Linux、JDK 17、Android SDK 35 与 Build Tools 36.0.0。传入输出目录运行 python3 native/gal/package.py。签名和发布过程见 gal-native.yml。

- [吉里吉里固定源码](https://github.com/mytop-project/enginehost-kirikiri-plugin/tree/33b54398057fd9647a9156cebe374f1221fb6b7a)
- [吉里吉里构建与库源码](https://github.com/YuriSizuku/Kirikiroid2Yuri/releases/tag/deps)
- [OnscripterYuri 固定源码](https://github.com/YuriSizuku/OnscripterYuri/tree/08f744b31cc1907b66a15f0402e62321a131ed81)

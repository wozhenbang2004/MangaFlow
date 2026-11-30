# Kayo 吉里吉里 ARM64 · 16 KiB

此组件用于使用 16 KiB 内存页的 Android 设备。安装包为 Kayo 签名的「dev.mangaflow.gal.kirikiri」版本 2，沿用版本 1 的作品标识、游戏目录与存档协议。Android 可在相同签名下直接更新现有组件。

Kayo 从 Kirikiroid2Yuri 的 Enginehost 固定版本「33b54398057fd9647a9156cebe374f1221fb6b7a」重新编译并链接 ARM64 的 krkr2yuri 目标。构建保留相同版本的 Java 类、资源和 JNI 入口。FFmpeg 沿用原版经审核的 LGPL-2.1-or-later 静态构建，组合引擎按 GPL-3.0 发布。安装包内「assets/kayo-licenses」和本发布的完整端口源码列出各组件作者与许可。

构建环境为 Linux、Android NDK 25.2.9519653、CMake 3.22.1、JDK 17、SDK 35 和 Build Tools 36.0.0。运行「python3 native/gal-kiri16/relink.py 输出目录 --sources」可生成未签名的安装包和随附源码。脚本验证下载内容的 SHA-256，编入静态 C++ 运行库，并为共享引擎设置 max-page-size 和 common-page-size 为 16384。发布前检查全部 PT_LOAD 段、原版与重建版的 JNI 导出和动态依赖。Kayo 在设备上再次检查签名及实际 ELF 后才进入游戏。游戏脚本、专用解码插件和存读档行为的兼容性取决于具体发行版。

| 上游输入 | SHA-256 |
| --- | --- |
| Enginehost 构建 151 的运行时包 | beb3dd0f85cb1c7ff0e30faf7dfbd912948e266b84d05a7212051f9ee7768229 |
| ARM64 静态库 thirdparty_build.tar.gz | 99edcfefc9685b14fe8a7cc2a63aa90be2d4f4652ae6843cd189490eb49f9729 |
| 对应端口源码 thirdparty_port.tar.gz | ba188338d8ca4e9b73854523fe39febca276b5cad2b89227010853ca88119d8a |

- [固定的引擎源码和声明](https://github.com/mytop-project/enginehost-kirikiri-plugin/tree/33b54398057fd9647a9156cebe374f1221fb6b7a)
- [上游依赖发行包](https://github.com/YuriSizuku/Kirikiroid2Yuri/releases/tag/deps)
- [Android 的 16 KiB 原生组件规范](https://developer.android.com/guide/practices/page-sizes)

# 实时视频增强 V2

## 第三轮 Windows 4K 60 FPS · 2026-12-12

用户要求「继续把电脑端 4K 超分加 60 帧补帧搞定吧，刚恢复的这套 UI 别再改了。实测跑稳以后再推主线，覆盖安装到原来的位置给我看看。」保留 `3684a17` 的 Windows 界面。原验收配置延续为 1920×1080、24000/1001 源片、1001/400 插值比例、原始播放速度、RIFE v4.22 Lite 先生成中间帧、Performance 再做 3840×2160 超分。两模型均使用 Native CUDA。发布以应用内长测的屏幕更新与丢帧计数为准。

此前对照的 3.13.0 发布包仍用 mpv `41868e1757`。上游 mpv `3e5c98b6d` 将真实源帧 ID 交给 libaji `v0.35.1`，复用 RIFE 输入转换与特征编码。官方 Win64 独立播放器用相同片源、模型、Vulkan 和音频同步，20 秒短测呈现 60.032 FPS、P99 25.061 ms。用同一构建关闭帧 ID 复用后短测呈现 59.919 FPS、P99 31.276 ms。期间滤镜输出均为 3840×2160，短测结果用于选定运行时。 [mpv 集成](https://github.com/the-database/mpv/pull/84) · [libaji 复用](https://github.com/the-database/animejanai-inference/pull/134)

Windows 可选组件沿用现有模型目录。解包官方 [LGPL Win64 制品](https://github.com/the-database/mpv/actions/runs/45323106824/artifacts/14890646292) 和 [AnimeJaNai 3.13.0](https://github.com/the-database/mpv-AnimeJaNai/releases/tag/3.13.0) 的 CUDA 组件，然后用 `scripts/stage-windows-frame-id-engine.ps1` 校验并安装到应用的 `enhancement/engines`。组件保存在独立目录，保留已安装的基线播放器和模型。Windows UI 和配置入口沿用主线版本。

从片头开始的原版对照发现，FP16 Performance 加 RIFE 原始设置在 40 秒内实际呈现 7.761 FPS。关闭 VO 丢帧的诊断仅测得 50.822 FPS，同时出现播放落后，因此没有用它作为播放配置。保留原 4:4:4 输出、同一模型与 RIFE 时序，仅采用 libaji 在支持设备上提供的 FP8 SPANF3 主体后，55 秒原版对照实际呈现 59.660 FPS，P99 为 31.335 ms。漫流仅为超过 2× 的轻量 RIFE 与原生 Performance 组合请求这条精度路径，由 libaji 根据实际 CUDA 设备选择 FP8 或 FP16。 [上游精度说明](https://github.com/the-database/animejanai-inference/blob/v0.35.1/README.md#hd-video-precision)

应用内 FP8 和完整 4:4:4 输出在片源约 312 秒处触发连续丢帧保护。超过 2× 的这一组合保留 GPU 输出的源色度格式，实际 NV12 源在解码和超分输出两端都用 NV12，超分后的亮度几何仍为 3840×2160。原版从 280 秒开始对照，覆盖触发保护的片段，60 秒实测呈现 59.95 FPS、P99 31.27 ms，解码与输出丢帧未增长。

## 第二轮 Windows GPU 直出 · 2026-12-11

当前用户要求「继续在现有 V2 独立工作树上开发，不要推倒现有成果」，并指出「关闭增强只是过载保护，不是性能优化成果」。Windows 首先在 i5-14600K、RTX 5060 8 GB 上复现原版的 NVDEC、原始尺寸 RIFE Lite 2×、Native CUDA Performance 2× 和 Vulkan 呈现。首轮验收采用 1080p 24000/1001 → 3840×2160 48000/1001，两个模型持续运行至少 30 分钟。下一目标用真实非整数插值验证 3840×2160 60 FPS。

- **V2-WIN-R2-01**　锁定片源、模型摘要、后端、同步模式、显示及缓存策略。分别保存原版和应用的已验证运行证据。
- **V2-WIN-R2-02**　沿用 MediaMP 会话及原生滤镜，视频经窗口内的 Vulkan 交换链呈现。核对两个模型的 CUDA 回执、4K 输出、合成及应用内交互。
- **V2-WIN-R2-03**　以同一 PresentMon 口径标出视频交换链，报告有效呈现率、帧间距、丢帧和显存。逐级测量解码、推理、传输和呈现，无法独立归因的指标保留缺测。
- **V2-WIN-R2-04**　保留字幕、弹幕、暂停、定位、倍速、全屏和小窗。画质降级或暂停计入组合配置失败，保留 60 FPS、Balanced 和 120 FPS 的各自验收状态。

固定版 libmpv 提供 Win32 原生窗口嵌入，Vulkan render API 的独立上游请求已关闭。首条接入试验复用已有 mpv `gpu-next` 输出和 MediaMP 会话，通过 Compose 的 Swing 互操作承载视频。应用叠层和输入需要实机核对。另查阅 mpv_kit 的跨 API 纹理共享实现，该路线依赖额外的 libmpv Vulkan 补丁及主机纹理导入。 [mpv 嵌入接口](https://github.com/the-database/mpv/blob/41868e1757/include/mpv/render.h#L21-L50) · [Vulkan render API 讨论](https://github.com/mpv-player/mpv/issues/18343) · [mpv_kit_video](https://pub.dev/packages/mpv_kit_video)

透明主窗里的 Swing/AWT 子窗试验已取得两个 Native CUDA 回执及 Vulkan 4K 输出日志。实体显示屏的局部 DXGI 截图为白色。后续实现使用普通 Win32 承载窗呈现 Vulkan 视频，在透明 Compose 主窗中保留视频区域及上层交互。承载窗放置成功后才开放视频区域。位置变化、最小化和关闭由播放器会话管理。固定 Runtime、Performance 权重及 NVDEC 失败会走原有兼容呈现。实机已确认正常窗口视频可见，Compose 控件仍可使用。

首次全屏试验在尺寸变化时重建 2220×1500、3840×2160 两版交换链，丢帧保护关闭了补帧。该段仅用于诊断。修复后合并短时间的尺寸更新，按当前视口重启统计窗口。全屏回执已同时确认 Vulkan 的 3840×2160 交换链及 Native CUDA 4K Performance、2× RIFE Lite。30 分钟有效场景在两模型重新稳定后启动，保留原始日志及开始、结束的逐模型回执。 [Windows 子窗口实现](https://github.com/the-database/mpv/blob/41868e1757/video/out/w32_common.c)

### 4K Performance 与 RIFE Lite 2× 实机结果

2026-12-11 在 i5-14600K、RTX 5060 8 GB、驱动 616.64 和 3840×2160 全屏上对照同一 1080p 24000/1001 动画。mpv 报告 159.975 Hz。两边均为 NVDEC、RIFE v4.22 Lite、AnimeJaNai HD V3.1 Performance SPANF3、`cuda[yuv444p16]`、Vulkan `gpu-next`、WASAPI 音频和音频主时钟。原版 3.12.3 用相同模型和独立配置，应用跑完整的 Compose 界面。原版静音，仍开启 WASAPI。采样均取 PresentMon 映射到显示更新的同一类原生视频交换链。

| 真实播放配置 | 采样时长 | 呈现 FPS | P95 / P99 | GPU 显存 P95 |
| --- | ---: | ---: | ---: | ---: |
| 漫流 `0.1.602-local.20261211-video-v2-vulkan-resize` | 30 分钟 | 47.95216 | 25.02 / 25.05 ms | 5,675 MiB |
| 原版 AnimeJaNai 3.12.3 | 75 秒 | 47.95140 | 25.03 / 25.06 ms | 5,355 MiB |

漫流记录 86,311 条显示间隔。两模型在采样起止和全部 1,785 条播放器遥测中均保持 Native CUDA。解码丢帧为 0，呈现前的累计丢帧保持在入窗前的 74。整卡平均占用 76.89%，峰值显存 5,736 MiB。mpv 的音画时钟偏差未持续累积。保持同一播放器窗口时暂停诊断确认视频交换链停止更新，Compose 的另一条交换链仍可刷新。视频路径中的 CUDA 与 Vulkan 在同一物理设备间共享外部显存，并在 GPU 内逐平面复制。固定版日志未出现 CUDA 视频像素下载，旧 WGL 兼容路径仍有自己的读回。 [固定版 CUDA/Vulkan 互操作](https://github.com/the-database/mpv/blob/41868e1757/video/out/hwdec/hwdec_cuda_vk.c)

原版和应用的 P99 在相同全屏环境下接近 4 个显示刷新周期。应用进程的第二条 Compose 交换链不计入视频 FPS。上轮 42.54 FPS 与 3,191 丢帧来自 WGL/Anime4K 的发布计数，范围见 P1。证据目录为 `F:/Codex/MangaFlow-video-v2-evidence`，分别查看 `R2-mangaflow-vulkan-4K47952-fullscreen-30min` 和 `R2-upstream-vulkan-4K47952-matched` 的 ETW、资源、回执和帧间隔曲线。

独立的应用内阶段采样得到了 1,439 个成功生成帧、18 个切镜复用和 2,914 次空间增强，全程约 60.69 秒。35 秒有重叠的屏幕采样测得 47.9497 FPS。RIFE 与 4K Performance 的 CUDA 流区间 P95 分别为 12.07 ms、12.58 ms。NVDEC 按解码器回执、解码引擎占用和零解码丢帧观察。原版的 libplacebo 色彩处理阶段可单独采样。当前采样工具缺少 Vulkan 互操作逐次 GPU 拷贝的独立时长观测。

### 60 FPS 的精确时间轴与当前性能

同一上游滤镜能将 Lite 的 24000/1001 输入以 1001/400 倍率采样。探针直接观测推理 DLL 的真实返回值和 CUDA 流事件。一次探针确认 1,000 个不同的成功插值位置，3,665 次实际 RIFE 生成和 53 次切镜复用。输出为 3840×2160。RIFE 每次调用的 CUDA 流区间均值为 8.56 ms，4K Performance 为 10.75 ms。源码会按均匀时间轴逐个生成，两种帧率的时间点仅偶尔重合。这段素材中，几乎每个 60 FPS 输出位置都需要 RIFE。该版本还在每帧超分后等待完成。独立的无探针实测在约 40 秒内仅呈现 7.27 FPS，GPU 利用率 P95 为 98%。精确的滤镜时间轴和实际显示帧率在此明显分离。 [固定版 RIFE-first 循环](https://github.com/the-database/mpv/blob/41868e1757/video/filter/vf_animejanai.c#L2192-L2258)

漫流的固定目标会把精确分数交给验证过的 Native CUDA/Vulkan 路线。应用内记录到保护触发前的 310 张真实生成帧，310 个不同的插值位置，RIFE CUDA 流区间 P95 为 10.90 ms。首段短测中滤镜达到 60.000 FPS 的时间轴时，输出累计丢帧快速增加，约 8 秒触发过载保护。该段未通过配置验收。经官方摘要验证的 AnimeJaNai 3.13.0 可进行同模型原生 CUDA 对照，其 Performance 回执显示 17 个计算内核及融合优化。50 秒真实呈现仅 7.87 FPS，GPU P95 达 98%。固定版应用继续沿用已通过 30 分钟的组合。 [AnimeJaNai 3.13.0](https://github.com/the-database/mpv-AnimeJaNai/releases/tag/3.13.0) · [VideoJaNai 性能更新](https://github.com/the-database/VideoJaNai/releases/tag/2.14.3)

3.13.0 单独开启旧版的 `AJI_DIRECT_GRAPH` 实验变量后，日志仍确认采用暂存复制的 CUDA Graph。该段屏幕呈现 7.81 FPS。应用构建未启用此变量，也未换用 3.13.0。源码和事件证据指向两个模型的每输出帧成本。60 FPS 的后续验收需要在相同时间轴、模型和画质条件下减少这段成本。

### 最终 Windows 构建复验

`0.1.602-local.20261211-video-v2-win-native` 已成功打包。实地用常规播放器界面操作全屏切换、暂停、跳转、恢复、1.25× 与还原、应用内小窗、独立置顶画中画及返回。另一段真实 MKV 的内封简体字幕正常呈现，切换到繁体轨道后 mpv 回执已确认 `sid=2`。在繁体字幕启用的全屏模式下短测 30 秒，组合画质仍为 3840×2160，最终呈现 47.95206 FPS，P99 为 25.04 ms，两个阶段的丢帧计数维持不变。真实屏幕录制、回执及相关日志分别位于证据目录的 `R2-final-win-native-playback` 与 `R2-final-win-native-subtitles`。30 分钟连续测量使用上一构建，最终包另复验上述交互和输出。

本轮尚未实地复验在线弹幕、网盘外挂字幕、HDR 与在线网络恢复。录屏取自 4K 全屏的中心区域，呈现率及完整输出尺寸来自独立采样。

## 目标与验证

用户要求在保留播放器业务链的前提下，达到低抖动并支持补帧与画质增强组合。 Windows 首要验收用 i5-14600K、RTX 5060 8 GB 和 16 GB 内存。Android 按目标手机与实际热状态分别验证。10 分钟实测与更长的稳定性测量是通过条件。

| 阶段 | 当前执行边界 |
| --- | --- |
| P0 | 对照最新主线、实际安装及固定上游。使用同一段 1080p 24000/1001 动画，在同一物理显卡和固定显示设置采集。没有对应设备、应用或可比媒体入口的配置保留待测。 |
| P1 | Windows 复用固定 mpv-AnimeJaNai 的实时滤镜。真实适配器、硬解、逐模型推理回执与实际输出各自有证据。保留已选场景的源地址及画质。 |
| P2 | Android 复用 ncnn/RIFE。先量现有 AHB 桥接，再验证 MediaCodec 直接提供可导入的 GPU 缓冲、正确颜色与释放、GL/Vulkan 同步和自有视频输出调度。手机未连接时用源代码和正式制品核对限制。 |
| P3 | 固定目标保留媒体 PTS 意义，自动目标按真实源率、当前倍速、显示刷新周期与已支持的模型预算解析。资源策略仍由现有增强中心持有，帧级排队和丢帧按实际平台观测。 |
| P4 | 验证暂停、快进、倍速、切集、字幕、HDR、PiP、网络抖动及本地和网盘路径。实际模型组合和切片通过范围按证据记录。 |

## P0 已确认的边界

- `21cc3cc` 的 Android 实时视觉像素在 GLES、RGBA8 AHardwareBuffer 与 Vulkan 间传递。剩余等待包括 GL 完成、Vulkan fence 和 ncnn `submit_and_wait`。默认 Media3 Effect 路径只能作为当前兼容实现，重新定时需要自己的 VideoRenderer 或 VideoSink。 [Media3 定制](https://developer.android.com/media/media3/exoplayer/customization) · [ncnn AHardwareBuffer](https://github.com/Tencent/ncnn/wiki/use-ncnn-with-android-hardware-buffer)
- Windows 固定 AnimeJaNai 3.12.3。实际安装的 CUDA/OpenGL MediaMP 适配器会读回视频像素，约束来自最终渲染接入。原版 AnimeJaNai 与 app 的渲染数据流分别取证。3.13.0 的后端命名和 TensorRT 依赖有变化，升级时需要连播放器、滤镜、运行时和配置一起验证。 [固定版发布](https://github.com/the-database/mpv-AnimeJaNai/releases/tag/3.12.3) · [3.13.0 发布](https://github.com/the-database/mpv-AnimeJaNai/releases/tag/3.13.0)
- 当前电脑为 i5-14600K、RTX 5060 8151 MiB、NVIDIA 616.64、15.58 GiB 可见总内存。Windows 报告 3840×2160 和 159 Hz。采样以实际显示更新间隔为准。
- 原画测量使用固定 3.12.3 的可移植 mpv、D3D11VA 硬解及 1920×1080 窗口。从同一真片的 120 秒处开始。单一 swap chain 在 599.888 秒记录 14,383 次显示更新，换算 23.976 FPS。显示更新 P95/P99 为 43.80/43.85 ms。GPU busy P95 为 0.78 ms。原始 CSV、驱动采样及曲线保存在本机证据目录。
- RTX 5060 的上游短探针对比使用同一 3.12.3 滤镜、相同 RIFE v4.22 Lite 2× 与 AnimeJaNai HD V3.1 Performance。D3D11VA 输入组合已报告两个 Native kernels，随后以 `post plan allocation failed` 关闭滤镜。NVDEC 输入和 D3D11 渲染出现 `HW-downloading from cuda` 和明显丢帧。NVDEC 输入和 Vulkan 渲染报告两个原生模型，并向 gpu-next 交给 `3840x2160 cuda[yuv444p16]`。这些短探针建立后端边界，稳定帧率按独立长测判定。
- 上游 NVDEC/Vulkan 另用完整 RIFE v4.22 验证了 23.976→60 的时间轴。滤镜回执为 `1001/400` 对应的 2.5025×，原生模型输出 `1920x1080 cuda[nv12]`，滤镜采用 60.000 FPS。该次短探针未测实际屏幕呈现率。
- 漫流早期 V2 预览版在 1080p 选择轻量画质加 2× 补帧后显示「未观察到模型输出」。固定版滤镜会以序号写入逐模型记录，回执读取曾只识别无序号行。现按原生格式识别有效推理记录，核对实际模型和输入尺寸后再结合滤镜输出属性确认运行。
- 固定滤镜在镜头切换时可返回原图引用，并沿用插值位置的 PTS 和日志标签。不能仅统计 `rife-first: interp` 来报告真实 AI 生成数。 [固定版滤镜逻辑](https://github.com/the-database/mpv/blob/41868e1757/video/filter/vf_animejanai.c#L1868-L1912)

## 依赖及可审计来源

| 组件 | 采用身份 |
| --- | --- |
| mpv-AnimeJaNai | 3.12.3 可移植对照包。内嵌播放器固定滤镜源为 `41868e1757`。Native/DirectML 仍使用各自 ABI 互相匹配的运行时。 [固定滤镜源码](https://github.com/the-database/mpv/blob/41868e1757/video/filter/vf_animejanai.c) |
| AnimeJaNai inference / TensorRT | libaji v0.31.1，当前 Windows RTX 5060 取已校验的 VideoJaNai 2.14.1 组件和 SM120 TensorRT 11.4。每个模型核实原生 CUDA 或 TensorRT 回退。运行时与模型权重按上游独立条款。 [固定回执格式](https://github.com/the-database/animejanai-inference/blob/v0.31.1/src/aji_trt.cpp) |
| MediaMP 输出 | Windows 本机测量使用已有 0.5.1 自定义适配器。识别到 WGL 适配器才尝试现有 NVDEC 路径，并标出 CPU 读回。标准 D3D11 MediaMP 走不同的呈现路径。 |
| ncnn 与 RIFE | Android ncnn 固定 20261020 和 RIFE 4.6，源码和模型许可证沿用 `THIRD_PARTY_NOTICES.md` 的固定版本。NDK 30.0.16248370 编译的 ARM64 ELF 已核对新增 JNI 统计符号。旧组件缺符号时继续使用可用的旧回执。 |
| Anime4K | 使用现有轻量 Restore/Upscale GLSL 的固定上游版本，位置和许可见 `THIRD_PARTY_NOTICES.md`。 |
| 采样工具 | PresentMon 2.6.1 控制台采集 DXGI 显示更新，nvidia-smi 采整卡占用及显存。两套采样时间轴独立。 [PresentMon 字段](https://github.com/GameTechDev/PresentMon/blob/main/README-ConsoleApplication.md) |

## 数据语义

片源 FPS、设置目标和采用目标由不同状态提供。AI 生成计数只看实际推理输出。视频 release 回调与渲染器发布分别是应用侧观测，屏幕呈现以 PresentMon 或 Android FrameTimeline 的适用输出记录为准。稳定性比较固定源段、窗口和播放速度，分别统计 P95/P99、丢帧及资源窗口。缺失的观测保持缺测。

Windows 诊断采集可记录 `dev.mangaflow.AnimeVideoSample` JFR 事件。该事件复用播放时的原生采样，附带时间轴、两个阶段的丢帧计数、渲染器发布计数及 mpv 报告的音画时钟偏差。滤镜速率和渲染器发布速率独立记录。Android 现有 AHB 路线增加 CPU 墙钟阶段观测，输出回调节奏独立于设备呈现。

采样中的 `playbackSpeed` 是该时刻的播放倍速，`targetFps` 是媒体时间轴目标，不是实测 FPS。原生 Vulkan 模式还记录 mpv 的宿主窗口 `videoHostHwnd` 和最近一次成功放置的子窗口 `lastPlacedChildHwnd`；0 表示缺测或不适用。这两个 Win32 HWND **不是** PresentMon 的 `SwapChainAddress`。应仅在相同进程、时间段与原生会话内，利用带窗口关联的 ETW 事件独立识别视频交换链。没有这种映射时，即使滤镜估算接近目标，屏幕 FPS 也保持缺测。

```mermaid
flowchart LR
    A["Windows NVDEC"] --> B["原生 CUDA RIFE"]
    B --> C["原生 CUDA 4K Performance"]
    C --> D["CUDA 与 Vulkan 共享显存"]
    D --> E["mpv gpu-next 视频交换链"]
    E --> F["DWM 合成"]
    G["Compose 播放器界面"] --> F
    B --> H["旧 WGL 兼容呈现"]
    H --> I["CPU 读回与 Skia"]
```

Windows 路线由实际解码器、逐模型回执、原版 `VO` 输出和对应播放计数核对。内嵌 WGL 的搬运可从 MediaMP 读回实现与实际适配器核对。 [WGL 渲染及读回](https://github.com/open-ani/mediamp/blob/v0.5.1/mediamp-mpv/src/cpp/render_opengl_win.cpp#L589-L633)

```mermaid
flowchart LR
    A["Android MediaCodec / Media3"] --> B["EGL 视频纹理"]
    B --> C["AHardwareBuffer 图像"]
    C --> D["Vulkan 布局转换与 ncnn RIFE"]
    D --> E["AHardwareBuffer 输出"]
    E --> F["EGL 及原有 Media3 输出"]
    D --> H["CPU 读取场景分类结果"]
```

Android 图来自当前兼容管线源码。视频像素经 GPU 转移，场景分类回传一个整数。实际驱动的缓冲能力、运行时释放节奏和实体屏幕呈现需要设备证据。

## Windows 原版对照长测

实际码流为 1920×1080 H.264 SDR、24000/1001，从 120 秒处开始。原版对照用 mpv-AnimeJaNai 3.12.3、1920×1080 窗口、音频主时钟。原画走 D3D11VA，组合走 NVDEC、原生 CUDA RIFE v4.22 Lite 2×、原生 CUDA HD V3.1 Performance 和 Vulkan `gpu-next`。组合帧以 `3840x2160 cuda[yuv444p16]` 交给渲染器。

| 原版配置 | 独立视频 swap chain 更新数 | 更新率 | 帧间隔 P95 / P99 | GPU busy P95 |
| --- | --- | --- | --- | --- |
| 原画 | 14,383，599.888 s | 23.976 FPS | 43.80 / 43.85 ms | 0.78 ms |
| 2× 补帧和 4K 画质增强 | 28,769，599.951 s | 47.952 FPS | 25.03 / 31.18 ms | 24.26 ms |

组合测量整卡利用率平均 85.36%，P95 为 93%。显存整卡 P95 为 5,266 MiB，进程工作集 P95 为 726.85 MiB。进程私有内存从初始化采样的 1,947 MiB 升至约 3,108 MiB，P95 为 3,108.49 MiB。原版播放链路的呈现结果和独立窗口录屏分别保存。录屏采集帧率不用于验收。

固定内核的 libmpv render API 提供 OpenGL、D3D11 和软件渲染。完成原版长测的 Vulkan `gpu-next` 走 mpv 拥有的呈现窗口。应用接入需要解决 Vulkan 视频画面与 Compose 合成的 GPU 资源交接以及同显卡选择，或在同一 libmpv 控制架构下接入原生窗口并保留播放器叠层。当前应用 WGL 适配与此原版 Vulkan 测量是两条实际数据路径。 [固定版 render API](https://github.com/the-database/mpv/blob/41868e1757/include/mpv/render.h#L22-L66)

## 漫流 Windows 预览实测

版本为 `0.1.602-local.20261211-video-v2`，采用同一文件，播放器画面区域 1685×948，十分钟采集窗口中观测的媒体范围为 183.057–780.946 秒。应用窗口与原版独立播放器的呈现条件存在差异。

- 选择 Anime4K S/S 2× 与轻量 2× 补帧。样本期间采用目标 47.952 FPS。585 个播放器采样均确认 NVDEC 和原生 CUDA RIFE Lite，滤镜估算均约 47.952 FPS。画质因丢帧回退到 S/S 1×，内核未提供该着色器的执行回执。
- 渲染器滚动输出样本平均 42.54 FPS，中位 42.20 FPS，约达到目标的 88.7%。渲染器累计增加 25,479 次帧发布，mpv 输出丢帧增加 3,191，解码丢帧为 0。播放器音画偏差 P95 为 54.63 ms，P99 为 164.86 ms。
- 整卡 GPU 利用率平均 46.87%，显存 P95 为 3,371 MiB，进程工作集 P95 为 1,139 MiB。本版本仍通过 WGL 像素回读进入 Compose。
- PresentMon 读到应用窗口的 Compose 交换链，约 99.51 次窗口更新每秒。它包含 UI 合成更新，且采集器报告 292 次事件溢出。无法从本次交换链数据确定视频帧的屏幕呈现率和间隔。实际渲染器发布、丢帧和时钟偏差以独立 JFR 数据为准。
- 通过实际播放器验证暂停、暂停状态下前跳 10 秒及继续播放。所用 MP4 含 H.264 和 AAC 两个轨道，画面中的字幕随视频像素一起播放。独立字幕轨和外挂字幕仍待回归。该配置的十分钟记录失败于稳定帧率验收，应用内画质与补帧的稳定组合也仍未通过。
- 完整 RIFE v4.22 的 60 FPS 探针已走到漫流的 DirectML 与 D3D11VA 路线，并同时确认 Anime4K S/S 2× 着色器执行。一条运行采样显示滤镜估计 60.000 FPS，渲染器发布约 5.96 FPS。音画偏差曾达到 5.94 秒，滤镜随后因丢帧退出。保留原始短探针 JFR 和回执。最终实现新增持续音画偏差触发的保护，滤镜卸载后清空已采用补帧目标，设置目标仍可查看。
- 本机文件的早期预览把临时文件标识误写进追番记录。修复后，命令行本机文件及观看位置归当前会话持有，媒体身份使用稳定的文件标识。基线采集用的隔离记录已归档。

同一 RTX 5060 上，基于 `8e86582` 的预览用同一片源、同一画面尺寸关闭画质增强后，单独运行 NVDEC 和原生 CUDA RIFE Lite 2×。十分钟捕捉得到单一播放时间轴的 599 个 JFR 样本。媒体区间为 178.636–777.526 秒，渲染器在 598.89 秒内新增 28,718 次帧发布，换算 47.952 FPS。解码与输出丢帧计数均未增加。播放器时钟音画偏差 P99 为 0.013 ms，GPU 利用率平均 47.12%，整卡显存 P95 为 3,076 MiB，工作集 P95 为 1,222.54 MiB。屏幕视频呈现仍缺少独立视频层读数。本次长测中的纯补帧通过渲染速率和丢帧指标，组合长测的帧率和丢帧结果仍不足。

证据在 `F:/Codex/MangaFlow-video-v2-evidence`。基线、原版 Vulkan 组合、漫流 WGL 组合尝试各保留输出 CSV 或 JFR、逐模型回执、资源采样、汇总和对应图表。两份实际录像仅留在本机。

测试期间主线推进到 `8e86582`。原版和首次漫流长测均保留各自原来的版本身份。V2 变更已合入本地独立工作树的较新主线基线，最新提交中的网盘和 Galgame 路径完整保留。

## 当前构建和回归

- 主线 `8e86582` 基线的本地预览已完成 `:desktopApp:createDistributable`、`:shared:desktopTest` 和 `:app:assembleDebug`。Windows 帧率策略与逐模型回执共 4 个用例实际通过。独立的 Android arm64 原生编译已产生包含新统计 JNI 符号的动态库。
- 在最新 Windows 预览重新打开同一影片并选择 DirectML 60 FPS。观测到「画面持续落后于音频，已恢复源帧率」和已采用目标清空。命令行本机文件会话在关闭后未生成追番记录。
- 1× 画质档继续纳入组合预算。播放器使用当前阶段进入稳定窗口后的实际发布速率和输出丢帧。画质已降到最低仍超预算时移除画质着色器，给补帧单独一次观察窗口。`0.1.602-local.20261211-video-v2-budget` 复验观测到 2× 画质、1× 画质、暂停画质三个阶段。1× 画质阶段最后一次发布速率为 42.45 FPS，退出画质后保持原生 CUDA RIFE 并恢复到 47.95 FPS。该结果验证过载保护。
- 同一最终 Windows 预览实际完成应用小窗播放及返回、1.25× 倍速、全屏及退出全屏。另一次预览中验证过暂停、+10 秒跳转和恢复。独立画中画、独立字幕、HDR、网盘和网络恢复还需回归。

## 尚待设备证据

- Android 的 MediaCodec 直接 GPU 缓冲接入、FP16 精度及速度、异步 ncnn 提交、自有 VideoRenderer 或 VideoSink 尚待目标手机验证。现在优化和观测的 Android 路线保留原有 Media3 Effect，只有实际输出回调才能用于测该路线的释放节奏。
- Windows 的目标覆盖包括 TensorRT 和 DirectML 各模型组合、完整 RIFE 的 60/90/120 FPS，以及多显卡的资源交接。电脑未找到可运行的 Lossless Scaling 安装，待有实际应用后测试同段视频。
- 完整回归要覆盖真实网络、网盘、字幕、HDR、倍速、小窗和长时间稳定性。已存在的业务入口用于验证，构建成功只计入构建结果。

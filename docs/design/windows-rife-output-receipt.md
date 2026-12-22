# Windows RIFE：自定义 24 → 25 FPS 的回执缺口

**状态：源码已核，Windows 实测待做。** 不改档位、不放宽保护阈值，也不把滤镜帧率估计或屏幕刷新率当作 RIFE 真实出帧。

## 当前可复核的矛盾

以 24 FPS 输入、1× 播放、用户自定义 25 FPS、只开 RIFE 为例。桌面实现的 `rationalFactor` 接受 25/24（大于 1.01）；但 `motionObserved` 除了播放推进和模型已应用，还要求 `estimated-vf-fps > 24 × 1.07 = 25.68`。准确稳定的 25.00 读数不能满足它。没有其他证据时，持续播放且不在引擎构建宽限期的纯补帧分支走向约 12 秒的未确认回退。组合模式中独立的空间增强回执可能延续观察窗口。实际估值会波动，尚不能认定每台 Windows 机器都触发了回退。

Kayo 对照：`DesktopAnimeJaNaiEnhancement.kt` 中的 `rationalFactor`、`motionObserved`、`outputDeadlineNanos`；`DesktopAnimeJaNai.kt` 中的 `FilterSession.receipt`。

## 现有原生信号为什么不能替代

- 固定可选内核 [3e5c98b6d 的 stats 写入](https://github.com/the-database/mpv/blob/3e5c98b6d/video/filter/vf_animejanai.c#L1017-L1062) 输出当前配置日志和 **空间增强** 的 held-frame 复用计数，不是 RIFE 成功出帧数。源帧 ID 是插值端点身份，也不是输出回执。
- [RIFE 原生返回及同步](https://github.com/the-database/mpv/blob/3e5c98b6d/video/filter/vf_animejanai.c#L2180-L2204)：场景切换会返回前一真实帧；即使推理返回成功，后续同步也可能失败。[输出网格写入](https://github.com/the-database/mpv/blob/3e5c98b6d/video/filter/vf_animejanai.c#L2910-L2964) 会给帧写入新时间戳，失败时可以丢掉先前暂存的帧。故 `interp` 调试行或一项非端点 PTS 也不是新内容已输出的证据。另一种处理顺序有同样的[场景重用](https://github.com/the-database/mpv/blob/3e5c98b6d/video/filter/vf_animejanai.c#L2440-L2464)和[整组作废](https://github.com/the-database/mpv/blob/3e5c98b6d/video/filter/vf_animejanai.c#L2802-L2849)。
- 滤镜成功交付、渲染器发布和屏幕呈现是三个不同层级。已对应到视频层的 ETW/PresentMon 能看最后一级的节奏，不能分辨场景重复与模型新生成的内容。

## 真正需要的最小证据（不是本次已实现）

1. 按滤镜实例、源/播放会话和 seek 时间线分别归属。标记原帧、模型新帧、切镜复用帧；推理/同步/后续处理失败及被丢弃的暂存帧另计。只在实际交给下游时累计交付，不在调用模型、创建临时帧或排队时累计。
2. 定期发布累计快照即可，无须逐帧写盘或像素读回。只认同一实例、同一时间线中的新增量。暂停、跳转、换集、滤镜重建后，不继承旧回执；不支持或读取失败记未知，不记为零。
3. 同一台 Windows、同一有连续运动与硬切镜的 1080p SDR 本地样片，实际测 24 FPS 原画、25 FPS 自定义、48 FPS 对照。记录有效配置、引擎构建期、回退前后逐时间线快照和独立的视频呈现读数。先分别核对新帧、切镜复用、故障回退，再决定是否有依据替换现有判断。没有新原生通道时只记录现象，不将 25 FPS 判作成功或失败。

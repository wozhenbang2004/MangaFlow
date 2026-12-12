# Galgame 专区 · 大画幅主机模式

## Windows 游戏窗口与两端游戏库 · 2026-12-12

用户原话「galgame 电脑下载好入库启动怎么还是弹一个独立窗口啊对于 galgame 专区我希望你学习其他优秀开源作品进行好好重做增强优化」。消息时间未提供。对照 [Gal Launcher](https://github.com/KamiNeko-pre/gal-launcher) 的大图与选中作品操作、[PotatoVN](https://potatovn.net/usage/quick-start/start-game.html) 的启动与进程跟踪、[Vnite](https://github.com/ximu3/vnite) 的游戏库与时长。沿用审美库的媒体层级、手柄与键盘焦点、渐进披露。

- GAL-12A 作品库可直接切筛选、导入、继续游玩，选中项与主操作一致。运行中再次点击回到同一会话。保持已绑定的版本、下载和实际时长。
- GAL-12B Windows 直接启动本地游戏时优先在当前窗口游玩。按此次启动进程、真实可交互主窗口和有效可见区域决定能否嵌入。离开、切换和关闭宿主时释放原窗口，保留游戏进程及存档。Steam 和转区工具未提供所属游戏窗口时保留外部启动。参考 [Win32 SetParent](https://learn.microsoft.com/windows/win32/api/winuser/nf-winuser-setparent) 关于样式、DPI 和跨进程的限制。启动成功不能代替画面或输入验收。

本次实现将本地 EXE 会话归到游戏库。每部作品可保存「在漫流窗口内游玩」。当前游戏库支持列表和封面切换，窄屏仍可看到主操作，快速切换时先复用已有缩略图。发现页保留偏好的站点，输入搜索词默认并发查已启用来源。确认启动后记录本次进程，重进时复用。时长在运行中、游戏进程退出、漫流正常关闭前分别按增量写入，只有确认游戏退出才触发已开启的存档快照。

同 DPI 的普通窗口尝试真子窗口。透明窗口和不同 DPI 通过 [Win32 窗口所有权](https://learn.microsoft.com/windows/win32/api/winuser/nf-winuser-setwindowlongptra) 和 [窗口定位](https://learn.microsoft.com/windows/win32/api/winuser/nf-winuser-setwindowpos) 将无边框游戏画面对齐到漫流可见区，保留游戏原生输入。后台串行确认句柄归属、实际位置和尺寸。顶层启动窗口仍可能短暂可见。独占全屏、交接给其他进程或游戏自行锁定尺寸时不能保证嵌入。漫流退出后无法再为独立进程累计时长或做退出快照。须在真实 Windows 的普通和透明窗口、多显示器缩放、原生游戏对话框和退出路径核对。

## 用户目标

2026-11-29 用户原话「而且关于这个我们的galgem专区可以做成那种安卓里的那种xbox还是switch模拟器那样的uiux那种很好啊就是大画幅大画幅这种设计真的太棒了这种也很好但还可以更好准备好了就直接开始动工吧我要的是彻底的实现」。本轮截图是 Gal Launcher Cinema 构图参考。用户认可画面主导感、封面条与主启动入口，并授权直接实现。第一条要求包含 Android 和电脑，电脑按漫流 Windows 当前发行目标落地。精确消息 ID 未提供。[社区调研](../research/GALGAME-20261129.md)

## 界面和交互合同

| 要求 | 漫流采用与可观察结果 |
| --- | --- |
| GAL-01 独立入口 | Android 和 Windows 由现有内容区选择器进入 Galgame。使用既有抽屉切换与路由恢复。专区把漫画、成人漫画、番剧、游戏记录各自归属到自己的内容区。 |
| GAL-02 大画幅 | 横屏和 Windows 主机模式以当前作品横版图铺满专区，标题、资料和主启动操作保持可读。下方可见连续封面条和选中描边。竖屏画面从顶端延伸到标题，向底部封面条渐隐，标题与动作留出自己的可点击位置。无横版时可用封面背景，缺图时保持清晰的作品名和添加作品入口。 |
| GAL-03 浏览与返回 | 触屏滑动或点选封面、键盘及 Android 方向键能切换当前作品，切换只更新选中项。开始按钮或确认操作才提交启动。库、最近启动、收藏和搜索共用所选作品身份，可回到同一部作品。输入沿用已有系统返回、键盘焦点和减弱动态效果设置。 |
| GAL-04 导入与资料 | 读已解压游戏目录，查找引擎指纹、可执行文件、命名封面和横版图。多 EXE 候选由用户选择。支持 Steam App ID 条目、手工换图、HTTPS 图片、Bangumi 游戏类型查询及显式关联。搜索失败或无网仍可添加、编辑和启动。原本地游戏文件留在用户所选目录。 |
| GAL-05 双端启动 | Windows 按选中的安全相对路径运行 EXE，工作目录为该文件所在目录，或用固定 Steam 协议提交 App ID。Android 用 Enginehost 启动专用引擎、通过 Winlator-CN 的已公开入口提交真实目录和 EXE，通过 GameNative 提交 Steam App ID。运行器缺失、目录权限失效、位置无法交接、入口无效和失败分别给出恢复提示。 |
| GAL-06 持久化和可恢复性 | 库有单独持久化命名空间，更新提交到同一条记录。收藏和最近启动有实际记录。手工移除只移除库记录。Windows 创建进程、Android/Steam 交接与游戏真正进入剧情使用不同证据。 |

采用漫流现有 Motion 按钮、Ovio 标签页、项目焦点反馈、图片缓存、系统文件选择、设置面板和抽屉逻辑。主画面的局部遮罩在顶部工具与标题附近提高对比，把屏幕中央留给原画。底部横排复用稳定作品键和既有按压反馈。取消动态效果时直接更换画面。图片来自用户选择、本地游戏目录或明确选中的资料条目。截图里的游戏素材不随包分发。

可比参照为 [Gal Launcher Cinema 截图](https://github.com/KamiNeko-pre/gal-launcher/blob/21dfa5497d622b4d2aa5416a8952319c1e1bd73f/docs/assets/screenshots/hero-cinema-2026.png)、[已读 MIT 布局源码](https://github.com/KamiNeko-pre/gal-launcher/blob/21dfa5497d622b4d2aa5416a8952319c1e1bd73f/src/layouts/CinemaLayout.tsx#L174)、[旧图与新图过渡及封面样式](https://github.com/KamiNeko-pre/gal-launcher/blob/21dfa5497d622b4d2aa5416a8952319c1e1bd73f/src/styles.css#L211) 和 [Xbox 焦点可见性指南](https://learn.microsoft.com/en-us/xbox/accessibility/xbox-accessibility-guidelines/113)。此处采用大图、局部渐变、并行的浏览／启动动作以及明确焦点，通过漫流自有 Compose 组件落地。

## 运行依据与体验检查

- Android 公共接入口按照 [Enginehost 固定协议](https://github.com/mytop-project/enginehost/blob/v0.1.5-dev.702/docs/contract.md)、[Winlator-CN 固定协议](https://github.com/hostei33/winlator-cn/blob/v0.4.11.2/docs/external-launch.md) 和 [GameNative v1.4.1 入口源码](https://github.com/utkarshdalal/GameNative/blob/v1.4.1/app/src/main/java/app/gamenative/utils/IntentLaunchManager.kt#L34-L97)。首次运行由用户通过各运行器自身流程安装、授权、安装相应核心或创建容器。外部运行器的存读档仍由其自身负责。
- Android 通过系统文件夹选择授权，漫流保留自身文档读取权限。外部运行器能访问的共享存储真实路径作为另一项条件。文件移动或权限失效时从作品详情重新选择目录。
- 装机检查走产品真实路径。导入一部吉里吉里或 Ren’Py 作品、一部只提供 Windows EXE 的作品及一个已有 Steam 购买记录的条目。查看选中图、缩放到竖屏、用方向键更换封面，确认真实启动、返回、收藏和再次打开。游戏是否正常进正文、声音／过场以及存读档需要逐游戏观察。按现行项目规则由用户体验，源码差异和 CI 触发只证明各自阶段。

## 线上来源与大画幅重做 · 2026-11-29

用户反馈「galgame源一个都没有？？？只支持本地导入？？？」并要求「这里面的大画幅重做」。上一版只有本地库导入和 Bangumi 资料补齐。首个用户动作应能直接发现线上作品、选择来源和进入实际游玩或取得游戏的发行入口。

| 要求 | 新版合同 |
| --- | --- |
| GAL-07 线上发现 | 默认进入发现。Steam、itch.io 和 CnGal 有各自的真实目录与来源选择。Steam 查站内视觉小说，CnGal 查公开游戏索引，itch.io 在已加载的免费手机网页版目录中搜索。独立加载、失败后重试，精选真实作品先出现并由同作品的实时字段补齐。 |
| GAL-08 游玩与发行 | Steam 打开具体商品页，详情可加入库并交接已安装作品给 Windows Steam／Android GameNative。itch.io 打开创作者页的网页游玩入口。CnGal 作品详情按原站发行记录打开明确的平台商店、试玩或作品页。提供浏览器或商店接力所需的确切作品链接。 |
| GAL-09 大画幅构图 | 桌面和横屏用一张连续的发行商场景做主体，轻导航、局部对比、左下标题、浅色主按钮和底部封面带直接浮在画面上。竖屏让横版图在画面上方保持更宽的裁切并向下过渡。只有竖封面时以海报显示，横幅使用稳定作品身份和单次解码请求。 |
| GAL-10 从发现到游戏库 | 发现页可打开详情或收藏，搜索和来源切换只影响发现列表。Steam 用明确 App ID，其他来源用稳定来源键和作品页识别已添加条目，已设置的本地启动与自定义原画保留。 |

参考 Gal Launcher Cinema 的已读 MIT 布局源码，加入 Playnite Ubiquity 的轻导航与独立封面带、HoYoPlay 概念的主要按钮位置、Daria Shalnova 吉卜力概念的手机裁切，以及 Artem Litvin 的电影选择标题占比。新版移除覆盖全屏的暗色叠加，把可读性保护限制在页面边缘。《苍之彼方的四重奏》发现入口使用 Steam 发布方的公开横版原图 URL，原图已单独查看。 [Cinema 源码](https://github.com/KamiNeko-pre/gal-launcher/blob/21dfa5497d622b4d2aa5416a8952319c1e1bd73f/src/layouts/CinemaLayout.tsx) · [Ubiquity 原图](https://github.com/RedSchism/ubiquity/blob/e98f3583639b1c437f539c7b8919b268ae58a0a0/screenshot01.jpg) · [HoYoPlay 概念](https://www.behance.net/gallery/217183275/HoYoPlay-PC-Launcher-UXUI-Design/modules/1245272671) · [吉卜力手机画面](https://mir-s3-cdn-cf.behance.net/project_modules/1400/c20528185857541.657c541b4fb9e.gif) · [电影选择原动画](https://dribbble.com/shots/4913817/attachments/4913817-Movie-selection?mode=media) · [Steam 发行页](https://store.steampowered.com/app/1044620/)

公共连接器与源验证参考。 [Steam 视觉小说目录](https://store.steampowered.com/search/?tags=3799) · [itch.io RSS 文档](https://itch.io/docs/api/overview) · [兰若惊梦作者网页](https://seren-lore.itch.io/dream-of-lanruo) · [CnGal 搜索源码](https://github.com/CnGal/CnGalWebSite/blob/0d22d4db9aa1ca2d1754f4263230d2934dfe2fba/CnGalWebSite/CnGalWebSite.APIServer/Controllers/HomeAPIController.cs#L289) · [CnGal 真实版本示例](https://www.cngal.org/entries/index/5140)

用户负责装机体验。体验重点为发现页原画、三源打开正确发行页，已装 Steam 启动，网页版由创作者页进入，以及竖屏构图、切换图片和无网络回退。项目交付包括推送代码、本机构建 Windows、原位升级原安装和启动回执。

## 作品详情与一键下载

用户进一步明确「主页点进去看到详情如果没下载也提供下载按钮」。舞台封面单击、触摸或按确认进入该作品详情，方向键焦点与滑动仅预览大图。下载是有对应文件版本时的详情主动作，状态沿用同一个版本键，下载中显示实际字节和可获得的总大小，可取消，完毕显示已下载和打开动作。

| 要求 | 下载合同 |
| --- | --- |
| GAL-11 来源实际下载 | 作者直发包含可匿名取得的 Windows ZIP／EXE 和 Android APK，包含《残夏》《晨昏线未眠》等发行。已提供 SHA-256 的包须做校验。鲲 Galgame 使用公开原站协议，在用户点下载时取得链接，托管 ZIP 进入应用内下载，网盘与不符合该文件合同的内容可继续打开原站。Steam 依既有官方客户端下载或进入商店，itch.io 网页版从作者页面启动。 |
| GAL-12 从详情到库 | 下载写临时状态并在成功后公布文件，同时把作品加入游戏库。Windows 可打开文件位置，Android APK 点安装时交给系统确认。解压后的 Windows 游戏可关联目录并启动。下载完成收据在再次打开应用时以文件存在为准。 |

可比开源实现。 [Sena Repo 的下载服务](https://github.com/404-GCross/Sena-Repo/blob/4a53d2f20e3d712f3b4ce24fa5aff34d21b29f7c/client/lib/services/download_service.dart) · [GameNative 自有商店队列](https://github.com/utkarshdalal/GameNative/tree/v1.4.1/app/src/main/cpp/gn-download/rust/src/store_dl) · [鲲点击后获取地址的实现](https://github.com/KunMoe/kun-galgame-forum/blob/5d2b0b70d625f768f782bdd33bd9c344cce468cd/apps/web/app/components/galgame/resource/letmoe/DownloadModal.vue#L29) · [残夏发布](https://github.com/chucinigerenji/zanka/releases/tag/v0.1.0) · [晨昏线未眠发布](https://github.com/MisakaMikoto114514hhh/MorningDuskLine/releases/tag/v1.0.0)

## 第三方资源站优先 · 2026-11-29

用户要求「galgame肯定是通过第三方资源站下载玩啊。。。不能是steam」。发现默认选中鲲 Galgame，《苍之彼方的四重奏》首屏使用鲲站作品的 1920×1080 横幅。移除 Steam 目录查询与发现、详情内的安装入口。旧的本机启动记录仍保留其用户设置。

- 鲲 Galgame 的作品详情同时读取普通鲲站和一起萌的游戏资源。普通资源点击后才领取有效链接、提取码和解压密码。符合文件合同的直链交给漫流下载队列，网盘地址可直接打开并复制对应密码。
- GalZY 通过公开搜索和文件树提供独立目录，用户点击后按该站正常下载流程获取地址。在签发受限或文件不适合当前设备时保留对应资源页。
- 现有作者直发、itch.io 页游和 CnGal 版本信息保留为可选来源。详情的 CnGal 发行清单不再展示 Steam 项。

[鲲普通资源路由](https://github.com/KunMoe/kun-galgame-forum/blob/5d2b0b70d625f768f782bdd33bd9c344cce468cd/apps/api/internal/galgame/resourceapiv1/register.go#L96) · [鲲作品页和横幅出处](https://www.kungal.com/galgame/24) · [GalZY 开放接口](https://github.com/youyou-sudo/galzy/blob/58397f1306d638d7375b86a8671a742e685903ca/apps/web/src/markdown/openapi.md) · [GalZY 下载按钮](https://github.com/youyou-sudo/galzy/blob/58397f1306d638d7375b86a8671a742e685903ca/apps/web/src/components/home/game/download-options.tsx)
## 下载后安装与运行器

- 作品详情下载 ZIP、7z 或 RAR 后流式解压到应用管理目录，检查文件路径、总字节和链接，成功后才写入游戏库。已有版本保留。识别出明确 EXE 时可以从详情启动，多个可能的启动文件交给用户选择。解压失败保留下载文件，可补输密码后重试。分卷文件和需单独执行的系统安装包仍通过对应工具处理。
- Android 受管游戏位于应用的共享媒体目录。官方 MIT 吉里吉里 SDL2 Web 运行核心按需下载和校验，首个兼容范围为单个可独立运行的 `data.xp3`。Enginehost 及 Winlator-CN 另以核验后的上游安装包按需交付，外部运行器仍负责自身授权、核心或容器配置。Android 的 RAR 解包使用 libarchive，支持未加密的受支持格式，含加密条目或部分旧固实 RAR 时保留原包。
- Windows 支持批量识别本地目录、XInput 导航和选择本机日语转区工具。可追踪的本机游戏进程计入实测游玩时长。Android 和 Windows 可备份专用存档目录、恢复选定快照、手动导入导出跨设备 ZIP，恢复前保留保护快照。外部运行器的时长和自动云同步尚未提供。

<a id="gal-installed-play-20261211"></a>

## 已入库游戏的启动 · 2026-12-11

| 用户要求 | 实现与验收 |
| --- | --- |
| Windows 解压入库即可开玩 | 将游戏下载与本机启动同一个入库记录关联。唯一可信的 EXE 从其所在目录运行。已有空启动字段的记录在第一次点击时补齐。排除崩溃报告、安装和修复工具。多个有效候选时在作品上下文内选一次并记住。 |
| 需要准备运行环境时在应用内获得 | Android 根据发行版已经识别的引擎进入实际运行路径。缺少核心时展示单个组件的下载、进度、系统安装和安装后的开始操作。下载继续使用当前来源、签名和 ABI 校验。Windows 把日语转区放在作品管理。 |
| 游戏界面突出作品和开玩 | 桌面游戏库使用现有舞台封面、Motion 交互和最近游玩列表样式。列表行显示本机安装与来源记录的实际差别。选中作品的原画和启动在同一处，找不到原画时优先显示作品名和动作。发现与舞台保留已认可的原画与封面关系。 |

以本机《苍之彼方的四重奏》已解压的记录作体验入口。已核对文件夹中有 `Aokana.exe`、`Aokana_Data` 和 `UnityCrashHandler32.exe`，库里同时有历史来源条目。启动借鉴 [Playnite 的执行文件和工作目录](https://api.playnite.link/docs/manual/library/games/addingGames.html)。视觉沿用用户认可的 [Gal Launcher Cinema 原画和主按钮结构](https://github.com/KamiNeko-pre/gal-launcher/blob/21dfa5497d622b4d2aa5416a8952319c1e1bd73f/src/layouts/CinemaLayout.tsx#L174)，库内构图用漫流既有组件调整。真实游戏进程、安装后的 Android 核心与剧情可用性分别核对。

## Windows 游戏窗口的生命周期 · 2026-12-12

GAL-13 接续「拖动后不更手以及换到其他专区这个独立窗口就暴露了」。用户要求专人研究原生集成。原实现透明窗或 DPI 不同时选用跟随定位的独立窗口，且离开页面即解除承载。新的目标为直接由系统移动和裁切游戏，游戏会话跟随进程，切区只隐藏，明确选独立窗口或退出应用才恢复。

2026-12-12，Unity 2018.2.19 的本机日志含 7,884 条纹理尺寸错误和 D3D11 的 0 × 0 记录。预建视口原为 1 × 1，首次启动需给隐藏父窗口和 Unity 一致的有效客户区。待用户实机核对启动、窗口拖动、切区返回、画面和输入。

- 采用同一主窗口内的原生子视口，作为绘制画布的同级。视口线程处理 Win32 消息。独立窗口先按实际进程识别，子窗口样式、父级、尺寸分别核对。Unity 游戏有对应发行数据时可在启动即传入父窗口。应用不注入、不转发合成按键、不复制截图模拟游玩。
- 真机需分别看快速拖动、调整比例、跨屏、最小化、焦点、游戏中切区与返回、独立游玩后重新进入、游戏自行退出与漫流先退出。外部启动器的另一进程、系统对话框及独占全屏不承诺可嵌入。

[Win32 子窗口与所有者](https://learn.microsoft.com/en-us/windows/win32/winmsg/window-features) · [SetParent](https://learn.microsoft.com/en-us/windows/win32/api/winuser/nf-winuser-setparent) · [混合 DPI](https://learn.microsoft.com/en-us/windows/win32/api/windef/ne-windef-dpi_hosting_behavior) · [Unity 独立播放器](https://docs.unity3d.com/cn/2022.2/Manual/PlayerCommandLineArguments.html)

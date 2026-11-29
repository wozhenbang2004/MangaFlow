# Galgame 专区 · 大画幅主机模式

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

# Kayo Galgame 功能对照

这一批覆盖 Android 和 Windows 的发现、下载、启动、攻略、游戏库与存档。发现默认打开鲲 Galgame。跨站搜索先按已确认的 VNDB 或 Bangumi 作品编号归并，同名候选保留原站条目。每个版本独立记录平台、语言、下载和入库状态。

## 来源

| 来源 | 能力 |
| --- | --- |
| 鲲 Galgame、一起萌 | 搜索、作品详情、逐版本资源、提取码和解压密码。签发成功且适用于当前平台的文件进入下载队列。 |
| GalZY | 按作品搜索、核对 VNDB 编号、读取文件树、领取所选文件。 |
| 书音的图书馆 | 搜索、VNDB 精确反查、作品资料与逐版本入口，展示语言、平台、版式及译制。原站资源页处理领取。 |
| 樱之歌 | 搜索公开全年龄条目，采用同一条目上能核对的 Bangumi、VNDB 链接。原站作品页处理领取。 |
| TouchGal | 在来源设置保存自己的现有授权 Token 后搜索，读取资料、原量表评分和逐资源入口。原站处理文件领取。 |
| 作者直发、itch.io、CnGal | 作者发行包下载、创作者网页试玩及 CnGal 原始版本入口。 |
| NextMoe、VNDB、Bangumi、月幕 Galgame、2DFan | 资料搜索和手动关联。按来源提供别名、日期、开发商、评分及票数、制作人员、标签或截图。 |
| 鲲补丁站、2DFan | 作品详情和库内游戏均可找补丁，按已确认 ID 或手动选择候选定位具体版本，打开对应补丁页。 |

来源独立加载和重试。相同检索刷新时保留此前成功结果。只在上游协议明确作品身份时归并，名称相同、区分版次或标识冲突的结果仍可在 Kayo 打开对应站点核对。对于直接返回可用地址的来源，详情和统一下载记录同时反映队列、实际字节、解压、入库和失败。

## 按设备显示资源与应用内下载

Android 和 Windows 自动识别本机平台。发行目录、下载条目、补丁和历史记录按具体版本或文件筛选。混合平台发布包中的文件须各自具备本机平台依据。平台未知的作品仍可查资料，确定本机平台的资源才会出现下载操作。

作品页、站点、补丁、资料与网盘链接在 Kayo 内置网页打开。能够确认平台的 HTTPS 文件在确认后交给应用下载队列，进度、解压密码和入库都在队列内处理。普通网页下载单独建立本地记录，来源 API 直接返回的包保留原作品归属。独立网页会话支持同站已识别文件的登录后 GET 下载。会话信息只用于用户确认的原始文件请求，跳转后的请求独立发送。依赖 Blob、POST 或其他站点会话的文件仍需对应来源适配。

Android 的 APK 安装使用系统确认。已识别的脚本作品显示适用的安卓运行方式。Windows 默认直接启动游戏 EXE，日语转区为可选启动方式。原生安装程序和游戏启动由系统执行。

## Android 本机发行版与运行器

在作品的本机版本下载并解压，或从游戏库授权已有目录。两种入口使用同一套文件检查。库记录中的「重新识别发行版」用于修改补丁和移动目录后的重绑，保留原条目可沿用其存档关联。「管理此作品的运行器」只显示适用于当前发行版的组件和恢复操作。

| 游戏文件 | Kayo 的选择 | 兼容边界 |
| --- | --- | --- |
| 单个 `data.xp3` | 检查归档头、索引和伴随文件，128 MiB 内的小型发行版可用吉里吉里 Web 核心。 | 核心首次下载后可离线使用。切换到已准备的历史核心前先保护存档。 |
| 吉里吉里完整目录、ONS 脚本 | 按需安装 Kayo 同签名的独立 ARM64 组件。吉里吉里按设备选择 4 KiB 兼容版本或独立构建的 16 KiB 版本，安装后核对 ELF。游戏在当前任务中全屏打开。 | 入口脚本、加密扩展、视频和原版 DLL 都会影响具体作品。 |
| Ren’Py 游戏目录 | 根据发行版的版本标记选择同版官方 Python 和 WebAssembly 运行时。 | 已登记 7.4–7.8、8.1–8.6 系列的 57 个版本。未登记版、Windows 原生模块和超出当前网页宿主容量的发行版需另选版本。 |
| TyranoScript 或 RPG Maker MV/MZ | 检查网页入口、游戏数据和启用的插件，在本地 WebView 打开。 | 依赖桌面 Node 的插件及旧版 RPG Maker 需专用工具。 |
| APK、PSP、Windows EXE | APK 核验包名、版本、签名和本机 ABI 后请求系统安装。PSP 使用 PPSSPP。手动选择的 x86/x64 Windows 目录可交给 Winlator-CN，x86 可另打开 Hitode 游戏库。 | Windows 文件只出现在本机手动导入的兼容入口。外部运行器的游戏状态由其自身管理。 |

内置宿主把首帧、实际前台时长和退出存档分开记录。详情可查看上一次游戏会话，外部交接只记录启动请求。浏览器备份恢复到同一发行版的存储，原生存档按作品、发行版和核心独立保存。

实机验收仍待完成。第一项是在同一部手机上分别导入和下载同一份合法单 XP3，完成首次准备、离线冷启动、正文存档、退出、再次冷启动读档及目录重绑。「实玩记录」按发行版、实际运行核心和设备分别保存正文、冷启动读档、语音和过场的人工确认。多 XP3 的补丁优先级、ONS 字体与编码、Ren’Py 7/8 回滚以及 Windows 工具的图形后端仍需逐作品核对。

## 与开源项目对照

| 对照项目 | 已接入 Kayo | 仍需补齐或实机验证 |
| --- | --- | --- |
| [SearchGal](https://github.com/Moe-Sakura/SearchGal) | 第三方资源站、多源并行检索、单源关闭和重试、确认同作聚合、同名候选、逐版本跳转。 | 其余站点的可用协议和覆盖率。 |
| [GalGear](https://github.com/CbShuiMu/GalGear) | 多资料源、独立资料锁、标签筛选、个人评分和备注、补丁搜索、来源路线攻略、已安装日语转区工具、手动 WebDAV 快照、Windows 正常游戏进程退出后可选本地快照。 | 自动应用补丁和冲突恢复、多个存档目录、窗口焦点时长、截图快捷键、实时游戏画面增强。 |
| [PotatoVN](https://github.com/GoldenPotato137/PotatoVN)、[LunaBox](https://github.com/Saramanda9988/LunaBox) | 浏览和收藏、游玩状态与统计、桌面目录批量扫描、便携 JSON、已确认格式的库迁移、现有 Bangumi 帐号的游戏状态读写。 | 批量资料核对、更多外部收藏帐号、原有客户端完整备份容器及图片迁移。 |
| [YukiHub](https://github.com/xm486/YukiHub)、[RinneMobile](https://github.com/Weiss-UltimateSavior/RinneMobile) | Android 本地游戏、系统 APK 安装与签名校验、已安装应用快捷方式、显式 PPSSPP 交接、吉里吉里和 Enginehost，以及已手动关联的 Winlator 本地游戏。 | 每个引擎和作品的实际兼容性、Android 外置运行器时长、GameHub 导入、账号互通、社交和展厅。 |
| [LunaTranslator](https://github.com/HIllya51/LunaTranslator) | 游戏详情维持 Kayo 内部操作流程。 | 实时 OCR、字幕、文本钩子和逐游戏自动配置仍需内置实现。 |

可直接导入的库格式为 Kayo JSON、从 PotatoVN 备份取出的 `data.galgames.json`、Vnite `gameDocs.json`、Playnite 的 LunaBox 导出 JSON 以及 LunaBox 旧版 `games.csv`。本机启动路径、APK 签名、存档和运行器配置按设备重新关联。迁移不会覆盖已有记录，刷新资料默认补空字段；封面、横版图与简介可各自锁定。

WebDAV 复用现有账号与网络线路，按作品身份或手工配对码保存独立版本。用户选择上传和下载，下载校验内容摘要及作品配对，导入只增加本地快照，明确恢复时再替换当前专用存档目录并保留恢复前备份。不同引擎或版次需核对存档格式。后续的跨端自动同步与冲突界面仍需实现。

鲲站攻略先展示适用版本和来源，经用户选择后才显示路线和选项。上线验收覆盖 Android APK、受支持的 Android 游戏目录、Windows 本机 EXE 及各自的下载队列。分别核对同名重制版、已入库版本启动、重启后的下载记录与两端 WebDAV 存档恢复。源码和 CI 状态分别记录，真实账号和设备结果以实测为准。

## 接口依据

- [NextMoe 目录文档](https://developer.nextmoe.dev/docs/v2/listCatalogWorks)、[VNDB Kana](https://api.vndb.org/kana)、[Bangumi OpenAPI](https://github.com/bangumi/api/blob/master/open-api/v0.yaml)、[月幕 Galgame 开发者文档](https://www.ymgal.games/developer)、[2DFan 官方域名](https://github.com/2dfan/domains)
- [鲲 Galgame 作品与资源路由](https://github.com/KunMoe/kun-galgame-forum/tree/27bb9dc834ba21b03b0cc330fb0d6b0dfe5af38b/apps/api/internal/galgame)、[鲲补丁站](https://github.com/KunMoe/kun-galgame-patch)、[书音资源处理器](https://github.com/Ringyuki/shionlib/blob/6a2163384424e23321ffb33ec98b889be7eb2902/apps/api/internal/transport/http/downloadhttp/handler.go)、[TouchGal 开发者文档](https://developer.touchgal.com/)
- [Hikarinagi 授权文档](https://www.hikarinagi.org/developers/guide/auth)。其接入需要取得应用授权。SearchGal 的其他连接器需分别确认站点和版本合同。

## 作品详情、发行目录和原生发现

用户以鲲站真实作品页为对照，要求补齐每部作品的完整信息和站点功能。发现、库内资源入口、榜单、发售日历及原生筛选进入同一个作品详情。横屏使用左侧原画及操作、右侧资料导航，较窄窗口使用上下布局。打开关联作品后，返回可恢复上一部作品的来源、标签页和阅读位置。

| 入口 | 源站数据与交互 |
| --- | --- |
| 概览 | 多语言简介、译文来源、原名与别名、发行时间精度、年龄分级、引擎、内容与技术标签、外部资料页。分来源保留数据，剧透标签在用户选择后展示。 |
| 版本 | 区分资源站下载、发行目录、已入库版本和补丁。NextMoe 按已确认的目录编号分页列出版本，支持平台与语言筛选。鲲及一起萌沿用原站取址。书音、TouchGal、GalZY 版本保留原有语言、平台、版式、文件大小或类型信息。TouchGal 本体和补丁各用其对应资源入口。 |
| 人物 | 会社、开发发行职责、分职能制作名单、角色、配音和立绘。鲲站角色、制作人员、会社、系列、标签、引擎可在应用内继续查看资料及分页的关联作品。 |
| 图集 | 横版原画、封面和游戏截图分别浏览，可查看大图与原始出处。符合本机图片读取条件的图片可设为游戏库封面或横版图。 |
| 关联 | 保留站点提供的续作、前传、衍生、同系列等关系。身份可靠的 Galgame 可在应用内打开。 |
| 评价 | 分来源显示原量表、人数、排名、分布与时长。鲲站玩家评价和作品讨论分别读取，保留排序、分页、作者、剧透及可公开读取的回复。 |
| 攻略与来源 | 已确认鲲站作品展示对应攻略。原站补丁列表用明确作品编号，其他来源保留手工选候选。跨网站来源切换独立，搜索候选保留身份区分。 |
| 发现工具 | 鲲站原生资源筛选和排序、按日期精度显示的发售日历，以及 NextMoe 按来源或共识维度的排行。点选结果打开同一作品详情。 |

完整结构以鲲站和 NextMoe 为基线。VNDB、Bangumi、月幕、2DFan、CnGal、书音、TouchGal 和 GalZY 提供各自公开或用户授权能读取的字段。可分页的列表保留原始排序、结果总数或游标。NextMoe 共识榜保留官方估计口径与原始分来源。Hikarinagi 的目录需要 Kayo 注册 OAuth 应用并配置回调。其他账户写入、社区互动和站点运营接口需要各站正式授权及独立设计。

可复核样本为《苍之彼方的四重奏》和《饿殍：明末千里行》。比对原站标题、发行目录、人物／声优、主图、系列、评分分布和讨论，再分别查看某个资源及补丁是否准确回到所属版本。使用涉及剧透的作品核对揭示动作，调整窗口宽度核对位置保持，装机后核对评分、版本、原站交接及账号授权。源码覆盖与构建和实机效果分别记录。

[鲲站样本](https://www.kungal.com/galgame/24) · [鲲站公开实现](https://github.com/KunMoe/kun-galgame-forum/tree/27bb9dc834ba21b03b0cc330fb0d6b0dfe5af38b/apps/api/internal/galgame) · [NextMoe 作品合同](https://developer.nextmoe.dev/docs/v2/getCatalogWork) · [TouchGal 补丁接口](https://developer.touchgal.com/docs/api/game-patches) · [Hikarinagi OAuth](https://www.hikarinagi.org/developers/guide/user-flow)

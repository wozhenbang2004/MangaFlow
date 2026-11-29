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

来源独立加载和重试。相同检索刷新时保留此前成功结果。只在上游协议明确作品身份时归并，名称相同、区分版次或标识冲突的结果仍可打开对应原站核对。下载按原站版本推进。对于返回可用地址的来源，详情和统一下载记录同时反映队列、实际字节、解压、入库和失败。需要帐号、签发或评论领取的入口交给对应版本的原站流程。

## 与开源项目对照

| 对照项目 | 已接入 Kayo | 仍需补齐或实机验证 |
| --- | --- | --- |
| [SearchGal](https://github.com/Moe-Sakura/SearchGal) | 第三方资源站、多源并行检索、单源关闭和重试、确认同作聚合、同名候选、逐版本跳转。 | 其余站点的可用协议和覆盖率。 |
| [GalGear](https://github.com/CbShuiMu/GalGear) | 多资料源、独立资料锁、标签筛选、个人评分和备注、补丁搜索、来源路线攻略、已安装日语转区工具、手动 WebDAV 快照、Windows 正常游戏进程退出后可选本地快照。 | 自动应用补丁和冲突恢复、多个存档目录、窗口焦点时长、截图快捷键、实时游戏画面增强。 |
| [PotatoVN](https://github.com/GoldenPotato137/PotatoVN)、[LunaBox](https://github.com/Saramanda9988/LunaBox) | 浏览和收藏、游玩状态与统计、桌面目录批量扫描、便携 JSON、已确认格式的库迁移、现有 Bangumi 帐号的游戏状态读写。 | 批量资料核对、更多外部收藏帐号、原有客户端完整备份容器及图片迁移。 |
| [YukiHub](https://github.com/xm486/YukiHub)、[RinneMobile](https://github.com/Weiss-UltimateSavior/RinneMobile) | Android 本地游戏、系统 APK 安装与签名校验、已安装应用快捷方式、显式 PPSSPP 交接、既有 吉里吉里、Enginehost 和 Winlator-CN 路径、已标注 Windows 版的压缩包可在 Android 解压入库。 | 每个引擎和作品的实际兼容性、Android 外置运行器时长、GameHub 导入、账号互通、社交和展厅。 |
| [LunaTranslator](https://github.com/HIllya51/LunaTranslator) | Windows 游戏详情可显式启动用户已安装的翻译器，当前游戏窗口在翻译器内选择。 | 内置 OCR、字幕、文本钩子和逐游戏自动配置。 |

可直接导入的库格式为 Kayo JSON、从 PotatoVN 备份取出的 `data.galgames.json`、Vnite `gameDocs.json`、Playnite 的 LunaBox 导出 JSON 以及 LunaBox 旧版 `games.csv`。本机启动路径、APK 签名、存档和运行器配置按设备重新关联。迁移不会覆盖已有记录，刷新资料默认补空字段；封面、横版图与简介可各自锁定。

WebDAV 复用现有账号与网络线路，按作品身份或手工配对码保存独立版本。用户选择上传和下载，下载校验内容摘要及作品配对，导入只增加本地快照，明确恢复时再替换当前专用存档目录并保留恢复前备份。不同引擎或版次需核对存档格式。后续的跨端自动同步与冲突界面仍需实现。

鲲站攻略先展示适用版本和来源，经用户选择后才显示路线和选项。正式上线体验需核对三类版本：Android APK、Android 通过 Winlator 开 Windows 包，以及 Windows 本地 EXE。再分别核对同名重制版能否区分、已入库版本能否启动、程序重启后的下载记录和两台设备的 WebDAV 存档来回恢复。源码和 CI 状态分别记录，真实账号和设备结果以实测为准。

## 接口依据

- [NextMoe 目录文档](https://developer.nextmoe.dev/docs/v2/listCatalogWorks)、[VNDB Kana](https://api.vndb.org/kana)、[Bangumi OpenAPI](https://github.com/bangumi/api/blob/master/open-api/v0.yaml)、[月幕 Galgame 开发者文档](https://www.ymgal.games/developer)、[2DFan 官方域名](https://github.com/2dfan/domains)
- [鲲 Galgame 作品与资源路由](https://github.com/KunMoe/kun-galgame-forum/tree/27bb9dc834ba21b03b0cc330fb0d6b0dfe5af38b/apps/api/internal/galgame)、[鲲补丁站](https://github.com/KunMoe/kun-galgame-patch)、[书音资源处理器](https://github.com/Ringyuki/shionlib/blob/6a2163384424e23321ffb33ec98b889be7eb2902/apps/api/internal/transport/http/downloadhttp/handler.go)、[TouchGal 开发者文档](https://developer.touchgal.com/)
- [Hikarinagi 授权文档](https://www.hikarinagi.org/developers/guide/auth)。其接入需要取得应用授权。SearchGal 的其他连接器需分别确认站点和版本合同。

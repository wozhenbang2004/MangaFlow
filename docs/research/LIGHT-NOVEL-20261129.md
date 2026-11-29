# Kayo 轻小说社区调研 · 2026-11-29

## 用户目标与当前阶段

用户原话「给我们的漫画软件接入轻小说功能，先去社区调研现有的轻小说项目。。。我们只专注安卓和电脑」。项目为 Kayo / MangaFlow。电脑第一目标按现有产品的 Windows 端理解，macOS 和 Linux 安装包仅用作上游成熟度信号。本阶段为 Discovery，以下选型均是候选。源码基线为调研时 GitHub main `a9993a367a3d8e2638e848a92e02e6590ea1309a`，另读取本机现有 checkout 中的共享模块。证据来自公开用户原帖、维护者解释、发布资产、上游源码和官方文档，涉及候选的软件安装、双端运行、Kayo 界面体验和正文源实时可用性均未验证。

## 书源与接口优先 · 用户补充

用户原话「我们主要是研究他们的功能和接口源呢知道吗我们拿来用接口源」。本轮优先交付真实接口链、可移植的解析代码和来源独立性。下表的完整链表示已从源码找到搜索至正文的实现。运行成功、当前访问权限和第三方接口稳定性仍以实际来源为准。本轮执行公开仓库、文档和维护记录的只读核对。

| 来源 | 上游与访问形式 | 对应能力和限制 | Kayo 建议 |
| --- | --- | --- | --- |
| 拷贝小说 | 拷贝源站的 JSON 接口，Kira 及 CopyManga_Neo 是实现参照。Kira 代码 MIT。 | 搜索、分类榜单、最近更新、详情、全卷目录、卷 TXT 和顺序插图。小说收藏和历史有独立账号接口。正文按卷的访问状态决定。 | 第一优先。用现有拷贝域名配置、SourceHttp、路由及用户会话边界，移植小说请求和解析合同。 |
| LightNovel.fun | Shiori v1.4.4 使用源站自身网页 JSON 代理，客户端代码 MIT。 | 已有免账号、免 Cookie 的源码请求配置。书籍、卷、章各有独立标识，分页目录、逐章 HTML、正文插图、锁章。Shiori 未实现发现榜和追更接口。 | 第二优先。为逐章正文建立独立适配器，用卷章 ID 对比做更新检查。 |
| 轻小说文库 Wenku8 | Wild / LightNovelReader 走源站 HTML，pywenku8api 包装同站网页和静态资源。MewX 与 Wenku8 Flutter 的生产 App 协议模块没有随公开源码交付。 | 网页路径有搜索、书目、卷章、正文图文和更新榜。不同实现的搜索会话和登录要求存在差异。Ciallo 的 Wenku8 Library 和 Wenku8-OPDS 是其他运营方基于同一书库提供的 EPUB 分发路线。 | 需要新增中文书库时评估网页适配。对 EPUB 分发可考虑用户添加 OPDS。按来源身份识别这几条入口，避免搜书重复。 |
| SF 轻小说／轻之文库 | Ciallo 的 Kotlin + Jsoup 网页适配，可参考 MIT 实现。轻之文库也有 LNReader MIT 官方插件仓内的第三方站点适配。 | SF 站点搜索、目录和公开章节；轻之文库有分卷、公开章节和插图。现有 Ciallo 完整下载路径遇锁章或缺章会主动失败。 | 作为互补内容源。保留锁章状态，适配前查真实目录和正文样本。 |
| 哔哩轻小说／Linovelib | LNReader 简中 JSON 经过用户自备 LDS 服务，非原站对外 API。繁中有站点 HTML 解析，另有社区 Legado 规则。 | 繁中解析可参考分卷、正文多页和插图。LNReader 有简中 JSON 失败的用户报告，繁中有搜索更换为 Google CSE 的维护记录。 | 暂缓内置。要接时锁定实际线路和当前搜索实现，再移植目录和正文解析。 |
| ESJ Zone | 第三方网页解析，novel-downloader 的 MIT 代码覆盖独立搜索、请求、解析。 | 分卷、正文和图片有现成实现，部分页面需要用户正常登录。 | 作为下一批有明确源码的独立中文书库。 |
| Novelia／AutoNovel | 自有机翻站开放的前后端项目。Ciallo 调用该站 JSON 查询多个日文网文站的中文机翻。 | 有搜索、排行、分组目录、逐章正文和整本文件接口。Ciallo 代码明确处理访客搜索 HTTP 401，中文段落也可能未齐。项目源码与该运营实例的设定分别核对。 | 可选日文网文机翻来源，优先级低于稳定中文轻小说正文。 |

### 首批在线接口

**拷贝小说，Kira 固定版。** `GET /api/v3/search/books` 用 `q`、空 `q_type`、`limit`、`offset`。发现 `GET /api/v3/books` 支持 `ordering=-popular` 与 `-datetime_updated`。`GET /api/v3/book/{path}` 取详情，`GET /api/v3/book/{path}/volumes` 取卷目录，`GET /api/v3/book/{path}/volume/{volumeId}` 取卷内容描述。成功 JSON 使用 `code=200` 与 `results`。作品路径、账号动作 UUID、卷 ID 各自保持来源语义。读取 `is_lock` 后按返回 `txt_addr` 下载卷正文，用 `txt_encoding` 解码，遵守 `contents` 原顺序。文本条目用从零开始的 `start_lines` 到不含 `end_lines` 切章，插图条目用 `content` 指向图片。文本及图片下载与会话隔离。Kayo 原漫画请求和 Kira 小说原版的详情请求参数不同，小说应保留单独的接口参数约定。作品列表有 `datetime_updated` / `last_chapter`，本地续读与源最新章分开。账号收藏、浏览历史和评论有后续适配依据。[请求实现](https://github.com/caolib/kira/blob/480ddf3bf645e01aba9f465df27ae1bfb2653d73/lib/api/novel/novel_api.dart) · [响应模型](https://github.com/caolib/kira/blob/480ddf3bf645e01aba9f465df27ae1bfb2653d73/lib/models/novel.dart) · [正文切分](https://github.com/caolib/kira/blob/480ddf3bf645e01aba9f465df27ae1bfb2653d73/lib/api/novel/novel_text.dart) · [CopyManga_Neo 账号接口](https://github.com/rchdliang/CopyManga_Neo/blob/36ec484fb6ee166456f8025917963fcf8e9e2ce8/shared/src/commonMain/kotlin/com/rchdliang/copymanga_neo/data/remote/portable/api/MemberWriteApiService.kt)

**LightNovel.fun，Shiori v1.4.4。** 请求均为 JSON POST，路径前缀 `/api/pc-proxy`。搜索 `/api/bff/apk-search-result-v1`，其余四项走 `/api/new-content-read/` 下的 `get-book-detail`、`get-book-volumes`、`get-volume-chapters`、`get-chapter-detail`。成功 JSON 使用 `code=0` 与 `data`。目录用 `book_id`、`volume_id`、分页参数。读章用 `book_id`、`chapter_id`，处理锁章并保留目录项。正文使用 `body_snapshot.body_html` 和 `body_text`，图文同序，图片地址需遵循站点给出的实际有效性。公开未见站方承诺的第三方版本合同。[接口](https://github.com/Memory1031/shiori-reader/blob/v1.4.4/lib/data/sources/lightnovel/lightnovel_api.dart) · [目录](https://github.com/Memory1031/shiori-reader/blob/v1.4.4/lib/data/sources/lightnovel/lightnovel_catalog.dart) · [正文与插图](https://github.com/Memory1031/shiori-reader/blob/v1.4.4/lib/data/sources/lightnovel/lightnovel_chapter.dart)

### 其余来源与平台约定

- Wenku8 直连网页与中继映射。[Wild 网页客户代码](https://github.com/niuhuan/wild/blob/a7d72716b623a7cbcb73aa95abfb737ac61ead84/rust/src/wenku8/client.rs) · [Wenku8 Flutter 公开源码边界](https://github.com/mikufoxxx/Wenku8_Flutter/blob/v0.5.6/.gitignore) · [pywenku8api](https://github.com/WorldObservationLog/pywenku8api) · [Ciallo EPUB 镜像适配器](https://github.com/roxycon-dev/Ciallo-Reader/blob/v1.6.9/app/src/main/java/com/example/source/impl/Wenku8LibrarySource.kt) · [Wenku8-OPDS 服务说明](https://github.com/WorldObservationLog/wenku8-opds-readme)
- SF / 轻之文库与哔哩轻小说。[Ciallo 公开网页源码](https://github.com/roxycon-dev/Ciallo-Reader/blob/v1.6.9/app/src/main/java/com/example/source/impl/PublicNovelSource.kt) · [LNReader 简中实现和 LDS 依赖](https://github.com/LNReader/lnreader-plugins/blob/9be1056ce95d86eb67726e4ed9cdaf34425afee1/plugins/chinese/linovelib.ts) · [简中用户故障](https://github.com/LNReader/lnreader-plugins/issues/2374) · [繁中搜索变更](https://github.com/LNReader/lnreader-plugins/pull/2683) · [社区规则维护](https://github.com/suwa-ko/legado-sources)
- ESJ Zone 可参考固定的 [MIT 逐站实现](https://github.com/saudadez21/novel-downloader/tree/843bb8f16eabe9011b51e898b70cb5468e09d650/src/novel_downloader/plugins/sites/esjzone) 和 [访问及能力说明](https://github.com/saudadez21/novel-downloader/blob/843bb8f16eabe9011b51e898b70cb5468e09d650/docs/supported-sites/site-details/esjzone.md)。
- AutoNovel 已核对服务端请求与 Ciallo 客户端行为。项目端使查询认证可选，Ciallo 源码记录部署实例的匿名搜索失败情形。访问可用性按实例确认。[服务端路由](https://github.com/auto-novel/auto-novel/blob/54bad223081bad2ac4053e71688b285eed50df4a/server/src/main/kotlin/api/RouteWebNovel.kt) · [Ciallo 实现](https://github.com/roxycon-dev/Ciallo-Reader/blob/v1.6.9/app/src/main/java/com/example/source/impl/AutoNovelSource.kt)
- 正式元数据和全文补充。Bangumi 用作品检索、详情、相关条目配同 IP。Narou 官方 API 可日文作品发现与更新时间。J-Novel Club 有可购买的英文无 DRM EPUB，也有社区客户端使用用户账号权益访问付费内容的接口先例。OPDS 可让用户配置自有书库 feed。[Bangumi OpenAPI](https://github.com/bangumi/api/blob/master/open-api/v0.yaml) · [Narou 官方文档](https://dev.syosetu.com/man/api/) · [J-Novel Club](https://j-novel.club/howitworks) · [JNC 社区客户端](https://github.com/reubensinha/jnc-reader.koplugin/blob/main/api.lua) · [OPDS 2.0](https://specs.opds.io/opds-2.0.html)
- Kotlin 共享层优先用 Kayo 现有 HTTP 与路由。各源适配器共同交付搜索结果、作品详情、卷章目录、有序正文段和图，以及可用的源更新信息。Kayo 当前 Venera 插件正文合同为图片页，LNReader 和 Legado 还有各自不同的宿主接口。首批移植明确的来源适配，后续扩展插件宿主以实际来源需求为依据。

## 项目比较

| 项目 | 平台与许可 | 对 Kayo 的价值与边界 |
| --- | --- | --- |
| Kototoro v2.5.6 | Android、Windows x64、macOS、Linux，Apache-2.0 | 与 Kayo 的 Kotlin Multiplatform/Compose 栈最接近。共享小说文档保留正文范围和插图块。桌面用段落锚点处理重排，章节万分比用于跨布局进度。上游的 Android 与 Windows 书源能力有差异。Windows 独立本地 EPUB/TXT 导入尚未核实。 |
| Shiori v1.4.4 | Android、Windows、macOS，MIT | 专用轻小说体验参照。分卷、TXT/EPUB、正文插图缩放、脚注与日文注音，电脑宽屏双页、键盘操作与跳转后返回。官方界面示例使用作者原创演示小说。在线源专用，FAQ 未承诺跨端同步。Flutter 源码主要作体验与格式参照。 |
| Mangayomi v0.9.97 | Android、Windows、macOS、Linux，Apache-2.0 | 同一个壳内有漫画、小说、番剧，已有内容类型切换、小说独立排版、更新及历史。可从既有 HTML 渲染和 EPUB 插图实现了解文档结构。Windows 用户报告部分扩展需要 APK Bridge，具体扩展逐端核验。 |
| Ciallo Reader v1.6.9 | Android，MIT | 同一书架管理漫画和小说，独立记忆类型筛选及阅读设置。支持 TXT、EPUB、CBZ。小说阅读器有全屏插图入口。 |
| MewX 轻小说文库 / Wenku8 Flutter | Android，GPL 系列 | 中文轻小说专用样板。卷目录默认落在当前卷，能离线保存正文和插图，有插图查看。MewX 的生产协议模块为私有，公开构建使用 stub。Wenku8 Flutter 后续版本收敛至单源和本地导入。 |
| IReader v2.0.27 / Tsundoku v0.3.4 | IReader 有 Android、Windows、macOS、Linux，Tsundoku 为 Android，均 Apache-2.0 | IReader 证明在线小说源与跨端发布可并存，扩展仓里有正文图缺失的单条用户报告。Tsundoku 是 Mihon 扩轻小说的直接案例。导入多卷 EPUB 可预览目录、纠正卷序。其维护者解释内置源曾导致修源也需发整包。 |
| Norea / HOMURA | Norea 有 Android、Windows 的 dev-0.2 预发布。HOMURA v2.3.4 有 Android、Windows、macOS、Linux，MIT | 本地优先的合用书架、图文各用阅读器、文件导入有直接参照。HOMURA 上有人要求沿用 WebDAV 书库及进度，也有人希望递归导入保留既有目录。跨设备体验仍须逐项看运行证据。 |

- Kototoro [发布包](https://github.com/Kototoro-app/Kototoro/releases/tag/v2.5.6) · [双端能力矩阵](https://kototoro-app.github.io/Kototoro/architecture/windows-feature-parity-2026-10) · [小说文档源码](https://raw.githubusercontent.com/Kototoro-app/Kototoro/v2.5.6/reader-novel/src/commonMain/kotlin/org/skepsun/kototoro/reader/novel/NovelDocument.kt) · [位置源码](https://raw.githubusercontent.com/Kototoro-app/Kototoro/v2.5.6/reader-novel/src/commonMain/kotlin/org/skepsun/kototoro/reader/novel/NovelChapterProgress.kt)。
- Shiori [官方图文和说明](https://memory1031.github.io/shiori-reader/en/) · [发布](https://github.com/Memory1031/shiori-reader/releases/tag/v1.4.4) · [轻小说章节与插图代码](https://github.com/Memory1031/shiori-reader/blob/v1.4.4/lib/data/sources/lightnovel/lightnovel_chapter.dart)。
- Mangayomi [发布](https://github.com/kodjodevf/mangayomi/releases/tag/v0.9.97) · [独立图文阅读代码](https://github.com/kodjodevf/mangayomi/blob/v0.9.97/lib/modules/novel/widgets/novel_html_content.dart) · [Windows 扩展讨论](https://github.com/kodjodevf/mangayomi/discussions/676) · [刷新覆盖旧进度的修复](https://github.com/kodjodevf/mangayomi/pull/1084)。
- Ciallo [发布](https://github.com/roxycon-dev/Ciallo-Reader/releases/tag/v1.6.9) · [图文阅读器](https://github.com/roxycon-dev/Ciallo-Reader/blob/main/app/src/main/java/com/example/ui/ReaderScreen.kt#L2674)。MewX [仓库](https://github.com/MewX/light-novel-library_Wenku8_Android) · [v2.1.0](https://github.com/MewX/light-novel-library_Wenku8_Android/releases/tag/v2.1.0)。Wenku8 Flutter [Linux.do 原帖](https://linux.do/t/topic/3036920) · [v0.5.6](https://github.com/mikufoxxx/Wenku8_Flutter/releases/tag/v0.5.6) · [本地图加载慢的用户报告](https://github.com/mikufoxxx/Wenku8_Flutter/issues/92)。
- IReader [双端发布](https://github.com/IReaderorg/IReader/releases/tag/v2.0.27) · [插图报告](https://github.com/IReaderorg/IReader-extensions/issues/187)。Tsundoku [多卷导入](https://tsundoku-otaku.github.io/docs/guides/local-source/novels) · [开发者与用户讨论](https://www.reddit.com/r/animeapp/comments/1t09e87/tsundoku_mihonbased_novel_reading_app/)。
- Norea [项目和预发布状态](https://github.com/tinywind/norea/releases/tag/dev-0.2)。HOMURA [发布资产](https://github.com/Leon-Ning-san/HomuraReader/releases/expanded_assets/v2.3.4) · [WebDAV 用户反馈](https://github.com/Leon-Ning-san/HomuraReader/issues/19)。

## 社区证据与建议验收点

- LN-01 初始入口与分卷。用户希望找到小说后直接阅读或导入。Legado 的三级目录和独立番外曾发生错挂，修复分开目录节点和阅读位置身份。导入有多层目录的 EPUB 时保留目录、番外和源插图位置，进入详情后可以直接继续阅读。纯 TXT 允许单卷或可靠分章，章节识别不足时有可读降级。[Legado 用户报告](https://github.com/LegadoTeam/legado/issues/1074) · [合入的修复](https://github.com/LegadoTeam/legado/pull/1186)
- LN-02 字体变化后继续阅读。两个平台以同一版内容章节 ID 与段落／字符位置定位，比例可作无法精确对应时的回退。缩放窗口、调整字号、换滚动布局及重新打开后应恢复同一段。Android 触控，Windows 有键盘及鼠标滚轮，阅读区限制正文行宽。[Kototoro 位置实现](https://raw.githubusercontent.com/Kototoro-app/Kototoro/v2.5.6/reader-novel/src/commonMain/kotlin/org/skepsun/kototoro/reader/novel/NovelChapterProgress.kt) · [Readium Locator](https://github.com/readium/kotlin-toolkit/blob/develop/docs/guides/getting-started.md#locator)
- LN-03 找书和追更。拷贝小说源已有搜索、详情、卷目录、文本与编码的公开源码先例。首批线上接入取决于当前可用的访问渠道与卷正文格式。图片不完整或来源失败时保留目录和已存进度，明确展示相应状态。Android 与 Windows 应对照同一实际来源。Linux.do 用户表示完结作品可本地导入，连载更依赖在线更新，维护者另有解析失败和上游变更的公开反馈。[Kayo 既有拷贝调研](COPY-API-20261118.md#55-轻小说独立模块全部待接入) · [Linux.do 书源讨论](https://linux.do/t/topic/3121462) · [V2EX 连载导入取舍](https://www.v2ex.com/t/1028599)
- LN-04 同作品入口。漫画、番剧、轻小说有各自内容、卷章身份与进度。后续拿到明确作品关系才显示「原作轻小说」等链接。Kavita 曾修复同名 EPUB 漫画被匹配到同名小说的历史问题。J-Novel Club 已展示同作品聚合下的清楚版本入口。[出版方作品页](https://j-novel.club/ascendance-of-a-bookworm) · [Kavita 历史问题](https://github.com/Kareadita/Kavita/issues/3984)

## 接到 Kayo 的建议

在 Kayo 的共享 Kotlin/Compose 应用壳中给轻小说明确入口，复用现有导航、封面、工具栏、主题和返回逻辑。使用独立的轻小说作品、卷章、图文正文、阅读位置。既有 `LibraryStore.ReadingProgress` 是漫画实体及图片页索引，小说状态单独保存。Kototoro 的图文文档和段落定位可进入代码级适配候选，保留原许可及归属。Shiori 作为图文和操作体验参考，Tsundoku 作为多卷和插件入口参考。正式 EPUB 解析器／渲染器仍需比较当前共享 Compose 集成和 EPUB 保真。Readium Kotlin 是 BSD-3 授权的 Android 候选，Windows 需要独立评估对应实现。

第一条正式在线旅程优先完成「轻小说书源 → 搜书或最新更新 → 详情 → 卷章 → 图文正文 → 续读」。优先拷贝，其次 LightNovel.fun，复用同一个正文能力模型。线上来源按实际格式和访问状态呈现。本地 EPUB/TXT 可作为补充入口，[J-Novel Club](https://j-novel.club/howitworks) 提供购买的无 DRM 英文 EPUB。多源兼容、追更通知、离线下载管理、跨设备同步和同作品联动可依使用反馈分别纳入后续。首批可用的进度锚点应为未来共享做好准备，已有漫画 LAN 同步是否适配轻小说需另行核对。正式方案尚待拉齐组件映射和首个内容源的可用性；当前无功能实现或双端实机验收。


## 当前实现授权

用户追加「那就全接就像我们漫画那样多个源一个视图等等反正所有功能都要对齐我们的漫画」。这轮的适配和验收入口是 [轻小说聚合合同](../design/reading-and-discovery-redesign-20261119.md#novel-aggregate-20261129)。候选表里的第一优先与暂缓内置属于先前调研，本轮按使用者更新的范围同时注册八个已研究的来源，并遵循每个来源的实际公开能力。仅提供书目、关系或替代分发入口的 API 保持其原有合同。

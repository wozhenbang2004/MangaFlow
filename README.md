# Kayo

Kayo（原名「漫流 · MangaFlow」）是一款漫画与番剧客户端。Android 和 Windows 用户可通过原有渠道覆盖升级，继续使用原来的书架、下载和阅读记录。

## 画质与性能 · 2026-11-19 源码接入

设置、阅读器和番剧播放器新增统一「画质与性能」入口。画质档位、输出倍率、补帧与预处理分别设置；普通漫画、成人漫画和番剧默认值独立。漫画支持原图先显示、临近页面与整章处理、真实同页比较；Windows 接入 MangaJaNai/IllustrationJaNai 和 VideoJaNai/RIFE 离线引擎安装及执行链，下载中心分别显示下载与增强进度，并保留原始版和增强版。衍生缓存独立校验和清理。

这不是整份 V1.0 已完成的声明。Windows 高阶实时、Android GPU 视频/RIFE、在线增强片段切换、通用设备推荐和跨设备复用仍未实现；Android 当前新增的是 CPU ONNX 图像路径。所有新模型与设备性能/视觉尚未验证，缺测指标明确显示不可用。[完整能力、未完成项及文件变更](docs/design/enhancement-v1-delivery-20261119.md) 和 [引擎/许可依据](docs/research/enhancement-engines-20261119.md) 随源码交付。

Current 2026-11-12 interface: an ordinary flat full-cover collection grid, without 3D shelves or follow/hoard/pause groups; picture/spread hearts and image collection (replacing bookmark/notes controls); a reading-edge clock outside the console and actual foreground reading statistics; task-grouped settings, full-segment selections and shared paper-color previews; compact heat/native-score bands with real remaining-source counts; a floating glass discovery/ranking header over the original scrolling content; softer ranking transitions; finger-driven pull and curved swipe removal; glass search that hides underlying history chrome during its full presence; a matching glass downloads header with summary/import/queue/filter actions over the retained lists; immediate short cold-start reveal; local image/silent-video wallpaper; user-selected comic-window icon B. Settings → 外观 → 壁纸 imports ordinary image/video files. Wallpaper Engine scene/project/mobile packages are not generic videos. Build and device behavior remain pending the main CI/user feedback path.

项目使用 Kotlin Multiplatform 和 Compose Multiplatform，共享页面与业务代码。

本次源码迁移面向 Android 手机／平板、iPhone／iPad 和 Windows 电脑。`shared` 复用现有发现、搜索、详情、阅读、书架、下载、账号、设置、玻璃和动效；`app`、`desktopApp`、`iosApp` 提供各平台正式入口。GitHub Actions 构建 APK、Windows EXE／MSI 和未签名的 Apple 设备／模拟器应用；源码迁移与原生接线不代表已经通过构建或设备验收。macOS 只用于编译 Apple 移动应用，不交付 Mac／Linux 客户端。

Android 保留 8.0 及以上支持和原有签名升级、记录与备份。Windows 安装包内含所需运行时。iOS／iPadOS 最低 14，正式安装需要开发者签名或已配置的分发渠道；在 macOS 安装 XcodeGen 后从 `iosApp` 执行 `xcodegen generate`，用 Xcode 打开生成的 `MangaFlow.xcodeproj`。本仓库不含签名私钥或苹果账号。分镜入口目前按最新产品决定关闭并隐藏，现有实现保留；可选 AI 推理引擎仍只有 Android 资产，不宣称苹果或 Windows 已有对应引擎。

[项目主页](https://github.com/wozhenbang2004/MangaFlow)

## 功能

- 漫画推荐、日／周／月／总热榜、最近更新、搜索、大图详情与连续加载的紧凑章节目录，公开阅读通过拷贝漫画匿名来源获取。
- 纵向滚动、从左至右和从右至左翻页，图片缩放，阅读底色、亮屏和页间留白设置。
- 本地书架、每章独立的阅读进度和长图位置，从历史记录直接继续阅读，目录在后台加载。
- 相邻图片预加载、短期章节缓存和临近章末的下一章准备，图片沿用已有磁盘缓存。
- 应用内账号密码登录、个人 Cookie / Token 导入，云端收藏、云端章节记录和收藏同步；登录页可截图，报错可复制。
- 章节下载、暂停与继续、失败重试、离线阅读；后台任务由 WorkManager 管理。
- 推荐、热榜、搜索、书架、历史和详情共用紧凑评分／热度徽标，保留各站原生量表、评分人数和贝叶斯评分名称；榜期热度、总热度与评分分别显示，没有可靠匹配时不编造数值。
- 详情评论融合拷贝、Bangumi、AniList、MangaUpdates、MyAnimeList（经 Tenrai）、Kitsu 与 Shikimori 的已确认作品内容；MangaDex、腾讯动漫、巴哈姆特和漫画柜补充评分，MangaBaka 辅助作品别名与跨站编号关联。保留真实头像、剧透折叠、各源分页与失败重试；评论不显示个人评分或“最新／精选”，来源筛选移到评论标签旁并带开合与选择动画。
- 每章末尾和阅读工具栏打开同一份本话评论，只接受拷贝当前章节 UUID 与可严格映射的 Dantotsu 章评，支持后者的本话回复。整部作品评论始终留在漫画详情，评论不计入漫画页数。
- 推荐、榜单与搜索持久缓存，按条件保留列表和滚动位置；设置中分别管理浏览、评分／评论和图片缓存。
- 应用内检查更新、更新提醒、安装包断点续传与覆盖安装。
- 点击详情中的作者名字可直接查看该作者的拷贝漫画目录，支持继续加载与失败重试；使用来源返回的作者索引，旧记录可从当前作品资料补齐。

第三方来源的错误、限流和条目未匹配保留真实状态；评论正文不再展示逐站提示，手动匹配与重试可从筛选里的“来源设置”按需展开。不使用示例漫画或虚构评论填充。

## Galgame

Android 和 Windows 支持大画幅发现、跨站搜索、逐版本下载、游戏库和存档。默认发现使用鲲 Galgame，书音的图书馆、GalZY、樱之歌和可配置的 TouchGal 提供更多资源站入口。作品详情可找补丁和路线攻略。游戏库支持本地目录、Windows EXE、Android 应用和 PSP 文件，并可迁移现有管理器的资料。WebDAV 存档从作品详情按需上传、选择版本和恢复。[功能与来源对照](docs/design/galgame-parity-20261129.md)

横屏详情将原画与资料放在同一个页面。版本、图集、角色与配音、制作人员、关联作品、评分分布、讨论和攻略可分别打开。鲲站提供原生筛选、发售日历和角色／会社等关联资料，NextMoe 提供发行目录与原量表排行榜。

作品资料来源包括 [月幕 Galgame](https://www.ymgal.games/)、[VNDB](https://vndb.org/)、[Bangumi](https://bgm.tv/)、[NextMoe](https://developer.nextmoe.dev/) 和 [2DFan](https://fan2d.top/)。月幕数据按其[非商业使用条款](https://www.ymgal.games/developer)提供。

## 推荐、热榜与讨论

发现页的推荐使用拷贝公开推荐列表，顶部可左右滑动浏览六项完整宽度的推荐并显示位置提示；每六秒轻量切换，按住、拖动、离屏或应用退到后台时暂停，读屏触摸探索时不自动切换。下方推荐、最近更新和搜索结果采用三列封面。右上角的最近阅读打开紧凑列表，点击直接回到保存的章节与页内位置；搜索平时只显示图标，点击后悬浮展开输入与结果面板，关闭后回到原列表。热榜可切换日、周、月、总榜与男频／女频，保持来源的排序。日榜表示上升最快，列表数字统一标作热度，不将它解释为该时间段的阅读人数。最近更新按来源更新时间排列。当前没有将来源推荐包装成个人化推荐。

详情页使用固定大图和随手势移动的前景信息，简介放在书名旁的玻璃面板里；从信息面板上纵向拖动也能展开或收起大图。下方保留“章节／评论”两个分区，章节网格连续加载，分组与下载操作直接放在工具栏。下载模式只切换每章的固定图标位置；底部阅读按钮显示实际章节名。

漫画详情和阅读器共用紧凑评论行，昵称、来源徽标和简短日期放在正文上方；多源评论按时间混排，向下滑动继续加载。拷贝评论中的 `count` 表示回复数，展开时读取对应作品评论的回复。一站失败不会把其他站的内容抹掉，来源处理按需放在筛选内。阅读时的时间和页码使用右下角淡字，随独立阅读底色调整，不再加底板或边框。具体设计取舍与成熟组件来源见 [DESIGN.md](DESIGN.md)。

内容扩展的具体接口与优先顺序见 [内容与功能接口研究](research/content-api-expansion-20261112.md)。MangaBaka 仅保留别名和跨站编号辅助匹配，“找漫画”及其相关浏览界面已移除；多语言正文、私人漫画库、外部追漫同步和漫画翻译仍为后续方向。实际服务与手机效果待 CI 产物和用户反馈确认。

本话讨论始终绑定当前章节 UUID。Dantotsu 另外要求确认 AniList 漫画 ID 和唯一的整数主线章号，并核对返回评论及回复的作品、章号和父评论；不以目录序号猜章号，不映射番外、小数章、合并话或上／下篇。章末浮动预览与工具栏评论共享请求和分页状态，滑到章末不会插入长评论列表。长评正文默认按可能剧透折叠，用户可以主动展开；Kitsu 的当前短评没有剧透字段，保守折叠并说明。来源没有明确剧透标记的其他普通评论不保证没有剧透。

### 评分与评论来源状态 · 2026-11-12

以下是已写入客户端的能力，不代表新增服务已经过实时请求、Android 编译或手机体验验证。本批次按当前项目规则只做源码和差异审阅，提交 main 后仅确认 CI 触发。

| 来源 | 作品评分 | 作品评论 | 当前章评论／回复 |
| --- | --- | --- | --- |
| 拷贝 | 原生热度，区分榜期与总热度 | 已有短评、回复 | 已有精确章节吐槽；不将作品回复接口用于章节吐槽 |
| Bangumi | 10 分制、评分人数 | 已有中文短评 | 不把单行本卷或条目评价映射为本话 |
| AniList | 100 分制、评分人数 | 已有长评 | 只用确认的漫画 ID 辅助映射，不混入作品长评 |
| MangaUpdates | 10 分制贝叶斯评分、评分人数 | 新增短评、完整长评、长评回复 | 无已接入的章评契约 |
| MyAnimeList，经 Tenrai | 10 分制、评分人数 | 新增长评，保留剧透标记 | 论坛主题元数据不是正文；`chapters_read` 不是章评归属 |
| Kitsu | 100 分制贝叶斯评分；人数取真实评分桶 | 新增 media reactions 短评与赞数 | 无已接入的章评契约 |
| MangaDex | 原生 10 分制，区分贝叶斯与平均分 | 本轮不读取论坛正文；讨论指针不是评论 | 无已接入的章评契约 |
| Shikimori | 不重复展示其导入的 MAL 评分 | 新增作品主题评论 | 不将作品主题评论映射为本话 |
| Dantotsu | 不制造作品评分 | 不用于作品评论流 | 新增严格匹配的整数主线章评、分页回复、真实赞／踩 |
| 腾讯动漫 | 公开页面原始分值、真实评分人数；满分尚未核实，不归一化 | 尚未接入正文 | 无已确认的精确本话契约 |
| 巴哈姆特 ACG | 原生 5 分制平均分、真实评分人数；必须为漫画条目 | 尚未接入论坛正文 | 板面／主题不能替代本话映射 |
| 漫画柜 | 10 分标度投票均分，人数来自五个真实评分桶；明确标为“投票均分” | 尚未接入正文 | 无已确认的精确本话契约 |
| MangaBaka | 仅辅助别名／跨站 ID；不额外展示聚合分数 | 不提供作品评论 | 本话仍由原章评服务核验；资料不是可读章节 |

作品匹配只接受漫画类型、明确跨站 ID 或唯一且作者不冲突的标题匹配；歧义条目保留选择与持久关联。MangaUpdates 的长 ID、MangaDex 的 UUID 都按字符串保存。详情新增来源并发最多三个；列表评分按来源独立限制并发，保留 host 请求间隔和真实 Retry-After。每站失败、未匹配和空内容保持区分。MangaUpdates 两路评论中一路失败时保留另一条路的正文，重试当前页并按真实 ID 去重。点赞、踩、回复数与“有用”各自保留上游含义。

详情页和热榜行展示全部已有评分；紧凑封面徽标最多展示两个分数，再以 `+N 评分` 提示更多。推荐、榜单、搜索、书架和历史中的可见漫画自动获取全部九家评分源的身份与分数，不读取评论页，也不要求先打开详情。已知量表直接显示 `/5`、`/10` 或 `/100`，未知满分保留原始分值。已有缓存先显示，各来源独立补齐；刷新榜单同时重试可见漫画的评分，清理评分缓存后重新启动仍可见的条目。失败仅影响当前漫画和来源，保留旧成功评分；未确认对应作品或来源没有评分时不制造数字。

MangaBaka 在详情的附加来源之前解析：优先用已确认的 AniList／MAL／Kitsu／MangaUpdates 编号反查，最多两条线索；没有记录时再比较标题和作者。相互冲突、合并、删除或多个对应条目不会自动取第一项；每个原站再次核验作品身份。列表并发评分只共享各原站已确认的身份，不直接传播 MangaBaka 映射。手工确认后恢复尚未完成的来源；清缓存或更改关联会废弃旧回执。只提供评分／资料的来源重试资料接口，不请求评论分页，也不把缺失评论标成零条。

腾讯和巴哈使用已有公开 HTML 解析证据；漫画柜使用公开源码中的检索、详情及只读评分协议。腾讯详情样本来自 2021 年，巴哈元数据选择器有历史源码依据，当前 DOM 与匿名访问均未实测。出现结构变化、限流或拒绝访问时显示失败；没有替代身份、登录态或绕过通道。腾讯满分未知时只显示原始分值；漫画柜分数按真实投票桶计算，不冒称来源的贝叶斯分或跨站综合分。

### MangaBaka 数据署名

作品关联资料由 **MangaBaka 及其贡献者**提供：`https://mangabaka.org`。MangaBaka 原创数据采用 **CC BY-NC-SA 4.0**：`https://creativecommons.org/licenses/by-nc-sa/4.0/`；数据使用条款及免责声明：`https://mangabaka.org/about/data-license`。本客户端按需选择名称、媒介、编号和关联信息，并做编号与界面格式转换；不打包、批量采集、发布数据库，也不另行展示聚合评分。作品保留关联的原始资料站。此声明不表示来源对 Kayo 的认可。

跨站编号所指向的 AniList、MyAnimeList、Kitsu、MangaUpdates 和 Shikimori 分别保留自己的归属与使用条件。MangaBaka 数据许可不替代这些站点的权利；评分和评论直接向对应原站的已实现读取通道取得。当前数据使用面向个人、非商业阅读；商业用途须另行满足来源许可。声明同时随 APK 的第三方说明保存，第三方 URI 保持纯文本。

### 仍待补齐的能力与候选

用户“全部补上全部都要”覆盖下列候选，未实现部分仍是开放事项。这里记录真实缺口，不用占位来源、虚构分数或私有接口猜测冒充接入；“未确认读取契约”也不表示断言该平台永远没有 API。

| 候选 | 当前缺口与继续条件 |
| --- | --- |
| Reddit | 当前 Data API 需要获批开发者访问与 OAuth；尚无本项目获批身份。不用匿名 `.json` 替代审批。 |
| Bangumi 新增长评／长评回复 | 已找到技术读取契约，但官方版权声明要求原创内容使用取得作者许可；本轮不扩大到新全文聚合。原有短评行为未扩展。 |
| 豆瓣 | 评分、评论及人数的数据使用有书面许可要求；还缺当前匿名评论契约及 ISBN／单卷／全系列身份区分。 |
| 巴哈姆特帖文／回复 | 评分适配已实现；ACG 作品资料、相关创作、论坛板面和独立主题需要区分，尚无可靠的评论正文分页及精确章号关联。官方小屋第三方工具答复不能泛化为全站接口禁令。 |
| 快看 | 用户协议限制未经书面许可的自动化获取；需授权、当前评论契约和精确章节映射。 |
| 腾讯动漫评论／回复 | 评分 HTML 适配已实现；保存页面的评论容器为空、正文另由脚本载入，仍缺已核实的正文分页、回复和章节归属契约。投稿人条款不套用为普通读者的评分读取禁令。 |
| B 站漫画 | 官方协议索引可见自动化获取的书面许可要求，全文本次未能读出；视频评论接口不等于漫画评论接口。 |
| WEBTOON／Naver | WEBTOON 限制未经允许的抓取；Naver 公开目录未提供可据以实现 webtoon 章评的契约，图书搜索不能替代书评。 |
| 漫画柜评论／回复 | 只读评分已实现；评分区 HTML 的 `-` 是动态占位，实际人数取投票桶。评论正文、作者、分页和回复仍缺可直接实现的读取契约。 |
| MangaDex 评论 | 已实现评分；已读官方 comments 文档只给讨论指针／数量，公开客户端的 native-comments 文档仍是提案。不能用指针、迁移消息或 WebView 功能冒充匿名正文 API。 |
| Anime-Planet | 已读个人列表 export 与非官方桌面客户端；它们不提供全站评分／评论契约。官方条款本次读取受限；保留候选，不编造授权结论。 |
| Readmoo | 官方 SDK 的已读服务是单条评论与划线评论，未给按书分页书评；历史 store_v3 材料带 localhost 和授权前提，不能猜正式域名。Readwise 导出是个人笔记，不是作品评论。 |
| aNobii | v6 公开单卷页能看到评论数量，完整评论页仍为 JS 外壳；尚缺当前评分人数的明确字段与正文分页。单卷不能直接替代全系列，旧 SDK 也不能冒称当前服务。 |

关键证据入口：MangaBaka `https://mangabaka.org/about/data-license`；Reddit `https://support.reddithelp.com/hc/en-us/articles/14945211791892-Developer-Platform-Accessing-Reddit-Data`；Bangumi `https://bgm.tv/about/copyright`；豆瓣 `https://www.douban.com/about/legal`；快看 `https://www.kuaikanmanhua.com/anim/protocol2.html`；WEBTOON `https://www.webtoons.com/en/terms`；aNobii `https://legal.anobii.com/en/terms-of-service/`。已实现来源的读取契约和出处见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

## 缓存与返回体验

推荐、最近更新、搜索和各日／周／月／总榜分别保存完整列表快照。切换回来先恢复已有内容；重启后可从磁盘恢复。单页数据到期后在原内容上方用细线提示后台刷新，失败时保留已有漫画；已经翻过多页的列表保持原快照，避免返回后突然跳到顶部或混入新旧排序。主动刷新重新获取第一页。首次没有缓存仍需要等待来源响应。

推荐／更新／搜索缓存有效期为15分钟，日／周榜30分钟，月／总榜1小时；磁盘上限8 MiB、最多24个条件，过旧快照最多保留7天。评分资料有效期6小时，最多256本、512 KiB；只对当前显示的漫画取得评分，不为徽标请求整页评论。每个来源独立保存成功结果，暂时失败不会抹掉已有数值。离屏时停止无用的元数据请求。

拷贝作品／回复／章评短期保留3分钟；各作品评价来源独立缓存首屏，单站失败不影响其他来源，清理时也清除新增来源的分页和章节身份缓存。图片与头像共用Coil内存和256 MiB磁盘缓存。**设置 → 缓存**可以分别清理推荐与热榜、评分与评论、图片与头像；书架、阅读进度、手动漫画关联和下载章节独立保存。

MangaBaka 的别名和跨站编号沿用评论资料的缓存及清理规则，应用不再提供独立的发现页面或发现请求。

## 账号与匿名阅读

从侧栏的 **账号与云端**，或书架右上角的 **云端书架** 进入登录页面，直接填写用户名和密码。账号密码登录沿用 Relay 桌面端的 Web 表单和个人资料 API 配对，账号客户端使用 HTTP/1.1；资料验证成功后才保存个人 Token 和 `WEB_API` 凭据通道。固定登录地址与后续个人接口分开，无需打开网页登录页面。旧 App／Web 登录态保留原有验证通道。

需要手动导入网页凭据时，点击 **导入 Cookie / Token**，粘贴自己的完整 Cookie、`token=…`、`Token …`、`Authorization: Token …` 或单独的 Token。手动导入及旧版已保存的网页凭据继续使用原有网页资料验证，不会在升级后被当成 App 凭据。密码与 Token 默认遮挡，只在页面内存中停留，提交后清空；用户名保留，方便纠正输入。登录页允许截图，错误支持选中文字和 **复制错误**，复制内容包含应用版本，不包含提交的密码或 Token。来源返回 210 时保留其具体提示，不把所有 210 都解释成账号受限；来源要求等待时仍遵守重试时间。登录提交和账号资料验证分别显示失败原因，不自动向其他接口重复提交密码。

当前请求对照 Relay-Desktop 固定提交 `0079af7ca2242b51f14d9c3cf1874b12c18888e8` 的 `CopyMangaProtocol.cs`、`CopyMangaService.WebLogin.cs`、`CopyMangaService.Account.cs` 及 HttpClient 构造。此前 App 账号链的 CopyManga Neo／Venera 参考仍用于旧版 App 登录态，不能据此把新 Web 凭据改走 App 通道。

**验证状态：** 用户最新反馈 Relay 桌面端可以登录，手机仍报 210。历史 App 登录排查在云端收到过相同 210，随后停止。本轮只对照源码并修正传输兼容，没有运行登录／接口测试，也没有个人账号成功回执。请求字段与 HTTP 版本一致不证明服务端、出口网络或 TLS 环境一致；手机登录结果仍待反馈。

公开搜索、详情、目录、正文、图片和下载使用独立匿名客户端。目录和正文使用拷贝的匿名 App 接口，目录按分组完整分页读取，正文按来源返回的页序排列。匿名标识在设备上随机生成并保存，不读取硬件身份，不因来源错误而更换；个人 Token 只用于固定的个人资料、收藏和云端章节记录接口。图片请求不携带 App 签名、匿名标识或个人凭据。

登录后可分页浏览云端收藏和阅读记录。在详情页变更本地收藏时会同步这次操作；同步失败保留本地结果，并在账号页提供重试。云端书架中的移除操作仅修改云端收藏。正文图片已出现在阅读视口后，才异步同步当前章节，账号接口失败不会阻塞阅读。

云端记录精确到章节，本机保存页码、滚动偏移和长图内部位置。退出账号会清空当前账号和云端列表，保留本地书架、阅读进度与已下载章节。

历史记录直接打开上次阅读的章节和位置；已下载章节优先离线读取。完整目录在后台补齐，失败时可在阅读器目录中重试。相邻页预读只准备小范围图片，临近章末才准备下一章，离开阅读器时取消无用请求。首次阅读和网络较慢时仍可能需要等待图片下载。

重新打开或刷新详情时，已有可用目录会继续显示；刷新失败保留旧目录和已下载章节，并显示具体原因。有本地阅读记录时，详情页的“继续阅读”直接进入上次章节，不以重新获取目录为前提。只有完整、归属一致的目录和正文才写入短期缓存，空响应不会覆盖成功结果。

匿名协议的端点、请求字段与页序依据 CopyManga Neo 的固定版本（`https://github.com/rchdliang/CopyManga_Neo/tree/36ec484fb6ee166456f8025917963fcf8e9e2ce8`） 和 Venera 的公开来源配置（`https://github.com/venera-app/venera-configs/blob/a04e05591f7832f7166d6660546613c114d6738a/copy_manga.js`） 核对，并通过真实匿名目录、正文和图片请求确认；未复制其客户端实现。来源明确拒绝或要求等待时保留错误，不自动轮换域名、身份或账号。

## 构建

Android 构建使用 JDK 17、Android SDK Platform 37.2（`platforms;android-37.2`）和 Build Tools 36.0.0。使用仓库自带的 Gradle Wrapper（当前 9.8.2），无需单独安装 Gradle；Android Studio 可直接打开根目录。Windows 桌面构建使用 JDK 21，见下方本机渠道。

```bash
./gradlew :app:assembleDebug
```

调试包位于 `app/build/outputs/apk/debug/app-debug.apk`。正式包由 GitHub Actions 使用固定发布密钥签名；本地调试包的签名不同，不能覆盖正式版。

开发直接提交到 `main`，由现有 CI/CD 编译、打包、签名和发布。Windows 客户端每次交付还须本机构建、更新原安装并启动给用户查看，沿用现有阅读资料和启动入口。不得编写或运行测试、lint、模拟器、UI 自动化或 API 测试。

## Windows 本机增量渠道

线上安装包和 CI/CD 继续保留。Windows 可双击仓库根目录的 **本机更新并启动.cmd**，拉取最新 main、增量构建并启动本机版。首次需要 Git、JDK21、Python、固定 Rust1.88.0 与 MSVC C++ 构建工具；Gradle Wrapper 和依赖只在首次或版本变化时下载。共享工程若提示缺少 Android SDK，配置其要求的 SDK 后重新运行。

本机渠道统一使用 `D:\Kayokoi\MangaFlowLocal`：源码、程序、SDK、Gradle/Cargo/Rust缓存和临时文件都在该目录。双击其中的 `本机更新并启动.cmd` 即可拉取、增量构建、替换并启动，无需下载完整线上安装包。独立源码有手动修改时停止更新；失败保留原入口，部署前只正常关闭本机渠道的旧窗口。首次启动将原有阅读数据复制到该目录的 `userdata`，后续本机版读写D盘；原有数据保留，请先关闭线上版。

需要只更新而暂不打开时运行 `本机更新并启动.cmd -NoLaunch`；源码不变时直接复用本机版本。此渠道是用户2026-11-14明确授权的本机构建例外，不改变 Android 签名发布及线上 CI 规则。

## 自动发布

推送到 `main` 或手动启动 **Android release** 后，流水线会：

1. 为本次运行分配 `0.1.<run_number>`，`versionCode` 为 `10000 + run_number`。
2. 编译 release APK，并使用同一份 PKCS12 密钥签名。
3. 生成签名更新清单 `latest.json` 和 `SHA256SUMS`。
4. 上传完整资产后发布 GitHub Release，供用户直接下载和应用匿名检查更新。

已发布的同一次运行重跑会保留原资产。发布前后核对源提交与 tag；旧构建不会覆盖新的 `main` 版本。

仓库 Actions Secrets 使用 `MANGAFLOW_SIGNING_KEYSTORE_B64` 与 `MANGAFLOW_SIGNING_PASSWORD`。首次建立签名身份时，可运行 `scripts/create-signing-key.py`，参数为仓库外的私密目录。密钥 alias 为 `mangaflow`；发布后需要持续保留同一密钥及密码。

客户端使用当前安装包的签名证书验证更新清单，再核对 APK 大小、SHA256、包名、版本和签名，最后由 Android 系统确认安装。自动检查周期为六小时，具体调度受系统后台策略影响。

## 代码结构

| 目录 | 职责 |
| --- | --- |
| `data/` | 匿名来源请求、漫画与章节解析、评分和评价匹配 |
| `account/` | 加密账号凭据、个人接口、收藏和云端章节同步 |
| `storage/` | 本地书架、阅读偏好、持久下载队列 |
| `reader/` | 滚动与分页阅读、图片缩放、进度记录 |
| `ui/` | 导航、发现、详情、下载与设置 |
| `update/` | 版本检查、通知、下载校验与安装 |
| `scripts/` | 签名身份创建与发布资产生成 |

Android 源码位于 `app/src/main/java/dev/mangaflow/`。图片加载使用 Coil，缩放使用 Telephoto，玻璃材质使用 Haze。

## 数据与来源

应用不提供自建用户服务或统计 SDK。个人 Token 由 Android Keystore 的 AES/GCM 密钥加密后保存在应用私有空间，密码不保存，退出时删除凭据与对应密钥。账号请求直接访问拷贝漫画的固定个人接口；书架、页内阅读进度、偏好和下载保存在设备上。漫画、评分、评价与应用更新请求直接访问各自来源。仓库不包含漫画文件、个人数据或签名私钥。

漫画和评价内容归其原作者及来源所有，保留作者、来源标记与数据中的出处地址。应用只保留项目主页这一网页入口，评论、简介和更新说明在应用内阅读。文档中的第三方出处仅作不可点击的来源记录；API、图片与更新下载地址仍用于相应功能。

package dev.mangaflow.experience

import kotlinx.serialization.json.*
import dev.mangaflow.platform.PlatformKind
import dev.mangaflow.platform.platformKind

enum class CacheEvictionOrder { UNUSED_FIRST, LEAST_RECENT, LARGEST_FIRST }
enum class ExperienceRuntimeGroup { READING, PARALLEL, CACHE, SOURCES, BACKGROUND, DISCOVERY, DEVICE }

/** User-controlled pipeline parameters. Null follows the platform/selected profile, never a hidden manual ceiling. */
data class ExperienceRuntimePreferences(
    /** Keep the stored choice separate from the concrete count consumed by the reader. */
    val nextChapterPageLimit: Int? = null,
    val predictionSeconds: Int? = null,
    val idleWindowSeconds: Int = 8,
    val prefetchRetries: Int = 2,
    val prefetchRetryBaseSeconds: Int = 2,
    val prefetchRetryMaxSeconds: Int = 8,
    val previewWidthPx: Int = 1600,
    val previewHeightPx: Int = 4096,
    val standbyPreviewWidthPx: Int = 512,
    val standbyPreviewHeightPx: Int = 1024,
    val chapterPreparationRequests: Int? = null,
    val tileDecodeRequests: Int? = null,
    val chapterPreparationTimeoutSeconds: Int = 25,
    val networkCheckTimeoutSeconds: Int = 240,
    val animeDiscoveryReadSeconds: Int = 8,
    val animeDiscoveryInlineRetryBudgetSeconds: Int = 4,
    val animeScoreReadSeconds: Int = 4,
    val rankingIdentityReadSeconds: Int = 5,
    val mangaListReadSeconds: Int = 25,
    val mangaWarmupReadSeconds: Int = 12,
    val mangaGenreReadSeconds: Int = 8,
    val mangaSearchPageReadSeconds: Int = 15,
    val mangaTitleReadSeconds: Int = 8,
    val mangaAliasReadSeconds: Int = 2,
    val mangaTagParallelism: Int = 4,
    val rankingPageReadSeconds: Int = 0,
    val rankingIdentityBatchSeconds: Int = 8,
    val doubanSearchReadSeconds: Int = 8,
    val doubanSearchBudgetSeconds: Int = 18,
    val doubanDetailReadSeconds: Int = 12,
    val doubanDetailParallelism: Int = 2,
    val galCatalogReadSeconds: Int = 15,
    val galDiscoveryParallelism: Int = 0,
    val galDiscoveryFreshMinutes: Int = 5,
    val galDiscoveryRetrySeconds: Int = 20,
    val galDiscoverySlowMillis: Int = 3500,
    val galSearchDebounceMillis: Int = 120,
    val galIdentityBudgetSeconds: Int = 25,
    val galIdentityReadSeconds: Int = 10,
    val galDetailReadSeconds: Int = 8,
    val novelFeedReadSeconds: Int = 20,
    val novelFragmentBudgetSeconds: Int = 18,
    val novelFragmentReadSeconds: Int = 9,
    val novelSlowMillis: Int = 4000,
    val novelSearchDebounceMillis: Int = 120,
    val animeDiscoveryParallelism: Int = 0,
    val mangaSearchParallelism: Int = 0,
    val novelDiscoveryParallelism: Int = 0,
    val novelFragmentParallelism: Int = 2,
    val imageConnectSeconds: Int = 20,
    val imageTotalMinutes: Int = 30,
    val materializationMiB: Int? = null,
    val maxImageMiB: Int = 96,
    val scriptDecodeMiPixels: Int = 16,
    val fallbackDecodeMiPixels: Int? = null,
    val resourceSampleSeconds: Int = 10,
    val cacheSampleSeconds: Int = 2,
    val diskReserveMiB: Int? = null,
    val diskRecoveryMiB: Int = 64,
    val catalogMiB: Int? = null,
    val catalogMemoryMiB: Int = 8,
    val catalogMemoryEntries: Int = 4,
    val memoryRecoverySeconds: Int = 60,
    val thermalRecoverySeconds: Int = 30,
    val warmRecoverySeconds: Int = 15,
    val powerRecoverySeconds: Int = 15,
    val cpuRecoverySeconds: Int = 20,
    val cpuBusyPercent: Int = 85,
    val heapBusyPercent: Int = 88,
    val lowBatteryPercent: Int = 20,
    // Legacy persisted name: now controls age-based disk expiry only. Capacity is independent.
    val automaticCleanup: Boolean = true,
    val evictionOrder: CacheEvictionOrder = CacheEvictionOrder.UNUSED_FIRST,
    val animeIndexSearchBudgetSeconds: Int = 15,
) {
    val nextChapterPages: Int get() = nextChapterPageLimit ?: DEFAULT_NEXT_CHAPTER_PAGES
    val maxImageBytes: Long get() = maxImageMiB.toLong() * EXPERIENCE_MIB
    fun checked(): ExperienceRuntimePreferences = ExperienceRuntimeField.entries.fold(this) { value, field ->
        field.withValue(value, field.value(value))
    }
}

/** One catalogue drives the advanced editor, serialization and reset behavior. Sliders are suggestions, not limits. */
enum class ExperienceRuntimeField(
    val label: String, val unit: String, val group: ExperienceRuntimeGroup,
    val minimum: Int = 1, val followsAutomatic: Boolean = false, val semanticMaximum: Int? = null,
    val help: String,
) {
    NEXT_CHAPTER("下章原图", "页", ExperienceRuntimeGroup.READING, minimum = 0, followsAutomatic = true,
        help = "可只准备下一章，选择不设上限时以该章实际页数为界。"),
    PREDICTION("预测时间", "秒", ExperienceRuntimeGroup.READING, followsAutomatic = true, help = "根据实际翻页速度预测的时间跨度。"),
    IDLE_WINDOW("静止收拢", "秒", ExperienceRuntimeGroup.READING, help = "停止翻页后收拢自动窗口的等待时间。"),
    PREFETCH_RETRIES("预读重试", "次", ExperienceRuntimeGroup.READING, minimum = 0, help = "每页真实失败后的额外尝试；排队和资源暂停不计入。"),
    RETRY_BASE("初次重试", "秒", ExperienceRuntimeGroup.READING, help = "真实失败后首次重试间隔。"),
    RETRY_MAX("重试间隔", "秒", ExperienceRuntimeGroup.READING, help = "后续预读重试的最长间隔；不改变服务端冷却。"),
    PREVIEW_WIDTH("阅读预览宽", "px", ExperienceRuntimeGroup.READING, help = "解码显示图像的目标宽度，不是预读页数；磁盘原图与放大细节保留。"),
    PREVIEW_HEIGHT("阅读预览高", "px", ExperienceRuntimeGroup.READING, help = "解码显示图像的目标高度，不是预读页数；磁盘原图与放大细节保留。"),
    STANDBY_WIDTH("备源预览宽", "px", ExperienceRuntimeGroup.SOURCES, help = "备源内存预览的目标宽度。"),
    STANDBY_HEIGHT("备源预览高", "px", ExperienceRuntimeGroup.SOURCES, help = "备源内存预览的目标高度。"),
    CHAPTER_PREPARATION("目录准备", "个", ExperienceRuntimeGroup.PARALLEL, followsAutomatic = true, help = "同时解析下载目录的实际许可数；自动为2。"),
    TILE_DECODES("分块解码", "个", ExperienceRuntimeGroup.PARALLEL, followsAutomatic = true, help = "Windows/iOS区域图片的解码许可；Android由原生图片引擎管理。"),
    CHAPTER_TIMEOUT("目录等待", "秒", ExperienceRuntimeGroup.BACKGROUND, help = "下载目录准备请求的时间预算。"),
    CHECK_TIMEOUT("检查时限", "秒", ExperienceRuntimeGroup.BACKGROUND, help = "一轮线路检查的整体时间预算。"),
    ANIME_DISCOVERY_READ("番剧发现等待", "秒", ExperienceRuntimeGroup.DISCOVERY, help = "单次公开番剧目录或日历的读取等待；失败保留已有结果。"),
    ANIME_INDEX_SEARCH_BUDGET("番剧主目录搜索总等待", "秒", ExperienceRuntimeGroup.DISCOVERY, help = "Bangumi 主目录每页搜索的整体等待；不改变来源命中与分页，失败保留已有结果。"),
    ANIME_DISCOVERY_RETRY("番剧发现重试等待", "秒", ExperienceRuntimeGroup.DISCOVERY, minimum = 0, help = "发现页自动重试允许的等待时长；0不在当前请求内等待重试，不会绕过服务端冷却。"),
    ANIME_SCORE_READ("番剧评分等待", "秒", ExperienceRuntimeGroup.DISCOVERY, help = "补充 AniList 作品身份及评分的等待时长。"),
    ANIME_DISCOVERY_PARALLEL("番剧发现来源并发", "个", ExperienceRuntimeGroup.DISCOVERY, minimum = 0, help = "同一发现仓库同时读取的实际目录请求数。0 保留原有并行策略。"),
    MANGA_LIST_READ("漫画发现与分类等待", "秒", ExperienceRuntimeGroup.DISCOVERY, help = "漫画发现、列表和拷贝分类的整体请求预算，失败保留上次可用数据。"),
    MANGA_WARMUP_READ("漫画下一页预热", "秒", ExperienceRuntimeGroup.DISCOVERY, help = "发现页下一页预读预算，不占用前台请求优先权。"),
    MANGA_GENRE_READ("漫画类型目录等待", "秒", ExperienceRuntimeGroup.DISCOVERY, help = "单来源类型目录的等待预算。"),
    MANGA_SEARCH_PAGE("漫画单来源搜索页", "秒", ExperienceRuntimeGroup.DISCOVERY, help = "单个来源每页搜索预算，不改变其分页和命中规则。"),
    MANGA_SEARCH_PARALLEL("漫画来源读取并发", "个", ExperienceRuntimeGroup.DISCOVERY, minimum = 0, help = "同一检索或类型目录的并发来源数；0 全部独立进行，所有来源仍会完成自己的请求。"),
    MANGA_TITLE_READ("漫画标题查询等待", "秒", ExperienceRuntimeGroup.DISCOVERY, help = "首个标题拼写的请求等待。"),
    MANGA_ALIAS_READ("漫画别名查询等待", "秒", ExperienceRuntimeGroup.DISCOVERY, help = "后续别名拼写的请求等待。"),
    MANGA_TAG_PARALLEL("漫画标签补全并发", "个", ExperienceRuntimeGroup.DISCOVERY, help = "拷贝多标签交集的详情请求并发，保留现有来源限流。"),
    RANKING_PAGE_READ("漫画榜单读取等待", "秒", ExperienceRuntimeGroup.DISCOVERY, minimum = 0, help = "每页榜单的可选整体等待。0 使用原有网络层时限，不另加截止。"),
    RANKING_IDENTITY_READ("漫画榜单关联等待", "秒", ExperienceRuntimeGroup.DISCOVERY, help = "榜单作品单个外部身份补充的等待时长，不影响榜单本身的读取。"),
    RANKING_BATCH_READ("漫画榜单身份总等待", "秒", ExperienceRuntimeGroup.DISCOVERY, help = "进入榜单作品详情时，补充身份资料的整体等待。"),
    DOUBAN_SEARCH_READ("豆瓣搜索页等待", "秒", ExperienceRuntimeGroup.DISCOVERY, help = "豆瓣番剧搜索初始列表等待。"),
    DOUBAN_SEARCH_BUDGET("豆瓣校验总等待", "秒", ExperienceRuntimeGroup.DISCOVERY, help = "含首列表和详情分类核验的整体预算；统一搜索另保留6秒收尾，外层最低24秒。"),
    DOUBAN_DETAIL_READ("豆瓣资料读取等待", "秒", ExperienceRuntimeGroup.DISCOVERY, help = "豆瓣番剧详情与目录的单次请求等待。"),
    DOUBAN_DETAIL_PARALLEL("豆瓣详情核验并发", "个", ExperienceRuntimeGroup.DISCOVERY, help = "同时核验番剧类别的实际请求数。"),
    GAL_CATALOG_READ("游戏来源读取等待", "秒", ExperienceRuntimeGroup.DISCOVERY, help = "默认15秒保留各来源原12–15秒时限；修改后按指定值读取，包括公开攻略和补丁资料查询。发现搜索排队外层至少18秒，保留3秒余量。"),
    GAL_DISCOVERY_PARALLEL("游戏发现来源并发", "个", ExperienceRuntimeGroup.DISCOVERY, minimum = 0, help = "同时加载的 Galgame 发现来源数。0 使用全部启用来源。"),
    GAL_DISCOVERY_FRESH("游戏发现新鲜期", "分钟", ExperienceRuntimeGroup.DISCOVERY, minimum = 0, help = "公开发现结果的复用时长；0 下次打开重新读取，不清空当前画面。"),
    GAL_DISCOVERY_RETRY("游戏发现失败重查", "秒", ExperienceRuntimeGroup.DISCOVERY, minimum = 0, help = "失败结果再次打开时的最短复用等待，不绕过来源冷却或授权拒绝。"),
    GAL_DISCOVERY_SLOW("游戏慢加载提示", "毫秒", ExperienceRuntimeGroup.DISCOVERY, help = "实际来源开始读取后显示慢加载状态的时间，不包含用户设置的排队时间。"),
    GAL_SEARCH_DEBOUNCE("游戏搜索防抖", "毫秒", ExperienceRuntimeGroup.DISCOVERY, minimum = 0, help = "新的在线关键词提交后等待时长；0 无额外延时。"),
    GAL_IDENTITY_BUDGET("游戏版本核验总等待", "秒", ExperienceRuntimeGroup.DISCOVERY, help = "单来源相关版本比对的整体请求预算。"),
    GAL_IDENTITY_READ("游戏作品编号等待", "秒", ExperienceRuntimeGroup.DISCOVERY, help = "作品编号精确核验的单次等待。"),
    GAL_DETAIL_READ("游戏版本补充等待", "秒", ExperienceRuntimeGroup.DISCOVERY, help = "相关版本补充详情的单次等待。"),
    NOVEL_FEED_READ("小说发现与搜索等待", "秒", ExperienceRuntimeGroup.DISCOVERY, help = "各轻小说来源每页目录或搜索的等待。"),
    NOVEL_DISCOVERY_PARALLEL("小说发现来源并发", "个", ExperienceRuntimeGroup.DISCOVERY, minimum = 0, help = "在线小说目录与搜索的单次来源请求并发；0 保留原有并行策略。"),
    NOVEL_FRAGMENT_BUDGET("小说补充检索总等待", "秒", ExperienceRuntimeGroup.DISCOVERY, help = "首次无结果后别名片段检索的整体预算。"),
    NOVEL_FRAGMENT_READ("小说补充检索等待", "秒", ExperienceRuntimeGroup.DISCOVERY, help = "单个片段检索的等待预算，保留来源实际冷却。"),
    NOVEL_FRAGMENT_PARALLEL("小说补充检索并发", "个", ExperienceRuntimeGroup.DISCOVERY, help = "首次无结果后补充标题检索的实际并发数；不覆盖原来源冷却。"),
    NOVEL_SLOW("小说慢加载提示", "毫秒", ExperienceRuntimeGroup.DISCOVERY, help = "线上小说搜索开始后提示慢请求的时间。"),
    NOVEL_SEARCH_DEBOUNCE("小说搜索防抖", "毫秒", ExperienceRuntimeGroup.DISCOVERY, minimum = 0, help = "确认关键词后等待时间；0 无额外延时。"),
    IMAGE_CONNECT("图片连接", "秒", ExperienceRuntimeGroup.BACKGROUND, help = "图片建立连接的等待；平台不支持独立连接计时的端使用请求时限。"),
    IMAGE_TOTAL("单图总时限", "分钟", ExperienceRuntimeGroup.BACKGROUND, help = "单次图片传输的整体时限；无新数据等待单独在多源恢复中配置。"),
    MATERIALIZATION("图片处理内存", "MiB", ExperienceRuntimeGroup.CACHE, followsAutomatic = true, help = "图片处理工作预算，含脚本压缩缓冲、原生JM还原及增强分块缓冲，与单图压缩大小和磁盘窗口分开。增强在此额度内选择兼容分块；原生模型内部内存另受设备保护，额度不是实测RSS。"),
    MAX_IMAGE("单图压缩", "MiB", ExperienceRuntimeGroup.CACHE, help = "脚本和原生读取单图压缩数据/处理结果的允许大小；平台数组和可用内存仍有实际限制。"),
    SCRIPT_PIXELS("还原解码", "Mpx", ExperienceRuntimeGroup.CACHE, help = "脚本及原生JM图片还原前的整图像素预算；每Mpx为1048576像素。"),
    FALLBACK_PIXELS("整图解码", "Mpx", ExperienceRuntimeGroup.CACHE, followsAutomatic = true, help = "缺少原生区域解码时的像素预算；自动Windows16、iOS8，每Mpx为1048576像素。"),
    RESOURCE_SAMPLE("设备采样", "秒", ExperienceRuntimeGroup.DEVICE, help = "应用或实际后台工作运行期间读取设备信息的间隔。"),
    CACHE_SAMPLE("缓存采样", "秒", ExperienceRuntimeGroup.DEVICE, help = "缓存用量与阅读准备状态检查的间隔；同一采样任务合并重复请求。"),
    DISK_RESERVE("磁盘留空", "MiB", ExperienceRuntimeGroup.CACHE, minimum = 0, followsAutomatic = true, help = "自动空间保护的留空量；显式0只受真实写入结果约束。"),
    DISK_RECOVERY("恢复余量", "MiB", ExperienceRuntimeGroup.CACHE, minimum = 0, help = "暂停磁盘写入后额外恢复余量，避免反复启停。"),
    CATALOG("目录磁盘", "MiB", ExperienceRuntimeGroup.CACHE, followsAutomatic = true, help = "可回收漫画目录的保留目标；当前阅读与离线下载依赖始终受保护。"),
    CATALOG_MEMORY("目录内存", "MiB", ExperienceRuntimeGroup.CACHE, help = "已解析章节目录的可复用内存预算；当前屏幕引用独立保留。"),
    CATALOG_ENTRIES("目录驻留", "项", ExperienceRuntimeGroup.CACHE, help = "可复用的已解析章节目录数。"),
    MEMORY_RECOVERY("内存恢复", "秒", ExperienceRuntimeGroup.DEVICE, minimum = 0, help = "系统内存告警消失后的自动策略恢复等待。"),
    THERMAL_RECOVERY("温度恢复", "秒", ExperienceRuntimeGroup.DEVICE, minimum = 0, help = "温度告警消失后的自动策略恢复等待。"),
    WARM_RECOVERY("轻热恢复", "秒", ExperienceRuntimeGroup.DEVICE, minimum = 0, help = "轻度温度压力消失后的自动策略恢复等待。"),
    POWER_RECOVERY("节电恢复", "秒", ExperienceRuntimeGroup.DEVICE, minimum = 0, help = "系统省电状态解除后的自动策略恢复等待。"),
    CPU_RECOVERY("负载恢复", "秒", ExperienceRuntimeGroup.DEVICE, minimum = 0, help = "处理器高负载消失后的自动策略恢复等待。"),
    CPU_BUSY("CPU繁忙", "%", ExperienceRuntimeGroup.DEVICE, semanticMaximum = 100, help = "触发自动资源调整的实际整机CPU负载阈值。"),
    HEAP_BUSY("堆压力", "%", ExperienceRuntimeGroup.DEVICE, semanticMaximum = 100, help = "触发自动资源调整的应用堆占比阈值，不是整机RAM占比。"),
    LOW_BATTERY("低电量", "%", ExperienceRuntimeGroup.DEVICE, minimum = 0, semanticMaximum = 100, help = "启用电量保护且未充电时的自动调整阈值。"),
    ;

    fun value(p: ExperienceRuntimePreferences): Int? = when (this) {
        NEXT_CHAPTER -> p.nextChapterPageLimit; PREDICTION -> p.predictionSeconds; IDLE_WINDOW -> p.idleWindowSeconds
        PREFETCH_RETRIES -> p.prefetchRetries; RETRY_BASE -> p.prefetchRetryBaseSeconds; RETRY_MAX -> p.prefetchRetryMaxSeconds
        PREVIEW_WIDTH -> p.previewWidthPx; PREVIEW_HEIGHT -> p.previewHeightPx; STANDBY_WIDTH -> p.standbyPreviewWidthPx; STANDBY_HEIGHT -> p.standbyPreviewHeightPx
        CHAPTER_PREPARATION -> p.chapterPreparationRequests; TILE_DECODES -> p.tileDecodeRequests
        CHAPTER_TIMEOUT -> p.chapterPreparationTimeoutSeconds; CHECK_TIMEOUT -> p.networkCheckTimeoutSeconds; IMAGE_CONNECT -> p.imageConnectSeconds; IMAGE_TOTAL -> p.imageTotalMinutes
        ANIME_DISCOVERY_READ -> p.animeDiscoveryReadSeconds; ANIME_DISCOVERY_RETRY -> p.animeDiscoveryInlineRetryBudgetSeconds
        ANIME_INDEX_SEARCH_BUDGET -> p.animeIndexSearchBudgetSeconds
        ANIME_SCORE_READ -> p.animeScoreReadSeconds; RANKING_IDENTITY_READ -> p.rankingIdentityReadSeconds
        MANGA_LIST_READ -> p.mangaListReadSeconds
        MANGA_WARMUP_READ -> p.mangaWarmupReadSeconds
        MANGA_GENRE_READ -> p.mangaGenreReadSeconds
        MANGA_SEARCH_PAGE -> p.mangaSearchPageReadSeconds
        MANGA_TITLE_READ -> p.mangaTitleReadSeconds
        MANGA_ALIAS_READ -> p.mangaAliasReadSeconds
        MANGA_TAG_PARALLEL -> p.mangaTagParallelism
        RANKING_PAGE_READ -> p.rankingPageReadSeconds
        RANKING_BATCH_READ -> p.rankingIdentityBatchSeconds
        DOUBAN_SEARCH_READ -> p.doubanSearchReadSeconds
        DOUBAN_SEARCH_BUDGET -> p.doubanSearchBudgetSeconds
        DOUBAN_DETAIL_READ -> p.doubanDetailReadSeconds
        DOUBAN_DETAIL_PARALLEL -> p.doubanDetailParallelism
        GAL_CATALOG_READ -> p.galCatalogReadSeconds
        GAL_DISCOVERY_PARALLEL -> p.galDiscoveryParallelism
        GAL_DISCOVERY_FRESH -> p.galDiscoveryFreshMinutes
        GAL_DISCOVERY_RETRY -> p.galDiscoveryRetrySeconds
        GAL_DISCOVERY_SLOW -> p.galDiscoverySlowMillis
        GAL_SEARCH_DEBOUNCE -> p.galSearchDebounceMillis
        GAL_IDENTITY_BUDGET -> p.galIdentityBudgetSeconds
        GAL_IDENTITY_READ -> p.galIdentityReadSeconds
        GAL_DETAIL_READ -> p.galDetailReadSeconds
        NOVEL_FEED_READ -> p.novelFeedReadSeconds
        NOVEL_FRAGMENT_BUDGET -> p.novelFragmentBudgetSeconds
        NOVEL_FRAGMENT_READ -> p.novelFragmentReadSeconds
        NOVEL_SLOW -> p.novelSlowMillis
        NOVEL_SEARCH_DEBOUNCE -> p.novelSearchDebounceMillis
        ANIME_DISCOVERY_PARALLEL -> p.animeDiscoveryParallelism
        MANGA_SEARCH_PARALLEL -> p.mangaSearchParallelism
        NOVEL_DISCOVERY_PARALLEL -> p.novelDiscoveryParallelism
        NOVEL_FRAGMENT_PARALLEL -> p.novelFragmentParallelism
        MATERIALIZATION -> p.materializationMiB; MAX_IMAGE -> p.maxImageMiB; SCRIPT_PIXELS -> p.scriptDecodeMiPixels; FALLBACK_PIXELS -> p.fallbackDecodeMiPixels
        RESOURCE_SAMPLE -> p.resourceSampleSeconds; CACHE_SAMPLE -> p.cacheSampleSeconds; DISK_RESERVE -> p.diskReserveMiB
        DISK_RECOVERY -> p.diskRecoveryMiB; CATALOG -> p.catalogMiB; CATALOG_MEMORY -> p.catalogMemoryMiB; CATALOG_ENTRIES -> p.catalogMemoryEntries; MEMORY_RECOVERY -> p.memoryRecoverySeconds
        THERMAL_RECOVERY -> p.thermalRecoverySeconds; WARM_RECOVERY -> p.warmRecoverySeconds; POWER_RECOVERY -> p.powerRecoverySeconds; CPU_RECOVERY -> p.cpuRecoverySeconds
        CPU_BUSY -> p.cpuBusyPercent; HEAP_BUSY -> p.heapBusyPercent; LOW_BATTERY -> p.lowBatteryPercent
    }

    fun withValue(p: ExperienceRuntimePreferences, requested: Int?): ExperienceRuntimePreferences {
        val n = (requested ?: if (followsAutomatic) null else value(ExperienceRuntimePreferences()))
            ?.coerceAtLeast(minimum)?.let { if (semanticMaximum == null) it else it.coerceAtMost(semanticMaximum) }
        return when (this) {
            NEXT_CHAPTER -> p.copy(nextChapterPageLimit = n); PREDICTION -> p.copy(predictionSeconds = n); IDLE_WINDOW -> p.copy(idleWindowSeconds = n!!)
            PREFETCH_RETRIES -> p.copy(prefetchRetries = n!!); RETRY_BASE -> p.copy(prefetchRetryBaseSeconds = n!!); RETRY_MAX -> p.copy(prefetchRetryMaxSeconds = n!!)
            PREVIEW_WIDTH -> p.copy(previewWidthPx = n!!); PREVIEW_HEIGHT -> p.copy(previewHeightPx = n!!); STANDBY_WIDTH -> p.copy(standbyPreviewWidthPx = n!!); STANDBY_HEIGHT -> p.copy(standbyPreviewHeightPx = n!!)
            CHAPTER_PREPARATION -> p.copy(chapterPreparationRequests = n); TILE_DECODES -> p.copy(tileDecodeRequests = n)
            CHAPTER_TIMEOUT -> p.copy(chapterPreparationTimeoutSeconds = n!!); CHECK_TIMEOUT -> p.copy(networkCheckTimeoutSeconds = n!!); IMAGE_CONNECT -> p.copy(imageConnectSeconds = n!!); IMAGE_TOTAL -> p.copy(imageTotalMinutes = n!!)
            ANIME_DISCOVERY_READ -> p.copy(animeDiscoveryReadSeconds = n!!); ANIME_DISCOVERY_RETRY -> p.copy(animeDiscoveryInlineRetryBudgetSeconds = n!!)
            ANIME_INDEX_SEARCH_BUDGET -> p.copy(animeIndexSearchBudgetSeconds = n!!)
            ANIME_SCORE_READ -> p.copy(animeScoreReadSeconds = n!!); RANKING_IDENTITY_READ -> p.copy(rankingIdentityReadSeconds = n!!)
            MANGA_LIST_READ -> p.copy(mangaListReadSeconds = n!!)
            MANGA_WARMUP_READ -> p.copy(mangaWarmupReadSeconds = n!!)
            MANGA_GENRE_READ -> p.copy(mangaGenreReadSeconds = n!!)
            MANGA_SEARCH_PAGE -> p.copy(mangaSearchPageReadSeconds = n!!)
            MANGA_TITLE_READ -> p.copy(mangaTitleReadSeconds = n!!)
            MANGA_ALIAS_READ -> p.copy(mangaAliasReadSeconds = n!!)
            MANGA_TAG_PARALLEL -> p.copy(mangaTagParallelism = n!!)
            RANKING_PAGE_READ -> p.copy(rankingPageReadSeconds = n!!)
            RANKING_BATCH_READ -> p.copy(rankingIdentityBatchSeconds = n!!)
            DOUBAN_SEARCH_READ -> p.copy(doubanSearchReadSeconds = n!!)
            DOUBAN_SEARCH_BUDGET -> p.copy(doubanSearchBudgetSeconds = n!!)
            DOUBAN_DETAIL_READ -> p.copy(doubanDetailReadSeconds = n!!)
            DOUBAN_DETAIL_PARALLEL -> p.copy(doubanDetailParallelism = n!!)
            GAL_CATALOG_READ -> p.copy(galCatalogReadSeconds = n!!)
            GAL_DISCOVERY_PARALLEL -> p.copy(galDiscoveryParallelism = n!!)
            GAL_DISCOVERY_FRESH -> p.copy(galDiscoveryFreshMinutes = n!!)
            GAL_DISCOVERY_RETRY -> p.copy(galDiscoveryRetrySeconds = n!!)
            GAL_DISCOVERY_SLOW -> p.copy(galDiscoverySlowMillis = n!!)
            GAL_SEARCH_DEBOUNCE -> p.copy(galSearchDebounceMillis = n!!)
            GAL_IDENTITY_BUDGET -> p.copy(galIdentityBudgetSeconds = n!!)
            GAL_IDENTITY_READ -> p.copy(galIdentityReadSeconds = n!!)
            GAL_DETAIL_READ -> p.copy(galDetailReadSeconds = n!!)
            NOVEL_FEED_READ -> p.copy(novelFeedReadSeconds = n!!)
            NOVEL_FRAGMENT_BUDGET -> p.copy(novelFragmentBudgetSeconds = n!!)
            NOVEL_FRAGMENT_READ -> p.copy(novelFragmentReadSeconds = n!!)
            NOVEL_SLOW -> p.copy(novelSlowMillis = n!!)
            NOVEL_SEARCH_DEBOUNCE -> p.copy(novelSearchDebounceMillis = n!!)
            ANIME_DISCOVERY_PARALLEL -> p.copy(animeDiscoveryParallelism = n!!)
            MANGA_SEARCH_PARALLEL -> p.copy(mangaSearchParallelism = n!!)
            NOVEL_DISCOVERY_PARALLEL -> p.copy(novelDiscoveryParallelism = n!!)
            NOVEL_FRAGMENT_PARALLEL -> p.copy(novelFragmentParallelism = n!!)
            MATERIALIZATION -> p.copy(materializationMiB = n); MAX_IMAGE -> p.copy(maxImageMiB = n!!); SCRIPT_PIXELS -> p.copy(scriptDecodeMiPixels = n!!); FALLBACK_PIXELS -> p.copy(fallbackDecodeMiPixels = n)
            RESOURCE_SAMPLE -> p.copy(resourceSampleSeconds = n!!); CACHE_SAMPLE -> p.copy(cacheSampleSeconds = n!!); DISK_RESERVE -> p.copy(diskReserveMiB = n)
            DISK_RECOVERY -> p.copy(diskRecoveryMiB = n!!); CATALOG -> p.copy(catalogMiB = n); CATALOG_MEMORY -> p.copy(catalogMemoryMiB = n!!); CATALOG_ENTRIES -> p.copy(catalogMemoryEntries = n!!); MEMORY_RECOVERY -> p.copy(memoryRecoverySeconds = n!!)
            THERMAL_RECOVERY -> p.copy(thermalRecoverySeconds = n!!); WARM_RECOVERY -> p.copy(warmRecoverySeconds = n!!); POWER_RECOVERY -> p.copy(powerRecoverySeconds = n!!); CPU_RECOVERY -> p.copy(cpuRecoverySeconds = n!!)
            CPU_BUSY -> p.copy(cpuBusyPercent = n!!); HEAP_BUSY -> p.copy(heapBusyPercent = n!!); LOW_BATTERY -> p.copy(lowBatteryPercent = n!!)
        }
    }

    fun effectiveValue(budget: ExperienceBudget, usage: ExperienceUsage): Int? {
        val p = budget.runtime
        val desktop = platformKind == PlatformKind.DESKTOP
        if (this == TILE_DECODES && platformKind == PlatformKind.ANDROID) return null
        if (this == IMAGE_CONNECT) return (effectiveImageTransportTimeoutMillis(p.imageConnectSeconds.toLong() * 1_000L) / 1_000L).toInt()
        if (this == IMAGE_TOTAL) return (effectiveImageTransportTimeoutMillis(p.imageTotalMinutes.toLong() * 60_000L) / 60_000L).toInt()
        return value(p) ?: when (this) {
            NEXT_CHAPTER -> p.nextChapterPages
            PREDICTION -> when (budget.mode) { ExperienceMode.ECO -> 2; ExperienceMode.AUTO -> 5; ExperienceMode.PERFORMANCE -> 8 }
            CHAPTER_PREPARATION -> 2
            TILE_DECODES -> if (desktop) 2 else 1
            MATERIALIZATION -> (budget.materializationBytes / EXPERIENCE_MIB).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            FALLBACK_PIXELS -> if (desktop) 16 else if (platformKind == PlatformKind.IOS) 8 else null
            DISK_RESERVE -> (budget.diskReserveBytes / EXPERIENCE_MIB).toInt()
            CATALOG -> (minOf(budget.diskCacheBytes / 16L, 32L * EXPERIENCE_MIB) / EXPERIENCE_MIB).toInt()
            else -> null
        }
    }
}

internal fun ExperienceRuntimePreferences.toJson(): JsonObject = buildJsonObject {
    ExperienceRuntimeField.entries.forEach { field -> field.value(this@toJson)?.let { put(field.name, it) } }
    put("automaticCleanup", automaticCleanup); put("evictionOrder", evictionOrder.name)
}

internal fun runtimePreferencesFromJson(value: JsonObject?): ExperienceRuntimePreferences {
    if (value == null) return ExperienceRuntimePreferences()
    val numbers = ExperienceRuntimeField.entries.fold(ExperienceRuntimePreferences()) { current, field ->
        val parsed = value[field.name]?.jsonPrimitive?.intOrNull
        if (parsed == null) current else field.withValue(current, parsed)
    }
    return numbers.copy(
        automaticCleanup = value["automaticCleanup"]?.jsonPrimitive?.booleanOrNull ?: true,
        evictionOrder = CacheEvictionOrder.entries.firstOrNull { it.name == value["evictionOrder"]?.jsonPrimitive?.contentOrNull }
            ?: CacheEvictionOrder.UNUSED_FIRST,
    )
}

/**
 * OkHttp's Android/JVM builders store each timeout as Int milliseconds. This is an SDK
 * representation limit, not a limit on the user's saved preference. Darwin keeps Long values.
 */
val imageTransportTimeoutLimitMillis: Long?
    get() = when (platformKind) {
        PlatformKind.ANDROID, PlatformKind.DESKTOP -> Int.MAX_VALUE.toLong()
        PlatformKind.IOS -> null
    }

/** Exposed to the editor so a requested value and the actual platform deadline stay distinct. */
fun effectiveImageTransportTimeoutMillis(requestedMillis: Long): Long =
    imageTransportTimeoutLimitMillis?.let { requestedMillis.coerceAtMost(it) } ?: requestedMillis

/** A request freezes its transport deadlines; applying settings affects subsequently admitted work. */
internal data class ExperienceImageTimeouts(val connectMillis: Long = 20_000L,
    val idleMillis: Long = 45_000L, val totalMillis: Long = 30L * 60_000L)

internal fun ExperienceImageTimeouts.forCurrentPlatform() = copy(
    connectMillis = effectiveImageTransportTimeoutMillis(connectMillis),
    idleMillis = effectiveImageTransportTimeoutMillis(idleMillis),
    totalMillis = effectiveImageTransportTimeoutMillis(totalMillis),
)

internal fun ExperienceBudget.imageTimeouts() = ExperienceImageTimeouts(
    runtime.imageConnectSeconds.toLong() * 1_000L,
    recovery.imageTimeoutSeconds.toLong() * 1_000L,
    runtime.imageTotalMinutes.toLong() * 60_000L,
).forCurrentPlatform()

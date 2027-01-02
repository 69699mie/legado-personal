package io.legado.app.ui.main.video

import android.app.AlertDialog
import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.legado.app.data.dao.VideoScrapedDao
import io.legado.app.data.entities.VideoScrapedEntity
import io.legado.app.data.repository.VideoSettingsRepository
import io.legado.app.ui.main.video.offline.DownloadSource
import io.legado.app.ui.main.video.offline.OfflineEpisode
import io.legado.app.ui.main.video.offline.VideoOffline
import io.legado.app.help.video.introoutro.EpisodeIntroOutro
import io.legado.app.help.video.introoutro.EpisodeIntroOutroStore
import io.legado.app.help.video.LibrarySyncPolicy
import io.legado.app.help.video.EpisodeTitleRefreshPolicy
import io.legado.app.help.video.SeasonEpisodeAligner
import io.legado.app.help.video.SeasonMappingPlanner
import io.legado.app.help.video.DiskEpisode
import io.legado.app.help.video.TmdbSeasonInfo
import io.legado.app.help.video.EpisodeTitlePlaceholder
import io.legado.app.help.video.ExpectedType
import io.legado.app.help.video.TmdbCandidate
import io.legado.app.help.video.TmdbMatchScorer
import io.legado.app.help.video.VideoSeasonTitle
import io.legado.app.help.watchparty.WatchPartySession
import io.legado.app.utils.ParsedVideoName
import io.legado.app.utils.VideoFileNameParser
import splitties.init.appCtx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.text.Collator
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

@Immutable
data class QuarkFile(
    val fid: String,
    val name: String,
    val isFolder: Boolean,
    val category: String = "未分类",
    val folderPath: List<String> = emptyList(),
    val parsedInfo: ParsedVideoName? = null,
    val size: Long = 0L
)


@Immutable
data class SeasonDetail(
    val posterUrl: String? = null,
    val overview: String? = null
)

@Immutable
data class MediaSeries(
    val id: String,
    val title: String,
    val originalParsedTitle: String,
    val year: Int?,
    val category: String,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val overview: String? = null,
    val rating: String? = null,
    val videos: List<QuarkFile> = emptyList(),
    val seasonDetails: Map<Int, SeasonDetail> = emptyMap(),
    val episodeTitles: Map<Int, String> = emptyMap(),
    val episodeStills: Map<Int, String> = emptyMap(),
    val seasonEpisodeTitles: Map<String, String> = emptyMap(),
    val seasonEpisodeStills: Map<String, String> = emptyMap(),
    val groupName: String? = null,
    val isManuallyEdited: Boolean = false
)

@Immutable
data class TmdbSearchResult(
    val id: Int,
    val title: String,
    val year: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val overview: String,
    val rating: String?,
    val mediaType: String = "tv",
    val genreIds: List<Int> = emptyList(),
    val seasons: List<Int> = emptyList()
)

@Immutable
data class ScrapeCacheItem(
    val title: String,
    val category: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val overview: String?,
    val rating: String?,
    val seasonDetails: Map<Int, SeasonDetail> = emptyMap(),
    val episodeTitles: Map<Int, String> = emptyMap(),
    val episodeStills: Map<Int, String> = emptyMap(),
    val seasonEpisodeTitles: Map<String, String> = emptyMap(),
    val seasonEpisodeStills: Map<String, String> = emptyMap(),
    val groupName: String? = null,
    val isManuallyEdited: Boolean = false,
    val fileListSignature: String = "",
    val cachedVideos: List<QuarkFile> = emptyList(),
    // ===== 新增字段（全部有默认值，旧数据反序列化时为默认值，完全兼容）=====
    /** 剧目录相对路径，作为稳定身份主键；旧条目为空，靠 cachedVideos 反推迁移 */
    val seriesPath: String = "",
    /** 手动季号：fid -> 季。fid 变了也能靠文件名兜底 */
    val seasonOverrideByFid: Map<String, Int> = emptyMap(),
    /** 手动季号：规范化文件名 -> 季 */
    val seasonOverrideByName: Map<String, Int> = emptyMap(),
    /** 上次真正请求 TMDB 刮削的时间；0 表示旧缓存，没记录过 */
    val scrapedAt: Long = 0L,
    /**
     * 上次「补集标题」请求的时间；0 表示从没补过（旧缓存升级上来都是 0，会立即补一轮）。
     * 必须与 scrapedAt 分开：新集上线那次扫描会刷新 scrapedAt，
     * 若拿它当补标题的节流基准，就会把补标题整体推后 8–64 小时。
     */
    val titleAttemptAt: Long = 0L,
    /** "盘上有这一集但 TMDB 没标题"的重试次数，补上后清零，防止对永远没标题的集反复请求 */
    val gapAttempts: Int = 0,
    /** 上次命中/确认的 TMDB id；0 表示没记录（补标题时先搜一次再回填，之后不再重复搜） */
    val tmdbId: Int = 0,
    /**
     * 剧级季号：手动「改海报 → 选第几季」时写入，0 表示没指定过。
     * 逐条季号（fid/文件名）只认当时那批文件，盘上新增的第 219 集对不上就会回落成第 1 季、
     * 去第一季要第 219 集永远要不到。这里存一份剧级季号，给所有没有逐条记录的文件兜底。
     */
    val forcedSeason: Int = 0,
    /**
     * 本轮网盘扫描已读到、但 TMDB 尚未成功落库的文件列表。
     * 与 cachedVideos 分开：cachedVideos 仍是上一次成功刮削的集合，保证失败重试和
     * 增删判定不被“预落盘列表”提前当成已完成；这里只做扫描结果持久化/恢复依据。
     */
    val pendingVideos: List<QuarkFile> = emptyList(),
    val pendingSignature: String = "",
    val pendingReason: String = "",
    val pendingAt: Long = 0L,
    /** 最近一次 TMDB 刮削尝试对应的文件指纹；同一批文件失败后短退避，避免每次回前台都全量请求。 */
    val metadataAttemptSignature: String = "",
    val metadataAttemptAt: Long = 0L,
    val metadataAttemptSucceeded: Boolean = false
)

/** 刮削任务：全量 or 只补新增集 */
private data class ScrapeTask(
    val series: MediaSeries,
    val full: Boolean,
    val newEpisodeKeys: Set<String> = emptySet(),
    /** 本次是"补缺口"重试（不是新增集），用来给 gapAttempts 计数，避免无限重试 */
    val gapRetry: Boolean = false
)

class VideoScraperViewModel(
    private val videoSettingsRepository: VideoSettingsRepository,
    private val videoScrapedDao: VideoScrapedDao
) : ViewModel() {

    companion object {
        /** 缺口重试间隔：盘上已有这一集、TMDB 当时还没标题，12 小时后再试一次 */
        private const val GAP_RETRY_INTERVAL_MS = 12L * 60 * 60 * 1000
        /** 缺口重试到这一次数后转低频（24h 一次），不再永久放弃：新集标题 TMDB 常要过几天才补 */
        private const val GAP_MAX_ATTEMPTS = 6

        /**
         * 扫描单飞门闩放在进程级：影视库页可能在多个宿主里各持一个 ViewModel 实例，
         * 实例级门闩挡不住两个实例同时扫描（实测会并发两轮、把缺席计数写乱）。
         */
        private val libraryScanRunning = java.util.concurrent.atomic.AtomicBoolean(false)

        /** 最近一次扫描尝试结束时间（成功或失败都更新），用于避免异常时高频打网盘接口。 */
        @Volatile
        private var lastLibraryScanAttemptAt = 0L

        /** 最近一次网盘目录扫描成功时间；失败/Cookie 异常不会推进它。 */
        @Volatile
        private var lastLibraryScanSuccessAt = 0L

        /** 最近一次扫描失败时间；失败后使用较短退避，而不是套用成功后的 30 秒限频。 */
        @Volatile
        private var lastLibraryScanFailureAt = 0L

        private const val FOREGROUND_SCAN_SUCCESS_INTERVAL_MS = 30_000L
        private const val FOREGROUND_SCAN_FAILURE_RETRY_INTERVAL_MS = 15_000L
        private const val MANUAL_SCAN_SUCCESS_INTERVAL_MS = 30_000L
        private const val METADATA_FAILURE_RETRY_INTERVAL_MS = 5 * 60_000L
        private const val MODE_METADATA_BACKOFF = 3

        /** 后台补集标题的单飞门闩：进程内只跑一轮，避免多宿主各起一份 */
        private val titleRefreshRunning = java.util.concurrent.atomic.AtomicBoolean(false)
        /** 本轮扫描开始时间：补标题用来避开"扫描正在重刮的那几部"，防止互相覆盖 */
        @Volatile
        private var currentScanStartedAt = 0L
        /** 补标题并发数：启动页期间 2 路够用，进入主页后由系统调度自然提速 */
        private const val TITLE_REFRESH_CONCURRENCY = 2
        /** 单轮时长封顶，超了就先收工，剩下的下一轮继续（不会漏，只是晚一点） */
        private const val TITLE_REFRESH_BUDGET_MS = 120_000L
        /** 落库互斥：扫描的整表重写和补标题的单条写入不能同时进行 */
        private val cacheWriteMutex = Mutex()

        /**
         * 补标题是跑在「某一个」ViewModel 实例里的，而界面可能绑在「另一个」实例上
         * （多个宿主各持一份，实测启动时确实建了两个、各加载一遍缓存）。
         * 补到的标题必须广播给所有实例，否则就是「库里明明有了、界面还是空的，重启才正常」。
         */
        private val titleUpdates = MutableSharedFlow<Pair<String, ScrapeCacheItem>>(
            extraBufferCapacity = 32,
            onBufferOverflow = BufferOverflow.DROP_OLDEST
        )
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val tmdbSemaphore = Semaphore(5)
    private val pinyinCollator = Collator.getInstance(Locale.CHINA)

    private val _uiState = MutableStateFlow(VideoUiState())
    val uiState = _uiState.asStateFlow()

    private val pathHistory = mutableListOf<String>()
    val browsePath = mutableListOf<String>()

    private var hasLoadedLibrary = false
    private val libraryNames = mutableMapOf<String, String>()
    private val excludedFids = mutableSetOf<String>()

    /** 排除目录的相对路径（fid -> "动漫/镇魂街/第二季"），删除判定靠它跳过错清 */
    private val excludedPaths = mutableMapOf<String, String>()
    
    private var lastQuarkError: String? = null
    private val scrapedCache = ConcurrentHashMap<String, ScrapeCacheItem>()
    private var isHandlingPendingRequest = false

    init {
        // 离线下载：每次解析直链都用当前登录 Cookie，断点续传也走这一条
        VideoOffline.init()
        VideoOffline.attachUrlProvider { fid ->
            val cookie = _uiState.value.cookie
            fetchDirectDownloadUrl(fid, cookie)?.let { DownloadSource(it, cookie) }
        }
        // 别的实例补到标题后，把自己这边的 seriesList 也换掉（跨实例同步，见 titleUpdates 注释）
        viewModelScope.launch {
            titleUpdates.collect { (id, item) ->
                publishSeriesTitleUpdate(id, item)
            }
        }
        val savedLibs = videoSettingsRepository.libraryFids.split(",").filter { it.isNotBlank() }
        val fids = mutableSetOf<String>()
        savedLibs.forEach { item ->
            val parts = item.split(":")
            if (parts.isNotEmpty()) {
                val fid = parts[0]
                fids.add(fid)
                if (parts.size > 1) libraryNames[fid] = parts[1]
            }
        }
        
        videoSettingsRepository.excludedLibraryFids.split(",").filter { it.isNotBlank() }.forEach { raw ->
            // 新格式 "fid:相对路径"，老数据只有 fid，按纯 fid 兼容
            val fid = raw.substringBefore(":").trim()
            if (fid.isBlank()) return@forEach
            excludedFids.add(fid)
            val path = raw.substringAfter(":", "").trim()
            if (path.isNotBlank()) excludedPaths[fid] = path
        }
        
        _uiState.update {
            it.copy(
                cookie = videoSettingsRepository.quarkCookie,
                tmdbApiKey = videoSettingsRepository.tmdbApiKey,
                tmdbBaseUrl = videoSettingsRepository.tmdbBaseUrl.ifBlank { "https://tmdbimg.quarkalist.xyz" },
                selectedLibraryFids = fids,
                excludedLibraryFids = excludedFids.toSet(),
                isLibraryMode = true,
                bannerLogic = videoSettingsRepository.bannerLogic,
                categoryOrder = videoSettingsRepository.categoryOrder
            )
        }

        viewModelScope.launch(Dispatchers.IO) {
            if (scrapedCache.isEmpty()) {
                try {
                    val entities = videoScrapedDao.getAll()
                    if (entities.isNotEmpty()) {
                        entities.forEach { entity ->
                            val item = entity.toScrapeCacheItem()
                            scrapedCache[entity.id] = item
                        }
                        val cachedSeries = scrapedCache.map { (id, item) -> item.toMediaSeries(id) }
                            .sortedWith(compareBy(pinyinCollator) { it.title })
                        _uiState.update { it.copy(seriesList = cachedSeries, isLoading = false) }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            // 根目录浏览列表不能阻塞影视库递归扫描：网盘根目录慢时，新增集扫描也会被一起拖住。
            launch(Dispatchers.IO) { fetchQuarkFiles("0") }
            if (fids.isNotEmpty()) loadLibraryVideos(trigger = "cold_start")
            // 一启动就把补标题队列拉起来：启动页那一两秒就在干活，进主页时已经补好一批，
            // 不用等用户点进详情页。全程静默，失败也只是下一轮再试。
            startBackgroundTitleRefresh()
            // 一次性季映射体检：只读，不改任何数据，产物写到 files/title_diag.txt
            maybeRunTitleDiagnosis(
                _uiState.value.tmdbApiKey,
                _uiState.value.tmdbBaseUrl
            )
        }
    }

    // 🌟 新增：强力提取集数的兜底方法，解决 264.mp4 无法识别的问题
    fun extractEpisodeNumber(fileName: String, parsedEpisode: Int?): Int {
        if (parsedEpisode != null && parsedEpisode > 0) return parsedEpisode
        val seasonEpisodeMatch = Regex("(?i)S\\d+E(\\d+)").find(fileName)
        if (seasonEpisodeMatch != null) return seasonEpisodeMatch.groupValues[1].toIntOrNull() ?: 0
        val cnMatch = Regex("(?:第|EP|E)\\s*(\\d+)", RegexOption.IGNORE_CASE).find(fileName)
        if (cnMatch != null) return cnMatch.groupValues[1].toIntOrNull() ?: 0
        val cleanName = fileName.replace(Regex("\\d{3,4}[pP]", RegexOption.IGNORE_CASE), "").replace(Regex("\\d{4}"), "")
        val numMatch = Regex("(?<!\\d)(\\d{1,4})(?!\\d)").find(cleanName)
        return numMatch?.groupValues?.get(1)?.toIntOrNull() ?: 0
    }

    // ================= 一次性诊断：季映射体检（只读，不改任何数据） =================
    // 目的：在不碰写入路径的前提下，算出每部剧会选中哪一季、能补多少集、还有多少注定补不上。
    // 触发：files/title_diag_v1.done 不存在时自动跑一次；放一个 files/run_title_diag 可强制再跑。
    // 产物：files/title_diag.txt，用 adb pull 取。
    // 约束：只发 GET、只读内存缓存，不写数据库、不改 cachedVideos、不改任何标题。

    private data class DiagRow(
        val title: String,
        val diskCount: Int,
        val diskStruct: String,
        val seasonList: String,
        val target: String,
        val branch: String,
        val hasTitle: Int,
        val fillable: Int,
        val stillEmpty: Int,
        val tvId: Int,
        val risks: List<String>
    )

    private fun maybeRunTitleDiagnosis(apiKey: String, baseUrl: String) {
        // 这是给验证包做的体检工具：正式包(TEST_HOOKS=false)一律不跑，
        // 免得首次安装就白发几十个请求、还在 files 目录留报告。
        if (!io.legado.app.BuildConfig.TEST_HOOKS) return
        if (apiKey.isBlank()) return
        val filesDir = appCtx.filesDir
        val done = File(filesDir, "title_diag_v1.done")
        if (done.exists() && !File(filesDir, "run_title_diag").exists()) return
        viewModelScope.launch(Dispatchers.IO) {
            val rows = ArrayList<DiagRow>()
            try {
                val items = scrapedCache.entries
                    .filter { it.value.cachedVideos.isNotEmpty() }
                    .sortedBy { it.value.title }
                items.forEachIndexed { index, entry ->
                    val row = try {
                        diagOne(entry.value, apiKey, baseUrl)
                    } catch (e: Exception) {
                        DiagRow(
                            title = entry.value.title,
                            diskCount = 0, diskStruct = "", seasonList = "", target = "",
                            branch = "异常", hasTitle = 0, fillable = 0, stillEmpty = 0,
                            tvId = entry.value.tmdbId,
                            risks = listOf(e.message ?: "解析失败")
                        )
                    }
                    rows.add(row)
                    if ((index + 1) % 20 == 0) writeDiagFile(filesDir, rows, items.size, true)
                }
                writeDiagFile(filesDir, rows, items.size, false)
            } catch (e: Exception) {
                e.printStackTrace()
                writeDiagFile(filesDir, rows, scrapedCache.size, false)
            } finally {
                runCatching { done.writeText(System.currentTimeMillis().toString()) }
            }
        }
    }

    private suspend fun diagOne(item: ScrapeCacheItem, apiKey: String, baseUrl: String): DiagRow {
        val videos = applySeasonOverrides(item.cachedVideos, item)
        val diskEps = videos.mapNotNull { f ->
            val ep = episodeOf(f)
            if (ep > 0) DiskEpisode(seasonOf(f), ep) else null
        }.distinct()
        val diskSeasonNumbers = diskEps.map { it.season }.distinct().sorted()
        val multi = diskSeasonNumbers.size > 1
        val hasTitle = diskEps.count { d ->
            EpisodeTitlePlaceholder.hasTitle(item.seasonEpisodeTitles["${d.season}_${d.episode}"]) ||
                (!multi && EpisodeTitlePlaceholder.hasTitle(item.episodeTitles[d.episode]))
        }
        val struct = when {
            diskSeasonNumbers.isEmpty() -> "-"
            multi -> diskSeasonNumbers.joinToString("/") { "S$it" }
            else -> "单季(全${diskSeasonNumbers.first()})"
        }

        var tvId = item.tmdbId
        var isMovie = false
        val query = VideoSeasonTitle.queryOf(item.groupName ?: item.title)
        // 体检时总是重搜一次：验证"现在的匹配规则会选中谁"，但不改缓存里的 id，
        // 这样能看出历史错配（缓存是电影 id、重搜是正片 id）
        val searched = tmdbSemaphore.withPermit {
            searchTmdbForSeries(
                query, null, diskEps.size, apiKey, baseUrl,
                TmdbMatchScorer.expectedTypeOf(item.category)
            )
        }
        val searchNote = when {
            item.tmdbId <= 0 -> null
            searched == null -> "重搜无匹配（缓存 ${item.tmdbId}）"
            searched.id != item.tmdbId -> "重搜命中 ${searched.id}、缓存 ${item.tmdbId}"
            else -> null
        }
        if (tvId <= 0) {
            if (searched != null) {
                tvId = searched.id
                isMovie = searched.mediaType == "movie"
            }
        }
        if (tvId <= 0) {
            return DiagRow(
                item.title, diskEps.size, struct, "-", "-", "未搜到",
                hasTitle, 0, diskEps.size - hasTitle, 0,
                listOf("TMDB 搜不到该剧")
            )
        }
        if (isMovie) {
            return DiagRow(
                item.title, diskEps.size, struct, "-", "-", "电影",
                hasTitle, 0, diskEps.size - hasTitle, tvId,
                listOf("movie 类型，不参与集标题") + listOfNotNull(searchNote)
            )
        }

        val seasons = tmdbSemaphore.withPermit { fetchTvSeasons(tvId, apiKey, baseUrl) }
        if (seasons.isEmpty()) {
            return DiagRow(
                item.title, diskEps.size, struct, "-", "-", "无季清单",
                hasTitle, 0, diskEps.size - hasTitle, tvId,
                listOf("tv/{id} 没返回 seasons") + listOfNotNull(searchNote)
            )
        }

        val plan = SeasonMappingPlanner.plan(diskEps, seasons, item.forcedSeason)
        val fillable = plan.mapping.keys.count { d ->
            !EpisodeTitlePlaceholder.hasTitle(item.seasonEpisodeTitles["${d.season}_${d.episode}"]) &&
                (multi || !EpisodeTitlePlaceholder.hasTitle(item.episodeTitles[d.episode]))
        }
        val stillEmpty = diskEps.size - hasTitle - fillable
        return DiagRow(
            title = item.title,
            diskCount = diskEps.size,
            diskStruct = struct,
            seasonList = seasons.joinToString(" ") { "S${it.seasonNumber}:${it.episodeCount}" },
            target = if (plan.targetSeasons.isEmpty()) "-"
            else plan.targetSeasons.joinToString(",") { "S$it" },
            branch = plan.branchLabel,
            hasTitle = hasTitle,
            fillable = fillable,
            stillEmpty = stillEmpty,
            tvId = tvId,
            risks = plan.risks + listOfNotNull(searchNote)
        )
    }

    private fun writeDiagFile(filesDir: File, rows: List<DiagRow>, total: Int, partial: Boolean) {
        val sb = StringBuilder()
        sb.appendLine("# 标题季映射诊断（${if (partial) "进行中" else "完成"}）")
        sb.appendLine("# 生成时间 ${System.currentTimeMillis()}")
        sb.appendLine("# 库内剧数 $total  已诊断 ${rows.size}")
        val branchCount = rows.groupingBy { it.branch }.eachCount()
        sb.appendLine(
            "# 分支命中 " + branchCount.entries.sortedByDescending { it.value }
                .joinToString("  ") { "${it.key}=${it.value}" }
        )
        val broken = rows.count { it.hasTitle + it.fillable + it.stillEmpty != it.diskCount }
        sb.appendLine("# 闭合校验不成立 $broken 部")
        sb.appendLine("# 列：剧名\t盘上集数\t盘上季结构\tTMDB季清单\t选中季\t分支\t已有标题\t预计可补\t注定仍空\ttmdbId\t风险")
        rows.forEach { r ->
            sb.appendLine(
                listOf(
                    r.title,
                    r.diskCount.toString(),
                    r.diskStruct,
                    r.seasonList,
                    r.target,
                    r.branch,
                    r.hasTitle.toString(),
                    r.fillable.toString(),
                    r.stillEmpty.toString(),
                    r.tvId.toString(),
                    r.risks.joinToString("；")
                ).joinToString("\t")
            )
        }
        runCatching { File(filesDir, "title_diag.txt").writeText(sb.toString()) }
    }

    /** 只读剧详情，取正片季清单（season_number / episode_count），特别篇交给规划器过滤 */
    private fun fetchTvSeasons(tvId: Int, apiKey: String, baseUrl: String): List<TmdbSeasonInfo> = try {
        val isProxy = baseUrl.contains("quarkalist") || baseUrl.contains("proxy")
        val apiPath = if (isProxy) "/api/3/tv/$tvId" else "/3/tv/$tvId"
        val url = "$baseUrl$apiPath?api_key=$apiKey&language=zh-CN"
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            val body = response.body?.string()
            val arr = if (body.isNullOrBlank()) null else JSONObject(body).optJSONArray("seasons")
            if (arr == null) {
                emptyList()
            } else {
                (0 until arr.length()).mapNotNull { i ->
                    val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                    val num = obj.optInt("season_number", -1)
                    val count = obj.optInt("episode_count", 0)
                    if (num < 0 || count <= 0) null
                    else TmdbSeasonInfo(
                        seasonNumber = num,
                        episodeCount = count,
                        airDate = obj.optString("air_date")
                            .takeIf { it.isNotBlank() && it != "null" }
                    )
                }
            }
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun saveScrapedCache() {
        viewModelScope.launch(Dispatchers.IO) { persistScrapedCache() }
    }

    /** 扫描列表在请求 TMDB 前需要确保落盘时使用：等待 Room 写入完成，避免进程立刻被杀丢列表。 */
    private suspend fun persistScrapedCache() {
        // entities 在锁内生成：拿到的永远是最新内存快照，不会把刚补上的标题写回旧值
        cacheWriteMutex.withLock {
            try {
                videoScrapedDao.replaceAll(scrapedCache.map { (id, item) -> item.toEntity(id) })
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    private fun syncLog(message: String) {
        if (io.legado.app.BuildConfig.DEBUG || io.legado.app.BuildConfig.TEST_HOOKS) {
            android.util.Log.i("VideoScrapeSync", message)
        }
    }

    // ================= 后台自动补集标题 =================
    // 目标：TMDB 后来才补上的集标题，不用手点、不用重进详情页，App 一启动自己跟上。
    // 三条硬约束：
    // 1) 只查「缺标题的那一季」，不整部重刮；
    // 2) 只补不删：TMDB 这轮没给标题就保留旧值，绝不把已有标题写空；
    // 3) 不动剧名/海报/简介：只写 seasonEpisodeTitles / seasonEpisodeStills（以及单季剧的旧表），
    //    避免触发按剧名索引的片头片尾学习数据清理。

    private val _scanMessages = kotlinx.coroutines.flow.MutableSharedFlow<String>(
        extraBufferCapacity = 1
    )
    val scanMessages: kotlinx.coroutines.flow.SharedFlow<String> = _scanMessages

    /** 用户刚点开的剧排到最前（P0），下一轮先处理它 */
    private val titleRefreshPriority = java.util.concurrent.ConcurrentLinkedDeque<String>()

    fun prioritizeTitleRefresh(seriesId: String) {
        if (seriesId.isBlank()) return
        titleRefreshPriority.remove(seriesId)
        titleRefreshPriority.addFirst(seriesId)
    }

    /**
     * 启动一轮后台补标题。全程静默：不弹 toast、不挡 UI、不碰播放进度。
     *
     * @param force true 时忽略「8 小时一次」的节流（详情页手动触发用）
     * @param onlySeriesId 只处理这一部（手动触发用），null 表示扫全部缺标题的剧
     * @return 是否真的启动了。false = 开关没开 / 已经有一轮在跑，调用方别提示"正在刷新"骗人
     */
    fun startBackgroundTitleRefresh(force: Boolean = false, onlySeriesId: String? = null): Boolean {
        if (!force && !videoSettingsRepository.autoTitleRefreshEnabled) return false
        if (!titleRefreshRunning.compareAndSet(false, true)) return false
        viewModelScope.launch(Dispatchers.IO) {
            val startedAt = System.currentTimeMillis()
            try {
                // 不整体等扫描跑完（那要等网盘目录拉完，标题就补得太晚了）：
                // 请求阶段可以和扫描并行，只有落库那一下走同一把锁；
                // 扫描这轮正在重刮的剧先跳过（见下面的 scrapedAt 判断），避免两边写同一部。
                val apiKey = _uiState.value.tmdbApiKey
                if (apiKey.isBlank()) return@launch
                val baseUrl = _uiState.value.tmdbBaseUrl
                val now = System.currentTimeMillis()
                val scanStartedAt = currentScanStartedAt

                val candidates = scrapedCache.entries
                    .filter { (id, _) -> onlySeriesId == null || id == onlySeriesId }
                    .map { (id, item) -> id to item }
                    .filter { (_, item) -> item.cachedVideos.isNotEmpty() }
                    .filter { (_, item) ->
                        // 扫描正在跑、且这部是本次扫描之后才写的 → 刚被重刮过，让给它
                        !libraryScanRunning.get() || item.scrapedAt < scanStartedAt
                    }
                    .filter { (_, item) ->
                        val videos = applySeasonOverrides(item.cachedVideos, item)
                        EpisodeTitleRefreshPolicy.shouldRefresh(
                            hasGap = hasTitleGap(videos, item.seasonEpisodeTitles, item.episodeTitles),
                            // 用「上次补标题时间」而不是 scrapedAt：扫描刷新 scrapedAt 不该推后补标题
                            lastAttemptAt = item.titleAttemptAt,
                            noProgressCount = item.gapAttempts,
                            now = now,
                            force = force
                        )
                    }
                    .sortedWith(
                        compareBy(
                            { (id, _) -> if (titleRefreshPriority.contains(id)) 0 else 1 },
                            // 从没补过的（旧缓存升级上来 titleAttemptAt 都是 0）排最前：
                            // 单轮只有 2 分钟预算，不这样排，装完后第一次打开可能轮不到它们
                            { (_, item) -> if (item.titleAttemptAt <= 0L) 0 else 1 },
                            { (_, item) -> item.titleAttemptAt.takeIf { it > 0L } ?: item.scrapedAt }
                        )
                    )

                if (candidates.isEmpty()) return@launch

                val sem = Semaphore(TITLE_REFRESH_CONCURRENCY)
                candidates.map { (id, _) ->
                    async(Dispatchers.IO) {
                        if (System.currentTimeMillis() - startedAt > TITLE_REFRESH_BUDGET_MS) return@async
                        sem.withPermit { refreshTitlesOfOne(id, apiKey, baseUrl) }
                    }
                }.awaitAll()
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                titleRefreshRunning.set(false)
            }
        }
        return true
    }

    /** 补一部剧的集标题：先拿到 TMDB id，再只请求缺标题的季，按季内顺序对齐后补进来 */
    private suspend fun refreshTitlesOfOne(id: String, apiKey: String, baseUrl: String) {
        val item = scrapedCache[id] ?: return
        val videos = applySeasonOverrides(item.cachedVideos, item)
        val seasons = videos.map { seasonOf(it) }.distinct().sorted().ifEmpty { listOf(1) }
        val multiSeason = seasons.size > 1

        var tvId = item.tmdbId
        val expectedType = TmdbMatchScorer.expectedTypeOf(item.category)
        val queries = queryCandidates(item.title, item.groupName, videos)
        val query = queries.first()
        // 缓存的 tmdbId 可能是早年匹配错留下的（库里一旦有 id 就不再重搜，没人会纠正它）。
        // 体检判据：库里的剧名和本次搜索词「完全不像」时按名字重搜一遍。
        // 两个刻意的保守点：
        //   1) 0 分门槛——「斗破苍穹年番」vs「斗破苍穹」这类 0.7 分的不动，避免把正确匹配改成重搜；
        //   2) 重搜不到就沿用旧 id——绝不因为"名字对不上"就罢工，那才是把能用的功能改坏。
        // 电影不查：电影标题常被 TMDB 原名（英/日文）覆盖，和中文搜索词天然 0 分。
        val identitySuspect = tvId > 0 &&
            expectedType != ExpectedType.MOVIE &&
            TmdbMatchScorer.similarity(query, item.title) <= 0.0
        if (tvId <= 0 || identitySuspect) {
            val match = queries.firstNotNullOfOrNull { q ->
                searchTmdbForSeries(q, null, videos.size, apiKey, baseUrl, expectedType)
            }
            if (match != null) {
                tvId = match.id
            } else if (tvId <= 0) {
                bumpTitleAttempt(id, gained = false)
                return
            }
        }

        // 清掉"错季占位"孤儿键（同集号在别的季已有真标题），避免哪天季号被重识别后露出来
        val newTitles = HashMap(EpisodeTitlePlaceholder.dropStalePlaceholderKeys(item.seasonEpisodeTitles))
        val newStills = HashMap(item.seasonEpisodeStills)
        val newEpTitles = HashMap(item.episodeTitles)
        val newEpStills = HashMap(item.episodeStills)
        var gained = false

        // 单季剧的旧表（按集号）可能因为历史原因没跟上：先按季集表回填一次，
        // 否则 hasTitleGap 会一直认为"缺标题"，白白多查好几轮
        if (!multiSeason) {
            newTitles.forEach { (k, v) ->
                val ep = k.substringAfter("_").toIntOrNull()
                if (ep != null && EpisodeTitlePlaceholder.hasTitle(v)) newEpTitles.putIfAbsent(ep, v)
            }
            newStills.forEach { (k, v) ->
                val ep = k.substringAfter("_").toIntOrNull()
                if (ep != null && v.isNotBlank()) newEpStills.putIfAbsent(ep, v)
            }
        }

        // 先算清「盘上集号 → TMDB 季集号」再抓：只按盘上季号直抓，遇到 TMDB 分季或盘上集号不从 1 起就会错位
        val diskEpisodes = videos.mapNotNull { v ->
            val ep = episodeOf(v)
            if (ep > 0) DiskEpisode(seasonOf(v), ep) else null
        }
        var tvSeasons = fetchTvSeasons(tvId, apiKey, baseUrl)
        if (tvSeasons.isEmpty() && item.tmdbId > 0) {
            // 缓存里存的 id 可能是同名的电影（早期搜「斗破苍穹」就记成了剧场版 1599184）：
            // /tv/{id} 拿不到季清单，这里重搜一次剧集把它换掉，否则这部剧永远补不上。
            val retry = searchTmdbForSeries(query, null, videos.size, apiKey, baseUrl, expectedType)
            if (retry != null && retry.id != tvId) {
                tvId = retry.id
                tvSeasons = fetchTvSeasons(tvId, apiKey, baseUrl)
            }
        }
        val plan = if (tvSeasons.isEmpty()) null
        else SeasonMappingPlanner.plan(diskEpisodes, tvSeasons, item.forcedSeason)

        if (plan != null && plan.mapping.isNotEmpty()) {
            val loadedTvSeasons = mutableMapOf<Int, Triple<SeasonDetail, Map<String, String>, Map<String, String>>?>()
            plan.mapping.entries.groupBy { it.value.first }.forEach { (tmdbSeason, entries) ->
                // 只查真正还缺标题的集：整季都没缺口就一个请求都不发
                val pending = entries.filter {
                    !EpisodeTitlePlaceholder.hasTitle(newTitles["${it.key.season}_${it.key.episode}"])
                }
                if (pending.isEmpty()) return@forEach
                val detail = loadedTvSeasons.getOrPut(tmdbSeason) {
                    fetchSeasonDetail(tvId, tmdbSeason, apiKey, baseUrl)
                } ?: return@forEach
                var seasonGained = false
                pending.forEach { entry ->
                    val diskKey = "${entry.key.season}_${entry.key.episode}"
                    val tmdbKey = "${entry.value.first}_${entry.value.second}"
                    detail.second[tmdbKey]?.takeIf { EpisodeTitlePlaceholder.hasTitle(it) }?.let {
                        newTitles[diskKey] = it
                        seasonGained = true
                    }
                    detail.third[tmdbKey]?.takeIf { it.isNotBlank() }?.let {
                        if (newStills[diskKey].isNullOrBlank()) newStills[diskKey] = it
                    }
                }
                if (seasonGained) {
                    gained = true
                    // 整部剧只有一季时，旧字段（按集号）也一起补，兼容老缓存和历史逻辑
                    if (!multiSeason) {
                        pending.forEach { entry ->
                            val diskKey = "${entry.key.season}_${entry.key.episode}"
                            newTitles[diskKey]?.takeIf { it.isNotBlank() }?.let { newEpTitles[entry.key.episode] = it }
                            newStills[diskKey]?.takeIf { it.isNotBlank() }?.let { newEpStills[entry.key.episode] = it }
                        }
                    }
                }
            }
        } else if (plan == null) {
            // 拿不到 TMDB 季清单（没网/接口失败）：退回旧的按季直抓，不让能力倒退
            for (season in seasons) {
                val diskEps = videos.filter { seasonOf(it) == season }
                    .map { episodeOf(it) }.filter { it > 0 }.distinct().sorted()
                if (diskEps.isEmpty()) continue
                val missing = diskEps.filter { newTitles["${season}_$it"].isNullOrBlank() }
                if (missing.isEmpty()) continue

                val detail = fetchSeasonDetail(tvId, season, apiKey, baseUrl) ?: continue
                val tmdbEps = detail.second.keys.mapNotNull { it.substringAfter("_").toIntOrNull() }
                val mapping = SeasonEpisodeAligner.align(diskEps, tmdbEps)
                var seasonGained = false

                diskEps.forEach { diskEp ->
                    val key = "${season}_$diskEp"
                    if (!newTitles[key].isNullOrBlank()) return@forEach
                    val tmdbEp = mapping[diskEp] ?: return@forEach
                    val tmdbKey = "${season}_$tmdbEp"
                    detail.second[tmdbKey]?.takeIf { EpisodeTitlePlaceholder.hasTitle(it) }?.let {
                        newTitles[key] = it
                        seasonGained = true
                    }
                    detail.third[tmdbKey]?.takeIf { it.isNotBlank() }?.let {
                        if (newStills[key].isNullOrBlank()) newStills[key] = it
                    }
                }

                if (seasonGained) {
                    gained = true
                    // 整部剧只有一季时，旧字段（按集号）也一起补，兼容老缓存和历史逻辑
                    if (!multiSeason) {
                        diskEps.forEach { diskEp ->
                            val k = "${season}_$diskEp"
                            newTitles[k]?.takeIf { it.isNotBlank() }?.let { newEpTitles[diskEp] = it }
                            newStills[k]?.takeIf { it.isNotBlank() }?.let { newEpStills[diskEp] = it }
                        }
                    }
                }
            }
        }

        val updated = item.copy(
            seasonEpisodeTitles = newTitles,
            seasonEpisodeStills = newStills,
            episodeTitles = newEpTitles,
            episodeStills = newEpStills,
            tmdbId = tvId,
            // 只更新「补标题时间」，不动 scrapedAt：这次没重新扫盘，改了会让扫描的缺口重刮判断错乱
            titleAttemptAt = System.currentTimeMillis(),
            gapAttempts = EpisodeTitleRefreshPolicy.nextNoProgressCount(gained, item.gapAttempts)
                .coerceAtMost(8)
        )
        scrapedCache[id] = updated
        runCatching { cacheWriteMutex.withLock { videoScrapedDao.upsert(updated.toEntity(id)) } }
        if (gained) {
            publishSeriesTitleUpdate(id, updated)
            // 通知进程内其它 ViewModel 实例：界面可能绑在另一个实例上
            titleUpdates.tryEmit(id to updated)
        }
    }

    /** 搜不到 TMDB / 请求失败也要落一次时间，否则会被当成"从没试过"每轮都重试 */
    private suspend fun bumpTitleAttempt(id: String, gained: Boolean) {
        val item = scrapedCache[id] ?: return
        val updated = item.copy(
            // 只更新时间，不动 scrapedAt（原因同上）
            titleAttemptAt = System.currentTimeMillis(),
            gapAttempts = EpisodeTitleRefreshPolicy.nextNoProgressCount(gained, item.gapAttempts)
                .coerceAtMost(8)
        )
        scrapedCache[id] = updated
        runCatching { cacheWriteMutex.withLock { videoScrapedDao.upsert(updated.toEntity(id)) } }
    }

    /** 补到标题后只换这一步的数据，详情页/播放页都从 seriesList 派生，Compose 会自动重组出标题 */
    private suspend fun publishSeriesTitleUpdate(id: String, item: ScrapeCacheItem) {
        withContext(Dispatchers.Main) {
            val list = _uiState.value.seriesList.map { s ->
                if (s.id != id) s else s.copy(
                    seasonEpisodeTitles = item.seasonEpisodeTitles,
                    seasonEpisodeStills = item.seasonEpisodeStills,
                    episodeTitles = item.episodeTitles,
                    episodeStills = item.episodeStills
                )
            }
            val cur = _uiState.value.currentSeries
            val newCur = if (cur == null) null
            else list.find { it.id == cur.id || it.title == cur.title } ?: cur
            _uiState.update { it.copy(seriesList = list, currentSeries = newCur) }
        }
    }

    /**
     * 把 scrapedCache 里最新的集标题/剧照对齐到 UI 用的 series 上。
     *
     * seriesList 有多处「整体重建」的写入点（启动加载、扫描收尾……），每一处都是基于
     * 当时读到的快照。后台补标题是并发的，谁先把「旧快照」写进 UI，刚补上的标题就被冲掉了，
     * 表现成「库里明明有标题，界面还是空的，重启一次才正常」。缓存是唯一权威，重建时按它对齐。
     */
    private fun alignTitlesFromCache(series: MediaSeries): MediaSeries {
        val fresh = scrapedCache[series.id] ?: return series
        return series.copy(
            seasonEpisodeTitles = fresh.seasonEpisodeTitles,
            seasonEpisodeStills = fresh.seasonEpisodeStills,
            episodeTitles = fresh.episodeTitles,
            episodeStills = fresh.episodeStills
        )
    }

    // ================= 身份 / 集指纹 / 手改保护 / 删除清理（V3.6）=================
    // 设计原则：
    // 1) 身份 = 剧目录相对路径 + 原分组名（默认值兜底，旧数据可迁移）
    // 2) 变化判定只看"集键集合"（季_集）+ 文件大小，fid 只做快速命中，fid 单独变化不触发刮削
    // 3) 只补新增集，已刮过的集标题一律不重写
    // 4) 手动修改（含季号）永不被覆盖

    /** 规范化文件名：去扩展名/清晰度/编码/字幕组噪声，用于跨 fid 稳定识别 */
    private fun normalizeVideoName(name: String): String {
        var n = name.substringBeforeLast('.')
        n = n.replace(Regex("(?i)\\[[^\\]]*]"), " ")
        n = n.replace(Regex("(?i)\\([^)]*\\)"), " ")
        n = n.replace(
            Regex(
                "(?i)\\b(2160p|1080p|720p|480p|4k|8k|hdr|hdr10|dolby|dv|web-?dl|webrip|blu-?ray|bdrip|remux|hevc|h\\.?265|x265|h\\.?264|x264|aac|ac3|eac3|dts|flac|truehd|atmos|10bit|8bit|chs|cht|gb|big5)\\b"
            ), " "
        )
        n = n.replace(Regex("(?i)\\b(s\\d{1,2}e\\d{1,3}|ep?\\d{1,4}|第\\s*\\d+\\s*[集话期])\\b"), " ")
        n = n.replace(Regex("[\\s._\\-]+"), " ").trim()
        return n.ifBlank { name.substringBeforeLast('.') }
    }

    private fun seasonOf(file: QuarkFile): Int = file.parsedInfo?.season ?: 1

    private fun episodeOf(file: QuarkFile): Int =
        extractEpisodeNumber(file.name, file.parsedInfo?.episode)

    /** 集键：季_集；集号识别不出来时用规范化文件名兜底，避免多集塌成一个键 */
    private fun episodeKeyOf(file: QuarkFile): String {
        val s = seasonOf(file)
        val e = episodeOf(file)
        return if (e > 0) "${s}_${e}" else "${s}_n:${normalizeVideoName(file.name)}"
    }

    /** 剧目录路径键：取该剧所有文件 folderPath 的最长公共目录 */
    private fun seriesPathKeyOf(videos: List<QuarkFile>): String {
        val paths = videos.map { it.folderPath.filter { p -> p.isNotBlank() } }.filter { it.isNotEmpty() }
        if (paths.isEmpty()) return ""
        var common = paths.first().toList()
        for (p in paths) {
            var i = 0
            while (i < common.size && i < p.size && common[i] == p[i]) i++
            common = common.take(i)
        }
        return common.joinToString("/")
    }

    /** 缓存主键：路径 + 原分组名，二者都稳定；路径为空时退回原分组名（兼容旧数据） */
    private fun cacheKeyOf(seriesPath: String, groupTitle: String): String =
        if (seriesPath.isBlank()) groupTitle else "$seriesPath#$groupTitle"

    /** 集指纹（用于"搬家/改名"识别）：季_集 | 规范化名 | 大小 */
    private fun buildSeriesFingerprint(videos: List<QuarkFile>): String {
        if (videos.isEmpty()) return "fp:0"
        val raw = videos.map { "${episodeKeyOf(it)}|${normalizeVideoName(it.name)}|${it.size}" }
            .sorted().joinToString("\n")
        val digest = java.security.MessageDigest.getInstance("SHA-1").digest(raw.toByteArray())
        return "fp:" + digest.joinToString("") { String.format("%02x", it) }
    }

    private fun cachedEpisodeKeys(item: ScrapeCacheItem): Map<String, Long> =
        item.cachedVideos.associate { episodeKeyOf(it) to it.size }

    private fun newEpisodeKeys(videos: List<QuarkFile>): Map<String, Long> =
        videos.associate { episodeKeyOf(it) to it.size }

    /** 判定结果：不做 / 只补这些集 / 整部重刮 / 只删这些集缓存 */
    private data class ScrapeDecision(
        val mode: Int,               // 0=不刮 1=增量 2=全量
        val addedKeys: Set<String> = emptySet(),
        val removedKeys: Set<String> = emptySet(),
        /** 这次全量是因为"缺标题"重试，不是新增集 */
        val gapRetry: Boolean = false
    )

    private fun decideScrape(
        cached: ScrapeCacheItem?,
        videos: List<QuarkFile>,
        forceMetadataRetry: Boolean = false
    ): ScrapeDecision {
        if (cached == null) return ScrapeDecision(2)
        val oldMap = cachedEpisodeKeys(cached)
        val newMap = newEpisodeKeys(videos)
        if (oldMap.isEmpty() || newMap.isEmpty()) return ScrapeDecision(2)

        val oldKeys = oldMap.keys
        val newKeys = newMap.keys
        val removed = oldKeys - newKeys
        // 同集号但文件被替换（大小变）也算"这集需要重新刮"，但只补这些集
        val added = newKeys.filter { k ->
            val oldSize = oldMap[k]
            oldSize == null || (oldSize > 0L && newMap[k]!! > 0L && oldSize != newMap[k])
        }.toSet()

        // 同一批文件刚请求 TMDB 失败时先退避。必须放在“重合度 < 50% 视为换片源”之前：
        // 老缓存只有 4 集、网盘已有 12 集时重合度天然很低，但文件签名没变，不应每次启动都重试。
        val currentSignature = buildSeriesFingerprint(videos)
        val now = System.currentTimeMillis()
        val inMetadataFailureBackoff = added.isNotEmpty() &&
            cached.metadataAttemptSignature == currentSignature &&
            !cached.metadataAttemptSucceeded &&
            cached.metadataAttemptAt > 0L &&
            now - cached.metadataAttemptAt < METADATA_FAILURE_RETRY_INTERVAL_MS
        if (inMetadataFailureBackoff && !forceMetadataRetry) {
            return ScrapeDecision(MODE_METADATA_BACKOFF, added, removed)
        }

        // 大面积变化（重合度 < 50%）才视为换了片源，整部重刮
        val overlap = (oldKeys intersect newKeys).size.toDouble() / maxOf(oldKeys.size, newKeys.size)
        if (overlap < 0.5) return ScrapeDecision(2, added, removed)

        // 盘上已有、但 TMDB 当时没有标题的集：隔一段时间再整部重刮一次（TMDB 后来补标题就能拉回来）。
        // 时间基准必须是「上次补标题时间」：拿 scrapedAt 会在新集上线那次扫描被刷新，
        // 把重试整体推后 8–64 小时，最后一两集就一直空着（曾经踩过）。
        // 次数到顶后不再永久关闭，改按 24 小时一次的低频间隔继续跟进。
        val lastTitleAttempt = cached.titleAttemptAt.takeIf { it > 0L } ?: cached.scrapedAt
        val gapInterval = if (cached.gapAttempts >= GAP_MAX_ATTEMPTS) {
            EpisodeTitleRefreshPolicy.LOW_FREQ_INTERVAL_MS
        } else {
            GAP_RETRY_INTERVAL_MS
        }
        val gapRetryDue = hasTitleGap(cached, videos) &&
            System.currentTimeMillis() - lastTitleAttempt >= gapInterval
        if (gapRetryDue && added.isEmpty() && removed.isEmpty()) {
            return ScrapeDecision(2, gapRetry = true)
        }

        if (added.isNotEmpty()) {
            // 有新增集就整部重刮：全量路径会先继承旧标题再按 TMDB 季集覆写，新集标题必不会漏；
            // 增量只补"季_集"完全对齐的键，一旦集号与 TMDB 错位新集就没标题（曾经踩过）。
            return ScrapeDecision(2, added, removed)
        }

        return when {
            removed.isNotEmpty() -> ScrapeDecision(0, emptySet(), removed)
            else -> ScrapeDecision(0)
        }
    }

    /** 盘上有的集号在已刮到的标题表里找不到对应标题（季_集 或 单季集号），就算缺口 */
    private fun hasTitleGap(cached: ScrapeCacheItem, videos: List<QuarkFile>): Boolean =
        hasTitleGap(videos, cached.seasonEpisodeTitles, cached.episodeTitles)

    private fun hasTitleGap(
        videos: List<QuarkFile>,
        sEpTitles: Map<String, String>,
        epTitles: Map<Int, String>
    ): Boolean {
        // 完全没有任何集标题时：电影/单集不重刮（避免反复空转）；
        // 但多集剧要算缺口，否则一旦整部剧被误判成电影、一条标题都没写进去，就永远补不上
        if (sEpTitles.isEmpty() && epTitles.isEmpty()) {
            return videos.count { episodeOf(it) > 0 } > 3
        }
        val multiSeason = videos.map { seasonOf(it) }.distinct().size > 1
        return videos.any { f ->
            val ep = episodeOf(f)
            if (ep <= 0) {
                false
            } else {
                val s = seasonOf(f)
                val bySeason = sEpTitles["${s}_${ep}"]
                if (EpisodeTitlePlaceholder.hasTitle(bySeason)) false
                else if (!multiSeason) !EpisodeTitlePlaceholder.hasTitle(epTitles[ep])
                else true
            }
        }
    }

    /** 应用手动季号（fid 与文件名双键，任一命中即用），旧缓存无此映射时原样返回 */
    private fun applySeasonOverrides(videos: List<QuarkFile>, cached: ScrapeCacheItem?): List<QuarkFile> {
        if (cached == null) return videos
        val hasMap = cached.seasonOverrideByFid.isNotEmpty() || cached.seasonOverrideByName.isNotEmpty()
        if (!hasMap && cached.forcedSeason <= 0) return videos
        return videos.map { v ->
            val byName = cached.seasonOverrideByName[normalizeVideoName(v.name)]
            val byFid = cached.seasonOverrideByFid[v.fid]
            // 逐条记录优先；盘上新增的集没有逐条记录时，用剧级季号兜底。
            // 只在文件自身解析不出有效季（无季目录）时才兜底，真有分季目录的仍以文件为准。
            val own = v.parsedInfo?.season ?: 0
            val target = byFid ?: byName
                ?: cached.forcedSeason.takeIf { it > 0 && own <= 1 }
            if (target == null) v
            else v.copy(parsedInfo = (v.parsedInfo ?: ParsedVideoName(v.name)).copy(season = target))
        }
    }

    /**
     * 剧集标题解析（唯一入口，所有界面都走这里）：
     * 1) "季_集" 有值就用 —— 各季完全独立；
     * 2) 仅当整部剧只有一个季时，才回退到按集号存的旧表（兼容旧缓存）；
     * 3) 多季且没有该季标题 → 返回 null，界面显示"第N集"，绝不跨季借标题。
     */
    fun resolveEpisodeTitle(series: MediaSeries, season: Int, ep: Int): String? =
        resolveEpisodeTitleOf(series, season, ep)

    fun resolveEpisodeStill(series: MediaSeries, season: Int, ep: Int): String? =
        resolveEpisodeStillOf(series, season, ep)

    /** 删除该剧的全部本地数据：进度（按 fid）、片头片尾（按标题+季）、最近观看（按标题） */
    private fun purgeSeriesData(seriesTitle: String, fids: Collection<String>) {
        // 观看进度
        runCatching {
            val json = JSONObject(videoSettingsRepository.videoProgressData)
            fids.forEach { if (json.has(it)) json.remove(it) }
            videoSettingsRepository.videoProgressData = json.toString()
        }
        // 片头片尾：key 形如 "标题_S季"
        runCatching {
            val json = JSONObject(videoSettingsRepository.introOutroData)
            val removeKeys = json.keys().asSequence().filter { it.startsWith("${seriesTitle}_S") }.toList()
            removeKeys.forEach { json.remove(it) }
            videoSettingsRepository.introOutroData = json.toString()
        }
        // 季级片头片尾：键是「标题|S季」，按标题前缀整体清掉，避免删剧后留脏数据
        runCatching {
            EpisodeIntroOutroStore.purgeSeries(videoSettingsRepository, seriesTitle)
        }
        // 最近观看
        runCatching {
            val arr = JSONArray(videoSettingsRepository.recentWatchedVideos)
            val keep = JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                if (obj.optString("seriesTitle") != seriesTitle) keep.put(obj)
            }
            videoSettingsRepository.recentWatchedVideos = keep.toString()
        }
    }

    /** 缺失计数（连续 2 次才判删，避免网盘抖动误删） */
    private fun readMissMap(): MutableMap<String, Int> {
        val map = mutableMapOf<String, Int>()
        runCatching {
            val obj = JSONObject(videoSettingsRepository.scrapeMissData)
            obj.keys().forEach { k -> map[k] = obj.optInt(k, 0) }
        }
        return map
    }

    private fun writeMissMap(map: Map<String, Int>) {
        runCatching {
            val obj = JSONObject()
            map.forEach { (k, v) -> obj.put(k, v) }
            videoSettingsRepository.scrapeMissData = obj.toString()
        }
    }

    fun getPlaybackSpeed(): Float = videoSettingsRepository.playbackSpeed

    fun savePlaybackSpeed(speed: Float) {
        videoSettingsRepository.playbackSpeed = speed
    }

    private fun ScrapeCacheItem.toMediaSeries(id: String): MediaSeries {
        val year = cachedVideos.firstOrNull()?.parsedInfo?.year
        return MediaSeries(
            id = id,
            title = title,
            originalParsedTitle = title,
            year = year,
            category = category,
            posterUrl = posterUrl,
            backdropUrl = backdropUrl,
            overview = overview,
            rating = rating,
            videos = cachedVideos,
            seasonDetails = seasonDetails,
            episodeTitles = episodeTitles,
            episodeStills = episodeStills,
            seasonEpisodeTitles = seasonEpisodeTitles,
            seasonEpisodeStills = seasonEpisodeStills,
            groupName = groupName,
            isManuallyEdited = isManuallyEdited
        )
    }

    private fun VideoScrapedEntity.toScrapeCacheItem(): ScrapeCacheItem {
        var epTitles = mapOf<Int, String>()
        var epStills = mapOf<Int, String>()
        var seasonDetails = mapOf<Int, SeasonDetail>()
        var sEpTitles = mapOf<String, String>()
        var sEpStills = mapOf<String, String>()
        var videos = listOf<QuarkFile>()

        try {
            if (extraData.isNotBlank()) {
                val json = JSONObject(extraData)
                
                json.optJSONObject("episodeTitles")?.let { obj ->
                    val map = mutableMapOf<Int, String>()
                    obj.keys().forEach { k -> k.toIntOrNull()?.let { num -> map[num] = obj.getString(k) } }
                    epTitles = map
                }
                json.optJSONObject("episodeStills")?.let { obj ->
                    val map = mutableMapOf<Int, String>()
                    obj.keys().forEach { k -> k.toIntOrNull()?.let { num -> map[num] = obj.getString(k) } }
                    epStills = map
                }
                json.optJSONObject("seasonDetails")?.let { obj ->
                    val map = mutableMapOf<Int, SeasonDetail>()
                    obj.keys().forEach { k ->
                        k.toIntOrNull()?.let { num ->
                            val sObj = obj.getJSONObject(k)
                            map[num] = SeasonDetail(
                                posterUrl = sObj.optString("posterUrl").takeIf { it.isNotBlank() && it != "null" },
                                overview = sObj.optString("overview").takeIf { it.isNotBlank() && it != "null" }
                            )
                        }
                    }
                    seasonDetails = map
                }
                json.optJSONObject("seasonEpisodeTitles")?.let { obj ->
                    val map = mutableMapOf<String, String>()
                    obj.keys().forEach { k -> map[k] = obj.getString(k) }
                    sEpTitles = map
                }
                json.optJSONObject("seasonEpisodeStills")?.let { obj ->
                    val map = mutableMapOf<String, String>()
                    obj.keys().forEach { k -> map[k] = obj.getString(k) }
                    sEpStills = map
                }
                
                videos = parseQuarkFiles(json.optJSONArray("cachedVideos"))
            }
        } catch (e: Exception) { e.printStackTrace() }

        // 新增字段（旧数据没有则为默认值，不报错、不丢旧字段）
        var seriesPath = ""
        var seasonByFid = mapOf<String, Int>()
        var seasonByName = mapOf<String, Int>()
        var scrapedAt = 0L
        var titleAttemptAt = 0L
        var gapAttempts = 0
        var tmdbId = 0
        var forcedSeason = 0
        var pendingVideos = emptyList<QuarkFile>()
        var pendingSignature = ""
        var pendingReason = ""
        var pendingAt = 0L
        var metadataAttemptSignature = ""
        var metadataAttemptAt = 0L
        var metadataAttemptSucceeded = false
        try {
            if (extraData.isNotBlank()) {
                val json = JSONObject(extraData)
                seriesPath = json.optString("seriesPath", "")
                scrapedAt = json.optLong("scrapedAt", 0L)
                titleAttemptAt = json.optLong("titleAttemptAt", 0L)
                gapAttempts = json.optInt("gapAttempts", 0)
                tmdbId = json.optInt("tmdbId", 0)
                forcedSeason = json.optInt("forcedSeason", 0)
                pendingVideos = parseQuarkFiles(json.optJSONArray("pendingVideos"))
                pendingSignature = json.optString("pendingSignature", "")
                pendingReason = json.optString("pendingReason", "")
                pendingAt = json.optLong("pendingAt", 0L)
                metadataAttemptSignature = json.optString("metadataAttemptSignature", "")
                metadataAttemptAt = json.optLong("metadataAttemptAt", 0L)
                metadataAttemptSucceeded = json.optBoolean("metadataAttemptSucceeded", false)
                json.optJSONObject("seasonOverrideByFid")?.let { obj ->
                    val map = mutableMapOf<String, Int>()
                    obj.keys().forEach { k -> map[k] = obj.optInt(k, 0) }
                    seasonByFid = map
                }
                json.optJSONObject("seasonOverrideByName")?.let { obj ->
                    val map = mutableMapOf<String, Int>()
                    obj.keys().forEach { k -> map[k] = obj.optInt(k, 0) }
                    seasonByName = map
                }
            }
        } catch (e: Exception) { e.printStackTrace() }

        return ScrapeCacheItem(
            title = title,
            category = category,
            posterUrl = posterUrl,
            backdropUrl = backdropUrl,
            overview = overview,
            rating = rating,
            seasonDetails = seasonDetails,
            episodeTitles = epTitles,
            episodeStills = epStills,
            seasonEpisodeTitles = sEpTitles,
            seasonEpisodeStills = sEpStills,
            groupName = groupName,
            isManuallyEdited = isManuallyEdited,
            fileListSignature = fileListSignature,
            cachedVideos = videos,
            seriesPath = seriesPath,
            seasonOverrideByFid = seasonByFid,
            seasonOverrideByName = seasonByName,
            scrapedAt = scrapedAt,
            titleAttemptAt = titleAttemptAt,
            gapAttempts = gapAttempts,
            tmdbId = tmdbId,
            forcedSeason = forcedSeason,
            pendingVideos = pendingVideos,
            pendingSignature = pendingSignature,
            pendingReason = pendingReason,
            pendingAt = pendingAt,
            metadataAttemptSignature = metadataAttemptSignature,
            metadataAttemptAt = metadataAttemptAt,
            metadataAttemptSucceeded = metadataAttemptSucceeded
        )
    }

    private fun parseQuarkFiles(arr: JSONArray?): List<QuarkFile> {
        if (arr == null) return emptyList()
        val list = mutableListOf<QuarkFile>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val parsedInfoObj = obj.optJSONObject("parsedInfo")
            val parsedInfo = if (parsedInfoObj != null) {
                ParsedVideoName(
                    title = parsedInfoObj.optString("title"),
                    season = parsedInfoObj.optInt("season", 1),
                    episode = parsedInfoObj.optInt("episode", 0),
                    year = parsedInfoObj.optInt("year", 0).takeIf { it > 0 },
                    isVideo = true
                )
            } else {
                null
            }
            val pathsArray = obj.optJSONArray("folderPath")
            val paths = mutableListOf<String>()
            if (pathsArray != null) {
                for (j in 0 until pathsArray.length()) paths.add(pathsArray.optString(j))
            }
            list.add(
                QuarkFile(
                    fid = obj.optString("fid"),
                    name = obj.optString("name"),
                    isFolder = obj.optBoolean("isFolder", false),
                    category = obj.optString("category"),
                    folderPath = paths,
                    parsedInfo = parsedInfo,
                    size = obj.optLong("size", 0L)
                )
            )
        }
        return list
    }

    private fun quarkFileToJson(file: QuarkFile): JSONObject = JSONObject().apply {
        put("fid", file.fid)
        put("name", file.name)
        put("isFolder", file.isFolder)
        put("size", file.size)
        put("category", file.category)
        put("folderPath", JSONArray().apply { file.folderPath.forEach { put(it) } })
        file.parsedInfo?.let { info ->
            put(
                "parsedInfo",
                JSONObject().apply {
                    put("title", info.title)
                    put("season", info.season)
                    put("episode", info.episode)
                    put("year", info.year ?: 0)
                }
            )
        }
    }

    private fun ScrapeCacheItem.toEntity(id: String): VideoScrapedEntity {
        val extraObj = JSONObject()
        try {
            val epTitlesObj = JSONObject()
            episodeTitles.forEach { (k, v) -> epTitlesObj.put(k.toString(), v) }
            extraObj.put("episodeTitles", epTitlesObj)

            val epStillsObj = JSONObject()
            episodeStills.forEach { (k, v) -> epStillsObj.put(k.toString(), v) }
            extraObj.put("episodeStills", epStillsObj)

            val seasonDetailsObj = JSONObject()
            seasonDetails.forEach { (k, v) ->
                seasonDetailsObj.put(k.toString(), JSONObject().apply {
                    put("posterUrl", v.posterUrl ?: "")
                    put("overview", v.overview ?: "")
                })
            }
            extraObj.put("seasonDetails", seasonDetailsObj)

            val sEpTitlesObj = JSONObject()
            seasonEpisodeTitles.forEach { (k, v) -> sEpTitlesObj.put(k, v) }
            extraObj.put("seasonEpisodeTitles", sEpTitlesObj)

            val sEpStillsObj = JSONObject()
            seasonEpisodeStills.forEach { (k, v) -> sEpStillsObj.put(k, v) }
            extraObj.put("seasonEpisodeStills", sEpStillsObj)

            extraObj.put("cachedVideos", JSONArray().apply {
                cachedVideos.forEach { put(quarkFileToJson(it)) }
            })
            extraObj.put("pendingVideos", JSONArray().apply {
                pendingVideos.forEach { put(quarkFileToJson(it)) }
            })

            // 新增字段（与旧字段并存，旧的读取方仍可用）
            extraObj.put("seriesPath", seriesPath)
            val byFidObj = JSONObject()
            seasonOverrideByFid.forEach { (k, v) -> byFidObj.put(k, v) }
            extraObj.put("seasonOverrideByFid", byFidObj)
            val byNameObj = JSONObject()
            seasonOverrideByName.forEach { (k, v) -> byNameObj.put(k, v) }
            extraObj.put("seasonOverrideByName", byNameObj)
            extraObj.put("scrapedAt", scrapedAt)
            if (titleAttemptAt > 0L) extraObj.put("titleAttemptAt", titleAttemptAt)
            extraObj.put("gapAttempts", gapAttempts)
            extraObj.put("tmdbId", tmdbId)
            if (forcedSeason > 0) extraObj.put("forcedSeason", forcedSeason)
            extraObj.put("pendingSignature", pendingSignature)
            extraObj.put("pendingReason", pendingReason)
            extraObj.put("pendingAt", pendingAt)
            extraObj.put("metadataAttemptSignature", metadataAttemptSignature)
            extraObj.put("metadataAttemptAt", metadataAttemptAt)
            extraObj.put("metadataAttemptSucceeded", metadataAttemptSucceeded)
        } catch (e: Exception) { e.printStackTrace() }

        return VideoScrapedEntity(
            id = id,
            title = title,
            category = category,
            posterUrl = posterUrl,
            backdropUrl = backdropUrl,
            overview = overview,
            rating = rating,
            groupName = groupName,
            isManuallyEdited = isManuallyEdited,
            fileListSignature = fileListSignature,
            extraData = extraObj.toString()
        )
    }

    fun saveSettings(cookie: String, tmdbKey: String, baseUrl: String) {
        val cleanCookie = cookie.replace("\n", "").replace("\r", "").trim()
        val cleanBaseUrl = baseUrl.removeSuffix("/").trim().ifBlank { "https://tmdbimg.quarkalist.xyz" }
        val oldCookie = videoSettingsRepository.quarkCookie
        val cookieChanged = cleanCookie != oldCookie
        val keyChanged = tmdbKey != videoSettingsRepository.tmdbApiKey
        val baseChanged = cleanBaseUrl != videoSettingsRepository.tmdbBaseUrl
        videoSettingsRepository.quarkCookie = cleanCookie
        videoSettingsRepository.tmdbApiKey = tmdbKey
        videoSettingsRepository.tmdbBaseUrl = cleanBaseUrl
        _uiState.update { it.copy(cookie = cleanCookie, tmdbApiKey = tmdbKey, tmdbBaseUrl = cleanBaseUrl) }
        android.util.Log.d(
            "SettingsSave",
            "cookieChanged=$cookieChanged keyChanged=$keyChanged baseChanged=$baseChanged refresh=$cookieChanged"
        )
        // 只有 Cookie 真变了才需要重拉网盘列表 + 整库重扫；
        // 只改 TMDB Key / 图片地址时仅落地字段，不发请求、不重扫。
        if (!cookieChanged) return
        fetchQuarkFiles("0")
        hasLoadedLibrary = false
        loadLibraryVideos()
    }

    fun saveBannerLogic(logic: String) {
        videoSettingsRepository.bannerLogic = logic
        _uiState.update { it.copy(bannerLogic = logic) }
    }

    fun saveCategoryOrder(order: String) {
        videoSettingsRepository.categoryOrder = order
        _uiState.update { it.copy(categoryOrder = order) }
    }

    fun loginWithCapturedCookie(capturedCookie: String) {
        if (capturedCookie.isBlank()) {
            videoSettingsRepository.quarkCookie = ""
            _uiState.update { it.copy(cookie = "", seriesList = emptyList(), fileList = emptyList()) }
            return
        }
        val cleanCookie = capturedCookie.replace("\n", "").replace("\r", "").trim()
        videoSettingsRepository.quarkCookie = cleanCookie
        _uiState.update { it.copy(cookie = cleanCookie) }
        fetchQuarkFiles("0")
        hasLoadedLibrary = false
        loadLibraryVideos()
    }

    fun toggleLibrary(fid: String, relativePath: String) {
        val current = _uiState.value.selectedLibraryFids.toMutableSet()
        // 祖先链：从根一路点进当前这一层经过的所有目录。只要链上任意一层是库根，
        // 当前这层就已经在库里了 —— 点它的子项只能是「排除」，不能再被当成新库根。
        // 以前的写法只看"直接父级是不是库根"，所以进到「镇魂街」后点「第二季」
        // 会被当成新增库，永远排除不掉季级目录。
        val ancestors = pathHistory.toList() + _uiState.value.currentFid
        val insideLibrary = ancestors.any { current.contains(it) }

        if (current.contains(fid)) {
            current.remove(fid)
            libraryNames.remove(fid)
            excludedFids.remove(fid)
            excludedPaths.remove(fid)
        } else if (excludedFids.contains(fid)) {
            excludedFids.remove(fid)
            excludedPaths.remove(fid)
        } else if (insideLibrary) {
            excludedFids.add(fid)
            if (relativePath.isNotBlank()) excludedPaths[fid] = relativePath
        } else {
            current.add(fid)
            libraryNames[fid] = relativePath
        }

        val saveString = current.joinToString(",") { f -> "$f:${libraryNames[f] ?: ""}" }
        videoSettingsRepository.libraryFids = saveString
        videoSettingsRepository.excludedLibraryFids = excludedFids.joinToString(",") { f ->
            val path = excludedPaths[f]
            if (path.isNullOrBlank()) f else "$f:$path"
        }

        _uiState.update { it.copy(selectedLibraryFids = current, excludedLibraryFids = excludedFids.toSet()) }
        hasLoadedLibrary = false
        if (_uiState.value.isLibraryMode) loadLibraryVideos()
    }

    /**
     * 老版本留下的脏状态：库根落在另一个库根子树里（比如「动漫」和「动漫/镇魂街/第四季」都被勾了）。
     * 这种重复库根会让同一批文件被扫两遍，界面上还显示成"勾选"。进到父级时顺手降级：
     * 只摘掉多余的库根，不写排除、不删缓存 —— 父级本来就会递归扫到它，剧集和进度都不受影响。
     */
    private fun demoteRedundantLibraryRoots(childFids: List<String>) {
        if (childFids.isEmpty()) return
        val current = _uiState.value.selectedLibraryFids.toMutableSet()
        var changed = false
        childFids.forEach { child ->
            // 已经被用户单独排除的子目录不要动：摘掉库根会把它变成纯排除项，剧集反而消失
            if (excludedFids.contains(child)) return@forEach
            if (current.remove(child)) {
                libraryNames.remove(child)
                changed = true
            }
        }
        if (!changed) return
        videoSettingsRepository.libraryFids = current.joinToString(",") { f -> "$f:${libraryNames[f] ?: ""}" }
        _uiState.update { it.copy(selectedLibraryFids = current) }
        hasLoadedLibrary = false
    }

    fun setMode(isLibraryMode: Boolean) {
        _uiState.update { it.copy(isLibraryMode = isLibraryMode) }
        if (isLibraryMode && !hasLoadedLibrary) loadLibraryVideos()
    }

    /**
     * 播放器退出后要恢复的详情页。
     *
     * 缓存管理直达播放时，导航栈里可能没有详情页；播放过程中个别返回/刷新回调也可能把
     * currentSeries 清空。用这个字段保留本次播放所属剧集，退出播放器时恢复。
     */
    private var lastDetailSeries: MediaSeries? = null

    fun isPlaybackActive(): Boolean = isPlaybackActive(_uiState.value)

    private fun isPlaybackActive(state: VideoUiState): Boolean {
        return state.playUrl != null || state.currentPlayFile != null || state.isDirectPlay
    }

    fun selectSeries(series: MediaSeries?) {
        if (series != null) {
            lastDetailSeries = series
        } else if (isPlaybackActive(_uiState.value)) {
            // 播放中不允许子页面的返回重组/刷新竞态把底层详情清空；否则播放器还在时全局播放层
            // 会因 currentSeries=null 被移除，返回后直接落到影视库首页。真正退出由 exitPlayer() 处理。
            android.util.Log.i(
                "VideoBackTrace",
                "ignore selectSeries(null) while playback is active",
                Throwable("selectSeriesNullTrace")
            )
            return
        } else {
            lastDetailSeries = null
        }
        _uiState.update { it.copy(currentSeries = series) }
        // P0：用户刚点开的这部排到补标题队首，缺标题就顺手补上（有 8 小时节流兜底，不会每次点都请求）
        series?.let {
            prioritizeTitleRefresh(it.id)
            startBackgroundTitleRefresh()
        }
    }

    /**
     * 全局播放器返回入口：先停止播放，再决定回详情页还是影视首页。
     * 一起看房间退出时按产品要求回首页；普通本地/在线播放保留或恢复所属剧详情。
     */
    fun exitPlayer(clearDetail: Boolean): MediaSeries? {
        val fallbackSeries = _uiState.value.currentSeries ?: lastDetailSeries
        stopPlaying()
        return if (clearDetail) {
            lastDetailSeries = null
            _uiState.update { it.copy(currentSeries = null) }
            null
        } else {
            val target = fallbackSeries ?: lastDetailSeries
            if (target != null) {
                lastDetailSeries = target
                _uiState.update { it.copy(currentSeries = target) }
                prioritizeTitleRefresh(target.id)
                startBackgroundTitleRefresh()
            }
            target
        }
    }

    fun onManualScanClick() {
        if (libraryScanRunning.get() || libraryScanJob?.isActive == true || _uiState.value.isScraping) {
            _scanMessages.tryEmit("正在同步中，请稍候")
            return
        }
        val now = System.currentTimeMillis()
        val sinceSuccess = now - lastLibraryScanSuccessAt
        if (lastLibraryScanSuccessAt > 0L && sinceSuccess in 0 until MANUAL_SCAN_SUCCESS_INTERVAL_MS) {
            val remainSeconds = ((MANUAL_SCAN_SUCCESS_INTERVAL_MS - sinceSuccess + 999L) / 1000L)
                .coerceAtLeast(1L)
            _scanMessages.tryEmit("刚刚已同步，${remainSeconds} 秒后可再次刷新")
            syncLog("manual scan throttled elapsed=$sinceSuccess")
            return
        }
        loadLibraryVideos(trigger = "manual")
    }

    fun loadLibraryVideos(trigger: String = "manual") {
        // 单飞：用原子门闩而不是只看 Job 状态——刷新按钮和回前台自动刷新可能在不同线程同时进来，
        // 只判 isActive 会两边都通过，扫描就并发跑两轮，把缺席计数和缓存写乱
        if (!libraryScanRunning.compareAndSet(false, true)) {
            syncLog("scan skip trigger=$trigger reason=already_running")
            return
        }
        val startedAt = System.currentTimeMillis()
        currentScanStartedAt = startedAt
        val cookie = _uiState.value.cookie
        val apiKey = _uiState.value.tmdbApiKey
        val libs = _uiState.value.selectedLibraryFids

        if (libs.isEmpty()) {
            _uiState.update { it.copy(seriesList = emptyList(), errorMsg = "请先勾选文件夹", isLoading = false, isScraping = false) }
            libraryScanRunning.set(false)
            syncLog("scan skip trigger=$trigger reason=no_library")
            return
        }
        syncLog("scan start trigger=$trigger libs=${libs.size} cached=${scrapedCache.size}")

        _uiState.update {
            it.copy(
                errorMsg = null,
                isLoading = true,
                syncMessage = null,
                scanDone = 0,
                // 先按“目录数 + 已知剧数”估一个分母：拉目录阶段也有进度可走，不会长时间停在 0
                scanTotal = (libs.size + scrapedCache.size).coerceAtLeast(libs.size),
                scanLabel = "",
                scanFinishedAt = 0L,
            )
        }
        if (io.legado.app.BuildConfig.TEST_HOOKS) {
            android.util.Log.d("LibScan", "start libs=${libs.size} cached=${scrapedCache.size}")
        }

        libraryScanJob = viewModelScope.launch {
            var scanSucceeded = false
            var addedEpisodeCount = 0
            var removedEpisodeCount = 0
            var fullScrapeCount = 0
            var incrementalScrapeCount = 0
            var gapRetryCount = 0
            var metadataBackoffCount = 0
            try {
                val allVideos = mutableListOf<QuarkFile>()
                val loadedOkFids = mutableSetOf<String>()
                withContext(Dispatchers.IO) {
                    libs.forEachIndexed { index, fid ->
                        val folderName = libraryNames[fid] ?: ""
                        val initialPath = if (folderName.isNotBlank()) folderName.split("/") else emptyList()
                        val sizeBefore = allVideos.size
                        val ok = fetchVideosRecursively(cookie, fid, initialPath, allVideos)
                        if (ok) loadedOkFids.add(fid)
                        else if (allVideos.size > sizeBefore) {
                            // 部分成功：仍算不可信，本轮不做删除判定
                        }
                        _uiState.update {
                            it.copy(
                                scanDone = index + 1,
                                scanLabel = folderName.ifBlank { "第 ${index + 1} 个文件夹" },
                            )
                        }
                    }
                }
                val uniqueVideos = allVideos.distinctBy { it.fid }

                // 🌟 核心修复：防空结果误清空缓存
                if (uniqueVideos.isEmpty() && scrapedCache.isNotEmpty()) {
                    syncLog("scan failed trigger=$trigger reason=empty_remote_files loadedOk=${loadedOkFids.size}/${libs.size}")
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isScraping = false,
                            errorMsg = "网络异常：未获取到文件，已保留本地缓存",
                            scanFinishedAt = System.currentTimeMillis(),
                        )
                    }
                    return@launch
                }

                val groupedSeries = aggregateToSeries(uniqueVideos)
                // 目录已经读完：分母改成“目录 + 实际剧数”，进度从这一格开始按剧推进
                _uiState.update {
                    it.copy(
                        scanTotal = (libs.size + groupedSeries.size).coerceAtLeast(1),
                        scanDone = libs.size,
                        scanLabel = if (groupedSeries.isEmpty()) "" else "整理剧集",
                    )
                }

                // ===== 旧缓存迁移：旧条目没有 seriesPath 时，用 cachedVideos 反推路径或按标题认领，
                // 认领后只补 seriesPath 字段，已刮的标题/海报/简介/手改标记全部保留，不触发重刮 =====
                if (scrapedCache.isNotEmpty()) {
                    val newIdSet = groupedSeries.map { it.id }.toSet()
                    scrapedCache.keys.filter { it !in newIdSet }.forEach { oldKey ->
                        val item = scrapedCache[oldKey] ?: return@forEach
                        val oldPath = if (item.seriesPath.isNotBlank()) item.seriesPath else seriesPathKeyOf(item.cachedVideos)
                        val target = groupedSeries.firstOrNull { s ->
                            val p = seriesPathKeyOf(s.videos)
                            (oldPath.isNotBlank() && p == oldPath) || s.title == item.title || s.title == oldKey
                        }
                        if (target != null && scrapedCache[target.id] == null) {
                            scrapedCache.remove(oldKey)
                            scrapedCache[target.id] = item.copy(
                                seriesPath = oldPath.ifBlank { seriesPathKeyOf(target.videos) }
                            )
                        }
                    }
                }

                val validIds = groupedSeries.map { it.id }.toSet()

                // ===== 删除判定：当轮先从界面隐藏，连续两轮仍缺失才清缓存和进度 =====
                // 目录读取失败时整轮跳过（宁可晚删，不可误删）
                var hiddenTitles: Set<String> = emptySet()
                var purgedSeries = 0
                if (LibrarySyncPolicy.canJudgeDeletion(libs.size, loadedOkFids.size)) {
                    val missMap = readMissMap()
                    var missChanged = false
                    var cacheChanged = false
                    val invalidIds = scrapedCache.keys.filter { it !in validIds }
                    val hidden = mutableSetOf<String>()
                    val excludedDirPaths = excludedPaths.values.toList()
                    invalidIds.forEach { id ->
                        val item = scrapedCache[id]
                        // 用户主动排除的目录不算「网盘删除」：不记缺席，也不清缓存和进度。
                        // 顺手清掉可能残留的缺席计数，取消排除后数据立刻回来、不用重刮。
                        val itemPath = item
                            ?.let { it.seriesPath.ifBlank { seriesPathKeyOf(it.cachedVideos) } }
                            .orEmpty()
                        if (LibrarySyncPolicy.isUnderExcludedPath(itemPath, excludedDirPaths)) {
                            if (missMap.remove(id) != null) missChanged = true
                            return@forEach
                        }
                        item?.title?.takeIf { it.isNotBlank() }?.let { hidden.add(it) }
                        val decision = LibrarySyncPolicy.onMissing(missMap[id] ?: 0)
                        missChanged = true
                        if (decision.purgeNow) {
                            missMap.remove(id)
                            item?.let { purgeSeriesData(it.title, it.cachedVideos.map { v -> v.fid }) }
                            scrapedCache.remove(id)
                            purgedSeries++
                            cacheChanged = true
                        } else {
                            missMap[id] = decision.missCount
                        }
                    }
                    validIds.forEach { id -> if (missMap.remove(id) != null) missChanged = true }
                    if (missChanged) writeMissMap(missMap)
                    if (cacheChanged) saveScrapedCache()
                    hiddenTitles = hidden
                    _uiState.update { it.copy(hiddenSeriesTitles = hiddenTitles) }
                }

                val tasks = mutableListOf<ScrapeTask>()

                val finalSeriesList = groupedSeries.mapIndexed { seriesIndex, baseSeries ->
                    _uiState.update {
                        it.copy(
                            scanDone = libs.size + seriesIndex,
                            scanLabel = baseSeries.title,
                        )
                    }
                    val pathKey = if (baseSeries.videos.isEmpty()) "" else seriesPathKeyOf(baseSeries.videos)
                    var cached = scrapedCache[baseSeries.id]

                    // 兼容老键：迁移后仍可能残留旧键，用路径/标题兜底认领
                    if (cached == null) {
                        val legacy = scrapedCache.entries.firstOrNull { (k, v) ->
                            val p = if (v.seriesPath.isNotBlank()) v.seriesPath else seriesPathKeyOf(v.cachedVideos)
                            (p.isNotBlank() && p == pathKey) || k == baseSeries.title || v.title == baseSeries.title
                        }
                        if (legacy != null) {
                            cached = legacy.value
                            scrapedCache.remove(legacy.key)
                            scrapedCache[baseSeries.id] = legacy.value
                        }
                    }

                    // 手动季号在扫描结果之上生效，且缓存里的 cachedVideos 也用它 → 不会被下次扫描覆盖
                    val videosFixed = applySeasonOverrides(baseSeries.videos, cached)
                    val series = baseSeries.copy(videos = videosFixed)
                    val fileSignature = buildSeriesFingerprint(videosFixed)

                    val decision = decideScrape(
                        cached = cached,
                        videos = videosFixed,
                        forceMetadataRetry = trigger == "manual"
                    )

                    // 集被删掉时，同步清掉对应的标题/剧照键，避免残留脏数据
                    var merged = cached
                    if (cached != null && decision.removedKeys.isNotEmpty()) {
                        val seasonTitles = cached.seasonEpisodeTitles.toMutableMap()
                        val seasonStills = cached.seasonEpisodeStills.toMutableMap()
                        val epTitles = cached.episodeTitles.toMutableMap()
                        val epStills = cached.episodeStills.toMutableMap()
                        decision.removedKeys.forEach { key ->
                            seasonTitles.remove(key)
                            seasonStills.remove(key)
                            val epNum = key.substringAfter("_").toIntOrNull()
                            if (epNum != null) {
                                epTitles.remove(epNum)
                                epStills.remove(epNum)
                            }
                        }
                        merged = cached.copy(
                            seasonEpisodeTitles = seasonTitles,
                            seasonEpisodeStills = seasonStills,
                            episodeTitles = epTitles,
                            episodeStills = epStills
                        )
                    }

                    val resultSeries = if (merged != null) {
                        series.copy(
                            title = merged.title, category = merged.category, posterUrl = merged.posterUrl,
                            backdropUrl = merged.backdropUrl, overview = merged.overview, rating = merged.rating,
                            seasonDetails = merged.seasonDetails, episodeTitles = merged.episodeTitles,
                            episodeStills = merged.episodeStills, seasonEpisodeTitles = merged.seasonEpisodeTitles,
                            seasonEpisodeStills = merged.seasonEpisodeStills,
                            // 分组名以本轮目录结构算出来的为准：老缓存里存的是早期命名下的 null，
                            // 若继续用缓存值覆盖，这些剧永远进不了「系列其他影片」。其余字段仍按缓存，不动。
                            groupName = series.groupName ?: merged.groupName,
                            isManuallyEdited = merged.isManuallyEdited
                        )
                    } else series

                    removedEpisodeCount += decision.removedKeys.size
                    when (decision.mode) {
                        2 -> {
                            tasks.add(ScrapeTask(series, true, gapRetry = decision.gapRetry))
                            addedEpisodeCount += decision.addedKeys.size
                            if (decision.gapRetry) gapRetryCount++ else fullScrapeCount++
                        }
                        1 -> {
                            tasks.add(ScrapeTask(series, false, decision.addedKeys))
                            addedEpisodeCount += decision.addedKeys.size
                            incrementalScrapeCount++
                        }
                        MODE_METADATA_BACKOFF -> metadataBackoffCount++
                        else -> Unit
                    }

                    val metadataCarry = merged ?: ScrapeCacheItem(
                        title = resultSeries.title, category = resultSeries.category,
                        posterUrl = null, backdropUrl = null, overview = null, rating = null,
                        groupName = resultSeries.groupName, isManuallyEdited = false
                    )
                    val pendingReason = when (decision.mode) {
                        MODE_METADATA_BACKOFF -> "metadata_backoff"
                        else -> when {
                            decision.gapRetry -> "gap_retry"
                            decision.addedKeys.isNotEmpty() -> "episodes_changed"
                            decision.mode == 2 -> "full_scrape"
                            decision.mode == 1 -> "incremental"
                            else -> ""
                        }
                    }
                    // 指纹内部已排序，不能再用 List 顺序比较；网盘返回顺序变化不算文件集变化。
                    val samePendingSnapshot = metadataCarry.pendingSignature == fileSignature &&
                        metadataCarry.pendingReason == pendingReason
                    val pendingAt = if (samePendingSnapshot && metadataCarry.pendingAt > 0L) {
                        metadataCarry.pendingAt
                    } else {
                        System.currentTimeMillis()
                    }

                    scrapedCache[baseSeries.id] = if (decision.mode == 0) {
                        // 本轮不需要刮削：直接把当前文件集落盘（下次只按增量判断，不再全量比对）。
                        // 删除集的标题/剧照已在上面从 merged 中清掉，同时清掉可能残留的 pending。
                        metadataCarry.copy(
                            seriesPath = pathKey,
                            // 同样用实时分组名落盘：下一轮不用再靠"实时覆盖"救，存量数据自然自愈
                            groupName = resultSeries.groupName,
                            fileListSignature = fileSignature,
                            cachedVideos = videosFixed,
                            pendingVideos = emptyList(),
                            pendingSignature = "",
                            pendingReason = "",
                            pendingAt = 0L
                        )
                    } else {
                        // 有 TMDB 任务或失败退避时：旧海报/标题/手动映射原样保留，同时把本轮网盘文件列表
                        // 单独写入 pending*。不能提前覆盖 cachedVideos，否则失败后会被判定为“无变化”，
                        // 丢失新增集的快速重试机会；刮削成功后才把 pending 转正并清空。
                        // 文件签名和原因没变时保留首次 pendingAt，避免每次扫描都把整表时间戳刷新成“有变化”。
                        metadataCarry.copy(
                            seriesPath = pathKey,
                            groupName = resultSeries.groupName,
                            pendingVideos = videosFixed,
                            pendingSignature = fileSignature,
                            pendingReason = pendingReason,
                            pendingAt = pendingAt
                        )
                    }

                    resultSeries
                }.sortedWith(compareBy(pinyinCollator) { it.title })
                    .map { alignTitlesFromCache(it) }

                // 新增集/文件变化优先于低频缺标题重试；用户刚打开的剧再提到最前。
                tasks.sortWith(
                    compareBy<ScrapeTask> { if (it.gapRetry) 1 else 0 }
                        .thenBy { if (titleRefreshPriority.contains(it.series.id)) 0 else 1 }
                        .thenByDescending { it.newEpisodeKeys.size }
                        .thenBy { it.series.title }
                )

                // 请求 TMDB 前先把本轮网盘列表和旧元数据落盘；TMDB 失败不会清空旧海报/标题。
                withContext(Dispatchers.IO) { persistScrapedCache() }
                scanSucceeded = true

                _uiState.update {
                    it.copy(
                        seriesList = finalSeriesList,
                        scanDone = (libs.size + finalSeriesList.size).coerceAtLeast(1),
                        scanTotal = (libs.size + finalSeriesList.size).coerceAtLeast(1),
                        scanLabel = "",
                        scanFinishedAt = System.currentTimeMillis(),
                    )
                }
                // 影视库是"在用"的唯一权威来源
                
                val syncMsg = when {
                    hiddenTitles.isNotEmpty() -> "已同步：" + hiddenTitles.size + " 部已从网盘删除" +
                        if (purgedSeries > 0) "，已清理 $purgedSeries 部" else "，再刷新一次后清理"
                    tasks.isNotEmpty() -> "已同步：${tasks.size} 部有变化，正在刮削"
                    else -> "已同步，内容无变化"
                }
                if (io.legado.app.BuildConfig.TEST_HOOKS) {
                    android.util.Log.d(
                        "LibScan",
                        "end series=${finalSeriesList.size} videos=${uniqueVideos.size} hidden=${hiddenTitles.size} " +
                            "purged=$purgedSeries tasks=${tasks.size} msg=$syncMsg"
                    )
                }
                syncLog(
                    "scan success trigger=$trigger series=${finalSeriesList.size} videos=${uniqueVideos.size} " +
                        "added=$addedEpisodeCount removed=$removedEpisodeCount full=$fullScrapeCount " +
                        "incremental=$incrementalScrapeCount gapRetry=$gapRetryCount " +
                        "metadataBackoff=$metadataBackoffCount tasks=${tasks.size}"
                )

                if (apiKey.isNotBlank() && tasks.isNotEmpty()) {
                    _uiState.update { it.copy(isScraping = true, syncMessage = syncMsg) }
                    scrapeSeriesPosters(tasks, apiKey, _uiState.value.tmdbBaseUrl)
                } else {
                    hasLoadedLibrary = true
                    _uiState.update { it.copy(isLoading = false, isScraping = false, syncMessage = syncMsg) }
                    handlePendingPlayRequest()
                    saveScrapedCache() 
                }

            } catch (e: Exception) {
                syncLog("scan failed trigger=$trigger error=${e.javaClass.simpleName}:${e.message}")
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isScraping = false,
                        errorMsg = "扫描异常: ${e.message}",
                        scanFinishedAt = System.currentTimeMillis(),
                    )
                }
            } finally {
                val finishedAt = System.currentTimeMillis()
                lastLibraryScanAttemptAt = finishedAt
                if (scanSucceeded) {
                    lastLibraryScanSuccessAt = finishedAt
                } else {
                    lastLibraryScanFailureAt = finishedAt
                }
                libraryScanRunning.set(false)
            }
        }
    }

    /**
     * 回到前台时的静默同步。
     *
     * 成功扫描后 30 秒内不重复拉网盘；失败/Cookie/网络异常只走 15 秒短退避，
     * 不写入成功时间，避免一次失败后仍被 5 分钟限频压住。已有扫描在跑时直接跳过。
     */
    fun refreshLibraryIfStale(
        successIntervalMs: Long = FOREGROUND_SCAN_SUCCESS_INTERVAL_MS,
        failureRetryIntervalMs: Long = FOREGROUND_SCAN_FAILURE_RETRY_INTERVAL_MS
    ) {
        if (libraryScanJob?.isActive == true) {
            syncLog("resume skip reason=job_active")
            return
        }
        if (libraryScanRunning.get()) {
            syncLog("resume skip reason=scan_running")
            return
        }
        if (_uiState.value.isScraping) {
            syncLog("resume skip reason=metadata_running")
            return
        }
        if (_uiState.value.selectedLibraryFids.isEmpty()) return
        val now = System.currentTimeMillis()
        val hasFailureAfterSuccess = lastLibraryScanFailureAt > lastLibraryScanSuccessAt
        if (hasFailureAfterSuccess) {
            if (lastLibraryScanFailureAt > 0L && now - lastLibraryScanFailureAt < failureRetryIntervalMs) {
                syncLog("resume skip reason=failure_backoff elapsed=${now - lastLibraryScanFailureAt}")
                return
            }
        } else if (lastLibraryScanSuccessAt > 0L && now - lastLibraryScanSuccessAt < successIntervalMs) {
            syncLog("resume skip reason=success_throttle elapsed=${now - lastLibraryScanSuccessAt}")
            return
        }
        syncLog("resume trigger scan")
        loadLibraryVideos(trigger = "on_resume")
    }

    private fun aggregateToSeries(videos: List<QuarkFile>): List<MediaSeries> {
        val seriesMap = mutableMapOf<String, MediaSeries>()
        val categoryMap = mapOf(
            "电视剧" to "剧集", "剧集" to "剧集",
            "动漫" to "动漫", "动画" to "动漫",
            "电影" to "电影", "纪录片" to "纪录片", "综艺" to "综艺"
        )
        val excludeFolders = categoryMap.keys + setOf("未观看", "已观看", "其他", "未分类")

        for (v in videos) {
            val parsed = v.parsedInfo ?: continue
            var finalCategory = "未分类"
            for (pathNode in v.folderPath) {
                if (categoryMap.containsKey(pathNode)) {
                    finalCategory = categoryMap[pathNode]!!
                    break
                }
            }

            val meaningfulPaths = v.folderPath.filter { !excludeFolders.contains(it) }
            var baseTitle = ""
            var groupName: String? = null
            var folderSeason: Int? = null

            if (meaningfulPaths.isNotEmpty()) {
                var lastPath = meaningfulPaths.last()
                val lastPathIsDigits = lastPath.matches(Regex("^\\d+$"))
                if (lastPathIsDigits && meaningfulPaths.size >= 2) {
                    lastPath = meaningfulPaths[meaningfulPaths.size - 2]
                }
                val parentPath = if (meaningfulPaths.size >= 2) meaningfulPaths[meaningfulPaths.size - 2] else null
                val strictSeason = VideoFileNameParser.isSeasonFolder(lastPath)
                // 顶层分类（库根最外层，比如「动漫」）这一级永远不当季目录，
                // 否则「/动漫/葬送的芙莉莲 第二季」会被归成「动漫 第2季」，整库混成一个系列
                val parentIsTopLevel = parentPath != null && parentPath == meaningfulPaths.first()
                // 宽松季识别：/镇魂街/镇魂街 S1(2016) 4K 这种季标记裹在剧名里的目录，
                // 也要能和「第一季」那种干净命名归到同一部剧
                val looseSeason = if (strictSeason || lastPathIsDigits || parentIsTopLevel) {
                    null
                } else {
                    VideoFileNameParser.seasonMarkerOf(lastPath)
                }

                if (strictSeason) {
                    folderSeason = parseSeasonFromFolder(lastPath)
                    val seasonStr = lastPath
                    baseTitle = parentPath ?: lastPath
                    groupName = baseTitle
                    baseTitle = "$baseTitle $seasonStr"
                } else if (looseSeason != null && parentPath != null && !parentIsTopLevel) {
                    folderSeason = looseSeason
                    groupName = parentPath
                    baseTitle = "$parentPath 第${looseSeason}季"
                } else {
                    baseTitle = lastPath
                    if (parentPath != null && VideoFileNameParser.isSeasonFolder(parentPath)) {
                        val seasonStr = parentPath
                        folderSeason = parseSeasonFromFolder(seasonStr)
                        groupName = baseTitle
                        baseTitle = "$baseTitle $seasonStr"
                    }
                }
            } else {
                baseTitle = parsed.title
            }

            if (baseTitle.isBlank() || baseTitle == "未知影视") baseTitle = parsed.title

            val key = baseTitle
            val finalParsedInfo = parsed.copy(season = folderSeason ?: 1)
            val updatedV = v.copy(parsedInfo = finalParsedInfo)

            if (seriesMap.containsKey(key)) {
                val exist = seriesMap[key]!!
                val combinedVideos = (exist.videos + updatedV).sortedWith(
                    compareBy<QuarkFile> { it.parsedInfo?.season ?: 1 }
                        .thenBy { it.parsedInfo?.episode ?: 0 }
                        .thenBy { it.name }
                )
                seriesMap[key] = exist.copy(videos = combinedVideos)
            } else {
                seriesMap[key] = MediaSeries(
                    id = key, title = baseTitle, originalParsedTitle = baseTitle,
                    year = parsed.year, category = finalCategory, videos = listOf(updatedV),
                    groupName = groupName
                )
            }
        }
        // 身份主键：剧目录相对路径 + 原分组名（路径稳定、不受网盘命名随意影响；改分组逻辑与以前完全一致）
        return seriesMap.values.map { s ->
            val path = seriesPathKeyOf(s.videos)
            s.copy(id = cacheKeyOf(path, s.title))
        }.sortedWith(compareBy(pinyinCollator) { it.title })
    }

    private fun parseSeasonFromFolder(folderName: String): Int? {
        val cnMatch = Regex("第([0-9一二三四五六七八九十]+)季").find(folderName)
        if (cnMatch != null) {
            val sStr = cnMatch.groupValues[1]
            return when(sStr) {
                "一" -> 1; "二" -> 2; "三" -> 3; "四" -> 4; "五" -> 5
                "六" -> 6; "七" -> 7; "八" -> 8; "九" -> 9; "十" -> 10
                else -> sStr.toIntOrNull()
            }
        }
        val enMatch = Regex("(?i)season\\s*(\\d+)").find(folderName) ?: Regex("(?i)^s(\\d{1,2})$").find(folderName)
        return enMatch?.groupValues?.get(1)?.toIntOrNull()
    }

    /** 返回是否"完整读取成功"；失败会被上层用来跳过本轮删除判定，避免网盘抖动误删 */
    private suspend fun fetchVideosRecursively(
        cookie: String, parentFid: String, currentPath: List<String>, resultList: MutableList<QuarkFile>
    ): Boolean = withContext(Dispatchers.IO) {
        var allOk = true
        var page = 1
        var hasMore = true
        while (hasMore) {
            val url = "https://drive-pc.quark.cn/1/clouddrive/file/sort?pr=ucpro&fr=pc&uc_param_str=&pdir_fid=$parentFid&_page=$page&_size=100&_sort=file_type:asc,updated_at:desc"
            val request = Request.Builder().url(url).header("Cookie", cookie).header("User-Agent", "Mozilla/5.0").build()
            try {
                client.newCall(request).execute().use { response ->
                    updateCookieFromResponse(response.headers)

                    val body = response.body?.string()
                    if (!body.isNullOrBlank()) {
                        val json = JSONObject(body)
                        if (json.optInt("code", -1) == 0) {
                            val list = json.optJSONObject("data")?.optJSONArray("list")
                            if (list != null) {
                                for (i in 0 until list.length()) {
                                    val item = list.getJSONObject(i)
                                    val fileName = item.optString("file_name")
                                    val fileFid = item.optString("fid")
                                    val isFolder = item.optBoolean("dir", false)
                                    val size = item.optLong("size", 0L)
                                    if (isFolder) {
                                        if (!excludedFids.contains(fileFid)) {
                                            val childOk = fetchVideosRecursively(cookie, fileFid, currentPath + fileName, resultList)
                                            if (!childOk) allOk = false
                                        }
                                    } else {
                                        val parsed = VideoFileNameParser.parse(fileName, currentPath.lastOrNull())
                                        if (parsed.isVideo) {
                                            resultList.add(QuarkFile(fileFid, fileName, false, "未分类", currentPath, parsed, size))
                                        }
                                    }
                                }
                                if (list.length() < 100) {
                                    hasMore = false
                                } else {
                                    page++
                                }
                            } else {
                                hasMore = false
                            }
                        } else {
                            allOk = false
                            hasMore = false
                        }
                    } else {
                        allOk = false
                        hasMore = false
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                allOk = false
                hasMore = false
            }
        }
        allOk
    }

    private fun scrapeSeriesPosters(tasks: List<ScrapeTask>, apiKey: String, baseUrl: String) {
        viewModelScope.launch(Dispatchers.IO) {
            syncLog(
                "tmdb tasks start count=${tasks.size} full=${tasks.count { it.full }} " +
                    "gap=${tasks.count { it.gapRetry }} incremental=${tasks.count { !it.full }}"
            )
            val scrapedList = tasks.map { task ->
                tmdbSemaphore.withPermit {
                    val series = task.series
                    // 分组名有值就直接用（天然不带后缀）；万一没识别出来，标题里会带
                    // 「第1季 / S1(2016) 4K」这类尾巴，拿去搜 TMDB 必然搜不到，统一剥成核心剧名再搜。
                    // 剥完只剩「TV版 / 合集 / 电影」这种通用词时，再补一条"上一层目录名"兜底。
                    val queries = queryCandidates(
                        series.originalParsedTitle, series.groupName, series.videos
                    )
                    val searchTitle = queries.first()

                    val match = queries.firstNotNullOfOrNull { query ->
                        searchTmdbForSeries(
                            query, series.year, series.videos.size, apiKey, baseUrl,
                            TmdbMatchScorer.expectedTypeOf(series.category)
                        )
                    }
                    if (match != null) {
                        syncLog(
                            "tmdb hit seriesId=${series.id} tmdbId=${match.id} full=${task.full} " +
                                "gapRetry=${task.gapRetry} newKeys=${task.newEpisodeKeys.size}"
                        )
                        // 标题 = TMDB 原名 + 目录的季后缀（" 第一季"）；后缀没了就只用原名
                        var finalTitle = VideoSeasonTitle.withSeasonSuffix(
                            baseTitle = match.title,
                            originalTitle = series.originalParsedTitle,
                            groupName = series.groupName
                        )
                        if (finalTitle.matches(Regex("^[a-zA-Z0-9\\s\\p{Punct}]+$")) && searchTitle.any { it.code > 127 }) finalTitle = searchTitle
                        
                        var finalCategory = series.category
                        if (finalCategory == "未分类") {
                            finalCategory = when {
                                match.mediaType == "movie" -> "电影"
                                match.genreIds.contains(16) -> "动漫"
                                match.mediaType == "tv" -> "剧集"
                                else -> "未分类"
                            }
                        }
                        
                        val epTitles = mutableMapOf<Int, String>()
                        val epStills = mutableMapOf<Int, String>()
                        val seasonDetails = mutableMapOf<Int, SeasonDetail>()
                        val sEpTitles = mutableMapOf<String, String>()
                        val sEpStills = mutableMapOf<String, String>()

                        val oldCached = scrapedCache[series.id]
                        if (oldCached != null) {
                            epTitles.putAll(oldCached.episodeTitles)
                            epStills.putAll(oldCached.episodeStills)
                            seasonDetails.putAll(oldCached.seasonDetails)
                            sEpTitles.putAll(oldCached.seasonEpisodeTitles)
                            sEpStills.putAll(oldCached.seasonEpisodeStills)
                        }

                        if (match.mediaType != "movie") {
                            // 盘上集号 → TMDB 季集号，先算清楚再抓。
                            // 旧逻辑直接把盘上解析出的季号当 TMDB 季号去抓，抓到什么键就写什么键，
                            // 一旦「目录没写季号但 TMDB 分了季」或「盘上集号不从 1 起」，整部就会错位。
                            val diskEpisodes = series.videos.mapNotNull { v ->
                                val ep = episodeOf(v)
                                if (ep > 0) DiskEpisode(seasonOf(v), ep) else null
                            }
                            val diskSeasonCount = diskEpisodes.map { it.season }.distinct().size
                            val tvSeasons = fetchTvSeasons(match.id, apiKey, baseUrl)
                            val plan = if (tvSeasons.isEmpty()) null else SeasonMappingPlanner.plan(
                                diskEpisodes, tvSeasons, oldCached?.forcedSeason ?: 0
                            )
                            if (plan != null && plan.mapping.isNotEmpty()) {
                                // 整部重刮处理全部集；增量只处理这次新增的集
                                val targets = if (task.full) plan.mapping
                                else plan.mapping.filterKeys {
                                    task.newEpisodeKeys.contains("${it.season}_${it.episode}")
                                }
                                val loaded = mutableMapOf<Int, Triple<SeasonDetail, Map<String, String>, Map<String, String>>?>()
                                targets.entries.groupBy { it.value.first }.forEach { (tmdbSeason, entries) ->
                                    val detail = loaded.getOrPut(tmdbSeason) {
                                        fetchSeasonDetail(match.id, tmdbSeason, apiKey, baseUrl)
                                    } ?: return@forEach
                                    seasonDetails[tmdbSeason] = detail.first
                                    entries.forEach { entry ->
                                        val diskKey = "${entry.key.season}_${entry.key.episode}"
                                        val tmdbKey = "${entry.value.first}_${entry.value.second}"
                                        detail.second[tmdbKey]?.takeIf { EpisodeTitlePlaceholder.hasTitle(it) }?.let { sEpTitles[diskKey] = it }
                                        detail.third[tmdbKey]?.takeIf { it.isNotBlank() }?.let { sEpStills[diskKey] = it }
                                        // 旧字段（按集号）只在整部剧只有一个季时写，避免多季串标题
                                        if (diskSeasonCount <= 1) {
                                            detail.second[tmdbKey]?.takeIf { EpisodeTitlePlaceholder.hasTitle(it) }?.let { epTitles[entry.key.episode] = it }
                                            detail.third[tmdbKey]?.takeIf { it.isNotBlank() }?.let { epStills[entry.key.episode] = it }
                                        }
                                    }
                                }
                            } else if (plan == null) {
                                // 拿不到 TMDB 季清单（没网/接口失败）：退回旧的按季直抓，保住现有能力
                                val allSeasons = series.videos.map { seasonOf(it) }.distinct().sorted()
                                val targetSeasons = if (task.full) {
                                    if (allSeasons.isEmpty()) listOf(1) else allSeasons
                                } else {
                                    task.newEpisodeKeys.mapNotNull { it.substringBefore("_").toIntOrNull() }
                                        .distinct().sorted().ifEmpty { allSeasons }
                                }
                                for (season in targetSeasons) {
                                    val detail = fetchSeasonDetail(match.id, season, apiKey, baseUrl)
                                    if (detail != null) {
                                        seasonDetails[season] = detail.first
                                        if (task.full) {
                                            sEpTitles.putAll(detail.second)
                                            sEpStills.putAll(detail.third)
                                        } else {
                                            // 增量：只补新增集，已刮过的集标题一个都不重写
                                            detail.second.forEach { (k, v) -> if (task.newEpisodeKeys.contains(k)) sEpTitles[k] = v }
                                            detail.third.forEach { (k, v) -> if (task.newEpisodeKeys.contains(k)) sEpStills[k] = v }
                                        }
                                        // 旧字段（按集号）只在"整部剧只有一个季"时才写，避免多季串标题
                                        if (allSeasons.size <= 1) {
                                            detail.second.forEach { (k, v) ->
                                                val epNum = k.substringAfter("_").toIntOrNull()
                                                if (epNum != null && (task.full || task.newEpisodeKeys.contains(k))) epTitles[epNum] = v
                                            }
                                            detail.third.forEach { (k, v) ->
                                                val epNum = k.substringAfter("_").toIntOrNull()
                                                if (epNum != null && (task.full || task.newEpisodeKeys.contains(k))) epStills[epNum] = v
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 写盘前清掉"错季占位"孤儿键（同集号在别的季已有真标题），
                        // 否则季号哪天被重识别，界面就会当场显示成「第 219 集」
                        val cleanedSEpTitles = EpisodeTitlePlaceholder.dropStalePlaceholderKeys(sEpTitles)
                        sEpTitles.clear()
                        sEpTitles.putAll(cleanedSEpTitles)

                        val isEdited = oldCached?.isManuallyEdited ?: false

                        val newSeries = if (task.full) {
                            series.copy(
                                title = if (isEdited) oldCached!!.title else finalTitle,
                                category = if (isEdited) oldCached!!.category else finalCategory,
                                posterUrl = if (isEdited) oldCached!!.posterUrl else match.posterUrl,
                                backdropUrl = if (isEdited) oldCached!!.backdropUrl else match.backdropUrl,
                                overview = if (isEdited) oldCached!!.overview else match.overview,
                                rating = if (isEdited) oldCached!!.rating else match.rating,
                                seasonDetails = seasonDetails, episodeTitles = epTitles, episodeStills = epStills,
                                seasonEpisodeTitles = sEpTitles, seasonEpisodeStills = sEpStills
                            )
                        } else {
                            // 增量：剧级字段（标题/分类/海报/背景/简介/评分）一律不动，只把新集补上
                            series.copy(
                                title = oldCached?.title ?: series.title,
                                category = oldCached?.category ?: series.category,
                                posterUrl = oldCached?.posterUrl ?: series.posterUrl,
                                backdropUrl = oldCached?.backdropUrl ?: series.backdropUrl,
                                overview = oldCached?.overview ?: series.overview,
                                rating = oldCached?.rating ?: series.rating,
                                seasonDetails = seasonDetails, episodeTitles = epTitles, episodeStills = epStills,
                                seasonEpisodeTitles = sEpTitles, seasonEpisodeStills = sEpStills
                            )
                        }

                        val successSignature = buildSeriesFingerprint(newSeries.videos)
                        scrapedCache[series.id] = ScrapeCacheItem(
                            title = newSeries.title, category = newSeries.category, posterUrl = newSeries.posterUrl,
                            backdropUrl = newSeries.backdropUrl, overview = newSeries.overview, rating = newSeries.rating,
                            seasonDetails = newSeries.seasonDetails, episodeTitles = newSeries.episodeTitles,
                            episodeStills = newSeries.episodeStills, seasonEpisodeTitles = newSeries.seasonEpisodeTitles,
                            seasonEpisodeStills = newSeries.seasonEpisodeStills, groupName = newSeries.groupName,
                            isManuallyEdited = isEdited,
                            fileListSignature = successSignature,
                            cachedVideos = newSeries.videos,
                            seriesPath = oldCached?.seriesPath ?: series.id.substringBeforeLast("#", ""),
                            seasonOverrideByFid = oldCached?.seasonOverrideByFid ?: emptyMap(),
                            seasonOverrideByName = oldCached?.seasonOverrideByName ?: emptyMap(),
                            scrapedAt = System.currentTimeMillis(),
                            // 整部重刮本身就是一次补标题尝试，两个时间一起记：补标题的节流只看 titleAttemptAt
                            titleAttemptAt = System.currentTimeMillis(),
                            pendingVideos = emptyList(),
                            pendingSignature = "",
                            pendingReason = "",
                            pendingAt = 0L,
                            metadataAttemptSignature = successSignature,
                            metadataAttemptAt = System.currentTimeMillis(),
                            metadataAttemptSucceeded = true,
                            // 补缺口重试：这轮还缺就 +1（搜不到 TMDB 也算一次，防止无限重试）；
                            // 新增集/换片源引起的整部重刮则重新计数
                            gapAttempts = when {
                                task.gapRetry -> (oldCached?.gapAttempts ?: 0) + 1
                                hasTitleGap(newSeries.videos, newSeries.seasonEpisodeTitles, newSeries.episodeTitles) ->
                                    (oldCached?.gapAttempts ?: 0) + 1
                                else -> 0
                            },
                            // 记住命中的 TMDB id：后台补标题时直接用它请求季详情，省掉一次搜索
                            tmdbId = match.id,
                            // 手选季号是用户意图，重刮不能把它冲掉，否则新增集又会被打回第 1 季
                            forcedSeason = oldCached?.forcedSeason ?: 0
                        )
                        newSeries
                    } else {
                        syncLog(
                            "tmdb miss seriesId=${series.id} full=${task.full} " +
                                "gapRetry=${task.gapRetry} preserveOldMetadata=true"
                        )
                        val oldCached = scrapedCache[series.id]
                        val missSignature = buildSeriesFingerprint(series.videos)
                        val missAt = System.currentTimeMillis()
                        if (oldCached == null) {
                            scrapedCache[series.id] = ScrapeCacheItem(
                                title = series.title, category = series.category, posterUrl = null, backdropUrl = null,
                                overview = null, rating = null, groupName = series.groupName,
                                isManuallyEdited = false,
                                fileListSignature = missSignature,
                                cachedVideos = series.videos,
                                seriesPath = series.id.substringBeforeLast("#", ""),
                                metadataAttemptSignature = missSignature,
                                metadataAttemptAt = missAt,
                                metadataAttemptSucceeded = false
                            )
                        }
                        // 没搜到 TMDB（或没配 API key）时不能把旧标题丢掉：沿用手上缓存的标题/海报，避免整部剧变没标题
                        oldCached?.let { c ->
                            scrapedCache[series.id] = c.copy(
                                metadataAttemptSignature = missSignature,
                                metadataAttemptAt = missAt,
                                metadataAttemptSucceeded = false,
                                // 补缺口重试但没搜到也要计数，否则会每 12 小时无限重试
                                scrapedAt = if (task.gapRetry) missAt else c.scrapedAt,
                                titleAttemptAt = if (task.gapRetry) missAt else c.titleAttemptAt,
                                gapAttempts = if (task.gapRetry) c.gapAttempts + 1 else c.gapAttempts
                            )
                            series.copy(
                                title = c.title, category = c.category, posterUrl = c.posterUrl,
                                backdropUrl = c.backdropUrl, overview = c.overview, rating = c.rating,
                                seasonDetails = c.seasonDetails,
                                episodeTitles = c.episodeTitles, episodeStills = c.episodeStills,
                                seasonEpisodeTitles = c.seasonEpisodeTitles,
                                seasonEpisodeStills = c.seasonEpisodeStills
                            )
                        } ?: series
                    }
                }
            }

            syncLog("tmdb tasks finished processed=${scrapedList.size}")
            saveScrapedCache()

            withContext(Dispatchers.Main) {
                // 收尾时 seriesList 可能是扫描开始那一刻的旧快照，直接覆盖会把刚补上的标题冲掉，
                // 统一走 alignTitlesFromCache 以缓存为准（被覆盖过一次，踩得很清楚）
                val currentList = _uiState.value.seriesList.map { old ->
                    alignTitlesFromCache(scrapedList.find { it.id == old.id } ?: old)
                }.sortedWith(compareBy(pinyinCollator) { it.title })
                
                val oldCurrent = _uiState.value.currentSeries
                val newCurrent = if (oldCurrent != null) {
                    currentList.find { it.id == oldCurrent.id } 
                        ?: currentList.find { it.title == oldCurrent.title }
                        ?: oldCurrent
                } else null

                hasLoadedLibrary = true
                _uiState.update { it.copy(
                    isLoading = false,
                    isScraping = false,
                    seriesList = currentList,
                    currentSeries = newCurrent,
                    syncMessage = "已同步：${scrapedList.size} 部海报已更新",
                ) }
                
                handlePendingPlayRequest()
            }
        }
    }

    private fun searchTmdbWithFallback(
        title: String,
        year: Int?,
        apiKey: String,
        baseUrl: String,
        tvOnly: Boolean = false,
        expectedType: ExpectedType = ExpectedType.UNKNOWN
    ): TmdbSearchResult? {
        val languages = listOf("zh-CN", "zh-SG", "en-US")
        for (lang in languages) {
            val result = searchTmdb(title, year, apiKey, baseUrl, lang, tvOnly, expectedType)
            if (result != null) return result
        }
        return null
    }

    /**
     * 剧集搜索：盘上有多集的剧先按 tv 端点搜。
     *
     * 原因：multi 搜索里同名的剧场版电影常常排在正片前面（"斗破苍穹"先命中"斗破苍穹剧场版：双帝之战"），
     * 旧逻辑按标题相关度打分，两个都满分，取到第一个电影 → 后面因为 mediaType=movie 跳过所有集标题，
     * 219 集的剧一集都补不上。tv 端点不会返回电影，从源头上避免这种劫持。
     */
    private fun searchTmdbForSeries(
        title: String,
        year: Int?,
        episodeCount: Int,
        apiKey: String,
        baseUrl: String,
        expectedType: ExpectedType = ExpectedType.UNKNOWN
    ): TmdbSearchResult? {
        // 电影目录直接走 multi：tv 端点本来就搜不到电影，绕一圈只会把同名的剧抬上来
        if (expectedType == ExpectedType.MOVIE) {
            return searchTmdbWithFallback(title, year, apiKey, baseUrl, expectedType = expectedType)
        }
        if (episodeCount <= 3) {
            return searchTmdbWithFallback(title, year, apiKey, baseUrl, expectedType = expectedType)
        }
        searchTmdbWithFallback(title, year, apiKey, baseUrl, tvOnly = true, expectedType = expectedType)
            ?.let { if (passesEpisodeGate(it, title, episodeCount, apiKey, baseUrl)) return it }
        // tv 端点没结果再退回 multi，但不接受电影：宁可这次不匹配，也不把剧绑到电影上
        return searchTmdbWithFallback(title, year, apiKey, baseUrl, expectedType = expectedType)
            ?.takeIf { it.mediaType != "movie" }
            ?.takeIf { passesEpisodeGate(it, title, episodeCount, apiKey, baseUrl) }
    }

    /**
     * 依次尝试的搜索词。
     *
     * 第一条永远是"原名剥掉季标记/画质/发布组尾巴"的结果（和以前完全一样）；
     * 只有剥完是「TV版 / 合集 / 电影」这种没辨识度的通用词时，才补一条"上一层目录名"
     * （/动漫/罗小黑战记/TV版.AAC-ColorTV → 罗小黑战记）作为兜底，且只在前一条搜不到时才会用到，
     * 所以不会把本来能搜到的剧改坏。
     */
    private fun queryCandidates(
        originalTitle: String,
        groupName: String?,
        videos: List<QuarkFile>
    ): List<String> {
        val base = VideoSeasonTitle.queryOf(groupName ?: originalTitle)
        val out = ArrayList<String>(2)
        if (base.isNotBlank()) out.add(base)
        if (VideoSeasonTitle.isGenericQuery(base)) {
            val parent = videos.firstNotNullOfOrNull { video ->
                video.folderPath.dropLast(1).lastOrNull()
            }
            if (parent != null && !VideoSeasonTitle.isGenericQuery(parent)) {
                val parentQuery = VideoSeasonTitle.queryOf(parent)
                if (parentQuery.isNotBlank() && out.none { it.equals(parentQuery, ignoreCase = true) }) {
                    out.add(parentQuery)
                }
            }
        }
        return out.ifEmpty { listOf(originalTitle) }
    }

    /**
     * 模糊命中（名字不是完全一样）时再核一次集数量级。
     *
     * 真实坑：盘上 `动漫/遮天` 191 集，TMDB 另有一条别人建的空壳「遮天 年番」只有 2 集，
     * 「年番」算修饰词，标题相似度 0.7 照样命中，一旦绑上去整部剧一集标题都补不出来。
     * 精确同名（相似度 1.0）不查，省一次请求，也不会给正常剧添堵。
     */
    private fun passesEpisodeGate(
        match: TmdbSearchResult,
        query: String,
        localEpisodes: Int,
        apiKey: String,
        baseUrl: String
    ): Boolean {
        if (match.mediaType == "movie") return true
        if (localEpisodes < 10) return true
        if (TmdbMatchScorer.similarity(query, match.title) >= 1.0) return true
        val seasons = fetchTvSeasons(match.id, apiKey, baseUrl)
        if (seasons.isEmpty()) return true // 季清单拉不到就不判，避免误伤
        val tmdbEpisodes = seasons.filter { it.seasonNumber > 0 }.sumOf { it.episodeCount }
        return !TmdbMatchScorer.isEpisodeCountImplausible(localEpisodes, tmdbEpisodes)
    }

    private fun searchTmdb(
        title: String,
        year: Int?,
        apiKey: String,
        baseUrl: String,
        language: String,
        tvOnly: Boolean = false,
        expectedType: ExpectedType = ExpectedType.UNKNOWN
    ): TmdbSearchResult? {
        val isProxy = baseUrl.contains("quarkalist") || baseUrl.contains("proxy")
        val url = try {
            val query = URLEncoder.encode(title, "UTF-8")
            val endpoint = if (tvOnly) "tv" else "multi"
            val apiPath = if (isProxy) "/api/3/search/$endpoint" else "/3/search/$endpoint"
            "$baseUrl$apiPath?api_key=$apiKey&query=$query&language=$language"
        } catch (e: Exception) { return null }

        var lastException: Exception? = null
        for (attempt in 0..2) {
            if (attempt > 0) {
                val backoffMs = if (attempt == 1) 1000L else 2000L
                try { Thread.sleep(backoffMs) } catch (e: InterruptedException) { Thread.currentThread().interrupt(); return null }
            }
            try {
                val request = Request.Builder().url(url).build()
                client.newCall(request).execute().use { response ->
                    val code = response.code
                    if (code == 401 || code == 403) return null
                    if (code == 429 || code in 500..599) {
                        lastException = IOException("HTTP $code")
                        return@use
                    }
                    if (code != 200) return null

                    val body = response.body?.string()
                    if (body.isNullOrBlank()) return null
                    val json = JSONObject(body)
                    val results = json.optJSONArray("results")
                    if (results != null && results.length() > 0) {
                        val candidates = ArrayList<TmdbCandidate>(results.length())
                        for (i in 0 until results.length()) {
                            val item = results.getJSONObject(i)
                            val candName = item.optString("title").ifBlank { item.optString("name") }
                            val candYear = item.optString("release_date").take(4).toIntOrNull()
                                ?: item.optString("first_air_date").take(4).toIntOrNull()
                            val genres = mutableListOf<Int>()
                            item.optJSONArray("genre_ids")?.let { arr ->
                                for (j in 0 until arr.length()) genres.add(arr.optInt(j))
                            }
                            candidates.add(
                                TmdbCandidate(
                                    id = item.optInt("id"),
                                    name = candName,
                                    year = candYear,
                                    mediaType = item.optString("media_type", "tv"),
                                    genreIds = genres,
                                    index = i
                                )
                            )
                        }
                        // 一条都不像（例如「手遮天」只搜到「素手遮天」「黑手遮天」）就放弃，
                        // 不再无条件拿 results[0] 硬凑——错配比没海报更难发现
                        val best = TmdbMatchScorer.pickBest(title, year, expectedType, candidates)
                            ?: return null
                        val bestItem = results.getJSONObject(best.index)
                        
                        val posterPath = bestItem.optString("poster_path")
                        val backdropPath = bestItem.optString("backdrop_path")
                        val officialName = bestItem.optString("title").ifBlank { bestItem.optString("name") }
                        val voteAverage = bestItem.optDouble("vote_average", 0.0)
                        val ratingStr = if (voteAverage > 0) String.format("%.1f", voteAverage) else null
                        val mediaType = bestItem.optString("media_type", "tv")
                        val genreIdsList = mutableListOf<Int>()
                        val genreIdsArray = bestItem.optJSONArray("genre_ids")
                        if (genreIdsArray != null) {
                            for (j in 0 until genreIdsArray.length()) genreIdsList.add(genreIdsArray.getInt(j))
                        }
                        
                        val seasonsList = mutableListOf<Int>()
                        val seasonsArray = bestItem.optJSONArray("seasons")
                        if (seasonsArray != null) {
                            for (k in 0 until seasonsArray.length()) {
                                val seasonNum = seasonsArray.getJSONObject(k).optInt("season_number", -1)
                                if (seasonNum > 0) seasonsList.add(seasonNum)
                            }
                        }
                        
                        val posterUrl = if (posterPath.isNotBlank() && posterPath != "null") {
                            if (isProxy) "$baseUrl/img/t/p/w500$posterPath" else "https://image.tmdb.org/t/p/w500$posterPath"
                        } else null
                        
                        val backdropUrl = if (backdropPath.isNotBlank() && backdropPath != "null") {
                            if (isProxy) "$baseUrl/img/t/p/w780$backdropPath" else "https://image.tmdb.org/t/p/w780$backdropPath"
                        } else null

                        return TmdbSearchResult(
                            id = bestItem.optInt("id"),
                            title = officialName,
                            year = (bestItem.optString("release_date").take(4).ifBlank { bestItem.optString("first_air_date").take(4) }),
                            posterUrl = posterUrl, 
                            backdropUrl = backdropUrl, 
                            overview = bestItem.optString("overview"), rating = ratingStr,
                            mediaType = mediaType, genreIds = genreIdsList,
                            seasons = seasonsList
                        )
                    }
                    return null
                }
            } catch (e: IOException) {
                lastException = e
            } catch (e: Exception) {
                return null
            }
        }
        return null
    }

    private data class RawSeasonDetail(
        val detail: SeasonDetail,
        val titles: Map<String, String>,
        val stills: Map<String, String>,
        val episodeNumbers: List<Int>
    )

    /**
     * 补齐集标题：中文优先，中文没翻的集再拿一次英文原名。
     * TMDB 对不少日漫的 zh-CN 集名返回空串，旧逻辑空名直接跳过不落库，
     * 于是出现"官网明明有标题、App 里就是空的"。
     */
    private fun fetchSeasonDetail(tvId: Int, season: Int, apiKey: String, baseUrl: String): Triple<SeasonDetail, Map<String, String>, Map<String, String>>? {
        val primary = fetchSeasonDetailLang(tvId, season, apiKey, baseUrl, "zh-CN") ?: return null
        val missing = primary.episodeNumbers.filter { primary.titles["${season}_$it"].isNullOrBlank() }
        if (missing.isEmpty()) return Triple(primary.detail, primary.titles, primary.stills)

        val fallback = fetchSeasonDetailLang(tvId, season, apiKey, baseUrl, "en-US")
            ?: return Triple(primary.detail, primary.titles, primary.stills)
        val mergedTitles = HashMap(primary.titles)
        val mergedStills = HashMap(primary.stills)
        missing.forEach { ep ->
            val key = "${season}_$ep"
            fallback.titles[key]?.takeIf { it.isNotBlank() }?.let { mergedTitles.putIfAbsent(key, it) }
            fallback.stills[key]?.takeIf { it.isNotBlank() }?.let {
                if (mergedStills[key].isNullOrBlank()) mergedStills[key] = it
            }
        }
        return Triple(primary.detail, mergedTitles, mergedStills)
    }

    private fun fetchSeasonDetailLang(
        tvId: Int,
        season: Int,
        apiKey: String,
        baseUrl: String,
        language: String
    ): RawSeasonDetail? {
        val titles = mutableMapOf<String, String>()
        val stills = mutableMapOf<String, String>()
        try {
            val isProxy = baseUrl.contains("quarkalist") || baseUrl.contains("proxy")
            val apiPath = if (isProxy) "/api/3/tv/$tvId/season/$season" else "/3/tv/$tvId/season/$season"
            val url = "$baseUrl$apiPath?api_key=$apiKey&language=$language"
            val request = Request.Builder().url(url).build()
            client.newCall(request).execute().use { response ->
                val body = response.body?.string()
                if (!body.isNullOrBlank()) {
                    val json = JSONObject(body)
                    
                    val seasonPosterPath = json.optString("poster_path")
                    val seasonOverview = json.optString("overview")
                    val seasonPosterUrl = if (seasonPosterPath.isNotBlank() && seasonPosterPath != "null") {
                        if (isProxy) "$baseUrl/img/t/p/w500$seasonPosterPath" else "https://image.tmdb.org/t/p/w500$seasonPosterPath"
                    } else null
                    
                    val episodes = json.optJSONArray("episodes")
                    val epNums = mutableListOf<Int>()
                    if (episodes != null) {
                        for (i in 0 until episodes.length()) {
                            val ep = episodes.getJSONObject(i)
                            val epNum = ep.optInt("episode_number")
                            val epName = ep.optString("name")
                            val stillPath = ep.optString("still_path")
                            if (epNum > 0) {
                                epNums.add(epNum)
                                val key = "${season}_${epNum}"
                                // 「第 219 集」「Episode 219」是 TMDB 的占位名，不当成标题存，
                                // 否则官网后来补了真标题也永远覆盖不进来
                                if (EpisodeTitlePlaceholder.hasTitle(epName)) titles[key] = epName
                                if (stillPath.isNotBlank() && stillPath != "null") {
                                    stills[key] = if (isProxy) "$baseUrl/img/t/p/w300$stillPath" else "https://image.tmdb.org/t/p/w300$stillPath"
                                }
                            }
                        }
                    }
                    return RawSeasonDetail(
                        detail = SeasonDetail(seasonPosterUrl, seasonOverview),
                        titles = titles,
                        stills = stills,
                        episodeNumbers = epNums
                    )
                }
            }
        } catch (e: Exception) {}
        return null
    }

    fun fetchSeriesSeasons(tvId: Int, onResult: (List<Int>) -> Unit) {
        val apiKey = _uiState.value.tmdbApiKey
        val baseUrl = _uiState.value.tmdbBaseUrl
        if (apiKey.isBlank()) { onResult(emptyList()); return }
        viewModelScope.launch(Dispatchers.IO) {
            val list = mutableListOf<Int>()
            try {
                val isProxy = baseUrl.contains("quarkalist") || baseUrl.contains("proxy")
                val apiPath = if (isProxy) "/api/3/tv/$tvId" else "/3/tv/$tvId"
                val url = "$baseUrl$apiPath?api_key=$apiKey&language=zh-CN"
                val request = Request.Builder().url(url).build()
                client.newCall(request).execute().use { response ->
                    val body = response.body?.string()
                    if (!body.isNullOrBlank()) {
                        val json = JSONObject(body)
                        val seasonsArray = json.optJSONArray("seasons")
                        if (seasonsArray != null) {
                            for (k in 0 until seasonsArray.length()) {
                                val seasonNum = seasonsArray.getJSONObject(k).optInt("season_number", -1)
                                if (seasonNum > 0) list.add(seasonNum)
                            }
                        }
                    }
                }
            } catch (e: Exception) {}
            withContext(Dispatchers.Main) { onResult(list) }
        }
    }

    fun searchTmdbManually(query: String, onResult: (List<TmdbSearchResult>) -> Unit) {
        val apiKey = _uiState.value.tmdbApiKey
        val baseUrl = _uiState.value.tmdbBaseUrl
        if (apiKey.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            val list = mutableListOf<TmdbSearchResult>()
            try {
                val q = URLEncoder.encode(query, "UTF-8")
                val isProxy = baseUrl.contains("quarkalist") || baseUrl.contains("proxy")
                val apiPath = if (isProxy) "/api/3/search/multi" else "/3/search/multi"
                val url = "$baseUrl$apiPath?api_key=$apiKey&query=$q&language=zh-CN"
                val request = Request.Builder().url(url).build()
                client.newCall(request).execute().use { response ->
                    val body = response.body?.string()
                    if (!body.isNullOrBlank()) {
                        val json = JSONObject(body)
                        val results = json.optJSONArray("results")
                        if (results != null) {
                            for (i in 0 until results.length()) {
                                val item = results.getJSONObject(i)
                                val title = item.optString("title").ifBlank { item.optString("name") }
                                val posterPath = item.optString("poster_path")
                                val backdropPath = item.optString("backdrop_path")
                                val voteAverage = item.optDouble("vote_average", 0.0)
                                val mediaType = item.optString("media_type", "tv")
                                
                                val seasonsList = mutableListOf<Int>()
                                val seasonsArray = item.optJSONArray("seasons")
                                if (seasonsArray != null) {
                                    for (k in 0 until seasonsArray.length()) {
                                        val seasonNum = seasonsArray.getJSONObject(k).optInt("season_number", -1)
                                        if (seasonNum > 0) seasonsList.add(seasonNum)
                                    }
                                }
                                
                                val posterUrl = if (posterPath.isNotBlank() && posterPath != "null") {
                                    if (isProxy) "$baseUrl/img/t/p/w300$posterPath" else "https://image.tmdb.org/t/p/w300$posterPath"
                                } else null
                                
                                val backdropUrl = if (backdropPath.isNotBlank() && backdropPath != "null") {
                                    if (isProxy) "$baseUrl/img/t/p/w780$backdropPath" else "https://image.tmdb.org/t/p/w780$backdropPath"
                                } else null

                                list.add(
                                    TmdbSearchResult(
                                        id = item.optInt("id"), title = title,
                                        year = item.optString("release_date").take(4).ifBlank { item.optString("first_air_date").take(4) },
                                        posterUrl = posterUrl, 
                                        backdropUrl = backdropUrl,
                                        overview = item.optString("overview"),
                                        rating = if (voteAverage > 0) String.format("%.1f", voteAverage) else null,
                                        mediaType = mediaType,
                                        seasons = seasonsList
                                    )
                                )
                            }
                        }
                    }
                }
            } catch (e: Exception) {}
            withContext(Dispatchers.Main) { onResult(list) }
        }
    }

    fun fetchTmdbImages(tvId: Int, mediaType: String, onResult: (List<String>, List<String>) -> Unit) {
        val apiKey = _uiState.value.tmdbApiKey
        val baseUrl = _uiState.value.tmdbBaseUrl
        if (apiKey.isBlank()) return
        
        viewModelScope.launch(Dispatchers.IO) {
            val posters = mutableListOf<String>()
            val backdrops = mutableListOf<String>()
            try {
                val isProxy = baseUrl.contains("quarkalist") || baseUrl.contains("proxy")
                val apiPath = if (isProxy) "/api/3/$mediaType/$tvId/images" else "/3/$mediaType/$tvId/images"
                val url = "$baseUrl$apiPath?api_key=$apiKey&language=zh-CN"
                val request = Request.Builder().url(url).build()
                client.newCall(request).execute().use { response ->
                    val body = response.body?.string()
                    if (!body.isNullOrBlank()) {
                        val json = JSONObject(body)
                        
                        val postersArray = json.optJSONArray("posters")
                        if (postersArray != null) {
                            for (i in 0 until postersArray.length()) {
                                val path = postersArray.getJSONObject(i).optString("file_path")
                                if (path.isNotBlank() && path != "null") {
                                    posters.add(if (isProxy) "$baseUrl/img/t/p/w500$path" else "https://image.tmdb.org/t/p/w500$path")
                                }
                            }
                        }
                        
                        val backdropsArray = json.optJSONArray("backdrops")
                        if (backdropsArray != null) {
                            for (i in 0 until backdropsArray.length()) {
                                val path = backdropsArray.getJSONObject(i).optString("file_path")
                                if (path.isNotBlank() && path != "null") {
                                    backdrops.add(if (isProxy) "$baseUrl/img/t/p/w780$path" else "https://image.tmdb.org/t/p/w780$path")
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {}
            
            withContext(Dispatchers.Main) {
                onResult(posters, backdrops)
            }
        }
    }

    fun applyManualScrape(
        seriesId: String, 
        result: TmdbSearchResult?, 
        newCategory: String, 
        newTitle: String, 
        customPoster: String? = null, 
        customBackdrop: String? = null,
        targetSeason: Int? = null
    ) {
        val apiKey = _uiState.value.tmdbApiKey
        val baseUrl = _uiState.value.tmdbBaseUrl
        val targetSeries = _uiState.value.seriesList.find { it.id == seriesId }
        val oldTitle = targetSeries?.title

        // 选中 TMDB 结果时，标题会被 TMDB 原名整个覆盖，季标记必须自动补回：
        // 后缀从目录聚合出来的原始标题里取（"镇魂街 第一季" → " 第一季"），
        // 用户搜索时不用先删、保存后也不用再加。
        val resolvedTitle = if (result != null) {
            VideoSeasonTitle.withSeasonSuffix(
                baseTitle = result.title,
                originalTitle = targetSeries?.originalParsedTitle.orEmpty(),
                groupName = targetSeries?.groupName
            )
        } else newTitle

        val currentList = _uiState.value.seriesList.map {
            if (it.id == seriesId) {
                val updatedVideos = if (targetSeason != null) {
                    it.videos.map { video ->
                        video.copy(parsedInfo = (video.parsedInfo ?: ParsedVideoName(video.name)).copy(season = targetSeason))
                    }
                } else it.videos

                it.copy(
                    title = resolvedTitle,
                    posterUrl = customPoster ?: result?.posterUrl ?: it.posterUrl,
                    backdropUrl = customBackdrop ?: result?.backdropUrl ?: it.backdropUrl,
                    overview = result?.overview ?: it.overview, 
                    rating = result?.rating ?: it.rating, 
                    category = newCategory,
                    isManuallyEdited = true,
                    videos = updatedVideos
                )
            } else it
        }.sortedWith(compareBy(pinyinCollator) { it.title })
        
        _uiState.update {
            val updatedCurrent = currentList.find { s -> s.id == seriesId }
            it.copy(seriesList = currentList, currentSeries = updatedCurrent ?: it.currentSeries)
        }

        val updatedSeries = currentList.find { it.id == seriesId }
        if (updatedSeries == null) return

        // 改名后旧标题的片头片尾不能继续挂在那儿：立刻按旧标题清掉
        if (!oldTitle.isNullOrBlank() && oldTitle != updatedSeries.title) {
            runCatching {
                EpisodeIntroOutroStore.purgeSeries(
                    videoSettingsRepository,
                    oldTitle,
                )
            }
        }

        saveManualScrapeBasic(updatedSeries)

        if (result != null && apiKey.isNotBlank()) {
            viewModelScope.launch(Dispatchers.IO) {
                val cachedBefore = scrapedCache[seriesId]
                // 先继承旧表，再只覆盖本次操作的那一季 → 各季独立、互不影响
                val seasonTitles = cachedBefore?.seasonEpisodeTitles?.toMutableMap() ?: mutableMapOf()
                val seasonEpisodeStills = cachedBefore?.seasonEpisodeStills?.toMutableMap() ?: mutableMapOf()
                val episodeTitles = cachedBefore?.episodeTitles?.toMutableMap() ?: mutableMapOf()
                val episodeStills = cachedBefore?.episodeStills?.toMutableMap() ?: mutableMapOf()
                val seasonDetails = cachedBefore?.seasonDetails?.toMutableMap() ?: mutableMapOf()

                val allSeasons = updatedSeries.videos.map { seasonOf(it) }.distinct().sorted()

                // 本季要覆盖的键集合（只覆盖本季，其它季一个都不碰）
                val seasonKeys = mutableSetOf<String>()
                val seasonEpNums = mutableSetOf<Int>()

                // 手改海报/选结果时也得按「盘上集号 → TMDB 季集号」写：
                // 盘上季号和 TMDB 季号对不上的剧（斗破盘上全是 S1、真标题在 TMDB S5），
                // 按盘上季号直抓会把 S1 的标题写进 S5 的集里，一改海报就串标题。
                val diskEpisodes = updatedSeries.videos.mapNotNull { v ->
                    val ep = episodeOf(v)
                    if (ep > 0) DiskEpisode(seasonOf(v), ep) else null
                }
                val tvSeasons = tmdbSemaphore.withPermit { fetchTvSeasons(result.id, apiKey, baseUrl) }
                val plan = if (tvSeasons.isEmpty()) null
                else SeasonMappingPlanner.plan(
                    diskEpisodes, tvSeasons, targetSeason ?: cachedBefore?.forcedSeason ?: 0
                )

                if (plan != null && plan.mapping.isNotEmpty()) {
                    plan.mapping.entries.groupBy { it.value.first }.forEach { (tmdbSeason, entries) ->
                        val detail = tmdbSemaphore.withPermit {
                            fetchSeasonDetail(result.id, tmdbSeason, apiKey, baseUrl)
                        } ?: return@forEach
                        seasonDetails[tmdbSeason] = detail.first
                        entries.forEach { entry ->
                            val diskKey = "${entry.key.season}_${entry.key.episode}"
                            val tmdbKey = "${entry.value.first}_${entry.value.second}"
                            detail.second[tmdbKey]
                                ?.takeIf { EpisodeTitlePlaceholder.hasTitle(it) }
                                ?.let {
                                    seasonTitles[diskKey] = it
                                    seasonKeys.add(diskKey)
                                    seasonEpNums.add(entry.key.episode)
                                }
                            detail.third[tmdbKey]
                                ?.takeIf { it.isNotBlank() }
                                ?.let { seasonEpisodeStills[diskKey] = it }
                        }
                    }
                } else {
                    // 兜底：拿不到 TMDB 季清单时保持原「按盘上季号直抓直写」
                    val targetSeasons = when {
                        targetSeason != null -> listOf(targetSeason)
                        allSeasons.isEmpty() -> listOf(1)
                        else -> allSeasons
                    }
                    for (season in targetSeasons) {
                        val detail = tmdbSemaphore.withPermit {
                            fetchSeasonDetail(result.id, season, apiKey, baseUrl)
                        }
                        if (detail != null) {
                            seasonDetails[season] = detail.first
                            detail.second.forEach { (k, v) ->
                                if (k.substringBefore("_").toIntOrNull() == season) {
                                    seasonTitles[k] = v
                                    seasonKeys.add(k)
                                    k.substringAfter("_").toIntOrNull()?.let { seasonEpNums.add(it) }
                                }
                            }
                            detail.third.forEach { (k, v) ->
                                if (k.substringBefore("_").toIntOrNull() == season) seasonEpisodeStills[k] = v
                            }
                        }
                    }
                }

                // 旧字段（按集号）只在"整部剧只有一个季"时写，避免多季串标题
                if (allSeasons.size <= 1) {
                    seasonKeys.forEach { k ->
                        val epNum = k.substringAfter("_").toIntOrNull()
                        val title = seasonTitles[k]
                        if (epNum != null && title != null) episodeTitles[epNum] = title
                        val still = seasonEpisodeStills[k]
                        if (epNum != null && still != null) episodeStills[epNum] = still
                    }
                }

                val finalSeries = updatedSeries.copy(
                    seasonDetails = seasonDetails,
                    seasonEpisodeTitles = seasonTitles,
                    episodeTitles = episodeTitles,
                    seasonEpisodeStills = seasonEpisodeStills,
                    episodeStills = episodeStills
                )

                withContext(Dispatchers.Main) {
                    val newList = _uiState.value.seriesList.map {
                        if (it.id == seriesId) finalSeries else it
                    }.sortedWith(compareBy(pinyinCollator) { it.title })
                    
                    _uiState.update {
                        it.copy(seriesList = newList, currentSeries = finalSeries)
                    }
                }

                saveManualScrapeComplete(finalSeries, targetSeason, result.id)
            }
        } else {
            saveManualScrapeBasic(updatedSeries, targetSeason)
        }
    }

    /** 手动刮削落盘：保留旧的全表数据，写入手改季号双键（fid + 文件名），供后续扫描时套用 */
    private fun buildManualCacheItem(
        series: MediaSeries,
        targetSeason: Int?,
        resultTmdbId: Int? = null
    ): ScrapeCacheItem {
        val old = scrapedCache[series.id]
        val byFid = (old?.seasonOverrideByFid ?: emptyMap()).toMutableMap()
        val byName = (old?.seasonOverrideByName ?: emptyMap()).toMutableMap()
        if (targetSeason != null) {
            series.videos.forEach { v ->
                byFid[v.fid] = targetSeason
                byName[normalizeVideoName(v.name)] = targetSeason
            }
        }
        val signature = buildSeriesFingerprint(series.videos)
        val now = System.currentTimeMillis()
        return ScrapeCacheItem(
            title = series.title,
            category = series.category,
            posterUrl = series.posterUrl,
            backdropUrl = series.backdropUrl,
            overview = series.overview,
            rating = series.rating,
            seasonDetails = series.seasonDetails,
            episodeTitles = series.episodeTitles,
            episodeStills = series.episodeStills,
            seasonEpisodeTitles = series.seasonEpisodeTitles,
            seasonEpisodeStills = series.seasonEpisodeStills,
            // 手改保存也写实时分组名，别让一次手动刮削又把系列分组固化成空
            groupName = series.groupName ?: old?.groupName,
            isManuallyEdited = true,
            fileListSignature = signature,
            cachedVideos = series.videos,
            seriesPath = old?.seriesPath ?: series.id.substringBeforeLast("#", ""),
            seasonOverrideByFid = byFid,
            seasonOverrideByName = byName,
            // 手动改海报/季号不等于重新刮过：保留刮削时间和 TMDB id，
            // 否则每次手改都会被当成"从没刮过"，后台补标题又要重搜一遍（还可能搜到同名的剧场版电影）
            scrapedAt = old?.scrapedAt ?: 0L,
            // 同理保留「上次补标题时间」：手改海报不该让补标题的重试窗口重新计时
            titleAttemptAt = old?.titleAttemptAt ?: 0L,
            gapAttempts = old?.gapAttempts ?: 0,
            tmdbId = resultTmdbId?.takeIf { it > 0 } ?: old?.tmdbId ?: 0,
            // 手选季号同时记成剧级季号：网盘后来新增的集没有逐条记录，
            // 靠这个兜底才不会又被打回第 1 季、导致新集标题取不到
            forcedSeason = targetSeason ?: old?.forcedSeason ?: 0,
            pendingVideos = emptyList(),
            pendingSignature = "",
            pendingReason = "",
            pendingAt = 0L,
            metadataAttemptSignature = signature,
            metadataAttemptAt = now,
            metadataAttemptSucceeded = true
        )
    }

    private fun saveManualScrapeBasic(series: MediaSeries, targetSeason: Int? = null) {
        scrapedCache[series.id] = buildManualCacheItem(series, targetSeason)
        saveScrapedCache()
    }

    private fun saveManualScrapeComplete(
        series: MediaSeries,
        targetSeason: Int? = null,
        resultTmdbId: Int? = null
    ) {
        scrapedCache[series.id] = buildManualCacheItem(series, targetSeason, resultTmdbId)
        saveScrapedCache()
    }

    fun playVideo(context: Context, series: MediaSeries, file: QuarkFile) {
        peerLinkFid = null
        // 登记「这一集正在播」，删除下载时要避开它
        VideoOffline.markPlaying(file.fid)
        val realSeries = if (series.id.startsWith("temp_")) {
            _uiState.value.seriesList.find { s -> s.videos.any { it.fid == file.fid } } ?: series
        } else series
        lastDetailSeries = realSeries

        val cookie = _uiState.value.cookie
        
        val parsedInfo = file.parsedInfo ?: VideoFileNameParser.parse(file.name)
        
        // 🌟 核心修复：使用兜底方法提取集数，解决 264.mp4 等命名未识别问题
        val epNum = extractEpisodeNumber(file.name, parsedInfo.episode).takeIf { it > 0 }
        val season = parsedInfo.season ?: 1
        
        var titleText = realSeries.title
        if (realSeries.category != "电影") {
            if (epNum != null) {
                val tmdbEpTitle = resolveEpisodeTitle(realSeries, season, epNum)
                titleText = if (!tmdbEpTitle.isNullOrBlank()) "${realSeries.title} 第${epNum}集 $tmdbEpTitle"
                else "${realSeries.title} 第${epNum}集"
            } else if (file.name.contains("第") && file.name.contains("集")) {
                titleText = file.name 
            }
        }

        // 观看端（一起看的加入端）看的东西不计入「最近观看」：那是房主选的片，
        // 只有房主端正常记录。这里跳过整段，其它逻辑照旧。
        val party = WatchPartySession.state.value
        val isPartyGuest = party.active && !party.isHost
        if (!isPartyGuest) try {
            val jsonArray = JSONArray(videoSettingsRepository.recentWatchedVideos)
            val newList = mutableListOf<JSONObject>()
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                if (obj.optString("seriesTitle") != realSeries.title) {
                    newList.add(obj)
                }
            }
            val newObj = JSONObject().apply {
                put("fid", file.fid)
                put("title", titleText) 
                put("seriesTitle", realSeries.title)
                put("coverPath", realSeries.posterUrl ?: "")
                put("timestamp", System.currentTimeMillis())
            }
            newList.add(0, newObj)
            
            val resultArray = JSONArray()
            newList.take(50).forEach { resultArray.put(it) }
            videoSettingsRepository.recentWatchedVideos = resultArray.toString()
        } catch (e: Exception) { e.printStackTrace() }

        // 这一集手机里已经有完整文件：在第一次更新播放状态时就直接写入 file:// URI，
        // 避免先出现一帧“空播放地址/详情页”，再跳到播放器。
        val offlineFile = VideoOffline.localFile(file.fid)
        if (offlineFile != null) {
            val localUri = android.net.Uri.fromFile(offlineFile).toString()
            android.util.Log.i(
                "OfflinePlayback",
                "bind file uri fid=${file.fid.take(8)} series=${realSeries.title} file=${offlineFile.name}"
            )
            _uiState.update {
                it.copy(
                    playUrl = localUri,
                    playTitle = titleText,
                    currentSeries = realSeries,
                    currentPlayFile = file,
                    pendingPlayFid = null,
                    isDirectPlay = false
                )
            }
            return
        }

        val isSameSeriesSwitch = _uiState.value.currentSeries?.id == realSeries.id && _uiState.value.playUrl != null

        if (isSameSeriesSwitch) {
            _uiState.update { it.copy(playTitle = titleText, currentSeries = realSeries, pendingPlayFid = file.fid) }
        } else {
            _uiState.update { it.copy(playUrl = null, playTitle = titleText, currentSeries = realSeries, currentPlayFile = file, pendingPlayFid = null, isDirectPlay = false) }
        }
        // 记录是「已下载」但文件没了（被清理/手动删了）：清掉这条记录，退回在线播，提示一次
        if (VideoOffline.find(file.fid)?.status == OfflineEpisode.Status.DONE) {
            VideoOffline.removeOne(file.fid)
            android.widget.Toast.makeText(
                context.applicationContext,
                "本地文件已删除，改成在线播放",
                android.widget.Toast.LENGTH_SHORT
            ).show()
        }

        val requestToken = ++playRequestToken

        viewModelScope.launch {
            val url = withContext(Dispatchers.IO) {
                fetchDirectDownloadUrl(file.fid, cookie)
            }

            // 连点上一/下一集时可能有多条请求在飞：只认最后一次请求的结果，
            // 过期结果直接丢掉，避免旧集直链把新集顶掉
            if (isSameSeriesSwitch && requestToken != playRequestToken) return@launch

            if (url != null) {
                _uiState.update { it.copy(playUrl = url, currentPlayFile = file, pendingPlayFid = null) }
            } else {
                val detail = lastQuarkError ?: "未知错误"
                stopPlaying()
                // 解析失败要把屏幕转回竖屏：以前在点播放时就先切成横屏，
                // 失败后没人复位，用户只能杀掉 App 才能转回来。
                withContext(Dispatchers.Main) {
                    (context as? android.app.Activity)?.let {
                        if (!it.isInMultiWindowMode) {
                            it.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                        }
                    }
                }
                _uiState.update { it.copy(directPlayError = detail) }
            }
        }
    }

    fun dismissDirectPlayError() {
        _uiState.update { it.copy(directPlayError = null) }
    }

    private fun matchTitleKey(title: String): String =
        title.filter { it.isLetterOrDigit() }.lowercase()

    /**
     * 跟随房主时在本机找"同一集"，四级匹配里的前两级：
     * 1) fid 精确命中（两边勾选的资源一致）
     * 2) 房主给的剧名 + 集号 → 本机同剧里反查同集（两边勾的资源不同也能对上）
     * 找不到返回 null，由上层走"房主点对点直链"兜底。
     */
    /** 正在播的这一集是不是「房主下发的直链」：跨账号链接不能带本机 Cookie，否则会被网盘判成越权 */
    @Volatile
    private var peerLinkFid: String? = null

    /** 连点切集时用来丢弃过期请求的结果，只认最后一次请求 */
    private var playRequestToken = 0L

    /** 影视库扫描单飞：同一时间只允许一轮，防止连点刷新互相抢缓存和缺席计数 */
    private var libraryScanJob: Job? = null

    fun isPeerLink(fid: String): Boolean = peerLinkFid != null && peerLinkFid == fid

    /** 加入端：直链过期或被拒时，再向房主索要一次新直链（会话层自带冷却，拿不到返回 null） */
    suspend fun requestFreshPeerLink(fid: String, timeoutMs: Long = 12_000L): String? {
        if (fid.isBlank()) return null
        val st = io.legado.app.help.watchparty.WatchPartySession.state.value
        if (!st.active || st.isHost || !st.approved) return null
        io.legado.app.help.watchparty.WatchPartySession.requestLink(fid)
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val cur = io.legado.app.help.watchparty.WatchPartySession.state.value
            val inc = cur.incomingLink
            if (inc != null && inc.fid == fid && inc.expiresAt > System.currentTimeMillis()) {
                io.legado.app.help.watchparty.WatchPartySession.consumeIncomingLink()
                return inc.url
            }
            kotlinx.coroutines.delay(300)
        }
        return null
    }

    fun resolveFollowFid(remoteFid: String, seriesTitle: String, episodeText: String): String? {
        if (remoteFid.isBlank()) return null
        val list = _uiState.value.seriesList
        if (list.any { s -> s.videos.any { it.fid == remoteFid } }) return remoteFid

        val epNum = Regex("第\\s*(\\d+)\\s*集").find(episodeText)?.groupValues?.get(1)?.toIntOrNull()
        val titleKey = matchTitleKey(seriesTitle)
        if (titleKey.isBlank()) return null

        val candidates = list.filter {
            val k = matchTitleKey(it.title)
            k.isNotBlank() && (k == titleKey || k.contains(titleKey) || titleKey.contains(k))
        }
        for (s in candidates) {
            val hit = if (epNum == null) {
                s.videos.firstOrNull()
            } else {
                s.videos.firstOrNull { v ->
                    val p = v.parsedInfo ?: VideoFileNameParser.parse(v.name)
                    extractEpisodeNumber(v.name, p.episode) == epNum
                }
            }
            if (hit != null) return hit.fid
        }
        return null
    }

    /**
     * 加入端：本机没有这一集时，用房主点对点下发的短时直链直接播。
     * 只用于"一起看"跟随，直链不写入任何持久化缓存。
     */
    fun playFollowedLink(
        fid: String,
        seriesTitle: String,
        episodeText: String,
        episodeTitle: String,
        url: String,
        fileSize: Long = 0L,
    ) {
        if (url.isBlank() || fid.isBlank()) return
        peerLinkFid = fid
        val existingSeries = _uiState.value.seriesList.find { s -> s.videos.any { it.fid == fid } }
        val existingFile = existingSeries?.videos?.find { it.fid == fid }
        if (existingSeries != null && existingFile != null) {
            val p = existingFile.parsedInfo ?: VideoFileNameParser.parse(existingFile.name)
            val ep = extractEpisodeNumber(existingFile.name, p.episode).takeIf { it > 0 }
            val t = if (existingSeries.category != "电影" && ep != null) {
                val epT = episodeTitle.ifBlank { resolveEpisodeTitle(existingSeries, p.season ?: 1, ep).orEmpty() }
                if (epT.isNotBlank()) "${existingSeries.title} 第${ep}集 $epT" else "${existingSeries.title} 第${ep}集"
            } else existingSeries.title
            _uiState.update {
                it.copy(playUrl = url, playTitle = t, currentSeries = existingSeries,
                    currentPlayFile = existingFile, isDirectPlay = false)
            }
            return
        }
        val safeTitle = seriesTitle.ifBlank { "一起看" }
        // 集号从「第2集」里反解，集标题（如「舍哥儿」）单独塞进 episodeTitles，
        // 这样播放页左上角能拼出「剧名 第2集 舍哥儿」，而不是回退成「一起看 第2集」
        val epNum = Regex("第\\s*(\\d+)\\s*集").find(episodeText)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val displayName = safeTitle + (if (episodeText.isNotBlank()) " $episodeText" else "")
        // size 必须带：播放前会校验文件大小，0 会直接弹「无法获取视频文件大小」
        val file = QuarkFile(fid = fid, name = displayName, isFolder = false, size = fileSize)
        val series = MediaSeries(
            id = "wp_link_$fid",
            title = safeTitle,
            originalParsedTitle = safeTitle,
            year = null,
            category = "未分类",
            videos = listOf(file),
            episodeTitles = if (epNum != null && episodeTitle.isNotBlank())
                mapOf(epNum to episodeTitle) else emptyMap(),
        )
        _uiState.update {
            it.copy(playUrl = url, playTitle = displayName, currentSeries = series,
                currentPlayFile = file, isDirectPlay = false)
        }
    }

    /**
     * 从「缓存管理」直接播放已下载剧集。
     *
     * 网盘资料还在时走完整的原播放链路（剧集列表、进度、字幕、连播都不变）；
     * 网盘列表里找不到 fid 时，用本地下载记录和文件临时拼一个离线剧集列表，
     * 保证文件仍在手机上时不会因为源目录刷新/删除而无法播放。
     */
    fun playOfflineEpisode(fid: String): Boolean {
        val episode = VideoOffline.find(fid)
        if (episode == null) {
            android.util.Log.w("OfflinePlayback", "missing download record fid=${fid.take(8)}")
            return false
        }
        val localFile = VideoOffline.localFile(fid)
        if (localFile == null) {
            val expected = java.io.File(VideoOffline.rootDir, episode.relPath)
            android.util.Log.w(
                "OfflinePlayback",
                "missing local file fid=${fid.take(8)} status=${episode.status} " +
                    "path=${expected.absolutePath} exists=${expected.exists()} length=${expected.length()}"
            )
            return false
        }

        android.util.Log.i(
            "OfflinePlayback",
            "start local playback fid=${fid.take(8)} file=${localFile.name} length=${localFile.length()}"
        )
        VideoOffline.markPlaying(fid)

        val remoteSeries = _uiState.value.seriesList.find { series ->
            series.videos.any { it.fid == fid }
        }
        if (remoteSeries != null) {
            val remoteFile = remoteSeries.videos.firstOrNull { it.fid == fid }
            if (remoteFile != null) {
                playVideo(appCtx, remoteSeries, remoteFile)
                return true
            }
        }

        data class LocalCachedEpisode(
            val item: OfflineEpisode,
            val file: File,
            val parsed: ParsedVideoName?,
            val episodeNumber: Int?,
        )

        val localEpisodes = VideoOffline.items.value
            .filter {
                it.seriesTitle == episode.seriesTitle &&
                    it.status == OfflineEpisode.Status.DONE
            }
            .mapNotNull { item ->
                val file = VideoOffline.localFile(item.fid) ?: return@mapNotNull null
                val parsed = runCatching {
                    VideoFileNameParser.parse(file.name)
                }.getOrNull()
                val number = extractEpisodeNumber(item.epTitle, parsed?.episode)
                    .takeIf { n -> n > 0 }
                    ?: extractEpisodeNumber(file.name, parsed?.episode).takeIf { n -> n > 0 }
                LocalCachedEpisode(item, file, parsed, number)
            }
            .sortedWith(
                compareBy<LocalCachedEpisode> { it.episodeNumber ?: Int.MAX_VALUE }
                    .thenBy { it.item.epTitle }
                    .thenBy { it.file.name }
            )

        if (localEpisodes.isEmpty()) {
            android.util.Log.w("OfflinePlayback", "no playable DONE episodes series=${episode.seriesTitle}")
            return false
        }

        val videoFiles = localEpisodes.map { cached ->
            QuarkFile(
                fid = cached.item.fid,
                name = cached.file.name,
                isFolder = false,
                category = "剧集",
                folderPath = listOf(episode.seriesTitle),
                parsedInfo = cached.parsed,
                size = cached.item.doneBytes.takeIf { it > 0 } ?: cached.file.length(),
            )
        }
        val currentIndex = localEpisodes.indexOfFirst { it.item.fid == fid }
            .takeIf { it >= 0 } ?: 0
        val currentFile = videoFiles[currentIndex]

        val offlineSeries = MediaSeries(
            id = "offline-local-${episode.seriesTitle.hashCode()}",
            title = episode.seriesTitle.ifBlank { "本地缓存" },
            originalParsedTitle = episode.seriesTitle,
            year = null,
            category = "剧集",
            posterUrl = episode.posterUrl,
            videos = videoFiles,
            // 本地兜底数据没有完整刮削资料；标记为已编辑，避免详情页因 poster 为空一直显示骨架屏。
            isManuallyEdited = true,
        )

        playVideo(appCtx, offlineSeries, currentFile)
        return true
    }

    fun handlePendingPlayRequest() {
        if (isHandlingPendingRequest) return
        val fid = videoSettingsRepository.pendingPlayFid ?: return
        
        val series = _uiState.value.seriesList.find { it.videos.any { v -> v.fid == fid } }
        val file = series?.videos?.find { it.fid == fid }
        
        if (series != null && file != null) {
            isHandlingPendingRequest = true
            videoSettingsRepository.pendingPlayFid = null
            
            val parsedInfo = file.parsedInfo ?: VideoFileNameParser.parse(file.name)
            val epNum = extractEpisodeNumber(file.name, parsedInfo.episode).takeIf { it > 0 }
            val season = parsedInfo.season ?: 1
            
            var titleText = series.title
            if (series.category != "电影") {
                if (epNum != null) {
                    val tmdbEpTitle = resolveEpisodeTitle(series, season, epNum)
                    titleText = if (!tmdbEpTitle.isNullOrBlank()) "${series.title} 第${epNum}集 $tmdbEpTitle"
                    else "${series.title} 第${epNum}集"
                } else if (file.name.contains("第") && file.name.contains("集")) {
                    titleText = file.name
                }
            }

            _uiState.update { it.copy(playUrl = null, playTitle = titleText, currentSeries = series, currentPlayFile = file, isDirectPlay = true) }
            
            viewModelScope.launch {
                val url = withContext(Dispatchers.IO) { fetchDirectDownloadUrl(file.fid, _uiState.value.cookie) }
                if (url != null) {
                    _uiState.update { it.copy(playUrl = url) }
                } else {
                    stopPlaying()
                }
                isHandlingPendingRequest = false
            }
        }
    }

    private fun updateCookieFromResponse(headers: okhttp3.Headers) {
        val setCookies = headers.values("Set-Cookie")
        if (setCookies.isEmpty()) return

        var currentCookie = _uiState.value.cookie.ifBlank { videoSettingsRepository.quarkCookie }
        if (currentCookie.isBlank()) return

        val cookieMap = mutableMapOf<String, String>()
        currentCookie.split(";").forEach {
            val parts = it.trim().split("=", limit = 2)
            if (parts.size == 2) cookieMap[parts[0]] = parts[1]
        }

        var changed = false
        setCookies.forEach { setCookie ->
            val firstPart = setCookie.split(";").firstOrNull() ?: return@forEach
            val parts = firstPart.trim().split("=", limit = 2)
            if (parts.size == 2) {
                val key = parts[0].trim()
                val value = parts[1].trim()
                if (key == "__puus" || key == "__pus" || key == "__uid") {
                    if (cookieMap[key] != value) {
                        cookieMap[key] = value
                        changed = true
                    }
                }
            }
        }

        if (changed) {
            val newCookie = cookieMap.entries.joinToString(";") { "${it.key}=${it.value}" }
            videoSettingsRepository.quarkCookie = newCookie
            _uiState.update { it.copy(cookie = newCookie) }
        }
    }

    private fun fetchDirectDownloadUrl(fid: String, cookie: String): String? {
        lastQuarkError = null
        return try {
            val apiUrl = "https://drive-pc.quark.cn/1/clouddrive/file/download?pr=ucpro&fr=pc"
            val jsonBody = JSONObject().apply { put("fids", JSONArray().put(fid)) }
            val body = jsonBody.toString().toRequestBody("application/json".toMediaType())

            val request = Request.Builder()
                .url(apiUrl).post(body)
                .header("Cookie", cookie)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) quark-cloud-drive/2.5.20 Chrome/100.0.4896.160 Electron/18.3.5.4-b478491100 Safari/537.36 Channel/pckk_other_ch")
                .header("Referer", "https://pan.quark.cn/")
                .header("Accept", "application/json, text/plain, */*")
                .build()

            client.newCall(request).execute().use { response ->
                updateCookieFromResponse(response.headers)

                val httpCode = response.code
                val resBody = response.body?.string()

                if (httpCode != 200) {
                    lastQuarkError = "HTTP $httpCode\n\n$resBody"
                    return null
                }
                if (resBody.isNullOrBlank()) {
                    lastQuarkError = "响应体为空 (HTTP $httpCode)"
                    return null
                }

                val json = JSONObject(resBody)
                val code = json.optInt("code", -1)
                val message = json.optString("message")
                if (code != 0) {
                    lastQuarkError = "code=$code\nmessage=$message\n\n$resBody"
                    return null
                }

                val data = json.optJSONArray("data")
                if (data == null || data.length() == 0) {
                    lastQuarkError = "data 为空\n\n$resBody"
                    return null
                }

                val downloadUrl = data.getJSONObject(0).optString("download_url")
                if (downloadUrl.isBlank()) {
                    lastQuarkError = "download_url 为空\n\n$resBody"
                    return null
                }
                return downloadUrl
            }
        } catch (e: Exception) {
            lastQuarkError = "异常: ${e.message}\n\n${e.stackTraceToString()}"
            null
        }
    }

    fun getVideoProgress(fid: String): Long {
        try {
            val json = JSONObject(videoSettingsRepository.videoProgressData)
            if (json.has(fid)) return json.getLong(fid)
        } catch (e: Exception) {}
        return 0L
    }

    fun saveVideoProgress(fid: String, position: Long) {
        try {
            val json = JSONObject(videoSettingsRepository.videoProgressData)
            json.put(fid, position)
            videoSettingsRepository.videoProgressData = json.toString()
        } catch (e: Exception) {}
    }

    /**
     * 读这一季的片头/片尾（绝对毫秒）。
     * 规则：同一部剧同一季所有集共用一套；不同季、不同剧互不影响。
     * 唯一来源是用户手动设置，没有别的回退。
     */
    fun getSeasonIntroOutro(seriesTitle: String, season: Int): EpisodeIntroOutro? =
        EpisodeIntroOutroStore.read(videoSettingsRepository, seriesTitle, season)

    /** 长按清空：只清这一季的某一项，另一项保留，不跨季。 */
    fun clearSeasonIntroOutro(seriesTitle: String, season: Int, clearIntro: Boolean): Int =
        EpisodeIntroOutroStore.clearSeasonField(
            repo = videoSettingsRepository,
            title = seriesTitle,
            season = season,
            clearIntro = clearIntro,
        )

    /** 写这一季的片头/片尾（绝对毫秒，手动设置）。两项都 <=0 时删除这一季的记录。 */
    fun saveSeasonIntroOutro(
        seriesTitle: String,
        season: Int,
        introEndMs: Long,
        outroStartMs: Long,
    ) {
        EpisodeIntroOutroStore.write(
            repo = videoSettingsRepository,
            title = seriesTitle,
            season = season,
            introEndMs = introEndMs,
            outroStartMs = outroStartMs,
        )
    }

    fun getPlayUrl(fid: String): String? {
        val cookie = _uiState.value.cookie
        return fetchDirectDownloadUrl(fid, cookie)
    }

    fun stopPlaying() {
        _uiState.update { it.copy(playUrl = null, playTitle = null, currentPlayFile = null, pendingPlayFid = null, isDirectPlay = false) }
        // 离开播放页：排队等删的下载文件这时再删
        VideoOffline.markPlaying(null)
    }

    fun clearRecentWatched() {
        videoSettingsRepository.recentWatchedVideos = "[]"
        _uiState.update { it.copy() } 
    }

    fun removeRecentWatchedBatch(seriesTitles: Set<String>) {
        try {
            val jsonArray = JSONArray(videoSettingsRepository.recentWatchedVideos)
            val newList = mutableListOf<JSONObject>()
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                if (!seriesTitles.contains(obj.optString("seriesTitle"))) {
                    newList.add(obj)
                }
            }
            val resultArray = JSONArray()
            newList.forEach { resultArray.put(it) }
            videoSettingsRepository.recentWatchedVideos = resultArray.toString()
            _uiState.update { it.copy() }
        } catch (e: Exception) {}
    }

    fun fetchQuarkFiles(fid: String = "0", isBack: Boolean = false, folderName: String? = null) {
        val cookie = _uiState.value.cookie
        if (cookie.isBlank()) {
            _uiState.update { it.copy(errorMsg = "请先设置 Cookie 或扫码登录") }
            return
        }
        
        if (fid == "0") {
            pathHistory.clear()
            browsePath.clear()
        } else if (!isBack && _uiState.value.currentFid != fid) {
            pathHistory.add(_uiState.value.currentFid)
            if (folderName != null) {
                browsePath.add(folderName)
            }
        }
        
        // 当前目录处在哪一层库结构里：从最深的祖先开始找第一个"库根或已排除"的目录。
        // 这样既能判断"能不能排除子项"，也能识别"父级已被排除"的灰态。
        val chain = pathHistory.toList() + fid
        val selectedNow = _uiState.value.selectedLibraryFids
        val deepest = chain.lastOrNull { selectedNow.contains(it) || excludedFids.contains(it) }
        val folderState = when {
            deepest == null -> 0
            selectedNow.contains(deepest) -> 1
            else -> 2
        }

        _uiState.update {
            it.copy(
                currentFid = fid,
                errorMsg = null,
                currentFolderLibraryState = folderState,
            )
        }

        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val url = "https://drive-pc.quark.cn/1/clouddrive/file/sort?pr=ucpro&fr=pc&uc_param_str=&pdir_fid=$fid&_page=1&_size=100&_sort=file_type:asc,updated_at:desc"
                    val request = Request.Builder().url(url).header("Cookie", cookie).header("User-Agent", "Mozilla/5.0").build()
                    client.newCall(request).execute().use { Triple(it.isSuccessful, it.body?.string(), it.headers) }
                }
                val (isSuccessful, body, headers) = result
                updateCookieFromResponse(headers)
                
                if (isSuccessful && !body.isNullOrBlank()) {
                    val json = JSONObject(body)
                    if (json.optInt("code", -1) == 0) {
                        val files = mutableListOf<QuarkFile>()
                        val list = json.optJSONObject("data")?.optJSONArray("list")
                        if (list != null) {
                            for (i in 0 until list.length()) {
                                val item = list.getJSONObject(i)
                                val fileName = item.optString("file_name")
                                val fileFid = item.optString("fid")
                                val isFolder = item.optBoolean("dir", false)
                                val parsed = if (!isFolder) VideoFileNameParser.parse(fileName) else null
                                if (isFolder || (parsed != null && parsed.isVideo)) {
                                    files.add(QuarkFile(fileFid, fileName, isFolder, "", emptyList(), parsed))
                                }
                            }
                        }
                        _uiState.update { it.copy(fileList = files) }
                        // 父级已经是库根，却还有子目录被单独勾成库根 → 历史脏数据，进目录时静默降级
                        if (folderState == 1) {
                            demoteRedundantLibraryRoots(files.filter { it.isFolder }.map { it.fid })
                        }
                    } else {
                        _uiState.update { it.copy(errorMsg = "获取失败，Cookie 可能已过期") }
                    }
                }
            } catch (e: Exception) { _uiState.update { it.copy(errorMsg = "请求异常") } }
        }
    }

    fun goBack() {
        if (pathHistory.isNotEmpty()) {
            if (browsePath.isNotEmpty()) {
                browsePath.removeAt(browsePath.size - 1)
            }
            fetchQuarkFiles(pathHistory.removeAt(pathHistory.size - 1), isBack = true) 
        } else {
            fetchQuarkFiles("0")
        }
    }
}

data class VideoUiState(
    val cookie: String = "",
    val tmdbApiKey: String = "",
    val tmdbBaseUrl: String = "https://tmdbimg.quarkalist.xyz",
    val currentFid: String = "0",
    val isLoading: Boolean = true,
    val isScraping: Boolean = false, 
    val errorMsg: String? = null,
    /** 原画直链解析失败详情；由 App 内统一弹窗展示，避免使用系统 AlertDialog。 */
    val directPlayError: String? = null,
    val fileList: List<QuarkFile> = emptyList(),
    val isLibraryMode: Boolean = true,
    val selectedLibraryFids: Set<String> = emptySet(),
    val excludedLibraryFids: Set<String> = emptySet(),
    /**
     * 当前浏览目录相对库根的位置，决定点方框的含义：
     * 0 不在任何库根子树内（点 = 加为库根）；1 在已选库根内（点 = 单独排除）；
     * 2 在已被排除的子树里（父级已排除，子项不可单独操作）。
     */
    val currentFolderLibraryState: Int = 0,
    val seriesList: List<MediaSeries> = emptyList(),
    val currentSeries: MediaSeries? = null,
    val playUrl: String? = null,
    val playTitle: String? = null,
    val currentPlayFile: QuarkFile? = null,
    /** 正在换集、还没拿到直链的目标 fid；非空期间播放页禁止推进/写进度 */
    val pendingPlayFid: String? = null,
    val isDirectPlay: Boolean = false,
    val bannerLogic: String = "智能推荐",
    val categoryOrder: String = "最近观看,剧集,电影,动漫,综艺",
    /** 本轮扫描进度：done/total 用于刷新按钮外圈圆环，label 是当前文件夹或剧名 */
    val scanDone: Int = 0,
    val scanTotal: Int = 0,
    val scanLabel: String = "",
    /** 上次扫描完成的时间：界面用它短暂显示 ✓，随后回到静止的刷新图标 */
    val scanFinishedAt: Long = 0L,
    /** 本轮扫描结果提示：已同步 / 删了几部 / 正在刮削 */
    val syncMessage: String? = null,
    /** 本轮扫描确认已从网盘消失的剧名：先从界面隐藏，下一轮仍缺失才清缓存和进度 */
    val hiddenSeriesTitles: Set<String> = emptySet()
)

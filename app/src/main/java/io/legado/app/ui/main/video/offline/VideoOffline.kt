package io.legado.app.ui.main.video.offline

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import io.legado.app.ui.main.video.QuarkFile
import io.legado.app.ui.main.video.MediaSeries
import io.legado.app.utils.LogUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import splitties.init.appCtx
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.max

/** 一集的离线下载记录（与手机里那个文件一一对应） */
data class OfflineEpisode(
    val fid: String,
    val seriesTitle: String,
    val epTitle: String,
    /** 相对 downloads 根目录的路径，例如「糯团测试/第01集.mp4」 */
    val relPath: String,
    val posterUrl: String? = null,
    val totalBytes: Long = 0L,
    val doneBytes: Long = 0L,
    val status: Status = Status.QUEUED,
    val message: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
) {
    enum class Status { QUEUED, DOWNLOADING, PAUSED, DONE, FAILED }

    val progress: Float
        get() = when {
            status == Status.DONE -> 1f
            totalBytes > 0L -> (doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
            else -> 0f
        }

    fun toJson(): JSONObject = JSONObject().apply {
        put("fid", fid)
        put("seriesTitle", seriesTitle)
        put("epTitle", epTitle)
        put("relPath", relPath)
        posterUrl?.let { put("posterUrl", it) }
        put("totalBytes", totalBytes)
        put("doneBytes", doneBytes)
        put("status", status.name)
        message?.let { put("message", it) }
        put("updatedAt", updatedAt)
    }

    companion object {
        fun fromJson(o: JSONObject) = OfflineEpisode(
            fid = o.optString("fid"),
            seriesTitle = o.optString("seriesTitle"),
            epTitle = o.optString("epTitle"),
            relPath = o.optString("relPath"),
            posterUrl = o.optString("posterUrl").ifBlank { null },
            totalBytes = o.optLong("totalBytes"),
            doneBytes = o.optLong("doneBytes"),
            status = runCatching { Status.valueOf(o.optString("status")) }.getOrDefault(Status.PAUSED),
            message = o.optString("message").ifBlank { null },
            updatedAt = o.optLong("updatedAt"),
        )
    }
}

/** 一次下载取流：直链 + 当下登录的 Cookie（网盘 CDN 有时会校验 Cookie） */
data class DownloadSource(val url: String, val cookie: String = "")

/**
 * 影视离线下载：一次两条并发、断点续传、只在 App 内显示进度。
 * 文件落在 Android/data/<包名>/files/downloads/<剧名>/<集标题>.mp4，
 * 索引落在同目录的 _index.json，卸载即清空。
 */
object VideoOffline {

    private const val TAG = "VideoOffline"
    private const val MAX_CONCURRENT = 2
    private const val BUFFER = 256 * 1024
    private const val INDEX_NAME = "_index.json"
    private const val MIN_FREE_SPACE_BYTES = 10L * 1024 * 1024
    private val CONTENT_RANGE_REGEX =
        Regex("""bytes\s+(\d+)-(\d*)\s*/(\d+|\*)""", RegexOption.IGNORE_CASE)
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) quark-cloud-drive/2.5.20 Chrome/100.0.4896.160 Electron/18.3.5.4-b478491100 Safari/537.36 Channel/pckk_other_ch"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val semaphore = Semaphore(MAX_CONCURRENT)
    private val jobs = ConcurrentHashMap<String, Job>()

    private val _items = MutableStateFlow<List<OfflineEpisode>>(emptyList())
    val items: StateFlow<List<OfflineEpisode>> = _items.asStateFlow()

    private var initialized = false
    private var urlProvider: (suspend (String) -> DownloadSource?)? = null

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .retryOnConnectionFailure(true)
            // 离线分片与播放器预读使用同一经验配置：强制 HTTP/1.1，避免多个 Range
            // 请求在 HTTP/2 上被复用到同一条 TCP 连接后被单流限速。
            .protocols(listOf(Protocol.HTTP_1_1))
            .dispatcher(
                Dispatcher().apply {
                    maxRequests = 16
                    maxRequestsPerHost = 16
                }
            )
            .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
            .build()
    }

    private val parallelDownloader = EpisodeParallelDownloader(client) { fid ->
        urlProvider?.invoke(fid)
    }

    // ---------- 目录与索引 ----------

    val rootDir: File
        get() {
            val base = appCtx.getExternalFilesDir(null) ?: appCtx.filesDir
            return File(base, "downloads").apply { if (!exists()) mkdirs() }
        }

    private val indexFile: File get() = File(rootDir, INDEX_NAME)

    fun init() {
        if (initialized) return
        initialized = true
        scope.launch {
            load()
            // 上次是被系统杀掉的：状态还是「下载中」，就按断点自动接着下
            val resumed = _items.value.filter { it.status == OfflineEpisode.Status.DOWNLOADING }
            if (resumed.isNotEmpty()) {
                // 直链解析能力是 ViewModel 后一步挂上的，等它一下，别一上来就判成「解析失败」
                var waited = 0
                while (urlProvider == null && waited < 10_000) {
                    delay(200)
                    waited += 200
                }
                resumed.forEach { start(it.fid) }
            }
        }
    }

    /** 由 ViewModel 挂上「解析网盘直链」的能力（会用当前登录 Cookie） */
    fun attachUrlProvider(provider: suspend (String) -> DownloadSource?) {
        urlProvider = provider
    }

    private fun load() {
        val list = mutableListOf<OfflineEpisode>()
        if (indexFile.exists()) {
            runCatching {
                val arr = JSONArray(indexFile.readText())
                for (i in 0 until arr.length()) {
                    list.add(OfflineEpisode.fromJson(arr.getJSONObject(i)))
                }
            }.onFailure { LogUtils.d(TAG, "索引读失败 ${it.message}") }
        }
        // 文件被人从别处删了：记录也一起清掉，别留个点开就播不了的条目
        val cleaned = list.mapNotNull { ep ->
            val f = File(rootDir, ep.relPath)
            when {
                ep.status == OfflineEpisode.Status.DONE && !f.exists() -> null
                ep.status == OfflineEpisode.Status.DOWNLOADING ->
                    ep.copy(status = OfflineEpisode.Status.DOWNLOADING) // 下面自动续传
                ep.status == OfflineEpisode.Status.QUEUED ->
                    ep.copy(status = OfflineEpisode.Status.PAUSED)
                else -> ep
            }
        }
        _items.value = cleaned.sortedByDescending { it.updatedAt }
        save()
    }

    private fun save() {
        runCatching {
            val arr = JSONArray()
            _items.value.forEach { arr.put(it.toJson()) }
            val tmp = File(rootDir, "$INDEX_NAME.tmp")
            tmp.writeText(arr.toString())
            if (indexFile.exists()) indexFile.delete()
            tmp.renameTo(indexFile)
        }.onFailure { LogUtils.d(TAG, "索引写失败 ${it.message}") }
    }

    private fun update(
        fid: String,
        persist: Boolean = true,
        block: (OfflineEpisode) -> OfflineEpisode,
    ) {
        _items.value = _items.value.map { if (it.fid == fid) block(it).copy(updatedAt = System.currentTimeMillis()) else it }
        if (persist) save()
    }

    // ---------- 查询 ----------

    fun find(fid: String): OfflineEpisode? = _items.value.firstOrNull { it.fid == fid }

    fun isDone(fid: String): Boolean = find(fid)?.status == OfflineEpisode.Status.DONE

    fun localFile(fid: String): File? {
        val ep = find(fid) ?: return null
        if (ep.status != OfflineEpisode.Status.DONE) return null
        val f = File(rootDir, ep.relPath)
        return if (f.exists() && f.length() > 0) f else null
    }

    fun fileFor(seriesTitle: String, epTitle: String): File? {
        val ep = _items.value.firstOrNull {
            it.seriesTitle == seriesTitle && it.epTitle == epTitle && it.status == OfflineEpisode.Status.DONE
        } ?: return null
        val f = File(rootDir, ep.relPath)
        return if (f.exists()) f else null
    }

    /** 整机已下载了几集、共占多少字节 */
    fun doneSummary(): Pair<Int, Long> {
        var count = 0
        var size = 0L
        _items.value.forEach { ep ->
            if (ep.status == OfflineEpisode.Status.DONE) {
                count++
                size += File(rootDir, ep.relPath).length()
            }
        }
        return count to size
    }

    /** 某部剧已下载几集、共占多少字节 */
    fun seriesSummary(seriesTitle: String): Pair<Int, Long> {
        var count = 0
        var size = 0L
        _items.value.forEach { ep ->
            if (ep.seriesTitle == seriesTitle && ep.status == OfflineEpisode.Status.DONE) {
                count++
                size += File(rootDir, ep.relPath).length()
            }
        }
        return count to size
    }

    fun hasSeries(seriesTitle: String): Boolean =
        _items.value.any { it.seriesTitle == seriesTitle && it.status == OfflineEpisode.Status.DONE }

    fun freeSpaceBytes(): Long = runCatching { rootDir.usableSpace }.getOrDefault(0L)

    fun isMobileNetwork(): Boolean {
        val cm = appCtx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    // ---------- 入队 / 控制 ----------

    private fun safeName(raw: String): String =
        raw.replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), "_").trim().take(60).ifBlank { "未命名" }

    private fun relPathOf(seriesTitle: String, epTitle: String, ext: String): String =
        "${safeName(seriesTitle)}/${safeName(epTitle)}.${ext.ifBlank { "mp4" }}"

    /**
     * 把若干集加入下载队列。已完成的直接跳过，已存在的记录不重复建。
     * labelOf 负责把文件算成「第3集 XXX」这样的显示名。
     */
    fun enqueue(
        series: MediaSeries,
        files: List<QuarkFile>,
        labelOf: (QuarkFile) -> String,
    ) {
        init()
        val newOnes = mutableListOf<OfflineEpisode>()
        val current = _items.value.toMutableList()
        files.forEach { file ->
            if (file.isFolder) return@forEach
            val exist = current.firstOrNull { it.fid == file.fid }
            if (exist != null && exist.status != OfflineEpisode.Status.FAILED) return@forEach
            val epTitle = labelOf(file)
            val ext = file.name.substringAfterLast('.', "mp4").lowercase().let { if (it.length in 2..4) it else "mp4" }
            val ep = OfflineEpisode(
                fid = file.fid,
                seriesTitle = series.title,
                epTitle = epTitle,
                relPath = relPathOf(series.title, epTitle, ext),
                posterUrl = series.posterUrl,
                totalBytes = file.size,
                doneBytes = 0L,
                status = OfflineEpisode.Status.QUEUED,
            )
            if (exist != null) current.removeAll { it.fid == file.fid }
            current.add(ep)
            newOnes.add(ep)
        }
        _items.value = current
        save()
        newOnes.forEach { start(it.fid) }
    }

    fun pause(fid: String) {
        jobs.remove(fid)?.cancel()
        update(fid) { it.copy(status = OfflineEpisode.Status.PAUSED) }
    }

    fun resume(fid: String) {
        val ep = find(fid) ?: return
        if (ep.status == OfflineEpisode.Status.DONE) return
        update(fid) { it.copy(status = OfflineEpisode.Status.QUEUED, message = null) }
        start(fid)
    }

    fun removeOne(fid: String, force: Boolean = false): Boolean {
        // 正在播的那一集先不删：Android 上文件被播放器占用，删了也会播到一半出错
        if (!force && playingFid == fid) {
            synchronized(pendingDelete) { pendingDelete.add(fid) }
            return false
        }
        jobs.remove(fid)?.cancel()
        val ep = find(fid)
        if (ep != null) {
            File(rootDir, ep.relPath).delete()
            File(rootDir, ep.relPath + ".part").delete()
            File(rootDir, ep.relPath + ".part.meta.json").delete()
        }
        _items.value = _items.value.filterNot { it.fid == fid }
        save()
        return true
    }

    /** 当前正在播的那一集（由播放器登记）；离开播放页时置 null，顺手把排队等删的删掉 */
    @Volatile
    var playingFid: String? = null
        private set

    private val pendingDelete = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    fun markPlaying(fid: String?) {
        playingFid = fid
        if (fid == null) {
            val pending = synchronized(pendingDelete) {
                pendingDelete.toList().also { pendingDelete.clear() }
            }
            pending.forEach { removeOne(it, force = true) }
        }
    }

    fun removeSeries(seriesTitle: String) {
        _items.value.filter { it.seriesTitle == seriesTitle }.forEach { removeOne(it.fid) }
        File(rootDir, safeName(seriesTitle)).deleteRecursively()
    }

    fun clearAll() {
        _items.value.map { it.fid }.forEach { jobs.remove(it)?.cancel() }
        rootDir.listFiles()?.forEach { if (it.name != INDEX_NAME) it.deleteRecursively() }
        _items.value = emptyList()
        save()
    }

    // ---------- 下载 ----------

    private fun start(fid: String) {
        if (jobs[fid]?.isActive == true) return
        jobs[fid] = scope.launch {
            semaphore.withPermit { download(fid) }
        }
    }

    private suspend fun download(fid: String) {
        val ep0 = find(fid) ?: return
        if (ep0.status == OfflineEpisode.Status.DONE) return
        val target = File(rootDir, ep0.relPath)
        val part = File(rootDir, ep0.relPath + ".part")
        val metaFile = File(rootDir, ep0.relPath + ".part.meta.json")
        target.parentFile?.mkdirs()
        update(fid) { it.copy(status = OfflineEpisode.Status.DOWNLOADING, message = null) }

        var attempt = 0
        while (attempt < 2) {
            attempt++
            val resolveStartedAt = System.currentTimeMillis()
            val source = urlProvider?.invoke(fid)
            val networkType = if (isMobileNetwork()) "cellular" else "wifi_or_other"
            LogUtils.d(
                TAG,
                "解析下载直链耗时 ${System.currentTimeMillis() - resolveStartedAt}ms " +
                    "network=$networkType fid=$fid"
            )
            val url = source?.url
            if (url.isNullOrBlank()) {
                update(fid) { it.copy(status = OfflineEpisode.Status.FAILED, message = "解析下载地址失败") }
                return
            }
            var resumeBytes = if (part.exists()) part.length() else 0L
            if (ep0.totalBytes > 0L && resumeBytes > ep0.totalBytes) {
                part.delete()
                resumeBytes = 0L
            }
            if (ep0.totalBytes > resumeBytes) {
                val needBytes = ep0.totalBytes - resumeBytes
                if (rootDir.usableSpace < needBytes + MIN_FREE_SPACE_BYTES) {
                    update(fid) {
                        it.copy(status = OfflineEpisode.Status.FAILED, message = "存储空间不足")
                    }
                    return
                }
            }

            val tryParallel = metaFile.exists() ||
                (!part.exists() && ep0.totalBytes >= EpisodeParallelDownloader.MIN_PARALLEL_SIZE)
            val parallelSource = source
            if (tryParallel && parallelSource != null) {
                val result = parallelDownloader.download(
                    fid = fid,
                    initial = parallelSource,
                    part = part,
                    metaFile = metaFile,
                    knownTotal = ep0.totalBytes,
                    onTotal = { total ->
                        update(fid, persist = false) { it.copy(totalBytes = total) }
                    },
                    onProgress = { done ->
                        update(fid, persist = false) { it.copy(doneBytes = done) }
                    },
                )

                when (result) {
                    EpisodeParallelDownloader.Result.Completed -> {
                        if (target.exists()) target.delete()
                        if (part.renameTo(target)) {
                            metaFile.delete()
                            update(fid) {
                                it.copy(
                                    status = OfflineEpisode.Status.DONE,
                                    doneBytes = target.length(),
                                    totalBytes = target.length(),
                                    message = null,
                                )
                            }
                            LogUtils.d(TAG, "并行下载完成并转存 ${target.name}")
                        } else {
                            update(fid) {
                                it.copy(status = OfflineEpisode.Status.FAILED, message = "转存失败")
                            }
                        }
                        return
                    }

                    is EpisodeParallelDownloader.Result.Paused -> {
                        update(fid) {
                            it.copy(status = OfflineEpisode.Status.PAUSED, message = result.message)
                        }
                        return
                    }

                    is EpisodeParallelDownloader.Result.Failed -> {
                        update(fid) {
                            it.copy(status = OfflineEpisode.Status.FAILED, message = result.message)
                        }
                        return
                    }

                    EpisodeParallelDownloader.Result.Unsupported -> {
                        if (metaFile.exists()) {
                            update(fid) {
                                it.copy(
                                    status = OfflineEpisode.Status.FAILED,
                                    message = "下载断点信息异常，请删除任务后重试"
                                )
                            }
                            return
                        }
                        // 新任务探测发现不支持 Range 或文件太小：继续走下面的单连接下载。
                    }
                }
            }

            val req = Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .header("Referer", "https://pan.quark.cn/")
                .apply { source?.cookie?.takeIf { it.isNotBlank() }?.let { header("Cookie", it) } }
                .apply { if (resumeBytes > 0L) header("Range", "bytes=$resumeBytes-") }
                .get()
                .build()
            try {
                val resp = withContext(Dispatchers.IO) { client.newCall(req).execute() }
                resp.use { r ->
                    if (!r.isSuccessful) {
                        // 直链有时效或本地断点已越界：403/416 时丢掉断点重来一次
                        if (resumeBytes > 0L && (r.code == 403 || r.code == 416)) {
                            part.delete()
                            return@use
                        }
                        update(fid) { it.copy(status = OfflineEpisode.Status.FAILED, message = "HTTP ${r.code}") }
                        return
                    }
                    val body = r.body ?: run {
                        update(fid) { it.copy(status = OfflineEpisode.Status.FAILED, message = "响应为空") }
                        return
                    }
                    val contentRange = parseContentRange(r.header("Content-Range"))
                    val append = when {
                        resumeBytes == 0L -> r.code == 200 || r.code == 206
                        r.code == 206 -> {
                            // 不能只凭 206 就追加：个别网关会忽略 Range 或从 0 开始回片，
                            // 追加到旧断点后面会得到一个能播放但数据错位的损坏文件。
                            if (contentRange == null || contentRange.start != resumeBytes) {
                                throw java.io.IOException("断点响应区间不匹配: ${r.header("Content-Range")}")
                            }
                            true
                        }
                        // 服务端明确忽略 Range 并返回完整文件：覆盖旧 .part，不能追加。
                        r.code == 200 -> false
                        else -> throw java.io.IOException("服务器不支持断点续传 (HTTP ${r.code})")
                    }
                    val startBytes = if (append) resumeBytes else 0L
                    val contentLen = body.contentLength()
                    val expectedTotal = when {
                        contentRange?.total != null && contentRange.total > 0L -> contentRange.total
                        r.code == 200 && contentLen > 0L -> contentLen
                        r.code == 206 && contentLen > 0L -> startBytes + contentLen
                        ep0.totalBytes > 0L -> ep0.totalBytes
                        else -> -1L
                    }
                    if (expectedTotal > 0L) {
                        update(fid) { it.copy(totalBytes = expectedTotal, doneBytes = startBytes) }
                    }
                    if (!append) part.delete()
                    var naturalEof = false
                    var sessionBytes = 0L
                    val streamStartedAt = System.currentTimeMillis()
                    var firstByteAt = 0L
                    FileOutputStream(part, append).use { out ->
                        body.byteStream().use { input ->
                            val buf = ByteArray(BUFFER)
                            var lastTick = 0L
                            while (true) {
                                // 读文件是阻塞调用，不在这里主动看一眼「有没有被取消」，
                                // 用户点暂停要等下完才停；所以每片都确认一次
                                kotlin.coroutines.coroutineContext.ensureActive()
                                val n = input.read(buf)
                                if (n == -1) {
                                    naturalEof = true
                                    break
                                }
                                if (n <= 0) break
                                if (firstByteAt == 0L) firstByteAt = System.currentTimeMillis()
                                out.write(buf, 0, n)
                                sessionBytes += n
                                val done = startBytes + sessionBytes
                                val now = System.currentTimeMillis()
                                if (now - lastTick > 400L) {
                                    lastTick = now
                                    update(fid, persist = false) { it.copy(doneBytes = done) }
                                }
                            }
                            out.flush()
                            val done = startBytes + sessionBytes
                            update(fid) {
                                it.copy(
                                    doneBytes = done,
                                    totalBytes = if (expectedTotal > 0L) expectedTotal else max(it.totalBytes, done),
                                )
                            }
                            val costMs = System.currentTimeMillis() - streamStartedAt
                            if (sessionBytes > 0L && costMs > 0L) {
                                val speedMb = sessionBytes * 1000.0 / costMs / 1024.0 / 1024.0
                                val ttfbMs = if (firstByteAt > 0L) firstByteAt - streamStartedAt else -1L
                                LogUtils.d(
                                    TAG,
                                    "单连接下载速度 fid=$fid bytes=$sessionBytes " +
                                        "cost=${costMs}ms ttfb=${ttfbMs}ms " +
                                        "speed=${String.format("%.2f", speedMb)}MB/s code=${r.code}"
                                )
                            }
                        }
                    }
                    val actualBytes = part.length()
                    val sizeMatches = expectedTotal > 0L && actualBytes == expectedTotal
                    // 只有在响应流自然结束且源站未给出总大小时，才接受无长度完成，避免把断流误判成完成。
                    val sizeUnverifiedButStreamEnded = expectedTotal <= 0L && naturalEof &&
                        sessionBytes > 0L && actualBytes > 0L
                    if (actualBytes > 0L && (sizeMatches || sizeUnverifiedButStreamEnded)) {
                        if (target.exists()) target.delete()
                        if (part.renameTo(target)) {
                            update(fid) {
                                it.copy(
                                    status = OfflineEpisode.Status.DONE,
                                    doneBytes = target.length(),
                                    totalBytes = target.length(),
                                    message = null,
                                )
                            }
                            LogUtils.d(TAG, "下载完成 $fid -> ${target.name}")
                        } else {
                            update(fid) { it.copy(status = OfflineEpisode.Status.FAILED, message = "转存失败") }
                        }
                        return
                    }
                    if (expectedTotal > 0L && actualBytes > expectedTotal) {
                        part.delete()
                        update(fid) { it.copy(status = OfflineEpisode.Status.FAILED, message = "下载文件大小异常") }
                        return
                    }
                    LogUtils.d(
                        TAG,
                        "下载未完成 $fid bytes=$actualBytes expected=$expectedTotal eof=$naturalEof attempt=$attempt"
                    )
                    if (attempt >= 2) {
                        update(fid) { it.copy(status = OfflineEpisode.Status.PAUSED, message = "下载不完整，可继续") }
                        return
                    }
                    // 没下完但连接正常结束：再来一次续传
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtils.d(TAG, "下载中断 $fid ${e.javaClass.simpleName}: ${e.message}")
                if (attempt >= 2) {
                    update(fid) { it.copy(status = OfflineEpisode.Status.PAUSED, message = "网络中断，可继续") }
                    return
                }
            }
        }
        // 两次都没成
        val cur = find(fid)
        if (cur != null && cur.status != OfflineEpisode.Status.DONE) {
            update(fid) { it.copy(status = OfflineEpisode.Status.PAUSED, message = "已暂停，可继续") }
        }
    }

    private data class ContentRange(val start: Long, val end: Long?, val total: Long?)

    private fun parseContentRange(value: String?): ContentRange? {
        if (value.isNullOrBlank()) return null
        val match = CONTENT_RANGE_REGEX.find(value) ?: return null
        return runCatching {
            val start = match.groupValues[1].toLong()
            val end = match.groupValues[2].takeIf { it.isNotBlank() }?.toLong()
            val total = match.groupValues[3].takeIf { it != "*" }?.toLong()
            if (end != null && end < start) null else ContentRange(start, end, total)
        }.getOrNull()
    }

    fun formatSize(bytes: Long): String {
        if (bytes <= 0) return "0 MB"
        val gb = bytes / 1024.0 / 1024.0 / 1024.0
        val locale = java.util.Locale.US
        return if (gb >= 1.0) String.format(locale, "%.1f GB", gb)
        else String.format(locale, "%.0f MB", bytes / 1024.0 / 1024.0)
    }
}

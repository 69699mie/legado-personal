package io.legado.app.ui.main.video.proxy

import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

class VideoDownloadManager(private val client: OkHttpClient) {

    // 分片下载专用客户端（不继承全局 client 的磁盘缓存）：
    // - forceHttp1=true 强制 HTTP/1.1；false 保留 h2 多路复用（仅用于对照实验）
    // - noPool=true  每片新建连接、用完即废；false 走连接池
    // - readTimeoutSec 读超时：8s 快速放弃僵尸连接，60s 为旧行为
    private var curClient: OkHttpClient? = null
    private var curKey: String = ""

    @Synchronized
    private fun httpClient(): OkHttpClient {
        val key = "$forceHttp1|$noPool|$readTimeoutSec"
        curClient?.let { if (curKey == key) return it }
        val b = client.newBuilder()
            .cache(null)
            .retryOnConnectionFailure(true)
            // 关键：OkHttp 默认 maxRequestsPerHost=5，16 个分片里只有 5 个真正在跑，
            // 其余在 Dispatcher 里排队（打点里 并发峰16 只是"已启动"，不是"在飞"）。
            .dispatcher(okhttp3.Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 64
            })
        if (forceHttp1) {
            b.protocols(listOf(Protocol.HTTP_1_1))
        }
        if (noPool) {
            // 每片一条新连接、用完即废：对齐 curl 的成功模式，避免复用半死连接
            b.connectionPool(ConnectionPool(0, 1, TimeUnit.NANOSECONDS))
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(readTimeoutSec.toLong(), TimeUnit.SECONDS)
                .callTimeout(0, TimeUnit.MILLISECONDS)
        } else {
            b.connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(readTimeoutSec.toLong(), TimeUnit.SECONDS)
                .callTimeout(0, TimeUnit.MILLISECONDS)
        }
        return b.build().also {
            curClient = it
            curKey = key
        }
    }

    data class DownloadTask(
        @Volatile var url: String,
        val headers: Map<String, String>,
        val totalLength: Long,
        val file: File,
        val downloadedRanges: MutableList<LongRange> = mutableListOf(),
        // 已排产（已提交 / 正在下 / 已下完）的区间。用「从请求位置起的第一处空缺」来排新任务，
        // 既不会重复排同一段，也不会因为某段失败而在中间留永远补不上的洞。
        val scheduledRanges: MutableList<LongRange> = mutableListOf(),
        val running: AtomicBoolean = AtomicBoolean(true),
        val writeLock: ReentrantLock = ReentrantLock(),
        val condition: java.util.concurrent.locks.Condition = writeLock.newCondition(),
        val refreshUrl: (suspend () -> String?)? = null,
        // 播放器最近一次读到的位置，用于「片下完之后」按读点补窗
        @Volatile var lastReadStart: Long = 0L,
        // 当前预读线程档位，补窗时沿用
        @Volatile var readAhead: Int = 6,
        // 本任务最近一次请求拿到的 HTTP 状态码（-1 = 异常/读超时，0 = 未知）。
        // 用它判断「这张票到底是不是过期了」，而不是看全局的 lastCode（多线程会串号）。
        @Volatile var code: Int = 0
    )

    private val tasks = ConcurrentHashMap<String, DownloadTask>()
    // 最近一次 HTTP 状态码，排障用
    private val lastCode = java.util.concurrent.atomic.AtomicInteger(0)
    // 线程池 24、排产窗口 16：正常播放只占 16 条连接（窗口限制），
    // 多出来的 8 条专门给「播放器临时发起的另一处请求」用——起播时的 moov 尾块、seek 后的新位置，
    // 否则这些请求会被已经占满线程池的预读挡住，实测尾块要多等 1.4 秒。
    private val executor = Executors.newFixedThreadPool(24) { r ->
        Thread(r, "proxy-range-dl").apply { isDaemon = true }
    }

    fun startTask(
        id: String,
        url: String,
        headers: Map<String, String>,
        totalLength: Long,
        cacheFile: File,
        refreshUrl: (suspend () -> String?)? = null
    ) {
        if (tasks.containsKey(id)) return
        if (totalLength <= 0L) return

        if (!cacheFile.exists()) {
            cacheFile.parentFile?.mkdirs()
            RandomAccessFile(cacheFile, "rw").use { it.setLength(totalLength) }
        }

        val task = DownloadTask(
            url = url,
            headers = headers,
            totalLength = totalLength,
            file = cacheFile,
            refreshUrl = refreshUrl
        )
        tasks[id] = task
        // 换集/重开：旧票作废，清掉复用缓存
        synchronized(refreshLock) { refreshCache.remove(id) }
    }

    // 🌟 增加 downloadThreads 参数，支持并发预读
    fun downloadRangeAsync(id: String, start: Long, downloadThreads: Int) {
        val task = tasks[id] ?: return
        if (start < 0 || start >= task.totalLength) return

        // 记住播放器最近读点与线程档位：片下完之后靠它们补窗
        task.lastReadStart = start
        task.readAhead = downloadThreads

        val readAheadCount = downloadThreads.coerceIn(1, 16)
        val lastByte = task.totalLength - 1
        val ranges = ArrayList<Pair<Long, Long>>(readAheadCount)

        // 排产窗口的起点是「已下载数据的连续末端」，不是请求位置。
        // 这样窗口宽度固定为 readAheadCount 片（16 档就是 16×1MB=16MB 预读），
        // 不会因为播放器每读一小段就往前顶、把整部片子提前排完。
        // 第一段**从请求位置开始**，其后按 CHUNK_SIZE 对齐向后：
        // 如果分片永远按文件 0 点对齐，播放器要的第一个字节可能落在片内接近 1MB 处，
        // 增量登记再快也得先把片头那部分下完。从 start 起下，真正要读的字节最早落盘。
        task.writeLock.withLock {
            mergeRanges(task.downloadedRanges)
            mergeRanges(task.scheduledRanges)
            val downloadedEnd = task.downloadedRanges
                .firstOrNull { start in it.first..it.last }?.last ?: (start - 1)
            var cursor = maxOf(downloadedEnd + 1, start)
            var examined = 0
            while (examined < readAheadCount && cursor <= lastByte) {
                val rangeEnd = ((cursor / CHUNK_SIZE + 1) * CHUNK_SIZE - 1).coerceAtMost(lastByte)
                // 已排产、或已真正落盘，都算覆盖 —— 否则补窗时会把下好的片再下一遍
                val covered = task.scheduledRanges.any { it.first <= cursor && it.last >= rangeEnd } ||
                        task.downloadedRanges.any { it.first <= cursor && it.last >= rangeEnd }
                if (!covered) {
                    ranges.add(cursor to rangeEnd)
                    task.scheduledRanges.add(cursor..rangeEnd)
                }
                cursor = rangeEnd + 1
                examined++
            }
            mergeRanges(task.scheduledRanges)
        }

        for ((rangeStart, rangeEnd) in ranges) {
            executor.execute {
                val need = rangeEnd - rangeStart + 1
                var done = 0L
                var attempts = 0
                ProxyStats.onChunkStart()
                try {
                    val t0 = System.currentTimeMillis()
                    if (legacyNoResume) {
                        // 旧形态（对照用）：一次性下整片，失败只刷新直链重下一次，不续传
                        done = downloadRange(id, task, rangeStart, rangeEnd)
                        if (done < need) {
                            android.util.Log.d(
                                "VideoDL",
                                "chunk fail(legacy) id=$id start=$rangeStart chunk=$rangeStart cost=${System.currentTimeMillis() - t0}ms code=${lastCode.get()}"
                            )
                            task.refreshUrl?.let { refresh ->
                                val newUrl = kotlinx.coroutines.runBlocking { refresh() }
                                if (newUrl != null) {
                                    task.url = newUrl
                                    done = downloadRange(id, task, rangeStart, rangeEnd)
                                    android.util.Log.d("VideoDL", "retry after refresh id=$id chunk=$rangeStart done=$done/$need")
                                }
                            }
                        }
                    } else {
                        while (done < need && task.running.get()) {
                            val got = downloadRange(id, task, rangeStart + done, rangeEnd)
                            if (got > 0) done += got
                            if (done >= need) break
                            // 半途失败（读超时 / 连接被掐 / 直链过期）：已落盘的部分保留，换连接从断点续下
                            android.util.Log.d(
                                "VideoDL",
                                "chunk 中断 id=$id chunk=$rangeStart-$rangeEnd done=$done/$need " +
                                    "cost=${System.currentTimeMillis() - t0}ms code=${task.code} attempts=$attempts"
                            )
                            if (attempts >= MAX_CHUNK_ATTEMPTS) break
                            // ⚠️ 直链 25 分钟才过期一次，读超时/连接被掐换一张新票也是同样的拥塞，
                            // 换了没有任何帮助，只会在几秒内把「取直链」接口打成异常的调用尖峰。
                            // 所以只有服务端明确说票失效（401/403/412）才换票，其余情况继续用这张票。
                            val expired = task.code == 401 || task.code == 403 || task.code == 412
                            if (!expired) noteLinkFailure()
                            if (expired) {
                                // 熔断：一片接一片全在超时，说明是链路/服务抖动，不是票过期。
                                // 这种时候换票一样慢，还白挨一次接口调用 —— 等风头过去再用原票重试。
                                if (inFailureStorm()) {
                                    android.util.Log.d("VideoDL", "换票熔断 id=$id 同时失败过多，本轮不换票")
                                    try {
                                        Thread.sleep(1_500L)
                                    } catch (_: InterruptedException) {
                                        break
                                    }
                                } else {
                                    val newUrl = refreshUrlDeduped(id, task) ?: break
                                    task.url = newUrl
                                }
                            } else {
                                // 同一张票重试：递增退避，避免 16 片在同一个瞬间一起重新开火
                                val backoff = (400L shl attempts.coerceAtMost(3)).coerceAtMost(3_000L)
                                try {
                                    Thread.sleep(backoff)
                                } catch (_: InterruptedException) {
                                    break
                                }
                            }
                            attempts++
                        }
                        if (done >= need && System.currentTimeMillis() - t0 > 8_000L) {
                            android.util.Log.d("VideoDL", "slow chunk id=$id chunk=$rangeStart cost=${System.currentTimeMillis() - t0}ms")
                        }
                    }
                } finally {
                    ProxyStats.onChunkEnd()
                    val filled = done >= need
                    task.writeLock.withLock {
                        if (filled) {
                            // ⚠️ 这片已经下完（字节早已登记进 downloadedRanges），必须从
                            // scheduledRanges 里摘掉。以前一直留着，它就永久占住预读窗口里的
                            // 一个位置：首轮 16 片陆续下完后，补排时这 16 个位置全被判「已覆盖」，
                            // 新片一片也排不进来 —— 现场就表现为连接池里 8 条空闲连接干躺着、
                            // 真正在飞的只剩最后 2～3 片，聚合吞吐从 curl 的 4.6MB/s 掉到 1.0MB/s。
                            subtractRange(task.scheduledRanges, rangeStart, rangeEnd)
                        } else {
                            // 只撤销「没下到的那一段」，已落盘的保留，下次不必重下
                            subtractRange(task.scheduledRanges, rangeStart + done, rangeEnd)
                            subtractRange(task.downloadedRanges, rangeStart + done, rangeEnd)
                        }
                    }
                    if (!filled) {
                        android.util.Log.d("VideoDL", "chunk 放弃 id=$id chunk=$rangeStart-$rangeEnd done=$done/$need")
                    }
                    // 无论下完还是放弃，都立刻按播放器最新读点补一次窗：
                    // 让刚空出来的线程/连接马上接到新片，而不是等下一次播放器请求才补。
                    // legacyNoResume 是对照档（=最原始行为），保持不补窗。
                    if (!legacyNoResume && task.running.get()) {
                        downloadRangeAsync(id, task.lastReadStart, task.readAhead)
                    }
                }
            }
        }
    }

    /** 从 ranges 里挖掉 [from, to]，其余部分保留（含被切断的片段）。 */
    private fun subtractRange(ranges: MutableList<LongRange>, from: Long, to: Long) {
        if (from > to) return
        if (ranges.isEmpty()) return
        val out = ArrayList<LongRange>(ranges.size + 1)
        for (r in ranges) {
            if (r.last < from || r.first > to) {
                out.add(r)
            } else {
                if (r.first < from) out.add(r.first..(from - 1))
                if (r.last > to) out.add((to + 1)..r.last)
            }
        }
        ranges.clear()
        ranges.addAll(out)
        mergeRanges(ranges)
    }

    /**
     * 把「已经真正落盘的字节」登记成可读区间并唤醒等数据的代理请求。
     * 以前只在整块下完才登记，导致播放器必须等满一整块（1MB）才拿到第一个字节；
     * 起播/seek 到没缓存的位置时就是这个等待在转圈。改成边写边登记（每 PROGRESS_STEP 一次），
     * 首字节等待就从「等一整块」变成「等第一小段」。
     */
    private fun markProgress(task: DownloadTask, start: Long, end: Long) {
        if (end < start) return
        task.writeLock.withLock {
            task.downloadedRanges.add(start..end)
            mergeRanges(task.downloadedRanges)
            task.condition.signalAll()
        }
    }

    // 返回本次实际写入的字节数（0..need）。失败不清零已写入的部分，由调用方从断点续下。
    private fun downloadRange(
        id: String,
        task: DownloadTask,
        start: Long,
        end: Long
    ): Long {
        val need = end - start + 1
        // 网络侧测速：并发数、单连接速度、TTFB、失败 —— 只统计，不影响行为
        val tStart = System.currentTimeMillis()
        var tFirstByte = 0L
        var totalRead = 0L
        try {
            val req = Request.Builder()
                .url(task.url)
                .header("Range", "bytes=$start-$end")
                .apply { task.headers.forEach { (k, v) -> header(k, v) } }
                .build()

            httpClient().newCall(req).execute().use { res ->
                lastCode.set(res.code)
                task.code = res.code
                // 验证包里把「真实直链 + 协议 + 关键响应头」各打一次，用于外部对照测速
                if (io.legado.app.BuildConfig.TEST_HOOKS && urlDumpLeft.getAndDecrement() > 0) {
                    android.util.Log.d(
                        "UrlDump",
                        "url=${task.url}\nproto=${res.protocol} code=${res.code} " +
                            "server=${res.header("Server")} cache=${res.header("X-Cache")} " +
                            "len=${res.header("Content-Length")} range=${res.header("Content-Range")} " +
                            "hdr=${task.headers.keys}"
                    )
                }
                if (!res.isSuccessful) {
                    val bodyHead = runCatching { res.body?.string()?.take(160) }.getOrNull()
                    android.util.Log.d("VideoDL", "http fail code=${res.code} start=$start end=$end body=$bodyHead url=${task.url.take(90)}")
                    ProxyStats.onChunkFail(res.code, System.currentTimeMillis() - tStart)
                    return totalRead
                }
                val body = res.body ?: run {
                    android.util.Log.d("VideoDL", "http ok 但 body 为空 start=$start code=${res.code}")
                    ProxyStats.onChunkFail(0, System.currentTimeMillis() - tStart)
                    return totalRead
                }
                val contentRange = parseContentRange(res.header("Content-Range"))
                if (res.code == 206 && (
                        contentRange == null ||
                            contentRange.start != start ||
                            (contentRange.end != null && contentRange.end != end)
                        )
                ) {
                    android.util.Log.d(
                        "VideoDL",
                        "拒绝写入不匹配的分片响应 id=$id requested=$start-$end " +
                            "range=${res.header("Content-Range")}"
                    )
                    task.code = 416
                    ProxyStats.onChunkFail(416, System.currentTimeMillis() - tStart)
                    return totalRead
                }

                RandomAccessFile(task.file, "rw").use { raf ->
                    raf.seek(start)
                    val buffer = ByteArray(BUFFER_SIZE)
                    var lastMarked = 0L
                    body.byteStream().use { input ->
                        // 某些 CDN/网关会忽略 Range 并以 200 返回完整文件。请求起点不在 0 时，
                        // 必须先跳过文件前缀，不能把响应开头写到 raf.seek(start) 的位置。
                        if (res.code == 200 && start > 0L) {
                            var skipped = 0L
                            while (skipped < start && task.running.get()) {
                                val toSkip = minOf(buffer.size.toLong(), start - skipped).toInt()
                                val read = input.read(buffer, 0, toSkip)
                                if (read == -1) break
                                skipped += read
                            }
                            if (skipped < start) {
                                android.util.Log.d(
                                    "VideoDL",
                                    "完整响应跳过前缀失败 id=$id start=$start skipped=$skipped"
                                )
                                return@use
                            }
                        }
                        while (task.running.get() && totalRead < need) {
                            val toRead = minOf(buffer.size.toLong(), need - totalRead).toInt()
                            val read = input.read(buffer, 0, toRead)
                            if (read == -1) break
                            if (tFirstByte == 0L) tFirstByte = System.currentTimeMillis()
                            raf.write(buffer, 0, read)
                            totalRead += read
                            throttleRead(read)
                            if (totalRead - lastMarked >= PROGRESS_STEP) {
                                markProgress(task, start, start + totalRead - 1)
                                lastMarked = totalRead
                            }
                        }
                    }
                }
                val ok = totalRead >= need
                if (ok) {
                    task.writeLock.withLock {
                        task.downloadedRanges.add(start..end)
                        mergeRanges(task.downloadedRanges)
                        task.condition.signalAll()
                    }
                } else {
                    android.util.Log.d(
                        "VideoDL",
                        "short read start=$start end=$end read=$totalRead need=$need code=${res.code} " +
                            "停下原因=${if (!task.running.get()) "task已停止" else "流提前结束"}"
                    )
                    if (totalRead > 0) markProgress(task, start, start + totalRead - 1)
                }
                ProxyStats.onChunk(
                    totalRead,
                    System.currentTimeMillis() - tStart,
                    if (tFirstByte == 0L) -1L else tFirstByte - tStart,
                    ok
                )
            }
        } catch (e: Exception) {
            android.util.Log.d(
                "VideoDL",
                "exception start=$start end=$end ${e.javaClass.simpleName}: ${e.message} read=$totalRead"
            )
            // 已写进文件的字节照样登记成可读，避免断点续下时中间留洞
            if (totalRead > 0) markProgress(task, start, start + totalRead - 1)
            task.code = -1   // 异常/读超时：不是票过期，重试不换票
            ProxyStats.onChunkFail(-1, System.currentTimeMillis() - tStart)
        }
        return totalRead
    }

    private fun mergeRanges(ranges: MutableList<LongRange>) {
        if (ranges.size < 2) return
        ranges.sortBy { it.first }
        val merged = mutableListOf<LongRange>()
        var current = ranges[0]
        for (i in 1 until ranges.size) {
            val next = ranges[i]
            if (next.first <= current.last + 1) {
                current = current.first..maxOf(current.last, next.last)
            } else {
                merged.add(current)
                current = next
            }
        }
        merged.add(current)
        ranges.clear()
        ranges.addAll(merged)
    }

    fun getDownloadedRange(id: String, start: Long): Long {
        val task = tasks[id] ?: return -1L
        task.writeLock.withLock {
            mergeRanges(task.downloadedRanges)
            for (range in task.downloadedRanges) {
                if (start in range.first..range.last) return range.last
            }
        }
        return -1L
    }

    fun awaitData(id: String, start: Long, timeoutMs: Long = 30000L): Boolean {
        val task = tasks[id] ?: return false
        task.writeLock.withLock {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (task.running.get() && getDownloadedRange(id, start) == -1L) {
                val remain = deadline - System.currentTimeMillis()
                if (remain <= 0) return false
                try {
                    task.condition.await(remain, java.util.concurrent.TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                    return false
                }
            }
            return getDownloadedRange(id, start) != -1L
        }
    }

    // ---- 失败风暴熔断 ----
    // 10 秒内 ≥8 个分片出现「链路类失败」（读超时/断连，不含 401/403/412），
    // 说明问题在链路而不是票过期。这期间即使收到 403 也不换票：
    // 换一张新票走的是同一张网、同一个 CDN，一样慢，只会白白多打一次接口。
    private val stormLock = Any()
    private val linkFails = ArrayList<Long>()

    private fun pruneFails(now: Long) {
        while (linkFails.isNotEmpty() && linkFails[0] < now - STORM_WINDOW_MS) linkFails.removeAt(0)
    }

    private fun noteLinkFailure() {
        val now = System.currentTimeMillis()
        synchronized(stormLock) {
            linkFails.add(now)
            pruneFails(now)
        }
    }

    private fun inFailureStorm(): Boolean {
        val now = System.currentTimeMillis()
        synchronized(stormLock) {
            pruneFails(now)
            return linkFails.size >= STORM_FAILS
        }
    }

    // ---- 换票（取直链）收敛：单飞 + 30 秒复用 + 递增退避 ----
    // 背景：直链约 25 分钟才过期一次。以前的写法是「任何失败都换票」，
    // 16 片同时失败就会在几秒内打出几十次 file/download 调用，
    // 这既没用（拥塞/读超时换票照样慢），又会把账号打成异常调用尖峰。
    private val refreshLock = Any()
    private val refreshCache = HashMap<String, Pair<Long, String>>()  // id -> (时间戳, 直链)
    private val refreshInFlight = HashMap<String, java.util.concurrent.CountDownLatch>()

    /**
     * 只在票真失效（401/403/412）时调用。
     * 同一 fid 30 秒内复用上一次拿到的直链；多个片同时要换票时只发一次请求，其余等结果。
     * 最坏情况下 16 片一起失败，接口调用也只有 1～2 次。
     */
    private fun refreshUrlDeduped(id: String, task: DownloadTask): String? {
        val now = System.currentTimeMillis()
        var waiter: java.util.concurrent.CountDownLatch? = null
        synchronized(refreshLock) {
            val cached = refreshCache[id]
            if (cached != null && now - cached.first < REFRESH_REUSE_MS) return cached.second
            waiter = refreshInFlight[id]
            if (waiter == null) refreshInFlight[id] = java.util.concurrent.CountDownLatch(1)
        }
        val w = waiter
        if (w != null) {
            // 已有别的片在换票：等它把新票挂上来，别一起去挤接口
            try {
                w.await(8, java.util.concurrent.TimeUnit.SECONDS)
            } catch (_: InterruptedException) {
                return null
            }
            val cached = synchronized(refreshLock) { refreshCache[id] }
            if (cached != null && System.currentTimeMillis() - cached.first < REFRESH_REUSE_MS) {
                return cached.second
            }
            android.util.Log.d("VideoDL", "换票等待超时 id=$id")
            return null
        }
        var fresh: String? = null
        try {
            val refresh = task.refreshUrl
            if (refresh != null) {
                fresh = kotlinx.coroutines.runBlocking { refresh() }
            }
        } catch (e: Exception) {
            android.util.Log.d("VideoDL", "换票异常 id=$id ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            val newUrl = fresh
            val latch = synchronized(refreshLock) {
                val l = refreshInFlight.remove(id)
                if (newUrl != null) refreshCache[id] = System.currentTimeMillis() to newUrl
                l
            }
            latch?.countDown()
        }
        android.util.Log.d("VideoDL", "换票 id=$id ok=${fresh != null}")
        return fresh
    }

    fun stopTask(id: String) {
        tasks.remove(id)?.running?.set(false)
        synchronized(refreshLock) { refreshCache.remove(id) }
    }

    fun stopAll() {
        tasks.keys.toList().forEach { stopTask(it) }
    }

    companion object {
        // 分片下载一律走 HTTP/1.1：16 条 Range 请求若多路复用到同一条 TCP（h2），
        // 实测单流只有 0.06–0.12MB/s、聚合 ~1MB/s（PC/手机、OkHttp/Python 均复现），
        // 而分开连接时单流 0.4–0.8MB/s、聚合 4–6MB/s。2160p 需要 1.03MB/s，
        // h2 的聚合正好卡在需求线上，缓冲被吃光就表现为「卡 1–2 秒再自愈」。
        @Volatile
        var forceHttp1: Boolean = true

        // 生产值 false：复用连接（h1 下复用是安全的，且省掉每片 0.4–0.6s 握手）
        @Volatile
        var noPool: Boolean = false

        // 生产值 10s：连接被对端静默丢弃时 10s 内放弃重来，不再占着线程干等 60s
        @Volatile
        // 读超时只约束「两次读到数据之间的空档」，不是整片总时长（callTimeout 恒为 0）。
        // 10s 会把慢但仍活着的流砍掉重来，反而损失吞吐；20s 足够判死僵尸连接，又不会误杀。
        var readTimeoutSec: Int = 20

        // 生产值 false：失败后从断点续下（已落盘的字节不重下）
        @Volatile
        var legacyNoResume: Boolean = false

        // 测试钩子：全局限速（KB/s），0 = 不限速（生产恒为 0，只能由 adb 的 netlimit 命令注入）。
        // 用共享令牌桶模拟「链路只有这么宽」，所有分片线程一起受同一个额度约束，
        // 这样测的是「供给低于需求时 App 的表现」，和被运营商限速时的数据面形态一致。
        @Volatile
        var rateLimitKBps: Int = 0

        private val rateLock = Any()
        /** 下一个可用时刻（绝对，纳秒）。用它做严格排程，欠账不会被「睡够 3 秒」抹掉。 */
        private var rateNextNs = 0L

        /**
         * 每读到一段就按全局令牌桶节流；rateLimitKBps=0 时直接返回，零开销。
         *
         * 关键点是**不许抹账**：老实现欠账超过 3 秒就只睡 3 秒然后把令牌清零，
         * 相当于凭空免掉一部分债，实测 4MB/s 档会跑到 5.0–5.5MB/s（130%），
         * 弱网模拟失真。现在改成按「绝对放行时刻」排队：每次读先把这段的额度
         * 加到 rateNextNs 上，谁排在后面谁睡到自己的时刻，长期平均严格等于设定值。
         * 单次等待上限由「单次读取字节/速率」决定（128KB ÷ 1MB/s ≈ 125ms），
         * 不会出现长睡；也仍然发生在 read 返回之后，不占 socket 读超时。
         */
        internal fun throttleRead(bytes: Int) {
            val kbps = rateLimitKBps
            if (kbps <= 0 || bytes <= 0) return
            val rate = kbps.toDouble() * 1024.0
            synchronized(rateLock) {
                val now = System.nanoTime()
                if (rateNextNs < now) rateNextNs = now
                val needNs = (bytes.toDouble() / rate * 1_000_000_000.0).toLong()
                rateNextNs += needNs
                val waitNs = rateNextNs - now
                if (waitNs > 0) {
                    try {
                        Thread.sleep(waitNs / 1_000_000L, (waitNs % 1_000_000L).toInt())
                    } catch (_: InterruptedException) {
                    }
                }
            }
        }

        // 失败风暴熔断参数：10 秒窗口内累计 8 次链路类失败即判定「问题在链路，不在票」
        private const val STORM_WINDOW_MS = 10_000L
        private const val STORM_FAILS = 8
        // 同一 fid 的直链复用窗口：直链约 25 分钟有效，这里只用 30 秒，
        // 目的是把「16 片同时换票」收敛成一次调用，同时保留对真过期的敏感度。
        private const val REFRESH_REUSE_MS = 30_000L
        // 单片最多重试次数：保持 5 次不动（抗抖动能力不降），
        // 换票次数靠「只在 401/403/412 才换 + 单飞复用」压住。
        private const val MAX_CHUNK_ATTEMPTS = 5
        /**
         * 预读线程档位：全自动。
         * 起播前先用文件名猜（Quark 的文件名几乎都带 2160p/4K 这类标记）：
         * 4K → 16 条；其余（1080p/720p/认不出来）→ 10 条。
         * 起播后 ExoPlayer 会报出真实画面高度，再由 [threadsForHeight] 校正一次，
         * 文件名没写分辨率的也能落对档位。setting>0 只留给内部对照实验用。
         */
        fun resolveThreads(setting: Int, fileName: String?): Int {
            if (setting > 0) return setting.coerceIn(1, 16)
            val n = fileName?.lowercase() ?: ""
            val is4k = n.contains("2160") || n.contains("4k") || n.contains("3840") || n.contains("uhd")
            return if (is4k) 16 else 10
        }

        /** 按播放器报出的真实画面高度定档：≥1800 当 4K，≥900 当 1080p，其余小窗/低清给 6 条。 */
        fun threadsForHeight(height: Int): Int = when {
            height >= 1800 -> 16
            height >= 900 -> 10
            height > 0 -> 6
            else -> 10
        }

        // 分片大小保持 1MB。实测把分片放大到 4MB 会让「顺序可用」的推进速度
        // 掉到 216KB/s（播放器要 0.83~1.2MB/s），因为播放器只能从「从读点起连续的那一段」里读，
        // 而这一段只能由一条连接按序写出来——分片越大，等这一条连接的时间越长。
        private const val CHUNK_SIZE = 1L * 1024 * 1024
        private const val BUFFER_SIZE = 128 * 1024
        // 边下边登记的粒度：每写满这么多字节就把已落盘区间登记为可读，唤醒等待中的代理请求。
        // 取一个缓冲区大小，首字节等待从「等满一整片（约 4 秒）」降到「等 128KB（约 1 秒内）」。
        private const val PROGRESS_STEP = 128L * 1024
        // 验证包用：前 2 个分片把直链和响应头打进 logcat，之后不再打
        private val urlDumpLeft = java.util.concurrent.atomic.AtomicInteger(2)

        private val CONTENT_RANGE_REGEX =
            Regex("""bytes\s+(\d+)-(\d*)\s*/(\d+|\*)""", RegexOption.IGNORE_CASE)

        internal data class ContentRange(val start: Long, val end: Long?, val total: Long?)

        internal fun parseContentRange(value: String?): ContentRange? {
            if (value.isNullOrBlank()) return null
            val match = CONTENT_RANGE_REGEX.find(value) ?: return null
            return runCatching {
                val start = match.groupValues[1].toLong()
                val end = match.groupValues[2].takeIf { it.isNotBlank() }?.toLong()
                val total = match.groupValues[3].takeIf { it != "*" }?.toLong()
                if (end != null && end < start) null else ContentRange(start, end, total)
            }.getOrNull()
        }
    }
}
package io.legado.app.ui.main.video.proxy

import fi.iki.elonen.NanoHTTPD
import io.legado.app.constant.AppLog
import java.io.File
import java.io.RandomAccessFile

class LocalProxyServer(
    private val downloadManager: VideoDownloadManager
) : NanoHTTPD(0) {

    // 并发容器：serve() 在 NanoHTTPD 线程里读，registerVideo/updateVideoThreads 在主线程里写
    private val registry = java.util.concurrent.ConcurrentHashMap<String, VideoInfo>()

    data class VideoInfo(
        val url: String,
        val headers: Map<String, String>,
        val file: File,
        val totalLength: Long,
        val downloadThreads: Int,
        val refreshUrl: (suspend () -> String?)?
    )

    fun registerVideo(
        id: String,
        url: String,
        headers: Map<String, String>,
        file: File,
        totalLength: Long,
        downloadThreads: Int,
        refreshUrl: (suspend () -> String?)? = null
    ) {
        registry[id] = VideoInfo(url, headers, file, totalLength, downloadThreads, refreshUrl)
    }

    fun proxyUrlFor(id: String): String =
        "http://127.0.0.1:$listeningPort/$id"

    /**
     * 线程数（预读窗口片数）改了要即时生效：
     * 只替换登记值，不重建任务、不重新起播，当前这一集从下一个请求起按新片数排产。
     */
    fun updateVideoThreads(id: String, downloadThreads: Int) {
        registry[id]?.let { info ->
            if (info.downloadThreads != downloadThreads) {
                registry[id] = info.copy(downloadThreads = downloadThreads)
                android.util.Log.d("Proxy", "线程数更新 id=$id threads=$downloadThreads")
            }
        }
    }

    override fun serve(session: IHTTPSession): Response {
        val id = session.uri.removePrefix("/").substringBefore("?")
        val info = registry[id]
            ?: return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Not Found")

        val rangeHeader = session.headers["range"]
        var start = 0L
        var end = info.totalLength - 1

        if (rangeHeader != null) {
            val match = Regex("bytes=(\\d+)-(\\d*)").find(rangeHeader)
            if (match != null) {
                start = match.groupValues[1].toLong()
                if (match.groupValues[2].isNotEmpty()) {
                    end = match.groupValues[2].toLong()
                }
            }
        }

        downloadManager.startTask(
            id, info.url, info.headers, info.totalLength, info.file, info.refreshUrl
        )

        // 发起按需下载及多线程预读
        val tReq = System.currentTimeMillis()
        downloadManager.downloadRangeAsync(id, start, info.downloadThreads)

        if (!downloadManager.awaitData(id, start, 60_000L)) {
            val wait = System.currentTimeMillis() - tReq
            android.util.Log.d(
                "Proxy",
                "not ready id=$id start=$start wait=${wait}ms range=${rangeHeader ?: "-"}"
            )
            ProxyStats.onNotReady(start, wait)
            return newFixedLengthResponse(Response.Status.RANGE_NOT_SATISFIABLE, "text/plain", "Range Not Ready")
        }
        val waitMs = System.currentTimeMillis() - tReq
        android.util.Log.d("Proxy", "serve id=$id start=$start end=$end wait=${waitMs}ms range=${rangeHeader ?: "-"}")

        val availableEnd = downloadManager.getDownloadedRange(id, start)
        if (availableEnd == -1L || availableEnd < start) {
            return newFixedLengthResponse(Response.Status.RANGE_NOT_SATISFIABLE, "text/plain", "Range Not Ready")
        }
        if (end > availableEnd) end = availableEnd

        val length = end - start + 1
        if (length <= 0) {
            return newFixedLengthResponse(Response.Status.RANGE_NOT_SATISFIABLE, "text/plain", "Invalid Range")
        }

        // 只统计，不改变行为
        ProxyStats.onServe(start, length, availableEnd - start, waitMs, info.downloadThreads)

        return try {
            val raf = RandomAccessFile(info.file, "r")
            raf.seek(start)

            val inputStream = object : java.io.InputStream() {
                private var remaining = length
                override fun read(): Int {
                    if (remaining <= 0) return -1
                    val b = raf.read()
                    if (b != -1) remaining--
                    return b
                }
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (remaining <= 0) return -1
                    val toRead = minOf(len.toLong(), remaining).toInt()
                    val read = raf.read(b, off, toRead)
                    if (read > 0) remaining -= read
                    return read
                }
                override fun close() {
                    super.close()
                    raf.close()
                }
            }

            val response = newFixedLengthResponse(Response.Status.PARTIAL_CONTENT, "video/mp4", inputStream, length)
            response.addHeader("Accept-Ranges", "bytes")
            response.addHeader("Content-Range", "bytes $start-$end/${info.totalLength}")
            response.addHeader("Content-Length", length.toString())
            response
        } catch (e: Exception) {
            newFixedLengthResponse(Response.Status.INTERNAL_ERROR, "text/plain", e.message ?: "Internal Error")
        }
    }

    fun unregisterAll() {
        ProxyStats.reset()
        registry.keys.toList().forEach { downloadManager.stopTask(it) }
        registry.values.forEach { info ->
            runCatching {
                if (info.file.exists()) info.file.delete()
            }
        }
        registry.clear()
    }
}

/**
 * 播放链路诊断计数器 —— 只统计，不改任何行为。
 *
 * 目的：验证「代理把每个响应截断到已下载末端 → 播放器高频重发小请求 → 起播/播放期反复饥饿」
 * 这一假设。每 15 秒向 AppLog（App 内「日志」页可见，无需 adb）和 logcat 各写一行汇总。
 *
 * 关注三列：
 * - req/s 与 peak：播放器每秒发多少次请求。若稳定在个位数以上，说明响应确实被切碎。
 * - 响应 len 分布：<256K 占比高 = 每次只拿到一小段，LoadControl 的 30 秒缓冲从未真正攒起来。
 * - 预读余量 ahead：响应发出时代理比读点领先多少。接近 0 说明下载前沿被追上了。
 */
internal object ProxyStats {

    private const val FLUSH_MS = 15_000L
    private const val DETAIL_LIMIT = 12

    private val lock = Any()

    private var windowStart = 0L
    private var reqCount = 0
    private var secStart = 0L
    private var secCount = 0
    private var peakPerSec = 0
    private var servedSum = 0L
    private var servedMin = Long.MAX_VALUE
    private var servedMax = 0L
    private var bucket64 = 0
    private var bucket256 = 0
    private var bucket1m = 0
    private var bucketBig = 0
    private var aheadSum = 0L
    private var aheadMin = Long.MAX_VALUE
    private var waitSum = 0L
    private var waitMax = 0L
    private var notReady = 0
    private var detailLeft = DETAIL_LIMIT
    private var stallLogLeft = 20

    // ---- 网络侧（下载器）----
    private var activeChunks = 0
    private var activeMax = 0
    private var chunkCount = 0
    private var chunkBytes = 0L
    private var chunkSpeedSum = 0.0
    private var chunkSpeedMin = Double.MAX_VALUE
    private var chunkSpeedMax = 0.0
    private var chunkErr = 0
    private var slowChunks = 0
    private var ttfbSum = 0L
    private var ttfbCount = 0
    private var ttfbMax = 0L
    private var failSum = 0

    fun onServe(start: Long, servedLen: Long, ahead: Long, waitMs: Long, threads: Int) {
        synchronized(lock) {
            val now = System.currentTimeMillis()
            if (windowStart == 0L) windowStart = now
            reqCount++

            val sec = now / 1000
            if (sec != secStart) {
                secStart = sec
                secCount = 0
            }
            secCount++
            if (secCount > peakPerSec) peakPerSec = secCount

            servedSum += servedLen
            if (servedLen < servedMin) servedMin = servedLen
            if (servedLen > servedMax) servedMax = servedLen
            when {
                servedLen < 64 * 1024 -> bucket64++
                servedLen < 256 * 1024 -> bucket256++
                servedLen < 1024 * 1024 -> bucket1m++
                else -> bucketBig++
            }

            aheadSum += ahead
            if (ahead < aheadMin) aheadMin = ahead
            waitSum += waitMs
            if (waitMs > waitMax) waitMax = waitMs

            if (detailLeft > 0) {
                detailLeft--
                log("req#$reqCount start=$start served=${fmt(servedLen)} ahead=${fmt(ahead)} wait=${waitMs}ms threads=$threads")
            }

            // 可疑时刻：等得久，或只吐出一小段。这些点与「卡 1~2 秒」在时间上对照
            if ((waitMs > 300 || servedLen < 256 * 1024) && stallLogLeft > 0) {
                stallLogLeft--
                log("卡 start=${start / 1048576}M 等${waitMs}ms 得${fmt(servedLen)} 余${fmt(ahead)}")
            }

            if (now - windowStart >= FLUSH_MS) flush(now)
        }
    }

    fun onNotReady(start: Long, waitMs: Long) {
        synchronized(lock) {
            notReady++
            log("416 start=$start wait=${waitMs}ms")
        }
    }

    fun onChunkStart() {
        synchronized(lock) {
            activeChunks++
            if (activeChunks > activeMax) activeMax = activeChunks
        }
    }

    fun onChunkEnd() {
        synchronized(lock) {
            if (activeChunks > 0) activeChunks--
        }
    }

    /**
     * 一条 Range 连接结束时的实测数据。
     * 单连接速度 = 这一片实际速率；聚合速度在汇总行里按窗口算。
     */
    fun onChunk(bytes: Long, durationMs: Long, ttfbMs: Long, complete: Boolean) {
        synchronized(lock) {
            val now = System.currentTimeMillis()
            if (windowStart == 0L) windowStart = now
            chunkCount++
            chunkBytes += bytes
            if (durationMs > 0) {
                val speed = bytes / (durationMs / 1000.0)
                chunkSpeedSum += speed
                if (speed < chunkSpeedMin) chunkSpeedMin = speed
                if (speed > chunkSpeedMax) chunkSpeedMax = speed
            }
            if (durationMs > 8_000L) slowChunks++
            if (!complete) chunkErr++
            if (ttfbMs >= 0) {
                ttfbSum += ttfbMs
                ttfbCount++
                if (ttfbMs > ttfbMax) ttfbMax = ttfbMs
            }
            if (now - windowStart >= FLUSH_MS) flush(now)
        }
    }

    fun onChunkFail(code: Int, durationMs: Long) {
        synchronized(lock) {
            val now = System.currentTimeMillis()
            if (windowStart == 0L) windowStart = now
            failSum++
            log("HTTP 失败 code=$code 耗时=${durationMs}ms")
            if (now - windowStart >= FLUSH_MS) flush(now)
        }
    }

    fun reset() {
        synchronized(lock) {
            windowStart = 0L
            reqCount = 0
            secStart = 0L
            secCount = 0
            peakPerSec = 0
            servedSum = 0L
            servedMin = Long.MAX_VALUE
            servedMax = 0L
            bucket64 = 0
            bucket256 = 0
            bucket1m = 0
            bucketBig = 0
            aheadSum = 0L
            aheadMin = Long.MAX_VALUE
            waitSum = 0L
            waitMax = 0L
            notReady = 0
            detailLeft = DETAIL_LIMIT
            stallLogLeft = 20
            activeChunks = 0
            activeMax = 0
            chunkCount = 0
            chunkBytes = 0L
            chunkSpeedSum = 0.0
            chunkSpeedMin = Double.MAX_VALUE
            chunkSpeedMax = 0.0
            chunkErr = 0
            slowChunks = 0
            ttfbSum = 0L
            ttfbCount = 0
            ttfbMax = 0L
            failSum = 0
        }
    }

    private fun flush(now: Long) {
        if (reqCount == 0 && chunkCount == 0 && failSum == 0) {
            windowStart = now
            return
        }
        val seconds = maxOf(1L, (now - windowStart) / 1000)
        val reqs = maxOf(1, reqCount)
        log(
            buildString {
                append("请求 req=").append(reqCount)
                append(' ').append(oneDecimal(reqCount.toDouble() / seconds)).append("/s")
                append(" 峰").append(peakPerSec).append("/s")
                append(" 响应均").append(fmt(servedSum / reqs))
                append(" 小").append(bucket64 + bucket256).append('/').append(reqCount)
                append(" 余量min").append(fmt(aheadMin))
                append(" 等均").append(waitSum / reqs).append("ms")
                append(" 峰").append(waitMax).append("ms")
                if (notReady > 0) append(" 416=").append(notReady)
            }
        )
        log(
            buildString {
                append("网络 聚合").append(fmt(chunkBytes / seconds)).append("/s")
                append(" 片").append(chunkCount)
                append(" 并发峰").append(activeMax)
                append(" 在飞").append(activeChunks)
                append(" 单均").append(oneDecimal(chunkSpeedSum / maxOf(1, chunkCount) / 1048576)).append("M")
                append(" 单低")
                append(
                    if (chunkSpeedMin == Double.MAX_VALUE) "-"
                    else oneDecimal(chunkSpeedMin / 1048576) + "M"
                )
                append(" 首字节")
                append(if (ttfbCount > 0) "${ttfbSum / ttfbCount}ms" else "-")
                if (slowChunks > 0) append(" 慢片").append(slowChunks)
                if (chunkErr > 0) append(" 未完").append(chunkErr)
                if (failSum > 0) append(" 失败").append(failSum)
            }
        )
        windowStart = now
        reqCount = 0
        peakPerSec = if (secStart == now / 1000) secCount else 0
        servedSum = 0L
        servedMin = Long.MAX_VALUE
        servedMax = 0L
        bucket64 = 0
        bucket256 = 0
        bucket1m = 0
        bucketBig = 0
        aheadSum = 0L
        aheadMin = Long.MAX_VALUE
        waitSum = 0L
        waitMax = 0L
        notReady = 0
        stallLogLeft = 20
        activeMax = activeChunks
        chunkCount = 0
        chunkBytes = 0L
        chunkSpeedSum = 0.0
        chunkSpeedMin = Double.MAX_VALUE
        chunkSpeedMax = 0.0
        chunkErr = 0
        slowChunks = 0
        ttfbSum = 0L
        ttfbCount = 0
        ttfbMax = 0L
        failSum = 0
    }

    private fun log(msg: String) {
        android.util.Log.d("ProxyStats", msg)
        runCatching { AppLog.put("ProxyStats $msg") }
    }

    private fun fmt(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> oneDecimal(bytes / 1024.0 / 1024.0) + "M"
        bytes >= 1024 -> (bytes / 1024).toString() + "K"
        else -> bytes.toString() + "B"
    }

    private fun oneDecimal(v: Double): String = String.format(java.util.Locale.US, "%.1f", v)
}
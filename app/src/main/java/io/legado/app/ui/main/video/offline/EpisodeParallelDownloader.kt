package io.legado.app.ui.main.video.offline

import io.legado.app.utils.LogUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.coroutineScope
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/**
 * 单集离线下载的分片并发实现。
 *
 * 设计边界：
 * - 每集最多 [PER_EPISODE_CONCURRENCY] 条连接，整个 App 最多 [GLOBAL_CONCURRENCY] 条，
 *   避免“多集 × 多分片”瞬间打出大量请求触发网盘风控。
 * - 每个分片完整落盘后才写入 meta；暂停/杀进程时未完成分片下次从分片内部断点继续。
 * - 服务端不支持 Range、总大小未知或文件太小时，返回 [ParallelDownloadResult.Unsupported]，
 *   由调用方回退到旧的单连接下载，避免把完整响应写错偏移。
 */
internal class EpisodeParallelDownloader(
    private val client: OkHttpClient,
    private val urlProvider: suspend (String) -> DownloadSource?,
) {

    sealed interface Result {
        data object Completed : Result
        data class Paused(val message: String) : Result
        data class Failed(val message: String) : Result
        data object Unsupported : Result
    }

    private data class ContentRange(val start: Long, val end: Long?, val total: Long?)

    private data class ChunkMeta(
        val total: Long,
        val chunkSize: Long,
        val completed: MutableSet<Int>,
    ) {
        fun save(metaFile: File) {
            val arr = JSONArray()
            completed.sorted().forEach { arr.put(it) }
            val json = JSONObject()
                .put("version", 1)
                .put("total", total)
                .put("chunkSize", chunkSize)
                .put("completed", arr)
            val tmp = File(metaFile.parentFile, metaFile.name + ".tmp")
            tmp.writeText(json.toString())
            if (metaFile.exists()) metaFile.delete()
            if (!tmp.renameTo(metaFile)) {
                metaFile.writeText(json.toString())
                tmp.delete()
            }
        }

        companion object {
            fun read(metaFile: File): ChunkMeta? {
                if (!metaFile.exists()) return null
                return runCatching {
                    val o = JSONObject(metaFile.readText())
                    val total = o.optLong("total")
                    val chunkSize = o.optLong("chunkSize")
                    if (total <= 0L || chunkSize <= 0L) return null
                    val arr = o.optJSONArray("completed") ?: JSONArray()
                    val completed = ConcurrentHashMap.newKeySet<Int>()
                    for (i in 0 until arr.length()) completed.add(arr.getInt(i))
                    ChunkMeta(total, chunkSize, completed)
                }.getOrNull()
            }
        }
    }

    private class LinkBroker(
        initial: DownloadSource,
        private val fid: String,
        private val provider: suspend (String) -> DownloadSource?,
    ) {
        @Volatile
        private var current: DownloadSource = initial

        private val mutex = Mutex()

        @Volatile
        private var lastRefreshAt = 0L

        fun source(): DownloadSource = current

        suspend fun refresh(): DownloadSource? = mutex.withLock {
            val now = System.currentTimeMillis()
            // 多个分片同时遇到 401/403 时，只允许一个分片真正调用解析接口。
            if (now - lastRefreshAt < REFRESH_COOLDOWN_MS && lastRefreshAt > 0L) {
                return@withLock current
            }
            lastRefreshAt = now
            val fresh = runCatching { provider(fid) }.getOrNull()
            if (fresh != null) current = fresh
            fresh
        }
    }

    suspend fun download(
        fid: String,
        initial: DownloadSource,
        part: File,
        metaFile: File,
        knownTotal: Long,
        onTotal: (Long) -> Unit,
        onProgress: (Long) -> Unit,
    ): Result {
        val existingMeta = ChunkMeta.read(metaFile)
        val total: Long
        val chunkSize: Long
        val completed: MutableSet<Int>

        if (existingMeta != null && part.exists()) {
            total = existingMeta.total
            chunkSize = existingMeta.chunkSize
            completed = existingMeta.completed
        } else {
            // 旧版本留下的 .part 是连续单连接断点，不能按分片预分配文件处理。
            if (part.exists() || metaFile.exists()) return Result.Unsupported

            val probe = probeRange(initial)
            if (probe == null || !probe.supported) return Result.Unsupported

            total = probe.total?.takeIf { it > 0L } ?: knownTotal
            if (total < MIN_PARALLEL_SIZE) return Result.Unsupported

            chunkSize = CHUNK_SIZE
            completed = ConcurrentHashMap.newKeySet()
            part.parentFile?.mkdirs()
            RandomAccessFile(part, "rw").use { it.setLength(total) }
            ChunkMeta(total, chunkSize, completed).save(metaFile)
            onTotal(total)
        }

        val chunkCount = ((total + chunkSize - 1) / chunkSize).toInt()
        completed.removeAll { it !in 0 until chunkCount }

        val completedBytes = AtomicLong(
            completed.sumOf { chunkLength(it, total, chunkSize) }
        )
        val activeBytes = ConcurrentHashMap<Int, Long>()
        val networkBytes = AtomicLong(0L)
        val retryCount = AtomicInteger(0)
        val startedAt = System.currentTimeMillis()
        val metaMutex = Mutex()
        val broker = LinkBroker(initial, fid, urlProvider)

        LogUtils.d(
            TAG,
            "并行下载开始 fid=$fid total=$total chunks=$chunkCount " +
                "concurrency=$PER_EPISODE_CONCURRENCY completed=${completed.size}"
        )

        try {
            coroutineScope {
                val progressJob = launch {
                    var lastLogAt = 0L
                    while (true) {
                        delay(PROGRESS_UI_INTERVAL_MS)
                        val activeSum = activeBytes.values.sum()
                        val done = (completedBytes.get() + activeSum).coerceAtMost(total)
                        onProgress(done)

                        val now = System.currentTimeMillis()
                        if (now - lastLogAt >= SPEED_LOG_INTERVAL_MS) {
                            lastLogAt = now
                            val elapsedSec = ((now - startedAt).coerceAtLeast(1L)) / 1000.0
                            val speedMb = networkBytes.get() / elapsedSec / 1024.0 / 1024.0
                            LogUtils.d(
                                TAG,
                                "并行下载速度 fid=$fid done=$done/$total " +
                                    "speed=${String.format("%.2f", speedMb)}MB/s " +
                                    "retries=${retryCount.get()}"
                            )
                        }
                    }
                }

                val nextIndex = AtomicInteger(0)
                val workers = (0 until PER_EPISODE_CONCURRENCY).map {
                    launch {
                        while (true) {
                            val index = nextIndex.getAndIncrement()
                            if (index >= chunkCount) break
                            if (completed.contains(index)) continue

                            val start = index * chunkSize
                            val length = chunkLength(index, total, chunkSize)
                            val end = start + length - 1

                            downloadChunkWithRetry(
                                fid = fid,
                                index = index,
                                start = start,
                                end = end,
                                length = length,
                                part = part,
                                broker = broker,
                                activeBytes = activeBytes,
                                networkBytes = networkBytes,
                                retryCount = retryCount,
                            )

                            activeBytes.remove(index)
                            completed.add(index)
                            completedBytes.addAndGet(length)
                            metaMutex.withLock {
                                ChunkMeta(total, chunkSize, completed).save(metaFile)
                            }
                        }
                    }
                }

                workers.forEach { it.join() }
                progressJob.cancel()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LogUtils.d(
                TAG,
                "并行下载暂停 fid=$fid ${e.javaClass.simpleName}: ${e.message} " +
                    "completed=${completed.size}/$chunkCount"
            )
            return Result.Paused("网络中断，可继续")
        }

        val actualLength = part.length()
        val complete = completed.size == chunkCount && actualLength == total
        val elapsedMs = System.currentTimeMillis() - startedAt
        val avgSpeed = if (elapsedMs > 0L) {
            networkBytes.get() * 1000.0 / elapsedMs / 1024.0 / 1024.0
        } else 0.0

        return if (complete) {
            LogUtils.d(
                TAG,
                "并行下载完成 fid=$fid bytes=$total cost=${elapsedMs}ms " +
                    "avg=${String.format("%.2f", avgSpeed)}MB/s retries=${retryCount.get()}"
            )
            onProgress(total)
            Result.Completed
        } else {
            LogUtils.d(
                TAG,
                "并行下载未完成 fid=$fid completed=${completed.size}/$chunkCount " +
                    "actual=$actualLength total=$total"
            )
            Result.Paused("下载不完整，可继续")
        }
    }

    private suspend fun downloadChunkWithRetry(
        fid: String,
        index: Int,
        start: Long,
        end: Long,
        length: Long,
        part: File,
        broker: LinkBroker,
        activeBytes: ConcurrentHashMap<Int, Long>,
        networkBytes: AtomicLong,
        retryCount: AtomicInteger,
    ) {
        var got = activeBytes[index] ?: 0L
        var attempt = 0

        while (true) {
            currentCoroutineContext().ensureActive()
            val source = broker.source()
            var call: okhttp3.Call? = null
            val attemptStartGot = got
            val attemptStartedAt = System.currentTimeMillis()
            var responseHeadersAt = 0L
            var firstBodyReadAt = 0L
            var responseProtocol = "-"
            try {
                globalPermits.withPermit {
                    withContext(Dispatchers.IO) {
                        val request = buildRequest(source, start + got, end)
                        call = client.newCall(request)
                        val currentCall = call
                        val completionHandle = currentCoroutineContext()[Job]?.invokeOnCompletion {
                            runCatching { currentCall?.cancel() }
                        }
                        try {
                            currentCall!!.execute().use { response ->
                                responseHeadersAt = System.currentTimeMillis()
                                responseProtocol = response.protocol.toString()
                                val code = response.code
                                if (code == 401 || code == 403 || code == 412) {
                                    throw DownloadHttpException.Auth(code)
                                }
                                if (code == 416) {
                                    throw DownloadHttpException.RangeMismatch(
                                        "HTTP 416, range=${start + got}-$end"
                                    )
                                }
                                if (!response.isSuccessful) {
                                    throw DownloadHttpException.Http(code)
                                }

                                val range = parseContentRange(response.header("Content-Range"))
                                if (code != 206 || range == null ||
                                    range.start != start + got ||
                                    (range.end != null && range.end != end)
                                ) {
                                    if (code == 200) {
                                        throw DownloadHttpException.UnsupportedRange(
                                            "服务端忽略 Range，返回完整文件"
                                        )
                                    }
                                    throw DownloadHttpException.RangeMismatch(
                                        "期望 ${start + got}-$end，实际 ${response.header("Content-Range")}"
                                    )
                                }

                                val body = response.body
                                    ?: throw IOException("下载响应为空")
                                RandomAccessFile(part, "rw").use { output ->
                                    output.seek(start + got)
                                    val buffer = ByteArray(IO_BUFFER_SIZE)
                                    body.byteStream().use { input ->
                                        while (true) {
                                            currentCoroutineContext().ensureActive()
                                            val read = input.read(buffer)
                                            if (read == -1) break
                                            if (read <= 0) continue
                                            if (firstBodyReadAt == 0L) {
                                                firstBodyReadAt = System.currentTimeMillis()
                                            }
                                            output.write(buffer, 0, read)
                                            got += read
                                            networkBytes.addAndGet(read.toLong())
                                            activeBytes[index] = got
                                        }
                                    }
                                }

                                if (got < length) {
                                    throw IOException("分片提前结束: $got/$length")
                                }

                                val finishedAt = System.currentTimeMillis()
                                val attemptBytes = got - attemptStartGot
                                if (attemptBytes > 0L &&
                                    chunkLogCount.getAndIncrement() < CHUNK_LOG_LIMIT
                                ) {
                                    val headerMs = responseHeadersAt - attemptStartedAt
                                    val firstReadMs = if (firstBodyReadAt > 0L) {
                                        firstBodyReadAt - attemptStartedAt
                                    } else {
                                        -1L
                                    }
                                    val costMs = (finishedAt - attemptStartedAt).coerceAtLeast(1L)
                                    val speedMb = attemptBytes * 1000.0 / costMs / 1024.0 / 1024.0
                                    LogUtils.d(
                                        TAG,
                                        "分片完成 fid=$fid index=$index bytes=$attemptBytes " +
                                            "header=${headerMs}ms ttfb=${firstReadMs}ms " +
                                            "cost=${costMs}ms speed=${String.format("%.2f", speedMb)}MB/s " +
                                            "proto=$responseProtocol"
                                    )
                                }
                            }
                        } finally {
                            completionHandle?.dispose()
                        }
                    }
                }
                activeBytes.remove(index)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                activeBytes[index] = got
                attempt++
                retryCount.incrementAndGet()

                if (e is DownloadHttpException.Auth) {
                    val refreshed = broker.refresh()
                    if (refreshed == null) {
                        LogUtils.d(TAG, "分片换链失败 fid=$fid index=$index attempt=$attempt")
                    }
                }

                if (attempt >= MAX_CHUNK_ATTEMPTS) {
                    throw IOException(
                        "分片 $index 重试 $attempt 次后仍失败: ${e.message}",
                        e
                    )
                }

                val backoff = (500L shl (attempt - 1).coerceAtMost(3))
                    .coerceAtMost(4_000L) + Random.nextLong(0L, 350L)
                LogUtils.d(
                    TAG,
                    "分片重试 fid=$fid index=$index got=$got/$length " +
                        "attempt=$attempt code=${(e as? DownloadHttpException.Http)?.code ?: "-"} " +
                        "wait=${backoff}ms reason=${e.javaClass.simpleName}"
                )
                delay(backoff)
            } finally {
                runCatching { call?.cancel() }
            }
        }
    }

    private suspend fun probeRange(source: DownloadSource): Probe? = withContext(Dispatchers.IO) {
        try {
            val request = buildRequest(source, 0L, 0L)
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val range = parseContentRange(response.header("Content-Range"))
                val total = range?.total
                    ?: response.header("Content-Length")?.toLongOrNull()
                when {
                    response.code == 206 && range?.start == 0L ->
                        Probe(supported = true, total = total)
                    response.code == 200 ->
                        Probe(supported = false, total = total)
                    else -> null
                }
            }
        } catch (e: Exception) {
            LogUtils.d(TAG, "分片探测失败，回退单连接: ${e.javaClass.simpleName} ${e.message}")
            null
        }
    }

    private fun buildRequest(source: DownloadSource, start: Long, end: Long): Request {
        return Request.Builder()
            .url(source.url)
            .header("User-Agent", DOWNLOAD_UA)
            .header("Referer", "https://pan.quark.cn/")
            .header("Range", "bytes=$start-$end")
            .apply {
                if (source.cookie.isNotBlank()) header("Cookie", source.cookie)
            }
            .get()
            .build()
    }

    private fun chunkLength(index: Int, total: Long, chunkSize: Long): Long {
        val start = index * chunkSize
        return minOf(chunkSize, total - start)
    }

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

    private data class Probe(val supported: Boolean, val total: Long?)

    private sealed class DownloadHttpException(message: String) : IOException(message) {
        class Auth(val code: Int) : DownloadHttpException("HTTP $code")
        class Http(val code: Int) : DownloadHttpException("HTTP $code")
        class RangeMismatch(message: String) : DownloadHttpException(message)
        class UnsupportedRange(message: String) : DownloadHttpException(message)
    }

    companion object {
        private const val TAG = "VideoOffline"
        private const val CHUNK_SIZE = 4L * 1024 * 1024
        const val MIN_PARALLEL_SIZE = 8L * 1024 * 1024
        private const val PER_EPISODE_CONCURRENCY = 4
        private const val MAX_CHUNK_ATTEMPTS = 5
        private const val IO_BUFFER_SIZE = 256 * 1024
        private const val PROGRESS_UI_INTERVAL_MS = 400L
        private const val SPEED_LOG_INTERVAL_MS = 2_000L
        private const val REFRESH_COOLDOWN_MS = 5_000L
        private const val CHUNK_LOG_LIMIT = 8

        private val chunkLogCount = AtomicInteger(0)

        // 两集 × 每集 4 片 = 8；即使以后调整同时下载集数，也不允许全局连接无限增长。
        private val globalPermits = Semaphore(8)

        private val CONTENT_RANGE_REGEX = Regex(
            """bytes\s+(\d+)-(\d*)\s*/(\d+|\*)""",
            RegexOption.IGNORE_CASE
        )

        const val DOWNLOAD_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) quark-cloud-drive/2.5.20 Chrome/100.0.4896.160 " +
                "Electron/18.3.5.4-b478491100 Safari/537.36 Channel/pckk_other_ch"
    }
}

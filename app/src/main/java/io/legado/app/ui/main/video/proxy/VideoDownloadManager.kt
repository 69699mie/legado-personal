package io.legado.app.ui.main.video.proxy

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

class VideoDownloadManager(private val client: OkHttpClient) {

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
        val refreshUrl: (suspend () -> String?)? = null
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
    }

    // 🌟 增加 downloadThreads 参数，支持并发预读
    fun downloadRangeAsync(id: String, start: Long, downloadThreads: Int) {
        val task = tasks[id] ?: return
        if (start < 0 || start >= task.totalLength) return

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
                val covered = task.scheduledRanges.any { it.first <= cursor && it.last >= rangeEnd }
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
                var success = false
                try {
                    val t0 = System.currentTimeMillis()
                    success = downloadRange(id, task, rangeStart, rangeEnd)
                    if (!success) {
                        // 直链过期刷新机制
                        android.util.Log.d("VideoDL", "chunk fail id=$id start=$start chunk=$rangeStart cost=${System.currentTimeMillis() - t0}ms url=${task.url.take(90)}")
                        task.refreshUrl?.let { refresh ->
                            val tr = System.currentTimeMillis()
                            val newUrl = kotlinx.coroutines.runBlocking { refresh() }
                            android.util.Log.d("VideoDL", "refresh id=$id chunk=$rangeStart got=${newUrl?.take(60)} cost=${System.currentTimeMillis() - tr}ms")
                            if (newUrl != null) {
                                task.url = newUrl
                                success = downloadRange(id, task, rangeStart, rangeEnd)
                                android.util.Log.d("VideoDL", "retry after refresh id=$id chunk=$rangeStart success=$success code=${lastCode.get()}")
                            }
                        } ?: android.util.Log.d("VideoDL", "refresh 不可用（无 refreshUrl 闭包） id=$id")
                    } else if (System.currentTimeMillis() - t0 > 8_000L) {
                        android.util.Log.d("VideoDL", "slow chunk id=$id chunk=$rangeStart cost=${System.currentTimeMillis() - t0}ms")
                    }
                } finally {
                    if (!success) {
                        // 这段彻底失败：把「已排产」和「已下载」里的这一段都撤掉，
                        // 下次有请求落到这里时会重新排产，不会留下永远补不上的洞。
                        task.writeLock.withLock {
                            subtractRange(task.scheduledRanges, rangeStart, rangeEnd)
                            subtractRange(task.downloadedRanges, rangeStart, rangeEnd)
                        }
                        android.util.Log.d("VideoDL", "chunk 放弃并撤销登记 id=$id chunk=$rangeStart-$rangeEnd")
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

    private fun downloadRange(
        id: String,
        task: DownloadTask,
        start: Long,
        end: Long
    ): Boolean {
        return try {
            val req = Request.Builder()
                .url(task.url)
                .header("Range", "bytes=$start-$end")
                .apply { task.headers.forEach { (k, v) -> header(k, v) } }
                .build()

            client.newCall(req).execute().use { res ->
                lastCode.set(res.code)
                if (!res.isSuccessful) {
                    val bodyHead = runCatching { res.body?.string()?.take(160) }.getOrNull()
                    android.util.Log.d("VideoDL", "http fail code=${res.code} start=$start end=$end body=$bodyHead url=${task.url.take(90)}")
                    return false
                }
                val body = res.body ?: run {
                    android.util.Log.d("VideoDL", "http ok 但 body 为空 start=$start code=${res.code}")
                    return false
                }

                RandomAccessFile(task.file, "rw").use { raf ->
                    raf.seek(start)
                    val buffer = ByteArray(BUFFER_SIZE)
                    var totalRead = 0L
                    var lastMarked = 0L
                    body.byteStream().use { input ->
                        while (task.running.get() && totalRead < (end - start + 1)) {
                            val toRead = minOf(
                                buffer.size.toLong(),
                                (end - start + 1) - totalRead
                            ).toInt()
                            val read = input.read(buffer, 0, toRead)
                            if (read == -1) break
                            raf.write(buffer, 0, read)
                            totalRead += read
                            if (totalRead - lastMarked >= PROGRESS_STEP) {
                                markProgress(task, start, start + totalRead - 1)
                                lastMarked = totalRead
                            }
                        }
                    }
                    if (totalRead == (end - start + 1)) {
                        task.writeLock.withLock {
                            task.downloadedRanges.add(start..end)
                            mergeRanges(task.downloadedRanges)
                            task.condition.signalAll()
                        }
                        true
                    } else {
                        android.util.Log.d("VideoDL", "short read start=$start end=$end read=$totalRead need=${end - start + 1} code=${res.code} 停下原因=${if (!task.running.get()) "task已停止" else "流提前结束"}")
                        if (totalRead > 0) markProgress(task, start, start + totalRead - 1)
                        false
                    }
                }
            }
        } catch (e: Exception) {
            android.util.Log.d("VideoDL", "exception start=$start end=$end ${e.javaClass.simpleName}: ${e.message}")
            false
        }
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

    fun stopTask(id: String) {
        tasks.remove(id)?.running?.set(false)
    }

    fun stopAll() {
        tasks.keys.toList().forEach { stopTask(it) }
    }

    companion object {
        // 分片大小保持 1MB。实测把分片放大到 4MB 会让「顺序可用」的推进速度
        // 掉到 216KB/s（播放器要 0.83~1.2MB/s），因为播放器只能从「从读点起连续的那一段」里读，
        // 而这一段只能由一条连接按序写出来——分片越大，等这一条连接的时间越长。
        private const val CHUNK_SIZE = 1L * 1024 * 1024
        private const val BUFFER_SIZE = 128 * 1024
        // 边下边登记的粒度：每写满这么多字节就把已落盘区间登记为可读，唤醒等待中的代理请求。
        // 取一个缓冲区大小，首字节等待从「等满一整片（约 4 秒）」降到「等 128KB（约 1 秒内）」。
        private const val PROGRESS_STEP = 128L * 1024
    }
}
package io.legado.app.help.video

import android.content.Context
import java.io.File

/**
 * 播放代理缓存（cacheDir/proxy_<fid>.mp4）的自动清理。
 *
 * 规则（用户 2026-11-30 定稿，不给手动入口）：
 * - 只缓存“当前正在看的这一集”。切集/起播时，把其它集的代理缓存全部删掉。
 * - 不再设全局容量上限：同时只留一个文件，自然不会无限增长，也不会再出现
 *   “4K 单集被 6GB 上限挤掉”的问题。
 */
object VideoCacheManager {

    /** 当前集启动后，把除它以外的代理缓存都清掉。 */
    fun onEpisodeStarted(context: Context, currentFid: String) {
        pruneOthers(context, currentFid)
    }

    /** 纯规则：只留当前集；当前集为空或不在列表里时不动任何东西。 */
    fun retainedFids(orderedFids: List<String>, currentFid: String): Set<String> {
        if (currentFid.isBlank() || orderedFids.indexOf(currentFid) < 0) return emptySet()
        return setOf(currentFid)
    }

    /** 删剧时把这部剧所有集的代理缓存一起删掉。 */
    fun deleteSeries(context: Context, fids: Collection<String>) {
        fids.forEach { fid -> cacheFile(context, fid)?.delete() }
    }

    /** 删掉除 [keepFid] 以外的所有代理缓存文件（跨剧也删，因为同时只播一集）。 */
    fun pruneOthers(context: Context, keepFid: String) {
        val dir = context.cacheDir ?: return
        val keepName = "proxy_$keepFid.mp4"
        dir.listFiles { f -> f.isFile && f.name.startsWith("proxy_") && f.name.endsWith(".mp4") }
            ?.forEach { file -> if (keepFid.isNotBlank() && file.name != keepName) file.delete() }
    }

    private fun cacheFile(context: Context, fid: String): File? {
        if (fid.isBlank()) return null
        val file = File(context.cacheDir, "proxy_$fid.mp4")
        return file.takeIf { it.exists() }
    }
}

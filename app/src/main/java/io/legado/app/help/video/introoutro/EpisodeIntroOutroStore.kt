package io.legado.app.help.video.introoutro

import io.legado.app.data.repository.VideoSettingsRepository
import org.json.JSONObject

/**
 * 一部剧（一季）共用的一套片头/片尾，统一用绝对毫秒。
 *
 * 为什么按「标题|季」而不是按「集」存：
 * 同一部剧每一集的片头片尾是同一段（同一套片头曲、同一段片尾字幕），
 * 用户在任意一集点一下「片头」，后面的集都要认这一个值；不同剧之间互不影响。
 * 2026-12 起只有一个来源：用户在播放页手动点的「片头」「片尾」。
 * 自动识别（声纹学习、置信度、按集记录）已整体下线——
 * 「写什么、显示什么、按什么跳」必须是同一份数据。
 */
data class EpisodeIntroOutro(
    val introEndMs: Long,
    val outroStartMs: Long,
)

/**
 * 季级片头片尾的读写，键为「标题|S季」。
 * 存储格式：{"一念永恒|S1":{"introEndMs":150000,"outroStartMs":2400000,"t":123}}
 *
 * 清空语义：长按清某一项 = 只清这一季的这一项，另一项原样保留。
 */
object EpisodeIntroOutroStore {

    private val lock = Any()

    fun read(
        repo: VideoSettingsRepository,
        title: String,
        season: Int,
    ): EpisodeIntroOutro? {
        if (title.isBlank()) return null
        synchronized(lock) {
            runCatching {
                val obj = JSONObject(repo.introOutroEpisodeData).optJSONObject(keyOf(title, season))
                    ?: return null
                val introEndMs = obj.optLong("introEndMs", 0L)
                val outroStartMs = obj.optLong("outroStartMs", 0L)
                if (introEndMs <= 0L && outroStartMs <= 0L) return null
                return EpisodeIntroOutro(introEndMs = introEndMs, outroStartMs = outroStartMs)
            }
        }
        return null
    }

    fun write(
        repo: VideoSettingsRepository,
        title: String,
        season: Int,
        introEndMs: Long,
        outroStartMs: Long,
    ) {
        if (title.isBlank()) return
        synchronized(lock) {
            runCatching {
                val json = JSONObject(repo.introOutroEpisodeData)
                val key = keyOf(title, season)
                if (introEndMs <= 0L && outroStartMs <= 0L) {
                    json.remove(key)
                } else {
                    json.put(key, JSONObject().apply {
                        put("introEndMs", introEndMs.coerceAtLeast(0L))
                        put("outroStartMs", outroStartMs.coerceAtLeast(0L))
                        put("t", System.currentTimeMillis())
                    })
                }
                repo.introOutroEpisodeData = json.toString()
            }
        }
    }

    /**
     * 清空这一季的某一项（片头或片尾），另一项保留。
     * @return 1 表示确实清掉了一项，0 表示本来就没有
     */
    fun clearSeasonField(
        repo: VideoSettingsRepository,
        title: String,
        season: Int,
        clearIntro: Boolean,
    ): Int {
        if (title.isBlank()) return 0
        val current = read(repo, title, season) ?: return 0
        val changed = if (clearIntro) current.introEndMs > 0L else current.outroStartMs > 0L
        val newIntro = if (clearIntro) 0L else current.introEndMs
        val newOutro = if (clearIntro) current.outroStartMs else 0L
        write(repo, title, season, newIntro, newOutro)
        return if (changed) 1 else 0
    }

    /** 删剧/改名时清掉这部剧所有季的记录（按「标题|S」前缀匹配）。 */
    fun purgeSeries(repo: VideoSettingsRepository, title: String) {
        if (title.isBlank()) return
        synchronized(lock) {
            runCatching {
                val json = JSONObject(repo.introOutroEpisodeData)
                json.keys().asSequence().filter { it.startsWith("$title|S") }.toList()
                    .forEach { json.remove(it) }
                repo.introOutroEpisodeData = json.toString()
            }
        }
    }

    private fun keyOf(title: String, season: Int): String = "$title|S$season"
}

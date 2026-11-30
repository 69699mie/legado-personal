package io.legado.app.help.video.introoutro

import io.legado.app.data.repository.VideoSettingsRepository
import org.json.JSONObject

/** 单集的片头/片尾，统一用绝对毫秒，避免“距结尾 N 秒”随集长漂移。 */
data class EpisodeIntroOutro(
    val introEndMs: Long,
    val outroStartMs: Long,
    /** 整条记录的来源，兼容老数据；逐字段来源见下两项，未单独记录时回落成它 */
    val source: String,
    val confidence: Double,
    val introSource: String = source,
    val outroSource: String = source,
)

/**
 * 集级片头片尾的读写。老数据（按“标题_S季”的秒数）留在 introOutroData 里做回退。
 *
 * 优先级约定（播放页负责按这个顺序取值）：
 * 1) 本集手动（source=manual）
 * 2) 本集自动且 confidence 达标（source=auto）
 * 3) 旧的季级手动
 * 4) 都没有 → 不跳
 *
 * 清空语义（2026-11 起）：长按清某一项 = 清掉**当前剧当前季所有集**的这一项，
 * 另一项原样保留；不写“手动 0”挡自动识别，自动识别随后仍可重新学。
 */
object EpisodeIntroOutroStore {

    const val SOURCE_MANUAL = "manual"
    const val SOURCE_AUTO = "auto"

    /** 自动结果生效的最低置信度（真实票数比）。单对匹配用相似度本身。 */
    const val MIN_AUTO_CONFIDENCE = 0.5

    private val lock = Any()

    fun read(
        repo: VideoSettingsRepository,
        fid: String,
        episodeKey: String? = null,
    ): EpisodeIntroOutro? = synchronized(lock) {
        if (fid.isBlank()) return null
        runCatching {
            val json = JSONObject(repo.introOutroEpisodeData)
            json.optJSONObject(fid)?.let { return parse(it) }
            // 换源/换 fid 后旧记录还在：按“标题|季|集”反查一份，只认手动设置的那条
            val manualKey = manualKeyOf(episodeKey)
            if (manualKey != null) {
                val newest = json.keys().asSequence()
                    .mapNotNull { json.optJSONObject(it) }
                    .filter { it.optString("mkey") == manualKey }
                    .filter {
                        it.optString("isrc", it.optString("src")) == SOURCE_MANUAL ||
                            it.optString("osrc", it.optString("src")) == SOURCE_MANUAL
                    }
                    .maxByOrNull { it.optLong("t", 0L) }
                if (newest != null) return parse(newest)
            }
            null
        }.getOrNull()
    }

    private fun parse(obj: JSONObject): EpisodeIntroOutro? {
        val introEndMs = obj.optLong("introEndMs", 0L)
        val outroStartMs = obj.optLong("outroStartMs", 0L)
        if (introEndMs <= 0L && outroStartMs <= 0L) return null
        val src = obj.optString("src", SOURCE_MANUAL)
        return EpisodeIntroOutro(
            introEndMs = introEndMs,
            outroStartMs = outroStartMs,
            source = src,
            confidence = obj.optDouble("conf", 1.0),
            introSource = obj.optString("isrc", src),
            outroSource = obj.optString("osrc", src),
        )
    }

    fun write(
        repo: VideoSettingsRepository,
        fid: String,
        episodeKey: String,
        introEndMs: Long,
        outroStartMs: Long,
        source: String,
        confidence: Double,
        introSource: String = source,
        outroSource: String = source,
    ) {
        if (fid.isBlank()) return
        synchronized(lock) {
            runCatching {
                val json = JSONObject(repo.introOutroEpisodeData)
                if (introEndMs <= 0L && outroStartMs <= 0L) {
                    json.remove(fid)
                } else {
                    json.put(fid, JSONObject().apply {
                        put("introEndMs", introEndMs)
                        put("outroStartMs", outroStartMs)
                        put("ep", episodeKey)
                        put("mkey", manualKeyOf(episodeKey).orEmpty())
                        put("src", source)
                        put("isrc", introSource)
                        put("osrc", outroSource)
                        put("conf", confidence)
                        put("t", System.currentTimeMillis())
                    })
                }
                repo.introOutroEpisodeData = json.toString()
            }
        }
    }

    fun remove(repo: VideoSettingsRepository, fid: String) {
        write(repo, fid, "", 0L, 0L, SOURCE_MANUAL, 1.0)
    }

    /**
     * 清空某一季里所有集的某一项（片头或片尾），另一项保留。
     * 同时清掉旧季级里的同一项，避免“集记录没了又被季级值顶回来”。
     *
     * @return 实际清理的集记录条数
     */
    fun clearSeasonField(
        repo: VideoSettingsRepository,
        title: String,
        season: Int,
        clearIntro: Boolean,
    ): Int {
        if (title.isBlank()) return 0
        return synchronized(lock) {
            var touched = 0
            runCatching {
                val json = JSONObject(repo.introOutroEpisodeData)
                val prefix = "$title|S$season|"
                json.keys().asSequence().toList().forEach { key ->
                    val obj = json.optJSONObject(key) ?: return@forEach
                    val ep = obj.optString("ep")
                    val mkey = obj.optString("mkey")
                    if (!ep.startsWith(prefix) && !mkey.startsWith(prefix)) return@forEach
                    if (clearIntro) {
                        obj.put("introEndMs", 0L)
                        obj.put("isrc", SOURCE_AUTO)
                    } else {
                        obj.put("outroStartMs", 0L)
                        obj.put("osrc", SOURCE_AUTO)
                    }
                    val stillIntro = obj.optLong("introEndMs", 0L) > 0L
                    val stillOutro = obj.optLong("outroStartMs", 0L) > 0L
                    if (!stillIntro && !stillOutro) {
                        json.remove(key)
                    } else {
                        // 两项只剩一项时，整条来源别再把被清掉的那项标成 manual
                        obj.put("src", SOURCE_AUTO)
                        obj.put("t", System.currentTimeMillis())
                    }
                    touched++
                }
                repo.introOutroEpisodeData = json.toString()
            }
            // 旧季级：只清同一项
            runCatching {
                val old = JSONObject(repo.introOutroData)
                val key = "${title}_S$season"
                val obj = old.optJSONObject(key)
                if (obj != null) {
                    if (clearIntro) obj.put("intro", 0) else obj.put("outro", 0)
                    if (obj.optInt("intro", 0) <= 0 && obj.optInt("outro", 0) <= 0) {
                        old.remove(key)
                    } else {
                        old.put(key, obj)
                    }
                    repo.introOutroData = old.toString()
                }
            }
            touched
        }
    }

    /** 删除某剧的所有集级记录（用 ep / mkey 字段里的“标题|”前缀匹配）。 */
    fun purgeSeries(repo: VideoSettingsRepository, title: String, fids: Collection<String>) {
        synchronized(lock) {
            runCatching {
                fids.forEach { repoFid -> remove(repo, repoFid) }
                val json = JSONObject(repo.introOutroEpisodeData)
                val removeKeys = json.keys().asSequence().filter { key ->
                    val obj = json.optJSONObject(key) ?: return@filter false
                    obj.optString("ep").startsWith("$title|") ||
                        obj.optString("mkey").startsWith("$title|")
                }.toList()
                removeKeys.forEach { json.remove(it) }
                repo.introOutroEpisodeData = json.toString()
            }
        }
    }

    private fun manualKeyOf(episodeKey: String?): String? {
        if (episodeKey.isNullOrBlank()) return null
        // "标题|S1|E2|fid" -> "标题|S1|E2"（去掉 fid，换源后仍能认回来）
        val key = episodeKey.substringBeforeLast("|")
        return key.takeIf { it.contains("|S") && it.contains("|E") }
    }
}

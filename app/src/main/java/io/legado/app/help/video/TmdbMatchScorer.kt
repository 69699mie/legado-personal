package io.legado.app.help.video

/**
 * 盘上分类 → TMDB 里该找哪一类。分类来自网盘目录（/动漫、/剧集、/电影），
 * 是唯一一个"不靠标题猜"的确定信号，用来拆同名不同类的坑：
 * 「凡人修仙传」/动漫 下是动画版，/剧集 下是真人版；「遮天」也不该配到「手遮天」。
 */
enum class ExpectedType { ANIME, SERIES, MOVIE, UNKNOWN }

/** TMDB 搜索返回的一条候选（只保留打分要用的字段） */
data class TmdbCandidate(
    val id: Int,
    val name: String,
    val year: Int? = null,
    val mediaType: String = "tv",
    val genreIds: List<Int> = emptyList(),
    /** 原始顺序：分数并列时保持"返回靠前优先"，行为可预测 */
    val index: Int = 0
)

/**
 * TMDB 搜索结果的打分与挑选（纯函数，便于单测）。
 *
 * 旧逻辑只有「标题互相包含 +5」「年份相同 +5」两条，且两个候选都满分时取第一条，
 * 结果全靠 TMDB 返回顺序：
 *  - 「手遮天」会命中「素手遮天 / 黑手遮天」（都是包含关系，分数一样）；
 *  - /动漫 下的「凡人修仙传」可能选中 2025 真人剧版（年份一对就满分）。
 *
 * 现在三层判据：
 * 1) 标题相似度（去掉季/标点/罗马数字后比较，包含关系要看"多出来的那几个字"是不是篇/季这类修饰词）；
 * 2) 类型：/动漫 优先动画（genre 16），/剧集 反过来；
 * 3) 年份：只在标题已经像了之后做微调。
 *
 * 拿不到任何"像"的候选就返回 null——宁可这次不下海报，也不把剧绑到无关条目上。
 */
object TmdbMatchScorer {

    const val ANIMATION_GENRE = 16

    private val SEASON_SUFFIX = Regex(
        "(?i)(第\\s*[0-9一二三四五六七八九十百]+\\s*[季部]|season\\s*\\d+|s\\d{1,2}(?![0-9]))"
    )
    private val NOISE = Regex("[\\s:：\\-—_·・,，.。!！?？'\"“”‘’()（）\\[\\]【】]")

    /** 多出来的字只有这些时，才认为"还是同一部"（如「沧元图」vs「沧元图 年番」） */
    private val MODIFIERS = listOf(
        "年番", "特别篇", "剧场版", "合集", "番外", "前传", "后传", "重制",
        "新篇", "篇", "ova", "recap", "special", "part", "movie"
    )

    fun expectedTypeOf(category: String?): ExpectedType = when (category?.trim()) {
        "动漫" -> ExpectedType.ANIME
        "剧集", "电视剧" -> ExpectedType.SERIES
        "电影" -> ExpectedType.MOVIE
        else -> ExpectedType.UNKNOWN
    }

    /** 归一化：小写、罗马数字转阿拉伯数字、去季号后缀、去标点空格 */
    fun normalize(raw: String): String {
        var s = raw.lowercase()
        if (s.any { it.code > 127 }) {
            // 「斗罗大陆II绝世唐门」和「斗罗大陆2绝世唐门」是同一部，中文串里不会和英文单词冲突
            s = s.replace("iii", "3").replace("ii", "2")
        }
        // 罗马数字字符（U+2160 起的大写 Ⅰ 和 U+2170 起的小写 ⅰ）也要归一，
        // 否则「斗罗大陆Ⅱ绝世唐门」和「斗罗大陆2绝世唐门」会被当成两部
        s = s.replace("Ⅰ", "1").replace("Ⅱ", "2").replace("Ⅲ", "3").replace("Ⅳ", "4")
            .replace("Ⅴ", "5").replace("Ⅵ", "6").replace("Ⅶ", "7").replace("Ⅷ", "8")
            .replace("Ⅸ", "9").replace("Ⅹ", "10")
        s = s.replace("ⅰ", "1").replace("ⅱ", "2").replace("ⅲ", "3").replace("ⅳ", "4")
            .replace("ⅴ", "5").replace("ⅵ", "6")
        s = s.replace(SEASON_SUFFIX, " ")
        return s.replace(NOISE, "")
    }

    /**
     * 标题相似度：1.0 归一化后相等；0.85 包含且长度接近；0.7 包含且多出来的是修饰词；0 不像。
     */
    fun similarity(query: String, name: String): Double {
        val a = normalize(query)
        val b = normalize(name)
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        val short = if (a.length <= b.length) a else b
        val long = if (a.length <= b.length) b else a
        if (!long.contains(short)) return 0.0
        val ratio = short.length.toDouble() / long.length
        if (ratio >= 0.85) return 0.85
        val extra = long.replace(short, "")
        // 多出来的是「年番 / 特别篇 / 剧场版」这类修饰词才算同一部；
        // 「素手遮天」多出来的「素」是实词，不算（否则「手遮天」会被它抢走）
        if (ratio >= 0.45 && extra.isNotEmpty() && extra.length <= 4 &&
            MODIFIERS.any { extra.contains(it) }
        ) {
            return 0.7
        }
        return 0.0
    }

    fun score(query: String, year: Int?, expected: ExpectedType, c: TmdbCandidate): Double {
        val sim = similarity(query, c.name)
        if (sim <= 0.0) return 0.0
        var s = sim * 12.0
        if (year != null && c.year != null && c.year > 0) {
            when {
                c.year == year -> s += 4.0
                kotlin.math.abs(c.year - year) == 1 -> s += 2.0
            }
        }
        val isAnimation = c.genreIds.contains(ANIMATION_GENRE)
        when (expected) {
            // 动漫目录里也放剧场版：电影不按"有没有动画类型"扣分，免得把剧场版判成别的
            ExpectedType.ANIME -> when {
                c.mediaType == "movie" -> Unit
                isAnimation -> s += 6.0
                else -> s -= 10.0
            }
            ExpectedType.SERIES -> s += if (isAnimation) -10.0 else 2.0
            ExpectedType.MOVIE -> s += if (c.mediaType == "movie") 6.0 else -10.0
            ExpectedType.UNKNOWN -> Unit
        }
        return s
    }

    /** 选出最像的一条；一条都不像就返回 null（不再无条件拿 results[0] 兜底） */
    fun pickBest(
        query: String,
        year: Int?,
        expected: ExpectedType,
        candidates: List<TmdbCandidate>
    ): TmdbCandidate? {
        var best: TmdbCandidate? = null
        var bestScore = 0.0
        candidates.forEach { c ->
            val s = score(query, year, expected, c)
            // 严格大于：并列时保留原始顺序靠前的，和旧行为一致
            if (s > bestScore) {
                bestScore = s
                best = c
            }
        }
        return best
    }

    /**
     * 集数落差门（只在"名字不是完全一样"的模糊命中上使用）。
     *
     * 真实案例：盘上 `动漫/遮天` 有 191 集，TMDB 里另有一条别人建的空壳「遮天 年番」只有 2 集，
     * 因为「年番」算修饰词，模糊相似度 0.7 也能命中；只看标题就会把整部剧绑到空壳上，
     * 结果一集标题都补不出来。同名的正片有 208 集，差距一眼就能看出来。
     *
     * 判据取保守侧：只有 TMDB 集数少得离谱（不到本地 1/3，且本身不到 20 集）才算错配。
     * 本地不足 10 集、或 TMDB 没给集数（0）时一律不判，避免误伤刚开播/新收录的剧。
     */
    fun isEpisodeCountImplausible(localEpisodes: Int, tmdbEpisodes: Int): Boolean {
        if (localEpisodes < 10 || tmdbEpisodes <= 0) return false
        return tmdbEpisodes < 20 && tmdbEpisodes * 3 < localEpisodes
    }
}

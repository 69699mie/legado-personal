package io.legado.app.help.video

/**
 * 影视标题里的「季标记」处理，纯函数、无副作用，便于单测。
 *
 * 解决两个实际痛点：
 * 1. 目录被聚合成「镇魂街 第一季」这种标题后，拿去搜 TMDB 搜不到 —— 搜索时要把尾巴上的季标记剥掉；
 * 2. 改完海报保存时，标题会被 TMDB 原名整个覆盖，季标记必须自动补回来，用户不用手删手补。
 */
object VideoSeasonTitle {

    /** 句尾的季标记：第N季 / 第N部 / Season N / S01（要求前面是分隔符或开头，避免误伤 AoE2 这类名字） */
    private val seasonTailRegex = Regex(
        "(?i)(?:^|[\\s._\\-·(（\\[])(?:第\\s*[0-9一二三四五六七八九十]+\\s*[季部]|season\\s*\\d{1,2}|s\\d{1,2})\\s*$"
    )

    /** 句尾的画质/来源/年份噪声 */
    private val noiseTailRegex = Regex(
        "(?i)(?:^|[\\s._\\-·(（\\[])(?:(19|20)\\d{2}|\\d{3,4}[pi]|[248]k|hdr\\d*|dolby\\s*vision|dv|blu-?ray|web-?dl|webrip|bdrip|hdrip|remux|hevc|avc|x26[45]|h\\.?26[45])\\s*$"
    )

    /** 句尾括号组，只在括号里全是噪声词时才连括号一起剥 */
    private val tailParenRegex = Regex(
        "(?:\\(([^()]*)\\)|（([^（）]*)）|\\[([^\\[\\]]*)\\]|【([^【】]*)】|\\{([^{}]*)\\})\\s*$"
    )

    private val noiseWordRegex = Regex(
        "(?i)(19|20)\\d{2}|\\d{3,4}[pi]|[248]k|hdr\\d*|dv|blu-?ray|web-?dl|webrip|bdrip|hdrip|remux|" +
            "hevc|avc|x26[45]|h\\.?26[45]|第[0-9一二三四五六七八九十]+[季部]|season\\s*\\d{1,2}|s\\d{1,2}|" +
            "国语|粤语|简中|繁中|中字|双语|完整版|未删减|蓝光|高清|超清"
    )

    /**
     * 拿去搜 TMDB 的关键词：剥掉季标记、年份、画质/来源噪声。
     * 「镇魂街 S1(2016) 4K」→「镇魂街」；「大王饶命 第一季」→「大王饶命」。
     * 剥完为空则退回原标题，保证永远有东西可搜。
     */
    fun queryOf(title: String): String {
        var s = title.trim()
        var guard = 0
        while (guard++ < 10) {
            val before = s
            val paren = tailParenIfNoise(s)
            if (paren.isNotEmpty()) {
                s = s.dropLast(paren.length)
            } else {
                val tail = seasonTail(s) ?: noiseTail(s)
                if (tail != null) s = s.dropLast(tail.length)
            }
            s = s.trimEnd(' ', '-', '_', '.', '·', '/', '(', '（', '[', '【', ')', '）', ']', '】', '}', ' ')
            if (s == before) break
        }
        return s.ifBlank { title.trim() }
    }

    /**
     * 从「目录聚合出的完整标题」里取出季后缀，用于保存时拼回。
     * groupName 有值且是标题前缀时，后缀就是前缀之后的剩余部分（最可靠，和聚合逻辑同源）。
     */
    fun seasonSuffix(originalTitle: String, groupName: String?): String {
        val t = originalTitle.trim()
        if (t.isEmpty()) return ""
        if (!groupName.isNullOrBlank() && t.startsWith(groupName)) {
            val rest = t.removePrefix(groupName).trim()
            if (rest.isNotEmpty()) return " $rest"
        }
        val tail = seasonTail(t).orEmpty().trim()
        return if (tail.isEmpty()) "" else " $tail"
    }

    /** TMDB 原名 + 原有的季后缀；原名已经带了同样的后缀就不重复拼 */
    fun withSeasonSuffix(baseTitle: String, originalTitle: String, groupName: String?): String {
        val base = baseTitle.trim()
        if (base.isEmpty()) return originalTitle.trim()
        val suffix = seasonSuffix(originalTitle, groupName).trim()
        if (suffix.isEmpty()) return base
        return if (base.endsWith(suffix)) base else "$base $suffix"
    }

    private fun seasonTail(s: String): String? = seasonTailRegex.find(s)?.value

    private fun noiseTail(s: String): String? = noiseTailRegex.find(s)?.value

    private fun tailParenIfNoise(s: String): String {
        val match = tailParenRegex.find(s) ?: return ""
        val inner = match.groupValues.drop(1).firstOrNull { it.isNotEmpty() } ?: return ""
        if (inner.isBlank()) return match.value
        val parts = inner.split(Regex("[\\s,，·/\\-]+")).filter { it.isNotBlank() }
        if (parts.isEmpty()) return match.value
        return if (parts.all { it.matches(noiseWordRegex) }) match.value else ""
    }
}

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

    /**
     * 粘在汉字后面的季标记：「精灵梦叶罗丽第十一季」。
     * 上面的正则要求「第」前面是分隔符，这种连写的一个都不剥，拿去搜 TMDB 直接 0 结果。
     * 只在句尾、且「第+数字+季/部」结尾时才生效，不会碰「第一滴血」这类名字；
     * 末尾允许跟一个 `.1` / `-2` 这样的碟号（「罗小黑电影第一部.1-PandaQT」）。
     */
    private val gluedSeasonTailRegex =
        Regex("第\\s*[0-9一二三四五六七八九十百]+\\s*[季部](\\s*[._-]\\s*\\d{1,2})?\\s*$")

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
     * 发布组 / 音轨 / 编码这类纯 ASCII 尾巴词。
     * 出现在「/动漫/罗小黑战记/TV版.AAC-ColorTV」这种目录名里，会把搜索词污染成 0 结果。
     * 只按分隔符逐 token 剥，且剥完必须还剩内容，避免把整串吃光。
     */
    private val releaseTokenRegex = Regex(
        "(?i)^(aac|aac2|ac3|eac3|dts|dtshd|flac|truehd|atmos|opus|mp3|" +
            "colortv|pandaqt|quickio|hifi|sdr|hdr|hdr10|dv|10bit|8bit|" +
            "web|webdl|webrip|bluray|bdrip|remux|hevc|avc|x264|x265|h264|h265|" +
            "2160p|1080p|720p|4k|8k|25fps|30fps|50fps|60fps|" +
            "\\d{1,2}audios?|audios?)$"
    )

    /** 剥完只剩这些词，说明原名本身是个通用词（「TV版」「合集」），去搜只会命中不相干的条目 */
    private val genericQueries = setOf(
        "tv版", "tv", "电影", "电影版", "合集", "全集", "正片", "未分类",
        "动漫", "剧集", "电视剧", "未观看", "连载", "更新"
    )

    /** 剥出来的搜索词是不是「TV版 / 合集 / 电影」这种没有辨识度的通用词 */
    fun isGenericQuery(query: String): Boolean =
        query.trim().lowercase().replace(Regex("[\\s._\\-·]"), "") in genericQueries

    /**
     * 拿去搜 TMDB 的关键词：剥掉季标记、年份、画质/来源噪声。
     * 「镇魂街 S1(2016) 4K」→「镇魂街」；「大王饶命 第一季」→「大王饶命」。
     * 剥完为空则退回原标题，保证永远有东西可搜。
     */
    fun queryOf(title: String): String {
        var s = title.trim()
        var guard = 0
        while (guard++ < 12) {
            val before = s
            val paren = tailParenIfNoise(s)
            if (paren.isNotEmpty()) {
                s = s.dropLast(paren.length)
            } else {
                val release = releaseTail(s)
                if (release.isNotEmpty()) {
                    s = s.dropLast(release.length)
                } else {
                    val tail = seasonTail(s) ?: gluedSeasonTail(s) ?: noiseTail(s)
                    if (tail != null) s = s.dropLast(tail.length)
                }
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

    private fun gluedSeasonTail(s: String): String? = gluedSeasonTailRegex.find(s)?.value

    private fun noiseTail(s: String): String? = noiseTailRegex.find(s)?.value

    /**
     * 句尾连续出现的发布组/音轨词，从外往内一层层剥，返回要丢掉的那一段原文。
     * 「TV版.AAC-ColorTV」→「.AAC-ColorTV」；「罗小黑电影第一部.1-PandaQT」→「.PandaQT」。
     */
    private fun releaseTail(s: String): String {
        var end = s.length
        var cut = ""
        while (end > 0) {
            val i = s.lastIndexOfAny(charArrayOf('.', '_', '-', ' '), end - 1)
            if (i < 0) break
            val token = s.substring(i + 1, end).trim()
            if (token.isEmpty() || !releaseTokenRegex.matches(token)) break
            val rest = s.substring(0, i).trimEnd(' ', '-', '_', '.', '·', '/')
            if (rest.isEmpty()) break
            // 英文短标题不许被剥成单词：The Web → The、Server → （无）
            // 发布组词只会挂在「有中文 / 多个词」的完整名字后面，单靠一个 ASCII 单词撑不住身份
            if (!rest.any { it.code > 127 } && rest.none { it == ' ' }) break
            cut = s.substring(i)
            end = i
        }
        return cut
    }

    private fun tailParenIfNoise(s: String): String {
        val match = tailParenRegex.find(s) ?: return ""
        val inner = match.groupValues.drop(1).firstOrNull { it.isNotEmpty() } ?: return ""
        if (inner.isBlank()) return match.value
        val parts = inner.split(Regex("[\\s,，·/\\-]+")).filter { it.isNotBlank() }
        if (parts.isEmpty()) return match.value
        return if (parts.all { it.matches(noiseWordRegex) }) match.value else ""
    }
}

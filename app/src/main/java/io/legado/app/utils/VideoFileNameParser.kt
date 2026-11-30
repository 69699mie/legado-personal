package io.legado.app.utils

data class ParsedVideoName(
    val title: String,
    val year: Int? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val isVideo: Boolean = false
)

object VideoFileNameParser {

    private val videoExts = listOf(".mp4", ".mkv", ".avi", ".ts", ".m3u8", ".mov", ".rmvb", ".flv")

    fun isSeasonFolder(folderName: String): Boolean {
        val lower = folderName.lowercase()
        return lower.matches(Regex("第([0-9一二三四五六七八九十]+)季")) || 
               lower.matches(Regex("season\\s*\\d+")) || 
               lower.matches(Regex("s\\d{1,2}"))
    }

    /**
     * 宽松识别目录名里的季号：「镇魂街 S1(2016) 4K」「Season 2 1080p」「第二季」都算，
     * 而 isSeasonFolder 只认整串就是季标记的那种干净写法。
     * 同一个剧的季度目录命名不统一时（有的叫「第一季」、有的叫「镇魂街 S1(2016) 4K」），
     * 靠它才能把它们归到同一个系列里。
     */
    fun seasonMarkerOf(folderName: String): Int? {
        val lower = folderName.lowercase()
        Regex("第\\s*([0-9]+|[一二三四五六七八九十]+)\\s*季").find(lower)?.let { m ->
            cnNumberToInt(m.groupValues[1])?.let { return it }
        }
        Regex("season\\s*(\\d{1,2})").find(lower)?.let { m ->
            m.groupValues[1].toIntOrNull()?.let { return it }
        }
        // s1 / s01：前后要有边界，避免把 US、S.W.A.T.、1080p 这类当成季
        Regex("(?<![a-z0-9])s(\\d{1,2})(?![0-9])").find(lower)?.let { m ->
            m.groupValues[1].toIntOrNull()?.let { return it }
        }
        return null
    }

    private fun cnNumberToInt(raw: String): Int? {
        raw.toIntOrNull()?.let { return it }
        if (raw.isEmpty()) return null
        val digit = mapOf(
            '一' to 1, '二' to 2, '三' to 3, '四' to 4, '五' to 5,
            '六' to 6, '七' to 7, '八' to 8, '九' to 9
        )
        if (raw == "十") return 10
        val idx = raw.indexOf('十')
        if (idx >= 0) {
            val tens = if (idx == 0) 1 else digit[raw[0]] ?: return null
            val ones = if (idx == raw.lastIndex) 0 else digit[raw.last()] ?: return null
            return tens * 10 + ones
        }
        return digit[raw.last()]
    }

    fun parse(fileName: String, parentFolder: String? = null): ParsedVideoName {
        val lowerName = fileName.lowercase()
        val isVideo = videoExts.any { lowerName.endsWith(it) }
        
        var name = fileName
        videoExts.forEach { if (name.lowercase().endsWith(it)) { name = name.dropLast(it.length) } }

        var season: Int? = null
        var episode: Int? = null
        
        if (Regex("(?i)sample|trailer|预告|片头|片尾|花絮").containsMatchIn(name)) {
            return ParsedVideoName(name, null, null, 0, isVideo)
        }

        var cleanNameForEpisode = name
            .replace(Regex("(?i)\\d{3,4}p"), "")
            .replace(Regex("(?i)\\d+k\\b"), "")
            .replace(Regex("(?i)h\\d{3}"), "")
            .replace(Regex("(19|20)\\d{2}"), "")
            .replace(Regex("(?i)x\\d{3,4}"), "")
            .replace(Regex("(?i)hevc|avc|bluray|web-dl|dvd|bdrip|hdrip|remux"), "")

        val cnEpRegex = Regex("第\\s*(\\d+)\\s*(集|话|回|期|卷)")
        cnEpRegex.find(cleanNameForEpisode)?.let {
            episode = it.groupValues[1].toIntOrNull()
        }

        if (episode == null) {
            val epRegex = Regex("(?i)EP\\s*(\\d+)")
            epRegex.find(cleanNameForEpisode)?.let {
                episode = it.groupValues[1].toIntOrNull()
            }
        }

        if (episode == null) {
            val seRegex = Regex("(?i)S\\d+E(\\d+)")
            seRegex.find(cleanNameForEpisode)?.let {
                season = it.value.substringAfter("S").substringBefore("E").toIntOrNull()
                episode = it.groupValues[1].toIntOrNull()
            }
        }

        if (episode == null) {
            val allNums = Regex("\\d+").findAll(cleanNameForEpisode).map { it.value }.toList()
            val excludedNums = setOf("720", "1080", "2160", "480", "360", "264", "265", "1440", "4320")
            for (numStr in allNums) {
                val num = numStr.toIntOrNull() ?: continue
                if (excludedNums.contains(numStr)) continue
                if (num in 1..999 && numStr.length <= 3) {
                    episode = num
                    break
                }
            }
        }

        val cnSeasonRegex = Regex("第([0-9一二三四五六七八九十]+)季")
        cnSeasonRegex.find(name)?.let {
            val sStr = it.groupValues[1]
            season = when(sStr) {
                "一" -> 1; "二" -> 2; "三" -> 3; "四" -> 4; "五" -> 5
                "六" -> 6; "七" -> 7; "八" -> 8; "九" -> 9; "十" -> 10
                else -> sStr.toIntOrNull()
            }
        }

        var year: Int? = null
        Regex("(19|20)\\d{2}").find(name)?.let {
            year = it.value.toIntOrNull()
        }

        var cleanName = name.replace(Regex("[._\\-\\[\\]()【】]"), " ")
        cleanName = cleanName.split(" ")
            .filter { word ->
                val w = word.trim()
                w.isNotEmpty() && 
                !Regex("(?i)\\d{3,4}p|\\d+k|h\\d{3}|x\\d{3,4}|hevc|avc|bluray|web-dl|dvd|bdrip|hdrip|remux|\\d{4}").matches(w)
            }
            .joinToString(" ")

        if (cleanName.isBlank() || cleanName.length < 2 || cleanName.matches(Regex("^\\d+$"))) {
            if (!parentFolder.isNullOrBlank() && !isSeasonFolder(parentFolder)) {
                cleanName = parentFolder
            } else {
                cleanName = "未知影视"
            }
        }

        return ParsedVideoName(cleanName, year, season, episode, isVideo)
    }
}
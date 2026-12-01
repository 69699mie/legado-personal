package io.legado.app.help.video

/**
 * TMDB 对没有译名、或刚上线还没填标题的集，会返回占位名：「第 219 集」「Episode 219」。
 *
 * 这类名字不能当成"这集已经有标题"。否则会出现一个很隐蔽的死循环：
 * 站点首页后来把标题补上了，但本地缓存里存着"第 219 集"这种非空占位，
 * 补标题逻辑一看"非空"就跳过，于是官网有标题、App 永远不更新。
 */
object EpisodeTitlePlaceholder {

    private val CN = Regex("^第\\s*\\d+\\s*[集话話]$")
    private val EN = Regex("^(?i)episode\\s*\\d+$")

    /** 空值、纯占位名都视为"没有可用标题" */
    fun isMissingOrPlaceholder(title: String?): Boolean {
        val t = title?.trim().orEmpty()
        if (t.isEmpty()) return true
        return CN.matches(t) || EN.matches(t)
    }

    /** 有真正可展示的标题 */
    fun hasTitle(title: String?): Boolean = !isMissingOrPlaceholder(title)

    /**
     * 清掉「同一集号在别的季上留的占位/空键」这类孤儿数据。
     *
     * 来源：早期版本把整部剧的集号都挂在识别错的季号上（斗破苍穹年番曾把 219 集记成第 5 季），
     * 写入的是「第 219 集」这种占位名；季号后来纠正成 1，真标题写进了 1_219，
     * 老键 5_219 没人清，就一直僵在缓存里。平时界面读不到它，可一旦季号再被重识别成 5，
     * 就会当场显示成「第 219 集」。
     *
     * 判据刻意做得很窄：**只有同一集号 E 在另一个季上已经有真标题**，才认为这条占位是残留。
     * 反例保护：像遮天 1_189..1_208 这种"本季确实还没出标题"的占位，同集号没有别的季有真标题，
     * 一律原样保留 —— 它们表示"还没标题"，删了反而丢信息。
     */
    fun dropStalePlaceholderKeys(titles: Map<String, String>): Map<String, String> {
        if (titles.isEmpty()) return titles
        // 集号 → 该集是否存在真标题（任意季）
        val realEpisodes = HashSet<Int>()
        titles.forEach { (key, value) ->
            val ep = key.substringAfter('_', "").toIntOrNull() ?: return@forEach
            if (hasTitle(value)) realEpisodes.add(ep)
        }
        if (realEpisodes.isEmpty()) return titles
        var dropped = false
        val kept = LinkedHashMap<String, String>(titles.size)
        titles.forEach { (key, value) ->
            val ep = key.substringAfter('_', "").toIntOrNull()
            val stale = ep != null && ep in realEpisodes && !hasTitle(value)
            if (stale) dropped = true else kept[key] = value
        }
        return if (dropped) kept else titles
    }
}

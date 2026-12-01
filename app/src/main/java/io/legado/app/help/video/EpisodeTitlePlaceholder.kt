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
}

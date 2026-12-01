package io.legado.app.help.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeTitlePlaceholderTest {

    /** TMDB 没译名时的中文占位 */
    @Test
    fun chinesePlaceholderIsNotATitle() {
        assertTrue(EpisodeTitlePlaceholder.isMissingOrPlaceholder("第 219 集"))
        assertTrue(EpisodeTitlePlaceholder.isMissingOrPlaceholder("第1集"))
        assertTrue(EpisodeTitlePlaceholder.isMissingOrPlaceholder("第 12 話"))
        assertFalse(EpisodeTitlePlaceholder.hasTitle("第 219 集"))
    }

    /** 英文兜底同样是占位 */
    @Test
    fun englishPlaceholderIsNotATitle() {
        assertTrue(EpisodeTitlePlaceholder.isMissingOrPlaceholder("Episode 217"))
        assertTrue(EpisodeTitlePlaceholder.isMissingOrPlaceholder("episode 1"))
        assertFalse(EpisodeTitlePlaceholder.hasTitle("Episode 217"))
    }

    /** 真标题（含数字、含"集"字但整体是名字）必须保留 */
    @Test
    fun realTitlesAreKept() {
        assertTrue(EpisodeTitlePlaceholder.hasTitle("七星斗圣"))
        assertTrue(EpisodeTitlePlaceholder.hasTitle("第 219 集 七星斗圣"))
        assertTrue(EpisodeTitlePlaceholder.hasTitle("Episode 217 - The Door"))
        assertTrue(EpisodeTitlePlaceholder.hasTitle("1984"))
    }

    /** 空值按"没有标题"处理 */
    @Test
    fun blankCountsAsMissing() {
        assertTrue(EpisodeTitlePlaceholder.isMissingOrPlaceholder(null))
        assertTrue(EpisodeTitlePlaceholder.isMissingOrPlaceholder(""))
        assertTrue(EpisodeTitlePlaceholder.isMissingOrPlaceholder("   "))
    }

    /** 斗破年番：真标题在 1_219，错季留的占位 5_219 是死数据，要清掉 */
    @Test
    fun stalePlaceholderOnWrongSeasonIsDropped() {
        val titles = mapOf(
            "1_219" to "七星斗圣",
            "5_219" to "第 219 集",
            "1_218" to "风雷阁"
        )
        val cleaned = EpisodeTitlePlaceholder.dropStalePlaceholderKeys(titles)
        assertFalse(cleaned.containsKey("5_219"))
        assertEquals(2, cleaned.size)
        assertEquals("七星斗圣", cleaned["1_219"])
        assertEquals("风雷阁", cleaned["1_218"])
    }

    /** 遮天 1_189..1_208 是本季确实还没标题，同集号别处也没有真标题 —— 必须原样保留 */
    @Test
    fun placeholdersWithoutSiblingTitleAreKept() {
        val titles = mapOf(
            "1_189" to "第 189 集",
            "1_190" to "第 190 集",
            "1_188" to "九龙拉棺"
        )
        val cleaned = EpisodeTitlePlaceholder.dropStalePlaceholderKeys(titles)
        assertEquals(3, cleaned.size)
        assertEquals("第 189 集", cleaned["1_189"])
    }

    /** 同一季自己的空值/占位，只要没有别的季给出真标题，也不能删 */
    @Test
    fun realMultiSeasonShowIsUntouched() {
        val titles = mapOf(
            "1_5" to "第 5 集",
            "1_6" to "收徒",
            "2_5" to "",
            "2_6" to "对决"
        )
        val cleaned = EpisodeTitlePlaceholder.dropStalePlaceholderKeys(titles)
        assertEquals(titles.size, cleaned.size)
        assertEquals("", cleaned["2_5"])
    }

    /** 没有占位可删时返回原对象，避免无意义的写盘 */
    @Test
    fun nothingToDropReturnsSameInstance() {
        val titles = mapOf("1_1" to "九龙拉棺", "1_2" to "星空古路")
        assertTrue(titles === EpisodeTitlePlaceholder.dropStalePlaceholderKeys(titles))
        val empty = emptyMap<String, String>()
        assertTrue(empty === EpisodeTitlePlaceholder.dropStalePlaceholderKeys(empty))
    }
}

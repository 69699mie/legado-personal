package io.legado.app.help.video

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
}

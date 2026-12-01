package io.legado.app.help.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TmdbMatchScorerTest {

    private fun c(
        id: Int,
        name: String,
        year: Int? = null,
        genres: List<Int> = emptyList(),
        type: String = "tv",
        index: Int = 0
    ) = TmdbCandidate(id, name, year, type, genres, index)

    private val anime = listOf(16, 10759)
    private val liveAction = listOf(18, 10765)

    /** 凡人修仙传（/动漫）：动画版 106449 和 2025 真人版 243224 同名，必须选动画 */
    @Test
    fun animeFolderPicksAnimation() {
        val cands = listOf(
            c(106449, "凡人修仙传", 2020, anime, index = 0),
            c(243224, "凡人修仙传", 2025, liveAction, index = 1),
            c(282348, "凡人修仙传：虚天战纪", 2025, anime, index = 2)
        )
        val best = TmdbMatchScorer.pickBest("凡人修仙传", null, ExpectedType.ANIME, cands)
        assertEquals(106449, best?.id)
    }

    /** 同一个标题放在 /剧集 下：这时要真人版 */
    @Test
    fun seriesFolderPicksLiveAction() {
        val cands = listOf(
            c(106449, "凡人修仙传", 2020, anime, index = 0),
            c(243224, "凡人修仙传", 2025, liveAction, index = 1)
        )
        val best = TmdbMatchScorer.pickBest("凡人修仙传", null, ExpectedType.SERIES, cands)
        assertEquals(243224, best?.id)
    }

    /** 遮天：不能被「素手遮天」「黑手遮天」抢走 */
    @Test
    fun zhetianBeatsSimilarTitles() {
        val cands = listOf(
            c(224839, "遮天", 2023, anime, index = 0),
            c(196270, "素手遮天", 2018, emptyList(), index = 1),
            c(203202, "黑手遮天", 2023, listOf(80, 18), index = 2),
            c(278875, "遮天", 2025, anime, index = 3)
        )
        val best = TmdbMatchScorer.pickBest("遮天", null, ExpectedType.ANIME, cands)
        assertEquals(224839, best?.id)
    }

    /** 手遮天：只搜到素手遮天 / 黑手遮天 / 重生之医手遮天，一个都不像 → 不匹配 */
    @Test
    fun showZhetianFindsNothing() {
        val cands = listOf(
            c(196270, "素手遮天", 2018, emptyList(), index = 0),
            c(203202, "黑手遮天", 2023, listOf(80, 18), index = 1),
            c(254134, "重生之医手遮天", 2024, emptyList(), index = 2)
        )
        assertNull(TmdbMatchScorer.pickBest("手遮天", null, ExpectedType.UNKNOWN, cands))
    }

    /** 完美世界：同名条目里取返回靠前的（并列时保持原顺序） */
    @Test
    fun tieKeepsOriginalOrder() {
        val cands = listOf(
            c(124003, "完美世界", 2021, anime, index = 0),
            c(7120, "完美世界", 2000, listOf(35), index = 1),
            c(88508, "完美的世界", 2019, listOf(18), index = 2)
        )
        val best = TmdbMatchScorer.pickBest("完美世界", null, ExpectedType.ANIME, cands)
        assertEquals(124003, best?.id)
    }

    /** 罗马数字 II 和阿拉伯数字 2 是同一部（斗罗大陆II绝世唐门） */
    @Test
    fun romanAndArabicNumberMatch() {
        assertEquals(1.0, TmdbMatchScorer.similarity("斗罗大陆2绝世唐门", "斗罗大陆II绝世唐门"), 0.0001)
    }

    /** 罗马数字是单独字符时（U+2161 Ⅱ / U+2162 Ⅲ）也要认得 */
    @Test
    fun romanCharMatchesArabic() {
        assertEquals(1.0, TmdbMatchScorer.similarity("斗罗大陆2绝世唐门", "斗罗大陆Ⅱ绝世唐门"), 0.0001)
        assertEquals(1.0, TmdbMatchScorer.similarity("斗罗大陆3绝世唐门", "斗罗大陆Ⅲ绝世唐门"), 0.0001)
    }

    /** 季号后缀不影响判定（盘上常写成「遮天 第一季」「S01」） */
    @Test
    fun seasonSuffixIgnored() {
        assertEquals(1.0, TmdbMatchScorer.similarity("遮天 第一季", "遮天"), 0.0001)
        assertEquals(1.0, TmdbMatchScorer.similarity("遮天 S01", "遮天"), 0.0001)
    }

    /** 多出来的是「年番」这类修饰词，仍算同一部（沧元图 / 沧元图 年番） */
    @Test
    fun modifierSuffixStillMatches() {
        val sim = TmdbMatchScorer.similarity("沧元图", "沧元图 年番")
        assertTrue("sim=$sim", sim > 0.6)
    }

    /** 多出来的字是实词（素手）就不算匹配，避免把手遮天配到素手遮天 */
    @Test
    fun extraRealWordDoesNotMatch() {
        assertEquals(0.0, TmdbMatchScorer.similarity("手遮天", "素手遮天"), 0.0001)
    }

    /** 电影目录：优先 movie */
    @Test
    fun movieExpectedPrefersMovie() {
        val cands = listOf(
            c(100, "某片", 2020, emptyList(), "tv", index = 0),
            c(200, "某片", 2020, emptyList(), "movie", index = 1)
        )
        assertEquals(200, TmdbMatchScorer.pickBest("某片", 2020, ExpectedType.MOVIE, cands)?.id)
    }

    /** 年份只在标题已经像了之后才起作用：差一年不足以让不相干的条目胜出 */
    @Test
    fun yearIsOnlyTieBreaker() {
        val cands = listOf(
            c(1, "遮天", 2023, anime, index = 0),
            c(2, "遮天纪", 2024, anime, index = 1)
        )
        assertEquals(1, TmdbMatchScorer.pickBest("遮天", 2024, ExpectedType.ANIME, cands)?.id)
    }

    /** 空结果 / 空标题：不匹配 */
    @Test
    fun emptyInputs() {
        assertNull(TmdbMatchScorer.pickBest("遮天", null, ExpectedType.ANIME, emptyList()))
        assertNull(TmdbMatchScorer.pickBest("", null, ExpectedType.ANIME, listOf(c(1, "遮天", 2023, anime))))
    }

    /** 动漫目录里的剧场版：movie 不该因为"没标动画类型"被扣分 */
    @Test
    fun animeFolderAllowsMovieSpecial() {
        val cands = listOf(
            c(300, "某番剧 剧场版", 2024, emptyList(), "tv", index = 0),
            c(301, "某番剧 剧场版", 2024, listOf(16), "movie", index = 1)
        )
        assertEquals(301, TmdbMatchScorer.pickBest("某番剧 剧场版", 2024, ExpectedType.ANIME, cands)?.id)
    }

    /** 分类映射：只有目录名明确时才给类型，其它一律不干预 */
    @Test
    fun expectedTypeFromCategory() {
        assertEquals(ExpectedType.ANIME, TmdbMatchScorer.expectedTypeOf("动漫"))
        assertEquals(ExpectedType.SERIES, TmdbMatchScorer.expectedTypeOf("剧集"))
        assertEquals(ExpectedType.MOVIE, TmdbMatchScorer.expectedTypeOf("电影"))
        assertEquals(ExpectedType.UNKNOWN, TmdbMatchScorer.expectedTypeOf("未分类"))
        assertEquals(ExpectedType.UNKNOWN, TmdbMatchScorer.expectedTypeOf(null))
    }

    /** 集数落差门：盘上遮天 191 集，TMDB 空壳「遮天 年番」只有 2 集，必须判为错配 */
    @Test
    fun implausibleEpisodeCountIsRejected() {
        assertTrue(TmdbMatchScorer.isEpisodeCountImplausible(191, 2))
        assertTrue(TmdbMatchScorer.isEpisodeCountImplausible(208, 12))
        assertTrue(TmdbMatchScorer.isEpisodeCountImplausible(120, 19))
    }

    /** 正常的短剧 / 正常数量差不判，避免误伤 */
    @Test
    fun plausibleEpisodeCountPasses() {
        assertFalse(TmdbMatchScorer.isEpisodeCountImplausible(26, 20))
        assertFalse(TmdbMatchScorer.isEpisodeCountImplausible(191, 208))
        assertFalse(TmdbMatchScorer.isEpisodeCountImplausible(24, 24))
        assertFalse(TmdbMatchScorer.isEpisodeCountImplausible(6, 2))
        // TMDB 没给集数（0）或被隐藏，不判
        assertFalse(TmdbMatchScorer.isEpisodeCountImplausible(191, 0))
    }
}

package io.legado.app.help.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SeasonMappingPlannerTest {

    private fun seasons(vararg pairs: Pair<Int, Int>) =
        pairs.map { TmdbSeasonInfo(it.first, it.second) }

    private fun disk(vararg eps: Int) = eps.map { DiskEpisode(1, it) }

    private fun diskRange(from: Int, to: Int) = (from..to).map { DiskEpisode(1, it) }

    /** 斗破场景：单目录 219 集，TMDB 第 5 季正好 219 集 */
    @Test
    fun exactSeasonWins() {
        val plan = SeasonMappingPlanner.plan(
            diskRange(1, 219),
            seasons(1 to 12, 2 to 26, 3 to 52, 4 to 52, 5 to 219, 6 to 8)
        )
        assertEquals(SeasonPlan.Branch.EXACT, plan.branch)
        assertEquals(listOf(5), plan.targetSeasons)
        assertEquals(219, plan.mapping.size)
        assertEquals(5 to 219, plan.mapping[DiskEpisode(1, 219)])
        assertEquals(5 to 1, plan.mapping[DiskEpisode(1, 1)])
    }

    /** 每季集数都一样时，按盘上季号取，而不是一律取最后一季（熊出没第一季 / 果宝特攻第一季） */
    @Test
    fun tiePrefersDiskSeason() {
        val plan = SeasonMappingPlanner.plan(
            (1..52).map { DiskEpisode(1, it) },
            seasons(1 to 52, 2 to 52)
        )
        assertEquals(SeasonPlan.Branch.EXACT, plan.branch)
        assertEquals(listOf(1), plan.targetSeasons)
        assertEquals(1 to 52, plan.mapping[DiskEpisode(1, 52)])
    }

    /** 盘上写明第二季、每季集数都一样：走「目录季号」，直接配第 2 季 */
    @Test
    fun tiePrefersDiskSeasonTwo() {
        val plan = SeasonMappingPlanner.plan(
            (1..52).map { DiskEpisode(2, it) },
            seasons(1 to 52, 2 to 52)
        )
        assertEquals(SeasonPlan.Branch.TAGGED, plan.branch)
        assertEquals(listOf(2), plan.targetSeasons)
    }

    /** 两季集数相同，取季号最大的那季，并留下风险说明 */
    @Test
    fun tieTakesLatestSeason() {
        val plan = SeasonMappingPlanner.plan(diskRange(1, 52), seasons(3 to 52, 5 to 52))
        assertEquals(SeasonPlan.Branch.EXACT, plan.branch)
        assertEquals(listOf(5), plan.targetSeasons)
        assertTrue(plan.risks.any { it.contains("集数都是 52") })
    }

    /** 整季连号：盘上 27..52，映射到第 2 季的 1..26 */
    @Test
    fun offsetFromNonOneStart() {
        val plan = SeasonMappingPlanner.plan(diskRange(27, 52), seasons(1 to 26, 2 to 26))
        assertEquals(SeasonPlan.Branch.EXACT, plan.branch)
        assertEquals(2, plan.targetSeasons.single())
        assertEquals(2 to 1, plan.mapping[DiskEpisode(1, 27)])
        assertEquals(2 to 26, plan.mapping[DiskEpisode(1, 52)])
    }

    /** 没有集数恰好相等的季，取能装下的最小季 */
    @Test
    fun smallestFitSeason() {
        val plan = SeasonMappingPlanner.plan(diskRange(1, 181), seasons(1 to 60, 2 to 200, 3 to 400))
        assertEquals(SeasonPlan.Branch.SMALLEST_FIT, plan.branch)
        assertEquals(2, plan.targetSeasons.single())
        assertEquals(2 to 181, plan.mapping[DiskEpisode(1, 181)])
    }

    /** 单季都装不下，但所有季加起来够：按全局连续序号展开 */
    @Test
    fun globalFlattenWhenNoSingleSeasonFits() {
        val plan = SeasonMappingPlanner.plan(
            diskRange(1, 219),
            seasons(1 to 52, 2 to 52, 3 to 52, 4 to 52, 5 to 52)
        )
        assertEquals(SeasonPlan.Branch.GLOBAL, plan.branch)
        assertEquals(1 to 52, plan.mapping[DiskEpisode(1, 52)])
        assertEquals(2 to 1, plan.mapping[DiskEpisode(1, 53)])
        assertEquals(5 to 11, plan.mapping[DiskEpisode(1, 219)])
    }

    /** 盘上本来就是多季目录：原样直配，各找各季 */
    @Test
    fun multiSeasonDirectoryKeepsItsOwnSeason() {
        val plan = SeasonMappingPlanner.plan(
            listOf(DiskEpisode(1, 1), DiskEpisode(1, 2), DiskEpisode(2, 1), DiskEpisode(2, 3)),
            seasons(1 to 26, 2 to 26)
        )
        assertEquals(SeasonPlan.Branch.MULTI_DIR, plan.branch)
        assertEquals(1 to 2, plan.mapping[DiskEpisode(1, 2)])
        assertEquals(2 to 3, plan.mapping[DiskEpisode(2, 3)])
    }

    /** 多季目录里某季在 TMDB 不存在：该季不映射，不猜 */
    @Test
    fun multiSeasonMissingTargetIsSkipped() {
        val plan = SeasonMappingPlanner.plan(
            listOf(DiskEpisode(1, 1), DiskEpisode(4, 1)),
            seasons(1 to 26, 2 to 26)
        )
        assertEquals(SeasonPlan.Branch.MULTI_DIR, plan.branch)
        assertEquals(1, plan.mapping.size)
        assertTrue(plan.risks.any { it.contains("第 4 季") })
    }

    /** 人工锁定优先于一切自动判断 */
    @Test
    fun forcedSeasonOverridesEverything() {
        val plan = SeasonMappingPlanner.plan(
            diskRange(1, 219),
            seasons(1 to 12, 5 to 219),
            forcedSeason = 3
        )
        assertEquals(SeasonPlan.Branch.FORCED, plan.branch)
        assertEquals(listOf(3), plan.targetSeasons)
        assertEquals(3 to 219, plan.mapping[DiskEpisode(1, 219)])
        assertTrue(plan.risks.any { it.contains("不在 TMDB 季清单") })
    }

    /** 缺号时不按偏移对齐，避免整体错位一位 */
    @Test
    fun nonContiguousDoesNotOffset() {
        val plan = SeasonMappingPlanner.plan(
            listOf(1, 2, 3, 50, 51).map { DiskEpisode(1, it) },
            seasons(1 to 52)
        )
        assertEquals(5, plan.mapping.size)
        assertEquals(1 to 50, plan.mapping[DiskEpisode(1, 50)])
        assertTrue(plan.risks.any { it.contains("不连续") })
    }

    /** 特别篇（season 0）不参与正片映射 */
    @Test
    fun specialsAreFiltered() {
        val plan = SeasonMappingPlanner.plan(
            diskRange(1, 12),
            seasons(0 to 30, 1 to 12)
        )
        assertEquals(SeasonPlan.Branch.EXACT, plan.branch)
        assertEquals(listOf(1), plan.targetSeasons)
    }

    /** 目录已写明是第三季：即使第四季集数也正好 26，也必须配第三季 */
    @Test
    fun taggedSeasonBeatsExactCount() {
        val plan = SeasonMappingPlanner.plan(
            (1..26).map { DiskEpisode(3, it) },
            seasons(1 to 26, 2 to 26, 3 to 26, 4 to 26)
        )
        assertEquals(SeasonPlan.Branch.TAGGED, plan.branch)
        assertEquals(listOf(3), plan.targetSeasons)
        assertEquals(3 to 26, plan.mapping[DiskEpisode(3, 26)])
    }

    /** 目录写第四季、盘上 17 集不满一季：仍配第四季，按顺序对齐 */
    @Test
    fun taggedSeasonAlignsFromFirstEpisode() {
        val plan = SeasonMappingPlanner.plan(
            (1..17).map { DiskEpisode(4, it) },
            seasons(3 to 26, 4 to 26)
        )
        assertEquals(SeasonPlan.Branch.TAGGED, plan.branch)
        assertEquals(4 to 17, plan.mapping[DiskEpisode(4, 17)])
    }

    /** 目录写的季在 TMDB 不存在：不猜其他季 */
    @Test
    fun taggedSeasonMissingInTmdbGivesNone() {
        val plan = SeasonMappingPlanner.plan(
            (1..12).map { DiskEpisode(5, it) },
            seasons(1 to 26, 2 to 26)
        )
        assertEquals(SeasonPlan.Branch.NONE, plan.branch)
        assertTrue(plan.mapping.isEmpty())
        assertTrue(plan.risks.any { it.contains("第 5 季") })
    }

    /** 盘上只有孤零零一集 120：不做偏移，宁可不映射也不串第 1 集标题 */
    @Test
    fun singleEpisodeIsNotOffset() {
        val plan = SeasonMappingPlanner.plan(
            listOf(DiskEpisode(1, 120)),
            seasons(1 to 6)
        )
        assertTrue(plan.mapping.isEmpty())
    }

    /** 完全对不上时宁可返回空，也不产出乱映射 */
    @Test
    fun noMatchReturnsEmpty() {
        val plan = SeasonMappingPlanner.plan(diskRange(1, 300), seasons(1 to 12))
        assertEquals(SeasonPlan.Branch.NONE, plan.branch)
        assertTrue(plan.mapping.isEmpty())
    }

    /** 盘上没有有效集号（解析失败）时直接放弃 */
    @Test
    fun emptyDiskGivesNone() {
        val plan = SeasonMappingPlanner.plan(emptyList(), seasons(1 to 12))
        assertEquals(SeasonPlan.Branch.NONE, plan.branch)
        assertTrue(plan.mapping.isEmpty())
    }
}

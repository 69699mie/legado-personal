package io.legado.app.help.video

import org.junit.Assert.assertEquals
import org.junit.Test

class SeasonEpisodeAlignerTest {

    @Test
    fun sameNumbersAlignDirectly() {
        val map = SeasonEpisodeAligner.align(listOf(1, 2, 3), listOf(1, 2, 3))
        assertEquals(mapOf(1 to 1, 2 to 2, 3 to 3), map)
    }

    @Test
    fun wholeSeasonNumberingAlignsByOrder() {
        val disk = (25..36).toList()
        val tmdb = (1..12).toList()
        val map = SeasonEpisodeAligner.align(disk, tmdb)
        assertEquals(12, map.size)
        assertEquals(1, map[25])
        assertEquals(12, map[36])
    }

    @Test
    fun extraEpisodeOnDiskIsNotForceMatched() {
        val disk = (1..13).toList()
        val tmdb = (1..12).toList()
        val map = SeasonEpisodeAligner.align(disk, tmdb)
        assertEquals(12, map.size)
        assertEquals(1, map[1])
        assertEquals(12, map[12])
        // 第 13 集 TMDB 没有对应编号，宁可不挂，也不借第 12 集的标题
        assertEquals(null, map[13])
    }

    @Test
    fun missingLeadingEpisodesStillMatchByNumber() {
        val disk = (2..12).toList()
        val tmdb = (1..12).toList()
        val map = SeasonEpisodeAligner.align(disk, tmdb)
        assertEquals(11, map.size)
        assertEquals(2, map[2])
        assertEquals(12, map[12])
    }

    @Test
    fun tooLargeCountDiffSkipsOrderAlign() {
        val disk = (101..120).toList()
        val tmdb = (1..12).toList()
        assertEquals(emptyMap<Int, Int>(), SeasonEpisodeAligner.align(disk, tmdb))
    }

    @Test
    fun emptyInputReturnsEmpty() {
        assertEquals(emptyMap<Int, Int>(), SeasonEpisodeAligner.align(emptyList(), listOf(1, 2)))
        assertEquals(emptyMap<Int, Int>(), SeasonEpisodeAligner.align(listOf(1, 2), emptyList()))
    }
}

package io.legado.app.help.video

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoSeasonTitleTest {

    @Test
    fun `query strips chinese season suffix`() {
        assertEquals("大王饶命", VideoSeasonTitle.queryOf("大王饶命 第一季"))
        assertEquals("镇魂街", VideoSeasonTitle.queryOf("镇魂街 第2季"))
        assertEquals("镇魂街", VideoSeasonTitle.queryOf("镇魂街 第2部"))
    }

    @Test
    fun `query strips english season marker`() {
        assertEquals("镇魂街", VideoSeasonTitle.queryOf("镇魂街 S1"))
        assertEquals("镇魂街", VideoSeasonTitle.queryOf("镇魂街 S01"))
        assertEquals("The Last of Us", VideoSeasonTitle.queryOf("The Last of Us Season 2"))
    }

    @Test
    fun `query strips noise year and resolution`() {
        assertEquals("镇魂街", VideoSeasonTitle.queryOf("镇魂街 S1(2016) 4K"))
        assertEquals("仙逆", VideoSeasonTitle.queryOf("仙逆 4K"))
        assertEquals("凡人修仙传", VideoSeasonTitle.queryOf("凡人修仙传 1080P HDR"))
        assertEquals("镇魂街", VideoSeasonTitle.queryOf("镇魂街 (2016)"))
    }

    @Test
    fun `query keeps clean title untouched`() {
        assertEquals("镇魂街", VideoSeasonTitle.queryOf("镇魂街"))
        assertEquals("Spirited Away", VideoSeasonTitle.queryOf("Spirited Away"))
        assertEquals("三体", VideoSeasonTitle.queryOf("  三体  "))
    }

    @Test
    fun `query never returns blank`() {
        assertEquals("第1季", VideoSeasonTitle.queryOf("第1季"))
    }

    @Test
    fun `suffix comes from group name prefix`() {
        assertEquals(" 第一季", VideoSeasonTitle.seasonSuffix("镇魂街 第一季", "镇魂街"))
        assertEquals(" 第二季", VideoSeasonTitle.seasonSuffix("镇魂街 第二季", "镇魂街"))
    }

    @Test
    fun `suffix is empty when title has no season`() {
        assertEquals("", VideoSeasonTitle.seasonSuffix("镇魂街", "镇魂街"))
        assertEquals("", VideoSeasonTitle.seasonSuffix("镇魂街 S1(2016) 4K", null))
    }

    @Test
    fun `manual scrape keeps season suffix on tmdb title`() {
        assertEquals(
            "镇魂街 第一季",
            VideoSeasonTitle.withSeasonSuffix("镇魂街", "镇魂街 第一季", "镇魂街")
        )
        // TMDB 返回的名字本身就带季，不重复拼
        assertEquals(
            "镇魂街 第一季",
            VideoSeasonTitle.withSeasonSuffix("镇魂街 第一季", "镇魂街 第一季", "镇魂街")
        )
        // 没有季的剧原样保存
        assertEquals(
            "镇魂街",
            VideoSeasonTitle.withSeasonSuffix("镇魂街", "镇魂街", "镇魂街")
        )
    }
}

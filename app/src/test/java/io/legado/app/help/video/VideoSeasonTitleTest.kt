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
    fun `query strips season glued to chinese title`() {
        // 「第十一季」前面没有分隔符，旧正则一条都剥不掉，拿去搜 TMDB 直接 0 结果
        assertEquals("精灵梦叶罗丽", VideoSeasonTitle.queryOf("精灵梦叶罗丽第十一季"))
        assertEquals("罗小黑战记", VideoSeasonTitle.queryOf("罗小黑战记第一部"))
        // 末尾带碟号也要能剥
        assertEquals("罗小黑电影", VideoSeasonTitle.queryOf("罗小黑电影第一部.1-PandaQT"))
        // 名字本身带「第一」但不是季标记，绝不能动
        assertEquals("第一滴血", VideoSeasonTitle.queryOf("第一滴血"))
        assertEquals("第一序列", VideoSeasonTitle.queryOf("第一序列"))
    }

    @Test
    fun `query strips release group tokens`() {
        assertEquals("TV版", VideoSeasonTitle.queryOf("TV版.AAC-ColorTV"))
        assertEquals("镇魂街", VideoSeasonTitle.queryOf("镇魂街.2Audio-QuickIO"))
        assertEquals("镇魂街", VideoSeasonTitle.queryOf("镇魂街 1080P.x265-QuickIO"))
        // 英文短标题不能被剥成单词
        assertEquals("The Web", VideoSeasonTitle.queryOf("The Web"))
        assertEquals("The Last of Us", VideoSeasonTitle.queryOf("The Last of Us 1080p"))
        // 整串都是发布组词时不许剥空
        assertEquals("ColorTV", VideoSeasonTitle.queryOf("ColorTV"))
    }

    @Test
    fun `generic query detection`() {
        assertEquals(true, VideoSeasonTitle.isGenericQuery("TV版"))
        assertEquals(true, VideoSeasonTitle.isGenericQuery(" 电影 "))
        assertEquals(true, VideoSeasonTitle.isGenericQuery("合集"))
        assertEquals(false, VideoSeasonTitle.isGenericQuery("罗小黑战记"))
        assertEquals(false, VideoSeasonTitle.isGenericQuery("TV版特别篇"))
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

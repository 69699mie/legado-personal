package io.legado.app.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoFileNameParserSeasonTest {

    private fun marker(name: String): Int = VideoFileNameParser.seasonMarkerOf(name) ?: -1

    @Test
    fun `season marker hidden inside messy folder name`() {
        assertEquals(1, marker("镇魂街 S1(2016) 4K"))
        assertEquals(2, marker("镇魂街 S2(2017) 4K"))
        assertEquals(2, marker("镇魂街 第二季"))
        assertEquals(2, marker("大王饶命 Season 2 1080p"))
        assertEquals(12, marker("某某番 第十二季"))
        assertEquals(10, marker("某某番 第十季"))
    }

    @Test
    fun `nicknames without season marker are not seasons`() {
        assertNull(VideoFileNameParser.seasonMarkerOf("镇魂街"))
        assertNull(VideoFileNameParser.seasonMarkerOf("大王饶命 第一话"))
        assertNull(VideoFileNameParser.seasonMarkerOf("1080P HDR"))
        assertNull(VideoFileNameParser.seasonMarkerOf("US 2016"))
        assertNull(VideoFileNameParser.seasonMarkerOf("S.W.A.T."))
        assertEquals(1, marker("S1"))
        // 带说明后缀的季目录也能识别
        assertEquals(1, marker("S01 特辑"))
    }

    @Test
    fun `strict season folder keeps its old meaning`() {
        assertTrue(VideoFileNameParser.isSeasonFolder("第一季"))
        assertTrue(VideoFileNameParser.isSeasonFolder("S2"))
        assertTrue(VideoFileNameParser.isSeasonFolder("Season 3"))
        assertFalse(VideoFileNameParser.isSeasonFolder("镇魂街 S1(2016) 4K"))
    }
}

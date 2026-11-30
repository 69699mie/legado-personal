package io.legado.app.help.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySyncPolicyTest {

    @Test
    fun `first miss hides but keeps cache`() {
        val d = LibrarySyncPolicy.onMissing(0)
        assertEquals(1, d.missCount)
        assertTrue(d.hideNow)
        assertFalse(d.purgeNow)
    }

    @Test
    fun `second miss confirms deletion`() {
        val d = LibrarySyncPolicy.onMissing(1)
        assertEquals(2, d.missCount)
        assertTrue(d.hideNow)
        assertTrue(d.purgeNow)
    }

    @Test
    fun `any folder failure blocks deletion judgement`() {
        assertTrue(LibrarySyncPolicy.canJudgeDeletion(10, 10))
        assertFalse(LibrarySyncPolicy.canJudgeDeletion(10, 9))
        assertFalse(LibrarySyncPolicy.canJudgeDeletion(0, 0))
    }

    @Test
    fun `excluded season folder is not a deletion`() {
        val excluded = listOf("动漫/镇魂街/第二季")
        assertTrue(LibrarySyncPolicy.isUnderExcludedPath("动漫/镇魂街/第二季", excluded))
        // 排除了整部剧，它下面的每一季都算命中
        assertTrue(
            LibrarySyncPolicy.isUnderExcludedPath(
                "动漫/镇魂街/第一季", listOf("动漫/镇魂街")
            )
        )
        // 名字只是前缀相同的兄弟目录不能误判
        assertFalse(
            LibrarySyncPolicy.isUnderExcludedPath(
                "动漫/镇魂街2/第一季", listOf("动漫/镇魂街")
            )
        )
        assertFalse(LibrarySyncPolicy.isUnderExcludedPath("动漫/仙逆/第一季", excluded))
        assertFalse(LibrarySyncPolicy.isUnderExcludedPath("", excluded))
    }

    @Test
    fun `excluded season matches when library root name was not stored`() {
        // 老数据只存 fid 不存名字：扫描出来的路径会缺库根这一层
        val excluded = listOf("动漫/镇魂街/第二季")
        assertTrue(LibrarySyncPolicy.isUnderExcludedPath("镇魂街/第二季", excluded))
        // 尾巴要整段对齐，同名的季不算
        assertFalse(LibrarySyncPolicy.isUnderExcludedPath("镇魂街2/第二季", excluded))
        assertFalse(LibrarySyncPolicy.isUnderExcludedPath("仙逆/第二季", excluded))
        // 只有一段时不做尾段猜测，避免误伤
        assertFalse(LibrarySyncPolicy.isUnderExcludedPath("第二季", excluded))
    }
}

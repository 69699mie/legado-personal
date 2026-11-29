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
}

package io.legado.app.help.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 缓存只留“当前正在看的那一集”，之前看过的都清掉。 */
class VideoCacheManagerTest {

    private val fids = (1..12).map { "ep$it" }

    @Test
    fun `middle episode keeps only itself`() {
        assertEquals(setOf("ep8"), VideoCacheManager.retainedFids(fids, "ep8"))
    }

    @Test
    fun `first episode keeps only itself`() {
        assertEquals(setOf("ep1"), VideoCacheManager.retainedFids(fids, "ep1"))
    }

    @Test
    fun `last episode keeps only itself`() {
        assertEquals(setOf("ep12"), VideoCacheManager.retainedFids(fids, "ep12"))
    }

    @Test
    fun `unknown current keeps nothing to avoid deleting everything`() {
        assertTrue(VideoCacheManager.retainedFids(fids, "missing").isEmpty())
    }

    @Test
    fun `blank current keeps nothing`() {
        assertTrue(VideoCacheManager.retainedFids(fids, "").isEmpty())
    }
}

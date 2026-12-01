package io.legado.app.help.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeTitleRefreshPolicyTest {

    private val hour = 60L * 60 * 1000

    @Test
    fun noGapNeverRefreshes() {
        assertFalse(EpisodeTitleRefreshPolicy.shouldRefresh(false, 0L, 0, 1_000_000L))
    }

    @Test
    fun neverTriedIsAllowedImmediately() {
        assertTrue(EpisodeTitleRefreshPolicy.shouldRefresh(true, 0L, 0, 1_000_000L))
    }

    @Test
    fun withinEightHoursNoRepeat() {
        val now = 100 * hour
        assertFalse(EpisodeTitleRefreshPolicy.shouldRefresh(true, now - 7 * hour, 0, now))
        assertTrue(EpisodeTitleRefreshPolicy.shouldRefresh(true, now - 8 * hour, 0, now))
    }

    @Test
    fun backoffGrowsExponentiallyAndCaps() {
        assertEquals(8 * hour, EpisodeTitleRefreshPolicy.retryIntervalMs(0))
        assertEquals(16 * hour, EpisodeTitleRefreshPolicy.retryIntervalMs(1))
        assertEquals(32 * hour, EpisodeTitleRefreshPolicy.retryIntervalMs(2))
        assertEquals(64 * hour, EpisodeTitleRefreshPolicy.retryIntervalMs(3))
        assertEquals(64 * hour, EpisodeTitleRefreshPolicy.retryIntervalMs(5))
    }

    /** 次数到顶后不再是「永久不补」，而是转 24 小时一次的低频重试 */
    @Test
    fun backoffSwitchesToLowFrequencyInsteadOfGivingUp() {
        assertEquals(24 * hour, EpisodeTitleRefreshPolicy.retryIntervalMs(6))
        assertEquals(24 * hour, EpisodeTitleRefreshPolicy.retryIntervalMs(9))

        val now = 1000 * hour
        assertFalse(EpisodeTitleRefreshPolicy.shouldRefresh(true, now - 23 * hour, 6, now))
        assertTrue(EpisodeTitleRefreshPolicy.shouldRefresh(true, now - 24 * hour, 6, now))
    }

    /** 旧缓存升级上来 titleAttemptAt=0（从没补过）：必须立即允许，不能等退避 */
    @Test
    fun legacyCacheWithZeroAttemptIsRefreshedRightAway() {
        val now = 1000 * hour
        assertTrue(EpisodeTitleRefreshPolicy.shouldRefresh(true, 0L, 8, now))
    }

    @Test
    fun backoffDelaysNextAttempt() {
        val now = 1000 * hour
        assertFalse(EpisodeTitleRefreshPolicy.shouldRefresh(true, now - 10 * hour, 2, now))
        assertTrue(EpisodeTitleRefreshPolicy.shouldRefresh(true, now - 33 * hour, 2, now))
    }

    @Test
    fun forceIgnoresThrottle() {
        val now = 100 * hour
        assertTrue(EpisodeTitleRefreshPolicy.shouldRefresh(true, now - hour, 5, now, force = true))
    }

    @Test
    fun progressResetsCounter() {
        assertEquals(0, EpisodeTitleRefreshPolicy.nextNoProgressCount(true, 5))
        assertEquals(6, EpisodeTitleRefreshPolicy.nextNoProgressCount(false, 5))
    }
}

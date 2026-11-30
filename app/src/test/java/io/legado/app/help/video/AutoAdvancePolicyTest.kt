package io.legado.app.help.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自动推进的时序用例。每一条都对应一个真实事故或回归风险：
 * - 第 5 集跳第 7 集（双重推进 / 空窗期写错进度）
 * - 同一集原地反复跳（标记跟着直链走、重复触发）
 */
class AutoAdvancePolicyTest {

    private val a = "fid_A"
    private val b = "fid_B"
    private val c = "fid_C"
    private val d = "fid_D"

    private fun state(
        loaded: String? = a,
        ui: String? = a,
        pending: String? = null,
        ordered: List<String> = listOf(a, b, c, d),
        position: Long = 0L,
        duration: Long = 12 * 60_000L,
        outro: Long = 11 * 60_000L,
        advanced: String? = null,
        warned: String? = null,
        party: Boolean = false,
    ) = AutoAdvancePolicy.State(
        loadedFid = loaded,
        uiFid = ui,
        pendingFid = pending,
        orderedFids = ordered,
        positionMs = position,
        durationMs = duration,
        outroStartMs = outro,
        advancedFid = advanced,
        warningFid = warned,
        partyActive = party,
    )

    @Test
    fun `no warning when outro is inside six second lead window`() {
        // 片尾点距结尾不足 6 秒：warningPos 会算成 0，旧逻辑一开播就弹“即将跳过片尾”
        val shortOutro = state(position = 0L, duration = 10 * 60_000L, outro = 5_000L)
        assertEquals(
            AutoAdvancePolicy.Decision.None,
            AutoAdvancePolicy.decide(shortOutro, AutoAdvancePolicy.Trigger.WARNING),
        )
        val exact = state(position = 0L, duration = 10 * 60_000L, outro = 6_000L)
        assertEquals(
            AutoAdvancePolicy.Decision.None,
            AutoAdvancePolicy.decide(exact, AutoAdvancePolicy.Trigger.WARNING),
        )
    }

    @Test
    fun `outro advances exactly one episode`() {
        val d = AutoAdvancePolicy.decide(state(position = 11 * 60_000L + 500), AutoAdvancePolicy.Trigger.OUTRO)
        assertEquals(AutoAdvancePolicy.Decision.Advance(b), d)
    }

    @Test
    fun `second trigger on same episode is ignored`() {
        // 片尾循环先跳了，播放器随后又报 ENDED —— 这正是 5 跳 7 的旧路径
        val advanced = state(advanced = a, position = 11 * 60_000L + 500)
        assertEquals(
            AutoAdvancePolicy.Decision.None,
            AutoAdvancePolicy.decide(advanced, AutoAdvancePolicy.Trigger.OUTRO),
        )
        assertEquals(
            AutoAdvancePolicy.Decision.None,
            AutoAdvancePolicy.decide(advanced.copy(positionMs = 12 * 60_000L), AutoAdvancePolicy.Trigger.ENDED),
        )
    }

    @Test
    fun `ended advances once when no outro config`() {
        val d = AutoAdvancePolicy.decide(
            state(position = 12 * 60_000L, outro = 0L),
            AutoAdvancePolicy.Trigger.ENDED,
        )
        assertEquals(AutoAdvancePolicy.Decision.Advance(b), d)
    }

    @Test
    fun `no advance while switching to next episode`() {
        // 直链还没回来，旧集已经播到片尾：这时推进就会把 5 集的位置算到 6 集头上
        val switching = state(pending = b, position = 12 * 60_000L)
        assertEquals(
            AutoAdvancePolicy.Decision.None,
            AutoAdvancePolicy.decide(switching, AutoAdvancePolicy.Trigger.OUTRO),
        )
        assertEquals(
            AutoAdvancePolicy.Decision.None,
            AutoAdvancePolicy.decide(switching, AutoAdvancePolicy.Trigger.ENDED),
        )
    }

    @Test
    fun `no advance when player and ui disagree`() {
        // url 已经切到新集，播放器还在旧集
        val mismatch = state(loaded = a, ui = b, position = 12 * 60_000L)
        assertEquals(
            AutoAdvancePolicy.Decision.None,
            AutoAdvancePolicy.decide(mismatch, AutoAdvancePolicy.Trigger.ENDED),
        )
    }

    @Test
    fun `no advance in watch party`() {
        val party = state(position = 12 * 60_000L, party = true)
        assertEquals(
            AutoAdvancePolicy.Decision.None,
            AutoAdvancePolicy.decide(party, AutoAdvancePolicy.Trigger.ENDED),
        )
        assertEquals(
            AutoAdvancePolicy.Decision.None,
            AutoAdvancePolicy.decide(party, AutoAdvancePolicy.Trigger.OUTRO),
        )
    }

    @Test
    fun `last episode warns and never advances past end`() {
        val last = state(loaded = d, ui = d, position = 12 * 60_000L)
        assertEquals(
            AutoAdvancePolicy.Decision.Warn(true),
            AutoAdvancePolicy.decide(last, AutoAdvancePolicy.Trigger.WARNING),
        )
        assertEquals(
            AutoAdvancePolicy.Decision.None,
            AutoAdvancePolicy.decide(last, AutoAdvancePolicy.Trigger.OUTRO),
        )
        assertEquals(
            AutoAdvancePolicy.Decision.NoNext(true),
            AutoAdvancePolicy.decide(last, AutoAdvancePolicy.Trigger.ENDED),
        )
    }

    @Test
    fun `warning fires once per episode and only after lead point`() {
        val early = state(position = 10 * 60_000L)
        assertEquals(
            AutoAdvancePolicy.Decision.None,
            AutoAdvancePolicy.decide(early, AutoAdvancePolicy.Trigger.WARNING),
        )
        val due = state(position = 11 * 60_000L - 5_500L)
        assertEquals(
            AutoAdvancePolicy.Decision.Warn(false),
            AutoAdvancePolicy.decide(due, AutoAdvancePolicy.Trigger.WARNING),
        )
        val already = due.copy(warningFid = a)
        assertEquals(
            AutoAdvancePolicy.Decision.None,
            AutoAdvancePolicy.decide(already, AutoAdvancePolicy.Trigger.WARNING),
        )
    }

    @Test
    fun `unknown loaded episode does nothing`() {
        val unknown = state(loaded = "fid_X", ui = "fid_X")
        assertEquals(
            AutoAdvancePolicy.Decision.None,
            AutoAdvancePolicy.decide(unknown, AutoAdvancePolicy.Trigger.ENDED),
        )
    }

    @Test
    fun `progress only saved for the episode actually loaded`() {
        // 旧集位置（接近时长）写进新集 —— 事故根因
        assertFalse(AutoAdvancePolicy.shouldSaveProgress(b, a, 12 * 60_000L, 13 * 60_000L))
        // 正常写本集
        assertTrue(AutoAdvancePolicy.shouldSaveProgress(a, a, 3 * 60_000L, 12 * 60_000L))
        // 超过本集时长
        assertFalse(AutoAdvancePolicy.shouldSaveProgress(a, a, 12 * 60_000L, 10 * 60_000L))
        // 还没装载好
        assertFalse(AutoAdvancePolicy.shouldSaveProgress(a, null, 1_000L, 0L))
        assertFalse(AutoAdvancePolicy.shouldSaveProgress(null, a, 1_000L, 0L))
        // 时长未知时允许写
        assertTrue(AutoAdvancePolicy.shouldSaveProgress(a, a, 1_000L, 0L))
    }

    @Test
    fun `advanced flag resets only when user rewinds before warning point`() {
        assertTrue(AutoAdvancePolicy.shouldResetAdvanced(a, a, 10 * 60_000L, 11 * 60_000L))
        assertFalse(AutoAdvancePolicy.shouldResetAdvanced(a, a, 11 * 60_000L, 11 * 60_000L))
        assertFalse(AutoAdvancePolicy.shouldResetAdvanced(b, a, 10 * 60_000L, 11 * 60_000L))
    }

    @Test
    fun `finished episode reopens from zero instead of its end`() {
        // 旧版本把整集时长写进进度：再点开这一集会直接落在片尾、马上又跳一集
        assertEquals(0L, AutoAdvancePolicy.resumePosition(779_881L, 702_000L))
        // 看到一半：原样续播
        assertEquals(300_000L, AutoAdvancePolicy.resumePosition(300_000L, 702_000L))
        // 没有片尾记录：保持原行为
        assertEquals(300_000L, AutoAdvancePolicy.resumePosition(300_000L, 0L))
        // 没有进度：从头
        assertEquals(0L, AutoAdvancePolicy.resumePosition(0L, 702_000L))
    }
}

package io.legado.app.help.video

/**
 * 后台「补集标题」的排期规则（纯函数，便于单测）。
 *
 * 为什么要排期而不是每次启动全刷：
 * TMDB 自己的响应有约 8 小时缓存，同一季 8 小时内重复请求拿到的是同一份数据，
 * 刷得比这更勤纯属浪费流量和第三方代理的额度。
 *
 * 连续"查了还是没标题"时按指数退避（8h → 16h → 32h → 64h 封顶），
 * 到顶后不再永久放弃，而是转成 24 小时一次的低频重试：新集标题 TMDB 常常要过几天才补上，
 * 永久放弃会让最后几集一直空着。
 *
 * 注意：这里的 lastAttemptAt 必须是「上次补标题的时间」，不能复用「上次刮削的时间」。
 * 两者混用会让新集上线那次扫描把补标题窗口整体推后 8–64 小时（曾经踩过）。
 */
object EpisodeTitleRefreshPolicy {

    const val BASE_INTERVAL_MS = 8L * 60 * 60 * 1000
    const val MAX_BACKOFF_SHIFT = 3

    /** 退避到顶之后转低频重试：24 小时一次，不再永久放弃 */
    const val LOW_FREQ_AFTER = 6
    const val LOW_FREQ_INTERVAL_MS = 24L * 60 * 60 * 1000

    /** 连续无进展时的重试间隔：8h、16h、32h、64h，之后固定 24h 低频 */
    fun retryIntervalMs(noProgressCount: Int): Long =
        if (noProgressCount >= LOW_FREQ_AFTER) LOW_FREQ_INTERVAL_MS
        else BASE_INTERVAL_MS shl noProgressCount.coerceIn(0, MAX_BACKOFF_SHIFT)

    /**
     * 这部剧现在该不该补标题。
     * @param hasGap 盘上存在集号在标题表里查不到
     * @param lastAttemptAt 上次尝试时间（0 = 从没试过，立即允许）
     * @param noProgressCount 连续"查了没进展"的次数
     */
    fun shouldRefresh(
        hasGap: Boolean,
        lastAttemptAt: Long,
        noProgressCount: Int,
        now: Long,
        force: Boolean = false
    ): Boolean {
        if (force) return true
        if (!hasGap) return false
        if (lastAttemptAt <= 0L) return true
        return now - lastAttemptAt >= retryIntervalMs(noProgressCount)
    }

    /** 本轮拿到标题后就清零，下次重新从 8 小时起算 */
    fun nextNoProgressCount(gainedTitle: Boolean, previous: Int): Int =
        if (gainedTitle) 0 else (previous + 1)
}

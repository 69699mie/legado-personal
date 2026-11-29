package io.legado.app.help.video

/**
 * 影视库「文件被删」判定：纯逻辑，便于单测。
 *
 * 规则（用户确认过的方案）：
 * - 第一轮发现某部剧的所有文件都不见了：当轮先从列表隐藏，只记一次缺席，不动缓存和进度；
 * - 第二轮仍然缺席：确认删除，清掉这部剧的刮削缓存和播放进度；
 * - 只要有任一目录读取失败，本轮不做任何删除判定，避免网盘抽风把整库误删。
 */
object LibrarySyncPolicy {

    data class MissingDecision(
        val missCount: Int,
        /** 当轮就要把这部剧从列表隐藏 */
        val hideNow: Boolean,
        /** 当轮就清理缓存和进度 */
        val purgeNow: Boolean,
    )

    fun onMissing(prevMissCount: Int): MissingDecision {
        val miss = prevMissCount + 1
        return MissingDecision(missCount = miss, hideNow = true, purgeNow = miss >= 2)
    }

    /** 只有所有勾选目录都读成功，这一轮的「缺失」才可信 */
    fun canJudgeDeletion(libsTotal: Int, libsOk: Int): Boolean =
        libsTotal > 0 && libsOk == libsTotal
}

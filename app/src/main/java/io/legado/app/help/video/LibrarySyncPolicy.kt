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

    /**
     * 这部剧本轮没扫到，是因为被用户在资源库里主动排除了，不是网盘里删了。
     * 命中即整条跳过删除判定：不记缺席，也不清缓存和进度 —— 取消排除后数据立刻回来。
     *
     * 路径按「目录相对路径」比较，和 libraryNames 存的名字链同构，例如 "动漫/镇魂街/第二季"。
     */
    fun isUnderExcludedPath(seriesPath: String, excludedPaths: List<String>): Boolean {
        val path = splitPath(seriesPath)
        if (path.isEmpty()) return false
        return excludedPaths.any { raw ->
            val excluded = splitPath(raw)
            excluded.isNotEmpty() && isSameOrUnder(path, excluded)
        }
    }

    private fun splitPath(raw: String): List<String> =
        raw.trim().split('/').map { it.trim() }.filter { it.isNotEmpty() }

    /**
     * 路径本身在排除目录下，或者两者只是「少了一段库根前缀」的同一段路径。
     *
     * 后一种情况要兜底的原因：老版本存库根时只存了 fid、没存名字，
     * 扫描出来的 seriesPath 会缺掉库根这一段（"镇魂街/第二季"），
     * 而排除记录是界面里点出来的完整路径（"动漫/镇魂街/第二季"）。
     * 只认完全前缀就会把这种季当成「网盘已删除」，把缓存和进度清掉。
     *
     * 尾段对齐只在公共尾段满 2 段时才成立，避免只靠一个「第二季」就误判到别的剧；
     * 判错的代价也只是「少清理」，不会误删别的数据。
     */
    private fun isSameOrUnder(path: List<String>, excluded: List<String>): Boolean {
        if (path == excluded) return true
        if (path.size > excluded.size) {
            return path.subList(0, excluded.size) == excluded
        }
        val tailLen = path.size
        if (tailLen < 2) return false
        return excluded.subList(excluded.size - tailLen, excluded.size) == path
    }
}

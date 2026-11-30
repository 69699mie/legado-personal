package io.legado.app.help.video

/**
 * 自动推进下一集的纯决策逻辑。
 *
 * 这里只做判断，不碰播放器、不碰 UI，目的是能把这几个曾经出过事故的时序
 * 用 JVM 单测穷举掉（第 5 集跳第 7 集、同一集原地反复跳）。
 *
 * 三条不变量：
 * 1. 只有「播放器实际加载的那一集」和「界面认定的当前集」一致时才允许推进；
 * 2. 正在切集（pendingFid 非空）时一律不推进、不提示；
 * 3. 同一集最多推进一次，除非用户把播放位置退回到片尾提示点之前重新看。
 */
object AutoAdvancePolicy {

    const val WARNING_LEAD_MS = 6000L

    enum class Trigger { WARNING, OUTRO, ENDED }

    sealed class Decision {
        object None : Decision()
        data class Warn(val isLast: Boolean) : Decision()
        data class Advance(val nextFid: String) : Decision()
        data class NoNext(val isLast: Boolean) : Decision()
    }

    data class State(
        /** 播放器真正加载的集；null = 还没装载好 */
        val loadedFid: String?,
        /** 界面（uiState.currentPlayFile）认定的当前集 */
        val uiFid: String?,
        /** 正在切换的目标集；null = 空闲 */
        val pendingFid: String?,
        /** 按集号排好的全集 fid */
        val orderedFids: List<String>,
        val positionMs: Long,
        val durationMs: Long,
        val outroStartMs: Long,
        /** 已经为哪一集推进过一次 */
        val advancedFid: String?,
        /** 已经为哪一集弹过片尾提示 */
        val warningFid: String?,
        val partyActive: Boolean,
    )

    fun decide(state: State, trigger: Trigger): Decision {
        // 一起看房间里一律不自动跳（两端标记不一致会把位置来回拽）
        if (state.partyActive) return Decision.None
        val loaded = state.loadedFid ?: return Decision.None
        val ui = state.uiFid ?: return Decision.None
        // 播放器和界面的「当前集」不是同一集：切集空窗期，任何推进都会错位
        if (loaded != ui) return Decision.None
        // 正在等新集直链：旧集播到哪都不许再推进
        if (state.pendingFid != null) return Decision.None
        val idx = state.orderedFids.indexOf(loaded)
        if (idx < 0) return Decision.None
        // 同一集只推进一次
        if (state.advancedFid == loaded) return Decision.None

        val isLast = idx == state.orderedFids.size - 1
        val hasOutro = state.outroStartMs > 0L && state.durationMs > 0L &&
            state.outroStartMs < state.durationMs

        return when (trigger) {
            Trigger.WARNING -> {
                if (!hasOutro) return Decision.None
                // 片尾点距结尾不足 6 秒时不提示：warningPos 会算成 0，一开播就弹「即将跳过片尾」
                if (state.outroStartMs <= WARNING_LEAD_MS) return Decision.None
                val warningPos = state.outroStartMs - WARNING_LEAD_MS
                if (state.positionMs < warningPos) return Decision.None
                if (state.warningFid == loaded) return Decision.None
                Decision.Warn(isLast)
            }

            Trigger.OUTRO -> {
                if (!hasOutro) return Decision.None
                if (state.positionMs < state.outroStartMs) return Decision.None
                if (isLast) Decision.None else Decision.Advance(state.orderedFids[idx + 1])
            }

            Trigger.ENDED -> {
                if (isLast) Decision.NoNext(true) else Decision.Advance(state.orderedFids[idx + 1])
            }
        }
    }

    /**
     * 进度写入校验：只能写「播放器实际加载的这一集」，且位置不能越过这一集的时长。
     * 这一条就是「第 5 集的片尾位置写进第 6 集」那次事故的兜底。
     */
    fun shouldSaveProgress(
        targetFid: String?,
        loadedFid: String?,
        positionMs: Long,
        durationMs: Long,
    ): Boolean {
        if (targetFid == null || loadedFid == null) return false
        if (targetFid != loadedFid) return false
        if (positionMs < 0L) return false
        if (durationMs > 0L && positionMs > durationMs + 1000L) return false
        return true
    }

    /**
     * 起播位置：上次已经看到片尾（含旧版本把整集时长写进进度的脏数据）就从 0 开始，
     * 否则从上次位置继续。避免「点开一集直接落在片尾、马上又跳下一集」。
     */
    fun resumePosition(savedPos: Long, outroStartMs: Long): Long {
        if (outroStartMs > 0L && savedPos >= outroStartMs) return 0L
        return if (savedPos > 0L) savedPos else 0L
    }

    /** 用户把位置退回到片尾提示点之前，允许这一集重新推进一次（正常二刷） */
    fun shouldResetAdvanced(
        advancedFid: String?,
        loadedFid: String?,
        positionMs: Long,
        outroStartMs: Long,
    ): Boolean {
        if (advancedFid == null || loadedFid == null) return false
        if (advancedFid != loadedFid) return false
        if (outroStartMs <= 0L) return false
        return positionMs < (outroStartMs - WARNING_LEAD_MS).coerceAtLeast(0L)
    }
}

package io.legado.app.ui.main.video

import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.tan
import kotlin.math.tanh

/**
 * 音量增强（阶段二：自适应响度匹配）+ 无状态软压缩/软限幅。
 *
 * 背景（实测结论）：本机片源整体响度只有 -19~-21 LUFS、真峰 -5.6 dBFS，而主流播放器
 * （夸克等）把内容归一化到 -16 LUFS 左右再输出，所以同一系统音量下听感小 4~6 dB。
 * 用户验收：本片源 +4dB（= -16 LUFS）与夸克听感一致，抖音约 -13~-14 LUFS。
 *
 * 做法：不猜固定增益，而是按 ITU-R BS.1770-4 的方法实时量出这一集的响度（LUFS），
 * 再补到目标值：补 = clamp(目标 - 实测, 0, +12) dB，再叠一层峰值护栏。
 *
 * 三条硬约束（用户明确要求）：
 *  1. 下限锁 0：本来就够响的片源一个字节都不动（增益为 1.0 时走逐字节直通，连软压缩都不参与）；
 *  2. 峰值安全：放大后由 -6dBFS 拐点的 tanh 软压缩兜底，输出永远不会越过 -1.5 dBFS
 *     （把真峰 0.55dB 的过采样低估垫进去，落在 ≤-1 dBTP 之内），代价是响的尖峰被压掉最多约 4dB；
 *  3. 不许跳变：改档位 200ms 斜坡，运行中每 100ms 最多动 0.1~0.2dB。
 *
 * 目标值：智适应 -12.0 LUFS（对齐抖音实测 -12.2），再叠加用户微调 -3~+3 dB。
 *
 * 为什么不用前视限幅器：那需要延时线 + 状态机，flush/seek/换集都要复位，
 * 一旦出错就是爆音或吞音。这里用「无记忆软压缩」——低于 knee 的采样一个字节都不动，
 * 只有真要越顶的部分才压，天然无延迟、无状态、关掉即完全直通。
 */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class LoudnessGainProcessor : BaseAudioProcessor() {

    /** 0=关（逐字节直通） 1=智适应（微调由 [trimDb] 叠加） */
    @Volatile
    private var level: Int = LEVEL_OFF

    /** 响度微调：-3~+3 dB，直接加在 -15 LUFS 的基准上 */
    @Volatile
    private var trimDb: Int = 0

    private var enabled = true
    private var currentGain = 1f
    private var targetGain = 1f
    private var rampFramesLeft = 0
    private var rampDeltaPerFrame = 0f
    private var rampTotalFrames = 0
    private var sampleRate = 44100
    private var channelCount = 2

    // 自己持有一份中转缓冲：ExoPlayer 可能把本处理器的输出缓冲再喂回来当输入，
    // 直接 out.put(inputBuffer) 会抛 "The source buffer is this buffer"
    private var scratch: ByteBuffer = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())

    // ---------------- 响度测量（BS.1770-4） ----------------
    private val shelf = Biquad()
    private val highPass = Biquad()

    /** 一个 100ms 子块有多少帧；400ms 块 = 4 个连续子块（等价于 75% 重叠） */
    private var subFrameTarget = 4410
    private var subFrames = 0
    private var subSumSq = 0.0
    private var subPeak = 0.0

    /** 最近 4 个子块的「各声道平方和之和」 */
    private val subHistory = DoubleArray(4)
    private var subHistoryPos = 0
    private var subHistoryFilled = 0

    /** 门限统计：-70~+2 dB 按 0.1dB 分箱，避免每块都全量重算 */
    private val binZ = DoubleArray(GATE_BINS)
    private val binN = IntArray(GATE_BINS)
    private var totalBlocks = 0

    private var peakHoldDb = -60.0
    private var appliedDb = 0.0
    private var pendingDb = 0.0
    private var lastAppliedDb = 0.0
    private var measuredLufs = SILENT_LUFS
    private var lastLogBlock = 0

    @Volatile
    private var forceApply = false

    @Volatile
    private var pendingNewItem = false

    /** 运行中改档位：200ms 斜坡过渡，避免爆音 */
    fun setLevel(value: Int) {
        val v = value.coerceIn(LEVEL_OFF, LEVEL_ADAPT)
        if (v == level) return
        level = v
        if (v == LEVEL_OFF) {
            // 关：立刻回到 1.0（逐字节直通），测量照旧（切回来能立刻到位）
            targetGain = 1f
            startRamp()
        } else {
            // 开：用已有的测量结果立刻落位。
            // lastAppliedDb 必须置 -inf：否则「关」把增益扶回 1.0 之后，重算结果若与关之前
            // 的数值相同（很常见），就不会触发斜坡，增益会一直停在 1.0——等于开了没反应。
            lastAppliedDb = Double.NEGATIVE_INFINITY
            forceApply = true
        }
    }

    /** 运行中改微调：目标响度变了，用最新测量结果立刻重新落位 */
    fun setTrimDb(value: Int) {
        val v = value.coerceIn(-MAX_TRIM_DB, MAX_TRIM_DB)
        if (v == trimDb) return
        trimDb = v
        if (level != LEVEL_OFF) forceApply = true
    }

    /** 起播前设置初始档位：直接到位，不做斜坡（首帧本来就没有上一帧可比） */
    fun applyInitialLevel(value: Int, trim: Int = 0) {
        level = value.coerceIn(LEVEL_OFF, LEVEL_ADAPT)
        trimDb = trim.coerceIn(-MAX_TRIM_DB, MAX_TRIM_DB)
        appliedDb = 0.0
        pendingDb = 0.0
        lastAppliedDb = 0.0
        targetGain = dbToLinear(appliedDb)
        currentGain = targetGain
        rampFramesLeft = 0
        rampDeltaPerFrame = 0f
    }

    /** 换集：丢掉上一集的响度统计（同集内 seek 不调用，保留统计） */
    fun resetForNewItem() {
        pendingNewItem = true
    }

    private fun startRamp() {
        if (!enabled || sampleRate <= 0) {
            currentGain = targetGain
            rampFramesLeft = 0
            return
        }
        // 按「采样点」计数（缓冲区里是交织采样），所以乘声道数才是真正的 200ms
        rampTotalFrames = (sampleRate * RAMP_MS / 1000 * channelCount).coerceAtLeast(1)
        rampFramesLeft = rampTotalFrames
        rampDeltaPerFrame = (targetGain - currentGain) / rampTotalFrames
    }

    override fun onConfigure(
        inputAudioFormat: AudioProcessor.AudioFormat
    ): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            // 非 16bit（浮点输出等）不接活，原样放行，宁可不变响也不能出杂音
            logW("skip: encoding=${inputAudioFormat.encoding} (only PCM16 supported)")
            enabled = false
            return inputAudioFormat
        }
        enabled = true
        sampleRate = if (inputAudioFormat.sampleRate > 0) inputAudioFormat.sampleRate else 44100
        channelCount = if (inputAudioFormat.channelCount > 0) inputAudioFormat.channelCount else 2
        subFrameTarget = (sampleRate / 10).coerceAtLeast(1)   // 100ms
        configureKWeighting()
        resetStats()
        // 起播/换集：从 0dB 起步，由测量结果在几秒内平滑推上去
        appliedDb = 0.0
        pendingDb = 0.0
        lastAppliedDb = 0.0
        targetGain = 1f
        currentGain = 1f
        rampFramesLeft = 0
        rampDeltaPerFrame = 0f
        logI("configure sr=$sampleRate ch=$channelCount level=$level trim=${trimDb}dB")
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size <= 0) {
            // replaceOutputBuffer(0) 拿到的是 clear 状态的缓冲：limit = capacity，remaining 不是 0。
            // 不显式截断就等于把整块陈旧样本当成「本轮输出」还给下游（一次 4096 字节 ≈ 21ms 旧音频），
            // 听感就是连续的「嘟」——这是必须显式 limit(0) 的原因。
            replaceOutputBuffer(0).limit(0)
            return
        }
        if (scratch.capacity() < size) {
            scratch = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())
        }
        scratch.clear()
        scratch.put(inputBuffer)
        scratch.flip()

        if (pendingNewItem) {
            pendingNewItem = false
            resetStats()
            appliedDb = 0.0
            pendingDb = 0.0
            lastAppliedDb = 0.0
            targetGain = 1f
            currentGain = 1f
            rampFramesLeft = 0
        }

        // 测量永远先做：量的是「增益之前」的原始电平（不然形成正反馈），
        // 关档也照量，这样用户随时打开能立刻落位
        measure(scratch.duplicate().order(ByteOrder.nativeOrder()).asShortBuffer())

        val out = replaceOutputBuffer(size)

        // 增益为 1.0（关档，或片源本来就够响所以补 0dB）且没有残余斜坡：逐字节直通。
        // 这一步很关键——「本来就不该动」的音频连软限幅都不参与，与改动前完全一致。
        val unity = rampFramesLeft == 0 && abs(currentGain - 1f) < 1e-4f
        if (!enabled || unity) {
            // 直通：把中转缓冲按「绝对位置」拷进输出缓冲，不依赖任何隐式 position/limit 状态。
            // 显式 limit(size) 是为了防止 outputBuffer 复用后被上一轮的 limit 影响。
            scratch.position(0)
            scratch.limit(size)
            out.limit(out.capacity())
            out.position(0)
            out.put(scratch)
            out.flip()
            return
        }

        val frames = size / 4                    // 16bit 立体声：一帧 = 4 字节
        val frameBytes = frames * 4
        val src = scratch.duplicate().order(ByteOrder.nativeOrder()).asShortBuffer()
        val dst = out.asShortBuffer()
        var gain = currentGain
        var left = rampFramesLeft
        val delta = rampDeltaPerFrame
        var leftShorts = frames * 2
        while (leftShorts > 0) {
            leftShorts--
            if (left > 0) {
                gain += delta
                left--
                if (left == 0) gain = targetGain
            }
            val s = src.get().toInt()
            // 归一化到 ±1.0 再算：KNEE/CEILING 是满刻度比例，直接拿它们和 ±32767 比较会把所有样本都当越限
            val x = s / FULL_SCALE
            var y = x * gain
            val a = abs(y)
            if (a > KNEE) {
                val sign = if (y < 0f) -1f else 1f
                val over = (a - KNEE) / (CEILING - KNEE)
                y = sign * (KNEE + (CEILING - KNEE) * tanh(over))
            }
            // 四舍五入回 16bit，避免整条链路系统性偏低半个 LSB
            var v = if (y >= 0f) (y * FULL_SCALE + 0.5f).toInt() else (y * FULL_SCALE - 0.5f).toInt()
            if (v > 32767) v = 32767
            if (v < -32768) v = -32768
            dst.put(v.toShort())
        }
        currentGain = gain
        rampFramesLeft = left
        // 注意：dst 是 asShortBuffer() 视图，写它不会推进 out 的 position，
        // 必须手动把 position 置到已写入的字节数再 flip，否则输出缓冲是空的（音频会静音、播放器卡住）
        out.position(frameBytes)
        // 不足一帧的尾字节（PCM 正常不会出现）原样搬过去，绝不留未写入的字节
        if (frameBytes < size) {
            scratch.position(frameBytes)
            out.put(scratch)
        }
        out.flip()
    }

    override fun onFlush() {
        // 换集/seek：滤波器状态和半块数据要清（避免把上一段尾巴带进来）；
        // 响度统计保留——同一个片源里拖进度不需要重新收敛
        shelf.reset()
        highPass.reset()
        subFrames = 0
        subSumSq = 0.0
        subPeak = 0.0
        subHistory.fill(0.0)
        subHistoryPos = 0
        subHistoryFilled = 0
        currentGain = targetGain
        rampFramesLeft = 0
        rampDeltaPerFrame = 0f
    }

    override fun onReset() {
        resetStats()
        currentGain = targetGain
        rampFramesLeft = 0
        rampDeltaPerFrame = 0f
    }

    // ---------------- 测量实现 ----------------

    private fun resetStats() {
        shelf.reset()
        highPass.reset()
        subFrames = 0
        subSumSq = 0.0
        subPeak = 0.0
        subHistory.fill(0.0)
        subHistoryPos = 0
        subHistoryFilled = 0
        binZ.fill(0.0)
        binN.fill(0)
        totalBlocks = 0
        peakHoldDb = -60.0
        measuredLufs = SILENT_LUFS
        lastLogBlock = 0
    }

    /** K 加权系数：De Man 的任意采样率推导，48k 下与 ITU-R BS.1770-4 表值完全一致 */
    private fun configureKWeighting() {
        val fs = sampleRate.toDouble()
        // 第一级：高架（模拟头部声学）
        val k1 = tan(Math.PI * 1681.974450955533 / fs)
        val vh = 10.0.pow(3.999843853973347 / 20.0)
        val vb = vh.pow(0.4996667741545416)
        val q1 = 0.7071752369554196
        val a01 = 1.0 + k1 / q1 + k1 * k1
        shelf.set(
            ((vh + vb * k1 / q1 + k1 * k1) / a01).toFloat(),
            ((2.0 * (k1 * k1 - vh)) / a01).toFloat(),
            (((vh - vb * k1 / q1 + k1 * k1) / a01)).toFloat(),
            ((2.0 * (k1 * k1 - 1.0)) / a01).toFloat(),
            (((1.0 - k1 / q1 + k1 * k1) / a01)).toFloat()
        )
        // 第二级：RLB 高通（去低频）。b 系数按标准不归一化（b0=1,b1=-2,b2=1）
        val k2 = tan(Math.PI * 38.13547087602444 / fs)
        val q2 = 0.5003270373253953
        val a02 = 1.0 + k2 / q2 + k2 * k2
        highPass.set(
            1f, -2f, 1f,
            ((2.0 * (k2 * k2 - 1.0)) / a02).toFloat(),
            ((1.0 - k2 / q2 + k2 * k2) / a02).toFloat()
        )
    }

    private fun measure(buf: java.nio.ShortBuffer) {
        if (!enabled) return
        val ch = channelCount
        while (buf.hasRemaining()) {
            var sumSq = 0.0
            for (c in 0 until ch) {
                if (!buf.hasRemaining()) break
                val x = buf.get() / FULL_SCALE_D
                val y = highPass.process(shelf.process(x))
                sumSq += y * y
                val a = abs(x)
                if (a > subPeak) subPeak = a
            }
            subSumSq += sumSq
            subFrames++
            if (subFrames >= subFrameTarget) finishSubBlock()
        }
    }

    private fun finishSubBlock() {
        subHistory[subHistoryPos] = subSumSq
        subHistoryPos = (subHistoryPos + 1) % 4
        if (subHistoryFilled < 4) subHistoryFilled++

        val peakDb = if (subPeak > 1e-7) 20.0 * log10(subPeak) else -100.0
        // 峰值保持：立刻跟涨、按 0.5dB/s 缓慢回落（约 30 秒窗口的保守估计）
        peakHoldDb = if (peakDb > peakHoldDb) peakDb else (peakHoldDb - PEAK_DECAY_DB).coerceAtLeast(-60.0)

        subFrames = 0
        subSumSq = 0.0
        subPeak = 0.0

        if (subHistoryFilled < 4) return
        var blockSum = 0.0
        for (i in 0 until 4) blockSum += subHistory[i]
        val z = blockSum / (4.0 * subFrameTarget)
        if (z <= 0.0) return
        val blockLufs = -0.691 + 10.0 * log10(z)
        if (blockLufs < ABS_GATE_LUFS) return
        val idx = ((blockLufs - ABS_GATE_LUFS) * 10.0).toInt().coerceIn(0, GATE_BINS - 1)
        binZ[idx] += z
        binN[idx]++
        totalBlocks++

        if (level != LEVEL_OFF) updateGain()
    }

    /** 门限积分响度：先过 -70 绝对门，再按「相对 -10」二次门 */
    private fun integratedLufs(): Double {
        var sumZ = 0.0
        var n = 0
        for (i in 0 until GATE_BINS) {
            if (binN[i] > 0) {
                sumZ += binZ[i]
                n += binN[i]
            }
        }
        if (n == 0) return SILENT_LUFS
        val ungated = -0.691 + 10.0 * log10(sumZ / n)
        val relGate = ungated - 10.0
        var sumZ2 = 0.0
        var n2 = 0
        for (i in 0 until GATE_BINS) {
            if (binN[i] == 0) continue
            val center = ABS_GATE_LUFS + (i + 0.5) / 10.0
            if (center > relGate) {
                sumZ2 += binZ[i]
                n2 += binN[i]
            }
        }
        if (n2 == 0) return ungated
        return -0.691 + 10.0 * log10(sumZ2 / n2)
    }

    private fun updateGain() {
        if (totalBlocks < MIN_BLOCKS) return
        val lufs = integratedLufs()
        measuredLufs = lufs
        // 静音/近静音（全被 -70 绝对门滤掉）时绝不补增益，否则会把底噪推上来
        if (lufs <= ABS_GATE_LUFS) return

        var want = (targetLufs() - lufs).coerceIn(0.0, MAX_BOOST_DB)
        // 峰值护栏（配合 -6dBFS 软压缩）：允许峰值被推过满刻度 PEAK_OVERSHOOT_DB，多出来的由 tanh 压掉。
        // 硬性事实：软压缩的输出永远不会超过 CEILING(-1.5 dBFS)，所以这里只管“别把峰值压得太狠”。
        val peakCap = (PEAK_OVERSHOOT_DB - peakHoldDb).coerceAtLeast(0.0)
        if (want > peakCap) want = peakCap

        if (forceApply) {
            forceApply = false
            appliedDb = want
            pendingDb = want
        } else {
            if (abs(want - pendingDb) > DEAD_BAND_DB) pendingDb = want
            val fast = totalBlocks < FAST_SETTLE_BLOCKS
            val rise = if (fast) FAST_RISE_DB_PER_BLOCK else RISE_DB_PER_BLOCK
            val fall = if (fast) FAST_FALL_DB_PER_BLOCK else FALL_DB_PER_BLOCK
            appliedDb = when {
                pendingDb - appliedDb > rise -> appliedDb + rise
                appliedDb - pendingDb > fall -> appliedDb - fall
                else -> pendingDb
            }
        }
        if (abs(appliedDb - lastAppliedDb) > GAIN_EPS_DB) {
            lastAppliedDb = appliedDb
            targetGain = dbToLinear(appliedDb)
            startRamp()
        }
        if (totalBlocks - lastLogBlock >= 10) {
            lastLogBlock = totalBlocks
            logI(
                "loud=${fmt(lufs)} LUFS peak=${fmt(peakHoldDb)} cap=${fmt(peakCap)} " +
                    "gain=${fmt(appliedDb)} dB want=${fmt(want)} trim=${trimDb}"
            )
        }
    }

    private fun targetLufs(): Double = TARGET_LUFS + trimDb

    private fun fmt(v: Double): String = String.format(java.util.Locale.US, "%.1f", v)

    // 日志包一层：单元测试环境里 android.util.Log 是桩，直接调会抛异常
    private fun logI(msg: String) { runCatching { Log.i(TAG, msg) } }
    private fun logW(msg: String) { runCatching { Log.w(TAG, msg) } }

    // 单元测试观察用（不参与运行时逻辑）
    internal fun gainDbForTest(): Double = appliedDb
    internal fun lufsForTest(): Double = measuredLufs
    internal fun peakHoldForTest(): Double = peakHoldDb

    /** 直通型双二阶（Direct Form I），状态用 double 减少长时间累积误差 */
    private class Biquad {
        private var b0 = 1.0
        private var b1 = 0.0
        private var b2 = 0.0
        private var a1 = 0.0
        private var a2 = 0.0
        private var x1 = 0.0
        private var x2 = 0.0
        private var y1 = 0.0
        private var y2 = 0.0

        fun set(nb0: Float, nb1: Float, nb2: Float, na1: Float, na2: Float) {
            b0 = nb0.toDouble(); b1 = nb1.toDouble(); b2 = nb2.toDouble()
            a1 = na1.toDouble(); a2 = na2.toDouble()
            reset()
        }

        fun process(x: Double): Double {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x
            y2 = y1; y1 = y
            return y
        }

        fun reset() {
            x1 = 0.0; x2 = 0.0; y1 = 0.0; y2 = 0.0
        }
    }

    companion object {
        const val LEVEL_OFF = 0
        const val LEVEL_ADAPT = 1

        /** 微调范围 ±3dB（与 Spotify「高/正常/低」三档的 +3/0/-5 幅度对齐，取对称的一段） */
        const val MAX_TRIM_DB = 3

        private const val TAG = "LoudnessGain"

        /** 斜坡时长：改档位时 200ms 过渡 */
        private const val RAMP_MS = 200

        /**
         * -6 dBFS（0.501）：软压缩拐点。原来定在 -1.5 dBFS，只削最顶上那一点点，
         * 导致增益被峰值死锁在 +4~5dB（片源真峰 -5.6 dBFS，护栏 -1.0）。把拐点前移到 -6 dBFS 后，
         * 响的那一小段先被 tanh 平滑压住，腾出 3~4dB 余量给静的音轨用，听感更接近抖音。
         */
        private const val KNEE = 0.501f

        /**
         * -1.5 dBFS：软压缩上限（满刻度比例 0.841）。
         * 这里限的是「采样峰」，而 BS.1770 真峰要 4 倍过采样估，48k 下最坏低估约 0.55dB
         * （EBU Tech 3343 据此把制作上限定在 -1 dBTP）。取 -1.5 就是把这 0.55dB 低估垫进去：
         * 采样峰 -1.5 dBFS → 真峰最坏约 -0.95 dBTP，仍落在 GY/T 377-2023 的 ≤-1 dBTP 之内。
         * 代价只是整体低 0.5dB（小于人耳约 1dB 的可闻阈值），换来蓝牙 AAC/系统音效叠加时也不破音。
         */
        private const val CEILING = 0.841f

        /**
         * 峰值超推上限：允许把「样本峰」推到满刻度以上 3dB，由上面的软压缩吃掉。
         * 对应“峰值被压掉最多约 4dB”，是听感失真与响度之间的折中；超过就会像廉价电视一样发闷。
         * 原来的 -1.0 是“峰值一个字节都不许越过”，已不再适用。
         */
        private const val PEAK_OVERSHOOT_DB = 3.0

        /** 16bit PCM 满刻度，用来在归一化域和采样值域之间换算 */
        private const val FULL_SCALE = 32767f
        private const val FULL_SCALE_D = 32767.0

        /**
         * 目标响度：-12.0 LUFS，对齐抖音实测约 -12.2（短视频平台普遍 -16~-12）。
         * 不取国标 -15：那是"节目之间不忽大忽小"的统一线，按它做会明显比别的 App 轻。
         * 也不再往上：峰值天花板固定在 -1.5dBFS，目标每抬 1dB，爆炸段就多被压 1dB。
         */
        private const val TARGET_LUFS = -12.0

        /** 最多补 12dB（软压缩腾出了峰值余量，静音片源才有机会补到目标） */
        private const val MAX_BOOST_DB = 12.0

        /** 至少攒满 5 秒数据才动手，避免开头几句话误判 */
        private const val MIN_BLOCKS = 50

        /**
         * 回升速度：1.5 dB/s（0.15dB/100ms）。
         * 必须比下降慢——「快降慢升」是压缩器的通行做法（快起音、可控释音），
         * 升降同速会在连串爆点片源上产生 0.5~1Hz 的「呼哧」式音量摇摆。
         */
        private const val RISE_DB_PER_BLOCK = 0.15

        /** 下降速度：3 dB/s（0.3dB/100ms）。爆点一来立刻让位，避免瞬态被 tanh 硬啃 */
        private const val FALL_DB_PER_BLOCK = 0.3

        /** 前 10 秒允许 3dB/s 快速落位（上升），之后回到 1.5dB/s 慢速微调 */
        private const val FAST_SETTLE_BLOCKS = 100
        private const val FAST_RISE_DB_PER_BLOCK = 0.3

        /** 前 10 秒可 6dB/s 让位（下降），之后 3dB/s */
        private const val FAST_FALL_DB_PER_BLOCK = 0.6
        private const val DEAD_BAND_DB = 0.5
        private const val GAIN_EPS_DB = 0.05

        /**
         * 峰值保持的回落速度：每 100ms 降 0.2dB（=2dB/s）。
         * 原来 0.5dB/s 太慢，一记爆炸把增益锁下去要十几秒才恢复，后面的对白也跟着发闷；
         * 提到 2dB/s 后约 1~2 秒回到位。再快（3dB/s）会让连串爆点的片源反复抖增益，所以不取。
         */
        private const val PEAK_DECAY_DB = 0.2

        /** 绝对门限与分箱 */
        private const val ABS_GATE_LUFS = -70.0
        private const val GATE_BINS = 720

        private const val SILENT_LUFS = -100.0

        private fun dbToLinear(db: Double): Float = 10.0.pow(db / 20.0).toFloat()
    }
}

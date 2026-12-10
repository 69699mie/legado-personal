package io.legado.app.ui.main.video

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 自适应响度处理器的行为验证（第 2 阶段）。
 *
 * 每条用例对应一个用户要求：
 *  1. 关档逐字节直通 —— 等价于没有这个功能；
 *  2. 本来就够响的片源一字节都不动 —— 增益落在 1.0 时也走直通，连软限幅都不参与；
 *  3. 偏轻的片源补到 -13 LUFS 附近；很轻的片源最多补 12dB；
 *  4. 峰值护栏：允许峰值被推过满刻度 3dB，但软压缩保证输出不越过 -1.0 dBFS；
 *  5. 微调 ±3dB 直接平移目标响度；
 *  6. 静音不补增益（不然底噪被推上来）；
 *  7. 测量符合 BS.1770-4：1kHz 正弦的读数与理论值一致（校验 K 加权系数）。
 */
class LoudnessGainProcessorTest {

    private val format = AudioProcessor.AudioFormat(44100, 2, C.ENCODING_PCM_16BIT)

    // ---------------- 工具 ----------------

    private fun pcm(samples: IntArray): ByteBuffer {
        val buf = ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.nativeOrder())
        samples.forEach { buf.putShort(it.toShort()) }
        buf.flip()
        return buf
    }

    /** 立体声 1kHz 正弦，amp 是相对满刻度的峰值（0.1 = -20dBFS 峰值） */
    private fun tone(seconds: Double, amp: Double, freq: Double = 1000.0): ShortArray {
        val frames = (seconds * 44100).toInt()
        val out = ShortArray(frames * 2)
        for (i in 0 until frames) {
            val s = (amp * Math.sin(2.0 * Math.PI * freq * i / 44100.0) * 32767.0).toInt().toShort()
            out[i * 2] = s
            out[i * 2 + 1] = s
        }
        return out
    }

    /** 高峰值、低平均：短脉冲串（周期固定），用来触发峰值护栏 */
    private fun bursts(seconds: Double, amp: Double, onFrames: Int, periodFrames: Int): ShortArray {
        val frames = (seconds * 44100).toInt()
        val out = ShortArray(frames * 2)
        var pos = 0
        while (pos < frames) {
            for (k in 0 until onFrames) {
                if (pos >= frames) break
                val s = (amp * Math.sin(2.0 * Math.PI * 1000.0 * k / 44100.0) * 32767.0).toInt().toShort()
                out[pos * 2] = s
                out[pos * 2 + 1] = s
                pos++
            }
            pos += periodFrames - onFrames
        }
        return out
    }

    /** 按 4096 帧一片喂进去（模拟 ExoPlayer 的分片），返回最后一片的输出 */
    private fun feed(
        processor: LoudnessGainProcessor,
        data: ShortArray,
        chunkFrames: Int = 4096
    ): ShortArray {
        var last = ShortArray(0)
        var pos = 0
        val frames = data.size / 2
        while (pos < frames) {
            val n = minOf(chunkFrames, frames - pos)
            val buf = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder())
            buf.asShortBuffer().put(data, pos * 2, n * 2)
            buf.limit(n * 4)
            buf.rewind()
            processor.queueInput(buf)
            val out = processor.getOutput()
            last = ShortArray(out.remaining() / 2)
            out.asShortBuffer().get(last)
            pos += n
        }
        return last
    }

    /** 同 [feed]，但返回「整段输出的最大绝对值」——脉冲串的最后一屏通常是静音的，单看末屏会误判 */
    private fun feedMaxPeak(
        processor: LoudnessGainProcessor,
        data: ShortArray,
        chunkFrames: Int = 4096
    ): Int {
        var pos = 0
        var peak = 0
        val frames = data.size / 2
        while (pos < frames) {
            val n = minOf(chunkFrames, frames - pos)
            val buf = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder())
            buf.asShortBuffer().put(data, pos * 2, n * 2)
            buf.limit(n * 4)
            buf.rewind()
            processor.queueInput(buf)
            val out = processor.getOutput()
            while (out.hasRemaining()) {
                val v = Math.abs(out.getShort().toInt())
                if (v > peak) peak = v
            }
            pos += n
        }
        return peak
    }

    private fun newProcessor(level: Int, trim: Int = 0): LoudnessGainProcessor =
        LoudnessGainProcessor().apply {
            applyInitialLevel(level, trim)
            configure(format)
            flush()
        }

    // ---------------- 用例 ----------------

    @Test
    fun off_isBitExactPassthrough() {
        val samples = intArrayOf(0, 1000, -1000, 12000, -12000, 32767, -32768, 3, -3, 25000)
        val processor = newProcessor(LoudnessGainProcessor.LEVEL_OFF)
        processor.queueInput(pcm(samples))
        val out = processor.getOutput()
        val got = ShortArray(out.remaining() / 2)
        out.asShortBuffer().get(got)
        assertArrayEquals(samples.map { it.toShort() }.toShortArray(), got)

        // 长时间运行 + 测量在跑，也不许动一个字节
        val body = tone(20.0, 0.1)
        val last = feed(processor, body)
        val expectTail = body.copyOfRange(body.size - last.size, body.size)
        // 逐样本允许 ±1LSB（这里应完全相等）
        var maxDiff = 0
        for (i in expectTail.indices) {
            val d = Math.abs(expectTail[i] - last[i])
            if (d > maxDiff) maxDiff = d
        }
        assertTrue("关档长期运行后必须逐样本直通，最大偏差 $maxDiff", maxDiff == 0)
        assertEquals("关档不应产生任何增益", 0.0, processor.gainDbForTest(), 1e-9)
    }

    @Test
    fun nonPcm16_isBypassed() {
        val floatFormat = AudioProcessor.AudioFormat(44100, 2, C.ENCODING_PCM_FLOAT)
        val processor = LoudnessGainProcessor()
        processor.applyInitialLevel(LoudnessGainProcessor.LEVEL_ADAPT)
        processor.configure(floatFormat)
        processor.flush()
        val input = ByteBuffer.allocateDirect(16).order(ByteOrder.nativeOrder())
        input.putFloat(0.5f); input.putFloat(-0.5f); input.putFloat(0.1f); input.putFloat(-0.1f)
        input.flip()
        val copy = input.duplicate()
        processor.queueInput(input)
        val out = processor.getOutput()
        val expected = ByteArray(copy.remaining()).also { copy.get(it) }
        val actual = ByteArray(out.remaining()).also { out.get(it) }
        assertArrayEquals(expected, actual)
    }

    @Test
    fun loudSource_isNotTouched() {
        // 峰值 -6dBFS 的正弦 ≈ -7 LUFS，远高于目标 -15 → 既不补也不衰减
        val data = tone(12.0, 0.5)
        val processor = newProcessor(LoudnessGainProcessor.LEVEL_ADAPT)
        val last = feed(processor, data)
        assertEquals("本来就够响的片源必须 0dB", 0.0, processor.gainDbForTest(), 0.01)
        val expectTail = data.copyOfRange(data.size - last.size, data.size)
        assertArrayEquals("0dB 时必须逐样本直通", expectTail, last)
    }

    @Test
    fun quietSource_convergesTowardTarget() {
        // 0.1 峰值 ≈ -20.7 LUFS，目标 -12 → 需要约 +8.7dB（峰值 -20dBFS，护栏允许 23dB，不干预）
        val processor = newProcessor(LoudnessGainProcessor.LEVEL_ADAPT)
        feed(processor, tone(20.0, 0.1))
        val gain = processor.gainDbForTest()
        assertTrue("应补到 +8.7dB 附近，实际 $gain", gain in 7.9..9.6)
        assertEquals("1kHz 立体声 0.1 峰值应为 -20.7 LUFS", -20.7, processor.lufsForTest(), 0.6)
    }

    @Test
    fun veryQuietSource_isCappedAt12db() {
        // 0.01 峰值 ≈ -40.7 LUFS，理论要 +27dB，必须被 MAX_BOOST 卡在 12dB
        val processor = newProcessor(LoudnessGainProcessor.LEVEL_ADAPT)
        feed(processor, tone(25.0, 0.01))
        val gain = processor.gainDbForTest()
        assertTrue("必须被 12dB 上限卡住，实际 $gain", gain in 11.0..12.1)
    }

    @Test
    fun peakCap_allowsPeakOvershootButStaysUnderCeiling() {
        // 峰值约 -2dBFS、平均约 -21.6 LUFS：目标差 8.6dB，护栏允许峰值超推 3dB → 上限约 5dB
        val processor = newProcessor(LoudnessGainProcessor.LEVEL_ADAPT)
        val last = feed(processor, bursts(20.0, 0.8, onFrames = 220, periodFrames = 44100))
        val gain = processor.gainDbForTest()
        val peak = processor.peakHoldForTest()
        assertTrue("护栏应给到约 5dB，实际增益 $gain dB（peak=$peak）", gain in 4.2..5.6)
        assertTrue("峰值保持应接近 -2dBFS，实际 $peak", peak > -4.0)
        // 关键安全不变量：软压缩兜底后，输出绝不允许越过 -1.5 dBFS（0.841 × 32767 ≈ 27575）
        val outPeak = last.maxOf { Math.abs(it.toInt()) }
        assertTrue("输出峰必须被压在 -1.5dBFS 以内，实际 $outPeak", outPeak <= 27600)
    }

    @Test
    fun boostedSignal_isCompressedNotHardClipped() {
        // 峰值 -6dBFS、平均约 -25.7 LUFS 的脉冲串：护栏给约 +8.4dB（峰值保持按 2dB/s 回落，
        // 两记脉冲之间的空档已经把峰值保持放低了一档），推完峰值到 +2.5dBFS，
        // 超推部分必须被 tanh 软压缩吃掉，输出贴在 -1.5dBFS 附近（不许出现硬削平/回绕）
        val processor = newProcessor(LoudnessGainProcessor.LEVEL_ADAPT)
        val outPeak = feedMaxPeak(processor, bursts(20.0, 0.5, onFrames = 220, periodFrames = 44100))
        val gain = processor.gainDbForTest()
        assertTrue("应补到 8.4dB 附近，实际 $gain", gain in 7.5..9.5)
        assertTrue("输出峰必须 ≤ -1.5dBFS（软压缩生效），实际 $outPeak", outPeak <= 27600)
        assertTrue("软压缩应把接近满刻度的峰压到 -2dBFS 以内，实际 $outPeak", outPeak > 24000)
    }

    @Test
    fun trim_shiftsTargetByDb() {
        val base = newProcessor(LoudnessGainProcessor.LEVEL_ADAPT, 0)
        feed(base, tone(20.0, 0.1))
        val minus3 = newProcessor(LoudnessGainProcessor.LEVEL_ADAPT, -3)
        feed(minus3, tone(20.0, 0.1))
        val diff = base.gainDbForTest() - minus3.gainDbForTest()
        assertEquals("微调 -3dB 应让补增益少 3dB", 3.0, diff, 0.6)
    }

    @Test
    fun silence_neverGetsBoosted() {
        val processor = newProcessor(LoudnessGainProcessor.LEVEL_ADAPT)
        feed(processor, ShortArray(44100 * 2 * 10))
        assertEquals("静音不得补增益", 0.0, processor.gainDbForTest(), 1e-9)
    }

    @Test
    fun switchingOff_returnsToBitExactPassthrough() {
        val processor = newProcessor(LoudnessGainProcessor.LEVEL_ADAPT)
        feed(processor, tone(15.0, 0.05))
        assertTrue("先确认已经补上去了", processor.gainDbForTest() > 3.0)
        processor.setLevel(LoudnessGainProcessor.LEVEL_OFF)
        // 先跑 0.5 秒把 200ms 斜坡走完
        feed(processor, ShortArray(44100))
        val tailIn = tone(0.5, 0.05)
        val tailOut = feed(processor, tailIn)
        val expect = tailIn.copyOfRange(tailIn.size - tailOut.size, tailIn.size)
        var maxDiff = 0
        for (i in expect.indices) {
            val d = Math.abs(expect[i] - tailOut[i])
            if (d > maxDiff) maxDiff = d
        }
        assertTrue("关档后必须逐样本直通，最大偏差 $maxDiff", maxDiff <= 1)
    }

    @Test
    fun togglingOffThenOn_reappliesGain() {
        val p = newProcessor(LoudnessGainProcessor.LEVEL_ADAPT)
        feed(p, tone(15.0, 0.1))
        assertTrue("前置条件：应已补到 +5dB 以上", p.gainDbForTest() > 3.0)

        val ref = tone(1.0, 0.1)
        val refPeak = ref.maxOf { Math.abs(it.toInt()) }

        // 关：0.2 秒斜坡之后应回到原始电平
        p.setLevel(LoudnessGainProcessor.LEVEL_OFF)
        feed(p, tone(0.6, 0.1))
        val offPeak = feed(p, ref).maxOf { Math.abs(it.toInt()) }
        assertTrue("关档后应回到原始电平（$offPeak vs $refPeak）", offPeak <= refPeak + 2)

        // 再开：必须把之前的增益重新落上去（历史 bug：这里会一直停在 1.0）
        p.setLevel(LoudnessGainProcessor.LEVEL_ADAPT)
        feed(p, tone(0.3, 0.1))
        val onPeak = feed(p, ref).maxOf { Math.abs(it.toInt()) }
        assertTrue("重新开启必须恢复增益（$onPeak vs $refPeak）", onPeak > refPeak * 1.6)
    }

    @Test
    fun changingTrimMidPlayback_takesEffectImmediately() {
        val processor = newProcessor(LoudnessGainProcessor.LEVEL_ADAPT, 0)
        feed(processor, tone(20.0, 0.1))
        val before = processor.gainDbForTest()
        assertTrue("前置条件：应已补到 +8.7dB 附近，实际 $before", before in 7.9..9.6)

        // 播放中把微调打到 +3：目标从 -12 抬到 -9，补增益应在 1 秒内跟上（不是等下一次重算）
        processor.setTrimDb(3)
        feed(processor, tone(1.0, 0.1))
        val up = processor.gainDbForTest()
        assertTrue("微调 +3 应立即生效，$before → $up", up > before + 1.5)

        // 再打到 -3：目标降到 -18，补增益应回落
        processor.setTrimDb(-3)
        feed(processor, tone(1.0, 0.1))
        val down = processor.gainDbForTest()
        assertTrue("微调 -3 应立即生效，$up → $down", down < up - 3.0)
    }

    /**
     * 空输入不许产生任何输出（这个 bug 曾让整机「嘟嘟」）。
     * BaseAudioProcessor.replaceOutputBuffer(0) 返回的是 clear 状态的缓冲：limit = capacity、remaining != 0。
     * 不显式 limit(0)，就会把整块陈旧样本当作本轮输出还给下游（一次 4096 字节 ≈ 21ms 旧音频）。
     */
    @Test
    fun emptyInput_producesNoOutput() {
        val p = newProcessor(LoudnessGainProcessor.LEVEL_ADAPT)
        // 先喂实数据，让内部缓冲真的分配出来（否则 capacity=0，这个用例测不出问题）
        feed(p, tone(1.0, 0.2))
        p.queueInput(ByteBuffer.allocateDirect(0))
        val out = p.getOutput()
        assertEquals("空输入必须输出 0 字节，实际 ${out.remaining()}", 0, out.remaining())
    }

    /** 不变量：任何输入都必须产出等长输出（不长不短），否则音频流会被插帧/断帧。 */
    @Test
    fun outputLength_alwaysEqualsInputLength() {
        for (level in intArrayOf(LoudnessGainProcessor.LEVEL_OFF, LoudnessGainProcessor.LEVEL_ADAPT)) {
            val p = newProcessor(level)
            for (frames in intArrayOf(1, 3, 1024, 4096, 6144)) {
                val n = frames * 4
                val buf = ByteBuffer.allocateDirect(n).order(ByteOrder.nativeOrder())
                for (i in 0 until frames * 2) buf.putShort((i % 100).toShort())
                buf.flip()
                p.queueInput(buf)
                val out = p.getOutput()
                assertEquals("level=$level frames=$frames 输出字节数应等于输入", n, out.remaining())
            }
        }
    }

    /** 稳态对白音 + 周期性瞬态（每 periodFrames 一记 onFrames 长的爆点），用来检验增益是否「抽吸」 */
    private fun toneWithBursts(
        seconds: Double,
        toneAmp: Double,
        burstAmp: Double,
        onFrames: Int,
        periodFrames: Int
    ): ShortArray {
        val frames = (seconds * 44100).toInt()
        val out = ShortArray(frames * 2)
        for (i in 0 until frames) {
            val base = toneAmp * Math.sin(2.0 * Math.PI * 1000.0 * i / 44100.0)
            val phase = i % periodFrames
            val burst = if (phase < onFrames)
                burstAmp * Math.sin(2.0 * Math.PI * 1000.0 * phase / 44100.0) else 0.0
            val v = ((base + burst).coerceIn(-0.99, 0.99) * 32767.0).toInt().toShort()
            out[i * 2] = v
            out[i * 2 + 1] = v
        }
        return out
    }

    /** 按 100ms 一片喂，返回每片之后的增益读数（dB），用来观察增益爬升/回落的轨迹 */
    private fun feedSteppedGains(
        processor: LoudnessGainProcessor,
        data: ShortArray,
        stepFrames: Int = 4410
    ): List<Double> {
        val gains = ArrayList<Double>()
        var pos = 0
        val frames = data.size / 2
        while (pos < frames) {
            val n = minOf(stepFrames, frames - pos)
            val buf = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder())
            buf.asShortBuffer().put(data, pos * 2, n * 2)
            buf.limit(n * 4)
            buf.rewind()
            processor.queueInput(buf)
            val out = processor.getOutput()
            while (out.hasRemaining()) out.getShort()
            gains.add(processor.gainDbForTest())
            pos += n
        }
        return gains
    }

    /**
     * 防「呼哧」：连串爆点片源下，增益不许一步跳过头，稳态也不许来回摆动。
     * 对应参数：下降 3dB/s（0.3dB/100ms）、上升 1.5dB/s（0.15dB/100ms）、峰值保持 2dB/s。
     */
    @Test
    fun gain_neverStepsFasterThanDesign_andDoesNotBreathe() {
        val p = newProcessor(LoudnessGainProcessor.LEVEL_ADAPT)
        // 稳定的 -18dBFS 对白音，每 1 秒插一记 -0.5dBFS 的爆点，共 40 秒：模拟连着爆的打斗段
        val gains = feedSteppedGains(p, toneWithBursts(40.0, 0.12, 0.95, 220, 44100))
        // 跳过前 15 秒落位期（前 100 个 100ms 块允许 6dB/s 下降、3dB/s 上升，48k 下约 11 秒）
        val tail = gains.subList(150, gains.size)
        var maxJump = 0.0
        for (i in 1 until tail.size) {
            val d = Math.abs(tail[i] - tail[i - 1])
            if (d > maxJump) maxJump = d
        }
        assertTrue("稳态增益单步不得超过 0.31dB，实际 $maxJump", maxJump <= 0.31)
        var lo = Double.MAX_VALUE
        var hi = -Double.MAX_VALUE
        for (g in tail) {
            if (g < lo) lo = g
            if (g > hi) hi = g
        }
        val amp = hi - lo
        assertTrue("稳态增益摆动不得超过 2.5dB，实际 $amp（lo=$lo hi=$hi）", amp <= 2.5)
    }
}

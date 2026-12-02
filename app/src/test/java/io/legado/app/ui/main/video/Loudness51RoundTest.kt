package io.legado.app.ui.main.video

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 5.1 圆盘（6 声道）链路的数值验证。
 *
 * 为什么不用真实 ChannelMixingAudioProcessor：它内部用 android.util.SparseArray 存矩阵，
 * 纯 JVM 单测里是未实现的桩（Method put not mocked），跑不起来。但混音本身就是
 * 「每个输出声道 = Σ 输入声道样本 × 系数」这一步纯算术，系数取自 App 真正登记进
 * ChannelMixingAudioProcessor 的 buildDownmixMatrix(6, 1f)——同一个函数，所以这里按同一套系数算，
 * 等价于降混处理器的输出。
 *
 * 验四件事：
 * 1. 5.1 → 2.0 的系数每个声道都有去处、左右能量对称（0.1 秒听感差在这一步就定死了）；
 * 2. 降混输出不越满刻度（不削顶）；
 * 3. 降混后的 2.0 再进真实 LoudnessGainProcessor：输出字节数必须等于输入（不插帧/不丢帧）；
 * 4. 增益恒定前提下降混前后波形相关系数接近 1（没有被灌旧数据/被弄坏）。
 */
class Loudness51RoundTest {

    private val sr = 48000
    private val inCh = 6
    private val frames = sr * 2

    private fun matrix62(): ChannelMixingMatrix = buildDownmixMatrix(inCh, 1f)

    /** 每声道一个不同频率：能看出「哪个声道进了左、哪个进了右」。 */
    private fun make51(): ShortArray {
        val out = ShortArray(frames * inCh)
        val freqs = doubleArrayOf(440.0, 660.0, 880.0, 110.0, 550.0, 770.0) // FL FR FC LFE BL BR
        for (i in 0 until frames) {
            for (c in 0 until inCh) {
                val v = sin(2 * PI * freqs[c] * i / sr) * 0.3 * 32767
                out[i * inCh + c] = v.roundToInt().coerceIn(-32768, 32767).toShort()
            }
        }
        return out
    }

    @Test
    fun fiveOne_coefficientsDownmixThenLoudnessKeepsEveryByte() {
        val m = matrix62()
        val coefDesc = (0 until inCh).joinToString(" ") { c ->
            "in$c=(L%.3f,R%.3f)".format(m.getMixingCoefficient(c, 0), m.getMixingCoefficient(c, 1))
        }
        println("DIAG51 coef $coefDesc")
        // 结构性断言，不假设声道顺序（顺序是 media3 内部约定，App 只管用官方系数）：
        // 每个输入声道都要有去处（5.1 不能丢通道），且左右总能量接近（不能一边倒）
        var sumL = 0f
        var sumR = 0f
        for (c in 0 until inCh) {
            val l = m.getMixingCoefficient(c, 0)
            val r = m.getMixingCoefficient(c, 1)
            sumL += abs(l)
            sumR += abs(r)
            assertTrue("第 $c 声道完全没有进任何输出（会被丢掉）", abs(l) > 0.01f || abs(r) > 0.01f)
        }
        println("DIAG51 sumL=$sumL sumR=$sumR")
        assertTrue("左右能量不该一边倒 sumL=$sumL sumR=$sumR", abs(sumL - sumR) / maxOf(sumL, sumR) < 0.02f)

        val src = make51()
        // 降混：与 media3 混音同一算法（逐帧 Σ 输入×系数）
        val stereo = ShortArray(frames * 2)
        for (i in 0 until frames) {
            var l = 0.0
            var r = 0.0
            for (c in 0 until inCh) {
                val v = src[i * inCh + c].toDouble()
                l += v * m.getMixingCoefficient(c, 0)
                r += v * m.getMixingCoefficient(c, 1)
            }
            stereo[i * 2] = l.roundToInt().coerceIn(-32768, 32767).toShort()
            stereo[i * 2 + 1] = r.roundToInt().coerceIn(-32768, 32767).toShort()
        }
        val dmPeak = stereo.maxOf { abs(it.toInt()) }
        println("DIAG51 downmixPeak=$dmPeak")
        assertTrue("5.1 降混不该削顶 peak=$dmPeak", dmPeak < 32767)

        // 真实响度处理器：按 App 里 1024 帧一块喂
        val loud = LoudnessGainProcessor().apply { applyInitialLevel(1, 0) }
        loud.configure(AudioProcessor.AudioFormat(sr, 2, C.ENCODING_PCM_16BIT))
        val chunkFrames = 1024
        val chunks = frames / chunkFrames
        val usedFrames = chunks * chunkFrames
        val collected = ShortArray(usedFrames * 2)
        var pos = 0
        for (k in 0 until chunks) {
            val buf = ByteBuffer.allocateDirect(chunkFrames * 4).order(ByteOrder.nativeOrder())
            for (i in 0 until chunkFrames) {
                buf.putShort(stereo[(k * chunkFrames + i) * 2])
                buf.putShort(stereo[(k * chunkFrames + i) * 2 + 1])
            }
            buf.flip()
            loud.queueInput(buf)
            val out = loud.getOutput()
            assertEquals("响度输出字节数必须等于输入（块 $k）", chunkFrames * 4, out.remaining())
            while (out.hasRemaining()) collected[pos++] = out.getShort()
        }
        assertEquals("总样本数必须一致", usedFrames * 2, pos)

        val a = DoubleArray(usedFrames * 2) { stereo[it].toDouble() }
        val b = DoubleArray(usedFrames * 2) { collected[it].toDouble() }
        val ma = a.average().let { if (it.isNaN()) 0.0 else it }
        val mb = b.average().let { if (it.isNaN()) 0.0 else it }
        var num = 0.0; var d1 = 0.0; var d2 = 0.0
        for (i in a.indices) {
            val x = a[i] - ma; val y = b[i] - mb
            num += x * y; d1 += x * x; d2 += y * y
        }
        val corr = if (d1 <= 0 || d2 <= 0) 1.0 else num / sqrt(d1 * d2)
        val outPeak = b.maxOf { abs(it) }
        println("DIAG51 chunks=$chunks corr=$corr outPeak=$outPeak gain=${loud.gainDbForTest()}")
        assertTrue("响度输出与降混信号相关性过低 corr=$corr", corr > 0.98)
        assertTrue("输出峰值不得越满刻度 outPeak=$outPeak", outPeak <= 32767.0)
    }

    /**
     * 声纹全覆盖：只要降混处理器挂上链路，任何一种输入声道数缺矩阵都会让整条音轨 configure 失败。
     * 真机踩过：杜比全景声（5.1.2/7.1.4）被解码成 12 声道 → 「No mixing matrix set for input channel count=12」→ 播放直接报错。
     */
    @Test
    fun everyChannelCount_fromOneToSixteen_hasUsableMatrix() {
        for (src in 1..16) {
            val m = buildDownmixMatrix(src, 1f)
            assertEquals("矩阵输入声道数 $src", src, m.inputChannelCount)
            assertEquals("矩阵输出声道数 $src", 2, m.outputChannelCount)
            var sumL = 0f
            var sumR = 0f
            for (c in 0 until src) {
                val l = m.getMixingCoefficient(c, 0)
                val r = m.getMixingCoefficient(c, 1)
                assertTrue("$src 声道：第 $c 声道没有任何去处", abs(l) > 0.01f || abs(r) > 0.01f)
                assertTrue("$src 声道：系数越界 $c L=$l R=$r", abs(l) <= 1.01f && abs(r) <= 1.01f)
                sumL += abs(l)
                sumR += abs(r)
            }
            // 1~6 声道的系数已全部改自配标准表（不再用 media3 的 createForConstantPower，
            // 它 5 声道把中置整条丢成 0、6 声道把中置只给左、LFE 满幅只给右），
            // 因此 3 声道以上都必须左右对称；1 单声道、2 直通单独看着即可。
            if (src >= 3) {
                assertTrue("$src 声道：左右不该一边倒 L=$sumL R=$sumR", abs(sumL - sumR) / maxOf(sumL, sumR) < 0.02f)
            }
            // 总量别太夸张，否则一开屏就贴满刻度（后面还有软膝限幅兜底，但不该指望它）
            assertTrue("$src 声道：左右总增益过大 L=$sumL R=$sumR", sumL < 5.0f && sumR < 5.0f)
            println("DIAG51 src=$src sumL=$sumL sumR=$sumR")
        }
        // 2 声道必须是单位矩阵（直通），不能被压电平
        val st = buildDownmixMatrix(2, 1f)
        assertEquals(1f, st.getMixingCoefficient(0, 0), 0.001f)
        assertEquals(1f, st.getMixingCoefficient(1, 1), 0.001f)
        assertEquals(0f, st.getMixingCoefficient(0, 1), 0.001f)
        assertEquals(0f, st.getMixingCoefficient(1, 0), 0.001f)
    }
}


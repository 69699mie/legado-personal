package io.legado.app.ui.main.video

import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.UnstableApi

/**
 * 降混矩阵来源（单声道~7.1.4 全覆盖）。
 *
 * 为什么要「全覆盖」：`ChannelMixingAudioProcessor` 一旦挂进链路，每一种可能的输入声道数
 * 都必须有矩阵，否则 `onConfigure` 直接抛 `UnhandledAudioFormatException`，整条音轨播放失败。
 * 真机就踩过这个坑：杜比全景声（5.1.2/7.1.4）被杜比解码器解成 **12 声道** PCM，
 * 而链路里只登记了 1~6 和 8 声道 → 一切到「杜比全景声」音轨就 `AudioSink$ConfigurationException`。
 *
 * 系数为什么不用 media3 的 `createForConstantPower`：
 * 用 jshell 把它的系数表整张打出来核对过（`getMixingCoefficient(输入, 输出)`），有两处实打实的分配错误：
 *  - 5 声道：第 3 路（标准布局是中置）系数全 0 —— 整条 5.0 音轨的人声被直接丢掉；
 *  - 6 声道：中置只进左声道、LFE 只进右声道且是 1.0 满幅 —— 人声偏左、低频全压右声道。
 * 所以 1~6 也改成自配标准系数，不再依赖它。
 *
 * 系数取值（按 ITU-R BS.775 / AC3 惯例，输出恒为 2 声道）：
 *  - 1 声道（单声道）：0.7071 平分左右
 *  - 2 声道：单位矩阵（直通，绝不压电平，也不乘增益）
 *  - 3 声道（FL,FR,FC）：中置 0.7071 平分
 *  - 4 声道（FL,FR,BL,BR）：后置 0.7071 各归一边
 *  - 5 声道（FL,FR,FC,SL,SR）：中置 0.7071 平分，环绕 0.7071 各归一边
 *  - 6 声道（FL,FR,FC,LFE,SL,SR）：同上，LFE 0.5 平分（不许单独占满一边）
 *  - 7 声道（6.1）：5.1 基础上把后中置 0.5 平分给左右
 *  - 8 声道（7.1）：前 6 同上，BL/BR 各 0.7071 归一边
 *  - 9~16 声道（含 Atmos 7.1.4=12）：前 8 按 7.1，多出来的高度声道总额固定 0.8 按个数均分（12 声道即每个 0.2），
 *    总量压在 4.5 以内，靠响度那一段的软膝限幅兜底
 */
@UnstableApi
internal fun buildDownmixMatrix(src: Int, gain: Float = 1f): ChannelMixingMatrix {
    require(src >= 1) { "声道数必须 >= 1，实际 $src" }
    val c = FloatArray(src * 2)
    fun set(i: Int, l: Float, r: Float) {
        c[i * 2] = l * gain
        c[i * 2 + 1] = r * gain
    }
    // 2.0：单位矩阵直通。gain 不参与，否则平白把普通立体声压小
    if (src == 2) {
        set(0, 1f, 0f)
        set(1, 0f, 1f)
        return ChannelMixingMatrix(2, 2, c)
    }
    // 1.0：能量平分，避免单边出声
    if (src == 1) {
        set(0, 0.7071f, 0.7071f)
        return ChannelMixingMatrix(1, 2, c)
    }
    // 4.0（四声道）：FL,FR,BL,BR。没有中置，单独处理，避免被当成「FC + 单侧环绕」
    if (src == 4) {
        set(0, 1f, 0f)
        set(1, 0f, 1f)
        set(2, 0.7071f, 0f)
        set(3, 0f, 0.7071f)
        return ChannelMixingMatrix(4, 2, c)
    }
    // 3 声道起：前 3 路固定 FL / FR / FC
    set(0, 1f, 0f)
    set(1, 0f, 1f)
    set(2, 0.7071f, 0.7071f)
    when (src) {
        // 3.0：只有 FL,FR,FC，上面三路已经是全部
        3 -> Unit
        // 5.0：FL,FR,FC,SL,SR（没有 LFE 位）
        5 -> {
            set(3, 0.7071f, 0f)
            set(4, 0f, 0.7071f)
        }
        // 6.1：5.1 + 后中置
        7 -> {
            set(3, 0.5f, 0.5f)
            set(4, 0.7071f, 0f)
            set(5, 0f, 0.7071f)
            set(6, 0.5f, 0.5f)
        }
        // 5.1 / 7.1 / 7.1.x：FL,FR,FC,LFE,SL,SR,(BL,BR),(高度…)
        else -> {
            set(3, 0.5f, 0.5f)
            set(4, 0.7071f, 0f)
            set(5, 0f, 0.7071f)
            if (src >= 8) {
                set(6, 0.7071f, 0f)
                set(7, 0f, 0.7071f)
                // 9 声道起多出来的都是高度声道。高度部分总额固定 0.8，按个数均分：
                // 12 声道（7.1.4）恰好每个 0.2（与真机验证过的取值一致），
                // 16 声道时每个 0.1，避免声道一多系数累加就失衡、开屏就贴满刻度。
                if (src > 8) {
                    val heightWeight = 0.8f / (src - 8)
                    for (i in 8 until src) set(i, heightWeight, heightWeight)
                }
            }
        }
    }
    return ChannelMixingMatrix(src, 2, c)
}

/** 需要提前登记矩阵的输入声道数：把常见取值连同 9~16 的扩展声道一起覆盖 */
@UnstableApi
internal fun downmixSourceCounts(): List<Int> = (1..16).toList()

package io.legado.app.ui.main.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import io.legado.app.R
import kotlinx.coroutines.delay

/**
 * 冷启动时系统闪屏之后的一屏：纯白底，只做“呆毛摆一次 + 眨一次眼”。
 *
 * 素材是同一套定稿角色的分层图（身体 / 左右呆毛 / 左右眼睛），
 * 所以不依赖 animated WebP，minSdk 26 起表现一致。
 * 角度与时间轴与设计稿一致：左毛 0°→20°→-13°→7°→0°，右毛 0°→17°→-11°→6°→0°，
 * 600~800ms 之间闭眼一次。
 */
private const val CANVAS_W = 461f
private const val CANVAS_H = 569f
private const val PIVOT_L_X = 229f
private const val PIVOT_L_Y = 82f
private const val PIVOT_R_X = 243f
private const val PIVOT_R_Y = 82f
private const val EYE_BOX_L_X = 122f
private const val EYE_BOX_L_Y = 220f
private const val EYE_BOX_R_X = 267f
private const val EYE_BOX_R_Y = 219f
private const val EYE_SIZE = 65f
private const val ANIM_MS = 900f
private const val FADE_MS = 180

/** 整个进程只播一次，冷启动结束后 no-op */
object StartupSplashGate {
    private var played = false

    @Synchronized
    fun consume(): Boolean {
        if (played) return false
        played = true
        return true
    }
}

private fun keyframe(t: Float, keys: Array<FloatArray>): Float {
    if (t <= keys.first()[0]) return keys.first()[1]
    for (i in 0 until keys.size - 1) {
        val t0 = keys[i][0]
        val v0 = keys[i][1]
        val t1 = keys[i + 1][0]
        val v1 = keys[i + 1][1]
        if (t >= t0 && t <= t1) {
            var u = (t - t0) / (t1 - t0).coerceAtLeast(1f)
            u = u * u * (3f - 2f * u)
            return v0 + (v1 - v0) * u
        }
    }
    return keys.last()[1]
}

private val HAIR_L_KEYS = arrayOf(
    floatArrayOf(80f, 0f), floatArrayOf(300f, 20f), floatArrayOf(480f, -13f),
    floatArrayOf(640f, 7f), floatArrayOf(760f, 0f)
)
private val HAIR_R_KEYS = arrayOf(
    floatArrayOf(110f, 0f), floatArrayOf(330f, 17f), floatArrayOf(510f, -11f),
    floatArrayOf(670f, 6f), floatArrayOf(790f, 0f)
)
private val BLINK_KEYS = arrayOf(
    floatArrayOf(0f, 1f), floatArrayOf(600f, 1f), floatArrayOf(655f, 0.12f),
    floatArrayOf(705f, 0.12f), floatArrayOf(800f, 1f)
)

@Composable
fun StartupSplashOverlay(onFinished: () -> Unit) {
    val body = ImageBitmap.imageResource(R.drawable.splash_body)
    val hairL = ImageBitmap.imageResource(R.drawable.splash_hair_l)
    val hairR = ImageBitmap.imageResource(R.drawable.splash_hair_r)
    val eyeL = ImageBitmap.imageResource(R.drawable.splash_eye_l)
    val eyeR = ImageBitmap.imageResource(R.drawable.splash_eye_r)

    val progress = remember { Animatable(0f) }
    var done by remember { mutableStateOf(false) }
    val fade by animateFloatAsState(
        targetValue = if (done) 0f else 1f,
        animationSpec = tween(FADE_MS),
        label = "splashFade"
    )

    LaunchedEffect(Unit) {
        progress.animateTo(1f, animationSpec = tween(ANIM_MS.toInt(), easing = LinearEasing))
        done = true
        delay(FADE_MS.toLong())
        onFinished()
    }

    val t = progress.value * ANIM_MS
    val hairLDeg = keyframe(t, HAIR_L_KEYS)
    val hairRDeg = keyframe(t, HAIR_R_KEYS)
    val blink = keyframe(t, BLINK_KEYS)

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = fade }
            .background(Color.White)
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width * 0.52f
            val h = w * CANVAS_H / CANVAS_W
            val left = (size.width - w) / 2f
            val top = size.height * 0.46f - h / 2f
            val scale = w / CANVAS_W

            withTransform({ translate(left, top) }) {
                val full = IntSize(w.toInt(), h.toInt())
                drawImage(body, dstOffset = IntOffset.Zero, dstSize = full, filterQuality = FilterQuality.Medium)

                // 呆毛绕毛根旋转；PIL 的正角是逆时针，Compose 的正角是顺时针，所以取负
                withTransform({
                    rotate(-hairLDeg, Offset(PIVOT_L_X * scale, PIVOT_L_Y * scale))
                }) {
                    drawImage(hairL, dstOffset = IntOffset.Zero, dstSize = full, filterQuality = FilterQuality.Medium)
                }
                withTransform({
                    rotate(-hairRDeg, Offset(PIVOT_R_X * scale, PIVOT_R_Y * scale))
                }) {
                    drawImage(hairR, dstOffset = IntOffset.Zero, dstSize = full, filterQuality = FilterQuality.Medium)
                }

                // 眼睛：纵向压缩做眨眼，中心保持不动
                val eh = EYE_SIZE * scale * blink
                val edy = (EYE_SIZE * scale - eh) / 2f
                withTransform({ translate(EYE_BOX_L_X * scale, EYE_BOX_L_Y * scale + edy) }) {
                    drawImage(
                        eyeL, dstOffset = IntOffset.Zero,
                        dstSize = IntSize((EYE_SIZE * scale).toInt(), eh.toInt().coerceAtLeast(2)),
                        filterQuality = FilterQuality.Medium
                    )
                }
                withTransform({ translate(EYE_BOX_R_X * scale, EYE_BOX_R_Y * scale + edy) }) {
                    drawImage(
                        eyeR, dstOffset = IntOffset.Zero,
                        dstSize = IntSize((EYE_SIZE * scale).toInt(), eh.toInt().coerceAtLeast(2)),
                        filterQuality = FilterQuality.Medium
                    )
                }
            }
        }
    }
}

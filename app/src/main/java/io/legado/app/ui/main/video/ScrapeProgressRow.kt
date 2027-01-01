package io.legado.app.ui.main.video

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.ui.widget.components.text.AppText
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.text.style.TextOverflow
import kotlin.math.PI
import kotlin.math.sin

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

/** 影视库里“正在干活”的小头像：只有呆毛在绕根摆，不眨眼（一屏多个同时眨眼会闹） */
@Composable
fun ScrapingAvatar(size: Dp, modifier: Modifier = Modifier) {
    val body = ImageBitmap.imageResource(R.drawable.splash_body)
    val hairL = ImageBitmap.imageResource(R.drawable.splash_hair_l)
    val hairR = ImageBitmap.imageResource(R.drawable.splash_hair_r)
    val eyeL = ImageBitmap.imageResource(R.drawable.splash_eye_l)
    val eyeR = ImageBitmap.imageResource(R.drawable.splash_eye_r)

    val transition = rememberInfiniteTransition(label = "scrapingAvatar")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "phase"
    )
    val angle = 20f * sin(phase * 2f * PI.toFloat())
    val angleR = angle * 0.85f

    Box(modifier = modifier.size(size)) {
        Canvas(Modifier.size(size)) {
            val w = size.toPx()
            val h = w * CANVAS_H / CANVAS_W
            val top = (size.toPx() - h) / 2f
            val scale = w / CANVAS_W
            withTransform({ translate(0f, top) }) {
                val full = IntSize(w.toInt(), h.toInt())
                drawImage(body, dstOffset = IntOffset.Zero, dstSize = full, filterQuality = FilterQuality.Medium)
                withTransform({ rotate(-angle, Offset(PIVOT_L_X * scale, PIVOT_L_Y * scale)) }) {
                    drawImage(hairL, dstOffset = IntOffset.Zero, dstSize = full, filterQuality = FilterQuality.Medium)
                }
                withTransform({ rotate(-angleR, Offset(PIVOT_R_X * scale, PIVOT_R_Y * scale)) }) {
                    drawImage(hairR, dstOffset = IntOffset.Zero, dstSize = full, filterQuality = FilterQuality.Medium)
                }
                withTransform({ translate(EYE_BOX_L_X * scale, EYE_BOX_L_Y * scale) }) {
                    drawImage(
                        eyeL, dstOffset = IntOffset.Zero,
                        dstSize = IntSize((EYE_SIZE * scale).toInt(), (EYE_SIZE * scale).toInt()),
                        filterQuality = FilterQuality.Medium
                    )
                }
                withTransform({ translate(EYE_BOX_R_X * scale, EYE_BOX_R_Y * scale) }) {
                    drawImage(
                        eyeR, dstOffset = IntOffset.Zero,
                        dstSize = IntSize((EYE_SIZE * scale).toInt(), (EYE_SIZE * scale).toInt()),
                        filterQuality = FilterQuality.Medium
                    )
                }
            }
        }
    }
}

/** 扫描进度文字行：图标/进度环统一收到右上角按钮，这里只保留文字 */
@Composable
fun ScrapeProgressRow(
    text: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppText(
            text = text,
            color = Color(0xFF555555),
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

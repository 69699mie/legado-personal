package io.legado.app.ui.main.video

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.legado.app.R
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin

/**
 * 糯团小熊播放器动效。
 *
 * 素材脚底几乎贴齐画布底边；锚点放在约 92% 高度，让脚底落在进度线中心略下方，
 * 同时仍留在进度条触摸区域内并保留少量空隙。
 */
object BearMotion {
    val ProgressHeight: Dp = 24.dp

    // 与 drawable-nodpi 中实际像素比例保持一致，避免 Compose 按宽度自适应时产生定位抖动。
    val WalkWidth: Dp = 16.3.dp
    val IdleWidth: Dp = 19.4.dp

    /** 进度线中心在小熊高度中的纵向比例；0.92 对应脚底略低于轨道中心。 */
    const val ProgressAnchorFraction: Float = 0.92f
}

private data class WalkMotion(
    val frame: Int,
    val translationYDp: Float,
    val rotationZ: Float,
)

/**
 * 两帧走路素材本身只有腿部姿态变化；叠加很轻的重心起伏和摆动，
 * 避免看起来像两张静态图在硬切。位移以脚底为变换原点，避免整只熊漂移。
 */
@Composable
private fun rememberWalkMotion(): WalkMotion {
    val transition = rememberInfiniteTransition(label = "bearWalk")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 560, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "walkPhase"
    )
    val stepLocal = phase * 2f - floor(phase * 2f)
    val bob = -sin(stepLocal * PI).toFloat() * 0.65f
    val tilt = sin(stepLocal * PI * 2.0).toFloat() * 1.15f
    val frame = if ((phase * 2f).toInt() % 2 == 0) {
        R.drawable.bear_walk_1
    } else {
        R.drawable.bear_walk_2
    }
    return WalkMotion(frame = frame, translationYDp = bob, rotationZ = tilt)
}

/** 侧面朝右、原地踏步的小熊。 */
@Composable
fun BearWalkImage(
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val motion = rememberWalkMotion()
    Image(
        painter = painterResource(motion.frame),
        contentDescription = contentDescription,
        modifier = modifier.graphicsLayer {
            translationY = motion.translationYDp * density
            rotationZ = motion.rotationZ
            transformOrigin = TransformOrigin(0.5f, 1f)
        },
        contentScale = ContentScale.Fit
    )
}

/** 暂停/刮削等待时使用桌面图标同款蹲坐小熊，做轻微呼吸，不额外创造站姿。 */
@Composable
fun BearBreathingImage(
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val transition = rememberInfiniteTransition(label = "bearBreathe")
    val scale by transition.animateFloat(
        initialValue = 0.965f,
        targetValue = 1.025f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1150, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breatheScale"
    )
    val alpha by transition.animateFloat(
        initialValue = 0.86f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1150, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breatheAlpha"
    )
    Image(
        painter = painterResource(R.drawable.bear_idle),
        contentDescription = contentDescription,
        modifier = modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
            this.alpha = alpha
            transformOrigin = TransformOrigin(0.5f, 0.88f)
        },
        contentScale = ContentScale.Fit
    )
}

/** 暂停时使用桌面图标同款蹲坐正面小熊，避免另画一个站姿导致比例/气质不一致。 */
@Composable
fun BearIdleImage(
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    Image(
        painter = painterResource(R.drawable.bear_idle),
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = ContentScale.Fit
    )
}

/** 横屏进度条滑块：播放踏步，暂停蹲坐。尺寸由调用方按进度线锚点定位。 */
@Composable
fun BearProgressThumb(
    walking: Boolean,
    modifier: Modifier = Modifier,
) {
    if (walking) {
        BearWalkImage(modifier = modifier)
    } else {
        BearIdleImage(modifier = modifier)
    }
}

/** 影视库右上角刮削状态：等待时安静呼吸；完成后在圆环内显示居中对勾。 */
@Composable
fun BearScrapeStatus(
    scraping: Boolean,
    done: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        when {
            done -> Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = Color(0xFF1A1A1A),
                modifier = Modifier.size(18.dp)
            )

            scraping -> BearBreathingImage(
                modifier = Modifier.fillMaxSize().padding(horizontal = 2.5.dp, vertical = 2.dp)
            )
        }
    }
}

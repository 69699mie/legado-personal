package io.legado.app.ui.main.video

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 主 Activity 级共享的影视播放 ViewModel。
 *
 * 缓存管理是独立导航页，而全局播放器挂在 MainScreen；两边必须操作同一份播放状态，
 * 才能在关闭缓存页之前先绑定本地文件并切到影视 Tab。
 */
val LocalVideoPlayerViewModel = staticCompositionLocalOf<VideoScraperViewModel> {
    error("VideoScraperViewModel has not been provided")
}

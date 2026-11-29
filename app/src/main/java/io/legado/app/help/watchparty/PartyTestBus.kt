package io.legado.app.help.watchparty

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 播放页与验证包之间的信号线：只有 appHooktest 变体里的 [PartyTestCommands] 会往里写，
 * 播放页/影视库页读它的代码全在 `if (BuildConfig.TEST_HOOKS)` 里。
 *
 * 正式包 appRelease 里 TEST_HOOKS 是常量 false，R8 会把这些分支连同本文件一起删掉，
 * 所以正式 APK 里既没有广播入口，也没有这个类。
 */
object PartyTestBus {
    /** 改本地倍速，等价于点倍速按钮 */
    val speed = MutableStateFlow<Float?>(null)

    /** seek 到指定毫秒，快速把播放位置推到片尾附近 */
    val seek = MutableStateFlow<Long?>(null)

    /** 等价于点一次「下一集」 */
    val next = MutableStateFlow(false)

    /** 影视库页面注册进来的 ViewModel，供验证包直接触发刷新/查询 */
    @Volatile
    var scraper: io.legado.app.ui.main.video.VideoScraperViewModel? = null
}

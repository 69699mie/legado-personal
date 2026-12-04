package io.legado.app.help.watchparty

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import io.legado.app.BuildConfig
import java.io.File

/**
 * 仅供测试：用 adb 驱动「一起看」的建/加/批/退、以及改倍速，
 * 不再靠点屏幕、也不用往输入框打字（中文输入法会把密码里的字母吃掉）。
 *
 * 只存在于 appHooktest 变体（./gradlew :app:assembleAppHooktest）：
 * 正式包 appRelease 不编译这个源集，也没有清单条目，包里连类名都搜不到。
 *
 * 两种入口：
 * 1) Service（推荐，Service 无界面，不会把播放页顶到后台；MIUI 又会卡广播队列）：
 *      adb shell am startservice -n com.mie.reading/io.legado.app.help.watchparty.PartyTestService \
 *          --es cmd create
 *    结果写到 /sdcard/Android/data/com.mie.reading/files/party_test.txt，adb 直接 cat：
 *      adb shell cat /sdcard/Android/data/com.mie.reading/files/party_test.txt
 * 2) 广播（部分设备可用，需显式组件 + FLAG_INCLUDE_STOPPED_PACKAGES）：
 *      adb shell am broadcast -a com.mie.reading.PARTY_TEST -f 0x01000020 \
 *          -n com.mie.reading/.help.watchparty.PartyTestReceiver --es cmd create
 */
object PartyTestCommands {

    fun log(msg: String) = Log.d("PartyTest", msg)

    /** 执行一条命令，返回一行结果文本 */
    fun run(intent: Intent): String {
        val cmd = intent.getStringExtra("cmd").orEmpty()
        log("收到 cmd=$cmd")
        val out = runCatching {
            when (cmd) {
                "create" -> {
                    val r = WatchPartySession.createRoom()
                    "create invite=${r.getOrNull()} err=${r.exceptionOrNull()?.message}"
                }

                "join" -> {
                    val invite = intent.getStringExtra("invite").orEmpty()
                    val r = WatchPartySession.joinRoom(invite)
                    "join=$invite ok=${r.isSuccess} my=${r.getOrNull()} err=${r.exceptionOrNull()?.message}"
                }

                "approve" -> {
                    val uid = intent.getStringExtra("userId")
                        ?: WatchPartySession.state.value.pending.firstOrNull()?.userId
                    if (uid == null) "approve=none" else {
                        WatchPartySession.approve(uid)
                        "approve=$uid"
                    }
                }

                // 房主拒绝加入：默认拒掉 pending 里的第一个，验证客机「被拒 + 可重新申请」
                "reject" -> {
                    val uid = intent.getStringExtra("userId")
                        ?: WatchPartySession.state.value.pending.firstOrNull()?.userId
                    if (uid == null) "reject=none" else {
                        WatchPartySession.reject(uid)
                        "reject=$uid"
                    }
                }

                "leave" -> {
                    WatchPartySession.leaveAndForget()
                    "leave=ok"
                }

                // 客机被拒后点「重新申请」：等价于 UI 里的 retryJoin
                "retry" -> "retry=${WatchPartySession.retryJoin()}"

                "speed" -> {
                    val v = intent.getStringExtra("value")?.toFloatOrNull()
                    if (v == null) "speed=bad" else {
                        PartyTestBus.speed.value = v
                        "speed=$v"
                    }
                }

                // 自动跳集回归用：直接 seek 到指定毫秒（一般传片尾前 5~10 秒）
                "seek" -> {
                    val ms = intent.getStringExtra("ms")?.toLongOrNull()
                    if (ms == null) "seek=bad" else {
                        PartyTestBus.seek.value = ms
                        "seek=$ms"
                    }
                }

                // 自动跳集回归用：等价于点一次「下一集」
                "next" -> {
                    PartyTestBus.next.value = true
                    "next=true"
                }

                // 进度 / 最近观看 / 片头片尾 原样 dump，核对有没有「把旧集位置写进新集」
                "progress" -> {
                    val repo = org.koin.core.context.GlobalContext.get()
                        .get<io.legado.app.data.repository.VideoSettingsRepository>()
                    "progress=" + repo.videoProgressData
                }

                "recent" -> {
                    val repo = org.koin.core.context.GlobalContext.get()
                        .get<io.legado.app.data.repository.VideoSettingsRepository>()
                    "recent=" + repo.recentWatchedVideos
                }

                "introDumpAll" -> {
                    val repo = org.koin.core.context.GlobalContext.get()
                        .get<io.legado.app.data.repository.VideoSettingsRepository>()
                    "introOutro=" + repo.introOutroData + "\nepisode=" + repo.introOutroEpisodeData
                }

                // 影视库回归：等价于点右上角刷新
                "librefresh" -> {
                    val vm = PartyTestBus.scraper ?: return@runCatching "librefresh vm=null"
                    vm.loadLibraryVideos()
                    "librefresh start"
                }

                // 排障用：切换分片下载的请求形态
                //   h1fast = HTTP/1.1 + 每片新连接 + 读超时 8s + 断点续传（350 默认）
                //   h1pool = HTTP/1.1 + 连接池 + 读超时 8s + 断点续传（候选发包形态）
                //   h1old  = HTTP/1.1 + 连接池 + 读超时 60s + 不续传（旧行为，对照用）
                //   h2     = HTTP/2 + 每片新连接 + 读超时 8s + 断点续传
                "netproto" -> {
                    val mode = intent.getStringExtra("mode").orEmpty().ifEmpty { "h1fast" }
                    val mgr = io.legado.app.ui.main.video.proxy.VideoDownloadManager
                    when (mode) {
                        "h2" -> { mgr.forceHttp1 = false; mgr.noPool = true; mgr.readTimeoutSec = 8; mgr.legacyNoResume = false }
                        "h1pool" -> { mgr.forceHttp1 = true; mgr.noPool = false; mgr.readTimeoutSec = 8; mgr.legacyNoResume = false }
                        "h1old" -> { mgr.forceHttp1 = true; mgr.noPool = false; mgr.readTimeoutSec = 60; mgr.legacyNoResume = true }
                        "h2old" -> { mgr.forceHttp1 = false; mgr.noPool = false; mgr.readTimeoutSec = 60; mgr.legacyNoResume = true }
                        else -> { mgr.forceHttp1 = true; mgr.noPool = true; mgr.readTimeoutSec = 8; mgr.legacyNoResume = false }
                    }
                    "netproto=$mode h1=${mgr.forceHttp1} noPool=${mgr.noPool} read=${mgr.readTimeoutSec}s legacy=${mgr.legacyNoResume}"
                }

                // 测试钩子：把下载侧整体限到指定带宽（KB/s，0=关闭），模拟弱网。
                // 共享令牌桶，所有分片一起受同一额度约束；只影响下载，不影响本地代理读取。
                "netlimit" -> {
                    val kbps = intent.getIntExtra("kbps", 0)
                    val mgr = io.legado.app.ui.main.video.proxy.VideoDownloadManager
                    mgr.rateLimitKBps = kbps
                    "netlimit=${mgr.rateLimitKBps}KBps (${"%.2f".format(mgr.rateLimitKBps / 1024.0)}MB/s)"
                }

                // 「确认保存」等价入口：不点屏幕，直接调设置页按钮背后同一个方法 saveSettings。
                //   不带参数          = 原样保存（预期只落库，不发网盘请求、不重扫）
                //   --es cookie 新值  = 模拟真换了 Cookie（预期 fetchQuarkFiles + 整库重扫）
                //   --es tmdbKey 新值 = 只改 Key（预期同样不请求、不重扫）
                "savesettings" -> {
                    val vm = PartyTestBus.scraper ?: return@runCatching "savesettings vm=null"
                    val repo = org.koin.core.context.GlobalContext.get()
                        .get<io.legado.app.data.repository.VideoSettingsRepository>()
                    val cookie = intent.getStringExtra("cookie") ?: repo.quarkCookie
                    val key = intent.getStringExtra("tmdbKey") ?: repo.tmdbApiKey
                    val url = intent.getStringExtra("tmdbUrl") ?: repo.tmdbBaseUrl
                    vm.saveSettings(cookie, key, url)
                    "savesettings cookie=${cookie.length}B key=${key.length}B url=$url"
                }

                // 影视库回归：按剧名找剧，列出集 fid（play 命令要用）
                "find" -> {
                    val q = intent.getStringExtra("q").orEmpty()
                    val vm = PartyTestBus.scraper ?: return@runCatching "find vm=null"
                    val hit = vm.uiState.value.seriesList.filter { it.title.contains(q) }.take(3)
                    if (hit.isEmpty()) "find=$q none"
                    else hit.joinToString("\n") { s ->
                        val eps = s.videos.take(6).joinToString(",") { v ->
                            v.name.substringBeforeLast('.') + ":" + v.fid.take(8)
                        }
                        "series=${s.title} id=${s.id.take(10)} count=${s.videos.size} eps=$eps"
                    }
                }

                // 影视库回归：查当前列表规模、本轮隐藏/提示
                "libdump" -> {
                    val vm = PartyTestBus.scraper ?: return@runCatching "libdump vm=null"
                    val st = vm.uiState.value
                    "libdump series=${st.seriesList.size} loading=${st.isLoading} scraping=${st.isScraping} " +
                        "hidden=${st.hiddenSeriesTitles} msg=${st.syncMessage}"
                }

                "info" -> info()

                // 指定 fid 直接进入播放页：pendingPlayFid 是现有机制，库扫描完成后会自动开播
                // at=0 时先把这一集的续播进度清掉，保证从头起播（排障/回归专用）
                "play" -> {
                    val repo = org.koin.core.context.GlobalContext.get()
                        .get<io.legado.app.data.repository.VideoSettingsRepository>()
                    val fid = intent.getStringExtra("fid").orEmpty()
                    if (fid.isBlank()) "play fid=missing" else {
                        val at = intent.getStringExtra("at").orEmpty()
                        if (at == "0") {
                            runCatching {
                                val json = org.json.JSONObject(repo.videoProgressData)
                                json.remove(fid)
                                repo.videoProgressData = json.toString()
                            }
                        }
                        repo.pendingPlayFid = fid
                        "play fid=$fid at=${if (at == "0") "0" else "keep"} pending=${repo.pendingPlayFid}"
                    }
                }

                // 长按清空语义回归：一次清掉当前剧当前季所有集的片头或片尾，另一项保留
                "introSeasonClear" -> {
                    val vm = PartyTestBus.scraper ?: return@runCatching "introSeasonClear vm=null"
                    val title = intent.getStringExtra("title").orEmpty()
                    val season = intent.getStringExtra("season")?.toIntOrNull() ?: 1
                    val clearIntro = intent.getStringExtra("which") != "outro"
                    val n = vm.clearSeasonIntroOutro(title, season, clearIntro)
                    "introSeasonClear title=$title season=$season which=${if (clearIntro) "intro" else "outro"} cleared=$n"
                }

                // 片头片尾存储的探针（季级）：dump / set / clear
                "intro" -> {
                    val repo = org.koin.core.context.GlobalContext.get()
                        .get<io.legado.app.data.repository.VideoSettingsRepository>()
                    val title = intent.getStringExtra("title").orEmpty()
                    val season = intent.getStringExtra("season")?.toIntOrNull() ?: 1
                    if (title.isBlank()) "intro title=missing" else when (val op = intent.getStringExtra("op")) {
                        null, "dump" -> {
                            val v = io.legado.app.help.video.introoutro.EpisodeIntroOutroStore.read(repo, title, season)
                            if (v == null) "intro title=$title S$season none"
                            else "intro title=$title S$season introEnd=${v.introEndMs} outroStart=${v.outroStartMs}"
                        }
                        "set" -> {
                            val introMs = intent.getStringExtra("introMs")?.toLongOrNull() ?: 0L
                            val outroMs = intent.getStringExtra("outroMs")?.toLongOrNull() ?: 0L
                            io.legado.app.help.video.introoutro.EpisodeIntroOutroStore.write(
                                repo, title, season, introMs, outroMs
                            )
                            "intro set title=$title S$season introEnd=$introMs outroStart=$outroMs"
                        }
                        "clear" -> {
                            io.legado.app.help.video.introoutro.EpisodeIntroOutroStore.write(repo, title, season, 0L, 0L)
                            "intro clear title=$title S$season"
                        }
                        else -> "intro bad op=$op"
                    }
                }

                else -> "unknown cmd=$cmd"
            }
        }.getOrElse { "error=${it.javaClass.simpleName}:${it.message}" }
        log("result=$out")
        return out
    }

    /** 当前房间状态一行摘要 */
    fun info(): String {
        val s = WatchPartySession.state.value
        return "active=${s.active} host=${s.isHost} conn=${s.connected} appr=${s.approved} " +
            "code=${s.code} hostLeft=${s.hostLeft} err=${s.error} reconn=${s.reconnectAttempt} rejected=${s.rejected} " +
            "members=${s.members.map { "${it.userName}:${it.userId.take(8)}" }} " +
            "pending=${s.pending.map { "${it.userName}:${it.userId.take(8)}" }} " +
            "speed=${s.remoteSync?.speed} pos=${s.remoteSync?.positionMs} " +
            "show=${s.show?.fid}:${s.show?.episode}"
    }

    /** 把结果写到外部私有目录，免 root 也能 adb cat */
    fun writeResult(context: Context, text: String) {
        runCatching {
            File(context.getExternalFilesDir(null), "party_test.txt").writeText(text)
        }.onFailure { log("写结果失败: ${it.message}") }
    }
}

class PartyTestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!BuildConfig.TEST_HOOKS) {
            PartyTestCommands.log("TEST_HOOKS 未开启，忽略")
            return
        }
        val out = PartyTestCommands.run(intent)
        PartyTestCommands.writeResult(context, out)
        runCatching { setResultData(out) }
    }
}

class PartyTestService : android.app.Service() {
    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!BuildConfig.TEST_HOOKS) {
            PartyTestCommands.log("TEST_HOOKS 未开启，忽略")
            stopSelf()
            return START_NOT_STICKY
        }
        intent?.let {
            val out = PartyTestCommands.run(it)
            PartyTestCommands.writeResult(this, out)
        }
        stopSelf()
        return START_NOT_STICKY
    }
}

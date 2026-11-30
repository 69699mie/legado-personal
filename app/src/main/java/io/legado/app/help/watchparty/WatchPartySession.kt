package io.legado.app.help.watchparty

import android.content.Context
import io.legado.app.service.WatchPartyService
import io.legado.app.utils.LogUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import splitties.init.appCtx
import java.util.UUID

/**
 * 一起看的会话管理。
 *
 * 角色约定（不做抢麦）：房主广播状态，其他人跟随。
 * 加入流程：
 *   客机连接 → 发 knock（敲门）→ 房主收到「XX 请求加入」→ 房主同意/admit 或拒绝/reject
 * 广播载荷用「房间码 + 密码」派生的 AES 密钥加密，光有房间码看不到内容。
 */
object WatchPartySession {

    private const val TAG = "WatchPartySession"
    private const val PREF = "watch_party"
    /** 邀请码有效期：5 分钟（之前 2 分钟，房主截图发码经常来不及） */
    const val INVITE_WINDOW_MS = 300_000L
    /** 后台心跳步长（房主 10 秒一次同步，加入端 3 步报一次在线） */
    private const val HEARTBEAT_STEP_MS = 10_000L

    private val _state = MutableStateFlow(WatchPartyState())
    val state = _state.asStateFlow()

    private var channel: WatchPartyChannel? = null
    private var lastBroadcastAt = 0L
    /** 本房间内已被房主同意过的设备，退出再进免确认、不受 2 分钟限制 */
    private val approvedIds = mutableSetOf<String>()
    /** 刚被房主拒绝的设备：忽略它之前排队、晚到的补敲门；等它真正点「重新申请」或重新拿邀请码加入才解除 */
    private val rejectedKnocks: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    // ---- 短时直链（本地缺这一集时的兜底）防泄露参数 ----
    /** 同一集 60 秒内只允许请求一次，避免有人反复刷着要链接 */
    private const val LINK_REQ_COOLDOWN_MS = 60_000L
    /** 每个房间最多给 3 条直链，防止被当成「多集批量抓链」的工具 */
    private const val LINK_MAX_PER_ROOM = 3
    /** 直链有效期：2 分钟（夸克直链本身也是短时的，过期就别用了） */
    private const val LINK_TTL_MS = 120_000L

    /** fid -> 上次请求时间，做冷却 */
    private val linkReqAt = mutableMapOf<String, Long>()
    /** 房主已经给出过几条直链 */
    private var linkSentCount = 0
    /** 本机正在等哪一集（fid）的直链，收到 link 时用它校验「是不是我请求的那一集」 */
    @Volatile
    private var pendingLinkFid: String? = null

    /** 心跳跑在自己的后台线程上：熄屏后 Compose 的帧调度会停，不能把心跳挂在 UI 上 */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var heartbeatJob: Job? = null

    /** 最近一次本机播放状态快照，熄屏期间靠它继续上报 */
    @Volatile
    private var localSnapshot: PartySyncState? = null

    @Volatile
    private var snapshotAt = 0L

    /** 房主最近一次广播的「当前节目」；有新成员进房时按它补发一次，新来的人不用等 10 秒心跳 */
    @Volatile
    private var lastShow: PartyShowState? = null
    /** 房主端：各加入端回报「已就位」的时间戳（userId -> ackAt） */
    private val readyAcks = mutableMapOf<String, Long>()

    /** 成员退出提示：先等 1.5 秒（瞬时断流的人多半会马上回来），同一个人 5 秒内只提示一次 */
    private const val LEFT_NOTICE_GRACE_MS = 1_500L
    private const val LEFT_NOTICE_DEDUPE_MS = 5_000L
    private val leftNoticeJobs = java.util.concurrent.ConcurrentHashMap<String, Job>()
    private val lastLeftNoticeAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun pref() = appCtx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun myId(): String {
        val cached = pref().getString("user_id", null)
        if (!cached.isNullOrBlank()) return cached
        val id = UUID.randomUUID().toString()
        pref().edit().putString("user_id", id).apply()
        return id
    }

    /** 生成房间码：6 位，去掉容易看错的 O/0/I/1 */
    fun newRoomCode(): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return (1..6).map { chars.random() }.joinToString("")
    }

    /** 生成 8 位密码：大小写字母 + 数字，去掉容易看错的 0/O/o/1/l/I */
    fun newPassword(): String {
        val chars = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return (1..8).map { chars.random() }.joinToString("")
    }

    /** 邀请码 = 房间码-密码，例如 XN3GZ9-K7m3Qp2a */
    fun inviteOf(code: String, password: String): String = "$code-$password"

    /** 解析邀请码：容忍空格、连字符、中文前缀；6 位码 + 8 位密码（也兼容旧的 6+4） */
    fun parseInvite(raw: String): Pair<String, String>? {
        val cleaned = raw.replace(Regex("[^A-Za-z0-9]"), "")
        return when {
            cleaned.length >= 14 -> cleaned.take(6).uppercase() to cleaned.substring(6, 14)
            cleaned.length == 10 -> cleaned.take(6).uppercase() to cleaned.substring(6)
            else -> null
        }
    }

    /** 建房：每次都生成全新的邀请码（不复用旧码，旧码的人进不来）。
     *  房间没关的时候（只是退出播放页又点开另一部）连接和房间都不变，加入端照样收得到节目。 */
    fun createRoom(): Result<String> {
        val p = pref()
        val code = newRoomCode()
        val password = newPassword()
        start(code, password, host = true)
        p.edit().putString("last_invite", inviteOf(code, password))
            .putString("last_role", "host").apply()
        return Result.success(inviteOf(code, password))
    }

    /** 加入：粘贴整串邀请码即可 */
    fun joinRoom(invite: String): Result<String> {
        val parsed = parseInvite(invite)
            ?: return Result.failure(IllegalArgumentException("邀请码不对，格式是 6 位房间码-8 位密码"))
        val (code, password) = parsed
        if (password.isBlank()) {
            return Result.failure(IllegalArgumentException("邀请码里缺少密码"))
        }
        start(code, password, host = false)
        pref().edit().putString("last_invite", inviteOf(code, password))
            .putString("last_role", "guest").apply()
        return Result.success(inviteOf(code, password))
    }

    /** 被拒后重新申请：清掉拒绝标记，重新敲一次门；房间码和密码保持不变 */
    fun retryJoin(): Boolean {
        val cur = _state.value
        if (!cur.active || cur.isHost) return false
        _state.update { it.copy(rejected = false, error = null, connecting = true) }
        channel?.sendKnock(retry = true)
        return true
    }

    /** 加入端：应用启动/回到前台时静默回到上次的房间（房主复用同一邀请码时，节目事件能直接送达）。
     *  用户主动「退出房间」会清掉记录，不会自动回来。 */
    fun tryAutoRejoin(): Boolean {
        if (_state.value.active) return false
        val p = pref()
        if (p.getString("last_role", null) != "guest") return false
        val last = p.getString("last_invite", null) ?: return false
        return joinRoom(last).isSuccess
    }

    private fun start(code: String, password: String, host: Boolean) {
        leave()
        approvedIds.clear()
        // 直链相关状态按房间重置，别把上个房间的冷却/计数带过来
        linkReqAt.clear()
        linkSentCount = 0
        pendingLinkFid = null
        if (host) approvedIds.addAll(loadApproved(code))
        val uid = myId()
        val name = WatchPartyConfig.nameOrDefault()
        val now = System.currentTimeMillis()
        _state.value = WatchPartyState(
            active = true,
            code = code,
            password = password,
            isHost = host,
            approved = host,
            connecting = true,
            connected = false,
            myId = uid,
            myName = name,
            inviteExpiresAt = if (host) now + INVITE_WINDOW_MS else 0L,
        )
        val ch = WatchPartyChannel(
            roomCode = code,
            password = password,
            userId = uid,
            userName = name,
            amHost = host,
            freshJoin = !host,
            callbacks = object : WatchPartyChannel.Callbacks {
                override fun onConnected() {
                    LogUtils.d(TAG, "房间已连接：$code")
                    _state.update {
                        it.copy(
                            connecting = false,
                            connected = true,
                            error = null,
                            reconnectAttempt = 0,
                            disconnectedAt = 0L,
                        )
                    }
                }

                override fun onDisconnected(reason: String?) {
                    LogUtils.d(TAG, "房间断开：$reason")
                    _state.update {
                        it.copy(
                            connecting = false,
                            connected = false,
                            error = null,
                            disconnectedAt = it.disconnectedAt.takeIf { t -> t > 0L }
                                ?: System.currentTimeMillis(),
                        )
                    }
                }

                override fun onReconnecting(attempt: Int) {
                    _state.update {
                        it.copy(
                            connecting = true,
                            connected = false,
                            reconnectAttempt = attempt,
                            disconnectedAt = it.disconnectedAt.takeIf { t -> t > 0L }
                                ?: System.currentTimeMillis(),
                        )
                    }
                }

                override fun onRemoteSync(state: PartySyncState) {
                    _state.update {
                        if (state.stage) it.copy(remoteSync = state, stageRequest = state)
                        else it.copy(remoteSync = state)
                    }
                }

                override fun onMembersChanged(members: List<PartyMember>) {
                    val before = _state.value.members.map { it.userId }.toSet()
                    _state.update { current ->
                        val me = PartyMember(
                            userId = current.myId,
                            userName = current.myName,
                            lastSeen = System.currentTimeMillis(),
                            isHost = current.isHost,
                        )
                        // 被同意的人真正开始报在线（hello/beat）后才把申请条目移除：
                        // 之前点完「同意」立刻删，admit 丢了房间里就只剩房主一个人还浑然不知
                        val joinedIds = members.map { it.userId }.toSet()
                        current.copy(
                            members = (listOf(me) + members).distinctBy { it.userId },
                            pending = current.pending.filterNot { it.userId in joinedIds },
                            approving = current.approving - joinedIds,
                        )
                    }
                    // 有新成员刚进房：房主补发一次「当前节目」，新来的人不用干等 10 秒心跳
                    // （否则加入端只能拿到不含剧名/集标题的 sync，标题会回退成「一起看」）
                    val cur = _state.value
                    val after = cur.members.map { it.userId }.toSet()
                    val newlyJoined = after - before - cur.myId
                    if (cur.isHost && cur.approved && newlyJoined.isNotEmpty()) {
                        lastShow?.let { s ->
                            channel?.sendShow(s.fid, s.episode, s.title, s.episodeTitle)
                        }
                    }
                }

                override fun onMemberLeft(userId: String, userName: String) {
                    if (!_state.value.isHost) return
                    if (userId == _state.value.myId) return
                    val now = System.currentTimeMillis()
                    // 网络抖动会连发 bye / 超时清人两条，同一个人 5 秒内只提示一次
                    if (now - (lastLeftNoticeAt[userId] ?: 0L) < LEFT_NOTICE_DEDUPE_MS) return
                    leftNoticeJobs.remove(userId)?.cancel()
                    leftNoticeJobs[userId] = scope.launch {
                        delay(LEFT_NOTICE_GRACE_MS)
                        val cur = _state.value
                        // 房间已经结束 / 自己不是房主 / 人又回来了 → 不提示
                        if (!cur.active || !cur.isHost) return@launch
                        if (cur.members.any { it.userId == userId }) return@launch
                        lastLeftNoticeAt[userId] = System.currentTimeMillis()
                        _state.update { s ->
                            s.copy(
                                notice = "「${userName.ifBlank { "有人" }}」已退出房间",
                                noticeSeq = s.noticeSeq + 1,
                            )
                        }
                    }
                }

                override fun onRoomEnded() {
                    endRoomForGuest()
                }

                override fun onKnock(userId: String, userName: String, retry: Boolean, fresh: Boolean) {
                    // 房主侧准入控制：老熟人直接放行；邀请码过期直接拒；否则排队等房主点同意
                    if (_state.value.isHost) {
                        if (approvedIds.contains(userId)) {
                            channel?.sendAdmit(userId)
                            return
                        }
                        // 拒绝的那一下，可能还有一条 knock 已经在网络上排队，十几秒后才到。
                        // 只有用户主动点「重新申请」（retry）才解除拦截；首次加入的 fresh 包
                        // 也可能被中继压后几十秒才送达，不能拿它当解除依据，否则横幅会回弹。
                        if (retry) rejectedKnocks.remove(userId)
                        if (!retry && rejectedKnocks.contains(userId)) return
                        if (System.currentTimeMillis() > _state.value.inviteExpiresAt) {
                            channel?.sendReject(userId, "邀请码已过期，请房主重新开启邀请")
                            return
                        }
                    }
                    _state.update { current ->
                        if (current.pending.any { it.userId == userId }) {
                            current
                        } else {
                            current.copy(
                                pending = current.pending + PartyMember(userId, userName)
                            )
                        }
                    }
                }

                override fun onAdmitted() {
                    channel?.announce()
                    _state.update {
                        it.copy(
                            approved = true,
                            rejected = false,
                            connecting = false,
                            error = null,
                            pending = emptyList(),
                            // 记住被同意的时间：之后第一个节目直接进入，不再弹 3 秒跟随倒计时
                            approvedAt = System.currentTimeMillis(),
                        )
                    }
                }

                override fun onRemoteShow(show: PartyShowState) {
                    _state.update { it.copy(show = show, hostLeft = false) }
                }

                override fun onHostLeftPlayer() {
                    // 房主退出播放页 = 房间结束：只解除房间，不动播放器，当前这一集继续播
                    endRoomForGuest()
                }

                override fun onReadyAck(userId: String) {
                    readyAcks[userId] = System.currentTimeMillis()
                }

                override fun onLinkRequest(userId: String, fid: String) {
                    // 只服务已经同意的成员；陌生人即使知道邀请码也拿不到直链
                    if (!_state.value.isHost || !approvedIds.contains(userId)) return
                    _state.update { it.copy(linkRequest = PartyLinkRequest(userId, fid)) }
                }

                override fun onLinkReceived(toId: String, fid: String, url: String, expiresAt: Long, size: Long) {
                    val cur = _state.value
                    if (cur.isHost) return
                    // 只认「我请求过的那一集」，防止同房间别人拿到的链接被复用/串号
                    if (pendingLinkFid == null || pendingLinkFid != fid) return
                    if (expiresAt > 0 && System.currentTimeMillis() > expiresAt) return
                    _state.update { it.copy(incomingLink = PartyLink(toId, fid, url, expiresAt, size)) }
                }

                override fun onRejected(reason: String?) {
                    // 不要 leave：leave 会把房间码/密码清掉，界面连“重新申请”都没法点。
                    // 保留房间，标记 rejected 并停掉自动敲门，等用户点“重新申请”。
                    _state.update {
                        it.copy(
                            approved = false,
                            rejected = true,
                            error = reason ?: "房主拒绝了你的加入申请",
                        )
                    }
                }

                override fun onDecryptFailed() {
                    _state.update { it.copy(error = "密码不对，无法读取房间内容") }
                }

                override fun onPublishResult(event: String, code: Int, error: String?) {
                    // 之前发布失败是静默的，真机上只能看到「房主收得到、发不出」，这里把结果摊到界面上
                    val msg = when {
                        code in 200..299 -> null
                        code < 0 -> "发不出去（$event）：${error ?: "网络异常"}"
                        else -> "中继拒收 $code（$event）"
                    }
                    _state.update { it.copy(publishError = msg) }
                }
            },
        )
        channel = ch
        ch.connect()
        // 前台服务把进程钉住，熄屏（小米会冻结缓存进程）时心跳和长流才不会被掐断
        WatchPartyService.start(appCtx)
        startHeartbeat()
    }

    /**
     * 后台心跳：房主每 10 秒补发一次 sync（与原播放页心跳一致），加入端每 30 秒报一次在线。
     * 播放位置按流逝时间外推（暂停时不外推），熄屏期间另一端看到的进度不会突然冻结在旧值。
     */
    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            var tick = 0
            while (isActive) {
                delay(HEARTBEAT_STEP_MS)
                tick++
                val ch = channel ?: continue
                val current = _state.value
                // dataSync 前台服务在 Android 15 上有 6 小时上限（实测 08:18 被系统
                // "FGS (dataSync) timed out" 掐掉，随后进程被冻结、长流断掉），
                // 这里每个心跳周期兜一次：服务没了就重新拉起。
                if (!WatchPartyService.isRunning) {
                    LogUtils.d(TAG, "保活服务不在了，重新拉起")
                    WatchPartyService.start(appCtx)
                }
                if (!current.active || !current.connected) continue
                if (!current.approved) {
                    // 被拒绝后别再每 10 秒自动敲门：等用户点“重新申请”，否则房主会一直收到骚扰
                    if (current.rejected) continue
                    // 还没被放行：每 10 秒补敲一次门。房主那边 approvedIds 是白名单，
                    // 收到会再发一次 admit，所以 admit 丢包/断流也能自愈，不会永远卡在「等待房主同意」
                    ch.sendKnock()
                    continue
                }
                if (current.isHost) {
                    publishSnapshot(ch)
                } else {
                    // 每 10 秒报一次在线（和房主同步同频）：房主「等对方就位」按 25 秒内的在线算，
                    // 30 秒报一次会让对面有一半时间被判成「不在了」而不等你
                    ch.sendBeat(localSnapshot?.fid.orEmpty())
                }
            }
        }
    }

    private fun publishSnapshot(ch: WatchPartyChannel) {
        val snap = localSnapshot ?: return
        val now = System.currentTimeMillis()
        val elapsed = now - snapshotAt
        val position = if (snap.paused) snap.positionMs
        else snap.positionMs + (elapsed * snap.speed).toLong()
        lastBroadcastAt = now
        ch.sendSync(snap.copy(positionMs = position, sentAt = now))
    }

    private fun stopHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = null
    }

    fun approve(userId: String) {
        approvedIds.add(userId)
        saveApproved(_state.value.code, approvedIds)
        channel?.sendAdmit(userId)
        // 不立刻从 pending 里删：等对方真的报在线（onMembersChanged）再删，
        // 否则 admit 丢了房主会以为成功、对方却还卡在等待
        _state.update { it.copy(approving = it.approving + userId) }
        LogUtils.d(TAG, "同意加入：$userId")
    }

    /** 房主换集 / 换片：把「当前节目」广播出去，加入端据此提前跟随 */
    fun notifyShow(fid: String, episode: String, title: String, episodeTitle: String = "") {
        if (!_state.value.isHost) return
        val ch = channel ?: return
        val show = PartyShowState(
            fid = fid,
            episode = episode,
            title = title,
            episodeTitle = episodeTitle,
            sentAt = System.currentTimeMillis(),
        )
        lastShow = show
        _state.update { it.copy(show = show, hostLeft = false) }
        ch.sendShow(fid, episode, title, episodeTitle)
    }

    /** 房主端：还要等哪些成员回报「已就位」。
     *  只算「刚还在报在线、已同意、而且看的是同一集」的成员：
     *  已经退出的人、或在房间里自己看别的片子的人，不能拖住房主。 */
    fun peersNeedReady(targetFid: String = ""): Set<String> {
        val cur = _state.value
        if (!cur.isHost) return emptySet()
        val now = System.currentTimeMillis()
        return cur.members.asSequence()
            .filter { it.userId != cur.myId && now - it.lastSeen < 25_000L }
            .filter { it.userId in approvedIds }
            // 看同一集的等；还没上报过集号的（刚进房、还没产生过同步）也等，它多半正要跟随。
            // 已经明确上报了另一集的（自己在看别的片子）不等。
            .filter { targetFid.isBlank() || it.fid == targetFid || it.fid.isBlank() }
            .map { it.userId }
            .toSet()
    }

    /** 房主端：开始一轮就位等待前先清空旧回执，避免上一轮的 ack 被误当成本轮 */
    fun clearReadyAcks() = readyAcks.clear()

    fun readyAckAt(userId: String): Long = readyAcks[userId] ?: 0L

    /** 加入端：本机缓冲就绪、进度也对上了，回报一声 */
    fun notifyReady(fid: String, positionMs: Long) {
        val cur = _state.value
        if (cur.isHost || !cur.approved || fid.isBlank()) return
        channel?.sendReady(fid, positionMs)
        // 这一轮就位请求已经处理过了，清掉，避免后面重进播放页又把旧的 stage 当新请求
        _state.update {
            if (it.stageRequest?.fid == fid) it.copy(stageRequest = null) else it
        }
    }

    /** 房主退出了播放页：加入端暂停并等待，别再按旧进度外推 */
    fun notifyHostLeftPlayer() {
        if (!_state.value.isHost) return
        _state.update { it.copy(hostLeft = true) }
        channel?.sendLeavePlayer()
    }

    fun reject(userId: String) {
        channel?.sendReject(userId, "房主拒绝了加入请求")
        approvedIds.remove(userId)
        saveApproved(_state.value.code, approvedIds)
        rejectedKnocks.add(userId)
        _state.update { current ->
            current.copy(
                pending = current.pending.filterNot { it.userId == userId },
                approving = current.approving - userId,
            )
        }
    }

    /** 加入端手动点「跟随房主当前节目」：把请求交给主页面，走同一套 3 秒倒计时 */
    fun requestFollow() {
        val show = _state.value.show ?: return
        if (_state.value.isHost || !_state.value.approved) return
        _state.update { it.copy(followRequest = show) }
    }

    fun consumeFollowRequest() {
        _state.update { it.copy(followRequest = null) }
    }

    /** 加入端：本地没有房主正在播的这一集时，向他索要一次短时直链（带冷却，不会刷屏） */
    fun requestLink(fid: String) {
        val cur = _state.value
        if (!cur.active || cur.isHost || !cur.approved || fid.isBlank()) return
        val now = System.currentTimeMillis()
        val last = linkReqAt[fid]
        if (last != null && now - last < LINK_REQ_COOLDOWN_MS) return
        linkReqAt[fid] = now
        pendingLinkFid = fid
        channel?.sendLinkRequest(fid)
    }

    /**
     * 房主：把当前集的直链点对点发给申请的成员。
     * 只发给已同意的成员、每个房间最多 3 条、有效期 120 秒，且不落盘、不打印日志。
     */
    fun respondLink(userId: String, fid: String, url: String, size: Long) {
        val cur = _state.value
        if (!cur.isHost || !cur.active) return
        if (!approvedIds.contains(userId)) return
        if (url.isBlank()) return
        if (linkSentCount >= LINK_MAX_PER_ROOM) return
        linkSentCount++
        // size 一起给：加入端播放前要校验文件大小，缺了会直接弹「无法获取视频文件大小」
        channel?.sendLink(userId, fid, url, System.currentTimeMillis() + LINK_TTL_MS, size)
        _state.update { it.copy(linkRequest = null) }
    }

    fun consumeLinkRequest() {
        _state.update { it.copy(linkRequest = null) }
    }

    fun consumeIncomingLink() {
        pendingLinkFid = null
        _state.update { it.copy(incomingLink = null) }
    }

    /** 放弃等待直链（比如 15 秒没等到、或用户取消了跟随） */
    fun abandonPendingLink() {
        pendingLinkFid = null
    }

    private fun approvedPrefKey(code: String) = "approved_$code"

    private fun loadApproved(code: String): Set<String> =
        pref().getStringSet(approvedPrefKey(code), emptySet()) ?: emptySet()

    /** 房主进程被杀重启后，老成员回来仍免审批 */
    private fun saveApproved(code: String, ids: Set<String>) {
        if (code.isBlank()) return
        runCatching {
            pref().edit().putStringSet(approvedPrefKey(code), ids.toSet()).apply()
        }
    }

    /** 房主重新开启邀请：只重置倒计时，不换码（换码会把已进房的人踢掉） */
    fun reopenInvite() {
        if (!_state.value.isHost) return
        val until = System.currentTimeMillis() + INVITE_WINDOW_MS
        _state.update {
            it.copy(inviteExpiresAt = until, publishError = null)
        }
        LogUtils.d(TAG, "重新开启邀请，截止 $until")
    }

    fun leave() {
        val cur = _state.value
        val ch = channel
        // 房主退出播放页 = 房间结束：必须先发出去再关通道。
        // MainScreen 的 onBack 里 leave() 先于播放页 dispose 执行，dispose 那边此时已经拿不到
        // channel 和 active 了，所以只靠 notifyHostLeftPlayer() 永远发不出去（加入端要干等 90 秒超时）。
        if (cur.active && cur.isHost && ch != null) {
            runCatching { ch.sendLeavePlayer() }
            runCatching { ch.sendRoomEnd() }
        }
        leftNoticeJobs.values.forEach { runCatching { it.cancel() } }
        leftNoticeJobs.clear()
        stopHeartbeat()
        WatchPartyService.stop(appCtx)
        localSnapshot = null
        channel = null
        runCatching { ch?.close() }
        _state.value = WatchPartyState()
    }

    /**
     * 加入端：房主退场 → 房间结束。
     * 只解绑房间，不碰播放器：当前这一集继续播，切集本来就依赖房主的节目广播，房间断了自然切不了。
     */
    fun endRoomForGuest() {
        val cur = _state.value
        if (cur.isHost || !cur.active) return
        leftNoticeJobs.values.forEach { runCatching { it.cancel() } }
        leftNoticeJobs.clear()
        stopHeartbeat()
        WatchPartyService.stop(appCtx)
        localSnapshot = null
        val ch = channel
        channel = null
        runCatching { ch?.close() }
        // 保留 hostLeft 供界面弹「房主已离开，房间已结束」，其余房间状态（成员/邀请码/卡片）全部清掉
        _state.value = WatchPartyState(hostLeft = true)
    }

    /** 界面显示完「谁退出了房间」后调用 */
    fun consumeNotice() {
        _state.update { it.copy(notice = null) }
    }

    /** 界面显示完「房主已离开，房间已结束」后调用 */
    fun consumeHostLeft() {
        _state.update { it.copy(hostLeft = false) }
    }

    /** 被同意后的第一个节目已经直接进入播放页，之后房主再换集照常走跟随提示 */
    fun clearApprovedAutoEnter() {
        _state.update { it.copy(approvedAt = 0L) }
    }

    /** 用户主动「退出房间」：连上次房间记录一起清掉，避免下次启动又自己回去 */
    fun leaveAndForget() {
        pref().edit().remove("last_invite").remove("last_role").apply()
        leave()
    }

    /**
     * 任意一端把自己的播放状态推上去（房主/加入端都能操作，按「最后操作生效」）。
     * 最少 2.5 秒一次：ntfy 公共中继按 IP 限流 60 次请求/5 分钟，推得太勤会被 429 丢掉。
     */
    fun pushLocalSync(
        fid: String,
        episode: String,
        positionMs: Long,
        paused: Boolean,
        speed: Float = 1.0f,
        force: Boolean = false,
        stage: Boolean = false,
    ) {
        val ch = channel ?: return
        if (!_state.value.connected || !_state.value.approved) return
        // 不管这次推不推得出去，都先把状态存下来：熄屏后后台心跳要靠它
        val snap = PartySyncState(
            userId = _state.value.myId,
            userName = _state.value.myName,
            fid = fid,
            episode = episode,
            positionMs = positionMs,
            paused = paused,
            speed = speed,
            stage = stage,
            sentAt = System.currentTimeMillis(),
        )
        localSnapshot = snap
        snapshotAt = snap.sentAt
        val now = System.currentTimeMillis()
        if (!force && now - lastBroadcastAt < 2_500L) return
        lastBroadcastAt = now
        ch.sendSync(snap)
    }
}

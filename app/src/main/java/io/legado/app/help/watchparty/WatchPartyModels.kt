package io.legado.app.help.watchparty

/** 播放状态广播体 */
data class PartySyncState(
    val userId: String = "",
    val userName: String = "",
    val fid: String = "",
    val episode: String = "",
    val positionMs: Long = 0L,
    val paused: Boolean = true,
    /** 倍速：两端都可改，按「最后操作生效」同步 */
    val speed: Float = 1.0f,
    /** 房主主动拖动/换集后正在「等所有加入端就位」：加入端此时才需要回报 ready */
    val stage: Boolean = false,
    /** 发送端本地时间戳（用于估算传输耗时，做粗略漂移校正） */
    val sentAt: Long = 0L,
)

/**
 * 房主的「当前节目」广播：换集 / 换片时比播放同步更早发出，
 * 加入端据此提前跳转（不用等房主真正开播才收到 sync）。
 */
data class PartyShowState(
    val fid: String = "",
    val episode: String = "",
    val title: String = "",
    /** 这一集的集标题（如「舍哥儿」），加入端拼「剧名 第2集 舍哥儿」用；没有就留空 */
    val episodeTitle: String = "",
    val sentAt: Long = 0L,
)

/**
 * 加入端向房主索要「房主正在播的那一集」的短时直链。
 * 只在本地按 fid / 剧名+集号都对不上时才发，不是常态广播。
 * 防泄露：按 fid 60 秒冷却、每个房间最多 3 次、房主只发给已同意的成员。
 */
data class PartyLinkRequest(
    val userId: String = "",
    val fid: String = "",
)

/**
 * 房主点对点返回的短时直链（只发给申请的 userId）。
 * 防泄露：接收方只认 to == 自己、只认自己刚请求过的 fid、且必须在 expiresAt 之前（默认 120 秒）。
 */
data class PartyLink(
    val toId: String = "",
    val fid: String = "",
    val url: String = "",
    val expiresAt: Long = 0L,
    /** 房主侧这一集的文件大小（播放前要用它做流式读取，缺失会报"无法获取视频文件大小"） */
    val size: Long = 0L,
)

/** 房间成员 */data class PartyMember(
    val userId: String,
    val userName: String,
    val lastSeen: Long = 0L,
    val isHost: Boolean = false,
    /** 这个成员当前正在看哪一集（fid）。房主「等对方就位」时只等同一集的人，
     *  否则房间里有人没跟随（在看自己别的片子）会白等一轮 */
    val fid: String = "",
)

/** 一起看会话对外的状态 */
data class WatchPartyState(
    val active: Boolean = false,
    val code: String = "",
    /** 房间密码：房主端用来展示分享，客机端仅用于解密 */
    val password: String = "",
    val isHost: Boolean = false,
    /** 房主天然为 true；客机要等房主同意后才为 true */
    val approved: Boolean = false,
    val connected: Boolean = false,
    val connecting: Boolean = false,
    val error: String? = null,
    /** 加入申请被房主拒绝：保留房间信息，允许用户重新申请，不自动再敲门 */
    val rejected: Boolean = false,
    /** 断线重连次数；>0 时“一起看”面板状态行显示“重连中…（第 N 次）”，播放页不显示任何提示 */
    val reconnectAttempt: Int = 0,
    /** 本次断线开始时间，用于超过 30 秒提示可退出重进 */
    val disconnectedAt: Long = 0L,
    val myId: String = "",
    val myName: String = "",
    val members: List<PartyMember> = emptyList(),
    /** 房主视角：等待批准的申请者 */
    val pending: List<PartyMember> = emptyList(),
    /** 邀请码有效期截止时间（毫秒），0 表示不是房主或已过期 */
    val inviteExpiresAt: Long = 0L,
    /** 最近一次发送失败的原因（中继拒收 / 网络异常），成功后自动清空 */
    val publishError: String? = null,
    val remoteSync: PartySyncState? = null,
    /** 房主最近一次广播的「当前节目」（加入端跟随用） */
    val show: PartyShowState? = null,
    /** 房主最近一次「等你就位」的请求（加入端用）。
     *  单独存一份，是因为它会被后续 10 秒心跳的普通 sync 覆盖掉，靠 remoteSync 判断会漏 */
    val stageRequest: PartySyncState? = null,
    /** 房主已离开播放页：加入端暂停播放并等待房主继续 */
    val hostLeft: Boolean = false,
    /** 房主端：刚点过「同意」、还在等对方真正进房的申请人（按钮要变成等待态，避免连点） */
    val approving: Set<String> = emptySet(),
    /** 加入端手动点「跟随房主」时放进来的一次请求，主页面消费后清空 */
    val followRequest: PartyShowState? = null,
    /** 房主端：收到某个加入端索要当前集直链（播放页消费后清空） */
    val linkRequest: PartyLinkRequest? = null,
    /** 加入端：收到房主返回的短时直链（主页面消费后清空） */
    val incomingLink: PartyLink? = null,
    /** 短提示（房主端「谁退出了房间」等）：界面消费后置空 */
    val notice: String? = null,
    /** 提示序号：同一条文案重复出现也要能再弹一次（notice 本身会被消费掉） */
    val noticeSeq: Long = 0L,
    /** 加入端被房主同意的时间（毫秒）：被同意后的第一个节目直接进入，不再弹 3 秒跟随倒计时 */
    val approvedAt: Long = 0L,
)

package io.legado.app.ui.main.video

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Rational
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.People
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlin.math.cos
import kotlin.math.sin
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.session.MediaSession
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import io.legado.app.R
import io.legado.app.data.repository.VideoSettingsRepository
import io.legado.app.help.coil.VideoImageCache
import io.legado.app.help.video.AutoAdvancePolicy
import io.legado.app.help.video.VideoCacheManager
import io.legado.app.ui.main.video.offline.OfflineEpisode
import io.legado.app.ui.main.video.offline.VideoOffline
import io.legado.app.help.video.VideoSeasonTitle
import io.legado.app.help.BackupToastGate
import io.legado.app.help.storage.Backup
import io.legado.app.help.watchparty.WatchPartyConfig
import io.legado.app.help.watchparty.WatchPartySession
import io.legado.app.ui.main.video.proxy.LocalProxyServer
import io.legado.app.ui.widget.components.alert.AppAlertDialog
import io.legado.app.ui.widget.components.text.AppText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.ArrayList
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt
import java.text.Collator

private const val MEDIA_ARTWORK_SIZE_PX = 512
private const val MEDIA_ARTWORK_JPEG_QUALITY = 90
private const val CELLULAR_PLAYBACK_HINT = "正在使用移动流量"

data class RecentWatchedItem(
    val fid: String,
    val title: String,
    val seriesTitle: String,
    val coverPath: String,
    val timestamp: Long
)

val AppBackgroundColor = Color(0xFFF7F8FA)

const val PIP_ACTION = "com.mie.reading.ACTION_PIP_CONTROL"
const val EXTRA_CONTROL = "control"
const val CONTROL_PREV = 1
const val CONTROL_PLAY_PAUSE = 2
const val CONTROL_NEXT = 3


/** 播放进度落库间隔；不在播放中时靠暂停/退出/切集/播放结束/拖动松手补写 */
private const val PROGRESS_SAVE_INTERVAL_MS = 10_000L

/**
 * 网络类播放失败的重试节奏（用户定稿：静默重试 3 次，仍失败只在顶部留一条小提示）。
 * 三次间隔依次拉长，给网盘代理补分片的时间。
 */
private val NET_RETRY_DELAYS_MS = longArrayOf(3_000L, 7_000L, 12_000L)

/**
 * 这一条到底算不算网络问题。
 * ExoPlayer 经常把 HttpDataSourceException(InterruptedIOException/SocketException) 包成
 * ERROR_CODE_FAILED_RUNTIME_CHECK，只看 errorCode 会漏判，所以顺着 cause 链找 IOException。
 */
private fun isNetworkPlaybackError(error: PlaybackException): Boolean {
    if (error.errorCode in intArrayOf(
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        )
    ) return true
    var t: Throwable? = error.cause
    var depth = 0
    while (t != null && depth < 8) {
        if (t is java.io.IOException || t is java.net.UnknownHostException ||
            t is java.net.SocketException || t is java.net.SocketTimeoutException
        ) return true
        t = t.cause
        depth++
    }
    return false
}

val pinyinCollator = Collator.getInstance(Locale.CHINA)

/**
 * 普通文本字幕：统一基础样式——白字、不描边、18sp，且**不指定 typeface**（传 null）：
 * 不指定字体时系统会按当前主题字体渲染，跟着手机换主题走，也不用读任何系统文件、不要额外权限。
 */
private fun stylePlainSubtitle(view: SubtitleView) {
    view.setApplyEmbeddedStyles(false)
    view.setApplyEmbeddedFontSizes(false)
    view.setStyle(
        CaptionStyleCompat(
            android.graphics.Color.WHITE,
            android.graphics.Color.TRANSPARENT,
            android.graphics.Color.TRANSPARENT,
            CaptionStyleCompat.EDGE_TYPE_NONE,
            android.graphics.Color.BLACK,
            null
        )
    )
    view.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
    view.setBottomPaddingFraction(0.08f)
}

/**
 * ASS/SSA 这类自带完整样式的字幕轨：不覆盖它写好的颜色、字体、字号、描边和位置，
 * 只留一点底部留白，其余全部交给字幕文件自己。
 */
private fun styleEmbeddedSubtitle(view: SubtitleView) {
    view.setApplyEmbeddedStyles(true)
    view.setApplyEmbeddedFontSizes(true)
    view.setBottomPaddingFraction(0.08f)
}

/** 当前选中的字幕轨是否为 ASS/SSA（mime 为 text/ssa 或 text/x-ssa） */
internal fun isAssSubtitleSelected(tracks: Tracks): Boolean = try {
    tracks.groups.any { group ->
        group.type == C.TRACK_TYPE_TEXT && group.isSelected && (0 until group.length).any { i ->
            group.isTrackSelected(i) &&
                MimeTypes.TEXT_SSA == group.getTrackFormat(i).sampleMimeType
        }
    }
} catch (t: Throwable) {
    false
}

fun createPipIcon(type: String, context: Context): Bitmap {
    val size = 96
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    val paint = Paint().apply { color = android.graphics.Color.WHITE; style = Paint.Style.FILL; isAntiAlias = true }
    val path = Path()
    val w = size.toFloat(); val h = size.toFloat()
    when(type) {
        "prev" -> { paint.strokeWidth = 8f; paint.strokeCap = Paint.Cap.ROUND; canvas.drawLine(w*0.3f, h*0.25f, w*0.3f, h*0.75f, paint); path.moveTo(w*0.75f, h*0.2f); path.lineTo(w*0.4f, h*0.5f); path.lineTo(w*0.75f, h*0.8f); path.close(); canvas.drawPath(path, paint) }
        "next" -> { paint.strokeWidth = 8f; paint.strokeCap = Paint.Cap.ROUND; canvas.drawLine(w*0.7f, h*0.25f, w*0.7f, h*0.75f, paint); path.moveTo(w*0.25f, h*0.2f); path.lineTo(w*0.6f, h*0.5f); path.lineTo(w*0.25f, h*0.8f); path.close(); canvas.drawPath(path, paint) }
        "play" -> { path.moveTo(w*0.35f, h*0.2f); path.lineTo(w*0.8f, h*0.5f); path.lineTo(w*0.35f, h*0.8f); path.close(); canvas.drawPath(path, paint) }
        "pause" -> { canvas.drawRoundRect(w*0.3f, h*0.2f, w*0.45f, h*0.8f, 4f, 4f, paint); canvas.drawRoundRect(w*0.55f, h*0.2f, w*0.7f, h*0.8f, 4f, 4f, paint) }
    }
    return bitmap
}

@Composable
fun ShimmerBox(modifier: Modifier) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val translateAnim by transition.animateFloat(
        initialValue = -400f, targetValue = 1200f,
        animationSpec = infiniteRepeatable(animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing), repeatMode = RepeatMode.Restart), label = "shimmer_translate"
    )
    Box(modifier = modifier.background(Color(0xFFEEEEEE)).background(brush = Brush.linearGradient(colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.4f), Color.Transparent), start = Offset(translateAnim - 200f, 0f), end = Offset(translateAnim, 200f))))
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun VideoLibraryScreen(modifier: Modifier = Modifier, viewModel: VideoScraperViewModel = koinViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showSettingsDialog by remember { mutableStateOf(false) }
    BackHandler(enabled = uiState.currentFid != "0") { viewModel.goBack() }
    Column(modifier = modifier.fillMaxSize().background(AppBackgroundColor).statusBarsPadding()) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (uiState.currentFid != "0") { IconButton(onClick = { viewModel.goBack() }, modifier = Modifier.padding(end = 8.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回") } }
            AppText(text = "资源库", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f).padding(start = if (uiState.currentFid == "0") 8.dp else 0.dp))
            IconButton(onClick = { showSettingsDialog = true }) { Icon(Icons.Default.Settings, contentDescription = "设置", tint = Color.DarkGray) }
        }
        if (uiState.errorMsg != null && !uiState.isLoading) { Box(modifier = Modifier.fillMaxWidth().background(Color(0xFFFFCDD2)).padding(8.dp), contentAlignment = Alignment.Center) { AppText(uiState.errorMsg!!, color = Color.Red, style = MaterialTheme.typography.bodySmall) } }
        if (uiState.isLoading && uiState.fileList.isEmpty()) { Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
        else {
            if (uiState.fileList.isEmpty()) { Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { AppText("当前文件夹为空", color = Color.Gray) } }
            else {
                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(uiState.fileList) { file ->
                        Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.White).clickable(enabled = file.isFolder) { if (file.isFolder) viewModel.fetchQuarkFiles(file.fid, folderName = file.name) }.padding(horizontal = 12.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (file.isFolder) Icons.Default.Folder else Icons.Default.Movie, null, tint = if (file.isFolder) Color(0xFFFFB300) else Color.Gray, modifier = Modifier.size(28.dp))
                            Column(modifier = Modifier.padding(start = 16.dp).weight(1f)) {
                                AppText(text = file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                            }

                            if (file.isFolder) {
                                val isExplicitlySelected = uiState.selectedLibraryFids.contains(file.fid)
                                val isExcluded = uiState.excludedLibraryFids.contains(file.fid)
                                // 0=不在库内（点=加入库根） 1=在库根内（点=单独排除） 2=父级已排除（只读）
                                val folderState = uiState.currentFolderLibraryState
                                val editable = folderState != 2 || isExcluded

                                IconButton(
                                    enabled = editable,
                                    onClick = {
                                        val fullPath = (viewModel.browsePath + file.name).joinToString("/")
                                        viewModel.toggleLibrary(file.fid, fullPath)
                                    }
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(24.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(if (isExplicitlySelected) Color(0xFF333333) else Color.Transparent)
                                            .border(
                                                width = 1.dp,
                                                color = when {
                                                    isExcluded || isExplicitlySelected -> Color(0xFF666666)
                                                    folderState == 2 -> Color(0xFFE0E0E0)
                                                    else -> Color.LightGray
                                                },
                                                shape = RoundedCornerShape(4.dp)
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (isExcluded) {
                                            Icon(Icons.Default.Block, contentDescription = "已排除，不显示", tint = Color(0xFF666666), modifier = Modifier.size(16.dp))
                                        } else if (isExplicitlySelected) {
                                            Icon(Icons.Default.Check, contentDescription = "已包含", tint = Color.White, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (showSettingsDialog) { SettingsDialog(uiState = uiState, viewModel = viewModel, onDismiss = { showSettingsDialog = false }, onWebLoginClick = { }) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun VideoScraperScreen(isActive: Boolean = true, modifier: Modifier = Modifier, viewModel: VideoScraperViewModel = koinViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val videoSettingsRepository = koinInject<VideoSettingsRepository>()
    val view = LocalView.current
    val activity = context.findActivity()
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showWebLoginDialog by remember { mutableStateOf(false) }
    var showLoginConfirmDialog by remember { mutableStateOf(false) }
    var showManualScrapeDialog by remember { mutableStateOf(false) }
    var showAllHistoryPage by remember { mutableStateOf(false) }

    // 回到前台静默同步网盘（成功后限频 30 秒，失败短退避，ViewModel 里再判一次）
    val libraryLifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(libraryLifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshLibraryIfStale()
        }
        libraryLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { libraryLifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        viewModel.scanMessages.collect { message ->
            android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    val enteringVideoPlayer = uiState.playUrl != null ||
        uiState.currentPlayFile != null ||
        uiState.isDirectPlay
    LaunchedEffect(enteringVideoPlayer) {
        // 不等播放器内部第一帧再转横屏：点击剧集的同一帧先请求方向，减少“先竖后横”的闪烁。
        if (enteringVideoPlayer && activity?.isInPictureInPictureMode != true) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }
    if (io.legado.app.BuildConfig.TEST_HOOKS) {
        // 仅测试包：把 ViewModel 挂到测试总线，adb 可直接触发刷新/查询
        LaunchedEffect(Unit) { io.legado.app.help.watchparty.PartyTestBus.scraper = viewModel }
    }
    var isSelectionMode by remember { mutableStateOf(false) }
    val selectedTitles = remember { mutableStateListOf<String>() }
    var viewAllCategory by remember { mutableStateOf<String?>(null) }
    var manualScrapeSeries by remember { mutableStateOf<MediaSeries?>(null) }
    var showClearHistoryConfirm by remember { mutableStateOf(false) }
    var showPartyDialog by remember { mutableStateOf(false) }
    val libraryPartyState by WatchPartySession.state.collectAsStateWithLifecycle()

    LaunchedEffect(uiState.playUrl, uiState.currentSeries) {
        if (uiState.playUrl == null && uiState.currentSeries == null) {
            delay(150)
            activity?.window?.let { window ->
                WindowCompat.setDecorFitsSystemWindows(window, true)
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.show(WindowInsetsCompat.Type.systemBars())
                window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
                window.decorView.requestLayout()
                window.decorView.post { window.decorView.requestApplyInsets() }
            }
        }
    }

    val recentWatchedList = remember(uiState.seriesList, uiState.hiddenSeriesTitles, videoSettingsRepository.recentWatchedVideos) {
        val hiddenSeries = uiState.hiddenSeriesTitles
        val list = mutableListOf<RecentWatchedItem>()
        val seenSeries = mutableSetOf<String>()
        try {
            val jsonArray = JSONArray(videoSettingsRepository.recentWatchedVideos)
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val sTitle = obj.optString("seriesTitle")
                // 本轮扫描确认已从网盘消失的剧：先从「最近观看」隐藏，缓存和进度下一轮再清
                if (sTitle.isNotBlank() && sTitle !in hiddenSeries && !seenSeries.contains(sTitle)) {
                    seenSeries.add(sTitle)
                    list.add(RecentWatchedItem(obj.optString("fid"), obj.optString("title"), sTitle, obj.optString("coverPath"), obj.optLong("timestamp")))
                }
            }
        } catch (e: Exception) {}
        list
    }

    val groupedHistory = remember(recentWatchedList, uiState.seriesList) {
        val groups = mutableMapOf<String, MutableList<RecentWatchedItem>>()
        recentWatchedList.forEach { item ->
            val series = uiState.seriesList.find { it.title == item.seriesTitle }
            val category = series?.category ?: "其他"
            if (!groups.containsKey(category)) groups[category] = mutableListOf()
            groups[category]?.add(item)
        }
        groups
    }

    BackHandler(enabled = uiState.currentSeries != null || viewAllCategory != null || showAllHistoryPage) {
        when {
            // 全局播放器覆盖在影视 Tab 上时，系统返回可能先到达详情页 Handler。
            // 这里必须走统一退出出口：停止播放并保留 currentSeries，返回后仍落在本剧详情页。
            uiState.currentSeries != null && viewModel.isPlaybackActive() ->
                viewModel.exitPlayer(clearDetail = false)
            uiState.currentSeries != null -> viewModel.selectSeries(null)
            viewAllCategory != null -> viewAllCategory = null
            showAllHistoryPage -> {
                if (isSelectionMode) {
                    isSelectionMode = false
                    selectedTitles.clear()
                } else {
                    showAllHistoryPage = false
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(AppBackgroundColor)) {
        if (uiState.currentSeries != null) {
            val latestSeries = remember(uiState.seriesList, uiState.currentSeries, uiState.currentPlayFile) {
                val current = uiState.currentSeries
                val byId = current?.let { c -> uiState.seriesList.find { it.id == c.id } }; if (byId != null) return@remember byId
                val byTitle = current?.let { c -> uiState.seriesList.find { it.title == c.title && it.videos.isNotEmpty() } }; if (byTitle != null) return@remember byTitle
                val byFid = uiState.currentPlayFile?.let { f -> uiState.seriesList.find { s -> s.videos.any { it.fid == f.fid } } }; if (byFid != null) return@remember byFid
                current
            }

            if (latestSeries != null) {
                val showLoading = !latestSeries.isManuallyEdited && (latestSeries.videos.isEmpty() || latestSeries.posterUrl == null)

                AnimatedContent(targetState = showLoading, transitionSpec = { fadeIn(animationSpec = tween(400)) togetherWith fadeOut(animationSpec = tween(400)) }, label = "detail_transition") { isLoading ->
                    if (isLoading) {
                        Column(modifier = Modifier.fillMaxSize().background(Color.White).statusBarsPadding().verticalScroll(rememberScrollState())) {
                            Box(modifier = Modifier.fillMaxWidth().height(350.dp).defaultMinSize(minHeight = 350.dp)) {
                                ShimmerBox(modifier = Modifier.fillMaxSize())
                                IconButton(onClick = { viewModel.selectSeries(null) }, modifier = Modifier.align(Alignment.TopStart).padding(16.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.Black) }
                            }
                            Column(modifier = Modifier.padding(16.dp)) {
                                ShimmerBox(modifier = Modifier.fillMaxWidth(0.4f).height(28.dp).clip(RoundedCornerShape(4.dp))); Spacer(Modifier.height(12.dp))
                                ShimmerBox(modifier = Modifier.fillMaxWidth(0.6f).height(16.dp).clip(RoundedCornerShape(4.dp))); Spacer(Modifier.height(24.dp))
                                ShimmerBox(modifier = Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(25.dp))); Spacer(Modifier.height(24.dp))
                                ShimmerBox(modifier = Modifier.fillMaxWidth().height(100.dp).clip(RoundedCornerShape(8.dp))); Spacer(Modifier.height(24.dp))
                                ShimmerBox(modifier = Modifier.fillMaxWidth(0.3f).height(20.dp).clip(RoundedCornerShape(4.dp))); Spacer(Modifier.height(16.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(4) { ShimmerBox(modifier = Modifier.width(160.dp).height(90.dp).clip(RoundedCornerShape(8.dp))) } }
                            }
                        }
                    } else {
                        MediaDetailScreen(
                            series = latestSeries, allSeries = uiState.seriesList, isScraping = uiState.isScraping, onBack = { viewModel.selectSeries(null) },
                            onPlay = { series, file -> if (activity != null && !activity.isInMultiWindowMode) { activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE }; viewModel.playVideo(context, series, file) },
                            onLongClickPoster = { manualScrapeSeries = it; showManualScrapeDialog = true }, onSelectSeries = { viewModel.selectSeries(it) }
                        )
                    }
                }
            }
        } else if (viewAllCategory != null) {
            val categorySeries = uiState.seriesList.filter { it.category == viewAllCategory }
            Column(modifier = Modifier.fillMaxSize().statusBarsPadding().background(AppBackgroundColor)) {
                Row(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { viewAllCategory = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.Black) }
                    AppText(text = viewAllCategory ?: "", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp))
                }
                LazyVerticalGrid(columns = GridCells.Fixed(3), contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    items(categorySeries.sortedWith(compareBy(pinyinCollator) { it.title })) { series ->
                        SeriesPosterCard(series = series, isScraping = uiState.isScraping, onClick = { viewModel.stopPlaying(); viewModel.selectSeries(series) }, onLongClick = { manualScrapeSeries = series; showManualScrapeDialog = true })
                    }
                }
            }
        } else if (showAllHistoryPage) {
            Column(modifier = Modifier.fillMaxSize().statusBarsPadding().background(AppBackgroundColor)) {
                Row(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (isSelectionMode) {
                        IconButton(onClick = { isSelectionMode = false; selectedTitles.clear() }) { Icon(Icons.Default.Close, contentDescription = "取消", tint = Color.Black) }
                        AppText(text = "已选 ${selectedTitles.size} 项", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(start = 8.dp))
                        IconButton(onClick = { if (selectedTitles.isNotEmpty()) { viewModel.removeRecentWatchedBatch(selectedTitles.toSet()); selectedTitles.clear(); isSelectionMode = false } }) { Icon(Icons.Default.Delete, contentDescription = "删除", tint = Color.Red) }
                    } else {
                        IconButton(onClick = { showAllHistoryPage = false }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.Black) }
                        AppText(text = "最近观看", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(start = 8.dp))
                        Box(modifier = Modifier.combinedClickable(onClick = { isSelectionMode = true }, onLongClick = { showClearHistoryConfirm = true })) { Icon(Icons.Default.Menu, contentDescription = "选择", tint = Color.Black, modifier = Modifier.padding(12.dp)) }
                    }
                }
                LazyVerticalGrid(columns = GridCells.Fixed(3), modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    groupedHistory.forEach { (category, items) ->
                        if (items.isNotEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }) { AppText(text = category, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)) }
                            items(items) { historyItem ->
                                RecentWatchedGridCard(item = historyItem, isSelectionMode = isSelectionMode, isSelected = selectedTitles.contains(historyItem.seriesTitle), onClick = {
                                    if (isSelectionMode) { if (selectedTitles.contains(historyItem.seriesTitle)) selectedTitles.remove(historyItem.seriesTitle) else selectedTitles.add(historyItem.seriesTitle) }
                                    else {
                                        if (activity != null && !activity.isInMultiWindowMode) { activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE }
                                        val series = uiState.seriesList.find { it.title == historyItem.seriesTitle }
                                        val file = series?.videos?.find { it.fid == historyItem.fid }
                                        if (series != null && file != null) viewModel.playVideo(context, series, file)
                                        else {
                                            val tempFile = QuarkFile(historyItem.fid, historyItem.title, false)
                                            val tempSeries = MediaSeries(id = "temp_${historyItem.fid}", title = historyItem.seriesTitle, originalParsedTitle = historyItem.seriesTitle, year = null, category = category, posterUrl = historyItem.coverPath.ifBlank { null }, videos = listOf(tempFile))
                                            viewModel.playVideo(context, tempSeries, tempFile)
                                        }
                                    }
                                })
                            }
                        }
                    }
                }
            }
        } else {
            // 扫描文案只闪一下，不常驻；圆环继续按真实进度走
            var showScanLine by remember { mutableStateOf(false) }
            var scanLineText by remember { mutableStateOf("") }
            var showScanDone by remember { mutableStateOf(false) }
            var showSyncMessage by remember { mutableStateOf(false) }
            LaunchedEffect(uiState.isLoading, uiState.scanTotal > 0) {
                if (uiState.isLoading && uiState.scanTotal > 0) {
                    scanLineText = if (uiState.scanLabel.isNotBlank()) {
                        "正在扫描《${uiState.scanLabel}》 ${uiState.scanDone}/${uiState.scanTotal}"
                    } else {
                        "正在读取影视库…"
                    }
                    showScanLine = true
                    delay(3000)
                    showScanLine = false
                }
            }
            LaunchedEffect(uiState.scanFinishedAt, uiState.isLoading) {
                if (!uiState.isLoading && uiState.scanFinishedAt > 0L && uiState.seriesList.isNotEmpty()) {
                    showScanDone = true
                    scanLineText = "扫描完成 · 共 ${uiState.seriesList.size} 部"
                    showScanLine = true
                    delay(3000)
                    showScanLine = false
                    showScanDone = false
                }
            }
            // 同步/刮削结果也只闪现 3 秒，别在首页顶上挂一整天
            LaunchedEffect(uiState.syncMessage, uiState.scanFinishedAt) {
                val msg = uiState.syncMessage
                // 「内容无变化」没必要再占一行，扫描完成那行已经说清楚了
                if (!msg.isNullOrBlank() && msg != "已同步，内容无变化") {
                    showSyncMessage = true
                    delay(3000)
                    showSyncMessage = false
                }
            }
            val scanProgress = if (uiState.scanTotal > 0) {
                (uiState.scanDone.toFloat() / uiState.scanTotal).coerceIn(0f, 1f)
            } else 0f
            Column(modifier = modifier.fillMaxSize().statusBarsPadding()) {
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppText(text = "影视库", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(start = 16.dp))
                    IconButton(onClick = { showSettingsDialog = true }) { Icon(Icons.Default.Settings, contentDescription = "设置") }
                    // 刷新/扫描按钮始终可见；加载时按钮内部显示进度环且不可点
                    LibraryScanButton(
                        isLoading = uiState.isLoading,
                        progress = scanProgress,
                        done = uiState.scanDone,
                        total = uiState.scanTotal,
                        showDone = showScanDone,
                        onClick = { viewModel.onManualScanClick() },
                    )
                }
                if (showScanLine) {
                    // 头像环统一收到右上角按钮，这里只保留进度文字
                    ScrapeProgressRow(
                        text = scanLineText,
                    )
                }
                if (uiState.errorMsg != null && !uiState.isLoading) { Box(modifier = Modifier.fillMaxWidth().background(Color(0xFFFFCDD2)).padding(8.dp), contentAlignment = Alignment.Center) { AppText(uiState.errorMsg!!, color = Color.Red, style = MaterialTheme.typography.bodySmall) } }
                if (showSyncMessage && uiState.syncMessage != null) { Box(modifier = Modifier.fillMaxWidth().background(Color(0xFFEEEEEE)).padding(6.dp), contentAlignment = Alignment.Center) { AppText(uiState.syncMessage!!, color = Color(0xFF555555), style = MaterialTheme.typography.bodySmall) } }

                if (uiState.isLoading && uiState.seriesList.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize().background(AppBackgroundColor))
                }
                else {
                    if (uiState.selectedLibraryFids.isEmpty()) { Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { AppText("请先在资源库中勾选媒体文件夹") } }
                    else if (uiState.seriesList.isEmpty() && !uiState.isLoading) { Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { AppText("没找到任何视频，点击右上角刷新") } }
                    else {
                        val grouped = uiState.seriesList.groupBy { it.category }
                        val savedOrder = uiState.categoryOrder.split(",").filter { it.isNotBlank() }
                        val allCategories = grouped.keys.toMutableList()
                        val finalOrderList = mutableListOf<String>().apply { add("最近观看"); savedOrder.forEach { if (it != "最近观看" && !contains(it)) add(it) }; allCategories.forEach { if (!contains(it)) add(it) } }

                        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                            item {
                                val bannerList = remember(uiState.seriesList, uiState.bannerLogic) {
                                    val list = uiState.seriesList.filter { !it.backdropUrl.isNullOrBlank() }
                                    when (uiState.bannerLogic) { "最近播放" -> list.sortedByDescending { s -> recentWatchedList.find { it.seriesTitle == s.title }?.timestamp ?: 0L }; "最近新增" -> list; else -> list.shuffled() }.take(10)
                                }
                                // 🌟 首页轮播图改为纯展示：不响应点击、不触发横屏（想看详情走下方分类卡片）
                                if (bannerList.isNotEmpty()) BannerCarousel(bannerList)
                            }
                            finalOrderList.forEach { categoryName ->
                                if (categoryName == "最近观看") {
                                    if (recentWatchedList.isNotEmpty()) {
                                        item { Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { AppText(text = "最近观看", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold); AppText(text = "全部 ${recentWatchedList.size} >", style = MaterialTheme.typography.bodySmall, color = Color.Gray, modifier = Modifier.clickable { showAllHistoryPage = true }) } }
                                        item {
                                            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                                items(recentWatchedList.take(10)) { item ->
                                                    RecentWatchedCard(item = item, onClick = {
                                                        if (activity != null && !activity.isInMultiWindowMode) { activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE }
                                                        val series = uiState.seriesList.find { it.title == item.seriesTitle }
                                                        val file = series?.videos?.find { it.fid == item.fid }
                                                        if (series != null && file != null) viewModel.playVideo(context, series, file)
                                                        else {
                                                            val tempFile = QuarkFile(item.fid, item.title, false)
                                                            val tempSeries = MediaSeries(id = "temp_${item.fid}", title = item.seriesTitle, originalParsedTitle = item.seriesTitle, year = null, category = "未分类", posterUrl = item.coverPath.ifBlank { null }, videos = listOf(tempFile))
                                                            viewModel.playVideo(context, tempSeries, tempFile)
                                                        }
                                                    })
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    val seriesList = grouped[categoryName]
                                    if (seriesList != null && seriesList.isNotEmpty()) {
                                        item { Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { AppText(text = categoryName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold); AppText(text = "全部 ${seriesList.size} 部 >", style = MaterialTheme.typography.bodySmall, color = Color.Gray, modifier = Modifier.clickable { viewAllCategory = categoryName }) } }
                                        item { LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(seriesList.sortedWith(compareBy(pinyinCollator) { it.title })) { series -> SeriesPosterCard(series = series, isScraping = uiState.isScraping, onClick = { viewModel.stopPlaying(); viewModel.selectSeries(series) }, onLongClick = { manualScrapeSeries = series; showManualScrapeDialog = true }) } } }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSettingsDialog) SettingsDialog(uiState = uiState, viewModel = viewModel, onDismiss = { showSettingsDialog = false }, onWebLoginClick = { showLoginConfirmDialog = true }, onPartyClick = { showSettingsDialog = false; showPartyDialog = true }, partyActive = libraryPartyState.active)
    // 一起看：影视库页保留「加入/管理房间」入口；房主开播后的自动跟随由主页面的全局跟随逻辑统一处理
    WatchPartyDialog(show = showPartyDialog, onDismiss = { showPartyDialog = false })
    // 进入播放页（含一起看自动跟随跳转）时收起影视库里的房间卡片，避免挡住播放画面
    LaunchedEffect(uiState.playUrl, uiState.currentPlayFile?.fid, uiState.isDirectPlay) {
        if (showPartyDialog && (uiState.playUrl != null || uiState.currentPlayFile != null || uiState.isDirectPlay)) {
            showPartyDialog = false
        }
    }
    if (showLoginConfirmDialog) { AlertDialog(onDismissRequest = { showLoginConfirmDialog = false }, title = { AppText("登录", fontWeight = FontWeight.Bold) }, text = { AppText(if (uiState.cookie.isNotBlank()) "当前状态：已登录" else "当前状态：未登录") }, confirmButton = { TextButton(onClick = { showLoginConfirmDialog = false; if (uiState.cookie.isNotBlank()) viewModel.loginWithCapturedCookie(""); showWebLoginDialog = true }) { AppText("登录") } }, dismissButton = { TextButton(onClick = { showLoginConfirmDialog = false }) { AppText("取消", color = Color.Gray) } }) }
    if (showWebLoginDialog) { Dialog(onDismissRequest = { showWebLoginDialog = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) { Box(modifier = Modifier.fillMaxSize().background(Color.White).statusBarsPadding()) { WebLoginView(onLoginSuccess = { cookie -> viewModel.loginWithCapturedCookie(cookie); showWebLoginDialog = false; showSettingsDialog = false }, onCancel = { showWebLoginDialog = false }) } } }
    if (showManualScrapeDialog && manualScrapeSeries != null) ManualScrapeDialog(series = manualScrapeSeries!!, viewModel = viewModel, onDismiss = { showManualScrapeDialog = false })
    if (showClearHistoryConfirm) { AlertDialog(onDismissRequest = { showClearHistoryConfirm = false }, title = { AppText("清空历史记录", fontWeight = FontWeight.Bold) }, text = { AppText("确定要清空所有历史观看记录吗？此操作不可恢复。") }, confirmButton = { TextButton(onClick = { viewModel.clearRecentWatched(); showClearHistoryConfirm = false }) { AppText("清空", color = Color.Red) } }, dismissButton = { TextButton(onClick = { showClearHistoryConfirm = false }) { AppText("取消", color = Color.Gray) } }) }
    AppAlertDialog(
        show = uiState.directPlayError != null,
        onDismissRequest = viewModel::dismissDirectPlayError,
        title = "获取原画直链失败",
        text = uiState.directPlayError,
        confirmText = "确定",
        onConfirm = viewModel::dismissDirectPlayError,
        onDismiss = null
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BannerCarousel(seriesList: List<MediaSeries>, onSelect: ((MediaSeries) -> Unit)? = null) {
    val pagerState = rememberPagerState(pageCount = { seriesList.size })
    LaunchedEffect(pagerState, seriesList.size) { if (seriesList.size > 1) { while (true) { delay(4000); pagerState.animateScrollToPage((pagerState.currentPage + 1) % seriesList.size) } } }
    Box(modifier = Modifier.fillMaxWidth().height(220.dp).padding(bottom = 12.dp)) {
        HorizontalPager(state = pagerState, contentPadding = PaddingValues(horizontal = 16.dp), pageSpacing = 8.dp) { page ->
            val series = seriesList[page]
            Box(modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).then(if (onSelect != null) Modifier.clickable { onSelect(series) } else Modifier)) {
                AsyncImage(imageLoader = VideoImageCache.imageLoader, model = series.backdropUrl, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f)), startY = 200f, endY = 600f)))
                Column(modifier = Modifier.align(Alignment.BottomStart).padding(16.dp)) {
                    AppText(text = series.title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val infoText = listOfNotNull(series.year?.toString(), series.category, series.rating?.let { "⭐$it" }).joinToString(" | ")
                    if (infoText.isNotBlank()) AppText(text = infoText, color = Color.LightGray, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp), horizontalArrangement = Arrangement.Center) { repeat(seriesList.size) { iteration -> Box(modifier = Modifier.padding(2.dp).clip(CircleShape).background(if (pagerState.currentPage == iteration) Color.White else Color.White.copy(alpha = 0.5f)).size(6.dp)) } }
    }
}

@Composable
fun RecentWatchedCard(item: RecentWatchedItem, onClick: () -> Unit) {
    Column(modifier = Modifier.width(110.dp).clickable { onClick() }) {
        Box(modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(Color.DarkGray), contentAlignment = Alignment.Center) {
            if (item.coverPath.isNotEmpty()) AsyncImage(imageLoader = VideoImageCache.imageLoader, model = item.coverPath, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Icon(Icons.Default.Movie, null, tint = Color.LightGray)
        }
        AppText(text = item.seriesTitle, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp), fontWeight = FontWeight.Bold)
    }
}

@Composable
fun RecentWatchedGridCard(item: RecentWatchedItem, isSelectionMode: Boolean, isSelected: Boolean, onClick: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().clickable { onClick() }) {
        Box(modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(Color.DarkGray), contentAlignment = Alignment.Center) {
            if (item.coverPath.isNotEmpty()) AsyncImage(imageLoader = VideoImageCache.imageLoader, model = item.coverPath, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Icon(Icons.Default.Movie, null, tint = Color.LightGray)
            if (isSelectionMode) Box(modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(24.dp).background(if (isSelected) Color(0xFF333333) else Color.Black.copy(alpha = 0.5f), RoundedCornerShape(4.dp)).border(1.dp, Color.White, RoundedCornerShape(4.dp)), contentAlignment = Alignment.Center) { if (isSelected) Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
        }
        AppText(text = item.seriesTitle, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp), fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SettingsDialog(uiState: VideoUiState, viewModel: VideoScraperViewModel, onDismiss: () -> Unit, onWebLoginClick: (() -> Unit)? = null, onPartyClick: (() -> Unit)? = null, partyActive: Boolean = false) {
    var inputCookie by remember { mutableStateOf(uiState.cookie) }
    var inputTmdbKey by remember { mutableStateOf(uiState.tmdbApiKey) }
    var inputTmdbUrl by remember { mutableStateOf(uiState.tmdbBaseUrl) }
    var isCookieVisible by remember { mutableStateOf(false) }
    var isTmdbKeyVisible by remember { mutableStateOf(false) }
    var showBannerLogicSelection by remember { mutableStateOf(false) }
    var showCategoryOrderDialog by remember { mutableStateOf(false) }
    // 通道改为公共中继后不再需要服务器配置

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val view = LocalView.current
        val window = (view.parent as? DialogWindowProvider)?.window
        SideEffect { window?.let { it.setBackgroundDrawableResource(android.R.color.transparent); it.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND); WindowCompat.setDecorFitsSystemWindows(it, false); val c = WindowCompat.getInsetsController(it, it.decorView); c.isAppearanceLightStatusBars = true; c.isAppearanceLightNavigationBars = true } }
        Surface(shape = RoundedCornerShape(0.dp), color = AppBackgroundColor, modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp).verticalScroll(rememberScrollState())) {
                Row(modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { AppText(text = "设置", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Color.Black); IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = "关闭", tint = Color.Black) } }
                Row(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { AppText(text = "夸克登录状态", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Color.Black); if (onWebLoginClick != null) OutlinedButton(onClick = onWebLoginClick, shape = RoundedCornerShape(20.dp), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp), modifier = Modifier.height(36.dp), border = BorderStroke(1.dp, Color.Gray.copy(alpha = 0.5f))) { AppText("登录", fontSize = 13.sp, color = Color.Black) } }
                OutlinedTextField(value = inputCookie, onValueChange = { inputCookie = it }, modifier = Modifier.padding(vertical = 8.dp).fillMaxWidth(), visualTransformation = if (isCookieVisible) VisualTransformation.None else PasswordVisualTransformation(), maxLines = 2, label = { AppText("手动填写 Cookie（可选）") }, trailingIcon = { IconButton(onClick = { isCookieVisible = !isCookieVisible }) { Icon(if (isCookieVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff, contentDescription = "切换可见性") } })
                AppText(text = "TMDB API Key (v3 auth)", modifier = Modifier.padding(top = 8.dp), color = Color.Black)
                OutlinedTextField(value = inputTmdbKey, onValueChange = { inputTmdbKey = it }, modifier = Modifier.padding(vertical = 8.dp).fillMaxWidth(), visualTransformation = if (isTmdbKeyVisible) VisualTransformation.None else PasswordVisualTransformation(), maxLines = 1, trailingIcon = { IconButton(onClick = { isTmdbKeyVisible = !isTmdbKeyVisible }) { Icon(if (isTmdbKeyVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff, contentDescription = "切换可见性") } })
                AppText(text = "TMDB API 代理地址", color = Color.Black)
                OutlinedTextField(value = inputTmdbUrl, onValueChange = { inputTmdbUrl = it }, modifier = Modifier.padding(vertical = 8.dp).fillMaxWidth(), maxLines = 1)
                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                Row(modifier = Modifier.fillMaxWidth().clickable { showBannerLogicSelection = true }.padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { AppText("首页轮播海报显示逻辑", color = Color.Black); Row(verticalAlignment = Alignment.CenterVertically) { AppText(uiState.bannerLogic, color = Color.Gray); Icon(Icons.Default.KeyboardArrowRight, null, tint = Color.Gray) } }
                Row(modifier = Modifier.fillMaxWidth().clickable { showCategoryOrderDialog = true }.padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { AppText("分类排序", color = Color.Black); Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.KeyboardArrowRight, null, tint = Color.Gray) } }
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                if (onPartyClick != null) {
                    Row(modifier = Modifier.fillMaxWidth().clickable { onPartyClick() }.padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        AppText("一起看", color = Color.Black)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AppText(if (partyActive) "已加入" else "未加入", fontSize = 13.sp, color = if (partyActive) Color.Black else Color.Gray)
                            Icon(Icons.Default.KeyboardArrowRight, null, tint = Color.Gray)
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        AppText("一起看通道", color = Color.Black)
                        AppText(
                            text = "公共中继，自动选节点，无需配置",
                            fontSize = 12.sp,
                            color = Color.Gray,
                        )
                    }
                }
                OutlinedButton(onClick = { viewModel.saveSettings(inputCookie, inputTmdbKey, inputTmdbUrl); onDismiss() }, shape = RoundedCornerShape(20.dp), contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp), modifier = Modifier.fillMaxWidth().padding(top = 24.dp), border = BorderStroke(1.dp, Color.Gray.copy(alpha = 0.5f))) { AppText("确认保存", fontWeight = FontWeight.Bold, color = Color.Black) }
            }
        }
    }
    if (showBannerLogicSelection) { AlertDialog(onDismissRequest = { showBannerLogicSelection = false }, title = { AppText("首页轮播海报显示逻辑", fontWeight = FontWeight.Bold) }, text = { Column { listOf("智能推荐", "最近新增", "最近播放").forEach { logic -> Row(modifier = Modifier.fillMaxWidth().clickable { viewModel.saveBannerLogic(logic); showBannerLogicSelection = false }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) { AppText(logic, modifier = Modifier.weight(1f)); if (uiState.bannerLogic == logic) Icon(Icons.Default.Check, contentDescription = null, tint = Color(0xFF333333)) } } } }, confirmButton = { TextButton(onClick = { showBannerLogicSelection = false }) { AppText("取消") } }) }
    if (showCategoryOrderDialog) CategoryOrderDialog(uiState, viewModel, onDismiss = { showCategoryOrderDialog = false })
}

@Composable
fun CategoryOrderDialog(uiState: VideoUiState, viewModel: VideoScraperViewModel, onDismiss: () -> Unit) {
    val presetCategories = listOf("剧集", "电影", "动漫", "综艺")
    val existingCategories = uiState.seriesList.map { it.category }.filter { it.isNotBlank() }.distinct()
    val orderList = remember(uiState.categoryOrder, existingCategories) {
        val list = mutableStateListOf<String>()
        list.addAll(uiState.categoryOrder.split(",").filter { it.isNotBlank() && it != "最近观看" })
        presetCategories.forEach { if (!list.contains(it)) list.add(it) }
        existingCategories.forEach { if (!list.contains(it)) list.add(it) }
        list
    }
    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to -> if (to.index >= 0 && from.index != to.index) { val item = orderList.removeAt(from.index); orderList.add(to.index, item) } }
    Dialog(onDismissRequest = { viewModel.saveCategoryOrder("最近观看," + orderList.joinToString(",")); onDismiss() }) {
        Surface(shape = RoundedCornerShape(16.dp), color = Color.White, modifier = Modifier.fillMaxWidth().heightIn(max = 500.dp)) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { AppText("拖动排序", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold); TextButton(onClick = { viewModel.saveCategoryOrder("最近观看," + orderList.joinToString(",")); onDismiss() }) { AppText("保存", fontWeight = FontWeight.Bold) } }
                Spacer(modifier = Modifier.height(8.dp))
                LazyColumn(state = lazyListState, modifier = Modifier.fillMaxWidth()) {
                    itemsIndexed(orderList, key = { _, item -> item }) { index, item ->
                        ReorderableItem(reorderableState, key = item) { isDragging ->
                            Surface(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), shape = RoundedCornerShape(8.dp), shadowElevation = if (isDragging) 8.dp else 0.dp, color = if (isDragging) Color(0xFFF0F0F0) else Color.White, border = BorderStroke(1.dp, Color(0xFFE0E0E0))) {
                                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { AppText(item, fontWeight = FontWeight.Medium); IconButton(onClick = {}, modifier = Modifier.draggableHandle()) { Icon(Icons.Default.Menu, contentDescription = "拖动排序", tint = Color.Gray) } }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun ManualScrapeDialog(series: MediaSeries, viewModel: VideoScraperViewModel, onDismiss: () -> Unit) {
    var searchKeyword by remember { mutableStateOf(series.title) }
    var categoryInput by remember { mutableStateOf(series.category) }
    // 名称框仍显示完整标题（含「第一季」），但真正发给 TMDB 的是剥掉季标记/年份/画质的核心名
    val searchQuery = remember(searchKeyword) { VideoSeasonTitle.queryOf(searchKeyword) }

    var currentStep by remember { mutableIntStateOf(0) }
    var searchResults by remember { mutableStateOf<List<TmdbSearchResult>?>(null) }
    var selectedResult by remember { mutableStateOf<TmdbSearchResult?>(null) }

    var posterList by remember { mutableStateOf<List<String>>(emptyList()) }
    var backdropList by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedPoster by remember { mutableStateOf<String?>(null) }
    var selectedBackdrop by remember { mutableStateOf<String?>(null) }

    var isLoadingImages by remember { mutableStateOf(false) }
    var selectedSeason by remember { mutableStateOf<Int?>(null) }

    var showSeasonPicker by remember { mutableStateOf(false) }
    var fetchedSeasons by remember { mutableStateOf<List<Int>>(emptyList()) }

    fun loadImagesAndProceed(result: TmdbSearchResult) {
        isLoadingImages = true
        viewModel.fetchTmdbImages(result.id, result.mediaType) { posters, backdrops ->
            posterList = posters
            backdropList = backdrops
            selectedPoster = result.posterUrl ?: posters.firstOrNull()
            selectedBackdrop = result.backdropUrl ?: backdrops.firstOrNull()
            isLoadingImages = false
            currentStep = 1
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth(0.92f).heightIn(max = 750.dp)) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(modifier = Modifier.fillMaxWidth().padding(20.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    AppText(text = if (currentStep == 0) "编辑信息" else "选择封面与背景", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = "关闭") }
                }

                AnimatedContent(targetState = currentStep, label = "step_transition") { step ->
                    if (step == 0) {
                        Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 12.dp)) {
                                AppText("分类：", modifier = Modifier.width(50.dp))
                                OutlinedTextField(value = categoryInput, onValueChange = { categoryInput = it }, modifier = Modifier.weight(1f), placeholder = { AppText("如：动漫、电影") }, singleLine = true)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 16.dp)) {
                                AppText("名称：", modifier = Modifier.width(50.dp))
                                OutlinedTextField(value = searchKeyword, onValueChange = { searchKeyword = it }, modifier = Modifier.weight(1f), singleLine = true)
                                Button(
                                    onClick = { viewModel.searchTmdbManually(searchQuery.ifBlank { searchKeyword }) { searchResults = it } },
                                    modifier = Modifier.padding(start = 8.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF333333))
                                ) { AppText("搜索", color = Color.White) }
                            }
                            if (searchQuery.isNotBlank() && searchQuery != searchKeyword.trim()) {
                                AppText(
                                    text = "将搜索：$searchQuery",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.Gray,
                                    modifier = Modifier.padding(start = 50.dp, bottom = 8.dp)
                                )
                            }
                            HorizontalDivider(modifier = Modifier.padding(bottom = 12.dp))

                            if (searchResults == null) {
                                Box(modifier = Modifier.fillMaxWidth().weight(1f).padding(32.dp), contentAlignment = Alignment.Center) { AppText("输入名称并点击搜索", color = Color.Gray) }
                            } else if (searchResults!!.isEmpty()) {
                                Box(modifier = Modifier.fillMaxWidth().weight(1f).padding(32.dp), contentAlignment = Alignment.Center) { AppText("未找到相关影视，请修改名称", color = Color.Red) }
                            } else {
                                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(searchResults!!) { result ->
                                        Card(
                                            modifier = Modifier.fillMaxWidth().clickable {
                                                selectedResult = result
                                                selectedSeason = null

                                                if (result.mediaType == "tv") {
                                                    isLoadingImages = true
                                                    viewModel.fetchSeriesSeasons(result.id) { seasons ->
                                                        isLoadingImages = false
                                                        fetchedSeasons = seasons

                                                        if (seasons.size > 1) {
                                                            showSeasonPicker = true
                                                        } else {
                                                            selectedSeason = seasons.firstOrNull() ?: 1
                                                            loadImagesAndProceed(result)
                                                        }
                                                    }
                                                } else {
                                                    selectedSeason = null
                                                    loadImagesAndProceed(result)
                                                }
                                            },
                                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                        ) {
                                            Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                                AsyncImage(imageLoader = VideoImageCache.imageLoader, model = result.posterUrl, contentDescription = null, modifier = Modifier.size(60.dp, 90.dp).clip(RoundedCornerShape(8.dp)).background(Color.LightGray), contentScale = ContentScale.Crop)
                                                Column(modifier = Modifier.padding(start = 16.dp).weight(1f)) {
                                                    AppText(text = result.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                                    AppText(text = "${result.year} | ${if (result.mediaType == "movie") "电影" else "剧集"}", style = MaterialTheme.typography.bodyMedium, color = Color.Gray)
                                                }
                                                Icon(Icons.Default.KeyboardArrowRight, null, tint = Color.Gray)
                                            }
                                        }
                                    }
                                }
                            }
                            OutlinedButton(onClick = { viewModel.applyManualScrape(series.id, null, categoryInput, searchKeyword); onDismiss() }, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)) { AppText("仅保存名称和分类") }
                        }
                    } else {
                        val result = selectedResult
                        if (isLoadingImages) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        } else if (result != null) {
                            Column(modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
                                AppText("已选择版本：${result.title} (${result.year})", fontWeight = FontWeight.Medium, color = Color(0xFF333333))
                                Spacer(modifier = Modifier.height(16.dp))

                                AppText("竖屏海报 (列表封面)", style = MaterialTheme.typography.titleSmall, color = Color.Gray)
                                LazyRow(modifier = Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(posterList) { url ->
                                        val isSelected = url == selectedPoster
                                        Box(
                                            modifier = Modifier
                                                .size(90.dp, 135.dp)
                                                .shadow(if (isSelected) 12.dp else 0.dp, RoundedCornerShape(8.dp))
                                                .clip(RoundedCornerShape(8.dp))
                                                .border(if (isSelected) 3.dp else 0.dp, Color(0xFF333333), RoundedCornerShape(8.dp))
                                                .clickable { selectedPoster = url }
                                        ) {
                                            AsyncImage(imageLoader = VideoImageCache.imageLoader, model = url, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                            if (isSelected) {
                                                Box(
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .padding(6.dp)
                                                        .size(22.dp)
                                                        .background(Color(0xFF333333), CircleShape)
                                                        .border(1.5.dp, Color.White, CircleShape),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                                                }
                                            }
                                        }
                                    }
                                    if (posterList.isEmpty()) { item { AppText("无海报", color = Color.Gray, fontSize = 12.sp) } }
                                }

                                Spacer(modifier = Modifier.height(16.dp))

                                AppText("横屏背景图 (详情页顶部)", style = MaterialTheme.typography.titleSmall, color = Color.Gray)
                                LazyRow(modifier = Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(backdropList) { url ->
                                        val isSelected = url == selectedBackdrop
                                        Box(
                                            modifier = Modifier
                                                .size(160.dp, 90.dp)
                                                .shadow(if (isSelected) 12.dp else 0.dp, RoundedCornerShape(8.dp))
                                                .clip(RoundedCornerShape(8.dp))
                                                .border(if (isSelected) 3.dp else 0.dp, Color(0xFF333333), RoundedCornerShape(8.dp))
                                                .clickable { selectedBackdrop = url }
                                        ) {
                                            AsyncImage(imageLoader = VideoImageCache.imageLoader, model = url, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                            if (isSelected) {
                                                Box(
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .padding(6.dp)
                                                        .size(22.dp)
                                                        .background(Color(0xFF333333), CircleShape)
                                                        .border(1.5.dp, Color.White, CircleShape),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                                                }
                                            }
                                        }
                                    }
                                    if (backdropList.isEmpty()) { item { AppText("无背景图", color = Color.Gray, fontSize = 12.sp) } }
                                }

                                Spacer(modifier = Modifier.weight(1f))

                                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                    OutlinedButton(onClick = { currentStep = 0 }) { AppText("上一步") }
                                    Button(
                                        onClick = {
                                            viewModel.applyManualScrape(
                                                series.id,
                                                result,
                                                categoryInput,
                                                result.title,
                                                customPoster = selectedPoster,
                                                customBackdrop = selectedBackdrop,
                                                targetSeason = selectedSeason
                                            )
                                            onDismiss()
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF333333))
                                    ) { AppText("确认保存并更新剧集", color = Color.White) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSeasonPicker && selectedResult != null) {
        AlertDialog(
            onDismissRequest = { showSeasonPicker = false },
            title = { AppText("选择季数", fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp)) {
                    items(fetchedSeasons) { season ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedSeason = season
                                    showSeasonPicker = false
                                    loadImagesAndProceed(selectedResult!!)
                                }
                                .padding(vertical = 12.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AppText("第 $season 季", fontSize = 16.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSeasonPicker = false }) { AppText("取消", color = Color.Gray) }
            }
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebLoginView(onLoginSuccess: (String) -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var reloadTrigger by remember { mutableIntStateOf(0) }
    var loadingProgress by remember { mutableFloatStateOf(0f) }
    DisposableEffect(Unit) { onDispose { webViewRef?.destroy(); webViewRef = null } }
    Column(modifier = Modifier.fillMaxSize()) {
        Row(modifier = Modifier.fillMaxWidth().background(Color(0xFFF5F5F5)).padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onCancel) { AppText("取消", color = Color.Gray) }
            AppText("夸克扫码/账号登录", fontWeight = FontWeight.Bold)
            Row {
                TextButton(onClick = { CookieManager.getInstance().removeAllCookies(null); CookieManager.getInstance().flush(); reloadTrigger++ }) { AppText("清空缓存", color = Color.Red) }
                TextButton(onClick = { val cookie = CookieManager.getInstance().getCookie("https://pan.quark.cn/"); if (!cookie.isNullOrBlank() && cookie.contains("__uid=")) onLoginSuccess(cookie) else Toast.makeText(context, "尚未检测到有效登录，请完成扫码或授权", Toast.LENGTH_SHORT).show() }) { AppText("完成登录", color = Color(0xFF333333)) }
            }
        }
        if (loadingProgress < 1f) LinearProgressIndicator(progress = { loadingProgress }, modifier = Modifier.fillMaxWidth().height(2.dp))
        AndroidView(modifier = Modifier.weight(1f).fillMaxWidth(), factory = { ctx ->
            WebView(ctx).apply {
                webViewRef = this
                settings.apply {
                    javaScriptEnabled = true; domStorageEnabled = true; databaseEnabled = true; useWideViewPort = true; loadWithOverviewMode = true; setSupportZoom(true); builtInZoomControls = true; displayZoomControls = false
                    userAgentString = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                }
                CookieManager.getInstance().setAcceptCookie(true); CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                webChromeClient = object : WebChromeClient() { override fun onProgressChanged(view: WebView?, newProgress: Int) { loadingProgress = newProgress / 100f } }
                webViewClient = object : WebViewClient() { override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean { val url = request?.url.toString(); if (!url.startsWith("http://") && !url.startsWith("https://")) { Toast.makeText(context, "已拦截外部跳转，请在当前页面完成登录", Toast.LENGTH_SHORT).show(); return true }; return false } }
                loadUrl("https://pan.quark.cn/")
            }
        }, update = { webView -> if (reloadTrigger > 0) { webView.clearHistory(); webView.clearCache(true); webView.loadUrl("https://pan.quark.cn/"); reloadTrigger = 0 } })
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun InternalVideoPlayer(url: String, title: String, cookie: String, series: MediaSeries, currentFile: QuarkFile, viewModel: VideoScraperViewModel, onBack: () -> Unit) {
    val context = LocalContext.current

    // 播放界面期间不弹备份提示；离开播放页时立即推送（此刻进度已定型）
    DisposableEffect(Unit) {
        val appContext = context.applicationContext
        BackupToastGate.enter()
        onDispose {
            BackupToastGate.exit()
            Backup.backupNow(appContext)
        }
    }
    val activity = context.findActivity()
    val view = LocalView.current
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val videoSettingsRepository = koinInject<VideoSettingsRepository>()
    val proxyServer = koinInject<LocalProxyServer>()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val latestSeries = uiState.seriesList.find { it.id == series.id || it.title == series.title } ?: series
    // 播放监听器是长效的（DisposableEffect(exoPlayer)），里面要读「当前这一集」的最新值，不能捕获旧值
    val currentFileState = rememberUpdatedState(uiState.currentPlayFile)

    // 触觉反馈（震动）
    val haptic = LocalHapticFeedback.current

    // 防抖状态
    var hasVibratedBrightnessMin by remember { mutableStateOf(false) }
    var hasVibratedBrightnessMax by remember { mutableStateOf(false) }
    var hasVibratedVolumeMin by remember { mutableStateOf(false) }
    var hasVibratedVolumeMax by remember { mutableStateOf(false) }

    // 独立 UI 状态，防止退出动画期间数值跳变
    var brightnessDisplayValue by remember { mutableFloatStateOf(0f) }
    var volumeDisplayValue by remember { mutableFloatStateOf(0f) }

    val sortedVideos = remember(latestSeries.videos) {
        latestSeries.videos.sortedWith(
            compareBy<QuarkFile> { viewModel.extractEpisodeNumber(it.name, it.parsedInfo?.episode) }
                .thenBy { it.name }
        )
    }
    // 片尾轮询 / 播放器回调都是长生命周期，必须读「最新值」，不能读创建时捕获的集和列表
    val sortedVideosState = rememberUpdatedState(sortedVideos)
    val latestSeriesState = rememberUpdatedState(latestSeries)
    val pendingFidState = rememberUpdatedState(uiState.pendingPlayFid)

    val isInMultiWindowMode = remember { activity?.isInMultiWindowMode == true }
    DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }

    // 一起看：房主在播的这一刻，若加入端索要当前集直链（对方本地缺这一集），
    // 把本机正在用的直链点对点回给他。只回正在播的这一集，且只在对方已同意时才算数（会话层已校验）。
    val partyStateForLink by io.legado.app.help.watchparty.WatchPartySession.state.collectAsStateWithLifecycle()
    LaunchedEffect(partyStateForLink.linkRequest, url, currentFile.fid) {
        val req = partyStateForLink.linkRequest ?: return@LaunchedEffect
        if (!partyStateForLink.isHost) return@LaunchedEffect
        if (req.fid != currentFile.fid || url.isBlank()) return@LaunchedEffect
        // 本地文件不能当直链发给别人（对面手机上没有这个文件）
        if (url.startsWith("file://")) return@LaunchedEffect
        val sizeForPeer = if (currentFile.size > 0L) currentFile.size
        else (probedSizes[currentFile.fid] ?: 0L)
        io.legado.app.help.watchparty.WatchPartySession.respondLink(req.userId, req.fid, url, sizeForPeer)
    }

    val dynamicTitle = remember(latestSeries, currentFile) {
        val parsedInfo = currentFile.parsedInfo ?: io.legado.app.utils.VideoFileNameParser.parse(currentFile.name)
        val epNum = viewModel.extractEpisodeNumber(currentFile.name, parsedInfo.episode).takeIf { it > 0 }
        val season = parsedInfo.season ?: 1
        if (epNum != null && latestSeries.category != "电影") {
            val tmdbEpTitle = resolveEpisodeTitleOf(latestSeries, season, epNum)

            val cleanBaseTitle = latestSeries.title.replace(Regex("\\s*第\\s*\\d+\\s*集.*$"), "").trim().ifBlank { latestSeries.title }
            val cleanTmdbTitle = tmdbEpTitle?.replace(Regex("^\\s*第\\s*\\d+\\s*集\\s*"), "")?.trim()

            if (!cleanTmdbTitle.isNullOrBlank()) "$cleanBaseTitle 第${epNum}集 $cleanTmdbTitle" else "$cleanBaseTitle 第${epNum}集"
        } else latestSeries.title
    }

    val mediaArtworkUrl = latestSeries.posterUrl?.takeIf { it.isNotBlank() }
        ?: latestSeries.backdropUrl?.takeIf { it.isNotBlank() }
    var mediaArtworkBytes by remember(currentFile.fid, mediaArtworkUrl) {
        mutableStateOf<ByteArray?>(null)
    }
    LaunchedEffect(currentFile.fid, mediaArtworkUrl) {
        if (mediaArtworkUrl.isNullOrBlank()) {
            mediaArtworkBytes = null
            return@LaunchedEffect
        }
        mediaArtworkBytes = withContext(Dispatchers.IO) {
            runCatching {
                val result = VideoImageCache.imageLoader.execute(
                    ImageRequest.Builder(context)
                        .data(mediaArtworkUrl)
                        .allowHardware(false)
                        .size(MEDIA_ARTWORK_SIZE_PX, MEDIA_ARTWORK_SIZE_PX)
                        .build()
                )
                val bitmap = result.image?.toBitmap() ?: return@runCatching null
                ByteArrayOutputStream().use { output ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, MEDIA_ARTWORK_JPEG_QUALITY, output)
                    output.toByteArray()
                }
            }.getOrNull()
        }
    }

    // 一起看广播里只带「剧名 + 第几集」，不要把网盘里随便命名的文件名甩给对方
    val partyEpisodeLabel = remember(latestSeries.title, latestSeries.category, currentFile.name) {
        val parsed = currentFile.parsedInfo ?: io.legado.app.utils.VideoFileNameParser.parse(currentFile.name)
        val epNum = viewModel.extractEpisodeNumber(currentFile.name, parsed.episode).takeIf { it > 0 }
        when {
            latestSeries.category == "电影" ||
                latestSeries.title.contains("剧场版") ||
                currentFile.name.contains("剧场版") -> ""
            epNum != null -> "第${epNum}集"
            else -> ""
        }
    }

    // 集标题（如「舍哥儿」）：跟着 show 一起发给加入端，否则对方左上角只能显示「剧名 第2集」
    val partyEpisodeTitle = remember(latestSeries, currentFile) {
        val parsed = currentFile.parsedInfo ?: io.legado.app.utils.VideoFileNameParser.parse(currentFile.name)
        val epNum = viewModel.extractEpisodeNumber(currentFile.name, parsed.episode).takeIf { it > 0 }
        val season = parsed.season ?: 1
        if (latestSeries.category == "电影" || epNum == null) ""
        else resolveEpisodeTitleOf(latestSeries, season, epNum)
            ?.replace(Regex("^\\s*第\\s*\\d+\\s*集\\s*"), "")
            ?.trim()
            .orEmpty()
    }

    val isInPip = remember { mutableStateOf(activity?.isInPictureInPictureMode == true) }
    val lifecycleOwner = LocalLifecycleOwner.current
    var errorDialogMsg by remember { mutableStateOf<String?>(null) }
    var isLocked by remember { mutableStateOf(false) }
    val currentIsLocked by rememberUpdatedState(isLocked)
    var currentSystemTime by remember { mutableStateOf("") }
    var hasRequestedLandscape = remember { false }

    var isLongPressing by remember { mutableStateOf(false) }
    var showLongPressText by remember { mutableStateOf(true) } // 🌟 控制长按提示短暂显示后自动淡出
    var playerToastMessage by remember { mutableStateOf<String?>(null) }
    // 网络类播放错误：不再弹“播放失败详情”大弹窗，只在画面顶部留一个小条，点一下重连
    var netRetryTip by remember { mutableStateOf(false) }
    // 一起看的两句提示（「张三」已退出房间 / 房主已离开，房间已结束）：单独一份，固定 2 秒消失
    var partyNoticeMessage by remember { mutableStateOf<String?>(null) }
    // 移动网络提醒：仅在线播放且首帧就绪后出现；本地 file:// 播放不提示。
    var cellularNotice by remember(currentFile.fid) { mutableStateOf<String?>(null) }

    var lastCenterMessage by remember { mutableStateOf<String?>(null) }
    val currentCenterMessage = when {
        isLongPressing && showLongPressText -> "2.0x快进中"
        partyNoticeMessage != null -> partyNoticeMessage
        playerToastMessage != null -> playerToastMessage
        cellularNotice != null -> cellularNotice
        else -> null
    }

    LaunchedEffect(currentCenterMessage) {
        if (currentCenterMessage != null) {
            lastCenterMessage = currentCenterMessage
        }
    }

    // 🌟 长按提示只做"轻提示"：约 0.8 秒后淡出，不遮挡画面、不用等 2 秒
    LaunchedEffect(isLongPressing, showLongPressText) {
        if (isLongPressing && showLongPressText) {
            delay(800)
            showLongPressText = false
        }
    }

    LaunchedEffect(playerToastMessage) {
        if (playerToastMessage != null) {
            delay(2500)
            playerToastMessage = null
        }
    }

    LaunchedEffect(cellularNotice, currentFile.fid) {
        if (cellularNotice != null) {
            delay(2500)
            cellularNotice = null
        }
    }

    LaunchedEffect(partyNoticeMessage) {
        if (partyNoticeMessage != null) {
            delay(2000)
            partyNoticeMessage = null
        }
    }

    LaunchedEffect(Unit) {
        if (!hasRequestedLandscape && !isInMultiWindowMode && activity?.isInPictureInPictureMode != true) { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE; hasRequestedLandscape = true }
        while (true) { currentSystemTime = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()); delay(1000) }
    }

    LaunchedEffect(isLandscape, isInPip.value, isInMultiWindowMode) {
        if (view.isInEditMode || isInPip.value || isInMultiWindowMode) return@LaunchedEffect
        val window = (view.parent as? DialogWindowProvider)?.window ?: activity?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            if (isLandscape) { WindowCompat.setDecorFitsSystemWindows(window, false); controller.hide(WindowInsetsCompat.Type.systemBars()); controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE }
            else { WindowCompat.setDecorFitsSystemWindows(window, true); controller.show(WindowInsetsCompat.Type.systemBars()) }
        }
    }

    val originalBrightness = remember { activity?.window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
    // 自动亮度时 window.screenBrightness 是 -1，不能把它误当成 0% 或写死成 50%。
    // 这里只读取系统亮度滑块作为本次手势的起点；不会写系统设置，退出播放器仍恢复原窗口值。
    val systemBrightness01 = remember(activity) {
        activity?.let {
            runCatching {
                android.provider.Settings.System.getInt(
                    it.contentResolver,
                    android.provider.Settings.System.SCREEN_BRIGHTNESS
                ) / 255f
            }.getOrNull()
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            if (!isInMultiWindowMode) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            activity?.window?.let { window -> WindowCompat.setDecorFitsSystemWindows(window, true); val controller = WindowCompat.getInsetsController(window, window.decorView); controller.show(WindowInsetsCompat.Type.systemBars()); window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE; window.decorView.requestApplyInsets() }
            activity?.window?.let { val params = it.attributes; params.screenBrightness = originalBrightness; it.attributes = params }
        }
    }

    // 界面的播放/暂停状态以 playWhenReady（用户的真实意图）为准，不用 isPlaying。
    // 缓冲期 isPlaying 本来就是 false，旧版初值又写死 true，加载中点暂停会执行成 pause，
    // 之后因为 isPlaying 仍为 false 永远只能走 pause → 图标不切回、双击/拖进度都救不回来。
    var isPlaying by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(true) }
    // 本集至少成功播过一次（首帧就绪）。用来区分「本来在播、突然卡住」和「第一次打开正在加载」
    var hasReadyOnce by remember { mutableStateOf(false) }
    // 一起看
    val partyState by WatchPartySession.state.collectAsState()
    var showPartyPanel by remember { mutableStateOf(false) }

    // 卡缓冲兜底：播到一半突然断网时，本地代理会把连接一直挂着不返回，ExoPlayer 停在 BUFFERING
    // 既不报错也不推进，用户只看到“正在加载中”一直转。超过 30 秒仍没动就按网络异常处理，
    // 出顶部小条（点一下整条重连），不弹任何窗。
    LaunchedEffect(isBuffering, hasReadyOnce) {
        if (!isBuffering || !hasReadyOnce) return@LaunchedEffect
        var waited = 0L
        while (waited < 30_000L) {
            delay(5_000L)
            waited += 5_000L
            if (!isBuffering) return@LaunchedEffect
        }
        if (isBuffering) {
            netRetryTip = true
            android.util.Log.d("Video", "缓冲卡住超过 30 秒，转网络异常小提示")
        }
    }

    // 在线播放使用移动数据时给一次轻提示；本地 file:// 缓存不提示。
    // 监听默认网络变化，Wi-Fi 播放中途切到蜂窝网络时再提示一次。
    val isLocalPlayback = url.startsWith("file:")
    DisposableEffect(currentFile.fid, hasReadyOnce, isLocalPlayback, context) {
        if (!hasReadyOnce || isLocalPlayback) {
            onDispose { }
        } else {
            val connectivityManager =
                context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

            fun isCellularActive(): Boolean {
                val caps = connectivityManager
                    ?.getNetworkCapabilities(connectivityManager.activeNetwork)
                    ?: return false
                return caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                    !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            }

            var lastCellular = isCellularActive()
            android.util.Log.d(
                "PlaybackNetwork",
                "monitor start fid=${currentFile.fid.take(8)} cellular=$lastCellular"
            )
            if (lastCellular) {
                cellularNotice = CELLULAR_PLAYBACK_HINT
                android.util.Log.d(
                    "PlaybackNetwork",
                    "cellular playback notice fid=${currentFile.fid.take(8)}"
                )
            }

            val networkCallback = object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    val cellular = isCellularActive()
                    if (cellular && !lastCellular) {
                        cellularNotice = CELLULAR_PLAYBACK_HINT
                        android.util.Log.d(
                            "PlaybackNetwork",
                            "wifi_to_cellular notice fid=${currentFile.fid.take(8)}"
                        )
                    }
                    lastCellular = cellular
                }

                override fun onLost(network: Network) {
                    lastCellular = isCellularActive()
                }
            }

            runCatching {
                connectivityManager?.registerDefaultNetworkCallback(networkCallback)
            }.onFailure {
                android.util.Log.w("PlaybackNetwork", "register callback failed", it)
            }

            onDispose {
                runCatching { connectivityManager?.unregisterNetworkCallback(networkCallback) }
            }
        }
    }

    // 播放页不再显示任何一起看状态条，连接/重连/出错统一在「一起看」面板里看
    // 一起看双向同步：本地操作时间 / 远端应用时间 / 最近一次跨集切换时间，用于防回环与防对切
    var lastLocalActionAt by remember { mutableLongStateOf(0L) }
    var lastAppliedRemoteAt by remember { mutableLongStateOf(0L) }
    // 一起看：上一帧的播放状态，用来区分「真的变了」还是「刚连上房间」，避免加入端一进门就把自己的进度推给房主
    var prevPartyFid by remember { mutableStateOf<String?>(null) }
    var prevPartyPlaying by remember { mutableStateOf<Boolean?>(null) }
    var prevPartySpeed by remember { mutableStateOf<Float?>(null) }
    var prevPartyActive by remember { mutableStateOf<Boolean?>(null) }
    var currentPosition by remember { mutableLongStateOf(0L) }
    // 拖动进度条那一刻是否在播：seek 会触发缓冲，isPlaying 会短暂变 false，
    // 如果这时按 isPlaying 上报，对端会收到 paused=true 跟着暂停（用户反馈的「我拉进度对方停了」）
    var seekWasPlaying by remember { mutableStateOf(false) }
    // 刚 seek 完的那一两秒，playbackState 会因为重新缓冲短暂变成「不在播」，
    // 这时如果按实际状态广播，对端会收到 paused=true 抖一下（用户反馈的「拉进度对方暂停」）
    var lastSeekAt by remember { mutableLongStateOf(0L) }
    var bufferedPosition by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var resolution by remember { mutableStateOf("") }
    // 预读线程档位：全自动。先用文件名猜一个（起播第一时间就要用），
    // 等 ExoPlayer 报出真实画面高度后再按实际分辨率校正一次（不重起播，只换排产窗口）。
    // resolveThreads 的第一个参数固定传 0：老 prefs 里的历史手值（如 6）不再参与计算。
    var autoThreads by remember(currentFile.fid) {
        mutableIntStateOf(io.legado.app.ui.main.video.proxy.VideoDownloadManager.resolveThreads(0, currentFile.name))
    }
    var networkSpeed by remember { mutableStateOf("0 KB/s") }
    var showControls by remember { mutableStateOf(true) }
    var showUnlockIcon by remember { mutableStateOf(false) }
    // 🌟 倍速从本地记忆恢复：切集、退出重进都保持用户上次的选择
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var showSpeedMenu by remember { mutableStateOf(false) }
    var showSettingsPanel by remember { mutableStateOf(false) }
    var showEpisodeDrawer by remember { mutableStateOf(false) }
    var gestureType by remember { mutableStateOf("") }
    var gestureValue by remember { mutableFloatStateOf(0f) }
    var isDraggingSeekBar by remember { mutableStateOf(false) }
    var dragStartPosition by remember { mutableLongStateOf(0L) }
    var seekDeltaMillis by remember { mutableLongStateOf(0L) }
    var seekMessage by remember { mutableStateOf<String?>(null) }
    // 淡出期间要显示的文案快照：seekMessage 一置 null，若直接读它，文字会当场变空串，
    // 只剩内边距撑出的一个小黑块在淡出（实测就是"闪一下小方块"）。存一份，和顶部提示同一套做法。
    var lastSeekMessage by remember { mutableStateOf<String?>(null) }
    // 提示计时用的自增 token：文案没变也要重新计时（否则第二下双击可能不显示/提前消失）
    var seekMessageToken by remember { mutableLongStateOf(0L) }
    // 双击快进/快退的提示文案累加：实际每次仍跳 10 秒，连续点只让"已快进 N 秒"的数字往上走
    var seekMsgAccumSec by remember { mutableLongStateOf(0L) }
    var seekMsgDir by remember { mutableIntStateOf(0) }
    var seekMsgAt by remember { mutableLongStateOf(0L) }

    val season = currentFile.parsedInfo?.season ?: 1
    val episodeNumber = remember(currentFile.name, currentFile.parsedInfo) {
        viewModel.extractEpisodeNumber(currentFile.name, currentFile.parsedInfo?.episode).takeIf { it > 0 }
    }
    // 每集起播时清一次代理缓存：只留当前这一集，之前看过的全删（用户 2026-11-30 定稿）
    // 稍等一下再删，让上一集的播放器/代理先把文件释放掉，避免删正在读的文件
    LaunchedEffect(currentFile.fid) {
        kotlinx.coroutines.delay(1000)
        runCatching {
            VideoCacheManager.onEpisodeStarted(
                context = context,
                currentFid = currentFile.fid,
            )
        }
    }
    // 片头/片尾状态对象「一生只建一次」，绝不随换集替换。
    // 播放器监听器和 1 秒轮询都是长生命周期协程，它们在第一次组合时就捕获了当时的 State 引用；
    // 以前这里写成 remember(currentFile.fid)，换集后拿到的是新对象，长生命周期读者却还在读旧对象——
    // 于是出现「界面没显示片头却在跳片头」「刚设了片尾却不跳」这类三处读不同值的怪事。
    // 现在改用稳定对象 + 换集时显式重置，读的地方永远读同一份。
    val introEndMsState = remember { mutableLongStateOf(0L) }
    val outroStartMsState = remember { mutableLongStateOf(0L) }
    var introEndMs by introEndMsState
    var outroStartMs by outroStartMsState
    val introSkipDoneForState = remember { mutableStateOf<String?>(null) }
    var introSkipDoneFor by introSkipDoneForState

    fun reloadIntroOutro() {
        // 唯一来源：这一季的手动设置，同一部剧同一季所有集共用一套，不同季/不同剧互不影响。
        // 没有记录就是 0（不跳），不再有自动识别/旧季级秒数之类的第二来源。
        val seasonRule = viewModel.getSeasonIntroOutro(latestSeries.title, season)
        introEndMs = seasonRule?.introEndMs ?: 0L
        outroStartMs = seasonRule?.outroStartMs ?: 0L
        if (io.legado.app.BuildConfig.TEST_HOOKS) {
            android.util.Log.d(
                "VDiag",
                "introOutro reload title=${latestSeries.title} S$season fid=${currentFile.fid.take(8)} " +
                    "intro=$introEndMs outro=$outroStartMs dur=$duration"
            )
        }
    }
    LaunchedEffect(currentFile.fid, latestSeries.title, season) {
        // 换集先归零，别让上一集的值在新集起播前短暂生效
        introEndMs = 0L
        outroStartMs = 0L
        introSkipDoneFor = null
        reloadIntroOutro()
    }
    LaunchedEffect(duration, currentFile.fid) { if (duration > 0L) reloadIntroOutro() }

    // 自动跳集的三块状态都按「集」记，不按直链记：
    // loadedFid = 播放器真正装载的集；advancedFid = 已经为哪一集推进过；warnedFid = 已经为哪一集弹过片尾提示
    var loadedFid by remember { mutableStateOf<String?>(null) }
    var advancedFid by remember { mutableStateOf<String?>(null) }
    var warnedFid by remember { mutableStateOf<String?>(null) }
    // 每次装载后第一次 READY 要检查「是不是从片尾起播」：是就回到 0，别一开播就跳下一集
    var awaitingFirstReady by remember { mutableStateOf(false) }
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var hasRestoredProgress by remember { mutableStateOf(false) }
    var entryTime by remember { mutableLongStateOf(0L) }
    var audioTracks by remember { mutableStateOf<List<Tracks.Group>>(emptyList()) }
    var textTracks by remember { mutableStateOf<List<Tracks.Group>>(emptyList()) }
    // 用户手动点过音轨后，本集内不再自动改回（换集/换片才重新按设备能力判定）
    var userPickedAudio by remember { mutableStateOf(false) }
    var autoAudioFid by remember { mutableStateOf("") }
    // 这台设备最终能出几个声道：≥6 才默认给环绕轨，否则默认给立体声轨
    val outputChannelLimit = remember { resolveOutputChannelLimit(context) }
    var trackSelectionVersion by remember { mutableIntStateOf(0) }
    val episodeListState = rememberLazyListState()

    LaunchedEffect(Unit) {
        var lastRxBytes = TrafficStats.getUidRxBytes(Process.myUid())
        while (true) {
            delay(1000)
            val currentRxBytes = TrafficStats.getUidRxBytes(Process.myUid())
            val delta = currentRxBytes - lastRxBytes
            lastRxBytes = currentRxBytes
            networkSpeed = if (delta > 1024 * 1024) String.format(Locale.getDefault(), "%.1f MB/s", delta / (1024f * 1024f)) else String.format(Locale.getDefault(), "%d KB/s", delta / 1024)
        }
    }

    // 响度匹配：常开，不提供关闭开关（阶段二定稿）。
    // 目标 -15 LUFS；只在片源偏轻时补，下限锁 0 绝不衰减；上限 +8dB；峰值护栏 -1dBFS。
    // 片源本来就够响时走 unity 直通，一个字节都不改。
    val loudnessProcessor = remember {
        LoudnessGainProcessor().apply { applyInitialLevel(LoudnessGainProcessor.LEVEL_ADAPT, 0) }
    }

    val exoPlayer = remember {
        val renderersFactory = buildVideoRenderersFactory(
            context,
            loudnessProcessor
        )

        // 🌟 修复 OOM：强制限制缓冲区上限为 96MB，防止高码率视频撑爆内存（时间优先）
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                5_000,   // minBufferMs: 5秒
                30_000,  // maxBufferMs: 30秒
                1_500,   // bufferForPlaybackMs: 1.5秒
                3_000    // bufferForPlaybackAfterRebufferMs: 3秒
            )
            .setTargetBufferBytes(96 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(true) // 🌟 防止“字节否决”导致卡死
            .build()

        ExoPlayer.Builder(context, renderersFactory)
            .setAudioAttributes(buildVideoAudioAttributes(), false)
            .setLoadControl(loadControl)
            .build()
            .apply {
                playWhenReady = true
                setWakeMode(androidx.media3.common.C.WAKE_MODE_NETWORK)
            }
    }

    val mediaSession = remember { MediaSession.Builder(context, exoPlayer).build() }
    DisposableEffect(mediaSession) { onDispose { mediaSession.release() } }

    LaunchedEffect(dynamicTitle, mediaArtworkUrl, mediaArtworkBytes, loadedFid) {
        if (loadedFid != currentFile.fid) return@LaunchedEffect
        val currentItem = exoPlayer.currentMediaItem ?: return@LaunchedEffect
        val metadata = buildVideoMediaMetadata(
            title = dynamicTitle,
            artworkUrl = mediaArtworkUrl,
            artworkBytes = mediaArtworkBytes
        )
        exoPlayer.replaceMediaItem(
            exoPlayer.currentMediaItemIndex,
            currentItem.buildUpon().setMediaMetadata(metadata).build()
        )
    }

    // 509 蓝牙音频断续诊断（tag=BtAudioDiag）：
    // 只注册监听并输出日志，不请求音频焦点、不暂停播放、不改音频属性/路由，避免影响既有行为。
    // hooktest/debug 包保留日志；正式 release 的 proguard-log-strip 会移除 android.util.Log 调用。
    DisposableEffect(exoPlayer, context) {
        val tag = "BtAudioDiag"
        val a2dpActiveDeviceAction = "android.bluetooth.a2dp.profile.action.ACTIVE_DEVICE_CHANGED"
        val audioManager = context.getSystemService(android.content.Context.AUDIO_SERVICE) as? android.media.AudioManager

        fun routeSnapshot(): String = try {
            val outputs = audioManager
                ?.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)
                ?.filter { it.isSink }
                ?.joinToString(separator = "|") { d ->
                    "type=${d.type},name=${d.productName},ch=${d.channelCounts?.joinToString("/") ?: "-"}"
                }
            "mode=${audioManager?.mode} outputs=[$outputs]"
        } catch (e: Exception) {
            "routeErr=${e.javaClass.simpleName}:${e.message}"
        }

        val playerListener = object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onPlaybackStateChanged(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                state: Int
            ) {
                android.util.Log.i(
                    tag,
                    "state=$state playWhenReady=${exoPlayer.playWhenReady} isPlaying=${exoPlayer.isPlaying} pos=${exoPlayer.currentPosition} ${routeSnapshot()}"
                )
            }

            override fun onIsPlayingChanged(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                isPlaying: Boolean
            ) {
                android.util.Log.i(
                    tag,
                    "isPlaying=$isPlaying pos=${exoPlayer.currentPosition} ${routeSnapshot()}"
                )
            }

            override fun onAudioUnderrun(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                bufferSize: Int,
                bufferSizeMs: Long,
                elapsedMs: Long
            ) {
                android.util.Log.w(
                    tag,
                    "AUDIO_UNDERRUN bufferSize=$bufferSize bufferMs=${bufferSizeMs} elapsedMs=$elapsedMs pos=${exoPlayer.currentPosition}"
                )
            }

            override fun onAudioSinkError(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                audioSinkError: Exception
            ) {
                android.util.Log.e(tag, "AUDIO_SINK_ERROR pos=${exoPlayer.currentPosition}", audioSinkError)
            }
        }
        exoPlayer.addAnalyticsListener(playerListener)

        val deviceCallback = object : android.media.AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out android.media.AudioDeviceInfo>) {
                addedDevices.forEach { d ->
                    android.util.Log.i(
                        tag,
                        "DEVICE_ADDED type=${d.type} name=${d.productName} ch=${d.channelCounts?.joinToString("/") ?: "-"}"
                    )
                }
                android.util.Log.i(tag, routeSnapshot())
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out android.media.AudioDeviceInfo>) {
                removedDevices.forEach { d ->
                    android.util.Log.i(tag, "DEVICE_REMOVED type=${d.type} name=${d.productName}")
                }
                android.util.Log.i(tag, routeSnapshot())
            }
        }
        audioManager?.registerAudioDeviceCallback(deviceCallback, null)

        val noisyReceiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(ctx: android.content.Context?, intent: android.content.Intent?) {
                when (intent?.action) {
                    android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY ->
                        android.util.Log.w(tag, "BECOMING_NOISY：系统判定音频将切回扬声器（蓝牙断开/掉线）")

                    android.bluetooth.BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED -> {
                        val state = intent.getIntExtra(android.bluetooth.BluetoothA2dp.EXTRA_STATE, -1)
                        val name = runCatching {
                            @Suppress("DEPRECATION")
                            intent.getParcelableExtra<android.bluetooth.BluetoothDevice>(android.bluetooth.BluetoothDevice.EXTRA_DEVICE)?.name
                        }.getOrNull()
                        android.util.Log.i(tag, "A2DP_CONN_STATE=$state dev=$name")
                    }

                    a2dpActiveDeviceAction -> {
                        val name = runCatching {
                            @Suppress("DEPRECATION")
                            intent.getParcelableExtra<android.bluetooth.BluetoothDevice>(android.bluetooth.BluetoothDevice.EXTRA_DEVICE)?.name
                        }.getOrNull()
                        android.util.Log.i(tag, "A2DP_ACTIVE_DEVICE_CHANGED dev=$name")
                    }

                    android.media.AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED -> {
                        val sco = intent.getIntExtra(android.media.AudioManager.EXTRA_SCO_AUDIO_STATE, -1)
                        android.util.Log.i(tag, "SCO_STATE=$sco（通话/SCO 链路切换可能造成音质突变或断续）")
                    }
                }
            }
        }
        val filter = android.content.IntentFilter().apply {
            addAction(android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            addAction(android.bluetooth.BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(a2dpActiveDeviceAction)
            addAction(android.media.AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED)
        }
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(noisyReceiver, filter, android.content.Context.RECEIVER_EXPORTED)
        } else {
            context.registerReceiver(noisyReceiver, filter)
        }

        android.util.Log.i(tag, "diag registered. ${routeSnapshot()}")

        onDispose {
            runCatching { exoPlayer.removeAnalyticsListener(playerListener) }
            runCatching { audioManager?.unregisterAudioDeviceCallback(deviceCallback) }
            runCatching { context.unregisterReceiver(noisyReceiver) }
        }
    }

    // 进度落库：10 秒一次 + 关键时刻补写（暂停/退出/切集/播完/拖完松手），避免每秒写库。
    // 记住"上次写进去的是哪一集、什么位置"，同一秒的重复值直接跳过。
    var lastWrittenFid by remember { mutableStateOf("") }
    var lastWrittenPos by remember { mutableLongStateOf(0L) }
    fun saveProgressPoint(fid: String, pos: Long, force: Boolean = false) {
        if (fid.isBlank() || pos <= 0L) return
        if (!force && fid == lastWrittenFid && abs(pos - lastWrittenPos) < 1_000L) return
        lastWrittenFid = fid
        lastWrittenPos = pos
        // 验证包里打一行，正式包会被 R8 剥掉（build.gradle.kts 的假设里有配置）
        if (io.legado.app.BuildConfig.TEST_HOOKS) {
            android.util.Log.d("ProgressSave", "save fid=${fid.take(8)} pos=$pos force=$force")
        }
        viewModel.saveVideoProgress(fid, pos)
    }

    // 进度只允许写「播放器真正装载的那一集」，且位置不能越过这一集时长。
    // 这条兜住切集空窗期把旧集片尾位置写进新集的事故。
    fun saveOwnedProgress(pos: Long) {
        val target = currentFileState.value?.fid ?: return
        val durationNow = runCatching { exoPlayer.duration }.getOrDefault(0L)
        if (!AutoAdvancePolicy.shouldSaveProgress(target, loadedFid, pos, durationNow)) {
            if (io.legado.app.BuildConfig.TEST_HOOKS) {
                android.util.Log.d(
                    "VDiag",
                    "skipProgress target=${target.take(8)} loaded=${loadedFid?.take(8)} pos=$pos dur=$durationNow"
                )
            }
            return
        }
        saveProgressPoint(target, pos)
    }

    fun autoAdvanceSnapshot(partyBlocked: Boolean): AutoAdvancePolicy.State = AutoAdvancePolicy.State(
        loadedFid = loadedFid,
        uiFid = currentFileState.value?.fid,
        pendingFid = pendingFidState.value,
        orderedFids = sortedVideosState.value.map { it.fid },
        positionMs = runCatching { exoPlayer.currentPosition }.getOrDefault(0L),
        durationMs = runCatching { exoPlayer.duration }.getOrDefault(0L),
        outroStartMs = outroStartMs,
        advancedFid = advancedFid,
        warningFid = warnedFid,
        partyActive = partyBlocked,
    )

    // 片尾提示 / 片尾跳集 / 播完跳集 的唯一入口：都走这里，保证同一集只推进一次
    fun tryAutoAdvance(trigger: AutoAdvancePolicy.Trigger) {
        // 一起看：片尾提示和片尾跳一律禁用（两端会互相拽）；播完跳集只禁加入端，房主仍要推进
        val partyBlocked = when (trigger) {
            AutoAdvancePolicy.Trigger.ENDED -> partyState.active && !partyState.isHost
            else -> partyState.active
        }
        when (val decision = AutoAdvancePolicy.decide(autoAdvanceSnapshot(partyBlocked), trigger)) {
            is AutoAdvancePolicy.Decision.Advance -> {
                val next = sortedVideosState.value.firstOrNull { it.fid == decision.nextFid } ?: return
                advancedFid = loadedFid
                if (io.legado.app.BuildConfig.TEST_HOOKS) {
                    android.util.Log.d(
                        "VDiag",
                        "advance trigger=$trigger from=${loadedFid?.take(8)} to=${next.fid.take(8)} pos=${exoPlayer.currentPosition}"
                    )
                }
                viewModel.playVideo(context, latestSeriesState.value, next)
            }
            is AutoAdvancePolicy.Decision.Warn -> {
                warnedFid = loadedFid
                playerToastMessage = if (decision.isLast) "已是最新集" else "即将跳过片尾"
            }
            is AutoAdvancePolicy.Decision.NoNext -> {
                if (warnedFid == loadedFid) playerToastMessage = "已是最新集"
            }
            else -> Unit
        }
    }

    // 切集/离开播放页时补写：这里必须用"进入时快照下来的 fid"，不能等 onDispose 再读当前集
    DisposableEffect(currentFile.fid) {
        val fidAtEntry = currentFile.fid
        onDispose {
            val pos = runCatching { exoPlayer.currentPosition }.getOrDefault(0L)
            saveProgressPoint(fidAtEntry, pos)
        }
    }

    // 一起看：把本机当前播放状态立即广播出去（房主、加入端都能推）
    fun pushPartyNow(pausedOverride: Boolean? = null) {
        if (!partyState.active || !partyState.connected) return
        android.util.Log.d("WatchParty", "push sync speed=$playbackSpeed pos=${exoPlayer.currentPosition}")
        WatchPartySession.pushLocalSync(
            fid = currentFile.fid,
            episode = partyEpisodeLabel,
            positionMs = exoPlayer.currentPosition,
            paused = pausedOverride ?: !exoPlayer.isPlaying,
            speed = playbackSpeed,
            force = true,
        )
    }

    /** 用户主动操作（拖进度等）时调用：记下本地操作时间并立刻广播 */
    fun pushLocalAction(pausedOverride: Boolean? = null) {
        if (!partyState.active || !partyState.connected) return
        lastLocalActionAt = System.currentTimeMillis()
        pushPartyNow(pausedOverride)
    }

    /**
     * 播放/暂停的唯一出口：只看 playWhenReady（用户意图），不看 isPlaying。
     * 缓冲中 isPlaying 恒为 false，按它判断会把「点暂停」执行成 pause，之后又因为 isPlaying 还是 false
     * 永远只能走 pause —— 这就是「加载中点暂停后永久卡在暂停」的根因。
     */
    fun togglePlayPause() {
        if (exoPlayer.playWhenReady) exoPlayer.pause() else exoPlayer.play()
        isPlaying = exoPlayer.playWhenReady
    }

    /**
     * 房主主动拖动 / 换集之后的「两端就位再一起播」：
     * 先广播「暂停在 X 秒」，等「正在看同一集」的加入端回报已就位（真缓冲到能播 + 进度对上），
     * 再统一点播放。对方网慢时不再 8 秒强行开播——等满 30 秒弹窗问房主「继续播放 / 再等一会」。
     * 被动卡顿（播放中网速抖动）不走这里：另一端照常播，卡顿端恢复后自己追上。
     */
    val partyUiScope = rememberCoroutineScope()
    var partyStaging by remember { mutableStateOf(false) }
    var stageWaitPrompt by remember { mutableStateOf(false) }
    var stagePlayNow by remember { mutableStateOf(false) }
    var stageWaitingHint by remember { mutableStateOf(false) }
    // stage 去重：一次拖动会触发两轮（进度条手势 + 全屏手势），1.5 秒内同位置只做一次
    var lastStageAt by remember { mutableStateOf(0L) }
    var lastStagePos by remember { mutableStateOf(-3000L) }
    // 「推送给观看端」不再是弹窗询问，改成一起看面板里一个按钮（见 showPartyPanel 处的 WatchPartyDialog）

    fun stagePartyPlayback(filterFid: String = currentFile.fid) {
        if (!partyState.active || !partyState.connected || !partyState.isHost) return
        if (partyStaging) return
        val targetFid = currentFile.fid
        // filterFid 为空 = 等房间里所有在线成员（换集/换片时，对方还停在上一集，按集号筛会永远筛不到）
        if (WatchPartySession.peersNeedReady(filterFid).isEmpty()) return
        val targetPos = exoPlayer.currentPosition
        // 一次拖动会先后走「进度条手势」和「全屏手势」两条 onDragEnd，位置几乎一样 → 1.5 秒内同位置不重复 stage
        val nowTs = System.currentTimeMillis()
        if (nowTs - lastStageAt < 1500L && abs(targetPos - lastStagePos) < 3000L) return
        lastStageAt = nowTs
        lastStagePos = targetPos
        lastLocalActionAt = nowTs
        val wantPlay = exoPlayer.isPlaying
        partyStaging = true
        stageWaitingHint = true
        stagePlayNow = false
        WatchPartySession.clearReadyAcks()
        if (wantPlay) exoPlayer.pause()
        WatchPartySession.pushLocalSync(
            fid = targetFid,
            episode = partyEpisodeLabel,
            positionMs = targetPos,
            paused = true,
            speed = playbackSpeed,
            force = true,
            stage = true,
        )
        partyUiScope.launch {
            val started = System.currentTimeMillis()
            var roundStart = started
            while (true) {
                val peers = WatchPartySession.peersNeedReady(filterFid)
                val allReady = peers.all { WatchPartySession.readyAckAt(it) >= started }
                if (peers.isEmpty() || allReady || stagePlayNow) break
                // 房主自己按了播放（不想再等），也算选择「继续播放」
                if (wantPlay && exoPlayer.isPlaying) break
                if (System.currentTimeMillis() - roundStart >= 30_000L) {
                    stageWaitPrompt = true
                    while (!stagePlayNow && stageWaitPrompt && System.currentTimeMillis() - started < 600_000L) {
                        delay(120)
                        if (WatchPartySession.peersNeedReady(filterFid).isEmpty()) break
                    }
                    if (stagePlayNow) break
                    stageWaitPrompt = false
                    // 用户选了「再等一会」：重新计 30 秒，期间就一直等
                    roundStart = System.currentTimeMillis()
                }
                delay(120)
            }
            stageWaitPrompt = false
            stageWaitingHint = false
            partyStaging = false
            stagePlayNow = false
            if (wantPlay) {
                playerToastMessage = "两端已就位"
                exoPlayer.play()
                WatchPartySession.pushLocalSync(
                    fid = targetFid,
                    episode = partyEpisodeLabel,
                    positionMs = exoPlayer.currentPosition,
                    paused = false,
                    speed = playbackSpeed,
                    force = true,
                )
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        var isPlayerReleased = false
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                // 熄屏/切后台一律暂停播放（省电、不后台放声音）；一起看的连接靠前台服务保活，不靠播放
                Handler(Looper.getMainLooper()).postDelayed({ if (!isPlayerReleased && activity?.isInPictureInPictureMode != true) exoPlayer.pause(); if (activity?.isInPictureInPictureMode == true) isInPip.value = true }, 100)
            } else if (event == Lifecycle.Event.ON_RESUME) { if (activity?.isInPictureInPictureMode != true) isInPip.value = false }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { isPlayerReleased = true; lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val latestSeriesForReceiver by rememberUpdatedState(latestSeries)
    val pipActionReceiver = remember {
        object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.getIntExtra(EXTRA_CONTROL, -1)) {
                    CONTROL_PREV -> { val idx = sortedVideos.indexOfFirst { it.fid == currentFile.fid }; if (idx > 0) viewModel.playVideo(ctx ?: return, latestSeriesForReceiver, sortedVideos[idx - 1]) else Toast.makeText(ctx, "已经是第一集了", Toast.LENGTH_SHORT).show() }
                    CONTROL_NEXT -> { val idx = sortedVideos.indexOfFirst { it.fid == currentFile.fid }; if (idx != -1 && idx < sortedVideos.size - 1) viewModel.playVideo(ctx ?: return, latestSeriesForReceiver, sortedVideos[idx + 1]) else Toast.makeText(ctx, "已经是最新集了", Toast.LENGTH_SHORT).show() }
                    CONTROL_PLAY_PAUSE -> { if (exoPlayer.playWhenReady) exoPlayer.pause() else exoPlayer.play() }
                }
            }
        }
    }

    DisposableEffect(Unit) { val filter = IntentFilter(PIP_ACTION); ContextCompat.registerReceiver(context, pipActionReceiver, filter, ContextCompat.RECEIVER_EXPORTED); onDispose { context.unregisterReceiver(pipActionReceiver) } }

    LaunchedEffect(isPlaying, isInPip.value) {
        if (isInPip.value && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Handler(Looper.getMainLooper()).post {
                try {
                    val prevAction = RemoteAction(Icon.createWithBitmap(createPipIcon("prev", context)), "上一集", "上一集", PendingIntent.getBroadcast(context, 100, Intent(PIP_ACTION).setPackage(context.packageName).putExtra(EXTRA_CONTROL, CONTROL_PREV), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                    val playPauseAction = RemoteAction(Icon.createWithBitmap(createPipIcon(if (isPlaying) "pause" else "play", context)), if (isPlaying) "暂停" else "播放", if (isPlaying) "暂停" else "播放", PendingIntent.getBroadcast(context, 101, Intent(PIP_ACTION).setPackage(context.packageName).putExtra(EXTRA_CONTROL, CONTROL_PLAY_PAUSE), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                    val nextAction = RemoteAction(Icon.createWithBitmap(createPipIcon("next", context)), "下一集", "下一集", PendingIntent.getBroadcast(context, 102, Intent(PIP_ACTION).setPackage(context.packageName).putExtra(EXTRA_CONTROL, CONTROL_NEXT), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                    activity?.setPictureInPictureParams(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).setActions(listOf(prevAction, playPauseAction, nextAction)).setSeamlessResizeEnabled(false).build())
                } catch (e: Exception) {}
            }
        }
    }

    DisposableEffect(url) { entryTime = System.currentTimeMillis(); onDispose { val watchTime = System.currentTimeMillis() - entryTime; if (watchTime > 0) videoSettingsRepository.totalVideoWatchTime += watchTime } }

    LaunchedEffect(url, currentFile.fid) {
        currentPosition = 0L; duration = 0L; bufferedPosition = 0L
        hasRestoredProgress = false; introSkipDoneFor = null
        // 切集前先把「旧集自己的位置」写正（用 loadedFid，而不是界面上已经换成的新集）
        loadedFid?.let { saveProgressPoint(it, exoPlayer.currentPosition) }
        // 再清归属：下面 stop() 会触发 onPlayWhenReadyChanged(false)，
        // 不清的话停播瞬间的旧位置会被写到「界面上已经换好的新集」名下
        loadedFid = null
        exoPlayer.stop(); exoPlayer.clearMediaItems()

        val savedPos = viewModel.getVideoProgress(currentFile.fid)
        // 上次已经看到片尾（含旧版本把整集时长写进进度的情况）：从头开始，
        // 不要从片尾起播——否则一起播就触发跳集，看起来就是「点开这集直接跳到下一集」
        val resumeFromEnd = outroStartMs > 0L && savedPos >= outroStartMs
        val startPositionMs = AutoAdvancePolicy.resumePosition(savedPos, outroStartMs)
        if (io.legado.app.BuildConfig.TEST_HOOKS) {
            android.util.Log.d(
                "VDiag",
                "prepare fid=${currentFile.fid.take(8)} saved=$startPositionMs rawSaved=$savedPos " +
                    "resumeFromEnd=$resumeFromEnd dur=$duration outro=$outroStartMs pending=${pendingFidState.value?.take(8)}"
            )
        }

        var totalLength = currentFile.size

        // 离线下载过的那一集：url 是本地文件，大小直接量本地文件，不去联网探测
        val localPlayFile = if (url.startsWith("file://")) {
            File(android.net.Uri.parse(url).path ?: "")
        } else null
        if (localPlayFile != null && localPlayFile.exists()) {
            totalLength = localPlayFile.length()
        }

        val cacheFile = File(context.cacheDir, "proxy_${currentFile.fid}.mp4")

        // 跟着房主播的直链是「房主账号」解析出来的，本机 Cookie 对它是多余的凭据，
        // 带上反而会被网盘判成越权（403/跳转 → Source error）。所以这条路径只留 Referer。
        val isPeerLink = viewModel.isPeerLink(currentFile.fid)
        val headers = if (isPeerLink) {
            mapOf("Referer" to "https://drive.quark.cn/")
        } else {
            mapOf(
                "Cookie" to cookie,
                "Referer" to "https://drive.quark.cn/"
            )
        }
        if (isPeerLink) android.util.Log.d("Video", "peer link 模式：不带本机 Cookie")
        android.util.Log.d(
            "Video",
            "起播 fid=${currentFile.fid} peer=$isPeerLink size=${totalLength} headers=${headers.keys} start=${startPositionMs} url=${url.take(70)}"
        )
        // 网盘/直链条目入库时常常没写文件大小，先实测一次 Content-Length，别再直接弹错
        if (totalLength <= 0L) {
            totalLength = withContext(Dispatchers.IO) { probeContentLength(url, headers) }
            android.util.Log.d("Video", "size 探测=${totalLength} url=${url.take(60)}")
        }
        probedSizes[currentFile.fid] = totalLength
        if (totalLength <= 0L) {
            errorDialogMsg = "无法获取视频文件大小（链接可能需重新解析），请重试"
            return@LaunchedEffect
        }
        val refreshUrl: (suspend () -> String?) = {
            withContext(Dispatchers.IO) {
                try {
                    // 房主给的直链本机解析不出来，过期了就让房主再给一条新的
                    val u = if (isPeerLink) viewModel.requestFreshPeerLink(currentFile.fid)
                    else viewModel.getPlayUrl(currentFile.fid)
                    android.util.Log.d("Video", "refreshUrl peer=$isPeerLink fid=${currentFile.fid} got=${u?.take(70)}")
                    u
                } catch (e: Exception) {
                    android.util.Log.d("Video", "refreshUrl 异常 ${e.javaClass.simpleName}: ${e.message}")
                    null
                }
            }
        }

        // 这一集手机里已经有完整文件（离线下载过）：直接读本地，不挂代理、不联网。
        // 没有就照旧走本机代理边下边播，在线播放的行为一点没变。
        val playUri = if (localPlayFile != null && localPlayFile.exists() && localPlayFile.length() > 0) {
            android.util.Log.d("Video", "本地播放 fid=${currentFile.fid} len=${localPlayFile.length()}")
            android.net.Uri.fromFile(localPlayFile)
        } else {
            proxyServer.registerVideo(
                id = currentFile.fid,
                url = url,
                headers = headers,
                file = cacheFile,
                totalLength = totalLength,
                downloadThreads = autoThreads,
                refreshUrl = refreshUrl
            )
            android.net.Uri.parse(proxyServer.proxyUrlFor(currentFile.fid))
        }
        val mediaItem = MediaItem.Builder()
            .setUri(playUri)
            .setMediaMetadata(
                buildVideoMediaMetadata(
                    title = dynamicTitle,
                    artworkUrl = mediaArtworkUrl,
                    artworkBytes = mediaArtworkBytes
                )
            )
            .build()
        // 播放器读的是本机代理（localhost）。慢网下代理要等分片补上来，默认读超时 8s 会把"慢"判成"错"，
        // 这里放宽到 90s（比代理侧 60s 的等待更久），让慢网表现为缓冲而不是报错。
        val httpFactory = DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(90_000)
            .setAllowCrossProtocolRedirects(true)
        val mediaSource = ProgressiveMediaSource
            .Factory(DefaultDataSource.Factory(context, httpFactory))
            .createMediaSource(mediaItem)

        exoPlayer.setMediaSource(mediaSource)
        // 装载完成后才认这一集，进度写入和自动推进都以它为准
        loadedFid = currentFile.fid
        awaitingFirstReady = true
        if (startPositionMs > 0L) exoPlayer.seekTo(startPositionMs)
        exoPlayer.prepare()
        // 🌟 每次重新 prepare（切集/重新加载）后重申一次倍速，防止速度被 prepare 重置回 1.0x
        exoPlayer.setPlaybackParameters(PlaybackParameters(playbackSpeed, 1.0f))
        exoPlayer.playWhenReady = true
        // 刚 prepare 时 onPlayWhenReadyChanged 不一定回调（值本来就可能是 true），这里同步一次
        isPlaying = true
    }

    // 线程数（预读窗口片数）由分辨率自动决定，变化时即时生效：只更新代理里登记的片数，不重新起播
    LaunchedEffect(currentFile.fid, autoThreads) {
        proxyServer.updateVideoThreads(currentFile.fid, autoThreads)
        android.util.Log.d("Proxy", "线程档 自动=$autoThreads file=${currentFile.name}")
    }

    // 换集：上一集的响度统计与增益作废，从 0dB 重新收敛（同集内拖进度不清，避免来回波动）
    LaunchedEffect(currentFile.fid) {
        loudnessProcessor.resetForNewItem()
    }

    LaunchedEffect(currentFile.fid, isPlaying) {
        // 播放中每 10 秒写一次；暂停/退出/切集/播完/拖完松手另有补写点
        while (isPlaying) {
            delay(PROGRESS_SAVE_INTERVAL_MS)
            saveOwnedProgress(exoPlayer.currentPosition)
        }
    }

    DisposableEffect(exoPlayer) {
        // 慢网/限速下分片补不上来会让 ExoPlayer 直接报错中断，这里自动重试几次，
        // 把"一断就崩"变成"卡一会儿"；真正网络不通时才弹提示
        var autoRetry = 0
        val maxAutoRetry = NET_RETRY_DELAYS_MS.size
        val listener = object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                isPlaying = playWhenReady
                // 暂停即补写：锁屏、切后台、手点暂停都走这里，别等 10 秒一跳
                if (!playWhenReady) {
                    // 只写「播放器真正装载的那一集」；切集空窗期这里会被归属校验挡掉
                    saveOwnedProgress(exoPlayer.currentPosition)
                }
            }
            override fun onIsPlayingChanged(playing: Boolean) {
                // 只刷新画中画按钮和状态栏，不用它驱动播放/暂停图标（缓冲中它会 false、和用户意图不一致）
                if (isInPip.value) isInPip.value = activity?.isInPictureInPictureMode == true
            }
            override fun onPlaybackStateChanged(state: Int) {
                isBuffering = state == Player.STATE_BUFFERING || state == Player.STATE_IDLE
                if (state == Player.STATE_ENDED) isPlaying = false
                if (state == Player.STATE_ENDED) {
                    // 播完补写一次完整时长，别让后面的收尾逻辑读到最后一次 10 秒前的旧位置
                    saveOwnedProgress(exoPlayer.duration)
                }
                if (state == Player.STATE_READY) {
                    duration = exoPlayer.duration.coerceAtLeast(0L)
                    // 能播了就把网络重试计数清零，并收掉顶部那条“网络异常”小提示
                    autoRetry = 0
                    netRetryTip = false
                    hasReadyOnce = true
                    // 首次就绪时如果落在片尾（旧版本把整集时长写进进度），回到 0 重播，
                    // 避免「点开一集立刻又跳下一集」
                    if (awaitingFirstReady && duration > 0L) {
                        awaitingFirstReady = false
                        val pos = exoPlayer.currentPosition
                        if (pos >= duration - 3000L) {
                            exoPlayer.seekTo(0L)
                            currentPosition = 0L
                            if (io.legado.app.BuildConfig.TEST_HOOKS) {
                                android.util.Log.d("VDiag", "clampEndStart fid=${loadedFid?.take(8)} from=$pos dur=$duration")
                            }
                        }
                    }
                    // 一起看房间里一律不自动跳片头：两端标记不一致会把位置同步来回拽。
                    // 只在「本集还没跳过」时跳一次，按 fid 记，换集自然重置。
                    val readyPos = exoPlayer.currentPosition
                    val fidNow = currentFileState.value?.fid
                    if (introEndMs > 0 && fidNow != null && introSkipDoneFor != fidNow &&
                        !partyState.active && duration > 0L && introEndMs < duration && readyPos < introEndMs
                    ) {
                        if (io.legado.app.BuildConfig.TEST_HOOKS) {
                            android.util.Log.d(
                                "VDiag",
                                "introSkip fid=${fidNow.take(8)} pos=$readyPos to=$introEndMs dur=$duration"
                            )
                        }
                        exoPlayer.seekTo(introEndMs); currentPosition = introEndMs; introSkipDoneFor = fidNow
                    }
                    // 一起看（加入端）：被动卡顿（缓冲空了/网速抖动）恢复后立刻对齐一次，
                    // 不等下一次 10 秒心跳，否则会一直差十几秒
                    val ps = WatchPartySession.state.value
                    if (!ps.isHost && ps.active && ps.connected) {
                        val s = ps.remoteSync
                        val myFid = currentFileState.value?.fid.orEmpty()
                        if (s != null && s.fid == myFid && !s.paused &&
                            System.currentTimeMillis() - lastAppliedRemoteAt > 1_000L
                        ) {
                            val expected = s.positionMs +
                                ((System.currentTimeMillis() - s.sentAt) * s.speed).toLong()
                            if (expected > 0 && abs(expected - exoPlayer.currentPosition) > 1_500L) {
                                exoPlayer.seekTo(expected)
                                lastAppliedRemoteAt = System.currentTimeMillis()
                            }
                        }
                    }
                } else if (state == Player.STATE_ENDED) {
                    // 播完跳集和片尾跳集共用同一个闸门，谁先触发谁算数，绝不各跳一次
                    tryAutoAdvance(AutoAdvancePolicy.Trigger.ENDED)
                }
            }
            override fun onTracksChanged(tracks: Tracks) {
                val audioList = mutableListOf<Tracks.Group>(); val textList = mutableListOf<Tracks.Group>()
                for (group in tracks.groups) { if (group.type == androidx.media3.common.C.TRACK_TYPE_AUDIO) audioList.add(group); if (group.type == androidx.media3.common.C.TRACK_TYPE_TEXT) textList.add(group) }
                audioTracks = audioList; textTracks = textList
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) resolution = "${videoSize.width}×${videoSize.height}"
                // 真实分辨率出来了：按画面高度校正预读档位（文件名猜错的在这里兜住）
                val t = io.legado.app.ui.main.video.proxy.VideoDownloadManager.threadsForHeight(videoSize.height)
                if (videoSize.height > 0 && t != autoThreads) {
                    android.util.Log.d("Proxy", "线程档 校正 h=${videoSize.height} ${autoThreads}->$t")
                    autoThreads = t
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                android.util.Log.d(
                    "Video",
                    "onPlayerError ${error.errorCodeName} pos=${exoPlayer.currentPosition} dur=${exoPlayer.duration} " +
                        "buffered=${exoPlayer.bufferedPosition} msg=${error.message}"
                )
                val sb = StringBuilder().append("错误码: ${error.errorCodeName}\n")
                var cause: Throwable? = error; var depth = 0
                while (cause != null) {
                    sb.append("\n[第 ${depth} 层] ${cause.javaClass.simpleName}\n")
                    if (cause is HttpDataSource.InvalidResponseCodeException) { sb.append("HTTP状态码: ${cause.responseCode}\n"); cause.responseBody?.let { sb.append("响应体: ${String(it)}\n") } }
                    sb.append("信息: ${cause.message ?: "无"}\n"); cause = cause.cause; depth++
                }
                // 网络类错误（分片补不上来/连接抖）先自动重试，别当场把用户踹出播放页
                val isNetworkish = isNetworkPlaybackError(error)
                if (isNetworkish) {
                    // 网络类错误：全程静默处理，绝不弹“播放失败详情”大弹窗（用户 2026-11-30 定稿）
                    val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    if (autoRetry < maxAutoRetry) {
                        autoRetry++
                        playerToastMessage = "网络异常，正在重试（$autoRetry/$maxAutoRetry）…"
                        val delayMs = NET_RETRY_DELAYS_MS[minOf(autoRetry - 1, NET_RETRY_DELAYS_MS.lastIndex)]
                        android.util.Log.d("Video", "网络类错误，静默重试 $autoRetry/$maxAutoRetry 等待${delayMs}ms pos=$pos")
                        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                            runCatching {
                                // 同一个 MediaItem 重新 prepare：代理任务还在，缺的分片会重新排队补
                                exoPlayer.prepare()
                                exoPlayer.seekTo(pos)
                                exoPlayer.setPlaybackParameters(PlaybackParameters(playbackSpeed, 1.0f))
                                exoPlayer.playWhenReady = true
                            }
                        }, delayMs)
                    } else {
                        // 三次都失败：只在画面顶部留一个小条，点一下就重连，不遮画面
                        netRetryTip = true
                        playerToastMessage = null
                        android.util.Log.d("Video", "网络类错误重试 3 次仍失败，转为顶部小提示 pos=$pos")
                    }
                } else {
                    errorDialogMsg = sb.toString()
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            // 退出播放页前先补写一次进度，再结算音频特征、放掉解码器
            currentFileState.value?.let { f ->
                runCatching { saveProgressPoint(f.fid, exoPlayer.currentPosition) }
            }
            // 退出播放页也把代理缓存收敛到「刚看的这一集」：切集时清过一轮，
            // 这里再兜一次，避免异常退出/直接返回留下上一集的旧文件。保留当前集，
            // 下次点开还能直接续播（不再需要重新拉分片）。
            runCatching {
                VideoCacheManager.pruneOthers(
                    context,
                    currentFileState.value?.fid.orEmpty(),
                )
            }
            exoPlayer.removeListener(listener)
            exoPlayer.stop()
            exoPlayer.release()
            proxyServer.unregisterAll()
        }
    }

    // 音轨默认选择：这台设备最终能出几个声道就挑哪条（能出 6 声道 → 默认环绕；只有两声道 → 默认立体声）
    // 用户手动切过之后本集内不再自动改回去
    LaunchedEffect(currentFile.fid) {
        userPickedAudio = false
        autoAudioFid = ""
        // 换集相当于重新起播：卡缓冲判定和网络异常小条都从头开始
        hasReadyOnce = false
        netRetryTip = false
    }
    LaunchedEffect(audioTracks, outputChannelLimit, currentFile.fid) {
        if (userPickedAudio || autoAudioFid == currentFile.fid) return@LaunchedEffect
        val groups = audioTracks
        if (groups.isEmpty()) return@LaunchedEffect
        autoAudioFid = currentFile.fid
        if (groups.size <= 1) return@LaunchedEffect
        fun channels(g: Tracks.Group): Int = g.getTrackFormat(0).channelCount
        val target = if (outputChannelLimit >= 6) {
            groups.filter { channels(it) >= 6 }.maxByOrNull { channels(it) }
        } else {
            groups.firstOrNull { channels(it) in 1..2 }
        } ?: return@LaunchedEffect
        if (!target.isTrackSelected(0)) {
            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
                .setOverrideForType(TrackSelectionOverride(target.mediaTrackGroup, 0))
                .build()
            trackSelectionVersion++
        }
    }

    // 这个循环不跟 isPlaying 走：起播落在片尾/暂停时界面认为“没在播”，
    // 以前会把位置同步一起停掉。位置、片头片尾状态都用「一生只建一次」的稳定对象，
    // 长生命周期协程才能一直读到当前集的值（换集不换对象，换集时显式重置）。
    LaunchedEffect(Unit) {
        while (true) {
            if (!isDraggingSeekBar) { currentPosition = exoPlayer.currentPosition; bufferedPosition = exoPlayer.bufferedPosition }

            // 用户把进度退回到片尾提示点之前（二刷/拖回去），这一集允许重新推进一次
            if (AutoAdvancePolicy.shouldResetAdvanced(advancedFid, loadedFid, currentPosition, outroStartMs)) {
                advancedFid = null
            }

            // 一起看房间、切集空窗期一律不提示不推进，判断全部交给 AutoAdvancePolicy
            tryAutoAdvance(AutoAdvancePolicy.Trigger.WARNING)
            tryAutoAdvance(AutoAdvancePolicy.Trigger.OUTRO)
            delay(1000)
        }
    }

    LaunchedEffect(showEpisodeDrawer, sortedVideos) { if (showEpisodeDrawer) { val idx = sortedVideos.indexOfFirst { it.fid == currentFile.fid }; if (idx != -1) episodeListState.animateScrollToItem(idx) } }
    // 一起看：房主每 10 秒广播一次「第几集 + 播放位置 + 是否暂停 + 倍速」，给加入端对齐基准。
    // 不能太频繁：ntfy 公共中继限流 60 次请求/5 分钟，2 秒一次会在两分钟后被 429 静默丢掉。
    LaunchedEffect(partyState.isHost, partyState.connected, currentFile.fid) {
        if (!partyState.isHost || !partyState.connected) return@LaunchedEffect
        while (true) {
            WatchPartySession.pushLocalSync(
                fid = currentFile.fid,
                episode = partyEpisodeLabel,
                positionMs = exoPlayer.currentPosition,
                paused = !exoPlayer.isPlaying,
                speed = playbackSpeed,
            )
            delay(10_000)
        }
    }

    // 一起看：切集 / 暂停 / 倍速 变化时立刻广播（远端应用引起的变化在这里被过滤掉）
    LaunchedEffect(currentFile.fid, isPlaying, playbackSpeed, partyState.connected, partyState.isHost, partyState.active) {
        val fidChanged = prevPartyFid != null && prevPartyFid != currentFile.fid
        val firstEnter = prevPartyFid == null
        // 房间是在播放中才建好的（先看片、后建房）：也要补一次「当前节目」，否则加入端只能等 10 秒心跳
        val justActivated = prevPartyActive == false && partyState.active
        val playingChanged = prevPartyPlaying != null && prevPartyPlaying != isPlaying
        val speedChanged = prevPartySpeed != null && prevPartySpeed != playbackSpeed
        prevPartyFid = currentFile.fid
        prevPartyPlaying = isPlaying
        prevPartySpeed = playbackSpeed
        prevPartyActive = partyState.active
        if (!partyState.active) return@LaunchedEffect
        // 房主换集（含刚进播放页、刚建房）：立刻发「当前节目」，观看端不用等真正开播就能先跳过去。
        // 房间只绑一部影视，同剧换集一律自动跟随，不需要任何确认
        if (partyState.isHost && partyState.connected && (fidChanged || firstEnter || justActivated)) {
            WatchPartySession.notifyShow(currentFile.fid, partyEpisodeLabel, latestSeries.title, partyEpisodeTitle)
            // 换集也等两端就位再一起开：对方这时还停在上一集，按集号筛会永远筛不到，所以不筛集号
            if (fidChanged) stagePartyPlayback("")
        }
        if (!partyState.connected) return@LaunchedEffect
        if (!fidChanged && !playingChanged && !speedChanged) return@LaunchedEffect
        // 刚 seek 完的短暂缓冲态不要广播（否则对端会跟着抖一下暂停），进度由上面那次 pushLocalAction 负责
        if (System.currentTimeMillis() - lastSeekAt < 1_500L) return@LaunchedEffect
        if (System.currentTimeMillis() - lastAppliedRemoteAt < 800L) return@LaunchedEffect
        lastLocalActionAt = System.currentTimeMillis()
        pushPartyNow()
    }

    // 仅测试包：adb 广播改倍速，等价于点倍速按钮（正式包 TEST_HOOKS=false，这段不生效）
    if (io.legado.app.BuildConfig.TEST_HOOKS) {
        val testSpeed by io.legado.app.help.watchparty.PartyTestBus.speed.collectAsStateWithLifecycle()
        LaunchedEffect(testSpeed) {
            val target = testSpeed ?: return@LaunchedEffect
            playbackSpeed = target.coerceIn(0.5f, 3.0f)
            exoPlayer.setPlaybackParameters(PlaybackParameters(playbackSpeed, 1.0f))
            android.util.Log.d("WatchParty", "test speed applied=$playbackSpeed")
            io.legado.app.help.watchparty.PartyTestBus.speed.value = null
        }
        // 自动跳集回归：adb 直接把位置推到片尾附近，不用真等十几分钟
        val testSeek by io.legado.app.help.watchparty.PartyTestBus.seek.collectAsStateWithLifecycle()
        LaunchedEffect(testSeek) {
            val ms = testSeek ?: return@LaunchedEffect
            exoPlayer.seekTo(ms)
            currentPosition = ms
            android.util.Log.d("VDiag", "testSeek to=$ms fid=${loadedFid?.take(8)}")
            io.legado.app.help.watchparty.PartyTestBus.seek.value = null
        }
        // 自动跳集回归：等价于点一次「下一集」
        val testNext by io.legado.app.help.watchparty.PartyTestBus.next.collectAsStateWithLifecycle()
        LaunchedEffect(testNext) {
            if (!testNext) return@LaunchedEffect
            io.legado.app.help.watchparty.PartyTestBus.next.value = false
            val list = sortedVideosState.value
            val idx = list.indexOfFirst { it.fid == loadedFid }
            if (idx != -1 && idx < list.size - 1) {
                android.util.Log.d("VDiag", "testNext from=${loadedFid?.take(8)} to=${list[idx + 1].fid.take(8)}")
                viewModel.playVideo(context, latestSeriesState.value, list[idx + 1])
            }
        }
    }

    // 一起看：任意一端的最新操作都同步过来（最后操作生效）
    LaunchedEffect(partyState.remoteSync, partyState.connected) {
        val sync = partyState.remoteSync ?: return@LaunchedEffect
        if (!partyState.active || !partyState.connected) return@LaunchedEffect
        val now = System.currentTimeMillis()
        // 本机 1.5 秒内刚操作过，以本机为准
        if (now - lastLocalActionAt < 1_500L) return@LaunchedEffect
        if (sync.fid.isNotBlank() && sync.fid != currentFile.fid) {
            // 跨集/跨剧的跳转统一交给主页面那条「3 秒倒计时」的跟随提示，
            // 这里不再直接切，否则会绕过倒计时、还可能和主页面同时切导致来回跳
            return@LaunchedEffect
        }
        lastAppliedRemoteAt = now
        android.util.Log.d(
            "WatchParty",
            "receive sync speed=${sync.speed} local=$playbackSpeed paused=${sync.paused}"
        )
        val drift = sync.positionMs - exoPlayer.currentPosition
        if (abs(drift) > 2_000L) exoPlayer.seekTo(sync.positionMs)
        if (sync.paused && exoPlayer.isPlaying) exoPlayer.pause()
        if (!sync.paused && !exoPlayer.isPlaying) exoPlayer.play()
        if (abs(playbackSpeed - sync.speed) > 0.01f) {
            playbackSpeed = sync.speed.coerceIn(0.5f, 3.0f)
            exoPlayer.setPlaybackParameters(PlaybackParameters(playbackSpeed, 1.0f))
            android.util.Log.d("WatchParty", "apply speed=$playbackSpeed")
        }
    }

    // 房主主动拖动/换集后停在某处等我们就位：先对齐进度，再等「真的缓冲到能播」才回报 ready。
    // 之前是「最多等 6 秒就强行回执」，网慢的时候房主已经开播了、这边还在转圈，就是那个原因。
    // 单独一条 effect：不受上面「本机刚操作过就以本机为准」的 1.5 秒拦截影响，否则会漏掉就位请求。
    LaunchedEffect(partyState.stageRequest?.sentAt, partyState.stageRequest?.fid, currentFile.fid) {
        val sync = partyState.stageRequest ?: return@LaunchedEffect
        if (!sync.stage || partyState.isHost || !partyState.active || !partyState.connected) return@LaunchedEffect
        if (sync.fid.isBlank() || sync.fid != currentFile.fid) return@LaunchedEffect
        if (abs(exoPlayer.currentPosition - sync.positionMs) > 500L) {
            exoPlayer.seekTo(sync.positionMs)
        }
        val limit = System.currentTimeMillis() + 180_000L
        while (exoPlayer.playbackState != Player.STATE_READY &&
            System.currentTimeMillis() < limit &&
            WatchPartySession.state.value.active
        ) {
            delay(150)
        }
        if (exoPlayer.playbackState == Player.STATE_READY) {
            WatchPartySession.notifyReady(currentFile.fid, exoPlayer.currentPosition)
        }
    }

    // 一起看：房主退出播放页 = 房间结束 → 观看端立刻停下、退回影视库首页。
    // 以前这里只弹一句提示、继续播当前集：房主走了另一端还在看，像没人管一样。
    LaunchedEffect(partyState.hostLeft) {
        if (partyState.hostLeft && !partyState.isHost) {
            exoPlayer.pause()
            isPlaying = false
            // hostLeft 留给主页面弹提示并消费，播放页只负责退出
            onBack()
            viewModel.selectSeries(null)
        }
    }

    // 房主端：谁退出了房间（Session 收到 bye 或心跳超时后推过来）
    LaunchedEffect(partyState.noticeSeq) {
        val notice = partyState.notice ?: return@LaunchedEffect
        partyNoticeMessage = notice
        WatchPartySession.consumeNotice()
    }
    DisposableEffect(Unit) {
        onDispose {
            val s = WatchPartySession.state.value
            if (s.isHost && s.active) WatchPartySession.notifyHostLeftPlayer()
        }
    }

    LaunchedEffect(showControls, isPlaying, gestureType, showSettingsPanel, showEpisodeDrawer, partyState.pending.size, showSpeedMenu) {
        // 有申请在等房主点头时，控制条不收：否则左侧「一起看」按钮跟着一起消失，房主根本点不到
        if (partyState.isHost && partyState.pending.isNotEmpty()) return@LaunchedEffect
        // 倍速条展开期间不自动隐藏：用户正要点档位时面板突然消失，会被误判成「点了没反应」
        if (showControls && isPlaying && !isLocked && gestureType.isEmpty() && !showSettingsPanel && !showEpisodeDrawer && !isInPip.value && !isDraggingSeekBar && !showSpeedMenu) { delay(3000); showControls = false }
    }
    // 倍速条从属控制条：不管从哪条路径收起控制条（手点空白 / 3 秒自动隐藏 / 锁屏 / 进画中画），
    // 倍速条都必须一起折叠。否则下次唤出控制条，倍速条还挂着展开态（用户实测的「隐藏不了」）。
    LaunchedEffect(showControls) { if (!showControls) showSpeedMenu = false }
    LaunchedEffect(isLocked, showUnlockIcon) { if (isLocked && showUnlockIcon) { delay(3000); showUnlockIcon = false } }
    // 双击快进/快退提示：只做「轻提示」，800ms 后淡出（与长按 2.0x 提示同一节奏）。
    // 用自增 token 做 key：连续双击时即使文案一模一样（状态值相等的赋值不会触发重组），
    // 也能重新计时，不会出现「第二下提示不显示/提前消失」。
    LaunchedEffect(seekMessageToken) {
        if (seekMessage != null) { lastSeekMessage = seekMessage; delay(800); seekMessage = null }
    }

    BackHandler {
        // 锁屏状态下，返回键 / 全面屏返回手势只解锁，不退出播放
        if (isLocked) { isLocked = false; showControls = true }
        else if (showSettingsPanel) showSettingsPanel = false
        else if (showEpisodeDrawer) showEpisodeDrawer = false
        else onBack()
    }

    // 一起看房间面板（播放页内的房间卡片：邀请码/成员/审批/退出）
    // 房间只绑一部影视，同剧换集自动跟随，所以不需要「推送当前播放」按钮
    WatchPartyDialog(
        show = showPartyPanel,
        onDismiss = { showPartyPanel = false },
    )

    if (errorDialogMsg != null) {
        AlertDialog(
            onDismissRequest = { errorDialogMsg = null },
            title = { AppText("播放失败详情", fontWeight = FontWeight.Bold) },
            text = { Column { SelectionContainer { Text(text = errorDialogMsg ?: "", modifier = Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()), fontSize = 12.sp, color = Color.DarkGray) } } },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("播放错误", errorDialogMsg))
                        Toast.makeText(context, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
                    }) { AppText("复制错误", color = Color(0xFF333333)) }
                    TextButton(onClick = {
                        errorDialogMsg = null
                        viewModel.playVideo(context, series, currentFile)
                    }) { AppText("重试", color = Color(0xFF333333)) }
                    TextButton(onClick = { errorDialogMsg = null }) { AppText("关闭", color = Color(0xFF333333)) }
                }
            }
        )
    }

    // 房主端：等对方缓冲超过 30 秒，问是否继续播放
    if (stageWaitPrompt) {
        AlertDialog(
            onDismissRequest = { stageWaitPrompt = false },
            title = { AppText("对方还在缓冲", fontWeight = FontWeight.Bold) },
            text = { AppText("观看端网速较慢，已经等了 30 秒还没就绪。继续播放的话，对方缓冲好了会自己追上来。") },
            confirmButton = {
                TextButton(onClick = {
                    stagePlayNow = true
                    stageWaitPrompt = false
                }) { AppText("继续播放") }
            },
            dismissButton = {
                TextButton(onClick = { stageWaitPrompt = false }) { AppText("再等一会", color = Color.Gray) }
            },
        )
    }

    // 底部控制面板的实测高度（像素）：手势层的底部让位按它算，不再用写死的 128/236dp
    var controlsPanelHeightPx by remember { mutableIntStateOf(0) }

    // 手势层拆成「外层点击/双击」和「内层滑动」：
    // 顶部、底部避让对两类手势同时生效；横屏双击层不再左右内缩，保证按完整屏宽的 1/4、1/2、1/4 判定。
    // 滑动层仍保留原来的左右避让和 size 基准，避免改变已验证的亮度/音量/横向拖进度手感。
    val controlsShown = showControls && !isLocked && !isInPip.value
    val gesturePadH = if (controlsShown) 64.dp else 0.dp
    val gesturePadTop = if (controlsShown) 60.dp else 0.dp
    // 底部让位不再写死 128dp / 236dp：控制面板的高度会随「倍速条展开」「横竖屏」「导航栏」「字体缩放」变，
    // 写死值和实际高度对不上时，面板上沿之上会多出一条「既不属于面板、也不属于手势层」的死区，
    // 实测表现就是「点控制条没反应、连点几次才收起」。这里改成由面板自己上报实测高度。
    val controlsDensity = LocalDensity.current
    // 面板离屏幕底部保留少量距离（横屏 14dp / 竖屏 12dp，见面板自己的 padding bottom）。
    // 只让「面板高度」是不够的：那样手势层还会盖住面板最上面那道内边距（进度条那一行），
    // 结果是拖动进度条被当成画面快进手势，进度条点不动。这里把这段距离一起让出去。
    val controlsPanelBottomPad = if (isLandscape) 14.dp else 12.dp
    // 横屏播放器 HUD 统一横向安全边距：顶栏、侧键栏、底部控制区共用同一条视觉网格。
    val landscapeHudHorizontalPadding = 46.dp
    val hudCircleButtonSize = 46.dp
    val gesturePadBottom = if (controlsShown && controlsPanelHeightPx > 0) {
        with(controlsDensity) { controlsPanelHeightPx.toDp() } + controlsPanelBottomPad
    } else 0.dp
    val gestureContainerModifier = Modifier.fillMaxSize()
        .padding(top = gesturePadTop, bottom = gesturePadBottom)
    // 竖屏沿用旧的整体左右内缩；横屏只让滑动层保留该内缩，双击层使用完整宽度。
    val tapGestureHorizontalPadding = if (isLandscape) 0.dp else gesturePadH
    val dragGestureHorizontalPadding = if (isLandscape) gesturePadH else 0.dp
    val dragGestureLayer = Modifier.fillMaxSize()
        .padding(start = dragGestureHorizontalPadding, end = dragGestureHorizontalPadding)
        .pointerInput(isLocked, isInPip.value, showControls) {
        if (isLocked || isInPip.value) { if (isLocked && !isInPip.value) detectTapGestures(onTap = { showUnlockIcon = true }); return@pointerInput }
        var gestureMode = ""; var startX = 0f; var startY = 0f; var startPos = 0L; var startBrightness = 0f; var startVolume = 0
        var lastBrightnessLogPct = -1
        // 亮度/音量手势里绝不写 showControls：这个 pointerInput 的 key 里有 showControls，
        // 手势进行中改它会把整个手势探测器销毁重建，正在进行的拖动被 cancel，
        // onDragEnd/onDragCancel 都不会回调 —— 结果是 HUD 卡住不退、音量/亮度只能滑一小格。
        // 控制条改成按 gestureType 立即隐藏（见控制条那层），松手时再在回调里真正收起。
        detectDragGestures(
            onDragStart = { offset ->
                gestureMode = ""
                startX = offset.x
                startY = offset.y
                startPos = exoPlayer.currentPosition
                seekWasPlaying = exoPlayer.isPlaying
                val windowBrightness = activity?.window?.attributes?.screenBrightness
                startBrightness = windowBrightness?.takeIf { it in 0f..1f }
                    ?: systemBrightness01
                    ?: 0.5f
                lastBrightnessLogPct = -1
                startVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                android.util.Log.i(
                    "VideoBrightness",
                    "drag start window=$windowBrightness system=$systemBrightness01 start=$startBrightness"
                )
            },
            onDrag = { change, _ ->
                val deltaX = change.position.x - startX; val deltaY = change.position.y - startY; val absX = abs(deltaX); val absY = abs(deltaY)
                if (gestureMode.isEmpty()) {
                    if (absX > 15f || absY > 15f) {
                        if (absX > absY) {
                            gestureMode = "seek"; isDraggingSeekBar = true; dragStartPosition = startPos; change.consume()
                        } else {
                            if (startX < size.width / 3f) {
                                gestureMode = "brightness"; gestureType = "brightness";
                                gestureValue = startBrightness
                                brightnessDisplayValue = startBrightness
                                change.consume()
                            } else if (startX > size.width * 2f / 3f) {
                                gestureMode = "volume"; gestureType = "volume";
                                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                                gestureValue = startVolume.toFloat() / maxVol
                                volumeDisplayValue = gestureValue
                                change.consume()
                            } else {
                                gestureMode = "none"; change.consume()
                            }
                        }
                    }
                } else change.consume()

                when (gestureMode) {
                    "seek" -> { val timeDeltaMs = ((deltaX / size.width) * 300 * 1000).toLong(); seekDeltaMillis = timeDeltaMs; currentPosition = (startPos + timeDeltaMs).coerceIn(0L, if (duration > 0) duration else Long.MAX_VALUE) }
                    "brightness" -> {
                        val newB = (startBrightness - (deltaY / size.height)).coerceIn(0f, 1f)
                        gestureValue = newB
                        brightnessDisplayValue = newB
                        activity?.window?.let { window ->
                            val params = window.attributes
                            params.screenBrightness = newB
                            window.attributes = params
                            val pct = (newB * 100).roundToInt()
                            if (pct != lastBrightnessLogPct) {
                                lastBrightnessLogPct = pct
                                android.util.Log.i(
                                    "VideoBrightness",
                                    "apply pct=$pct value=$newB window=${window.attributes.screenBrightness}"
                                )
                            }
                        }

                        if (newB == 0f && !hasVibratedBrightnessMin) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); hasVibratedBrightnessMin = true }
                        if (newB > 0f) hasVibratedBrightnessMin = false
                        if (newB == 1f && !hasVibratedBrightnessMax) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); hasVibratedBrightnessMax = true }
                        if (newB < 1f) hasVibratedBrightnessMax = false
                    }
                    "volume" -> {
                        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                        val newV = ((startVolume.toFloat() / maxVol) - (deltaY / size.height)).coerceIn(0f, 1f)
                        gestureValue = newV
                        volumeDisplayValue = newV
                        // 🌟 只在整数音量级别真的变化时才下发系统音量：
                        // 压缩音轨（AC3/DTS）走直通输出，每帧调 setStreamVolume 会反复重建音频输出链路导致滑条卡顿
                        val targetVol = (newV * maxVol).roundToInt()
                        if (targetVol != audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)) {
                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                        }

                        if (newV == 0f && !hasVibratedVolumeMin) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); hasVibratedVolumeMin = true }
                        if (newV > 0f) hasVibratedVolumeMin = false
                        if (newV == 1f && !hasVibratedVolumeMax) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); hasVibratedVolumeMax = true }
                        if (newV < 1f) hasVibratedVolumeMax = false
                    }
                }
            },
            onDragEnd = {
                if (gestureMode == "seek") {
                    if (abs(currentPosition - dragStartPosition) > 1000L) {
                        exoPlayer.seekTo(currentPosition)
                        lastSeekAt = System.currentTimeMillis()
                        saveProgressPoint(currentFile.fid, currentPosition)
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        if (partyState.active && partyState.isHost && WatchPartySession.peersNeedReady(currentFile.fid).isNotEmpty()) {
                            stagePartyPlayback()
                        } else {
                            if (seekWasPlaying) exoPlayer.play()
                            pushLocalAction(pausedOverride = !seekWasPlaying)
                        }
                    } else currentPosition = dragStartPosition
                };
                // 亮度/音量手势结束后才真正收起控制条：此时手势已经结束，改 showControls 不会再打断它
                if (gestureMode == "brightness") {
                    android.util.Log.i("VideoBrightness", "drag end value=$brightnessDisplayValue")
                }
                if (gestureMode == "brightness" || gestureMode == "volume") showControls = false
                gestureMode = ""; gestureType = ""; isDraggingSeekBar = false
            },
            onDragCancel = {
                if (gestureMode == "seek") currentPosition = dragStartPosition
                if (gestureMode == "brightness") {
                    android.util.Log.i("VideoBrightness", "drag cancel value=$brightnessDisplayValue")
                }
                if (gestureMode == "brightness" || gestureMode == "volume") showControls = false
                gestureMode = ""; gestureType = ""; isDraggingSeekBar = false
            }
        )
    }

    val tapGestureLayer = Modifier.fillMaxSize()
        .padding(start = tapGestureHorizontalPadding, end = tapGestureHorizontalPadding)
        .pointerInput(isLocked, showControls, showSettingsPanel, showEpisodeDrawer, isInPip.value) {
        // 控制条显示时不要抢点击：底部倍速/暂停/选集都在这个全屏手势层下面，
        // 之前 detectTapGestures 会把点击消费掉，导致这些按钮全部没反应。
        if (isLocked || showSettingsPanel || showEpisodeDrawer || isInPip.value) return@pointerInput
        detectTapGestures(
            onTap = { showControls = !showControls },
            onDoubleTap = { offset ->
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                val nowMs = System.currentTimeMillis()
                // 连续双击（间隔 ≤1.5 秒、同方向）只累加提示数字，每次实际仍跳 10 秒
                fun nextAccumSec(dir: Int): Long {
                    seekMsgAccumSec =
                        if (seekMsgDir == dir && nowMs - seekMsgAt <= 1500L) seekMsgAccumSec + 10L else 10L
                    seekMsgDir = dir
                    seekMsgAt = nowMs
                    return seekMsgAccumSec
                }
                // 横屏 tapGestureLayer 不做横向内缩，因此这里按完整屏宽切成 1/4、1/2、1/4。
                when {
                    offset.x < size.width * 0.25f -> {
                        exoPlayer.seekTo((exoPlayer.currentPosition - 10000).coerceAtLeast(0))
                        seekMessage = "已快退 ${nextAccumSec(-1)} 秒"
                        seekMessageToken++
                        pushLocalAction()
                    }
                    offset.x > size.width * 0.75f -> {
                        exoPlayer.seekTo((exoPlayer.currentPosition + 10000).coerceAtMost(if (duration > 0) duration else Long.MAX_VALUE))
                        seekMessage = "已快进 ${nextAccumSec(1)} 秒"
                        seekMessageToken++
                        pushLocalAction()
                    }
                    else -> {
                        seekMsgAccumSec = 0L; seekMsgDir = 0
                        togglePlayPause(); pushLocalAction()
                    }
                }
            },
            onLongPress = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                isLongPressing = true
                showLongPressText = true // 🌟 重置长按文本显示状态
                // 🌟 显式下发倍速参数（pitch 固定 1.0），避免部分设备只改数字不改实际速度
                exoPlayer.setPlaybackParameters(PlaybackParameters(2.0f, 1.0f))
            },
            onPress = {
                try {
                    tryAwaitRelease()
                } finally {
                    // 🌟 只有"真的长按加速过"才需要还原倍速；单纯点击不再覆盖用户已选倍速
                    if (isLongPressing) {
                        exoPlayer.setPlaybackParameters(PlaybackParameters(playbackSpeed, 1.0f))
                    }
                    isLongPressing = false
                    showLongPressText = false // 🌟 松手即收，不留残影
                }
            }
        )
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { ctx ->
            PlayerView(ctx).apply {
                player = exoPlayer
                useController = false
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                // 字幕：普通文本轨用统一基础样式（不指定字体，跟随系统主题字体）；
                // ASS/SSA 轨自带完整样式，整条放行、不改它的颜色/字体/字号。切换字幕轨时重新判断。
                val subtitleSwitcher = object : Player.Listener {
                    override fun onEvents(player: Player, events: Player.Events) {
                        val v = subtitleView ?: return
                        if (isAssSubtitleSelected(player.currentTracks)) styleEmbeddedSubtitle(v) else stylePlainSubtitle(v)
                    }
                }
                subtitleView?.let { stylePlainSubtitle(it) }
                exoPlayer.addListener(subtitleSwitcher)
            }
        }, modifier = Modifier.fillMaxSize(), update = { view -> view.useController = false })

        // 透明手势层：压在视频上、控制条下；控制条自己消费点击，空白处才走单击/双击/滑动。
        // 外层处理点击/双击，内层处理滑动，使横屏双击热区使用完整宽度而不改变滑动层基准。
        Box(modifier = gestureContainerModifier) {
            Box(modifier = tapGestureLayer) {
                Box(modifier = dragGestureLayer)
            }
        }

        // 网络异常小提示：重试 3 次仍失败才出现，点一下就地重连；不弹窗、不遮画面（用户定稿）
        AnimatedVisibility(
            visible = netRetryTip,
            enter = fadeIn(animationSpec = tween(200)),
            exit = fadeOut(animationSpec = tween(200)),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = if (isLandscape) 16.dp else 60.dp)
        ) {
            Row(
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.82f), RoundedCornerShape(18.dp))
                    .clickable {
                        netRetryTip = false
                        playerToastMessage = "正在重连…"
                        // 整条重走一次直链解析+prepare：重试计数也就跟着归零了
                        viewModel.playVideo(context, series, currentFile)
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppText(text = "网络异常，画面已暂停", color = Color.White, fontSize = 12.sp)
                Spacer(Modifier.width(8.dp))
                AppText(text = "点此重连", color = Color(0xFFFFD54F), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        // 一起看入口已收进「播放设置」面板，不再在播放页浮层上跟播放器控件抢位置

        if (activity?.isInPictureInPictureMode == true || isInPip.value) { Box(modifier = Modifier.fillMaxSize()) {}; return@Box }

        AnimatedVisibility(
            visible = currentCenterMessage != null,
            enter = fadeIn(animationSpec = tween(200)),
            exit = fadeOut(animationSpec = tween(250)),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = if (isLandscape) 40.dp else 60.dp)
        ) {
            Box(
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(10.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                if (lastCenterMessage == CELLULAR_PLAYBACK_HINT) {
                    AnimatedLoadingDots(
                        color = Color.White,
                        fontSize = 14.sp,
                        text = CELLULAR_PLAYBACK_HINT
                    )
                } else {
                    AppText(
                        text = lastCenterMessage ?: "",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // 首次进播放页时系统旋转可能晚于第一帧；旋转完成前用黑底盖住竖屏旧 Loading，
        // 避免用户看到“先竖屏转圈再横屏”。用户之后手动切回竖屏不再次触发。
        var waitForInitialLandscape by remember(currentFile.fid) {
            mutableStateOf(!isLandscape && !isInMultiWindowMode && activity?.isInPictureInPictureMode != true)
        }
        LaunchedEffect(isLandscape) {
            if (isLandscape) waitForInitialLandscape = false
        }
        LaunchedEffect(currentFile.fid) {
            if (waitForInitialLandscape) {
                delay(900)
                waitForInitialLandscape = false
            }
        }

        if (isBuffering || duration == 0L) {
            Box(modifier = Modifier.align(Alignment.Center).padding(16.dp), contentAlignment = Alignment.Center) {
                if (isLandscape || !waitForInitialLandscape) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(
                            color = Color.White,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        AnimatedLoadingDots(
                            color = Color.White,
                            fontSize = 14.sp,
                            text = "正在加载"
                        )
                    }
                }
            }
        }

        // 贴边式亮度进度条 (显示在右侧，避免左手遮挡)
        AnimatedVisibility(
            visible = gestureType == "brightness",
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 48.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .width(40.dp)
                    .height(260.dp)
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(20.dp))
                    .padding(vertical = 16.dp)
            ) {
                // 自绘太阳图标：太阳本体随亮度微涨，8 条光线随亮度连续变长并旋转（小米风格，无跳变）
                BrightnessLevelIcon(value = brightnessDisplayValue, size = 20.dp)
                Spacer(modifier = Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .width(4.dp)
                        .background(Color.White.copy(alpha = 0.2f), RoundedCornerShape(2.dp)),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(brightnessDisplayValue.coerceIn(0f, 1f))
                            .background(Color.White, RoundedCornerShape(2.dp))
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                AppText(
                    text = if (brightnessDisplayValue == 0f) "极暗" else "${(brightnessDisplayValue * 100).roundToInt()}%",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // 贴边式音量进度条 (显示在左侧，避免右手遮挡)
        AnimatedVisibility(
            visible = gestureType == "volume",
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 48.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .width(40.dp)
                    .height(260.dp)
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(20.dp))
                    .padding(vertical = 16.dp)
            ) {
                // 自绘音量图标：0% 静音带斜杠；1–40% 一弧；41–70% 两弧；71–100% 三弧，档间平滑过渡
                VolumeLevelIcon(volume = volumeDisplayValue, size = 20.dp)
                Spacer(modifier = Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .width(4.dp)
                        .background(Color.White.copy(alpha = 0.2f), RoundedCornerShape(2.dp)),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(volumeDisplayValue.coerceIn(0f, 1f))
                            .background(Color.White, RoundedCornerShape(2.dp))
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                AppText(
                    text = if (volumeDisplayValue == 0f) "静音" else "${(volumeDisplayValue * 100).roundToInt()}%",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        if (isDraggingSeekBar) {
            val deltaSec = (currentPosition - dragStartPosition) / 1000
            val deltaText = if (deltaSec >= 0) "+${formatDeltaTime(deltaSec)}" else "-${formatDeltaTime(abs(deltaSec))}"
            Box(modifier = Modifier.align(Alignment.Center).padding(bottom = 140.dp).background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(12.dp)).padding(horizontal = 24.dp, vertical = 16.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    AppText(text = "${formatSmartTime(currentPosition)} / ${formatSmartTime(duration)}", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(4.dp)); AppText(text = deltaText, color = Color.LightGray, fontSize = 16.sp)
                }
            }
        }

        if (isLocked) {
            // 只保留左侧一个解锁按钮（点击解锁），不再左右各放一个
            if (showUnlockIcon) {
                IconButton(onClick = { isLocked = false; showControls = true }, modifier = Modifier.align(Alignment.CenterStart).padding(32.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_video_lock),
                        contentDescription = "解锁",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            return@Box
        }

        // 一起看：房主收到申请就在播放页顶部常驻一条，直到点同意/拒绝为止。
        // 必须放在控制条那一层之外：控制条 3 秒自动隐藏，写在里面就会跟着一起消失，
        // 表现成「申请到了但屏幕上完全没提示」。
        val partyPending = partyState.pending
        AnimatedVisibility(
            visible = partyState.isHost && partyState.active && partyPending.isNotEmpty(),
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 },
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Column(
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(top = 16.dp)
                    .background(Color(0xE61A1A1A), RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                partyPending.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${p.userName} 申请加入一起看",
                            color = Color.White,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(end = 4.dp),
                        )
                        if (p.userId in partyState.approving) {
                            Text("已同意，等待对方进入…", color = Color(0xFFB8B8B8), fontSize = 12.sp)
                        } else {
                            // 用紧凑的 Text 代替 TextButton：TextButton 有 64dp 最小宽度 + 内边距，
                            // 两个按钮会把整条横幅撑得比内容宽很多（用户反馈「太宽」）
                            Text("同意", color = Color(0xFF66BB6A), fontSize = 13.sp,
                                modifier = Modifier.clickable { WatchPartySession.approve(p.userId) }
                                    .padding(horizontal = 6.dp, vertical = 4.dp))
                            Text("拒绝", color = Color(0xFFEF5350), fontSize = 13.sp,
                                modifier = Modifier.clickable { WatchPartySession.reject(p.userId) }
                                    .padding(start = 6.dp, end = 2.dp, top = 4.dp, bottom = 4.dp))
                        }
                    }
                }
            }
        }

        // 调节亮度/音量时（gestureType 非空）控制条立即淡出，避免和贴边进度条重叠；
        // 但此时不写 showControls，怕打断手势 —— 真正收起到 onDragEnd/onDragCancel 里做。
        AnimatedVisibility(visible = showControls && gestureType.isEmpty(), enter = fadeIn(), exit = fadeOut(tween(150)), modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.fillMaxSize()) {
                Column(modifier = Modifier.align(Alignment.CenterStart).padding(start = if (isLandscape) landscapeHudHorizontalPadding else 24.dp), verticalArrangement = Arrangement.spacedBy(30.dp)) {
                    Surface(color = Color.White.copy(alpha = 0.1f), shape = CircleShape, border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f))) {
                        IconButton(onClick = { if (isLandscape) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE }, modifier = Modifier.size(hudCircleButtonSize)) { Icon(painter = painterResource(R.drawable.ic_video_orientation), contentDescription = "旋转屏幕", tint = Color.White, modifier = Modifier.size(24.dp)) }
                    }
                    // 一起看入口：和旋转按钮同一套圆形样式，建房后按钮右上角挂人数/待审批角标
                    WatchPartyHud(
                        buttonSize = hudCircleButtonSize,
                        state = partyState,
                        onOpenSettings = { showPartyPanel = true },
                    )
                }

                Column(modifier = Modifier.align(Alignment.CenterEnd).padding(end = if (isLandscape) landscapeHudHorizontalPadding else 24.dp), verticalArrangement = Arrangement.spacedBy(30.dp)) {
                    Surface(color = Color.White.copy(alpha = 0.1f), shape = CircleShape, border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f))) {
                        IconButton(onClick = {
                            if (isInMultiWindowMode) return@IconButton

                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) { playerToastMessage = "当前设备不支持画中画功能"; return@IconButton }
                                val safeActivity = activity as? ComponentActivity
                                if (safeActivity == null || safeActivity.lifecycle.currentState != Lifecycle.State.RESUMED) { playerToastMessage = "请等待视频播放界面完全加载后再试"; return@IconButton }
                                try {
                                    val prevAction = RemoteAction(Icon.createWithBitmap(createPipIcon("prev", context)), "上一集", "上一集", PendingIntent.getBroadcast(context, 100, Intent(PIP_ACTION).setPackage(context.packageName).putExtra(EXTRA_CONTROL, CONTROL_PREV), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                                    val playPauseAction = RemoteAction(Icon.createWithBitmap(createPipIcon(if (isPlaying) "pause" else "play", context)), if (isPlaying) "暂停" else "播放", if (isPlaying) "暂停" else "播放", PendingIntent.getBroadcast(context, 101, Intent(PIP_ACTION).setPackage(context.packageName).putExtra(EXTRA_CONTROL, CONTROL_PLAY_PAUSE), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                                    val nextAction = RemoteAction(Icon.createWithBitmap(createPipIcon("next", context)), "下一集", "下一集", PendingIntent.getBroadcast(context, 102, Intent(PIP_ACTION).setPackage(context.packageName).putExtra(EXTRA_CONTROL, CONTROL_NEXT), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                                    val paramsBuilder = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).setActions(listOf(prevAction, playPauseAction, nextAction)).setSeamlessResizeEnabled(false)
                                    safeActivity.window.decorView.post { val success = safeActivity.enterPictureInPictureMode(paramsBuilder.build()); if (success) isInPip.value = true else playerToastMessage = "画中画启动失败，请检查系统权限是否已开启" }
                                } catch (e: Exception) { playerToastMessage = "画中画启动异常：${e.message ?: "权限被系统拦截"}" }
                            } else playerToastMessage = "Android 8.0 及以上才支持画中画"
                        }, modifier = Modifier.size(hudCircleButtonSize)) {
                            Icon(
                                painter = painterResource(R.drawable.ic_video_pip),
                                contentDescription = "画中画",
                                tint = Color.White,
                                modifier = Modifier.size(25.dp)
                            )
                        }
                    }
                    Surface(color = Color.White.copy(alpha = 0.1f), shape = CircleShape, border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f))) {
                        IconButton(onClick = { isLocked = true; showControls = false; showUnlockIcon = true }, modifier = Modifier.size(hudCircleButtonSize)) {
                            Icon(
                                painter = painterResource(R.drawable.ic_video_lock),
                                contentDescription = "锁定",
                                tint = Color.White,
                                modifier = Modifier.size(25.dp)
                            )
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xAA000000), Color.Transparent))).then(if (!isLandscape) Modifier.statusBarsPadding() else Modifier).padding(horizontal = if (isLandscape) landscapeHudHorizontalPadding else 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(R.drawable.ic_video_back),
                            contentDescription = "返回",
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    AppText(text = dynamicTitle, color = Color.White, maxLines = 1, modifier = Modifier.weight(1f).padding(start = 8.dp, end = 16.dp).basicMarquee())
                    if (isLandscape) { AppText(text = networkSpeed, color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(end = 12.dp)); AppText(text = currentSystemTime, color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(end = 12.dp)) }
                    if (resolution.isNotBlank()) AppText(text = resolution, color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(end = 12.dp))
                    IconButton(onClick = { showSettingsPanel = true }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_video_settings),
                            contentDescription = "设置",
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                // 509 横屏沉浸材质：底部黑色渐变 scrim，替代原整块圆角卡片底色。
                // 仅横屏启用；位于控制面板下层、不单独消费触摸，面板外点击/手势仍落到原手势层。
                // 随外层 AnimatedVisibility(showControls) 一起淡入淡出，控制条隐藏时不会残留。
                if (isLandscape) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(132.dp)
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Transparent,
                                    0.38f to Color(0x33000000),
                                    0.72f to Color(0x99000000),
                                    1f to Color(0xE6000000)
                                )
                            )
                    )
                }

                // 底部控制面板。
                // onGloballyPositioned 上报实测高度，手势层底部让位按它计算；面板空白点击可收起控制条。
                // 510：横屏手机宽度铺满并保留统一 HUD 横向边距，大屏用 960dp 上限避免过度拉伸；竖屏尺寸保持原样。
                Box(modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = controlsPanelBottomPad).widthIn(max = if (isLandscape) 960.dp else 360.dp).fillMaxWidth(if (isLandscape) 1f else 0.9f)
                        // 509：横屏去掉卡片底色与描边（改由底部渐变承托）；竖屏完整保留原卡片材质。
                        .then(
                            if (isLandscape) {
                                Modifier
                            } else {
                                Modifier
                                    .background(Color(0xB31A1A1A), RoundedCornerShape(16.dp))
                                    .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(16.dp))
                            }
                        )
                        .onGloballyPositioned { controlsPanelHeightPx = it.size.height }.clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { showControls = false }.padding(horizontal = if (isLandscape) landscapeHudHorizontalPadding else 12.dp, vertical = if (isLandscape) 6.dp else 4.dp)) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // 倍速直选条：点 1.0x 直接在控制条内展开，点一下目标档位就生效，不再走会被裁掉的浮层菜单
                        if (showSpeedMenu) {
                            Row(
                                // 这一行整体吃掉点击（空操作）：点偏到档位之间的缝里不该把整个控制条收掉
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp).clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) {},
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f).forEach { speed ->
                                    val selected = abs(playbackSpeed - speed) < 0.01f
                                    AppText(
                                        text = if (speed == 1.0f) "原速" else "${speed}x",
                                        color = if (selected) Color(0xFFFFD54F) else Color.White.copy(alpha = 0.7f),
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable {
                                                playbackSpeed = speed
                                                exoPlayer.setPlaybackParameters(PlaybackParameters(speed, 1.0f))
                                                pushLocalAction()
                                                showSpeedMenu = false
                                            }
                                            .padding(horizontal = 6.dp, vertical = 6.dp),
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AppText(text = formatSmartTime(currentPosition), color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(start = if (isLandscape) 13.dp else 6.dp))
                            var sliderWidth by remember { mutableStateOf(1f) }
                            val bufferedFraction = if (duration > 0) bufferedPosition.toFloat() / duration else 0f
                            val currentFraction = if (duration > 0) currentPosition.toFloat() / duration else 0f
                            val sliderDensity = LocalDensity.current
                            // 12dp 圆点半径为 6dp，轨道两端按半径内缩。
                            val trackInset = 6.dp
                            val trackInsetPx = with(sliderDensity) { trackInset.toPx() }
                            fun fractionAtSliderX(x: Float): Float {
                                val usableWidth = (sliderWidth - trackInsetPx * 2f).coerceAtLeast(1f)
                                return ((x - trackInsetPx) / usableWidth).coerceIn(0f, 1f)
                            }
                            Box(modifier = Modifier.weight(1f).padding(horizontal = 8.dp).height(32.dp).onSizeChanged { sliderWidth = it.width.toFloat() }
                                .pointerInput(duration) {
                                    detectTapGestures(
                                        onPress = { offset -> if (duration > 0) { isDraggingSeekBar = true; seekWasPlaying = exoPlayer.isPlaying; dragStartPosition = exoPlayer.currentPosition; val target = fractionAtSliderX(offset.x); currentPosition = (target * duration).toLong(); seekDeltaMillis = currentPosition - dragStartPosition } },
                                        onTap = { offset -> if (duration > 0) { val target = fractionAtSliderX(offset.x); val finalPos = (target * duration).toLong(); if (abs(finalPos - exoPlayer.currentPosition) > 1000L) { seekWasPlaying = exoPlayer.isPlaying; exoPlayer.seekTo(finalPos); lastSeekAt = System.currentTimeMillis(); if (partyState.active && partyState.isHost && WatchPartySession.peersNeedReady(currentFile.fid).isNotEmpty()) stagePartyPlayback() else pushLocalAction(pausedOverride = !seekWasPlaying) }; isDraggingSeekBar = false } }
                                    )
                                }.pointerInput(duration) {
                                    detectDragGestures(
                                        onDragStart = { offset -> if (duration > 0) { isDraggingSeekBar = true; seekWasPlaying = exoPlayer.isPlaying; dragStartPosition = exoPlayer.currentPosition; val target = fractionAtSliderX(offset.x); currentPosition = (target * duration).toLong(); seekDeltaMillis = currentPosition - dragStartPosition } },
                                        onDrag = { change, _ -> change.consume(); if (duration > 0) { val target = fractionAtSliderX(change.position.x); currentPosition = (target * duration).toLong(); seekDeltaMillis = currentPosition - dragStartPosition } },
                                        onDragEnd = { isDraggingSeekBar = false; if (abs(currentPosition - dragStartPosition) > 1000L) { exoPlayer.seekTo(currentPosition); lastSeekAt = System.currentTimeMillis(); saveProgressPoint(currentFile.fid, currentPosition); haptic.performHapticFeedback(HapticFeedbackType.LongPress); if (partyState.active && partyState.isHost && WatchPartySession.peersNeedReady(currentFile.fid).isNotEmpty()) stagePartyPlayback() else { if (seekWasPlaying) exoPlayer.play(); pushLocalAction(pausedOverride = !seekWasPlaying) } } else currentPosition = dragStartPosition },
                                        onDragCancel = { isDraggingSeekBar = false }
                                    )
                                }, contentAlignment = Alignment.Center
                            ) {
                                Canvas(modifier = Modifier.fillMaxWidth().height(12.dp)) {
                                    val progressY = size.height / 2f
                                    val trackHeight = 3.dp.toPx()
                                    val edgeInset = trackInset.toPx()
                                    val maxWidth = size.width - edgeInset * 2f
                                    drawLine(color = Color.White.copy(alpha = 0.2f), start = Offset(edgeInset, progressY), end = Offset(size.width - edgeInset, progressY), strokeWidth = trackHeight, cap = StrokeCap.Round)
                                    if (bufferedFraction > 0) drawLine(color = Color.White.copy(alpha = 0.5f), start = Offset(edgeInset, progressY), end = Offset(edgeInset + maxWidth * bufferedFraction.coerceIn(0f, 1f), progressY), strokeWidth = trackHeight, cap = StrokeCap.Round)
                                    if (currentFraction > 0) drawLine(color = Color.White, start = Offset(edgeInset, progressY), end = Offset(edgeInset + maxWidth * currentFraction.coerceIn(0f, 1f), progressY), strokeWidth = trackHeight, cap = StrokeCap.Round)
                                    drawCircle(
                                        color = Color.White,
                                        radius = 6.dp.toPx(),
                                        center = Offset(edgeInset + maxWidth * currentFraction.coerceIn(0f, 1f), progressY)
                                    )
                                }
                            }
                            AppText(text = formatSmartTime(duration), color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(end = 8.dp))
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        if (isLandscape) {
                            // 509 横屏改版（对齐爱优腾）：左下＝暂停/下一集，右下＝倍速/选集；
                            // 移除横屏“上一集”（回上一集走选集列表）；片头片尾手动标记移入右上角播放设置面板。
                            // 画中画/媒体通知/耳机的上一集（CONTROL_PREV、RemoteAction）不在此 UI，保持不变。
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { togglePlayPause(); pushLocalAction() }, modifier = Modifier.size(40.dp)) {
                                        Icon(
                                            painter = painterResource(if (isPlaying) R.drawable.ic_video_pause else R.drawable.ic_video_play),
                                            contentDescription = if (isPlaying) "暂停" else "播放",
                                            tint = Color.White,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                    IconButton(onClick = { val videos = sortedVideos; val idx = videos.indexOfFirst { it.fid == currentFile.fid }; if (idx != -1 && idx < videos.size - 1) viewModel.playVideo(context, latestSeries, videos[idx + 1]) }, modifier = Modifier.size(36.dp)) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_video_next),
                                            contentDescription = "下一集",
                                            tint = Color.White,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(text = formatVideoSpeedLabel(playbackSpeed), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(8.dp).combinedClickable(
                                        onClick = { showSpeedMenu = !showSpeedMenu },
                                        onLongClick = {
                                            // 长按秒回 1.0，不看菜单也能恢复
                                            playbackSpeed = 1.0f
                                            exoPlayer.setPlaybackParameters(PlaybackParameters(1.0f, 1.0f))
                                            pushLocalAction()
                                            showSpeedMenu = false
                                            playerToastMessage = "已恢复 1.0x"
                                        }
                                    ))
                                    AppText(text = "选集", color = Color.White, modifier = Modifier.padding(8.dp).clickable { showEpisodeDrawer = true })
                                }
                            }
                        } else {
                            // 竖屏保持 508 原布局与交互不变（含上一集；片头/片尾/选集原本就仅横屏显示）。
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(text = formatVideoSpeedLabel(playbackSpeed), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(8.dp).combinedClickable(
                                    onClick = { showSpeedMenu = !showSpeedMenu },
                                    onLongClick = {
                                        // 长按秒回 1.0，不看菜单也能恢复
                                        playbackSpeed = 1.0f
                                        exoPlayer.setPlaybackParameters(PlaybackParameters(1.0f, 1.0f))
                                        pushLocalAction()
                                        showSpeedMenu = false
                                        playerToastMessage = "已恢复 1.0x"
                                    }
                                ))
                                Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                                    if (isLandscape) AppText(text = if (introEndMs > 0) formatIntroOutro((introEndMs / 1000L).toInt()) else "片头", color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp).combinedClickable(
                                        onClick = {
                                            if (currentPosition > 0L) {
                                                introEndMs = currentPosition
                                                viewModel.saveSeasonIntroOutro(latestSeries.title, season, introEndMs, outroStartMs)
                                            }
                                        },
                                        onLongClick = {
                                            // 清空只清「当前剧当前季」的片头，片尾原样保留
                                            viewModel.clearSeasonIntroOutro(latestSeries.title, season, clearIntro = true)
                                            introEndMs = 0L
                                        }
                                    ))
                                    IconButton(onClick = { val videos = sortedVideos; val idx = videos.indexOfFirst { it.fid == currentFile.fid }; if (idx > 0) viewModel.playVideo(context, latestSeries, videos[idx - 1]) }, modifier = Modifier.size(36.dp)) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_video_previous),
                                            contentDescription = "上一集",
                                            tint = Color.White,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }
                                    IconButton(onClick = { togglePlayPause(); pushLocalAction() }, modifier = Modifier.size(40.dp)) {
                                        Icon(
                                            painter = painterResource(if (isPlaying) R.drawable.ic_video_pause else R.drawable.ic_video_play),
                                            contentDescription = if (isPlaying) "暂停" else "播放",
                                            tint = Color.White,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                    IconButton(onClick = { val videos = sortedVideos; val idx = videos.indexOfFirst { it.fid == currentFile.fid }; if (idx != -1 && idx < videos.size - 1) viewModel.playVideo(context, latestSeries, videos[idx + 1]) }, modifier = Modifier.size(36.dp)) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_video_next),
                                            contentDescription = "下一集",
                                            tint = Color.White,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }
                                    if (isLandscape) AppText(text = if (outroStartMs > 0 && duration > outroStartMs) formatIntroOutro(((duration - outroStartMs) / 1000L).toInt()) else "片尾", color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp).combinedClickable(
                                        onClick = {
                                            if (duration > 0 && currentPosition in 1 until duration) {
                                                outroStartMs = currentPosition
                                                viewModel.saveSeasonIntroOutro(latestSeries.title, season, introEndMs, outroStartMs)
                                                warnedFid = null
                                            }
                                        },
                                        onLongClick = {
                                            // 清空只清「当前剧当前季」的片尾，片头原样保留
                                            viewModel.clearSeasonIntroOutro(latestSeries.title, season, clearIntro = false)
                                            outroStartMs = 0L; warnedFid = null
                                        }
                                    ))
                                }
                                if (isLandscape) AppText(text = "选集", color = Color.White, modifier = Modifier.padding(8.dp).clickable { showEpisodeDrawer = true }) else Spacer(modifier = Modifier.width(32.dp))
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(visible = seekMessage != null, enter = fadeIn(animationSpec = tween(150)), exit = fadeOut(animationSpec = tween(200)), modifier = Modifier.align(Alignment.TopCenter).padding(top = if (isLandscape) 40.dp else 60.dp)) { Box(modifier = Modifier.background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(8.dp)).padding(horizontal = 16.dp, vertical = 8.dp)) { AppText(text = lastSeekMessage ?: "", color = Color.White, fontSize = 16.sp) } }

        if (showEpisodeDrawer) {
            Box(modifier = Modifier.fillMaxSize().clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { showEpisodeDrawer = false })
            AnimatedVisibility(visible = showEpisodeDrawer, enter = slideInHorizontally(initialOffsetX = { it }, animationSpec = tween(300)), exit = slideOutHorizontally(targetOffsetX = { it }, animationSpec = tween(300)), modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(280.dp)) {
                Surface(color = Color(0xEE1A1A1A), modifier = Modifier.fillMaxSize()) {
                    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        AppText("选集", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        IconButton(onClick = { showEpisodeDrawer = false }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_video_close),
                                contentDescription = "关闭",
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                        Spacer(modifier = Modifier.height(16.dp))
                        LazyColumn(state = episodeListState) {
                            items(sortedVideos) { file ->
                                val e = viewModel.extractEpisodeNumber(file.name, file.parsedInfo?.episode).takeIf { it > 0 }
                                val s = file.parsedInfo?.season ?: 1
                                val tmdbTitle = if (e != null) resolveEpisodeTitleOf(latestSeries, s, e) else null
                                val cleanTmdbTitle = tmdbTitle?.replace(Regex("^\\s*第\\s*\\d+\\s*集\\s*"), "")?.trim()
                                val label = if (e != null && latestSeries.category != "电影" && latestSeries.videos.size > 1) "第${e}集" + if (!cleanTmdbTitle.isNullOrBlank()) " $cleanTmdbTitle" else "" else if (latestSeries.videos.size == 1) latestSeries.title else (file.folderPath.lastOrNull() ?: file.name.substringBeforeLast("."))
                                val isCurrent = file.fid == currentFile.fid
                                AppText(text = label, color = if (isCurrent) Color.White else Color.Gray, fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal, fontSize = 15.sp, modifier = Modifier.fillMaxWidth().background(if (isCurrent) Color(0x33FFFFFF) else Color.Transparent, RoundedCornerShape(8.dp)).clickable { viewModel.playVideo(context, latestSeries, file); showEpisodeDrawer = false }.padding(vertical = 12.dp, horizontal = 8.dp))
                            }
                        }
                    }
                }
            }
        }

        if (showSettingsPanel) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { showSettingsPanel = false }
            )
            AnimatedVisibility(visible = showSettingsPanel, enter = slideInHorizontally(initialOffsetX = { it }, animationSpec = tween(300)), exit = slideOutHorizontally(targetOffsetX = { it }, animationSpec = tween(300)), modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(280.dp)) {
                Surface(color = Color(0xFF151515), modifier = Modifier.fillMaxSize()) {
                    Column(modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        AppText("播放设置", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        IconButton(onClick = { showSettingsPanel = false }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_video_close),
                                contentDescription = "关闭",
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                        Spacer(modifier = Modifier.height(16.dp))

                        // 510：片头片尾合并为紧凑卡；整行点击标记、整行长按清除，仅横屏使用。
                        if (isLandscape) {
                            AppText("片头片尾", color = Color.Gray, fontSize = 14.sp)
                            Spacer(modifier = Modifier.height(8.dp))

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.White.copy(alpha = 0.06f))
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .combinedClickable(
                                            onClick = {
                                                if (currentPosition > 0L) {
                                                    introEndMs = currentPosition
                                                    viewModel.saveSeasonIntroOutro(latestSeries.title, season, introEndMs, outroStartMs)
                                                }
                                            },
                                            onLongClick = {
                                                viewModel.clearSeasonIntroOutro(latestSeries.title, season, clearIntro = true)
                                                introEndMs = 0L
                                            }
                                        )
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        AppText("片头", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                        AppText(
                                            text = if (introEndMs > 0L)
                                                "时长 ${formatIntroOutro((introEndMs / 1000L).toInt())} · 点击更新，长按清除"
                                            else "点击标记当前位置，长按清除",
                                            color = Color(0xFF8A8F99),
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    AppText(
                                        text = if (introEndMs > 0L) formatSmartTime(introEndMs) else "未设置",
                                        color = Color.Gray,
                                        fontSize = 12.sp
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(1.dp)
                                        .background(Color.White.copy(alpha = 0.07f))
                                )

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .combinedClickable(
                                            onClick = {
                                                if (duration > 0 && currentPosition in 1 until duration) {
                                                    outroStartMs = currentPosition
                                                    viewModel.saveSeasonIntroOutro(latestSeries.title, season, introEndMs, outroStartMs)
                                                    warnedFid = null
                                                }
                                            },
                                            onLongClick = {
                                                viewModel.clearSeasonIntroOutro(latestSeries.title, season, clearIntro = false)
                                                outroStartMs = 0L
                                                warnedFid = null
                                            }
                                        )
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        AppText("片尾", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                        AppText(
                                            text = if (outroStartMs > 0L && duration > outroStartMs)
                                                "剩余 ${formatIntroOutro(((duration - outroStartMs) / 1000L).toInt())} · 点击更新，长按清除"
                                            else "点击标记当前位置，长按清除",
                                            color = Color(0xFF8A8F99),
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    AppText(
                                        text = if (outroStartMs > 0L && duration > outroStartMs) formatSmartTime(outroStartMs) else "未设置",
                                        color = Color.Gray,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                        }

                        Spacer(modifier = Modifier.height(8.dp)); AppText("音频轨道", color = Color.Gray, fontSize = 14.sp)
                        audioTracks.forEachIndexed { index, trackGroup -> val format = trackGroup.getTrackFormat(0); val rawLabel = format.label ?: format.language ?: "音轨 ${index + 1}"; val ch = format.channelCount; val kind = when { ch >= 6 -> "环绕"; ch == 2 -> "立体声"; ch == 1 -> "单声道"; ch > 2 -> "${ch}声道"; else -> "" }; val label = if (kind.isBlank()) rawLabel else "$rawLabel · $kind"; val isSelected = remember(trackSelectionVersion, audioTracks) { trackGroup.isTrackSelected(0) }; Row(modifier = Modifier.fillMaxWidth().clickable { userPickedAudio = true; exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon().setOverrideForType(TrackSelectionOverride(trackGroup.mediaTrackGroup, 0)).build(); trackSelectionVersion++; playerToastMessage = "已切换至 $rawLabel" }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) { AppText(label, color = if (isSelected) Color.White else Color.Gray, fontSize = 15.sp, modifier = Modifier.weight(1f)) } }
                        Spacer(modifier = Modifier.height(16.dp)); AppText("字幕轨道", color = Color.Gray, fontSize = 14.sp)
                        textTracks.forEachIndexed { index, trackGroup -> val format = trackGroup.getTrackFormat(0); val label = format.label ?: format.language ?: "字幕 ${index + 1}"; val isSelected = remember(trackSelectionVersion, textTracks) { trackGroup.isTrackSelected(0) }; Row(modifier = Modifier.fillMaxWidth().clickable { exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon().setOverrideForType(TrackSelectionOverride(trackGroup.mediaTrackGroup, 0)).build(); trackSelectionVersion++; playerToastMessage = "已切换至 $label" }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) { AppText(label, color = if (isSelected) Color.White else Color.Gray, fontSize = 15.sp, modifier = Modifier.weight(1f)) } }
                    }
                }
            }
        }

        if (waitForInitialLandscape) {
            Box(modifier = Modifier.fillMaxSize().background(Color.Black))
        }
    }
}

@Composable
fun AnimatedLoadingDots(color: Color, fontSize: androidx.compose.ui.unit.TextUnit, text: String = "正在加载中") {
    val transition = rememberInfiniteTransition(label = "loadingDots")
    val textStyle = TextStyle(color = color, fontSize = fontSize, shadow = if (color == Color.Black) null else Shadow(color = Color.Black.copy(alpha = 0.8f), offset = Offset(1f, 1f), blurRadius = 4f))
    val dot1Y by transition.animateFloat(initialValue = 0f, targetValue = 1f, animationSpec = infiniteRepeatable(animation = keyframes { durationMillis = 1200; 0f at 0 using LinearEasing; 1f at 300 using LinearEasing; 0f at 600 using LinearEasing; 0f at 1200 using LinearEasing }), label = "dot1")
    val dot2Y by transition.animateFloat(initialValue = 0f, targetValue = 1f, animationSpec = infiniteRepeatable(animation = keyframes { durationMillis = 1200; 0f at 0 using LinearEasing; 0f at 100 using LinearEasing; 1f at 400 using LinearEasing; 0f at 700 using LinearEasing; 0f at 1200 using LinearEasing }), label = "dot2")
    val dot3Y by transition.animateFloat(initialValue = 0f, targetValue = 1f, animationSpec = infiniteRepeatable(animation = keyframes { durationMillis = 1200; 0f at 0 using LinearEasing; 0f at 200 using LinearEasing; 1f at 500 using LinearEasing; 0f at 800 using LinearEasing; 0f at 1200 using LinearEasing }), label = "dot3")
    Row(verticalAlignment = Alignment.CenterVertically) {
        AppText(text, color = color, fontSize = fontSize, style = textStyle)
        Box(modifier = Modifier.width(20.dp).padding(start = 2.dp)) { Row { AppText(".", color = color, fontSize = fontSize, style = textStyle, modifier = Modifier.offset(y = (-4 * dot1Y).dp)); AppText(".", color = color, fontSize = fontSize, style = textStyle, modifier = Modifier.offset(y = (-4 * dot2Y).dp)); AppText(".", color = color, fontSize = fontSize, style = textStyle, modifier = Modifier.offset(y = (-4 * dot3Y).dp)) } }
    }
}

private fun formatSmartTime(ms: Long): String {
    if (ms <= 0) return "00:00"
    val totalSeconds = ms / 1000; val hours = totalSeconds / 3600; val minutes = (totalSeconds % 3600) / 60; val seconds = totalSeconds % 60
    return if (hours > 0) String.format("%02d:%02d:%02d", hours, minutes, seconds) else String.format("%02d:%02d", minutes, seconds)
}

private fun formatDeltaTime(seconds: Long): String {
    if (seconds <= 0) return "0s"
    val h = seconds / 3600; val m = (seconds % 3600) / 60; val s = seconds % 60
    return buildString { if (h > 0) append("${h}h"); if (m > 0) append("${m}m"); if (s > 0 || (h == 0L && m == 0L)) append("${s}s") }
}

private fun buildVideoMediaMetadata(
    title: String,
    artworkUrl: String?,
    artworkBytes: ByteArray?
): MediaMetadata {
    val builder = MediaMetadata.Builder().setTitle(title)
    if (!artworkUrl.isNullOrBlank()) {
        builder.setArtworkUri(android.net.Uri.parse(artworkUrl))
    }
    if (artworkBytes != null) {
        builder.setArtworkData(artworkBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
    }
    return builder.build()
}

private fun formatVideoSpeedLabel(speed: Float): String {
    if (abs(speed - 1f) < 0.01f) return "倍数"
    val hundredths = (speed * 100).roundToInt()
    return if (hundredths % 100 == 0) {
        "${hundredths / 100}X"
    } else {
        val integerPart = hundredths / 100
        val fractionPart = (hundredths % 100)
            .toString()
            .padStart(2, '0')
            .trimEnd('0')
        "${integerPart}.$fractionPart"
    }
}

private fun formatIntroOutro(seconds: Int): String {
    if (seconds <= 0) return "0秒"
    val h = seconds / 3600; val m = (seconds % 3600) / 60; val s = seconds % 60
    return buildString { if (h > 0) append("${h}小时"); if (m > 0) append("${m}分"); if (s > 0 || (h == 0 && m == 0)) append("${s}秒") }
}

private fun Context.findActivity(): Activity? {
    var context = this
    while (context is android.content.ContextWrapper) { if (context is Activity) return context; context = context.baseContext }
    return null
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SeriesPosterCard(series: MediaSeries, isScraping: Boolean = false, onClick: () -> Unit, onLongClick: () -> Unit) {
    Column(modifier = Modifier.width(110.dp).combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
        Box(modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(Color(0xFFE0E0E0)), contentAlignment = Alignment.Center) {
            if (series.posterUrl != null) AsyncImage(imageLoader = VideoImageCache.imageLoader, model = series.posterUrl, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else {
                if (isScraping) Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Color.Gray, modifier = Modifier.size(24.dp), strokeWidth = 2.dp) }
                else AppText("长按修正", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
            }
            if (series.rating != null) AppText(text = series.rating, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, style = TextStyle(shadow = Shadow(color = Color.Black, offset = Offset(1f, 1f), blurRadius = 3f)), modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp))
        }
        AppText(text = series.title, maxLines = 1, modifier = Modifier.padding(top = 4.dp).basicMarquee(), style = MaterialTheme.typography.bodyMedium)
        val seasons = series.videos.mapNotNull { it.parsedInfo?.season }.distinct().size
        if (series.videos.size == 1 || series.category == "电影") AppText(text = series.year?.toString() ?: "电影", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
        else if (seasons > 1) AppText(text = "共 $seasons 季", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
        else AppText(text = "共 1 季", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaDetailScreen(
    series: MediaSeries, allSeries: List<MediaSeries>, isScraping: Boolean = false, onBack: () -> Unit,
    onPlay: (MediaSeries, QuarkFile) -> Unit, onLongClickPoster: (MediaSeries) -> Unit, onSelectSeries: (MediaSeries) -> Unit
) {
    val viewModel: VideoScraperViewModel = koinViewModel()
    val videoSettingsRepository = koinInject<VideoSettingsRepository>()
    val context = LocalContext.current
    val activity = context.findActivity()
    val view = LocalView.current

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var showAllEpisodesDialog by remember { mutableStateOf(false) }
    // 离线下载：长按某集弹出的菜单、以及本剧的下载管理页
    var episodeMenuFile by remember { mutableStateOf<QuarkFile?>(null) }
    var showDownloadsPage by remember { mutableStateOf(false) }
    // 「全部剧集」：默认纯浏览，点「多选」才进选择态；还能跳到第 N 集
    var allEpisodesSelecting by remember { mutableStateOf(false) }
    val allEpisodesPicked = remember { mutableStateListOf<String>() }
    val offlineItems by io.legado.app.ui.main.video.offline.VideoOffline.items.collectAsStateWithLifecycle()
    val offlineDoneOfSeries = remember(offlineItems, series.title) {
        offlineItems.filter { it.seriesTitle == series.title && it.status == io.legado.app.ui.main.video.offline.OfflineEpisode.Status.DONE }
    }

    DisposableEffect(Unit) {
        val window = activity?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            WindowCompat.setDecorFitsSystemWindows(window, false)
            controller.hide(WindowInsetsCompat.Type.navigationBars())
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        onDispose {
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                WindowCompat.setDecorFitsSystemWindows(window, true)
                controller.show(WindowInsetsCompat.Type.navigationBars())
                window.decorView.requestApplyInsets()
            }
        }
    }

    val relatedSeries = remember(series, allSeries) {
        if (series.groupName.isNullOrBlank()) emptyList() else allSeries.filter { it.groupName == series.groupName && it.id != series.id }
    }

    val currentSeasonVideos = remember(series) {
        series.videos.sortedWith(
            compareBy<QuarkFile> { viewModel.extractEpisodeNumber(it.name, it.parsedInfo?.episode) }
                .thenBy { it.name }
        )
    }

    val latestWatchedFid = remember(uiState.playUrl, videoSettingsRepository.recentWatchedVideos, series.title) {
        try {
            val jsonArray = JSONArray(videoSettingsRepository.recentWatchedVideos)
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                if (obj.optString("seriesTitle") == series.title) {
                    return@remember obj.optString("fid")
                }
            }
        } catch (e: Exception) {}
        null
    }

    val latestWatchedInCurrentSeason = remember(currentSeasonVideos, uiState.playUrl, latestWatchedFid) {
        val matchedFile = latestWatchedFid?.let { fid -> currentSeasonVideos.find { it.fid == fid } }
        matchedFile ?: currentSeasonVideos.maxByOrNull { viewModel.getVideoProgress(it.fid) }
    }

    val hasProgressInCurrentSeason = remember(latestWatchedInCurrentSeason, uiState.playUrl) {
        latestWatchedInCurrentSeason != null && viewModel.getVideoProgress(latestWatchedInCurrentSeason.fid) > 0
    }

    val targetPlayFile = if (hasProgressInCurrentSeason && latestWatchedInCurrentSeason != null) latestWatchedInCurrentSeason else currentSeasonVideos.firstOrNull()

    val playBtnText = remember(targetPlayFile, series, uiState.playUrl) {
        if (targetPlayFile != null && viewModel.getVideoProgress(targetPlayFile.fid) > 0) {
            val ep = viewModel.extractEpisodeNumber(targetPlayFile.name, targetPlayFile.parsedInfo?.episode).takeIf { it > 0 }
            if (ep != null && series.category != "电影" && series.videos.size > 1) "继续播放 第${ep}集" else "继续播放"
        } else "播放"
    }

    val listState = rememberLazyListState()

    LazyColumn(state = listState, modifier = Modifier.fillMaxSize().background(Color.White), contentPadding = PaddingValues(bottom = 100.dp)) {
        item {
            Box(modifier = Modifier.fillMaxWidth().height(350.dp)) {
                val bgUrl = series.backdropUrl ?: series.posterUrl
                if (bgUrl != null) {
                    AsyncImage(imageLoader = VideoImageCache.imageLoader, model = bgUrl, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Box(modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.White), startY = 200f, endY = 900f)))
                } else Box(modifier = Modifier.fillMaxSize().background(Color.LightGray))
                Row(modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.Black) }
                    IconButton(onClick = { onLongClickPoster(series) }) { Icon(Icons.Default.Edit, contentDescription = "编辑", tint = Color.Black) }
                }
            }
        }
        item {
            Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                AppText(text = series.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                    if (series.rating != null) { Icon(Icons.Default.Star, null, tint = Color(0xFFFFC107), modifier = Modifier.size(16.dp)); AppText(text = " ${series.rating} ", style = MaterialTheme.typography.bodyMedium); AppText(text = " | ", color = Color.Gray) }
                    AppText(text = "${series.year ?: ""}", style = MaterialTheme.typography.bodyMedium)
                    AppText(text = " | ${series.category}", style = MaterialTheme.typography.bodyMedium, color = Color.Gray)
                }
                Button(onClick = { targetPlayFile?.let { onPlay(series, it) } }, modifier = Modifier.fillMaxWidth().height(50.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF333333))) {
                    Icon(Icons.Default.PlayArrow, null, tint = Color.White); AppText(text = " $playBtnText", color = Color.White, style = MaterialTheme.typography.titleMedium)
                }
                AppText(text = "剧情简介", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp))
                AppText(text = series.overview ?: "暂无简介", style = MaterialTheme.typography.bodyMedium, color = Color.DarkGray, modifier = Modifier.padding(top = 8.dp))
            }
        }
        item {
            Row(modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 24.dp, bottom = 8.dp, end = 16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                AppText(text = "剧集/视频列表", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (currentSeasonVideos.size > 10) AppText(text = "共 ${currentSeasonVideos.size} 集，查看全部 >", style = MaterialTheme.typography.bodySmall, color = Color.Gray, modifier = Modifier.clickable { showAllEpisodesDialog = true })
                }
            }
        }
        item {
            if (currentSeasonVideos.isEmpty() && !isScraping) { Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { AppText("暂无可用视频源或解析失败", color = Color.Gray) } }
            else {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(currentSeasonVideos.take(10)) { file ->
                        val e = viewModel.extractEpisodeNumber(file.name, file.parsedInfo?.episode).takeIf { it > 0 }
                        val s = file.parsedInfo?.season ?: 1
                        val tmdbTitle = if (e != null) resolveEpisodeTitleOf(series, s, e) else null
                        val cleanTmdbTitle = tmdbTitle?.replace(Regex("^\\s*第\\s*\\d+\\s*集\\s*"), "")?.trim()
                        val stillUrl = if (e != null) resolveEpisodeStillOf(series, s, e) else null
                        val label = if (e != null && series.category != "电影" && series.videos.size > 1) "第${e}集" + if (!cleanTmdbTitle.isNullOrBlank()) " $cleanTmdbTitle" else "" else if (series.videos.size == 1) series.title else (file.folderPath.lastOrNull() ?: file.name.substringBeforeLast("."))
                        // 单集（电影/剧场版）没有分集剧照：直接用详情页顶部那张横版背景图当封面，
                        // 保证是横版而不是竖排海报；确实没有背景图才退回竖版海报（仍按 16:9 居中裁切），
                        // 两者都没有才保留灰底+播放箭头。
                        val isSingleVideo = series.videos.size == 1 || series.category == "电影"
                        val coverUrl = if (isSingleVideo) (series.backdropUrl ?: series.posterUrl) else stillUrl
                        Column(modifier = Modifier.width(160.dp).combinedClickable(onClick = { onPlay(series, file) }, onLongClick = { episodeMenuFile = file })) {
                            Box(modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(Color(0xFFE0E0E0)), contentAlignment = Alignment.Center) {
                                if (coverUrl != null) AsyncImage(imageLoader = VideoImageCache.imageLoader, model = coverUrl, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Icon(Icons.Default.PlayArrow, null, tint = Color.White)
                            }
                            AppText(text = label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        item {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppText(text = "离线观看", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    AppText(
                        text = "管理 >",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.Gray,
                        modifier = Modifier.clickable { showDownloadsPage = true }.padding(4.dp),
                    )
                }
                AppText(
                    text = if (offlineDoneOfSeries.isEmpty()) {
                        "还没下载。长按上面某一集，可以只下这一集，或者下整季"
                    } else {
                        "已下载 ${offlineDoneOfSeries.size} 集 · ${io.legado.app.ui.main.video.offline.VideoOffline.formatSize(offlineDoneOfSeries.sumOf { it.doneBytes })}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (offlineDoneOfSeries.isEmpty()) Color(0xFF999999) else Color(0xFF444444),
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        if (relatedSeries.isNotEmpty()) {
            item { AppText(text = "系列其他影片", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp)) }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(relatedSeries) { relSeries ->
                        Column(modifier = Modifier.width(110.dp).clickable { onSelectSeries(relSeries) }) {
                            Box(modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(Color(0xFFE0E0E0)), contentAlignment = Alignment.Center) {
                                if (relSeries.posterUrl != null) AsyncImage(imageLoader = VideoImageCache.imageLoader, model = relSeries.posterUrl, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else AppText("无海报", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
                                if (relSeries.rating != null) AppText(text = relSeries.rating, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, style = TextStyle(shadow = Shadow(color = Color.Black, offset = Offset(1f, 1f), blurRadius = 3f)), modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp))
                            }
                            AppText(text = relSeries.title, maxLines = 1, modifier = Modifier.padding(top = 4.dp).basicMarquee(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        item {
            Column(modifier = Modifier.fillMaxWidth().background(Color(0xFFF5F5F5)).padding(16.dp).padding(top = 24.dp)) {
                AppText(text = "文件信息", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                val infoFile = targetPlayFile ?: series.videos.firstOrNull()
                infoFile?.let { firstFile ->
                    AppText(text = firstFile.name, style = MaterialTheme.typography.bodySmall, color = Color.Gray, modifier = Modifier.padding(top = 8.dp))
                    val deepestFile = series.videos.maxByOrNull { it.folderPath.size } ?: firstFile
                    var pathStr = deepestFile.folderPath.joinToString("/")
                    if (!pathStr.startsWith("/")) pathStr = "/$pathStr"
                    AppText(text = "夸克网盘: $pathStr", style = MaterialTheme.typography.bodySmall, color = Color.Gray, modifier = Modifier.padding(top = 4.dp))
                    val sizeInBytes = firstFile.size; val sizeInMB = sizeInBytes / (1024f * 1024f)
                    val sizeText = if (sizeInMB >= 1024f) String.format(Locale.getDefault(), "%.2f GB", sizeInMB / 1024f) else String.format(Locale.getDefault(), "%.1f MB", sizeInMB)
                    AppText(text = "共 ${series.videos.size} 集 | $sizeText (单集)", style = MaterialTheme.typography.bodySmall, color = Color.Gray, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }

    // 长按某一集：从这集播放 / 只下这一集 / 下本季剩余 / 已下载的可以删掉这一集
    episodeMenuFile?.let { file ->
        val epNo = viewModel.extractEpisodeNumber(file.name, file.parsedInfo?.episode).takeIf { it > 0 }
        val season = file.parsedInfo?.season ?: 1
        val tmdb = if (epNo != null) resolveEpisodeTitleOf(series, season, epNo) else null
        val cleanTmdb = tmdb?.replace(Regex("^\\s*第\\s*\\d+\\s*集\\s*"), "")?.trim()
        val menuLabel = if (epNo != null && series.category != "电影" && series.videos.size > 1) {
            "第${epNo}集" + if (!cleanTmdb.isNullOrBlank()) " $cleanTmdb" else ""
        } else file.name.substringBeforeLast(".")
        val labelOf: (QuarkFile) -> String = { f ->
            val e = viewModel.extractEpisodeNumber(f.name, f.parsedInfo?.episode).takeIf { it > 0 }
            val s = f.parsedInfo?.season ?: 1
            val t = if (e != null) resolveEpisodeTitleOf(series, s, e) else null
            val c = t?.replace(Regex("^\\s*第\\s*\\d+\\s*集\\s*"), "")?.trim()
            if (e != null && series.category != "电影" && series.videos.size > 1) {
                "第${e}集" + if (!c.isNullOrBlank()) " $c" else ""
            } else f.name.substringBeforeLast(".")
        }
        val remainFiles = currentSeasonVideos.dropWhile { it.fid != file.fid }
        val remainCount = remainFiles.count { VideoOffline.find(it.fid)?.status != OfflineEpisode.Status.DONE }
        val thisDone = VideoOffline.find(file.fid)?.status == OfflineEpisode.Status.DONE
        val startDownload: (List<QuarkFile>) -> Unit = { files ->
            // 只在移动数据时提醒一次，同一集不重复弹（Toast 自己 2 秒就淡出）
            if (VideoOffline.isMobileNetwork() && mobileHintShown.add(file.fid)) {
                val sizeText = if (file.size > 0) "本集约 ${VideoOffline.formatSize(file.size)}" else "大小未知"
                Toast.makeText(context, "正在使用移动数据，$sizeText", Toast.LENGTH_SHORT).show()
            }
            VideoOffline.enqueue(series, files, labelOf)
            Toast.makeText(context, if (files.size > 1) "已加入下载队列（${files.size} 集）" else "已加入下载队列", Toast.LENGTH_SHORT).show()
        }
        AlertDialog(
            onDismissRequest = { episodeMenuFile = null },
            title = { AppText(menuLabel, fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    EpisodeMenuItem("从这集播放") { episodeMenuFile = null; onPlay(series, file) }
                    if (!thisDone) {
                        EpisodeMenuItem("只下载这一集") { episodeMenuFile = null; startDownload(listOf(file)) }
                        if (remainCount > 0) {
                            EpisodeMenuItem("下载本季剩余 ${remainCount} 集") {
                                episodeMenuFile = null
                                startDownload(remainFiles)
                            }
                        }
                    } else {
                        EpisodeMenuItem("这一集已下载，可以离线看") { episodeMenuFile = null; onPlay(series, file) }
                        EpisodeMenuItem("删除这一集的下载", Color(0xFFD32F2F)) {
                            episodeMenuFile = null
                            if (!VideoOffline.removeOne(file.fid)) {
                                Toast.makeText(context, "正在播放，返回后删除", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { episodeMenuFile = null }) { AppText("取消", color = Color.Gray) }
            },
        )
    }

    if (showDownloadsPage) {
        Dialog(
            onDismissRequest = { showDownloadsPage = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            io.legado.app.ui.main.video.offline.VideoDownloadsScreen(
                seriesTitle = series.title,
                onBack = { showDownloadsPage = false },
                onPlayEpisode = { episode ->
                    val started = runCatching {
                        viewModel.playOfflineEpisode(episode.fid)
                    }.getOrDefault(false)
                    if (started) {
                        showDownloadsPage = false
                    } else {
                        android.widget.Toast.makeText(
                            context,
                            "本地视频文件不存在，可能已被清理",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                },
            )
        }
    }

    if (showAllEpisodesDialog) {
        Dialog(onDismissRequest = {
            showAllEpisodesDialog = false
            allEpisodesSelecting = false
            allEpisodesPicked.clear()
        }) {
            Surface(shape = RoundedCornerShape(24.dp), color = Color.White, modifier = Modifier.fillMaxWidth().heightIn(max = 600.dp).navigationBarsPadding()) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        AppText("全部剧集 (${currentSeasonVideos.size})", color = Color(0xFF1A1A1A), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // 默认纯浏览，不显示多选按钮；长按某一集才进入选择态，此时出现「完成」退出
                            if (allEpisodesSelecting) {
                                AppText(
                                    text = "完成",
                                    color = Color(0xFF333333),
                                    fontSize = 14.sp,
                                    modifier = Modifier.clickable {
                                        allEpisodesSelecting = false
                                        allEpisodesPicked.clear()
                                    }.padding(8.dp),
                                )
                            }
                            IconButton(onClick = {
                                showAllEpisodesDialog = false
                                allEpisodesSelecting = false
                                allEpisodesPicked.clear()
                            }) { Icon(Icons.Default.Close, contentDescription = "关闭", tint = Color(0xFF999999)) }
                        }
                    }

                    val allEpisodesGridState = rememberLazyGridState()
                    val currentPlayingIndex = currentSeasonVideos.indexOfFirst { it.fid == (targetPlayFile?.fid ?: "") }
                    LaunchedEffect(Unit) {
                        if (currentPlayingIndex != -1) {
                            allEpisodesGridState.scrollToItem(currentPlayingIndex)
                        }
                    }

                    LazyVerticalGrid(
                        state = allEpisodesGridState,
                        modifier = Modifier.weight(1f),
                        columns = GridCells.Fixed(4),
                        contentPadding = PaddingValues(top = 8.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(currentSeasonVideos) { file ->
                            val e = viewModel.extractEpisodeNumber(file.name, file.parsedInfo?.episode).takeIf { it > 0 }
                            val label = if (e != null && series.category != "电影" && series.videos.size > 1) "第${e}集" else if (series.videos.size == 1) series.title else (file.folderPath.lastOrNull() ?: file.name.substringBeforeLast("."))
                            val isCurrent = file.fid == (targetPlayFile?.fid ?: "")
                            val picked = allEpisodesPicked.contains(file.fid)
                            val downloaded = VideoOffline.find(file.fid)?.status == OfflineEpisode.Status.DONE
                            val bg = when {
                                allEpisodesSelecting && picked -> Color(0xFF333333)
                                isCurrent -> Color(0xFFEDEDED)
                                else -> Color(0xFFF5F5F5)
                            }
                            val fg = when {
                                allEpisodesSelecting && picked -> Color.White
                                isCurrent -> Color(0xFF333333)
                                else -> Color(0xFF333333)
                            }
                            // 外层不裁剪，给右下角外凸的下载角标留出空间；内层才是按钮背景和点击区。
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(40.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(bg)
                                        .then(
                                            if (isCurrent) Modifier.border(1.5.dp, Color(0xFF333333), RoundedCornerShape(12.dp))
                                            else Modifier
                                        )
                                        .combinedClickable(
                                            onClick = {
                                                if (allEpisodesSelecting) {
                                                    if (picked) allEpisodesPicked.remove(file.fid) else allEpisodesPicked.add(file.fid)
                                                } else {
                                                    showAllEpisodesDialog = false
                                                    onPlay(series, file)
                                                }
                                            },
                                            onLongClick = {
                                                // 长按进入选择态并自动勾上这一集
                                                allEpisodesSelecting = true
                                                if (!picked) allEpisodesPicked.add(file.fid)
                                            },
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    AppText(
                                        text = label,
                                        color = fg,
                                        fontSize = 14.sp,
                                        fontWeight = if (isCurrent || picked) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        autoSize = TextAutoSize.StepBased(
                                            minFontSize = 10.sp,
                                            maxFontSize = 14.sp,
                                            stepSize = 0.5.sp,
                                        ),
                                        modifier = Modifier.padding(horizontal = 8.dp),
                                    )
                                }
                                if (downloaded) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .offset(x = 3.dp, y = 3.dp)
                                            .size(16.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFF111111))
                                            .border(1.5.dp, Color.White, CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = "已下载",
                                            tint = Color.White,
                                            modifier = Modifier.size(10.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 选择态底部：已选几集、大概多大，一键下载
                    if (allEpisodesSelecting) {
                        val pickedFiles = currentSeasonVideos.filter { allEpisodesPicked.contains(it.fid) }
                        val pickedBytes = pickedFiles.sumOf { if (it.size > 0) it.size else 0L }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                            AppText(
                                text = if (pickedFiles.isEmpty()) "点上面的集数来选" else
                                    "已选 ${pickedFiles.size} 集" + if (pickedBytes > 0) " · 约 ${VideoOffline.formatSize(pickedBytes)}" else "",
                                color = Color(0xFF666666),
                                fontSize = 13.sp,
                                modifier = Modifier.weight(1f),
                            )
                            Button(
                                onClick = {
                                    if (VideoOffline.isMobileNetwork() && pickedFiles.firstOrNull()?.let { mobileHintShown.add(it.fid) } != false) {
                                        Toast.makeText(context, "正在使用移动数据", Toast.LENGTH_SHORT).show()
                                    }
                                    val labelOf: (QuarkFile) -> String = { f ->
                                        val ep = viewModel.extractEpisodeNumber(f.name, f.parsedInfo?.episode).takeIf { it > 0 }
                                        val s = f.parsedInfo?.season ?: 1
                                        val t = if (ep != null) resolveEpisodeTitleOf(series, s, ep) else null
                                        val c = t?.replace(Regex("^\\s*第\\s*\\d+\\s*集\\s*"), "")?.trim()
                                        if (ep != null && series.category != "电影" && series.videos.size > 1) {
                                            "第${ep}集" + if (!c.isNullOrBlank()) " $c" else ""
                                        } else f.name.substringBeforeLast(".")
                                    }
                                    VideoOffline.enqueue(series, pickedFiles, labelOf)
                                    Toast.makeText(context, "已加入下载队列（${pickedFiles.size} 集）", Toast.LENGTH_SHORT).show()
                                    allEpisodesSelecting = false
                                    allEpisodesPicked.clear()
                                    showAllEpisodesDialog = false
                                },
                                enabled = pickedFiles.isNotEmpty(),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF333333)),
                            ) { AppText("下载", color = Color.White, fontSize = 14.sp) }
                        }
                    }
                }
            }
        }
    }
}

/** 长按菜单里的一行 */
@Composable
private fun EpisodeMenuItem(
    text: String,
    color: Color = Color(0xFF222222),
    onClick: () -> Unit,
) {
    AppText(
        text = text,
        color = color,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 14.dp),
    )
}

/** 移动数据提醒：同一集只提醒一次（本次运行内） */
private val mobileHintShown = mutableSetOf<String>()

/** 判断是否为物理上不支持变速的压缩音轨（AC3/EAC3/DTS/TrueHD/MLP），用于给用户明确提示 */
private fun isSpeedUnsupportedAudioMime(mime: String?): Boolean {
    if (mime.isNullOrBlank()) return false
    val m = mime.lowercase()
    return m.contains("ac3") || m.contains("eac3") || m.contains("dts") || m.contains("truehd") || m.contains("mlp")
}

/** 设备是否自带压缩音轨解码器（AC3/EAC3/DTS/TrueHD）：杜比机型通常自带，可把直通改成解码 */
private fun hasCompressedAudioDecoder(): Boolean = try {
    val list = android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS)
    list.codecInfos.any { info ->
        !info.isEncoder && info.supportedTypes.any { t ->
            val lower = t.lowercase()
            lower == "audio/ac3" || lower == "audio/eac3" || lower == "audio/dca" || lower == "audio/true-hd"
        }
    }
} catch (e: Exception) {
    false
}

/**
 * 构造播放器工厂（纯系统解码，零第三方解码实现）：
 * 1) 音频能力只声明 PCM，禁用 AC3/EAC3/DTS 编码直通 —— 官方明确「直通/隧道模式下无法变速」；
 * 2) 声道上限压到 2，避免多声道走进系统空间音频管线；
 * 3) 打开 AudioTrack 的 playbackParams，硬解出的 PCM 才能被倍速。
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun buildVideoRenderersFactory(
    context: Context,
    loudnessProcessor: LoudnessGainProcessor
): DefaultRenderersFactory {
    // 声道上限按「这台设备最终能出几个声道」定，而不是 AudioCapabilities 宣称的能力：
    // 小米 13 宣称 ≥6，但喇叭只有两个声道，5.1 会被 AudioFlinger 降混、电平被压掉 → 只开 2 声道，交给解码器按标准系数降混
    val outputChannels = resolveOutputChannelLimit(context)
    // 光把 AudioCapabilities 写成 2 是压不住声道的：AudioSink 建 AudioTrack 时只认输入 Format 的 channelCount，
    // capabilities 里的声道数只影响「支持哪些编码 / 能否直通」。所以要真降混，必须在 sink 前挂一个混音处理器，
    // 按 AC3 参考系数把 5.1/7.1 混成 2.0 再交给 AudioFlinger（这一步同时绕开了系统那层不可控的降混）。
    val downmixProcessor = if (outputChannels < 6) {
        // 之前为了防削顶整体压了 -3dB(0.7071)，实际听感比系统播放器小一截；
        // 5.1/7.1 的系数本身已按能量分配，不再额外压电平，保持和普通媒体一致的响度。
        // 2.0 仍是单位矩阵直通，不受影响。
        val downmixGain = 1.0f
        ChannelMixingAudioProcessor().apply {
            // 注意：只要处理器挂上去，每一种输入声道数都必须有对应矩阵，否则 onConfigure 会抛 UnhandledAudioFormatException。
            // 曾经只登记 1~6 和 8，结果杜比全景声音轨（解码成 12 声道）一切换就让整条音轨报错播不出来，
            // 现在 1~16 全覆盖（含 6.1/7.1/7.1.4），系数规则见 DownmixMatrices.kt。
            downmixSourceCounts().forEach { src ->
                runCatching { putChannelMixingMatrix(buildDownmixMatrix(src, downmixGain)) }
            }
        }
    } else {
        null
    }
    val factory = object : DefaultRenderersFactory(context) {
        override fun buildAudioSink(
            context: Context,
            enableFloatOutput: Boolean,
            enableAudioTrackPlaybackParams: Boolean
        ): AudioSink {
            // 音频链只剩：降混 → 响度匹配（阶段二：自适应 LUFS + 软限幅）
            val processors = listOfNotNull(downmixProcessor, loudnessProcessor)
            return DefaultAudioSink.Builder(context)
                .setAudioCapabilities(AudioCapabilities(intArrayOf(C.ENCODING_PCM_16BIT), outputChannels))
                .apply { if (processors.isNotEmpty()) setAudioProcessors(processors.toTypedArray()) }
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .build()
        }

        // 注：DRC 判定实验用的替换渲染器与峰值测量器均已撤除，正片音频链固定为：
        // 降混 → 声纹采集 → 响度匹配（自适应 LUFS），不再有任何调试开关。
    }
    // 只声明 PCM 16bit，就不再要浮点输出（原先「要浮点」和「只声明 16bit」两处说法不一致）
    factory.setEnableAudioFloatOutput(false)
    return factory
}

/**
 * 这台设备「最终能出几个声道」，决定 5.1 是「解码端降混」还是「原样输出」。
 *
 * 不能用 AudioCapabilities.maxChannelCount 判断：它只表示这个 AudioTrack 配置能被接受，
 * 小米 13 会报 ≥6，但内置喇叭只有两声道，最后仍由 AudioFlinger 降混（音量就是在这一层掉的）。
 * 这里只认当前媒体输出设备自己声明的 channelCounts：
 *  - 内置喇叭 / 有线或蓝牙耳机 → 2（5.1 由解码器降混，电平正常）
 *  - HDMI / USB / 线路输出（电视、功放、多声道声卡）→ 取其最大值（常见 6/8，可原样输出环绕）
 */
fun resolveOutputChannelLimit(context: Context): Int {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return 2
    val devices = try {
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
    } catch (e: Exception) {
        null
    } ?: return 2
    fun priority(d: android.media.AudioDeviceInfo): Int = when (d.type) {
        android.media.AudioDeviceInfo.TYPE_HDMI,
        android.media.AudioDeviceInfo.TYPE_HDMI_ARC,
        android.media.AudioDeviceInfo.TYPE_USB_DEVICE,
        android.media.AudioDeviceInfo.TYPE_USB_HEADSET,
        android.media.AudioDeviceInfo.TYPE_LINE_ANALOG,
        android.media.AudioDeviceInfo.TYPE_LINE_DIGITAL,
        android.media.AudioDeviceInfo.TYPE_AUX_LINE -> 3
        android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET,
        android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> 2
        android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> 1
        else -> 0
    }
    val best = devices.filter { it.isSink }.maxByOrNull { priority(it) } ?: return 2
    val channels = best.channelCounts.maxOrNull() ?: 2
    val capability = AudioCapabilities.getCapabilities(context).maxChannelCount.let { if (it >= 1) it else 2 }
    return minOf(channels, capability).coerceAtLeast(2)
}

/**
 * 播放器音频属性：媒体用途 + 音乐内容类型，并主动退出系统空间音频（避免多声道被 spatializer 接管后倍速失效）。
 *
 * content type 用 MUSIC 而不是 MOVIE：空口实测（小米 13 / MIUI）同一集同音量下，声明 MOVIE 时
 * AudioPolicy 走影院音效分支，整体电平被压（听感比夸克小一截，要把系统音量顶到 60% 才够）；
 * 夸克声明的是 AUDIO_CONTENT_TYPE_MUSIC。改成 MUSIC 与之一致，响度对齐。
 */
private fun buildVideoAudioAttributes(): androidx.media3.common.AudioAttributes {
    val builder = androidx.media3.common.AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        // 原先这里写 true（「我这段内容是空间音频」），同时又要求「不要做空间处理」，自相矛盾；
        // 现在统一成「不是空间音频内容 + 系统不要做空间化」
        .setIsContentSpatialized(false)
    if (android.os.Build.VERSION.SDK_INT >= 32) {
        builder.setSpatializationBehavior(android.media.AudioAttributes.SPATIALIZATION_BEHAVIOR_NEVER)
    }
    return builder.build()
}

/** 该音轨格式是否属于“解码后能正常变速”的常规编码 */

/**
 * 音量自绘图标（小米风格，纯白单色）：
 * 粗壮实心喇叭（矩形+锥形一体）+ 圆头短圆弧，与喇叭留间距。
 * 方案乙四档：0% = 喇叭 + 叉；1–20% = 1 弧；21–50% = 2 弧；51–100% = 3 弧。
 * 不做任何过渡动画，每帧按当前音量直绘，拖动完全跟手。
 */
@Composable
private fun VolumeLevelIcon(volume: Float, size: androidx.compose.ui.unit.Dp) {
    val level = when {
        volume <= 0f -> 0
        volume < 0.2f -> 1
        volume < 0.5f -> 2
        else -> 3
    }
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val k = w / 24f
        // 喇叭本体：矩形 + 锥形一体（小米那种粗实心块）
        val speaker = androidx.compose.ui.graphics.Path().apply {
            moveTo(3f * k, 8.9f * k)
            lineTo(7.6f * k, 8.9f * k)
            lineTo(13.6f * k, 4f * k)
            lineTo(13.6f * k, 20f * k)
            lineTo(7.6f * k, 15.1f * k)
            lineTo(3f * k, 15.1f * k)
            close()
        }
        drawPath(speaker, Color.White)
        val cx = 13.8f * k
        val cy = 12f * k
        val sw = 2.1f * k
        val radii = floatArrayOf(4.0f, 6.6f, 9.1f)
        for (i in 0 until level) {
            val r = radii[i] * k
            drawArc(
                color = Color.White, startAngle = -52f, sweepAngle = 104f, useCenter = false,
                topLeft = Offset(cx - r, cy - r), size = Size(r * 2, r * 2),
                style = Stroke(width = sw, cap = StrokeCap.Round)
            )
        }
        if (level == 0) {
            drawLine(Color.White, Offset(15.4f * k, 9.6f * k), Offset(18.6f * k, 14.4f * k), strokeWidth = sw, cap = StrokeCap.Round)
            drawLine(Color.White, Offset(18.6f * k, 9.6f * k), Offset(15.4f * k, 14.4f * k), strokeWidth = sw, cap = StrokeCap.Round)
        }
    }
}

/**
 * 亮度自绘图标（小米同款太阳）：8 条短圆头光线、与圆留固定空隙，
 * 亮度升高顺时针转、降低逆时针转，整段亮度转 2 圈（720°）；
 * 完全不做动画过渡，每帧按当前值直接绘制 → 拖动跟手无延迟；颜色始终纯白。
 */
@Composable
private fun BrightnessLevelIcon(value: Float, size: androidx.compose.ui.unit.Dp) {
    val v = value.coerceIn(0f, 1f)
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val k = w / 24f
        val cx = w * 0.5f
        val cy = w * 0.5f
        val coreR = (2.9f + 1.7f * v) * k
        val gap = 2.0f * k
        val rayLen = (0.9f + 1.7f * v) * k
        val inner = coreR + gap
        val alpha = 0.7f + 0.3f * v
        val rotDeg = 720f * v
        drawCircle(Color.White, radius = coreR, center = Offset(cx, cy))
        for (i in 0 until 8) {
            val angle = Math.toRadians((i * 45f - 90f + rotDeg).toDouble())
            val dx = cos(angle).toFloat()
            val dy = sin(angle).toFloat()
            drawLine(
                color = Color.White.copy(alpha = alpha),
                start = Offset(cx + dx * inner, cy + dy * inner),
                end = Offset(cx + dx * (inner + rayLen), cy + dy * (inner + rayLen)),
                strokeWidth = 1.5f * k,
                cap = StrokeCap.Round
            )
        }
    }
}

/** 用 HEAD / Range 实测远端文件大小；网盘直链常缺 size，播放前补一次，失败返回 0 */
/** 播放前实测到的文件大小，供“给加入端回直链”时复用（fid -> size） */
private val probedSizes = java.util.concurrent.ConcurrentHashMap<String, Long>()

private fun probeContentLength(url: String, headers: Map<String, String>): Long {
    fun open(method: String, range: String?): java.net.HttpURLConnection? = runCatching {
        val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.instanceFollowRedirects = true
        headers.forEach { (k, v) -> if (v.isNotBlank()) c.setRequestProperty(k, v) }
        if (range != null) c.setRequestProperty("Range", range)
        c
    }.getOrNull()

    open("HEAD", null)?.let { c ->
        runCatching {
            if (c.responseCode in 200..299) {
                val len = c.getHeaderField("Content-Length")?.toLongOrNull() ?: 0L
                if (len > 0L) {
                    c.disconnect()
                    return len
                }
            }
        }
        c.disconnect()
    }
    open("GET", "bytes=0-0")?.let { c ->
        runCatching {
            if (c.responseCode in 200..299) {
                val total = c.getHeaderField("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: 0L
                val len = if (total > 0L) total else (c.getHeaderField("Content-Length")?.toLongOrNull() ?: 0L)
                if (len > 0L) {
                    c.disconnect()
                    return len
                }
            }
        }
        c.disconnect()
    }
    return 0L
}

/**
 * 刷新按钮 + 外圈进度环：
 * - 空闲：只有静止的刷新图标，没有环、不转；
 * - 扫描中：灰环底 + 深色弧按进度走，环内显示百分比；
 * - 完成：圆头勾闪一下，随后回到空闲。
 */
@Composable
private fun LibraryScanButton(
    isLoading: Boolean,
    progress: Float,
    done: Int,
    total: Int,
    showDone: Boolean,
    onClick: () -> Unit,
) {
    val animated by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
        label = "scanRing",
    )
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .clickable(enabled = !isLoading, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (isLoading || showDone) {
            Canvas(modifier = Modifier.fillMaxSize().padding(1.5.dp)) {
                val stroke = 2.dp.toPx()
                val arcSize = Size(size.width - stroke, size.height - stroke)
                val topLeft = Offset(stroke / 2, stroke / 2)
                drawArc(
                    color = Color(0xFFE2E2E2),
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
                if (animated > 0f) {
                    drawArc(
                        color = Color(0xFF1A1A1A),
                        startAngle = -90f,
                        sweepAngle = 360f * animated,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                }
            }
        }
        when {
            isLoading -> AppText(
                text = if (total > 0) "${(animated * 100).roundToInt()}%" else "…",
                color = Color(0xFF1A1A1A),
                fontSize = 7.sp,
                fontWeight = FontWeight.Bold,
            )
            showDone -> BearScrapeStatus(
                scraping = false,
                done = true,
                modifier = Modifier.size(24.dp)
            )
            else -> Icon(
                Icons.Default.Refresh,
                contentDescription = "刷新",
                tint = Color(0xFF1A1A1A),
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

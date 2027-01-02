package io.legado.app.ui.main.video.offline

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.legado.app.help.coil.VideoImageCache
import io.legado.app.ui.widget.components.text.AppText

/**
 * 影视下载管理页。
 * 两个入口共用这一页：详情页「离线观看 › 管理」（只看本剧）、我的 › 剧集（看全部）。
 * 「看全部」时是两级：先按影视剧出卡片，点剧进二级页看分集。
 */
@Composable
fun VideoDownloadsScreen(
    seriesTitle: String? = null,
    /** 嵌进「缓存管理 › 剧集」标签里时，不画外部返回箭头、不占状态栏 */
    embedded: Boolean = false,
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
    onPlayEpisode: (OfflineEpisode) -> Unit = {},
    launchingFid: String? = null,
) {
    val all by VideoOffline.items.collectAsStateWithLifecycle()
    // 全部入口的内部两级导航：null = 剧卡片列表，否则进该剧分集页
    var openSeries by remember { mutableStateOf<String?>(null) }
    var confirmClearAll by remember { mutableStateOf(false) }
    var confirmDeleteSeries by remember { mutableStateOf<String?>(null) }

    Surface(modifier = modifier.fillMaxSize(), color = Color.White) {
        Column(Modifier.fillMaxSize().then(if (embedded) Modifier else Modifier.statusBarsPadding())) {
            when {
                // 外部指定了剧名（详情页弹窗）：直接进单剧
                seriesTitle != null -> SeriesDetailView(
                    title = seriesTitle,
                    items = all.filter { it.seriesTitle == seriesTitle },
                    embedded = false,
                    launchingFid = launchingFid,
                    onBack = onBack,
                    onPlayEpisode = onPlayEpisode,
                )
                openSeries == null -> SeriesGroupList(
                    all = all,
                    embedded = embedded,
                    onOpen = { openSeries = it },
                    onDeleteSeries = { confirmDeleteSeries = it },
                    onClearAll = { confirmClearAll = true },
                )
                else -> {
                    val openTitle = openSeries
                    if (openTitle != null) {
                        SeriesDetailView(
                            title = openTitle,
                            items = all.filter { it.seriesTitle == openTitle },
                            embedded = embedded,
                            launchingFid = launchingFid,
                            onBack = { openSeries = null },
                            onPlayEpisode = onPlayEpisode,
                        )
                    }
                }
            }
        }
    }

    if (confirmClearAll) {
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            title = { AppText("清理全部下载？") },
            text = { AppText("只删手机里的文件，观看进度保留，以后还能在线看。") },
            confirmButton = {
                TextButton(onClick = {
                    VideoOffline.clearAll()
                    confirmClearAll = false
                    openSeries = null
                }) { AppText("清理", color = Color(0xFFD32F2F)) }
            },
            dismissButton = { TextButton(onClick = { confirmClearAll = false }) { AppText("取消") } },
        )
    }
    confirmDeleteSeries?.let { title ->
        AlertDialog(
            onDismissRequest = { confirmDeleteSeries = null },
            title = { AppText("删除《$title》的下载？") },
            text = { AppText("只删手机里的文件，观看进度保留，以后还能在线看。") },
            confirmButton = {
                TextButton(onClick = {
                    VideoOffline.removeSeries(title)
                    if (openSeries == title) openSeries = null
                    confirmDeleteSeries = null
                }) { AppText("删除", color = Color(0xFFD32F2F)) }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteSeries = null }) { AppText("取消") } },
        )
    }
}

/** 第一级：按影视剧分组的卡片列表 */
@Composable
private fun SeriesGroupList(
    all: List<OfflineEpisode>,
    embedded: Boolean,
    onOpen: (String) -> Unit,
    onDeleteSeries: (String) -> Unit,
    onClearAll: () -> Unit,
) {
    val groups = remember(all) {
        all.groupBy { it.seriesTitle }
            .toList()
            .sortedByDescending { (_, list) -> list.maxOf { it.updatedAt } }
    }
    val doneCount = all.count { it.status == OfflineEpisode.Status.DONE }
    val doneBytes = all.filter { it.status == OfflineEpisode.Status.DONE }.sumOf { it.doneBytes }
    val free = remember(all) { VideoOffline.freeSpaceBytes() }
    val freeLow = free in 1..(5L * 1024 * 1024 * 1024)

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                AppText(
                    text = buildString {
                        append("已下载 $doneCount 集")
                        if (doneCount > 0) append(" · 共 ${VideoOffline.formatSize(doneBytes)}")
                        append(" ｜ 手机还剩 ${VideoOffline.formatSize(free)}")
                    },
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    color = if (freeLow) Color(0xFFD32F2F) else Color(0xFF666666),
                )
            }
        }

        if (groups.isEmpty()) {
            item {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                    AppText(
                        "还没有下载。在剧集详情里长按某一集，可以只下这一集或下整季",
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                        color = Color(0xFF999999),
                    )
                }
            }
        }

        items(groups, key = { (title, _) -> title }) { (title, list) ->
            val poster = list.firstOrNull { !it.posterUrl.isNullOrBlank() }?.posterUrl
            val done = list.filter { it.status == OfflineEpisode.Status.DONE }
            val running = list.filter { it.status != OfflineEpisode.Status.DONE }
            val sub = buildString {
                if (done.isNotEmpty()) append("已下 ${done.size} 集")
                if (running.isNotEmpty()) {
                    if (isNotEmpty()) append(" · ")
                    append("待下载 ${running.size} 集")
                }
                if (done.isNotEmpty()) append(" · ${VideoOffline.formatSize(done.sumOf { it.doneBytes })}")
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpen(title) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (poster != null) {
                    AsyncImage(
                        imageLoader = VideoImageCache.imageLoader,
                        model = poster,
                        contentDescription = null,
                        modifier = Modifier
                            .size(40.dp, 56.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFFEEEEEE)),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Box(
                        Modifier
                            .size(40.dp, 56.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFFEEEEEE)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Default.Movie, contentDescription = null, tint = Color.LightGray)
                    }
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    AppText(
                        title,
                        style = androidx.compose.material3.MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    AppText(
                        sub,
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                        color = Color(0xFF999999),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { onDeleteSeries(title) }) {
                    Icon(Icons.Default.MoreHoriz, contentDescription = "更多", tint = Color(0xFF666666))
                }
            }
        }

        if (all.isNotEmpty()) {
            item {
                Box(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    AppText(
                        text = "清理全部下载",
                        style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFD32F2F),
                        modifier = Modifier.clickable { onClearAll() }.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
        item { Spacer(Modifier.height(if (embedded) 24.dp else 12.dp)) }
    }
}

/** 第二级：某一部剧的分集下载列表 */
@Composable
private fun SeriesDetailView(
    title: String,
    items: List<OfflineEpisode>,
    embedded: Boolean,
    launchingFid: String?,
    onBack: () -> Unit,
    onPlayEpisode: (OfflineEpisode) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val running = items.filter {
        it.status == OfflineEpisode.Status.DOWNLOADING ||
            it.status == OfflineEpisode.Status.QUEUED ||
            it.status == OfflineEpisode.Status.PAUSED ||
            it.status == OfflineEpisode.Status.FAILED
    }
    val done = items.filter { it.status == OfflineEpisode.Status.DONE }
    val doneCount = done.size
    val doneBytes = done.sumOf { it.doneBytes }
    val free = remember(items) { VideoOffline.freeSpaceBytes() }
    val freeLow = free in 1..(5L * 1024 * 1024 * 1024)

    var editing by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<String>() }
    var confirmDeletePicked by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.Black)
            }
            AppText(
                text = title,
                style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (editing) {
                AppText(
                    text = "完成",
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF333333),
                    modifier = Modifier.clickable {
                        editing = false
                        selected.clear()
                    }.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }

        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            AppText(
                text = buildString {
                    append("已下载 $doneCount 集")
                    if (doneCount > 0) append(" · 共 ${VideoOffline.formatSize(doneBytes)}")
                    append(" ｜ 手机还剩 ${VideoOffline.formatSize(free)}")
                },
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                color = if (freeLow) Color(0xFFD32F2F) else Color(0xFF666666),
            )
        }

        LazyColumn(Modifier.fillMaxSize().weight(1f)) {
            if (running.isNotEmpty()) {
                item {
                    AppText(
                        "正在下载",
                        style = androidx.compose.material3.MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                    )
                }
                items(running, key = { "run_${it.fid}" }) { ep ->
                    RunningRow(ep)
                }
            }
            if (done.isEmpty() && running.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                        AppText(
                            "这部剧还没有下载",
                            style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                            color = Color(0xFF999999),
                        )
                    }
                }
            }
            if (done.isNotEmpty()) {
                item {
                    AppText(
                        "已下载",
                        style = androidx.compose.material3.MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                    )
                }
            }
            items(done.sortedBy { it.epTitle }, key = { "done_${it.fid}" }) { ep ->
                DoneRow(
                    ep = ep,
                    editing = editing,
                    checked = selected.contains(ep.fid),
                    launching = launchingFid == ep.fid,
                    onToggle = {
                        if (selected.contains(ep.fid)) selected.remove(ep.fid) else selected.add(ep.fid)
                    },
                    onPlay = { onPlayEpisode(ep) },
                    onLongClick = {
                        editing = true
                        if (!selected.contains(ep.fid)) selected.add(ep.fid)
                    },
                    onDelete = {
                        if (!VideoOffline.removeOne(ep.fid)) {
                            android.widget.Toast.makeText(context, "正在播放，返回后删除", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    },
                )
            }
            item { Spacer(Modifier.height(if (editing) 88.dp else 24.dp)) }
        }

        if (editing) {
            Row(
                modifier = Modifier.fillMaxWidth().background(Color(0xFFF7F7F7)).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppText(
                    "已选 ${selected.size} 集",
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                AppText(
                    text = "删除已选",
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                    color = if (selected.isEmpty()) Color(0xFFBBBBBB) else Color(0xFFD32F2F),
                    modifier = Modifier.clickable(enabled = selected.isNotEmpty()) { confirmDeletePicked = true }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }
        }
    }

    if (confirmDeletePicked) {
        AlertDialog(
            onDismissRequest = { confirmDeletePicked = false },
            title = { AppText("删除已选的 ${selected.size} 集？") },
            text = { AppText("只删手机里的文件，观看进度保留，以后还能在线看。") },
            confirmButton = {
                TextButton(onClick = {
                    selected.toList().forEach { VideoOffline.removeOne(it) }
                    selected.clear()
                    confirmDeletePicked = false
                    editing = false
                }) { AppText("删除", color = Color(0xFFD32F2F)) }
            },
            dismissButton = { TextButton(onClick = { confirmDeletePicked = false }) { AppText("取消") } },
        )
    }
}

/** 正在下载 / 已暂停 / 失败：一行里就能暂停、继续、取消 */
@Composable
private fun RunningRow(ep: OfflineEpisode) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MiniRing(ep.progress, ep.status)
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            AppText(
                ep.epTitle,
                style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val sub = when (ep.status) {
                OfflineEpisode.Status.QUEUED -> "排队中…"
                OfflineEpisode.Status.DOWNLOADING -> buildString {
                    append("${(ep.progress * 100).toInt()}%")
                    if (ep.totalBytes > 0) append(" · ${VideoOffline.formatSize(ep.doneBytes)} / ${VideoOffline.formatSize(ep.totalBytes)}")
                }
                OfflineEpisode.Status.PAUSED -> ep.message ?: "已暂停"
                OfflineEpisode.Status.FAILED -> ep.message ?: "下载失败"
                OfflineEpisode.Status.DONE -> "已下载"
            }
            AppText(
                sub,
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                color = if (ep.status == OfflineEpisode.Status.FAILED) Color(0xFFD32F2F) else Color(0xFF999999),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        when (ep.status) {
            OfflineEpisode.Status.DOWNLOADING, OfflineEpisode.Status.QUEUED -> {
                IconButton(onClick = { VideoOffline.pause(ep.fid) }) {
                    Icon(Icons.Default.Pause, contentDescription = "暂停", tint = Color(0xFF444444))
                }
            }
            OfflineEpisode.Status.PAUSED, OfflineEpisode.Status.FAILED -> {
                IconButton(onClick = { VideoOffline.resume(ep.fid) }) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "继续", tint = Color(0xFF444444))
                }
            }
            else -> {}
        }
        IconButton(onClick = { VideoOffline.removeOne(ep.fid) }) {
            Icon(Icons.Default.Close, contentDescription = "取消", tint = Color(0xFF999999))
        }
    }
}

@Composable
private fun DoneRow(
    ep: OfflineEpisode,
    editing: Boolean,
    checked: Boolean,
    launching: Boolean,
    onToggle: () -> Unit,
    onPlay: () -> Unit,
    onLongClick: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                enabled = !launching,
                onClick = { if (editing) onToggle() else onPlay() },
                onLongClick = onLongClick,
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (editing) {
            Checkbox(checked = checked, onCheckedChange = { onToggle() })
        }
        Column(Modifier.weight(1f)) {
            AppText(
                ep.epTitle,
                style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            AppText(
                VideoOffline.formatSize(ep.doneBytes),
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                color = Color(0xFF999999),
            )
        }
        if (!editing) {
            if (launching) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .padding(12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp,
                        color = Color(0xFF333333),
                    )
                }
            } else {
                IconButton(onClick = onPlay) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "播放 ${ep.epTitle}",
                        tint = Color(0xFF333333),
                    )
                }
            }
            AppText(
                text = "删除",
                style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                color = Color(0xFFD32F2F),
                modifier = Modifier
                    .clickable(enabled = !launching) { onDelete() }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
    }
}

/** 21dp 细环：底色极淡，进度橙弧，完成变橙勾 */
@Composable
private fun MiniRing(progress: Float, status: OfflineEpisode.Status) {
    Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(21.dp)) {
            val stroke = 1.6.dp.toPx()
            val d = size.minDimension - stroke
            val topLeft = Offset((size.width - d) / 2f, (size.height - d) / 2f)
            drawArc(
                color = Color(0x1F000000),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = Size(d, d),
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
            if (progress > 0.001f) {
                drawArc(
                    color = Color(0xFFF59E0B),
                    startAngle = -90f,
                    sweepAngle = 360f * progress.coerceIn(0f, 1f),
                    useCenter = false,
                    topLeft = topLeft,
                    size = Size(d, d),
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
        }
        if (status == OfflineEpisode.Status.PAUSED) {
            Box(Modifier.size(6.dp).background(Color(0xFFF59E0B), RoundedCornerShape(1.dp)))
        }
    }
}

package io.legado.app.help.coil

import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.request.crossfade
import okio.Path.Companion.toOkioPath
import splitties.init.appCtx
import java.io.File

/**
 * 影视海报、背景、单集剧照的持久化图片缓存。
 *
 * 与书籍封面一样放在 filesDir 下：普通“清理缓存”和系统低存储回收不会删除；
 * 用户在下载与缓存设置中主动清除封面缓存时，才与书籍封面一起删除。
 *
 * 只缓存影视图片，不迁移视频代理分片、漫画预览或 Glide 缓存，避免扩大清理范围。
 */
object VideoImageCache {

    private const val DIR_NAME = "video_image_cache"
    private const val MAX_CACHE_BYTES = 200L * 1024L * 1024L

    private val cacheDir: File by lazy {
        File(appCtx.filesDir, DIR_NAME).apply { if (!exists()) mkdirs() }
    }

    private val diskCache: DiskCache by lazy {
        DiskCache.Builder()
            .directory(cacheDir.toOkioPath())
            .maxSizeBytes(MAX_CACHE_BYTES)
            .build()
    }

    val imageLoader: ImageLoader by lazy {
        ImageLoader.Builder(appCtx)
            .diskCache(diskCache)
            .crossfade(false)
            .build()
    }

    fun sizeBytes(): Long {
        if (!cacheDir.exists()) return 0L
        return cacheDir.walkTopDown()
            .filter { it.isFile }
            .sumOf { it.length() }
    }

    fun clear() {
        runCatching { diskCache.clear() }
        runCatching {
            cacheDir.deleteRecursively()
            cacheDir.mkdirs()
        }
    }
}

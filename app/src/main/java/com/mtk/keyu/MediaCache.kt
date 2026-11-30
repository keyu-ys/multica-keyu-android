package com.mtk.keyu

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.security.MessageDigest

/**
 * 统一图片二级缓存（有界内存 LruCache + 150MB 磁盘 LRU 淘汰）：
 * - 防 OOM：按实际像素字节数限制内存上限（最大 32MB）；
 * - 秒开与离线可用：重启 App 后直接从磁盘缓存解码显示，不重复下载。
 */
object MediaCache {
    private const val DISK_DIR = "media_cache"
    private const val MAX_DISK_BYTES = 150L * 1024L * 1024L

    private val maxMemKb: Int = run {
        val maxKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
        (maxKb / 8).coerceIn(12 * 1024, 32 * 1024)
    }

    private val mem = object : LruCache<String, ImageBitmap>(maxMemKb) {
        override fun sizeOf(key: String, value: ImageBitmap): Int {
            // ARGB_8888 ≈ 4 bytes per pixel -> KB
            val kb = (value.width.toLong() * value.height.toLong() * 4L / 1024L).toInt()
            return kb.coerceAtLeast(1)
        }
    }

    @Volatile private var lastTrimMs = 0L

    fun memKey(urlOrId: String, full: Boolean): String = (if (full) "F:" else "T:") + urlOrId

    fun getMemory(urlOrId: String, full: Boolean): ImageBitmap? = mem.get(memKey(urlOrId, full))

    fun getMemoryAny(urlOrId: String, full: Boolean): ImageBitmap? =
        mem.get(memKey(urlOrId, full)) ?: if (full) mem.get(memKey(urlOrId, false)) else null

    private fun diskFile(ctx: Context, key: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        val hex = digest.joinToString("") { "%02x".format(it) }.take(32)
        val dir = File(ctx.cacheDir, DISK_DIR).apply { mkdirs() }
        return File(dir, "$hex.bin")
    }

    private fun decodeSampled(bytes: ByteArray, maxSide: Int): ImageBitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
            ?: error("无法解析图片")
    }

    /** 阻塞 IO 加载：内存 -> 磁盘 -> 网络下载并写盘。 */
    fun loadBlocking(
        ctx: Context,
        keyId: String,
        full: Boolean,
        maxSide: Int,
        fetcher: () -> ByteArray,
    ): ImageBitmap {
        val k = memKey(keyId, full)
        mem.get(k)?.let { return it }

        val file = diskFile(ctx, k)
        if (file.exists() && file.length() > 32) {
            val decoded = runCatching {
                file.setLastModified(System.currentTimeMillis())
                decodeSampled(file.readBytes(), maxSide)
            }.getOrNull()
            if (decoded != null) {
                mem.put(k, decoded)
                return decoded
            }
            runCatching { file.delete() }
        }

        val bytes = fetcher()
        val bmp = decodeSampled(bytes, maxSide)
        mem.put(k, bmp)
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeBytes(bytes)
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
            trimDiskIfNeeded(ctx)
        }
        return bmp
    }

    private fun trimDiskIfNeeded(ctx: Context) {
        val now = System.currentTimeMillis()
        if (now - lastTrimMs < 30_000L) return
        lastTrimMs = now
        val dir = File(ctx.cacheDir, DISK_DIR)
        val files = dir.listFiles()?.filter { it.isFile } ?: return
        var total = files.sumOf { it.length() }
        if (total <= MAX_DISK_BYTES) return
        val target = (MAX_DISK_BYTES * 0.8).toLong()
        for (f in files.sortedBy { it.lastModified() }) {
            if (total <= target) break
            val len = f.length()
            if (f.delete()) total -= len
        }
    }

    fun diskSizeBytes(ctx: Context): Long {
        val dir = File(ctx.cacheDir, DISK_DIR)
        if (!dir.exists()) return 0L
        return dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
    }

    fun clearAll(ctx: Context) {
        mem.evictAll()
        runCatching { File(ctx.cacheDir, DISK_DIR).deleteRecursively() }
        runCatching { File(ctx.cacheDir, "avatars").deleteRecursively() }
        runCatching { File(ctx.cacheDir, "files").deleteRecursively() }
    }
}

/** Markdown 解析结果内存 LRU 缓存，避免列表滑动与后台轮询时重复跑正则解析。 */
object MarkdownCache {
    private val cache = LruCache<String, List<MdBlock>>(240)
    internal fun get(key: String): List<MdBlock>? = cache.get(key)
    internal fun put(key: String, blocks: List<MdBlock>) { cache.put(key, blocks) }
    fun clear() { cache.evictAll() }
}

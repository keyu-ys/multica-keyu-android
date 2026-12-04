package com.mtk.keyu

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.caverock.androidsvg.SVG
import java.io.File
import java.security.MessageDigest
import kotlin.math.roundToInt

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

    /** 嗅探字节流是否为 SVG（兼容无 .svg 后缀的站内附件下载接口与磁盘缓存）。 */
    fun looksLikeSvg(bytes: ByteArray): Boolean {
        if (bytes.size < 16) return false
        var start = 0
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            start = 3
        }
        val headLen = minOf(bytes.size - start, 1024)
        val head = String(bytes, start, headLen, Charsets.UTF_8).trimStart()
        return head.contains("<svg", ignoreCase = true)
    }

    /** 将 SVG 矢量字节流渲染为高清晰度位图，并根据透明像素亮度自动匹配深/浅底色，避免纯白或纯黑图标看不清。 */
    private fun decodeSvgBitmap(bytes: ByteArray, maxSide: Int): Bitmap? = runCatching {
        val svg = SVG.getFromInputStream(bytes.inputStream())
        val vb = svg.documentViewBox
        var srcW = if (vb != null && vb.width() > 0f) vb.width() else svg.documentWidth
        var srcH = if (vb != null && vb.height() > 0f) vb.height() else svg.documentHeight
        if (srcW <= 0f || srcH <= 0f) {
            srcW = 512f
            srcH = 512f
        }
        if (vb == null) {
            svg.setDocumentViewBox(0f, 0f, srcW, srcH)
        }
        val ratio = (srcW / srcH).coerceIn(0.25f, 4f)
        val targetMax = maxSide.coerceIn(360, 1440)
        val outW: Int
        val outH: Int
        if (ratio >= 1f) {
            outW = targetMax
            outH = (targetMax / ratio).roundToInt().coerceAtLeast(120)
        } else {
            outH = targetMax
            outW = (targetMax * ratio).roundToInt().coerceAtLeast(120)
        }

        // 先绘制到透明位图以检测透明比例与前景亮度
        val rawBmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        svg.documentWidth = outW.toFloat()
        svg.documentHeight = outH.toFloat()
        svg.renderToCanvas(Canvas(rawBmp))

        var transparentCount = 0
        var opaqueCount = 0
        var lumaSum = 0.0
        val stepX = (outW / 32).coerceAtLeast(1)
        val stepY = (outH / 32).coerceAtLeast(1)
        var y = 0
        while (y < outH) {
            var x = 0
            while (x < outW) {
                val px = rawBmp.getPixel(x, y)
                val a = AndroidColor.alpha(px)
                if (a < 24) {
                    transparentCount++
                } else {
                    opaqueCount++
                    val r = AndroidColor.red(px)
                    val g = AndroidColor.green(px)
                    val b = AndroidColor.blue(px)
                    lumaSum += 0.299 * r + 0.587 * g + 0.114 * b
                }
                x += stepX
            }
            y += stepY
        }

        val totalSamples = (transparentCount + opaqueCount).coerceAtLeast(1)
        val hasTransparency = transparentCount * 10 > totalSamples
        if (!hasTransparency) return@runCatching rawBmp

        // 透明 SVG：极浅色图标（如纯白 UI 图标）配深石板底；深色/彩色图标配极浅冷灰白底，且四周留 10% 呼吸边距
        val avgLuma = if (opaqueCount > 0) lumaSum / opaqueCount else 0.0
        val bgColor = if (avgLuma > 210.0) 0xFF1E222B.toInt() else 0xFFF7F8FC.toInt()
        val finalBmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(finalBmp)
        canvas.drawColor(bgColor)
        val padX = outW * 0.10f
        val padY = outH * 0.10f
        val drawW = (outW - padX * 2f).coerceAtLeast(1f)
        val drawH = (outH - padY * 2f).coerceAtLeast(1f)
        canvas.save()
        canvas.translate(padX, padY)
        svg.documentWidth = drawW
        svg.documentHeight = drawH
        svg.renderToCanvas(canvas)
        canvas.restore()
        rawBmp.recycle()
        finalBmp
    }.getOrNull()

    /** 统一解码常规位图与 SVG 矢量图。 */
    fun decodeBitmapOrSvg(bytes: ByteArray, maxSide: Int): Bitmap? {
        if (looksLikeSvg(bytes)) {
            decodeSvgBitmap(bytes, maxSide)?.let { return it }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun decodeSampled(bytes: ByteArray, maxSide: Int): ImageBitmap =
        decodeBitmapOrSvg(bytes, maxSide)?.asImageBitmap() ?: error("无法解析图片")

    /** 阻塞 IO 获取原始图片字节（优先复用原图磁盘缓存，缺失时下载并写盘，用于无损保存相册与分享）。 */
    fun loadRawBytes(
        ctx: Context,
        keyId: String,
        full: Boolean = true,
        fetcher: () -> ByteArray,
    ): ByteArray {
        val k = memKey(keyId, full)
        val file = diskFile(ctx, k)
        if (file.exists() && file.length() > 32) {
            runCatching {
                file.setLastModified(System.currentTimeMillis())
                return file.readBytes()
            }
        }
        val bytes = fetcher()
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
        return bytes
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
        runCatching { File(ctx.cacheDir, "apks").deleteRecursively() }
        runCatching { File(ctx.cacheDir, "ota").deleteRecursively() }
    }
}

/** Markdown 解析结果内存 LRU 缓存，避免列表滑动与后台轮询时重复跑正则解析。 */
object MarkdownCache {
    private val cache = LruCache<String, List<MdBlock>>(240)
    internal fun get(key: String): List<MdBlock>? = cache.get(key)
    internal fun put(key: String, blocks: List<MdBlock>) { cache.put(key, blocks) }
    fun clear() { cache.evictAll() }
}

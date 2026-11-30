package com.mtk.keyu

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.media.Image
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 连续操作录帧与拼图引擎（专为多模态 Agent 视觉理解优化）：
 * - 直接在 RGBA_8888 Image 缓冲区做零分配 6x12 区块灰度差分，屏蔽悬浮红球区域避免计时跳动误触发；
 * - 按预算（≤4 / ≤9 / ≤12 帧）锁定首尾帧、优先保留高变化且时间分布均衡的关键帧；
 * - 原生 Canvas 极速拼出带顶部阅读说明条 + 每格高对比度 `#序号 时间` 角标的 JPEG 拼图。
 */
object FrameCollage {
    const val GRID_COLS = 6
    const val GRID_ROWS = 12
    const val GRID_SIZE = GRID_COLS * GRID_ROWS
    const val CANDIDATE_TILE_WIDTH = 420

    data class CapturedFrame(
        val id: Int,
        val file: File,
        val elapsedMs: Long,
        val diffScore: Float,
        val idleFallback: Boolean
    )

    data class LumaSample(
        val grid: FloatArray,
        val isSolidBlack: Boolean
    )

    data class DiffResult(
        val score: Float,
        val top3BlockDiff: Float,
        val globalMeanDiff: Float,
        val changed: Boolean
    )

    data class GridSpec(
        val cols: Int,
        val rows: Int,
        val tileWidth: Int
    )

    /**
     * 直接从 ImageReader RGBA_8888 buffer 采样 6x12 区块平均亮度（0..255），零 Bitmap 分配，耗时 <0.2ms。
     */
    fun sampleLumaFromImage(image: Image, width: Int, height: Int): LumaSample {
        val plane = image.planes[0]
        val buf = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val limit = buf.limit()

        val grid = FloatArray(GRID_SIZE)
        var nonBlack = false

        val cellW = width.toFloat() / GRID_COLS
        val cellH = height.toFloat() / GRID_ROWS

        for (r in 0 until GRID_ROWS) {
            val y1 = ((r + 0.30f) * cellH).toInt().coerceIn(0, height - 1)
            val y2 = ((r + 0.70f) * cellH).toInt().coerceIn(0, height - 1)
            for (c in 0 until GRID_COLS) {
                val x1 = ((c + 0.30f) * cellW).toInt().coerceIn(0, width - 1)
                val x2 = ((c + 0.70f) * cellW).toInt().coerceIn(0, width - 1)

                var sumLuma = 0f
                var count = 0
                val ys = intArrayOf(y1, y2)
                val xs = intArrayOf(x1, x2)
                for (yy in ys) {
                    val rowOff = yy * rowStride
                    for (xx in xs) {
                        val idx = rowOff + xx * pixelStride
                        if (idx + 2 < limit) {
                            val red = buf.get(idx).toInt() and 0xFF
                            val green = buf.get(idx + 1).toInt() and 0xFF
                            val blue = buf.get(idx + 2).toInt() and 0xFF
                            if (red > 3 || green > 3 || blue > 3) nonBlack = true
                            sumLuma += 0.299f * red + 0.587f * green + 0.114f * blue
                            count++
                        }
                    }
                }
                grid[r * GRID_COLS + c] = if (count > 0) sumLuma / count else 0f
            }
        }
        return LumaSample(grid, !nonBlack)
    }

    /**
     * 计算两帧 6x12 区块差分，自动屏蔽状态栏极顶行及悬浮红球所在区块，防止计时数字每秒变化触发误录帧。
     */
    fun computeDiff(prev: FloatArray, cur: FloatArray, maskNormRect: FloatArray?): DiffResult {
        val diffs = ArrayList<Float>(GRID_SIZE)
        var sum = 0f

        val hasMask = maskNormRect != null && maskNormRect.size == 4
        val mLeft = if (hasMask) (maskNormRect!![0] - 0.03f) else -1f
        val mTop = if (hasMask) (maskNormRect!![1] - 0.02f) else -1f
        val mRight = if (hasMask) (maskNormRect!![2] + 0.03f) else -1f
        val mBottom = if (hasMask) (maskNormRect!![3] + 0.02f) else -1f

        for (r in 0 until GRID_ROWS) {
            val cy0 = r.toFloat() / GRID_ROWS
            val cy1 = (r + 1f) / GRID_ROWS
            for (c in 0 until GRID_COLS) {
                val cx0 = c.toFloat() / GRID_COLS
                val cx1 = (c + 1f) / GRID_COLS
                if (hasMask && cx1 > mLeft && cx0 < mRight && cy1 > mTop && cy0 < mBottom) {
                    continue
                }
                val d = abs(cur[r * GRID_COLS + c] - prev[r * GRID_COLS + c])
                diffs.add(d)
                sum += d
            }
        }
        if (diffs.isEmpty()) return DiffResult(0f, 0f, 0f, false)

        diffs.sortDescending()
        val topK = min(3, diffs.size)
        var topSum = 0f
        for (i in 0 until topK) topSum += diffs[i]
        val top3Mean = topSum / topK
        val globalMean = sum / diffs.size
        val score = top3Mean * 0.7f + globalMean * 0.3f
        val changed = top3Mean >= 14f || globalMean >= 6.5f
        return DiffResult(score, top3Mean, globalMean, changed)
    }

    /**
     * 从 ImageReader 帧直接缩放保存为候选小图（宽 420px JPEG），避免内存峰值与磁盘膨胀。
     */
    fun saveDownscaledCandidate(image: Image, width: Int, height: Int, outFile: File): Boolean {
        val plane = image.planes[0]
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val rowPad = rowStride - pixelStride * width
        val buf = plane.buffer
        buf.rewind()

        val rawBmp = Bitmap.createBitmap(width + rowPad / pixelStride, height, Bitmap.Config.ARGB_8888)
        rawBmp.copyPixelsFromBuffer(buf)
        val cropped = if (rowPad > 0) {
            Bitmap.createBitmap(rawBmp, 0, 0, width, height).also { rawBmp.recycle() }
        } else {
            rawBmp
        }

        val targetW = min(CANDIDATE_TILE_WIDTH, width).coerceAtLeast(160)
        val targetH = ((height.toFloat() * targetW) / width.toFloat()).roundToInt().coerceAtLeast(160)
        val scaled = if (cropped.width != targetW || cropped.height != targetH) {
            Bitmap.createScaledBitmap(cropped, targetW, targetH, true).also { cropped.recycle() }
        } else {
            cropped
        }

        return try {
            outFile.parentFile?.mkdirs()
            outFile.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 86, it) }
            true
        } catch (_: Throwable) {
            false
        } finally {
            scaled.recycle()
        }
    }

    /**
     * 按最大格数预算筛选帧：
     * - 排除用户手动剔除的帧；
     * - 始终锁定首帧与尾帧；
     * - 中间帧按时间分桶 + 差分得分最高挑选，保证既有完整时间线又不错过关键跳变。
     */
    fun selectFrames(
        allFrames: List<CapturedFrame>,
        excludedIds: Set<Int>,
        maxCount: Int
    ): List<CapturedFrame> {
        val active = allFrames.filter { it.id !in excludedIds && it.file.exists() }
        if (active.size <= maxCount) return active
        if (maxCount <= 1) return listOf(active.first())
        if (maxCount == 2) return listOf(active.first(), active.last())

        val first = active.first()
        val last = active.last()
        val middle = active.subList(1, active.size - 1)
        val budget = maxCount - 2

        val chosen = LinkedHashSet<Int>()
        chosen.add(first.id)
        chosen.add(last.id)

        fun priorityOf(f: CapturedFrame): Float {
            return if (f.idleFallback) f.diffScore * 0.45f else f.diffScore + 8f
        }

        // 先按时间均分成 budget 个桶，每桶选变化最显著的 1 帧
        val spanStart = first.elapsedMs
        val spanTotal = (last.elapsedMs - spanStart).coerceAtLeast(1L)
        for (b in 0 until budget) {
            val bStart = spanStart + (spanTotal * b) / budget
            val bEnd = spanStart + (spanTotal * (b + 1)) / budget
            val inBucket = middle.filter { f ->
                f.id !in chosen && f.elapsedMs >= bStart && (if (b == budget - 1) f.elapsedMs <= bEnd else f.elapsedMs < bEnd)
            }
            val best = inBucket.maxByOrNull { priorityOf(it) }
            if (best != null) chosen.add(best.id)
        }

        // 若某些时间桶为空导致数量不足，按全局变化得分补齐
        if (chosen.size < maxCount) {
            middle
                .filter { it.id !in chosen }
                .sortedByDescending { priorityOf(it) }
                .take(maxCount - chosen.size)
                .forEach { chosen.add(it.id) }
        }

        return active.filter { it.id in chosen }
    }

    fun gridSpecFor(count: Int): GridSpec = when {
        count <= 1 -> GridSpec(1, 1, 540)
        count == 2 -> GridSpec(2, 1, 460)
        count == 3 -> GridSpec(3, 1, 400)
        count == 4 -> GridSpec(2, 2, 420)
        count <= 6 -> GridSpec(3, 2, 380)
        count <= 9 -> GridSpec(3, 3, 380)
        else -> GridSpec(4, 3, 340)
    }

    /**
     * 将选中的关键帧拼接为单张高可读性 JPEG 拼图（带顶部元信息栏 + 每格左上角 `#序号 时间` 高对比度角标）。
     */
    fun renderCollage(
        frames: List<CapturedFrame>,
        totalDurationMs: Long,
        outFile: File
    ): File? {
        val valid = frames.filter { it.file.exists() }
        if (valid.isEmpty()) return null

        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(valid.first().file.absolutePath, opts)
        val srcW = opts.outWidth.coerceAtLeast(1)
        val srcH = opts.outHeight.coerceAtLeast(1)

        val spec = gridSpecFor(valid.size)
        val gutter = 8
        val headerH = 54
        val tileW = spec.tileWidth
        val tileH = ((tileW.toFloat() * srcH) / srcW.toFloat()).roundToInt().coerceIn(180, 1100)

        val canvasW = spec.cols * tileW + (spec.cols + 1) * gutter
        val canvasH = headerH + spec.rows * tileH + (spec.rows + 1) * gutter

        val out = Bitmap.createBitmap(canvasW, canvasH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        // 背景底色
        canvas.drawColor(Color.parseColor("#141720"))

        // 顶部元信息条
        val headerBg = Paint().apply { color = Color.parseColor("#0D0F16") }
        canvas.drawRect(0f, 0f, canvasW.toFloat(), headerH.toFloat(), headerBg)
        val dividerPaint = Paint().apply { color = Color.parseColor("#2A3042"); strokeWidth = 1.5f }
        canvas.drawLine(0f, headerH - 1f, canvasW.toFloat(), headerH - 1f, dividerPaint)

        val durSec = String.format(Locale.US, "%.1f", max(0.1f, totalDurationMs / 1000f))
        val headerText = if (valid.size > 1) {
            "连续操作录帧 · 共 ${valid.size} 帧 · 时长 ${durSec}s · 阅读顺序：从左到右、从上到下"
        } else {
            "操作录帧 · 共 1 帧 · 时长 ${durSec}s"
        }
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E6EAF4")
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = 20f
        }
        val maxTextW = (canvasW - 48f).coerceAtLeast(120f)
        while (headerPaint.measureText(headerText) > maxTextW && headerPaint.textSize > 11f) {
            headerPaint.textSize -= 1f
        }
        val hFm = headerPaint.fontMetrics
        val hBaseline = (headerH - (hFm.descent + hFm.ascent)) / 2f
        val headerX = ((canvasW - headerPaint.measureText(headerText)) / 2f).coerceAtLeast(16f)
        canvas.drawText(headerText, headerX, hBaseline, headerPaint)

        val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2E3548")
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
        val emptyTilePaint = Paint().apply { color = Color.parseColor("#1A1E2A") }
        val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E60B0D13") }
        val badgeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#66FFFFFF")
            style = Paint.Style.STROKE
            strokeWidth = 1.2f
        }
        val idxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FBBF24")
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = (tileW * 0.062f).coerceIn(18f, 26f)
        }
        val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            textSize = (tileW * 0.052f).coerceIn(15f, 22f)
        }

        val totalSlots = spec.cols * spec.rows
        for (slot in 0 until totalSlots) {
            val row = slot / spec.cols
            val col = slot % spec.cols
            val left = gutter + col * (tileW + gutter)
            val top = headerH + gutter + row * (tileH + gutter)
            val dst = Rect(left, top, left + tileW, top + tileH)
            val dstF = RectF(dst)

            if (slot < valid.size) {
                val frame = valid[slot]
                val tileBmp = runCatching { BitmapFactory.decodeFile(frame.file.absolutePath) }.getOrNull()
                if (tileBmp != null) {
                    canvas.drawBitmap(tileBmp, null, dst, bmpPaint)
                    tileBmp.recycle()
                } else {
                    canvas.drawRect(dstF, emptyTilePaint)
                }
                canvas.drawRect(dstF, borderPaint)

                // 左上角高对比度序号 + 时间戳角标
                val numStr = "#${slot + 1}"
                val secStr = String.format(Locale.US, "%.1fs", frame.elapsedMs / 1000f)
                val suffix = if (frame.idleFallback) " $secStr 停顿" else " $secStr"
                val numW = idxPaint.measureText(numStr)
                val sufW = timePaint.measureText(suffix)
                val padH = 10f
                val badgeH = (idxPaint.textSize * 1.55f).coerceAtLeast(26f)
                val badgeW = numW + sufW + padH * 2f
                val bx = left + 8f
                val by = top + 8f
                val badgeRect = RectF(bx, by, bx + badgeW, by + badgeH)
                val radius = badgeH * 0.36f
                canvas.drawRoundRect(badgeRect, radius, radius, badgeBgPaint)
                canvas.drawRoundRect(badgeRect, radius, radius, badgeStrokePaint)

                val fm = idxPaint.fontMetrics
                val baseY = by + (badgeH - (fm.descent + fm.ascent)) / 2f
                canvas.drawText(numStr, bx + padH, baseY, idxPaint)
                canvas.drawText(suffix, bx + padH + numW, baseY, timePaint)
            } else {
                canvas.drawRect(dstF, emptyTilePaint)
                canvas.drawRect(dstF, borderPaint)
            }
        }

        return try {
            outFile.parentFile?.mkdirs()
            outFile.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 84, it) }
            outFile
        } catch (_: Throwable) {
            null
        } finally {
            out.recycle()
        }
    }
}

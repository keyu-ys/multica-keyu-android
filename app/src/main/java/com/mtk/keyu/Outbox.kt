package com.mtk.keyu

import android.media.projection.MediaProjection
import androidx.compose.runtime.mutableStateListOf
import java.io.File

/** 悬浮助手攒着的多条意见：每条 = 截图(可选) + 文字 + 页面上下文(可选)。变更自动同步悬浮球角标。 */
object Outbox {
    data class Item(val id: Long, val shot: File?, var note: String, val screenContext: ScreenSnapshot? = null)
    val items = mutableStateListOf<Item>()
    private var nextId = 1L
    @Volatile var projection: MediaProjection? = null
    @Volatile var pendingScreenContext: ScreenSnapshot? = null

    fun add(shot: File?, note: String) {
        val pending = pendingScreenContext
        pendingScreenContext = null
        val ctx = pending?.takeIf { shot != null && (System.currentTimeMillis() - it.capturedAtMs) <= 120_000L }
        items.add(Item(nextId++, shot, note, ctx))
        AppState.notifyBubble()
    }

    fun remove(id: Long) {
        val idx = items.indexOfFirst { it.id == id }
        if (idx >= 0) {
            val shot = items[idx].shot
            items.removeAt(idx)
            AppState.notifyBubble()
            if (shot != null) DownloadCacheCleaner.runOffMain { shot.delete() }
        }
    }

    fun clear() {
        pendingScreenContext = null
        val shots = items.mapNotNull { it.shot }
        items.clear()
        AppState.notifyBubble()
        if (shots.isNotEmpty()) {
            DownloadCacheCleaner.runOffMain { shots.forEach { it.delete() } }
        }
    }
}

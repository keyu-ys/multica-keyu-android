package com.mtk.keyu

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

data class ScreenSnapshot(
    val pkg: String,
    val appLabel: String,
    val activity: String,
    val text: String,
    val capturedAtMs: Long,
) {
    fun formatForAgent(): String = buildString {
        val title = listOf(appLabel.ifBlank { pkg }, pkg.takeIf { it.isNotBlank() && it != appLabel }, activity.takeIf { it.isNotBlank() })
            .filterNotNull()
            .joinToString(" / ")
        append("[页面上下文] ").append(title)
        if (text.isNotBlank()) {
            append('\n').append("可见文本：").append(text)
        }
    }
}

/**
 * 轻量按需无障碍读屏服务：
 * 仅在悬浮球点击「截屏 / 录帧」的瞬间读取一次当前活跃窗口可见文本与页面名，
 * 自动跳过密码框，不监听输入、不常驻落盘。
 */
class ScreenContextService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val ev = event ?: return
        if (ev.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = ev.packageName?.toString().orEmpty()
        if (pkg.isEmpty() || pkg == packageName || pkg == "com.android.systemui" || pkg.contains("inputmethod", ignoreCase = true)) {
            return
        }
        lastExternalPkg = pkg
        val cls = ev.className?.toString().orEmpty()
        if (cls.isNotEmpty() && !cls.startsWith("android.widget.") && !cls.startsWith("android.view.")) {
            lastExternalActivity = cls.substringAfterLast('.')
        }
        lastExternalAppLabel = resolveAppLabel(this, pkg)
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        @Volatile private var instance: ScreenContextService? = null
        @Volatile var lastExternalPkg: String = ""
            private set
        @Volatile var lastExternalAppLabel: String = ""
            private set
        @Volatile var lastExternalActivity: String = ""
            private set

        private const val MAX_NODES = 160
        private const val MAX_DEPTH = 24
        private const val MAX_CHARS = 1800

        fun isEnabled(ctx: Context): Boolean {
            if (instance != null) return true
            val enabled = runCatching {
                Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            }.getOrNull().orEmpty()
            val fullName = "${ctx.packageName}/${ScreenContextService::class.java.name}"
            val shortName = "${ctx.packageName}/.${ScreenContextService::class.java.simpleName}"
            return enabled.split(':').any { it.equals(fullName, ignoreCase = true) || it.equals(shortName, ignoreCase = true) }
        }

        fun openSettings(ctx: Context) {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                if (ctx !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { ctx.startActivity(intent) }
        }

        fun captureCurrentScreen(ctx: Context): ScreenSnapshot? {
            val svc = instance ?: return null
            val root = runCatching { svc.rootInActiveWindow }.getOrNull() ?: return null
            val extracted = ArrayList<String>(48)
            var totalChars = 0
            var lastToken = ""
            var visited = 0

            val pkg = root.packageName?.toString().orEmpty().ifEmpty { lastExternalPkg }
            if (pkg.isEmpty() || pkg == ctx.packageName) {
                @Suppress("DEPRECATION")
                if (Build.VERSION.SDK_INT < 33) runCatching { root.recycle() }
                return null
            }
            val appLabel = resolveAppLabel(ctx, pkg).ifEmpty { lastExternalAppLabel.ifEmpty { pkg } }
            val activity = if (pkg == lastExternalPkg) lastExternalActivity else ""

            val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
            queue.add(root to 0)
            try {
                while (queue.isNotEmpty() && visited < MAX_NODES && totalChars < MAX_CHARS) {
                    val (node, depth) = queue.removeFirst()
                    visited++
                    try {
                        if (node.isPassword) continue
                        val txt = (node.text ?: node.contentDescription)?.toString()
                            ?.replace(Regex("\\s+"), " ")
                            ?.trim()
                            .orEmpty()
                        if (txt.isNotEmpty() && txt != lastToken) {
                            val remain = MAX_CHARS - totalChars
                            val clipped = if (txt.length > remain) txt.take(remain) + "…" else txt
                            extracted.add(clipped)
                            totalChars += clipped.length + 3
                            lastToken = txt
                        }
                        if (depth < MAX_DEPTH) {
                            val count = node.childCount
                            for (i in 0 until count) {
                                val child = node.getChild(i) ?: continue
                                queue.addLast(child to (depth + 1))
                            }
                        }
                    } finally {
                        @Suppress("DEPRECATION")
                        if (Build.VERSION.SDK_INT < 33) runCatching { node.recycle() }
                    }
                }
            } finally {
                @Suppress("DEPRECATION")
                if (Build.VERSION.SDK_INT < 33) {
                    while (queue.isNotEmpty()) {
                        runCatching { queue.removeFirst().first.recycle() }
                    }
                }
            }

            val body = extracted.joinToString(" / ")
            if (pkg.isEmpty() && body.isEmpty()) return null
            return ScreenSnapshot(
                pkg = pkg,
                appLabel = appLabel,
                activity = activity,
                text = body,
                capturedAtMs = System.currentTimeMillis(),
            )
        }

        private fun resolveAppLabel(ctx: Context, pkg: String): String = runCatching {
            val pm = ctx.packageManager
            val ai = pm.getApplicationInfo(pkg, 0)
            pm.getApplicationLabel(ai).toString()
        }.getOrDefault(pkg)
    }
}

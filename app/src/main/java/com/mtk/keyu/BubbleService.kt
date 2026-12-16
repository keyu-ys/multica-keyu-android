package com.mtk.keyu

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.*
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 3D 软萌贴边悬浮球：
 * - 墨黑瓷面 3D 立体球 + 柔和顶光与淡紫反光；
 * - 实时微表情：空闲眨眼、后台跑任务时冷靛旋转光环 + 好奇张望、完成后绿色弯弯笑眼轻跳、录帧时红色计时；
 * - 在本应用前台自动隐身，不遮挡聊天；拖动带果冻按压回弹并丝滑吸附边缘。
 */
class BubbleService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var root: FrameLayout
    private lateinit var orbView: Orb3DView
    private lateinit var countBadge: TextView
    private lateinit var lp: WindowManager.LayoutParams
    private val mainHandler = Handler(Looper.getMainLooper())
    private val dimRunnable = Runnable { root.animate().alpha(0.86f).setDuration(260).start() }
    private val bubbleListener: () -> Unit = { mainHandler.post { syncVisual() } }
    private var d = 1f
    private var prevCompleted = false
    private fun dp(v: Int) = (v * d).roundToInt()

    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    override fun onCreate() {
        super.onCreate()
        android.util.Log.i("MFLOAT", "BubbleService onCreate")
        Notify.ensure(this)
        AppState.bubbleRunning.value = true
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(3, Notify.ongoing(this, "悬浮助手运行中"), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(3, Notify.ongoing(this, "悬浮助手运行中"))
        }

        // 开启悬浮助手时同步拉起后台消息监听服务，确保回复弹窗与未读提醒正常触发
        AccessRevocationManager.init(this)
        val prefs = getSharedPreferences("settings", Context.MODE_PRIVATE)
        if (Api(prefs).loggedIn && !AccessRevocationManager.isCurrentWorkspaceBlocked(prefs) && prefs.getBoolean("bubble_alert", true) && !AppState.notifRunning.value) {
            runCatching { ReplyService.start(this) }
        }

        wm = getSystemService(WindowManager::class.java)
        d = resources.displayMetrics.density

        root = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }

        orbView = Orb3DView(this).apply {
            elevation = dp(8).toFloat()
        }
        root.addView(orbView, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER))

        // 右上角：极客克制数字角标（品牌黑底白字 + 细白环）
        countBadge = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 10.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#0C0D10"))
                setStroke(dp(2), Color.WHITE)
            }
            elevation = dp(9).toFloat()
            visibility = View.GONE
        }
        root.addView(countBadge, FrameLayout.LayoutParams(dp(20), dp(20)).apply { gravity = Gravity.TOP or Gravity.END })

        val dm = resources.displayMetrics
        val boxSize = dp(62)
        lp = WindowManager.LayoutParams(
            boxSize, boxSize,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            // 默认停在右侧靠上（维护者确认过的位置）；拖动后吸边，未经确认不要改默认位置。
            // 高度取 23%：底边落在聊天页右侧目录细条（停在最新消息时的位置）之上，又不碰顶栏按钮。
            x = dm.widthPixels - boxSize - dp(8)
            y = (dm.heightPixels * 0.23f).roundToInt()
        }

        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        var longPressed = false
        val longPressRunnable = Runnable {
            if (!moved && !AppState.recordingFrames.value) {
                longPressed = true
                root.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                triggerCapture()
            }
        }

        root.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    wakeUp()
                    downRawX = e.rawX; downRawY = e.rawY
                    startX = lp.x; startY = lp.y
                    moved = false; longPressed = false
                    orbView.animate().scaleX(1.10f).scaleY(0.88f).setDuration(90).setInterpolator(DecelerateInterpolator()).start()
                    mainHandler.postDelayed(longPressRunnable, 420)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downRawX
                    val dy = e.rawY - downRawY
                    if (!moved && (abs(dx) > dp(6) || abs(dy) > dp(6))) {
                        moved = true
                        mainHandler.removeCallbacks(longPressRunnable)
                        orbView.animate().scaleX(1.04f).scaleY(0.96f).setDuration(90).start()
                    }
                    if (moved) {
                        val m = resources.displayMetrics
                        lp.x = (startX + dx).roundToInt().coerceIn(-dp(4), m.widthPixels - boxSize + dp(4))
                        lp.y = (startY + dy).roundToInt().coerceIn(dp(42), m.heightPixels - boxSize - dp(54))
                        runCatching { wm.updateViewLayout(root, lp) }
                        updateBubbleBoundsNorm()
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    orbView.animate().scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(OvershootInterpolator(2.0f)).start()
                    if (e.action == MotionEvent.ACTION_UP && !moved && !longPressed) {
                        onTap()
                    } else if (moved) {
                        snapToEdge()
                    }
                    scheduleDim()
                    true
                }
                else -> false
            }
        }

        wm.addView(root, lp)
        updateBubbleBoundsNorm()
        AppState.addBubbleListener(bubbleListener)
        syncVisual()
        scheduleDim()
    }

    private fun updateBubbleBoundsNorm() {
        val m = resources.displayMetrics
        val sw = m.widthPixels.toFloat().coerceAtLeast(1f)
        val sh = m.heightPixels.toFloat().coerceAtLeast(1f)
        AppState.bubbleBoundsNorm = floatArrayOf(
            (lp.x / sw).coerceIn(0f, 1f),
            (lp.y / sh).coerceIn(0f, 1f),
            ((lp.x + lp.width) / sw).coerceIn(0f, 1f),
            ((lp.y + lp.height) / sh).coerceIn(0f, 1f)
        )
    }

    private fun wakeUp() {
        mainHandler.removeCallbacks(dimRunnable)
        root.animate().alpha(1f).setDuration(120).start()
    }

    private fun scheduleDim() {
        mainHandler.removeCallbacks(dimRunnable)
        if (AppState.recordingFrames.value || AppState.completionNotice.value != null) {
            root.animate().alpha(1f).setDuration(100).start()
            return
        }
        mainHandler.postDelayed(dimRunnable, 3400)
    }

    private fun snapToEdge() {
        val screenW = resources.displayMetrics.widthPixels
        val boxSize = lp.width
        val targetX = if (lp.x + boxSize / 2 < screenW / 2) dp(8) else screenW - boxSize - dp(8)
        val fromX = lp.x
        if (fromX == targetX) {
            updateBubbleBoundsNorm()
            return
        }
        ValueAnimator.ofInt(fromX, targetX).apply {
            duration = 250
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                lp.x = anim.animatedValue as Int
                runCatching { wm.updateViewLayout(root, lp) }
                updateBubbleBoundsNorm()
            }
            start()
        }
    }

    private fun onTap() {
        if (AppState.recordingFrames.value) {
            root.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            CaptureService.stopRecording(this)
            return
        }
        val completion = AppState.completionNotice.value
        if (completion != null) {
            FloatPanelOverlay.showCompletion(applicationContext, completion)
            return
        }
        val m = resources.displayMetrics
        val onRight = (lp.x + lp.width / 2) >= m.widthPixels / 2
        val yRatio = (lp.y.toFloat() / m.heightPixels.toFloat()).coerceIn(0.15f, 0.85f)
        FloatPanelOverlay.showHub(
            ctx = applicationContext,
            anchorRight = onRight,
            anchorYRatio = yRatio,
            onCapture = { triggerCapture() },
            onRecordFrames = { triggerRecordFrames() },
            onStopBubble = {
                getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putBoolean("bubble", false).apply()
                CaptureService.stop(this)
                stopSelf()
            }
        )
    }

    private fun triggerCapture() {
        if (Outbox.projection == null) {
            Toast.makeText(this, "请重新开启悬浮助手", Toast.LENGTH_SHORT).show()
            val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            startActivity(i)
            return
        }
        AppState.capturing = true
        root.visibility = View.INVISIBLE
        CaptureService.capture(this)
        mainHandler.postDelayed({
            if (AppState.capturing) AppState.capturing = false
            syncVisual()
        }, 1200)
    }

    private fun triggerRecordFrames() {
        if (Outbox.projection == null) {
            Toast.makeText(this, "请重新开启悬浮助手", Toast.LENGTH_SHORT).show()
            val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            startActivity(i)
            return
        }
        updateBubbleBoundsNorm()
        root.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        wakeUp()
        CaptureService.startRecording(this)
    }

    private fun syncVisual() {
        val recording = AppState.recordingFrames.value
        val completed = AppState.completionNotice.value != null
        val working = AppState.workingStatus.value != null || AppState.runningTasks.isNotEmpty()
        // 开启后 App 内外（含活跃会话浮层与侧边栏）始终常驻最上层；仅截图瞬间与悬浮面板展开时临时隐身
        val visibleNow = !AppState.overlayVisible && !AppState.capturing

        val mode = when {
            recording -> Orb3DView.Mode.RECORDING
            completed -> Orb3DView.Mode.DONE
            working -> Orb3DView.Mode.BUSY
            else -> Orb3DView.Mode.IDLE
        }
        orbView.updateState(mode, AppState.recordElapsedSec.intValue, visibleNow)

        if (recording) wakeUp()
        if (completed && !prevCompleted && visibleNow) {
            wakeUp()
            orbView.playDoneHop()
        }
        prevCompleted = completed

        val badgeNum = if (recording) AppState.recordFrameCount.intValue else Outbox.items.size
        countBadge.text = if (badgeNum > 99) "99" else if (badgeNum > 9 && !recording) "9+" else badgeNum.toString()
        countBadge.visibility = if (badgeNum > 0 && (!completed || recording)) View.VISIBLE else View.GONE

        root.visibility = if (visibleNow) View.VISIBLE else View.INVISIBLE
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        syncVisual()
        return START_STICKY
    }

    override fun onDestroy() {
        orbView.stopAnimators()
        mainHandler.removeCallbacksAndMessages(null)
        AppState.removeBubbleListener(bubbleListener)
        FloatPanelOverlay.dismissAll(applicationContext)
        runCatching { wm.removeView(root) }
        AppState.bubbleRunning.value = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun start(ctx: Context) { ctx.startForegroundService(Intent(ctx, BubbleService::class.java)) }
        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, BubbleService::class.java)) }
    }
}

/**
 * 轻量自绘 3D 墨黑瓷面萌球：
 * 空闲眨眼 · 运行中冷靛光环+左右张望 · 完成后绿色弯弯笑眼+轻跳 · 录帧时红色计时。
 */
private class Orb3DView(ctx: Context) : View(ctx) {
    enum class Mode { IDLE, BUSY, DONE, RECORDING }

    private val d = resources.displayMetrics.density
    private var mode: Mode = Mode.IDLE
    private var recSec: Int = 0
    private var blinkClosed = false
    private var arcAngle = 0f
    private var lookPhase = 0f

    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val specPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bouncePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * d
        color = Color.parseColor("#38FFFFFF")
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * d
        strokeCap = Paint.Cap.ROUND
    }
    private val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val blinkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * d
        strokeCap = Paint.Cap.ROUND
    }
    private val smilePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#6EE7B7")
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * d
        strokeCap = Paint.Cap.ROUND
    }
    private val recTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 11.5f * d
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val arcRect = RectF()
    private val eyeRect = RectF()

    private val spinAnim = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 1450L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            arcAngle = it.animatedValue as Float
            lookPhase = (arcAngle / 360f) * (2f * Math.PI.toFloat())
            invalidate()
        }
    }

    private val blinkHandler = Handler(Looper.getMainLooper())
    private val blinkTick = object : Runnable {
        override fun run() {
            if (mode == Mode.IDLE && isAttachedToWindow && visibility == VISIBLE) {
                blinkClosed = true
                invalidate()
                blinkHandler.postDelayed({
                    blinkClosed = false
                    invalidate()
                }, 120L)
            }
            blinkHandler.postDelayed(this, 4100L)
        }
    }

    private var lastW = 0
    private var lastH = 0
    private var shadersMode: Mode? = null

    fun updateState(newMode: Mode, elapsedSec: Int, hostVisible: Boolean) {
        mode = newMode
        recSec = elapsedSec
        if (hostVisible && mode == Mode.BUSY) {
            if (!spinAnim.isRunning) spinAnim.start()
        } else {
            if (spinAnim.isRunning) spinAnim.cancel()
        }
        blinkHandler.removeCallbacks(blinkTick)
        if (hostVisible && mode == Mode.IDLE) {
            blinkHandler.postDelayed(blinkTick, 3600L)
        } else {
            blinkClosed = false
        }
        invalidate()
    }

    fun playDoneHop() {
        animate().translationY(-6f * d).setDuration(140)
            .withEndAction {
                animate().translationY(0f).setDuration(240).setInterpolator(OvershootInterpolator(2.4f)).start()
            }.start()
    }

    fun stopAnimators() {
        spinAnim.cancel()
        blinkHandler.removeCallbacksAndMessages(null)
    }

    private fun ensureShaders(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        if (w == lastW && h == lastH && shadersMode == mode) return
        lastW = w; lastH = h; shadersMode = mode
        val cx = w * 0.5f; val cy = h * 0.5f
        val r = minOf(w, h) * 0.42f

        bodyPaint.shader = if (mode == Mode.RECORDING) {
            RadialGradient(
                cx - r * 0.28f, cy - r * 0.30f, r * 1.45f,
                intArrayOf(Color.parseColor("#F05252"), Color.parseColor("#DC2626"), Color.parseColor("#991B1B")),
                floatArrayOf(0f, 0.58f, 1f),
                Shader.TileMode.CLAMP
            )
        } else {
            RadialGradient(
                cx - r * 0.28f, cy - r * 0.32f, r * 1.50f,
                intArrayOf(Color.parseColor("#353B4F"), Color.parseColor("#141722"), Color.parseColor("#090A0F")),
                floatArrayOf(0f, 0.62f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        specPaint.shader = RadialGradient(
            cx - r * 0.34f, cy - r * 0.38f, r * 0.54f,
            intArrayOf(Color.parseColor("#52FFFFFF"), Color.TRANSPARENT),
            null,
            Shader.TileMode.CLAMP
        )
        bouncePaint.shader = RadialGradient(
            cx + r * 0.42f, cy + r * 0.48f, r * 0.85f,
            intArrayOf(Color.parseColor("#55B2BEE2"), Color.TRANSPARENT),
            null,
            Shader.TileMode.CLAMP
        )
        arcPaint.shader = SweepGradient(
            cx, cy,
            intArrayOf(Color.TRANSPARENT, Color.parseColor("#665E72B8"), Color.parseColor("#FFB2BEE2"), Color.TRANSPARENT),
            floatArrayOf(0f, 0.14f, 0.32f, 0.44f)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width; val h = height
        if (w <= 0 || h <= 0) return
        ensureShaders(w, h)

        val cx = w * 0.5f; val cy = h * 0.5f
        val r = minOf(w, h) * 0.42f

        // 后台跑任务时的旋转冷靛外光环
        if (mode == Mode.BUSY) {
            val ar = r + 3.2f * d
            arcRect.set(cx - ar, cy - ar, cx + ar, cy + ar)
            canvas.save()
            canvas.rotate(arcAngle, cx, cy)
            canvas.drawArc(arcRect, 0f, 160f, false, arcPaint)
            canvas.restore()
        }

        // 3D 球体 + 顶光 + 淡紫底反光 + 细描边
        canvas.drawCircle(cx, cy, r, bodyPaint)
        canvas.drawCircle(cx, cy, r, bouncePaint)
        canvas.drawCircle(cx, cy, r, specPaint)
        canvas.drawCircle(cx, cy, r - 0.6f * d, rimPaint)

        when (mode) {
            Mode.RECORDING -> {
                val fm = recTextPaint.fontMetrics
                val baseY = cy - (fm.ascent + fm.descent) * 0.5f
                canvas.drawText("■ ${recSec}s", cx, baseY, recTextPaint)
            }
            Mode.DONE -> {
                val exOff = r * 0.30f
                val aw = r * 0.34f
                for (s in listOf(-1f, 1f)) {
                    val ex = cx + s * exOff
                    eyeRect.set(ex - aw * 0.5f, cy - r * 0.08f, ex + aw * 0.5f, cy + r * 0.22f)
                    canvas.drawArc(eyeRect, 200f, 140f, false, smilePaint)
                }
            }
            Mode.BUSY -> {
                val shift = sin(lookPhase) * (r * 0.12f)
                val exOff = r * 0.28f
                val ew = r * 0.22f
                val eh = r * 0.30f
                for (s in listOf(-1f, 1f)) {
                    val ex = cx + s * exOff + shift
                    eyeRect.set(ex - ew * 0.5f, cy - eh * 0.5f, ex + ew * 0.5f, cy + eh * 0.5f)
                    canvas.drawRoundRect(eyeRect, ew * 0.5f, ew * 0.5f, eyePaint)
                }
            }
            Mode.IDLE -> {
                val exOff = r * 0.28f
                if (blinkClosed) {
                    val lw = r * 0.22f
                    for (s in listOf(-1f, 1f)) {
                        val ex = cx + s * exOff
                        canvas.drawLine(ex - lw * 0.5f, cy + r * 0.03f, ex + lw * 0.5f, cy + r * 0.03f, blinkPaint)
                    }
                } else {
                    val ew = r * 0.22f
                    val eh = r * 0.30f
                    for (s in listOf(-1f, 1f)) {
                        val ex = cx + s * exOff
                        eyeRect.set(ex - ew * 0.5f, cy - eh * 0.5f, ex + ew * 0.5f, cy + eh * 0.5f)
                        canvas.drawRoundRect(eyeRect, ew * 0.5f, ew * 0.5f, eyePaint)
                    }
                }
            }
        }
    }
}

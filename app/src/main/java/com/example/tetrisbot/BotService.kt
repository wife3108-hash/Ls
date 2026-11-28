package com.example.tetrisbot

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.*
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.sign

/**
 * 音量+ = 開始，音量- = 停止（需在無障礙設定裡把本服務關掉再重新打開一次）
 * 畫面左上角有小面板：調「距離」(倍率) 與「補償」(像素)，設定會自動保存。
 */
class BotService : AccessibilityService() {

    companion object {
        var instance: BotService? = null
        @Volatile var grabber: ScreenGrabber? = null
    }

    private val reader = BoardReader()
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val ui = Handler(Looper.getMainLooper())
    private var job: Job? = null

    // 可調參數
    private val prefs by lazy { getSharedPreferences("bot", Context.MODE_PRIVATE) }
    @Volatile private var gain = 1.0f      // 距離倍率
    @Volatile private var offsetPx = 0     // 每次滑動額外補償（抵銷觸控 slop，對應「少滑一格」）
    @Volatile private var verify = true    // 滑完重新讀位置，差幾格就補滑

    private var panel: LinearLayout? = null
    private lateinit var statusTv: TextView
    private lateinit var gainTv: TextView
    private lateinit var offTv: TextView
    private lateinit var verifyBtn: Button

    override fun onServiceConnected() {
        instance = this
        gain = prefs.getFloat("gain", 1.0f)
        offsetPx = prefs.getInt("off", 0)
        verify = prefs.getBoolean("verify", true)
        serviceInfo = serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS }
        buildPanel()
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() { stop() }
    override fun onDestroy() { stop(); panel?.let { getSystemService(WindowManager::class.java).removeView(it) }; super.onDestroy() }

    // 音量鍵控制（消耗掉按鍵，不會真的調音量）
    override fun onKeyEvent(event: KeyEvent): Boolean {
        val k = event.keyCode
        if (k != KeyEvent.KEYCODE_VOLUME_UP && k != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            if (k == KeyEvent.KEYCODE_VOLUME_UP) start() else stop()
        }
        return true
    }

    fun toggle() { if (job?.isActive == true) stop() else start() }
    fun start() { if (job?.isActive == true) return; job = scope.launch { loop() }; refreshUi() }
    fun stop() { job?.cancel(); refreshUi() }

    // ---------- 主迴圈 ----------
    private suspend fun loop() {
        val dm = resources.displayMetrics
        val W = dm.widthPixels.toFloat(); val H = dm.heightPixels.toFloat()
        val cellW = reader.cellW(dm.widthPixels)
        val cx = reader.boardCenterX(dm.widthPixels)

        while (currentCoroutineContext().isActive) {
            val g = grabber
            if (g == null) {
                delay(50)
                continue
            }
            val bmp = g.latest()
            if (bmp == null) {
                delay(10)
                continue
            }
            val screen = reader.read(bmp)
            val falling = fallingAtSpawn(screen)
            if (!isTetromino(falling)) { delay(10); continue }

            val locked = lockedOf(screen)
            val move = bestMove(locked, falling)
            if (move == null) {
                delay(100)
                continue
            }

            // 1) 旋轉
            if (move.rotations > 0) {
                val cw = move.rotations != 3
                val n = if (cw) move.rotations else 1
                val x = if (cw) W * 0.8f else W * 0.2f
                val b = GestureDescription.Builder()
                repeat(n) { b.addStroke(stroke(x, H * 0.62f, x, H * 0.62f, it * 60L, 30)) }
                dispatch(b.build())
                delay(50)
            }

            // 2) 旋轉後重新讀位置
            val s2 = reader.read(g.latest() ?: continue)
            val cur = diffCells(s2, locked)
            if (!isTetromino(cur)) continue
            val dx = move.col - cur.minOf { it.first }

            // 3) 移動（+ 可選的校驗補滑）與硬降
            if (dx == 0) {
                dispatch(drop(cx, H, 0))
            } else if (!verify) {
                val b = GestureDescription.Builder()
                b.addStroke(moveStroke(cx, H, dx, cellW, 0))
                b.addStroke(dropStroke(cx, H, 90))
                dispatch(b.build())
            } else {
                dispatch(GestureDescription.Builder().addStroke(moveStroke(cx, H, dx, cellW, 0)).build())
                delay(40)
                val s3 = g.latest()?.let { reader.read(it) }
                val cur3 = s3?.let { diffCells(it, locked) }
                if (cur3 != null && isTetromino(cur3)) {
                    val dx2 = move.col - cur3.minOf { it.first }
                    if (dx2 != 0) {
                        dispatch(GestureDescription.Builder().addStroke(moveStroke(cx, H, dx2, cellW, 0)).build())
                    }
                }
                dispatch(drop(cx, H, 0))
            }
            delay(120)
        }
    }

    private fun moveStroke(cx: Float, H: Float, dx: Int, cellW: Float, start: Long): GestureDescription.StrokeDescription {
        val dist = dx * cellW * gain + sign(dx.toFloat()) * offsetPx
        return stroke(cx, H * 0.5f, cx + dist, H * 0.5f, start, 70)
    }
    private fun dropStroke(cx: Float, H: Float, start: Long) = stroke(cx, H * 0.45f, cx, H * 0.75f, start, 40)
    private fun drop(cx: Float, H: Float, start: Long) = GestureDescription.Builder().addStroke(dropStroke(cx, H, start)).build()

    private fun stroke(x1: Float, y1: Float, x2: Float, y2: Float, start: Long, dur: Long) =
        GestureDescription.StrokeDescription(
            Path().apply { moveTo(x1, y1); if (x1 != x2 || y1 != y2) lineTo(x2, y2) }, start, dur
        )

    private suspend fun dispatch(g: GestureDescription) = suspendCancellableCoroutine<Unit> { c ->
        val ok = dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) { if (c.isActive) c.resume(Unit) }
            override fun onCancelled(d: GestureDescription?) { if (c.isActive) c.resume(Unit) }
        }, null)
        if (!ok && c.isActive) c.resume(Unit)
    }

    // ---------- 左上角調整面板（無障礙覆蓋層，不需要額外懸浮窗權限） ----------
    private fun buildPanel() {
        ui.post {
            val d = resources.displayMetrics.density
            fun lbl() = TextView(this).apply { setTextColor(Color.WHITE); textSize = 12f }
            fun btn(t: String, f: () -> Unit) = Button(this).apply {
                text = t; textSize = 12f; minWidth = 0; minimumWidth = (44 * d).toInt()
                minHeight = 0; minimumHeight = (34 * d).toInt(); setPadding(0, 0, 0, 0)
                setOnClickListener { f() }
            }
            fun row(vararg v: android.view.View) = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                v.forEach { addView(it) }
            }
            statusTv = lbl(); gainTv = lbl(); offTv = lbl()
            verifyBtn = btn("") { verify = !verify; prefs.edit().putBoolean("verify", verify).apply(); refreshUi() }
            val p = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(0xAA000000.toInt())
                val pad = (6 * d).toInt(); setPadding(pad, pad, pad, pad)
                addView(statusTv)
                addView(row(gainTv, btn("-") { setGain(gain - 0.02f) }, btn("+") { setGain(gain + 0.02f) }))
                addView(row(offTv, btn("-") { setOff(offsetPx - 5) }, btn("+") { setOff(offsetPx + 5) }))
                addView(verifyBtn)
            }
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP or Gravity.START; x = 0; y = (24 * d).toInt() }
            getSystemService(WindowManager::class.java).addView(p, lp)
            panel = p
            refreshUi()
        }
    }

    private fun setGain(v: Float) { gain = v.coerceIn(0.5f, 1.8f); prefs.edit().putFloat("gain", gain).apply(); refreshUi() }
    private fun setOff(v: Int) { offsetPx = v.coerceIn(-60, 120); prefs.edit().putInt("off", offsetPx).apply(); refreshUi() }

    private fun refreshUi() = ui.post {
        if (panel == null) return@post
        statusTv.text = if (job?.isActive == true) "● 運行中（音量-停止）" else "○ 已停止（音量+開始）"
        gainTv.text = "距離 ×%.2f ".format(gain)
        offTv.text = "補償 %+dpx ".format(offsetPx)
        verifyBtn.text = "校驗補滑：" + if (verify) "開" else "關"
    }
}

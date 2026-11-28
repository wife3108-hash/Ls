package com.example.tetrisbot

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.*
import kotlin.coroutines.resume

class BotService : AccessibilityService() {

    companion object {
        var instance: BotService? = null
        @Volatile var grabber: ScreenGrabber? = null     // 由 CaptureService 設定
        const val SWIPE_GAIN = 1.0f      // 校準：滑動距離 = 欄數 × 格寬 × GAIN
    }

    private val reader = BoardReader()
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var job: Job? = null

    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() { stop() }

    fun toggle() { if (job?.isActive == true) stop() else start() }
    fun start() { job = scope.launch { loop() } }
    fun stop() { job?.cancel() }

    private suspend fun loop() {
        val dm = resources.displayMetrics
        val W = dm.widthPixels.toFloat(); val H = dm.heightPixels.toFloat()
        val cellW = reader.cellW(dm.widthPixels)
        val cx = reader.boardCenterX(dm.widthPixels)

        while (currentCoroutineContext().isActive) {
            val g = grabber ?: run { delay(50); continue }
            val bmp = g.latest() ?: run { delay(10); continue }
            val screen = reader.read(bmp)
            val falling = fallingAtSpawn(screen)
            if (!isTetromino(falling)) { delay(10); continue }

            val locked = lockedOf(screen)
            val move = bestMove(locked, falling) ?: run { delay(100); continue }

            // 1) 旋轉：3 次順時針 = 1 次逆時針
            if (move.rotations > 0) {
                val cw = move.rotations != 3
                val n = if (cw) move.rotations else 1
                val x = if (cw) W * 0.8f else W * 0.2f
                val b = GestureDescription.Builder()
                repeat(n) { b.addStroke(stroke(x, H * 0.62f, x, H * 0.62f, it * 60L, 30)) }
                dispatch(b.build())
                delay(50)                     // 等畫面更新
            }

            // 2) 旋轉後重新讀位置（各遊戲旋轉軸心不同，所以實測）
            val s2 = reader.read(g.latest() ?: continue)
            val cur = diffCells(s2, locked)
            if (!isTetromino(cur)) continue
            val dx = move.col - cur.minOf { it.first }

            // 3) 左右滑動 + 硬降（同一個手勢內依序）
            val b = GestureDescription.Builder()
            var t = 0L
            if (dx != 0) {
                val dist = dx * cellW * SWIPE_GAIN
                b.addStroke(stroke(cx, H * 0.5f, cx + dist, H * 0.5f, 0, 70)); t = 90
            }
            b.addStroke(stroke(cx, H * 0.45f, cx, H * 0.75f, t, 40))
            dispatch(b.build())
            delay(120)                        // 等方塊鎖定、新方塊出現
        }
    }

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
}

package com.example.tetrisbot

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.util.Log

/**
 * 修正重點：
 * 1. 先 startForeground(type=mediaProjection)，再 getMediaProjection（Android 14+ 的順序要求）
 * 2. createVirtualDisplay 之前必須 registerCallback（targetSdk 34+ 沒註冊會直接丟 IllegalStateException）
 * 3. 用 WindowManager 取真實螢幕尺寸
 * MainActivity 啟動此服務時要帶 EXTRA_CODE / EXTRA_DATA（onActivityResult 的 resultCode 與 data）
 */
class CaptureService : Service() {
    companion object { const val EXTRA_CODE = "code"; const val EXTRA_DATA = "data" }

    private var projection: MediaProjection? = null
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("cap", "capture", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "cap")
            .setContentTitle("螢幕辨識服務正在執行")
            .setSmallIcon(android.R.drawable.ic_menu_camera).build()
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(1, n)

        try {
            val code = intent?.getIntExtra(EXTRA_CODE, 0) ?: return START_NOT_STICKY
            @Suppress("DEPRECATION")
            val data = intent.getParcelableExtra<Intent>(EXTRA_DATA) ?: return START_NOT_STICKY
            val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val p = mpm.getMediaProjection(code, data)
            p.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    BotService.grabber?.release(); BotService.grabber = null
                    Log.w("TetrisBot", "projection stopped")
                }
            }, Handler(Looper.getMainLooper()))
            projection = p

            val b = getSystemService(android.view.WindowManager::class.java).currentWindowMetrics.bounds
            BotService.grabber = ScreenGrabber(p, b.width(), b.height(), resources.displayMetrics.densityDpi)
            Log.i("TetrisBot", "capture started ${b.width()}x${b.height()}")
            DebugDump.start(this)
        } catch (e: Throwable) {
            Log.e("TetrisBot", "capture failed", e)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() { projection?.stop(); super.onDestroy() }
}

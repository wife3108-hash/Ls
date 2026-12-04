package com.example.tetrisbot

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager

class CaptureService : Service() {
    companion object {
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        private const val CHANNEL = "ls_capture"
        private const val TAG = "TetrisBot"
    }

    private var projection: MediaProjection? = null
    private var grabber: ScreenGrabber? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        val notification = Notification.Builder(this, CHANNEL)
            .setContentTitle("LS Tetris Bot")
            .setContentText("螢幕辨識服務正在執行")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(1, notification)
        }

        return try {
            val source = intent ?: error("Missing service intent")
            val code = source.getIntExtra(EXTRA_RESULT_CODE, 0)
            val data = getResultData(source) ?: error("Missing MediaProjection result data")

            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val newProjection = manager.getMediaProjection(code, data)
            projection = newProjection

            // Android 14+ requires a callback before createVirtualDisplay().
            val callback = object : MediaProjection.Callback() {
                override fun onStop() {
                    Log.w(TAG, "MediaProjection stopped by system")
                    releaseCapture(stopProjection = false)
                    stopSelf()
                }
            }
            newProjection.registerCallback(callback, Handler(Looper.getMainLooper()))

            // ScreenGrabber creates the VirtualDisplay, so registration must happen first.
            val (width, height, densityDpi) = getRealScreenSize()
            grabber = ScreenGrabber(newProjection, width, height, densityDpi)
            BotService.grabber = grabber

            DebugDump.start(this)
            Log.i(TAG, "capture started: ${width}x${height}")
            START_NOT_STICKY
        } catch (t: Throwable) {
            Log.e(TAG, "capture startup failed", t)
            releaseCapture(stopProjection = true)
            stopSelf(startId)
            START_NOT_STICKY
        }
    }

    @Suppress("DEPRECATION")
    private fun getResultData(source: Intent): Intent? {
        return if (Build.VERSION.SDK_INT >= 33) {
            source.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            source.getParcelableExtra(EXTRA_RESULT_DATA) as? Intent
        }
    }

    @Suppress("DEPRECATION")
    private fun getRealScreenSize(): Triple<Int, Int, Int> {
        val densityDpi = resources.displayMetrics.densityDpi
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = (getSystemService(WINDOW_SERVICE) as WindowManager).currentWindowMetrics
            Triple(metrics.bounds.width(), metrics.bounds.height(), densityDpi)
        } else {
            val metrics = DisplayMetrics()
            (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
            Triple(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
        }
    }

    private fun releaseCapture(stopProjection: Boolean) {
        DebugDump.stop()
        BotService.grabber = null
        grabber?.release()
        grabber = null
        val oldProjection = projection
        projection = null
        if (stopProjection) oldProjection?.stop()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "螢幕擷取", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    override fun onDestroy() {
        releaseCapture(stopProjection = true)
        super.onDestroy()
    }
}

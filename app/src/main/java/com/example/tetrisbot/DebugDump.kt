package com.example.tetrisbot

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/** Writes a marked screenshot every four seconds for board-alignment diagnostics. */
object DebugDump {
    private const val TAG = "TetrisBot"
    private const val INTERVAL_MS = 4_000L
    private val running = AtomicBoolean(false)
    @Volatile private var worker: Thread? = null

    fun start(context: Context) {
        if (!running.compareAndSet(false, true)) return
        val output = File(context.getExternalFilesDir(null) ?: context.filesDir, "debug.png")
        val appContext = context.applicationContext
        worker = Thread({
            val reader = BoardReader()
            while (running.get() && !Thread.currentThread().isInterrupted) {
                try {
                    val grabber = BotService.grabber
                    val bitmap = grabber?.latest()
                    if (bitmap == null) {
                        Log.w(TAG, "no frame (grabber=${grabber != null})")
                    } else {
                        writeMarkedFrame(bitmap, reader, output)
                    }
                } catch (t: Throwable) {
                    Log.e(TAG, "debug dump failed", t)
                }

                try {
                    Thread.sleep(INTERVAL_MS)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
            }
            running.set(false)
        }, "TetrisBot-DebugDump").apply {
            isDaemon = true
            start()
        }
    }

    private fun writeMarkedFrame(bitmap: Bitmap, reader: BoardReader, output: File) {
        val board = reader.read(bitmap)
        val falling = fallingAtSpawn(board)
        Log.i(
            TAG,
            "falling=${falling.size} valid=${isTetromino(falling)} " +
                "accessibility=${BotService.instance != null}"
        )

        val marked = bitmap.copy(Bitmap.Config.ARGB_8888, true) ?: return
        try {
            val canvas = Canvas(marked)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            val width = marked.width.toFloat()
            val height = marked.height.toFloat()
            val left = 0.1967f
            val right = 0.8068f
            val top = 0.2376f
            val bottom = 0.7842f
            val cellWidth = (right - left) * width / COLS
            val cellHeight = (bottom - top) * height / ROWS
            paint.style = Paint.Style.FILL
            for (row in 0 until ROWS) {
                for (col in 0 until COLS) {
                    paint.color = if (board[row][col]) Color.GREEN else Color.RED
                    val x = (left * width + (col + 0.5f) * cellWidth)
                    val y = (top * height + (row + 0.5f) * cellHeight)
                    canvas.drawCircle(x, y, (width / 240f).coerceIn(5f, 12f), paint)
                }
            }
            output.parentFile?.mkdirs()
            FileOutputStream(output).use { stream ->
                check(marked.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                    "Bitmap PNG compression failed"
                }
            }
            Log.i(TAG, "debug image written: ${output.absolutePath}")
        } finally {
            marked.recycle()
        }
    }

    fun stop() {
        running.set(false)
        worker?.interrupt()
        worker = null
    }
}

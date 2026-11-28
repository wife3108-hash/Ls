package com.example.tetrisbot

import android.content.Context
import android.graphics.*
import android.util.Log
import java.io.File
import java.io.FileOutputStream

/**
 * 每 4 秒把當前畫面存成 debug.png，並畫出 10×20 取樣點（綠=判定有方塊，紅=空）。
 * 位置：Android/data/com.example.tetrisbot/files/debug.png
 * 用來確認：1) 截圖有拿到 2) 取樣格是否對齊棋盤。同時 Log 出頂部掉落方塊格數。
 */
object DebugDump {
    private var started = false
    fun start(ctx: Context) {
        if (started) return; started = true
        val out = File(ctx.getExternalFilesDir(null), "debug.png")
        val reader = BoardReader()
        Thread {
            while (true) {
                try {
                    val g = BotService.grabber
                    val bmp = g?.latest()
                    if (bmp == null) Log.w("TetrisBot", "no frame (grabber=${g != null})")
                    else {
                        val scr = reader.read(bmp)
                        val falling = fallingAtSpawn(scr)
                        Log.i("TetrisBot", "falling=${falling.size} valid=${isTetromino(falling)} " +
                            "instance=${BotService.instance != null}")
                        val c = bmp.copy(Bitmap.Config.ARGB_8888, true)
                        val cv = Canvas(c); val p = Paint()
                        val w = c.width; val h = c.height
                        val cw = (0.8068f - 0.1967f) * w / COLS; val ch = (0.7842f - 0.2376f) * h / ROWS
                        for (r in 0 until ROWS) for (col in 0 until COLS) {
                            p.color = if (scr[r][col]) Color.GREEN else Color.RED
                            cv.drawCircle(0.1967f * w + (col + .5f) * cw, 0.2376f * h + (r + .5f) * ch, 8f, p)
                        }
                        FileOutputStream(out).use { c.compress(Bitmap.CompressFormat.PNG, 90, it) }
                    }
                } catch (e: Throwable) { Log.e("TetrisBot", "dump", e) }
                Thread.sleep(4000)
            }
        }.start()
    }
}

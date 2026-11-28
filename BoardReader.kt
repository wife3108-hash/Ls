package com.example.tetrisbot

import android.graphics.Bitmap
import android.graphics.Color

/**
 * 棋盤位置用螢幕比例表示（取自你的截圖 1159 寬：x 228–935、y 612–2020）。
 * 若偵測不準，先調這四個數字與 threshold。
 */
class BoardReader(
    private val left: Float = 0.1967f,
    private val right: Float = 0.8068f,
    private val top: Float = 0.2376f,
    private val bottom: Float = 0.7842f,
    private val threshold: Int = 110,   // 背景是深藍（R、G 都低），方塊的 R 或 G 會高
) {
    fun cellW(screenW: Int) = (right - left) * screenW / COLS
    fun boardCenterX(screenW: Int) = (left + right) / 2f * screenW

    fun read(bmp: Bitmap): Array<BooleanArray> {
        val w = bmp.width; val h = bmp.height
        val cw = (right - left) * w / COLS
        val ch = (bottom - top) * h / ROWS
        return Array(ROWS) { r ->
            BooleanArray(COLS) { c ->
                val x = (left * w + (c + 0.5f) * cw).toInt().coerceIn(0, w - 1)
                val y = (top * h + (r + 0.5f) * ch).toInt().coerceIn(0, h - 1)
                val p = bmp.getPixel(x, y)
                Color.red(p) > threshold || Color.green(p) > threshold
            }
        }
    }
}

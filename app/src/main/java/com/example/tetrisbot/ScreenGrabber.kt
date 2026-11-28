package com.example.tetrisbot
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.media.projection.MediaProjection

class ScreenGrabber(projection: MediaProjection, private val w: Int, private val h: Int, dpi: Int) {
    private val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
    private val display = projection.createVirtualDisplay("tetris-cap", w, h, dpi,
        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.surface, null, null)
    private var last: Bitmap? = null
    fun latest(): Bitmap? {
        val img = reader.acquireLatestImage() ?: return last
        try {
            val p = img.planes[0]
            val rowPad = p.rowStride - p.pixelStride * w
            val bmp = Bitmap.createBitmap(w + rowPad / p.pixelStride, h, Bitmap.Config.ARGB_8888)
            bmp.copyPixelsFromBuffer(p.buffer)
            last = if (rowPad == 0) bmp else Bitmap.createBitmap(bmp, 0, 0, w, h)
        } finally { img.close() }
        return last
    }
    fun release() { display.release(); reader.close() }
}

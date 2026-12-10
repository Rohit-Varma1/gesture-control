package com.rohitvarma.gesturecontrol

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Picture
import android.graphics.RectF
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.HardwareRenderer
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.hardware.HardwareBuffer
import android.media.ImageReader
import android.os.Build
import android.util.Log
import java.io.File
import java.io.FileOutputStream

/**
 * Test hook (dumpsys ... screenshot-card-frames <look> <ms,ms,...>): draws the screenshot card at the given
 * moments over a screenshot of the screen as it is, on the GPU as the card window does, and writes each
 * frame to files/card-frames/<look>_<ms>.png. Screen recordings drop most frames while the card animates,
 * so this is how its motion is checked frame by frame on a phone.
 */
internal object ScreenshotCardFrames {
    fun render(context: Context, screen: Bitmap, style: ScreenshotCardStyle, ages: List<Long>, tuning: Map<ScreenshotCardDial, Float>, extend: Boolean = true): List<File> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return emptyList()
        val density = context.resources.displayMetrics.density
        val painter = ScreenshotCardPainter(density, screen.width, screen.height, style, extend = extend, delete = true, tuning = tuning, stepClothHere = true)
        val dir = File(context.getExternalFilesDir(null), "card-frames").apply { mkdirs() }
        val out = ArrayList<File>()
        try {
            for (age in ages.sorted()) {
                val draw: (Canvas) -> Unit = { canvas ->
                    canvas.drawBitmap(screen, null, RectF(0f, 0f, screen.width.toFloat(), screen.height.toFloat()), null)
                    painter.draw(canvas, screen, age, menu = 0f, leave = 0f, slide = true, pressed = null)
                }
                val soft = if (Build.VERSION.SDK_INT >= 29) renderHardware(screen.width, screen.height, draw) else {
                    val picture = Picture()
                    draw(picture.beginRecording(screen.width, screen.height))
                    picture.endRecording()
                    Bitmap.createBitmap(picture).let { hardware ->
                        hardware.copy(Bitmap.Config.ARGB_8888, false).also { hardware.recycle() }
                    }
                }
                check(!painter.renderingFailed) { "${style.storageValue} fell back while rendering frame $age" }
                val file = File(dir, "${style.storageValue}${if (extend) "" else "-3"}_${age.toString().padStart(4, '0')}.png")
                FileOutputStream(file).use { soft.compress(Bitmap.CompressFormat.PNG, 100, it) }
                soft.recycle()
                out += file
            }
        } catch (e: RuntimeException) {
            Log.w("GestureLongShot", "Card frames failed", e)
        } finally {
            painter.release()
        }
        return out
    }

    /** A real hardware canvas: Picture's recording canvas cannot draw the surface's RenderNode shadow. */
    @androidx.annotation.RequiresApi(29)
    private fun renderHardware(width: Int, height: Int, draw: (Canvas) -> Unit): Bitmap {
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2,
            HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT)
        val node = RenderNode("Screenshot frame test").apply { setPosition(0, 0, width, height) }
        val renderer = HardwareRenderer()
        try {
            draw(node.beginRecording(width, height))
            node.endRecording()
            renderer.setSurface(reader.surface)
            renderer.setContentRoot(node)
            renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
            val image = checkNotNull(reader.acquireNextImage()) { "No rendered screenshot frame" }
            image.use {
                val buffer = checkNotNull(it.hardwareBuffer)
                buffer.use { hw ->
                    val bitmap = checkNotNull(Bitmap.wrapHardwareBuffer(hw, ColorSpace.get(ColorSpace.Named.SRGB)))
                    try { return checkNotNull(bitmap.copy(Bitmap.Config.ARGB_8888, false)) }
                    finally { bitmap.recycle() }
                }
            }
        } finally { renderer.destroy(); node.discardDisplayList(); reader.close() }
    }
}

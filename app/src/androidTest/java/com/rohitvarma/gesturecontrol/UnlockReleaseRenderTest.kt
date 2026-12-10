package com.rohitvarma.gesturecontrol

import android.graphics.*
import android.hardware.HardwareBuffer
import android.media.ImageReader
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 33)
class UnlockReleaseRenderTest {
    @Test fun completeNativeCycleAndDialExtremes() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        // Personal Home captures stay outside Git and APKs. Supply a local fixture explicitly
        // for comparison, otherwise use this reproducible, non-personal test pattern.
        val fixture = InstrumentationRegistry.getArguments().getString("releaseScreenshot")
        val shot = if (fixture != null) requireNotNull(BitmapFactory.decodeFile(fixture)) else syntheticHome()
        require(shot.width == 1080 && shot.height == 2410)
        val blur = UnlockRelease.blur(shot)
        val out = File(instrumentation.targetContext.getExternalFilesDir(null), "release-native").apply { mkdirs() }
        val renderer = UnlockRelease()
        val shotShader = UnlockRelease.linear(shot); val blurShader = UnlockRelease.linear(blur)
        val reader = ImageReader.newInstance(540, 1205, PixelFormat.RGBA_8888, 2,
            HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT)
        val node = RenderNode("Release verification").apply { setPosition(0, 0, 540, 1205) }
        val hardware = HardwareRenderer().apply { setSurface(reader.surface); setContentRoot(node); isOpaque = true }
        try {
            fun render(t: Float, strength: Float, name: String) {
                val canvas = node.beginRecording(540, 1205)
                canvas.scale(.5f, .5f)
                renderer.draw(canvas, shotShader, blurShader, 1080, 2410, t, strength, 0f, 0f)
                node.endRecording()
                hardware.createRenderRequest().setWaitForPresent(true).syncAndDraw()
                var image = reader.acquireNextImage()
                var tries = 0
                while (image == null && tries++ < 100) { Thread.sleep(10); image = reader.acquireNextImage() }
                val acquired = requireNotNull(image)
                val buffer = requireNotNull(acquired.hardwareBuffer)
                val bitmap = requireNotNull(Bitmap.wrapHardwareBuffer(buffer, ColorSpace.get(ColorSpace.Named.SRGB)))
                val pixels = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                File(out, "$name.png").outputStream().use { pixels.compress(Bitmap.CompressFormat.PNG, 100, it) }
                assertEquals(255, Color.alpha(pixels.getPixel(270, 600)))
                pixels.recycle(); bitmap.recycle(); buffer.close(); acquired.close()
            }
            for (frame in 0..114) render(frame / 60f, .35f, "%03d".format(frame))
            for (strength in floatArrayOf(0f, 2f)) for (frame in 0..19)
                render(frame / 10f, strength, "strength-${(strength*100).toInt()}-$frame")
        } finally { hardware.destroy(); reader.close(); node.discardDisplayList() }
    }

    private fun syntheticHome(): Bitmap = Bitmap.createBitmap(1080, 2410, Bitmap.Config.ARGB_8888).apply {
        val canvas = Canvas(this)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, 1080f, 2410f, intArrayOf(0xff182b42.toInt(), 0xff4c4565.toInt(), 0xff132e39.toInt()), null, Shader.TileMode.CLAMP)
        canvas.drawPaint(paint)
        paint.shader = null
        paint.textSize = 64f
        for (y in 0..7) for (x in 0..3) {
            paint.color = Color.rgb(80 + x * 35, 90 + y * 17, 170)
            val left = 55f + x * 260; val top = 100f + y * 280
            canvas.drawRoundRect(left, top, left + 180, top + 180, 38f, 38f, paint)
            paint.color = Color.WHITE
            canvas.drawText("${y * 4 + x}", left + 40, top + 110, paint)
        }
    }
}

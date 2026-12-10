package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Picture
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File

@SdkSuppress(minSdkVersion = 33)
class KeyboardMotionRenderTest {
    @Test fun renderSelectedLightsAndReturnToRest() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = File(ctx.getExternalFilesDir(null), "key-studies").apply { mkdirs() }
        val fixture = File(folder, "keyboard.png")
        val board = if (fixture.exists()) requireNotNull(BitmapFactory.decodeFile(fixture.path)) else
            Bitmap.createBitmap(1080, 1044, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.DKGRAY)
                Canvas(this).drawText("G", 540f, 500f, Paint().apply { color = Color.WHITE; textSize = 70f })
            }
        val box = PlateBox(493f, 434f, 586f, 561f)
        val renderer = KeyboardLightRenderer(2.625f).apply {
            plates = KeyboardPlates(listOf(box), listOf("g"), 145f, 868f)
            lightBackdrop = board
            glyphs = listOf(KeyboardThemeArt.Cover(0,0,1,1,floatArrayOf(0f),0,0,1))
        }
        fun render(now: Long): Bitmap {
            val pic = Picture()
            val c = pic.beginRecording(540, 522)
            c.scale(.5f, .5f)
            renderer.draw(c, 1080, 1044, now)
            pic.endRecording()
            val hw = Bitmap.createBitmap(pic, 540, 522, Bitmap.Config.HARDWARE)
            val overlay = hw.copy(Bitmap.Config.ARGB_8888, false)
            hw.recycle()
            val composite = Bitmap.createBitmap(540, 522, Bitmap.Config.ARGB_8888)
            Canvas(composite).apply {
                drawBitmap(board, null, android.graphics.Rect(0, 0, 540, 522), null)
                drawBitmap(overlay, null, android.graphics.Rect(0, 0, 540, 522), null)
            }
            overlay.recycle()
            return composite
        }
        try {
            val base = render(0)
            File(folder, "base.png").outputStream().use { base.compress(Bitmap.CompressFormat.PNG, 100, it) }
            for (style in listOf(KeyboardLightStyle.UNDERTOW, KeyboardLightStyle.BELLOWS, KeyboardLightStyle.LOUVER)) {
                renderer.settings = KeyboardLightSettings(style = style)
                renderer.press(KeyboardPress(540f, 498f, 0))
                for (n in 0..59) {
                    val t = n * 1000L / 60
                    val image = render(t)
                    if (fixture.exists()) File(folder, "${style.preferenceValue}-%02d.png".format(n)).outputStream().use {
                        image.compress(Bitmap.CompressFormat.PNG, 100, it)
                    }
                    if (n in 5..40) assertFalse("No motion: ${style.label} frame $n", base.sameAs(image))
                    if (n == 59 || n == 0) assertTrue("Rest: ${style.label} frame $n", base.sameAs(image))
                    image.recycle()
                }
                assertFalse(renderer.animating(981))
            }
            base.recycle()
        } finally { renderer.release() }
    }
}

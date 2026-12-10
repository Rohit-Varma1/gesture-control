package com.rohitvarma.gesturecontrol

import com.google.zxing.WriterException
import com.google.zxing.common.BitMatrix
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsQrTest {
    private val source = SettingsBackupSource(
        deviceName = "Pixel 11 Pro",
        appVersionName = "0.37.10-dev",
        appVersionCode = 224,
        createdAtMillis = 1_791_000_000_000L,
    )

    // Shaped like the Pixel's real settings (494 keys, mostly numbers) and two shrunk icons.
    private val values: Map<String, Any> = buildMap {
        val random = Random(7)
        repeat(395) { put("setting_number_$it", random.nextInt(0, 2_000)) }
        repeat(30) { put("setting_switch_$it", random.nextBoolean()) }
        repeat(62) { put("setting_text_$it", "com.example.app${random.nextInt(100)},look_${random.nextInt(9)}") }
        repeat(7) { put("setting_set_$it", setOf("a$it", "b$it", "c$it")) }
        put("quick_apps_glass_frost", 0.35f)
        put("long_confirmation_millis_v2", 450L)
    }
    private val icons = mapOf(
        "system_17755821.png" to Random(1).nextBytes(2_942),
        "system_6ea0f490.png" to Random(2).nextBytes(2_618),
    )

    @Test
    fun settingsAndIconsSurviveThePayload() {
        val read = SettingsQr.decodePayload(SettingsQr.encodePayload(source, values, icons))

        assertEquals(source, read.source)
        assertEquals(values, read.values)
        assertEquals(icons.keys, read.shortcutIcons.keys)
        icons.forEach { (name, bytes) -> assertArrayEquals(bytes, read.shortcutIcons.getValue(name)) }
    }

    @Test
    fun phoneLocalValuesStayOutOfThePayload() {
        val withLocal = values + (DockBackgroundPreferences.KEY_ENABLED to true)
        val read = SettingsQr.decodePayload(SettingsQr.encodePayload(source, withLocal, emptyMap()))

        assertTrue(DockBackgroundPreferences.KEY_ENABLED !in read.values)
    }

    @Test
    fun aFullFrameIsTheMostVersion20Holds() {
        SettingsQr.encodeFrame(ByteArray(SettingsQr.FRAME_BYTES) { 1 })
        assertThrows { SettingsQr.encodeFrame(ByteArray(SettingsQr.FRAME_BYTES + 1) { 1 }) }
    }

    @Test
    fun screenFramesReadInAnyOrderRebuildThePayload() {
        val payload = SettingsQr.encodePayload(source, values, icons)
        val frames = SettingsQr.frames(payload)
        val collector = SettingsQrCollector()

        // A camera sees parts out of order, some twice, and other QR codes on the way.
        val seen = (frames.shuffled(Random(3)) + frames.take(3)).map { frame ->
            val code = SettingsQr.encodeFrame(frame)
            assertEquals(97 + 2 * SettingsQr.QUIET_ZONE, code.width)
            val (luminance, edge) = luminance(code, modulePx = 3)
            requireNotNull(SettingsQr.readCameraFrame(luminance, edge, edge, edge))
        }
        assertEquals(SettingsQrCollector.Added.NOT_OURS, collector.add("https://example.com".toByteArray()))
        seen.forEach { collector.add(it) }

        assertTrue(collector.isComplete)
        assertArrayEquals(payload, collector.payload())
    }

    @Test
    fun aPartOfAnotherExportStartsOver() {
        val first = SettingsQr.frames(SettingsQr.encodePayload(source, values, icons))
        val second = SettingsQr.frames(
            SettingsQr.encodePayload(source, values + ("setting_number_0" to -1), icons),
        )
        val collector = SettingsQrCollector()
        first.dropLast(1).forEach { collector.add(it) }
        collector.add(second.first())

        assertEquals(setOf(0), collector.received)
        assertNull(collector.payload())
    }

    @Test
    fun aSavedPictureIsReadBack() {
        val payload = SettingsQr.encodePayload(source, values, icons)
        val picture = picture(payload)
        val collector = SettingsQrCollector()

        SettingsQr.readPicture(picture.pixels.toLuminance(), picture.width, picture.height, collector)

        assertArrayEquals(payload, collector.payload())
    }

    @Test
    fun aSavedPictureSharedSmallerAsJpegIsReadBack() {
        val payload = SettingsQr.encodePayload(source, values, icons)
        val picture = picture(payload)
        val pixels = picture.pixels
        val width = picture.width
        val height = picture.height
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB).apply {
            setRGB(0, 0, width, height, pixels, 0, width)
        }
        // About what a messenger does: 80% of the size, JPEG quality 70.
        val smaller = BufferedImage(width * 4 / 5, height * 4 / 5, BufferedImage.TYPE_INT_RGB).apply {
            createGraphics().apply {
                setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                drawImage(image, 0, 0, getWidth(), getHeight(), null)
                dispose()
            }
        }
        val jpeg = ByteArrayOutputStream().also { out ->
            val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
            ImageIO.createImageOutputStream(out).use { stream ->
                writer.output = stream
                val param = writer.defaultWriteParam.apply {
                    compressionMode = ImageWriteParam.MODE_EXPLICIT
                    compressionQuality = 0.7f
                }
                writer.write(null, IIOImage(smaller, null, null), param)
            }
        }.toByteArray()
        val read = ImageIO.read(ByteArrayInputStream(jpeg))
        val readPixels = read.getRGB(0, 0, read.width, read.height, null, 0, read.width)
        val collector = SettingsQrCollector()

        SettingsQr.readPicture(readPixels.toLuminance(), read.width, read.height, collector)

        assertArrayEquals(payload, collector.payload())
    }

    private fun picture(payload: ByteArray): SettingsQr.PictureLayout = SettingsQr.picturePixels(
        SettingsQr.frames(payload).map { SettingsQr.encodeFrame(it) },
    )

    private fun luminance(code: BitMatrix, modulePx: Int): Pair<ByteArray, Int> {
        val edge = code.width * modulePx
        val bytes = ByteArray(edge * edge) { index ->
            if (code[(index % edge) / modulePx, (index / edge) / modulePx]) 0 else 255.toByte()
        }
        return bytes to edge
    }

    private fun IntArray.toLuminance() = ByteArray(size) { index ->
        val pixel = this[index]
        (((pixel shr 16 and 0xFF) + (pixel shr 8 and 0xFF) + (pixel and 0xFF)) / 3).toByte()
    }

    private fun assertThrows(block: () -> Unit) {
        val thrown = runCatching(block).exceptionOrNull()
        assertTrue("Expected a WriterException, got $thrown", thrown is WriterException)
    }
}

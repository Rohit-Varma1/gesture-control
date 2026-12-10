package com.rohitvarma.gesturecontrol

import java.io.File
import java.security.MessageDigest
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * These hashes were frozen from the final drafts Rohit approved on 2026-11-06, before their Android port.
 * The fixtures are the measured Gboard pages used by work/keyboard-calm-20261106/kt/Draft.kt.
 * They protect the approved material, key depth and lettering-area treatment, not just successful rendering.
 */
class KeyboardSculptedThemeArtTest {
    private val width = 1080
    private val height = 1044
    private val pictureHeight = 918
    private val density = 2.625f
    private val ids = listOf("atrium", "amber")

    @Before
    fun loadPackagedArtwork() {
        ids.forEach(::registerAsset)
    }

    @Test
    fun atriumRetainsItsApprovedLetterAndSymbolSurfaces() {
        assertDraft("atrium", "letters", "43ae2b7df565eb7a55b418b69afa27ef748277edbff223e9de8a7d9ea53aab95")
        assertDraft("atrium", "symbols", "79e4d7294105bbe013ed34d11b9a975f66bd0081706d3e83487975e5dbb02bf5")
    }

    @Test
    fun castAmberRetainsItsApprovedLetterAndSymbolSurfaces() {
        assertDraft("amber", "letters", "1601fd59af4205bf3289910edb4172faba4f7e75f9d9937eb31a2a023b8b4ef6")
        assertDraft("amber", "symbols", "f40733100479d0e065295e988ca0a28a7ebcbfe66d640fae133718367c6947d0")
    }

    @Test
    fun replacingArtworkInvalidatesItsRenderedScene() {
        val red = byteArrayOf(180.toByte(), 30, 40)
        val blue = byteArrayOf(30, 40, 180.toByte())
        for (id in ids) {
            try {
                KeyboardThemeArt.registerArchitectureImage(id, 2, 2, ByteArray(12) { red[it % 3] })
                val first = smallScene(id)
                KeyboardThemeArt.registerArchitectureImage(id, 2, 2, ByteArray(12) { blue[it % 3] })
                val replacement = smallScene(id)
                assertFalse("$id retained a cached scene from the previous artwork", first.contentEquals(replacement))
            } finally {
                registerAsset(id)
            }
        }
    }

    @Test
    fun artworkOwnsItsPixelsAfterRegistration() {
        for (id in ids) {
            try {
                val pixels = ByteArray(12) { if (it % 3 == 0) 180.toByte() else 30 }
                KeyboardThemeArt.registerArchitectureImage(id, 2, 2, pixels)
                val before = smallScene(id)
                pixels.fill(0)
                val after = KeyboardThemeArt.render(64, 64, 64, null, emptyList(), density,
                    look = look(id), keepScene = false)
                assertTrue("$id artwork must not change when the caller reuses its buffer", before.contentEquals(after))
            } finally {
                registerAsset(id)
            }
        }
    }

    @Test
    fun invalidArtworkIsRejectedBeforeReplacingTheCurrentImage() {
        for (id in ids) {
            val before = smallScene(id)
            assertThrows(IllegalArgumentException::class.java) {
                KeyboardThemeArt.registerArchitectureImage(id, 0, 0, byteArrayOf())
            }
            assertThrows(IllegalArgumentException::class.java) {
                KeyboardThemeArt.registerArchitectureImage(id, 2, 2, ByteArray(11))
            }
            val after = KeyboardThemeArt.render(64, 64, 64, null, emptyList(), density,
                look = look(id), keepScene = false)
            assertTrue("Rejected data must leave $id intact", before.contentEquals(after))
        }
    }

    @Test
    fun newMaterialsPreserveGboardGlyphsCoversAndNavigation() {
        for (id in ids) {
            val keys = plates("letters")
            val label = FloatArray(4 * 4) { 1f }
            val cover = KeyboardThemeArt.Cover(9, 731, 161, 871, label, 80, 790, 4)
            val px = KeyboardThemeArt.render(width, height, pictureHeight, keys, listOf(cover), density,
                look = look(id))
            assertEquals("$id cover must hide Gboard's own pill", 255, px[800 * width + 30] ushr 24)
            assertEquals("$id cover label must remain white", -1, px[791 * width + 81])
            assertEquals("$id letter face must remain additive", 0, px[354 * width + 58] ushr 24)
            assertTrue("$id must not paint the navigation area", px.asSequence().drop(pictureHeight * width).all { it == 0 })

            val symbols = KeyboardThemeArt.render(width, height, pictureHeight, plates("symbols"), emptyList(), density,
                look = look(id), opaqueGaps = true)
            assertEquals("$id hides Gboard's column divider only in gaps", 255, symbols[400 * width + 112] ushr 24)
            assertEquals("$id preserves the symbol inside its key", 0, symbols[400 * width + 58] ushr 24)
        }
    }

    private fun assertDraft(id: String, page: String, expected: String) {
        val keys = plates(page)
        assertEquals(if (page == "letters") 44 else 35, keys.size)
        val px = KeyboardThemeArt.render(width, height, pictureHeight, keys, emptyList(), density,
            look = look(id), opaqueGaps = page == "symbols")
        val bytes = ByteArray(px.size * 4)
        px.forEachIndexed { i, p ->
            for (channel in 0..3) bytes[i * 4 + channel] = (p ushr (channel * 8)).toByte()
        }
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }
        assertEquals("$id $page differs from the approved draft", expected, sha)
    }

    private fun look(id: String): KeyboardThemeArt.Look = KeyboardThemeArt.lookNamed(id).also {
        assertEquals("The saved id must resolve to its own material", id, it.id)
    }

    private fun plates(page: String): List<KeyboardThemeArt.Key> {
        val stream = checkNotNull(javaClass.getResourceAsStream("/keyboard-depth/keys_$page.txt"))
        val bounds = stream.bufferedReader().useLines { lines ->
            lines.filter { it.isNotBlank() }.map { line ->
                val parts = line.split(' ')
                val n = parts.size
                KeyBounds(parts[n - 4].toInt(), parts[n - 3].toInt(), parts[n - 2].toInt(), parts[n - 1].toInt(),
                    parts.take(n - 4).joinToString(" "))
            }.toList()
        }
        val layout = checkNotNull(KeyboardPlates.from(bounds, density, 1366f))
        return layout.plates.mapIndexed { i, p ->
            KeyboardThemeArt.Key(p.left, p.top, p.right, p.bottom, KeyboardThemeArt.isAccent(layout.labels[i]))
        }
    }

    private fun smallScene(id: String) = KeyboardThemeArt.render(64, 64, 64, null, emptyList(), density, look = look(id))

    private fun registerAsset(id: String) {
        val asset = listOf(File("src/main/assets/keyboard/$id.png"), File("app/src/main/assets/keyboard/$id.png"))
            .firstOrNull { it.isFile } ?: error("Missing packaged keyboard artwork for $id")
        val image = checkNotNull(ImageIO.read(asset)) { "Cannot decode $asset" }
        assertEquals("Approved artwork width", 1080, image.width)
        assertEquals("Approved artwork height", 918, image.height)
        val rgb = ByteArray(image.width * image.height * 3)
        for (y in 0 until image.height) for (x in 0 until image.width) {
            val color = image.getRGB(x, y)
            val i = (y * image.width + x) * 3
            rgb[i] = (color ushr 16).toByte()
            rgb[i + 1] = (color ushr 8).toByte()
            rgb[i + 2] = color.toByte()
        }
        KeyboardThemeArt.registerArchitectureImage(id, image.width, image.height, rgb)
    }
}

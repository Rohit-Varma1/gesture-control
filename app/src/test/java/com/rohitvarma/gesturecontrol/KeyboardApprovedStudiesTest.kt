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
 * The five originals now use integrated lighting (explicitly requested 2026-11-07).
 * Review fixtures cover letters/symbols at default, bright and Rohit's current Studio settings.
 * The separately accepted Studio fixture remains unchanged. Older draft hashes remain archived.
 */
class KeyboardApprovedStudiesTest {
    private val width = 1080
    private val height = 1044
    private val pictureHeight = 918
    private val density = 2.625f
    private val ids = listOf("nocturne", "ceramic", "dunes", "orchid", "clouds")

    @Before
    fun loadPackagedArtwork() {
        ids.forEach(::registerAsset)
    }

    @Test
    fun integratedMaterialsRetainReviewedPagesAtAllThreeComparisonSettings() {
        val frozen = org.json.JSONObject(checkNotNull(javaClass.getResourceAsStream("/keyboard-integrated-reviewed-sha.json"))
            .bufferedReader().use { it.readText() })
        val settings = listOf("default" to KeyboardThemeArt.Tone.AS_MADE,
            "bright" to KeyboardThemeArt.Tone(1.6f, 2f, 0.9f, 0.65f),
            "current" to KeyboardThemeArt.Tone(1.9f, 1.35f, 1f, 1f))
        for (id in ids) for (page in listOf("letters", "symbols")) for ((name, tone) in settings) {
            assertDraft(id, page, frozen.getString("$id-$page-$name"), tone)
        }
    }

    @Test
    fun midnightPorcelainNowUsesTheExactAcceptedStudioMaterial() {
        val frozen = org.json.JSONObject(checkNotNull(javaClass.getResourceAsStream("/keyboard-porcelain-studio-accepted-sha.json"))
            .bufferedReader().use { it.readText() })
        for (page in listOf("letters", "symbols")) {
            assertDraft("ceramic", page, frozen.getString("$page-personal"), KeyboardThemeArt.Tone(1.6f, 2f, 0.9f, 0.65f))
            assertDraft("ceramic", page, frozen.getString("$page-default"))
        }
    }

    @Test
    fun glowStillChangesTheFacesWithoutFillingTheGapsWithHalos() {
        val keys = plates("letters")
        val top = keys.minOf { it.top }
        val row = keys.filter { it.top == top }.sortedBy { it.left }
        val gapX = ((row[0].right + row[1].left) / 2f).toInt()
        val gapY = ((row[0].top + row[0].bottom) / 2f).toInt()
        for (id in ids) {
            val dark = KeyboardThemeArt.render(width, height, pictureHeight, keys, emptyList(), density,
                look = look(id), tone = KeyboardThemeArt.Tone(1.9f, 1.35f, 0f))
            val lit = KeyboardThemeArt.render(width, height, pictureHeight, keys, emptyList(), density,
                look = look(id), tone = KeyboardThemeArt.Tone(1.9f, 1.35f, 2f))
            assertFalse("$id Glow no longer changes its material", dark.contentEquals(lit))
            assertEquals("$id Glow painted a halo in the contact gap", dark[gapY*width+gapX], lit[gapY*width+gapX])
        }
    }

    /** Frozen from build 390's material renderer after Rohit's physical acceptance, 2026-11-07. */
    @Test
    fun acceptedStudioRetainsItsOwnPixelsAtPersonalAndDefaultSettings() {
        val frozen = org.json.JSONObject(checkNotNull(javaClass.getResourceAsStream("/keyboard-porcelain-studio-accepted-sha.json"))
            .bufferedReader().use { it.readText() })
        for (page in listOf("letters", "symbols")) {
            assertDraft("porcelain_studio", page, frozen.getString("$page-personal"),
                KeyboardThemeArt.Tone(1.6f, 2f, 0.9f, 0.65f))
            assertDraft("porcelain_studio", page, frozen.getString("$page-default"))
        }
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
        for (id in ids + "porcelain_studio") {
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

    private fun assertDraft(id: String, page: String, expected: String, tone: KeyboardThemeArt.Tone = KeyboardThemeArt.Tone.AS_MADE) {
        val keys = plates(page)
        assertEquals(if (page == "letters") 44 else 35, keys.size)
        val px = KeyboardThemeArt.render(width, height, pictureHeight, keys, emptyList(), density,
            look = look(id), opaqueGaps = page == "symbols", tone = tone)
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

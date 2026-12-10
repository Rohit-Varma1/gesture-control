package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TaskSwitcherSnapshotBlurTest {
    @Test
    fun isolatedStatusBarKeepsTransparentWallpaperAreaAndEveryIconPixel() {
        val width = 6
        val height = 10
        val pixels = IntArray(width * height)
        // White time, antialiased notification, colored battery and a dark icon on a light app.
        pixels[width + 1] = 0xffffffff.toInt()
        pixels[width + 2] = 0x80ffffff.toInt()
        pixels[width + 4] = 0xff34c759.toInt()
        pixels[width * 9 + 3] = 0xff121212.toInt()
        val expected = pixels.copyOf()

        prepareTaskSwitcherStatusBarPixels(pixels, width, height, 0.36f)

        assertArrayEquals(expected, pixels)
        assertEquals(0, pixels[0])
        assertEquals(0xff121212.toInt(), pixels[width * 9 + 3])
    }

    @Test
    fun aLightAppsBarIsKeyedOutAndItsDarkIconsKeptInWhite() {
        // a light-themed app's case: a white bar with 60% black icons, and one dark speck.
        val width = 200
        val height = 60
        val bar = 0xffffffff.toInt()
        val icon = 0xff666666.toInt()
        val pixels = IntArray(width * height) { bar }
        for (y in 20 until 40) for (x in 30 until 50) pixels[y * width + x] = icon
        pixels[30 * width + 150] = icon

        assertTrue(keyTaskSwitcherStatusBarIcons(pixels, width, height))

        assertEquals(0x00ffffff, pixels[5 * width + 100]) // The app's bar is gone.
        assertEquals(0xffffffff.toInt(), pixels[30 * width + 40]) // The icon is white.
        assertEquals(0x00ffffff, pixels[30 * width + 150]) // The speck is dropped.
    }

    @Test
    fun aDarkGradientBarKeepsItsWhiteIconsWhole() {
        val width = 200
        val height = 60
        val pixels = IntArray(width * height) { index ->
            val red = 40 + 160 * (index % width) / width
            (0xff shl 24) or (red shl 16) or (0x18 shl 8) or 0x20
        }
        for (y in 20 until 40) for (x in 150 until 170) pixels[y * width + x] = 0xffffffff.toInt()

        assertTrue(keyTaskSwitcherStatusBarIcons(pixels, width, height))

        assertEquals(0x00ffffff, pixels[5 * width + 160])
        assertEquals(0xffffffff.toInt(), pixels[30 * width + 160])
    }

    @Test
    fun aPhotoUnderTheStatusBarIsLeftAlone() {
        val width = 200
        val height = 60
        val random = java.util.Random(7)
        val pixels = IntArray(width * height) { 0xff000000.toInt() or random.nextInt(0xffffff) }
        val expected = pixels.copyOf()

        assertTrue(!keyTaskSwitcherStatusBarIcons(pixels, width, height))
        assertArrayEquals(expected, pixels)
    }

    @Test
    fun legacyOpaqueStatusBarStillFeathersAtTheBottom() {
        val width = 4
        val height = 10
        val pixels = IntArray(width * height) { 0xff396da2.toInt() }

        prepareTaskSwitcherStatusBarPixels(pixels, width, height, 0.36f)

        assertEquals(0xff396da2.toInt(), pixels[0])
        assertTrue(pixels[width * 7] ushr 24 in 1..254)
        assertEquals(0x00396da2, pixels.last())
    }

    @Test
    fun defaultStrengthPreservesTheAcceptedBlurAndCustomValuesChangeTheRadius() {
        val current = taskSwitcherBlurSize(1080, 2410, 2.625f)
        assertEquals(38, current.radius) // The existing 72 dp at this capture scale.
        val lighter = taskSwitcherBlurSize(1080, 2410, 2.625f, strengthPercent = 50)
        val heavier = taskSwitcherBlurSize(1080, 2410, 2.625f, strengthPercent = 80)
        assertTrue(lighter.radius < current.radius)
        assertTrue(heavier.radius > current.radius)
        assertEquals(0, taskSwitcherBlurSize(1080, 2410, 2.625f, -10).radius)
        assertEquals(
            taskSwitcherBlurSize(1080, 2410, 2.625f, 100),
            taskSwitcherBlurSize(1080, 2410, 2.625f, 200),
        )
    }

    @Test
    fun zeroStrengthPreservesSharpPixelsWhileStillCoveringTheUnderlyingWindow() {
        val pixels = intArrayOf(0xffff0000.toInt(), 0xff0000ff.toInt(), 0x80ffffff.toInt())
        blurOpaqueSnapshotPixels(pixels, 3, 1, 0)
        assertArrayEquals(
            intArrayOf(0xffff0000.toInt(), 0xff0000ff.toInt(), 0xff808080.toInt()),
            pixels,
        )
    }

    @Test
    fun portraitAndLandscapeKeepTheSameBlurStrengthWithBoundedMemory() {
        val portrait = taskSwitcherBlurSize(1080, 2410, 2.625f)
        val landscape = taskSwitcherBlurSize(2410, 1080, 2.625f)
        assertEquals(480, portrait.height)
        assertTrue(portrait.width * portrait.height <= 480 * 480)
        assertEquals(portrait.width, landscape.height)
        assertEquals(portrait.height, landscape.width)
        assertEquals(portrait.radius, landscape.radius)
        val tiny = taskSwitcherBlurSize(10, 20, 1f)
        assertEquals(10, tiny.width)
        assertEquals(20, tiny.height)
    }

    @Test
    fun uniformColorStaysUniformRightToTheEdges() {
        val pixels = IntArray(31 * 47) { 0xff396da2.toInt() }
        val expected = pixels.copyOf()
        blurOpaqueSnapshotPixels(pixels, 31, 47, 40)
        assertArrayEquals(expected, pixels)
    }

    @Test
    fun transparentPixelsCannotRevealTheSharpScreenUnderneath() {
        for ((input, expected) in listOf(0x00ffffff to 0xff000000.toInt(),
            0x80ffffff.toInt() to 0xff808080.toInt())) {
            val pixels = IntArray(17 * 29) { input }
            blurOpaqueSnapshotPixels(pixels, 17, 29, 12)
            assertTrue(pixels.all { it == expected })
        }
    }

    @Test
    fun evenASinglePixelImageIsSafeWithALargeBlurRadius() {
        val pixels = intArrayOf(0xffff0000.toInt())
        blurOpaqueSnapshotPixels(pixels, 1, 1, 480)
        assertEquals(0xffff0000.toInt(), pixels.single())
    }

    @Test
    fun blurMixesColorsWhileRetainingBroadBackgroundColors() {
        val width = 200
        val pixels = IntArray(width * 12) {
            if (it % width < 100) 0xffff0000.toInt() else 0xff0000ff.toInt()
        }
        blurOpaqueSnapshotPixels(pixels, width, 12, 10)
        assertEquals(0xffff0000.toInt(), pixels[0])
        assertEquals(0xff0000ff.toInt(), pixels[199])
        val middle = pixels[100]
        assertTrue(((middle ushr 16) and 255) in 110..140)
        assertTrue((middle and 255) in 110..140)
        assertTrue(pixels.all { it ushr 24 == 255 })
    }

    @Test
    fun homeScreenIconAndLabelDetailIsSubstantiallyRemovedFromActualOutputPixels() {
        val size = taskSwitcherBlurSize(1080, 2410, 2.625f)
        val pixels = IntArray(size.width * size.height) { index ->
            val x = index % size.width
            val y = index / size.width
            val icon = x % 42 in 8..29 && y % 64 in 6..27
            val label = x % 42 in 4..33 && y % 64 in 33..37 && x % 4 < 2
            if (icon || label) 0xffeeeeee.toInt() else 0xff202020.toInt()
        }
        val before = edgeDetail(pixels, size.width, size.height)
        blurOpaqueSnapshotPixels(pixels, size.width, size.height, size.radius)
        val after = edgeDetail(pixels, size.width, size.height)
        assertTrue("Expected >90% less sharp detail; before=$before after=$after", after < before * 0.1)
        assertTrue(pixels.all { it ushr 24 == 255 })
    }

    private fun edgeDetail(pixels: IntArray, width: Int, height: Int): Long {
        var detail = 0L
        for (y in 0 until height - 1) {
            for (x in 0 until width - 1) {
                val index = y * width + x
                val value = pixels[index] and 255
                detail += abs(value - (pixels[index + 1] and 255))
                detail += abs(value - (pixels[index + width] and 255))
            }
        }
        return detail
    }
}

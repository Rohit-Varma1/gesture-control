package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import kotlin.random.Random

class KeyboardPageStoreTest {
    private fun page(w: Int, h: Int, seed: Int): IntArray {
        val r = Random(seed)
        return IntArray(w * h) { i -> if (i % 7 == 0) r.nextInt() else (i * 31) and 0x00FFFFFF }
    }

    @Test
    fun aPageComesBackExactlyAsDrawn() {
        val px = page(120, 80, 1)
        val bytes = KeyboardPagePacking.encode("key#1", 120, 80, px)
        assertArrayEquals(px, KeyboardPagePacking.decode(bytes, "key#1", 120, 80))
    }

    @Test
    fun aPageForAnotherKeyOrSizeIsNotTaken() {
        val bytes = KeyboardPagePacking.encode("key#1", 120, 80, page(120, 80, 2))
        assertNull(KeyboardPagePacking.decode(bytes, "key#2", 120, 80))
        assertNull(KeyboardPagePacking.decode(bytes, "key#1", 121, 80))
        assertNull(KeyboardPagePacking.decode(bytes.copyOf(bytes.size / 2), "key#1", 120, 80))
    }

    @Test
    fun theStoreKeepsPagesUntilAnotherInstallAndDropsTheOldest() {
        val root = Files.createTempDirectory("pages").toFile()
        val store = KeyboardPageStore(root, stamp = 100L, maxFiles = 3)
        val px = page(40, 30, 3)
        for (i in 0 until 5) {
            store.save("k$i", 40, 30, px)
            Thread.sleep(20)   // distinct modification times
        }
        assertEquals(3, store.size().first)
        assertFalse(store.has("k0"))
        assertTrue(store.has("k4"))
        assertArrayEquals(px, store.load("k4", 40, 30))
        assertNull(store.load("k4", 41, 30))
        // the same install finds them again
        assertTrue(KeyboardPageStore(root, stamp = 100L, maxFiles = 3).has("k4"))
        // another install starts empty
        val next = KeyboardPageStore(root, stamp = 200L, maxFiles = 3)
        assertFalse(next.has("k4"))
        assertEquals(1, root.resolve("pages").listFiles()!!.size)
    }

    @Test
    fun aTouchedPageOutlastsNewerOnes() {
        val root = Files.createTempDirectory("pages").toFile()
        val store = KeyboardPageStore(root, stamp = 100L, maxFiles = 3)
        val px = page(40, 30, 4)
        store.save("mine", 40, 30, px); Thread.sleep(20)
        store.save("other1", 40, 30, px); Thread.sleep(20)
        store.save("other2", 40, 30, px); Thread.sleep(20)
        store.touch("mine"); Thread.sleep(20)
        store.save("mine2", 40, 30, px)
        assertTrue(store.has("mine"))
        assertFalse(store.has("other1"))
    }
}

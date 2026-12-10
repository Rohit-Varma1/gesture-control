package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardEdgeSwipeDetectorTest {
    private val device = RawTouchDevice("/dev/input/event2", "touchscreen", 100, 12100, 200, 27200)

    private inner class Input(var rotation: Int = 0) {
        var time = 1_000_000_000L
        var nowElapsedMillis = 55_000_000L
        var config: KeyboardEdgeSwipeConfig? = configuration(rotation)
        val swipes = mutableListOf<KeyboardEdgeSwipe>()
        val finishedSwipes = mutableListOf<KeyboardEdgeSwipe>()
        val detector = KeyboardEdgeSwipeDetector(
            listOf(device), { config }, { rotation }, { nowElapsedMillis },
            onSwipeFinished = finishedSwipes::add, onSwipe = swipes::add,
        )

        fun event(code: String, value: Int = 0) = detector.accept(
            RawInputEvent(device.path, if (code.startsWith("SYN")) "EV_SYN" else "EV_ABS", code, value.toLong()),
            time,
        )

        fun point(x: Float, y: Float = 700f, omitY: Boolean = false) {
            val sx = x / 400f
            val sy = y / 900f
            val (nx, ny) = when (rotation) {
                1 -> 1f - sy to sx
                2 -> 1f - sx to 1f - sy
                3 -> sy to 1f - sx
                else -> sx to sy
            }
            event("ABS_MT_POSITION_X", device.minX + (nx * (device.maxX - device.minX)).toInt())
            if (!omitY) event("ABS_MT_POSITION_Y", device.minY + (ny * (device.maxY - device.minY)).toInt())
            event("SYN_REPORT")
        }

        fun down(x: Float = 5f, y: Float = 700f, slot: Int = 0, omitY: Boolean = false) {
            time += 10_000_000L
            nowElapsedMillis += 10L
            event("ABS_MT_SLOT", slot)
            event("ABS_MT_TRACKING_ID", 100 + slot)
            point(x, y, omitY)
        }

        fun move(x: Float = 55f, y: Float = 700f, millis: Long = 80L, omitY: Boolean = false) {
            time += millis * 1_000_000L
            nowElapsedMillis += millis
            point(x, y, omitY)
        }

        fun up(slot: Int = 0) {
            event("ABS_MT_SLOT", slot)
            event("ABS_MT_TRACKING_ID", -1)
            event("SYN_REPORT")
        }
    }

    private fun configuration(rotation: Int = 0, id: Long = 1) = KeyboardEdgeSwipeConfig(
        id, KeyboardEdgeSwipeRegion(rotation, 400f, 900f, 580f, 870f),
    )

    @Test fun `both edges trigger while finger is down in all four rotations`() {
        for (rotation in 0..3) for (left in listOf(true, false)) {
            val input = Input(rotation)
            input.down(if (left) 5f else 395f)
            assertTrue(input.swipes.isEmpty())
            input.move(if (left) 55f else 345f)
            val swipe = input.swipes.single()
            assertEquals(left, swipe.fromLeft)
            assertEquals(1L, swipe.sessionId)
            assertEquals(80L, swipe.elapsedMillis)
            assertEquals(input.nowElapsedMillis, swipe.detectedAtElapsedMillis)
            input.move(if (left) 100f else 300f)
            input.up()
            input.up()
            assertEquals(1, input.swipes.size)
        }
    }

    @Test fun `rapid edge taps and small jitter do not dismiss`() {
        val input = Input()
        repeat(100) { index ->
            val x = if (index % 2 == 0) 5f else 395f
            input.down(x)
            input.move(x + if (x < 200) 6f else -6f, millis = 35)
            input.up()
        }
        assertTrue(input.swipes.isEmpty())
    }

    @Test fun `recognized contact expires on release and cannot cancel a later tap`() {
        val input = Input()
        input.down()
        input.move()
        val swipe = input.swipes.single()
        assertTrue(input.finishedSwipes.isEmpty())
        input.up()
        input.up()
        assertEquals(listOf(swipe), input.finishedSwipes)
        input.down()
        input.up()
        assertEquals(listOf(swipe), input.finishedSwipes)
        input.down()
        input.move()
        assertEquals(2, input.swipes.size)
        assertTrue(input.swipes[1].detectedAtElapsedMillis > swipe.detectedAtElapsedMillis)
        input.up()
        assertEquals(input.swipes, input.finishedSwipes)
    }

    @Test fun `multitouch and dropped input invalidate cancellation before final release`() {
        for (drop in listOf(true, false)) {
            val input = Input()
            input.down()
            input.move()
            if (drop) input.event("SYN_DROPPED") else input.down(395f, slot = 1)
            assertEquals(input.swipes, input.finishedSwipes)
            input.up()
            input.up(1)
            assertEquals(1, input.finishedSwipes.size)
        }
    }

    @Test fun `finger reclassified as a palm or stylus cannot remain eligible for cancellation`() {
        for (tool in listOf(1, 2)) {
            val input = Input()
            input.down()
            input.move()
            input.event("ABS_MT_TOOL_TYPE", tool)
            assertEquals(input.swipes, input.finishedSwipes)
            input.up()
            assertEquals(1, input.finishedSwipes.size)
        }
    }

    @Test fun `glide typing starting inside the keyboard stays ignored after visiting an edge`() {
        for (x in listOf(18f, 35f, 100f, 365f, 382f)) {
            val input = Input()
            input.down(x)
            input.move(5f)
            input.move(120f)
            input.up()
            assertTrue(input.swipes.isEmpty())
        }
    }

    @Test fun `touches above the keyboard and in the navigation strip stay ignored`() {
        for (y in listOf(10f, 570f, 879f, 899f)) {
            val input = Input()
            input.down(y = y)
            input.move(y = 700f)
            assertTrue(input.swipes.isEmpty())
        }
    }

    @Test fun `vertical diagonal and reversing movements cannot later turn into a dismiss`() {
        for ((x, y) in listOf(5f to 735f, 60f to 740f)) {
            val input = Input()
            input.down()
            input.move(x, y)
            input.move(100f)
            assertTrue(input.swipes.isEmpty())
        }
        val input = Input()
        input.down()
        input.move(35f)
        input.move(15f)
        input.move(100f)
        assertTrue(input.swipes.isEmpty())
    }

    @Test fun `moderately diagonal thumb swipes still dismiss but steep ones do not`() {
        // Captured Pixel miss: 41 dp inward with 25 dp downward drift, then continuing.
        val arc = Input()
        arc.down(395f, 685f)
        arc.move(354f, 710f, millis = 60L)
        arc.move(349f, 712f, millis = 20L)
        assertEquals(1, arc.swipes.size)
        for ((x, y) in listOf(351f to 719f, 340f to 735f)) {
            val steep = Input()
            steep.down(395f, 685f)
            steep.move(x, y)
            steep.move(300f, y)
            assertTrue(steep.swipes.isEmpty())
        }
    }

    @Test fun `a thumb that curls down before moving inward still dismisses`() {
        // Captured Pixel miss: 13 dp downward curl while only 2.7 dp inward, then inward.
        val input = Input()
        input.down(395f, 700f)
        input.move(392f, 713f, millis = 40L)
        input.move(380f, 713f, millis = 17L)
        input.move(348f, 716f, millis = 30L)
        assertEquals(1, input.swipes.size)
    }

    @Test fun `short swipes holds and invalid timestamps do not dismiss`() {
        for ((x, millis) in listOf(35f to 100L, 55f to 650L, 55f to -10L)) {
            val input = Input()
            input.down()
            input.move(x, millis = millis)
            input.up()
            assertTrue(input.swipes.isEmpty())
        }
        val input = Input()
        input.down()
        input.move(55f, millis = 10)
        input.up()
        assertTrue(input.swipes.isEmpty())
    }

    @Test fun `two thumb typing and multi finger gestures block until all fingers lift`() {
        val input = Input()
        input.down()
        input.down(395f, slot = 1)
        input.up(1)
        input.event("ABS_MT_SLOT", 0)
        input.move()
        assertTrue(input.swipes.isEmpty())
        input.up()
        input.down()
        input.move()
        assertEquals(1, input.swipes.size)
    }

    @Test fun `keyboard appearing during a contact cannot claim that contact`() {
        val input = Input()
        input.config = null
        input.down()
        input.config = configuration()
        input.move()
        assertTrue(input.swipes.isEmpty())
        input.up()
        input.down()
        input.move()
        assertEquals(1, input.swipes.size)
    }

    @Test fun `keyboard dismissal reopen and geometry changes invalidate old swipes`() {
        for (next in listOf(null, configuration().copy(
            region = configuration().region.copy(topDp = 600f),
        ))) {
            val input = Input()
            input.down()
            input.config = next
            input.move()
            assertTrue(input.swipes.isEmpty())
        }
        val reopened = Input()
        reopened.down()
        reopened.config = null
        reopened.move(20f, millis = 10L)
        reopened.config = configuration(id = 2)
        reopened.move()
        assertTrue(reopened.swipes.isEmpty())
    }

    @Test fun `re-arming the same keyboard region mid-swipe keeps the contact with the new session`() {
        // Captured on Pixel: the service re-armed three times within 400 ms of the keyboard
        // reopening, which previously discarded a swipe already in progress.
        val input = Input()
        input.down(395f)
        input.config = configuration(id = 2)
        input.move(370f, millis = 30L)
        input.config = configuration(id = 3)
        input.move(345f, millis = 50L)
        assertEquals(3L, input.swipes.single().sessionId)
    }

    @Test fun `rotation changes reject current swipe until a fresh contact`() {
        val input = Input()
        input.down()
        input.rotation = 1
        input.move()
        assertTrue(input.swipes.isEmpty())
        input.up()
        input.config = configuration(rotation = 1, id = 2)
        input.down()
        input.move()
        assertEquals(1, input.swipes.size)
    }

    @Test fun `dropped events and palm tools cannot dismiss`() {
        for ((code, value) in listOf("SYN_DROPPED" to 0, "ABS_MT_TOOL_TYPE" to 2)) {
            val input = Input()
            input.down()
            input.event(code, value)
            input.move()
            input.up()
            assertTrue(input.swipes.isEmpty())
            input.event("ABS_MT_TOOL_TYPE", 0)
            input.down()
            input.move()
            assertEquals(1, input.swipes.size)
        }
    }

    @Test fun `unchanged slot axes omitted on the next contact still give the correct origin`() {
        val input = Input()
        input.down()
        input.up()
        input.down(omitY = true)
        input.move(omitY = true)
        assertEquals(1, input.swipes.size)
    }

    @Test fun `unusable geometry and absent initial axes cannot arm`() {
        val input = Input()
        input.down(omitY = true)
        input.move(omitY = true)
        assertTrue(input.swipes.isEmpty())
        for (region in listOf(
            configuration().region.copy(widthDp = Float.NaN),
            configuration().region.copy(heightDp = 0f),
            configuration().region.copy(topDp = 880f),
            configuration().region.copy(bottomDp = 999f),
            configuration().region.copy(rotation = 4),
        )) assertFalse(region.usable)
    }

    @Test fun `Pixel wall clock input timestamps never enter cross process freshness checks`() {
        val input = Input()
        // The Pixel's evdev stream used Unix time, about 1789088055994 ms ahead of nanoTime.
        input.time = 1_789_128_000_000_000_000L
        input.down()
        input.move()
        val swipe = input.swipes.single()
        assertEquals(80L, swipe.elapsedMillis)
        assertEquals(input.nowElapsedMillis, swipe.detectedAtElapsedMillis)
        assertTrue(swipe.isFreshFor(1L, input.nowElapsedMillis + 8L))
    }

    @Test fun `monotonic kernel timestamps also use the independent delivery clock`() {
        val input = Input()
        input.time = 39_000_000_000_000L
        input.down()
        input.move()
        assertTrue(input.swipes.single().isFreshFor(1L, input.nowElapsedMillis + 12L))
    }

    @Test fun `delayed future and previous keyboard session callbacks remain rejected`() {
        val input = Input()
        input.down()
        input.move()
        val swipe = input.swipes.single()
        assertFalse(swipe.isFreshFor(1L, input.nowElapsedMillis + 251L))
        assertFalse(swipe.isFreshFor(1L, input.nowElapsedMillis - 1L))
        assertFalse(swipe.isFreshFor(2L, input.nowElapsedMillis + 8L))
        assertTrue(swipe.isFreshFor(1L, input.nowElapsedMillis + 250L))
    }

    @Test fun `four captured Pixel edge swipes recognize before release despite initial palm labels`() {
        val pixel = RawTouchDevice("/dev/input/event2", "synaptics_tcm_touch", 0, 12799, 0, 28559)
        val config = KeyboardEdgeSwipeConfig(
            42L, KeyboardEdgeSwipeRegion(0, 411.42856f, 918.0952f, 528.381f, 877.9048f),
        )
        val swipes = mutableListOf<KeyboardEdgeSwipe>()
        var nowElapsed = 55_000_000L
        var completedContacts = 0
        val detector = KeyboardEdgeSwipeDetector(
            listOf(pixel), { config }, { 0 }, { nowElapsed }, onSwipe = swipes::add,
        )
        val lines = checkNotNull(javaClass.getResourceAsStream("/pixel-keyboard-edge-swipes.txt"))
            .bufferedReader().use { it.readLines() }
        for (line in lines.filterNot { it.startsWith('#') || it.isBlank() }) {
            val parts = line.split(' ')
            val nanos = parts[0].toLong()
            nowElapsed = 55_000_000L + nanos / 1_000_000L
            if (parts[2] == "ABS_MT_TRACKING_ID" && parts[3] == "ffffffff") {
                completedContacts++
                assertEquals("Must recognize contact $completedContacts before UP", completedContacts, swipes.size)
            }
            detector.accept(
                RawInputEvent(pixel.path, parts[1], parts[2], parts[3].toLong(16)),
                1_789_128_000_000_000_000L + nanos,
            )
        }
        assertEquals(4, completedContacts)
        assertEquals(listOf(false, false, true, true), swipes.map { it.fromLeft })
        assertEquals(listOf(145L, 112L, 95L, 137L), swipes.map { it.elapsedMillis })
    }

    @Test fun `literal edge palm must become a finger before dismissal`() {
        val input = Input()
        input.event("ABS_MT_TRACKING_ID", 100)
        input.event("ABS_MT_TOOL_TYPE", 2)
        input.point(0f)
        input.move(55f)
        assertTrue(input.swipes.isEmpty())
        input.event("ABS_MT_TOOL_TYPE", 0)
        input.move(60f, millis = 10)
        assertEquals(1, input.swipes.size)
    }

    @Test fun `palm to finger reset back to the edge does not reject the swipe`() {
        // Captured Pixel misses: palm reported 12.9 and 17.4 dp inward, then the first finger
        // sample snapped back to the exact start at the edge before moving inward normally.
        for (palmInward in listOf(12.9f, 17.4f)) {
            val input = Input()
            input.event("ABS_MT_TRACKING_ID", 100)
            input.event("ABS_MT_TOOL_TYPE", 2)
            input.point(399f, 714f)
            input.move(399f - palmInward, 714f, millis = 60L)
            input.event("ABS_MT_TOOL_TYPE", 0)
            input.move(399f, 714f, millis = 4L)
            assertTrue(input.swipes.isEmpty())
            input.move(350f, 714f, millis = 30L)
            assertEquals("palmInward=$palmInward", 1, input.swipes.size)
        }
        // A real finger that retreats toward the edge is still rejected.
        val retreat = Input()
        retreat.down(395f)
        retreat.move(370f, millis = 30L)
        retreat.move(390f, millis = 20L)
        retreat.move(340f, millis = 30L)
        assertTrue(retreat.swipes.isEmpty())
    }

    @Test fun `Pixel palm labels two to four dp inside either edge can become valid swipes`() {
        // Failed physical attempts began 2.0-4.0 dp from the right edge, especially near A-L.
        for (x in listOf(2.1f, 3.1f, 4f, 395.9f, 396.8f, 397.9f)) {
            for (y in listOf(647f, 704f, 712f, 763f)) {
                val input = Input()
                input.event("ABS_MT_TRACKING_ID", 100)
                input.event("ABS_MT_TOOL_TYPE", 2)
                input.point(x, y)
                input.move(if (x < 200f) x + 20f else x - 20f, y)
                assertTrue(input.swipes.isEmpty())
                input.event("ABS_MT_TOOL_TYPE", 0)
                input.move(if (x < 200f) x + 50f else x - 50f, y)
                assertEquals("origin=$x row=$y", 1, input.swipes.size)
            }
        }
    }

    @Test fun `palms starting beyond the edge zone or remaining palms never dismiss`() {
        for (x in listOf(0f, 5f, 35f, 365f, 395f, 400f)) {
            val input = Input()
            input.event("ABS_MT_TRACKING_ID", 100)
            input.event("ABS_MT_TOOL_TYPE", 2)
            input.point(x)
            input.move(if (x < 200) 100f else 300f)
            assertTrue(input.swipes.isEmpty())
            if (x in 12.1f..387.9f) {
                input.event("ABS_MT_TOOL_TYPE", 0)
                input.move(if (x < 200) 120f else 280f)
                assertTrue(input.swipes.isEmpty())
            }
            input.up()
            assertTrue(input.swipes.isEmpty())
        }
    }

    @Test fun `edge palm taps and stylus strokes never dismiss`() {
        for (tool in listOf(1, 2)) {
            val input = Input()
            input.event("ABS_MT_TRACKING_ID", 100)
            input.event("ABS_MT_TOOL_TYPE", tool)
            input.point(0f)
            if (tool == 2) input.event("ABS_MT_TOOL_TYPE", 0)
            input.move(if (tool == 2) 10f else 100f)
            input.up()
            assertTrue(input.swipes.isEmpty())
        }
    }
}

package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LandscapeHomeSwipeDetectorTest {
    // Same raw touchscreen ranges reported by the connected Pixel.
    private val device = RawTouchDevice("/dev/input/event2", "synaptics_tcm_touch", 0, 12799, 0, 28559)

    private inner class Input(var rotation: Int = 1, var band: Float = LANDSCAPE_HOME_MIN_START_BAND) {
        var starts = 0
        var homes = 0
        var time = 1_000_000_000L
        val traces = mutableListOf<LandscapeHomeSwipeTrace>()
        val detector = LandscapeHomeSwipeDetector(
            listOf(device), { rotation }, { band },
            onStart = { _, _ -> starts++ }, onSwipeUp = { _, _ -> homes++ },
            onDiagnostic = traces::add,
        )

        fun event(code: String, value: Int = 0) = detector.accept(
            RawInputEvent(device.path, if (code.startsWith("SYN")) "EV_SYN" else "EV_ABS", code, value.toLong()),
            time,
        )

        fun point(x: Float, y: Float) {
            val rawX = if (rotation == 3) y else 1f - y
            val rawY = if (rotation == 3) 1f - x else x
            event("ABS_MT_POSITION_X", (rawX * device.maxX).toInt())
            event("ABS_MT_POSITION_Y", (rawY * device.maxY).toInt())
            event("SYN_REPORT")
        }

        fun down(x: Float = 0.53f, y: Float = 1f, slot: Int = 0) {
            event("ABS_MT_SLOT", slot)
            event("ABS_MT_TRACKING_ID", 42 + slot)
            point(x, y)
        }

        fun up(slot: Int = 0) {
            event("ABS_MT_SLOT", slot)
            event("ABS_MT_TRACKING_ID", -1)
            event("SYN_REPORT")
        }

        fun move(x: Float = 0.53f, y: Float = 0.59f, millis: Long = 180L) {
            time += millis * 1_000_000L
            point(x, y)
        }
    }

    @Test fun `Pixel first swipe arms at the edge and sends Home only on release`() {
        val input = Input()
        input.down()
        assertEquals(1, input.starts)
        input.move()
        assertEquals(0, input.homes)
        input.up()
        input.up()
        assertEquals(1, input.homes)
    }

    @Test fun `recorded Pixel ROTATION_90 swipe starts at raw X zero`() {
        // Physical trace: Launcher saw DOWN (1370,1079), UP (1354,573) on a 2410x1080 display.
        // These raw endpoints are independent of the synthetic screen-coordinate helper above.
        val input = Input(rotation = 1)
        input.event("ABS_MT_TRACKING_ID", 42)
        input.event("ABS_MT_POSITION_X", 0)
        input.event("ABS_MT_POSITION_Y", 16246)
        input.event("SYN_REPORT")
        assertEquals(1, input.starts)
        input.time += 203_779_000L
        input.event("ABS_MT_POSITION_X", 6001)
        input.event("ABS_MT_POSITION_Y", 16048)
        input.event("SYN_REPORT")
        input.up()
        assertEquals(1, input.homes)
    }

    @Test fun `reverse landscape uses the opposite raw edge`() {
        val input = Input(rotation = 3)
        input.down()
        input.move()
        input.up()
        assertEquals(1, input.homes)
    }

    @Test fun `both portrait rotations leave gestures alone`() {
        for (rotation in listOf(0, 2)) {
            val input = Input(rotation)
            input.down()
            input.move()
            input.up()
            assertEquals(0, input.starts)
            assertEquals(0, input.homes)
        }
    }

    @Test fun `a swipe starting inside the video never arms even if it visits the bottom`() {
        val input = Input()
        input.down(y = 0.8f)
        input.move(y = 1f, millis = 30)
        input.move(millis = 100)
        input.up()
        assertEquals(0, input.starts)
        assertEquals(0, input.homes)
    }

    @Test fun `taps short reveals and long holds do not go Home`() {
        for ((endY, duration) in listOf(1f to 100L, 0.92f to 180L, 0.5f to 800L)) {
            val input = Input()
            input.down()
            input.move(y = endY, millis = duration)
            input.up()
            assertEquals(0, input.homes)
        }
    }

    @Test fun `corner swipes are left for system Assistant`() {
        for (x in listOf(0.03f, 0.97f)) {
            val input = Input()
            input.down(x = x)
            input.move(x = x)
            input.up()
            assertEquals(0, input.starts)
            assertEquals(0, input.homes)
        }
    }

    @Test fun `horizontal scrubbing cannot turn into Home`() {
        val input = Input()
        input.down()
        input.move(x = 0.7f, y = 0.98f, millis = 50)
        input.move()
        input.up()
        assertEquals(0, input.homes)
    }

    @Test fun `multi finger contact cancels Home until all fingers release`() {
        val input = Input()
        input.down()
        input.down(slot = 1)
        input.up(slot = 1)
        input.event("ABS_MT_SLOT", 0)
        input.move()
        input.up()
        assertEquals(0, input.homes)
        input.down()
        input.move()
        input.up()
        assertEquals(1, input.homes)
    }

    @Test fun `rotation during a swipe cancels it and next orientation works`() {
        val input = Input()
        input.down()
        input.rotation = 3
        input.move()
        input.up()
        assertEquals(0, input.homes)
        input.down()
        input.move()
        input.up()
        assertEquals(1, input.homes)
    }

    @Test fun `dropped input and palm classification cancel Home`() {
        for ((code, value) in listOf("SYN_DROPPED" to 0, "ABS_MT_TOOL_TYPE" to 2)) {
            val input = Input()
            input.down()
            input.event(code, value)
            input.move()
            input.up()
            assertEquals(0, input.homes)
        }
    }

    @Test fun `successful raw summary retains the same gesture id and endpoints exactly once`() {
        val input = Input()
        input.down()
        val id = input.time
        input.move()
        input.up()
        input.up()
        val trace = input.traces.single()
        assertEquals(id, trace.gestureId)
        assertEquals("recognized", trace.outcome)
        assertEquals(180_000_000L, trace.elapsedNanos)
        assertEquals(1f, trace.startY, 0.001f)
        assertEquals(0.59f, trace.endY, 0.001f)
        assertEquals(1, input.homes)
    }

    @Test fun `near edge miss is recorded without widening Home detection`() {
        val input = Input()
        input.down(y = 0.96f)
        input.move()
        input.up()
        assertEquals(0, input.starts)
        assertEquals(0, input.homes)
        assertEquals("start_above_edge", input.traces.single().outcome)
        input.down()
        input.move()
        input.up()
        assertEquals(listOf("start_above_edge", "recognized"), input.traces.map { it.outcome })
        assertEquals(1, input.homes)
    }

    @Test fun `ordinary video touches are not recorded even if they move to the bottom`() {
        val input = Input()
        input.down(y = 0.7f)
        input.move(y = 1f)
        input.up()
        assertTrue(input.traces.isEmpty())
    }

    @Test fun `duration and distance rejections explain the actual failed threshold`() {
        for ((endY, duration, outcome) in listOf(
            Triple(0.5f, 10L, "too_fast"),
            Triple(0.5f, 600L, "held_too_long"),
            Triple(0.95f, 180L, "too_short"),
            Triple(0.5f, -10L, "invalid_timestamp"),
        )) {
            val input = Input()
            input.down()
            input.move(y = endY, millis = duration)
            input.up()
            assertEquals(outcome, input.traces.single().outcome)
            assertEquals(0, input.homes)
        }
    }

    @Test fun `corner sideways and diagonal attempts retain distinct reasons`() {
        val corner = Input()
        corner.down(x = 0.03f)
        corner.move(x = 0.03f)
        corner.up()
        assertEquals("corner", corner.traces.single().outcome)
        val sideways = Input()
        sideways.down()
        sideways.move(x = 0.7f, y = 0.98f)
        sideways.up()
        assertEquals("sideways", sideways.traces.single().outcome)
        val diagonal = Input()
        diagonal.down()
        diagonal.move(x = 0.62f, y = 0.85f)
        diagonal.up()
        assertEquals("diagonal", diagonal.traces.single().outcome)
    }

    @Test fun `multi finger palm and dropped streams emit one cancellation each`() {
        for ((code, value, outcome) in listOf(
            Triple("ABS_MT_TOOL_TYPE", 2, "palm_or_tool"),
            Triple("SYN_DROPPED", 0, "input_dropped"),
        )) {
            val input = Input()
            input.down()
            input.event(code, value)
            input.move()
            input.up()
            assertEquals(outcome, input.traces.single().outcome)
        }
        val multi = Input()
        multi.down()
        multi.down(slot = 1)
        multi.up(slot = 1)
        multi.up()
        assertEquals("multiple_fingers", multi.traces.single().outcome)
    }

    @Test fun `palm already present in first input frame is recorded without arming Home`() {
        val input = Input()
        input.event("ABS_MT_TRACKING_ID", 42)
        input.event("ABS_MT_POSITION_X", 0)
        input.event("ABS_MT_POSITION_Y", 16246)
        input.event("ABS_MT_TOOL_TYPE", 2)
        input.event("SYN_REPORT")
        input.up()
        assertEquals("palm_or_tool", input.traces.single().outcome)
        assertEquals(0, input.starts)
        assertEquals(0, input.homes)
    }

    @Test fun `rotation cancellation is recorded and the next stroke still succeeds`() {
        val input = Input()
        input.down()
        input.rotation = 0
        input.move()
        input.up()
        assertEquals("rotation_changed", input.traces.single().outcome)
        input.rotation = 3
        input.down()
        input.move()
        input.up()
        assertEquals(listOf("rotation_changed", "recognized"), input.traces.map { it.outcome })
        assertEquals(1, input.homes)
    }

    // Android's own strip on the Pixel: 63 px of the 1080 px short side.
    private val pixelBand = landscapeHomeStartBand(63f, 1080)

    @Test fun `start strip is Android's own over the short side and stays within its limits`() {
        assertEquals(63f / 1080f, pixelBand, 0.0001f)
        assertEquals(LANDSCAPE_HOME_MIN_START_BAND, landscapeHomeStartBand(0f, 1080), 0f)
        assertEquals(LANDSCAPE_HOME_MIN_START_BAND, landscapeHomeStartBand(63f, 0), 0f)
        assertEquals(LANDSCAPE_HOME_MIN_START_BAND, landscapeHomeStartBand(Float.NaN, 1080), 0f)
        assertEquals(LANDSCAPE_HOME_MIN_START_BAND, landscapeHomeStartBand(10f, 1080), 0f)
        assertEquals(LANDSCAPE_HOME_MAX_START_BAND, landscapeHomeStartBand(400f, 1080), 0f)
    }

    @Test fun `A video app's flick from 34 px up goes Home once after its brief first touch`() {
        val input = Input(band = pixelBand)
        // 15:32:18.097: a 4 ms touch 59 px up, then the 74 ms flick from 0.9688 to 0.6543.
        input.down(x = 0.6109f, y = 0.9453f)
        input.time += 4_000_000L
        input.up()
        assertEquals(0, input.homes)
        input.time += 55_000_000L
        input.down(x = 0.6108f, y = 0.9688f)
        input.move(x = 0.6396f, y = 0.6543f, millis = 74L)
        input.up()
        assertEquals(1, input.homes)
        assertEquals(listOf("too_fast", "recognized"), input.traces.map { it.outcome })
    }

    @Test fun `the same flick is left alone with the old narrow strip`() {
        val input = Input()
        input.down(x = 0.6108f, y = 0.9688f)
        input.move(x = 0.6396f, y = 0.6543f, millis = 74L)
        input.up()
        assertEquals(0, input.homes)
    }

    @Test fun `just inside Android's strip arms and just outside does not`() {
        val inside = Input(band = pixelBand)
        inside.down(y = 1f - 60f / 1080f)
        inside.move()
        inside.up()
        assertEquals(1, inside.homes)
        val outside = Input(band = pixelBand)
        outside.down(y = 1f - 68f / 1080f)
        outside.move()
        outside.up()
        assertEquals(0, outside.starts)
        assertEquals(0, outside.homes)
        assertEquals("start_above_edge", outside.traces.single().outcome)
    }

    @Test fun `taps holds scrubs diagonals and corners in the wider strip still do not go Home`() {
        val y = 0.955f
        Input(band = pixelBand).apply { down(y = y); time += 60_000_000L; up(); assertEquals(0, homes) }
        Input(band = pixelBand).apply { down(y = y); move(y = 0.9f); up(); assertEquals(0, homes) }
        Input(band = pixelBand).apply { down(y = y); move(millis = 700L); up(); assertEquals(0, homes) }
        Input(band = pixelBand).apply { down(y = y); move(x = 0.75f, y = 0.95f); up(); assertEquals(0, homes) }
        Input(band = pixelBand).apply { down(y = y); move(x = 0.62f, y = 0.8f); up(); assertEquals(0, homes) }
        Input(band = pixelBand).apply { down(x = 0.05f, y = y); move(x = 0.05f); up(); assertEquals(0, starts) }
        Input(band = pixelBand).apply { down(x = 0.95f, y = y); move(x = 0.95f); up(); assertEquals(0, starts) }
    }

    @Test fun `reverse landscape takes the wider strip on its own edge`() {
        val input = Input(rotation = 3, band = pixelBand)
        input.down(y = 0.9688f)
        input.move()
        input.up()
        assertEquals(1, input.homes)
    }

    @Test fun `portrait ignores the wider strip`() {
        val input = Input(rotation = 0, band = pixelBand)
        input.down(y = 0.9688f)
        input.move()
        input.up()
        assertEquals(0, input.starts)
        assertEquals(0, input.homes)
    }
}

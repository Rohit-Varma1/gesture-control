package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreeFingerSwipeDetectorTest {
    private val device = RawTouchDevice(
        path = "/dev/input/event2",
        name = "synaptics_tcm_touch",
        minX = 0,
        maxX = 1_000,
        minY = 0,
        maxY = 2_000,
    )

    @Test
    fun `parses multitouch devices and excludes touchpads`() {
        val devices = GetEventParser.parseDevices(
            """
            add device 1: /dev/input/event2
              name:     "synaptics_tcm_touch"
                ABS_MT_POSITION_X     : value 0, min 0, max 12799, fuzz 0
                ABS_MT_POSITION_Y     : value 0, min 0, max 28559, fuzz 0
            add device 2: /dev/input/event10
              name:     "sec_touchpad"
                ABS_MT_POSITION_X     : value 0, min 0, max 4095, fuzz 0
                ABS_MT_POSITION_Y     : value 0, min 0, max 4095, fuzz 0
            """.trimIndent(),
        )

        assertEquals(1, devices.size)
        assertEquals("/dev/input/event2", devices.single().path)
        assertEquals(28_559, devices.single().maxY)
    }

    @Test
    fun `reads the touchscreen's current slot from getevent`() {
        val devices = GetEventParser.parseDevices(
            """
            add device 2: /dev/input/event2
              name:     "synaptics_tcm_touch"
                ABS_MT_SLOT           : value 1, min 0, max 9, fuzz 0, flat 0, resolution 0
                ABS_MT_POSITION_X     : value 0, min 0, max 12799, fuzz 0, flat 0, resolution 0
                ABS_MT_POSITION_Y     : value 0, min 0, max 28559, fuzz 0, flat 0, resolution 0
            """.trimIndent(),
        )

        assertEquals(1, devices.single().initialSlot)
    }

    /**
     * Pixel, 2026-10-02: the touchscreen put single touches in slot 1, so Linux never resent
     * ABS_MT_SLOT 1. Resetting to slot 0 after each lift left a phantom finger down forever and
     * every later three-finger swipe counted as four fingers.
     */
    @Test
    fun `slot omitted by the kernel after a lift still tracks every later swipe`() {
        var triggers = 0
        var releases = 0
        val detector = ThreeFingerSwipeDetector(
            devices = listOf(device),
            currentRotation = { 0 },
            onThreeFingerRelease = { _ -> releases += 1 },
            onSwipeDown = { triggers += 1 },
        )
        val kernel = KernelStream(detector)
        kernel.slot(1)
        kernel.down(trackingId = 1, x = 500, y = 500)
        kernel.sync()
        kernel.up()
        kernel.sync()

        repeat(2) { round ->
            kernel.threeFingerSwipeDown(firstTrackingId = 10 + round * 3)
            assertEquals(round + 1, triggers)
            assertEquals(round + 1, releases)
        }
    }

    @Test
    fun `reader opened while the kernel sits on another slot starts from that slot`() {
        var triggers = 0
        val detector = ThreeFingerSwipeDetector(
            devices = listOf(device.copy(initialSlot = 1)),
            currentRotation = { 0 },
            onSwipeDown = { triggers += 1 },
        )
        KernelStream(detector, kernelSlot = 1).threeFingerSwipeDown(firstTrackingId = 20)

        assertEquals(1, triggers)
    }

    @Test
    fun `all fingers lifting clears a finger stuck by a missed slot`() {
        var triggers = 0
        val detector = ThreeFingerSwipeDetector(
            devices = listOf(device),
            currentRotation = { 0 },
            onSwipeDown = { triggers += 1 },
        )
        // The reader believes slot 0 while the kernel is on slot 1: the first swipe is misread.
        val kernel = KernelStream(detector, kernelSlot = 1)
        kernel.threeFingerSwipeDown(firstTrackingId = 30)
        kernel.threeFingerSwipeDown(firstTrackingId = 33)

        assertEquals(1, triggers)
    }

    /** Emits events the way Linux does: ABS_MT_SLOT only when the slot actually changes. */
    private inner class KernelStream(
        private val detector: ThreeFingerSwipeDetector,
        private var kernelSlot: Int = 0,
    ) {
        private val active = mutableSetOf<Int>()

        fun slot(slot: Int) {
            if (slot == kernelSlot) return
            kernelSlot = slot
            accept(detector, "ABS_MT_SLOT", slot.toLong())
        }

        fun down(trackingId: Int, x: Int, y: Int) {
            active += kernelSlot
            accept(detector, "ABS_MT_TRACKING_ID", trackingId.toLong())
            accept(detector, "ABS_MT_POSITION_X", x.toLong())
            accept(detector, "ABS_MT_POSITION_Y", y.toLong())
        }

        fun move(x: Int, y: Int) {
            accept(detector, "ABS_MT_POSITION_X", x.toLong())
            accept(detector, "ABS_MT_POSITION_Y", y.toLong())
        }

        fun up() {
            active -= kernelSlot
            accept(detector, "ABS_MT_TRACKING_ID", -1L)
            if (active.isEmpty()) {
                detector.accept(RawInputEvent(device.path, "EV_KEY", "BTN_TOUCH", 0L), 10_000L)
            }
        }

        fun sync() = sync(detector)

        fun threeFingerSwipeDown(firstTrackingId: Int) {
            val slots = listOf(1, 2, 3)
            slots.forEachIndexed { index, slot ->
                slot(slot)
                down(trackingId = firstTrackingId + index, x = 200 + index * 300, y = 300)
            }
            sync()
            for (step in 1..4) {
                slots.forEachIndexed { index, slot ->
                    slot(slot)
                    move(x = 200 + index * 300, y = 300 + step * 100)
                }
                sync()
            }
            slots.forEach { slot ->
                slot(slot)
                up()
            }
            sync()
        }
    }

    @Test
    fun `parses labelled getevent line`() {
        val event = GetEventParser.parseEvent(
            "[  153912.510718] /dev/input/event2: EV_ABS ABS_MT_TRACKING_ID ffffffff",
        )

        assertEquals("/dev/input/event2", event?.devicePath)
        assertEquals("ABS_MT_TRACKING_ID", event?.code)
        assertEquals(-1, event?.value?.toInt())
    }

    @Test
    fun `parses the top resumed package from Android activity state`() {
        val output = """
            TASK 2 id=2 userId=0
              topResumedActivity=ActivityRecord{72252457 u0 com.google.android.apps.nexuslauncher/.NexusLauncherActivity t2}
              ResumedActivity: ActivityRecord{72252457 u0 com.google.android.apps.nexuslauncher/.NexusLauncherActivity t2}
        """.trimIndent()

        assertEquals(
            "com.google.android.apps.nexuslauncher",
            parseTopResumedPackageName(output),
        )
    }

    @Test
    fun `three fingers moving down together trigger once`() {
        var triggers = 0
        var contacts = 0
        var releases = 0
        val detector = ThreeFingerSwipeDetector(
            devices = listOf(device),
            currentRotation = { 0 },
            onThreeFingerContact = { _ -> contacts += 1 },
            onThreeFingerRelease = { _ -> releases += 1 },
            onSwipeDown = { triggers += 1 },
        )
        threeFingersDown(detector)
        assertEquals(1, contacts)

        moveFinger(detector, slot = 0, x = 210, y = 450)
        moveFinger(detector, slot = 1, x = 510, y = 460)
        moveFinger(detector, slot = 2, x = 810, y = 470)
        sync(detector)
        assertEquals(1, triggers)

        moveFinger(detector, slot = 0, x = 215, y = 700)
        moveFinger(detector, slot = 1, x = 515, y = 710)
        moveFinger(detector, slot = 2, x = 815, y = 720)
        sync(detector)
        assertEquals(1, triggers)
        assertEquals(1, contacts)

        fingerUp(detector, slot = 0)
        fingerUp(detector, slot = 1)
        fingerUp(detector, slot = 2)
        assertEquals(1, releases)
    }

    @Test
    fun `natural slanted downward motion triggers`() {
        var triggered = false
        val detector = ThreeFingerSwipeDetector(listOf(device), currentRotation = { 0 }) { triggered = true }
        threeFingersDown(detector)

        moveFinger(detector, slot = 0, x = 300, y = 420)
        moveFinger(detector, slot = 1, x = 600, y = 430)
        moveFinger(detector, slot = 2, x = 900, y = 440)
        sync(detector)

        assertTrue(triggered)
    }

    @Test
    fun `upward or strongly diagonal motion does not trigger`() {
        var triggered = false
        val detector = ThreeFingerSwipeDetector(listOf(device), currentRotation = { 0 }) { triggered = true }
        threeFingersDown(detector)

        moveFinger(detector, slot = 0, x = 500, y = 450)
        moveFinger(detector, slot = 1, x = 800, y = 450)
        moveFinger(detector, slot = 2, x = 990, y = 450)
        sync(detector)
        assertFalse(triggered)
    }

    @Test
    fun `fingers moving in different directions do not trigger`() {
        var triggered = false
        val detector = ThreeFingerSwipeDetector(listOf(device), currentRotation = { 0 }) { triggered = true }
        threeFingersDown(detector)

        moveFinger(detector, slot = 0, x = 100, y = 430)
        moveFinger(detector, slot = 1, x = 600, y = 430)
        moveFinger(detector, slot = 2, x = 900, y = 430)
        sync(detector)

        assertFalse(triggered)
    }

    @Test
    fun `rotation maps physical screen down`() {
        var triggered = false
        val detector = ThreeFingerSwipeDetector(listOf(device), currentRotation = { 1 }) { triggered = true }
        threeFingersDown(detector)

        // At rotation 90, increasing raw X is increasing screen Y.
        moveFinger(detector, slot = 0, x = 350, y = 210)
        moveFinger(detector, slot = 1, x = 650, y = 210)
        moveFinger(detector, slot = 2, x = 950, y = 210)
        sync(detector)
        assertTrue(triggered)
    }

    @Test
    fun `each new gesture uses the latest rotation while an active gesture stays stable`() {
        var rotation = 1
        var triggers = 0
        val detector = ThreeFingerSwipeDetector(
            devices = listOf(device),
            currentRotation = { rotation },
            onSwipeDown = { triggers += 1 },
        )

        threeFingersDown(detector)
        rotation = 0
        // The active gesture keeps rotation 1, where increasing raw X is screen-down.
        moveFinger(detector, slot = 0, x = 350, y = 210)
        moveFinger(detector, slot = 1, x = 650, y = 210)
        moveFinger(detector, slot = 2, x = 950, y = 210)
        sync(detector)
        assertEquals(1, triggers)
        fingerUp(detector, slot = 0)
        fingerUp(detector, slot = 1)
        fingerUp(detector, slot = 2)

        // Without recreating the detector, the next gesture now snapshots rotation 0.
        threeFingersDown(detector)
        moveFinger(detector, slot = 0, x = 210, y = 450)
        moveFinger(detector, slot = 1, x = 510, y = 460)
        moveFinger(detector, slot = 2, x = 810, y = 470)
        sync(detector)

        assertEquals(2, triggers)
    }

    @Test
    fun `two nearby quick single-finger taps report a double tap`() {
        val doubleTaps = mutableListOf<SingleFingerDoubleTap>()
        val detector = ThreeFingerSwipeDetector(
            devices = listOf(device),
            currentRotation = { 0 },
            onSingleFingerDoubleTap = doubleTaps::add,
            onSwipeDown = {},
        )

        singleTap(detector, x = 500, y = 1_000, downAt = 1_000_000_000L)
        singleTap(detector, x = 510, y = 1_015, downAt = 1_190_000_000L)

        assertEquals(1, doubleTaps.size)
        assertEquals(0.51f, doubleTaps.single().screenX, 0.001f)
        assertEquals(0.5075f, doubleTaps.single().screenY, 0.001f)
        // First touch-down at 1.000 s, second lift at 1.260 s (the first sync may come 10 ms late).
        assertTrue(doubleTaps.single().sinceFirstTapMillis in 250L..260L)
    }

    @Test
    fun `slow far moving or multitouch sequences do not report a double tap`() {
        val doubleTaps = mutableListOf<SingleFingerDoubleTap>()
        val detector = ThreeFingerSwipeDetector(
            devices = listOf(device),
            currentRotation = { 0 },
            onSingleFingerDoubleTap = doubleTaps::add,
            onSwipeDown = {},
        )

        singleTap(detector, x = 200, y = 400, downAt = 1_000_000_000L)
        singleTap(detector, x = 200, y = 400, downAt = 1_700_000_000L)
        singleTap(detector, x = 200, y = 400, downAt = 2_400_000_000L)
        singleTap(detector, x = 800, y = 1_600, downAt = 2_580_000_000L)

        fingerDown(detector, slot = 0, trackingId = 30, x = 500, y = 1_000, time = 3_000_000_000L)
        sync(detector, time = 3_010_000_000L)
        moveFinger(detector, slot = 0, x = 600, y = 1_200)
        sync(detector, time = 3_060_000_000L)
        fingerUp(detector, slot = 0, time = 3_100_000_000L)
        singleTap(detector, x = 600, y = 1_200, downAt = 3_220_000_000L)

        fingerDown(detector, slot = 0, trackingId = 40, x = 500, y = 1_000, time = 4_000_000_000L)
        fingerDown(detector, slot = 1, trackingId = 41, x = 700, y = 1_000, time = 4_020_000_000L)
        sync(detector, time = 4_030_000_000L)
        fingerUp(detector, slot = 0, time = 4_080_000_000L)
        fingerUp(detector, slot = 1, time = 4_090_000_000L)
        singleTap(detector, x = 500, y = 1_000, downAt = 4_200_000_000L)

        assertTrue(doubleTaps.isEmpty())
    }

    @Test
    fun `home snapshot belongs to first down even when its app is open at second down`() {
        val taps = mutableListOf<SingleFingerDoubleTap>()
        var context = HomeTapContext.HOME
        var reads = 0
        val detector = ThreeFingerSwipeDetector(
            devices = listOf(device), currentRotation = { 0 },
            homeAtTouchDown = { down -> reads++; HomeTapSnapshot(context, down + 1_000_000L) },
            onSingleFingerDoubleTap = taps::add, onSwipeDown = {},
        )
        singleTap(detector, 500, 1_000, 1_000_000_000L)
        context = HomeTapContext.OTHER_APP
        singleTap(detector, 510, 1_015, 1_190_000_000L)
        assertEquals(1, reads) // No query on the second DOWN while the launched app loads.
        assertEquals(HomeTapContext.HOME, taps.single().homeAtFirstDown)
        taps.clear()
        singleTap(detector, 500, 1_000, 2_000_000_000L)
        singleTap(detector, 510, 1_015, 2_190_000_000L)
        assertEquals(HomeTapContext.OTHER_APP, taps.single().homeAtFirstDown)
    }

    @Test
    fun `late or missing home query stays unknown and never borrows an older tap`() {
        val taps = mutableListOf<SingleFingerDoubleTap>()
        var context = HomeTapContext.HOME
        val detector = ThreeFingerSwipeDetector(
            devices = listOf(device), currentRotation = { 0 },
            homeAtTouchDown = { down -> HomeTapSnapshot(context, down + 1_000_000L) },
            onSingleFingerDoubleTap = taps::add, onSwipeDown = {},
        )
        singleTap(detector, 500, 1_000, 1_000_000_000L)
        context = HomeTapContext.UNKNOWN
        singleTap(detector, 500, 1_000, 2_000_000_000L)
        context = HomeTapContext.HOME
        singleTap(detector, 510, 1_015, 2_190_000_000L)
        assertEquals(HomeTapContext.UNKNOWN, taps.single().homeAtFirstDown)
    }

    @Test
    fun `task query finishing after the first lift cannot decide where that tap began`() {
        val taps = mutableListOf<SingleFingerDoubleTap>()
        val detector = ThreeFingerSwipeDetector(
            devices = listOf(device), currentRotation = { 0 },
            homeAtTouchDown = { down -> HomeTapSnapshot(HomeTapContext.OTHER_APP, down + 90_000_000L) },
            onSingleFingerDoubleTap = taps::add, onSwipeDown = {},
        )
        singleTap(detector, 500, 1_000, 1_000_000_000L) // UP at +70ms, before the query returned.
        singleTap(detector, 510, 1_015, 1_190_000_000L)
        assertEquals(HomeTapContext.UNKNOWN, taps.single().homeAtFirstDown)
    }

    @Test
    fun `single palm from the literal right edge reports a rescue swipe`() {
        val rescues = mutableListOf<ExtremeEdgePalmSwipe>()
        val detector = ThreeFingerSwipeDetector(
            devices = listOf(device),
            currentRotation = { 0 },
            onExtremeEdgePalmSwipe = rescues::add,
            onSwipeDown = {},
        )

        fingerDown(
            detector = detector,
            slot = 0,
            trackingId = 20,
            x = 1_000,
            y = 400,
            time = 1_000_000_000L,
            toolType = 2,
        )
        sync(detector, time = 1_010_000_000L)
        moveFinger(detector, slot = 0, x = 998, y = 900)
        sync(detector, time = 1_180_000_000L)
        fingerUp(detector, slot = 0, time = 1_200_000_000L)

        assertEquals(1, rescues.size)
        assertFalse(rescues.single().fromLeft)
        assertEquals(0.2f, rescues.single().startScreenY, 0.001f)
        assertEquals(0.45f, rescues.single().endScreenY, 0.001f)
        assertEquals(190L, rescues.single().elapsedMillis)
    }

    @Test
    fun `ordinary finger at the literal edge is not rescued`() {
        val rescues = mutableListOf<ExtremeEdgePalmSwipe>()
        val detector = ThreeFingerSwipeDetector(
            devices = listOf(device),
            currentRotation = { 0 },
            onExtremeEdgePalmSwipe = rescues::add,
            onSwipeDown = {},
        )

        fingerDown(
            detector = detector,
            slot = 0,
            trackingId = 20,
            x = 1_000,
            y = 400,
            time = 1_000_000_000L,
            toolType = 0,
        )
        sync(detector)
        moveFinger(detector, slot = 0, x = 1_000, y = 900)
        sync(detector)
        fingerUp(detector, slot = 0)

        assertTrue(rescues.isEmpty())
    }

    @Test
    fun `palm candidate remains armed if Pixel later converts it to a finger`() {
        val rescues = mutableListOf<ExtremeEdgePalmSwipe>()
        val detector = ThreeFingerSwipeDetector(
            devices = listOf(device),
            currentRotation = { 0 },
            onExtremeEdgePalmSwipe = rescues::add,
            onSwipeDown = {},
        )

        fingerDown(
            detector = detector,
            slot = 0,
            trackingId = 20,
            x = 1_000,
            y = 400,
            time = 1_000_000_000L,
            toolType = 2,
        )
        sync(detector, time = 1_010_000_000L)
        accept(detector, "ABS_MT_TOOL_TYPE", 0L, time = 1_050_000_000L)
        moveFinger(detector, slot = 0, x = 997, y = 900)
        sync(detector, time = 1_180_000_000L)
        fingerUp(detector, slot = 0, time = 1_200_000_000L)

        assertEquals(1, rescues.size)
    }

    @Test
    fun `palm away from the literal edge is not rescued`() {
        val rescues = mutableListOf<ExtremeEdgePalmSwipe>()
        val detector = ThreeFingerSwipeDetector(
            devices = listOf(device),
            currentRotation = { 0 },
            onExtremeEdgePalmSwipe = rescues::add,
            onSwipeDown = {},
        )

        fingerDown(
            detector = detector,
            slot = 0,
            trackingId = 20,
            x = 990,
            y = 400,
            time = 1_000_000_000L,
            toolType = 2,
        )
        sync(detector)
        moveFinger(detector, slot = 0, x = 990, y = 900)
        sync(detector)
        fingerUp(detector, slot = 0)

        assertTrue(rescues.isEmpty())
    }

    @Test
    fun `second contact permanently disarms palm rescue for that stream`() {
        val rescues = mutableListOf<ExtremeEdgePalmSwipe>()
        val detector = ThreeFingerSwipeDetector(
            devices = listOf(device),
            currentRotation = { 0 },
            onExtremeEdgePalmSwipe = rescues::add,
            onSwipeDown = {},
        )

        fingerDown(
            detector = detector,
            slot = 0,
            trackingId = 20,
            x = 1_000,
            y = 400,
            time = 1_000_000_000L,
            toolType = 2,
        )
        sync(detector)
        fingerDown(
            detector = detector,
            slot = 1,
            trackingId = 21,
            x = 700,
            y = 400,
            time = 1_020_000_000L,
            toolType = 0,
        )
        sync(detector)
        fingerUp(detector, slot = 1)
        moveFinger(detector, slot = 0, x = 1_000, y = 900)
        sync(detector)
        fingerUp(detector, slot = 0)

        assertTrue(rescues.isEmpty())
    }

    private fun threeFingersDown(detector: ThreeFingerSwipeDetector) {
        fingerDown(detector, slot = 0, trackingId = 10, x = 200, y = 200, time = 1_000L)
        fingerDown(detector, slot = 1, trackingId = 11, x = 500, y = 200, time = 2_000L)
        fingerDown(detector, slot = 2, trackingId = 12, x = 800, y = 200, time = 3_000L)
        sync(detector)
    }

    private fun singleTap(
        detector: ThreeFingerSwipeDetector,
        x: Int,
        y: Int,
        downAt: Long,
    ) {
        fingerDown(
            detector = detector,
            slot = 0,
            trackingId = (downAt / 1_000_000L).toInt(),
            x = x,
            y = y,
            time = downAt,
        )
        sync(detector, time = downAt + 10_000_000L)
        fingerUp(detector, slot = 0, time = downAt + 70_000_000L)
    }

    private fun fingerDown(
        detector: ThreeFingerSwipeDetector,
        slot: Int,
        trackingId: Int,
        x: Int,
        y: Int,
        time: Long,
        toolType: Int? = null,
    ) {
        accept(detector, "ABS_MT_SLOT", slot.toLong(), time)
        accept(detector, "ABS_MT_TRACKING_ID", trackingId.toLong(), time)
        toolType?.let { accept(detector, "ABS_MT_TOOL_TYPE", it.toLong(), time) }
        accept(detector, "ABS_MT_POSITION_X", x.toLong(), time)
        accept(detector, "ABS_MT_POSITION_Y", y.toLong(), time)
    }

    private fun moveFinger(detector: ThreeFingerSwipeDetector, slot: Int, x: Int, y: Int) {
        accept(detector, "ABS_MT_SLOT", slot.toLong())
        accept(detector, "ABS_MT_POSITION_X", x.toLong())
        accept(detector, "ABS_MT_POSITION_Y", y.toLong())
    }

    private fun fingerUp(
        detector: ThreeFingerSwipeDetector,
        slot: Int,
        time: Long = 10_000L,
    ) {
        accept(detector, "ABS_MT_SLOT", slot.toLong())
        accept(detector, "ABS_MT_TRACKING_ID", -1L, time)
    }

    private fun sync(detector: ThreeFingerSwipeDetector, time: Long = 10_000L) {
        accept(detector, "SYN_REPORT", 0L, time)
    }

    private fun accept(
        detector: ThreeFingerSwipeDetector,
        code: String,
        value: Long,
        time: Long = 10_000L,
    ) {
        detector.accept(
            RawInputEvent(
                devicePath = device.path,
                type = if (code == "SYN_REPORT") "EV_SYN" else "EV_ABS",
                code = code,
                value = value,
            ),
            eventTimeNanos = time,
        )
    }
}

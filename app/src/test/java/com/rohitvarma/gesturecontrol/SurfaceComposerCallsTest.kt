package com.rohitvarma.gesturecontrol

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SurfaceComposerCallsTest {
    private fun code(vararg words: Long): ByteArray {
        val buffer = ByteBuffer.allocate(words.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        words.forEach { buffer.putInt(it.toInt()) }
        return buffer.array()
    }

    @Test
    fun readsTheCallNumberFromThePixelsProxy() {
        // BpSurfaceComposer::enableRefreshRateOverlay on the Pixel's Android 17, around transact:
        // writeBool, then x0 = remote, x2/x3 = parcels, w1 = 63, w4 = 0, load vtable, blr.
        val proxy = code(
            0x910203E0, // add x0, sp, #0x80
            0x120002A1, // and w1, w21, #0x1   (the bool for writeBool, not a code)
            0x940061E9, // bl writeBool
            0x35FFFDC0, // cbnz w0, ...
            0xF9400A80, // ldr x0, [x20, #0x10]
            0x910203E2, // add x2, sp, #0x80
            0x910003E3, // mov x3, sp
            0x528007E1, // mov w1, #0x3f
            0x2A1F03E4, // mov w4, wzr
            0xF9400008, // ldr x8, [x0]
            0xF9401508, // ldr x8, [x8, #0x28]
            0xD63F0100, // blr x8
        )
        assertEquals(63, SurfaceComposerCalls.transactCodeIn(proxy))
    }

    @Test
    fun givesUpWhenItIsNotSure() {
        // No call after the move.
        assertNull(SurfaceComposerCalls.transactCodeIn(code(0x528007E1, 0xD65F0BFF)))
        // w1 overwritten before the call.
        assertNull(SurfaceComposerCalls.transactCodeIn(code(0x528007E1, 0x2A1503E1, 0xD63F0100)))
        // Two different candidates.
        assertNull(SurfaceComposerCalls.transactCodeIn(code(0x528007E1, 0xD63F0100, 0x52800101, 0xD63F0100)))
        // Implausibly large.
        assertNull(SurfaceComposerCalls.transactCodeIn(code(0x529FFFE1, 0xD63F0100)))
    }

    @Test
    fun ignoresAnythingThatIsNotAnElf() {
        assertNull(SurfaceComposerCalls.functionBytes(ByteArray(128), "x"))
    }
}

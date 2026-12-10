package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Mp4FileTest {
    private fun box(type: String, size: Int): ByteArray = ByteArray(size).also {
        it[0] = (size ushr 24).toByte(); it[1] = (size ushr 16).toByte(); it[2] = (size ushr 8).toByte(); it[3] = size.toByte()
        type.toByteArray(Charsets.ISO_8859_1).copyInto(it, 4)
    }

    private fun complete(bytes: ByteArray) = Mp4File.isComplete(bytes.size.toLong()) { at, out ->
        bytes.copyInto(out, 0, at.toInt(), at.toInt() + out.size)
    }

    @Test
    fun aFinishedRecordingWithItsIndexAtTheEndIsComplete() {
        assertTrue(complete(box("ftyp", 24) + box("mdat", 4000) + box("moov", 900)))
    }

    @Test
    fun aRecordingStillBeingWrittenIsNot() {
        assertFalse(complete(box("ftyp", 24) + box("mdat", 4000)))
        // The index written but the preallocated tail not yet trimmed: zero bytes after the last box.
        assertFalse(complete(box("ftyp", 24) + box("mdat", 4000) + box("moov", 900) + ByteArray(5497)))
        // A box that claims more than the file holds.
        assertFalse(complete(box("ftyp", 24) + box("mdat", 4000).also { it[2] = 0x7F } + box("moov", 900)))
        assertFalse(complete(ByteArray(0)))
    }
}

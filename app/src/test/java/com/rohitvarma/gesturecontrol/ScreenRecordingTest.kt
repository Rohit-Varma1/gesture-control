package com.rohitvarma.gesturecontrol

import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenRecordingTest {
    @Test
    fun newFilesAreNamedLikePixelsRecorderInMovies() {
        val date = Calendar.getInstance().apply { set(2026, Calendar.OCTOBER, 8, 18, 5, 9) }.time
        val path = ScreenRecordingState.newFilePath(date)
        assertEquals("/sdcard/Movies/Screen_recording_20261008_180509.mp4", path)
        assertTrue(ShellScreenRecorder.isAllowedPath(path))
    }

    @Test
    fun theHelperOnlyRecordsIntoMovies() {
        assertFalse(ShellScreenRecorder.isAllowedPath("/sdcard/Movies/../DCIM/x.mp4"))
        assertFalse(ShellScreenRecorder.isAllowedPath("/data/local/tmp/x.mp4"))
        assertFalse(ShellScreenRecorder.isAllowedPath("/sdcard/Movies/sub/x.mp4"))
        assertFalse(ShellScreenRecorder.isAllowedPath("/sdcard/Movies/x.sh"))
        assertFalse(ShellScreenRecorder.isAllowedPath("/sdcard/Movies/.hidden.mp4"))
    }

    @Test
    fun elapsedTimeReadsLikeAClock() {
        assertEquals("0:00", ScreenRecordingState.elapsedLabel(0))
        assertEquals("0:42", ScreenRecordingState.elapsedLabel(42_900))
        assertEquals("12:05", ScreenRecordingState.elapsedLabel(725_000))
        assertEquals("1:00:01", ScreenRecordingState.elapsedLabel(3_601_000))
    }
}

package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * "Show taps" is switched on only for a recording and always put back as it was. On the JVM the
 * recorder itself cannot start (no /system/bin/sh screenrecord), which runs the failed-start path.
 */
class ShellScreenRecorderTouchesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val state: File by lazy { File(folder.root, "screen_record_state") }

    private fun recorder(touches: TouchMarks) = ShellScreenRecorder(touches, state)

    private class FakeTouches(var value: String?, var writable: Boolean = true) : TouchMarks {
        val writes = mutableListOf<String>()
        override fun read(): String? = value
        override fun write(value: String): Boolean {
            if (!writable) return false
            writes += value
            this.value = value
            return true
        }
    }

    private val target = "${ShellScreenRecorder.MOVIES_DIR}/Screen_recording_test.mp4"

    @Test
    fun failedStartPutsTouchesBackOff() {
        val touches = FakeTouches("0")
        assertFalse(recorder(touches).start(target, showTouches = true))
        assertEquals(listOf("1", "0"), touches.writes)
        assertEquals("0", touches.value)
    }

    @Test
    fun failedStartPutsUnsetBackAsUnset() {
        val touches = FakeTouches(TouchMarks.UNSET)
        recorder(touches).start(target, showTouches = true)
        assertEquals(TouchMarks.UNSET, touches.value)
    }

    @Test
    fun alreadyOnStaysOn() {
        val touches = FakeTouches("1")
        recorder(touches).start(target, showTouches = true)
        assertEquals("1", touches.value)
    }

    @Test
    fun withoutShowTouchesTheSettingIsNeverTouched() {
        val touches = FakeTouches("0")
        recorder(touches).start(target, showTouches = false)
        assertTrue(touches.writes.isEmpty())
    }

    @Test
    fun unreadableSettingIsLeftAlone() {
        val touches = FakeTouches(null)
        recorder(touches).start(target, showTouches = true)
        assertTrue(touches.writes.isEmpty())
    }

    @Test
    fun refusedPathNeverTouchesTheSetting() {
        val touches = FakeTouches("0")
        assertFalse(recorder(touches).start("/sdcard/Download/x.mp4", showTouches = true))
        assertTrue(touches.writes.isEmpty())
    }

    @Test
    fun failedPutBackIsKeptAndTheNextHelperPutsItBack() {
        val touches = FakeTouches("0")
        // "1" can be written, putting "0" back cannot (the first time).
        val flaky = object : TouchMarks {
            var refuse = true
            override fun read() = touches.read()
            override fun write(value: String): Boolean {
                if (value == "0" && refuse) return false
                return touches.write(value)
            }
        }
        recorder(flaky).start(target, showTouches = true)
        assertEquals("1", touches.value)
        assertTrue("the earlier value is kept for later", state.exists())
        flaky.refuse = false
        recorder(flaky) // a new helper adopts the state and puts it back
        assertEquals("0", touches.value)
        assertFalse(state.exists())
    }

    @Test
    fun secondRecordingInTheSameHelperNeverTakesTheLeftoverOnAsHisSetting() {
        val touches = FakeTouches("0")
        var refuse = true
        val flaky = object : TouchMarks {
            override fun read() = touches.read()
            override fun write(value: String): Boolean = if (value == "0" && refuse) false else touches.write(value)
        }
        val one = recorder(flaky)
        one.start(target, showTouches = true) // put-back fails: Show taps left on
        assertEquals("1", touches.value)
        one.start(target, showTouches = true) // still failing: the saved value must stay "0"
        assertEquals("0", state.readText().split('\t')[3])
        refuse = false
        one.start(target, showTouches = true) // same helper: the pending put-back goes first
        assertEquals("0", touches.value)
        assertFalse(state.exists())
    }

    @Test
    fun pendingPutBackIsRetriedByARecordingWithoutTouches() {
        val touches = FakeTouches("0")
        var refuse = true
        val flaky = object : TouchMarks {
            override fun read() = touches.read()
            override fun write(value: String): Boolean = if (value == "0" && refuse) false else touches.write(value)
        }
        val one = recorder(flaky)
        one.start(target, showTouches = true)
        refuse = false
        one.start(target, showTouches = false)
        assertEquals("0", touches.value)
    }

    @Test
    fun unsavableStateNeverSwitchesTouchesOn() {
        val touches = FakeTouches("0")
        val blocked = File(folder.root, "no-such-dir/state")
        ShellScreenRecorder(touches, blocked).start(target, showTouches = true)
        assertTrue(touches.writes.isEmpty())
    }

    @Test
    fun leftoverStateFromAKilledHelperIsPutBack() {
        state.writeText("0\t$target\t0\t" + TouchMarks.UNSET)
        val touches = FakeTouches("1")
        recorder(touches)
        assertEquals(TouchMarks.UNSET, touches.value)
        assertFalse(state.exists())
    }

    @Test
    fun onlyKnownValuesAreValid() {
        assertTrue(TouchMarks.isValid("0"))
        assertTrue(TouchMarks.isValid("1"))
        assertTrue(TouchMarks.isValid(TouchMarks.UNSET))
        assertFalse(TouchMarks.isValid(""))
        assertFalse(TouchMarks.isValid("2"))
    }
}

class TouchHoldTest {
    @get:org.junit.Rule
    val folder = org.junit.rules.TemporaryFolder()

    private class Marks(var value: String?) : TouchMarks {
        var refuse = false
        override fun read() = value
        override fun write(value: String): Boolean {
            if (refuse) return false
            this.value = value
            return true
        }
    }

    private fun state() = java.io.File(folder.root, "hold")

    @Test
    fun holdThenReleasePutsTheEarlierValueBack() {
        val marks = Marks(TouchMarks.UNSET)
        val hold = TouchHold(marks, state())
        assertTrue(hold.hold(null))
        assertEquals("1", marks.value)
        assertTrue(state().exists())
        hold.release("test")
        assertEquals(TouchMarks.UNSET, marks.value)
        assertFalse(state().exists())
    }

    @Test
    fun aSecondHoldKeepsTheFirstEarlierValue() {
        val marks = Marks("0")
        val hold = TouchHold(marks, state())
        hold.hold(null)
        hold.hold(null)
        hold.release("test")
        assertEquals("0", marks.value)
    }

    @Test
    fun aNewHelperPutsBackWhatAnEndedOneHeld() {
        val marks = Marks("0")
        TouchHold(marks, state()).hold(null)
        assertEquals("1", marks.value)
        TouchHold(marks, state()).putBackLeftover()
        assertEquals("0", marks.value)
        assertFalse(state().exists())
    }

    @Test
    fun failedPutBackIsKeptForLater() {
        val marks = Marks("0")
        val hold = TouchHold(marks, state())
        hold.hold(null)
        marks.refuse = true
        hold.release("test")
        assertTrue(hold.holding())
        marks.refuse = false
        hold.release("again")
        assertEquals("0", marks.value)
    }

    @Test
    fun failedPutBackIsTriedAgainByItself() {
        val marks = Marks("unset")
        val later = ArrayList<() -> Unit>()
        val hold = TouchHold(marks, state(), name = "Screen-share protection off", retryLater = { _, run -> later += run })
        assertTrue(hold.hold(null))
        assertEquals("1", marks.value)
        marks.refuse = true
        hold.release("stopped")
        assertTrue(hold.holding())
        assertEquals(1, later.size)
        later.removeAt(0)() // still refused: tried again later
        assertTrue(hold.holding())
        assertEquals(1, later.size)
        marks.refuse = false
        later.removeAt(0)()
        assertFalse(hold.holding())
        assertEquals("unset", marks.value)
        assertFalse(state().exists())
    }

    @Test
    fun aNewHelpersFailedPutBackIsTriedAgain() {
        val marks = Marks("unset")
        TouchHold(marks, state()).hold(null) // helper one turns it on, then ends
        assertEquals("1", marks.value)
        val later = ArrayList<() -> Unit>()
        marks.refuse = true
        val two = TouchHold(marks, state(), retryLater = { _, run -> later += run })
        two.putBackLeftover()
        assertEquals("1", marks.value)
        assertEquals(1, later.size)
        marks.refuse = false
        later.removeAt(0)()
        assertEquals("unset", marks.value)
        assertFalse(state().exists())
    }

    @Test
    fun aRetryNeverPutsBackUnderANewHolder() {
        val marks = Marks("0")
        val later = ArrayList<() -> Unit>()
        val hold = TouchHold(marks, state(), retryLater = { _, run -> later += run })
        val first = Holder()
        assertTrue(hold.hold(first))
        marks.refuse = true
        hold.release(first, "stopped")
        marks.refuse = false
        assertTrue(hold.hold(Holder())) // a new recording holds it again before the retry runs
        later.removeAt(0)()
        assertEquals("1", marks.value)
        assertTrue(hold.holding())
    }

    @Test
    fun aLeftoverThatCouldNotBePutBackIsNeverOverwrittenByTheNextHold() {
        val marks = Marks("0")
        TouchHold(marks, state()).hold(null) // helper one: on, "0" saved; then it ends
        marks.refuse = true
        val two = TouchHold(marks, state())
        two.putBackLeftover() // can't put it back
        marks.refuse = false
        // Refuse only putting "0" back once more, so the next hold sees the leftover "1" on.
        val stubborn = object : TouchMarks {
            var refuseZero = true
            override fun read() = marks.read()
            override fun write(value: String): Boolean =
                if (value == "0" && refuseZero) false else marks.write(value)
        }
        val three = TouchHold(stubborn, state())
        assertTrue(three.hold(null))
        assertEquals("0", state().readText().trim())
        stubborn.refuseZero = false
        three.release("test")
        assertEquals("0", marks.value)
        assertFalse(state().exists())
    }

    @Test
    fun aHolderThatDiesWhileAskingLetsGoAtOnce() {
        val marks = Marks("0")
        val dead = object : android.os.IBinder {
            override fun getInterfaceDescriptor(): String? = null
            override fun pingBinder() = false
            override fun isBinderAlive() = false
            override fun queryLocalInterface(descriptor: String): android.os.IInterface? = null
            override fun dump(fd: java.io.FileDescriptor, args: Array<out String>?) {}
            override fun dumpAsync(fd: java.io.FileDescriptor, args: Array<out String>?) {}
            override fun transact(code: Int, data: android.os.Parcel, reply: android.os.Parcel?, flags: Int) = false
            override fun linkToDeath(recipient: android.os.IBinder.DeathRecipient, flags: Int) {
                throw android.os.RemoteException()
            }
            override fun unlinkToDeath(recipient: android.os.IBinder.DeathRecipient, flags: Int) = false
        }
        assertFalse(TouchHold(marks, state()).hold(dead))
        assertEquals("0", marks.value)
        assertFalse(state().exists())
    }

    private class Holder : android.os.IBinder {
        val recipients = mutableListOf<android.os.IBinder.DeathRecipient>()
        fun die() = recipients.toList().forEach { it.binderDied() }
        override fun getInterfaceDescriptor(): String? = null
        override fun pingBinder() = true
        override fun isBinderAlive() = true
        override fun queryLocalInterface(descriptor: String): android.os.IInterface? = null
        override fun dump(fd: java.io.FileDescriptor, args: Array<out String>?) {}
        override fun dumpAsync(fd: java.io.FileDescriptor, args: Array<out String>?) {}
        override fun transact(code: Int, data: android.os.Parcel, reply: android.os.Parcel?, flags: Int) = false
        override fun linkToDeath(recipient: android.os.IBinder.DeathRecipient, flags: Int) { recipients += recipient }
        override fun unlinkToDeath(recipient: android.os.IBinder.DeathRecipient, flags: Int) = recipients.remove(recipient)
    }

    @Test
    fun aStaleRequestLettingGoKeepsTheNewerRecordingsTouches() {
        val marks = Marks("0")
        val hold = TouchHold(marks, state())
        val first = Holder()
        val second = Holder()
        assertTrue(hold.hold(first)) // the cancelled request's slow answer
        assertTrue(hold.hold(second)) // the retry's own hold
        hold.release(first, "first request over")
        assertEquals("the retry still records with touches", "1", marks.value)
        hold.release(second, "second recording over")
        assertEquals("0", marks.value)
        assertFalse(state().exists())
    }

    @Test
    fun aLateHoldForAnEndedRequestIsRefused() {
        val marks = Marks("0")
        val hold = TouchHold(marks, state())
        val stale = Holder()
        hold.release(stale, "ended before its answer") // nothing held yet: nothing changes
        assertEquals("0", marks.value)
        assertFalse("a request that already ended is never held", hold.hold(stale)) // the answer arrives late
        assertEquals("0", marks.value)
        hold.release(stale, "late answer for an ended request")
        assertEquals("0", marks.value)
    }

    @Test
    fun aCancelledRequestsLateHoldNeverSwitchesTouchesOnDuringARetryWithout() {
        val writes = mutableListOf<String>()
        val marks = object : TouchMarks {
            var value: String? = "0"
            override fun read() = value
            override fun write(value: String): Boolean { writes += value; this.value = value; return true }
        }
        val hold = TouchHold(marks, state())
        val cancelled = Holder()
        hold.release(cancelled, "request cancelled before its hold arrived") // the retry records without touches
        assertFalse(hold.hold(cancelled)) // the slow answer lands during the retry
        assertTrue("Show taps was never written during the retry: $writes", writes.isEmpty())
        assertEquals("0", marks.value)
        assertFalse(state().exists())
    }

    private class CountingMarks(var value: String? = "0") : TouchMarks {
        val writes = mutableListOf<String>()
        override fun read() = value
        override fun write(value: String): Boolean { writes += value; this.value = value; return true }
    }

    @Test
    fun aCancelArrivingWhileTheHelperReadsTheOldValueStopsTheWrite() {
        val token = Holder()
        lateinit var hold: TouchHold
        val marks = object : TouchMarks {
            val writes = mutableListOf<String>()
            override fun read(): String { hold.release(token, "cancelled while reading"); return "0" }
            override fun write(value: String): Boolean { writes += value; return true }
        }
        hold = TouchHold(marks, state())
        assertFalse(hold.hold(token))
        assertTrue("no Show taps write: ${marks.writes}", marks.writes.isEmpty())
        assertFalse("nothing saved", state().exists())
    }

    @Test
    fun aCancelArrivingAfterTheOldValueIsSavedStopsTheWrite() {
        val token = Holder()
        val marks = CountingMarks("0")
        var savedSeen = false
        lateinit var hold: TouchHold
        hold = TouchHold(marks, state(), afterSave = {
            savedSeen = state().exists()
            hold.release(token, "cancelled after saving")
        })
        assertFalse(hold.hold(token))
        assertTrue("the earlier value was on disk when the cancel came", savedSeen)
        assertTrue("no Show taps write: ${marks.writes}", marks.writes.isEmpty())
        assertFalse("the saved value is cleared again", state().exists())
    }

    @Test
    fun droppedTokensAreForgottenAfterAMinuteButStillRefusedWithinIt() {
        var now = 1_000L
        val marks = Marks("0")
        val hold = TouchHold(marks, state(), clock = { now })
        repeat(101) {
            val t = Holder()
            assertTrue(hold.hold(t))
            hold.release(t, "recording over")
        }
        val late = Holder()
        hold.release(late, "cancelled")
        now += 30_000
        assertFalse("a late hold within the minute is refused", hold.hold(late))
        now += TouchHold.DROPPED_KEEP_MILLIS + 1
        hold.hold(Holder()).also { hold.release("done") }
        assertEquals("old tokens forgotten", 0, hold.droppedCount())
        assertEquals("0", marks.value)
    }

    @Test
    fun oneHolderDyingKeepsTheOtherAndTheLastPutsItBack() {
        val marks = Marks(TouchMarks.UNSET)
        val hold = TouchHold(marks, state())
        val a = Holder()
        val b = Holder()
        hold.hold(a)
        hold.hold(b)
        a.die()
        assertEquals("1", marks.value)
        assertEquals(1, hold.holderCount())
        b.die()
        assertEquals(TouchMarks.UNSET, marks.value)
    }

    @Test
    fun releaseAllLetsEveryHolderGo() {
        val marks = Marks("0")
        val hold = TouchHold(marks, state())
        val a = Holder()
        hold.hold(a)
        hold.hold(Holder())
        hold.release("service shutting down")
        assertEquals("0", marks.value)
        assertEquals(0, hold.holderCount())
        assertTrue("its death link is gone", a.recipients.isEmpty())
    }

    @Test
    fun unreadableSettingIsNeverChanged() {
        val marks = Marks(null)
        assertFalse(TouchHold(marks, state()).hold(null))
        assertEquals(null, marks.value)
    }

    @Test
    fun releaseWithoutHoldDoesNothing() {
        val marks = Marks("1")
        TouchHold(marks, state()).release("test")
        assertEquals("1", marks.value)
    }
}

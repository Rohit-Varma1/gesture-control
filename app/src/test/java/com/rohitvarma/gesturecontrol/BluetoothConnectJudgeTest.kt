package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BluetoothConnectJudgeTest {
    private val buds = PairedBluetoothDevice(
        "Sam's Buds X", "00:01", supportsA2dp = true, supportsClassic = true, members = listOf("00:01", "00:02"),
    )
    private val headphonesWithNoUuids = PairedBluetoothDevice("Headphones", "H1")
    private val watch = PairedBluetoothDevice("Pixel Watch 3", "W1")

    private fun line(address: String, connected: Boolean, active: Boolean) =
        "$address\tname\t${if (connected) 1 else 0}\t${if (active) 1 else 0}\t-1"

    @Test
    fun earbudsThatBecomeTheActiveDeviceTick() {
        val judge = BluetoothConnectJudge(buds)
        assertFalse(judge.read(arrayOf(line("00:01", connected = true, active = false))))
        assertTrue(judge.soundElsewhere)
        assertTrue(judge.read(arrayOf(line("00:01", connected = true, active = true))))
        assertTrue(judge.done(accepted = true))
    }

    @Test
    fun theLeCompanionBecomingActiveCountsForTheRow() {
        val judge = BluetoothConnectJudge(buds)
        assertTrue(judge.read(arrayOf(line("00:02", connected = true, active = true))))
        assertTrue(judge.done(accepted = true))
    }

    @Test
    fun connectedButSoundElsewhereIsNoTick() {
        val judge = BluetoothConnectJudge(buds)
        repeat(20) { judge.read(arrayOf(line("00:01", connected = true, active = false), line("X", true, true))) }
        assertFalse(judge.done(accepted = true))
        assertTrue(judge.soundElsewhere)
    }

    @Test
    fun failedOrEmptyReadsUntilTheTimeoutAreNoTick() {
        for (device in listOf(buds, headphonesWithNoUuids, watch)) {
            val judge = BluetoothConnectJudge(device)
            repeat(20) {
                assertFalse(judge.read(null))
                assertFalse(judge.read(emptyArray()))
            }
            assertFalse("${device.name} ticked with nothing read", judge.done(accepted = true))
        }
    }

    @Test
    fun headphonesWithNoUuidsSeenInTheListAreJudgedAsAudio() {
        val judge = BluetoothConnectJudge(headphonesWithNoUuids)
        assertFalse(judge.read(arrayOf(line("H1", connected = true, active = false))))
        assertTrue(judge.audio)
        assertFalse(judge.done(accepted = true))
    }

    @Test
    fun aDeviceThatIsNotAnAudioOutputTakesTheHelpersAnswerOnceARealListCame() {
        val judge = BluetoothConnectJudge(watch)
        assertTrue(judge.read(arrayOf(line("00:01", connected = false, active = false))))
        assertTrue(judge.done(accepted = true))
        assertFalse(judge.done(accepted = false))
    }

    @Test
    fun withoutTheHelperAConnectionIsNeverATickWhicheverPollSeesIt() {
        assertEquals(DirectConnectOutcome.UNCONFIRMED, directConnectOutcome(connected = true))
        assertEquals(DirectConnectOutcome.FAILED, directConnectOutcome(connected = false))
    }

    @Test
    fun theListClosesItselfOnlyForTheDeviceReadAsConnected() {
        // Earbuds playing through them: the list may close.
        val budsJudge = BluetoothConnectJudge(buds)
        budsJudge.read(arrayOf(line("00:01", connected = true, active = true)))
        assertTrue(budsJudge.closesList(accepted = true))
        // A watch "done" from the helper's answer and a read with only other, disconnected earbuds in it:
        // the tick may show, but nothing proves the watch connected, so the list stays.
        val watchJudge = BluetoothConnectJudge(watch)
        watchJudge.read(arrayOf(line("00:01", connected = false, active = false)))
        assertTrue(watchJudge.done(accepted = true))
        assertFalse(watchJudge.closesList(accepted = true))
        // Connected but sound elsewhere: no tick, no close.
        val elsewhere = BluetoothConnectJudge(buds)
        elsewhere.read(arrayOf(line("00:01", connected = true, active = false), line("X", true, true)))
        assertFalse(elsewhere.closesList(accepted = true))
    }
}

package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Test

class WifiJoinOutcomeTest {
    private val net = "home-wifi"

    /** Plays reads in the order they come back; each is (newest when it comes back, connected). */
    private fun play(deadlinePassed: Boolean, vararg reads: Pair<Boolean, Boolean>): List<WifiJoinOutcome> {
        var joining: String? = net
        return reads.map { (newest, connected) ->
            wifiJoinOutcome(joining, if (connected) setOf(net) else emptySet(), deadlinePassed, newest).also {
                if (it == WifiJoinOutcome.JOINED || it == WifiJoinOutcome.FAILED) joining = null
            }
        }
    }

    @Test
    fun joinedAtTheDeadlineClosesWhicheverOrderTheTwoReadsComeBack() {
        // The deadline's read is overtaken by a newer one (a network broadcast) that sees the join.
        // Older read back first, then the newer: the newer one decides, joined.
        assertEquals(
            listOf(WifiJoinOutcome.WAIT, WifiJoinOutcome.JOINED),
            play(true, false to true, true to true),
        )
        // Newer read back first: joined; the older one coming back after has nothing to settle.
        assertEquals(
            listOf(WifiJoinOutcome.JOINED, WifiJoinOutcome.NONE),
            play(true, true to true, false to false),
        )
        // The older read saw nothing, the newer one sees the join: joined, never "Couldn't join".
        assertEquals(
            listOf(WifiJoinOutcome.WAIT, WifiJoinOutcome.JOINED),
            play(true, false to false, true to true),
        )
    }

    @Test
    fun failsOnlyAfterTheDeadlineOnTheNewestRead() {
        assertEquals(listOf(WifiJoinOutcome.WAIT), play(false, true to false))
        assertEquals(listOf(WifiJoinOutcome.FAILED), play(true, true to false))
        assertEquals(listOf(WifiJoinOutcome.WAIT), play(true, false to false))
    }

    @Test
    fun nothingWaitingIsNothingToSettle() {
        assertEquals(WifiJoinOutcome.NONE, wifiJoinOutcome(null, setOf(net), deadlinePassed = true, newestRead = true))
    }
}

package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WatchPortTest {
    // The Pixel Watch 3's answer to the phone's question for "_adb-tls-connect._tcp.local"
    // (2026-10-15, wireless debugging on port 36897): one PTR answer, then SRV, TXT, NSEC and
    // address records.
    private val reply = (
        "000084000000000100000007105f6164622d746c732d636f6e6e656374045f746370056c6f63616c00000c000100001194" +
            "001c196164622d34373139314a4541595730314e342d677543455837c00cc0330021800100000078001900000000902110" +
            "416e64726f69645f435a3436324f3455c022c061002f8001000000780008c061000440000008c033002f80010000007800" +
            "09c03300050000800040c061001c8001000000780010fe80000000000000b4cf50fffed589e0c061000180010000007800" +
            "04c0a801b1c061001c8001000000780010fdb7c8247ad87440b4cf50fffed589e0c03300108001000011940051186769" +
            "76656e5f6e616d653d506978656c20576174636820331573657269616c3d34373139314a4541595730314e3405763d322e" +
            "31086170693d33372e31126e616d653d506978656c2057617463682033"
        ).chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun readsThePortFromTheWatchsAnswer() {
        assertEquals(36897, WatchPort.srvPort(reply, reply.size))
    }

    @Test
    fun answerWithoutAServiceRecordHasNoPort() {
        // Header and the PTR answer only.
        assertNull(WatchPort.srvPort(reply, 85))
    }

    @Test
    fun asksForADirectAnswer() {
        val query = WatchPort.query()
        // The question's class is the last two bytes: IN with the unicast-response bit.
        assertEquals(0x80, query[query.size - 2].toInt() and 0xff)
        assertEquals(1, query[query.size - 1].toInt())
        assertEquals(45, query.size)
    }

    @Test
    fun keepsAnswersThatAlreadyHaveAPort() {
        assertEquals("10.204.217.195:36635", WatchPort.complete("10.204.217.195:36635"))
        assertEquals("error:off", WatchPort.complete("error:off"))
    }
}

package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Test

class UnlockPictureAuditPlanTest {
    @Test fun `default and stopped audit never save`() {
        val p = UnlockPictureAuditPlan()
        assertEquals(UnlockPictureAuditPlan.Decision.OFF, p.take(1, 1_000))
        p.arm(1_000); p.stop()
        assertEquals(UnlockPictureAuditPlan.Decision.OFF, p.take(1, 1_001))
    }
    @Test fun `same picture on four unlocks saves once then replacement saves separately`() {
        val p = UnlockPictureAuditPlan().apply { arm(1_000) }
        assertEquals(UnlockPictureAuditPlan.Decision.SAVE, p.take(45, 2_000))
        repeat(3) { assertEquals(UnlockPictureAuditPlan.Decision.REUSED, p.take(45, 3_000L + it)) }
        assertEquals(UnlockPictureAuditPlan.Decision.SAVE, p.take(46, 6_000))
        assertEquals(UnlockPictureAuditPlan.Decision.OFF, p.take(47, 7_000))
    }
    @Test fun `five distinct pictures exhaust the audit`() {
        val p = UnlockPictureAuditPlan().apply { arm(1_000) }
        repeat(5) { assertEquals(UnlockPictureAuditPlan.Decision.SAVE, p.take(it.toLong(), 2_000)) }
        repeat(10) { assertEquals(UnlockPictureAuditPlan.Decision.OFF, p.take(99, 3_000)) }
    }
    @Test fun `expiry stops even an unused audit and rearming starts fresh`() {
        val p = UnlockPictureAuditPlan().apply { arm(1_000) }
        assertEquals(UnlockPictureAuditPlan.Decision.OFF, p.take(1, 601_000))
        p.arm(700_000)
        assertEquals(UnlockPictureAuditPlan.Decision.SAVE, p.take(1, 700_001))
        assertEquals(4, p.remaining)
    }
}

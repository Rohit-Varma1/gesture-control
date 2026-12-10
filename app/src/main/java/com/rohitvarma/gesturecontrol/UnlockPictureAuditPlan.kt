package com.rohitvarma.gesturecontrol

/** Bounded, opt-in evidence for the reported white half during the first unlock cycles. */
internal class UnlockPictureAuditPlan {
    enum class Decision { OFF, REUSED, SAVE }
    var remaining = 0
        private set
    var deadline = 0L
        private set
    private val sources = HashSet<Long>()

    fun arm(now: Long) {
        remaining = 5
        deadline = now + 600_000L
        sources.clear()
    }

    fun stop() { remaining = 0; deadline = 0L }

    fun take(source: Long, now: Long): Decision {
        if (remaining == 0 || now >= deadline) {
            stop()
            return Decision.OFF
        }
        remaining--
        return if (sources.add(source)) Decision.SAVE else Decision.REUSED
    }
}

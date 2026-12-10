package com.rohitvarma.gesturecontrol

/** Allow an observed transient overlay's last submitted frame to leave the display. */
internal class UnlockHomePictureQuiet {
    private var quietAfter = Long.MIN_VALUE
    fun observeObstruction(now: Long) { quietAfter = now + 300L }
    fun ready(now: Long): Boolean = now >= quietAfter
}

package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ActiveServiceOwnerTest {
    @Test
    fun delayedOldTeardownCannotDisconnectTheReplacement() {
        val owner = ActiveServiceOwner<Any>()
        val oldService = Any()
        val replacement = Any()
        owner.attach(oldService)
        owner.attach(replacement)

        assertFalse(owner.detach(oldService))
        assertSame(replacement, owner.current)
        assertTrue(owner.isCurrent(replacement))
    }

    @Test
    fun aQueuedGestureIsRejectedAfterItsAccessibilityServiceUnbinds() {
        val owner = ActiveServiceOwner<Any>()
        val service = Any()
        owner.attach(service)
        var performed = false
        val queuedGesture = { owner.runIfCurrent(service) { performed = true } }

        assertTrue(owner.detach(service))
        queuedGesture()

        assertFalse(performed)
        assertNull(owner.current)
    }

    @Test
    fun aLateMonitorConnectionCannotStealTheReplacementCallback() {
        val owner = ActiveServiceOwner<Any>()
        val oldService = Any()
        val replacement = Any()
        var monitorCallback: Any? = null
        owner.attach(oldService)
        val delayedOldConnection = {
            owner.runIfCurrent(oldService) { monitorCallback = oldService }
        }
        owner.detach(oldService)
        owner.attach(replacement)
        owner.runIfCurrent(replacement) { monitorCallback = replacement }

        delayedOldConnection()
        owner.detach(oldService)

        assertSame(replacement, monitorCallback)
        assertSame(replacement, owner.current)
    }

    @Test
    fun onlyTheCurrentServiceCanDeliverGesturesAcrossRepeatedRestarts() {
        val owner = ActiveServiceOwner<Any>()
        val instances = List(10) { Any() }
        val delivered = mutableListOf<Any>()
        instances.forEach(owner::attach)

        instances.forEach { service ->
            owner.runIfCurrent(service) { delivered += service }
        }

        assertTrue(delivered.size == 1)
        assertSame(instances.last(), delivered.single())
        assertTrue(owner.detach(instances.last()))
        assertFalse(owner.detach(instances.last()))
    }
}

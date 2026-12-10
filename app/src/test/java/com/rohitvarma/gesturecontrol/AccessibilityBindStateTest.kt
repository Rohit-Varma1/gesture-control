package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Test

class AccessibilityBindStateTest {
    private val component = "com.rohitvarma.gesturecontrol/com.rohitvarma.gesturecontrol.GestureOverlayService"

    // Shaped like `dumpsys accessibility` on the Fold (One UI, Android 17), 2026-10-28.
    private fun dump(bound: String, binding: String = "", crashed: String = "") = """
        User state[
             attributes:{id=0, touchExplorationEnabled=false}
             Bound services:{$bound}
             Enabled services:{{com.rohitvarma.gesturecontrol/com.rohitvarma.gesturecontrol.GestureOverlayService}, {com.rohitvarma.finder/com.rohitvarma.finder.FinderScreenService}}
             Binding services:{$binding}
             Crashed services:{$crashed}
    """.trimIndent()

    @Test
    fun readsBoundBindingCrashedAndNone() {
        val ours = "Service[label=Gesture Control edge handles, id=com.rohitvarma.gesturecontrol/.GestureOverlayService, isDefault=false]"
        val other = "Service[label=Finder screen access, id=com.rohitvarma.finder/.FinderScreenService, isDefault=false]"
        assertEquals(AccessibilityBindState.BOUND, accessibilityBindState(dump("$other, $ours"), component))
        assertEquals(AccessibilityBindState.UNBOUND, accessibilityBindState(dump(other), component))
        assertEquals(
            AccessibilityBindState.BINDING,
            accessibilityBindState(dump(other, binding = "ComponentInfo{$component}"), component),
        )
        assertEquals(
            AccessibilityBindState.CRASHED,
            accessibilityBindState(dump(other, crashed = "ComponentInfo{$component}"), component),
        )
        // Only the enabled list mentioning it is not being bound.
        assertEquals(AccessibilityBindState.UNBOUND, accessibilityBindState(dump(""), component))
    }
}

package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Test

class ThreeFingerSkippedAppsTest {
    @Test
    fun appsAreAddedAndRemovedAndSurviveReload() {
        val stored = mutableMapOf<String, Any>()
        val preferences = preferences(stored)
        assertEquals(emptySet<String>(), GestureControlPreferences.read(preferences).threeFingerSkippedApps)

        GestureControlPreferences.setThreeFingerSkipped(preferences, "com.carriez.flutter_hbb", true)
        GestureControlPreferences.setThreeFingerSkipped(preferences, "com.example.game", true)
        GestureControlPreferences.setThreeFingerSkipped(preferences, "com.example.game", false)

        assertEquals(setOf("com.carriez.flutter_hbb"), GestureControlPreferences.read(preferences(stored)).threeFingerSkippedApps)
    }

    private fun preferences(stored: MutableMap<String, Any>): SharedPreferences {
        val editor = Proxy.newProxyInstance(
            SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "putStringSet" -> { stored[args[0] as String] = (args[1] as Set<*>).toSet(); proxy }
                "apply" -> null
                else -> error("Unexpected preference edit: ${method.name}")
            }
        } as SharedPreferences.Editor
        return Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getInt", "getBoolean", "getString", "getStringSet", "getLong", "getFloat" -> stored[args[0]] ?: args[1]
                "contains" -> stored.containsKey(args[0])
                "edit" -> editor
                else -> error("Unexpected preference read: ${method.name}")
            }
        } as SharedPreferences
    }
}

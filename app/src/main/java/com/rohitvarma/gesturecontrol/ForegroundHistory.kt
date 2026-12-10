package com.rohitvarma.gesturecontrol

/**
 * The last few apps in front and when each came to the front, by the service's own reckoning.
 * "Double tap on apps too" asks what was in front at a double tap's first touch: by the time the
 * second tap is recognised, the first may already have opened an app from Home.
 *
 * A change is noted when Accessibility hears of it, which is when the new app's window appears,
 * so an app opened by a tap is noted a little after that tap, never before it.
 */
internal class ForegroundHistory(private val capacity: Int = 8) {
    private val changes = ArrayDeque<Pair<String?, Long>>()

    fun note(packageName: String?, atUptimeMillis: Long) {
        if (changes.lastOrNull()?.first == packageName) return
        changes.addLast(packageName to atUptimeMillis)
        while (changes.size > capacity) changes.removeFirst()
    }

    /** The app in front at [atUptimeMillis], or null when nothing was noted that early. */
    fun at(atUptimeMillis: Long): String? =
        changes.lastOrNull { it.second <= atUptimeMillis }?.first
}

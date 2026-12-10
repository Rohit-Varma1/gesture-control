package com.rohitvarma.gesturecontrol

/** Main-thread ownership of handles temporarily detached to deliver a tap underneath. */
internal class TapReplayOwnership {
    class Attempt internal constructor(val id: Long)

    private val owners = mutableMapOf<HandleId, Attempt>()
    private var nextId = 0L

    operator fun contains(handleId: HandleId): Boolean = handleId in owners

    fun begin(handleId: HandleId): Attempt? {
        if (handleId in owners) return null
        return Attempt(++nextId).also { owners[handleId] = it }
    }

    fun isCurrent(handleId: HandleId, attempt: Attempt): Boolean =
        owners[handleId] === attempt

    fun finish(handleId: HandleId, attempt: Attempt): Boolean {
        if (!isCurrent(handleId, attempt)) return false
        owners.remove(handleId)
        return true
    }

    fun abandon(handleId: HandleId) {
        owners.remove(handleId)
    }

    fun clear() {
        owners.clear()
    }
}

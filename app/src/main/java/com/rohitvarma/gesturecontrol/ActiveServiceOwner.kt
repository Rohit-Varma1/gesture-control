package com.rohitvarma.gesturecontrol

import java.lang.ref.WeakReference

/** A replacement service owns callbacks immediately; late teardown cannot revoke its ownership. */
internal class ActiveServiceOwner<T : Any> {
    @Volatile
    private var reference = WeakReference<T>(null)

    val current: T?
        get() = reference.get()

    fun attach(service: T) {
        reference = WeakReference(service)
    }

    fun isCurrent(service: T): Boolean = current === service

    fun detach(service: T): Boolean {
        if (!isCurrent(service)) return false
        reference.clear()
        return true
    }

    fun runIfCurrent(service: T, action: () -> Unit) {
        if (isCurrent(service)) action()
    }
}

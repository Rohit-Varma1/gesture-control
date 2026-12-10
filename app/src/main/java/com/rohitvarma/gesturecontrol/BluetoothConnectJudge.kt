package com.rohitvarma.gesturecontrol

/**
 * Decides when a tap in Quick Controls' Bluetooth list is done, from the helper's reads of the
 * audio devices. For an audio device the tap means "play through it", so it is done only once the
 * device is the active audio device; a read that fails or comes back empty (the helper's answer
 * when its own read fails) proves nothing and is never taken as "not audio".
 */
internal class BluetoothConnectJudge(device: PairedBluetoothDevice) {
    private val members = device.members.toSet()
    var audio = device.supportsA2dp || device.leAudio
        private set
    var connected = false
        private set
    var active = false
        private set
    private var readOnce = false

    /** Takes one read; true when there is nothing more to wait for. */
    fun read(lines: Array<String>?): Boolean {
        if (lines.isNullOrEmpty()) return false
        readOnce = true
        val mine = parseAudioOutputDevices(lines).filter { it.address in members }
        if (mine.isNotEmpty()) audio = true
        connected = mine.any { it.connected }
        active = mine.any { it.active }
        return !audio || active
    }

    /** A device that is not an audio output (a watch) has no route to check: the helper's answer. */
    fun done(accepted: Boolean): Boolean = if (audio) active else accepted && readOnce

    /**
     * Whether the list may go back to the controls by itself: done, and this device itself read as
     * connected. A watch's tick is the helper's answer to the ask, which proves nothing about the
     * watch (a read with only other, disconnected earbuds in it gives it), so it never closes the list.
     */
    fun closesList(accepted: Boolean): Boolean = done(accepted) && connected

    /** Connected, but Android kept the sound on another output. */
    val soundElsewhere: Boolean get() = audio && connected && !active
}

/** Without the helper the app can neither read nor set where sound plays: never a tick. */
internal enum class DirectConnectOutcome { UNCONFIRMED, FAILED }

internal fun directConnectOutcome(connected: Boolean): DirectConnectOutcome =
    if (connected) DirectConnectOutcome.UNCONFIRMED else DirectConnectOutcome.FAILED

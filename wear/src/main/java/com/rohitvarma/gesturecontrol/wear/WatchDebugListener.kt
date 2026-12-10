package com.rohitvarma.gesturecontrol.wear

import android.content.Intent
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService

/** Messages from Quick Controls' Watch tile on the phone: start or stop watch debugging, or open pairing. */
class WatchDebugListener : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        when (event.path) {
            WatchDebug.START -> startForegroundService(
                Intent(this, WatchDebugService::class.java)
                    .setAction(WatchDebug.START)
                    .putExtra(WatchDebug.EXTRA_NODE, event.sourceNodeId),
            )
            WatchDebug.STOP -> startService(Intent(this, WatchDebugService::class.java).setAction(WatchDebug.STOP))
            WatchDebug.PAIR -> WatchPairing.open(this, event.sourceNodeId)
        }
    }
}

internal object WatchDebug {
    const val START = "/gc/watch-debug/start"
    const val STOP = "/gc/watch-debug/stop"
    const val PAIR = "/gc/watch-debug/pair"
    const val ADDRESS = "/gc/watch-debug/address"
    const val EXTRA_NODE = "node"
}

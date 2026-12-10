package com.rohitvarma.gesturecontrol

import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService

/**
 * Hears the watch helper whenever it says where it is, not only while the Watch tile is asking:
 * after the watch leaves Wi-Fi and comes back, its debugging port changes and the helper says so
 * by itself, and Quick Controls moves its relay to the new port ([WatchHelper.onAddress]).
 */
class WatchAddressListener : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        if (event.path == WatchHelper.ADDRESS) WatchHelper.heard(String(event.data))
    }
}

package com.rohitvarma.gesturecontrol;

// Told by the Watch relay (in the quick_control helper) when the watch stops or starts trusting
// the Mac's adb key again: "refused:<times>:<since epoch ms>:<watch host>" or "trusted".
oneway interface IWatchRelayListener {
    void onWatchTrust(String state);
}

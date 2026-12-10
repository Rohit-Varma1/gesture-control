package com.rohitvarma.gesturecontrol;

import com.rohitvarma.gesturecontrol.ISmallScreenListener;
import com.rohitvarma.gesturecontrol.IWatchRelayListener;

import android.os.Bundle;
import android.os.ParcelFileDescriptor;

interface IPrivilegedControlService {
    void destroy() = 16777114;

    boolean isWifiEnabled() = 1;
    boolean setWifiEnabled(boolean enabled) = 2;
    boolean isBluetoothEnabled() = 3;
    boolean setBluetoothEnabled(boolean enabled) = 4;
    boolean isHotspotEnabled() = 5;
    boolean setHotspotEnabled(boolean enabled) = 6;
    boolean setRingerMode(int mode) = 7;
    String getRightBackGestureInsetScale() = 8;
    boolean setRightBackGestureInsetScale(String value) = 9;
    boolean clearRightBackGestureInsetScale() = 10;
    String getLeftBackGestureInsetScale() = 11;
    boolean setLeftBackGestureInsetScale(String value) = 12;
    boolean clearLeftBackGestureInsetScale() = 13;
    String[] getRecentTasks(int maxCount) = 14;
    boolean moveRecentTaskToFront(int taskId) = 15;
    boolean setBrightness(int value) = 16;
    boolean setTemporaryBrightness(int value) = 17;
    int getBrightnessPercentage() = 18;
    boolean restartAccessibilityService(String flattenedComponent) = 19;
    byte[] getRecentTaskThumbnail(int taskId, int maxWidth, int maxHeight) = 20;
    String[] getAppShortcuts() = 21;
    byte[] getAppShortcutIcon(String packageName, String shortcutId, int maxSize) = 22;
    boolean launchAppShortcut(String packageName, String shortcutId) = 23;
    boolean removeRecentTask(int taskId) = 24;
    boolean forceStopPackage(String packageName) = 25;
    String getTopResumedPackageName() = 26;
    boolean setStreamVolume(int streamType, int index) = 27;
    int getWirelessAdbPort() = 28;
    boolean launchRecentTaskInFloatingWindow(int taskId, int left, int top, int right, int bottom) = 29;
    boolean allowGestureControlAppBubbles(String channelId) = 30;
    boolean launchRecentTaskInSplitScreen(int taskId) = 31;
    boolean launchAppInFloatingWindow(String packageName, int left, int top, int right, int bottom) = 32;
    boolean setDoNotDisturbEnabled(boolean enabled) = 33;
    // Active media session tokens under "tokens", the playing session first.
    Bundle getActiveMediaSessions() = 34;
    // One "name<TAB>batteryPercent<TAB>majorDeviceClass" line per connected Bluetooth device.
    String[] getBluetoothBatteryLevels() = 35;
    boolean showMediaOutputSwitcher(String packageName) = 36;
    // One "address<TAB>name<TAB>connected<TAB>active<TAB>batteryPercent" line per paired audio device.
    String[] getAudioOutputDevices() = 37;
    // Plays media on this paired device, connecting it first if needed; empty means the phone.
    boolean setActiveAudioDevice(String address) = 38;
    // One "packageName<TAB>uid<TAB>activeSinceElapsedRealtime" line per running foreground service.
    String[] getActiveApps() = 39;
    // Stops an app and its services but keeps its alarms and jobs, like Android's Active apps.
    boolean stopApp(String packageName) = 40;
    // Turns Battery Saver (Android's low power mode) on or off, as its Quick Settings tile does.
    boolean setBatterySaverEnabled(boolean enabled) = 41;
    // Opens an app in split screen beside the current app, creating its task behind if needed.
    boolean launchAppInSplitScreen(String packageName) = 42;
    // Copies a content URI to the clipboard as the shell, asking SystemUI not to show its
    // clipboard preview (it honours that only for clips from the shell).
    boolean setClipQuietly(String label, String mimeType, String uri) = 43;
    // A recent task's whole screen, uncropped and quick to encode, for Visual Recents' launch flight.
    byte[] getRecentTaskScreen(int taskId, int maxWidth, int maxHeight) = 44;
    // Removes every recent task, as the Clear all button in Android's own Recents does.
    boolean removeAllRecentTasks() = 45;
    // SurfaceFlinger's refresh rate overlay (Developer options' "Show refresh rate").
    boolean isRefreshRateOverlayShown() = 46;
    // Shows or hides it; false when this Android's call couldn't be confirmed (the caller then
    // opens the switch in Developer options instead).
    boolean setRefreshRateOverlay(boolean enabled) = 47;
    // The Home screen's still wallpaper as Android draws it, read as the shell (which may read
    // wallpapers); null when Home shows a live wallpaper. For Dock background.
    ParcelFileDescriptor getHomeWallpaper() = 48;
    // Makes a live wallpaper the Home wallpaper only; the lock screen keeps its own.
    boolean setHomeLiveWallpaper(String flattenedComponent) = 49;
    // Installs an update from the APK behind the descriptor as the shell (`cmd package install
    // -r`), compiled with the speed filter where Android accepts it. Returns null on success, or
    // what went wrong. With reopenUpdates set, opens Gesture Control's Updates screen afterwards
    // (used when Gesture Control updates itself, which ends the app's own process).
    String installPackage(in ParcelFileDescriptor apk, long sizeBytes, boolean reopenUpdates) = 50;
    // Starts the shell's screenrecord (no sound, no time limit) into this .mp4 under Movies;
    // false when one is already running or it didn't start.
    boolean startScreenRecording(String path) = 51;
    // Stops it and lets it finish the file; the file's path, or null when nothing was recording.
    String stopScreenRecording() = 52;
    // When the running recording started (SystemClock.elapsedRealtime), or 0 when none is.
    long getScreenRecordingStartedAt() = 53;
    // Starts a scan and lists Wi-Fi networks, one "ssid<TAB>bars0to4<TAB>open|owe|secured<TAB>
    // savedNetworkId or -1<TAB>connected 1|0" line each, the connected one included even when
    // the last scan missed it.
    String[] getWifiNetworks() = 54;
    // Joins a saved network by its id, as tapping it in Android's Wi-Fi list does.
    boolean connectSavedWifiNetwork(int networkId) = 55;
    // Joins an open (or OWE) network that isn't saved.
    boolean connectOpenWifiNetwork(String ssid, boolean owe) = 56;
    // Developer options' "Pointer location" (Settings.System pointer_location).
    boolean isPointerLocationShown() = 57;
    boolean setPointerLocationShown(boolean shown) = 58;
    // Debuggable devices (a watch after `adb tcpip 5555`) on the phone's hotspot and Wi-Fi: one
    // "ip<TAB>interface" line each for a neighbour answering on port 5555.
    String[] findWatchDebugTargets() = 59;
    // Passes connections to listenPort on every address of the phone through to host:port,
    // so a Mac that reaches the phone (over Tailscale) reaches the watch. Replaces any relay
    // already on listenPort.
    boolean startWatchRelay(String host, int port, int listenPort) = 60;
    void stopWatchRelays() = 61;
    // One "listenPort<TAB>host:port" line per running relay.
    String[] getWatchRelays() = 62;
    // Android's screen timeout (Settings.System screen_off_timeout) in milliseconds; any value,
    // not only Settings' choices up to 30 minutes. Integer.MAX_VALUE is "never".
    boolean setScreenOffTimeout(int millis) = 63;
    // A long screenshot of the app in front, written as raw rows (LongScreenshotRaw) into picture. request carries the
    // screen as it was ("screen", a HardwareBuffer taken before anything was drawn over it),
    // "maxHeight" in pixels and "chrome" (Chrome is captured through its DevTools socket). The
    // answer has "engine" (scroll, chrome or none), "height", "tiles", "millis" and, when
    // nothing was written, "error". Blocks until the picture is written.
    Bundle captureLongScreenshot(in Bundle request, in ParcelFileDescriptor picture) = 64;
    // Ends the long screenshot in progress with what it has so far.
    void stopLongScreenshot() = 65;
    // The Wi-Fi network the phone is on (its SSID), or "" when it is on none. Starts no scan.
    String getConnectedWifiName() = 66;
    // Whom the Watch relay tells when the watch turns the Mac away (see IWatchRelayListener);
    // null stops telling. Replaces the one set before.
    void setWatchRelayListener(IWatchRelayListener listener) = 67;
    // The Watch relay's last trust report: "", "refused:..." or "trusted".
    String getWatchRelayTrust() = 68;
    // Lets Gesture Control capture the screen without Android asking each time (app op PROJECT_MEDIA,
    // the switch Android's own permission screen reads); Quick Controls' Record tile on Oppo phones.
    boolean allowScreenCaptureWithoutAsking() = 69;
    // The "Enabled services", "Binding services" and "Crashed services" lines of
    // `dumpsys accessibility`, plus a "Running packages:{a, b}" line naming which of these
    // packages have a process running, for keeping Rohit's other apps' services connected.
    String getAccessibilityServiceStates(in String[] packages) = 70;
    // Switches an Accessibility service off and on, staying off until Android drops its crashed
    // mark (1 to 4 s); a quick switch can leave it connected but still marked crashed.
    boolean restartAccessibilityServiceClearingCrash(String flattenedComponent) = 71;
    // Small screen (Samsung-style one-handed mode): takes hold of Android's one-handed screen layer
    // (DisplayAreaOrganizer, FEATURE_ONE_HANDED) for as long as the listener lives. The answer has
    // "error" when it could not, else "leashes" (the layer's pieces to move, as SurfaceControls),
    // "names" (their names), "kept" (the piece left at full size because Gesture Control's own
    // windows are in it), "width" and "height". giveBackAfterMillis > 0 gives the screen back by
    // itself after that long (for tests). Nothing is moved until a transform is set.
    Bundle startSmallScreen(ISmallScreenListener listener, long giveBackAfterMillis) = 72;
    // Moves the held pieces: scaled by scale about the screen's top-left corner, then placed at
    // x, y. Used when the app cannot move them itself.
    oneway void setSmallScreenTransform(float scale, float x, float y) = 73;
    // Puts the screen back at full size and lets go of the layer, if it is still held for the start that answered
    // with this hold (the answer's "hold"); a stop for an earlier start is ignored.
    void stopSmallScreen(long hold) = 74;
    // One line for the log and test hooks.
    String getSmallScreenState() = 75;
    // Small screen takes over the swipe down on the bottom bar: with toGestureControl, Pixel's own One-handed mode
    // and its swipe for notifications are switched off if on, and the keys switched off come back ("a,b"); without,
    // the keys in restore (only those two) are switched back on, and the ones switched on come back.
    String handOverOneHandedSwipe(boolean toGestureControl, String restore) = 76;
    // Explicit screen for Dock background: 1 normally, Samsung 5 inner/main or 17 cover.
    // A negative result means the screen could not be determined; do not change wallpaper.
    int getHomeWallpaperWhich() = 77;
    ParcelFileDescriptor getHomeWallpaperForScreen(int which) = 78;
    boolean setHomeLiveWallpaperForScreen(String flattenedComponent, int which) = 79;
    // Samsung's own photo dim strength, read before replacing its image wallpaper; zero elsewhere.
    float getHomeWallpaperDarkModeDim(int which) = 80;
    // As startScreenRecording, and with showTouches Android's own "Show taps" (Settings.System
    // show_touches) is on for the recording only: its earlier value, unset included, comes back
    // when the recording ends, also after the helper was replaced or restarted mid-recording.
    boolean startScreenRecordingShowingTouches(String path, boolean showTouches) = 81;
    // Whether the running recording has Show taps on (false when asked for but it could not be switched on).
    boolean isScreenRecordingShowingTouches() = 82;
    // Oppo, whose recorder is the app's own screen capture: holds Show taps on until released or until
    // the client binder dies (the app ended), then puts its earlier value back. Whether it is on.
    boolean holdShowTouches(IBinder client) = 83;
    void releaseShowTouches() = 84;
    // Lets go of one holder's hold only; Show taps goes back when no holder is left.
    void releaseShowTouchesHeldBy(IBinder client) = 85;
    // Oppo: Android's screen-share protection (Settings.Global
    // disable_screen_share_protections_for_apps_and_notifications = 1) held off for a recording, so
    // ColorOS's protected apps (Gmail, Photos, banks) are not black in it. Taken before Android hands
    // over the capture (it is read when the capture starts); its earlier value, unset included, comes
    // back when the last holder lets go, its app dies, or through the next helper. Whether it is off.
    boolean holdScreenShareProtectionOff(IBinder client) = 86;
    void releaseScreenShareProtectionHeldBy(IBinder client) = 87;
    // Visual Recents' app menu: an app's two App info switches, as
    // "allowlist (user|system|none)<TAB>RUN_ANY_IN_BACKGROUND mode<TAB>AUTO_REVOKE_PERMISSIONS_IF_UNUSED mode";
    // null when it could not be read.
    String getAppBackgroundState(String packageName) = 88;
    // App info's "Allow background usage": Unrestricted (on Android's battery allowlist) or Optimized (off it);
    // both switch background use back on, so a Restricted app becomes Optimized.
    boolean setAppBatteryUnrestricted(String packageName, boolean unrestricted) = 89;
    // App info's "Manage app if unused"; switching it off also wakes an app Android had already put away.
    boolean setAppManagedIfUnused(String packageName, boolean managed) = 90;
}

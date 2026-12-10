package com.rohitvarma.gesturecontrol;

import com.rohitvarma.gesturecontrol.IThreeFingerGestureCallback;

interface IThreeFingerMonitorService {
    void destroy() = 16777114;

    boolean startMonitoring(IThreeFingerGestureCallback callback) = 1;
    void stopMonitoring() = 2;
    boolean isMonitoring() = 3;
    String getTopResumedPackageName() = 4;
    boolean performSystemActionFallback(int action) = 5;
    void setDisplayRotation(int rotation) = 6;
    void setLandscapeHomeDiagnosticsEnabled(boolean enabled) = 7;
    String getLandscapeHomeMonitorStatus() = 8;
    void setKeyboardEdgeSwipeConfig(long sessionId, int rotation, float widthDp,
            float heightDp, float topDp, float bottomDp) = 9;
    String getKeyboardEdgeSwipeMonitorStatus() = 11;
    boolean isKeyboardEdgeSwipeActive(long sessionId, long detectedAtElapsedMillis) = 12;
    String cancelKeyboardEdgeTouch(long sessionId, long detectedAtElapsedMillis,
            int inputMethodUid, int displayId, float x, float y) = 13;
    void setKeyboardEdgeCancelTarget(long sessionId, int inputMethodUid, int displayId,
            float x, float y) = 14;
    String pressKeyboardKey(long pressId, int displayId, float x, float y, float keyboardTop,
            float leftHandlesEnd, float rightHandlesStart, int inputMethodUid) = 15;
    String releaseKeyboardKey(long pressId, boolean commit) = 16;
    String tapKeyboardKey(int inputMethodUid, int displayId, float x, float y) = 17;
    String warmKeyboardKeyPresser() = 18;
    void setKeyboardShown(boolean shown) = 19;
    // Keyboard light: report fingers landing below keyboardTop (a fraction of the screen's height).
    void setKeyboardTouchReport(boolean on, float keyboardTop) = 20;
    // Hold a key for an emoji: Gboard drops the finger holding a key (an extra press and its cancel).
    String dropKeyboardTouch(int displayId, float x, float y) = 21;
    // Double tap to lock on an app's icon: if an app's task now lies above Home (that tap opened
    // it), starts the home activity as the shell, so Home is there behind the lock screen. Says
    // what it found and did.
    String bringHomeBackIfCovered() = 22;
    // Small screen: report a swipe down on the bottom bar (onBottomEdgeSwipeDown) while on. Sizes in screen-height
    // fractions: where it may start, the bar it must reach, the slop before its direction is judged; and width/height.
    void setBottomEdgeSwipeReport(boolean on, float startBand, float barBand, float slop, float widthOverHeight) = 23;
    oneway void setHomeTapContextReporting(boolean enabled, boolean homeLikely) = 24;
    // Read-only diagnostic, including a live focused-task query; never locks or changes tasks.
    String getHomeTapContextStatus() = 25;
    // Pixel icon lock: restore Home, then check for the same app's delayed launch while asleep.
    String settleHomeAfterIconLock(long requestedAtElapsedMillis) = 26;
    oneway void cancelHomeRestoreOnWake() = 27;
    // Pixel's Recents gesture, watched (test): report one finger that came up off the bottom bar at least minRise and
    // rests (onBottomEdgeRiseHeld), and its lift (onBottomEdgeRiseEnded). Screen-height fractions; nothing is taken.
    void setBottomEdgeRiseReport(boolean on, float barBand, float minRise, float widthOverHeight) = 28;
    // The pill's looks: report a finger that lands on the bottom bar (below barTop, a fraction of the screen's
    // height), each of its moves and its lift (onBottomBarTouch). Nothing is judged or taken.
    void setBottomBarTouchReport(boolean on, float barTop) = 29;
    // Pixel's own gesture pill: hide it (status bar disable flag "home", which the launcher answers by hiding its handle; gestures keep working) or bring it back. True when the command ran.
    boolean setHomeHandleHidden(boolean hidden) = 30;
    // Circle to Search while the Pixel's own pill is hidden: a long press of the Home key, as `input keyevent --longpress KEYCODE_HOME` sends it.
    void sendHomeLongPress() = 31;
    String getThemeCustomization() = 32;
    boolean setThemeCustomization(String json) = 33;
    // Samsung Fold, "Keep Home on the cover screen": called when the screen went off. Wakes the phone
    // only if Android says it just slept because it was folded, it is not locked (keyguardLocked, read
    // by the app: the helper has no application to ask with) and Home is the task on top (Samsung
    // carries apps over to the cover itself, but sleeps on Home). Says what it found.
    String wakeHomeAfterFold(boolean keyguardLocked) = 34;
    // Same switch, the quick way: the helper listens for Android's own fold state (as the shell) and, when the
    // phone closes, watches for the sleep that follows and wakes Home within milliseconds, before Android's
    // screen-off notice reaches the app. Says whether it could listen.
    String setFoldKeepHome(boolean enabled) = 35;
    String getFoldKeepHomeStatus() = 36;
    // Fullscreen landscape Home: how much of the screen's short side, from the bottom edge, a flick may start in
    // (Android's own bar-reveal strip, worked out by the app). The helper keeps it between 2.5% and 8%.
    void setLandscapeHomeStartBand(float fraction) = 37;
}

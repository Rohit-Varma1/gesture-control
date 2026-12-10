package com.rohitvarma.gesturecontrol;

interface IThreeFingerGestureCallback {
    void onThreeFingerSwipeDown();
    void onThreeFingerContact();
    void onThreeFingerRelease();
    // sinceFirstTapMillis: from the first tap's touch-down to the second tap's lift.
    void onSingleFingerDoubleTap(float screenX, float screenY, long sinceFirstTapMillis);
    void onExtremeEdgePalmSwipe(
        boolean fromLeft,
        float startScreenX,
        float startScreenY,
        float endScreenX,
        float endScreenY,
        long elapsedMillis
    );
    void onLandscapeHomeSwipeStarted(long gestureId, int rotation);
    void onLandscapeHomeSwipeUp(long gestureId, int rotation);
    oneway void onLandscapeHomeDiagnostic(long gestureId, int rotation, String details);
    oneway void onSingleFingerLine(float startScreenX, float startScreenY, float endScreenX,
            float endScreenY, float minScreenX, float maxScreenX, float minScreenY,
            float maxScreenY, long elapsedMillis);
    oneway void onSingleFingerLineMoving(float startScreenX, float startScreenY, float endScreenX,
            float endScreenY, float minScreenX, float maxScreenX, float minScreenY,
            float maxScreenY, long elapsedMillis);
    oneway void onSingleFingerLineStill(float startScreenX, float startScreenY, float endScreenX,
            float endScreenY, float minScreenX, float maxScreenX, float minScreenY,
            float maxScreenY, long elapsedMillis, long stillMillis, long strokeId);
    oneway void onKeyboardEdgeSwipe(long sessionId, long detectedAtElapsedMillis,
            boolean fromLeft, long elapsedMillis);
    // Keyboard light and theme: a finger landed on the keyboard (screen fractions) or lifted (slot -1: all), only
    // while asked for.
    oneway void onKeyboardTouch(int slot, float screenX, float screenY, boolean down);
    // Keyboard theme: a finger on the keyboard moved about 7 px since last told (screen fractions).
    oneway void onKeyboardTouchMove(int slot, float screenX, float screenY);
    // Small screen: one finger landed on the bottom bar and moved down (screen fractions; lowestY is the lowest
    // point reached), only while asked for with setBottomEdgeSwipeReport.
    oneway void onBottomEdgeSwipeDown(float startScreenX, float startScreenY, float lowestScreenY, long elapsedMillis);
    // Synchronous: retains the raw reader's priority for the short OPPO lock request.
    void onHomeDoubleTapWithContext(float screenX, float screenY, long sinceFirstTapMillis,
            int homeAtFirstDown, long recognizedAtUptimeMillis, long previewId);
    // Synchronous, ordered on the raw reader: prepare/cancel the visual response, never lock.
    void onHomeDoubleTapPreview(long previewId, boolean start, float screenX, float screenY,
            long downAtElapsedMillis);
    // Pixel only, after a HOME task read: reject shade/IME/keyguard/panels at the first DOWN.
    // No nodes, drawing, lock or input consumption; completion is included in before-first-UP proof.
    int getPixelHomeTapStartContext();
    // Pixel's Recents gesture, watched: the finger came up off the bottom bar and rests; then its lift
    // (flungOn: it sped up again after the pause, which the launcher takes Home).
    oneway void onBottomEdgeRiseHeld(float startScreenX, float startScreenY, float screenX, float screenY, long elapsedMillis);
    oneway void onBottomEdgeRiseEnded(float screenX, float screenY, boolean flungOn, long liftedAt);
    // The pill's looks: the one finger that landed on the bottom bar (screen fractions). phase 0 down, 1 moved, 2 lifted.
    oneway void onBottomBarTouch(int phase, float screenX, float screenY);
    // Pixel's Recents gesture: launcher settled into Recents (1) or finished resetting out of Recents (2).
    oneway void onRecentsLauncherEvent(int eventType, long atUptimeMillis);
}

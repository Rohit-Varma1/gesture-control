package com.rohitvarma.gesturecontrol;

// The app's side of Small screen. The helper watches this binder: when the app's process dies it
// gives the screen back at full size by itself.
interface ISmallScreenListener {
    // The helper gave the screen back without being asked (the layer was taken away, the screen
    // changed shape, or the test time limit ran out). reason is for the log.
    oneway void onSmallScreenEnded(String reason);
}

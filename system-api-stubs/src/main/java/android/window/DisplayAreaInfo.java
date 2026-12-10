package android.window;

import android.content.res.Configuration;

/**
 * Compile-time stub of the hidden framework class; the phone's own class is used at run time.
 * Fields are set in a constructor so javac never folds them into constants.
 */
public final class DisplayAreaInfo {
    public final WindowContainerToken token;
    public final Configuration configuration;
    public final int displayId;
    public final int featureId;

    private DisplayAreaInfo() {
        token = null;
        configuration = null;
        displayId = -1;
        featureId = -1;
    }
}

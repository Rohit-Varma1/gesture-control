package android.window;

import android.view.SurfaceControl;

import java.util.List;
import java.util.concurrent.Executor;

/**
 * Compile-time stub of the hidden framework class (a TestApi since Android 12); the phone's own
 * class is used at run time. Registering needs MANAGE_ACTIVITY_TASKS, which the shell holds.
 */
public class DisplayAreaOrganizer extends WindowOrganizer {
    /** Pixel's one-handed mode moves the areas of this feature. */
    public static final int FEATURE_ONE_HANDED = 3;

    public DisplayAreaOrganizer(Executor executor) {
    }

    public List<DisplayAreaAppearedInfo> registerOrganizer(int displayAreaFeature) {
        throw new UnsupportedOperationException("stub");
    }

    public void unregisterOrganizer() {
        throw new UnsupportedOperationException("stub");
    }

    public void onDisplayAreaAppeared(DisplayAreaInfo displayAreaInfo, SurfaceControl leash) {
    }

    public void onDisplayAreaVanished(DisplayAreaInfo displayAreaInfo) {
    }

    public void onDisplayAreaInfoChanged(DisplayAreaInfo displayAreaInfo) {
    }
}

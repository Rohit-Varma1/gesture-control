package android.view;

import android.graphics.Rect;
import java.util.ArrayList;

/** Compile-only surface for the hidden ScrollCaptureResponse. */
public class ScrollCaptureResponse {
    public boolean isConnected() { throw new RuntimeException("stub!"); }
    public IScrollCaptureConnection getConnection() { throw new RuntimeException("stub!"); }
    public Rect getBoundsInWindow() { throw new RuntimeException("stub!"); }
    public Rect getWindowBounds() { throw new RuntimeException("stub!"); }
    public String getWindowTitle() { throw new RuntimeException("stub!"); }
    public String getPackageName() { throw new RuntimeException("stub!"); }
    public String getDescription() { throw new RuntimeException("stub!"); }
    public ArrayList<String> getMessages() { throw new RuntimeException("stub!"); }
    public void close() { throw new RuntimeException("stub!"); }
}

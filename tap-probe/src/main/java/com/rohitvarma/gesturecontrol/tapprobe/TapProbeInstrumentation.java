package com.rohitvarma.gesturecontrol.tapprobe;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.InputDevice;
import android.view.InputEvent;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Run only after permission to open this blank app and inject its test touches. */
public final class TapProbeInstrumentation extends Instrumentation {
    private static final String GESTURE_PACKAGE = "com.rohitvarma.gesturecontrol";
    private TapProbeActivity activity;
    private UiAutomation automation;
    private Method injectIntoFilter;
    private final StringBuilder report = new StringBuilder();
    private int failures;
    private boolean comparisonOnly;

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        comparisonOnly = arguments != null && "comparison".equals(arguments.getString("suite"));
        start();
    }
    @Override public void onStart() {
        Bundle result = new Bundle();
        int status = Activity.RESULT_CANCELED;
        try {
            automation = getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
            // The usual injectInputEvent method synchronizes window transactions before DOWN
            // and after UP, even in async mode; that would change the race under investigation.
            // Android's test-only filter entry point follows the accessibility input path.
            // Resolve before injecting anything; never silently fall back to a different path.
            injectIntoFilter = UiAutomation.class.getDeclaredMethod(
                    "injectInputEventToInputFilter", InputEvent.class);
            AccessibilityServiceInfo info = automation.getServiceInfo();
            info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
            automation.setServiceInfo(info);
            Intent intent = new Intent(getTargetContext(), TapProbeActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity = (TapProbeActivity) startActivitySync(intent);
            waitForIdleSync();
            SystemClock.sleep(1000);
            Rect pad = new Rect();
            runOnMainSync(() -> activity.getWindow().getDecorView().getGlobalVisibleRect(pad));
            if (pad.isEmpty()) throw new IllegalStateException("Test pad is not visible.");
            List<Rect> handles = readHandleBounds(pad.width());
            if (handles.isEmpty()) throw new IllegalStateException("No Gesture Control handle windows found; no input injected.");
            Point leftControl = new Point(pad.left + pad.width()*0.3f, pad.centerY(), '1');
            Point rightControl = new Point(pad.left + pad.width()*0.7f, pad.centerY(), '0');
            for (Rect handle : handles) {
                if (handle.contains((int)leftControl.x, (int)leftControl.y)
                        || handle.contains((int)rightControl.x, (int)rightControl.y)) {
                    throw new IllegalStateException("Control points overlap handles; no input injected.");
                }
            }
            phase(comparisonOnly ? "control-fast" : "control",
                    Arrays.asList(leftControl, rightControl), 12, comparisonOnly ? 85 : 240);
            if (failures != 0) throw new IllegalStateException("Direct control failed; stopping before edge tests.");
            List<Point> edgePoints = new ArrayList<>();
            int number = 0;
            for (Rect handle : handles) {
                float x = handle.exactCenterX();
                float y = handle.top + handle.height()*0.7f;
                if (!pad.contains((int)x, (int)y)) continue;
                Point point = new Point(x, y, x < pad.exactCenterX() ? '1' : '0');
                edgePoints.add(point);
                number++;
                if (!comparisonOnly) {
                    phase("handle-" + number + "-slow", Collections.singletonList(point), 8, 300);
                    phase("handle-" + number + "-fast", Collections.singletonList(point), 12, 85);
                }
            }
            if (edgePoints.isEmpty()) throw new IllegalStateException("No handle intersects the blank test pad.");
            if (comparisonOnly) {
                phase("repeat-edge-fast", Collections.singletonList(edgePoints.get(0)), 12, 85);
                Point left = null;
                Point right = null;
                for (Point point : edgePoints) {
                    if (point.value == '1' && left == null) left = point;
                    if (point.value == '0' && right == null) right = point;
                }
                if (left == null || right == null) throw new IllegalStateException("Both sides are required for 1010 comparison.");
                phase("left-right-fast", Arrays.asList(left, right), 24, 85);
            } else {
                phase("all-handles-fast", edgePoints, 24, 85);
            }
            result.putInt("failedPhases", failures);
            result.putString("stream", "\n" + report + "Receiver failures: " + failures + "\n");
            status = failures == 0 ? Activity.RESULT_OK : Activity.RESULT_CANCELED;
        } catch (Throwable error) {
            result.putString("stream", "\n" + report + "STOPPED: " + error + "\n");
            Log.e("GestureTapProbe", "Probe stopped", error);
        } finally {
            if (activity != null) runOnMainSync(() -> activity.finish());
            finish(status, result);
        }
    }

    private List<Rect> readHandleBounds(int screenWidth) {
        List<Rect> handles = new ArrayList<>();
        for (AccessibilityWindowInfo window : automation.getWindows()) {
            if (window.getType() != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue;
            AccessibilityNodeInfo root = window.getRoot();
            if (root == null || root.getPackageName() == null || !GESTURE_PACKAGE.contentEquals(root.getPackageName())) continue;
            Rect bounds = new Rect();
            window.getBoundsInScreen(bounds);
            // Handle windows are tall narrow strips. Exclude the full-screen feedback layer.
            if (bounds.width() > 0 && bounds.width() < screenWidth/4 && bounds.height() > 0) handles.add(bounds);
        }
        handles.sort(Comparator.comparingInt((Rect r) -> r.left).thenComparingInt(r -> r.top));
        return handles;
    }

    private void phase(String name, List<Point> points, int count, long startInterval) {
        runOnMainSync(() -> activity.reset(name));
        StringBuilder expected = new StringBuilder();
        for (int i=0; i<count; i++) {
            // Do not issue another event if a gesture unexpectedly opened another app or panel.
            ensureProbeFocused();
            Point point = points.get(i % points.size());
            expected.append(point.value);
            long down = SystemClock.uptimeMillis();
            inject(down, down, MotionEvent.ACTION_DOWN, point);
            SystemClock.sleep(30);
            inject(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, point);
            SystemClock.sleep(Math.max(0, startInterval - (SystemClock.uptimeMillis()-down)));
        }
        SystemClock.sleep(900);
        String[] received = new String[1];
        int[] cancels = new int[1];
        runOnMainSync(() -> { received[0] = activity.received(); cancels[0] = activity.cancels(); });
        boolean passed = expected.toString().equals(received[0]);
        if (!passed) failures++;
        String line = name + " expected=" + expected + " received=" + received[0]
                + " cancels=" + cancels[0] + " pass=" + passed;
        report.append(line).append('\n');
        Log.i("GestureTapProbe", line);
    }

    private void ensureProbeFocused() {
        AccessibilityNodeInfo root = automation.getRootInActiveWindow();
        if (root == null || root.getPackageName() == null || !getTargetContext().getPackageName().contentEquals(root.getPackageName())) {
            throw new IllegalStateException("Blank probe lost active window; stopped before next touch.");
        }
    }

    private void inject(long downTime, long time, int action, Point point) {
        MotionEvent.PointerProperties properties = new MotionEvent.PointerProperties();
        properties.id = 0;
        properties.toolType = MotionEvent.TOOL_TYPE_FINGER;
        MotionEvent.PointerCoords coordinates = new MotionEvent.PointerCoords();
        coordinates.x = point.x;
        coordinates.y = point.y;
        coordinates.pressure = action == MotionEvent.ACTION_UP ? 0 : 1;
        coordinates.size = 0.01f;
        MotionEvent event = MotionEvent.obtain(downTime, time, action, 1,
                new MotionEvent.PointerProperties[]{properties},
                new MotionEvent.PointerCoords[]{coordinates}, 0, 0, 1, 1, 0, 0,
                InputDevice.SOURCE_TOUCHSCREEN, 0);
        try {
            injectIntoFilter.invoke(automation, event);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Direct input-filter test injection failed.", error);
        } finally { event.recycle(); }
    }
    private static final class Point {
        final float x, y;
        final char value;
        Point(float x, float y, char value) { this.x=x; this.y=y; this.value=value; }
    }
}

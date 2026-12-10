package com.rohitvarma.gesturecontrol.tapprobe;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Bundle;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import java.util.HashSet;
import java.util.Set;

/** A blank receiver in a separate app: only test input is observed and nothing is persisted. */
public final class TapProbeActivity extends Activity {
    private Pad pad;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        pad = new Pad();
        setContentView(pad);
    }
    void reset(String phase) { pad.phase = phase; pad.received.setLength(0); pad.active.clear(); pad.cancels = 0; pad.invalidate(); }
    String received() { return pad.received.toString(); }
    int cancels() { return pad.cancels; }

    private final class Pad extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final StringBuilder received = new StringBuilder();
        private final Set<Integer> active = new HashSet<>();
        private String phase = "Waiting for test";
        private int cancels;
        Pad() { super(TapProbeActivity.this); setContentDescription("Blank tap delivery test pad"); }
        @Override protected void onDraw(Canvas canvas) {
            canvas.drawColor(Color.rgb(21, 24, 36));
            paint.setColor(Color.rgb(49, 42, 68));
            canvas.drawRect(0, 0, getWidth()/2f, getHeight(), paint);
            paint.setColor(Color.WHITE);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(20 * getResources().getDisplayMetrics().density);
            canvas.drawText("1", getWidth()/4f, getHeight()*0.45f, paint);
            canvas.drawText("0", getWidth()*0.75f, getHeight()*0.45f, paint);
            paint.setTextSize(14 * getResources().getDisplayMetrics().density);
            canvas.drawText(phase, getWidth()/2f, getHeight()*0.58f, paint);
            canvas.drawText("Received " + received.length() + " · cancelled " + cancels,
                    getWidth()/2f, getHeight()*0.64f, paint);
        }
        @Override public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            int index = event.getActionIndex();
            int pointer = event.getPointerId(index);
            if (action == MotionEvent.ACTION_DOWN) active.clear();
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
                active.add(pointer);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) {
                if (active.remove(pointer)) {
                    received.append(event.getX(index) < getWidth()/2f ? '1' : '0');
                    performClick();
                }
            } else if (action == MotionEvent.ACTION_CANCEL) {
                active.clear();
                cancels++;
            }
            if (action != MotionEvent.ACTION_MOVE) {
                Log.i("GestureTapProbe", "phase=" + phase + " receiverAction=" + action
                        + " device=" + event.getDeviceId() + " tool=" + event.getToolType(index)
                        + " eventTime=" + event.getEventTime() + " received=" + received.length()
                        + " cancelled=" + cancels);
            }
            invalidate();
            return true;
        }
        @Override public boolean performClick() { super.performClick(); return true; }
    }
}

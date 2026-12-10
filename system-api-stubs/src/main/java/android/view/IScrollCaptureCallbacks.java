package android.view;

import android.graphics.Rect;
import android.os.Binder;
import android.os.IBinder;
import android.os.IInterface;
import android.os.RemoteException;

/** Compile-only surface: the target app's answers during a scroll capture. */
public interface IScrollCaptureCallbacks extends IInterface {
    abstract class Stub extends Binder implements IScrollCaptureCallbacks {
        @Override public IBinder asBinder() { throw new RuntimeException("stub!"); }
    }

    void onCaptureStarted() throws RemoteException;
    void onImageRequestCompleted(int flags, Rect capturedArea) throws RemoteException;
    void onCaptureEnded() throws RemoteException;
}

package android.view;

import android.os.Binder;
import android.os.IBinder;
import android.os.IInterface;
import android.os.RemoteException;

/** Compile-only surface: the window manager's answer to a scroll capture request. */
public interface IScrollCaptureResponseListener extends IInterface {
    abstract class Stub extends Binder implements IScrollCaptureResponseListener {
        @Override public IBinder asBinder() { throw new RuntimeException("stub!"); }
    }

    void onScrollCaptureResponse(ScrollCaptureResponse response) throws RemoteException;
}

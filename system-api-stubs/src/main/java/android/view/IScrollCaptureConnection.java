package android.view;

import android.graphics.Rect;
import android.os.ICancellationSignal;
import android.os.IInterface;
import android.os.RemoteException;

/** Compile-only surface: drives a connected scroll capture in the target app. */
public interface IScrollCaptureConnection extends IInterface {
    ICancellationSignal startCapture(Surface surface, IScrollCaptureCallbacks callbacks) throws RemoteException;
    ICancellationSignal requestImage(Rect captureArea) throws RemoteException;
    ICancellationSignal endCapture() throws RemoteException;
    void close() throws RemoteException;
}

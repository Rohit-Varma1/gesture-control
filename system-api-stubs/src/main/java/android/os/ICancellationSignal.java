package android.os;

/** Compile-only surface for Android's hidden cancellation signal Binder. */
public interface ICancellationSignal extends IInterface {
    void cancel() throws RemoteException;
}

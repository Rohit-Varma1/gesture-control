/*
 * Copyright (C) 2020 The Android Open Source Project
 * Licensed under the Apache License, Version 2.0.
 */
package android.net;

import android.os.Binder;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.ResultReceiver;
import androidx.annotation.NonNull;

/** Compile-only surface for Android's hidden tethering Binder service. */
public interface ITetheringConnector extends IInterface {
    abstract class Stub extends Binder implements ITetheringConnector {
        public Stub() { throw new RuntimeException("stub!"); }
        public static ITetheringConnector asInterface(IBinder obj) {
            throw new RuntimeException("stub!");
        }
        @Override public IBinder asBinder() { throw new RuntimeException("stub!"); }
        @Override public boolean onTransact(
                int code, @NonNull Parcel data, Parcel reply, int flags
        ) throws RemoteException {
            throw new RuntimeException("stub!");
        }
    }

    void startTethering(
            TetheringRequestParcel request,
            String callerPkg,
            String callingAttributionTag,
            IIntResultListener receiver);
    void startTethering(
            TetheringRequestParcel request,
            String callerPkg,
            IIntResultListener receiver);
    void startTethering(
            int type,
            ResultReceiver receiver,
            boolean showProvisioningUi,
            String callerPkg);
    void startTethering(int type, ResultReceiver receiver, boolean showProvisioningUi);

    void stopTethering(
            int type,
            String callerPkg,
            String callingAttributionTag,
            IIntResultListener receiver);
    void stopTethering(int type, String callerPkg, IIntResultListener receiver);
    void stopTethering(int type);
}

/*
 * Copyright (C) 2020 The Android Open Source Project
 * Licensed under the Apache License, Version 2.0.
 */
package android.net;

import android.net.LinkAddress;
import android.net.wifi.SoftApConfiguration;

parcelable TetheringRequestParcel {
    int tetheringType;
    LinkAddress localIPv4Address;
    LinkAddress staticClientAddress;
    boolean exemptFromEntitlementCheck;
    boolean showProvisioningUi;
    int connectivityScope;
    SoftApConfiguration softApConfig;
    int uid;
    String packageName;
    String interfaceName;
}

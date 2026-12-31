package com.jmk.hud;

import android.bluetooth.BluetoothDevice;
import android.os.ParcelUuid;

import java.util.Locale;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */











public final class Apple {
    static final int APPLE_VENDOR_ID = 0x4c;
    static final String IAP2_UUID_PART = "deca-fade-deca-deaf";

    private Apple() {
    }

    public static boolean is(BluetoothDevice d) {
        if (d == null) {
            return false;
        }
        int vendor = -1;
        try {
            Object v = BluetoothDevice.class.getMethod("getVendor").invoke(d);
            if (v instanceof Integer) {
                vendor = ((Integer) v).intValue();
            }
        } catch (Throwable t) {

        }
        if (vendor == APPLE_VENDOR_ID) {
            return true;
        }
        if (vendor > 0) {
            return false;
        }
        try {
            ParcelUuid[] uuids = d.getUuids();
            if (uuids != null) {
                for (ParcelUuid u : uuids) {
                    if (u != null && u.toString().toLowerCase(Locale.US).indexOf(IAP2_UUID_PART) >= 0) {
                        return true;
                    }
                }
            }
        } catch (Throwable t) {

        }
        try {
            String n = d.getName();
            return n != null && (n.contains("iPhone") || n.contains("iPad"));
        } catch (Throwable t) {
            return false;
        }
    }
}

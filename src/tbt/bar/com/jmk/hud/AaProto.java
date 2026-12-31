package com.jmk.hud;

import java.lang.reflect.Method;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */















public final class AaProto {
    static final String P_AAC_OFF = "persist.gen5w.hud.aac.off";
    static final String P_RFCOMM_ON = "persist.gen5w.hud.rfcomm.on";
    static final String P_WVER_OFF = "persist.gen5w.hud.wver.off";

    static final int PROTO_15 = 15;

    interface Prop {
        String get(String key);
    }

    static volatile Prop prop;
    private static final Object LOCK = new Object();
    private static boolean aacLatched;
    private static boolean aacSessionOn;

    private AaProto() { }

    private static String readProp(String key) {
        Prop p = prop;
        if (p != null) {
            String v = p.get(key);
            return v == null ? "" : v.trim();
        }
        try {
            Method g = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class);
            String v = (String) g.invoke(null, key, "");
            return v == null ? "" : v.trim();
        } catch (Throwable t) {
            return "";
        }
    }

    static boolean isOff(String key) {
        return "1".equals(readProp(key));
    }

    static boolean isOn(String key) {
        return "1".equals(readProp(key));
    }





    public static int aacAllocVersion(int stockVersion) {
        try {
            boolean on = !isOff(P_AAC_OFF);
            synchronized (LOCK) {
                aacSessionOn = on;
                aacLatched = true;
            }
            if (on && stockVersion < PROTO_15) return PROTO_15;
            return stockVersion;
        } catch (Throwable t) {
            return stockVersion;
        }
    }






    public static int aacVersion(int stockVersion) {
        try {
            boolean on;
            synchronized (LOCK) {
                on = aacLatched && aacSessionOn;
            }
            if (on && stockVersion < PROTO_15) return PROTO_15;
            return stockVersion;
        } catch (Throwable t) {
            return stockVersion;
        }
    }







    public static int rfcommStatus(int stockStatus) {
        try {
            if (isOn(P_RFCOMM_ON) && stockStatus <= 2) return 3;
            return stockStatus;
        } catch (Throwable t) {
            return stockStatus;
        }
    }





    public static int wirelessVersion(int stockVersion) {
        try {
            if (!isOff(P_WVER_OFF) && stockVersion < PROTO_15) return PROTO_15;
            return stockVersion;
        } catch (Throwable t) {
            return stockVersion;
        }
    }


    static void reset() {
        synchronized (LOCK) {
            aacLatched = false;
            aacSessionOn = false;
        }
    }
}

package com.jmk.hud;

import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud 0.6.9 (AGPL-3.0, as this package; JMK's own code).
 * USB interface class exclusion filter for StartReceiver.leafiaNotPhone.
 *
 * Excludes non-phone USB classes: Mass Storage (0x08), Hub (0x09), and Wireless Controller (0xE0)
 * so external USB Wi-Fi/BT dongles do not trigger phone projection teardown on attach/detach.
 *
 * Off-switch: persist.gen5w.hud.usbe0.off=1 disables 0xE0 exclusion (keeps 0x08/0x09 only).
 */
public final class UsbFilter {
    static final String P_E0_OFF = "persist.gen5w.hud.usbe0.off";
    static final int CLASS_MASS_STORAGE = 0x08;
    static final int CLASS_HUB = 0x09;
    static final int CLASS_WIRELESS_CONTROLLER = 0xE0;

    interface Prop {
        String get(String key);
    }

    static volatile Prop prop;

    private UsbFilter() { }

    static boolean isE0Off() {
        return "1".equals(readProp(P_E0_OFF));
    }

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

    /** True when a single USB interface class is non-phone (0x08, 0x09, and 0xE0 unless switched off). */
    public static boolean isExcludedClass(int ifaceClass) {
        try {
            if (ifaceClass == CLASS_MASS_STORAGE || ifaceClass == CLASS_HUB) return true;
            if (ifaceClass == CLASS_WIRELESS_CONTROLLER) return !isE0Off();
            return false;
        } catch (Throwable t) {
            return ifaceClass == CLASS_MASS_STORAGE || ifaceClass == CLASS_HUB;
        }
    }

    /** Pure helper for JVM unit tests: true iff non-empty and every interface class is excluded. */
    static boolean isNotPhone(int[] ifaceClasses) {
        if (ifaceClasses == null || ifaceClasses.length == 0) return false;
        for (int i = 0; i < ifaceClasses.length; i++) {
            if (!isExcludedClass(ifaceClasses[i])) return false;
        }
        return true;
    }
}

package com.jmk.hud;

import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud 0.6.9 (AGPL-3.0, as this package; JMK's own code).
 * Packs distance and unit for NavigationCluster.updateTBTSubInfo2C(unit, dec, intPart, ...).
 *
 * The 2C integer distance field is 12-bit (max 4095). When unit is 0 (meters) and distance >= 1000m,
 * stock clamping at 4095 saturates distances >= 4,095m on the windshield HUD. Converting metric
 * distances >= 1000m to unit=1 (0.1 km units, rounded to tenths with carry) prevents saturation
 * while keeping < 1000m in meters and non-metric units untouched.
 *
 * Off-switch: persist.gen5w.hud.distkm.off=1 reverts to exact previous behavior.
 */
public final class HudDist {
    static final String P_OFF = "persist.gen5w.hud.distkm.off";
    static final int MAX_INT = 0xfff; // 4095

    interface Prop {
        String get(String key);
    }

    static volatile Prop prop;

    private HudDist() { }

    static boolean isOff() {
        return "1".equals(readProp(P_OFF));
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

    /**
     * Returns {unit, dec, intPart} for updateTBTSubInfo2C, or null when distance/unit is invalid.
     * Never throws.
     */
    public static int[] pack(float distance, int unit) {
        try {
            return pack(distance, unit, isOff());
        } catch (Throwable t) {
            return null;
        }
    }

    static int[] pack(float distance, int unit, boolean off) {
        if (Float.isNaN(distance) || Float.isInfinite(distance) || distance < 0.0f) return null;
        if (unit < 0 || unit > 4) return null;

        if (!off && unit == 0 && distance >= 1000.0f) {
            float km = distance / 1000.0f;
            if (km >= 4095.95f) return new int[] { 1, 9, MAX_INT };
            int tenths = (int) (km * 10.0f + 0.5f);
            int intPart = tenths / 10;
            int dec = tenths % 10;
            if (intPart > MAX_INT) {
                intPart = MAX_INT;
                dec = 9;
            }
            return new int[] { 1, dec, intPart };
        }

        int intPart = (int) distance;
        if (intPart > MAX_INT) intPart = MAX_INT;
        int dec = 0;
        if (unit == 1 || unit == 2) {
            dec = (int) ((distance - (float) intPart) * 10.0f + 0.5f);
            if (dec < 0) dec = 0;
            if (!off && dec >= 10) {
                if (intPart < MAX_INT) {
                    intPart++;
                    dec = 0;
                } else {
                    dec = 9;
                }
            } else if (dec > 9) {
                dec = 9;
            }
        }
        return new int[] { unit, dec, intPart };
    }
}

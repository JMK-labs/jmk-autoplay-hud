package com.jmk.hud;

import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud 0.6.9 (AGPL-3.0, as this package; JMK's own code).
 * Selective wireless Android Auto protocol helpers while preserving global ro.protocol.version=14
 * (BluetoothEndpoint >= 15 is intentionally untouched to protect V039 native BT pairing):
 *
 *  1. Wireless AAC-LC (serviceId 20 media / 21 guidance) across all 7 GalReceiver/GalConnectionSession
 *     lifecycle gates, latched at allocation time so mid-session property flips never cause null
 *     dereference or teardown leaks. Off-switch: persist.gen5w.hud.aac.off=1.
 *  2. WirelessExplorer.startRfcommNego single-pass guard: opt-in only (default OFF).
 *     Skipping initSession(2) on the main/handler thread leaves GalConnectionManager.mWirelessSession
 *     null so subsequent Binder-thread IPPActionListener.connectPP() calls hit Handler() without a
 *     Looper. Enable only via persist.gen5w.hud.rfcomm.on=1.
 *  3. WirelessExplorer.sendVersionRequestMessage v14 bug fix: selects the v15 builder branch
 *     (forward Major/Minor + 5 GHz channels) while global ro.protocol.version stays 14.
 *     Off-switch: persist.gen5w.hud.wver.off=1.
 */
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

    /**
     * Gate 3 (GalReceiver.init allocation of mAudioSinks_AAC[0..1]):
     * Latches whether AAC-LC is active for this session and returns >= 15 when active.
     */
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

    /**
     * Gates 1, 2, 4, 5, 6, 7 (init ch 20/21, media/guidance config, start register, doStop shutdown, destroy):
     * Follows the session state latched by aacAllocVersion so all 7 gates stay consistent.
     * Fails closed (returns stockVersion) if allocation never ran.
     */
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

    /**
     * WirelessExplorer.startRfcommNego: opt-in only (default OFF; persist.gen5w.hud.rfcomm.on=1).
     * When enabled and stock getGpmStatus(false) <= 2, returning 3 (> 2) skips initSession(2).
     * Default OFF preserves stock main/handler-thread initSession(2) so Binder-thread connectPP()
     * never constructs GpmNaviTBTManager -> Handler() without a Looper.
     */
    public static int rfcommStatus(int stockStatus) {
        try {
            if (isOn(P_RFCOMM_ON) && stockStatus <= 2) return 3;
            return stockStatus;
        } catch (Throwable t) {
            return stockStatus;
        }
    }

    /**
     * WirelessExplorer.sendVersionRequestMessage: upgrades stock v14 check to 15 so the forward
     * Major/Minor + 5 GHz channel list builder branch runs while global ro.protocol.version stays 14.
     */
    public static int wirelessVersion(int stockVersion) {
        try {
            if (!isOff(P_WVER_OFF) && stockVersion < PROTO_15) return PROTO_15;
            return stockVersion;
        } catch (Throwable t) {
            return stockVersion;
        }
    }

    /** Test seam */
    static void reset() {
        synchronized (LOCK) {
            aacLatched = false;
            aacSessionOn = false;
        }
    }
}

package com.jmk.hud;

import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;

/**
 * jmk-autoplay-hud (AGPL-3.0, as this package; JMK's own code). Guard of a stock crash of wireless Android Auto (PROCESS-FLOWS 6z.1).
 *
 * The stock Android Auto app keeps one entry per phone whose Bluetooth channel is open (WirelessExplorer.mALConnectedThread) and calls a phone "ready" when its entry is there.
 * The entry's mDevice_Registry is empty until the phone has answered the version request; setProjectionThread reads it without looking. A reconnect in that moment
 * (the Wi-Fi went and came back) ended the app with a null pointer.
 *
 * Asked at the head of connectWireless and before handleStartRequest answers the phone. True = the entry is there and its registry is empty: the stock method returns, nothing else.
 * No call of ours follows: when the phone answers, the stock itself reports it ready and connects. A phone that never answers stays unconnected, as a phone that is not ready.
 * Reads one map and one field: no lock, no Binder call, no wait, no Looper. Anything unexpected = false = the stock code as it is.
 * Off-switch: persist.gen5w.hud.aaready.off=1 (server flag hud_aaready=0).
 */
public final class AaReady {
    static final String P_OFF = "persist.gen5w.hud.aaready.off";

    interface Prop {
        String get(String key);
    }

    static volatile Prop prop;
    /** Test seam: the log lines instead of logcat. */
    static StringBuilder sink;

    private AaReady() { }

    /** explorer: the stock WirelessExplorer; addr: the phone the stock is about to connect. */
    public static boolean unanswered(Object explorer, String addr) {
        try {
            if (explorer == null || addr == null) return false;
            Object map = read(explorer, "mALConnectedThread");
            if (!(map instanceof Map)) return false;
            Object entry = ((Map<?, ?>) map).get(addr);
            if (entry == null || read(entry, "mDevice_Registry") != null) return false;   // no entry: the stock's own "no thread" answer
            if ("1".equals(readProp(P_OFF))) return false;   // asked last: a normal connection reads no property
            log("AaReady: the phone has not answered the version request yet: left to the stock's next step");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static Object read(Object o, String name) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    private static void log(String s) {
        try {
            if (sink != null) sink.append(s).append('\n'); else Log.i("JMKHUD", s);
        } catch (Throwable t) {
            // never worth a failure
        }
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
}

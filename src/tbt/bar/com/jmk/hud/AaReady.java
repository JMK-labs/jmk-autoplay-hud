package com.jmk.hud;

import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */











public final class AaReady {
    static final String P_OFF = "persist.gen5w.hud.aaready.off";

    interface Prop {
        String get(String key);
    }

    static volatile Prop prop;

    static StringBuilder sink;

    private AaReady() { }


    public static boolean unanswered(Object explorer, String addr) {
        try {
            if (explorer == null || addr == null) return false;
            Object map = read(explorer, "mALConnectedThread");
            if (!(map instanceof Map)) return false;
            Object entry = ((Map<?, ?>) map).get(addr);
            if (entry == null || read(entry, "mDevice_Registry") != null) return false;
            if ("1".equals(readProp(P_OFF))) return false;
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

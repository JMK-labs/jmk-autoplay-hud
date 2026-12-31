package com.jmk.hud;

import android.os.SystemClock;
import android.util.Log;
import java.lang.reflect.Field;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */












public final class AaNavLive {
    private static final String TAG = "JMKHUD";

    static final String PROP = "persist.gen5w.hud.aanav.on";

    static final long TEARDOWN_MS = 5000L;
    private static final long PROP_TTL_MS = 3000L;

    interface Env {
        long nowMs();
        String getProp(String key);
        void log(String line);
    }

    static volatile Env env = new Env() {
        public long nowMs() { return SystemClock.elapsedRealtime(); }
        public String getProp(String key) { return getSysProp(key); }
        public void log(String line) { Log.i(TAG, line); }
    };

    private static volatile long lastInactiveAt = Long.MIN_VALUE;
    private static volatile long propAt = Long.MIN_VALUE;
    private static volatile boolean propOn;
    private static volatile Class<?> cachedCls;
    private static volatile Field cachedField;

    private AaNavLive() { }

    static void resetForTest() {
        lastInactiveAt = Long.MIN_VALUE;
        propAt = Long.MIN_VALUE;
        propOn = false;
        cachedCls = null;
        cachedField = null;
    }

    private static boolean enabled(long now) {
        long at = propAt;
        if (at == Long.MIN_VALUE || now < at || now - at >= PROP_TTL_MS) {
            propOn = "1".equals(env.getProp(PROP));
            propAt = now;
        }
        return propOn;
    }


    public static void onStatus(int st) {
        try {
            if (st == 1 || st == 3) {
                lastInactiveAt = Long.MIN_VALUE;
            } else if (st == 0 || st == 2) {
                lastInactiveAt = env.nowMs();
            }
        } catch (Throwable t) {

        }
    }


    public static void onTurn(Object mgr, int event) {
        if (event <= 0 || event >= 0x20) return;
        promote(mgr, "turn", event);
    }


    public static void onDist(Object mgr, int meters) {
        if (meters < 0) return;
        promote(mgr, "dist", meters);
    }

    static boolean promote(Object mgr, String src, int val) {
        try {
            if (mgr == null) return false;
            long now = env.nowMs();
            if (!enabled(now)) return false;
            long inact = lastInactiveAt;
            if (inact != Long.MIN_VALUE && now >= inact && now - inact < TEARDOWN_MS) return false;
            Field f = fieldOf(mgr);
            if (f == null) return false;
            if (f.getInt(mgr) != 0) return false;
            f.setInt(mgr, 1);
            env.log("EVT aa-navlive-promote src=" + src + " val=" + val + " seq=" + EvtLine.next() + " pid=" + pid());
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static Field fieldOf(Object mgr) {
        Class<?> c = mgr.getClass();
        if (c == cachedCls) return cachedField;
        Field found = null;
        for (Class<?> k = c; k != null && found == null; k = k.getSuperclass()) {
            try {
                found = k.getDeclaredField("mNavLive");
                found.setAccessible(true);
            } catch (NoSuchFieldException ignored) {
            }
        }
        cachedField = found;
        cachedCls = c;
        return found;
    }

    private static int pid() {
        try { return android.os.Process.myPid(); } catch (Throwable t) { return 0; }
    }

    private static String getSysProp(String key) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Object v = sp.getMethod("get", String.class, String.class).invoke(null, key, "");
            return v == null ? "" : String.valueOf(v).trim();
        } catch (Throwable t) {
            return "";
        }
    }
}

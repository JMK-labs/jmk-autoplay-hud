package com.jmk.hud;

import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Method;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */













public final class NaviTbtTrace {
    private static final String TAG = "JMKHUD";

    public static final String PROP_OFF = "persist.gen5w.hud.sstrace.off";
    static final int LOGS_MAX = 120;
    static final long WINDOW_MS = 300000L;
    static final long PROP_MS = 3000L;

    interface Env {
        String getProp(String key);

        long nowMs();

        void log(String line);
    }

    static final class AndroidEnv implements Env {
        private Method getM;
        private boolean resolved;

        @Override
        public String getProp(String key) {
            try {
                if (!resolved) {
                    resolved = true;
                    getM = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class);
                }
                if (getM == null) return "";
                Object r = getM.invoke(null, key, "");
                return r == null ? "" : String.valueOf(r).trim();
            } catch (Throwable t) {
                return "";
            }
        }

        @Override
        public long nowMs() {
            return SystemClock.elapsedRealtime();
        }

        @Override
        public void log(String line) {
            Log.i(TAG, line);
        }
    }

    private static Env env = new AndroidEnv();
    private static boolean offCached;
    private static long propAt = Long.MIN_VALUE;
    private static boolean haveLast;
    private static int lastType, lastSide;
    private static float lastDir;
    private static long window = Long.MIN_VALUE;
    private static int logs;
    private static int frames;

    private NaviTbtTrace() {
    }


    public static void tbt(int type, int side, float dir, float dist, int a5, int a6, int a7, int a8, int a9) {
        try {
            String l = line(type, side, dir, dist, a5, a6, a7, a8, a9);
            if (l != null) env.log(l);
        } catch (Throwable t) {

        }
    }


    static synchronized String line(int type, int side, float dir, float dist, int a5, int a6, int a7, int a8, int a9) {
        long now = env.nowMs();
        if (propAt == Long.MIN_VALUE || now - propAt >= PROP_MS || now < propAt) {
            propAt = now;
            String v = env.getProp(PROP_OFF);
            offCached = "1".equals(v) || "true".equalsIgnoreCase(v);
        }
        if (offCached) return null;
        frames++;
        if (haveLast && type == lastType && side == lastSide && Float.floatToIntBits(dir) == Float.floatToIntBits(lastDir)) return null;
        haveLast = true;
        lastType = type;
        lastSide = side;
        lastDir = dir;
        if (window == Long.MIN_VALUE || now - window >= WINDOW_MS || now < window) {
            window = now;
            logs = 0;
        }
        if (logs >= LOGS_MAX) return null;
        logs++;
        return "Turn: navi type=" + type + " side=0x" + Integer.toHexString(side & 0xffff) + (side >>> 16 != 0 ? "(" + side + ")" : "") + " dir=" + dir + " dist=" + dist
                + " a=" + a5 + "," + a6 + "," + a7 + "," + a8 + "," + a9 + " n=" + frames;
    }


    static synchronized void reset(Env e) {
        env = e == null ? new AndroidEnv() : e;
        offCached = false;
        propAt = Long.MIN_VALUE;
        haveLast = false;
        lastType = 0;
        lastSide = 0;
        lastDir = 0f;
        window = Long.MIN_VALUE;
        logs = 0;
        frames = 0;
    }
}

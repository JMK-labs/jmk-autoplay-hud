package com.jmk.hud;

import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud 0.7.1 (AGPL-3.0, JMK clean-room): a READ-ONLY trace of the turn frame the stock navigation itself sends to the cluster
 * (HKMC_Navi_ExSL e/a.c([I), sendCluster_TBT_INFO: the native libExSLNavi frame, its side-street value passed through unchanged). PROCESS-FLOWS 6y.1.
 *
 * Purpose: the bit <-> road layout of the side-street field is not known (stock Java has only the names SIDE_STREET0..15 = 1 << k). The stock navigation's
 * own frames carry real values; their lines in the ring (and so in the server reports) give type / side-street / direction pairs to settle the layout.
 *
 * The hook (src/tbt/navi_wire.py): just before the stock's own NavigationCluster.updateTBTInfo(type, sideStreet, direction, distance, a5..a9) call, the same nine values
 * go to {@link #tbt}. It reads them, may log one line, returns: the stock frame and the call are unchanged whatever happens here.
 *   one line "Turn: navi type=<t> side=0x<hex> dir=<deg> dist=<d> a=<a5>,<a6>,<a7>,<a8>,<a9>" when type, side-street or direction differ from the last frame
 *   (a distance-only change logs nothing), at most {@link #LOGS_MAX} lines per {@link #WINDOW_MS} (the TurnsOut window).
 * Kill switch persist.gen5w.hud.sstrace.off = "1" / "true" (server flag hud_sstrace=0, lp-settings.sh; absent = on): the call returns at its entry after one cached
 * property read (at most every {@link #PROP_MS}). Nothing here throws into the stock code.
 */
public final class NaviTbtTrace {
    private static final String TAG = "JMKHUD";
    /** "1" / "true" = no trace (29 B) */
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

    /** the stock e/a.c([I), just before its updateTBTInfo call (the cluster object not null): the nine arguments of that call, read only */
    public static void tbt(int type, int side, float dir, float dist, int a5, int a6, int a7, int a8, int a9) {
        try {
            String l = line(type, side, dir, dist, a5, a6, a7, a8, a9);
            if (l != null) env.log(l);
        } catch (Throwable t) {
            // the stock frame goes on
        }
    }

    /** the line to log for this frame, or null (switched off, no change of type / side-street / direction, over the window's cap) */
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

    /** tests: a stand-in environment and a fresh state */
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

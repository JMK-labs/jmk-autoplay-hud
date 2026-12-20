package com.jmk.hud;

import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud (AGPL-3.0, JMK clean-room): HKMC_Navi_ExSL gate blocking stock 0x17e4 junction image frames
 * from intruding while phone projection guidance (Android Auto or CarPlay) is active.
 *
 * Background:
 *   Stock com.mnsoft.navi.message.a.b(int type, int[] values, double[] d, String[] s) dispatches message 0x17e4
 *   directly to NavigationCluster.updateCluDataNew_14 / updateCluData_14 without checking projectionRoute(). When
 *   phone projection is guiding, stock navigation's background junction graphics can overwrite the cluster/HUD.
 *   Stock clear frames (values[0] == 0xFFFF, or values[0] == 0 && values[1] == 0xFFFF) are always allowed through.
 *
 * Off-switch:
 *   {@link #PROP_OFF} ("persist.gen5w.hud.junc.off", 26 B <= 31B): when "1", every frame passes through unchanged
 *   (exact stock behaviour).
 *
 * Nothing here ever throws into stock code.
 */
public final class NaviJunctionGate {
    private static final String TAG = "JMKHUD";

    /** Stock cluster message ID for junction/JC-IC image updates (updateCluDataNew_14 / updateCluData_14). */
    public static final int MSG_JUNCTION = 0x17e4;
    /** Stock sentinel indicating "clear junction image" (65535). */
    public static final int CLEAR_SENTINEL = 0xFFFF;
    /** Off-switch property (26 bytes <= 31B). "1" disables blocking and preserves stock behaviour. */
    public static final String PROP_OFF = "persist.gen5w.hud.junc.off";

    private static final int LOGS_MAX = 60;
    private static final long LOG_WINDOW_MS = 300000L;

    interface Env {
        String getProp(String key);
        boolean phoneOwnerActive();
        long nowMs();
    }

    private static final class AndroidEnv implements Env {
        private Method getM;
        private boolean resolved;

        @Override
        public String getProp(String key) {
            try {
                if (!resolved) {
                    resolved = true;
                    Class<?> sp = Class.forName("android.os.SystemProperties");
                    getM = sp.getMethod("get", String.class, String.class);
                }
                if (getM == null) return "";
                Object r = getM.invoke(null, key, "");
                return r == null ? "" : String.valueOf(r).trim();
            } catch (Throwable t) {
                return "";
            }
        }

        @Override
        public boolean phoneOwnerActive() {
            return MainOwner.hasActivePhoneOwner();
        }

        @Override
        public long nowMs() {
            try {
                return SystemClock.elapsedRealtime();
            } catch (Throwable t) {
                return 0L;
            }
        }
    }

    static Env env = new AndroidEnv();
    static StringBuilder sink;

    private static int logs;
    private static long logWindow = -1000000L;
    private static long blockedCount;

    private NaviJunctionGate() {
    }

    /** Returns true when the off-switch property is set to "1". */
    public static boolean isOff() {
        try {
            return "1".equals(env.getProp(PROP_OFF));
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Pure predicate: returns true if the stock 0x17e4 values array represents a clear/empty frame rather than
     * an active junction graphic.
     */
    public static boolean isClearFrame(int[] values) {
        if (values == null || values.length == 0) return true;
        int a = values[0];
        if (a == CLEAR_SENTINEL) return true;
        return a == 0 && values.length >= 2 && values[1] == CLEAR_SENTINEL;
    }

    /**
     * Pure decision function for stock message dispatch.
     *
     * @param msgType          message id passed to message/a.b(I[I[D[Ljava/lang/String;)V
     * @param values           int payload array
     * @param projRoute        result of com.mnsoft.navi.b.i.leafiaProjectionRoute()
     * @param phoneOwnerActive true if MainOwner reports an active AA/CP owner
     * @param off              true if {@link #PROP_OFF} is "1"
     * @return true to allow stock processing, false to block intrusion
     */
    public static boolean shouldAllow(int msgType, int[] values, boolean projRoute, boolean phoneOwnerActive, boolean off) {
        if (off) return true;
        if (msgType != MSG_JUNCTION) return true;
        if (!projRoute && !phoneOwnerActive) return true;
        return isClearFrame(values);
    }

    /**
     * Runtime hook entry called at the top of com.mnsoft.navi.message.a.b(I[I[D[Ljava/lang/String;)V.
     *
     * @param projRoute result of leafiaProjectionRoute() evaluated by the smali hook
     * @param msgType   message ID (p0)
     * @param values    int parameters (p1)
     * @return true to continue stock message/a.b, false to return immediately
     */
    public static boolean allowStockMsg(boolean projRoute, int msgType, int[] values) {
        try {
            if (msgType != MSG_JUNCTION) return true;
            boolean off = isOff();
            if (off) return true;
            boolean phoneOwner = !NaviPri.stockWins() && env.phoneOwnerActive();   // 6y: while the stock navigation's guidance is shown, a phone's receipt does not block its junction pictures
            boolean allow = shouldAllow(msgType, values, projRoute, phoneOwner, false);
            if (!allow) {
                recordBlock(values, projRoute, phoneOwner);
            }
            return allow;
        } catch (Throwable t) {
            // Fail-open to stock behaviour on any unexpected error.
            return true;
        }
    }

    static synchronized long blockedCount() {
        return blockedCount;
    }

    private static synchronized void recordBlock(int[] values, boolean projRoute, boolean phoneOwner) {
        blockedCount++;
        long now = env.nowMs();
        if (now - logWindow >= LOG_WINDOW_MS) {
            logWindow = now;
            logs = 0;
        }
        if (logs >= LOGS_MAX) return;
        logs++;
        int a = (values != null && values.length > 0) ? values[0] : -1;
        int b = (values != null && values.length > 1) ? values[1] : -1;
        String line = "Junc: blocked stock 0x17e4 a=" + a + " b=" + b
            + " proj=" + (projRoute ? 1 : 0) + " owner=" + (phoneOwner ? 1 : 0) + " n=" + blockedCount;
        try {
            if (sink != null) sink.append(line).append('\n');
            else Log.i(TAG, line);
        } catch (Throwable t) {
            // nothing
        }
    }

    /** Tests only: reset counters and log window. */
    static synchronized void resetForTest() {
        logs = 0;
        logWindow = -1000000L;
        blockedCount = 0L;
    }
}

package com.jmk.hud;

import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Method;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */















public final class NaviJunctionGate {
    private static final String TAG = "JMKHUD";


    public static final int MSG_JUNCTION = 0x17e4;

    public static final int CLEAR_SENTINEL = 0xFFFF;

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


    public static boolean isOff() {
        try {
            return "1".equals(env.getProp(PROP_OFF));
        } catch (Throwable t) {
            return false;
        }
    }





    public static boolean isClearFrame(int[] values) {
        if (values == null || values.length == 0) return true;
        int a = values[0];
        if (a == CLEAR_SENTINEL) return true;
        return a == 0 && values.length >= 2 && values[1] == CLEAR_SENTINEL;
    }











    public static boolean shouldAllow(int msgType, int[] values, boolean projRoute, boolean phoneOwnerActive, boolean off) {
        if (off) return true;
        if (msgType != MSG_JUNCTION) return true;
        if (!projRoute && !phoneOwnerActive) return true;
        return isClearFrame(values);
    }









    public static boolean allowStockMsg(boolean projRoute, int msgType, int[] values) {
        try {
            if (msgType != MSG_JUNCTION) return true;
            boolean off = isOff();
            if (off) return true;
            boolean phoneOwner = !NaviPri.stockWins() && env.phoneOwnerActive();
            boolean allow = shouldAllow(msgType, values, projRoute, phoneOwner, false);
            if (!allow) {
                recordBlock(values, projRoute, phoneOwner);
            }
            return allow;
        } catch (Throwable t) {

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

        }
    }


    static synchronized void resetForTest() {
        logs = 0;
        logWindow = -1000000L;
        blockedCount = 0L;
    }
}

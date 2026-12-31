package com.jmk.hud;

import android.util.Log;

import java.lang.reflect.Method;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */
































public final class CpSplitW {
    private static final String TAG = "JMKHUD";
    public static final String PROP_OFF = "persist.gen5w.hud.cpsw.off";

    interface Env {
        String getProp(String key);
        void log(String line);
    }

    private static final class AndroidEnv implements Env {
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
        public void log(String line) {
            try { Log.i(TAG, line); } catch (Throwable ignored) { }
        }
    }

    static volatile Env env = new AndroidEnv();
    private static volatile int lastLogged = -1;

    private CpSplitW() { }









    public static boolean wirelessSkip(boolean isWirelessCap, int curMm, int fullMm) {
        if (!isWirelessCap) return false;
        try {
            Env e = env;
            if (curMm <= 0 || fullMm <= 0 || curMm == fullMm) {
                if (lastLogged != 2) {
                    lastLogged = 2;
                    if (e != null) {
                        e.log("cp-split-w: keep stock width (split mm equals full mm: cur=" + curMm + " full=" + fullMm + ")");
                    }
                }
                return true;
            }
            boolean off = e != null && "1".equals(e.getProp(PROP_OFF));
            int state = off ? 1 : 0;
            if (state != lastLogged) {
                lastLogged = state;
                if (e != null) {
                    e.log(off
                            ? "cp-split-w: off by kill-switch (stock width)"
                            : "cp-split-w: on (split uses 1280 width check; curMm=" + curMm + " fullMm=" + fullMm + ")");
                }
            }
            return off;
        } catch (Throwable t) {
            return isWirelessCap;
        }
    }


    static void resetForTest() {
        lastLogged = -1;
    }
}

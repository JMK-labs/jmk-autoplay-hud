package com.jmk.hud;

import android.util.Log;

import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud (AGPL-3.0, JMK clean-room): CarPlay split-screen 1280px width fix (PROCESS-FLOWS 6z.9).
 *
 * <p>In stock {@code com.daudio.app.dipo.e.a.i.mU()} (V036: {@code mV()}), {@code isSupportWirelessCarPlay()}
 * checks the head unit's {@code carplay_wireless} feature flag (NOT whether the current connection is wireless).
 * When {@code isSupportWirelessCarPlay()} is {@code false}, split-screen on a 1920px head unit returns {@code 1280}
 * ({@code 0x500}) so {@code mW()} selects {@code VideoStream_1280x720_60fps}. When {@code isSupportWirelessCarPlay()}
 * is {@code true} (both AutoPlay wireless bridge cars — whether connected wirelessly OR wired — and stock wireless
 * CarPlay cars), stock skips the 1280 check and returns {@code 1920}, squashing a 1920px video stream into the
 * 1280px split pane while touch coordinates use the split pane width.
 *
 * <p>Wired directly after {@code isSupportWirelessCarPlay()} in {@code e/a/i.mU()} (passing active physical width
 * {@code mX()} and full-screen physical width {@code mY()}):
 * <ul>
 *   <li>{@code isWirelessCap == false}: returns {@code false} (stock behavior unchanged).</li>
 *   <li>{@code curMm <= 0 || fullMm <= 0 || curMm == fullMm} (e.g., LCD physical width &lt; 243 mm or unreadable,
 *       where split-screen physical width equals full-screen width so video is still 1920px): returns {@code true}
 *       (skip 1280 so video and touch stay matched at 1920).</li>
 *   <li>{@code curMm != fullMm} and {@code persist.gen5w.hud.cpsw.off != "1"} (default ON, even when flags file is
 *       missing or unreadable): returns {@code false} so {@code mU()} falls through to the stock
 *       {@code DipoService.bC().fy() && widthPixels == 0x780 -> 0x500} check. Note: applies to BOTH wireless and
 *       wired CarPlay on {@code carplay_wireless}-enabled head units, fixing the same split mismatch on both.</li>
 *   <li>{@code persist.gen5w.hud.cpsw.off == "1"} ({@code hud_cp_split_w=0} kill-switch): returns {@code true}
 *       (100% stock behavior).</li>
 * </ul>
 *
 * <p>Rule 14 hook properties:
 * (1) Looper: none required (synchronous static property read only).
 * (2) Binder: none (reads libc system property; all Throwables caught and fall back to stock {@code isWirelessCap}).
 * (3) Transport: active on BOTH wireless CarPlay (USB dongle bridge / stock wireless module) AND wired CarPlay on
 *     head units where {@code isSupportWirelessCarPlay()} is {@code true} (e.g. AutoPlay installed); both use 1280px
 *     video matching the 1280px split touch pane.
 */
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
    private static volatile int lastLogged = -1;   // -1 unset, 0 active (allow 1280), 1 off by kill-switch, 2 skipped (mm equal)

    private CpSplitW() { }

    /**
     * Replacement for the raw {@code isSupportWirelessCarPlay()} guard in {@code e/a/i.mU()}.
     *
     * @param isWirelessCap result of {@code isSupportWirelessCarPlay()} (car capability, true for both wireless and wired on AutoPlay cars)
     * @param curMm         active physical width in mm ({@code mX()}, equals {@code mZ()} when split-screen is on)
     * @param fullMm        full-screen physical width in mm ({@code mY()})
     * @return {@code true} to skip the stock 1280 split check (stay at 1920), {@code false} to allow 1280 when split is on
     */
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

    /** Package-private reset for unit tests. */
    static void resetForTest() {
        lastLogged = -1;
    }
}

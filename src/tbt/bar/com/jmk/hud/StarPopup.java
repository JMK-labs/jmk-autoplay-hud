package com.jmk.hud;

import android.content.Context;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;

/**
 * 1.0.4 (2026-12-29, Issue #82): skip the PhoneProjection wireless device-selection popup
 * ({@code com.daudio.app.PhoneProjection.Wireless.GLOBAL_POPUP}) when Android Auto or CarPlay
 * already has an active session, letting stock {@code ModeManagerService} return straight to the
 * active projection screen.
 *
 * <p>Hooked in {@code PhoneProjection} {@code wireless/service/j.onAllKeyForService} right before
 * {@code new Intent("com.daudio.app.PhoneProjection.Wireless.GLOBAL_POPUP")} (after stock has
 * already filtered out long-press via {@code mKeyLongCheck} and non-key-up via {@code p1 == 1}).
 *
 * <p>Stock connection-state proof (zero timers, zero threads, zero listeners, zero screen intents):
 * <ul>
 *   <li>CarPlay: {@code ((DiPOManager) ctx.getSystemService("dipo")).isDiPOActivated()}
 *       ({@code DiPOManager.smali:992-1013}: {@code getDiPOConnectStatus() == 4}, false on
 *       disconnected=0, connecting=1..3, finalized=5; identical across wired &amp; wireless).</li>
 *   <li>Android Auto: {@code new GpmManager(ctx).isGpmActivated()}
 *       ({@code framework2.odex GpmManager.smali:2511-2537}: {@code IGpmInterfaces.getGpmStatus() >= 6}
 *       -&gt; {@code GalReceiverService.getGpmStatus(true)} -&gt; {@code GalConnectionManager.getGpmConnectionStatus()},
 *       6 only when active after {@code GalConnectionSession$5.smali:155}, 0..5 during connecting,
 *       reset to 0 on disconnect; covers both
 *       wired {@code mWiredSession} and wireless {@code mWirelessSession}).</li>
 * </ul>
 *
 * <p>Fail-closed: any unreadable state or exception returns {@code false} (stock popup shown).
 * Server kill-switch {@code hud_star_popup} (default ON via {@code flag_is_off}): explicit
 * {@code hud_star_popup=0} or a damaged flags file sets
 * {@link #PROP_OFF} ({@code persist.gen5w.hud.starp.off}, 27 B &le; 31 B KitKat limit) to {@code "1"}.
 */
public final class StarPopup {
    private StarPopup() { }

    /** Server kill-switch (27 B <= 31 B KitKat limit): "1" = OFF (always show stock popup), else ON. */
    public static final String PROP_OFF = "persist.gen5w.hud.starp.off";

    private static volatile Method spGet;
    private static volatile boolean spTried;

    // JVM unit-test harness hooks (untouched on car when testMode == false; zero extra inner classes).
    static volatile boolean testMode;
    static volatile String testFlagVal = "";
    /** Test-only simulated states: 1 = active, 0 = inactive/connecting/disconnected, -1 = read failure/exception. */
    static volatile int testAaState;
    static volatile int testCpState;
    static final ArrayList<String> testLogs = new ArrayList<String>();

    static void resetForTest() {
        testFlagVal = "";
        testAaState = 0;
        testCpState = 0;
        testLogs.clear();
    }

    private static String prop(String key) {
        if (testMode) return testFlagVal == null ? "" : testFlagVal;
        try {
            if (!spTried) {
                spTried = true;
                Class<?> c = Class.forName("android.os.SystemProperties");
                spGet = c.getMethod("get", String.class, String.class);
            }
            Method m = spGet;
            if (m != null) {
                Object r = m.invoke(null, key, "");
                return r instanceof String ? ((String) r).trim() : "";
            }
        } catch (Throwable ignored) { }
        return "";
    }

    private static void log(String msg) {
        if (testMode) {
            testLogs.add(msg);
            return;
        }
        try {
            android.util.Log.i("JMKHUD", msg);
        } catch (Throwable ignored) { }
    }

    /** Returns 1 if CarPlay session is strictly active (status==4), 0 if inactive/connecting, -1 on error. */
    private static int readCpActivated(Context ctx) {
        if (testMode) return testCpState;
        if (ctx == null) return -1;
        try {
            Object dm = ctx.getSystemService("dipo");
            if (dm == null) return -1;
            Method m = dm.getClass().getMethod("isDiPOActivated");
            Object r = m.invoke(dm);
            if (r instanceof Boolean) return ((Boolean) r).booleanValue() ? 1 : 0;
            return -1;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    /** Returns 1 if Android Auto session is strictly active (status>=6), 0 if inactive/connecting, -1 on error. */
    private static int readAaActivated(Context ctx) {
        if (testMode) return testAaState;
        if (ctx == null) return -1;
        try {
            Context appCtx = ctx.getApplicationContext();
            Context useCtx = appCtx != null ? appCtx : ctx;
            Class<?> cls = Class.forName("com.hkmc.gpm.GpmManager");
            Constructor<?> ctor = cls.getConstructor(Context.class);
            Object gm = ctor.newInstance(useCtx);
            Method m = cls.getMethod("isGpmActivated");
            Object r = m.invoke(gm);
            if (r instanceof Boolean) return ((Boolean) r).booleanValue() ? 1 : 0;
            return -1;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    /**
     * Called right before sending {@code GLOBAL_POPUP} in {@code wireless/service/j.onAllKeyForService}.
     * Returns {@code true} ONLY when kill-switch is not off AND either AA or CarPlay is strictly active.
     */
    public static boolean skip(Context ctx) {
        try {
            if ("1".equals(prop(PROP_OFF))) {
                log("StarPopup: show (flag=off)");
                return false;
            }
            int aa = readAaActivated(ctx);
            int cp = readCpActivated(ctx);
            if (aa == 1 || cp == 1) {
                log("StarPopup: skip (aa=" + aa + " cp=" + cp + ")");
                return true;
            }
            log("StarPopup: show (aa=" + aa + " cp=" + cp + ")");
            return false;
        } catch (Throwable ignored) {
            return false;
        }
    }
}

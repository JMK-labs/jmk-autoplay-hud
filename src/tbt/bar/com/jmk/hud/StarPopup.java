package com.jmk.hud;

import android.content.Context;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;





























public final class StarPopup {
    private StarPopup() { }


    public static final String PROP_OFF = "persist.gen5w.hud.starp.off";

    private static volatile Method spGet;
    private static volatile boolean spTried;


    static volatile boolean testMode;
    static volatile String testFlagVal = "";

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

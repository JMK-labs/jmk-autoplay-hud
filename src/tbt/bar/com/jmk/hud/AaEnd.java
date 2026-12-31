package com.jmk.hud;

import android.util.Log;

import java.lang.reflect.Field;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */










public final class AaEnd {
    private static final String TAG = "JMKHUD";

    private AaEnd() { }


    public static void status(Object mgr, int st) {
        line("status", st >= 0 && st <= 99 ? String.valueOf(st) : "-", mgr);
    }


    public static void release(Object mgr) {
        boolean had = had(mgr);
        line("release", "-", mgr);
        Out.end("aa", "release", had ? "cleared" : "none", "blank", had);
        Guide.end();
    }


    public static void stop(Object mgr) {
        line("stop", "-", mgr);
        Guide.sessionEnd();
        Guide.end();
        Out.aaStepEnd();
    }

    private static void line(String where, String st, Object mgr) {
        try {
            Log.i(TAG, "EVT aa-end where=" + where + " st=" + st + " had=" + (had(mgr) ? 1 : 0) + " seq=" + EvtLine.next() + " pid=" + android.os.Process.myPid());
        } catch (Throwable t) {
            Trig.err("aaend", t);
        }
    }


    static boolean had(Object mgr) {
        try {
            if (mgr == null) return false;
            Field t = mgr.getClass().getDeclaredField("mDisplayType");
            t.setAccessible(true);
            if (t.getInt(mgr) != 0) return true;
            Field d = mgr.getClass().getDeclaredField("mChangedDistance");
            d.setAccessible(true);
            return d.getFloat(mgr) > 0f;
        } catch (Throwable x) {
            return false;
        }
    }
}

package com.jmk.hud;

import android.util.Log;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */




public final class Evt {
    private static final String TAG = "JMKHUD";
    private static int seq;

    private Evt() { }


    public static void end(String why, String proj, String trig) {
        end(why, proj, trig, true);
    }


    public static void end(String why, String proj, String trig, boolean count) {
        if (count) try {
            if (!ok(why)) why = "other";
            String line = "EVT tbt-end why=" + why + " proj=" + (ok(proj) ? proj : "cp");
            if ("other".equals(why)) line += " trig=" + (ok(trig) ? trig : "unknown");
            Log.i(TAG, line + " seq=" + next() + " pid=" + android.os.Process.myPid());
        } catch (Throwable t) {
            err("evt", t);
        }
        if (count && (proj == null || "cp".equals(proj))) {
            callStr("com.jmk.hud.Resub", "traceEnd", ok(why) ? why : "other");
            if ("restart".equals(why)) callStr("com.jmk.hud.Resub", "trace", "resub");
        }
        guideEnd();
        callNoArg("com.jmk.hud.Idx", "reset");
        callNoArg("com.jmk.hud.RawLanes", "holdReset");
        callNoArg("com.jmk.hud.Trig", "curReset");
        callNoArg("com.jmk.hud.Near", "cpReset");
        callNoArg("com.jmk.hud.CpShadow", "clearIpc");
        distReset();
    }


    public static void lanes(int n, String app, String proj) {
        try {
            Log.i(TAG, "EVT cp-lanes n=" + n + " app=" + (ok(app) ? app : "?") + " proj=" + (ok(proj) ? proj : "cp")
                    + " seq=" + next() + " pid=" + android.os.Process.myPid());
        } catch (Throwable t) {
            err("evt", t);
        }
    }

    private static int laneSeen, laneSent;
    private static boolean rawLogged;
    private static String app = "?";


    public static String appToken() {
        return "?".equals(app) ? "unknown" : app;
    }


    public static void source(String name) {
        try {
            app = token(name);
        } catch (Throwable t) {
            err("evt", t);
        }
    }






    public static void iapIn(byte[] b, int len) {
        try {
            if (b == null || len < 6) return;
            if (len > b.length) len = b.length;
            int n = 0;
            for (int i = 0; i + 6 <= len; i++) {
                if (b[i] != 0x40 || b[i + 1] != 0x40 || b[i + 4] != 0x52 || b[i + 5] != 0x04) continue;
                int ml = ((b[i + 2] & 255) << 8) | (b[i + 3] & 255);
                if (ml >= 6 && ml <= 8192) n++;
            }
            if (n == 0) return;
            int first = 0;
            synchronized (Evt.class) {
                laneSeen += n;
                if (laneSent == 0) { laneSent = laneSeen; first = laneSeen; }
            }
            if (first > 0) lanes(first, app, "cp");
        } catch (Throwable t) {
            err("evt", t);
        }
    }

    private static int turnType = -1, turnAngle = Integer.MIN_VALUE;






    public static void turn(int type, int known, int angle) {
        try {
            if (type < 0 || type > 99) return;
            int step = known == 0 ? Integer.MIN_VALUE : Math.round(angle / 45f) * 45;
            if (step != Integer.MIN_VALUE && (step < -180 || step > 180)) step = 180;
            synchronized (Evt.class) {
                if (type == turnType && step == turnAngle) return;
                turnType = type;
                turnAngle = step;
            }
            Log.i(TAG, "EVT cp-turn type=" + type + " angle=" + (step == Integer.MIN_VALUE ? "none" : String.valueOf(step)) + " seq=" + next()
                    + " pid=" + android.os.Process.myPid());
        } catch (Throwable t) {
            err("evt", t);
        }
    }


    public static void raw(boolean ok, String layout, String why) {
        try {
            Log.i(TAG, "EVT cp-raw res=" + (ok ? "ok" : "bad") + " layout=" + (ok(layout) ? layout : "-") + " why=" + (ok(why) ? why : "-")
                    + " seq=" + next() + " pid=" + android.os.Process.myPid());
        } catch (Throwable t) {
            err("evt", t);
        }
    }


    public static synchronized boolean firstRaw() {
        if (rawLogged) return false;
        rawLogged = true;
        return true;
    }


    public static void sessionEnd() {
        guideCall("sessionEnd");
        try {
            int rest;
            synchronized (Evt.class) {
                rest = laneSeen - laneSent;
                laneSeen = 0;
                laneSent = 0;
                rawLogged = false;
            }
            if (rest > 0) lanes(rest, app, "cp");
            app = "?";
        } catch (Throwable t) {
            err("evt", t);
        }
        guideEnd();
        distReset();
    }


    public static void restart(Object owner) {
        try {
            Log.i(TAG, "Route: source restart start");
            callStr("com.jmk.hud.Resub", "trace", "source-change");
            owner.getClass().getMethod("leafiaRestartRouteGuidance").invoke(owner);
            Log.i(TAG, "Route: source restart done");
        } catch (Throwable t) {
            Log.i(TAG, "Route: source restart failed " + t.getClass().getName());
        }
    }


    private static void guideEnd() {
        guideCall("end");
    }

    private static void guideCall(String name) {
        callNoArg("com.jmk.hud.Guide", name);
    }


    private static void distReset() {
        callNoArg("com.jmk.hud.CpDist", "reset");
    }


    static void callNoArg(String cls, String method) {
        try {
            java.lang.reflect.Method m = Class.forName(cls).getDeclaredMethod(method);
            m.setAccessible(true);
            m.invoke(null);
        } catch (Throwable t) {

        }
    }


    static void callStr(String cls, String method, String arg) {
        try {
            java.lang.reflect.Method m = Class.forName(cls).getDeclaredMethod(method, String.class);
            m.setAccessible(true);
            m.invoke(null, arg);
        } catch (Throwable t) {

        }
    }


    static void err(String site, Throwable x) {
        try {
            java.lang.reflect.Method m = Class.forName("com.jmk.hud.Trig").getDeclaredMethod("err", String.class, Throwable.class);
            m.setAccessible(true);
            m.invoke(null, site, x);
        } catch (Throwable t) {

        }
    }



    static void laneEvent(int what, int a, int b, boolean good) {
        try {
            java.lang.reflect.Method m = Class.forName("com.jmk.hud.Trig").getDeclaredMethod("laneEvent", int.class, int.class, int.class, boolean.class);
            m.setAccessible(true);
            m.invoke(null, what, a, b, good);
        } catch (Throwable t) {

        }
    }


    static int curLane() {
        try {
            java.lang.reflect.Method m = Class.forName("com.jmk.hud.Trig").getDeclaredMethod("curLane");
            m.setAccessible(true);
            return ((Integer) m.invoke(null)).intValue();
        } catch (Throwable t) {
            return -1;
        }
    }


    static int curInfo(int which) {
        try {
            java.lang.reflect.Method m = Class.forName("com.jmk.hud.Trig").getDeclaredMethod("curInfo", int.class);
            m.setAccessible(true);
            return ((Integer) m.invoke(null, which)).intValue();
        } catch (Throwable t) {
            return -1;
        }
    }


    static boolean holdFar(int idx, int cur) {
        try {
            java.lang.reflect.Method m = Class.forName("com.jmk.hud.Trig").getDeclaredMethod("holdFar", int.class, int.class);
            m.setAccessible(true);
            return ((Boolean) m.invoke(null, idx, cur)).booleanValue();
        } catch (Throwable t) {
            return false;
        }
    }


    static void laneSent(int idx) {
        try {
            java.lang.reflect.Method m = Class.forName("com.jmk.hud.LaneStale").getDeclaredMethod("sent", int.class);
            m.setAccessible(true);
            m.invoke(null, idx);
        } catch (Throwable t) {

        }
    }

    static void laneCleared() {
        try {
            java.lang.reflect.Method m = Class.forName("com.jmk.hud.LaneStale").getDeclaredMethod("cleared");
            m.setAccessible(true);
            m.invoke(null);
        } catch (Throwable t) {

        }
    }


    static int laneLead() {
        try {
            java.lang.reflect.Method m = Class.forName("com.jmk.hud.Trig").getDeclaredMethod("laneLead");
            m.setAccessible(true);
            return ((Integer) m.invoke(null)).intValue();
        } catch (Throwable t) {
            return 0;
        }
    }


    static boolean holdOn() {
        try {
            java.lang.reflect.Method m = Class.forName("com.jmk.hud.Trig").getDeclaredMethod("laneHoldOn");
            m.setAccessible(true);
            return ((Boolean) m.invoke(null)).booleanValue();
        } catch (Throwable t) {
            return false;
        }
    }

    private static synchronized int next() { return ++seq; }


    static int nextSeq() { return next(); }


    static String token(String s) {
        if (s == null || s.length() == 0) return "?";
        StringBuilder b = new StringBuilder();
        boolean plain = true;
        for (int i = 0; i < s.length() && plain; i++) {
            char c = s.charAt(i);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) b.append(Character.toLowerCase(c));
            else if (c == ' ' || c == '-') b.append('-');
            else plain = false;
        }
        if (plain && b.length() > 0) return b.length() > 24 ? b.substring(0, 24) : b.toString();
        int h = 0x811c9dc5;
        for (int i = 0; i < s.length(); i++) h = (h ^ s.charAt(i)) * 16777619;
        String x = Integer.toHexString(h);
        while (x.length() < 8) x = "0" + x;
        return "x" + x;
    }


    private static boolean ok(String s) { return s != null && s.matches("[A-Za-z0-9-]{1,24}"); }
}

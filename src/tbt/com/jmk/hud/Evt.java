package com.jmk.hud;

import android.util.Log;

/**
 * jmk-autoplay-hud 0.3.2 (AGPL-3.0, as this package; JMK's own code). One plain log line per event, for counting only:
 * no route data, no text. The settings service of this add-on reads the lines and keeps one count per day.
 * Every call is inside try / catch Throwable: a failure here never touches the display.
 */
public final class Evt {
    private static final String TAG = "JMKHUD";
    private static int seq;

    private Evt() { }

    /** The display ended. why: phone-stop, session-end, source-change, restart or other (then trig names the hook). proj: cp or aa. */
    public static void end(String why, String proj, String trig) {
        end(why, proj, trig, true);
    }

    /** 0.3.21: count = false: nothing was showing (a second or third run of the end funnel in one disconnect): no count line, the resets below still run */
    public static void end(String why, String proj, String trig, boolean count) {
        if (count) try {
            if (!ok(why)) why = "other";
            String line = "EVT tbt-end why=" + why + " proj=" + (ok(proj) ? proj : "cp");
            if ("other".equals(why)) line += " trig=" + (ok(trig) ? trig : "unknown");
            Log.i(TAG, line + " seq=" + next() + " pid=" + android.os.Process.myPid());
        } catch (Throwable t) {
            err("evt", t);   // 0.3.8: never worth a failure, but counted (the capture trigger hook-error)
        }
        if (count && (proj == null || "cp".equals(proj))) {   // 0.7.1 late: the route guidance trace (Resub, bridge builds only; by name), log only
            callStr("com.jmk.hud.Resub", "traceEnd", ok(why) ? why : "other");
            if ("restart".equals(why)) callStr("com.jmk.hud.Resub", "trace", "resub");
        }
        guideEnd();   // 0.3.6: the guidance ended, so does the MAP menu's tile
        callNoArg("com.jmk.hud.Idx", "reset");           // 0.3.20 / 0.6.9: reflective so HKMC_DiPO.tbt (no Idx/RawLanes) links cleanly
        callNoArg("com.jmk.hud.RawLanes", "holdReset");  // 0.3.22 / 0.6.9
        callNoArg("com.jmk.hud.Trig", "curReset");       // 0.6.9: reset curLane even when e/c.ad() did not run
        callNoArg("com.jmk.hud.Near", "cpReset");        // 0.6.9: reset Near.CP hysteresis across same-app route stops
        callNoArg("com.jmk.hud.CpShadow", "clearIpc");   // 0.8.3: clear CarPlay shadow IPC on guidance end
        distReset();
    }

    /** CarPlay sent the lane message (0x5204): one line per session with the count so far, never per message. */
    public static void lanes(int n, String app, String proj) {
        try {
            Log.i(TAG, "EVT cp-lanes n=" + n + " app=" + (ok(app) ? app : "?") + " proj=" + (ok(proj) ? proj : "cp")
                    + " seq=" + next() + " pid=" + android.os.Process.myPid());
        } catch (Throwable t) {
            err("evt", t);   // 0.3.8: never worth a failure, but counted (the capture trigger hook-error)
        }
    }

    private static int laneSeen, laneSent;
    private static boolean rawLogged;
    private static String app = "?";

    /** 0.3.10: the token of the app of the route (Word's cp-desc line): a plain token, or "unknown" until the source name came */
    public static String appToken() {
        return "?".equals(app) ? "unknown" : app;
    }

    /** The phone's source name of the route (the display text, never sent: only a plain token or a short hash of it). */
    public static void source(String name) {
        try {
            app = token(name);
        } catch (Throwable t) {
            err("evt", t);   // 0.3.8: never worth a failure, but counted (the capture trigger hook-error)
        }
    }

    /**
     * Bytes of the iAP2 relay on their way from the phone to the car's iAP2 service (wireless CarPlay): counts the lane messages (message id
     * 0x5204; each starts with 0x40 0x40, a length and the id). Nothing is kept of the bytes. One line when the first one is seen,
     * the rest at the end of the session ({@link #sessionEnd}).
     */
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
            err("evt", t);   // 0.3.8: never worth a failure, but counted (the capture trigger hook-error)
        }
    }

    private static int turnType = -1, turnAngle = Integer.MIN_VALUE;

    /**
     * CarPlay's maneuver of the route guidance (0.3.4): its iAP2 type and exit angle (known: the phone gave one; angle in degrees, -180..180, right is +), one line
     * for each change of the type or of the angle's 45-degree step, never per update. The angle is rounded to 45 degrees (a plain key: "none" or a step).
     * Counted per day by the settings service ("cp turn: type seen").
     */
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
            err("evt", t);   // 0.3.8: never worth a failure, but counted (the capture trigger hook-error)
        }
    }

    /** One decoded (or refused) raw lane message: res=ok|bad, which layout matched (a, b, ab or -), why a bad one was refused (a plain code). Counted per day by the settings service. */
    public static void raw(boolean ok, String layout, String why) {
        try {
            Log.i(TAG, "EVT cp-raw res=" + (ok ? "ok" : "bad") + " layout=" + (ok(layout) ? layout : "-") + " why=" + (ok(why) ? why : "-")
                    + " seq=" + next() + " pid=" + android.os.Process.myPid());
        } catch (Throwable t) {
            err("evt", t);   // 0.3.8: never worth a failure, but counted (the capture trigger hook-error)
        }
    }

    /** True once per session: the caller may log the raw bytes of the first lane message (RawLanes). */
    public static synchronized boolean firstRaw() {
        if (rawLogged) return false;
        rawLogged = true;
        return true;
    }

    /** The session ended: the lane messages since the first line, once; the count starts again. */
    public static void sessionEnd() {
        guideCall("sessionEnd");   // 0.3.8: before the guidance end that goes with it (the capture triggers tell a drop from an end)
        try {
            int rest;
            synchronized (Evt.class) {
                rest = laneSeen - laneSent;
                laneSeen = 0;
                laneSent = 0;
                rawLogged = false;
            }
            if (rest > 0) lanes(rest, app, "cp");
            app = "?";   // the next session's app says its own name (hud_kkblue goes by it); not at a guidance end: whether the phone says it again for the next route is not known
        } catch (Throwable t) {
            err("evt", t);   // 0.3.8: never worth a failure, but counted (the capture trigger hook-error)
        }
        guideEnd();   // 0.3.6
        distReset();
    }

    /** The stock restart of the route guidance after a source change, with a line for each step and a catch of its own. */
    public static void restart(Object owner) {
        try {
            Log.i(TAG, "Route: source restart start");
            callStr("com.jmk.hud.Resub", "trace", "source-change");   // 0.7.1 late: the route guidance trace (log only)
            owner.getClass().getMethod("leafiaRestartRouteGuidance").invoke(owner);
            Log.i(TAG, "Route: source restart done");
        } catch (Throwable t) {
            Log.i(TAG, "Route: source restart failed " + t.getClass().getName());
        }
    }

    /** 0.3.6: the guidance ended: Guide (bar/, in the builds that have it) writes its "state=ended" line. By name, so this class still compiles and runs alone. */
    private static void guideEnd() {
        guideCall("end");
    }

    private static void guideCall(String name) {
        callNoArg("com.jmk.hud.Guide", name);
    }

    /** 0.6.9: reset CpDist (bar/, in the builds that have it) by name so Evt still compiles alone. */
    private static void distReset() {
        callNoArg("com.jmk.hud.CpDist", "reset");
    }

    /** 0.6.9: invokes a static no-arg method by class/method name so Evt/RawLanes never hard-link classes absent in HKMC_DiPO.tbt. */
    static void callNoArg(String cls, String method) {
        try {
            java.lang.reflect.Method m = Class.forName(cls).getDeclaredMethod(method);
            m.setAccessible(true);
            m.invoke(null);
        } catch (Throwable t) {
            // class absent in this build (e.g. HKMC_DiPO.tbt), or never worth a failure
        }
    }

    /** 0.7.1 late: invokes a static method (String) by class / method name, as callNoArg (a class absent in this build: nothing) */
    static void callStr(String cls, String method, String arg) {
        try {
            java.lang.reflect.Method m = Class.forName(cls).getDeclaredMethod(method, String.class);
            m.setAccessible(true);
            m.invoke(null, arg);
        } catch (Throwable t) {
            // class absent in this build (e.g. HKMC_DiPO.tbt), or never worth a failure
        }
    }

    /** 0.3.8: a Throwable caught in a hook: the capture trigger hook-error (Trig, in the builds that have it), by name for the same reason */
    static void err(String site, Throwable x) {
        try {
            java.lang.reflect.Method m = Class.forName("com.jmk.hud.Trig").getDeclaredMethod("err", String.class, Throwable.class);
            m.setAccessible(true);
            m.invoke(null, site, x);
        } catch (Throwable t) {
            // no Trig in this build, or never worth a failure
        }
    }


    /** 0.3.8 (the lane triggers, by name like the Guide calls): see Trig.laneEvent */
    static void laneEvent(int what, int a, int b, boolean good) {
        try {
            java.lang.reflect.Method m = Class.forName("com.jmk.hud.Trig").getDeclaredMethod("laneEvent", int.class, int.class, int.class, boolean.class);
            m.setAccessible(true);
            m.invoke(null, what, a, b, good);
        } catch (Throwable t) {
            // no Trig in this build
        }
    }

    /** the current maneuver's lane index (Trig), -1 when none or no Trig */
    static int curLane() {
        try {
            java.lang.reflect.Method m = Class.forName("com.jmk.hud.Trig").getDeclaredMethod("curLane");
            m.setAccessible(true);
            return ((Integer) m.invoke(null)).intValue();
        } catch (Throwable t) {
            return -1;
        }
    }

    /** 0.3.9: the last lane state of the route (Trig): 1 = lane guidance count (0x5201 item 17), 2 = lane guidance shown (item 18); -1 when none came or no Trig */
    static int curInfo(int which) {
        try {
            java.lang.reflect.Method m = Class.forName("com.jmk.hud.Trig").getDeclaredMethod("curInfo", int.class);
            m.setAccessible(true);
            return ((Integer) m.invoke(null, which)).intValue();
        } catch (Throwable t) {
            return -1;
        }
    }

    /** 0.3.10: the far-maneuver rule of the lane hold applies (Trig.holdFar), false when there is no Trig */
    static boolean holdFar(int idx, int cur) {
        try {
            java.lang.reflect.Method m = Class.forName("com.jmk.hud.Trig").getDeclaredMethod("holdFar", int.class, int.class);
            m.setAccessible(true);
            return ((Boolean) m.invoke(null, idx, cur)).booleanValue();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 0.3.10: Lanes sent / cleared (LaneStale), by name like the other calls into the bar classes: no LaneStale, nothing */
    static void laneSent(int idx) {
        try {
            java.lang.reflect.Method m = Class.forName("com.jmk.hud.LaneStale").getDeclaredMethod("sent", int.class);
            m.setAccessible(true);
            m.invoke(null, idx);
        } catch (Throwable t) {
            // no LaneStale in this build
        }
    }

    static void laneCleared() {
        try {
            java.lang.reflect.Method m = Class.forName("com.jmk.hud.LaneStale").getDeclaredMethod("cleared");
            m.setAccessible(true);
            m.invoke(null);
        } catch (Throwable t) {
            // no LaneStale in this build
        }
    }

    /** 0.3.22: the lead of the lane hold in ms (slot l; 0 = none or no Trig: nothing is played again) */
    static int laneLead() {
        try {
            java.lang.reflect.Method m = Class.forName("com.jmk.hud.Trig").getDeclaredMethod("laneLead");
            m.setAccessible(true);
            return ((Integer) m.invoke(null)).intValue();
        } catch (Throwable t) {
            return 0;
        }
    }

    /** the real lane hold is switched on (slot l of the local JMK service says hold; otherwise only observed) */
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

    /** The next line number (package: Resub counts its lines in the same sequence). */
    static int nextSeq() { return next(); }

    /** A plain token for the app: its letters and digits when it has only those, else "x" and eight hex digits of a hash. */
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

    /** Plain words only: letters, digits, dash; at most 24 characters (an app name is cut to its safe letters). */
    private static boolean ok(String s) { return s != null && s.matches("[A-Za-z0-9-]{1,24}"); }
}

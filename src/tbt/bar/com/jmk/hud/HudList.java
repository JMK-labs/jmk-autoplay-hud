package com.jmk.hud;

import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Method;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */



































public final class HudList {
    private static int noted = -1, taken = -2;


    static final String PROP_KA = "persist.gen5w.hud.f2ka.on";

    static final String PROP_SLOT3 = "persist.gen5w.hud.slot3.on";

    static final String PROP_DIST2 = "persist.gen5w.hud.dist2.on";

    static final long KA_MS = 2500L;

    static final String P_TURN_CFG = "persist.gen5w.hud.turn.cfg";
    private static long kaCfgAt = -1;
    private static long kaCfgMs = KA_MS;

    static final long PROP_MS = 3000L;

    static final long WIN_MS = 10L;

    static final long LOG_MS = 60000L;
    private static final String TAG = "JMKHUD";


    interface Env {
        long now();

        String prop(String key);
    }

    static Env env;

    private static boolean showing;
    private static long sentAt;
    private static boolean kaAsked;
    private static long writeAt = -1;
    private static String writeKind = "";
    private static int kaSends, wins;
    private static byte[] last;
    private static boolean tickAsked;
    private static int tickSends;
    private static String winLast = "";
    private static long logAt = -1;
    private static int logKa, logWins, logS3, logD2, logTick;
    private static final String[] KEYS = { PROP_KA, PROP_SLOT3, PROP_DIST2 };
    private static final long[] propAt = { -1, -1, -1 };
    private static final boolean[] propOn = new boolean[3];
    private static boolean propFailed;
    private static Method propM;
    private static int third;
    private static int thirdSent;
    private static int s3Sends;
    private static int nextM = -1;
    private static int shownNext;
    private static int d2F, d2I, d2Sends;

    private HudList() { }


    static synchronized void dist(int meters) {
        noted = meters;
    }


    static synchronized void reset() {
        noted = -1;
        taken = -2;
        showing = false;
        kaAsked = false;
        tickAsked = false;
        last = null;
        third = 0;
        thirdSent = 0;
        nextM = -1;
        shownNext = 0;
    }


    static synchronized boolean pending() {
        return noted >= 0 && noted != taken;
    }


    public static synchronized boolean force() {
        try {
            if (noted >= 0 && noted != taken) {
                taken = noted;
                return true;
            }
            if (third != thirdSent && on(1)) return true;
            return kaDue();
        } catch (Throwable t) {
            return false;
        }
    }


    private static boolean kaDue() {
        if (!showing || !on(0)) return false;
        if (phoneOff()) { offSeen(); return false; }
        long d = now() - sentAt;
        if (d >= 0 && d < kaMs()) return false;
        kaAsked = true;
        return true;
    }


    static long kaMs() {
        long t = now();
        if (kaCfgAt >= 0 && t - kaCfgAt >= 0 && t - kaCfgAt < PROP_MS) return kaCfgMs;
        kaCfgAt = t;
        kaCfgMs = KA_MS;
        String raw = readProp(P_TURN_CFG);
        if (raw.length() == 0 || raw.length() > 64) return kaCfgMs;
        String[] p = raw.split(";");
        if (p.length != 6) return kaCfgMs;
        try {
            long v = Long.parseLong(p[4].trim());
            kaCfgMs = v < 500L ? 500L : (v > 10000L ? 10000L : v);
        } catch (NumberFormatException ignored) {
            kaCfgMs = KA_MS;
        }
        return kaCfgMs;
    }



    private static boolean phoneOff() {
        try {
            return PhoneGate.offNoClear();
        } catch (Throwable t) {
            return false;
        }
    }




    private static void offSeen() {
        showing = false;
        kaAsked = false;
        tickAsked = false;
    }


    static synchronized void sent() {
        try {
            long t = now();
            wrote(t, "frame");
            showing = true;
            sentAt = t;
            if (kaAsked) {
                kaAsked = false;
                kaSends++;
            }
            logMaybe(t);
        } catch (Throwable x) {

        }
    }


    static synchronized void blanked(boolean wrote) {
        try {
            shownNext = 0;
            showing = false;
            kaAsked = false;
            tickAsked = false;
            last = null;
            if (wrote) {
                long t = now();
                wrote(t, "blank");
                logMaybe(t);
            }
        } catch (Throwable x) {

        }
    }


    public static synchronized void cp3Begin() {
        try {
            third = 0;
            nextM = -1;
        } catch (Throwable x) {

        }
    }


    public static synchronized void cp3(int pic) {
        try {
            third = pic >= 64 && pic <= 255 ? pic : 0;
        } catch (Throwable x) {

        }
    }


    public static synchronized void aa3(int pic) {
        cp3(pic);
    }





    public static synchronized byte[] frame(byte[] f) {
        try {
            thirdSent = third;
            if (f != null && f.length >= 4 && (f[0] & 0xff) == 0xf2) shownNext = f[1] >= 2 ? f[3] & 0xff : 0;
            if (f != null && f.length >= 2 && (f[0] & 0xff) == 0xf2 && f[1] != 0) last = f.clone();
            if (third <= 0 || f == null || f.length < 5 || (f[0] & 0xff) != 0xf2 || f[1] != 2 || f[4] != 0 || !on(1)) return f;
            byte[] o = f.clone();
            o[1] = 3;
            o[4] = (byte) third;
            last = o.clone();
            s3Sends++;
            logMaybe(now());
            return o;
        } catch (Throwable x) {
            return f;
        }
    }






    public static synchronized byte[] kaTick(int hudType) {
        try {
            if (hudType < 64 || !showing || last == null || !on(0)) return null;
            if (phoneOff()) { offSeen(); return null; }
            long d = now() - sentAt;
            if (d >= 0 && d < kaMs()) return null;
            tickAsked = true;
            return last.clone();
        } catch (Throwable x) {
            return null;
        }
    }


    public static synchronized void kaSent() {
        try {
            long t = now();
            wrote(t, "tick");
            sentAt = t;
            if (tickAsked) {
                tickAsked = false;
                tickSends++;
            }
            logMaybe(t);
        } catch (Throwable x) {

        }
    }


    public static synchronized void cpNext(int metres) {
        try {
            nextM = metres > 0 ? metres : -1;
        } catch (Throwable x) {

        }
    }


    public static synchronized void aaNext(int metres) {
        cpNext(metres);
    }





    public static synchronized int d2u(int u1) {
        d2F = 0;
        d2I = 0;
        try {
            if (shownNext == 0 || nextM <= 0 || (u1 != 0 && u1 != 1) || !on(2)) return 0;
            int u = 0;
            if (nextM < 1000) {
                d2I = nextM;
            } else {
                int tenths = (int) ((nextM + 50L) / 100L);
                int km = tenths / 10;
                int f = tenths % 10;
                if (km > 0xfff) {
                    km = 0xfff;
                    f = 9;
                }
                u = 1;
                d2F = f;
                d2I = km;
            }
            d2Sends++;
            logMaybe(now());
            return u;
        } catch (Throwable x) {
            d2F = 0;
            d2I = 0;
            return 0;
        }
    }


    public static synchronized int d2f() {
        return d2F;
    }


    public static synchronized int d2i() {
        return d2I;
    }


    private static void wrote(long t, String kind) {
        if (writeAt >= 0 && t - writeAt >= 0 && t - writeAt < WIN_MS) {
            wins++;
            winLast = writeKind + ">" + kind + "@" + (t - writeAt);
        }
        writeAt = t;
        writeKind = kind;
    }


    private static void logMaybe(long t) {
        if (kaSends == logKa && wins == logWins && s3Sends == logS3 && d2Sends == logD2 && tickSends == logTick) return;
        if (logAt >= 0 && t - logAt >= 0 && t - logAt < LOG_MS) return;
        logAt = t;
        logKa = kaSends;
        logWins = wins;
        logS3 = s3Sends;
        logD2 = d2Sends;
        logTick = tickSends;
        Log.i(TAG, "HudF2: ka=" + kaSends + (tickSends > 0 ? " tick=" + tickSends : "") + " win10=" + wins + (wins > 0 ? " last=" + winLast : "") + (s3Sends > 0 ? " s3=" + s3Sends : "")
                + (d2Sends > 0 ? " d2=" + d2Sends : ""));
    }

    private static long now() {
        Env e = env;
        return e != null ? e.now() : SystemClock.elapsedRealtime();
    }

    private static String readProp(String key) {
        String v = "";
        Env e = env;
        if (e != null) {
            v = e.prop(key);
        } else if (!propFailed) {
            try {
                Method m = propM;
                if (m == null) {
                    m = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class);
                    propM = m;
                }
                Object r = m.invoke(null, key, "");
                v = r == null ? "" : String.valueOf(r);
            } catch (Throwable x) {
                propFailed = true;
            }
        }
        return v == null ? "" : v.trim();
    }


    private static boolean on(int i) {
        long t = now();
        if (propAt[i] >= 0 && t - propAt[i] >= 0 && t - propAt[i] < PROP_MS) return propOn[i];
        propAt[i] = t;
        String v = readProp(KEYS[i]);
        propOn[i] = "1".equals(v) || "true".equalsIgnoreCase(v);
        return propOn[i];
    }


    static synchronized void testReset() {
        noted = -1;
        taken = -2;
        showing = false;
        sentAt = 0;
        kaAsked = false;
        writeAt = -1;
        writeKind = "";
        kaSends = 0;
        wins = 0;
        winLast = "";
        logAt = -1;
        logKa = 0;
        logWins = 0;
        logS3 = 0;
        for (int i = 0; i < KEYS.length; i++) {
            propAt[i] = -1;
            propOn[i] = false;
        }
        propFailed = false;
        kaCfgAt = -1;
        kaCfgMs = KA_MS;
        third = 0;
        thirdSent = 0;
        s3Sends = 0;
        logD2 = 0;
        nextM = -1;
        shownNext = 0;
        d2F = 0;
        d2I = 0;
        d2Sends = 0;
        last = null;
        tickAsked = false;
        tickSends = 0;
        logTick = 0;
    }

    static synchronized int tickSends() {
        return tickSends;
    }

    static synchronized int d2Sends() {
        return d2Sends;
    }

    static synchronized int s3Sends() {
        return s3Sends;
    }

    static synchronized int kaSends() {
        return kaSends;
    }

    static synchronized int wins() {
        return wins;
    }
}

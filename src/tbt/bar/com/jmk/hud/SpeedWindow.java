package com.jmk.hud;

import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud 0.3.4 (AGPL-3.0, as this package; JMK's own code). The distance D from which a turn is drawn near (the "big picture" and the distance bar):
 * a fixed value the owner can set, or one that follows the speed. Near asks {@link #general()} for the window of an ordinary turn (the expressway rows keep their own).
 *
 * Settings (system properties, written by the settings service from the menu's config; nothing set = the defaults):
 *   persist.gen5w.hud.ar.dist       the fixed window
 *   persist.gen5w.hud.ar.speed      1 = follow the speed, else fixed
 *   persist.gen5w.hud.ar.low.kmh    at or below this speed: low.m
 *   persist.gen5w.hud.ar.low.m      the window at the low speed
 *   persist.gen5w.hud.ar.high.kmh   at or above this speed: high.m
 *   persist.gen5w.hud.ar.high.m     the window at the high speed
 * The ranges, the steps and the defaults of these settings come from the local JMK service ({@link Vals}, slot s); without that slot the stock window of Near is used and the settings
 * are not looked at. Between the two speeds the window grows in a straight line, rounded to the window step. A value that is not valid is the default; low.kmh not under high.kmh = fixed.
 *
 * The speed is read from the head unit's system service (com.hkmc.micom.ISystemService.getVehicleSpeed, km/h) by one thread of its own, once a second, only
 * while a window was asked for in the last 15 s; it ends by itself. No reading yet, or one that fails = the fixed window.
 *
 * Log (JMKHUD): "Near: window <m> (fixed|speed <v> km/h)" when the window moves by 50 m or more (at most one line per 2 s), "Near: speed reader ok|failed <class>" once, and
 * "EVT ar-speed res=ok|fail" with it (counted per day: "ar window: speed reader").
 * Nothing here ever throws.
 */
public final class SpeedWindow {
    private static final String TAG = "JMKHUD";
    static final long PROP_TTL_MS = 3000L, SAMPLE_MS = 1000L, IDLE_MS = 15000L, LOG_GAP_MS = 2000L;

    /** where the settings and the speed come from (the JVM tests put their own) */
    interface Source {
        String prop(String key);

        /** km/h, or a negative number when there is no reading */
        int speed();
    }

    private static volatile Source source;
    private static final Object LOCK = new Object();
    private static long propAt = -PROP_TTL_MS * 2;
    private static int fixed, lowKmh, lowM, highKmh, highM;
    private static boolean follow;
    private static volatile int speed = -1;
    private static long usedAt = -IDLE_MS * 2;
    private static boolean sampling;
    private static int lastLogged = -1;
    private static long lastLogAt = -LOG_GAP_MS * 2;
    private static boolean readerLogged;

    private SpeedWindow() { }

    /** a plain clock for the tests (set >= 0) */
    static long clock = -1L;

    static long now() {
        return clock >= 0 ? clock : SystemClock.elapsedRealtime();
    }

    // ------------------------------------------------------------------------------------------------ the rules
    /** within the slot's range of metres and on its step, else the default */
    static int parseMeters(Vals.S sl, String s, int def) {
        int v = num(s);
        return v >= sl.min && v <= sl.max && v % sl.step == 0 ? v : def;
    }

    /** within the slot's range of km/h and on its step, else the default */
    static int parseKmh(Vals.S sl, String s, int def) {
        int v = num(s);
        return v >= 0 && v <= sl.maxKmh && v % sl.kmhStep == 0 ? v : def;
    }

    private static int num(String s) {
        try {
            return s == null || s.length() == 0 || s.length() > 6 ? -1 : Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** the window for a speed: low.m up to low.kmh, high.m from high.kmh, a straight line between, rounded to the window step, within the slot's range */
    static int interpolate(Vals.S sl, int kmh, int lowKmh, int lowM, int highKmh, int highM) {
        if (kmh <= lowKmh) return lowM;
        if (kmh >= highKmh) return highM;
        long num = (long) lowM * (highKmh - lowKmh) + (long) (highM - lowM) * (kmh - lowKmh);
        long den = (long) (highKmh - lowKmh);
        int m = (int) ((num + den / 2) / den);          // rounded to the metre ...
        m = (m + sl.step / 2) / sl.step * sl.step;     // ... and to the window step
        return Math.max(sl.min, Math.min(sl.max, m));
    }

    // ------------------------------------------------------------------------------------------------ the one entry
    /** the window (m) of an ordinary turn: the fixed one, or the one for the speed now */
    public static int general() {
        try {
            Vals.S sl = Vals.s();
            if (sl == null) return Near.D_GENERAL;     // no slot: the stock window, the settings are not looked at
            long t = now();
            boolean sp;
            int f, lk, lm, hk, hm;
            synchronized (LOCK) {
                if (t - propAt >= PROP_TTL_MS) load(t, sl);
                sp = follow;
                f = fixed;
                lk = lowKmh;
                lm = lowM;
                hk = highKmh;
                hm = highM;
                if (sp) usedAt = t;
            }
            if (!sp) return note(f, -1, t);
            startSampler(t);
            int v = speed;
            if (v < 0) return note(f, -1, t);
            return note(interpolate(sl, v, lk, lm, hk, hm), v, t);
        } catch (Throwable x) {
            return Near.D_GENERAL;
        }
    }

    private static void load(long t, Vals.S sl) {
        propAt = t;
        Source s = source();
        fixed = parseMeters(sl, s.prop("persist.gen5w.hud.ar.dist"), sl.fixed);
        int lk = parseKmh(sl, s.prop("persist.gen5w.hud.ar.low.kmh"), sl.lowKmh);
        int hk = parseKmh(sl, s.prop("persist.gen5w.hud.ar.high.kmh"), sl.highKmh);
        lowM = parseMeters(sl, s.prop("persist.gen5w.hud.ar.low.m"), sl.lowM);
        highM = parseMeters(sl, s.prop("persist.gen5w.hud.ar.high.m"), sl.highM);
        lowKmh = lk;
        highKmh = hk;
        follow = "1".equals(s.prop("persist.gen5w.hud.ar.speed")) && lk < hk;
    }

    private static int note(int m, int kmh, long t) {
        synchronized (LOCK) {
            if (Math.abs(m - lastLogged) < 50 || t - lastLogAt < LOG_GAP_MS) return m;
            lastLogged = m;
            lastLogAt = t;
        }
        try {
            Log.i(TAG, "Near: window " + m + (kmh >= 0 ? " (speed " + kmh + " km/h)" : " (fixed)"));
        } catch (Throwable x) {
            // never worth a failure
        }
        return m;
    }

    // ------------------------------------------------------------------------------------------------ the speed
    private static void startSampler(long t) {
        synchronized (LOCK) {
            if (sampling) return;
            sampling = true;
        }
        Thread th = new Thread(new Runnable() {
            public void run() {
                try {
                    while (true) {
                        int v = source().speed();
                        speed = v;
                        reader(v >= 0, null);
                        try {
                            Thread.sleep(SAMPLE_MS);
                        } catch (InterruptedException e) {
                            break;
                        }
                        synchronized (LOCK) {
                            if (now() - usedAt > IDLE_MS) {
                                sampling = false;
                                speed = -1;
                                return;
                            }
                        }
                    }
                } catch (Throwable x) {
                    reader(false, x.getClass().getName());
                }
                synchronized (LOCK) {
                    sampling = false;
                    speed = -1;
                }
            }
        }, "jmk-speed");
        th.setDaemon(true);
        th.start();
    }

    private static void reader(boolean ok, String why) {
        synchronized (LOCK) {
            if (readerLogged) return;
            if (!ok && why == null) return;     // one failed read is not yet an answer
            readerLogged = true;
        }
        try {
            Log.i(TAG, "Near: speed reader " + (ok ? "ok" : "failed " + why));
            Log.i(TAG, "EVT ar-speed res=" + (ok ? "ok" : "fail") + " seq=" + EvtLine.next() + " pid=" + android.os.Process.myPid());
        } catch (Throwable x) {
            // never worth a failure
        }
    }

    /**
     * 0.3.8: the vehicle speed for the capture triggers (Trig): km/h, or a negative number without a reading. Asking keeps the sampler alive (it runs while something asked in the
     * last 15 s), so a guidance that is live and asks every 5 s has the speed once a second.
     */
    public static int kmh() {
        try {
            long t = now();
            synchronized (LOCK) { usedAt = t; }
            startSampler(t);
            return speed;
        } catch (Throwable x) {
            return -1;
        }
    }

    /** 0.3.8: a system property through the same source (Trig's thresholds), "" when it is not set */
    static String prop(String key) {
        try {
            String v = source().prop(key);
            return v == null ? "" : v;
        } catch (Throwable x) {
            return "";
        }
    }

    private static Source source() {
        Source s = source;
        if (s == null) {
            s = new Real();
            source = s;
        }
        return s;
    }

    /** the head unit: SystemProperties by name, the system service by reflection (nothing is linked: the class may be missing, then there is no reading) */
    private static final class Real implements Source {
        private Method get, speedM;
        private Object service;
        private boolean serviceFailed;

        public String prop(String key) {
            try {
                if (get == null) get = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class);
                return (String) get.invoke(null, key, "");
            } catch (Throwable x) {
                return "";
            }
        }

        public int speed() {
            try {
                if (service == null) {
                    if (serviceFailed) return -1;
                    String name = (String) Class.forName("com.hkmc.Service").getField("SYSTEM_SERVICE").get(null);
                    Object binder = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, name);
                    if (binder == null) return -1;
                    Class<?> k = Class.forName("com.hkmc.micom.ISystemService");
                    service = Class.forName("com.hkmc.micom.ISystemService$Stub").getMethod("asInterface", Class.forName("android.os.IBinder")).invoke(null, binder);
                    speedM = k.getMethod("getVehicleSpeed");
                }
                Object r = speedM.invoke(service);
                return r instanceof Integer ? ((Integer) r).intValue() : -1;
            } catch (Throwable x) {
                service = null;
                Throwable c = x instanceof java.lang.reflect.InvocationTargetException && x.getCause() != null ? x.getCause() : x;
                // a class or method this head unit does not have is final; a call that failed (the service not up yet, a dead binder) is tried again at the next sample
                if (c instanceof ClassNotFoundException || c instanceof NoSuchMethodException || c instanceof NoSuchFieldException) serviceFailed = true;
                reader(false, c.getClass().getName());
                return -1;
            }
        }
    }

    /** test seam: is the sampler thread alive */
    static boolean sampling() {
        synchronized (LOCK) {
            return sampling;
        }
    }

    /** test seam: forget everything and use this source */
    static void reset(Source s) {
        synchronized (LOCK) {
            source = s;
            propAt = -PROP_TTL_MS * 2;
            fixed = 0;
            lowKmh = 0;
            lowM = 0;
            highKmh = 0;
            highM = 0;
            follow = false;
            speed = -1;
            usedAt = -IDLE_MS * 2;
            sampling = false;
            lastLogged = -1;
            lastLogAt = -LOG_GAP_MS * 2;
            readerLogged = false;
        }
    }
}

package com.jmk.hud;

import android.os.SystemClock;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */




















public final class SlanesNext {
    static final String KEY_CUR = "sys.jmk.hud.aacur";
    static final String KEY_NEXT = "sys.jmk.hud.aanext";

    static final String KEY_TURN = "sys.jmk.hud.aaturn";

    static final String KEY_HINT = "sys.leafia.aa";
    static final String PROP_ON = "persist.gen5w.hud.slanes.on", PROP_HOLD = "persist.gen5w.hud.slhold";
    static final int RISE_M = 20;
    static final String PROP_REC = "persist.gen5w.hud.slanes.rec";
    static final String PROP_V2_ON = "persist.gen5w.hud.slv2.on";
    static final long PROP_MS = 1000L;
    static final long MIN_MS = 250L;
    static final long FRESH_MS = 5000L;

    static final int ACTIVE = 1;

    interface Env {
        String get(String key);
        void set(String key, String value);
        long nowMs();

        int field(Object mgr, String name, int index) throws Exception;
    }

    private static final class AndroidEnv implements Env {
        private Method getM, setM;
        private boolean resolved;

        private void resolve() {
            if (resolved) return;
            resolved = true;
            try {
                Class<?> c = Class.forName("android.os.SystemProperties");
                getM = c.getMethod("get", String.class, String.class);
                setM = c.getMethod("set", String.class, String.class);
            } catch (Throwable t) {
                getM = null;
                setM = null;
            }
        }

        public String get(String key) {
            try {
                resolve();
                if (getM == null) return "";
                Object r = getM.invoke(null, key, "");
                return r == null ? "" : String.valueOf(r).trim();
            } catch (Throwable t) {
                return "";
            }
        }

        public void set(String key, String value) {
            try {
                resolve();
                if (setM != null) setM.invoke(null, key, value);
            } catch (Throwable t) {

            }
        }

        public long nowMs() {
            try {
                return SystemClock.elapsedRealtime();
            } catch (Throwable t) {
                return 0L;
            }
        }

        public int field(Object mgr, String name, int index) throws Exception {
            Field f = mgr.getClass().getDeclaredField(name);
            f.setAccessible(true);
            if (index < 0) return f.getInt(mgr);
            return ((int[]) f.get(mgr))[index];
        }
    }


    static final class Slot {
        final String key;
        String last;
        long at = Long.MIN_VALUE;
        boolean written;

        Slot(String key) {
            this.key = key;
        }
    }

    static Env env = new AndroidEnv();
    private static final Slot CUR = new Slot(KEY_CUR), NEXT = new Slot(KEY_NEXT), TURN = new Slot(KEY_TURN);
    private static boolean turnOn;

    private static long turnId;
    private static String turnWhat;
    private static int turnLeast;
    private static long propAt = Long.MIN_VALUE;
    private static boolean on;
    private static boolean v2On;

    private SlanesNext() {
    }


    private static boolean on(long now) {
        if (propAt == Long.MIN_VALUE || now - propAt >= PROP_MS || now < propAt) {
            propAt = now;
            on = "1".equals(env.get(PROP_REC));
            v2On = on && "1".equals(env.get(PROP_V2_ON));
            turnOn = "1".equals(env.get(PROP_ON)) && !"0;0".equals(env.get(PROP_HOLD));
        }
        if (!turnOn) noTurn();
        if (!on) {
            clear(CUR);
            clear(NEXT);
        }
        return on;
    }

    private static void clear(Slot s) {
        if (!s.written) return;
        s.written = false;
        s.last = null;
        s.at = Long.MIN_VALUE;
        env.set(s.key, "");
    }

    private static void write(Slot s, long now, String body) {
        if (s.at != Long.MIN_VALUE && now >= s.at) {
            if (now - s.at < MIN_MS) return;
            if (body.equals(s.last) && now - s.at < FRESH_MS) return;
        }
        if (now <= 0) return;
        env.set(s.key, "1;" + now + ";" + body);
        s.written = true;
        s.last = body;
        s.at = now;
    }


    public static synchronized void cur(Object mgr) {
        try {
            long now = env.nowMs();
            if (mgr == null) return;
            boolean rec = on(now);
            if (!rec && !turnOn) return;
            String body = env.field(mgr, "mEvent", -1) + ";" + env.field(mgr, "mTurnSide", -1) + ";" + env.field(mgr, "mDisplayType", -1);
            if (turnOn) turn(now, body);
            if (!rec) return;
            if (v2On) {
                int kmh = readKmh();
                if (kmh >= 0) body = body + ";" + kmh;
            }
            write(CUR, now, body);
        } catch (Throwable t) {

        }
    }


    private static void turn(long now, String what) {
        int m = metres(env.get(KEY_HINT));
        if (turnId == 0 || !what.equals(turnWhat) || (m > 0 && turnLeast > 0 && m > turnLeast + RISE_M)) {
            turnId = Math.max(now, turnId + 1);
            turnWhat = what;
            turnLeast = m;
            TURN.at = Long.MIN_VALUE;
        } else if (m > 0 && (turnLeast <= 0 || m < turnLeast)) turnLeast = m;
        write(TURN, now, String.valueOf(turnId));
    }

    private static void noTurn() {
        clear(TURN);
        turnWhat = null;
        turnLeast = 0;
    }


    static int metres(String hint) {
        try {
            String[] a = hint.split(";", -1);
            return a.length == 12 ? Math.max(0, Integer.parseInt(a[6])) : 0;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static int readKmh() {
        try {
            Method m = Class.forName("com.jmk.hud.SpeedWindow").getDeclaredMethod("kmh");
            m.setAccessible(true);
            Object r = m.invoke(null);
            return r instanceof Number ? ((Number) r).intValue() : -1;
        } catch (Throwable t) {
            return -1;
        }
    }


    public static synchronized void ahead(Object mgr) {
        try {
            long now = env.nowMs();
            if (mgr == null || !on(now)) return;
            write(NEXT, now, env.field(mgr, "mAheadEv", 0) + ";" + env.field(mgr, "mAheadSide", 0) + ";" + env.field(mgr, "mAheadMeters", 0));
        } catch (Throwable t) {

        }
    }






    public static synchronized void list(int n) {
        try {
            if (n <= 0) clear(NEXT);
        } catch (Throwable t) {

        }
    }


    public static synchronized void status(int st) {
        try {
            if (st != ACTIVE) {
                clear(CUR);
                clear(NEXT);
                noTurn();
            }
        } catch (Throwable t) {

        }
    }


    public static synchronized void release() {
        try {
            clear(CUR);
            clear(NEXT);
            noTurn();
        } catch (Throwable t) {

        }
    }


    static synchronized void reset(Env e) {
        env = e;
        propAt = Long.MIN_VALUE;
        on = false;
        v2On = turnOn = false;
        turnId = 0;
        turnWhat = null;
        turnLeast = 0;
        for (Slot s : new Slot[] { CUR, NEXT, TURN }) {
            s.last = null;
            s.at = Long.MIN_VALUE;
            s.written = false;
        }
    }
}

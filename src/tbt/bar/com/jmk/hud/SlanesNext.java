package com.jmk.hud;

import android.os.SystemClock;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud 0.8.0 (AGPL-3.0, JMK clean-room; PROCESS-FLOWS 6y.4): Android Auto's maneuvers for StockLanes' recommended
 * lane, from GPM (GpmNaviTBTManager) to the Navi process on two keys of our own (LeafiaGuide.parse refuses a hint that does not have exactly 12 fields, so Leafia's
 * own hint key is not touched).
 *
 *   {@link #KEY_CUR}  = "1;<elapsedRealtime ms>;<event>;<side>;<far icon>"   the turn now (mEvent, mTurnSide, mDisplayType): {@link #cur(Object)} in updateTBTInfo,
 *                       right after LeafiaGuide.aaTbt (the hint's bt is that far icon: StockLanes takes the record only when the two agree)
 *   {@link #KEY_NEXT} = "1;<elapsedRealtime ms>;<event>;<side>;<metres>"     ahead entry 0 (mAheadEv[0], mAheadSide[0], mAheadMeters[0]): {@link #ahead(Object)} in
 *                       sendClusterAhead where the stock sets mHudNext; a list without entry 0 clears it ({@link #list(int)}): no next turn = no value; so do
 *                       an ahead list that ends with no entry (onAheadEnd(n <= 0)) and one with no ok entry (sendClusterAhead's early return)
 *
 * Written only while persist.gen5w.hud.slanes.rec = "1" (lp-settings.sh: hud_slanes, slanes_on, slanes_rec and the kill switch hud_slrec; read at most once a second);
 * off: nothing written, a value of ours cleared once. A record is written when it changes or 5 s after its last write, never twice within 250 ms. Both cleared at a
 * status other than ACTIVE (onStatus: rerouting 3, inactive) and when the guidance is released (releaseGuidance). The fields are read by name (a missing field: nothing
 * written). Any Throwable: nothing. No thread, handler or timer.
 */
public final class SlanesNext {
    static final String KEY_CUR = "sys.jmk.hud.aacur";
    static final String KEY_NEXT = "sys.jmk.hud.aanext";
    static final String PROP_REC = "persist.gen5w.hud.slanes.rec";
    static final String PROP_V2_ON = "persist.gen5w.hud.slv2.on";
    static final long PROP_MS = 1000L;
    static final long MIN_MS = 250L;
    static final long FRESH_MS = 5000L;
    /** Android Auto's navigation status ACTIVE */
    static final int ACTIVE = 1;

    interface Env {
        String get(String key);
        void set(String key, String value);
        long nowMs();
        /** an int field of the manager by name, or an element of an int[] field (index >= 0); throws when missing */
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
                // nothing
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

    /** one key's last write */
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
    private static final Slot CUR = new Slot(KEY_CUR), NEXT = new Slot(KEY_NEXT);
    private static long propAt = Long.MIN_VALUE;
    private static boolean on;
    private static boolean v2On;

    private SlanesNext() {
    }

    /** the switch, at most once a second; off clears what we wrote, once */
    private static boolean on(long now) {
        if (propAt == Long.MIN_VALUE || now - propAt >= PROP_MS || now < propAt) {
            propAt = now;
            on = "1".equals(env.get(PROP_REC));
            v2On = on && "1".equals(env.get(PROP_V2_ON));
        }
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

    /** updateTBTInfo, right after LeafiaGuide.aaTbt: the turn now (mEvent, mTurnSide, mDisplayType) + optional 6th field vehicle speed km/h (ONLY when hud_slv2 is ON). */
    public static synchronized void cur(Object mgr) {
        try {
            long now = env.nowMs();
            if (mgr == null || !on(now)) return;
            String body = env.field(mgr, "mEvent", -1) + ";" + env.field(mgr, "mTurnSide", -1) + ";" + env.field(mgr, "mDisplayType", -1);
            if (v2On) {
                int kmh = readKmh();
                if (kmh >= 0) body = body + ";" + kmh;
            }
            write(CUR, now, body);
        } catch (Throwable t) {
            // nothing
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

    /** sendClusterAhead, where the stock sets mHudNext from ahead entry 0: that entry (mAheadEv[0], mAheadSide[0], mAheadMeters[0]) */
    public static synchronized void ahead(Object mgr) {
        try {
            long now = env.nowMs();
            if (mgr == null || !on(now)) return;
            write(NEXT, now, env.field(mgr, "mAheadEv", 0) + ";" + env.field(mgr, "mAheadSide", 0) + ";" + env.field(mgr, "mAheadMeters", 0));
        } catch (Throwable t) {
            // nothing
        }
    }

    /**
     * No next turn: our next value cleared, nothing written. Called with sendClusterAhead's ahead entry 0 ok flag (where the stock tests it), with its count of ok entries
     * (before its early return at none) and with onAheadEnd's count (at its entry): 0 or less = none (the two later paths left the turn just passed's
     * next behind for up to 15 s).
     */
    public static synchronized void list(int n) {
        try {
            if (n <= 0) clear(NEXT);
        } catch (Throwable t) {
            // nothing
        }
    }

    /** onStatus entry: anything but ACTIVE (rerouting, inactive) clears both (the route ended or is being made again) */
    public static synchronized void status(int st) {
        try {
            if (st != ACTIVE) {
                clear(CUR);
                clear(NEXT);
            }
        } catch (Throwable t) {
            // nothing
        }
    }

    /** releaseGuidance entry: the guidance is over, both cleared */
    public static synchronized void release() {
        try {
            clear(CUR);
            clear(NEXT);
        } catch (Throwable t) {
            // nothing
        }
    }

    /** Tests only. */
    static synchronized void reset(Env e) {
        env = e;
        propAt = Long.MIN_VALUE;
        on = false;
        v2On = false;
        for (Slot s : new Slot[] { CUR, NEXT }) {
            s.last = null;
            s.at = Long.MIN_VALUE;
            s.written = false;
        }
    }
}

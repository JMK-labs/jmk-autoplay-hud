package com.jmk.hud;

import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Method;

/**
 * HUD 0.7.1 (opt-in hud_v040facts -> persist.gen5w.hud.v040facts.on): the CarPlay maneuver facts on a DiPO whose stock field names differ from the build
 * the DiPO pack was made on (the firmware V040 DiPO: the pack is ported there, its direct field references are renamed by the porter, but a field NAME
 * in a string is not).
 *
 * <p>LeafiaCpStandard reads the stock route guidance by reflection with the base build's names (field(Object, String): u "Am", c "bd" / "ba" / "aR",
 * the maneuver "DM" / "DR" / "DS" / "DU"). On V040 those names belong to other fields (u "Am" is a Semaphore there), so facts() gives null for every update:
 * no table picture rule, no near layout, no "EVT cp-turn" / "EVT cp-desc" line.
 *
 * <p>{@link #get}, called at the head of LeafiaCpStandard.field (h41_wire wire_dipo step 1c), answers those names through the static accessors the pack adds
 * to the stock classes (e/u jmkAm, e/c jmkBd / jmkAr / jmkBa, e/v jmkFields): direct field reads in bytecode, which the porter renames with the build.
 * null = not answered here (switch off, another name, no accessor on that class, a failure): LeafiaCpStandard's own reflection goes on as before.
 *
 * <p>Rule 14: runs on the DiPO thread of the update, inside LeafiaCpStandard's lock; no thread, no Binder; the switch is SystemProperties.get by
 * reflection, read at most every 3 s; every failure gives null (the stock path).
 */
public final class CpFields {
    private static final String TAG = "JMKHUD";
    /** 30 B */
    static final String P_ON = "persist.gen5w.hud.v040facts.on";
    static final long PROP_MS = 3000L;

    /** the switch's source: the tests put their own */
    interface PropSource {
        String get(String key);
    }

    static final PropSource REAL = new PropSource() {
        private Method getM;
        private boolean failed;

        public String get(String key) {
            if (failed) return "";
            try {
                if (getM == null) getM = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class);
                Object v = getM.invoke(null, key, "");
                return v == null ? "" : String.valueOf(v);
            } catch (Throwable t) {
                failed = true;
                return "";
            }
        }
    };
    static volatile PropSource props = REAL;

    private static long readAt = Long.MIN_VALUE;
    private static boolean on;
    /** one log line per state of the switch and per accessor that is missing (numbers and names only) */
    private static boolean loggedOn;
    private static final java.util.HashMap<String, Method> METHODS = new java.util.HashMap<String, Method>();
    private static final java.util.HashSet<String> MISSING = new java.util.HashSet<String>();

    private CpFields() {
    }

    static synchronized boolean on() {
        long now = SystemClock.elapsedRealtime();
        if (readAt != Long.MIN_VALUE && now - readAt >= 0 && now - readAt < PROP_MS) return on;
        readAt = now;
        String v = props.get(P_ON);
        v = v == null ? "" : v.trim();
        on = "1".equals(v) || "true".equalsIgnoreCase(v);
        return on;
    }

    /**
     * LeafiaCpStandard.field(o, name), its head: the field's value through the stock class's accessor (boxed for an int), or null to let the stock
     * reflection go on.
     */
    public static Object get(Object o, String name) {
        try {
            if (o == null || name == null || !on()) return null;
            String acc;
            int idx = -1;
            if ("Am".equals(name)) acc = "jmkAm";
            else if ("bd".equals(name)) acc = "jmkBd";
            else if ("aR".equals(name)) acc = "jmkAr";
            else if ("ba".equals(name)) acc = "jmkBa";
            else if ("DM".equals(name)) { acc = "jmkFields"; idx = 0; }
            else if ("DR".equals(name)) { acc = "jmkFields"; idx = 1; }
            else if ("DS".equals(name)) { acc = "jmkFields"; idx = 2; }
            else if ("DU".equals(name)) { acc = "jmkFields"; idx = 3; }
            else return null;
            Method m = accessor(o.getClass(), acc);
            if (m == null) return null;
            Object v = m.invoke(null, o);
            if (idx < 0) return v;
            if (!(v instanceof int[]) || ((int[]) v).length <= idx) return null;
            return Integer.valueOf(((int[]) v)[idx]);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Method accessor(Class<?> k, String acc) {
        String key = k.getName() + "." + acc;
        synchronized (METHODS) {
            Method m = METHODS.get(key);
            if (m != null) return m;
            if (MISSING.contains(key)) return null;
            try {
                m = k.getMethod(acc, k);
                METHODS.put(key, m);
                if (!loggedOn) {
                    loggedOn = true;
                    Log.i(TAG, "Turn: cp facts through the stock accessors (hud_v040facts)");
                }
                return m;
            } catch (Throwable t) {
                MISSING.add(key);
                Log.w(TAG, "Turn: cp facts accessor missing: " + acc + " (the stock reflection goes on)");
                return null;
            }
        }
    }

    /** tests */
    static synchronized void reset() {
        readAt = Long.MIN_VALUE;
        on = false;
        loggedOn = false;
        synchronized (METHODS) {
            METHODS.clear();
            MISSING.clear();
        }
    }
}

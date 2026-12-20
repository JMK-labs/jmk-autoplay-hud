package com.leafia.kr;

import java.lang.reflect.Field;
import java.util.Map;

/**
 * Test stand-in for Leafia's LeafiaCpStandard.facts (private, called by TurnsOut / Word by reflection).
 * FACTS set: the facts of this update as the test sets them ({type, side, junction, exit, known, state, metres}), the older cases.
 * FACTS null (HUD 0.7.1, hud_v040facts): the update read from the stock objects the way the pack's class reads them, by the base build's field NAMES through
 * field(o, name), whose head is CpFields.get as h41_wire wire_dipo step 1c puts it there: u "Am" (map by id, then by maneuver index), c "bd" (index list,
 * [0] = current) / "aR" (state), the maneuver "DM" "DR" "DS" "DU" (type, side, junction, exit angle). A name that is another field (V040: u.Am is a
 * Semaphore) gives null; a name that is no field throws, as getDeclaredField does. known: KNOWN (the phone's angle was seen); metres: -1 (not compared here).
 */
public class LeafiaCpStandard {
    public static int[] FACTS;
    public static int KNOWN = 1;

    private static int[] facts(Object u, Object id, Object c) throws Exception {
        if (FACTS != null) return FACTS;
        if (u == null || id == null || c == null) return null;
        Object all = field(u, "Am");
        if (!(all instanceof Map)) return null;
        Object byIndex = ((Map<?, ?>) all).get(id);
        if (!(byIndex instanceof Map)) return null;
        Object list = field(c, "bd");
        if (!(list instanceof int[]) || ((int[]) list).length == 0 || ((int[]) list)[0] < 0) return null;
        Object v = ((Map<?, ?>) byIndex).get(Integer.valueOf(((int[]) list)[0]));
        if (v == null) return null;
        return new int[] { integer(v, "DM"), integer(v, "DR"), integer(v, "DS"), integer(v, "DU"), KNOWN, integer(c, "aR"), -1 };
    }

    private static Object field(Object o, String name) throws Exception {
        Object r = com.jmk.hud.CpFields.get(o, name);
        if (r != null) return r;
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    private static int integer(Object o, String name) throws Exception {
        Object v = field(o, name);
        if (!(v instanceof Integer)) throw new IllegalStateException(name + " is not an int");
        return ((Integer) v).intValue();
    }
}

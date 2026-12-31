package com.leafia.kr;

import java.lang.reflect.Field;
import java.util.Map;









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

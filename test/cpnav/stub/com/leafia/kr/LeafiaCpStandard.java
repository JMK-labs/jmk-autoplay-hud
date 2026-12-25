package com.leafia.kr;

import java.util.WeakHashMap;

/** test stub: the static map of angles CpNavBridge reads by name; it says whether the reader held this class's lock (as the real class's own methods do) */
public final class LeafiaCpStandard {
    public static int locked, open;
    private static final WeakHashMap<Object, Integer> ANGLE = new WeakHashMap<Object, Integer>() {
        @Override public Integer get(Object k) {
            if (Thread.holdsLock(LeafiaCpStandard.class)) locked++; else open++;
            return super.get(k);
        }
    };

    public static synchronized void put(Object man, int a) { ANGLE.put(man, Integer.valueOf(a)); }
}

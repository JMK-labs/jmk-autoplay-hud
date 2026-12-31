package com.leafia.kr;

import java.util.WeakHashMap;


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

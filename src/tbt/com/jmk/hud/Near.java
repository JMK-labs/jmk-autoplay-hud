package com.jmk.hud;

import java.lang.reflect.Field;
import java.util.WeakHashMap;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */






























public final class Near {

    static final int WINDOW = 457;

    static final int EXIT_MARGIN = 50;

    static final int NEW_TURN_JUMP = 100;

    static final int PASS_NEAR = 30, PASS_RISE = 20;

    static final int RISE_MIN = 10;
    static final long RISE_MS = 500L;

    static final int MAX_TRACKED = 64;

    static final int ROUTE_SET = 1;


    static long clock = -1L;

    private Near() {
    }

    static long now() {
        return clock >= 0 ? clock : System.nanoTime() / 1000000L;
    }


    static int window(boolean[] on, int meters) {
        if (meters <= WINDOW) {
            on[0] = true;
            return meters;
        }
        if (on[0] && meters <= WINDOW + EXIT_MARGIN) return WINDOW;
        on[0] = false;
        return meters;
    }


    private static int aaEvent = -1, aaSide = -1, aaLast = -1;
    private static final boolean[] AA_ON = new boolean[1];


    public static synchronized int aa(int event, int side, int meters) {
        try {
            if (meters < 0) return meters;
            if (event != aaEvent || side != aaSide || (aaLast >= 0 && meters > aaLast + NEW_TURN_JUMP)) AA_ON[0] = false;
            aaEvent = event;
            aaSide = side;
            aaLast = meters;
            return window(AA_ON, meters);
        } catch (Throwable t) {
            return meters;
        }
    }


    public static synchronized void aaForget() {
        aaEvent = -1;
        aaSide = -1;
        aaLast = -1;
        AA_ON[0] = false;
    }



    static final class Cp {
        boolean keyed;
        int index, type;

        int last = -1;

        int shown = -1;
        final boolean[] on = new boolean[1];

        int jump = -1;

        boolean rose;
        long roseAt;

        boolean putOff;
        int putOffIndex, putOffType;

        void forget() {
            keyed = false;
            last = -1;
            shown = -1;
            on[0] = false;
            jump = -1;
            rose = false;
            putOff = false;
        }
    }

    private static final WeakHashMap<Object, Cp> CP = new WeakHashMap<Object, Cp>();
    private static Class<?> bdClass;
    private static Field bdField;


    static int index(Object c) throws Exception {
        Class<?> k = c.getClass();
        if (k != bdClass) {
            Field f = k.getDeclaredField("bd");
            f.setAccessible(true);
            bdField = f;
            bdClass = k;
        }
        Object v = bdField.get(c);
        if (!(v instanceof int[])) return -1;
        int[] list = (int[]) v;
        return list.length == 0 ? -1 : list[0];
    }






    public static synchronized int cp(Object c, int[] facts, int meters) {
        try {
            if (c == null || facts == null || facts.length < 6) return meters;
            Cp s = CP.get(c);
            if (s == null) {
                if (CP.size() >= MAX_TRACKED) CP.clear();
                s = new Cp();
                CP.put(c, s);
            }
            if (facts[5] != ROUTE_SET) {
                s.forget();
                return meters;
            }
            if (meters < 0) return meters;
            return cpTake(s, index(c), facts[0], meters, now());
        } catch (Throwable t) {
            return meters;
        }
    }

    static int cpTake(Cp s, int index, int type, int meters, long t) {
        boolean newKey = !s.keyed || s.index != index || s.type != type;
        boolean turnChanged = !s.keyed || s.index != index;
        boolean jumpPending = s.jump >= 0;
        s.jump = -1;
        boolean riseRecent = s.rose && t - s.roseAt <= RISE_MS;

        if (newKey && turnChanged && !jumpPending && !riseRecent && s.last >= 0 && meters == s.last
                && !(s.putOff && s.putOffIndex == index && s.putOffType == type)) {
            s.putOff = true;
            s.putOffIndex = index;
            s.putOffType = type;
            return -1;
        }


        if (!newKey && !jumpPending && s.last >= 0
                && ((s.last <= PASS_NEAR && meters > s.last + PASS_RISE) || meters > s.last + NEW_TURN_JUMP)
                && meters <= WINDOW) {
            s.jump = meters;
            return s.shown;
        }

        if (newKey || jumpPending || meters > s.last + NEW_TURN_JUMP) s.on[0] = false;
        s.putOff = false;
        if (newKey || jumpPending || meters != s.last) {
            s.rose = !newKey && (jumpPending || (s.last >= 0 && meters >= s.last + RISE_MIN));
            if (s.rose) s.roseAt = t;
        }
        s.keyed = true;
        s.index = index;
        s.type = type;
        s.last = meters;
        s.shown = window(s.on, meters);
        return s.shown;
    }


    public static synchronized void cpForget(Object c) {
        try {
            Cp s = CP.get(c);
            if (s != null) s.forget();
        } catch (Throwable t) {

        }
    }
}

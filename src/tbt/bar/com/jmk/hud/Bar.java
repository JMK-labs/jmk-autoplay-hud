package com.jmk.hud;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */















public final class Bar {
    private Bar() {
    }


    public static final String ACTION = "com.jmk.hud.BAR";
    public static final String EXTRA_BAR = "bar";

    public static final String EXTRA_WHO = "who";

    public static final int NONE = -1;

    public static final long RESEND_MS = 10000;

    public static final long EXPIRE_MS = 180000;

    public static final int MAX = 100;

    public static final long MIN_GAP_MS = 200;


    public static int aaBar(int[] r) {
        if (r == null || r.length < 3) return NONE;
        return r[2] < 0 || r[2] > MAX ? NONE : r[2];
    }


    public static int cpBar(int display, int bar) {
        if (display == 8) return NONE;
        return bar < 0 || bar > MAX ? NONE : bar;
    }





    public static int trapBar(int m, int d) {
        if (m <= 0 || d <= 0) return 0;
        int step = m >= d ? 9 : m * 10 / d;
        return (step + 1) * 10;
    }

    private static volatile int shownM = -1, shownD = 350;


    public static void note(int meters, int window) {
        shownM = meters;
        shownD = window;
    }


    public static int trapOf(int b) {
        return b > 0 ? trapBar(shownM, shownD) : b;
    }


    public static final int FIELDS = 22;

    private static final int[] ZONE = { 0, 1, 3, 4, 5, 6, 7, 9, 10, 13, 17, 18, 21 };





    public static boolean zone(int[] v) {
        if (v == null) return false;
        for (int i : ZONE) {
            int x = i < v.length ? v[i] : 0;
            if (x != 0 && x != -1) return true;
        }
        int z4 = v.length > 19 ? v[19] : 0;
        return z4 != 0 && z4 != -1 && z4 != 255;
    }


    public static final class Sender {
        private int last = Integer.MIN_VALUE;
        private long at;


        public boolean due(int bar, long now) {
            if (bar == last && (bar == NONE || now - at < RESEND_MS)) return false;
            last = bar;
            at = now;
            return true;
        }
    }







    public static final class Navi {
        int phoneBar = NONE;
        long barAt;

        boolean overriding;

        int stockBar;
        boolean seen;

        boolean told;

        boolean active(boolean phone, long now) {
            return phone && phoneBar != NONE && (told || now - barAt < EXPIRE_MS);
        }


        public int onStock(int stock, boolean phone, long now) {
            seen = true;
            stockBar = stock;
            overriding = active(phone, now);
            return overriding ? phoneBar : stock;
        }


        public Integer onBar(int bar, boolean phone, long now) {
            if (bar != NONE && (bar < 0 || bar > MAX)) bar = NONE;
            boolean changed = bar != phoneBar;
            phoneBar = bar;
            barAt = now;
            if (!seen) return null;
            if (active(phone, now)) {
                if (!changed && overriding) return null;
                overriding = true;
                return bar;
            }
            return restore();
        }


        public Integer check(boolean phone, long now) {
            if (!overriding || active(phone, now)) return null;
            return restore();
        }


        public int current() {
            return overriding ? phoneBar : stockBar;
        }

        public void told(boolean v) {
            told = v;
        }

        public boolean isOverriding() {
            return overriding;
        }

        public boolean hasPhoneBar() {
            return phoneBar != NONE;
        }

        private Integer restore() {
            if (!overriding) return null;
            overriding = false;
            return stockBar;
        }
    }



    public static final int BAR_ARG = 11;
    public static final int INT_ARGS = 17;
    public static final String BAR_FIELD = "barGraphLevel";


    public static Field barField(Class<?> info) {
        Field bar = null;
        for (Class<?> c = info; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                int m = f.getModifiers();
                if (Modifier.isStatic(m) || f.isSynthetic()) continue;
                if (!Modifier.isPublic(m) || Modifier.isFinal(m) || f.getType() != int.class) return null;
                if (BAR_FIELD.equals(f.getName()) && c == info) bar = f;
            }
        }
        return bar;
    }


    public static int intBar(Object[] a) {
        if (a == null || a.length != INT_ARGS || !(a[BAR_ARG] instanceof Integer)) return -1;
        int v = (Integer) a[BAR_ARG];
        return v < 0 || v > MAX ? -1 : v;
    }


    public static Object copy(Object o) throws Exception {
        Class<?> c = o.getClass();
        Object n = c.newInstance();
        for (Field f : c.getFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.getType() != int.class) continue;
            f.setInt(n, f.getInt(o));
        }
        return n;
    }


    public static Object[] withBar(Object[] a, boolean isNew, Field bar, int value) throws Exception {
        Object[] r = a.clone();
        if (isNew) {
            Object c = copy(a[0]);
            bar.setInt(c, value);
            r[0] = c;
        } else {
            r[BAR_ARG] = Integer.valueOf(value);
        }
        return r;
    }
}

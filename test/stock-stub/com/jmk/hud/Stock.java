package com.jmk.hud;

/**
 * TEST ONLY (the JVM cases of test/keep, test/rawlanes): the Stock of the porter path (src/porter/stock/<variant>, PROCESS-FLOWS 6t F2) calls the stock DiPO members directly;
 * the test doubles here are not those classes, so this stand-in reaches them the way the sources did before F2 (by name, through reflection). Same method set as the real Stock.
 * Never part of a build (pfix.sh compiles src/porter/stock/<variant>/Stock.java).
 */
final class Stock {
    private Stock() {}

    private static Object field(Object o, Class<?> k, String name) throws Exception {
        java.lang.reflect.Field f = k.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    static int[] routeList(Object c) {
        try {
            Object v = field(c, c.getClass(), "bd");
            return v instanceof int[] ? (int[]) v : null;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static Object cluster(Object u) {
        try {
            return field(u, u.getClass(), "Ak");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static void routeEnd(Object u) {
        try {
            u.getClass().getMethod("nS").invoke(u);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static Object leafiaOwner() {
        try {
            return field(null, Class.forName("com.daudio.app.dipo.e.u"), "leafiaOwner");
        } catch (Exception e) {
            return null;
        }
    }

    static void restartRoute(Object owner) {
        try {
            owner.getClass().getMethod("leafiaRestartRouteGuidance").invoke(owner);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static void applyLanes(Object m) {
        try {
            Class.forName("com.daudio.app.dipo.e.u").getMethod("applyLanes", Object.class).invoke(null, m);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static Object modeStatus(Object au) {
        try {
            return au.getClass().getMethod("mK").invoke(au);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static Object modeOld(Object au) {
        try {
            return field(au, au.getClass(), "wL");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static Object modeNew(Object au) {
        try {
            return field(au, au.getClass(), "wM");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}

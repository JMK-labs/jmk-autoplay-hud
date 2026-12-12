package com.jmk.hud;

/**
 * HKMC_DiPO guidance-only (2_tbt) build of Stock (HUD porter path, PROCESS-FLOWS 6t, F2). The method set is the bridge build's (src/porter/stock/dipo-bridge), so the shared
 * sources compile against every variant. This build keeps only Keep of the classes that use Stock: e/u.nS() is called directly; it has no Leafia route guidance owner
 * (e/u.leafiaOwner), so leafiaOwner() is null, as the reflection found no such field before. The rest belongs to classes this build does not carry and throws.
 */
final class Stock {
    private static final String NONE = "not in the HKMC_DiPO guidance-only build";

    private Stock() {}

    static int[] routeList(Object c) {
        throw new IllegalStateException(NONE);
    }

    static Object cluster(Object u) {
        return null;
    }

    /** Keep.end: e/u.nS(), the stock end of the route display */
    static void routeEnd(Object u) {
        ((com.daudio.app.dipo.e.u) u).nS();
    }

    static Object leafiaOwner() {
        return null;
    }

    static void restartRoute(Object owner) {
        throw new IllegalStateException(NONE);
    }

    static void applyLanes(Object m) {
        throw new IllegalStateException(NONE);
    }

    static Object modeStatus(Object au) {
        throw new IllegalStateException(NONE);
    }

    static Object modeOld(Object au) {
        throw new IllegalStateException(NONE);
    }

    static Object modeNew(Object au) {
        throw new IllegalStateException(NONE);
    }
}

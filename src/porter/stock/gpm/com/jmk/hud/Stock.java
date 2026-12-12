package com.jmk.hud;

/**
 * HKMC_GPM (Android Auto) build of Stock (HUD porter path, PROCESS-FLOWS 6t, F2). The method set is the bridge build's (src/porter/stock/dipo-bridge), so the shared sources
 * compile against every variant; this app has no DiPO classes, and the classes that would call these (Near's and LaneStale's CarPlay paths) never run here. Each one throws as
 * the reflection did (no such member on the object), or is null where the reflection found nothing (no update instance, no route guidance owner). No stock name at all.
 */
final class Stock {
    private static final String NONE = "not in the HKMC_GPM build";

    private Stock() {}

    static int[] routeList(Object c) {
        throw new IllegalStateException(NONE);
    }

    static Object cluster(Object u) {
        return null;
    }

    static void routeEnd(Object u) {
        throw new IllegalStateException(NONE);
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

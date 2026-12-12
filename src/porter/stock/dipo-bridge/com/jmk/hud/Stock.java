package com.jmk.hud;

/**
 * The stock members our HKMC_DiPO bridge code (3_bridge) reads, as direct references (HUD porter path, PROCESS-FLOWS 6t, F2). NEMESIS's porter translates class and member
 * names in code, never in strings: these were reflection calls by obfuscated names (e/u, Ak, bd, nS, mK, wL, wM) that a renamed build would break silently. A private member
 * is read through an accessor src/porter/pfix.py adds to its own class (e/c.jmkBd, e/u.jmkAk, service/au.jmkWL / jmkWM). One Stock per build (src/porter/stock/<variant>):
 * each names only classes its build has, so every class of ours verifies. Every method throws as the reflection did when the object is not the expected class.
 */
final class Stock {
    private Stock() {}

    /** Near.index / listLen: e/c.bd, the current maneuver list of the route guidance */
    static int[] routeList(Object c) {
        return com.daudio.app.dipo.e.c.jmkBd((com.daudio.app.dipo.e.c) c);
    }

    /** LaneStale: e/u.Ak, the cluster object of the update instance */
    static Object cluster(Object u) {
        return com.daudio.app.dipo.e.u.jmkAk((com.daudio.app.dipo.e.u) u);
    }

    /** Keep.end: e/u.nS(), the stock end of the route display */
    static void routeEnd(Object u) {
        ((com.daudio.app.dipo.e.u) u).nS();
    }

    /** Keep.findHolder / Resub.restart: Leafia's e/u.leafiaOwner (null until the route guidance owner is up) */
    static Object leafiaOwner() {
        return com.daudio.app.dipo.e.u.leafiaOwner;
    }

    /** Keep.refresh / Resub.restart: Leafia's e/b.leafiaRestartRouteGuidance() */
    static void restartRoute(Object owner) {
        ((com.daudio.app.dipo.e.b) owner).leafiaRestartRouteGuidance();
    }

    /** RawLanes.onCur: Leafia's static e/u.applyLanes(message) */
    static void applyLanes(Object m) {
        com.daudio.app.dipo.e.u.applyLanes(m);
    }

    /** EndLog.mode: service/au.mK(), the mode change status (an enum) */
    static Object modeStatus(Object au) {
        return ((com.daudio.app.dipo.service.au) au).mK();
    }

    /** EndLog.mode: service/au.wL, the old mode */
    static Object modeOld(Object au) {
        return com.daudio.app.dipo.service.au.jmkWL((com.daudio.app.dipo.service.au) au);
    }

    /** EndLog.mode: service/au.wM, the new mode */
    static Object modeNew(Object au) {
        return com.daudio.app.dipo.service.au.jmkWM((com.daudio.app.dipo.service.au) au);
    }
}

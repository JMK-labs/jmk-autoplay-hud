package com.jmk.hud;

/**
 * jmk-autoplay-hud 0.3.20 (AGPL-3.0, as this package; JMK's own code). CarPlay: when the HUD list frame (the 0xF2 frame of the DiPO bridge's sendHud) goes out again.
 * 0.3.21: Android Auto the same (the HKMC_GPM build's sendHudList asks force() at its own "same as last" test; Near.aa tells the distance of each accepted update).
 *
 * The stock sendHud sends nothing when the maneuver type, the next picture and the road name are the same as in the last frame it sent. A phone that numbers its next
 * maneuver the same, or sends the new distance with the old maneuver, then leaves the HUD with the frame it has. 0.3.20: an update that carries a distance different from the
 * one the last frame went out with is sent again (the cluster service coalesces what comes within 10 ms); nothing else changes, and ids under 64 are still not sent
 * (sendHud's own first test). The DiPO bridge asks {@link #force()} at the place of the stock "same as last" test.
 *
 * Near.cp tells the distance of each update ({@link #dist}); a route that is not set, or one that was reset, forgets it. Nothing here ever throws.
 */
public final class HudList {
    private static int noted = -1, taken = -2;

    private HudList() { }

    /** Near.cp: this update's distance to the maneuver (-1: the update carried none) */
    static synchronized void dist(int meters) {
        noted = meters;
    }

    /** the route was reset or is not set: the next distance counts as new */
    static synchronized void reset() {
        noted = -1;
        taken = -2;
    }

    /** true when the update being handled has a distance that the last forced frame did not carry (no side effect; for the log) */
    static synchronized boolean pending() {
        return noted >= 0 && noted != taken;
    }

    /** sendHud, at the stock "same as last" test: true = send the frame anyway (once per new distance) */
    public static synchronized boolean force() {
        try {
            if (noted < 0 || noted == taken) return false;
            taken = noted;
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
}

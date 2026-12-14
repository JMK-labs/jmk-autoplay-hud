package com.jmk.hud;

import java.util.WeakHashMap;

/**
 * jmk-autoplay-hud 0.1.33 (AGPL-3.0, as this package): the near-turn layout ("big picture") filter of the patched
 * HKMC_GPM (Android Auto) and HKMC_DiPO (CarPlay) builds, with the stock distance D in place of Leafia's 457 m.
 *
 * This is src/tbt/com/jmk/hud/Near.java (0.1.11) extended; src/tbt/bar.sh puts this class in place of that one, so the
 * result carries one filter only. Same entry points, same hooks (near-hooks.diff, untouched):
 *
 *   LeafiaTurn.standard        meters = Near.aa(event, side, meters)
 *   LeafiaTurn.reset                    Near.aaForget()
 *   LeafiaCpStandard.format    meters = Near.cp(route guidance of the component, facts, meters)
 *   LeafiaCpStandard.routeReset          Near.cpForget(route guidance of the component)
 *
 * What is new: the window is D, the stock value (road_guidance_config.bin): 350 m, and 1050 m for an expressway turn
 * (Android Auto: event OFF_RAMP; CarPlay: maneuver type 8, 22, 23, 51, 52, 53), fixed, never shrunk. Leafia's
 * LeafiaStandard.bar / format / stock read the window from Near.window() (bar.py), so the bar (10..90 = 10 x
 * floor(m x 10 / D), 1..9) and the near layout go with D; the sender (BarOut) puts the same bar into the cluster's
 * trap-info frame. Before 0.1.33 the window was Leafia's 457 m.
 *
 * What it changes (ported from an AGPL-3.0 Korean-firmware mod code base (near-turn fix, 2.4.4 generation):
 * the near-turn and expressway rules and the general / expressway window constants,
 * AGPL-3.0; the method, not its code, adapted to a fixed D):
 *
 *  1. Hysteresis (both): a turn whose layout went near stays near until the distance is over D plus EXIT_MARGIN (the
 *     bar stays full); in again at D. A new turn (another event, side, maneuver index or type, or the distance up by
 *     more than NEW_TURN_JUMP) starts over.
 *  2. put-off (CarPlay): when the maneuver index changes and that update's distance (item 10) is the previous turn's
 *     last distance, it is the previous turn's (Naver Map sends the new index with the old distance): this update
 *     gets the far layout, once per turn. Before, the next turn's near picture flashed for about a second.
 *  3. jump-hold (CarPlay): when the distance of the same turn jumps up (KakaoNavi sends the next turn's distance with
 *     the old index first, the new index 30-130 ms later) and would still be near, the previous frame's distance is
 *     given once; the next update decides. Before, the passed turn's picture flashed with the new distance's bar.
 *
 * Every state is forgotten when CarPlay's route guidance is not "route set" (1) or is reset. Nothing here ever throws:
 * any failure gives back the metres as they came (Leafia's own behaviour).
 */
public final class Near {
    /** the stock D (m): near from 0 to this (road_guidance_config.bin: general 350, expressway 1050) */
    static final int D_GENERAL = 350, D_EXPRESSWAY = 1050;
    /** Android Auto's maneuver event OFF_RAMP: the turn that takes D_EXPRESSWAY */
    static final int AA_OFF_RAMP = 8;
    /** a near turn goes far only above D + this (the upstream near-exit margin) */
    static final int EXIT_MARGIN = 50;
    /** the same turn's distance up by more than this: a new turn (CarPlay: a jump to hold once) */
    static final int NEW_TURN_JUMP = 100;
    /** a distance at or under PASS_NEAR that rises more than PASS_RISE: the turn was passed (CarPlay jump-hold) */
    static final int PASS_NEAR = 30, PASS_RISE = 20;
    /** a rise of at least RISE_MIN within RISE_MS before the index changes is the next turn's distance: no put-off */
    static final int RISE_MIN = 10;
    static final long RISE_MS = 500L;
    /** CarPlay route guidance objects followed at most (as LeafiaCpStandard's MAX_TRACKED) */
    static final int MAX_TRACKED = 64;
    /** iAP2 RouteGuidanceState "route set" */
    static final int ROUTE_SET = 1;

    /** the time in ms (monotonic); tests set clock */
    static long clock = -1L;

    private Near() {
    }

    static long now() {
        return clock >= 0 ? clock : System.nanoTime() / 1000000L;
    }

    /** the D of the turn the last aa() / cp() call looked at (what LeafiaStandard's window reads) */
    private static volatile int curD = D_GENERAL;

    /** LeafiaStandard.bar / format / stock (bar.py): the window (m) of the turn being formatted */
    public static int window() {
        return curD;
    }


    /** Android Auto: D of an event */
    static int aaD(int event) {
        return event == AA_OFF_RAMP ? D_EXPRESSWAY : SpeedWindow.general();
    }

    /** CarPlay: D of a maneuver type (iAP2 does not give the road class): expressway exit, exit ramp, highway change */
    static boolean expressway(int type) {
        return type == 8 || type == 22 || type == 23 || type == 51 || type == 52 || type == 53;
    }

    static int cpD(int type) {
        return expressway(type) ? D_EXPRESSWAY : SpeedWindow.general();
    }

    /** the metres to show for a distance the layout keeps near or not (window D, hysteresis) */
    static int window(boolean[] on, int meters, int d) {
        if (meters <= d) {
            on[0] = true;
            return meters;
        }
        if (on[0] && meters <= d + EXIT_MARGIN) return d;
        on[0] = false;
        return meters;
    }

    // ------------------------------------------------------------------------------------------------ Android Auto
    private static int aaEvent = -1, aaSide = -1, aaLast = -1;
    private static final boolean[] AA_ON = new boolean[1];

    /** LeafiaTurn.standard: the emitted turn (event, side) and its metres (-1: none yet) */
    public static synchronized int aa(int event, int side, int meters) {
        try {
            int d = aaD(event);
            curD = d;
            if (meters < 0) return meters;
            // 0.3.21: rule C (Out) decides first; a dropped update changes nothing here and Out.aaGo drops its outputs (neither unit sees it)
            if (!Out.aaDecide(event, side, meters, now())) return meters;
            Out.metres(meters);
            HudList.dist(meters);   // 0.3.21: Android Auto's HUD list frame goes out again for a new distance, as CarPlay's (0.3.20)
            if (event != aaEvent || side != aaSide || (aaLast >= 0 && meters > aaLast + NEW_TURN_JUMP)) AA_ON[0] = false;
            aaEvent = event;
            aaSide = side;
            aaLast = meters;
            int r = window(AA_ON, meters, d);
            Bar.note(r, d);   // 0.3.4: the trap-info bar is made from the metres shown (Bar.trapOf)
            Guide.aa(event, side, r, meters);   // 0.3.6: the next turn for the MAP menu's tile (a log line); 0.3.8: the raw metres go to the capture triggers
            return r;
        } catch (Throwable t) {
            Trig.err("near-aa", t);
            return meters;
        }
    }

    /** LeafiaTurn.reset: Android Auto's guidance ended (or the turn memory was reset) */
    public static synchronized void aaForget() {
        aaEvent = -1;
        aaSide = -1;
        aaLast = -1;
        AA_ON[0] = false;
        HudList.reset();   // 0.3.21
        Out.aaReset();     // 0.3.21: rule C starts over
        Guide.end();
    }

    // ------------------------------------------------------------------------------------------------ CarPlay
    /** one display component's near-turn state (the key of the map: DiPO's route guidance object e/c) */
    static final class Cp {
        boolean keyed;
        int index, type;
        /** the last distance taken for the keyed turn (-1: none) */
        int last = -1;
        /** what the last taken update was given (for jump-hold: the same frame again) */
        int shown = -1;
        final boolean[] on = new boolean[1];
        /** a jump held once (-1: none) */
        int jump = -1;
        /** the last taken distance was a rise (and when) */
        boolean rose;
        long roseAt;
        /** the turn put off once */
        boolean putOff;
        int putOffIndex, putOffType;
        /** 0.6.9: true when the previous update used a CpDist restored distance (so release clears hysteresis) */
        boolean restoredActive;

        void forget() {
            keyed = false;
            last = -1;
            shown = -1;
            on[0] = false;
            jump = -1;
            rose = false;
            putOff = false;
            restoredActive = false;
        }
    }

    private static final WeakHashMap<Object, Cp> CP = new WeakHashMap<Object, Cp>();
    /**
     * the current maneuver index of DiPO's route guidance (field bd: mRouteGuidanceManeuverCurrentList), -1 if none.
     * 6t F2: read through Stock.routeList (e/c.jmkBd, an accessor on the stock class that porter translates), no longer by the obfuscated field name
     */
    static int index(Object c) throws Exception {
        int[] list = Stock.routeList(c);
        if (list == null) return -1;
        return list.length == 0 ? -1 : list[0];
    }

    /** 0.3.20: the length of the current maneuver list of DiPO's route guidance (field bd), -1 if none (for the log only) */
    static int listLen(Object c) {
        try {
            int[] v = Stock.routeList(c);
            return v != null ? v.length : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    /**
     * LeafiaCpStandard.format: c = the component's route guidance (DiPO e/c), facts = LeafiaCpStandard.facts
     * ({maneuver type, driving side, junction, exit angle, angle known, route guidance state, metres}), meters = this
     * update's distance to the maneuver (-1 when the update did not carry item 10).
     */
    public static synchronized int cp(Object c, int[] facts, int meters) {
        try {
            if (c == null || facts == null || facts.length < 6) return meters;
            curD = cpD(facts[0]);
            Cp s = CP.get(c);
            if (s == null) {
                if (CP.size() >= MAX_TRACKED) CP.clear();
                s = new Cp();
                CP.put(c, s);
            }
            if (facts[5] != ROUTE_SET) {   // arrived, loading, locating, rerouting, proceed to route: a new start
                s.forget();
                CpDist.onRouteReset();
                Trig.curReset();   // 0.3.8: the current lane index belongs to the route that ended
                HudList.reset();   // 0.3.20
                Guide.end();
                return meters;
            }
            int idx = index(c);
            if (meters >= 0) {
                CpDist.onDirectMeters(idx, meters);
                s.restoredActive = false;
            } else {
                int restored = CpDist.resolve(idx, facts[0]);
                if (restored >= 0) {
                    meters = restored;
                    s.restoredActive = true;
                } else {
                    if (s.restoredActive) {
                        s.on[0] = false;
                        s.jump = -1;
                        s.restoredActive = false;
                    }
                    HudList.dist(meters);   // 0.3.20: this update's distance (-1: none) for the HUD list frame
                    Out.metres(meters);     // 0.3.21: the frame record
                    return meters;          // no distance in this update: Leafia's far layout, nothing learnt
                }
            }
            HudList.dist(meters);   // 0.3.20: this update's distance (-1: none) for the HUD list frame
            Out.metres(meters);     // 0.3.21: the frame record
            int r = cpTake(s, idx, facts[0], meters, now());
            Bar.note(r, curD);
            LaneStale.maneuver(idx);   // 0.3.10: the current maneuver moved on: a lane picture of an earlier maneuver is cleared if no lane message follows within 1 s
            Guide.cp(facts, r, meters, idx);   // 0.3.6: the next turn for the MAP menu's tile (a log line); 0.3.8: the raw metres and the maneuver index go to the capture triggers
            return r;
        } catch (Throwable t) {
            Trig.err("near-cp", t);
            return meters;
        }
    }

    static int cpTake(Cp s, int index, int type, int meters, long t) {
        int d = cpD(type);
        boolean newKey = !s.keyed || s.index != index || s.type != type;
        boolean turnChanged = !s.keyed || s.index != index;
        boolean jumpPending = s.jump >= 0;
        s.jump = -1;
        boolean riseRecent = s.rose && t - s.roseAt <= RISE_MS;
        // put-off: the new turn's first distance is the previous turn's last one (once per turn)
        if (newKey && turnChanged && !jumpPending && !riseRecent && s.last >= 0 && meters == s.last
                && !(s.putOff && s.putOffIndex == index && s.putOffType == type)) {
            s.putOff = true;
            s.putOffIndex = index;
            s.putOffType = type;
            return -1;
        }
        // jump-hold: the same turn's distance jumps up and would be near on its own: the frame as before, once (a
        // jump to the far side goes out at once: far is right for it)
        if (!newKey && !jumpPending && s.last >= 0
                && ((s.last <= PASS_NEAR && meters > s.last + PASS_RISE) || meters > s.last + NEW_TURN_JUMP)
                && meters <= d) {
            s.jump = meters;
            return s.shown;
        }
        // another turn, a held jump taken or a jump: the hysteresis starts over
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
        s.shown = window(s.on, meters, d);
        return s.shown;
    }

    /** LeafiaCpStandard.routeReset: the component's route guidance was cleared */
    public static synchronized void cpForget(Object c) {
        try {
            Cp s = CP.get(c);
            if (s != null) s.forget();
            CpDist.reset();
            Trig.curReset();
            HudList.reset();   // 0.3.20
        } catch (Throwable t) {
            Trig.err("near-forget", t);
        }
    }

    /** 0.6.9: route ended via 0x5201 state != 1 or Evt.end without e/c.ad(): forget all tracked Cp states, curLane, CpDist, HudList. */
    public static synchronized void cpReset() {
        try {
            for (Cp s : CP.values()) {
                if (s != null) s.forget();
            }
            CpDist.onRouteReset();
            Trig.curReset();
            HudList.reset();
        } catch (Throwable t) {
            Trig.err("near-reset", t);
        }
    }
}

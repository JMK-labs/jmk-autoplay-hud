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
    /** 0.8.4: signed server param hud_near_cfg = "dExp;exitMargin;newJump;passNear;passRise;riseMin;riseMs" (26 B <= 31 B; empty = compiled defaults) */
    static final String P_NEAR_CFG = "persist.gen5w.hud.near.cfg";
    static final long CFG_PROP_MS = 3000L;
    private static int cfgDExp = D_EXPRESSWAY, cfgExitMargin = EXIT_MARGIN, cfgNewJump = NEW_TURN_JUMP;
    private static int cfgPassNear = PASS_NEAR, cfgPassRise = PASS_RISE, cfgRiseMin = RISE_MIN;
    private static long cfgRiseMs = RISE_MS;
    private static long cfgAt = Long.MIN_VALUE;

    private static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    static void applyNearCfg(String raw) {
        cfgDExp = D_EXPRESSWAY; cfgExitMargin = EXIT_MARGIN; cfgNewJump = NEW_TURN_JUMP;
        cfgPassNear = PASS_NEAR; cfgPassRise = PASS_RISE; cfgRiseMin = RISE_MIN; cfgRiseMs = RISE_MS;
        if (raw == null || raw.length() == 0 || raw.length() > 64) return;
        String[] p = raw.trim().split(";");
        if (p.length != 7) return;
        try {
            int de = Integer.parseInt(p[0].trim());
            int em = Integer.parseInt(p[1].trim());
            int nj = Integer.parseInt(p[2].trim());
            int pn = Integer.parseInt(p[3].trim());
            int pr = Integer.parseInt(p[4].trim());
            int rm = Integer.parseInt(p[5].trim());
            int rt = Integer.parseInt(p[6].trim());
            cfgDExp = clamp(de, 300, 2500);
            cfgExitMargin = clamp(em, 0, 200);
            cfgNewJump = clamp(nj, 20, 500);
            cfgPassNear = clamp(pn, 5, 150);
            cfgPassRise = clamp(pr, 5, 150);
            cfgRiseMin = clamp(rm, 1, 100);
            cfgRiseMs = clamp(rt, 100, 3000);
        } catch (NumberFormatException ignored) {
            cfgDExp = D_EXPRESSWAY; cfgExitMargin = EXIT_MARGIN; cfgNewJump = NEW_TURN_JUMP;
            cfgPassNear = PASS_NEAR; cfgPassRise = PASS_RISE; cfgRiseMin = RISE_MIN; cfgRiseMs = RISE_MS;
        }
    }

    private static void syncNearCfg() {
        try {
            long t = now();
            if (cfgAt != Long.MIN_VALUE && t - cfgAt >= 0 && t - cfgAt < CFG_PROP_MS) return;
            cfgAt = t;
            applyNearCfg(Trig.env.prop(P_NEAR_CFG));
        } catch (Throwable ignored) {
        }
    }

    static void nearCfgForget() {
        cfgAt = Long.MIN_VALUE;
        applyNearCfg("");
    }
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
        syncNearCfg();
        return event == AA_OFF_RAMP ? cfgDExp : SpeedWindow.general();
    }

    /** CarPlay: D of a maneuver type (iAP2 does not give the road class): expressway exit, exit ramp, highway change */
    static boolean expressway(int type) {
        return type == 8 || type == 22 || type == 23 || type == 51 || type == 52 || type == 53;
    }

    static int cpD(int type) {
        syncNearCfg();
        return expressway(type) ? cfgDExp : SpeedWindow.general();
    }

    /** the metres to show for a distance the layout keeps near or not (window D, hysteresis) */
    static int window(boolean[] on, int meters, int d) {
        if (meters <= d) {
            on[0] = true;
            return meters;
        }
        if (on[0] && meters <= d + cfgExitMargin) return d;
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
            if (!Out.aaOwn(event, side, meters)) return -1;   // 0.8.5: the metres are not this turn's (TurnWait): Out.aaKeep says whether the update waits or goes out without metres
            if (meters < 0) return meters;
            // 0.3.21: rule C (Out) decides first; a dropped update changes nothing here and Out.aaGo drops its outputs (neither unit sees it)
            if (!Out.aaDecide(event, side, meters, now())) return meters;
            Out.metres(meters);
            HudList.dist(meters);   // 0.3.21: Android Auto's HUD list frame goes out again for a new distance, as CarPlay's (0.3.20)
            if (event != aaEvent || side != aaSide || (aaLast >= 0 && meters > aaLast + cfgNewJump)) AA_ON[0] = false;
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

    /** Out.aaKeep: a frame without metres goes out: nothing here, in the bar, the HUD list, the record, the guide line or the triggers keeps the metres of the turn before */
    static synchronized void aaAlone(int event, int side) {
        aaEvent = -1;
        aaSide = -1;
        aaLast = -1;
        AA_ON[0] = false;
        Out.metres(-1);
        HudList.dist(-1);
        Bar.note(-1, curD);
        Guide.aa(event, side, -1, -1);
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
        /** 0.7.1 late (hud_cpd0): the index held at a list[0] change (-1: none), the held metres, its kind and when it began */
        int gateIdx = -1, gateM = -1, gateKind, gateN, gateType;
        long gateAt;
        /** 0.8.5 (hud_cpwait): which maneuver the frame on the screen is, which one waits and since when */
        final FrameWait wait = new FrameWait();

        void forget() {
            keyed = false;
            last = -1;
            shown = -1;
            on[0] = false;
            jump = -1;
            rose = false;
            putOff = false;
            restoredActive = false;
            gateIdx = -1;
            gateM = -1;
            gateN = 0;
            wait.end();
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

    private static int d10Idx = -2;
    /** the last cp-d10 line (the JVM tests read it) */
    static String d10Last;

    /**
     * 0.7.1 (log only, nothing decided by it): one "EVT cp-d10 idx= was= d10=<1|0> m= out=" line when the current maneuver index changes, so a later batch can tell why
     * a new list[0] showed the old distance (0.7.0 captures: 39 of 131 index changes): d10 = whether the first update of the new index carried item 10
     * (DistanceRemainingToNextManeuver), m its metres (- without), out the metres Near passed on (- none). Numbers only.
     */
    private static void d10(int idx, int raw, int out) {
        try {
            if (idx < 0 || idx == d10Idx) return;
            int was = d10Idx;
            d10Idx = idx;
            String l = "EVT cp-d10 idx=" + idx + " was=" + (was < 0 ? "-" : String.valueOf(was)) + " d10=" + (raw >= 0 ? 1 : 0)
                    + " m=" + (raw >= 0 ? String.valueOf(raw) : "-") + " out=" + (out >= 0 ? String.valueOf(out) : "-") + " seq=" + EvtLine.next();
            d10Last = l;
            android.util.Log.i("JMKHUD", l);
        } catch (Throwable t) {
            // a log line only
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
            Cp s = track(c);
            if (facts[5] != ROUTE_SET) {   // arrived, loading, locating, rerouting, proceed to route: a new start
                s.forget();
                CpDist.onRouteReset();
                Trig.curReset();   // 0.3.8: the current lane index belongs to the route that ended
                HudList.reset();   // 0.3.20
                Guide.end();
                d10Idx = -2;       // 0.7.1: the next maneuver index is a new one for the cp-d10 line
                return meters;
            }
            int idx = index(c);
            int raw = meters;      // 0.7.1: this update's own item 10 (-1: not carried), for the cp-d10 line
            boolean waits = judges;
            if (waits && s.wait.shown() != idx) s.wait.went(idx);   // an update that did not come by Word.cp
            if (!waits && (s.gateIdx >= 0 || (meters >= 0 && cpd0()))) {
                if (cpd0Hold(s, idx, facts[0], meters, now())) {   // 0.7.1 late (hud_cpd0): the previous maneuver's distance under the new index: held, nothing learnt
                    CpDist.forgetDirect(idx);
                    HudList.dist(meters);
                    Out.metres(meters);
                    d10(idx, raw, -1);
                    Bar.note(-1, curD);
                    LaneStale.maneuver(idx);
                    Guide.cp(facts, -1, meters, idx);
                    return -1;
                }
            }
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
                    d10(idx, raw, meters);
                    return meters;          // no distance in this update: Leafia's far layout, nothing learnt
                }
            }
            HudList.dist(meters);   // 0.3.20: this update's distance (-1: none) for the HUD list frame
            Out.metres(meters);     // 0.3.21: the frame record
            int r = cpTake(s, idx, facts[0], meters, now());
            d10(idx, raw, r);
            Bar.note(r, curD);
            LaneStale.maneuver(idx);   // 0.3.10: the current maneuver moved on: a lane picture of an earlier maneuver is cleared if no lane message follows within 1 s
            Guide.cp(facts, r, meters, idx);   // 0.3.6: the next turn for the MAP menu's tile (a log line); 0.3.8: the raw metres and the maneuver index go to the capture triggers
            return r;
        } catch (Throwable t) {
            Trig.err("near-cp", t);
            return meters;
        }
    }

    // ------------------------------------------------------------------------------------------------ CarPlay: the distance at a list[0] change (hud_cpd0)
    /** 0.7.1 late: "1" = hold the previous maneuver's distance off a new list[0] index (server flag hud_cpd0; off = 0.7.1 as it was) */
    static final String P_CPD0_ON = "persist.gen5w.hud.cpd0.on";
    /** the switch is read at most every this many ms (an update comes a few times a second) */
    static final long CPD0_PROP_MS = 3000L;
    /** a hold never lasts longer than this (0.7.0 field: the wrong value stayed 0 to 2 s, rarely 3 to 4 s) */
    static final long CPD0_CAP_MS = 3000L;
    /** gate kinds: the previous maneuver's last metres again (old), or a smaller rest of its segment (left, at most PASS_NEAR) */
    static final int GATE_OLD = 1, GATE_LEFT = 2;
    private static long cpd0At = Long.MIN_VALUE;
    private static boolean cpd0On;
    private static int cpd0Lines;
    private static long cpd0LinesAt = Long.MIN_VALUE;
    /** the last cp-d0 line (the JVM tests read it) */
    static String cpd0Last;

    /** the switch persist.gen5w.hud.cpd0.on is "1", read through Trig.env at most every CPD0_PROP_MS; any failure = off */
    static boolean cpd0() {
        try {
            long t = now();
            if (cpd0At != Long.MIN_VALUE && t - cpd0At >= 0 && t - cpd0At < CPD0_PROP_MS) return cpd0On;
            String v = Trig.env.prop(P_CPD0_ON);
            cpd0On = v != null && "1".equals(v.trim());
            cpd0At = t;
            return cpd0On;
        } catch (Throwable x) {
            return false;
        }
    }

    /** tests: read the switch again at the next update */
    static void cpd0Forget() {
        cpd0At = Long.MIN_VALUE;
    }

    /**
     * hud_cpd0 (field: 0.7.0 captures, 39 of 131 list[0] changes showed the previous maneuver's distance with the new index for 0 to 2 s). When list[0] changes from A
     * to B and B's distance (item 10) is A's last distance (old) or a smaller rest of A's segment, at most PASS_NEAR (left), the update belongs to A: it is held
     * (the far layout, as the put-off) until a distance of B comes: for old any other value, for left a rise by more than PASS_RISE, or CPD0_CAP_MS passed, or
     * list[0] changes again. Returns true when this update is held. Not after a rise or a held jump of A (then A already carried B's distance).
     */
    static boolean cpd0Hold(Cp s, int index, int type, int meters, long t) {
        if (s.gateIdx >= 0) {
            if (index == s.gateIdx) {
                boolean fresh = meters >= 0 && (s.gateKind == GATE_OLD ? meters != s.gateM : meters > s.gateM + cfgPassRise);
                if (!fresh && t - s.gateAt < CPD0_CAP_MS) {
                    s.gateN++;
                    return true;
                }
                cpd0End(s, fresh ? "new" : "cap", meters, t);
                return false;
            }
            cpd0End(s, "change", meters, t);
        }
        if (meters < 0 || !s.keyed || s.index == index || s.last < 0 || s.jump >= 0 || (s.rose && t - s.roseAt <= cfgRiseMs)) return false;
        int kind = meters == s.last ? GATE_OLD : (meters < s.last && meters <= cfgPassNear ? GATE_LEFT : 0);
        if (kind == 0) return false;
        s.gateIdx = index;
        s.gateM = meters;
        s.gateKind = kind;
        s.gateAt = t;
        s.gateType = type;
        s.gateN = 1;
        cpd0Line("EVT cp-d0 hold idx=" + index + " was=" + s.index + " m=" + meters + " last=" + s.last + " why=" + (kind == GATE_OLD ? "old" : "left"), t);
        return true;
    }

    /** the hold ends; the new index is never put off again (its first update was) */
    private static void cpd0End(Cp s, String why, int meters, long t) {
        cpd0Line("EVT cp-d0 rel idx=" + s.gateIdx + " why=" + why + " n=" + s.gateN + " ms=" + Math.max(0L, t - s.gateAt)
                + " m=" + (meters >= 0 ? String.valueOf(meters) : "-"), t);
        if (!"change".equals(why)) {
            s.putOff = true;
            s.putOffIndex = s.gateIdx;
            s.putOffType = s.gateType;
        }
        s.gateIdx = -1;
        s.gateM = -1;
        s.gateN = 0;
    }

    // ------------------------------------------------------------------------------------------------ 0.8.5: the frame waits for the new maneuver's distance (hud_cpwait)
    private static Cp track(Object c) {
        Cp s = CP.get(c);
        if (s == null) {
            if (CP.size() >= MAX_TRACKED) CP.clear();
            s = new Cp();
            CP.put(c, s);
        }
        return s;
    }

    /** server flag hud_cpwait, ON as shipped; "1" = 0.8.4 (hud_cpd0 then holds the big picture alone) */
    static final String P_CPWAIT_OFF = "persist.gen5w.hud.cpwait.off";
    private static long cpWaitAt = Long.MIN_VALUE;
    private static boolean cpWaitOn;
    /** the update being handled waits */
    private static boolean waiting;
    /** {@link #cpWait} judges the updates (the switch is on and the stock has the method its limit needs); else hud_cpd0's own hold does, as in 0.8.4 */
    private static boolean judges;
    /** the thread that runs the last update once more because its limit is over ({@link CpRun}), null otherwise */
    private static volatile Thread limitOf;
    static int nCpWait;

    static boolean cpWaitOn() {
        try {
            long t = now();
            if (cpWaitAt == Long.MIN_VALUE || t - cpWaitAt < 0 || t - cpWaitAt >= CPD0_PROP_MS) {
                String v = Trig.env.prop(P_CPWAIT_OFF);
                cpWaitOn = !(v != null && "1".equals(v.trim()));
                cpWaitAt = t;
            }
            return cpWaitOn;
        } catch (Throwable x) {
            return false;
        }
    }

    /** tests: read the switch again */
    static void cpWaitForget() { cpWaitAt = Long.MIN_VALUE; waiting = judges = false; nCpWait = 0; }

    /** the limit's clock and the stock's own update method; the JVM tests put their own */
    interface CpRun {
        /** the update method is there */
        boolean can(Object u);
        boolean post(Runnable r, long ms);
        void run(Object u, Object id, Object c) throws Throwable;
        /** the cluster shows CarPlay's guidance still */
        boolean ours();
    }

    static CpRun cpRun = new CpRun() {
        private java.lang.reflect.Method m;
        private Class<?> of;
        private android.os.Handler h;

        /** e/u.a(Integer, Object): the one method of this shape (private synchronized; V039 and V040), found by it and not by its name */
        private synchronized java.lang.reflect.Method m(Object u) {
            if (of == u.getClass()) return m;
            of = u.getClass();
            m = null;
            for (java.lang.reflect.Method x : of.getDeclaredMethods()) {
                Class<?>[] p = x.getParameterTypes();
                if (p.length != 2 || p[0] != Integer.class || p[1] != Object.class || x.getReturnType() != void.class || java.lang.reflect.Modifier.isStatic(x.getModifiers())) continue;
                if (m != null) return m = null;   // two of them: not this stock
                m = x;
            }
            if (m != null) m.setAccessible(true);
            return m;
        }

        public boolean can(Object u) { return u != null && m(u) != null; }

        public synchronized boolean post(Runnable r, long ms) {
            if (h == null) h = new android.os.Handler(android.os.Looper.getMainLooper());
            return h.postDelayed(r, ms);
        }

        public void run(Object u, Object id, Object c) throws Throwable { m(u).invoke(u, id, c); }

        public boolean ours() { return !PhoneGate.offNoClear() && MainOwner.canClear(MainOwner.ROLE_CP); }
    };

    /**
     * Word.cp, the first of our hooks of an update (the road name goes out right after it): true = this update waits ({@link FrameWait} says it): the phone has named the next maneuver but not told
     * its distance yet, it sends the one before (818 of 1,045 index changes, median 14 m, for 0.6 s; 12-23) or none. The road name stays the one shown, TurnsOut.cpFar gives no picture (u.a then
     * sends no turn frame, no HUD list, no distance), and the frame goes out with the first distance that is the new maneuver's. The limit is a runnable of its own on the main looper, as
     * LaneStale's check: it runs this same update once more, under the update's own lock, when no later one has ended the wait and CarPlay still has the display.
     * facts: LeafiaCpStandard.facts of the update (its 7th value the metres of item 10, -1 none).
     */
    public static boolean cpWait(Object u, Object id, Object c, int[] facts) {
        try {
            synchronized (Near.class) {
                waiting = false;
                judges = cpWaitOn() && cpRun.can(u);
                boolean limit = limitOf == Thread.currentThread();
                Cp s = c == null ? null : CP.get(c);
                if (limit && (s == null || s.wait.waiting() == 0)) return waiting = true;   // the wait ended while its limit was on the way here: nothing goes out for it
                boolean set = facts != null && facts.length >= 7 && facts[5] == ROUTE_SET;
                int idx = judges && set ? index(c) : -1;
                if (idx < 0) {   // switched off, no route set (arrived, rerouting, cancelled), or an update that says nothing of itself and goes out as it is: the wait is over, its limit void
                    if (s != null) s.wait.end();
                    return false;
                }
                int m = facts[6];
                s = track(c);
                s.gateIdx = -1;   // hud_cpd0's own hold is 0.8.4's
                long t = now();
                int last = s.keyed && s.index != idx && s.jump < 0 && !(s.rose && t - s.roseAt <= cfgRiseMs) ? s.last : -1, was = s.wait.shown();
                boolean w = s.wait.update(idx, m, last, cfgPassNear, cfgPassRise, t, limit) == FrameWait.WAIT;
                if (w && s.wait.began()) {
                    cpd0Line("EVT cp-d0 hold idx=" + idx + " was=" + was + " m=" + (m >= 0 ? String.valueOf(m) : "-") + " last=" + s.last + " why=" + s.wait.kind(), t);
                    if (!cpRun.post(new CpLimit(u, id, c, s, s.wait.waiting()), FrameWait.LIMIT_MS)) w = s.wait.cannot(t) == FrameWait.WAIT;
                }
                if (!w) {
                    if (s.wait.why != null) {
                        cpd0Line("EVT cp-d0 rel idx=" + idx + " why=" + s.wait.why + " n=" + s.wait.n + " ms=" + Math.max(0L, s.wait.ms) + " m=" + (m >= 0 ? String.valueOf(m) : "-"), t);
                        s.putOff = true;   // it has waited: the jump rule does not put it off again
                        s.putOffIndex = idx;
                        s.putOffType = facts[0];
                    }
                    return false;
                }
                waiting = true;
                nCpWait++;
                CpDist.forgetDirect(idx);
                d10(idx, m, -1);
                return true;
            }
        } catch (Throwable x) {
            Trig.err("near-wait", x);
            return false;
        }
    }

    /** the limit of one wait */
    private static final class CpLimit implements Runnable {
        private final Object u, id, c;
        private final Cp s;
        private final int wait;

        CpLimit(Object u, Object id, Object c, Cp s, int wait) {
            this.u = u;
            this.id = id;
            this.c = c;
            this.s = s;
            this.wait = wait;
        }

        public void run() {
            try {
                synchronized (u) {   // the update's own lock: no update of the phone is half way while we look, and none comes between the look and the call
                    int[] f = Word.facts.get(u, id, c);   // the route's state now, read as the update itself reads it
                    synchronized (Near.class) {
                        if (CP.get(c) != s || s.wait.waiting() != wait) return;   // an older wait's
                        if (!cpWaitOn() || f == null || f.length < 6 || f[5] != ROUTE_SET) {   // the stock is in another state already (cancelled, arrived, rerouting): it is not called again
                            s.wait.end();
                            return;
                        }
                    }
                    if (!cpRun.ours()) return;   // the stock navigation, Android Auto or nobody has the display: the phone's next update asks again
                    limitOf = Thread.currentThread();
                    try {
                        cpRun.run(u, id, c);
                    } finally {
                        limitOf = null;
                    }
                }
            } catch (Throwable x) {
                Trig.err("near-limit", x);
            }
        }
    }

    /** Word.cp: the update being handled waits ({@link #cpWait}) */
    static synchronized boolean cpWaiting() { return waiting; }

    /** TurnsOut.cpFar: the same, and it is over with this update (an update whose road name step the stock leaves out never waits on the one before) */
    public static synchronized boolean cpWaitTake() {
        boolean w = waiting;
        waiting = false;
        return w;
    }

    /** at most 60 cp-d0 lines in 5 minutes */
    private static void cpd0Line(String l, long t) {
        try {
            if (cpd0LinesAt == Long.MIN_VALUE || t - cpd0LinesAt < 0 || t - cpd0LinesAt >= 300000L) {
                cpd0LinesAt = t;
                cpd0Lines = 0;
            }
            if (++cpd0Lines > 60) return;
            l = l + " seq=" + EvtLine.next();
            cpd0Last = l;
            android.util.Log.i("JMKHUD", l);
        } catch (Throwable x) {
            // a log line only
        }
    }

    /** tests: a wait is open for this route object */
    static synchronized boolean cpWaits(Object c) {
        Cp s = CP.get(c);
        return s != null && s.wait.waiting() != 0;
    }

    /** CpNavBridge (by name): the index whose distance is held now, -1 none */
    public static synchronized int cpd0Held() {
        try {
            for (Cp s : CP.values()) {
                if (s != null && s.gateIdx >= 0) return s.gateIdx;
                if (s != null && s.wait.waiting() != 0) return s.wait.index();
            }
        } catch (Throwable x) {
            // none
        }
        return -1;
    }

    static int cpTake(Cp s, int index, int type, int meters, long t) {
        int d = cpD(type);
        boolean newKey = !s.keyed || s.index != index || s.type != type;
        boolean turnChanged = !s.keyed || s.index != index;
        boolean jumpPending = s.jump >= 0;
        s.jump = -1;
        boolean riseRecent = s.rose && t - s.roseAt <= cfgRiseMs;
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
                && ((s.last <= cfgPassNear && meters > s.last + cfgPassRise) || meters > s.last + cfgNewJump)
                && meters <= d) {
            s.jump = meters;
            return s.shown;
        }
        // another turn, a held jump taken or a jump: the hysteresis starts over
        if (newKey || jumpPending || meters > s.last + cfgNewJump) s.on[0] = false;
        s.putOff = false;
        if (newKey || jumpPending || meters != s.last) {
            s.rose = !newKey && (jumpPending || (s.last >= 0 && meters >= s.last + cfgRiseMin));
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

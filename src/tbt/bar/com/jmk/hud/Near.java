package com.jmk.hud;

import java.util.WeakHashMap;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */


































public final class Near {

    static final int D_GENERAL = 350, D_EXPRESSWAY = 1050;

    static final int AA_OFF_RAMP = 8;

    static final int EXIT_MARGIN = 50;

    static final int NEW_TURN_JUMP = 100;

    static final int PASS_NEAR = 30, PASS_RISE = 20;

    static final int RISE_MIN = 10;
    static final long RISE_MS = 500L;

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

    static final int MAX_TRACKED = 64;

    static final int ROUTE_SET = 1;


    static long clock = -1L;

    private Near() {
    }

    static long now() {
        return clock >= 0 ? clock : System.nanoTime() / 1000000L;
    }


    private static volatile int curD = D_GENERAL;


    public static int window() {
        return curD;
    }



    static int aaD(int event) {
        syncNearCfg();
        return event == AA_OFF_RAMP ? cfgDExp : SpeedWindow.general();
    }


    static boolean expressway(int type) {
        return type == 8 || type == 22 || type == 23 || type == 51 || type == 52 || type == 53;
    }

    static int cpD(int type) {
        syncNearCfg();
        return expressway(type) ? cfgDExp : SpeedWindow.general();
    }


    static int window(boolean[] on, int meters, int d) {
        if (meters <= d) {
            on[0] = true;
            return meters;
        }
        if (on[0] && meters <= d + cfgExitMargin) return d;
        on[0] = false;
        return meters;
    }


    private static int aaEvent = -1, aaSide = -1, aaLast = -1;
    private static final boolean[] AA_ON = new boolean[1];


    public static synchronized int aa(int event, int side, int meters) {
        try {
            int d = aaD(event);
            curD = d;
            if (!Out.aaOwn(event, side, meters)) return -1;
            if (meters < 0) return meters;

            if (!Out.aaDecide(event, side, meters, now())) return meters;
            Out.metres(meters);
            HudList.dist(meters);
            if (event != aaEvent || side != aaSide || (aaLast >= 0 && meters > aaLast + cfgNewJump)) AA_ON[0] = false;
            aaEvent = event;
            aaSide = side;
            aaLast = meters;
            int r = window(AA_ON, meters, d);
            Bar.note(r, d);
            Guide.aa(event, side, r, meters);
            return r;
        } catch (Throwable t) {
            Trig.err("near-aa", t);
            return meters;
        }
    }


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


    public static synchronized void aaForget() {
        aaEvent = -1;
        aaSide = -1;
        aaLast = -1;
        AA_ON[0] = false;
        HudList.reset();
        Out.aaReset();
        Guide.end();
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

        boolean restoredActive;

        int gateIdx = -1, gateM = -1, gateKind, gateN, gateType;
        long gateAt;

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




    static int index(Object c) throws Exception {
        int[] list = Stock.routeList(c);
        if (list == null) return -1;
        return list.length == 0 ? -1 : list[0];
    }


    static int listLen(Object c) {
        try {
            int[] v = Stock.routeList(c);
            return v != null ? v.length : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    private static int d10Idx = -2;

    static String d10Last;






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

        }
    }






    public static synchronized int cp(Object c, int[] facts, int meters) {
        try {
            if (c == null || facts == null || facts.length < 6) return meters;
            curD = cpD(facts[0]);
            Cp s = track(c);
            if (facts[5] != ROUTE_SET) {
                s.forget();
                CpDist.onRouteReset();
                Trig.curReset();
                HudList.reset();
                Guide.end();
                d10Idx = -2;
                return meters;
            }
            int idx = index(c);
            int raw = meters;
            boolean waits = judges;
            if (waits && s.wait.shown() != idx) s.wait.went(idx);
            if (!waits && (s.gateIdx >= 0 || (meters >= 0 && cpd0()))) {
                if (cpd0Hold(s, idx, facts[0], meters, now())) {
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
                    HudList.dist(meters);
                    Out.metres(meters);
                    d10(idx, raw, meters);
                    return meters;
                }
            }
            HudList.dist(meters);
            Out.metres(meters);
            int r = cpTake(s, idx, facts[0], meters, now());
            d10(idx, raw, r);
            Bar.note(r, curD);
            LaneStale.maneuver(idx);
            Guide.cp(facts, r, meters, idx);
            return r;
        } catch (Throwable t) {
            Trig.err("near-cp", t);
            return meters;
        }
    }



    static final String P_CPD0_ON = "persist.gen5w.hud.cpd0.on";

    static final long CPD0_PROP_MS = 3000L;

    static final long CPD0_CAP_MS = 3000L;

    static final int GATE_OLD = 1, GATE_LEFT = 2;
    private static long cpd0At = Long.MIN_VALUE;
    private static boolean cpd0On;
    private static int cpd0Lines;
    private static long cpd0LinesAt = Long.MIN_VALUE;

    static String cpd0Last;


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


    static void cpd0Forget() {
        cpd0At = Long.MIN_VALUE;
    }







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


    private static Cp track(Object c) {
        Cp s = CP.get(c);
        if (s == null) {
            if (CP.size() >= MAX_TRACKED) CP.clear();
            s = new Cp();
            CP.put(c, s);
        }
        return s;
    }


    static final String P_CPWAIT_OFF = "persist.gen5w.hud.cpwait.off";
    private static long cpWaitAt = Long.MIN_VALUE;
    private static boolean cpWaitOn;

    private static boolean waiting;

    private static boolean judges;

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


    static void cpWaitForget() { cpWaitAt = Long.MIN_VALUE; waiting = judges = false; nCpWait = 0; }


    interface CpRun {

        boolean can(Object u);
        boolean post(Runnable r, long ms);
        void run(Object u, Object id, Object c) throws Throwable;

        boolean ours();
    }

    static CpRun cpRun = new CpRun() {
        private java.lang.reflect.Method m;
        private Class<?> of;
        private android.os.Handler h;


        private synchronized java.lang.reflect.Method m(Object u) {
            if (of == u.getClass()) return m;
            of = u.getClass();
            m = null;
            for (java.lang.reflect.Method x : of.getDeclaredMethods()) {
                Class<?>[] p = x.getParameterTypes();
                if (p.length != 2 || p[0] != Integer.class || p[1] != Object.class || x.getReturnType() != void.class || java.lang.reflect.Modifier.isStatic(x.getModifiers())) continue;
                if (m != null) return m = null;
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








    public static boolean cpWait(Object u, Object id, Object c, int[] facts) {
        try {
            synchronized (Near.class) {
                waiting = false;
                judges = cpWaitOn() && cpRun.can(u);
                boolean limit = limitOf == Thread.currentThread();
                Cp s = c == null ? null : CP.get(c);
                if (limit && (s == null || s.wait.waiting() == 0)) return waiting = true;
                boolean set = facts != null && facts.length >= 7 && facts[5] == ROUTE_SET;
                int idx = judges && set ? index(c) : -1;
                if (idx < 0) {
                    if (s != null) s.wait.end();
                    return false;
                }
                int m = facts[6];
                s = track(c);
                s.gateIdx = -1;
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
                        s.putOff = true;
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
                synchronized (u) {
                    int[] f = Word.facts.get(u, id, c);
                    synchronized (Near.class) {
                        if (CP.get(c) != s || s.wait.waiting() != wait) return;
                        if (!cpWaitOn() || f == null || f.length < 6 || f[5] != ROUTE_SET) {
                            s.wait.end();
                            return;
                        }
                    }
                    if (!cpRun.ours()) return;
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


    static synchronized boolean cpWaiting() { return waiting; }


    public static synchronized boolean cpWaitTake() {
        boolean w = waiting;
        waiting = false;
        return w;
    }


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

        }
    }


    static synchronized boolean cpWaits(Object c) {
        Cp s = CP.get(c);
        return s != null && s.wait.waiting() != 0;
    }


    public static synchronized int cpd0Held() {
        try {
            for (Cp s : CP.values()) {
                if (s != null && s.gateIdx >= 0) return s.gateIdx;
                if (s != null && s.wait.waiting() != 0) return s.wait.index();
            }
        } catch (Throwable x) {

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

        if (newKey && turnChanged && !jumpPending && !riseRecent && s.last >= 0 && meters == s.last
                && !(s.putOff && s.putOffIndex == index && s.putOffType == type)) {
            s.putOff = true;
            s.putOffIndex = index;
            s.putOffType = type;
            return -1;
        }


        if (!newKey && !jumpPending && s.last >= 0
                && ((s.last <= cfgPassNear && meters > s.last + cfgPassRise) || meters > s.last + cfgNewJump)
                && meters <= d) {
            s.jump = meters;
            return s.shown;
        }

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


    public static synchronized void cpForget(Object c) {
        try {
            Cp s = CP.get(c);
            if (s != null) s.forget();
            CpDist.reset();
            Trig.curReset();
            HudList.reset();
        } catch (Throwable t) {
            Trig.err("near-forget", t);
        }
    }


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

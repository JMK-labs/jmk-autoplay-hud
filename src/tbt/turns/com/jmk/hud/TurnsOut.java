package com.jmk.hud;

import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Method;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */


























public final class TurnsOut {
    private static final String TAG = "JMKHUD";
    static final int LOGS_MAX = 120;
    static final long LOG_WINDOW_MS = 300000L;

    private TurnsOut() {
    }

    private static long logWindow;
    private static int logs;
    private static String lastLine;

    private static synchronized void line(String s) {
        if (s.equals(lastLine)) return;
        lastLine = s;
        long now = SystemClock.elapsedRealtime();
        if (now - logWindow >= LOG_WINDOW_MS) {
            logWindow = now;
            logs = 0;
        }
        if (logs >= LOGS_MAX) return;
        logs++;
        Log.i(TAG, "Turn: " + s);
    }


    private static int aaNearEvent = -1;
    private static boolean aaNearOurs;
    private static String aaNearGrade;
    private static int aaAngle, aaFarIcon;

    private static volatile int aaFac, aaFacEvent = -1;





    public static int aaFar(int event, int side, int icon) {
        syncTurnCfg();
        int r;
        try {
            r = Turns.aaFar(event, side, icon);
        } catch (Throwable t) {
            return icon;
        }
        try {
            int fac = Word.aaFacilityIcon(event, side);
            aaFac = fac;
            aaFacEvent = event;
            if (fac != 0) return fac;
        } catch (Throwable t) {
            aaFac = 0;
        }
        return r;
    }






    static int[] aaFacNear(int event, int side, int far, int meters, int d) {
        int fac = aaFac;
        if (fac == 0 || far != fac || event != aaFacEvent || meters < 0 || meters > d) return null;
        if (!off(P_GRADE_OFF)) {
            int[] g = Turns.nearGrade(fac);
            if (g != null) {
                aaNearGrade = "near-grade";
                return new int[] { g[0], g[1], Turns.bar(meters, d), 0, g[1] * 10 };
            }
        }
        int nf = Turns.nearFacility(fac);
        if (nf == 0) return null;
        aaNearGrade = "near-facility";
        return new int[] { nf, 0, Turns.bar(meters, d), 0, 0 };
    }





    public static synchronized int[] aaNear(int event, int side, int far, int farDir, int meters) {
        try {
            int d = Near.window();
            aaNearGrade = null;
            int[] r = aaFacNear(event, side, far, meters, d);
            if (r == null) r = Turns.aaNear(event, side, meters, d);
            if (r == null) r = Turns.aaRound(event, farDir, meters, d);
            aaNearEvent = event;
            aaNearOurs = r != null;
            aaJEvent = event;
            aaJSide = side;
            aaJMeters = meters;
            aaJFresh = true;
            return r;
        } catch (Throwable t) {
            aaNearOurs = false;
            aaNearGrade = null;
            return null;
        }
    }


    public static float aaDir(int[] result, float dir) {
        try {
            return Turns.aaDir(result, dir);
        } catch (Throwable t) {
            return dir;
        }
    }


    public static synchronized void aaIn(int angle, int far) {
        aaAngle = angle;
        aaFarIcon = far;
    }


    public static synchronized void aaOut(int event, int side, int display, float dir) {
        Out.cl("aa", -1, aaFarIcon, display, dir);
        try {
            int fac = aaFac;
            String farRule = fac != 0 && aaFarIcon == fac ? "facility" : Turns.aaFarRule(event, aaFarIcon);
            String g = aaNearGrade;
            line(Turns.aaLine(event, side, aaAngle, aaFarIcon, farRule, display, dir,
                    g != null && aaNearOurs ? g : Turns.aaNearRule(aaNearEvent, aaNearOurs)));
        } catch (Throwable t) {

        }
    }



    static final String P_GRADE_OFF = "persist.gen5w.hud.grade.off";

    static final String P_RING_OFF = "persist.gen5w.hud.cpring.off";





    static final String P_RECLR_ON = "persist.gen5w.hud.reclr.on";

    static final int ST_LOADING = 3, ST_REROUTING = 5;

    static final int RECLR_FAR = 8;





    static final String P_KPDIST_ON = "persist.gen5w.hud.kpdist.on";

    static final String P_TURN_CFG = "persist.gen5w.hud.turn.cfg";
    static final long PROP_MS = 3000L;
    private static volatile Method propM;
    private static volatile boolean propFailed;
    private static final java.util.HashMap<String, long[]> PROPS = new java.util.HashMap<String, long[]>();
    private static long turnCfgAt = Long.MIN_VALUE;

    static void syncTurnCfg() {
        try {
            long now = SystemClock.elapsedRealtime();
            synchronized (PROPS) {
                if (turnCfgAt != Long.MIN_VALUE && now - turnCfgAt >= 0 && now - turnCfgAt < PROP_MS) return;
                turnCfgAt = now;
            }
            String v = "";
            if (!propFailed) {
                try {
                    Method m = propM;
                    if (m == null) {
                        m = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class);
                        propM = m;
                    }
                    Object r = m.invoke(null, P_TURN_CFG, "");
                    v = r == null ? "" : String.valueOf(r).trim();
                } catch (Throwable x) {
                    propFailed = true;
                }
            }
            Turns.applyTurnCfg(v);
        } catch (Throwable ignored) {
        }
    }


    static boolean off(String name) {
        try {
            long now = SystemClock.elapsedRealtime();
            synchronized (PROPS) {
                long[] c = PROPS.get(name);
                if (c != null && now - c[0] >= 0 && now - c[0] < PROP_MS) return c[1] != 0;
                boolean v = false;
                if (!propFailed) {
                    try {
                        Method m = propM;
                        if (m == null) {
                            m = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class);
                            propM = m;
                        }
                        Object r = m.invoke(null, name, "");
                        String t = r == null ? "" : String.valueOf(r).trim();
                        v = "1".equals(t) || "true".equalsIgnoreCase(t);
                    } catch (Throwable t) {
                        propFailed = true;
                    }
                }
                PROPS.put(name, new long[] { now, v ? 1 : 0 });
                return v;
            }
        } catch (Throwable t) {
            return false;
        }
    }


    static void propsForget() {
        synchronized (PROPS) { PROPS.clear(); }
        synchronized (MODES) { MODES.clear(); }
    }


    static final String P_RING8 = "persist.gen5w.hud.ring8.on";
    private static final java.util.HashMap<String, long[]> MODES = new java.util.HashMap<String, long[]>();


    static int mode(String name) {
        try {
            long now = SystemClock.elapsedRealtime();
            synchronized (MODES) {
                long[] c = MODES.get(name);
                if (c != null && now - c[0] >= 0 && now - c[0] < PROP_MS) return (int) c[1];
                int v = 0;
                if (!propFailed) {
                    try {
                        Method m = propM;
                        if (m == null) {
                            m = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class);
                            propM = m;
                        }
                        Object r = m.invoke(null, name, "");
                        String t = r == null ? "" : String.valueOf(r).trim();
                        if (t.length() == 1 && t.charAt(0) >= '0' && t.charAt(0) <= '9') v = t.charAt(0) - '0';
                    } catch (Throwable t) {
                        propFailed = true;
                    }
                }
                MODES.put(name, new long[] { now, v });
                return v;
            }
        } catch (Throwable t) {
            return 0;
        }
    }



    static final int AA_REROUTING = 3;

    private static volatile int aaLastSt = -1;









    public static void aaStatus(Object mgr, int st) {
        try {
            int last = aaLastSt;
            aaLastSt = st;
            if (st != AA_REROUTING || last == AA_REROUTING || mgr == null) return;
            if (!off(P_RECLR_ON)) return;
            if (PhoneGate.offNoClear()) {
                line("aa status 3 -> clear (reroute) gated");
                return;
            }
            line("aa status 3 -> clear (reroute) " + aaClear(mgr));
        } catch (Throwable t) {

        }
    }

    private static String aaClear(Object mgr) {
        try {
            if (aaInt(mgr, "mNavLive") == 0) return "idle";
            if (!MainOwner.canClear(MainOwner.ROLE_AA)) return "owner";
            Class<?> k = mgr.getClass();
            java.lang.reflect.Field cf = k.getDeclaredField("mClusterService");
            cf.setAccessible(true);
            Object c = cf.get(mgr);
            if (c != null) {
                c.getClass().getMethod("updateTBTInfo", int.class, int.class, float.class, float.class, int.class, int.class, int.class, int.class, int.class)
                        .invoke(c, RECLR_FAR, 0, 0f, 0f, 0, -1, 0, 0, -1);
            }
            Method blank = k.getDeclaredMethod("sendHudBlank");
            blank.setAccessible(true);
            blank.invoke(mgr);
            Guide.end();
            return "done";
        } catch (Throwable t) {
            return "fail";
        }
    }


    private static int aaInt(Object mgr, String name) {
        try {
            java.lang.reflect.Field f = mgr.getClass().getDeclaredField(name);
            f.setAccessible(true);
            if (f.getType() == boolean.class) return f.getBoolean(mgr) ? 1 : 0;
            return f.getInt(mgr);
        } catch (Throwable t) {
            return 0;
        }
    }


    static void aaStatusForget() {
        aaLastSt = -1;
    }







    static final String P_AAPE14 = "persist.gen5w.hud.aape14.on";

    private static volatile CpJunction.Lane[] aaJLanes;

    private static int aaJEvent = -1, aaJSide, aaJMeters = -1;
    private static boolean aaJFresh;
    private static volatile String aaJLast;
    private static volatile Method cluData14;
    private static volatile Class<?> cluData14Class;


    static boolean aaPe14On() {
        return off(P_AAPE14);
    }





    public static void aaLanes(byte[] frame) {
        try {
            aaJLanes = aaPe14On() ? CpJunction.lanesFromFrame(frame) : null;
        } catch (Throwable t) {
            aaJLanes = null;
        }
    }








    public static void aaJunction(Object cluster) {
        try {
            boolean fresh;
            int ev, sd, m;
            synchronized (TurnsOut.class) {
                fresh = aaJFresh;
                aaJFresh = false;
                ev = aaJEvent;
                sd = aaJSide;
                m = aaJMeters;
            }
            if (!aaPe14On()) {
                if (CpJunction.isShown() && CpJunction.clear()) {
                    aaClu14(cluster, CpJunction.CLEAR_VAL, CpJunction.CLEAR_VAL);
                    aaJLine("aa pe14 clear (switch off)");
                }
                return;
            }
            int type = Word.aaType(ev, sd);
            int meters = fresh ? m : -1;
            CpJunction.Lane[] lanes = aaJLanes;
            int key = (ev << 4) ^ sd;
            CpJunction.Action act = CpJunction.evaluate(key, CpJunction.ROUTE_ACTIVE, type, -1, meters, Near.window(), 0, 0, lanes);
            String what;
            if (act.kind == CpJunction.ACTION_SHOW) {
                aaClu14(cluster, act.imageA, act.imageB);
                if (!CpJunction.markSent(act.epoch, key, act.imageA, act.imageB, 0, act.laneSignature, -1)) {
                    aaClu14(cluster, CpJunction.CLEAR_VAL, CpJunction.CLEAR_VAL);
                    what = "clear (raced)";
                } else {
                    what = "show " + act.imageA + "/" + act.imageB;
                }
            } else if (act.kind == CpJunction.ACTION_CLEAR) {
                aaClu14(cluster, CpJunction.CLEAR_VAL, CpJunction.CLEAR_VAL);
                what = "clear why=" + act.why;
            } else {
                return;
            }
            aaJLine("aa pe14 " + what + " ev " + ev + " side " + sd + " type " + type + " " + meters + " m lanes " + (lanes == null ? 0 : lanes.length));
        } catch (Throwable t) {

        }
    }





    public static void aaJunctionClear(Object cluster) {
        try {
            aaJLanes = null;
            synchronized (TurnsOut.class) {
                aaJFresh = false;
            }
            if (CpJunction.isShown() && CpJunction.clear()) {
                aaClu14(cluster, CpJunction.CLEAR_VAL, CpJunction.CLEAR_VAL);
                aaJLine("aa pe14 clear (hud clear)");
            }
        } catch (Throwable t) {

        }
    }


    private static void aaClu14(Object cluster, int a, int b) {
        if (cluster == null) return;
        try {
            Method m = cluData14;
            if (m == null || cluData14Class != cluster.getClass()) {
                m = cluster.getClass().getMethod("updateCluDataNew_14", int.class, int.class, int.class, int.class, int.class);
                cluData14 = m;
                cluData14Class = cluster.getClass();
            }
            m.invoke(cluster, a, b, CpJunction.RESERVED_C, 0, 0);
        } catch (Throwable t) {

        }
    }


    private static void aaJLine(String s) {
        if (s.equals(aaJLast)) return;
        aaJLast = s;
        line(s);
    }


    static void aaJunctionForget() {
        aaJLanes = null;
        aaJLast = null;
        synchronized (TurnsOut.class) {
            aaJFresh = false;
            aaJEvent = -1;
            aaJSide = 0;
            aaJMeters = -1;
        }
        CpJunction.clear();
    }


    private static volatile Class<?> leafia;
    private static volatile Method factsM;
    private static volatile boolean factsFailed;
    private static volatile int[] cpFacts;
    private static volatile String cpFarRule = "none", cpNearRule = "none";

    private static volatile int cpFacIcon;
    private static volatile Object cpRoute;


    private static int[] facts(Object u, Object id, Object c) {
        if (factsFailed) return null;
        try {
            Method m = factsM;
            Class<?> k = leafia;
            if (m == null || k == null) {
                k = Class.forName("com.leafia.kr.LeafiaCpStandard");
                m = k.getDeclaredMethod("facts", Object.class, Object.class, Object.class);
                m.setAccessible(true);
                leafia = k;
                factsM = m;
            }
            Object r;
            synchronized (k) {
                r = m.invoke(null, u, id, c);
            }
            return r instanceof int[] ? (int[]) r : null;
        } catch (NoSuchMethodException e) {
            factsFailed = true;
            Log.w(TAG, "Turn: cp facts not found, the far icon stays Leafia's: " + e);
            return null;
        } catch (ClassNotFoundException e) {
            factsFailed = true;
            Log.w(TAG, "Turn: cp facts not found, the far icon stays Leafia's: " + e);
            return null;
        } catch (Throwable t) {
            return null;
        }
    }





    public static int cpFar(Object u, Object id, Object c, int table, int icon) {
        if (PhoneGate.off()) return 0;
        if (Near.cpWaitTake()) return 0;
        syncTurnCfg();
        try {
            int[] f = facts(u, id, c);
            cpFacts = f;
            cpRoute = c;
            cpFacIcon = 0;
            cpNearRule = "none";
            if (f == null || f.length < 6 || f[5] == 0) {
                cpFarRule = "none";
                return icon;
            }
            if ((f[5] == ST_LOADING || f[5] == ST_REROUTING) && off(P_RECLR_ON)) {
                cpFarRule = "reroute";
                return RECLR_FAR;
            }
            String[] why = new String[1];
            int far = Turns.cpFar(f[0], f[1], f[2], f[3], f[4] != 0, f[5], table, icon, !off(P_RING_OFF), why);
            cpFarRule = why[0];
            int fac = Word.facilityIcon();
            if (fac != 0) {
                far = fac;
                cpFarRule = "facility";
                cpFacIcon = fac;
            }
            return far;
        } catch (Throwable t) {
            cpFarRule = "none";
            return icon;
        }
    }


    private static volatile int[] nearFacts;
    private static int ring8Frames;
    private static long ring8Window;
    private static int ring8Logs;
    static final int RING8_LOGS_MAX = 600;









    public static int[] cpNearOut(int[] near) {
        int[] out = near;
        try {
            if (near == null || near.length < 4) return near;
            if (near[0] == Turns.NEAR_ROUND_CCW || near[0] == Turns.NEAR_ROUND_CCW + 1) {
                int m = mode(P_RING8);
                if (m >= 1 && m <= 3) {
                    int[] f = nearFacts;
                    boolean known = f != null && f.length >= 6;
                    int[] r = known ? Turns.ring8(m, near, f[0], f[1], f[2], f[3], f[4] != 0) : null;
                    ring8Line(m, f, near, r);
                    if (r != null) out = r;
                }
            }
        } catch (Throwable t) {
            out = near;
        }
        if (out != near) return ringDir(out);
        return ringDir(sideOut(near));
    }


    static final String P_RINGDIR_OFF = "persist.gen5w.hud.ringdir.off";


    private static int[] ringDir(int[] near) {
        try {
            int[] r = Turns.ringDir(near);
            if (r == near || off(P_RINGDIR_OFF)) return near;
            cpNearRule = cpNearRule + "+step";
            return r;
        } catch (Throwable t) {
            return near;
        }
    }






    static final String P_SIDE = "persist.gen5w.hud.side.on";

    private static volatile int[] cpAngles;
    private static int sideFrames;
    private static long sideWindow;
    private static int sideLogs;
    static final int SIDE_LOGS_MAX = 600;


    public static boolean sideOn() {
        return off(P_SIDE);
    }





    public static void cpAngles(int[] angles) {
        cpAngles = angles;
    }






    static int[] sideOut(int[] near) {
        try {
            if (!sideOn()) return near;
            int[] a = cpAngles;
            int[] f = nearFacts;
            boolean known = f != null && f.length >= 6;
            boolean hasExit = known && f[4] != 0;
            int exit = known ? f[3] : 0;
            int bits = near[3] != 0 ? 0 : Turns.sideBits(a, exit, hasExit);
            int[] r = near;
            if (bits != 0) {
                r = near.clone();
                r[3] = bits;
            }
            sideLine(a, hasExit, exit, near, r);
            return r;
        } catch (Throwable t) {
            return near;
        }
    }

    private static synchronized void sideLine(int[] a, boolean hasExit, int exit, int[] in, int[] out) {
        try {
            long now = SystemClock.elapsedRealtime();
            if (now - sideWindow >= LOG_WINDOW_MS || now < sideWindow) {
                sideWindow = now;
                sideLogs = 0;
            }
            sideFrames++;
            if (sideLogs >= SIDE_LOGS_MAX) return;
            sideLogs++;
            StringBuilder b = new StringBuilder("Turn: side bits=");
            b.append(out == in ? "none" : "0x" + Integer.toHexString(out[3] & 0xffff)).append(" from angles ");
            if (a == null || a.length == 0) {
                b.append("none");
            } else {
                for (int i = 0; i < a.length; i++) b.append(i == 0 ? "" : ",").append(a[i]);
            }
            b.append(" exit ").append(hasExit ? String.valueOf(exit) : "none").append(" n=").append(sideFrames).append(" near ").append(in[0]).append(" @").append(in[1]);
            if (in[3] != 0) b.append(" (kept side 0x").append(Integer.toHexString(in[3] & 0xffff)).append(")");
            Log.i(TAG, b.toString());
        } catch (Throwable t) {

        }
    }

    private static synchronized void ring8Line(int m, int[] f, int[] in, int[] out) {
        try {
            long now = SystemClock.elapsedRealtime();
            if (now - ring8Window >= LOG_WINDOW_MS || now < ring8Window) {
                ring8Window = now;
                ring8Logs = 0;
            }
            ring8Frames++;
            if (ring8Logs >= RING8_LOGS_MAX) return;
            ring8Logs++;
            String facts = f == null || f.length < 6 ? "type ? side ? junction ? exit ?"
                    : "type " + f[0] + " side " + f[1] + " junction " + f[2] + " exit " + (f[4] != 0 ? String.valueOf(f[3]) : "none");
            String enc = out == null ? "none" : m == 1 ? "a" : m == 2 ? "b" : "c";
            Log.i(TAG, "Turn: ring8 enc=" + enc + " mode=" + m + " n=" + ring8Frames + " " + facts + " near " + in[0] + " @" + in[1] + " side 0x"
                    + Integer.toHexString(in[3] & 0xffff) + (out == null ? " (as before: no exit angle)" : " -> " + out[0] + " @" + out[1] + " side 0x" + Integer.toHexString(out[3] & 0xffff)));
        } catch (Throwable t) {

        }
    }


    public static int[] cpNear(int[] nativeTurn, int[] facts) {
        nearFacts = facts;
        try {
            if (facts == null || facts.length < 6) return nativeTurn;
            if ("reroute".equals(cpFarRule)) {
                cpNearRule = "reroute";
                Guide.end();
                return null;
            }
            if ("facility".equals(cpFarRule)) {
                if (!off(P_GRADE_OFF)) {
                    int[] g = Turns.nearGrade(cpFacIcon);
                    if (g != null) {
                        cpNearRule = "near-grade";
                        return g;
                    }
                }
                int nf = Turns.nearFacility(cpFacIcon);
                if (nf != 0) {
                    cpNearRule = "near-facility";
                    return new int[] { nf, 0 };
                }
            }
            String[] why = new String[1];
            int[] r = Turns.cpNear(nativeTurn, facts[0], facts[1], facts[2], facts[3], facts[4] != 0, facts[5], why);
            cpNearRule = why[0];
            if (r == null && "kp-fallback".equals(cpFarRule) && facts[5] == 1 && facts.length > 6 && facts[6] >= 0 && off(P_KPDIST_ON)) {
                HudList.dist(facts[6]);
                Out.metres(facts[6]);
            }
            return r;
        } catch (Throwable t) {
            return nativeTurn;
        }
    }


    public static void cpSent(int far, int display, float dir) {
        try {
            int idx = -1;
            try { Object c = cpRoute; if (c != null) idx = Near.index(c); } catch (Throwable x) { idx = -1; }
            Out.cl("cp", idx, far, display, dir);
        } catch (Throwable t) {

        }
        try {
            int[] f = cpFacts;
            if (f != null && f.length >= 6 && f[5] != 0) count(f[0], f[4], f[3]);
            pick(f, far);
            Words.sent(far, cpFarRule, display, dir, cpNearRule);
            line(Turns.cpLine(cpFacts, far, cpFarRule, display, dir, cpNearRule));
        } catch (Throwable t) {

        }
    }

    private static int pickIdx = -2, pickType = -2, pickFar = -2, pickWas = -1;






    private static synchronized void pick(int[] f, int far) {
        try {
            if (f == null || f.length < 6 || f[5] == 0) return;
            Object c = cpRoute;
            int idx = -1, n = -1;
            if (c != null) {
                try { idx = Near.index(c); } catch (Throwable t) { idx = -1; }
                n = Near.listLen(c);
            }
            if (idx == pickIdx && f[0] == pickType && far == pickFar) return;
            int was = pickIdx == -2 ? -1 : pickIdx;
            if (idx != pickIdx) pickWas = was;
            pickIdx = idx;
            pickType = f[0];
            pickFar = far;
            String hud = far < 64 ? (Out.twin(far) > 0 ? "twin" : "blank") : HudList.pending() ? "sent" : "same";
            Log.i(TAG, "EVT cp-pick idx=" + idx + " was=" + pickWas + " n=" + n + " type=" + f[0] + " far=" + far + " hud=" + hud + " seq=" + EvtLine.next()
                    + " pid=" + android.os.Process.myPid());
        } catch (Throwable t) {

        }
    }


    static synchronized void pickForget() {
        pickIdx = -2;
        pickType = -2;
        pickFar = -2;
        pickWas = -1;
    }

    private static volatile Method turnM;
    private static volatile boolean turnFailed;


    private static void count(int type, int known, int angle) {
        if (turnFailed) return;
        try {
            Method m = turnM;
            if (m == null) {
                m = Class.forName("com.jmk.hud.Evt").getMethod("turn", int.class, int.class, int.class);
                turnM = m;
            }
            m.invoke(null, type, known, angle);
        } catch (Throwable t) {
            turnFailed = true;
        }
    }
}

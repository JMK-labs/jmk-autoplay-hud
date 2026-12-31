package com.jmk.hud;

import android.util.Log;

import com.tcc.iap2.Iap2NotiMsg;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */











public final class RawLanes {
    private static final String TAG = "JMKHUD";
    private static final int MAX = 8;
    private static final int RAW = 0x0b;
    private static final int HEX_MAX = 256;
    private static boolean la, lb;

    private static int idx = -1;
    private static int lastSig = Integer.MIN_VALUE, lastIdx = -2, lastCur = -2, lastCnt = -2, lastShown = -2;
    private static long lastLogAt;











    static final int PEND_MAX = 8;
    private static final Object[] PEND_MSG = new Object[PEND_MAX];
    private static final int[] PEND_IDX = new int[PEND_MAX];
    private static final long[] PEND_AT = new long[PEND_MAX];
    private static int prevCur = -1;
    private static volatile boolean replaying;

    private static volatile boolean replayHeld;

    private static boolean lastHeld;

    private static volatile int lastDescM = -1;
    private static int holdLogs;

    static {
        for (int i = 0; i < PEND_MAX; i++) PEND_IDX[i] = -1;
    }


    public static synchronized boolean wasHeld() { return lastHeld; }


    public static int lastDescMetres() { return lastDescM; }


    static long clock = -1L;

    private static long nowMs() { return clock >= 0 ? clock : System.nanoTime() / 1000000L; }

    private static void holdLog(String what, int i, int cur, long age) {
        try {
            if (holdLogs >= 300) return;
            holdLogs++;
            Log.i(TAG, "cp lane: hold " + what + " idx=" + i + " cur=" + cur + " age=" + age);
        } catch (Throwable t) {

        }
    }


    private static synchronized void pend(Object msg, int i, int cur) {
        if (replaying) return;
        if (i < 0 || cur < 0) return;
        long now = nowMs();
        if (i > cur) {
            int same = -1, empty = -1, oldest = 0;
            for (int s = 0; s < PEND_MAX; s++) {
                if (PEND_MSG[s] != null) {
                    if (PEND_IDX[s] == i) { same = s; break; }
                    if (PEND_MSG[oldest] == null || PEND_AT[s] < PEND_AT[oldest]) oldest = s;
                } else if (empty < 0) {
                    empty = s;
                }
            }
            int slot;
            if (same >= 0) {
                slot = same;
            } else if (empty >= 0) {
                slot = empty;
            } else {
                holdLog("expire", PEND_IDX[oldest], cur, now - PEND_AT[oldest]);
                slot = oldest;
            }
            PEND_MSG[slot] = msg;
            PEND_IDX[slot] = i;
            PEND_AT[slot] = now;
            holdLog("held", i, cur, 0);
        } else {
            holdLog("drop", i, cur, 0);
        }
    }


    static void onCur(int v) {
        Object m = null;
        int pi = -1;
        long age = 0;
        boolean advanced = false;
        boolean rerouted = false;
        synchronized (RawLanes.class) {
            long now = nowMs();
            if (prevCur >= 0 && v < prevCur) {

                rerouted = true;
                for (int s = 0; s < PEND_MAX; s++) {
                    if (PEND_MSG[s] != null) {
                        holdLog("expire", PEND_IDX[s], v, now - PEND_AT[s]);
                        PEND_MSG[s] = null;
                        PEND_IDX[s] = -1;
                    }
                }
            } else if (prevCur >= 0 && v > prevCur) {
                advanced = true;
            }
            prevCur = v;
            for (int s = 0; s < PEND_MAX; s++) {
                if (PEND_MSG[s] == null) continue;
                int si = PEND_IDX[s];
                if (si < v) {
                    holdLog("expire", si, v, now - PEND_AT[s]);
                    PEND_MSG[s] = null;
                    PEND_IDX[s] = -1;
                } else if (si == v) {
                    m = PEND_MSG[s];
                    pi = si;
                    age = now - PEND_AT[s];
                    PEND_MSG[s] = null;
                    PEND_IDX[s] = -1;
                }
            }
        }
        boolean replayed = false;
        if (m != null) {
            int lead = Evt.laneLead();
            if (lead <= 0 || age > lead) {
                holdLog("expire", pi, v, age);
            } else {
                try {
                    replaying = true;
                    replayHeld = false;
                    Stock.applyLanes(m);
                    replayed = !replayHeld;
                    holdLog(replayHeld ? "drop" : "replay", pi, v, age);
                } catch (Throwable t) {
                    holdLog("expire", pi, v, age);
                    Evt.err("lane-replay", t);
                } finally {
                    replaying = false;
                }
            }
        }
        if (rerouted) notifyCurLane(v, true);
        else if (advanced && !replayed) notifyCurLane(v, false);
    }













    static final String P_OWN_OFF = "persist.gen5w.hud.cplanes.off";

    static String ownPropTest;
    private static boolean ownRead, ownOn;
    private static final int NONE = Integer.MIN_VALUE;

    private static int sayCur = -1, sayShow = -1, routes, words;

    private static int onScreen = NONE;
    private static Object lastMsg;

    private static volatile Thread clearing;

    private static final int[] PEND_WORD = new int[PEND_MAX];

    static synchronized boolean own() {
        if (!ownRead) {
            String v = ownPropTest;
            if (v == null) {
                try {
                    v = String.valueOf(Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class).invoke(null, P_OWN_OFF, ""));
                } catch (Throwable t) {
                    v = "";
                }
            }
            ownOn = !"1".equals(v.trim());
            ownRead = true;
        }
        return ownOn;
    }

    private static boolean speaks() { return sayCur >= 0 || sayShow >= 0; }


    private static boolean mayDraw(int i) {
        if (!speaks()) return routes > 0;
        return sayShow != 0 && (i < 0 || sayCur < 0 || i == sayCur);
    }


    private static void keep(Object msg, int i) {
        int slot = -1;
        boolean again = false;
        for (int s = 0; s < PEND_MAX && slot < 0; s++) if (PEND_MSG[s] != null && PEND_IDX[s] == i) { slot = s; again = true; }
        for (int s = 0; s < PEND_MAX && slot < 0; s++) if (PEND_MSG[s] == null) slot = s;
        if (slot < 0) {
            slot = 0;
            for (int s = 1; s < PEND_MAX; s++) if (PEND_AT[s] < PEND_AT[slot]) slot = s;
            holdLog("expire", PEND_IDX[slot], sayCur, nowMs() - PEND_AT[slot]);
        }
        PEND_MSG[slot] = msg;
        PEND_IDX[slot] = i;
        PEND_AT[slot] = nowMs();
        PEND_WORD[slot] = words;
        if (!again) holdLog("held", i, sayCur, 0);
    }


    static void said(int cur, int show) {
        Object m = null;
        long age = 0;
        int at = -1;
        boolean gone = false, back = false;
        synchronized (RawLanes.class) {
            boolean before = speaks();
            routes++;
            int was = sayCur;
            if (cur >= 0) sayCur = cur;
            if (show >= 0) sayShow = show == 0 ? 0 : 1;
            boolean first = !before && routes == 1;
            int word = words;
            if (cur >= 0 || show >= 0) words++;
            Evt.laneEvent(7, speaks() ? 1 : 2, 0, false);
            if (sayShow == 0) {
                gone = onScreen != NONE;
                for (int s = 0; s < PEND_MAX; s++) {
                    if (PEND_MSG[s] == null || PEND_WORD[s] >= words) continue;
                    holdLog("expire", PEND_IDX[s], sayCur, nowMs() - PEND_AT[s]);
                    PEND_MSG[s] = null;
                }
            } else {
                back = cur >= 0 && was >= 0 && cur < was;
                for (int s = 0; s < PEND_MAX; s++) {
                    if (PEND_MSG[s] == null) continue;
                    int i = PEND_IDX[s];
                    boolean of = !back || PEND_WORD[s] >= word;
                    if (of && (speaks() ? (sayCur < 0 || i < 0 || i == sayCur) : first)) {
                        m = PEND_MSG[s];
                        at = i;
                        age = nowMs() - PEND_AT[s];
                        PEND_MSG[s] = null;
                    } else if (!of || (sayCur >= 0 && i < sayCur)) {
                        holdLog("expire", i, sayCur, nowMs() - PEND_AT[s]);
                        PEND_MSG[s] = null;
                    }
                }
                gone = m == null && onScreen != NONE && onScreen >= 0 && sayCur >= 0 && onScreen != sayCur;
            }
        }
        if (back) notifyCurLane(sayCur, true);
        if (gone) takeAway(sayShow == 0 ? "the phone shows no lanes now" : "the phone is at lanes " + sayCur + ", not here yet");
        if (m == null) return;
        try {
            replaying = true;
            Stock.applyLanes(m);
            holdLog("replay", at, sayCur, age);
        } catch (Throwable t) {
            holdLog("expire", at, sayCur, age);
            Evt.err("lane-replay", t);
        } finally {
            replaying = false;
        }
    }


    private static void takeAway(String why) {
        Object m = lastMsg;
        if (m == null) return;
        int was = onScreen;
        try {
            clearing = Thread.currentThread();
            Stock.applyLanes(m);
            Log.i(TAG, "cp lane: lanes " + was + " taken away (" + why + ")");
            holdLog("clear", was < 0 ? 0 : was, Math.max(0, sayCur), 0);
        } catch (Throwable t) {
            Evt.err("lane-clear", t);
        } finally {
            clearing = null;
            onScreen = NONE;
        }
    }


    static synchronized int shownSet() { return onScreen == NONE ? -1 : Math.max(0, onScreen); }


    private static void routeOver() {
        if (own() && onScreen != NONE) takeAway("the route is not active");
    }


    static synchronized void holdReset() {
        sayCur = -1;
        sayShow = -1;
        routes = 0;
        words = 0;
        onScreen = NONE;
        lastMsg = null;
        ownRead = false;
        long now = nowMs();
        for (int s = 0; s < PEND_MAX; s++) {
            if (PEND_MSG[s] != null) {
                holdLog("expire", PEND_IDX[s], -1, now - PEND_AT[s]);
                PEND_MSG[s] = null;
                PEND_IDX[s] = -1;
            }
        }
        prevCur = -1;
        lastHeld = false;
        lastDescM = -1;
        holdLogs = 0;
    }


    static synchronized int pendingCount() {
        int c = 0;
        for (int s = 0; s < PEND_MAX; s++) if (PEND_MSG[s] != null) c++;
        return c;
    }

    private static void notifyCurLane(int cur, boolean reroute) {
        try {
            Class.forName("com.jmk.hud.CpNavBridge")
                    .getMethod("onCurLane", int.class, boolean.class)
                    .invoke(null, Integer.valueOf(cur), Boolean.valueOf(reroute));
        } catch (Throwable ignored) {
        }
    }

    private static void notifyRouteReset() {
        try {
            Class.forName("com.jmk.hud.CpNavBridge").getMethod("onRouteReset").invoke(null);
        } catch (Throwable ignored) {
        }
    }

    private static void notifyDistRoute(int state, int totalRem, int directDist, int curIdx) {
        try {
            Class.forName("com.jmk.hud.CpDist")
                    .getMethod("onRouteUpdate", int.class, int.class, int.class, int.class)
                    .invoke(null, Integer.valueOf(state), Integer.valueOf(totalRem), Integer.valueOf(directDist), Integer.valueOf(curIdx));
        } catch (Throwable ignored) {
        }
    }

    private static void notifyDistManeuver(int idx, int type, int segDist) {
        try {
            Class.forName("com.jmk.hud.CpDist")
                    .getMethod("onManeuverUpdate", int.class, int.class, int.class)
                    .invoke(null, Integer.valueOf(idx), Integer.valueOf(type), Integer.valueOf(segDist));
        } catch (Throwable ignored) {
        }
    }

    private static volatile java.lang.reflect.Method effCpInM;
    private static volatile boolean effLooked;

    private static void notifyEffectCpIn() {
        try {
            if (!effLooked) {
                effLooked = true;
                effCpInM = Class.forName("com.jmk.hud.EffectCheck").getMethod("cpIn");
            }
            java.lang.reflect.Method m = effCpInM;
            if (m != null) m.invoke(null);
        } catch (Throwable ignored) {

        }
    }

    private static final int[] STATUS = new int[MAX];
    private static final int[][] ANGLES = new int[MAX][];
    private static final int[][] HL = new int[MAX][];

    private RawLanes() { }



    private static volatile java.lang.reflect.Method rgRouteM, rgManM;
    private static volatile boolean rgLooked;




    static final String P_RGTRACE_OFF = "persist.gen5w.hud.rgtrace.off";
    static final long RG_PROP_MS = 3000L;
    private static final Object RG_LOCK = new Object();
    private static long rgAt = Long.MIN_VALUE;
    private static boolean rgOffV;

    static String rgPropTest;


    static boolean rgOff() {
        try {
            synchronized (RG_LOCK) {
                long t = System.nanoTime() / 1000000L;
                if (rgAt != Long.MIN_VALUE && t - rgAt >= 0 && t - rgAt < RG_PROP_MS) return rgOffV;
                String v = rgPropTest;
                if (v == null) {
                    try {
                        Object r = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class).invoke(null, P_RGTRACE_OFF, "");
                        v = r == null ? "" : String.valueOf(r);
                    } catch (Throwable x) {
                        v = "";
                    }
                }
                v = v.trim();
                rgOffV = "1".equals(v) || "true".equalsIgnoreCase(v);
                rgAt = t;
                return rgOffV;
            }
        } catch (Throwable t) {
            return false;
        }
    }


    static void rgForget() {
        synchronized (RG_LOCK) { rgAt = Long.MIN_VALUE; }
    }

    private static void rgLook() {
        if (rgLooked) return;
        try {
            Class<?> k = Class.forName("com.jmk.hud.Resub");
            java.lang.reflect.Method r = k.getDeclaredMethod("traceRoute", int.class, int.class);
            r.setAccessible(true);
            java.lang.reflect.Method m = k.getDeclaredMethod("traceManeuver");
            m.setAccessible(true);
            rgRouteM = r;
            rgManM = m;
        } catch (Throwable t) {

        }
        rgLooked = true;
    }

    static void rgRoute(int state, int curIdx) {
        try {
            if (rgOff()) return;
            rgLook();
            java.lang.reflect.Method m = rgRouteM;
            if (m != null) m.invoke(null, state, curIdx);
        } catch (Throwable t) {

        }
    }

    static void rgManeuver() {
        try {
            if (rgOff()) return;
            rgLook();
            java.lang.reflect.Method m = rgManM;
            if (m != null) m.invoke(null);
        } catch (Throwable t) {

        }
    }










    public static void cur(Object msg, int kind) {
        try {
            if (kind == 2) {
                rgManeuver();
                notifyEffectCpIn();
                Idx.man(msg);
                if (msg instanceof Iap2NotiMsg) {
                    Iap2NotiMsg.Iap2ObjGroup g2 = ((Iap2NotiMsg) msg).getItemGroup();
                    if (g2 != null) {
                        int n2 = g2.getItemCnt(), mIdx = -1, mType = -1, segDist = -1;
                        for (int i = 0; i < n2; i++) {
                            Iap2NotiMsg.Iap2ObjItem it = g2.getObjItem(i);
                            if (it == null) continue;
                            int id = it.getItemId();
                            if (id == 1) mIdx = num(it);
                            else if (id == 3) mType = num(it);
                            else if (id == 5) segDist = num(it);
                        }
                        if (mIdx >= 0) notifyDistManeuver(mIdx, mType, segDist);
                    }
                }
                return;
            }
            if (kind != 1 || !(msg instanceof Iap2NotiMsg)) return;
            Iap2NotiMsg.Iap2ObjGroup g = ((Iap2NotiMsg) msg).getItemGroup();
            if (g == null) return;
            int n = g.getItemCnt();
            int state = Integer.MIN_VALUE, totalRem = -1, directDist = -1, curIdx = -1;
            int laneCur = -1, laneCnt = -1, laneShown = -1;
            boolean hasDistField = false;
            for (int i = 0; i < n; i++) {
                Iap2NotiMsg.Iap2ObjItem it = g.getObjItem(i);
                if (it == null) continue;
                int id = it.getItemId();
                if (id == 1) {
                    int v = num(it);
                    if (v >= 0) { state = v; hasDistField = true; }
                } else if (id == 7) {
                    int v = num(it);
                    if (v >= 0) { totalRem = v; hasDistField = true; }
                } else if (id == 10) {
                    int v = num(it);
                    if (v >= 0) { directDist = v; hasDistField = true; }
                } else if (id == 13) {
                    int v = num(it);
                    if (v >= 0) { curIdx = v; hasDistField = true; }
                } else if (id == 16) {
                    int v = num(it);
                    if (v >= 0) laneCur = v;
                } else if (id == 17) {
                    int v = num(it);
                    if (v >= 0) laneCnt = v;
                } else if (id == 18) {
                    int v = num(it);
                    if (v >= 0) laneShown = v;
                }
            }
            rgRoute(state, curIdx);
            if (hasDistField) notifyDistRoute(state, totalRem, directDist, curIdx);
            if (state != Integer.MIN_VALUE && state != 1) {


                routeOver();
                holdReset();
                Evt.callNoArg("com.jmk.hud.Trig", "curReset");
                Evt.callNoArg("com.jmk.hud.Near", "cpReset");
                notifyCurLane(0, true);
                return;
            }
            if (own()) {
                if (laneCur >= 0) Evt.laneEvent(4, laneCur, 0, false);
                if (laneCnt >= 0) Evt.laneEvent(5, laneCnt, 0, false);
                if (laneShown >= 0) Evt.laneEvent(6, laneShown, 0, false);
                said(laneCur, laneShown);
                return;
            }
            if (laneCur >= 0) {
                Evt.laneEvent(4, laneCur, 0, false);
                onCur(laneCur);
            }
            if (laneCnt >= 0) Evt.laneEvent(5, laneCnt, 0, false);
            if (laneShown >= 0) Evt.laneEvent(6, laneShown, 0, false);
        } catch (Throwable t) {
            Evt.err("cur-hook", t);
        }
    }


    private static int num(Iap2NotiMsg.Iap2ObjItem it) {
        int[] a = it.getItemIntArray();
        if (a != null && a.length > 0) return a[0];
        byte[] b = it.getItemByteArray();
        if (b != null && b.length == 4) {
            int v = ((b[0] & 0xff) << 24) | ((b[1] & 0xff) << 16) | ((b[2] & 0xff) << 8) | (b[3] & 0xff);
            return v < 0 ? -1 : v;
        }
        if (b != null && b.length == 2) return u16(b, 0);
        if (b != null && b.length == 1) return b[0] & 255;
        return -1;
    }


    public static synchronized int decode(Object msg) {
        int top = 0, items = 0, lanes = 0, descM = -1;
        String bad = null;
        la = false; lb = false;
        if (clearing == Thread.currentThread()) {
            lastHeld = false;
            lastDescM = -1;
            Evt.laneCleared();
            return 0;
        }
        try {
            Iap2NotiMsg.Iap2ObjGroup g = msg == null ? null : ((Iap2NotiMsg) msg).getItemGroup();
            if (g == null) {
                bad = "no params";
            } else {
                top = g.getItemCnt();
                first(g, top);
                idx = -1;
                for (int i = 0; i < top && bad == null; i++) {
                    Iap2NotiMsg.Iap2ObjItem it = g.getObjItem(i);
                    if (it != null && it.getItemId() == 1) {
                        byte[] ib = it.getItemByteArray();
                        if (ib != null && ib.length == 2) idx = u16(ib, 0);
                    }
                    if (it != null && it.getItemId() == 3 && descM < 0) {
                        descM = parseDescMetres(it.getItemByteArray());
                    }
                    if (it == null || it.getItemId() != 2) continue;
                    items++;
                    if (it.getItemParamType() != RAW) { bad = "param 2 is not raw (type " + it.getItemParamType() + ")"; break; }
                    if (lanes >= MAX) continue;
                    bad = lane(it.getItemByteArray(), lanes);
                    if (bad == null) lanes++;
                }
            }
        } catch (Throwable t) {
            bad = "error " + t.getClass().getName();
        }
        try {
            String lay = la && lb ? "ab" : la ? "a" : lb ? "b" : "-";
            boolean rp = replaying;
            if (bad != null) {
                lastHeld = false;
                lastDescM = -1;
                Log.i(TAG, "cp lanes: raw n=" + top + " items=" + items + " lanes=" + lanes + " bad " + bad);
                Evt.raw(false, lay, code(bad));
                return -1;
            }
            if (lanes > 0 && observe(lanes, rp)) {
                lastHeld = true;
                if (rp) replayHeld = true;
                if (own()) { if (!rp) keep(msg, idx); } else
                pend(msg, idx, Evt.curLane());


                if (!rp) {
                    Log.i(TAG, "cp lanes: raw n=" + top + " items=" + items + " lanes=" + lanes + " layout=" + lay + " held");
                    Evt.raw(true, lay, null);
                }
                return -1;
            }
            lastHeld = false;
            lastDescM = lanes > 0 ? descM : -1;
            Log.i(TAG, "cp lanes: raw n=" + top + " items=" + items + " lanes=" + lanes + " layout=" + lay + (rp ? " sent again" : " sent"));
            if (!rp) Evt.raw(true, lay, null);
            onScreen = lanes > 0 ? idx < 0 ? -1 : idx : NONE;
            lastMsg = msg;
            if (lanes > 0) Evt.laneSent(idx);
            else Evt.laneCleared();
        } catch (Throwable t) {

        }
        return lanes;
    }





    private static boolean observe(int lanes, boolean again) {
        try {
            int cur = Evt.curLane(), cnt = Evt.curInfo(1), shown = Evt.curInfo(2), sig = 17;
            boolean good = false, mismatch = idx >= 0 && cur >= 0 && idx != cur;
            StringBuilder st = new StringBuilder(), hl = new StringBuilder();
            for (int i = 0; i < lanes; i++) {
                int s = STATUS[i];
                if (s == 1 || s == 2) good = true;
                sig = sig * 31 + s;
                if (i > 0) { st.append(','); hl.append(','); }
                st.append(s);
                int[] a = ANGLES[i], h = HL[i];
                int na = a == null ? 0 : a.length, nh = h == null ? 0 : h.length;
                for (int k = 0; k < na; k++) sig = sig * 31 + a[k];
                for (int k = 0; k < nh; k++) { sig = sig * 31 + h[k]; hl.append(k > 0 ? "/" : "").append(h[k]); }
                if (nh == 0) hl.append('-');
            }
            long t = System.nanoTime() / 1000000L;
            boolean own = own();
            boolean far = !own && Evt.holdFar(idx, cur), hold = own ? !again && !mayDraw(idx) : far || (mismatch && Evt.holdOn());
            if (again) return hold;
            if (sig != lastSig || idx != lastIdx || cur != lastCur || cnt != lastCnt || shown != lastShown || t - lastLogAt >= 5000L) {
                lastSig = sig; lastIdx = idx; lastCur = cur; lastCnt = cnt; lastShown = shown; lastLogAt = t;
                Log.i(TAG, "cp lane: idx=" + (idx < 0 ? "-" : String.valueOf(idx)) + " cur=" + (cur < 0 ? "-" : String.valueOf(cur)) + " n=" + lanes + " st=" + st + " hl=" + hl + " count=" + (cnt < 0 ? "-" : String.valueOf(cnt)) + " shown=" + (shown < 0 ? "-" : String.valueOf(shown))
                        + (far ? " held-far" : hold ? " held" : mismatch ? " would-hold" : ""));
            }
            if (idx >= 0 && cur >= 0) Evt.laneEvent(mismatch ? 1 : 2, idx, cur, false);
            Evt.laneEvent(3, sig, 0, good);
            return hold;
        } catch (Throwable t) {
            return false;
        }
    }


    private static String code(String bad) {
        if (bad.startsWith("no params")) return "noparams";
        if (bad.startsWith("param 2 is not raw")) return "notraw";
        if (bad.startsWith("lane blob short")) return "short";
        if (bad.startsWith("lane blob does not parse")) return "tlv";
        return "exc";
    }


    private static void first(Iap2NotiMsg.Iap2ObjGroup g, int top) {
        try {
            if (!Evt.firstRaw()) return;
            StringBuilder s = new StringBuilder("cp lanes: raw first n=" + top);
            int left = HEX_MAX;
            for (int i = 0; i < top; i++) {
                Iap2NotiMsg.Iap2ObjItem it = g.getObjItem(i);
                if (it == null) continue;
                byte[] b = it.getItemByteArray();
                int id = it.getItemId();
                s.append(' ').append(id).append(':').append(it.getItemParamType()).append(':').append(b == null ? -1 : b.length);
                if (b != null && id <= 2 && left > 0) {
                    int n = Math.min(b.length, left);
                    s.append(':');
                    for (int k = 0; k < n; k++) { s.append(Character.forDigit((b[k] >> 4) & 15, 16)).append(Character.forDigit(b[k] & 15, 16)); }
                    left -= n;
                }
            }
            Log.i(TAG, s.toString());
        } catch (Throwable t) {

        }
    }

    public static synchronized int status(int i) { return i >= 0 && i < MAX ? STATUS[i] : -1; }

    public static synchronized int[] angles(int i) { return i >= 0 && i < MAX ? ANGLES[i] : null; }

    public static synchronized int[] hl(int i) { return i >= 0 && i < MAX ? HL[i] : null; }


    static String lane(byte[] b, int idx) {
        if (b == null || b.length < 4) return "lane blob short";
        Object[] r = parse(b, 0);
        if (r != null) la = true;
        if (r == null && b.length >= 8 && u16(b, 0) == b.length && u16(b, 2) == 2) { r = parse(b, 4); if (r != null) lb = true; }
        if (r == null) return "lane blob does not parse (" + b.length + " bytes)";
        STATUS[idx] = (Integer) r[0];
        ANGLES[idx] = (int[]) r[1];
        HL[idx] = (int[]) r[2];
        return null;
    }


    private static Object[] parse(byte[] b, int off) {
        int status = -1, na = 0, nh = 0;
        int[] a = new int[16], h = new int[16];
        int p = off;
        while (p < b.length) {
            if (p + 4 > b.length) return null;
            int l = u16(b, p), id = u16(b, p + 2);
            if (l < 4 || p + l > b.length) return null;
            int vl = l - 4;
            if (id == 1) {
                if (vl == 1) status = b[p + 4] & 0xff;
                else if (vl == 2) status = u16(b, p + 4);
                else return null;
            } else if (id == 2) {
                if (vl != 2) return null;
                if (na < a.length) a[na++] = (short) u16(b, p + 4);
            } else if (id == 3) {
                if (vl != 2) return null;
                if (nh < h.length) h[nh++] = (short) u16(b, p + 4);
            }
            p += l;
        }
        if (p != b.length) return null;
        return new Object[] { status, na == 0 ? null : java.util.Arrays.copyOf(a, na), nh == 0 ? null : java.util.Arrays.copyOf(h, nh) };
    }

    private static int u16(byte[] b, int p) { return ((b[p] & 0xff) << 8) | (b[p + 1] & 0xff); }





    static int parseDescMetres(byte[] b) {
        if (b == null || b.length == 0) return -1;
        int len = Math.min(b.length, 128);
        while (len > 0 && b[len - 1] == 0) len--;
        if (len == 0) return -1;
        String s;
        try {
            s = new String(b, 0, len, "UTF-8");
        } catch (Throwable t) {
            return -1;
        }
        int n = s.length();
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') continue;
            if (i > 0) {
                char prev = s.charAt(i - 1);
                if (prev == '-' || prev == '.' || (prev >= 'a' && prev <= 'z') || (prev >= 'A' && prev <= 'Z')) {
                    while (i < n && s.charAt(i) >= '0' && s.charAt(i) <= '9') i++;
                    continue;
                }
            }
            int intPart = 0, digits = 0;
            int j = i;
            while (j < n && s.charAt(j) >= '0' && s.charAt(j) <= '9') {
                if (digits < 6) intPart = intPart * 10 + (s.charAt(j) - '0');
                digits++;
                j++;
            }
            int fracPart = 0, fracDiv = 1;
            boolean hasFrac = false;
            if (j + 1 < n && s.charAt(j) == '.' && s.charAt(j + 1) >= '0' && s.charAt(j + 1) <= '9') {
                hasFrac = true;
                j++;
                while (j < n && s.charAt(j) >= '0' && s.charAt(j) <= '9') {
                    if (fracDiv < 100) { fracPart = fracPart * 10 + (s.charAt(j) - '0'); fracDiv *= 10; }
                    j++;
                }
            }
            int u = j;
            while (u < n && s.charAt(u) == ' ') u++;
            int m = -1;
            if (u + 1 < n && (s.charAt(u) == 'k' || s.charAt(u) == 'K') && (s.charAt(u + 1) == 'm' || s.charAt(u + 1) == 'M') && isUnitEnd(s, u + 2)) {
                if (digits <= 2 && intPart <= 50) m = intPart * 1000 + (fracPart * 1000 + fracDiv / 2) / fracDiv;
            } else if (u + 4 <= n && s.regionMatches(u, "킬로미터", 0, 4)) {
                if (digits <= 2 && intPart <= 50) m = intPart * 1000 + (fracPart * 1000 + fracDiv / 2) / fracDiv;
            } else if (u < n && (s.charAt(u) == 'm' || s.charAt(u) == 'M') && isUnitEnd(s, u + 1)) {
                if (!hasFrac && digits <= 5) m = intPart;
            } else if (u + 2 <= n && s.regionMatches(u, "미터", 0, 2)) {
                if (!hasFrac && digits <= 5) m = intPart;
            }
            if (m >= 0 && m <= 50000) return m;
            i = j - 1;
        }
        return -1;
    }

    private static boolean isUnitEnd(String s, int idx) {
        if (idx >= s.length()) return true;
        char c = s.charAt(idx);
        return !((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9'));
    }
}

package com.jmk.hud;

import android.util.Log;

import com.tcc.iap2.Iap2NotiMsg;

/**
 * jmk-autoplay-hud 0.3.3 (AGPL-3.0, as this package; JMK's own code, after the field list of hmg-seogaemo
 * (github.com/seogaemo/hmg-seogaemo, commit fbaacf7, CpLaneDecoder.java.src and .agents/carplay-tbt-external/iap2-protocol.md, AGPL-3.0): ported, adapted).
 * CarPlay lane guidance (iAP2 message 0x5204) arrives from the patched libiap2session as raw blobs: one blob per lane (param 2, repeated), each a run of
 * sub-parameters "<length BE16, includes these 4 bytes> <id BE16> <value>": 0 LaneIndex u16, 1 LaneStatus u8 (0 not good, 1 good, 2 preferred),
 * 2 LaneAngle i16 (repeated: 0 straight, negative left, positive right), 3 LaneAngleHighlight i16 (1000 = none). Other ids are ignored.
 * decode() reads the blobs of one message; the lane frame is then built by the head unit's own code (the same path as the structured items).
 * Nothing here throws: a blob that does not parse gives one log line and no lanes (-1); the caller sends nothing.
 * Log (JMKHUD): "cp lanes: raw n=<top-level items> items=<lane blobs> lanes=<decoded> layout=<a|b|ab|-> sent" or "... bad <why>"; once per session, before anything is decoded,
 * "cp lanes: raw first n=<top-level items> <id>:<type>:<len>:<hex> ..." (the bytes of params 0, 1 and 2, 256 bytes at most; param 3, the description text, only as id:type:len).
 * layout a = the blob is the param's value (the parser skips the TLV header: iAP2SessionPacketGetParam returns TLV+4); layout b = the value with its own 4-byte header in front.
 */
public final class RawLanes {
    private static final String TAG = "JMKHUD";
    private static final int MAX = 8;
    private static final int RAW = 0x0b;
    private static final int HEX_MAX = 256;
    private static boolean la, lb;
    /** 0.3.8: the LaneGuidanceIndex of the message being decoded (-1 none) */
    private static int idx = -1;
    private static int lastSig = Integer.MIN_VALUE, lastIdx = -2, lastCur = -2, lastCnt = -2, lastShown = -2;
    private static long lastLogAt;

    // ------------------------------------------------------------------------------------------------ 0.3.22 / 0.6.9: multi-slot lane cache (8 slots) + non-destructive hold/drop
    /**
     * Future lane sets (idx above the current index) are cached in an 8-slot index-keyed buffer so multiple
     * early-arriving lane sets (e.g. idx=5 then idx=6 while cur=4) do not overwrite each other. When the current
     * index reaches a cached idx within the lead (slot l; ms), that slot is replayed through Stock.applyLanes.
     * Held (idx > cur) and past-dropped (idx < cur) messages return -1 from decode() without clearing the cluster's
     * active lane frame or CpNavBridge's cached lanes; lanes are only cleared on genuine empty 0x5204 (lanes == 0),
     * route end (state == 0), or when cur advances without a cached lane set for the new cur.
     * Log (counted by the settings service as lstale.<what>): "cp lane: hold <held|replay|expire|drop> idx=<n> cur=<n> age=<ms>", at most 300 a session.
     */
    static final int PEND_MAX = 8;
    private static final Object[] PEND_MSG = new Object[PEND_MAX];
    private static final int[] PEND_IDX = new int[PEND_MAX];
    private static final long[] PEND_AT = new long[PEND_MAX];
    private static int prevCur = -1;
    private static volatile boolean replaying;
    /** the message played again was held once more (the far rule still says hold): it is no replay */
    private static volatile boolean replayHeld;
    /** 0.6.9: true when the last decode() call held/dropped a lane message (not a genuine empty 0-lane message). */
    private static boolean lastHeld;
    /** 1.0.4: numeric distance (metres) parsed from 0x5204 param 3 (Description) if a CarPlay app ever supplies one; -1 when absent. Text is never stored or logged. */
    private static volatile int lastDescM = -1;
    private static int holdLogs;

    static {
        for (int i = 0; i < PEND_MAX; i++) PEND_IDX[i] = -1;
    }

    /** Returns true if the most recent RawLanes.decode() held/dropped the message (not a genuine empty 0x5204 clear). */
    public static synchronized boolean wasHeld() { return lastHeld; }

    /** 1.0.4: numeric distance (metres) parsed from the most recent sent 0x5204 param 3 description, or -1 when absent. */
    public static int lastDescMetres() { return lastDescM; }

    /** tests set the clock (ms; -1 = the real one) */
    static long clock = -1L;

    private static long nowMs() { return clock >= 0 ? clock : System.nanoTime() / 1000000L; }

    private static void holdLog(String what, int i, int cur, long age) {
        try {
            if (holdLogs >= 300) return;
            holdLogs++;
            Log.i(TAG, "cp lane: hold " + what + " idx=" + i + " cur=" + cur + " age=" + age);
        } catch (Throwable t) {
            // a log line is never worth a failure
        }
    }

    /** a lane message of another maneuver was held: cache future maneuver lanes (up to 8 slots), drop past ones without clearing pending slots */
    private static synchronized void pend(Object msg, int i, int cur) {
        if (replaying) return;   // the message being played again is not held again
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

    /** the current maneuver index is v (0x5201 item 16): replay matching cached lane set if still within lead; keep future slots intact */
    static void onCur(int v) {
        Object m = null;
        int pi = -1;
        long age = 0;
        boolean advanced = false;
        boolean rerouted = false;
        synchronized (RawLanes.class) {
            long now = nowMs();
            if (prevCur >= 0 && v < prevCur) {
                // Reroute / new route index restart: drop all cached future lane sets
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
                    Stock.applyLanes(m);   // 6t F2: e/u.applyLanes called directly (was Class.forName of the obfuscated class name)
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

    // ------------------------------------------------------------------------------------------------ 0.8.5: the phone says how long its lanes live (hud_cplanes)
    /**
     * One switch (server flag hud_cplanes, ON as shipped; "1" = 0.8.4). The phone's route update (0x5201) says which lane set counts now (item 16) and whether lanes are shown now (item 18).
     * Those two own the CarPlay lanes, nothing else:
     *   shown = 0                    no lanes: what is on the cluster goes once, and no lane message is drawn, whatever its index (the phone passes a junction with 16 = 0, 18 = 0 and sends lane
     *                                messages of index 0 meanwhile; 0.6.9 to 0.8.4 dropped the one that used to clear, and the passed junction's lanes stayed: 653 of 1,205 junctions longer than
     *                                10 s, 12-23)
     *   shown = 1, index v           the set v is drawn: the message of v that came just before this update, or the next one; another set on the cluster goes when v has not come yet
     *   neither item ever            (no app seen in 100 cars) lanes are drawn as they come and go with the maneuver they came under (LaneStale); before the phone's first route update they wait for it
     * A lane set's number is never compared with a maneuver's number: the two count different things (LaneStale did, and took away lanes the phone still showed, 45 times in 27 cars).
     * A message that may not be drawn yet is kept, the newest of each index, without a time limit: the phone's word for that index brings it.
     */
    static final String P_OWN_OFF = "persist.gen5w.hud.cplanes.off";
    /** tests: the property's value (null: SystemProperties) */
    static String ownPropTest;
    private static boolean ownRead, ownOn;
    private static final int NONE = Integer.MIN_VALUE;
    /** what the phone said last on this route (-1: not yet), its active route updates, the ones with a lane word */
    private static int sayCur = -1, sayShow = -1, routes, words;
    /** the lane set on the cluster, NONE: none of ours */
    private static int onScreen = NONE;
    private static Object lastMsg;
    /** the thread that takes the lanes away now: only its decode is the empty frame */
    private static volatile Thread clearing;
    /** the number of lane words when the kept message came */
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

    /** may a lane message of index i be drawn now */
    private static boolean mayDraw(int i) {
        if (!speaks()) return routes > 0;
        return sayShow != 0 && (i < 0 || sayCur < 0 || i == sayCur);
    }

    /** a message that may not be drawn now: the newest of its index is kept */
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
        if (!again) holdLog("held", i, sayCur, 0);   // the phone sends the same set every second
    }

    /** an active route update: items 16 and 18, -1 = not in it (the phone sends what changed) */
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
            Evt.laneEvent(7, speaks() ? 1 : 2, 0, false);   // at every update: a route reset of the stock side forgets it
            if (sayShow == 0) {
                gone = onScreen != NONE;
                for (int s = 0; s < PEND_MAX; s++) {   // "none" ends what was kept before it, too: the next set to be shown is sent again before its word (a new route may count to the same number)
                    if (PEND_MSG[s] == null || PEND_WORD[s] >= words) continue;
                    holdLog("expire", PEND_IDX[s], sayCur, nowMs() - PEND_AT[s]);
                    PEND_MSG[s] = null;
                }
            } else {
                back = cur >= 0 && was >= 0 && cur < was;   // the sets are counted from the start again: a new route; only what came since the phone's last word is of it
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

    /** the lanes on the cluster go, once, on the way every lane frame goes (applyLanes with no lane in it: Leafia's own books stay right) */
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

    /** tests: the lane set on the cluster, -1 none */
    static synchronized int shownSet() { return onScreen == NONE ? -1 : Math.max(0, onScreen); }

    /** the route is not active: its lanes go too */
    private static void routeOver() {
        if (own() && onScreen != NONE) takeAway("the route is not active");
    }

    /** the guidance ended or the route is not set: nothing is kept */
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

    /** tests: number of currently cached future lane slots */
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
            // report-only: EffectCheck absent in standalone tests or tbt-only build
        }
    }

    private static final int[] STATUS = new int[MAX];
    private static final int[][] ANGLES = new int[MAX][];
    private static final int[][] HL = new int[MAX][];

    private RawLanes() { }

    // 0.7.1 late: the route guidance trace is Resub's, which ships in the droppable cp-wireless module of the bridge pack (hook_modules spec): RawLanes (core) reaches it
    // by name, as Evt does, so that module still drops alone. Looked up once; no Resub in a build -> nothing. Never throws.
    private static volatile java.lang.reflect.Method rgRouteM, rgManM;
    private static volatile boolean rgLooked;
    /**
     * 0.7.1 late: the trace's kill switch (server flag hud_rgtrace, default ON: hud_rgtrace=0 sets it): "1" / "true" = no trace at all: these two calls and Resub's
     * trace entries return at once. Read through SystemProperties at most every RG_PROP_MS; no reading = on (the trace).
     */
    static final String P_RGTRACE_OFF = "persist.gen5w.hud.rgtrace.off";
    static final long RG_PROP_MS = 3000L;
    private static final Object RG_LOCK = new Object();
    private static long rgAt = Long.MIN_VALUE;
    private static boolean rgOffV;
    /** tests: the property's value (null: SystemProperties) */
    static String rgPropTest;

    /** the trace is switched off (persist.gen5w.hud.rgtrace.off is "1" / "true") */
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

    /** tests: read the switch again at the next call */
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
            // no Resub in this build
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
            // log only, never worth a failure
        }
    }

    static void rgManeuver() {
        try {
            if (rgOff()) return;
            rgLook();
            java.lang.reflect.Method m = rgManM;
            if (m != null) m.invoke(null);
        } catch (Throwable t) {
            // log only, never worth a failure
        }
    }

    /**
     * 0.3.8 hook (put in front of the DiPO route guidance update, kind 1, and maneuver update, kind 2, analyzers); 0.3.9: only the route guidance update (0x5201, kind 1) counts.
     * It carries the phone's lane state of the CURRENT route: item 16 = LaneGuidanceIndex (the maneuver the lanes belong to), item 17 = the lane guidance count, item 18 = lane guidance
     * shown (a bool). Each one is taken only when the message has it (an update carries the changed items only; Trig keeps the last value). Nothing changes when an item is not there.
     * The maneuver update (0x5202, kind 2) is NOT used any more: its item 12 is the linked lane of that one maneuver (the current one and the ones listed after it send one each), not the
     * current index, so it overwrote the current index with another maneuver's (0.3.8 data: lane-hold lines can be that overwrite). The call in the bridge stays, as a no-op.
     * Which items mean what is from the AGPL-3.0 HMG_Phone_Projection_TBT (ch0iiih) CpTurns.java: 1195 (item 17), 1233 (item 18), 1368 (item 12 parsed and never used), 1194 (item 16);
     * the rules, not their code (JMK's own code).
     */
    public static void cur(Object msg, int kind) {
        try {
            if (kind == 2) {   // 0.3.20 / 0.6.9: the maneuver message (0x5202) feeds Idx and CpDist (item 1 idx, item 3 type, item 5 segment distance)
                rgManeuver();   // 0.7.1 late: the route guidance trace (log only; Resub, by name)
                notifyEffectCpIn();   // porter redesign 4.9: report-only CarPlay 0x5202 input counter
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
            rgRoute(state, curIdx);   // 0.7.1 late: the route guidance trace (log only; Resub, by name)
            if (hasDistField) notifyDistRoute(state, totalRem, directDist, curIdx);
            if (state != Integer.MIN_VALUE && state != 1) {
                // Neon High + Carbon review fix: drop pending slots, cached lanes, Trig.curLane, Near.CP, and CpTurn.committed
                // without calling CpNavBridge.onRouteReset() so CpJunction.shown remains intact for e/u.a clearJunction(ak) 65535 clear.
                routeOver();   // 0.8.5
                holdReset();
                Evt.callNoArg("com.jmk.hud.Trig", "curReset");
                Evt.callNoArg("com.jmk.hud.Near", "cpReset");
                notifyCurLane(0, true);
                return;
            }
            if (own()) {   // 0.8.5: the phone's two items decide (said); the numbers for the log lines first
                if (laneCur >= 0) Evt.laneEvent(4, laneCur, 0, false);
                if (laneCnt >= 0) Evt.laneEvent(5, laneCnt, 0, false);
                if (laneShown >= 0) Evt.laneEvent(6, laneShown, 0, false);
                said(laneCur, laneShown);
                return;
            }
            if (laneCur >= 0) {
                Evt.laneEvent(4, laneCur, 0, false);
                onCur(laneCur);   // 0.3.22 / 0.6.9: replay matching cached lane set only on active route
            }
            if (laneCnt >= 0) Evt.laneEvent(5, laneCnt, 0, false);
            if (laneShown >= 0) Evt.laneEvent(6, laneShown, 0, false);
        } catch (Throwable t) {
            Evt.err("cur-hook", t);
        }
    }

    /** an unsigned number of an item (an int array, or 1/2/4 big-endian bytes), -1 when it is not there */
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

    /** The lanes of one 0x5204 message: their number (0 = none in it), or -1 when it must not be used. */
    public static synchronized int decode(Object msg) {
        int top = 0, items = 0, lanes = 0, descM = -1;
        String bad = null;
        la = false; lb = false;
        if (clearing == Thread.currentThread()) {   // takeAway: the frame with no lane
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
                    if (it != null && it.getItemId() == 1) {   // 0.3.8: LaneGuidanceIndex (u16), only for the log and the capture triggers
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
            boolean rp = replaying;   // the kept message played again: its first pass was counted, only the hold decision is taken again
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
                pend(msg, idx, Evt.curLane());   // 0.3.22 / 0.6.9: cache future maneuver lanes (8 slots), drop past ones
                // 0.6.9: non-destructive hold/drop — return -1 so applyLanes exits without sending an empty 0xF1 clear frame
                // and without touching CpNavBridge.lastLanes / CpJunction or LaneStale's active lane state.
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
            // a log line is never worth a failure
        }
        return lanes;
    }

    /**
     * 0.3.8: the lane message as the capture triggers and the log see it. One line "cp lane: idx= cur= n= st=.. hl=.. count= shown=" (0.3.9: count and shown are 0x5201 items 17 and 18, - when not seen) (at most one per 5 s unless the lanes, the index or the
     * maneuver's changed): no route text. The hold of the display (the index is not the current maneuver's) is OBSERVED unless slot l of the local JMK service (Vals) says hold; true = hold it.
     */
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
            if (again) return hold;   // played again: the lines and the counts of the first pass stand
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

    /** A plain code for the counting line: noparams, notraw, short, tlv, exc. */
    private static String code(String bad) {
        if (bad.startsWith("no params")) return "noparams";
        if (bad.startsWith("param 2 is not raw")) return "notraw";
        if (bad.startsWith("lane blob short")) return "short";
        if (bad.startsWith("lane blob does not parse")) return "tlv";
        return "exc";
    }

    /** Once per session: the raw bytes of the first lane message, for settling the layout from one drive (nothing is decoded here). */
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
            // a log line is never worth a failure
        }
    }

    public static synchronized int status(int i) { return i >= 0 && i < MAX ? STATUS[i] : -1; }

    public static synchronized int[] angles(int i) { return i >= 0 && i < MAX ? ANGLES[i] : null; }

    public static synchronized int[] hl(int i) { return i >= 0 && i < MAX ? HL[i] : null; }

    /** One lane's blob into slot idx; null = fine, else why not. */
    static String lane(byte[] b, int idx) {
        if (b == null || b.length < 4) return "lane blob short";
        Object[] r = parse(b, 0);
        if (r != null) la = true;
        if (r == null && b.length >= 8 && u16(b, 0) == b.length && u16(b, 2) == 2) { r = parse(b, 4); if (r != null) lb = true; }   // the param's own header in front of its value
        if (r == null) return "lane blob does not parse (" + b.length + " bytes)";
        STATUS[idx] = (Integer) r[0];
        ANGLES[idx] = (int[]) r[1];
        HL[idx] = (int[]) r[2];
        return null;
    }

    /** {status, angles, highlights} of the sub-parameters from off to the end, or null when they do not tile the blob exactly. */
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

    /**
     * 1.0.4: Extract an optional numeric distance in metres (0..50000) from 0x5204 param 3 (UTF-8 Description), e.g. "200 m", "300m", "0.5 km", "1.2km", "350미터".
     * Returns -1 when absent or unparseable. Description text is NEVER stored or logged.
     */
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

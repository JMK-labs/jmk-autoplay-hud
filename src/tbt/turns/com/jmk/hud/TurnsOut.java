package com.jmk.hud;

import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud 0.1.34 (AGPL-3.0, as this package): the hooks' side of the turn pictures (the decisions are Turns,
 * which carries the notice of what was ported from an AGPL-3.0 Korean-firmware mod code base (turn pictures, 2.4.8 generation),
 * AGPL-3.0; ported, adapted).
 * The hooks (turns.py):
 *
 *   HKMC_GPM (Android Auto)
 *     GpmNaviTBTManager.setRampDisplayType   mDisplayType = TurnsOut.aaFar(event, side, mDisplayType)
 *     LeafiaTurn.standard                    TurnsOut.aaNear(event, side, far icon, far direction, metres) in front
 *                                            of LeafiaStandard.format (a result is the near layout; null: Leafia's)
 *     GpmNaviTBTManager.updateTBTInfo        direction = TurnsOut.aaDir(result, direction); TurnsOut.aaIn(angle, far
 *                                            icon); TurnsOut.aaOut(event, side, display sent, direction sent)
 *   HKMC_DiPO bridge build (CarPlay)
 *     u.a (the route guidance update)        icon = TurnsOut.cpFar(u, component, route guidance, the table's number,
 *                                            the number after LeafiaCpStandard.projection)
 *     LeafiaCpStandard.format                native = TurnsOut.cpNear(LeafiaCpStandard.nativeTurn's result, facts)
 *     u.a, before the one updateTBTInfo send TurnsOut.cpSent(far icon, display sent, direction sent)
 *
 * Log (tag JMKHUD), one line when a turn's numbers or its pictures change (numbers only, no road or instruction text),
 * at most LOGS_MAX lines per LOG_WINDOW_MS:
 *   Turn: aa ev E side S angle A -> far F (rule) / near D @DIR (rule)
 *   Turn: cp type T side S junction J exit E state St -> far F (rule) / near D @DIR (rule)
 * "near none": the far picture is what is shown. The rules are Turns'.
 *
 * Nothing here ever throws into the stock code: a failure gives back the value as it came. The CarPlay hooks take no
 * lock of their own (cpNear runs inside LeafiaCpStandard's lock, cpFar takes that lock for the facts): no lock order.
 */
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

    // ------------------------------------------------------------------------------------------------ Android Auto
    private static int aaNearEvent = -1;
    private static boolean aaNearOurs;
    private static String aaNearGrade;   // 0.7.1 (hud_aafac): "near-grade" / "near-facility" when aaNear gave a facility near layout, else null
    private static int aaAngle, aaFarIcon;
    /** 0.7.1 (hud_aafac): the facility picture aaFar gave last (0: none) and the event it was for */
    private static volatile int aaFac, aaFacEvent = -1;

    /**
     * GpmNaviTBTManager.setRampDisplayType / setTurnDisplayType, last: the far icon it chose -> the Korean stock number; 0.7.1: with hud_aafac on (opt-in) and the
     * word switch on, the facility picture of Word.aaFacilityIcon replaces it (rule "facility", as TurnsOut.cpFar on CarPlay). Switch off: Turns.aaFar's number, as before.
     */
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

    /**
     * 0.7.1 (hud_aafac): the near layout of the facility picture aaFar gave this event (far is still it) inside the window: the stock pair of Turns.nearGrade
     * (rule near-grade; with hud_grade=0 the 0.7.0 layout {nearFacility, 0}, rule near-facility), as {display, direction, bar, side-street 0, direction in tenths};
     * null for 178 / 183 (the maneuver's own near layout), outside the window, or no facility picture.
     */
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

    /**
     * LeafiaTurn.standard, in front of LeafiaStandard.format (same arguments): the near layout of an on-ramp, a
     * fork or (0.6.3) a roundabout inside the window Near just set, or null (LeafiaStandard.format decides as before)
     */
    public static synchronized int[] aaNear(int event, int side, int far, int farDir, int meters) {
        try {
            int d = Near.window();
            aaNearGrade = null;
            int[] r = aaFacNear(event, side, far, meters, d);   // 0.7.1: only with a facility picture from aaFar (hud_aafac on): null otherwise
            if (r == null) r = Turns.aaNear(event, side, meters, d);
            if (r == null) r = Turns.aaRound(event, farDir, meters, d);   // 0.6.3: the roundabout is always the counter-clockwise picture
            aaNearEvent = event;
            aaNearOurs = r != null;
            aaJEvent = event;   // 0.7.1 (hud_aape14): this update's facts for aaJunction after the frame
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

    /** GpmNaviTBTManager.updateTBTInfo: the direction of the turn frame (22.5 / 337.5 for our fork layout) */
    public static float aaDir(int[] result, float dir) {
        try {
            return Turns.aaDir(result, dir);
        } catch (Throwable t) {
            return dir;
        }
    }

    /** GpmNaviTBTManager.updateTBTInfo: the phone's turn angle and the far icon of the turn being sent */
    public static synchronized void aaIn(int angle, int far) {
        aaAngle = angle;
        aaFarIcon = far;
    }

    /** GpmNaviTBTManager.updateTBTInfo: the phone's event and side, the display type and direction being sent */
    public static synchronized void aaOut(int event, int side, int display, float dir) {
        Out.cl("aa", -1, aaFarIcon, display, dir);   // 0.3.21: the record of this update (the cluster turn frame goes out next)
        try {
            int fac = aaFac;
            String farRule = fac != 0 && aaFarIcon == fac ? "facility" : Turns.aaFarRule(event, aaFarIcon);   // 0.7.1: the facility picture (hud_aafac)
            String g = aaNearGrade;
            line(Turns.aaLine(event, side, aaAngle, aaFarIcon, farRule, display, dir,
                    g != null && aaNearOurs ? g : Turns.aaNearRule(aaNearEvent, aaNearOurs)));
        } catch (Throwable t) {
            // the turn frame goes on
        }
    }

    // ------------------------------------------------------------------------------------------------ 0.7.1 kill switches
    /** 0.7.1: "1" = the facility near layout of 0.7.0 ({type, 0}, rule near-facility); the server flag hud_grade=0 sets it (lp-settings.sh) */
    static final String P_GRADE_OFF = "persist.gen5w.hud.grade.off";
    /** 0.7.1: "1" = no roundabout picture for type 0 / 3 at a roundabout junction (0.7.0's far); hud_cpring=0 sets it; CpTurn reads it for the near layout */
    static final String P_RING_OFF = "persist.gen5w.hud.cpring.off";
    /**
     * 0.7.1 late: "1" = a CarPlay route update in state 3 (loading) or 5 (rerouting) clears the turn picture at once, the same way every time (server flag hud_reclr,
     * opt-in; off = 0.7.1). The far icon becomes 8, the number the stock DiPO itself sends when a maneuver has no picture and the one Release clears the cluster with
     * (proved on the car); sendHud's Out.hudPic blanks the HUD list for it (an id under 64). No near layout (LeafiaCpStandard.format returns null -> the display type is 8).
     */
    static final String P_RECLR_ON = "persist.gen5w.hud.reclr.on";
    /** iAP2 RouteGuidanceState: 3 loading (calculating), 5 rerouting */
    static final int ST_LOADING = 3, ST_REROUTING = 5;
    /** the far icon of a cleared update: the stock "no picture" */
    static final int RECLR_FAR = 8;
    /**
     * "1" = an update whose turn picture came from the kp-fallback rule and has no near layout gives HudList and the frame record the distance the phone sent in it (item 10)
     * (server flag hud_kpdist, opt-in; off = 0.7.1). Without a near layout LeafiaCpStandard.format returns before Near.cp, so HudList kept the distance of an earlier update and
     * the HUD list frame was not sent again for the new distance (sendHud's "same as last" test held it).
     */
    static final String P_KPDIST_ON = "persist.gen5w.hud.kpdist.on";
    /** 0.8.4: signed server param hud_turn_cfg (26 B <= 31 B; first 3 ints feed Turns.applyTurnCfg) */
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

    /** the switch's property is "1" / "true"; read at most every PROP_MS per name (an update comes a few times a second); no reading = on (the new rule) */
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

    /** tests: forget the cached switch values */
    static void propsForget() {
        synchronized (PROPS) { PROPS.clear(); }
        synchronized (MODES) { MODES.clear(); }
    }

    /** 0.7.1 (#8): the candidate roundabout near encoding, "1" (a) / "2" (b) / "3" (c) (Turns.ring8); lp-settings.sh sets it from hud_ring8 / hud_ring8b / hud_ring8c; 26 B */
    static final String P_RING8 = "persist.gen5w.hud.ring8.on";
    private static final java.util.HashMap<String, long[]> MODES = new java.util.HashMap<String, long[]>();

    /** a one-digit mode property (0..9; anything else 0), read at most every PROP_MS as off() */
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

    // ------------------------------------------------------------------------------------------------ Android Auto reroute (hud_reclr)
    /** Android Auto's navigation status: 0 unavailable, 1 active, 2 inactive, 3 rerouting */
    static final int AA_REROUTING = 3;
    /** the status the last onStatus brought (-1: none yet); a clear happens once per entry into 3 */
    private static volatile int aaLastSt = -1;

    /**
     * 0.7.1 late (hud_reclr, the same switch as CarPlay's state 3 / 5): GpmNaviTBTManager.onStatus(I), at its entry (h41_wire wire_gpm, after AaEnd.status), on the caller's
     * thread. Status 3 (rerouting) after another status, while the manager has a guidance (mNavLive != 0, read before onStatus sets it) and the switch is on -> the turn picture is
     * cleared once, the way CarPlay's reroute clears it: the cluster gets display type 8 (the stock "no picture", Release's call proved on the car), the HUD list is blanked by
     * the manager's own sendHudBlank() (its MainOwner guard, {0xF2, 0} twice, the HUD distance and lanes off, mHudType -1 so the next update is sent again), and the MAP tile's
     * guidance ends (Guide.end). The phone's next update draws again. Nothing when another owner holds the cluster (MainOwner.canClear). With the switch off nothing is read or
     * written on the manager. Never throws into the stock code.        [log "Turn: aa status 3 -> clear (reroute) <done|idle|owner|fail>"]
     */
    public static void aaStatus(Object mgr, int st) {
        try {
            int last = aaLastSt;
            aaLastSt = st;
            if (st != AA_REROUTING || last == AA_REROUTING || mgr == null) return;
            if (!off(P_RECLR_ON)) return;
            if (PhoneGate.offNoClear()) {   // 0.7.1: the phone side is off (PhoneGate): the stock navigation's picture is not cleared
                line("aa status 3 -> clear (reroute) gated");
                return;
            }
            line("aa status 3 -> clear (reroute) " + aaClear(mgr));
        } catch (Throwable t) {
            // nothing: the stock onStatus goes on as before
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

    /** an int (or boolean) field of the manager; 0 when it cannot be read */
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

    /** tests: forget the last Android Auto status */
    static void aaStatusForget() {
        aaLastSt = -1;
    }

    // ------------------------------------------------------------------------------------------------ Android Auto PE14 junction pictures (hud_aape14)
    /**
     * 0.7.1: "1" = the CarPlay PE14 highway junction picture rule (CpJunction) on Android Auto too, fed from the lane frames GPM sends (sendLanes); lp-settings.sh sets it
     * from the server flag hud_aape14 (opt-in, default OFF; off = today's output). FIELD FACT: no Android Auto drive has carried lane data yet (6 cars, 20,477 "src=aa rich"
     * lines, all lanes=0), so with the switch on nothing changes on the cars seen so far: this is the path for the day AA sends lanes. 27 B
     */
    static final String P_AAPE14 = "persist.gen5w.hud.aape14.on";
    /** the lanes of the last lane frame GPM sent to the cluster (null: none, a 0-lane frame, or the switch off) */
    private static volatile CpJunction.Lane[] aaJLanes;
    /** aaNear's facts of the update being sent (LeafiaTurn.standard, before updateTBTInfo; aaJFresh: aaNear ran for this update) */
    private static int aaJEvent = -1, aaJSide, aaJMeters = -1;
    private static boolean aaJFresh;
    private static volatile String aaJLast;
    private static volatile Method cluData14;
    private static volatile Class<?> cluData14Class;

    /** hud_aape14 on (persist.gen5w.hud.aape14.on "1" / "true", read at most every PROP_MS) */
    static boolean aaPe14On() {
        return off(P_AAPE14);
    }

    /**
     * GpmNaviTBTManager.sendLanes, just before updateLaneInfo (the frame that goes to the cluster, after LeafiaLane.aa / aaGate): its lanes (CpJunction.lanesFromFrame)
     * are kept for aaJunction. Switch off: nothing kept (and an old set forgotten). Never throws.
     */
    public static void aaLanes(byte[] frame) {
        try {
            aaJLanes = aaPe14On() ? CpJunction.lanesFromFrame(frame) : null;
        } catch (Throwable t) {
            aaJLanes = null;
        }
    }

    /**
     * GpmNaviTBTManager.updateTBTInfo, after the frame went out (and MainOwner.commitSent): the CarPlay PE14 rule (CpJunction.evaluate) for this update. Maneuver type =
     * Word.aaType(event, side) (FORK left / right 13 / 14, OFF_RAMP 22 / 23 or 8, STRAIGHT with a side 13 / 14; CpJunction takes only 8 13 14 22 23), the metres and the
     * window of aaNear / Near (no aaNear for this update: -1, outside the window), no next maneuver (-1: template 1, never 2), no lane link (0), the lanes of aaLanes.
     * show -> cluster.updateCluDataNew_14(A, B, 65535, 0, 0) (as CpNavBridge.sendClu14; markSent false -> the clear), clear -> (65535, 65535, 65535, 0, 0).
     * Switch off: nothing, unless our picture is still shown (the switch went off under it): then the one clear. One "Turn: aa pe14 show A/B | clear .." line per send; keep / none: no send, no line.
     */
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
                return;   // keep / none: nothing sent, no line (a drive without lanes stays silent: the shared Turn line cap is not spent)
            }
            aaJLine("aa pe14 " + what + " ev " + ev + " side " + sd + " type " + type + " " + meters + " m lanes " + (lanes == null ? 0 : lanes.length));
        } catch (Throwable t) {
            // the stock frame already went out
        }
    }

    /**
     * GpmNaviTBTManager.clearHudExtras, after its lane clear (the GPM's one HUD clear: sendHudBlank, the guidance's end): our PE14 picture, if one is shown, is cleared
     * (as CpNavBridge.clearJunction on CarPlay) and the kept lanes forgotten. Nothing shown (always with the switch off): nothing sent.
     */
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
            // nothing
        }
    }

    /** NavigationCluster.updateCluDataNew_14(a, b, 65535, 0, 0) by reflection (as CpNavBridge.sendClu14); a missing method or a failure: nothing */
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
            // nothing
        }
    }

    /** one "Turn: aa pe14 .." line per send (show / clear), not twice the same (the shared Turn line cap) */
    private static void aaJLine(String s) {
        if (s.equals(aaJLast)) return;
        aaJLast = s;
        line(s);
    }

    /** tests: forget the Android Auto PE14 state */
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

    // ------------------------------------------------------------------------------------------------ CarPlay
    private static volatile Class<?> leafia;
    private static volatile Method factsM;
    private static volatile boolean factsFailed;
    private static volatile int[] cpFacts;
    private static volatile String cpFarRule = "none", cpNearRule = "none";
    /** 0.3.20: the facility picture the far icon of this update is (0: none), and the route guidance object of the update (for the cp-pick line) */
    private static volatile int cpFacIcon;
    private static volatile Object cpRoute;

    /** LeafiaCpStandard.facts (private) of this update, under that class's own lock; null: none */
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

    /**
     * u.a, after LeafiaCpStandard.projection: table = the number before it (the build's table), icon = the number
     * after it. No facts or no route guidance (state 0): the number as it came.
     */
    public static int cpFar(Object u, Object id, Object c, int table, int icon) {
        if (PhoneGate.off()) return 0;   // 0.7.1 the HUD switch (6w): 0 = u.a sends no turn frame and nothing after it; the first off clears once
        if (Near.cpWaitTake()) return 0;   // 0.8.5 (hud_cpwait): the next maneuver has no distance of its own yet: the frame on the cluster and the HUD stays until it has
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
            if ((f[5] == ST_LOADING || f[5] == ST_REROUTING) && off(P_RECLR_ON)) {   // 0.7.1 late (hud_reclr): a route being calculated has no turn yet
                cpFarRule = "reroute";
                return RECLR_FAR;
            }
            String[] why = new String[1];
            int far = Turns.cpFar(f[0], f[1], f[2], f[3], f[4] != 0, f[5], table, icon, !off(P_RING_OFF), why);
            cpFarRule = why[0];
            int fac = Word.facilityIcon();   // 0.3.11: the cluster's own overpass / underpass picture, from the phone's text (under the word switch)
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

    /** 0.7.1 (#8): the facts of the near layout being made (cpNear), for cpNearOut of the same format call (under LeafiaCpStandard's lock) */
    private static volatile int[] nearFacts;
    private static int ring8Frames;
    private static long ring8Window;
    private static int ring8Logs;
    static final int RING8_LOGS_MAX = 600;

    /**
     * 0.7.1 (#8, opt-in): LeafiaCpStandard.format, its last step: the finished near frame {display, direction, bar, side-street} as u.a sends it to updateTBTInfo.
     * persist.gen5w.hud.ring8.on 1 / 2 / 3 and a 32 / 33 frame -> Turns.ring8's candidate, one "Turn: ring8 enc=<a|b|c|none>" line per such frame (numbers only;
     * none: the phone gave no exit angle, the frame went out as before);
     * else (the default, any other value, another display) the same array back, untouched.
     * Then (0.7.1, opt-in hud_side) a frame ring8 did not change goes through sideOut (switch off: the same array).
     * Last (1.0.0, hud_ringdir) the direction of a 32 / 33 frame goes to the step of its road (ringDir).
     */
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
        if (out != near) return ringDir(out);   // ring8 changed the frame: it is ring8's (hud_side does not touch it)
        return ringDir(sideOut(near));
    }

    /** 1.0.0: server flag hud_ringdir, ON as shipped; "1" = the phone's angle as it is (0.8.5). 29 B */
    static final String P_RINGDIR_OFF = "persist.gen5w.hud.ringdir.off";

    /** 1.0.0 (hud_ringdir): a 32 / 33 frame's arrow at the step of its road (Turns.ringDir); the turn line then ends "(<rule>+step)". Off, another display or already a step: the same array */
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

    // ------------------------------------------------------------------------------------------------ 0.7.1 side-street bits (opt-in hud_side)
    /**
     * 0.7.1: "1" = the CarPlay near frame's side-street field carries the bits of the junction's other roads (Turns.sideBits from the maneuver's JunctionElementAngle items);
     * lp-settings.sh sets it from the server flag hud_side (opt-in, default OFF; off = the frame as before). 25 B
     */
    static final String P_SIDE = "persist.gen5w.hud.side.on";
    /** the JunctionElementAngle items of the maneuver of the format call being made (CpNavBridge.cpNear, under LeafiaCpStandard's lock); null: none or the switch off */
    private static volatile int[] cpAngles;
    private static int sideFrames;
    private static long sideWindow;
    private static int sideLogs;
    static final int SIDE_LOGS_MAX = 600;

    /** hud_side on (persist.gen5w.hud.side.on "1" / "true", read at most every PROP_MS) */
    public static boolean sideOn() {
        return off(P_SIDE);
    }

    /**
     * CpNavBridge.cpNear (LeafiaCpStandard.format, before TurnsOut.cpNear): the junction element angles of this update's maneuver (e/v.jmkAngles), or null (none, or
     * hud_side off: then the maneuver is not read). Set on every format call, so cpNearOut of the same call never reads another update's angles.
     */
    public static void cpAngles(int[] angles) {
        cpAngles = angles;
    }

    /**
     * hud_side, the last step of cpNearOut (after ring8; a frame ring8 changed never comes here): switch off -> the same array, no line. On: a side-street field the frame
     * already carries (not 0) is kept; else the bits of Turns.sideBits(angles, exit) go into a new array (no angles, or no bits left: the same array).
     * One "Turn: side bits=0x.. from angles .." line per frame while on, at most SIDE_LOGS_MAX per log window.
     */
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
            // a log line is never worth a frame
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
            // a log line is never worth a frame
        }
    }

    /** LeafiaCpStandard.format, after nativeTurn: its result (null: none) and the facts it was made from */
    public static int[] cpNear(int[] nativeTurn, int[] facts) {
        nearFacts = facts;
        try {
            if (facts == null || facts.length < 6) return nativeTurn;
            if ("reroute".equals(cpFarRule)) {   // 0.7.1 late (hud_reclr): no near layout; Near.cp is not reached, so the MAP tile's guidance ends here as it does there
                cpNearRule = "reroute";
                Guide.end();
                return null;
            }
            if ("facility".equals(cpFarRule)) {
                if (!off(P_GRADE_OFF)) {   // 0.7.1 (#47): the stock pair {side of the facility, the way the car goes}
                    int[] g = Turns.nearGrade(cpFacIcon);
                    if (g != null) {
                        cpNearRule = "near-grade";
                        return g;
                    }
                }
                int nf = Turns.nearFacility(cpFacIcon);   // 0.3.20 to 0.7.0 (and the kill switch): the stock overpass / underpass near display at 0 degrees
                if (nf != 0) {
                    cpNearRule = "near-facility";
                    return new int[] { nf, 0 };
                }
            }
            String[] why = new String[1];
            int[] r = Turns.cpNear(nativeTurn, facts[0], facts[1], facts[2], facts[3], facts[4] != 0, facts[5], why);
            cpNearRule = why[0];
            if (r == null && "kp-fallback".equals(cpFarRule) && facts[5] == 1 && facts.length > 6 && facts[6] >= 0 && off(P_KPDIST_ON)) {
                HudList.dist(facts[6]);   // hud_kpdist: Near.cp is not reached (format returns null): the phone's distance of this update, as Near.cp would note it
                Out.metres(facts[6]);
            }
            return r;
        } catch (Throwable t) {
            return nativeTurn;
        }
    }

    /** u.a, before the one updateTBTInfo send: the far icon, the display type and the direction being sent */
    public static void cpSent(int far, int display, float dir) {
        try {
            int idx = -1;
            try { Object c = cpRoute; if (c != null) idx = Near.index(c); } catch (Throwable x) { idx = -1; }
            Out.cl("cp", idx, far, display, dir);   // 0.3.21: the record of this update (the cluster turn frame goes out next)
        } catch (Throwable t) {
            // the turn frame goes on
        }
        try {
            int[] f = cpFacts;
            if (f != null && f.length >= 6 && f[5] != 0) count(f[0], f[4], f[3]);
            pick(f, far);
            Words.sent(far, cpFarRule, display, dir, cpNearRule);   // 0.3.20: the wording test aid (no word file: nothing)
            line(Turns.cpLine(cpFacts, far, cpFarRule, display, dir, cpNearRule));
        } catch (Throwable t) {
            // the turn frame goes on
        }
    }

    private static int pickIdx = -2, pickType = -2, pickFar = -2, pickWas = -1;

    /**
     * 0.3.20: one "EVT cp-pick idx= was= n= type= far= hud=" line when the current maneuver index, its type or the far icon changes (numbers only): idx is the first entry of the route
     * guidance's current maneuver list (bd), was the index before it, n the length of that list; hud: under64 (sendHud sends no id under 64), sent (this update's distance is new: the
     * HUD list frame goes out again) or same (the stock compares the frame with the last one).
     */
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
            // never worth a turn frame
        }
    }

    /** the route ended or was reset: the next maneuver is a new one for the cp-pick line */
    static synchronized void pickForget() {
        pickIdx = -2;
        pickType = -2;
        pickFar = -2;
        pickWas = -1;
    }

    private static volatile Method turnM;
    private static volatile boolean turnFailed;

    /** the count line of CarPlay's maneuver (Evt.turn, found by name: the HKMC_GPM build has no Evt, and nothing here may depend on it) */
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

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
    private static int aaAngle, aaFarIcon;

    /** GpmNaviTBTManager.setRampDisplayType, last: the far icon it chose -> the Korean stock number */
    public static int aaFar(int event, int side, int icon) {
        try {
            return Turns.aaFar(event, side, icon);
        } catch (Throwable t) {
            return icon;
        }
    }

    /**
     * LeafiaTurn.standard, in front of LeafiaStandard.format (same arguments): the near layout of an on-ramp, a
     * fork or (0.6.3) a roundabout inside the window Near just set, or null (LeafiaStandard.format decides as before)
     */
    public static synchronized int[] aaNear(int event, int side, int far, int farDir, int meters) {
        try {
            int d = Near.window();
            int[] r = Turns.aaNear(event, side, meters, d);
            if (r == null) r = Turns.aaRound(event, farDir, meters, d);   // 0.6.3: the roundabout is always the counter-clockwise picture
            aaNearEvent = event;
            aaNearOurs = r != null;
            return r;
        } catch (Throwable t) {
            aaNearOurs = false;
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
            line(Turns.aaLine(event, side, aaAngle, aaFarIcon, Turns.aaFarRule(event, aaFarIcon), display, dir,
                    Turns.aaNearRule(aaNearEvent, aaNearOurs)));
        } catch (Throwable t) {
            // the turn frame goes on
        }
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
            String[] why = new String[1];
            int far = Turns.cpFar(f[0], f[1], f[2], f[3], f[4] != 0, f[5], table, icon, why);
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

    /** LeafiaCpStandard.format, after nativeTurn: its result (null: none) and the facts it was made from */
    public static int[] cpNear(int[] nativeTurn, int[] facts) {
        try {
            if (facts == null || facts.length < 6) return nativeTurn;
            int nf = "facility".equals(cpFarRule) ? Turns.nearFacility(cpFacIcon) : 0;   // 0.3.20: the stock overpass / underpass near display, not Leafia's 13 at 45
            if (nf != 0) {
                cpNearRule = "near-facility";
                return new int[] { nf, 0 };
            }
            String[] why = new String[1];
            int[] r = Turns.cpNear(nativeTurn, facts[0], facts[1], facts[2], facts[3], facts[4] != 0, facts[5], why);
            cpNearRule = why[0];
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

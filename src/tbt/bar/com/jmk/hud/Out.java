package com.jmk.hud;

import android.util.Log;

import com.hkmc.cluster.NavigationCluster;

/**
 * jmk-autoplay-hud 0.3.21 (AGPL-3.0, as this package; JMK's own code). The cluster and the HUD show the same thing at every moment: one decision per update, and the outputs
 * of that update (the cluster's road name and turn frame, the HUD list frame, the HUD distance) are made from it in the stock order, nowhere else. In the HKMC_GPM build (Android Auto)
 * and the DiPO bridge build (CarPlay); the turn-by-turn-only DiPO builds and the V040 DiPO builds do not carry it.
 *
 * What it decides
 *   1. Android Auto distance rule C ({@link #aaDecide}, called by Near.aa before any state of the update is touched; the hook after LeafiaTurn.standard asks {@link #aaGo} and drops the
 *      whole update when the answer is no: neither the cluster nor the HUD ever sees a rejected update). A series is one maneuver (event and side) whose distance falls with the speed:
 *      a new distance more than 150 m + half the distance travelled away from (last accepted - speed x elapsed) is suspect; it is accepted only when a later update confirms the same
 *      series. Two series that both keep coming (the phone alternating two maneuvers): the nearer is shown. No speed reading: the rule is off (every update goes out).
 *   2. A picture under 64 for the HUD ({@link #hudPic}): the HUD list frame takes ids of 64 and more only. 3 (the Android Auto arrival flag) has the HUD twin 112; any other id under 64 blanks
 *      the HUD list (once), so the HUD never keeps the turn before.
 *   3. The road text of the HUD list frame ({@link #hudText}) is the cluster's own text of the same road name (the turn word in front when the word switch is on; one rule for both: the
 *      word and the name together fit 39 characters, the length the HUD frame takes, else the name alone).
 *   4. Android Auto's road name goes to the cluster only with an accepted update ({@link #aaName} keeps it, {@link #aaNameSend} sends it in the update).
 *
 * The frame record and the four checks: one record per update (the cluster turn frame opens it, {@link #cl}; the HUD list frame and the HUD distance close it, {@link #close}); a check
 * that fails is counted, never "fixed" by a one-sided send:
 *   dir     the direction class (left / right) of the far id and of the near layout differ
 *   hudpic  the cluster got a picture and the HUD list got nothing (no frame, no "same", no blank)
 *   text    the text on the HUD differs from the cluster's text of the update
 *   end     an end cleared one unit and not the other ({@link #end})
 * Lines (tag JMKHUD, numbers only, never a text):
 *   EVT out proj= idx= far= near=<type@dir|none> m= txt=<len>/<16-bit sum> hudtxt=<len>/<sum> cl=sent hud=<sent|same|twin|blank|none> mis=<dir,hudpic,text|-> seq pid
 *       when anything but the metres changed, or a check failed (at most 200 lines in 5 minutes)
 *   EVT out-c res=<reject|late> m= exp= dev= tol= kmh= n= seq pid      rule C (at most 60 lines in 5 minutes; every one is counted)
 *   EVT out-c res=pass m= exp= last= kmh= n= seq pid      next batch: the shown series was passed, the new series' first update went out at once (exp: its projection)
 *   EVT out-c res=back m= exp= dev= tol= kmh= n=0 seq pid  next batch: the older series came back after a provisional one (not counted late)
 *   EVT out-end proj= why= cl=<cleared|kept|none> hud=<blank|none> seq pid
 *   EVT out-sum proj= frames= dir= hudpic= text= end= rej= late= pass= seq pid   at each end and every 500 frames: the settings service adds these up per day ("hud out checks")
 * persist.gen5w.hud.textdump=1 (the tester's own car): one line to the log tag JMKTXT (never uploaded) with the exact text sent to each unit, when it changes.
 *
 * No timer, no thread: everything happens in the update that calls it. Every entry is inside try / catch Throwable: a failure gives the stock behaviour back.
 */
public final class Out {
    private static final String TAG = "JMKHUD";
    /** the longest text the HUD list frame takes (78 bytes of UTF-16) and the longest joined text for both units */
    static final int HUD_CHARS = 39;
    /** rule C: the fixed part of the tolerance (m) and the share of the distance travelled */
    static final int TOL_M = 150;
    static final int TOL_PCT = 50;
    /** rule C: the accepted series counts as still coming when it had an update within this many updates */
    static final int ALIVE_N = 3;
    /** next batch (rule C, the passed series): the shown series counts as passed when its last metres are at most this, or its projection from the time those metres first came
     *  is 0 m or less; then a new series' first update goes out at once (the same 50 m as Trig's jump rule: a rise from a few metres is the next maneuver). Switch: P_PASS_OFF */
    static final int PASS_NEAR = 50;
    /** the longest gap between two updates counted at the speed of now (a phone silent through a stop must not count the stop at the speed after it) */
    static final long PASS_GAP_MS = 5000L;
    static final String P_PASS_OFF = "persist.gen5w.hud.rulec.off";
    /** 0.8.4: signed server param hud_rulec_cfg = "tolM;tolPct;aliveN;passNear;passGapMs" (27 B <= 31 B; empty = compiled defaults) */
    static final String P_RULEC_CFG = "persist.gen5w.hud.rulec.cfg";
    /** 0.8.4: signed server param hud_turn_cfg = "degStr;degSlight;degTurn;juncMinM;f2KaMs;nostepNear" (26 B <= 31 B; 6th field = Release nostepNear) */
    static final String P_TURN_CFG = "persist.gen5w.hud.turn.cfg";
    static final long FCLR_WINDOW_MS = 5000L;
    static final int SUM_EVERY = 500;
    static final int LOGS_MAX = 200, REJ_LOGS_MAX = 60;
    static final long LOG_WINDOW_MS = 300000L;
    /** the HUD twins of cluster-only ids: 3 (arrival flag) -> 112 (destination) */
    static final int[][] TWINS = { { 3, 112 } };

    /** tests: lines go here instead of the log (null: the log) */
    static StringBuilder sink;

    private Out() { }

    // ------------------------------------------------------------------------------------------------ rule C (Android Auto)
    static final class Track {
        int key = Integer.MIN_VALUE, m = -1, hits;
        /** updates counted while this track was NOT acc (reset on accept/takeover so returning after a brief blip does not inflate nLate with lifetime hits) */
        int waitHits;
        long t;
        /** when its metres last changed (a phone that repeats the same metres does not move this) */
        long mt;
        /** metres travelled since mt, summed update by update at each update's speed (a stop adds nothing; review before the lock) */
        double trav;
        /** shown by the passed-series rule on its first update and not yet confirmed (hits 1): provisional, it does not hold back the next series either */
        boolean pass;
        int firstSeq, lastSeq, prevSeq;

        boolean prov() { return pass && hits == 1; }

        boolean valid() { return m >= 0; }
    }

    /** the series followed: the one shown (acc) and up to two others (a mixed update parks in a slot of its own and does not push out a real series) */
    private static final Track[] TR = { new Track(), new Track(), new Track() };
    private static int acc = -1, seqC;
    /** the verdict of the update being handled: 1 accept, 0 reject, -1 none asked */
    private static int verdict = -1;
    /** the maneuver (event and side) of the update being handled */
    private static int curKey = Integer.MIN_VALUE;
    /**
     * 0.8.5, one switch for the Android Auto turn and its metres (server flag hud_aapair, ON as shipped; "1" = 0.8.4): a turn waits for its own distance ({@link TurnWait}), a road name
     * change (2) or straight on (14) does not pass Leafia's choice between two alternating maneuvers ({@link #aaIsCurrentMain}), a dropped update is not published ({@link #aaKeep}).
     */
    static final String P_PAIR_OFF = "persist.gen5w.hud.aapair.off";
    private static volatile boolean pairRead, pairOff;
    /** whose metres Leafia holds, whether the update waits, goes out with them or without */
    private static final TurnWait WAIT = new TurnWait();
    /** {@link #aaName} ran for the update being handled: it came from a turn message (a distance brings no road name) */
    private static boolean turnMsg;
    /** {@link #aaOwn} was asked in this update (the stock leaves Leafia's step out when its distance is below 0) */
    private static boolean asked;
    /** the update being handled is the limit's ({@link AaLimit}), on the manager's handler */
    private static boolean limitNow, limitVoid;
    /** the update being handled goes out without a distance ({@link #aaKeep}, {@link #aaDist}) */
    private static boolean noDist;
    private static AaLimit limit;
    private static int waitCounted;
    /** the departure (NextTurnEnum 1): the stock's manager sets its distance to -1 with it */
    private static final int EV_DEPART = 1;
    static int nWait;

    static boolean pairOff() {
        if (!pairRead) {
            pairOff = "1".equals(prop(P_PAIR_OFF));
            pairRead = true;
        }
        return pairOff;
    }

    /**
     * Near.aa, before anything else: are the metres this turn's own? The phone tells a maneuver in two messages, the turn and then its distance (70 cars, 95,983 turns: each one had its own
     * distance next, median 5 ms). Between the two the manager still holds the distance of the maneuver before; the frame made there was the new arrow with those metres, and it stayed when
     * rule C then dropped the new distance (516 times in 111 of 177 cars, 12-23). {@link TurnWait} knows; false: Near gives Leafia no metres, and {@link #aaKeep} says what becomes of the update.
     */
    static synchronized boolean aaOwn(int event, int side, int meters) {
        if (pairOff()) return true;
        asked = true;
        return ask(event * 16 + side, meters);
    }

    private static boolean ask(int key, int meters) {
        curKey = key;
        if (limitNow && WAIT.waiting() == 0) limitVoid = true;   // the wait ended (a reset on another thread) while its limit was on the way here: nothing goes out for it
        return WAIT.update(key, turnMsg ? (aaPendingId == null ? "" : aaPendingId) : null, meters, limitNow);
    }

    /** the limit follows the owner: one for the wait there is, none without one; false: the wait there is can have none */
    private static boolean limitFor(Object mgr) {
        int w = WAIT.waiting();
        if (limit != null && limit.wait == w) return true;
        if (limit != null) limit.off();
        limit = w != 0 ? AaLimit.begin(mgr, w) : null;
        return w == 0 || limit != null;
    }

    /** the manager of the update being handled (kept weakly), for the road name at the arrival */
    private static java.lang.ref.WeakReference<Object> mgrRef;

    /**
     * GpmNaviTBTManager.updateTBTInfo, after LeafiaTurn.standard (rule C has decided), on the manager's handler: false = neither Leafia's hint nor SlanesNext's records are written from this
     * update: rule C dropped it, the turn waits, or the phone's guidance is not the one shown (the HUD switch, the stock navigation first).
     */
    public static boolean aaKeep(Object mgr) {
        boolean off = false;
        try {
            off = !pairOff() && PhoneGate.offNoClear();   // before the lock, as aaGo
        } catch (Throwable x) {
            // as if on
        }
        try {
            boolean alone = false;
            int key;
            synchronized (Out.class) {
                if (mgr != null && (mgrRef == null || mgrRef.get() != mgr)) mgrRef = new java.lang.ref.WeakReference<Object>(mgr);
                noDist = false;
                boolean was = asked;
                if (pairOff()) {
                    turnMsg = asked = false;
                    return true;
                }
                if (!was && mgr != null) {   // Leafia's step, and with it aaOwn, was left out: the stock's own distance is below 0, or Leafia has forgotten its turn (a release) and the phone goes on
                    key = intField(mgr, "mEvent") * 16 + intField(mgr, "mTurnSide");
                    java.lang.reflect.Field f = mgr.getClass().getDeclaredField("mChangedDistance");
                    f.setAccessible(true);
                    if (key >> 4 != EV_DEPART) ask(key, Math.round(Math.max(-1f, f.getFloat(mgr))));
                    else {
                        curKey = key;
                        if (limitNow) limitVoid = true;   // (no turn waits for the departure)
                        WAIT.without();   // no metres by nature
                    }
                }
                turnMsg = asked = false;
                if (limitVoid) {
                    limitVoid = false;
                    WAIT.end();
                    limitFor(mgr);
                    verdict = 0;
                    return false;
                }
                if (curKey >> 4 != EV_DEPART) {
                    int st = WAIT.settle(verdict != 0);
                    if (st == TurnWait.WAIT && (limitNow || !limitFor(mgr))) {   // (the limit's update is the second in a row that rule C asks for: it lets it out)
                        st = WAIT.cannot();
                        if (st == TurnWait.GO) force(curKey);
                    }
                    if (st == TurnWait.WAIT) {
                        if (WAIT.waiting() != waitCounted) nWait++;
                        waitCounted = WAIT.waiting();
                        verdict = 0;
                    } else if (st == TurnWait.ALONE) {
                        noDist = alone = true;
                        verdict = -1;
                        clear();   // rule C has no series of a turn without metres: its first distance is shown at once
                        acc = -1;
                    }
                }
                limitFor(mgr);
                key = curKey;
            }
            if (alone) {
                Near.aaAlone(key >> 4, key & 15);
                java.lang.reflect.Field f = mgr.getClass().getDeclaredField("mChangedDistance");   // the later frames of this update (Leafia's hint, the HUD's distance) read the field
                f.setAccessible(true);
                f.setFloat(mgr, -1f);
            }
            synchronized (Out.class) { return verdict != 0 && !off; }
        } catch (Throwable x) {
            return true;
        }
    }

    /** tests: a turn waits */
    static synchronized boolean aaWaiting() { return WAIT.waiting() != 0; }

    /** tests: the number of the wait now, 0 none */
    static synchronized int aaWaitNo() { return WAIT.waiting(); }

    private static int intField(Object o, String name) throws Exception {
        java.lang.reflect.Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.getInt(o);
    }

    /**
     * The limit of one wait: on the manager's own handler (by name: this class is also compiled where there is no Android), so it stands in one row with the phone's messages. When the wait is still
     * the same it hands the handler the message a distance would have made (3), at once and not as one more in the row: that update is the limit's and nobody else's.
     */
    private static final class AaLimit implements Runnable {
        final int wait;
        private final Object mgr, handler;

        private AaLimit(Object mgr, Object handler, int wait) {
            this.mgr = mgr;
            this.handler = handler;
            this.wait = wait;
        }

        static AaLimit begin(Object mgr, int wait) {
            try {
                java.lang.reflect.Field f = mgr.getClass().getDeclaredField("mClusterHandler");
                f.setAccessible(true);
                Object h = f.get(mgr);
                AaLimit l = new AaLimit(mgr, h, wait);
                return Boolean.TRUE.equals(h.getClass().getMethod("postDelayed", Runnable.class, long.class).invoke(h, l, TurnWait.LIMIT_MS)) ? l : null;
            } catch (Throwable x) {
                return null;
            }
        }

        void off() {
            try {
                handler.getClass().getMethod("removeCallbacks", Runnable.class).invoke(handler, this);
            } catch (Throwable x) {
                // it finds another wait, or none
            }
        }

        public void run() {
            synchronized (Out.class) {
                if (WAIT.waiting() != wait) return;
                limitNow = true;
            }
            try {
                Object m = handler.getClass().getMethod("obtainMessage", int.class, int.class, int.class).invoke(handler, 3, intField(mgr, "mEvent"), 0);
                handler.getClass().getMethod("dispatchMessage", m.getClass()).invoke(handler, m);
            } catch (Throwable x) {
                // the phone's next message ends the wait
            } finally {
                synchronized (Out.class) { limitNow = limitVoid = false; }
            }
        }
    }

    /**
     * updateTBTInfo, the turn frame's distance, its error value and its bar: a turn whose phone sends no distance goes out the way the stock sends one before its first distance (-1, -2, 0xfe),
     * never with the metres of the maneuver before. No phone seen does it (12-23).
     */
    public static synchronized float aaDist(float d) { return noDist ? -1f : d; }

    public static synchronized int aaDistErr(int e) { return noDist ? -2 : e; }

    public static synchronized int aaDistBar(int b) { return noDist ? 0xfe : b; }
    private static boolean noSpeedLogged;
    static int nRej, nLate, nPass, nBack, nFclr;
    /** 0.8.4: rule C runtime params loaded from P_RULEC_CFG once per guidance (clamped, offline defaults match constants above) */
    private static int cfgTolM = TOL_M, cfgTolPct = TOL_PCT, cfgAliveN = ALIVE_N, cfgPassNear = PASS_NEAR;
    private static long cfgPassGapMs = PASS_GAP_MS;
    /** 0.8.4: false-clear tracking after Release.nostep() clears display: same maneuver resuming normally within FCLR_WINDOW_MS */
    private static int fclrKey = Integer.MIN_VALUE;
    private static long fclrAt = -1L;
    /** the passed-series switch & rule C config, read once per guidance (aaReset reads them again) */
    private static boolean passRead, passOff, cfgRead;

    static int clampInt(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    /** Parse hud_rulec_cfg ("tolM;tolPct;aliveN;passNear;passGapMs") into runtime fields; malformed/empty restores defaults. */
    static void applyRuleCCfg(String raw) {
        cfgRead = true;
        cfgTolM = TOL_M; cfgTolPct = TOL_PCT; cfgAliveN = ALIVE_N; cfgPassNear = PASS_NEAR; cfgPassGapMs = PASS_GAP_MS;
        if (raw == null || raw.length() == 0 || raw.length() > 64) return;
        String[] p = raw.trim().split(";");
        if (p.length != 5) return;
        try {
            int tm = Integer.parseInt(p[0].trim());
            int tp = Integer.parseInt(p[1].trim());
            int an = Integer.parseInt(p[2].trim());
            int pn = Integer.parseInt(p[3].trim());
            int pg = Integer.parseInt(p[4].trim());
            cfgTolM = clampInt(tm, 30, 500);
            cfgTolPct = clampInt(tp, 10, 200);
            cfgAliveN = clampInt(an, 1, 10);
            cfgPassNear = clampInt(pn, 10, 200);
            cfgPassGapMs = clampInt(pg, 1000, 15000);
        } catch (NumberFormatException ignored) {
            cfgTolM = TOL_M; cfgTolPct = TOL_PCT; cfgAliveN = ALIVE_N; cfgPassNear = PASS_NEAR; cfgPassGapMs = PASS_GAP_MS;
        }
    }

    /** Parse 6th field (nostepNear) of hud_turn_cfg ("degStr;degSlight;degTurn;juncMinM;f2KaMs;nostepNear"); default Release.NOSTEP_NEAR. */
    static int parseNostepNear(String raw) {
        if (raw == null || raw.length() == 0 || raw.length() > 64) return Release.NOSTEP_NEAR;
        String[] p = raw.trim().split(";");
        if (p.length != 6) return Release.NOSTEP_NEAR;
        try {
            int v = Integer.parseInt(p[5].trim());
            return clampInt(v, 10, 200);
        } catch (NumberFormatException ignored) {
            return Release.NOSTEP_NEAR;
        }
    }

    /** Release.nostep(): record that AA display was cleared so a same-maneuver normal continuation within FCLR_WINDOW_MS is counted in nFclr. */
    static synchronized void noteNostepClear() {
        fclrKey = (acc >= 0 && TR[acc].valid()) ? TR[acc].key : Integer.MIN_VALUE;
        fclrAt = fclrKey != Integer.MIN_VALUE ? Trig.now() : -1L;
    }

    /** the expected metres of a track now, and whether m fits it: [0] expected, [1] deviation, [2] tolerance */
    static long[] fit(Track tr, int m, long t, double v) {
        long dt = Math.max(0L, t - tr.t);
        double trav = v * dt / 1000.0;
        long exp = Math.round(tr.m - trav);
        long dev = Math.abs(m - exp);
        long tol = Math.round(cfgTolM + trav * cfgTolPct / 100.0);
        return new long[] { exp, dev, tol };
    }

    /** the passed-series projection of a track now: its metres minus the distance travelled since they first came (summed per update) and since its last update (at most cfgPassGapMs) */
    static long passProj(Track tr, long t, double v) {
        return Math.round(tr.m - tr.trav - v * Math.min(cfgPassGapMs, Math.max(0L, t - tr.t)) / 1000.0);
    }

    private static void take(Track tr, int key, int m, long t, double v) {
        if (tr.key != key || !tr.valid()) { tr.hits = 0; tr.waitHits = 0; tr.firstSeq = seqC; tr.lastSeq = seqC; }
        if (tr.key != key || !tr.valid() || tr.m != m) { tr.mt = t; tr.trav = 0; }
        else tr.trav += v * Math.min(cfgPassGapMs, Math.max(0L, t - tr.t)) / 1000.0;
        tr.key = key;
        tr.m = m;
        tr.t = t;
        tr.hits++;
        tr.prevSeq = tr.lastSeq;
        tr.lastSeq = seqC;
    }

    private static void clear() {
        for (int i = 0; i < TR.length; i++) TR[i] = new Track();
    }

    /**
     * Near.aa, first: the update's event and side (one maneuver), its metres (>= 0), the time (ms). true: the update goes out; false: dropped (Near, the bar, the guide line and the
     * triggers do not see it, and {@link #aaGo} drops the outputs).
     */
    public static synchronized boolean aaDecide(int event, int side, int meters, long t) {
        try {
            curKey = event * 16 + side;
            boolean ok = decide(curKey, meters, t, Trig.env.kmh());
            verdict = ok ? 1 : 0;
            return ok;
        } catch (Throwable x) {
            Trig.err("out-c", x);
            verdict = 1;
            return true;
        }
    }

    /**
     * The rule itself (the JVM tests and the replay call it): key = the maneuver, kmh < 0 = no speed reading.
     *   the shown series fits (same maneuver, |m - (last - speed x elapsed)| <= 150 m + 50 % of the distance travelled)   -> out
     *   another followed series fits: its count goes up; it is shown (out) when it has two updates and either the shown one is no longer coming (none of its updates since that
     *     series began, or none within the last ALIVE_N updates, or its own projection is 0 m or less: passed) or it is the nearer one and its last two updates were within ALIVE_N
     *     updates of each other (both really keep coming); else dropped
     *   no series fits: a new series is followed (in the slot of the stalest other one), this update dropped
     */
    static synchronized boolean decide(int key, int m, long t, int kmh) {
        seqC++;
        ensureCfg();
        if (kmh < 0) {   // no speed reading: the rule is off (nothing guessed)
            if (!noSpeedLogged) { noSpeedLogged = true; log("Out: no speed reading, rule C off for now"); }
            clear();
            acc = 0;
            take(TR[0], key, m, t, 0);
            return true;
        }
        if (noSpeedLogged) { noSpeedLogged = false; log("Out: speed reading back, rule C on"); }
        double v = kmh / 3.6;
        if (acc < 0 || !TR[acc].valid()) {
            clear();
            acc = 0;
            take(TR[0], key, m, t, 0);
            return true;
        }
        Track a = TR[acc];
        int best = -1;
        long bestDev = Long.MAX_VALUE;
        long[] bestFit = null;
        for (int i = 0; i < TR.length; i++) {
            Track tr = TR[i];
            if (!tr.valid() || tr.key != key) continue;
            long[] f = fit(tr, m, t, v);
            if (f[1] <= f[2] && (f[1] < bestDev || (f[1] == bestDev && i == acc))) { best = i; bestDev = f[1]; bestFit = f; }
        }
        if (best == acc) {
            if (fclrAt >= 0) {
                long fdt = Trig.now() - fclrAt;
                if (key == fclrKey && fdt >= 0 && fdt <= FCLR_WINDOW_MS && m <= a.m) nFclr++;
                fclrAt = -1L;
                fclrKey = Integer.MIN_VALUE;
            }
            take(a, key, m, t, v);
            a.waitHits = 0;
            return true;
        }
        if (fclrAt >= 0 && (key != fclrKey || Trig.now() - fclrAt > FCLR_WINDOW_MS)) {
            fclrAt = -1L;
            fclrKey = Integer.MIN_VALUE;
        }
        if (best >= 0) {
            Track o = TR[best];
            take(o, key, m, t, v);
            o.waitHits++;
            long[] now = fit(a, a.m, t, v);
            boolean pOn = !passOff();
            // next batch: a provisional series is not "coming", nor one whose projection from when its metres first came is 0 or less (a phone repeating them; review F / G)
            boolean coming = a.lastSeq > o.firstSeq && a.lastSeq >= seqC - cfgAliveN && now[0] > 0 && !(pOn && (a.prov() || passProj(a, t, v) <= 0));
            boolean both = o.lastSeq - o.prevSeq <= cfgAliveN;
            // 0.6.8 (h40): never switch back to a series whose own passed-series projection is 0 or less (prevents alternating every update when the phone repeats a passed turn's metres alongside the next turn)
            boolean oPassed = pOn && passProj(o, t, v) <= 0;
            // 0.8.5 (hud_aapair): twice in a row, nothing of the shown one between: the phone is there now. Before, it took four updates, and a standing car, whose phone says little, kept the
            // old arrow with its old metres up to 102 s once a turn no longer went out with the metres of the one before
            boolean twice = !pairOff() && o.prevSeq > a.lastSeq;
            if (o.hits >= 2 && (twice || (!oPassed && (!coming || (both && m < now[0]))))) {
                boolean back = pOn && a.prov();
                if (back) {
                    // the older series back after a provisional one (review: not counted late, nothing of it was dropped for the provisional one; the cluster gets back the
                    // road name it had before the provisional update, with this update, unless the update has a name of its own)
                    if (bpName != null) { carry = bpName; carryId = bpId; carryRaw = bpRaw; carryText = bpText; carryKey = key; }
                    acc = best;
                    o.waitHits = 0;
                    nBack++;
                    rej("back", m, bestFit, kmh, 0);
                    return true;
                }
                int late = Math.max(0, o.waitHits - 1);
                nLate += late;
                acc = best;
                o.waitHits = 0;
                rej("late", m, bestFit, kmh, late);
                return true;
            }
            nRej++;
            rej("reject", m, bestFit, kmh, o.waitHits);
            return false;
        }
        // fits no series: a new one, in the slot of the stalest series that is not shown
        int slot = -1;
        for (int i = 0; i < TR.length; i++) if (i != acc && (slot < 0 || !TR[i].valid() || (TR[slot].valid() && TR[i].lastSeq < TR[slot].lastSeq))) slot = i;
        Track n = new Track();
        TR[slot] = n;
        take(n, key, m, t, v);
        // next batch: the shown series is passed (a few metres left, or its projection from when those metres came is 0 or less): the new series is the next maneuver and
        // goes out with its first update (the field 12-04..12-11: 4 stretches where the phone never sent that first distance again and the passed turn's metres stayed 80-141 s).
        // 0.6.9: guard against 10-20 ms dual-distance bursts firing provisional pass while a is still 16..50 m away (proj > 0).
        long proj = passProj(a, t, v);
        boolean burstNear = t - a.t >= 0 && t - a.t < 200L && a.m > 15 && proj > 0 && !a.prov();
        if (!passOff() && !burstNear && (a.m <= cfgPassNear || proj <= 0 || a.prov())) {
            n.pass = true;
            if (!a.prov()) { bpName = sentName; bpId = sentId; bpRaw = sentRaw; bpText = sentText; }   // the road name on the cluster before the provisional update (given back if the older series returns)
            acc = slot;
            n.waitHits = 0;
            nPass++;
            rej("pass", m, new long[] { proj, a.m, 0 }, kmh, 1);
            return true;
        }
        // 0.8.5 (hud_aapair): a turn and its distance are one message in two pieces, so the first metres of another maneuver are no jump against the shown one's: it is shown at once. The metres of
        // the same maneuver (one key and one road name) are compared as before; two maneuvers that keep coming by turns are both followed series from here on (above), and Leafia's own choice comes before all this.
        if (!pairOff() && (a.key != key || otherName(key))) {
            acc = slot;
            n.waitHits = 0;
            rej("pair", m, null, kmh, 1);
            return true;
        }
        n.waitHits = 1;
        nRej++;
        rej("reject", m, a.key == key ? fit(a, m, t, v) : null, kmh, 1);
        return false;
    }

    /** the series the last update went into is the shown one from now on, whatever rule C said */
    private static void force(int key) {
        for (int i = 0; i < TR.length; i++) {
            if (!TR[i].valid() || TR[i].key != key || TR[i].lastSeq != seqC) continue;
            acc = i;
            TR[i].waitHits = 0;
            verdict = 1;
        }
    }

    /** the turn told now has another road name than the one shown: another turn of the same kind (171315 #1: compares pre-dedup identity so dedup never collapses distinct turns) */
    private static boolean otherName(int key) {
        String n = aaPendingId != null ? aaPendingId : carryId != null && carryKey == key ? carryId : null;
        return n != null && !n.equals(sentId);
    }

    /** GpmNaviTBTManager.updateTBTInfo, after LeafiaTurn.standard: false = this update is dropped as a whole (no road name, no turn frame, no HUD list, no HUD distance) */
    public static boolean aaGo() {
        String n, nid, raw, text;
        int k;
        boolean keep;
        synchronized (Out.class) {
            keep = !pairOff();   // read here: the clear below ends the guidance, and the switch is read again with the next one
            n = aaPending != null ? aaPending : carryKey == curKey ? carry : null;
            nid = aaPending != null ? aaPendingId : carryKey == curKey ? carryId : null;
            raw = aaPending != null ? pendRaw : carryRaw;
            text = aaPending != null ? pendText : carryText;
            k = curKey;
        }
        boolean phoneOff = PhoneGate.off();   // 0.7.1 the HUD switch (6w): read outside the Out lock (its one clear runs releaseGuidance, which takes Leafia's locks)
        boolean go = aaGo(phoneOff);
        synchronized (Out.class) {   // that clear forgets the road name of this very update: it waits with its maneuver as any dropped one's (0.8.5; the phone may not say it again)
            if (phoneOff && keep && n != null && carry == null) { carry = n; carryId = nid; carryRaw = raw; carryText = text; carryKey = k; }
        }
        return go;
    }

    /** aaGo with the HUD switch's answer: off drops the update as rule C's drop does (its road name waits with its maneuver) */
    static synchronized boolean aaGo(boolean phoneOff) {
        int v = verdict;
        verdict = -1;
        if (v == 0 || phoneOff) {
            // 0.3.22: the road name of a dropped update does not go out with it, but it is not lost: the cluster must not keep the old road with the new picture. It waits with its maneuver
            // and goes out with the first accepted update of that maneuver (a distance update carries no name of its own)
            if (aaPending != null) { carry = aaPending; carryId = aaPendingId; carryRaw = pendRaw; carryText = pendText; carryKey = curKey; }
            aaPending = null;
            aaPendingId = null;
            dropped = true;
            EffectCheck.aaDrop();
            return false;
        }
        dropped = false;
        return true;
    }

    /** Android Auto's guidance ended or its turn memory was reset (Near.aaForget) */
    public static synchronized void aaReset() {
        synchronized (STEP_LOCK) {
            stepRead = false; lfRead = false; lastEv = -1; lastSide = -1; lastEvAt = -1L;
            mainStep0 = -1; mainStepOrig = -1; mainStepAt = -1L;
            nmSince = -1L; nmStep = -1; lastRealStepAt = -1L; lastAskAt = -1L;
        }   // the switches are read again (a guidance that ends by a session drop too)
        clear();
        acc = -1;
        verdict = -1;
        passRead = false;
        pairRead = false;
        arrRead = false;
        turnMsg = false;
        asked = false;
        noDist = false;
        WAIT.end();
        if (limit != null) limit.off();
        limit = null;
        cfgRead = false;
        cfgTolM = TOL_M; cfgTolPct = TOL_PCT; cfgAliveN = ALIVE_N; cfgPassNear = PASS_NEAR; cfgPassGapMs = PASS_GAP_MS;
        fclrKey = Integer.MIN_VALUE; fclrAt = -1L;
        aaPending = null;
        aaPendingId = null;
        carry = null;
        carryId = null;
        pendRaw = null;
        pendText = null;
        pendId = null;
        sentName = null; sentId = null; sentRaw = null; sentText = null; bpName = null; bpId = null; bpRaw = null; bpText = null;
    }

    private static long rejWindow;
    private static int rejLogs;

    private static void rej(String res, int m, long[] f, int kmh, int n) {
        long now = Trig.now();
        if (now - rejWindow >= LOG_WINDOW_MS) { rejWindow = now; rejLogs = 0; }
        if (rejLogs >= REJ_LOGS_MAX) return;
        rejLogs++;
        if ("pass".equals(res)) { line("EVT out-c res=pass m=" + m + " exp=" + f[0] + " last=" + f[1] + " kmh=" + kmh + " n=" + n); return; }   // exp: the passed series' projection, last: its metres
        line("EVT out-c res=" + res + " m=" + m + (f != null ? " exp=" + f[0] + " dev=" + f[1] + " tol=" + f[2] : "") + " kmh=" + kmh + " n=" + n);
    }

    /** 0.8.4 (audit round2): load P_RULEC_CFG before the very first fit() check of a guidance session. */
    private static void ensureCfg() {
        if (!cfgRead) {
            cfgRead = true;
            applyRuleCCfg(prop(P_RULEC_CFG));
        }
    }

    /** the passed-series switch (persist.gen5w.hud.rulec.off=1: rule C as before, the first update of a new series always waits) + 0.8.4 rule C params */
    private static boolean passOff() {
        ensureCfg();
        if (!passRead) {
            passRead = true;
            passOff = "1".equals(prop(P_PASS_OFF));
        }
        return passOff;
    }

    // ------------------------------------------------------------------------------------------------ the road name of Android Auto
    private static String aaPending, aaPendingId, pendRaw, pendText, pendId;
    /** a road name that waits for an accepted update of its maneuver (with the text the cluster gets for it) */
    private static String carry, carryId, carryRaw, carryText;
    private static int carryKey;
    /** the last {@link #aaGo} dropped its update (nothing goes out with it) */
    private static boolean dropped;
    /** next batch: the last road name sent to the cluster, and the one before a provisional series (rule C, the passed series) */
    private static String sentName, sentId, sentRaw, sentText, bpName, bpId, bpRaw, bpText;

    /** GpmNaviTBTManager.updateTPCrossroadName (its whole body now): the joined text waits for the update's decision (171315 #1: identity stays pre-dedup) */
    public static synchronized void aaName(String text) {
        aaPending = text;
        aaPendingId = (pendId != null && text != null && text.equals(pendText)) ? pendId : text;
        turnMsg = true;
    }

    /** 0.8.5 (server flag hud_aaarr, ON as shipped; "1" = 0.8.4): at the arrival the cluster gets the name the HUD has, not the road of the last turn */
    static final String P_ARR_OFF = "persist.gen5w.hud.aaarr.off";
    private static volatile boolean arrRead, arrOff;

    /**
     * The stock sends no road name with a destination (event 19) or an unknown event (0): its handler goes straight to the turn frame, and the cluster kept the last turn's road, with the
     * word in front of it, beside the arrival flag (65 of 177 cars, 12-23). The first accepted update of such a maneuver, and any later one with another name, brings the name the manager
     * holds now, the one sendHudList gives the HUD. An unreadable manager: nothing, as before.
     */
    private static void arrival() {
        int ev, sd;
        String sent;
        synchronized (Out.class) {
            ev = curKey >> 4;
            sd = curKey & 15;
            if (dropped || aaPending != null || (ev != 19 && ev != 0) || (carry != null && carryKey == curKey)) return;
            if (!arrRead) {
                arrOff = "1".equals(prop(P_ARR_OFF));
                arrRead = true;
            }
            if (arrOff) return;
            sent = sentName;
        }
        String road;
        try {
            Object m;
            synchronized (Out.class) { m = mgrRef == null ? null : mgrRef.get(); }
            if (m == null) return;
            java.lang.reflect.Field f = m.getClass().getDeclaredField("mRoad");
            f.setAccessible(true);
            Object v = f.get(m);
            road = v == null ? "" : String.valueOf(v);
        } catch (Throwable x) {
            return;
        }
        String text = Word.aa(ev, sd, road);
        if (text == null || text.equals(sent)) return;   // the text the cluster has, word and all: the same road as the last turn's still loses that turn's word
        synchronized (Out.class) { aaPending = text; aaPendingId = (pendId != null && text.equals(pendText)) ? pendId : text; }
    }

    /** GpmNaviTBTManager.updateTBTInfo, after an accepted decision: the waiting road name goes to the cluster first (the stock order: name, turn frame, HUD list, HUD distance) */
    public static void aaNameSend(Object cluster) {
        try {
            arrival();
        } catch (Throwable x) {
            Trig.err("out-arrive", x);
        }
        String s;
        boolean off;
        synchronized (Out.class) {
            s = aaPending;
            if (dropped) return;
            off = noDist;
            String sid = aaPendingId, raw = pendRaw, txt = pendText;
            aaPending = null;
            aaPendingId = null;
            if (s == null && carry != null && carryKey == curKey) { s = carry; sid = carryId; raw = carryRaw; txt = carryText; }
            carry = null;   // a name of its own replaces the waiting one; an update of another maneuver drops it
            carryId = null;
            if (s != null) { clRaw = raw; clText = txt; sentName = s; sentId = sid; sentRaw = raw; sentText = txt; }   // the HUD list frame of this update gets the text of the name that went out
        }
        if (off && cluster instanceof NavigationCluster) {
            try {   // the HUD's own number: the manager sends none for a turn without metres, and the old one would stay: off, as the stock's clearHudExtras
                ((NavigationCluster) cluster).updateTBTSubInfo2C(0, 0, 0, 0, 0, 0, 0, 0, 0);
            } catch (Throwable x) {
                Trig.err("out-nodist", x);
            }
        }
        if (s == null || !(cluster instanceof NavigationCluster)) return;
        try {
            NavigationCluster.CrossroadName c = new NavigationCluster.CrossroadName();
            TextLog.cross(s);
            c.name = s;
            ((NavigationCluster) cluster).updateTPCrossroadName(c);
        } catch (Throwable x) {
            Trig.err("out-name", x);
        }
    }

    // ------------------------------------------------------------------------------------------------ the texts
    private static String clRaw, clText, hudLast;

    /** Word.aa: the same for Android Auto; the text counts as "the cluster's" only when the name goes out with an accepted update ({@link #aaNameSend}) */
    static synchronized String clTextAa(String raw, String text) {
        return clTextAa(raw, text, text);
    }

    /** Word.aa (171315 #1): records display text alongside pre-dedup identity text for TurnWait / Out.otherName. */
    static synchronized String clTextAa(String raw, String text, String id) {
        pendRaw = raw;
        pendText = text;
        pendId = id;
        return text;
    }

    /** Word.cp: the road name as the phone gave it and the text the cluster gets for it (returned as it came) */
    static synchronized String clText(String raw, String text) {
        clRaw = raw;
        clText = text;
        return text;
    }

    /** Word.cp of an update that waits (Near.cpWait): the text the cluster shows now (it gets it once more), the new name when nothing was sent yet */
    static synchronized String cpNameKept(String name) {
        return clText != null ? clText : name;
    }

    /** sendHud / sendHudList: the road text of the HUD list frame: the cluster's text of the same name (one text for both units), else the name as it came */
    public static synchronized String hudText(String raw) {
        try {
            if (raw != null && raw.equals(clRaw) && clText != null && clText.length() <= HUD_CHARS) return clText;
            return raw;
        } catch (Throwable x) {
            return raw;
        }
    }

    // ------------------------------------------------------------------------------------------------ the HUD picture
    /**
     * sendHud / sendHudList, first: the id the HUD list frame gets (>= 64), or -1: nothing for the HUD this update. Under 64: the twin when there is one; else the HUD list is blanked
     * (once: lastType != -1 means a frame is on the HUD) and the caller sets its "last frame" to -1, so the next picture goes out whatever it is.
     */
    public static int hudPic(Object cluster, int far, int lastType) {
        try {
            if (far >= 64) return far;
            for (int[] tw : TWINS) if (tw[0] == far) { note("twin"); return tw[1]; }
            boolean wrote = false;
            if (lastType != -1 && cluster instanceof NavigationCluster) {
                byte[] list = new byte[2];
                list[0] = (byte) 0xf2;
                ((NavigationCluster) cluster).updateTPTurnListNew(list);
                ((NavigationCluster) cluster).updateTPTurnListNew(list);
                wrote = true;
            }
            HudList.blanked(wrote);   // 0.7.1: no keepalive (hud_f2ka) until the next frame
            note("blank");
            synchronized (Out.class) { hudLast = null; }
            return -1;
        } catch (Throwable x) {
            Trig.err("out-pic", x);
            return far >= 64 ? far : -1;
        }
    }

    /** the HUD twin of a cluster-only id, 0: none */
    static int twin(int far) {
        for (int[] tw : TWINS) if (tw[0] == far) return tw[1];
        return 0;
    }

    /** sendHud / sendHudList: the stock "same as the last frame" test held the frame back */
    public static void hudSame() {
        note("same");
    }

    /** sendHud / sendHudList: the frame goes out with this text */
    public static void hudSent(String text) {
        synchronized (Out.class) {
            hudLast = text;
            if (!"twin".equals(hudState)) hudState = "sent";
        }
        HudList.sent();   // 0.7.1: the keepalive's clock (hud_f2ka) and the 10 ms write count; never throws
    }

    private static synchronized void note(String s) {
        hudState = s;
    }

    // ------------------------------------------------------------------------------------------------ the frame record
    private static String fProj;
    private static int fIdx = -1, fFar, fNear, fM = -1;
    private static boolean fMSet;
    private static float fDir;
    private static String hudState = "none";
    private static boolean open;
    private static String lastKey = "";
    private static long logWindow;
    private static int logs;
    private static String dumpLast = "";
    /** per projection: frames, dir, hudpic, text, end */
    private static final int[][] CNT = new int[2][5];

    /** Near.aa / Near.cp: the metres of the update (for the record only) */
    static synchronized void metres(int m) {
        fM = m;
        fMSet = true;
    }

    /** TurnsOut.aaOut / cpSent, just before the cluster turn frame: a new record (proj aa / cp, the maneuver index or -1, the far id, the display type and direction the cluster gets) */
    static synchronized void cl(String proj, int idx, int far, int display, float dir) {
        try {
            fProj = proj;
            fIdx = idx;
            fFar = far;
            fNear = display;
            fDir = dir;
            hudState = "none";
            open = true;
            boolean hm = fMSet;
            int cm = fM;
            fMSet = false;
            EffectCheck.out(proj, far, display, hm, cm);
        } catch (Throwable x) {
            // never worth a frame
        }
    }

    /** sendHudDist, first (after the HUD list frame of the update): the record is complete */
    public static void close() {
        try {
            String l = null, dump = null;
            synchronized (Out.class) {
                if (!open) return;
                open = false;
                int p = "aa".equals(fProj) ? 0 : 1;
                boolean pic = fNear > 0 && fNear != 8;   // 8: the cluster's "no icon"
                StringBuilder mis = new StringBuilder();
                if (dirMiss(fFar, fNear, fDir)) { CNT[p][1]++; mis.append("dir"); }
                if (pic && "none".equals(hudState)) { CNT[p][2]++; mis.append(mis.length() > 0 ? "," : "").append("hudpic"); }
                boolean hudHas = "sent".equals(hudState) || "same".equals(hudState) || "twin".equals(hudState);
                String shown = hudLast == null ? null : hudLast.length() > HUD_CHARS ? hudLast.substring(0, HUD_CHARS) : hudLast;
                if (hudHas && clText != null && shown != null && !shown.equals(clText)) { CNT[p][3]++; mis.append(mis.length() > 0 ? "," : "").append("text"); }
                CNT[p][0]++;
                String near = fNear < 64 && fNear != fFar && fNear > 0 ? fNear + "@" + num(fDir) : "none";
                String hudClass = "sent".equals(hudState) || "same".equals(hudState) ? "pic" : hudState;
                String key = fProj + fIdx + "|" + fFar + "|" + near + "|" + sum(clText) + "|" + sum(shown) + "|" + hudClass + "|" + mis;
                if (!key.equals(lastKey) || mis.length() > 0) {
                    lastKey = key;
                    l = "EVT out proj=" + fProj + " idx=" + (fIdx >= 0 ? String.valueOf(fIdx) : "-") + " far=" + fFar + " near=" + near + " m=" + fM + " txt=" + lenSum(clText)
                            + " hudtxt=" + lenSum(shown) + " cl=sent hud=" + hudState + " mis=" + (mis.length() > 0 ? mis.toString() : "-");
                }
                String d = "proj=" + fProj + " cl=" + clText + " hud=" + shown;
                if (!d.equals(dumpLast)) { dumpLast = d; dump = d; }
                if (CNT[p][0] >= SUM_EVERY) sum(p);
            }
            if (l != null) capped(l);
            if (dump != null && dumpOn()) {
                if (sink != null) sink.append("JMKTXT out ").append(dump).append('\n'); else Log.i("JMKTXT", "out " + dump + " hudbytes=" + (dumpHud() * 2));
            }
        } catch (Throwable x) {
            Trig.err("out-close", x);
        }
    }

    private static synchronized int dumpHud() {
        return hudLast == null ? 0 : Math.min(hudLast.length(), HUD_CHARS);
    }

    private static boolean dumpOn() {
        try {
            return "1".equals(String.valueOf(Trig.env.prop("persist.gen5w.hud.textdump")).trim());
        } catch (Throwable x) {
            return false;
        }
    }

    /**
     * The end of a guidance (CarPlay: the one end funnel, EndLog.blank; Android Auto: releaseGuidance). why: the end's word; cl: what the cluster got (cleared, kept a picture, none: it had
     * none); hud: blank or none; live: a picture was on a unit (only then is the end counted). One line, the end check, and the day's sums of that projection.
     */
    public static void end(String proj, String why, String cl, String hud, boolean live) {
        try {
            String l = null;
            synchronized (Out.class) {
                int p = "aa".equals(proj) ? 0 : 1;
                if (live) {
                    boolean miss = "kept".equals(cl) ? "blank".equals(hud) : "cleared".equals(cl) && !"blank".equals(hud);
                    if (miss) CNT[p][4]++;
                    l = "EVT out-end proj=" + proj + " why=" + plain(why) + " cl=" + cl + " hud=" + hud;
                }
                open = false;
                clRaw = null;
                clText = null;
                hudLast = null;
                lastKey = "";
                dumpLast = "";
                if ("aa".equals(proj)) aaReset();
                sum(p);
            }
            if (l != null) line(l);
            EffectCheck.end(proj);
            if ("aa".equals(proj)) aaStepEnd();
        } catch (Throwable x) {
            Trig.err("out-end", x);
        }
    }

    private static void sum(int p) {
        int[] c = CNT[p];
        if (c[0] == 0 && c[4] == 0 && (p == 1 || (nRej == 0 && nLate == 0 && nPass == 0 && nBack == 0 && nFclr == 0))) return;
        String s = "EVT out-sum proj=" + (p == 0 ? "aa" : "cp") + " frames=" + c[0] + " dir=" + c[1] + " hudpic=" + c[2] + " text=" + c[3] + " end=" + c[4]
                + (p == 0 ? " rej=" + nRej + " late=" + nLate + " pass=" + nPass + " back=" + nBack + " fclr=" + nFclr + " wait=" + nWait : " rej=0 late=0 pass=0 back=0 fclr=0");
        for (int i = 0; i < c.length; i++) c[i] = 0;
        if (p == 0) { nRej = 0; nLate = 0; nPass = 0; nBack = 0; nFclr = 0; nWait = 0; }
        line(s);
    }

    // ------------------------------------------------------------------------------------------------ the direction classes
    static final int LEFT = 1, RIGHT = 2, OTHER = 0;

    /** the left / right class of a far id (0: neither, or not sure: straight, u-turn, arrival, most roundabout exits) */
    static int farClass(int far) {
        switch (far) {
            case 66: case 67: case 68: case 161: case 164: case 173: case 81: case 84: case 87: case 90: case 99: return RIGHT;
            case 69: case 70: case 71: case 162: case 165: case 174: case 82: case 85: case 88: case 91: case 105: return LEFT;
            default: return OTHER;
        }
    }

    /** the left / right class of a near layout (display under 64 and its direction in degrees) */
    static int nearClass(int display, float dir) {
        switch (display) {
            case 17: return RIGHT;
            case 18: return LEFT;
            // 43..46 name the side the overpass / underpass is on; the way the car goes is their direction, as for the turn point (0.8.5: before, every beside-road picture was counted as a miss)
            case 43: case 44: case 45: case 46:
            case 13: case 25: case 33: {
                float a = ((dir % 360f) + 360f) % 360f;
                if (a > 5f && a < 175f) return RIGHT;
                if (a > 185f && a < 355f) return LEFT;
                return OTHER;
            }
            default: return OTHER;
        }
    }

    /** check 1: a near layout whose side is the other side of the far id's */
    static boolean dirMiss(int far, int display, float dir) {
        if (display <= 0 || display >= 64 || display == far) return false;
        int a = farClass(far), b = nearClass(display, dir);
        return a != OTHER && b != OTHER && a != b;
    }

    // ------------------------------------------------------------------------------------------------ small helpers
    static String lenSum(String s) {
        return s == null ? "-" : s.length() + "/" + sum(s);
    }

    static int sum(String s) {
        if (s == null) return -1;
        int h = 0;
        for (int i = 0; i < s.length(); i++) h = (h + s.charAt(i)) & 0xffff;
        return h;
    }

    private static String num(float f) {
        return f == (int) f ? String.valueOf((int) f) : String.valueOf(f);
    }

    private static String plain(String s) {
        return s != null && s.matches("[a-z0-9-]{1,24}") ? s : "other";
    }

    private static void capped(String s) {
        long now = Trig.now();
        synchronized (Out.class) {
            if (now - logWindow >= LOG_WINDOW_MS) { logWindow = now; logs = 0; }
            if (logs >= LOGS_MAX) return;
            logs++;
        }
        line(s);
    }

    private static void line(String s) {
        log(s + " seq=" + EvtLine.next() + " pid=" + android.os.Process.myPid());
    }

    private static void log(String s) {
        try {
            if (sink != null) sink.append(s).append('\n'); else Log.i(TAG, s);
        } catch (Throwable x) {
            // never worth a failure
        }
    }

    // ------------------------------------------------------------------------------------------------ Android Auto: Leafia's primary step (0.6.5)
    // Leafia's Snapshot.primaryIndex() is renamed jmkPrimary0() in the HKMC_GPM build (src/tbt/primary.py) and the new primaryIndex() returns aaPrimary(this, jmkPrimary0()): the one
    // answer its five users share (the legacy turn, distance and 0x21 gates, turnPassed, the rich line). Leafia's matching (nativeMatches, semanticSlot) and distance checks stay its own.
    // A first step of type 1 or 2 (depart, name change) or 36 (straight) is the primary step: before, Leafia skipped it, held the legacy events back, and nobody drew (the turn passed and
    // its metres stayed on the cluster and the HUD). Switches (the HUD service writes them from the server flags hud_aastep / hud_aastep36, read once per guidance at the first call):
    // persist.gen5w.hud.aastep.off=1: Leafia's own answer always; persist.gen5w.hud.aastep.n36=1: not for 36 (empty = on).
    static final String P_STEP_OFF = "persist.gen5w.hud.aastep.off", P_STEP_N36 = "persist.gen5w.hud.aastep.n36";
    static final int STEP_LOGS_MAX = 100, STEP_SUM_EVERY = 500, FP_AFTER = 20, FP_GAPS = 64;
    /** a legacy event counts as gated (opened or held) only while the last answer is this fresh (Leafia's own hold of the legacy events lasts 2 s) */
    static final long STEP_FRESH_MS = 2000L;
    /** 0.6.9: freshness window for 0x8006 main slot (step 0 / t2n) in aaIsCurrentMain (matches LeafiaNav.FRESH_MS = 15 s so 2 s jitter after 0x73 END never expires early) */
    static final long MAIN_STEP_FRESH_MS = 15000L;
    /** the last legacy turn event (aaSeenTurn, before Leafia's gate) counts for the match only this long */
    static final long EV_FRESH_MS = 10000L;
    private static final Object STEP_LOCK = new Object();
    private static boolean stepRead, stepOff, stepN36, blankOff;
    /** since when Leafia HOLDS the legacy events (a fresh state with steps and an answer that is not 0: its gates open only for 0, and its
     *  render draws only lanes, so nobody draws the turn or the metres), -1 not now; Release blanks a near or passed maneuver after a while. Covers "nomatch" (a first step
     *  1 / 2 / 36 with no matching event), the other non-turn first steps (0, 30, 31: Leafia's -1) and [2, a turn] with the next turn's event (Leafia's 1). */
    private static long nmSince = -1L;
    /** 0.6.9: the first step type that opened the current hold (-1 none) and last time a real turn step was primary (guards Naver Map AA's 2 s t=2 blip from blanking before a fork/turn) */
    private static int nmStep = -1;
    private static long lastRealStepAt = -1L;
    static final long T2_BLIP_WINDOW_MS = 10000L;
    static final long T2_BLIP_BLANK_MS = 3500L;
    static final String P_BLANK_OFF = "persist.gen5w.hud.aablank.off", P_BLANK_MS = "persist.gen5w.hud.aablank.ms";
    /** the wait before the blank: 1 s by default; the HUD service writes the property from the server's preset flags (lp-settings.sh blank_ms) */
    static final long BLANK_MS_DEFAULT = 1000L, BLANK_MS_MAX = 10000L;
    private static long blankMs = BLANK_MS_DEFAULT;
    private static int nostepNear = Release.NOSTEP_NEAR;
    private static String stepKey = "";
    private static int lastOrig = -1, lastP = -1, lastEv = -1, lastSide = -1;
    /** 0.6.9: separated main TBT slot (fresh 0x8006 step 0 and t2n orig step), independent of diagnostic/lane primaryIndex. */
    private static int mainStep0 = -1, mainStepOrig = -1;
    private static long mainStepAt = -1L;
    private static long lastEvAt = -1L, seenAt = -1L;
    private static int seenKey = Integer.MIN_VALUE, seenA, seenB;
    /** Leafia's LeafiaTurn.replay calls the stock onNextTurn again with the same numbers at once: such a call is not counted again (approximate) */
    static final long REPLAY_MS = 100L;
    /**
     * 0.7.1 (counts only): Leafia's own replay mark. LeafiaTurn.replay sets its private ThreadLocal REPLAY to TRUE, calls the stock onNextTurn by reflection on the same
     * thread (aaSeenTurn runs first in it) and clears it in a finally. A call made under it is a replay whatever its numbers (the 100 ms rule missed the replays whose
     * numbers differ from the last call's). Kill switch hud_lfrpl=0 -> persist.gen5w.hud.lfrpl.off=1: the 100 ms rule only, as 0.7.0. The mark not readable
     * (no LeafiaTurn, no field, not a ThreadLocal): the 100 ms rule only.
     */
    static final String P_LFRPL_OFF = "persist.gen5w.hud.lfrpl.off";
    private static boolean lfRead, lfOff, lfTried;
    private static java.lang.reflect.Field lfReplay;

    /** true when this call runs inside LeafiaTurn.replay (its REPLAY mark is TRUE on this thread); false when not, off, or the mark cannot be read. Never throws. */
    static boolean leafiaReplay() {
        try {
            if (!lfRead) {
                lfRead = true;
                lfOff = "1".equals(prop(P_LFRPL_OFF));
            }
            if (lfOff) return false;
            if (!lfTried) {
                lfTried = true;
                java.lang.reflect.Field f = Class.forName("com.leafia.kr.LeafiaTurn", false, Out.class.getClassLoader()).getDeclaredField("REPLAY");
                f.setAccessible(true);
                lfReplay = f;
            }
            if (lfReplay == null) return false;
            Object tl = lfReplay.get(null);
            return tl instanceof ThreadLocal && Boolean.TRUE.equals(((ThreadLocal<?>) tl).get());
        } catch (Throwable x) {
            return false;
        }
    }
    private static long lastAskAt = -1L, stepWindow;
    private static int stepLogs;
    /** aastep-sum: legacy events e2, e14, other turn events, distances, opened (our answer 0, Leafia's not), held (both not 0) */
    private static int sE2, sE14, sTurn, sD, sOpened, sHeld, sN;
    private static final int[] GAPD = new int[FP_GAPS];
    private static int nGapd, lastCur = -1;
    /** aafp: the distance units of 1 to 10 km values (AA DistanceUnits: 2 kilometres, 3 kilometres in tenths), the resend gaps of one maneuver, a new-format state seen */
    private static int fpN, fpU2, fpU3, fpUo, nGap, gapKey = Integer.MIN_VALUE;
    private static final int[] GAP = new int[FP_GAPS];
    private static long gapAt = -1L;
    private static boolean fpDone, fpNew;

    /** Leafia's legacy event for a first step type (its NATIVE_EVENT table: type 2 -> event 2 name change; types 1 and 36 -> event 14 straight), -1 none */
    static int nativeEvent(int type) {
        return type == 2 ? 2 : type == 1 || type == 36 ? 14 : -1;
    }

    /** Full LeafiaNavBridge NATIVE_EVENT / NATIVE_SIDE table (step types 0..50 -> legacy NavigationNextTurnEvent & TurnSide) for matching steps=[2, X] against legacy ev(X). */
    private static final int[] STEP_EVENT = {
        0, 14, 2, 3, 3, 3, 3, 4, 4, 5, 5, 6, 6, 3, 3, 7, 7, 7, 7, 7, 7, 3, 3, 8, 8, 9, 9, 10, 10, 10,
        13, 13, 13, 13, 13, 13, 14, 16, 16, 19, 19, 19, 19, 13, 13, 13, 13, 16, 16, 16, 16
    };
    private static final int[] STEP_SIDE = {
        3, 3, 3, 1, 2, 1, 2, 1, 2, 1, 2, 1, 2, 1, 2, 1, 2, 1, 2, 1, 2, 1, 2, 1, 2, 1, 2, 1, 2, 3,
        3, 2, 2, 2, 1, 1, 3, 3, 3, 3, 3, 1, 2, 3, 2, 3, 2, 3, 3, 3, 3
    };

    /** True when legacy (ev, side) matches AA new-format step type (including P2 dual match for ON_RAMP_SLIGHT t=13/14 -> ev=3|7 and OFF_RAMP_SLIGHT t=21/22 -> ev=3|8). */
    static boolean nativeMatchesStep(int stepType, int ev, int side) {
        if (stepType <= 0 || stepType >= STEP_EVENT.length || ev <= 0 || side < 1 || side > 3) return false;
        int wantEv = STEP_EVENT[stepType];
        boolean evOk = ev == wantEv
                || ((stepType == 13 || stepType == 14) && ev == 7)
                || ((stepType == 21 || stepType == 22) && ev == 8);
        if (!evOk) return false;
        int wantSide = STEP_SIDE[stepType];
        return wantSide == 3 || side == wantSide || side == 3;
    }

    /**
     * The answer (pure): orig is Leafia's own; types the first step types; off / n36 the switches; ev the last legacy turn event (-1 none or old). Step 0 is made primary only
     * when the legacy event in hand is the one Leafia's table names for it — OR (0.6.9, Naver Map AA) when types[0] == 2 (name change) and legacy (ev, side) matches the real
     * maneuver at types[orig] (e.g. [2, 26(FORK_RIGHT)] + ev=9 side=2), so Leafia's legacy gate opens for that maneuver instead of suppressing forks/ramps/turns.
     */
    static int aaPick(int orig, boolean fresh, int[] types, boolean off, boolean n36, int ev) {
        return aaPick(orig, fresh, types, off, n36, ev, 3);
    }

    /** as above with the legacy event's side: Leafia's own match (nativeMatches) takes only the sides 1..3, so step 0 is primary only then */
    static int aaPick(int orig, boolean fresh, int[] types, boolean off, boolean n36, int ev, int side) {
        int origStepType = (types != null && orig > 0 && orig < types.length) ? types[orig] : -1;
        return aaPick(orig, fresh, types, origStepType, off, n36, ev, side);
    }

    /** Full overload accepting origStepType directly so orig >= 4 (beyond types[0..3]) is matched consistently with mainStepOrig / aaTurnMatches. */
    static int aaPick(int orig, boolean fresh, int[] types, int origStepType, boolean off, boolean n36, int ev, int side) {
        if (orig == 0) return 0;
        if (!fresh || types == null || types.length == 0 || off) return orig;
        int t = types[0];
        boolean step = t == 1 || t == 2 || (t == 36 && !n36);
        if (!step) return orig;
        if (ev >= 0 && ev == nativeEvent(t) && side >= 1 && side <= 3) return 0;
        if (t == 2 && orig > 0 && origStepType > 0 && !(origStepType == 36 && n36) && nativeMatchesStep(origStepType, ev, side)) return 0;
        return orig;
    }

    static String stepWhy(int orig, int p, boolean fresh, int[] types, boolean off, boolean n36) {
        return stepWhy(orig, p, fresh, types, off, n36, -1);
    }

    static String stepWhy(int orig, int p, boolean fresh, int[] types, boolean off, boolean n36, int ev) {
        if (orig == 0) return "orig";
        if (!fresh || types == null || types.length == 0) return "stale";
        if (p == orig) {
            if (off) return "off";
            int t = types[0];
            return t == 1 || t == 2 || (t == 36 && !n36) ? "nomatch" : "orig";
        }
        if (types[0] == 2 && ev >= 0 && ev != 2) return "t2n";
        return types[0] == 36 ? "t36" : "t12";
    }

    /**
     * Pure main-slot match against 0x8006 step 0 (including DEPART=1, NAME_CHANGE=2, STRAIGHT=36 when !n36)
     * plus Naver Map AA t2n (steps=[2, X] + legacy ev(X)). Used to let verified currentMain callbacks bypass
     * LeafiaTurn's legacy flip/drop estimator.
     */
    static boolean aaMainMatches(int step0, int stepOrig, int ev, int side, boolean off, boolean n36) {
        if (off || step0 <= 0 || ev <= 0 || side < 1 || side > 3) return false;
        if (step0 == 36 && n36) return false;
        if (nativeMatchesStep(step0, ev, side)) return true;
        return step0 == 2 && stepOrig > 0 && !(stepOrig == 36 && n36) && nativeMatchesStep(stepOrig, ev, side);
    }

    /**
     * True when legacy (ev, side) matches the current fresh 0x8006 main TBT slot (step 0, or steps=[2, X] t2n).
     * 0.8.5 (hud_aapair): only for what 0.6.9 was made for: ramp (7), exit (8), fork (9), merge (10). Some phones tell the next name change and the next real maneuver by turns, each one as
     * "the first step" for 2 s; with everything passing here Leafia's own choice (LeafiaTurn: after two changes in 10 s only one of them, a real maneuver before 0 / 2 / 14) never began, and the
     * arrow went to and fro: 10 to 18 times an hour since 0.6.9, 0.6 to 2 before; now 1.1 to 1.3 in the replay of 21 h. No ramp, exit, fork or merge is suppressed there; 4 of 8,171 messages of
     * other turns are, for 2 to 4 s, 728 m and more before the turn.
     */
    public static boolean aaIsCurrentMain(int ev, int side) {
        try {
            if ((ev < 7 || ev > 10) && !pairOff()) return false;
            synchronized (STEP_LOCK) {
                if (mainStep0 <= 0 || mainStepAt < 0 || Trig.now() - mainStepAt > MAIN_STEP_FRESH_MS) return false;
                return aaMainMatches(mainStep0, mainStepOrig, ev, side, stepOff, stepN36);
            }
        } catch (Throwable x) {
            return false;
        }
    }

    /** LeafiaNavBridge.invalidate hook: clears cached 0x8006 main slot so an invalidated stream never lingers. */
    public static void aaStepClear() {
        try {
            synchronized (STEP_LOCK) {
                mainStep0 = -1;
                mainStepOrig = -1;
                mainStepAt = -1L;
            }
        } catch (Throwable ignored) {
        }
    }

    /** LeafiaTurn.decide / LeafiaTurn.in hook: decode LeafiaTurn.sig(ev, side) = 0x7e000000 | (ev << 8) | side and check currentMain. */
    public static boolean aaIsCurrentMainSig(int sig) {
        if ((sig & 0xff000000) != 0x7e000000) return false;
        return aaIsCurrentMain((sig >> 8) & 0xff, sig & 0xff);
    }

    /**
     * 0.6.9: LeafiaNavBridge.turnPassed() hook right after LeafiaNavBridge.nativeMatches(step0.type(), event, side).
     * Arms semanticReady/semanticSlot for both step-0 dual matches (e.g. ON_RAMP_SLIGHT 13/14 -> ev=7, OFF_RAMP_SLIGHT 21/22 -> ev=8)
     * and steps=[2, X] + ev(X) (why=t2n), so subsequent legacy distances are never dropped.
     */
    public static boolean aaTurnMatches(Object snap, int event, int side, boolean origMatch) {
        if (origMatch) return true;
        try {
            com.leafia.kr.LeafiaNav.Snapshot s = (com.leafia.kr.LeafiaNav.Snapshot) snap;
            if (s == null || !s.fresh) return false;
            java.util.List<?> l = s.steps;
            int n = l == null ? 0 : l.size();
            if (n < 1) return false;
            int t0 = ((com.leafia.kr.LeafiaNav.Step) l.get(0)).type();
            int orig;
            boolean off, n36;
            synchronized (STEP_LOCK) {
                off = stepOff;
                n36 = stepN36;
                orig = lastOrig;
            }
            if (off) return false;
            if (!(t0 == 36 && n36) && nativeMatchesStep(t0, event, side)) return true;
            if (t0 != 2 || n < 2 || orig <= 0 || orig >= n) return false;
            int tOrig = ((com.leafia.kr.LeafiaNav.Step) l.get(orig)).type();
            if (tOrig == 36 && n36) return false;
            return nativeMatchesStep(tOrig, event, side);
        } catch (Throwable x) {
            return false;
        }
    }

    /** Snapshot.primaryIndex() of the HKMC_GPM build: Leafia's answer orig, ours back. Any failure: orig. */
    public static int aaPrimary(Object snap, int orig) {
        try {
            com.leafia.kr.LeafiaNav.Snapshot s = (com.leafia.kr.LeafiaNav.Snapshot) snap;
            boolean fresh = s.fresh;
            java.util.List<?> l = s.steps;
            int n = l == null ? 0 : l.size();
            int[] types = new int[Math.min(n, 4)];
            for (int i = 0; i < types.length; i++) types[i] = ((com.leafia.kr.LeafiaNav.Step) l.get(i)).type();
            int origStepType = (fresh && n > 0 && types[0] == 2 && orig > 0 && orig < n)
                    ? ((com.leafia.kr.LeafiaNav.Step) l.get(orig)).type() : -1;
            int cur = s.currentDistance;
            String line = null;
            int p;
            synchronized (STEP_LOCK) {
                if (!stepRead) {
                    stepRead = true;
                    stepOff = "1".equals(prop(P_STEP_OFF));
                    stepN36 = "1".equals(prop(P_STEP_N36));
                    blankOff = "1".equals(prop(P_BLANK_OFF));
                    blankMs = blankWait(prop(P_BLANK_MS));
                    nostepNear = parseNostepNear(prop(P_TURN_CFG));
                }
                long nowStep = Trig.now();
                int ev = lastEv >= 0 && nowStep - lastEvAt <= EV_FRESH_MS ? lastEv : -1;
                p = aaPick(orig, fresh, types, origStepType, stepOff, stepN36, ev, lastSide);
                lastOrig = orig;
                lastP = p;
                long prevAsk = lastAskAt;   // next batch (review): a hold that was not asked about for STEP_FRESH_MS is not one hold (Leafia lets events pass without asking)
                lastAskAt = nowStep;
                lastCur = fresh && n > 0 ? cur : -1;
                if (fresh && n > 0) {
                    fpNew = true;
                    mainStep0 = types[0];
                    mainStepOrig = origStepType;
                    mainStepAt = nowStep;
                } else {
                    mainStep0 = -1;
                    mainStepOrig = -1;
                    mainStepAt = -1L;
                }
                StringBuilder t = new StringBuilder();
                for (int i = 0; i < types.length; i++) t.append(i == 0 ? "" : ",").append(Math.max(0, Math.min(99, types[i])));
                String why = stepWhy(orig, p, fresh, types, stepOff, stepN36, ev);
                long after = -1L;   // how long the hold lasted when it ends (the field's gap between the step state and what opens it: the blank's wait is tuned from it)
                int activeType = orig == 0 ? types[0] : (p == 0 ? origStepType : -1);
                if (fresh && n > 0 && activeType > 0 && activeType != 1 && activeType != 2 && activeType != 36) lastRealStepAt = nowStep;
                boolean held = fresh && n > 0 && p != 0;
                if (held) {
                    if (nmSince < 0 || prevAsk < 0 || nowStep - prevAsk > STEP_FRESH_MS) nmSince = nowStep;
                    nmStep = types[0];
                } else {
                    if (nmSince >= 0) after = Math.max(0L, nowStep - nmSince);
                    nmSince = -1L;
                    nmStep = -1;
                }
                String k = t + "/" + orig + "/" + p + "/" + why;
                if (!k.equals(stepKey)) {
                    stepKey = k;
                    long now = Trig.now();
                    if (now - stepWindow >= LOG_WINDOW_MS) { stepWindow = now; stepLogs = 0; }
                    if (stepLogs < STEP_LOGS_MAX) {
                        stepLogs++;
                        line = "EVT aastep proj=aa n=" + n + " t=" + (t.length() > 0 ? t : "-") + " orig=" + orig + " p=" + p + " why=" + why + (after >= 0 ? " after=" + after : "");
                    }
                }
            }
            if (line != null) {
                try { line(line); } catch (Throwable x) { /* a line that cannot be written never changes the answer */ }
            }
            return p;
        } catch (Throwable x) {
            return orig;
        }
    }

    /** the stock onNextTurn (before Leafia's bridge): event, side and the two other numbers; counts only, never decides */
    public static void aaSeenTurn(int side, int event, int a, int b) {
        try {
            String l = null;
            synchronized (STEP_LOCK) {
                if (event < 0 || event >= 0x20) return;   // Leafia's own kinds (destination, the "S"/"P" mark, lanes, the new-format pieces)
                long now = Trig.now();
                int key = event * 16 + side;
                boolean replay = leafiaReplay() || key == seenKey && a == seenA && b == seenB && seenAt >= 0 && now - seenAt >= 0 && now - seenAt < REPLAY_MS;
                seenKey = key; seenA = a; seenB = b; seenAt = now;
                if (!replay) {
                    if (event == 2) sE2++; else if (event == 14) sE14++; else sTurn++;
                    gate();
                }
                lastEv = event;   // the legacy turn event Leafia's gate is about to judge (this call runs right before it, on the same thread)
                lastSide = side;
                lastEvAt = now;
                if (replay) return;
                if (key == gapKey && gapAt >= 0 && now - gapAt > 0 && now - gapAt < 60000L) GAP[nGap++ % FP_GAPS] = (int) (now - gapAt);
                gapKey = key;
                gapAt = now;
                l = stepTick();
            }
            if (l != null) line(l);
        } catch (Throwable x) {
            // counting only
        }
    }

    /** the stock onNextTurnDistance (before Leafia's bridge): metres, the shown distance x 1000, its unit; counts only */
    public static void aaSeenDist(int meters, int shownE3, int unit) {
        try {
            String l = null, f = null;
            synchronized (STEP_LOCK) {
                sD++;
                gate();
                if (lastEv >= 0) lastEvAt = Trig.now();   // a distance of the same maneuver keeps its legacy turn event current (the phone resends the distance more often than the turn)
                if (lastCur >= 0 && Trig.now() - lastAskAt <= STEP_FRESH_MS && meters >= 0) GAPD[nGapd++ % FP_GAPS] = meters - lastCur;
                if (meters >= 1000 && meters <= 10000) {
                    fpN++;
                    if (unit == 2) fpU2++; else if (unit == 3) fpU3++; else fpUo++;
                }
                if (!fpDone && fpN >= FP_AFTER) { fpDone = true; f = fpLine(); }
                l = stepTick();
            }
            if (f != null) line(f);
            if (l != null) line(l);
            EffectCheck.aaIn(meters, unit);
        } catch (Throwable x) {
            // counting only
        }
    }

    /** next batch: how long Leafia has held the legacy events (ms; see nmSince), -1 when it does not; Release asks once a second. Never decides anything itself. */
    static long aaHeldMs() {
        long s = aaHeldSince();
        return s < 0 ? -1L : Math.max(0L, Trig.now() - s);
    }

    /** next batch (review before the lock): since when the hold runs, -1 when there is none NOW: Leafia asks primaryIndex() only while its suppression lasts (2 s after a
     *  new-format commit); when it was not asked for STEP_FRESH_MS it lets the legacy events through without asking, so an old answer says nothing about now */
    static long aaHeldSince() {
        synchronized (STEP_LOCK) {
            if (nmSince < 0 || lastAskAt < 0 || Trig.now() - lastAskAt > STEP_FRESH_MS) return -1L;
            return nmSince;
        }
    }

    /** next batch: the wait before the blank (ms), read with the step switches once per guidance */
    static long aaBlankMs() {
        synchronized (STEP_LOCK) {
            return blankMs;
        }
    }

    /** 0.8.4: near-distance ceiling (m) for Release.nostep(), read from hud_turn_cfg (6th field) once per guidance; default Release.NOSTEP_NEAR (50). */
    static int aaNostepNear() {
        synchronized (STEP_LOCK) {
            if (!stepRead) {
                nostepNear = parseNostepNear(prop(P_TURN_CFG));
            }
            return nostepNear;
        }
    }

    /** 0.6.9: effective nostep wait (ms): extends to T2_BLIP_BLANK_MS (3.5 s) when t=2 briefly interleaves during an active real turn (Naver Map AA 2 s t=2 blip) so forks/turns are not blanked prematurely. */
    static long aaHoldWaitMs() {
        synchronized (STEP_LOCK) {
            long now = Trig.now();
            boolean realEv = lastEv > 0 && lastEv != 2 && lastEv != 14 && lastEvAt >= 0 && now - lastEvAt <= EV_FRESH_MS;
            boolean recentRealStep = lastRealStepAt >= 0 && now - lastRealStepAt <= T2_BLIP_WINDOW_MS;
            if (nmStep == 2 && realEv && recentRealStep) return Math.max(blankMs, T2_BLIP_BLANK_MS);
            return blankMs;
        }
    }

    /** the property's value: digits only, 0..BLANK_MS_MAX; anything else (empty, a sign, letters, too long) is the default */
    static long blankWait(String v) {
        if (v == null || v.length() == 0 || v.length() > 5) return BLANK_MS_DEFAULT;
        for (int i = 0; i < v.length(); i++) if (v.charAt(i) < '0' || v.charAt(i) > '9') return BLANK_MS_DEFAULT;
        long x = Long.parseLong(v);
        return x <= BLANK_MS_MAX ? x : BLANK_MS_DEFAULT;
    }

    /** next batch: the blank switch (server flag hud_aablank=0 -> persist.gen5w.hud.aablank.off=1), read with the step switches once per guidance */
    static boolean aaBlankOff() {
        synchronized (STEP_LOCK) {
            return blankOff;
        }
    }

    /** opened / held, near: our last answer while it is fresh */
    private static void gate() {
        if (lastAskAt < 0 || Trig.now() - lastAskAt > STEP_FRESH_MS || lastOrig == 0) return;
        if (lastP == 0) sOpened++; else sHeld++;
    }

    private static String stepTick() {
        sN++;
        return sN % STEP_SUM_EVERY == 0 ? stepSum() : null;
    }

    private static String stepSum() {
        if (sN == 0) return null;
        String s = "EVT aastep-sum proj=aa n=" + sN + " e2=" + sE2 + " e14=" + sE14 + " turn=" + sTurn + " d=" + sD + " opened=" + sOpened + " held=" + sHeld
                + " gapd=" + median(GAPD, nGapd);
        sN = 0; sE2 = 0; sE14 = 0; sTurn = 0; sD = 0; sOpened = 0; sHeld = 0; nGapd = 0;
        return s;
    }

    private static String fpLine() {
        return "EVT aafp proj=aa api=" + (fpNew ? "N" : "L") + " n=" + fpN + " u2=" + fpU2 + " u3=" + fpU3 + " uo=" + fpUo + " gap=" + median(GAP, nGap);
    }

    /** the median of the last (up to FP_GAPS) values, -1 when none */
    static int median(int[] a, int n) {
        int k = Math.min(n, a.length);
        if (k == 0) return -1;
        int[] c = new int[k];
        System.arraycopy(a, 0, c, 0, k);
        java.util.Arrays.sort(c);
        return c[k / 2];
    }

    /** Android Auto's guidance ended: the sums, the fingerprint when not written yet, and the switches are read again at the next guidance */
    static void aaStepEnd() {
        try {
            String s, f = null;
            synchronized (STEP_LOCK) {
                s = stepSum();
                if (!fpDone && fpN > 0) f = fpLine();
                stepRead = false; lfRead = false;
                stepKey = "";
                nmSince = -1L;
                nmStep = -1;
                lastRealStepAt = -1L;
                lastEv = -1;
                lastSide = -1;
                lastEvAt = -1L;
                seenKey = Integer.MIN_VALUE;
                seenAt = -1L;
                lastOrig = -1;
                lastP = -1;
                mainStep0 = -1;
                mainStepOrig = -1;
                mainStepAt = -1L;
                lastAskAt = -1L;
                lastCur = -1;
                fpN = 0; fpU2 = 0; fpU3 = 0; fpUo = 0; nGap = 0; gapKey = Integer.MIN_VALUE; gapAt = -1L; fpDone = false; fpNew = false;
            }
            if (f != null) line(f);
            if (s != null) line(s);
        } catch (Throwable x) {
            // never worth a failure
        }
    }

    private static String prop(String k) {
        try {
            return String.valueOf(Trig.env.prop(k)).trim();
        } catch (Throwable x) {
            return "";
        }
    }

    /**
     * Single-owner guard for AA {@code updateRemainDis} (Issue #83 / PROCESS-FLOWS 6y.9):
     * true ONLY when stock lanes are enabled ({@code persist.gen5w.hud.slanes.on=1}) AND
     * {@code StockLaneDist} is ON (default; off when {@code persist.gen5w.hud.ldist.off=1}).
     * When true, GPM's {@code LeafiaGuide.flushLabel} suppresses {@code remain=off} ONLY while
     * AA is live with no phone lanes ({@code live==1 && !shown && !richBlocked && !pendingSet});
     * phone's own lanes, {@code claim()}, {@code richClaim()}, {@code end0()}, and CarPlay are untouched.
     */
    public static boolean aaRemainOwnedByNavi() {
        return "1".equals(prop("persist.gen5w.hud.slanes.on")) && !"1".equals(prop("persist.gen5w.hud.ldist.off"));
    }

    /** tests: forget everything */
    static synchronized void reset() {
        aaReset();
        aaStepEnd();
        synchronized (STEP_LOCK) { stepLogs = 0; stepWindow = 0; }
        seqC = 0;
        nRej = 0;
        nLate = 0;
        nPass = 0;
        nWait = 0;
        mgrRef = null;
        noSpeedLogged = false;
        clRaw = null;
        clText = null;
        hudLast = null;
        hudState = "none";
        open = false;
        lastKey = "";
        dumpLast = "";
        logs = 0;
        rejLogs = 0;
        logWindow = 0;
        rejWindow = 0;
        fM = -1;
        fMSet = false;
        EffectCheck.reset();
        for (int[] c : CNT) for (int i = 0; i < c.length; i++) c[i] = 0;
    }
}

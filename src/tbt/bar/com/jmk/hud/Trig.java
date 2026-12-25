package com.jmk.hud;

import android.util.Log;

import java.util.HashMap;
import java.util.HashSet;

/**
 * jmk-autoplay-hud 0.3.8 (AGPL-3.0, as this package; JMK's own code). The capture triggers: when the guidance on the cluster looks wrong, ONE plain log line
 * "EVT trigger code=<reason> proj=<cp|aa|-> age=<s> ..." per episode. This add-on's settings service counts the lines, applies the daily caps and writes the
 * capture report. The line has no route text: a reason code, seconds, km/h, metres, an index or a type number.
 *
 * Reasons (default thresholds; each is tunable through the system property persist.gen5w.hud.tr.<reason without "-">.<name>, written by the settings service,
 * and each can be switched off with persist.gen5w.hud.tr.<reason>.off=1):
 *   frozen      the raw distance and the maneuver unchanged for s=30 while the speed is at least kmh=30, the maneuver within m=3000 (a far one is updated slowly)
 *   stuck-near  the last distance at most m=30 and nothing new for s=12 while the speed is at least kmh=15 (a passed maneuver the phone does not replace)
 *   jump        the same maneuver with the distance up by more than m=500 from a last distance above last=50 m (0.3.10; a rise from less is the next maneuver of the same kind), or the CarPlay maneuver index going backwards
 *   step        (0.3.10 as "reuse"; renamed 0.3.20) CarPlay: the distance up by more than m=500 from a last distance of 50 m or less with the SAME maneuver index: the passed maneuver is replaced by the next one (the normal step; 0.3.20 data: the phone does not reuse the index, the new index and the new distance arrive in two updates)
 *   type-unknown a maneuver type or event that has no token (the raw number is in the line), once per number and run
 *   end-moving  the guidance ended without the session ending (5 s), at speed of at least kmh=15, not after an arrival or within 100 m of the maneuver
 *   flicker     the guidance starting n=4 times within s=60
 *   drop-moving the projection session ended during a guidance (10 s) at speed of at least kmh=15
 *   lane-hold   a lane message of a later maneuver than the current one (the shape the slot l of the local JMK service names; the hold of the display is separate: slot l, only observed unless it says on)
 *   lane-grey   lanes drawn with no lane good or preferred while the maneuver is near
 *   lane-flip   the lane picture changing n=6 times within s=20
 *   hook-error  a Throwable caught in one of our hooks (the site's name, once per site and run)
 * The speed is read through {@link SpeedWindow#kmh} (the head unit's own service, once a second while guiding). A reading that is missing counts as "not moving": no
 * trigger that needs the speed fires. Every call is inside try / catch Throwable: a failure here never touches the display.
 */
final class Trig {
    private static final String TAG = "JMKHUD";
    static final int FROZEN_S = 30, FROZEN_KMH = 30, FROZEN_M = 3000, STUCK_M = 30, STUCK_S = 12, STUCK_KMH = 15, JUMP_M = 500, JUMP_LAST_M = 50, FLICKER_N = 4, FLICKER_S = 60,
            END_KMH = 15, DROP_KMH = 15, FLIP_N = 6, FLIP_S = 20, REARM_S = 60, END_WAIT_S = 5, DROP_LIVE_S = 10;

    /** the clock and the sources (the JVM tests put their own) */
    static long clock = -1L;
    static StringBuilder sink;

    interface Env {
        /** km/h, or a negative number when there is no reading */
        int kmh();

        String prop(String key);
    }

    static Env env = new Env() {
        public int kmh() { return SpeedWindow.kmh(); }

        public String prop(String key) { return SpeedWindow.prop(key); }
    };

    static long now() {
        return clock >= 0 ? clock : SpeedWindow.now();
    }

    // ------------------------------------------------------------------------------------------------ state
    private static boolean live;
    private static String proj = "-", kind = "none";
    private static int lastRaw = -1, lastKey = -1, lastIdx = -1;
    private static long changeAt, lastUpd, since30 = -1, since15 = -1;
    private static boolean frozenFired, stuckFired;
    private static final long[] starts = new long[8];
    private static int nStarts;
    private static long flickerAt = -1;
    private static long endAt = -1, sessionAt = -1;
    private static int endRaw = -1;
    private static String endKind = "none";
    private static boolean endPending;
    private static final HashSet<String> typesSeen = new HashSet<String>();
    private static final HashSet<String> sitesSeen = new HashSet<String>();
    private static long holdAt = -1, greyAt = -1;
    private static final long[] flips = new long[8];
    private static int nFlips;
    private static long flipAt = -1;
    private static int lastLaneSig = Integer.MIN_VALUE;
    private static final HashMap<String, Integer> cache = new HashMap<String, Integer>();
    private static long cacheAt = -100000L;

    private Trig() { }

    // ------------------------------------------------------------------------------------------------ the tunables
    /** Android 4.4 refuses a property name of 32 characters or more (PROP_NAME_MAX): the codes whose full name would be too long use these short forms in the name (the trigger names in the log are unchanged) */
    private static final String[][] SHORT = { {"dropmoving", "dmove"}, {"stucknear", "snear"}, {"endmoving", "emove"} };

    /** audit D-08: the same for the off switch alone, whose name is too long for these: they had none (a name of 32 or more could never be set, so there is no old one to clear) */
    private static final String[][] SHORT_OFF = { {"flicker", "flick"}, {"lanehold", "lhold"}, {"lanegrey", "lgrey"}, {"laneflip", "lflip"}, {"hookerror", "hook"}, {"typeunknown", "utype"} };

    static String key(String code, String name) {
        String c = code.replace("-", "");
        if ("off".equals(name)) for (int i = 0; i < SHORT_OFF.length; i++) if (SHORT_OFF[i][0].equals(c)) { c = SHORT_OFF[i][1]; break; }
        for (int i = 0; i < SHORT.length; i++) if (SHORT[i][0].equals(c)) { c = SHORT[i][1]; break; }
        return "persist.gen5w.hud.tr." + c + "." + name;
    }

    static synchronized int num(String code, String name, int def, int min, int max) {
        try {
            long t = now();
            if (t - cacheAt >= 3000L) { cache.clear(); cacheAt = t; }
            String k = key(code, name);
            Integer c = cache.get(k);
            if (c != null) return c.intValue();
            String s = env.prop(k);
            int v = def;
            if (s != null && s.length() > 0 && s.length() <= 6) {
                try { int p = Integer.parseInt(s.trim()); if (p >= min && p <= max) v = p; } catch (NumberFormatException e) { v = def; }
            }
            cache.put(k, Integer.valueOf(v));
            return v;
        } catch (Throwable x) {
            return def;
        }
    }

    private static boolean off(String code) {
        return num(code, "off", 0, 0, 1) == 1;
    }

    /**
     * 0.3.10: the far-maneuver rule of the lane hold: the route update HAS given a lane index in this session (cur >= 0 means item 16 was received: -1 is "never"), that index is the
     * slot l's cur (the route has no lane guidance for the current maneuver) and the lane message is for a maneuver at or above the slot's index floor. Lanes for a far maneuver while the
     * car is on a straight leg. The first maneuver and idx = cur + 1 (lanes for the next maneuver) stay. An app that never sends item 16 (cur = -1) keeps its lanes. Without slot l, or
     * with the rule off in it: nothing is held.
     */
    static boolean holdFar(int idx, int cur) {
        try {
            Vals.L l = Vals.l();
            return l != null && l.far && cur == l.farCur && idx >= l.farIdx;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 0.3.22: the lead of the lane hold in ms (slot l's eighth field, the wait when it is not given); 0 without slot l */
    static int laneLead() {
        try {
            Vals.L l = Vals.l();
            return l == null ? 0 : l.lead;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** the lane hold of the display is on (slot l); without the slot the hold is only observed (not at all) */
    static boolean laneHoldOn() {
        Vals.L l = Vals.l();
        return l != null && l.hold;
    }

    // ------------------------------------------------------------------------------------------------ the line
    private static void fire(String code, String p, long age, String extra) {
        try {
            if (off(code)) return;
            int v = -1;
            try { v = env.kmh(); } catch (Throwable x) { v = -1; }
            String s = "EVT trigger code=" + code + " proj=" + (p == null || p.length() == 0 ? "-" : p) + " age=" + Math.max(0, Math.min(age, 999999L)) + (v >= 0 ? " kmh=" + v : "") + (extra == null ? "" : " " + extra)
                    + " seq=" + EvtLine.next() + " pid=" + android.os.Process.myPid();
            if (sink != null) sink.append(s).append('\n'); else Log.i(TAG, s);
        } catch (Throwable x) {
            // never worth a failure
        }
    }

    private static int speed() {
        try { return env.kmh(); } catch (Throwable x) { return -1; }
    }

    // ------------------------------------------------------------------------------------------------ the maneuver
    /**
     * One update of the maneuver from the phone (Guide.note's caller): the projection, the token, the raw metres (before the near window), a number that tells the
     * maneuver apart (Android Auto: event and side; CarPlay: the type), the CarPlay maneuver index (-1 none) and the raw type or event (for typeunknown, -1 none).
     */
    static synchronized void update(String p, String k, int raw, int key, int idx, int rawType) {
        try {
            long t = now();
            boolean first = !live || !p.equals(proj);
            if (first) {
                live = true;
                Vals.guidance();   // 0.3.17: a guidance starts: the values of the local JMK service are read once
                recordStart(t);
                lastRaw = -1;
                lastKey = -1;
                lastIdx = -1;
                changeAt = t;
                frozenFired = false;
                stuckFired = false;
                since30 = -1;
                since15 = -1;
            } else {
                int jm = num("jump", "m", JUMP_M, 50, 20000);
                boolean back = idx >= 0 && lastIdx >= 0 && idx < lastIdx;
                boolean up = raw >= 0 && lastRaw >= 0 && key == lastKey && (idx < 0 || idx == lastIdx) && raw > lastRaw + jm;
                // 0.3.10 (36 of 44 jump lines had last <= 50 m): a rise from a few metres is the passed maneuver being replaced by the next one of the same
                // kind, not a jump: no line. Only a rise from a longer distance is a jump. On CarPlay a small last with the SAME index is the phone reusing the maneuver index for the
                // next maneuver (the display then shows the new distance with the old maneuver): its own reason "step" (0.3.10 to 0.3.19: "reuse").
                int jl = num("jump", "last", JUMP_LAST_M, 0, 20000);
                boolean small = lastRaw <= jl;
                String extra = "m=" + raw + " last=" + lastRaw + (idx >= 0 ? " idx=" + idx + " was=" + lastIdx : "");
                if (back || (up && !small)) fire("jump", p, (t - changeAt) / 1000L, extra);
                else if (up && idx >= 0) fire("step", p, (t - changeAt) / 1000L, extra);
            }
            proj = p;
            kind = k;
            lastUpd = t;
            boolean newDist = first || raw != lastRaw || key != lastKey || idx != lastIdx;
            if (newDist) {
                changeAt = t;
                frozenFired = false;
                stuckFired = false;
            }
            try { Release.update(p, raw, newDist); } catch (Throwable x) { /* no Release in this build */ }
            lastRaw = raw;
            lastKey = key;
            lastIdx = idx;
            if ("none".equals(k) && rawType >= 0 && !("aa".equals(p) && (rawType == 1 || rawType == 2))) {   // 0.3.13: Android Auto events 1 and 2 (depart, name change) are not maneuvers
                String id = p + rawType;
                if (typesSeen.size() < 32 && typesSeen.add(id)) fire("type-unknown", p, 0, "type=" + rawType);
            }
        } catch (Throwable x) {
            // never worth a failure
        }
    }

    private static void recordStart(long t) {
        int n = num("flicker", "n", FLICKER_N, 2, 8), w = num("flicker", "s", FLICKER_S, 10, 600);
        if (nStarts >= starts.length) { System.arraycopy(starts, 1, starts, 0, starts.length - 1); nStarts = starts.length - 1; }
        starts[nStarts++] = t;
        int c = 0;
        for (int i = 0; i < nStarts; i++) if (t - starts[i] <= w * 1000L) c++;
        if (c >= n && (flickerAt < 0 || t - flickerAt > REARM_S * 1000L)) {
            flickerAt = t;
            fire("flicker", proj, w, "n=" + c);
        }
    }

    /** the 5 s beat of Guide while a guidance is live: the triggers that need time */
    static synchronized void tick() {
        try {
            if (!live) return;
            long t = now();
            int v = speed();
            int fk = num("frozen", "kmh", FROZEN_KMH, 1, 200), sk = num("stuck-near", "kmh", STUCK_KMH, 1, 200);
            if (v >= fk) { if (since30 < 0) since30 = t; } else since30 = -1;
            if (v >= sk) { if (since15 < 0) since15 = t; } else since15 = -1;
            if (lastRaw < 0) return;
            int sm = num("stuck-near", "m", STUCK_M, 1, 1000), ss = num("stuck-near", "s", STUCK_S, 2, 600);
            int fm = num("frozen", "m", FROZEN_M, 100, 50000), fs = num("frozen", "s", FROZEN_S, 5, 3600);
            if (!stuckFired && lastRaw <= sm && since15 >= 0 && t - Math.max(changeAt, since15) >= ss * 1000L) {
                stuckFired = true;
                frozenFired = true;
                fire("stuck-near", proj, (t - changeAt) / 1000L, "m=" + lastRaw);
            } else if (!frozenFired && lastRaw <= fm && since30 >= 0 && t - Math.max(changeAt, since30) >= fs * 1000L) {
                frozenFired = true;
                fire("frozen", proj, (t - changeAt) / 1000L, "m=" + lastRaw);
            }
        } catch (Throwable x) {
            // never worth a failure
        }
    }

    // ------------------------------------------------------------------------------------------------ the ends
    /** the guidance ended (Guide.end): a moving car with no session end behind it is endmoving, decided {@link #END_WAIT_S} s later by {@link #endCheck} */
    static synchronized void ended() {
        try {
            if (!live) return;
            long t = now();
            live = false;
            try { Release.end(); } catch (Throwable x) { /* no Release in this build */ }
            endAt = t;
            endRaw = lastRaw;
            endKind = kind;
            endPending = true;
            if (clock < 0) startEndWatch();
        } catch (Throwable x) {
            // never worth a failure
        }
    }

    /** the projection session ended (before the guidance end that goes with it): dropmoving when a guidance was live, the speed up */
    static synchronized void sessionEnd() {
        try {
            long t = now();
            sessionAt = t;
            if (live || (lastUpd > 0 && t - lastUpd <= num("drop-moving", "live", DROP_LIVE_S, 1, 120) * 1000L)) {
                int v = speed();
                if (v >= num("drop-moving", "kmh", DROP_KMH, 1, 200)) fire("drop-moving", proj, (t - lastUpd) / 1000L, null);
            }
        } catch (Throwable x) {
            // never worth a failure
        }
    }

    /** the check of an end {@link #END_WAIT_S} s later (tests call it with their clock) */
    static synchronized void endCheck() {
        try {
            if (!endPending) return;
            endPending = false;
            long t = now();
            if (live) return;   // the guidance came back: not an end
            if (sessionAt >= 0 && Math.abs(sessionAt - endAt) <= END_WAIT_S * 1000L) return;   // the session ended with it
            if ("arrive".equals(endKind) || (endRaw >= 0 && endRaw < 100)) return;
            int v = speed();
            if (v >= num("end-moving", "kmh", END_KMH, 1, 200)) fire("end-moving", proj, (t - endAt) / 1000L, "kind=" + endKind + (endRaw >= 0 ? " m=" + endRaw : ""));
        } catch (Throwable x) {
            // never worth a failure
        }
    }

    private static void startEndWatch() {
        Thread th = new Thread(new Runnable() {
            public void run() {
                try {
                    Thread.sleep(END_WAIT_S * 1000L);
                    endCheck();
                } catch (Throwable x) {
                    // nothing
                }
            }
        }, "jmk-trig");
        th.setDaemon(true);
        th.start();
    }

    // ------------------------------------------------------------------------------------------------ the lanes (CarPlay)
    /** a lane message whose index is not the current maneuver's (observed; the display is held only with the switch): one line per episode */
    static synchronized void laneHold(int idx, int cur) {
        try {
            Vals.L l = Vals.l();
            if (l == null || cur != l.farCur || idx < l.farIdx) return;   // 0.3.13: only the far shape (the normal pair idx = cur + 1 is not a capture)
            long t = now();
            if (holdAt >= 0 && t - holdAt < REARM_S * 1000L) return;
            holdAt = t;
            fire("lane-hold", "cp", 0, "idx=" + idx + " cur=" + cur);
        } catch (Throwable x) {
            // never worth a failure
        }
    }

    /** the index matched again: the next mismatch is a new episode */
    static synchronized void laneMatch() {
        holdAt = -1;
    }

    /** a lane picture was drawn: allGood = at least one lane good or preferred; the maneuver within the near window (m) */
    static synchronized void lanes(boolean anyGood, int nearWindow, int sig) {
        try {
            long t = now();
            if (anyGood) greyAt = -1;
            else if (lastRaw >= 0 && lastRaw <= nearWindow && (greyAt < 0 || t - greyAt >= REARM_S * 1000L)) {
                greyAt = t;
                fire("lane-grey", "cp", 0, "m=" + lastRaw);
            }
            if (sig != lastLaneSig) {
                lastLaneSig = sig;
                int n = num("lane-flip", "n", FLIP_N, 2, 8), w = num("lane-flip", "s", FLIP_S, 5, 300);
                if (nFlips >= flips.length) { System.arraycopy(flips, 1, flips, 0, flips.length - 1); nFlips = flips.length - 1; }
                flips[nFlips++] = t;
                int c = 0;
                for (int i = 0; i < nFlips; i++) if (t - flips[i] <= w * 1000L) c++;
                if (c >= n && (flipAt < 0 || t - flipAt > REARM_S * 1000L)) {
                    flipAt = t;
                    fire("lane-flip", "cp", w, "n=" + c);
                }
            }
        } catch (Throwable x) {
            // never worth a failure
        }
    }



    /** from RawLanes (by name, through Evt): 1 = a lane message with index a while the maneuver's is b, 2 = the indexes matched, 3 = a lane picture was decoded (a = a number that changes with its content, good = a lane good or preferred) */
    public static void laneEvent(int what, int a, int b, boolean good) {
        if (what == 1) laneHold(a, b);
        else if (what == 2) laneMatch();
        else if (what == 3) lanes(good, Near.window(), a);
        else if (what == 4) curSet(a);
        else if (what == 5) curCount = a >= 0 && a < 65536 ? a : -1;
        else if (what == 6) curShown = a == 0 ? 0 : a > 0 && a < 256 ? 1 : -1;
        else if (what == 7) try { LaneStale.phone(a); } catch (Throwable t) { /* no LaneStale in this build */ }
    }

    // ------------------------------------------------------------------------------------------------ the current lane index (CarPlay)
    private static volatile int curLane = -1, curCount = -1, curShown = -1;

    /** the LaneGuidanceIndex of the current maneuver as the phone's route guidance update gave it (0x5201 item 16; 0.3.9: the maneuver update's item 12 is not used any more), -1 when none came */
    static int curLane() { return curLane; }

    /** 0.3.9: 1 = the lane guidance count (0x5201 item 17), 2 = lane guidance shown (item 18, 0 / 1); -1 when none came */
    static int curInfo(int which) { return which == 1 ? curCount : which == 2 ? curShown : curLane; }

    static void curReset() { curLane = -1; curCount = -1; curShown = -1; try { LaneStale.reset(); } catch (Throwable t) { /* no LaneStale in this build */ } }

    /** RawLanes.cur (the hook in the DiPO route guidance and maneuver analyzers) found the item: the current maneuver's lane index */
    static void curSet(int v) { if (v >= 0 && v < 65536) curLane = v; }

    // ------------------------------------------------------------------------------------------------ the errors
    /** a Throwable caught in one of our hooks: the site (a plain word) once per run */
    static void err(String site, Throwable t) {
        try {
            synchronized (Trig.class) {
                if (site == null || !site.matches("[a-z0-9-]{1,24}") || sitesSeen.size() >= 32 || !sitesSeen.add(site)) return;
            }
            String c = t == null ? "-" : t.getClass().getSimpleName();
            if (c.length() == 0 || !c.matches("[A-Za-z0-9_]{1,40}")) c = "x";
            fire("hook-error", proj, 0, "site=" + site + " cls=" + c);
        } catch (Throwable x) {
            // never worth a failure
        }
    }

    /** tests: forget everything */
    static synchronized void reset() {
        live = false;
        proj = "-";
        try { Release.forget(); } catch (Throwable x) { /* no Release in this build */ }
        kind = "none";
        lastRaw = -1;
        lastKey = -1;
        lastIdx = -1;
        changeAt = 0;
        lastUpd = 0;
        since30 = -1;
        since15 = -1;
        frozenFired = false;
        stuckFired = false;
        nStarts = 0;
        flickerAt = -1;
        endAt = -1;
        sessionAt = -1;
        endPending = false;
        typesSeen.clear();
        sitesSeen.clear();
        holdAt = -1;
        greyAt = -1;
        nFlips = 0;
        flipAt = -1;
        lastLaneSig = Integer.MIN_VALUE;
        cache.clear();
        cacheAt = -100000L;
        curLane = -1; curCount = -1; curShown = -1;
    }
}

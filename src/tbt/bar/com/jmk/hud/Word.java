package com.jmk.hud;

import android.util.Log;

import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud 0.3.9 (AGPL-3.0, as this package; JMK's own code). Two small things on the road-name line of the cluster's turn-by-turn:
 *
 *  1. The maneuver word (a setting, persist.gen5w.hud.word.on = 1; default 0 = nothing changes): a Korean word in front of the road name so a gentle bend and a
 *     real turn can be told apart (GitHub #15: a 45 degree arrow for an underpass or overpass entry looks like a left turn). The word follows the PICTURE the cluster gets:
 *       a slight turn (CarPlay 49 / 50, Android Auto event 3), keep left / right (13 / 14) and a left / right (1 / 2) whose exit angle is 67 degrees or less  -> "좌측 방향" / "우측 방향"
 *       a left / right at an angle above 67 degrees or without an angle (1 / 2), end of the road (20 / 21), sharp (47 / 48, Android Auto event 5), Android Auto event 4 -> "좌회전" / "우회전"
 *     (sharp turns are 좌회전 / 우회전 on purpose: Korean drivers do not say 급좌회전). Everything else (roundabout, ramp, fork, u-turn, straight, arrival, a turn with no side) gets no word.
 *     The word and the road name are joined by one space; a name that would not fit (more than 39 characters in all, the cluster's own list text limit) keeps its form as the phone sent it.
 *     The road name itself is never cut or changed.
 *  2. The description counter (always on, numbers only): the phone's own maneuver description (iAP2 ManeuverDescription, which the stock code reads and only logs) is checked LOCALLY for the
 *     words 지하차도 / 고가 / 터널; one line "EVT cp-desc kind=<underpass|overpass|tunnel|none> type=<n> angle=<none|n> seq pid" per change of (kind, type, angle step) goes to the
 *     counting service. The text is not logged, not stored, not sent: only the class of it.
 *
 * Called from the patched apps (smali, src/tbt/word.py): the DiPO bridge build's cluster road-name site (Word.cp, with the stock arguments of the update, so the facts are
 * those of the same message the picture is made from) and its description parser (Word.desc); the HKMC_GPM build's updateTPCrossroadName (Word.aa, with the manager's own event and side).
 * Every call is inside try / catch Throwable and returns the name as it came on a failure: a failure here never touches the display.
 */
public final class Word {
    private static final String TAG = "JMKHUD";
    static final String PROP_ON = "persist.gen5w.hud.word.on";
    static final int MAX_CHARS = 39;

    /** the facts of a CarPlay maneuver: {type, driving side, junction, exit angle, angle known (0 / 1), route state, metres} (LeafiaCpStandard.facts), null when not readable */
    interface Facts {
        int[] get(Object u, Object a, Object b);
    }

    /** the JVM tests put their own */
    static Facts facts = new Facts() {
        private Method m;
        private boolean tried;

        public int[] get(Object u, Object a, Object b) {
            try {
                if (!tried) {
                    tried = true;
                    Method x = Class.forName("com.leafia.kr.LeafiaCpStandard").getDeclaredMethod("facts", Object.class, Object.class, Object.class);
                    x.setAccessible(true);
                    m = x;
                }
                if (m == null) return null;
                Object r = m.invoke(null, u, a, b);
                return r instanceof int[] ? (int[]) r : null;
            } catch (Throwable t) {
                Trig.err("word-facts", t);
                return null;
            }
        }
    };
    static StringBuilder sink;

    private static boolean on;
    private static long onAt = -100000L;
    private static boolean onSeen;
    private static String lastLine = "";
    private static String lastDesc;      // the class of the description of the message being handled (null: none read)
    private static String lastCount = "";

    private Word() { }

    // ------------------------------------------------------------------------------------------------ the switch
    static synchronized boolean on() {
        try {
            long t = Trig.now();
            if (t - onAt >= 3000L) {
                onAt = t;
                String s = Trig.env.prop(PROP_ON);
                boolean v = s != null && s.trim().equals("1");
                if (!onSeen || v != on) {
                    onSeen = true;
                    on = v;
                    log("Word: switch " + (v ? "on" : "off"));
                }
            }
            return on;
        } catch (Throwable x) {
            return false;
        }
    }

    // ------------------------------------------------------------------------------------------------ the words
    static final String DIR_LEFT = "좌측 방향", DIR_RIGHT = "우측 방향", TURN_LEFT = "좌회전", TURN_RIGHT = "우회전";

    /** CarPlay: the word for a maneuver (null: none). exit is the exit angle in degrees (negative is left), read only when known. */
    static String cpWord(int type, int junction, int exit, boolean known) {
        switch (type) {
            case 49: return DIR_LEFT;
            case 50: return DIR_RIGHT;
            case 13: return DIR_LEFT;
            case 14: return DIR_RIGHT;
            case 47: case 20: return TURN_LEFT;
            case 48: case 21: return TURN_RIGHT;
            case 1: case 2: {
                if (junction != 0) return null;     // a roundabout is named by its own types
                boolean left = type == 1;
                if (known && exit != 0) {
                    int a = Math.abs(exit);
                    if (a > 180) a = 360 - a;
                    if (a <= 67) return left ? DIR_LEFT : DIR_RIGHT;
                }
                return left ? TURN_LEFT : TURN_RIGHT;
            }
            default: return null;
        }
    }

    /** Android Auto: the word for NavigationNextTurnEvent event and side (1 left, 2 right); null: none (a turn with no side is none: nothing is guessed) */
    static String aaWord(int event, int side) {
        boolean l = side == 1, r = side == 2;
        if (!l && !r) return null;
        switch (event) {
            case 3: return l ? DIR_LEFT : DIR_RIGHT;
            case 4: case 5: return l ? TURN_LEFT : TURN_RIGHT;
            default: return null;
        }
    }

    /** the word and the name in one line; the name alone when it would not fit */
    static String join(String word, String name) {
        if (word == null) return name;
        if (name == null || name.length() == 0) return word;
        String s = word + " " + name;
        return s.length() <= MAX_CHARS ? s : name;
    }

    private static String slug(String w) {
        if (w == null) return "none";
        return w == DIR_LEFT ? "dir-left" : w == DIR_RIGHT ? "dir-right" : w == TURN_LEFT ? "turn-left" : "turn-right";
    }

    private static void log(String s) {
        try {
            if (sink != null) sink.append(s).append('\n'); else Log.i(TAG, s);
        } catch (Throwable x) {
            // never worth a failure
        }
    }

    // ------------------------------------------------------------------------------------------------ the hooks
    /** DiPO bridge build: the road name of the cluster interface, with the stock update's own arguments (u, key, message). */
    public static String cp(Object u, Object a, Object b, String name) {
        try {
            int[] f = facts.get(u, a, b);
            if (f == null || f.length < 6) {
                lastDesc = null;
                return name;
            }
            countDesc(f);
            if (!on()) return name;
            if (f[5] != Near.ROUTE_SET) return name;
            String w = cpWord(f[0], f[2], f[3], f[4] != 0);
            String out = join(w, name);
            String line = "Word: proj=cp type=" + f[0] + " angle=" + (f[4] != 0 ? String.valueOf(f[3]) : "none") + " word=" + slug(w) + (out == name && w != null ? " fit=no" : "");
            if (!line.equals(lastLine)) {
                lastLine = line;
                log(line);
            }
            return out;
        } catch (Throwable t) {
            Trig.err("word-cp", t);
            return name;
        }
    }

    /** HKMC_GPM build: the road name of the cluster interface, with the manager's own event and side of this step. */
    public static String aa(int event, int side, String name) {
        try {
            if (!on()) return name;
            String w = aaWord(event, side);
            String out = join(w, name);
            String line = "Word: proj=aa event=" + event + " side=" + side + " word=" + slug(w) + (out == name && w != null ? " fit=no" : "");
            if (!line.equals(lastLine)) {
                lastLine = line;
                log(line);
            }
            return out;
        } catch (Throwable t) {
            Trig.err("word-aa", t);
            return name;
        }
    }

    // ------------------------------------------------------------------------------------------------ the description counter
    /** the class of a maneuver description: underpass, overpass, tunnel or none (checked here, nowhere kept) */
    static String descKind(String text) {
        if (text == null) return null;
        if (text.indexOf("지하차도") >= 0) return "underpass";
        if (text.indexOf("고가") >= 0) return "overpass";
        if (text.indexOf("터널") >= 0) return "tunnel";
        return "none";
    }

    /** DiPO bridge build: the stock parser has just read ManeuverDescription of a message (v = its holder, text = the description). */
    public static synchronized void desc(Object v, String text) {
        try {
            lastDesc = descKind(text);
        } catch (Throwable t) {
            lastDesc = null;
        }
    }

    private static void countDesc(int[] f) {
        String k = lastDesc;
        lastDesc = null;
        if (k == null) return;
        int a = 0;
        boolean known = f[4] != 0;
        if (known) {
            a = f[3] % 360;
            if (a > 180) a -= 360;
            if (a < -180) a += 360;
            a = Math.round(a / 15f) * 15;
        }
        String line = "EVT cp-desc kind=" + k + " type=" + f[0] + " angle=" + (known ? String.valueOf(a) : "none");
        if (line.equals(lastCount)) return;
        lastCount = line;
        log(line + " seq=" + EvtLine.next() + " pid=" + android.os.Process.myPid());
    }

    /** a new guidance: forget what was seen */
    static synchronized void reset() {
        lastLine = "";
        lastDesc = null;
        lastCount = "";
        onAt = -100000L;
        onSeen = false;
        on = false;
    }
}

package com.jmk.hud;

import android.util.Log;

import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud 0.3.9 (AGPL-3.0, as this package; JMK's own code). Two small things on the road-name line of the cluster's turn-by-turn:
 *
 *  1. The maneuver word (a setting, persist.gen5w.hud.word.on = 1; default 0 = nothing changes): a Korean word in front of the road name so a gentle bend and a
 *     real turn can be told apart (GitHub #15: an arrow at a slight angle for an underpass or overpass entry looks like a left turn). The word follows the PICTURE the cluster gets;
 *     which maneuver types and Android Auto events take which of the four words, the angle that tells a gentle turn from a real one, the words themselves and the longest line the
 *     cluster takes all come from the local JMK service ({@link Vals}, slots w and x); without them no word is added. Everything the tables do not name (roundabout, ramp, fork,
 *     u-turn, straight, arrival, a turn with no side) gets no word.
 *     The word and the road name are joined by one space; a name that would not fit keeps its form as the phone sent it. The road name itself is never cut or changed.
 *  2. The description counter (always on, numbers only): the phone's own maneuver description (iAP2 ManeuverDescription, which the stock code reads and only logs) is checked LOCALLY for the
 *     words 지하차도 / 고가 / 터널; one line "EVT cp-desc kind=<underpass|overpass|tunnel|none> type=<n> angle=<none|n> seq pid" per change of (kind, type, angle step) goes to the
 *     counting service. The text is not logged, not stored, not sent: only the class of it.
 *
 * 0.3.11 (the same two hooks, no new smali): the phone's own words. When the maneuver description or the road name says 지하차도 / 고가차도 (rules ported from the AGPL-3.0
 * HMG_Phone_Projection_TBT, see Facility), an ENTRY gets the word "지하차도 진입" / "고가차도 진입" instead of the turn word, and the cluster's own overpass / underpass picture
 * (entry 87 88 90 91, beside-road 81 82 84 85) replaces the far icon through TurnsOut.cpFar (Word.facilityIcon). Both are under the one word switch (persist.gen5w.hud.word.on): no switch of
 * its own. The text is matched in memory and never logged, stored or sent; only the class goes to the counter.
 *
 * Called from the patched apps (smali, src/tbt/word.py): the DiPO bridge build's cluster road-name site (Word.cp, with the stock arguments of the update, so the facts are
 * those of the same message the picture is made from) and its description parser (Word.desc); the HKMC_GPM build's updateTPCrossroadName (Word.aa, with the manager's own event and side).
 * Every call is inside try / catch Throwable and returns the name as it came on a failure: a failure here never touches the display.
 */
public final class Word {
    private static final String TAG = "JMKHUD";
    static final String PROP_ON = "persist.gen5w.hud.word.on";
    static final String UNDER_ENTRY = "지하차도 진입", OVER_ENTRY = "고가차도 진입";

    /** the facts of a CarPlay maneuver: {type, driving side, junction, exit angle, angle known (0 / 1), route state, metres} (LeafiaCpStandard.facts), null when not readable */
    interface Facts {
        int[] get(Object u, Object a, Object b);
    }

    /** the JVM tests put their own */
    static Facts facts = new Facts() {
        private Method m;
        private Class<?> k;
        private boolean tried;

        public int[] get(Object u, Object a, Object b) {
            try {
                if (!tried) {
                    tried = true;
                    Class<?> c = Class.forName("com.leafia.kr.LeafiaCpStandard");
                    Method x = c.getDeclaredMethod("facts", Object.class, Object.class, Object.class);
                    x.setAccessible(true);
                    k = c;
                    m = x;
                }
                if (m == null) return null;
                Object r;
                synchronized (k) {   // 0.3.10: under the class lock of LeafiaCpStandard like TurnsOut.facts: its static WeakHashMaps are changed under that lock (a read during a write could loop while the DiPO update holds its monitor)
                    r = m.invoke(null, u, a, b);
                }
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
    private static String lastDescText;  // 0.3.11: its text, in memory for this one message only (cleared by the next Word.cp)
    private static volatile int facIcon;  // 0.3.11: the facility picture of the maneuver being handled (0: none)
    private static String lastCount = "";
    private static int lastFacCount;

    /** 0.7.1: server flag hud_toll=0 -> no toll booth picture 178 (26 B) */
    static final String PROP_TOLL_OFF = "persist.gen5w.hud.toll.off";
    /** 0.7.1: server flag hud_rarea=1 -> the rest-area picture 183 (opt-in: its artwork is not confirmed on a car; 26 B) */
    static final String PROP_RAREA_ON = "persist.gen5w.hud.rarea.on";

    private static String prop(String k) {
        try {
            String v = Trig.env.prop(k);
            return v == null ? "" : v.trim();
        } catch (Throwable t) {
            return "";
        }
    }

    /** 0.7.1: server flag hud_short=1 -> a road name longer than one HUD line is shortened (shorten), opt-in until the rule is settled (25 B) */
    static final String PROP_SHORT_ON = "persist.gen5w.hud.short.on";

    private static String shortLast;

    /** the road name as the cluster and the HUD get it: shortened when the switch is on and the name is longer than one HUD line; one "Word: short" line per new result (lengths only) */
    static String shortName(String name, String proj) {
        try {
            if (name == null || name.length() <= Out.HUD_CHARS || !"1".equals(prop(PROP_SHORT_ON))) return name;
            String s = shorten(name, Out.HUD_CHARS);
            String line = "Word: short proj=" + proj + " len=" + name.length() + "->" + s.length();
            if (!line.equals(shortLast)) {
                shortLast = line;
                log(line);
            }
            return s;
        } catch (Throwable t) {
            return name;
        }
    }

    /**
     * 0.7.1 (Wave 2: the long Korean direction text of a road name): a name longer than {@code limit} characters loses, in this order, only what
     * stops it from fitting: (1) a last 방면 / 방향 (the arrow already says the direction), (2) the spaces around the separators (3) the later of several places (whole places only, the first always stays).
     * Separators count only outside ( ) [ ]: a comma, and · or / with a space on both sides (5·16도로 is one word). A name whose first place alone is longer than the limit is left as it came: a word is never cut.
     * No Android in it (test/word).
     */
    static String shorten(String name, int limit) {
        if (name == null || limit <= 0 || name.length() <= limit) return name;
        String s = name.trim();
        for (String tail : new String[] { "방면", "방향" }) {
            if (s.endsWith(tail) && s.length() > tail.length()) {
                s = s.substring(0, s.length() - tail.length()).trim();
                break;
            }
        }
        if (s.length() <= limit) return s;
        // the places: split at depth 0 of ( ) [ ] only; "," is a separator, "·" and "/" only with a space on both sides (5·16도로, A/B are one word)
        java.util.List<String> places = new java.util.ArrayList<String>();
        java.util.List<Character> seps = new java.util.ArrayList<Character>();
        int depth = 0, from = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '(' || c == '[') depth++;
            else if ((c == ')' || c == ']') && depth > 0) depth--;
            else if (depth == 0 && (c == ',' || ((c == '·' || c == '/') && i > 0 && i + 1 < s.length()
                    && Character.isWhitespace(s.charAt(i - 1)) && Character.isWhitespace(s.charAt(i + 1))))) {
                places.add(s.substring(from, i).trim());
                seps.add(Character.valueOf(c));
                from = i + 1;
            }
        }
        places.add(s.substring(from).trim());
        if (depth != 0 || places.size() < 2) return name;   // an open bracket or one place: as it came
        StringBuilder all = new StringBuilder(places.get(0));
        for (int i = 1; i < places.size(); i++) all.append(seps.get(i - 1).charValue()).append(places.get(i));
        if (all.length() <= limit) return all.toString();
        StringBuilder keep = new StringBuilder(places.get(0));
        if (keep.length() == 0 || keep.length() > limit) return name;
        for (int i = 1; i < places.size(); i++) {
            String p = places.get(i);
            if (p.length() == 0 || keep.length() + 1 + p.length() > limit) break;
            keep.append(seps.get(i - 1).charValue()).append(p);
        }
        return keep.toString();
    }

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

    /** TurnsOut.cpFar: the facility picture for the maneuver Word.cp has just seen (0: none, or the word switch is off) */
    public static int facilityIcon() {
        try {
            int f = facIcon;
            return f != 0 && on() ? f : 0;
        } catch (Throwable t) {
            return 0;
        }
    }

    // ------------------------------------------------------------------------------------------------ the words
    /** the four words in the slot's order: the direction words (left, right), then the turn words (left, right) */
    private static final String[] SLUGS = { "dir-left", "dir-right", "turn-left", "turn-right" };

    /**
     * CarPlay: the word for a maneuver (null: none). exit is the exit angle in degrees (negative is left), read only when known. The slot's table names, per maneuver type, a word
     * (0..3 = the four words) or one of the two codes that choose by the exit angle (left, right): a roundabout (junction) gets none from those; an angle within the slot's angle
     * (or no angle known) decides between the direction word and the turn word.
     */
    static String cpWord(Vals.W w, int type, int junction, int exit, boolean known) {
        if (w == null) return null;
        int code = -1;
        for (int i = 0; i < w.cpType.length; i++) if (w.cpType[i] == type) { code = w.cpCode[i]; break; }
        if (code < 0) return null;
        if (code < w.words.length) return w.words[code];
        if (junction != 0) return null;     // a roundabout is named by its own types
        boolean left = code == w.words.length;
        if (known && exit != 0) {
            int a = Math.abs(exit);
            if (a > 180) a = 360 - a;
            if (a <= w.angle) return left ? w.words[0] : w.words[1];
        }
        return left ? w.words[2] : w.words[3];
    }

    /** Android Auto: the word for NavigationNextTurnEvent event and side (1 left, 2 right); null: none (a turn with no side is none: nothing is guessed) */
    static String aaWord(Vals.W w, int event, int side) {
        if (w == null) return null;
        boolean l = side == 1, r = side == 2;
        if (!l && !r) return null;
        int code = -1;
        for (int i = 0; i < w.aaEvent.length; i++) if (w.aaEvent[i] == event) { code = w.aaCode[i]; break; }
        if (code < 0) return null;
        return w.words[(code == 0 ? 0 : 2) + (l ? 0 : 1)];
    }

    /** the word and the name in one line; the name alone when it would not fit the slot's longest line */
    static String join(Vals.W w, String word, String name) {
        if (word == null || w == null) return name;
        if (name == null || name.length() == 0) return word;
        String s = word + " " + name;
        return s.length() <= Math.min(w.max, Out.HUD_CHARS) ? s : name;   // 0.3.21: one rule for the cluster and the HUD (the HUD list frame's own limit)
    }

    private static String slug(Vals.W w, String s) {
        if (s == null) return "none";
        if (s == UNDER_ENTRY) return "under-entry";
        if (s == OVER_ENTRY) return "over-entry";
        if (w != null) for (int i = 0; i < w.words.length && i < SLUGS.length; i++) if (s == w.words[i]) return SLUGS[i];
        return "none";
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
        String text = cp0(u, a, b, name, shortName(name, "cp"));
        return Near.cpWaiting() ? text : Out.clText(name, text);   // 0.3.21: the HUD list frame gets the same text for the same name (Out.hudText); 0.7.1: shortName
    }

    /** raw = the name as the phone sent it (the facility rule and the counters read it), name = the text to show (raw, or shortName's) */
    private static String cp0(Object u, Object a, Object b, String raw, String name) {
        try {
            LaneStale.seen(u);   // 0.3.10: the DiPO update instance (its cluster object, for the stale lane clear)
            int[] f = facts.get(u, a, b);
            String text = lastDescText;
            lastDescText = null;
            facIcon = 0;
            if (Near.cpWait(u, a, b, f)) return Out.cpNameKept(name);   // 0.8.5: the next maneuver without its own distance: the shown road name stays, TurnsOut.cpFar sends no frame
            if (f == null || f.length < 6) {
                lastDesc = null;
                return name;
            }
            countDesc(f, text, raw);
            if (!on()) return name;
            if (f[5] != Near.ROUTE_SET) return name;
            int[] info = new int[2];
            int fi = Facility.icon(f[0], f[2], f[4] != 0 ? f[3] : 0, text, raw, info, !"1".equals(prop(PROP_TOLL_OFF)), "1".equals(prop(PROP_RAREA_ON)));   // 0.7.1: 178 / 183
            facIcon = fi;
            Words.note(f, text, raw, "1".equals(String.valueOf(Trig.env.prop("persist.gen5w.hud.textdump")).trim()), Trig.now());   // 0.3.20: the wording words (a test aid; no file, no effect)
            if (fi != lastFacCount) {   // 0.3.13: one counting line per change of the facility picture (a count of the number only, no place)
                lastFacCount = fi;
                if (fi != 0) log("EVT facility pic=" + fi + " proj=cp seq=" + EvtLine.next() + " pid=" + android.os.Process.myPid());
            }
            Vals.W wv = Vals.w();
            if (wv == null) return name;      // no tables from the local JMK service: no word (the facility picture above is not tied to it)
            String w = fi != 0 && info[1] == 1 ? (info[0] == 1 ? UNDER_ENTRY : OVER_ENTRY) : cpWord(wv, f[0], f[2], f[3], f[4] != 0);
            String out = join(wv, w, name);
            String line = "Word: proj=cp type=" + f[0] + " angle=" + (f[4] != 0 ? String.valueOf(f[3]) : "none") + " word=" + slug(wv, w) + (fi != 0 ? " fac=" + fi : "") + (out == name && w != null ? " fit=no" : "");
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
        aaRaw = name;   // 0.7.1 (hud_aafac): the raw name of this step, read by aaFacilityIcon when the far picture of the same message is chosen (no effect with the switch off)
        return Out.clTextAa(name, aa0(event, side, name, shortName(name, "aa")));   // 0.3.21: as cp; 0.7.1: shortName
    }

    /** raw = the name as the phone sent it (the facility rule reads it, as on CarPlay), name = the text to show */
    private static String aa0(int event, int side, String raw, String name) {
        try {
            if (!on()) return name;
            Vals.W wv = Vals.w();
            if (wv == null) return name;
            int[] info = new int[2];
            int fi = aafacOn() ? aaFacility(event, side, raw, info) : 0;   // 0.7.1: off (the default) -> 0, the words as before
            String w = fi != 0 && info[1] == 1 ? (info[0] == 1 ? UNDER_ENTRY : OVER_ENTRY) : aaWord(wv, event, side);
            String out = join(wv, w, name);
            String line = "Word: proj=aa event=" + event + " side=" + side + " word=" + slug(wv, w) + (fi != 0 ? " fac=" + fi : "") + (out == name && w != null ? " fit=no" : "");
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

    // ------------------------------------------------------------------------------------------------ 0.7.1: the facility pictures for Android Auto (opt-in hud_aafac)
    /** 0.7.1: server flag hud_aafac=1 -> the facility pictures (Facility: overpass / underpass 81..91, toll booth 178, rest area 183) for Android Auto too; opt-in (26 B) */
    static final String PROP_AAFAC_ON = "persist.gen5w.hud.aafac.on";
    private static boolean aafac;
    private static long aafacAt = -100000L;
    private static volatile String aaRaw;   // the raw road name of the last Android Auto crossroad update (Word.aa)
    private static int lastAaFacCount;

    /** the switch, read at most every 3 s (as on()); no reading = off */
    static synchronized boolean aafacOn() {
        try {
            long t = Trig.now();
            if (t - aafacAt >= 3000L || t < aafacAt) {
                aafacAt = t;
                aafac = "1".equals(prop(PROP_AAFAC_ON));
            }
            return aafac;
        } catch (Throwable x) {
            return false;
        }
    }

    /**
     * Android Auto's event and side as the iAP2 maneuver type Facility reads (its keep / highway conditions and its left / right choice); -1: no facility for it.
     * TURN 1 / 2, SLIGHT 49 / 50, SHARP 47 / 48 (no side: -1); STRAIGHT keep left / right 13 / 14 (the Car App Library's keep arrives as STRAIGHT with a side), no side 3;
     * FORK left / right 13 / 14 (no side: -1); ON_RAMP 9; OFF_RAMP left / right 22 / 23, no side 8; U_TURN 4; NAME_CHANGE 5 (follow the road); DEPART, MERGE, the roundabouts,
     * the ferries, DESTINATION, UNKNOWN: -1 (a roundabout is never a facility, as junction 1 on CarPlay). No Android in it (test/word).
     */
    static int aaType(int event, int side) {
        boolean l = side == Turns.LEFT, r = side == Turns.RIGHT;
        switch (event) {
            case 4: return l ? 1 : r ? 2 : -1;
            case 3: return l ? 49 : r ? 50 : -1;
            case 5: return l ? 47 : r ? 48 : -1;
            case 14: return l ? 13 : r ? 14 : 3;
            case Turns.AA_FORK: return l ? 13 : r ? 14 : -1;
            case Turns.AA_ON_RAMP: return 9;
            case Turns.AA_OFF_RAMP: return l ? 22 : r ? 23 : 8;
            case 6: return 4;
            case 2: return 5;
            default: return -1;
        }
    }

    /** Facility on Android Auto's step: the raw road name is the only text (no maneuver description), junction 0, no exit angle */
    static int aaFacility(int event, int side, String raw, int[] info) {
        int type = aaType(event, side);
        if (type < 0 || raw == null) {
            if (info != null && info.length >= 2) { info[0] = 0; info[1] = 0; }
            return 0;
        }
        return Facility.icon(type, 0, 0, null, raw, info, !"1".equals(prop(PROP_TOLL_OFF)), "1".equals(prop(PROP_RAREA_ON)));
    }

    /**
     * TurnsOut.aaFar (GpmNaviTBTManager.setTurnDisplayType / setRampDisplayType, after Word.aa of the same message): the facility picture for this event and side and the raw
     * name Word.aa last saw; 0 with hud_aafac off (the default), the word switch off, or no facility. One "EVT facility pic= proj=aa" line per change (the number only).
     */
    public static int aaFacilityIcon(int event, int side) {
        try {
            if (!aafacOn() || !on()) return 0;
            int fi = aaFacility(event, side, aaRaw, null);
            if (fi != lastAaFacCount) {
                lastAaFacCount = fi;
                if (fi != 0) log("EVT facility pic=" + fi + " proj=aa seq=" + EvtLine.next() + " pid=" + android.os.Process.myPid());
            }
            return fi;
        } catch (Throwable t) {
            return 0;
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
            lastDescText = text;
        } catch (Throwable t) {
            lastDesc = null;
            lastDescText = null;
        }
    }

    private static void countDesc(int[] f, String text, String name) {
        String k = lastDesc;
        lastDesc = null;
        if (k == null) {
            // no description in this message: the road name alone can still carry the words
            if (descKind(name) == null || "none".equals(descKind(name))) return;
            k = "none";
        }
        int a = 0;
        boolean known = f[4] != 0;
        if (known) {
            a = f[3] % 360;
            if (a > 180) a -= 360;
            if (a < -180) a += 360;
            a = Math.round(a / 15f) * 15;
        }
        String road = descKind(name);   // 0.3.10: the class of the road name as well (the other project's matcher reads description and road name), and the app token
        String line = "EVT cp-desc kind=" + k + " road=" + (road == null ? "none" : road) + " app=" + appToken() + " type=" + f[0] + " angle=" + (known ? String.valueOf(a) : "none") + Words.tail(text, name, Trig.now());   // 0.3.20: w= r= masks of the listed words in THIS message's description / road name (only with a word file)
        if (line.equals(lastCount)) return;
        lastCount = line;
        log(line + " seq=" + EvtLine.next() + " pid=" + android.os.Process.myPid());
    }

    private static java.lang.reflect.Method appM;
    private static boolean appTried;

    /** the app token of the route (Evt keeps it; the HKMC_GPM build has no Evt: "unknown") */
    private static String appToken() {
        try {
            if (!appTried) {
                appTried = true;
                appM = Class.forName("com.jmk.hud.Evt").getDeclaredMethod("appToken");
                appM.setAccessible(true);
            }
            if (appM == null) return "unknown";
            Object o = appM.invoke(null);
            String t = o == null ? "" : o.toString();
            return t.length() > 0 && t.length() <= 24 && t.matches("[a-z0-9-]+") ? t : "unknown";
        } catch (Throwable x) {
            appM = null;
            return "unknown";
        }
    }

    /** a new guidance: forget what was seen */
    static synchronized void reset() {
        lastLine = "";
        lastDesc = null;
        lastDescText = null;
        facIcon = 0;
        lastCount = "";
        lastFacCount = 0;
        shortLast = null;
        aaRaw = null;
        lastAaFacCount = 0;
        aafacAt = -100000L;
        aafac = false;
        Words.reset();
        onAt = -100000L;
        onSeen = false;
        on = false;
    }
}

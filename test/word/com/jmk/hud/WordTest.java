package com.jmk.hud;

import java.util.HashMap;

/** jmk-autoplay-hud 0.3.9: the maneuver word and the description counter (Word) on the Mac JVM; test/check-scripts.sh runs it. */
public final class WordTest {
    static int ok, bad;
    static final HashMap<String, String> P = new HashMap<String, String>();
    static int[] facts;

    static void eq(String what, Object want, Object got) {
        boolean same = want == null ? got == null : want.equals(got);
        if (same) ok++; else { bad++; System.out.println("FAIL " + what + ": want " + want + " got " + got); }
    }

    static void setup() {
        P.clear();
        Trig.clock = 1000000L;
        Trig.env = new Trig.Env() {
            public int kmh() { return 50; }
            public String prop(String key) { return P.get(key); }
        };
        Word.facts = new Word.Facts() { public int[] get(Object u, Object a, Object b) { return facts; } };
        Word.sink = new StringBuilder();
        Word.reset();
    }

    static String cp(String name) { return Word.cp(null, null, null, name); }

    static void tick() { Trig.clock += 4000L; }

    public static void main(String[] a) {
        // ---- the words of CarPlay: every row
        String L = Word.DIR_LEFT, R = Word.DIR_RIGHT, TL = Word.TURN_LEFT, TR = Word.TURN_RIGHT;
        eq("49 slight left", L, Word.cpWord(49, 0, 0, false));
        eq("50 slight right", R, Word.cpWord(50, 0, 0, false));
        eq("13 keep left", L, Word.cpWord(13, 0, 0, false));
        eq("14 keep right", R, Word.cpWord(14, 0, 0, false));
        eq("47 sharp left is 좌회전", TL, Word.cpWord(47, 0, 0, false));
        eq("48 sharp right is 우회전", TR, Word.cpWord(48, 0, 0, false));
        eq("20 end of the road left", TL, Word.cpWord(20, 0, 0, false));
        eq("21 end of the road right", TR, Word.cpWord(21, 0, 0, false));
        eq("1 left without an angle", TL, Word.cpWord(1, 0, 0, false));
        eq("2 right without an angle", TR, Word.cpWord(2, 0, 0, false));
        eq("1 left at -45", L, Word.cpWord(1, 0, -45, true));
        eq("1 left at -67 (the edge)", L, Word.cpWord(1, 0, -67, true));
        eq("1 left at -68", TL, Word.cpWord(1, 0, -68, true));
        eq("1 left at -90", TL, Word.cpWord(1, 0, -90, true));
        eq("1 left at -150 (sharp)", TL, Word.cpWord(1, 0, -150, true));
        eq("2 right at 45", R, Word.cpWord(2, 0, 45, true));
        eq("2 right at 67", R, Word.cpWord(2, 0, 67, true));
        eq("2 right at 90", TR, Word.cpWord(2, 0, 90, true));
        eq("2 right at 315 (= -45 written 0..359)", R, Word.cpWord(2, 0, 315, true));
        eq("1 left known with angle 0", TL, Word.cpWord(1, 0, 0, true));
        eq("1 in a roundabout junction: none", null, Word.cpWord(1, 1, -45, true));
        for (int t : new int[] { 0, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 15, 16, 17, 18, 19, 22, 23, 24, 25, 26, 27, 28, 40, 46, 51, 52, 53, 54, 99 })
            eq("type " + t + ": no word", null, Word.cpWord(t, 0, -45, true));
        // ---- Android Auto
        eq("aa slight left", L, Word.aaWord(3, 1));
        eq("aa slight right", R, Word.aaWord(3, 2));
        eq("aa turn left", TL, Word.aaWord(4, 1));
        eq("aa turn right", TR, Word.aaWord(4, 2));
        eq("aa sharp left is 좌회전", TL, Word.aaWord(5, 1));
        eq("aa sharp right is 우회전", TR, Word.aaWord(5, 2));
        eq("aa turn without a side: none", null, Word.aaWord(4, 0));
        for (int e : new int[] { 0, 1, 2, 6, 7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 25 })
            eq("aa event " + e + ": no word", null, Word.aaWord(e, 1));
        // ---- joining
        eq("join: word and name", "좌측 방향 북대구IC, 침산교", Word.join(L, "북대구IC, 침산교"));
        eq("join: no word", "침산교", Word.join(null, "침산교"));
        eq("join: no name", L, Word.join(L, null));
        eq("join: empty name", TL, Word.join(TL, ""));
        StringBuilder n34 = new StringBuilder(), n33 = new StringBuilder();
        for (int i = 0; i < 34; i++) n34.append('가');
        for (int i = 0; i < 33; i++) n33.append('가');
        eq("join: 5 + 1 + 33 = 39 fits", L + " " + n33, Word.join(L, n33.toString()));      // 좌측 방향 = 5 characters
        eq("join: 5 + 1 + 34 = 40 does not fit: the name as it came", n34.toString(), Word.join(L, n34.toString()));
        // ---- the CarPlay hook
        setup();
        facts = new int[] { 49, 0, 0, -45, 1, 1, 260 };
        eq("switch off: the name as it came", "북대구IC, 침산교", cp("북대구IC, 침산교"));
        P.put(Word.PROP_ON, "1");
        tick();
        eq("switch on: 49 at -45 -> 좌측 방향", "좌측 방향 북대구IC, 침산교", cp("북대구IC, 침산교"));
        facts = new int[] { 1, 0, 0, -90, 1, 1, 47 };
        eq("switch on: 1 at -90 -> 좌회전", "좌회전 대구오페라하우스", cp("대구오페라하우스"));
        facts = new int[] { 47, 0, 0, 0, 0, 1, 47 };
        eq("switch on: sharp 47 -> 좌회전", "좌회전 X", cp("X"));
        facts = new int[] { 6, 0, 1, 90, 1, 1, 100 };
        eq("a roundabout: the name as it came", "X", cp("X"));
        facts = new int[] { 2, 0, 0, 90, 1, 3, 100 };
        eq("route state not set: the name as it came", "X", cp("X"));
        facts = new int[] { 2, 0, 0 };
        eq("facts too short: the name as it came", "X", cp("X"));
        facts = null;
        eq("facts not readable: the name as it came", "X", cp("X"));
        facts = new int[] { 2, 0, 0, 45, 1, 1, 100 };
        eq("a null name: the word alone", "우측 방향", cp(null));
        P.put(Word.PROP_ON, "0");
        tick();
        eq("switch off again after the 3 s read: the name as it came", "X", cp("X"));
        P.put(Word.PROP_ON, "abc");
        tick();
        eq("a wrong switch value is off", "X", cp("X"));
        // ---- the Android Auto hook
        setup();
        eq("aa, switch off", "침산교", Word.aa(3, 1, "침산교"));
        P.put(Word.PROP_ON, "1");
        tick();
        eq("aa, switch on: slight left", "좌측 방향 침산교", Word.aa(3, 1, "침산교"));
        eq("aa, switch on: turn right", "우회전 침산교", Word.aa(4, 2, "침산교"));
        eq("aa, switch on: a ramp has no word", "침산교", Word.aa(7, 2, "침산교"));
        eq("aa, a null name", "좌회전", Word.aa(4, 1, null));
        // ---- the log lines (words and numbers only, a line once per change)
        String log = Word.sink.toString();
        eq("log: the switch line once", 1, count(log, "Word: switch on"));
        eq("log: proj=aa lines carry no road text", false, log.contains("침산교"));
        eq("log: one aa line for slight left", 1, count(log, "Word: proj=aa event=3 side=1 word=dir-left"));
        setup();
        P.put(Word.PROP_ON, "1");
        facts = new int[] { 1, 0, 0, -45, 1, 1, 100 };
        cp("A"); cp("B"); cp("C");
        eq("log: the same facts log one line", 1, count(Word.sink.toString(), "Word: proj=cp type=1 angle=-45 word=dir-left"));
        // ---- the description counter
        eq("desc: 지하차도", "underpass", Word.descKind("좌측 지하차도 진입"));
        eq("desc: 고가", "overpass", Word.descKind("고가도로 진입 후 직진"));
        eq("desc: 터널", "tunnel", Word.descKind("터널 진입"));
        eq("desc: other text", "none", Word.descKind("300m 앞 좌회전"));
        eq("desc: empty", "none", Word.descKind(""));
        eq("desc: no text", null, Word.descKind(null));
        setup();   // switch OFF: the counter still counts
        facts = new int[] { 49, 0, 0, -43, 1, 1, 200 };
        Word.desc(null, "지하차도 진입");
        cp("X");
        String c = Word.sink.toString();
        eq("count: one cp-desc line with kind, type and the 15-degree step (-43 -> -45)", 1, count(c, "EVT cp-desc kind=underpass type=49 angle=-45 seq="));
        eq("count: the description text is not in the log", false, c.contains("지하차도"));
        eq("count: the line has a pid", true, c.contains(" pid="));
        Word.desc(null, "지하차도 진입");
        cp("X");
        eq("count: the same triple is not written again", 1, count(Word.sink.toString(), "EVT cp-desc"));
        Word.desc(null, "고가 진입");
        cp("X");
        eq("count: a new kind is a new line", 2, count(Word.sink.toString(), "EVT cp-desc"));
        cp("X");
        eq("count: no description in the message -> no line", 2, count(Word.sink.toString(), "EVT cp-desc"));
        facts = new int[] { 1, 0, 0, 0, 0, 1, 200 };
        Word.desc(null, "직진");
        cp("X");
        eq("count: angle unknown -> angle=none", 1, count(Word.sink.toString(), "EVT cp-desc kind=none type=1 angle=none seq="));
        eq("switch off: the name is still as it came", "X", cp("X"));
        System.out.println("word: " + ok + " ok, " + bad + " bad");
        if (bad != 0) System.exit(1);
    }

    static int count(String s, String what) {
        int n = 0, i = 0;
        while ((i = s.indexOf(what, i)) >= 0) { n++; i += what.length(); }
        return n;
    }
}

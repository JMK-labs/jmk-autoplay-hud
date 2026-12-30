package com.jmk.hud;

import java.util.HashMap;

/** jmk-autoplay-hud 0.3.9: the maneuver word and the description counter (Word) on the Mac JVM; test/check-scripts.sh runs it. */
public final class WordTest {
    static int ok, bad;
    static final HashMap<String, String> P = new HashMap<String, String>();
    static int[] facts;
    static int[] testFacts(Object u, Object a, Object b) { return facts; }

    static void eq(String what, Object want, Object got) {
        boolean same = want == null ? got == null : want.equals(got);
        if (same) ok++; else { bad++; System.out.println("FAIL " + what + ": want " + want + " got " + got); }
    }

    /** slots w and x with arbitrary values: the angle, the tables (type:code, ...), the longest line; four words */
    static final int ANGLE = 55, MAXC = 30;
    static final String WS = "1;55;9:0,8:1,31:2,32:3,5:4,6:5;7:0,6:1;30";
    static final String W0 = "가나", W1 = "다라", W2 = "마바", W3 = "사아";
    static final String XS = "1;" + hex(W0) + ";" + hex(W1) + ";" + hex(W2) + ";" + hex(W3);

    /** UTF-16 hexadecimal, as the slot x carries a word */
    static String hex(String t) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < t.length(); i++) {
            String h = Integer.toHexString(t.charAt(i));
            while (h.length() < 4) h = "0" + h;
            b.append(h);
        }
        return b.toString();
    }

    static void setup() {
        Vals.set(null, null, null, null, WS, XS);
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
        // ---- the tables: arbitrary values (the real ones are the local service's); every rule is checked against what the slots say
        Vals.set(null, null, null, null, WS, XS);
        final Vals.W WV = Vals.w();
        eq("the slots w and x are read", true, WV != null && WV.words.length == 4);
        eq("the words come out as written (UTF-16 hexadecimal)", W0 + W1 + W2 + W3, WV == null ? "" : WV.words[0] + WV.words[1] + WV.words[2] + WV.words[3]);
        eq("type 9 -> word 0", W0, Word.cpWord(WV, 9, 0, 0, false));
        eq("type 8 -> word 1", W1, Word.cpWord(WV, 8, 0, 0, false));
        eq("type 31 -> word 2", W2, Word.cpWord(WV, 31, 0, 0, false));
        eq("type 32 -> word 3", W3, Word.cpWord(WV, 32, 0, 0, false));
        eq("a type the table does not name: none", null, Word.cpWord(WV, 77, 0, 0, false));
        eq("angle code, left, no angle: the turn word", W2, Word.cpWord(WV, 5, 0, 0, false));
        eq("angle code, right, no angle: the turn word", W3, Word.cpWord(WV, 6, 0, 0, false));
        eq("angle code, left, known angle 0: the turn word", W2, Word.cpWord(WV, 5, 0, 0, true));
        eq("angle code, left, within the angle: the direction word", W0, Word.cpWord(WV, 5, 0, -(ANGLE), true));
        eq("angle code, left, one beyond the angle: the turn word", W2, Word.cpWord(WV, 5, 0, -(ANGLE + 1), true));
        eq("angle code, right, within the angle: the direction word", W1, Word.cpWord(WV, 6, 0, ANGLE, true));
        eq("angle code, right, beyond: the turn word", W3, Word.cpWord(WV, 6, 0, ANGLE + 20, true));
        eq("angle written 0..359: 360 - 45 is 45 to the left of a right turn: within the angle, the direction word", W1, Word.cpWord(WV, 6, 0, 360 - 45, true));
        eq("angle code in a roundabout (junction): none", null, Word.cpWord(WV, 5, 1, -10, true));
        eq("aa event 7 (direction), left", W0, Word.aaWord(WV, 7, 1));
        eq("aa event 7 (direction), right", W1, Word.aaWord(WV, 7, 2));
        eq("aa event 6 (turn), left", W2, Word.aaWord(WV, 6, 1));
        eq("aa event 6 (turn), right", W3, Word.aaWord(WV, 6, 2));
        eq("aa without a side: none", null, Word.aaWord(WV, 7, 0));
        eq("aa event the table does not name: none", null, Word.aaWord(WV, 3, 1));
        eq("join: word and name", W0 + " 북대구IC, 침산교", Word.join(WV, W0, "북대구IC, 침산교"));
        eq("join: no word", "침산교", Word.join(WV, null, "침산교"));
        eq("join: no name", W0, Word.join(WV, W0, null));
        eq("join: empty name", W2, Word.join(WV, W2, ""));
        StringBuilder fit = new StringBuilder(), over = new StringBuilder();
        for (int i = 0; i < MAXC - 1 - W0.length(); i++) fit.append('가');
        over.append(fit).append('나');
        eq("join: exactly the slot's longest line fits", W0 + " " + fit, Word.join(WV, W0, fit.toString()));
        eq("join: one more does not fit: the name as it came", over.toString(), Word.join(WV, W0, over.toString()));
        eq("no slots: no table, no word", null, Word.cpWord(null, 9, 0, 0, false));
        // slots that are not usable: the word feature is off
        String[] badW = { null, "", "2;55;9:0;7:0;30", "1;55;9:0;7:0", "1;55;9:0;7:0;30;1", "1;x;9:0;7:0;30", "1;55;9:7;7:0;30", "1;55;9:0;7:2;30", "1;55;;7:0;30", "1;55;9:0;7:0;0", "1;-5;9:0;7:0;30", "1;55;9-0;7:0;30" };
        boolean allOff = true;
        for (int i = 0; i < badW.length; i++) { Vals.set(null, null, null, null, badW[i], XS); if (Vals.w() != null) { allOff = false; System.out.println("not off: " + badW[i]); } }
        eq("a slot w that is empty, of another format, with a wrong number of fields, a word that is not a number or a code out of range: not there", true, allOff);
        String[] badX = { null, "", "2;" + hex(W0) + ";" + hex(W1) + ";" + hex(W2) + ";" + hex(W3), "1;" + hex(W0) + ";" + hex(W1) + ";" + hex(W2), "1;zz;" + hex(W1) + ";" + hex(W2) + ";" + hex(W3), "1;ac0;" + hex(W1) + ";" + hex(W2) + ";" + hex(W3), "1;;" + hex(W1) + ";" + hex(W2) + ";" + hex(W3) };
        allOff = true;
        for (int i = 0; i < badX.length; i++) { Vals.set(null, null, null, null, WS, badX[i]); if (Vals.w() != null) { allOff = false; System.out.println("not off: " + badX[i]); } }
        eq("a slot x that is empty, of another format, short, not hexadecimal, of an odd length or with an empty word: not there", true, allOff);
        Vals.set(null, null, null, null, WS, XS);

        // ---- the CarPlay hook
        setup();
        facts = new int[] { 9, 0, 0, -45, 1, 1, 260 };
        eq("switch off: the name as it came", "북대구IC, 침산교", cp("북대구IC, 침산교"));
        P.put(Word.PROP_ON, "1");
        tick();
        eq("switch on: type 9 -> word 0", W0 + " 북대구IC, 침산교", cp("북대구IC, 침산교"));
        facts = new int[] { 5, 0, 0, -ANGLE - 30, 1, 1, 47 };
        eq("switch on: the angle code beyond the angle -> the turn word", W2 + " 대구오페라하우스", cp("대구오페라하우스"));
        facts = new int[] { 31, 0, 0, 0, 0, 1, 47 };
        eq("switch on: type 31 -> word 2", W2 + " X", cp("X"));
        facts = new int[] { 70, 0, 1, 90, 1, 1, 100 };
        eq("a type the table does not name: the name as it came", "X", cp("X"));
        facts = new int[] { 6, 0, 1, 90, 1, 1, 100 };
        eq("a roundabout with an angle code: the name as it came", "X", cp("X"));
        facts = new int[] { 6, 0, 0, 90, 1, 3, 100 };
        eq("route state not set: the name as it came", "X", cp("X"));
        facts = new int[] { 6, 0, 0 };
        eq("facts too short: the name as it came", "X", cp("X"));
        facts = null;
        eq("facts not readable: the name as it came", "X", cp("X"));
        facts = new int[] { 6, 0, 0, ANGLE - 10, 1, 1, 100 };
        eq("a null name: the word alone", W1, cp(null));
        Vals.set(null, null, null, null, null, null);
        facts = new int[] { 9, 0, 0, -45, 1, 1, 260 };
        eq("no slots w and x: the name as it came", "X", cp("X"));
        Vals.set(null, null, null, null, WS, XS);
        P.put(Word.PROP_ON, "0");
        tick();
        eq("switch off again after the 3 s read: the name as it came", "X", cp("X"));
        P.put(Word.PROP_ON, "abc");
        tick();
        eq("a wrong switch value is off", "X", cp("X"));
        // ---- the Android Auto hook
        setup();
        eq("aa, switch off", "침산교", Word.aa(7, 1, "침산교"));
        P.put(Word.PROP_ON, "1");
        tick();
        eq("aa, switch on: the direction event, left", W0 + " 침산교", Word.aa(7, 1, "침산교"));
        eq("aa, switch on: the turn event, right", W3 + " 침산교", Word.aa(6, 2, "침산교"));
        eq("aa, switch on: an event the table does not name has no word", "침산교", Word.aa(3, 2, "침산교"));
        eq("aa, a null name", W2, Word.aa(6, 1, null));
        // ---- the log lines (words and numbers only, a line once per change)
        String log = Word.sink.toString();
        eq("log: the switch line once", 1, count(log, "Word: switch on"));
        eq("log: proj=aa lines carry no road text", false, log.contains("침산교"));
        eq("log: one aa line for the direction event, left", 1, count(log, "Word: proj=aa event=7 side=1 word=dir-left"));
        setup();
        P.put(Word.PROP_ON, "1");
        facts = new int[] { 9, 0, 0, -45, 1, 1, 100 };
        cp("A"); cp("B"); cp("C");
        eq("log: the same facts log one line", 1, count(Word.sink.toString(), "Word: proj=cp type=9 angle=-45 word=dir-left"));
        // ---- the description counter
        eq("desc: 지하차도", "underpass", Word.descKind("좌측 지하차도 진입"));
        eq("desc: 고가", "overpass", Word.descKind("고가도로 진입 후 직진"));
        eq("desc: 터널", "tunnel", Word.descKind("터널 진입"));
        eq("desc: other text", "none", Word.descKind("300m 앞 직진"));
        eq("desc: empty", "none", Word.descKind(""));
        eq("desc: no text", null, Word.descKind(null));
        setup();   // switch OFF: the counter still counts
        facts = new int[] { 49, 0, 0, -43, 1, 1, 200 };
        Word.desc(null, "지하차도 진입");
        cp("X");
        String c = Word.sink.toString();
        eq("count: one cp-desc line with kind, type and the 15-degree step (-43 -> -45)", 1, count(c, "EVT cp-desc kind=underpass road=none app=unknown type=49 angle=-45 seq="));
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
        eq("count: angle unknown -> angle=none", 1, count(Word.sink.toString(), "EVT cp-desc kind=none road=none app=unknown type=1 angle=none seq="));
        eq("switch off: the name is still as it came", "X", cp("X"));
        // 0.3.10: the class of the road name as well (the road name is the cp parameter `name`); a message with no description but a keyword in the road name still counts
        setup();
        facts = new int[] { 3, 0, 0, 0, 0, 1, 300 };
        Word.desc(null, "300m 앞 직진");
        cp("침산지하차도");
        eq("cp-desc: description none, road name underpass", 1, count(Word.sink.toString(), "EVT cp-desc kind=none road=underpass app=unknown type=3 angle=none seq="));
        cp("침산지하차도");
        eq("cp-desc: no description and the same road: the line is not repeated", 1, count(Word.sink.toString(), "EVT cp-desc"));
        facts = new int[] { 3, 0, 0, 0, 0, 1, 300 };
        cp("고가차도 진입로");
        eq("cp-desc: no description at all, road name overpass: counted (kind none)", 1, count(Word.sink.toString(), "road=overpass"));
        cp("대구오페라하우스");
        eq("cp-desc: no description, an ordinary road: nothing", 2, count(Word.sink.toString(), "EVT cp-desc"));
        eq("the road name text is not in the log", false, Word.sink.toString().contains("침산"));
        // ---- 0.3.11: the facility rule (Facility.icon, ported from HMG_Phone_Projection_TBT FacilityGlyphs.road) and the entry word
        int[] fi = new int[2];
        eq("fac: underpass entry, straight, no angle -> 91 (left variant)", 91, Facility.icon(3, 0, 0, "지하차도 진입", "X", fi));
        eq("  info: underpass, entry", "1/1", fi[0] + "/" + fi[1]);
        eq("fac: underpass entry, right turn (2) -> 90", 90, Facility.icon(2, 0, 0, "지하차도 진입", null, fi));
        eq("fac: underpass entry, exit angle > 0 -> 90", 90, Facility.icon(3, 0, 45, "지하차도 이용", null, fi));
        eq("fac: underpass entry, 13 keep left -> 91", 91, Facility.icon(13, 0, 0, "지하차도 진입", null, fi));
        eq("fac: overpass entry, straight -> 88", 88, Facility.icon(3, 0, 0, "고가차도 진입", null, fi));
        eq("  info: overpass, entry", "2/1", fi[0] + "/" + fi[1]);
        eq("fac: overpass entry, 2 right -> 87", 87, Facility.icon(2, 0, 0, "고가도로 통과", null, fi));
        eq("fac: spaces inside the word are ignored (afterRoad)", 88, Facility.icon(3, 0, 0, "", "고가 차도 진입", fi));
        eq("fac: a named structure with the straight type and no action word -> entry", 91, Facility.icon(3, 0, 0, "", "침산지하차도", fi));
        eq("fac: a named structure with a turn type and no action word -> none", 0, Facility.icon(1, 0, 0, "", "침산지하차도", fi));
        eq("fac: beside-road underpass left (옆길, type 1) -> 85", 85, Facility.icon(1, 0, 0, "지하차도 옆길", null, fi));
        eq("  info: underpass, beside", "1/2", fi[0] + "/" + fi[1]);
        eq("fac: beside-road underpass right (측도, type 2) -> 84", 84, Facility.icon(2, 0, 0, "측도", "지하차도", fi));
        eq("fac: beside-road overpass left (49 slight left, no 옆길 word) -> 82", 82, Facility.icon(49, 0, 0, "고가차도", null, fi));
        eq("fac: beside-road overpass right (50) -> 81", 81, Facility.icon(50, 0, 0, "고가차도", null, fi));
        eq("fac: beside-road with no side (type 3, 옆길) -> none", 0, Facility.icon(3, 0, 0, "고가차도 옆길", null, fi));
        eq("fac: beside-road side from the exit angle (type 3, exit -30) -> 82", 82, Facility.icon(3, 0, -30, "고가차도 옆길", null, fi));
        eq("fac: both keywords -> none", 0, Facility.icon(3, 0, 0, "지하차도 고가차도 진입", null, fi));
        eq("fac: no keyword -> none", 0, Facility.icon(3, 0, 0, "300m 앞 직진 진입", null, fi));
        eq("fac: 금지 cancels", 0, Facility.icon(3, 0, 0, "지하차도 진입 금지", null, fi));
        eq("fac: 진입하지 cancels", 0, Facility.icon(3, 0, 0, "지하차도로 진입하지 마세요", null, fi));
        eq("fac: 이용하지 cancels", 0, Facility.icon(3, 0, 0, "고가차도 이용하지", null, fi));
        eq("fac: a roundabout junction -> none", 0, Facility.icon(3, 1, 0, "지하차도 진입", null, fi));
        eq("fac: a rest area text -> none", 0, Facility.icon(3, 0, 0, "휴게소 고가차도 진입", null, fi));
        eq("fac: a toll text with 3 -> none", 0, Facility.icon(3, 0, 0, "요금소 지하차도 진입", null, fi));
        eq("fac: a named tunnel with 3 -> none (the picture stays as it is)", 0, Facility.icon(3, 0, 0, "터널 지하차도", null, fi));
        eq("fac: no text at all -> none", 0, Facility.icon(3, 0, 0, null, null, fi));
        eq("  info is reset when there is no facility", "0/0", fi[0] + "/" + fi[1]);
        // 0.7.1: the toll booth 178 (default on, hud_toll=0 off) and the rest area 183 (opt-in, hud_rarea=1)
        eq("fac 0.7.1: toll, straight -> 178", 178, Facility.icon(3, 0, 0, "서울요금소", null, fi, true, false));
        eq("  info 3/0", "3/0", fi[0] + "/" + fi[1]);
        eq("fac 0.7.1: toll in the road name, keep right 14 -> 178", 178, Facility.icon(14, 0, 0, null, "남대전톨게이트", fi, true, false));
        eq("fac 0.7.1: TG -> 178 (184 has no known artwork)", 178, Facility.icon(13, 0, 0, "판교 TG", null, fi, true, false));
        // external audit 12-17: TG as a word of the text with its spaces (before: the spaces went first, "TG방면" / "TG진입" missed)
        eq("fac audit: 동서울 TG 방면 -> 178", 178, Facility.icon(3, 0, 0, "동서울 TG 방면", null, fi, true, false));
        eq("fac audit: TG 진입 -> 178", 178, Facility.icon(14, 0, 0, "TG 진입", null, fi, true, false));
        eq("fac audit: 판교 TG (keep left 13) -> 178", 178, Facility.icon(13, 0, 0, "판교 TG", null, fi, true, false));
        eq("fac audit: TG in the road name after the description -> 178", 178, Facility.icon(3, 0, 0, "직진", "서서울TG", fi, true, false));
        eq("fac audit: (TG) -> 178", 178, Facility.icon(3, 0, 0, "서울(TG)", null, fi, true, false));
        eq("fac audit: TG inside a Latin word (STG / TGV) -> none", 0, Facility.icon(3, 0, 0, "STG 방면 TGV", null, fi, true, false));
        eq("fac audit: TG2 (a digit after) -> none", 0, Facility.icon(3, 0, 0, "TG2 방면", null, fi, true, false));
        eq("fac audit: lower case tg -> 178 (upper-cased, as before)", 178, Facility.icon(3, 0, 0, "판교 tg", null, fi, true, false));
        eq("fac audit: TG 진입 금지 -> none (the forbidding word still wins)", 0, Facility.icon(3, 0, 0, "TG 진입 금지", null, fi, true, false));
        eq("fac audit: 판교TG (no space) -> 178", 178, Facility.icon(3, 0, 0, "판교TG", null, fi, true, false));
        eq("fac audit: STGTG (the second TG between Latin letters too) -> none", 0, Facility.icon(3, 0, 0, "STGTGX", null, fi, true, false));
        eq("fac audit: XTG TG -> 178 (a later TG as a word)", 178, Facility.icon(3, 0, 0, "XTG TG", null, fi, true, false));
        eq("fac audit: TG with a left turn 1 -> none (keep / straight only)", 0, Facility.icon(1, 0, 0, "동서울 TG 방면", null, fi, true, false));
        eq("fac audit: TG, toll switched off -> none", 0, Facility.icon(3, 0, 0, "동서울 TG 방면", null, fi, false, false));
        eq("fac 0.7.1: toll with a turn type 2 -> none", 0, Facility.icon(2, 0, 0, "서울요금소", null, fi, true, false));
        eq("fac 0.7.1: toll switched off -> none (0.7.0)", 0, Facility.icon(3, 0, 0, "서울요금소", null, fi, false, false));
        eq("fac 0.7.1: toll + underpass words, toll on -> 178", 178, Facility.icon(3, 0, 0, "요금소 지하차도 진입", null, fi, true, false));
        eq("fac 0.7.1: toll + 금지 -> none", 0, Facility.icon(3, 0, 0, "요금소 진입 금지", null, fi, true, true));
        eq("fac 0.7.1: rest area, opt-in on, straight -> 183", 183, Facility.icon(3, 0, 0, "망향휴게소", null, fi, true, true));
        eq("  info 4/0", "4/0", fi[0] + "/" + fi[1]);
        eq("fac 0.7.1: 졸음쉼터, off-ramp 8 -> 183", 183, Facility.icon(8, 0, 30, "졸음쉼터", null, fi, false, true));
        eq("fac 0.7.1: rest area, a left turn 1 -> none", 0, Facility.icon(1, 0, 0, "망향휴게소", null, fi, true, true));
        eq("fac 0.7.1: rest area, opt-in off (default) -> none", 0, Facility.icon(3, 0, 0, "망향휴게소", null, fi, true, false));
        eq("fac 0.7.1: rest area + toll words -> none", 0, Facility.icon(3, 0, 0, "휴게소 요금소", null, fi, true, true));
        eq("fac 0.7.1: rest area + overpass words, opt-in off -> none (as 0.7.0)", 0, Facility.icon(3, 0, 0, "휴게소 고가차도 진입", null, fi, true, false));
        eq("fac 0.7.1: a roundabout junction toll -> none", 0, Facility.icon(3, 1, 0, "서울요금소", null, fi, true, true));
        // the entry word and the picture through Word.cp (0.3.11: both under the one word switch, no switch of its own)
        setup();
        P.put(Word.PROP_ON, "1");
        facts = new int[] { 3, 0, 0, 0, 0, 1, 300 };
        Word.desc(null, "지하차도 진입");
        eq("A2: an underpass entry -> the word 지하차도 진입 before the name", "지하차도 진입 북대구IC", cp("북대구IC"));
        eq("  the picture follows the word switch: 91 (type 3, no angle)", 91, Word.facilityIcon());
        eq("  the log: word=under-entry and fac=91, no text", true, Word.sink.toString().contains("word=under-entry fac=91") && !Word.sink.toString().contains("북대구IC"));
        cp("북대구IC");
        eq("  the counting line: one EVT facility line for the picture, repeated updates add none, no text", 1, Word.sink.toString().split("EVT facility pic=91 proj=cp seq=", -1).length - 1);
        eq("  ... and the line has no place name", false, Word.sink.toString().contains("EVT facility") && Word.sink.toString().replaceAll("(?s).*(EVT facility[^\\n]*).*", "$1").contains("북대구"));
        Word.desc(null, "고가차도 진입");
        eq("A2: an overpass entry word", "고가차도 진입 침산교", cp("침산교"));
        eq("  88 for the overpass entry (type 3, no angle)", 88, Word.facilityIcon());
        Word.desc(null, "300m 직진");
        cp("침산교");
        eq("  the next message without the words: no picture any more", 0, Word.facilityIcon());
        facts = new int[] { 2, 0, 0, 80, 1, 1, 300 };
        Word.desc(null, "지하차도 진입");
        eq("A2: a right entry -> the word and 90", "우측 지하차도 진입 X", cp("X"));
        eq("  90 for the underpass entry on the right", 90, Word.facilityIcon());
        facts = new int[] { 1, 0, 0, -80, 1, 1, 300 };
        Word.desc(null, "고가차도 진입");
        cp("X");
        eq("  88 for the overpass entry on the left (1, exit angle < 0)", 88, Word.facilityIcon());
        facts = new int[] { 2, 0, 0, 80, 1, 1, 300 };
        Word.desc(null, "고가차도 진입");
        cp("X");
        eq("  87 for the overpass entry on the right", 87, Word.facilityIcon());
        facts = new int[] { 49, 0, 0, -45, 1, 1, 300 };
        Word.desc(null, "고가차도 옆길");
        eq("A2: a beside-road form keeps the table's word (none for a type it does not name) and gets the beside picture", "X", cp("X"));
        eq("  82 for the left beside-road overpass", 82, Word.facilityIcon());
        facts = new int[] { 50, 0, 0, 45, 1, 1, 300 };
        Word.desc(null, "지하차도 옆길");
        cp("X");
        eq("  84 for the right beside-road underpass", 84, Word.facilityIcon());
        facts = new int[] { 49, 0, 0, -45, 1, 1, 300 };
        Word.desc(null, "지하차도 옆길");
        cp("X");
        eq("  85 for the left beside-road underpass", 85, Word.facilityIcon());
        facts = new int[] { 50, 0, 0, 45, 1, 1, 300 };
        Word.desc(null, "고가차도 옆길");
        cp("X");
        eq("  81 for the right beside-road overpass", 81, Word.facilityIcon());
        facts = new int[] { 3, 0, 0, 0, 0, 3, 300 };
        Word.desc(null, "지하차도 진입");
        eq("route state not set: no word and no picture", "Y", cp("Y"));
        eq("  facilityIcon 0", 0, Word.facilityIcon());
        facts = new int[] { 3, 0, 0, 0, 0, 1, 300 };
        Word.desc(null, "지하차도 진입");
        cp("Z");
        facts = null;
        cp("Z");
        eq("facts lost: the picture of the last message is dropped", 0, Word.facilityIcon());
        setup();   // the word switch is off: neither the word nor the picture, the name stays
        facts = new int[] { 3, 0, 0, 0, 0, 1, 300 };
        Word.desc(null, "지하차도 진입");
        eq("switch off: the name is as it came", "Q", cp("Q"));
        eq("  and no picture", 0, Word.facilityIcon());
        setup();
        P.put(Word.PROP_ON, "1");
        facts = new int[] { 3, 0, 0, 0, 0, 1, 300 };
        Word.desc(null, "지하차도 진입");
        StringBuilder n32 = new StringBuilder();
        for (int i2 = 0; i2 < 32; i2++) n32.append('가');
        eq("A2 fit: 7 + 1 + 32 = 40 does not fit: the name as it came", n32.toString(), cp(n32.toString()));
        eq("  the picture still comes (it does not need the word to fit)", 91, Word.facilityIcon());
        setup();
        P.put(Word.PROP_ON, "1");
        facts = new int[] { 3, 0, 0, 0, 0, 1, 300 };
        Word.desc(null, "직진");
        eq("A2: the words only in the road name (no description) -> the entry word", "침산지하차도 진입", cp("침산지하차도"));
        eq("  and the picture 91", 91, Word.facilityIcon());
        // 0.7.1: the switches through Word.cp (the props the settings service sets from hud_toll / hud_rarea)
        setup();
        P.put(Word.PROP_ON, "1");
        facts = new int[] { 3, 0, 0, 0, 0, 1, 300 };
        Word.desc(null, "서울요금소");
        cp("경부고속도로");
        eq("0.7.1 Word.cp: toll -> 178 by default", 178, Word.facilityIcon());
        P.put(Word.PROP_TOLL_OFF, "1");
        Word.desc(null, "서울요금소");
        cp("경부고속도로");
        eq("0.7.1 Word.cp: toll.off=1 -> none", 0, Word.facilityIcon());
        Word.desc(null, "망향휴게소");
        cp("경부고속도로");
        eq("0.7.1 Word.cp: rest area without rarea.on -> none", 0, Word.facilityIcon());
        P.put(Word.PROP_RAREA_ON, "1");
        Word.desc(null, "망향휴게소");
        cp("경부고속도로");
        eq("0.7.1 Word.cp: rarea.on=1 -> 183", 183, Word.facilityIcon());
        P.put(Word.PROP_ON, "0");
        tick();
        Word.desc(null, "망향휴게소");
        cp("경부고속도로");
        eq("0.7.1 Word.cp: the word switch off -> no picture at all", 0, Word.facilityIcon());
        eq("0.7.1 prop name lengths <= 31", true, Word.PROP_TOLL_OFF.length() <= 31 && Word.PROP_RAREA_ON.length() <= 31);
        // 0.7.1 shorten (opt-in hud_short): only what stops the name from fitting, never a cut word
        eq("short: fits -> as it came", "서울 방면", Word.shorten("서울 방면", 39));
        eq("short: the last 방면 goes first", "서울, 수원, 평택, 천안", Word.shorten("서울, 수원, 평택, 천안 방면", 14));
        eq("short: then the spaces around , · /", "서울,수원,평택,천안", Word.shorten("서울, 수원, 평택, 천안 방면", 11));
        eq("short: then the later places, whole", "서울,수원", Word.shorten("서울, 수원, 평택, 천안 방면", 6));
        eq("short: 방향 too, and · as a separator", "강남·잠실", Word.shorten("강남 · 잠실 · 송파 방향", 6));
        eq("short: the first place alone too long -> as it came", "아주아주긴지명하나, 둘", Word.shorten("아주아주긴지명하나, 둘", 5));
        eq("short: no separator and too long -> as it came", "아주아주긴지명하나방면아님", Word.shorten("아주아주긴지명하나방면아님", 5));
        eq("short: null", null, Word.shorten(null, 5));
        // review 12-16: · and / inside a word, a comma inside brackets, the facility rule on the raw name
        eq("short: 5·16도로 stays one word", "제주시 연동,노형동,아라동,오라동", Word.shorten("제주시 연동, 노형동, 아라동, 오라동, 한라산 성판악 입구 5·16도로 서귀포 방향", 39));
        eq("short: a comma inside ( ) is not a separator", "서울,수원,평택,천안,대전,대구,부산,울산", Word.shorten("서울, 수원, 평택, 천안, 대전, 대구, 부산, 울산, 광주(북구청앞사거리, 남구청앞교차로) 방면", 39));
        eq("short: an open bracket -> as it came", "서울(강남, 서초, 송파, 강동, 강서, 양천, 구로, 금천 방면", Word.shorten("서울(강남, 서초, 송파, 강동, 강서, 양천, 구로, 금천 방면", 20));
        eq("short: A/B without spaces is one word", "A/B대로,C", Word.shorten("A/B대로, C, DDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDD", 12));
        String longName = "서울, 수원, 평택, 천안, 대전, 대구, 부산, 울산, 광주, 포항 방면";   // 41 characters
        eq("short: the test name is longer than one HUD line", true, longName.length() > Out.HUD_CHARS);
        setup();
        facts = new int[] { 3, 0, 0, 0, 0, 1, 300 };
        eq("short through Word.cp: switch off (default) -> as it came", longName, cp(longName));
        P.put(Word.PROP_SHORT_ON, "1");
        String got = cp(longName);
        eq("short through Word.cp: switch on -> 방면 gone, fits one HUD line", "서울, 수원, 평택, 천안, 대전, 대구, 부산, 울산, 광주, 포항", got);
        eq("  one Word: short line with lengths only, no text", true, Word.sink.toString().contains("Word: short proj=cp len=41->38") && !Word.sink.toString().contains("서울"));
        eq("  the HUD frame gets the same text for the same name", got, Out.hudText(longName));
        eq("short through Word.aa: switch on", "서울, 수원, 평택, 천안, 대전, 대구, 부산, 울산, 광주, 포항", Word.aa(0, 0, longName));
        // review 12-16: the facility rule reads the raw name (a cancel word in a dropped place still cancels)
        setup();
        P.put(Word.PROP_ON, "1");
        facts = new int[] { 3, 0, 0, 0, 0, 1, 300 };
        String cancelLater = "침산지하차도, 북대구IC, 칠곡, 동대구, 서대구, 수성, 범어, 만촌, 황금, 진입금지";
        Word.desc(null, "진입");
        cp(cancelLater);
        eq("short off: the cancel word -> no picture", 0, Word.facilityIcon());
        P.put(Word.PROP_SHORT_ON, "1");
        Word.desc(null, "진입");
        String shown = cp(cancelLater);
        eq("short on: the cancel word in a dropped place still cancels", 0, Word.facilityIcon());
        eq("short on: the shown name is shortened", true, shown.length() <= Out.HUD_CHARS && !shown.contains("금지"));
        eq("0.7.1 short prop name <= 31", true, Word.PROP_SHORT_ON.length() <= 31);
        // ---- 0.7.1 hud_aafac: the facility pictures on Android Auto (opt-in). Event / side -> the iAP2 type Facility reads
        int[][] types = { { 4, 1, 1 }, { 4, 2, 2 }, { 4, 3, -1 }, { 3, 1, 49 }, { 3, 2, 50 }, { 5, 1, 47 }, { 5, 2, 48 }, { 14, 1, 13 }, { 14, 2, 14 }, { 14, 3, 3 }, { 14, 0, 3 },
                { 9, 1, 13 }, { 9, 2, 14 }, { 9, 3, -1 }, { 7, 0, 9 }, { 8, 1, 22 }, { 8, 2, 23 }, { 8, 3, 8 }, { 6, 1, 4 }, { 2, 0, 5 },
                { 0, 0, -1 }, { 1, 0, -1 }, { 10, 2, -1 }, { 11, 2, -1 }, { 12, 2, -1 }, { 13, 2, -1 }, { 16, 0, -1 }, { 19, 1, -1 } };
        for (int[] t : types) eq("aaType(" + t[0] + ", " + t[1] + ")", t[2], Word.aaType(t[0], t[1]));
        String under = "남산1호지하차도 진입";
        setup();
        P.put(Word.PROP_ON, "1");
        tick();
        String before = Word.aa(4, 2, under);
        eq("aafac off (absent): as before (event 4 is not in this test table: no word, not the entry word)", under, before);
        eq("aafac off: a table event keeps its own word for an underpass name", W0 + " " + under, Word.aa(7, 1, under));
        eq("aafac off: no facility picture", 0, Word.aaFacilityIcon(4, 2));
        eq("aafac off: no fac= on the line, no facility count", false, Word.sink.toString().contains("fac=") || Word.sink.toString().contains("EVT facility"));
        P.put(Word.PROP_AAFAC_ON, "0");
        tick();
        eq("aafac=0: off", 0, Word.aaFacilityIcon(4, 2));
        P.put(Word.PROP_AAFAC_ON, "1");
        eq("aafac on, read at most every 3 s: still off right after", 0, Word.aaFacilityIcon(4, 2));
        tick();
        eq("aafac on: entry word already in name -> direction prepended without double 지하차도 진입", "우측 " + under, Word.aa(4, 2, under));
        eq("aafac on: underpass entry right 90 for TURN right (dedup does not touch picture)", 90, Word.aaFacilityIcon(4, 2));
        eq("aafac on: TURN left -> 91", 91, Word.aaFacilityIcon(4, 1));
        eq("aafac on: a roundabout event -> none", 0, Word.aaFacilityIcon(13, 2));
        eq("aafac on: the line carries fac=90, no road text", true, Word.sink.toString().contains("Word: proj=aa event=4 side=2 word=under-entry fac=90") && !Word.sink.toString().contains("남산"));
        eq("aafac on: one EVT facility line per change, proj=aa", 1, count(Word.sink.toString(), "EVT facility pic=90 proj=aa"));
        P.put(Word.PROP_ON, "0");
        tick();
        eq("aafac on, the word switch off: no picture (as CarPlay: under turn_word)", 0, Word.aaFacilityIcon(4, 2));
        P.put(Word.PROP_ON, "1");
        tick();
        Word.aa(14, 0, "서울요금소");
        eq("aafac on: STRAIGHT at a toll booth -> 178", 178, Word.aaFacilityIcon(14, 0));
        eq("aafac on: a TURN at a toll booth -> none (keep types only)", 0, Word.aaFacilityIcon(4, 2));
        P.put(Word.PROP_TOLL_OFF, "1");
        eq("aafac on, hud_toll=0: no 178", 0, Word.aaFacilityIcon(14, 0));
        P.remove(Word.PROP_TOLL_OFF);
        Word.aa(8, 2, "망향휴게소");
        eq("aafac on: rest area, hud_rarea absent -> none", 0, Word.aaFacilityIcon(8, 2));
        P.put(Word.PROP_RAREA_ON, "1");
        eq("aafac on, hud_rarea=1: OFF_RAMP right at a rest area -> 183", 183, Word.aaFacilityIcon(8, 2));
        eq("aafac on: a forbidding word cancels", 0, Word.aaFacilityIcon(4, 2) + facAfter(4, 2, "남산1호지하차도 진입금지"));
        // the raw name, not the shortened one (d5612e2a): the cancel word in a dropped place still cancels
        P.put(Word.PROP_SHORT_ON, "1");
        String shownAa = Word.aa(4, 2, cancelLater);
        eq("aafac + short on: the shown name is shortened", true, shownAa.length() <= Out.HUD_CHARS && !shownAa.contains("금지"));
        eq("aafac + short on: the facility rule reads the raw name (cancelled)", 0, Word.aaFacilityIcon(4, 2));
        String keepLater = "침산지하차도 진입, 북대구IC, 칠곡, 동대구, 서대구, 수성, 범어, 만촌, 황금동";
        Word.aa(4, 2, keepLater);
        eq("aafac + short on: the raw name's entry -> 90", 90, Word.aaFacilityIcon(4, 2));
        // ---- 1.0.4 (Issue #83, 20261229-121849): named underpass/overpass on keep/fork (type 13/14: AA FORK 9 & STRAIGHT 14 w/ side, CP keep 13/14)
        P.remove(Word.PROP_SHORT_ON);
        tick();
        String igpeRoad = "광안지하도로";   // 6-char "...지하도로" reproducing IGPE V039 Naver Map ev=9 side=1
        eq("1.0.4 #83 repro: AA FORK left (ev=9 side=1) named 지하도로 -> word 좌측 광안지하도로 진입", "좌측 " + igpeRoad + " 진입", Word.aa(9, 1, igpeRoad));
        eq("1.0.4 #83 repro: AA FORK left (ev=9 side=1) named 지하도로 -> far 91 (was 71)", 91, Word.aaFacilityIcon(9, 1));
        eq("1.0.4 #83 repro: near icon follows far 91 -> 46", 46, Turns.nearFacility(91));
        eq("1.0.4 #83: AA FORK right (ev=9 side=2) named 지하차도 -> far 90 + near 45", "90/45", facAfter(9, 2, "침산지하차도") + "/" + Turns.nearFacility(90));
        eq("1.0.4 #83: AA FORK left (ev=9 side=1) named 고가차도 -> far 88 + near 44", "88/44", facAfter(9, 1, "아현고가차도") + "/" + Turns.nearFacility(88));
        eq("1.0.4 #83: AA FORK right (ev=9 side=2) named 고가도로 -> far 87 + near 43", "87/43", facAfter(9, 2, "강남고가도로") + "/" + Turns.nearFacility(87));
        eq("1.0.4 #83: AA STRAIGHT w/ side (ev=14 side=1/2) named 지하차도 -> 91/90", "91/90", facAfter(14, 1, "침산지하차도") + "/" + facAfter(14, 2, "침산지하차도"));
        eq("1.0.4 #83: beside/forbid/toll/no-name still win on type 13/14", "85/84/0/178/0",
                facAfter(9, 1, "침산지하차도 옆길") + "/" + facAfter(9, 2, "침산지하차도 측도") + "/" + facAfter(9, 1, "침산지하차도 금지") + "/" + facAfter(9, 2, "서울요금소 지하차도") + "/" + facAfter(9, 1, "테헤란로"));
        eq("1.0.4 #83: TURN(4) / RAMP(7,8) named-only stay 0; SLIGHT(3) stays beside 85/84", "0/0/0/85/84",
                facAfter(4, 1, "침산지하차도") + "/" + facAfter(7, 1, "침산지하차도") + "/" + facAfter(8, 2, "침산지하차도") + "/" + facAfter(3, 1, "침산지하차도") + "/" + facAfter(3, 2, "침산지하차도"));
        eq("1.0.4 #83: CarPlay type 13/14 named-only -> 91/90/88/87", "91/90/88/87",
                Facility.icon(13, 0, 0, "", "침산지하차도", fi) + "/" + Facility.icon(14, 0, 0, "", "침산지하차도", fi)
                + "/" + Facility.icon(13, 0, 0, "", "아현고가차도", fi) + "/" + Facility.icon(14, 0, 0, "", "아현고가도로", fi));
        eq("0.7.1 aafac prop name <= 31", true, Word.PROP_AAFAC_ON.length() <= 31);
        // ---- 1.0.4 (154847 #2 + 160234): Word.join deduplication + 0-diff picture proof (CP & AA)
        final String K0 = "좌측 방향", K1 = "우측 방향", K2 = "좌회전", K3 = "우회전";
        final String KXS = "1;" + hex(K0) + ";" + hex(K1) + ";" + hex(K2) + ";" + hex(K3);
        Vals.set(null, null, null, null, WS, KXS);
        final Vals.W KW = Vals.w();
        // 1. Direction dedup matrix across all 4 Korean words
        String[][] dupCases = {
            // { word, name, want }
            { K3, "우회전", "우회전" },
            { K3, "우회전 후 강남대로", "우회전 후 강남대로" },
            { K3, "강남 방면 우회전", "강남 방면 우회전" },
            { K3, "우측방향", "우측방향" },
            { K3, "우측 방향 강남", "우측 방향 강남" },
            { K3, "오른쪽 강남대로", "오른쪽 강남대로" },
            { K3, "오른쪽 방향", "오른쪽 방향" },
            { K3, "우측으로 진입", "우측으로 진입" },
            { K3, "강남 우측", "강남 우측" },
            { K1, "우회전", "우회전" },
            { K1, "우측방향", "우측방향" },
            { K1, "강남 방면 오른쪽", "강남 방면 오른쪽" },
            { K2, "좌회전", "좌회전" },
            { K2, "시청 방면 좌회전", "시청 방면 좌회전" },
            { K2, "좌측방향", "좌측방향" },
            { K2, "좌측 방향 시청", "좌측 방향 시청" },
            { K2, "왼쪽 시청대로", "왼쪽 시청대로" },
            { K2, "왼쪽으로 진입", "왼쪽으로 진입" },
            { K0, "좌회전", "좌회전" },
            { K0, "좌측방향", "좌측방향" },
            { K0, "시청 방면 왼쪽", "시청 방면 왼쪽" },
            // Word-boundary protection: place names containing 좌측/우측 as substring must NOT be deduped!
            { K3, "우측교", K3 + " 우측교" },
            { K1, "신우측로", "우측 신우측로 방향" },
            { K2, "좌측동", K2 + " 좌측동" },
            { K0, "신좌측길", "좌측 신좌측길 방향" },
            // Opposite-side direction: NEVER guess or suppress immediate turn word!
            { K3, "좌회전 후 강남", K3 + " 좌회전 후 강남" },
            { K2, "우회전 후 시청", K2 + " 우회전 후 시청" },
            { K3, "좌회전 후 우회전", K3 + " 좌회전 후 우회전" },
            { K2, "우회전 후 좌회전", K2 + " 우회전 후 좌회전" },
            // Facility entry dedup (underpass & overpass)
            { Word.UNDER_ENTRY, "지하차도 진입", "지하차도 진입" },
            { Word.UNDER_ENTRY, "지하차도진입", "지하차도진입" },
            { Word.UNDER_ENTRY, "남산1호지하차도 진입", "남산1호지하차도 진입" },
            { Word.UNDER_ENTRY, "광안지하도로", Word.UNDER_ENTRY + " 광안지하도로" },
            { Word.OVER_ENTRY, "고가차도 진입", "고가차도 진입" },
            { Word.OVER_ENTRY, "아현고가차도진입", "아현고가차도진입" },
            { Word.OVER_ENTRY, "아현고가차도 진입", "아현고가차도 진입" },
            { Word.OVER_ENTRY, "아현고가차도", Word.OVER_ENTRY + " 아현고가차도" },
            { Word.OVER_ENTRY, "아현고가차도 진입로", Word.OVER_ENTRY + " 아현고가차도 진입로" },
            // Ordinary road names (231735: direction words -> "<side> <name> 방향", turn words unchanged)
            { K0, "북대구IC", "좌측 북대구IC 방향" },
            { K1, "북대구IC", "우측 북대구IC 방향" },
            { K2, "북대구IC", K2 + " 북대구IC" },
            { K3, "북대구IC", K3 + " 북대구IC" },
        };
        for (int i = 0; i < dupCases.length; i++) {
            eq("154847 join[" + i + "]: " + dupCases[i][0] + " + " + dupCases[i][1], dupCases[i][2], Word.join(KW, dupCases[i][0], dupCases[i][1]));
        }
        // 2. CP & AA hooks: dup=yes logged, NO road text logged, word= and fac= unchanged!
        setup();
        Vals.set(null, null, null, null, WS, KXS);
        P.put(Word.PROP_ON, "1");
        P.put(Word.PROP_AAFAC_ON, "1");
        tick();
        facts = new int[] { 6, 0, 0, 90, 1, 1, 200 };   // CP right turn -> 우회전
        eq("154847 cp dup: 우회전 + 강남 우회전 -> 강남 우회전", "강남 우회전", cp("강남 우회전"));
        eq("154847 cp dup log has dup=yes and word=turn-right, no road text", true,
                Word.sink.toString().contains("Word: proj=cp type=6 angle=90 word=turn-right dup=yes") && !Word.sink.toString().contains("강남"));
        eq("154847 aa dup: 우회전 + 강남 방면 우회전 -> 강남 방면 우회전", "강남 방면 우회전", Word.aa(6, 2, "강남 방면 우회전"));
        eq("154847 aa dup log has dup=yes and word=turn-right, no road text", true,
                Word.sink.toString().contains("Word: proj=aa event=6 side=2 word=turn-right dup=yes") && !Word.sink.toString().contains("강남"));

        // 3. 160234 #3: 0-diff picture proof across full (maneuver type x angle x road name) matrix for BOTH CP & AA!
        //    Verify facilityIcon, aaFacilityIcon, TurnsOut.cpFar, TurnsOut.aaFar produce ZERO differences vs raw Facility/Turns baseline,
        //    while ONLY display string differs on duplicate names!
        int[] cpTypes = { 1, 2, 3, 5, 6, 8, 9, 13, 14, 31, 32, 49, 50 };
        int[] cpAngles = { -90, -30, 0, 30, 90 };
        String[] matrixNames = {
            "북대구IC", "우회전", "강남 방면 우회전", "좌측방향", "우측교", "좌회전 후 강남",
            "지하차도 진입", "남산1호지하차도 진입", "광안지하도로", "침산지하차도 옆길",
            "아현고가차도 진입", "아현고가차도", "아현고가차도 옆길", "서울요금소", "침산지하차도 진입금지"
        };
        int cpChecked = 0, cpPicDiff = 0, cpTextDiff = 0;
        final int[] curFacts = new int[7];
        try {
            java.lang.reflect.Field lf = TurnsOut.class.getDeclaredField("leafia");
            lf.setAccessible(true);
            lf.set(null, WordTest.class);
            java.lang.reflect.Field mf = TurnsOut.class.getDeclaredField("factsM");
            mf.setAccessible(true);
            java.lang.reflect.Method tm = WordTest.class.getDeclaredMethod("testFacts", Object.class, Object.class, Object.class);
            tm.setAccessible(true);
            mf.set(null, tm);
        } catch (Throwable t) { throw new RuntimeException(t); }
        for (int ti = 0; ti < cpTypes.length; ti++) {
            for (int ai = 0; ai < cpAngles.length; ai++) {
                for (int ni = 0; ni < matrixNames.length; ni++) {
                    int t = cpTypes[ti], ang = cpAngles[ai];
                    String nm = matrixNames[ni];
                    int known = ang == 0 ? 0 : 1;
                    curFacts[0] = t; curFacts[1] = 0; curFacts[2] = 0; curFacts[3] = ang; curFacts[4] = known; curFacts[5] = 1; curFacts[6] = 200;
                    facts = curFacts;
                    int[] infoBase = new int[2];
                    int baseFac = Facility.icon(t, 0, known != 0 ? ang : 0, null, nm, infoBase, true, false);
                    String[] baseWhy = new String[1];
                    int baseTurn = Turns.cpFar(t, 0, 0, ang, known != 0, 1, 0, 99, true, baseWhy);
                    int baseFar = baseFac != 0 ? baseFac : baseTurn;
                    String baseW = baseFac != 0 && infoBase[1] == 1 ? (infoBase[0] == 1 ? Word.UNDER_ENTRY : Word.OVER_ENTRY) : Word.cpWord(KW, t, 0, ang, known != 0);
                    String baseJoin = (baseW == null) ? nm : ((baseW + " " + nm).length() <= Math.min(KW.max, Out.HUD_CHARS) ? (baseW + " " + nm) : nm);

                    String gotText = cp(nm);
                    int gotFac = Word.facilityIcon();
                    int gotFar = TurnsOut.cpFar(null, null, null, 0, 99);
                    cpChecked++;
                    if (gotFac != baseFac || gotFar != baseFar) cpPicDiff++;
                    if (!gotText.equals(baseJoin)) cpTextDiff++;
                }
            }
        }
        eq("160234 CP matrix (" + cpChecked + " cases): 0 picture diffs (facilityIcon & TurnsOut.cpFar), >0 text dedup diffs (" + cpTextDiff + ")",
                true, cpPicDiff == 0 && cpTextDiff > 0);

        int[] aaEvents = { 3, 4, 5, 6, 7, 8, 9, 14 };
        int[] aaSides = { 0, 1, 2 };
        int aaChecked = 0, aaPicDiff = 0, aaTextDiff = 0;
        for (int ei = 0; ei < aaEvents.length; ei++) {
            for (int si = 0; si < aaSides.length; si++) {
                for (int ni = 0; ni < matrixNames.length; ni++) {
                    int ev = aaEvents[ei], sd = aaSides[si];
                    String nm = matrixNames[ni];
                    int[] infoBase = new int[2];
                    int baseFac = Word.aaFacility(ev, sd, nm, infoBase);
                    int baseFar = baseFac != 0 ? baseFac : Turns.aaFar(ev, sd, 99);
                    String baseW = baseFac != 0 && infoBase[1] == 1 ? (infoBase[0] == 1 ? Word.UNDER_ENTRY : Word.OVER_ENTRY) : Word.aaWord(KW, ev, sd);
                    String baseJoin = (baseW == null) ? nm : ((baseW + " " + nm).length() <= Math.min(KW.max, Out.HUD_CHARS) ? (baseW + " " + nm) : nm);

                    String gotText = Word.aa(ev, sd, nm);
                    int gotFac = Word.aaFacilityIcon(ev, sd);
                    int gotFar = TurnsOut.aaFar(ev, sd, 99);
                    aaChecked++;
                    if (gotFac != baseFac || gotFar != baseFar) aaPicDiff++;
                    if (!gotText.equals(baseJoin)) aaTextDiff++;
                }
            }
        }
        eq("160234 AA matrix (" + aaChecked + " cases): 0 picture diffs (aaFacilityIcon & TurnsOut.aaFar), >0 text dedup diffs (" + aaTextDiff + ")",
                true, aaPicDiff == 0 && aaTextDiff > 0);

        // ---- 171315 #2: starts-with same side (even with opposite side later) & Korean verb/particle suffixes vs compound place names
        eq("171315 #2: 우회전 + 우회전 후 좌회전 -> dedup", "우회전 후 좌회전", Word.join(KW, "우회전", "우회전 후 좌회전"));
        eq("171315 #2: 좌회전 + 좌회전 후 우회전 -> dedup", "좌회전 후 우회전", Word.join(KW, "좌회전", "좌회전 후 우회전"));
        eq("171315 #2: 우회전 + 좌회전 후 우회전 -> keep (starts with opposite)", "우회전 좌회전 후 우회전", Word.join(KW, "우회전", "좌회전 후 우회전"));
        eq("171315 #2: 우회전 + 우회전하세요 -> dedup", "우회전하세요", Word.join(KW, "우회전", "우회전하세요"));
        eq("171315 #2: 우회전 + 우회전입니다 -> dedup", "우회전입니다", Word.join(KW, "우회전", "우회전입니다"));
        eq("171315 #2: 우회전 + 우회전후 강남 -> dedup", "우회전후 강남", Word.join(KW, "우회전", "우회전후 강남"));
        eq("171315 #2: 좌회전 + 좌회전삼거리 -> keep (place name)", "좌회전 좌회전삼거리", Word.join(KW, "좌회전", "좌회전삼거리"));
        eq("171315 #2: 우회전 + 우회전교차로 -> keep (place name)", "우회전 우회전교차로", Word.join(KW, "우회전", "우회전교차로"));
        eq("171315 #2: 지하차도 진입 + 침산지하차도 진입하세요 -> dedup", "침산지하차도 진입하세요", Word.join(KW, Word.UNDER_ENTRY, "침산지하차도 진입하세요"));
        eq("171315 #2: 고가차도 진입 + 고가차도로 진입 -> dedup", "고가차도로 진입", Word.join(KW, Word.OVER_ENTRY, "고가차도로 진입"));
        eq("171315 #2: 고가차도 진입 + 서부고가차도로 진입하세요 -> dedup", "서부고가차도로 진입하세요", Word.join(KW, Word.OVER_ENTRY, "서부고가차도로 진입하세요"));

        // ---- 171315 #1 (173535: event 7/side 2 carries "우회전" in WS): AA turn-identity sequence (TurnWait + Out.otherName use pre-dedup identity so dedup never collapses distinct turns)
        // Repro 1: 7/2 "강남대로" 400m -> 7/2 "우회전 강남대로" (turn msg still holds stale 400m) -> dist msg 1500m -> dist msg 1490m
        // Emitted distances MUST be 400, 1500, 1490 (identical to old code), NOT 400, 400, 1490! (Fails on 231624548 Out.java!)
        setup();
        Vals.set(null, null, null, null, WS, "1;" + hex("좌회전") + ";" + hex("우회전") + ";" + hex("유턴") + ";" + hex("직진"));
        P.put(Word.PROP_ON, "1");
        Out.reset();
        FakeMgr mgr = new FakeMgr();
        String s1 = Word.aa(7, 2, "강남대로");
        eq("171315 #1 seq1 step1 word attached", "우회전 강남대로", s1);
        Out.aaName(s1);
        eq("171315 #1 seq1 step1 own=true", true, Out.aaOwn(7, 2, 400));
        eq("171315 #1 seq1 step1 ruleC=true", true, Out.decide(7 * 16 + 2, 400, 1000L, 40));
        eq("171315 #1 seq1 step1 keep=true", true, Out.aaKeep(mgr));
        eq("171315 #1 seq1 step1 go=true", true, Out.aaGo(false));
        Out.aaNameSend(null);
        // Turn 2 arrives with name "우회전 강남대로" (deduped display == "우회전 강남대로", pre-dedup id == "우회전 우회전 강남대로" != "우회전 강남대로")
        // Still holding stale 400m from turn 1 -> TurnWait MUST see it as a DIFFERENT turn (own=false, WAIT!) so stale 400m is NOT emitted for turn 2!
        String s2 = Word.aa(7, 2, "우회전 강남대로");
        eq("171315 #1 seq1 s2 display deduped", "우회전 강남대로", s2);
        Out.aaName(s2);
        eq("171315 #1 seq1 s2 turnMsg w/ stale 400m -> own=false (WAIT, not merged with turn 1!)", false, Out.aaOwn(7, 2, 400));
        eq("171315 #1 seq1 s2 keep=false (held until own distance)", false, Out.aaKeep(mgr));
        eq("171315 #1 seq1 s2 go=false", false, Out.aaGo(false));
        // Distance message 1500m arrives for turn 2 -> own=true, otherName=true -> rule C accepts 1500m immediately (not rejected against 400m!)
        eq("171315 #1 seq1 s3 dist 1500m -> own=true", true, Out.aaOwn(7, 2, 1500));
        eq("171315 #1 seq1 s3 ruleC accepts 1500m", true, Out.decide(7 * 16 + 2, 1500, 2000L, 40));
        eq("171315 #1 seq1 s3 keep=true", true, Out.aaKeep(mgr));
        eq("171315 #1 seq1 s3 go=true", true, Out.aaGo(false));
        Out.aaNameSend(null);
        // Next distance 1490m arrives -> accepted
        eq("171315 #1 seq1 s4 dist 1490m -> own=true", true, Out.aaOwn(7, 2, 1490));
        eq("171315 #1 seq1 s4 ruleC accepts 1490m", true, Out.decide(7 * 16 + 2, 1490, 3000L, 40));

        // Repro 2: 7/2 "" 400m -> 7/2 "우회전" (stale 400m) -> 1500m -> 1490m
        Out.reset();
        String e1 = Word.aa(7, 2, "");
        eq("171315 #1 seq2 s1 word attached", "우회전", e1);
        Out.aaName(e1);
        eq("171315 #1 seq2 s1 own=true", true, Out.aaOwn(7, 2, 400));
        eq("171315 #1 seq2 s1 ruleC=true", true, Out.decide(7 * 16 + 2, 400, 1000L, 40));
        eq("171315 #1 seq2 s1 keep=true", true, Out.aaKeep(mgr));
        eq("171315 #1 seq2 s1 go=true", true, Out.aaGo(false));
        Out.aaNameSend(null);
        String e2 = Word.aa(7, 2, "우회전");
        eq("171315 #1 seq2 s2 display deduped", "우회전", e2);
        Out.aaName(e2);
        eq("171315 #1 seq2 s2 stale 400m -> own=false (WAIT!)", false, Out.aaOwn(7, 2, 400));
        eq("171315 #1 seq2 s2 keep=false", false, Out.aaKeep(mgr));
        eq("171315 #1 seq2 s2 go=false", false, Out.aaGo(false));
        eq("171315 #1 seq2 s3 dist 1500m -> own=true", true, Out.aaOwn(7, 2, 1500));
        eq("171315 #1 seq2 s3 ruleC accepts 1500m", true, Out.decide(7 * 16 + 2, 1500, 2000L, 40));
        eq("171315 #1 seq2 s3 keep=true", true, Out.aaKeep(mgr));
        eq("171315 #1 seq2 s3 go=true", true, Out.aaGo(false));
        Out.aaNameSend(null);
        eq("171315 #1 seq2 s4 dist 1490m -> own=true", true, Out.aaOwn(7, 2, 1490));
        eq("171315 #1 seq2 s4 ruleC accepts 1490m", true, Out.decide(7 * 16 + 2, 1490, 3000L, 40));

        // ---- 1.0.4 (owner 2026-12-29, 225220): facility entry wording order & true-direction prefix (overpass/underpass x CP/AA x left/right/unknown + edge cases)
        {
            setup();
            P.put(Word.PROP_ON, "1");
            P.put(Word.PROP_AAFAC_ON, "1");
            tick();

            // 1) All 5 table rows x overpass/underpass x left/right/unknown (CarPlay)
            String[][] kinds = {
                { "고가차도", "고가도로", "고가차도 진입", "아현고가차도", "아현고가도로", "아현고가차도 진입", "좌측 아현고가차도 진입", "우측 아현고가차도 진입", "고가차도 진입로", "아현고가차도, 북대구IC" },
                { "지하차도", "지하도로", "지하차도 진입", "침산지하차도", "침산지하도로", "침산지하차도 진입", "좌측 침산지하차도 진입", "우측 침산지하차도 진입", "지하차도 진입로", "침산지하차도, 북대구IC" }
            };
            for (int ki = 0; ki < kinds.length; ki++) {
                String tag = ki == 0 ? "over" : "under";
                String entry = kinds[ki][2];
                String named1 = kinds[ki][3];
                String named2 = kinds[ki][4];
                String withEntry = kinds[ki][5];
                String withLeft = kinds[ki][6];
                String withRight = kinds[ki][7];
                String jinipro = kinds[ki][8];
                String comma = kinds[ki][9];
                int expectLeftPic = ki == 0 ? 88 : 91;
                int expectRightPic = ki == 0 ? 87 : 90;

                // CarPlay left (type=13, keep left)
                facts = new int[] { 13, 0, 0, 0, 0, 1, 300 };
                Word.desc(null, entry); eq("225220 CP " + tag + " L named1", "좌측 " + named1 + " 진입", cp(named1)); eq("  pic", expectLeftPic, Word.facilityIcon());
                Word.desc(null, entry); eq("225220 CP " + tag + " L named2", "좌측 " + named2 + " 진입", cp(named2));
                Word.desc(null, entry); eq("225220 CP " + tag + " L withEntry", "좌측 " + withEntry, cp(withEntry));
                Word.desc(null, entry); eq("225220 CP " + tag + " L plain", "좌측 " + entry + " 침산교", cp("침산교"));
                Word.desc(null, entry); eq("225220 CP " + tag + " L empty", "좌측 " + entry, cp(""));
                Word.desc(null, entry); eq("225220 CP " + tag + " L alreadyLeft", withLeft, cp(withLeft));
                Word.desc(null, entry); eq("225220 CP " + tag + " L oppRight", withRight, cp(withRight));
                Word.desc(null, entry); eq("225220 CP " + tag + " L jinipro", "좌측 " + jinipro, cp(jinipro));
                Word.desc(null, entry); eq("225220 CP " + tag + " L comma", "좌측 " + comma, cp(comma));

                // CarPlay left by negative angle (type=3, angle=-25, known=1)
                facts = new int[] { 3, 0, 0, -25, 1, 1, 300 };
                Word.desc(null, entry); eq("225220 CP " + tag + " neg-angle", "좌측 " + named1 + " 진입", cp(named1));

                // CarPlay right (type=14, keep right)
                facts = new int[] { 14, 0, 0, 0, 0, 1, 300 };
                Word.desc(null, entry); eq("225220 CP " + tag + " R named1", "우측 " + named1 + " 진입", cp(named1)); eq("  pic", expectRightPic, Word.facilityIcon());
                Word.desc(null, entry); eq("225220 CP " + tag + " R withEntry", "우측 " + withEntry, cp(withEntry));
                Word.desc(null, entry); eq("225220 CP " + tag + " R plain", "우측 " + entry + " 침산교", cp("침산교"));
                Word.desc(null, entry); eq("225220 CP " + tag + " R empty", "우측 " + entry, cp(""));
                Word.desc(null, entry); eq("225220 CP " + tag + " R alreadyRight", withRight, cp(withRight));
                Word.desc(null, entry); eq("225220 CP " + tag + " R oppLeft", withLeft, cp(withLeft));

                // CarPlay unknown direction (type=3 straight, angle unknown) -> picture is 88/91 but NO "좌측"!
                facts = new int[] { 3, 0, 0, 0, 0, 1, 300 };
                Word.desc(null, entry); eq("225220 CP " + tag + " U named1 (pic 88/91, NO 좌측)", named1 + " 진입", cp(named1)); eq("  pic", expectLeftPic, Word.facilityIcon());
                Word.desc(null, entry); eq("225220 CP " + tag + " U withEntry", withEntry, cp(withEntry));
                Word.desc(null, entry); eq("225220 CP " + tag + " U plain", entry + " 침산교", cp("침산교"));
                Word.desc(null, entry); eq("225220 CP " + tag + " U empty", entry, cp(""));
                Word.desc(null, entry); eq("225220 CP " + tag + " U alreadyLeft", withLeft, cp(withLeft));
                Word.desc(null, entry); eq("225220 CP " + tag + " U jinipro", jinipro, cp(jinipro));
                Word.desc(null, entry); eq("225220 CP " + tag + " U comma", comma, cp(comma));

                // Android Auto left (ev=9 side=1), right (ev=9 side=2), unknown (ev=14 side=0 straight)
                eq("225220 AA " + tag + " L named1", "좌측 " + named1 + " 진입", Word.aa(9, 1, named1));
                eq("225220 AA " + tag + " L pic", expectLeftPic, Word.aaFacilityIcon(9, 1));
                eq("225220 AA " + tag + " L withEntry", "좌측 " + withEntry, Word.aa(4, 1, withEntry));
                eq("225220 AA " + tag + " L alreadyLeft", withLeft, Word.aa(4, 1, withLeft));
                eq("225220 AA " + tag + " L oppRight", withRight, Word.aa(4, 1, withRight));
                eq("225220 AA " + tag + " L jinipro", "좌측 " + jinipro, Word.aa(4, 1, jinipro));
                eq("225220 AA " + tag + " R named1", "우측 " + named1 + " 진입", Word.aa(9, 2, named1));
                eq("225220 AA " + tag + " R pic", expectRightPic, Word.aaFacilityIcon(9, 2));
                eq("225220 AA " + tag + " R withEntry", "우측 " + withEntry, Word.aa(4, 2, withEntry));
                eq("225220 AA " + tag + " U straight (pic 88/91, NO 좌측)", named1 + " 진입", Word.aa(14, 0, named1));
                eq("225220 AA " + tag + " U pic", expectLeftPic, Word.aaFacilityIcon(14, 0));
                eq("225220 AA " + tag + " U withEntry", withEntry, Word.aa(14, 0, withEntry));
            }

            // 2) Length limit (30 chars): drop direction first, then fall back to raw name; never cut name
            Vals.W w30 = new Vals.W();
            w30.words = new String[] { W0, W1, W2, W3 };
            w30.angle = 35;
            w30.max = 30;
            // 25 chars ending with 고가차도: "좌측 " + 25 + " 진입" = 31 > 30 -> drops "좌측 " -> 25 + " 진입" = 28 <= 30
            String n25 = "가나다라마바사아자차카타파하가나다라마바사고가차도"; // 25 chars
            eq("225220 len30: drop dir first (31->28)", n25 + " 진입", Word.joinFacilityEntry(w30, 2, -1, n25));
            // 29 chars ending with 고가차도: 29 + " 진입" = 32 > 30 -> raw name untouched (29 chars, never cut)
            String n29 = "가나다라마바사아자차카타파하가나다라마바사아자차가고가차도"; // 29 chars
            eq("225220 len30: still over -> raw name untouched", n29, Word.joinFacilityEntry(w30, 2, -1, n29));
            // Plain name 22 chars: "좌측 고가차도 진입 " (11) + 22 = 33 > 30; "고가차도 진입 " (8) + 22 = 30 <= 30
            String p22 = "가나다라마바사아자차카타파하가나다라마바사아"; // 22 chars
            eq("225220 len30: plain drop dir fits 30", "고가차도 진입 " + p22, Word.joinFacilityEntry(w30, 2, -1, p22));
            String p23 = p22 + "자"; // 23 chars -> 8 + 23 = 31 > 30 -> raw name untouched
            eq("225220 len30: plain over -> raw name untouched", p23, Word.joinFacilityEntry(w30, 2, -1, p23));
            // 234309: mid-string same-kind facility word -> direction only (no duplicate facility entry prefix)
            eq("234309 comma L", "좌측 아현고가차도, 북대구IC", Word.joinFacilityEntry(w30, 2, -1, "아현고가차도, 북대구IC"));
            eq("234309 comma U", "아현고가차도, 북대구IC", Word.joinFacilityEntry(w30, 2, 0, "아현고가차도, 북대구IC"));
            eq("234309 bangmyeon L", "좌측 아현고가도로 방면", Word.joinFacilityEntry(w30, 2, -1, "아현고가도로 방면"));
            eq("234309 bangmyeon R", "우측 아현고가도로 방면", Word.joinFacilityEntry(w30, 2, 1, "아현고가도로 방면"));
            eq("234309 jinipro L", "좌측 고가차도 진입로", Word.joinFacilityEntry(w30, 2, -1, "고가차도 진입로"));
            eq("234309 under comma L", "좌측 신천지하차도, 시청", Word.joinFacilityEntry(w30, 1, -1, "신천지하차도, 시청"));
            eq("234309 under bangmyeon R", "우측 광안지하도로 방면", Word.joinFacilityEntry(w30, 1, 1, "광안지하도로 방면"));
            eq("234309 under jinipro L", "좌측 지하차도 진입로", Word.joinFacilityEntry(w30, 1, -1, "지하차도 진입로"));

            // 3) Beside-road (form 2) & regular turns unchanged, and icon diff == 0
            facts = new int[] { 49, 0, 0, -45, 1, 1, 300 };
            Word.desc(null, "고가차도 옆길");
            eq("225220 beside-road unchanged", "아현고가차도", cp("아현고가차도"));
            eq("225220 beside-road pic 82", 82, Word.facilityIcon());

            // ---- 1.0.4 (owner 2026-12-29, 230401 [1]+[2]): "방향" overlap trimming + sided exit/fork/ramp words (CP 22/23/52/53, AA 7/8/9)
            Vals.W kw = new Vals.W();
            kw.cpType = new int[] { 31, 32, 1, 2 };
            kw.cpCode = new int[] { 2, 3, 4, 5 };
            kw.aaEvent = new int[] { 3, 4, 5 };
            kw.aaCode = new int[] { 0, 1, 1 };
            kw.words = new String[] { "좌측 방향", "우측 방향", "좌회전", "우회전" };
            kw.angle = 35;
            kw.max = 30;

            // [1] 230401 + 231735: full direction-word-after-name table (left & right), 방면/진입/출구/옆길, empty, same-side, opposite-side, turn words, length limit
            String[][] dirCases = {
                // Ordinary names -> "<side> <name> 방향"
                { "좌측 방향", "강남대로", "좌측 강남대로 방향" },
                { "우측 방향", "강남대로", "우측 강남대로 방향" },
                { "좌측 방향", "강남,서초", "좌측 강남,서초 방향" },
                { "우측 방향", "강남,서초", "우측 강남,서초 방향" },
                { "좌측 방향", "북대구IC", "좌측 북대구IC 방향" },
                { "우측 방향", "북대구IC", "우측 북대구IC 방향" },
                { "좌측 방향", "강남(삼성역)", "좌측 강남(삼성역) 방향" },
                // Already contains 방향 -> "<side> <name>" (no duplicate 방향)
                { "좌측 방향", "부산 방향", "좌측 부산 방향" },
                { "우측 방향", "부산 방향", "우측 부산 방향" },
                { "좌측 방향", "경부고속도로 부산방향", "좌측 경부고속도로 부산방향" },
                { "우측 방향", "경부고속도로 부산방향", "우측 경부고속도로 부산방향" },
                { "좌측 방향", "올림픽대로(잠실 방향)", "좌측 올림픽대로(잠실 방향)" },
                { "우측 방향", "올림픽대로(잠실 방향)", "우측 올림픽대로(잠실 방향)" },
                { "우측 방향", "1시 방향", "우측 1시 방향" },
                { "우측 방향", "우측교 방향", "우측 우측교 방향" },
                // Contains 방면 -> "<side> <name>" (no trailing 방향)
                { "좌측 방향", "강남대로 방면", "좌측 강남대로 방면" },
                { "우측 방향", "강남대로 방면", "우측 강남대로 방면" },
                { "좌측 방향", "부산 방면", "좌측 부산 방면" },
                { "우측 방향", "부산, 대구 방면", "우측 부산, 대구 방면" },
                // Ends with 진입 / 출구 / 옆길 / 측도 / 진출 / 합류 -> "<side> <name>" (no awkward trailing 방향)
                { "좌측 방향", "북대구IC 진입", "좌측 북대구IC 진입" },
                { "우측 방향", "북대구IC 진입", "우측 북대구IC 진입" },
                { "좌측 방향", "강남 출구", "좌측 강남 출구" },
                { "우측 방향", "강남 출구", "우측 강남 출구" },
                { "좌측 방향", "신천지하차도 옆길", "좌측 신천지하차도 옆길" },
                { "우측 방향", "신천지하차도 옆길", "우측 신천지하차도 옆길" },
                // Empty name -> "<word>"
                { "좌측 방향", "", "좌측 방향" },
                { "우측 방향", "", "우측 방향" },
                // Same-side already present -> name unchanged
                { "좌측 방향", "좌측 방향 부산 방향", "좌측 방향 부산 방향" },
                { "우측 방향", "우측 방향 부산", "우측 방향 부산" },
                // Opposite-side present -> "<word> <name>" unchanged
                { "좌측 방향", "우측 방향 후 부산 방향", "좌측 방향 우측 방향 후 부산 방향" },
                { "우측 방향", "좌회전 후 부산 방향", "우측 방향 좌회전 후 부산 방향" },
                // Turn words (좌회전 / 우회전) unchanged
                { "좌회전", "강남대로", "좌회전 강남대로" },
                { "우회전", "강남대로", "우회전 강남대로" },
                { "좌회전", "부산 방향", "좌회전 부산 방향" },
                { "우회전", "경부고속도로 부산방향", "우회전 경부고속도로 부산방향" },
            };
            for (int i = 0; i < dirCases.length; i++) {
                eq("231735 join(" + dirCases[i][0] + ", " + dirCases[i][1] + ")", dirCases[i][2], Word.join(kw, dirCases[i][0], dirCases[i][1]));
            }
            // Length limit (kw.max=30): drop trailing " 방향" first ("우측 " + 26 chars = 29 <= 30, with " 방향" = 32 > 30); if still > 30, raw name only!
            String len26 = "가나다라마바사아자차카타파하가나다라마바사아자차카타";   // 26 chars
            String len28 = "가나다라마바사아자차카타파하가나다라마바사아자차카타파하"; // 28 chars
            eq("231735 len limit: drops trailing 방향 first (right)", "우측 " + len26, Word.join(kw, "우측 방향", len26));
            eq("231735 len limit: drops trailing 방향 first (left)", "좌측 " + len26, Word.join(kw, "좌측 방향", len26));
            eq("231735 len limit: still over -> raw name only (right)", len28, Word.join(kw, "우측 방향", len28));
            eq("231735 len limit: still over -> raw name only (left)", len28, Word.join(kw, "좌측 방향", len28));

            // [2] CP 22/23/52/53 & AA 7/8/9 (side 1/2 -> direction word; side 0 / CP 8/9 -> null; junction != 0 -> null)
            eq("230401 [2] CP 22 (off_left) -> 좌측 방향", "좌측 방향", Word.cpWord(kw, 22, 0, 0, false));
            eq("230401 [2] CP 23 (off_right) -> 우측 방향", "우측 방향", Word.cpWord(kw, 23, 0, 0, false));
            eq("230401 [2] CP 52 (fork_left) -> 좌측 방향", "좌측 방향", Word.cpWord(kw, 52, 0, 0, false));
            eq("230401 [2] CP 53 (fork_right) -> 우측 방향", "우측 방향", Word.cpWord(kw, 53, 0, 0, false));
            eq("230401 [2] CP 8 (unsided exit) -> null", null, Word.cpWord(kw, 8, 0, 0, false));
            eq("230401 [2] CP 9 (unsided ramp) -> null", null, Word.cpWord(kw, 9, 0, 0, false));
            eq("230401 [2] CP 22 in roundabout -> null", null, Word.cpWord(kw, 22, 1, 0, false));
            eq("230401 [2] AA 7 left -> 좌측 방향", "좌측 방향", Word.aaWord(kw, 7, 1));
            eq("230401 [2] AA 7 right -> 우측 방향", "우측 방향", Word.aaWord(kw, 7, 2));
            eq("230401 [2] AA 7 unsided -> null", null, Word.aaWord(kw, 7, 0));
            eq("230401 [2] AA 8 left -> 좌측 방향", "좌측 방향", Word.aaWord(kw, 8, 1));
            eq("230401 [2] AA 8 right -> 우측 방향", "우측 방향", Word.aaWord(kw, 8, 2));
            eq("230401 [2] AA 8 unsided -> null", null, Word.aaWord(kw, 8, 0));
            eq("230401 [2] AA 9 left -> 좌측 방향", "좌측 방향", Word.aaWord(kw, 9, 1));
            eq("230401 [2] AA 9 right -> 우측 방향", "우측 방향", Word.aaWord(kw, 9, 2));
            eq("230401 [2] AA 9 unsided -> null", null, Word.aaWord(kw, 9, 0));

            // End-to-end CP & AA hook check across full 231735 table (left & right × CP & AA) + 0 facility picture diff
            Vals.set(null, null, null, null,
                    "1;55;31:2,32:3,1:4,2:5;3:0,4:1,5:1;30",
                    "1;" + hex("좌측 방향") + ";" + hex("우측 방향") + ";" + hex("좌회전") + ";" + hex("우회전"));
            P.put(Word.PROP_ON, "1");
            P.put(Word.PROP_AAFAC_ON, "1");
            tick();
            String[][] e2e = {
                { "강남대로", "좌측 강남대로 방향", "우측 강남대로 방향" },
                { "강남,서초", "좌측 강남,서초 방향", "우측 강남,서초 방향" },
                { "북대구IC", "좌측 북대구IC 방향", "우측 북대구IC 방향" },
                { "부산 방향", "좌측 부산 방향", "우측 부산 방향" },
                { "경부고속도로 부산방향", "좌측 경부고속도로 부산방향", "우측 경부고속도로 부산방향" },
                { "올림픽대로(잠실 방향)", "좌측 올림픽대로(잠실 방향)", "우측 올림픽대로(잠실 방향)" },
                { "강남대로 방면", "좌측 강남대로 방면", "우측 강남대로 방면" },
                { "북대구IC 진입", "좌측 북대구IC 진입", "우측 북대구IC 진입" },
                { "강남 출구", "좌측 강남 출구", "우측 강남 출구" },
                { "신천지하차도 옆길", "좌측 신천지하차도 옆길", "우측 신천지하차도 옆길" },
                { "", "좌측 방향", "우측 방향" },
            };
            for (int i = 0; i < e2e.length; i++) {
                // CarPlay: 22 (off_left), 23 (off_right), 52 (fork_left), 53 (fork_right), 1@30 (slight left), 2@30 (slight right)
                facts = new int[] { 22, 0, 0, 0, 0, 1, 300 };
                eq("231735 E2E CP22[" + i + "]", e2e[i][1], cp(e2e[i][0]));
                facts = new int[] { 23, 0, 0, 0, 0, 1, 300 };
                eq("231735 E2E CP23[" + i + "]", e2e[i][2], cp(e2e[i][0]));
                facts = new int[] { 52, 0, 0, 0, 0, 1, 300 };
                eq("231735 E2E CP52[" + i + "]", e2e[i][1], cp(e2e[i][0]));
                facts = new int[] { 53, 0, 0, 0, 0, 1, 300 };
                eq("231735 E2E CP53[" + i + "]", e2e[i][2], cp(e2e[i][0]));
                facts = new int[] { 1, 0, 0, -30, 1, 1, 300 };
                eq("231735 E2E CP1@30[" + i + "]", e2e[i][1], cp(e2e[i][0]));
                facts = new int[] { 2, 0, 0, 30, 1, 1, 300 };
                eq("231735 E2E CP2@30[" + i + "]", e2e[i][2], cp(e2e[i][0]));
                // Android Auto: 3 (slight), 7 (on_ramp), 8 (off_ramp), 9 (fork) × left(1) / right(2)
                int[] aaEvs = { 3, 7, 8, 9 };
                for (int eIdx = 0; eIdx < aaEvs.length; eIdx++) {
                    eq("231735 E2E AA" + aaEvs[eIdx] + "L[" + i + "]", e2e[i][1], Word.aa(aaEvs[eIdx], 1, e2e[i][0]));
                    eq("231735 E2E AA" + aaEvs[eIdx] + "R[" + i + "]", e2e[i][2], Word.aa(aaEvs[eIdx], 2, e2e[i][0]));
                }
            }
            facts = new int[] { 22, 0, 0, 0, 0, 1, 300 };
            cp("부산 방향");
            eq("230401 E2E CP 22 pic untouched (0)", 0, Word.facilityIcon());
            eq("230401 E2E AA 7 unsided + 부산 방향", "부산 방향", Word.aa(7, 0, "부산 방향"));
            eq("230401 E2E AA 4 left + 강남대로 (좌회전 kept)", "좌회전 강남대로", Word.aa(4, 1, "강남대로"));
            eq("230401 E2E AA 4 right + 부산 방향 (우회전 kept)", "우회전 부산 방향", Word.aa(4, 2, "부산 방향"));
            // AA 8 right + 망향휴게소 (restArea=1) -> facility pic 183 unchanged
            P.put(Word.PROP_RAREA_ON, "1");
            eq("230401 E2E AA 8 right rest-area pic 183 unchanged", 183, facAfter(8, 2, "망향휴게소"));
            P.remove(Word.PROP_RAREA_ON);
        }

        System.out.println("word: " + ok + " ok, " + bad + " bad");
        if (bad != 0) System.exit(1);
    }

    static final class FakeMgr {
        FakeH mClusterHandler = new FakeH();
    }
    public static final class FakeH {
        public boolean postDelayed(Runnable r, long ms) { return true; }
        public void removeCallbacks(Runnable r) {}
        public Object obtainMessage(int what, int arg1, int arg2) { return new Object(); }
        public void dispatchMessage(Object m) {}
    }

    /** Word.aa with this name, then the picture for the event / side */
    static int facAfter(int event, int side, String name) {
        Word.aa(event, side, name);
        return Word.aaFacilityIcon(event, side);
    }

    static int count(String s, String what) {
        int n = 0, i = 0;
        while ((i = s.indexOf(what, i)) >= 0) { n++; i += what.length(); }
        return n;
    }
}

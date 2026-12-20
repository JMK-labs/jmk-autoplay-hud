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
        eq("A2: a right entry -> the word and 90", "지하차도 진입 X", cp("X"));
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
        eq("A2: the words only in the road name (no description) -> the entry word", "지하차도 진입 침산지하차도", cp("침산지하차도"));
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
        eq("aafac on: the entry word replaces the turn word", Word.UNDER_ENTRY + " " + under, Word.aa(4, 2, under));
        eq("aafac on: underpass entry right 90 for TURN right", 90, Word.aaFacilityIcon(4, 2));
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
        eq("0.7.1 aafac prop name <= 31", true, Word.PROP_AAFAC_ON.length() <= 31);
        System.out.println("word: " + ok + " ok, " + bad + " bad");
        if (bad != 0) System.exit(1);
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

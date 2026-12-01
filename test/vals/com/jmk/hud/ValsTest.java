package com.jmk.hud;

import java.util.HashMap;

/**
 * jmk-autoplay-hud 0.3.17: the reader of the values the local JMK service hands over (Vals) on the JVM, with arbitrary values: when each slot is read, what is a usable slot and what is not,
 * the counting lines. java com.jmk.hud.ValsTest
 */
public final class ValsTest {
    static int ok, bad;
    static final HashMap<String, String> P = new HashMap<String, String>();
    static int reads;

    static void eq(String what, Object want, Object got) {
        boolean same = want == null ? got == null : want.equals(got);
        if (same) ok++; else { bad++; System.out.println("FAIL " + what + ": want " + want + " got " + got); }
    }

    static int count(String s, String w) {
        int n = 0, i = 0;
        while ((i = s.indexOf(w, i)) >= 0) { n++; i += w.length(); }
        return n;
    }

    static final String A = "1;500;200;150;4;6,9;10;20", L = "1;300;1;0;2;3;1", R = "1;1;11;12;1300", S = "1;120;40;600;20;10;100;50;500;120;5";
    static final String W = "1;40;1:0,2:1,3:2,4:3,5:4,6:5;1:0,2:1;25", X = "1;ac00;b098;b2e4;b77c";

    static void put() {
        P.put(Vals.NAMES[0], A); P.put(Vals.NAMES[1], L); P.put(Vals.NAMES[2], R); P.put(Vals.NAMES[3], S); P.put(Vals.NAMES[4], W); P.put(Vals.NAMES[5], X);
    }

    public static void main(String[] args) {
        Vals.prop = new Vals.Prop() { public String get(String k) { reads++; String v = P.get(k); return v == null ? "" : v; } };
        Vals.sink = new StringBuilder();
        // the names: at most 31 characters, one letter after the common start
        boolean names = Vals.NAMES.length == 6;
        for (int i = 0; i < Vals.NAMES.length; i++) names &= Vals.NAMES[i].length() <= 31 && Vals.NAMES[i].startsWith("persist.");
        eq("six property names, each of at most 31 characters", true, names);

        // slot a is read when a connection is set up, and only then
        Vals.forget(); put(); reads = 0; Vals.sink.setLength(0);
        Vals.connect();
        eq("connect: one property read", 1, reads);
        eq("connect: slot a counted usable", 1, count(Vals.sink.toString(), "EVT vals slot=a got=1 seq="));
        eq("connect: the other slots not read", 0, count(Vals.sink.toString(), "slot=l"));
        Vals.A a = Vals.a();
        eq("slot a: the fields", true, a != null && a.width == 500 && a.stockDpi == 200 && a.dpi == 150 && a.mode == 4 && a.ch0 == 6 && a.ch1 == 9 && a.floor == 10 && a.frames == 20);
        P.put(Vals.NAMES[0], "1;600;200;150;4;6,9;10;20");
        eq("the slot is kept: a changed property is not looked at while the connection lives", 500, Vals.a().width);
        Vals.connect();
        eq("the next connection reads it again", 600, Vals.a().width);

        // slots l r s w x are read when a guidance starts
        Vals.forget(); put(); reads = 0; Vals.sink.setLength(0);
        Vals.guidance();
        eq("guidance: five slots, seven properties are not read (w and x are two)", 5, reads);
        String log = Vals.sink.toString();
        eq("guidance: one counting line per slot, all usable", 5, count(log, "got=1"));
        eq("guidance: the lines name the slots", true, log.contains("slot=l ") && log.contains("slot=r ") && log.contains("slot=s ") && log.contains("slot=w ") && log.contains("slot=x "));
        Vals.L l = Vals.l();
        eq("slot l: the fields, the lead is the wait when the field is not there", true, l != null && l.wait == 300 && l.stale && !l.far && l.farCur == 2 && l.farIdx == 3 && l.hold && l.lead == 300);
        P.put(Vals.NAMES[1], "1;300;1;0;2;3;1;450");
        Vals.guidance();
        eq("slot l with the optional eighth field: the lead", 450, Vals.l().lead);
        Vals.R r = Vals.r();
        eq("slot r: the fields", true, r != null && r.on && r.near == 11 && r.margin == 12 && r.maxDt == 1300);
        Vals.S s = Vals.s();
        eq("slot s: the fields", true, s != null && s.fixed == 120 && s.min == 40 && s.max == 600 && s.step == 20 && s.lowKmh == 10 && s.lowM == 100 && s.highKmh == 50 && s.highM == 500 && s.maxKmh == 120 && s.kmhStep == 5);
        Vals.W w = Vals.w();
        eq("slots w and x: the angle, the longest line, the tables and the words", true, w != null && w.angle == 40 && w.max == 25 && w.cpType.length == 6 && w.aaEvent.length == 2 && w.words[0].equals("가") && w.words[3].equals("라"));

        // a slot asked for before anything was read is read then, once
        Vals.forget(); reads = 0; Vals.sink.setLength(0);
        Vals.s(); Vals.s(); Vals.r();
        eq("a rule that asks early: the guidance slots are read once", 5, reads);

        // an empty slot is not there; the others stay
        Vals.forget(); put(); P.put(Vals.NAMES[2], ""); Vals.sink.setLength(0);
        Vals.guidance();
        eq("an empty slot r: not there, counted got=0", true, Vals.r() == null && count(Vals.sink.toString(), "slot=r got=0") == 1);
        eq("  the others are there", true, Vals.l() != null && Vals.s() != null && Vals.w() != null);

        // not usable: another format, a wrong number of fields, a field that is not a plain number, numbers that do not fit together, more characters than a property holds
        String[] badA = { "2;500;200;150;4;6,9;10;20", "1;500;200;150;4;6,9;10", "1;500;200;150;4;6,9;10;20;1", "1;0;200;150;4;6,9;10;20", "1;500;0;150;4;6,9;10;20", "1;500;200;250;4;6,9;10;20", "1;500;200;150;4;6;10;20", "1;500;200;150;4;6,9;0;20", "1;500;200;150;4;6,9;10;5", "1;500;200;1x0;4;6,9;10;20", "1;500;200;-1;4;6,9;10;20", "1;5000000;200;150;4;6,9;10;20", "1;500;200;150;4;6,9;10;20 " };
        boolean allOff = true;
        for (int i = 0; i < badA.length; i++) { if (Vals.parseA(badA[i]) != null) { allOff = false; System.out.println("not off: " + badA[i]); } }
        eq("slot a: every one of those is not there", true, allOff);
        String[] badL = { "1;300;2;0;2;3;1", "1;300;1;2;2;3;1", "1;300;1;0;2;3;2", "1;300;1;0;2;3", "1;300;1;0;2;3;1;5;6", "1;x;1;0;2;3;1", "1;300;1;0;-2;3;1" };
        allOff = true;
        for (int i = 0; i < badL.length; i++) { if (Vals.parseL(badL[i]) != null) { allOff = false; System.out.println("not off: " + badL[i]); } }
        eq("slot l: a flag over 1, a wrong number of fields, a field that is not a number: not there", true, allOff);
        StringBuilder longv = new StringBuilder("1;");
        while (longv.length() < 92) longv.append('1');
        Vals.forget(); put(); P.put(Vals.NAMES[0], longv.toString()); Vals.connect();
        eq("a value of more characters than a property holds: not there", null, Vals.a());
        StringBuilder pairs = new StringBuilder("1:0");
        while (("1;40;" + pairs + ";1:0;25").length() < 91 - 4) pairs.append(",1:0");
        String maxW = "1;40;" + pairs + ";1:0;25";
        while (maxW.length() < 91) maxW = "1;40;" + pairs.append("0") + ";1:0;25";
        Vals.forget(); put(); P.put(Vals.NAMES[4], maxW); Vals.guidance();
        eq("a value of exactly the most a property holds is read (the slot w of " + maxW.length() + " characters)", true, maxW.length() == 91 && Vals.w() != null);
        P.put(Vals.NAMES[4], maxW + "0"); Vals.forget(); Vals.guidance();
        eq("one character more: not there", null, Vals.w());

        // no properties at all
        Vals.forget(); P.clear(); Vals.guidance(); Vals.connect();
        eq("nothing set: no slot is there", true, Vals.a() == null && Vals.l() == null && Vals.r() == null && Vals.s() == null && Vals.w() == null);
        eq("the number reader takes plain digits only", true, Vals.num("0") == 0 && Vals.num("123456") == 123456 && Vals.num("1234567") < 0 && Vals.num("-1") < 0 && Vals.num("1 ") < 0 && Vals.num("") < 0 && Vals.num(null) < 0 && Vals.num("0x1") < 0);

        System.out.println("vals: " + ok + " ok, " + bad + " bad");
        if (bad != 0) System.exit(1);
    }
}

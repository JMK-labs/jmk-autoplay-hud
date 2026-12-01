package com.jmk.hud;

import java.util.ArrayList;

/** jmk-autoplay-hud 0.3.19: the text compare of TextLog (the HUD frame's road name against the cluster's) on the Mac JVM. No text may ever reach a log line. */
public final class TextLogTest {
    static int ok, bad;

    static void eq(String what, Object want, Object got) {
        boolean same = want == null ? got == null : want.equals(got);
        if (same) ok++; else { bad++; System.out.println("FAIL " + what + ": want " + want + " got " + got); }
    }

    static long t;

    static ArrayList<String> cmp() {
        ArrayList<String> r = new ArrayList<String>();
        synchronized (android.util.Log.LINES) {
            for (String l : android.util.Log.LINES) if (l.startsWith("EVT text-cmp ")) r.add(l);
        }
        return r;
    }

    static void fresh() {
        TextLog.resetForTest();
        synchronized (android.util.Log.LINES) { android.util.Log.LINES.clear(); }
        t = 100000L;
        TextLog.clock = new TextLog.Clock() { public long now() { return t; } };
    }

    public static void main(String[] a) {
        // the same text on both
        fresh();
        TextLog.cross("서울로");
        t += 20;
        TextLog.hud("서울로", 6);
        ArrayList<String> c = cmp();
        eq("same: one line", 1, c.size());
        eq("same: shape", "EVT text-cmp res=same hl=3 cl=3 cap=0 hr=0 cr=0 hb=0 cb=0", c.size() > 0 ? c.get(0).replaceAll(" seq=[0-9]+ pid=4242$", "") : null);

        // the maneuver word in front on the cluster side only (hud first, then cross)
        fresh();
        TextLog.hud("예단포1로", 10);
        t += 10;
        TextLog.cross("우회전 예단포1로");
        c = cmp();
        eq("prefix: one line", 1, c.size());
        eq("prefix: shape", "EVT text-cmp res=prefix hl=5 cl=9 cap=0 hr=0 cr=0 hb=0 cb=0", c.size() > 0 ? c.get(0).replaceAll(" seq=[0-9]+ pid=4242$", "") : null);

        // a different character in the middle (a hangul syllable with another vowel): index, count, code distance and kinds, no character
        fresh();
        TextLog.cross("천안IC");
        t += 5;
        TextLog.hud("찬안IC", 8);
        c = cmp();
        eq("diff: one line", 1, c.size());
        eq("diff: shape", "EVT text-cmp res=diff hl=4 cl=4 cap=0 hr=0 cr=0 hb=0 cb=0 at=0 sfx=3 d=1 dx=-112 ka=H kb=H", c.size() > 0 ? c.get(0).replaceAll(" seq=[0-9]+ pid=4242$", "") : null);
        for (String l : c) { eq("no Hangul in the line", false, l.matches(".*[\\uAC00-\\uD7A3].*")); }

        // the end of the hud text doubled
        fresh();
        TextLog.cross("천안IC");
        t += 5;
        TextLog.hud("천안ICIC", 12);
        c = cmp();
        eq("doubled end: shape", "EVT text-cmp res=diff hl=6 cl=4 cap=0 hr=1 cr=0 hb=0 cb=0 at=4 sfx=2 d=0 dx=0 ka=- kb=-", c.size() > 0 ? c.get(0).replaceAll(" seq=[0-9]+ pid=4242$", "") : null);

        // one text is the start of the other (the last character is missing)
        fresh();
        TextLog.cross("예단포1로");
        t += 5;
        TextLog.hud("예단포1", 8);
        c = cmp();
        eq("last char missing: shape", "EVT text-cmp res=diff hl=4 cl=5 cap=0 hr=0 cr=0 hb=0 cb=0 at=4 sfx=0 d=0 dx=0 ka=- kb=-", c.size() > 0 ? c.get(0).replaceAll(" seq=[0-9]+ pid=4242$", "") : null);

        // a replacement character and a control character are told, the cap (more than 78 bytes before the cap) too
        fresh();
        TextLog.cross("a�b");
        t += 5;
        TextLog.hud("a�b", 90);
        c = cmp();
        eq("bad + cap: shape", "EVT text-cmp res=same hl=3 cl=3 cap=1 hr=0 cr=0 hb=1 cb=1", c.size() > 0 ? c.get(0).replaceAll(" seq=[0-9]+ pid=4242$", "") : null);

        // the two texts too far apart are not compared
        fresh();
        TextLog.cross("가나다");
        t += TextLog.PAIR_MS + 1;
        TextLog.hud("가나다", 6);
        eq("far apart: no line", 0, cmp().size());

        // a pair is compared once; the same result is not written twice; a new one is
        fresh();
        TextLog.cross("가나다");
        t += 5;
        TextLog.hud("가나다", 6);
        t += 5;
        TextLog.hud("가나다", 6);
        eq("compared once", 1, cmp().size());
        t += 100;
        TextLog.cross("가나다");
        t += 5;
        TextLog.hud("가나다", 6);
        eq("same result not written twice", 1, cmp().size());
        t += 100;
        TextLog.cross("라마바사");
        t += 5;
        TextLog.hud("라마바사", 8);
        eq("a new shape is written", 2, cmp().size());

        // null texts never throw
        fresh();
        TextLog.cross(null);
        TextLog.hud(null, -1);
        eq("null: no line", 0, cmp().size());

        // the runaway guard
        fresh();
        for (int i = 0; i < TextLog.MAX_LINES + 50; i++) {
            StringBuilder b = new StringBuilder();
            for (int k = 0; k <= i % 30; k++) b.append('가');
            b.append(i);
            TextLog.cross(b.toString());
            t += 5;
            TextLog.hud(b.toString().substring(0, b.length() - 1), 4);
            t += 4000;
        }
        eq("guard", TextLog.MAX_LINES, cmp().size());

        System.out.println("textcmp: " + ok + " ok, " + bad + " bad");
        if (bad > 0) System.exit(1);
    }
}

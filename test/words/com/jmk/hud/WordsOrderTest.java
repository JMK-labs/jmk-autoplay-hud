package com.jmk.hud;

import java.io.File;
import java.io.FileOutputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * jmk-autoplay-hud 0.3.19.4: the fleet line "EVT cp-desc ... w= r=" through the real Word.cp: the masks are those of the SAME message's description and road name
 * (0.3.19.3 wrote the previous message's, and none on the first line). The word list here is the test's own.
 */
public final class WordsOrderTest {
    static int ok, bad;
    static int[] facts;

    static void eq(String w, Object want, Object got) {
        if (String.valueOf(want).equals(String.valueOf(got))) ok++;
        else { bad++; System.out.println("FAIL " + w + ": want " + want + " got " + got); }
    }

    static String descLine(int n) {
        int i = 0;
        for (String l : Word.sink.toString().split("\n")) if (l.startsWith("EVT cp-desc ") && i++ == n) return l.replaceAll(" seq=.*$", "");
        return null;
    }

    public static void main(String[] a) throws Exception {
        File f = File.createTempFile("words", ".txt");
        f.deleteOnExit();
        FileOutputStream o = new FileOutputStream(f);
        o.write("가나\n다라\n".getBytes("UTF-8"));
        o.close();
        Words.WORDS = f.getPath();
        final Map<String, String> p = new HashMap<String, String>();
        p.put("persist.gen5w.hud.word.on", "1");
        Trig.clock = 1000000L;
        Trig.env = new Trig.Env() {
            public int kmh() { return 50; }
            public String prop(String k) { String v = p.get(k); return v == null ? "" : v; }
        };
        Word.facts = new Word.Facts() { public int[] get(Object u, Object x, Object b) { return facts; } };
        Word.sink = new StringBuilder();
        Word.reset();

        facts = new int[] { 2, 0, 0, 0, 0, 1, 100 };
        Word.desc(null, "가나 푸푸");
        Word.cp(null, null, null, "쿠쿠");
        eq("first line: its own masks", "EVT cp-desc kind=none road=none app=unknown type=2 angle=none w=1 r=0", descLine(0));
        Trig.clock += 1000L;
        facts = new int[] { 3, 0, 0, 0, 0, 1, 100 };
        Word.desc(null, "다라 푸푸");
        Word.cp(null, null, null, "가나");
        eq("second line: its own masks, not the first's", "EVT cp-desc kind=none road=none app=unknown type=3 angle=none w=2 r=1", descLine(1));

        if (bad == 0) System.out.println("words order: all " + ok + " passed");
        else System.out.println("words order: " + bad + " FAILED, " + ok + " passed");
        if (bad != 0) System.exit(1);
    }
}

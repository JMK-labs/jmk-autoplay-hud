package com.jmk.hud;

import java.util.HashMap;

/**
 * jmk-autoplay-hud 0.8.5 on the Mac JVM (test/jvm/run-jvm.sh runs it): CarPlay, the frame waits for the new maneuver's own distance (hud_cpwait, on as shipped). The patterns are the field's
 * (12-23, 1,045 index changes of 41 cars): index and metres only. An update runs as u.a has it: Word.cp (the road name), TurnsOut.cpFar (0 = nothing goes out), LeafiaCpStandard.format.
 */
public final class CpWaitTest {
    static int ok, bad;
    static final HashMap<String, String> P = new HashMap<String, String>();
    static int[] facts;
    /** the stock route guidance object: Near reads its maneuver list bd by name */
    static final class FakeC { int[] bd = { 0 }; }

    static FakeC c;
    static StringBuilder out;

    /** the stock's update method and the main looper: the limit is kept, silence() lets it run (FrameWaitWalkTest walks the orders) */
    static final class Run implements Near.CpRun {
        Runnable last;
        boolean can = true, ours = true;
        int ran;
        public boolean can(Object u) { return can; }
        public boolean post(Runnable r, long ms) { eq("the limit", 3000L, ms); last = r; return true; }
        public boolean ours() { return ours; }
        public void run(Object u, Object id, Object x) { ran++; frame(c.bd[0], facts[6], "r" + c.bd[0]); }
    }

    static Run run;

    static void eq(String what, Object want, Object got) {
        if (want == null ? got == null : want.equals(got)) ok++;
        else { bad++; System.out.println("FAIL  " + what + ": want [" + want + "], got [" + got + "]"); }
    }

    static void start(String... on) {
        P.clear();
        for (String k : on) P.put(k, "1");
        CpDist.reset();
        Out.reset();
        Near.cpReset();
        Near.cpd0Forget();
        Near.cpWaitForget();
        Near.clock = 10000L;
        c = new FakeC();
        out = new StringBuilder();
        Near.cpRun = run = new Run();
    }

    /** one update ms after the last one: the frame that goes out "index:metres name", or "-" */
    static void upd(long ms, int idx, int metres, String name) {
        Near.clock += ms;
        frame(idx, metres, name);
    }

    /** u.a */
    static void frame(int idx, int metres, String name) {
        c.bd = new int[] { idx };
        facts = new int[] { 2, 0, 0, 0, 0, 1, metres };
        String road = Word.cp("u", "id", c, name);
        String f;
        if (TurnsOut.cpFar("u", "id", c, 0, 65) == 0) f = "- " + road;
        else {
            Near.cp(c, facts, metres);
            f = idx + ":" + metres + " " + road;
        }
        out.append(out.length() == 0 ? "" : ", ").append(f);
    }

    static String run(int[][] seq) {
        for (int[] s : seq) upd(s.length > 2 ? s[2] : 300, s[0], s[1], "r" + s[0]);
        return out.toString();
    }

    public static void main(String[] a) {
        CpDist.setPropSource(new CpDist.PropSource() { public String get(String k) { String v = P.get(k); return v == null ? "" : v; } });
        Trig.env = new Trig.Env() { public int kmh() { return 50; } public String prop(String k) { String v = P.get(k); return v == null ? "" : v; } };
        Word.facts = new Word.Facts() { public int[] get(Object u, Object x, Object y) { return facts; } };
        int[][] left = { { 9, 60 }, { 9, 40 }, { 9, 24 }, { 12, 11 }, { 12, 11 }, { 12, 1800 }, { 12, 1790 } };
        int[][] old = { { 4, 300 }, { 4, 280 }, { 5, 280 }, { 5, 940 }, { 5, 930 } };
        int[][] none = { { 4, 40 }, { 4, 14 }, { 5, -1 }, { 5, -1 }, { 5, 700 }, { 5, -1 }, { 5, 690 } };
        start();
        eq("the rest of the old segment under the new index: the shown frame and name stay until the new distance", "9:60 r9, 9:40 r9, 9:24 r9, - r9, - r9, 12:1800 r12, 12:1790 r12", run(left));
        eq("  two updates waited", 2, Near.nCpWait);
        start();
        eq("the old distance again under the new index", "4:300 r4, 4:280 r4, - r4, 5:940 r5, 5:930 r5", run(old));
        start();
        eq("no distance in the update that changes the index; later ones without it are the shown maneuver's own", "4:40 r4, 4:14 r4, - r4, - r4, 5:700 r5, 5:-1 r5, 5:690 r5", run(none));
        start();
        eq("the first maneuver of a route has nothing to wait behind", "4:-1 r4, 4:500 r4", run(new int[][] { { 4, -1 }, { 4, 500 } }));
        start();
        eq("the last limit: after 3 s the frame goes out as it is", "4:14 r4, - r4, - r4, 5:-1 r5, 5:600 r5", run(new int[][] { { 4, 14 }, { 5, -1 }, { 5, -1, 1500 }, { 5, -1, 1600 }, { 5, 600 } }));
        start();
        eq("another index while waiting: that one's distance counts", "4:14 r4, - r4, 6:900 r6", run(new int[][] { { 4, 14 }, { 5, -1 }, { 6, 900 } }));
        // the phone names the next maneuver and says no more (a red light: 25 to 39 s in the field)
        start();
        run(new int[][] { { 4, 14 }, { 5, 14 } });
        Near.clock += 3000L;
        run.last.run();
        eq("silence: the limit brings the frame itself", "4:14 r4, - r4, 5:14 r5", out.toString());
        run.last.run();
        eq("  once", 1, run.ran);
        start();
        run(new int[][] { { 4, 14 }, { 5, 14 } });
        run.ours = false;
        Near.clock += 3000L;
        run.last.run();
        eq("  not while another has the display", "4:14 r4, - r4 0", out + " " + run.ran);
        start();
        run.can = false;
        eq("  a stock without that method: nothing waits (0.8.4)", "4:14 r4, 5:14 r5", run(new int[][] { { 4, 14 }, { 5, 14 } }));
        // one wait, one clock, whatever its updates look like (Gemini, M5)
        start();
        eq("old metres, then none, then old: 3 s in all", "4:14 r4, - r4, - r4, 5:14 r5", run(new int[][] { { 4, 14 }, { 5, 14 }, { 5, -1, 2500 }, { 5, 14, 500 } }));
        // the route is made again
        start();
        run(new int[][] { { 4, 14 }, { 5, -1 } });
        facts = new int[] { 2, 0, 0, 0, 0, 5, -1 };
        Word.cp("u", "id", c, "x");
        eq("rerouting: no wait", true, TurnsOut.cpFar("u", "id", c, 0, 65) != 0);
        // the switch
        start(Near.P_CPWAIT_OFF);
        eq("hud_cpwait=0: 0.8.4, every update goes out as it is", "9:60 r9, 9:40 r9, 9:24 r9, 12:11 r12, 12:11 r12, 12:1800 r12, 12:1790 r12", run(left));
        // both switches: the held update is judged once
        start(Near.P_CPD0_ON);
        eq("with hud_cpd0 on (as the server has it): the same", "9:60 r9, 9:40 r9, 9:24 r9, - r9, - r9, 12:1800 r12, 12:1790 r12", run(left));
        eq(Near.P_CPWAIT_OFF + " fits KitKat", true, Near.P_CPWAIT_OFF.length() <= 31);
        System.out.println("cpwait: " + ok + " ok, " + bad + " bad");
    }
}

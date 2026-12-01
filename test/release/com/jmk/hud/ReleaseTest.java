package com.jmk.hud;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.io.BufferedReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * jmk-autoplay-hud 0.3.12: the passed-maneuver release. java com.jmk.hud.ReleaseTest <fixtures dir>
 *  - the 8 real "stuck-near" captures (test/fixtures/stuck-near-8.txt): each guide line is replayed as the phone's updates (a metre value that repeats is the phone NOT updating), the speed is the
 *    line's kmh held until the next line, the rule runs once a second; the switch off writes "EVT release rel=would", on writes rel=done and calls the three clearing calls
 *  - a new distance, speed 0, no speed reading, a far maneuver, the end of the guidance, no cluster (the switch on but the call fails), a failing call that throws.
 */
public final class ReleaseTest {
    static int ok, bad;

    static void check(String what, boolean good) {
        if (good) { ok++; } else { bad++; System.out.println("FAIL " + what); }
    }

    static final HashMap<String, String> P = new HashMap<String, String>();
    static int kmh;
    static int clears;
    static boolean laneOn;
    static int laneClears;
    static boolean clearOk = true;

    static void setup(boolean on) {
        Trig.reset();
        Release.forget();
        Release.noTicker = true;
        Release.sink = new StringBuilder();
        Trig.sink = new StringBuilder();
        P.clear();
        if (on) P.put(Release.PROP_ON, "1");
        kmh = -1;
        clears = 0;
        laneOn = false;
        laneClears = 0;
        clearOk = true;
        Trig.env = new Trig.Env() {
            public int kmh() { return kmh; }

            public String prop(String key) { return P.get(key); }
        };
        Release.act = new Release.Act() {
            public boolean clear() { clears++; return clearOk; }

            public boolean laneShown() { return laneOn; }

            public boolean clearLane() { laneClears++; return true; }
        };
        Trig.clock = 1000000L;
    }

    static void at(long ms) { Trig.clock = ms; }

    /** one capture's lines: {t, metres, kmh} plus the projection and the kind */
    static final class Cap {
        String proj = "aa", kind = "left";
        List<long[]> g = new ArrayList<long[]>();
    }

    static List<Cap> load(File f) throws Exception {
        List<Cap> r = new ArrayList<Cap>();
        BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
        String l;
        Cap c = null;
        while ((l = in.readLine()) != null) {
            if (l.startsWith("# capture")) { c = new Cap(); r.add(c); continue; }
            if (c == null || !l.startsWith("g ")) continue;
            String[] w = l.split(" ");
            c.proj = w[3];
            c.kind = w[4];
            c.g.add(new long[] { Long.parseLong(w[1]), Long.parseLong(w[5]), Long.parseLong(w[6]) });
        }
        in.close();
        return r;
    }

    /**
     * Replays one capture: every second from the first line to 90 s after the last line; at a second with a guide line whose metres differ from the line before, the phone's update comes (Trig.update);
     * the speed is the last line's kmh. Returns {seconds after the last distance arrived at which the rule fired (-1 none), the metres of that distance (-1 none),
     * seconds from that distance to the next different one (-1 none)}.
     */
    static long[] replay(Cap c, boolean on) {
        setup(on);
        long t0 = c.g.get(0)[0];
        long end = c.g.get(c.g.size() - 1)[0] + 90;
        int gi = 0;
        long prevM = Long.MIN_VALUE, lastS = t0, lastM = -1, fired = -1, firedM = -1, next = -1;
        for (long s = t0; s <= end; s++) {
            at(1000000L + (s - t0) * 1000L);
            while (gi < c.g.size() && c.g.get(gi)[0] <= s) {
                long[] g = c.g.get(gi++);
                kmh = (int) g[2];
                if (g[1] != prevM) {
                    if (fired >= 0 && next < 0) next = s - (lastS);
                    Trig.update(c.proj, c.kind, (int) g[1], c.kind.hashCode(), -1, 0);
                    prevM = g[1];
                    lastS = s;
                    lastM = g[1];
                }
            }
            int before = Release.sink.length();
            Release.tick();
            if (fired < 0 && Release.sink.length() > before) { fired = s - lastS; firedM = lastM; }
        }
        return new long[] { fired, firedM, next };
    }

    public static void main(String[] a) throws Exception {
        List<Cap> caps = load(new File(a[0], "stuck-near-8.txt"));
        check("8 captures", caps.size() == 8);
        // the rule's outcome on each capture (switch off = would): the seconds after the last distance arrived
        for (int i = 0; i < caps.size(); i++) {
            long[] r = replay(caps.get(i), false);
            System.out.println("capture " + (i + 1) + " (" + caps.get(i).proj + "): fired after " + r[0] + " s, last small distance " + r[1] + " m, next different distance after " + r[2] + " s");
        }
        // off: the line says would, nothing is cleared; on: done and the call made once
        for (int i = 0; i < caps.size(); i++) {
            Cap c = caps.get(i);
            long[] off = replay(c, false);
            boolean offLine = Release.sink.indexOf("EVT release rel=would proj=" + c.proj) >= 0, offClears = clears == 0;
            int offCount = count(Release.sink.toString(), "EVT release");
            long[] on = replay(c, true);
            boolean onLine = Release.sink.indexOf("EVT release rel=done proj=" + c.proj) >= 0;
            check("capture " + (i + 1) + ": off and on fire at the same second", off[0] == on[0]);
            check("capture " + (i + 1) + ": the rule fires (every one of the 8 stuck captures)", off[0] >= 0);
            check("capture " + (i + 1) + ": it fires while the phone has sent nothing new (before the next different distance)", off[2] < 0 || off[0] < off[2]);
            check("capture " + (i + 1) + ": the distance it fired for is 30 m or less", off[1] >= 0 && off[1] <= Release.NEAR_M);
            if (off[0] >= 0) {
                check("capture " + (i + 1) + ": switch off writes would and clears nothing, exactly once", offLine && offClears && offCount == 1);
                check("capture " + (i + 1) + ": switch on writes done and clears once", onLine && clears == 1 && count(Release.sink.toString(), "EVT release") == 1);
            } else {
                check("capture " + (i + 1) + ": no line", !offLine && !onLine && clears == 0);
            }
        }
        // the seconds after the last distance: the car was going 28 to 105 km/h at 3, 28, 5, 15 and 4 m (the ring's speed is one sample per 5 s, held)
        long[] r1 = replay(caps.get(0), false), r2 = replay(caps.get(1), false), r3 = replay(caps.get(2), false), r4 = replay(caps.get(3), false), r7 = replay(caps.get(6), false);
        check("capture 1 (3 m, 80-93 km/h) fires within 4 s", r1[0] >= 0 && r1[0] <= 4);
        check("capture 2 (28 m, 97-105 km/h) fires within 4 s", r2[0] >= 0 && r2[0] <= 4);
        check("capture 3 (5 m, 28-36 km/h, CarPlay) fires within 6 s", r3[0] >= 0 && r3[0] <= 6);
        check("capture 4 (15 m, the car moving at first, standing later) fires within 7 s", r4[0] >= 0 && r4[0] <= 7);
        check("capture 7 (4 m, 40-47 km/h) fires within 6 s", r7[0] >= 0 && r7[0] <= 6);

        // synthetic cases
        setup(true);
        kmh = 36;                       // 10 m/s
        Trig.update("aa", "left", 12, 1, -1, 0);
        for (int s = 1; s <= 3; s++) { at(1000000L + s * 1000L); Release.tick(); }
        check("12 m, 10 m/s: 30 m after 3 s is not yet 42 m", clears == 0);
        at(1000000L + 4000L); Release.tick();
        check("12 m, 10 m/s: 40 m after 4 s, still not", clears == 0);
        at(1000000L + 5000L); Release.tick();
        check("12 m, 10 m/s: 50 m after 5 s >= 12 + 30: released", clears == 1);
        at(1000000L + 6000L); Release.tick();
        check("released once per distance", clears == 1);
        Trig.update("aa", "left", 12, 1, -1, 0);
        at(1000000L + 7000L); Release.tick();
        check("the same distance again (the phone repeating it) is not a new distance: still once", clears == 1);
        Trig.update("aa", "right", 900, 2, -1, 0);
        for (int s = 8; s <= 40; s++) { at(1000000L + s * 1000L); Release.tick(); }
        check("a far maneuver (900 m) is never released", clears == 1);
        Trig.update("aa", "left", 8, 3, -1, 0);
        at(1000000L + 41000L); Release.tick();
        for (int s = 42; s <= 46; s++) { at(1000000L + s * 1000L); Release.tick(); }
        check("a new small distance after a new maneuver is released again", clears == 2);

        setup(true);
        kmh = 0;
        Trig.update("cp", "left", 5, 1, 4, 0);
        for (int s = 1; s <= 60; s++) { at(1000000L + s * 1000L); Release.tick(); }
        check("speed 0: nothing travelled, no release", clears == 0);
        kmh = -1;
        for (int s = 61; s <= 120; s++) { at(1000000L + s * 1000L); Release.tick(); }
        check("no speed reading counts as not moving", clears == 0);

        setup(true);
        kmh = 72;
        Trig.update("aa", "left", 10, 1, -1, 0);
        at(1000000L + 1000L); Release.tick();
        Trig.ended();
        for (int s = 2; s <= 10; s++) { at(1000000L + s * 1000L); Release.tick(); }
        check("the guidance ended: nothing", clears == 0);

        setup(true);
        clearOk = false;
        kmh = 72;
        Trig.update("aa", "left", 10, 1, -1, 0);
        for (int s = 1; s <= 5; s++) { at(1000000L + s * 1000L); Release.tick(); }
        check("switch on but the cluster cannot be cleared: no done, no would line, one failure log line", clears == 1 && Release.sink.indexOf("EVT release") < 0 && count(Release.sink.toString(), "could not be cleared") == 1);

        setup(true);
        Release.act = new Release.Act() { public boolean clear() { throw new RuntimeException("boom"); } public boolean laneShown() { return false; } public boolean clearLane() { return false; } };
        kmh = 72;
        Trig.update("aa", "left", 10, 1, -1, 0);
        for (int s = 1; s <= 5; s++) { at(1000000L + s * 1000L); Release.tick(); }
        check("a throwing call never escapes the ticker", true);

        // 0.3.13: the lane picture of CarPlay goes with the passed maneuver (same switch); Android Auto has none
        setup(false);
        laneOn = true;
        kmh = 72;
        Trig.update("cp", "left", 10, 1, 3, 0);
        for (int s = 1; s <= 5; s++) { at(1000000L + s * 1000L); Release.tick(); }
        check("lane, switch off, CarPlay with a lane picture shown: would with lane=1, nothing cleared", clears == 0 && laneClears == 0 && count(Release.sink.toString(), "EVT release rel=would proj=cp m=10 kmh=72 lane=1 seq=") == 1);
        setup(true);
        laneOn = true;
        kmh = 72;
        Trig.update("cp", "left", 10, 1, 3, 0);
        for (int s = 1; s <= 5; s++) { at(1000000L + s * 1000L); Release.tick(); }
        check("lane, switch on, CarPlay with a lane picture shown: done with lane=1, the lane cleared once", clears == 1 && laneClears == 1 && count(Release.sink.toString(), "EVT release rel=done proj=cp m=10 kmh=72 lane=1 seq=") == 1);
        setup(true);
        laneOn = false;
        kmh = 72;
        Trig.update("cp", "left", 10, 1, 3, 0);
        for (int s = 1; s <= 5; s++) { at(1000000L + s * 1000L); Release.tick(); }
        check("lane, switch on, no lane picture: no lane key, no lane call", clears == 1 && laneClears == 0 && Release.sink.indexOf("lane=") < 0);
        setup(true);
        laneOn = true;
        kmh = 72;
        Trig.update("aa", "left", 10, 1, -1, 0);
        for (int s = 1; s <= 5; s++) { at(1000000L + s * 1000L); Release.tick(); }
        check("lane, Android Auto: the CarPlay lane picture is not touched", clears == 1 && laneClears == 0 && Release.sink.indexOf("lane=") < 0);
        setup(true);
        laneOn = true;
        clearOk = false;
        kmh = 72;
        Trig.update("cp", "left", 10, 1, 3, 0);
        for (int s = 1; s <= 5; s++) { at(1000000L + s * 1000L); Release.tick(); }
        check("lane, the cluster cannot be cleared: the lane is not cleared either", laneClears == 0);

        setup(false);
        kmh = 72;
        Trig.update("aa", "left", 10, 1, -1, 0);
        for (int s = 1; s <= 5; s++) { at(1000000L + s * 1000L); Release.tick(); }
        check("switch off (property missing): would is written once with m and kmh, nothing is cleared", clears == 0 && count(Release.sink.toString(), "EVT release rel=would proj=aa m=10 kmh=72 seq=") == 1);
        P.put(Release.PROP_ON, "0");
        setup(false);
        P.put(Release.PROP_ON, "0");
        kmh = 72;
        Trig.update("cp", "left", 10, 1, 2, 0);
        for (int s = 1; s <= 5; s++) { at(1000000L + s * 1000L); Release.tick(); }
        check("switch 0: would, proj=cp", clears == 0 && count(Release.sink.toString(), "rel=would proj=cp") == 1);

        System.out.println("release: " + ok + " ok, " + bad + " bad");
        if (bad != 0) System.exit(1);
    }

    static int count(String s, String w) {
        int n = 0, i = 0;
        while ((i = s.indexOf(w, i)) >= 0) { n++; i += w.length(); }
        return n;
    }
}

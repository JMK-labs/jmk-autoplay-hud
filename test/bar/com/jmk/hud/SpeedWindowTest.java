package com.jmk.hud;

import java.util.HashMap;
import java.util.Map;

/** SpeedWindow on the JVM (test/check-scripts.sh and test/keep/run-keep.sh): the rules, the settings, the sampler with a fake clock and a fake speed. */
public final class SpeedWindowTest {
    static int ok, bad;

    static void eq(String what, int want, int got) {
        if (want == got) { ok++; } else { bad++; System.out.println("FAIL  " + what + ": want " + want + ", got " + got); }
    }

    static final class Fake implements SpeedWindow.Source {
        final Map<String, String> p = new HashMap<String, String>();
        volatile int v = -1;
        volatile int reads;

        public String prop(String k) { String s = p.get(k); return s == null ? "" : s; }

        public int speed() { reads++; return v; }
    }

    static void settle() { try { Thread.sleep(250); } catch (InterruptedException e) { } }

    static void waitFor(Fake f, int reads) {
        for (int i = 0; i < 40 && f.reads < reads; i++) { try { Thread.sleep(50); } catch (InterruptedException e) { } }
    }

    public static void main(String[] a) {
        eq("meters: 350 ok", 350, SpeedWindow.parseMeters("350", 1));
        eq("meters: 50 and 1000 are the ends", 50 + 1000, SpeedWindow.parseMeters("50", 1) + SpeedWindow.parseMeters("1000", 1));
        eq("meters: 40 is under the range", 7, SpeedWindow.parseMeters("40", 7));
        eq("meters: 1010 is over", 7, SpeedWindow.parseMeters("1010", 7));
        eq("meters: 355 is not a step of 10", 7, SpeedWindow.parseMeters("355", 7));
        eq("meters: text and empty and null are the default", 21, SpeedWindow.parseMeters("abc", 7) + SpeedWindow.parseMeters("", 7) + SpeedWindow.parseMeters(null, 7));
        eq("kmh: 0, 30, 200 are fine", 230, SpeedWindow.parseKmh("0", 1) + SpeedWindow.parseKmh("30", 1) + SpeedWindow.parseKmh("200", 1));
        eq("kmh: 32 is not a step of 5", 9, SpeedWindow.parseKmh("32", 9));
        eq("kmh: 205 is over", 9, SpeedWindow.parseKmh("205", 9));
        eq("kmh: -5 is under", 9, SpeedWindow.parseKmh("-5", 9));
        eq("interpolate: 0 km/h is the low window", 300, SpeedWindow.interpolate(0, 30, 300, 80, 1000));
        eq("interpolate: 30 km/h is the low window", 300, SpeedWindow.interpolate(30, 30, 300, 80, 1000));
        eq("interpolate: 55 km/h is the middle, 650", 650, SpeedWindow.interpolate(55, 30, 300, 80, 1000));
        eq("interpolate: 80 km/h is the high window", 1000, SpeedWindow.interpolate(80, 30, 300, 80, 1000));
        eq("interpolate: 130 km/h is the high window", 1000, SpeedWindow.interpolate(130, 30, 300, 80, 1000));
        eq("interpolate: 31 km/h rounds to 10 m (314 -> 310)", 310, SpeedWindow.interpolate(31, 30, 300, 80, 1000));
        eq("interpolate: 40 km/h is 440", 440, SpeedWindow.interpolate(40, 30, 300, 80, 1000));
        eq("interpolate: a falling pair works too (high.m under low.m)", 650, SpeedWindow.interpolate(55, 30, 1000, 80, 300));
        eq("interpolate: never under 50 or over 1000", 50, SpeedWindow.interpolate(55, 30, 50, 80, 50));

        Fake f = new Fake();
        SpeedWindow.clock = 1000000L;
        SpeedWindow.reset(f);
        eq("general: nothing set is 350", 350, SpeedWindow.general());
        f.p.put("persist.gen5w.hud.ar.dist", "500");
        SpeedWindow.clock += 4000;
        eq("general: a fixed 500 after the properties are read again (3 s)", 500, SpeedWindow.general());
        SpeedWindow.clock += 1000;
        f.p.put("persist.gen5w.hud.ar.dist", "505");
        eq("general: within the 3 s the old value stays (no read per call)", 500, SpeedWindow.general());
        SpeedWindow.clock += 4000;
        eq("general: 505 is not valid: back to 350", 350, SpeedWindow.general());
        eq("general: the speed switch off: no sampler ran, no read of the speed", 0, f.reads);

        // the speed mode
        f.p.put("persist.gen5w.hud.ar.dist", "400");
        f.p.put("persist.gen5w.hud.ar.speed", "1");
        f.v = 55;
        SpeedWindow.clock += 4000;
        int first = SpeedWindow.general();
        eq("general: the first call of the speed mode, no reading yet: the fixed 400", 400, first);
        waitFor(f, 1);
        eq("the sampler read the speed", 1, f.reads >= 1 ? 1 : 0);
        settle();
        eq("general: speed 55 -> 650", 650, SpeedWindow.general());
        f.v = 85;
        for (int i = 0; i < 60 && SpeedWindow.general() != 1000; i++) { try { Thread.sleep(50); } catch (InterruptedException e) { } }
        eq("general: speed 85 -> 1000 (read again within a second or so)", 1000, SpeedWindow.general());
        f.v = -1;
        for (int i = 0; i < 60 && SpeedWindow.general() != 400; i++) { try { Thread.sleep(50); } catch (InterruptedException e) { } }
        eq("general: no reading any more: the fixed 400", 400, SpeedWindow.general());
        f.p.put("persist.gen5w.hud.ar.low.kmh", "80");
        SpeedWindow.clock += 4000;
        f.v = 55;
        eq("general: low.kmh not under high.kmh is the fixed window", 400, SpeedWindow.general());
        // idle end
        f.p.put("persist.gen5w.hud.ar.low.kmh", "30");
        SpeedWindow.clock += 4000;
        SpeedWindow.general();
        SpeedWindow.clock += SpeedWindow.IDLE_MS + 1000;      // nobody asked for 16 s
        for (int i = 0; i < 60 && SpeedWindow.sampling(); i++) { try { Thread.sleep(50); } catch (InterruptedException e) { } }
        eq("the sampler ends by itself when no window was asked for 15 s", 0, SpeedWindow.sampling() ? 1 : 0);

        System.out.println(bad == 0 ? "speedwindow: all " + (ok) + " passed" : "speedwindow: " + bad + " FAILED");
        System.exit(bad == 0 ? 0 : 1);
    }
}

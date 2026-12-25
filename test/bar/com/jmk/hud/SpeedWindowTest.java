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
        /** A read waits for this: the first answer is taken before the sampler thread, which that very call starts, can have read (on a busy machine it had: 12-23). */
        volatile java.util.concurrent.CountDownLatch hold;

        public String prop(String k) { String s = p.get(k); return s == null ? "" : s; }

        public int speed() {
            java.util.concurrent.CountDownLatch h = hold;
            if (h != null) try { h.await(); } catch (InterruptedException e) { }
            reads++;
            return v;
        }
    }

    static void settle() { try { Thread.sleep(250); } catch (InterruptedException e) { } }

    static void waitFor(Fake f, int reads) {
        for (int i = 0; i < 40 && f.reads < reads; i++) { try { Thread.sleep(50); } catch (InterruptedException e) { } }
    }

    /** slot s with arbitrary values: fixed, min, max, step, low km/h, low m, high km/h, high m, max km/h, km/h step */
    static final String SS = "1;420;60;900;20;25;320;75;880;180;5";

    public static void main(String[] a) {
        Vals.set(null, null, null, SS, null, null);
        final Vals.S SL = Vals.s();
        eq("the slot s is read", 1, SL != null ? 1 : 0);
        eq("meters: the slot's default is in range", 420, SpeedWindow.parseMeters(SL, "420", 1));
        eq("meters: both ends of the range are fine", 60 + 900, SpeedWindow.parseMeters(SL, "60", 1) + SpeedWindow.parseMeters(SL, "900", 1));
        eq("meters: under the range", 7, SpeedWindow.parseMeters(SL, "40", 7));
        eq("meters: over the range", 7, SpeedWindow.parseMeters(SL, "920", 7));
        eq("meters: not a step of the slot", 7, SpeedWindow.parseMeters(SL, "415", 7));
        eq("meters: text and empty and null are the default", 21, SpeedWindow.parseMeters(SL, "abc", 7) + SpeedWindow.parseMeters(SL, "", 7) + SpeedWindow.parseMeters(SL, null, 7));
        eq("kmh: 0, 25 and the top of the range are fine", 205, SpeedWindow.parseKmh(SL, "0", 1) + SpeedWindow.parseKmh(SL, "25", 1) + SpeedWindow.parseKmh(SL, "180", 1));
        eq("kmh: not a step of the slot", 9, SpeedWindow.parseKmh(SL, "32", 9));
        eq("kmh: over the range", 9, SpeedWindow.parseKmh(SL, "185", 9));
        eq("kmh: negative", 9, SpeedWindow.parseKmh(SL, "-5", 9));
        eq("interpolate: at the low speed the low window", 320, SpeedWindow.interpolate(SL, 0, 25, 320, 75, 880));
        eq("interpolate: at the low speed's own value the low window", 320, SpeedWindow.interpolate(SL, 25, 25, 320, 75, 880));
        eq("interpolate: the middle", 600, SpeedWindow.interpolate(SL, 50, 25, 320, 75, 880));
        eq("interpolate: at the high speed the high window", 880, SpeedWindow.interpolate(SL, 75, 25, 320, 75, 880));
        eq("interpolate: above it too", 880, SpeedWindow.interpolate(SL, 130, 25, 320, 75, 880));
        eq("interpolate: rounded to the slot's step (331 -> 340)", 340, SpeedWindow.interpolate(SL, 26, 25, 320, 75, 880));
        eq("interpolate: 488 -> 480", 480, SpeedWindow.interpolate(SL, 40, 25, 320, 75, 880));
        eq("interpolate: a falling pair works too", 600, SpeedWindow.interpolate(SL, 50, 25, 880, 75, 320));
        eq("interpolate: never under the slot's minimum", 60, SpeedWindow.interpolate(SL, 50, 25, 60, 75, 60));

        Fake f = new Fake();
        SpeedWindow.clock = 1000000L;
        SpeedWindow.reset(f);
        eq("general: nothing set is the slot's fixed window", 420, SpeedWindow.general());
        f.p.put("persist.gen5w.hud.ar.dist", "520");
        SpeedWindow.clock += 4000;
        eq("general: a fixed 520 after the properties are read again (3 s)", 520, SpeedWindow.general());
        SpeedWindow.clock += 1000;
        f.p.put("persist.gen5w.hud.ar.dist", "525");
        eq("general: within the 3 s the old value stays (no read per call)", 520, SpeedWindow.general());
        SpeedWindow.clock += 4000;
        eq("general: 525 is not a step: back to the slot's fixed window", 420, SpeedWindow.general());
        eq("general: the speed switch off: no sampler ran, no read of the speed", 0, f.reads);

        // the speed mode
        f.p.put("persist.gen5w.hud.ar.dist", "400");
        f.p.put("persist.gen5w.hud.ar.speed", "1");
        f.v = 50;
        SpeedWindow.clock += 4000;
        f.hold = new java.util.concurrent.CountDownLatch(1);
        int first = SpeedWindow.general();
        settle();
        eq("general: still no reading: the fixed 400 again", 400, SpeedWindow.general());
        f.hold.countDown();
        eq("general: the first call of the speed mode, no reading yet: the fixed 400", 400, first);
        waitFor(f, 1);
        eq("the sampler read the speed", 1, f.reads >= 1 ? 1 : 0);
        settle();
        eq("general: speed 50 -> 600", 600, SpeedWindow.general());
        f.v = 85;
        for (int i = 0; i < 60 && SpeedWindow.general() != 880; i++) { try { Thread.sleep(50); } catch (InterruptedException e) { } }
        eq("general: speed 85 -> 880 (read again within a second or so)", 880, SpeedWindow.general());
        f.v = -1;
        for (int i = 0; i < 60 && SpeedWindow.general() != 400; i++) { try { Thread.sleep(50); } catch (InterruptedException e) { } }
        eq("general: no reading any more: the fixed 400", 400, SpeedWindow.general());
        f.p.put("persist.gen5w.hud.ar.low.kmh", "80");
        SpeedWindow.clock += 4000;
        f.v = 50;
        eq("general: low.kmh not under high.kmh is the fixed window", 400, SpeedWindow.general());
        // idle end
        f.p.put("persist.gen5w.hud.ar.low.kmh", "25");
        SpeedWindow.clock += 4000;
        SpeedWindow.general();
        SpeedWindow.clock += SpeedWindow.IDLE_MS + 1000;      // nobody asked for 16 s
        for (int i = 0; i < 60 && SpeedWindow.sampling(); i++) { try { Thread.sleep(50); } catch (InterruptedException e) { } }
        eq("the sampler ends by itself when no window was asked for 15 s", 0, SpeedWindow.sampling() ? 1 : 0);

        // without slot s: the stock window of Near, the settings are not looked at
        Vals.set(null, null, null, null, null, null);
        SpeedWindow.reset(f);
        f.p.put("persist.gen5w.hud.ar.dist", "520");
        eq("no slot s: the stock window, whatever the settings say", Near.D_GENERAL, SpeedWindow.general());
        String[] badS = { "", "2;420;60;900;20;25;320;75;880;180;5", "1;420;60;900;20;25;320;75;880;180", "1;420;900;60;20;25;320;75;880;180;5", "1;420;60;900;0;25;320;75;880;180;5", "1;420;60;900;20;25;320;75;880;180;0", "1;50;60;900;20;25;320;75;880;180;5", "1;420;60;900;20;25;50;75;880;180;5", "1;420;60;900;20;25;320;75;880;0;5", "1;420;60;900;20;200;320;75;880;180;5", "1;41a;60;900;20;25;320;75;880;180;5" };
        boolean allOff = true;
        for (int i = 0; i < badS.length; i++) { Vals.set(null, null, null, badS[i], null, null); if (Vals.s() != null) { allOff = false; System.out.println("not off: " + badS[i]); } }
        eq("a slot s that is empty, of another format, short, with a minimum over the maximum, no step, a fixed value or a limit outside the range or a field that is not a number: not there", 1, allOff ? 1 : 0);

        System.out.println(bad == 0 ? "speedwindow: all " + (ok) + " passed" : "speedwindow: " + bad + " FAILED");
        System.exit(bad == 0 ? 0 : 1);
    }
}

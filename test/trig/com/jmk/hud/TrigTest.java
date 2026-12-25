package com.jmk.hud;

import java.util.HashMap;

/** jmk-autoplay-hud 0.3.8: the capture triggers (Trig) on the Mac JVM, one case per reason with a fake clock, speed and properties; test/check-scripts.sh runs it. */
public final class TrigTest {
    static int ok, bad;
    static int kmh = 50;
    static final HashMap<String, String> P = new HashMap<String, String>();

    static void eq(String what, Object want, Object got) {
        if (want.equals(got)) {
            ok++;
        } else {
            bad++;
            System.out.println("FAIL  " + what + ": want " + want + ", got " + got);
        }
    }

    static StringBuilder sink() { StringBuilder b = new StringBuilder(); Trig.sink = b; return b; }

    static int count(StringBuilder b, String code) {
        int n = 0, i = 0;
        String s = b.toString(), k = "code=" + code + " ";
        while ((i = s.indexOf(k, i)) >= 0) { n++; i += k.length(); }
        return n;
    }

    /** slot l with arbitrary values (the wait, stale on, far on, cur, index floor, hold off, the lead): the rules are tested against whatever the slot says */
    static final String SL = "1;800;1;1;0;4;0;1100", SLH = "1;800;1;1;0;4;1;1100";

    static void fresh() {
        Trig.reset();
        Vals.set(null, SL, null, null, null, null);
        P.clear();
        kmh = 50;
        Trig.clock = 0;
    }

    static void at(long s) { Trig.clock = s * 1000L; }

    /** ticks every 5 s from the current second to second s */
    static void run(long from, long to) { for (long s = from; s <= to; s += 5) { at(s); Trig.tick(); } }

    public static void main(String[] a) {
        Trig.env = new Trig.Env() {
            public int kmh() { return kmh; }

            public String prop(String key) { String v = P.get(key); return v == null ? "" : v; }
        };
        StringBuilder b;

        // ---- frozen: the raw distance unchanged for 30 s at 30 km/h or more, the maneuver within 3000 m
        fresh(); b = sink();
        at(0); Trig.update("aa", "right", 800, 100, -1, 3);
        run(5, 30);
        eq("frozen: not yet at 30 s (the speed is counted from the first tick, 5 s)", 0, count(b, "frozen"));
        run(35, 40);
        eq("frozen: fires 30 s after the speed and the last change", 1, count(b, "frozen"));
        run(45, 100);
        eq("frozen: once per episode", 1, count(b, "frozen"));
        at(101); Trig.update("aa", "right", 790, 100, -1, 3);
        run(105, 140);
        eq("frozen: a change re-arms it, 30 s again", 2, count(b, "frozen"));
        eq("frozen: the line has proj, age, kmh, seq and pid", true, b.toString().contains("EVT trigger code=frozen proj=aa age=") && b.toString().contains(" kmh=50 ") && b.toString().contains(" seq=") && b.toString().contains(" pid="));
        fresh(); b = sink(); kmh = 20;
        at(0); Trig.update("aa", "right", 800, 100, -1, 3); run(5, 120);
        eq("frozen: below 30 km/h nothing", 0, count(b, "frozen"));
        fresh(); b = sink(); kmh = -1;
        at(0); Trig.update("aa", "right", 800, 100, -1, 3); run(5, 120);
        eq("frozen: no speed reading, nothing (and nothing else either)", 0, b.length());
        fresh(); b = sink();
        at(0); Trig.update("aa", "right", 8300, 100, -1, 3); run(5, 120);
        eq("frozen: a far maneuver (8300 m) is updated slowly: nothing", 0, count(b, "frozen"));

        // ---- stuck-near: the last distance at most 30 m, nothing new for 12 s at 15 km/h or more
        fresh(); b = sink(); kmh = 20;
        at(0); Trig.update("cp", "fork_right", 5, 52, 3, 52);
        run(5, 15);
        eq("stuck-near: 10 s after the speed started: not yet", 0, count(b, "stuck-near"));
        run(20, 20);
        eq("stuck-near: fires 12 s after the speed (and the change)", 1, count(b, "stuck-near"));
        run(25, 100);
        eq("stuck-near: then frozen does not repeat it", 0, count(b, "frozen"));
        eq("stuck-near: once", 1, count(b, "stuck-near"));
        fresh(); b = sink(); kmh = 10;
        at(0); Trig.update("cp", "fork_right", 5, 52, 3, 52); run(5, 100);
        eq("stuck-near: at 10 km/h nothing", 0, count(b, "stuck-near"));

        // ---- jump: the same maneuver with the distance up by more than 500 m; a CarPlay index going back
        fresh(); b = sink();
        at(0); Trig.update("aa", "left", 100, 70, -1, 4); at(1); Trig.update("aa", "left", 500, 70, -1, 4);
        eq("jump: +400 m is not a jump", 0, count(b, "jump"));
        at(2); Trig.update("aa", "left", 1100, 70, -1, 4);
        eq("jump: +600 m with the same maneuver", 1, count(b, "jump"));
        at(3); Trig.update("aa", "right", 5000, 71, -1, 3);
        eq("jump: another maneuver is not a jump", 1, count(b, "jump"));
        fresh(); b = sink();
        at(0); Trig.update("cp", "left", 300, 1, 5, 1); at(1); Trig.update("cp", "left", 290, 1, 4, 1);
        eq("jump: the CarPlay maneuver index going backwards (5 to 4)", 1, count(b, "jump"));
        fresh(); b = sink();
        at(0); Trig.update("cp", "left", 300, 1, 5, 1); at(1); Trig.update("cp", "right", 3000, 2, 6, 2);
        eq("jump: a new maneuver with a higher index is not a jump", 0, count(b, "jump"));

        // ---- 0.3.10: a rise from a few metres is the next maneuver of the same kind (not a jump); on CarPlay with the same index it is "step"
        fresh(); b = sink();
        at(0); Trig.update("aa", "left", 8, 70, -1, 4); at(1); Trig.update("aa", "left", 1200, 70, -1, 4);
        eq("jump: m=8 then 1200 with the same kind (Android Auto): no jump, no step (no index)", "0/0", count(b, "jump") + "/" + count(b, "step"));
        fresh(); b = sink();
        at(0); Trig.update("cp", "left", 9, 1, 15, 1); at(1); Trig.update("cp", "left", 1600, 1, 15, 1);
        eq("jump: CarPlay m=9 then 1600, the same index 15: step, not jump", "0/1", count(b, "jump") + "/" + count(b, "step"));
        fresh(); b = sink();
        at(0); Trig.update("cp", "left", 9, 1, 15, 1); at(1); Trig.update("cp", "left", 1600, 1, 16, 1);
        eq("jump: CarPlay m=9 then 1600 with the next index 16: neither (a normal step)", "0/0", count(b, "jump") + "/" + count(b, "step"));
        fresh(); b = sink();
        at(0); Trig.update("aa", "left", 288, 70, -1, 4); at(1); Trig.update("aa", "left", 2200, 70, -1, 4);
        eq("jump: a rise from 288 m (the real 'm=2200 last=288') is still a jump", "1/0", count(b, "jump") + "/" + count(b, "step"));
        fresh(); b = sink(); P.put("persist.gen5w.hud.tr.jump.last", "0");
        at(0); Trig.update("aa", "left", 8, 70, -1, 4); at(1); Trig.update("aa", "left", 1200, 70, -1, 4);
        eq("jump: the last-distance threshold is tunable (0: back to the 0.3.9 rule)", 1, count(b, "jump")); P.remove("persist.gen5w.hud.tr.jump.last");

        // ---- type-unknown: a type without a token, once per number
        fresh(); b = sink();
        at(0); Trig.update("cp", "none", 100, 77, 2, 77); at(1); Trig.update("cp", "none", 90, 77, 2, 77); at(2); Trig.update("cp", "none", 80, 78, 2, 78);
        eq("type-unknown: once per type number (77, 78)", 2, count(b, "type-unknown"));
        eq("type-unknown: the raw number is in the line", true, b.toString().contains("type=77") && b.toString().contains("type=78"));
        fresh(); b = sink();
        at(0); Trig.update("cp", "right", 100, 2, 2, 2);
        eq("type-unknown: a mapped type is silent", 0, count(b, "type-unknown"));
        fresh(); b = sink();
        at(0); Trig.update("aa", "none", 100, 1, 2, 1); at(1); Trig.update("aa", "none", 90, 1, 2, 2); at(2); Trig.update("aa", "none", 80, 1, 2, 77); at(3); Trig.update("cp", "none", 70, 1, 2, 2);
        eq("type-unknown: Android Auto events 1 and 2 are silent (depart, name change); 77 and a CarPlay 2 are not", 2, count(b, "type-unknown"));

        // ---- end-moving: the guidance ended while the car moves and the session did not end
        fresh(); b = sink();
        at(0); Trig.update("aa", "right", 2000, 100, -1, 3); at(10); Trig.ended(); at(16); Trig.endCheck();
        eq("end-moving: ended at 50 km/h, no session end, 2000 m from the maneuver", 1, count(b, "end-moving"));
        fresh(); b = sink();
        at(0); Trig.update("aa", "right", 2000, 100, -1, 3); at(10); Trig.sessionEnd(); Trig.ended(); at(16); Trig.endCheck();
        eq("end-moving: a session end with it is a drop (dropmoving), not an end", 0, count(b, "end-moving"));
        eq("drop-moving: the session ended during a guidance at 50 km/h", 1, count(b, "drop-moving"));
        fresh(); b = sink();
        at(0); Trig.update("aa", "arrive", 2000, 100, -1, 19); at(10); Trig.ended(); at(16); Trig.endCheck();
        eq("end-moving: after an arrival nothing", 0, count(b, "end-moving"));
        fresh(); b = sink();
        at(0); Trig.update("aa", "right", 60, 100, -1, 3); at(10); Trig.ended(); at(16); Trig.endCheck();
        eq("end-moving: within 100 m of the maneuver nothing", 0, count(b, "end-moving"));
        fresh(); b = sink(); kmh = 5;
        at(0); Trig.update("aa", "right", 2000, 100, -1, 3); at(10); Trig.ended(); at(16); Trig.endCheck();
        eq("end-moving: at 5 km/h nothing", 0, count(b, "end-moving"));
        fresh(); b = sink(); kmh = 5;
        at(0); Trig.update("aa", "right", 2000, 100, -1, 3); at(10); Trig.sessionEnd();
        eq("drop-moving: at 5 km/h nothing", 0, count(b, "drop-moving"));
        fresh(); b = sink();
        at(0); Trig.update("aa", "right", 2000, 100, -1, 3); at(10); Trig.ended(); at(12); Trig.update("aa", "right", 1990, 100, -1, 3); at(16); Trig.endCheck();
        eq("end-moving: the guidance came back within 5 s: not an end", 0, count(b, "end-moving"));

        // ---- flicker: the guidance starting 4 times in 60 s
        fresh(); b = sink();
        for (int i = 0; i < 4; i++) { at(i * 10); Trig.update("aa", "right", 500, 100, -1, 3); at(i * 10 + 5); Trig.ended(); }
        eq("flicker: the 4th start within 60 s", 1, count(b, "flicker"));
        fresh(); b = sink();
        for (int i = 0; i < 4; i++) { at(i * 40); Trig.update("aa", "right", 500, 100, -1, 3); at(i * 40 + 5); Trig.ended(); }
        eq("flicker: 4 starts in 120 s are fine", 0, count(b, "flicker"));

        // ---- the property names (Android 4.4 refuses 32 characters and more)
        String[][] names = { {"drop-moving", "live", "persist.gen5w.hud.tr.dmove.live"}, {"drop-moving", "kmh", "persist.gen5w.hud.tr.dmove.kmh"}, {"stuck-near", "kmh", "persist.gen5w.hud.tr.snear.kmh"},
            {"stuck-near", "s", "persist.gen5w.hud.tr.snear.s"}, {"stuck-near", "m", "persist.gen5w.hud.tr.snear.m"}, {"end-moving", "kmh", "persist.gen5w.hud.tr.emove.kmh"},
            {"jump", "last", "persist.gen5w.hud.tr.jump.last"} };
        for (int i = 0; i < names.length; i++) {
            String k = Trig.key(names[i][0], names[i][1]);
            eq("property name of " + names[i][0] + "." + names[i][1] + ": " + names[i][2], names[i][2], k);
            eq("  ... at most 31 characters", true, k.length() <= 31);
        }

        // ---- the lanes
        fresh(); b = sink();
        at(0); Trig.laneHold(5, 3); at(5); Trig.laneHold(2, 1); eq("lane-hold: the normal pair (idx = cur + 1, and idx 5 cur 3) is not a capture", 0, count(b, "lane-hold"));
        at(5); Trig.laneHold(5, 0); at(10); Trig.laneHold(5, 0);
        eq("lane-hold: once per episode", 1, count(b, "lane-hold"));
        eq("lane-hold: the line has idx and cur", true, b.toString().contains("idx=5 cur=0"));
        Trig.laneMatch(); at(20); Trig.laneHold(6, 0);
        eq("lane-hold: after the indexes matched again, a new episode", 2, count(b, "lane-hold"));
        eq("lane-hold: the hold of the display is off by default", false, Trig.laneHoldOn());
        Vals.set(null, SLH, null, null, null, null);
        Trig.reset();
        eq("lane-hold: slot l with the hold on turns the hold on", true, Trig.laneHoldOn());
        Vals.set(null, null, null, null, null, null);
        eq("lane-hold: without slot l nothing is held and nothing is observed", false, Trig.laneHoldOn() || Trig.holdFar(9, 0));
        at(0); Trig.laneHold(9, 0);
        eq("lane-hold: ... and no capture either", 2, count(b, "lane-hold"));
        Vals.set(null, SL, null, null, null, null);
        eq("lane-hold: the far shape is the slot's cur and index floor", true, Trig.holdFar(4, 0) && !Trig.holdFar(3, 0) && !Trig.holdFar(4, 1));
        fresh(); b = sink();
        at(0); Trig.update("cp", "right", 150, 2, 4, 2); Trig.lanes(false, 350, 1);
        eq("lane-grey: all lanes grey while the maneuver is within the window", 1, count(b, "lane-grey"));
        at(10); Trig.lanes(true, 350, 2);
        at(200); Trig.lanes(false, 350, 3);
        eq("lane-grey: a good lane re-arms it", 2, count(b, "lane-grey"));
        fresh(); b = sink();
        at(0); Trig.update("cp", "right", 900, 2, 4, 2); Trig.lanes(false, 350, 1);
        eq("lane-grey: a far maneuver (900 m > 350) is not near", 0, count(b, "lane-grey"));
        fresh(); b = sink();
        for (int i = 0; i < 6; i++) { at(i * 2); Trig.lanes(true, 350, 10 + i); }
        eq("lane-flip: 6 different pictures within 20 s", 1, count(b, "lane-flip"));
        fresh(); b = sink();
        for (int i = 0; i < 6; i++) { at(i * 10); Trig.lanes(true, 350, 10 + i); }
        eq("lane-flip: 6 in 50 s are fine", 0, count(b, "lane-flip"));
        fresh(); b = sink();
        for (int i = 0; i < 12; i++) { at(i); Trig.lanes(true, 350, 5); }
        eq("lane-flip: the same picture again and again is not a flip", 0, count(b, "lane-flip"));

        // ---- hook-error: a Throwable in a hook, once per site
        fresh(); b = sink();
        Trig.err("near-aa", new RuntimeException("x")); Trig.err("near-aa", new RuntimeException("y")); Trig.err("guide", new IllegalStateException());
        eq("hook-error: once per site (2 sites)", 2, count(b, "hook-error"));
        eq("hook-error: site and class name only", true, b.toString().contains("site=near-aa cls=RuntimeException") && !b.toString().contains("\"x\""));
        Trig.err("Bad Site!", new RuntimeException()); Trig.err(null, null);
        eq("hook-error: a site that is not a plain word is ignored", 2, count(b, "hook-error"));

        // ---- the tunables and the switches
        fresh(); b = sink();
        P.put("persist.gen5w.hud.tr.frozen.s", "10"); P.put("persist.gen5w.hud.tr.frozen.kmh", "40");
        at(0); Trig.update("aa", "right", 800, 100, -1, 3); run(5, 20);
        eq("tunable: frozen.s=10 fires 10 s after the speed", 1, count(b, "frozen"));
        fresh(); b = sink();
        P.put("persist.gen5w.hud.tr.frozen.off", "1");
        at(0); Trig.update("aa", "right", 800, 100, -1, 3); run(5, 100);
        eq("switch: frozen.off=1 silences it", 0, count(b, "frozen"));
        fresh(); b = sink();
        P.put("persist.gen5w.hud.tr.frozen.s", "abc"); P.put("persist.gen5w.hud.tr.frozen.kmh", "9999");
        at(0); Trig.update("aa", "right", 800, 100, -1, 3); run(5, 40);
        eq("tunable: values that are not valid are the defaults (30 s)", 1, count(b, "frozen"));
        fresh(); b = sink();
        P.put("persist.gen5w.hud.tr.snear.s", "4");
        at(0); Trig.update("cp", "fork_right", 5, 52, 3, 52); run(5, 10);
        eq("tunable: the name of stuck-near in the key has no dash (stucknear)", 1, count(b, "stuck-near"));

        // ---- no phone update, no ticks: nothing live, nothing fires
        fresh(); b = sink();
        run(5, 100); Trig.ended(); Trig.endCheck(); Trig.sessionEnd();
        eq("idle: nothing live, nothing fires", 0, b.length());

        Trig.sink = null; Trig.clock = -1L; Trig.reset();
        // audit D-08: every trigger's off switch has a name Android 4.4 can set (31 at most), no two the same, and it works
        java.util.HashSet<String> offs = new java.util.HashSet<String>();
        String[] codes = { "jump", "step", "type-unknown", "flicker", "stuck-near", "frozen", "drop-moving", "end-moving", "lane-hold", "lane-grey", "lane-flip", "hook-error" };
        boolean fits = true;
        for (String cd : codes) { String k = Trig.key(cd, "off"); offs.add(k); fits &= k.length() <= 31; }
        eq("the off switches: at most 31, all different", true, fits && offs.size() == codes.length);
        eq("the tunables keep their names", true, Trig.key("flicker", "n").equals("persist.gen5w.hud.tr.flicker.n") && Trig.key("drop-moving", "s").equals("persist.gen5w.hud.tr.dmove.s"));

        System.out.println(ok + " ok, " + bad + " bad");
        if (bad > 0) System.exit(1);
    }
}

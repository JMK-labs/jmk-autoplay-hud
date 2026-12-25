package com.jmk.hud;

import com.leafia.kr.LeafiaNav.Snapshot;

import java.util.HashMap;

/**
 * jmk-autoplay-hud next: Android Auto's "no current turn" blank. Out keeps since when its
 * answer is "nomatch" (a first step 1 / 2 / 36 and no matching legacy event); Release clears the cluster and the HUD (its three proven calls, here a counting stub) once that has lasted
 * the wait (1 s by default, the server's preset flags through persist.gen5w.hud.aablank.ms) while the shown maneuver is near or passed (0..50 m). test/jvm/run-jvm.sh runs it.
 */
public final class AaBlankTest {
    static int ok, bad;
    static final HashMap<String, String> P = new HashMap<String, String>();
    static int clears;
    static boolean clearOk = true;

    static void eq(String what, Object want, Object got) {
        if (want == null ? got == null : want.equals(got)) ok++;
        else { bad++; System.out.println("FAIL  " + what + ": want " + want + ", got " + got); }
    }

    static void yes(String what, boolean b) { eq(what, true, b); }

    static StringBuilder out, rel;

    /** a new guidance: Out and Release forgotten, the switches as P says, the shown maneuver at m metres on Android Auto */
    static void fresh(int m) {
        MainOwner.env = new MainOwner.Env() {   // audit D-07: every clear allowed here (persist.gen5w.hud.owner.off=1); the owner's veto is ReleaseTest's
            public String getProp(String key) { return MainOwner.PROP_OFF.equals(key) ? "1" : ""; }
            public boolean setProp(String key, String value) { return true; }
            public long nowMs() { return 0L; }
            public int pid() { return 1; }
        };
        MainOwner.resetForTest();
        Out.reset();
        Trig.reset();
        Release.forget();
        Release.noTicker = true;
        out = new StringBuilder();
        rel = new StringBuilder();
        Out.sink = out;
        Release.sink = rel;
        Trig.sink = new StringBuilder();
        Vals.set(null, null, null, null, null, null);   // no slot r: the speed rule does not run; the nostep rule needs no slot
        clears = 0;
        clearOk = true;
        Release.act = new Release.Act() {
            public boolean clear() { clears++; return clearOk; }
            public boolean laneShown() { return false; }
            public boolean clearLane() { return true; }
        };
        Trig.clock = 1000000L;
        if (m >= 0) Trig.update("aa", "right", m, 1, -1, 0);
    }

    static int ask(int ev, int orig, int... types) {
        if (ev >= 0) Out.aaSeenTurn(1, ev, 0, 0);
        return Out.aaPrimary(Snapshot.of(true, 500, types), orig);
    }

    static void tickAt(long ms) { Trig.clock = 1000000L + ms; Release.tick(); }

    static int lines(StringBuilder b, String k) {
        int n = 0, i = 0;
        String s = b.toString();
        while ((i = s.indexOf(k, i)) >= 0) { n++; i += k.length(); }
        return n;
    }

    public static void main(String[] a) {
        Trig.env = new Trig.Env() {
            public int kmh() { return 50; }
            public String prop(String k) { return P.get(k); }
        };
        // the rule with the default wait (1 s)
        P.clear(); fresh(8);
        ask(-1, -1, 2);                                   // [2], no legacy event: nomatch from t=0
        tickAt(500);
        eq("nomatch for 0.5 s (under the 1 s default): nothing", 0, clears);
        tickAt(1000);
        eq("nomatch for 1 s, the passed turn's 8 m shown: cleared once", 1, clears);
        yes("  the line: rel=done why=nostep proj=aa m=8 ms=1000", rel.toString().contains("EVT release rel=done why=nostep proj=aa m=8 ms=1000 "));
        tickAt(2000); tickAt(5000);
        eq("  once until the next accepted update", 1, clears);
        Trig.update("aa", "left", 600, 2, -1, 0);         // the next turn drew (an accepted update): re-armed, but 600 m is far
        tickAt(9000);
        eq("a far maneuver (600 m) is never blanked by this rule", 1, clears);
        Trig.clock = 1000000L + 11000; Trig.update("aa", "left", 30, 2, -1, 0);
        tickAt(11500);
        eq("a distance drawn after the hold began (Leafia let it through): the old hold does not blank it", 1, clears);
        Trig.clock = 1000000L + 11600; ask(-1, -1, 2);      // the phone's state holds again after that drawing
        tickAt(12600);
        eq("  held again after it, for the wait: cleared again", 2, clears);

        // review before the lock: a hold Leafia stopped asking about (its suppression lapsed: it lets the events pass without asking) never blanks a live display
        P.clear(); fresh(400);
        ask(-1, -1, 2);                                   // t=0: held, then no ask any more
        Trig.clock = 1000000L + 5000; Trig.update("aa", "left", 45, 2, -1, 0);
        tickAt(6000);
        Trig.clock = 1000000L + 6500; Trig.update("aa", "left", 38, 2, -1, 0);
        tickAt(7000);
        eq("drawn distances after an unasked old hold (45 m, 38 m): never blanked", 0, clears);
        P.clear(); fresh(8);
        ask(-1, -1, 2);
        Trig.clock = 1000000L + 2500; ask(-1, -1, 2);     // asked again only after more than 2 s: a new hold from here
        tickAt(3000);
        eq("an ask gap over 2 s starts the hold again: 0.5 s held, nothing", 0, clears);
        tickAt(3500);
        eq("  1 s after the new start: cleared", 1, clears);

        // the matching event comes in time: never blanked; the aastep line says after how long
        P.clear(); fresh(8);
        ask(-1, -1, 2);
        Trig.clock = 1000000L + 400;
        eq("the name change event 2 after 0.4 s: Out answers 0", 0, ask(2, -1, 2));
        yes("  the aastep line says after=400", out.toString().contains("why=t12 after=400"));
        tickAt(1500); tickAt(4000);
        eq("  no blank once matched", 0, clears);

        // other answers end the nomatch
        P.clear(); fresh(8);
        ask(-1, -1, 2);
        Trig.clock = 1000000L + 300;
        ask(-1, 0, 4);                                    // a real turn first: Leafia's 0
        tickAt(2000);
        eq("a real turn step ends the nomatch: no blank", 0, clears);
        yes("  after=300 on the orig line", out.toString().contains("why=orig after=300"));
        P.clear(); fresh(8);
        ask(-1, 0, 4, 2);
        tickAt(3000);
        eq("[4,2]: a turn first (Leafia's 0): not held, no blank", 0, clears);
        P.clear(); fresh(8);
        ask(-1, -1, 0);
        tickAt(1000);
        eq("[0] (a first step Leafia skips, its -1, no pair table entry): held, blanked", 1, clears);
        P.clear(); fresh(8);
        ask(4, 1, 2, 4);
        tickAt(1000);
        eq("[2,4] with the next turn's event 4 (Leafia's 1, held: the old metres would stay): blanked", 1, clears);
        P.clear(); fresh(8);
        Out.aaPrimary(Snapshot.of(false, 500, 2), -1);
        tickAt(3000);
        eq("a state that is not fresh (Leafia does not hold then): no blank", 0, clears);

        // the switch and the wait presets
        P.clear(); P.put(Out.P_BLANK_OFF, "1"); fresh(8);
        ask(-1, -1, 36);
        tickAt(1000);
        eq("switched off: nothing cleared", 0, clears);
        yes("  rel=would, counted", rel.toString().contains("EVT release rel=would why=nostep proj=aa m=8 ms=1000 "));
        P.clear(); P.put(Out.P_BLANK_MS, "0"); fresh(8);
        ask(-1, -1, 1);
        tickAt(0);
        eq("wait 0 (Danpung's): cleared at the first tick", 1, clears);
        P.clear(); P.put(Out.P_BLANK_MS, "3000"); fresh(8);
        ask(-1, -1, 2);                                   // Leafia asks at every new-format commit while it holds (about once a second in the field)
        for (int s = 1; s <= 2; s++) { Trig.clock = 1000000L + s * 1000L; ask(-1, -1, 2); }
        tickAt(2000);
        eq("wait 3000: not at 2 s", 0, clears);
        Trig.clock = 1000000L + 3000; ask(-1, -1, 2);
        tickAt(3000);
        eq("  at 3 s", 1, clears);
        eq("the wait: empty -> 1000", 1000L, Out.blankWait(""));
        eq("the wait: letters -> 1000", 1000L, Out.blankWait("1e3"));
        eq("the wait: a sign -> 1000", 1000L, Out.blankWait("-5"));
        eq("the wait: over 10 s -> 1000", 1000L, Out.blankWait("20000"));
        eq("the wait: 500", 500L, Out.blankWait("500"));

        // review: switched off (would) or a failed clear leaves the speed rule (slot r) as it was
        P.clear(); P.put(Out.P_BLANK_OFF, "1"); fresh(-1);
        Vals.set(null, null, "1;1;25;17;2400", null, null, null);
        Trig.update("aa", "right", 10, 1, -1, 0);
        ask(-1, -1, 2);
        tickAt(1000);
        eq("blank off: would, nothing cleared yet", 0, clears);
        for (int s = 2; s <= 8; s++) tickAt(s * 1000L);
        eq("  the speed rule (slot r on, 50 km/h, 10 m + margin 17) still clears", 1, clears);

        // CarPlay, the guidance end, a failing call
        P.clear(); fresh(-1);
        Trig.update("cp", "right", 8, 1, -1, 0);
        ask(-1, -1, 2);
        tickAt(3000);
        eq("CarPlay's maneuver: this rule never runs", 0, clears);
        P.clear(); fresh(8);
        ask(-1, -1, 2);
        Release.end();
        tickAt(3000);
        eq("after the guidance end: nothing", 0, clears);
        P.clear(); fresh(8); clearOk = false;
        ask(-1, -1, 2);
        tickAt(1000); tickAt(2000);
        eq("a failing call: tried once, not counted as done", 1, clears);
        yes("  said once", lines(rel, "could not be cleared") == 1 && !rel.toString().contains("rel=done"));

        // 0.6.9: Naver Map AA 2 s t=2 blip during an active real turn (e.g. fork t=26, ev=9) must NOT blank at 1 s
        P.clear(); fresh(40);
        Out.aaSeenTurn(2, 9, 0, 0);
        Out.aaPrimary(Snapshot.of(true, 40, 26), 0);       // real fork step active at t=0
        Trig.clock = 1000000L + 500;
        Out.aaPrimary(Snapshot.of(true, 40, 2), -1);       // Naver t=2 blip at t=500ms while ev=9 is still fresh
        Trig.clock = 1000000L + 1500;
        Out.aaPrimary(Snapshot.of(true, 40, 2), -1);       // still held at +1.0 s
        Release.tick();
        eq("0.6.9 t=2 blip during fork: NOT blanked at +1.0 s (waits 3.5 s)", 0, clears);
        Trig.clock = 1000000L + 2500;
        Out.aaPrimary(Snapshot.of(true, 40, 2), -1);       // still held at +2.0 s
        Release.tick();
        eq("0.6.9 t=2 blip during fork: NOT blanked at +2.0 s", 0, clears);
        Trig.clock = 1000000L + 4000;
        Out.aaPrimary(Snapshot.of(true, 40, 2), -1);       // genuinely stuck/passed at +3.5 s
        Release.tick();
        eq("0.6.9 t=2 blip during fork: DOES blank at +3.5 s when real turn never returns", 1, clears);

        // review 12-16 #2b: the phone side is off (PhoneGate): the nostep rule clears nothing and writes no EVT release
        P.clear(); fresh(8);
        phoneOff(true);
        ask(-1, -1, 2);
        tickAt(1000); tickAt(3000);
        eq("phone side off: nostep clears nothing", 0, clears);
        yes("  no EVT release line", !rel.toString().contains("EVT release"));
        phoneOff(false);
        P.clear(); fresh(8);
        ask(-1, -1, 2);
        tickAt(1000);
        eq("phone side on again: nostep clears once as before", 1, clears);

        System.out.println("aablank: " + ok + " ok, " + bad + " bad");
    }

    /** review 12-16 #2b: PhoneGate with the HUD switch off (persist.gen5w.hud.user.off=1) or on */
    static void phoneOff(final boolean off) {
        PhoneGate.env = new PhoneGate.Env() {
            public String getProp(String key) { return off && PhoneGate.PROP_USER_OFF.equals(key) ? "1" : ""; }
            public String readHead(String path, int max) { return null; }
            public long nowMs() { return 0L; }
            public long bootSec() { return 1765000000L; }
            public void log(String line) { }
        };
        PhoneGate.resetForTest();
    }

}

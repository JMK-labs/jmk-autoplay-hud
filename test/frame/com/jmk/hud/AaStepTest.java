package com.jmk.hud;

import com.leafia.kr.LeafiaNav.Snapshot;

import java.util.HashMap;

/** jmk-autoplay-hud 0.6.5: Out.aaPrimary (Leafia's primary step), its lines and counts, the fingerprint line; test/jvm/run-jvm.sh runs it. */
public final class AaStepTest {
    static int ok, bad;
    static final HashMap<String, String> P = new HashMap<String, String>();

    static void eq(String what, Object want, Object got) {
        if (want == null ? got == null : want.equals(got)) ok++;
        else { bad++; System.out.println("FAIL  " + what + ": want " + want + ", got " + got); }
    }

    static void yes(String what, boolean b) { eq(what, true, b); }

    static StringBuilder fresh() {
        Out.reset();
        P.clear();
        StringBuilder b = new StringBuilder();
        Out.sink = b;
        return b;
    }

    static int lines(StringBuilder b, String k) {
        int n = 0, i = 0;
        String s = b.toString();
        while ((i = s.indexOf(k, i)) >= 0) { n++; i += k.length(); }
        return n;
    }

    static int ask(boolean fresh, int orig, int... types) { return Out.aaPrimary(Snapshot.of(fresh, 500, types), orig); }

    /** the legacy turn event the phone sends with it, then the ask (as the stock onNextTurn runs: aaSeenTurn first, then Leafia's gate asks) */
    static int askEv(int ev, boolean fresh, int orig, int... types) { Out.aaSeenTurn(1, ev, 0, 0); return ask(fresh, orig, types); }

    public static void main(String[] a) {
        Trig.clock = 0;
        Trig.env = new Trig.Env() {
            public int kmh() { return 50; }
            public String prop(String k) { return P.get(k); }
        };
        // ---------------------------------------------------------------- the answer (Leafia's orig: what its own primaryIndex gave)
        fresh();
        eq("[4]: Leafia's 0 stays 0", 0, ask(true, 0, 4));
        eq("[2,4] with no legacy event yet: Leafia's 1 (nothing to match)", 1, ask(true, 1, 2, 4));
        eq("[2,4] + the name change event 2: 0", 0, askEv(2, true, 1, 2, 4));
        eq("[2] + event 2 (Leafia -1): 0", 0, askEv(2, true, -1, 2));
        eq("[1,7] + the straight event 14 (depart): 0", 0, askEv(14, true, 1, 1, 7));
        eq("[36,4] + event 14: 0 (on by default)", 0, askEv(14, true, 1, 36, 4));
        eq("[2,4] + the next turn's event 4 (no match): Leafia's 1 (its picture never goes out with the old metres)", 1, askEv(4, true, 1, 2, 4));
        eq("[2,4] + event 14 (not the name change's): Leafia's 1", 1, askEv(14, true, 1, 2, 4));
        eq("[36,4] + event 2: Leafia's 1", 1, askEv(2, true, 1, 36, 4));
        Out.aaSeenTurn(1, 2, 0, 0);
        Trig.clock += Out.EV_FRESH_MS + 1;
        eq("an event older than 10 s: no match, Leafia's 1", 1, ask(true, 1, 2, 4));
        Out.aaSeenTurn(1, 0x70, 0, 0);
        eq("a new-format piece (0x70) is no legacy event: still no match", 1, ask(true, 1, 2, 4));
        eq("[36]: straight alone (Leafia 0): 0", 0, ask(true, 0, 36));
        eq("[0,4]: an unknown type first: Leafia's 1", 1, ask(true, 1, 0, 4));
        eq("[30,4]: a type Leafia skips (30): Leafia's 1", 1, ask(true, 1, 30, 4));
        eq("not fresh: Leafia's -1 (even with 2 first)", -1, ask(false, -1, 2, 4));
        eq("no steps: Leafia's -1", -1, ask(true, -1));
        eq("a failure (not a snapshot): Leafia's answer", 3, Out.aaPrimary("not a snapshot", 3));
        eq("a failure (null): Leafia's answer", -1, Out.aaPrimary(null, -1));
        eq("pure: [2,4] ev 2 with the switch off: Leafia's", 1, Out.aaPick(1, true, new int[] { 2, 4 }, true, false, 2));
        eq("pure: [36,4] ev 14 with n36: Leafia's", 1, Out.aaPick(1, true, new int[] { 36, 4 }, false, true, 14));
        eq("pure: [2,4] ev 2 with n36: still 0", 0, Out.aaPick(1, true, new int[] { 2, 4 }, false, true, 2));
        eq("pure: [2,4] no event: Leafia's", 1, Out.aaPick(1, true, new int[] { 2, 4 }, false, false, -1));
        eq("pure: Leafia's table (2 -> 2, 1 and 36 -> 14, others none)", "2/14/14/-1", Out.nativeEvent(2) + "/" + Out.nativeEvent(1) + "/" + Out.nativeEvent(36) + "/" + Out.nativeEvent(4));

        // ---------------------------------------------------------------- the review after 0.6.5: the side, the distance keeping the event current
        fresh();
        Out.aaSeenTurn(0, 2, 0, 0);
        eq("event 2 with side 0 (Leafia's match takes 1..3 only): Leafia's 1", 1, ask(true, 1, 2, 4));
        Out.aaSeenTurn(3, 2, 0, 0);
        eq("event 2 with side 3 (any side): 0", 0, ask(true, 1, 2, 4));
        fresh();
        Trig.clock = 500000;
        Out.aaSeenTurn(1, 2, 0, 0);
        Trig.clock += 8000; Out.aaSeenDist(300, 300, 1);
        Trig.clock += 8000;
        eq("16 s after the turn event but 8 s after a distance of it: still matched, 0", 0, ask(true, 1, 2, 4));
        Trig.clock += Out.EV_FRESH_MS + 1;
        eq("no turn event and no distance for over 10 s: Leafia's 1", 1, ask(true, 1, 2, 4));
        eq("pure: side 0 never opens", 1, Out.aaPick(1, true, new int[] { 2, 4 }, false, false, 2, 0));

        // ---------------------------------------------------------------- the switches, read once per guidance
        fresh();
        P.put(Out.P_STEP_OFF, "1");
        eq("off=1: [2,4] ev 2 gets Leafia's 1", 1, askEv(2, true, 1, 2, 4));
        P.remove(Out.P_STEP_OFF);
        eq("off read once per guidance: still Leafia's in the same guidance", 1, askEv(2, true, 1, 2, 4));
        Out.end("aa", "release", "cleared", "blank", false);
        eq("the next guidance reads it again: 0", 0, askEv(2, true, 1, 2, 4));
        P.put(Out.P_STEP_OFF, "1");
        Out.aaReset();   // a guidance that ends by a session drop (AaEnd.stop -> Near.aaForget -> Out.aaReset), no releaseGuidance
        eq("the switch is read again after a reset too: off -> Leafia's 1", 1, askEv(2, true, 1, 2, 4));
        P.remove(Out.P_STEP_OFF);
        fresh();
        eq("a guidance on: 0", 0, askEv(2, true, 1, 2, 4));
        P.put(Out.P_STEP_OFF, "1");
        AaEnd.stop(null);   // the session dropped: no releaseGuidance, no turn memory reset
        eq("the server switch is read again after a session drop (AaEnd.stop): off -> Leafia's 1", 1, askEv(2, true, 1, 2, 4));
        P.remove(Out.P_STEP_OFF);
        fresh();
        P.put(Out.P_STEP_N36, "1");
        eq("n36=1: [36,4] ev 14 gets Leafia's 1", 1, askEv(14, true, 1, 36, 4));
        eq("n36=1: [2,4] ev 2 still 0", 0, askEv(2, true, 1, 2, 4));
        fresh();
        P.put(Out.P_STEP_OFF, "0");
        P.put(Out.P_STEP_N36, "0");
        eq("off=0, n36=0 (not 1): on", 0, askEv(14, true, 1, 36, 4));

        // ---------------------------------------------------------------- the aastep line: numbers only, when the step list or the answer changes
        StringBuilder b = fresh();
        Out.aaSeenTurn(1, 2, 0, 0);
        ask(true, 1, 2, 4); ask(true, 1, 2, 4); ask(true, 1, 2, 4);
        eq("one aastep line for three same answers", 1, lines(b, "EVT aastep "));
        yes("the line: n, the types, Leafia's and ours, why", b.toString().contains("EVT aastep proj=aa n=2 t=2,4 orig=1 p=0 why=t12 seq="));
        ask(true, 0, 4);
        yes("a new list: a new line (why=orig)", b.toString().contains("n=1 t=4 orig=0 p=0 why=orig"));
        askEv(14, true, 1, 36, 4, 5, 6, 7);
        yes("36: why=t36, at most 4 types", b.toString().contains("n=5 t=36,4,5,6 orig=1 p=0 why=t36"));
        askEv(4, true, 1, 2, 4);
        yes("no match: why=nomatch", b.toString().contains("t=2,4 orig=1 p=1 why=nomatch"));
        ask(false, -1, 2);
        yes("not fresh: why=stale", b.toString().contains("orig=-1 p=-1 why=stale"));
        P.put(Out.P_STEP_OFF, "1");
        Out.end("aa", "release", "cleared", "blank", false);
        askEv(2, true, 1, 2, 4);
        yes("off: why=off", b.toString().contains("t=2,4 orig=1 p=1 why=off"));
        P.remove(Out.P_STEP_OFF);
        b = fresh();
        Out.aaSeenTurn(1, 2, 0, 0);
        for (int i = 0; i < 300; i++) ask(true, 1, 2, i % 2 == 0 ? 4 : 5);
        eq("at most 100 aastep lines in 5 minutes", 100, lines(b, "EVT aastep "));
        Trig.clock += Out.LOG_WINDOW_MS;
        ask(true, 1, 2, 9);
        eq("a new window: lines again", 101, lines(b, "EVT aastep "));
        yes("no letters but the fixed words (no road text)", !b.toString().matches("(?s).*[가-힣].*"));

        // ---------------------------------------------------------------- aastep-sum: what the legacy events met (counted at the stock hooks)
        b = fresh();
        Trig.clock = 100000;
        Out.aaSeenTurn(1, 2, 0, 0);     // before any answer: not gated
        ask(true, 1, 2, 4);
        Out.aaSeenDist(480, 500, 1);
        Out.aaSeenTurn(1, 4, 0, 0);
        Out.aaSeenTurn(1, 0x70, 0, 0);   // a new-format piece: not a legacy event
        ask(true, 1, 0, 4);              // Leafia's 1 and ours: held
        Out.aaSeenTurn(1, 14, 0, 0);
        Trig.clock += 3000;              // the answer is old: not gated
        Out.aaSeenTurn(1, 4, 0, 0);
        Out.end("aa", "release", "cleared", "blank", false);
        yes("the sum at the end: e2 e14 turn d opened held gapd", b.toString().contains("EVT aastep-sum proj=aa n=5 e2=1 e14=1 turn=2 d=1 opened=2 held=1 gapd=-20 seq="));
        b = fresh();
        for (int i = 0; i < 1000; i++) { Trig.clock += 200; Out.aaSeenTurn(1, 4, 0, 0); }
        eq("a sum every 500 events", 2, lines(b, "EVT aastep-sum "));
        b = fresh();
        Out.aaSeenTurn(1, 4, 30, 2); Out.aaSeenTurn(1, 4, 30, 2);   // Leafia's replay: the same numbers at once
        Trig.clock += 2000; Out.aaSeenTurn(1, 4, 30, 2);
        Out.end("aa", "release", "cleared", "blank", false);
        yes("a replay (the same numbers within 100 ms) is counted once: turn=2", b.toString().contains("EVT aastep-sum proj=aa n=2 e2=0 e14=0 turn=2 "));

        // ---------------------------------------------------------------- aafp: the units of 1 to 10 km and the resend gap, numbers only
        b = fresh();
        Trig.clock = 0;
        ask(true, 0, 4);
        for (int i = 0; i < 19; i++) { Trig.clock += 2000; Out.aaSeenTurn(1, 4, 0, 0); Out.aaSeenDist(5000 - i * 100, 4900, 3); }
        eq("no fingerprint before 20 distances", 0, lines(b, "EVT aafp "));
        Out.aaSeenDist(1200, 1200, 3);
        yes("the fingerprint after 20: api N, tenths, the gap", b.toString().contains("EVT aafp proj=aa api=N n=20 u2=0 u3=20 uo=0 gap=2000 seq="));
        Out.aaSeenDist(1100, 1100, 3);
        eq("once per guidance", 1, lines(b, "EVT aafp "));
        b = fresh();
        for (int i = 0; i < 5; i++) { Trig.clock += 2500; Out.aaSeenTurn(2, 7, 0, 0); Out.aaSeenDist(3000, 3000, 2); Out.aaSeenDist(800, 800, 1); }
        Out.end("aa", "release", "cleared", "blank", false);
        yes("fewer than 20: written at the end (api L: no new-format state)", b.toString().contains("EVT aafp proj=aa api=L n=5 u2=5 u3=0 uo=0 gap=2500 seq="));
        eq("median of nothing", -1, Out.median(new int[4], 0));

        System.out.println("aastep: " + ok + " ok, " + bad + " bad");
    }
}

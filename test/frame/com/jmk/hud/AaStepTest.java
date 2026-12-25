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

    static String pairOff = "1";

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
            public String prop(String k) { String v = P.get(k); return v == null && k.equals(Out.P_PAIR_OFF) ? pairOff : v; }   // hud_aapair: the older tests are what 0 (0.8.4) must still do; HudPairTest has the shipped state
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

        // ---------------------------------------------------------------- 0.6.9: Naver Map AA steps=[2, X] + legacy ev(X) opens with why=t2n
        StringBuilder b2n = fresh();
        Out.aaSeenTurn(2, 9, 0, 0);   // FORK right (ev=9, side=2)
        eq("0.6.9 [2, 26(FORK_RIGHT)] + ev=9 side=2 -> opens (0)", 0, ask(true, 1, 2, 26));
        yes("  aastep line logs why=t2n", b2n.toString().contains("t=2,26 orig=1 p=0 why=t2n"));
        Out.aaSeenTurn(1, 9, 0, 0);   // FORK left (ev=9, side=1)
        eq("0.6.9 [2, 26(FORK_RIGHT)] + wrong side ev=9 side=1 -> stays 1", 1, ask(true, 1, 2, 26));
        eq("0.6.9 [2, 25(FORK_LEFT)] + ev=9 side=1 -> opens (0)", 0, ask(true, 1, 2, 25));
        Out.aaSeenTurn(3, 9, 0, 0);   // FORK unspecified (ev=9, side=3)
        eq("0.6.9 [2, 26] + ev=9 side=3 (UNSPECIFIED) -> opens (0)", 0, ask(true, 1, 2, 26));
        Out.aaSeenTurn(2, 7, 0, 0);   // ON_RAMP right (ev=7, side=2)
        eq("0.6.9 [2, 16(ON_RAMP)] + ev=7 side=2 -> opens (0)", 0, ask(true, 1, 2, 16));
        eq("0.6.9 P2 [2, 14(ON_RAMP_SLIGHT_R)] + ev=7 side=2 -> opens (0)", 0, ask(true, 1, 2, 14));
        Out.aaSeenTurn(1, 8, 0, 0);   // OFF_RAMP left (ev=8, side=1)
        eq("0.6.9 P2 [2, 21(OFF_RAMP_SLIGHT_L)] + ev=8 side=1 -> opens (0)", 0, ask(true, 1, 2, 21));
        Out.aaSeenTurn(2, 4, 0, 0);   // TURN_NORMAL right (ev=4, side=2)
        eq("0.6.9 [2, 8(TURN_NORMAL_R)] + ev=4 side=2 -> opens (0)", 0, ask(true, 1, 2, 8));
        eq("0.6.9 P_STEP_OFF still disables t2n", 1, Out.aaPick(1, true, new int[] { 2, 26 }, true, false, 9, 2));
        // Review fix #1: Out.aaTurnMatches arms LeafiaNavBridge.turnPassed semanticReady for t2n
        Snapshot s26 = Snapshot.of(true, 500, 2, 26);
        Out.aaSeenTurn(2, 9, 0, 0);
        eq("0.6.9 aaTurnMatches: origMatch=true always passes through", true, Out.aaTurnMatches(s26, 2, 3, true));
        eq("0.6.9 aaTurnMatches: [2, 26] + ev=9 side=2 opens primary and matches turnPassed",
                true, Out.aaPrimary(s26, 1) == 0 && Out.aaTurnMatches(s26, 9, 2, false));
        eq("0.6.9 aaTurnMatches: wrong side (side=1) returns false", false, Out.aaTurnMatches(s26, 9, 1, false));
        eq("0.6.9 aaTurnMatches: unrelated event (ev=4) returns false", false, Out.aaTurnMatches(s26, 4, 2, false));
        // 0.6.9 Delivery #6: separated main TBT slot (step 0) + currentMain priority pass for 2 s ev=2 <-> ev=9 alternation
        StringBuilder bAlt = fresh();
        Trig.clock = 100000L;
        int sigEv2 = 0x7e000000 | (2 << 8) | 3;
        int sigEv9R = 0x7e000000 | (9 << 8) | 2;
        int sigEv9L = 0x7e000000 | (9 << 8) | 1;
        int sigEv4R = 0x7e000000 | (4 << 8) | 2;
        int nomatchCount = 0;
        for (int cycle = 0; cycle < 5; cycle++) {
            Trig.clock += 2000L;
            Out.aaSeenTurn(3, 2, 0, 0);
            int p2 = Out.aaPrimary(s26, 1);
            if (p2 != 0) nomatchCount++;
            yes("0.6.9 alt cycle " + cycle + " ev=2 is currentMain", Out.aaIsCurrentMainSig(sigEv2));
            Trig.clock += 2000L;
            Out.aaSeenTurn(2, 9, 0, 0);
            int p9 = Out.aaPrimary(s26, 1);
            if (p9 != 0) nomatchCount++;
            yes("0.6.9 alt cycle " + cycle + " ev=9 side=2 is currentMain", Out.aaIsCurrentMainSig(sigEv9R));
        }
        eq("0.6.9 2 s ev=2 <-> ev=9 alternation produces 0 nomatch gaps", 0, nomatchCount);
        yes("  aastep log has zero nomatch lines", !bAlt.toString().contains("why=nomatch"));
        eq("0.6.9 currentMain rejects wrong side (ev=9 side=1)", false, Out.aaIsCurrentMainSig(sigEv9L));
        eq("0.6.9 currentMain rejects unrelated maneuver (ev=4 side=2)", false, Out.aaIsCurrentMainSig(sigEv4R));
        eq("0.6.9 currentMain rejects non-LeafiaTurn sig", false, Out.aaIsCurrentMainSig(0x12000203));
        // 0.8.5, hud_aapair as shipped: name changes, straight on and plain turns are Leafia's choice again; a fork, a ramp, an exit that is the phone's first step still passes (what 0.6.9 was for)
        pairOff = "";
        Out.reset();
        Trig.clock += 2000L;
        ask(true, 1, 2, 26);
        eq("hud_aapair: the name change is not passed", false, Out.aaIsCurrentMainSig(sigEv2));
        eq("hud_aapair: the fork behind it is", true, Out.aaIsCurrentMainSig(sigEv9R));
        ask(true, 1, 36, 4);
        eq("hud_aapair: straight on is not passed", false, Out.aaIsCurrentMain(14, 3));
        ask(true, 0, 8);
        eq("hud_aapair: a right turn is Leafia's choice too", false, Out.aaIsCurrentMain(4, 2) || Out.aaIsCurrentMain(3, 2) || Out.aaIsCurrentMain(5, 2));
        pairOff = "1";
        Out.reset();
        // step 0 = 36 (STRAIGHT) and step 0 = 1 (DEPART) match ev=14 regardless of primaryIndex
        ask(true, 1, 36, 4);
        eq("0.6.9 step0=36 matches ev=14 as currentMain", true, Out.aaIsCurrentMain(14, 3));
        eq("0.6.9 step0=36 rejects ev=2", false, Out.aaIsCurrentMain(2, 3));
        ask(true, 1, 1, 7);
        eq("0.6.9 step0=1 (DEPART) matches ev=14 as currentMain", true, Out.aaIsCurrentMain(14, 3));
        // step0=14 (ON_RAMP_SLIGHT_R) dual-matches ev=7 side=2 in aaTurnMatches & currentMain
        Snapshot s14 = Snapshot.of(true, 300, 14);
        Out.aaPrimary(s14, 0);
        eq("0.6.9 step0=14 dual-matches ev=7 side=2 in aaTurnMatches", true, Out.aaTurnMatches(s14, 7, 2, false));
        eq("0.6.9 step0=14 dual-matches ev=7 side=2 in currentMain", true, Out.aaIsCurrentMain(7, 2));
        // Stale snapshot clears currentMain (MAIN_STEP_FRESH_MS = 15 s survives 2 s + jitter after 0x73 END; aaStepClear clears immediately)
        Trig.clock += 2500L;
        eq("0.6.9 2.5 s jitter after 0x8006 keeps currentMain alive", true, Out.aaIsCurrentMain(7, 2));
        Out.aaStepClear();
        eq("0.6.9 aaStepClear (invalidate) clears currentMain immediately", false, Out.aaIsCurrentMain(7, 2));
        Out.aaPrimary(s14, 0);
        Trig.clock += Out.MAIN_STEP_FRESH_MS + 1;
        eq("0.6.9 expired snapshot (>15 s) clears currentMain", false, Out.aaIsCurrentMain(7, 2));
        ask(false, -1, 2, 26);
        eq("0.6.9 non-fresh snapshot clears currentMain", false, Out.aaIsCurrentMain(2, 3));
        // n36=1 disables step0=36 AND t2n [2, 36]; orig >= 4 matches consistently
        fresh();
        P.put(Out.P_STEP_N36, "1");
        ask(true, 1, 36, 4);
        eq("0.6.9 n36=1 disables step0=36 currentMain", false, Out.aaIsCurrentMain(14, 3));
        Out.aaSeenTurn(3, 14, 0, 0);
        eq("0.6.9 n36=1 disables t2n [2, 36] in aaPrimary", 1, ask(true, 1, 2, 36));
        eq("0.6.9 n36=1 disables t2n [2, 36] in currentMain", false, Out.aaIsCurrentMain(14, 3));
        P.remove(Out.P_STEP_N36);
        fresh();
        Out.aaSeenTurn(2, 9, 0, 0);
        eq("0.6.9 orig=4 ([2,0,0,0,26]) matches in aaPrimary & currentMain", 0, ask(true, 4, 2, 0, 0, 0, 26));
        eq("  currentMain matches orig=4", true, Out.aaIsCurrentMain(9, 2));
        // Carbon AA #1 + #2: t2n [2, 26] updates lastRealStepAt -> 2 s [2] blip gets 3500 ms wait; aaReset clears nmSince/lastRealStepAt
        fresh();
        Out.aaSeenTurn(2, 9, 0, 0);
        eq("0.6.9 Carbon #1: t2n [2, 26] opens gate", 0, ask(true, 1, 2, 26));
        Trig.clock += 500;
        eq("0.6.9 Carbon #1: 2 s [2] blip holds", -1, ask(true, -1, 2));
        eq("0.6.9 Carbon #1: t2n recorded lastRealStepAt so aaHoldWaitMs extends to 3500 ms", 3500L, Out.aaHoldWaitMs());
        Out.aaReset();
        eq("0.6.9 Carbon #2: aaReset clears nmSince & lastRealStepAt", -1L, Out.aaHeldSince());
        eq("0.6.9 Carbon #2: aaHoldWaitMs back to default after aaReset", Out.aaBlankMs(), Out.aaHoldWaitMs());
        fresh();
        P.put(Out.P_STEP_OFF, "1");
        ask(true, 1, 2, 26);
        eq("0.6.9 P_STEP_OFF=1 disables currentMain", false, Out.aaIsCurrentMain(2, 3));
        P.clear();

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
        // 0.7.1: Leafia's own replay mark (LeafiaTurn.REPLAY): a replay with other numbers, or later than 100 ms, is not counted again
        final Runnable again = new Runnable() { public void run() { Out.aaSeenTurn(1, 4, 31, 3); } };
        b = fresh();
        Out.aaSeenTurn(1, 4, 30, 2);
        Trig.clock += 500; com.leafia.kr.LeafiaTurn.replay(again);   // other numbers, 500 ms later: the 100 ms rule would count it
        Trig.clock += 2000; Out.aaSeenTurn(1, 4, 30, 2);
        Out.end("aa", "release", "cleared", "blank", false);
        yes("Leafia's replay mark: a replay with other numbers is not counted: turn=2", b.toString().contains("EVT aastep-sum proj=aa n=2 e2=0 e14=0 turn=2 "));
        b = fresh();
        P.put(Out.P_LFRPL_OFF, "1");
        Out.aaSeenTurn(1, 4, 30, 2);
        Trig.clock += 500; com.leafia.kr.LeafiaTurn.replay(again);
        Trig.clock += 2000; Out.aaSeenTurn(1, 4, 30, 2);
        Out.end("aa", "release", "cleared", "blank", false);
        yes("hud_lfrpl=0 (lfrpl.off=1): the 100 ms rule only, as 0.7.0: turn=3", b.toString().contains("EVT aastep-sum proj=aa n=3 e2=0 e14=0 turn=3 "));
        P.remove(Out.P_LFRPL_OFF);
        b = fresh();
        Out.aaSeenTurn(1, 4, 30, 2);
        Trig.clock += 500; Out.aaSeenTurn(1, 4, 31, 3);   // the phone's own new call (no mark): counted
        Out.end("aa", "release", "cleared", "blank", false);
        yes("no mark: a call with other numbers counts: turn=2", b.toString().contains("EVT aastep-sum proj=aa n=2 e2=0 e14=0 turn=2 "));
        yes("the mark is read only on its own thread: cleared after the replay", !Out.leafiaReplay());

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

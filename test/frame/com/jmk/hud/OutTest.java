package com.jmk.hud;

import com.hkmc.cluster.NavigationCluster;

import java.util.HashMap;

/** jmk-autoplay-hud 0.3.21: Out (rule C, the HUD picture and text, the frame record and its four checks, the ends) on the Mac JVM; test/jvm/run-jvm.sh runs it. */
public final class OutTest {
    static int ok, bad;
    static int kmh = 36;   // 10 m/s
    static final HashMap<String, String> P = new HashMap<String, String>();

    static void eq(String what, Object want, Object got) {
        if (want == null ? got == null : want.equals(got)) ok++;
        else { bad++; System.out.println("FAIL  " + what + ": want " + want + ", got " + got); }
    }

    static void yes(String what, boolean b) { eq(what, true, b); }

    /** hud_aapair: the older tests are what 0 (0.8.4) must still do; HudPairTest has the shipped state */
    static String pairOff = "1";

    static StringBuilder fresh() {
        Out.reset();
        StringBuilder b = new StringBuilder();
        Out.sink = b;
        NavigationCluster.CALLS.clear();
        return b;
    }

    static int lines(StringBuilder b, String k) {
        int n = 0, i = 0;
        String s = b.toString();
        while ((i = s.indexOf(k, i)) >= 0) { n++; i += k.length(); }
        return n;
    }

    /** one update of the rule: key (event*16+side), metres, second */
    static boolean c(int key, int m, int sec) { return Out.decide(key, m, sec * 1000L, kmh); }

    public static void main(String[] a) {
        Trig.clock = 0;
        Trig.env = new Trig.Env() {
            public int kmh() { return kmh; }
            public String prop(String k) { String v = P.get(k); return v == null && k.equals(Out.P_PAIR_OFF) ? pairOff : v; }
        };
        // ---------------------------------------------------------------- rule C
        StringBuilder b = fresh();
        boolean all = true;
        for (int s = 0; s < 30; s++) all &= c(4 * 16 + 2, 900 - 10 * s, s);
        yes("rule C: a steady approach at the speed: every update goes out", all);
        yes("rule C: no out-c line for it", lines(b, "EVT out-c") == 0);

        fresh();
        c(66, 900, 0); c(66, 890, 1);
        eq("rule C: one far spike (6900) is dropped", false, c(66, 6900, 2));
        eq("rule C: the series goes on", true, c(66, 870, 3));
        eq("rule C: one low dip (440 among 6900s) is dropped", true, c(66, 860, 4) && !c(66, 300, 5) && c(66, 840, 6));

        fresh();
        c(66, 300, 0); c(66, 200, 10); c(66, 100, 20); c(66, 5, 29);
        b = Out.sink;
        eq("rule C (next batch, the passed series): the next maneuver after the turn (5 m left): its first update goes out at once", true, c(9 * 16 + 2, 3000, 30));
        yes("  one out-c pass line (exp: the passed series' projection, last: its metres)", lines(b, "EVT out-c res=pass m=3000 exp=-5 last=5 kmh=36 n=1") == 1);
        eq("  counted pass, not late or rejected", "1/0/0", Out.nPass + "/" + Out.nLate + "/" + Out.nRej);
        eq("  the second update of it goes on", true, c(9 * 16 + 2, 2990, 31));
        fresh();   // the field (6YAY, TEEQ: the same maneuver kind next; 8 m / 25 m left, its projection still above 0)
        c(66, 300, 0); c(66, 25, 27);
        eq("rule C: the same key, 25 m left 1 s ago (projection 15 m): the next turn's 648 goes out at once", true, c(66, 648, 28));
        fresh();   // XYK6: the phone repeats the shown metres; the projection runs from when they first came
        kmh = 25;
        c(66, 300, 0); c(66, 76, 30);
        for (int s = 31; s <= 52; s++) c(66, 76, s);
        eq("rule C: 76 m repeated for 22 s at 25 km/h (projection from its first time: under 0): the next turn's 630 goes out at once", true, c(66, 630, 53));
        kmh = 36;
        fresh();
        c(66, 900, 0); c(66, 400, 50);
        eq("rule C: the shown series 400 m away (not passed): a new series' first update still waits", false, c(9 * 16 + 2, 3000, 51));
        eq("  and the second confirms it as before", true, c(9 * 16 + 2, 2990, 52));
        eq("  counted late, no pass", "1/0", Out.nLate + "/" + Out.nPass);
        fresh();
        P.put(Out.P_PASS_OFF, "1");
        c(66, 300, 0); c(66, 200, 10); c(66, 100, 20); c(66, 5, 29);
        b = Out.sink;
        eq("rule C, the switch off (persist.gen5w.hud.rulec.off=1): the first update after the turn waits as before", false, c(9 * 16 + 2, 3000, 30));
        eq("  the second update of it confirms it", true, c(9 * 16 + 2, 2990, 31));
        eq("  one update counted late", 1, Out.nLate);
        yes("  an out-c late line", lines(b, "EVT out-c res=late") == 1);
        P.remove(Out.P_PASS_OFF);
        fresh();   // the phone alternating two maneuvers near the turn (40 m): the far one may show for one update, then the near one is back and stays
        c(2 * 16 + 3, 100, 0); c(2 * 16 + 3, 40, 6);
        int farShown = 0, nearBack = 0;
        for (int s = 7; s < 11; s += 2) {
            if (c(9 * 16 + 2, 3300 - 10 * s, s)) farShown++;
            if (c(2 * 16 + 3, Math.max(1, 40 - 10 * (s - 6)), s + 1)) nearBack++;
        }
        yes("rule C: alternating near the turn: the far one shows once (pass), the near one comes back every time", farShown == 1 && nearBack == 2);
        eq("  the near one back after the provisional far one: not counted late", 0, Out.nLate);
        // review before the lock (F): the next turn already followed (its first updates dropped while the phone repeated the passed turn's 76 m): it goes out once the
        // projection from when 76 first came is under 0, not only on a fresh series — and once shown, repeated 76 m never switches back (0.6.8 h40 alternation fix)
        fresh();
        kmh = 25;
        c(66, 300, 0); c(66, 76, 30);
        int outF = 0, flipBackF = 0;
        for (int s = 31; s <= 70; s += 2) {
            if (c(146, 630 - 7 * (s - 31), s)) outF++;
            if (c(66, 76, s + 1) && outF > 0) flipBackF++;
        }
        yes("rule C (review F): the next turn while 76 m repeats at 25 km/h: it goes out within the first updates", outF >= 15);
        eq("rule C (0.6.8): once next turn goes out, repeated passed 76 m never switches back (no alternation)", 0, flipBackF);
        eq("rule C (0.6.8): no alternating late inflation", true, Out.nLate <= 6);
        kmh = 36;
        fresh();   // review G
        c(66, 900, 0); c(66, 400, 50);
        eq("rule C (review G): a far new series dropped while 400 m away", false, c(146, 3000, 51));
        for (int s = 60; s <= 88; s++) c(66, 300 - 10 * (s - 60), s);
        yes("  after the turn (20 m left 1 s ago), that followed series goes out once the near projection is 0 (within 2 s; <= 50 m alone does not switch a followed series: no flips)", c(146, 2620, 89) || c(146, 2610, 90));
        // review A: a stop does not count as travel (the distance is summed update by update at each update's speed; a silent gap counts at most 5 s)
        fresh();
        kmh = 0;
        for (int s = 0; s <= 60; s++) c(66, 400, s);
        kmh = 50;
        eq("rule C (review A): 400 m, a 60 s stop, then 50 km/h: another maneuver's 3000 m is NOT shown at once", false, c(146, 3000, 61));
        fresh();
        kmh = 30;
        c(66, 300, 0); c(66, 150, 10);
        eq("rule C (review A3): 150 m, then silent for 20 s, 30 km/h: the gap counts 5 s only (42 m): not passed", false, c(146, 3000, 30));
        kmh = 36;
        // review H: a mixed update (the shown key, far metres) within 50 m of the turn shows once, then the near series is back (documented in PROCESS-FLOWS)
        fresh();
        c(66, 100, 0); c(66, 40, 6);
        eq("rule C (review H): the shown key at 3000 m with 40 m left: provisional, out once", true, c(66, 3000, 7));
        eq("  the near 30 m back: out, not late", true, c(66, 30, 8));
        eq("  counts: pass 1, late 0", "1/0", Out.nPass + "/" + Out.nLate);
        // review B: the road name of the provisional series does not stay on the cluster when the older series comes back
        fresh();
        NavigationCluster ncb = new NavigationCluster();
        Out.aaDecide(2, 3, 100, 0); Out.aaName("N1"); Out.aaGo(); Out.aaNameSend(ncb);
        Out.aaDecide(2, 3, 40, 6000); Out.aaGo(); Out.aaNameSend(ncb);
        Out.aaDecide(9, 2, 3230, 7000); Out.aaName("N2"); Out.aaGo(); Out.aaNameSend(ncb);
        Out.aaDecide(2, 3, 30, 8000); Out.aaGo(); Out.aaNameSend(ncb);
        eq("rule C (review B): N1, the provisional N2, then N1 again with the near series back", "[name N1, name N2, name N1]", NavigationCluster.CALLS.toString());
        fresh();
        Out.aaDecide(2, 3, 100, 0); Out.aaName("N1"); Out.aaGo(); Out.aaNameSend(ncb);
        Out.aaDecide(2, 3, 40, 6000); Out.aaGo(); Out.aaNameSend(ncb);
        Out.aaDecide(9, 2, 3230, 7000); Out.aaName("N2"); Out.aaGo(); Out.aaNameSend(ncb);
        Out.aaDecide(9, 2, 3220, 8000); Out.aaGo(); Out.aaNameSend(ncb);
        eq("  confirmed instead: N2 stays (no name sent again)", "[name N1, name N2]", NavigationCluster.CALLS.toString());
        fresh();   // the field (62W2): 7 m passed, a near update of another maneuver (15 m), then the real next turn of the passed kind at 51 m: it is not held back
        c(65, 100, 0); c(65, 7, 9);
        eq("rule C: the other maneuver's 15 m right after the turn: provisional, out", true, c(66, 15, 10));
        eq("  the real next turn (51 m, the passed series' kind) right after it: out, not held", true, c(65, 51, 11));
        eq("  and it goes on", true, c(65, 45, 12));
        fresh();   // the field (L2RJ): 3 m passed, 5100 m of the same kind, then 5100 m with the other side: the second new series also goes out at once
        c(146, 100, 0); c(146, 3, 9);
        eq("rule C: 5100 m right after the turn: out", true, c(146, 5100, 10));
        eq("  5100 m with the other side right after it (the first not confirmed): out", true, c(145, 5100, 11));
        eq("  and it goes on", true, c(145, 5090, 12));

        fresh();   // the phone alternating two maneuvers (the near one shown): the far one never goes out
        int shownFar = 0;
        for (int s = 0; s < 40; s += 2) {
            if (!c(2 * 16 + 3, 700 - 10 * s, s)) bad++;
            if (c(9 * 16 + 2, 3300 - 10 * s, s + 1)) shownFar++;
        }
        eq("rule C: alternating 700 / 3300: the far series never goes out", 0, shownFar);
        yes("rule C: and the near one always does", bad == 0);
        // the near maneuver is passed: the far one comes alone and is shown at once (it was confirmed while the near one was live)
        eq("rule C: after the near one is passed (its projection under 0), the far one goes out", true, c(9 * 16 + 2, 2900, 75) || c(9 * 16 + 2, 2890, 76));

        fresh();   // alternating, the far series first in the run: the nearer wins after one round
        c(9 * 16 + 2, 3000, 0); c(9 * 16 + 2, 2990, 1);
        boolean nearIn = false;
        for (int s = 2; s < 12; s += 2) { boolean x = c(2 * 16 + 3, 600 - 10 * s, s); nearIn |= x; c(9 * 16 + 2, 3000 - 10 * s, s + 1); }
        yes("rule C: a nearer series that keeps coming beside the shown one takes over", nearIn);
        eq("rule C: then the far one is dropped", false, c(9 * 16 + 2, 2870, 13));

        fresh();
        c(66, 800, 0); c(66, 790, 1);
        eq("rule C: a mixed update (the shown maneuver's key with the other series' metres) is dropped", false, c(66, 2900, 2));
        eq("rule C: a new key at the same distance waits one update", false, c(3 * 16 + 2, 770, 3));
        eq("rule C: and goes out with the next one of the same key", true, c(3 * 16 + 2, 760, 4));

        fresh();
        kmh = -1;
        eq("rule C: no speed reading: the rule is off (a jump goes out)", true, c(66, 800, 0) && c(66, 5000, 1) && c(66, 300, 2));
        kmh = 36;
        eq("rule C: the speed back: the rule is on", false, c(66, 5000, 3));

        fresh();
        kmh = 0;
        c(66, 400, 0);
        eq("rule C: standing still, a reroute (fresh series) waits one update", false, c(4 * 16 + 1, 1200, 5));
        eq("rule C: and goes out with the next", true, c(4 * 16 + 1, 1200, 6));
        kmh = 36;

        // 0.6.9: returning to a long-running track after a brief ev=2 blip must NOT inflate nLate by lifetime hits
        fresh();
        for (int s = 0; s < 50; s++) c(9 * 16 + 2, 2000 - 10 * s, s);    // 50 hits on fork_right
        // 2 s ev=2 blip takes over at 150 m (nearer than 1500 m)
        c(2 * 16 + 3, 150, 51);
        eq("0.6.9 waitHits: nearer ev=2 blip takes over on 2nd hit", true, c(2 * 16 + 3, 140, 52));
        // fork_right returns and waits for ev=2 to age out (~3 updates): nLate must reflect ONLY actual wait rejects (<=3), NOT 50+!
        int lateBefore = Out.nLate;
        for (int s = 53; s <= 57; s++) c(9 * 16 + 2, 1470 - 10 * (s - 53), s);
        yes("0.6.9 waitHits: returning to 50-hit track adds <= 3 to nLate (was 50+)", Out.nLate - lateBefore <= 3);
        // Review fix #6: immediate takeover on 1st returning update (0 rejects of A) adds 0 to nLate
        fresh();
        for (int s = 0; s < 10; s++) c(9 * 16 + 2, 2000 - 10 * s, s);
        c(2 * 16 + 3, 150, 11); c(2 * 16 + 3, 140, 12);   // B takes over (non-provisional)
        int lateBeforeImm = Out.nLate;
        // B expires (16 s later -> projection < 0 -> !coming), A returns on its very 1st update -> 0 rejects -> +0 nLate
        eq("0.6.9 waitHits: immediate takeover after !coming accepted", true, c(9 * 16 + 2, 1740, 28));
        eq("0.6.9 waitHits: immediate 1st-hit takeover adds 0 to nLate", lateBeforeImm, Out.nLate);

        // 0.6.9: 10-20 ms dual-distance burst while a is 16..50 m away (proj > 0) does NOT fire provisional pass
        fresh();
        Out.decide(9 * 16 + 2, 100, 0L, 36);
        Out.decide(9 * 16 + 2, 40, 6000L, 36);
        eq("0.6.9 burst: 15 ms later far duplicate (1200 m) while a is 40 m away is dropped (no false pass)",
                false, Out.decide(9 * 16 + 2, 1200, 6015L, 36));
        eq("0.6.9 burst: 1000 ms later genuine next turn (1200 m) still fires pass",
                true, Out.decide(9 * 16 + 2, 1200, 7000L, 36));

        // aaGo and the waiting road name
        fresh();
        NavigationCluster nc = new NavigationCluster();
        Out.aaDecide(4, 2, 900, 0); Out.aaDecide(4, 2, 890, 1000);
        Out.aaName("우회전 테헤란로");
        eq("aaGo: an accepted update goes", true, Out.aaGo());
        Out.aaNameSend(nc);
        eq("aaNameSend: the waiting name goes to the cluster once", "name 우회전 테헤란로", NavigationCluster.CALLS.isEmpty() ? null : NavigationCluster.CALLS.get(0));
        Out.aaNameSend(nc);
        eq("aaNameSend: nothing twice", 1, NavigationCluster.CALLS.size());
        Out.aaDecide(9, 2, 4000, 2000);
        Out.aaName("좌측 방향 경부고속도로");
        eq("aaGo: a dropped update does not go", false, Out.aaGo());
        Out.aaNameSend(nc);
        eq("aaGo: the road name of a dropped update never goes out", 1, NavigationCluster.CALLS.size());
        eq("aaGo: no decision asked = go (Leafia gave no frame)", true, Out.aaGo());

        // 0.3.22: the road name of a dropped update waits and goes out with the first accepted update of its maneuver
        fresh();
        NavigationCluster.CALLS.clear();
        Out.aaDecide(4, 2, 900, 0);
        Out.aaName("우회전 A로"); Out.aaGo(); Out.aaNameSend(nc);
        NavigationCluster.CALLS.clear();
        Out.aaDecide(9, 2, 4000, 1000);                 // a new maneuver far off the series: dropped (a series is followed first)
        Out.clTextAa("B로", "좌회전 B로"); Out.aaName("좌회전 B로");
        eq("carry: the dropped update is dropped", false, Out.aaGo());
        Out.aaNameSend(nc);
        eq("carry: nothing goes out with it", 0, NavigationCluster.CALLS.size());
        Out.hudSent("x");
        eq("carry: the HUD text of the dropped name is not 'the cluster's' (no stored text)", "B로", Out.hudText("B로"));
        Out.aaDecide(9, 2, 3990, 2000);                 // the next update of that maneuver is accepted, a distance update without a name
        eq("carry: the confirming update goes", true, Out.aaGo());
        Out.aaNameSend(nc);
        eq("carry: its road name goes out with it, once", "[name 좌회전 B로]", NavigationCluster.CALLS.toString());
        eq("carry: and its text is the cluster's text now", "좌회전 B로", Out.hudText("B로"));
        Out.aaDecide(9, 2, 3980, 3000); Out.aaGo(); Out.aaNameSend(nc);
        eq("carry: not sent twice", 1, NavigationCluster.CALLS.size());
        // a name of its own replaces the waiting one; another maneuver drops it
        NavigationCluster.CALLS.clear();
        Out.aaDecide(7, 2, 8000, 4000); Out.aaName("C"); Out.clTextAa("C", "C"); Out.aaGo();       // dropped: waits
        kmh = -1;   // no speed: every update goes
        Out.aaDecide(4, 2, 3970, 5000); eq("carry: an update of another maneuver goes", true, Out.aaGo()); Out.aaNameSend(nc);
        eq("carry: and the waiting name of the other maneuver is dropped, not sent", 0, NavigationCluster.CALLS.size());
        Out.aaDecide(7, 2, 7990, 6000); Out.aaGo(); Out.aaNameSend(nc);
        eq("carry: the dropped one is gone for good", 0, NavigationCluster.CALLS.size());
        kmh = 36;

        // ---------------------------------------------------------------- the HUD picture
        fresh();
        eq("hudPic: an id of 64 or more as it is", 67, Out.hudPic(nc, 67, -1));
        eq("hudPic: 3 (arrival flag) -> its HUD twin 112", 112, Out.hudPic(nc, 3, 67));
        eq("hudPic: no list frame for the twin itself here", 0, NavigationCluster.CALLS.size());
        eq("hudPic: 8 (no picture) -> no frame", -1, Out.hudPic(nc, 8, 67));
        eq("hudPic: the HUD list blanked twice (as sendHudBlank) when a frame was on it", "[list 2 242 0, list 2 242 0]", NavigationCluster.CALLS.toString());
        Out.hudPic(nc, 8, -1);
        eq("hudPic: nothing sent when the HUD has no frame", 2, NavigationCluster.CALLS.size());
        eq("hudPic: a null cluster: -1, nothing thrown", -1, Out.hudPic(null, 13, 67));

        // ---------------------------------------------------------------- the texts and Word's one rule
        fresh();
        Out.clText("테헤란로", "우회전 테헤란로");
        eq("hudText: the same name -> the cluster's text", "우회전 테헤란로", Out.hudText("테헤란로"));
        eq("hudText: another name -> as it came", "강남대로", Out.hudText("강남대로"));
        Out.clText("가", "0123456789012345678901234567890123456789");
        eq("hudText: a cluster text over 39 characters is not put on the HUD", "가", Out.hudText("가"));
        Vals.W w = new Vals.W();
        w.max = 60;
        eq("Word.join: word + name within 39 characters", "좌회전 강남대로", Word.join(w, "좌회전", "강남대로"));
        String long36 = "가나다라마바사아자차카타파하가나다라마바사아자차카타파하가나다라마바사아";
        eq("Word.join: over 39 characters (the slot allows 60): the name alone, on both units", long36, Word.join(w, "좌회전", long36));
        w.max = 20;
        eq("Word.join: the slot's own shorter limit still holds", "가나다라마바사아자차카타파하가나다라마바", Word.join(w, "좌회전", "가나다라마바사아자차카타파하가나다라마바"));

        // ---------------------------------------------------------------- the frame record and the checks
        b = fresh();
        Out.clText("테헤란로", "우회전 테헤란로");
        Out.metres(250);
        Out.cl("cp", 4, 67, 13, 90f);
        Out.hudSent("우회전 테헤란로");
        Out.close();
        yes("record: one EVT out line, no miss", lines(b, "EVT out proj=cp idx=4 far=67 near=13@90 m=250 txt=8/") == 1 && lines(b, "mis=-") == 1);
        yes("record: numbers only, never the text", b.indexOf("테헤란로") < 0);
        Out.cl("cp", 4, 67, 13, 90f); Out.hudSame(); Out.close();
        eq("record: the same frame again: no second line (only the metres or sent / same changed)", 1, lines(b, "EVT out proj="));
        Out.cl("cp", 4, 67, 13, 270f); Out.hudSame(); Out.close();
        yes("check dir: far 67 (right) with the near layout at 270 (left) is a miss", lines(b, "mis=dir") == 1);
        Out.cl("cp", 5, 70, 70, 0f); Out.close();
        yes("check hudpic: a cluster picture and nothing for the HUD is a miss", lines(b, "mis=hudpic") == 1);
        Out.clText("강남대로", "강남대로");
        Out.cl("cp", 6, 66, 66, 0f); Out.hudSent("테헤란로"); Out.close();
        yes("check text: the HUD's text not the cluster's is a miss", lines(b, "mis=text") == 1);
        Out.cl("cp", 7, 8, 8, 0f); Out.hudPic(nc, 8, 66); Out.close();
        yes("check hudpic: no cluster picture (8) and the HUD blanked: no miss", lines(b, "hud=blank mis=-") == 1);
        Out.cl("cp", 8, 112, 3, 0f); eq("twin in the record", 112, Out.hudPic(nc, 3, -1)); Out.hudSent("x"); Out.close();
        yes("record: hud=twin", lines(b, "hud=twin") == 1);
        Out.end("cp", "phone-stop", "cleared", "blank", true);
        yes("end: the out-end line", lines(b, "EVT out-end proj=cp why=phone-stop cl=cleared hud=blank") == 1);
        yes("end: the day's sums: 7 frames, dir 1, hudpic 1, text 1 (the twin's x against 강남대로 too: 2), end 0", lines(b, "EVT out-sum proj=cp frames=7 dir=1 hudpic=1 text=2 end=0") == 1);
        Out.end("cp", "session-end", "none", "blank", false);
        eq("end: nothing showing: no out-end line, no empty sums", 1, lines(b, "EVT out-end"));
        Out.cl("cp", 1, 67, 67, 0f); Out.hudSent("y"); Out.close();
        Out.end("cp", "other", "kept", "blank", true);
        yes("check end: the HUD blanked and the cluster kept its picture is a miss", lines(b, "end=1") == 1);
        Out.cl("aa", -1, 67, 67, 0f); Out.close();
        Out.end("aa", "release", "cleared", "blank", true);
        yes("end aa: its own sums with rule C's numbers", lines(b, "EVT out-sum proj=aa frames=1 dir=0 hudpic=1 text=0 end=0 rej=0 late=0 pass=0") == 1);
        // the direction classes
        eq("dir: far 173 (fork right) and the near fork at 22.5", false, Out.dirMiss(173, 13, 22.5f));
        eq("dir: far 105 (roundabout left) and 33 at 270", false, Out.dirMiss(105, 33, 270f));
        eq("dir: far 164 (exit right) and 18 (exit left)", true, Out.dirMiss(164, 18, 0f));
        eq("dir: a straight or unknown class never counts", false, Out.dirMiss(65, 13, 90f));
        // the tester's text dump
        b = fresh();
        P.put("persist.gen5w.hud.textdump", "1");
        Out.clText("a", "a"); Out.cl("cp", 1, 67, 67, 0f); Out.hudSent("a"); Out.close();
        yes("textdump: the exact texts to JMKTXT only with the switch", lines(b, "JMKTXT out proj=cp cl=a hud=a") == 1);
        P.remove("persist.gen5w.hud.textdump");
        Out.cl("cp", 1, 67, 67, 0f); Out.clText("b", "b"); Out.hudSent("b"); Out.close();
        eq("textdump: none without it", 1, lines(b, "JMKTXT"));
        // five hundred frames: a sum line without an end
        b = fresh();
        for (int i = 0; i < Out.SUM_EVERY; i++) { Out.cl("aa", -1, 67, 67, 0f); Out.hudSame(); Out.close(); }
        yes("sum: every 500 frames", lines(b, "EVT out-sum proj=aa frames=500") == 1);

        // 0.8.4: hud_rulec_cfg runtime tuning + nBack / nFclr counters + hud_turn_cfg nostepNear
        b = fresh();
        P.put("persist.gen5w.hud.rulec.cfg", "80;20;2;40;3000");
        P.put("persist.gen5w.hud.turn.cfg", "20;65;110;35;2000;75");
        Out.aaReset();
        eq("turn_cfg: 6th field overrides aaNostepNear", 75, Out.aaNostepNear());
        // Establish track A at 35 m (<= passNear 40) -> provisional pass to B -> return to A increments nBack
        eq("rulec_cfg: track A accepted", true, Out.decide(10, 35, 1000L, 36));
        eq("rulec_cfg: provisional pass B accepted (A<=40)", true, Out.decide(20, 400, 1500L, 36));
        eq("rulec_cfg: A returns -> nBack", true, Out.decide(10, 25, 2000L, 36));
        eq("rulec_cfg: nBack counted", 1, Out.nBack);
        // False-clear: noteNostepClear while on track A, then track A resumes normally within 5 s -> nFclr
        Trig.clock = 2500L;
        Out.noteNostepClear();
        Trig.clock = 3000L;
        eq("rulec_cfg: track A resumes after nostep clear", true, Out.decide(10, 15, 3000L, 36));
        eq("rulec_cfg: nFclr counted", 1, Out.nFclr);
        Out.end("aa", "release", "cleared", "blank", true);
        yes("out-sum includes back=1 fclr=1", lines(b, "back=1 fclr=1") == 1);
        Trig.clock = 0L;
        // Audit round2: hud_rulec_cfg MUST apply BEFORE the very first mismatch fit() check
        b = fresh();
        P.put("persist.gen5w.hud.rulec.cfg", "30;10;2;40;3000");
        Out.aaReset();
        eq("rulec_cfg first-fit: initial accept at 500 m", true, Out.decide(10, 500, 1000L, 36));
        // 1 s later at 10 m/s: expected 490 m. With default tolM=150, 390 m (dev=100) would accept; with cfg tolM=30 + 10%=31 m, MUST reject on the very first check!
        eq("rulec_cfg first-fit: dev=100 rejected by cfg tolM=30 on very first mismatch", false, Out.decide(10, 390, 2000L, 36));
        P.remove("persist.gen5w.hud.rulec.cfg");
        P.remove("persist.gen5w.hud.turn.cfg");
        Out.aaReset();
        eq("turn_cfg: cleared restores default aaNostepNear", Release.NOSTEP_NEAR, Out.aaNostepNear());

        System.out.println("out: " + ok + " ok, " + bad + " bad");
    }
}

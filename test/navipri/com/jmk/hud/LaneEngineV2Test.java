package com.jmk.hud;

/**
 * jmk-autoplay-hud 0.8.3: Unit tests for proprietary LaneEngineV2 (TTC + topology, continuous cost scoring,
 * Junction FSM + passing lock + hysteresis, 3-tier grey dimming, server Config parsing/clamping).
 */
public final class LaneEngineV2Test {
    static int ok, bad;

    static void eq(String what, Object want, Object got) {
        if (String.valueOf(want).equals(String.valueOf(got))) ok++;
        else { bad++; System.out.println("FAIL " + what + ": want " + want + " got " + got); }
    }

    static byte[] lanes(int[]... ids) {
        byte[] f = new byte[81];
        f[0] = (byte) 0xf1;
        f[1] = (byte) ids.length;
        for (int k = 0; k < ids.length; k++) {
            int st = 0;
            for (int j = 0; j < ids[k].length; j++) {
                st |= 1 << (2 * j);
                f[19 + 3 * k + j] = (byte) ids[k][j];
            }
            f[3 + k] = (byte) st;
        }
        return f;
    }

    static final int[] L = { 7 }, R = { 3 }, S = { 1 }, U = { 5 }, UL = { 10, 14 }, SR = { 16, 18 }, SL = { 9, 12 };

    public static void main(String[] a) {
        // 1. Config parsing + safe clamping + offline fallback
        LaneEngineV2.Config d = LaneEngineV2.Config.parse(null);
        eq("config null -> default ttcTown10", 22, d.ttcTown10);
        eq("config bad -> default", 25, LaneEngineV2.Config.parse("bad;data").tGapMax);
        LaneEngineV2.Config cl = LaneEngineV2.Config.parse("1;999;0;500;-5;2;999;999");
        eq("config clamps low/high bounds", "5/120/5/100/0/10/60/60",
                cl.ttcTown10 + "/" + cl.ttcHwy10 + "/" + cl.tGapMax + "/" + cl.cShared + "/" + cl.cMargin + "/" + cl.passDistM + "/" + cl.passTtc10 + "/" + cl.hystCost);
        LaneEngineV2.Config custom = LaneEngineV2.Config.parse("18;30;20;10;15;25;15;8");
        eq("config parses custom server params", "18/30/20/10/15/25/15/8",
                custom.ttcTown10 + "/" + custom.ttcHwy10 + "/" + custom.tGapMax + "/" + custom.cShared + "/" + custom.cMargin + "/" + custom.passDistM + "/" + custom.passTtc10 + "/" + custom.hystCost);

        // 2. Stage 1: TTC junction alignment (owner U-turn case: lanes 83m, U-turn 361m at 60 km/h)
        byte[] f5 = lanes(UL, S, S, S, R);
        LaneEngineV2.Out beforeU = LaneEngineV2.evalOnce(f5, 5, new int[] { StockLanes.EV_UTURN, StockLanes.LEFT }, null, -1, 361, 60, 83, d);
        eq("ttc before turn (dt ~ 16.7s >> 3.3s): straight lane at left end", 1 << 1, beforeU.rec.pick);
        eq("ttc before turn why", "v2/ttc-before/uturn", beforeU.rec.why);

        // At same junction (bd=120m, dm=110m at 50km/h -> dt=0.72s <= 2.2s): picks right turn lane
        LaneEngineV2.Out atR = LaneEngineV2.evalOnce(f5, 5, new int[] { StockLanes.EV_TURN, StockLanes.RIGHT }, null, -1, 120, 50, 110, d);
        eq("ttc at turn: picks right lane 4", 1 << 4, atR.rec.pick);
        eq("elimMask marks opposite-side/U-turn-only lane 0", 1 << 0, atR.elimMask);

        // 3. Stage 2: Continuous cost scoring (2 right lanes: shared SR at k=2 + dedicated R at k=3)
        byte[] f4 = lanes(L, S, SR, R);
        // No next turn: dedicated R costs 0, shared SR costs cShared=15 <= cMargin=20 -> BOTH picked
        LaneEngineV2.Out bothR = LaneEngineV2.evalOnce(f4, 4, new int[] { StockLanes.EV_TURN, StockLanes.RIGHT }, null, -1, 80, 40, 80, d);
        eq("cost scoring: no next turn picks both SR and R (15 <= 20)", (1 << 2) | (1 << 3), bothR.rec.pick);
        // Urgent next LEFT turn in 100m at 50km/h (tGap=7.2s): k=2 (left end of cand) has cNext=0 (total 15), k=3 has cNext~32 (total 32 -> 32 <= 15+20=35; tighten margin to 10 or shorter gap 40m -> narrows to k=2!)
        long[] nextL = new long[] { StockLanes.EV_TURN, StockLanes.LEFT, 120 };
        LaneEngineV2.Out narrowL = LaneEngineV2.evalOnce(f4, 4, new int[] { StockLanes.EV_TURN, StockLanes.RIGHT }, nextL, 40, 80, 50, 80, d);
        eq("cost scoring: urgent next left turn narrows to left-most right lane k=2", 1 << 2, narrowL.rec.pick);
        // Far next LEFT turn (gap 800m at 50km/h, tGap=57s > 25s): no narrowing -> both k=2 and k=3
        LaneEngineV2.Out farNext = LaneEngineV2.evalOnce(f4, 4, new int[] { StockLanes.EV_TURN, StockLanes.RIGHT }, nextL, 800, 80, 50, 80, d);
        eq("cost scoring: far next left turn keeps both right lanes", (1 << 2) | (1 << 3), farNext.rec.pick);

        // 4. Stage 3: Junction FSM passing lock & hysteresis
        LaneEngineV2.Session sess = new LaneEngineV2.Session();
        // Approach at 80m -> locked to k=2 (urgent next left)
        LaneEngineV2.Out s1 = sess.eval(f4, 4, new int[] { StockLanes.EV_TURN, StockLanes.RIGHT }, nextL, 40, 80, 50, 80, 1000L, d);
        eq("fsm locked at 80m", LaneEngineV2.ST_LOCKED, s1.state);
        eq("fsm locked pick k=2", 1 << 2, s1.rec.pick);
        // Passing at 20m (<= passDistM 30m) even if next-turn disappears -> holds locked lane k=2!
        LaneEngineV2.Out s2 = sess.eval(f4, 4, new int[] { StockLanes.EV_TURN, StockLanes.RIGHT }, null, -1, 20, 50, 20, 2000L, d);
        eq("fsm enters PASSING and holds locked pick k=2", LaneEngineV2.ST_PASSING, s2.state);
        eq("fsm passing lock holds k=2", 1 << 2, s2.rec.pick);
        // Distance jumps up to 350m (new junction) -> resets FSM cleanly
        LaneEngineV2.Out s3 = sess.eval(f4, 4, new int[] { StockLanes.EV_TURN, StockLanes.RIGHT }, null, -1, 350, 50, 350, 3000L, d);
        eq("fsm resets on new junction jump", LaneEngineV2.ST_LOCKED, s3.state);
        eq("fsm new junction picks both right lanes", (1 << 2) | (1 << 3), s3.rec.pick);

        // 5. Stage 4: 3-tier grey dimming (greyOn=false leaves eliminated lane white; greyOn=true dims to grey=3)
        byte[] wNoGrey = f4.clone();
        LaneEngineV2.paintV2(wNoGrey, 4, bothR.rec, bothR.elimMask, false);
        eq("grey OFF: eliminated left lane 0 stays white (1)", 1, wNoGrey[3] & 3);
        byte[] wGrey = f4.clone();
        LaneEngineV2.paintV2(wGrey, 4, bothR.rec, bothR.elimMask, true);
        eq("grey ON: eliminated left lane 0 dimmed to grey (3)", 3, wGrey[3] & 3);
        eq("grey ON: straight lane 1 stays white (1)", 1, wGrey[4] & 3);
        eq("grey ON: picked right lane 3 painted blue (2)", 2, wGrey[6] & 3);

        // 6. 0.8.4 greyMode (owner 12-22 photo: [UL, S, S, S, R] at 51m straight intersection before 704m right turn)
        LaneEngineV2.Out photoBefore = LaneEngineV2.evalOnce(f5, 5, new int[] { StockLanes.EV_TURN, StockLanes.RIGHT }, null, -1, 704, 50, 51, d);
        eq("photo 51m/704m right turn: picks right-most straight lane k=3", 1 << 3, photoBefore.rec.pick);
        eq("photo greyMode=1 (default): dims BOTH U/L lane 0 AND premature R lane 4", (1 << 0) | (1 << 4), photoBefore.elimMask);
        byte[] wPhoto = f5.clone();
        LaneEngineV2.paintV2(wPhoto, 5, photoBefore.rec, photoBefore.elimMask, true);
        eq("photo painted: lane 0 (UL) grey (3)", 3, wPhoto[3] & 3);
        eq("photo painted: lane 1 (S) white (1)", 1, wPhoto[4] & 3);
        eq("photo painted: lane 2 (S) white (1)", 1, wPhoto[5] & 3);
        eq("photo painted: lane 3 (S) blue (2)", 2, wPhoto[6] & 3);
        eq("photo painted: lane 4 (R) grey (3)", 3, wPhoto[7] & 3);
        // greyMode=0 preserves legacy opposite-only dimming (lane 4 stays white)
        LaneEngineV2.Config cfgGrey0 = LaneEngineV2.Config.parse("22;35;25;15;20;30;20;12;0;1");
        LaneEngineV2.Out photoLegacy = LaneEngineV2.evalOnce(f5, 5, new int[] { StockLanes.EV_TURN, StockLanes.RIGHT }, null, -1, 704, 50, 51, cfgGrey0);
        eq("photo greyMode=0: dims only opposite lane 0", 1 << 0, photoLegacy.elimMask);
        // greyMode=2 also dims non-cand straight lane 1 in Stage 2
        LaneEngineV2.Config cfgGrey2 = LaneEngineV2.Config.parse("22;35;25;15;20;30;20;12;2;1");
        LaneEngineV2.Out st2Grey2 = LaneEngineV2.evalOnce(f4, 4, new int[] { StockLanes.EV_TURN, StockLanes.RIGHT }, null, -1, 80, 40, 80, cfgGrey2);
        eq("stage2 greyMode=2: dims both opposite lane 0 and straight lane 1", (1 << 0) | (1 << 1), st2Grey2.elimMask);
        // Config clamping of optional 9th & 10th params
        LaneEngineV2.Config cl10 = LaneEngineV2.Config.parse("22;35;25;15;20;30;20;12;9;-3");
        eq("config clamps greyMode 0..2 and pocketMode 0..1", "2/0", cl10.greyMode + "/" + cl10.pocketMode);

        // 7. 0.8.4 #59 pocketMode: road widens by 1 pocket turn lane (n == lastN + 1) mid-approach without FSM reset
        LaneEngineV2.Session pSess = new LaneEngineV2.Session();
        byte[] f3Right = lanes(S, S, SR);
        byte[] f4RightPocket = lanes(S, S, SR, R);
        LaneEngineV2.Out p1 = pSess.eval(f3Right, 3, new int[] { StockLanes.EV_TURN, StockLanes.RIGHT }, null, -1, 90, 50, 90, 1000L, d);
        eq("pocket before widen: locked on k=2", (1 << 2) + "/" + LaneEngineV2.ST_LOCKED, p1.rec.pick + "/" + p1.state);
        // Right turn pocket R opens at k=3 (n: 3 -> 4) at 70m: accepts pocket immediately without wiping prevAt/diffStable
        LaneEngineV2.Out p2 = pSess.eval(f4RightPocket, 4, new int[] { StockLanes.EV_TURN, StockLanes.RIGHT }, null, -1, 70, 50, 70, 2000L, d);
        eq("pocket right opens: diffStable preserved & picks include k=3", "true/true", pSess.diffStable + "/" + ((p2.rec.pick & (1 << 3)) != 0));
        // Opposite-side left pocket opens at k=0 (n: 4 -> 5) while approaching right turn at 25m (PASSING): shifts lock and holds PASSING!
        byte[] f5OppPocket = lanes(L, S, S, SR, R);
        LaneEngineV2.Out p3 = pSess.eval(f5OppPocket, 5, new int[] { StockLanes.EV_TURN, StockLanes.RIGHT }, null, -1, 25, 50, 25, 3000L, d);
        eq("pocket opposite-side opens in PASSING: shifts lock & stays PASSING", LaneEngineV2.ST_PASSING + "/true", p3.state + "/" + ((p3.rec.pick & (1 << 4)) != 0));
        // Audit 12-22 (Opus D2): when dm < 0 (no stock 0x17e6 distance), ttc-far must NOT grey out same-side turn lane
        LaneEngineV2.Out noDmFar = LaneEngineV2.evalOnce(f5, 5, new int[] { StockLanes.EV_TURN, StockLanes.RIGHT }, null, -1, 704, 50, -1, d);
        eq("audit D2: dm<0 ttc-far dims only opposite lane 0, NOT same-side right lane 4", 1 << 0, noDmFar.elimMask);

        System.out.println("LaneEngineV2Test: " + ok + " ok, " + bad + " bad");
        if (bad > 0) System.exit(1);
    }
}

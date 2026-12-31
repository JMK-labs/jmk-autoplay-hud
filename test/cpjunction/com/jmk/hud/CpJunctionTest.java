package com.jmk.hud;







public final class CpJunctionTest {
    private static int ok, bad;

    private static void eq(String what, int want, int got) {
        if (want == got) {
            ok++;
        } else {
            bad++;
            System.out.println("FAIL  " + what + ": want " + want + ", got " + got);
        }
    }

    private static void is(String what, boolean cond) {
        eq(what, 1, cond ? 1 : 0);
    }

    private static void hit(String what, int wantA, int wantB, CpJunction.Selection s) {
        is(what + " selected", s.selected());
        eq(what + " why", CpJunction.WHY_NONE, s.why);
        eq(what + " imageA", wantA, s.imageA);
        eq(what + " imageB", wantB, s.imageB);
    }

    private static void miss(String what, int wantWhy, CpJunction.Selection s) {
        is(what + " unselected", !s.selected());
        eq(what + " imageA==0", 0, s.imageA);
        eq(what + " imageB==0", 0, s.imageB);
        eq(what + " why", wantWhy, s.why);
    }

    private static CpJunction.PropSource fixedProp(final String value) {
        return new CpJunction.PropSource() {
            public String get(String key) {
                return CpJunction.PROP_OFF.equals(key) ? value : "";
            }
        };
    }

    private static CpJunction.Lane T(boolean rec) {
        return new CpJunction.Lane(CpJunction.LANE_THROUGH, rec);
    }

    private static CpJunction.Lane R(boolean rec) {
        return new CpJunction.Lane(CpJunction.LANE_RIGHT, rec);
    }

    private static CpJunction.Lane L(boolean rec) {
        return new CpJunction.Lane(CpJunction.LANE_LEFT, rec);
    }

    private static CpJunction.Lane O(boolean rec) {
        return new CpJunction.Lane(CpJunction.LANE_OTHER, rec);
    }

    private static void testPropNameLength() throws Exception {
        byte[] utf8 = CpJunction.PROP_OFF.getBytes("UTF-8");
        eq("prop name exact length", 28, utf8.length);
        is("prop name <= 31B KitKat limit", utf8.length <= 31);
    }

    private static void testLaneClassificationAndRecommend() {

        eq("straight 0", CpJunction.LANE_THROUGH, CpJunction.classifyLane(new int[] { 0 }, null));
        eq("straight +-22", CpJunction.LANE_THROUGH, CpJunction.classifyLane(new int[] { -22, 22 }, null));
        eq("straight highlight-only (TMAP)", CpJunction.LANE_THROUGH, CpJunction.classifyLane(null, new int[] { 0 }));


        eq("right 45", CpJunction.LANE_RIGHT, CpJunction.classifyLane(new int[] { 45 }, null));
        eq("right 90", CpJunction.LANE_RIGHT, CpJunction.classifyLane(new int[] { 90 }, null));
        eq("right 23+112", CpJunction.LANE_RIGHT, CpJunction.classifyLane(new int[] { 23, 112 }, null));


        eq("left -45", CpJunction.LANE_LEFT, CpJunction.classifyLane(new int[] { -45 }, null));
        eq("left -90", CpJunction.LANE_LEFT, CpJunction.classifyLane(new int[] { -90 }, null));
        eq("left -23+-112", CpJunction.LANE_LEFT, CpJunction.classifyLane(new int[] { -23, -112 }, null));


        eq("mixed straight+right", CpJunction.LANE_OTHER, CpJunction.classifyLane(new int[] { 0, 90 }, null));
        eq("mixed angle+highlight straight", CpJunction.LANE_OTHER, CpJunction.classifyLane(new int[] { 90 }, new int[] { 0 }));
        eq("mixed left+right", CpJunction.LANE_OTHER, CpJunction.classifyLane(new int[] { -45, 45 }, null));
        eq("sharp right 135", CpJunction.LANE_OTHER, CpJunction.classifyLane(new int[] { 135 }, null));
        eq("sharp left -135", CpJunction.LANE_OTHER, CpJunction.classifyLane(new int[] { -135 }, null));
        eq("uturn 180", CpJunction.LANE_OTHER, CpJunction.classifyLane(new int[] { 180 }, null));
        eq("uturn -180", CpJunction.LANE_OTHER, CpJunction.classifyLane(new int[] { -180 }, null));
        eq("empty null", CpJunction.LANE_OTHER, CpJunction.classifyLane(null, null));
        eq("sentinel 1000 only", CpJunction.LANE_OTHER, CpJunction.classifyLane(null, new int[] { 1000 }));


        is("rec status=2 hl=45", CpJunction.isRecommended(2, new int[] { 45 }));
        is("rec status=2 hl=0", CpJunction.isRecommended(2, new int[] { 0 }));
        is("not rec status=2 hl=1000 sentinel", !CpJunction.isRecommended(2, new int[] { 1000 }));
        is("not rec status=2 hl=null", !CpJunction.isRecommended(2, null));
        is("not rec status=1 hl=45", !CpJunction.isRecommended(1, new int[] { 45 }));
        is("not rec status=0 hl=45", !CpJunction.isRecommended(0, new int[] { 45 }));


        CpJunction.Lane rawT = CpJunction.laneFromRaw(1, null, new int[] { 0 });
        eq("rawT class", CpJunction.LANE_THROUGH, rawT.laneClass);
        is("rawT not rec (status=1)", !rawT.recommended);
        CpJunction.Lane rawR = CpJunction.laneFromRaw(2, new int[] { 45 }, new int[] { 45 });
        eq("rawR class", CpJunction.LANE_RIGHT, rawR.laneClass);
        is("rawR rec", rawR.recommended);
    }

    private static void testAllTenTemplates() {
        CpJunction.resetForTest();


        CpJunction.Lane[] r1n3 = { T(false), T(false), R(true) };
        hit("T1 exit right e=1 n=3 (23, next=3)", 10193, 10194, CpJunction.select(23, 3, r1n3));
        hit("T1 exit right e=1 n=3 (53, next=-1)", 10193, 10194, CpJunction.select(53, -1, r1n3));
        hit("T1 exit right e=1 n=3 (14, next=22)", 10193, 10194, CpJunction.select(14, 22, r1n3));
        hit("T1 exit right e=1 n=3 (8, next=3)", 10193, 10194, CpJunction.select(8, 3, r1n3));
        hit("T1 exit right e=1 n=4 (51, next=3)", 10193, 10194,
                CpJunction.select(51, 3, new CpJunction.Lane[] { T(false), T(false), T(false), R(true) }));


        hit("T2 exit right continuous (next=23)", 10168, 10170, CpJunction.select(23, 23, r1n3));
        hit("T2 exit right continuous (next=8)", 10168, 10170, CpJunction.select(23, 8, r1n3));
        hit("T2 exit right continuous (next=53)", 10168, 10170, CpJunction.select(53, 53, r1n3));


        CpJunction.Lane[] r1n2 = { T(false), R(true) };
        hit("T3 exit right e=1 n=2", 10046, 10047, CpJunction.select(23, 3, r1n2));
        hit("T3 exit right e=1 n=2 (next=23 still 10046/10047)", 10046, 10047, CpJunction.select(23, 23, r1n2));


        CpJunction.Lane[] r2n4Both = { T(false), T(false), R(true), R(true) };
        CpJunction.Lane[] r2n4One = { T(false), T(false), R(false), R(true) };
        hit("T4 exit right e=2 n=4 (both rec)", 10320, 10322, CpJunction.select(23, 3, r2n4Both));
        hit("T4 exit right e=2 n=4 (one rec)", 10320, 10322, CpJunction.select(53, 3, r2n4One));
        hit("T4 exit right e=2 n=5", 10320, 10322,
                CpJunction.select(14, 3, new CpJunction.Lane[] { T(false), T(false), T(false), R(true), R(true) }));


        CpJunction.Lane[] l1n3 = { L(true), T(false), T(false) };
        hit("T5 exit left e=1 n=3 (22)", 10016, 10018, CpJunction.select(22, 3, l1n3));
        hit("T5 exit left e=1 n=3 (52)", 10016, 10018, CpJunction.select(52, 3, l1n3));
        hit("T5 exit left e=1 n=3 (13)", 10016, 10018, CpJunction.select(13, 3, l1n3));
        hit("T5 exit left e=1 n=3 (8)", 10016, 10018, CpJunction.select(8, 3, l1n3));
        hit("T5 exit left e=1 n=4 (51)", 10016, 10018,
                CpJunction.select(51, 3, new CpJunction.Lane[] { L(true), T(false), T(false), T(false) }));


        CpJunction.Lane[] pr1n3 = { T(true), T(true), R(false) };
        hit("T6 past right e=1 n=3 (13)", 10193, 10195, CpJunction.select(13, 3, pr1n3));


        CpJunction.Lane[] pr1n2 = { T(true), R(false) };
        hit("T7 past right e=1 n=2 (13)", 10046, 10048, CpJunction.select(13, 3, pr1n2));


        CpJunction.Lane[] pr2n4 = { T(true), T(false), R(false), R(false) };
        hit("T8 past right e=2 n=4 (13)", 10320, 10323, CpJunction.select(13, 3, pr2n4));


        CpJunction.Lane[] pl1n3 = { L(false), T(true), T(true) };
        hit("T9 past left e=1 n=3 (14)", 10016, 10017, CpJunction.select(14, 3, pl1n3));


        CpJunction.Lane[] pl1n2 = { L(false), T(true) };
        hit("T10 past left e=1 n=2 (14)", 10001, 10002, CpJunction.select(14, 3, pl1n2));


        CpJunction.Lane[] rawPl1n2 = {
            CpJunction.laneFromRaw(0, new int[] { -45 }, new int[] { 1000 }),
            CpJunction.laneFromRaw(2, null, new int[] { 0 })
        };
        hit("T10 from raw TMAP lanes", 10001, 10002, CpJunction.select(14, 3, rawPl1n2));
    }

    private static void testDistanceLinkAndStructuralGuards() {
        CpJunction.resetForTest();
        CpJunction.Lane[] r1n3 = { T(false), T(false), R(true) };


        miss("routeState=0 blocked", CpJunction.WHY_INACTIVE,
                CpJunction.decide(0, 23, 3, 200, 1050, 5, 5, r1n3));
        miss("routeState=2 arrived blocked", CpJunction.WHY_INACTIVE,
                CpJunction.decide(2, 23, 3, 200, 1050, 5, 5, r1n3));


        int[] badTypes = { 0, 1, 2, 3, 4, 6, 7, 9, 12, 47, 48, 49, 50 };
        for (int i = 0; i < badTypes.length; i++) {
            miss("unsupported type " + badTypes[i], CpJunction.WHY_TYPE,
                    CpJunction.decide(1, badTypes[i], 3, 200, 1050, 5, 5, r1n3));
        }


        miss("dist 29m (<30m) blocked", CpJunction.WHY_DISTANCE,
                CpJunction.decide(1, 23, 3, 29, 1050, 5, 5, r1n3));
        hit("dist 30m exact lower bound allowed", 10193, 10194,
                CpJunction.decide(1, 23, 3, 30, 1050, 5, 5, r1n3));
        hit("dist 1050m exact upper bound allowed", 10193, 10194,
                CpJunction.decide(1, 23, 3, 1050, 1050, 5, 5, r1n3));
        miss("dist 1051m (>window) blocked", CpJunction.WHY_DISTANCE,
                CpJunction.decide(1, 23, 3, 1051, 1050, 5, 5, r1n3));
        miss("dist -1 (missing) blocked", CpJunction.WHY_DISTANCE,
                CpJunction.decide(1, 23, 3, -1, 1050, 5, 5, r1n3));
        miss("window 29m (<30m) blocked", CpJunction.WHY_DISTANCE,
                CpJunction.decide(1, 23, 3, 30, 29, 5, 5, r1n3));


        miss("lanes null blocked", CpJunction.WHY_NOLANES,
                CpJunction.decide(1, 23, 3, 200, 1050, 5, 5, null));
        miss("lanes empty blocked", CpJunction.WHY_NOLANES,
                CpJunction.decide(1, 23, 3, 200, 1050, 5, 5, new CpJunction.Lane[0]));


        miss("DV=5 != setIdx=4 blocked", CpJunction.WHY_LINK,
                CpJunction.decide(1, 23, 3, 200, 1050, 5, 4, r1n3));
        miss("DV=5 != setIdx=-1 blocked", CpJunction.WHY_LINK,
                CpJunction.decide(1, 23, 3, 200, 1050, 5, -1, r1n3));
        hit("DV=5 == setIdx=5 allowed", 10193, 10194,
                CpJunction.decide(1, 23, 3, 200, 1050, 5, 5, r1n3));
        hit("DV=0 (unlinked) ignores setIdx", 10193, 10194,
                CpJunction.decide(1, 23, 3, 200, 1050, 0, 99, r1n3));
        hit("DV=-1 (absent) ignores setIdx", 10193, 10194,
                CpJunction.decide(1, 23, 3, 200, 1050, -1, 99, r1n3));


        miss("1 lane blocked", CpJunction.WHY_SHAPE,
                CpJunction.select(23, 3, new CpJunction.Lane[] { R(true) }));
        miss("mixed LANE_OTHER blocked", CpJunction.WHY_SHAPE,
                CpJunction.select(23, 3, new CpJunction.Lane[] { T(false), O(false), R(true) }));
        miss("3 right lanes (e=3) blocked", CpJunction.WHY_SHAPE,
                CpJunction.select(23, 3, new CpJunction.Lane[] { T(false), R(true), R(true), R(true) }));
        miss("non-edge right lane blocked", CpJunction.WHY_SHAPE,
                CpJunction.select(23, 3, new CpJunction.Lane[] { T(false), R(true), T(false) }));
        miss("all right no through blocked", CpJunction.WHY_SHAPE,
                CpJunction.select(23, 3, new CpJunction.Lane[] { R(true), R(true) }));
        miss("left lanes on right exit type 23", CpJunction.WHY_SHAPE,
                CpJunction.select(23, 3, new CpJunction.Lane[] { L(true), T(false), T(false) }));


        miss("no recommended lane", CpJunction.WHY_RECOMMEND,
                CpJunction.select(23, 3, new CpJunction.Lane[] { T(false), T(false), R(false) }));
        miss("through rec on EXIT", CpJunction.WHY_RECOMMEND,
                CpJunction.select(23, 3, new CpJunction.Lane[] { T(true), T(false), R(false) }));
        miss("both through and exit rec on EXIT", CpJunction.WHY_RECOMMEND,
                CpJunction.select(23, 3, new CpJunction.Lane[] { T(true), T(false), R(true) }));
        miss("exit rec on PAST (13)", CpJunction.WHY_RECOMMEND,
                CpJunction.select(13, 3, new CpJunction.Lane[] { T(false), T(false), R(true) }));
        miss("no rec on PAST (13)", CpJunction.WHY_RECOMMEND,
                CpJunction.select(13, 3, new CpJunction.Lane[] { T(false), T(false), R(false) }));


        miss("no template: left e=2 n=4 EXIT", CpJunction.WHY_TEMPLATE,
                CpJunction.select(22, 3, new CpJunction.Lane[] { L(true), L(true), T(false), T(false) }));
        miss("no template: left e=1 n=2 EXIT", CpJunction.WHY_TEMPLATE,
                CpJunction.select(22, 3, new CpJunction.Lane[] { L(true), T(false) }));
        miss("no template: right e=2 n=3 EXIT", CpJunction.WHY_TEMPLATE,
                CpJunction.select(23, 3, new CpJunction.Lane[] { T(false), R(true), R(true) }));
        miss("no template: right e=2 n=3 PAST", CpJunction.WHY_TEMPLATE,
                CpJunction.select(13, 3, new CpJunction.Lane[] { T(true), R(false), R(false) }));


        CpJunction.Lane[] dual = { L(false), T(false), R(true) };
        miss("ambiguous dual split on OffRamp(8)", CpJunction.WHY_BOTH, CpJunction.select(8, 3, dual));
        miss("ambiguous dual split on ChangeHighway(51)", CpJunction.WHY_BOTH, CpJunction.select(51, 3, dual));
    }

    private static void testRuntimeLatchReevalAndEpoch() {
        CpJunction.resetForTest();
        CpJunction.Lane[] r1n3 = { T(false), T(false), R(true) };


        CpJunction.Action a1 = CpJunction.evaluate(10, 1, 23, 3, 300, 1050, 5, 5, r1n3);
        eq("a1 SHOW", CpJunction.ACTION_SHOW, a1.kind);
        eq("a1 imageA", 10193, a1.imageA);
        eq("a1 imageB", 10194, a1.imageB);
        is("markSent ok", CpJunction.markSent(a1.epoch, 10, a1.imageA, a1.imageB, 5, a1.laneSignature, 3));
        is("isShown true", CpJunction.isShown());


        CpJunction.Action a2 = CpJunction.evaluate(10, 1, 23, 3, 200, 1050, 5, 5, r1n3);
        eq("a2 KEEP", CpJunction.ACTION_KEEP, a2.kind);


        CpJunction.Action a3 = CpJunction.evaluate(10, 1, 23, 23, 150, 1050, 5, 5, r1n3);
        eq("a3 re-eval SHOW", CpJunction.ACTION_SHOW, a3.kind);
        eq("a3 imageA 10168", 10168, a3.imageA);
        eq("a3 imageB 10170", 10170, a3.imageB);
        is("markSent a3 ok", CpJunction.markSent(a3.epoch, 10, a3.imageA, a3.imageB, 5, a3.laneSignature, 23));


        CpJunction.Action a4 = CpJunction.evaluate(10, 1, 23, 3, 20, 1050, 5, 5, r1n3);
        eq("a4 <30m latch KEEP", CpJunction.ACTION_KEEP, a4.kind);
        eq("a4 latched imageA 10168", 10168, a4.imageA);
        eq("a4 latched imageB 10170", 10170, a4.imageB);


        CpJunction.Action a5 = CpJunction.evaluate(11, 1, 23, 23, 500, 1050, 6, 6, r1n3);
        eq("a5 same template next maneuver KEEP", CpJunction.ACTION_KEEP, a5.kind);


        CpJunction.Action a6 = CpJunction.evaluate(12, 1, 23, 3, 400, 1050, 7, 7, r1n3);
        eq("a6 SHOW", CpJunction.ACTION_SHOW, a6.kind);
        is("clear() reports wasShown true", CpJunction.clear());
        is("markSent fails after concurrent clear", !CpJunction.markSent(a6.epoch, 12, a6.imageA, a6.imageB, 7, a6.laneSignature, 3));
        is("isShown false after clear", !CpJunction.isShown());
    }

    private static void testStockNaviGuard() {
        CpJunction.resetForTest();
        is("block stock PE14 real pic during projection",
                !CpJunction.stockKeep(CpJunction.MSG_PE14, new int[] { 10193, 10194, 65535, 0, 0 }, true));
        is("allow stock PE14 clear 65535 during projection",
                CpJunction.stockKeep(CpJunction.MSG_PE14, new int[] { 65535, 65535, 65535, 0, 0 }, true));
        is("allow stock PE14 clear (0,65535) during projection",
                CpJunction.stockKeep(CpJunction.MSG_PE14, new int[] { 0, 65535, 65535, 0, 0 }, true));
        is("allow non-PE14 message during projection",
                CpJunction.stockKeep(0x17e6, new int[] { 10193, 10194 }, true));
        is("allow stock PE14 when projection inactive",
                CpJunction.stockKeep(CpJunction.MSG_PE14, new int[] { 10193, 10194 }, false));
    }

    private static void testKillSwitchOff() {
        CpJunction.resetForTest();
        CpJunction.Lane[] r1n3 = { T(false), T(false), R(true) };


        CpJunction.Action open = CpJunction.evaluate(1, 1, 23, 3, 200, 1050, 5, 5, r1n3);
        eq("pre-OFF SHOW", CpJunction.ACTION_SHOW, open.kind);
        is("pre-OFF markSent", CpJunction.markSent(open.epoch, 1, open.imageA, open.imageB, 5, open.laneSignature, 3));


        CpJunction.setPropSource(fixedProp("1"));
        is("isOff true for 1", CpJunction.isOff());
        miss("OFF select returns unselected WHY_OFF", CpJunction.WHY_OFF, CpJunction.select(23, 3, r1n3));
        miss("OFF decide returns unselected WHY_OFF", CpJunction.WHY_OFF,
                CpJunction.decide(1, 23, 3, 200, 1050, 5, 5, r1n3));
        CpJunction.Action clr = CpJunction.evaluate(1, 1, 23, 3, 180, 1050, 5, 5, r1n3);
        eq("OFF evaluate clears previously shown", CpJunction.ACTION_CLEAR, clr.kind);
        eq("OFF evaluate clear why", CpJunction.WHY_OFF, clr.why);
        CpJunction.Action none = CpJunction.evaluate(1, 1, 23, 3, 160, 1050, 5, 5, r1n3);
        eq("OFF evaluate subsequent returns NONE", CpJunction.ACTION_NONE, none.kind);
        eq("OFF evaluate none imageA==0", 0, none.imageA);
        is("OFF stockKeep always true (never blocks stock)",
                CpJunction.stockKeep(CpJunction.MSG_PE14, new int[] { 10193, 10194 }, true));


        CpJunction.setPropSource(fixedProp("true"));
        is("isOff true for true", CpJunction.isOff());


        CpJunction.setPropSource(fixedProp("0"));
        is("isOff false for 0", !CpJunction.isOff());
        hit("re-enabled select works", 10193, 10194, CpJunction.select(23, 3, r1n3));
    }

    private static void testNaverAllThroughFallback() {
        CpJunction.resetForTest();


        hit("Naver DM=14 [no,rec,rec] -> PAST LEFT 10016/10017", 10016, 10017,
                CpJunction.select(14, 3, new CpJunction.Lane[] { T(false), T(true), T(true) }));

        hit("Naver DM=14 [no,rec,rec,rec,rec] -> PAST LEFT 10016/10017", 10016, 10017,
                CpJunction.select(14, 3, new CpJunction.Lane[] { T(false), T(true), T(true), T(true), T(true) }));

        hit("Naver DM=14 [no,no,rec] -> EXIT RIGHT 10193/10194", 10193, 10194,
                CpJunction.select(14, 3, new CpJunction.Lane[] { T(false), T(false), T(true) }));

        hit("Naver DM=14 [no,no,rec,rec] -> EXIT RIGHT 10320/10322", 10320, 10322,
                CpJunction.select(14, 3, new CpJunction.Lane[] { T(false), T(false), T(true), T(true) }));

        hit("Naver DM=13 [rec,rec,no] -> PAST RIGHT 10193/10195", 10193, 10195,
                CpJunction.select(13, 3, new CpJunction.Lane[] { T(true), T(true), T(false) }));

        hit("Naver DM=13 [rec,rec,no,no] -> PAST RIGHT 10320/10323", 10320, 10323,
                CpJunction.select(13, 3, new CpJunction.Lane[] { T(true), T(true), T(false), T(false) }));

        hit("Naver DM=13 [rec,no,no] -> EXIT LEFT 10016/10018", 10016, 10018,
                CpJunction.select(13, 3, new CpJunction.Lane[] { T(true), T(false), T(false) }));

        hit("Naver DM=23 [no,no,rec] -> EXIT RIGHT 10193/10194", 10193, 10194,
                CpJunction.select(23, 3, new CpJunction.Lane[] { T(false), T(false), T(true) }));

        miss("Naver guard: generic OffRamp(8) all-through rejected", CpJunction.WHY_SHAPE,
                CpJunction.select(8, 3, new CpJunction.Lane[] { T(false), T(false), T(true) }));
        miss("Naver guard: generic ChangeHighway(51) all-through rejected", CpJunction.WHY_SHAPE,
                CpJunction.select(51, 3, new CpJunction.Lane[] { T(false), T(false), T(true) }));
        miss("Naver guard: interleaved [rec,no,rec] rejected", CpJunction.WHY_SHAPE,
                CpJunction.select(14, 3, new CpJunction.Lane[] { T(true), T(false), T(true) }));
        miss("Naver guard: all recommended [rec,rec,rec] rejected", CpJunction.WHY_SHAPE,
                CpJunction.select(14, 3, new CpJunction.Lane[] { T(true), T(true), T(true) }));
        miss("Naver guard: none recommended [no,no,no] rejected", CpJunction.WHY_SHAPE,
                CpJunction.select(14, 3, new CpJunction.Lane[] { T(false), T(false), T(false) }));
        miss("Naver guard: wrong edge side (DM=14 with left rec) rejected", CpJunction.WHY_SHAPE,
                CpJunction.select(14, 3, new CpJunction.Lane[] { T(true), T(false), T(false) }));
    }

    public static void main(String[] args) throws Exception {
        testPropNameLength();
        testLaneClassificationAndRecommend();
        testAllTenTemplates();
        testNaverAllThroughFallback();
        testDistanceLinkAndStructuralGuards();
        testRuntimeLatchReevalAndEpoch();
        testStockNaviGuard();
        testKillSwitchOff();

        CpJunction.setPropSource(new CpJunction.PropSource() {
            public String get(String key) {
                return CpJunction.P_TURN_CFG.equals(key) ? "22;67;112;60;2500;50" : "";
            }
        });
        miss("turn_cfg juncMinM=60: 45 m rejected as WHY_DISTANCE", CpJunction.WHY_DISTANCE,
                CpJunction.decide(1, 23, 3, 45, 350, -1, 1, new CpJunction.Lane[] { T(false), T(false), R(true) }));
        hit("turn_cfg juncMinM=60: 65 m selected", 10193, 10194,
                CpJunction.decide(1, 23, 3, 65, 350, -1, 1, new CpJunction.Lane[] { T(false), T(false), R(true) }));
        CpJunction.setPropSource(null);
        System.out.println("cpjunction: " + ok + " ok, " + bad + " bad");
        System.exit(bad == 0 ? 0 : 1);
    }
}

package com.jmk.hud;

import java.util.Arrays;

/**
 * jmk-autoplay-hud h41: pure JVM unit tests for {@link CpTurn}
 * (0-degree vs missing-angle disambiguation, 7-way identity guard for iAP2 partial-update geometry
 * retention, lifecycle resets, and kill-switch OFF fallback).
 */
public final class CpTurnTest {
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

    private static void arr(String what, int[] want, int[] got) {
        if (Arrays.equals(want, got)) {
            ok++;
        } else {
            bad++;
            System.out.println("FAIL  " + what + ": want " + Arrays.toString(want) + ", got " + Arrays.toString(got));
        }
    }

    private static CpTurn.PropSource fixedProp(final String value) {
        return new CpTurn.PropSource() {
            public String get(String key) {
                return CpTurn.PROP_OFF.equals(key) ? value : "";
            }
        };
    }

    private static void testPropNameLength() throws Exception {
        byte[] utf8 = CpTurn.PROP_OFF.getBytes("UTF-8");
        eq("prop name exact length", 28, utf8.length);
        is("prop name <= 31B KitKat limit", utf8.length <= 31);
    }

    private static void testAngleAndRoundaboutTable() {
        eq("norm 0", 0, CpTurn.normalizeAngle(0));
        eq("norm -45", 315, CpTurn.normalizeAngle(-45));
        eq("norm -90", 270, CpTurn.normalizeAngle(-90));
        eq("norm -180", 180, CpTurn.normalizeAngle(-180));
        eq("norm 360", 0, CpTurn.normalizeAngle(360));
        eq("norm 405", 45, CpTurn.normalizeAngle(405));
        eq("norm -360", 0, CpTurn.normalizeAngle(-360));

        eq("signed 0", 0, CpTurn.signedAngle(0));
        eq("signed 180", 180, CpTurn.signedAngle(180));
        eq("signed 181", -179, CpTurn.signedAngle(181));
        eq("signed 315", -45, CpTurn.signedAngle(315));
        eq("signed -45", -45, CpTurn.signedAngle(-45));

        int[][] table = {
            { 0, 96 }, { 22, 96 }, { -22, 96 }, { 338, 96 },
            { 23, 97 }, { 45, 97 }, { 67, 97 },
            { 68, 99 }, { 90, 99 }, { 112, 99 },
            { 113, 100 }, { 135, 100 }, { 157, 100 },
            { 158, 102 }, { 180, 102 }, { 202, 102 },
            { 203, 104 }, { 225, 104 }, { 247, 104 },
            { 248, 105 }, { 270, 105 }, { -90, 105 }, { 292, 105 },
            { 293, 107 }, { 315, 107 }, { -45, 107 }, { 337, 107 },
        };
        for (int i = 0; i < table.length; i++) {
            eq("roundaboutIcon(" + table[i][0] + ")", table[i][1], CpTurn.roundaboutIcon(table[i][0]));
        }
    }

    private static void testZeroDegreeVsMissingAngle() {
        CpTurn.resetForTest();
        // Explicit 0° received (ANGLE_PRESENT) -> icon 96 & near {32, 0} (RHT) / {33, 0} (LHT)
        eq("DM=7 DS=1 explicit 0deg -> 96", 96,
                CpTurn.resolveRoundaboutProjection(7, 0, 1, 0, CpTurn.ANGLE_PRESENT, 0));
        eq("DM=7 DS=0 explicit 0deg -> 96", 96,
                CpTurn.resolveRoundaboutProjection(7, 0, 0, 0, CpTurn.ANGLE_PRESENT, 0));
        eq("DM=6 DS=1 explicit 0deg -> 96", 96,
                CpTurn.resolveRoundaboutProjection(6, 0, 1, 0, CpTurn.ANGLE_PRESENT, 0));
        eq("DM=6 DS=0 explicit 0deg -> 96", 96,
                CpTurn.resolveRoundaboutProjection(6, 0, 0, 0, CpTurn.ANGLE_PRESENT, 0));
        arr("DM=7 RHT explicit 0deg near -> {32,0}", new int[] { 32, 0 },
                CpTurn.resolveRoundaboutNear(7, 0, 1, 0, CpTurn.ANGLE_PRESENT, null));
        arr("DM=7 LHT explicit 0deg near -> {33,0}", new int[] { 33, 0 },
                CpTurn.resolveRoundaboutNear(7, 1, 1, 0, CpTurn.ANGLE_PRESENT, null));
        arr("DM=7 RHT explicit -45deg near -> {32,315}", new int[] { 32, 315 },
                CpTurn.resolveRoundaboutNear(7, 0, 1, -45, CpTurn.ANGLE_PRESENT, null));

        // Missing angle field (ANGLE_MISSING) -> neutral 65 & near null (never fabricate 96 or {32,0})
        eq("DM=7 DS=1 missing angle -> 65", 65,
                CpTurn.resolveRoundaboutProjection(7, 0, 1, 0, CpTurn.ANGLE_MISSING, 0));
        eq("DM=7 DS=0 missing angle -> 65", 65,
                CpTurn.resolveRoundaboutProjection(7, 0, 0, 0, CpTurn.ANGLE_MISSING, 0));
        eq("DM=6 DS=1 missing angle -> 65", 65,
                CpTurn.resolveRoundaboutProjection(6, 0, 1, 0, CpTurn.ANGLE_MISSING, 0));
        eq("DM=6 DS=0 missing angle -> 65", 65,
                CpTurn.resolveRoundaboutProjection(6, 0, 0, 0, CpTurn.ANGLE_MISSING, 0));
        arr("DM=7 DS=1 missing angle near -> null", null,
                CpTurn.resolveRoundaboutNear(7, 0, 1, 0, CpTurn.ANGLE_MISSING, new int[] { 32, 0 }));
        arr("DM=6 DS=0 missing angle near -> null", null,
                CpTurn.resolveRoundaboutNear(6, 0, 0, 0, CpTurn.ANGLE_MISSING, new int[] { 32, 0 }));

        // Roundabout U-turn DM=19 without angle has intrinsic 180° -> 102 and {32/33, 180}
        eq("DM=19 missing angle -> 102", 102,
                CpTurn.resolveRoundaboutProjection(19, 0, 1, 0, CpTurn.ANGLE_MISSING, 0));
        arr("DM=19 RHT missing angle near -> {32,180}", new int[] { 32, 180 },
                CpTurn.resolveRoundaboutNear(19, 0, 1, 0, CpTurn.ANGLE_MISSING, null));
        arr("DM=19 LHT missing angle near -> {33,180}", new int[] { 33, 180 },
                CpTurn.resolveRoundaboutNear(19, 1, 1, 0, CpTurn.ANGLE_MISSING, null));

        // Existing non-zero originalIcon is preserved
        eq("existing non-zero icon preserved", 107,
                CpTurn.resolveRoundaboutProjection(7, 0, 1, 0, CpTurn.ANGLE_MISSING, 107));

        // ANGLE_ERROR / out-of-range angle / invalid drivingSide fail closed
        eq("ANGLE_ERROR returns original", 0,
                CpTurn.resolveRoundaboutProjection(7, 0, 1, 0, CpTurn.ANGLE_ERROR, 0));
        int[] sentinelNear = new int[] { 13, 90 };
        arr("ANGLE_ERROR near returns legacy", sentinelNear,
                CpTurn.resolveRoundaboutNear(7, 0, 1, 0, CpTurn.ANGLE_ERROR, sentinelNear));
        eq("out-of-range angle returns original", 0,
                CpTurn.resolveRoundaboutProjection(7, 0, 1, 400, CpTurn.ANGLE_PRESENT, 0));
        arr("out-of-range angle near returns null", null,
                CpTurn.resolveRoundaboutNear(7, 0, 1, 400, CpTurn.ANGLE_PRESENT, sentinelNear));
        eq("invalid drivingSide returns original", 0,
                CpTurn.resolveRoundaboutProjection(7, 2, 1, 0, CpTurn.ANGLE_PRESENT, 0));
        eq("invalid junctionType returns original", 0,
                CpTurn.resolveRoundaboutProjection(7, 0, 2, 0, CpTurn.ANGLE_PRESENT, 0));
    }

    private static void commitRoundabout(Object owner, Object maneuver, int angle) {
        CpTurn.Facts full = new CpTurn.Facts(maneuver, 1, 5, 7, 0, 1, 1, angle, CpTurn.ANGLE_PRESENT);
        int proj = CpTurn.projection(owner, full, 0, 0, true);
        int[] near = CpTurn.near(owner, full, null, true);
        is("commit onSent true", CpTurn.onSent(owner, near, proj, near));
    }

    private static void testNormalAndPartialUpdateRetention() {
        CpTurn.resetForTest();
        Object owner = new Object();
        Object m1 = new Object();

        // 1) Normal full update with -45° -> icon 107, near {32, 315}
        CpTurn.Facts full = new CpTurn.Facts(m1, 1, 5, 7, 0, 1, 1, -45, CpTurn.ANGLE_PRESENT);
        int p1 = CpTurn.projection(owner, full, 0, 0, true);
        int[] n1 = CpTurn.near(owner, full, null, true);
        eq("full update proj 107", 107, p1);
        arr("full update near {32,315}", new int[] { 32, 315 }, n1);
        eq("full update why", CpTurn.WHY_ROUNDABOUT_EXPLICIT, CpTurn.lastWhy());
        // Before onSent: not committed yet!
        is("before onSent not committed", !CpTurn.hasCommitted());
        CpTurn.Facts partial = new CpTurn.Facts(m1, 1, 5, 7, 0, 1, 1, 0, CpTurn.ANGLE_MISSING);
        is("before onSent mayReuse false", !CpTurn.mayReuse(owner, partial, true));

        // Commit via onSent
        is("onSent commits fresh geometry", CpTurn.onSent(owner, n1, p1, n1));
        is("after onSent committed", CpTurn.hasCommitted());
        is("after commit mayReuse true for partial", CpTurn.mayReuse(owner, partial, true));

        // 2) Partial update (item 11 omitted: presence=0, angle=0) reuses 107 & {32,315}
        int p2 = CpTurn.projection(owner, partial, 0, 0, true);
        int[] n2 = CpTurn.near(owner, partial, null, true);
        eq("partial update reuses proj 107", 107, p2);
        arr("partial update reuses near {32,315}", new int[] { 32, 315 }, n2);
        is("reused near is fresh array token", n2 != n1);
        eq("partial update why REUSED", CpTurn.WHY_REUSED, CpTurn.lastWhy());
        is("onSent confirms reuse with exact token", CpTurn.onSent(owner, n2, p2, n2));
        is("still committed after 1st partial reuse", CpTurn.hasCommitted());

        // 3) Second consecutive partial update keeps reusing
        int p3 = CpTurn.projection(owner, partial, 0, 0, true);
        int[] n3 = CpTurn.near(owner, partial, null, true);
        eq("2nd partial reuses proj 107", 107, p3);
        arr("2nd partial reuses near {32,315}", new int[] { 32, 315 }, n3);
        is("onSent confirms 2nd partial", CpTurn.onSent(owner, n3, p3, n3));

        // 4) Explicit 0° arrives on SAME maneuver (presence=1, angle=0): NOT partial omission -> fresh 96 / {32,0}!
        CpTurn.Facts explicitZero = new CpTurn.Facts(m1, 1, 5, 7, 0, 1, 1, 0, CpTurn.ANGLE_PRESENT);
        is("explicit 0deg does not reuse", !CpTurn.mayReuse(owner, explicitZero, true));
        int p4 = CpTurn.projection(owner, explicitZero, 0, 0, true);
        int[] n4 = CpTurn.near(owner, explicitZero, null, true);
        eq("explicit 0deg fresh proj 96", 96, p4);
        arr("explicit 0deg fresh near {32,0}", new int[] { 32, 0 }, n4);
        is("onSent commits explicit 0deg", CpTurn.onSent(owner, n4, p4, n4));

        // 5) Partial update after explicit 0° preserves 96 / {32,0} (does NOT degrade to 65 / null)
        int p5 = CpTurn.projection(owner, partial, 0, 0, true);
        int[] n5 = CpTurn.near(owner, partial, null, true);
        eq("partial after explicit 0deg keeps 96", 96, p5);
        arr("partial after explicit 0deg keeps {32,0}", new int[] { 32, 0 }, n5);
        is("onSent confirms 0deg reuse", CpTurn.onSent(owner, n5, p5, n5));

        // 6) Non-roundabout partial update (DM=1 LeftTurn -30° -> 71 / {13,330})
        CpTurn.resetForTest();
        Object m2 = new Object();
        CpTurn.Facts leftFull = new CpTurn.Facts(m2, 1, 8, 1, 0, 0, 1, -30, CpTurn.ANGLE_PRESENT);
        int lp1 = CpTurn.projection(owner, leftFull, 0, 71, true);
        int[] ln1 = CpTurn.near(owner, leftFull, new int[] { 13, 330 }, true);
        eq("left full proj 71", 71, lp1);
        arr("left full near {13,330}", new int[] { 13, 330 }, ln1);
        is("left full committed", CpTurn.onSent(owner, ln1, lp1, ln1));

        CpTurn.Facts leftPartial = new CpTurn.Facts(m2, 1, 8, 1, 0, 0, 1, 0, CpTurn.ANGLE_MISSING);
        // When stock table gave originalIcon=70 != 0, projection preserves 70 while near still reuses {13,330}
        int lp2 = CpTurn.projection(owner, leftPartial, 70, 70, true);
        int[] ln2 = CpTurn.near(owner, leftPartial, new int[] { 13, 270 }, true);
        eq("left partial with non-zero orig keeps 70", 70, lp2);
        arr("left partial still reuses near {13,330}", new int[] { 13, 330 }, ln2);
        is("onSent confirms left partial", CpTurn.onSent(owner, ln2, lp2, ln2));
    }

    private static void testSevenWayIdentityGuardMismatches() {
        Object owner = new Object();
        Object m1 = new Object();

        // Each of the 7 identity fields tested independently:
        // (1) maneuver ref, (2) component, (3) index, (4) type, (5) drivingSide, (6) junctionType, (7) routeState
        CpTurn.Facts[] mismatches = {
            new CpTurn.Facts(new Object(), 1, 5, 7, 0, 1, 1, 0, CpTurn.ANGLE_MISSING), // (1) maneuver object ref
            new CpTurn.Facts(m1,           2, 5, 7, 0, 1, 1, 0, CpTurn.ANGLE_MISSING), // (2) component
            new CpTurn.Facts(m1,           1, 6, 7, 0, 1, 1, 0, CpTurn.ANGLE_MISSING), // (3) index
            new CpTurn.Facts(m1,           1, 5, 6, 0, 1, 1, 0, CpTurn.ANGLE_MISSING), // (4) type (DM)
            new CpTurn.Facts(m1,           1, 5, 7, 1, 1, 1, 0, CpTurn.ANGLE_MISSING), // (5) drivingSide (DR)
            new CpTurn.Facts(m1,           1, 5, 7, 0, 0, 1, 0, CpTurn.ANGLE_MISSING), // (6) junctionType (DS)
            new CpTurn.Facts(m1,           1, 5, 7, 0, 1, 2, 0, CpTurn.ANGLE_MISSING), // (7) routeState (aR=2)
        };
        String[] labels = {
            "guard1:maneuverRef", "guard2:component", "guard3:index",
            "guard4:type", "guard5:drivingSide", "guard6:junctionType", "guard7:routeState"
        };

        for (int i = 0; i < mismatches.length; i++) {
            CpTurn.resetForTest();
            commitRoundabout(owner, m1, -45);
            is(labels[i] + " mayReuse false", !CpTurn.mayReuse(owner, mismatches[i], true));
            int p = CpTurn.projection(owner, mismatches[i], 0, 0, true);
            int[] n = CpTurn.near(owner, mismatches[i], null, true);
            is(labels[i] + " cleared committed", !CpTurn.hasCommitted());
            // Since angle is missing on roundabout DM=6/7, fresh projection falls back to neutral 65 and near null
            eq(labels[i] + " fresh neutral 65", 65, p);
            arr(labels[i] + " fresh near null", null, n);
        }

        // RouteState inactive (0) also resets immediately
        CpTurn.resetForTest();
        commitRoundabout(owner, m1, -45);
        CpTurn.Facts inactive = new CpTurn.Facts(m1, 1, 5, 7, 0, 1, 0, 0, CpTurn.ANGLE_MISSING);
        is("routeState=0 mayReuse false", !CpTurn.mayReuse(owner, inactive, true));
        eq("routeState=0 returns legacy", 8, CpTurn.projection(owner, inactive, 0, 8, true));
        is("routeState=0 clears committed", !CpTurn.hasCommitted());
    }

    private static void testExtraSafetyGuardsAndLifecycle() {
        Object owner1 = new Object();
        Object owner2 = new Object();
        Object m1 = new Object();
        CpTurn.Facts partial = new CpTurn.Facts(m1, 1, 5, 7, 0, 1, 1, 0, CpTurn.ANGLE_MISSING);

        // Different owner instance rejected
        CpTurn.resetForTest();
        commitRoundabout(owner1, m1, -45);
        is("other owner mayReuse false", !CpTurn.mayReuse(owner2, partial, true));
        eq("other owner resets to 65", 65, CpTurn.projection(owner2, partial, 0, 0, true));
        is("other owner cleared committed", !CpTurn.hasCommitted());

        // External ownership lost (ownershipValid == false, e.g. AA took cluster)
        CpTurn.resetForTest();
        commitRoundabout(owner1, m1, -45);
        is("ownershipValid=false mayReuse false", !CpTurn.mayReuse(owner1, partial, false));
        eq("ownershipValid=false resets to 65", 65, CpTurn.projection(owner1, partial, 0, 0, false));
        is("ownershipValid=false cleared committed", !CpTurn.hasCommitted());

        // ANGLE_ERROR (-1) rejected (must NOT look like clean omission)
        CpTurn.resetForTest();
        commitRoundabout(owner1, m1, -45);
        CpTurn.Facts errFacts = new CpTurn.Facts(m1, 1, 5, 7, 0, 1, 1, 0, CpTurn.ANGLE_ERROR);
        is("ANGLE_ERROR mayReuse false", !CpTurn.mayReuse(owner1, errFacts, true));

        // Contradictory metadata: ANGLE_MISSING with exitAngle != 0 rejected
        CpTurn.Facts badMeta = new CpTurn.Facts(m1, 1, 5, 7, 0, 1, 1, -45, CpTurn.ANGLE_MISSING);
        is("missing presence with nonzero angle mayReuse false", !CpTurn.mayReuse(owner1, badMeta, true));

        // Mismatched sentToken on reuse invalidates committed
        CpTurn.resetForTest();
        commitRoundabout(owner1, m1, -45);
        int p = CpTurn.projection(owner1, partial, 0, 0, true);
        int[] tok = CpTurn.near(owner1, partial, null, true);
        eq("reuse proj before bad token", 107, p);
        int[] fakeToken = new int[] { 32, 315 }; // same values, different object identity!
        is("onSent rejects mismatched token ref", !CpTurn.onSent(owner1, fakeToken, p, tok));
        is("bad token invalidated committed", !CpTurn.hasCommitted());

        // First frame with missing angle (65) is NOT marked reusable even after onSent
        CpTurn.resetForTest();
        int mp = CpTurn.projection(owner1, partial, 0, 0, true);
        int[] mn = CpTurn.near(owner1, partial, null, true);
        eq("missing first frame 65", 65, mp);
        arr("missing first frame near null", null, mn);
        is("missing first frame not committed reusable", !CpTurn.onSent(owner1, mn, mp, mn));
        is("hasCommitted false after missing-angle frame", !CpTurn.hasCommitted());

        // Lifecycle resets: onRouteReset, onSessionEnd, onOwnershipLost, setGuidanceDisabled
        CpTurn.resetForTest();
        commitRoundabout(owner1, m1, -45);
        CpTurn.onRouteReset(owner1);
        is("onRouteReset clears committed", !CpTurn.hasCommitted());

        commitRoundabout(owner1, m1, -45);
        CpTurn.onOwnershipLost();
        is("onOwnershipLost clears committed", !CpTurn.hasCommitted());

        commitRoundabout(owner1, m1, -45);
        CpTurn.setGuidanceDisabled(true);
        is("guidanceDisabled true", CpTurn.isGuidanceDisabled());
        is("guidanceDisabled clears committed", !CpTurn.hasCommitted());
        eq("guidanceDisabled returns legacy", 77, CpTurn.projection(owner1, partial, 0, 77, true));
        CpTurn.onSessionEnd();
        is("onSessionEnd clears guidanceDisabled", !CpTurn.isGuidanceDisabled());
    }

    private static void testKillSwitchOff() {
        CpTurn.resetForTest();
        Object owner = new Object();
        Object m1 = new Object();
        // Commit while ON
        commitRoundabout(owner, m1, -45);
        is("committed while switch ON", CpTurn.hasCommitted());

        // Flip kill switch to "1"
        CpTurn.setPropSource(fixedProp("1"));
        is("isOff true for 1", CpTurn.isOff());
        eq("OFF resolveRoundaboutProjection(0deg) returns original 0", 0,
                CpTurn.resolveRoundaboutProjection(7, 0, 1, 0, CpTurn.ANGLE_PRESENT, 0));
        eq("OFF resolveRoundaboutProjection(missing) returns original 0", 0,
                CpTurn.resolveRoundaboutProjection(7, 0, 1, 0, CpTurn.ANGLE_MISSING, 0));
        int[] legacyNear = new int[] { 32, 0 };
        arr("OFF resolveRoundaboutNear returns legacy", legacyNear,
                CpTurn.resolveRoundaboutNear(7, 0, 1, 0, CpTurn.ANGLE_MISSING, legacyNear));

        CpTurn.Facts partial = new CpTurn.Facts(m1, 1, 5, 7, 0, 1, 1, 0, CpTurn.ANGLE_MISSING);
        is("OFF mayReuse false", !CpTurn.mayReuse(owner, partial, true));
        eq("OFF projection returns legacyIcon", 88, CpTurn.projection(owner, partial, 0, 88, true));
        eq("OFF lastWhy WHY_OFF", CpTurn.WHY_OFF, CpTurn.lastWhy());
        arr("OFF near returns legacyNear", legacyNear, CpTurn.near(owner, partial, legacyNear, true));
        is("OFF onSent returns false", !CpTurn.onSent(owner, legacyNear, 88, legacyNear));

        // Flip kill switch to "true" (case-insensitive)
        CpTurn.setPropSource(fixedProp("TRUE"));
        is("isOff true for TRUE", CpTurn.isOff());

        // Flip back to "0" -> works again
        CpTurn.setPropSource(fixedProp("0"));
        is("isOff false for 0", !CpTurn.isOff());
        eq("re-enabled explicit 0deg -> 96", 96,
                CpTurn.resolveRoundaboutProjection(7, 0, 1, 0, CpTurn.ANGLE_PRESENT, 0));
        eq("re-enabled missing angle -> 65", 65,
                CpTurn.resolveRoundaboutProjection(7, 0, 1, 0, CpTurn.ANGLE_MISSING, 0));
    }

    /** 0.7.1: types 0 / 3 / 47..50 at a roundabout junction get the roundabout near layout; hud_cpring=0 (cpring.off=1) gives 0.7.0's answer */
    private static void testRingNear071() throws Exception {
        final String[] ring = { "" };
        CpTurn.setPropSource(new CpTurn.PropSource() {
            public String get(String key) {
                return CpTurn.PROP_RING_OFF.equals(key) ? ring[0] : "";
            }
        });
        eq("ring prop name length", 28, CpTurn.PROP_RING_OFF.getBytes("UTF-8").length);
        for (int t : new int[] { 0, 3, 47, 48, 49, 50 }) {
            is("isRoundaboutNear type " + t + " junction 1", CpTurn.isRoundaboutNear(t, 1));
            is("not isRoundaboutNear type " + t + " junction 0", !CpTurn.isRoundaboutNear(t, 0));
            is("far rule unchanged: not isRoundabout type " + t + " junction 1", !CpTurn.isRoundabout(t, 1));
        }
        for (int t : new int[] { 8, 9, 13, 14, 20, 21, 22, 23, 51, 52, 53 }) is("never seen at junction 1, not added: type " + t, !CpTurn.isRoundaboutNear(t, 1));
        arr("type 0 junction 1 exit 0 -> {32, 0}", new int[] { 32, 0 }, CpTurn.resolveRoundaboutNear(0, 0, 1, 0, CpTurn.ANGLE_PRESENT, null));
        arr("type 49 junction 1 exit -45 -> {32, 315}", new int[] { 32, 315 }, CpTurn.resolveRoundaboutNear(49, 0, 1, -45, CpTurn.ANGLE_PRESENT, null));
        arr("type 48 junction 1 exit 135 LHT -> {33, 135}", new int[] { 33, 135 }, CpTurn.resolveRoundaboutNear(48, 1, 1, 135, CpTurn.ANGLE_PRESENT, null));
        arr("type 3 junction 1 no angle -> null (no made-up arrow)", null, CpTurn.resolveRoundaboutNear(3, 0, 1, 0, CpTurn.ANGLE_MISSING, new int[] { 13, 0 }));
        arr("type 3 junction 0 no angle -> legacy kept", new int[] { 13, 0 }, CpTurn.resolveRoundaboutNear(3, 0, 0, 0, CpTurn.ANGLE_MISSING, new int[] { 13, 0 }));
        eq("projection unchanged for type 0 junction 1 (far is Turns')", 0, CpTurn.resolveRoundaboutProjection(0, 0, 1, 0, CpTurn.ANGLE_PRESENT, 0));
        ring[0] = "1";
        is("cpring.off: type 49 junction 1 not a near roundabout", !CpTurn.isRoundaboutNear(49, 1));
        arr("cpring.off: type 49 junction 1 -> legacy (none)", null, CpTurn.resolveRoundaboutNear(49, 0, 1, -45, CpTurn.ANGLE_PRESENT, null));
        is("cpring.off: type 30 junction 1 still a roundabout", CpTurn.isRoundaboutNear(30, 1));
        arr("cpring.off: type 3 junction 1 no angle -> legacy kept", new int[] { 13, 0 }, CpTurn.resolveRoundaboutNear(3, 0, 1, 0, CpTurn.ANGLE_MISSING, new int[] { 13, 0 }));
        // the switch turned on mid-maneuver: the committed {32, 315} of a type 49 junction 1 is not reused by the next partial update
        ring[0] = "";
        CpTurn.PropSource ringSrc = new CpTurn.PropSource() {
            public String get(String key) {
                return CpTurn.PROP_RING_OFF.equals(key) ? ring[0] : "";
            }
        };
        CpTurn.resetForTest();
        CpTurn.setPropSource(ringSrc);   // resetForTest puts the real properties back
        Object owner = new Object(), m = new Object();
        CpTurn.Facts full = new CpTurn.Facts(m, 1, 5, 49, 0, 1, 1, -45, CpTurn.ANGLE_PRESENT);
        CpTurn.Facts partial = new CpTurn.Facts(m, 1, 5, 49, 0, 1, 1, 0, CpTurn.ANGLE_MISSING);
        int p1 = CpTurn.projection(owner, full, 0, 104, true);
        int[] n1 = CpTurn.near(owner, full, null, true);
        arr("ring: type 49 junction 1 full -> {32, 315}", new int[] { 32, 315 }, n1);
        is("ring: commit", CpTurn.onSent(owner, n1, p1, n1));
        is("ring on: the partial update reuses", CpTurn.mayReuse(owner, partial, true));
        ring[0] = "1";
        is("cpring.off mid-maneuver: no reuse of the ring near", !CpTurn.mayReuse(owner, partial, true));
        ring[0] = "";
        CpTurn.resetForTest();
        CpTurn.setPropSource(null);
    }

    public static void main(String[] args) throws Exception {
        testPropNameLength();
        testRingNear071();
        testAngleAndRoundaboutTable();
        testZeroDegreeVsMissingAngle();
        testNormalAndPartialUpdateRetention();
        testSevenWayIdentityGuardMismatches();
        testExtraSafetyGuardsAndLifecycle();
        testKillSwitchOff();
        System.out.println("cpturn: " + ok + " ok, " + bad + " bad");
        System.exit(bad == 0 ? 0 : 1);
    }
}

package com.jmk.hud;

import java.util.List;

/**
 * jmk-autoplay-hud 0.3.20: the glue TurnsOut puts on Turns (CarPlay): the near layout of a facility picture, the Turn line, the cp-pick line, and HudList (the HUD list frame resent
 * for a new distance). Word, Near and Leafia's facts are stubs the test sets (test/turnsout/stub); Turns, TurnsOut, EvtLine and HudList are the real classes.
 */
public final class TurnsOutTest {
    static int ok, bad;
    static final Object ROUTE = new Object();

    static void eq(String w, Object want, Object got) {
        if (String.valueOf(want).equals(String.valueOf(got))) ok++;
        else { bad++; System.out.println("FAIL " + w + ": want " + want + " got " + got); }
    }

    static String arr(int[] a) { return a == null ? "null" : a.length + ":" + a[0] + "/" + a[1]; }

    static String arr5(int[] a) { return a == null ? "null" : a[0] + "/" + a[1] + "/" + a[3]; }

    /** one CarPlay update: far icon through cpFar, near through cpNear, then cpSent; returns {far, near} */
    static int[] update(int[] facts, int fac, int table, int icon, int[] leafia, int meters) {
        com.leafia.kr.LeafiaCpStandard.FACTS = facts;
        Word.fac = fac;
        int far = TurnsOut.cpFar(null, null, ROUTE, table, icon);
        int[] near = TurnsOut.cpNear(leafia, facts);
        HudList.dist(meters);
        TurnsOut.cpSent(far, near == null ? far : near[0], near == null ? 0f : (float) near[1]);
        return new int[] { far, near == null ? -1 : near[0], near == null ? 0 : near[1] };
    }

    static String last(String prefix) {
        List<String> l = android.util.Log.LINES;
        for (int i = l.size() - 1; i >= 0; i--) if (l.get(i).startsWith(prefix)) return l.get(i);
        return null;
    }

    /** the facts of a type-30 roundabout exit at junction 1: {type, side, junction, exit, hasExit, maneuver, distance} */
    static int[] ring(int side, int exit, boolean hasExit) {
        return new int[] { 30, side, 1, exit, hasExit ? 1 : 0, 1, 200 };
    }

    static int count(String prefix) {
        int n = 0;
        for (String s : android.util.Log.LINES) if (s.startsWith(prefix)) n++;
        return n;
    }

    static String frame(int[] a) { return a[0] + "/" + a[1] + "/" + a[2] + "/0x" + Integer.toHexString(a[3]); }

    /** ClusterService$NaviCluster.updateTBTInfo: byte 3 of the turn frame, from the float NavigationCluster passes on */
    static int dirByte(float dir) { return Math.round(dir % 360f / 7.5f); }

    /** the step (0..15) of a road bit of sideBit's layout */
    static int roadStep(int bit) {
        int k = Integer.numberOfTrailingZeros(bit);
        return k < 8 ? k : k + 1;
    }

    static int[] ringFrame(int display, int exit, boolean hasExit) {
        int[] n = TurnsOut.cpNear(new int[] { display, ((exit % 360) + 360) % 360 }, new int[] { 47, 0, 1, exit, hasExit ? 1 : 0, 1, 200 });
        return TurnsOut.cpNearOut(new int[] { n[0], n[1], 50, 0 });
    }

    /** 1.0.0 hud_ringdir (on as shipped, GitHub #71): the near roundabout's arrow at the step of its road; off = the frame as before */
    static void ringDir() {
        for (String mode : new String[] { "1", "" }) for (int display = 32; display <= 33; display++) for (int a = -360; a <= 360; a++) {
            android.os.SystemProperties.VALUES.put(TurnsOut.P_RING8, mode);
            android.os.SystemProperties.VALUES.put(TurnsOut.P_RINGDIR_OFF, "1");
            TurnsOut.propsForget();
            int[] was = ringFrame(display, a, true);
            android.os.SystemProperties.VALUES.remove(TurnsOut.P_RINGDIR_OFF);
            TurnsOut.propsForget();
            int[] now = ringFrame(display, a, true);
            int e = ((a % 360) + 360) % 360, road = Turns.sideBit(a);
            String w = "ring dir mode " + mode + " " + display + " @" + a;
            boolean said = a % 15 == 0;
            if (was[1] != e) eq(w + ": off = the phone's angle", e, was[1]);
            if (was[0] != now[0] || was[2] != now[2] || was[3] != now[3]) eq(w + ": only the direction differs", frame(was), frame(now));
            if (road == 0) {
                if (said || !frame(was).equals(frame(now))) eq(w + ": straight back as before", frame(was), frame(now));
                continue;
            }
            int step = roadStep(road);
            if (said || dirByte(now[1]) != step * 3) eq(w + ": the arrow's byte is the road's step, as the stock's float gives it", step * 3 + "/" + dirByte(step * 22.5f), dirByte(now[1]) + "/" + step * 3);
            if (mode.length() == 1 && (said || now[3] != road)) eq(w + ": the road bit", road, now[3]);
            if (dirByte(was[1]) == step * 3 && was[1] != now[1]) eq(w + ": on a step already: not touched", was[1], now[1]);
        }
        int[][] some = { { 0, 0 }, { 15, 22 }, { 30, 22 }, { 45, 45 }, { 60, 67 }, { 75, 67 }, { 90, 90 }, { 105, 112 }, { 120, 112 }, { 135, 135 }, { 150, 157 }, { 165, 157 }, { 180, 180 }, { 195, 202 }, { 210, 202 },
            { 225, 225 }, { 240, 247 }, { 255, 247 }, { 270, 270 }, { 285, 292 }, { 300, 292 }, { 315, 315 }, { 330, 337 }, { 345, 337 }, { -30, 337 }, { -90, 270 }, { -180, 180 }, { -15, 337 } };
        for (int[] s : some) eq("ring dir: " + s[0] + " -> " + s[1], s[1], ringFrame(32, s[0], true)[1]);
        // the line: the direction that went out, "+step" only when it was moved
        android.os.SystemProperties.VALUES.put(TurnsOut.P_RING8, "1");
        TurnsOut.propsForget();
        int[] f = ringFrame(32, 30, true);
        TurnsOut.cpSent(97, f[0], f[1]);
        eq("ring dir: the line of a moved arrow", true, last("Turn: cp").endsWith("/ near 32 @22 (leafia+step)"));
        f = ringFrame(32, 90, true);
        TurnsOut.cpSent(99, f[0], f[1]);
        eq("ring dir: the line of an arrow on its step", true, last("Turn: cp").endsWith("/ near 32 @90 (leafia)"));
        // no angle: the frame as before; an update without the angle keeps the committed near (CpTurn), whose direction is the phone's: the same step, no jump back
        int[] none = { 32, 0, 50, 0 };
        TurnsOut.cpNear(new int[] { 32, 0 }, ring(0, 0, false));
        eq("ring dir, no angle: the same array", true, TurnsOut.cpNearOut(none) == none && none[1] == 0);
        int[] back = { 32, 180, 50, 0 };
        eq("ring dir, no angle, a turn back (180): the same array", true, TurnsOut.cpNearOut(back) == back);
        eq("ring dir, a kept near without a new angle: the same step", 22, TurnsOut.cpNearOut(new int[] { 32, 30, 50, 0 })[1]);
        int[] in = { 32, 30, 50, 0 };
        TurnsOut.cpNearOut(in);
        eq("ring dir: the input untouched", 30, in[1]);
        for (int d : new int[] { 13, 25, 43, 65, 97 }) {
            int[] o = { d, 30, 50, 0 };
            eq("ring dir: display " + d + " is no near roundabout: the same array", true, TurnsOut.cpNearOut(o) == o);
        }
        android.os.SystemProperties.VALUES.put(TurnsOut.P_RING8, "2");
        TurnsOut.propsForget();
        eq("ring dir: ring8 b's icon keeps the phone's direction", 30, ringFrame(32, 30, true)[1]);
        android.os.SystemProperties.VALUES.put(TurnsOut.P_RING8, "3");
        TurnsOut.propsForget();
        eq("ring dir: ring8 c", "32/22/50/0xffff", frame(ringFrame(32, 30, true)));
        eq("ring dir: Android Auto's near roundabout as before", 30, Turns.aaRound(13, 30, 100, 300)[1]);
        eq("ring dir: prop name <= 31", true, TurnsOut.P_RINGDIR_OFF.length() <= 31);
        android.os.SystemProperties.VALUES.remove(TurnsOut.P_RING8);
        TurnsOut.propsForget();
    }

    /** the facts of a junction-0 turn: {type, side, junction, exit, hasExit, maneuver, distance} */
    static int[] turn(int exit, boolean hasExit) {
        return new int[] { 2, 0, 0, exit, hasExit ? 1 : 0, 1, 200 };
    }

    /** 0.7.1 hud_side (opt-in): the near frame's side-street bits from the junction element angles; off (absent / other values) = the same array, untouched, no line */
    static void side() {
        android.os.SystemProperties.VALUES.remove(TurnsOut.P_RING8);
        TurnsOut.propsForget();
        TurnsOut.cpNear(new int[] { 13, 90 }, turn(0, true));
        TurnsOut.cpAngles(new int[] { -90, 0, 90 });
        int lines0 = count("Turn: side");
        for (String v : new String[] { null, "0", "2", "x", "" }) {
            if (v == null) android.os.SystemProperties.VALUES.remove(TurnsOut.P_SIDE); else android.os.SystemProperties.VALUES.put(TurnsOut.P_SIDE, v);
            TurnsOut.propsForget();
            int[] in = { 13, 90, 50, 0 };
            eq("side off (" + v + "): the same array, side-street 0", true, TurnsOut.cpNearOut(in) == in && in[3] == 0);
            eq("side off (" + v + "): sideOn false", false, TurnsOut.sideOn());
        }
        eq("side off: no side line", lines0, count("Turn: side"));
        // Turns.sideBit is ring8 (a)'s mapping (shared, not a copy)
        int[][] bits = { { 0, 0x1 }, { 11, 0x1 }, { 12, 0x2 }, { 90, 0x10 }, { 157, 0x80 }, { 180, 0 }, { -180, 0 }, { 202, 0x100 }, { 270, 0x800 }, { -90, 0x800 }, { -23, 0x4000 }, { 359, 0x1 }, { 45, 0x4 } };
        for (int[] b : bits) eq("sideBit " + b[0], b[1], Turns.sideBit(b[0]));
        // the stock navigation's own turn frames (12-23, the most frequent of 299 of 34 cars: side-street field, direction x 10): the way the car goes is in the field, its own bit by this table
        int[][] stock = { { 0x3, 225 }, { 0x811, 2700 }, { 0x811, 900 }, { 0x810, 900 }, { 0x11, 900 }, { 0x4001, 3375 }, { 0x801, 2700 }, { 0x3, 0 }, { 0x810, 2700 }, { 0x4003, 225 } };
        for (int[] b : stock) eq("the stock's frame 0x" + Integer.toHexString(b[0]) + " at " + b[1] / 10.0, true, (b[0] & Turns.sideBit((b[1] + 5) / 10)) != 0);
        eq("a crossroads, straight on, a road left and right: the stock's 0x811", 0x811, Turns.sideBit(0) | Turns.sideBit(90) | Turns.sideBit(270));
        android.os.SystemProperties.VALUES.put(TurnsOut.P_SIDE, "1");
        TurnsOut.propsForget();
        eq("side on: sideOn", true, TurnsOut.sideOn());
        // a crossroads, the exit straight ahead: left and right roads -> bits 12 and 4, the exit (0) left out
        int[] in = { 13, 90, 50, 0 };
        int[] o = TurnsOut.cpNearOut(in);
        eq("side on: left + right roads, exit 0 left out", "13/90/50/0x810", frame(o));
        eq("side on: the input untouched", 0, in[3]);
        eq("side on: the line", "Turn: side bits=0x810 from angles -90,0,90 exit 0 n=1 near 13 @90", last("Turn: side"));
        // the exit is the right road: straight + left drawn
        TurnsOut.cpNear(new int[] { 13, 90 }, turn(90, true));
        TurnsOut.cpAngles(new int[] { -90, 0, 90, 180 });
        eq("side on: exit 90 left out, the road behind (180) counts", "0x801", "0x" + Integer.toHexString(TurnsOut.cpNearOut(new int[] { 13, 90, 50, 0 })[3]));
        // no exit angle given: every element counts
        TurnsOut.cpNear(new int[] { 13, 0 }, turn(0, false));
        TurnsOut.cpAngles(new int[] { 0, 90 });
        eq("side on, no exit angle: every road", "0x11", "0x" + Integer.toHexString(TurnsOut.cpNearOut(new int[] { 13, 0, 50, 0 })[3]));
        eq("side on, no exit angle: the line says exit none", true, last("Turn: side").contains(" exit none "));
        // no angles came: no bit made up, the same array
        TurnsOut.cpNear(new int[] { 13, 90 }, turn(0, true));
        for (int[] a : new int[][] { null, {} }) {
            TurnsOut.cpAngles(a);
            int[] na = { 13, 90, 50, 0 };
            eq("side on, angles " + (a == null ? "null" : "empty") + ": the same array", true, TurnsOut.cpNearOut(na) == na && na[3] == 0);
            eq("side on, no angles: the line", true, last("Turn: side").startsWith("Turn: side bits=none from angles none exit 0 "));
        }
        // only the exit road / values that are no angle: nothing
        TurnsOut.cpAngles(new int[] { 0, 1000, -1000 });
        int[] only = { 13, 90, 50, 0 };
        eq("side on, only the exit and non-angles: the same array", true, TurnsOut.cpNearOut(only) == only);
        // a side-street value already in the frame is kept
        TurnsOut.cpAngles(new int[] { -90, 0, 90 });
        int[] had = { 13, 90, 50, 0x4 };
        eq("side on, the frame already has a side-street value: kept (same array)", true, TurnsOut.cpNearOut(had) == had && had[3] == 0x4);
        eq("side on, kept: the line says so", true, last("Turn: side").endsWith("(kept side 0x4)"));
        eq("side on: null stays null", "null", arr(TurnsOut.cpNearOut(null)));
        // ring8 first: a 32 frame ring8 (a) changed is ring8's, no side line
        android.os.SystemProperties.VALUES.put(TurnsOut.P_RING8, "1");
        TurnsOut.propsForget();
        TurnsOut.cpNear(new int[] { 32, 0 }, ring(0, 90, true));
        TurnsOut.cpAngles(new int[] { -90, 0, 90 });
        int sides = count("Turn: side");
        eq("side + ring8 a: ring8's frame (the exit bit only)", "32/90/50/0x10", frame(TurnsOut.cpNearOut(new int[] { 32, 90, 50, 0 })));
        eq("side + ring8 a: no side line for ring8's frame", sides, count("Turn: side"));
        // ring8 (a) without an exit angle leaves the frame: hud_side gives it the roads
        TurnsOut.cpNear(new int[] { 32, 0 }, ring(0, 0, false));
        eq("side + ring8 a, no exit angle: the side bits", "32/0/50/0x811", frame(TurnsOut.cpNearOut(new int[] { 32, 0, 50, 0 })));
        android.os.SystemProperties.VALUES.remove(TurnsOut.P_RING8);
        android.os.SystemProperties.VALUES.remove(TurnsOut.P_SIDE);
        TurnsOut.propsForget();
        int[] back = { 13, 90, 50, 0 };
        eq("side back off: the same array", true, TurnsOut.cpNearOut(back) == back && back[3] == 0);
        eq("side prop name <= 31", true, TurnsOut.P_SIDE.length() <= 31);
        TurnsOut.cpAngles(null);
    }

    /** 0.7.1 late (hud_kpdist): a kp-fallback picture without a near layout gives HudList / the frame record this update's own distance (item 10), only with the switch on */
    static void kpdist() {
        android.os.SystemProperties.VALUES.remove("persist.gen5w.hud.kpdist.on");
        TurnsOut.propsForget();
        HudList.reset();
        HudList.dist(900);
        HudList.force();
        Out.m = -7;
        // type 11, junction 0, no table / Leafia number: kp-fallback (far 8); Leafia gives no near layout (null)
        int[] r = updateNoDist(new int[] { 11, 0, 0, 0, 0, 1, 420 }, 0, 0, 0, null);
        eq("kpdist off: the far rule is kp-fallback", true, last("Turn: ").contains("(kp-fallback)"));
        eq("kpdist off: no near layout", -1, r[1]);
        eq("kpdist off: HudList keeps the earlier distance (no new frame)", false, HudList.force());
        eq("kpdist off: the frame record is untouched", -7, Out.m);
        android.os.SystemProperties.VALUES.put("persist.gen5w.hud.kpdist.on", "1");
        TurnsOut.propsForget();
        r = updateNoDist(new int[] { 11, 0, 0, 0, 0, 1, 420 }, 0, 0, 0, null);
        eq("kpdist on: the same picture", -1, r[1]);
        eq("kpdist on: the phone's 420 m makes the HUD list frame go out again", true, HudList.force());
        eq("kpdist on: the frame record has 420", 420, Out.m);
        updateNoDist(new int[] { 11, 0, 0, 0, 0, 1, 420 }, 0, 0, 0, null);
        eq("kpdist on: the same distance does not force twice", false, HudList.force());
        updateNoDist(new int[] { 11, 0, 0, 0, 0, 1, 380 }, 0, 0, 0, null);
        eq("kpdist on: the next distance forces", true, HudList.force());
        Out.m = -7;
        updateNoDist(new int[] { 11, 0, 0, 0, 0, 1, -1 }, 0, 0, 0, null);
        eq("kpdist on: no item 10 in the update: nothing given", -7, Out.m);
        updateNoDist(new int[] { 11, 0, 0, 0, 0, 3, 300 }, 0, 0, 0, null);
        eq("kpdist on: a route not set: nothing given", -7, Out.m);
        updateNoDist(new int[] { 2, 0, 0, 0, 0, 1, 250 }, 0, 67, 67, null);
        eq("kpdist on: a table picture without a near layout is not kp-fallback: nothing given", -7, Out.m);
        updateNoDist(new int[] { 9, 0, 0, 0, 1, 1, 200 }, 0, 0, 0, null);
        eq("kpdist on: a picture with its own near layout (on-ramp) is Near.cp's: nothing given", -7, Out.m);
        android.os.SystemProperties.VALUES.remove("persist.gen5w.hud.kpdist.on");
        TurnsOut.propsForget();
    }

    /** one CarPlay update as update(), without the HudList.dist the test helper adds (what Near.cp does is not in this test) */
    static int[] updateNoDist(int[] facts, int fac, int table, int icon, int[] leafia) {
        com.leafia.kr.LeafiaCpStandard.FACTS = facts;
        Word.fac = fac;
        int far = TurnsOut.cpFar(null, null, ROUTE, table, icon);
        int[] near = TurnsOut.cpNear(leafia, facts);
        TurnsOut.cpSent(far, near == null ? far : near[0], near == null ? 0f : (float) near[1]);
        return new int[] { far, near == null ? -1 : near[0], near == null ? 0 : near[1] };
    }

    /** 0.7.1 late (hud_reclr): CarPlay route state 3 (loading) / 5 (rerouting) clears the turn picture the same way every time, only with the switch on */
    static void reclr() {
        int[] leafia = { 13, 45 };
        android.os.SystemProperties.VALUES.remove("persist.gen5w.hud.reclr.on");
        TurnsOut.propsForget();
        for (int st : new int[] { 3, 5 }) {
            int ends = Guide.ends;
            int[] r = update(new int[] { 2, 0, 0, 0, 0, st, 120 }, 0, 67, 67, new int[] { 13, 90 }, 120);
            eq("reclr off: state " + st + " draws as 0.7.1 (far)", 67, r[0]);
            eq("reclr off: state " + st + " draws as 0.7.1 (near)", "13/90", r[1] + "/" + r[2]);
            eq("reclr off: state " + st + " the MAP tile is left to Near", ends, Guide.ends);
        }
        android.os.SystemProperties.VALUES.put("persist.gen5w.hud.reclr.on", "1");
        TurnsOut.propsForget();
        int[][] types = { { 2, 67 }, { 1, 70 }, { 3, 65 }, { 53, 173 }, { 11, 8 } };
        for (int st : new int[] { 3, 5 }) {
            for (int[] t : types) {
                int ends = Guide.ends;
                int[] r = update(new int[] { t[0], 0, 0, 0, 0, st, 40 }, 0, t[1], t[1], leafia, 40);
                eq("reclr on: state " + st + " type " + t[0] + ": far 8", 8, r[0]);
                eq("reclr on: state " + st + " type " + t[0] + ": no near layout", -1, r[1]);
                eq("reclr on: state " + st + " type " + t[0] + ": the MAP tile's guidance ends", ends + 1, Guide.ends);
            }
            eq("reclr on: state " + st + " the Turn line", "cp type 11 side 0 junction 0 exit none state " + st + " -> far 8 (reroute) / near none", last("Turn: ").substring(6));
        }
        // a facility word does not bring a picture back during the calculation
        int[] r = update(new int[] { 3, 0, 0, 0, 0, 5, 300 }, 91, 65, 65, leafia, 300);
        eq("reclr on: a facility picture is not drawn while rerouting", "8/-1", r[0] + "/" + r[1]);
        // route set again: the update draws as before
        r = update(new int[] { 2, 0, 0, 0, 0, 1, 120 }, 0, 67, 67, new int[] { 13, 90 }, 120);
        eq("reclr on: route set again (far)", 67, r[0]);
        eq("reclr on: route set again (near)", "13/90", r[1] + "/" + r[2]);
        for (int st : new int[] { 2, 4, 6 }) {
            r = update(new int[] { 2, 0, 0, 0, 0, st, 120 }, 0, 67, 67, new int[] { 13, 90 }, 120);
            eq("reclr on: state " + st + " is not a calculation (as 0.7.1)", 67, r[0]);
        }
        android.os.SystemProperties.VALUES.put("persist.gen5w.hud.reclr.on", "true");
        TurnsOut.propsForget();
        r = update(new int[] { 2, 0, 0, 0, 0, 5, 120 }, 0, 67, 67, new int[] { 13, 90 }, 120);
        eq("reclr: \"true\" also reads on (TurnsOut.off)", 8, r[0]);
        android.os.SystemProperties.VALUES.remove("persist.gen5w.hud.reclr.on");
        TurnsOut.propsForget();
    }

    /** a stand-in for the Android Auto manager: the fields and the private HUD blank the hook reaches by name */
    static final class FakeGpm {
        private int mNavLive;
        private int mDisplayType = 67;
        private FakeCluster mClusterService = new FakeCluster();
        private int blanks;
        private void sendHudBlank() { blanks++; }
    }

    public static final class FakeCluster {
        int infos;
        String lastInfo;
        public void updateTBTInfo(int t, int s, float d, float m, int e, int c, int sc, int b, int be) {
            infos++;
            lastInfo = t + "," + s + "," + d + "," + m + "," + e + "," + c + "," + sc + "," + b + "," + be;
        }
    }

    /** a manager without the stock fields: the hook fails quietly */
    static final class Bare { }

    static String touched(FakeGpm g) { return g.mClusterService.infos + "/" + g.blanks + "/" + g.mDisplayType; }

    /** 0.7.1 late (hud_reclr): Android Auto status 3 (rerouting) clears the turn picture once, through the manager's own HUD blank, only with the switch on */
    static void aaReclr() {
        android.os.SystemProperties.VALUES.remove("persist.gen5w.hud.reclr.on");
        TurnsOut.propsForget();
        TurnsOut.aaStatusForget();
        MainOwner.aaMay = true;
        FakeGpm g = new FakeGpm();
        int ends = Guide.ends, asked = MainOwner.asked, lines = count("Turn: aa status");
        for (int st : new int[] { 1, 3, 1, 3, 3, 2, 0, 3 }) {
            g.mNavLive = 1;
            TurnsOut.aaStatus(g, st);
        }
        eq("aa reclr off: the manager is untouched (cluster calls / HUD blanks / display type)", "0/0/67", touched(g));
        eq("aa reclr off: the MAP tile is left alone", ends, Guide.ends);
        eq("aa reclr off: the cluster owner is not asked", asked, MainOwner.asked);
        eq("aa reclr off: no line", lines, count("Turn: aa status"));

        android.os.SystemProperties.VALUES.put("persist.gen5w.hud.reclr.on", "1");
        TurnsOut.propsForget();
        TurnsOut.aaStatusForget();
        g = new FakeGpm();
        g.mNavLive = 1;
        TurnsOut.aaStatus(g, 1);
        eq("aa reclr on: status 1 is untouched", "0/0/67", touched(g));
        ends = Guide.ends;
        TurnsOut.aaStatus(g, 3);
        eq("aa reclr on: status 3 clears once (cluster 8 / one HUD blank)", "1/1/67", touched(g));
        eq("aa reclr on: the cluster gets the stock no-picture call", "8,0,0.0,0.0,0,-1,0,0,-1", g.mClusterService.lastInfo);
        eq("aa reclr on: the MAP tile's guidance ends", ends + 1, Guide.ends);
        eq("aa reclr on: the Turn line", "aa status 3 -> clear (reroute) done", last("Turn: aa status").substring(6));
        TurnsOut.aaStatus(g, 3);
        TurnsOut.aaStatus(g, 3);
        eq("aa reclr on: status 3 again is not a second clear", "1/1/67", touched(g));
        TurnsOut.aaStatus(g, 1);
        eq("aa reclr on: status 1 after it is untouched", "1/1/67", touched(g));
        TurnsOut.aaStatus(g, 3);
        eq("aa reclr on: a new reroute clears again", "2/2/67", touched(g));
        TurnsOut.aaStatus(g, 0);
        TurnsOut.aaStatus(g, 2);
        eq("aa reclr on: status 0 / 2 are left to the stock (untouched here)", "2/2/67", touched(g));

        // no guidance on the manager (the stock sets mNavLive only at 1 / 3): nothing is drawn by it, nothing to clear
        g = new FakeGpm();
        TurnsOut.aaStatusForget();
        ends = Guide.ends;
        TurnsOut.aaStatus(g, 3);
        eq("aa reclr on: no guidance -> untouched", "0/0/67", touched(g));
        eq("aa reclr on: no guidance -> the tile is left alone", ends, Guide.ends);
        eq("aa reclr on: no guidance -> the line says idle", "aa status 3 -> clear (reroute) idle", last("Turn: aa status").substring(6));

        // another owner holds the cluster (CarPlay / the stock navigation): no clear
        g = new FakeGpm();
        g.mNavLive = 1;
        TurnsOut.aaStatus(g, 1);
        MainOwner.aaMay = false;
        TurnsOut.aaStatus(g, 3);
        eq("aa reclr on: another owner -> untouched", "0/0/67", touched(g));
        eq("aa reclr on: another owner -> the line says owner", "aa status 3 -> clear (reroute) owner", last("Turn: aa status").substring(6));
        MainOwner.aaMay = true;

        // review 12-16 #2c: the phone side is off (the HUD switch / the stock navigation wins, PhoneGate): the stock picture is not cleared
        g = new FakeGpm();
        g.mNavLive = 1;
        TurnsOut.aaStatus(g, 1);
        PhoneGate.off = true;
        ends = Guide.ends;
        TurnsOut.aaStatus(g, 3);
        PhoneGate.off = false;
        eq("aa reclr on, phone side off: untouched (no cluster 8, no HUD blank)", "0/0/67", touched(g));
        eq("aa reclr on, phone side off: the tile is left alone", ends, Guide.ends);
        eq("aa reclr on, phone side off: the line says gated", "aa status 3 -> clear (reroute) gated", last("Turn: aa status").substring(6));
        TurnsOut.aaStatus(g, 1);
        TurnsOut.aaStatus(g, 3);
        eq("aa reclr on: the phone side back on, the next reroute clears", "1/1/67", touched(g));

        // a manager without the fields, a null manager: no throw, nothing done
        TurnsOut.aaStatus(new Bare(), 1);
        ends = Guide.ends;
        TurnsOut.aaStatus(new Bare(), 3);
        eq("aa reclr on: a manager without the fields -> idle, no throw", "aa status 3 -> clear (reroute) idle", last("Turn: aa status").substring(6));
        TurnsOut.aaStatus(null, 1);
        TurnsOut.aaStatus(null, 3);
        eq("aa reclr on: no manager -> the tile is left alone", ends, Guide.ends);

        android.os.SystemProperties.VALUES.put("persist.gen5w.hud.reclr.on", "true");
        TurnsOut.propsForget();
        g = new FakeGpm();
        g.mNavLive = 1;
        TurnsOut.aaStatus(g, 1);
        TurnsOut.aaStatus(g, 3);
        eq("aa reclr: \"true\" also reads on", "1/1/67", touched(g));
        android.os.SystemProperties.VALUES.remove("persist.gen5w.hud.reclr.on");
        TurnsOut.propsForget();
        TurnsOut.aaStatusForget();
    }

    /** 0.7.1 hud_aape14: a stand-in for the stock NavigationCluster's PE14 call (TurnsOut finds updateCluDataNew_14 by reflection) */
    public static final class Pe14Cluster {
        public final java.util.List<String> calls = new java.util.ArrayList<String>();
        public void updateCluDataNew_14(int a, int b, int c, int d, int e) { calls.add(a + "/" + b + "/" + c + "/" + d + "/" + e); }
    }

    /** a finished 81-byte 0xF1 lane frame as GPM sendLanes hands it to updateLaneInfo: per lane {status byte, slot ids..} */
    static byte[] laneFrame(int[]... lanes) {
        byte[] f = new byte[81];
        f[0] = (byte) 0xf1;
        f[1] = (byte) lanes.length;
        for (int k = 0; k < lanes.length; k++) {
            f[3 + k] = (byte) lanes[k][0];
            for (int j = 1; j < lanes[k].length; j++) f[19 + 3 * k + j - 1] = (byte) lanes[k][j];
        }
        return f;
    }

    /** one Android Auto update with a fake lane frame: sendLanes (aaLanes), LeafiaTurn.standard (aaNear), then updateTBTInfo's hook (aaJunction) */
    static void aaUpdate(Pe14Cluster c, int event, int side, int meters, byte[] frame) {
        if (frame != null) TurnsOut.aaLanes(frame);
        TurnsOut.aaNear(event, side, 0, 0, meters);
        TurnsOut.aaJunction(c);
    }

    /** 0.7.1 hud_aape14 (opt-in): the CarPlay PE14 junction picture rule (CpJunction) fed from Android Auto lane frames; off / no lanes = nothing sent */
    static void aaPe14() {
        // the glyph table: every multi-direction image id of Lanes.SETS maps back to its direction class; the plain ids 1..8 are their own class
        int rows = 0;
        for (int[][] row : Lanes.SETS) {
            for (int j = 0; j < row[0].length; j++) {
                if (CpJunction.glyphClass(row[1][j]) != row[0][j]) eq("glyph id " + row[1][j] + " -> class", row[0][j], CpJunction.glyphClass(row[1][j]));
                rows++;
            }
        }
        eq("glyph table: every Lanes.SETS slot checked", true, rows > 50);
        for (int k = 1; k <= 8; k++) eq("glyph id " + k + " is its own class", k, CpJunction.glyphClass(k));
        eq("glyph 20 / 23 / 29 / 34 / -1: unknown", "0/0/0/0/0", CpJunction.glyphClass(20) + "/" + CpJunction.glyphClass(23) + "/" + CpJunction.glyphClass(29) + "/" + CpJunction.glyphClass(34) + "/" + CpJunction.glyphClass(-1));
        // one lane from the frame: blue slot = recommended; an unknown id or no drawn slot = OTHER; a ST+R lane (16, 18) is mixed = OTHER
        CpJunction.Lane l = CpJunction.laneFromFrame(0x2, 7, 0, 0);
        eq("lane: blue left", CpJunction.LANE_LEFT + "/true", l.laneClass + "/" + l.recommended);
        l = CpJunction.laneFromFrame(0x1, 1, 0, 0);
        eq("lane: white straight", CpJunction.LANE_THROUGH + "/false", l.laneClass + "/" + l.recommended);
        l = CpJunction.laneFromFrame(0x5, 16, 18, 0);
        eq("lane: straight + right = other", CpJunction.LANE_OTHER + "/false", l.laneClass + "/" + l.recommended);
        l = CpJunction.laneFromFrame(0x6, 18, 21, 0);
        eq("lane: right + slight right (blue slot 0) = right, recommended", CpJunction.LANE_RIGHT + "/true", l.laneClass + "/" + l.recommended);
        eq("lane: unknown id = other", CpJunction.LANE_OTHER, CpJunction.laneFromFrame(0x1, 20, 0, 0).laneClass);
        eq("lane: no drawn slot = other", CpJunction.LANE_OTHER, CpJunction.laneFromFrame(0x0, 7, 0, 0).laneClass);
        eq("frame: null / not F1 / short / 0 lanes / 9 lanes -> null", "true/true/true/true/true",
                (CpJunction.lanesFromFrame(null) == null) + "/" + (CpJunction.lanesFromFrame(new byte[81]) == null) + "/" + (CpJunction.lanesFromFrame(new byte[] { (byte) 0xf1, 1 }) == null)
                + "/" + (CpJunction.lanesFromFrame(laneFrame()) == null) + "/" + (CpJunction.lanesFromFrame(laneFrame(new int[9][1])) == null));

        byte[] forkLeft = laneFrame(new int[] { 0x2, 7 }, new int[] { 0x1, 1 }, new int[] { 0x1, 1 });
        byte[] forkRight = laneFrame(new int[] { 0x1, 1 }, new int[] { 0x1, 1 }, new int[] { 0x2, 3 });
        byte[] noLanes = laneFrame();
        TurnsOut.aaJunctionForget();
        Pe14Cluster c = new Pe14Cluster();
        int lines = count("Turn: aa pe14");
        // switch off (absent, "0", "2"): nothing sent, no line, whatever the lanes
        for (String v : new String[] { null, "0", "2" }) {
            if (v == null) android.os.SystemProperties.VALUES.remove(TurnsOut.P_AAPE14); else android.os.SystemProperties.VALUES.put(TurnsOut.P_AAPE14, v);
            TurnsOut.propsForget();
            aaUpdate(c, Turns.AA_FORK, Turns.LEFT, 200, forkLeft);
            aaUpdate(c, Turns.AA_FORK, Turns.RIGHT, 200, forkRight);
            TurnsOut.aaJunctionClear(c);
        }
        eq("aape14 off: nothing sent to the cluster", "[]", c.calls);
        eq("aape14 off: no line", lines, count("Turn: aa pe14"));
        eq("aape14 off: nothing shown", false, CpJunction.isShown());

        android.os.SystemProperties.VALUES.put(TurnsOut.P_AAPE14, "1");
        TurnsOut.propsForget();
        // no lanes (today's Android Auto: every lane frame has 0 lanes): nothing sent, no line
        aaUpdate(c, Turns.AA_FORK, Turns.LEFT, 200, noLanes);
        aaUpdate(c, Turns.AA_FORK, Turns.RIGHT, 150, noLanes);
        aaUpdate(c, Turns.AA_FORK, Turns.LEFT, 200, null);
        eq("aape14 on, no lanes: nothing sent", "[]", c.calls);
        eq("aape14 on, no lanes: no line", lines, count("Turn: aa pe14"));
        // fork left: blue left lane + two white straight -> EXIT LEFT e=1 n=3 -> 10016 / 10018
        aaUpdate(c, Turns.AA_FORK, Turns.LEFT, 200, forkLeft);
        eq("aape14 fork left: the PE14 picture", "[10016/10018/65535/0/0]", c.calls);
        eq("aape14 fork left: the line", "Turn: aa pe14 show 10016/10018 ev 9 side 1 type 13 200 m lanes 3", last("Turn: aa pe14"));
        aaUpdate(c, Turns.AA_FORK, Turns.LEFT, 150, forkLeft);
        eq("aape14 fork left again: kept, not resent", 1, c.calls.size());
        // fork right: two white straight + blue right -> EXIT RIGHT e=1 n=3, no next maneuver -> 10193 / 10194
        aaUpdate(c, Turns.AA_FORK, Turns.RIGHT, 300, forkRight);
        eq("aape14 fork right: the PE14 picture", "10193/10194/65535/0/0", c.calls.get(c.calls.size() - 1));
        eq("aape14 fork right: the line", "Turn: aa pe14 show 10193/10194 ev 9 side 2 type 14 300 m lanes 3", last("Turn: aa pe14"));
        // the lanes go (a 0-lane frame): the picture is cleared once
        int n = c.calls.size();
        aaUpdate(c, Turns.AA_FORK, Turns.RIGHT, 250, noLanes);
        eq("aape14 lanes gone: one clear", "65535/65535/65535/0/0", c.calls.get(c.calls.size() - 1));
        eq("aape14 lanes gone: one call", n + 1, c.calls.size());
        aaUpdate(c, Turns.AA_FORK, Turns.RIGHT, 240, noLanes);
        eq("aape14 lanes gone again: nothing more", n + 1, c.calls.size());
        // outside the window (Near.window 350 in the stub) or under 30 m: cleared / not shown
        aaUpdate(c, Turns.AA_FORK, Turns.LEFT, 200, forkLeft);
        aaUpdate(c, Turns.AA_FORK, Turns.LEFT, 20, forkLeft);
        eq("aape14 under 30 m: kept (the CarPlay latch)", true, CpJunction.isShown());
        aaUpdate(c, Turns.AA_FORK, Turns.LEFT, 900, forkLeft);
        eq("aape14 out of the window: cleared", "65535/65535/65535/0/0", c.calls.get(c.calls.size() - 1));
        // a plain turn (not a junction type): nothing
        n = c.calls.size();
        aaUpdate(c, 4, Turns.LEFT, 200, forkLeft);
        eq("aape14 turn left (type 1): nothing", n, c.calls.size());
        // the HUD clear (sendHudBlank -> clearHudExtras): our picture goes; nothing shown -> nothing sent
        aaUpdate(c, Turns.AA_FORK, Turns.LEFT, 200, forkLeft);
        n = c.calls.size();
        TurnsOut.aaJunctionClear(c);
        eq("aape14 hud clear: one clear", "65535/65535/65535/0/0", c.calls.get(c.calls.size() - 1));
        TurnsOut.aaJunctionClear(c);
        eq("aape14 hud clear twice: one call", n + 1, c.calls.size());
        eq("aape14 hud clear forgot the lanes: nothing next update", n + 1, sizeAfter(c, Turns.AA_FORK, Turns.LEFT, 200));
        // the switch goes off under a shown picture: one clear, then nothing
        aaUpdate(c, Turns.AA_FORK, Turns.LEFT, 200, forkLeft);
        n = c.calls.size();
        android.os.SystemProperties.VALUES.put(TurnsOut.P_AAPE14, "0");
        TurnsOut.propsForget();
        aaUpdate(c, Turns.AA_FORK, Turns.LEFT, 200, forkLeft);
        aaUpdate(c, Turns.AA_FORK, Turns.LEFT, 190, forkLeft);
        eq("aape14 switched off while shown: one clear", (n + 1) + " 65535/65535/65535/0/0", c.calls.size() + " " + c.calls.get(c.calls.size() - 1));
        // a cluster without the method, or none: no throw
        android.os.SystemProperties.VALUES.put(TurnsOut.P_AAPE14, "1");
        TurnsOut.propsForget();
        TurnsOut.aaLanes(forkLeft);
        TurnsOut.aaNear(Turns.AA_FORK, Turns.LEFT, 0, 0, 200);
        TurnsOut.aaJunction(new Object());
        TurnsOut.aaJunction(null);
        TurnsOut.aaJunctionClear(null);
        TurnsOut.aaLanes(null);
        eq("aape14 no cluster method / null: no throw", true, true);
        android.os.SystemProperties.VALUES.remove(TurnsOut.P_AAPE14);
        TurnsOut.propsForget();
        TurnsOut.aaJunctionForget();
        eq("aape14 prop name <= 31", true, TurnsOut.P_AAPE14.length() <= 31);
    }

    static int sizeAfter(Pe14Cluster c, int event, int side, int meters) {
        aaUpdate(c, event, side, meters, null);
        return c.calls.size();
    }

    public static void main(String[] a) {
        int[] leafia = { 13, 45 };
        // ---- 0.7.1 (#47): the facility picture's near layout is the stock pair {side of the facility, the way the car goes}
        int[][] grade = { { 81, 44, 90 }, { 82, 43, 270 }, { 84, 46, 90 }, { 85, 45, 270 }, { 87, 43, 90 }, { 88, 44, 270 }, { 90, 45, 90 }, { 91, 46, 270 } };
        for (int[] f : grade) {
            int[] r = update(new int[] { 50, 0, 0, 0, 0, 1, 300 }, f[0], 0, 66, new int[] { 13, 45 }, 300);
            eq("grade far " + f[0] + ": the far picture", f[0], r[0]);
            eq("grade far " + f[0] + ": the near layout", f[1] + "/" + f[2], r[1] + "/" + r[2]);
            eq("grade far " + f[0] + ": the Turn line", "cp type 50 side 0 junction 0 exit none state 1 -> far " + f[0] + " (facility) / near " + f[1] + " @" + f[2] + " (near-grade)",
                    last("Turn: ").substring(6));
        }
        // #47's own update (a car's 0.7.0 log: type 3, far 91, near 46 @0 from 348 m): now 46 at 270
        int[] r = update(new int[] { 3, 0, 0, 0, 0, 1, 348 }, 91, 0, 65, new int[] { 13, 0 }, 348);
        eq("#47: far 91 -> near 46 @270", "91/46/270", r[0] + "/" + r[1] + "/" + r[2]);
        // ---- the kill switch persist.gen5w.hud.grade.off=1: 0.7.0's layout (type of the far picture's side, 0 degrees, rule near-facility)
        android.os.SystemProperties.VALUES.put("persist.gen5w.hud.grade.off", "1");
        TurnsOut.propsForget();
        int[][] fac = { { 81, 43 }, { 82, 44 }, { 84, 45 }, { 85, 46 }, { 87, 43 }, { 88, 44 }, { 90, 45 }, { 91, 46 } };
        for (int[] f : fac) {
            r = update(new int[] { 50, 0, 0, 0, 0, 1, 300 }, f[0], 0, 66, new int[] { 13, 45 }, 300);
            eq("far " + f[0] + ": the far picture", f[0], r[0]);
            eq("far " + f[0] + ": the near layout", f[1] + "/0", r[1] + "/" + r[2]);
            eq("far " + f[0] + ": the Turn line", "cp type 50 side 0 junction 0 exit none state 1 -> far " + f[0] + " (facility) / near " + f[1] + " @0 (near-facility)",
                    last("Turn: ").substring(6));
        }
        // the switch is read at most every 3 s: cleared, and forgotten for the test, the pair is back
        android.os.SystemProperties.VALUES.remove("persist.gen5w.hud.grade.off");
        r = update(new int[] { 3, 0, 0, 0, 0, 1, 300 }, 91, 0, 65, null, 300);
        eq("grade.off still cached within 3 s", "91/46/0", r[0] + "/" + r[1] + "/" + r[2]);
        TurnsOut.propsForget();
        // no Leafia layout: ours is there all the same (the facility picture is the maneuver)
        r = update(new int[] { 3, 0, 0, 0, 0, 1, 300 }, 91, 0, 65, null, 300);
        eq("no Leafia layout, facility 91", "91/46/270", r[0] + "/" + r[1] + "/" + r[2]);
        // ---- 0.7.1: type 0 / 3 at a roundabout junction with an exit angle: the roundabout exit picture (rule ring); hud_cpring=0 (cpring.off=1): 0.7.0's far
        Word.fac = 0;
        com.leafia.kr.LeafiaCpStandard.FACTS = new int[] { 0, 0, 1, 0, 1, 1, 120 };
        eq("ring: type 0 junction 1 exit 0 -> 96", 96, TurnsOut.cpFar(null, null, null, 0, 0));
        TurnsOut.cpSent(96, 96, 0f);
        eq("ring: the Turn line", "cp type 0 side 0 junction 1 exit 0 state 1 -> far 96 (ring) / near none", last("Turn: ").substring(6));
        com.leafia.kr.LeafiaCpStandard.FACTS = new int[] { 3, 0, 1, 180, 1, 1, 120 };
        eq("ring: type 3 junction 1 exit 180 -> 102", 102, TurnsOut.cpFar(null, null, null, 0, 0));
        com.leafia.kr.LeafiaCpStandard.FACTS = new int[] { 0, 0, 1, 0, 0, 1, 120 };
        eq("ring: no exit angle -> no picture (8) as before", 8, TurnsOut.cpFar(null, null, null, 0, 0));
        android.os.SystemProperties.VALUES.put("persist.gen5w.hud.cpring.off", "1");
        TurnsOut.propsForget();
        com.leafia.kr.LeafiaCpStandard.FACTS = new int[] { 0, 0, 1, 0, 1, 1, 120 };
        eq("cpring.off: type 0 junction 1 exit 0 -> 8 (0.7.0)", 8, TurnsOut.cpFar(null, null, null, 0, 0));
        com.leafia.kr.LeafiaCpStandard.FACTS = new int[] { 3, 0, 1, 0, 1, 1, 120 };
        eq("cpring.off: type 3 junction 1 exit 0 -> 65 (0.7.0)", 65, TurnsOut.cpFar(null, null, null, 0, 0));
        android.os.SystemProperties.VALUES.remove("persist.gen5w.hud.cpring.off");
        TurnsOut.propsForget();
        // the next update is no facility: Leafia's layout is back (the rule does not stay)
        int[] lf = new int[] { 13, 45 };
        com.leafia.kr.LeafiaCpStandard.FACTS = new int[] { 2, 0, 0, 0, 0, 1, 250 };
        Word.fac = 0;
        int far = TurnsOut.cpFar(null, null, null, 67, 67);
        int[] near = TurnsOut.cpNear(lf, com.leafia.kr.LeafiaCpStandard.FACTS);
        eq("after a facility: far", 67, far);
        eq("after a facility: Leafia's own layout, the same object", true, near == lf);
        // a facility picture with the word switch off is Word's business: facilityIcon 0 means no change at all
        r = update(new int[] { 50, 0, 0, 0, 0, 1, 300 }, 0, 0, 66, new int[] { 13, 45 }, 300);
        eq("no facility picture: far 66, near 13", "66/13", r[0] + "/" + r[1]);
        eq("no facility picture: Turn line near rule", true, last("Turn: ").endsWith("near 13 @45 (leafia)"));
        // a state without a maneuver (0): the number as it came, no near rule
        com.leafia.kr.LeafiaCpStandard.FACTS = new int[] { 50, 0, 0, 0, 0, 0, -1 };
        Word.fac = 81;
        eq("state 0: the number as it came", 66, TurnsOut.cpFar(null, null, null, 0, 66));
        // ---- 0.7.1 the HUD switch (6w): PhoneGate.off() true -> 0 (u.a sends no frame and nothing after it); false -> the same number as without the gate
        com.leafia.kr.LeafiaCpStandard.FACTS = new int[] { 0, 0, 1, 0, 1, 1, 120 };
        Word.fac = 0;
        int asked0 = PhoneGate.asked;
        PhoneGate.off = false;
        eq("switch on: the ring picture as above", 96, TurnsOut.cpFar(null, null, null, 0, 0));
        eq("switch on: the gate is asked once per update", asked0 + 1, PhoneGate.asked);
        PhoneGate.off = true;
        eq("switch off: 0 = no turn frame", 0, TurnsOut.cpFar(null, null, null, 0, 0));
        eq("switch off: 0 even for a plain number", 0, TurnsOut.cpFar(null, null, null, 67, 67));
        PhoneGate.off = false;
        eq("switch on again: the next update draws (96)", 96, TurnsOut.cpFar(null, null, null, 0, 0));
        com.leafia.kr.LeafiaCpStandard.FACTS = new int[] { 50, 0, 0, 0, 0, 0, -1 };
        eq("switch on again: state 0 as it came", 66, TurnsOut.cpFar(null, null, null, 0, 66));
        Word.fac = 81;

        // ---- the cp-pick line
        TurnsOut.pickForget();
        android.util.Log.LINES.clear();
        Near.idx = 9; Near.len = 3;
        HudList.reset();
        update(new int[] { 2, 0, 0, 0, 0, 1, 700 }, 0, 67, 67, null, 700);   // far 67, a new distance
        eq("cp-pick: first update", "EVT cp-pick idx=9 was=-1 n=3 type=2 far=67 hud=sent", last("EVT cp-pick").replaceAll(" seq=.*", ""));
        update(new int[] { 2, 0, 0, 0, 0, 1, 690 }, 0, 67, 67, null, 690);   // nothing changed: no line
        eq("cp-pick: unchanged update writes none", 1, count("EVT cp-pick"));
        Near.idx = 10;
        update(new int[] { 1, 0, 0, 0, 0, 1, 600 }, 0, 70, 70, null, 600);
        eq("cp-pick: the next maneuver", "EVT cp-pick idx=10 was=9 n=3 type=1 far=70 hud=sent", last("EVT cp-pick").replaceAll(" seq=.*", ""));
        Near.idx = 11;
        update(new int[] { 11, 0, 0, 0, 0, 1, 500 }, 0, 0, 8, null, 500);   // far 8: sendHud sends no id under 64
        eq("cp-pick: far under 64 (0.3.21: the HUD list is blanked)", "EVT cp-pick idx=11 was=10 n=3 type=11 far=8 hud=blank", last("EVT cp-pick").replaceAll(" seq=.*", ""));
        eq("cp-pick: a number line only (no road, no text)", true, last("EVT cp-pick").matches("EVT cp-pick idx=-?\\d+ was=-?\\d+ n=-?\\d+ type=\\d+ far=\\d+ hud=(sent|same|twin|blank) seq=\\d+ pid=\\d+"));
        TurnsOut.pickForget();
        update(new int[] { 2, 0, 0, 0, 0, 1, 90 }, 0, 67, 67, null, 90);
        eq("cp-pick: after a forget the previous index is -1 again", "EVT cp-pick idx=11 was=-1", last("EVT cp-pick").substring(0, 25));

        // ---- the HUD list frame: sent again once for each new distance
        HudList.reset();
        eq("HudList: no distance yet", false, HudList.force());
        HudList.dist(500);
        eq("HudList: a new distance forces", true, HudList.force());
        eq("HudList: the same distance does not force twice", false, HudList.force());
        HudList.dist(500);
        eq("HudList: the same distance again: stock's own comparison", false, HudList.force());
        HudList.dist(480);
        eq("HudList: pending shows it without taking it", true, HudList.pending());
        eq("HudList: pending twice", true, HudList.pending());
        eq("HudList: the next distance forces", true, HudList.force());
        HudList.dist(-1);
        eq("HudList: an update without a distance does not force", false, HudList.force());
        HudList.dist(480);
        eq("HudList: back to the distance of the last forced frame: no", false, HudList.force());
        HudList.dist(30);
        HudList.reset();
        eq("HudList: a reset forgets (no distance)", false, HudList.force());
        HudList.dist(30);
        eq("HudList: after a reset the same distance counts as new", true, HudList.force());

        reclr();
        kpdist();
        aaReclr();
        // ---- 0.7.1 hud_aafac (Android Auto facility pictures), opt-in. Off (Word.aaFacilityIcon 0): aaFar / aaNear / the Turn line exactly as before, every event / side / icon
        Word.aafac = 0;
        int same = 0, all = 0;
        int[] evs = { 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 19 };
        int[] icons = { 0, 65, 66, 67, 70, 71, 81, 82, 86, 96, 102, 160, 172, 173, 174 };
        for (int e : evs) for (int sd = 0; sd <= 3; sd++) for (int ic : icons) for (int m : new int[] { -1, 0, 100, 350, 351 }) {
            all++;
            int fr = TurnsOut.aaFar(e, sd, ic);
            int[] n = TurnsOut.aaNear(e, sd, fr, 90, m);
            int[] want = Turns.aaNear(e, sd, m, 350);
            if (want == null) want = Turns.aaRound(e, 90, m, 350);
            if (fr == Turns.aaFar(e, sd, ic) && java.util.Arrays.equals(n, want)) same++;
        }
        eq("aafac off: aaFar and aaNear equal Turns' for all " + all + " inputs", all, same);
        eq("aafac off: the input count", 4800, all);
        TurnsOut.aaIn(0, TurnsOut.aaFar(4, 2, 67));
        TurnsOut.aaNear(4, 2, 67, 90, 300);
        TurnsOut.aaOut(4, 2, 13, 90f);
        eq("aafac off: the Turn line has no facility rule", "aa ev 4 side 2 angle 0 -> far 67 (leafia) / near 13 @90 (leafia)", last("Turn: ").substring(6));
        // on: the picture replaces the far icon; inside the window the stock pair (near-grade), as CarPlay's #47 layout
        Word.aafac = 90;
        int far90 = TurnsOut.aaFar(4, 2, 67);
        eq("aafac on: far 67 -> 90 (underpass entry right)", 90, far90);
        int[] g = TurnsOut.aaNear(4, 2, far90, 90, 300);
        eq("aafac on: near 45 @90, the bar, side-street 0, 900 tenths", "45/90/" + Turns.bar(300, 350) + "/0/900",
                g == null ? "null" : g[0] + "/" + g[1] + "/" + g[2] + "/" + g[3] + "/" + g[4]);
        eq("aafac on: the frame's direction is the pair's", 90f, Turns.aaDir(g, 12f));
        TurnsOut.aaIn(0, far90);
        TurnsOut.aaOut(4, 2, g[0], 90f);
        eq("aafac on: the Turn line", "aa ev 4 side 2 angle 0 -> far 90 (facility) / near 45 @90 (near-grade)", last("Turn: ").substring(6));
        eq("aafac on: outside the window: Leafia's (null)", "null", arr(TurnsOut.aaNear(4, 2, far90, 90, 351)));
        eq("aafac on: another far (not the facility picture): Leafia's (null)", "null", arr(TurnsOut.aaNear(4, 2, 67, 90, 300)));
        eq("aafac on: another event than aaFar's: Leafia's (null)", "null", arr(TurnsOut.aaNear(3, 2, far90, 90, 300)));
        Word.aafac = 88;
        int far88 = TurnsOut.aaFar(14, 1, 65);
        int[] g88 = TurnsOut.aaNear(14, 1, far88, 0, 120);
        eq("aafac on: 88 (overpass entry left) -> 44 @270", "88/44/270/2700", far88 + "/" + g88[0] + "/" + g88[1] + "/" + g88[4]);
        android.os.SystemProperties.VALUES.put("persist.gen5w.hud.grade.off", "1");
        TurnsOut.propsForget();
        int[] g0 = TurnsOut.aaNear(14, 1, far88, 0, 120);
        eq("aafac on, hud_grade=0: the 0.7.0 layout {44, 0}", "44/0/0", g0[0] + "/" + g0[1] + "/" + g0[4]);
        TurnsOut.aaIn(0, far88);
        TurnsOut.aaOut(14, 1, g0[0], 0f);
        eq("aafac on, hud_grade=0: rule near-facility", "aa ev 14 side 1 angle 0 -> far 88 (facility) / near 44 @0 (near-facility)", last("Turn: ").substring(6));
        android.os.SystemProperties.VALUES.remove("persist.gen5w.hud.grade.off");
        TurnsOut.propsForget();
        Word.aafac = 178;
        int far178 = TurnsOut.aaFar(14, 0, 65);
        eq("aafac on: toll booth 178 replaces the far icon", 178, far178);
        eq("aafac on: 178 has no near pair: Turns' (STRAIGHT: none, Leafia's)", "null", arr(TurnsOut.aaNear(14, 0, far178, 0, 100)));
        Word.aafac = 90;
        int[] fork = TurnsOut.aaNear(9, 2, TurnsOut.aaFar(9, 2, 173), 22, 200);
        eq("aafac on: a fork with the facility picture takes the pair, not the fork layout", "45/90", fork[0] + "/" + fork[1]);
        Word.aafac = 0;
        eq("aafac back off: the fork's own layout again", "13/22/3", arr5(TurnsOut.aaNear(9, 2, TurnsOut.aaFar(9, 2, 173), 22, 200)));

        android.os.SystemProperties.VALUES.put(TurnsOut.P_RINGDIR_OFF, "1");   // ring8 alone: the made-up directions (77, 33) stay
        // ---- 0.7.1 #8 hud_ring8 (opt-in): the candidate encodings of a near 32 / 33 frame; off (absent / other values) = the same array, untouched, no line
        TurnsOut.cpNear(new int[] { 32, 90 }, ring(0, 90, true));
        int lines0 = count("Turn: ring8");
        for (String v : new String[] { null, "0", "4", "9", "x", "11", "" }) {
            if (v == null) android.os.SystemProperties.VALUES.remove(TurnsOut.P_RING8); else android.os.SystemProperties.VALUES.put(TurnsOut.P_RING8, v);
            TurnsOut.propsForget();
            int[] in = { 32, 90, 50, 0 };
            eq("ring8 off (" + v + "): the same array", true, TurnsOut.cpNearOut(in) == in && in[3] == 0 && in[0] == 32);
        }
        eq("ring8 off: no ring8 line", lines0, count("Turn: ring8"));
        android.os.SystemProperties.VALUES.put(TurnsOut.P_RING8, "1");
        TurnsOut.propsForget();
        int[][] bits = { { 0, 0x1 }, { 11, 0x1 }, { 12, 0x2 }, { 90, 0x10 }, { 157, 0x80 }, { 180, 0 }, { -180, 0 }, { 202, 0x100 }, { 270, 0x800 }, { -90, 0x800 }, { -23, 0x4000 }, { 359, 0x1 }, { 45, 0x4 } };
        for (int[] b : bits) {
            TurnsOut.cpNear(new int[] { 32, 0 }, ring(0, b[0], true));
            int[] in = { 32, 77, 50, 0 };
            int[] o = TurnsOut.cpNearOut(in);
            eq("ring8 a: exit " + b[0] + " -> bit 0x" + Integer.toHexString(b[1]) + ", the rest kept", "32/77/50/" + b[1], o[0] + "/" + o[1] + "/" + o[2] + "/" + o[3]);
            eq("ring8 a: the input untouched", 0, in[3]);
        }
        eq("ring8 a: one line per frame, an exit straight back has no bit (enc=none, the frame as before)", (lines0 + bits.length - 2) + "/2", count("Turn: ring8 enc=a") + "/" + count("Turn: ring8 enc=none"));
        eq("ring8 a: the line", "Turn: ring8 enc=a mode=1 n=" + bits.length + " type 30 side 0 junction 1 exit 45 near 32 @77 side 0x0 -> 32 @77 side 0x4", last("Turn: ring8"));
        eq("ring8 a: 33 too", 0x4, TurnsOut.cpNearOut(new int[] { 33, 315, 50, 0 })[3]);
        int[] t13 = { 13, 90, 50, 0 };
        eq("ring8 a: a 13 frame untouched, no line", true, TurnsOut.cpNearOut(t13) == t13 && count("Turn: ring8") == lines0 + bits.length + 1);
        eq("ring8 a: null stays null", "null", arr(TurnsOut.cpNearOut(null)));
        TurnsOut.cpNear(new int[] { 32, 0 }, ring(0, 0, false));
        int[] noExit = { 32, 0, 50, 0 };
        eq("ring8 a, the phone gave no exit angle: no bit made up (the same array)", true, TurnsOut.cpNearOut(noExit) == noExit && noExit[3] == 0);
        eq("ring8 a, no exit angle: the line says none", true, last("Turn: ring8").startsWith("Turn: ring8 enc=none mode=1 ") && last("Turn: ring8").endsWith("(as before: no exit angle)"));
        android.os.SystemProperties.VALUES.put(TurnsOut.P_RING8, "2");
        TurnsOut.propsForget();
        int[][] exits = { { 0, 0, 96 }, { 90, 0, 99 }, { 180, 0, 102 }, { -90, 0, 105 }, { 270, 0, 105 }, { 0, 1, 193 }, { 90, 1, 195 } };
        for (int[] ic : exits) {
            TurnsOut.cpNear(new int[] { 32, 0 }, ring(ic[1], ic[0], true));
            int[] ob = TurnsOut.cpNearOut(new int[] { 32, 33, 50, 0 });
            eq("ring8 b: exit " + ic[0] + " side " + ic[1] + " -> icon " + ic[2] + ", side-street 0xffff", ic[2] + "/33/50/65535", ob[0] + "/" + ob[1] + "/" + ob[2] + "/" + ob[3]);
        }
        eq("ring8 b: the line", true, last("Turn: ring8").startsWith("Turn: ring8 enc=b mode=2 ") && last("Turn: ring8").endsWith("near 32 @33 side 0x0 -> 195 @33 side 0xffff"));
        TurnsOut.cpNear(new int[] { 32, 0 }, ring(0, 0, false));
        int[] noExitB = { 32, 0, 50, 0 };
        eq("ring8 b, no exit angle: no icon made up", true, TurnsOut.cpNearOut(noExitB) == noExitB);
        android.os.SystemProperties.VALUES.put(TurnsOut.P_RING8, "3");
        TurnsOut.propsForget();
        int[] oc = TurnsOut.cpNearOut(new int[] { 32, 90, 50, 0 });
        eq("ring8 c: 32 kept, side-street 0xffff (needs no angle)", "32/90/50/65535", oc[0] + "/" + oc[1] + "/" + oc[2] + "/" + oc[3]);
        eq("ring8 c: the line says c", true, last("Turn: ring8").startsWith("Turn: ring8 enc=c mode=3 "));
        android.os.SystemProperties.VALUES.remove(TurnsOut.P_RING8);
        TurnsOut.propsForget();
        int[] back = { 32, 90, 50, 0 };
        eq("ring8 back off: the same array", true, TurnsOut.cpNearOut(back) == back);
        eq("ring8 prop name <= 31", true, TurnsOut.P_RING8.length() <= 31);
        side();
        android.os.SystemProperties.VALUES.remove(TurnsOut.P_RINGDIR_OFF);
        TurnsOut.propsForget();
        ringDir();
        aaPe14();

        if (bad == 0) System.out.println("turnsout: all " + ok + " passed");
        else System.out.println("turnsout: " + bad + " FAILED, " + ok + " passed");
        if (bad != 0) System.exit(1);
    }
}

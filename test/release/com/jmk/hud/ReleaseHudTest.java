package com.jmk.hud;

/**
 * jmk-autoplay-hud 0.7.1 late: Release's clear and the stock "same as last" test of the next HUD list frame, on the JVM.
 *
 * The managers below model the two stock methods the HUD pack ships (HKMC_GPM delta: sendHudList with HudList.force at the "same as last" test, sendHudBlank's
 * resets; HKMC_DiPO bridge delta: e/u.sendHud with the same test). Only the parts the test reads are modelled: a picture id >= 64, the next picture from mHudFresh /
 * mHudNext (no ahead), the road text, HudList.force(), then the send and mHudType / mHudNext / mHudRoad. HudList, Release and LaneStale are the real classes.
 * Run twice: hud_relhud off (persist.gen5w.hud.relhud.on absent: the clear of 0.7.1, whose outputs are written down as the "off" values: the frame held after a clear)
 * and on (the stock blank's frame record).
 *   java com.jmk.hud.ReleaseHudTest
 */
public final class ReleaseHudTest {
    static int ok, bad;

    static void eq(String w, Object want, Object got) {
        if (String.valueOf(want).equals(String.valueOf(got))) ok++;
        else { bad++; System.out.println("FAIL " + w + ": want " + want + " got " + got); }
    }

    /** the real clearing calls (the tests of ReleaseTest put their own) */
    static final Release.Act REAL = Release.act;

    public static final class FakeCluster {
        int lists, blanks, infos, subs, lanes;
        String lastInfo;
        public void updateTBTInfo(int t, int s, float d, float m, int e, int c, int sc, int b, int be) { infos++; lastInfo = t + "," + e + "," + be; }
        public void updateTPTurnListNew(byte[] f) { if (f.length == 2) blanks++; else lists++; }
        public void updateTBTSubInfo2C(int a, int b, int c, int d, int e, int f, int g, int h, int i) { subs++; }
        public void updateLaneInfo(byte[] f) { lanes++; }
    }

    /** Android Auto: GpmNaviTBTManager's HUD part (sendHudList, sendHudBlank) as the pack ships it */
    static final class FakeGpm {
        private int mDisplayType;
        private int mHudType = -1, mHudNext, mHudFresh;
        private String mHudRoad, mRoad;
        private FakeCluster mClusterService = new FakeCluster();
        int held, ownBlanks;

        /** the turn picture of an update (onNextTurn ... updateTBTInfo), its distance noted the way Near.aa notes it (-1: none) */
        void update(int type, String road, int meters) {
            mDisplayType = type;
            mRoad = road;
            if (meters >= 0) HudList.dist(meters);
            sendHudList();
        }

        private void sendHudList() {
            if (mClusterService == null || mDisplayType < 64) return;
            int t = mDisplayType;
            int next = mHudFresh != 0 ? mHudNext : 0;
            String road = mRoad == null ? "" : mRoad;
            if (!HudList.force() && mHudType == t && mHudNext == next && mHudRoad != null && mHudRoad.equals(road)) {
                held++;
                return;
            }
            mClusterService.updateTPTurnListNew(new byte[] { (byte) 0xF2, 1, (byte) t, (byte) next, 0, 0 });
            mHudType = t;
            mHudNext = next;
            mHudRoad = road;
        }

        private void clearHudExtras() {
            mClusterService.updateTBTSubInfo2C(0, 0, 0, 0, 0, 0, 0, 0, 0);
            mClusterService.updateLaneInfo(new byte[81]);
        }

        private void sendHudBlank() {
            ownBlanks++;
            clearHudExtras();
            mHudType = -1;
            mHudNext = 0;
            mHudFresh = 0;
            mHudRoad = null;
            byte[] b = { (byte) 0xF2, 0 };
            mClusterService.updateTPTurnListNew(b);
            mClusterService.updateTPTurnListNew(b);
        }
    }

    /** CarPlay: the DiPO update instance (e/u): its cluster Ak and sendHud's frame record */
    static final class FakeU {
        private FakeCluster Ak = new FakeCluster();
        private int mHudType = -1, mHudNext;
        private String mHudRoad;
        int held;

        void update(int type, String road, int meters) {
            if (meters >= 0) HudList.dist(meters);
            if (type < 64) return;
            String r = road == null ? "" : road;
            if (!HudList.force() && mHudType == type && mHudNext == 0 && mHudRoad != null && mHudRoad.equals(r)) {
                held++;
                return;
            }
            Ak.updateTPTurnListNew(new byte[] { (byte) 0xF2, 1, (byte) type, 0, 0, 0 });
            mHudType = type;
            mHudNext = 0;
            mHudRoad = r;
        }
    }

    static String flag = "";

    static void reset() {
        Trig.reset();
        Trig.env = new Trig.Env() {
            public int kmh() { return -1; }

            public String prop(String key) { return Release.P_RELHUD_ON.equals(key) ? flag : ""; }
        };
        LaneStale.forget();
        HudList.reset();
    }

    /**
     * 0.7.1 (b1d6fbe2): every Release clear, with hud_relhud on or off, stops the 0xF2 keepalive (HudList.blanked before the blank), so neither keepalive
     * (hud_f2ka: sendHud's force, the GPM unit tick's kaTick) brings the passed maneuver back. Shows a frame with the keepalive switch on, clears, and
     * gives "<kaTick before>/<kaTick after>" (1 = it would send the frame again, 0 = not).
     */
    static long clock;

    static String kaAcross(Runnable clear) {
        HudList.testReset();
        clock = 100000L;
        HudList.env = new HudList.Env() {
            public long now() { return clock; }

            public String prop(String key) { return HudList.PROP_KA.equals(key) ? "1" : ""; }
        };
        try {
            HudList.frame(new byte[] { (byte) 0xF2, 1, 67, 0, 0 });
            HudList.sent();
            clock += HudList.KA_MS + 1;
            String before = HudList.kaTick(67) != null ? "1" : "0";
            clear.run();
            clock += HudList.KA_MS + 1;
            return before + "/" + (HudList.kaTick(67) != null ? "1" : "0");
        } finally {
            HudList.env = null;
            HudList.testReset();
        }
    }

    static final Runnable CLEAR = new Runnable() {
        public void run() { REAL.clear(); }
    };

    /** the value expected with the switch on, or off (the clear of 0.7.1) */
    static Object w(boolean on, Object onV, Object offV) { return on ? onV : offV; }

    public static void main(String[] a) {
        run(false);
        run(true);
        // a value other than "1" is off
        flag = "true";
        reset();
        eq("relhud: only \"1\" is on", false, Release.relhud());
        flag = "";
        if (bad == 0) System.out.println("releasehud: all " + ok + " passed");
        else System.out.println("releasehud: " + bad + " FAILED, " + ok + " passed");
        if (bad != 0) System.exit(1);
    }

    static void run(boolean on) {
        flag = on ? "1" : "";
        String m = on ? "on " : "off ";
        // ---- Android Auto
        reset();
        FakeGpm g = new FakeGpm();
        Release.seen(g.mClusterService);
        Release.seenAa(g);
        g.update(67, "", 30);
        eq(m + "aa: the first frame goes out", 1, g.mClusterService.lists);
        g.update(67, "", 30);
        eq(m + "aa: the same frame again is held (the stock test, no new distance)", 1, g.held);
        eq(m + "aa: Release clears", true, REAL.clear());
        eq(m + "aa: the cluster gets the no-picture call", "8,0,-1", g.mClusterService.lastInfo);
        eq(m + "aa: the HUD part is the manager's own sendHudBlank (off: not called)", w(on, 1, 0), g.ownBlanks);
        eq(m + "aa: its two list blanks, the sub info and the lanes (off: one blank, no lanes)", w(on, "2/1/1", "1/1/0"), g.mClusterService.blanks + "/" + g.mClusterService.subs + "/" + g.mClusterService.lanes);
        g.update(67, "", 30);
        eq(m + "aa: after the clear the same picture and distance goes out again (off: held)", w(on, "2/1", "1/2"), g.mClusterService.lists + "/" + g.held);
        g.update(67, "", -1);
        eq(m + "aa: then a repeat without a new distance is held", w(on, "2/2", "1/3"), g.mClusterService.lists + "/" + g.held);
        REAL.clear();
        g.update(67, "", -1);
        eq(m + "aa: after a clear an update without a distance goes out again (off: held)", w(on, "3/2", "1/4"), g.mClusterService.lists + "/" + g.held);
        REAL.clear();
        g.update(67, "", 12);
        eq(m + "aa: after a clear a new distance goes out", w(on, 4, 2), g.mClusterService.lists);
        g.update(67, "", 30);
        eq(m + "aa: a clear stops the keepalive (HudList.blanked, b1d6fbe2)", "1/0", kaAcross(CLEAR));

        // no manager known (a build or an update without the 5b hook): the three calls as before, and the stock test then holds the same frame
        reset();
        Release.forget();
        g = new FakeGpm();
        FakeCluster c = g.mClusterService;
        Release.seen(c);
        g.update(70, "A", 50);
        REAL.clear();
        eq(m + "aa, no manager: the three calls (no-picture, one list blank, the sub info), no lanes", "8,0,-1 1/1/0", c.lastInfo + " " + c.blanks + "/" + c.subs + "/" + c.lanes);
        g.update(70, "A", 50);
        eq(m + "aa, no manager: the same frame is held after the clear (the case the manager fixes)", "1/1", c.lists + "/" + g.held);
        eq(m + "aa, no manager: a clear stops the keepalive", "1/0", kaAcross(CLEAR));

        // a manager without sendHudBlank: the three calls, and the fields it has are reset as sendHudBlank would
        reset();
        Release.forget();
        g = new FakeGpm();
        c = g.mClusterService;
        Release.seen(c);
        Release.seenAa(new Object());
        g.update(70, "A", 50);
        eq(m + "aa, a manager without the method: still cleared", true, REAL.clear());
        eq(m + "aa, a manager without the method: the three calls", "1/1", c.blanks + "/" + c.subs);
        eq(m + "aa, a manager without the method: the no-picture call once (audit D-07)", 1, c.infos);

        // ---- CarPlay
        reset();
        Release.forget();
        FakeU u = new FakeU();
        LaneStale.seen(u);
        u.update(67, "B", 200);
        u.update(67, "B", 200);
        eq(m + "cp: the same frame again is held", "1/1", u.Ak.lists + "/" + u.held);
        eq(m + "cp: Release clears", true, REAL.clear());
        eq(m + "cp: the three calls", "8,0,-1 1/1", u.Ak.lastInfo + " " + u.Ak.blanks + "/" + u.Ak.subs);
        eq(m + "cp: each once, the no-picture call too (audit D-07)", 1, u.Ak.infos);
        eq(m + "cp: the frame record as the stock sendHudBlank leaves it (off: untouched)", w(on, "-1/0/null", "67/0/B"), u.mHudType + "/" + u.mHudNext + "/" + u.mHudRoad);
        u.update(67, "B", 200);
        eq(m + "cp: after the clear the same picture and distance goes out again (off: held)", w(on, "2/1", "1/2"), u.Ak.lists + "/" + u.held);
        u.update(67, "B", 200);
        eq(m + "cp: a repeat after that is held", w(on, "2/2", "1/3"), u.Ak.lists + "/" + u.held);
        eq(m + "cp: a clear stops the keepalive", "1/0", kaAcross(CLEAR));

        // no cluster: not done, nothing thrown
        reset();
        Release.forget();
        eq(m + "no cluster: not done", false, REAL.clear());

        eq(m + "relhud: the switch as set", on, Release.relhud());
    }
}

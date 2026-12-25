package com.jmk.hud;

import com.tcc.iap2.Iap2NotiMsg;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * jmk-autoplay-hud 0.3.10: the far-maneuver hold (on by default) and the stale lane clear (CarPlay). java com.jmk.hud.LaneFarTest
 *  - the real 2026-11-30 22:19:24 sequence of our development car: route lane index 0 received, then a lane message of 8 lanes for maneuver 27 at 81 km/h: no lanes (0 lanes, held-far);
 *  - the CARCODE29 shape (idx 9, cur 0);
 *  - a Naver-style sequence where the lane index advances normally (idx = cur, idx = cur + 1, the first maneuver (1, 0)): every message gives its lanes as before;
 *  - an app that never sends the route lane index: lanes as before;
 *  - the switch lanehold.far = 0;
 *  - the stale clear: the current maneuver index moves past a lane picture and no lane message follows within 1 s: the all-zero 0xF1 frame goes to the cluster.
 */
public final class LaneFarTest {
    /** slot l with arbitrary values (wait, stale on, far on, cur, index floor, hold off, lead); SLH: the hold on */
    static final String SL = "1;800;1;1;0;4;0;1100", SLH = "1;800;1;1;0;4;1;1100", SL_NOFAR = "1;800;1;0;0;4;0;1100", SL_NOSTALE = "1;800;0;1;0;4;0;1100";
    static int ok, bad;
    static final HashMap<String, String> P = new HashMap<String, String>();
    static String log = "";

    static void check(String what, boolean good) {
        if (good) { ok++; } else { bad++; System.out.println("FAIL " + what); }
    }

    static byte[] i16(int id, int v) {
        return new byte[] { 0, 6, (byte) (id >> 8), (byte) id, (byte) (v >> 8), (byte) v };
    }

    static byte[] lane(int idx, int status, int angle) {
        byte[] a = i16(0, idx), b = { 0, 5, 0, 1, (byte) status }, c = i16(2, angle), d = i16(3, angle);
        byte[] r = new byte[a.length + b.length + c.length + d.length];
        System.arraycopy(a, 0, r, 0, a.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        System.arraycopy(c, 0, r, a.length + b.length, c.length);
        System.arraycopy(d, 0, r, a.length + b.length + c.length, d.length);
        return r;
    }

    /** a 0x5204: component, LaneGuidanceIndex idx, n lanes */
    static Iap2NotiMsg lanes(int idx, int n) {
        Iap2NotiMsg m = new Iap2NotiMsg();
        m.group = new Iap2NotiMsg.Iap2ObjGroup();
        m.group.items.add(new Iap2NotiMsg.Iap2ObjItem(0, 0xb, new byte[] { 0, 5 }));
        m.group.items.add(new Iap2NotiMsg.Iap2ObjItem(1, 0xb, new byte[] { (byte) (idx >> 8), (byte) idx }));
        for (int k = 0; k < n; k++) m.group.items.add(new Iap2NotiMsg.Iap2ObjItem(2, 0xb, lane(k, k == 2 ? 2 : 1, k % 2 == 0 ? 0 : 90)));
        return m;
    }

    /** a 0x5201 route update with the lane index (item 16) */
    static Iap2NotiMsg route(int laneIndex) {
        Iap2NotiMsg m = new Iap2NotiMsg();
        m.group = new Iap2NotiMsg.Iap2ObjGroup();
        Iap2NotiMsg.Iap2ObjItem it = new Iap2NotiMsg.Iap2ObjItem(16, 5, null);
        it.ints = new int[] { laneIndex };
        m.group.items.add(it);
        return m;
    }

    static int run(Object m) {
        PrintStream old = System.err;
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        System.setErr(new PrintStream(b));
        int r;
        try { r = RawLanes.decode(m); } finally { System.setErr(old); }
        log = b.toString();
        return r;
    }

    // ---- the cluster and the DiPO update instance of the stale clear
    public static final class FakeCluster {
        byte[] last;
        int calls;

        public void updateLaneInfo(byte[] b) { last = b; calls++; }
    }

    public static final class FakeU {
        private final FakeCluster Ak = new FakeCluster();
    }

    static final List<Runnable> queued = new ArrayList<Runnable>();

    static final java.util.HashMap<String, String> OWN = new java.util.HashMap<String, String>();

    /** CarPlay has drawn its turn (MainOwner: its receipt is the one in the property) */
    static void owner(boolean cp) {
        OWN.clear();
        MainOwner.env = new MainOwner.Env() {
            public String getProp(String key) { String v = OWN.get(key); return v == null ? "" : v; }
            public boolean setProp(String key, String value) { OWN.put(key, value); return true; }
            public long nowMs() { return 100000L; }
            public int pid() { return 4242; }
        };
        MainOwner.sink = new StringBuilder();
        MainOwner.resetForTest();
        if (cp) MainOwner.commitSent(MainOwner.ROLE_CP);
        phoneOff(false);
    }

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

    static void freshStale() {
        LaneStale.forget();
        owner(true);
        queued.clear();
        LaneStale.sink = new StringBuilder();
        LaneStale.sched = new LaneStale.Sched() { public void post(Runnable r, long ms) { queued.add(r); } };
        LaneStale.clock = 1000L;
    }

    static int count(String s, String k) { int n = 0, i = 0; while ((i = s.indexOf(k, i)) >= 0) { n++; i += k.length(); } return n; }

    public static void main(String[] a) {
        RawLanes.ownPropTest = "1";   // hud_cplanes: the older tests are what 0 (0.8.4) must still do; CpLaneLifeTest has the shipped state
        Vals.set(null, SL, null, null, null, null);
        Trig.env = new Trig.Env() {
            public int kmh() { return 81; }

            public String prop(String key) { String v = P.get(key); return v == null ? "" : v; }
        };
        Trig.sink = new StringBuilder();
        Trig.clock = 1000000L;

        // ---- the far-maneuver hold
        Trig.reset(); P.clear(); Vals.set(null, SL, null, null, null, null);
        RawLanes.cur(route(0), 1);
        int n = run(lanes(27, 8));
        check("the real 22:19:24 sequence: route lane index 0 received, 8 lanes of maneuver 27: held non-destructively (-1)", n == -1);
        check("  the log says held-far and 'held' for the raw line", log.contains("held-far") && log.contains("lanes=8 layout=a held"));
        n = run(lanes(9, 4));
        check("the CARCODE29 shape (9, 0): held non-destructively (-1)", n == -1 && log.contains("held-far"));
        n = run(lanes(4, 3));
        check("the slot's index floor with cur 0: held too (-1)", n == -1);
        n = run(lanes(3, 3));
        check("one under the slot's index floor with cur 0: drawn", n == 3);
        n = run(lanes(1, 3));
        check("(1, 0): the first maneuver's lanes are drawn (3)", n == 3 && !log.contains("held"));
        n = run(lanes(0, 3));
        check("(0, 0): drawn (3)", n == 3);
        // a Naver-style sequence where the index advances: byte-identical to 0.3.9 (the lanes are returned, nothing is held)
        Trig.reset();
        int[][] seq = { { 0, 1 }, { 1, 1 }, { 1, 2 }, { 2, 2 }, { 2, 3 }, { 3, 3 }, { 3, 4 }, { 11, 12 }, { 18, 19 }, { 26, 27 } };   // {cur, idx}
        boolean all = true;
        for (int[] s : seq) {
            RawLanes.cur(route(s[0]), 1);
            int r = run(lanes(s[1], 3 + s[0] % 3));
            if (r != 3 + s[0] % 3 || log.contains("held")) all = false;
        }
        check("a Naver-style sequence with cur advancing (idx = cur, idx = cur + 1, (1, 0)): every message returns its lanes, nothing is held", all);
        // an app that never sends the route lane index
        Trig.reset();
        n = run(lanes(9, 4));
        check("no route lane index ever received (cur -1): idx 9 is drawn as today (4)", n == 4 && log.contains("cur=-") && !log.contains("held"));
        n = run(lanes(27, 8));
        check("... and an 8-lane message too (8)", n == 8);
        // the switch
        Trig.reset(); Vals.set(null, SL_NOFAR, null, null, null, null);
        Trig.clock += 10000L;
        RawLanes.cur(route(0), 1);
        n = run(lanes(27, 8));
        check("lanehold.far = 0: the far rule is off, the lanes are drawn (8); the line still says would-hold", n == 8 && log.contains("would-hold"));
        P.clear(); Vals.set(null, SL, null, null, null, null); Trig.clock += 10000L;
        // a route that ended: the received index is forgotten, the safeguard applies again
        Trig.reset();
        RawLanes.cur(route(0), 1);
        Trig.curReset();
        n = run(lanes(9, 3));
        check("after the route ended (curReset): cur is unknown again, lanes are drawn (3)", n == 3);

        // ---- the stale clear
        Trig.reset(); P.clear(); Vals.set(null, SL, null, null, null, null); Trig.clock += 10000L;
        freshStale();
        FakeU u = new FakeU();
        LaneStale.seen(u);
        LaneStale.sent(5);
        LaneStale.maneuver(5);
        LaneStale.clock = 5000L;
        LaneStale.maneuver(6);
        check("a lane picture of maneuver 5 on the cluster, the current maneuver moves 5 -> 6: a check is scheduled", queued.size() == 1);
        LaneStale.clock = 6000L;
        queued.get(0).run();
        FakeCluster c = u.Ak;
        boolean zero = c.last != null && c.last.length == 81 && (c.last[0] & 255) == 0xf1;
        for (int k = 1; zero && k < 81; k++) if (c.last[k] != 0) zero = false;
        check("no lane message within the slot's wait: the all-zero 0xF1 frame (81 bytes) went to the cluster once", c.calls == 1 && zero);
        check("  the log line names the maneuvers", LaneStale.sink.toString().contains("cleared stale lanes of maneuver 5 (the current maneuver is 6"));
        queued.get(0).run();
        check("  a second run clears nothing more (the picture is gone)", c.calls == 1);

        freshStale(); u = new FakeU(); LaneStale.seen(u);
        LaneStale.sent(5); LaneStale.maneuver(5); LaneStale.clock = 5000L; LaneStale.maneuver(6);
        LaneStale.clock = 5500L; LaneStale.sent(6);   // a lane message came in the meantime
        LaneStale.clock = 6000L; queued.get(0).run();
        check("a lane picture sent within the second: nothing is cleared", u.Ak.calls == 0);

        // 0.3.13: the order of a Naver car (server capture, 2026-12-01): the lane message for the next maneuver arrives 0.1 s BEFORE the maneuver update; the picture just drawn must stay
        freshStale(); u = new FakeU(); LaneStale.seen(u);
        LaneStale.clock = 10000L; LaneStale.sent(1); LaneStale.maneuver(0);
        LaneStale.clock = 10100L; LaneStale.maneuver(12);
        LaneStale.clock = 11100L; if (!queued.isEmpty()) queued.get(0).run();
        check("lane sent 0.1 s before the maneuver update (the Naver order): the picture stays", u.Ak.calls == 0 && !LaneStale.sink.toString().contains("cleared stale"));
        // the five lanes of that drive, each followed by its maneuver update 0.1 s later: none is cleared
        freshStale(); u = new FakeU(); LaneStale.seen(u);
        int[] naverIdx = {0, 1, 2, 3, 4}, naverCur = {9, 12, 15, 18, 20};
        long tt = 100000L; LaneStale.maneuver(0);
        for (int i = 0; i < 5; i++) {
            LaneStale.clock = tt; LaneStale.sent(naverIdx[i]);
            LaneStale.clock = tt + 100L; LaneStale.maneuver(naverCur[i]);
            LaneStale.clock = tt + 1100L; for (Runnable r : new ArrayList<Runnable>(queued)) r.run(); queued.clear();
            tt += 20000L;
        }
        check("the five Naver lanes of the 2026-12-01 drive (lane, then the maneuver update 0.1 s later): none is cleared early", u.Ak.calls == 0);
        // the same moment but the lane older than the lead: still cleared (the old lane and no new lane for the new maneuver)
        freshStale(); u = new FakeU(); LaneStale.seen(u);
        LaneStale.clock = 1000L; LaneStale.sent(3); LaneStale.maneuver(3);
        LaneStale.clock = 2600L; LaneStale.maneuver(4);
        LaneStale.clock = 3600L; queued.get(0).run();
        check("a lane older than 1.5 s before the update, no new lane: still cleared", u.Ak.calls == 1);
        // a long-shown lane (the Kakao order: drawn 10 s before the passing): cleared 1 s after the index rose
        freshStale(); u = new FakeU(); LaneStale.seen(u);
        LaneStale.clock = 1000L; LaneStale.sent(0); LaneStale.maneuver(0);
        LaneStale.clock = 11000L; LaneStale.maneuver(3);
        LaneStale.clock = 12000L; queued.get(0).run();
        check("a lane shown 10 s before the passing (the Kakao order): cleared after the wait", u.Ak.calls == 1);
        // audit D-07: when the check comes, the cluster is not CarPlay's any more: Android Auto drew, CarPlay drew nothing yet, the HUD switch is off: its lanes stay, and ours are forgotten
        for (int k = 0; k < 3; k++) {
            freshStale(); u = new FakeU(); LaneStale.seen(u);
            LaneStale.clock = 1000L; LaneStale.sent(3); LaneStale.maneuver(3);
            LaneStale.clock = 11000L; LaneStale.maneuver(4);
            if (k == 0) OWN.put(MainOwner.PROP_MAIN, MainOwner.format(MainOwner.ROLE_AA, 4300, 1L, 100000L, true));
            if (k == 1) MainOwner.resetForTest();
            phoneOff(k == 2);
            LaneStale.clock = 12000L; queued.get(0).run();
            check("stale lanes, " + (k == 0 ? "Android Auto has the cluster" : k == 1 ? "nothing of CarPlay's is up" : "the HUD switch is off") + ": nothing cleared", u.Ak.calls == 0 && !LaneStale.laneShown());
            phoneOff(false);
        }
        // just inside and just outside the lead
        freshStale(); u = new FakeU(); LaneStale.seen(u);
        LaneStale.clock = 1000L; LaneStale.sent(3); LaneStale.maneuver(3);
        LaneStale.clock = 2100L; LaneStale.maneuver(4);
        LaneStale.clock = 3100L; queued.get(0).run();
        check("a lane exactly the slot's lead before the update: spared", u.Ak.calls == 0);
        freshStale(); u = new FakeU(); LaneStale.seen(u);
        LaneStale.clock = 1000L; LaneStale.sent(3); LaneStale.maneuver(3);
        LaneStale.clock = 2101L; LaneStale.maneuver(4);
        LaneStale.clock = 3101L; queued.get(0).run();
        check("a lane 1 ms older than the slot's lead: cleared", u.Ak.calls == 1);

        freshStale(); u = new FakeU(); LaneStale.seen(u);
        LaneStale.sent(7); LaneStale.maneuver(6); LaneStale.clock = 2000L; LaneStale.maneuver(7);
        check("the lanes are for the new current maneuver (7): kept, nothing scheduled", queued.size() == 0);
        LaneStale.maneuver(8);
        check("... and one more step (8) makes them stale: scheduled", queued.size() == 1);

        freshStale(); u = new FakeU(); LaneStale.seen(u);
        LaneStale.maneuver(5); LaneStale.clock = 2000L; LaneStale.maneuver(6);
        check("no lane picture on the cluster: nothing scheduled", queued.size() == 0);

        freshStale(); u = new FakeU(); LaneStale.seen(u);
        LaneStale.sent(5); LaneStale.maneuver(6); LaneStale.maneuver(5); LaneStale.maneuver(5);
        check("the first index seen, a lower index and the same index schedule nothing", queued.size() == 0);

        freshStale(); u = new FakeU(); LaneStale.seen(u); LaneStale.sent(5); LaneStale.maneuver(5);
        LaneStale.cleared(); LaneStale.maneuver(6);
        check("lanes cleared by a held message: nothing to clear later", queued.size() == 0);

        freshStale(); Vals.set(null, SL_NOSTALE, null, null, null, null); Trig.clock += 10000L;
        u = new FakeU(); LaneStale.seen(u); LaneStale.sent(5); LaneStale.maneuver(5); LaneStale.maneuver(6);
        check("lanestale.on = 0: nothing scheduled", queued.size() == 0);
        P.clear(); Vals.set(null, SL, null, null, null, null); Trig.clock += 10000L;

        freshStale();   // no DiPO update instance seen: a no-op with a log line, no exception
        LaneStale.sent(5); LaneStale.maneuver(5); LaneStale.clock = 5000L; LaneStale.maneuver(6);
        LaneStale.clock = 6000L; queued.get(0).run();
        check("no update instance (no cluster): no exception, the line says so", LaneStale.sink.toString().contains("no cluster"));

        freshStale();   // an object without the field
        LaneStale.seen(new Object()); LaneStale.sent(5); LaneStale.maneuver(5); LaneStale.clock = 5000L; LaneStale.maneuver(6);
        LaneStale.clock = 6000L; queued.get(0).run();
        check("an update object without the cluster field: no exception, the line says so", LaneStale.sink.toString().contains("no cluster"));
        System.out.println("lanefar: " + ok + " ok, " + bad + " bad");
        if (bad != 0) System.exit(1);
    }
}

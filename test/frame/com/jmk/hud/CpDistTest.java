package com.jmk.hud;

import com.tcc.iap2.Iap2NotiMsg;

import java.util.HashMap;

/**
 * jmk-autoplay-hud 0.6.9: CarPlay missing distance restoration (CpDist + RawLanes.cur + Near.cp)
 * and rounded total-distance residual turn release (3154 -> 3100 -> 3090).
 */
public final class CpDistTest {
    static int ok, bad;
    static final HashMap<String, String> P = new HashMap<String, String>();

    static void eq(String what, int want, int got) {
        if (want == got) ok++;
        else { bad++; System.out.println("FAIL  " + what + ": want " + want + ", got " + got); }
    }

    static void is(String what, boolean cond) {
        if (cond) ok++;
        else { bad++; System.out.println("FAIL  " + what); }
    }

    static Iap2NotiMsg msg5202(int idx, int type, int segDist) {
        Iap2NotiMsg m = new Iap2NotiMsg();
        m.group = new Iap2NotiMsg.Iap2ObjGroup();
        addInt(m.group, 1, idx);
        if (type >= 0) addInt(m.group, 3, type);
        if (segDist >= 0) addInt(m.group, 5, segDist);
        return m;
    }

    static Iap2NotiMsg msg5201(int state, int totalRem, int directDist, int curIdx) {
        Iap2NotiMsg m = new Iap2NotiMsg();
        m.group = new Iap2NotiMsg.Iap2ObjGroup();
        if (state != Integer.MIN_VALUE) addInt(m.group, 1, state);
        if (totalRem >= 0) addInt(m.group, 7, totalRem);
        if (directDist >= 0) addInt(m.group, 10, directDist);
        if (curIdx >= 0) addInt(m.group, 13, curIdx);
        return m;
    }

    static void addInt(Iap2NotiMsg.Iap2ObjGroup g, int id, int val) {
        Iap2NotiMsg.Iap2ObjItem it = new Iap2NotiMsg.Iap2ObjItem(id, 5, null);
        it.ints = new int[] { val };
        g.items.add(it);
    }

    static final class FakeC {
        int[] bd;
        FakeC(int idx) { this.bd = new int[] { idx }; }
    }

    static int[] facts(int type, int state) {
        return new int[] { type, 0, 0, 0, 0, state, -1 };
    }

    static void resetAll() {
        P.clear();
        CpDist.reset();
        CpDist.setPropSource(new CpDist.PropSource() {
            public String get(String key) { String v = P.get(key); return v == null ? "" : v; }
        });
        Trig.env = new Trig.Env() {
            public int kmh() { return 50; }
            public String prop(String k) { String v = P.get(k); return v == null ? "" : v; }
        };
        Near.clock = 10000L;
    }

    public static void main(String[] args) {
        resetAll();

        // 1. Basic bounded restoration from 0x5202 item 5 + 0x5201 item 7 decrease
        FakeC c = new FakeC(5);
        RawLanes.cur(msg5202(5, 2, 250), 2);
        RawLanes.cur(msg5201(1, 3400, -1, 5), 1);
        eq("initial missing item 10 restores bounded segDist 250", 250, Near.cp(c, facts(2, 1), -1));
        eq("currentMeters matches 250 for CpJunction", 250, CpDist.currentMeters(5));

        RawLanes.cur(msg5201(Integer.MIN_VALUE, 3320, -1, 5), 1);
        eq("totalRem decreases 3400 -> 3320 restores 170 m", 170, Near.cp(c, facts(2, 1), -1));
        eq("currentMeters matches 170", 170, CpDist.currentMeters(5));

        // 2. Total remaining distance increase immediately discards restoration and never resurrects
        RawLanes.cur(msg5201(Integer.MIN_VALUE, 3380, -1, 5), 1);
        eq("totalRem increase 3320 -> 3380 immediately discards (-1)", -1, Near.cp(c, facts(2, 1), -1));
        eq("currentMeters cleared after increase (-1)", -1, CpDist.currentMeters(5));
        RawLanes.cur(msg5201(Integer.MIN_VALUE, 3350, -1, 5), 1);
        eq("does NOT resurrect discarded maneuver on later 0x5201 (-1)", -1, Near.cp(c, facts(2, 1), -1));

        // 3. Segment exhaustion immediately discards (precise total distance)
        resetAll();
        c = new FakeC(6);
        RawLanes.cur(msg5202(6, 1, 80), 2);
        RawLanes.cur(msg5201(1, 2245, -1, 6), 1);
        eq("idx 6 starts at 80 m", 80, Near.cp(c, facts(1, 1), -1));
        RawLanes.cur(msg5201(Integer.MIN_VALUE, 2165, -1, 6), 1);
        eq("precise exhaustion (delta=80 >= 80) immediately discards (-1)", -1, Near.cp(c, facts(1, 1), -1));
        RawLanes.cur(msg5201(Integer.MIN_VALUE, 2150, -1, 6), 1);
        eq("exhausted maneuver stays discarded (-1)", -1, Near.cp(c, facts(1, 1), -1));

        // 4. Fresh direct item 10 arrival immediately discards restoration
        resetAll();
        c = new FakeC(7);
        RawLanes.cur(msg5202(7, 2, 200), 2);
        RawLanes.cur(msg5201(1, 5000, -1, 7), 1);
        eq("idx 7 restores 200 m", 200, Near.cp(c, facts(2, 1), -1));
        RawLanes.cur(msg5201(Integer.MIN_VALUE, 4960, 140, 7), 1);
        eq("direct item 10 (140 m) takes over immediately", 140, Near.cp(c, facts(2, 1), 140));
        eq("active restoration cleared on direct item 10 (-1)", -1, CpDist.currentMeters(7));

        // 5. Destination maneuver types (10, 12, 24, 25, 27) are never restored
        resetAll();
        int[] destTypes = { 10, 12, 24, 25, 27 };
        for (int i = 0; i < destTypes.length; i++) {
            int dt = destTypes[i];
            int idx = 10 + i;
            c = new FakeC(idx);
            RawLanes.cur(msg5202(idx, dt, 150), 2);
            RawLanes.cur(msg5201(1, 1000, -1, idx), 1);
            eq("destination type " + dt + " excluded (-1)", -1, Near.cp(c, facts(dt, 1), -1));
        }

        // 6. Rounded total-distance residual hold (3154 -> 3100) and immediate release on precise 3090
        resetAll();
        c = new FakeC(8);
        RawLanes.cur(msg5202(8, 2, 50), 2);
        RawLanes.cur(msg5201(1, 3154, -1, 8), 1);
        eq("rounded case: idx 8 starts at 50 m (total 3154)", 50, Near.cp(c, facts(2, 1), -1));
        RawLanes.cur(msg5201(Integer.MIN_VALUE, 3100, -1, 8), 1);
        eq("rounded case: 3154 -> 3100 holds residual turn (50 m)", 50, Near.cp(c, facts(2, 1), -1));
        is("rounded case: roundedHold flag is true at 3100", CpDist.isRoundedHold());
        RawLanes.cur(msg5201(Integer.MIN_VALUE, 3100, -1, 8), 1);
        eq("rounded case: repeated 3100 continues holding (50 m)", 50, Near.cp(c, facts(2, 1), -1));
        RawLanes.cur(msg5201(Integer.MIN_VALUE, 3090, -1, 8), 1);
        eq("rounded case: precise 3090 immediately releases residual turn (-1)", -1, Near.cp(c, facts(2, 1), -1));
        is("rounded case: roundedHold cleared after 3090", !CpDist.isRoundedHold());
        RawLanes.cur(msg5201(Integer.MIN_VALUE, 3080, -1, 8), 1);
        eq("rounded case: stays released at 3080 (-1)", -1, Near.cp(c, facts(2, 1), -1));

        // 7. Direct item 10 (25 m at 3154) followed by omitted item 10 at rounded 3100 -> held, then precise 3090 -> released
        resetAll();
        c = new FakeC(9);
        RawLanes.cur(msg5202(9, 1, 250), 2);
        RawLanes.cur(msg5201(1, 3154, 25, 9), 1);
        eq("direct->rounded: direct 25 m accepted", 25, Near.cp(c, facts(1, 1), 25));
        RawLanes.cur(msg5201(Integer.MIN_VALUE, 3100, -1, 9), 1);
        eq("direct->rounded: omitted item 10 at rounded 3100 holds bounded 25 m", 25, Near.cp(c, facts(1, 1), -1));
        is("direct->rounded: roundedHold active at 3100", CpDist.isRoundedHold());
        RawLanes.cur(msg5201(Integer.MIN_VALUE, 3090, -1, 9), 1);
        eq("direct->rounded: precise 3090 immediately releases residual turn (-1)", -1, Near.cp(c, facts(1, 1), -1));

        // 8. Rounded hold released on further 100 m drop (3154 -> 3100 -> 3000)
        resetAll();
        c = new FakeC(15);
        RawLanes.cur(msg5202(15, 2, 40), 2);
        RawLanes.cur(msg5201(1, 3154, -1, 15), 1);
        eq("rounded->3000: starts at 40", 40, Near.cp(c, facts(2, 1), -1));
        RawLanes.cur(msg5201(Integer.MIN_VALUE, 3100, -1, 15), 1);
        eq("rounded->3000: holds at 3100", 40, Near.cp(c, facts(2, 1), -1));
        RawLanes.cur(msg5201(Integer.MIN_VALUE, 3000, -1, 15), 1);
        eq("rounded->3000: drops to 3000 immediately releases (-1)", -1, Near.cp(c, facts(2, 1), -1));

        // 9. Kill switch persist.gen5w.hud.cpdist.off=1 disables restoration; state=0 resets
        resetAll();
        c = new FakeC(16);
        RawLanes.cur(msg5202(16, 2, 180), 2);
        RawLanes.cur(msg5201(1, 2500, -1, 16), 1);
        P.put(CpDist.PROP_OFF, "1");
        eq("kill switch cpdist.off=1 returns -1", -1, Near.cp(c, facts(2, 1), -1));
        P.remove(CpDist.PROP_OFF);
        eq("kill switch cleared restores 180", 180, Near.cp(c, facts(2, 1), -1));
        RawLanes.cur(msg5201(0, 2400, -1, 16), 1);
        eq("route state=0 clears cached segments (-1)", -1, Near.cp(c, facts(2, 1), -1));

        // 10. Review fix #6: direct item 10 with curIdx < 0 clears stale lastDirectIdx instead of pairing wrong index
        resetAll();
        c = new FakeC(3);
        RawLanes.cur(msg5202(3, 2, 450), 2);
        RawLanes.cur(msg5201(1, 2000, 450, 3), 1);
        RawLanes.cur(msg5201(Integer.MIN_VALUE, 1550, 50, -1), 1);   // omits item 13 (curIdx = -1)
        RawLanes.cur(msg5201(Integer.MIN_VALUE, 1540, -1, 3), 1);
        eq("review #6: omitted item 13 on direct update does NOT corrupt idx 3 with 50 m bound", 450, Near.cp(c, facts(2, 1), -1));

        // 11. Review fix #4 + Neon High #2: CpDist.resolve decrements & exhausts cleanly when format returns early before Near.cp
        resetAll();
        RawLanes.cur(msg5202(20, 22, 300), 2);
        RawLanes.cur(msg5201(1, 4000, -1, 20), 1);
        eq("review #4: resolve(20, 22) restores 300 m for CpJunction", 300, CpDist.resolve(20, 22));
        RawLanes.cur(msg5201(Integer.MIN_VALUE, 3800, -1, 20), 1);
        eq("neon #2: currentMeters invalidated when lastTotal changed (-1)", -1, CpDist.currentMeters(20));
        eq("neon #2: resolve(20, 22) decrements to 100 m", 100, CpDist.resolve(20, 22));
        RawLanes.cur(msg5201(Integer.MIN_VALUE, 3600, -1, 20), 1);
        eq("neon #2: resolve(20, 22) exhausts past exit (-1)", -1, CpDist.resolve(20, 22));

        // 12. Neon High #4: silent reroute reusing idx=0 clears stale lastDirectIdx
        resetAll();
        c = new FakeC(0);
        RawLanes.cur(msg5202(0, 2, 200), 2);
        RawLanes.cur(msg5201(1, 1000, 20, 0), 1);
        RawLanes.cur(msg5202(0, 2, 400), 2);   // silent reroute reuses idx=0 with new segDist=400
        RawLanes.cur(msg5201(1, 5000, -1, 0), 1);
        eq("neon #4: silent reroute idx=0 restores 400 m instead of false discard from old total 1000", 400, Near.cp(c, facts(2, 1), -1));

        System.out.println("cpdist: " + ok + " ok, " + bad + " bad");
        if (bad > 0) System.exit(1);
    }
}

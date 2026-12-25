package com.jmk.hud;

import com.tcc.iap2.Iap2NotiMsg;

import java.util.ArrayList;

/**
 * jmk-autoplay-hud 0.8.5 on the Mac JVM (test/jvm/run-jvm.sh runs it): CarPlay's lanes are up as long as the phone says (hud_cplanes, on as shipped): 0x5201 item 16 the set, item 18 shown.
 * The sequences are the field's (12-23): lane set numbers and the two items only. LaneHoldTest and LaneFarTest run with "1" (0.8.4).
 */
public final class CpLaneLifeTest {
    static int ok, bad;
    static final ArrayList<Runnable> Q = new ArrayList<Runnable>();

    static void eq(String what, Object want, Object got) {
        if (want == null ? got == null : want.equals(got)) ok++;
        else { bad++; System.out.println("FAIL  " + what + ": want " + want + ", got " + got); }
    }

    /** a 0x5201; -1 = the item is not in it */
    static void say(int state, int cur, int show) {
        Iap2NotiMsg m = new Iap2NotiMsg();
        m.group = new Iap2NotiMsg.Iap2ObjGroup();
        m.group.items.add(new Iap2NotiMsg.Iap2ObjItem(1, 1, new byte[] { (byte) state }));
        if (cur >= 0) m.group.items.add(new Iap2NotiMsg.Iap2ObjItem(16, 0xb, new byte[] { (byte) (cur >> 8), (byte) cur }));
        if (show >= 0) m.group.items.add(new Iap2NotiMsg.Iap2ObjItem(18, 0xb, new byte[] { (byte) show }));
        RawLanes.cur(m, 1);
    }

    /** a 0x5204: the set idx, one lane to the right, preferred */
    static int lanes(int idx) {
        byte[] lane = { 0, 6, 0, 0, 0, 0, 0, 5, 0, 1, 2, 0, 6, 0, 2, 0, 90, 0, 6, 0, 3, 0, 90 };
        Iap2NotiMsg m = new Iap2NotiMsg();
        m.group = new Iap2NotiMsg.Iap2ObjGroup();
        m.group.items.add(new Iap2NotiMsg.Iap2ObjItem(1, 0xb, new byte[] { (byte) (idx >> 8), (byte) idx }));
        m.group.items.add(new Iap2NotiMsg.Iap2ObjItem(2, 0xb, lane));
        return RawLanes.decode(m);
    }

    static String up() { return RawLanes.shownSet() + (LaneStale.laneShown() ? "" : " off"); }

    static void at(long t) { LaneStale.clock = RawLanes.clock = Trig.clock = t; }

    static void start(String off) {
        RawLanes.ownPropTest = off;
        at(100000L);
        say(0, -1, -1);
        LaneStale.reset();
        Q.clear();
    }

    public static void main(String[] a) {
        java.io.PrintStream err = System.err;
        LaneStale.sched = new LaneStale.Sched() { public void post(Runnable r, long ms) { Q.add(r); } };
        Trig.env = new Trig.Env() { public int kmh() { return 60; } public String prop(String k) { return ""; } };
        Trig.sink = new StringBuilder();
        Vals.set(null, "1;1000;1;1;0;2;1;1500", null, null, null, null);

        // 1. a set's life: it comes first, the phone's word brings it; the junction is passed: a message of index 0, then 16 = 0 / 18 = 0
        start("");
        eq("a set before the phone's word waits", -1, lanes(12));
        say(1, 12, 1);
        eq("  the word brings it", "12", up());
        eq("the same set again is drawn again", 1, lanes(12));
        LaneStale.maneuver(20);
        eq("passed: the message of index 0 is not drawn", -1, lanes(0));
        eq("  and nothing is taken away before the phone says so", "12", up());
        say(1, 0, 0);
        eq("  16 = 0, 18 = 0: the lanes go at once, the maneuver is the same as before", "-1 off", up());
        eq("  index 0 again while 18 is 0: not drawn", -1, lanes(0));
        eq("  the next set before its word: not drawn", -1, lanes(13));
        say(1, 13, 1);
        eq("  with its word: up", "13", up());

        // 2. the maneuver number has nothing to do with the set's number
        at(110000L);
        LaneStale.maneuver(21);
        LaneStale.maneuver(40);
        at(140000L);
        for (Runnable r : new ArrayList<Runnable>(Q)) r.run();
        eq("the maneuver moves on far past the set's number: the lanes the phone shows stay", "13", up());

        // 3. the word first, the set later: the old one goes, the new one comes
        say(1, 14, 1);
        eq("the phone is at another set whose lanes are not here yet: the old one goes", "-1 off", up());
        eq("  its message is drawn when it comes", 1, lanes(14));
        // only 18 goes off, then on again: the kept picture is not made up, the phone sends the set again
        say(1, -1, 0);
        eq("18 = 0 alone: gone", "-1 off", up());
        lanes(14);
        say(1, -1, 1);
        eq("18 = 1 again: the set that came meanwhile", "14", up());

        // 4. a new route counts the sets from the start again: an old set of the same number is not brought back
        lanes(2);
        say(1, 15, 1);
        lanes(15);
        say(1, 2, 1);
        eq("back to a lower number: a set kept from before the phone's last word is of the old route", "-1 off", up());
        eq("  the new route's own is drawn", 1, lanes(2));
        // a new route that begins after "none" may count to the same number as a set kept from the old one (Gemini L2)
        say(1, 5, 1);
        lanes(5);
        eq("a set ahead is kept", -1, lanes(6));
        say(1, 0, 0);
        say(1, 6, 1);
        eq("  \"none\" ends it: the new route's 6 is not the old one's", "-1 off", up());
        eq("  the new route's own is drawn", 1, lanes(6));
        // 5. the route is over
        say(0, -1, -1);
        eq("the route is not active: gone", "-1 off", up());

        // 6. a phone that never says either item: drawn as they come, gone with the maneuver they came under
        start("");
        eq("nothing said yet: waits for the first route update", -1, lanes(3));
        say(1, -1, -1);
        eq("  the update without the items brings it", true, LaneStale.laneShown());
        LaneStale.maneuver(7);
        at(110000L);
        LaneStale.maneuver(8);   // (a set that came with the change itself, within the lead, would be the new maneuver's)
        at(170000L);
        for (Runnable r : new ArrayList<Runnable>(Q)) r.run();
        eq("  the next maneuver takes it away", false, LaneStale.laneShown());

        // 7. off: 0.8.4, the passed junction's lanes stay
        start("1");
        say(1, 12, 1);
        lanes(12);
        LaneStale.maneuver(20);
        lanes(0);
        say(1, 0, 0);
        eq("hud_cplanes=0: the lanes stay up, as 0.8.4", true, LaneStale.laneShown());
        eq(RawLanes.P_OWN_OFF + " fits KitKat", true, RawLanes.P_OWN_OFF.length() <= 31);
        System.setErr(err);
        System.out.println("cplanelife: " + ok + " ok, " + bad + " bad");
    }
}

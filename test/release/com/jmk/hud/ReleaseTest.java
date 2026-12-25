package com.jmk.hud;

import java.util.HashMap;

/**
 * jmk-autoplay-hud 0.3.12 / 0.3.17: the passed-maneuver rule (Release) on the JVM, against arbitrary values of slot r (the near limit, the margin, the longest tick, the switch): every case
 * is relative to what the slot says. Switch off writes "EVT release rel=would" and clears nothing; on writes rel=done and makes the clearing calls once; no slot: the rule does not run.
 *   java com.jmk.hud.ReleaseTest
 */
public final class ReleaseTest {
    static int ok, bad;

    static void check(String what, boolean good) {
        if (good) { ok++; } else { bad++; System.out.println("FAIL " + what); }
    }

    /** slot r: arbitrary near limit, margin, longest tick (ms); the first number after the format is the switch */
    static final int NEAR = 25, MARGIN = 17, MAXDT = 2400;
    static final String R_OFF = "1;0;25;17;2400", R_ON = "1;1;25;17;2400";
    static int kmh, clears;
    static boolean laneOn, clearOk = true;
    static int laneClears;


    /** audit D-07: MainOwner as the car has it (on), or bypassed (off: persist.gen5w.hud.owner.off=1, every clear allowed) */
    static final java.util.HashMap<String, String> OWN = new java.util.HashMap<String, String>();

    static void owner(boolean on) {
        OWN.clear();
        if (!on) OWN.put(MainOwner.PROP_OFF, "1");
        MainOwner.env = new MainOwner.Env() {
            public String getProp(String key) { String v = OWN.get(key); return v == null ? "" : v; }
            public boolean setProp(String key, String value) { OWN.put(key, value); return true; }
            public long nowMs() { return 100000L; }
            public int pid() { return 4242; }
        };
        MainOwner.sink = new StringBuilder();
        MainOwner.resetForTest();
    }

    static void setup(String r) {
        owner(false);
        Trig.reset();
        Release.forget();
        Release.noTicker = true;
        Release.sink = new StringBuilder();
        Trig.sink = new StringBuilder();
        Vals.set(null, null, r, null, null, null);
        kmh = -1;
        clears = 0;
        laneOn = false;
        laneClears = 0;
        clearOk = true;
        Trig.env = new Trig.Env() {
            public int kmh() { return kmh; }

            public String prop(String key) { return ""; }
        };
        Release.act = new Release.Act() {
            public boolean clear() { clears++; return clearOk; }

            public boolean laneShown() { return laneOn; }

            public boolean clearLane() { laneClears++; return true; }
        };
        Trig.clock = 1000000L;
    }

    static void at(long ms) { Trig.clock = ms; }

    static void ticks(int from, int to) { for (int s = from; s <= to; s++) { at(1000000L + s * 1000L); Release.tick(); } }

    static int count(String s, String w) {
        int n = 0, i = 0;
        while ((i = s.indexOf(w, i)) >= 0) { n++; i += w.length(); }
        return n;
    }

    public static void main(String[] args) {
        int small = NEAR / 2;                    // a distance well inside the near limit
        // the rule: the distance in the near limit, the car travelled it plus the margin, no new update
        setup(R_ON);
        kmh = 36;                                // 10 m/s
        Trig.update("aa", "left", small, 1, -1, 0);
        int need = (small + MARGIN + 9) / 10;    // seconds at 10 m/s
        ticks(1, need - 1);
        check("not yet travelled the distance plus the margin: nothing", clears == 0);
        ticks(need, need);
        check("travelled the distance plus the margin: released once", clears == 1);
        ticks(need + 1, need + 3);
        check("released once per distance", clears == 1);
        Trig.update("aa", "left", small, 1, -1, 0);
        ticks(need + 4, need + 6);
        check("the same distance again is not a new distance: still once", clears == 1);
        Trig.update("aa", "right", NEAR + 5, 2, -1, 0);
        ticks(need + 7, need + 30);
        check("a distance over the near limit is never released", clears == 1);
        Trig.update("aa", "left", small - 3, 3, -1, 0);
        ticks(need + 31, need + 40);
        check("a new small distance after a new maneuver is released again", clears == 2);
        check("done lines, each with the distance and the speed", count(Release.sink.toString(), "EVT release rel=done proj=aa m=" + small + " kmh=36 seq=") == 1 && count(Release.sink.toString(), "rel=done proj=aa m=" + (small - 3)) == 1);

        // the edges of the near limit
        setup(R_ON);
        kmh = 72;
        Trig.update("aa", "left", NEAR, 1, -1, 0);
        ticks(1, 4);
        check("a distance exactly at the near limit counts", clears == 1);
        setup(R_ON);
        kmh = 72;
        Trig.update("aa", "left", NEAR + 1, 1, -1, 0);
        ticks(1, 6);
        check("one over the near limit does not", clears == 0);

        // the longest tick: a stall of the ticker is not travel
        setup(R_ON);
        kmh = 36;
        Trig.update("aa", "left", small, 1, -1, 0);
        at(1000000L + 20000L); Release.tick();      // one tick 20 s after the start: only the longest tick counts
        check("a ticker that stalled travels only the slot's longest tick", clears == 0);

        // speed and end
        setup(R_ON);
        kmh = 0;
        Trig.update("cp", "left", small, 1, 4, 0);
        ticks(1, 60);
        check("speed 0: nothing travelled, no release", clears == 0);
        kmh = -1;
        ticks(61, 120);
        check("no speed reading counts as not moving", clears == 0);
        setup(R_ON);
        kmh = 72;
        Trig.update("aa", "left", small, 1, -1, 0);
        ticks(1, 1);
        Trig.ended();
        ticks(2, 10);
        check("the guidance ended: nothing", clears == 0);
        // 0.6.4: the ticker stops by itself after the guidance ended and a new guidance starts it again (the loop's own check, keepTicking)
        setup(R_ON);
        Trig.update("aa", "left", small, 1, -1, 0);
        check("ticker: a live guidance keeps it going", Release.keepTicking());
        Trig.ended();
        check("ticker: after the end it stops and forgets itself", !Release.keepTicking() && !Release.tickerOn());
        Trig.update("aa", "left", small, 1, -1, 0);
        check("ticker: the next guidance goes on again", Release.keepTicking());

        // the switch and the calls
        setup(R_OFF);
        kmh = 72;
        Trig.update("aa", "left", small, 1, -1, 0);
        ticks(1, 5);
        check("switch off: would, with the distance and the speed, once, nothing cleared", clears == 0 && count(Release.sink.toString(), "EVT release rel=would proj=aa m=" + small + " kmh=72 seq=") == 1);
        setup(R_ON);
        clearOk = false;
        kmh = 72;
        Trig.update("aa", "left", small, 1, -1, 0);
        ticks(1, 5);
        check("switch on but the cluster cannot be cleared: no done, no would, one failure line", clears == 1 && Release.sink.indexOf("EVT release") < 0 && count(Release.sink.toString(), "could not be cleared") == 1);
        setup(R_ON);
        Release.act = new Release.Act() { public boolean clear() { throw new RuntimeException("boom"); } public boolean laneShown() { return false; } public boolean clearLane() { return false; } };
        kmh = 72;
        Trig.update("aa", "left", small, 1, -1, 0);
        ticks(1, 5);
        check("a throwing call never escapes the ticker", true);

        // no slot: the rule does not run, nothing is written
        setup(null);
        kmh = 72;
        Trig.update("aa", "left", small, 1, -1, 0);
        ticks(1, 10);
        check("no slot r: no clear and no line", clears == 0 && Release.sink.indexOf("EVT release") < 0);
        String[] badR = { "", "2;1;25;17;2400", "1;1;25;17", "1;2;25;17;2400", "1;1;25;17;0", "1;1;x;17;2400", "1;1;25;-1;2400", "1;1;25;17;2400;1" };
        boolean allOff = true;
        for (int i = 0; i < badR.length; i++) { Vals.set(null, null, badR[i], null, null, null); if (Vals.r() != null) { allOff = false; System.out.println("not off: " + badR[i]); } }
        check("a slot r that is empty, of another format, short, long, with a switch over 1, no longest tick or a field that is not a number: not there", allOff);

        // the lane picture of CarPlay goes with it
        setup(R_OFF);
        laneOn = true;
        kmh = 72;
        Trig.update("cp", "left", small, 1, 3, 0);
        ticks(1, 5);
        check("lane, switch off, CarPlay with a lane picture shown: would with lane=1, nothing cleared", clears == 0 && laneClears == 0 && count(Release.sink.toString(), "EVT release rel=would proj=cp m=" + small + " kmh=72 lane=1 seq=") == 1);
        setup(R_ON);
        laneOn = true;
        kmh = 72;
        Trig.update("cp", "left", small, 1, 3, 0);
        ticks(1, 5);
        check("lane, switch on, CarPlay with a lane picture shown: done with lane=1, the lane cleared once", clears == 1 && laneClears == 1 && count(Release.sink.toString(), "EVT release rel=done proj=cp m=" + small + " kmh=72 lane=1 seq=") == 1);
        setup(R_ON);
        kmh = 72;
        Trig.update("cp", "left", small, 1, 3, 0);
        ticks(1, 5);
        check("lane, switch on, no lane picture: no lane key, no lane call", clears == 1 && laneClears == 0 && Release.sink.indexOf("lane=") < 0);
        setup(R_ON);
        laneOn = true;
        kmh = 72;
        Trig.update("aa", "left", small, 1, -1, 0);
        ticks(1, 5);
        check("lane, Android Auto: the CarPlay lane picture is not touched", clears == 1 && laneClears == 0 && Release.sink.indexOf("lane=") < 0);
        setup(R_ON);
        laneOn = true;
        clearOk = false;
        kmh = 72;
        Trig.update("cp", "left", small, 1, 3, 0);
        ticks(1, 5);
        check("lane, the cluster cannot be cleared: the lane is not cleared either", laneClears == 0);

        // 0.6.9 sleep-mode idle-stop guard: stationary/no-update for IDLE_STOP_MS (3 min) stops JMKRelease cleanly
        setup(R_ON);
        kmh = 0;
        Trig.update("cp", "left", small, 1, 4, 0);
        at(1000000L + Release.IDLE_STOP_MS - 1000L);
        Release.tick();
        check("idle-stop: 1 s before IDLE_STOP_MS while stationary stays live", Release.keepTicking());
        at(1000000L + Release.IDLE_STOP_MS);
        Release.tick();
        check("idle-stop: at IDLE_STOP_MS while stationary (kmh=0) stops cleanly (tickerOn=false)", !Release.keepTicking() && !Release.tickerOn() && clears == 0);
        Trig.update("cp", "left", small, 1, 4, 0);
        check("idle-stop: subsequent update() re-arms cleanly", Release.keepTicking());
        // heartbeat update (same distance, changed=false) refreshes idle deadline
        at(1000000L + Release.IDLE_STOP_MS + 100000L);
        Trig.update("cp", "left", small, 1, 4, 0);
        at(1000000L + Release.IDLE_STOP_MS + 100000L + Release.IDLE_STOP_MS - 1000L);
        Release.tick();
        check("idle-stop: repeated same-distance update refreshes idle deadline", Release.keepTicking());
        // far distance / no slot r also stops at IDLE_STOP_MS without leaking forever
        setup(null);
        Trig.update("aa", "left", NEAR + 50, 1, -1, 0);
        at(1000000L + Release.IDLE_STOP_MS);
        Release.tick();
        check("idle-stop: stops cleanly at IDLE_STOP_MS even with no slot r / far distance", !Release.keepTicking() && !Release.tickerOn());

        // review 12-16 #2b: the phone side is off (PhoneGate: the HUD switch, or the stock navigation wins): the speed rule clears nothing, writes no EVT, one line
        setup(R_ON);
        phoneOff(true);
        kmh = 36;
        Trig.update("aa", "left", small, 1, -1, 0);
        ticks(1, need + 3);
        check("phone side off: the speed rule clears nothing and writes no EVT release", clears == 0 && Release.sink.indexOf("EVT release") < 0);
        check("phone side off: one line says why", count(Release.sink.toString(), "Release: the phone side is off (PhoneGate): no clear") == 1);
        phoneOff(false);
        setup(R_ON);
        kmh = 36;
        Trig.update("aa", "left", small, 1, -1, 0);
        ticks(1, need);
        check("phone side on again: released once as before", clears == 1);

        // audit D-07: the cluster is another owner's: nothing cleared, one line; ours: as before. Both rules' projections
        for (String pj : new String[] { "aa", "cp" }) {
            int role = "cp".equals(pj) ? MainOwner.ROLE_CP : MainOwner.ROLE_AA, other = "cp".equals(pj) ? MainOwner.ROLE_AA : MainOwner.ROLE_CP;
            for (int k = 0; k < 3; k++) {
                setup(R_ON);
                owner(true);
                if (k < 2) MainOwner.commitSent(role);
                if (k == 1) OWN.put(MainOwner.PROP_MAIN, MainOwner.format(other, 4300, 1L, 100000L, true));
                kmh = 36;
                laneOn = true;
                Trig.update(pj, "left", small, 1, -1, 0);
                ticks(1, need + 3);
                check(pj + (k == 0 ? ": our picture is up: released once" : k == 1 ? ": the other side has it: nothing cleared, no EVT, no lanes" : ": we drew nothing: nothing cleared"),
                    k == 0 ? clears == 1 : clears == 0 && laneClears == 0 && Release.sink.indexOf("EVT release") < 0
                        && count(Release.sink.toString(), "Release: the cluster is not this side's (MainOwner): no clear") == 1);
            }
        }

        System.out.println("release: " + ok + " ok, " + bad_() + " bad");
        if (bad != 0) System.exit(1);
    }

    static int bad_() { return bad; }

    /** review 12-16 #2b: PhoneGate with the HUD switch off (persist.gen5w.hud.user.off=1) or on */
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

}

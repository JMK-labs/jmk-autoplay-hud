package com.jmk.hud;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Random;

/**
 * next batch (PROCESS-FLOWS 6y.7, server value hud_slhold): the stock lanes stay until the phone's turn is passed. A made-up drive: the stock's frames go through keep and gate as
 * the two hunks do, what gate returns is on the screen, what the port sends is on the screen; time and the queued check are the test's own.
 */
public final class StockHoldTest {
    static int ok, bad;

    static void eq(String w, Object want, Object got) {
        if (String.valueOf(want).equals(String.valueOf(got))) ok++;
        else { bad++; System.out.println("FAIL " + w + ": want " + want + " got " + got); }
    }

    /** a cluster with the stock's call */
    public static final class Cluster {
        final List<byte[]> got = new ArrayList<byte[]>();
        public synchronized void updateLaneInfo(byte[] f) { got.add(f); }
        synchronized int size() { return got.size(); }
    }

    /** GPM's manager as SlanesNext reads it */
    static final class Mgr { int mEvent, mTurnSide, mDisplayType; }

    static class Sim implements StockLanes.Env, StockHold.Port, SlanesNext.Env {
        final HashMap<String, String> p = new HashMap<String, String>();
        final List<String> log = new ArrayList<String>();
        long now = 100000L;
        int role = MainOwner.ROLE_AA, bt = 67, bd = 200, ev = 4, sd = 2, n, kmh = -1;
        long laneAge = Long.MAX_VALUE;
        boolean guide = true, thread = true, boom, boomOnce, noCall;
        Runnable task;
        long at;
        int posts, sends, removed;
        byte[] screen;
        Runnable during;   // what happens while our call is out
        final Object cluster = new Object();

        Sim(String hold) {
            p.put(StockLanes.PROP_ON, "1");
            p.put(StockLanes.PROP_REC, "1");
            if (hold != null) p.put(StockHold.PROP, hold);
            StockLanes.reset(this);
            StockHold.reset(this);
            SlanesNext.reset(this);
        }

        // GPM's side: the real SlanesNext, told what the phone says
        boolean silent;   // the phone sends nothing
        final Mgr mgr = new Mgr();
        public String get(String k) { return getProp(k); }
        public void set(String k, String v) { p.put(k, v); }
        public int field(Object m, String name, int i) throws Exception { java.lang.reflect.Field f = Mgr.class.getDeclaredField(name); f.setAccessible(true); return f.getInt(m); }
        void tell() {
            if (silent || !guide || role != MainOwner.ROLE_AA) return;
            mgr.mEvent = ev;
            mgr.mTurnSide = sd;
            mgr.mDisplayType = bt;
            p.put(SlanesNext.KEY_HINT, "1;1;1;0;0;" + bt + ";" + bd + ";0;0;-1;0;1");
            SlanesNext.cur(mgr);
        }

        public String getProp(String k) {
            String v = p.get(k);
            if (v != null) return v;
            if (k.equals(StockLanes.PROP_PAINT_OFF)) return paintOff;
            if (k.equals(StockHold.PROP_TURN_OFF)) return turnHoldOffDefault;
            return "";
        }
        public int role() { return role; }
        public StockLanes.Hint phone() { return guide ? new StockLanes.Hint("aa", n, laneAge, bt, bd) : null; }
        public long[] cur() { return new long[] { ev, sd, bt, 0 }; }
        public int curKmh() { return -1; }
        long[] next;
        public long[] next() { return next; }
        public long nowMs() { return now; }
        public void log(String l) { log.add(l); }

        public boolean ready() { return thread; }
        public boolean post(Runnable r, long ms) {
            if (task != null) { bad++; System.out.println("FAIL two checks queued"); }
            task = r;
            at = now + ms;
            posts++;
            return true;
        }
        public void remove(Runnable r) { if (task == r) task = null; removed++; }
        public boolean canSend(Object c) { return !noCall; }
        public int speedKmh() { return kmh; }
        public void send(Object c, byte[] f) throws Throwable {
            sends++;
            if (during != null) { Runnable d = during; during = null; d.run(); }
            if (boom || boomOnce) { boomOnce = false; throw new RuntimeException("dead object"); }
            screen = f;
        }

        /** the stock sends a frame; its array is used again right after */
        byte[] stock(byte[] f) { return stock(f, null, true); }
        byte[] stock(byte[] f, byte[] gated, boolean proj) {
            tell();
            byte[] a = f.clone();
            StockLanes.keep(a);
            byte[] r = copy(StockLanes.gate(cluster, gated, proj));   // the stock sends it before it uses the array again
            if (r != null) screen = r;
            Arrays.fill(a, (byte) 0x77);
            return r;
        }
        void go(long ms) {   // time passes, the phone tells its guidance every half second, the queued check runs when due
            tell();
            long end = now + ms;
            while (true) {
                long next = Math.min(end, now + 500);
                if (task != null && at <= next) next = Math.max(now, at);
                now = next;
                tell();
                if (task != null && at <= now) {
                    Runnable r = task;
                    task = null;
                    r.run();
                } else if (now >= end) break;
            }
        }
        void turn(int bt, int ev, int sd, int bd) { this.bt = bt; this.ev = ev; this.sd = sd; this.bd = bd; }
        String hold() { String l = "-"; for (String s : log) if (s.startsWith("SLanes: hold end=")) l = s.substring(17); return l; }
        int holds() { int c = 0; for (String s : log) if (s.startsWith("SLanes: hold end=")) c++; return c; }
    }

    static byte[] pic(int... ids) {
        byte[] f = new byte[81];
        f[0] = (byte) 0xf1;
        f[1] = (byte) ids.length;
        for (int k = 0; k < ids.length; k++) { f[3 + k] = 1; f[19 + 3 * k] = (byte) ids[k]; }
        return f;
    }

    static final byte[] A = pic(7, 1, 1, 3), B = pic(1, 1, 3), C = pic(7, 7, 1), CLEAR = pic();

    /** what is on the screen: the lanes' arrow ids and colours */
    static String on(byte[] s) {
        if (s == null) return "nothing";
        StringBuilder b = new StringBuilder();
        for (int k = 0; k < s[1]; k++) b.append(s[19 + 3 * k]).append(s[3 + k] == 2 ? "*" : s[3 + k] == 1 ? "" : "?").append(' ');
        return b.length() == 0 ? "clear" : b.toString().trim();
    }

    /** a drive to 18 m before the turn with picture A up */
    static Sim near(String hold) {
        Sim s = new Sim(hold);
        s.stock(A);
        s.go(5000);
        s.bd = 18;
        return s;
    }

    /** as Sim, with as many queued looks as a car's thread takes: the hold's own and, 0.8.5, the one for the turn */
    static final class Sim2 extends Sim {
        final List<Object[]> q = new ArrayList<Object[]>();
        long told;
        Sim2(String hold) { super(hold); }
        public boolean post(Runnable r, long ms) { posts++; q.add(new Object[] { now + ms, r }); return true; }
        public void remove(Runnable r) { for (int i = q.size() - 1; i >= 0; i--) if (q.get(i)[1] == r) q.remove(i); }
        void go(long ms) {
            for (long end = now + ms; now < end; ) {
                now += Math.min(100, end - now);
                if (now - told >= 500) { told = now; tell(); }
                for (int i = 0; i < q.size(); i++) if ((Long) q.get(i)[0] <= now) { Runnable r = (Runnable) q.remove(i)[1]; r.run(); i = -1; }
            }
        }
        /** the stock's picture as the car gets it: its distance first, 5 ms before it */
        byte[] pic(byte[] f, int section) { StockLanes.remain(0x17e6, new int[] { section, 0, 0, 0 }); now += 5; return stock(f); }
        /** the phone drives on: this turn until it is passed, then the next */
        void pass(int bt, int ev, int sd, int bd) { while (this.bd > 12) { this.bd -= 10; go(500); } turn(bt, ev, sd, bd); go(1500); }
        String again() { String l = "-"; for (String s : log) if (s.startsWith("SLanes: again ")) l = s.substring(14); return l; }
    }

    /** 0.8.5, hud_slpaint as shipped: a picture is of its own junction */
    static void again() {
        paintOff = "";
        byte[] two = pic(1, 3, 3), left = pic(7, 7, 1);
        for (String v2 : new String[] { "", "1" }) {
            String w = v2.length() == 0 ? "v1: " : "v2: ";
            // a right turn in 40 m, the stock tells the lanes of the junction 250 m behind it
            Sim2 s = new Sim2("50;5");
            s.p.put(LaneEngineV2.PROP_ON, v2);
            s.turn(67, 4, 2, 40);
            eq(w + "lanes of a junction behind the turn: white", "7 7 1", on(s.pic(left, 290)));
            s.pass(70, 4, 1, 250);
            eq(w + "  the turn is passed: the same picture, blue for the next one (left)", "7* 7* 1", on(s.screen));
            eq(w + "  one call of ours", 1, s.sends);
            eq(w + "  the line", "passed m=40->10 lanes=290 now=250", s.again());
            s.go(20000);
            eq(w + "  not again", 1, s.sends);
            s.stock(CLEAR);
            s.go(2000);
            eq(w + "  the picture is gone: nothing queued", 0, s.q.size());

            // the passed junction's own picture is left to the stock
            s = new Sim2("50;5");
            s.p.put(LaneEngineV2.PROP_ON, v2);
            s.turn(67, 4, 2, 290);
            eq(w + "the turn's own lanes", "1 3* 3*", on(s.pic(two, 290)));
            s.pass(70, 4, 1, 700);
            eq(w + "  passed: no call of ours", "1 3* 3* 0 -", on(s.screen) + " " + s.sends + " " + s.again());
            eq(w + "  and nothing queued any more", 0, s.q.size());

            // the same distance in the message, unknown: no colour of a turn that is over
            s = new Sim2("50;5");
            s.p.put(LaneEngineV2.PROP_ON, v2);
            s.turn(67, 4, 2, 60);
            eq(w + "no distance of the lanes known: by the turn's metres, as before", "1 3* 3*", on(s.stock(two)));
            s.pass(70, 4, 1, 700);
            eq(w + "  passed: white", "1 3 3", on(s.screen));

            // the phone's lanes, CarPlay, the guidance over: we do not touch the slot
            s = new Sim2("50;5");
            s.p.put(LaneEngineV2.PROP_ON, v2);
            s.turn(67, 4, 2, 40);
            s.pic(left, 290);
            s.role = MainOwner.ROLE_CP;
            s.go(1000);
            eq(w + "CarPlay has the slot: no look any more", "0 0", s.sends + " " + s.q.size());

            // a new section farther away than the last one: its distance is this picture's
            s = new Sim2("50;5");
            s.p.put(LaneEngineV2.PROP_ON, v2);
            s.turn(67, 4, 2, 300);
            s.pic(two, 60);
            eq(w + "a rise 60 -> 290 m is used at once: the turn's own junction", "1 3* 3*", on(s.pic(two, 290)));

            // off
            paintOff = "1";
            s = new Sim2("50;5");
            s.p.put(LaneEngineV2.PROP_ON, v2);
            s.turn(67, 4, 2, 40);
            s.pic(left, 290);
            s.pass(70, 4, 1, 250);
            eq(w + "hud_slpaint=0: no call, nothing queued", "0 0", s.sends + " " + s.q.size());
            paintOff = "";
        }
        // a call that throws: no second one, the stock's next frame passes
        Sim2 s = new Sim2("50;5");
        s.turn(67, 4, 2, 40);
        s.pic(left, 290);
        s.boom = true;
        s.pass(70, 4, 1, 250);
        s.boom = false;
        s.go(5000);
        eq("our call throws: once, then never", "1 0 dead", s.sends + " " + s.q.size() + " " + StockHold.state().replace("idle", ""));
        eq("  the stock's clear passes", "clear", on(s.stock(CLEAR)));
        // a stock frame while our call is out goes after it
        final Sim2 t = new Sim2("50;5");
        t.turn(67, 4, 2, 40);
        t.pic(left, 290);
        t.during = new Runnable() { public void run() { t.stock(CLEAR); } };
        t.pass(70, 4, 1, 250);
        eq("the stock clears while our call is out: the clear is last", "clear", on(t.screen));
        paintOff = "1";
    }

    /** hud_slpaint: the older tests are what 0 (0.8.4) must still do; again() has the shipped state */
    static String paintOff = "1";
    /** legacy 1.0.2 time-cap mode for existing 5 s cap assertions; turnHoldUntilPassed() tests the shipped default ("") */
    static String turnHoldOffDefault = "1";

    /** next batch (owner 12-28): hold until turn passed — no 5 s cap while stopped, car-speed distance end=dist when phone stalls, kill-switch parity, sleep/ignition-off cleanup */
    static void turnHoldUntilPassed() {
        String prev = turnHoldOffDefault;
        turnHoldOffDefault = "";
        try {
            // 1. Red light stop for 3 full minutes (180 s) at 0 km/h, then drive & pass turn -> end=passed
            Sim s = near("50;5");
            s.bd = 25; s.kmh = 0;
            eq("turnHold red-light 3m: clear held", null, s.stock(CLEAR));
            s.go(180000);
            eq("turnHold red-light 3m: still held after 3 full minutes at 0 km/h", "7 1 1 3* held", on(s.screen) + " " + StockHold.state());
            s.kmh = 30; s.bd = 10; s.go(1000);
            s.turn(70, 4, 1, 350);
            s.go(500);
            eq("turnHold red-light 3m: released on passed with 0 tasks left", "clear 1 null idle", on(s.screen) + " " + s.sends + " " + s.task + " " + StockHold.state());
            eq("turnHold red-light 3m: log end=passed", true, s.hold().startsWith("passed "));

            // 2. Tunnel: phone freezes at bd=20 m (<= PIC_M) while car drives at 36 km/h (10 m/s) -> must hold past 20 m, then end=dist at >= 20+30=50 m (4.5 s held -> 5.0 s dist)
            s = near("50;5");
            s.bd = 20; s.kmh = 36;
            s.stock(B);
            s.go(4500);   // 45 m traveled (< 50 m)
            eq("turnHold tunnel: still held at 45 m (< 20+30 m)", "7 1 1 3* held", on(s.screen) + " " + StockHold.state());
            s.go(500);    // 50 m traveled (>= 50 m)
            eq("turnHold tunnel: released by distance (end=dist) neutral white, 0 tasks left", "1 1 3 1 null idle", on(s.screen) + " " + s.sends + " " + s.task + " " + StockHold.state());
            eq("turnHold tunnel: log end=dist with d=", true, s.hold().startsWith("dist ") && s.hold().contains(" d="));
            // Same frozen turn is spent -> not re-held
            eq("turnHold tunnel: spent turn not held again", "clear", on(s.stock(CLEAR)));

            // 3. Phone hint lost (guide=false, n.h==null): stopped -> stays held; driving -> ends by dist (neutral white); speed unknown -> fallback cap
            s = near("50;5");
            s.bd = 20; s.kmh = 0;
            s.stock(B); s.guide = false;
            s.go(30000);
            eq("turnHold hint-lost stopped 30s: stays held", "7 1 1 3* held", on(s.screen) + " " + StockHold.state());
            s.kmh = 36; s.go(5500);   // 55 m >= 20+30=50 m
            eq("turnHold hint-lost then drives past: end=dist neutral white", "1 1 3 dist null idle", on(s.screen) + " " + s.hold().substring(0, 4) + " " + s.task + " " + StockHold.state());
            // Speed unknown (-1): fallback to seconds cap (5 s)
            s = near("50;5");
            s.bd = 20; s.kmh = -1;
            s.stock(B); s.guide = false;
            s.go(4900);
            eq("turnHold speed-unknown 4.9s: held", "held", StockHold.state());
            s.go(200);
            eq("turnHold speed-unknown 5s: fallback end=cap", "1 1 3* cap null idle", on(s.screen) + " " + s.hold().substring(0, 3) + " " + s.task + " " + StockHold.state());

            // 4. Rerouting while holding -> end=turn within 500 ms
            s = near("50;5");
            s.bd = 30; s.kmh = 0;
            s.stock(CLEAR); SlanesNext.status(3); s.silent = true; s.go(500);
            eq("turnHold rerouting: end=turn, 0 tasks left", "clear turn null idle", on(s.screen) + " " + s.hold().substring(0, 4) + " " + s.task + " " + StockHold.state());

            // 5. Consecutive turn within 60 m -> never held
            s = near("50;5");
            s.bd = 20; s.kmh = 0; s.next = new long[] { 4, 1, 20 + 50, 0 };
            eq("turnHold next turn within 60m: immediate pass", "1 1 3* idle", on(s.stock(B)) + " " + StockHold.state());

            // 6. Multiple next-junction pictures arrive during long hold -> only LAST goes out once
            s = near("50;5");
            s.bd = 20; s.kmh = 0;
            s.stock(CLEAR); s.go(10000); s.stock(B); s.go(10000); s.stock(C);
            eq("turnHold multi-pic: screen stays old lanes during hold", "7 1 1 3* held", on(s.screen) + " " + StockHold.state());
            s.turn(66, 4, 1, 200); s.go(500);
            eq("turnHold multi-pic: last picture C goes out once, got=3", "7* 7* 1 1 true", on(s.screen) + " " + s.sends + " " + s.hold().contains("got=3"));

            // 7. Ignition off / guidance end / projection end / sleep jump while holding -> 0 tasks left
            // 7a. Ignition off / guidance end (ROLE_NONE + release)
            s = near("50;5");
            s.bd = 20; s.kmh = 0; s.stock(B); s.go(10000);
            s.role = MainOwner.ROLE_NONE; SlanesNext.release(); s.go(500);
            eq("turnHold ignition/guidance end: cleared and 0 tasks", "clear cleared null idle", on(s.screen) + " " + s.hold().substring(0, 7) + " " + s.task + " " + StockHold.state());
            // 7b. Projection over (gate lets stock's own frame through)
            s = near("50;5");
            s.bd = 20; s.kmh = 0; s.stock(CLEAR); s.go(10000);
            byte[] own = { 9 };
            eq("turnHold projection over: stock frame passes and 0 tasks", "true null idle", (gate(s, own) == own) + " " + s.task + " " + StockHold.state());
            // 7c. Sleep jump (> 15 s gap between ticks) while holding
            s = near("50;5");
            s.bd = 20; s.kmh = 0; s.stock(CLEAR); s.go(500);
            s.now += 60000; s.at = s.now; s.go(1);   // wake after 60 s sleep
            eq("turnHold sleep jump: ends immediately on first wake tick, 0 tasks", "clear cap null idle", on(s.screen) + " " + s.hold().substring(0, 3) + " " + s.task + " " + StockHold.state());

            // 8. Kill-switch (persist.gen5w.hud.slhturn.off=1) matches 1.0.2 (50;5) byte-for-byte & log-for-log even with kmh=0
            Sim off = near("50;5");
            off.p.put(StockHold.PROP_TURN_OFF, "1"); off.now += 1100; StockLanes.on();
            off.bd = 20; off.kmh = 0; off.stock(CLEAR);
            off.go(4900);
            eq("turnHold kill-switch OFF 4.9s: still held", "7 1 1 3*", on(off.screen));
            off.go(200);
            eq("turnHold kill-switch OFF 5s: exact 1.0.2 cap log without d=", "clear cap ms=5000 m=20->20 got=1 last=clear", on(off.screen) + " " + off.hold());

            // 9. Claude audit #1 (HIGH): quiet phone at red light (silent=true -> KEY_TURN stale >15s while heartbeat keeps guide/n.h alive) -> stays held past 20 s!
            s = near("50;5");
            s.bd = 25; s.kmh = 0;
            eq("audit #1 quiet phone: clear held", null, s.stock(CLEAR));
            s.silent = true;   // stops SlanesNext.cur() updates -> KEY_TURN becomes >15 s stale, while guide=true (heartbeat keeps n.h alive)
            s.go(25000);
            eq("audit #1 quiet phone 25s (>15s stale turn): STILL HELD", "7 1 1 3* held", on(s.screen) + " " + StockHold.state());
            s.silent = false; s.turn(70, 4, 1, 350); s.go(500);
            eq("audit #1 quiet phone -> turn passes: end=passed", "clear passed null idle", on(s.screen) + " " + s.hold().substring(0, 6) + " " + s.task + " " + StockHold.state());

            // 10. Claude audit #2 (HIGH): stopped car with 2 km/h noise (< MOVE_KMH=3) stays held even for 120 s (no false end=dist)
            s = near("50;5");
            s.bd = 20; s.kmh = 2; s.silent = true;
            s.stock(CLEAR); s.go(120000);
            eq("audit #2 2 km/h standstill noise 120s: STILL HELD, d=0", "7 1 1 3* held", on(s.screen) + " " + StockHold.state());

            // 11. Claude audit #4 (MED): gate() reads slightly earlier nowMs() than check() lastTickMs (within 2 s slack) -> NO false cap
            s = near("50;5");
            s.bd = 20; s.kmh = 0;
            s.stock(CLEAR); s.go(1000);
            s.now -= 500;   // simulate gate() having read nowMs() 500 ms before check() bumped lastTickMs
            eq("audit #4 interleaving slack -500ms: stays held", null, s.stock(CLEAR));
            eq("audit #4 still held after slack", "held", StockHold.state());
            s.now -= 5000;  // real backwards clock jump (> BACK_SLACK_MS) -> ends with cap
            eq("audit #4 real backwards clock jump (>2s): end=cap", "clear", on(s.stock(CLEAR)));
            eq("audit #4 backwards jump log cap", true, s.hold().startsWith("cap "));

            // 12. Claude audit #5 (MED): live phone corrects distance 10 m -> 28 m while driving 18 km/h (5 m/s) -> targetM=28 keeps hold alive past 45 m (10+30=40 would fail if targetM=n.h.bd removed!)
            s = near("50;5");
            s.bd = 10; s.kmh = 18;
            s.stock(CLEAR);
            s.go(4000);   // 20 m traveled
            s.bd = 28;    // phone corrects distance up to 28 m (>=10+5) -> resets targetM=28, traveledM=0
            s.go(9000);   // 45 m traveled since correction (> 10+30=40, < 28+30=58)
            eq("audit #5 live phone distance correction 10->28m: still held at 45m since correction", "7 1 1 3* held", on(s.screen) + " " + StockHold.state());
            s.go(3000);   // 60 m traveled since correction (>= 28+30=58)
            eq("audit #5 live phone distance correction 10->28m: ends dist at 60m", "clear dist null idle", on(s.screen) + " " + s.hold().substring(0, 4) + " " + s.task + " " + StockHold.state());

            // 13. Claude audit #6 (LOW) + audit2 A (speed=-1 quiet phone >15s): live phone (n.h!=null) with unknown speed (-1) stays held past 25 s even when quiet >15s
            s = near("50;5");
            s.bd = 25; s.kmh = -1;
            s.stock(CLEAR); s.silent = true;
            s.go(25000);
            eq("audit2 A (speed unknown -1, quiet phone 25s, n.h!=null): STILL HELD past 20s", "7 1 1 3* held", on(s.screen) + " " + StockHold.state());

            // 14. Claude audit2 A (HIGH): quiet phone 60s -> Leafia heartbeat ends (guide=false, n.h==null) at 0 km/h -> STILL HELD past 3 min (180s), then releases end=passed!
            s = near("50;5");
            s.bd = 25; s.kmh = 0; s.stock(CLEAR); s.silent = true;
            s.go(60000);
            s.guide = false;   // Leafia 60 s heartbeat expires -> n.h == null while KEY_TURN still holds turn
            s.go(120000);      // total 180 s (3 full minutes) stopped at red light
            eq("audit2 A (quiet 60s + hint gone 120s = 180s at 0 km/h): STILL HELD", "7 1 1 3* held", on(s.screen) + " " + StockHold.state());
            s.guide = true; s.silent = false; s.turn(70, 4, 1, 350); s.go(500);
            eq("audit2 A -> turn passes after 180s: end=passed", "clear passed null idle", on(s.screen) + " " + s.hold().substring(0, 6) + " " + s.task + " " + StockHold.state());

            // 15. Claude audit2 F (#7): orphaned AA role with cleared KEY_TURN ends IMMEDIATELY (end=turn); kept KEY_TURN + stuck 0 km/h + lost hint bounded at STUCK_CAP_MS (600 s)
            s = near("50;5");
            s.bd = 20; s.kmh = 0; s.stock(B); s.guide = false; s.silent = true;
            SlanesNext.release();   // clears KEY_TURN (orphaned role / guidance end)
            s.go(500);
            eq("audit2 #7 (orphaned role / cleared KEY_TURN while n.h==null): immediate end=turn", "1 1 3* turn null idle", on(s.screen) + " " + s.hold().substring(0, 4) + " " + s.task + " " + StockHold.state());
            s = near("50;5");
            s.bd = 20; s.kmh = 0; s.stock(B); s.guide = false; s.silent = true;
            s.go(599500);
            eq("audit2 F (stuck 0 km/h + hint lost 599.5s): still held", "held", StockHold.state());
            s.go(1000);
            eq("audit2 F (stuck 0 km/h + hint lost 600s STUCK_CAP_MS): end=cap, 0 tasks left", "1 1 3* cap null idle", on(s.screen) + " " + s.hold().substring(0, 3) + " " + s.task + " " + StockHold.state());

            // 16. Claude audit2 B + audit3 N1: phone quiet 16 s BEFORE clear -> stopped (0 km/h) stays held; driving (36 km/h) or speed=-1 releases on first check (end=turn)!
            s = near("50;5");
            s.bd = 25; s.kmh = 0; s.silent = true;
            s.now += 16000; s.at = s.now;
            eq("audit2 B (phone quiet 16s before clear, stopped 0 km/h): hold starts", null, s.stock(CLEAR));
            s.go(1000);
            eq("audit2 B / N1 (stopped 0 km/h): stays held after first check", "7 1 1 3* held", on(s.screen) + " " + StockHold.state());
            // N1 driving: 20 m, 36 km/h, phone quiet 16 s -> first check releases immediately (end=turn, NOT held 5 s!)
            s = near("50;5");
            s.bd = 20; s.kmh = 36; s.silent = true;
            s.now += 16000; s.at = s.now;
            s.stock(CLEAR); s.go(500);
            eq("audit3 N1 (quiet 16s while driving 36 km/h): released on first check end=turn", "clear turn null idle", on(s.screen) + " " + s.hold().substring(0, 4) + " " + s.task + " " + StockHold.state());
            // N1 speed unknown (-1): quiet 16 s -> first check releases immediately (end=turn, NOT held 44 s!)
            s = near("50;5");
            s.bd = 20; s.kmh = -1; s.silent = true;
            s.now += 16000; s.at = s.now;
            s.stock(CLEAR); s.go(500);
            eq("audit3 N1 (quiet 16s with speed=-1): released on first check end=turn", "clear turn null idle", on(s.screen) + " " + s.hold().substring(0, 4) + " " + s.task + " " + StockHold.state());
            // SH:898 shownTurn stale: picture itself arrives after 16 s quiet phone, then clear arrives while stopped -> still holds!
            s = new Sim("50;5"); s.now += 1100; StockLanes.on();
            s.tell(); s.silent = true; s.bd = 25; s.kmh = 0;
            s.now += 16000; s.at = s.now;
            s.stock(A);   // shown() records shownTurn from turnRaw despite n.turn == 0
            eq("audit3 SH:898 (picture arrived after 16s quiet, stopped): clear still held", null, s.stock(CLEAR));
            s.go(1000);
            eq("audit3 SH:898: still held", "7 1 1 3* held", on(s.screen) + " " + StockHold.state());

            // 17. Claude audit2 C + audit3 N2: end=dist paints pic B neutral white AND sets blind=true so hud_slpaint watch() never repaints it blue for passed turn!
            String prevPaint = paintOff;
            paintOff = "";   // enable hud_slpaint + hud_slagain
            try {
                Sim2 s2 = new Sim2("50;5"); s2.now += 1100; StockLanes.on();
                s2.turn(67, 4, 2, 200);
                s2.stock(A);
                s2.bd = 20; s2.kmh = 36; s2.silent = true;
                s2.pic(B, 80);
                s2.go(5500);
                eq("audit2 C (end=dist with pic B): neutral white (no *) and end=dist", "1 1 3 dist idle", on(s2.screen) + " " + s2.hold().substring(0, 4) + " " + StockHold.state());
                StockLanes.remain(0x17e6, new int[] { 30, 0, 0, 0 });
                s2.silent = false;   // phone still repeats same frozen turn while watch/nearer ticks
                s2.go(3000);
                eq("audit3 N2 (hud_slpaint ON after end=dist): stays neutral white (blind=true, NOT repainted blue)", "1 1 3", on(s2.screen));
            } finally {
                paintOff = prevPaint;
            }

            // 17b. Claude audit3 SH:523: downward bd update while stopped lowers targetM (40->15m -> drives 50m >= 15+30=45m -> end=dist, whereas 40+30=70m would stay held!)
            s = near("50;5");
            s.bd = 40; s.kmh = 0;
            s.stock(CLEAR);
            s.bd = 15; s.go(500);   // phone moves closer while stopped -> targetM lowered from 40 to 15
            s.kmh = 36; s.silent = true;
            s.go(5000);   // 50 m traveled (>= 15+30=45 m, < 40+30=70 m)
            eq("audit3 SH:523 (downward targetM 40->15m while stopped): ends dist at 50m", "clear dist null idle", on(s.screen) + " " + s.hold().substring(0, 4) + " " + s.task + " " + StockHold.state());

            // 18. Claude audit2 D (LOW): rerouting (status 3) while n.h == null at 0 km/h -> end=turn within 500 ms
            s = near("50;5");
            s.bd = 20; s.kmh = 0; s.stock(CLEAR); s.guide = false; s.silent = true;
            SlanesNext.status(3);
            s.go(500);
            eq("audit2 D (rerouting while n.h==null at 0 km/h): immediate end=turn", "clear turn null idle", on(s.screen) + " " + s.hold().substring(0, 4) + " " + s.task + " " + StockHold.state());

            // 19. Claude audit2 E (LOW): phone bd dithering 18<->19 every tick at 36 km/h -> STILL ends by dist (does not reset traveledM)
            s = near("50;5");
            s.bd = 18; s.kmh = 36; s.stock(CLEAR);
            for (int i = 0; i < 12; i++) {
                s.bd = (i % 2 == 0) ? 19 : 18;
                s.go(500);
                if (!"held".equals(StockHold.state())) break;
            }
            eq("audit2 E (18<->19 bd dither at 36 km/h): ends by dist", "clear dist null idle", on(s.screen) + " " + s.hold().substring(0, 4) + " " + s.task + " " + StockHold.state());
        } finally {
            turnHoldOffDefault = prev;
        }
    }

    public static void main(String[] x) throws Exception {
        eq("the property name fits KitKat", true, StockHold.PROP.length() <= 31 && StockHold.PROP_CFG.length() <= 31 && StockHold.PROP_TURN_OFF.length() <= 31 && StockLanes.PROP_PAINT_OFF.length() <= 31);
        eq("parseCfg default", "20 60 50", StockHold.parseCfg(null)[0] + " " + StockHold.parseCfg(null)[1] + " " + StockHold.parseCfg(null)[2]);
        int[] pc = StockHold.parseCfg("10;120;80");
        eq("parseCfg custom", "10 120 80", pc[0] + " " + pc[1] + " " + pc[2]);
        int[] pcl = StockHold.parseCfg("-5;999;5");
        eq("parseCfg clamps to bounds", "0 200 10", pcl[0] + " " + pcl[1] + " " + pcl[2]);
        int[] pbad = StockHold.parseCfg("bad;1;2");
        eq("parseCfg malformed -> defaults", "20 60 50", pbad[0] + " " + pbad[1] + " " + pbad[2]);
        again();
        for (String v : new String[] { "0;0", "50;0", "0;5", "50", "50;5;1", "151;5", "50;9", "-1;5", "a;b", "50;", "50 ;5" }) {
            Sim s = near(v);
            eq("value " + v + ": a clear passes at once, nothing queued", "clear 0", on((s.stock(CLEAR))) + " " + s.posts);
        }

        eq("the property empty: on, 50;5", "null 1 held", near(null).stock(CLEAR) + " 1 " + StockHold.state());

        // passed: the clear 30 m before the turn waits, the lanes are up at the turn, then go
        Sim s = near("50;5");
        eq("picture up", "7 1 1 3*", on(s.screen));
        s.bd = 30;
        eq("the clear 30 m before waits", null, s.stock(CLEAR));
        s.go(900); s.bd = 14; s.go(900); s.bd = 2;
        eq("at the turn the lanes are still up", "7 1 1 3*", on(s.screen));
        s.turn(12, 14, 0, 640);
        s.go(500);
        eq("passed: the clear goes out once, nothing queued", "clear 1 null idle", on(s.screen) + " " + s.sends + " " + s.task + " " + StockHold.state());
        eq("its line", "passed ms=2000 m=30->14 got=1 last=clear", s.hold());   // the last check before saw 14 m

        // the same turn name after it: told by the metres
        s = near("50;5");
        s.stock(B); s.go(600); s.bd = 5; s.go(500); s.bd = 300; s.go(500);
        eq("passed by the metres alone: the new picture for the turn of now", "1 1 3* passed ms=1500 m=18->5 got=1 last=pic", on(s.screen) + " " + s.hold());

        // the last thing, one step
        s = near("50;5");
        s.stock(CLEAR); s.stock(B); s.stock(CLEAR); s.go(600); s.stock(C);
        eq("while held nothing changes", "7 1 1 3*", on(s.screen));
        s.turn(66, 4, 1, 120); s.go(500);
        eq("only the last one, coloured for the turn of now (left)", "7* 7* 1 1", on(s.screen) + " " + s.sends);
        eq("got 4", true, s.hold().contains("got=4"));

        // the turn is passed and the stock's next frame comes before our check: it goes in the stock's own call, ours is dropped
        s = near("50;5");
        s.stock(CLEAR); s.go(600); s.turn(66, 4, 1, 120);
        eq("the stock's own call shows it", "7* 7* 1", on((s.stock(C))));
        s.go(20000);
        eq("no call of ours, nothing queued", "0 null 1", s.sends + " " + s.task + " " + s.holds());

        // a light 20 m before the turn: after 5 s the driver sees what the stock wanted
        s = near("50;5");
        s.bd = 20; s.stock(CLEAR);
        s.go(4900);
        eq("standing: 4.9 s still up", "7 1 1 3*", on(s.screen));
        s.go(200);
        eq("standing: at 5 s the lanes go", "clear cap ms=5000 m=20->20 got=1 last=clear", on(s.screen) + " " + s.hold());
        eq("ten checks", 10, s.posts);
        s.stock(B);
        eq("still standing: the next picture shows at once", "1 1 3*", on(s.screen));
        eq("and the next clear too: one hold a turn", "clear", on((s.stock(CLEAR))));
        s.go(400000);
        eq("nothing more", "10 1", s.posts + " " + s.sends);

        // further clears never make it longer
        s = near("50;5");
        for (int i = 0; i < 12; i++) { s.stock(i % 2 == 0 ? CLEAR : B); s.go(450); }
        eq("a clear every 0.45 s: still over at 5 s", true, s.hold().startsWith("cap ms=5000 "));

        // 465 s without a stock frame
        s = near("50;5");
        s.stock(CLEAR); s.go(465000);
        eq("465 s of silence: gone at 5 s, ten checks", "clear cap ms=5000 10", on(s.screen) + " " + s.hold().substring(0, 11) + " " + s.posts);

        // the clock jumps
        s = near("50;5");
        s.stock(CLEAR); s.now -= 50000; s.at = s.now; s.go(1);
        eq("time backwards: over at once", "clear cap", on(s.screen) + " " + s.hold().substring(0, 3));
        s = near("50;5");
        s.stock(CLEAR); s.now += 3600000; s.go(1);
        eq("an hour of sleep: over at the first check", "clear 1", on(s.screen) + " " + s.posts);

        // a new route: the turn is another one, or the guidance stops
        s = near("50;5");
        s.stock(CLEAR); s.turn(70, 6, 1, 25); s.go(500);
        eq("rerouted, another turn: the held one goes out", "clear passed", on(s.screen) + " " + s.hold().substring(0, 6));
        s = near("50;5");
        s.stock(CLEAR); SlanesNext.status(3); s.silent = true; s.go(500);
        eq("rerouting: the turn's number is gone, the held one goes out", "clear turn", on(s.screen) + " " + s.hold().substring(0, 4));

        // ends at once
        s = near("50;5");
        s.stock(B); s.role = MainOwner.ROLE_NONE; s.go(500);
        eq("guidance over: cleared, not the held picture", "clear cleared null", on(s.screen) + " " + s.hold().substring(0, 7) + " " + s.task);
        // a tunnel: the phone's hint is lost while Android Auto still owns the guidance: the hold runs to its cap, then the stock's last picture shows
        s = near("50;5");
        s.stock(B); s.guide = false; s.go(4900);
        eq("the hint lost: still the old lanes", "7 1 1 3* held", on(s.screen) + " " + StockHold.state());
        s.go(200);
        eq("the hint lost: the picture that waited, at 5 s", "1 1 3* cap", on(s.screen) + " " + s.hold().substring(0, 3));
        s = near("50;5");
        s.stock(B); s.guide = false; s.go(1000); s.role = MainOwner.ROLE_NONE; s.go(500);
        eq("the hint lost, then the guidance over: cleared", "clear cleared", on(s.screen) + " " + s.hold().substring(0, 7));
        // a tunnel with the metres standing still
        s = near("50;5");
        s.bd = 40; s.stock(CLEAR); s.go(5100);
        eq("the metres stand still at 40 m: gone at 5 s", "clear cap ms=5000", on(s.screen) + " " + s.hold().substring(0, 11));

        // Audit 12-29 MED #4: CarPlay (ROLE_CP -> THEIRS) taking over the slot MUST NOT send updateRemainDis clear!
        {
            final List<String> cpRemainSent = new ArrayList<String>();
            StockLaneDist.reset(new StockLaneDist.Port() {
                public boolean ready() { return false; }
                public boolean post(Runnable r, long ms) { return false; }
                public void remove(Runnable r) { }
                public int speedKmh() { return 50; }
                public void log(String l) { }
                public void sendRemainDis(Object clu, int d, int u, int dec, int t) { cpRemainSent.add(d + "/" + u + "/" + dec + "/" + t); }
            });
            s = near("50;5");
            StockLanes.remain(0x17e6, new int[] { 200, 0, 0, 0 });
            s.bd = 200;
            s.stock(A);
            int beforeCp = cpRemainSent.size();
            s.role = MainOwner.ROLE_CP;
            s.stock(CLEAR); // StockHold.make sees !n.mine() with n.slot == THEIRS -> clear(n, call) MUST NOT emit 0xffff!
            eq("audit#4 CarPlay THEIRS takeover sends ZERO updateRemainDis clear", beforeCp, cpRemainSent.size());
            eq("audit#4 sentValid cleared silently on THEIRS", false, StockLaneDist.isSentValid());
            StockLaneDist.reset(null);
        }

        // a new picture that may be this turn's own is never held back
        s = near("50;5"); s.bd = 35;
        eq("35 m before: the new picture at once", "1 1 3*", on(s.stock(B)));
        s = near("50;5"); s.bd = 45; s.stock(CLEAR); s.go(700); s.bd = 35;
        eq("a clear waits, then the turn's own picture comes: at once, the clear forgotten", "1 1 3* new null", on(s.stock(B)) + " " + s.hold().substring(0, 3) + " " + s.task);
        s = near("50;5"); StockLanes.remain(0x17e6, new int[] { 15, 0, 0, 0 });
        eq("18 m before, the stock's lanes 15 m ahead: this turn's, at once", "1 1 3*", on(s.stock(B)));
        s = near("50;5"); s.bd = 40; StockLanes.remain(0x17e6, new int[] { 160, 0, 0, 0 });
        eq("40 m before, the stock's lanes 160 m ahead: the next junction's, waits", null, s.stock(B));
        // a second turn close behind
        s = near("50;5"); s.next = new long[] { 4, 1, 18 + 45, 0 };
        eq("the next turn 45 m behind this one: nothing waits", "1 1 3* clear", on(s.stock(B)) + " " + on(s.stock(CLEAR)));
        s = near("50;5"); s.next = new long[] { 4, 1, 18 + 61, 0 };
        eq("61 m behind: waits", null, s.stock(B));
        s = near("50;5"); s.stock(B); s.go(600); s.bd = 3; s.go(500); s.bd = 25; s.go(500);
        eq("two right turns 25 m apart, no next known: told by the metres", "1 1 3* passed", on(s.screen) + " " + s.hold().substring(0, 6));
        // advice for a junction before the turn is not kept up at the turn
        s = new Sim("50;5"); s.bd = 400; s.stock(A);
        eq("coloured far from the turn: straight on", "7 1 1* 3", on(s.screen));
        s.go(5000); s.bd = 18;
        eq("such a picture goes with the stock's clear", "clear", on(s.stock(CLEAR)));
        s = near("50;5");
        s.stock(B); s.role = MainOwner.ROLE_CP; s.go(500);
        eq("CarPlay owns the slot: not touched, nothing queued", "0 owner null idle", s.sends + " " + s.hold().substring(0, 5) + " " + s.task + " " + StockHold.state());
        s = near("50;5");
        s.stock(CLEAR); s.n = 3; s.laneAge = 0; s.go(500);
        eq("the phone sends lanes: not touched", "0 owner null", s.sends + " " + s.hold().substring(0, 5) + " " + s.task);
        s = near("50;5");
        s.stock(B); s.p.put(StockLanes.PROP_ON, ""); s.go(1500);
        eq("switched off: cleared", "clear off null", on(s.screen) + " " + s.hold().substring(0, 3) + " " + s.task);
        eq("then as off: null stays null", null, s.stock(A));
        s = near("50;5");
        s.stock(B); s.p.put(StockHold.PROP, "0;0"); s.go(1500);
        eq("only the hold switched off: the held picture shows", "1 1 3*", on(s.screen));
        s = near("50;5");
        s.stock(CLEAR);
        byte[] own = { 9 };
        eq("the gate's own frame (projection over): that very one, ours dropped", "true null", (gate(s, own) == own) + " " + s.task);
        s = near("50;5");
        s.stock(CLEAR); s.p.put(StockLanes.PROP_ON, ""); s.now += 1500;
        eq("switched off, the stock's frame comes first: cleared in its own call", "clear null", on((s.stock(B))) + " " + s.task);

        // not held
        s = new Sim("50;5"); s.stock(A); s.bd = 51;
        eq("51 m: at once", "clear", on((s.stock(CLEAR))));
        s = new Sim("50;5"); s.stock(A); s.bd = 0;
        eq("no metres: at once", "clear", on((s.stock(CLEAR))));
        s = new Sim("50;5"); s.bd = 18;
        eq("no picture up: a new one at once", "7 1 1 3*", on((s.stock(A))));
        s = near("50;5");
        eq("the same picture again: at once", "7 1 1 3*", on((s.stock(A))));
        s = near("50;5"); s.turn(66, 4, 1, 18);
        eq("the picture was up for another turn: at once", "clear", on((s.stock(CLEAR))));
        s = near("50;5"); byte[] toll = B.clone(); toll[75] = 1;
        eq("a toll frame is blocked as before, no hold", "null idle", s.stock(toll) + " " + StockHold.state());
        s = near("50;5"); s.stock(CLEAR); s.stock(toll); s.turn(12, 14, 0, 640); s.go(500);
        eq("a toll frame while held changes nothing of it", "clear", on(s.screen));

        // no thread, no call
        s = near("50;5"); s.thread = false;
        eq("no thread: as without the hold", "clear 0 nothread", on((s.stock(CLEAR))) + " " + s.posts + " " + s.hold().substring(0, 8));
        s.stock(B); s.stock(CLEAR);
        eq("said once a turn", 1, s.holds());
        s = near("50;5"); s.noCall = true;
        eq("no lane call on the cluster object: the same", "clear 0", on((s.stock(CLEAR))) + " " + s.posts);

        // our call throws: no hold again, the stock's next clear passes
        s = near("50;5");
        s.boom = true; s.stock(B); s.turn(66, 4, 1, 120); s.go(500);
        eq("throws: forgotten", "err RuntimeException deadidle null", s.hold() + " " + StockHold.state() + " " + s.task);
        eq("throws: the stock's next clear passes", "clear", on((s.stock(CLEAR))));
        s.boom = false; s.stock(A); s.bd = 18;
        eq("throws: no hold again in this process", "clear", on((s.stock(CLEAR))));

        // the race: a stock picture while our call is out (another thread, as on the car); no lock is held meanwhile
        s = near("50;5");
        final Sim r = s;
        final String[] res = { "?" };
        s.during = new Runnable() {
            public void run() {
                Thread t = new Thread() { public void run() { res[0] = String.valueOf(r.stock(C)); } };
                t.start();
                try { t.join(3000); } catch (InterruptedException e) { }
                if (t.isAlive()) res[0] = "blocked";
            }
        };
        s.stock(B); s.turn(66, 4, 1, 120); s.go(500);
        eq("race: the stock's call sends nothing, its picture follows ours", "null 7* 7* 1 2 idle", res[0] + " " + on(s.screen) + " " + s.sends + " " + StockHold.state());
        s = near("50;5");
        final Sim q = s;
        s.during = new Runnable() { public void run() { res[0] = String.valueOf(q.stock(C, new byte[] { (byte) 0xf1, 0, 5 }, false)); } };
        s.stock(B); s.turn(66, 4, 1, 120); s.go(500);
        eq("race with the gate's own frame: that one last, as it is", "null 5", res[0] + " " + s.screen[2]);

        // Gemini's audit 12-23 (ReproLaneHold.java)
        // M1: CarPlay takes the slot while our clear is out and a stock picture waits behind it: nothing more goes out
        s = near("50;5");
        final Sim m1 = s;
        s.during = new Runnable() { public void run() { m1.stock(C); m1.role = MainOwner.ROLE_CP; } };
        s.stock(CLEAR); s.turn(66, 4, 1, 120); s.go(500);
        eq("M1: CarPlay's slot is left alone", "1 idle", s.sends + " " + StockHold.state());
        s = near("50;5");
        final Sim m1b = s;
        s.during = new Runnable() { public void run() { m1b.stock(C); m1b.n = 3; m1b.laneAge = 0; } };
        s.stock(CLEAR); s.turn(66, 4, 1, 120); s.go(500);
        eq("M1: the same when the phone sends its own lanes", "1 idle", s.sends + " " + StockHold.state());
        // M2: switched off, or the guidance over, while our picture is out: the stock's clear still comes through
        for (int k = 0; k < 3; k++) {
            s = near("50;5");
            final Sim m2 = s;
            final int how = k;
            s.during = new Runnable() { public void run() {
                if (how == 0) { m2.p.put(StockLanes.PROP_ON, "0"); m2.now += 1500; }
                if (how == 1) m2.role = MainOwner.ROLE_NONE;
                if (how == 2) m2.guide = false;
                eq("M2: the clear waits behind our call " + how, null, m2.stock(CLEAR));
            } };
            s.stock(B); s.turn(66, 4, 1, 120); s.go(500);
            eq("M2: nothing of ours stays " + how, "clear false idle", on(s.screen) + " " + StockLanes.isShown() + " " + StockHold.state());
        }
        // the same without a clear of the stock: the slot was lost during our call
        s = near("50;5");
        final Sim m2b = s;
        s.during = new Runnable() { public void run() { m2b.role = MainOwner.ROLE_NONE; } };
        s.stock(B); s.turn(66, 4, 1, 120); s.go(500);
        eq("the guidance ends during our call: our picture is taken away", "clear 2 idle", on(s.screen) + " " + s.sends + " " + StockHold.state());
        // Gemini's r2: a frame of the gate's own (the stock's own lanes) that comes during our call goes out as it is. A: the guidance ended (nobody's slot), B: CarPlay has it, C: the phone has it
        for (int k = 0; k < 3; k++) {
            s = near("50;5");
            final Sim r2 = s;
            final int how = k;
            s.during = new Runnable() { public void run() {
                if (how == 0) r2.role = MainOwner.ROLE_NONE;
                if (how == 1) r2.role = MainOwner.ROLE_CP;
                if (how == 2) { r2.n = 3; r2.laneAge = 0; }
                eq("r2 " + "ABC".charAt(how) + ": it waits behind our call", null, r2.stock(C, C, false));
            } };
            s.stock(B); s.turn(66, 4, 1, 120); s.go(500);
            eq("r2 " + "ABC".charAt(how) + ": the stock's own lanes stand, unchanged", "true idle", Arrays.equals(C, s.screen) + " " + StockHold.state());
        }
        // then a lane frame the gate blocks: a picture does not take the stock's own away, neither by its place in the queue nor by a clear made of it; a stock clear does
        for (int k = 0; k < 2; k++) {
            s = near("50;5");
            final Sim r2 = s;
            final byte[] after = k == 0 ? A : CLEAR;
            s.during = new Runnable() { public void run() { r2.stock(C, C, false); r2.stock(after); r2.role = MainOwner.ROLE_NONE; } };
            s.stock(B); s.turn(66, 4, 1, 120); s.go(500);
            eq("r2: the stock's own, then a blocked " + (k == 0 ? "picture: the own stays" : "clear: cleared"), true, Arrays.equals(k == 0 ? C : CLEAR, s.screen) && StockHold.state().equals("idle"));
        }
        s = near("50;5");
        final Sim r2c = s;
        s.during = new Runnable() { public void run() { r2c.role = MainOwner.ROLE_NONE; r2c.stock(C, C, false); r2c.stock(CLEAR); } };
        s.stock(B); s.turn(66, 4, 1, 120); s.go(500);
        eq("r2: the guidance over, the stock's own, then its clear: cleared", "clear idle", on(s.screen) + " " + StockHold.state());
        // our call throws (also its thread's gate): the stock's own that waited still goes out
        s = near("50;5");
        final Sim r2t = s;
        s.during = new Runnable() { public void run() { r2t.stock(C, C, false); r2t.boomOnce = true; } };
        s.stock(B); s.turn(66, 4, 1, 120); s.go(500);
        eq("r2: our call throws: the stock's own goes out", "true deadidle", Arrays.equals(C, s.screen) + " " + StockHold.state());
        s = near("50;5");
        final Sim r2f = s;
        s.during = new Runnable() { public void run() { r2f.stock(C, C, false); StockHold.fail(new RuntimeException("gate")); } };
        s.stock(B); s.turn(66, 4, 1, 120); s.go(500);
        eq("r2: the gate throws meanwhile: the same", "true deadidle", Arrays.equals(C, s.screen) + " " + StockHold.state());
        // M3: two left turns; the stock clears the first one's picture late, 45 m before the second
        s = new Sim("50;5");
        s.turn(10, 4, 1, 100); s.stock(A);
        for (int m = 90; m > 0; m -= 10) { s.bd = m; s.go(500); }
        s.bd = 80; s.go(500); s.bd = 45; s.go(2000);
        eq("M3: turn 1's picture does not stay for turn 2", "clear idle", on(s.stock(CLEAR)) + " " + StockHold.state());
        s.stock(B); s.bd = 30;
        eq("M3: the second turn's own picture waits as any", "null held", s.stock(CLEAR) + " " + StockHold.state());
        s = near("50;5"); s.p.put(SlanesNext.KEY_TURN, ""); s.silent = true;
        eq("no turn number (another GPM build): nothing is held", "clear idle", on(s.stock(CLEAR)) + " " + StockHold.state());
        s = near("50;5"); s.silent = true; s.now += 16000;
        eq("a turn number of 16 s ago is none", "clear idle", on(s.stock(CLEAR)) + " " + StockHold.state());
        // our picture up, the guidance over, the gate still blocking: the stock's clear takes it away
        s = near("50;5"); s.role = MainOwner.ROLE_NONE;
        eq("nobody's slot: the stock's clear passes", "clear false", on(s.stock(CLEAR)) + " " + StockLanes.isShown());

        // a check of an older hold does nothing to a newer one
        s = near("50;5");
        s.stock(CLEAR);
        Runnable old = s.task;
        s.turn(66, 4, 1, 18);
        s.stock(C);   // ends the first in the stock's call
        s.stock(CLEAR);
        eq("a second hold, for the next turn", "held", StockHold.state());
        Runnable mine = s.task;
        old.run();
        eq("the old check: nothing", "held 0 true", StockHold.state() + " " + s.sends + " " + (s.task == mine));
        s.go(5100);
        eq("the second has its own count", true, s.hold().startsWith("cap ms=5000 "));

        turnHoldUntilPassed();
        nextJunctionRepaintClearsStaleBlue();
        random();
        randomTurnHold();
        world();
        real();
        System.out.println("StockHoldTest: " + ok + " ok, " + bad + " bad");
        if (bad > 0) System.exit(1);
    }

    /** Random drives under the new default-ON hold-until-turn-passed rule: no 5 s cap, ends by passed/turn/new/dist, 0 wrong, 0 tasks left. */
    static void randomTurnHold() {
        String prev = turnHoldOffDefault;
        turnHoldOffDefault = "";
        try {
            Random r = new Random(1228);
            int wrong = 0, caps = 0, left = 0, holds = 0, passed = 0, dists = 0, up = 0, up0 = 0, turns = 0;
            byte[][] F = { A, B, C, CLEAR, CLEAR };
            for (int d = 0; d < 2000; d++) {
                long seed = r.nextLong();
                String[] end = new String[2];
                int[] atTurn = new int[2];
                for (int w = 0; w < 2; w++) {
                    Random q = new Random(seed);
                    Sim s = new Sim(w == 0 ? "0;0" : null);
                    s.turn(67, 4, 2, 150);
                    for (int i = 0; i < 400; i++) {   // 0.25 s steps
                        int v = q.nextInt(12) == 0 ? 0 : 4;
                        s.kmh = v == 0 ? 0 : 58;   // 4 m / 0.25 s = 16 m/s ≈ 58 km/h
                        if (s.bd > v) s.bd -= v; else {
                            atTurn[w] += s.screen != null && s.screen[1] > 0 ? 1 : 0;
                            if (w == 0) turns++;
                            boolean l = q.nextBoolean();
                            s.turn(q.nextInt(4) == 0 ? s.bt : l ? 66 : 67, 4, l ? 1 : 2, 60 + q.nextInt(200));
                        }
                        int k = q.nextInt(50);
                        byte[] f = F[q.nextInt(5)];
                        if (k < 5) s.stock(f);
                        s.go(250);
                    }
                    s.kmh = 58;
                    s.stock(F[q.nextInt(4)]);
                    s.go(10000);   // 160 m traveled: any stalled hold ends cleanly via dist
                    end[w] = on(s.screen).replace("*", "");
                    if (s.task != null || !StockHold.state().equals("idle")) left++;
                    for (String l : s.log) if (l.startsWith("SLanes: hold end=")) {
                        holds++;
                        if (l.contains("end=passed") || l.contains("end=turn")) passed++;
                        if (l.contains("end=dist")) dists++;
                        if (l.contains("end=cap")) caps++;
                    }
                }
                if (!end[0].equals(end[1])) wrong++;
                up0 += atTurn[0];
                up += atTurn[1];
            }
            System.out.println("     random turn-hold drives: 2000, " + turns + " turns, lanes up at the turn " + up0 + " -> " + up + ", " + holds + " holds (" + passed + " passed, " + dists + " dist, " + caps + " cap)");
            eq("randomTurnHold: wrong / cap with known speed / left over", "0 0 0", wrong + " " + caps + " " + left);
            eq("randomTurnHold: more lanes at the turn", true, up > up0 && holds > 500);
        } finally {
            turnHoldOffDefault = prev;
        }
    }

    /**
     * HUD 1.0.4 (Audit B #3/#4):
     * - When an unpassed turn's blue lanes are shown (30 m before turn 66) and 0x17e6 jumps early to 400 m
     *   without a new 0x17ef, StockHold MUST keep the blue turn highlight until turn 66 actually passes!
     * - On an early (different-junction) picture where the current junction is NOT an unpassed phone turn
     *   (e.g. phone turn 1500 m away, stock junction 30 m -> 400 m), next-junction repaint uses live decremented
     *   distance (392 m, not frozen 400 m).
     */
    static void nextJunctionRepaintClearsStaleBlue() {
        String prevPaint = paintOff;
        paintOff = "";
        try {
            Sim2 s = new Sim2("50;5");
            s.kmh = 36;
            s.turn(66, 4, 1, 30); // left turn at 30 m (unpassed!)
            StockLaneDist.recordSpeedFromBar(36, s.now);
            StockLanes.remain(0x17e6, new int[] { 30, 0, 0, 0 });
            s.stock(A); // A has left + straight lanes; same junction at 30 m -> paints left lane blue!
            String before = on(s.screen);
            eq("next-junc repaint: initial 30m left turn painted blue", true, before.contains("*"));
            // Stock 0x17e6 jumps to next junction 400 m while phone turn 66 has NOT passed yet -> MUST stay blue (Audit B #4)!
            s.now += 100;
            StockLaneDist.recordSpeedFromBar(36, s.now);
            StockLanes.remain(0x17e6, new int[] { 400, 0, 0, 0 });
            s.go(600);
            String stillBeforeTurn = on(s.screen);
            eq("Audit B #4: blue left lane stays blue when 0x17e6 jumps 30->400 before turn passes", true, stillBeforeTurn.contains("*"));

            // Audit #3a: jump during hold -> new picture arrives -> first watch MUST NOT repaint new picture with stale 400m!
            Sim2 s2 = new Sim2("50;5");
            s2.kmh = 36;
            s2.turn(66, 4, 1, 30); // left turn at 30 m
            StockLanes.remainAt(new int[] { 30, 0, 0, 0 }, s2.now);
            s2.stock(A);
            s2.stock(CLEAR); // begins hold on A!
            eq("next-junc held: hold active", true, StockHold.state().contains("held"));
            StockHold.onStockNextJunction(400); // jump arrives while held
            s2.turn(67, 4, 2, 120); // new turn ends hold and shows new pic B
            StockLanes.remainAt(new int[] { 120, 0, 0, 0 }, s2.now);
            s2.stock(B);
            int logsBeforeWatch = s2.log.size();
            s2.go(600); // first watch after new pic B
            boolean staleRepaint = false;
            for (int i = logsBeforeWatch; i < s2.log.size(); i++) {
                if (s2.log.get(i).contains("SLanes: next-junc repaint")) staleRepaint = true;
            }
            eq("next-junc held->new pic: first watch does NOT run stale next-junc repaint", false, staleRepaint);

            // Audit #3b: live decremented distance is used at repaint time (not frozen jump distance) on a different-junction early picture
            final Sim2 s3 = new Sim2("50;5");
            s3.kmh = 72; // 20 m/s
            StockLaneDist.reset(new StockLaneDist.Port() {
                public boolean ready() { return true; }
                public boolean post(Runnable r, long ms) { return true; }
                public void remove(Runnable r) { }
                public void sendRemainDis(Object c, int d, int u, int dec, int t) { }
                public int speedKmh() { return s3.kmh; }
                public void log(String l) { }
            });
            s3.turn(66, 4, 1, 1500); // phone turn far away -> 30 m stock picture is an early/different junction (not unpassed turn)
            StockLaneDist.recordSpeedFromBar(72, s3.now);
            StockLanes.remain(0x17e6, new int[] { 30, 0, 0, 0 });
            s3.stock(A);
            s3.now += 100;
            StockLaneDist.recordSpeedFromBar(72, s3.now);
            StockLanes.remain(0x17e6, new int[] { 400, 0, 0, 0 }); // jumps to 400 at t+100
            s3.go(400); // 400 ms later (at t+500, Watch due!) at 72 km/h (20 m/s) -> car moved 8 m -> live distance is 392 m!
            boolean usedLive = false;
            for (String l : s3.log) if (l.contains("SLanes: next-junc repaint sec=392")) usedLive = true;
            eq("next-junc live distance: repaint uses decremented 392m instead of frozen 400m", true, usedLive);

            // Audit B11: pendingNextJunc must NOT be lost when port.canSend(clu) returns false; retries once canSend becomes true
            final Sim2 sB11 = new Sim2("50;5");
            sB11.kmh = 36;
            sB11.turn(66, 4, 1, 1500);
            StockLanes.remain(0x17e6, new int[] { 30, 0, 0, 0 });
            sB11.stock(A);
            sB11.noCall = true;
            StockLanes.remain(0x17e6, new int[] { 400, 0, 0, 0 });
            sB11.go(600);
            boolean ranWhileBlocked = false;
            for (String l : sB11.log) if (l.contains("SLanes: next-junc repaint")) ranWhileBlocked = true;
            sB11.noCall = false;
            sB11.go(1000);
            boolean ranAfterUnblock = false;
            for (String l : sB11.log) if (l.contains("SLanes: next-junc repaint")) ranAfterUnblock = true;
            eq("Audit B11: pendingNextJunc survives canSend=false and fires once canSend=true", true, !ranWhileBlocked && ranAfterUnblock);

            // Audit B #2 (ReproAgain): after passing 100 m turn with 350 m next-junction lanes, repaint passes n.ms (250 m, NOT 150 m double-subtracted!)
            final java.util.List<Integer> againDists = new java.util.ArrayList<Integer>();
            final Sim2 s4 = new Sim2("50;5");
            s4.p.put(LaneEngineV2.PROP_ON, "1");
            s4.kmh = 36;
            StockLaneDist.reset(new StockLaneDist.Port() {
                public boolean ready() { return true; }
                public boolean post(Runnable r, long ms) { s4.q.add(new Object[] { Long.valueOf(s4.now + ms), r }); return true; }
                public void remove(Runnable r) { for (int i = s4.q.size() - 1; i >= 0; i--) if (s4.q.get(i)[1] == r) s4.q.remove(i); }
                public void sendRemainDis(Object c, int d, int u, int dec, int t) { againDists.add(Integer.valueOf(d)); }
                public int speedKmh() { return s4.kmh; }
                public void log(String l) { }
            });
            s4.turn(67, 4, 2, 100);
            s4.pic(pic(1, 1, 3), 350);
            while (s4.bd > 5) { s4.bd -= 5; s4.go(500); }
            int beforePass = againDists.size();
            s4.turn(70, 4, 1, 1500);
            s4.go(1000);
            int firstAfterPass = againDists.size() > beforePass ? againDists.get(beforePass).intValue() : -1;
            eq("Audit B #2 (ReproAgain): repaint after turn passes 250m with n.ms (no double subtraction to 150m)", 250, firstAfterPass);
        } finally {
            StockLaneDist.reset(null);
            paintOff = prevPaint;
        }
    }

    static byte[] copy(byte[] f) { return f == null ? null : f.clone(); }

    static byte[] gate(Sim s, byte[] gated) {
        StockLanes.keep(CLEAR.clone());
        return StockLanes.gate(s.cluster, gated, false);
    }

    /** Random drives: whatever happens, 10 s of quiet later the screen has what a car without the hold has, nothing is queued, and no hold was longer than its seconds. */
    static void random() {
        Random r = new Random(1224);
        int wrong = 0, late = 0, left = 0, holds = 0, passed = 0, up = 0, up0 = 0, turns = 0;
        byte[][] F = { A, B, C, CLEAR, CLEAR };
        for (int d = 0; d < 3000; d++) {
            long seed = r.nextLong();
            String[] end = new String[2];
            int[] atTurn = new int[2];
            for (int w = 0; w < 2; w++) {
                Random q = new Random(seed);
                Sim s = new Sim(w == 0 ? "0;0" : null);
                s.turn(67, 4, 2, 150);
                for (int i = 0; i < 400; i++) {   // 0.25 s steps
                    int v = q.nextInt(12) == 0 ? 0 : 4;
                    if (s.bd > v) s.bd -= v; else {
                        atTurn[w] += s.screen != null && s.screen[1] > 0 ? 1 : 0;
                        if (w == 0) turns++;
                        boolean l = q.nextBoolean();
                        s.turn(q.nextInt(4) == 0 ? s.bt : l ? 66 : 67, 4, l ? 1 : 2, 60 + q.nextInt(200));
                    }
                    int k = q.nextInt(50);
                    byte[] f = F[q.nextInt(5)];
                    if (k < 5) s.stock(f);
                    s.go(250);
                }
                s.stock(F[q.nextInt(4)]);   // the last thing the stock says
                s.go(10000);
                end[w] = on(s.screen).replace("*", "");
                if (s.task != null || !StockHold.state().equals("idle")) left++;
                for (String l : s.log) if (l.startsWith("SLanes: hold end=")) {
                    holds++;
                    if (l.contains("end=passed") || l.contains("end=turn")) passed++;
                    int a = l.indexOf(" ms=") + 4;
                    if (Integer.parseInt(l.substring(a, l.indexOf(' ', a))) > 5000) late++;
                }
            }
            if (!end[0].equals(end[1])) wrong++;
            up0 += atTurn[0];
            up += atTurn[1];
        }
        System.out.println("     random drives: 3000, " + turns + " turns, lanes up at the turn " + up0 + " -> " + up + ", " + holds + " holds, " + passed + " to the turn");
        eq("random: another end picture / longer than 5 s / left over", "0 0 0", wrong + " " + late + " " + left);
        eq("random: more lanes at the turn", true, up > up0 && holds > 1000);
    }

    /**
     * The claim: once the stock has cleared and nothing is held, nothing of ours is on the cluster; and in a slot that CarPlay or the phone took, nothing of ours is, ever, when things are
     * quiet. The same for the stock's pictures: what the stock sent last is what stands: the gate's own frame byte for byte whoever has the slot, a lane picture in our slot as its lanes.
     * Random events (the stock's frames, turns, the guidance ending, CarPlay or the phone taking the slot, the switches), also in the middle of our calls, before or after they land.
     */
    static void world() {
        final Random r = new Random(77);
        final byte[] theirs = pic(5, 5);
        int stuck = 0, over = 0, left = 0, calls = 0, cleared = 0, own = 0, ownBad = 0, quiets = 0, pics = 0, picBad = 0;
        for (int d = 0; d < 14000; d++) {
            final boolean[] stockClear = { false }, taken = { false }, quiet = { false };   // quiet: nothing more happens after what came during a call of ours
            WANT = null;
            final Sim s = new Sim(null) {
                public void send(Object c, byte[] f) throws Throwable {
                    boolean first = r.nextBoolean();
                    if (first) { sends++; screen = f; }
                    if (!quiet[0] && r.nextBoolean()) {
                        for (int k = r.nextInt(3); k >= 0; k--) event(this, r, stockClear, taken, theirs);
                        quiet[0] = r.nextBoolean();
                    }
                    if (!first) { sends++; screen = f; }
                }
            };
            s.turn(67, 4, 2, 60);
            for (int i = 0; i < 120 && !quiet[0]; i++) {
                s.bd -= r.nextInt(6);
                if (s.bd <= 0) s.turn(r.nextBoolean() ? 66 : 67, 4, r.nextBoolean() ? 1 : 2, 20 + r.nextInt(150));
                if (r.nextInt(4) == 0) event(s, r, stockClear, taken, theirs);
                s.go(250);
            }
            if (quiet[0]) quiets++;
            else if (r.nextInt(3) == 0) { s.stock(CLEAR); stockClear[0] = !taken[0] && StockHold.enabled(); WANT = null; }
            else if (r.nextInt(4) == 0 && !taken[0]) { s.now += 1100; StockLanes.on(); lane(s, r.nextBoolean() ? A : B, false); stockClear[0] = false; }
            StockLanes.on();   // the switches as they are now
            s.go(9000);   // quiet: at most 8 s of a hold
            boolean ours = s.screen != null && s.screen[1] > 0 && s.screen[1] != theirs[1] && s.screen[1] != OWN[1];
            if (s.task != null || !StockHold.state().equals("idle")) left++;
            if (stockClear[0]) { cleared++; if (ours) stuck++; }
            if (taken[0] && ours) over++;
            calls += s.sends;
            if (WANT != null && WANTOWN) { own++; if (!Arrays.equals(WANT, s.screen)) ownBad++; }
            if (WANT != null && !WANTOWN) { pics++; if (s.screen == null || !lanes(WANT).equals(lanes(s.screen))) picBad++; }
        }
        System.out.println("     and " + own + " that end with the stock's own frame, " + pics + " with its picture in our slot; " + quiets + " that end with what came during a call of ours");
        eq("the stock's last frame stands: its own as it is / its picture in our slot", "0 0", ownBad + " " + picBad);
        eq("enough of those", true, own > 1500 && pics > 700 && quiets > 800);
        System.out.println("     random worlds: 14000, " + cleared + " that end with the stock's clear, " + calls + " calls of ours");
        eq("after the stock cleared and nothing is held, nothing of ours is up / ours in a taken slot / left over", "0 0 0", stuck + " " + over + " " + left);
        eq("enough of them", true, cleared > 1500 && calls > 3000);
    }

    /** what the stock sent last, if it must stand; WANTOWN: a frame of the gate's own */
    static byte[] WANT;
    /** the look of the stock's own frames here: six lanes, so ours is never taken for it */
    static final byte[] OWN = pic(3, 1, 1, 1, 1, 7);
    static boolean WANTOWN;

    static String lanes(byte[] f) {
        StringBuilder b = new StringBuilder();
        for (int k = 0; k < f[1]; k++) b.append(f[19 + 3 * k]).append(' ');
        return b.toString();
    }

    /** a lane picture of the stock behind the projection gate: stands in our slot; elsewhere it is blocked, and only a frame of the gate's own stays what it was */
    static void lane(Sim s, byte[] f, boolean taken) {
        if (!taken && s.role == MainOwner.ROLE_AA && "1".equals(s.p.get(StockLanes.PROP_ON))) { WANT = f; WANTOWN = false; } else notLane();
        s.stock(f);
    }

    static void notLane() { if (!WANTOWN) WANT = null; }

    /** one thing that happens; stockClear: the last lane frame of the stock was a clear; taken: CarPlay or the phone has the slot (their picture is up) */
    static void event(Sim s, Random r, boolean[] stockClear, boolean[] taken, byte[] theirs) {
        switch (r.nextInt(19)) {
            case 0: case 1: case 2: lane(s, A, taken[0]); stockClear[0] = false; break;
            case 3: case 4: lane(s, B, taken[0]); stockClear[0] = false; break;
            case 5: lane(s, C, taken[0]); stockClear[0] = false; break;
            case 6: case 7: case 8: case 9: case 10: WANT = null; s.stock(CLEAR); stockClear[0] = !taken[0] && StockHold.enabled(); break;   // switched off it is the code of before: a clear in nobody's slot is blocked there
            case 11: s.turn(r.nextBoolean() ? 66 : 67, 4, r.nextBoolean() ? 1 : 2, 10 + r.nextInt(150)); break;
            case 16: case 17: case 18: {   // the gate lets a frame of the stock through as it is: a picture or a clear, whoever has the slot
                byte[] g = r.nextInt(4) == 0 ? CLEAR : OWN;
                WANT = g;
                WANTOWN = true;
                stockClear[0] = false;
                s.stock(g, g, false);
                break;
            }
            case 12:   // the guidance ends, or begins again
                if (taken[0]) break;
                notLane();
                if (s.role == MainOwner.ROLE_AA) { s.role = MainOwner.ROLE_NONE; SlanesNext.release(); } else s.role = MainOwner.ROLE_AA;
                break;
            case 13:   // CarPlay takes the slot, or gives it back (clearing its own)
                WANT = null;
                if (!taken[0]) { taken[0] = true; s.role = MainOwner.ROLE_CP; s.screen = theirs; }
                else if (s.role == MainOwner.ROLE_CP) { taken[0] = false; s.role = MainOwner.ROLE_AA; s.screen = null; }
                break;
            case 14:   // the phone sends its own lanes, or none any more (two minutes ago)
                WANT = null;
                if (!taken[0] && s.role == MainOwner.ROLE_AA) { taken[0] = true; s.n = 3; s.laneAge = 0; s.screen = theirs; }
                else if (s.n > 0) { taken[0] = false; s.n = 0; s.laneAge = Long.MAX_VALUE; s.screen = null; }
                break;
            default:
                if (r.nextBoolean()) s.p.put(StockHold.PROP, r.nextBoolean() ? "0;0" : "50;5"); else { s.p.put(StockLanes.PROP_ON, r.nextInt(3) == 0 ? "" : "1"); notLane(); }
                s.now += 1100;
        }
    }

    /** the real port: NaviBar's handler and the cluster's updateLaneInfo by reflection */
    static void real() throws Exception {
        final HashMap<String, String> p = new HashMap<String, String>();
        p.put(StockLanes.PROP_ON, "1");
        p.put(StockHold.PROP, "50;1");
        final int[] bd = { 200 };
        StockLanes.reset(new StockLanes.Env() {
            public String getProp(String k) { String v = p.get(k); return v == null ? k.equals(StockLanes.PROP_PAINT_OFF) ? paintOff : "" : v; }
            public int role() { return MainOwner.ROLE_AA; }
            public StockLanes.Hint phone() { return new StockLanes.Hint("aa", 0, Long.MAX_VALUE, 67, bd[0]); }
            public long[] cur() { return null; }
            public long[] next() { return null; }
            public long nowMs() { return System.nanoTime() / 1000000L; }
            public void log(String l) { }
        });
        java.lang.reflect.Field h = NaviBar.class.getDeclaredField("handler");
        h.setAccessible(true);
        for (int i = 0; i < 2; i++) {
            Cluster c = new Cluster();
            StockHold.reset(null);
            StockHold.config("50;1");
            h.set(null, i == 0 ? null : new android.os.Handler(null));
            bd[0] = 200;
            p.put(SlanesNext.KEY_TURN, "1;" + System.nanoTime() / 1000000L + ";" + (7 + i));
            StockLanes.keep(A.clone());
            StockLanes.gate(c, null, true);
            bd[0] = 30;
            StockLanes.keep(CLEAR.clone());
            boolean waits = StockLanes.gate(c, null, true) == null;
            if (i == 0) { eq("real port, NaviBar's thread not there: not held", false, waits); continue; }
            eq("real port: held", "true 0", waits + " " + c.size());
            Thread.sleep(1600);
            eq("real port (turnHold ON, live phone, kmh=-1): still held past 1s cap", "0 held", c.size() + " " + StockHold.state());
            p.put(SlanesNext.KEY_TURN, "1;" + System.nanoTime() / 1000000L + ";" + (8 + i));
            Thread.sleep(700);
            eq("real port (turnHold ON): one updateLaneInfo with the clear on turn passed", "1 clear idle", c.size() + " " + (c.size() > 0 ? on(c.got.get(0)) : "none") + " " + StockHold.state());
        }
        // Also verify real port with turnHold kill-switch OFF still releases at 1 s cap
        p.put(StockHold.PROP_TURN_OFF, "1");
        {
            Cluster c = new Cluster();
            StockHold.reset(null);
            StockHold.config("50;1");
            h.set(null, new android.os.Handler(null));
            bd[0] = 200;
            p.put(SlanesNext.KEY_TURN, "1;" + System.nanoTime() / 1000000L + ";99");
            StockLanes.keep(A.clone());
            StockLanes.gate(c, null, true);
            bd[0] = 30;
            StockLanes.keep(CLEAR.clone());
            boolean waits = StockLanes.gate(c, null, true) == null;
            eq("real port (kill-switch OFF): held", "true 0", waits + " " + c.size());
            Thread.sleep(1600);
            eq("real port (kill-switch OFF): one updateLaneInfo with the clear after a second", "1 clear idle", c.size() + " " + (c.size() > 0 ? on(c.got.get(0)) : "none") + " " + StockHold.state());
        }
        h.set(null, null);

        // Audit r2 MED: gate() ordering check — on a new stock lane picture (different junction, fresh 0x17e6, NO cached speed),
        // StockLaneDist must emit updateRemainDis(280) BEFORE StockLanes.gate() returns the lane bytes to updateLaneInfo!
        {
            final java.util.List<String> order = new java.util.ArrayList<String>();
            final HashMap<String, String> op = new HashMap<String, String>();
            op.put(StockLanes.PROP_ON, "1");
            op.put(StockHold.PROP, "0;0");
            final long[] nowRef = { 10000L };
            StockLanes.reset(new StockLanes.Env() {
                public String getProp(String k) { String v = op.get(k); return v == null ? "" : v; }
                public int role() { return MainOwner.ROLE_AA; }
                public StockLanes.Hint phone() { return new StockLanes.Hint("aa", 0, Long.MAX_VALUE, 67, 900); }
                public long[] cur() { return null; }
                public long[] next() { return null; }
                public long nowMs() { return nowRef[0]; }
                public void log(String l) { }
            });
            StockHold.reset(null);
            StockLaneDist.reset(new StockLaneDist.Port() {
                public boolean ready() { return true; }
                public boolean post(Runnable r, long ms) { return true; }
                public void remove(Runnable r) { }
                public void sendRemainDis(Object c, int dist, int unit, int dec, int toll) { order.add("dist:" + dist); }
                public int speedKmh() { return -1; }
                public void log(String line) { }
            });
            Object fakeClu = new Object();
            StockLaneDist.onStockRemain(fakeClu, 280, 9995L, StockHold.OURS);
            StockLanes.keep(A.clone());
            byte[] out = StockLanes.gate(fakeClu, null, true);
            if (out != null) order.add("lanes:" + (out[1] & 0xff));
            eq("audit r2 MED gate order: dist:280 emitted BEFORE lanes:4 returned (no cached speed)", "[dist:280, lanes:4]", order.toString());
        }

        // Audit B ReproPass P1: early next-junction 0x17e6=600 at 25 m before turn (no new 0x17ef, no second 0x17e6)
        // must stay blue until turn passes, then immediately clear old right-turn blue & show adjusted 570->520 m distance on turn change.
        {
            paintOff = "";
            turnHoldOffDefault = "";
            final Sim2 s = new Sim2("50;5");
            s.p.put(LaneEngineV2.PROP_ON, "1");
            s.kmh = 36;
            final String[] lastDist = { "none" };
            StockLaneDist.reset(new StockLaneDist.Port() {
                public boolean ready() { return true; }
                public boolean post(Runnable r, long ms) { s.q.add(new Object[] { s.now + ms, r }); return true; }
                public void remove(Runnable r) { for (int i = s.q.size() - 1; i >= 0; i--) if (s.q.get(i)[1] == r) s.q.remove(i); }
                public void sendRemainDis(Object c, int d, int u, int dec, int t) { lastDist[0] = d == 0xffff ? "off" : (u == 0 ? d + "m" : d + "." + dec + "km"); }
                public int speedKmh() { return s.kmh; }
                public void log(String l) { }
            });
            byte[] rightOnly = pic(3, 3, 3);
            s.turn(67, 4, 2, 200);
            s.pic(rightOnly, 200);
            while (s.bd > 25) { s.bd -= 5; s.go(500); }
            StockLanes.remain(0x17e6, new int[] { 600, 0, 0, 0 });
            eq("ReproPass P1 before turn: stays right-blue 3* 3* 3*", "3* 3* 3*", on(s.screen));
            while (s.bd > 5) { s.bd -= 5; s.go(500); }
            s.go(500);
            s.turn(68, 2, 1, 1500);
            s.go(600);
            eq("ReproPass P1 right after turn: repainted white 3 3 3 (no stale blue)", "3 3 3", on(s.screen));
            eq("ReproPass P1 right after turn: distance switched to 570m", "570m", lastDist[0]);
            s.go(4700);
            eq("ReproPass P1 5s after turn: stays white 3 3 3 and counts down to 520m", "3 3 3 520m", on(s.screen) + " " + lastDist[0]);
            StockLaneDist.reset(null);
        }

        // hud_slhturn_cfg (160246): strict all-or-nothing parsing (no clamping), live apply, defaults == 30;3;5
        {
            paintOff = "1";
            eq("hud_slhturn_cfg empty -> defaults", "[30, 3, 5]", java.util.Arrays.toString(StockHold.parseTurnCfg("")));
            eq("hud_slhturn_cfg null -> defaults", "[30, 3, 5]", java.util.Arrays.toString(StockHold.parseTurnCfg(null)));
            eq("hud_slhturn_cfg TURN_CFG_DEFAULT -> defaults", "[30, 3, 5]", java.util.Arrays.toString(StockHold.parseTurnCfg(StockHold.TURN_CFG_DEFAULT)));
            eq("hud_slhturn_cfg wrong count -> ALL defaults", "[30, 3, 5]", java.util.Arrays.toString(StockHold.parseTurnCfg("40;5")));
            eq("hud_slhturn_cfg out-of-bounds moveKmh=0 -> ALL defaults (no clamp)", "[30, 3, 5]", java.util.Arrays.toString(StockHold.parseTurnCfg("40;0;10")));
            eq("hud_slhturn_cfg out-of-bounds passOverM=151 -> ALL defaults (no clamp)", "[30, 3, 5]", java.util.Arrays.toString(StockHold.parseTurnCfg("151;5;10")));
            eq("hud_slhturn_cfg out-of-bounds distReset=51 -> ALL defaults (no clamp)", "[30, 3, 5]", java.util.Arrays.toString(StockHold.parseTurnCfg("40;5;51")));
            eq("hud_slhturn_cfg valid custom", "[60, 5, 10]", java.util.Arrays.toString(StockHold.parseTurnCfg("60;5;10")));
            // Live effect: raise passOverM from 30 -> 60 -> at 20m target + 50m driven (5s @ 36km/h), still held (default 30 ends at 50m)!
            Sim s = new Sim("50;5");
            s.p.put(StockHold.PROP_TURN_CFG, "60;5;10");
            s.now += 1100; StockLanes.on();
            s.tell(); s.bd = 20; s.kmh = 36; s.silent = true;
            s.stock(A); s.stock(CLEAR);
            s.go(5500); // 55 m driven: < 20 + 60 = 80 m -> still held (whereas default passOverM=30 ended at 50 m!)
            eq("hud_slhturn_cfg custom passOverM=60 holds at 55m driven", "held", StockHold.state());
            s.go(3000); // 85 m driven >= 80 m -> ends with dist!
            eq("hud_slhturn_cfg custom passOverM=60 releases at 85m driven", "dist idle", s.hold().substring(0, 4) + " " + StockHold.state());
            // Custom moveKmh=5: 4 km/h treated as stopped (no drain!)
            Sim s2 = new Sim("50;5");
            s2.p.put(StockHold.PROP_TURN_CFG, "30;5;5");
            s2.now += 1100; StockLanes.on();
            s2.tell(); s2.bd = 20; s2.kmh = 4; s2.silent = true;
            s2.stock(A); s2.stock(CLEAR);
            s2.go(60000);
            eq("hud_slhturn_cfg custom moveKmh=5 treats 4 km/h as stopped", "held", StockHold.state());
            StockHold.configTurnCfg("");
        }

        // Audit N4 (20261230-003309): StockHold:799 else branch (again passed/replaced) MUST call arm() when !port.canSend(clu) so the repaint is not permanently lost!
        {
            String prevPaint = paintOff;
            paintOff = "";
            try {
                Sim2 s = new Sim2("50;5");
                s.now += 1100; StockLanes.on();
                s.turn(67, 4, 2, 120);
                s.stock(A); // shownTurn=67, shownSec=200 (default remain 200), shownM=120
                s.bd = 10; s.go(500);
                // Turn passes -> next turn 68 arrives with 400m; block canSend during the first tick!
                s.noCall = true;
                s.turn(68, 4, 1, 400);
                s.go(1000);
                boolean ranWhileBlocked = false;
                for (String l : s.log) if (l.contains("SLanes: again")) ranWhileBlocked = true;
                // Now unblock canSend -> if arm() was called on !canSend, watch fires and repaints!
                s.noCall = false;
                s.go(1000);
                boolean ranAfterUnblock = false;
                for (String l : s.log) if (l.contains("SLanes: again")) ranAfterUnblock = true;
                eq("Audit N4: StockHold:799 re-arms on !canSend so again-repaint is not lost", true, !ranWhileBlocked && ranAfterUnblock);
            } finally {
                paintOff = prevPaint;
            }
        }
    }
}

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
        int role = MainOwner.ROLE_AA, bt = 67, bd = 200, ev = 4, sd = 2, n;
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

        public String getProp(String k) { String v = p.get(k); return v == null ? k.equals(StockLanes.PROP_PAINT_OFF) ? paintOff : "" : v; }
        public int role() { return role; }
        public StockLanes.Hint phone() { return guide ? new StockLanes.Hint("aa", n, laneAge, bt, bd) : null; }
        public long[] cur() { return new long[] { ev, sd, bt, 0 }; }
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

    public static void main(String[] x) throws Exception {
        eq("the property name fits KitKat", true, StockHold.PROP.length() <= 31 && StockHold.PROP_CFG.length() <= 31 && StockLanes.PROP_PAINT_OFF.length() <= 31);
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

        random();
        world();
        real();
        System.out.println("StockHoldTest: " + ok + " ok, " + bad + " bad");
        if (bad > 0) System.exit(1);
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
            eq("real port: one updateLaneInfo with the clear after a second", "1 clear idle", c.size() + " " + on(c.got.get(0)) + " " + StockHold.state());
        }
        h.set(null, null);
    }
}

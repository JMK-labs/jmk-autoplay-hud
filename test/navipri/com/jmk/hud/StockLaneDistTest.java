package com.jmk.hud;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Unit tests for {@link StockLaneDist} (0x17e6 remaining distance display alongside stock lanes during AA guidance).
 * Covers quantization/clear sentinel {0xffff, 15, 15, 0}, Case 2(a)/(b), safety clears, monotonic clamping,
 * and all 8 audit repro cases (12-29):
 *  #1 Same lane graphic bytes at next junction (fresh 0x17e6 + phone / turnKey change -> resets to 590 m, NOT 0 m)
 *  #2 Out.aaRemainOwnedByNavi() requires BOTH slanes.on=1 AND ldist.off!=1
 *  #3 Unknown 0x17e6 (dm < 0) NEVER fabricates phone distance (5 km -> nothing sent / cleared)
 *  #4 CarPlay/THEIRS slot takeover via StockHold.make/clear NEVER sends updateRemainDis clear
 *  #5 Concurrent emit ordering: older 150 m never overwrites newer off
 *  #6 Zero speedKmh() Binder calls on onPicture caller thread (strictly on JMKBar tick)
 *  #7 Switch OFF (ldist.off=1): zero cluster updateLaneInfo logs
 *  #8 Log dedup + 60-lines/5-min rate cap
 */
public final class StockLaneDistTest {
    private static int ok, bad;

    private static void eq(String name, Object want, Object got) {
        if (String.valueOf(want).equals(String.valueOf(got))) {
            ok++;
        } else {
            bad++;
            System.out.println("FAIL  " + name + ": want=" + want + " got=" + got);
        }
    }

    private static final class FakePort implements StockLaneDist.Port {
        final List<String> sent = new ArrayList<String>();
        final List<String> logs = new ArrayList<String>();
        int kmh = 72; // 20 m/s
        int speedCalls;
        Runnable queued;
        long queuedDelay = -1;

        public boolean ready() { return true; }
        public boolean post(Runnable r, long ms) { queued = r; queuedDelay = ms; return true; }
        public void remove(Runnable r) { if (queued == r) queued = null; }

        public void sendRemainDis(Object cluster, int dist, int unit, int dec, int toll) {
            synchronized (sent) { sent.add(dist + "/" + unit + "/" + dec + "/" + toll); }
        }

        public int speedKmh() {
            speedCalls++;
            return kmh;
        }

        public void log(String line) {
            synchronized (logs) { logs.add(line); }
        }
    }

    private static byte[] frame(int lanes, int arrow0) {
        byte[] f = new byte[StockLanes.FRAME_MIN];
        f[0] = (byte) 0xf1;
        f[1] = (byte) lanes;
        f[3] = 0x05;
        f[19] = (byte) arrow0;
        return f;
    }

    public static void main(String[] args) throws Exception {
        // 1. Quantization & encoding (stock NavigationCluster: 0=METER, 1=KILOMETER; LeafiaGuide.OFF={65535,15,15,0})
        eq("encode <0 clear (LeafiaGuide.OFF)", "[65535, 15, 15, 0]", Arrays.toString(StockLaneDist.encode(-1)));
        eq("encode 0m", "[0, 0, 0, 0]", Arrays.toString(StockLaneDist.encode(0)));
        eq("encode 9m -> 0m", "[0, 0, 0, 0]", Arrays.toString(StockLaneDist.encode(9)));
        eq("encode 284m -> 280m", "[280, 0, 0, 0]", Arrays.toString(StockLaneDist.encode(284)));
        eq("encode 280m -> 280m", "[280, 0, 0, 0]", Arrays.toString(StockLaneDist.encode(280)));
        eq("encode 999m -> 990m", "[990, 0, 0, 0]", Arrays.toString(StockLaneDist.encode(999)));
        eq("encode 1000m -> 1.0km", "[1, 1, 0, 0]", Arrays.toString(StockLaneDist.encode(1000)));
        eq("encode 1299m -> 1.2km", "[1, 1, 2, 0]", Arrays.toString(StockLaneDist.encode(1299)));
        eq("encode 2500m -> 2.5km", "[2, 1, 5, 0]", Arrays.toString(StockLaneDist.encode(2500)));

        final Object clu = new Object();
        final byte[] picA = frame(3, 1);
        final byte[] picB = frame(4, 3);

        // 2. Case 2(a) phone distance + send-on-change dedup
        FakePort p = new FakePort();
        StockLaneDist.reset(p);
        StockLaneDist.onPicture(clu, picA, 289, 285, 1000L, true, 1000L);
        eq("2a initial 289 -> 280m", "[280/0/0/0]", p.sent);
        StockLaneDist.onTick(clu, StockHold.OURS, 282, true, 1500L);
        eq("2a same 10m bucket sends nothing", 1, p.sent.size());
        StockLaneDist.onTick(clu, StockHold.OURS, 279, true, 2000L);
        eq("2a new 10m bucket sends 270m", "[280/0/0/0, 270/0/0/0]", p.sent);
        StockLaneDist.onPicture(clu, picB, 1480, 1470, 3000L, true, 3000L);
        StockLaneDist.onTick(clu, StockHold.OURS, 1420, true, 3500L);
        StockLaneDist.onTick(clu, StockHold.OURS, 1390, true, 4000L);
        eq("2a >=1km 0.1km step dedup", "[280/0/0/0, 270/0/0/0, 1/1/4/0, 1/1/3/0]", p.sent);

        // 3. Audit #6 (MED): Case 2(b) NEVER calls speedKmh() on onPicture caller thread!
        //    When JMKBar cached speed is absent -> posts immediate 0ms tick on JMKBar thread; when fresh -> uses cache synchronously.
        p = new FakePort();
        p.kmh = 72; // 20 m/s
        StockLaneDist.reset(p);
        StockLaneDist.onPicture(clu, picA, 900, 300, 1000L, false, 1500L);
        eq("audit#6 onPicture makes ZERO Binder speedKmh calls on caller thread", 0, p.speedCalls);
        eq("audit#6 without cached speed schedules immediate 0ms JMKBar tick", 0L, p.queuedDelay);
        eq("audit r2 MED: fresh 0x17e6 emits 300m immediately before lanes even without cached speed", "[300/0/0/0]", p.sent);
        // Now JMKBar tick runs (reads speed=72 on JMKBar thread -> 300 - 10 = 290 m)
        StockLaneDist.onTick(clu, StockHold.OURS, 900, false, 1500L);
        eq("audit#6 JMKBar tick read speed once", 1, p.speedCalls);
        eq("2b decrements from receipt time (300 - 10 = 290m)", "[300/0/0/0, 290/0/0/0]", p.sent);
        // 500 ms later at 72 km/h (10 m) -> 280 m
        StockLaneDist.onTick(clu, StockHold.OURS, 890, false, 2000L);
        eq("2b tick -10m -> 280m", "[300/0/0/0, 290/0/0/0, 280/0/0/0]", p.sent);
        // Standstill (2 km/h < MOVE_KMH=3) -> stays 280 m, no send
        p.kmh = 2;
        StockLaneDist.onTick(clu, StockHold.OURS, 890, false, 7000L);
        eq("2b standstill (<3 km/h) does not drain", 3, p.sent.size());
        // Resume 36 km/h (10 m/s), 1 s -> 270 m
        p.kmh = 36;
        StockLaneDist.onTick(clu, StockHold.OURS, 880, false, 8000L);
        eq("2b resume 36 km/h 1s -> 270m", "[300/0/0/0, 290/0/0/0, 280/0/0/0, 270/0/0/0]", p.sent);

        // 4. Case 2(b) unknown speed (<0) -> clears {0xffff, 15, 15, 0}
        p.kmh = -1;
        StockLaneDist.onTick(clu, StockHold.OURS, 870, false, 8500L);
        eq("2b unknown speed clears distance", "[300/0/0/0, 290/0/0/0, 280/0/0/0, 270/0/0/0, 65535/15/15/0]", p.sent);
        eq("2b sentValid=false after clear", false, StockLaneDist.isSentValid());
        StockLaneDist.onTick(clu, StockHold.OURS, 860, false, 9000L);
        eq("2b no duplicate clear spam", 5, p.sent.size());

        // 5. Case 2(b) fresh stock 0x17e6 jumps UP mid-picture -> clears {0xffff, 15, 15, 0}
        p = new FakePort();
        p.kmh = 72;
        StockLaneDist.reset(p);
        StockLaneDist.recordSpeedFromBar(72, 1000L); // JMKBar cached speed fresh -> synchronous emit with 0 caller speed calls
        StockLaneDist.onPicture(clu, picA, 900, 250, 1000L, false, 1000L);
        eq("audit#6 fresh cached speed -> 0 caller speed calls", 0, p.speedCalls);
        StockLaneDist.onTick(clu, StockHold.OURS, 880, false, 2000L); // 230 m
        StockLaneDist.onStockRemain(clu, 400, 2200L, StockHold.OURS); // jumped UP from 230 -> 400!
        eq("2b stock jump UP clears distance", "[250/0/0/0, 230/0/0/0, 65535/15/15/0]", p.sent);

        // 6. Monotonic across (a) <-> (b) switch on SAME junction (never jumps upward),
        //    AND Audit #1 (HIGH): SAME lane graphic bytes at NEXT junction resets floor cleanly (NOT stuck at 0 m!)
        p = new FakePort();
        p.kmh = 36;
        StockLaneDist.reset(p);
        StockLaneDist.recordSpeedFromBar(36, 1000L);
        StockLaneDist.onPicture(clu, picA, 220, 260, 1000L, true, false, 10L, 1000L); // junction turn 10 at 220 m
        StockLaneDist.onTick(clu, StockHold.OURS, 200, true, 3000L);                  // 200 m
        // Same junction re-evaluated as (b) with stock dm=260 m (phone NOT jumped, same turn 10) -> stays 200 m!
        StockLaneDist.recordSpeedFromBar(36, 3000L);
        StockLaneDist.onPicture(clu, picA, 200, 260, 3000L, false, true, 10L, 3000L);
        eq("same junction (a)->(b) never jumps up", "[220/0/0/0, 200/0/0/0]", p.sent);
        // Same junction switches back to (a) with noisy phone bd=350 m on tick -> still clamped at 200 m!
        StockLaneDist.onTick(clu, StockHold.OURS, 350, true, 3500L);
        eq("same junction (b)->(a) tick never jumps up", "[220/0/0/0, 200/0/0/0]", p.sent);
        // Audit #1 REPRO: car reaches 60 m -> turns -> NEXT junction has IDENTICAL picA bytes + fresh 0x17e6=585 + phone=590!
        StockLaneDist.onTick(clu, StockHold.OURS, 60, true, 5000L);
        StockLaneDist.onPicture(clu, picA, 590, 585, 6000L, true, false, 10L, 6000L); // even with same turnKey!
        eq("audit#1 next junction identical graphic + fresh 0x17e6=585/phone=590 resets (NOT 0m!)", "[220/0/0/0, 200/0/0/0, 60/0/0/0, 590/0/0/0]", p.sent);
        // Audit #1 variant: turnKey changed (10 -> 11) with identical picA bytes -> resets floor cleanly!
        StockLaneDist.onTick(clu, StockHold.OURS, 20, true, 9000L);
        StockLaneDist.onPicture(clu, picA, 430, 425, 10000L, true, false, 11L, 10000L);
        eq("audit#1 turnKey change resets floor on identical graphic", "[220/0/0/0, 200/0/0/0, 60/0/0/0, 590/0/0/0, 20/0/0/0, 430/0/0/0]", p.sent);

        // 7. Audit #3 (HIGH): Unknown 0x17e6 (dm < 0) NEVER fabricates phone distance (e.g. 5 km)!
        StockLanes.Hint farHint = new StockLanes.Hint("aa", 0, Long.MAX_VALUE, 1, 5000);
        eq("audit#3 isSameJunction with dm=-1 and early=false MUST be false", false, StockLanes.isSameJunction(farHint, -1, false));
        eq("audit#3 isSameJunction with dm=-1 and early=true MUST be false", false, StockLanes.isSameJunction(farHint, -1, true));
        eq("audit#3 isSameJunction with confirmed matching dm=5020 is true", true, StockLanes.isSameJunction(farHint, 5020, false));
        p = new FakePort();
        StockLaneDist.reset(p);
        StockLaneDist.onPicture(clu, picA, 5000, -1, Long.MIN_VALUE, StockLanes.isSameJunction(farHint, -1, false), false, 12L, 1000L);
        eq("audit#3 unknown 0x17e6 with 5km phone turn sends NOTHING (no fabricated 5.0 km)", "[]", p.sent);

        // 8. Audit #2 (HIGH): Out.aaRemainOwnedByNavi() requires BOTH slanes.on=1 AND ldist.off!=1
        final String[] propSlanes = {""};
        final String[] propLdistOff = {""};
        Trig.Env savedTrigEnv = Trig.env;
        try {
            Trig.env = new Trig.Env() {
                public String prop(String k) {
                    if (StockLanes.PROP_ON.equals(k)) return propSlanes[0];
                    if (StockLaneDist.PROP_OFF.equals(k)) return propLdistOff[0];
                    return "";
                }
                public long now() { return 1000L; }
                public int kmh() { return -1; }
            };
            propSlanes[0] = ""; propLdistOff[0] = "";
            eq("audit#2 slanes OFF -> aaRemainOwnedByNavi=false (GPM untouched)", false, Out.aaRemainOwnedByNavi());
            propSlanes[0] = "1"; propLdistOff[0] = "";
            eq("audit#2 slanes ON + ldist default ON -> aaRemainOwnedByNavi=true", true, Out.aaRemainOwnedByNavi());
            propSlanes[0] = "1"; propLdistOff[0] = "1";
            eq("audit#2 slanes ON + ldist OFF -> aaRemainOwnedByNavi=false", false, Out.aaRemainOwnedByNavi());
        } finally {
            Trig.env = savedTrigEnv;
        }

        // 9. Slot safety + Audit #4 (MED): THEIRS (CarPlay/stock) NEVER receives clear
        p = new FakePort();
        StockLaneDist.reset(p);
        StockLaneDist.onPicture(clu, picA, 180, 180, 1000L, true, 1000L);
        StockLaneDist.onTick(clu, StockHold.THEIRS, 170, true, 1500L);
        eq("THEIRS never sends clear over CarPlay/stock", "[180/0/0/0]", p.sent);
        eq("THEIRS resets sentValid", false, StockLaneDist.isSentValid());

        p = new FakePort();
        StockLaneDist.reset(p);
        StockLaneDist.onPicture(clu, picA, 180, 180, 1000L, true, 1000L);
        StockLaneDist.onClear(clu, StockHold.NOBODY);
        StockLaneDist.onClear(clu, StockHold.NOBODY);
        eq("NOBODY/clear emits clear once ({65535,15,15,0})", "[180/0/0/0, 65535/15/15/0]", p.sent);

        // 10. Audit #5 (MED): Concurrent ordered emit — slower older send NEVER overwrites newer off!
        final CountDownLatch enteredSend = new CountDownLatch(1);
        final CountDownLatch releaseSend = new CountDownLatch(1);
        final List<String> concSent = new ArrayList<String>();
        StockLaneDist.Port slowPort = new StockLaneDist.Port() {
            public boolean ready() { return false; }
            public boolean post(Runnable r, long ms) { return false; }
            public void remove(Runnable r) { }
            public int speedKmh() { return 50; }
            public void log(String line) { }
            public void sendRemainDis(Object c, int dist, int unit, int dec, int toll) {
                if (dist == 200) {
                    enteredSend.countDown();
                    try { releaseSend.await(2, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
                }
                synchronized (concSent) { concSent.add(dist + "/" + unit + "/" + dec + "/" + toll); }
            }
        };
        StockLaneDist.reset(slowPort);
        Thread t1 = new Thread(new Runnable() { public void run() {
            StockLaneDist.onPicture(clu, picA, 200, 200, 1000L, true, 1000L);
        }});
        t1.start();
        eq("audit#5 t1 entered sendRemainDis(200)", true, enteredSend.await(2, TimeUnit.SECONDS));
        // While t1 holds SEND_LOCK on 200m, t2 queues 150m and t3 queues off (clear); t2 is superseded by t3!
        Thread t2 = new Thread(new Runnable() { public void run() {
            StockLaneDist.onTick(clu, StockHold.OURS, 150, true, 1500L);
        }});
        t2.start();
        Thread.sleep(30);
        Thread t3 = new Thread(new Runnable() { public void run() {
            StockLaneDist.onClear(clu, StockHold.NOBODY);
        }});
        t3.start();
        Thread.sleep(30);
        releaseSend.countDown();
        t1.join(2000); t2.join(2000); t3.join(2000);
        eq("audit#5 last emitted value is ALWAYS off (65535/15/15/0), never stale 150m", "65535/15/15/0", concSent.get(concSent.size() - 1));

        // 11. Kill-switch + Audit #7 (LOW): OFF emits zero updateLaneInfo logs
        p = new FakePort();
        StockLaneDist.reset(p);
        StockLaneDist.onPicture(clu, picA, 180, 180, 1000L, true, 1000L);
        StockLaneDist.config("1");
        int logsBeforeOff = p.logs.size();
        StockLaneDist.onTick(clu, StockHold.OURS, 170, true, 1500L);
        StockLaneDist.onPicture(clu, picB, 160, 160, 2000L, true, 2000L);
        int logsAfterClear = p.logs.size();
        StockLaneDist.logClusterLanes(3);
        StockLaneDist.logClusterLanes(0);
        eq("kill-switch clears once and stops further sends", "[180/0/0/0, 65535/15/15/0]", p.sent);
        eq("audit#7 OFF emits ZERO cluster updateLaneInfo logs", logsAfterClear, p.logs.size());
        eq("sanity logsBeforeOff > 0", true, logsBeforeOff > 0);

        // 12. Audit #8 (LOW): log dedup on unchanged updateLaneInfo + 60-line/5-min cap (900m approach)
        p = new FakePort();
        StockLaneDist.reset(p);
        StockLaneDist.onPicture(clu, picA, 900, 900, 1000L, true, 1000L);
        StockLaneDist.logClusterLanes(3);
        StockLaneDist.logClusterLanes(3); // duplicate (3, 900,0,0,0) -> suppressed
        eq("audit#8 duplicate logClusterLanes suppressed", 2, p.logs.size()); // 1 remainDis + 1 updateLaneInfo
        for (int m = 890; m >= 0; m -= 10) {
            StockLaneDist.onTick(clu, StockHold.OURS, m, true, 1000L + (900 - m) * 50L);
            StockLaneDist.logClusterLanes(3);
        }
        eq("audit#8 900m approach strictly capped at <= 60 log lines in 5 min", true, p.logs.size() <= StockLaneDist.LOG_MAX);

        // 13. New graphic forces updateRemainDis even on same quantized value; unknown clears previous
        p = new FakePort();
        StockLaneDist.reset(p);
        StockLaneDist.onPicture(clu, picA, 250, 250, 1000L, true, 1000L);
        StockLaneDist.onPicture(clu, picB, 250, 250, 1500L, true, 1500L);
        eq("new graphic forces updateRemainDis before new lane frame even on same value", "[250/0/0/0, 250/0/0/0]", p.sent);
        StockLaneDist.onPicture(clu, picA, -1, -1, Long.MIN_VALUE, false, 2000L);
        eq("new graphic with unknown distance clears previous distance", "[250/0/0/0, 250/0/0/0, 65535/15/15/0]", p.sent);
        eq("lastSentSummary is off after clear", "off", StockLaneDist.lastSentSummary());

        // 14. Audit r2 MED repro: different junction (sameJunc=false), fresh 0x17e6 (5 ms old), NO cached speed in last 5 s ->
        //     must emit fresh stock distance IMMEDIATELY BEFORE lanes (zero Binder calls on stock thread),
        //     and if JMKBar tick still sees unknown speed (-1), clear on that tick.
        p = new FakePort();
        p.kmh = -1;
        StockLaneDist.reset(p);
        StockLaneDist.onPicture(clu, picA, 900, 280, 9995L, false, 10000L);
        eq("audit r2 MED: fresh stock 280m sent immediately without cached speed", "[280/0/0/0]", p.sent);
        eq("audit r2 MED: zero speedKmh Binder calls on stock caller thread", 0, p.speedCalls);
        eq("audit r2 MED: immediate 0ms JMKBar tick armed", 0L, p.queuedDelay);
        StockLaneDist.onTick(clu, StockHold.OURS, 900, false, 10010L);
        eq("audit r2 MED: next JMKBar tick with still-unknown speed clears distance", "[280/0/0/0, 65535/15/15/0]", p.sent);

        // Same repro when JMKBar tick DOES get speed (36 km/h = 10 m/s): keeps & decrements cleanly!
        p = new FakePort();
        p.kmh = 36;
        StockLaneDist.reset(p);
        StockLaneDist.onPicture(clu, picA, 900, 280, 9995L, false, 10000L);
        eq("audit r2 MED (speed available on tick): emits 280m immediately", "[280/0/0/0]", p.sent);
        eq("audit r2 MED (speed available on tick): zero speedKmh on caller thread", 0, p.speedCalls);
        StockLaneDist.onTick(clu, StockHold.OURS, 900, false, 12000L);   // 2.0s * 10 m/s = 20m -> 260m
        eq("audit r2 MED (speed available on tick): decrements to 260m", "[280/0/0/0, 260/0/0/0]", p.sent);

        // 15. HUD 1.0.4 (20261229-021233): Same-picture next-junction distance continuation (pure value delta, zero time judgement)
        StockLanes.Env savedSlEnv = StockLanes.env;
        final StockLanes.Hint[] mockPhone = { new StockLanes.Hint("aa", 0, Long.MAX_VALUE, 1, 900) };
        final long[] mockNow = { 1000L };
        final String[] mockTurn = { "" };
        try {
            StockLanes.env = new StockLanes.Env() {
                public String getProp(String k) {
                    if (StockLanes.PROP_ON.equals(k)) return "1";
                    if (SlanesNext.KEY_TURN.equals(k)) return mockTurn[0];
                    return "";
                }
                public int role() { return MainOwner.ROLE_AA; }
                public StockLanes.Hint phone() { return mockPhone[0]; }
                public long[] cur() { return null; }
                public long[] next() { return null; }
                public long nowMs() { return mockNow[0]; }
                public void log(String s) { }
            };

            // 15a: Same picture + MODE_STOCK 30 -> 400 (moving) continues at 400, counts down, logs next-junc
            p = new FakePort();
            p.kmh = 36; // 10 m/s
            StockLaneDist.reset(p);
            StockLaneDist.recordSpeedFromBar(36, 1000L);
            StockLaneDist.onStockRemain(clu, 30, 1000L, StockHold.OURS);
            StockLaneDist.onPicture(clu, picA, 900, 30, 1000L, false, true, 1L, 1000L);
            mockNow[0] = 1500L;
            StockLaneDist.onStockRemain(clu, 400, 1500L, StockHold.OURS);
            eq("15a: 30->400 moving continues at 400m", "[30/0/0/0, 400/0/0/0]", p.sent);
            boolean hasNextJuncLog = false;
            for (String l : p.logs) if (l.contains("SLanes: dist next-junc 30->400")) hasNextJuncLog = true;
            eq("15a: logs SLanes: dist next-junc 30->400", true, hasNextJuncLog);
            mockNow[0] = 2500L;
            StockLaneDist.onTick(clu, StockHold.OURS, 890, false, 2500L); // 1s * 10m/s -> 390
            eq("15a: continues counting down to 390m", "[30/0/0/0, 400/0/0/0, 390/0/0/0]", p.sent);

            // 15b: Same picture + ambiguous small jump 30 -> 45 (+15m < 100m) clears
            p = new FakePort();
            p.kmh = 36;
            StockLaneDist.reset(p);
            StockLaneDist.recordSpeedFromBar(36, 1000L);
            StockLaneDist.onStockRemain(clu, 30, 1000L, StockHold.OURS);
            StockLaneDist.onPicture(clu, picA, 900, 30, 1000L, false, true, 1L, 1000L);
            mockNow[0] = 1500L;
            StockLaneDist.onStockRemain(clu, 45, 1500L, StockHold.OURS);
            eq("15b: ambiguous 30->45 clears distance", "[30/0/0/0, 65535/15/15/0]", p.sent);

            // 15c: 30 -> 400 jump, then 0.5s later SAME picture arrives -> does NOT double-start or re-emit 400
            p = new FakePort();
            p.kmh = 36;
            StockLaneDist.reset(p);
            StockLaneDist.recordSpeedFromBar(36, 1000L);
            StockLaneDist.onStockRemain(clu, 30, 1000L, StockHold.OURS);
            StockLaneDist.onPicture(clu, picA, 900, 30, 1000L, false, true, 1L, 1000L);
            mockNow[0] = 1500L;
            StockLaneDist.onStockRemain(clu, 400, 1500L, StockHold.OURS);
            int logsAfterJump = 0;
            for (String l : p.logs) if (l.contains("SLanes: dist next-junc")) logsAfterJump++;
            mockNow[0] = 2000L;
            StockLaneDist.recordSpeedFromBar(36, 2000L);
            StockLaneDist.onPicture(clu, picA, 895, 400, 1500L, false, true, 1L, 2000L); // same pic 0.5s later with already-consumed 1500L 0x17e6
            eq("15c: same pic 0.5s later does NOT re-emit 400 (drains to 390/395 cleanly)", "[30/0/0/0, 400/0/0/0, 390/0/0/0]", p.sent);
            int logsAfterSamePic = 0;
            for (String l : p.logs) if (l.contains("SLanes: dist next-junc")) logsAfterSamePic++;
            eq("15c: single next-junc log (not doubled)", "1 1", logsAfterJump + " " + logsAfterSamePic);

            // 15d: after picA clears, DIFFERENT picture picB with fresh 0x17e6=380 cleanly starts at 380m
            StockLaneDist.onClear(clu, StockHold.OURS);
            mockNow[0] = 2500L;
            StockLaneDist.recordSpeedFromBar(36, 2500L);
            StockLaneDist.onStockRemain(clu, 380, 2500L, StockHold.OURS);
            int dm15d = StockLaneDist.latestStockM(2500L);
            eq("15d: fresh 380m after clear available for picB", 380, dm15d);
            StockLaneDist.onPicture(clu, picB, 885, dm15d, StockLaneDist.latestStockAt(), false, true, 1L, 2500L);
            eq("15d: different picture cleanly starts at 380m", "[30/0/0/0, 400/0/0/0, 390/0/0/0, 65535/15/15/0, 380/0/0/0]", p.sent);

            // 15e: Stationary (kmh=0) + 30 -> 400 -> clears (never promotes while stopped)
            p = new FakePort();
            p.kmh = 0;
            StockLaneDist.reset(p);
            StockLaneDist.recordSpeedFromBar(0, 1000L);
            StockLaneDist.onStockRemain(clu, 30, 1000L, StockHold.OURS);
            StockLaneDist.onPicture(clu, picA, 900, 30, 1000L, false, true, 1L, 1000L);
            mockNow[0] = 1500L;
            StockLaneDist.onStockRemain(clu, 400, 1500L, StockHold.OURS);
            eq("15e: stationary 30->400 clears instead of promoting", "[30/0/0/0, 65535/15/15/0]", p.sent);

            // 15f: Unknown speed (kmh=-1) + 30 -> 400 -> clears (never freezes un-decrementable distance)
            p = new FakePort();
            p.kmh = -1;
            StockLaneDist.reset(p);
            StockLaneDist.onStockRemain(clu, 30, 1000L, StockHold.OURS);
            StockLaneDist.onPicture(clu, picA, 900, 30, 1000L, false, true, 1L, 1000L); // emits 30 immediately
            mockNow[0] = 1500L;
            StockLaneDist.onStockRemain(clu, 400, 1500L, StockHold.OURS);
            eq("15f: unknown speed 30->400 clears instead of freezing", "[30/0/0/0, 65535/15/15/0]", p.sent);

            // 15g (audit C): MODE_PHONE with ONLY real ticks (never priming recordSpeedFromBar manually!),
            //      car at 36 km/h over >5s (7s = 14 ticks), stock jumps alone 30->400 -> switches to MODE_STOCK 400 and counts down!
            mockNow[0] = 1000L;
            mockPhone[0] = new StockLanes.Hint("aa", 0, Long.MAX_VALUE, 1, 100);
            p = new FakePort();
            p.kmh = 36;
            StockLaneDist.reset(p);
            StockLaneDist.onStockRemain(clu, 100, mockNow[0], StockHold.OURS);
            StockLaneDist.onPicture(clu, picA, 100, StockLaneDist.latestStockM(mockNow[0]), StockLaneDist.latestStockAt(), true, false, 1L, mockNow[0]);
            eq("15g: starts in MODE_PHONE", StockLaneDist.MODE_PHONE, StockLaneDist.activeMode());
            for (int ti = 0; ti < 14; ti++) {
                mockNow[0] += 500L;
                mockPhone[0] = new StockLanes.Hint("aa", 0, Long.MAX_VALUE, 1, 100 - 5 * (ti + 1));
                Runnable r = p.queued;
                p.queued = null;
                if (r != null) r.run();
            }
            int sentBeforeJump = p.sent.size();
            mockNow[0] += 100L;
            StockLaneDist.onStockRemain(clu, 400, mockNow[0], StockHold.OURS);
            for (int ti = 0; ti < 4; ti++) {
                mockNow[0] += 500L;
                Runnable r = p.queued;
                p.queued = null;
                if (r != null) r.run();
            }
            eq("15g (audit C): MODE_PHONE tick-only 30->400 switches to MODE_STOCK and counts down", "[400/0/0/0, 390/0/0/0, 380/0/0/0]", p.sent.subList(sentBeforeJump, p.sent.size()));
            eq("15g: activeMode is now MODE_STOCK", StockLaneDist.MODE_STOCK, StockLaneDist.activeMode());
            boolean hasP2S = false;
            for (String l : p.logs) if (l.contains("SLanes: dist next-junc 30->400 mode=phone->stock")) hasP2S = true;
            eq("15g: logs mode=phone->stock", true, hasP2S);

            // 15i (audit A): 500 m said for picA; 10 s later a NEW picB with NO 0x17e6 of its own -> clears (never attaches 400 m!)
            mockNow[0] = 50000L;
            mockPhone[0] = new StockLanes.Hint("aa", 0, Long.MAX_VALUE, 1, 3000);
            p = new FakePort();
            p.kmh = 36;
            StockLaneDist.reset(p);
            StockLaneDist.recordSpeedFromBar(36, mockNow[0]);
            StockLaneDist.onStockRemain(clu, 500, mockNow[0], StockHold.OURS);
            int dmA1 = StockLaneDist.latestStockM(mockNow[0]);
            StockLaneDist.onPicture(clu, picA, 3000, dmA1, StockLaneDist.latestStockAt(), StockLanes.isSameJunction(mockPhone[0], dmA1, false), false, 1L, mockNow[0]);
            mockNow[0] += 10000L;
            StockLaneDist.recordSpeedFromBar(36, mockNow[0]);
            int kA = p.sent.size();
            int dmA2 = StockLaneDist.latestStockM(mockNow[0]);
            eq("15i (audit A): latestStockM returns -1 for already-owned 0x17e6", -1, dmA2);
            StockLaneDist.onPicture(clu, picB, 3000, dmA2, StockLaneDist.latestStockAt(), StockLanes.isSameJunction(mockPhone[0], dmA2, false), false, 1L, mockNow[0]);
            eq("15i (audit A): new pic 10s later without 0x17e6 clears instead of showing 400m", "[65535/15/15/0]", p.sent.subList(kA, p.sent.size()));

            // 15j (audit B): 500 m for picA; 25 s later new picB while phone happens to be 500 m -> clears (never false same-junction!)
            mockNow[0] = 100000L;
            mockPhone[0] = new StockLanes.Hint("aa", 0, Long.MAX_VALUE, 1, 3000);
            p = new FakePort();
            p.kmh = 36;
            StockLaneDist.reset(p);
            StockLaneDist.recordSpeedFromBar(36, mockNow[0]);
            StockLaneDist.onStockRemain(clu, 500, mockNow[0], StockHold.OURS);
            int dmB1 = StockLaneDist.latestStockM(mockNow[0]);
            StockLaneDist.onPicture(clu, picA, 3000, dmB1, StockLaneDist.latestStockAt(), StockLanes.isSameJunction(mockPhone[0], dmB1, false), false, 1L, mockNow[0]);
            mockNow[0] += 25000L;
            mockPhone[0] = new StockLanes.Hint("aa", 0, Long.MAX_VALUE, 1, 500);
            StockLaneDist.recordSpeedFromBar(36, mockNow[0]);
            int kB = p.sent.size();
            int dmB2 = StockLaneDist.latestStockM(mockNow[0]);
            eq("15j (audit B): latestStockM returns -1 for 25s-old owned 0x17e6", -1, dmB2);
            StockLaneDist.onPicture(clu, picB, 500, dmB2, StockLaneDist.latestStockAt(), StockLanes.isSameJunction(mockPhone[0], dmB2, false), false, 1L, mockNow[0]);
            eq("15j (audit B): new pic 25s later clears even when phone=500m", "[65535/15/15/0]", p.sent.subList(kB, p.sent.size()));

            // 15k (audit E): picture arrives FIRST, then 0x17e6=300 arrives 200 ms later -> starts MODE_STOCK and counts down!
            mockNow[0] = 150000L;
            mockPhone[0] = new StockLanes.Hint("aa", 0, Long.MAX_VALUE, 1, 3000);
            p = new FakePort();
            p.kmh = 36;
            StockLaneDist.reset(p);
            StockLaneDist.recordSpeedFromBar(36, mockNow[0]);
            int dmE = StockLaneDist.latestStockM(mockNow[0]);
            StockLaneDist.onPicture(clu, picA, 3000, dmE, StockLaneDist.latestStockAt(), StockLanes.isSameJunction(mockPhone[0], dmE, false), false, 1L, mockNow[0]);
            mockNow[0] += 200L;
            StockLaneDist.onStockRemain(clu, 300, mockNow[0], StockHold.OURS);
            for (int ti = 0; ti < 4; ti++) {
                mockNow[0] += 500L;
                Runnable r = p.queued;
                p.queued = null;
                if (r != null) r.run();
            }
            eq("15k (audit E): picture first then 0x17e6 200ms later emits and counts down", "[300/0/0/0, 290/0/0/0, 280/0/0/0]", p.sent);

            // 15l (audit F): 30 m -> picA -> jump 400 m -> 100 ms later new picB -> continues cleanly at 400 -> 390!
            mockNow[0] = 200000L;
            mockPhone[0] = new StockLanes.Hint("aa", 0, Long.MAX_VALUE, 1, 3000);
            p = new FakePort();
            p.kmh = 36;
            StockLaneDist.reset(p);
            StockLaneDist.recordSpeedFromBar(36, mockNow[0]);
            StockLaneDist.onStockRemain(clu, 30, mockNow[0], StockHold.OURS);
            int dmF1 = StockLaneDist.latestStockM(mockNow[0]);
            StockLaneDist.onPicture(clu, picA, 3000, dmF1, StockLaneDist.latestStockAt(), StockLanes.isSameJunction(mockPhone[0], dmF1, false), false, 1L, mockNow[0]);
            mockNow[0] += 500L;
            StockLaneDist.recordSpeedFromBar(36, mockNow[0]);
            StockLaneDist.onStockRemain(clu, 400, mockNow[0], StockHold.OURS);
            mockNow[0] += 100L;
            int dmF2 = StockLaneDist.latestStockM(mockNow[0]);
            eq("15l (audit F): jumped 400m stays available for incoming new picB", 400, dmF2);
            StockLaneDist.onPicture(clu, picB, 3000, dmF2, StockLaneDist.latestStockAt(), StockLanes.isSameJunction(mockPhone[0], dmF2, false), false, 1L, mockNow[0]);
            mockNow[0] += 500L;
            Runnable rF = p.queued;
            p.queued = null;
            if (rF != null) rF.run();
            eq("15l (audit F): new picB continues from 400m without clearing", "[30/0/0/0, 400/0/0/0, 390/0/0/0]", p.sent);

            // 15m (audit F2): 30 -> picA -> jump 400 -> TICK intervenes -> new picB -> continues 400->390->380 (identical to F, never clears!)
            mockNow[0] = 250000L;
            mockPhone[0] = new StockLanes.Hint("aa", 0, Long.MAX_VALUE, 1, 3000);
            p = new FakePort();
            p.kmh = 36;
            StockLaneDist.reset(p);
            StockLaneDist.recordSpeedFromBar(36, mockNow[0]);
            StockLaneDist.onStockRemain(clu, 30, mockNow[0], StockHold.OURS);
            int dmF2a = StockLaneDist.latestStockM(mockNow[0]);
            StockLaneDist.onPicture(clu, picA, 3000, dmF2a, StockLaneDist.latestStockAt(), false, false, 1L, mockNow[0]);
            mockNow[0] += 450L;
            StockLaneDist.recordSpeedFromBar(36, mockNow[0]);
            StockLaneDist.onStockRemain(clu, 400, mockNow[0], StockHold.OURS);
            mockNow[0] += 50L;
            Runnable rF2t = p.queued; p.queued = null; if (rF2t != null) rF2t.run();
            mockNow[0] += 50L;
            int dmF2b = StockLaneDist.latestStockM(mockNow[0]);
            eq("15m (audit F2): tick between 400 and picB keeps 400 available", 400, dmF2b);
            StockLaneDist.onPicture(clu, picB, 3000, dmF2b, StockLaneDist.latestStockAt(), false, false, 1L, mockNow[0]);
            for (int ti = 0; ti < 3; ti++) {
                mockNow[0] += 500L;
                Runnable r = p.queued; p.queued = null; if (r != null) r.run();
            }
            eq("15m (audit F2): tick between jump and picB continues 400->390->380", "[30/0/0/0, 400/0/0/0, 390/0/0/0, 380/0/0/0]", p.sent);

            // 15n (audit G0 & G1): ambiguous rise 30 -> 120 (clears picA), then picB -> BOTH without tick (G0) and with tick (G1) give identical 110->100!
            List<String> gRes = new ArrayList<String>();
            for (int g = 0; g < 2; g++) {
                mockNow[0] = 300000L + g * 20000L;
                mockPhone[0] = new StockLanes.Hint("aa", 0, Long.MAX_VALUE, 1, 3000);
                p = new FakePort();
                p.kmh = 36;
                StockLaneDist.reset(p);
                StockLaneDist.recordSpeedFromBar(36, mockNow[0]);
                StockLaneDist.onStockRemain(clu, 30, mockNow[0], StockHold.OURS);
                int dmGa = StockLaneDist.latestStockM(mockNow[0]);
                StockLaneDist.onPicture(clu, picA, 3000, dmGa, StockLaneDist.latestStockAt(), false, false, 1L, mockNow[0]);
                mockNow[0] += 450L;
                StockLaneDist.recordSpeedFromBar(36, mockNow[0]);
                StockLaneDist.onStockRemain(clu, 120, mockNow[0], StockHold.OURS);
                mockNow[0] += 50L;
                if (g == 1) { Runnable rGt = p.queued; p.queued = null; if (rGt != null) rGt.run(); }
                mockNow[0] += 50L;
                int dmGb = StockLaneDist.latestStockM(mockNow[0]);
                StockLaneDist.onPicture(clu, picB, 3000, dmGb, StockLaneDist.latestStockAt(), false, false, 1L, mockNow[0]);
                for (int ti = 0; ti < 3; ti++) {
                    mockNow[0] += 500L;
                    Runnable r = p.queued; p.queued = null; if (r != null) r.run();
                }
                gRes.add(p.sent.toString());
            }
            eq("15n (audit G0): unclear rise 30->120 then picB resumes 110->100", "[30/0/0/0, 65535/15/15/0, 110/0/0/0, 100/0/0/0]", gRes.get(0));
            eq("15n (audit G1==G0): tick between 120 and picB gives identical result", gRes.get(0), gRes.get(1));

            // 15o (audit H without & with tick): nearer value 200 -> 150 (<= curM+10) owned on arrival by picA -> picB clears identically with or without tick
            List<String> hRes = new ArrayList<String>();
            for (int hi = 0; hi < 2; hi++) {
                mockNow[0] = 350000L + hi * 20000L;
                mockPhone[0] = new StockLanes.Hint("aa", 0, Long.MAX_VALUE, 1, 3000);
                p = new FakePort();
                p.kmh = 36;
                StockLaneDist.reset(p);
                StockLaneDist.recordSpeedFromBar(36, mockNow[0]);
                StockLaneDist.onStockRemain(clu, 200, mockNow[0], StockHold.OURS);
                int dmHa = StockLaneDist.latestStockM(mockNow[0]);
                StockLaneDist.onPicture(clu, picA, 3000, dmHa, StockLaneDist.latestStockAt(), false, false, 1L, mockNow[0]);
                mockNow[0] += 300L;
                StockLaneDist.recordSpeedFromBar(36, mockNow[0]);
                StockLaneDist.onStockRemain(clu, 150, mockNow[0], StockHold.OURS);
                mockNow[0] += 50L;
                if (hi == 1) { Runnable rHt = p.queued; p.queued = null; if (rHt != null) rHt.run(); }
                mockNow[0] += 50L;
                int kH = p.sent.size();
                int dmHb = StockLaneDist.latestStockM(mockNow[0]);
                StockLaneDist.onPicture(clu, picB, 3000, dmHb, StockLaneDist.latestStockAt(), false, false, 1L, mockNow[0]);
                for (int ti = 0; ti < 3; ti++) {
                    mockNow[0] += 500L;
                    Runnable r = p.queued; p.queued = null; if (r != null) r.run();
                }
                hRes.add(p.sent.subList(kH, p.sent.size()).toString());
            }
            eq("15o (audit H0): nearer 200->150 owned by picA on arrival -> picB clears", "[65535/15/15/0]", hRes.get(0));
            eq("15o (audit H1==H0): picB result identical with or without tick between 150 and picB", hRes.get(0), hRes.get(1));

            // 15h: MODE_PHONE + toll/unreadable (metres < 0) clears; THEIRS sends nothing
            mockPhone[0] = new StockLanes.Hint("aa", 0, Long.MAX_VALUE, 1, 30);
            p = new FakePort();
            p.kmh = 36;
            StockLaneDist.reset(p);
            StockLaneDist.recordSpeedFromBar(36, 1000L);
            StockLaneDist.onPicture(clu, picA, 30, 30, 1000L, true, false, 1L, 1000L);
            StockLaneDist.onStockRemain(clu, -1, 1500L, StockHold.OURS);
            eq("15h: toll/unreadable metres<0 clears in MODE_PHONE too", "[30/0/0/0, 65535/15/15/0]", p.sent);
            p = new FakePort();
            p.kmh = 36;
            StockLaneDist.reset(p);
            StockLaneDist.recordSpeedFromBar(36, 1000L);
            StockLaneDist.onPicture(clu, picA, 30, 30, 1000L, false, true, 1L, 1000L);
            StockLaneDist.onStockRemain(clu, 400, 1500L, StockHold.THEIRS);
            eq("15h: THEIRS slot never sends or clears on 0x17e6 jump", "[30/0/0/0]", p.sent);

            // 16a (Audit B #3): While StockHold holds an unpassed turn, early next-junction 0x17e6 jump is deferred (stays counting down, never clears/jumps early)
            mockNow[0] = 400000L;
            mockPhone[0] = new StockLanes.Hint("aa", 0, Long.MAX_VALUE, 1, 20);
            mockTurn[0] = "1;" + mockNow[0] + ";77";
            p = new FakePort();
            p.kmh = 36;
            StockLaneDist.reset(p);
            StockHold.reset(new StockHold.Port() {
                public boolean ready() { return true; }
                public boolean post(Runnable r, long ms) { return true; }
                public void remove(Runnable r) { }
                public boolean canSend(Object c) { return true; }
                public void send(Object c, byte[] f) { }
                public int speedKmh() { return 36; }
            });
            StockHold.config("50;5");
            StockLaneDist.recordSpeedFromBar(36, mockNow[0]);
            StockLaneDist.onStockRemain(clu, 20, mockNow[0], StockHold.OURS);
            StockLanes.remain(0x17e6, new int[] { 20, 0, 0, 0 });
            StockHold.gate(clu, null, true, true, picA);
            eq("16a: StockHold.holdingUnpassedTurn is true while turn 77 is active", true, StockHold.holdingUnpassedTurn());
            mockNow[0] += 500L;
            mockPhone[0] = new StockLanes.Hint("aa", 0, Long.MAX_VALUE, 1, 15);
            mockTurn[0] = "1;" + mockNow[0] + ";77";
            StockLaneDist.onStockRemain(clu, 600, mockNow[0], StockHold.OURS);
            eq("16a: early 0x17e6=600 deferred while unpassed turn held (does NOT jump to 600 or clear)", "[20/0/0/0]", p.sent);
            eq("16a: deferred next-junction 600m recorded for turn-pass handoff", true, StockLaneDist.hasDeferredNext());
            mockNow[0] += 500L;
            mockPhone[0] = new StockLanes.Hint("aa", 0, Long.MAX_VALUE, 1, 10);
            mockTurn[0] = "1;" + mockNow[0] + ";77";
            StockLaneDist.onTick(clu, StockHold.OURS, 10, true, mockNow[0]);
            eq("16a: continues counting down 20->10m during deferred jump", "[20/0/0/0, 10/0/0/0]", p.sent);
            // Turn passes: consumeDeferredNext returns 600 - 10m (1.0s at 36km/h = 10m) = 590m and clears deferred flag
            mockNow[0] += 500L;
            int consumed = StockLaneDist.consumeDeferredNext(mockNow[0]);
            eq("16a (ReproPass P1): consumeDeferredNext returns 590m (600m - 10m driven)", 590, consumed);
            eq("16a (ReproPass P1): deferred flag cleared after single consumption", false, StockLaneDist.hasDeferredNext());
            eq("16a (ReproPass P1): second consume returns -2", -2, StockLaneDist.consumeDeferredNext(mockNow[0]));
            mockTurn[0] = "";
            StockHold.reset(null);

            // 16b (Audit B #6 ReproWipe): stock writes its own 0x17e6=190 after us in NOBODY -> onClear NEVER wipes stock's 190m
            mockNow[0] = 450000L;
            p = new FakePort();
            p.kmh = 36;
            StockLaneDist.reset(p);
            StockLaneDist.onPicture(clu, picA, 180, 180, mockNow[0], true, false, 88L, mockNow[0]);
            mockNow[0] += 500L;
            StockLaneDist.onStockRemain(clu, 190, mockNow[0], StockHold.NOBODY);
            StockLaneDist.onClear(clu, StockHold.NOBODY);
            eq("16b (Audit B #6): stock wrote 190m in NOBODY -> onClear leaves stock untouched (no clear)", "[180/0/0/0]", p.sent);
            eq("16b: sentValid reset to false after skipped clear", false, StockLaneDist.isSentValid());

            // 16c (Audit B #7): frozen MODE_PHONE counts down smoothly by vehicle speed while driving, holds at standstill
            mockNow[0] = 500000L;
            mockPhone[0] = new StockLanes.Hint("aa", 0, Long.MAX_VALUE, 1, 200);
            p = new FakePort();
            p.kmh = 72; // 20 m/s
            StockLaneDist.reset(p);
            StockLaneDist.recordSpeedFromBar(72, mockNow[0]);
            StockLaneDist.onStockRemain(clu, 200, mockNow[0], StockHold.OURS);
            StockLaneDist.onPicture(clu, picA, 200, 200, mockNow[0], true, false, 99L, mockNow[0]);
            // Phone distance stays frozen at 200m while driving 1.5s (30m)
            for (int ti = 0; ti < 3; ti++) {
                mockNow[0] += 500L;
                StockLaneDist.onTick(clu, StockHold.OURS, 200, true, mockNow[0]);
            }
            eq("16c (Audit B #7): frozen phone 200m counts down by 72km/h speed -> 190->180->170m", "[200/0/0/0, 190/0/0/0, 180/0/0/0, 170/0/0/0]", p.sent);
            p.kmh = 0;
            mockNow[0] += 2000L;
            StockLaneDist.onTick(clu, StockHold.OURS, 200, true, mockNow[0]);
            eq("16c: standstill holds at 170m without draining", 4, p.sent.size());

            // 17. hud_ldist_cfg (151146 + 154121): strict all-or-nothing parsing (no clamping), valid custom bundle applies live, default == d06b2da89
            eq("17a: empty/null/default returns exact defaults", "[10, 60, 100, 30000, 15000, 5000]", Arrays.toString(StockLaneDist.parseCfg("")));
            eq("17b: null returns exact defaults", "[10, 60, 100, 30000, 15000, 5000]", Arrays.toString(StockLaneDist.parseCfg(null)));
            eq("17c: CFG_DEFAULT parses to exact defaults", "[10, 60, 100, 30000, 15000, 5000]", Arrays.toString(StockLaneDist.parseCfg(StockLaneDist.CFG_DEFAULT)));
            eq("17d: wrong field count reverts ALL 6 to defaults", "[10, 60, 100, 30000, 15000, 5000]", Arrays.toString(StockLaneDist.parseCfg("20;80;150;40000;20000")));
            eq("17e: non-numeric field reverts ALL 6 to defaults", "[10, 60, 100, 30000, 15000, 5000]", Arrays.toString(StockLaneDist.parseCfg("20;80;abc;40000;20000;8000")));
            eq("17f: single out-of-bounds field (>max) reverts ALL 6 to defaults (NO clamping!)", "[10, 60, 100, 30000, 15000, 5000]", Arrays.toString(StockLaneDist.parseCfg("20;80;150;40000;20000;30001")));
            eq("17g: single out-of-bounds field (<min) reverts ALL 6 to defaults (NO clamping!)", "[10, 60, 100, 30000, 15000, 5000]", Arrays.toString(StockLaneDist.parseCfg("20;9;150;40000;20000;8000")));
            eq("17h: valid custom bundle applies all 6", "[25, 80, 150, 45000, 20000, 8000]", Arrays.toString(StockLaneDist.parseCfg("25;80;150;45000;20000;8000")));
            // Live effect: raise jumpUpM to 25 -> 20m upward delta clamps instead of clearing; raise staleCapMs to 45000 -> 35s age still valid
            StockLaneDist.reset(p);
            StockLaneDist.configCfg("25;80;150;45000;20000;8000");
            eq("17i: configCfg getters match custom values", "25/80/150/45000/20000/8000",
                    StockLaneDist.jumpUpM() + "/" + StockLaneDist.passedMaxM() + "/" + StockLaneDist.nextJuncMinJumpM()
                    + "/" + StockLaneDist.staleCapMs() + "/" + StockLaneDist.maxGapMs() + "/" + StockLaneDist.speedFreshMs());
            p = new FakePort();
            p.kmh = 36;
            StockLaneDist.reset(p);
            StockLaneDist.configCfg("25;80;150;45000;20000;8000");
            StockLaneDist.onStockRemain(clu, 300, 1000L, StockHold.OURS);
            eq("17j: custom staleCapMs=45000 keeps 35s-old 0x17e6 valid", 300, StockLaneDist.latestStockM(36000L));
            eq("17k: custom staleCapMs=45000 expires 46s-old 0x17e6", -1, StockLaneDist.latestStockM(47000L));
            StockLaneDist.configCfg("25;80;999999;45000;20000;8000"); // invalid -> reverts ALL 6 to defaults
            eq("17l: invalid configCfg reverts staleCapMs back to 30000", -1, StockLaneDist.latestStockM(36000L));
            StockLaneDist.configCfg("");
        } finally {
            StockLanes.env = savedSlEnv;
        }

        System.out.println("StockLaneDistTest: " + ok + " ok, " + bad + " bad");
        if (bad > 0) System.exit(1);
    }
}

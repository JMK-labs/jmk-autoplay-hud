package com.jmk.hud;

import java.lang.reflect.Method;
import java.util.Arrays;

/**
 * jmk-autoplay-hud next batch (AGPL-3.0, JMK clean-room; PROCESS-FLOWS 6y.9): display remaining distance
 * ({@code NavigationCluster.updateRemainDis(dist, unit, dec, toll)}, stock message {@code 0x17e6}) alongside
 * stock lane graphics shown during Android Auto guidance when the phone sends no lanes.
 *
 * <p><b>Stock smali evidence</b>:
 * <ul>
 *   <li>Unit codes: {@code com/hkmc/cluster/NavigationCluster.smali:33,35} ({@code automotive.odex}):
 *       {@code METER = 0}, {@code KILOMETER = 1}.</li>
 *   <li>Wire packing: {@code com/hkmc/micom/ClusterService$NaviCluster.smali:16022-16176} ({@code automotive-service.odex}):
 *       {@code byte[0..1] = remained_distance}, {@code byte[2] = ((under_decimal & 0xf) << 4) | (scale_unit & 0xf)},
 *       {@code byte[3] = nv_display_TG & 0x3}.</li>
 *   <li>Clear sentinel: {@code {0xffff, 15, 15, 0}} (wire bytes {@code ff ff ff 00}, matching {@code LeafiaGuide.OFF}
 *       at {@code LeafiaGuide.smali:88-98}).</li>
 *   <li>Stock {@code 0x17e6} repeat: stock Navi ({@code message/a.smali:1299-1326}) forwards native {@code 0x17e6}
 *       verbatim with no Java repeat loop, so {@code 0x17e6} is treated as possibly once-per-picture.</li>
 * </ul>
 *
 * <p><b>Safety rules</b>:
 * <ul>
 *   <li><b>Case 2(a) (same junction, confirmed by {@code 0x17e6})</b>: uses phone distance ({@code h.bd}).
 *       Never fabricates a distance when {@code 0x17e6} is unknown ({@link StockLanes#isSameJunction} requires {@code dm >= 0}).</li>
 *   <li><b>Case 2(b) (different junction: stock lane distance {@code dm})</b>: decrements {@code dm} continuously from
 *       {@code 0x17e6} receipt time using vehicle speed read strictly on the {@code JMKBar} thread (never on the stock
 *       lane caller thread). If speed is unknown ({@code < 0}) or a mid-picture {@code 0x17e6} jumps upward, clears.</li>
 *   <li><b>New junction reset</b>: resets monotonic floor on graphic byte change, phone turn change, or fresh paired
 *       {@code 0x17e6} + new junction jump even when consecutive junctions share identical lane graphic bytes.</li>
 *   <li><b>Ordered sends</b>: all {@code updateRemainDis} calls are serialized under {@code SEND_LOCK} with a monotonic
 *       generation counter so an older value can never overwrite a newer clear/value.</li>
 *   <li><b>Slot safety</b>: never sends or clears when CarPlay or stock navigation owns the slot ({@code THEIRS}).</li>
 *   <li><b>Kill-switch</b>: {@link #PROP_OFF} ({@code persist.gen5w.hud.ldist.off}, 27 B &le; 31 B KitKat limit;
 *       server flag {@code hud_lane_dist=0} -> {@code "1"}). When OFF, emits nothing and logs nothing.</li>
 * </ul>
 */
final class StockLaneDist {
    /** Kill-switch property (27 B <= 31 B KitKat limit): "1" = OFF, anything else = ON. */
    static final String PROP_OFF = "persist.gen5w.hud.ldist.off";
    /** Tunable 6-int bundle property (27 B <= 31 B KitKat limit; server param hud_ldist_cfg). */
    static final String PROP_CFG = "persist.gen5w.hud.ldist.cfg";
    /** Default bundle "jumpUpM;passedMaxM;nextJuncMinJumpM;staleCapMs;maxGapMs;speedFreshMs" (check_param_defaults.py reads it). */
    static final String CFG_DEFAULT = "10;60;100;30000;15000;5000";
    /** Stock clear sentinel {0xffff, 15, 15, 0} -> wire bytes [0xff, 0xff, 0xff, 0x00] (matches LeafiaGuide.OFF). */
    static final int CLEAR_WHOLE = 0xffff;
    static final int CLEAR_UNIT = 15;
    static final int CLEAR_DEC = 15;
    static final int CLEAR_TOLL = 0;
    /** Upward jump tolerance (metres) for a fresh stock 0x17e6 on the same junction (1 stock 10 m step below 1 km). */
    static final int STOCK_JUMP_UP_M = 10;
    /** Max remaining distance (metres) at which a car is considered passing the current junction (StockHold.PASS_M 50 m + 10 m stock step). */
    static final int STOCK_PASSED_MAX_M = 60;
    /** Min upward jump (metres) on 0x17e6 to recognize the next junction without a new 0x17ef (LaneEngineV2.BEFORE 70 m + JUMP 30 m = 100 m; also 1 stock 0.1 km step). */
    static final int STOCK_NEXT_JUNC_MIN_JUMP_M = 100;
    /** Safety staleness cap (ms) on sequence-paired 0x17e6 ONLY when no clear sentinel/frame arrived. */
    static final long STOCK_STALE_CAP_MS = 30000L;
    /** Distance threshold (metres) switching from 10 m steps (unit=0 METER) to 0.1 km steps (unit=1 KILOMETER). */
    static final int KM_M = 1000;
    /** Max time gap (ms) allowed for speed integration before treating speed history as stale and clearing. */
    static final long MAX_GAP_MS = 15000L;
    /** Max age (ms) of cached JMKBar speed usable synchronously on onPicture without Binder call on caller thread. */
    static final long SPEED_FRESH_MS = 5000L;
    /** Log rate cap: at most 60 lines per 5 minutes (matching StockLanes/Out). */
    static final long LOG_WINDOW_MS = 300000L;
    static final int LOG_MAX = 60;

    private static final int[] CFG_DEF_VALS = {
        STOCK_JUMP_UP_M, STOCK_PASSED_MAX_M, STOCK_NEXT_JUNC_MIN_JUMP_M,
        (int) STOCK_STALE_CAP_MS, (int) MAX_GAP_MS, (int) SPEED_FRESH_MS
    };
    private static final int[][] CFG_BOUNDS = {
        { 0, 50 }, { 10, 200 }, { 20, 500 }, { 5000, 120000 }, { 3000, 60000 }, { 1000, 30000 }
    };
    private static volatile int[] cfgVals = CFG_DEF_VALS.clone();

    /** Strict all-or-nothing parser for {@link #PROP_CFG} (hud_ldist_cfg): ANY invalid/out-of-bounds field reverts ALL 6 to defaults (no clamping). */
    static int[] parseCfg(String v) {
        if (v == null || v.length() == 0) return CFG_DEF_VALS.clone();
        try {
            String[] a = v.trim().split(";", -1);
            if (a.length != CFG_BOUNDS.length) return CFG_DEF_VALS.clone();
            int[] out = new int[CFG_BOUNDS.length];
            for (int i = 0; i < out.length; i++) {
                int x = Integer.parseInt(a[i]);
                if (x < CFG_BOUNDS[i][0] || x > CFG_BOUNDS[i][1]) return CFG_DEF_VALS.clone();
                out[i] = x;
            }
            return out;
        } catch (Throwable t) {
            return CFG_DEF_VALS.clone();
        }
    }

    static void configCfg(String v) { cfgVals = parseCfg(v); }
    static int jumpUpM() { return cfgVals[0]; }
    static int passedMaxM() { return cfgVals[1]; }
    static int nextJuncMinJumpM() { return cfgVals[2]; }
    static long staleCapMs() { return cfgVals[3]; }
    static long maxGapMs() { return cfgVals[4]; }
    static long speedFreshMs() { return cfgVals[5]; }

    static final int MODE_NONE = 0, MODE_PHONE = 1, MODE_STOCK = 2;

    interface Port {
        boolean ready();
        boolean post(Runnable r, long ms);
        void remove(Runnable r);
        void sendRemainDis(Object cluster, int dist, int unit, int dec, int toll) throws Throwable;
        /** Vehicle speed in km/h (0..300), or -1 when unknown. Called ONLY on the JMKBar thread. */
        int speedKmh();
        /** Log one cluster-call diagnostic line (production: Log.i("JMKHUD", line)). */
        void log(String line);
    }

    private static final class CarPort implements Port {
        private Method threadM, remainM;
        private boolean resolved;

        private synchronized android.os.Handler handler() {
            try {
                if (!resolved) {
                    resolved = true;
                    threadM = Class.forName("com.jmk.hud.NaviBar").getDeclaredMethod("thread");
                    threadM.setAccessible(true);
                }
                return threadM == null ? null : (android.os.Handler) threadM.invoke(null);
            } catch (Throwable t) {
                return null;
            }
        }

        public boolean ready() { return handler() != null; }
        public boolean post(Runnable r, long ms) {
            android.os.Handler h = handler();
            return h != null && h.postDelayed(r, ms);
        }
        public void remove(Runnable r) {
            android.os.Handler h = handler();
            if (h != null && r != null) h.removeCallbacks(r);
        }

        public void sendRemainDis(Object cluster, int dist, int unit, int dec, int toll) throws Throwable {
            if (cluster == null) return;
            Method m = remainM;
            if (m == null || m.getDeclaringClass() != cluster.getClass()) {
                m = cluster.getClass().getMethod("updateRemainDis", int.class, int.class, int.class, int.class);
                remainM = m;
            }
            m.invoke(cluster, Integer.valueOf(dist), Integer.valueOf(unit), Integer.valueOf(dec), Integer.valueOf(toll));
        }

        public int speedKmh() {
            return StockHold.readSpeedKmh();
        }

        public void log(String line) {
            try { android.util.Log.i("JMKHUD", line); } catch (Throwable ignored) { }
        }
    }

    /** Tick on NaviBar's existing JMKBar thread while a lane graphic is displayed (zero new threads). */
    private static final class Tick implements Runnable {
        public void run() {
            tickRun(this);
        }
    }

    /** Lock order: SEND_LOCK -> LOCK (never LOCK -> SEND_LOCK). */
    private static final Object SEND_LOCK = new Object();
    private static final Object LOCK = new Object();
    static volatile Port port = new CarPort();
    private static volatile boolean off;

    // Monotonic send generation for strict ordered emit outside LOCK
    private static long sendGen;
    private static long emittedGen;

    // Cached speed updated strictly on JMKBar thread (under LOCK)
    private static int cachedKmh = -1;
    private static long cachedKmhAt = Long.MIN_VALUE;

    // Latest stock 0x17e6 seen independently of StockLanes.rec (under LOCK; sequence-paired, cleared on clear sentinel/frame/onTheirs)
    private static int rawStockM = -1;
    private static long rawStockAt = Long.MIN_VALUE;
    private static long rawStockSeq;
    /** Sequence number of the latest 0x17e6 already owned by the active picture (a new picture must never reuse it). */
    private static long rawStockOwnedSeq;

    // Active graphic state (under LOCK)
    private static Object activeCluster;
    private static byte[] curRaw;
    private static boolean curEarly;
    private static long curTurn;
    private static long lastPicStockAtMs = Long.MIN_VALUE;
    private static long lastPicStockSeq;
    private static int mode = MODE_NONE;
    /** Sentinel for unset distance floor (never 0x7fffffff, which NEMESIS porter rejects as an R.* resource id). */
    private static final int NO_FLOOR = 1000000000;
    private static int floorM = NO_FLOOR;
    private static boolean sameJunction;
    private static Tick tick;

    // Case 2(b) stock speed-decrement anchor (under LOCK)
    private static int stockAnchorM = -1;
    private static long stockAnchorAt = Long.MIN_VALUE;
    private static long stockLastTickMs = Long.MIN_VALUE;
    private static double stockTraveledM;
    private static boolean stockInvalid;

    // Audit B #7: Case 2(a) phone-mode frozen-distance speed-decrement anchor (under LOCK)
    private static int phoneAnchorM = -1;
    private static long phoneLastTickMs = Long.MIN_VALUE;
    private static double phoneTraveledM;

    // Audit B ReproPass P1: next-junction 0x17e6 deferred while StockHold holds an unpassed turn (under LOCK)
    private static int deferredNextM = -1;
    private static long deferredNextAt = Long.MIN_VALUE;
    private static long deferredNextLastMs = Long.MIN_VALUE;
    private static double deferredNextTraveledM;
    private static boolean deferredNextInvalid;

    // Last sent quantized value to NavigationCluster.updateRemainDis (under LOCK)
    private static boolean sentValid;
    private static int sentWhole = -1, sentUnit = -1, sentDec = -1;
    /** Audit B #6: true when stock nav wrote a non-clear 0x17e6 while slot != OURS (after our last send), so our cleanup never wipes stock's distance. */
    private static boolean stockWroteAfterUs;

    // Log dedup & rate cap (under LOCK)
    private static int lastLoggedLanes = -1;
    private static String lastLoggedDist = "";
    private static long lastNowMs = Long.MIN_VALUE;
    private static long logWinStart = Long.MIN_VALUE;
    private static int logWinCount;

    private StockLaneDist() { }

    static void config(String propOffVal) {
        off = "1".equals(propOffVal);
    }

    static boolean on() {
        return !off;
    }

    /** Called ONLY on the JMKBar thread (e.g. StockHold.Watch or Tick) to keep cached vehicle speed fresh. */
    static void recordSpeedFromBar(int kmh, long nowMs) {
        synchronized (LOCK) {
            cachedKmh = kmh;
            cachedKmhAt = nowMs;
        }
    }

    /**
     * Quantize metres to stock {@code updateRemainDis(dist, unit, dec, toll)}:
     * <ul>
     *   <li>{@code m < 0}: clear {@code {0xffff, 15, 15, 0}}</li>
     *   <li>{@code 0 <= m < 1000}: 10 m floor step {@code {(m / 10) * 10, 0, 0, 0}}</li>
     *   <li>{@code m >= 1000}: 0.1 km floor step {@code {km, 1, tenths, 0}}</li>
     * </ul>
     */
    static int[] encode(int metres) {
        if (metres < 0) return new int[] { CLEAR_WHOLE, CLEAR_UNIT, CLEAR_DEC, CLEAR_TOLL };
        if (metres < KM_M) {
            int q = (metres / 10) * 10;
            return new int[] { q, 0, 0, 0 };
        }
        int tenthsTotal = metres / 100;
        int km = Math.min(0xfffe, tenthsTotal / 10);
        int tenths = tenthsTotal % 10;
        return new int[] { km, 1, tenths, 0 };
    }

    /**
     * Called when a fresh stock {@code 0x17e6} ({@code RemainDis}) arrives at {@code nowMs}.
     * Pure value/sequence transition (no time-based next-junction judgement):
     * <ul>
     *   <li>{@code metres < 0} (toll / unreadable unit): resets sequence and clears distance unless {@code THEIRS}.</li>
     *   <li>Same-junction small delta ({@code <= curM + STOCK_JUMP_UP_M}): clamps and re-anchors monotonically.</li>
     *   <li>Passed current junction ({@code curM <= STOCK_PASSED_MAX_M}) + clear next-junction jump
     *       ({@code metres >= curM + STOCK_NEXT_JUNC_MIN_JUMP_M}) while moving ({@code kmh >= MOVE_KMH}):
     *       continues distance for the next junction on the same lane graphic, re-evaluates {@code isSameJunction}
     *       in {@code MODE_PHONE}, logs {@code SLanes: dist next-junc}, and triggers {@link StockHold#onStockNextJunction}
     *       so stale blue recommendation from the passed junction is never left painted.</li>
     *   <li>Ambiguous upward jump, mid-approach jump ({@code curM > 60}), stationary ({@code kmh < MOVE_KMH}), or
     *       unknown speed ({@code kmh < 0}): clears distance cleanly.</li>
     * </ul>
     */
    static void onStockRemain(Object cluster, int metres, long nowMs, int slot) {
        if (slot == StockHold.THEIRS) {
            onTheirs();
            return;
        }
        if (slot != StockHold.OURS) {
            // Audit B #6: when Android Auto guidance ends (NOBODY) and stock nav sends 0x17e6 directly to cluster,
            // mark stockWroteAfterUs and forget our pending distance WITHOUT sending a clear that would wipe stock's distance.
            synchronized (LOCK) {
                rawStockM = metres;
                rawStockAt = nowMs;
                if (metres >= 0) {
                    rawStockSeq++;
                    stockWroteAfterUs = true;
                    resetPicLocked();
                    sentValid = false;
                    sentWhole = sentUnit = sentDec = -1;
                    ++sendGen;
                } else {
                    rawStockSeq = 0L;
                    rawStockOwnedSeq = 0L;
                }
            }
            return;
        }
        StockLanes.Hint hint = null;
        try { hint = StockLanes.env.phone(); } catch (Throwable ignored) { }
        boolean turnHeld = StockHold.holdingUnpassedTurn();
        int[] send = null;
        long gen = 0L;
        int snapMode = MODE_NONE;
        String nextJuncLog = null;
        boolean notifyHold = false;
        int notifyHoldM = -1;
        Object cluForSend = cluster;
        synchronized (LOCK) {
            rawStockM = metres;
            rawStockAt = nowMs;
            if (metres >= 0) {
                rawStockSeq++;
            } else {
                rawStockSeq = 0L;
                rawStockOwnedSeq = 0L;
            }
            lastNowMs = nowMs;
            if (cluForSend == null) cluForSend = activeCluster;
            if (curRaw == null || !on()) return;
            if (metres < 0) {
                stockInvalid = true;
                send = clearIfSentLocked(slot);
            } else if (mode == MODE_NONE) {
                if (!stockInvalid && slot == StockHold.OURS) {
                    rawStockOwnedSeq = rawStockSeq;
                    boolean nowSame = StockLanes.isSameJunction(hint, metres, curEarly);
                    sameJunction = nowSame;
                    lastPicStockAtMs = nowMs;
                    lastPicStockSeq = rawStockSeq;
                    floorM = NO_FLOOR;
                    if (nowSame && hint != null && hint.bd >= 0) {
                        mode = MODE_PHONE;
                        send = applyMonotonicAndQuantizeLocked(hint.bd, true);
                        armLocked(StockHold.STEP_MS);
                    } else {
                        mode = MODE_STOCK;
                        stockAnchorM = metres;
                        stockAnchorAt = nowMs;
                        stockLastTickMs = nowMs;
                        stockTraveledM = 0.0d;
                        send = applyMonotonicAndQuantizeLocked(metres, true);
                        if (freshCachedKmhLocked(nowMs) < 0) {
                            disarmLocked();
                            armLocked(0L);
                        } else {
                            armLocked(StockHold.STEP_MS);
                        }
                    }
                }
            } else if (mode == MODE_STOCK) {
                int curM = stockAnchorM >= 0 ? (int) Math.max(0L, Math.round(stockAnchorM - stockTraveledM))
                        : (floorM != NO_FLOOR ? floorM : -1);
                if (!stockInvalid && curM >= 0) {
                    if (metres <= curM + jumpUpM()) {
                        rawStockOwnedSeq = rawStockSeq;
                        int clamped = Math.min(curM, metres);
                        stockAnchorM = clamped;
                        stockAnchorAt = nowMs;
                        stockLastTickMs = nowMs;
                        stockTraveledM = 0.0d;
                    } else if (curM <= passedMaxM() && metres >= curM + nextJuncMinJumpM()) {
                        if (turnHeld) {
                            // Audit B #3/#4 + ReproPass P1: defer early next-junction 0x17e6 until phone turn passes.
                            recordDeferredNextLocked(metres, nowMs);
                        } else {
                        clearDeferredNextLocked();
                        int kmh = freshCachedKmhLocked(nowMs);
                        if (slot == StockHold.OURS && kmh >= StockHold.moveKmh()) {
                            boolean nowSame = StockLanes.isSameJunction(hint, metres, curEarly);
                            int oldMode = mode;
                            floorM = NO_FLOOR;
                            stockInvalid = false;
                            lastPicStockAtMs = nowMs;
                            lastPicStockSeq = rawStockSeq;
                            sameJunction = nowSame;
                            int candM;
                            if (nowSame && hint != null && hint.bd >= 0) {
                                mode = MODE_PHONE;
                                stockAnchorM = -1;
                                stockAnchorAt = Long.MIN_VALUE;
                                stockLastTickMs = Long.MIN_VALUE;
                                stockTraveledM = 0.0d;
                                phoneAnchorM = hint.bd;
                                phoneLastTickMs = nowMs;
                                phoneTraveledM = 0.0d;
                                candM = hint.bd;
                            } else {
                                mode = MODE_STOCK;
                                stockAnchorM = metres;
                                stockAnchorAt = nowMs;
                                stockLastTickMs = nowMs;
                                stockTraveledM = 0.0d;
                                candM = metres;
                            }
                            send = applyMonotonicAndQuantizeLocked(candM, true);
                            nextJuncLog = "SLanes: dist next-junc " + curM + "->" + metres + " mode=" + modeWord(oldMode) + "->" + modeWord(mode);
                            notifyHold = true;
                            notifyHoldM = metres;
                        } else {
                            stockInvalid = true;
                            send = clearIfSentLocked(slot);
                            if (slot == StockHold.OURS) {
                                notifyHold = true;
                                notifyHoldM = -1;
                            }
                        }
                        }
                    } else {
                        if (!turnHeld) {
                            stockInvalid = true;
                            send = clearIfSentLocked(slot);
                        }
                    }
                }
            } else if (mode == MODE_PHONE) {
                int curRefM = floorM != NO_FLOOR ? floorM : (hint != null ? hint.bd : -1);
                boolean stillSame = StockLanes.isSameJunction(hint, metres, curEarly);
                if (turnHeld && curRefM >= 0 && metres > curRefM + jumpUpM()) {
                    // Audit B #3/#4 + ReproPass P1: StockHold is holding/displaying an unpassed phone turn; defer early
                    // next-junction 0x17e6 (keep rawStockM/rawStockSeq unowned, and record it if we are already passing
                    // the current junction so StockHold consumes it immediately when the phone turn changes).
                    if (curRefM <= passedMaxM() && metres >= curRefM + nextJuncMinJumpM()) {
                        recordDeferredNextLocked(metres, nowMs);
                    }
                } else if (stillSame) {
                    if (curRefM >= 0 && curRefM <= passedMaxM() && metres >= curRefM + nextJuncMinJumpM()
                            && hint != null && hint.bd >= curRefM + nextJuncMinJumpM()) {
                        clearDeferredNextLocked();
                        int kmh = freshCachedKmhLocked(nowMs);
                        if (slot == StockHold.OURS && kmh >= StockHold.moveKmh()) {
                            floorM = NO_FLOOR;
                            stockInvalid = false;
                            phoneAnchorM = hint.bd;
                            phoneLastTickMs = nowMs;
                            phoneTraveledM = 0.0d;
                            lastPicStockAtMs = nowMs;
                            lastPicStockSeq = rawStockSeq;
                            send = applyMonotonicAndQuantizeLocked(hint.bd, true);
                            nextJuncLog = "SLanes: dist next-junc " + curRefM + "->" + metres + " mode=phone->phone";
                            notifyHold = true;
                            notifyHoldM = metres;
                        }
                    } else {
                        rawStockOwnedSeq = rawStockSeq;
                    }
                } else if (curRefM >= 0 && curRefM <= passedMaxM() && metres >= curRefM + nextJuncMinJumpM()) {
                    clearDeferredNextLocked();
                    int kmh = freshCachedKmhLocked(nowMs);
                    if (slot == StockHold.OURS && kmh >= StockHold.moveKmh()) {
                        mode = MODE_STOCK;
                        sameJunction = false;
                        floorM = NO_FLOOR;
                        stockInvalid = false;
                        stockAnchorM = metres;
                        stockAnchorAt = nowMs;
                        stockLastTickMs = nowMs;
                        stockTraveledM = 0.0d;
                        lastPicStockAtMs = nowMs;
                        lastPicStockSeq = rawStockSeq;
                        send = applyMonotonicAndQuantizeLocked(metres, true);
                        nextJuncLog = "SLanes: dist next-junc " + curRefM + "->" + metres + " mode=phone->stock";
                        notifyHold = true;
                        notifyHoldM = metres;
                    } else {
                        mode = MODE_STOCK;
                        sameJunction = false;
                        stockInvalid = true;
                        send = clearIfSentLocked(slot);
                        if (slot == StockHold.OURS) {
                            notifyHold = true;
                            notifyHoldM = -1;
                        }
                    }
                } else if (curRefM >= 0 && metres > curRefM + jumpUpM()) {
                    mode = MODE_STOCK;
                    sameJunction = false;
                    stockInvalid = true;
                    send = clearIfSentLocked(slot);
                } else {
                    rawStockOwnedSeq = rawStockSeq;
                }
            }
            if (send != null) {
                gen = ++sendGen;
                snapMode = mode;
            }
        }
        if (nextJuncLog != null) {
            try {
                Port p = port;
                if (p != null) p.log(nextJuncLog);
            } catch (Throwable ignored) { }
        }
        emit(cluForSend, send, gen, snapMode, nowMs);
        if (notifyHold) {
            StockHold.onStockNextJunction(notifyHoldM);
        }
    }

    static int latestStockM(long nowMs) {
        synchronized (LOCK) {
            if (rawStockSeq == 0L || rawStockAt == Long.MIN_VALUE || rawStockM < 0) return -1;
            if (rawStockOwnedSeq == rawStockSeq) return -1;
            long age = nowMs - rawStockAt;
            return (age >= 0 && age <= staleCapMs()) ? rawStockM : -1;
        }
    }

    static long latestStockAt() {
        synchronized (LOCK) { return rawStockAt; }
    }

    /** True when a next-junction 0x17e6 arrived early while StockHold held an unpassed turn and has not yet been consumed. */
    static boolean hasDeferredNext() {
        synchronized (LOCK) { return deferredNextM >= 0 && curRaw != null && on(); }
    }

    /**
     * Called on the {@code JMKBar} thread when {@link StockHold} detects that the phone's turn has changed
     * ({@code n.turn != shownTurn}) and a next-junction {@code 0x17e6} was deferred before the turn passed.
     * Consumes the deferred distance once, advances it by distance traveled since receipt using live vehicle speed,
     * and returns {@code >= 0} remaining metres, {@link StockLanes#NO_COLOUR} if speed/gap was invalid, or
     * {@code -2} if no deferred distance remains (e.g. a fresh {@code 0x17e6} already promoted it).
     */
    static int consumeDeferredNext(long nowMs) {
        int liveKmh = safeSpeedKmh();
        if (liveKmh >= 0) recordSpeedFromBar(liveKmh, nowMs);
        synchronized (LOCK) {
            if (deferredNextM < 0 || curRaw == null || !on()) {
                clearDeferredNextLocked();
                return -2;
            }
            int kmh = liveKmh >= 0 ? liveKmh : freshCachedKmhLocked(nowMs);
            advanceDeferredNextLocked(kmh, nowMs);
            int remM = deferredNextInvalid ? StockLanes.NO_COLOUR
                    : (int) Math.max(0L, Math.round(deferredNextM - deferredNextTraveledM));
            clearDeferredNextLocked();
            rawStockOwnedSeq = rawStockSeq;
            return remM;
        }
    }

    private static void recordDeferredNextLocked(int metres, long nowMs) {
        deferredNextM = metres;
        deferredNextAt = nowMs;
        deferredNextLastMs = nowMs;
        deferredNextTraveledM = 0.0d;
        deferredNextInvalid = false;
    }

    private static void clearDeferredNextLocked() {
        deferredNextM = -1;
        deferredNextAt = Long.MIN_VALUE;
        deferredNextLastMs = Long.MIN_VALUE;
        deferredNextTraveledM = 0.0d;
        deferredNextInvalid = false;
    }

    private static void advanceDeferredNextLocked(int kmh, long nowMs) {
        if (deferredNextM < 0 || deferredNextInvalid) return;
        if (kmh < 0) {
            deferredNextInvalid = true;
            return;
        }
        if (deferredNextLastMs == Long.MIN_VALUE) {
            deferredNextLastMs = nowMs;
            return;
        }
        long dt = nowMs - deferredNextLastMs;
        if (dt < -StockHold.BACK_SLACK_MS || dt > maxGapMs()) {
            deferredNextInvalid = true;
            return;
        }
        if (dt > 0) {
            if (kmh >= StockHold.moveKmh()) {
                deferredNextTraveledM += (kmh / 3.6d) * (dt / 1000.0d);
            }
            deferredNextLastMs = nowMs;
        }
    }

    /**
     * Live distance (metres) of the currently tracked junction for {@link StockHold} repaint on the {@code JMKBar}
     * thread: returns {@code >= 0} when known, {@link StockLanes#NO_COLOUR} when invalidated/cleared, or {@code -1}
     * when {@code StockLaneDist} has no active tracking.
     */
    static int currentSectionM(long nowMs) {
        int liveKmh = safeSpeedKmh();
        if (liveKmh >= 0) recordSpeedFromBar(liveKmh, nowMs);
        synchronized (LOCK) {
            if (curRaw == null) return -1;
            if (stockInvalid) return StockLanes.NO_COLOUR;
            if (mode == MODE_STOCK && stockAnchorM >= 0) {
                int kmh = liveKmh >= 0 ? liveKmh : freshCachedKmhLocked(nowMs);
                if (kmh >= 0) {
                    int m = advanceStockLocked(kmh, nowMs);
                    return m >= 0 ? m : StockLanes.NO_COLOUR;
                }
                return (int) Math.max(0L, Math.round(stockAnchorM - stockTraveledM));
            }
            if (mode == MODE_PHONE) {
                if (phoneAnchorM >= 0) {
                    int kmh = liveKmh >= 0 ? liveKmh : freshCachedKmhLocked(nowMs);
                    int m = advancePhoneLocked(phoneAnchorM, kmh, nowMs);
                    if (m >= 0) return floorM != NO_FLOOR ? Math.min(floorM, m) : m;
                }
                return floorM != NO_FLOOR ? floorM : -1;
            }
            return -1;
        }
    }

    static void onPicture(Object cluster, byte[] rawStock, int phoneBd, int stockDm, long stockAtMs, boolean isSameJunc, long nowMs) {
        onPicture(cluster, rawStock, phoneBd, stockDm, stockAtMs, isSameJunc, !isSameJunc, 0L, nowMs);
    }

    static void onPicture(Object cluster, byte[] rawStock, int phoneBd, int stockDm, long stockAtMs, boolean isSameJunc, boolean early, long nowMs) {
        onPicture(cluster, rawStock, phoneBd, stockDm, stockAtMs, isSameJunc, early, 0L, nowMs);
    }

    /**
     * Called whenever a stock lane graphic (1..8 lanes, owned by us) is displayed or re-judged.
     * NEVER performs a speed Binder call on the caller thread: uses cached JMKBar speed if fresh,
     * or schedules an immediate 0 ms tick on JMKBar to read speed there.
     */
    static void onPicture(Object cluster, byte[] rawStock, int phoneBd, int stockDm, long stockAtMs, boolean isSameJunc, boolean early, long turnKey, long nowMs) {
        if (rawStock == null || (rawStock[1] & 0xff) <= 0) {
            onClear(cluster, StockHold.OURS);
            return;
        }
        if (!on()) {
            onClear(cluster, StockHold.OURS);
            return;
        }
        int[] send = null;
        long gen = 0L;
        int snapMode = MODE_NONE;
        synchronized (LOCK) {
            activeCluster = cluster;
            lastNowMs = nowMs;
            curEarly = early;
            boolean newPic = curRaw == null || !Arrays.equals(curRaw, rawStock);
            boolean turnChanged = turnKey != 0L && curTurn != 0L && turnKey != curTurn;
            // Never attach an earlier picture's already-owned 0x17e6 to a different picture (even if caller passed it via distAt).
            int effStockDm = stockDm;
            boolean effSameJunc = isSameJunc;
            if (newPic && effStockDm >= 0 && rawStockSeq > 0L && rawStockOwnedSeq == rawStockSeq && stockAtMs == rawStockAt) {
                effStockDm = -1;
                effSameJunc = false;
            }
            boolean freshStock = effStockDm >= 0 && ((rawStockSeq > 0L && rawStockSeq > lastPicStockSeq) || (stockAtMs != Long.MIN_VALUE && stockAtMs > lastPicStockAtMs));
            boolean bothJumped = freshStock && effSameJunc && phoneBd >= 0 && floorM != NO_FLOOR
                    && effStockDm > floorM + jumpUpM() && phoneBd > floorM + jumpUpM();
            boolean nextStockAfterPassed = freshStock && !effSameJunc && floorM <= passedMaxM() && effStockDm >= floorM + nextJuncMinJumpM();
            boolean newJunc = newPic || turnChanged || bothJumped || nextStockAfterPassed;
            if (newJunc) {
                curRaw = rawStock.clone();
                floorM = NO_FLOOR;
                stockInvalid = false;
                stockAnchorM = -1;
                stockAnchorAt = Long.MIN_VALUE;
                stockLastTickMs = Long.MIN_VALUE;
                stockTraveledM = 0.0d;
                phoneAnchorM = -1;
                phoneLastTickMs = Long.MIN_VALUE;
                phoneTraveledM = 0.0d;
                clearDeferredNextLocked();
            }
            if (turnKey != 0L || newJunc) curTurn = turnKey;
            if (effStockDm >= 0 && stockAtMs != Long.MIN_VALUE) lastPicStockAtMs = stockAtMs;
            if (effStockDm >= 0 && rawStockSeq > 0L) {
                lastPicStockSeq = rawStockSeq;
                rawStockOwnedSeq = rawStockSeq;
            }

            int candM = -1;
            boolean needImmediateBarTick = false;
            if (!newJunc && effStockDm < 0 && mode == MODE_PHONE && phoneBd >= 0) {
                // Identical picture repeated without a new 0x17e6: keep active phone mode.
                sameJunction = true;
                candM = updatePhoneAnchorLocked(phoneBd, freshCachedKmhLocked(nowMs), nowMs);
            } else if (!newJunc && effStockDm < 0 && mode == MODE_STOCK && !stockInvalid && stockAnchorM >= 0) {
                // Identical picture repeated without a new 0x17e6: keep active stock countdown.
                sameJunction = false;
                int kmh = freshCachedKmhLocked(nowMs);
                if (kmh >= 0) {
                    candM = advanceStockLocked(kmh, nowMs);
                    if (candM < 0) {
                        stockInvalid = true;
                        send = clearIfSentLocked(StockHold.OURS);
                    }
                } else {
                    needImmediateBarTick = true;
                }
            } else if (effSameJunc && phoneBd >= 0) {
                sameJunction = true;
                mode = MODE_PHONE;
                candM = updatePhoneAnchorLocked(phoneBd, freshCachedKmhLocked(nowMs), nowMs);
            } else if (!effSameJunc && effStockDm >= 0 && !stockInvalid) {
                sameJunction = false;
                mode = MODE_STOCK;
                if (newJunc || stockAnchorM < 0 || (stockAtMs != Long.MIN_VALUE && stockAtMs > stockAnchorAt)) {
                    if (!newJunc && stockAnchorM >= 0) {
                        int curM = (int) Math.max(0L, Math.round(stockAnchorM - stockTraveledM));
                        if (effStockDm > curM + jumpUpM()) {
                            stockInvalid = true;
                            send = clearIfSentLocked(StockHold.OURS);
                            candM = -2;
                        } else {
                            stockAnchorM = Math.min(curM, effStockDm);
                            stockAnchorAt = stockAtMs;
                            stockLastTickMs = stockAtMs != Long.MIN_VALUE ? stockAtMs : nowMs;
                            stockTraveledM = 0.0d;
                        }
                    } else {
                        stockAnchorM = effStockDm;
                        stockAnchorAt = stockAtMs;
                        stockLastTickMs = stockAtMs != Long.MIN_VALUE ? stockAtMs : nowMs;
                        stockTraveledM = 0.0d;
                    }
                }
                if (candM != -2) {
                    int kmh = freshCachedKmhLocked(nowMs);
                    if (kmh >= 0) {
                        candM = advanceStockLocked(kmh, nowMs);
                        if (candM < 0) {
                            stockInvalid = true;
                            send = clearIfSentLocked(StockHold.OURS);
                        }
                    } else {
                        // Never call speed Binder on stock lane caller thread; schedule immediate JMKBar tick.
                        // Audit r2 MED: on a new picture with fresh 0x17e6 (within PAIR_MS), emit the fresh stock
                        // distance immediately BEFORE lanes so distance -> lanes ordering holds even before first
                        // cached speed arrives; subsequent ticks use JMKBar speed (or clear if speed stays unknown).
                        needImmediateBarTick = true;
                        if (newJunc && stockAtMs != Long.MIN_VALUE && nowMs >= stockAtMs && (nowMs - stockAtMs) <= StockLanes.PAIR_MS) {
                            candM = effStockDm;
                        } else {
                            send = clearIfSentLocked(StockHold.OURS);
                        }
                    }
                }
            } else {
                sameJunction = false;
                mode = MODE_NONE;
                send = clearIfSentLocked(StockHold.OURS);
            }
            if (candM >= 0) {
                send = applyMonotonicAndQuantizeLocked(candM, newJunc);
            }
            if (send != null) {
                gen = ++sendGen;
                snapMode = mode;
            }
            if (curRaw != null) {
                if (needImmediateBarTick) {
                    disarmLocked();
                    armLocked(0L);
                } else {
                    armLocked(StockHold.STEP_MS);
                }
            }
        }
        emit(cluster, send, gen, snapMode, nowMs);
    }

    private static int freshCachedKmhLocked(long nowMs) {
        if (cachedKmh < 0 || cachedKmhAt == Long.MIN_VALUE) return -1;
        long age = nowMs - cachedKmhAt;
        return (age >= -StockHold.BACK_SLACK_MS && age <= speedFreshMs()) ? cachedKmh : -1;
    }

    private static void armLocked(long delayMs) {
        if (tick != null || curRaw == null) return;
        Port p = port;
        if (p == null || !p.ready()) return;
        Tick t = new Tick();
        if (p.post(t, delayMs)) tick = t;
    }

    private static void disarmLocked() {
        Tick t = tick;
        tick = null;
        if (t != null) {
            try {
                Port p = port;
                if (p != null) p.remove(t);
            } catch (Throwable ignored) { }
        }
    }

    private static void tickRun(Tick who) {
        try {
            Object clu;
            boolean early;
            boolean wasSame;
            int dm;
            long prevStockAt;
            synchronized (LOCK) {
                if (tick != who) return;
                tick = null;
                if (curRaw == null) return;
                clu = activeCluster;
                early = curEarly;
                wasSame = sameJunction;
                prevStockAt = lastPicStockAtMs;
                dm = stockAnchorM >= 0 && !stockInvalid ? (int) Math.max(0L, Math.round(stockAnchorM - stockTraveledM)) : -1;
            }
            try {
                config(StockLanes.env.getProp(PROP_OFF));
                configCfg(StockLanes.env.getProp(PROP_CFG));
            } catch (Throwable ignored) { }
            int slot = StockHold.currentSlot();
            StockLanes.Hint h = StockLanes.env.phone();
            long nowMs = StockLanes.env.nowMs();
            int freshDm = latestStockM(nowMs);
            long freshAt = latestStockAt();
            boolean isSame;
            if (wasSame && StockHold.holdingUnpassedTurn()) {
                // Audit B #3/#4: keep current turn's phone distance while StockHold holds/displays the unpassed turn
                // (ignore deferred next-junction 0x17e6 until the turn passes and the new picture/clear takes over).
                isSame = h != null && h.bd >= 0;
            } else if (freshDm >= 0 && freshAt > prevStockAt) {
                isSame = StockLanes.isSameJunction(h, freshDm, early);
            } else if (wasSame) {
                isSame = h != null && h.bd >= 0;
            } else {
                isSame = dm >= 0 && StockLanes.isSameJunction(h, dm, early);
            }
            onTick(clu, slot, h != null ? h.bd : -1, isSame, nowMs);
            synchronized (LOCK) {
                if (curRaw != null && slot == StockHold.OURS && on()) armLocked(StockHold.STEP_MS);
            }
        } catch (Throwable ignored) { }
    }

    /**
     * Periodic tick (on {@code JMKBar} thread) while a lane graphic is up.
     * Reads vehicle speed on {@code JMKBar} thread, decrements Case 2(b) stock distance continuously or updates
     * Case 2(a) phone distance, emitting {@code updateRemainDis} ONLY when the quantized visible value changes.
     */
    static void onTick(Object cluster, int slot, int phoneBd, boolean isSameJunc, long nowMs) {
        if (slot == StockHold.THEIRS) {
            onTheirs();
            return;
        }
        if (slot != StockHold.OURS || !on()) {
            onClear(cluster, slot);
            return;
        }
        boolean needSpeed;
        synchronized (LOCK) {
            if (curRaw == null) return;
            needSpeed = (!isSameJunc && mode == MODE_STOCK && !stockInvalid) || mode == MODE_PHONE || (mode == MODE_NONE && !stockInvalid) || deferredNextM >= 0;
        }
        int kmh = needSpeed ? safeSpeedKmh() : -1;
        if (needSpeed) recordSpeedFromBar(kmh, nowMs);
        int[] send = null;
        long gen = 0L;
        int snapMode = MODE_NONE;
        synchronized (LOCK) {
            if (curRaw == null) return;
            lastNowMs = nowMs;
            if (deferredNextM >= 0) {
                advanceDeferredNextLocked(kmh, nowMs);
            }
            sameJunction = isSameJunc;
            int candM = -1;
            if (isSameJunc && phoneBd >= 0) {
                mode = MODE_PHONE;
                candM = updatePhoneAnchorLocked(phoneBd, kmh, nowMs);
                if (candM < 0) {
                    send = clearIfSentLocked(slot);
                }
            } else if (!isSameJunc && mode == MODE_STOCK && !stockInvalid && stockAnchorM >= 0) {
                candM = advanceStockLocked(kmh, nowMs);
                if (candM < 0) {
                    stockInvalid = true;
                    send = clearIfSentLocked(slot);
                }
            } else if (deferredNextM >= 0 && mode == MODE_PHONE) {
                // Turn just changed and StockHold.Watch is about to consume deferredNext; avoid an interim off flicker.
            } else {
                send = clearIfSentLocked(slot);
            }
            if (candM >= 0) {
                send = applyMonotonicAndQuantizeLocked(candM, false);
            }
            if (send != null) {
                gen = ++sendGen;
                snapMode = mode;
            }
        }
        emit(cluster, send, gen, snapMode, nowMs);
    }

    /** Our lane graphic cleared or slot became NOBODY: clear distance unless CarPlay/stock owns the slot. */
    static void onClear(Object cluster, int slot) {
        int[] send;
        long gen = 0L;
        synchronized (LOCK) {
            resetPicLocked();
            rawStockM = -1;
            rawStockSeq = 0L;
            rawStockOwnedSeq = 0L;
            send = clearIfSentLocked(slot);
            if (send != null) gen = ++sendGen;
        }
        emit(cluster, send, gen, MODE_NONE, nowMsSafe());
    }

    /** Stock or CarPlay took over the cluster slot: forget tracking without clearing their distance. */
    static void onTheirs() {
        synchronized (LOCK) {
            resetPicLocked();
            rawStockM = -1;
            rawStockSeq = 0L;
            rawStockOwnedSeq = 0L;
            sentValid = false;
            sentWhole = sentUnit = sentDec = -1;
            ++sendGen; // invalidate any older in-flight emit before it reaches SEND_LOCK
        }
    }

    private static void resetPicLocked() {
        disarmLocked();
        activeCluster = null;
        curRaw = null;
        curEarly = false;
        curTurn = 0L;
        mode = MODE_NONE;
        floorM = NO_FLOOR;
        sameJunction = false;
        stockAnchorM = -1;
        stockAnchorAt = Long.MIN_VALUE;
        stockLastTickMs = Long.MIN_VALUE;
        stockTraveledM = 0.0d;
        stockInvalid = false;
        phoneAnchorM = -1;
        phoneLastTickMs = Long.MIN_VALUE;
        phoneTraveledM = 0.0d;
        clearDeferredNextLocked();
    }

    /** Audit B #7: under LOCK, track phone-mode distance and integrate vehicle speed when the phone word stays frozen while driving. */
    private static int updatePhoneAnchorLocked(int phoneBd, int kmh, long nowMs) {
        if (phoneAnchorM < 0 || phoneBd != phoneAnchorM) {
            phoneAnchorM = phoneBd;
            phoneLastTickMs = nowMs;
            phoneTraveledM = 0.0d;
            return phoneBd;
        }
        return advancePhoneLocked(phoneBd, kmh, nowMs);
    }

    private static int advancePhoneLocked(int phoneBd, int kmh, long nowMs) {
        if (phoneLastTickMs == Long.MIN_VALUE) {
            phoneLastTickMs = nowMs;
            return phoneBd;
        }
        long dt = nowMs - phoneLastTickMs;
        if (dt < -StockHold.BACK_SLACK_MS || dt > maxGapMs()) {
            return -1;
        }
        if (kmh >= 0 && dt > 0) {
            if (kmh >= StockHold.moveKmh()) {
                phoneTraveledM += (kmh / 3.6d) * (dt / 1000.0d);
            }
            phoneLastTickMs = nowMs;
        }
        return (int) Math.max(0L, Math.round(phoneAnchorM - phoneTraveledM));
    }

    /** Under LOCK: advance Case 2(b) distance via vehicle speed; returns -1 if speed unknown or clock invalid. */
    private static int advanceStockLocked(int kmh, long nowMs) {
        if (stockAnchorM < 0) return -1;
        if (kmh < 0) return -1;   // speed unknown -> clear
        if (stockLastTickMs == Long.MIN_VALUE) {
            stockLastTickMs = nowMs;
        } else {
            long dt = nowMs - stockLastTickMs;
            if (dt < -StockHold.BACK_SLACK_MS || dt > maxGapMs()) return -1;
            if (dt > 0) {
                if (kmh >= StockHold.moveKmh()) {
                    stockTraveledM += (kmh / 3.6d) * (dt / 1000.0d);
                }
                stockLastTickMs = nowMs;
            }
        }
        return (int) Math.max(0L, Math.round(stockAnchorM - stockTraveledM));
    }

    /** Under LOCK: enforce monotonic non-increasing distance on the same junction, quantize, and emit on change (or forced on a new junction). */
    private static int[] applyMonotonicAndQuantizeLocked(int candM, boolean force) {
        int m = candM;
        if (floorM != NO_FLOOR && m > floorM) {
            m = floorM;
        }
        if (m < floorM) {
            floorM = m;
        }
        int[] q = encode(m);
        if (!force && sentValid && q[0] == sentWhole && q[1] == sentUnit && q[2] == sentDec) {
            return null;
        }
        sentValid = true;
        stockWroteAfterUs = false;
        sentWhole = q[0];
        sentUnit = q[1];
        sentDec = q[2];
        return q;
    }

    /** Under LOCK: returns clear packet {0xffff, 15, 15, 0} once if we had displayed a distance and slot != THEIRS and stock did not write after us. */
    private static int[] clearIfSentLocked(int slot) {
        if (!sentValid) return null;
        sentValid = false;
        sentWhole = sentUnit = sentDec = -1;
        if (slot == StockHold.THEIRS || stockWroteAfterUs) return null;
        return new int[] { CLEAR_WHOLE, CLEAR_UNIT, CLEAR_DEC, CLEAR_TOLL };
    }

    private static int safeSpeedKmh() {
        try {
            Port p = port;
            return p == null ? -1 : p.speedKmh();
        } catch (Throwable t) {
            return -1;
        }
    }

    private static long nowMsSafe() {
        try { return StockLanes.env.nowMs(); } catch (Throwable t) { return 0L; }
    }

    private static String modeWord(int m) {
        return m == MODE_PHONE ? "phone" : m == MODE_STOCK ? "stock" : "none";
    }

    /** Short summary of the last updateRemainDis value sent to the cluster (for 1-line cluster call logging). */
    static String lastSentSummary() {
        synchronized (LOCK) {
            if (!sentValid) return "off";
            return sentWhole + "," + sentUnit + "," + sentDec + ",0";
        }
    }

    private static boolean allowLogLocked(long nowMs) {
        if (logWinStart == Long.MIN_VALUE || nowMs < logWinStart || nowMs - logWinStart >= LOG_WINDOW_MS) {
            logWinStart = nowMs;
            logWinCount = 0;
        }
        if (logWinCount >= LOG_MAX) return false;
        logWinCount++;
        return true;
    }

    /** Log one diagnostic line for an actual cluster updateLaneInfo call when (laneCount, dist) changes, capped and silent when OFF. */
    static void logClusterLanes(int laneCount) {
        if (!on()) return;
        String dist;
        boolean doLog;
        synchronized (LOCK) {
            long nowMs = lastNowMs != Long.MIN_VALUE ? lastNowMs : nowMsSafe();
            dist = sentValid ? (sentWhole + "," + sentUnit + "," + sentDec + ",0") : "off";
            if (laneCount == lastLoggedLanes && dist.equals(lastLoggedDist)) return;
            lastLoggedLanes = laneCount;
            lastLoggedDist = dist;
            doLog = allowLogLocked(nowMs);
        }
        if (!doLog) return;
        try {
            Port p = port;
            if (p != null) {
                p.log("SLanes: cluster updateLaneInfo n=" + laneCount + " dist=" + dist);
            }
        } catch (Throwable ignored) { }
    }

    /** Serialized ordered send outside LOCK: drops any decision superseded by a newer generation. */
    private static void emit(Object cluster, int[] q, long gen, int snapMode, long nowMs) {
        if (q == null || cluster == null) return;
        synchronized (SEND_LOCK) {
            boolean doLog;
            synchronized (LOCK) {
                if (gen < sendGen || gen <= emittedGen) return;
                emittedGen = gen;
                doLog = allowLogLocked(nowMs);
            }
            try {
                Port p = port;
                if (p != null) {
                    p.sendRemainDis(cluster, q[0], q[1], q[2], q[3]);
                    if (doLog) {
                        String val = q[0] == CLEAR_WHOLE ? "off" : (q[0] + "," + q[1] + "," + q[2] + "," + q[3]);
                        p.log("SLanes: cluster updateRemainDis=" + val + " mode=" + modeWord(snapMode));
                    }
                }
            } catch (Throwable t) {
                // cluster call failure must never disturb lane display
            }
        }
    }

    /** Tests only. */
    static void reset(Port p) {
        synchronized (SEND_LOCK) {
            synchronized (LOCK) {
                resetPicLocked();
                port = p == null ? new CarPort() : p;
                off = false;
                configCfg("");
                sendGen = 0L;
                emittedGen = 0L;
                cachedKmh = -1;
                cachedKmhAt = Long.MIN_VALUE;
                rawStockM = -1;
                rawStockAt = Long.MIN_VALUE;
                rawStockSeq = 0L;
                rawStockOwnedSeq = 0L;
                lastPicStockAtMs = Long.MIN_VALUE;
                lastPicStockSeq = 0L;
                sentValid = false;
                stockWroteAfterUs = false;
                sentWhole = sentUnit = sentDec = -1;
                lastLoggedLanes = -1;
                lastLoggedDist = "";
                lastNowMs = Long.MIN_VALUE;
                logWinStart = Long.MIN_VALUE;
                logWinCount = 0;
            }
        }
    }

    /** Tests only. */
    static boolean isSentValid() {
        synchronized (LOCK) { return sentValid; }
    }

    /** Tests only. */
    static int activeMode() {
        synchronized (LOCK) { return mode; }
    }
}

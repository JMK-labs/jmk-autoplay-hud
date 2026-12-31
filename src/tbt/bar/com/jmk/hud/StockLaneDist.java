package com.jmk.hud;

import java.lang.reflect.Method;
import java.util.Arrays;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */

































final class StockLaneDist {

    static final String PROP_OFF = "persist.gen5w.hud.ldist.off";

    static final String PROP_CFG = "persist.gen5w.hud.ldist.cfg";

    static final String CFG_DEFAULT = "10;60;100;30000;15000;5000";

    static final int CLEAR_WHOLE = 0xffff;
    static final int CLEAR_UNIT = 15;
    static final int CLEAR_DEC = 15;
    static final int CLEAR_TOLL = 0;

    static final int STOCK_JUMP_UP_M = 10;

    static final int STOCK_PASSED_MAX_M = 60;

    static final int STOCK_NEXT_JUNC_MIN_JUMP_M = 100;

    static final long STOCK_STALE_CAP_MS = 30000L;

    static final int KM_M = 1000;

    static final long MAX_GAP_MS = 15000L;

    static final long SPEED_FRESH_MS = 5000L;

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

        int speedKmh();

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


    private static final class Tick implements Runnable {
        public void run() {
            tickRun(this);
        }
    }


    private static final Object SEND_LOCK = new Object();
    private static final Object LOCK = new Object();
    static volatile Port port = new CarPort();
    private static volatile boolean off;


    private static long sendGen;
    private static long emittedGen;


    private static int cachedKmh = -1;
    private static long cachedKmhAt = Long.MIN_VALUE;


    private static int rawStockM = -1;
    private static long rawStockAt = Long.MIN_VALUE;
    private static long rawStockSeq;

    private static long rawStockOwnedSeq;


    private static Object activeCluster;
    private static byte[] curRaw;
    private static boolean curEarly;
    private static long curTurn;
    private static long lastPicStockAtMs = Long.MIN_VALUE;
    private static long lastPicStockSeq;
    private static int mode = MODE_NONE;

    private static final int NO_FLOOR = 1000000000;
    private static int floorM = NO_FLOOR;
    private static boolean sameJunction;
    private static Tick tick;


    private static int stockAnchorM = -1;
    private static long stockAnchorAt = Long.MIN_VALUE;
    private static long stockLastTickMs = Long.MIN_VALUE;
    private static double stockTraveledM;
    private static boolean stockInvalid;


    private static int phoneAnchorM = -1;
    private static long phoneLastTickMs = Long.MIN_VALUE;
    private static double phoneTraveledM;


    private static int deferredNextM = -1;
    private static long deferredNextAt = Long.MIN_VALUE;
    private static long deferredNextLastMs = Long.MIN_VALUE;
    private static double deferredNextTraveledM;
    private static boolean deferredNextInvalid;


    private static boolean sentValid;
    private static int sentWhole = -1, sentUnit = -1, sentDec = -1;

    private static boolean stockWroteAfterUs;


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


    static void recordSpeedFromBar(int kmh, long nowMs) {
        synchronized (LOCK) {
            cachedKmh = kmh;
            cachedKmhAt = nowMs;
        }
    }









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
















    static void onStockRemain(Object cluster, int metres, long nowMs, int slot) {
        if (slot == StockHold.THEIRS) {
            onTheirs();
            return;
        }
        if (slot != StockHold.OURS) {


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


    static boolean hasDeferredNext() {
        synchronized (LOCK) { return deferredNextM >= 0 && curRaw != null && on(); }
    }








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

                sameJunction = true;
                candM = updatePhoneAnchorLocked(phoneBd, freshCachedKmhLocked(nowMs), nowMs);
            } else if (!newJunc && effStockDm < 0 && mode == MODE_STOCK && !stockInvalid && stockAnchorM >= 0) {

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


    static void onTheirs() {
        synchronized (LOCK) {
            resetPicLocked();
            rawStockM = -1;
            rawStockSeq = 0L;
            rawStockOwnedSeq = 0L;
            sentValid = false;
            sentWhole = sentUnit = sentDec = -1;
            ++sendGen;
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


    private static int advanceStockLocked(int kmh, long nowMs) {
        if (stockAnchorM < 0) return -1;
        if (kmh < 0) return -1;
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

            }
        }
    }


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


    static boolean isSentValid() {
        synchronized (LOCK) { return sentValid; }
    }


    static int activeMode() {
        synchronized (LOCK) { return mode; }
    }
}

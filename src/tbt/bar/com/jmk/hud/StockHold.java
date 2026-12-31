package com.jmk.hud;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */


























final class StockHold {

    static final String PROP = "persist.gen5w.hud.slhold";

    static final String PROP_CFG = "persist.gen5w.hud.slh.cfg";

    static final String PROP_TURN_OFF = "persist.gen5w.hud.slhturn.off";

    static final String PROP_TURN_CFG = "persist.gen5w.hud.slht.cfg";

    static final String HOLD_DEFAULT = "50;5";
    static final String CFG_DEFAULT = "20;60;50";
    static final String TURN_CFG_DEFAULT = "30;3;5";
    static final int M_MAX = 150, S_MAX = 8;
    static final long STEP_MS = 500L;

    static final int PASS_OVER_M = 30;

    static final int MOVE_KMH = 3;

    static final long BACK_SLACK_MS = 2000L;

    static final long STUCK_CAP_MS = 600000L;

    static final int DIST_RESET_STEP_M = 5;

    static final int PIC_M = 20;

    static final int NEXT_M = 60;
    private static final int[][] CFG_BOUNDS = { { 0, 80 }, { 0, 200 }, { 10, 150 } };
    private static volatile int[] cfgVals = parseCfg(CFG_DEFAULT);

    static int[] parseCfg(String v) {
        int[] out = new int[CFG_BOUNDS.length];
        try {
            String[] a = (v == null || v.length() == 0 ? CFG_DEFAULT : v).trim().split(";", -1);
            if (a.length != out.length) return parseCfg(null);
            for (int i = 0; i < out.length; i++) {
                out[i] = Math.max(CFG_BOUNDS[i][0], Math.min(CFG_BOUNDS[i][1], Integer.parseInt(a[i])));
            }
            return out;
        } catch (Throwable t) {
            return parseCfg(null);
        }
    }

    static void configExt(String v) { cfgVals = parseCfg(v); }
    static int picM() { return cfgVals[0]; }
    static int nextM() { return cfgVals[1]; }
    static int passM() { return cfgVals[2]; }

    private static final int[] TURN_CFG_DEF_VALS = { PASS_OVER_M, MOVE_KMH, DIST_RESET_STEP_M };
    private static final int[][] TURN_CFG_BOUNDS = { { 0, 150 }, { 1, 15 }, { 1, 50 } };
    private static volatile int[] turnCfgVals = TURN_CFG_DEF_VALS.clone();


    static int[] parseTurnCfg(String v) {
        if (v == null || v.length() == 0) return TURN_CFG_DEF_VALS.clone();
        try {
            String[] a = v.trim().split(";", -1);
            if (a.length != TURN_CFG_BOUNDS.length) return TURN_CFG_DEF_VALS.clone();
            int[] out = new int[TURN_CFG_BOUNDS.length];
            for (int i = 0; i < out.length; i++) {
                int x = Integer.parseInt(a[i]);
                if (x < TURN_CFG_BOUNDS[i][0] || x > TURN_CFG_BOUNDS[i][1]) return TURN_CFG_DEF_VALS.clone();
                out[i] = x;
            }
            return out;
        } catch (Throwable t) {
            return TURN_CFG_DEF_VALS.clone();
        }
    }

    static void configTurnCfg(String v) { turnCfgVals = parseTurnCfg(v); }
    static int passOverM() { return turnCfgVals[0]; }
    static int moveKmh() { return turnCfgVals[1]; }
    static int distResetStepM() { return turnCfgVals[2]; }


    interface Port {

        boolean ready();
        boolean post(Runnable r, long ms);
        void remove(Runnable r);

        boolean canSend(Object cluster);
        void send(Object cluster, byte[] frame) throws Throwable;

        int speedKmh();
    }


    private static final class CarPort implements Port {
        private final Object speedLock = new Object();
        private Method threadM, laneM, speedM;
        private Object sysService;
        private boolean resolved, speedFailed;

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
            if (h != null) h.removeCallbacks(r);
        }

        private synchronized Method lane(Object cluster) throws Exception {
            if (laneM == null || laneM.getDeclaringClass() != cluster.getClass()) laneM = cluster.getClass().getMethod("updateLaneInfo", byte[].class);
            return laneM;
        }

        public boolean canSend(Object cluster) {
            try {
                return cluster != null && lane(cluster) != null;
            } catch (Throwable t) {
                return false;
            }
        }

        public void send(Object cluster, byte[] frame) throws Throwable {
            try {
                lane(cluster).invoke(cluster, new Object[] { frame });
            } catch (InvocationTargetException e) {
                throw e.getCause() == null ? e : e.getCause();
            }
        }


        public int speedKmh() {
            Object svc;
            Method m;
            synchronized (speedLock) {
                if (speedFailed) return -1;
                svc = sysService;
                m = speedM;
            }
            try {
                if (svc == null || m == null) {
                    String name = (String) Class.forName("com.hkmc.Service").getField("SYSTEM_SERVICE").get(null);
                    Object binder = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, name);
                    if (binder == null) return -1;
                    Class<?> k = Class.forName("com.hkmc.micom.ISystemService");
                    svc = Class.forName("com.hkmc.micom.ISystemService$Stub").getMethod("asInterface", Class.forName("android.os.IBinder")).invoke(null, binder);
                    m = k.getMethod("getVehicleSpeed");
                    synchronized (speedLock) {
                        sysService = svc;
                        speedM = m;
                    }
                }
                Object r = m.invoke(svc);
                int v = r instanceof Integer ? ((Integer) r).intValue() : -1;
                return v >= 0 && v <= 300 ? v : -1;
            } catch (Throwable x) {
                Throwable c = x instanceof InvocationTargetException && x.getCause() != null ? x.getCause() : x;
                synchronized (speedLock) {
                    sysService = null;
                    if (c instanceof ClassNotFoundException || c instanceof NoSuchMethodException || c instanceof NoSuchFieldException) speedFailed = true;
                }
                return -1;
            }
        }
    }

    static final int OURS = 0, THEIRS = 1, NOBODY = 2;


    private static final class Now {
        final long ms;
        final boolean on;
        final int slot;

        final StockLanes.Hint h;

        final long turn;

        final long turnRaw;

        final int gap, lanes;

        final long said;


        Now(Now n, StockLanes.Hint h) {
            ms = n.ms;
            on = n.on;
            slot = n.slot;
            turn = n.turn;
            turnRaw = n.turnRaw;
            gap = n.gap;
            lanes = n.lanes;
            said = n.said;
            this.h = h;
        }

        Now(boolean on) {
            this.on = on;
            ms = StockLanes.env.nowMs();
            int role = StockLanes.env.role();
            h = StockLanes.env.phone();
            slot = role == MainOwner.ROLE_CP || (role == MainOwner.ROLE_AA && h != null && !StockLanes.phoneHasNoLanes(h)) ? THEIRS : on && role == MainOwner.ROLE_AA ? OURS : NOBODY;
            String tv = StockLanes.env.getProp(SlanesNext.KEY_TURN);
            turn = turnOf(tv, ms);
            turnRaw = turnRawOf(tv);
            gap = h == null ? -1 : StockLanes.gap(null, StockLanes.fresh(StockLanes.env.next()), h.bd);
            lanes = StockLanes.sectionMetres(ms);
            said = StockLanes.sectionSaid();
        }


        boolean mine() { return slot == OURS && h != null; }
    }


    static long turnOf(String v, long now) {
        try {
            String[] a = v.split(";", -1);
            long age = now - Long.parseLong(a[1]);
            return a.length == 3 && "1".equals(a[0]) && age >= 0 && age <= StockLanes.AGE_MS ? Math.max(0L, Long.parseLong(a[2])) : 0L;
        } catch (Throwable t) {
            return 0L;
        }
    }


    static long turnRawOf(String v) {
        try {
            if (v == null || v.length() == 0) return 0L;
            String[] a = v.split(";", -1);
            return a.length == 3 && "1".equals(a[0]) ? Math.max(0L, Long.parseLong(a[2])) : 0L;
        } catch (Throwable t) {
            return 0L;
        }
    }

    private static final class Task implements Runnable {
        final int gen;

        Task(int gen) { this.gen = gen; }

        public void run() { check(this); }
    }


    private static final class Watch implements Runnable {
        public void run() { watch(this); }
    }

    static Port port = new CarPort();
    private static final Object LOCK = new Object();
    private static volatile int metres, seconds;

    private static volatile boolean turnHoldOff;

    private static volatile boolean busy;
    private static boolean held, sending, dead, startedStale;
    private static int gen;

    private static Task task;
    private static Object cluster;
    private static byte[] raw;
    private static long turn;
    private static StockLanes.Hint hint;
    private static long since, lastTickMs, unknownMs, hintLostMs;
    private static double traveledM;
    private static int checks, max, startM, targetM, lastPhoneBd, leastM, got;

    private static volatile byte[] shownRaw;
    private static long shownTurn, shownAt, calls;
    private static boolean shownEarly;

    private static volatile Watch watch;
    private static Object lastCluster;
    private static byte[] shownOut;
    private static int shownM, shownSec, nearM;

    private static int cameM, shownRank;

    private static long secAt;
    private static boolean blind;

    static final int PASS_M = 50;

    private static boolean pendingNextJunc;
    private static int pendingNextJuncM = -1;

    private static volatile boolean slipHeld;
    private static int slipTargetM;
    private static double slipTraveledM;
    private static long slipLastTickMs;

    private static long spent;

    private static byte[] pendGate, pendFrame;
    private static Object pendGateCluster, pendCluster;

    private StockHold() {
    }


    static void config(String v) {
        int m = 0, s = 0;
        try {
            String[] a = (v == null || v.length() == 0 ? HOLD_DEFAULT : v).split(";", -1);
            if (a.length == 2) {
                m = Integer.parseInt(a[0]);
                s = Integer.parseInt(a[1]);
            }
        } catch (Throwable t) {
            m = 0;
        }
        boolean ok = m > 0 && m <= M_MAX && s > 0 && s <= S_MAX;
        seconds = ok ? s : 0;
        metres = ok ? m : 0;
    }

    static boolean enabled() { return metres > 0 && seconds > 0; }

    static void configTurn(String off) { turnHoldOff = "1".equals(off); }

    static boolean turnHoldOff() { return turnHoldOff; }

    static boolean busy() { return busy; }


    static byte[] gate(Object clu, byte[] gated, boolean proj, boolean on, byte[] f) {
        Now n = new Now(on);
        boolean lane = gated == null && proj && StockLanes.isLaneFrame(f), clear = lane && (f[1] & 0xff) == 0;
        lane = clear || (lane && n.mine() && (f[1] & 0xff) <= StockLanes.MAX_LANES && !StockLanes.isToll(f));
        String end = null, line = null;
        byte[] last = null;
        Task cancel = null;
        long call;
        synchronized (LOCK) {
            call = ++calls;
            lastCluster = clu;
            if (sending) {
                if (gated != null) {
                    pendGate = gated.clone();
                    pendGateCluster = clu;
                    pendFrame = null;
                    pendCluster = null;
                } else if (lane) {
                    pendFrame = f.clone();
                    pendCluster = clu;
                }
                return null;
            }
            if (held) {
                end = gated != null || !proj ? "cleared" : ends(n, -1, false);
                if (end == null && lane && !clear && !waits(f, n)) end = "new";
                if (n.h == null) n = new Now(n, hint);
                if (end == null) {
                    if (lane) {
                        raw = f.clone();
                        got++;
                    }
                    return null;
                }
                last = lane ? f.clone() : raw;
                Task[] outT = new Task[1];
                line = finish(end, n, outT);
                cancel = outT[0];
            }
        }
        if (cancel != null) port.remove(cancel);
        if (end != null) {
            log(line);
            if (gated != null) return shown(gated, null, n, call);
            if (n.slot == THEIRS) { StockLaneDist.onTheirs(); return null; }
            return make(last, n, shows(end), call, "dist".equals(end));
        }
        if (lane && n.mine() && begin(clu, f, n)) return null;
        int prevCame = -1;
        if (lane && !clear && n.mine() && n.lanes < 0 && StockLanes.looksAgain()) {
            synchronized (LOCK) {
                if (shownRaw != null && n.turn != 0 && n.turn == shownTurn && cameM > 0 && Arrays.equals(f, shownRaw)
                        && !(shownSec >= 0 && shownM > 0 && shownSec - (shownM - n.h.bd) < 0)) {
                    prevCame = cameM;
                }
            }
        }
        byte[] r = StockLanes.answer(on, false, gated, proj, f, prevCame);
        if (r == null && clear && n.slot == NOBODY && StockLanes.isShown()) return clear(n, call);
        return lane ? (prevCame > 0 ? shown(r, f, n, call, n.lanes, prevCame, false) : shown(r, f, n, call)) : r;
    }





    static void theirs() {
        StockLaneDist.onTheirs();
        if (shownRaw == null && watch == null) return;
        synchronized (LOCK) {
            shownAt = ++calls;
            forgetPicture();
        }
    }


    private static void forgetPicture() {
        shownRaw = null;
        shownOut = null;
        shownTurn = 0;
        shownEarly = false;
        pendingNextJunc = false;
        pendingNextJuncM = -1;
        slipHeld = false;
        slipTargetM = 0;
        slipTraveledM = 0.0d;
        slipLastTickMs = 0L;
        Watch w = watch;
        watch = null;
        try {
            if (w != null) port.remove(w);
        } catch (Throwable x) {

        }
    }


    private static boolean shows(String end) {
        return end.equals("passed") || end.equals("turn") || end.equals("dist") || end.equals("cap") || end.equals("new");
    }





    private static boolean waits(byte[] f, Now n) {
        if ((f[1] & 0xff) == 0) return true;
        return n.lanes >= 0 ? n.lanes > n.h.bd + StockLanes.DSAME_DEFAULT : n.h.bd <= picM();
    }


    private static boolean begin(Object clu, byte[] f, Now n) {
        boolean thread;
        final long curTurn = turnHoldOff ? n.turn : (n.turn != 0 ? n.turn : n.turnRaw);
        synchronized (LOCK) {
            if (!enabled() || dead || held || sending || shownRaw == null || shownEarly || slipHeld || !StockLanes.isShown() || curTurn == 0 || curTurn != shownTurn || curTurn == spent
                    || n.h.bd <= 0 || n.h.bd > metres || (n.gap >= 0 && n.gap <= nextM()) || Arrays.equals(f, shownRaw) || !waits(f, n)) return false;
        }
        thread = port.ready() && port.canSend(clu);
        synchronized (LOCK) {
            if (held || sending) return false;
            Task t = new Task(++gen);
            if (!thread || !port.post(t, STEP_MS)) {
                spent = curTurn;
                thread = false;
            } else {
                held = busy = true;
                startedStale = !turnHoldOff && n.turn == 0;
                task = t;
                cluster = clu;
                raw = f.clone();
                turn = curTurn;
                hint = n.h;
                since = lastTickMs = n.ms;
                unknownMs = 0L;
                hintLostMs = 0L;
                traveledM = 0.0d;
                checks = 0;
                max = (int) (seconds * 1000L / STEP_MS);
                startM = targetM = lastPhoneBd = leastM = n.h.bd;
                got = 1;
            }
        }
        if (!thread) log("SLanes: hold end=nothread ms=0 m=" + n.h.bd + "->" + n.h.bd + " got=0 last=-");
        return thread;
    }


    static int readSpeedKmh() { return readSpeed(); }
    static Object lastClusterObj() { synchronized (LOCK) { return lastCluster; } }
    static int currentSlot() { return new Now(StockLanes.on()).slot; }

    private static int readSpeed() {
        int res = -1;
        try {
            int v = port.speedKmh();
            if (v >= 0) res = v;
        } catch (Throwable t) {

        }
        if (res < 0) {
            try {
                res = StockLanes.curKmh();
            } catch (Throwable t) {
                res = -1;
            }
        }
        StockLaneDist.recordSpeedFromBar(res, StockLanes.env.nowMs());
        return res;
    }


    private static String ends(Now n, int kmh, boolean advance) {
        if (n.slot == THEIRS) return "owner";
        if (n.slot != OURS) return n.on ? "cleared" : "off";
        if (turnHoldOff) {
            if (n.h != null) {
                if (n.turn == 0) return "turn";
                if (n.turn != turn) return "passed";
                if (n.h.bd > 0 && n.h.bd < leastM) leastM = n.h.bd;
            }
            if (!enabled()) return "cap";
            return checks >= max || n.ms - since >= seconds * 1000L || n.ms < since ? "cap" : null;
        }

        if (n.turnRaw == 0) return "turn";
        if (n.turnRaw != turn) return "passed";
        if (n.h != null && n.h.bd > 0 && n.h.bd < leastM) leastM = n.h.bd;
        if (!enabled()) return "cap";

        if (n.ms + BACK_SLACK_MS < since || n.ms + BACK_SLACK_MS < lastTickMs || n.ms - lastTickMs > StockLanes.AGE_MS) return "cap";
        if (advance) {

            if (startedStale) {
                startedStale = false;
                if (kmh < 0 || kmh >= moveKmh()) return "turn";
            }
            long dt = n.ms > lastTickMs ? n.ms - lastTickMs : 0L;
            if (n.ms > lastTickMs) lastTickMs = n.ms;
            long step = Math.min(dt, 2000L);
            if (n.h != null) {
                hintLostMs = 0L;

                if (n.h.bd > 0) {
                    if (n.h.bd >= lastPhoneBd + distResetStepM()) {
                        traveledM = 0.0d;
                        targetM = n.h.bd;
                        lastPhoneBd = n.h.bd;
                    } else if (n.h.bd < lastPhoneBd) {
                        lastPhoneBd = n.h.bd;
                        if (traveledM == 0.0d && n.h.bd < targetM) targetM = n.h.bd;
                    }
                }
            }
            if (kmh >= 0) {
                unknownMs = 0L;

                if (kmh >= moveKmh() && step > 0) traveledM += (kmh / 3.6d) * (step / 1000.0d);
                if (traveledM >= targetM + passOverM()) return "dist";

                if (kmh < moveKmh() && n.h == null) {
                    hintLostMs += step;
                    if (hintLostMs >= STUCK_CAP_MS) return "cap";
                }
            } else if (n.h == null) {

                unknownMs += step;
                if (unknownMs >= seconds * 1000L) return "cap";
            } else {
                unknownMs = 0L;
            }
        }
        return null;
    }


    private static String finish(String end, Now n, Task[] cancelOut) {
        String l = "SLanes: hold end=" + end + " ms=" + (n.ms - since) + " m=" + startM + "->" + leastM + " got=" + got + " last=" + ((raw[1] & 0xff) == 0 ? "clear" : "pic")
                + (turnHoldOff ? "" : " d=" + Math.round(traveledM));
        if (end.equals("cap") || end.equals("dist")) spent = turn;
        gen++;
        held = false;
        startedStale = false;
        busy = sending;
        if (cancelOut != null) cancelOut[0] = task;
        task = null;
        raw = null;
        cluster = null;
        return l;
    }


    private static void check(Task t) {
        try {
            Now n = new Now(StockLanes.on());
            int kmh = turnHoldOff ? -1 : readSpeed();
            Object clu;
            byte[] last;
            String end, line;
            Task cancel = null;
            long call;
            synchronized (LOCK) {
                if (!held || t.gen != gen) return;
                checks++;
                end = ends(n, kmh, true);
                if (n.h == null) n = new Now(n, hint);
                if (end == null) {
                    if (port.post(t, STEP_MS)) return;
                    end = "cap";
                }
                clu = cluster;
                last = raw;
                call = ++calls;
                Task[] outT = new Task[1];
                line = finish(end, n, outT);
                cancel = outT[0];
                busy = sending = true;
            }
            if (cancel != null) port.remove(cancel);
            log(line);
            emit(clu, make(last, n, shows(end), call, "dist".equals(end)), call);
        } catch (Throwable x) {
            broken(x);
        }
    }








    private static void watch(Watch w) {
        try {
            Now n = new Now(StockLanes.on());
            int slipKmh = slipHeld ? readSpeed() : -1;
            boolean slipOppLeft = slipHeld && StockLanes.isOppositeLeft(n.h);
            boolean told = n.h != null && StockLanes.told(n.h);
            Nearer near = told ? nearer(w, n) : null;
            boolean hasDeferred = StockLaneDist.hasDeferredNext();
            Object clu;
            byte[] last, before;
            int section;
            long call;
            String line;
            boolean known;
            boolean doNextJunc = false;
            boolean fromDeferred = false;
            boolean slipOppRelease = false;
            int nextJuncM = -1;
            synchronized (LOCK) {
                if (watch != w) return;
                watch = null;
                if (dead || shownRaw == null || n.slot != OURS || !enabled() || !StockLanes.paintsAgain()) {
                    slipHeld = false;
                    return;
                }
                if (slipHeld) {
                    if (n.turn == shownTurn && n.h != null && n.h.bd > 0 && (nearM <= 0 || n.h.bd < nearM)) nearM = n.h.bd;
                    if (n.turnRaw == 0) {
                        slipHeld = false;
                    } else {
                        long dt = n.ms > slipLastTickMs ? n.ms - slipLastTickMs : 0L;
                        if (n.ms > slipLastTickMs) slipLastTickMs = n.ms;
                        long step = Math.min(dt, 2000L);
                        if (slipKmh >= moveKmh() && step > 0) slipTraveledM += (slipKmh / 3.6d) * (step / 1000.0d);
                        if (slipTraveledM >= slipTargetM + passOverM()) {
                            slipHeld = false;
                        } else if (n.turn != 0 && n.turn != shownTurn) {
                            boolean passedTurn = (nearM > 0 && nearM <= passM()) || (shownM > 0 && slipTraveledM >= shownM - passM());
                            if (!passedTurn) {

                                slipHeld = false;
                            } else if (slipOppLeft && n.h != null && n.h.bd > 0) {
                                int remM = Math.max(0, slipTargetM - (int) Math.round(slipTraveledM));
                                if (n.h.bd <= remM + LaneEngineV2.metres[LaneEngineV2.SAME]) {

                                    slipHeld = false;
                                    slipOppRelease = true;
                                }
                            }
                        }
                        if (slipHeld) {
                            pendingNextJunc = false;
                            pendingNextJuncM = -1;
                            arm();
                            return;
                        }
                    }
                }
                doNextJunc = pendingNextJunc;
                nextJuncM = pendingNextJuncM;
                pendingNextJunc = false;
                pendingNextJuncM = -1;
                boolean same = n.turn == shownTurn;
                if (same && n.h != null && n.h.bd > 0 && (nearM <= 0 || n.h.bd < nearM)) nearM = n.h.bd;
                if (near != null && (held || sending || !same || near.at != shownAt || doNextJunc)) near = null;
                if (doNextJunc && (held || (shownTurn != 0L && same && !shownEarly))) {

                    doNextJunc = false;
                }
                if (held || sending || (!doNextJunc && ((same && near == null) || n.turn == 0 || !told))) {
                    if (doNextJunc) {
                        pendingNextJunc = true;
                        pendingNextJuncM = nextJuncM;
                    }
                    arm();
                    return;
                }
                if (doNextJunc) {
                    clu = lastCluster;
                    last = shownRaw;
                    before = shownOut;
                    call = ++calls;
                    if (!port.canSend(clu)) {
                        pendingNextJunc = true;
                        pendingNextJuncM = nextJuncM;
                        arm();
                        return;
                    }
                    busy = sending = true;
                    known = true;
                    section = nextJuncM >= 0 ? nextJuncM : StockLanes.NO_COLOUR;
                    line = null;
                } else if (near != null) {
                    clu = lastCluster;
                    last = shownRaw;
                    before = shownOut;
                    call = ++calls;
                    if (!port.canSend(clu)) {
                        arm();
                        return;
                    }
                    busy = sending = true;
                    known = false;
                    section = near.sec;
                    line = null;
                } else if (hasDeferred) {
                    fromDeferred = true;
                    clu = lastCluster;
                    last = shownRaw;
                    before = shownOut;
                    call = ++calls;
                    if (!port.canSend(clu)) {
                        arm();
                        return;
                    }
                    busy = sending = true;
                    known = true;
                    section = StockLanes.NO_COLOUR;
                    line = null;
                } else {
                    known = shownSec >= 0 && shownM > 0;
                    boolean passed = nearM > 0 && nearM <= passM();
                    int ahead = !known ? -1 : passed ? shownSec - shownM : shownSec - (shownM - Math.max(0, nearM));
                    int minAhead = (passed && !slipOppRelease) ? StockLanes.DSAME_DEFAULT : 0;
                    if (known && ahead <= minAhead) return;
                    section = known ? ahead : StockLanes.NO_COLOUR;
                    clu = lastCluster;
                    last = shownRaw;
                    before = shownOut;
                    call = ++calls;
                    line = "SLanes: again " + (passed ? "passed" : "replaced") + " m=" + shownM + "->" + nearM + " lanes=" + shownSec + " now=" + (known ? String.valueOf(ahead) : "?");
                    if (!port.canSend(clu)) {
                        arm();
                        return;
                    }
                    busy = sending = true;
                }
            }
            log(line);
            if (fromDeferred) {
                int defM = StockLaneDist.consumeDeferredNext(n.ms);
                if (defM == -2) {
                    emit(clu, null, call);
                    synchronized (LOCK) { arm(); }
                    return;
                }
                section = defM >= 0 ? defM : StockLanes.NO_COLOUR;
                StockLanes.newTurn();
                byte[] out = StockLanes.frame(last, true, n.h, section);
                if (out == null) throw new IllegalStateException();
                boolean changed = !Arrays.equals(out, before);
                log("SLanes: deferred-next repaint sec=" + section + " changed=" + changed);
                shown(out, last, n, call, section >= 0 ? section : -1, n.h != null ? n.h.bd : -1, section < 0);
                emit(clu, changed ? out : null, call);
                return;
            }
            if (doNextJunc) {
                int liveM = StockLaneDist.currentSectionM(n.ms);
                if (liveM == StockLanes.NO_COLOUR) section = StockLanes.NO_COLOUR;
                else if (liveM >= 0) section = liveM;
            }
            StockLanes.newTurn();
            byte[] out = near == null ? StockLanes.frame(last, true, n.h, section) : StockLanes.frame(last, true, n.h, section, near.came);
            if (out == null) throw new IllegalStateException();
            if (doNextJunc) {
                boolean changed = !Arrays.equals(out, before);
                log("SLanes: next-junc repaint sec=" + section + " changed=" + changed);
                shown(out, last, n, call, section >= 0 ? section : -1, n.h != null ? n.h.bd : -1, section < 0);
                emit(clu, changed ? out : null, call);
                return;
            }
            if (near != null) {
                int nr = StockLanes.lastRank();
                int[] mm = LaneEngineV2.metres;
                int shortBy = n.h.bd - section;
                int behindLim = StockLanes.lastSlip() ? LaneEngineV2.rslipMaxM : mm[LaneEngineV2.BEHIND];
                boolean badTurn = nr >= StockLanes.R_TURN && (section < 0 || shortBy > mm[LaneEngineV2.SAME] || shortBy < -behindLim);
                if (nr <= near.rank || badTurn) {
                    emit(clu, null, call);
                    synchronized (LOCK) {
                        arm();
                    }
                    return;
                }
            }
            if (near != null) shown(out, last, n, call, section, near.came, false);
            else shown(out, last, n, call, known ? section : -1, n.h.bd, !known);
            emit(clu, Arrays.equals(out, before) ? null : out, call);
        } catch (Throwable x) {
            broken(x);
        }
    }


    private static final class Nearer {
        final long at;
        final int sec, came, rank;

        Nearer(long at, int sec, int came, int rank) {
            this.rank = rank;
            this.at = at;
            this.sec = sec;
            this.came = came;
        }
    }






    private static Nearer nearer(Watch w, Now n) {
        if (n.slot != OURS || n.turn == 0 || n.h.bd <= 0 || !StockLanes.looksAgain()) return null;
        byte[] f;
        long at;
        int m, sec, came, rank;
        synchronized (LOCK) {
            if (watch != w || held || sending || shownRaw == null || n.turn != shownTurn || shownRank >= StockLanes.R_TURN) return null;
            if (blind) return null;
            if (n.lanes >= 0 && n.said > secAt) {

                int most = shownSec >= 0 && shownM > 0 ? Math.max(0, shownSec - (shownM - n.h.bd)) : n.h.bd;
                secAt = n.said;
                if (n.lanes <= most + LaneEngineV2.metres[LaneEngineV2.JUMP]) {
                    shownSec = n.lanes;
                    shownM = n.h.bd;
                }
            }
            f = shownRaw;
            at = shownAt;
            m = shownM;
            sec = shownSec;
            came = cameM;
            rank = shownRank;
        }
        boolean known = sec >= 0 && m > 0;
        if (!known) return null;
        sec -= m - n.h.bd;
        if (sec < 0) return null;
        int nr = StockLanes.rankNow(f, n.h, sec, came);
        if (nr <= rank) return null;
        int[] mm = LaneEngineV2.metres;
        int shortBy = n.h.bd - sec;
        int behindLim = StockLanes.lastSlip() ? LaneEngineV2.rslipMaxM : mm[LaneEngineV2.BEHIND];

        if (nr >= StockLanes.R_TURN && (shortBy > mm[LaneEngineV2.SAME] || shortBy < -behindLim)) {
            return null;
        }
        return new Nearer(at, sec, came, rank);
    }


    private static void arm() {
        if (watch != null || shownRaw == null || shownTurn == 0 || dead) return;
        Watch w = new Watch();
        if (port.ready() && port.post(w, STEP_MS)) watch = w;
    }







    static boolean holdingUnpassedTurn() {
        long nowTurn = 0L;
        try {
            long ms = StockLanes.env.nowMs();
            nowTurn = turnOf(StockLanes.env.getProp(SlanesNext.KEY_TURN), ms);
        } catch (Throwable ignored) { }
        synchronized (LOCK) {
            if (held || (slipHeld && shownRaw != null)) return true;
            return shownRaw != null && shownTurn != 0L && nowTurn == shownTurn && !shownEarly;
        }
    }







    static void onStockNextJunction(int newStockM) {
        try {
            if (holdingUnpassedTurn()) return;
            synchronized (LOCK) {
                if (dead || shownRaw == null) return;
                pendingNextJunc = true;
                pendingNextJuncM = newStockM;
                if (!held && !sending) arm();
            }
        } catch (Throwable ignored) { }
    }


    private static void emit(Object clu, byte[] first, long at) throws Throwable {
            byte[] out = first;
            long call = at;
            Now n;
            boolean own = true;
            while (true) {
                int did = out == null ? NOTHING : send(clu, out, own);
                if (out != null && (did == NOTHING || did == CLEARED)) clearSlot(currentSlot(), call);
                if (did == LOST) {
                    clearSlot(currentSlot(), call);
                    port.send(clu, StockLanes.clearFrame());
                }
                if (did != NOTHING) own = did == PICTURE;
                byte[] g, p;
                Object gc;
                synchronized (LOCK) {
                    g = pendGate;
                    gc = pendGateCluster;
                    p = pendFrame;
                    clu = pendCluster;
                    pendGate = pendFrame = null;
                    pendGateCluster = pendCluster = null;
                    if (g == null && p == null) {
                        sending = busy = false;
                        return;
                    }
                    call = ++calls;
                }
                if (g != null) {
                    clearSlot(THEIRS, call);
                    port.send(gc, g);
                    own = false;
                }
                n = p == null ? null : new Now(StockLanes.on());
                boolean blocked = n == null || (!own && (p[1] & 0xff) > 0 && !n.mine());
                out = blocked ? null : make(p, n, true, call);
            }
    }

    private static void broken(Throwable x) {
            while (true) {
                byte[] g;
                Object gc;
                boolean was = false;
                synchronized (LOCK) {
                    g = pendGate;
                    gc = pendGateCluster;
                    pendGate = null;
                    pendGateCluster = null;
                    if (g == null) was = forget();
                }
                if (g == null) {
                    failed(was, x);
                    return;
                }
                try {
                    port.send(gc, g);
                } catch (Throwable y) {

                }
            }
    }


    private static final int NOTHING = 0, CLEARED = 1, PICTURE = 2, LOST = 3;


    private static int send(Object clu, byte[] out, boolean own) throws Throwable {
        boolean pic = (out[1] & 0xff) > 0;
        int slot = new Now(StockLanes.on()).slot;
        if (slot == THEIRS) return NOTHING;
        if (slot != OURS && pic) {
            if (!own) return NOTHING;
            out = StockLanes.clearFrame();
            pic = false;
        }
        port.send(clu, out);
        return !pic ? CLEARED : new Now(StockLanes.on()).slot == OURS ? PICTURE : LOST;
    }


    static void fail(Throwable x) {
        boolean was;
        synchronized (LOCK) {
            was = forget();
        }
        failed(was, x);
    }


    private static boolean forget() {
        boolean was = held || sending;
        dead = true;
        gen++;
        held = sending = busy = startedStale = false;
        slipHeld = false;
        slipTargetM = 0;
        slipTraveledM = 0.0d;
        slipLastTickMs = 0L;
        Task t = task;
        task = null;
        raw = null;
        cluster = null;
        pendFrame = null;
        pendCluster = null;
        shownRaw = null;
        Watch w = watch;
        watch = null;
        try {
            if (t != null) port.remove(t);
            if (w != null) port.remove(w);
        } catch (Throwable y) {

        }
        return was;
    }


    private static void failed(boolean was, Throwable x) {
        if (was) StockLanes.markShownAgain();
        log("SLanes: hold end=err " + x.getClass().getSimpleName());
    }


    private static byte[] make(byte[] f, Now n, boolean show, long call) {
        return make(f, n, show, call, false);
    }


    private static byte[] make(byte[] f, Now n, boolean show, long call, boolean noColour) {
        if (!show || !n.mine() || (f[1] & 0xff) <= 0) return clear(n, call);
        return noColour
                ? shown(StockLanes.frame(f, true, n.h, StockLanes.NO_COLOUR), f, n, call, -1, 0, true)
                : shown(StockLanes.frame(f, true, n.h), f, n, call);
    }


    private static byte[] clear(Now n, long call) {
        shown(null, null, n, call);
        return StockLanes.clearFrame();
    }

    private static void clearSlot(int slot, long call) {
        shown(null, null, null, call, -1, 0, false, slot, Long.MIN_VALUE);
    }


    private static byte[] shown(byte[] out, byte[] f, Now n, long call) {
        return shown(out, f, n, call, n == null ? -1 : n.lanes, n == null || n.h == null ? 0 : n.h.bd, false, n == null ? NOBODY : n.slot, n == null ? Long.MIN_VALUE : n.said);
    }


    private static byte[] shown(byte[] out, byte[] f, Now n, long call, int sec, int came, boolean unsure) {
        return shown(out, f, n, call, sec, came, unsure, n == null ? NOBODY : n.slot, n == null ? Long.MIN_VALUE : n.ms);
    }

    private static byte[] shown(byte[] out, byte[] f, Now n, long call, int sec, int came, boolean unsure, int slot, long secAtMs) {
        boolean pic = out != null && f != null && (f[1] & 0xff) > 0, early = pic && StockLanes.lastEarly(), slip = pic && StockLanes.lastSlip() && sec > 0;
        int rank = StockLanes.lastRank();
        Object cluForDist;
        boolean wasPic;
        synchronized (LOCK) {
            if (call < shownAt) return out;
            shownAt = call;
            cluForDist = lastCluster;
            wasPic = shownRaw != null;
            if (!pic) {
                forgetPicture();
            } else {
                shownRaw = f.clone();
                shownTurn = turnHoldOff ? n.turn : (n.turn != 0 ? n.turn : n.turnRaw);
                shownEarly = early;
                shownOut = out;
                shownM = nearM = n.h != null ? n.h.bd : 0;
                shownSec = sec;
                cameM = came;
                secAt = n.ms;
                shownRank = rank;
                blind = unsure;
                pendingNextJunc = false;
                pendingNextJuncM = -1;
                if (slip) {
                    slipHeld = true;
                    slipTargetM = sec;
                    slipTraveledM = 0.0d;
                    slipLastTickMs = n.ms;
                } else {
                    slipHeld = false;
                    slipTargetM = 0;
                    slipTraveledM = 0.0d;
                    slipLastTickMs = 0L;
                }
                if (StockLanes.paintsAgain()) arm();
            }
        }
        if (!pic) {
            if (slot == THEIRS) {
                StockLaneDist.onTheirs();
            } else {
                StockLaneDist.onClear(cluForDist, slot);
                if (wasPic && cluForDist != null) {
                    StockLaneDist.logClusterLanes(0);
                }
            }
        } else if (n != null && n.slot == OURS) {
            int dm = unsure ? -1 : (sec >= 0 ? sec : (n.lanes >= 0 ? n.lanes : StockLaneDist.latestStockM(n.ms)));
            long dAtMs = unsure ? Long.MIN_VALUE : (sec >= 0 ? secAtMs : (n.lanes >= 0 ? n.said : StockLaneDist.latestStockAt()));
            long tKey = turnHoldOff ? n.turn : (n.turn != 0 ? n.turn : n.turnRaw);
            StockLaneDist.onPicture(cluForDist, f, n.h != null ? n.h.bd : -1, dm, dAtMs, StockLanes.isSameJunction(n.h, dm, early), early, tKey, n.ms);
            if (cluForDist != null) {
                StockLaneDist.logClusterLanes(out[1] & 0xff);
            }
        }
        return out;
    }

    private static void log(String s) {
        try {
            if (s != null) StockLanes.env.log(s);
        } catch (Throwable t) {

        }
    }


    static void reset(Port p) {
        synchronized (LOCK) {
            port = p == null ? new CarPort() : p;
            metres = seconds = 0;
            turnHoldOff = false;
            configTurnCfg("");
            lastTickMs = unknownMs = hintLostMs = 0L;
            traveledM = 0.0d;
            targetM = lastPhoneBd = 0;
            held = sending = busy = dead = startedStale = false;
            task = null;
            raw = shownRaw = pendFrame = pendGate = null;
            cluster = pendCluster = pendGateCluster = null;
            watch = null;
            lastCluster = null;
            shownOut = null;
            shownM = shownSec = nearM = cameM = shownRank = 0;
            pendingNextJunc = false;
            pendingNextJuncM = -1;
            slipHeld = false;
            slipTargetM = 0;
            slipTraveledM = 0.0d;
            slipLastTickMs = 0L;
            blind = false;
            turn = shownTurn = spent = 0;
            hint = null;
            gen++;
        }
    }


    static boolean pictureUp() { return shownRaw != null; }


    static String state() {
        synchronized (LOCK) {
            return (held ? "held" : "") + (sending ? "sending" : "") + (dead ? "dead" : "") + (busy ? "" : "idle");
        }
    }
}

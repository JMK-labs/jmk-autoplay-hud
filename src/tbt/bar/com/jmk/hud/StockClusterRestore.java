package com.jmk.hud;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud (AGPL-3.0, JMK clean-room): stock cluster snapshot cache and 1-time post-projection restore
 * for HKMC_Navi_ExSL.
 *
 * Problem solved:
 *   While Android Auto or CarPlay guides (leafiaProjectionRoute() == true), HKMC_Navi_ExSL drops stock cluster
 *   updates (0x08 compass/heading, current road name, sub-info, turn list, remain distance). When projection ends
 *   and blanks the cluster, libExSLNavi.so only re-emits stock 0x08 compass/road frames when heading changes by
 *   >= 22.5 deg or route state changes — leaving a stopped or straight-driving car stuck on a blank cluster.
 *
 * Solution:
 *   1. Cache deep copies of the latest stock frames in sendClusterData (types 0, 2, 3, 0x64, 0x65, 0x66),
 *      NativeCall.sendClusterParser (0xF2), and message/a.b (0x17e6, 0x17ea). Whenever a TBT_INFO frame carries
 *      displayType 0x08 (stock idle compass), remember its heading index ([2], 7.5 deg steps).
 *   2. Trigger a single bounded restore per projection episode after {@link #SETTLE_MS} (150 ms) upon either:
 *        - {@link #ACTION_SOUND_ON} ("com.mnsoft.navi.action.SOUND_ON") broadcast after projection was observed, or
 *        - falling edge of projectionRoute (true -> false), optionally watched via a bounded poll
 *          ({@link #EDGE_POLL_MS} x {@link #EDGE_MAX_POLLS}, zero idle polling when unarmed) armed by
 *          {@link #ACTION_SOUND_OFF} or a deferred SOUND_ON.
 *   3. Before emitting, verify the off-switch is off, projectionRoute is false, and no phone process still holds
 *      an active {@link MainOwner} receipt. Replay cached snapshots in cluster order, ending with TBT_INFO (or a
 *      synthesized stock idle 0x08 frame with the last known heading when cached route TBT is absent or stale).
 *
 * Off-switch:
 *   {@link #PROP_OFF} ("persist.gen5w.hud.restore.off", 29 B <= 31B): when "1", caching, receivers, and restore
 *   are completely disabled (exact stock behaviour preserved).
 *
 * Nothing here ever throws into stock code.
 */
public final class StockClusterRestore {
    private static final String TAG = "JMKHUD";

    /** Off-switch property (29 bytes <= 31B). "1" disables snapshot cache and restore. */
    public static final String PROP_OFF = "persist.gen5w.hud.restore.off";

    public static final String ACTION_SOUND_ON = "com.mnsoft.navi.action.SOUND_ON";
    public static final String ACTION_SOUND_OFF = "com.mnsoft.navi.action.SOUND_OFF";

    // Stock e/a.sendClusterData types
    public static final int TYPE_TBT_INFO = 0;
    public static final int TYPE_TBT_SUB_INFO = 2;
    public static final int TYPE_TBT_SUB_INFO2 = 3;
    public static final int TYPE_CROSSROAD = 0x64;
    public static final int TYPE_DEST_NAME = 0x65;
    public static final int TYPE_TURN_LIST_DATA = 0x66;

    // Stock NativeCall.sendClusterParser type
    public static final int PARSER_TURN_LIST = 0xF2;

    // Stock message/a.b types
    public static final int MSG_REMAIN_DIS = 0x17e6;
    public static final int MSG_SUB_INFO_2C = 0x17ea;

    /** Stock non-guiding compass displayType (NO_ROUTE_GUIDE). */
    public static final int DISPLAY_IDLE = 0x08;
    /** Stock barGraphLevel sentinel meaning bar unavailable (bar=0, barErr=-1 in e/a.c). */
    public static final int BAR_NONE_SENTINEL = 15;

    /** Settle delay after SOUND_ON or projection falling edge before 1-time restore (ms). */
    public static final long SETTLE_MS = 150L;
    /** Bounded edge-watch poll interval (ms) when armed by SOUND_OFF or deferred SOUND_ON. */
    public static final long EDGE_POLL_MS = 300L;
    /** Maximum edge-watch polls before auto-disarming (20 x 300 ms = 6 s). */
    public static final int EDGE_MAX_POLLS = 20;
    /** Cached active-route TBT older than 5 minutes falls back to synthesized 0x08 idle compass. */
    public static final long MAX_ROUTE_TBT_AGE_MS = 300000L;

    public static final int WHY_SOUND_ON = 1;
    public static final int WHY_EDGE = 2;

    public static final int OUTCOME_DISABLED = 0;
    public static final int OUTCOME_SKIPPED = 1;
    public static final int OUTCOME_DEFERRED = 2;
    public static final int OUTCOME_RESTORED_CACHED = 3;
    public static final int OUTCOME_RESTORED_SYNTH = 4;
    public static final int OUTCOME_RESTORED_LIVE_KEPT = 5;

    /** Emission target used during restore (implemented by Android reflection or JVM test fakes). */
    interface Sink {
        void sendClusterData(int type, int[] ints, String[] strings, byte[] bytes);
        void sendParserTurnList(byte[] bytes);
        void sendSubInfo2C(int[] values);
        void sendRemainDis(int[] values);
        void reconcileLanes();
    }

    /**
     * Pure deterministic snapshot cache and 1-time post-projection restore state machine.
     * Directly unit-tested on the JVM without Android dependencies.
     */
    static final class Engine {
        private int[] tbtInfo;
        private long tbtAt = -1L;
        private int lastIdleHeading;
        private boolean hasIdleHeading;

        private int[] tbtSubInfo;
        private int[] tbtSubInfo2;
        private String[] crossroad;
        private int[] destInts;
        private String[] destStrings;
        private byte[] turnListData;
        private long turnListDataSeq;
        private byte[] turnListParser;
        private long turnListParserSeq;
        private int[] remainDis;
        private int[] subInfo2C;

        private long seq;
        private boolean projObserved;
        private boolean lastProj;
        private boolean restoredForEpisode;
        private boolean liveStockTbtAfterEnd;
        private boolean restoreScheduled;
        private int lastFramesSent;
        private int lastRestoredType = -1;

        /** Records a sendClusterData call; returns true if a falling-edge restore should be scheduled. */
        synchronized boolean recordData(boolean proj, int type, int[] ints, String[] strings, byte[] bytes, long nowMs) {
            boolean edge = observeProj(proj);
            switch (type) {
                case TYPE_TBT_INFO:
                    if (ints != null && ints.length >= 8) {
                        tbtInfo = ints.clone();
                        tbtAt = nowMs;
                        if (ints[0] == DISPLAY_IDLE) {
                            lastIdleHeading = ints[2];
                            hasIdleHeading = true;
                        }
                        if (!proj && projObserved && !restoredForEpisode && !edge) {
                            liveStockTbtAfterEnd = true;
                        }
                    }
                    break;
                case TYPE_TBT_SUB_INFO:
                    if (ints != null && ints.length >= 9) {
                        tbtSubInfo = ints.clone();
                    }
                    break;
                case TYPE_TBT_SUB_INFO2:
                    if (ints != null && ints.length >= 9) {
                        tbtSubInfo2 = ints.clone();
                    }
                    break;
                case TYPE_CROSSROAD:
                    if (strings != null && strings.length >= 1) {
                        crossroad = copyStrings(strings);
                    }
                    break;
                case TYPE_DEST_NAME:
                    if (ints != null && ints.length >= 1) {
                        destInts = ints.clone();
                        destStrings = strings == null ? null : copyStrings(strings);
                    }
                    break;
                case TYPE_TURN_LIST_DATA:
                    if (bytes != null) {
                        turnListData = bytes.clone();
                        turnListDataSeq = ++seq;
                    }
                    break;
                default:
                    break;
            }
            if (edge && !restoreScheduled) {
                restoreScheduled = true;
                return true;
            }
            return false;
        }

        /** Records a NativeCall.sendClusterParser(0xF2) call; returns true if a falling-edge restore should be scheduled. */
        synchronized boolean recordParserTurnList(boolean proj, byte[] bytes) {
            boolean edge = observeProj(proj);
            if (bytes != null) {
                turnListParser = bytes.clone();
                turnListParserSeq = ++seq;
            }
            if (edge && !restoreScheduled) {
                restoreScheduled = true;
                return true;
            }
            return false;
        }

        /** Records a message/a.b(0x17e6 / 0x17ea) call; returns true if a falling-edge restore should be scheduled. */
        synchronized boolean recordMsg(boolean proj, int msgType, int[] values) {
            boolean edge = observeProj(proj);
            if (msgType == MSG_REMAIN_DIS && values != null && values.length >= 4) {
                remainDis = values.clone();
            } else if (msgType == MSG_SUB_INFO_2C && values != null && values.length >= 9) {
                subInfo2C = values.clone();
            }
            if (edge && !restoreScheduled) {
                restoreScheduled = true;
                return true;
            }
            return false;
        }

        /** Called on SOUND_OFF broadcast (projection starting): arms episode tracking and edge watch. */
        synchronized void onSoundOff() {
            projObserved = true;
            restoredForEpisode = false;
            liveStockTbtAfterEnd = false;
            restoreScheduled = false;
        }

        /**
         * Called on SOUND_ON broadcast (projection ending): returns true if 1-time restore should be scheduled
         * after SETTLE_MS.
         */
        synchronized boolean onSoundOn() {
            if (!projObserved || restoredForEpisode) {
                return false;
            }
            restoreScheduled = true;
            return true;
        }

        /** 6z.6: the phone's guidance is said to be over: true = the one restore of this projection is still due and none is on its way. */
        synchronized boolean onPhoneEnded() {
            if (!projObserved || restoredForEpisode || restoreScheduled) {
                return false;
            }
            restoreScheduled = true;
            return true;
        }

        /** Builds the stock 0x08 idle compass TBT_INFO int[8] frame with the remembered heading index. */
        static int[] buildIdleTbt(int headingIdx) {
            return new int[] { DISPLAY_IDLE, 0, headingIdx, 0, 0, 0, BAR_NONE_SENTINEL, 0 };
        }

        /**
         * Executes the 1-time restore if eligible.
         *
         * @return one of OUTCOME_* constants
         */
        int executeRestore(long nowMs, boolean projNow, boolean phoneOwnerActive, boolean off, Sink sink) {
            if (off) {
                synchronized (this) {
                    restoreScheduled = false;
                }
                return OUTCOME_DISABLED;
            }
            String[] cCross;
            int[] cDestI;
            String[] cDestS;
            int[] cSub;
            int[] cSub2;
            int[] cSub2C;
            int[] cRem;
            byte[] cTurnData = null;
            byte[] cTurnParser = null;
            int[] cTbt = null;
            boolean useSynth = false;
            boolean keepLiveTbt = false;

            synchronized (this) {
                if (!projObserved || restoredForEpisode) {
                    restoreScheduled = false;
                    return OUTCOME_SKIPPED;
                }
                if (projNow || phoneOwnerActive) {
                    restoreScheduled = false;
                    return OUTCOME_DEFERRED;
                }
                // Consume this projection episode: strictly 1-time restore until next projection begins.
                restoredForEpisode = true;
                projObserved = false;
                lastProj = false;
                restoreScheduled = false;

                cCross = crossroad == null ? null : copyStrings(crossroad);
                cDestI = destInts == null ? null : destInts.clone();
                cDestS = destStrings == null ? null : copyStrings(destStrings);
                cSub = tbtSubInfo == null ? null : tbtSubInfo.clone();
                cSub2 = tbtSubInfo2 == null ? null : tbtSubInfo2.clone();
                cSub2C = subInfo2C == null ? null : subInfo2C.clone();
                cRem = remainDis == null ? null : remainDis.clone();
                if (turnListDataSeq > 0L || turnListParserSeq > 0L) {
                    if (turnListParserSeq >= turnListDataSeq && turnListParser != null) {
                        cTurnParser = turnListParser.clone();
                    } else if (turnListData != null) {
                        cTurnData = turnListData.clone();
                    }
                }
                if (liveStockTbtAfterEnd) {
                    keepLiveTbt = true;
                } else if (tbtInfo != null && (tbtInfo[0] == DISPLAY_IDLE || (tbtAt >= 0L && (nowMs - tbtAt) <= MAX_ROUTE_TBT_AGE_MS))) {
                    cTbt = tbtInfo.clone();
                } else {
                    cTbt = buildIdleTbt(lastIdleHeading);
                    useSynth = true;
                }
            }

            int sent = 0;
            if (sink != null) {
                if (cCross != null) {
                    sink.sendClusterData(TYPE_CROSSROAD, null, cCross, null);
                    sent++;
                }
                if (cDestI != null) {
                    sink.sendClusterData(TYPE_DEST_NAME, cDestI, cDestS, null);
                    sent++;
                }
                if (cSub != null) {
                    sink.sendClusterData(TYPE_TBT_SUB_INFO, cSub, null, null);
                    sent++;
                }
                if (cSub2 != null) {
                    sink.sendClusterData(TYPE_TBT_SUB_INFO2, cSub2, null, null);
                    sent++;
                }
                if (cSub2C != null) {
                    sink.sendSubInfo2C(cSub2C);
                    sent++;
                }
                if (cRem != null) {
                    sink.sendRemainDis(cRem);
                    sent++;
                }
                if (cTurnParser != null) {
                    sink.sendParserTurnList(cTurnParser);
                    sent++;
                } else if (cTurnData != null) {
                    sink.sendClusterData(TYPE_TURN_LIST_DATA, null, null, cTurnData);
                    sent++;
                }
                if (cTbt != null) {
                    sink.sendClusterData(TYPE_TBT_INFO, cTbt, null, null);
                    sent++;
                }
                sink.reconcileLanes();
            }

            synchronized (this) {
                lastFramesSent = sent;
                lastRestoredType = cTbt != null ? cTbt[0] : -1;
            }
            if (keepLiveTbt) return OUTCOME_RESTORED_LIVE_KEPT;
            return useSynth ? OUTCOME_RESTORED_SYNTH : OUTCOME_RESTORED_CACHED;
        }

        /**
         * 6y.2 review M-a: the stock route whose guidance was hidden (stock.off) has ended. Its frames held back while hidden are forgotten so the
         * one-time restore on this falling edge never shows them: destination name, sub info (2, 3, 0x17ea), remaining distance, the turn lists and a
         * route TBT frame (an idle 0x08 frame and its heading, and the current road name, are no route's and stay). Nothing else changes.
         */
        synchronized boolean forgetRoute() {
            boolean had = destInts != null || tbtSubInfo != null || tbtSubInfo2 != null || subInfo2C != null || remainDis != null || turnListData != null
                || turnListParser != null || (tbtInfo != null && tbtInfo[0] != DISPLAY_IDLE);
            destInts = null;
            destStrings = null;
            tbtSubInfo = null;
            tbtSubInfo2 = null;
            subInfo2C = null;
            remainDis = null;
            turnListData = null;
            turnListDataSeq = 0L;
            turnListParser = null;
            turnListParserSeq = 0L;
            if (tbtInfo != null && tbtInfo[0] != DISPLAY_IDLE) {
                tbtInfo = null;
                tbtAt = -1L;
            }
            return had;
        }

        synchronized void resetAll() {
            tbtInfo = null;
            tbtAt = -1L;
            lastIdleHeading = 0;
            hasIdleHeading = false;
            tbtSubInfo = null;
            tbtSubInfo2 = null;
            crossroad = null;
            destInts = null;
            destStrings = null;
            turnListData = null;
            turnListDataSeq = 0L;
            turnListParser = null;
            turnListParserSeq = 0L;
            remainDis = null;
            subInfo2C = null;
            seq = 0L;
            projObserved = false;
            lastProj = false;
            restoredForEpisode = false;
            liveStockTbtAfterEnd = false;
            restoreScheduled = false;
            lastFramesSent = 0;
            lastRestoredType = -1;
        }

        synchronized boolean isProjObserved() {
            return projObserved;
        }

        synchronized boolean isRestoredForEpisode() {
            return restoredForEpisode;
        }

        synchronized int lastIdleHeading() {
            return lastIdleHeading;
        }

        synchronized boolean hasIdleHeading() {
            return hasIdleHeading;
        }

        synchronized int lastFramesSent() {
            return lastFramesSent;
        }

        synchronized int lastRestoredType() {
            return lastRestoredType;
        }

        private boolean observeProj(boolean proj) {
            boolean edge = lastProj && !proj;
            if (proj) {
                projObserved = true;
                restoredForEpisode = false;
                liveStockTbtAfterEnd = false;
            }
            lastProj = proj;
            return edge;
        }

        private static String[] copyStrings(String[] src) {
            String[] out = new String[src.length];
            System.arraycopy(src, 0, out, 0, src.length);
            return out;
        }
    }

    // ------------------------------------------------------------------------------------------------ Runtime glue
    static final Engine ENGINE = new Engine();
    private static final ThreadLocal<Boolean> REPLAYING = new ThreadLocal<Boolean>();

    private static volatile Class<?> sendClass;
    private static volatile Class<?> routeClass;
    private static volatile Class<?> parserClass;
    private static volatile Object clusterRef;
    private static volatile Method sendDataM;
    private static volatile Method routeM;
    private static volatile Method parserM;
    private static volatile Method remainM;
    private static volatile Method sub2cM;
    private static volatile Method propGetM;
    private static volatile boolean propResolved;

    private static volatile boolean registered;
    private static long registerTry = -1000000L;
    private static volatile Handler handler;
    private static int edgePollsLeft;
    private static int pendingWhy;
    private static int restoreSeq;
    static StringBuilder sinkLog;

    private static final Runnable RESTORE_TASK = new Runnable() {
        @Override
        public void run() {
            runRestoreNow();
        }
    };

    private static final Runnable EDGE_POLL_TASK = new Runnable() {
        @Override
        public void run() {
            runEdgePoll();
        }
    };

    private StockClusterRestore() {
    }

    /** Returns true when {@link #PROP_OFF} is "1". */
    public static boolean isOff() {
        try {
            return "1".equals(getProp(PROP_OFF));
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Binds obfuscation-safe stock Class objects passed via smali {@code const-class} (remapped by porter).
     *
     * @param sendCls  stock e/a class hosting JNI-named sendClusterData
     * @param routeCls stock b/i class hosting leafiaProjectionRoute()Z
     */
    public static void bind(Class<?> sendCls, Class<?> routeCls) {
        if (sendCls != null && sendClass != sendCls) {
            sendClass = sendCls;
            sendDataM = null;
        }
        if (routeCls != null && routeClass != routeCls) {
            routeClass = routeCls;
            routeM = null;
        }
    }

    /** Hook in e/a.sendClusterData right after leafiaProjectionRoute()Z (before early return-void). */
    public static void onData(boolean proj, int type, int[] ints, String[] strings, byte[] bytes) {
        try {
            if (Boolean.TRUE.equals(REPLAYING.get())) return;
            if (isOff()) return;
            ensureRegistered();
            if (ENGINE.recordData(proj, type, ints, strings, bytes, SystemClock.elapsedRealtime())) {
                scheduleRestore(WHY_EDGE, SETTLE_MS);
            }
        } catch (Throwable t) {
            // never throw into stock navigation
        }
    }

    /** Hook in NativeCall.sendClusterParser (:sswitch_57 0xF2) right after leafiaProjectionRoute()Z. */
    public static void onParserTurnList(Class<?> nativeCallCls, boolean proj, byte[] bytes) {
        try {
            if (Boolean.TRUE.equals(REPLAYING.get())) return;
            if (isOff()) return;
            if (nativeCallCls != null && parserClass != nativeCallCls) {
                parserClass = nativeCallCls;
                parserM = null;
            }
            ensureRegistered();
            if (ENGINE.recordParserTurnList(proj, bytes)) {
                scheduleRestore(WHY_EDGE, SETTLE_MS);
            }
        } catch (Throwable t) {
            // nothing
        }
    }

    /** Hook at the entry of message/a.b(I[I[D[Ljava/lang/String;)V. */
    public static void onMsg(Object cluster, boolean proj, int msgType, int[] values) {
        try {
            if (Boolean.TRUE.equals(REPLAYING.get())) return;
            if (isOff()) return;
            if (cluster != null) clusterRef = cluster;
            ensureRegistered();
            if (ENGINE.recordMsg(proj, msgType, values)) {
                scheduleRestore(WHY_EDGE, SETTLE_MS);
            }
        } catch (Throwable t) {
            // nothing
        }
    }

    /**
     * 6y.2: a stock route latched by stock.off ended (NaviPri.onPost at the route event, a phone guiding or not; and NaviPri.hidden at
     * the first frame after it, for a frame held back by a thread that raced the event): forget that route's frames before the restore can replay them.
     */
    public static void onRouteEnded() {
        try {
            if (ENGINE.forgetRoute()) log("StockRestore: the hidden stock route ended: its frames are forgotten");
        } catch (Throwable t) {
            // nothing
        }
    }

    /**
     * 6z.6 (hud_ev): the phone's app said its guidance is over (its bar: none), or that app is gone (NaviBar, on its thread, this process). The look that is due now is made after
     * SETTLE_MS, whatever the poll of 6 s after the sound event had seen: it had given up by then, and the cluster stayed empty until the stock sent something. If the stock's own
     * answer still says "a phone guides" at that moment, the poll goes on from there as before.
     */
    static void onPhoneEnded() {
        try {
            if (isOff() || !Alive.on() || handler == null) return;
            if (ENGINE.onPhoneEnded()) {
                log("StockRestore: the phone's guidance is over: looking now");
                scheduleRestore(WHY_EDGE, SETTLE_MS);
            }
        } catch (Throwable t) {
            // nothing
        }
    }

    /** Clears all cached snapshots (e.g. on media unmount reset). */
    public static void onReset() {
        try {
            ENGINE.resetAll();
            Handler h = handler;
            if (h != null) {
                h.removeCallbacks(RESTORE_TASK);
                h.removeCallbacks(EDGE_POLL_TASK);
            }
            synchronized (StockClusterRestore.class) {
                edgePollsLeft = 0;
            }
        } catch (Throwable t) {
            // nothing
        }
    }

    private static void scheduleRestore(int why, long delayMs) {
        Handler h = handler;
        if (h == null) return;
        synchronized (StockClusterRestore.class) {
            pendingWhy = why;
        }
        h.removeCallbacks(RESTORE_TASK);
        h.postDelayed(RESTORE_TASK, delayMs);
    }

    private static void armEdgeWatch() {
        Handler h = handler;
        if (h == null) return;
        synchronized (StockClusterRestore.class) {
            edgePollsLeft = EDGE_MAX_POLLS;
        }
        h.removeCallbacks(EDGE_POLL_TASK);
        h.postDelayed(EDGE_POLL_TASK, EDGE_POLL_MS);
    }

    private static void runEdgePoll() {
        try {
            if (isOff()) return;
            int left;
            synchronized (StockClusterRestore.class) {
                if (edgePollsLeft <= 0) return;
                edgePollsLeft--;
                left = edgePollsLeft;
            }
            if (!ENGINE.isProjObserved() || ENGINE.isRestoredForEpisode()) {
                synchronized (StockClusterRestore.class) {
                    edgePollsLeft = 0;
                }
                return;
            }
            boolean projNow = queryProjectionRoute();
            boolean phoneOwner = MainOwner.hasActivePhoneOwner();
            if (!projNow && !phoneOwner) {
                synchronized (StockClusterRestore.class) {
                    edgePollsLeft = 0;
                }
                scheduleRestore(WHY_EDGE, SETTLE_MS);
                return;
            }
            if (left > 0) {
                Handler h = handler;
                if (h != null) h.postDelayed(EDGE_POLL_TASK, EDGE_POLL_MS);
            }
        } catch (Throwable t) {
            // nothing
        }
    }

    private static void runRestoreNow() {
        try {
            boolean off = isOff();
            boolean projNow = queryProjectionRoute();
            boolean phoneOwner = MainOwner.hasActivePhoneOwner();
            int why;
            synchronized (StockClusterRestore.class) {
                why = pendingWhy;
            }
            REPLAYING.set(Boolean.TRUE);
            int outcome;
            try {
                outcome = ENGINE.executeRestore(SystemClock.elapsedRealtime(), projNow, phoneOwner, off, ANDROID_SINK);
            } finally {
                REPLAYING.remove();
            }
            if (outcome == OUTCOME_DEFERRED) {
                armEdgeWatch();
                return;
            }
            if (outcome == OUTCOME_RESTORED_CACHED || outcome == OUTCOME_RESTORED_SYNTH || outcome == OUTCOME_RESTORED_LIVE_KEPT) {
                int s;
                synchronized (StockClusterRestore.class) {
                    s = ++restoreSeq;
                }
                log("StockRestore: seq=" + s + " why=" + why + " out=" + outcome
                    + " type=" + ENGINE.lastRestoredType()
                    + " head=" + ENGINE.lastIdleHeading()
                    + " n=" + ENGINE.lastFramesSent());
            }
        } catch (Throwable t) {
            log("StockRestore: restore failed: " + t);
        }
    }

    private static final Sink ANDROID_SINK = new Sink() {
        @Override
        public void sendClusterData(int type, int[] ints, String[] strings, byte[] bytes) {
            try {
                Class<?> k = sendClass;
                if (k == null) return;
                Method m = sendDataM;
                if (m == null) {
                    m = k.getMethod("sendClusterData", int.class, int[].class, double[].class, String[].class, byte[].class);
                    sendDataM = m;
                }
                m.invoke(null, Integer.valueOf(type), ints, null, strings, bytes);
            } catch (Throwable t) {
                // nothing
            }
        }

        @Override
        public void sendParserTurnList(byte[] bytes) {
            try {
                Class<?> k = parserClass;
                if (k == null) return;
                Method m = parserM;
                if (m == null) {
                    m = k.getMethod("sendClusterParser", byte[].class, int.class);
                    parserM = m;
                }
                m.invoke(null, bytes, Integer.valueOf(PARSER_TURN_LIST));
            } catch (Throwable t) {
                // nothing
            }
        }

        @Override
        public void sendSubInfo2C(int[] v) {
            try {
                Object c = clusterRef;
                if (c == null || v == null || v.length < 9) return;
                Method m = sub2cM;
                if (m == null || m.getDeclaringClass() != c.getClass()) {
                    m = c.getClass().getMethod("updateTBTSubInfo2C",
                        int.class, int.class, int.class, int.class, int.class,
                        int.class, int.class, int.class, int.class);
                    sub2cM = m;
                }
                m.invoke(c, v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7], v[8]);
            } catch (Throwable t) {
                // nothing
            }
        }

        @Override
        public void sendRemainDis(int[] v) {
            try {
                Object c = clusterRef;
                if (c == null || v == null || v.length < 4) return;
                Method m = remainM;
                if (m == null || m.getDeclaringClass() != c.getClass()) {
                    m = c.getClass().getMethod("updateRemainDis", int.class, int.class, int.class, int.class);
                    remainM = m;
                }
                m.invoke(c, v[0], v[1], v[2], v[3]);
            } catch (Throwable t) {
                // nothing
            }
        }

        @Override
        public void reconcileLanes() {
            try {
                Class<?> k = Class.forName("com.leafia.kr.LeafiaLane");
                Method m = k.getDeclaredMethod("naviReconcile");
                m.setAccessible(true);
                m.invoke(null);
            } catch (Throwable t) {
                // optional
            }
        }
    };

    private static boolean queryProjectionRoute() {
        try {
            Class<?> k = routeClass;
            if (k == null) return false;
            Method m = routeM;
            if (m == null) {
                try {
                    m = k.getMethod("leafiaProjectionRoute");
                } catch (NoSuchMethodException e) {
                    m = k.getMethod("projectionRoute");
                }
                routeM = m;
            }
            return Boolean.TRUE.equals(m.invoke(null));
        } catch (Throwable t) {
            return false;
        }
    }

    private static void ensureRegistered() {
        if (registered) return;
        long now = SystemClock.elapsedRealtime();
        synchronized (StockClusterRestore.class) {
            if (registered || now - registerTry < 10000L) return;
            registerTry = now;
        }
        try {
            Context ctx = currentApp();
            if (ctx == null) return;
            HandlerThread th = new HandlerThread("JMKStockRestore");
            th.start();
            Handler h = new Handler(th.getLooper());
            IntentFilter f = new IntentFilter();
            f.addAction(ACTION_SOUND_ON);
            f.addAction(ACTION_SOUND_OFF);
            ctx.registerReceiver(new BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent intent) {
                    try {
                        if (intent == null || isOff()) return;
                        String act = intent.getAction();
                        if (ACTION_SOUND_OFF.equals(act)) {
                            ENGINE.onSoundOff();
                            armEdgeWatch();
                        } else if (ACTION_SOUND_ON.equals(act)) {
                            if (ENGINE.onSoundOn()) {
                                scheduleRestore(WHY_SOUND_ON, SETTLE_MS);
                            }
                        }
                    } catch (Throwable t) {
                        // nothing
                    }
                }
            }, f, null, h);
            synchronized (StockClusterRestore.class) {
                handler = h;
                registered = true;
            }
            log("StockRestore: receiver ready (" + ACTION_SOUND_ON + ", " + ACTION_SOUND_OFF + ")");
        } catch (Throwable t) {
            log("StockRestore: receiver not registered: " + t);
        }
    }

    private static Context currentApp() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Method m = at.getMethod("currentApplication");
            Object app = m.invoke(null);
            if (app instanceof Context) return (Context) app;
        } catch (Throwable t) {
            // nothing
        }
        return null;
    }

    private static String getProp(String key) {
        try {
            if (!propResolved) {
                propResolved = true;
                Class<?> sp = Class.forName("android.os.SystemProperties");
                propGetM = sp.getMethod("get", String.class, String.class);
            }
            if (propGetM == null) return "";
            Object r = propGetM.invoke(null, key, "");
            return r == null ? "" : String.valueOf(r).trim();
        } catch (Throwable t) {
            return "";
        }
    }

    private static void log(String msg) {
        try {
            if (sinkLog != null) sinkLog.append(msg).append('\n');
            else Log.i(TAG, msg);
        } catch (Throwable t) {
            // nothing
        }
    }
}

package com.jmk.hud;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * JVM unit tests for {@link StockClusterRestore}: 0x08 compass/road snapshot caching, deep-copy isolation,
 * SOUND_ON and projection falling-edge 1-time restore, stale route TBT 0x08 synthesis, live stock priority,
 * deferral when projection/MainOwner still active, reset invalidation, and off-switch preservation.
 */
public final class StockClusterRestoreTest {
    static int ok, bad;

    static void check(String what, boolean good) {
        if (good) {
            ok++;
        } else {
            bad++;
            System.out.println("FAIL " + what);
        }
    }

    static final class FakeSink implements StockClusterRestore.Sink {
        final List<String> order = new ArrayList<String>();
        int[] lastTbt;
        String[] lastCrossroad;
        byte[] lastParserTurn;
        byte[] lastDataTurn;
        int[] lastRemain;
        int[] lastSub2C;
        int reconciles;

        @Override
        public void sendClusterData(int type, int[] ints, String[] strings, byte[] bytes) {
            order.add("data:" + type);
            if (type == StockClusterRestore.TYPE_TBT_INFO && ints != null) lastTbt = ints.clone();
            if (type == StockClusterRestore.TYPE_CROSSROAD && strings != null) lastCrossroad = strings.clone();
            if (type == StockClusterRestore.TYPE_TURN_LIST_DATA && bytes != null) lastDataTurn = bytes.clone();
        }

        @Override
        public void sendParserTurnList(byte[] bytes) {
            order.add("parser:F2");
            lastParserTurn = bytes == null ? null : bytes.clone();
        }

        @Override
        public void sendSubInfo2C(int[] values) {
            order.add("msg:17ea");
            lastSub2C = values == null ? null : values.clone();
        }

        @Override
        public void sendRemainDis(int[] values) {
            order.add("msg:17e6");
            lastRemain = values == null ? null : values.clone();
        }

        @Override
        public void reconcileLanes() {
            order.add("reconcile");
            reconciles++;
        }
    }

    public static void main(String[] args) {
        check("PROP_OFF <= 31B", StockClusterRestore.PROP_OFF.length() <= 31);

        // 1. Full snapshot cache + deep-copy isolation + SOUND_ON 1-time restore in exact order
        StockClusterRestore.Engine eng = new StockClusterRestore.Engine();
        int[] tbtIdle = new int[] { 8, 0, 12, 0, 0, 0, 15, 0 }; // 0x08 idle, heading idx 12 (90 deg)
        String[] road = new String[] { "Gangnam-daero" };
        int[] destI = new int[] { 1 };
        String[] destS = new String[] { "Seoul" };
        int[] sub1 = new int[] { 1, 2, 3, 4, 5, 6, 7, 8, 9 };
        int[] sub2 = new int[] { 9, 8, 7, 6, 5, 4, 3, 2, 1 };
        byte[] tlData = new byte[] { (byte) 0xF2, 1 };
        byte[] tlParser = new byte[] { (byte) 0xF2, 2, 3 };
        int[] rem = new int[] { 100, 0, 1, 0 };
        int[] sub2c = new int[] { 1, 0, 100, 0, 0, 0, 0, 0, 0 };

        // Stock sends frames before projection
        check("stock pre-proj no edge", !eng.recordData(false, StockClusterRestore.TYPE_TBT_INFO, tbtIdle, null, null, 1000L));
        check("idle heading remembered", eng.hasIdleHeading() && eng.lastIdleHeading() == 12);
        eng.recordData(false, StockClusterRestore.TYPE_CROSSROAD, null, road, null, 1010L);
        eng.recordData(false, StockClusterRestore.TYPE_DEST_NAME, destI, destS, null, 1020L);
        eng.recordData(false, StockClusterRestore.TYPE_TBT_SUB_INFO, sub1, null, null, 1030L);
        eng.recordData(false, StockClusterRestore.TYPE_TBT_SUB_INFO2, sub2, null, null, 1040L);
        eng.recordData(false, StockClusterRestore.TYPE_TURN_LIST_DATA, null, null, tlData, 1050L);
        eng.recordParserTurnList(false, tlParser); // newer than tlData
        eng.recordMsg(false, StockClusterRestore.MSG_REMAIN_DIS, rem);
        eng.recordMsg(false, StockClusterRestore.MSG_SUB_INFO_2C, sub2c);

        // Mutate caller arrays after recording to verify deep-copy isolation
        tbtIdle[2] = 99;
        road[0] = "MUTATED";
        tlParser[1] = 99;
        rem[0] = 999;

        // Projection starts
        eng.onSoundOff();
        check("proj observed after SOUND_OFF", eng.isProjObserved() && !eng.isRestoredForEpisode());
        eng.recordData(true, StockClusterRestore.TYPE_CROSSROAD, null, new String[] { "Teheran-ro" }, null, 5000L);

        // SOUND_ON triggers 1-time restore
        check("SOUND_ON schedules restore", eng.onSoundOn());
        FakeSink sink = new FakeSink();
        int out = eng.executeRestore(5200L, false, false, false, sink);
        check("restore outcome CACHED", out == StockClusterRestore.OUTCOME_RESTORED_CACHED);
        List<String> expectedOrder = Arrays.asList(
            "data:100", "data:101", "data:2", "data:3", "msg:17ea", "msg:17e6", "parser:F2", "data:0", "reconcile"
        );
        check("restore emission order exact", expectedOrder.equals(sink.order));
        check("deep copy preserved TBT heading 12", sink.lastTbt != null && sink.lastTbt[0] == 8 && sink.lastTbt[2] == 12);
        check("cached during proj crossroad restored", sink.lastCrossroad != null && "Teheran-ro".equals(sink.lastCrossroad[0]));
        check("newer parser turn list chosen and isolated", sink.lastParserTurn != null && sink.lastParserTurn[1] == 2 && sink.lastDataTurn == null);
        check("remainDis deep copy isolated", sink.lastRemain != null && sink.lastRemain[0] == 100);

        // Duplicate SOUND_ON must NOT re-emit
        check("duplicate SOUND_ON ignored", !eng.onSoundOn());
        FakeSink sink2 = new FakeSink();
        int out2 = eng.executeRestore(5400L, false, false, false, sink2);
        check("duplicate executeRestore SKIPPED with 0 frames", out2 == StockClusterRestore.OUTCOME_SKIPPED && sink2.order.isEmpty());

        // 2. Projection falling edge (true -> false) triggers 1-time restore even without SOUND_ON
        StockClusterRestore.Engine eng2 = new StockClusterRestore.Engine();
        eng2.recordData(false, StockClusterRestore.TYPE_TBT_INFO, new int[] { 8, 0, 24, 0, 0, 0, 15, 0 }, null, null, 1000L);
        check("proj rising no edge", !eng2.recordData(true, StockClusterRestore.TYPE_CROSSROAD, null, new String[] { "Olympic-daero" }, null, 2000L));
        check("proj falling triggers edge restore", eng2.recordData(false, StockClusterRestore.TYPE_CROSSROAD, null, new String[] { "Olympic-daero" }, null, 3000L));
        FakeSink sEdge = new FakeSink();
        int outEdge = eng2.executeRestore(3150L, false, false, false, sEdge);
        check("falling-edge restore succeeded", outEdge == StockClusterRestore.OUTCOME_RESTORED_CACHED && sEdge.lastTbt != null && sEdge.lastTbt[2] == 24);
        check("subsequent stock call does not re-trigger", !eng2.recordData(false, StockClusterRestore.TYPE_CROSSROAD, null, new String[] { "Next-ro" }, null, 4000L));

        // 3. Stale route TBT (> 5 min) falls back to synthesized 0x08 idle with last known heading
        StockClusterRestore.Engine eng3 = new StockClusterRestore.Engine();
        eng3.recordData(false, StockClusterRestore.TYPE_TBT_INFO, new int[] { 8, 0, 18, 0, 0, 0, 15, 0 }, null, null, 1000L);
        eng3.recordData(false, StockClusterRestore.TYPE_TBT_INFO, new int[] { 13, 0, 4, 200, 0, 0, 50, 0 }, null, null, 2000L);
        eng3.onSoundOff();
        eng3.onSoundOn();
        FakeSink sSynth = new FakeSink();
        int outSynth = eng3.executeRestore(2000L + StockClusterRestore.MAX_ROUTE_TBT_AGE_MS + 1L, false, false, false, sSynth);
        check("stale route TBT synthesizes 0x08 idle", outSynth == StockClusterRestore.OUTCOME_RESTORED_SYNTH);
        check("synthesized 0x08 preserves heading 18 and bar sentinel 15",
            sSynth.lastTbt != null && sSynth.lastTbt[0] == 8 && sSynth.lastTbt[2] == 18 && sSynth.lastTbt[6] == 15);

        // 4. Cached 0x08 idle older than 5 min is still valid (not stale route)
        StockClusterRestore.Engine eng4 = new StockClusterRestore.Engine();
        eng4.recordData(false, StockClusterRestore.TYPE_TBT_INFO, new int[] { 8, 0, 30, 0, 0, 0, 15, 0 }, null, null, 1000L);
        eng4.onSoundOff();
        eng4.onSoundOn();
        FakeSink sOldIdle = new FakeSink();
        int outOldIdle = eng4.executeRestore(1000000L, false, false, false, sOldIdle);
        check("old 0x08 idle stays CACHED", outOldIdle == StockClusterRestore.OUTCOME_RESTORED_CACHED && sOldIdle.lastTbt[2] == 30);

        // 5. Deferral when projNow==true or phoneOwnerActive==true, then succeeds once clear
        StockClusterRestore.Engine eng5 = new StockClusterRestore.Engine();
        eng5.recordData(false, StockClusterRestore.TYPE_TBT_INFO, new int[] { 8, 0, 6, 0, 0, 0, 15, 0 }, null, null, 1000L);
        eng5.onSoundOff();
        eng5.onSoundOn();
        FakeSink sDef = new FakeSink();
        check("deferred while projNow true", eng5.executeRestore(2000L, true, false, false, sDef) == StockClusterRestore.OUTCOME_DEFERRED && sDef.order.isEmpty());
        check("deferred while phoneOwnerActive true", eng5.executeRestore(2300L, false, true, false, sDef) == StockClusterRestore.OUTCOME_DEFERRED && sDef.order.isEmpty());
        check("succeeds once both clear", eng5.executeRestore(2600L, false, false, false, sDef) == StockClusterRestore.OUTCOME_RESTORED_CACHED && sDef.lastTbt[2] == 6);

        // 6. Live stock TBT arriving after projection ended is preserved (not overwritten)
        StockClusterRestore.Engine eng6 = new StockClusterRestore.Engine();
        eng6.recordData(true, StockClusterRestore.TYPE_CROSSROAD, null, new String[] { "Old-ro" }, null, 1000L);
        eng6.onSoundOn();
        // Stock emits a live TBT after projection ended, before 150ms settle timer fires
        eng6.recordData(false, StockClusterRestore.TYPE_TBT_INFO, new int[] { 8, 0, 40, 0, 0, 0, 15, 0 }, null, null, 1050L);
        // Second live TBT after end
        eng6.recordData(false, StockClusterRestore.TYPE_TBT_INFO, new int[] { 8, 0, 42, 0, 0, 0, 15, 0 }, null, null, 1080L);
        FakeSink sLive = new FakeSink();
        int outLive = eng6.executeRestore(1150L, false, false, false, sLive);
        check("live stock TBT after end kept (no overwrite)", outLive == StockClusterRestore.OUTCOME_RESTORED_LIVE_KEPT && sLive.lastTbt == null);

        // 7. Reset invalidation clears cache & heading
        eng.resetAll();
        check("resetAll clears heading and episode", !eng.hasIdleHeading() && eng.lastIdleHeading() == 0 && !eng.isProjObserved());

        // 8. Second projection episode re-arms restore cleanly
        StockClusterRestore.Engine eng7 = new StockClusterRestore.Engine();
        eng7.recordData(false, StockClusterRestore.TYPE_TBT_INFO, new int[] { 8, 0, 9, 0, 0, 0, 15, 0 }, null, null, 100L);
        eng7.onSoundOff();
        eng7.onSoundOn();
        check("episode 1 restored", eng7.executeRestore(300L, false, false, false, new FakeSink()) == StockClusterRestore.OUTCOME_RESTORED_CACHED);
        eng7.onSoundOff();
        check("episode 2 SOUND_ON re-armed", eng7.onSoundOn());
        FakeSink sEp2 = new FakeSink();
        check("episode 2 restored", eng7.executeRestore(900L, false, false, false, sEp2) == StockClusterRestore.OUTCOME_RESTORED_CACHED && sEp2.lastTbt[2] == 9);

        // 9. Off-switch preserves existing stock behaviour (0 frames emitted)
        StockClusterRestore.Engine eng8 = new StockClusterRestore.Engine();
        eng8.recordData(false, StockClusterRestore.TYPE_TBT_INFO, new int[] { 8, 0, 15, 0, 0, 0, 15, 0 }, null, null, 100L);
        eng8.onSoundOff();
        eng8.onSoundOn();
        FakeSink sOff = new FakeSink();
        int outOff = eng8.executeRestore(300L, false, false, true, sOff);
        check("off-switch returns DISABLED and emits nothing", outOff == StockClusterRestore.OUTCOME_DISABLED && sOff.order.isEmpty());

        // 6y.2 review M-a 재현: a route hidden by stock.off ends; the restore on that falling edge must not show the hidden route's frames
        for (int k = 0; k < 2; k++) {
            boolean fixed = k == 1;
            StockClusterRestore.Engine m = new StockClusterRestore.Engine();
            m.recordData(false, StockClusterRestore.TYPE_TBT_INFO, new int[] { 8, 0, 6, 0, 0, 0, 15, 0 }, null, null, 500L);   // idle before the route
            m.recordData(true, StockClusterRestore.TYPE_DEST_NAME, new int[] { 1 }, new String[] { "Hidden dest" }, null, 1000L);
            m.recordMsg(true, StockClusterRestore.MSG_REMAIN_DIS, new int[] { 12, 3, 4, 5 });
            m.recordMsg(true, StockClusterRestore.MSG_SUB_INFO_2C, new int[] { 1, 2, 3, 4, 5, 6, 7, 8, 9 });
            m.recordData(true, StockClusterRestore.TYPE_TBT_SUB_INFO, new int[] { 1, 2, 3, 4, 5, 6, 7, 8, 9 }, null, null, 1500L);
            m.recordParserTurnList(true, new byte[] { (byte) 0xF2, 7 });
            m.recordData(true, StockClusterRestore.TYPE_TBT_INFO, new int[] { 1, 300, 0, 0, 0, 0, 0, 0 }, null, null, 2000L);
            if (fixed) m.forgetRoute();   // NaviPri.hidden's falling edge (route ended) runs before the stock's next frame is recorded
            boolean e = m.recordData(false, StockClusterRestore.TYPE_CROSSROAD, null, new String[] { "road" }, null, 3000L);
            FakeSink s = new FakeSink();
            int o = m.executeRestore(3150L, false, false, false, s);
            boolean leak = s.order.contains("data:" + StockClusterRestore.TYPE_DEST_NAME) || s.order.contains("msg:17e6") || s.order.contains("msg:17ea")
                || s.order.contains("data:" + StockClusterRestore.TYPE_TBT_SUB_INFO) || s.order.contains("parser:F2")
                || (s.lastTbt != null && s.lastTbt[0] != StockClusterRestore.DISPLAY_IDLE);
            if (!fixed) {
                check("review M-a 재현 (no forgetRoute = before the fix): the edge restore replays the hidden route " + s.order, e && leak);
            } else {
                check("review M-a fixed: forgetRoute, the edge restore sends no hidden route frame " + s.order, e && !leak);
                check("  it still restores: the road name and the idle compass with the heading seen before the route (out " + o + ")",
                    s.lastCrossroad != null && "road".equals(s.lastCrossroad[0]) && s.lastTbt != null && s.lastTbt[0] == StockClusterRestore.DISPLAY_IDLE
                    && s.lastTbt[2] == 6 && o == StockClusterRestore.OUTCOME_RESTORED_SYNTH);
            }
        }
        // forgetRoute keeps a cached idle frame (no route's) and changes nothing else
        StockClusterRestore.Engine g = new StockClusterRestore.Engine();
        g.recordData(true, StockClusterRestore.TYPE_TBT_INFO, new int[] { 8, 0, 9, 0, 0, 0, 15, 0 }, null, null, 100L);
        g.forgetRoute();
        g.recordData(false, StockClusterRestore.TYPE_CROSSROAD, null, new String[] { "r" }, null, 200L);
        FakeSink gs = new FakeSink();
        int go = g.executeRestore(300L, false, false, false, gs);
        check("forgetRoute keeps an idle 0x08 frame (cached, heading 9)", go == StockClusterRestore.OUTCOME_RESTORED_CACHED && gs.lastTbt != null && gs.lastTbt[2] == 9);

        System.out.println("stockrestore: " + ok + " ok, " + bad + " bad");
        if (bad != 0) System.exit(1);
    }
}

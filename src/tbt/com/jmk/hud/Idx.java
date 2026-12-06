package com.jmk.hud;

import android.util.Log;

import com.tcc.iap2.Iap2NotiMsg;

import java.util.HashSet;

/**
 * jmk-autoplay-hud 0.3.20 (AGPL-3.0, as this package; JMK's own code). CarPlay: the maneuver index of the route guidance, and the maneuver messages, counted.
 *
 * The route guidance update (0x5201) carries the current maneuver list (item 13: the first entry is the maneuver the display shows). Some phones send, between the updates of the
 * maneuver they are at, one with a lower index (0.3.19 field data: index 0 between 9 and 9, and back), and the stock display then draws that lower maneuver's picture until the next
 * update. {@link #skip} puts a stop to it for the DiPO bridge's update handler:
 *   - the highest index of the route so far is kept; an update whose first entry is LOWER than it is ignored, as a whole (the stock handler returns at once),
 *   - unless a maneuver message (0x5202, {@link #man}) for that index arrived since the highest index was last raised: the route began again with new maneuvers, so the lower index is the
 *     real one, and the highest index starts over from it,
 *   - a lower index is ignored for at most {@link #LOW_RUN_MAX} updates in a row: a stray update is followed by the high one again, a lower index that keeps coming is the real one (one stray higher
 *     index, or a route whose first update comes with no state, would otherwise hide every update until the index caught up): the highest index starts over from it,
 *   - the highest index is forgotten when the route guidance state (item 1) is not "active" (1), and when the guidance ends ({@link #reset}, called by the end funnel). No time rule.
 * Lines (numbers only): "EVT cp-idx skip idx= highest= n=" (the first three of a route, then each tenth), "EVT cp-idx restart idx= highest= why=man|run",
 * "EVT cp-idx forget why=state|end" (when a highest index was kept),
 * "EVT cp-man idx= new|merge type= fields=" for each maneuver message (new: the first one for that index on this route; fields: a bit for each item id 0..30).
 * Nothing here ever throws; any failure lets the update through.
 */
public final class Idx {
    private static final String TAG = "JMKHUD";
    private static final int STATE_ITEM = 1, LIST_ITEM = 13, ACTIVE = 1;
    private static final int MAN_INDEX = 1, MAN_TYPE = 3, LOGS_MAX = 300;
    static final int LOW_RUN_MAX = 3;

    private static int highest = -1, skipped, manLogs, lowRun;
    private static final HashSet<Integer> man = new HashSet<Integer>();     // 0x5202 indices since the highest index was last raised
    private static final HashSet<Integer> seen = new HashSet<Integer>();    // 0x5202 indices on this route

    private Idx() { }

    /** u.c (0x5201) in front of the stock code: true = ignore this update */
    public static synchronized boolean skip(Object msg) {
        try {
            if (!(msg instanceof Iap2NotiMsg)) return false;
            Iap2NotiMsg.Iap2ObjGroup g = ((Iap2NotiMsg) msg).getItemGroup();
            if (g == null) return false;
            int n = g.getItemCnt();
            int state = Integer.MIN_VALUE, first = Integer.MIN_VALUE;
            for (int i = 0; i < n; i++) {
                Iap2NotiMsg.Iap2ObjItem it = g.getObjItem(i);
                if (it == null) continue;
                int id = it.getItemId();
                if (id == STATE_ITEM) state = first(it);
                else if (id == LIST_ITEM) first = first(it);
            }
            if (state != Integer.MIN_VALUE && state != ACTIVE) {   // not active: loading, arrived, rerouting ...: a new route is coming
                forget("state");
                return false;
            }
            return take(first);
        } catch (Throwable t) {
            return false;
        }
    }

    /** the rule on its own (tests): the first entry of the maneuver list (MIN_VALUE: none in the update); true = ignore */
    static synchronized boolean take(int idx) {
        if (idx == Integer.MIN_VALUE || idx < 0) return false;
        if (highest < 0 || idx >= highest) {
            lowRun = 0;
            if (idx > highest) {
                highest = idx;
                man.clear();
            }
            return false;
        }
        if (man.contains(Integer.valueOf(idx))) {   // the route began again with new maneuvers
            line("EVT cp-idx restart idx=" + idx + " highest=" + highest + " why=man");
            highest = idx;
            man.clear();
            lowRun = 0;
            return false;
        }
        if (++lowRun > LOW_RUN_MAX) {   // it keeps coming: the lower index is the real one
            line("EVT cp-idx restart idx=" + idx + " highest=" + highest + " why=run");
            highest = idx;
            man.clear();
            lowRun = 0;
            return false;
        }
        skipped++;
        if (skipped <= 3 || skipped % 10 == 0) line("EVT cp-idx skip idx=" + idx + " highest=" + highest + " n=" + skipped);
        return true;
    }

    /** u.d (0x5202), through RawLanes.cur(msg, 2): one maneuver message */
    public static synchronized void man(Object msg) {
        try {
            if (!(msg instanceof Iap2NotiMsg)) return;
            Iap2NotiMsg.Iap2ObjGroup g = ((Iap2NotiMsg) msg).getItemGroup();
            if (g == null) return;
            int n = g.getItemCnt(), idx = -1, type = -1, mask = 0;
            for (int i = 0; i < n; i++) {
                Iap2NotiMsg.Iap2ObjItem it = g.getObjItem(i);
                if (it == null) continue;
                int id = it.getItemId();
                if (id >= 0 && id <= 30) mask |= 1 << id;
                if (id == MAN_INDEX) idx = first(it);
                else if (id == MAN_TYPE) type = first(it);
            }
            maneuver(idx, type, mask);
        } catch (Throwable t) {
            // never worth a message
        }
    }

    /** one maneuver message's numbers (tests) */
    static synchronized void maneuver(int idx, int type, int mask) {
        if (idx == Integer.MIN_VALUE || idx < 0) return;
        man.add(Integer.valueOf(idx));
        boolean isNew = seen.add(Integer.valueOf(idx));
        if (manLogs < LOGS_MAX) {
            manLogs++;
            line("EVT cp-man idx=" + idx + (isNew ? " new" : " merge") + " type=" + (type == Integer.MIN_VALUE ? -1 : type) + " fields=" + mask);
        }
    }

    /** the guidance ended (the end funnel) or the route is not active: the next route starts over */
    public static synchronized void reset() {
        forget("end");
    }

    private static void forget(String why) {
        if (highest >= 0) line("EVT cp-idx forget why=" + why);
        highest = -1;
        lowRun = 0;
        skipped = 0;
        manLogs = 0;
        man.clear();
        seen.clear();
    }

    /** the first number of an item (an int array, or a one or two byte value), MIN_VALUE when it is not there */
    private static int first(Iap2NotiMsg.Iap2ObjItem it) {
        int[] a = it.getItemIntArray();
        if (a != null && a.length > 0) return a[0];
        byte[] b = it.getItemByteArray();
        if (b != null && b.length == 2) return ((b[0] & 255) << 8) | (b[1] & 255);
        if (b != null && b.length == 1) return b[0] & 255;
        return Integer.MIN_VALUE;
    }

    static void line(String s) {
        Log.i(TAG, s + " seq=" + EvtLine.next() + " pid=" + android.os.Process.myPid());
    }
}

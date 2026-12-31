package com.jmk.hud;

import android.util.Log;

import com.tcc.iap2.Iap2NotiMsg;

import java.util.HashSet;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */
















public final class Idx {
    private static final String TAG = "JMKHUD";
    private static final int STATE_ITEM = 1, LIST_ITEM = 13, ACTIVE = 1;
    private static final int MAN_INDEX = 1, MAN_TYPE = 3, LOGS_MAX = 300;
    static final int LOW_RUN_MAX = 3;

    private static int highest = -1, skipped, manLogs, lowRun;
    private static final HashSet<Integer> man = new HashSet<Integer>();
    private static final HashSet<Integer> seen = new HashSet<Integer>();

    private Idx() { }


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
            if (state != Integer.MIN_VALUE && state != ACTIVE) {
                forget("state");
                return false;
            }
            return take(first);
        } catch (Throwable t) {
            return false;
        }
    }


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
        if (man.contains(Integer.valueOf(idx))) {
            line("EVT cp-idx restart idx=" + idx + " highest=" + highest + " why=man");
            highest = idx;
            man.clear();
            lowRun = 0;
            return false;
        }
        if (++lowRun > LOW_RUN_MAX) {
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

        }
    }


    static synchronized void maneuver(int idx, int type, int mask) {
        if (idx == Integer.MIN_VALUE || idx < 0) return;
        man.add(Integer.valueOf(idx));
        boolean isNew = seen.add(Integer.valueOf(idx));
        if (manLogs < LOGS_MAX) {
            manLogs++;
            line("EVT cp-man idx=" + idx + (isNew ? " new" : " merge") + " type=" + (type == Integer.MIN_VALUE ? -1 : type) + " fields=" + mask);
        }
    }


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

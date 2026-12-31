package com.jmk.hud;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */














public final class LaneStale {
    private static final String TAG = "JMKHUD";

    interface Sched {
        void post(Runnable r, long ms);
    }


    static Sched sched = new Sched() {
        private Handler h;

        public synchronized void post(Runnable r, long ms) {
            if (h == null) h = new Handler(Looper.getMainLooper());
            h.postDelayed(r, ms);
        }
    };
    static long clock = -1L;
    static StringBuilder sink;

    private static WeakReference<Object> uRef;
    private static boolean shown;
    private static int shownIdx = -1, man = -1;
    private static long sentAt = -1L;
    private static Method updateLane;

    private LaneStale() { }

    static long now() {
        return clock >= 0 ? clock : SystemClock.elapsedRealtime();
    }

    private static void log(String s) {
        try {
            if (sink != null) sink.append(s).append('\n'); else Log.i(TAG, s);
        } catch (Throwable t) {

        }
    }


    public static synchronized void seen(Object u) {
        try {
            if (u != null && (uRef == null || uRef.get() != u)) uRef = new WeakReference<Object>(u);
        } catch (Throwable t) {

        }
    }


    static synchronized Object u() {
        return uRef == null ? null : uRef.get();
    }


    static synchronized void sent(int idx) {
        shown = true;
        shownIdx = idx;
        shownMan = man;
        sentAt = now();
    }


    static synchronized void cleared() {
        shown = false;
        shownIdx = -1;
    }


    private static int shownMan = -1;




    private static int phone;

    static synchronized void phone(int mode) { phone = mode; }


    static synchronized void reset() {
        phone = 0;
        shownMan = -1;
        shown = false;
        shownIdx = -1;
        man = -1;
        sentAt = -1L;
    }


    public static void maneuver(int index) {
        try {
            long at;
            int old, wait;
            synchronized (LaneStale.class) {
                old = man;
                if (index < 0) return;
                man = index;
                if (phone == 1) return;
                if (phone == 2) {
                    if (shown && shownMan < 0) shownMan = index;
                    if (old < 0 || !shown || shownMan == index) return;
                } else
                if (old < 0 || index <= old || !shown || shownIdx < 0 || shownIdx >= index) return;
                Vals.L vl = Vals.l();
                if (vl == null || !vl.stale) return;
                at = now();
                wait = vl.wait;
            }
            final long when = at;
            final int idx = index;
            sched.post(new Runnable() {
                public void run() {
                    check(when, idx);
                }
            }, wait);
        } catch (Throwable t) {
            Trig.err("lane-stale", t);
        }
    }

    static void check(long when, int index) {
        try {
            int was;
            Vals.L vl = Vals.l();
            if (vl == null) return;
            synchronized (LaneStale.class) {
                if (!shown || sentAt >= when - vl.lead || phone == 1 || (phone == 0 && shownIdx >= index)) return;
                was = shownIdx;
            }

            if (PhoneGate.offNoClear() || !MainOwner.canClear(MainOwner.ROLE_CP)) {
                cleared();
                log("cp lane: stale lanes of maneuver " + was + ": the cluster is not CarPlay's now, nothing cleared");
                return;
            }
            boolean ok = clear();
            synchronized (LaneStale.class) {
                if (ok) {
                    shown = false;
                    shownIdx = -1;
                }
            }
            log("cp lane: cleared stale lanes of maneuver " + was + " (the current maneuver is " + index + ", no lane message within " + vl.wait + " ms)" + (ok ? "" : " - no cluster"));
        } catch (Throwable t) {
            Trig.err("lane-stale", t);
        }
    }


    private static boolean clear() {
        try {
            Object u;
            synchronized (LaneStale.class) {
                u = uRef == null ? null : uRef.get();
            }
            if (u == null) return false;
            Object cluster = Stock.cluster(u);
            if (cluster == null) return false;
            if (updateLane == null) updateLane = cluster.getClass().getMethod("updateLaneInfo", byte[].class);
            byte[] frame = new byte[81];
            frame[0] = (byte) 0xF1;
            updateLane.invoke(cluster, (Object) frame);
            return true;
        } catch (Throwable t) {
            Trig.err("lane-stale-clear", t);
            return false;
        }
    }


    static synchronized boolean laneShown() {
        return shown;
    }


    static boolean clearShown() {
        try {
            int was;
            synchronized (LaneStale.class) {
                if (!shown) return false;
                was = shownIdx;
            }
            boolean ok = clear();
            if (ok) {
                synchronized (LaneStale.class) {
                    shown = false;
                    shownIdx = -1;
                }
            }
            log("cp lane: cleared lanes of maneuver " + was + " (the maneuver is passed)" + (ok ? "" : " - no cluster"));
            return ok;
        } catch (Throwable t) {
            Trig.err("lane-stale", t);
            return false;
        }
    }


    static Object cluster() {
        try {
            Object u;
            synchronized (LaneStale.class) {
                u = uRef == null ? null : uRef.get();
            }
            if (u == null) return null;
            return Stock.cluster(u);
        } catch (Throwable t) {
            return null;
        }
    }


    static synchronized void forget() {
        uRef = null;
        shown = false;
        shownIdx = -1;
        man = -1;
        sentAt = -1L;
        updateLane = null;
        clock = -1L;
    }
}

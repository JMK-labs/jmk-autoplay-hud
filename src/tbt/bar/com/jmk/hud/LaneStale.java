package com.jmk.hud;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud 0.3.10 (AGPL-3.0, as this package; JMK's own code). CarPlay: a lane picture of a maneuver that has been passed is cleared.
 *
 * Why: the phone sends a lane message when it has lanes and never a message with no lanes after the junction; the stock side (LeafiaLane.phoneGate) clears only on such a message and
 * has no timer on CarPlay, so the last lane picture stays on the cluster after the junction. AA has an expiry (LeafiaNavBridge.expire); this is the CarPlay counterpart, tied to the
 * maneuver and not to a timer.
 *
 * Rule: the route guidance update's current maneuver index (item 13, its first element: Near.index) goes UP while a lane picture is on the cluster whose maneuver index
 * (LaneGuidanceIndex of the lane message) is BELOW the new current index: the lanes belong to a maneuver that is behind the car. If no new lane message is sent within the slot's wait, the
 * lane frame is cleared (the all-zero 0xF1 frame, as LeafiaLane.clearFrame and the stock clearHudExtras do). A lane picture whose index is the new current one or above stays (lanes for the
 * next maneuver arrive before the index moves); a lane message sent up to the slot's lead BEFORE the index changed counts as the new maneuver's (some apps send the next lane just before
 * the maneuver update). A phone that numbers its lanes one higher never loses lanes it should show, it only keeps a stale one one maneuver longer.
 * The cluster object is found through the DiPO update instance the Word hook sees (field Ak); a missing field or class makes the whole thing a no-op. The wait, the lead and the on / off
 * come from the local JMK service ({@link Vals}, slot l); without that slot nothing is cleared. Every call is inside try / catch Throwable.
 */
public final class LaneStale {
    private static final String TAG = "JMKHUD";

    interface Sched {
        void post(Runnable r, long ms);
    }

    /** the JVM tests put their own */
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
            // never worth a failure
        }
    }

    /** Word.cp: the DiPO update instance (kept weakly; its cluster object is what a clear needs) */
    public static synchronized void seen(Object u) {
        try {
            if (u != null && (uRef == null || uRef.get() != u)) uRef = new WeakReference<Object>(u);
        } catch (Throwable t) {
            // nothing
        }
    }

    /** 0.7.1 late (Release's clear): the DiPO update instance last seen, null if none */
    static synchronized Object u() {
        return uRef == null ? null : uRef.get();
    }

    /** RawLanes.decode: a lane picture of maneuver index idx goes to the cluster */
    static synchronized void sent(int idx) {
        shown = true;
        shownIdx = idx;
        shownMan = man;
        sentAt = now();
    }

    /** the lane picture was cleared (a held lane message, or the stale clear) */
    static synchronized void cleared() {
        shown = false;
        shownIdx = -1;
    }

    /** 0.8.5: the maneuver index when the lanes on the cluster came (-1: before the first one) */
    private static int shownMan = -1;
    /**
     * 0.8.5 (RawLanes, hud_cplanes): 1 = the phone says itself which lanes count and whether they are shown (0x5201 items 16 and 18): nothing here touches its lanes; 2 = it has said neither
     * on this route: the lanes go with the maneuver they came under; 0 = switched off: the rule below, as before.
     */
    private static int phone;

    static synchronized void phone(int mode) { phone = mode; }

    /** the route ended or is not "set": forget everything */
    static synchronized void reset() {
        phone = 0;
        shownMan = -1;
        shown = false;
        shownIdx = -1;
        man = -1;
        sentAt = -1L;
    }

    /** Near.cp: the current maneuver index of the route update (-1: none) */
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
                if (!shown || sentAt >= when - vl.lead || phone == 1 || (phone == 0 && shownIdx >= index)) return;   // a lane frame was sent since the change (or just before it, within the lead), or none is on the cluster
                was = shownIdx;
            }
            // audit D-07: this comes a moment later on another thread: the HUD switch may be off, the stock navigation have the cluster, or Android Auto: then the lanes there are not ours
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

    /** the all-zero 0xF1 frame to the cluster object of the DiPO update instance; false when it cannot be reached */
    private static boolean clear() {
        try {
            Object u;
            synchronized (LaneStale.class) {
                u = uRef == null ? null : uRef.get();
            }
            if (u == null) return false;
            Object cluster = Stock.cluster(u);   // 6t F2: e/u.jmkAk (accessor on the stock class), was the obfuscated field name Ak by reflection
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

    /** 0.3.13 (Release): a lane picture of the DiPO bridge is on the cluster */
    static synchronized boolean laneShown() {
        return shown;
    }

    /** 0.3.13 (Release): the passed maneuver clears the lane picture that is shown; true when it went out */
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

    /** 0.3.12 (Release): the cluster object of the DiPO update instance, null when it cannot be reached */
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

    /** tests: forget everything */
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

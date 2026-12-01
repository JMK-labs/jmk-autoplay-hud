package com.jmk.hud;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud 0.3.10 (AGPL-3.0, as this package; JMK's own code). CarPlay: a lane picture of a maneuver that has been passed is cleared.
 *
 * Why: the phone sends a lane message when it has lanes and, as the 2026-11-30 captures show, never a message with no lanes after the junction
 * (not one `lanes=0` in five captures); the stock side (LeafiaLane.phoneGate) clears only on such a message and has no timer on CarPlay, so the last lane
 * picture stays on the cluster after the junction. AA has a 15 s expiry (LeafiaNavBridge.expire); this is the CarPlay counterpart, tied to the maneuver
 * and not to a timer.
 *
 * Rule: the route guidance update's current maneuver index (item 13, its first element: Near.index) goes UP while a lane picture is on the cluster whose
 * maneuver index (LaneGuidanceIndex of the lane message) is BELOW the new current index: the lanes belong to a maneuver that is behind the car. If no new lane
 * message is sent within 1 s, the lane frame is cleared (the all-zero 0xF1 frame, as LeafiaLane.clearFrame and the stock clearHudExtras do). A lane picture whose
 * index is the new current one or above stays (lanes for the next maneuver arrive before the index moves: idx = cur + 1 in 13 of 20 captures); so a phone
 * that numbers its lanes one higher never loses lanes it should show, it only keeps a stale one one maneuver longer.
 * The cluster object is found through the DiPO update instance the Word hook sees (field Ak); a missing field or class makes the whole thing a no-op.
 * Switch: persist.gen5w.hud.tr.lstale.on, default 1 (0 = off). Every call is inside try / catch Throwable.
 */
public final class LaneStale {
    private static final String TAG = "JMKHUD";
    /** the numbers of the stale clear, in one place: the wait after the maneuver changed, and how long BEFORE the change a lane picture still counts as the new maneuver's (some apps send the next lane just before the maneuver update) */
    static final int WAIT_MS = 1000, LEAD_MS = 1500;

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
    private static Field clusterField;
    private static Method updateLane;
    private static boolean tried;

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

    /** RawLanes.decode: a lane picture of maneuver index idx goes to the cluster */
    static synchronized void sent(int idx) {
        shown = true;
        shownIdx = idx;
        sentAt = now();
    }

    /** the lane picture was cleared (a held lane message, or the stale clear) */
    static synchronized void cleared() {
        shown = false;
        shownIdx = -1;
    }

    /** the route ended or is not "set": forget everything */
    static synchronized void reset() {
        shown = false;
        shownIdx = -1;
        man = -1;
        sentAt = -1L;
    }

    /** Near.cp: the current maneuver index of the route update (-1: none) */
    public static void maneuver(int index) {
        try {
            long at;
            int old;
            synchronized (LaneStale.class) {
                old = man;
                if (index < 0) return;
                man = index;
                if (old < 0 || index <= old || !shown || shownIdx < 0 || shownIdx >= index) return;
                if (Trig.num("lane-stale", "on", 1, 0, 1) != 1) return;
                at = now();
            }
            final long when = at;
            final int idx = index;
            sched.post(new Runnable() {
                public void run() {
                    check(when, idx);
                }
            }, WAIT_MS);
        } catch (Throwable t) {
            Trig.err("lane-stale", t);
        }
    }

    static void check(long when, int index) {
        try {
            int was;
            synchronized (LaneStale.class) {
                if (!shown || sentAt >= when - LEAD_MS || shownIdx >= index) return;   // a lane frame was sent since the change (or just before it: LEAD_MS), or none is on the cluster
                was = shownIdx;
            }
            boolean ok = clear();
            synchronized (LaneStale.class) {
                if (ok) {
                    shown = false;
                    shownIdx = -1;
                }
            }
            log("cp lane: cleared stale lanes of maneuver " + was + " (the current maneuver is " + index + ", no lane message within " + WAIT_MS + " ms)" + (ok ? "" : " - no cluster"));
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
            if (!tried) {
                tried = true;
                Field f = u.getClass().getDeclaredField("Ak");
                f.setAccessible(true);
                clusterField = f;
            }
            if (clusterField == null) return false;
            Object cluster = clusterField.get(u);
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
            Field f = u.getClass().getDeclaredField("Ak");
            f.setAccessible(true);
            return f.get(u);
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
        clusterField = null;
        updateLane = null;
        tried = false;
        clock = -1L;
    }
}

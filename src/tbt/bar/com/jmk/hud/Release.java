package com.jmk.hud;

import android.util.Log;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud 0.3.12 (AGPL-3.0, as this package; JMK's own code). The passed-maneuver release: when the phone stops updating a maneuver that is a few metres ahead
 * (the server audit of 2026-11-30: 8 "stuck-near" captures, the cluster and the HUD kept showing the maneuver the car had already passed for 20 to 60 s), the cluster picture and the HUD
 * are cleared until the phone's next update draws again.
 *
 * Rule (Trig.update feeds it, a 1 s ticker runs it): the last raw distance of the maneuver is 30 m or less (and not negative), and the car has travelled, since that distance arrived
 * (the speed of SpeedWindow.kmh integrated every second), at least that distance plus 30 m, with no new distance, maneuver or index in between -> the maneuver is passed. Once per distance.
 * A new update (another distance, maneuver or index), the end of the guidance or a new guidance starts again.
 *
 * Action (only with persist.gen5w.hud.tr.release.on = 1, default 0 = off): the three calls proved on the car: NavigationCluster.updateTBTInfo(8, 0, 0f, 0f, 0, -1, 0, 0, -1)
 * (the stock "no icon", the cluster), updateTPTurnListNew({0xF2, 0}) (the stock HUD blank) and updateTBTSubInfo2C(0 x 9) (the HUD distance off). With the switch off the rule still runs and writes one
 * line "EVT release rel=would proj= m= kmh=" (numbers only) so the field data show how often it would fire; with the switch on the line says rel=done. Nothing is guessed: no cluster object
 * (Android Auto: Release.seen from the manager's updateTBTInfo; CarPlay: the DiPO update instance's field Ak, through LaneStale) or a failing call is "not done", logged once, and never throws.
 *
 * 0.3.13: on CarPlay the lane picture that is shown goes out with the rest (LaneStale.clearShown, the same switch); the line then says lane=1 (with the switch off: a lane picture would be cleared).
 */
public final class Release {
    private static final String TAG = "JMKHUD";
    static final String PROP_ON = "persist.gen5w.hud.tr.release.on";
    /** the maneuver counts as one a few metres ahead up to this distance; the car must have gone this much beyond it */
    static final int NEAR_M = 30, MARGIN_M = 30;
    /** one tick is at most this long when the speed is integrated (a stall of the ticker is not travel) */
    static final long MAX_DT_MS = 3000L;

    /** the three clearing calls; the JVM tests put their own */
    interface Act {
        boolean clear();

        /** 0.3.13: a lane picture is on the cluster (CarPlay only) */
        boolean laneShown();

        /** 0.3.13: clear that lane picture */
        boolean clearLane();
    }

    static Act act = new Act() {
        public boolean clear() { return clearCluster(); }

        public boolean laneShown() { return LaneStale.laneShown(); }

        public boolean clearLane() { return LaneStale.clearShown(); }
    };
    static long clock = -1L;
    static StringBuilder sink;
    /** tests drive tick() themselves */
    static boolean noTicker;

    private static boolean live;
    private static String proj = "-";
    private static int lastRaw = -1;
    private static long lastTick;
    private static double travelled;
    private static boolean fired;
    private static WeakReference<Object> aaRef;
    private static Thread ticker;
    private static boolean failLogged;

    private Release() { }

    static long now() {
        return clock >= 0 ? clock : Trig.now();
    }

    private static void log(String s) {
        try {
            if (sink != null) sink.append(s).append('\n'); else Log.i(TAG, s);
        } catch (Throwable t) {
            // never worth a failure
        }
    }

    /** Android Auto: GpmNaviTBTManager.updateTBTInfo, in front of the cluster call: the cluster object (kept weakly) */
    public static void seen(Object cluster) {
        try {
            synchronized (Release.class) {
                if (cluster != null && (aaRef == null || aaRef.get() != cluster)) aaRef = new WeakReference<Object>(cluster);
            }
        } catch (Throwable t) {
            // nothing
        }
    }

    /** Trig.update: one update of the maneuver; changed = the distance, the maneuver or the index is not the one before (or the guidance is new) */
    static synchronized void update(String p, int raw, boolean changed) {
        try {
            if (!live || !p.equals(proj)) {
                live = true;
                changed = true;
            }
            proj = p;
            if (changed) {
                lastRaw = raw;
                travelled = 0;
                lastTick = now();
                fired = false;
            }
            startTicker();
        } catch (Throwable t) {
            // never worth a failure
        }
    }

    /** the guidance ended or was reset (Trig.ended / sessionEnd / reset) */
    static synchronized void end() {
        live = false;
        lastRaw = -1;
        travelled = 0;
        fired = false;
    }

    private static void startTicker() {
        if (noTicker || ticker != null) return;
        Thread th = new Thread(new Runnable() {
            public void run() {
                try {
                    while (true) {
                        Thread.sleep(1000L);
                        tick();
                    }
                } catch (Throwable t) {
                    synchronized (Release.class) { ticker = null; }
                }
            }
        }, "JMKRelease");
        th.setDaemon(true);
        ticker = th;
        th.start();
    }

    /** once a second: integrate the speed, apply the rule */
    static void tick() {
        boolean fire = false;
        int m = -1, v = -1;
        String p;
        synchronized (Release.class) {
            try {
                if (!live || lastRaw < 0 || lastRaw > NEAR_M || fired) {
                    lastTick = now();
                    return;
                }
                long t = now();
                long dt = Math.max(0, Math.min(t - lastTick, MAX_DT_MS));
                lastTick = t;
                v = Trig.env.kmh();
                if (v > 0) travelled += v / 3.6 * (dt / 1000.0);
                if (travelled >= lastRaw + MARGIN_M) {
                    fired = true;
                    fire = true;
                    m = lastRaw;
                }
            } catch (Throwable x) {
                return;
            }
            p = proj;
        }
        if (!fire) return;
        try {
            String on = Trig.env.prop(PROP_ON);
            boolean doIt = on != null && on.trim().equals("1");
            boolean done = doIt && act.clear();
            String rel = doIt && done ? "done" : "would";
            int lane = 0;   // 0.3.13: a lane picture is shown (CarPlay): with the switch on it is cleared with the rest, off it is only counted
            if ("cp".equals(p) && act.laneShown()) lane = rel.equals("done") ? (act.clearLane() ? 1 : 0) : 1;
            if (doIt && !done) {
                if (!failLogged) {
                    failLogged = true;
                    log("Release: the cluster could not be cleared (no cluster object or a failing call)");
                }
                return;   // switched on but not done: nothing is counted as done, and not as would either
            }
            log("EVT release rel=" + rel + " proj=" + p + " m=" + m + (v >= 0 ? " kmh=" + v : "") + (lane == 1 ? " lane=1" : "") + " seq=" + EvtLine.next() + " pid=" + android.os.Process.myPid());
        } catch (Throwable x) {
            Trig.err("release", x);
        }
    }

    // ------------------------------------------------------------------------------------------------ the three calls
    /** the cluster object: Android Auto's (Release.seen), else CarPlay's (the DiPO update instance's field Ak) */
    private static Object cluster() {
        Object c = null;
        synchronized (Release.class) {
            if (aaRef != null) c = aaRef.get();
        }
        if (c == null) c = LaneStale.cluster();
        return c;
    }

    private static boolean clearCluster() {
        try {
            Object c = cluster();
            if (c == null) return false;
            Class<?> k = c.getClass();
            Method info = k.getMethod("updateTBTInfo", int.class, int.class, float.class, float.class, int.class, int.class, int.class, int.class, int.class);
            Method list = k.getMethod("updateTPTurnListNew", byte[].class);
            Method sub = k.getMethod("updateTBTSubInfo2C", int.class, int.class, int.class, int.class, int.class, int.class, int.class, int.class, int.class);
            info.invoke(c, 8, 0, 0f, 0f, 0, -1, 0, 0, -1);
            list.invoke(c, (Object) new byte[] { (byte) 0xF2, 0 });
            sub.invoke(c, 0, 0, 0, 0, 0, 0, 0, 0, 0);
            return true;
        } catch (Throwable t) {
            Trig.err("release-clear", t);
            return false;
        }
    }

    /** tests: forget everything */
    static synchronized void forget() {
        live = false;
        proj = "-";
        lastRaw = -1;
        lastTick = 0;
        travelled = 0;
        fired = false;
        failLogged = false;
        aaRef = null;
        clock = -1L;
    }
}

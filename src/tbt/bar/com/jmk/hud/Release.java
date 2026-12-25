package com.jmk.hud;

import android.util.Log;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud 0.3.12 (AGPL-3.0, as this package; JMK's own code). The passed-maneuver release: when the phone stops updating a maneuver that is a few metres ahead
 * (the server audit of 2026-11-30: 8 "stuck-near" captures, the cluster and the HUD kept showing the maneuver the car had already passed for 20 to 60 s), the cluster picture and the HUD
 * are cleared until the phone's next update draws again.
 *
 * Rule (Trig.update feeds it, a 1 s ticker runs it): the last raw distance of the maneuver is within the slot's near limit (and not negative), and the car has travelled, since that distance
 * arrived (the speed of SpeedWindow.kmh integrated every second), at least that distance plus the slot's margin, with no new distance, maneuver or index in between -> the maneuver is passed.
 * Once per distance. A new update (another distance, maneuver or index), the end of the guidance or a new guidance starts again. The limits come from the local JMK service ({@link Vals}, slot
 * r); without that slot the rule does not run at all.
 *
 * Action (only when slot r says on): the three calls proved on the car: NavigationCluster.updateTBTInfo(8, 0, 0f, 0f, 0, -1, 0, 0, -1)
 * (the stock "no icon", the cluster), updateTPTurnListNew({0xF2, 0}) (the stock HUD blank) and updateTBTSubInfo2C(0 x 9) (the HUD distance off). With the switch off the rule still runs and writes one
 * line "EVT release rel=would proj= m= kmh=" (numbers only) so the field data show how often it would fire; with the switch on the line says rel=done. Nothing is guessed: no cluster object
 * (Android Auto: Release.seen from the manager's updateTBTInfo; CarPlay: the DiPO update instance's field Ak, through LaneStale) or a failing call is "not done", logged once, and never throws.
 *
 * 0.3.13: on CarPlay the lane picture that is shown goes out with the rest (LaneStale.clearShown, the same switch); the line then says lane=1 (with the switch off: a lane picture would be cleared).
 *
 * 0.7.1 late (opt-in server flag hud_relhud -> persist.gen5w.hud.relhud.on, default OFF = the clear of 0.7.1 exactly; read through Trig.env at most every 3 s):
 * the HUD part of the clear leaves the manager in the state the stock blank leaves it, so the stock "same as last" test of the next HUD list frame does not hold a frame
 * of the type shown before the clear back (the HUD stayed blank while the cluster drew again, until the distance changed). Android Auto: the manager's own sendHudBlank()
 * (seenAa, from updateTBTInfo) replaces the list blank and the sub info call (it makes them, plus the lane blank and its MainOwner guard, and sets mHudType -1, mHudNext 0,
 * mHudFresh 0, mHudRoad null). CarPlay: the three calls as before, then the DiPO update instance's mHudType -1, mHudNext 0, mHudRoad null (what its sendHudBlank resets; that
 * method itself is not called: it also counts a guidance end in EndLog and clears the cluster bar). No manager / instance known: as before.
 */
public final class Release {
    private static final String TAG = "JMKHUD";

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
    /** the phone's own "no current turn" on Android Auto. When Leafia has held the
     *  legacy events (a fresh state whose answer is not 0: nobody draws; Out.aaHeldMs) for the wait (Out.aaBlankMs, 1 s by default) while the shown maneuver is near or passed
     *  (its last distance 0..NOSTEP_NEAR m), the same three calls clear the cluster and the HUD, once until the next accepted update. It does not need slot r (no guess: the
     *  phone says it); the switch is the server flag hud_aablank (Out.aaBlankOff: off = rel=would, counted only). Line "EVT release rel=<done|would> why=nostep proj=aa m= ms=". */
    static final int NOSTEP_NEAR = 50;   // the wait is Out.aaBlankMs() (1 s by default, the server's preset flags)
    private static boolean nsFired;
    /** next batch (review): when the last accepted update came: a hold that began before it is not holding that drawing */
    private static long updAt = -1L;
    /** 0.6.9 sleep-mode guard: stop JMKRelease ticker after 3 minutes without any update() while stationary / idle so SpeedWindow expires naturally. */
    static final long IDLE_STOP_MS = 180000L;
    private static long lastUpdateAt = -1L;
    private static WeakReference<Object> aaRef;
    /** 0.7.1 late: Android Auto's manager (GpmNaviTBTManager), kept weakly: its sendHudBlank is the HUD part of the clear */
    private static WeakReference<Object> aaMgrRef;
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

    /** 0.7.1 late: Android Auto: GpmNaviTBTManager.updateTBTInfo, next to seen (h41_wire wire_gpm 5b): the manager (kept weakly) */
    public static void seenAa(Object mgr) {
        try {
            synchronized (Release.class) {
                if (mgr != null && (aaMgrRef == null || aaMgrRef.get() != mgr)) aaMgrRef = new WeakReference<Object>(mgr);
            }
        } catch (Throwable t) {
            // nothing
        }
    }

    /** Trig.update: one update of the maneuver; changed = the distance, the maneuver or the index is not the one before (or the guidance is new) */
    static synchronized void update(String p, int raw, boolean changed) {
        try {
            // next batch: the update is followed without slot r too (the nostep rule needs no slot); the speed rule itself still does not run without the slot (tick)
            if (!live || !p.equals(proj)) {
                live = true;
                changed = true;
            }
            proj = p;
            lastUpdateAt = now();
            if (changed) {
                lastRaw = raw;
                travelled = 0;
                lastTick = now();
                fired = false;
                nsFired = false;
                updAt = Trig.now();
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
        nsFired = false;
        lastUpdateAt = -1L;
    }

    private static void startTicker() {
        if (noTicker || ticker != null) return;
        Thread th = new Thread(new Runnable() {
            public void run() {
                try {
                    while (true) {
                        Thread.sleep(1000L);
                        if (!keepTicking()) return;   // 0.6.4: the guidance ended: the ticker stops; the next update starts it again
                        tick();
                        if (!keepTicking()) return;   // 0.6.9: exit immediately when tick() triggered idle-stop (prevents duplicate ticker race)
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

    /** the ticker's own check, once a second (0.6.4, set h30): while a guidance is live it goes on; after end() (no guidance) it stops and forgets itself,
     *  so update() of the next guidance starts a new one. Under the class lock, like update() and startTicker(), so a stop and a start never cross. */
    static synchronized boolean keepTicking() {
        if (!live) {
            if (ticker == null || ticker == Thread.currentThread()) ticker = null;
            return false;
        }
        if (ticker != null && ticker != Thread.currentThread()) return false;
        return true;
    }

    /** tests: whether a ticker thread is on record */
    static synchronized boolean tickerOn() { return ticker != null; }

    /** once a second: integrate the speed, apply the rule */
    static void tick() {
        if (nostep()) return;
        boolean fire = false;
        int m = -1, v = -1;
        String p;
        Vals.R rr = Vals.r();
        synchronized (Release.class) {
            try {
                if (!live) return;
                long t = now();
                boolean idle = lastUpdateAt >= 0 && t - lastUpdateAt >= IDLE_STOP_MS;
                if (rr == null || lastRaw < 0 || lastRaw > rr.near || fired) {
                    if (idle) {
                        live = false;
                        if (noTicker) ticker = null;
                        return;
                    }
                    lastTick = t;
                    return;
                }
                long dt = Math.max(0, Math.min(t - lastTick, (long) rr.maxDt));
                lastTick = t;
                v = Trig.env.kmh();
                if (idle && v <= 0) {
                    live = false;
                    if (noTicker) ticker = null;
                    return;
                }
                if (v > 0) travelled += v / 3.6 * (dt / 1000.0);
                if (travelled >= lastRaw + rr.margin) {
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
        if (phoneOff(p)) return;   // 0.7.1: the phone side is off (PhoneGate): its picture is not ours to clear, the stock one stays
        try {
            boolean doIt = rr.on;
            if (doIt && notOwner(p)) return;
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

    /** the nostep rule (above), first in every tick: true when it fired this tick (the speed rule then waits for the next one) */
    static boolean nostep() {
        int m;
        long ms;
        synchronized (Release.class) {
            try {
                if (!live || !"aa".equals(proj) || nsFired || lastRaw < 0 || lastRaw > Out.aaNostepNear()) return false;
                long since = Out.aaHeldSince();
                if (since < 0 || since < updAt) return false;   // no hold now, or the maneuver on display was drawn after the hold began (the hold does not hold it)
                ms = Math.max(0L, Trig.now() - since);
                if (ms < Out.aaHoldWaitMs()) return false;
                nsFired = true;
                m = lastRaw;
            } catch (Throwable x) {
                return false;
            }
        }
        if (phoneOff("aa")) return true;   // 0.7.1 (as above)
        try {
            boolean doIt = !Out.aaBlankOff();
            if (doIt && notOwner("aa")) return true;
            boolean done = doIt && act.clear();
            if (done) {
                synchronized (Release.class) { fired = true; }   // review: only a real clear stops the speed rule for this maneuver (off / a failed call leave it as it was)
                Out.noteNostepClear();
            }
            if (doIt && !done) {
                if (!failLogged) {
                    failLogged = true;
                    log("Release: the cluster could not be cleared (no cluster object or a failing call)");
                }
                return true;
            }
            log("EVT release rel=" + (done ? "done" : "would") + " why=nostep proj=aa m=" + m + " ms=" + ms + " seq=" + EvtLine.next() + " pid=" + android.os.Process.myPid());
        } catch (Throwable x) {
            Trig.err("release", x);
        }
        return true;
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

    /** 0.7.1 late: "1" = the HUD part of the clear as the stock blank (server flag hud_relhud, opt-in; off = the three calls of 0.7.1) */
    static final String P_RELHUD_ON = "persist.gen5w.hud.relhud.on";
    static final long RELHUD_PROP_MS = 3000L;
    private static final Object RELHUD_LOCK = new Object();
    private static long relhudAt = Long.MIN_VALUE;
    private static boolean relhudOn;

    /** the switch persist.gen5w.hud.relhud.on is "1", read through Trig.env at most every RELHUD_PROP_MS; any failure = off */
    static boolean relhud() {
        try {
            synchronized (RELHUD_LOCK) {
                long t = Trig.now();
                if (relhudAt != Long.MIN_VALUE && t - relhudAt >= 0 && t - relhudAt < RELHUD_PROP_MS) return relhudOn;
                String v = Trig.env.prop(P_RELHUD_ON);
                relhudOn = v != null && "1".equals(v.trim());
                relhudAt = t;
                return relhudOn;
            }
        } catch (Throwable x) {
            return false;
        }
    }

    /** 0.7.1: Release is fed before the phone gate (Out.aaGo), so its rules can fire while PhoneGate holds the phone side off (the HUD switch,
     *  or the stock navigation wins): then nothing is cleared, the stock navigation's picture stays. PhoneGate's own clear does not come through here. */
    private static boolean phoneOff(String role) {
        try {
            if (!PhoneGate.offFor(role)) return false;
            if (!gateLogged) {
                gateLogged = true;
                log("Release: the phone side is off (PhoneGate): no clear");
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean gateLogged;

    /** audit D-07: what is on the cluster is another owner's (MainOwner): not ours to clear. Asked only when we would clear, without our lock. */
    private static boolean notOwner(String role) {
        if (MainOwner.canClear("cp".equals(role) ? MainOwner.ROLE_CP : MainOwner.ROLE_AA)) return false;
        if (!ownerLogged) {
            ownerLogged = true;
            log("Release: the cluster is not this side's (MainOwner): no clear");
        }
        return true;
    }

    private static boolean ownerLogged;

    private static boolean clearCluster() {
        if (!relhud()) return clearCluster071();
        try {
            Object mgr = null;
            Object c;
            synchronized (Release.class) {
                c = aaRef == null ? null : aaRef.get();
                if (c != null && aaMgrRef != null) mgr = aaMgrRef.get();
            }
            Object u = null;
            if (c == null) {
                u = LaneStale.u();
                c = LaneStale.cluster();
            }
            if (c == null) return false;
            Class<?> k = c.getClass();
            Method info = k.getMethod("updateTBTInfo", int.class, int.class, float.class, float.class, int.class, int.class, int.class, int.class, int.class);
            HudList.blanked(true);   // 0.7.1, before the blank: no keepalive (hud_f2ka, also the GPM unit tick) brings the passed maneuver back until the next real frame
            info.invoke(c, 8, 0, 0f, 0f, 0, -1, 0, 0, -1);
            if (mgr != null && hudBlank(mgr)) return true;   // Android Auto: the manager's own HUD blank (the list blank, the sub info, the lanes, the reset)
            Method list = k.getMethod("updateTPTurnListNew", byte[].class);
            Method sub = k.getMethod("updateTBTSubInfo2C", int.class, int.class, int.class, int.class, int.class, int.class, int.class, int.class, int.class);
            list.invoke(c, (Object) new byte[] { (byte) 0xF2, 0 });   // the no-picture call went out above, once (audit D-07: it went twice here)
            sub.invoke(c, 0, 0, 0, 0, 0, 0, 0, 0, 0);
            hudForget(mgr != null ? mgr : u);   // the frame record the stock "same as last" test reads: as its sendHudBlank leaves it
            return true;
        } catch (Throwable t) {
            Trig.err("release-clear", t);
            return false;
        }
    }

    /** the clear of 0.7.1 (hud_relhud off): the three calls and HudList.blanked (b1d6fbe2), nothing else */
    private static boolean clearCluster071() {
        try {
            Object c = cluster();
            if (c == null) return false;
            Class<?> k = c.getClass();
            Method info = k.getMethod("updateTBTInfo", int.class, int.class, float.class, float.class, int.class, int.class, int.class, int.class, int.class);
            Method list = k.getMethod("updateTPTurnListNew", byte[].class);
            Method sub = k.getMethod("updateTBTSubInfo2C", int.class, int.class, int.class, int.class, int.class, int.class, int.class, int.class, int.class);
            info.invoke(c, 8, 0, 0f, 0f, 0, -1, 0, 0, -1);
            HudList.blanked(true);   // 0.7.1, before the blank: no keepalive (hud_f2ka, also the GPM unit tick) brings the passed maneuver back until the next real frame
            list.invoke(c, (Object) new byte[] { (byte) 0xF2, 0 });
            sub.invoke(c, 0, 0, 0, 0, 0, 0, 0, 0, 0);
            return true;
        } catch (Throwable t) {
            Trig.err("release-clear", t);
            return false;
        }
    }

    /** Android Auto: GpmNaviTBTManager.sendHudBlank() (private), by name; false when it cannot be called */
    private static boolean hudBlank(Object mgr) {
        try {
            Method m = mgr.getClass().getDeclaredMethod("sendHudBlank");
            m.setAccessible(true);
            m.invoke(mgr);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** the fields a stock sendHudBlank resets (mHudType -1, mHudNext 0, mHudFresh 0 where it exists, mHudRoad null), each by name; a missing field is skipped */
    static void hudForget(Object o) {
        if (o == null) return;
        setField(o, "mHudType", Integer.valueOf(-1));
        setField(o, "mHudNext", Integer.valueOf(0));
        setField(o, "mHudFresh", Integer.valueOf(0));
        setField(o, "mHudRoad", null);
    }

    private static void setField(Object o, String name, Object v) {
        try {
            java.lang.reflect.Field f = o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            if (v instanceof Integer) f.setInt(o, ((Integer) v).intValue()); else f.set(o, v);
        } catch (Throwable t) {
            // not in this build
        }
    }

    /** tests: forget everything */
    static synchronized void forget() {
        ownerLogged = false;
        aaMgrRef = null;
        synchronized (RELHUD_LOCK) { relhudAt = Long.MIN_VALUE; relhudOn = false; }
        live = false;
        proj = "-";
        lastRaw = -1;
        lastTick = 0;
        travelled = 0;
        fired = false;
        nsFired = false;
        updAt = -1L;
        lastUpdateAt = -1L;
        failLogged = false;
        aaRef = null;
        clock = -1L;
    }
}

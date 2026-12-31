package com.jmk.hud;

import android.util.Log;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */























public final class Release {
    private static final String TAG = "JMKHUD";


    interface Act {
        boolean clear();


        boolean laneShown();


        boolean clearLane();
    }

    static Act act = new Act() {
        public boolean clear() { return clearCluster(); }

        public boolean laneShown() { return LaneStale.laneShown(); }

        public boolean clearLane() { return LaneStale.clearShown(); }
    };
    static long clock = -1L;
    static StringBuilder sink;

    static boolean noTicker;

    private static boolean live;
    private static String proj = "-";
    private static int lastRaw = -1;
    private static long lastTick;
    private static double travelled;
    private static boolean fired;




    static final int NOSTEP_NEAR = 50;
    private static boolean nsFired;

    private static long updAt = -1L;

    static final long IDLE_STOP_MS = 180000L;
    private static long lastUpdateAt = -1L;
    private static WeakReference<Object> aaRef;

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

        }
    }


    public static void seen(Object cluster) {
        try {
            synchronized (Release.class) {
                if (cluster != null && (aaRef == null || aaRef.get() != cluster)) aaRef = new WeakReference<Object>(cluster);
            }
        } catch (Throwable t) {

        }
    }


    public static void seenAa(Object mgr) {
        try {
            synchronized (Release.class) {
                if (mgr != null && (aaMgrRef == null || aaMgrRef.get() != mgr)) aaMgrRef = new WeakReference<Object>(mgr);
            }
        } catch (Throwable t) {

        }
    }


    static synchronized void update(String p, int raw, boolean changed) {
        try {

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

        }
    }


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
                        if (!keepTicking()) return;
                        tick();
                        if (!keepTicking()) return;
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



    static synchronized boolean keepTicking() {
        if (!live) {
            if (ticker == null || ticker == Thread.currentThread()) ticker = null;
            return false;
        }
        if (ticker != null && ticker != Thread.currentThread()) return false;
        return true;
    }


    static synchronized boolean tickerOn() { return ticker != null; }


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
        if (phoneOff(p)) return;
        try {
            boolean doIt = rr.on;
            if (doIt && notOwner(p)) return;
            boolean done = doIt && act.clear();
            String rel = doIt && done ? "done" : "would";
            int lane = 0;
            if ("cp".equals(p) && act.laneShown()) lane = rel.equals("done") ? (act.clearLane() ? 1 : 0) : 1;
            if (doIt && !done) {
                if (!failLogged) {
                    failLogged = true;
                    log("Release: the cluster could not be cleared (no cluster object or a failing call)");
                }
                return;
            }
            log("EVT release rel=" + rel + " proj=" + p + " m=" + m + (v >= 0 ? " kmh=" + v : "") + (lane == 1 ? " lane=1" : "") + " seq=" + EvtLine.next() + " pid=" + android.os.Process.myPid());
        } catch (Throwable x) {
            Trig.err("release", x);
        }
    }


    static boolean nostep() {
        int m;
        long ms;
        synchronized (Release.class) {
            try {
                if (!live || !"aa".equals(proj) || nsFired || lastRaw < 0 || lastRaw > Out.aaNostepNear()) return false;
                long since = Out.aaHeldSince();
                if (since < 0 || since < updAt) return false;
                ms = Math.max(0L, Trig.now() - since);
                if (ms < Out.aaHoldWaitMs()) return false;
                nsFired = true;
                m = lastRaw;
            } catch (Throwable x) {
                return false;
            }
        }
        if (phoneOff("aa")) return true;
        try {
            boolean doIt = !Out.aaBlankOff();
            if (doIt && notOwner("aa")) return true;
            boolean done = doIt && act.clear();
            if (done) {
                synchronized (Release.class) { fired = true; }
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



    private static Object cluster() {
        Object c = null;
        synchronized (Release.class) {
            if (aaRef != null) c = aaRef.get();
        }
        if (c == null) c = LaneStale.cluster();
        return c;
    }


    static final String P_RELHUD_ON = "persist.gen5w.hud.relhud.on";
    static final long RELHUD_PROP_MS = 3000L;
    private static final Object RELHUD_LOCK = new Object();
    private static long relhudAt = Long.MIN_VALUE;
    private static boolean relhudOn;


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
            HudList.blanked(true);
            info.invoke(c, 8, 0, 0f, 0f, 0, -1, 0, 0, -1);
            if (mgr != null && hudBlank(mgr)) return true;
            Method list = k.getMethod("updateTPTurnListNew", byte[].class);
            Method sub = k.getMethod("updateTBTSubInfo2C", int.class, int.class, int.class, int.class, int.class, int.class, int.class, int.class, int.class);
            list.invoke(c, (Object) new byte[] { (byte) 0xF2, 0 });
            sub.invoke(c, 0, 0, 0, 0, 0, 0, 0, 0, 0);
            hudForget(mgr != null ? mgr : u);
            return true;
        } catch (Throwable t) {
            Trig.err("release-clear", t);
            return false;
        }
    }


    private static boolean clearCluster071() {
        try {
            Object c = cluster();
            if (c == null) return false;
            Class<?> k = c.getClass();
            Method info = k.getMethod("updateTBTInfo", int.class, int.class, float.class, float.class, int.class, int.class, int.class, int.class, int.class);
            Method list = k.getMethod("updateTPTurnListNew", byte[].class);
            Method sub = k.getMethod("updateTBTSubInfo2C", int.class, int.class, int.class, int.class, int.class, int.class, int.class, int.class, int.class);
            info.invoke(c, 8, 0, 0f, 0f, 0, -1, 0, 0, -1);
            HudList.blanked(true);
            list.invoke(c, (Object) new byte[] { (byte) 0xF2, 0 });
            sub.invoke(c, 0, 0, 0, 0, 0, 0, 0, 0, 0);
            return true;
        } catch (Throwable t) {
            Trig.err("release-clear", t);
            return false;
        }
    }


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

        }
    }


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

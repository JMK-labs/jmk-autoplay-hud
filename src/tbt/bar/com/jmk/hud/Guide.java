package com.jmk.hud;

import android.util.Log;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */








final class Guide {
    private static final String TAG = "JMKHUD";
    static final long BEAT_MS = 5000L, SILENT_MS = 120000L, STEP_GAP_MS = 1000L;
    static final int STEP_M = 10;

    private static boolean on;
    private static String proj = "", kind = "none";
    private static int exit, lastM = -1;
    private static long lastLog, lastUpdate;
    private static Thread beat;

    static StringBuilder sink;

    private Guide() { }


    static void aa(int event, int side, int meters) {
        aa(event, side, meters, meters);
    }


    static void aa(int event, int side, int meters, int raw) {
        try {
            String k = GuideKind.aa(event, side);
            Trig.update("aa", k, raw, event * 16 + side, -1, event);
            note("aa", k, 0, meters, Near.now());
        } catch (Throwable t) {
            Trig.err("guide", t);
        }
    }


    static void cp(int[] facts, int meters) {
        cp(facts, meters, meters, -1);
    }


    static void cp(int[] facts, int meters, int raw, int idx) {
        try {
            if (facts == null || facts.length < 5) return;
            String k = GuideKind.cp(facts[0], facts[1], facts[2], facts[3], facts[4] != 0);
            Trig.update("cp", k, raw, facts[0], idx, facts[0]);
            note("cp", k, GuideKind.cpExit(facts[0]), meters, Near.now());
        } catch (Throwable t) {
            Trig.err("guide", t);
        }
    }


    static void sessionEnd() {
        try {
            Trig.sessionEnd();
        } catch (Throwable t) {

        }
    }


    static void end() {
        try {
            synchronized (Guide.class) {
                if (!on) return;
                on = false;
                emit("EVT guide state=ended proj=" + proj);
            }
            Trig.ended();
        } catch (Throwable t) {
            Trig.err("guide", t);
        }
    }


    static synchronized boolean note(String p, String k, int ex, int m, long t) {
        if (m < 0 || m > 99999) return false;
        boolean changed = !on || ex != exit || !p.equals(proj) || !k.equals(kind);
        boolean write = changed || t - lastLog >= BEAT_MS || (Math.abs(m - lastM) >= STEP_M && t - lastLog >= STEP_GAP_MS);
        on = true;
        proj = p;
        kind = k;
        exit = ex;
        lastUpdate = t;
        if (!write) return false;
        lastM = m;
        line(t);
        if (beat == null && Near.clock < 0) startBeat();
        return true;
    }

    private static void line(long t) {
        lastLog = t;
        int v = -1;
        try { v = SpeedWindow.kmh(); } catch (Throwable x) { v = -1; }
        emit("EVT guide state=guiding proj=" + proj + " kind=" + kind + " m=" + lastM + " exit=" + exit + (v >= 0 ? " kmh=" + v : ""));
    }

    private static void emit(String s) {
        String full = s + " seq=" + EvtLine.next() + " pid=" + android.os.Process.myPid();
        if (sink != null) sink.append(full).append('\n'); else Log.i(TAG, full);
    }


    private static void startBeat() {
        Thread th = new Thread(new Runnable() {
            public void run() {
                try {
                    while (true) {
                        Thread.sleep(BEAT_MS);
                        Trig.tick();
                        synchronized (Guide.class) {
                            long t = Near.now();
                            if (!on || t - lastUpdate >= SILENT_MS) { beat = null; return; }
                            if (t - lastLog >= BEAT_MS) line(t);
                        }
                    }
                } catch (Throwable x) {
                    synchronized (Guide.class) { beat = null; }
                }
            }
        }, "jmk-guide");
        th.setDaemon(true);
        beat = th;
        th.start();
    }


    static synchronized void reset() {
        on = false;
        proj = "";
        kind = "none";
        exit = 0;
        lastM = -1;
        lastLog = 0;
        lastUpdate = 0;
        beat = null;
    }
}

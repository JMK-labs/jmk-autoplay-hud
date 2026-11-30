package com.jmk.hud;

import android.util.Log;

/**
 * jmk-autoplay-hud 0.3.6 (AGPL-3.0, as this package; JMK's own code). What the phone's navigation says is next (the kind of turn and the metres to it), as one plain
 * "EVT guide ..." log line, for the JMK MAP menu's home tile: this add-on's settings service reads the line and writes the small file /data/nemesis/jmk-autoplay-hud/guide
 * (PROCESS-FLOWS 6o). No route text, no road name: only a word from {@link GuideKind}, metres and an exit number. Nothing is sent anywhere.
 *
 * A line is written at once when the turn (kind, exit number, phone) changes, else when the metres moved by 10 or more and a second went by, else every 5 s while the turn
 * stands (the file's time must stay fresh); the 5 s beat goes on for up to 2 minutes without an update from the phone. The end of the guidance writes "state=ended" once.
 * Every call is inside try / catch Throwable: a failure here never touches the display.
 */
final class Guide {
    private static final String TAG = "JMKHUD";
    static final long BEAT_MS = 5000L, SILENT_MS = 120000L, STEP_GAP_MS = 1000L;
    static final int STEP_M = 10;

    private static boolean on;
    private static String proj = "", kind = "none";
    private static int exit, lastM = -1;
    private static long lastLog, lastUpdate;
    private static Thread beat;
    /** tests: lines go here instead of the log (null: the log) */
    static StringBuilder sink;

    private Guide() { }

    /** Android Auto: LeafiaTurn.standard's emitted turn (event, side) and the metres shown */
    static void aa(int event, int side, int meters) {
        aa(event, side, meters, meters);
    }

    /** 0.3.8: the same with the metres as the phone gave them (before the near window): the capture triggers (Trig) look at those */
    static void aa(int event, int side, int meters, int raw) {
        try {
            String k = GuideKind.aa(event, side);
            Trig.update("aa", k, raw, event * 16 + side, -1, event);
            note("aa", k, 0, meters, Near.now());
        } catch (Throwable t) {
            Trig.err("guide", t);
        }
    }

    /** CarPlay: LeafiaCpStandard.facts ({type, side, junction, angle, angle known, state, ...}) and the metres shown */
    static void cp(int[] facts, int meters) {
        cp(facts, meters, meters, -1);
    }

    /** 0.3.8: with the metres as the phone gave them and the maneuver index (-1 none) */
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

    /** 0.3.8: the projection session ended (called before the end of the guidance that goes with it) */
    static void sessionEnd() {
        try {
            Trig.sessionEnd();
        } catch (Throwable t) {
            // never worth a failure
        }
    }

    /** the guidance ended (any source): "state=ended" once, never twice in a row */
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

    /** one update of the turn: true when it wrote a line */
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

    /** the 5 s beat: the same turn again while the phone keeps talking (an update within 2 minutes); it stops when guiding ends or the phone is silent that long */
    private static void startBeat() {
        Thread th = new Thread(new Runnable() {
            public void run() {
                try {
                    while (true) {
                        Thread.sleep(BEAT_MS);
                        Trig.tick();   // 0.3.8: the capture triggers that need time (frozen, stuck-near)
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

    /** tests: forget everything */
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

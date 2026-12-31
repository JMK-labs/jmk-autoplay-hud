package com.jmk.hud;

import android.os.SystemClock;
import android.util.Log;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */













public final class Resub {
    private static final String TAG = "JMKHUD";

    static final String PROP_DELAY_MS = "persist.gen5w.hud.resub.ms";
    static final int DELAY_MIN = 2000, DELAY_MAX = 15000;
    private static int gen;
    private static int doneGen = -1;
    private static volatile boolean waiting;
    private static volatile boolean seenActive;
    private static long at;
    private static int waitGen;

    private Resub() { }


    public static void session() {
        try {
            synchronized (Resub.class) {
                gen++;
                waiting = false;
                seenActive = false;
            }
        } catch (Throwable t) {

        }
    }


    public static void identified() {
        try {
            int g;
            synchronized (Resub.class) {
                if (doneGen == gen) return;
                doneGen = gen;
                g = gen;
            }
            Thread t = new Thread(new Run(g), "jmk-resub");
            t.setDaemon(true);
            t.start();
        } catch (Throwable t) {

        }
    }

    static boolean isSeenActive() { return seenActive; }





    public static void iapIn(byte[] b, int len) {
        try {
            if (b == null || len < 6) return;
            if (!waiting && seenActive) return;
            if (len > b.length) len = b.length;
            boolean sawAny = false;
            for (int i = 0; i + 6 <= len; i++) {
                if (b[i] == 0x40 && b[i + 1] == 0x40 && b[i + 4] == 0x52 && b[i + 5] >= 0 && b[i + 5] <= 3) {
                    sawAny = true;
                    if (b[i + 5] == 2) {
                        seenActive = true;
                        if (!waiting) break;
                    }
                }
            }
            if (sawAny && waiting) first();
        } catch (Throwable t) {

        }
    }


    static void first() {
        try {
            long ms;
            int g;
            synchronized (Resub.class) {
                if (!waiting) return;
                waiting = false;
                ms = SystemClock.elapsedRealtime() - at;
                g = waitGen;
            }
            Log.i(TAG, "EVT cp-resub-first gen=" + g + " ms=" + ms + " seq=" + Evt.nextSeq() + " pid=" + android.os.Process.myPid());
        } catch (Throwable t) {

        }
    }


    static String restart(int g) {
        return restartWhy(g, "restart", "handover");
    }

    static String restartWhy(int g, String why, String trig) {
        String res;
        try {
            Object owner = Stock.leafiaOwner();
            if (owner == null) {
                res = "none";
            } else {
                long t0 = SystemClock.elapsedRealtime();
                Stock.restartRoute(owner);
                synchronized (Resub.class) {
                    if (g == gen) {
                        waitGen = g;
                        at = t0;
                        waiting = true;
                    }
                }
                res = "ok";
            }
        } catch (Throwable t) {
            res = "err";
        }
        if ("ok".equals(res)) trace(trig);
        try {
            Log.i(TAG, "EVT cp-resub why=" + why + " gen=" + g + " res=" + res + " seq=" + Evt.nextSeq() + " pid=" + android.os.Process.myPid());
        } catch (Throwable t) {

        }
        return res;
    }

    static int parseDelayMs(String s) {
        if (s == null || s.length() == 0) return 0;
        try {
            int v = Integer.parseInt(s.trim());
            return (v >= DELAY_MIN && v <= DELAY_MAX) ? v : 0;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static int delayMs() {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Object v = sp.getMethod("get", String.class, String.class).invoke(null, PROP_DELAY_MS, "");
            return parseDelayMs(v == null ? "" : String.valueOf(v));
        } catch (Throwable t) {
            return 0;
        }
    }
















    static final long TRACE_CAP_MS = 600000L;
    static final int TRACE_LINES = 40;
    static final long TRACE_WINDOW_MS = 600000L;
    static final int ST_MAX = 8;

    static long clock = -1L;
    private static boolean tOpen;
    private static String tTrig;
    private static int tGen;
    private static long tAt = Long.MIN_VALUE;
    private static long tRg, tMan, tCur;
    private static int tN, tStN, lastSt = -1, real;
    private static final StringBuilder T_ST = new StringBuilder();
    private static long linesAt = Long.MIN_VALUE;
    private static int lines;

    static String fwTok;

    static String traceLast;

    private static long tnow() {
        return clock >= 0 ? clock : SystemClock.elapsedRealtime();
    }


    public static void trace(String trig) {
        try {
            if (RawLanes.rgOff()) return;
            synchronized (Resub.class) {
                long t = tnow();
                if (tOpen) close("next", t);
                tOpen = true;
                tTrig = trig;
                tGen = gen;
                tAt = t;
                tRg = -1;
                tMan = -1;
                tCur = -1;
                tN = 0;
                tStN = 0;
                T_ST.setLength(0);
                line("EVT cp-rg start trig=" + trig + " gen=" + gen + " fw=" + fw(), t);
            }
        } catch (Throwable t) {

        }
    }


    public static void traceRoute(int state, int curIdx) {
        try {
            if (state == 1 || state == 3 || state == 4 || state == 5 || state == 6) seenActive = true;
            if (RawLanes.rgOff()) return;
            synchronized (Resub.class) {
                if (state != Integer.MIN_VALUE) lastSt = state;
                if (lastSt == 1 && curIdx >= 0) real++;
                if (!tOpen) return;
                long t = tnow();
                if (t - tAt > TRACE_CAP_MS || t - tAt < 0) {
                    close("cap", t);
                    return;
                }
                tN++;
                if (tRg < 0) tRg = t - tAt;
                if (state != Integer.MIN_VALUE && tStN < ST_MAX && (T_ST.length() == 0 || state != lastAdded)) {
                    if (T_ST.length() > 0) T_ST.append('>');
                    T_ST.append(state);
                    lastAdded = state;
                    tStN++;
                }
                if (lastSt == 1 && curIdx >= 0) {
                    tCur = t - tAt;
                    close("cur", t);
                }
            }
        } catch (Throwable t) {

        }
    }

    private static int lastAdded = -1;


    public static void traceManeuver() {
        try {
            if (RawLanes.rgOff()) return;
            synchronized (Resub.class) {
                if (tOpen && tMan < 0) tMan = tnow() - tAt;
            }
        } catch (Throwable t) {

        }
    }


    public static void traceEnd(String why) {
        try {
            if (RawLanes.rgOff()) return;
            synchronized (Resub.class) {
                long t = tnow();
                line("EVT cp-rg end why=" + why + " st=" + (lastSt >= 0 ? String.valueOf(lastSt) : "-") + " real=" + real + " trig=" + (tTrig != null ? tTrig : "-")
                        + " ms=" + (tAt != Long.MIN_VALUE && t - tAt >= 0 ? String.valueOf(t - tAt) : "-"), t);
                if (tOpen) close("end", t);
                real = 0;
                lastSt = -1;
            }
        } catch (Throwable t) {

        }
    }

    private static void close(String why, long t) {
        tOpen = false;
        line("EVT cp-rg first trig=" + tTrig + " rg=" + ms(tRg) + " man=" + ms(tMan) + " cur=" + ms(tCur) + " st=" + (T_ST.length() > 0 ? T_ST.toString() : "-")
                + " n=" + tN + " why=" + why, t);
    }

    private static String ms(long v) {
        return v >= 0 ? String.valueOf(v) : "-";
    }

    private static void line(String l, long t) {
        try {
            if (linesAt == Long.MIN_VALUE || t - linesAt < 0 || t - linesAt >= TRACE_WINDOW_MS) {
                linesAt = t;
                lines = 0;
            }
            if (++lines > TRACE_LINES) return;
            l = l + " seq=" + Evt.nextSeq() + " pid=" + android.os.Process.myPid();
            traceLast = l;
            Log.i(TAG, l);
        } catch (Throwable x) {

        }
    }


    static String fw() {
        String f = fwTok;
        if (f != null) return f;
        f = "-";
        try {
            Object v = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class).invoke(null, "ro.build.product", "");
            f = fwWord(v == null ? "" : String.valueOf(v));
        } catch (Throwable t) {
            f = "-";
        }
        fwTok = f;
        return f;
    }

    static String fwWord(String p) {
        if (p == null) return "-";
        String[] w = p.split("\\.");
        for (int i = 0; i < w.length; i++) {
            if (w[i].length() == 4 && w[i].charAt(0) == 'V' && Character.isDigit(w[i].charAt(1)) && Character.isDigit(w[i].charAt(2)) && Character.isDigit(w[i].charAt(3))) return w[i];
        }
        return "-";
    }


    static synchronized void traceForget() {
        tOpen = false;
        tTrig = null;
        tAt = Long.MIN_VALUE;
        lastSt = -1;
        lastAdded = -1;
        real = 0;
        lines = 0;
        linesAt = Long.MIN_VALUE;
        traceLast = null;
    }

    private static final class Run implements Runnable {
        private final int g;

        Run(int g) { this.g = g; }

        public void run() {
            try {
                String res = restart(g);
                int delay = "ok".equals(res) ? delayMs() : 0;
                if (delay >= DELAY_MIN) {
                    Thread.sleep(delay);
                    synchronized (Resub.class) {
                        if (g != gen || seenActive) return;
                    }
                    restartWhy(g, "delay", "delay");
                }
            } catch (Throwable t) {

            }
        }
    }
}

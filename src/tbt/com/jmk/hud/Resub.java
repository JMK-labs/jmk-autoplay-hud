package com.jmk.hud;

import android.os.SystemClock;
import android.util.Log;

/**
 * jmk-autoplay-hud 0.3.4 (AGPL-3.0, as this package; JMK's own code). The CarPlay route guidance is subscribed again once per connection of a wireless
 * CarPlay client, when the stock says the iAP2 session of the CarPlay channel has started.
 *
 * The event is the stock's own: HKMC_DiPO's Bridge.dipoDropNoti(0) on a wireless CarPlay-channel session (Leafia posts its CpIapResume there; the hook
 * is the line after that post, so a USB or non-wireless session never gets here). {@link #session()} counts the generations (Bridge.onCpClientConnected);
 * {@link #identified()} runs the restart once per generation, on a thread of its own, through the stock's own method of the owner
 * (com.daudio.app.dipo.e.u.leafiaOwner.leafiaRestartRouteGuidance: stop RouteGuidanceComponent0, 200 ms, start again), which is the same call the
 * session-end restart makes (Evt.restart). No wait of ours.
 *
 * Counting: EVT cp-resub why=restart gen= res=ok|none|err, and when the first route-guidance message (id 0x5200..0x5203) comes after it,
 * EVT cp-resub-first gen= ms= (the time from the restart): the field tells whether a wait would ever be needed.
 * Every call is inside try / catch Throwable: a failure here never touches the connection.
 */
public final class Resub {
    private static final String TAG = "JMKHUD";
    /** 26 B <= KitKat 31 B; optional delayed 2nd resub (ms, 2000..15000; 0/empty = OFF; GitHub #74). */
    static final String PROP_DELAY_MS = "persist.gen5w.hud.resub.ms";
    static final int DELAY_MIN = 2000, DELAY_MAX = 15000;
    private static int gen;
    private static int doneGen = -1;
    private static volatile boolean waiting;
    private static volatile boolean seenActive;
    private static long at;
    private static int waitGen;

    private Resub() { }

    /** A new connection of the CarPlay client (Bridge.onCpClientConnected). */
    public static void session() {
        try {
            synchronized (Resub.class) {
                gen++;
                waiting = false;
                seenActive = false;
            }
        } catch (Throwable t) {
            // never worth a failure
        }
    }

    /** The stock's iAP2 session of the wireless CarPlay channel started (noti 0): subscribe the route guidance again, once per generation. */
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
            // never worth a failure
        }
    }

    static boolean isSeenActive() { return seenActive; }

    /**
     * Bytes of the iAP2 relay on their way from the phone to the car's iAP2 service (the same three hand-overs as Evt.iapIn): while a restart waits for its first
     * route-guidance message (id 0x5200..0x5203; each message starts with 0x40 0x40, a length and the id), one line with the time since the restart. Nothing is kept of the bytes.
     */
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
            // never worth a failure
        }
    }

    /** The first route-guidance message after the restart: one line with the time since the restart. */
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
            // never worth a failure
        }
    }

    /** The restart of generation g; res: ok (the stock method ran), none (the owner is not there yet), err (the call threw). */
    static String restart(int g) {
        return restartWhy(g, "restart", "handover");
    }

    static String restartWhy(int g, String why, String trig) {
        String res;
        try {
            Object owner = Stock.leafiaOwner();   // 6t F2: e/u.leafiaOwner read directly (was Class.forName of the obfuscated class name)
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
            // never worth a failure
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

    // ------------------------------------------------------------------------------------------------ the route guidance trace (log only, nothing decided by it)
    /*
     * 0.7.1 late (the 0.7.0 counts "cp real=0" and "resub first=ge5000" were read as "mostly no CarPlay guidance used" (a hypothesis)): what came after a restart of the
     * route guidance, so the next field data settles it. A window opens at a restart: trig=handover (this class: the wireless connection's own restart), source-change
     * (Evt.restart: the stock restart after a source change), resub (Evt.end why=restart: the restart the local JMK service asked for). Each route guidance update (0x5201,
     * RawLanes.cur) and maneuver update (0x5202) is noted while it is open; it closes at the first update in route state 1 with a current maneuver (why=cur), at the end of
     * the guidance (why=end), at the next restart (why=next) or, read at the next update, after TRACE_CAP_MS (why=cap). At each counted end of a CarPlay guidance (Evt.end) one
     * line says why and how many real updates (route state 1 with a current maneuver) came since the end before. Numbers and fixed words only; at most TRACE_LINES lines in
     * TRACE_WINDOW_MS. No thread, no timer, no Binder: called on the callers' threads, every entry in try / catch Throwable.
     *   EVT cp-rg start trig=<handover|resub|source-change> gen=<n> fw=<V0nn|-> seq= pid=
     *   EVT cp-rg first trig= rg=<ms|-> man=<ms|-> cur=<ms|-> st=<states seen in order, e.g. 0>3>1|-> n=<0x5201 updates> why=<cur|end|next|cap> seq= pid=
     *   EVT cp-rg end why=<the tbt-end reason> st=<last route state|-> real=<n> trig=<last restart|-> ms=<since that restart|-> seq= pid=
     * fw: the version word (V039, V040, ...) of ro.build.product, the firmware the car runs (the iAP2 code family is the port report's fam=, joined on the server).
 * Kill switch: persist.gen5w.hud.rgtrace.off = 1 (server flag hud_rgtrace=0; absent = on) -> every trace entry returns at once (RawLanes.rgOff, read at most every 3 s).
     */
    static final long TRACE_CAP_MS = 600000L;
    static final int TRACE_LINES = 40;
    static final long TRACE_WINDOW_MS = 600000L;
    static final int ST_MAX = 8;
    /** tests: the time in ms (-1: SystemClock) */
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
    /** the firmware version word (null: not read yet) */
    static String fwTok;
    /** the last trace line (the JVM tests read it) */
    static String traceLast;

    private static long tnow() {
        return clock >= 0 ? clock : SystemClock.elapsedRealtime();
    }

    /** a restart of the route guidance ran: a new window (an open one closes with why=next) */
    public static void trace(String trig) {
        try {
            if (RawLanes.rgOff()) return;   // 0.7.1 late: the kill switch hud_rgtrace=0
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
            // a log line only
        }
    }

    /** RawLanes.cur, a route guidance update (0x5201): its state (item 1, Integer.MIN_VALUE: not carried) and current maneuver (item 13, -1: not carried) */
    public static void traceRoute(int state, int curIdx) {
        try {
            if (state == 1 || state == 3 || state == 4 || state == 5 || state == 6) seenActive = true;
            if (RawLanes.rgOff()) return;   // 0.7.1 late: the kill switch hud_rgtrace=0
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
            // a log line only
        }
    }

    private static int lastAdded = -1;

    /** RawLanes.cur, a maneuver update (0x5202) */
    public static void traceManeuver() {
        try {
            if (RawLanes.rgOff()) return;   // 0.7.1 late: the kill switch hud_rgtrace=0
            synchronized (Resub.class) {
                if (tOpen && tMan < 0) tMan = tnow() - tAt;
            }
        } catch (Throwable t) {
            // a log line only
        }
    }

    /** Evt.end (counted, CarPlay): why the guidance ended, the last route state, the real updates since the end before */
    public static void traceEnd(String why) {
        try {
            if (RawLanes.rgOff()) return;   // 0.7.1 late: the kill switch hud_rgtrace=0
            synchronized (Resub.class) {
                long t = tnow();
                line("EVT cp-rg end why=" + why + " st=" + (lastSt >= 0 ? String.valueOf(lastSt) : "-") + " real=" + real + " trig=" + (tTrig != null ? tTrig : "-")
                        + " ms=" + (tAt != Long.MIN_VALUE && t - tAt >= 0 ? String.valueOf(t - tAt) : "-"), t);
                if (tOpen) close("end", t);
                real = 0;
                lastSt = -1;
            }
        } catch (Throwable t) {
            // a log line only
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
            // a log line only
        }
    }

    /** the version word V<3 digits> of ro.build.product (NQ5.KOR.0000.V040.001.261103 -> V040), read once; "-" when there is none */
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

    /** tests: forget the trace */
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
                // never worth a failure
            }
        }
    }
}

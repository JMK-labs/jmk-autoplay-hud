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
    private static int gen;
    private static int doneGen = -1;
    private static volatile boolean waiting;
    private static long at;
    private static int waitGen;

    private Resub() { }

    /** A new connection of the CarPlay client (Bridge.onCpClientConnected). */
    public static void session() {
        try {
            synchronized (Resub.class) {
                gen++;
                waiting = false;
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

    /**
     * Bytes of the iAP2 relay on their way from the phone to the car's iAP2 service (the same three hand-overs as Evt.iapIn): while a restart waits for its first
     * route-guidance message (id 0x5200..0x5203; each message starts with 0x40 0x40, a length and the id), one line with the time since the restart. Nothing is kept of the bytes.
     */
    public static void iapIn(byte[] b, int len) {
        try {
            if (!waiting || b == null || len < 6) return;
            if (len > b.length) len = b.length;
            for (int i = 0; i + 6 <= len; i++) {
                if (b[i] == 0x40 && b[i + 1] == 0x40 && b[i + 4] == 0x52 && b[i + 5] >= 0 && b[i + 5] <= 3) {
                    first();
                    return;
                }
            }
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
        String res;
        try {
            Object owner = Class.forName("com.daudio.app.dipo.e.u").getField("leafiaOwner").get(null);
            if (owner == null) {
                res = "none";
            } else {
                long t0 = SystemClock.elapsedRealtime();
                owner.getClass().getMethod("leafiaRestartRouteGuidance").invoke(owner);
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
        try {
            Log.i(TAG, "EVT cp-resub why=restart gen=" + g + " res=" + res + " seq=" + Evt.nextSeq() + " pid=" + android.os.Process.myPid());
        } catch (Throwable t) {
            // never worth a failure
        }
        return res;
    }

    private static final class Run implements Runnable {
        private final int g;

        Run(int g) { this.g = g; }

        public void run() {
            try {
                restart(g);
            } catch (Throwable t) {
                // never worth a failure
            }
        }
    }
}

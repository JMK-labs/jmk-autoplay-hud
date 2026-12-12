package com.jmk.hud;

import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;

import jmkhud.link.Clock;
import jmkhud.link.HookClient;
import jmkhud.link.android.LocalSockets;

/**
 * jmk-autoplay-hud (AGPL-3.0, as this package; JMK's own code). HUD DiPO bridge: at the point where Leafia starts the car hotspot it
 * asks a local JMK service (`jmk.core`) first and skips its own start when the service answers that it should (the hotspot is already
 * on or being started, or the car's settings keep it off).
 *
 * 0.3.22 ({@link #openThen}): the bridge also waits for the service before it tells the iPhone to start (BT_ATTACHED): the question carries wait=up and the answer open=1|0. open=1 (the
 * hotspot is up, or the service waited up to its limit and says to go on), no open field, no answer, a refusal, an open gate: the session goes on as it did. open=0: the session
 * is rolled back and nothing is sent to the phone. The waiting happens on a thread of its own: neither the Bluetooth callback nor the bridge's handler thread (which also runs the
 * session's clean-up and time limits) is held; the session's runnable is posted to that handler when the answer is in, and the session's own check (allowQueued) judges it again.
 */
public final class Callout {
    private static final String TAG = "JMKHUD";
    private static final String NAME = "jmk.core";
    private static final String ROLE = "hud-dipo";
    private static final String VER = "0.2.1";
    private static final int WAIT_MS = 300;

    private static final java.util.concurrent.atomic.AtomicInteger FLIGHT = new java.util.concurrent.atomic.AtomicInteger();

    /** the service's own limit for the wait (ms; agreed 2026-12-06) */
    static final int OPEN_WAIT_MS = 8000;
    /**
     * The time the question may take here. The client names the deadline (dl=) 20 ms under it, so the service's own limit (8000) ends the wait well before the deadline and the
     * answer's way back and a slow start are inside the budget (0.3.22: was 8320, the deadline 8300 left no time for a late answer).
     */
    static final int OPEN_ASK_MS = OPEN_WAIT_MS + 900;

    /** the question of {@link #openThen}: 1 = open, 0 = do not open, -1 = not known (as today: open); tests put their own */
    interface Opener {
        int ask(int budgetMs);
    }

    static Opener opener = new Opener() {
        public int ask(int budgetMs) {
            try {
                java.util.Map<String, String> f = new java.util.LinkedHashMap<String, String>();
                f.put("reason", jmkhud.link.Lex.get(jmkhud.link.Lex.BRIDGE_SPP));
                f.put("caller", ROLE);
                f.put("wait", "up");
                HookClient.Reply r = client().ask(jmkhud.link.Lex.get(jmkhud.link.Lex.HOTSPOT_ON), f, budgetMs);
                if (r == null || r.frame == null) {
                    Log.i(TAG, "Hotspot open: via=service how=" + (r == null ? "none" : r.how) + " ms=" + (r == null ? 0 : r.ms) + " open=-");
                    return -1;
                }
                String o = r.frame.get("open");
                Log.i(TAG, "Hotspot open: via=service how=" + r.how + " ms=" + r.ms + " open=" + (o == null ? "-" : o));
                return "0".equals(o) ? 0 : "1".equals(o) ? 1 : -1;
            } catch (Throwable t) {
                return -1;
            }
        }
    };
    /** tests run the waiting step in the caller's thread */
    static boolean inline;
    /** tests: what the bridge's classes would answer is read from their own stubs; the generation of the newest session start */
    private static final java.util.concurrent.atomic.AtomicInteger GEN = new java.util.concurrent.atomic.AtomicInteger();

    private Callout() { }

    /**
     * The bridge's session start (the SPP-up site of Bridge): in place of handler.post(session). Returns at once (it never blocks the caller): a thread of its own asks the service
     * with wait=up and, when it is not "do not open", posts the session to the handler. Leafia's own rule that the car's own access point needs no call-out (dipoOwn) comes first.
     * Each start has a number; when the answer is in, only the newest start may post or roll back (an earlier one, from a link that went down and up again, only ends). Anything that goes
     * wrong here posts the session as it was.
     */
    public static void openThen(final Handler h, final Runnable session, final String addr) {
        final int gen = GEN.incrementAndGet();
        try {
            if (own()) { post(h, session); return; }
            Runnable w = new Runnable() {
                public void run() {
                    try {
                        int open = opener.ask(OPEN_ASK_MS);
                        if (gen != GEN.get()) {
                            Log.i(TAG, "Hotspot open: a newer session start took over while it waited, nothing is sent");
                            return;
                        }
                        if (open == 0) {
                            rollback(addr);
                            Log.i(TAG, "Hotspot open: the service said not to open: the session is rolled back, nothing is sent");
                            return;
                        }
                        int st = state(addr);
                        if (st == 0) {
                            Log.i(TAG, "Hotspot open: the session ended while it waited, nothing is sent");
                            return;
                        }
                        if (st == 2) {
                            rollback(addr);
                            Log.i(TAG, "Hotspot open: the phone or the car took another path while it waited, the session is rolled back, nothing is sent");
                            return;
                        }
                        if (tokenChanged(session)) {
                            // the projection queue was reset while it waited (connect, stop, finalize): the session's runnable would be refused. The flag goes back and the link-up is judged afresh.
                            rollback(addr);
                            Log.i(TAG, "Hotspot open: the projection queue changed while it waited, the link-up is judged again");
                            post(h, new Runnable() { public void run() { again(addr); } });
                            return;
                        }
                    } catch (Throwable t) {
                        if (gen != GEN.get()) return;
                    }
                    post(h, session);
                }
            };
            if (inline) { w.run(); return; }
            Thread t = new Thread(w, "jmk-open");
            t.setDaemon(true);
            t.start();
        } catch (Throwable t) {
            post(h, session);
        }
    }

    /** 0.6.4: a post that cannot be made (no handler, a handler whose looper quit) is logged and never thrown into the bridge's thread or ours */
    static void post(Handler h, Runnable r) {
        try {
            h.post(r);
        } catch (Throwable t) {
            try { Log.w(TAG, "Hotspot open: the session could not be posted: " + t); } catch (Throwable x) { /* nothing */ }
        }
    }

    /** Leafia's own check: the car's own access point (DiPO) is the one in use, no hotspot start is asked of anybody */
    private static boolean own() {
        try {
            Class<?> c = Class.forName("com.leafia.kr.usbexisting.LeafiaExistingAp");
            return ((Boolean) c.getMethod("dipoOwn").invoke(null)).booleanValue();
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean flag(Class<?> c, String name) {
        try {
            java.lang.reflect.Field f = c.getDeclaredField(name);
            f.setAccessible(true);
            return f.getBoolean(null);
        } catch (Throwable t) {
            return false;   // a flag that cannot be read blocks nothing
        }
    }

    /** 0 = this session is gone (the flag is down or another address); 1 = it is still ours; 2 = still ours, but USB or a CarPlay client / wireless link took over while it waited */
    private static int state(String addr) {
        try {
            Class<?> c = Class.forName("com.ev6.cpwl.Bridge");
            java.lang.reflect.Field fs = c.getDeclaredField("sSession"), fa = c.getDeclaredField("sAddr");
            fs.setAccessible(true);
            fa.setAccessible(true);
            if (!(fs.getBoolean(null) && addr != null && addr.equals(fa.get(null)))) return 0;
            return flag(c, "sUsb") || flag(c, "sCpClient") || flag(c, "sCpWireless") ? 2 : 1;
        } catch (Throwable t) {
            return 1;   // not readable: leave the decision to the session's own check
        }
    }

    /** the projection queue's token now differs from the one the session's runnable took when it was made */
    private static boolean tokenChanged(Runnable session) {
        try {
            java.lang.reflect.Field f = session.getClass().getDeclaredField("leafiaQueueToken");
            f.setAccessible(true);
            Object mine = f.get(session);
            // the bridge's projection manager class (its name is split: the public-tree word gate)
            Object now = Class.forName("com.ev6.cpwl.LeafiaProjection" + "Own" + "er").getMethod("queueToken").invoke(null);
            return mine != now;
        } catch (Throwable t) {
            return false;   // not readable: the session's own check (allowQueued) decides
        }
    }

    /** the link-up of the same phone, judged again (the bridge's own entry; the flag is down, the hook asks the service afresh) */
    private static void again(String addr) {
        try {
            java.lang.reflect.Method m = Class.forName("com.ev6.cpwl.Bridge").getDeclaredMethod("onSppUp", String.class);
            m.setAccessible(true);
            m.invoke(null, addr);
        } catch (Throwable t) {
            Log.i(TAG, "Hotspot open: the link-up could not be judged again (" + t.getClass().getSimpleName() + ")");
        }
    }

    /** the session flag goes back (only while it is still this session's: the same address), so the phone's next try starts a session again */
    private static void rollback(String addr) {
        try {
            Class<?> c = Class.forName("com.ev6.cpwl.Bridge");
            java.lang.reflect.Field fs = c.getDeclaredField("sSession"), fa = c.getDeclaredField("sAddr");
            fs.setAccessible(true);
            fa.setAccessible(true);
            if (addr != null && addr.equals(fa.get(null))) fs.setBoolean(null, false);
        } catch (Throwable t) {
            // the flag stays: the next phone event is ignored until the session ends as it would have
        }
    }

    /** True while a hotspot question is in flight in this process (the client's helper thread is shared with the other questions). */
    public static boolean busy() { return FLIGHT.get() > 0; }

    /** the local service's status file (world-readable): its line "own.start=<0|1>" says what the hook does when no answer comes (0 = leave Leafia's own start out, 1 = as before) */
    static String statusPath = "/data/local/tmp/jmk-autoplay/status";
    static final String OWN_START = "own.start=";

    /** the own.start value of the status file: 0 or 1; 1 when there is no file, no such line or another value (an older service: as before) */
    static int ownStart() {
        java.io.BufferedReader r = null;
        try {
            r = new java.io.BufferedReader(new java.io.FileReader(statusPath));
            for (String l; (l = r.readLine()) != null; ) if (l.startsWith(OWN_START)) return "0".equals(l.substring(OWN_START.length()).trim()) ? 0 : 1;
        } catch (Throwable t) {
            // no file: as before
        } finally {
            try { if (r != null) r.close(); } catch (Throwable t) { /* nothing */ }
        }
        return 1;
    }

    /**
     * What the hook does with an answer: 1 = leave Leafia's own start out, 2 = no answer in time (the bridge's own freshness check decides), 0 = start as before.
     * 0.6.4: with no answer at all, the service's last word in its status file decides: own.start=0 = 1 (left out); 1, no line, no file = as before. An answer is followed as before.
     */
    static int decide(boolean hold, boolean answered, String how, int ownStart) {
        if (hold) return 1;
        if (!answered && ownStart == 0) return 1;
        return "timeout".equals(how) ? 2 : 0;
    }

    public static int ask() {
        FLIGHT.incrementAndGet();
        try {
            HookClient.Answer a = client().hotspotOn(WAIT_MS);
            int own = a.answered || a.hold ? 1 : ownStart();
            int d = decide(a.hold, a.answered, a.how, own);
            if (!a.answered && !a.hold) Log.i(TAG, "Hotspot call: no answer (how=" + a.how + "), status " + OWN_START + own + (d == 1 ? ": own start left out" : ": own start as before"));
            return d;
        } catch (Throwable t) {
            return 0;
        } finally {
            FLIGHT.decrementAndGet();
        }
    }

    private static HookClient client() {
        return HookClient.get(LocalSockets.connector(NAME), new Clock() {
            public long el() { return SystemClock.elapsedRealtime(); }
        }, new jmkhud.link.Log() {
            public void line(String s) { Log.i(TAG, s); }
        }, ROLE, VER);
    }
}

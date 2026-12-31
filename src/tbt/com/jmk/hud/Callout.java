package com.jmk.hud;

import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;

import jmkhud.link.Clock;
import jmkhud.link.HookClient;
import jmkhud.link.android.LocalSockets;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */









public final class Callout {
    private static final String TAG = "JMKHUD";
    private static final String NAME = "jmk.core";
    private static final String ROLE = "hud-dipo";
    private static final String VER = "0.2.1";
    private static final int WAIT_MS = 300;

    private static final java.util.concurrent.atomic.AtomicInteger FLIGHT = new java.util.concurrent.atomic.AtomicInteger();


    static final int OPEN_WAIT_MS = 8000;




    static final int OPEN_ASK_MS = OPEN_WAIT_MS + 900;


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

    static boolean inline;

    private static final java.util.concurrent.atomic.AtomicInteger GEN = new java.util.concurrent.atomic.AtomicInteger();

    private Callout() { }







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


    static void post(Handler h, Runnable r) {
        try {
            h.post(r);
        } catch (Throwable t) {
            try { Log.w(TAG, "Hotspot open: the session could not be posted: " + t); } catch (Throwable x) {  }
        }
    }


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
            return false;
        }
    }


    private static int state(String addr) {
        try {
            Class<?> c = Class.forName("com.ev6.cpwl.Bridge");
            java.lang.reflect.Field fs = c.getDeclaredField("sSession"), fa = c.getDeclaredField("sAddr");
            fs.setAccessible(true);
            fa.setAccessible(true);
            if (!(fs.getBoolean(null) && addr != null && addr.equals(fa.get(null)))) return 0;
            return flag(c, "sUsb") || flag(c, "sCpClient") || flag(c, "sCpWireless") ? 2 : 1;
        } catch (Throwable t) {
            return 1;
        }
    }


    private static boolean tokenChanged(Runnable session) {
        try {
            java.lang.reflect.Field f = session.getClass().getDeclaredField("leafiaQueueToken");
            f.setAccessible(true);
            Object mine = f.get(session);

            Object now = Class.forName("com.ev6.cpwl.LeafiaProjection" + "Own" + "er").getMethod("queueToken").invoke(null);
            return mine != now;
        } catch (Throwable t) {
            return false;
        }
    }


    private static void again(String addr) {
        try {
            java.lang.reflect.Method m = Class.forName("com.ev6.cpwl.Bridge").getDeclaredMethod("onSppUp", String.class);
            m.setAccessible(true);
            m.invoke(null, addr);
        } catch (Throwable t) {
            Log.i(TAG, "Hotspot open: the link-up could not be judged again (" + t.getClass().getSimpleName() + ")");
        }
    }


    private static void rollback(String addr) {
        try {
            Class<?> c = Class.forName("com.ev6.cpwl.Bridge");
            java.lang.reflect.Field fs = c.getDeclaredField("sSession"), fa = c.getDeclaredField("sAddr");
            fs.setAccessible(true);
            fa.setAccessible(true);
            if (addr != null && addr.equals(fa.get(null))) fs.setBoolean(null, false);
        } catch (Throwable t) {

        }
    }


    public static boolean busy() { return FLIGHT.get() > 0; }


    static String statusPath = "/data/local/tmp/jmk-autoplay/status";
    static final String OWN_START = "own.start=";


    static int ownStart() {
        java.io.BufferedReader r = null;
        try {
            r = new java.io.BufferedReader(new java.io.FileReader(statusPath));
            for (String l; (l = r.readLine()) != null; ) if (l.startsWith(OWN_START)) return "0".equals(l.substring(OWN_START.length()).trim()) ? 0 : 1;
        } catch (Throwable t) {

        } finally {
            try { if (r != null) r.close(); } catch (Throwable t) {  }
        }
        return 1;
    }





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

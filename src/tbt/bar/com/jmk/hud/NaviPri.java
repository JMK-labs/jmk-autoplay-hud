package com.jmk.hud;

import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud (AGPL-3.0, JMK clean-room): navi_pri in HKMC_Navi_ExSL — which guidance the cluster / HUD shows while the stock
 * navigation and a phone (Android Auto / CarPlay) both guide. PROCESS-FLOWS 6y.
 *
 * One owner of the decision: this class, in the stock navigation's own process.
 *   stock wins  =  persist.gen5w.hud.pri.stock == "1"  (written only by the HUD settings service: server flag navi_pri=1 AND the menu's navi_pri=stock)
 *                  AND the stock navigation has a route (the last route event of this process: 0x835 with arg 1, or 0x838; 0x835 with any other arg = none)
 *   b/i.leafiaProjectionRoute() (the "a phone guides, keep the stock frames off the cluster" answer the patch already uses everywhere) is
 *   cV() || cT() as before, and while the stock wins it answers false: the stock navigation draws its own frames again.
 *   The decision is published as ONE value for the phone processes (GPM, DiPO bridge; they only read it, PhoneGate.naviStock):
 *     the file {@link #FILE}, one line "stock <elapsedRealtime ms> b<boot second>" (PhoneGate.naviLine; the boot second tells a line of an earlier boot
 *     apart, 0.7.1 fix 5). No thread of ours: the two hook calls the navigation already makes
 *     (postMessage's route events, leafiaProjectionRoute) write it inline, at most once per {@link #REFRESH_MS} over all threads (tmp file, readable by
 *     every uid, rename; no loop, no retry), and delete it once on the edge where the stock stops winning. A reader takes it as "phone" when it is
 *     missing, malformed or older than 8 s: no hook call for 8 s (the phone does not guide, or the navigation died) = today's behaviour.
 *     hud_ev (6z.6): beside it {@link #WHO_FILE}, "stock <pid> <start> <boot id>", written ONCE when the stock begins to win and removed with the line: the readers ask
 *     whether that process lives. The line and its refresh stay for this version, for a reader without that code; they go with the next one.
 *
 * 0.7.1 (the setting "1순위 폰 · 2순위 없음", PROCESS-FLOWS 6y.2): persist.gen5w.hud.stock.off == "1" (written only by the HUD settings service: server flag
 *   hud_stockoff=1 AND the menu's stock_on=0) hides the stock navigation's guidance always: while the stock navigation has a route,
 *   leafiaProjectionRoute answers true even when no phone guides (its false exits come here too), so the stock frames held back while a phone guides are
 *   held back now as well; without a route the stock idle frames (compass, road) go out as today. It also beats pri.stock: the stock never wins, no value is published.
 *   It is taken when a route begins (review M-b): set mid-route it waits for the next route (a guidance frame already shown is never frozen); cleared
 *   mid-route, the stock guidance comes back at once (the restore's falling edge). Not taken while the stock guidance is what the cluster shows (a re-route
 *   right after it was set, fix F3). When a latched route ends, a phone guiding or not, the restore forgets its frames (review M-a, F2).
 *
 * Nothing set (the default, the server flags off): {@link #route(boolean)} returns its argument, no file written = today's behaviour.
 * Nothing here ever throws into stock code; every Throwable gives today's answer.
 */
public final class NaviPri {
    private static final String TAG = "JMKHUD";

    /** "1" = the user prefers the stock navigation (27 B, the settings service is its only writer). */
    public static final String PROP_STOCK = "persist.gen5w.hud.pri.stock";
    /** "1" = the stock navigation's guidance is never shown (27 B, the settings service is its only writer; 6y.2). */
    public static final String PROP_STOCK_OFF = "persist.gen5w.hud.stock.off";
    public static final String FILE_NAME = "jmk-navi-pri";
    /** The one published value (the navigation's own files folder; the phone processes read it). Same path as PhoneGate.NAVI_FILE. */
    public static final String FILE = "/data/data/com.mnsoft.navi/files/" + FILE_NAME;
    /** 6z.6: who says it (same path as PhoneGate.NAVI_WHO) */
    public static final String WHO_FILE = FILE + ".who";
    /** NativeCall.postMessage what: the route exists state (arg 1 = a route, else none); stock sticky Route_Guide_Status 1 / 0. */
    public static final int EV_ROUTE_EXIST = 0x835;
    /** NativeCall.postMessage what: a route selected on the stock navigation (stock sticky Route_Guide_Status 3). */
    public static final int EV_ROUTE_SELECT = 0x838;
    /** At most one write per this many ms while the stock wins (the readers' limit is 8 s). */
    public static final long REFRESH_MS = 2500L;
    public static final long PROP_CACHE_MS = 1000L;

    interface Env {
        String getProp(String key);

        long nowMs();

        /** this boot's start in wall-clock seconds: (currentTimeMillis - elapsedRealtime) / 1000 (the same rule as PhoneGate.Env.bootSec) */
        long bootSec();

        /** the line into {@link #FILE}, atomically and readable by every uid; false when it could not be written */
        boolean publish(String line);

        /** the record into {@link #WHO_FILE}, the same way */
        boolean publishWho(String line);

        /** removes {@link #FILE} and {@link #WHO_FILE}; false when one is still there */
        boolean unpublish();

        void log(String line);

        /** 6y.2: the stock route ended while its guidance was hidden: the restore forgets that route's frames (StockClusterRestore.onRouteEnded) */
        void routeEnded();
    }

    static final class AndroidEnv implements Env {
        private Method getM;
        private boolean resolved;
        private boolean dirAsked;
        private boolean failLogged;

        @Override
        public String getProp(String key) {
            try {
                if (!resolved) {
                    resolved = true;
                    getM = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class);
                }
                if (getM == null) return "";
                Object r = getM.invoke(null, key, "");
                return r == null ? "" : String.valueOf(r).trim();
            } catch (Throwable t) {
                return "";
            }
        }

        @Override
        public long nowMs() {
            return SystemClock.elapsedRealtime();
        }

        @Override
        public long bootSec() {
            return (System.currentTimeMillis() - SystemClock.elapsedRealtime()) / 1000L;
        }

        @Override
        public boolean publish(String line) {
            return put(FILE, line);
        }

        @Override
        public boolean publishWho(String line) {
            return put(WHO_FILE, line);
        }

        private boolean put(String path, String line) {
            FileOutputStream out = null;
            try {
                File target = new File(path);
                File dir = target.getParentFile();
                if (!dirAsked) {   // once per process: files/ normally exists (the stock makes it 0771); if not, made here and opened for passing through (0711), as the readers must
                    dirAsked = true;
                    try {
                        if (dir != null && dir.mkdir()) dir.setExecutable(true, false);
                    } catch (Throwable t) {
                        // the write below says whether it worked
                    }
                }
                File tmp = new File(path + ".tmp");
                out = new FileOutputStream(tmp);
                out.write(line.getBytes("US-ASCII"));
                out.close();
                out = null;
                tmp.setReadable(true, false);
                if (!tmp.renameTo(target)) throw new java.io.IOException("rename failed");
                return true;
            } catch (Throwable t) {
                if (out != null) {
                    try {
                        out.close();
                    } catch (Throwable ignored) {
                        // nothing
                    }
                }
                if (!failLogged) {
                    failLogged = true;
                    log("NaviPri: cannot write " + path + ": " + t);
                }
                return false;
            }
        }

        @Override
        public boolean unpublish() {
            try {
                File f = new File(FILE), w = new File(WHO_FILE);
                boolean ok = !f.exists() || f.delete();
                return (!w.exists() || w.delete()) && ok;
            } catch (Throwable t) {
                return false;
            }
        }

        @Override
        public void log(String line) {
            try {
                Log.i(TAG, line);
            } catch (Throwable t) {
                // nothing
            }
        }

        @Override
        public void routeEnded() {
            StockClusterRestore.onRouteEnded();
        }
    }

    static Env env = new AndroidEnv();

    /** -1 no route event seen in this process, 0 none, 1 a route */
    static volatile int route = -1;
    private static long propAt;
    private static boolean propRead;
    private static boolean propVal;
    private static boolean offVal;
    /** the last answer of {@link #hidden()} (its edges are logged once) */
    private static boolean hiddenNow;
    /**
     * 6y.2 review M-b: stock.off as it was when this route began (the route event that turned it on). Only a route that began with stock.off=1 is
     * hidden, so the switch never freezes a guidance frame already on the cluster / HUD mid-route; cleared when the route ends or stock.off is cleared.
     */
    private static boolean offLatched;
    /**
     * fix F3: the last answer of leafiaProjectionRoute let the stock navigation's route guidance out (route 1, answer false). A route that
     * begins while this is true (no idle frame or phone frame went out since: a re-route's 0x835 0 / 1) is not latched, so the frame on the cluster is
     * never a stock guidance frame left frozen. Set and cleared by every answer while route is 0 or 1; route -1 (no event yet) leaves it.
     */
    private static volatile boolean guideShown;
    private static boolean wins;
    private static boolean cleaned;
    /** a write is under way on some thread (the others skip theirs) */
    private static boolean writing;
    /** the time of the last write slot taken, and whether one was taken since the stock began winning */
    private static long lastWrite;
    private static boolean wrote;
    /** 6z.6: this process has said who it is for this win */
    private static boolean whoSaid;
    private static long writes;

    private NaviPri() {
    }

    /** Hook at the entry of NativeCall.postMessage(IIILjava/lang/String;)V: what = p0, arg = p1. Only the two route events are looked at. */
    public static void onPost(int what, int arg) {
        try {
            int r;
            if (what == EV_ROUTE_EXIST) r = arg == 1 ? 1 : 0;
            else if (what == EV_ROUTE_SELECT) r = 1;
            else return;
            boolean off = r == 1 && stockOff();
            int was;
            boolean ended = false;
            boolean kept = false;
            synchronized (NaviPri.class) {
                was = route;
                route = r;
                if (r != 1) {
                    ended = offLatched;   // fix F2: a latched route ends, a phone guiding or not: the restore forgets it here
                    offLatched = false;
                } else if (was != 1) {   // the route begins: stock.off now decides it (a 0x838 inside a route keeps the latch)
                    offLatched = off && !guideShown;
                    kept = off && guideShown;
                }
            }
            if (was != r && (pref() || stockOff())) {
                env.log("NaviPri: stock route " + (r == 1 ? "on" : "off") + " (event 0x" + Integer.toHexString(what) + " " + arg + ")");
            }
            if (kept) env.log("NaviPri: stock.off=1 but the stock guidance is on the cluster (no other frame since the last route): this route is shown");
            if (ended) {
                try {
                    env.routeEnded();
                } catch (Throwable t) {
                    // the restore keeps its cache: only that replay is affected
                }
            }
            evaluate();
        } catch (Throwable t) {
            // never into the stock navigation
        }
    }

    /**
     * b/i.leafiaProjectionRoute(): its "a phone guides" answer (cV() || cT()) comes here, true and false (and false after a thrown cV / cT).
     * @return true: false while the stock wins (the stock frames go out again), else true;
     *         false: true while {@link #hidden()} (stock.off=1 and a stock route: its frames are held back as while a phone guides), else false
     */
    public static boolean route(boolean proj) {
        boolean a = proj;
        try {
            a = proj ? !evaluate() : hidden();
        } catch (Throwable t) {
            a = proj;
        }
        int r = route;
        if (r == 1) guideShown = !a;   // F3: a stock guidance frame goes out (or not)
        else if (r == 0) guideShown = false;   // an idle frame or a phone frame replaces it
        return a;
    }

    /**
     * 6y.2: the stock navigation has a route (the last route event of this process) that began with stock.off=1, and stock.off is still 1.
     * Each edge logs once. The falling edge where the route ended (not stock.off cleared) tells the restore to forget the hidden route's frames
     * (review M-a: its one-time replay would show them after the route); onPost has told it already at the route event (F2), this second tell forgets a
     * frame a stock thread held back while racing that event. Any Throwable = false (today).
     */
    static boolean hidden() {
        try {
            boolean latched;
            synchronized (NaviPri.class) {
                latched = route == 1 && offLatched;
            }
            boolean so = latched && stockOff();   // no property read unless a route began with stock.off=1
            boolean h;
            boolean edge;
            boolean ended;
            synchronized (NaviPri.class) {
                h = so && route == 1 && offLatched;
                if (!h && route == 1 && latched && !so) offLatched = false;   // stock.off cleared mid-route: shown for the rest of this route
                edge = h != hiddenNow;
                ended = edge && !h && route != 1;
                hiddenNow = h;
            }
            if (edge) env.log(h ? "NaviPri: the stock navigation's guidance is hidden (stock.off=1 when this route began, no phone guides)"
                                : ended ? "NaviPri: the stock navigation's guidance is not hidden any more (its route ended; the restore forgets that route)"
                                        : "NaviPri: the stock navigation's guidance is not hidden any more (stock.off cleared)");
            if (ended) {
                try {
                    env.routeEnded();
                } catch (Throwable t) {
                    // the restore keeps its cache: only that replay is affected
                }
            }
            return h;
        } catch (Throwable t) {
            return false;
        }
    }

    /** the decision, for the other navigation-side readers (NaviBar, NaviJunctionGate): true = the stock navigation's guidance is shown */
    public static boolean stockWins() {
        try {
            return route == 1 && pref() && !stockOff();   // 6y.2: stock.off beats pri.stock
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Decides, on the hook's own thread. While the stock wins: the line is written when no write was made since it began winning, or the last one is
     * {@link #REFRESH_MS} old, and no other thread writes now (one write, no retry: a failed write is only late). On the edge where it stops winning
     * (or at the first call of this process, for a value left by an earlier one): one delete. Returns the decision.
     */
    static boolean evaluate() {
        boolean f = stockWins();
        long now = env.nowMs();
        boolean write = false;
        boolean withdraw = false;
        boolean who = false;
        synchronized (NaviPri.class) {
            if (f) {
                cleaned = true;
                long age = now - lastWrite;
                if (!writing && (!wrote || age >= REFRESH_MS || age < 0)) {
                    writing = true;
                    wrote = true;
                    lastWrite = now;
                    writes++;
                    write = true;
                    who = !whoSaid;
                }
            } else if (wins || !cleaned) {   // the falling edge, or a value left by an earlier process / boot: once
                withdraw = true;
                cleaned = true;
                wrote = false;
                whoSaid = false;
            }
            if (f != wins) {
                wins = f;
                env.log("NaviPri: " + (f ? "the stock navigation's guidance is shown (pri.stock=1, stock route on)" : "the phone's guidance is shown again"));
            }
        }
        if (withdraw) {
            try {
                env.unpublish();
            } catch (Throwable t) {
                // skipped
            }
        }
        if (write) {
            boolean fell;
            boolean said = false;
            try {
                String me = who && Alive.on() ? Alive.me() : null;
                said = me != null && env.publishWho("stock " + me + "\n");
            } catch (Throwable t) {
                // the line below says it as before; tried again with the next line
            }
            try {
                env.publish(line(now, env.bootSec()));
            } catch (Throwable t) {
                // skipped: the line is only late (the readers fall back to phone after 8 s)
            } finally {
                synchronized (NaviPri.class) {
                    writing = false;
                    if (said) whoSaid = wins;
                    fell = !wins;   // the stock stopped winning while this line was written: its delete may have come first
                }
            }
            if (fell) {
                try {
                    env.unpublish();
                } catch (Throwable t) {
                    // skipped
                }
            }
        }
        return f;
    }

    /** the published line */
    static String line(long nowMs, long bootSec) {
        return "stock " + nowMs + " b" + bootSec + "\n";
    }

    private static boolean pref() {
        return props(false);
    }

    private static boolean stockOff() {
        return props(true);
    }

    /** both properties, read together at most once per {@link #PROP_CACHE_MS}; off = stock.off, else pri.stock */
    private static boolean props(boolean off) {
        long now = env.nowMs();
        synchronized (NaviPri.class) {
            if (propRead && now - propAt >= 0 && now - propAt < PROP_CACHE_MS) return off ? offVal : propVal;
        }
        boolean v = "1".equals(env.getProp(PROP_STOCK));
        boolean o = "1".equals(env.getProp(PROP_STOCK_OFF));
        synchronized (NaviPri.class) {
            propRead = true;
            propAt = now;
            propVal = v;
            offVal = o;
        }
        return off ? o : v;
    }

    /** Tests only. */
    static synchronized void resetForTest() {
        route = -1;
        propRead = false;
        propAt = 0L;
        propVal = false;
        offVal = false;
        hiddenNow = false;
        offLatched = false;
        guideShown = false;
        wins = false;
        cleaned = false;
        writing = false;
        lastWrite = 0L;
        wrote = false;
        whoSaid = false;
        writes = 0L;
    }

    static synchronized long writesForTest() {
        return writes;
    }
}

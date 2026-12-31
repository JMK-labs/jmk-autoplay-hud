package com.jmk.hud;

import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */




























public final class NaviPri {
    private static final String TAG = "JMKHUD";


    public static final String PROP_STOCK = "persist.gen5w.hud.pri.stock";

    public static final String PROP_STOCK_OFF = "persist.gen5w.hud.stock.off";
    public static final String FILE_NAME = "jmk-navi-pri";

    public static final String FILE = "/data/data/com.mnsoft.navi/files/" + FILE_NAME;

    public static final String WHO_FILE = FILE + ".who";

    public static final int EV_ROUTE_EXIST = 0x835;

    public static final int EV_ROUTE_SELECT = 0x838;

    public static final long REFRESH_MS = 2500L;
    public static final long PROP_CACHE_MS = 1000L;

    interface Env {
        String getProp(String key);

        long nowMs();


        long bootSec();


        boolean publish(String line);


        boolean publishWho(String line);


        boolean unpublish();

        void log(String line);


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
                if (!dirAsked) {
                    dirAsked = true;
                    try {
                        if (dir != null && dir.mkdir()) dir.setExecutable(true, false);
                    } catch (Throwable t) {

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

            }
        }

        @Override
        public void routeEnded() {
            StockClusterRestore.onRouteEnded();
        }
    }

    static Env env = new AndroidEnv();


    static volatile int route = -1;
    private static long propAt;
    private static boolean propRead;
    private static boolean propVal;
    private static boolean offVal;

    private static boolean hiddenNow;




    private static boolean offLatched;





    private static volatile boolean guideShown;
    private static boolean wins;
    private static boolean cleaned;

    private static boolean writing;

    private static long lastWrite;
    private static boolean wrote;

    private static boolean whoSaid;
    private static long writes;

    private NaviPri() {
    }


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
                    ended = offLatched;
                    offLatched = false;
                } else if (was != 1) {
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

                }
            }
            evaluate();
        } catch (Throwable t) {

        }
    }






    public static boolean route(boolean proj) {
        boolean a = proj;
        try {
            a = proj ? !evaluate() : hidden();
        } catch (Throwable t) {
            a = proj;
        }
        int r = route;
        if (r == 1) guideShown = !a;
        else if (r == 0) guideShown = false;
        return a;
    }







    static boolean hidden() {
        try {
            boolean latched;
            synchronized (NaviPri.class) {
                latched = route == 1 && offLatched;
            }
            boolean so = latched && stockOff();
            boolean h;
            boolean edge;
            boolean ended;
            synchronized (NaviPri.class) {
                h = so && route == 1 && offLatched;
                if (!h && route == 1 && latched && !so) offLatched = false;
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

                }
            }
            return h;
        } catch (Throwable t) {
            return false;
        }
    }


    public static boolean stockWins() {
        try {
            return route == 1 && pref() && !stockOff();
        } catch (Throwable t) {
            return false;
        }
    }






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
            } else if (wins || !cleaned) {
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

            }
        }
        if (write) {
            boolean fell;
            boolean said = false;
            try {
                String me = who && Alive.on() ? Alive.me() : null;
                said = me != null && env.publishWho("stock " + me + "\n");
            } catch (Throwable t) {

            }
            try {
                env.publish(line(now, env.bootSec()));
            } catch (Throwable t) {

            } finally {
                synchronized (NaviPri.class) {
                    writing = false;
                    if (said) whoSaid = wins;
                    fell = !wins;
                }
            }
            if (fell) {
                try {
                    env.unpublish();
                } catch (Throwable t) {

                }
            }
        }
        return f;
    }


    static String line(long nowMs, long bootSec) {
        return "stock " + nowMs + " b" + bootSec + "\n";
    }

    private static boolean pref() {
        return props(false);
    }

    private static boolean stockOff() {
        return props(true);
    }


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

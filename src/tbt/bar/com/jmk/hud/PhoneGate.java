package com.jmk.hud;

import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.lang.reflect.Method;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */

























public final class PhoneGate {
    private static final String TAG = "JMKHUD";

    public static final String PROP_USER_OFF = "persist.gen5w.hud.user.off";

    public static final String NAVI_FILE = "/data/data/com.mnsoft.navi/files/jmk-navi-pri";

    public static final String NAVI_WHO = NAVI_FILE + ".who";
    static final int WHO_MAX_BYTES = 96;

    static final String PROP_PRI_STOCK = "persist.gen5w.hud.pri.stock", PROP_STOCK_OFF = "persist.gen5w.hud.stock.off";
    public static final long CACHE_MS = 1000L;
    public static final long NAVI_STALE_MS = 8000L;

    public static final long BOOT_SLACK_S = 5L;
    static final int NAVI_MAX_BYTES = 64;

    interface Env {
        String getProp(String key);


        String readHead(String path, int max);

        long nowMs();


        long bootSec();

        void log(String line);
    }

    static final class AndroidEnv implements Env {
        private Method getM;
        private boolean resolved;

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
        public String readHead(String path, int max) {
            FileInputStream in = null;
            try {
                File f = new File(path);
                if (!f.exists()) return null;
                in = new FileInputStream(f);
                byte[] b = new byte[max];
                int n = 0;
                while (n < max) {
                    int r = in.read(b, n, max - n);
                    if (r <= 0) break;
                    n += r;
                }
                return new String(b, 0, n, "US-ASCII");
            } catch (Throwable t) {
                return null;
            } finally {
                if (in != null) {
                    try {
                        in.close();
                    } catch (Throwable ignored) {

                    }
                }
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
        public void log(String line) {
            try {
                Log.i(TAG, line);
            } catch (Throwable t) {

            }
        }
    }

    static Env env = new AndroidEnv();


    interface Clear {

        boolean clear();
    }

    static volatile Clear clearer = new Clear() {
        @Override
        public boolean clear() {
            return TbtClear.ownerClear();
        }
    };
    private static boolean userCleared;
    private static volatile Thread clearing;

    private static boolean userRead;
    private static long userAt;
    private static boolean userVal;
    private static boolean naviRead;
    private static long naviAt;
    private static boolean naviVal;

    private PhoneGate() {
    }


    public static boolean off() {
        if (clearing == Thread.currentThread()) return false;
        boolean u = userOff();
        if (u) {
            boolean doClear = false;
            synchronized (PhoneGate.class) {
                if (!userCleared) {
                    userCleared = true;
                    doClear = true;
                }
            }
            if (doClear) clearOnce();
            return true;
        }
        return naviStock();
    }


    public static boolean offNoClear() {
        if (clearing == Thread.currentThread()) return false;
        return userOff() || naviStock();
    }


    public static boolean offFor(String role) {
        return ("aa".equals(role) || "cp".equals(role)) && offNoClear();
    }

    private static void clearOnce() {
        clearing = Thread.currentThread();
        try {
            boolean live = clearer.clear();
            env.log("HUD switch: off, cleared (" + (live ? "live owner" : "no live owner") + ")");
        } catch (Throwable t) {
            try {
                env.log("HUD switch: off, clear failed: " + t);
            } catch (Throwable ignored) {

            }
        } finally {
            clearing = null;
        }
    }


    public static synchronized boolean userOff() {
        try {
            long now = env.nowMs();
            if (userRead && now - userAt >= 0 && now - userAt < CACHE_MS) return userVal;
            boolean was = userVal, first = !userRead;
            userVal = "1".equals(env.getProp(PROP_USER_OFF));
            if (!userVal) userCleared = false;
            if (userVal != was || (first && userVal)) {
                env.log(userVal ? "HUD switch: off (persist.gen5w.hud.user.off=1): the phone's guidance is not sent to the cluster or the HUD"
                                : "HUD switch: on: the phone's next update draws again");
            }
            userRead = true;
            userAt = now;
            return userVal;
        } catch (Throwable t) {
            return false;
        }
    }


    public static synchronized boolean naviStock() {
        try {
            long now = env.nowMs();
            if (naviRead && now - naviAt >= 0 && now - naviAt < CACHE_MS) return naviVal;
            int who = Alive.on() ? naviWho(env.readHead(NAVI_WHO, WHO_MAX_BYTES)) : 0;
            boolean v = who != 0 ? who > 0 : naviLine(env.readHead(NAVI_FILE, NAVI_MAX_BYTES), now, env.bootSec());
            if (!naviRead || v != naviVal) {
                env.log(v ? "PhoneGate: navi says stock (its guidance is shown; no phone guidance)" : who < 0 ? "PhoneGate: navi says phone (its process is gone or the setting changed)" : "PhoneGate: navi says phone");
            }
            naviVal = v;
            naviRead = true;
            naviAt = now;
            return v;
        } catch (Throwable t) {
            return false;
        }
    }


    private static int naviWho(String s) {
        if (s == null || !s.startsWith("stock ")) return 0;
        int st = Alive.same(s.substring(6).trim());
        if (st == Alive.UNKNOWN) return 0;
        return st == Alive.HERE && "1".equals(env.getProp(PROP_PRI_STOCK)) && !"1".equals(env.getProp(PROP_STOCK_OFF)) ? 1 : -1;
    }



    static boolean naviLine(String s, long nowMs, long bootSec) {
        if (s == null) return false;
        int end = s.length();
        if (end > 0 && s.charAt(end - 1) == '\n') end--;
        if (!s.startsWith("stock ")) return false;
        int sp = s.indexOf(' ', 6);
        if (sp < 0 || sp >= end) return false;
        long t = digits(s, 6, sp, false);
        if (t < 0L || sp + 1 >= end || s.charAt(sp + 1) != 'b') return false;
        int b0 = sp + 2;
        boolean neg = b0 < end && s.charAt(b0) == '-';
        long b = digits(s, neg ? b0 + 1 : b0, end, true);
        if (b == Long.MIN_VALUE) return false;
        if (neg) b = -b;
        long age = nowMs - t;
        long db = b - bootSec;
        return age >= 0L && age <= NAVI_STALE_MS && db >= -BOOT_SLACK_S && db <= BOOT_SLACK_S;
    }


    private static long digits(String s, int from, int to, boolean orMin) {
        long bad = orMin ? Long.MIN_VALUE : -1L;
        if (to - from < 1 || to - from > 18) return bad;
        long v = 0L;
        for (int i = from; i < to; i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return bad;
            v = v * 10L + (c - '0');
        }
        return v;
    }


    static synchronized void resetForTest() {
        userRead = false;
        userAt = 0L;
        userVal = false;
        naviRead = false;
        naviAt = 0L;
        naviVal = false;
        userCleared = false;
        clearing = null;
    }
}

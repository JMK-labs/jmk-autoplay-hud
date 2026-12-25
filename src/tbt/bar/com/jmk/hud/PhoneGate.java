package com.jmk.hud;

import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud (AGPL-3.0, JMK clean-room): the phone side's one question "send phone guidance to the cluster / HUD?" (HKMC_GPM = Android Auto,
 * HKMC_DiPO bridge = CarPlay). {@link #off()} true = send nothing. It only reads; it decides nothing itself (PROCESS-FLOWS 6w, 6y).
 *   {@link #userOff()}   persist.gen5w.hud.user.off == "1"  (MAP's HUD switch; the settings service is its only writer)
 *   {@link #naviStock()} the stock navigation's process published "stock <elapsedRealtime ms> b<boot second>" in {@link #NAVI_FILE} (NaviPri, the one
 *                        owner of navi_pri) and that line is at most {@link #NAVI_STALE_MS} old: missing, unreadable, malformed, older, or from another
 *                        boot = phone. The boot second (wall clock minus uptime, Env.bootSec) tells the boots apart: uptime starts again at every boot, so
 *                        a line left by the last boot would read as fresh while the new uptime passes it. Within
 *                        {@link #BOOT_SLACK_S} it is this boot; a wall-clock jump makes it "phone" until the writer's next line (<= 2.5 s), today's answer.
 *                        hud_ev (6z.6): the same process also says once WHO it is ({@link #NAVI_WHO}, "stock <pid> <start> <boot id>"): while that very process
 *                        lives and the user's setting says stock, that is the answer, however long ago it was said; it is gone = phone at once. No such record (an older
 *                        navigation patch, hud_ev=0) = the line above.
 * Each answer is kept {@link #CACHE_MS}: one property read and two small file reads per second at most (while the stock is shown: its process looked up in /proc too), on the caller's own thread, no binder.
 * Nothing here ever throws into stock code; every Throwable gives "send" (today's behaviour).
 *
 * 0.7.1 the HUD switch (6w, hud-071 gate helper): where the hooks ask
 *   {@link #off()}          the main send of an update (GPM Out.aaGo, DiPO.bridge TurnsOut.cpFar, DiPO.tbt u.a's hook): true = drop it; the first
 *                           true of a user-off period also clears the cluster and the HUD once: {@link #clearer} = TbtClear.ownerClear(), the live
 *                           owner's own release (MainOwner.canClear decides), on the stock thread that asked; while it runs, every answer on that
 *                           thread is false (the release's own blanks go out). Only {@link #userOff()} starts a clear: navi priority does not.
 *   {@link #offNoClear()}   every other phone send (lanes, destination, road name, the ahead list, trip / remaining, rich lanes): true = skip it;
 *                           also the HudList keepalive (kaTick / kaDue: and the frame shown before counts as gone),
 *                           TurnsOut's AA reroute clear (hud_reclr) and Release's clear (through {@link #offFor(String)} with the update's role)
 *   {@link #offFor(String)} Leafia's remaining-distance label: only the phone roles "aa" / "cp"
 * Log: "HUD switch: off ..." / "HUD switch: on ..." when user.off changes, "HUD switch: off, cleared (live owner|no live owner)" once per off period.
 */
public final class PhoneGate {
    private static final String TAG = "JMKHUD";

    public static final String PROP_USER_OFF = "persist.gen5w.hud.user.off";
    /** NaviPri.FILE (the stock navigation's own files folder) */
    public static final String NAVI_FILE = "/data/data/com.mnsoft.navi/files/jmk-navi-pri";
    /** 6z.6: NaviPri.WHO_FILE */
    public static final String NAVI_WHO = NAVI_FILE + ".who";
    static final int WHO_MAX_BYTES = 96;
    /** NaviPri.PROP_STOCK, PROP_STOCK_OFF (that class is not in the phone packs; EvTest compares) */
    static final String PROP_PRI_STOCK = "persist.gen5w.hud.pri.stock", PROP_STOCK_OFF = "persist.gen5w.hud.stock.off";
    public static final long CACHE_MS = 1000L;
    public static final long NAVI_STALE_MS = 8000L;
    /** seconds two readings of the same boot's start may differ (both sides compute it from the wall clock at most 2.5 s apart) */
    public static final long BOOT_SLACK_S = 5L;
    static final int NAVI_MAX_BYTES = 64;

    interface Env {
        String getProp(String key);

        /** the first bytes of a file as text, null when it is missing or unreadable */
        String readHead(String path, int max);

        long nowMs();

        /** this boot's start in wall-clock seconds: (currentTimeMillis - elapsedRealtime) / 1000 */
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
                        // nothing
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
                // nothing
            }
        }
    }

    static Env env = new AndroidEnv();

    /** 0.7.1: the one clear of a user-off period (tests put their own) */
    interface Clear {
        /** true = a live owner ran its release */
        boolean clear();
    }

    static volatile Clear clearer = new Clear() {
        @Override
        public boolean clear() {
            return TbtClear.ownerClear();
        }
    };
    private static boolean userCleared;   // under PhoneGate.class
    private static volatile Thread clearing;

    private static boolean userRead;
    private static long userAt;
    private static boolean userVal;
    private static boolean naviRead;
    private static long naviAt;
    private static boolean naviVal;

    private PhoneGate() {
    }

    /** true = send no phone guidance to the cluster / HUD; the main send of an update: the first user-off true clears once (above) */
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

    /** 0.7.1: any other phone send: true = skip it (never clears) */
    public static boolean offNoClear() {
        if (clearing == Thread.currentThread()) return false;
        return userOff() || naviStock();
    }

    /** 0.7.1: Leafia's remaining-distance label: only the phone roles are gated */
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
                // nothing
            }
        } finally {
            clearing = null;
        }
    }

    /** MAP's HUD switch is off (persist.gen5w.hud.user.off == "1"), kept 1 s */
    public static synchronized boolean userOff() {
        try {
            long now = env.nowMs();
            if (userRead && now - userAt >= 0 && now - userAt < CACHE_MS) return userVal;
            boolean was = userVal, first = !userRead;
            userVal = "1".equals(env.getProp(PROP_USER_OFF));
            if (!userVal) userCleared = false;   // 0.7.1: an "on" reading ends the off period: the next off clears again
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

    /** the stock navigation's process says its guidance is shown (navi_pri = stock and a stock route), kept 1 s */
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

    /** 6z.6: 1 = the stock navigation's process says stock and lives; -1 = it is gone, or the setting it said it under is taken back; 0 = no such record, or it cannot be told: the line decides */
    private static int naviWho(String s) {
        if (s == null || !s.startsWith("stock ")) return 0;
        int st = Alive.same(s.substring(6).trim());
        if (st == Alive.UNKNOWN) return 0;
        return st == Alive.HERE && "1".equals(env.getProp(PROP_PRI_STOCK)) && !"1".equals(env.getProp(PROP_STOCK_OFF)) ? 1 : -1;
    }

    /** "stock <ms> b<boot second>" (one line, optional end of line) with 0 <= now - ms <= 8 s and the boot second within BOOT_SLACK_S of this boot's;
     *  anything else is false (phone) */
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

    /** the decimal number s[from, to): 1..18 digits; otherwise -1 (or Long.MIN_VALUE with orMin) */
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

    /** Tests only. */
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

package com.jmk.hud;

import java.io.File;
import java.io.FileInputStream;
import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud (AGPL-3.0, JMK clean-room; PROCESS-FLOWS 6z.6): "does the process that said this still live?", in place of "it was said long ago, so it is dead".
 * A process of this boot is told by its pid and its start time (field 22 of /proc/&lt;pid&gt;/stat, 1/100 s since the boot): a pid that was given out again has another one.
 * It only reads (/proc, readable by every uid on Android 4.4); no thread, no timer, no Binder call. It never throws.
 *   {@link #GONE}     sure: no such process, or another one has the pid
 *   {@link #HERE}     sure: it lives
 *   {@link #UNKNOWN}  a record of another boot, /proc cannot be read, or the numbers do not fit: the caller's old age rule decides
 * Switch: hud_ev, ships on; {@link #PROP_OFF} "1" (hud_ev=0 or a damaged list) = nobody asks here: the old seconds.
 */
final class Alive {
    /** 24 B; the HUD settings service is its only writer */
    static final String PROP_OFF = "persist.gen5w.hud.ev.off";
    static final int GONE = -1, UNKNOWN = 0, HERE = 1;
    static final long CACHE_MS = 1000L;
    /** a process that wrote at uptime t started before t; the two clocks are the same one, this is for their rounding and for a clock that a driver keeps on its own */
    static final long SLACK_MS = 2000L;
    private static final long NO_FILE = -1L, NO_ANSWER = -2L;

    interface Env {
        String getProp(String key);

        /** the first bytes of a file as text; null: it cannot be read */
        String read(String path);

        boolean exists(String path);

        long nowMs();

        int pid();
    }

    static final class AndroidEnv implements Env {
        private Method getM;
        private boolean resolved;

        @Override
        public synchronized String getProp(String key) {
            try {
                if (!resolved) {
                    resolved = true;
                    getM = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class);
                }
                Object r = getM == null ? null : getM.invoke(null, key, "");
                return r == null ? "" : String.valueOf(r).trim();
            } catch (Throwable t) {
                return "";
            }
        }

        @Override
        public String read(String path) {
            FileInputStream in = null;
            try {
                in = new FileInputStream(path);
                byte[] b = new byte[512];
                int n = in.read(b);
                return n <= 0 ? null : new String(b, 0, n, "ISO-8859-1");
            } catch (Throwable t) {
                return null;
            } finally {
                try {
                    if (in != null) in.close();
                } catch (Throwable t) {
                    // nothing
                }
            }
        }

        @Override
        public boolean exists(String path) {
            return new File(path).exists();
        }

        @Override
        public long nowMs() {
            return android.os.SystemClock.elapsedRealtime();
        }

        @Override
        public int pid() {
            return android.os.Process.myPid();
        }
    }

    static volatile Env env = new AndroidEnv();
    private static boolean onRead, onVal;
    private static long onAt;
    private static String boot;

    private Alive() {
    }

    /** the switch, kept 1 s */
    static synchronized boolean on() {
        try {
            long now = env.nowMs();
            if (onRead && now - onAt >= 0 && now - onAt < CACHE_MS) return onVal;
            onVal = !"1".equals(env.getProp(PROP_OFF));
            onRead = true;
            onAt = now;
            return onVal;
        } catch (Throwable t) {
            return false;
        }
    }

    /** The process that wrote something at uptime {@code atMs}: a process that has its pid now but started after that is another one: not known here (the old age rule ends it). */
    static int wrote(int pid, long atMs) {
        try {
            long s = start(pid);
            if (s == NO_FILE) return GONE;
            return s >= 0 && s * 10L <= atMs + SLACK_MS ? HERE : UNKNOWN;
        } catch (Throwable t) {
            return UNKNOWN;
        }
    }

    /** This process as one record, "&lt;pid&gt; &lt;start&gt; &lt;boot id&gt;"; null when it cannot be read. */
    static String me() {
        try {
            int p = env.pid();
            long s = start(p);
            String b = boot();
            return p > 0 && s >= 0 && b != null ? p + " " + s + " " + b : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** the process of a record made by {@link #me()}; a record that is no such one, or was left by another boot and says nothing of this one, is UNKNOWN */
    static int same(String record) {
        try {
            String[] a = record.split(" ", -1);
            String b = boot();
            if (a.length != 3 || a[2].length() == 0 || b == null) return UNKNOWN;
            int pid = Integer.parseInt(a[0]);
            long want = Long.parseLong(a[1]);
            if (pid <= 0 || want < 0 || !a[2].equals(b)) return UNKNOWN;
            long s = start(pid);
            return s == NO_FILE ? GONE : s < 0 ? UNKNOWN : s == want ? HERE : GONE;
        } catch (Throwable t) {
            return UNKNOWN;
        }
    }

    private static synchronized String boot() {
        if (boot == null) {
            String s = env.read("/proc/sys/kernel/random/boot_id");
            s = s == null ? "" : s.trim();
            if (s.length() > 0 && s.length() <= 40 && s.indexOf(' ') < 0) boot = s;
        }
        return boot;
    }

    /** the start time, {@link #NO_FILE} = there is no such process (only where /proc shows this very process), {@link #NO_ANSWER} = not known */
    private static long start(int pid) {
        if (pid <= 0) return NO_ANSWER;
        String p = "/proc/" + pid + "/stat";
        String s = env.read(p);
        if (s == null) return !env.exists(p) && env.exists("/proc/" + env.pid() + "/stat") ? NO_FILE : NO_ANSWER;
        int i = s.lastIndexOf(") ");   // the name may hold blanks and brackets
        if (i < 0) return NO_ANSWER;
        String[] f = s.substring(i + 2).split(" ");
        if (f.length < 20) return NO_ANSWER;
        try {
            long v = Long.parseLong(f[19]);   // field 3 is f[0]
            return v >= 0 ? v : NO_ANSWER;
        } catch (NumberFormatException e) {
            return NO_ANSWER;
        }
    }

    /** Tests only. */
    static synchronized void resetForTest() {
        onRead = false;
        boot = null;
    }
}

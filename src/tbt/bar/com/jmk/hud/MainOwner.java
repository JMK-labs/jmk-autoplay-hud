package com.jmk.hud;

import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Method;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */














































public final class MainOwner {
    private static final String TAG = "JMKHUD";

    public static final int ROLE_NONE = 0;
    public static final int ROLE_AA = 1;
    public static final int ROLE_CP = 2;
    public static final int ROLE_NAVI = 3;


    public static final String PROP_MAIN = "sys.gen5w.hud.main";

    public static final String PROP_OFF = "persist.gen5w.hud.owner.off";

    public static final int VERSION = 1;
    public static final int MAX_VALUE_BYTES = 90;

    public static final long EXPIRE_MS = 180000L;

    public static final long FUTURE_SKEW_MS = 5000L;


    public static final class Receipt {
        public final int version;
        public final int role;
        public final int pid;
        public final long serial;
        public final long elapsedMs;
        public final boolean active;
        public final String raw;

        Receipt(int version, int role, int pid, long serial, long elapsedMs, boolean active, String raw) {
            this.version = version;
            this.role = role;
            this.pid = pid;
            this.serial = serial;
            this.elapsedMs = elapsedMs;
            this.active = active;
            this.raw = raw;
        }

        public boolean sameToken(Receipt o) {
            if (o == null) return false;
            return version == o.version
                && role == o.role
                && pid == o.pid
                && serial == o.serial
                && elapsedMs == o.elapsedMs
                && active == o.active;
        }

        public boolean isExpired(long nowMs, long ttlMs) {
            if (ttlMs <= 0L) return false;
            if (elapsedMs > nowMs + FUTURE_SKEW_MS) return true;
            return (nowMs - elapsedMs) > ttlMs;
        }

        @Override
        public String toString() {
            return raw;
        }
    }


    interface Env {

        String getProp(String key);

        boolean setProp(String key, String value);
        long nowMs();
        int pid();
    }

    private static final class AndroidEnv implements Env {
        private Method getM;
        private Method setM;
        private boolean resolved;

        private void resolve() {
            if (resolved) return;
            resolved = true;
            try {
                Class<?> sp = Class.forName("android.os.SystemProperties");
                getM = sp.getMethod("get", String.class, String.class);
                setM = sp.getMethod("set", String.class, String.class);
            } catch (Throwable t) {
                getM = null;
                setM = null;
            }
        }

        @Override
        public String getProp(String key) {
            try {
                resolve();
                if (getM == null) return null;
                Object r = getM.invoke(null, key, "");
                return r == null ? "" : String.valueOf(r).trim();
            } catch (Throwable t) {
                return null;
            }
        }

        @Override
        public boolean setProp(String key, String value) {
            try {
                resolve();
                if (setM == null) return false;
                setM.invoke(null, key, value);
                return true;
            } catch (Throwable t) {
                return false;
            }
        }

        @Override
        public long nowMs() {
            try {
                return SystemClock.elapsedRealtime();
            } catch (Throwable t) {
                return 0L;
            }
        }

        @Override
        public int pid() {
            try {
                return Process.myPid();
            } catch (Throwable t) {
                return 0;
            }
        }
    }

    private static final class Slot {
        Receipt own;
        boolean retired;
        boolean unpublished;
        String beforePublish;
        long serial;
    }

    private static final int MAX_ROLE = ROLE_NAVI;
    private static final Object LOCK = new Object();
    private static final Slot[] SLOTS = new Slot[MAX_ROLE + 1];

    static {
        for (int i = 0; i <= MAX_ROLE; i++) {
            SLOTS[i] = new Slot();
        }
    }

    static Env env = new AndroidEnv();
    static long expireMs = EXPIRE_MS;
    static StringBuilder sink;

    private MainOwner() {
    }


    public static boolean isOff() {
        try {
            String v = env.getProp(PROP_OFF);
            return "1".equals(v);
        } catch (Throwable t) {
            return false;
        }
    }


    public static String format(int role, int pid, long serial, long elapsedMs, boolean active) {
        if (!validRole(role) || pid <= 0 || serial <= 0L || elapsedMs < 0L) return null;
        String s = VERSION + ";" + role + ";" + pid + ";" + serial + ";" + elapsedMs + ";" + (active ? "1" : "0");
        if (s.length() > MAX_VALUE_BYTES) return null;
        return s;
    }


    public static Receipt parse(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.length() == 0 || s.length() > MAX_VALUE_BYTES) return null;
        String[] parts = splitSix(s);
        if (parts == null) return null;
        try {
            int ver = Integer.parseInt(parts[0]);
            int role = Integer.parseInt(parts[1]);
            int pid = Integer.parseInt(parts[2]);
            long serial = Long.parseLong(parts[3]);
            long elapsed = Long.parseLong(parts[4]);
            int act = Integer.parseInt(parts[5]);
            if (ver != VERSION || !validRole(role) || pid <= 0 || serial <= 0L || elapsed < 0L) return null;
            if (act != 0 && act != 1) return null;
            return new Receipt(ver, role, pid, serial, elapsed, act == 1, s);
        } catch (Throwable t) {
            return null;
        }
    }


    public static Receipt current() {
        try {
            String raw = env.getProp(PROP_MAIN);
            return parse(raw);
        } catch (Throwable t) {
            return null;
        }
    }







    public static Receipt commitSent(int role) {
        try {
            if (!validRole(role)) return null;
            if (isOff()) return null;
            synchronized (LOCK) {
                Slot sl = SLOTS[role];
                long now = env.nowMs();
                int pid = env.pid();
                if (pid <= 0) pid = 1;
                if (now < 0L) now = 0L;
                sl.serial++;
                if (sl.serial <= 0L) sl.serial = 1L;
                String raw = format(role, pid, sl.serial, now, true);
                if (raw == null) return null;
                Receipt rec = new Receipt(VERSION, role, pid, sl.serial, now, true, raw);

                String before = env.getProp(PROP_MAIN);
                boolean wrote = env.setProp(PROP_MAIN, raw);
                boolean verified = false;
                if (wrote) {
                    String after = env.getProp(PROP_MAIN);
                    verified = raw.equals(after);
                }

                sl.own = rec;
                sl.retired = false;
                if (verified) {
                    sl.unpublished = false;
                    sl.beforePublish = null;
                } else {
                    sl.unpublished = true;
                    sl.beforePublish = before == null ? "" : before;
                }
                return rec;
            }
        } catch (Throwable t) {
            log("MainOwner: commitSent failed: " + t);
            return null;
        }
    }







    public static boolean canClear(int role) {
        try {
            if (isOff()) return true;
            if (!validRole(role)) return false;
            synchronized (LOCK) {
                Slot sl = SLOTS[role];
                if (sl.own == null || sl.retired) {
                    return false;
                }
                long now = env.nowMs();
                String raw = env.getProp(PROP_MAIN);
                if (raw != null && sl.own.sameToken(parse(raw))) return true;
                if (sl.own.isExpired(now, expireMs)) {
                    sl.retired = true;
                    log("MainOwner: role=" + role + " receipt expired age=" + (now - sl.own.elapsedMs));
                    return false;
                }
                if (raw == null) {


                    return sl.unpublished && (sl.beforePublish == null || sl.beforePublish.length() == 0);
                }
                if (raw.length() == 0) {
                    return sl.unpublished && (sl.beforePublish == null || sl.beforePublish.length() == 0);
                }
                Receipt cur = parse(raw);
                if (cur == null) {

                    return sl.unpublished && raw.equals(sl.beforePublish);
                }
                if (sl.unpublished && raw.equals(sl.beforePublish)) {
                    return true;
                }


                sl.retired = true;
                log("MainOwner: role=" + role + " retired by cur=" + cur.raw);
                return false;
            }
        } catch (Throwable t) {
            log("MainOwner: canClear failed: " + t);
            return false;
        }
    }







    public static Receipt commitCleared(int role) {
        try {
            if (!validRole(role)) return null;
            if (isOff()) return null;
            synchronized (LOCK) {
                Slot sl = SLOTS[role];
                if (sl.own == null || sl.retired) {
                    sl.own = null;
                    sl.unpublished = false;
                    sl.beforePublish = null;
                    return null;
                }
                long now = env.nowMs();
                int pid = env.pid();
                if (pid <= 0) pid = sl.own.pid;
                if (now < 0L) now = 0L;
                sl.serial++;
                if (sl.serial <= 0L) sl.serial = 1L;
                String raw = format(role, pid, sl.serial, now, false);
                Receipt rec = raw == null ? null : new Receipt(VERSION, role, pid, sl.serial, now, false, raw);
                if (raw != null) {
                    env.setProp(PROP_MAIN, raw);
                }
                sl.own = null;
                sl.unpublished = false;
                sl.beforePublish = null;
                return rec;
            }
        } catch (Throwable t) {
            log("MainOwner: commitCleared failed: " + t);
            return null;
        }
    }





    public static void revokeLocal(int role) {
        try {
            if (!validRole(role)) return;
            synchronized (LOCK) {
                Slot sl = SLOTS[role];
                sl.own = null;
                sl.retired = true;
                sl.unpublished = false;
                sl.beforePublish = null;
            }
        } catch (Throwable t) {

        }
    }


    public static boolean isLocallyOwned(int role) {
        try {
            if (!validRole(role)) return false;
            synchronized (LOCK) {
                Slot sl = SLOTS[role];
                return sl.own != null && !sl.retired;
            }
        } catch (Throwable t) {
            return false;
        }
    }


    public static boolean isRetired(int role) {
        try {
            if (!validRole(role)) return false;
            synchronized (LOCK) {
                return SLOTS[role].retired;
            }
        } catch (Throwable t) {
            return false;
        }
    }






    public static int activeRole() {
        return role(true);
    }

    private static int role(boolean ageless) {
        try {
            if (isOff()) return ROLE_NONE;
            Receipt cur = current();
            if (cur == null || !cur.active) return ROLE_NONE;
            long now = env.nowMs();
            int st = Alive.on() ? Alive.wrote(cur.pid, cur.elapsedMs) : Alive.UNKNOWN;
            if (st == Alive.GONE) return ROLE_NONE;
            if (ageless && st == Alive.HERE && cur.elapsedMs <= now + FUTURE_SKEW_MS) return cur.role;
            if (cur.isExpired(now, expireMs)) return ROLE_NONE;
            return cur.role;
        } catch (Throwable t) {
            return ROLE_NONE;
        }
    }






    public static boolean hasActivePhoneOwner() {
        int r = role(false);
        return r == ROLE_AA || r == ROLE_CP;
    }

    private static boolean validRole(int role) {
        return role >= ROLE_AA && role <= MAX_ROLE;
    }

    private static String[] splitSix(String s) {
        String[] out = new String[6];
        int start = 0;
        int idx = 0;
        int len = s.length();
        for (int i = 0; i < len; i++) {
            if (s.charAt(i) == ';') {
                if (idx >= 5) return null;
                out[idx++] = s.substring(start, i);
                start = i + 1;
            }
        }
        if (idx != 5) return null;
        out[5] = s.substring(start);
        return out;
    }

    private static void log(String msg) {
        try {
            if (sink != null) {
                sink.append(msg).append('\n');
            } else {
                Log.i(TAG, msg);
            }
        } catch (Throwable t) {

        }
    }


    static void resetForTest() {
        synchronized (LOCK) {
            for (int i = 0; i <= MAX_ROLE; i++) {
                SLOTS[i] = new Slot();
            }
            expireMs = EXPIRE_MS;
        }
    }
}

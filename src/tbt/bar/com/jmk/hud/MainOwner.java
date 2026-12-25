package com.jmk.hud;

import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud (AGPL-3.0, JMK clean-room): cross-process main cluster guidance ownership arbitration.
 *
 * HKMC_GPM (Android Auto, ROLE_AA=1), HKMC_DiPO (CarPlay, ROLE_CP=2), and HKMC_Navi_ExSL (stock navigation,
 * ROLE_NAVI=3) run in separate processes while sharing one NavigationCluster binder. A delayed teardown or blanking
 * call from an earlier owner must not wipe guidance already drawn by a newer owner (or a newer process instance).
 *
 * Protocol:
 *   - Shared volatile system property {@link #PROP_MAIN} ("sys.gen5w.hud.main", 18 B) carries a version-1 commit
 *     receipt (at most 90 UTF-8 bytes, within KitKat's 91-byte value cap):
 *       1;<role>;<pid>;<serial>;<elapsedMs>;<active>
 *     where active=1 means a real updateTBTInfo() write succeeded ({@link #commitSent(int)}) and active=0 means an
 *     authorized clear completed ({@link #commitCleared(int)}).
 *   - {@link #commitSent(int)} must be called strictly AFTER NavigationCluster.updateTBTInfo(...) returns without
 *     throwing. Connection notifications, heartbeats, or lane frames alone must NOT claim main ownership.
 *   - {@link #canClear(int)} acts as an additional veto gate before clearing cluster/HUD outputs:
 *       1. If the off-switch {@link #PROP_OFF} ("persist.gen5w.hud.owner.off", 27 B) is "1", arbitration is bypassed
 *          and {@code true} is returned (legacy unconditional clear behaviour preserved).
 *       2. Once a role observes any valid foreign receipt (different role, pid, serial, timestamp, or active=0) on
 *          {@link #PROP_MAIN}, that role latches permanent local retirement ({@code retired=true}) until this
 *          process executes a brand-new {@link #commitSent(int)}.
 *       3. If {@code SystemProperties.set()} failed when publishing our receipt ({@code unpublished=true}), the
 *          unchanged pre-write property value is tolerated, whereas any subsequent change to a different valid
 *          receipt retires the role.
 *       4. While {@link #PROP_MAIN} still holds our own receipt, it authorizes the clear whatever its age: a phone that was silent for longer than {@link #EXPIRE_MS} (a long stop)
 *          and then ends its guidance must not leave its last picture up. In every other case an own receipt older than {@link #EXPIRE_MS} is expired and cannot authorize a clear.
 *          To the others ({@link #activeRole()}) an owner whose process is gone is none at once (hud_ev, {@link Alive}); one silent that long is none only where that is not known.
 *
 * Integration calling conventions (for HKMC_GPM and HKMC_DiPO):
 *   - HKMC_GPM (Android Auto, role = MainOwner.ROLE_AA):
 *       1. Immediately after NavigationCluster.updateTBTInfo(...) succeeds:
 *            MainOwner.commitSent(MainOwner.ROLE_AA);
 *       2. At the top of releaseGuidance() / sendHudBlank() / clearHudExtras():
 *            if (!MainOwner.canClear(MainOwner.ROLE_AA)) return;
 *       3. Immediately after an authorized cluster clear completes:
 *            MainOwner.commitCleared(MainOwner.ROLE_AA);
 *       4. On silent stop() without prior onStatus(2): see {@link AaStopCleanup}.
 *   - HKMC_DiPO (CarPlay, role = MainOwner.ROLE_CP):
 *       1. Immediately after NavigationCluster.updateTBTInfo(...) succeeds:
 *            MainOwner.commitSent(MainOwner.ROLE_CP);
 *       2. Before clearing cluster/HUD outputs (jmkRelease / sendHudBlank / clearHudExtras / stale release):
 *            if (!MainOwner.canClear(MainOwner.ROLE_CP)) return;
 *       3. Immediately after an authorized cluster clear completes:
 *            MainOwner.commitCleared(MainOwner.ROLE_CP);
 *
 * Nothing here ever throws into stock code.
 */
public final class MainOwner {
    private static final String TAG = "JMKHUD";

    public static final int ROLE_NONE = 0;
    public static final int ROLE_AA = 1;
    public static final int ROLE_CP = 2;
    public static final int ROLE_NAVI = 3;

    /** Shared cross-process commit receipt property (18 bytes <= 31B). Volatile sys.* clears on reboot. */
    public static final String PROP_MAIN = "sys.gen5w.hud.main";
    /** Off-switch property (27 bytes <= 31B). "1" disables ownership arbitration and preserves legacy behaviour. */
    public static final String PROP_OFF = "persist.gen5w.hud.owner.off";

    public static final int VERSION = 1;
    public static final int MAX_VALUE_BYTES = 90;
    /** Maximum age of an active receipt before it is considered stale (3 minutes, matching Bar.EXPIRE_MS). */
    public static final long EXPIRE_MS = 180000L;
    /** Maximum tolerated forward clock skew for a parsed receipt timestamp. */
    public static final long FUTURE_SKEW_MS = 5000L;

    /** Parsed commit receipt token. Immutable value type. */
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

    /** Pluggable environment for deterministic JVM unit tests. */
    interface Env {
        /** Returns property string, "" if unset, or null if property read failed due to an error. */
        String getProp(String key);
        /** Sets property string; returns true if the call succeeded without throwing. */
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

    /** Returns true when the off-switch property is set to "1". */
    public static boolean isOff() {
        try {
            String v = env.getProp(PROP_OFF);
            return "1".equals(v);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Formats a version-1 receipt string, or null if arguments are invalid or exceed MAX_VALUE_BYTES. */
    public static String format(int role, int pid, long serial, long elapsedMs, boolean active) {
        if (!validRole(role) || pid <= 0 || serial <= 0L || elapsedMs < 0L) return null;
        String s = VERSION + ";" + role + ";" + pid + ";" + serial + ";" + elapsedMs + ";" + (active ? "1" : "0");
        if (s.length() > MAX_VALUE_BYTES) return null;
        return s;
    }

    /** Parses a version-1 receipt string; returns null on empty, malformed, or out-of-range tokens. */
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

    /** Reads and parses the current cross-process receipt, or null if unset/unreadable/malformed. */
    public static Receipt current() {
        try {
            String raw = env.getProp(PROP_MAIN);
            return parse(raw);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Records a successful main TBT draw for {@code role}.
     * Must be invoked strictly AFTER NavigationCluster.updateTBTInfo(...) returns without throwing.
     *
     * @return the committed Receipt, or null if role is invalid or arbitration is turned off
     */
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

    /**
     * Returns true if {@code role} is still the owner of the cluster main display and is allowed to clear it: its own receipt is the one in the property (at any age), or, when it
     * could not be published, unexpired with the property unchanged.
     *
     * When {@link #PROP_OFF} is "1", returns true unconditionally (legacy behaviour).
     */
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
                    // Property read failed transiently; fail-closed unless our own write was never published
                    // and nothing was previously published.
                    return sl.unpublished && (sl.beforePublish == null || sl.beforePublish.length() == 0);
                }
                if (raw.length() == 0) {
                    return sl.unpublished && (sl.beforePublish == null || sl.beforePublish.length() == 0);
                }
                Receipt cur = parse(raw);
                if (cur == null) {
                    // Unparseable garbage in prop: only tolerate if it is literally the unchanged pre-write string.
                    return sl.unpublished && raw.equals(sl.beforePublish);
                }
                if (sl.unpublished && raw.equals(sl.beforePublish)) {
                    return true;
                }
                // Observed a valid receipt that differs from ours (another role, newer pid, newer serial, or active=0).
                // Permanently retire this role until a fresh commitSent() occurs in this process.
                sl.retired = true;
                log("MainOwner: role=" + role + " retired by cur=" + cur.raw);
                return false;
            }
        } catch (Throwable t) {
            log("MainOwner: canClear failed: " + t);
            return false;
        }
    }

    /**
     * Records that an authorized cluster clear has completed for {@code role}, publishing an {@code active=0}
     * receipt so stale or duplicate clear paths see that guidance has ended.
     *
     * @return the cleared Receipt (active=false), or null if role did not hold active ownership or switch is off
     */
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

    /**
     * Drops local ownership state for {@code role} without writing to {@link #PROP_MAIN}.
     * Used when a local clear is vetoed or local teardown runs after another owner took over.
     */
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
            // nothing
        }
    }

    /** Returns true if this process locally recorded an active, non-retired receipt for {@code role}. */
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

    /** Returns true if {@code role} has been locally retired by observing a newer foreign receipt. */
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

    /**
     * Returns the currently active owner role from {@link #PROP_MAIN}, or {@link #ROLE_NONE} if unset, cleared (active=0), malformed, or if the off-switch is enabled.
     * hud_ev (6z.6): its process is gone = none, at once; it lives = the owner however long it has been silent. Not known, or hud_ev=0: none after {@link #EXPIRE_MS}, as before.
     * The receipt needs nothing new for it: it has the pid and the uptime it was written at, and a process that got the pid later started later. An older version reads and writes the same.
     */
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

    /**
     * Returns true when a phone projection process (AA or CP) currently holds an active receipt. The age stays the last limit here also for a process that lives: who asks this
     * (the restore, the junction pictures) takes the stock's own "a phone guides" beside it, which holds through any silence; a receipt that was never cleared must not keep the
     * stock's pictures away for good.
     */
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
            // nothing
        }
    }

    /** Tests only: reset all in-process slots and restore default expireMs. */
    static void resetForTest() {
        synchronized (LOCK) {
            for (int i = 0; i <= MAX_ROLE; i++) {
                SLOTS[i] = new Slot();
            }
            expireMs = EXPIRE_MS;
        }
    }
}

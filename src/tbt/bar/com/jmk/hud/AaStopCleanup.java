package com.jmk.hud;

import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

/**
 * jmk-autoplay-hud (AGPL-3.0, JMK clean-room): residual state, cache, and ownership cleanup when
 * GpmNaviTBTManager.stop() is entered without a prior onStatus(2) (silent Android Auto disconnect,
 * native focus switch, or stock navigation launch).
 *
 * Problem solved:
 *   When HKMC_GPM enters GpmNaviTBTManager.stop() -> destroy() without receiving NAVIGATION_STATUS_INACTIVE (2),
 *   mClusterService is cleared before releaseGuidance() ever runs. The last AA turn arrow, destination name,
 *   HUD list, and cross-process MainOwner receipt stay stranded on the cluster.
 *
 * Behaviour:
 *   1. Always cleans up GPM's local non-cluster caches/state (BarOut, Guide, Out step state) regardless of
 *      cross-process ownership.
 *   2. Checks the off-switch {@link #PROP_OFF} ("persist.gen5w.hud.aastop.off", 28 B <= 31B). When "1", skips
 *      synthetic inactive cleanup and preserves legacy stop() behaviour.
 *   3. Checks idempotency and liveness: if the manager is already inactive ({@code navLive == false}) or already
 *      cleaned for this guidance episode, does not emit a second blank.
 *   4. Checks {@link MainOwner#canClear(int)} for {@link MainOwner#ROLE_AA}:
 *        - If another owner (e.g., CarPlay or a newer GPM process) already took over the cluster, VETOES cluster
 *          clearing (preserves the new owner's guidance) and only revokes local ownership.
 *        - If AA still owns the cluster, executes the inactive cleanup (onStatus(2) -> releaseGuidance() + field
 *          resets) and commits {@link MainOwner#commitCleared(int)}.
 *
 * Integration calling conventions for HKMC_GPM (GpmNaviTBTManager.stop() entry, before destroy()):
 *   Option A (direct smali call to this.onStatus(2), zero reflection):
 *     1. At GpmNaviTBTManager.onStatus(1) / updateTBTInfo():
 *          AaStopCleanup.onGuidanceActive(this);
 *     2. At GpmNaviTBTManager.stop() entry (read mNavLive or AaStopCleanup.isManagerLive(this)):
 *          if (AaStopCleanup.shouldInvokeInactive(this, navLive)) {
 *              this.onStatus(2);
 *              AaStopCleanup.afterInactive(this);
 *          }
 *   Option B (single Java entry point):
 *     AaStopCleanup.onStop(this, navLive);   // invokes this.onStatus(2) via reflection when permitted
 *
 * Nothing here ever throws into stock code.
 */
public final class AaStopCleanup {
    private static final String TAG = "JMKHUD";

    /** Off-switch property (28 bytes <= 31B). "1" disables silent-stop cleanup and preserves legacy stop(). */
    public static final String PROP_OFF = "persist.gen5w.hud.aastop.off";

    public static final int STATUS_ACTIVE = 1;
    public static final int STATUS_INACTIVE = 2;

    public static final int OUTCOME_DISABLED = 0;
    public static final int OUTCOME_ALREADY_INACTIVE = 1;
    public static final int OUTCOME_VETOED_BY_OWNER = 2;
    public static final int OUTCOME_CLEANED = 3;
    public static final int OUTCOME_CLEAR_FAILED = 4;

    /** Pluggable callbacks for deterministic JVM unit tests. */
    interface Hooks {
        String getProp(String key);
        void clearLocalCaches(Object mgr);
        boolean canClearMain();
        void revokeLocalOwner();
        boolean invokeInactiveStatus(Object mgr);
        void commitMainCleared();
    }

    private static final class AndroidHooks implements Hooks {
        private Method propGetM;
        private boolean propResolved;

        @Override
        public String getProp(String key) {
            try {
                if (!propResolved) {
                    propResolved = true;
                    Class<?> sp = Class.forName("android.os.SystemProperties");
                    propGetM = sp.getMethod("get", String.class, String.class);
                }
                if (propGetM == null) return "";
                Object r = propGetM.invoke(null, key, "");
                return r == null ? "" : String.valueOf(r).trim();
            } catch (Throwable t) {
                return "";
            }
        }

        @Override
        public void clearLocalCaches(Object mgr) {
            invokeStaticNoArg("com.jmk.hud.BarOut", "end");
            invokeStaticNoArg("com.jmk.hud.Guide", "sessionEnd");
            invokeStaticNoArg("com.jmk.hud.Guide", "end");
            invokeStaticNoArg("com.jmk.hud.Out", "aaStepEnd");
        }

        @Override
        public boolean canClearMain() {
            return MainOwner.canClear(MainOwner.ROLE_AA);
        }

        @Override
        public void revokeLocalOwner() {
            MainOwner.revokeLocal(MainOwner.ROLE_AA);
        }

        @Override
        public boolean invokeInactiveStatus(Object mgr) {
            if (mgr == null) return false;
            try {
                Method m = mgr.getClass().getMethod("onStatus", int.class);
                m.invoke(mgr, Integer.valueOf(STATUS_INACTIVE));
                return true;
            } catch (Throwable t) {
                log("AaStopCleanup: onStatus(2) failed: " + t);
                return false;
            }
        }

        @Override
        public void commitMainCleared() {
            MainOwner.commitCleared(MainOwner.ROLE_AA);
        }

        private static void invokeStaticNoArg(String clsName, String methodName) {
            try {
                Class<?> k = Class.forName(clsName);
                Method m = k.getMethod(methodName);
                m.invoke(null);
            } catch (Throwable t) {
                // optional helper in minimal test builds
            }
        }
    }

    private static final Object LOCK = new Object();
    /** Weak map keyed by GpmNaviTBTManager instance: true once cleaned for the current guidance episode. */
    private static final WeakHashMap<Object, Boolean> CLEANED = new WeakHashMap<Object, Boolean>();

    static Hooks hooks = new AndroidHooks();
    static StringBuilder sink;

    private AaStopCleanup() {
    }

    /** Returns true when {@link #PROP_OFF} is set to "1". */
    public static boolean isOff() {
        try {
            return "1".equals(hooks.getProp(PROP_OFF));
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Marks a manager instance as having active guidance (called on onStatus(1) or updateTBTInfo),
     * re-arming silent-stop cleanup for the new guidance episode.
     */
    public static void onGuidanceActive(Object mgr) {
        try {
            if (mgr == null) return;
            synchronized (LOCK) {
                CLEANED.remove(mgr);
            }
        } catch (Throwable t) {
            // nothing
        }
    }

    /**
     * Marks a manager instance as having cleanly ended via normal onStatus(2) / releaseGuidance(),
     * preventing duplicate silent-stop cleanup when stop() arrives later.
     */
    public static void onNormalInactive(Object mgr) {
        try {
            if (mgr == null) return;
            synchronized (LOCK) {
                CLEANED.put(mgr, Boolean.TRUE);
            }
        } catch (Throwable t) {
            // nothing
        }
    }

    /**
     * Inspects stock GpmNaviTBTManager fields (mNavLive / mDisplayType / mChangedDistance) to determine
     * whether the manager still holds live guidance state.
     */
    public static boolean isManagerLive(Object mgr) {
        if (mgr == null) return false;
        try {
            Field live = findField(mgr.getClass(), "mNavLive");
            if (live != null) {
                live.setAccessible(true);
                Class<?> ft = live.getType();
                if (ft == boolean.class) {
                    if (live.getBoolean(mgr)) return true;
                } else if (ft == int.class) {
                    if (live.getInt(mgr) != 0) return true;
                }
            }
        } catch (Throwable t) {
            // fall through to displayType / distance check
        }
        try {
            Field dt = findField(mgr.getClass(), "mDisplayType");
            if (dt != null) {
                dt.setAccessible(true);
                if (dt.getInt(mgr) != 0) return true;
            }
            Field dist = findField(mgr.getClass(), "mChangedDistance");
            if (dist != null) {
                dist.setAccessible(true);
                if (dist.getFloat(mgr) > 0f) return true;
            }
        } catch (Throwable t) {
            // nothing
        }
        return false;
    }

    /**
     * Option A smali entry point: runs local cache cleanup, checks off-switch, idempotency, and MainOwner veto.
     *
     * @param mgr     GpmNaviTBTManager instance
     * @param navLive true if guidance is still live (e.g. mNavLive != 0 or {@link #isManagerLive(Object)})
     * @return true ONLY when the caller should invoke {@code mgr.onStatus(2)} followed by {@link #afterInactive(Object)}
     */
    public static boolean shouldInvokeInactive(Object mgr, boolean navLive) {
        try {
            hooks.clearLocalCaches(mgr);
            if (isOff()) {
                return false;
            }
            synchronized (LOCK) {
                if (mgr != null && Boolean.TRUE.equals(CLEANED.get(mgr))) {
                    return false;
                }
            }
            if (!navLive) {
                if (mgr != null) {
                    synchronized (LOCK) {
                        CLEANED.put(mgr, Boolean.TRUE);
                    }
                }
                return false;
            }
            if (!hooks.canClearMain()) {
                hooks.revokeLocalOwner();
                if (mgr != null) {
                    synchronized (LOCK) {
                        CLEANED.put(mgr, Boolean.TRUE);
                    }
                }
                log("AaStopCleanup: stop cluster clear vetoed by MainOwner");
                return false;
            }
            return true;
        } catch (Throwable t) {
            log("AaStopCleanup: shouldInvokeInactive error: " + t);
            return false;
        }
    }

    /**
     * Option A completion callback: called immediately after {@code mgr.onStatus(2)} returns when
     * {@link #shouldInvokeInactive(Object, boolean)} returned true.
     */
    public static void afterInactive(Object mgr) {
        try {
            hooks.commitMainCleared();
            if (mgr != null) {
                synchronized (LOCK) {
                    CLEANED.put(mgr, Boolean.TRUE);
                }
            }
            log("AaStopCleanup: silent stop cleanup completed");
        } catch (Throwable t) {
            log("AaStopCleanup: afterInactive error: " + t);
        }
    }

    /**
     * Option B single-call entry point: performs local cleanup, checks off-switch / idempotency / MainOwner,
     * and invokes {@code mgr.onStatus(2)} + {@code MainOwner.commitCleared(ROLE_AA)} when permitted.
     *
     * @return one of OUTCOME_* constants
     */
    public static int onStop(Object mgr, boolean navLive) {
        try {
            hooks.clearLocalCaches(mgr);
            if (isOff()) {
                return OUTCOME_DISABLED;
            }
            synchronized (LOCK) {
                if (mgr != null && Boolean.TRUE.equals(CLEANED.get(mgr))) {
                    return OUTCOME_ALREADY_INACTIVE;
                }
            }
            if (!navLive) {
                if (mgr != null) {
                    synchronized (LOCK) {
                        CLEANED.put(mgr, Boolean.TRUE);
                    }
                }
                return OUTCOME_ALREADY_INACTIVE;
            }
            if (!hooks.canClearMain()) {
                hooks.revokeLocalOwner();
                if (mgr != null) {
                    synchronized (LOCK) {
                        CLEANED.put(mgr, Boolean.TRUE);
                    }
                }
                log("AaStopCleanup: stop cluster clear vetoed by MainOwner");
                return OUTCOME_VETOED_BY_OWNER;
            }
            boolean ok = hooks.invokeInactiveStatus(mgr);
            if (!ok) {
                return OUTCOME_CLEAR_FAILED;
            }
            hooks.commitMainCleared();
            if (mgr != null) {
                synchronized (LOCK) {
                    CLEANED.put(mgr, Boolean.TRUE);
                }
            }
            log("AaStopCleanup: silent stop cleanup completed");
            return OUTCOME_CLEANED;
        } catch (Throwable t) {
            log("AaStopCleanup: onStop error: " + t);
            return OUTCOME_CLEAR_FAILED;
        }
    }

    private static Field findField(Class<?> cls, String name) {
        Class<?> k = cls;
        while (k != null && k != Object.class) {
            try {
                return k.getDeclaredField(name);
            } catch (NoSuchFieldException e) {
                k = k.getSuperclass();
            }
        }
        return null;
    }

    private static void log(String msg) {
        try {
            if (sink != null) sink.append(msg).append('\n');
            else Log.i(TAG, msg);
        } catch (Throwable t) {
            // nothing
        }
    }

    /** Tests only: clear cleaned manager tracking map. */
    static void resetForTest() {
        synchronized (LOCK) {
            CLEANED.clear();
        }
    }
}

package com.jmk.hud;

import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */




































public final class AaStopCleanup {
    private static final String TAG = "JMKHUD";


    public static final String PROP_OFF = "persist.gen5w.hud.aastop.off";

    public static final int STATUS_ACTIVE = 1;
    public static final int STATUS_INACTIVE = 2;

    public static final int OUTCOME_DISABLED = 0;
    public static final int OUTCOME_ALREADY_INACTIVE = 1;
    public static final int OUTCOME_VETOED_BY_OWNER = 2;
    public static final int OUTCOME_CLEANED = 3;
    public static final int OUTCOME_CLEAR_FAILED = 4;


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

            }
        }
    }

    private static final Object LOCK = new Object();

    private static final WeakHashMap<Object, Boolean> CLEANED = new WeakHashMap<Object, Boolean>();

    static Hooks hooks = new AndroidHooks();
    static StringBuilder sink;

    private AaStopCleanup() {
    }


    public static boolean isOff() {
        try {
            return "1".equals(hooks.getProp(PROP_OFF));
        } catch (Throwable t) {
            return false;
        }
    }





    public static void onGuidanceActive(Object mgr) {
        try {
            if (mgr == null) return;
            synchronized (LOCK) {
                CLEANED.remove(mgr);
            }
            AaOemMuteHost.onGuidanceActive(mgr);
            if (IgpeDiag.diagOn()) {
                int dt = 0;
                float dist = 0f;
                try {
                    Field fdt = findField(mgr.getClass(), "mDisplayType");
                    if (fdt != null) { fdt.setAccessible(true); dt = fdt.getInt(mgr); }
                    Field fdi = findField(mgr.getClass(), "mChangedDistance");
                    if (fdi != null) { fdi.setAccessible(true); dist = fdi.getFloat(mgr); }
                } catch (Throwable ignored) { }
                IgpeDiag.logTbt("updateTBTInfo", dt, 0, dist, 0f, 0);
            }
            if (IgpeDiag.subOn()) {
                try {
                    Object cluster = readFieldObj(mgr, "mClusterService");
                    int remOk = readFieldInt(mgr, "mRemainOk", 0);
                    int remWhole = readFieldInt(mgr, "mRemainWhole", 0);
                    int remFrac = readFieldInt(mgr, "mRemainFrac", 0);
                    int remUnit = readFieldInt(mgr, "mRemainUnit", -1);
                    int subReady = readFieldInt(mgr, "mSubReady", 0);
                    int subHour = readFieldInt(mgr, "mSubHour", -1);
                    int subMin = readFieldInt(mgr, "mSubMin", -1);
                    int tripSec = readFieldInt(mgr, "mTripSeconds", -1);
                    float remDist = remOk != 0 ? (remWhole + remFrac / 10.0f) : 0f;
                    boolean hasDist = remOk != 0 && remDist > 0f;
                    int remMin = tripSec > 0 ? (tripSec / 60) : -1;
                    boolean hasEta = (subReady != 0 && (subHour >= 0 || subMin >= 0)) || remMin >= 0;
                    IgpeDiag.sendTbtSubIfPhone(cluster, remDist, remUnit, subReady != 0 ? subHour : -1,
                            subReady != 0 ? subMin : -1, remMin, hasDist, hasEta);
                } catch (Throwable ignored) { }
            }
        } catch (Throwable t) {

        }
    }

    public static void onNormalInactive(Object mgr) {
        try {
            if (mgr == null) return;
            synchronized (LOCK) {
                CLEANED.put(mgr, Boolean.TRUE);
            }
            AaOemMuteHost.onInactive(mgr, "inactive");
        } catch (Throwable t) {

        }
    }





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

        }
        return false;
    }








    public static boolean shouldInvokeInactive(Object mgr, boolean navLive) {
        try {
            AaOemMuteHost.onInactive(mgr, "stop");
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

    private static Object readFieldObj(Object obj, String name) {
        try {
            Field f = findField(obj.getClass(), name);
            if (f == null) return null;
            f.setAccessible(true);
            return f.get(obj);
        } catch (Throwable t) {
            return null;
        }
    }

    private static int readFieldInt(Object obj, String name, int def) {
        try {
            Field f = findField(obj.getClass(), name);
            if (f == null) return def;
            f.setAccessible(true);
            return f.getInt(obj);
        } catch (Throwable t) {
            return def;
        }
    }

    private static void log(String msg) {
        try {
            if (sink != null) sink.append(msg).append('\n');
            else Log.i(TAG, msg);
        } catch (Throwable t) {

        }
    }


    static void resetForTest() {
        synchronized (LOCK) {
            CLEANED.clear();
        }
    }
}

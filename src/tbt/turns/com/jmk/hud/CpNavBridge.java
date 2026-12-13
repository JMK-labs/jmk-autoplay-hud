package com.jmk.hud;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;

/**
 * Clean-room reflection bridge wiring {@link CpTurn}, {@link CpJunction}, and {@link MainOwner}
 * into {@code HKMC_DiPO.bridge} without introducing obfuscated class references into new classes
 * (keeps V039/V040 porter {@code refs_differ == 0} and {@code unverified == 0}).
 */
public final class CpNavBridge {

    private static final Object LOCK = new Object();

    private static int[] lastNearToken;
    private static int[] lastNearPair;

    private static int lastLaneSetIndex = -1;
    private static CpJunction.Lane[] lastLanes;

    private static volatile Field fLeafiaAngle;
    private static volatile boolean fLeafiaAngleTried;
    private static volatile Method mExactMeters;
    private static volatile boolean mExactMetersTried;
    private static volatile Method mNearWindow;
    private static volatile boolean mNearWindowTried;
    private static volatile Field fRawLanesIdx;
    private static volatile boolean fRawLanesIdxTried;
    private static volatile Method mRawStatus;
    private static volatile Method mRawAngles;
    private static volatile Method mRawHl;
    private static volatile boolean mRawTried;
    private static volatile Method mCluDataNew14;
    private static volatile boolean mCluDataNew14Tried;
    private static volatile Method mJmkAm;
    private static volatile boolean mJmkAmTried;
    private static volatile Method mJmkBd;
    private static volatile Method mJmkAr;
    private static volatile boolean mJmkCTried;
    private static volatile Method mJmkFields;
    private static volatile boolean mJmkFieldsTried;

    private CpNavBridge() {
    }

    @SuppressWarnings("rawtypes")
    private static Map readAm(Object u) {
        if (u == null) return null;
        if (!mJmkAmTried) {
            mJmkAmTried = true;
            try {
                Class<?> cls = u.getClass();
                Method m = cls.getMethod("jmkAm", cls);
                mJmkAm = m;
            } catch (Throwable ignored) {
            }
        }
        Method m = mJmkAm;
        if (m == null) return null;
        try {
            Object v = m.invoke(null, u);
            return (v instanceof Map) ? (Map) v : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void ensureCMethods(Object c) {
        if (mJmkCTried || c == null) return;
        mJmkCTried = true;
        try {
            Class<?> cls = c.getClass();
            mJmkBd = cls.getMethod("jmkBd", cls);
            mJmkAr = cls.getMethod("jmkAr", cls);
        } catch (Throwable ignored) {
        }
    }

    private static int[] readBd(Object c) {
        ensureCMethods(c);
        Method m = mJmkBd;
        if (m == null || c == null) return null;
        try {
            Object v = m.invoke(null, c);
            return (v instanceof int[]) ? (int[]) v : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int readAr(Object c) {
        ensureCMethods(c);
        Method m = mJmkAr;
        if (m == null || c == null) return 0;
        try {
            Object v = m.invoke(null, c);
            return (v instanceof Number) ? ((Number) v).intValue() : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static int[] readManFields(Object man) {
        if (man == null) return null;
        if (!mJmkFieldsTried) {
            mJmkFieldsTried = true;
            try {
                Class<?> cls = man.getClass();
                Method m = cls.getMethod("jmkFields", cls);
                mJmkFields = m;
            } catch (Throwable ignored) {
            }
        }
        Method m = mJmkFields;
        if (m == null) return null;
        try {
            Object v = m.invoke(null, man);
            return (v instanceof int[] && ((int[]) v).length >= 5) ? (int[]) v : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @SuppressWarnings("rawtypes")
    private static Map getLeafiaAngleMap() {
        if (!fLeafiaAngleTried) {
            fLeafiaAngleTried = true;
            try {
                Class<?> cls = Class.forName("com.leafia.kr.LeafiaCpStandard");
                Field f = cls.getDeclaredField("ANGLE");
                f.setAccessible(true);
                fLeafiaAngle = f;
            } catch (Throwable ignored) {
            }
        }
        Field f = fLeafiaAngle;
        if (f == null) return null;
        try {
            Object m = f.get(null);
            return (m instanceof Map) ? (Map) m : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int readExactMeters(Object c) {
        if (c == null) return -1;
        if (!mExactMetersTried) {
            mExactMetersTried = true;
            try {
                Class<?> cls = Class.forName("com.leafia.kr.LeafiaCpStandard");
                Method m = cls.getDeclaredMethod("exactMeters", Object.class);
                m.setAccessible(true);
                mExactMeters = m;
            } catch (Throwable ignored) {
            }
        }
        Method m = mExactMeters;
        if (m == null) return -1;
        try {
            Object v = m.invoke(null, c);
            return (v instanceof Number) ? ((Number) v).intValue() : -1;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private static int readNearWindow() {
        if (!mNearWindowTried) {
            mNearWindowTried = true;
            try {
                Class<?> cls = Class.forName("com.jmk.hud.Near");
                Method m = cls.getDeclaredMethod("window");
                m.setAccessible(true);
                mNearWindow = m;
            } catch (Throwable ignored) {
            }
        }
        Method m = mNearWindow;
        if (m != null) {
            try {
                Object v = m.invoke(null);
                if (v instanceof Number) return ((Number) v).intValue();
            } catch (Throwable ignored) {
            }
        }
        return 1050;
    }

    private static int readRawLanesIdx() {
        if (!fRawLanesIdxTried) {
            fRawLanesIdxTried = true;
            try {
                Class<?> cls = Class.forName("com.jmk.hud.RawLanes");
                Field f = cls.getDeclaredField("idx");
                f.setAccessible(true);
                fRawLanesIdx = f;
            } catch (Throwable ignored) {
            }
        }
        Field f = fRawLanesIdx;
        if (f == null) return -1;
        try {
            return f.getInt(null);
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private static void ensureRawMethods() {
        if (mRawTried) return;
        mRawTried = true;
        try {
            Class<?> cls = Class.forName("com.jmk.hud.RawLanes");
            mRawStatus = cls.getMethod("status", int.class);
            mRawAngles = cls.getMethod("angles", int.class);
            mRawHl = cls.getMethod("hl", int.class);
        } catch (Throwable ignored) {
        }
    }

    private static void sendClu14(Object ak, int a, int b, int c, int d, int e) {
        if (ak == null) return;
        if (!mCluDataNew14Tried) {
            mCluDataNew14Tried = true;
            try {
                Method m = ak.getClass().getMethod("updateCluDataNew_14",
                        int.class, int.class, int.class, int.class, int.class);
                mCluDataNew14 = m;
            } catch (Throwable ignored) {
            }
        }
        Method m = mCluDataNew14;
        if (m == null) return;
        try {
            m.invoke(ak, Integer.valueOf(a), Integer.valueOf(b),
                    Integer.valueOf(c), Integer.valueOf(d), Integer.valueOf(e));
        } catch (Throwable ignored) {
        }
    }

    @SuppressWarnings("rawtypes")
    private static CpTurn.Facts extractFacts(Object u, Object id, Object c) {
        if (u == null || !(id instanceof Integer) || c == null) return null;
        try {
            Map amMap = readAm(u);
            if (amMap == null) return null;
            Object innerObj = amMap.get(id);
            if (!(innerObj instanceof Map)) return null;
            int[] bd = readBd(c);
            if (bd == null || bd.length == 0 || bd[0] < 0) return null;
            int idx = bd[0];
            Object man = ((Map) innerObj).get(Integer.valueOf(idx));
            if (man == null) return null;
            int[] mf = readManFields(man);
            if (mf == null) return null;
            int dm = mf[0];
            int dr = mf[1];
            int ds = mf[2];
            int du = mf[3];
            int routeState = readAr(c);

            int anglePresence;
            Map angleMap = getLeafiaAngleMap();
            if (angleMap == null) {
                anglePresence = CpTurn.ANGLE_ERROR;
            } else {
                Object raw = angleMap.get(man);
                if (raw instanceof Integer) {
                    anglePresence = (((Integer) raw).intValue() == du)
                            ? CpTurn.ANGLE_PRESENT : CpTurn.ANGLE_ERROR;
                } else if (raw == null && du == 0) {
                    anglePresence = CpTurn.ANGLE_MISSING;
                } else {
                    anglePresence = CpTurn.ANGLE_ERROR;
                }
            }
            return new CpTurn.Facts(man, ((Integer) id).intValue(), idx,
                    dm, dr, ds, routeState, du, anglePresence);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Hook in e/u.a(...) right after LeafiaCpStandard.projection and before TurnsOut.cpFar. */
    public static int cpProjection(Object u, Object id, Object c, int tableIcon, int legacyIcon) {
        try {
            CpTurn.Facts f = extractFacts(u, id, c);
            return CpTurn.projection(u, f, tableIcon, legacyIcon, f != null);
        } catch (Throwable ignored) {
            return legacyIcon;
        }
    }

    /** Hook in LeafiaCpStandard.format(...) right after nativeTurn and before TurnsOut.cpNear. */
    public static int[] cpNear(Object u, Object id, Object c, int[] legacyNear) {
        try {
            CpTurn.Facts f = extractFacts(u, id, c);
            int[] res = CpTurn.near(u, f, legacyNear, f != null);
            synchronized (LOCK) {
                lastNearToken = res;
                lastNearPair = (res != null && res.length >= 2) ? new int[]{res[0], res[1]} : null;
            }
            return res;
        } catch (Throwable ignored) {
            return legacyNear;
        }
    }

    /** Hook in e/u.applyLanes(...) right after RawLanes.decode(msg) returns >= 0. */
    public static void onLanesDecoded(int count) {
        try {
            if (count <= 0) {
                synchronized (LOCK) {
                    lastLanes = null;
                    lastLaneSetIndex = -1;
                }
                return;
            }
            ensureRawMethods();
            if (mRawStatus == null || mRawAngles == null || mRawHl == null) return;
            int n = Math.min(count, 8);
            CpJunction.Lane[] arr = new CpJunction.Lane[n];
            for (int i = 0; i < n; i++) {
                int st = ((Integer) mRawStatus.invoke(null, Integer.valueOf(i))).intValue();
                int[] ang = (int[]) mRawAngles.invoke(null, Integer.valueOf(i));
                int[] hl = (int[]) mRawHl.invoke(null, Integer.valueOf(i));
                arr[i] = CpJunction.laneFromRaw(st, ang, hl);
            }
            int idx = readRawLanesIdx();
            synchronized (LOCK) {
                lastLanes = arr;
                lastLaneSetIndex = idx;
            }
        } catch (Throwable ignored) {
        }
    }

    /** Hook in e/u.a(...) right after NavigationCluster.updateTBTInfo(...) returns. */
    public static void onTbtSent(Object u, int farIcon) {
        try {
            MainOwner.commitSent(MainOwner.ROLE_CP);
        } catch (Throwable ignored) {
        }
        try {
            int[] tok;
            int[] pair;
            synchronized (LOCK) {
                tok = lastNearToken;
                pair = lastNearPair;
                lastNearToken = null;
                lastNearPair = null;
            }
            CpTurn.onSent(u, tok, farIcon, pair);
        } catch (Throwable ignored) {
        }
    }

    /** Hook in e/u.a(...) right after sendAhead(id, c). */
    @SuppressWarnings("rawtypes")
    public static void onAfterSendAhead(Object u, Object id, Object c, Object ak) {
        if (u == null || !(id instanceof Integer) || c == null || ak == null) return;
        try {
            Map amMap = readAm(u);
            if (amMap == null) return;
            Object innerObj = amMap.get(id);
            if (!(innerObj instanceof Map)) return;
            Map maneuvers = (Map) innerObj;
            int[] bd = readBd(c);
            if (bd == null || bd.length == 0 || bd[0] < 0) return;
            int curIdx = bd[0];
            Object cur = maneuvers.get(Integer.valueOf(curIdx));
            if (cur == null) return;
            int[] curFields = readManFields(cur);
            if (curFields == null) return;
            int routeState = readAr(c);
            int curType = curFields[0];
            int nextType = -1;
            if (bd.length >= 2 && bd[1] >= 0) {
                Object nxt = maneuvers.get(Integer.valueOf(bd[1]));
                int[] nxtFields = readManFields(nxt);
                if (nxtFields != null) nextType = nxtFields[0];
            }
            int linkedLaneIndex = curFields[4];
            int meters = readExactMeters(c);
            int window = readNearWindow();

            CpJunction.Lane[] lanes;
            int laneSetIdx;
            synchronized (LOCK) {
                lanes = lastLanes;
                laneSetIdx = lastLaneSetIndex;
            }
            CpJunction.Action act = CpJunction.evaluate(
                    curIdx, routeState, curType, nextType,
                    meters, window, linkedLaneIndex, laneSetIdx, lanes);
            if (act.kind == CpJunction.ACTION_SHOW) {
                sendClu14(ak, act.imageA, act.imageB, CpJunction.RESERVED_C, 0, 0);
                if (!CpJunction.markSent(act.epoch, curIdx, act.imageA, act.imageB,
                        laneSetIdx, act.laneSignature, nextType)) {
                    sendClu14(ak, CpJunction.CLEAR_VAL, CpJunction.CLEAR_VAL, CpJunction.RESERVED_C, 0, 0);
                }
            } else if (act.kind == CpJunction.ACTION_CLEAR) {
                sendClu14(ak, CpJunction.CLEAR_VAL, CpJunction.CLEAR_VAL, CpJunction.RESERVED_C, 0, 0);
            }
        } catch (Throwable ignored) {
        }
    }

    /** Hook in e/u.clearHudExtras(): clears CpJunction latch and sends 65535 clear if it was shown. */
    public static void clearJunction(Object ak) {
        try {
            if (CpJunction.clear() && ak != null) {
                sendClu14(ak, CpJunction.CLEAR_VAL, CpJunction.CLEAR_VAL, CpJunction.RESERVED_C, 0, 0);
            }
        } catch (Throwable ignored) {
        }
    }

    /** Hook in e/c.ad() right after LeafiaCpStandard.routeReset(this). */
    public static void onRouteReset() {
        try {
            CpTurn.onRouteReset(null);
            CpJunction.clear();
            synchronized (LOCK) {
                lastNearToken = null;
                lastNearPair = null;
                lastLanes = null;
                lastLaneSetIndex = -1;
            }
        } catch (Throwable ignored) {
        }
    }

    /** Hook in e/m.onSessionFinalized(...). */
    public static void onSessionEnd() {
        try {
            CpTurn.onSessionEnd();
            CpJunction.clear();
            synchronized (LOCK) {
                lastNearToken = null;
                lastNearPair = null;
                lastLanes = null;
                lastLaneSetIndex = -1;
            }
        } catch (Throwable ignored) {
        }
    }
}

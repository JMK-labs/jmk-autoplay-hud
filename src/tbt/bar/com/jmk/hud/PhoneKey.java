package com.jmk.hud;

import com.hkmc.mode.ModeKeyListener;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud 0.6.9 (AGPL-3.0, as this package; JMK's own code).
 * 500 ms DOWN->UP pair gate for the steering wheel physical CALL key (KEYCODE_CALL = 5).
 *
 * Installed by wrapping GalReceiverService.mModeKeyListener in GalReceiverService.onCreate()
 * before registerModeKeyListener(), so it works identically regardless of whether stock compiles
 * the anonymous ModeKeyListener as GalReceiverService$6 (V039) or GalReceiverService$7 (V040).
 *
 * Sends KEYCODE_TEL (0x10004) exactly once on a matched short tap (0 <= elapsed < 500 ms) from
 * the same listener with flags == 0, when AA is active/visible, call state is idle, rear camera
 * is off, and the Bluetooth HFP proxy (BluetoothHfDevice) is actually present.
 * Any non-zero flag, mismatched listener, duplicate UP, timeout >= 500 ms, missing HFP proxy,
 * or session disconnect clears pending state and emits nothing.
 *
 * Off-switch: persist.gen5w.hud.callkey.off=1 delegates directly to the stock listener.
 */
public final class PhoneKey {
    static final String P_OFF = "persist.gen5w.hud.callkey.off";
    static final long WINDOW_NS = 500000000L; // 500 ms
    static final int KEYCODE_CALL = 5;
    static final int KEYCODE_TEL = 0x10004;
    static final int ACTION_DOWN = 0;
    static final int ACTION_UP = 1;
    static final int RESULT_STOCK = -1;
    static final int RESULT_IGNORE = 0;
    static final int RESULT_SEND = 1;

    private static final String HFP_CLASS = "com.broadcom.bt.hfdevice.BluetoothHfDevice";
    private static final String NO_VR_KEY_FEATURE = "com.mobis.hardware.key.no_vrkey";
    private static final String P_STEP_SPEC = "ro.product.opt.stepofspec";

    interface Prop {
        String get(String key);
    }

    interface Clock {
        long nanoTime();
    }

    static volatile Prop prop;
    static volatile Clock clock;

    private static final Object LOCK = new Object();
    private static Object pressedBy;
    private static long pressedAtNs;

    private static volatile Class<?> cachedBtClass;
    private static volatile Field cachedHfpField;

    private PhoneKey() { }

    static boolean isOff() {
        return "1".equals(readProp(P_OFF));
    }

    private static String readProp(String key) {
        Prop p = prop;
        if (p != null) {
            String v = p.get(key);
            return v == null ? "" : v.trim();
        }
        try {
            Method g = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class);
            String v = (String) g.invoke(null, key, "");
            return v == null ? "" : v.trim();
        } catch (Throwable t) {
            return "";
        }
    }

    private static int stepOfSpec() {
        String v = readProp(P_STEP_SPEC);
        if (v.length() == 0) return 0;
        try {
            return Integer.parseInt(v);
        } catch (Throwable t) {
            return 0;
        }
    }

    private static long nowNs() {
        Clock c = clock;
        return c != null ? c.nanoTime() : System.nanoTime();
    }

    /** Clears any pending DOWN state (called on session disconnect, flagged keys, or tests). */
    public static void clear() {
        synchronized (LOCK) {
            pressedBy = null;
            pressedAtNs = 0L;
        }
    }

    /** Clears pending state immediately when any non-zero key flag arrives on KEYCODE_CALL. */
    public static void onFlags(int flags) {
        if (flags != 0) clear();
    }

    /**
     * Wraps GalReceiverService.mModeKeyListener once during onCreate() before registration.
     * Never throws; if anything fails, leaves the stock listener intact.
     */
    public static void wrapListener(Object service) {
        if (service == null) return;
        try {
            Field f = findField(service.getClass(), "mModeKeyListener");
            if (f == null) return;
            Object cur = f.get(service);
            if (!(cur instanceof ModeKeyListener) || (cur instanceof Wrap)) return;
            f.set(service, new Wrap((ModeKeyListener) cur, service));
        } catch (Throwable t) {
            // fail-safe: leave stock listener intact
        }
    }

    /**
     * ModeKeyListener delegating wrapper implementing every ModeKeyListener callback.
     */
    static final class Wrap extends ModeKeyListener {
        private final ModeKeyListener orig;
        private final Object service;

        Wrap(ModeKeyListener orig, Object service) {
            this.orig = orig;
            this.service = service;
        }

        public void onAllKeyForService(int action, int flags, int deviceId, int keyCode, int scanCode, int metaState, int repeatCount, boolean isViewHandled) {
            orig.onAllKeyForService(action, flags, deviceId, keyCode, scanCode, metaState, repeatCount, isViewHandled);
        }

        public void onKey(int action, int flags, int deviceId, int keyCode, int scanCode, int metaState, int repeatCount) {
            orig.onKey(action, flags, deviceId, keyCode, scanCode, metaState, repeatCount);
        }

        public void onKeyLock(boolean isLock) {
            orig.onKeyLock(isLock);
        }

        public void onKeyStuck(String deviceName, boolean isStuck) {
            orig.onKeyStuck(deviceName, isStuck);
        }

        public void onKeySwap(boolean isSwap) {
            orig.onKeySwap(isSwap);
        }

        public void onRSELock(int rseCode) {
            orig.onRSELock(rseCode);
        }

        public void onKeyForService(int action, int flags, int deviceId, int keyCode, int scanCode, int metaState, int repeatCount, boolean isViewHandled) {
            if (keyCode != KEYCODE_CALL) {
                orig.onKeyForService(action, flags, deviceId, keyCode, scanCode, metaState, repeatCount, isViewHandled);
                return;
            }
            if (isOff()) {
                clear();
                orig.onKeyForService(action, flags, deviceId, keyCode, scanCode, metaState, repeatCount, isViewHandled);
                return;
            }
            if (flags != 0 || isViewHandled || invokeBool(service, "isGpmNotActivated", true) || hasNoVrKeyFeature()) {
                clear();
                orig.onKeyForService(action, flags, deviceId, keyCode, scanCode, metaState, repeatCount, isViewHandled);
                return;
            }
            Object cm = getFieldQuiet(service, "mConnectionManager");
            boolean ready = cm != null
                    && invokeBoolArg(service, "isCurrentGpmMode", false, false)
                    && hasCallMonitor(service)
                    && invokeInt(service, "getBtCallStatusFromBluetoothExplorer", -1) == 0
                    && !isRearCamera(service);
            if (!ready) {
                clear();
                orig.onKeyForService(action, flags, deviceId, keyCode, scanCode, metaState, repeatCount, isViewHandled);
                return;
            }
            boolean gsaTerminated = invokeBool(service, "isGSATerminated", true);
            if (!gsaTerminated) {   // audit D-09: the assistant is open: the key is the stock's alone (0x54, and below stepofspec 31 its own 0x10004): ours came on top of it
                clear();
                orig.onKeyForService(action, flags, deviceId, keyCode, scanCode, metaState, repeatCount, isViewHandled);
                return;
            }
            // On stepofspec >= 31 stock never sends 0x10004, so delegating is safe. On stepofspec < 31
            // skip stock so it does not emit an ungated raw 0x10004 on DOWN/UP.
            if (stepOfSpec() >= 31) {
                orig.onKeyForService(action, flags, deviceId, keyCode, scanCode, metaState, repeatCount, isViewHandled);
            }
            int res = step(orig, true, action, flags, nowNs());
            if (res == RESULT_SEND) {
                sendKey(cm, KEYCODE_TEL);
            }
        }
    }

    /**
     * Direct decision helper (useful for unit tests and callers).
     * Returns RESULT_STOCK (-1) when switched off, RESULT_IGNORE (0) to suppress/wait,
     * or RESULT_SEND (1) to send KEYCODE_TEL (0x10004) once. Never throws.
     */
    public static int onIdleCallKey(Object listener, Object service, int action, int flags) {
        try {
            if (isOff()) {
                clear();
                return RESULT_STOCK;
            }
            if (flags != 0) {
                clear();
                return RESULT_IGNORE;
            }
            boolean monitor = hasCallMonitor(service);
            return step(listener, monitor, action, flags, nowNs());
        } catch (Throwable t) {
            clear();
            return RESULT_IGNORE;
        }
    }

    /** Pure state-machine step (unit-testable directly with synthetic clock and monitor flag). */
    static int step(Object listener, boolean hasCallMonitor, int action, int flags, long nowNs) {
        synchronized (LOCK) {
            if (flags != 0 || listener == null || !hasCallMonitor) {
                pressedBy = null;
                pressedAtNs = 0L;
                return RESULT_IGNORE;
            }
            if (action == ACTION_DOWN) {
                pressedBy = listener;
                pressedAtNs = nowNs;
                return RESULT_IGNORE;
            }
            if (action == ACTION_UP) {
                Object prev = pressedBy;
                long down = pressedAtNs;
                pressedBy = null;
                pressedAtNs = 0L;
                if (prev == listener) {
                    long elapsed = nowNs - down;
                    if (elapsed >= 0L && elapsed < WINDOW_NS) {
                        return RESULT_SEND;
                    }
                }
                return RESULT_IGNORE;
            }
            pressedBy = null;
            pressedAtNs = 0L;
            return RESULT_IGNORE;
        }
    }

    /**
     * Verifies GalReceiverService.mBluetoothExplorer has a non-null BluetoothHfDevice field
     * (matched by field type name rather than obfuscated field name for firmware portability).
     */
    static boolean hasCallMonitor(Object service) {
        if (service == null) return false;
        try {
            Object bt = getFieldQuiet(service, "mBluetoothExplorer");
            if (bt == null) return false;
            Field hf = findHfpField(bt.getClass());
            return hf != null && hf.get(bt) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean hasNoVrKeyFeature() {
        try {
            Method m = Class.forName("com.hkmc.Feature").getMethod("hasFeature", String.class);
            Object r = m.invoke(null, NO_VR_KEY_FEATURE);
            return Boolean.TRUE.equals(r);
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean isRearCamera(Object service) {
        try {
            Object mm = getFieldQuiet(service, "mModeManager");
            if (mm == null) return false;
            boolean rear = invokeBool(mm, "isRearViewOn", false);
            if (!rear) return false;
            Object utils = getFieldQuiet(service, "mUtils");
            if (utils != null) {
                Object pgs = getFieldQuiet(utils, "mPgsManager");
                if (pgs != null && invokeBool(pgs, "isFrontViewOn", false)) {
                    return false;
                }
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void sendKey(Object connMgr, int keyCode) {
        try {
            Method m = connMgr.getClass().getMethod("sessionSendKeyEvent", int.class);
            m.invoke(connMgr, Integer.valueOf(keyCode));
        } catch (Throwable t) {
            // never worth a crash
        }
    }

    private static boolean invokeBool(Object obj, String name, boolean def) {
        try {
            Method m = obj.getClass().getMethod(name);
            Object r = m.invoke(obj);
            return r instanceof Boolean ? ((Boolean) r).booleanValue() : def;
        } catch (Throwable t) {
            return def;
        }
    }

    private static boolean invokeBoolArg(Object obj, String name, boolean arg, boolean def) {
        try {
            Method m = obj.getClass().getMethod(name, boolean.class);
            Object r = m.invoke(obj, Boolean.valueOf(arg));
            return r instanceof Boolean ? ((Boolean) r).booleanValue() : def;
        } catch (Throwable t) {
            return def;
        }
    }

    private static int invokeInt(Object obj, String name, int def) {
        try {
            Method m = obj.getClass().getMethod(name);
            Object r = m.invoke(obj);
            return r instanceof Integer ? ((Integer) r).intValue() : def;
        } catch (Throwable t) {
            return def;
        }
    }

    private static Object getFieldQuiet(Object obj, String name) {
        if (obj == null) return null;
        try {
            Field f = findField(obj.getClass(), name);
            return f != null ? f.get(obj) : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Field findField(Class<?> cls, String name) {
        for (Class<?> c = cls; c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
                // search superclass
            }
        }
        return null;
    }

    private static Field findHfpField(Class<?> cls) {
        if (cachedBtClass == cls) return cachedHfpField;
        Field found = null;
        for (Class<?> c = cls; c != null && found == null; c = c.getSuperclass()) {
            Field[] fs = c.getDeclaredFields();
            for (int i = 0; i < fs.length; i++) {
                if (HFP_CLASS.equals(fs[i].getType().getName())) {
                    fs[i].setAccessible(true);
                    found = fs[i];
                    break;
                }
            }
        }
        cachedHfpField = found;
        cachedBtClass = cls;
        return found;
    }

    /** Test seam */
    static void reset() {
        clear();
        cachedBtClass = null;
        cachedHfpField = null;
    }
}

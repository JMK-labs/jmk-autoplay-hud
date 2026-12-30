package com.jmk.hud;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud (AGPL-3.0, JMK clean-room; Issue #61 4b, PROCESS-FLOWS 6z.11):
 * Idempotent {@code BluetoothHfDevice.registerBroadCastEventHandler} re-registration in {@code HKMC_GPM}
 * when {@code BTCM_HFP_STATE_CHANGED} arrives with {@code CONNECTED (2)} (and deferred to main Looper when
 * AA session/call ends).
 *
 * <p>Why: on boot races where {@code HKMC_GPM} registers before {@code HfDeviceService} is ready (or the
 * remote {@code IBluetoothHfDevice} proxy dies / unbinds), {@code onMobisBTCallStatus} callbacks are lost.
 *
 * <p>Safety invariants:
 * <ul>
 *   <li>Kill-switch {@link #PROP_OFF} ({@code persist.gen5w.hud.gbtr.off}, 26 B &le; 31 B KitKat limit;
 *       server flag {@code hud_gpm_bt_rereg=0} sets {@code "1"}, default ON via {@code flag_get}).</li>
 *   <li>Runs ONLY when {@code !isGpmActivated()} (status != 6) AND idle ({@code getMobisBTStatus(10) == 0}).
 *       Otherwise defers until AA session ends ({@code GalConnectionSession.finalizeGal} after {@code clearSession},
 *       {@code GalReceiverService.setGpmStatus(status != 6)}) or call returns to IDLE ({@code onMobisBTCallStatus(0)}).</li>
 *   <li>Deferred runs are ALWAYS posted to the main {@link Looper} ({@link Ops#postMain}) so BT calls never
 *       execute synchronously on Binder threads or inside caller locks.</li>
 *   <li>Dead/unbound proxy detection inspects {@code BluetoothHfDevice.mService} BY NAME (never the earlier
 *       local-binder field {@code mBluetoothStateChangeCallback}); {@code mService == null} or
 *       {@code !mService.asBinder().isBinderAlive()} is treated as dead.</li>
 *   <li>Closing a dead/unbound proxy calls {@code BluetoothHfDevice.closeProxy()} directly (since stock
 *       {@code BluetoothAdapter.closeProfileProxy(100, ...)} is a no-op on this firmware) AND explicitly
 *       unbinds {@code mConnection} from {@code mContext} if {@code mService} was already {@code null}
 *       (since stock {@code closeProxy()} skips {@code unbindService} when {@code mService == null}).</li>
 *   <li>Logs {@code rereg-sent} on registration and {@code rereg-confirmed} only when a real
 *       {@code onMobisBTCallStatus} callback subsequently arrives.</li>
 * </ul>
 *
 * <p>Rule 14 hook answers:
 * (1) Looper: {@code sink/e/e.onReceive} runs on main thread; deferred triggers ({@code finalizeGal},
 *     {@code setGpmStatus}, {@code onMobisBTCallStatus}) post to {@code Looper.getMainLooper()} via {@link Handler}.
 * (2) Binder: outbound calls only ({@code getMobisBTStatus}, {@code registerBroadCastEventHandler},
 *     {@code closeProxy}, {@code unbindService}, {@code getProxy}), all caught with {@code catch (Throwable)};
 *     no incoming Binder stub reply path altered.
 * (3) Transport: BT HFP profile callback ({@code BluetoothHfDevice}), identical on USB dongle and stock Wi-Fi module.
 */
public final class GpmBtRereg {
    private static final String TAG = "JMKHUD";
    public static final String PROP_OFF = "persist.gen5w.hud.gbtr.off";
    private static final String CLS_HF_DEVICE = "com.broadcom.bt.hfdevice.BluetoothHfDevice";
    private static final String CLS_HF_HANDLER = "com.broadcom.bt.hfdevice.IBluetoothHfDeviceBroadCastEventHandler";
    private static final String CLS_GAL_SERVICE = "com.google.android.projection.service.GalReceiverService";
    private static final int GPM_ACTIVATED = 6;

    interface Ops {
        String getProp(String key);
        long uptimeMs();
        void log(String line);
        boolean postMain(Runnable r);
        boolean isGpmActivated(Object btExplorer) throws Throwable;
        Object getHfDevice(Object btExplorer) throws Throwable;
        void clearHfDevice(Object btExplorer) throws Throwable;
        Object getHandler(Object btExplorer) throws Throwable;
        Object getServiceListener(Object btExplorer) throws Throwable;
        boolean isBinderAlive(Object hfDevice);
        int getBtStatus(Object hfDevice) throws Throwable;
        void registerHandler(Object hfDevice, Object handler) throws Throwable;
        void closeProxy(Object btExplorer, Object hfDevice);
        boolean requestProxy(Object ctx, Object listener) throws Throwable;
    }

    static final class AndroidOps implements Ops {
        private Method propM;
        private boolean propResolved;
        private volatile Handler mainH;

        public String getProp(String key) {
            try {
                if (!propResolved) {
                    propResolved = true;
                    propM = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class);
                }
                if (propM == null) return "";
                Object r = propM.invoke(null, key, "");
                return r == null ? "" : String.valueOf(r).trim();
            } catch (Throwable t) {
                return "";
            }
        }

        public long uptimeMs() {
            try { return SystemClock.elapsedRealtime(); } catch (Throwable t) { return 0L; }
        }

        public void log(String line) {
            try { Log.i(TAG, line); } catch (Throwable ignored) { }
        }

        public boolean postMain(Runnable r) {
            try {
                Handler h = mainH;
                if (h == null) {
                    Looper looper = Looper.getMainLooper();
                    if (looper == null) return false;
                    h = new Handler(looper);
                    mainH = h;
                }
                return h.post(r);
            } catch (Throwable t) {
                return false;
            }
        }

        private static Field findFieldByName(Class<?> cls, String name) {
            for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
                try {
                    Field f = c.getDeclaredField(name);
                    f.setAccessible(true);
                    return f;
                } catch (NoSuchFieldException ignored) { }
            }
            return null;
        }

        private static Field findFieldByTypeName(Class<?> cls, String typeName) {
            for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (f.getType().getName().equals(typeName)) {
                        f.setAccessible(true);
                        return f;
                    }
                }
            }
            return null;
        }

        private static Field findFieldImplementing(Class<?> cls, String ifaceName) {
            for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    Class<?> t = f.getType();
                    if (t.getName().equals(ifaceName)) {
                        f.setAccessible(true);
                        return f;
                    }
                    for (Class<?> it : t.getInterfaces()) {
                        if (it.getName().equals(ifaceName)) {
                            f.setAccessible(true);
                            return f;
                        }
                    }
                }
            }
            return null;
        }

        public boolean isGpmActivated(Object btExplorer) throws Throwable {
            Field f = findFieldByTypeName(btExplorer.getClass(), CLS_GAL_SERVICE);
            if (f == null) return false;
            Object svc = f.get(btExplorer);
            if (svc == null) return false;
            Method m = svc.getClass().getMethod("isGpmActivated");
            Object r = m.invoke(svc);
            return Boolean.TRUE.equals(r);
        }

        public Object getHfDevice(Object btExplorer) throws Throwable {
            Field f = findFieldByTypeName(btExplorer.getClass(), CLS_HF_DEVICE);
            return f == null ? null : f.get(btExplorer);
        }

        public void clearHfDevice(Object btExplorer) throws Throwable {
            Field f = findFieldByTypeName(btExplorer.getClass(), CLS_HF_DEVICE);
            if (f != null) f.set(btExplorer, null);
        }

        public Object getHandler(Object btExplorer) throws Throwable {
            Field f = findFieldImplementing(btExplorer.getClass(), CLS_HF_HANDLER);
            return f == null ? null : f.get(btExplorer);
        }

        public Object getServiceListener(Object btExplorer) throws Throwable {
            Field f = findFieldByTypeName(btExplorer.getClass(), "android.bluetooth.BluetoothProfile$ServiceListener");
            return f == null ? null : f.get(btExplorer);
        }

        private static boolean invokeBinderAlive(Object binder) {
            if (binder == null) return false;
            try {
                Method m = binder.getClass().getMethod("isBinderAlive");
                Object r = m.invoke(binder);
                return Boolean.TRUE.equals(r);
            } catch (Throwable ignored) {
                return false;
            }
        }

        /**
         * Audit H1: inspect {@code mService} BY NAME (never scan fields in declaration order, where the local
         * {@code mBluetoothStateChangeCallback} binder appears before {@code mService} and is always alive!).
         * Returns {@code false} when {@code mService} is {@code null} or its underlying IBinder is dead.
         */
        public boolean isBinderAlive(Object hfDevice) {
            if (hfDevice == null) return false;
            try {
                Field f = findFieldByName(hfDevice.getClass(), "mService");
                if (f == null) {
                    f = findFieldByTypeName(hfDevice.getClass(), "com.broadcom.bt.hfdevice.IBluetoothHfDevice");
                }
                if (f == null) return false;
                Object svc = f.get(hfDevice);
                if (svc == null) return false;
                try {
                    Method am = svc.getClass().getMethod("asBinder");
                    return invokeBinderAlive(am.invoke(svc));
                } catch (NoSuchMethodException e) {
                    return invokeBinderAlive(svc);
                }
            } catch (Throwable t) {
                return false;
            }
        }

        public int getBtStatus(Object hfDevice) throws Throwable {
            if (hfDevice == null) return 0;
            Method m = hfDevice.getClass().getMethod("getMobisBTStatus", int.class);
            Object r = m.invoke(hfDevice, Integer.valueOf(10));
            return r instanceof Integer ? ((Integer) r).intValue() : 0;
        }

        public void registerHandler(Object hfDevice, Object handler) throws Throwable {
            Class<?> iface = Class.forName(CLS_HF_HANDLER);
            Method m = hfDevice.getClass().getMethod("registerBroadCastEventHandler", iface);
            m.invoke(hfDevice, handler);
        }

        /**
         * Audit M1: stock {@code BluetoothAdapter.closeProfileProxy(100, ...)} is a no-op on this firmware.
         * Call {@code BluetoothHfDevice.closeProxy()} directly AND explicitly unbind {@code mConnection} from
         * {@code mContext} when {@code mService} was already {@code null} (stock {@code closeProxy()} skips
         * {@code unbindService} if {@code mService == null}, which would otherwise leak the ServiceConnection).
         */
        public void closeProxy(Object btExplorer, Object hfDevice) {
            if (hfDevice == null) return;
            Object svcBefore = null;
            Object ctxObj = null;
            Object connObj = null;
            try {
                Field fs = findFieldByName(hfDevice.getClass(), "mService");
                if (fs != null) svcBefore = fs.get(hfDevice);
                Field fc = findFieldByName(hfDevice.getClass(), "mContext");
                if (fc != null) ctxObj = fc.get(hfDevice);
                Field fn = findFieldByName(hfDevice.getClass(), "mConnection");
                if (fn != null) connObj = fn.get(hfDevice);
            } catch (Throwable ignored) { }
            try {
                Method cm = hfDevice.getClass().getMethod("closeProxy");
                cm.invoke(hfDevice);
            } catch (Throwable ignored) { }
            if (svcBefore == null && ctxObj != null && connObj != null) {
                try {
                    Method um = null;
                    for (Method m : ctxObj.getClass().getMethods()) {
                        if ("unbindService".equals(m.getName()) && m.getParameterTypes().length == 1
                                && m.getParameterTypes()[0].isInstance(connObj)) {
                            um = m;
                            break;
                        }
                    }
                    if (um != null) um.invoke(ctxObj, connObj);
                } catch (Throwable ignored) { }
            }
        }

        public boolean requestProxy(Object ctx, Object listener) throws Throwable {
            if (ctx == null || listener == null) return false;
            Class<?> cls = Class.forName(CLS_HF_DEVICE);
            Class<?> listenerCls = Class.forName("android.bluetooth.BluetoothProfile$ServiceListener");
            Method m = cls.getMethod("getProxy", Context.class, listenerCls);
            Object r = m.invoke(null, ctx, listener);
            return !(r instanceof Boolean) || ((Boolean) r).booleanValue();
        }
    }

    static volatile Ops ops = new AndroidOps();
    private static volatile boolean deferred;
    private static volatile boolean idlePosted;
    private static volatile boolean awaitingCallback;
    private static WeakReference<Object> deferredExplorer;
    private static WeakReference<Object> deferredCtx;

    private GpmBtRereg() { }

    /** Called from {@code sink/e/e.onReceive} (main thread) on {@code BTCM_HFP_STATE_CHANGED} with {@code CONNECTED (2)}. */
    public static void onHfpConnected(Object btExplorer, Context ctx) {
        Object appCtx = null;
        try {
            appCtx = ctx != null ? (ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx) : null;
        } catch (Throwable ignored) {
            appCtx = ctx;
        }
        handle(btExplorer, appCtx, "hfp");
    }

    /** Called from {@code GalReceiverService.setGpmStatus(I)} after status is written. */
    public static void onGpmStatus(int status) {
        if (status != GPM_ACTIVATED) onIdleCheck();
    }

    /** Called from {@code sink/e/c.onMobisBTCallStatus(II)} when a real BT call-status callback arrives. */
    public static void onCallStatus(int callStatus) {
        try {
            if (awaitingCallback) {
                awaitingCallback = false;
                Ops o = ops;
                if (o != null) {
                    o.log("gpm-bt-rereg: up=" + o.uptimeMs() + "ms callStatus=" + callStatus + " action=rereg-confirmed");
                }
            }
        } catch (Throwable ignored) { }
        if (callStatus == 0) onIdleCheck();
    }

    /**
     * Called from {@code GalConnectionSession.finalizeGal} (after {@code clearSession}), {@link #onGpmStatus},
     * or {@link #onCallStatus(int)}. Audit M2: ALWAYS posts deferred execution onto the main Looper outside
     * any caller lock or Binder thread.
     */
    public static void onIdleCheck() {
        if (!deferred) return;
        synchronized (GpmBtRereg.class) {
            if (!deferred || idlePosted) return;
            idlePosted = true;
        }
        Ops o = ops;
        if (o == null || !o.postMain(new Runnable() {
            public void run() { runDeferredOnMain(); }
        })) {
            synchronized (GpmBtRereg.class) { idlePosted = false; }
        }
    }

    private static void runDeferredOnMain() {
        Object ex;
        Object ctx;
        synchronized (GpmBtRereg.class) {
            idlePosted = false;
            if (!deferred) return;
            ex = deferredExplorer != null ? deferredExplorer.get() : null;
            ctx = deferredCtx != null ? deferredCtx.get() : null;
            if (ex == null) {
                deferred = false;
                return;
            }
        }
        handle(ex, ctx, "deferred");
    }

    static void handle(Object btExplorer, Object ctx, String src) {
        Ops o = ops;
        if (o == null || btExplorer == null) return;
        long up = 0L;
        boolean gpmActive = false;
        int btStatus = -1;
        try {
            up = o.uptimeMs();
            if ("1".equals(o.getProp(PROP_OFF))) {
                clearDeferred();
                o.log("gpm-bt-rereg: up=" + up + "ms src=" + src + " gpmActive=0 btStatus=-1 action=off");
                return;
            }
            gpmActive = o.isGpmActivated(btExplorer);
            if (gpmActive) {
                defer(btExplorer, ctx);
                o.log("gpm-bt-rereg: up=" + up + "ms src=" + src + " gpmActive=1 btStatus=-1 action=defer-active");
                return;
            }
            Object hf = o.getHfDevice(btExplorer);
            boolean alive = hf != null && o.isBinderAlive(hf);
            if (alive) {
                try {
                    btStatus = o.getBtStatus(hf);
                } catch (Throwable deadMidCall) {
                    alive = false;
                }
            }
            if (alive) {
                if (btStatus != 0) {
                    defer(btExplorer, ctx);
                    o.log("gpm-bt-rereg: up=" + up + "ms src=" + src + " gpmActive=0 btStatus=" + btStatus + " action=defer-busy");
                    return;
                }
                Object handler = o.getHandler(btExplorer);
                if (handler == null) {
                    clearDeferred();
                    o.log("gpm-bt-rereg: up=" + up + "ms src=" + src + " gpmActive=0 btStatus=0 action=skip-no-handler");
                    return;
                }
                o.registerHandler(hf, handler);
                awaitingCallback = true;
                clearDeferred();
                o.log("gpm-bt-rereg: up=" + up + "ms src=" + src + " gpmActive=0 btStatus=0 action=rereg-sent");
                return;
            }
            // gy == null or mService null / dead binder: close proxy (+ unbind if mService was null), clear gy, requestProxy
            if (hf != null) {
                o.closeProxy(btExplorer, hf);
                o.clearHfDevice(btExplorer);
            }
            Object listener = o.getServiceListener(btExplorer);
            boolean requested = listener != null && ctx != null && o.requestProxy(ctx, listener);
            if (requested) awaitingCallback = true;
            clearDeferred();
            o.log("gpm-bt-rereg: up=" + up + "ms src=" + src + " gpmActive=0 btStatus=-1 action="
                    + (requested ? "rebind-requested" : "rebind-skip"));
        } catch (Throwable t) {
            clearDeferred();
            try {
                o.log("gpm-bt-rereg: up=" + up + "ms src=" + src + " gpmActive=" + (gpmActive ? 1 : 0)
                        + " btStatus=" + btStatus + " action=err:" + t.getClass().getSimpleName());
            } catch (Throwable ignored) { }
        }
    }

    private static synchronized void defer(Object btExplorer, Object ctx) {
        deferred = true;
        deferredExplorer = new WeakReference<Object>(btExplorer);
        deferredCtx = ctx != null ? new WeakReference<Object>(ctx) : null;
    }

    private static synchronized void clearDeferred() {
        deferred = false;
        idlePosted = false;
        deferredExplorer = null;
        deferredCtx = null;
    }

    static boolean isDeferredForTest() { return deferred; }
    static boolean isAwaitingCallbackForTest() { return awaitingCallback; }

    static synchronized void resetForTest() {
        clearDeferred();
        awaitingCallback = false;
    }
}

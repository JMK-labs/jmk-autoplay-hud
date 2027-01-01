package com.jmk.hud;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */

/**
 * Android runtime bridge for {@link AaOemMute} inside HKMC_GPM (KitKat API 19).
 * Called from {@link AaStopCleanup} (guidance active/inactive/stop) and {@link FirstPlay#aaSessionEnd()}
 * (onDisconnected / startSessionDisconnected — zero extra smali hooks).
 */
public final class AaOemMuteHost {
    private static final String TAG = "JMKHUD";
    private static final String NAVI_PROC = "com.mnsoft.navi";
    private static final long KILL_SWITCH_CACHE_MS = 5000L;
    private static final Object LOCK = new Object();
    private static volatile AaOemMute instance;
    private static volatile Context appCtx;
    private static volatile boolean receiverRegistered;

    private static volatile Method spGetMethod;
    private static volatile boolean spGetLookedUp;
    private static volatile String cachedBootId;

    private AaOemMuteHost() { }

    public static void onGuidanceActive(Object mgr) {
        try {
            Context c = resolveContext(mgr);
            if (c == null) return;
            AaOemMute m = ensure(c);
            m.onAaNavEvent();
        } catch (Throwable ignored) { }
    }

    public static void onInactive(Object mgr, String why) {
        try {
            AaOemMute m = instance;
            if (m != null) m.onAaEnd(why);
        } catch (Throwable ignored) { }
    }

    private static AaOemMute ensure(Context c) {
        AaOemMute m = instance;
        if (m != null) return m;
        synchronized (LOCK) {
            if (instance != null) return instance;
            appCtx = c.getApplicationContext() != null ? c.getApplicationContext() : c;
            final AaOemMute created = new AaOemMute(new AndroidPort(appCtx));
            if (!receiverRegistered) {
                receiverRegistered = true;
                try {
                    BroadcastReceiver rx = new BroadcastReceiver() {
                        @Override public void onReceive(Context ctx, Intent intent) {
                            if (intent == null) return;
                            if (AaOemMute.ACTION_SOUND_RES.equals(intent.getAction())) {
                                // Ignore initial sticky broadcast (PID unknown); accept only live responses
                                boolean sticky = isInitialStickyBroadcast();
                                boolean on = intent.getBooleanExtra(AaOemMute.EXTRA_SOUND_STATE, true);
                                created.onSoundStateRes(on, sticky);
                            }
                        }
                    };
                    // Do NOT treat registerReceiver() returned sticky Intent as confirmed for current Navi PID
                    appCtx.registerReceiver(rx, new IntentFilter(AaOemMute.ACTION_SOUND_RES));
                } catch (Throwable ignored) { }
            }
            instance = created;
            return created;
        }
    }

    private static Context resolveContext(Object mgr) {
        if (appCtx != null) return appCtx;
        if (mgr == null) return null;
        for (Class<?> k = mgr.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (Context.class.isAssignableFrom(f.getType())) {
                    try {
                        f.setAccessible(true);
                        Object v = f.get(mgr);
                        if (v instanceof Context) return (Context) v;
                    } catch (Throwable ignored) { }
                }
            }
        }
        return null;
    }

    private static Method getSpMethod() {
        if (!spGetLookedUp) {
            spGetLookedUp = true;
            try {
                spGetMethod = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class);
            } catch (Throwable ignored) { }
        }
        return spGetMethod;
    }

    private static final class AndroidPort implements AaOemMute.Port {
        private final Context ctx;
        private long lastKillCheckAt = -KILL_SWITCH_CACHE_MS;
        private boolean lastKillOff;

        AndroidPort(Context ctx) { this.ctx = ctx; }

        @Override public boolean killSwitchOff() {
            long now = SystemClock.elapsedRealtime();
            if (now - lastKillCheckAt < KILL_SWITCH_CACHE_MS) return lastKillOff;
            lastKillCheckAt = now;
            try {
                Method m = getSpMethod();
                if (m != null) {
                    lastKillOff = "1".equals(m.invoke(null, AaOemMute.P_OFF, ""));
                    return lastKillOff;
                }
            } catch (Throwable ignored) { }
            lastKillOff = false;
            return false;
        }

        @Override public int naviPid() { return findProcPid(NAVI_PROC); }

        @Override public boolean isNaviPidAlive(int pid) {
            return pid > 0 && NAVI_PROC.equals(readSmall("/proc/" + pid + "/cmdline"));
        }

        @Override public int selfPid() { return Process.myPid(); }

        @Override public String bootId() {
            String b = cachedBootId;
            if (b != null && b.length() > 0) return b;
            b = readSmall("/proc/sys/kernel/random/boot_id");
            if (b.length() > 0) cachedBootId = b;
            return b;
        }

        @Override public boolean writeMarker(String content) {
            return AaOemMute.writeMarkerFile(new File(AaOemMute.DEFAULT_MARKER), content);
        }
        @Override public boolean deleteMarker() {
            File f = new File(AaOemMute.DEFAULT_MARKER);
            return !f.exists() || f.delete();
        }
        @Override public boolean hasMarker() {
            return new File(AaOemMute.DEFAULT_MARKER).isFile();
        }

        @Override public void sendBroadcast(String action) {
            Intent intent = new Intent(action);
            try {
                Class<?> uh = Class.forName("android.os.UserHandle");
                Constructor<?> ctor = uh.getConstructor(int.class);
                Object curUser = ctor.newInstance(-2);
                Method m = Context.class.getMethod("sendBroadcastAsUser", Intent.class, uh);
                m.invoke(ctx, intent, curUser);
            } catch (Throwable t) {
                try { ctx.sendBroadcast(intent); } catch (Throwable ignored) { }
            }
        }

        @Override public void log(String line) { Log.i(TAG, line); }
    }

    private static int findProcPid(String target) {
        File proc = new File("/proc");
        String[] list = proc.list();
        if (list == null) return -1;
        for (String name : list) {
            if (name.length() == 0 || name.charAt(0) < '0' || name.charAt(0) > '9') continue;
            String cmd = readSmall("/proc/" + name + "/cmdline");
            if (target.equals(cmd)) {
                try { return Integer.parseInt(name); } catch (NumberFormatException ignored) { }
            }
        }
        return -1;
    }

    private static String readSmall(String path) {
        FileInputStream in = null;
        try {
            in = new FileInputStream(path);
            byte[] buf = new byte[128];
            int n = in.read(buf);
            if (n <= 0) return "";
            int end = 0;
            while (end < n && buf[end] != 0 && buf[end] != '\n' && buf[end] != '\r') end++;
            return new String(buf, 0, end, "UTF-8").trim();
        } catch (Throwable t) {
            return "";
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) { }
        }
    }
}

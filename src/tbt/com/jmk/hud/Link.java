package com.jmk.hud;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.daudio.app.dipo.telechips.CarPlayConstraint;
import com.daudio.app.dipo.telechips.CarPlayService;
import com.daudio.app.dipo.telechips.CarPlayTransferPriority;

/**
 * jmk-autoplay-hud 0.3.14 (AGPL-3.0, as this package; JMK's own code). A thin connector inside the CarPlay app (HKMC_DiPO): it makes one of three stock calls on the app's service
 * when an authorised sender asks for it, and it decides nothing itself: no order, no pause and no condition lives here.
 *
 * Broadcast {@link #ACTION}, sender permission WRITE_SECURE_SETTINGS (root, system and shell only). Extra "op" (String):
 *   take   the flag goes on and the stock take call is made; an optional extra "ms" (long) drops the flag by itself after that many milliseconds
 *   give   the stock give-back call and the stock UI request are made
 *   end    the flag goes off
 * While the flag is on, the owner value given to the stock onModeChanged is passed on as "controller" when it is "accessory".
 * Log lines (tag JMKHUD, each written after the call returned): "SL t", "SL g", "SL d", "SL x" (the ms of a take ran out), "SL m" (an owner was rewritten) and the refusals
 * "SL w <op|none|state|busy|t|g>" (an unknown op, no CarPlay service yet, give without a take, take while a take is on, a stock call that threw).
 *
 * Hooked into the stock app by src/tbt/sl.py (three call sites: register, seen, owner). Every call is inside try / catch Throwable: a failure here never changes what the stock code does.
 */
public final class Link {
    public static final String ACTION = "com.jmk.hud.SL";
    static final String PERM = "android.permission.WRITE_SECURE_SETTINGS";
    private static final String TAG = "JMKHUD";
    /** the stock owner values: controller (the car), accessory (the phone) */
    static final int CONTROLLER = 1, ACCESSORY = 2;

    /** a delayed call on the main thread; the JVM tests put their own */
    interface Sched {
        void post(Runnable r, long ms);
    }

    /** the two stock actions; the JVM tests put their own */
    interface Door {
        boolean ready();

        void take() throws Throwable;

        void give() throws Throwable;
    }

    static Sched sched = new Sched() {
        private Handler h;

        public synchronized void post(Runnable r, long ms) {
            if (h == null) h = new Handler(Looper.getMainLooper());
            h.postDelayed(r, ms);
        }
    };
    static volatile CarPlayService cp;
    static Door door = new Door() {
        public boolean ready() { return cp != null; }

        public void take() throws Throwable {
            cp.changeModeTakeScreen(CarPlayTransferPriority.UserInitiated, CarPlayConstraint.UserInitiated, CarPlayConstraint.AnyTime);
        }

        public void give() throws Throwable {
            cp.changeModeUntakeScreen();
            cp.requestUI("");
        }
    };
    static StringBuilder sink;

    private static volatile boolean active;
    private static int gen;
    private static Rx one;

    private Link() { }

    private static void log(String s) {
        try {
            if (sink != null) sink.append(s).append('\n'); else Log.i(TAG, s);
        } catch (Throwable t) {
            // never worth a failure
        }
    }

    // ------------------------------------------------------------------------------------------------ the hooks
    /** DipoService.onCreate (after the other receivers): the broadcast is listened for */
    public static void register(Context context) {
        try {
            synchronized (Link.class) {
                if (context == null || one != null) return;
                Context app = context.getApplicationContext();
                if (app == null) app = context;
                Rx r = new Rx();
                app.registerReceiver(r, new IntentFilter(ACTION), PERM, null);
                one = r;
            }
        } catch (Throwable t) {
            log("SL w reg");
        }
    }

    /** the stock service object the calls are made on */
    public static void seen(CarPlayService service) {
        cp = service;
    }

    /** CarPlayService.onModeChanged: the owner as the stock code goes on with it */
    public static int owner(int owner) {
        try {
            if (active && owner == ACCESSORY) {
                log("SL m");
                return CONTROLLER;
            }
        } catch (Throwable t) {
            // the owner as it came
        }
        return owner;
    }

    // ------------------------------------------------------------------------------------------------ the ops
    static synchronized void handle(String op, long ms) {
        try {
            if ("take".equals(op)) {
                if (!door.ready()) { log("SL w none"); return; }
                if (active) { log("SL w busy"); return; }
                active = true;
                final int g = ++gen;
                try {
                    door.take();
                } catch (Throwable e) {
                    active = false;
                    log("SL w t");
                    return;
                }
                log("SL t");
                if (ms > 0) {
                    sched.post(new Runnable() {
                        public void run() { expire(g); }
                    }, ms);
                }
            } else if ("give".equals(op)) {
                if (!door.ready()) { log("SL w none"); return; }
                if (!active) { log("SL w state"); return; }
                try {
                    door.give();
                } catch (Throwable e) {
                    log("SL w g");
                    return;
                }
                log("SL g");
            } else if ("end".equals(op)) {
                active = false;
                gen++;
                log("SL d");
            } else {
                log("SL w op");
            }
        } catch (Throwable t) {
            log("SL w op");
        }
    }

    static synchronized void expire(int g) {
        if (active && g == gen) {
            active = false;
            log("SL x");
        }
    }

    /** tests: forget everything */
    static synchronized void forget() {
        active = false;
        gen = 0;
        cp = null;
        one = null;
    }

    static boolean active() {
        return active;
    }

    /** the broadcast receiver (loaded only by register) */
    static final class Rx extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            try {
                if (intent == null) { handle(null, 0); return; }
                long ms = 0;
                Bundle x = intent.getExtras();
                Object o = x == null ? null : x.get("ms");
                if (o instanceof Number) ms = ((Number) o).longValue();
                else if (o instanceof String) ms = Long.parseLong(((String) o).trim());
                handle(intent.getStringExtra("op"), ms);
            } catch (Throwable t) {
                log("SL w op");
            }
        }
    }
}

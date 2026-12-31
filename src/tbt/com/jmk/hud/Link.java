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

/* AGPL-3.0 (see LICENSE and NOTICE.md). */













public final class Link {
    public static final String ACTION = "com.jmk.hud.SL";
    static final String PERM = "android.permission.WRITE_SECURE_SETTINGS";
    private static final String TAG = "JMKHUD";

    static final int CONTROLLER = 1, ACCESSORY = 2;


    interface Sched {
        void post(Runnable r, long ms);
    }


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

        }
    }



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


    public static void seen(CarPlayService service) {
        cp = service;
    }


    public static int owner(int owner) {
        try {
            if (active && owner == ACCESSORY) {
                log("SL m");
                return CONTROLLER;
            }
        } catch (Throwable t) {

        }
        return owner;
    }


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


    static synchronized void forget() {
        active = false;
        gen = 0;
        cp = null;
        one = null;
    }

    static boolean active() {
        return active;
    }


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

package com.jmk.hud;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */
























public final class NaviBar {
    private static final String TAG = "JMKHUD";

    private static final int LOGS_MAX = 60;
    private static final long LOG_WINDOW_MS = 300000L;

    private static final Bar.Navi NAVI = new Bar.Navi();


    private static final class Slot {
        Object target;
        Method method;
        Object[] args;

        boolean zoned;
    }

    private static final Slot SLOT_INT = new Slot(), SLOT_NEW = new Slot();
    private static Field barField;

    private static final ThreadLocal<Integer> SENT = new ThreadLocal<Integer>();
    private static long seq;
    private static long lastSendAt = -Bar.MIN_GAP_MS;
    private static boolean sendPosted, failSend, failStock;
    private static volatile boolean registered;

    private static int ovBar = -1, ovStock = -1;
    private static long registerTry = -1000000L;
    private static int logs;
    private static long logWindow = -1000000L;
    private static volatile Handler handler;


    static Handler thread() {
        return handler;
    }

    private NaviBar() {
    }



    public static int trap17(Object cluster, int a0, int a1, int a2, int a3, int a4, int a5, int a6, int a7, int a8,
                             int a9, int a10, int a11, int a12, int a13, int a14, int a15, int a16) {
        try {
            register();
            Object[] args = new Object[] { a0, a1, a2, a3, a4, a5, a6, a7, a8, a9, a10, a11, a12, a13, a14, a15, a16 };
            Object[] w = stock(cluster, false, args, a11);
            return w == null ? a11 : (Integer) w[Bar.BAR_ARG];
        } catch (Throwable t) {
            fail(t);
            return a11;
        }
    }


    public static Object info(Object cluster, Object info) {
        try {
            register();
            if (cluster == null || info == null) return info;
            Field f = barField;
            if (f == null || f.getDeclaringClass() != info.getClass()) {
                f = Bar.barField(info.getClass());
                if (f == null) {
                    if (!failStock) {
                        failStock = true;
                        Log.w(TAG, "Bar: trap-info object is not all public int, left as it is");
                    }
                    return info;
                }
                barField = f;
            }
            int stock = f.getInt(info);
            Object[] w = stock(cluster, true, new Object[] { info }, stock);
            return w == null ? info : w[0];
        } catch (Throwable t) {
            fail(t);
            return info;
        }
    }


    public static void after() {
        try {
            Integer b = SENT.get();
            if (b == null) return;
            SENT.remove();
            boolean differ;
            synchronized (NAVI) {
                differ = b != NAVI.current();
            }
            if (differ) postSend(Bar.MIN_GAP_MS);
        } catch (Throwable t) {

        }
    }






    private static Object[] stock(Object cluster, boolean asNew, Object[] args, int stockBar) throws Exception {
        SENT.remove();
        Slot slot = asNew ? SLOT_NEW : SLOT_INT;
        Method m = method(cluster, asNew);
        Object[] copy = asNew ? new Object[] { Bar.copy(args[0]) } : args.clone();
        if (stockBar < 0 || stockBar > Bar.MAX) {

            synchronized (NAVI) {
                slot.target = cluster;
                slot.method = m;
                slot.args = copy;
                seq++;
            }
            return null;
        }
        boolean need;
        synchronized (NAVI) {
            need = NAVI.hasPhoneBar();
        }

        boolean zone = stockBar != 0 && Bar.zone(fields(args, asNew));
        if (zone != lastZone) {
            lastZone = zone;
            log(zone ? "yield: the stock frame carries a camera / zone warning, its bar " + stockBar + " stays" : "yield ended: no zone warning in the stock frame");
        }
        boolean phone = need && !zone && phoneGuiding();
        int b;
        boolean was, now;
        synchronized (NAVI) {
            slot.target = cluster;
            slot.method = m;
            slot.args = copy;
            slot.zoned = zone;
            seq++;
            was = NAVI.isOverriding();
            b = NAVI.onStock(stockBar, phone, SystemClock.elapsedRealtime());
            now = NAVI.isOverriding();
        }
        SENT.set(b);
        if (was && !now) log("revert: stock trap frame bar stays " + stockBar + " (phone not guiding)");
        if (!now) ovBar = -1;
        if (b == stockBar) return null;
        if (ovBar != b || ovStock != stockBar) {
            ovBar = b;
            ovStock = stockBar;
            log("override: stock trap frame bar " + stockBar + " -> " + b);
        }
        return Bar.withBar(args, asNew, barField, b);
    }

    private static boolean lastZone;
    private static final String[] FIELD_NAMES = { "fixedSpeed", "mobileSpeed", "overSpeedAlarm", "redlineSpeed", "nonSpeed", "warningZone", "curveWarning",
        "mergeWarning", "tollGateCurrency", "tollGate", "displayTG", "barGraphLevel", "speedLimit", "busSpeed", "speedLimitType", "speedLimitUnit", "speedInfoType",
        "warningZone2", "warningZone3", "warningZone4", "displayCountry", "cameraSafetyAlert" };
    private static Class<?> fieldsOf;
    private static Field[] fieldList;


    private static int[] fields(Object[] args, boolean asNew) {
        int[] v = new int[Bar.FIELDS];
        try {
            if (!asNew) {
                for (int i = 0; i < Bar.INT_ARGS && i < args.length; i++) v[i] = ((Integer) args[i]).intValue();
                return v;
            }
            Object o = args[0];
            Field[] f;
            synchronized (NAVI) {
                if (fieldsOf != o.getClass()) {
                    Field[] n = new Field[FIELD_NAMES.length];
                    for (int i = 0; i < n.length; i++) {
                        try {
                            n[i] = o.getClass().getField(FIELD_NAMES[i]);
                        } catch (NoSuchFieldException e) {
                            n[i] = null;
                        }
                    }
                    fieldList = n;
                    fieldsOf = o.getClass();
                }
                f = fieldList;
            }
            for (int i = 0; i < f.length; i++) if (f[i] != null) v[i] = f[i].getInt(o);
        } catch (Throwable t) {

        }
        return v;
    }

    private static Method method(Object cluster, boolean asNew) throws Exception {
        Class<?> k = cluster.getClass();
        if (!asNew) {
            Class<?>[] t = new Class<?>[Bar.INT_ARGS];
            for (int i = 0; i < t.length; i++) t[i] = int.class;
            return k.getMethod("updateTBTTrapInfo", t);
        }
        for (Method x : k.getMethods()) {
            if ("updateTBTTrapInfoNew".equals(x.getName()) && x.getParameterTypes().length == 1) return x;
        }
        throw new NoSuchMethodException("updateTBTTrapInfoNew");
    }






    private static IBinder who;
    private static IBinder.DeathRecipient death;

    static void sender(IBinder w) {
        if (!Alive.on()) w = null;
        if (w == null || w != who) {
            try {
                if (who != null && death != null) who.unlinkToDeath(death, 0);
            } catch (Throwable t) {

            }
            who = null;
            death = null;
        }
        if (w != null && who == null) {
            final IBinder of = w;
            IBinder.DeathRecipient d = new IBinder.DeathRecipient() {
                @Override
                public void binderDied() {
                    Handler h = handler;
                    if (h != null) h.post(new Runnable() {
                        @Override
                        public void run() {
                            gone(of);
                        }
                    });
                }
            };
            try {
                w.linkToDeath(d, 0);
                who = w;
                death = d;
            } catch (Throwable t) {

            }
        }
        synchronized (NAVI) {
            NAVI.told(who != null);
        }
    }


    static void gone(IBinder w) {
        if (w != who) return;
        who = null;
        death = null;
        synchronized (NAVI) {
            NAVI.told(false);
        }
        log("the phone app of the bar is gone");
        onBar(Bar.NONE);
    }


    static void onBar(int bar) {
        boolean phone = bar != Bar.NONE && phoneGuiding();
        Integer r;
        synchronized (NAVI) {
            r = NAVI.onBar(bar, phone, SystemClock.elapsedRealtime());
        }
        log("phone bar " + (bar == Bar.NONE ? "none" : String.valueOf(bar)) + (phone ? " (phone guiding)" : "") + (r != null ? ", frame sent again with " + r : ""));
        Handler h = handler;
        if (h != null) {
            h.removeCallbacks(EXPIRE);
            if (bar != Bar.NONE) h.postDelayed(EXPIRE, Bar.EXPIRE_MS + 500);
        }
        if (r != null) send();
        if (bar == Bar.NONE) StockClusterRestore.onPhoneEnded();
    }

    private static final Runnable EXPIRE = new Runnable() {
        @Override
        public void run() {
            Integer r;
            boolean phone = phoneGuiding();
            synchronized (NAVI) {
                r = NAVI.check(phone, SystemClock.elapsedRealtime());
            }
            if (r != null) {
                log("phone bar expired or phone not guiding: stock bar goes back");
                send();
            }
            boolean again;
            synchronized (NAVI) {
                again = NAVI.told && NAVI.isOverriding();
            }
            Handler h = handler;
            if (again && h != null) h.postDelayed(EXPIRE, Bar.EXPIRE_MS + 500);
        }
    };

    private static final Runnable SEND = new Runnable() {
        @Override
        public void run() {
            synchronized (NAVI) {
                sendPosted = false;
            }
            send();
        }
    };

    private static void postSend(long delay) {
        Handler h = handler;
        if (h == null) return;
        synchronized (NAVI) {
            if (sendPosted) return;
            sendPosted = true;
        }
        h.postDelayed(SEND, delay);
    }


    private static void send() {
        Object[] t = new Object[2];
        Method[] m = new Method[2];
        Object[][] a = new Object[2][];
        long s;
        int bar;
        synchronized (NAVI) {
            if (SLOT_INT.method == null && SLOT_NEW.method == null) return;
            long wait = lastSendAt + Bar.MIN_GAP_MS - SystemClock.elapsedRealtime();
            if (wait > 0) {
                Handler h = handler;
                if (!sendPosted && h != null) {
                    sendPosted = true;
                    h.postDelayed(SEND, wait);
                }
                return;
            }
            s = seq;
            bar = NAVI.current();
            Slot[] slots = { SLOT_INT, SLOT_NEW };
            for (int k = 0; k < 2; k++) {
                Slot sl = slots[k];
                if (sl.method == null || sl.args == null || sl.zoned) continue;
                try {
                    a[k] = Bar.withBar(sl.args, k == 1, barField, bar);
                    t[k] = sl.target;
                    m[k] = sl.method;
                } catch (Throwable e) {
                    failSend(e);
                }
            }
            lastSendAt = SystemClock.elapsedRealtime();
        }
        for (int k = 0; k < 2; k++) {
            if (m[k] == null) continue;
            try {
                m[k].invoke(t[k], a[k]);
                log("trap frame sent again with bar " + bar);
            } catch (Throwable e) {
                failSend(e);
            }
        }
        boolean again;
        synchronized (NAVI) {
            again = seq != s;
        }
        if (again) postSend(Bar.MIN_GAP_MS);
    }



    private static void register() {
        if (registered) return;
        long now = SystemClock.elapsedRealtime();
        synchronized (NAVI) {
            if (registered || now - registerTry < 10000L) return;
            registerTry = now;
        }
        try {
            Context c = BarOut.app();
            if (c == null) return;
            HandlerThread th = new HandlerThread("JMKBar");
            th.start();
            Handler h = new Handler(th.getLooper());
            c.registerReceiver(new BroadcastReceiver() {
                @Override
                public void onReceive(Context ctx, Intent i) {
                    try {
                        android.os.Bundle b = i.getExtras();
                        sender(b == null ? null : b.getBinder(Bar.EXTRA_WHO));
                        onBar(i.getIntExtra(Bar.EXTRA_BAR, Bar.NONE));
                    } catch (Throwable t) {
                        fail(t);
                    }
                }
            }, new IntentFilter(Bar.ACTION), null, h);
            synchronized (NAVI) {
                handler = h;
                registered = true;
            }
            Log.i(TAG, "Bar: navigation side ready (receiver " + Bar.ACTION + ")");
        } catch (Throwable t) {
            Log.w(TAG, "Bar: receiver not registered: " + t);
        }
    }



    static boolean phoneGuiding() {
        if (NaviPri.stockWins()) return false;
        Context c = BarOut.app();
        if (c == null) return false;
        try {
            Object gpm = Class.forName("com.hkmc.gpm.GpmManager").getConstructor(Context.class).newInstance(c);
            if (Boolean.TRUE.equals(gpm.getClass().getMethod("isGpmNaviGuidance").invoke(gpm))) return true;
        } catch (Throwable t) {

        }
        try {
            Object dipo = c.getSystemService("dipo");
            return dipo != null && Boolean.TRUE.equals(dipo.getClass().getMethod("isDiPOTurnByTurnMode").invoke(dipo));
        } catch (Throwable t) {
            return false;
        }
    }

    private static synchronized void log(String s) {
        long now = SystemClock.elapsedRealtime();
        if (now - logWindow >= LOG_WINDOW_MS) {
            logWindow = now;
            logs = 0;
        }
        if (logs >= LOGS_MAX) return;
        logs++;
        Log.i(TAG, "Bar: " + s);
    }

    private static void failSend(Throwable e) {
        if (failSend) return;
        failSend = true;
        Log.w(TAG, "Bar: trap frame not sent again: " + e);
    }

    private static void fail(Throwable t) {
        if (failStock) return;
        failStock = true;
        Log.w(TAG, "Bar: stock trap frame not handled: " + t);
    }
}

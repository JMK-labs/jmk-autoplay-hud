package com.jmk.hud;

import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.util.Log;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */

















public final class BarOut {
    private static final String TAG = "JMKHUD";
    private static final Bar.Sender SENDER = new Bar.Sender();

    private static final android.os.IBinder WHO = new android.os.Binder();

    private BarOut() {
    }


    public static void aa(int[] result) {
        send(Bar.trapOf(Bar.aaBar(result)), "aa");
    }


    public static void cp(int display, int bar) {
        send(Bar.trapOf(Bar.cpBar(display, bar)), "cp");
    }


    public static void end() {
        send(Bar.NONE, "end");
    }

    private static java.lang.reflect.Method current;

    private static synchronized void send(int bar, String who) {
        try {
            Context c = app();
            if (c == null) return;
            if (!SENDER.due(bar, SystemClock.elapsedRealtime())) return;
            Intent i = new Intent(Bar.ACTION);
            i.addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
            i.putExtra(Bar.EXTRA_BAR, bar);
            if (Alive.on()) {
                android.os.Bundle b = new android.os.Bundle();
                b.putBinder(Bar.EXTRA_WHO, WHO);
                i.putExtras(b);
            }
            c.sendBroadcast(i);
            Log.i(TAG, "Bar: " + who + " broadcast bar " + (bar == Bar.NONE ? "none" : String.valueOf(bar)));
        } catch (Throwable t) {

        }
    }


    static synchronized Context app() {
        try {
            if (current == null) current = Class.forName("android.app.ActivityThread").getMethod("currentApplication");
            Object a = current.invoke(null);
            return a instanceof Context ? (Context) a : null;
        } catch (Throwable t) {
            return null;
        }
    }
}

package com.jmk.hud;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.util.Log;

import com.hkmc.cluster.NavigationCluster;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */

















public final class TbtClear extends BroadcastReceiver {
    public static final String ACTION = "com.jmk.hud.TBT_CLEAR";
    private static final String TAG = "JMKHUD";
    private static TbtClear sOne;

    private static volatile Class<?> sOwner;
    private static volatile Context sApp;
    private final Class<?> mOwner;

    private TbtClear(Class<?> owner) {
        mOwner = owner;
    }


    public static void register(Context context, Class<?> owner) {
        try {
            synchronized (TbtClear.class) {
                if (context == null || sOne != null) {
                    return;
                }
                Context app = context.getApplicationContext();
                if (app == null) {
                    app = context;
                }
                sOwner = owner;
                sApp = app;
                TbtClear r = new TbtClear(owner);
                app.registerReceiver(r, new IntentFilter(ACTION), "android.permission.WRITE_SECURE_SETTINGS", null);
                sOne = r;
            }
        } catch (Throwable t) {
            Log.w(TAG, "TBT_CLEAR receiver not registered: " + t);
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        boolean live = false;
        try {
            Object r = mOwner.getMethod("jmkClear", Context.class).invoke(null, context);
            live = Boolean.TRUE.equals(r);
        } catch (Throwable t) {
            Log.w(TAG, "TBT_CLEAR: " + (mOwner == null ? "no owner" : mOwner.getName()) + ".jmkClear: " + t);
        }
        if (!live) {
            try {
                send(new NavigationCluster(context));
            } catch (Throwable t) {
                Log.w(TAG, "TBT_CLEAR: cluster: " + t);
                return;
            }
        }
        Log.i(TAG, "TBT_CLEAR: turn-by-turn cleared (" + (live ? "live owner" : "cluster") + ")");
    }





    static boolean ownerClear() {
        Class<?> owner = sOwner;
        Context app = sApp;
        if (owner == null || app == null) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(owner.getMethod("jmkClear", Context.class).invoke(null, app));
        } catch (Throwable t) {
            Log.w(TAG, "HUD switch: " + owner.getName() + ".jmkClear: " + t);
            return false;
        }
    }


    public static void release(NavigationCluster n) {
        NavigationCluster.DestinationName d = new NavigationCluster.DestinationName();
        d.type = 0;
        d.name = "";
        n.updateTPFlexibleDestinationName(d);
        n.updateTBTInfo(8, 0, 0f, 0f, -1, 0, 0, 0, -1);
        n.updateTBTSubInfo(0f, -1, 0, 0, 0, 0, 0, 0f, -1, 0);
    }


    static void send(NavigationCluster n) {
        release(n);
        n.updateTBTSubInfo2C(0, 0, 0, 0, 0, 0, 0, 0, 0);
        byte[] lanes = new byte[81];
        lanes[0] = (byte) 0xf1;
        n.updateLaneInfo(lanes);
        byte[] list = new byte[2];
        list[0] = (byte) 0xf2;
        n.updateTPTurnListNew(list);
        n.updateTPTurnListNew(list);
    }
}

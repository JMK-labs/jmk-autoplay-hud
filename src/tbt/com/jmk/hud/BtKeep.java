package com.jmk.hud;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import android.util.Log;

/* AGPL-3.0 (see LICENSE and NOTICE.md). Wireless CarPlay keeps the phone's Bluetooth connected. */





public final class BtKeep {
    private static final String TAG = "JMKHUD";
    private static final String SWITCH = "persist.leafia.cp.keepbt";
    private static final String BRIDGE = "com.ev6.cpwl.Bridge";

    private static volatile boolean endedWireless;

    private BtKeep() { }


    public static boolean keep(boolean connect) {
        try {
            boolean wireless = flag("sCpWireless");
            boolean usb = flag("sUsb");
            boolean on = switchOn();
            String why;
            boolean keep = false;
            if (!connect) why = "disconnect";
            else if (!wireless) why = usb ? "usb" : "not-wireless";
            else if (!on) why = "switch-off";
            else { keep = true; why = "wireless"; }
            Log.i(TAG, "BtKeep: connect=" + connect + " wireless=" + wireless + " usb=" + usb + " switch=" + (on ? "on" : "off")
                    + " after-wireless-end=" + endedWireless + " from=" + caller() + " -> " + (keep ? "kept" : "stock") + " (" + why + ")");
            return keep;
        } catch (Throwable t) {
            return false;
        }
    }


    public static void start(int mode) {
        try {
            if (mode != 1) endedWireless = false;
            Log.i(TAG, "BtKeep: session started mode=" + mode);
        } catch (Throwable t) {

        }
    }


    public static void end(int mode) {
        try {
            if (mode == 1) endedWireless = true;
            Log.i(TAG, "BtKeep: session ended mode=" + mode);
        } catch (Throwable t) {

        }
    }

    private static boolean flag(String name) throws Exception {
        Field f = Class.forName(BRIDGE).getDeclaredField(name);
        f.setAccessible(true);
        return f.getBoolean(null);
    }


    private static boolean switchOn() throws Exception {
        Method m = Class.forName("android.os.SystemProperties").getMethod("get", String.class);
        Object v = m.invoke(null, SWITCH);
        return "1".equals(v);
    }

    private static String caller() {
        StackTraceElement[] st = new Throwable().getStackTrace();
        for (int i = 0; i + 1 < st.length; i++) {
            if ("keep".equals(st[i].getMethodName()) && BtKeep.class.getName().equals(st[i].getClassName())) {

                StackTraceElement c = i + 2 < st.length ? st[i + 2] : st[i + 1];
                String cn = c.getClassName();
                return cn.substring(cn.lastIndexOf('.') + 1) + "." + c.getMethodName();
            }
        }
        return "?";
    }
}

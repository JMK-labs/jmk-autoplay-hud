package com.jmk.hud;

import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */













public final class AaConn {
    private static final String TAG = "JMKHUD";
    static final String P_NW_DPI_OFF = "persist.gen5w.hud.nwdpi.off";
    static final int NW_WIDTH = 800, NW_HEIGHT = 465, NW_STOCK_DPI = 160, NW_MIN_DPI = 80;

    private AaConn() { }

    private static final Object LOCK = new Object();
    private static int conn;
    private static int askedDpi = -1;
    private static boolean askedBuf;
    private static boolean loaded;
    private static boolean dpiLogged;
    private static boolean wideSeen;
    private static boolean nwDpiOff;
    private static final boolean[] BUF_LOGGED = new boolean[64];


    public static void connect() {
        try {
            int d;
            boolean b;
            Vals.connect();
            synchronized (LOCK) {
                conn++;
                load();
                dpiLogged = false;
                wideSeen = false;
                for (int i = 0; i < BUF_LOGGED.length; i++) BUF_LOGGED[i] = false;
                d = askedDpi;
                b = askedBuf;
            }
            line("what=start dpi=" + (d < 0 ? "-" : String.valueOf(d)) + " buf=" + (b ? 1 : 0));
        } catch (Throwable t) {

        }
    }


    private static void load() {
        Vals.A a = Vals.a();
        askedDpi = a == null || a.dpi <= 0 ? -1 : a.dpi;
        askedBuf = a != null && a.frames > 0;
        nwDpiOff = isNwDpiOff();
        loaded = true;
    }

    private static boolean isNwDpiOff() {
        String v;
        Vals.Prop p = Vals.prop;
        if (p != null) {
            v = p.get(P_NW_DPI_OFF);
        } else {
            try {
                Method g = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class);
                v = (String) g.invoke(null, P_NW_DPI_OFF, "");
            } catch (Throwable t) {
                v = "";
            }
        }
        return v != null && "1".equals(v.trim());
    }


    static int pickDpi(Vals.A a, int width, int density, int asked) {
        if (a != null && width == a.width && density == a.stockDpi && asked > 0) return asked;
        return density;
    }


    static int scaleNonWideDpi(Vals.A a, int width, int height, int density, int asked, boolean seenWide, boolean off) {
        if (!off && !seenWide && a != null && a.stockDpi > 0 && asked > 0
                && width == NW_WIDTH && height == NW_HEIGHT && density == NW_STOCK_DPI) {
            int scaled = (density * asked + (a.stockDpi / 2)) / a.stockDpi;
            if (scaled < NW_MIN_DPI) scaled = NW_MIN_DPI;
            if (scaled > density) scaled = density;
            return scaled;
        }
        return density;
    }


    public static int density(int width, int height, int density) {
        try {
            int asked, r;
            boolean first;
            Vals.A a = Vals.a();
            synchronized (LOCK) {
                if (!loaded) load();
                asked = askedDpi;
                boolean isWide = a != null && width == a.width && density == a.stockDpi;
                if (isWide || width > NW_WIDTH) wideSeen = true;
                if (isWide) {
                    r = pickDpi(a, width, density, asked);
                    first = !dpiLogged;
                    if (first) dpiLogged = true;
                } else if (!wideSeen && !nwDpiOff && a != null && width == NW_WIDTH && height == NW_HEIGHT && density == NW_STOCK_DPI) {
                    r = scaleNonWideDpi(a, width, height, density, asked, false, false);
                    first = !dpiLogged;
                    if (first) dpiLogged = true;
                } else {
                    r = density;
                    first = false;
                }
            }
            if (first) line("what=dpi val=" + r + " asked=" + (asked < 0 ? "-" : String.valueOf(asked)) + " w=" + width);
            return r;
        } catch (Throwable t) {
            return density;
        }
    }


    public static int frames(Object sink, int channel, int stock) {
        try {
            int mode = startMode(sink);
            boolean b;
            boolean first = false;
            synchronized (LOCK) {
                if (!loaded) load();
                b = askedBuf;
                if (channel >= 0 && channel < BUF_LOGGED.length && !BUF_LOGGED[channel]) {
                    BUF_LOGGED[channel] = true;
                    first = true;
                }
            }
            int n = pickFrames(Vals.a(), mode, channel, stock, b);
            if (first) line("what=buf val=" + n + " asked=" + (b ? 1 : 0) + " ch=" + channel + " mode=" + (mode >= 0 && mode <= 9 ? mode : 9));
            return n;
        } catch (Throwable t) {
            return stock;
        }
    }


    static int pickFrames(Vals.A a, int mode, int channel, int stock, boolean large) {
        if (a != null && large && a.frames > 0 && mode == a.mode && (channel == a.ch0 || channel == a.ch1) && stock >= a.floor) return a.frames;
        return stock;
    }


    private static int startMode(Object sink) {
        try {
            Field f = sink.getClass().getDeclaredField("mGalReceiver");
            f.setAccessible(true);
            Object rx = f.get(sink);
            if (rx == null) return 0;
            Field m = rx.getClass().getDeclaredField("mGpmStartMode");
            m.setAccessible(true);
            return m.getInt(rx);
        } catch (Throwable t) {
            return 0;
        }
    }

    private static void line(String what) {
        try {
            Log.i(TAG, "EVT aa-conn " + what + " seq=" + EvtLine.next() + " pid=" + android.os.Process.myPid());
        } catch (Throwable t) {

        }
    }


    static void reset() {
        synchronized (LOCK) {
            conn = 0;
            askedDpi = -1;
            askedBuf = false;
            loaded = false;
            dpiLogged = false;
            wideSeen = false;
            nwDpiOff = false;
            for (int i = 0; i < BUF_LOGGED.length; i++) BUF_LOGGED[i] = false;
        }
    }
}

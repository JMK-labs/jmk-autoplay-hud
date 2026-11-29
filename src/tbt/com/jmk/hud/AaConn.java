package com.jmk.hud;

import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud 0.3.5 (AGPL-3.0, as this package; JMK's own code). Two settings of an Android Auto connection in the HKMC_GPM build, read from system properties once when
 * a connection is set up (GalConnectionSession.initGalReceiver; never live):
 *
 *   persist.gen5w.aa.dpi   240 | 216 | 200 | 195 | 180: the density of the wide (1920 px) video configuration; anything else, or nothing set, = the stock 240
 *                          (0.3.7: 195 added; 200 stays, an older AutoPlay still writes it)
 *   persist.gen5w.aa.buf   1 = 36 unacknowledged audio frames instead of 24 for the two media streams (channels 4 and 20) of a wireless session; anything else = the stock
 *
 * The density hook sits at the entry of VideoSink.nearestVideoConfiguration (width, height, density, ...): ONLY the density of the 1920-wide, stock-240 configuration changes; every other
 * configuration (800 x 465, 1240 x 720, 1280 x 480 ...), the height and the real density stay as the stock makes them, so a head unit without the 1920-wide screen type (the near-square 8" ones)
 * keeps 240 whatever the property says. The buffer hook sits in AudioSink.init in front of nativeSetMaxUnackedFrames; a wired session (the stock start mode is not 2), the voice and
 * system streams and a stock number under 24 are never changed.
 *
 * Counting (JMKHUD, one plain line each, no route data): "EVT aa-conn what=start dpi=<asked|-> buf=<0|1>" per connection, "EVT aa-conn what=dpi val=<sent> asked=<asked|-> w=<width>" the first time
 * a connection's wide configuration is judged, "EVT aa-conn what=buf val=<frames> asked=<0|1> ch=<channel> mode=<start mode>" once per connection and channel.
 * Counted per day by the settings service ("aa connection settings"). Nothing here ever throws.
 */
public final class AaConn {
    private static final String TAG = "JMKHUD";
    static final int LARGE = 36, WIRELESS = 2, STOCK_DPI = 240, WIDE = 1920;

    private AaConn() { }

    /** a test puts its own reader of the properties here */
    interface Prop {
        String get(String key);
    }

    static volatile Prop prop;
    private static final Object LOCK = new Object();
    private static int conn;
    private static int askedDpi = -1;          // a listed value, or -1
    private static boolean askedBuf;
    private static boolean loaded;
    private static boolean dpiLogged;
    private static final boolean[] BUF_LOGGED = new boolean[64];

    /** the connection is being set up: read the two properties and say so */
    public static void connect() {
        try {
            int d;
            boolean b;
            synchronized (LOCK) {
                conn++;
                load();
                dpiLogged = false;
                for (int i = 0; i < BUF_LOGGED.length; i++) BUF_LOGGED[i] = false;
                d = askedDpi;
                b = askedBuf;
            }
            line("what=start dpi=" + (d < 0 ? "-" : String.valueOf(d)) + " buf=" + (b ? 1 : 0));
        } catch (Throwable t) {
            // never worth a failure
        }
    }

    private static void load() {
        askedDpi = dpi(read("persist.gen5w.aa.dpi"));
        askedBuf = "1".equals(read("persist.gen5w.aa.buf"));
        loaded = true;
    }

    /** a listed density, else -1 */
    static int dpi(String s) {
        if (s == null) return -1;
        s = s.trim();
        if ("240".equals(s)) return 240;
        if ("216".equals(s)) return 216;
        if ("200".equals(s)) return 200;
        if ("195".equals(s)) return 195;   // 0.3.7: the owner's choice replaces 200 in AutoPlay 0.6.4; 200 stays accepted (an older AutoPlay writes it)
        if ("180".equals(s)) return 180;
        return -1;
    }

    /** the rule alone: only the stock 240 of the 1920-wide configuration, only to a listed value */
    static int pickDpi(int width, int density, int asked) {
        if (width == WIDE && density == STOCK_DPI && asked > 0) return asked;
        return density;
    }

    /** VideoSink.nearestVideoConfiguration(width, height, density, ...): the density to use */
    public static int density(int width, int height, int density) {
        try {
            int asked, r;
            boolean first;
            synchronized (LOCK) {
                if (!loaded) load();
                asked = askedDpi;
                r = pickDpi(width, density, asked);
                first = width == WIDE && density == STOCK_DPI && !dpiLogged;
                if (first) dpiLogged = true;
            }
            if (first) line("what=dpi val=" + r + " asked=" + (asked < 0 ? "-" : String.valueOf(asked)) + " w=" + width);
            return r;
        } catch (Throwable t) {
            return density;
        }
    }

    /** AudioSink.init: the frames for this sink (stock: the number it had) */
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
            int n = pickFrames(mode, channel, stock, b);
            if (first) line("what=buf val=" + n + " asked=" + (b ? 1 : 0) + " ch=" + channel + " mode=" + (mode >= 0 && mode <= 9 ? mode : 9));
            return n;
        } catch (Throwable t) {
            return stock;
        }
    }

    /** the rule alone */
    static int pickFrames(int mode, int channel, int stock, boolean large) {
        if (large && mode == WIRELESS && (channel == 4 || channel == 20) && stock >= 24) return LARGE;
        return stock;
    }

    /** AudioSink.mGalReceiver.mGpmStartMode (private fields, by name); 0 when it cannot be read */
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
            // never worth a failure
        }
    }

    private static String read(String key) {
        Prop p = prop;
        if (p != null) return p.get(key);
        try {
            Method g = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class);
            return (String) g.invoke(null, key, "");
        } catch (Throwable t) {
            return "";
        }
    }

    /** test seam */
    static void reset() {
        synchronized (LOCK) {
            conn = 0;
            askedDpi = -1;
            askedBuf = false;
            loaded = false;
            dpiLogged = false;
            for (int i = 0; i < BUF_LOGGED.length; i++) BUF_LOGGED[i] = false;
        }
    }
}

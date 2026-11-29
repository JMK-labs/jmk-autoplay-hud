package com.jmk.hud;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.HashMap;
import java.util.Map;

/** AaConn on the JVM: the Android Auto connection settings (density of the wide configuration, the audio credit window), their defaults and their count lines. */
public final class AaConnTest {
    static int fails;

    static void check(String what, boolean ok) {
        if (!ok) { fails++; System.out.println("FAIL " + what); } else System.out.println("ok   " + what);
    }

    static final class Rx { int mGpmStartMode; Rx(int m) { mGpmStartMode = m; } }

    static final class Sink { final Object mGalReceiver; Sink(Object rx) { mGalReceiver = rx; } }

    static String err(Runnable r) {
        PrintStream old = System.err;
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        System.setErr(new PrintStream(b));
        try { r.run(); } finally { System.setErr(old); }
        return b.toString();
    }

    static final Map<String, String> P = new HashMap<String, String>();

    public static void main(String[] a) {
        AaConn.prop = new AaConn.Prop() { public String get(String k) { String v = P.get(k); return v == null ? "" : v; } };
        check("dpi: the five listed values (0.3.7: 195 added, 200 kept for an older AutoPlay)", AaConn.dpi("240") == 240 && AaConn.dpi("216") == 216 && AaConn.dpi("200") == 200 && AaConn.dpi("195") == 195 && AaConn.dpi("180") == 180);
        check("dpi: anything else is none (-1)", AaConn.dpi("") == -1 && AaConn.dpi(null) == -1 && AaConn.dpi("160") == -1 && AaConn.dpi("2160") == -1 && AaConn.dpi("abc") == -1 && AaConn.dpi("0") == -1 && AaConn.dpi("-240") == -1 && AaConn.dpi("190") == -1 && AaConn.dpi("1950") == -1 && AaConn.dpi("19") == -1);
        check("dpi: spaces around a listed value are fine", AaConn.dpi(" 216 ") == 216);
        check("pickDpi: the 1920-wide stock-240 configuration takes a listed value", AaConn.pickDpi(1920, 240, 216) == 216 && AaConn.pickDpi(1920, 240, 195) == 195 && AaConn.pickDpi(1920, 240, 180) == 180);
        check("pickDpi: asked 240 or nothing leaves 240", AaConn.pickDpi(1920, 240, 240) == 240 && AaConn.pickDpi(1920, 240, -1) == 240);
        check("pickDpi: every other configuration stays (1240 x 720, 800 x 465 at 160, 1280 x 480 at 160, 1920 at 160)",
                AaConn.pickDpi(1240, 240, 216) == 240 && AaConn.pickDpi(800, 160, 216) == 160 && AaConn.pickDpi(1280, 160, 200) == 160 && AaConn.pickDpi(1920, 160, 200) == 160);
        check("pickFrames: off is stock; on = 36 for channel 4 / 20 of a wireless session", AaConn.pickFrames(2, 4, 24, false) == 24 && AaConn.pickFrames(2, 4, 24, true) == 36 && AaConn.pickFrames(2, 20, 24, true) == 36);
        check("pickFrames: wired, other channels and a stock number under 24 stay", AaConn.pickFrames(0, 4, 24, true) == 24 && AaConn.pickFrames(2, 1, 24, true) == 24 && AaConn.pickFrames(2, 4, 12, true) == 12);

        AaConn.reset();
        String o = err(new Runnable() { public void run() { AaConn.connect(); } });
        check("connect with nothing set: start dpi=- buf=0, seq and pid", o.contains("EVT aa-conn what=start dpi=- buf=0 seq=") && o.contains("pid=4242"));
        o = err(new Runnable() { public void run() { check("density with nothing set: 240", AaConn.density(1920, 720, 240) == 240); } });
        check("  the wide configuration is counted once: val=240 asked=- w=1920", o.contains("EVT aa-conn what=dpi val=240 asked=- w=1920"));
        o = err(new Runnable() { public void run() { AaConn.density(1920, 720, 240); AaConn.density(800, 465, 160); AaConn.density(1240, 720, 240); } });
        check("  not again in the same connection, and no line for the other configurations", !o.contains("EVT"));

        P.put("persist.gen5w.aa.dpi", "216"); P.put("persist.gen5w.aa.buf", "1");
        o = err(new Runnable() { public void run() { AaConn.connect(); } });
        check("connect with dpi 216 and buf 1: start dpi=216 buf=1", o.contains("what=start dpi=216 buf=1"));
        o = err(new Runnable() { public void run() {
            check("density: 1920 x 240 -> 216", AaConn.density(1920, 720, 240) == 216);
            check("density: 800 x 160 stays 160", AaConn.density(800, 465, 160) == 160);
            check("density: 1240 x 240 stays 240 (no 1920-wide screen type)", AaConn.density(1240, 720, 240) == 240);
        } });
        check("  one line for the wide configuration: val=216 asked=216", o.contains("what=dpi val=216 asked=216 w=1920") && o.indexOf("what=dpi") == o.lastIndexOf("what=dpi"));
        final Sink wireless = new Sink(new Rx(2)), wired = new Sink(new Rx(0));
        o = err(new Runnable() { public void run() { check("frames: wireless media 4 -> 36", AaConn.frames(wireless, 4, 24) == 36); AaConn.frames(wireless, 4, 24); check("frames: channel 20 -> 36", AaConn.frames(wireless, 20, 24) == 36); } });
        check("  one line per channel and connection: val=36 asked=1 ch=4 mode=2, and ch=20", o.contains("what=buf val=36 asked=1 ch=4 mode=2") && o.contains("ch=20 mode=2") && o.indexOf("ch=4 ") == o.lastIndexOf("ch=4 "));
        err(new Runnable() { public void run() { check("frames: wired stays 24", AaConn.frames(wired, 4, 24) == 24); check("frames: voice channel stays 24", AaConn.frames(wireless, 1, 24) == 24); } });
        err(new Runnable() { public void run() { check("frames: a sink without the fields = mode 0 = stock", AaConn.frames(new Object(), 4, 24) == 24); check("frames: null sink = stock", AaConn.frames(null, 4, 24) == 24); } });
        o = err(new Runnable() { public void run() { AaConn.connect(); AaConn.frames(wireless, 4, 24); AaConn.density(1920, 720, 240); } });
        check("a new connection counts its channel and its wide configuration again", o.contains("what=buf val=36") && o.contains("what=dpi val=216"));

        P.put("persist.gen5w.aa.dpi", "999"); P.put("persist.gen5w.aa.buf", "yes");
        err(new Runnable() { public void run() { AaConn.connect(); } });
        err(new Runnable() { public void run() { check("odd values: density stock", AaConn.density(1920, 720, 240) == 240); check("odd values: frames stock", AaConn.frames(wireless, 4, 24) == 24); } });
        AaConn.reset(); P.put("persist.gen5w.aa.dpi", "200"); P.put("persist.gen5w.aa.buf", "");
        err(new Runnable() { public void run() { check("no connect() yet: the properties are read at the first use", AaConn.density(1920, 720, 240) == 200); } });
        AaConn.reset(); P.put("persist.gen5w.aa.dpi", "195"); P.put("persist.gen5w.aa.buf", "");
        err(new Runnable() { public void run() { check("the property 195 reaches the 1920-wide configuration (0.3.7)", AaConn.density(1920, 720, 240) == 195 && AaConn.density(1240, 720, 160) == 160); } });
        System.out.println(fails == 0 ? "aaconn: passed" : "aaconn: FAILED " + fails);
        System.exit(fails == 0 ? 0 : 1);
    }
}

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

    /** slot a with arbitrary values: width, the stock density of that configuration, the density to use (0 = leave), the wireless mode, two channels, the frame floor, the frames to use (0 = leave) */
    static final String A_ON = "1;777;310;260;5;8,17;11;29", A_NONE = "1;777;310;0;5;8,17;11;0";
    static final Vals.A A0 = Vals.parseA(A_ON);

    static void setA(String v) { P.put(Vals.NAMES[0], v); Vals.forget(); }

    public static void main(String[] a) {
        Vals.prop = new Vals.Prop() { public String get(String k) { String v = P.get(k); return v == null ? "" : v; } };
        check("the slot a is read", A0 != null && A0.width == 777 && A0.stockDpi == 310 && A0.dpi == 260 && A0.mode == 5 && A0.ch0 == 8 && A0.ch1 == 17 && A0.floor == 11 && A0.frames == 29);
        check("pickDpi: the wide stock-density configuration takes the density asked for", AaConn.pickDpi(A0, 777, 310, 260) == 260 && AaConn.pickDpi(A0, 777, 310, 200) == 200);
        check("pickDpi: asked the stock density or nothing leaves it", AaConn.pickDpi(A0, 777, 310, -1) == 310 && AaConn.pickDpi(A0, 777, 310, 0) == 310);
        check("pickDpi: every other configuration stays (other width, other density)", AaConn.pickDpi(A0, 640, 310, 260) == 310 && AaConn.pickDpi(A0, 777, 160, 260) == 160 && AaConn.pickDpi(A0, 400, 120, 260) == 120);
        check("pickDpi: no slot: nothing changes", AaConn.pickDpi(null, 777, 310, 260) == 310);
        check("pickFrames: off is stock; on = the slot's frames for its two channels of its wireless mode", AaConn.pickFrames(A0, 5, 8, 12, false) == 12 && AaConn.pickFrames(A0, 5, 8, 12, true) == 29 && AaConn.pickFrames(A0, 5, 17, 12, true) == 29);
        check("pickFrames: another mode, another channel and a stock number under the floor stay", AaConn.pickFrames(A0, 0, 8, 12, true) == 12 && AaConn.pickFrames(A0, 5, 3, 12, true) == 12 && AaConn.pickFrames(A0, 5, 8, 10, true) == 10);
        check("pickFrames: a slot with no frames, or none, stays", AaConn.pickFrames(Vals.parseA(A_NONE), 5, 8, 12, true) == 12 && AaConn.pickFrames(null, 5, 8, 12, true) == 12);

        AaConn.reset();
        setA(A_NONE);
        String o = err(new Runnable() { public void run() { AaConn.connect(); } });
        check("connect with nothing asked: start dpi=- buf=0, seq and pid", o.contains("EVT aa-conn what=start dpi=- buf=0 seq=") && o.contains("pid=4242"));
        o = err(new Runnable() { public void run() { check("density with nothing asked: as it was", AaConn.density(777, 720, 310) == 310); } });
        check("  the wide configuration is counted once: val=310 asked=- w=777", o.contains("EVT aa-conn what=dpi val=310 asked=- w=777"));
        o = err(new Runnable() { public void run() { AaConn.density(777, 720, 310); AaConn.density(640, 465, 160); AaConn.density(1000, 720, 310); } });
        check("  not again in the same connection, and no line for the other configurations", !o.contains("EVT aa-conn"));

        setA(A_ON);
        o = err(new Runnable() { public void run() { AaConn.connect(); } });
        check("connect with a density and frames asked: start dpi=260 buf=1", o.contains("what=start dpi=260 buf=1"));
        o = err(new Runnable() { public void run() {
            check("density: the wide configuration takes 260", AaConn.density(777, 720, 310) == 260);
            check("density: another configuration stays", AaConn.density(640, 465, 160) == 160);
            check("density: another width stays", AaConn.density(1000, 720, 310) == 310);
        } });
        check("  one line for the wide configuration: val=260 asked=260", o.contains("what=dpi val=260 asked=260 w=777") && o.indexOf("what=dpi") == o.lastIndexOf("what=dpi"));
        final Sink wireless = new Sink(new Rx(5)), wired = new Sink(new Rx(0));
        o = err(new Runnable() { public void run() { check("frames: the slot's first channel", AaConn.frames(wireless, 8, 12) == 29); AaConn.frames(wireless, 8, 12); check("frames: the second channel", AaConn.frames(wireless, 17, 12) == 29); } });
        check("  one line per channel and connection: val=29 asked=1 ch=8 mode=5, and ch=17", o.contains("what=buf val=29 asked=1 ch=8 mode=5") && o.contains("ch=17 mode=5") && o.indexOf("ch=8 ") == o.lastIndexOf("ch=8 "));
        err(new Runnable() { public void run() { check("frames: another mode stays", AaConn.frames(wired, 8, 12) == 12); check("frames: another channel stays", AaConn.frames(wireless, 3, 12) == 12); } });
        err(new Runnable() { public void run() { check("frames: a sink without the fields = mode 0 = stock", AaConn.frames(new Object(), 8, 12) == 12); check("frames: null sink = stock", AaConn.frames(null, 8, 12) == 12); } });
        o = err(new Runnable() { public void run() { AaConn.connect(); AaConn.frames(wireless, 8, 12); AaConn.density(777, 720, 310); } });
        check("a new connection counts its channel and its wide configuration again", o.contains("what=buf val=29") && o.contains("what=dpi val=260"));

        // slots that are not usable: nothing changes, nothing is counted
        String[] bad = { "", "2;777;310;260;5;8,17;11;29", "1;777;310;260;5;8,17;11", "1;777;310;260;5;8,17;11;29;1", "1;0;310;260;5;8,17;11;29", "1;777;0;260;5;8,17;11;29", "1;777;310;400;5;8,17;11;29", "1;777;310;260;5;8;11;29", "1;777;310;260;5;8,17;0;29", "1;777;310;260;5;8,17;11;5", "1;777;310;-1;5;8,17;11;29", "1;777;310;26a;5;8,17;11;29" };
        boolean allOff = true;
        for (int i = 0; i < bad.length; i++) { AaConn.reset(); setA(bad[i]); if (Vals.a() != null) { allOff = false; System.out.println("not off: " + bad[i]); } }
        check("a slot a that is empty, of another format, with a wrong number of fields, a density over the stock one, one channel, no floor, frames under the floor or a field that is not a number: not there", allOff);
        AaConn.reset(); setA("");
        err(new Runnable() { public void run() { check("no slot: density stock", AaConn.density(777, 720, 310) == 310); check("no slot: frames stock", AaConn.frames(wireless, 8, 12) == 12); } });
        AaConn.reset(); setA(A_ON);
        err(new Runnable() { public void run() { check("no connect() yet: the slot is read at the first use", AaConn.density(777, 720, 310) == 260); } });
        char[] longv = new char[92]; java.util.Arrays.fill(longv, '1');
        AaConn.reset(); P.put(Vals.NAMES[0], new String(longv)); Vals.forget();
        check("a value of more characters than a property holds is not there", Vals.a() == null);

        // Non-wide (800x465 @ 160dpi) proportional DPI & wide primary configuration 100% preservation (synthetic slot values)
        P.clear();
        final String W270 = "1;1800;300;270;5;8,17;24;36";
        final String W250 = "1;1800;300;250;5;8,17;24;36";
        final String W225 = "1;1800;300;225;5;8,17;24;36";
        final String W200 = "1;1800;300;200;5;8,17;24;36";
        final String W300 = "1;1800;300;300;5;8,17;24;36";
        final String WNONE = "1;1800;300;0;5;8,17;24;36";

        // Wide 1800x720 connection: primary 1800x720 gets 270, fallback 1280x480 and 800x465 stay 160
        AaConn.reset(); setA(W270);
        err(new Runnable() { public void run() { AaConn.connect(); } });
        o = err(new Runnable() { public void run() {
            check("wide 1800x720 -> 270", AaConn.density(1800, 720, 300) == 270);
            check("wide fallback 1280x480 stays 160", AaConn.density(1280, 480, 160) == 160);
            check("wide fallback 800x465 stays 160", AaConn.density(800, 465, 160) == 160);
        } });
        check("wide logs once for w=1800 only", o.contains("what=dpi val=270 asked=270 w=1800") && o.indexOf("what=dpi") == o.lastIndexOf("what=dpi"));

        // Split-wide 1240x720 followed by 800x465 fallback: 800x465 must NOT be scaled
        AaConn.reset(); setA(W270);
        err(new Runnable() { public void run() { AaConn.connect(); } });
        err(new Runnable() { public void run() {
            check("split-wide 1240x720 stays 300", AaConn.density(1240, 720, 300) == 300);
            check("split-wide fallback 800x465 stays 160", AaConn.density(800, 465, 160) == 160);
        } });

        // Non-wide 800x465 @ 160dpi (no wide config registered): proportional DPI
        AaConn.reset(); setA(W270);
        err(new Runnable() { public void run() { AaConn.connect(); } });
        o = err(new Runnable() { public void run() {
            check("non-wide 90% -> 144", AaConn.density(800, 465, 160) == 144);
            check("non-wide wrong height 800x480 stays 160", AaConn.density(800, 480, 160) == 160);
        } });
        check("non-wide logs once for w=800", o.contains("what=dpi val=144 asked=270 w=800") && o.indexOf("what=dpi") == o.lastIndexOf("what=dpi"));

        AaConn.reset(); setA(W250);
        err(new Runnable() { public void run() { AaConn.connect(); check("non-wide 250/300 -> 133", AaConn.density(800, 465, 160) == 133); } });
        AaConn.reset(); setA(W225);
        err(new Runnable() { public void run() { AaConn.connect(); check("non-wide 225/300 -> 120", AaConn.density(800, 465, 160) == 120); } });
        AaConn.reset(); setA(W200);
        err(new Runnable() { public void run() { AaConn.connect(); check("non-wide 200/300 -> 107", AaConn.density(800, 465, 160) == 107); } });
        AaConn.reset(); setA(W300);
        err(new Runnable() { public void run() { AaConn.connect(); check("non-wide 300/300 -> 160", AaConn.density(800, 465, 160) == 160); } });
        AaConn.reset(); setA(WNONE);
        err(new Runnable() { public void run() { AaConn.connect(); check("non-wide asked=0 -> 160", AaConn.density(800, 465, 160) == 160); } });
        check("non-wide floor clamp >= 80", AaConn.scaleNonWideDpi(Vals.parseA(W270), 800, 465, 160, 100, false, false) == 80);

        // Non-wide off-switch: persist.gen5w.hud.nwdpi.off=1 -> stock 160
        AaConn.reset(); P.put(AaConn.P_NW_DPI_OFF, "1"); setA(W270);
        err(new Runnable() { public void run() { AaConn.connect(); } });
        o = err(new Runnable() { public void run() {
            check("non-wide off-switch -> stock 160", AaConn.density(800, 465, 160) == 160);
        } });
        check("non-wide off-switch emits no dpi override line", !o.contains("what=dpi"));
        P.clear();

        System.out.println(fails == 0 ? "aaconn: passed" : "aaconn: FAILED " + fails);
        System.exit(fails == 0 ? 0 : 1);
    }
}

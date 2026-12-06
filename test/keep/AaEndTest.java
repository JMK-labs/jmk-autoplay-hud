package com.jmk.hud;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;

/** AaEnd on the JVM: the counting lines of an Android Auto guidance end (no behaviour). */
public final class AaEndTest {
    static int fails;

    static void check(String what, boolean ok) {
        if (!ok) { fails++; System.out.println("FAIL " + what); } else System.out.println("ok   " + what);
    }

    static final class Mgr { int mDisplayType; float mChangedDistance; Mgr(int t, float d) { mDisplayType = t; mChangedDistance = d; } }

    static String err(Runnable r) {
        PrintStream old = System.err;
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        System.setErr(new PrintStream(b));
        try { r.run(); } finally { System.setErr(old); }
        return b.toString();
    }

    public static void main(String[] a) {
        final Mgr shown = new Mgr(161, 0f), far = new Mgr(0, 120.5f), blank = new Mgr(0, 0f);
        String o = err(new Runnable() { public void run() { AaEnd.release(shown); } });
        check("release with a turn picture still set: had=1", o.contains("EVT aa-end where=release st=- had=1 seq=") && o.contains("pid=4242"));
        o = err(new Runnable() { public void run() { AaEnd.release(far); } });
        check("release with only a distance left: had=1", o.contains("where=release st=- had=1"));
        o = err(new Runnable() { public void run() { AaEnd.release(blank); } });
        check("release with nothing left: had=0", o.contains("where=release st=- had=0"));
        o = err(new Runnable() { public void run() { AaEnd.status(blank, 2); } });
        check("status 2: where=status st=2", o.contains("where=status st=2 had=0"));
        o = err(new Runnable() { public void run() { AaEnd.status(blank, 123); AaEnd.status(blank, -1); } });
        check("a status outside 0..99 is st=-", o.indexOf("st=-") >= 0 && !o.contains("st=123") && !o.contains("st=-1"));
        o = err(new Runnable() { public void run() { AaEnd.stop(shown); } });
        check("stop: where=stop had=1", o.contains("where=stop st=- had=1"));
        o = err(new Runnable() { public void run() { AaEnd.release(null); AaEnd.release(new Object()); } });
        check("a null or foreign manager: had=0, no exception", o.contains("had=0") && o.indexOf("had=1") < 0);
        check("lines of one process count up", o.indexOf("seq=") >= 0);
        // 0.3.21: stop is the session's end: a live guidance at speed gives drop-moving (not end-moving)
        Trig.env = new Trig.Env() { public int kmh() { return 60; } public String prop(String k) { return null; } };
        Trig.clock = 100000L;
        Trig.update("aa", "left", 300, 4 * 16 + 1, -1, 4);
        o = err(new Runnable() { public void run() { AaEnd.stop(shown); } });
        check("stop: the session end tells the triggers (drop-moving at 60 km/h)", o.contains("EVT trigger code=drop-moving proj=aa"));
        o = err(new Runnable() { public void run() { AaEnd.release(shown); } });
        check("release: the frame record's end line (cluster and HUD cleared in one call)", o.contains("EVT out-end proj=aa why=release cl=cleared hud=blank"));
        System.out.println(fails == 0 ? "aaend: passed" : "aaend: FAILED " + fails);
        System.exit(fails == 0 ? 0 : 1);
    }
}

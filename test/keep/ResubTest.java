package com.jmk.hud;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;

/** Resub on the JVM: java com.jmk.hud.ResubTest (one JVM, the cases in order). */
public final class ResubTest {
    static int fails;

    static void check(String what, boolean ok) {
        if (!ok) { fails++; System.out.println("FAIL " + what); } else System.out.println("ok   " + what);
    }

    static String err(Runnable r) {
        PrintStream old = System.err;
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        System.setErr(new PrintStream(b));
        try { r.run(); } finally { System.setErr(old); }
        return b.toString();
    }

    static byte[] msg(int id) {
        return new byte[] { 0x40, 0x40, 0, 8, (byte) (id >> 8), (byte) id, 0, 0 };
    }

    static void settle() { try { Thread.sleep(300); } catch (InterruptedException e) { } }

    static String run(Runnable r) { return err(r); }

    /** 0.7.1 late: the route guidance trace (log only): the lines, the states, the windows, the cap, the end and the limit */
    static void trace() {
        Resub.traceForget();
        Resub.fwTok = null;
        check("fw: the version word of the product", "V040".equals(Resub.fwWord("NQ5.KOR.0000.V040.001.261103")) && "V039".equals(Resub.fwWord("NEEV.KOR.0000.V039.001.260902")));
        check("fw: none -> -", "-".equals(Resub.fwWord("")) && "-".equals(Resub.fwWord(null)) && "-".equals(Resub.fwWord("SP2PE.KOR.V3A.1")));
        check("fw: no SystemProperties on the JVM -> -", "-".equals(Resub.fw()));
        Resub.clock = 1000;
        String o = run(new Runnable() { public void run() { Resub.trace("handover"); } });
        check("a window opens: the start line", o.contains("EVT cp-rg start trig=handover gen=") && o.contains(" fw=- seq=") && o.contains("pid=4242"));
        Resub.clock = 1200; Resub.traceRoute(0, -1);
        Resub.clock = 1300; Resub.traceRoute(Integer.MIN_VALUE, -1);
        Resub.clock = 4000; Resub.traceRoute(3, -1);
        Resub.clock = 4100; Resub.traceManeuver();
        Resub.clock = 4200; Resub.traceRoute(3, -1);
        Resub.clock = 9000;
        o = run(new Runnable() { public void run() { Resub.traceRoute(1, 4); } });
        check("the first real update closes the window: rg / man / cur ms, the states in order, the count", o.contains("EVT cp-rg first trig=handover rg=200 man=3100 cur=8000 st=0>3>1 n=5 why=cur seq="));
        o = run(new Runnable() { public void run() { Resub.traceRoute(1, 5); Resub.traceManeuver(); } });
        check("after the window: no line", !o.contains("EVT"));
        Resub.clock = 20000;
        o = run(new Runnable() { public void run() { Resub.traceEnd("phone-stop"); } });
        check("the end: why, the last state, the real updates, the last restart and the time since it", o.contains("EVT cp-rg end why=phone-stop st=1 real=2 trig=handover ms=19000 seq="));
        o = run(new Runnable() { public void run() { Resub.traceEnd("session-end"); } });
        check("a second end: real=0, no state", o.contains("EVT cp-rg end why=session-end st=- real=0 trig=handover"));
        // a window that sees no route state 1: closed by the end
        Resub.clock = 30000;
        run(new Runnable() { public void run() { Resub.trace("source-change"); } });
        Resub.clock = 30500; Resub.traceRoute(3, 2);
        Resub.clock = 31000; Resub.traceRoute(5, 2);
        Resub.clock = 31500; Resub.traceRoute(3, 2);
        Resub.clock = 40000;
        o = run(new Runnable() { public void run() { Resub.traceEnd("source-change"); } });
        check("no route set: the end line, then the window closes with why=end (states 3>5>3, a maneuver in a calculation is not real)",
                o.contains("EVT cp-rg end why=source-change st=3 real=0 trig=source-change ms=10000") && o.contains("EVT cp-rg first trig=source-change rg=500 man=- cur=- st=3>5>3 n=3 why=end"));
        // a restart while a window is open: why=next
        Resub.clock = 50000;
        run(new Runnable() { public void run() { Resub.trace("resub"); } });
        Resub.clock = 50100;
        o = run(new Runnable() { public void run() { Resub.trace("handover"); } });
        check("a restart while open: the open one closes with why=next", o.contains("EVT cp-rg first trig=resub rg=- man=- cur=- st=- n=0 why=next") && o.contains("EVT cp-rg start trig=handover"));
        // the cap: read at the next update
        Resub.clock = 50100 + Resub.TRACE_CAP_MS + 1;
        o = run(new Runnable() { public void run() { Resub.traceRoute(1, 3); } });
        check("past the cap: the window closes with why=cap at the next update", o.contains("why=cap") && !o.contains("cur=" + (Resub.TRACE_CAP_MS + 1)));
        // at most TRACE_LINES lines in the window
        Resub.traceForget();
        Resub.clock = 2000000;
        o = run(new Runnable() { public void run() { for (int i = 0; i < 100; i++) Resub.trace("resub"); } });
        int n = 0;
        for (int i = o.indexOf("EVT cp-rg"); i >= 0; i = o.indexOf("EVT cp-rg", i + 1)) n++;
        check("at most " + Resub.TRACE_LINES + " lines in " + Resub.TRACE_WINDOW_MS + " ms", n == Resub.TRACE_LINES);
        Resub.clock = 2000000 + Resub.TRACE_WINDOW_MS;
        o = run(new Runnable() { public void run() { Resub.trace("resub"); } });
        check("the next window writes again", o.contains("EVT cp-rg"));
        // Evt: a counted CarPlay end writes the end line; why=restart opens a resub window; a not counted end writes none; the source restart opens a source-change window
        Resub.traceForget();
        Resub.clock = 3000000;
        o = run(new Runnable() { public void run() { Evt.end("phone-stop", "cp", null); } });
        check("Evt.end counted: the cp-rg end line", o.contains("EVT cp-rg end why=phone-stop"));
        o = run(new Runnable() { public void run() { Evt.end("phone-stop", "cp", null, false); } });
        check("Evt.end not counted: no cp-rg line", !o.contains("EVT cp-rg"));
        o = run(new Runnable() { public void run() { Evt.end("restart", "cp", null); } });
        check("Evt.end why=restart: the end line, then a resub window", o.contains("EVT cp-rg end why=restart") && o.contains("EVT cp-rg start trig=resub"));
        o = run(new Runnable() { public void run() { Evt.restart(new com.daudio.app.dipo.e.b()); } });
        check("Evt.restart: a source-change window (the resub one closes with why=next)", o.contains("EVT cp-rg first trig=resub") && o.contains("why=next") && o.contains("EVT cp-rg start trig=source-change"));
        Resub.clock = -1;
        Resub.traceForget();
    }


    /** 0.7.1 late: the kill switch hud_rgtrace=0 (persist.gen5w.hud.rgtrace.off): no cp-rg line, RawLanes does not reach Resub; absent = the trace as before */
    static void rgtrace() throws Exception {
        java.lang.reflect.Field looked = RawLanes.class.getDeclaredField("rgLooked");
        looked.setAccessible(true);
        Resub.traceForget();
        RawLanes.rgPropTest = "1";
        RawLanes.rgForget();
        looked.setBoolean(null, false);
        Resub.clock = 5000000;
        String o = run(new Runnable() { public void run() {
            Resub.trace("handover");
            RawLanes.rgRoute(3, -1);
            RawLanes.rgManeuver();
            Resub.traceRoute(1, 2);
            Resub.traceManeuver();
            Resub.traceEnd("phone-stop");
            Evt.end("restart", "cp", null);
            Evt.restart(new com.daudio.app.dipo.e.b());
        } });
        check("rgtrace off: no cp-rg line (trace, route, maneuver, end, Evt.end, Evt.restart)", !o.contains("EVT cp-rg"));
        check("rgtrace off: RawLanes does not reach Resub (the lookup never ran)", !looked.getBoolean(null));
        RawLanes.rgPropTest = "true";
        RawLanes.rgForget();
        check("rgtrace: \"true\" also reads off", RawLanes.rgOff());
        RawLanes.rgPropTest = "0";
        RawLanes.rgForget();
        check("rgtrace: \"0\" is on", !RawLanes.rgOff());
        RawLanes.rgPropTest = null;   // absent (no SystemProperties on the JVM): on, the trace as before
        RawLanes.rgForget();
        o = run(new Runnable() { public void run() {
            Resub.trace("handover");
            RawLanes.rgRoute(1, 2);
        } });
        check("rgtrace absent: the trace as before (start, then first through RawLanes)", o.contains("EVT cp-rg start trig=handover") && o.contains("EVT cp-rg first trig=handover") && o.contains("why=cur"));
        check("rgtrace absent: RawLanes reached Resub", looked.getBoolean(null));
        Resub.clock = -1;
        Resub.traceForget();
    }

    public static void main(String[] a) throws Exception {
        com.daudio.app.dipo.e.u.leafiaOwner = null;
        String o = err(new Runnable() { public void run() { Resub.restart(0); } });
        check("owner not there yet: res=none, the line says why=restart gen=0", o.contains("EVT cp-resub why=restart gen=0 res=none") && o.contains("pid=4242"));
        o = err(new Runnable() { public void run() { Resub.iapIn(msg(0x5200), 8); } });
        check("no restart ran: a route-guidance message gives no line", !o.contains("EVT"));

        com.daudio.app.dipo.e.u.leafiaOwner = new Object();
        o = err(new Runnable() { public void run() { Resub.restart(0); } });
        check("an owner without the method: res=err, never an exception", o.contains("res=err"));
        o = err(new Runnable() { public void run() { Resub.iapIn(msg(0x5200), 8); } });
        check("a failed restart waits for nothing", !o.contains("EVT"));

        com.daudio.app.dipo.e.u.leafiaOwner = new com.daudio.app.dipo.e.b();
        int before = com.daudio.app.dipo.e.b.restarts;
        o = err(new Runnable() { public void run() { Resub.identified(); settle(); } });
        check("the first noti 0 of the first generation: one restart, res=ok", com.daudio.app.dipo.e.b.restarts == before + 1 && o.contains("EVT cp-resub why=restart gen=0 res=ok"));
        o = err(new Runnable() { public void run() { Resub.identified(); Resub.identified(); settle(); } });
        check("more noti 0 of the same generation: nothing", com.daudio.app.dipo.e.b.restarts == before + 1 && !o.contains("EVT cp-resub why"));
        o = err(new Runnable() { public void run() { Resub.iapIn(msg(0x5204), 8); Resub.iapIn(new byte[] { 1, 2, 3 }, 3); Resub.iapIn(null, 5); } });
        check("a lane message, a short buffer and null do not count as the first guidance message", !o.contains("EVT"));
        o = err(new Runnable() { public void run() { Resub.iapIn(msg(0x5202), 8); } });
        check("the first route-guidance message after the restart: one line, gen and ms", o.contains("EVT cp-resub-first gen=0 ms=") && o.contains("seq="));
        o = err(new Runnable() { public void run() { Resub.iapIn(msg(0x5200), 8); Resub.iapIn(msg(0x5201), 8); } });
        check("later messages: no line", !o.contains("EVT"));

        Resub.session();
        o = err(new Runnable() { public void run() { Resub.identified(); settle(); } });
        check("a new connection: one restart again, gen=1", com.daudio.app.dipo.e.b.restarts == before + 2 && o.contains("res=ok") && o.contains("gen=1"));
        Resub.session();
        o = err(new Runnable() { public void run() { Resub.iapIn(msg(0x5200), 8); } });
        check("a new connection forgets a restart that never saw a message", !o.contains("EVT"));
        trace();
        rgtrace();
        check("PROP_DELAY_MS fits KitKat (<=31B)", Resub.PROP_DELAY_MS.length() <= 31);
        check("parseDelayMs: empty/0/low/high/bad -> 0",
                Resub.parseDelayMs(null) == 0 && Resub.parseDelayMs("") == 0
                && Resub.parseDelayMs("0") == 0 && Resub.parseDelayMs("1999") == 0
                && Resub.parseDelayMs("15001") == 0 && Resub.parseDelayMs("abc") == 0);
        check("parseDelayMs: bounds 2000..15000 accepted",
                Resub.parseDelayMs("2000") == 2000 && Resub.parseDelayMs("5000") == 5000
                && Resub.parseDelayMs("15000") == 15000);
        // LOW-3: combined 0x5201 + 0x5202 in one buffer sets seenActive; traceRoute active/rerouting states set seenActive
        Resub.session();
        check("LOW-3: fresh session has seenActive=false", !Resub.isSeenActive());
        byte[] combo = new byte[16];
        System.arraycopy(msg(0x5201), 0, combo, 0, 8);
        System.arraycopy(msg(0x5202), 0, combo, 8, 8);
        Resub.iapIn(combo, combo.length);
        check("LOW-3: 0x5201 followed by 0x5202 in same buffer sets seenActive", Resub.isSeenActive());
        Resub.session();
        Resub.traceRoute(5, -1);
        check("LOW-3: traceRoute rerouting state=5 sets seenActive", Resub.isSeenActive());
        System.out.println(fails == 0 ? "resub: passed" : "resub: FAILED " + fails);
        System.exit(fails == 0 ? 0 : 1);
    }
}

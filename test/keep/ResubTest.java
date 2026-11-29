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
        System.out.println(fails == 0 ? "resub: passed" : "resub: FAILED " + fails);
        System.exit(fails == 0 ? 0 : 1);
    }
}

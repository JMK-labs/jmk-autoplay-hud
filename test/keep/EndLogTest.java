package com.jmk.hud;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;

/** The count line of every blank: java com.jmk.hud.EndLogTest (one JVM, the cases in order). */
public final class EndLogTest {
    static int fails;

    static void check(String what, boolean ok) {
        if (!ok) { fails++; System.out.println("FAIL " + what); } else System.out.println("ok   " + what);
    }

    /** A stand-in for the stock class: the funnel is sendHudBlank, called by a method with the stock's name. */
    static final class Fake {
        void sendHudBlank() { EndLog.blank(); }
        void disconnected() { sendHudBlank(); }
        void leafiaSourceCheck() { sendHudBlank(); }
        void nS() { sendHudBlank(); }
        void zz() { sendHudBlank(); }
        void somethingLong() { sendHudBlank(); }
    }

    /** 0.3.21: the bridge's funnel with its state (u.jmkShown, u.Ak, u.mHudType) */
    static final class Fake2 {
        final Object ak;
        boolean shown;
        int hud;
        Fake2(Object ak) { this.ak = ak; }
        void sendHudBlank() { EndLog.blank(shown, ak, hud); shown = false; hud = -1; }
        void disconnected() { sendHudBlank(); }
        void leafiaSourceCheck() { sendHudBlank(); }
        void nS() { sendHudBlank(); }
    }

    enum St { SAME, ENABLE, DISABLE }

    public static final class Mode { final int v; Mode(int v) { this.v = v; } public int getTurnByTurn() { return v; } }

    /** the stock mode service: mK() and its two DiPOMode fields */
    public static final class Au {
        Mode wL = new Mode(1), wM = new Mode(0);
        public St mK() { return St.DISABLE; }
    }

    static String runAll(Runnable r) {
        PrintStream old = System.err;
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        System.setErr(new PrintStream(b));
        try { r.run(); } finally { System.setErr(old); }
        return b.toString();
    }

    static String run(Runnable r) {
        PrintStream old = System.err;
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        System.setErr(new PrintStream(b));
        try { r.run(); } finally { System.setErr(old); }
        String evt = "";
        for (String l : b.toString().split("\n")) if (l.contains("EVT tbt-end")) evt = l;
        return evt;
    }

    public static void main(String[] a) {
        final Fake f = new Fake();
        String e = run(new Runnable() { public void run() { f.disconnected(); } });
        check("session end: why=session-end proj=cp, no trig, seq and pid", e.contains("why=session-end") && e.contains("proj=cp") && !e.contains("trig=") && e.contains("seq=1") && e.contains("pid=4242"));
        e = run(new Runnable() { public void run() { f.leafiaSourceCheck(); } });
        check("source change: why=source-change", e.contains("why=source-change") && e.contains("seq=") && !e.contains("seq=1 "));
        Keep.endsBy("phone-stop", null);
        e = run(new Runnable() { public void run() { f.nS(); } });
        check("a cause set by Keep wins over the stock name: why=phone-stop", e.contains("why=phone-stop") && !e.contains("trig="));
        e = run(new Runnable() { public void run() { f.nS(); } });
        check("the cause is used once: the next stock end is other, trig=stock-ns", e.contains("why=other") && e.contains("trig=stock-ns"));
        Keep.endsBy("other", "silence");
        e = run(new Runnable() { public void run() { f.zz(); } });
        check("other with the hook name: trig=silence", e.contains("why=other") && e.contains("trig=silence"));
        e = run(new Runnable() { public void run() { f.somethingLong(); } });
        check("a long unknown stock name is other, trig=other", e.contains("why=other") && e.contains("trig=other"));
        // 0.3.21: the funnel ends the cluster's turn-by-turn too (when our last cluster frame was a picture), and counts only when something was showing
        final com.hkmc.cluster.NavigationCluster nc = new com.hkmc.cluster.NavigationCluster();
        final Fake2 g = new Fake2(nc);
        g.shown = true; g.hud = 67;
        String all = runAll(new Runnable() { public void run() { g.disconnected(); } });
        check("D1: a picture on the cluster, the session ended: the stock release calls go out (destination, no icon, sub info) in the same blank",
                com.hkmc.cluster.NavigationCluster.CALLS.toString().equals("[dest , tbt 8, sub]"));
        check("D1: counted, the out-end line says cluster cleared, HUD blank", all.contains("EVT tbt-end why=session-end proj=cp") && all.contains("EVT out-end proj=cp why=session-end cl=cleared hud=blank"));
        check("D1: a cleared cluster leaves no 'shown' for the funnel", !EndLog.clusterLeft());
        // 0.3.22: stock-ns (the built-in navigation may be taking the cluster) and a changed route source blank the HUD only
        com.hkmc.cluster.NavigationCluster.CALLS.clear();
        g.shown = true; g.hud = 67;
        all = runAll(new Runnable() { public void run() { g.nS(); } });
        check("0.3.22: stock-ns: the cluster is not touched, the HUD is blanked, counted", com.hkmc.cluster.NavigationCluster.CALLS.isEmpty()
                && all.contains("EVT tbt-end why=other proj=cp trig=stock-ns") && all.contains("EVT out-end proj=cp why=other cl=held hud=blank") && all.contains("cluster held"));
        check("0.3.22: a held cluster is no end miss (end=0 in the sums)", !all.contains("end=1"));
                EndLog.clusterLeft();
        g.shown = true; g.hud = 67;
        all = runAll(new Runnable() { public void run() { g.leafiaSourceCheck(); } });
        check("0.3.22: source change: the cluster is not touched either", com.hkmc.cluster.NavigationCluster.CALLS.isEmpty() && all.contains("cl=held hud=blank"));
        check("0.3.22: clusterLeft is true after a held blank, then false (read once)", EndLog.clusterLeft() && !EndLog.clusterLeft());
        g.shown = true; g.hud = 67;
        Keep.endsBy("phone-stop", null);
        all = runAll(new Runnable() { public void run() { g.nS(); } });
        check("0.3.22: the end of the phone's guidance through the same stock path: the cluster is cleared", com.hkmc.cluster.NavigationCluster.CALLS.toString().equals("[dest , tbt 8, sub]")
                && all.contains("cl=cleared") && !EndLog.clusterLeft());
        com.hkmc.cluster.NavigationCluster.CALLS.clear();
        g.shown = false; g.hud = -1;
        all = runAll(new Runnable() { public void run() { g.disconnected(); } });
        check("a second run of the funnel with nothing showing: no cluster call, not counted, the log says so", com.hkmc.cluster.NavigationCluster.CALLS.isEmpty()
                && !all.contains("EVT tbt-end") && all.contains("nothing was showing: not counted") && !all.contains("EVT out-end"));
        g.shown = false; g.hud = 112;
        all = runAll(new Runnable() { public void run() { g.leafiaSourceCheck(); } });
        check("a HUD frame only (the cluster showed no icon): counted, the cluster left alone (cl=none)", com.hkmc.cluster.NavigationCluster.CALLS.isEmpty()
                && all.contains("EVT tbt-end why=source-change") && all.contains("cl=none hud=blank"));
        final Fake2 h = new Fake2(null);
        h.shown = true; h.hud = 67;
        all = runAll(new Runnable() { public void run() { h.nS(); } });
        check("no cluster object: cl=kept, counted as an end miss", all.contains("cl=kept hud=blank") && all.contains("end=1"));
        all = runAll(new Runnable() { public void run() { EndLog.mode(new Au()); g.shown = true; g.nS(); } });
        check("the stock mode values: one Route line, and the stock-ns blank carries them", all.contains("Route: stock mode change st=DISABLE tbt=1->0")
                && all.contains("blanked by stock method nS (st=DISABLE tbt=1->0)"));
        all = runAll(new Runnable() { public void run() { EndLog.mode(null); EndLog.mode(new Object()); } });
        check("mode: a null or foreign object: nothing thrown", all.contains("st=? tbt=?->?"));
        System.out.println(fails == 0 ? "endlog: passed" : "endlog: FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}

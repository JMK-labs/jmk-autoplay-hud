package com.jmk.hud;

import android.content.Context;
import android.content.Intent;
import android.os.Binder;
import android.os.Handler;
import android.os.SystemClock;
import android.os.SystemProperties;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * hud_ev (PROCESS-FLOWS 6z.6): the process that said something lives or not ({@link Alive}), in place of "it is old, so it is dead": the owner's receipt, the stock navigation's record
 * (every mix of old and new versions), the phone's bar and the restore after the phone's guidance, through the real broadcasts of the real classes on a clock of the test.
 */
public final class EvTest {
    static int ok, bad;

    static void eq(String what, Object want, Object got) {
        if (String.valueOf(want).equals(String.valueOf(got))) ok++;
        else { bad++; System.out.println("FAIL " + what + ": want " + want + ", got " + got); }
    }

    /** a car's /proc: pid -> start time */
    static final class Proc implements Alive.Env {
        final Map<Integer, Long> start = new HashMap<Integer, Long>();
        String boot = "11111111-2222-3333-4444-555555555555\n", comm = "roid.projection.sink";
        int pid = 100;
        boolean noProc, unreadable, off;
        public String getProp(String k) { return k.equals(Alive.PROP_OFF) && off ? "1" : ""; }
        public String read(String p) {
            if (noProc) return null;
            if (p.endsWith("boot_id")) return boot;
            Long s = start.get(Integer.valueOf(p.split("/")[2]));
            if (s == null || (unreadable && !p.contains("/" + pid + "/"))) return null;
            return p.split("/")[2] + " (" + comm + ") S 60 60 0 0 -1 4194624 1 0 0 0 1 2 0 0 20 0 9 0 " + s + " 1 2 3 4\n";
        }
        public boolean exists(String p) { return !noProc && start.containsKey(Integer.valueOf(p.split("/")[2])); }
        public long nowMs() { return SystemClock.now; }
        public int pid() { return pid; }
    }

    static Proc proc() {
        Proc p = new Proc();
        p.start.put(100, 500L);
        Alive.env = p;
        Alive.resetForTest();
        return p;
    }

    static final String[] ST = { "gone", "unknown", "here" };

    static String st(int s) { return ST[s + 1]; }

    static void alive() {
        Proc p = proc();
        p.start.put(300, 90000L);   // started at 900.00 s
        eq("wrote: it lives", "here", st(Alive.wrote(300, 950000L)));
        eq("wrote: written in its first moment (rounding)", "here", st(Alive.wrote(300, 899995L)));
        eq("wrote: no such process", "gone", st(Alive.wrote(301, 950000L)));
        eq("wrote: the pid is another's now: it started after that was written", "unknown", st(Alive.wrote(300, 100000L)));
        p.comm = "x) S 1 (y";
        eq("a name with brackets and blanks", "here", st(Alive.wrote(300, 950000L)));
        String me = Alive.me();
        eq("me", "100 500 11111111-2222-3333-4444-555555555555", me);
        eq("same: it lives", "here", st(Alive.same(me)));
        p.pid = 300;
        eq("  asked by another process", "here", st(Alive.same(me)));
        p.start.put(100, 777L);
        eq("same: the pid given out again", "gone", st(Alive.same(me)));
        p.start.remove(100);
        eq("same: gone", "gone", st(Alive.same(me)));
        p.start.put(100, 500L);
        p.boot = "other\n";
        Alive.resetForTest();
        eq("same: a record of another boot says nothing", "unknown", st(Alive.same(me)));
        for (String s : new String[] { "", "1", "1 2", "a 2 b", "0 2 other", "1 -2 other", "1 2 other x", "1  other" }) eq("same: no record [" + s + "]", "unknown", st(Alive.same(s)));
        p.unreadable = true;
        eq("another process cannot be read: not known", "unknown", st(Alive.wrote(100, 950000L)));
        p = proc();
        p.noProc = true;
        eq("no /proc at all: not known, never \"gone\"", "unknown unknown null", st(Alive.wrote(300, 1L)) + " " + st(Alive.same(me)) + " " + Alive.me());
        eq("PROP_OFF <= 31", true, Alive.PROP_OFF.length() <= 31);
    }

    /** the owner's receipt */
    static final class Main implements MainOwner.Env {
        String v = "";
        public String getProp(String k) { return k.equals(MainOwner.PROP_MAIN) ? v : ""; }
        public boolean setProp(String k, String x) { if (k.equals(MainOwner.PROP_MAIN)) v = x; return true; }
        public long nowMs() { return SystemClock.now; }
        public int pid() { return Alive.env.pid(); }
    }

    static String roles() { return MainOwner.activeRole() + "/" + (MainOwner.hasActivePhoneOwner() ? 1 : 0); }

    static Main main(Proc p, int pid, long started) {
        Main m = new Main();
        MainOwner.env = m;
        MainOwner.sink = new StringBuilder();
        MainOwner.resetForTest();
        p.start.put(pid, started);
        p.pid = pid;
        MainOwner.commitSent(MainOwner.ROLE_AA);
        p.pid = 100;   // read by the navigation's process
        return m;
    }

    /** 0.8.4's answer */
    static String before(String v, long now) {
        MainOwner.Receipt r = MainOwner.parse(v);
        int role = r == null || !r.active || r.elapsedMs > now + 5000L || now - r.elapsedMs > 180000L ? 0 : r.role;
        return role + "/" + (role == 1 || role == 2 ? 1 : 0);
    }

    static void owner() {
        SystemClock.now = 5000000L;
        Proc p = proc();
        Main m = main(p, 4001, 1000L);
        eq("receipt: the format is the one of before", true, m.v.startsWith("1;1;4001;1;5000000;1"));
        eq("receipt: drawn just now", "1/1", roles());
        p.start.remove(4001);
        eq("receipt: its app died: no owner at once (before: for 3 minutes nobody could draw)", "0/0", roles());
        p.start.put(4001, 1000L);
        SystemClock.now += 600000L;
        eq("receipt: it lives and is silent for 10 minutes: still its lanes; the restore and the junction pictures go by the stock's own answer after 3", "1/0", roles());
        p.start.put(4001, 520000L);
        eq("receipt: the pid is another's: the age ends it", "0/0", roles());
        SystemClock.now = 5100000L;
        eq("receipt:   and not before", "1/1", roles());
        p.off = true;
        p.start.remove(4001);
        Alive.resetForTest();
        eq("hud_ev=0: dead for 100 s: the owner still, as before", "1/1", roles());
        // the same over many receipts and moments: hud_ev=0, and a /proc that cannot be read, give 0.8.4's answer
        Random r = new Random(7);
        int differ = 0;
        for (int i = 0; i < 40000; i++) {
            Proc q = proc();
            if (r.nextBoolean()) q.off = true; else q.noProc = true;
            m.v = r.nextInt(20) == 0 ? "junk" : "1;" + (1 + r.nextInt(3)) + ";" + (90 + r.nextInt(20)) + ";" + (1 + r.nextInt(5)) + ";" + r.nextInt(400000) + ";" + r.nextInt(2);
            SystemClock.now = r.nextInt(500000);
            if (!roles().equals(before(m.v, SystemClock.now))) differ++;
        }
        eq("hud_ev=0 or no answer from /proc: 40,000 receipts as in 0.8.4", 0, differ);
    }

    /** the stock navigation's files, one disk for the writer and every reader */
    static final class Disk implements NaviPri.Env, PhoneGate.Env {
        String line, who;
        final Map<String, String> props = new HashMap<String, String>();
        int lines, whos;
        boolean whoFails;
        public String getProp(String k) { String v = props.get(k); return v == null ? "" : v; }
        public String readHead(String p, int max) { String s = p.equals(PhoneGate.NAVI_FILE) ? line : p.equals(PhoneGate.NAVI_WHO) ? who : null; return s == null ? null : s.length() > max ? s.substring(0, max) : s; }
        public long nowMs() { return SystemClock.now; }
        public long bootSec() { return 1765000000L; }
        public boolean publish(String l) { lines++; line = l; return true; }
        public boolean publishWho(String l) { whos++; if (whoFails) return false; who = l; return true; }
        public boolean unpublish() { line = null; who = null; return true; }
        public void routeEnded() { }
        public void log(String s) { }
        /** the answer of a phone app of this version / of 0.8.4 */
        String asks() { PhoneGate.resetForTest(); return PhoneGate.naviStock() ? "stock" : "phone"; }
        String asksOld() { return PhoneGate.naviLine(line, SystemClock.now, 1765000000L) ? "stock" : "phone"; }
        String both() { return asks() + "/" + asksOld(); }
    }

    static Disk disk(Proc p) {
        SystemClock.now += 100000L;
        Disk d = new Disk();
        NaviPri.env = d;
        PhoneGate.env = d;
        NaviPri.resetForTest();
        PhoneGate.resetForTest();
        d.props.put(NaviPri.PROP_STOCK, "1");
        return d;
    }

    static void navi() {
        eq("one name", NaviPri.WHO_FILE + NaviPri.PROP_STOCK + NaviPri.PROP_STOCK_OFF, PhoneGate.NAVI_WHO + PhoneGate.PROP_PRI_STOCK + PhoneGate.PROP_STOCK_OFF);
        Proc p = proc();
        Disk d = disk(p);
        NaviPri.onPost(0x835, 1);
        eq("the stock begins to win: new reader / old reader", "stock/stock", d.both());
        eq("  who: once", "stock 100 500 11111111-2222-3333-4444-555555555555\n", d.who);
        for (int i = 0; i < 100; i++) { SystemClock.now += 300; NaviPri.route(true); }
        eq("  30 s later: said once; the line still goes on for an old reader", "1 true stock/stock", d.whos + " " + (d.lines > 8) + " " + d.both());
        SystemClock.now += 60000L;
        eq("  a minute without a hook call (it lives): stock; the old reader forgot it after 8 s", "stock/phone", d.both());
        NaviPri.route(true);
        p.start.remove(100);
        p.start.put(200, 100L);
        p.pid = 200;   // the phone's app asks
        eq("  it dies: phone at once (the old reader: up to 8 s nothing is drawn)", "phone/stock", d.both());
        p.start.put(100, 70000L);
        eq("  its pid given out again: the same", "phone/stock", d.both());

        p = proc(); d = disk(p);
        NaviPri.onPost(0x835, 1);
        d.props.put(NaviPri.PROP_STOCK, "");
        eq("the user takes the setting back: phone at the next look, no hook call needed", "phone/stock", d.both());
        d.props.put(NaviPri.PROP_STOCK, "1");
        d.props.put(NaviPri.PROP_STOCK_OFF, "1");
        eq("  the stock switched off altogether: the same", "phone", d.asks());

        p = proc(); d = disk(p);
        NaviPri.onPost(0x835, 1);
        NaviPri.onPost(0x835, 0);
        eq("the route ends: both files gone", "null null phone/phone", d.line + " " + d.who + " " + d.both());
        NaviPri.onPost(0x835, 1);
        eq("  the next route: said again", "2 stock/stock", d.whos + " " + d.both());

        // versions: an old navigation patch (or a stock navigation) and new phone apps, and the other way round
        p = proc(); d = disk(p);
        d.line = "stock " + SystemClock.now + " b1765000000\n";
        eq("old navigation patch, new reader: its line decides", "stock", d.asks());
        SystemClock.now += 8001L;
        eq("  and gets old as before", "phone", d.asks());
        d.who = "stock 100 500 99999999-2222-3333-4444-555555555555\n";
        d.line = "stock " + SystemClock.now + " b1765000000\n";
        eq("old navigation patch beside a record left by another boot: the line decides", "stock", d.asks());
        d.line = null;
        eq("  stock navigation (rolled back), only that leftover: phone", "phone", d.asks());

        p = proc(); d = disk(p);
        d.whoFails = true;
        NaviPri.onPost(0x835, 1);
        eq("the record cannot be written: the line as before", "stock/stock", d.both());
        d.whoFails = false;
        SystemClock.now += 2600L;
        NaviPri.route(true);
        eq("  tried again with the next line", true, d.who != null);
        p = proc(); d = disk(p);
        p.off = true;
        NaviPri.onPost(0x835, 1);
        eq("hud_ev=0: no record, the line as before", "0 null stock/stock", d.whos + " " + d.who + " " + d.both());
        p = proc(); d = disk(p);
        NaviPri.onPost(0x835, 1);
        p.off = true;
        Alive.resetForTest();
        SystemClock.now += 8001L;
        eq("  switched off later: the readers go by the line", "phone/phone", d.both());
        NaviPri.onPost(0x835, 0);
        eq("  the record goes away all the same", "null", d.who);
        p = proc(); p.noProc = true; d = disk(p);
        NaviPri.onPost(0x835, 1);
        eq("no /proc: as before", "null stock/stock", d.who + " " + d.both());
    }

    // ------------------------------------------------------------------------------------------------ the bar and the restore, the navigation's process
    public static boolean guides;   // the stock's own answers: a phone guides

    public static final class Dipo { public boolean isDiPOTurnByTurnMode() { return guides; } }

    /** the stock cluster object: the bar of each trap frame that went out */
    public static final class Cluster {
        final List<Integer> bars = new ArrayList<Integer>();
        public void updateTBTTrapInfo(int a0, int a1, int a2, int a3, int a4, int a5, int a6, int a7, int a8, int a9, int a10, int bar, int a12, int a13, int a14, int a15, int a16) { bars.add(bar); }
        void frame() { updateTBTTrapInfo(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, NaviBar.trap17(this, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 20, 0, 0, 0, 0, 0), 0, 0, 0, 0, 0); NaviBar.after(); }
        int bar() { return bars.get(bars.size() - 1); }
    }

    public static int restored;
    public static void sendClusterData(int t, int[] i, double[] d, String[] s, byte[] b) { if (t == StockClusterRestore.TYPE_TBT_INFO) restored++; }
    public static boolean leafiaProjectionRoute() { return guides; }

    static void bar(Binder who, int v) {
        Intent i = new Intent(Bar.ACTION);
        i.putExtra(Bar.EXTRA_BAR, v);
        if (who != null) { android.os.Bundle b = new android.os.Bundle(); b.putBinder(Bar.EXTRA_WHO, who); i.putExtras(b); }
        android.app.ActivityThread.currentApplication().sendBroadcast(i);
        Handler.run(1000);
    }

    static void sound(String a) { android.app.ActivityThread.currentApplication().sendBroadcast(new Intent(a)); }

    /** a phone guides, the sound went off, and the 6 s of looking are over: 1 = the cluster still waits for its restore */
    static void episode() {
        guides = true;
        restored = 0;
        sound(StockClusterRestore.ACTION_SOUND_OFF);
        StockClusterRestore.onData(true, StockClusterRestore.TYPE_CROSSROAD, null, new String[] { "x" }, null);
        sound(StockClusterRestore.ACTION_SOUND_ON);
        Handler.run(20000);
    }

    static void phone() {
        Proc p = proc();
        SystemProperties.P.clear();
        Context.dipo = new Dipo();
        guides = true;
        MainOwner.env = new Main();
        NaviPri.resetForTest();
        Cluster c = new Cluster();
        StockClusterRestore.bind(EvTest.class, EvTest.class);
        c.frame();
        StockClusterRestore.onData(false, StockClusterRestore.TYPE_TBT_INFO, new int[] { 8, 0, 3, 0, 0, 0, 15, 0 }, null, null);
        eq("the stock's own bar", 20, c.bar());

        Binder a = new Binder();
        bar(a, 70);
        eq("the phone's bar", 70, c.bar());
        eq("  its process is watched, once", 1, a.links.size());
        bar(a, 60);
        eq("  the next value of the same app: not linked again", "60 1", c.bar() + " " + a.links.size());
        Handler.run(600000);
        eq("a phone silent for 10 minutes that still guides keeps its bar (before: 3 minutes)", 60, c.bar());
        guides = false;
        Handler.run(181000);
        eq("  a \"none\" that got lost: the stock's own answer ends it at the latest look", 20, c.bar());
        guides = true;
        bar(a, 50);
        a.die();
        Handler.run(1000);
        eq("the phone's app dies: the stock bar at once, though the stock still answers \"a phone guides\"", 20, c.bar());
        c.frame();
        eq("  and stays", 20, c.bar());
        Binder b = new Binder(), b2 = new Binder();
        bar(b, 40);
        bar(b2, 30);
        eq("another phone app speaks: that one is watched, the first is let go", "30 0 1", c.bar() + " " + b.links.size() + " " + b2.links.size());
        b.die();
        Handler.run(1000);
        eq("  the first one's death means nothing", 30, c.bar());
        bar(b2, 35);
        b2.die();   // told, but this class's thread has not got to it yet
        Binder b3 = new Binder();
        bar(b3, 45);
        eq("  nor does a death that is handled after the next app has spoken", 45, c.bar());
        b2 = b3;
        Binder dead = new Binder();
        dead.dead = true;
        bar(dead, 80);
        eq("a Binder that is dead already: the bar as before, 3 minutes", 80, c.bar());
        Handler.run(181000);
        eq("  over after them", 20, c.bar());
        bar(null, 90);
        eq("an older phone patch (no Binder): the bar", 90, c.bar());
        Handler.run(181000);
        eq("  and its 3 minutes, as before", 20, c.bar());

        // B7
        bar(b2, 70);
        episode();
        eq("restore: the phone guides on after the sound: nothing yet, the 6 s are over", 0, restored);
        guides = false;
        Handler.run(30000);
        eq("  its end, not told: the cluster stays as it is (as before)", 0, restored);
        guides = true;
        episode();
        guides = false;
        bar(b2, Bar.NONE);
        eq("restore: \"none\" from the phone: the stock's picture is back within a second", 1, restored);
        bar(b2, 70);
        bar(b2, Bar.NONE);
        Handler.run(30000);
        eq("  once", 1, restored);
        guides = true;
        bar(b2, 70);
        episode();
        bar(b2, Bar.NONE);
        eq("\"none\" while the stock still says a phone guides: not yet", 0, restored);
        Handler.run(2000);
        guides = false;
        Handler.run(1000);
        eq("  the looks go on for 6 s from there and find it", 1, restored);
        guides = true;
        bar(b2, 70);
        episode();
        guides = false;
        b2.die();
        Handler.run(1000);
        eq("restore: the phone's app dies: the same", 1, restored);
        p.off = true;
        Alive.resetForTest();
        Binder n = new Binder();
        guides = true;
        bar(n, 70);
        episode();
        eq("hud_ev=0: nobody is watched", 0, n.links.size());
        guides = false;
        bar(n, Bar.NONE);
        Handler.run(30000);
        eq("  and \"none\" starts no restore: as before", 0, restored);
        eq("nothing of ours stays queued", 0, Handler.queued());

        // the sender
        p.off = false;
        Alive.resetForTest();
        Context.SENT.clear();
        SystemClock.now += 20000;
        BarOut.cp(1, 0);
        eq("BarOut sends who it is", true, Context.SENT.size() == 1 && Context.SENT.get(0).getExtras().getBinder(Bar.EXTRA_WHO) != null);
        p.off = true;
        Alive.resetForTest();
        BarOut.end();
        eq("  hud_ev=0: not", true, Context.SENT.size() == 2 && Context.SENT.get(1).getExtras().getBinder(Bar.EXTRA_WHO) == null);
    }

    public static void main(String[] x) {
        alive();
        owner();
        navi();
        phone();
        System.out.println("EvTest: " + ok + " ok, " + bad + " bad");
    }
}

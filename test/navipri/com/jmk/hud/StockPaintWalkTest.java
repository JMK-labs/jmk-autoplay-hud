package com.jmk.hud;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Random;

/**
 * jmk-autoplay-hud 0.8.5 on the Mac JVM (test/jvm/run-jvm.sh runs it): who may paint the lanes, the real StockLanes, StockHold, SlanesNext and NaviPri through every order of what can happen: the
 * stock's pictures and clears, the phone's turn passed or replaced, the stock navigation first and not, the guidance over and back, CarPlay, the phone's own lanes, time, the switch.
 * The owner's rule, after every step:
 * <pre>
 * after a frame of the stock's own has gone out, no call of ours goes out until a stock picture has come that the phone's guidance owns again
 * a call of ours that is a picture goes out only while Android Auto's guidance is the one shown
 * without a picture of ours or a hold nothing is queued; never more than one look and one check; both are over half a second after their reason (owner, switch, the phone's own lanes), a hold after 5 s
 * a look or a check that comes all the same (it could not be taken off) paints nothing
 * </pre>
 */
public final class StockPaintWalkTest {
    static final String[] EV = { "stock picture A", "stock picture B", "stock clear", "turn passed", "another route", "0.5 s", "6 s", "stock first", "phone first", "guidance over", "Android Auto", "CarPlay", "phone lanes", "no phone lanes", "lanes off/on", "looks cannot be taken off" };
    static String wrong;
    static long steps, sends, again;

    public static final class Mgr { int mEvent, mTurnSide, mDisplayType; }

    static final class World implements StockLanes.Env, StockHold.Port, SlanesNext.Env, NaviPri.Env {
        final HashMap<String, String> p = new HashMap<String, String>();
        final List<Runnable> q = new ArrayList<Runnable>();
        final List<Long> at = new ArrayList<Long>();
        final Mgr mgr = new Mgr();
        final Object cluster = new Object();
        long now = 100000L;
        int active = MainOwner.ROLE_AA, bt = 67, ev = 4, sd = 2, bd = 40, n;
        boolean first, slanes = true;
        /** what is on the cluster: a frame of the stock's own */
        boolean theirs;

        World(boolean v2) {
            p.put(StockLanes.PROP_ON, "1");
            p.put(StockLanes.PROP_REC, "1");
            if (v2) p.put(LaneEngineV2.PROP_ON, "1");
            StockLanes.reset(this);
            StockHold.reset(this);
            SlanesNext.reset(this);
            NaviPri.env = this;
            NaviPri.resetForTest();
            NaviPri.onPost(NaviPri.EV_ROUTE_EXIST, 1);
        }

        /** Android Auto's guidance is the one shown */
        boolean aa() { return active == MainOwner.ROLE_AA && !first; }

        // the phone's side: GPM tells its hint and the turn as long as it guides (aaKeep: not while another is shown)
        void tell() {
            if (!aa()) return;
            mgr.mEvent = ev;
            mgr.mTurnSide = sd;
            mgr.mDisplayType = bt;
            p.put(SlanesNext.KEY_HINT, "1;1;1;0;0;" + bt + ";" + bd + ";0;0;-1;0;1");
            SlanesNext.cur(mgr);
        }
        public String get(String k) { return getProp(k); }
        public void set(String k, String v) { p.put(k, v); }
        public int field(Object m, String name, int i) throws Exception { java.lang.reflect.Field f = Mgr.class.getDeclaredField(name); f.setAccessible(true); return f.getInt(m); }

        public String getProp(String k) {
            if (k.equals("persist.gen5w.hud.pri.stock")) return first ? "1" : "";
            if (k.equals(StockLanes.PROP_ON)) return slanes ? "1" : "";
            String v = p.get(k);
            return v == null ? "" : v;
        }
        public int role() { return StockLanes.ownerOf(active); }
        public StockLanes.Hint phone() { return new StockLanes.Hint("aa", n, n > 0 ? 0 : Long.MAX_VALUE, bt, bd); }
        public long[] cur() { return new long[] { ev, sd, bt, 0 }; }
        public long[] next() { return null; }
        public long nowMs() { return now; }
        public long bootSec() { return 1765000000L; }
        public boolean publish(String l) { return true; }
        public boolean publishWho(String l) { return true; }
        public boolean unpublish() { return true; }
        public void routeEnded() { }
        public void log(String l) { 
            if (l.startsWith("SLanes: again")) again++;
            if (l.startsWith("SLanes: hold end=cap ms=") && Long.parseLong(l.substring(24, l.indexOf(' ', 24))) < 4500L) bad("a hold is over before its time: " + l);
        }

        public boolean ready() { return true; }
        public boolean post(Runnable r, long ms) { q.add(r); at.add(now + ms); return true; }
        public void remove(Runnable r) {
            int i = q.indexOf(r);
            if (i >= 0 && deaf) left.add(r);
            else if (i >= 0) { q.remove(i); at.remove(i); }
        }
        /** the queue does not take one off: what then comes must do nothing */
        boolean deaf;
        /** those that should be off and are left */
        final List<Runnable> left = new ArrayList<Runnable>();
        int live() { int n = 0; for (Runnable r : q) if (!left.contains(r)) n++; return n; }
        /** the last thing on the cluster is a clear */
        boolean cleared;
        public boolean canSend(Object c) { return true; }
        public int speedKmh() { return 72; }
        public void send(Object c, byte[] f) {
            sends++;
            cleared = (f[1] & 0xff) == 0;
            if (theirs) bad(((f[1] & 0xff) > 0 ? "a picture" : "a clear") + " of ours over the stock's own");
            if ((f[1] & 0xff) > 0 && !aa()) bad("a picture of ours while " + (first ? "the stock navigation has the display" : "no Android Auto guidance is shown"));
        }

        /** one lane frame of the stock: its distance, then the hunk with the projection gate's answer as the car has it */
        void stock(byte[] f, int section) {
            tell();
            StockLanes.remain(0x17e6, new int[] { section, 0, 0, 0 });
            byte[] a = f.clone();
            boolean guides = active != MainOwner.ROLE_NONE && !first;
            StockLanes.keep(a);
            byte[] r = StockLanes.gate(cluster, guides ? null : a, guides);
            if (r == null) return;
            theirs = r == a && !guides;
            cleared = (r[1] & 0xff) == 0;
        }

        void go(int e) {
            steps++;
            switch (e) {
                case 0: stock(pic(7, 7, 1), 290); break;
                case 1: stock(pic(1, 3, 3), bd); break;
                case 2: stock(pic(), -1); break;
                case 3: bd = 10; tell(); time(500); turn(); break;
                case 4: turn(); break;
                case 5: time(500); break;
                case 6: time(6000); break;
                case 7: first = true; now += 1100; break;
                case 8: first = false; now += 1100; break;
                case 9: active = MainOwner.ROLE_NONE; break;
                case 10: active = MainOwner.ROLE_AA; break;
                case 11: active = MainOwner.ROLE_CP; break;
                case 12: n = 3; break;
                case 13: n = 0; break;
                case 14: slanes = !slanes; now += 1100; break;
                default: deaf = !deaf;
            }
        }

        void turn() {
            ev = 4;
            sd = 3 - sd;
            bt = sd == 1 ? 70 : 67;
            bd = 40;
            now += 300;
            tell();
        }

        void time(long ms) {
            for (long end = now + ms; now < end; ) {
                now += Math.min(100, end - now);
                if (now % 500 < 100) tell();
                for (int i = 0; i < q.size(); i++) if (at.get(i) <= now) { Runnable r = q.remove(i); at.remove(i); r.run(); i = -1; }
            }
        }

        void look(int e) {
            boolean held = StockHold.state().startsWith("held");
            if (held && theirs) bad("a hold beside the stock's own picture");
            if ((e == 5 || e == 6) && held && !(aa() && slanes && n == 0)) bad("a hold " + (e == 5 ? 500 : 6000) + " ms after its reason was gone");
            if (e == 6 && held) bad("a hold longer than 5 s");
            if (cleared && StockHold.pictureUp()) bad("a picture is remembered after a clear");
            int q = live();
            if (q > (held ? 2 : 1)) bad(q + " looks queued" + (held ? ", one hold" : ", no hold"));
            if (theirs && q > 0) bad("a look of ours is queued beside the stock's own picture");
            if (!held && !StockHold.pictureUp() && q > 0) bad("a look is queued and no picture of ours is up");
            if ((e == 5 || e == 6) && !(aa() && slanes) && q > 0) bad("a look goes on " + (e == 5 ? 500 : 6000) + " ms after Android Auto's guidance was the one shown");
        }
    }

    /** a lane frame of the stock: the arrows of its lanes, all white */
    static byte[] pic(int... ids) {
        byte[] f = new byte[81];
        f[0] = (byte) 0xf1;
        f[1] = (byte) ids.length;
        for (int k = 0; k < ids.length; k++) { f[3 + k] = 1; f[19 + 3 * k] = (byte) ids[k]; }
        return f;
    }

    static void bad(String s) { if (wrong == null) wrong = s; }

    static int run(int[] o, int n, boolean v2) {
        World w = new World(v2);
        for (int i = 0; i < n; i++) {
            w.go(o[i]);
            w.look(o[i]);
            if (wrong != null) return i + 1;
        }
        return n;
    }

    static String say(int[] o, int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) b.append(i == 0 ? "" : ", ").append(EV[o[i]]);
        return b.toString();
    }

    public static void main(String[] a) {
        int bad = 0, depth = a.length > 0 ? Integer.parseInt(a[0]) : 4;
        long orders = 0;
        for (int n = 1; n <= depth && bad == 0; n++) {
            int[] at = new int[n];
            while (true) {
                int k = run(at, n, orders % 2 == 1);
                orders++;
                if (wrong != null) {
                    System.out.println("FAIL  " + wrong + " | " + say(at, k));
                    wrong = null;
                    if (++bad >= 5) break;
                }
                int i = n - 1;
                while (i >= 0 && ++at[i] == EV.length) at[i--] = 0;
                if (i < 0) break;
            }
        }
        Random r = new Random(5);
        int[] o = new int[40];
        for (int i = 0; i < 40000 && bad == 0; i++) {
            for (int j = 0; j < o.length; j++) o[j] = r.nextInt(EV.length);
            int k = run(o, o.length, i % 2 == 0);
            orders++;
            if (wrong != null) { System.out.println("FAIL  " + wrong + " | " + say(o, k)); wrong = null; bad++; }
        }
        System.out.println("stock paint walk: " + orders + " orders, " + steps + " steps, " + sends + " calls of ours, " + again + " painted again, " + bad + " bad");
    }
}

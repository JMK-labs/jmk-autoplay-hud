package com.jmk.hud;

import com.hkmc.cluster.NavigationCluster;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Random;

/**
 * jmk-autoplay-hud 0.8.5 on the Mac JVM (test/jvm/run-jvm.sh runs it): TurnWait in its place, the real Out, Near and Word, through every order of what can happen to an Android Auto turn: turns of
 * three kinds with and without another road name, the arrival, the departure, metres, silence, the limit, the guidance's end, the HUD switch, a handler that takes no limit. After every step:
 * <pre>
 * a frame has the metres the phone told for the turn it shows, or none, on every way out (the frame, Leafia's hint, the bar, the HUD)
 * the road name on the cluster is the shown turn's (the arrival: the place's, without the last turn's word)
 * the arrow is the phone's turn, 2 s after the phone named it at the latest, whatever it says or does not say after that
 * nothing is told on that is not shown; one limit at most is under way, none without a wait, also after a reset, the departure, the end, switched off; the turn on the screen never waits
 * a limit that comes all the same (the handler could not take it off, a reset meets it) brings nothing out, and none comes before its 2 s
 * </pre>
 */
public final class TurnWaitWalkTest {
    static final HashMap<String, String> P = new HashMap<String, String>();
    static final String[] EV = { "turn a", "turn b", "exit c", "arrival", "departure", "100 m", "900 m", "0.5 s", "2.5 s", "end", "HUD off", "HUD on", "no limits", "reset", "limits cannot be taken off", "aapair off", "aapair on", "a reset meets the limit" };
    static long steps, frames, alone, waits;
    static String wrong;

    /** the stock's manager and its handler, and Leafia's turn (its metres go when event or side change) */
    static final class World {
        final Mgr mgr = new Mgr();
        int ev = -1, sd = -1, m = -1;
        long t = 1000000L;
        boolean hud = true, live = true;
        final NavigationCluster cluster = new NavigationCluster();
        // the phone's words: the turn now, whether it is another than before, its metres (-1 none told), since when it is the turn
        String turn, name;
        int told = -1;
        long since;
        // the screen
        String shown;
        int out;

        World() { mgr.mClusterHandler.w = this; NOW = this; }

        /** updateTBTInfo as h41_wire.py leaves it */
        void update() {
            steps++;
            if (!live) return;
            if (pair == null) pair = !P.containsKey(Out.P_PAIR_OFF);   // read once a guidance
            if (!pair) {   // 0.8.4: the table is never asked
                float d = mgr.mChangedDistance;
                if (d >= 0 && ev >= 0 && Near.aa(ev, sd, m) < 0 && m >= 0) bad("switched off, and Near gives no metres");
                Out.aaKeep(mgr);
                if (Out.aaGo()) Out.aaNameSend(cluster);
                if (Out.aaWaiting()) bad("a turn waits, switched off");
                lost = true;
                return;
            }
            float v4 = mgr.mChangedDistance;
            int near = -2;
            if (v4 >= 0 && ev >= 0) near = Near.aa(ev, sd, m);
            boolean keep = Out.aaKeep(mgr);
            float hint = Out.aaDist(v4);
            boolean go = Out.aaGo();
            if (keep && !go) bad("told on, and not shown");
            if (!go) return;
            Out.aaNameSend(cluster);
            frames++;
            float d = Out.aaDist(v4);
            boolean none = d < 0;
            if (none) alone++;
            if (none != (Out.aaDistErr(0) == -2) && v4 >= 0) bad("the distance says one thing and its error value another");
            if (none && near >= 0) bad("a frame without metres with the layout of " + near + " m");
            if (none && mgr.mChangedDistance >= 0) bad("a frame without metres, the manager still has " + mgr.mChangedDistance);
            if (none && v4 >= 0 && Bar.trapOf(9) > 0) bad("a frame without metres with a bar");
            if (hint != d) bad("the hint has other metres than the frame");
            if (!none && (told < 0 || Math.round(d) != told)) bad("metres " + Math.round(d) + ", the phone told " + (told < 0 ? "none" : told + "") + " for this turn");
            shown = now();
            out++;
            String c = cross();
            if (!lost && name != null && !"departure".equals(turn) && !want().equals(c)) bad("the cluster has the road [" + c + "], the turn is [" + want() + "]");
        }

        /** the manager's turn: it stays when Leafia forgets its own */
        String now() { return mgr.mEvent + "/" + mgr.mTurnSide + " " + name; }

        String want() { return mgr.mEvent == 4 ? "right " + name : name; }

        static String cross() {
            for (int i = NavigationCluster.CALLS.size() - 1; i >= 0; i--) if (NavigationCluster.CALLS.get(i).startsWith("name ")) return NavigationCluster.CALLS.get(i).substring(5);
            return null;
        }

        void turn(String what, int e, int s, String road) {
            if (!what.equals(turn)) { told = -1; since = t; }
            turn = what;
            name = road;
            lost = false;
            if (e != ev || s != sd) m = -1;
            ev = e;
            sd = s;
            mgr.mEvent = e;
            mgr.mTurnSide = s;
            mgr.mRoad = road;
            live = true;
        }

        void go(int what) {
            clock(t);
            switch (what) {
                case 0: turn("a", 4, 2, "A"); Out.aaName(want()); update(); break;
                case 1: turn("b", 4, 2, "B"); Out.aaName(want()); update(); break;
                case 2: turn("c", 8, 2, "C"); Out.aaName(want()); update(); break;
                case 3: turn("arrival", 19, 3, "B"); update(); break;   // on the road of turn b
                case 4: turn("departure", 1, 3, "A"); mgr.mChangedDistance = -1f; update(); break;
                case 5: metres(100); break;
                case 6: metres(900); break;
                case 7: pass(500); break;
                case 8: pass(2500); break;
                case 9:   // onStatus: the handler emptied, releaseGuidance; the manager's distance stays as it is
                    mgr.mClusterHandler.q.clear();
                    reset();
                    live = false;   // (the release does not take the road name off the cluster)
                    break;
                case 10: hud = false; break;
                case 11: hud = true; since = Math.max(since, t); break;
                case 12: mgr.mClusterHandler.dead = !mgr.mClusterHandler.dead; break;
                case 13: reset(); break;   // LeafiaTurn.reset alone: nobody empties the handler
                case 14: mgr.mClusterHandler.deaf = !mgr.mClusterHandler.deaf; break;
                case 15: P.put(Out.P_PAIR_OFF, "1"); break;
                case 16: P.remove(Out.P_PAIR_OFF); break;
                default: meets = !meets;
            }
        }

        /** read at the guidance's first update, null: not yet */
        Boolean pair;
        /** a reset comes from another thread between the limit's look and its update */
        boolean meets;
        /** this turn's road name was told to 0.8.4's rules (switched off), which may lose it with the HUD switch */
        boolean lost;
        /** the wait that is open, and since when */
        int wait;
        long began;

        void reset() {
            Near.aaForget();
            ev = sd = m = -1;
            turn = name = shown = null;
            told = -1;
            pair = null;
        }

        void metres(int x) {
            if (turn == null) return;
            told = x;
            m = x;
            mgr.mChangedDistance = x;
            update();
        }

        void pass(long ms) {
            long end = t + ms;
            while (mgr.mClusterHandler.q.size() > 0 && mgr.mClusterHandler.at.get(0) <= end) {
                t = Math.max(t, mgr.mClusterHandler.at.remove(0));
                clock(t);
                mgr.mClusterHandler.q.remove(0).run();
            }
            t = end;
            clock(t);
        }

        void look() {
            int q = mgr.mClusterHandler.live();
            if (Out.aaWaitNo() != wait) { wait = Out.aaWaitNo(); began = t; }
            if (q > 1) bad(q + " limits under way");
            if (Out.aaWaiting() ? q != 1 : q != 0) bad(Out.aaWaiting() ? "a wait without a limit" : "a limit without a wait");
            if (Out.aaWaiting()) waits++;
            if (Out.aaWaiting() && told >= 0 && m >= 0 && now().equals(shown)) bad("the turn on the screen waits");
            // the HUD switched on again: the phone's next message shows it, and here that is the next one of the phone's own
            if (live && hud && turn != null && t - since >= TurnWait.LIMIT_MS && shown != null && !shown.equals(now())) bad("the old arrow " + shown + " is still up, " + (t - since) + " ms after the phone named another turn");
        }
    }

    public static final class Mgr {
        int mEvent = -1, mTurnSide = -1;
        float mChangedDistance = -1f;
        String mRoad = "";
        H mClusterHandler = new H();
    }

    public static final class Msg { }

    public static final class H {
        World w;
        /** takes no limit; does not take one off */
        boolean dead, deaf;
        /** those that should be off and are left */
        final List<Runnable> left = new ArrayList<Runnable>();
        int live() { int n = 0; for (Runnable r : q) if (!left.contains(r)) n++; return n; }
        final List<Runnable> q = new ArrayList<Runnable>();
        final List<Long> at = new ArrayList<Long>() { public Long remove(int i) { return super.remove(i); } };
        public boolean postDelayed(Runnable r, long ms) {
            if (dead) return false;
            q.add(r);
            at.add(w.t + ms);
            return true;
        }
        public void removeCallbacks(Runnable r) {
            int i = q.indexOf(r);
            if (i >= 0 && deaf) left.add(r);
            else if (i >= 0) { q.remove(i); at.remove(i); }
        }
        public Msg obtainMessage(int what, int a, int b) { if (what != 3) bad("message " + what); return new Msg(); }
        public void dispatchMessage(Msg m) {
            if (!Out.aaWaiting()) bad("an old limit runs an update");
            else if (w.t - w.began < TurnWait.LIMIT_MS) bad("a limit runs an update " + (w.t - w.began) + " ms after its wait began");
            if (w.meets) {
                w.reset();
                int was = w.out;
                w.update();
                if (w.out != was) bad("a frame goes out for a wait that a reset has ended");
                w.shown = null;
                return;
            }
            w.update();
        }
    }

    static World NOW;

    /** the HUD switch as the car has it: the property, and the one clear of the manager's releaseGuidance */
    static final class Gate implements PhoneGate.Env, PhoneGate.Clear {
        long t = 1;
        public String getProp(String name) { return name.endsWith("user.off") && NOW != null && !NOW.hud ? "1" : ""; }
        public String readHead(String path, int max) { return null; }
        public long nowMs() { return t += 2000L; }   // never the kept answer
        public long bootSec() { return 1765000000L; }
        public void log(String line) { }
        public boolean clear() {
            Near.aaForget();
            if (NOW != null) { NOW.shown = null; NOW.ev = NOW.sd = NOW.m = -1; NOW.pair = null; }
            return true;
        }
    }

    static void bad(String s) { if (wrong == null) wrong = s; }

    static void clock(long t) { Trig.clock = Near.clock = t; }

    /** one order; the number of steps that were taken before something was wrong (or all) */
    static int run(int[] order, int n) {
        P.clear();
        NOW = null;
        PhoneGate.resetForTest();
        Gate g = new Gate();
        PhoneGate.env = g;
        PhoneGate.clearer = g;
        Out.reset();
        Near.aaForget();
        NavigationCluster.CALLS.clear();
        Out.sink.setLength(0);
        World w = new World();
        for (int i = 0; i < n; i++) {
            if (order[i] == 9) w.mgr.mClusterHandler.at.clear();
            w.go(order[i]);
            w.look();
            if (wrong != null) return i + 1;
        }
        return n;
    }

    /** the same mistake with as few steps as leaving steps out gives */
    static String shorter(int[] o, int n) {
        int[] best = java.util.Arrays.copyOf(o, n);
        String what = wrong;
        for (boolean less = true; less; ) {
            less = false;
            for (int i = 0; i < best.length && !less; i++) {
                int[] t = new int[best.length - 1];
                System.arraycopy(best, 0, t, 0, i);
                System.arraycopy(best, i + 1, t, i, t.length - i);
                wrong = null;
                int k = run(t, t.length);
                if (wrong != null) { best = java.util.Arrays.copyOf(t, k); what = wrong; less = true; }
            }
        }
        wrong = null;
        return what + " | " + say(best, best.length);
    }

    static String say(int[] o, int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) b.append(i == 0 ? "" : ", ").append(EV[o[i]]);
        return b.toString();
    }

    public static void main(String[] a) {
        Trig.env = new Trig.Env() { public int kmh() { return 36; } public String prop(String k) { return P.get(k); } };
        Out.sink = new StringBuilder();
        Trig.sink = new StringBuilder();
        Guide.sink = new StringBuilder();
        Release.noTicker = true;
        int bad = 0, depth = a.length > 0 ? Integer.parseInt(a[0]) : 4;   // 18 events: 111,000 orders, and the five that matter up to seven
        long orders = 0;
        int[] o = new int[60];
        int[] all = new int[EV.length], few = { 0, 2, 5, 6, 8 };   // turn a, exit c, their metres, silence: where rule C holds one back it takes seven steps
        for (int i = 0; i < all.length; i++) all[i] = i;
        for (int[] ev : new int[][] { all, few }) {
            for (int n = 1; n <= (ev == all ? depth : depth + 3) && bad == 0; n++) {   // the shortest wrong order first
                int[] at = new int[n];
                while (true) {
                    for (int i = 0; i < n; i++) o[i] = ev[at[i]];
                    int k = run(o, n);
                    orders++;
                    if (wrong != null) {
                        System.out.println("FAIL  " + wrong + " | " + say(o, k));
                        wrong = null;
                        if (++bad >= 5) break;
                    }
                    int i = n - 1;
                    while (i >= 0 && ++at[i] == ev.length) at[i--] = 0;
                    if (i < 0) break;
                    if (orders % 5000 == 0) { Trig.sink.setLength(0); Guide.sink.setLength(0); }
                }
            }
        }
        Random r = new Random(5);
        for (int i = 0; i < 20000 && bad == 0; i++) {   // long ones
            for (int j = 0; j < o.length; j++) o[j] = r.nextInt(i % 2 == 0 ? EV.length : 9);   // every second one: the phone and the time alone
            int k = run(o, o.length);
            orders++;
            if (wrong != null) { System.out.println("FAIL  " + shorter(o, k)); bad++; }
            Trig.sink.setLength(0);
            Guide.sink.setLength(0);
        }
        System.out.println("turnwait walk: " + orders + " orders, " + steps + " updates, " + frames + " frames (" + alone + " without metres), " + waits + " looks while one waited, " + bad + " bad");
    }
}

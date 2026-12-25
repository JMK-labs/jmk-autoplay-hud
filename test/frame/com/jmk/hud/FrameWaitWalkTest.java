package com.jmk.hud;

import com.tcc.iap2.Iap2NotiMsg;

import java.util.HashMap;
import java.util.Random;

/**
 * jmk-autoplay-hud 0.8.5 on the Mac JVM (test/jvm/run-jvm.sh runs it): FrameWait in its place, the real Near, Word and TurnsOut, through every order of what can happen to a CarPlay update: the
 * maneuver goes on, back, on again; its own metres, the old ones, a rest of them, none; silence and the limit; the route made again; another owner on the display; no limit to be had. After every step:
 * <pre>
 * the maneuver on the screen is the phone's, 3 s after the phone named it at the latest, whatever the updates between were (while CarPlay has the display)
 * a new maneuver with the old one's metres, or none, goes out only when those 3 s are over (or no limit could be set)
 * the road name goes with the frame; what has its own metres goes out at once
 * a limit is under way only while a frame waits on a set route (1) with the switch on; the stock's update is never run again in another state (0, 2, 6), after a disconnect, switched off, for an
 * older wait, on another's display, or for a wait that a reset ends in that very moment (every posted limit does come here: none is taken off)
 * </pre>
 */
public final class FrameWaitWalkTest {
    static final HashMap<String, String> P = new HashMap<String, String>();
    static final String[] EV = { "own metres", "10 m less", "next, own metres", "next, old metres", "next, a rest", "next, no metres", "back to the shown", "old metres again", "no metres", "1 s", "3 s", "rerouting (6)", "arrived (2)", "cancelled (0)", "disconnected", "switch off", "switch on", "another owner", "ours again", "no limits", "a reset meets the limit", "the stock alone: cancelled", "the stock alone: rerouting" };
    static final class C { int[] bd = { 0 }; }
    static World NOW;
    static String wrong;
    static long updates, frames, waits, limits;

    static final class World implements Near.CpRun {
        final C c = new C();
        long t = 1000000L;
        int idx = 4, m = 600, state = 1;
        boolean ours = true, can = true;
        // the truth: the metres of this update belong to idx; since when the screen is not the phone's maneuver
        boolean own = true;
        long since = -1;
        boolean odd;
        int shown = -1, shownM = -1, held = -1;
        Runnable[] q = new Runnable[64];
        long[] at = new long[64];

        public boolean can(Object u) { return true; }   // (a stock without the method: CpWaitTest)
        public boolean post(Runnable r, long ms) {
            if (!can) return false;
            for (int i = 0; i < q.length; i++) if (q[i] == null) { q[i] = r; at[i] = t + ms; return true; }
            bad("limits pile up");
            return false;
        }
        public boolean ours() {
            if (!ours) spent = true;   // the limit came and went: the wait is open without one, the phone's next update ends it
            return ours;
        }
        boolean spent;
        /** e/u.a(Integer, Object) once more: the same facts */
        public void run(Object u, Object id, Object x) {
            limits++;
            if (!ours) bad("our limit draws on a display that is another's");
            if (since < 0 || t - since < FrameWait.LIMIT_MS) bad("an old limit runs an update");
            if (state != 1) bad("the stock's update is run again with route state " + state);
            if (off()) bad("the stock's update is run again, switched off");
            if (meets) {   // RawLanes, on the phone's thread and without the update's lock
                Near.cpReset();
                shown = shownM = held = -1;
                since = -1;
                int was = out;
                update(true);
                if (out != was) bad("a frame goes out for a wait that a reset has ended");
                return;
            }
            update(true);
        }

        void update(boolean limit) {
            updates++;
            c.bd = new int[] { idx };
            missed = spent = false;
            if (!limit) RawLanes.cur(message(), 1);   // e/u.c: the route message first
            told = state;
            if (state == 0) { mixed = false; shown = shownM = held = -1; since = -1; return; }   // e/u.a: Keep.zero, nS(); the road name step is never reached
            String road = Word.cp("u", "id", c, "r" + idx);
            if (off() || state != 1) {
                mixed = state == 1;   // 0.8.4's rules have run: whose the next metres are is theirs to say (CpDistTest) until the route begins anew
                shown = shownM = held = -1;
                since = -1;
                if (TurnsOut.cpFar("u", "id", c, 0, 65) == 0) bad("it waits, " + (off() ? "switched off" : "route state " + state));
                Near.cp(c, facts(), m);
                return;
            }
            if (TurnsOut.cpFar("u", "id", c, 0, 65) == 0) {
                waits++;
                if (limit && meets) return;
                if (shown < 0) bad("the first frame of a route waits");
                if (!can0) bad("it waits and no limit could be set");
                if (own && idx != shown && !odd && !mixed) bad("own metres and it waits");
                if (idx == shown) bad("the shown maneuver waits");
                if (since >= 0 && t - since >= FrameWait.LIMIT_MS) bad("it waits " + (t - since) + " ms");
                if (!road.equals("r" + shown)) bad("the road " + road + " beside the frame of " + shown);
                return;
            }
            Near.cp(c, facts(), m);
            frames++;
            out++;
            if (shown >= 0 && idx != shown && !own && !odd && !mixed && can0 && !limit && t - since < FrameWait.LIMIT_MS) bad("maneuver " + idx + " with metres that are not its own, " + (t - since) + " ms after it was named");
            if (!road.equals("r" + idx)) bad("the road " + road + " beside the frame of " + idx);
            if (idx != shown && m >= 0) odd = false;
            shown = idx;
            since = -1;
            if (m >= 0) shownM = m;
        }

        boolean off() { return P.containsKey(Near.P_CPWAIT_OFF); }

        /** LeafiaCpStandard.facts: what the stock holds now */
        int[] facts() { return new int[] { 2, 0, 0, 0, 0, state, m }; }

        /** the route state of the last message (it is told when it changes) */
        int told = -1, out;
        boolean mixed;
        /** a reset comes between the limit's look and its update */
        boolean meets;
        /** the stock's route state has changed and nothing of ours was told */
        boolean missed;

        /** no route, before anything */
        Iap2NotiMsg message0() { state = 0; return message(); }

        Iap2NotiMsg message() {
            Iap2NotiMsg x = new Iap2NotiMsg();
            x.group = new Iap2NotiMsg.Iap2ObjGroup();
            if (state != told) item(x, 1, state);
            if (m >= 0) item(x, 10, m);
            item(x, 13, idx);
            return x;
        }

        void item(Iap2NotiMsg x, int id, int v) {
            Iap2NotiMsg.Iap2ObjItem i = new Iap2NotiMsg.Iap2ObjItem(id, 5, null);
            i.ints = new int[] { v };
            x.group.items.add(i);
        }

        /** a limit could be set when this wait began */
        boolean can0 = true;

        void say(int i, int metres, boolean o) {
            if (shown >= 0 && i != shown && since < 0) { since = t; can0 = can; }
            if (i == shown) since = -1;
            if (i == shown && metres >= 0 && metres != shownM) odd = shownM >= 0 && metres > shownM;   // its metres rose: 0.7.1's own rules (the held jump, a rise just before) say whose the next ones are (CpDistTest)
            if (i != idx || i == shown) held = -1;
            if (!o && metres >= 0) held = metres;
            idx = i;
            m = metres;
            own = o;
            state = 1;
            update(false);
        }

        void go(int e) {
            clock(t);
            boolean was = idx == shown;
            switch (e) {
                case 0: say(idx, 700 + idx, true); break;
                case 1: say(idx, m > 10 ? m - 10 : 650 + idx, held != 12 || m <= 10 || shownM == 12); break;   // going on counting under the new index: the phone has only numbered the same junction again (225 of 734 waits of the field)
                case 2: say(idx + 1, 701 + idx, true); break;
                case 3: say(idx + 1, shownM, false); break;
                case 4: say(idx + 1, 12, shownM < 12); break;   // (nothing told before: a small number is as good as its own)
                case 5: say(idx + 1, -1, false); break;
                case 6: if (shown >= 0) say(shown, shownM, true); break;
                case 7: say(idx, shownM, was || (held >= 0 && held < shownM - 20)); break;   // (after a small rest a big number is a rise: its own)
                case 8: say(idx, -1, was); break;
                case 9: pass(1000); break;
                case 10: pass(3000); break;
                case 11: state = 6; m = -1; update(false); break;
                case 12: state = 2; m = -1; update(false); break;
                case 13: state = 0; m = -1; update(false); break;
                case 14:   // e/c.ad: LeafiaCpStandard.routeReset
                    mixed = false;
                    Near.cpForget(c);
                    shown = shownM = held = -1;
                    since = -1;
                    state = 0;
                    told = -1;
                    break;
                case 15: P.put(Near.P_CPWAIT_OFF, "1"); Near.cpWaitForget(); break;
                case 16: P.remove(Near.P_CPWAIT_OFF); Near.cpWaitForget(); break;
                case 17: ours = false; break;
                case 18: ours = true; break;
                case 19: can = !can; break;
                case 20: meets = !meets; break;
                default: state = e == 21 ? 0 : 6; missed = true;   // our hook on the message missed it (it threw): only the limit's own look can know
            }
        }

        void pass(long ms) {
            long end = t + ms;
            while (true) {
                int n = -1;
                for (int i = 0; i < q.length; i++) if (q[i] != null && at[i] <= end && (n < 0 || at[i] < at[n])) n = i;
                if (n < 0) break;
                t = Math.max(t, at[n]);
                clock(t);
                Runnable r = q[n];
                q[n] = null;
                r.run();
            }
            t = end;
            clock(t);
        }

        void look(int e) {
            // the table's last lines: a limit is under way only while a frame waits on a set route; the switch ends it at the next update (or the limit finds it off)
            if (Near.cpWaits(c) && !missed && (state != 1 || since < 0)) bad("a wait is open with route state " + state + (since < 0 ? ", and nothing waits" : ""));
            if (Near.cpWaits(c) && off() && (e < 9 || (e == 10 && !spent))) bad("a wait is open, switched off");
            if (state == 1 && !off() && !meets && ours && can0 && lateOwner <= since && shown >= 0 && since >= 0 && t - since > FrameWait.LIMIT_MS) bad("maneuver " + shown + " is still up, " + (t - since) + " ms after the phone named " + idx);
        }

        /** when the display was last not ours: a limit that came then did nothing, the phone's next update asks again */
        long lateOwner = -1;
    }

    static void bad(String s) { if (wrong == null) wrong = s; }

    static void clock(long t) { Near.clock = Trig.clock = t; }

    static int run(int[] o, int n) {
        CpDist.reset();
        Out.reset();
        Near.cpReset();
        Near.cpd0Forget();
        P.clear();
        RawLanes.cur(new World().message0(), 1);
        World w = NOW = new World();
        clock(w.t);
        Near.cpWaitForget();
        Near.cpRun = w;
        for (int i = 0; i < n; i++) {
            w.go(o[i]);
            if (!w.ours) w.lateOwner = w.t;
            w.look(o[i]);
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
        CpDist.setPropSource(new CpDist.PropSource() { public String get(String k) { return ""; } });
        Trig.env = new Trig.Env() { public int kmh() { return 50; } public String prop(String k) { return P.get(k) == null ? "" : P.get(k); } };
        Trig.sink = new StringBuilder();
        Guide.sink = new StringBuilder();
        Out.sink = new StringBuilder();
        Release.noTicker = true;
        Word.facts = new Word.Facts() { public int[] get(Object u, Object x, Object y) { return NOW.facts(); } };
        java.io.PrintStream err = System.err;
        System.setErr(new java.io.PrintStream(new java.io.OutputStream() { public void write(int x) { } public void write(byte[] x, int i, int n) { } }));
        int bad = 0, depth = a.length > 0 ? Integer.parseInt(a[0]) : 4;   // 23 events: 292,000 orders
        long orders = 0;
        int[] o = new int[60];
        for (int n = 1; n <= depth && bad == 0; n++) {
            int[] at = new int[n];
            while (true) {
                int k = run(at, n);
                orders++;
                if (wrong != null) {
                    System.out.println("FAIL  " + wrong + " | " + say(at, k));
                    wrong = null;
                    if (++bad >= 5) break;
                }
                int i = n - 1;
                while (i >= 0 && ++at[i] == EV.length) at[i--] = 0;
                if (i < 0) break;
                if (orders % 5000 == 0) { Trig.sink.setLength(0); Guide.sink.setLength(0); Out.sink.setLength(0); }
            }
        }
        Random r = new Random(5);
        for (int i = 0; i < 10000 && bad == 0; i++) {
            for (int j = 0; j < o.length; j++) o[j] = r.nextInt(i % 2 == 0 ? EV.length : 14);
            int k = run(o, o.length);
            orders++;
            if (wrong != null) { System.out.println("FAIL  " + shorter(o, k)); bad++; }
            Trig.sink.setLength(0);
            Guide.sink.setLength(0);
            Out.sink.setLength(0);
        }
        System.setErr(err);
        System.out.println("framewait walk: " + orders + " orders, " + updates + " updates, " + frames + " frames, " + waits + " waited, " + limits + " limits, " + bad + " bad");
    }
}

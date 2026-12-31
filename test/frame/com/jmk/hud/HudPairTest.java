package com.jmk.hud;

import com.hkmc.cluster.NavigationCluster;

import java.util.HashMap;






public final class HudPairTest {
    static int ok, bad, kmh;
    static final HashMap<String, String> P = new HashMap<String, String>();

    static void eq(String what, Object want, Object got) {
        if (want == null ? got == null : want.equals(got)) ok++;
        else { bad++; System.out.println("FAIL  " + what + ": want " + want + ", got " + got); }
    }


    static final class Mgr {
        String mRoad = "";
        float mChangedDistance = -1f;
        int mEvent, mTurnSide;
        H mClusterHandler = new H();
    }


    public static final class H {
        Runnable limit;
        long at;
        int asked;
        public boolean postDelayed(Runnable r, long ms) { limit = r; at = Trig.clock + ms; return true; }
        public void removeCallbacks(Runnable r) { if (limit == r) limit = null; }
        public Msg obtainMessage(int what, int arg1, int arg2) { asked = what * 100 + arg1; return new Msg(); }
        public void dispatchMessage(Msg m) { update(); }
    }

    public static final class Msg { }


    static void clock(long t) {
        H h = mgr.mClusterHandler;
        if (h.limit != null && h.at <= t) {
            Trig.clock = Near.clock = h.at;
            Runnable r = h.limit;
            h.limit = null;
            r.run();
        }
        Trig.clock = Near.clock = t;
    }

    static Mgr mgr;
    static int ev, sd, m;
    static StringBuilder shown;
    static NavigationCluster cluster;

    static void start(String pairOff) {
        P.clear();
        if (pairOff.length() > 0) P.put(Out.P_PAIR_OFF, pairOff);
        Out.reset();
        Near.aaForget();
        Out.sink = new StringBuilder();
        NavigationCluster.CALLS.clear();
        cluster = new NavigationCluster();
        mgr = new Mgr();
        ev = sd = -1;
        m = -1;
        shown = new StringBuilder();
    }


    static boolean update() {
        float v4 = mgr.mChangedDistance;
        if (v4 >= 0) Near.aa(ev, sd, m);
        boolean told = Out.aaKeep(mgr), go = Out.aaGo();
        if (P.get(Out.P_PAIR_OFF) == null) eq("  a dropped update is told to nobody", go, told);
        if (!go) return false;
        Out.aaNameSend(cluster);
        shown.append(ev).append('/').append(sd).append(' ').append(Math.round(Out.aaDist(v4))).append(Out.aaDistErr(0) == -2 && Out.aaDistBar(32) == 0xfe ? "(none)" : "").append(", ");
        return true;
    }


    static void turn(long t, int event, int side, String road) {
        clock(t);
        if (event != ev || side != sd) m = -1;
        ev = event;
        mgr.mEvent = event;
        mgr.mTurnSide = side;
        sd = side;
        mgr.mRoad = road;
        if (event != 19) Out.aaName(Word.aa(event, side, road));
        update();
    }


    static void dist(long t, int metres) {
        clock(t);
        mgr.mChangedDistance = metres;
        m = metres;
        update();
    }

    static String end() { String s = shown.toString(); return s.length() == 0 ? "" : s.substring(0, s.length() - 2); }

    static String names() {
        StringBuilder b = new StringBuilder();
        for (Object c : NavigationCluster.CALLS) if (String.valueOf(c).startsWith("name ")) b.append(b.length() == 0 ? "" : "|").append(String.valueOf(c).substring(5));
        return b.toString();
    }


    static void newTurn() {
        kmh = 80;
        turn(0, 4, 2, "a"); dist(5, 1010); dist(1000, 989);
        turn(2000, 8, 2, "b"); dist(2005, 6000); dist(3000, 5980);
    }


    static void ramp() {
        kmh = 59;
        dist0(357); turn(1005, 2, 3, "b"); dist(1015, 340);
        turn(3013, 7, 1, "b"); dist(3042, 1700); dist(4021, 1700);
        turn(5265, 2, 3, "c"); dist(5299, 273); turn(6029, 2, 3, "c"); dist(6038, 256);
    }

    private static void dist0(int metres) { turn(0, 2, 3, "a"); dist(12, metres); }


    static void standing() {
        kmh = 0;
        turn(0, 4, 1, "a"); dist(14, 34);
        turn(1051, 4, 2, "b"); dist(1058, 184); dist(2010, 134);
        turn(6981, 4, 2, "b"); dist(6988, 135);
    }

    public static void main(String[] a) {
        Trig.env = new Trig.Env() {
            public int kmh() { return kmh; }
            public String prop(String k) { return P.get(k); }
        };
        start("");
        newTurn();
        eq("a new turn goes out with its own metres, at its first distance", "4/2 1010, 4/2 989, 8/2 6000, 8/2 5980", end());
        eq("  one waiting update each time a turn came", 2, Out.nWait);
        eq("  the road name goes out with the frame it belongs to", "a|b", names());
        start("1");
        newTurn();
        eq("  0.8.4: the exit went out with the metres of the turn before it, and stayed", "4/2 -1, 4/2 1010, 4/2 989, 8/2 989, 8/2 5980", end());

        start("");
        ramp();
        eq("a name change and a ramp told by turns: each with its own metres", "2/3 357, 2/3 340, 7/1 1700, 7/1 1700, 2/3 273, 2/3 273, 2/3 256", end());

        start("");
        standing();
        eq("standing: the first pair of the new turn is on the screen 7 ms after the phone named it", "4/1 34, 4/2 184, 4/2 134, 4/2 134, 4/2 135", end());


        start("");
        kmh = 36;
        for (int i = 0; i < 8; i++) { ev = 4; sd = 2; dist(i * 1000L, 300 - 10 * i); ev = 9; sd = 2; dist(i * 1000L + 500, 2000 - 10 * i); }
        String s = end();
        eq("two followed series by turns: the far one is seen once, then the nearer one alone", 1, (s.length() - s.replace("9/2", "").length()) / 3);

        start("");
        turn(0, 4, 2, "a"); dist(5, 900); dist(1000, 890); dist(2000, 6900); dist(3000, 870);
        eq("one maneuver, one far spike: dropped", "4/2 900, 4/2 890, 4/2 870", end());

        start("");
        turn(0, 4, 2, "a"); dist(5, 400); turn(1000, 4, 2, "b"); dist(1005, 1500); turn(2000, 4, 2, "b"); dist(2005, 1490);
        eq("another turn of the same kind: at its first own metres", "4/2 400, 4/2 1500, 4/2 1500, 4/2 1490", end());
        eq("  its road name with it (and again with its second turn message)", "a|b|b", names());


        start("");
        turn(0, 4, 2, "a"); dist(5, 400); turn(1000, 8, 2, "b"); turn(2000, 8, 2, "b");
        eq("a turn alone, twice: the new arrow without metres, never with the old ones", "4/2 400, 8/2 -1(none)", end());
        eq("  the manager's distance is gone too (Leafia's hint and the HUD's number are made from it)", -1f, mgr.mChangedDistance);
        eq("  the HUD's old number is switched off, once", 1, java.util.Collections.frequency(NavigationCluster.CALLS, "2c"));
        dist(3000, 700);
        eq("  the first distance is there: as always", "4/2 400, 8/2 -1(none), 8/2 700", end());

        start("");
        turn(0, 4, 2, "a"); dist(5, 400); turn(1000, 8, 2, "b"); clock(2900);
        eq("one turn and silence: 1.9 s: waits", "4/2 400", end());
        clock(3000);
        eq("  2 s: the new arrow without metres, by the stock's own message 3", "4/2 400, 8/2 -1(none) 308", end() + " " + mgr.mClusterHandler.asked);
        eq("  and its road name", "a|b", names());
        clock(60000);
        eq("  asked once", "4/2 400, 8/2 -1(none)", end());
        start("");
        turn(0, 4, 2, "a"); dist(5, 400); turn(1000, 8, 2, "b"); dist(2900, 700); clock(9000);
        eq("the distance after 1.9 s: the pair, nothing asked", "4/2 400, 8/2 700 0", end() + " " + mgr.mClusterHandler.asked);
        start("");
        turn(0, 4, 2, "a"); dist(5, 100); turn(1000, 4, 2, "b"); clock(9000);
        eq("the same kind of turn once and silence: never the metres of the one before (Gemini 2a)", "4/2 100, 4/2 -1(none)", end());
        start("");
        turn(0, 4, 2, "a"); dist(5, 400); turn(1000, 4, 2, "a"); turn(2000, 4, 2, "a"); clock(9000);
        eq("the shown turn said again and again without a distance: its metres stay", "4/2 400, 4/2 400, 4/2 400 0", end() + " " + mgr.mClusterHandler.asked);

        start("");
        turn(0, 4, 2, "a"); dist(5, 400); dist(1000, 390); dist(2000, 380);
        eq("distances alone", "4/2 400, 4/2 390, 4/2 380", end());


        start("");
        turn(0, 4, 2, "last road"); dist(5, 200);
        turn(1000, 19, 3, "the place"); dist(1005, 150); dist(2000, 140);
        eq("arrival: the name of the place once, not the last turn's road", "last road|the place", names());
        start("");
        P.put(Out.P_ARR_OFF, "1");
        turn(0, 4, 2, "last road"); dist(5, 200);
        turn(1000, 19, 3, "the place"); dist(1005, 150);
        eq("  switched off: as 0.8.4", "last road", names());

        start("");
        Out.aaKeep("not a manager");
        eq("an unknown manager: the update goes on", true, Out.aaGo());
        for (String k : new String[] { Out.P_PAIR_OFF, Out.P_ARR_OFF }) eq(k + " fits KitKat", true, k.length() <= 31);
        System.out.println("hudpair: " + ok + " ok, " + bad + " bad");
    }
}

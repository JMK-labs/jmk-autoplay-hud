package com.jmk.hud;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * jmk-autoplay-hud 0.8.0 (PROCESS-FLOWS 6y.3): StockLanes, the stock navigation's lane picture while Android Auto guides with no phone lanes.
 * OFF (property absent / not "1"): gate answers the same reference (null and not null), keep stores nothing, no line, at most one property read a second.
 * ON: a blocked lane frame -> a white copy (blue slots white, nothing else changed, the stock array untouched); every other case -> the gate's answer as it came.
 * Frames are made here to the 0xF1 layout (byte 1 = lanes, byte 3 + k = lane k's status, 2 bits a slot; bytes 75..79 the toll marks): no car frame in the tree.
 */
public final class StockLanesTest {
    static int ok, bad;

    static void eq(String w, Object want, Object got) {
        if (String.valueOf(want).equals(String.valueOf(got))) ok++;
        else { bad++; System.out.println("FAIL " + w + ": want " + want + " got " + got); }
    }

    static void same(String w, Object want, Object got) {
        if (want == got) ok++;
        else { bad++; System.out.println("FAIL " + w + ": not the same reference"); }
    }

    static final class Fake implements StockLanes.Env {
        final HashMap<String, String> props = new HashMap<String, String>();
        final List<String> lines = new ArrayList<String>();
        long now = 1000L;
        int reads, role = MainOwner.ROLE_AA;
        StockLanes.Hint hint = new StockLanes.Hint("aa", 0, Long.MAX_VALUE);
        boolean throwRole;

        public String getProp(String key) { reads++; String v = props.get(key); return v == null ? key.equals(StockLanes.PROP_PAINT_OFF) ? paintOff : "" : v; }

        public int role() {
            if (throwRole) throw new RuntimeException("role");
            return role;
        }

        public StockLanes.Hint phone() { return hint; }

        long[] cur, next;

        public long[] cur() { return cur; }

        public long[] next() { return next; }

        public long nowMs() { return now; }

        public void log(String line) { lines.add(line); }
    }

    /** An 0xF1 frame of 81 bytes with these lane statuses. */
    static byte[] frame(int... st) {
        byte[] f = new byte[81];
        f[0] = (byte) 0xf1;
        f[1] = (byte) st.length;
        for (int k = 0; k < st.length; k++) {
            f[3 + k] = (byte) st[k];
            f[19 + 3 * k] = (byte) (0x10 + k);
        }
        return f;
    }

    /** An 0xF1 frame whose lane k draws the arrow ids ids[k] (one slot each, white). */
    static byte[] lanes(int[]... ids) {
        byte[] f = new byte[81];
        f[0] = (byte) 0xf1;
        f[1] = (byte) ids.length;
        for (int k = 0; k < ids.length; k++) {
            int st = 0;
            for (int j = 0; j < ids[k].length; j++) {
                st |= 1 << (2 * j);
                f[19 + 3 * k + j] = (byte) ids[k][j];
            }
            f[3 + k] = (byte) st;
        }
        return f;
    }

    static String sts(byte[] w) {
        StringBuilder b = new StringBuilder();
        for (int k = 0; k < (w[1] & 0xff); k++) b.append(k > 0 ? "," : "").append(Integer.toHexString(w[3 + k] & 0xff));
        return b.toString();
    }

    static String last(Fake f) {
        return f.lines.get(f.lines.size() - 1);
    }

    // arrow ids (Lanes.SETS / CpJunction.GLYPH_CLASS): 7 left, 3 right, 1 straight, 5 U-turn, 8 slight left, 6 sharp left, 19 slight right;
    // two-arrow lanes: 9+12 straight+left, 10+14 U-turn+left, 16+18 straight+right, 9+10 straight+U-turn, 22+21 straight+slight right
    static final int[] L = { 7 }, R = { 3 }, S = { 1 }, U = { 5 }, SL = { 9, 12 }, UL = { 10, 14 }, LL = { 8 }, HL = { 6 }, SR = { 16, 18 }, SU = { 9, 10 },
            SLR = { 19 }, SSLR = { 22, 21 };
    // Android Auto (NextTurnEnum.getNumber, Turns.java:52): events and sides 1 left 2 right
    static final int SLIGHT = 3, TURN = 4, SHARP = 5, UTURN = 6, ON_RAMP = 7, EXIT = 8, FORK = 9, MERGE = 10, STRAIGHT = 14, NAME_CHANGE = 2, DEST = 19, LT = 1, RT = 2;
    static final int FAR_LEFT = 0x46;

    /** the rule alone on a white frame: "statuses why" (near 500, exit / fork 1,000) */
    static String rr(byte[] f, int ev, int sd, long[] next, int gap) {
        StockLanes.Rec r = StockLanes.rule(f, f[1], new int[] { ev, sd }, next, gap, 500, 1000);
        byte[] w = f.clone();
        StockLanes.paint(w, f[1], r);
        return sts(w) + " " + r.why;
    }

    /** the rule alone with the turn now's metres (bd) and the far values 300 / 1,000 (0.8.1) */
    static String rf(byte[] f, int ev, int sd, long[] next, int gap, int bd) {
        return rf(f, ev, sd, next, gap, bd, 300, 1000);
    }

    static String rf(byte[] f, int ev, int sd, long[] next, int gap, int bd, int far, int farX) {
        StockLanes.Rec r = StockLanes.rule(f, f[1], new int[] { ev, sd }, next, gap, bd, 500, 1000, far, farX);
        byte[] w = f.clone();
        StockLanes.paint(w, f[1], r);
        return sts(w) + " " + r.why;
    }

    /** 0.8.1: the rule with the stock lane metres dm (-1 none) and the default thresholds 40 / 70 / 150 (far 300 / 1,000, near 500 / 1,000) */
    static String rd(byte[] f, int ev, int sd, long[] next, int bd, int dm) {
        return rd(f, ev, sd, next, bd, dm, 40, 70, 150);
    }

    static String rd(byte[] f, int ev, int sd, long[] next, int bd, int dm, int same, int pass, int km) {
        StockLanes.Rec r = StockLanes.rule(f, f[1], new int[] { ev, sd }, next, -1, bd, 500, 1000, 300, 1000, dm, same, pass, km);
        byte[] w = f.clone();
        StockLanes.paint(w, f[1], r);
        return sts(w) + " " + r.why;
    }

    static final int REMAIN = 0x17e6;

    /** 0.8.1 (owner 12-19, decisions 7698dfca): the stock's own lane-section distance (0x17e6 RemainDis) against the phone's turn metres. */
    static void dist(Fake f) {
        byte[] a = lanes(UL, S, S, S, R);
        // the owner's case: lanes 83 m ahead, the U-turn (left) at 361 m -> the lanes are of the junction before: the left end's straight lane
        eq("dist: owner, lanes 83 m, U-turn 361 m -> the straight lane", "5,2,1,1,1 dist-straight/uturn", rd(a, UTURN, LT, null, 361, 83));
        eq("dist: the same without the stock distance (0.8.1) -> the U-turn lane", "6,1,1,1,1 uturn", rd(a, UTURN, LT, null, 361, -1));
        eq("dist: the defaults 40 / 70 / 150, 2 s, 30 m", "40/70/150/2000/30", StockLanes.DSAME_DEFAULT + "/" + StockLanes.DPASS_DEFAULT + "/" + StockLanes.DKM_DEFAULT + "/"
                + StockLanes.PAIR_MS + "/" + StockLanes.JUMP_M);
        eq("dist: the owner's photo A is 278 m apart (> 70)", 278, 361 - 83);
        // the boundaries (turn right at 300 m): |delta| <= 40 the same junction (near, never far), > 70 straight, between white
        eq("dist: delta 40 -> the same junction (the R lane)", "5,1,1,1,2 dist-turn/turn/next-none", rd(a, TURN, RT, null, 300, 260));
        eq("dist: delta -40 -> the same junction", "5,1,1,1,2 dist-turn/turn/next-none", rd(a, TURN, RT, null, 300, 340));
        eq("dist: delta 0 -> the same junction", "5,1,1,1,2 dist-turn/turn/next-none", rd(a, TURN, RT, null, 300, 300));
        eq("dist: delta 41 -> white (not judged)", "5,1,1,1,1 dist-gap/turn", rd(a, TURN, RT, null, 300, 259));
        eq("dist: delta 70 -> white", "5,1,1,1,1 dist-gap/turn", rd(a, TURN, RT, null, 300, 230));
        eq("dist: delta 71 -> the right end's straight lane (U+L out)", "5,1,1,2,1 dist-straight/turn", rd(a, TURN, RT, null, 300, 229));
        eq("dist: delta -41 (the stock's section past the turn) -> white", "5,1,1,1,1 dist-gap/turn", rd(a, TURN, RT, null, 300, 341));
        // 1 km or more: each threshold + 150 m (same 190, pass 220); the same junction never goes far (the 0.8.1 far 300 m not used)
        eq("dist: 1,200 m / 1,010 m (delta 190) -> the same junction", "5,1,1,1,2 dist-turn/turn/next-none", rd(a, TURN, RT, null, 1200, 1010));
        eq("dist: 1,200 m / 1,050 m (delta 150) -> the same junction", "5,1,1,1,2 dist-turn/turn/next-none", rd(a, TURN, RT, null, 1200, 1050));
        eq("dist: 1,200 m / 1,009 m (delta 191) -> white", "5,1,1,1,1 dist-gap/turn", rd(a, TURN, RT, null, 1200, 1009));
        eq("dist: 1,200 m / 980 m (delta 220) -> white", "5,1,1,1,1 dist-gap/turn", rd(a, TURN, RT, null, 1200, 980));
        eq("dist: 1,200 m / 979 m (delta 221) -> straight", "5,1,1,2,1 dist-straight/turn", rd(a, TURN, RT, null, 1200, 979));
        eq("dist: stock 1,000 m, phone 1,100 m (delta 100, slack) -> the same junction", "5,1,1,1,2 dist-turn/turn/next-none", rd(a, TURN, RT, null, 1100, 1000));
        eq("dist: stock 999 m, phone 1,200 m (delta 201, the phone's 1 km gives the slack) -> white", "5,1,1,1,1 dist-gap/turn", rd(a, TURN, RT, null, 1200, 999));
        eq("dist: 900 m / 820 m (delta 80, no slack) -> straight", "5,1,1,2,1 dist-straight/turn", rd(a, TURN, RT, null, 900, 820));
        // the server's thresholds (any 1..5000 reaches the rule; lp-settings offers same 20 / 30 / 50 / 60, pass 50 / 60 / 80 / 100 / 150, km 100 / 200 / 300)
        eq("dist: same 50 -> delta 45 is the same junction", "5,1,1,1,2 dist-turn/turn/next-none", rd(a, TURN, RT, null, 300, 255, 50, 70, 150));
        eq("dist: pass 50 -> delta 60 is straight", "5,1,1,2,1 dist-straight/turn", rd(a, TURN, RT, null, 300, 240, 40, 50, 150));
        eq("dist: km 100 -> 1,200 / 1,000 (delta 200 > 170) straight", "5,1,1,2,1 dist-straight/turn", rd(a, TURN, RT, null, 1200, 1000, 40, 70, 100));
        eq("dist: km 300 -> 1,200 / 1,000 (delta 200 <= 340) the same junction", "5,1,1,1,2 dist-turn/turn/next-none", rd(a, TURN, RT, null, 1200, 1000, 40, 70, 300));
        // same >= pass: both back to the defaults (km as given)
        eq("dist: same 60 / pass 50 -> 40 / 70: delta 55 white (not the same junction of 60)", "5,1,1,1,1 dist-gap/turn", rd(a, TURN, RT, null, 300, 245, 60, 50, 150));
        eq("dist: same 50 / pass 50 -> 40 / 70: delta 60 white (not straight of 50)", "5,1,1,1,1 dist-gap/turn", rd(a, TURN, RT, null, 300, 240, 50, 50, 150));
        eq("dist: same 60 / pass 50 with km 300 -> defaults 40 / 70 + 300: 1,200 / 1,000 the same junction", "5,1,1,1,2 dist-turn/turn/next-none",
                rd(a, TURN, RT, null, 1200, 1000, 60, 50, 300));
        eq("dist: same 30 / pass 60 as given: delta 35 white, 61 straight", "5,1,1,1,1 dist-gap/turn|5,1,1,2,1 dist-straight/turn",
                rd(a, TURN, RT, null, 300, 265, 30, 60, 150) + "|" + rd(a, TURN, RT, null, 300, 239, 30, 60, 150));
        // no pair / unknown / another kind / no side / bd unknown -> the 0.8.1 rule as it is
        eq("dist: none at 1,200 m -> 0.8.1 far-straight", "5,1,1,2,1 far-straight/turn", rd(a, TURN, RT, null, 1200, -1));
        eq("dist: none at 200 m -> 0.8.1 near", "5,1,1,1,2 turn/next-none", rd(a, TURN, RT, null, 200, -1));
        eq("dist: bd unknown (0) -> 0.8.1", "5,1,1,1,2 turn/next-none", rd(a, TURN, RT, null, 0, 83));
        eq("dist: straight on (14) -> 0.8.1 (dist not used)", "5,2,2,2,1 straight/next-none", rd(a, STRAIGHT, 0, null, 361, 83));
        eq("dist: turn without a side -> 0.8.1", "5,1,1,1,1 turn-noside", rd(a, TURN, 0, null, 361, 83));
        eq("dist: a roundabout -> 0.8.1 white", "5,1,1,1,1 white-kind", rd(a, 13, RT, null, 361, 83));
        eq("dist: straight wanted, no straight lane -> white", "1,1,1 dist-straight/turn-none", rd(lanes(L, L, R), TURN, RT, null, 300, 200));
        eq("dist: fork left, lanes 83 m / fork 400 m -> the left end's straight lane", "1,2,1,1,1 dist-straight/fork", rd(lanes(L, S, S, SLR, SLR), FORK, LT, null, 400, 83));
        // the reading (가설): unit word 0 = whole metres, no tenths; word 1 = kilometres with tenths 0..9; a toll mark, the whole at its top or any other word = not a distance
        eq("stockMetres: 83 m", 83, StockLanes.stockMetres(new int[] { 83, 0, 0, 0 }));
        eq("stockMetres: 1.2 km", 1200, StockLanes.stockMetres(new int[] { 1, 1, 2, 0 }));
        eq("stockMetres: 12 km", 12000, StockLanes.stockMetres(new int[] { 12, 1, 0, 0 }));
        eq("stockMetres: unknown cases", "-1,-1,-1,-1,-1,-1,-1", StockLanes.stockMetres(new int[] { 1, 1, 10, 0 }) + "," + StockLanes.stockMetres(new int[] { 83, 0, 0, 1 }) + ","
                + StockLanes.stockMetres(new int[] { 65535, 15, 15, 0 }) + "," + StockLanes.stockMetres(new int[] { 2, 0, 5, 0 }) + "," + StockLanes.stockMetres(new int[] { 83, 2, 0, 0 })
                + "," + StockLanes.stockMetres(null) + "," + StockLanes.stockMetres(new int[] { 83, 0, 0 }));
        // ---- through remain() and gate(): pairing within 2 s, a rise of more than 30 m, the speed, the switches, the line
        StockLanes.reset(f);
        f.lines.clear();
        f.props.clear();
        f.props.put(StockLanes.PROP_ON, "1");
        f.props.put(StockLanes.PROP_REC, "1");
        f.now += 1000;
        f.hint = new StockLanes.Hint("aa", 0, Long.MAX_VALUE, FAR_LEFT, 361);
        f.cur = new long[] { UTURN, LT, FAR_LEFT, 0 };
        f.next = null;
        eq("gate: no distance yet -> 0.8.1 (the U-turn lane)", "6,1,1,1,1", sts(pass(f, a, null, true)));
        eq("gate: its line", true, last(f).contains(" dist=none cand=") && last(f).contains(" why=uturn "));
        StockLanes.remain(REMAIN, new int[] { 83, 0, 0, 0 });
        f.now += 400;
        eq("gate: lanes 83 m 0.4 s ago, U-turn 361 m -> the straight lane", "5,2,1,1,1", sts(pass(f, a, null, true)));
        eq("gate: its line (the four raw values)", true, last(f).contains(" dist=83/0/0/0 age=400ms m=83 v=0.0 now=83(hyp) ") && last(f).contains(" pick=1 why=dist-straight/uturn "));
        StockLanes.remain(0x17e5, new int[] { 300, 0, 0, 0 });
        eq("gate: another message type is not a distance", "5,2,1,1,1", sts(pass(f, a, null, true)));
        f.now += 1601;
        eq("gate: 2,001 ms old -> no pair, 0.8.1", "6,1,1,1,1", sts(pass(f, a, null, true)));
        eq("gate: its line", true, last(f).contains(" age=2001ms old ") && last(f).contains(" why=uturn "));
        StockLanes.remain(REMAIN, new int[] { 83, 0, 0, 0 });
        f.now += 2000;
        eq("gate: 2,000 ms exactly -> paired", "5,2,1,1,1", sts(pass(f, a, null, true)));
        StockLanes.remain(REMAIN, new int[] { 114, 0, 0, 0 });
        eq("gate: a rise of 31 m (a new junction) -> the pair dropped, 0.8.1", "6,1,1,1,1", sts(pass(f, a, null, true)));
        eq("gate: its line", true, last(f).contains(" dist=114/0/0/0 age=0ms jump "));
        f.now += 1000;
        StockLanes.remain(REMAIN, new int[] { 100, 0, 0, 0 });
        eq("gate: the next distance after the rise -> paired again", "5,2,1,1,1", sts(pass(f, a, null, true)));
        StockLanes.remain(REMAIN, new int[] { 130, 0, 0, 0 });
        eq("gate: a rise of 30 m exactly is not a new junction", "5,2,1,1,1", sts(pass(f, a, null, true)));
        StockLanes.remain(REMAIN, new int[] { 83, 0, 0, 1 });
        eq("gate: a toll display (unknown) -> 0.8.1", "6,1,1,1,1", sts(pass(f, a, null, true)));
        eq("gate: its line", true, last(f).contains(" dist=83/0/0/1 age=0ms unk "));
        // the speed from two metre readings, the age moves the stock distance on: 200 -> 190 in 1 s = 10 m/s; 1 s later 180
        f.hint = new StockLanes.Hint("aa", 0, Long.MAX_VALUE, FAR_LEFT, 230);
        StockLanes.remain(REMAIN, new int[] { 200, 0, 0, 0 });
        f.now += 1000;
        StockLanes.remain(REMAIN, new int[] { 190, 0, 0, 0 });
        eq("gate: 190 m now (delta 40) -> the same junction", "6,1,1,1,1", sts(pass(f, a, null, true)));
        eq("gate: its why", true, last(f).contains(" v=10.0 now=190(hyp) ") && last(f).contains(" why=dist-turn/uturn "));
        f.now += 1000;
        eq("gate: 1 s later at 10 m/s the stock lanes are 180 m (delta 50) -> white", "5,1,1,1,1", sts(pass(f, a, null, true)));
        eq("gate: its why", true, last(f).contains(" age=1000ms m=190 v=10.0 now=180(hyp) ") && last(f).contains(" why=dist-gap/uturn "));
        // the thresholds from the server, read with the switch once a second
        f.props.put(StockLanes.PROP_DSAME, "50");
        f.now += 1000;
        StockLanes.remain(REMAIN, new int[] { 180, 0, 0, 0 });
        eq("gate: sldsame 50 -> delta 50 is the same junction", "6,1,1,1,1", sts(pass(f, a, null, true)));
        f.props.put(StockLanes.PROP_DSAME, "60");
        f.props.put(StockLanes.PROP_DPASS, "50");
        f.now += 1000;
        StockLanes.remain(REMAIN, new int[] { 175, 0, 0, 0 });
        eq("gate: sldsame 60 with sldpass 50 -> the defaults 40 / 70: delta 55 white", "5,1,1,1,1", sts(pass(f, a, null, true)));
        eq("gate: its why", true, last(f).contains(" why=dist-gap/uturn "));
        f.props.put(StockLanes.PROP_DSAME, "");
        f.props.put(StockLanes.PROP_DPASS, "");
        // the kill switch: remain keeps nothing, the gate says off, 0.8.1
        f.props.put(StockLanes.PROP_DIST_OFF, "1");
        f.hint = new StockLanes.Hint("aa", 0, Long.MAX_VALUE, FAR_LEFT, 361);
        f.now += 1000;
        StockLanes.remain(REMAIN, new int[] { 83, 0, 0, 0 });
        eq("gate: sldist.off 1 -> 0.8.1", "6,1,1,1,1", sts(pass(f, a, null, true)));
        eq("gate: its line", true, last(f).contains(" dist=off cand="));
        f.props.put(StockLanes.PROP_DIST_OFF, "");
        // slanes.rec off: every lane white, remain keeps nothing
        StockLanes.reset(f);
        f.props.put(StockLanes.PROP_REC, "");
        f.now += 1000;
        StockLanes.remain(REMAIN, new int[] { 83, 0, 0, 0 });
        eq("gate: slanes.rec off -> every lane white", "5,1,1,1,1", sts(pass(f, a, null, true)));
        eq("gate: its line", true, last(f).contains(" dist=- cand=") && last(f).contains(" why=off "));
        f.props.put(StockLanes.PROP_REC, "1");
        f.now += 1000;
        eq("gate: rec on again: the distance kept while off was not kept", true, sts(pass(f, a, null, true)).equals("6,1,1,1,1") && last(f).contains(" dist=none "));
        // hud_slanes off: remain reads nothing past the switch
        StockLanes.reset(f);
        f.props.put(StockLanes.PROP_ON, "");
        f.now += 1000;
        int r0 = f.reads;
        StockLanes.remain(REMAIN, new int[] { 83, 0, 0, 0 });
        StockLanes.remain(REMAIN, new int[] { 83, 0, 0, 0 });
        eq("remain: off -> one switch read at most", true, f.reads - r0 <= 1);
        StockLanes.remain(REMAIN, null);
        f.props.put(StockLanes.PROP_ON, "1");
        f.now += 1000;
        StockLanes.remain(REMAIN, null);
        eq("remain: null array -> unknown, no throw", true, sts(pass(f, a, null, true)).equals("6,1,1,1,1") && last(f).contains(" dist=null age=0ms unk "));
        eq("keys: 31 bytes or fewer", true, StockLanes.PROP_DIST_OFF.length() <= 31 && StockLanes.PROP_DSAME.length() <= 31 && StockLanes.PROP_DPASS.length() <= 31
                && StockLanes.PROP_DKM.length() <= 31);
    }

    static long[] nx(int ev, int sd, int m) {
        return new long[] { ev, sd, m };
    }

    /** 12-19 (decisions 07da383d, 96cea6bd): the recommended lane, every road kind. */
    static void rec(Fake f) {
        // ---- the rule alone (a known gap; gate() passes -1 until the base of the next turn's metres is confirmed)
        byte[] own = lanes(L, L, L, S);
        eq("rule: owner, turn left, next right near (gap 331) -> index 2 only", "1,1,2,1 turn/next-right-near", rr(own, TURN, LT, nx(TURN, RT, 528), 331));
        eq("rule: owner, gap exactly 500 -> near", "1,1,2,1 turn/next-right-near", rr(own, TURN, LT, nx(TURN, RT, 528), 500));
        eq("rule: owner, gap 501 -> every candidate", "2,2,2,1 turn/next-far", rr(own, TURN, LT, nx(TURN, RT, 528), 501));
        eq("rule: owner, gap unknown (-1) -> every candidate", "2,2,2,1 turn/gap-unknown", rr(own, TURN, LT, nx(TURN, RT, 528), -1));
        eq("rule: owner, no next -> every candidate", "2,2,2,1 turn/next-none", rr(own, TURN, LT, null, -1));
        eq("rule: U-turn only out; U+L and S+L in (their left arrow blue)", "1,9,9,1 turn/next-none", rr(lanes(U, UL, SL, S), TURN, LT, null, -1));
        // re-audit 12-19 F5 (decisions 8f2fb32d): the arrow of the maneuver's own kind; the side's three only when no lane has it
        eq("rule: slight left takes only the slight left arrow (sharp left out)", "2,1,1 turn/next-none", rr(lanes(LL, HL, R), SLIGHT, LT, null, -1));
        eq("rule: slight left, no slight left arrow -> any left arrow", "2,2,1 turn-any/next-none", rr(lanes(L, HL, R), SLIGHT, LT, null, -1));
        eq("rule F5: slight right, lanes S | S+SLR | R -> the R only lane not blue", "1,9,1 turn/next-none", rr(lanes(S, new int[] { 1, 2 }, R), SLIGHT, RT, null, -1));
        eq("rule F5: sharp right, lanes SLR | R | SHR -> only SHR", "1,1,2 turn/next-none", rr(lanes(new int[] { 2 }, R, new int[] { 4 }), SHARP, RT, null, -1));
        eq("rule F5: turn right, lanes SLR | R | SHR -> only R", "1,2,1 turn/next-none", rr(lanes(new int[] { 2 }, R, new int[] { 4 }), TURN, RT, null, -1));
        eq("rule F5: turn left, U+L lane in by its left arrow, U only out", "1,9,2 turn/next-none", rr(lanes(U, UL, L), TURN, LT, null, -1));
        eq("rule: sharp right, no sharp arrow, next left near -> any right, the leftmost", "1,2,5,1 turn-any/next-left-near", rr(lanes(S, R, SR, R), SHARP, RT, nx(TURN, LT, 0), 200));
        eq("rule: a turn without a side -> white", "1,1 turn-noside", rr(lanes(L, R), TURN, 0, null, -1));
        // consecutive turns to the same side: that side's end among the candidates
        eq("rule: left, then sharp left near -> the leftmost", "2,1,1 turn/next-left-near", rr(lanes(L, L, S), TURN, LT, nx(SHARP, LT, 0), 200));
        // re-audit 12-19 F2: the next record the same maneuver as the turn now (a record left from the turn just passed) -> no narrowing
        eq("rule F2: right, stale next = the same right at gap 13 -> every candidate", "1,2,2 turn/next-same", rr(lanes(S, R, R), TURN, RT, nx(TURN, RT, 210), 13));
        eq("rule F2: left, then the same left near -> every candidate", "2,2,1 turn/next-same", rr(lanes(L, L, S), TURN, LT, nx(TURN, LT, 0), 200));
        eq("rule F2: fork right, next fork right near -> every candidate", "1,9,2,1 fork/next-same", rr(lanes(S, SSLR, SLR, R), FORK, RT, nx(FORK, RT, 0), 300));
        eq("rule F2: same event, other side -> narrowed", "1,1,2 turn/next-right-near", rr(lanes(L, L, L), TURN, LT, nx(TURN, RT, 0), 200));
        eq("rule: right, then right near -> the rightmost", "1,1,2 turn/next-right-near", rr(lanes(S, R, R), TURN, RT, nx(SLIGHT, RT, 0), 200));
        // straight / name change: lanes with a straight arrow, turn-only lanes out
        byte[] st5 = lanes(L, SL, S, SR, R);
        eq("rule: straight -> lanes with a straight arrow (its arrow blue)", "1,6,2,6,1 straight/next-none", rr(st5, STRAIGHT, 0, null, -1));
        eq("rule: name change = straight", "1,6,2,6,1 straight/next-none", rr(st5, NAME_CHANGE, 0, null, -1));
        eq("rule: straight, next right near -> the rightmost straight lane", "1,5,1,6,1 straight/next-right-near", rr(st5, STRAIGHT, 0, nx(TURN, RT, 0), 300));
        eq("rule: straight, next left far -> every straight lane", "1,6,2,6,1 straight/next-far", rr(st5, STRAIGHT, 0, nx(TURN, LT, 0), 700));
        eq("rule: straight, no straight arrow -> white", "1,1 straight/no-cand", rr(lanes(L, R), STRAIGHT, 0, null, -1));
        // U-turn: every lane with a U-turn arrow, never narrowed
        eq("rule: U-turn -> U only, L+U, S+U all", "2,6,9,1 uturn", rr(lanes(U, UL, SU, L), UTURN, LT, nx(TURN, RT, 0), 100));
        // expressway exit: the side's slight and plain arrows, all of them; none -> white (no end lane guessed)
        eq("rule: exit right -> S+R, slight right, right all", "1,9,2,2 exit", rr(lanes(S, SR, SLR, R), EXIT, RT, nx(TURN, LT, 0), 100));
        // 0.8.1 (decisions c3a8121a): was white (exit/no-cand); now straight lanes only -> the exit side's end straight lane (rule 5)
        eq("rule: exit right, no right arrow (straight only) -> the rightmost straight lane", "1,2 elim/exit", rr(lanes(S, S), EXIT, RT, null, -1));
        // 0.8.1: was white; now no slight / plain left -> the lane left after the elimination at the left end (rule 3), its sharp left arrow blue
        eq("rule: exit left, only a sharp left arrow -> the leftmost lane left", "2,1 elim/exit", rr(lanes(HL, S), EXIT, LT, null, -1));
        eq("rule: exit without a side -> white", "1,1 exit-noside", rr(lanes(S, R), EXIT, 0, null, -1));
        // fork: the side's slight arrow (straight + slight in, plain turn out); near the next = that side's end, near is 1,000 m here
        byte[] fk = lanes(S, SSLR, SLR, R);
        eq("rule: fork right -> S+slight right and slight right", "1,9,2,1 fork/next-none", rr(fk, FORK, RT, null, -1));
        eq("rule: fork right, next left at 900 m (< 1,000) -> the leftmost", "1,9,1,1 fork/next-left-near", rr(fk, FORK, RT, nx(TURN, LT, 0), 900));
        eq("rule: fork right, next left at 1,001 m -> every candidate", "1,9,2,1 fork/next-far", rr(fk, FORK, RT, nx(TURN, LT, 0), 1001));
        // the next is an exit or a fork: near is 1,000 m for the turn now too
        eq("rule: turn right, next exit right at 800 m -> near (1,000)", "1,1,2 turn/next-right-near", rr(lanes(S, R, R), TURN, RT, nx(EXIT, RT, 0), 800));
        eq("rule: turn right, next slight right at 800 m -> far (500)", "1,2,2 turn/next-far", rr(lanes(S, R, R), TURN, RT, nx(SLIGHT, RT, 0), 800));
        eq("rule: turn left, next fork right at 800 m -> near", "1,2,1 turn/next-right-near", rr(lanes(L, L, S), TURN, LT, nx(FORK, RT, 0), 800));
        // destination next: its side's end when near; without a side every candidate
        eq("rule: turn left, destination on the right near -> the rightmost candidate", "1,2,1 turn/next-right-near", rr(lanes(L, L, S), TURN, LT, nx(DEST, RT, 0), 100));
        eq("rule: turn left, destination without a side -> every candidate", "2,2,1 turn/next-noside", rr(lanes(L, L, S), TURN, LT, nx(DEST, 0, 0), 100));
        eq("rule: next straight -> every candidate", "2,2,1 turn/next-straight", rr(lanes(L, L, S), TURN, LT, nx(STRAIGHT, 0, 0), 100));
        // white kinds
        for (int ev : new int[] { 11, 12, 13 }) eq("rule: roundabout " + ev + " -> white", "1,1 white-kind", rr(lanes(L, R), ev, RT, null, -1));
        eq("rule: merge -> white", "1,1 white-kind", rr(lanes(L, R), MERGE, LT, null, -1));
        eq("rule: on-ramp -> white", "1,1 white-kind", rr(lanes(L, R), ON_RAMP, RT, null, -1));
        eq("rule: depart (1) -> white", "1,1 not-lane", rr(lanes(L, R), 1, LT, null, -1));
        eq("rule: destination now -> white", "1,1 not-lane", rr(lanes(L, R), DEST, LT, null, -1));
        eq("rule: no turn now -> white", "1,1,1,1 cur-none", sts(own) + " " + StockLanes.rule(own, 4, null, null, -1, 500, 1000).why);
        // grey lanes and arrows count for nothing and stay grey
        byte[] g = lanes(L, L, S);
        g[3] = 3;
        eq("rule: a grey left lane is no candidate", "3,2,1 turn/next-none", rr(g, TURN, LT, null, -1));
        byte[] g2 = lanes(new int[] { 7, 1 }, L);
        g2[3] = 0x7;   // slot 0 (left) grey, slot 1 (straight) white
        eq("rule: straight kind, a grey left + white straight lane -> the straight arrow blue, the grey stays", "b,1 straight/next-none", rr(g2, STRAIGHT, 0, null, -1));
        eq("rule: turn left, that lane's left arrow grey -> not a candidate", "7,2 turn/next-none", rr(g2, TURN, LT, null, -1));
        // a lane with an arrow id we do not know is no candidate; 0 matching arrows -> white
        eq("rule: a lane with an unknown arrow (id 20) -> not a candidate", "5,2 turn/next-none", rr(lanes(new int[] { 7, 20 }, L), TURN, LT, null, -1));
        // 0.8.1: was white (turn-any/no-cand); now the right-only lane is eliminated for a left turn and the straight lane is left (rule 1, 3)
        eq("rule: turn left, lanes S | R -> R out, the straight lane", "2,1 elim/turn", rr(lanes(S, R), TURN, LT, null, -1));
        eq("rule: turn left, lanes R | R (all the other way) -> white", "1,1 turn/elim-none", rr(lanes(R, R), TURN, LT, null, -1));
        // ---- 0.8.1 (owner 12-19, decisions c3a8121a): elimination first, far -> the turn side's straight lane, fork / straight-only fallbacks
        // photo A (owner's car 12-19 20:10, AA): right turn in 1.2 km, the next a left at 583 m, lanes U+L | S | S | S | R; 0.8.0 blued only R
        byte[] pa = lanes(UL, S, S, S, R);
        eq("rule A: far (1,200 m > 300) -> U+L out, the rightmost straight lane", "5,1,1,2,1 far-straight/turn", rf(pa, TURN, RT, nx(TURN, LT, 583), -1, 1200));
        eq("rule A: 0.8.0's answer when near (200 m): the R lane", "5,1,1,1,2 turn/next-none", rf(pa, TURN, RT, null, -1, 200));
        eq("rule A: 300 m exactly is not far", "5,1,1,1,2 turn/next-none", rf(pa, TURN, RT, null, -1, 300));
        eq("rule A: 301 m is far", "5,1,1,2,1 far-straight/turn", rf(pa, TURN, RT, null, -1, 301));
        eq("rule A: far 1,000 from the server, 1,200 m -> far", "5,1,1,2,1 far-straight/turn", rf(pa, TURN, RT, null, -1, 1200, 1000, 1000));
        eq("rule A: far 1,500 from the server, 1,200 m -> near", "5,1,1,1,2 turn/next-none", rf(pa, TURN, RT, null, -1, 1200, 1500, 1000));
        eq("rule A: the turn now's metres unknown (0) -> never far", "5,1,1,1,2 turn/next-none", rf(pa, TURN, RT, null, -1, 0));
        // photo B: a fork to the left (Y), lanes S | S | S | SLR | SLR; 0.8.0: all white (fork/no-cand)
        byte[] pb = lanes(S, S, S, SLR, SLR);
        eq("rule B: near (500 m) -> SLR out, no slight left: the leftmost straight lane", "2,1,1,1,1 fork-straight/fork", rf(pb, FORK, LT, null, -1, 500));
        eq("rule B: 1,000 m (the far-x, not beyond) -> as near", "2,1,1,1,1 fork-straight/fork", rf(pb, FORK, LT, null, -1, 1000));
        eq("rule B: far (1,500 m > 1,000) -> the leftmost straight lane", "2,1,1,1,1 far-straight/fork", rf(pb, FORK, LT, null, -1, 1500));
        eq("rule B: the right lanes are never blue (fork left, next right near)", "2,1,1,1,1 fork-straight/fork", rf(pb, FORK, LT, nx(TURN, RT, 0), 100, 500));
        eq("rule B: a fork left with a slight left lane -> that lane as before", "1,1,2 fork/next-none", rf(lanes(S, S, LL), FORK, LT, null, -1, 500));
        // straight lanes only
        eq("rule: straight only, right turn near -> the rightmost straight lane", "1,1,2 elim/turn", rf(lanes(S, S, S), TURN, RT, null, -1, 100));
        eq("rule: straight only, right turn far -> the rightmost straight lane", "1,1,2 far-straight/turn", rf(lanes(S, S, S), TURN, RT, null, -1, 1200));
        eq("rule: straight only, left turn near -> the leftmost straight lane", "2,1,1 elim/turn", rf(lanes(S, S, S), TURN, LT, null, -1, 100));
        eq("rule: straight only, slight right near -> the rightmost", "1,2 elim/turn", rf(lanes(S, S), SLIGHT, RT, null, -1, 100));
        eq("rule: straight only, exit right far (1,200 > 1,000) -> the rightmost", "1,2 far-straight/exit", rf(lanes(S, S), EXIT, RT, null, -1, 1200));
        // the elimination
        eq("rule: U-turn only lane out for a left turn (not a U-turn), straight left", "1,2,1 elim/turn", rf(lanes(U, S, S), TURN, LT, null, -1, 100));
        eq("rule: U+L lane stays for a left turn (its left arrow)", "9,1 turn/next-none", rf(lanes(UL, S), TURN, LT, null, -1, 100));
        eq("rule: an unknown arrow id lane is not left", "1,2 elim/turn", rf(lanes(new int[] { 20 }, S), TURN, RT, null, -1, 100));
        byte[] gs = lanes(S, S, S);
        gs[5] = 3;
        eq("rule: a grey lane is not left (the right end straight lane is lane 1)", "1,2,3 elim/turn", rf(gs, TURN, RT, null, -1, 100));
        eq("rule: far, no straight lane left -> as near (every right lane)", "2,2 turn/next-none", rf(lanes(R, R), TURN, RT, null, -1, 2000));
        eq("rule: far exit uses far-x: 900 m -> near (its slight right lane)", "1,1,2 exit", rf(lanes(S, S, SLR), EXIT, RT, null, -1, 900));
        eq("rule: far exit, 1,001 m -> the rightmost straight lane", "1,2,1 far-straight/exit", rf(lanes(S, S, SLR), EXIT, RT, null, -1, 1001));
        eq("rule: far, the U-turn kind as before", "2,6,1 uturn", rf(lanes(U, UL, S), UTURN, LT, null, -1, 2000));
        eq("rule: far, the straight kind as before", "1,6,2,6,1 straight/next-none", rf(st5, STRAIGHT, 0, null, -1, 2000));
        eq("rule: far, the white kinds as before", "1,1 white-kind", rf(lanes(L, R), 11, RT, null, -1, 2000));
        eq("rule: far, the owner's 12-19 example near (197 m) as before", "1,1,2,1 turn/next-right-near", rf(own, TURN, LT, nx(TURN, RT, 528), 331, 197));
        // the gap (가설: the next's metres from the car): next - now when the next is beyond, else unknown
        eq("gap: owner 528 - 197 = 331", 331, StockLanes.gap(null, nx(TURN, RT, 528), 197));
        eq("gap: the next not beyond (197 <= 197) -> unknown", -1, StockLanes.gap(null, nx(TURN, RT, 197), 197));
        eq("gap: the next nearer than the turn now -> unknown", -1, StockLanes.gap(null, nx(TURN, RT, 150), 197));
        eq("gap: no next -> unknown", -1, StockLanes.gap(null, null, 197));
        eq("gap: no distance now (0) -> unknown", -1, StockLanes.gap(null, nx(TURN, RT, 528), 0));
        eq("gap: next 0 m -> unknown", -1, StockLanes.gap(null, nx(TURN, RT, 0), 197));
        eq("gap: past 100 km -> unknown", -1, StockLanes.gap(null, nx(TURN, RT, 100198), 197));
        eq("gap: 100 km exactly", 100000, StockLanes.gap(null, nx(TURN, RT, 100197), 197));

        // ---- through gate(): the switch, GPM's two records, the line
        StockLanes.reset(f);
        f.lines.clear();
        f.props.clear();
        f.props.put(StockLanes.PROP_ON, "1");
        f.props.put(StockLanes.PROP_REC, "1");
        f.now += 1000;
        f.hint = new StockLanes.Hint("aa", 0, Long.MAX_VALUE, FAR_LEFT, 197);
        f.cur = new long[] { TURN, LT, FAR_LEFT, 100 };
        f.next = new long[] { TURN, RT, 528, 100 };
        eq("gate: owner, 197 m then right at 528 m (gap 331 <= 500) -> index 2 only", "1,1,2,1", sts(pass(f, lanes(L, L, L, S), null, true)));
        eq("gate: owner's line (now, next, gap and why)",
                "SLanes: stock lanes rec n=4 st=1,1,1,1 -> 1,1,2,1 cur=4/1 far=70/197m next=4/2/528m gap=331m(hyp) dist=none cand=0,1,2 pick=2 why=turn/next-right-near n=1", last(f));
        f.next = new long[] { TURN, RT, 800, 100 };
        eq("gate: next at 800 m (gap 603 > 500) -> every left lane", "2,2,2,1", sts(pass(f, lanes(L, L, L, S), null, true)));
        eq("gate: its why", true, last(f).contains(" gap=603m(hyp) ") && last(f).contains(" why=turn/next-far "));
        f.next = new long[] { TURN, RT, 150, 100 };
        eq("gate: next nearer than the turn now (150 <= 197) -> every left lane, gap unknown", "2,2,2,1", sts(pass(f, lanes(L, L, L, S), null, true)));
        eq("gate: its line", true, last(f).contains(" next=4/2/150m gap=? ") && last(f).contains(" why=turn/gap-unknown "));
        f.hint = new StockLanes.Hint("aa", 0, Long.MAX_VALUE, FAR_LEFT, 0);
        f.next = new long[] { TURN, RT, 528, 100 };
        eq("gate: no distance to the turn now -> every left lane", "2,2,2,1", sts(pass(f, lanes(L, L, L, S), null, true)));
        f.hint = new StockLanes.Hint("aa", 0, Long.MAX_VALUE, FAR_LEFT, 197);
        f.cur = new long[] { STRAIGHT, 0, 65, 0 };
        eq("gate: GPM's turn record of another turn (far icon 65, the hint's 70) -> white", "1,1,1,1", sts(pass(f, lanes(L, L, L, S), null, true)));
        eq("gate: its why", true, last(f).contains(" cur=none ") && last(f).contains(" why=cur-none "));
        f.cur = new long[] { TURN, LT, FAR_LEFT, 15001 };
        eq("gate: a turn record older than 15 s -> white", "1,1,1,1", sts(pass(f, lanes(L, L, L, S), null, true)));
        f.cur = new long[] { TURN, LT, FAR_LEFT, 15000 };
        eq("gate: 15 s exactly is still fresh (the owner's narrowing)", "1,1,2,1", sts(pass(f, lanes(L, L, L, S), null, true)));
        f.next = new long[] { TURN, RT, 528, 15001 };
        eq("gate: a next record older than 15 s -> none", true, sts(pass(f, lanes(L, L, L, S), null, true)).equals("2,2,2,1") && last(f).contains(" next=none ")
                && last(f).contains(" why=turn/next-none "));
        f.cur = null;
        eq("gate: no turn record -> white", "1,1,1,1", sts(pass(f, lanes(L, L, L, S), null, true)));
        f.cur = new long[] { TURN, LT, FAR_LEFT, 0 };
        f.next = null;
        byte[] blue = lanes(L, S);
        blue[4] = 2;
        eq("gate: the stock's own blue on a straight lane -> white, the left lane blue", "2,1", sts(pass(f, blue, null, true)));
        byte[] toll = lanes(L, L);
        toll[75] = 3;
        same("gate: a toll-plaza frame stays as the stock gate answered (blocked)", null, pass(f, toll, null, true));
        // the switch: persist.gen5w.hud.slanes.rec not "1" -> every lane white (6y.3), GPM's records not read
        for (String v : new String[] { "", "0", "true" }) {
            f.props.put(StockLanes.PROP_REC, v);
            f.now += 1000;
            eq("gate: slanes.rec '" + v + "' -> every lane white", "1,1,1,1", sts(pass(f, lanes(L, L, L, S), null, true)));
            eq("gate: slanes.rec '" + v + "' -> why=off", true, last(f).contains(" cur=none ") && last(f).contains(" why=off "));
        }
        f.props.put(StockLanes.PROP_REC, "1");
        f.now += 1000;
        eq("gate: slanes.rec 1 again -> blue", "2,2,2,1", sts(pass(f, lanes(L, L, L, S), null, true)));
        // 0.8.1: far through gate(): the hint's bd and the server's slfar
        f.hint = new StockLanes.Hint("aa", 0, Long.MAX_VALUE, FAR_LEFT, 1200);
        f.cur = new long[] { TURN, RT, FAR_LEFT, 0 };
        f.next = new long[] { TURN, LT, 583, 0 };
        eq("gate: photo A at 1,200 m -> the rightmost straight lane", "5,1,1,2,1", sts(pass(f, lanes(UL, S, S, S, R), null, true)));
        eq("gate: its line", true, last(f).contains(" far=70/1200m ") && last(f).contains(" cand=1,2,3 pick=3 why=far-straight/turn "));
        f.props.put(StockLanes.PROP_FAR, "1500");
        f.now += 1000;
        eq("gate: slfar 1500 -> 1,200 m is near: the R lane", "5,1,1,1,2", sts(pass(f, lanes(UL, S, S, S, R), null, true)));
        f.props.put(StockLanes.PROP_FAR, "");
        f.props.put(StockLanes.PROP_REC, "");
        f.now += 1000;
        eq("gate: slanes.rec off at 1,200 m -> every lane white (0.8.1 changes nothing off)", "5,1,1,1,1", sts(pass(f, lanes(UL, S, S, S, R), null, true)));
        eq("gate: its why", true, last(f).contains(" why=off "));
        f.props.put(StockLanes.PROP_REC, "1");
        f.hint = new StockLanes.Hint("aa", 0, Long.MAX_VALUE, FAR_LEFT, 197);
        f.cur = new long[] { TURN, LT, FAR_LEFT, 0 };
        f.next = null;
        f.now += 1000;
        // the near values from the server (read with the switch, once a second)
        eq("near: '600' -> 600", 600, StockLanes.near("600", 500));
        eq("near: 'abc' / '0' / '5001' / '' -> the default", "500,500,500,1000", StockLanes.near("abc", 500) + "," + StockLanes.near("0", 500) + ","
                + StockLanes.near("5001", 500) + "," + StockLanes.near("", 1000));
        // hud_slanes off: the same reference, no rule
        f.props.put(StockLanes.PROP_ON, "");
        f.now += 1000;
        same("gate: hud_slanes off -> the answer as it came", null, pass(f, lanes(L, L, L, S), null, true));
        // GPM's record: "1;<written ms>;<a>;<b>;<c>", more fields later fine, fewer = none
        long[] p = StockLanes.parseRec("1;1000;4;2;528", 1500);
        eq("parseRec: a b c age", "4/2/528/500", p[0] + "/" + p[1] + "/" + p[2] + "/" + p[3]);
        eq("parseRec: an added field later is fine", true, StockLanes.parseRec("1;1000;4;2;528;9", 1500) != null);
        eq("parseRec: too few fields (the 12-19 draft's 4) -> none", null, StockLanes.parseRec("1;1000;67;300", 1500));
        eq("parseRec: not version 1 -> none", null, StockLanes.parseRec("2;1000;4;2;528", 1500));
        eq("parseRec: written in the future -> none", null, StockLanes.parseRec("1;2000;4;2;528", 1500));
        eq("parseRec: empty (GPM cleared it) -> none", null, StockLanes.parseRec("", 1500));
        eq("parseRec: not numbers -> none", null, StockLanes.parseRec("1;x;4;2;528", 1500));
        eq("keys: 31 bytes or fewer", true, StockLanes.KEY_CUR.length() <= 31 && StockLanes.KEY_NEXT.length() <= 31 && StockLanes.PROP_REC.length() <= 31
                && StockLanes.PROP_NEAR.length() <= 31 && StockLanes.PROP_NEARX.length() <= 31 && StockLanes.PROP_FAR.length() <= 31 && StockLanes.PROP_FARX.length() <= 31);
    }

    static byte[] pass(Fake f, byte[] stock, byte[] gated, boolean proj) {
        StockLanes.keep(stock);
        return StockLanes.gate(new Object(), gated, proj);
    }

    /** hud_slpaint: the older tests are what 0 (0.8.4) must still do; the end of main has the shipped state */
    static String paintOff = "1";

    public static void main(String[] args) throws Exception {
        Fake f = new Fake();
        StockLanes.reset(f);
        // OFF: the property absent
        byte[] st = frame(0x1, 0x2, 0x9, 0x1);
        byte[] clear = new byte[81];
        clear[0] = (byte) 0xf1;
        same("off: null answer stays null", null, pass(f, st, null, true));
        same("off: an answer stays the same array", clear, pass(f, st, clear, true));
        eq("off: no line", 0, f.lines.size());
        f.props.put(StockLanes.PROP_ON, "0");
        f.now += 1000;
        same("off ('0'): null stays null", null, pass(f, st, null, true));
        f.props.put(StockLanes.PROP_ON, "true");
        f.now += 1000;
        same("off ('true'): null stays null", null, pass(f, st, null, true));
        int r0 = f.reads;
        for (int i = 0; i < 50; i++) pass(f, st, null, true);
        eq("off: no property read within the second", r0, f.reads);
        eq("off: still no line", 0, f.lines.size());
        // ON
        f.props.put(StockLanes.PROP_ON, "1");
        f.now += 1000;
        byte[] keep = st.clone();
        byte[] w = pass(f, st, null, true);
        eq("on: a white copy", true, w != null && w != st);
        eq("on: statuses blue -> white (1,2,9,1 -> 1,1,5,1)", "1,1,5,1", (w[3] & 0xff) + "," + (w[4] & 0xff) + "," + (w[5] & 0xff) + "," + (w[6] & 0xff));
        boolean rest = true;
        for (int i = 0; i < 81; i++) if (i < 3 || i > 6) rest &= w[i] == st[i];
        eq("on: every other byte the same", true, rest);
        eq("on: the stock array untouched", true, java.util.Arrays.equals(keep, st));
        eq("on: one line", "SLanes: stock lanes white n=4 st=1,2,9,1 -> 1,1,5,1 cur=none far=0/0m next=none gap=? dist=- cand=- pick=- why=off unk=2:0 n=1", f.lines.get(f.lines.size() - 1));
        // the gate let it through or answered its own clear: as it came
        same("on: the gate's pass (the same array) stays", st, pass(f, st, st, true));
        same("on: the gate's clear stays", clear, pass(f, st, clear, true));
        // projection off, CarPlay, no AA owner
        same("on: no projection -> as it came", null, pass(f, st, null, false));
        f.role = MainOwner.ROLE_CP;
        same("on: CarPlay owns -> blocked", null, pass(f, st, null, true));
        f.role = MainOwner.ROLE_NONE;
        same("on: no owner -> blocked", null, pass(f, st, null, true));
        f.role = MainOwner.ROLE_AA;
        // the phone has lanes, or did lately, or no hint
        f.hint = new StockLanes.Hint("aa", 3, 500L);
        same("on: the phone sends lanes -> blocked", null, pass(f, st, null, true));
        f.hint = new StockLanes.Hint("aa", 0, 119999L);
        same("on: the phone's last lane 119.999 s ago -> blocked", null, pass(f, st, null, true));
        f.hint = new StockLanes.Hint("aa", 0, 120000L);
        eq("on: 120 s since the phone's last lane -> white", true, pass(f, st, null, true) != null);
        f.hint = new StockLanes.Hint("cp", 0, Long.MAX_VALUE);
        same("on: a CarPlay hint -> blocked", null, pass(f, st, null, true));
        f.hint = null;
        same("on: no hint -> blocked", null, pass(f, st, null, true));
        f.hint = new StockLanes.Hint("aa", 0, Long.MAX_VALUE);
        // frames that stay blocked
        byte[] toll = frame(0x2, 0x2);
        toll[75] = 3;
        same("on: a toll-plaza frame -> blocked", null, pass(f, toll, null, true));
        same("on: 9 lanes -> blocked", null, pass(f, frame(1, 1, 1, 1, 1, 1, 1, 1, 1), null, true));
        byte[] shortF = new byte[40];
        shortF[0] = (byte) 0xf1;
        shortF[1] = 2;
        same("on: shorter than 81 bytes -> blocked", null, pass(f, shortF, null, true));
        byte[] notF1 = frame(1, 2);
        notF1[0] = 0x10;
        same("on: not an 0xF1 frame -> blocked", null, pass(f, notF1, null, true));
        same("on: keep(null) -> blocked", null, pass(f, null, null, true));
        // the stock's clear: passed only after a picture of ours, once
        StockLanes.reset(f);
        byte[] zero = frame();
        same("on: a stock clear with nothing shown -> blocked", null, pass(f, zero, null, true));
        pass(f, st, null, true);
        same("on: a stock clear after a picture -> passed (the stock's array)", zero, pass(f, zero, null, true));
        same("on: a second clear -> blocked", null, pass(f, zero, null, true));
        // the kept frame is this thread's and is used once
        StockLanes.keep(st);
        eq("on: kept frame -> white", true, StockLanes.gate(null, null, true) != null);
        same("on: the same gate again without keep -> blocked", null, StockLanes.gate(null, null, true));
        StockLanes.keep(st);
        final byte[][] other = new byte[1][];
        Thread t = new Thread(new Runnable() {
            public void run() { other[0] = StockLanes.gate(null, null, true); }
        });
        t.start();
        t.join();
        same("on: another thread's gate does not see this thread's frame", null, other[0]);
        StockLanes.gate(null, null, true);
        // any throw -> the gate's answer
        f.throwRole = true;
        same("on: a throw -> as it came (null)", null, pass(f, st, null, true));
        f.throwRole = false;
        // the line cap: 60 a window
        StockLanes.reset(f);
        f.lines.clear();
        f.props.put(StockLanes.PROP_ON, "1");
        for (int i = 0; i < 100; i++) pass(f, st, null, true);
        eq("on: at most 60 lines in 5 minutes", 60, f.lines.size());
        f.now += 300000L;
        pass(f, st, null, true);
        eq("on: a new window, a line again", 61, f.lines.size());
        // back off: identity again within a second of the change
        f.props.put(StockLanes.PROP_ON, "");
        f.now += 1000;
        same("back off: null stays null", null, pass(f, st, null, true));
        // audit 12-18 H9: turned off while a white picture is shown: the stock's 0-lane clear still passes, once; then the same reference again
        StockLanes.reset(f);
        f.lines.clear();
        f.props.put(StockLanes.PROP_ON, "1");
        f.now += 1000;
        eq("H9: on, a white picture", true, pass(f, st, null, true) != null);
        f.props.put(StockLanes.PROP_ON, "");
        f.now += 1000;
        same("H9: off with a picture shown: a lane frame is not whitened (blocked as it came)", null, pass(f, st, null, true));
        same("H9: off with a picture shown: the stock clear passes (the stock's array)", zero, pass(f, zero, null, true));
        eq("H9: its line", true, f.lines.get(f.lines.size() - 1).startsWith("SLanes: stock clear passed n="));
        same("H9: after the clear, off: a clear is blocked as it came", null, pass(f, zero, null, true));
        same("H9: after the clear, off: an answer stays the same array", clear, pass(f, zero, clear, true));
        int n9 = f.lines.size();
        StockLanes.keep(st);
        f.props.put(StockLanes.PROP_ON, "1");
        f.now += 1000;
        same("H9: after the clear, off: keep stored nothing (on again, the gate has no frame)", null, StockLanes.gate(null, null, true));
        eq("H9: no line after the clear", n9, f.lines.size());
        // a car that never turned it on: the stock clear is blocked, no line
        StockLanes.reset(f);
        f.lines.clear();
        f.props.put(StockLanes.PROP_ON, "");
        f.now += 1000;
        same("H9: never on: a stock clear stays blocked", null, pass(f, zero, null, true));
        eq("H9: never on: no line", 0, f.lines.size());
        // Audit round2 #12: gate() logs block reason (role / hint / frame / toll) only on transition, resets after pass
        StockLanes.reset(f);
        f.lines.clear();
        f.props.put(StockLanes.PROP_ON, "1");
        f.role = MainOwner.ROLE_CP;
        f.now += 1000;
        same("R2#12: wrong role blocked", null, pass(f, st, null, true));
        same("R2#12: same wrong role does not duplicate log", null, pass(f, st, null, true));
        eq("R2#12: exactly 1 role block line", 1, f.lines.size());
        eq("R2#12: role block text", true, f.lines.get(0).startsWith("SLanes: gate blocked role=" + MainOwner.ROLE_CP + " "));
        f.role = MainOwner.ROLE_AA;
        f.hint = new StockLanes.Hint("aa", 2, StockLanes.PHONE_LANES_MS);
        same("R2#12: hint n>0 blocked", null, pass(f, st, null, true));
        same("R2#12: hint n>0 deduped", null, pass(f, st, null, true));
        eq("R2#12: hint n>0 logged once", 2, f.lines.size());
        eq("R2#12: hint n>0 text", true, f.lines.get(1).startsWith("SLanes: gate blocked hint=n:2 "));
        f.hint = new StockLanes.Hint("aa", 0, StockLanes.PHONE_LANES_MS);
        byte[] toll2 = st.clone(); toll2[75] = 1;
        same("R2#12: toll blocked", null, pass(f, toll2, null, true));
        eq("R2#12: toll logged", true, f.lines.get(2).startsWith("SLanes: gate blocked toll "));
        byte[] badHdr = new byte[81]; badHdr[0] = (byte) 0xf0;
        same("R2#12: non-lane frame blocked", null, pass(f, badHdr, null, true));
        eq("R2#12: frame logged", true, f.lines.get(3).startsWith("SLanes: gate blocked frame=len81:hf0 "));
        // Passing a valid frame clears lastBlock so a later toll block logs again
        eq("R2#12: valid frame passes", true, pass(f, st, null, true) != null);
        same("R2#12: toll after pass logs again", null, pass(f, toll2, null, true));
        eq("R2#12: toll re-logged after pass", true, f.lines.get(f.lines.size() - 1).startsWith("SLanes: gate blocked toll "));
        rec(f);
        dist(f);
        System.out.println("StockLanesTest: " + ok + " ok, " + bad + " bad");
    }
}

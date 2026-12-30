package com.jmk.hud;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Random;

/**
 * jmk-autoplay-hud 1.0.1 (hud_slagain, GitHub 79; PROCESS-FLOWS 6y.8): the stock sends a junction's picture once, long before the turn; what is said about it is judged again on the way.
 * 1. the photo of the report · 2. the lines cars recorded, with the lanes their app recommended (test/navipri/lanes; never more wrong answers than 1.0.0 has) · 3. the switch at 0 = 1.0.0, byte for
 * byte (answers-100.tsv was written by 1.0.0's own classes) · 4. drives through the real StockLanes and StockHold. The folder comes from run-jvm.sh (-Djmk.hud).
 */
public final class LaneAgainTest {
    static int ok, bad;

    static void eq(String w, Object want, Object got) {
        if (String.valueOf(want).equals(String.valueOf(got))) ok++;
        else { bad++; System.out.println("FAIL " + w + ": want " + want + " got " + got); }
    }

    /** a lane frame, all white; "75,1,13" = left + U-turn, straight, straight + right (the classes are the first arrow ids) */
    static byte[] pic(String arrows) {
        String[] l = arrows.split(",");
        byte[] b = new byte[81];
        b[0] = (byte) 0xf1;
        b[1] = (byte) l.length;
        for (int k = 0; k < l.length; k++) {
            int st = 0;
            for (int j = 0; j < l[k].length() && j < 3; j++) {
                st |= 1 << (2 * j);
                b[19 + 3 * k + j] = (byte) (l[k].charAt(j) - '0');
            }
            b[3 + k] = (byte) st;
        }
        return b;
    }

    static final String PHOTO = "75,1,13";

    /** the lanes with blue: "B.." */
    static String blue(byte[] f) {
        StringBuilder s = new StringBuilder();
        for (int k = 0; f != null && k < (f[1] & 0xff); k++) {
            boolean b = false;
            for (int j = 0; j < 3; j++) if (((f[3 + k] >> (2 * j)) & 3) == 2) b = true;
            s.append(b ? 'B' : '.');
        }
        return s.toString();
    }

    static String once(boolean on, int ev, int sd, int bd, int dm, int kmh, int came) {
        LaneEngineV2.nearer = on;
        byte[] f = pic(PHOTO);
        StockLanes.Rec r = LaneEngineV2.evalOnce(f, 3, new int[] { ev, sd }, null, -1, bd, kmh, dm, null, came).rec;
        StockLanes.paint(f, 3, r);
        LaneEngineV2.nearer = true;
        return blue(f) + " " + r.why;
    }

    static void photo() {
        eq("photo: left, 60 / 40 m, 20 km/h: 1.0.0 the straight lane", ".B. v2/ttc-before/turn", once(false, 4, 1, 60, 40, 20, 60));
        eq("photo: now the turn's lane", "B.. v2/turn/cost-all", once(true, 4, 1, 60, 40, 20, 60));
        eq("photo: 330 / 290 at 30: 1.0.0 the straight lane", ".B. v2/ttc-before/turn", once(false, 4, 1, 330, 290, 30, 330));
        eq("photo: now the turn's lane", "B.. v2/turn/cost-all", once(true, 4, 1, 330, 290, 30, 330));
        eq("photo: standing at 36 m", "B.. v2/turn/cost-all", once(true, 4, 1, 36, 20, 0, 60));
        eq("41 m apart at 30: nothing is said", "... v2/ttc-gap/turn", once(true, 4, 1, 341, 300, 30, 341));
        eq("70 m apart: nothing", "... v2/ttc-gap/turn", once(true, 4, 1, 370, 300, 30, 370));
        eq("71 m apart: a junction before the turn", ".B. v2/ttc-before/turn", once(true, 4, 1, 371, 300, 30, 371));
        eq("71 m apart at 80 km/h: the seconds do not say so yet, close: as 1.0.0", once(false, 4, 1, 271, 200, 80, 271), once(true, 4, 1, 271, 200, 80, 271));
        eq("60 m apart at 80 km/h: the seconds say the turn's own", "B.. v2/turn/cost-all", once(true, 4, 1, 260, 200, 80, 260));
        eq("15 m behind the turn at 12: the turn's own", "B.. v2/turn/cost-all", once(true, 4, 1, 5, 20, 12, 5));
        eq("16 m behind at 12 (audit 4): the next junction's as likely as not", "... v2/ttc-gap/turn-behind", once(true, 4, 1, 5, 21, 12, 5));
        eq("10 m before the turn, 40 behind (audit 4)", "... v2/ttc-gap/turn-behind", once(true, 4, 1, 10, 50, 30, 10));
        eq("50 m behind at 12: the next junction's", "... v2/ttc-gap/turn-behind", once(true, 4, 1, 5, 55, 12, 5));
        eq("no distance, it comes 30 m before the turn: nothing", "... v2/ttc-gap/turn-new", once(true, 4, 1, 30, -1, 30, 30));
        eq("no distance, it came at 31 m: the turn's lane", "B.. v2/turn/cost-all", once(true, 4, 1, 30, -1, 30, 31));
        eq("a distance is there at 30 m: the turn's lane", "B.. v2/turn/cost-all", once(true, 4, 1, 30, 30, 30, 30));
        eq("exit, 60 m apart at 40 km/h: nothing", "... v2/ttc-gap/exit", once(true, 8, 2, 260, 200, 40, 260));
        eq("exit, 100 m apart at 80 km/h: as 1.0.0", once(false, 8, 2, 300, 200, 80, 300), once(true, 8, 2, 300, 200, 80, 300));
    }

    static List<String[]> rows(String name) throws Exception {
        List<String[]> l = new ArrayList<String[]>();
        BufferedReader r = new BufferedReader(new FileReader(new File(System.getProperty("jmk.hud", "."), "test/navipri/lanes/" + name)));
        for (String s; (s = r.readLine()) != null; ) l.add(s.split("\t"));
        r.close();
        return l;
    }

    /** one recorded line through the engine; the CarPlay app's own lanes (path A) are never a picture that came too near the turn (CpShadow) */
    static LaneEngineV2.Out line(String[] x, byte[] f) {
        String[] nx = x[10].split("/");
        long[] nf = nx.length == 3 ? new long[] { Long.parseLong(nx[0]), Long.parseLong(nx[1]), Long.parseLong(nx[2]) } : null;
        int bd = Integer.parseInt(x[9]);
        return LaneEngineV2.evalOnce(f, f[1] & 0xff, new int[] { Integer.parseInt(x[7]), Integer.parseInt(x[8]) }, nf, nf == null ? -1 : (int) nf[2], bd, Integer.parseInt(x[11]), Integer.parseInt(x[12]), null, x[1].equals("A") ? 0 : bd);
    }

    static String hex(byte[] f) {
        StringBuilder s = new StringBuilder();
        for (int k = 0; k < (f[1] & 0xff); k++) s.append(String.format("%02x", f[3 + k] & 0xff));
        return s.toString();
    }

    static void recorded() throws Exception {
        List<String[]> rows = rows("recorded-1226.tsv"), old = rows("answers-100.tsv");
        eq("as many answers of 1.0.0 as lines", rows.size(), old.size());
        String same = "";
        for (boolean on : new boolean[] { false, true }) {
            LaneEngineV2.nearer = on;
            int[][] t = new int[2][4];
            for (int i = 0; i < rows.size(); i++) {
                String[] x = rows.get(i);
                byte[] f = pic(x[6]);
                LaneEngineV2.Out o = line(x, f);
                LaneEngineV2.paintV2(f, f[1] & 0xff, o.rec, o.elimMask, true);
                if (!on && !(o.rec.cand + "\t" + o.rec.pick + "\t" + o.rec.why + "\t" + hex(f)).equals(old.get(i)[0] + "\t" + old.get(i)[1] + "\t" + old.get(i)[2] + "\t" + old.get(i)[3])) same += " " + (i + 1);
                int cp = Integer.parseInt(x[13]);
                if (x[19].equals("nocmp") || cp <= 0 || !x[4].equals(x[5])) continue;   // the app's lanes are not of this picture
                int q = o.rec.pick;
                t[x[1].equals("B") ? 0 : 1][q == 0 ? 1 : (q & ~cp) != 0 ? 0 : q == cp ? 2 : 3]++;
            }
            for (int p = 0; p < 2; p++) System.out.println((on ? "now   " : "1.0.0 ") + (p == 0 ? "stock pictures (B)" : "CarPlay lanes (A) ") + " wrong " + t[p][0] + ", none " + t[p][1] + ", exact " + t[p][2] + ", narrower " + t[p][3]);
            eq((on ? "now" : "1.0.0") + ": lanes the app does not recommend, stock pictures, at most " + (on ? 1 : 6), true, t[0][0] <= (on ? 1 : 6) && t[0][0] + t[0][1] + t[0][2] + t[0][3] == 52);
            eq((on ? "now" : "1.0.0") + ": the same, CarPlay lanes, at most 13", true, t[1][0] <= 13 && t[1][0] + t[1][1] + t[1][2] + t[1][3] == 261);
        }
        LaneEngineV2.nearer = true;
        eq("the switch at 0: every recorded line as 1.0.0", "", same);
    }

    /** a drive: one picture of the stock, the car comes nearer; the real StockLanes and StockHold, time and the queue are the test's own */
    static final class Drive implements StockLanes.Env, StockHold.Port {
        final HashMap<String, String> p = new HashMap<String, String>();
        final List<String> log = new ArrayList<String>();
        final Object cluster = new Object();
        long now = 100000L, at, turn = 7;
        Runnable task;
        int ev = 4, sd = 1, bt = 70, kmh = 30, sends, changes;
        double m;
        boolean fresh = true;
        byte[] screen;
        String seen = "";

        Drive(boolean on, boolean v2) {
            p.put(StockLanes.PROP_ON, "1");
            p.put(StockLanes.PROP_REC, "1");
            if (v2) p.put(LaneEngineV2.PROP_ON, "1");
            if (!on) p.put(StockLanes.PROP_AGAIN_OFF, "1");
            StockLanes.reset(this);
            StockHold.reset(this);
        }
        public String getProp(String k) {
            if (k.equals(SlanesNext.KEY_TURN)) return "1;" + now + ";" + turn;
            if (k.equals(StockLanes.KEY_CUR)) return "1;" + now + ";" + ev + ";" + sd + ";" + bt + ";" + kmh;
            String v = p.get(k);
            return v == null ? "" : v;
        }
        public int role() { return MainOwner.ROLE_AA; }
        int bd() { return (int) Math.max(1, Math.round(m)); }
        public StockLanes.Hint phone() { return new StockLanes.Hint("aa", 0, Long.MAX_VALUE, bt, bd()); }
        public long[] cur() { return fresh ? new long[] { ev, sd, bt, 0 } : null; }
        public long[] next() { return null; }
        public long nowMs() { return now; }
        public void log(String l) { log.add(l); }
        public boolean ready() { return true; }
        public boolean post(Runnable r, long ms) { task = r; at = now + ms; return true; }
        public void remove(Runnable r) { if (task == r) task = null; }
        /** what happens between the judgement and the painting */
        Runnable between;
        public boolean canSend(Object c) { Runnable r = between; between = null; if (r != null) r.run(); return true; }
        public void send(Object c, byte[] f) { sends++; show(f); }
        public int speedKmh() { return kmh; }
        void show(byte[] f) {
            screen = f;
            String b = blue(f);
            if (seen.length() > 0 && !seen.endsWith(" " + b)) changes++;
            if (!seen.endsWith(" " + b)) seen += " " + b;
        }
        /** section: its distance (-1: none said) */
        void stock(byte[] f, int section) {
            if (section >= 0) StockLanes.remain(0x17e6, new int[] { section, 0, 0, 0 });
            StockLanes.keep(f);
            byte[] r = StockLanes.gate(cluster, null, true);
            if (r != null) show(r);
        }
        void step(double metres) {
            now += 100;
            m -= metres;
            if (task != null && at <= now) { Runnable r = task; task = null; r.run(); }
        }
        int again() { int n = 0; for (String s : log) if (s.contains("dist=nearer")) n++; return n; }
    }

    /** the straight lane is blue within the last 100 m of the turn */
    static boolean drive(Drive d, int from, int off, int kmh, int noise, long seed) {
        Random r = new Random(seed);
        boolean wrong = false;
        double real = from;
        d.m = from;
        d.kmh = kmh;
        d.stock(pic(PHOTO), off == Integer.MIN_VALUE ? -1 : Math.max(0, from - off));
        while (real > 1) {
            double v = kmh / 36.0;
            real -= v;
            d.m = real + v + (noise > 0 ? r.nextInt(2 * noise + 1) - noise : 0);
            d.step(v);
            if (real <= 100 && blue(d.screen).equals(".B.")) wrong = true;
        }
        return wrong;
    }

    static void drives() {
        for (boolean on : new boolean[] { false, true }) {
            int n = 0, wrong = 0, most = 0, sum = 0, turn = 0, white = 0;
            for (int from : new int[] { 330, 200, 120, 60 }) for (int kmh : new int[] { 20, 30, 50 }) for (int off = -60; off <= 60; off += 5) {
                Drive d = new Drive(on, true);
                if (drive(d, from, off, kmh, 0, 1)) wrong++;
                n++;
                most = Math.max(most, d.changes);
                sum += d.changes;
                if (blue(d.screen).equals("B..")) turn++;
                if (blue(d.screen).equals("...")) white++;
            }
            System.out.println((on ? "now   " : "1.0.0 ") + n + " drives, phone and stock up to 60 m apart: the straight lane blue in the last 100 m " + wrong + ", at the turn its own lane " + turn + ", nothing " + white + "; colour changes " + sum + ", at most " + most + " a picture");
            if (on) {
                eq("drives: never the straight lane within 100 m of its own turn", 0, wrong);
                eq("drives: at most one change", true, most <= 1);
            } else eq("drives: 1.0.0 had it (the report)", true, wrong > 0 && sum == 0);
        }
        // no distance (audit 12-26 S4): without a section distance, never promote blindly from straight to turn on re-look
        Drive d = new Drive(true, true);
        eq("no distance, 330 m, 30 km/h: stays straight (never promoted without distance)", "true .B. 0 0", drive(d, 330, Integer.MIN_VALUE, 30, 0, 1) + d.seen + " " + d.sends + " " + d.again());
        d = new Drive(false, true);
        eq("  the switch at 0: same (1.0.0)", "true .B. 0", drive(d, 330, Integer.MIN_VALUE, 30, 0, 1) + d.seen + " " + d.sends);
        // audit 12-26 S1-S5: re-look never promotes outside [-behind..same] on speed/farM change, and re-sent identical frame within 30 m keeps turn blue
        d = new Drive(true, true);
        d.kmh = 20; d.m = 40; d.stock(pic(PHOTO), 65);
        for (int i = 0; i < 27; i++) d.step(20.0 / 36.0);
        d.kmh = 0; for (int i = 0; i < 20; i++) d.step(0);
        eq("audit S1: 25 m behind turn then stop at light stays white", " ... 0", d.seen + " " + d.sends);
        d = new Drive(true, true);
        d.kmh = 60; d.m = 400; d.stock(pic(PHOTO), 310);
        for (int i = 0; i < 48; i++) d.step(60.0 / 36.0);
        d.kmh = 95; for (int i = 0; i < 23; i++) d.step(95.0 / 36.0);
        d.kmh = 40; for (int i = 0; i < 90; i++) d.step(40.0 / 36.0);
        eq("audit S2: junction 90 m before, 60->95->40 km/h never promotes to turn", " .B. 0", d.seen + " " + d.sends);
        d = new Drive(true, true);
        d.kmh = 80; d.m = 450; d.stock(pic(PHOTO), 350);
        for (int i = 0; i < 135; i++) d.step(80.0 / 36.0);
        eq("audit S3: junction 100 m before, steady 80 km/h stays white", " ... 0", d.seen + " " + d.sends);
        d = new Drive(true, true);
        d.kmh = 60; d.ev = 8; d.sd = 2; d.m = 900; d.stock(pic("1,1,2"), 820);
        for (int i = 0; i < 420; i++) d.step(60.0 / 36.0);
        eq("audit S3x: exit junction 80 m before, steady 60 km/h stays white", " ... 0", d.seen + " " + d.sends);
        d = new Drive(true, true);
        d.kmh = 30; d.m = 200; d.stock(pic(PHOTO), 200);
        for (int i = 0; i < 210; i++) d.step(30.0 / 36.0);
        d.stock(pic(PHOTO), -1);
        for (int i = 0; i < 15; i++) d.step(0);
        eq("audit S5: same picture again at 25 m with stale distance keeps blue", " B.. 0", d.seen + " " + d.sends);
        d = new Drive(true, true);
        drive(d, 25, Integer.MIN_VALUE, 30, 0, 1);
        eq("no distance, it comes at 25 m: nothing to the end", " ... 0", d.seen + " " + d.sends);
        // a junction before the turn: its straight lane to the end, never the turn's lanes
        d = new Drive(true, true);
        drive(d, 330, 150, 30, 0, 1);
        eq("a junction 150 m before the turn: the straight lane, no change", " .B. 0", d.seen + " " + d.sends);
        // the stock says more on the way
        d = new Drive(true, true);
        d.m = 330;
        d.stock(pic(PHOTO), 230);
        for (int i = 0; i < 100; i++) d.step(1);
        eq("100 m apart: the straight lane", " .B.", d.seen);
        StockLanes.remain(0x17e6, new int[] { 220, 0, 0, 0 });
        for (int i = 0; i < 12; i++) d.step(1);
        eq("  the stock's newer word jumps on 90 m: a farther junction's, not used", " .B. 0", d.seen + " " + d.sends);
        StockLanes.remain(0x17e6, new int[] { 145, 0, 0, 0 });
        for (int i = 0; i < 12; i++) d.step(1);
        eq("  145 m where 118 were expected: under 70 m apart: nothing is said", " .B. ... 1", d.seen + " " + d.sends);
        StockLanes.remain(0x17e6, new int[] { 160, 0, 0, 0 });
        for (int i = 0; i < 12; i++) d.step(1);
        eq("  then 45 m apart: still nothing", " .B. ... 1", d.seen + " " + d.sends);
        StockLanes.remain(0x17e6, new int[] { 165, 0, 0, 0 });
        for (int i = 0; i < 12; i++) d.step(1);
        eq("  then under 40: the turn's lane", " .B. ... B.. 2", d.seen + " " + d.sends);
        StockLanes.remain(0x17e6, new int[] { 40, 0, 0, 0 });
        for (int i = 0; i < 12; i++) d.step(1);
        eq("  and back to 140 m apart: the turn's lane stays", " .B. ... B.. 2", d.seen + " " + d.sends);
        eq("  the line", true, d.log.get(d.log.size() - 1).startsWith("SLanes: stock lanes rec n=3") && d.log.get(d.log.size() - 1).contains(" dist=nearer came=330 now="));
        // the picture's own distance stands still for two seconds: it is not taken for a new word of the stock's
        d = new Drive(true, true);
        d.m = 340;
        d.stock(pic(PHOTO), 290);
        for (int i = 0; i < 40; i++) d.step(1.4);
        eq("50 m apart, 56 m on, the stock says nothing more: still 50 m apart", " ... 0", d.seen + " " + d.sends);
        // nothing was said, then the stock's word makes it a junction before the turn: still nothing, never on to the straight lane
        d = new Drive(true, true);
        d.m = 300;
        d.stock(pic(PHOTO), 240);
        for (int i = 0; i < 6; i++) d.step(1);
        StockLanes.remain(0x17e6, new int[] { 190, 0, 0, 0 });
        for (int i = 0; i < 12; i++) d.step(1);
        eq("60 m apart, then 100: nothing is said, and it stays so", " ... 0", d.seen + " " + d.sends);
        // GPM's record came later than the picture
        d = new Drive(true, true);
        d.fresh = false;
        d.m = 330;
        d.stock(pic(PHOTO), 320);
        for (int i = 0; i < 12; i++) d.step(1);
        d.fresh = true;
        for (int i = 0; i < 12; i++) d.step(1);
        eq("the turn was not told yet when the picture came: its lane as soon as it is", " ... B..", d.seen);
        // whatever the phone's metres do: only upward, at most two changes
        int most = 0;
        String wrong = "";
        Random r = new Random(9);
        for (int i = 0; i < 4000; i++) {
            d = new Drive(true, i % 5 != 0);
            int from = 40 + r.nextInt(500), off = r.nextInt(9) == 0 ? Integer.MIN_VALUE : r.nextInt(300) - 100;
            drive(d, from, off, 10 + r.nextInt(90), r.nextInt(40), i);
            most = Math.max(most, d.changes);
            String s = d.seen.trim();
            if (!(s.equals(".B.") || s.equals("...") || s.equals("B..") || s.equals(".B. ...") || s.equals(".B. B..") || s.equals("... B..") || s.equals(".B. ... B.."))) wrong = from + "/" + off + ": " + s;
        }
        eq("4,000 drives with metres that jump: the straight lane, nothing, the turn's lanes, in this order only", "", wrong);
        eq("  at most two changes a picture", true, most <= 2);
    }

    /** the line says what the table does not know, and the pocket lanes; the frame and the answer are the same */
    static void strange() {
        byte[] f = pic(PHOTO);
        eq("a picture the table knows: nothing more in the line", "", StockLanes.strange(f, 3));
        f[2] = 0x10;
        eq("one pocket lane on the left", " pk=1/0", StockLanes.strange(f, 3));
        f[19] = 35;            // lane 0, first arrow
        f[19 + 6 + 1] = 20;    // lane 2, second arrow
        f[2] = 0x12;
        eq("ids 35 and 20 are not in the table", " unk=0:35,2:20 pk=1/2", StockLanes.strange(f, 3));
        f[3] = (byte) (f[3] | 3);
        eq("a grey arrow does not count", " unk=2:20 pk=1/2", StockLanes.strange(f, 3));
        byte[] many = pic("111,111,111,111");
        Arrays.fill(many, 19, 19 + 12, (byte) 200);
        eq("at most eight", 8, StockLanes.strange(many, 4).split(":").length - 1);
        String[] said = new String[2], out = new String[2];
        for (int i = 0; i < 2; i++) {
            Drive d = new Drive(true, true);
            d.m = 100;
            byte[] g = pic(PHOTO);
            if (i == 1) g[2] = 0x10;
            d.stock(g, 100);
            said[i] = d.log.get(d.log.size() - 1).replaceFirst(".* why=", "why=");
            out[i] = blue(d.screen) + " " + (d.screen[2] & 0xff);
        }
        eq("in the line, after the reason; the lanes are the same, the byte goes out as it came", "why=v2/turn/cost-all n=1 | why=v2/turn/cost-all pk=1/0 n=1 | B.. 0 | B.. 16", said[0] + " | " + said[1] + " | " + out[0] + " | " + out[1]);
    }

    /** Gemini's audit of 91b05808 */
    static void audit() {
        // 1: judged with a known section; a later distance that arrives before the painting does not change what was judged
        final Drive d = new Drive(true, true);
        d.m = 330;
        d.stock(pic(PHOTO), 230);
        for (int i = 0; i < 6; i++) d.step(1);
        d.between = new Runnable() { public void run() { StockLanes.remain(0x17e6, new int[] { 250, 0, 0, 0 }); } };
        StockLanes.remain(0x17e6, new int[] { 250, 0, 0, 0 });
        for (int i = 0; i < 6; i++) d.step(1);
        StockLanes.remain(0x17e6, new int[] { 270, 0, 0, 0 });
        for (int i = 0; i < 6; i++) d.step(1);
        StockLanes.remain(0x17e6, new int[] { 295, 0, 0, 0 });
        for (int i = 0; i < 12; i++) d.step(1);
        eq("audit 1: what was judged is what is painted", " .B. ... B.. 2", d.seen + " " + d.sends);
        // the phone's record goes away in between: the answer is no longer more than what is up: nothing goes out, the next look paints
        final Drive e = new Drive(true, true);
        e.fresh = false;
        e.m = 100;
        e.stock(pic(PHOTO), 100);
        e.fresh = true;
        e.between = new Runnable() { public void run() { e.fresh = false; } };
        for (int i = 0; i < 6; i++) e.step(1);
        eq("audit 1: no more than what is up: nothing goes out", " ... 0", e.seen + " " + e.sends);
        e.fresh = true;
        for (int i = 0; i < 6; i++) e.step(1);
        eq("audit 1: the next look has it", " ... B.. 1", e.seen + " " + e.sends);
        // 2: a picture whose junction nobody knows keeps out of every later distance once its turn is over
        Drive b = new Drive(true, true);
        b.m = 40;
        b.stock(pic(PHOTO), -1);
        for (int i = 0; i < 30; i++) b.step(1);
        b.turn++;
        b.m = 300;
        for (int i = 0; i < 6; i++) b.step(1);
        eq("the turn is over, the picture's junction not known: white", " B.. ...", b.seen);
        StockLanes.remain(0x17e6, new int[] { 290, 0, 0, 0 });
        for (int i = 0; i < 30; i++) b.step(1);
        eq("audit 2: a later distance is not its own: it stays white", " B.. ...", b.seen);
        b = new Drive(true, true);
        b.m = 200;
        b.stock(pic(PHOTO), -1);
        for (int i = 0; i < 6; i++) b.step(1);
        StockLanes.remain(0x17e6, new int[] { 290, 0, 0, 0 });
        for (int i = 0; i < 12; i++) b.step(1);
        eq("audit 2: a distance that lies beyond the turn is not this picture's", " .B. 0", b.seen + " " + b.sends);
        StockLanes.remain(0x17e6, new int[] { 175, 0, 0, 0 });
        for (int i = 0; i < 12; i++) b.step(1);
        eq("audit 2: one that can be is taken", " .B. B.. 1", b.seen + " " + b.sends);
    }

    /** audit 3: the lanes off (slanes.on not 1), only the CarPlay comparison runs: the switches count there too */
    static void shadowSwitch() {
        Drive d = new Drive(false, true);
        d.p.put(StockLanes.PROP_ON, "");
        d.p.put(CpShadow.PROP_ON, "1");
        d.p.put(StockLanes.PROP_PAINT_OFF, "1");
        d.p.put(LaneEngineV2.PROP_AGAIN_CFG, "20;70;0;30;30");
        final Drive f = d;
        CpShadow.resetForTest();
        CpShadow.Env was = CpShadow.env;
        CpShadow.env = new CpShadow.Env() {
            public String getProp(String k) { return f.getProp(k); }
            public void setProp(String k, String v) { }
            public long nowMs() { return f.now; }
            public void log(String l) { }
        };
        eq("audit 3: before", "true true", LaneEngineV2.nearer + " " + LaneEngineV2.perPicture);
        StockLanes.on();
        CpShadow.isOn();
        eq("audit 3: hud_slagain=0, hud_slpaint=0 and the metres are read for the comparison", "false false 20", LaneEngineV2.nearer + " " + LaneEngineV2.perPicture + " " + LaneEngineV2.metres[LaneEngineV2.SAME]);
        CpShadow.env = was;
        CpShadow.resetForTest();
        LaneEngineV2.switches("", "", "");
    }

    static String cfg(String v) { return Arrays.toString(LaneEngineV2.again(v)); }

    /** hud_slagain_cfg: the metres, held in their bounds; anything else is the defaults */
    static void metres() {
        String d = "[40, 70, 15, 30, 30]";
        for (String v : new String[] { null, "", "40;70;15;30;30", "40;70;15;30", "40;70;15;30;30;1", "a;70;15;30;30", ";70;15;30;30", "40;70;15;30;", "90;60;15;30;30", "99999999999;70;15;30;30" }) eq("metres " + v, d, cfg(v));
        eq("metres in their bounds", "[10, 300, 100, 100, 150]", cfg("1;999;500;500;999"));
        eq("same held at 100 against a smaller before: the defaults", d, cfg("500;80;15;30;30"));
        eq("same: 55 m apart, at 60: the turn's lane", "B..", put("60;90;15;30;30", 355, 300));
        eq("before: 100 m apart, at 120: nothing is said", "...", put("40;120;15;30;30", 400, 300));
        eq("behind: 30 m past the turn, at 35: the turn's lane", "B..", put("40;70;35;30;30", 100, 130));
        eq("  and at 15: nothing", "...", put("", 100, 130));
        eq("new: a picture right before the turn, at 0: coloured", "B..", put("40;70;15;0;30", 20, -1));
        Drive w = new Drive(true, true);
        w.p.put(LaneEngineV2.PROP_AGAIN_CFG, "40;70;15;30;100");
        w.m = 330;
        w.stock(pic(PHOTO), 230);
        for (int i = 0; i < 6; i++) w.step(1);
        StockLanes.remain(0x17e6, new int[] { 310, 0, 0, 0 });
        for (int i = 0; i < 12; i++) w.step(1);
        eq("jump at 100: the later distance is taken", " .B. B..", w.seen);
        w = new Drive(false, true);
        w.p.put(LaneEngineV2.PROP_AGAIN_CFG, "100;300;100;100;150");
        w.m = 330;
        w.stock(pic(PHOTO), 290);
        eq("hud_slagain=0: 1.0.0 whatever the metres say", ".B.", blue(w.screen));
        StockLanes.reset(w);
        eq("and the defaults are back", d, Arrays.toString(LaneEngineV2.metres));
    }

    static String put(String cfg, int turn, int section) {
        Drive w = new Drive(true, true);
        w.p.put(LaneEngineV2.PROP_AGAIN_CFG, cfg);
        w.kmh = 20;
        w.m = turn;
        w.stock(pic(PHOTO), section);
        return blue(w.screen);
    }

    /** 1.0.4 (182223, owner 2026-12-29): right-turn slip lane tolerance & distance-based hold without timer. */
    static void rightSlip() {
        eq("PROP_RSLIP_OFF fits KitKat", true, LaneEngineV2.PROP_RSLIP_OFF.length() <= 31);
        eq("PROP_RSLIP_M fits KitKat", true, LaneEngineV2.PROP_RSLIP_M.length() <= 31);
        byte[] rt8 = pic("75,7,1,1,1,1,,4"); rt8[2] = 0x31;
        // 1. Rt.java gaps 0, 15, 30, 60, 90, 116, 150 -> rightmost blue .......B from start to end; gap 170 unchanged
        for (int gap : new int[] { 0, 15, 30, 60, 90, 116, 150 }) {
            Drive d = new Drive(true, true);
            d.ev = 4; d.sd = 2; d.bt = 67; d.kmh = 58; d.m = 174; d.turn = 7;
            d.stock(rt8, 174 + gap);
            while (d.m > 5) d.step(1.6);
            int w = d.seen.length();
            d.ev = 9; d.sd = 2; d.bt = 66; d.turn = 8; d.m = 1100;
            for (int i = 0; i < Math.max(1, gap * 10 / 16); i++) d.step(1.6);
            eq("rslip gap " + gap + "m: .......B to end", " .......B|", d.seen.substring(0, w) + "|" + d.seen.substring(w));
        }
        // gap 170 (> 150) stays unchanged (white before turn, then repaints after phone moves on)
        {
            Drive d = new Drive(true, true);
            d.ev = 4; d.sd = 2; d.bt = 67; d.kmh = 58; d.m = 174; d.turn = 7;
            d.stock(rt8, 174 + 170);
            while (d.m > 5) d.step(1.6);
            String before = d.seen;
            d.ev = 9; d.sd = 2; d.bt = 66; d.turn = 8; d.m = 1100;
            for (int i = 0; i < 106; i++) d.step(1.6);
            eq("rslip gap 170m (>150): unchanged white -> straight", " ........| .....B..", before + "|" + d.seen.substring(before.length()));
        }
        // 2. Param hud_slrslip_m=100: gap 90 -> blue, gap 116 -> white
        {
            Drive d = new Drive(true, true);
            d.p.put(LaneEngineV2.PROP_RSLIP_M, "100");
            d.ev = 4; d.sd = 2; d.bt = 67; d.kmh = 58; d.m = 174; d.turn = 7;
            d.stock(rt8, 174 + 90);
            eq("rslip param 100, gap 90 -> blue", ".......B", blue(d.screen));
            d = new Drive(true, true);
            d.p.put(LaneEngineV2.PROP_RSLIP_M, "100");
            d.ev = 4; d.sd = 2; d.bt = 67; d.kmh = 58; d.m = 174; d.turn = 7;
            d.stock(rt8, 174 + 116);
            eq("rslip param 100, gap 116 -> white", "........", blue(d.screen));
        }
        // 3. No right-turn arrow on rightmost drawn lane -> white; left turn / exit / fork -> unchanged
        {
            byte[] noRt = pic("75,7,1,1,1,1,1,1");
            Drive d = new Drive(true, true);
            d.ev = 4; d.sd = 2; d.bt = 67; d.kmh = 58; d.m = 174; d.turn = 7;
            d.stock(noRt, 174 + 116);
            eq("rslip: no right arrow on rightmost -> white", "........", blue(d.screen));
            byte[] rightNotEnd = pic("1,1,1,4,1");
            d = new Drive(true, true);
            d.ev = 4; d.sd = 2; d.bt = 67; d.kmh = 58; d.m = 174; d.turn = 7;
            d.stock(rightNotEnd, 174 + 116);
            eq("rslip: right arrow not on rightmost drawn lane -> white", ".....", blue(d.screen));
            byte[] leftPic = pic("7,1,1,1,4");
            d = new Drive(true, true);
            d.ev = 4; d.sd = 1; d.bt = 70; d.kmh = 58; d.m = 174; d.turn = 7;
            d.stock(leftPic, 174 + 116);
            eq("rslip: left turn unchanged -> white", ".....", blue(d.screen));
            d = new Drive(true, true);
            d.ev = 8; d.sd = 2; d.bt = 67; d.kmh = 58; d.m = 174; d.turn = 7;
            d.stock(rt8, 174 + 116);
            eq("rslip: exit (ev=8) unchanged -> white", "........", blue(d.screen));
            d = new Drive(true, true);
            d.ev = 9; d.sd = 2; d.bt = 66; d.kmh = 58; d.m = 174; d.turn = 7;
            d.stock(rt8, 174 + 116);
            eq("rslip: fork (ev=9) unchanged -> white", "........", blue(d.screen));
        }
        // 4. Two right-turn lanes & bus/empty lane in between
        {
            byte[] twoRt = pic("1,1,1,4,4");
            Drive d = new Drive(true, true);
            d.ev = 4; d.sd = 2; d.bt = 67; d.kmh = 58; d.m = 174; d.turn = 7;
            d.stock(twoRt, 174 + 116);
            String before = blue(d.screen);
            while (d.m > 5) d.step(1.6);
            d.ev = 9; d.sd = 2; d.bt = 66; d.turn = 8; d.m = 1100;
            for (int i = 0; i < 40; i++) d.step(1.6);
            eq("rslip: two right-turn lanes blue & held", "...BB|...BB", before + "|" + blue(d.screen));
        }
        // 5. Phone jumps after approaching turn, stopped (no timer), holdingUnpassedTurn, then passes stock distance -> releases
        {
            Drive d = new Drive(true, true);
            d.ev = 4; d.sd = 2; d.bt = 67; d.kmh = 58; d.m = 174; d.turn = 7;
            d.stock(rt8, 290);
            while (d.m > 5) d.step(1.6);
            // Phone switches to next maneuver after car reaches the right turn while 116 m remain to stock junction
            d.ev = 9; d.sd = 2; d.bt = 66; d.turn = 8; d.m = 1100;
            d.step(1.6);
            eq("rslip: holdingUnpassedTurn true while slipHeld", true, StockHold.holdingUnpassedTurn());
            // Stop for 5 minutes (3000 steps of 100 ms at 0 km/h): NO timer release!
            d.kmh = 0;
            for (int i = 0; i < 3000; i++) d.step(0);
            eq("rslip: 5 min stopped stays .......B (no timer)", ".......B", blue(d.screen));
            // Next-junction 0x17e6 jump ignored while slipHeld
            StockHold.onStockNextJunction(400);
            d.step(0);
            eq("rslip: next-junc ignored while slipHeld", ".......B", blue(d.screen));
            // Now drive 180 m past remaining 116 m + passOverM 30 m -> releases & repaints for next turn!
            d.kmh = 58;
            for (int i = 0; i < 120; i++) d.step(1.6);
            eq("rslip: driving past stock distance releases", ".....B..", blue(d.screen));
        }
        // 6. Stock clear & stock new picture & guidance end release immediately
        {
            Drive d = new Drive(true, true);
            d.ev = 4; d.sd = 2; d.bt = 67; d.kmh = 58; d.m = 174; d.turn = 7;
            d.stock(rt8, 290);
            d.stock(StockLanes.clearFrame(), -1);
            eq("rslip: stock clear ends hold immediately", false, StockHold.pictureUp());
            d = new Drive(true, true);
            d.ev = 4; d.sd = 2; d.bt = 67; d.kmh = 58; d.m = 174; d.turn = 7;
            d.stock(rt8, 290);
            d.ev = 9; d.sd = 2; d.bt = 66; d.turn = 8; d.m = 500;
            byte[] nextPic = pic("1,1,1,1");
            d.stock(nextPic, 500);
            eq("rslip: stock new picture replaces immediately", 4, d.screen[1] & 0xff);
            d = new Drive(true, true);
            d.ev = 4; d.sd = 2; d.bt = 67; d.kmh = 58; d.m = 174; d.turn = 7;
            d.stock(rt8, 290);
            d.turn = 0; d.kmh = 0;
            for (int i = 0; i < 5; i++) d.step(0);
            eq("rslip: guidance end releases holdingUnpassedTurn", false, StockHold.holdingUnpassedTurn());
        }
        // 7. Kill-switch OFF (hud_rslip=0) -> byte-identical to pre-182223 behavior
        {
            for (int gap : new int[] { 0, 15, 30, 60, 90, 116, 150, 170 }) {
                Drive dOff = new Drive(true, true);
                dOff.p.put(LaneEngineV2.PROP_RSLIP_OFF, "1");
                dOff.ev = 4; dOff.sd = 2; dOff.bt = 67; dOff.kmh = 58; dOff.m = 174; dOff.turn = 7;
                dOff.stock(rt8, 174 + gap);
                String expected = gap <= 30 ? ".......B" : "........";
                eq("rslip OFF gap " + gap + "m matches pre-182223", expected, blue(dOff.screen));
            }
        }
        // 8. 212327 #1: late-arriving picture (cameM <= 70 m) or next maneuver claiming stock section -> NOT rslip
        {
            LaneEngineV2.Out late = LaneEngineV2.evalOnce(rt8, 8, new int[] { 4, 2 }, null, -1, 56, 12, 110, null, 56);
            eq("rslip: late arrival cameM=56 stays white", 0, late.rec.pick);
            LaneEngineV2.Out nextClaim = LaneEngineV2.evalOnce(rt8, 8, new int[] { 4, 2 }, new long[] { 4, 1, 120 }, 120, 100, 40, 200, null, 100);
            eq("rslip: next turn claiming stock section stays white", 0, nextClaim.rec.pick);
        }
        // 9. 212327 #2: reroute BEFORE right turn releases immediately; passed right turn -> immediate LEFT in remaining section repaints LEFT
        {
            for (int gap : new int[] { 30, 90, 150 }) {
                Drive d = new Drive(true, true);
                d.ev = 4; d.sd = 2; d.bt = 67; d.kmh = 58; d.m = 174; d.turn = 7;
                d.stock(rt8, 174 + gap);
                while (d.m > 120) d.step(1.6);
                d.ev = 4; d.sd = 1; d.bt = 65; d.turn = 8; d.m = 420;
                for (int i = 0; i < 40; i++) d.step(1.6);
                eq("rslip reroute LEFT 120m before gap=" + gap, "..B.....", blue(d.screen));

                d = new Drive(true, true);
                d.ev = 4; d.sd = 2; d.bt = 67; d.kmh = 58; d.m = 174; d.turn = 7;
                d.stock(rt8, 174 + gap);
                while (d.m > 120) d.step(1.6);
                d.ev = 4; d.sd = 1; d.bt = 65; d.turn = 8; d.m = 130;
                for (int i = 0; i < 40; i++) d.step(1.6);
                eq("rslip reroute LEFT same junc never stays right-blue gap=" + gap, false, ".......B".equals(blue(d.screen)));

                d = new Drive(true, true);
                d.ev = 4; d.sd = 2; d.bt = 67; d.kmh = 58; d.m = 174; d.turn = 7;
                d.stock(rt8, 174 + gap);
                while (d.m > 5) d.step(1.6);
                d.ev = 4; d.sd = 1; d.bt = 65; d.turn = 8; d.m = gap + 20;
                for (int i = 0; i < 60; i++) d.step(1.6);
                eq("rslip turned + immediate LEFT repaints left gap=" + gap, "BB......", blue(d.screen));
            }
        }
        // 10. 212327 #3: watch() exiting on slot != OURS clears slipHeld so holdingUnpassedTurn becomes false
        {
            Drive d = new Drive(true, true);
            d.ev = 4; d.sd = 2; d.bt = 67; d.kmh = 58; d.m = 174; d.turn = 7;
            d.stock(rt8, 290);
            eq("rslip: holdingUnpassedTurn true before slot loss", true, StockHold.holdingUnpassedTurn());
            d.p.put(StockLanes.PROP_ON, "0"); // slot becomes NOBODY (!= OURS) after 1s prop cache expires
            for (int i = 0; i < 20; i++) d.step(0);
            d.turn = 8; // nowTurn != shownTurn: only a stale slipHeld would still return true!
            eq("rslip: slot != OURS clears slipHeld -> holdingUnpassedTurn false", false, StockHold.holdingUnpassedTurn());
        }
    }

    public static void main(String[] a) throws Exception {
        audit();
        shadowSwitch();
        metres();
        eq("PROP_EXT fits KitKat", true, LaneEngineV2.PROP_EXT.length() <= 31);
        eq("parseExt default", "[15, 130, 50, 15, 75, 40, 80]", Arrays.toString(LaneEngineV2.parseExt(null)));
        eq("parseExt custom", "[10, 150, 45, 20, 80, 50, 90]", Arrays.toString(LaneEngineV2.parseExt("10;150;45;20;80;50;90")));
        eq("parseExt clamps to bounds", "[5, 200, 20, 30, 50, 15, 200]", Arrays.toString(LaneEngineV2.parseExt("1;999;1;99;1;1;999")));
        eq("parseExt malformed -> defaults", "[15, 130, 50, 15, 75, 40, 80]", Arrays.toString(LaneEngineV2.parseExt("10;20;30")));
        photo();
        strange();
        recorded();
        drives();
        rightSlip();
        StockHold.reset(null);
        System.out.println("LaneAgainTest: " + ok + " ok, " + bad + " bad");
    }
}

package com.jmk.hud;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * jmk-autoplay-hud 0.8.3: Unit tests for dual CarPlay shadow (Path A in DiPO + Path B in Navi comparing
 * AA-equivalent StockLanes v1 & v2 on real stock 0x17ef/0x17e6 against CarPlay app's 0x5204 blue).
 */
public final class CpShadowTest {
    static int ok, bad;

    static void eq(String what, Object want, Object got) {
        if (String.valueOf(want).equals(String.valueOf(got))) ok++;
        else { bad++; System.out.println("FAIL " + what + ": want " + want + " got " + got); }
    }

    static final class FakeEnv implements CpShadow.Env {
        final HashMap<String, String> props = new HashMap<String, String>();
        final List<String> logs = new ArrayList<String>();
        long now = 5000L;

        public String getProp(String key) { String v = props.get(key); return v == null ? "" : v; }
        public void setProp(String key, String value) { if (value == null || value.length() == 0) props.remove(key); else props.put(key, value); }
        public long nowMs() { return now; }
        public void log(String line) { logs.add(line); }
    }

    static byte[] cpFrame(int blueMask, int[]... ids) {
        byte[] f = new byte[81];
        f[0] = (byte) 0xf1;
        f[1] = (byte) ids.length;
        for (int k = 0; k < ids.length; k++) {
            int st = 0;
            int col = (blueMask & (1 << k)) != 0 ? 2 : 1;
            for (int j = 0; j < ids[k].length; j++) {
                st |= col << (2 * j);
                f[19 + 3 * k + j] = (byte) ids[k][j];
            }
            f[3 + k] = (byte) st;
        }
        return f;
    }

    /** the verdict part of a line (the lanes and the branch after it are checked in lanes()) */
    static String verdict(String l) { int i = l.indexOf(" u="); if (i < 0) i = l.indexOf(" br="); return i < 0 ? l : l.substring(0, i); }

    /** a frame as Lanes.patch leaves it: per lane the app's value 0 (grey), 1 (white), 2 (blue) */
    static byte[] app(String values, int[]... ids) {
        byte[] f = cpFrame(0, ids);
        for (int k = 0; k < ids.length; k++) {
            int c = values.charAt(k) == '0' ? 3 : values.charAt(k) - '0', st = 0;
            for (int j = 0; j < ids[k].length; j++) st |= c << (2 * j);
            f[3 + k] = (byte) st;
        }
        return f;
    }

    /** next batch: the white-only recommendation, the grey taken out, the lanes counted apart, the branch */
    static void lanes(FakeEnv env) {
        eq("appRec: blue lanes win", 0b0100, CpShadow.appRec(0b0100, 0b0110, 4));
        eq("appRec: no blue, some grey: the white lanes", 0b0110, CpShadow.appRec(0, 0b0110, 4));
        eq("appRec: every lane white: no recommendation", 0, CpShadow.appRec(0, 0b1111, 4));
        // usable 1,2 (bits 0b0110) of 4; we pick lane 3 and make lanes 0 and 1 grey: usable grey 1, not usable 2, left white 0, wrong
        eq("score: wrong = a recommended lane that is not usable", "2;1;2;0;1", CpShadow.score(4, 0b0110, 0b1000, 0b0011));
        eq("score: a usable lane that is not the app's blue one is not wrong", "2;0;2;2;0", CpShadow.score(4, 0b0110, 0b0010, 0));
        eq("score: no recommendation of ours is not wrong", "2;0;2;1;0", CpShadow.score(4, 0b0110, 0, 0b0001));
        eq("score: a picked lane is not grey", "2;0;2;2;0", CpShadow.score(4, 0b0110, 0b0010, 0b0010));
        String[][] w = { { "v2/ttc-far/turn", "ttc-far" }, { "v2/turn/cost-narrow", "cost-narrow" }, { "v2/turn-any/cost-all", "cost-all" }, { "v2/uturn", "all" }, { "v2/exit", "all" },
                { "v2/elim/turn", "elim" }, { "v2/turn/elim-none", "elim-none" }, { "v2/fork-straight", "fork-straight" }, { "v2/ttc-before/uturn-none", "ttc-before" },
                { "v2/pass-lock/v2/turn/cost-all", "pass-lock" }, { "v2/hyst-hold/v2/turn/cost-all", "hyst-hold" }, { "v2/turn-noside", "noside" }, { "v2/white-kind", "white-kind" },
                { "dist-turn/turn/next-none", "dist-turn" }, { "turn-any/next-right-near", "next-right-near" }, { "far-straight/turn", "far-straight" }, { "cur-none", "cur-none" }, { null, "other" } };
        for (String[] c : w) eq("branch " + c[0], c[1], CpShadow.branch(c[0]));

        // the grey is the app's answer: our calculation gets the same picture whatever the app marks 0
        String first = null;
        long t = 100000L;
        for (String v : new String[] { "0111", "0110", "1001", "0010", "2000", "0222", "0012" }) {
            CpShadow.resetForTest();
            env.now = t += 5000L;
            int at = env.logs.size();
            CpShadow.onCarPlayFrame(app(v, L, S, S, SR), "x06e80903", 2, 900, -1, -1, 50);
            String d = env.logs.get(at + 2);
            String picks = d.substring(d.indexOf(" arrows="), d.indexOf(" cp=")) + d.substring(d.indexOf(" v1="), d.indexOf(" r1=")) + d.substring(d.indexOf(" g="));
            if (first == null) first = picks;
            eq("the same answer of ours when the app sends " + v, first, picks);
        }
        // white-only: counted, against the white lanes; a right turn 900 m ahead: we take the right-hand straight lane (3), the app 1 and 2
        CpShadow.resetForTest();
        env.now = t += 5000L;
        int at = env.logs.size();
        CpShadow.onCarPlayFrame(app("0110", L, S, S, SR), "x06e80903", 2, 900, -1, -1, 50);
        eq("white-only: v2 verdict, lanes, branch", "SLSH: path=A eng=v2 app=x06e80903 b=300 r=miss u=2;0;2;0;1 br=ttc-far", env.logs.get(at + 1));
        eq("white-only: v1 makes no lane grey", "SLSH: path=A eng=v1 app=x06e80903 b=300 r=miss u=2;0;2;1;1 br=far-straight", env.logs.get(at));
        eq("white-only: the Navi process gets the white lanes and the usable ones", "1;" + t + ";x06e80903;4;2;900;50;4;6;6", env.getProp(CpShadow.KEY_CPCUR));
        CpShadow.resetForTest();
        env.now = t += 5000L;
        at = env.logs.size();
        CpShadow.onCarPlayFrame(app("0112", L, S, S, SR), "x06e80903", 2, 900, -1, -1, 50);
        eq("blue and white: right lane blue: exact, not wrong", "SLSH: path=A eng=v2 app=x06e80903 b=300 r=exact u=3;0;1;0;0 br=ttc-far", env.logs.get(at + 1));
        at = env.logs.size();
        env.now = t += 5000L;
        CpShadow.resetForTest();
        CpShadow.onCarPlayFrame(app("1111", L, S, S, SR), "x06e80903", 2, 900, -1, -1, 50);
        eq("every lane white: nothing counted", at, env.logs.size());

        // Path B: the stock's picture as the live calculation gets it; the usable lanes from the 10th field; without it (another build of the DiPO pack) no u=
        CpShadow.onCarPlayFrame(app("0110", L, S, S, SR), "x06e80903", 2, 900, -1, -1, 50);
        at = env.logs.size();
        CpShadow.onStockFrameDuringCarPlay(cpFrame(0, L, S, S, SR), 890, 500, 1000, 300, 1000, 40, 70, 150);
        eq("Path B counts the lanes", true, env.logs.get(at + 1).contains(" u=2;"));
        CpShadow.resetForTest();
        env.props.put(CpShadow.KEY_CPCUR, "1;" + t + ";x06e80903;4;2;900;50;4;6");
        at = env.logs.size();
        CpShadow.onStockFrameDuringCarPlay(cpFrame(0, L, S, S, SR), 890, 500, 1000, 300, 1000, 40, 70, 150);
        eq("Path B without the usable lanes: a verdict and a branch only", false, env.logs.get(at + 1).contains(" u=") || !env.logs.get(at + 1).contains(" br="));
        CpShadow.resetForTest();
        env.props.put(CpShadow.KEY_CPCUR, "1;" + t + ";x06e80903;4;2;900;50;3;6;6");
        at = env.logs.size();
        CpShadow.onStockFrameDuringCarPlay(cpFrame(0, L, S, S, SR), 890, 500, 1000, 300, 1000, 40, 70, 150);
        eq("Path B, another lane count: nocmp, no lanes counted", true, env.logs.get(at + 1).contains(" r=nocmp br="));

        // an eight-lane detail line stays under the ring's limit for it (lp-evt.sh ring_line: 320)
        CpShadow.resetForTest();
        env.now = t += 5000L;
        at = env.logs.size();
        CpShadow.onCarPlayFrame(app("01101100", SR, SR, SR, SR, SR, SR, SR, SR), "x06e80903", 2, 45, 1, 300, 130);
        for (int i = at; i < env.logs.size(); i++) eq("line " + i + " under 320", true, env.logs.get(i).length() < 320);
    }

    static final int[] L = { 7 }, R = { 3 }, S = { 1 }, SR = { 16, 18 };

    public static void main(String[] a) {
        FakeEnv env = new FakeEnv();
        CpShadow.env = env;
        CpShadow.resetForTest();

        // 1. Target app allowlist (Apple Maps x17c1fa81 excluded)
        eq("tmap allowed", true, CpShadow.isTargetApp("tmap"));
        eq("naver allowed", true, CpShadow.isTargetApp("x51ada357"));
        eq("kakao allowed", true, CpShadow.isTargetApp("x06e80903"));
        eq("apple maps excluded", false, CpShadow.isTargetApp("x17c1fa81"));
        eq("unknown excluded", false, CpShadow.isTargetApp("unknown"));

        // 2. Classify verdicts
        eq("classify exact", "exact", CpShadow.classify(4, 4, 0b1000, 0b1000));
        eq("classify wide", "wide", CpShadow.classify(4, 4, 0b1000, 0b1100));
        eq("classify narrow", "narrow", CpShadow.classify(4, 4, 0b1100, 0b1000));
        eq("classify miss", "miss", CpShadow.classify(4, 4, 0b1000, 0b0001));
        eq("classify part", "part", CpShadow.classify(4, 4, 0b1100, 0b0110));
        eq("classify none", "none", CpShadow.classify(4, 4, 0b1000, 0));
        eq("classify nocmp lane count mismatch", "nocmp", CpShadow.classify(4, 3, 0b1000, 0b0100));

        // 3. OFF by default: nothing logged, nothing written to IPC props
        byte[] cp4 = cpFrame(1 << 3, L, S, SR, R);
        CpShadow.onCarPlayFrame(cp4, "tmap", 2, 120, -1, -1, 50);
        eq("OFF: zero logs", 0, env.logs.size());
        eq("OFF: zero IPC props written", "", env.getProp(CpShadow.KEY_CPCUR));

        // 4. Turn shadow ON: Path A runs in DiPO + publishes IPC -> Path B runs in Navi on real stock 0x17ef/0x17e6
        env.props.put(CpShadow.PROP_ON, "1");
        env.props.put(CpShadow.PROP_LOG, "1");
        env.now = 7000L;
        CpShadow.onCarPlayFrame(cp4, "x51ada357", 2, 120, -1, -1, 50); // Naver Map right turn, blue on lane 3 only
        eq("ON Path A emits v1, v2, and EVT sl-sh", 3, env.logs.size());
        eq("Path A v1 wide (picks SR+R vs Naver R)", "SLSH: path=A eng=v1 app=x51ada357 b=150 r=wide", verdict(env.logs.get(0)));
        eq("Path A v2 wide (picks SR+R vs Naver R)", "SLSH: path=A eng=v2 app=x51ada357 b=150 r=wide", verdict(env.logs.get(1)));
        eq("Path A detail log contains EVT sl-sh without road name", true, env.logs.get(2).startsWith("EVT sl-sh path=A app=x51ada357 b=150 "));
        eq("IPC cpcur written", true, env.getProp(CpShadow.KEY_CPCUR).equals("1;7000;x51ada357;4;2;120;50;4;8;15"));

        // Duplicate frame in same junction + same 150m bucket is deduplicated
        env.now = 7500L;
        CpShadow.onCarPlayFrame(cp4, "x51ada357", 2, 110, -1, -1, 50);
        eq("Path A dedup skips second frame in same 150m bucket", 3, env.logs.size());

        // Path B (Navi) runs on real stock 0x17ef (4 lanes: L, S, S, R) + 0x17e6 dm=115m -> matches Naver's blue on lane 3 EXACTLY!
        byte[] stock4 = cpFrame(0, L, S, S, R);
        CpShadow.onStockFrameDuringCarPlay(stock4, 115, 500, 1000, 300, 1000, 40, 70, 150);
        eq("Path B emits v1, v2, EVT sl-sh, and SLSHD", 7, env.logs.size());
        eq("Path B v1 exact match against Naver Map", "SLSH: path=B eng=v1 app=x51ada357 b=150 r=exact", verdict(env.logs.get(3)));
        eq("Path B v2 exact match against Naver Map", "SLSH: path=B eng=v2 app=x51ada357 b=150 r=exact", verdict(env.logs.get(4)));
        eq("Path B SLSHD turn/phone/d20", "SLSHD: app=x51ada357 b=150 src=turn m=phone err=d20", env.logs.get(6));

        // Path B with missing stock 0x17ef in next bucket (70m) -> nostock
        env.now = 8000L;
        CpShadow.onCarPlayFrame(cp4, "x51ada357", 2, 70, -1, -1, 50);
        int beforeNoStock = env.logs.size();
        CpShadow.onStockFrameDuringCarPlay(null, -1, 500, 1000, 300, 1000, 40, 70, 150);
        eq("Path B null stock frame logs nostock", "SLSH: path=B eng=v1 app=x51ada357 b=70 r=nostock", env.logs.get(beforeNoStock));

        // Clear IPC on guidance end
        CpShadow.clearIpc();
        eq("clearIpc removes cpcur", "", env.getProp(CpShadow.KEY_CPCUR));
        eq("clearIpc removes cpnext", "", env.getProp(CpShadow.KEY_CPNEXT));

        // Apple Maps is completely ignored even when shadow ON
        int beforeApple = env.logs.size();
        env.now = 9000L;
        CpShadow.onCarPlayFrame(cp4, "x17c1fa81", 2, 120, -1, -1, 50);
        eq("Apple Maps ignored when shadow ON", beforeApple, env.logs.size());

        // 5. End-to-end StockLanes.gate() during CarPlay (ROLE_CP): returns gated UNCHANGED (null stays null, non-null stays same ref) while running Path B shadow!
        final HashMap<String, String> slProps = new HashMap<String, String>();
        final List<String> slLogs = new ArrayList<String>();
        StockLanes.reset(new StockLanes.Env() {
            public String getProp(String k) { String v = slProps.get(k); return v == null ? "" : v; }
            public int role() { return MainOwner.ROLE_CP; }
            public StockLanes.Hint phone() { return new StockLanes.Hint("cp", 4, 0); }
            public long[] cur() { return null; }
            public long[] next() { return null; }
            public long nowMs() { return 12000L; }
            public void log(String s) { slLogs.add(s); }
        });
        CpShadow.resetForTest();
        env.props.put(CpShadow.PROP_ON, "1");
        env.now = 12000L;
        CpShadow.onCarPlayFrame(cp4, "tmap", 2, 65, -1, -1, 50); // bucket 70
        int beforeGate = env.logs.size();
        StockLanes.remain(0x17e6, new int[] { 65, 0, 0, 0 });
        StockLanes.keep(stock4);
        byte[] sentinel = new byte[] { 1, 2, 3 };
        byte[] outGate = StockLanes.gate(null, sentinel, true);
        eq("StockLanes.gate during ROLE_CP returns exact gated reference untouched", true, outGate == sentinel);
        eq("StockLanes.gate during ROLE_CP emitted Path B shadow verdict", "SLSH: path=B eng=v1 app=tmap b=70 r=exact", verdict(env.logs.get(beforeGate)));

        // 6. End-to-end StockLanes.gate() during AA (ROLE_AA) with LaneEngineV2 ON + grey ON
        slProps.put(StockLanes.PROP_ON, "1");
        slProps.put(StockLanes.PROP_REC, "1");
        slProps.put(LaneEngineV2.PROP_ON, "1");
        slProps.put(LaneEngineV2.PROP_GREY, "1");
        slProps.put(StockLanes.KEY_CUR, "1;12000;4;2;67;50");
        CpShadow.resetForTest();
        env.props.remove(CpShadow.PROP_ON);
        StockLanes.reset(new StockLanes.Env() {
            public String getProp(String k) { String v = slProps.get(k); return v == null ? "" : v; }
            public int role() { return MainOwner.ROLE_AA; }
            public StockLanes.Hint phone() { return new StockLanes.Hint("aa", 0, Long.MAX_VALUE, 67, 80); }
            public long[] cur() { return new long[] { 4, 2, 67, 0 }; }
            public long[] next() { return null; }
            public long nowMs() { return 12000L; }
            public void log(String s) { slLogs.add(s); }
        });
        StockLanes.remain(0x17e6, new int[] { 80, 0, 0, 0 });
        StockLanes.keep(stock4);
        byte[] aaOut = StockLanes.gate(null, null, true);
        eq("AA v2 live output non-null", true, aaOut != null);
        eq("AA v2 live grey dims eliminated left lane 0 to grey(3)", 3, aaOut[3] & 3);
        eq("AA v2 live paints picked right lane 3 blue(2)", 2, aaOut[6] & 3);

        env.props.put(CpShadow.PROP_ON, "1");
        env.props.put(CpShadow.PROP_LOG, "1");
        lanes(env);

        // 7. 1.0.4: CarPlay lane-distance comparison prep (distErrBucket, cpLaneM IPC <=91B, lane vs turn src, phone/stock/off modes)
        eq("distErrBucket d20", "d20", CpShadow.distErrBucket(100, 120));
        eq("distErrBucket d50", "d50", CpShadow.distErrBucket(100, 150));
        eq("distErrBucket d100", "d100", CpShadow.distErrBucket(100, 200));
        eq("distErrBucket dfar", "dfar", CpShadow.distErrBucket(100, 201));
        eq("distErrBucket nodm", "nodm", CpShadow.distErrBucket(-1, 100));
        CpShadow.resetForTest();
        env.props.put(CpShadow.PROP_ON, "1");
        env.props.put(CpShadow.PROP_LOG, "1");
        env.now = 200000L;
        CpShadow.onCarPlayFrame(cp4, "tmap", 2, 300, -1, -1, 50, 180);
        eq("IPC cpcur includes optional cpLaneM", "1;200000;tmap;4;2;300;50;4;8;15;180", env.getProp(CpShadow.KEY_CPCUR));
        eq("IPC cpcur length <= 91", true, env.getProp(CpShadow.KEY_CPCUR).length() <= 91);
        int atD = env.logs.size();
        CpShadow.onStockFrameDuringCarPlay(stock4, 170, 500, 1000, 300, 1000, 40, 70, 150);
        eq("Path B with cpLaneM=180 vs dm=170 -> src=lane m=phone err=d20", "SLSHD: app=tmap b=300 src=lane m=phone err=d20", env.logs.get(env.logs.size() - 1));
        eq("Path B detail line includes lm=180 and stays < 320", true, env.logs.get(atD + 2).contains(" lm=180 d=lane/phone/d20") && env.logs.get(atD + 2).length() < 320);

        // Path B when dm diverges from refM -> stock + dfar; when dm < 0 -> off + nodm
        CpShadow.resetForTest();
        env.now = 205000L;
        CpShadow.onCarPlayFrame(cp4, "tmap", 2, 300, -1, -1, 50, 180);
        CpShadow.onStockFrameDuringCarPlay(stock4, 60, 500, 1000, 300, 1000, 40, 70, 150);
        eq("Path B with cpLaneM=180 vs dm=60 -> src=lane m=stock err=dfar", "SLSHD: app=tmap b=300 src=lane m=stock err=dfar", env.logs.get(env.logs.size() - 1));
        CpShadow.resetForTest();
        env.now = 210000L;
        CpShadow.onCarPlayFrame(cp4, "tmap", 2, 120, -1, -1, 50, -1);
        CpShadow.onStockFrameDuringCarPlay(stock4, -1, 500, 1000, 300, 1000, 40, 70, 150);
        eq("Path B with dm=-1 -> src=turn m=off err=nodm", "SLSHD: app=tmap b=150 src=turn m=off err=nodm", env.logs.get(env.logs.size() - 1));

        System.out.println("CpShadowTest: " + ok + " ok, " + bad + " bad");
        if (bad > 0) System.exit(1);
    }
}

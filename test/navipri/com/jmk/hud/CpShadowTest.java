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
        eq("Path A v1 wide (picks SR+R vs Naver R)", "SLSH: path=A eng=v1 app=x51ada357 b=150 r=wide", env.logs.get(0));
        eq("Path A v2 wide (picks SR+R vs Naver R)", "SLSH: path=A eng=v2 app=x51ada357 b=150 r=wide", env.logs.get(1));
        eq("Path A detail log contains EVT sl-sh without road name", true, env.logs.get(2).startsWith("EVT sl-sh path=A app=x51ada357 b=150 "));
        eq("IPC cpcur written", true, env.getProp(CpShadow.KEY_CPCUR).startsWith("1;7000;x51ada357;4;2;120;50;4;8"));

        // Duplicate frame in same junction + same 150m bucket is deduplicated
        env.now = 7500L;
        CpShadow.onCarPlayFrame(cp4, "x51ada357", 2, 110, -1, -1, 50);
        eq("Path A dedup skips second frame in same 150m bucket", 3, env.logs.size());

        // Path B (Navi) runs on real stock 0x17ef (4 lanes: L, S, S, R) + 0x17e6 dm=115m -> matches Naver's blue on lane 3 EXACTLY!
        byte[] stock4 = cpFrame(0, L, S, S, R);
        CpShadow.onStockFrameDuringCarPlay(stock4, 115, 500, 1000, 300, 1000, 40, 70, 150);
        eq("Path B emits v1, v2, and EVT sl-sh", 6, env.logs.size());
        eq("Path B v1 exact match against Naver Map", "SLSH: path=B eng=v1 app=x51ada357 b=150 r=exact", env.logs.get(3));
        eq("Path B v2 exact match against Naver Map", "SLSH: path=B eng=v2 app=x51ada357 b=150 r=exact", env.logs.get(4));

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
        eq("StockLanes.gate during ROLE_CP emitted Path B shadow verdict", "SLSH: path=B eng=v1 app=tmap b=70 r=exact", env.logs.get(beforeGate));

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

        System.out.println("CpShadowTest: " + ok + " ok, " + bad + " bad");
        if (bad > 0) System.exit(1);
    }
}

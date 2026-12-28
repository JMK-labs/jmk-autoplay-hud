package com.jmk.hud;

/** JVM test of AaNavLive (GitHub #74): opt-in mNavLive promotion for pre-started AA navigation. */
public final class AaNavLiveTest {
    static int ok, bad;
    static long now = 10000L;
    static String prop = "";
    static final StringBuilder log = new StringBuilder();

    static void check(String what, boolean cond) {
        if (cond) ok++; else { bad++; System.out.println("FAIL " + what); }
    }

    static class Mgr {
        int mNavLive;
    }

    static final class SubMgr extends Mgr { }

    static final class NoField { int other; }

    public static void main(String[] args) {
        AaNavLive.env = new AaNavLive.Env() {
            public long nowMs() { return now; }
            public String getProp(String key) { return AaNavLive.PROP.equals(key) ? prop : ""; }
            public void log(String line) { log.append(line).append('\n'); }
        };

        check("property name fits KitKat (<=31B)", AaNavLive.PROP.length() <= 31);

        // 1. Default OFF (empty prop): never promotes
        AaNavLive.resetForTest();
        Mgr m = new Mgr();
        prop = "";
        now = 10000L;
        AaNavLive.onTurn(m, 1);
        AaNavLive.onDist(m, 350);
        check("default OFF: mNavLive stays 0", m.mNavLive == 0 && log.length() == 0);

        // 2. ON + valid turn promotes mNavLive 0 -> 1 once
        AaNavLive.resetForTest();
        prop = "1";
        now = 20000L;
        AaNavLive.onTurn(m, 2);
        check("ON + turn event=2 promotes mNavLive=1", m.mNavLive == 1);
        check("log emits EVT aa-navlive-promote src=turn val=2",
                log.toString().contains("EVT aa-navlive-promote src=turn val=2 seq="));
        int logLen = log.length();
        AaNavLive.onTurn(m, 3);
        AaNavLive.onDist(m, 200);
        check("already live (1): no second log", log.length() == logLen);

        // 3. ON + valid distance promotes subclass field too
        AaNavLive.resetForTest();
        log.setLength(0);
        SubMgr sm = new SubMgr();
        now = 30000L;
        AaNavLive.onDist(sm, 0);
        check("ON + dist=0 promotes subclass mNavLive=1", sm.mNavLive == 1 && log.toString().contains("src=dist val=0"));

        // 4. Invalid turn events (<=0, >=0x20 including NAVDUMP 0x21) and negative distance ignored
        AaNavLive.resetForTest();
        log.setLength(0);
        m = new Mgr();
        now = 40000L;
        AaNavLive.onTurn(m, 0);
        AaNavLive.onTurn(m, -1);
        AaNavLive.onTurn(m, 0x20);
        AaNavLive.onTurn(m, 0x21);
        AaNavLive.onDist(m, -5);
        check("invalid turn/dist never promote", m.mNavLive == 0 && log.length() == 0);

        // 5. Teardown guard: within 5000ms of onStatus(2) or onStatus(0), blocked; after 5000ms allowed again
        AaNavLive.resetForTest();
        log.setLength(0);
        m = new Mgr();
        now = 50000L;
        AaNavLive.onStatus(2);
        now = 54999L;
        AaNavLive.onTurn(m, 1);
        AaNavLive.onDist(m, 100);
        check("within 5s teardown window: blocked", m.mNavLive == 0 && log.length() == 0);
        now = 55000L;
        AaNavLive.onDist(m, 100);
        check("at 5s after inactive: allowed again", m.mNavLive == 1 && log.toString().contains("src=dist val=100"));

        // 6. onStatus(1) clears teardown guard immediately
        AaNavLive.resetForTest();
        log.setLength(0);
        m = new Mgr();
        now = 60000L;
        AaNavLive.onStatus(0);
        now = 61000L;
        AaNavLive.onStatus(1);
        AaNavLive.onTurn(m, 4);
        check("onStatus(1) clears teardown guard", m.mNavLive == 1);

        // 7. Null / missing field never throw
        AaNavLive.onTurn(null, 1);
        AaNavLive.onDist(new NoField(), 50);
        check("null / missing field safe", true);

        System.out.println("AaNavLiveTest: " + ok + " ok, " + bad + " bad");
        if (bad > 0) System.exit(1);
    }
}

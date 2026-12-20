package com.jmk.hud;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * jmk-autoplay-hud 0.7.1: NaviTbtTrace (the read-only trace of the stock navigation's own cluster turn frame, PROCESS-FLOWS 6y.1):
 * the line format, one line per change of type / side-street / direction, the window cap, the kill switch (absent = on; "1" / "true" = off, read every 3 s), no throw.
 */
public final class NaviTbtTraceTest {
    static int ok, bad;

    static void eq(String w, Object want, Object got) {
        if (String.valueOf(want).equals(String.valueOf(got))) ok++;
        else { bad++; System.out.println("FAIL " + w + ": want " + want + " got " + got); }
    }

    static final class Fake implements NaviTbtTrace.Env {
        final HashMap<String, String> props = new HashMap<String, String>();
        final List<String> lines = new ArrayList<String>();
        long now = 1000L;
        int reads;
        boolean throwLog;

        public String getProp(String key) { reads++; String v = props.get(key); return v == null ? "" : v; }

        public long nowMs() { return now; }

        public void log(String line) {
            if (throwLog) throw new RuntimeException("log");
            lines.add(line);
        }
    }

    public static void main(String[] args) {
        Fake f = new Fake();
        NaviTbtTrace.reset(f);
        // the format: the nine arguments of the stock call, side-street in hex
        NaviTbtTrace.tbt(13, 3, 22.5f, 300f, 0, 1, 2, 0, 0);
        eq("first frame: one line", 1, f.lines.size());
        eq("the line", "Turn: navi type=13 side=0x3 dir=22.5 dist=300.0 a=0,1,2,0,0 n=1", f.lines.get(0));
        // a distance-only change: no line
        NaviTbtTrace.tbt(13, 3, 22.5f, 250f, 0, 1, 2, 0, 0);
        eq("distance only: no line", 1, f.lines.size());
        // side-street, type, direction changes: one line each
        NaviTbtTrace.tbt(13, 16386, 22.5f, 240f, 0, 1, 2, 0, 0);
        eq("side-street changed: a line, all 16 bits in hex", "Turn: navi type=13 side=0x4002 dir=22.5 dist=240.0 a=0,1,2,0,0 n=3", f.lines.get(f.lines.size() - 1));
        NaviTbtTrace.tbt(13, 16386, 337.5f, 230f, 0, 1, 2, 0, 0);
        eq("direction changed: a line", true, f.lines.get(f.lines.size() - 1).contains(" dir=337.5 "));
        NaviTbtTrace.tbt(32, 16386, 337.5f, 220f, -1, 1, 2, 0, 0);
        eq("type changed: a line", true, f.lines.get(f.lines.size() - 1).startsWith("Turn: navi type=32 side=0x4002 "));
        eq("so far 4 lines", 4, f.lines.size());
        NaviTbtTrace.tbt(32, 0xffff, 337.5f, 220f, -1, 1, 2, 0, 0);
        eq("0xffff", true, f.lines.get(f.lines.size() - 1).contains(" side=0xffff "));
        NaviTbtTrace.tbt(32, -1, 337.5f, 220f, -1, 1, 2, 0, 0);
        eq("a value over 16 bits: low 16 in hex, the whole value beside it", true, f.lines.get(f.lines.size() - 1).contains(" side=0xffff(-1) "));
        // the cap: at most 120 lines per 5 minutes, then again
        NaviTbtTrace.reset(f);
        f.lines.clear();
        for (int i = 0; i < 300; i++) NaviTbtTrace.tbt(13, i, 0f, 100f, 0, 0, 0, 0, 0);
        eq("cap: 120 lines in one window", 120, f.lines.size());
        f.now += 300000L;
        NaviTbtTrace.tbt(13, 999, 0f, 100f, 0, 0, 0, 0, 0);
        eq("cap: a new window logs again", 121, f.lines.size());
        // the kill switch: "1" -> nothing (read at most every 3 s), absent again -> on
        NaviTbtTrace.reset(f);
        f.lines.clear();
        f.props.put(NaviTbtTrace.PROP_OFF, "1");
        f.reads = 0;
        for (int i = 0; i < 50; i++) NaviTbtTrace.tbt(13, i, 0f, 100f, 0, 0, 0, 0, 0);
        eq("off: no line", 0, f.lines.size());
        eq("off: the property read once in 3 s", 1, f.reads);
        f.props.put(NaviTbtTrace.PROP_OFF, "true");
        f.now += 3000L;
        NaviTbtTrace.tbt(14, 1, 0f, 100f, 0, 0, 0, 0, 0);
        eq("off (true): no line", 0, f.lines.size());
        f.props.remove(NaviTbtTrace.PROP_OFF);
        NaviTbtTrace.tbt(14, 2, 0f, 100f, 0, 0, 0, 0, 0);
        eq("back on inside the 3 s: still off (cached)", 0, f.lines.size());
        f.now += 3000L;
        NaviTbtTrace.tbt(14, 2, 0f, 100f, 0, 0, 0, 0, 0);
        eq("back on after 3 s: a line", 1, f.lines.size());
        f.props.put(NaviTbtTrace.PROP_OFF, "0");
        f.now += 3000L;
        NaviTbtTrace.tbt(14, 3, 0f, 100f, 0, 0, 0, 0, 0);
        eq("\"0\" is not off", 2, f.lines.size());
        // a throwing log never reaches the caller
        f.throwLog = true;
        boolean threw = false;
        try {
            NaviTbtTrace.tbt(15, 4, 0f, 100f, 0, 0, 0, 0, 0);
        } catch (Throwable t) {
            threw = true;
        }
        eq("a throwing log: no throw into the stock", false, threw);
        eq("prop name <= 31", true, NaviTbtTrace.PROP_OFF.length() <= 31);
        NaviTbtTrace.reset(null);
        System.out.println("navitbttrace: " + ok + " ok, " + bad + " bad");
        System.exit(bad == 0 ? 0 : 1);
    }
}

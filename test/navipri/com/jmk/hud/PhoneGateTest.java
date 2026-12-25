package com.jmk.hud;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * JVM tests of {@link PhoneGate} (the phone side: it only reads): off() = userOff() || naviStock(), the 1 s caches, the value format and its
 * staleness, a missing / unreadable / malformed file, a throwing environment, and "nothing set" = always send (today).
 */
public final class PhoneGateTest {
    static int ok, bad;

    static void check(String what, boolean good) {
        if (good) {
            ok++;
        } else {
            bad++;
            System.out.println("FAIL " + what);
        }
    }

    static final class Fake implements PhoneGate.Env {
        final Map<String, String> props = new HashMap<String, String>();
        String file;
        long now = 50000L;
        long boot = 1765000000L;   // this boot's start, wall-clock seconds
        int propReads, fileReads;
        boolean throwAll;
        final List<String> logs = new ArrayList<String>();

        @Override
        public String getProp(String key) {
            propReads++;
            if (throwAll) throw new RuntimeException("prop");
            String v = props.get(key);
            return v == null ? "" : v;
        }

        @Override
        public String readHead(String path, int max) {
            fileReads++;
            if (throwAll) throw new RuntimeException("io");
            if (!PhoneGate.NAVI_FILE.equals(path) || file == null) return null;
            return file.length() > max ? file.substring(0, max) : file;
        }

        @Override
        public long nowMs() {
            return now;
        }

        @Override
        public long bootSec() {
            return boot;
        }

        @Override
        public void log(String line) {
            logs.add(line);
        }

        String line(long ms) {
            return "stock " + ms + " b" + boot;
        }
    }

    static Fake setup() {
        Fake f = new Fake();
        PhoneGate.env = f;
        PhoneGate.resetForTest();
        return f;
    }

    public static void main(String[] a) {
        // --- nothing set (both server flags off): always send, today's behaviour
        Fake f = setup();
        boolean sendAll = true;
        for (int i = 0; i < 100; i++) {
            sendAll &= !PhoneGate.off();
            f.now += 100;
        }
        check("nothing set: off() is false at every call (10 s)", sendAll);
        check("  at most one property read and two file looks a second (6z.6: who says it, then its line)", f.propReads <= 11 && f.fileReads <= 22);
        check("  one log line only (the first answer)", f.logs.size() == 1 && f.logs.get(0).equals("PhoneGate: navi says phone"));

        // --- user.off
        f = setup();
        f.props.put(PhoneGate.PROP_USER_OFF, "1");
        check("user.off=1: off()", PhoneGate.off() && PhoneGate.userOff() && !PhoneGate.naviStock());
        f.props.put(PhoneGate.PROP_USER_OFF, "");
        check("  cleared: kept within 1 s", PhoneGate.off());
        f.now += 1000;
        check("  after 1 s: send again", !PhoneGate.off());
        f.props.put(PhoneGate.PROP_USER_OFF, "0");
        f.now += 1000;
        check("user.off=0: send", !PhoneGate.off());

        // --- naviStock
        f = setup();
        f.file = f.line(f.now - 100) + "\n";
        check("a fresh \"stock <ms>\" line: naviStock and off()", PhoneGate.naviStock() && PhoneGate.off() && !PhoneGate.userOff());
        check("  log: navi says stock", f.logs.contains("PhoneGate: navi says stock (its guidance is shown; no phone guidance)"));
        int reads = f.fileReads;
        for (int i = 0; i < 9; i++) {
            PhoneGate.naviStock();
            f.now += 100;
        }
        check("  the file is read once per second at most", f.fileReads - reads <= 1);
        f.file = null;
        f.now += 1000;
        check("the file goes away: phone within 1 s", !PhoneGate.naviStock() && !PhoneGate.off());
        f.file = f.line(f.now);
        f.now += 1000;
        check("a line without the end of line is fine", PhoneGate.naviStock());
        f.now += PhoneGate.NAVI_STALE_MS + 1 - 1000;
        PhoneGate.resetForTest();
        check("dead navigation: the line older than 8 s is phone", !PhoneGate.naviStock());

        // --- the format
        long n = 1000000L, bt = 1765000000L;
        String b = " b" + bt;
        String[] badLines = {null, "", "stock", "stock ", "stock -5" + b, "stock 12a" + b, "phone " + n + b, "STOCK " + n + b, " stock " + n + b, "stock  " + n + b,
            "stock " + n + " x", "stock " + n + " b", "stock " + n + " b1x", "stock " + n + " " + bt, "stock 1234567890123456789" + b, "stock " + (n + 1) + b,
            "stock " + (n - PhoneGate.NAVI_STALE_MS - 1) + b, "stock " + n + b + "\n\n", "stock " + n,
            "stock " + n + " b" + (bt - PhoneGate.BOOT_SLACK_S - 1), "stock " + n + " b" + (bt + PhoneGate.BOOT_SLACK_S + 1), "stock " + n + b + " x"};
        boolean allBad = true;
        for (String s : badLines) {
            if (PhoneGate.naviLine(s, n, bt)) {
                allBad = false;
                System.out.println("  taken as stock: [" + s + "]");
            }
        }
        check("malformed, future, stale, another boot's and other lines are phone", allBad);
        check("good: \"stock <now> b<boot>\\n\", \"stock <now-8000> b<boot>\", the boot second within the slack", PhoneGate.naviLine("stock " + n + b + "\n", n, bt)
                && PhoneGate.naviLine("stock " + (n - 8000) + b, n, bt) && PhoneGate.naviLine("stock " + n + " b" + (bt + PhoneGate.BOOT_SLACK_S), n, bt)
                && PhoneGate.naviLine("stock " + n + " b" + (bt - PhoneGate.BOOT_SLACK_S), n, bt));
        // review 12-16 #5: the last boot ended while the stock won at uptime 3 600 000; this boot's uptime passes 3 604 000. Its own boot started later.
        check("review #5: a line the last boot left reads as phone once this boot's uptime passes it", !PhoneGate.naviLine("stock 3600000 b" + (bt - 3700), 3604000L, bt)
                && PhoneGate.naviLine("stock 3600000 b" + bt, 3604000L, bt));
        check("a boot second before 1970 (clock at 0 after a reset) still parses", PhoneGate.naviLine("stock " + n + " b-3", n, -3L));

        // --- a throwing environment: send (today)
        f = setup();
        f.file = f.line(f.now);
        f.props.put(PhoneGate.PROP_USER_OFF, "1");
        f.throwAll = true;
        boolean threw = false;
        boolean r = true;
        try {
            r = PhoneGate.off();
        } catch (Throwable t) {
            threw = true;
        }
        check("throwing property and file reads: off() false, nothing thrown", !threw && !r);

        System.out.println("PhoneGateTest: " + ok + " ok, " + bad + " bad");
    }
}

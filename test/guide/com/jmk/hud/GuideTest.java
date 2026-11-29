package com.jmk.hud;

/** jmk-autoplay-hud 0.3.6: GuideKind (every row of the kind table) and Guide (when a line is written) on the Mac JVM; test/check-scripts.sh runs it. */
public final class GuideTest {
    static int ok, bad;

    static void eq(String what, Object want, Object got) {
        if (want.equals(got)) {
            ok++;
        } else {
            bad++;
            System.out.println("FAIL  " + what + ": want " + want + ", got " + got);
        }
    }

    static String cp(int type) { return GuideKind.cp(type, 0, 0, 0, false); }

    static int lines(StringBuilder b) {
        int n = 0;
        for (int i = 0; i < b.length(); i++) if (b.charAt(i) == '\n') n++;
        return n;
    }

    public static void main(String[] a) {
        // ---- CarPlay: the iAP2 maneuver type
        eq("cp 1", "left", cp(1)); eq("cp 20", "left", cp(20));
        eq("cp 2", "right", cp(2)); eq("cp 21", "right", cp(21));
        eq("cp 3", "straight", cp(3)); eq("cp 5", "straight", cp(5));
        eq("cp 4", "uturn", cp(4)); eq("cp 18", "uturn", cp(18)); eq("cp 19", "uturn", cp(19)); eq("cp 26", "uturn", cp(26));
        eq("cp 6", "roundabout", cp(6)); eq("cp 7", "roundabout", cp(7));
        for (int t = 28; t <= 46; t++) {
            eq("cp " + t, "roundabout", cp(t));
            eq("cp exit " + t, t - 27, GuideKind.cpExit(t));
        }
        eq("cp exit of a left", 0, GuideKind.cpExit(1)); eq("cp exit 27", 0, GuideKind.cpExit(27)); eq("cp exit 47", 0, GuideKind.cpExit(47));
        eq("cp 8 right-hand, no angle", "off_right", GuideKind.cp(8, 0, 0, 0, false));
        eq("cp 8 left-hand, no angle", "off_left", GuideKind.cp(8, 1, 0, 0, false));
        eq("cp 8 angle -30", "off_left", GuideKind.cp(8, 0, 0, -30, true));
        eq("cp 8 angle 30", "off_right", GuideKind.cp(8, 1, 0, 30, true));
        eq("cp 8 angle 0 known, left-hand", "off_left", GuideKind.cp(8, 1, 0, 0, true));
        eq("cp 9", "on_ramp", cp(9));
        for (int t : new int[] { 10, 12, 24, 25, 27 }) eq("cp " + t, "arrive", cp(t));
        eq("cp 13", "keep_left", cp(13)); eq("cp 14", "keep_right", cp(14));
        for (int t : new int[] { 15, 16, 17 }) eq("cp " + t, "ferry", cp(t));
        eq("cp 22", "off_left", cp(22)); eq("cp 23", "off_right", cp(23));
        eq("cp 47", "sharp_left", cp(47)); eq("cp 48", "sharp_right", cp(48));
        eq("cp 49", "slight_left", cp(49)); eq("cp 50", "slight_right", cp(50));
        eq("cp 51", "change_hwy", cp(51)); eq("cp 52", "fork_left", cp(52)); eq("cp 53", "fork_right", cp(53));
        eq("cp 0", "none", cp(0)); eq("cp 11 (start)", "none", cp(11)); eq("cp 54", "none", cp(54)); eq("cp -1", "none", cp(-1));
        eq("cp 1 at a roundabout junction stays a left", "left", GuideKind.cp(1, 0, 1, 0, false));
        eq("cp 22 at a roundabout junction stays the exit", "off_left", GuideKind.cp(22, 0, 1, 0, false));
        // ---- Android Auto: event and side
        eq("aa 3 left", "slight_left", GuideKind.aa(3, 1)); eq("aa 3 right", "slight_right", GuideKind.aa(3, 2)); eq("aa 3 no side", "none", GuideKind.aa(3, 0));
        eq("aa 4 left", "left", GuideKind.aa(4, 1)); eq("aa 4 right", "right", GuideKind.aa(4, 2)); eq("aa 4 no side", "none", GuideKind.aa(4, 0));
        eq("aa 5 left", "sharp_left", GuideKind.aa(5, 1)); eq("aa 5 right", "sharp_right", GuideKind.aa(5, 2)); eq("aa 5 no side", "none", GuideKind.aa(5, 0));
        eq("aa 6", "uturn", GuideKind.aa(6, 0)); eq("aa 6 left", "uturn", GuideKind.aa(6, 1));
        eq("aa 7", "on_ramp", GuideKind.aa(7, 2));
        eq("aa 8 left", "off_left", GuideKind.aa(8, 1)); eq("aa 8 right", "off_right", GuideKind.aa(8, 2)); eq("aa 8 no side", "none", GuideKind.aa(8, 0));
        eq("aa 9 left", "fork_left", GuideKind.aa(9, 1)); eq("aa 9 right", "fork_right", GuideKind.aa(9, 2)); eq("aa 9 no side", "none", GuideKind.aa(9, 0));
        eq("aa 10", "merge", GuideKind.aa(10, 0));
        for (int e = 11; e <= 13; e++) eq("aa " + e, "roundabout", GuideKind.aa(e, 0));
        eq("aa 14", "straight", GuideKind.aa(14, 0));
        eq("aa 16", "ferry", GuideKind.aa(16, 0)); eq("aa 17", "ferry", GuideKind.aa(17, 0));
        eq("aa 19", "arrive", GuideKind.aa(19, 0));
        eq("aa 0", "none", GuideKind.aa(0, 2)); eq("aa 1 (depart)", "none", GuideKind.aa(1, 2)); eq("aa 15", "none", GuideKind.aa(15, 2)); eq("aa 99", "none", GuideKind.aa(99, 1));

        // ---- Guide: when a line is written (Near.clock set: no beat thread)
        StringBuilder out = new StringBuilder();
        Guide.sink = out;
        Near.clock = 1000;
        Guide.reset();
        eq("first update writes", true, Guide.note("cp", "right", 0, 300, 1000));
        eq("same, 4 m nearer, 0.1 s later: no line", false, Guide.note("cp", "right", 0, 296, 1100));
        eq("10 m nearer but under 1 s: no line", false, Guide.note("cp", "right", 0, 290, 1500));
        eq("10 m nearer, 1 s: line", true, Guide.note("cp", "right", 0, 290, 2100));
        eq("9 m nearer: no line", false, Guide.note("cp", "right", 0, 281, 3200));
        eq("the 5 s beat: line", true, Guide.note("cp", "right", 0, 281, 7200));
        eq("another kind at once", true, Guide.note("cp", "left", 0, 270, 7300));
        eq("another exit number at once", true, Guide.note("cp", "roundabout", 2, 270, 7400));
        eq("another phone at once", true, Guide.note("aa", "roundabout", 2, 270, 7500));
        eq("no distance (-1): nothing", false, Guide.note("aa", "roundabout", 2, -1, 7600));
        eq("a distance out of range: nothing", false, Guide.note("aa", "roundabout", 2, 100000, 7600));
        String s = out.toString();
        eq("first line", true, s.startsWith("EVT guide state=guiding proj=cp kind=right m=300 exit=0 seq="));
        eq("the exit line", true, s.contains("EVT guide state=guiding proj=cp kind=roundabout m=270 exit=2 seq="));
        eq("six lines so far", 6, lines(out));
        int with = 0;
        for (String l : s.split("\n")) if (l.contains(" seq=") && l.contains(" pid=")) with++;
        eq("seq and pid on each line", 6, with);
        Guide.end();
        eq("ended: one more line", 7, lines(out));
        eq("ended line", true, out.toString().contains("EVT guide state=ended proj=aa seq="));
        Guide.end();
        eq("ended twice: no second line", 7, lines(out));
        eq("guiding again after the end writes at once", true, Guide.note("aa", "left", 0, 100, 9000));
        eq("and its line is guiding", true, out.toString().endsWith("m=100 exit=0 seq=" + lastSeq(out) + " pid=" + android.os.Process.myPid() + "\n"));
        Guide.sink = null;
        Guide.reset();
        System.out.println(ok + " ok, " + bad + " bad");
        if (bad > 0) System.exit(1);
    }

    static String lastSeq(StringBuilder b) {
        String s = b.toString().trim();
        String l = s.substring(s.lastIndexOf('\n') + 1);
        int i = l.indexOf(" seq=") + 5;
        return l.substring(i, l.indexOf(' ', i));
    }
}

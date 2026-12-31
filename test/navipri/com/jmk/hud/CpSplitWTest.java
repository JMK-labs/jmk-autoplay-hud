package com.jmk.hud;

import java.util.ArrayList;
import java.util.List;









public final class CpSplitWTest {
    private static int ok, bad;

    private static void eq(String name, Object want, Object got) {
        if (String.valueOf(want).equals(String.valueOf(got))) ok++;
        else { bad++; System.out.println("FAIL " + name + ": want=" + want + " got=" + got); }
    }


    private static int[] stockPhysicalMm(double lcdMm, boolean splitOn) {
        if (lcdMm <= 0) return new int[] { 0, 0 };
        int fullMm = (int) lcdMm;
        int splitMm = fullMm >= 0xf3 ? (int) Math.floor(lcdMm * 0.6700000166893005d) : fullMm;
        int curMm = splitOn ? splitMm : fullMm;
        return new int[] { curMm, fullMm };
    }


    private static int simMu(boolean isWirelessCap, boolean splitOn, int widthPixels, double lcdMm) {
        int[] mm = stockPhysicalMm(lcdMm, splitOn);
        if (!CpSplitW.wirelessSkip(isWirelessCap, mm[0], mm[1]) && splitOn && widthPixels == 1920) {
            return 1280;
        }
        return widthPixels;
    }

    public static void main(String[] args) {
        final String[] propVal = {""};
        final boolean[] throwOnRead = {false};
        final List<String> logs = new ArrayList<String>();
        CpSplitW.env = new CpSplitW.Env() {
            @Override
            public String getProp(String key) {
                if (!CpSplitW.PROP_OFF.equals(key)) throw new AssertionError("unexpected prop: " + key);
                if (throwOnRead[0]) throw new RuntimeException("boom");
                return propVal[0];
            }
            @Override
            public void log(String line) { logs.add(line); }
        };


        CpSplitW.resetForTest(); logs.clear(); propVal[0] = "";
        eq("default ON: wireless-cap + split ON + 1920 + 292mm -> 1280", 1280, simMu(true, true, 1920, 292.0));
        eq("default ON: wireless-cap + split OFF + 1920 + 292mm -> 1920", 1920, simMu(true, false, 1920, 292.0));
        eq("default ON: wireless-cap + split ON + 800 + 292mm -> 800", 800, simMu(true, true, 800, 292.0));
        eq("default ON: no-wireless-cap + split ON + 1920 -> 1280", 1280, simMu(false, true, 1920, 292.0));
        eq("default ON: no-wireless-cap + split OFF + 1920 -> 1920", 1920, simMu(false, false, 1920, 292.0));


        int wiredVideoW = simMu(true, true, 1920, 292.0);
        int splitTouchW = 1280;
        eq("audit H2: wired CarPlay on carplay_wireless car has video width == split touch width (1280)", splitTouchW, wiredVideoW);



        CpSplitW.resetForTest(); logs.clear(); propVal[0] = "";
        int[] mm243 = stockPhysicalMm(243.648, true);
        eq("audit M1: 243.648mm produces mX=163, mY=243 (distinct)", "163/243", mm243[0] + "/" + mm243[1]);
        eq("audit M1: 243.648mm + split ON + 1920 -> 1280", 1280, simMu(true, true, 1920, 243.648));
        int[] mm242 = stockPhysicalMm(242.999, true);
        eq("audit M1: 242.999mm produces mX=242, mY=242 (equal)", "242/242", mm242[0] + "/" + mm242[1]);
        eq("audit M1: 242.999mm (<243mm, mX==mY) stays 1920 (no mismatch)", 1920, simMu(true, true, 1920, 242.999));
        eq("audit M1: unreadable LCD (0mm, mX==mY) stays 1920", 1920, simMu(true, true, 1920, 0.0));
        eq("audit M1: negative mm stays 1920", true, CpSplitW.wirelessSkip(true, -1, 243));


        CpSplitW.resetForTest(); logs.clear(); propVal[0] = "1";
        eq("kill-switch OFF: wireless-cap + split ON + 1920 -> 1920 (stock)", 1920, simMu(true, true, 1920, 292.0));
        eq("kill-switch OFF: repeat split ON does not re-log", 1920, simMu(true, true, 1920, 292.0));
        eq("kill-switch OFF: logged once", 1, logs.size());
        eq("kill-switch OFF: log says off", true, logs.get(0).contains("cp-split-w: off"));
        eq("kill-switch OFF: wireless-cap + split OFF + 1920 -> 1920", 1920, simMu(true, false, 1920, 292.0));
        eq("kill-switch OFF: no-wireless-cap + split ON + 1920 -> 1280 (stock untouched)", 1280, simMu(false, true, 1920, 292.0));


        propVal[0] = "0";
        eq("prop=0: ON -> 1280", 1280, simMu(true, true, 1920, 292.0));
        propVal[0] = "garbage";
        eq("prop=garbage: ON -> 1280", 1280, simMu(true, true, 1920, 292.0));


        throwOnRead[0] = true;
        eq("exception in env: fails safe to stock (1920)", 1920, simMu(true, true, 1920, 292.0));
        eq("exception in env: non-wireless-cap still returns 1280", 1280, simMu(false, true, 1920, 292.0));


        eq("prop name <= 31 bytes", true, CpSplitW.PROP_OFF.length() <= 31);

        System.out.println("CpSplitWTest: " + ok + " ok, " + bad + " bad");
        if (bad > 0) System.exit(1);
    }
}

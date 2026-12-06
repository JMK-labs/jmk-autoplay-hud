package com.jmk.hud;

import java.util.List;

/**
 * jmk-autoplay-hud 0.3.20: the glue TurnsOut puts on Turns (CarPlay): the near layout of a facility picture, the Turn line, the cp-pick line, and HudList (the HUD list frame resent
 * for a new distance). Word, Near and Leafia's facts are stubs the test sets (test/turnsout/stub); Turns, TurnsOut, EvtLine and HudList are the real classes.
 */
public final class TurnsOutTest {
    static int ok, bad;
    static final Object ROUTE = new Object();

    static void eq(String w, Object want, Object got) {
        if (String.valueOf(want).equals(String.valueOf(got))) ok++;
        else { bad++; System.out.println("FAIL " + w + ": want " + want + " got " + got); }
    }

    static String arr(int[] a) { return a == null ? "null" : a.length + ":" + a[0] + "/" + a[1]; }

    /** one CarPlay update: far icon through cpFar, near through cpNear, then cpSent; returns {far, near} */
    static int[] update(int[] facts, int fac, int table, int icon, int[] leafia, int meters) {
        com.leafia.kr.LeafiaCpStandard.FACTS = facts;
        Word.fac = fac;
        int far = TurnsOut.cpFar(null, null, ROUTE, table, icon);
        int[] near = TurnsOut.cpNear(leafia, facts);
        HudList.dist(meters);
        TurnsOut.cpSent(far, near == null ? far : near[0], near == null ? 0f : (float) near[1]);
        return new int[] { far, near == null ? -1 : near[0], near == null ? 0 : near[1] };
    }

    static String last(String prefix) {
        List<String> l = android.util.Log.LINES;
        for (int i = l.size() - 1; i >= 0; i--) if (l.get(i).startsWith(prefix)) return l.get(i);
        return null;
    }

    static int count(String prefix) {
        int n = 0;
        for (String s : android.util.Log.LINES) if (s.startsWith(prefix)) n++;
        return n;
    }

    public static void main(String[] a) {
        int[] leafia = { 13, 45 };
        // ---- the facility picture's near layout: the stock overpass / underpass display types, the side of the far picture
        int[][] fac = { { 81, 43 }, { 82, 44 }, { 84, 45 }, { 85, 46 }, { 87, 43 }, { 88, 44 }, { 90, 45 }, { 91, 46 } };
        for (int[] f : fac) {
            int[] r = update(new int[] { 50, 0, 0, 0, 0, 1, 300 }, f[0], 0, 66, new int[] { 13, 45 }, 300);
            eq("far " + f[0] + ": the far picture", f[0], r[0]);
            eq("far " + f[0] + ": the near layout", f[1] + "/0", r[1] + "/" + r[2]);
            eq("far " + f[0] + ": the Turn line", "cp type 50 side 0 junction 0 exit none state 1 -> far " + f[0] + " (facility) / near " + f[1] + " @0 (near-facility)",
                    last("Turn: ").substring(6));
        }
        // no Leafia layout: ours is there all the same (the facility picture is the maneuver)
        int[] r = update(new int[] { 3, 0, 0, 0, 0, 1, 300 }, 91, 0, 65, null, 300);
        eq("no Leafia layout, facility 91", "91/46", r[0] + "/" + r[1]);
        // the next update is no facility: Leafia's layout is back (the rule does not stay)
        int[] lf = new int[] { 13, 45 };
        com.leafia.kr.LeafiaCpStandard.FACTS = new int[] { 2, 0, 0, 0, 0, 1, 250 };
        Word.fac = 0;
        int far = TurnsOut.cpFar(null, null, null, 67, 67);
        int[] near = TurnsOut.cpNear(lf, com.leafia.kr.LeafiaCpStandard.FACTS);
        eq("after a facility: far", 67, far);
        eq("after a facility: Leafia's own layout, the same object", true, near == lf);
        // a facility picture with the word switch off is Word's business: facilityIcon 0 means no change at all
        r = update(new int[] { 50, 0, 0, 0, 0, 1, 300 }, 0, 0, 66, new int[] { 13, 45 }, 300);
        eq("no facility picture: far 66, near 13", "66/13", r[0] + "/" + r[1]);
        eq("no facility picture: Turn line near rule", true, last("Turn: ").endsWith("near 13 @45 (leafia)"));
        // a state without a maneuver (0): the number as it came, no near rule
        com.leafia.kr.LeafiaCpStandard.FACTS = new int[] { 50, 0, 0, 0, 0, 0, -1 };
        Word.fac = 81;
        eq("state 0: the number as it came", 66, TurnsOut.cpFar(null, null, null, 0, 66));

        // ---- the cp-pick line
        TurnsOut.pickForget();
        android.util.Log.LINES.clear();
        Near.idx = 9; Near.len = 3;
        HudList.reset();
        update(new int[] { 2, 0, 0, 0, 0, 1, 700 }, 0, 67, 67, null, 700);   // far 67, a new distance
        eq("cp-pick: first update", "EVT cp-pick idx=9 was=-1 n=3 type=2 far=67 hud=sent", last("EVT cp-pick").replaceAll(" seq=.*", ""));
        update(new int[] { 2, 0, 0, 0, 0, 1, 690 }, 0, 67, 67, null, 690);   // nothing changed: no line
        eq("cp-pick: unchanged update writes none", 1, count("EVT cp-pick"));
        Near.idx = 10;
        update(new int[] { 1, 0, 0, 0, 0, 1, 600 }, 0, 70, 70, null, 600);
        eq("cp-pick: the next maneuver", "EVT cp-pick idx=10 was=9 n=3 type=1 far=70 hud=sent", last("EVT cp-pick").replaceAll(" seq=.*", ""));
        Near.idx = 11;
        update(new int[] { 11, 0, 0, 0, 0, 1, 500 }, 0, 0, 8, null, 500);   // far 8: sendHud sends no id under 64
        eq("cp-pick: far under 64 (0.3.21: the HUD list is blanked)", "EVT cp-pick idx=11 was=10 n=3 type=11 far=8 hud=blank", last("EVT cp-pick").replaceAll(" seq=.*", ""));
        eq("cp-pick: a number line only (no road, no text)", true, last("EVT cp-pick").matches("EVT cp-pick idx=-?\\d+ was=-?\\d+ n=-?\\d+ type=\\d+ far=\\d+ hud=(sent|same|twin|blank) seq=\\d+ pid=\\d+"));
        TurnsOut.pickForget();
        update(new int[] { 2, 0, 0, 0, 0, 1, 90 }, 0, 67, 67, null, 90);
        eq("cp-pick: after a forget the previous index is -1 again", "EVT cp-pick idx=11 was=-1", last("EVT cp-pick").substring(0, 25));

        // ---- the HUD list frame: sent again once for each new distance
        HudList.reset();
        eq("HudList: no distance yet", false, HudList.force());
        HudList.dist(500);
        eq("HudList: a new distance forces", true, HudList.force());
        eq("HudList: the same distance does not force twice", false, HudList.force());
        HudList.dist(500);
        eq("HudList: the same distance again: stock's own comparison", false, HudList.force());
        HudList.dist(480);
        eq("HudList: pending shows it without taking it", true, HudList.pending());
        eq("HudList: pending twice", true, HudList.pending());
        eq("HudList: the next distance forces", true, HudList.force());
        HudList.dist(-1);
        eq("HudList: an update without a distance does not force", false, HudList.force());
        HudList.dist(480);
        eq("HudList: back to the distance of the last forced frame: no", false, HudList.force());
        HudList.dist(30);
        HudList.reset();
        eq("HudList: a reset forgets (no distance)", false, HudList.force());
        HudList.dist(30);
        eq("HudList: after a reset the same distance counts as new", true, HudList.force());

        if (bad == 0) System.out.println("turnsout: all " + ok + " passed");
        else System.out.println("turnsout: " + bad + " FAILED, " + ok + " passed");
        if (bad != 0) System.exit(1);
    }
}

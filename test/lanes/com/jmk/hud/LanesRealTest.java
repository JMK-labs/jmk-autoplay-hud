package com.jmk.hud;

import com.tcc.iap2.Iap2NotiMsg;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * jmk-autoplay-hud 0.3.10: the lane highlight rule on REAL data (GitHub #19). (1) The five real CarPlay lane messages of the fixture
 * test/fixtures/cp-lanes-raw-first.txt (Naver twice, then the TMAP / Kakao shape) go through RawLanes.decode and Lanes.laneValues: Naver
 * lanes must give the 0.3.9 bytes, the straight lanes without LaneAngle must have an arrow. (2) The real frames of two cars whose recommended
 * lane was blank (test/fixtures/lanes-blank-frames-CARCODE23-CARCODE24.txt: CARCODE23 = TMAP, CARCODE24 = Kakao Navi) are rebuilt lane by lane: no lane may be blank,
 * every lane that had an arrow keeps the 0.3.9 bytes. Run: java com.jmk.hud.LanesRealTest &lt;fixtures dir&gt;
 */
public final class LanesRealTest {
    static int ok, bad;

    static void check(String what, boolean good) {
        if (good) { ok++; } else { bad++; System.out.println("FAIL " + what); }
    }

    static byte[] hex(String h) {
        byte[] b = new byte[h.length() / 2];
        for (int k = 0; k < b.length; k++) b[k] = (byte) Integer.parseInt(h.substring(2 * k, 2 * k + 2), 16);
        return b;
    }

    static Iap2NotiMsg message(String line) {
        Iap2NotiMsg m = new Iap2NotiMsg();
        m.group = new Iap2NotiMsg.Iap2ObjGroup();
        for (String it : line.substring(line.indexOf(' ') + 1).split(" ")) {
            String[] p = it.split(":");
            int id = Integer.parseInt(p[0]), type = Integer.parseInt(p[1]);
            m.group.items.add(new Iap2NotiMsg.Iap2ObjItem(id, type, p.length > 3 ? hex(p[3]) : new byte[0]));
        }
        return m;
    }

    static List<String> lines(File f) throws Exception {
        List<String> l = new ArrayList<String>();
        BufferedReader r = new BufferedReader(new FileReader(f));
        for (String s; (s = r.readLine()) != null; ) if (s.length() > 0 && s.charAt(0) != '#') l.add(s);
        r.close();
        return l;
    }

    static boolean blank(int[] v) { return v == null || v[1] == 0; }

    public static void main(String[] a) throws Exception {
        File dir = new File(a[0]);
        // ---- (1) the five real messages
        List<String> raw = lines(new File(dir, "cp-lanes-raw-first.txt"));
        check("five distinct real messages", raw.size() == 5);
        for (int n = 0; n < raw.size(); n++) {
            int lanes = RawLanes.decode(message(raw.get(n)));
            check("message " + (n + 1) + " decodes (lanes " + lanes + ")", lanes >= 2);
            for (int k = 0; k < lanes; k++) {
                int[] now = Lanes.laneValues(RawLanes.status(k), RawLanes.angles(k), RawLanes.hl(k));
                int[] was = LanesTest.laneValues039(RawLanes.status(k), RawLanes.angles(k), RawLanes.hl(k));
                boolean hadAngles = RawLanes.angles(k) != null && RawLanes.angles(k).length > 0;
                if (n < 2) {
                    check("Naver message " + (n + 1) + " lane " + k + ": the 0.3.9 bytes, unchanged", Arrays.equals(now, was));
                } else if (hadAngles) {
                    int[] hl = RawLanes.hl(k);
                    boolean hlIn = hl == null || hl.length == 0;
                    for (int h : hl == null ? new int[0] : hl) for (int ang : RawLanes.angles(k)) if (h == ang) hlIn = true;
                    check("TMAP/Kakao message " + (n + 1) + " lane " + k + " (with angles): not blank", !blank(now));
                    if (hlIn) check("... and the 0.3.9 bytes when the highlight is one of its angles", Arrays.equals(now, was));
                } else {
                    check("TMAP/Kakao message " + (n + 1) + " lane " + k + " (no LaneAngle, status " + RawLanes.status(k) + "): was blank, now has its arrow", blank(was) && !blank(now));
                }
            }
        }
        // the exact values of the Kakao message (3rd line): lane 0 preferred straight-only, lane 1 good straight + right
        RawLanes.decode(message(raw.get(2)));
        int[] l0 = Lanes.laneValues(RawLanes.status(0), RawLanes.angles(0), RawLanes.hl(0)), l1 = Lanes.laneValues(RawLanes.status(1), RawLanes.angles(1), RawLanes.hl(1));
        check("Kakao message: lane 0 = blue straight (0x02, id 1)", l0[0] == 2 && l0[1] == 1 && l0[2] == 0);
        check("Kakao message: lane 1 = straight lit + right grey (0x0d, 16 / 18)", l1[0] == 0x0d && l1[1] == 16 && l1[2] == 18);
        // ---- (2) the real blank frames of CARCODE23 (TMAP) and CARCODE24 (Kakao)
        int frames = 0, lanesFixed = 0, lanesKept = 0, skipped = 0;
        int[] rep = { 0, 0, 45, 90, 135, 180, -135, -90, -45 };   // a representative angle per direction class 1..8
        for (String f : lines(new File(dir, "lanes-blank-frames-CARCODE23-CARCODE24.txt"))) {
            String[] w = f.split(" ");
            String[] ist = w[2].substring(4).split(","), iar = w[3].substring(4).split(","), oar = w[5].substring(4).split(",");
            boolean usable = true;
            for (int k = 0; k < ist.length; k++) {
                int arrow = Integer.parseInt(iar[k], 16), st = Integer.parseInt(ist[k]);
                if (st != 1 && st != 2 && st != 3) usable = false;
                if (arrow > 8) usable = false;   // a multi-direction glyph: its angles cannot be rebuilt from the id
            }
            if (!usable) { skipped++; continue; }
            frames++;
            for (int k = 0; k < ist.length; k++) {
                int arrow = Integer.parseInt(iar[k], 16), st = Integer.parseInt(ist[k]);
                int status = st == 3 ? 0 : st;   // Leafia's status byte 1 white / 2 blue / 3 grey -> the phone's 1 / 2 / 0
                boolean wasBlank = arrow == 0;
                int[] ang = wasBlank ? null : new int[] { rep[arrow] };
                int[] hl = wasBlank ? new int[] { 0 } : new int[] { 1000 };
                int[] now = Lanes.laneValues(status, ang, hl);
                check("frame lane not blank (" + w[0] + " " + w[1] + ")", !blank(now));
                if (wasBlank) lanesFixed++;
                else {
                    lanesKept++;
                    check("a lane that had an arrow keeps the 0.3.9 bytes (" + w[0] + ")", Arrays.equals(now, LanesTest.laneValues039(status, ang, hl)));
                }
            }
        }
        check("real frames used", frames >= 30);
        System.out.println("lanesreal: " + ok + " ok, " + bad + " bad (" + frames + " real frames, " + lanesFixed + " blank lanes fixed, " + lanesKept + " lanes with arrows unchanged, " + skipped + " frames with multi-direction glyphs skipped)");
        if (bad != 0) System.exit(1);
    }
}

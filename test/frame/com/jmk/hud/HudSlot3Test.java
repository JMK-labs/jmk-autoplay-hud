package com.jmk.hud;

import com.hkmc.cluster.NavigationCluster;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;

/**
 * jmk-autoplay-hud 0.7.1: the third picture of the HUD list frame (HudList.cp3Begin / cp3 / aa3 / frame, opt-in hud_slot3) on the Mac JVM; test/jvm/run-jvm.sh runs it.
 * Dipo is the bridge's sendHud as h41_wire wires it (cp3Begin first; the next picture of list[1]; cp3 with list[2]'s picture inside the next block; HudList.force at the
 * stock test; HudList.frame before HudF2Nul.padFrame). Gpm is sendHudList (aa3 comes from sendClusterAhead and stays). Ref is the stock frame with the 0.3.21 HudList rule.
 */
public final class HudSlot3Test {
    static int ok, bad;
    static long t = 100000L;
    static final HashMap<String, String> P = new HashMap<String, String>();

    static void eq(String what, Object want, Object got) {
        if (want == null ? got == null : want.equals(got)) ok++;
        else { bad++; System.out.println("FAIL  " + what + ": want " + want + ", got " + got); }
    }

    static void yes(String what, boolean b) { eq(what, true, b); }

    static byte[] frame(int type, int next, String road) throws Exception {
        byte[] r = road.getBytes("UTF-16LE");
        int n = Math.min(r.length, 78);
        byte[] f = new byte[n + 5];
        f[0] = (byte) 0xf2;
        f[1] = (byte) (next != 0 ? 2 : 1);
        f[2] = (byte) type;
        f[3] = (byte) next;
        System.arraycopy(r, 0, f, 5, n);
        return f;
    }

    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < Math.min(b.length, 6); i++) s.append(String.format("%02x ", b[i] & 0xff));
        return s.toString().trim();
    }

    /** one maneuver list entry: its picture and DistanceBetweenManeuver */
    static int[] m(int pic, int between) { return new int[] { pic, between }; }

    static final class Sim {
        final boolean ref, gpm;
        int hudType = -1, hudNext = 0, noted = -1, taken = -2;
        String hudRoad;
        final List<byte[]> frames = new ArrayList<byte[]>();
        final NavigationCluster cluster = new NavigationCluster();

        Sim(boolean ref, boolean gpm) { this.ref = ref; this.gpm = gpm; }

        boolean force() {
            if (!ref) return HudList.force();
            if (noted < 0 || noted == taken) return false;
            taken = noted;
            return true;
        }

        /** list = the maneuver list from the current one: [0] this, [1] the next, [2] the one after (picture, DistanceBetweenManeuver) */
        void cp(int pic, int[][] list, String road, int metres) throws Exception {
            if (ref) noted = metres; else HudList.dist(metres);
            if (!ref) HudList.cp3Begin();
            int p = Out.hudPic(cluster, pic, hudType);
            if (p < 0) { hudType = -1; return; }
            int next = 0;
            if (list.length > 1 && list[1][1] > 0) {
                next = list[1][0];
                if (!ref && list.length > 2 && list[2][1] > 0) HudList.cp3(list[2][0]);
            }
            send(p, next, road);
        }

        /** Android Auto: the ahead list arrives (sendClusterAhead): the next picture and the third */
        int aaNext;
        void ahead(int next, int third) {
            aaNext = next;
            if (!ref) HudList.aa3(third);
        }

        void aa(int pic, String road, int metres) throws Exception {
            if (ref) noted = metres; else HudList.dist(metres);
            int p = Out.hudPic(cluster, pic, hudType);
            if (p < 0) { hudType = -1; return; }
            send(p, aaNext, road);
        }

        void send(int p, int next, String road) throws Exception {
            String text = Out.hudText(road);
            if (!force() && hudType == p && hudNext == next && hudRoad != null && hudRoad.equals(text)) return;
            byte[] f = frame(p, next, text);
            if (!ref) {
                Out.hudSent(text);
                f = HudList.frame(f);
            }
            f = HudF2Nul.padFrame(f);
            frames.add(f);
            hudType = p;
            hudNext = next;
            hudRoad = text;
        }
    }

    static void cpDrive(Sim s) throws Exception {
        s.cp(70, new int[][] { m(70, 0) }, "A", 900);
        s.cp(70, new int[][] { m(70, 0), m(67, 120) }, "A", 800);                       // a next picture
        s.cp(70, new int[][] { m(70, 0), m(67, 120), m(65, 300) }, "A", 700);          // and a third
        s.cp(70, new int[][] { m(70, 0), m(67, 120), m(65, 300) }, "A", 700);          // same
        s.cp(70, new int[][] { m(70, 0), m(67, 120), m(69, 300) }, "A", 700);          // only the third changed
        s.cp(70, new int[][] { m(70, 0), m(67, 120), m(69, 0) }, "A", 700);            // third without its distance: none
        s.cp(70, new int[][] { m(70, 0), m(67, 0), m(69, 300) }, "A", 650);            // no next: no third either
        s.cp(67, new int[][] { m(67, 0), m(69, 300), m(65, 50) }, "B", 120);
        s.cp(8, new int[][] { m(8, 0), m(69, 300), m(65, 50) }, "B", 100);             // blank
        s.cp(69, new int[][] { m(69, 0), m(65, 50), m(72, 80) }, "C", 300);
    }

    static void aaDrive(Sim s) throws Exception {
        s.aa(70, "A", 900);
        s.ahead(67, 0);
        s.aa(70, "A", 800);
        s.ahead(67, 65);
        s.aa(70, "A", 700);
        s.aa(70, "A", 700);
        s.ahead(67, 69);
        s.aa(70, "A", 700);
        s.ahead(0, 69);
        s.aa(70, "A", 650);
        s.ahead(69, 65);
        s.aa(67, "B", 120);
    }

    static void fresh(boolean on) {
        HudList.testReset();
        P.clear();
        if (on) P.put(HudList.PROP_SLOT3, "1");
        NavigationCluster.CALLS.clear();
        t += 10000L;
    }

    static boolean same(List<byte[]> a, List<byte[]> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (!Arrays.equals(a.get(i), b.get(i))) return false;
        return true;
    }

    public static void main(String[] args) throws Exception {
        HudList.env = new HudList.Env() {
            public long now() { return t; }
            public String prop(String key) { String v = P.get(key); return v == null ? "" : v; }
        };
        yes("the switch name fits KitKat's 31 bytes", HudList.PROP_SLOT3.getBytes("UTF-8").length <= 31);
        eq("the switch name", "persist.gen5w.hud.slot3.on", HudList.PROP_SLOT3);

        // ---- switch off (absent, 0, junk), also with the keepalive on: the frames are the stock frames, byte for byte
        for (String v : new String[] { null, "0", "x" }) {
            for (boolean gpm : new boolean[] { false, true }) {
                fresh(false);
                if (v != null) P.put(HudList.PROP_SLOT3, v);
                Sim r = new Sim(true, gpm), s = new Sim(false, gpm);
                if (gpm) { aaDrive(r); HudList.testReset(); aaDrive(s); } else { cpDrive(r); HudList.testReset(); cpDrive(s); }
                yes("off (" + v + ", " + (gpm ? "aa" : "cp") + "): the stock frames (" + r.frames.size() + ")", same(r.frames, s.frames));
                eq("off (" + v + ", " + (gpm ? "aa" : "cp") + "): no third sent", 0, HudList.s3Sends());
            }
        }
        // HudList.frame with the switch off hands back the very array
        fresh(false);
        HudList.cp3(65);
        byte[] f2 = frame(70, 67, "A");
        yes("off: frame() gives back the same array", HudList.frame(f2) == f2);

        // ---- switch on, CarPlay
        fresh(true);
        Sim s = new Sim(false, false);
        cpDrive(s);
        List<String> h = new ArrayList<String>();
        for (byte[] f : s.frames) h.add(hex(f));
        eq("cp on: the frames", Arrays.asList(
                "f2 01 46 00 00 41",       // A, no next
                "f2 02 46 43 00 41",       // next 67
                "f2 03 46 43 41 41",       // third 65 in byte 4, count 3
                "f2 03 46 43 45 41",       // only the third changed: sent again
                "f2 02 46 43 00 41",       // the third lost its distance: count 2 again
                "f2 01 46 00 00 41",       // no next: no third
                "f2 03 43 45 41 42",       // B: next 69, third 65
                "f2 03 45 41 48 43"        // after the blank, C: next 65, third 72
        ), h);
        eq("cp on: the same update twice sends once", 8, s.frames.size());
        eq("cp on: frames with a third picture", 4, HudList.s3Sends());
        yes("cp on: the frame length is the stock one (5 + the road)", s.frames.get(2).length == frame(70, 67, "A").length);

        // ---- switch on, Android Auto (the third comes with the ahead list and stays, as the stock next does)
        fresh(true);
        s = new Sim(false, true);
        aaDrive(s);
        h.clear();
        for (byte[] f : s.frames) h.add(hex(f));
        eq("aa on: the frames", Arrays.asList(
                "f2 01 46 00 00 41",
                "f2 02 46 43 00 41",
                "f2 03 46 43 41 41",
                "f2 03 46 43 45 41",
                "f2 01 46 00 00 41",       // no next: no third
                "f2 03 43 45 41 42"
        ), h);

        // ---- with HudF2Nul on: the NUL goes after the road, byte 4 stays the third
        fresh(true);
        P.put(HudF2Nul.PROP_ON, "1");
        HudF2Nul.setPropSource(new HudF2Nul.PropSource() { public String get(String k) { String v = P.get(k); return v == null ? "" : v; } });
        s = new Sim(false, false);
        s.cp(70, new int[][] { m(70, 0), m(67, 120), m(65, 300) }, "A", 700);
        byte[] last = s.frames.get(0);
        eq("with f2nul: header kept, NUL after the road", "f2 03 46 43 41 41", hex(last));
        eq("with f2nul: two more bytes", frame(70, 67, "A").length + 2, last.length);
        HudF2Nul.resetForTest();

        // ---- the switch turned off mid-route: the next frame is the stock one again (a change of the third alone no longer forces)
        fresh(true);
        s = new Sim(false, false);
        s.cp(70, new int[][] { m(70, 0), m(67, 120), m(65, 300) }, "A", 700);
        P.put(HudList.PROP_SLOT3, "0");
        t += 3000;
        s.cp(70, new int[][] { m(70, 0), m(67, 120), m(69, 300) }, "A", 700);
        eq("switched off: a third-only change is not sent", 1, s.frames.size());
        s.cp(70, new int[][] { m(70, 0), m(67, 120), m(69, 300) }, "A", 600);
        eq("switched off: the next frame is the stock frame", "f2 02 46 43 00 41", hex(s.frames.get(1)));

        // ---- nothing throws
        fresh(true);
        yes("frame(null) is null", HudList.frame(null) == null);
        byte[] blank = { (byte) 0xf2, 0 };
        HudList.cp3(65);
        yes("a blank goes through as it is", HudList.frame(blank) == blank);
        byte[] odd = { 1, 2, 3, 4, 5, 6 };
        yes("not a 0xF2 frame: as it is", HudList.frame(odd) == odd);
        HudList.cp3(300);
        byte[] g = frame(70, 67, "A");
        yes("a picture over 255 is no third", HudList.frame(g) == g);
        HudList.cp3(12);
        yes("a picture under 64 is no third", HudList.frame(g) == g);

        System.out.println("hudslot3: " + ok + " ok, " + bad + " bad");
    }
}

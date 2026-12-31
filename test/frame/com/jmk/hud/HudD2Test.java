package com.jmk.hud;

import com.hkmc.cluster.NavigationCluster;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;






public final class HudD2Test {
    static int ok, bad;
    static long t = 100000L;
    static final HashMap<String, String> P = new HashMap<String, String>();

    static void eq(String what, Object want, Object got) {
        if (want == null ? got == null : want.equals(got)) ok++;
        else { bad++; System.out.println("FAIL  " + what + ": want " + want + ", got " + got); }
    }

    static void yes(String what, boolean b) { eq(what, true, b); }


    static String bytes(int[] a) {
        int[] b = { (a[0] & 0xf) << 4 | (a[1] & 0xf), (a[2] & 0xff00) >> 8, a[2] & 0xff, (a[3] & 0xf) << 4 | (a[4] & 0xf), (a[5] & 0xff00) >> 8, a[5] & 0xff,
                (a[6] & 0xf) << 4 | (a[7] & 0xf), (a[8] & 0xff00) >> 8, a[8] & 0xff };
        StringBuilder s = new StringBuilder();
        for (int x : b) s.append(String.format("%02x ", x));
        return s.toString().trim();
    }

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

    static final class Sim {
        final boolean ref;
        int hudType = -1, hudNext = 0, aaNext;
        String hudRoad;
        final List<String> d2c = new ArrayList<String>();
        final NavigationCluster cluster = new NavigationCluster();

        Sim(boolean ref) { this.ref = ref; }


        void cp(int pic, int nextPic, int between, String road, float dist, int unit) throws Exception {
            if (!ref) HudList.cp3Begin();
            int p = Out.hudPic(cluster, pic, hudType);
            if (p < 0) hudType = -1;
            else {
                int next = 0;
                if (between > 0) {
                    next = nextPic;
                    if (!ref) HudList.cpNext(between);
                }
                list(p, next, road);
            }
            dist(dist, unit);
        }


        void ahead(int nextPic, int metres) {
            if (nextPic == 0) return;
            aaNext = nextPic;
            if (!ref) { HudList.aaNext(metres); HudList.aa3(0); }
        }

        void aa(int pic, String road, float dist, int unit) throws Exception {
            int p = Out.hudPic(cluster, pic, hudType);
            if (p < 0) hudType = -1;
            else list(p, aaNext, road);
            dist(dist, unit);
        }

        void list(int p, int next, String road) throws Exception {
            String text = Out.hudText(road);
            if (!(ref ? false : HudList.force()) && hudType == p && hudNext == next && hudRoad != null && hudRoad.equals(text)) return;
            byte[] f = frame(p, next, text);
            if (!ref) { Out.hudSent(text); f = HudList.frame(f); }
            HudF2Nul.padFrame(f);
            hudType = p;
            hudNext = next;
            hudRoad = text;
        }


        void dist(float f, int unit) {
            int whole = Math.min((int) f, 0xfff);
            int tenths = 0;
            if (unit == 1 || unit == 2) tenths = Math.max(0, Math.min(9, (int) ((f - whole) * 10f + 0.5f)));
            int u2 = 0, f2 = 0, i2 = 0;
            if (!ref) { u2 = HudList.d2u(unit); f2 = HudList.d2f(); i2 = HudList.d2i(); }
            d2c.add(bytes(new int[] { unit, tenths, whole, u2, f2, i2, 0, 0, 0 }));
        }
    }

    static void cpDrive(Sim s) throws Exception {
        s.cp(70, 0, 0, "A", 900, 0);
        s.cp(70, 67, 120, "A", 800, 0);
        s.cp(70, 67, 120, "A", 700, 0);
        s.cp(70, 67, 2350, "A", 1.6f, 1);
        s.cp(8, 67, 120, "B", 100, 0);
        s.cp(69, 65, 50, "C", 300, 2);
        s.cp(69, 65, 999, "C", 300, 0);
        s.cp(69, 65, 5000000, "C", 300, 0);
    }

    static void aaDrive(Sim s) throws Exception {
        s.aa(70, "A", 900, 0);
        s.ahead(67, 450);
        s.aa(70, "A", 800, 0);
        s.aa(70, "A", 700, 0);
        s.ahead(67, 1049);
        s.aa(70, "A", 600, 0);
        s.aa(8, "A", 500, 0);
    }

    static void fresh(boolean on) {
        HudList.testReset();
        P.clear();
        if (on) P.put(HudList.PROP_DIST2, "1");
        NavigationCluster.CALLS.clear();
        t += 10000L;
    }

    public static void main(String[] args) throws Exception {
        HudList.env = new HudList.Env() {
            public long now() { return t; }
            public String prop(String key) { String v = P.get(key); return v == null ? "" : v; }
        };
        yes("the switch name fits KitKat's 31 bytes", HudList.PROP_DIST2.getBytes("UTF-8").length <= 31);
        eq("the switch name", "persist.gen5w.hud.dist2.on", HudList.PROP_DIST2);


        for (String v : new String[] { null, "0", "x" }) {
            for (int aa = 0; aa < 2; aa++) {
                fresh(false);
                if (v != null) P.put(HudList.PROP_DIST2, v);
                P.put(HudList.PROP_SLOT3, "1");
                P.put(HudList.PROP_KA, "1");
                Sim r = new Sim(true), s = new Sim(false);
                if (aa == 1) { aaDrive(r); aaDrive(s); } else { cpDrive(r); cpDrive(s); }
                eq("off (" + v + (aa == 1 ? ", aa" : ", cp") + "): the stock 0x2C frames", r.d2c, s.d2c);
                eq("off (" + v + (aa == 1 ? ", aa" : ", cp") + "): no point 2 sent", 0, HudList.d2Sends());
            }
        }


        fresh(true);
        Sim s = new Sim(false);
        cpDrive(s);
        eq("cp on: the 0x2C frames", Arrays.asList(
                "00 03 84 00 00 00 00 00 00",
                "00 03 20 00 00 78 00 00 00",
                "00 02 bc 00 00 78 00 00 00",
                "16 00 01 14 00 02 00 00 00",
                "00 00 64 00 00 00 00 00 00",
                "20 01 2c 00 00 00 00 00 00",
                "00 01 2c 00 03 e7 00 00 00",
                "00 01 2c 19 0f ff 00 00 00"
        ), s.d2c);
        eq("cp on: frames with point 2", 5, HudList.d2Sends());


        fresh(true);
        s = new Sim(false);
        aaDrive(s);
        eq("aa on: the 0x2C frames", Arrays.asList(
                "00 03 84 00 00 00 00 00 00",
                "00 03 20 00 01 c2 00 00 00",
                "00 02 bc 00 01 c2 00 00 00",
                "00 02 58 10 00 01 00 00 00",
                "00 01 f4 00 00 00 00 00 00"
        ), s.d2c);


        fresh(true);
        s = new Sim(false);
        s.ahead(67, 450);
        s.aa(70, "A", 800, 0);
        HudList.reset();
        s.dist(700, 0);
        eq("reset: point 2 zero", "00 02 bc 00 00 00 00 00 00", s.d2c.get(1));


        fresh(true);
        s = new Sim(false);
        s.cp(70, 67, 120, "A", 800, 0);
        eq("d2i after a frame with point 2", 120, HudList.d2i());
        P.put(HudList.PROP_DIST2, "0");
        t += 3000;
        s.dist(700, 0);
        eq("switched off: point 2 zero at once (after the 3 s read)", "00 02 bc 00 00 00 00 00 00", s.d2c.get(1));
        eq("switched off: d2i 0", 0, HudList.d2i());


        fresh(true);
        HudList.cpNext(-5);
        eq("negative metres: none", 0, HudList.d2u(0));
        HudList.cpNext(Integer.MAX_VALUE);
        HudList.frame(frame(70, 67, "A"));
        eq("huge metres: km capped", 1, HudList.d2u(0));
        eq("huge metres: whole 4095", 4095, HudList.d2i());
        eq("huge metres: tenths 9", 9, HudList.d2f());

        System.out.println("hudd2: " + ok + " ok, " + bad + " bad");
    }
}

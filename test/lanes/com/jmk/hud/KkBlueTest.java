package com.jmk.hud;

import java.util.Arrays;
import java.util.Random;

/**
 * hud_kkblue (Lanes.goodAsPreferred, PROCESS-FLOWS 6b): the 1 lanes of a message with 0 and 1 and no 2 drawn blue, only for the one app; on
 * as shipped (the property empty), "1" = off; the lane log keeps the app's own values; anything else byte for byte the frame without the switch.
 */
public final class KkBlueTest {
    static int ok, bad;

    static void check(String what, boolean c) {
        if (c) ok++;
        else { bad++; System.out.println("FAIL " + what); }
    }

    static final int[][] ANG = { { 0 }, { 0, 90 }, { -90 }, { 90 }, { 0, -90 }, null, { 180, -90 }, { -90, 0, 90 }, { 45 }, { 0, 45, 90, -90 } };
    static final int[][] HL = { { 0 }, { 90 }, { -90 }, null, { 1000 }, { 0, 90 } };
    static final String KK = "x06e80903";

    static byte[] blank(int n) {
        byte[] f = new byte[81];
        f[0] = (byte) 0xf1;
        f[1] = (byte) n;
        f[2] = 0x5a;
        f[0x43] = 0x11;
        return f;
    }

    /** the frame for the lanes, with the switch and the app given */
    static byte[] frame(boolean on, String app, int[] st, int[][] a, int[][] h) throws Exception {
        android.os.SystemProperties.set(Lanes.PROP_KKBLUE_OFF, on ? "" : "1");
        set("kkAt", Long.valueOf(Long.MIN_VALUE));
        java.lang.reflect.Field f = Evt.class.getDeclaredField("app");
        f.setAccessible(true);
        f.set(null, app);
        Lanes.begin();
        for (int k = 0; k < st.length; k++) Lanes.record(st[k], a[k], h[k]);
        byte[] b = blank(st.length);
        Lanes.patch(b);
        return b;
    }

    static void set(String field, Object v) throws Exception {
        java.lang.reflect.Field f = Lanes.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(null, v);
    }

    static String colours(byte[] f) {
        StringBuilder b = new StringBuilder();
        for (int k = 0; k < f[1]; k++) b.append(k == 0 ? "" : ",").append(Integer.toHexString(f[3 + k] & 0xff));
        return b.toString();
    }

    public static void main(String[] x) throws Exception {
        int[] s = { 0 }, l = { -90 }, r = { 90 }, sr = { 0, 90 };
        int[][] a = { l, s, s, sr }, h = { l, s, s, s };
        check("property name at most 31 bytes", Lanes.PROP_KKBLUE_OFF.length() <= 31);

        byte[] off = frame(false, KK, new int[] { 0, 1, 1, 1 }, a, h);
        check("off: the good lanes white, the not good one grey: " + colours(off), "3,1,1,d".equals(colours(off)));
        byte[] on = frame(true, KK, new int[] { 0, 1, 1, 1 }, a, h);
        check("on: the good lanes blue, the arrow off the route stays grey: " + colours(on), "3,2,2,e".equals(colours(on)));
        check("on: the lane log has the app's own values, not the blue ones", com.leafia.kr.LeafiaLane.note.equals(" lanes n=4 [03:7/0/0 01:1/0/0 01:1/0/0 0d:16/18/0]")
                && "3,1,1,d".equals(colours(com.leafia.kr.LeafiaLane.after)));
        check("on: a lane that is neither 0 nor 1 keeps its white", "3,2,1".equals(colours(frame(true, KK, new int[] { 0, 1, -1 }, a, h))));

        // the comparison (6y.5) reads the app's own values: the recommended and the usable lanes are its white ones, not blue
        android.os.SystemProperties.set(CpShadow.PROP_ON, "1");
        CpDist.onManeuverUpdate(1, 2, 900);
        CpDist.onRouteUpdate(1, 5000, 400, 1);
        set("shAt", Long.valueOf(Long.MIN_VALUE));
        CpShadow.resetForTest();
        check("on: painted with the comparison on too", "3,2,2,1".equals(colours(frame(true, KK, new int[] { 0, 1, 1, -1 }, new int[][] { l, s, s, s }, new int[][] { l, s, s, s }))));
        String cur = android.os.SystemProperties.get(CpShadow.KEY_CPCUR);
        check("on: the comparison got lanes 1..3 as the app's white lanes (the painted frame would give 1 and 2): " + cur, cur.endsWith(";4;14;14"));
        android.os.SystemProperties.set(CpShadow.PROP_ON, "");
        set("shAt", Long.valueOf(Long.MIN_VALUE));

        // every other message, app or switch: byte for byte the frame without the switch
        Random rnd = new Random(1224);
        String[] apps = { KK, "tmap", "x51ada357", "naver-maps", "x17c1fa81", "unknown", "?" };
        int same = 0, blue = 0, wrong = 0, glyph = 0;
        for (int i = 0; i < 60000; i++) {
            int n = 1 + rnd.nextInt(8);
            int[] st = new int[n];
            int[][] an = new int[n][], hl = new int[n][];
            boolean z = false, o = false, t = false;
            for (int k = 0; k < n; k++) {
                st[k] = rnd.nextInt(20) == 0 ? -1 : rnd.nextInt(i % 2 == 0 ? 3 : 2);
                an[k] = ANG[rnd.nextInt(ANG.length)];
                hl[k] = HL[rnd.nextInt(HL.length)];
                z |= st[k] == 0;
                o |= st[k] == 1;
                t |= st[k] == 2;
            }
            String app = apps[rnd.nextInt(3) == 0 ? 0 : rnd.nextInt(apps.length)];
            byte[] f0 = frame(false, app, st, an, hl), f1 = frame(true, app, st, an, hl);
            if (KK.equals(app) && z && o && !t) {
                blue++;
                for (int k = 0; k < n; k++) {
                    int w = f0[3 + k] & 0xff, want = w;
                    if (st[k] == 1) for (int j = 0; j < 3; j++) if (((w >> (2 * j)) & 3) == 1) want = (want & ~(3 << (2 * j))) | (2 << (2 * j));
                    if (want != (f1[3 + k] & 0xff)) wrong++;
                    f1[3 + k] = f0[3 + k];
                }
                if (!Arrays.equals(f0, f1)) glyph++;   // nothing but the colours
            } else if (Arrays.equals(f0, f1)) same++;
            else wrong++;
        }
        check("random messages: " + same + " others the same bytes, " + blue + " with 0 and 1 and no 2: only white -> blue of the 1 lanes (" + wrong + " wrong, " + glyph + " other bytes)",
                wrong == 0 && glyph == 0 && blue > 2000 && same > 20000);
        System.out.println("KkBlueTest: " + ok + " ok, " + bad + " bad");
        if (bad > 0) System.exit(1);
    }
}

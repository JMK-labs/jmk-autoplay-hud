package com.jmk.hud;

/** jmk-autoplay-hud 0.3.17: run on an Android 19 emulator by test/vals/run-vals.sh: the real SystemProperties, the real Vals: what the six slots read as. Prints one line. */
public final class ValsDevTest {
    public static void main(String[] args) {
        Vals.connect();
        Vals.guidance();
        Vals.A a = Vals.a();
        Vals.L l = Vals.l();
        Vals.R r = Vals.r();
        Vals.S s = Vals.s();
        Vals.W w = Vals.w();
        System.out.println("DEV a=" + (a == null ? "-" : a.width + "/" + a.dpi) + " l=" + (l == null ? "-" : l.wait + "/" + l.lead) + " r=" + (r == null ? "-" : r.near + "/" + (r.on ? 1 : 0)) + " s=" + (s == null ? "-" : String.valueOf(s.fixed))
                + " w=" + (w == null ? "-" : w.angle + "/" + w.cpType.length + "/" + w.words[0].length()));
    }
}

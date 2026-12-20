package com.jmk.hud;
/** the facility picture of the maneuver being handled, as the test sets it (fac: CarPlay; aafac: Android Auto, 0 = hud_aafac off or no facility) */
public class Word {
    public static int fac, aafac;
    public static int facilityIcon() { return fac; }
    public static int aaFacilityIcon(int event, int side) { return aafac; }
    /** 0.7.1 (hud_aape14): the real Word.aaType's rows the AA PE14 test uses (FORK / OFF_RAMP / STRAIGHT and their sides; test/word checks the real one) */
    static int aaType(int event, int side) {
        boolean l = side == Turns.LEFT, r = side == Turns.RIGHT;
        switch (event) {
            case 14: return l ? 13 : r ? 14 : 3;
            case Turns.AA_FORK: return l ? 13 : r ? 14 : -1;
            case Turns.AA_OFF_RAMP: return l ? 22 : r ? 23 : 8;
            default: return -1;
        }
    }
}

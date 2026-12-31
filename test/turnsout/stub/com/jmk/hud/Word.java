package com.jmk.hud;

public class Word {
    public static int fac, aafac;
    public static int facilityIcon() { return fac; }
    public static int aaFacilityIcon(int event, int side) { return aafac; }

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

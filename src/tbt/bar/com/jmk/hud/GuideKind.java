package com.jmk.hud;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */









final class GuideKind {
    private GuideKind() { }


    static String cp(int type, int side, int junction, int angle, boolean known) {
        if (type >= 28 && type <= 46) return "roundabout";
        switch (type) {
            case 1: case 20: return "left";
            case 2: case 21: return "right";
            case 3: case 5: return "straight";
            case 4: case 18: case 19: case 26: return "uturn";
            case 6: case 7: return "roundabout";
            case 8: {
                boolean left = known ? (angle < 0 || (angle == 0 && side == 1)) : side == 1;
                return left ? "off_left" : "off_right";
            }
            case 9: return "on_ramp";
            case 10: case 12: case 24: case 25: case 27: return "arrive";
            case 13: return "keep_left";
            case 14: return "keep_right";
            case 15: case 16: case 17: return "ferry";
            case 22: return "off_left";
            case 23: return "off_right";
            case 47: return "sharp_left";
            case 48: return "sharp_right";
            case 49: return "slight_left";
            case 50: return "slight_right";
            case 51: return "change_hwy";
            case 52: return "fork_left";
            case 53: return "fork_right";
            default: return "none";
        }
    }


    static int cpExit(int type) {
        return type >= 28 && type <= 46 ? type - 27 : 0;
    }


    static String aa(int event, int side) {
        boolean l = side == 1, r = side == 2;
        switch (event) {
            case 3: return l ? "slight_left" : r ? "slight_right" : "none";
            case 4: return l ? "left" : r ? "right" : "none";
            case 5: return l ? "sharp_left" : r ? "sharp_right" : "none";
            case 6: return "uturn";
            case 7: return "on_ramp";
            case 8: return l ? "off_left" : r ? "off_right" : "none";
            case 9: return l ? "fork_left" : r ? "fork_right" : "none";
            case 10: return "merge";
            case 11: case 12: case 13: return "roundabout";
            case 14: return "straight";
            case 16: case 17: return "ferry";
            case 19: return "arrive";
            default: return "none";
        }
    }
}

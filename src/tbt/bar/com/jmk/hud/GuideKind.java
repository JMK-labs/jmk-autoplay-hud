package com.jmk.hud;

/**
 * jmk-autoplay-hud 0.3.6 (AGPL-3.0, as this package; JMK's own code). The word for the turn the phone's navigation says is next, one vocabulary for CarPlay and Android Auto: the JMK
 * MAP menu writes the Korean sentence from it. No Android in it (test/guide runs it on the JVM, every row below).
 *
 * Tokens: left right straight uturn slight_left slight_right sharp_left sharp_right roundabout off_left off_right on_ramp keep_left keep_right change_hwy fork_left fork_right
 * merge arrive ferry none.
 * CarPlay: iAP2 maneuver type (and the junction type, the exit angle when the phone gave one, the driving side).
 * Android Auto: NavigationNextTurnEvent event (3 slight, 4 turn, 5 sharp, 6 u-turn, 7 on-ramp, 8 off-ramp, 9 fork, 10 merge, 11-13 roundabout, 14 straight, 16-17 ferry, 19 destination)
 * and its side (1 left, 2 right). A side-less turn is "none": nothing is guessed. Nothing here ever throws.
 */
final class GuideKind {
    private GuideKind() { }

    /** CarPlay: the token; angle is only read when known (degrees, negative is left) */
    static String cp(int type, int side, int junction, int angle, boolean known) {   // junction: kept for the signature of the facts (a roundabout is named by its own types)
        if (type >= 28 && type <= 46) return "roundabout";     // exit 1..19 of a roundabout
        switch (type) {
            case 1: case 20: return "left";
            case 2: case 21: return "right";
            case 3: case 5: return "straight";
            case 4: case 18: case 19: case 26: return "uturn";
            case 6: case 7: return "roundabout";
            case 8: {                                          // exit ramp: by its angle, else by the driving side (left-hand traffic exits left)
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

    /** CarPlay: the exit number of a roundabout (type 28..46 is exit 1..19), else 0 */
    static int cpExit(int type) {
        return type >= 28 && type <= 46 ? type - 27 : 0;
    }

    /** Android Auto: the token */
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

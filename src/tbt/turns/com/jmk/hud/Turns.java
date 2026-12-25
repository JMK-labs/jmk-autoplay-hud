package com.jmk.hud;

/**
 * jmk-autoplay-hud 0.1.34 (AGPL-3.0, as this package): which turn picture the cluster and the HUD get for a maneuver
 * of the phone, where the stock Korean navigation's numbers differ from the ones the patched HKMC_GPM (Android Auto)
 * and HKMC_DiPO (CarPlay) builds carried so far. No Android in it (the hooks' side is TurnsOut; test/turns runs this
 * class on the JVM, every row of the tables below).
 *
 * Two pictures exist: the far icon (the small turn icon of the turn frame, also the HUD list's) and the near layout
 * (display 13 turn point with a direction, 17 / 18 expressway exit right / left, ... sent inside the window D).
 *
 * Android Auto (event, side: 1 left, 2 right):
 *   far   ON_RAMP  right / left / none   173 / 174 / 172 -> 66 / 71 / 65     (0.3.22: the far picture follows the near layout's direction, angleFar; before: 161 / 162 / 160)
 *         FORK     right / left          173 / 174 -> 66 / 71                   (0.3.22; before: as the manager's, 173 / 174)
 *         OFF_RAMP right / left / none    81 /  82 /  86 -> 164 / 165 / 163   (expressway exit; 81 / 82 are the stock
 *                                                                              overpass / ground divergence pictures)
 *   near  ON_RAMP  right / left / none   none -> 13 at 45 / 315 / 0 degrees   (a ramp reads as a 45 degree arrow)
 *         FORK     right / left          25 (Y) -> 13 at 22.5 / 337.5 degrees, side-street bits 3 / 16386 (the way
 *                                        out and the other road: right fork bits 1 and 0, left fork bits 14 and 1)
 *         ROUNDABOUT_EXIT 12 / ROUNDABOUT_ENTER_AND_EXIT 13, any side: 33 (side 1) / 32 -> 32 at the far picture's direction
 *                                        (0.6.3: 32 is the counter-clockwise picture of right-hand traffic, 33 the
 *                                        clockwise one of left-hand traffic; Leafia drew 33 when the phone said side 1, which most
 *                                        Korean apps send; every HUD profile is Korean, right-hand traffic)
 * CarPlay (iAP2 maneuver type, driving side, junction type, exit angle):
 *   far   0.3.22: on-ramp 9 at an intersection-free spot and change expressway 52 / 53 follow the near layout's direction: 9 -> angleFar(exit angle), 52 / 53 -> 71 / 66;
 *         the stock table's own numbers where the build had others: on-ramp 9 172 -> 160 (only with an intersection), expressway exit left / right
 *         22 / 23 82 / 81 -> 165 / 164, left-hand traffic roundabout rows 96..107 -> 192..203;
 *         where the stock table has no row: an exit with an angle (near 17 / 18) 81 / 82 -> 164 / 165, exit 8 or
 *         change expressway 51 without one -> 163, keep left / right 13 / 14 174 / 173 -> 71 / 66, a left / right /
 *         sharp / slight turn (1, 2, 47-50) at an angle the table does not list -> slight up to 67 degrees, turn up
 *         to 112, sharp past that (a type that says sharp or slight keeps that), anything else the build left without
 *         a number -> a number by type or angle, 8 (no icon) at the least: the previous arrow never stays.
 *   near  on-ramp 9: none -> 13 at the exit angle (0 without one); change expressway 52 / 53: none -> 13 at 338 / 22 degrees (0.3.22, as Android Auto's fork; 0.3.4 to 0.3.21: 25 (the fork) at
 *         270 / 90, the pick of an AGPL-3.0 Korean-firmware mod code base, 0.9.3 generation); 51: none -> 17 / 18 by its angle.
 *
 * Ported from an AGPL-3.0 Korean-firmware mod code base (turn pictures, 2.4.8 generation),
 * AGPL-3.0: the Android Auto ramp type, the near display and other-road bit, which rows the stock
 * table has, the banded turn, the fallback icon, the roundabout icon, the near display.
 * Ported, adapted: the
 * method, not its code; it sits on Leafia's turn code (it only changes what is listed above), directions are degrees
 * as Leafia's frames carry them, the window D is Near's (0.1.33). The stock numbers themselves are the car's own
 * (stock HKMC_DiPO table; the Korean stock GPM manager of other models for Android Auto's ramps).
 *
 * Nothing here ever throws.
 */
public final class Turns {
    private Turns() {
    }

    // ------------------------------------------------------------------------------------------------ Android Auto
    /** Android Auto's maneuver events and sides (NavigationNextTurnEvent) */
    static final int AA_ON_RAMP = 7, AA_OFF_RAMP = 8, AA_FORK = 9, AA_MERGE = 10, AA_ROUND_EXIT = 12, AA_ROUND = 13, LEFT = 1, RIGHT = 2;
    /** the near layout "turn point with a direction", expressway exit right / left, and "no icon" */
    static final int NEAR_TURN = 13, NEAR_EXIT_RIGHT = 17, NEAR_EXIT_LEFT = 18, NEAR_FORK = 25, NO_ICON = 8;
    /** the near roundabout of right-hand traffic (counter-clockwise; 33 is the clockwise one of left-hand traffic) */
    static final int NEAR_ROUND_CCW = 32;
    /** 0.8.4: compiled default angle band thresholds (degrees) for angleFar / fallback; tunable via hud_turn_cfg (first 3 ints) */
    static final int DEG_STR_DEFAULT = 22, DEG_SLIGHT_DEFAULT = 67, DEG_TURN_DEFAULT = 112;
    private static volatile int degStr = DEG_STR_DEFAULT, degSlight = DEG_SLIGHT_DEFAULT, degTurn = DEG_TURN_DEFAULT;

    static void applyTurnCfg(String raw) {
        degStr = DEG_STR_DEFAULT; degSlight = DEG_SLIGHT_DEFAULT; degTurn = DEG_TURN_DEFAULT;
        if (raw == null || raw.length() == 0 || raw.length() > 64) return;
        String[] p = raw.trim().split(";");
        if (p.length != 6) return;
        try {
            int s = Integer.parseInt(p[0].trim());
            int sl = Integer.parseInt(p[1].trim());
            int t = Integer.parseInt(p[2].trim());
            if (s >= 5 && s <= 45 && sl >= 30 && sl <= 85 && t >= 80 && t <= 150 && s < sl && sl < t) {
                degStr = s; degSlight = sl; degTurn = t;
            }
        } catch (NumberFormatException ignored) {
            degStr = DEG_STR_DEFAULT; degSlight = DEG_SLIGHT_DEFAULT; degTurn = DEG_TURN_DEFAULT;
        }
    }

    /**
     * 0.3.22: the far picture of a turn by the direction of its near layout (the angle rule of {@link #fallback}): up to degStr (22) degrees straight (65),
     * up to degSlight (67) slight 66 / 71 (right / left), up to degTurn (112) turn 67 / 70, past that sharp 68 / 69. e: the angle as -179..180 (right is +; the left side is negative).
     */
    static int angleFar(int e) {
        int d = Math.abs(e);
        if (d > 180) d = 360 - d;
        if (d <= degStr) return 65;
        int sharp = d <= degSlight ? 0 : d <= degTurn ? 1 : 2;
        return e < 0 ? 71 - sharp : 66 + sharp;
    }

    /** the far icon of a ramp: the number the build's manager chose (US numbers) -> the Korean stock number */
    public static int aaFar(int event, int side, int icon) {
        if (event == AA_ON_RAMP) {
            if (icon == 173) return angleFar(45);
            if (icon == 174) return angleFar(-45);
            if (icon == 172) return angleFar(0);
        } else if (event == AA_FORK) {
            if (side != LEFT && side != RIGHT) return angleFar(0);   // 0.6.9 P2: setRampDisplayType skips FORK side=3 (UNSPECIFIED), leaving stale/0 -> straight (65)
            if (icon == 173) return angleFar(23);   // 22.5 degrees: slight (past the 22 of straight)
            if (icon == 174) return angleFar(-23);
        } else if (event == AA_OFF_RAMP) {
            if (icon == 81) return 164;
            if (icon == 82) return 165;
            if (icon == 86) return 163;
        } else if (event == AA_MERGE) {
            if (side == RIGHT && (icon == 173 || icon == 65 || icon == 0)) return angleFar(45);
            if (side == LEFT && (icon == 174 || icon == 65 || icon == 0)) return angleFar(-45);
        }
        return icon;
    }

    /** which rule gave Android Auto's far icon (for the log) */
    static String aaFarRule(int event, int far) {
        if ((event == AA_ON_RAMP && (far == 65 || far == 66 || far == 71))
                || (event == AA_FORK && (far == 65 || far == 66 || far == 71))
                || (event == AA_MERGE && (far == 66 || far == 71))) return "near-angle";
        if (event == AA_ON_RAMP && far >= 160 && far <= 162) return "stock";
        if (event == AA_OFF_RAMP && far >= 163 && far <= 165) return "stock";
        return "leafia";
    }

    /** the bar of a distance inside the window d: 10 x floor(m x 10 / d), 10..90 (as LeafiaStandard.bar) */
    static int bar(int meters, int d) {
        if (d <= 0) return 0;
        int b = (int) ((long) meters * 10L / d);
        if (b < 1) b = 1;
        if (b > 9) b = 9;
        return b * 10;
    }

    /**
     * Android Auto's near layout for an on-ramp or a fork inside the window (meters 0..d): {display, direction in
     * whole degrees, bar, side-street bits, direction in tenths of a degree}; null for everything else (Leafia's own
     * layout, or none). The fifth value is what the turn frame's direction gets (TurnsOut.aaDir): a fork is 22.5 /
     * 337.5 degrees.
     */
    public static int[] aaNear(int event, int side, int meters, int d) {
        if (meters < 0 || meters > d) return null;
        if (event == AA_ON_RAMP) {
            int deg = side == RIGHT ? 45 : side == LEFT ? 315 : 0;
            return new int[] { NEAR_TURN, deg, bar(meters, d), 0, deg * 10 };
        }
        if (event == AA_FORK) {
            if (side == RIGHT) return new int[] { NEAR_TURN, 22, bar(meters, d), (1 << 1) | 1, 225 };
            if (side == LEFT) return new int[] { NEAR_TURN, 337, bar(meters, d), (1 << 14) | (1 << 1), 3375 };
        }
        if (event == AA_MERGE) {
            if (side == RIGHT) return new int[] { NEAR_TURN, 45, bar(meters, d), 0, 450 };
            if (side == LEFT) return new int[] { NEAR_TURN, 315, bar(meters, d), 0, 3150 };
        }
        return null;
    }

    /**
     * 0.6.3: Android Auto's roundabout near layout inside the window (meters 0..d): always 32, the
     * counter-clockwise picture, at the far picture's direction (0..359), with the bar; the same four values Leafia's
     * layout has ({display, direction, bar, side-street bits 0}), only the display differs where Leafia chose 33 for
     * the phone's side 1. null for another event, outside the window or without a distance (Leafia's stays).
     */
    public static int[] aaRound(int event, int farDir, int meters, int d) {
        if (event != AA_ROUND_EXIT && event != AA_ROUND) return null;
        if (meters < 0 || meters > d) return null;
        return new int[] { NEAR_ROUND_CCW, ((farDir % 360) + 360) % 360, bar(meters, d), 0 };
    }

    /** which rule gave Android Auto's near layout (for the log); ours tells whether aaNear or aaRound gave it */
    static String aaNearRule(int event, boolean ours) {
        if (!ours) return "leafia";
        if (event == AA_ROUND_EXIT || event == AA_ROUND) return "near-roundabout";
        if (event == AA_MERGE) return "near-merge";
        return event == AA_ON_RAMP ? "near-onramp" : "near-fork";
    }

    /** the direction of the turn frame: the fifth value of aaNear's result when there is one, else as it was */
    public static float aaDir(int[] result, float dir) {
        if (result != null && result.length >= 5) return result[4] / 10f;
        return dir;
    }

    // ------------------------------------------------------------------------------------------------ CarPlay
    /** an angle as -179..180 (right is +) */
    static int signed(int a) {
        int n = ((a % 360) + 360) % 360;
        return n > 180 ? n - 360 : n;
    }

    /**
     * The stock table's own number for a row the build changed: on-ramp 9 (172 -> 160), expressway exit left / right
     * 22 / 23 (82 / 81 -> 165 / 164), and the roundabout rows of left-hand traffic (driving side 1, junction 1:
     * 96..107 -> 192..203, the stock B family).
     */
    static int cpStock(int type, int side, int junction, int icon) {
        if (type == 9 && icon == 172) return 160;
        if (type == 22 && icon == 82) return 165;
        if (type == 23 && icon == 81) return 164;
        if (side == 1 && junction == 1) {
            switch (icon) {
                case 96: case 97: case 99: case 100: case 102: case 104: case 105: case 107: return icon + 96;
                default: break;
            }
        }
        return icon;
    }

    /**
     * A plain turn at an angle the stock table does not list: slight up to 67 degrees, turn up to 112, sharp past
     * that; a type that says sharp (47, 48) or slight (49, 50) keeps that. 0: not such a turn (no angle, a
     * roundabout, another type).
     */
    static int banded(int type, int junction, int exit) {
        if (junction != 0 || exit == 0) return 0;
        boolean left;
        switch (type) {
            case 1: case 47: case 49: left = true; break;
            case 2: case 48: case 50: left = false; break;
            default: return 0;
        }
        int a = Math.abs(exit);
        if (a > 180) a = 360 - a;
        int sharp = type == 47 || type == 48 ? 2 : type == 49 || type == 50 ? 0 : a <= 67 ? 0 : a <= 112 ? 1 : 2;
        return left ? 71 - sharp : 66 + sharp;
    }

    /** a roundabout exit by its angle: the stock table's exits first, then the nearest of the 8 directions (A family) */
    static int roundabout(int side, int exit) {
        int e = signed(exit);
        if (side == 1) {
            switch (e) {
                case 0: return 97;
                case 90: return 99;
                case 120: return 100;
                case 180: return 102;
                case -120: return 104;
                case -90: return 105;
                case -30: return 107;
                default: break;
            }
        } else {
            switch (e) {
                case 0: return 96;
                case 90: return 99;
                case 135: return 100;
                case 180: return 102;
                case -45: return 104;
                case -90: return 105;
                case -135: return 104;
                default: break;
            }
        }
        int a = Math.abs(e);
        if (a <= 22) return 96;
        if (a >= 158) return 102;
        if (e > 0) return a <= 67 ? 97 : a <= 112 ? 99 : 100;
        return a <= 67 ? 107 : a <= 112 ? 105 : 104;
    }

    /**
     * A number for a maneuver neither the stock table nor Leafia's projection has one for: the stock number of the
     * type whatever the angle, else by the angle, else by the type alone, else NO_ICON (never "straight" for a turn).
     */
    static int fallback(int type, int side, int junction, int exit) {
        switch (type) {
            case 0: return NO_ICON;               // 0.3.20: no maneuver / off route: no picture whatever the angle (0.3.19 drew 69 for an angle)
            case 11: return NO_ICON;              // start of the route: no turn
            case 8: case 51: return 163;          // exit ramp, change expressway: expressway exit, straight
            case 9: return 160;                   // on-ramp
            case 22: return 165;                  // expressway exit left
            case 23: return 164;                  // expressway exit right
            case 16: case 17: return 176;         // ferry
            case 20: return 70;                   // left at the end of the road
            case 21: return 67;                   // right at the end of the road
            case 26: return side == 1 ? 73 : 72;  // U-turn when possible
            case 27: return 112;                  // end of directions
            default: break;
        }
        int b = banded(type, junction, exit);
        if (b != 0) return b;
        if (exit != 0) {
            if (junction != 0) return roundabout(side, exit);
            boolean left;
            switch (type) {
                case 1: case 47: case 49: case 13: left = true; break;
                case 2: case 48: case 50: case 14: left = false; break;
                default: left = exit < 0; break;
            }
            int deg = Math.abs(exit);
            if (deg > 180) deg = 360 - deg;
            if (deg >= 157) return side == 0 ? 72 : 73;
            if (deg <= degStr && type != 1 && type != 2) return 65;
            int sharp = deg <= degSlight ? 0 : deg <= degTurn ? 1 : 2;
            return left ? 71 - sharp : 66 + sharp;
        }
        switch (type) {
            case 1: return 70;
            case 2: return 67;
            case 47: return 69;
            case 48: return 68;
            case 49: return 71;
            case 50: return 66;
            case 13: return 71;
            case 14: return 66;
            case 3: return 65;
            case 4: case 18: return side == 0 ? 72 : 73;
            case 5: return 172;
            case 6: return side == 0 ? 96 : 97;
            case 10: case 12: return 112;
            case 15: return 176;
            default: return NO_ICON;
        }
    }

    /**
     * CarPlay's far icon. type, side, junction, exit, known (the phone gave an exit angle), state: the maneuver's
     * facts (LeafiaCpStandard.facts); table: the number of the build's table (with Leafia's simple-maneuver rows; 0:
     * no row); leafia: the number after Leafia's projection (the table's when it has one). why[0] gets the rule:
     *   "stock"        the stock table's own number for a row the build changed
     *   "table"        the table's number as it is
     *   "band"         a turn at an angle the table does not list
     *   "gap"          a stock number for a maneuver the table has no row for (exit with an angle, keep left / right)
     *   "leafia"       Leafia's projection as it is
     *   "kp-fallback"  a number where the build had none
     *   "ring"         0.7.1: no maneuver (0) or straight (3) at a roundabout junction with an exit angle: the roundabout exit picture
     */
    public static int cpFar(int type, int side, int junction, int exit, boolean known, int state, int table, int leafia,
                            String[] why) {
        return cpFar(type, side, junction, exit, known, state, table, leafia, true, why);
    }

    /** cpFar with the 0.7.1 roundabout rule switchable (ring false: 0.7.0's answer; TurnsOut passes the kill switch persist.gen5w.hud.cpring.off) */
    public static int cpFar(int type, int side, int junction, int exit, boolean known, int state, int table, int leafia,
                            boolean ring, String[] why) {
        if (leafia != 3 && type == 9 && junction == 0) {   // 0.3.22: an on-ramp's far picture follows the near layout's direction (13 at the exit angle, 0 without one)
            why[0] = "near-angle";
            return angleFar(known ? signed(exit) : 0);
        }
        if (leafia != 3 && (type == 52 || type == 53)) {   // 0.3.22: change expressway left / right: the slight arrow, as the near layout (13 at 338 / 22)
            why[0] = "near-angle";
            return type == 52 ? 71 : 66;
        }
        if (table != 0) {
            int s = cpStock(type, side, junction, table);
            why[0] = s != table ? "stock" : "table";
            return s;
        }
        if (leafia == 3) {   // arrived
            why[0] = "leafia";
            return leafia;
        }
        int e = known ? signed(exit) : 0;
        int b = banded(type, junction, e);
        if (b != 0) {
            why[0] = "band";
            return b;
        }
        if (leafia != 0) {
            int g = leafia == 81 ? 164 : leafia == 82 ? 165 : leafia == 174 && type == 13 ? 71
                    : leafia == 173 && type == 14 ? 66 : leafia;
            why[0] = g != leafia ? "gap" : "leafia";
            return g;
        }
        if (ring && junction == 1 && known && (type == 0 || type == 3)) {
            // 0.7.1: the phone says the maneuver is at a roundabout (junction 1) and gives the exit angle, but no turn type (Naver: type 0 junction 1 exit 0
            // for "straight through the roundabout", 0.3.20 to 0.7.0 drew no picture, far 8) or plain straight (3: far 65, a straight arrow). The
            // roundabout exit picture by the angle, as types 47..50 at a roundabout already get here (server reports 2026-11..12: 0 / 3 at junction 1 = 41 report lines, 23 cars, all with an exit angle).
            why[0] = "ring";
            return roundabout(side, e);
        }
        why[0] = "kp-fallback";
        return fallback(type, side, junction, e);
    }

    /**
     * CarPlay's near layout {display, direction in degrees}. leafia: what LeafiaCpStandard.nativeTurn gave (null:
     * none); it stays when there is one. Without one: on-ramp 9 at an intersection is a turn point at the exit angle
     * (0 without one), change expressway 52 / 53 is the fork (25) at 270 / 90 (0.3.4), 51 the exit by its angle (left when
     * negative, or without an angle in left-hand traffic). why[0] gets "leafia", "near-onramp", "near-fork", "near-highway" or
     * "none".
     */
    public static int[] cpNear(int[] leafia, int type, int side, int junction, int exit, boolean known, int state,
                               String[] why) {
        if (leafia != null) {
            why[0] = "leafia";
            return leafia;
        }
        why[0] = "none";
        if (state == 2) return null;
        int e = known ? signed(exit) : 0;
        if (type == 9) {
            if (junction != 0) return null;
            why[0] = "near-onramp";
            return new int[] { NEAR_TURN, e != 0 && Math.abs(e) < 180 ? (e + 360) % 360 : 0 };
        }
        if (type == 52 || type == 53) {
            why[0] = "near-fork";
            return new int[] { NEAR_TURN, type == 52 ? 338 : 22 };   // 0.3.22: the slight arrow of Android Auto's fork (13 at 22.5 / 337.5), not the Y (25) of 0.3.4 to 0.3.21
        }
        if (type == 51 || type == 8) {   // 0.3.20: an off-ramp (8) reads like the change of expressway (51): the exit layout (KP, 1.8.0)
            boolean left = e < 0 || (e == 0 && side == 1);
            why[0] = "near-highway";
            return left ? new int[] { NEAR_EXIT_LEFT, 270 } : new int[] { NEAR_EXIT_RIGHT, 90 };
        }
        return null;
    }

    /**
     * 0.3.20: the near layout of a facility picture (far 81 82 84 85 87 88 90 91): the stock cluster's own display type of that
     * overpass / underpass, the same side as the far picture: OVERPASS_RIGHT 43, OVERPASS_LEFT 44, UNDERPASS_RIGHT 45, UNDERPASS_LEFT 46
     * (Navigation$DisplayType). 0: not a facility picture.
     */
    public static int nearFacility(int far) {
        switch (far) {
            case 81: case 87: return 43;
            case 82: case 88: return 44;
            case 84: case 90: return 45;
            case 85: case 91: return 46;
            default: return 0;
        }
    }

    /**
     * 0.7.1 (GitHub #47): the near layout of a facility picture as the stock engine's own pair {display type, direction}: the type says on which
     * side the overpass / underpass is (43 overpass right, 44 overpass left, 45 underpass right, 46 underpass left), the direction which way the car
     * goes (90 right, 270 left). 0.3.20 to 0.7.0 sent the direction 0 and, for the beside-road pictures 81 82 84 85, the type of the other side
     * (nearFacility): the cluster then drew the facility without its arrow (#47, NX4HEV, far 91 -> near 46 @0 from 350 m).
     * Source: the pairs of the stock SetCaseOverPass / SetCaseUnderPass in HMG_Phone_Projection_TBT 1.0.5 (daeaf32, AGPL-3.0, GradeEnlargement; the
     * same release our Facility pictures come from); they agree with the stock HU resource names of the far pictures (81 diverge left overpass,
     * change right ground; 82 the mirror; 87 / 88 go right / left onto the overpass; RGIconIDToClusterDispType). Not seen on a car yet.
     * null: not a facility picture.
     */
    public static int[] nearGrade(int far) {
        switch (far) {
            case 81: return new int[] { 44, 90 };    // overpass on the left, the car goes right (beside road)
            case 82: return new int[] { 43, 270 };   // overpass on the right, the car goes left (beside road)
            case 87: return new int[] { 43, 90 };    // onto the overpass on the right
            case 88: return new int[] { 44, 270 };   // onto the overpass on the left
            case 84: return new int[] { 46, 90 };    // underpass on the left, the car goes right (beside road)
            case 85: return new int[] { 45, 270 };   // underpass on the right, the car goes left (beside road)
            case 90: return new int[] { 45, 90 };    // into the underpass on the right
            case 91: return new int[] { 46, 270 };   // into the underpass on the left
            default: return null;
        }
    }

    // ------------------------------------------------------------------------------------------------ 0.7.1 #8: candidate roundabout near encodings (opt-in hud_ring8*)
    /** the side-street field's "a road every way" (16 one-bit roads, Navigation$SideStreet SIDE_STREET0..15) */
    static final int SIDE_ALL = 0xffff;

    /**
     * 0.7.1 (field report #8: a CarPlay roundabout at junction 1 whose cluster picture showed no exit; the cause is a hypothesis: the near layout 32 / 33 goes out with
     * side-street 0). The near frame {display 32 | 33, direction, bar, side-street} as the candidate encoding mode sends it; a new array, the input is not changed.
     * exit: the phone's exit angle (hasExit false: the phone gave none -> modes 1 and 2 give null, no bit and no icon is made up):
     *   1 (a)  side-street = one bit for the exit angle ({@link #sideBit}); an exit straight back has no bit: the frame stays as it is.
     *   2 (b)  the roundabout exit icon instead of the near layout, as another package's CarPlay near for a junction-1 roundabout exit (KP 1.8.0, AGPL-3.0, its near is the
     *          exit icon): roundabout(side, exit) (the A family; left-hand traffic the stock B family through cpStock), the direction kept, side-street 0xffff (as every far icon).
     *   3 (c)  32 / 33 kept, side-street 0xffff, as another model's Korean stock Android Auto manager sends every frame, its roundabouts included.
     * null: not a 32 / 33 frame, another mode, or no exit angle for 1 / 2 (the frame stays as it is).
     */
    static int[] ring8(int mode, int[] near, int type, int side, int junction, int exit, boolean hasExit) {
        if (near == null || near.length < 4 || (near[0] != NEAR_ROUND_CCW && near[0] != NEAR_ROUND_CCW + 1)) return null;
        int[] r = near.clone();
        int e = ((exit % 360) + 360) % 360;
        switch (mode) {
            case 1:
                if (!hasExit) return null;
                r[3] = sideBit(e);
                return r[3] == 0 ? null : r;
            case 2:
                if (!hasExit) return null;
                r[0] = cpStock(type, side, 1, roundabout(side, e));
                r[3] = SIDE_ALL;
                return r;
            case 3:
                r[3] = SIDE_ALL;
                return r;
            default:
                return null;
        }
    }

    /**
     * The one side-street bit of a road at angle degrees (clockwise from straight ahead; any int, taken mod 360), the nearest of the 15 the stock navigation uses: bits 0..7 = 0..157.5 degrees,
     * bits 8..14 = 202.5..337.5, none for the road the car comes from (180) and bit 15 never. From the stock's own frames (12-23): the bit of the exit's own direction is in the field in 299 of 299
     * turn frames of 34 cars this way; with 16 bits of 22.5 degrees each (0.7.1 to 0.8.4) in 188, and in none of the 111 to the left. Shared by ring8 mode (a) and sideBits (hud_side).
     */
    static int sideBit(int angle) {
        int k = step(angle);
        return k == 8 ? 0 : 1 << (k < 8 ? k : k - 1);
    }

    /** the nearest of the 16 steps of 22.5 degrees (0..15; any int, taken mod 360): the one rounding of sideBit's road and ringDir's arrow */
    static int step(int angle) {
        int e = ((angle % 360) + 360) % 360;
        return ((e * 2 + 22) / 45) % 16;
    }

    /**
     * 1.0.0 (hud_ringdir, GitHub #71): the near roundabout (32 / 33) of a CarPlay frame at the step of its road (sideBit): the stock navigation's directions are always steps of 22.5 degrees, phones also
     * give 30 / 60 / 120. In whole degrees (22, 337), as the frame's int is: the cluster service writes round(direction / 7.5), the same byte as for 22.5 / 337.5. Straight back (180, no
     * road bit) stays as it is. The same array when nothing changes, else a new one.
     */
    static int[] ringDir(int[] near) {
        if (near == null || near.length < 4 || (near[0] != NEAR_ROUND_CCW && near[0] != NEAR_ROUND_CCW + 1)) return near;
        int k = step(near[1]);
        if (k == 8 || Math.round(near[1] / 7.5f) == k * 3) return near;   // 180, or the byte is the step's already
        int[] r = near.clone();
        r[1] = k * 45 / 2;
        return r;
    }

    /** a junction element angle further than this from 0 is not an angle (iAP2 gives -180..180; 1000 is a "none" value in the lane items) */
    static final int SIDE_ANGLE_MAX = 360;

    /**
     * 0.7.1 (opt-in hud_side): the side-street bits of a CarPlay junction's other roads: one sideBit per JunctionElementAngle (item 10 of the maneuver), the exit road
     * left out (an element equal to the exit angle is skipped and the exit's own bit is cleared). 0: no angles (null / empty), none left after the exit, or only values
     * outside +-SIDE_ANGLE_MAX. hasExit false: no exit angle came, every element counts. The layout is sideBit's.
     */
    static int sideBits(int[] angles, int exit, boolean hasExit) {
        if (angles == null || angles.length == 0) return 0;
        int bits = 0;
        for (int a : angles) {
            if (a < -SIDE_ANGLE_MAX || a > SIDE_ANGLE_MAX) continue;
            if (hasExit && a == exit) continue;
            bits |= sideBit(a);
        }
        if (hasExit) bits &= ~sideBit(exit);
        return bits & SIDE_ALL;
    }

    // ------------------------------------------------------------------------------------------------ the log lines
    /** "ev E side S angle A -> far F (rule) / near D @DIR (rule)" (near none: the far picture is what is shown) */
    static String aaLine(int event, int side, int angle, int far, String farRule, int display, float dir, String nearRule) {
        return "aa ev " + event + " side " + side + " angle " + angle + " -> far " + far + " (" + farRule + ") / "
                + near(far, display, dir, nearRule);
    }

    /** "type T side S junction J exit E state St -> far F (rule) / near D @DIR (rule)" (exit none: no angle given) */
    static String cpLine(int[] facts, int far, String farRule, int display, float dir, String nearRule) {
        String in = facts == null || facts.length < 6 ? "type ? side ? junction ? exit ? state ?"
                : "type " + facts[0] + " side " + facts[1] + " junction " + facts[2] + " exit "
                + (facts[4] != 0 ? String.valueOf(facts[3]) : "none") + " state " + facts[5];
        return "cp " + in + " -> far " + far + " (" + farRule + ") / " + near(far, display, dir, nearRule);
    }

    private static String near(int far, int display, float dir, String rule) {
        if (display == far || display >= 64) return "near none";
        String d = dir == (int) dir ? String.valueOf((int) dir) : String.valueOf(dir);
        return "near " + display + " @" + d + " (" + rule + ")";
    }
}

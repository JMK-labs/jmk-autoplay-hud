package com.jmk.hud;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */










































public final class Turns {
    private Turns() {
    }



    static final int AA_ON_RAMP = 7, AA_OFF_RAMP = 8, AA_FORK = 9, AA_MERGE = 10, AA_ROUND_EXIT = 12, AA_ROUND = 13, LEFT = 1, RIGHT = 2;

    static final int NEAR_TURN = 13, NEAR_EXIT_RIGHT = 17, NEAR_EXIT_LEFT = 18, NEAR_FORK = 25, NO_ICON = 8;

    static final int NEAR_ROUND_CCW = 32;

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





    static int angleFar(int e) {
        int d = Math.abs(e);
        if (d > 180) d = 360 - d;
        if (d <= degStr) return 65;
        int sharp = d <= degSlight ? 0 : d <= degTurn ? 1 : 2;
        return e < 0 ? 71 - sharp : 66 + sharp;
    }


    public static int aaFar(int event, int side, int icon) {
        if (event == AA_ON_RAMP) {
            if (icon == 173) return angleFar(45);
            if (icon == 174) return angleFar(-45);
            if (icon == 172) return angleFar(0);
        } else if (event == AA_FORK) {
            if (side != LEFT && side != RIGHT) return angleFar(0);
            if (icon == 173) return angleFar(23);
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


    static String aaFarRule(int event, int far) {
        if ((event == AA_ON_RAMP && (far == 65 || far == 66 || far == 71))
                || (event == AA_FORK && (far == 65 || far == 66 || far == 71))
                || (event == AA_MERGE && (far == 66 || far == 71))) return "near-angle";
        if (event == AA_ON_RAMP && far >= 160 && far <= 162) return "stock";
        if (event == AA_OFF_RAMP && far >= 163 && far <= 165) return "stock";
        return "leafia";
    }


    static int bar(int meters, int d) {
        if (d <= 0) return 0;
        int b = (int) ((long) meters * 10L / d);
        if (b < 1) b = 1;
        if (b > 9) b = 9;
        return b * 10;
    }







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







    public static int[] aaRound(int event, int farDir, int meters, int d) {
        if (event != AA_ROUND_EXIT && event != AA_ROUND) return null;
        if (meters < 0 || meters > d) return null;
        return new int[] { NEAR_ROUND_CCW, ((farDir % 360) + 360) % 360, bar(meters, d), 0 };
    }


    static String aaNearRule(int event, boolean ours) {
        if (!ours) return "leafia";
        if (event == AA_ROUND_EXIT || event == AA_ROUND) return "near-roundabout";
        if (event == AA_MERGE) return "near-merge";
        return event == AA_ON_RAMP ? "near-onramp" : "near-fork";
    }


    public static float aaDir(int[] result, float dir) {
        if (result != null && result.length >= 5) return result[4] / 10f;
        return dir;
    }



    static int signed(int a) {
        int n = ((a % 360) + 360) % 360;
        return n > 180 ? n - 360 : n;
    }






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





    static int fallback(int type, int side, int junction, int exit) {
        switch (type) {
            case 0: return NO_ICON;
            case 11: return NO_ICON;
            case 8: case 51: return 163;
            case 9: return 160;
            case 22: return 165;
            case 23: return 164;
            case 16: case 17: return 176;
            case 20: return 70;
            case 21: return 67;
            case 26: return side == 1 ? 73 : 72;
            case 27: return 112;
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













    public static int cpFar(int type, int side, int junction, int exit, boolean known, int state, int table, int leafia,
                            String[] why) {
        return cpFar(type, side, junction, exit, known, state, table, leafia, true, why);
    }


    public static int cpFar(int type, int side, int junction, int exit, boolean known, int state, int table, int leafia,
                            boolean ring, String[] why) {
        if (leafia != 3 && type == 9 && junction == 0) {
            why[0] = "near-angle";
            return angleFar(known ? signed(exit) : 0);
        }
        if (leafia != 3 && (type == 52 || type == 53)) {
            why[0] = "near-angle";
            return type == 52 ? 71 : 66;
        }
        if (table != 0) {
            int s = cpStock(type, side, junction, table);
            why[0] = s != table ? "stock" : "table";
            return s;
        }
        if (leafia == 3) {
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



            why[0] = "ring";
            return roundabout(side, e);
        }
        why[0] = "kp-fallback";
        return fallback(type, side, junction, e);
    }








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
            return new int[] { NEAR_TURN, type == 52 ? 338 : 22 };
        }
        if (type == 51 || type == 8) {
            boolean left = e < 0 || (e == 0 && side == 1);
            why[0] = "near-highway";
            return left ? new int[] { NEAR_EXIT_LEFT, 270 } : new int[] { NEAR_EXIT_RIGHT, 90 };
        }
        return null;
    }






    public static int nearFacility(int far) {
        switch (far) {
            case 81: case 87: return 43;
            case 82: case 88: return 44;
            case 84: case 90: return 45;
            case 85: case 91: return 46;
            default: return 0;
        }
    }











    public static int[] nearGrade(int far) {
        switch (far) {
            case 81: return new int[] { 44, 90 };
            case 82: return new int[] { 43, 270 };
            case 87: return new int[] { 43, 90 };
            case 88: return new int[] { 44, 270 };
            case 84: return new int[] { 46, 90 };
            case 85: return new int[] { 45, 270 };
            case 90: return new int[] { 45, 90 };
            case 91: return new int[] { 46, 270 };
            default: return null;
        }
    }



    static final int SIDE_ALL = 0xffff;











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






    static int sideBit(int angle) {
        int k = step(angle);
        return k == 8 ? 0 : 1 << (k < 8 ? k : k - 1);
    }


    static int step(int angle) {
        int e = ((angle % 360) + 360) % 360;
        return ((e * 2 + 22) / 45) % 16;
    }






    static int[] ringDir(int[] near) {
        if (near == null || near.length < 4 || (near[0] != NEAR_ROUND_CCW && near[0] != NEAR_ROUND_CCW + 1)) return near;
        int k = step(near[1]);
        if (k == 8 || Math.round(near[1] / 7.5f) == k * 3) return near;
        int[] r = near.clone();
        r[1] = k * 45 / 2;
        return r;
    }


    static final int SIDE_ANGLE_MAX = 360;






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



    static String aaLine(int event, int side, int angle, int far, String farRule, int display, float dir, String nearRule) {
        return "aa ev " + event + " side " + side + " angle " + angle + " -> far " + far + " (" + farRule + ") / "
                + near(far, display, dir, nearRule);
    }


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

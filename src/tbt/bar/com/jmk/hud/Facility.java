package com.jmk.hud;

/**
 * jmk-autoplay-hud 0.3.11 (AGPL-3.0, as this package). Underpass / overpass entries from the phone's own maneuver text: which of the cluster's own pictures fits, and the word.
 *
 * Ported and adapted from the AGPL-3.0 HMG_Phone_Projection_TBT (https://github.com/ch0iiih/HMG_Phone_Projection_TBT, 1.0.5, daeaf32): the rule of
 * `FacilityGlyphs.road` (src/FacilityGlyphs.java) for the 지하차도 / 고가차도 part: the keywords, the words that cancel a match, the action words, the
 * left / right choice and the picture ids (the cluster's stock RGIconIDToClusterDispType: overpass beside-road 81 right / 82 left, underpass beside-road 84 right / 85 left,
 * overpass entry 87 right / 88 left, underpass entry 90 right / 91 left). Adapted: the rest-area / toll / tunnel branches of theirs are only "no facility" here (the picture stays as it is
 * for them), no map geometry, no settings object. The method, not their code; no text is logged or kept here.
 *
 * The match happens locally on the description + road name of the one maneuver in hand; nothing is guessed: no keyword, both keywords, a cancel word, a roundabout or a rest / toll / named tunnel
 * text gives no facility. No Android in it (test/word runs this class on the JVM, every row).
 */
final class Facility {
    private Facility() { }

    /** info[0]: 1 underpass, 2 overpass; info[1]: 1 entry, 2 beside-road */
    static int icon(int type, int junction, int exit, String description, String afterRoad, int[] info) {
        try {
            if (info != null && info.length >= 2) { info[0] = 0; info[1] = 0; }
            if (junction != 0) return 0;
            String text = ((description == null ? "" : description) + " " + (afterRoad == null ? "" : afterRoad)).replaceAll("\\s+", "");
            if (text.contains("금지") || text.contains("진입하지") || text.contains("이용하지")) return 0;
            if (text.contains("휴게소") || text.contains("졸음쉼터")) return 0;
            boolean toll = text.contains("요금소") || text.contains("톨게이트") || text.contains("자동징수") || text.toUpperCase(java.util.Locale.ROOT).matches(".*TG(?:$|[\\s()/,·].*)");
            if (toll && (type == 3 || type == 13 || type == 14)) return 0;
            if (type == 3 && text.contains("터널")) return 0;
            boolean under = under(text), over = over(text);
            if (under == over) return 0;
            boolean beside = text.contains("옆길") || text.contains("측도") || type == 49 || type == 50;
            if (beside) {
                boolean left = type == 1 || type == 13 || type == 49 || exit < 0;
                boolean right = type == 2 || type == 14 || type == 50 || exit > 0;
                if (left == right) return 0;
                set(info, under ? 1 : 2, 2);
                return under ? (left ? 85 : 84) : (left ? 82 : 81);
            }
            boolean action = text.contains("진입") || text.contains("이용") || text.contains("통과");
            boolean named = text.endsWith("지하차도") || text.endsWith("지하도로") || text.endsWith("고가차도") || text.endsWith("고가도로");
            if (action || (type == 3 && named)) {
                boolean right = type == 2 || type == 14 || type == 50 || exit > 0;
                set(info, under ? 1 : 2, 1);
                return under ? (right ? 90 : 91) : (right ? 87 : 88);
            }
            return 0;
        } catch (Throwable t) {
            return 0;
        }
    }

    static boolean under(String t) { return t != null && (t.replace(" ", "").contains("지하차도") || t.replace(" ", "").contains("지하도로")); }

    static boolean over(String t) { return t != null && (t.replace(" ", "").contains("고가차도") || t.replace(" ", "").contains("고가도로")); }

    private static void set(int[] info, int kind, int form) {
        if (info != null && info.length >= 2) { info[0] = kind; info[1] = form; }
    }
}

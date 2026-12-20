package com.jmk.hud;

/**
 * jmk-autoplay-hud 0.3.11 (AGPL-3.0, as this package). Underpass / overpass entries from the phone's own maneuver text: which of the cluster's own pictures fits, and the word.
 *
 * Ported and adapted from the AGPL-3.0 HMG_Phone_Projection_TBT (https://github.com/ch0iiih/HMG_Phone_Projection_TBT, 1.0.5, daeaf32): the rule of
 * `FacilityGlyphs.road` (src/FacilityGlyphs.java) for the 지하차도 / 고가차도 part: the keywords, the words that cancel a match, the action words, the
 * left / right choice and the picture ids (the cluster's stock RGIconIDToClusterDispType: overpass beside-road 81 right / 82 left, underpass beside-road 84 right / 85 left,
 * overpass entry 87 right / 88 left, underpass entry 90 right / 91 left). Adapted: the tunnel branch of theirs is only "no facility" here (the picture stays as it is
 * for it); 0.7.1: their toll (178) and rest-area (183) branches, each behind its own switch (icon with toll / restArea), "TG" also 178, no map geometry, no settings object. The method, not their code; no text is logged or kept here.
 *
 * The match happens locally on the description + road name of the one maneuver in hand; nothing is guessed: no keyword, both keywords, a cancel word, a roundabout or a rest / toll / named tunnel
 * text gives no facility. No Android in it (test/word runs this class on the JVM, every row).
 */
final class Facility {
    private Facility() { }

    /** info[0]: 1 underpass, 2 overpass, 3 toll booth, 4 rest area; info[1]: 1 entry, 2 beside-road (0 for 3 / 4). Toll booth and rest area: none (as 0.3.11 to 0.7.0). */
    static int icon(int type, int junction, int exit, String description, String afterRoad, int[] info) {
        return icon(type, junction, exit, description, afterRoad, info, false, false);
    }

    /**
     * 0.7.1: toll = the toll booth picture 178 (the cluster's "toll booths" display type of RGIconIDToClusterDispType) for a straight / keep left / keep right maneuver
     * whose text names a toll booth (요금소, 톨게이트, 자동징수, TG); restArea = the rest-area picture 183 (the facility display type HMG_Phone_Projection_TBT 1.0.5
     * uses for 휴게소 / 졸음쉼터; its exact artwork is not confirmed, hence opt-in) for a straight / keep / highway entry or exit maneuver. A text with both, or
     * a forbidding word, gives none. "TG" texts get 178 too (their 184 has no known artwork).
     */
    /** "TG" with no Latin letter or digit right before or after it (upper-cased), found in the text WITH its spaces: "동서울 TG 방면", "TG 진입",
     *  "판교 TG", "서울(TG)", "판교TG" yes; "STG", "TGV", "TG2" no. A plain scan, no regular expression (no look-behind on the car's regex engine to rely on). */
    static boolean tgWord(String raw) {
        String u = raw.toUpperCase(java.util.Locale.ROOT);
        for (int i = u.indexOf("TG"); i >= 0; i = u.indexOf("TG", i + 1)) {
            if ((i == 0 || !latinOrDigit(u.charAt(i - 1))) && (i + 2 >= u.length() || !latinOrDigit(u.charAt(i + 2)))) return true;
        }
        return false;
    }

    private static boolean latinOrDigit(char c) { return (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9'); }

    static int icon(int type, int junction, int exit, String description, String afterRoad, int[] info, boolean toll, boolean restArea) {
        try {
            if (info != null && info.length >= 2) { info[0] = 0; info[1] = 0; }
            if (junction != 0) return 0;
            String raw = (description == null ? "" : description) + " " + (afterRoad == null ? "" : afterRoad);
            String text = raw.replaceAll("\\s+", "");
            if (text.contains("금지") || text.contains("진입하지") || text.contains("이용하지")) return 0;
            boolean tollText = text.contains("요금소") || text.contains("톨게이트") || text.contains("자동징수") || tgWord(raw);   // TG as a word of the text with its spaces ("동서울 TG 방면": before, the spaces went first and "TG방면" did not match)
            boolean keep = type == 3 || type == 13 || type == 14;
            if (text.contains("휴게소") || text.contains("졸음쉼터")) {
                if (!restArea || tollText || !(keep || highway(type))) return 0;
                set(info, 4, 0);
                return 183;
            }
            if (tollText && keep) {
                if (!toll) return 0;
                set(info, 3, 0);
                return 178;
            }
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

    /** an expressway entry / exit type at junction 0 (on-ramp 9, off-ramp 8, change expressway 52 / 53, exit left / right 22 / 23; as HMG_Phone_Projection_TBT 1.0.5 FacilityGlyphs.highway) */
    static boolean highway(int type) {
        return type == 8 || type == 9 || type == 22 || type == 23 || type == 52 || type == 53;
    }

    static boolean under(String t) { return t != null && (t.replace(" ", "").contains("지하차도") || t.replace(" ", "").contains("지하도로")); }

    static boolean over(String t) { return t != null && (t.replace(" ", "").contains("고가차도") || t.replace(" ", "").contains("고가도로")); }

    private static void set(int[] info, int kind, int form) {
        if (info != null && info.length >= 2) { info[0] = kind; info[1] = form; }
    }
}

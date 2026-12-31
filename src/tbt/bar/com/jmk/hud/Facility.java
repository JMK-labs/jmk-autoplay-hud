package com.jmk.hud;

/* AGPL-3.0; includes attribution to HMG_Phone_Projection_TBT / Leafia (see LICENSE and NOTICE.md). */











final class Facility {
    private Facility() { }


    static int icon(int type, int junction, int exit, String description, String afterRoad, int[] info) {
        return icon(type, junction, exit, description, afterRoad, info, false, false);
    }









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
            boolean tollText = text.contains("요금소") || text.contains("톨게이트") || text.contains("자동징수") || tgWord(raw);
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
            if (action || (keep && named)) {
                boolean right = type == 2 || type == 14 || type == 50 || exit > 0;
                set(info, under ? 1 : 2, 1);
                return under ? (right ? 90 : 91) : (right ? 87 : 88);
            }
            return 0;
        } catch (Throwable t) {
            return 0;
        }
    }


    static boolean highway(int type) {
        return type == 8 || type == 9 || type == 22 || type == 23 || type == 52 || type == 53;
    }

    static boolean under(String t) { return t != null && (t.replace(" ", "").contains("지하차도") || t.replace(" ", "").contains("지하도로")); }

    static boolean over(String t) { return t != null && (t.replace(" ", "").contains("고가차도") || t.replace(" ", "").contains("고가도로")); }

    private static void set(int[] info, int kind, int form) {
        if (info != null && info.length >= 2) { info[0] = kind; info[1] = form; }
    }
}

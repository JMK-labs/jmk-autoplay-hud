package com.jmk.hud;

import android.util.Log;

import java.lang.reflect.Method;

/* AGPL-3.0; includes attribution to HMG_Phone_Projection_TBT / Leafia (see LICENSE and NOTICE.md). */





















public final class Word {
    private static final String TAG = "JMKHUD";
    static final String PROP_ON = "persist.gen5w.hud.word.on";
    static final String UNDER_ENTRY = "지하차도 진입", OVER_ENTRY = "고가차도 진입";


    interface Facts {
        int[] get(Object u, Object a, Object b);
    }


    static Facts facts = new Facts() {
        private Method m;
        private Class<?> k;
        private boolean tried;

        public int[] get(Object u, Object a, Object b) {
            try {
                if (!tried) {
                    tried = true;
                    Class<?> c = Class.forName("com.leafia.kr.LeafiaCpStandard");
                    Method x = c.getDeclaredMethod("facts", Object.class, Object.class, Object.class);
                    x.setAccessible(true);
                    k = c;
                    m = x;
                }
                if (m == null) return null;
                Object r;
                synchronized (k) {
                    r = m.invoke(null, u, a, b);
                }
                return r instanceof int[] ? (int[]) r : null;
            } catch (Throwable t) {
                Trig.err("word-facts", t);
                return null;
            }
        }
    };
    static StringBuilder sink;

    private static boolean on;
    private static long onAt = -100000L;
    private static boolean onSeen;
    private static String lastLine = "";
    private static String lastDesc;
    private static String lastDescText;
    private static volatile int facIcon;
    private static String lastCount = "";
    private static int lastFacCount;


    static final String PROP_TOLL_OFF = "persist.gen5w.hud.toll.off";

    static final String PROP_RAREA_ON = "persist.gen5w.hud.rarea.on";

    private static String prop(String k) {
        try {
            String v = Trig.env.prop(k);
            return v == null ? "" : v.trim();
        } catch (Throwable t) {
            return "";
        }
    }


    static final String PROP_SHORT_ON = "persist.gen5w.hud.short.on";

    private static String shortLast;


    static String shortName(String name, String proj) {
        try {
            if (name == null || name.length() <= Out.HUD_CHARS || !"1".equals(prop(PROP_SHORT_ON))) return name;
            String s = shorten(name, Out.HUD_CHARS);
            String line = "Word: short proj=" + proj + " len=" + name.length() + "->" + s.length();
            if (!line.equals(shortLast)) {
                shortLast = line;
                log(line);
            }
            return s;
        } catch (Throwable t) {
            return name;
        }
    }







    static String shorten(String name, int limit) {
        if (name == null || limit <= 0 || name.length() <= limit) return name;
        String s = name.trim();
        for (String tail : new String[] { "방면", "방향" }) {
            if (s.endsWith(tail) && s.length() > tail.length()) {
                s = s.substring(0, s.length() - tail.length()).trim();
                break;
            }
        }
        if (s.length() <= limit) return s;

        java.util.List<String> places = new java.util.ArrayList<String>();
        java.util.List<Character> seps = new java.util.ArrayList<Character>();
        int depth = 0, from = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '(' || c == '[') depth++;
            else if ((c == ')' || c == ']') && depth > 0) depth--;
            else if (depth == 0 && (c == ',' || ((c == '·' || c == '/') && i > 0 && i + 1 < s.length()
                    && Character.isWhitespace(s.charAt(i - 1)) && Character.isWhitespace(s.charAt(i + 1))))) {
                places.add(s.substring(from, i).trim());
                seps.add(Character.valueOf(c));
                from = i + 1;
            }
        }
        places.add(s.substring(from).trim());
        if (depth != 0 || places.size() < 2) return name;
        StringBuilder all = new StringBuilder(places.get(0));
        for (int i = 1; i < places.size(); i++) all.append(seps.get(i - 1).charValue()).append(places.get(i));
        if (all.length() <= limit) return all.toString();
        StringBuilder keep = new StringBuilder(places.get(0));
        if (keep.length() == 0 || keep.length() > limit) return name;
        for (int i = 1; i < places.size(); i++) {
            String p = places.get(i);
            if (p.length() == 0 || keep.length() + 1 + p.length() > limit) break;
            keep.append(seps.get(i - 1).charValue()).append(p);
        }
        return keep.toString();
    }

    private Word() { }


    static synchronized boolean on() {
        try {
            long t = Trig.now();
            if (t - onAt >= 3000L) {
                onAt = t;
                String s = Trig.env.prop(PROP_ON);
                boolean v = s != null && s.trim().equals("1");
                if (!onSeen || v != on) {
                    onSeen = true;
                    on = v;
                    log("Word: switch " + (v ? "on" : "off"));
                }
            }
            return on;
        } catch (Throwable x) {
            return false;
        }
    }


    public static int facilityIcon() {
        try {
            int f = facIcon;
            return f != 0 && on() ? f : 0;
        } catch (Throwable t) {
            return 0;
        }
    }



    private static final String[] SLUGS = { "dir-left", "dir-right", "turn-left", "turn-right" };






    static String cpWord(Vals.W w, int type, int junction, int exit, boolean known) {
        if (w == null) return null;
        int code = -1;
        for (int i = 0; i < w.cpType.length; i++) if (w.cpType[i] == type) { code = w.cpCode[i]; break; }
        if (code < 0) {

            if (junction == 0 && w.words != null && w.words.length >= 2) {
                if (type == 22 || type == 52) return w.words[0];
                if (type == 23 || type == 53) return w.words[1];
            }
            return null;
        }
        if (code < w.words.length) return w.words[code];
        if (junction != 0) return null;
        boolean left = code == w.words.length;
        if (known && exit != 0) {
            int a = Math.abs(exit);
            if (a > 180) a = 360 - a;
            if (a <= w.angle) return left ? w.words[0] : w.words[1];
        }
        return left ? w.words[2] : w.words[3];
    }


    private static String aaWordTable(Vals.W w, int event, int side) {
        if (w == null) return null;
        boolean l = side == 1, r = side == 2;
        if (!l && !r) return null;
        int code = -1;
        for (int i = 0; i < w.aaEvent.length; i++) if (w.aaEvent[i] == event) { code = w.aaCode[i]; break; }
        if (code < 0) return null;
        return w.words[(code == 0 ? 0 : 2) + (l ? 0 : 1)];
    }


    static String aaWord(Vals.W w, int event, int side) {
        String s = aaWordTable(w, event, side);
        if (s != null || w == null) return s;
        boolean l = side == 1, r = side == 2;
        if (!l && !r) return null;

        if ((event == Turns.AA_ON_RAMP || event == Turns.AA_OFF_RAMP || event == Turns.AA_FORK) && w.words != null && w.words.length >= 2) {
            return w.words[l ? 0 : 1];
        }
        return null;
    }

    private static final String[] LEFT_PHRASES = {
        "좌회전", "좌측 방향", "왼쪽 방향", "좌측으로", "왼쪽으로", "왼쪽", "좌측"
    };
    private static final String[] RIGHT_PHRASES = {
        "우회전", "우측 방향", "오른쪽 방향", "우측으로", "오른쪽으로", "오른쪽", "우측"
    };
    private static final String[] UNDER_PHRASES = { "지하차도 진입", "지하차도로 진입", "지하도로 진입" };
    private static final String[] OVER_PHRASES = { "고가차도 진입", "고가차도로 진입", "고가도로 진입", "고가 진입" };

    private static boolean isWordChar(char c) {
        return (c >= 0xAC00 && c <= 0xD7A3) || (c >= 0x1100 && c <= 0x11FF) || (c >= 0x3130 && c <= 0x318F)
                || (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9');
    }








    private static boolean isRightBoundary(String name, int pos) {
        int nLen = name.length();
        if (pos >= nLen || !isWordChar(name.charAt(pos))) return true;
        if (name.startsWith("하세요", pos) || name.startsWith("하십시오", pos) || name.startsWith("합니다", pos)
                || name.startsWith("하여", pos) || name.startsWith("해서", pos) || name.startsWith("입니다", pos)) {
            return true;
        }
        char c = name.charAt(pos);
        if ((c == '후' || c == '시') && (pos + 1 >= nLen || !isWordChar(name.charAt(pos + 1)))) return true;
        return false;
    }


    private static boolean matchAt(String name, int start, String phrase) {
        int nLen = name.length(), pLen = phrase.length();
        int ni = start, pi = 0;
        while (pi < pLen) {
            char pc = phrase.charAt(pi);
            if (pc == ' ') {
                while (ni < nLen && Character.isWhitespace(name.charAt(ni))) ni++;
                pi++;
            } else {
                if (ni >= nLen || name.charAt(ni) != pc) return false;
                ni++;
                pi++;
            }
        }
        return isRightBoundary(name, ni);
    }


    private static boolean startsWithPhrase(String name, String phrase) {
        if (name == null || phrase == null || phrase.length() == 0) return false;
        int i = 0, nLen = name.length();
        while (i < nLen && Character.isWhitespace(name.charAt(i))) i++;
        return i < nLen && name.charAt(i) == phrase.charAt(0) && matchAt(name, i, phrase);
    }

    private static boolean startsWithAnyPhrase(String name, String[] phrases) {
        for (int i = 0; i < phrases.length; i++) {
            if (startsWithPhrase(name, phrases[i])) return true;
        }
        return false;
    }








    private static boolean hasPhrase(String name, String phrase, boolean allowLeftAttached) {
        if (name == null || phrase == null || phrase.length() == 0) return false;
        int nLen = name.length();
        char first = phrase.charAt(0);
        for (int i = 0; i < nLen; i++) {
            if (name.charAt(i) != first) continue;
            if (!allowLeftAttached && i > 0 && isWordChar(name.charAt(i - 1))) continue;
            if (matchAt(name, i, phrase)) return true;
        }
        return false;
    }

    private static boolean hasAnyPhrase(String name, String[] phrases, boolean allowLeftAttached) {
        for (int i = 0; i < phrases.length; i++) {
            if (hasPhrase(name, phrases[i], allowLeftAttached)) return true;
        }
        return false;
    }









    static boolean dupWord(Vals.W w, String word, String name) {
        if (word == null || name == null || name.length() == 0) return false;
        if (UNDER_ENTRY.equals(word)) return hasAnyPhrase(name, UNDER_PHRASES, true);
        if (OVER_ENTRY.equals(word)) return hasAnyPhrase(name, OVER_PHRASES, true);
        int side = 0;
        if (w != null && w.words != null && w.words.length >= 4) {
            if (word.equals(w.words[0]) || word.equals(w.words[2])) side = -1;
            else if (word.equals(w.words[1]) || word.equals(w.words[3])) side = 1;
        }
        if (side == 0) {
            if (hasAnyPhrase(word, LEFT_PHRASES, false)) side = -1;
            else if (hasAnyPhrase(word, RIGHT_PHRASES, false)) side = 1;
        }
        if (side < 0) {
            if (startsWithPhrase(name, word)
                    || (w != null && w.words != null && w.words.length >= 4
                        && (startsWithPhrase(name, w.words[0]) || startsWithPhrase(name, w.words[2])))
                    || startsWithAnyPhrase(name, LEFT_PHRASES)) {
                return true;
            }
            boolean opp = hasAnyPhrase(name, RIGHT_PHRASES, false)
                    || (w != null && w.words != null && w.words.length >= 4
                        && (hasPhrase(name, w.words[1], false) || hasPhrase(name, w.words[3], false)));
            if (opp) return false;
            return hasPhrase(name, word, false)
                    || (w != null && w.words != null && w.words.length >= 4
                        && (hasPhrase(name, w.words[0], false) || hasPhrase(name, w.words[2], false)))
                    || hasAnyPhrase(name, LEFT_PHRASES, false);
        }
        if (side > 0) {
            if (startsWithPhrase(name, word)
                    || (w != null && w.words != null && w.words.length >= 4
                        && (startsWithPhrase(name, w.words[1]) || startsWithPhrase(name, w.words[3])))
                    || startsWithAnyPhrase(name, RIGHT_PHRASES)) {
                return true;
            }
            boolean opp = hasAnyPhrase(name, LEFT_PHRASES, false)
                    || (w != null && w.words != null && w.words.length >= 4
                        && (hasPhrase(name, w.words[0], false) || hasPhrase(name, w.words[2], false)));
            if (opp) return false;
            return hasPhrase(name, word, false)
                    || (w != null && w.words != null && w.words.length >= 4
                        && (hasPhrase(name, w.words[1], false) || hasPhrase(name, w.words[3], false)))
                    || hasAnyPhrase(name, RIGHT_PHRASES, false);
        }
        return hasPhrase(name, word, false);
    }


    static String joinRaw(Vals.W w, String word, String name) {
        if (word == null || w == null) return name;
        if (name == null || name.length() == 0) return word;
        String s = word + " " + name;
        return s.length() <= Math.min(w.max, Out.HUD_CHARS) ? s : name;
    }





    private static boolean suppressDirSuffix(String name) {
        if (name.indexOf("방향") >= 0 || name.indexOf("방면") >= 0) return true;
        String t = name.trim();
        return t.endsWith("진입") || t.endsWith("진출") || t.endsWith("출구")
                || t.endsWith("옆길") || t.endsWith("측도") || t.endsWith("합류");
    }








    static String join(Vals.W w, String word, String name) {
        if (word == null || w == null) return name;
        if (name == null || name.length() == 0) return word;
        if (dupWord(w, word, name)) return name;
        int lim = Math.min(w.max, Out.HUD_CHARS);
        if (w.words != null && w.words.length >= 4
                && (word.equals(w.words[0]) || word.equals(w.words[1]))
                && word.endsWith(" 방향")) {
            boolean isLeftDir = word.equals(w.words[0]);
            boolean opp = isLeftDir
                    ? (hasAnyPhrase(name, RIGHT_PHRASES, false) || hasPhrase(name, w.words[1], false) || hasPhrase(name, w.words[3], false))
                    : (hasAnyPhrase(name, LEFT_PHRASES, false) || hasPhrase(name, w.words[0], false) || hasPhrase(name, w.words[2], false));
            if (opp) {
                String s = word + " " + name;
                return s.length() <= lim ? s : name;
            }
            String side = word.substring(0, word.length() - 3);
            if (suppressDirSuffix(name)) {
                String s = side + " " + name;
                return s.length() <= lim ? s : name;
            }
            String withDir = side + " " + name + " 방향";
            if (withDir.length() <= lim) return withDir;
            String noDir = side + " " + name;
            return noDir.length() <= lim ? noDir : name;
        }
        String s = word + " " + name;
        return s.length() <= lim ? s : name;
    }





    static int cpFacilityDir(int type, int exit, boolean known) {
        boolean l = type == 1 || type == 13 || type == 49 || (known && exit < 0);
        boolean r = type == 2 || type == 14 || type == 50 || (known && exit > 0);
        return l == r ? 0 : (l ? -1 : 1);
    }


    static int aaFacilityDir(int side) {
        return side == Turns.LEFT ? -1 : side == Turns.RIGHT ? 1 : 0;
    }

    private static boolean hasAnyDirWord(Vals.W w, String name) {
        if (name == null || name.length() == 0) return false;
        if (hasAnyPhrase(name, LEFT_PHRASES, false) || hasAnyPhrase(name, RIGHT_PHRASES, false)) return true;
        if (w != null && w.words != null && w.words.length >= 4) {
            for (int i = 0; i < 4; i++) {
                if (hasPhrase(name, w.words[i], false)) return true;
            }
        }
        return false;
    }

    private static boolean endsWithFacilityWord(String name, int kind) {
        if (name == null) return false;
        String t = name.trim();
        if (kind == 1) return t.endsWith("지하차도") || t.endsWith("지하도로");
        if (kind == 2) return t.endsWith("고가차도") || t.endsWith("고가도로");
        return false;
    }

    private static boolean hasFacilityWord(String name, int kind) {
        if (name == null) return false;
        if (kind == 1) return name.indexOf("지하차도") >= 0 || name.indexOf("지하도로") >= 0;
        if (kind == 2) return name.indexOf("고가차도") >= 0 || name.indexOf("고가도로") >= 0;
        return false;
    }











    static String joinFacilityEntry(Vals.W w, int kind, int dir, String name) {
        if (w == null || (kind != 1 && kind != 2)) return name;
        String entry = kind == 1 ? UNDER_ENTRY : OVER_ENTRY;
        int max = Math.min(w.max, Out.HUD_CHARS);
        String dirWord = dir < 0 ? "좌측" : dir > 0 ? "우측" : "";
        String t = name == null ? "" : name.trim();
        if (t.length() == 0) {
            String withDir = dirWord.length() > 0 ? (dirWord + " " + entry) : entry;
            if (withDir.length() <= max) return withDir;
            return entry.length() <= max ? entry : (name == null ? "" : name);
        }
        if (dirWord.length() > 0 && hasAnyDirWord(w, name)) dirWord = "";
        String noDir;
        if (dupWord(w, entry, name)) {
            noDir = name;
        } else if (endsWithFacilityWord(name, kind)) {
            noDir = t + " 진입";
        } else if (hasFacilityWord(name, kind)) {
            noDir = name;
        } else {
            noDir = entry + " " + name;
        }
        String withDir = dirWord.length() > 0 ? (dirWord + " " + noDir) : noDir;
        if (withDir.length() <= max) return withDir;
        if (noDir.length() <= max) return noDir;
        return name;
    }

    private static String slug(Vals.W w, String s) {
        if (s == null) return "none";
        if (s == UNDER_ENTRY) return "under-entry";
        if (s == OVER_ENTRY) return "over-entry";
        if (w != null) for (int i = 0; i < w.words.length && i < SLUGS.length; i++) if (s == w.words[i]) return SLUGS[i];
        return "none";
    }

    private static void log(String s) {
        try {
            if (sink != null) sink.append(s).append('\n'); else Log.i(TAG, s);
        } catch (Throwable x) {

        }
    }



    public static String cp(Object u, Object a, Object b, String name) {
        String text = cp0(u, a, b, name, shortName(name, "cp"));
        return Near.cpWaiting() ? text : Out.clText(name, text);
    }


    private static String cp0(Object u, Object a, Object b, String raw, String name) {
        try {
            LaneStale.seen(u);
            int[] f = facts.get(u, a, b);
            String text = lastDescText;
            lastDescText = null;
            facIcon = 0;
            if (Near.cpWait(u, a, b, f)) return Out.cpNameKept(name);
            if (f == null || f.length < 6) {
                lastDesc = null;
                return name;
            }
            countDesc(f, text, raw);
            if (!on()) return name;
            if (f[5] != Near.ROUTE_SET) return name;
            int[] info = new int[2];
            int fi = Facility.icon(f[0], f[2], f[4] != 0 ? f[3] : 0, text, raw, info, !"1".equals(prop(PROP_TOLL_OFF)), "1".equals(prop(PROP_RAREA_ON)));
            facIcon = fi;
            Words.note(f, text, raw, "1".equals(String.valueOf(Trig.env.prop("persist.gen5w.hud.textdump")).trim()), Trig.now());
            if (fi != lastFacCount) {
                lastFacCount = fi;
                if (fi != 0) log("EVT facility pic=" + fi + " proj=cp seq=" + EvtLine.next() + " pid=" + android.os.Process.myPid());
            }
            Vals.W wv = Vals.w();
            if (wv == null) return name;
            boolean facEntry = fi != 0 && info[1] == 1;
            String w = facEntry ? (info[0] == 1 ? UNDER_ENTRY : OVER_ENTRY) : cpWord(wv, f[0], f[2], f[3], f[4] != 0);
            boolean dup;
            String out;
            if (facEntry) {
                out = joinFacilityEntry(wv, info[0], cpFacilityDir(f[0], f[3], f[4] != 0), name);
                dup = out.equals(name) && dupWord(wv, w, name);
            } else {
                dup = w != null && dupWord(wv, w, name);
                out = dup ? name : join(wv, w, name);
            }
            String line = "Word: proj=cp type=" + f[0] + " angle=" + (f[4] != 0 ? String.valueOf(f[3]) : "none") + " word=" + slug(wv, w) + (fi != 0 ? " fac=" + fi : "") + (dup ? " dup=yes" : (out == name && w != null ? " fit=no" : ""));
            if (!line.equals(lastLine)) {
                lastLine = line;
                log(line);
            }
            return out;
        } catch (Throwable t) {
            Trig.err("word-cp", t);
            return name;
        }
    }


    public static String aa(int event, int side, String name) {
        aaRaw = name;
        String[] pair = aa0(event, side, name, shortName(name, "aa"));
        return Out.clTextAa(name, pair[0], pair[1]);
    }


    private static String[] aa0(int event, int side, String raw, String name) {
        try {
            if (!on()) return new String[]{name, name};
            Vals.W wv = Vals.w();
            if (wv == null) return new String[]{name, name};
            int[] info = new int[2];
            int fi = aafacOn() ? aaFacility(event, side, raw, info) : 0;
            boolean facEntry = fi != 0 && info[1] == 1;
            String baseW = facEntry ? (info[0] == 1 ? UNDER_ENTRY : OVER_ENTRY) : aaWordTable(wv, event, side);
            String w = facEntry ? (info[0] == 1 ? UNDER_ENTRY : OVER_ENTRY) : aaWord(wv, event, side);
            String idOut = joinRaw(wv, baseW, name);
            boolean dup;
            String out;
            if (facEntry) {
                out = joinFacilityEntry(wv, info[0], aaFacilityDir(side), name);
                dup = out.equals(name) && dupWord(wv, w, name);
            } else {
                dup = w != null && dupWord(wv, w, name);
                out = dup ? name : join(wv, w, name);
            }
            String line = "Word: proj=aa event=" + event + " side=" + side + " word=" + slug(wv, w) + (fi != 0 ? " fac=" + fi : "") + (dup ? " dup=yes" : (out == name && w != null ? " fit=no" : ""));
            if (!line.equals(lastLine)) {
                lastLine = line;
                log(line);
            }
            return new String[]{out, idOut};
        } catch (Throwable t) {
            Trig.err("word-aa", t);
            return new String[]{name, name};
        }
    }



    static final String PROP_AAFAC_ON = "persist.gen5w.hud.aafac.on";
    private static boolean aafac;
    private static long aafacAt = -100000L;
    private static volatile String aaRaw;
    private static int lastAaFacCount;


    static synchronized boolean aafacOn() {
        try {
            long t = Trig.now();
            if (t - aafacAt >= 3000L || t < aafacAt) {
                aafacAt = t;
                aafac = "1".equals(prop(PROP_AAFAC_ON));
            }
            return aafac;
        } catch (Throwable x) {
            return false;
        }
    }







    static int aaType(int event, int side) {
        boolean l = side == Turns.LEFT, r = side == Turns.RIGHT;
        switch (event) {
            case 4: return l ? 1 : r ? 2 : -1;
            case 3: return l ? 49 : r ? 50 : -1;
            case 5: return l ? 47 : r ? 48 : -1;
            case 14: return l ? 13 : r ? 14 : 3;
            case Turns.AA_FORK: return l ? 13 : r ? 14 : -1;
            case Turns.AA_ON_RAMP: return 9;
            case Turns.AA_OFF_RAMP: return l ? 22 : r ? 23 : 8;
            case 6: return 4;
            case 2: return 5;
            default: return -1;
        }
    }


    static int aaFacility(int event, int side, String raw, int[] info) {
        int type = aaType(event, side);
        if (type < 0 || raw == null) {
            if (info != null && info.length >= 2) { info[0] = 0; info[1] = 0; }
            return 0;
        }
        return Facility.icon(type, 0, 0, null, raw, info, !"1".equals(prop(PROP_TOLL_OFF)), "1".equals(prop(PROP_RAREA_ON)));
    }





    public static int aaFacilityIcon(int event, int side) {
        try {
            if (!aafacOn() || !on()) return 0;
            int fi = aaFacility(event, side, aaRaw, null);
            if (fi != lastAaFacCount) {
                lastAaFacCount = fi;
                if (fi != 0) log("EVT facility pic=" + fi + " proj=aa seq=" + EvtLine.next() + " pid=" + android.os.Process.myPid());
            }
            return fi;
        } catch (Throwable t) {
            return 0;
        }
    }



    static String descKind(String text) {
        if (text == null) return null;
        if (text.indexOf("지하차도") >= 0) return "underpass";
        if (text.indexOf("고가") >= 0) return "overpass";
        if (text.indexOf("터널") >= 0) return "tunnel";
        return "none";
    }


    public static synchronized void desc(Object v, String text) {
        try {
            lastDesc = descKind(text);
            lastDescText = text;
        } catch (Throwable t) {
            lastDesc = null;
            lastDescText = null;
        }
    }

    private static void countDesc(int[] f, String text, String name) {
        String k = lastDesc;
        lastDesc = null;
        if (k == null) {

            if (descKind(name) == null || "none".equals(descKind(name))) return;
            k = "none";
        }
        int a = 0;
        boolean known = f[4] != 0;
        if (known) {
            a = f[3] % 360;
            if (a > 180) a -= 360;
            if (a < -180) a += 360;
            a = Math.round(a / 15f) * 15;
        }
        String road = descKind(name);
        String line = "EVT cp-desc kind=" + k + " road=" + (road == null ? "none" : road) + " app=" + appToken() + " type=" + f[0] + " angle=" + (known ? String.valueOf(a) : "none") + Words.tail(text, name, Trig.now());
        if (line.equals(lastCount)) return;
        lastCount = line;
        log(line + " seq=" + EvtLine.next() + " pid=" + android.os.Process.myPid());
    }

    private static java.lang.reflect.Method appM;
    private static boolean appTried;


    private static String appToken() {
        try {
            if (!appTried) {
                appTried = true;
                appM = Class.forName("com.jmk.hud.Evt").getDeclaredMethod("appToken");
                appM.setAccessible(true);
            }
            if (appM == null) return "unknown";
            Object o = appM.invoke(null);
            String t = o == null ? "" : o.toString();
            return t.length() > 0 && t.length() <= 24 && t.matches("[a-z0-9-]+") ? t : "unknown";
        } catch (Throwable x) {
            appM = null;
            return "unknown";
        }
    }


    static synchronized void reset() {
        lastLine = "";
        lastDesc = null;
        lastDescText = null;
        facIcon = 0;
        lastCount = "";
        lastFacCount = 0;
        shortLast = null;
        aaRaw = null;
        lastAaFacCount = 0;
        aafacAt = -100000L;
        aafac = false;
        Words.reset();
        onAt = -100000L;
        onSeen = false;
        on = false;
    }
}

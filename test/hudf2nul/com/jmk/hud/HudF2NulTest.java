package com.jmk.hud;

import java.util.Arrays;

/**
 * jmk-autoplay-hud h41: pure JVM boundary unit tests for {@link HudF2Nul}
 * (default OFF preservation, opt-in ON UTF-16LE trailing 00 00 NUL padding, empty string, ASCII,
 * Korean, mixed text, duplicate NUL prevention, idempotence, 38/39-char max-length cap, surrogate-safe
 * cut, blank/non-0xF2 pass-through, and 31B KitKat property name limit).
 */
public final class HudF2NulTest {
    private static int ok, bad;

    private static void eq(String what, int want, int got) {
        if (want == got) {
            ok++;
        } else {
            bad++;
            System.out.println("FAIL  " + what + ": want " + want + ", got " + got);
        }
    }

    private static void is(String what, boolean cond) {
        eq(what, 1, cond ? 1 : 0);
    }

    private static void bytesEq(String what, byte[] want, byte[] got) {
        if (Arrays.equals(want, got)) {
            ok++;
        } else {
            bad++;
            System.out.println("FAIL  " + what + ": want " + hex(want) + ", got " + hex(got));
        }
    }

    private static String hex(byte[] b) {
        if (b == null) return "null";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < b.length; i++) {
            if (i > 0) sb.append(' ');
            sb.append(String.format("%02x", b[i] & 0xFF));
        }
        return sb.toString();
    }

    private static HudF2Nul.PropSource fixedProp(final String value) {
        return new HudF2Nul.PropSource() {
            public String get(String key) {
                return HudF2Nul.PROP_ON.equals(key) ? value : "";
            }
        };
    }

    private static byte[] rawF2(int count, int type, int next, String text) throws Exception {
        byte[] b = text.getBytes("UTF-16LE");
        int n = Math.min(b.length, HudF2Nul.MAX_TEXT_BYTES);
        byte[] f = new byte[HudF2Nul.HEADER_LEN + n];
        f[0] = (byte) 0xF2;
        f[1] = (byte) count;
        f[2] = (byte) type;
        f[3] = (byte) next;
        f[4] = 0;
        System.arraycopy(b, 0, f, HudF2Nul.HEADER_LEN, n);
        return f;
    }

    private static byte[] concatNul(byte[] f) {
        byte[] out = new byte[f.length + 2];
        System.arraycopy(f, 0, out, 0, f.length);
        return out;
    }

    private static void testPropNameAndDefaultOff() throws Exception {
        HudF2Nul.resetForTest();
        byte[] utf8 = HudF2Nul.PROP_ON.getBytes("UTF-8");
        eq("prop name exact length", 26, utf8.length);
        is("prop name <= 31B KitKat limit", utf8.length <= 31);
        is("default isOn() is false", !HudF2Nul.isOn());

        // When OFF (default / "0" / "false"), padFrame returns exact same reference untouched
        byte[] ko = rawF2(1, 0x43, 0, "우회전");
        byte[] offDefault = HudF2Nul.padFrame(ko);
        is("default OFF returns same ref", offDefault == ko);
        eq("default OFF length unchanged (11B)", 11, offDefault.length);

        HudF2Nul.setPropSource(fixedProp("0"));
        is("prop 0 -> OFF", !HudF2Nul.isOn());
        is("prop 0 returns same ref", HudF2Nul.padFrame(ko) == ko);

        HudF2Nul.setPropSource(fixedProp("false"));
        is("prop false -> OFF", !HudF2Nul.isOn());
        bytesEq("OFF encodeText no NUL", "예단포1로".getBytes("UTF-16LE"), HudF2Nul.encodeText("예단포1로"));
        bytesEq("OFF buildFrame matches legacy", ko, HudF2Nul.buildFrame(1, 0x43, 0, "우회전"));
    }

    private static void testEmptyAsciiKoreanWhenOn() throws Exception {
        HudF2Nul.resetForTest();
        HudF2Nul.setPropSource(fixedProp("1"));
        is("prop 1 -> ON", HudF2Nul.isOn());

        // 1) Empty string payload (5B header only -> 7B with 00 00)
        byte[] empty = rawF2(1, 0x43, 0, "");
        byte[] emptyPad = HudF2Nul.padFrame(empty);
        eq("empty padded len 7", 7, emptyPad.length);
        bytesEq("empty padded bytes", new byte[] { (byte) 0xF2, 1, 0x43, 0, 0, 0, 0 }, emptyPad);
        bytesEq("empty encodeText -> 00 00", new byte[] { 0, 0 }, HudF2Nul.encodeText(""));

        // 2) English / ASCII ("ABC": UTF-16LE ends with 43 00 -> MUST NOT confuse single 00 with NUL!)
        byte[] en = rawF2(1, 0x43, 0, "ABC");
        eq("ASCII 'C' last byte is 0x00", 0x00, en[en.length - 1] & 0xFF);
        eq("ASCII 'C' second-last byte is 0x43", 0x43, en[en.length - 2] & 0xFF);
        byte[] enPad = HudF2Nul.padFrame(en);
        eq("ASCII padded len 13 (5+6+2)", 13, enPad.length);
        bytesEq("ASCII padded exact bytes", concatNul(en), enPad);

        // 3) Korean ("우회전" and "예단포1로" from GitHub #8 report)
        byte[] ko1 = rawF2(1, 0x43, 0, "우회전");
        byte[] ko1Pad = HudF2Nul.padFrame(ko1);
        eq("Korean 우회전 padded len 13", 13, ko1Pad.length);
        bytesEq("Korean 우회전 padded bytes", concatNul(ko1), ko1Pad);

        byte[] ko2 = rawF2(2, 0x43, 0x46, "예단포1로");
        byte[] ko2Pad = HudF2Nul.padFrame(ko2);
        eq("Korean 예단포1로 padded len 17", 17, ko2Pad.length);
        bytesEq("Korean 예단포1로 padded bytes", concatNul(ko2), ko2Pad);
        eq("header count preserved", 2, ko2Pad[1] & 0xFF);
        eq("header type preserved", 0x43, ko2Pad[2] & 0xFF);
        eq("header next preserved", 0x46, ko2Pad[3] & 0xFF);

        // 4) Case-insensitive "TRUE" enables too
        HudF2Nul.setPropSource(fixedProp("TRUE"));
        is("prop TRUE -> ON", HudF2Nul.isOn());
        bytesEq("TRUE buildFrame pads NUL", concatNul(ko1), HudF2Nul.buildFrame(1, 0x43, 0, "우회전"));
    }

    private static void testDuplicateNulPreventionAndIdempotence() throws Exception {
        HudF2Nul.resetForTest();
        HudF2Nul.setPropSource(fixedProp("1"));

        // Already ends with \u0000 in input string -> exact same reference, NO duplicate 00 00
        byte[] alreadyKo = rawF2(1, 0x43, 0, "우회전\u0000");
        byte[] resKo = HudF2Nul.padFrame(alreadyKo);
        is("already NUL Korean returns same ref", resKo == alreadyKo);
        eq("already NUL Korean len unchanged (13B)", 13, resKo.length);

        byte[] alreadyEn = rawF2(1, 0x43, 0, "A\u0000");
        byte[] resEn = HudF2Nul.padFrame(alreadyEn);
        is("already NUL ASCII returns same ref", resEn == alreadyEn);
        eq("already NUL ASCII len unchanged (9B)", 9, resEn.length);

        // Idempotence: padFrame(padFrame(x)) == padFrame(x)
        byte[] once = HudF2Nul.padFrame(rawF2(1, 0x43, 0, "예단포1로"));
        byte[] twice = HudF2Nul.padFrame(once);
        is("padFrame is idempotent (same ref)", twice == once);
        eq("idempotent len 17B", 17, twice.length);

        // Idempotence on empty frame
        byte[] emptyOnce = HudF2Nul.padFrame(rawF2(1, 0x43, 0, ""));
        byte[] emptyTwice = HudF2Nul.padFrame(emptyOnce);
        is("empty padFrame is idempotent", emptyTwice == emptyOnce);
        eq("empty idempotent len 7B", 7, emptyTwice.length);
    }

    private static void testMaxLengthCapAndSurrogateBoundary() throws Exception {
        HudF2Nul.resetForTest();
        HudF2Nul.setPropSource(fixedProp("1"));

        // 38 Korean chars (76B payload, 81B frame) -> 83B frame (no char lost, ends with 00 00)
        StringBuilder sb38 = new StringBuilder();
        for (int i = 0; i < 38; i++) sb38.append('가');
        byte[] f38 = rawF2(1, 0x43, 0, sb38.toString());
        eq("38-char raw frame len 81", 81, f38.length);
        byte[] p38 = HudF2Nul.padFrame(f38);
        eq("38-char padded len 83 (MAX_FRAME_BYTES)", 83, p38.length);
        bytesEq("38-char padded preserves all 38 chars + NUL", concatNul(f38), p38);

        // 39 Korean chars (78B payload, 83B frame) -> capped at 83B (38 chars + 00 00)
        StringBuilder sb39 = new StringBuilder(sb38.toString());
        sb39.append('나');
        byte[] f39 = rawF2(1, 0x43, 0, sb39.toString());
        eq("39-char raw frame len 83", 83, f39.length);
        byte[] p39 = HudF2Nul.padFrame(f39);
        eq("39-char padded stays <= 83B", 83, p39.length);
        eq("39-char padded ends with 00 (lo)", 0, p39[81] & 0xFF);
        eq("39-char padded ends with 00 (hi)", 0, p39[82] & 0xFF);
        bytesEq("39-char padded equals 38-char + NUL", p38, p39);

        // 39 chars where 39th is already \u0000 (78B payload ending in 00 00) -> untouched same ref!
        byte[] f38Nul = rawF2(1, 0x43, 0, sb38.toString() + "\u0000");
        is("38+NUL (83B) untouched same ref", HudF2Nul.padFrame(f38Nul) == f38Nul);

        // Surrogate pair straddling char index 37..38: high surrogate at 37 must NOT be left dangling
        StringBuilder sbSur = new StringBuilder();
        for (int i = 0; i < 37; i++) sbSur.append('A');
        sbSur.append("\uD83D\uDE97"); // car emoji (2 UTF-16 code units at indices 37, 38)
        byte[] fSur = rawF2(1, 0x43, 0, sbSur.toString());
        eq("surrogate frame len 83", 83, fSur.length);
        byte[] pSur = HudF2Nul.padFrame(fSur);
        eq("surrogate-safe cut drops dangling high surrogate -> 81B (5 + 74 + 2)", 81, pSur.length);
        eq("surrogate-safe ends with 00 (lo)", 0, pSur[79] & 0xFF);
        eq("surrogate-safe ends with 00 (hi)", 0, pSur[80] & 0xFF);
        eq("char 36 is still 'A' (0x41)", 0x41, pSur[77] & 0xFF);
    }

    private static void testBlankAndMalformedPassThrough() {
        HudF2Nul.resetForTest();
        HudF2Nul.setPropSource(fixedProp("1"));

        is("null -> null", HudF2Nul.padFrame(null) == null);

        // Blank frame {0xF2, 0} never padded
        byte[] blank = new byte[] { (byte) 0xF2, 0 };
        is("blank {0xF2, 0} untouched", HudF2Nul.padFrame(blank) == blank);
        bytesEq("buildFrame(0, ...) returns {0xF2, 0}", blank, HudF2Nul.buildFrame(0, 0, 0, "ignored"));

        // 5-byte frame with count=0 never padded
        byte[] zeroCount = new byte[] { (byte) 0xF2, 0, 0x43, 0, 0 };
        is("count=0 5B frame untouched", HudF2Nul.padFrame(zeroCount) == zeroCount);

        // Non-0xF2 frame (e.g. 0xF1 lane frame) untouched
        byte[] laneFrame = new byte[] { (byte) 0xF1, 2, 0, 1, 2, 0x41, 0x00 };
        is("0xF1 lane frame untouched", HudF2Nul.padFrame(laneFrame) == laneFrame);

        // Odd payload length (malformed) untouched
        byte[] oddPayload = new byte[] { (byte) 0xF2, 1, 0x43, 0, 0, 0x41 };
        is("odd payload untouched", HudF2Nul.padFrame(oddPayload) == oddPayload);
    }

    public static void main(String[] args) throws Exception {
        testPropNameAndDefaultOff();
        testEmptyAsciiKoreanWhenOn();
        testDuplicateNulPreventionAndIdempotence();
        testMaxLengthCapAndSurrogateBoundary();
        testBlankAndMalformedPassThrough();
        System.out.println("hudf2nul: " + ok + " ok, " + bad + " bad");
        System.exit(bad == 0 ? 0 : 1);
    }
}

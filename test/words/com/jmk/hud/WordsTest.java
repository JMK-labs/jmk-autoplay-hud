package com.jmk.hud;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;

/**
 * jmk-autoplay-hud 0.3.20: Words (the wording test aid) on the Mac JVM: the word file, the masks, the stripping of names, the dump line and its switch. The word list here is the test's own.
 */
public final class WordsTest {
    static int ok, bad;

    static void eq(String w, Object want, Object got) {
        if (String.valueOf(want).equals(String.valueOf(got))) ok++;
        else { bad++; System.out.println("FAIL " + w + ": want " + want + " got " + got); }
    }

    static void write(File f, String s) throws Exception {
        FileOutputStream o = new FileOutputStream(f);
        o.write(s.getBytes("UTF-8"));
        o.close();
    }

    static String last() {
        List<String> l = android.util.Log.LINES;
        return l.isEmpty() ? null : l.get(l.size() - 1);
    }

    public static void main(String[] a) throws Exception {
        File f = File.createTempFile("words", ".txt");
        f.deleteOnExit();
        Words.WORDS = f.getPath();
        long t = 1000000L;
        // no file content: nothing active
        f.delete();
        Words.load(t);
        eq("no file: not active", false, Words.active());
        eq("no file: no tail", "", Words.tail("가나 다라", "가나", t));
        Words.note(new int[] { 2, 0, 0, 0, 0, 1, 100 }, "가나 다라 푸푸푸 마바사", "허허허허", true, t);
        Words.sent(67, "table", 13, 90f, "leafia");
        eq("no file: no dump line", 0, android.util.Log.LINES.size());

        write(f, "가나\n다라\n마바사\n아자\n\n차카\nXY\n");
        f.setLastModified(System.currentTimeMillis() + 1000L);
        t += 10000L;
        Words.load(t);
        eq("list loaded (blank line skipped)", true, Words.active());
        eq("mask: 가나 + 다라 + 마바사", 1 | 2 | 4, Words.mask("가나 다라 푸푸푸 마바사"));
        eq("mask: nothing", 0, Words.mask("푸쿠허로"));
        eq("mask: null", 0, Words.mask(null));
        eq("mask: XY and a number", 16 | 32, Words.mask("푸XY 3쿠쿠 차카"));
        eq("strip keeps listed words, hashes names", "가나 다라 # 마바사 / #,", Words.strip("가나 다라 푸푸 마바사 / 쿠쿠,"));
        eq("strip: one # for a run of name characters", "#", Words.strip("푸쿠허푸쿠허"));
        eq("strip: digits and marks stay", "3 차카 ,", Words.strip("3 차카 ,"));
        eq("strip: Latin names", "# XY", Words.strip("ABC XY"));
        eq("strip: the longest listed word wins", "마바사", Words.strip("마바사"));
        eq("strip: null", "", Words.strip(null));
        eq("strip never shows a character of a name", false, Words.strip("김철수푸 가나").contains("김"));

        // a file larger than 4 KB is not read at all (an oversized line must not reach the stock app's thread)
        StringBuilder big = new StringBuilder("가나\n");
        for (int i = 0; i < 6000; i++) big.append('x');
        write(f, big.toString());
        f.setLastModified(System.currentTimeMillis() + 3000L);
        t += 10000L;
        Words.load(t);
        eq("an oversized file: no word is active", false, Words.active());
        write(f, "가나\n다라\n마바사\n아자\n\n차카\nXY\n");
        f.setLastModified(System.currentTimeMillis() + 5000L);
        t += 10000L;
        Words.load(t);
        eq("a normal file again: loaded", true, Words.active());

        // the fleet tail
        Words.note(new int[] { 2, 0, 0, 0, 0, 1, 100 }, "가나 다라 푸푸푸 마바사", "허허허허", false, t);
        eq("tail: masks of the description and the road name", " w=7 r=0", Words.tail("가나 다라 푸푸푸 마바사", "허허허허", t));
        // 0.3.19.4: Word.countDesc builds the line BEFORE Word.cp calls note(): the tail is of the texts it is given, never the masks note() kept from the message before
        eq("tail: this message's texts, not the last note's", " w=8 r=32", Words.tail("아자", "XY", t));
        eq("tail: no description in this message", " w=0 r=0", Words.tail(null, null, t));
        Words.sent(67, "table", 13, 90f, "leafia");
        eq("switch off: no dump line", 0, android.util.Log.LINES.size());

        // the dump
        Words.note(new int[] { 2, 0, 0, 0, 0, 1, 100 }, "가나 다라 푸푸푸 마바사", "허허허허 XY", true, t);
        Words.sent(81, "facility", 43, 0f, "near-facility");
        String l = last();
        eq("dump: one line", 1, android.util.Log.LINES.size());
        eq("dump: the facts, the pictures, the stripped wording", true,
                l != null && l.replaceAll("^t=\\d+ ", "").equals("type=2 side=0 junction=0 exit=none far=81(facility) near=43@0(near-facility) desc=가나 다라 # 마바사 road=# XY dm=7 rm=32"));
        Words.sent(81, "facility", 43, 0f, "near-facility");
        eq("dump: the same again is not written twice", 1, android.util.Log.LINES.size());
        Words.note(new int[] { 1, 0, 0, 30, 1, 1, 90 }, "아자", "", true, t);
        Words.sent(72, "table", 31, 270f, "leafia");
        eq("dump: a new maneuver, exit known", true, last().contains("type=1 side=0 junction=0 exit=30 far=72(table) near=31@270(leafia) desc=아자 road= dm=8 rm=0"));
        Words.reset();
        Words.sent(72, "table", 31, 270f, "leafia");
        eq("dump: after a reset the same line is written", 3, android.util.Log.LINES.size());

        // a changed file is read again
        write(f, "타파\n");
        f.setLastModified(System.currentTimeMillis() + 5000L);
        Words.load(t + 1000L);
        eq("reload within the interval: still the old list", 1 | 2 | 4 | 8, Words.mask("가나 다라 마바사 아자") & 15);
        Words.load(t + 20000L);
        eq("reload after the interval: the new list", 1, Words.mask("타파 가나"));

        // 0.3.19.4: a byte order mark at the start of the file is not part of the first word
        write(f, "\uFEFF타파\r\n가나\r\n");
        f.setLastModified(System.currentTimeMillis() + 9000L);
        Words.load(t + 40000L);
        eq("BOM and CRLF: the first word still counts", 1 | 2, Words.mask("타파 가나"));
        // 0.3.19.4: the tail loads the list itself (countDesc can run before any note): a new file shows in the next fleet line
        write(f, "아자\n");
        f.setLastModified(System.currentTimeMillis() + 13000L);
        eq("tail: reloads the changed file", " w=1 r=0", Words.tail("아자", "", t + 60000L));
        f.delete();
        eq("tail: the file removed, no tail", "", Words.tail("아자", "", t + 80000L));

        if (bad == 0) System.out.println("words: all " + ok + " passed");
        else System.out.println("words: " + bad + " FAILED, " + ok + " passed");
        if (bad != 0) System.exit(1);
    }
}

package com.leafia.kr;

/** test stub: Leafia's lane log call, the note and the frame as they were at the call */
public final class LeafiaLane {
    public static String note;
    public static byte[] after;

    public static void capture(String t, String c, int m, byte[] b, byte[] a, String n) {
        note = n;
        after = a.clone();
    }
}

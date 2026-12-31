package com.leafia.kr;


public final class LeafiaLane {
    public static String note;
    public static byte[] after;

    public static void capture(String t, String c, int m, byte[] b, byte[] a, String n) {
        note = n;
        after = a.clone();
    }
}

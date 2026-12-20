package android.util;
public class Log { public static int i(String t, String m) { System.err.println(t + ": " + m); return 0; } public static int w(String t, String m) { return i(t, "W " + m); } }

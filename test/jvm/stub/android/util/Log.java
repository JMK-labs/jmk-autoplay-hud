package android.util;
/** JVM stub (test/jvm): the lines are kept for the tests and printed to stderr. */
public class Log {
    public static final java.util.List<String> LINES = new java.util.ArrayList<String>();
    public static int i(String t, String m) { LINES.add(t + ": " + m); System.err.println(t + ": " + m); return 0; }
    public static int w(String t, String m) { return i(t, "W " + m); }
    public static int d(String t, String m) { return i(t, m); }
    public static int e(String t, String m) { return i(t, "E " + m); }
}

package android.util;
public class Log {
    public static final java.util.List<String> LINES = new java.util.ArrayList<String>();
    public static int i(String t, String m) { LINES.add(m); return 0; }
    public static int w(String t, String m) { LINES.add("W " + m); return 0; }
}

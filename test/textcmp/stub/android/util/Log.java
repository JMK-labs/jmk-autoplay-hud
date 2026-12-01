package android.util;
public class Log {
    public static final java.util.ArrayList<String> LINES = new java.util.ArrayList<String>();
    public static int i(String t, String m) { synchronized (LINES) { LINES.add(m); } return 0; }
}

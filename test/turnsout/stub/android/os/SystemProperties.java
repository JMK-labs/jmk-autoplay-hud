package android.os;

public class SystemProperties {
    public static final java.util.HashMap<String, String> VALUES = new java.util.HashMap<String, String>();
    public static String get(String k, String d) { String v = VALUES.get(k); return v == null ? d : v; }
}

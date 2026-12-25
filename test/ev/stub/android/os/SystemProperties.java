package android.os;
public class SystemProperties {
    public static final java.util.Map<String, String> P = new java.util.HashMap<String, String>();
    public static String get(String k) { return get(k, ""); }
    public static String get(String k, String d) { String v = P.get(k); return v == null ? d : v; }
    public static void set(String k, String v) { P.put(k, v); }
}

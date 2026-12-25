package android.os;

/** test stub: one map of properties */
public class SystemProperties {
    private static final java.util.HashMap<String, String> P = new java.util.HashMap<String, String>();

    public static String get(String key) { return get(key, ""); }

    public static String get(String key, String def) {
        String v = P.get(key);
        return v == null || v.length() == 0 ? def : v;
    }

    public static void set(String key, String value) { P.put(key, value); }
}

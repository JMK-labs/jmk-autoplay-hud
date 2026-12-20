package android.os;
/** test stub (0.7.1): the switches TurnsOut reads; the test sets VALUES */
public class SystemProperties {
    public static final java.util.HashMap<String, String> VALUES = new java.util.HashMap<String, String>();
    public static String get(String k, String d) { String v = VALUES.get(k); return v == null ? d : v; }
}

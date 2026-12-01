package android.os;
public class Bundle {
    private final java.util.HashMap<String, Object> m = new java.util.HashMap<String, Object>();
    public void put(String k, Object v) { m.put(k, v); }
    public Object get(String k) { return m.get(k); }
}

package android.os;
public class Bundle {
    public final java.util.HashMap<String, Object> m = new java.util.HashMap<String, Object>();
    public void put(String k, Object v) { m.put(k, v); }
    public java.util.HashMap<String, Object> all() { return m; }
    public Object get(String k) { return m.get(k); }
    public void putBinder(String k, IBinder v) { m.put(k, v); }
    public IBinder getBinder(String k) { Object o = m.get(k); return o instanceof IBinder ? (IBinder) o : null; }
}

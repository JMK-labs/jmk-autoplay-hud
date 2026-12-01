package android.content;
import android.os.Bundle;
public class Intent {
    private final Bundle b = new Bundle();
    public Intent putExtra(String k, String v) { b.put(k, v); return this; }
    public Intent putExtra(String k, long v) { b.put(k, Long.valueOf(v)); return this; }
    public Bundle getExtras() { return b; }
    public String getStringExtra(String k) { Object o = b.get(k); return o instanceof String ? (String) o : null; }
}

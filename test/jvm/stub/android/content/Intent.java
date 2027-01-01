package android.content;
import android.os.Bundle;
public class Intent {
    public static final int FLAG_RECEIVER_FOREGROUND = 0x10000000;
    private final Bundle b = new Bundle();
    private final String action;
    public Intent() { action = null; }
    public Intent(String action) { this.action = action; }
    public String getAction() { return action; }
    public Intent addFlags(int f) { return this; }
    public Intent putExtra(String k, String v) { b.put(k, v); return this; }
    public Intent putExtra(String k, int v) { b.put(k, Integer.valueOf(v)); return this; }
    public Intent putExtra(String k, boolean v) { b.put(k, Boolean.valueOf(v)); return this; }
    public boolean getBooleanExtra(String k, boolean def) { Object o = b.get(k); return o instanceof Boolean ? ((Boolean) o).booleanValue() : def; }
    public Intent putExtra(String k, long v) { b.put(k, Long.valueOf(v)); return this; }
    public Bundle getExtras() { return b; }
    public Intent putExtras(Bundle x) { for (java.util.Map.Entry<String, Object> e : x.all().entrySet()) b.put(e.getKey(), e.getValue()); return this; }
    public String getStringExtra(String k) { Object o = b.get(k); return o instanceof String ? (String) o : null; }
    public int getIntExtra(String k, int def) { Object o = b.get(k); return o instanceof Integer ? ((Integer) o).intValue() : def; }
}

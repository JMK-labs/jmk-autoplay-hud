package android.content;
import java.util.ArrayList;
import java.util.List;
/** test/ev: broadcasts reach the receivers that asked for them, at once */
public class Context {
    static final class R { BroadcastReceiver r; IntentFilter f; }
    static final List<R> RS = new ArrayList<R>();
    public static Object dipo;
    public static final List<Intent> SENT = new ArrayList<Intent>();
    public Context getApplicationContext() { return this; }
    public Intent registerReceiver(BroadcastReceiver r, IntentFilter f, String p, android.os.Handler h) { R x = new R(); x.r = r; x.f = f; RS.add(x); return null; }
    public void sendBroadcast(Intent i) { SENT.add(i); for (R x : RS) if (x.f.actions.contains(i.getAction())) x.r.onReceive(this, i); }
    public Object getSystemService(String n) { return "dipo".equals(n) ? dipo : null; }
}

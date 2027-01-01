package android.content;
public class Context {
    public static final java.util.List<String> REG = new java.util.ArrayList<String>();
    public Context getApplicationContext() { return this; }
    public Object getSystemService(String name) { return null; }
    public Intent registerReceiver(BroadcastReceiver r, IntentFilter f) { return registerReceiver(r, f, null, null); }
    public Intent registerReceiver(BroadcastReceiver r, IntentFilter f, String permission, android.os.Handler h) {
        REG.add(f.action + "|" + permission + "|" + (r != null));
        return null;
    }
    public void sendBroadcast(Intent i) { }
}

package android.os;
import java.util.ArrayList;
import java.util.List;
/** test/ev: every handler's work in one queue on the test's clock; {@link #run(long)} lets time pass */
public class Handler {
    static final class Job { long at; Runnable r; Handler h; }
    static final List<Job> Q = new ArrayList<Job>();
    public Handler(Looper l) { }
    public boolean post(Runnable r) { return postDelayed(r, 0); }
    public boolean postDelayed(Runnable r, long ms) { Job j = new Job(); j.at = SystemClock.now + ms; j.r = r; j.h = this; Q.add(j); return true; }
    public void removeCallbacks(Runnable r) { for (int i = Q.size() - 1; i >= 0; i--) if (Q.get(i).r == r && Q.get(i).h == this) Q.remove(i); }
    public static void run(long ms) {
        long end = SystemClock.now + ms;
        while (true) {
            Job n = null;
            for (Job j : Q) if (j.at <= end && (n == null || j.at < n.at)) n = j;
            if (n == null) break;
            Q.remove(n);
            SystemClock.now = Math.max(SystemClock.now, n.at);
            n.r.run();
        }
        SystemClock.now = end;
    }
    public static int queued() { return Q.size(); }
}

package android.os;
import java.util.ArrayList;
import java.util.List;
/** test/ev: a Binder of another process: {@link #die()} */
public class Binder implements IBinder {
    public final List<DeathRecipient> links = new ArrayList<DeathRecipient>();
    public boolean dead;
    public void linkToDeath(DeathRecipient r, int f) throws RemoteException { if (dead) throw new RemoteException(); links.add(r); }
    public boolean unlinkToDeath(DeathRecipient r, int f) { return links.remove(r); }
    public void die() { dead = true; for (DeathRecipient r : new ArrayList<DeathRecipient>(links)) r.binderDied(); links.clear(); }
}

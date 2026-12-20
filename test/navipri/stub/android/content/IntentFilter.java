package android.content;

import java.util.ArrayList;
import java.util.List;

public class IntentFilter {
    public String action;
    public final List<String> actions = new ArrayList<String>();

    public IntentFilter() {
    }

    public IntentFilter(String a) {
        action = a;
        actions.add(a);
    }

    public void addAction(String a) {
        if (action == null) action = a;
        actions.add(a);
    }
}

package com.leafia.kr;

import java.util.ArrayList;
import java.util.List;

/** test stand-in of Leafia's LeafiaNav (the fields and the method Out.aaPrimary reads), made by the tests */
public final class LeafiaNav {
    private LeafiaNav() {
    }

    public static final class Snapshot {
        public boolean fresh;
        public int currentDistance;
        public List steps;

        public static Snapshot of(boolean fresh, int cur, int... types) {
            Snapshot s = new Snapshot();
            s.fresh = fresh;
            s.currentDistance = cur;
            List<Step> l = new ArrayList<Step>();
            for (int t : types) l.add(new Step(t));
            s.steps = l;
            return s;
        }
    }

    public static final class Step {
        final int type;

        public Step(int type) {
            this.type = type;
        }

        public int type() {
            return type;
        }
    }
}

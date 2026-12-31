package com.leafia.kr;

import java.util.List;






public final class LeafiaNav {
    private LeafiaNav() {
    }

    public static final class Snapshot {
        public boolean fresh;
        public int currentDistance;
        public List steps;

        private Snapshot() {
        }
    }

    public static final class Step {
        private Step() {
        }

        public int type() {
            throw new RuntimeException("stub");
        }
    }
}

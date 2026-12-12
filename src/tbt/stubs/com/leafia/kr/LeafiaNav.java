package com.leafia.kr;

import java.util.List;

/**
 * Compile-only stub (jmk-autoplay-hud 0.6.5): what Out.aaPrimary reads of Leafia's own com.leafia.kr.LeafiaNav in the HKMC_GPM build (public static classes Snapshot and Step,
 * public final fields fresh, currentDistance, steps; public Step.type()). Never built into a dex: the set scripts compile it on the class path only, and only com/jmk/hud goes in.
 * The fields are not final here on purpose: a final field with a constant would be folded into Out by javac (the build's fields are final and read with iget).
 */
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

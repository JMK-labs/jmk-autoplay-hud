package com.leafia.kr;


public final class LeafiaTurn {
    private static final ThreadLocal<Boolean> REPLAY = new ThreadLocal<Boolean>();

    private LeafiaTurn() {
    }


    public static void replay(Runnable r) {
        REPLAY.set(Boolean.TRUE);
        try {
            r.run();
        } finally {
            REPLAY.set(null);
        }
    }
}

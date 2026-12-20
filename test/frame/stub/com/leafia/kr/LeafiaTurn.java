package com.leafia.kr;

/** test stand-in of Leafia's LeafiaTurn: only its private REPLAY mark (a ThreadLocal set to TRUE while LeafiaTurn.replay calls the stock onNextTurn), as Out.leafiaReplay reads it */
public final class LeafiaTurn {
    private static final ThreadLocal<Boolean> REPLAY = new ThreadLocal<Boolean>();

    private LeafiaTurn() {
    }

    /** runs r as LeafiaTurn.replay runs the stock call: the mark TRUE around it, cleared in a finally */
    public static void replay(Runnable r) {
        REPLAY.set(Boolean.TRUE);
        try {
            r.run();
        } finally {
            REPLAY.set(null);
        }
    }
}

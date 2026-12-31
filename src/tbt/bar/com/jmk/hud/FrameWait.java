package com.jmk.hud;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */






















final class FrameWait {
    static final int GO = 0, WAIT = 1;
    static final long LIMIT_MS = 3000L;

    private static final int NO_METRES = 0, OLD = 1, LEFT = 2;


    private int shown = -1;

    private int idx = -1;
    private int kind, metres;
    private long since;
    private int wait;

    String why;
    int n;
    long ms;


    int update(int i, int m, int last, int near, int rise, long now, boolean limit) {
        why = null;
        if (shown < 0 || i == shown) return go(i, idx >= 0 ? "back" : null, now);
        boolean own;
        if (m < 0) {
            own = false;
            if (idx != i) kind = NO_METRES;
        } else if (idx == i && kind == OLD) own = m != metres;
        else if (idx == i && kind == LEFT) own = m > metres + rise;
        else {
            kind = last >= 0 && m == last ? OLD : last >= 0 && m < last && m <= near ? LEFT : NO_METRES;
            metres = m;
            own = kind == NO_METRES;
        }
        if (own) return go(i, idx >= 0 ? "new" : null, now);
        if (idx < 0) {
            since = now;
            n = 0;
            wait++;
        }
        idx = i;
        n++;
        if (limit || now - since >= LIMIT_MS || now < since) return go(i, "cap", now);
        return WAIT;
    }

    private int go(int i, String how, long now) {
        if (idx >= 0) {
            wait++;
            ms = now - since;
        }
        why = how;
        shown = i;
        idx = -1;
        return GO;
    }


    void went(int i) { go(i, null, since); }


    int cannot(long now) { return idx < 0 ? GO : go(idx, "cap", now); }

    boolean began() { return idx >= 0 && n == 1; }

    int shown() { return shown; }


    int index() { return idx; }

    String kind() { return kind == OLD ? "old" : kind == LEFT ? "left" : "none"; }


    int waiting() { return idx >= 0 ? wait : 0; }


    void end() {
        if (idx >= 0) wait++;
        idx = -1;
        shown = -1;
        why = null;
    }
}

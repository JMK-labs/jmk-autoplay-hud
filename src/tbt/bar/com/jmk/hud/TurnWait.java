package com.jmk.hud;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */






















final class TurnWait {
    static final int GO = 0, WAIT = 1, ALONE = 2;

    static final long LIMIT_MS = 2000L;

    private static final class Turn {
        final int key;
        final String name;

        Turn(int key, String name) {
            this.key = key;
            this.name = name;
        }

        boolean is(int k, String n) { return k == key && (n == null ? name == null : n.equals(name)); }
    }


    private Turn now, shown, of;

    private int metres = -1;
    private int state = GO;

    private boolean said, limit;

    private int wait;


    boolean update(int key, String name, int m, boolean lim) {
        limit = lim;
        said = name != null || now == null || now.key != key;
        boolean kind = now != null && now.key == key;
        if (said && (now == null || !now.is(key, name))) now = new Turn(key, name);
        if (m < 0) of = null;
        else if (m != metres || !kind || !(said || lim)) of = now;
        if (m >= 0) metres = m;
        return own();
    }

    private boolean own() { return of != null && of == now; }


    int settle(boolean passed) {
        if (own() && passed) return on(GO);
        if (own() && now == shown) return to(GO);
        if (!own() && (state == ALONE || (state == WAIT && (said || limit)))) return on(ALONE);
        return to(WAIT);
    }


    private int on(int st) {
        shown = now;
        return to(st);
    }

    private int to(int st) {
        if (st != state && (st == WAIT || state == WAIT)) wait++;
        return state = st;
    }


    int cannot() { return state != WAIT ? state : on(own() ? GO : ALONE); }


    void without() { end(); }

    int state() { return state; }


    int waiting() { return state == WAIT ? wait : 0; }


    void end() {
        now = shown = of = null;
        metres = -1;
        to(GO);
    }
}

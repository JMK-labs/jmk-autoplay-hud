package com.jmk.hud;

/**
 * jmk-autoplay-hud 0.8.5 (AGPL-3.0, as this package): the Android Auto turn that is not on the screen yet, one owner (Gemini on 9bf4da69, M1 / M2). The phone tells a turn in two messages, the
 * turn and then its metres; between them the stock's manager and Leafia still hold the metres of the turn before; and rule C (Out) may hold a turn back until its second update. Whose metres
 * those are, which turn is on the screen, and how long another one may wait is known here and nowhere else. Every event comes on the manager's own handler, the limit too ({@link Out#aaKeep}
 * posts it there), so nothing crosses a thread; only the guidance's end may come from another one (Out's lock). Plain Java: TurnWaitWalkTest walks every order of these events.
 *
 * <pre>
 * the phone's turn now \ state      | GO: it is on the screen     | WAIT: the old frame stays, one limit runs | ALONE: it is up without metres
 * ----------------------------------+-----------------------------+-------------------------------------------+-------------------------------
 * its metres, rule C lets it out    | GO                          | GO                                        | GO
 * its metres, rule C holds it back  | WAIT; the shown turn's own  | WAIT; the shown turn's own: GO            | WAIT; the shown turn's own: GO
 *                                   |   spike: GO                 |   (the phone went back to it)             |   (cannot be: rule C forgets)
 * no metres yet, a turn message     | WAIT                        | ALONE (two turns, no metres between)      | ALONE (this phone sends none)
 * the limit (2 s)                   | nothing (an old limit)      | with its metres GO (rule C's second       | nothing
 *                                   |                             |   update), without ALONE                  |
 * no limit can be set               | -                           | as at the limit                           | -
 * the departure (none by nature)    | GO, all forgotten           | the same                                  | the same
 * the guidance's end, reset         | GO, all forgotten           | the same, the limit is void               | the same
 * switched off (aapair 0)           | never asked: 0.8.4          | the same                                  | the same
 * </pre>
 * A turn is an event, a side and a road name (two right turns in a row differ by the name). Whose the metres are: a number that has changed, or that came with a distance message, is the turn's that
 * the phone tells now; Leafia forgets them when event or side change, so any it has then are new; an unchanged number beside another road name is still the turn's before.
 */
final class TurnWait {
    static final int GO = 0, WAIT = 1, ALONE = 2;
    /** the last limit: the field's slowest distance came 1.5 s after its turn (95,983 turns) */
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

    /** the phone's turn now, the one on the screen, the one whose metres Leafia holds (null: none) */
    private Turn now, shown, of;
    /** the last metres seen */
    private int metres = -1;
    private int state = GO;
    /** the update being handled: a turn message, the limit's */
    private boolean said, limit;
    /** a number for each wait: a limit of an older one is void */
    private int wait;

    /** One update of the manager. name: the road name that came with it (null: none: a distance message, or a destination); m: Leafia's metres (-1 none); lim: this update is the limit's. true: m is this turn's */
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

    /** what becomes of the update: passed = rule C lets it out (asked only with metres of its own) */
    int settle(boolean passed) {
        if (own() && passed) return on(GO);
        if (own() && now == shown) return to(GO);
        if (!own() && (state == ALONE || (state == WAIT && (said || limit)))) return on(ALONE);
        return to(WAIT);
    }

    /** the phone's turn goes on the screen */
    private int on(int st) {
        shown = now;
        return to(st);
    }

    private int to(int st) {
        if (st != state && (st == WAIT || state == WAIT)) wait++;
        return state = st;
    }

    /** no limit can be set for the wait that has just begun, or it is over: out with what there is */
    int cannot() { return state != WAIT ? state : on(own() ? GO : ALONE); }

    /** a frame that has no metres by nature (the departure): the next turn waits as after any other */
    void without() { end(); }

    int state() { return state; }

    /** the number of the wait now, 0: none */
    int waiting() { return state == WAIT ? wait : 0; }

    /** the guidance is over or its memory was reset */
    void end() {
        now = shown = of = null;
        metres = -1;
        to(GO);
    }
}

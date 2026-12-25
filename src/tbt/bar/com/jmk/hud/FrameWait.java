package com.jmk.hud;

/**
 * jmk-autoplay-hud 0.8.5 (AGPL-3.0, as this package): the CarPlay frame that waits for the new maneuver's own distance, one owner per route guidance object (Gemini on 9bf4da69, M5). The phone names
 * the next maneuver (item 13) and sends the metres of the one before under it, or none, for 0.6 s in the middle and 4 s at the end; three waits of 818 had no further update for 25 to 39 s.
 * One start, one limit, whatever the updates of the wait look like and however often the maneuver changes: {@code since} is when the frame on the screen stopped being the phone's maneuver.
 * Events come under the update's own lock (e/u.a is synchronized), the limit runs that same method once more ({@link Near#cpWait}). Plain Java: FrameWaitWalkTest walks every order.
 *
 * <pre>
 * event \ state                     | GO: the frame on the screen is the phone's maneuver  | WAIT: it is the one before; one limit runs
 * -----------------------------------+------------------------------------------------------+----------------------------------------------------------
 * the shown maneuver, any metres    | GO                                                   | GO (the phone went back)
 * another one with its own metres   | GO                                                   | GO
 * another one, old metres or none   | WAIT from now                                        | WAIT, since the first
 * the limit (3 s), or an update     | nothing (an old limit)                               | GO as it is
 *   later than it                   |                                                      |
 * no limit can be set               | -                                                    | GO as it is
 * route not set (0 cancelled, 2     | GO, nothing remembered                               | the same, the limit is void
 *   arrived, 6 rerouting ...),      |                                                      |
 *   disconnected, reset, switched   |                                                      |
 *   off (cpwait 0: 0.8.4)           |                                                      |
 * </pre>
 * So a limit is only ever under way while a frame waits on a set route with the switch on; one that comes late or over looks at the wait, the switch, the route's state and the display's owner
 * once more, under the update's own lock, and does nothing when one of them has changed.
 */
final class FrameWait {
    static final int GO = 0, WAIT = 1;
    static final long LIMIT_MS = 3000L;
    /** what is known of the held metres: none came, the old maneuver's number again, a smaller rest of its segment */
    private static final int NO_METRES = 0, OLD = 1, LEFT = 2;

    /** the maneuver index of the frame on the screen (-1: none on this route) */
    private int shown = -1;
    /** the index that waits (-1: none) */
    private int idx = -1;
    private int kind, metres;
    private long since;
    private int wait;
    /** for the log line: why the last wait ended (new | back | cap | null), its updates, its ms */
    String why;
    int n;
    long ms;

    /** m: item 10 (-1 none); last: the shown maneuver's last metres (-1: not to be compared); near / rise: the rule's values (hud_cpd0) */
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

    /** a frame of this maneuver went out without being asked for here (an update whose road name step the stock leaves out) */
    void went(int i) { go(i, null, since); }

    /** no limit could be set for the wait that has just begun */
    int cannot(long now) { return idx < 0 ? GO : go(idx, "cap", now); }

    boolean began() { return idx >= 0 && n == 1; }

    int shown() { return shown; }

    /** the index that waits, -1 none */
    int index() { return idx; }

    String kind() { return kind == OLD ? "old" : kind == LEFT ? "left" : "none"; }

    /** the number of the wait now, 0: none */
    int waiting() { return idx >= 0 ? wait : 0; }

    /** the route is not set any more, or the guidance is new */
    void end() {
        if (idx >= 0) wait++;
        idx = -1;
        shown = -1;
        why = null;
    }
}

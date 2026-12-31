package com.jmk.hud;

import java.lang.reflect.Method;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */




final class EvtLine {
    private static int own;
    private static Method evt;
    private static boolean tried;

    private EvtLine() { }

    static synchronized int next() {
        if (!tried) {
            tried = true;
            try {
                evt = Class.forName("com.jmk.hud.Evt").getDeclaredMethod("nextSeq");
                evt.setAccessible(true);
            } catch (Throwable t) {
                evt = null;
            }
        }
        if (evt != null) {
            try {
                return ((Integer) evt.invoke(null)).intValue();
            } catch (Throwable t) {

            }
        }
        return ++own;
    }
}

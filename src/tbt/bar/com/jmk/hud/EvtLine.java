package com.jmk.hud;

import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud 0.3.4 (AGPL-3.0, as this package; JMK's own code). The line number of an "EVT ..." line written by a class that is in the HKMC_GPM build as well as in the
 * DiPO build (SpeedWindow, AaEnd). The settings service counts a line once per process and number, so every writer of one process must use one sequence: Evt's when the
 * build has Evt (the DiPO one), else this class's own counter (the HKMC_GPM build has no Evt). Nothing here ever throws.
 */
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
                // the own counter
            }
        }
        return ++own;
    }
}

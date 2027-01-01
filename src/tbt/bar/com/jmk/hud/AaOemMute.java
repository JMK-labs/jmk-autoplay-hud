package com.jmk.hud;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */

/**
 * HUD 1.0.6: mute stock navigation guidance while Android Auto guidance is active.
 * Event-driven guard for Android Auto OEM Navi mute (com.mnsoft.navi.action.SOUND_OFF / SOUND_ON).
 *
 * <ul>
 *   <li>Default ON; kill-switch {@code hud_aa_oemmute=0} sets {@link #P_OFF} = "1".</li>
 *   <li>Triggered ONLY by real events (AA nav start/update, Navi PID restart, live SOUND_STATE_RES) — zero timer polling.</li>
 *   <li>Once confirmed muted for {@code confirmedNaviPid}, subsequent guidance updates check ONLY that single PID
 *       via {@link Port#isNaviPidAlive(int)} (zero full /proc scans).</li>
 *   <li>Initial sticky broadcast on receiver registration is ignored (unknown Navi PID); only live SOUND_STATE_RES confirms.</li>
 *   <li>Writes marker {@code /data/local/tmp/jmk-autoplay-hud/run/oem-muted} BEFORE sending SOUND_OFF (once per PID);
 *       if marker write fails, sends NOTHING (fail-closed).</li>
 *   <li>Logs only on first SOUND_OFF send, when accepted (live SOUND_STATE=false), and on revert.</li>
 *   <li>Reverts via SOUND_ON + marker removal on AA nav end / disconnect / CarPlay / shutdown / kill-switch OFF;
 *       HUD daemon (5s existing tick) & preuninstall also revert if GPM dies or HUD is removed.</li>
 * </ul>
 */
public final class AaOemMute {
    public static final String P_OFF = "persist.gen5w.hud.oemmute.off";   // 29B <= 31B
    public static final String ACTION_SOUND_OFF = "com.mnsoft.navi.action.SOUND_OFF";
    public static final String ACTION_SOUND_ON  = "com.mnsoft.navi.action.SOUND_ON";
    public static final String ACTION_SOUND_RES = "com.mnsoft.navi.action.SOUND_STATE_RES";
    public static final String EXTRA_SOUND_STATE = "SOUND_STATE";
    public static final String DEFAULT_MARKER = "/data/local/tmp/jmk-autoplay-hud/run/oem-muted";

    public interface Port {
        boolean killSwitchOff();
        int naviPid();
        boolean isNaviPidAlive(int pid);
        int selfPid();
        String bootId();
        boolean writeMarker(String content);
        boolean deleteMarker();
        boolean hasMarker();
        void sendBroadcast(String action);
        void log(String line);
    }

    private final Port port;
    private boolean aaGuiding;
    private int confirmedNaviPid = -1;
    private boolean confirmedMuted;
    private boolean sentByUs;
    private int markerWrittenPid = -1;
    private int offSendCount;

    public AaOemMute(Port port) {
        this.port = port;
    }

    public synchronized int offSendCount() { return offSendCount; }
    public synchronized boolean sentByUs() { return sentByUs; }

    /**
     * Called when com.mnsoft.navi.action.SOUND_STATE_RES arrives.
     * @param isInitialSticky true if delivered from registerReceiver initial sticky (ignored: PID unknown).
     */
    public synchronized void onSoundStateRes(boolean soundOn, boolean isInitialSticky) {
        if (isInitialSticky) return;
        int npid = (confirmedNaviPid > 0 && port.isNaviPidAlive(confirmedNaviPid))
                ? confirmedNaviPid
                : (markerWrittenPid > 0 && port.isNaviPidAlive(markerWrittenPid) ? markerWrittenPid : port.naviPid());
        if (npid <= 0) return;
        boolean wasConfirmed = confirmedMuted && confirmedNaviPid == npid;
        confirmedNaviPid = npid;
        confirmedMuted = !soundOn;
        if (!soundOn && !wasConfirmed) {
            port.log("oem_mute: accepted SOUND_STATE=false (navi_pid=" + npid + ")");
        }
    }

    /** Convenience overload for live (non-sticky) SOUND_STATE_RES. */
    public synchronized void onSoundStateRes(boolean soundOn) {
        onSoundStateRes(soundOn, false);
    }

    /** Event A: AA nav guidance started or turn/guidance updated. */
    public synchronized boolean onAaNavEvent() {
        aaGuiding = true;
        if (port.killSwitchOff()) {
            revertIfOurs("kill-switch");
            return false;
        }
        // Fast path once confirmed — check ONLY the single confirmed PID (zero full /proc scans)
        if (confirmedMuted && confirmedNaviPid > 0) {
            if (port.isNaviPidAlive(confirmedNaviPid)) return false;
            confirmedMuted = false;
            confirmedNaviPid = -1;
        }
        int npid = (markerWrittenPid > 0 && port.isNaviPidAlive(markerWrittenPid))
                ? markerWrittenPid
                : port.naviPid();
        if (npid <= 0) return false;
        // Fail-closed marker write once per PID (skip redundant file rewrites during Navi loading retries)
        if (markerWrittenPid != npid) {
            String content = port.bootId() + " " + port.selfPid() + " " + npid + "\n";
            if (!port.writeMarker(content)) {
                port.log("oem_mute: marker write failed -> skip SOUND_OFF");
                return false;
            }
            markerWrittenPid = npid;
        }
        boolean firstSend = !sentByUs;
        sentByUs = true;
        offSendCount++;
        port.sendBroadcast(ACTION_SOUND_OFF);
        if (firstSend) {
            port.log("oem_mute: SOUND_OFF sent (navi_pid=" + npid + ")");
        }
        return true;
    }

    /** Event B: com.mnsoft.navi restarted (new PID) while AA guidance is active. */
    public synchronized boolean onNaviRestart(int newNaviPid) {
        if (newNaviPid > 0 && newNaviPid != confirmedNaviPid) {
            confirmedMuted = false;
            confirmedNaviPid = -1;
        }
        if (newNaviPid > 0 && newNaviPid != markerWrittenPid) {
            markerWrittenPid = -1;
        }
        if (!aaGuiding) return false;
        return onAaNavEvent();
    }

    /** Revert on AA nav end, phone disconnect, CarPlay switch, shutdown, or kill-switch OFF. */
    public synchronized boolean onAaEnd(String why) {
        aaGuiding = false;
        return revertIfOurs(why);
    }

    public synchronized boolean onKillSwitchChanged() {
        if (!port.killSwitchOff()) return false;
        return revertIfOurs("kill-switch");
    }

    private boolean revertIfOurs(String why) {
        if (!sentByUs && !port.hasMarker()) return false;
        sentByUs = false;
        confirmedMuted = false;
        confirmedNaviPid = -1;
        markerWrittenPid = -1;
        port.sendBroadcast(ACTION_SOUND_ON);
        port.deleteMarker();
        port.log("oem_mute: SOUND_ON reverted (why=" + why + ")");
        return true;
    }

    /** Atomic file write helper for production marker under /data/local/tmp/jmk-autoplay-hud/run/oem-muted. */
    public static boolean writeMarkerFile(File f, String content) {
        File tmp = new File(f.getPath() + ".tmp");
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(tmp);
            out.write(content.getBytes("UTF-8"));
            out.flush();
            out.close();
            out = null;
            return tmp.renameTo(f);
        } catch (IOException e) {
            if (out != null) try { out.close(); } catch (IOException ignored) { }
            tmp.delete();
            return false;
        }
    }
}

package com.jmk.hud;

import java.util.ArrayList;
import java.util.List;

/**
 * HUD 1.0.6 (Issue #89, 145153 & 160731): tests all 3 stock holes (with exact resend counts during loading),
 * stock-already-accepted skip, marker fail-closed, and all 6 revert cases.
 */
public final class AaOemMuteTest {
    static int ok, bad;
    static void eq(String name, Object want, Object got) {
        if ((want == null && got == null) || (want != null && want.equals(got))) ok++;
        else { bad++; System.out.println("FAIL  " + name + ": want=" + want + " got=" + got); }
    }

    static final class FakePort implements AaOemMute.Port {
        boolean off = false;
        int npid = 2001;
        int spid = 1001;
        String boot = "boot-a";
        boolean failMarkerWrite = false;
        String marker = null;
        int fullScanCalls = 0;
        int singleAliveCalls = 0;
        int markerWriteCalls = 0;
        final List<String> sent = new ArrayList<String>();
        final List<String> logs = new ArrayList<String>();
        final List<String> order = new ArrayList<String>();

        public boolean killSwitchOff() { return off; }
        public int naviPid() { fullScanCalls++; return npid; }
        public boolean isNaviPidAlive(int pid) { singleAliveCalls++; return pid > 0 && pid == npid; }
        public int selfPid() { return spid; }
        public String bootId() { return boot; }
        public boolean writeMarker(String content) {
            markerWriteCalls++;
            if (failMarkerWrite) return false;
            marker = content;
            order.add("marker");
            return true;
        }
        public boolean deleteMarker() { marker = null; order.add("del-marker"); return true; }
        public boolean hasMarker() { return marker != null; }
        public void sendBroadcast(String action) { sent.add(action); order.add(action); }
        public void log(String line) { logs.add(line); }
        int count(String action) { int n = 0; for (String s : sent) if (s.equals(action)) n++; return n; }
    }

    public static void main(String[] args) {
        eq("prop P_OFF <= 31B", true, AaOemMute.P_OFF.length() <= 31);

        // Hole 1 & 2 (loading drop dD()==true + GPM cache stuck) + 라 (exact resend count during loading):
        {
            FakePort p = new FakePort();
            AaOemMute m = new AaOemMute(p);
            // 3 nav updates while Navi is loading (no SOUND_STATE_RES arrives) -> resends 3 times, marker written BEFORE SOUND_OFF
            eq("loading #1 sends SOUND_OFF", true, m.onAaNavEvent());
            eq("marker written BEFORE SOUND_OFF", "marker:" + AaOemMute.ACTION_SOUND_OFF, p.order.get(0) + ":" + p.order.get(1));
            eq("loading #2 resends SOUND_OFF", true, m.onAaNavEvent());
            eq("loading #3 resends SOUND_OFF", true, m.onAaNavEvent());
            eq("loading resend count == 3", 3, p.count(AaOemMute.ACTION_SOUND_OFF));
            // Navi finishes loading and accepts SOUND_OFF -> SOUND_STATE_RES(false) arrives
            m.onSoundStateRes(false);
            // Subsequent nav updates send 0 more SOUND_OFF
            eq("after SOUND_STATE_RES(false) -> 0 more sends", false, m.onAaNavEvent());
            eq("total SOUND_OFF stays 3", 3, p.count(AaOemMute.ACTION_SOUND_OFF));
        }

        // Hole 3: com.mnsoft.navi restarts (new PID) while AA guiding -> resends SOUND_OFF once
        {
            FakePort p = new FakePort();
            AaOemMute m = new AaOemMute(p);
            m.onAaNavEvent();
            m.onSoundStateRes(false);
            eq("before navi restart: 1 SOUND_OFF", 1, p.count(AaOemMute.ACTION_SOUND_OFF));
            p.npid = 3002;
            eq("navi restart resends SOUND_OFF", true, m.onNaviRestart(3002));
            eq("after navi restart: 2 SOUND_OFF", 2, p.count(AaOemMute.ACTION_SOUND_OFF));
            m.onSoundStateRes(false);
            eq("after restart confirmed: 0 more sends", false, m.onAaNavEvent());
        }

        // Condition 5: stock already sent & Navi accepted SOUND_STATE_RES(false) -> 0 sends by us
        {
            FakePort p = new FakePort();
            AaOemMute m = new AaOemMute(p);
            m.onSoundStateRes(false);
            eq("stock already muted -> 0 sends by us", false, m.onAaNavEvent());
            eq("stock already muted -> no marker written", false, p.hasMarker());
            eq("stock already muted -> AA end sends 0 SOUND_ON by us", false, m.onAaEnd("disconnect"));
        }

        // Condition 가: marker write fails -> fail-closed 0 SOUND_OFF
        {
            FakePort p = new FakePort(); p.failMarkerWrite = true;
            AaOemMute m = new AaOemMute(p);
            eq("marker write fail -> 0 SOUND_OFF", false, m.onAaNavEvent());
            eq("marker write fail -> sent empty", 0, p.sent.size());
        }

        // Revert cases ② disconnect, ③ CarPlay, ④ power-off, ⑤ kill-switch OFF:
        for (String why : new String[]{"disconnect", "carplay", "power-off"}) {
            FakePort p = new FakePort();
            AaOemMute m = new AaOemMute(p);
            m.onAaNavEvent();
            eq("revert " + why + " returns true", true, m.onAaEnd(why));
            eq("revert " + why + " sent SOUND_ON", 1, p.count(AaOemMute.ACTION_SOUND_ON));
            eq("revert " + why + " deleted marker", false, p.hasMarker());
        }
        {
            FakePort p = new FakePort();
            AaOemMute m = new AaOemMute(p);
            m.onAaNavEvent();
            p.off = true;
            eq("revert kill-switch OFF returns true", true, m.onKillSwitchChanged());
            eq("revert kill-switch OFF sent SOUND_ON", 1, p.count(AaOemMute.ACTION_SOUND_ON));
            eq("revert kill-switch OFF deleted marker", false, p.hasMarker());
            eq("while kill-switch OFF -> 0 SOUND_OFF", false, m.onAaNavEvent());
        }

        // 163945 #3: After confirmed muted, 100 nav updates do 0 full /proc scans (only single-PID check)
        {
            FakePort p = new FakePort();
            AaOemMute m = new AaOemMute(p);
            m.onAaNavEvent();
            m.onSoundStateRes(false, false);
            int scansBefore = p.fullScanCalls;
            int aliveBefore = p.singleAliveCalls;
            for (int i = 0; i < 100; i++) {
                eq("100 updates stay skipped #" + i, false, m.onAaNavEvent());
            }
            eq("#3 100 updates -> 0 full /proc scans", scansBefore, p.fullScanCalls);
            eq("#3 100 updates -> 100 single-PID checks", aliveBefore + 100, p.singleAliveCalls);
            // Navi dies & restarts with new PID -> detects dead PID via single check, then rescans & resends
            p.npid = 4004;
            eq("#3 dead PID triggers rescan + SOUND_OFF", true, m.onAaNavEvent());
            eq("#3 full scan called once on PID death", scansBefore + 1, p.fullScanCalls);
        }

        // 163945 #4: Initial sticky SOUND_STATE=false is ignored (unknown PID) -> still sends SOUND_OFF
        {
            FakePort p = new FakePort();
            AaOemMute m = new AaOemMute(p);
            m.onSoundStateRes(false, true);
            eq("#4 initial sticky ignored -> sends SOUND_OFF", true, m.onAaNavEvent());
            eq("#4 SOUND_OFF count == 1", 1, p.count(AaOemMute.ACTION_SOUND_OFF));
        }

        // 163945 #6: Repeated loading retries for same PID write marker ONCE and log ONCE (+1 on accept)
        {
            FakePort p = new FakePort();
            AaOemMute m = new AaOemMute(p);
            m.onAaNavEvent();
            m.onAaNavEvent();
            m.onAaNavEvent();
            eq("#6 3 loading retries -> marker written ONCE", 1, p.markerWriteCalls);
            eq("#6 3 loading retries -> logged ONCE before accept", 1, p.logs.size());
            m.onSoundStateRes(false, false);
            eq("#6 live accept adds 1 accepted log", 2, p.logs.size());
        }

        System.out.println("AaOemMuteTest: " + ok + " ok, " + bad + " bad");
        if (bad > 0) System.exit(1);
    }
}

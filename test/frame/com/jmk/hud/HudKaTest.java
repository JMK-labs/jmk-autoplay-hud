package com.jmk.hud;

import com.hkmc.cluster.NavigationCluster;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;

/**
 * jmk-autoplay-hud 0.7.1: the HUD list frame keepalive (HudList, opt-in hud_f2ka) and the 10 ms write count, on the Mac JVM; test/jvm/run-jvm.sh runs it.
 * Sim is the stock sendHud / sendHudList as the bridge builds run it (Out.hudPic, Out.hudText, HudList.force() in front of the stock "same as last" test, Out.hudSame,
 * the frame [F2, 1|2, type, next, 0, road UTF-16LE], Out.hudSent, HudF2Nul.padFrame, the send). Ref is the same with the 0.3.21 HudList rule (a copy): with the
 * switch off the two must give the same frames, byte for byte.
 * 0.7.1 (Android Auto without an update): tick() is the GPM onUnitTick hook as h41_wire step 9 wires it (HudList.kaTick(mHudType), HudF2Nul.padFrame, the send,
 * HudList.kaSent), called every 250 ms; stockBlank() is the GPM sendHudBlank (mHudType -1, a blank, no HudList call); releaseClear() is Release's clear.
 */
public final class HudKaTest {
    static int ok, bad;
    static long t = 100000L;
    static final HashMap<String, String> P = new HashMap<String, String>();

    static void eq(String what, Object want, Object got) {
        if (want == null ? got == null : want.equals(got)) ok++;
        else { bad++; System.out.println("FAIL  " + what + ": want " + want + ", got " + got); }
    }

    static void yes(String what, boolean b) { eq(what, true, b); }

    /** the 0.3.21 rule, as it was (the reference) */
    static final class OldForce {
        int noted = -1, taken = -2;
        boolean force() {
            if (noted < 0 || noted == taken) return false;
            taken = noted;
            return true;
        }
    }

    /** an update whose route guidance state is not "route set" (Near.cp resets and passes no distance) */
    static final int ENDED = -100;

    /** the stock HUD list frame */
    static byte[] frame(int type, int next, String road) throws Exception {
        byte[] r = road.getBytes("UTF-16LE");
        int n = Math.min(r.length, 78);
        byte[] f = new byte[n + 5];
        f[0] = (byte) 0xf2;
        f[1] = (byte) (next != 0 ? 2 : 1);
        f[2] = (byte) type;
        f[3] = (byte) next;
        System.arraycopy(r, 0, f, 5, n);
        return f;
    }

    /** the bridge's sendHud with the real Out / HudList (ref == null) or the 0.3.21 rule (ref != null); frames = what reached the cluster service, with the time */
    static final class Sim {
        int hudType = -1, hudNext = 0;
        String hudRoad;
        final OldForce ref;
        final List<byte[]> frames = new ArrayList<byte[]>();
        final List<Long> at = new ArrayList<Long>();
        final NavigationCluster cluster = new NavigationCluster();

        Sim(boolean reference) { ref = reference ? new OldForce() : null; }

        /** the next frame to the cluster service is lost (the 10 ms coalescing, a popup): the HUD keeps what it had */
        boolean loseNext;
        byte[] hud;

        void send(byte[] f) {
            frames.add(f);
            at.add(t);
            if (loseNext) loseNext = false;
            else hud = f;
        }

        /** the GPM onUnitTick hook (h41_wire step 9); the reference build has none */
        void tick() {
            if (ref != null) return;
            byte[] b = HudList.kaTick(hudType);
            if (b == null) return;
            b = HudF2Nul.padFrame(b);
            send(b);
            HudList.kaSent();
        }

        /** time passes with no update from the phone: the unit tick every 250 ms */
        void idle(long ms) {
            for (long e = t + ms; t < e; ) { t += 250; tick(); }
        }

        /** the stock GPM sendHudBlank (releaseGuidance and others): mHudType -1 and a blank, not through HudList */
        void stockBlank() {
            hudType = -1;
            hudNext = 0;
            hudRoad = null;
            hud = new byte[] { (byte) 0xf2, 0 };
        }

        /** Release's clear of a passed maneuver (it calls HudList.blanked before its blank) */
        void releaseClear() {
            if (ref == null) HudList.blanked(true);
            hud = new byte[] { (byte) 0xf2, 0 };
        }

        void dist(int m) {
            if (ref != null) ref.noted = m;
            else HudList.dist(m);
        }

        void reset() {
            if (ref != null) { ref.noted = -1; ref.taken = -2; }
            else HudList.reset();
        }

        void update(int pic, int next, String road, int m) throws Exception {
            if (m == ENDED) reset();   // Near.cp: the route is not set (ended, arrived, rerouting): HudList.reset, no distance
            else dist(m);
            int p = Out.hudPic(cluster, pic, hudType);
            if (p < 0) { hudType = -1; return; }
            String text = Out.hudText(road);
            boolean force = ref != null ? ref.force() : HudList.force();
            if (!force && hudType == p && hudNext == next && hudRoad != null && hudRoad.equals(text)) {
                Out.hudSame();
                return;
            }
            byte[] f = frame(p, next, text);
            if (ref == null) { Out.hudSent(text); f = HudList.frame(f); }
            f = HudF2Nul.padFrame(f);
            send(f);
            hudType = p;
            hudNext = next;
            hudRoad = text;
        }
    }

    static void env() {
        HudList.env = new HudList.Env() {
            public long now() { return t; }
            public String prop(String key) { String v = P.get(key); return v == null ? "" : v; }
        };
    }

    static void fresh(boolean on) {
        HudList.testReset();
        P.clear();
        if (on) P.put(HudList.PROP_KA, "1");
        NavigationCluster.CALLS.clear();
        t += 10000L;
    }

    /** a drive: the same left turn at the same distance (a stop at the lights, the phone still sending), a change, an end; one update every `gap` ms */
    static void drive(Sim s, int gap) throws Exception {
        String road = "테헤란로";
        s.update(70, 0, road, 300);
        for (int i = 0; i < 20; i++) { t += gap; s.update(70, 0, road, 300); }            // stopped: same frame, same distance
        for (int m = 290; m > 200; m -= 10) { t += gap; s.update(70, 0, road, m); }      // moving: a new distance each update
        t += gap; s.update(65, 67, "강남대로", 200);                                     // a new maneuver with a next picture
        for (int i = 0; i < 20; i++) { t += gap; s.update(65, 67, "강남대로", 200); }
        t += gap; s.update(8, 0, road, 150);                                              // no picture: the HUD is blanked
        for (int i = 0; i < 10; i++) { t += gap; s.update(8, 0, road, 150); }
        t += gap; s.update(70, 0, road, 120);
        for (int i = 0; i < 20; i++) { t += gap; s.update(70, 0, road, ENDED); }         // the route ended: the phone's updates say so
    }

    /** 7. Android Auto with no update from the phone: the unit tick */
    static void tickSections() throws Exception {
        // switch off (absent, 0, junk): the tick never sends; with updates and ticks between them the frames are the 0.3.21 frames
        for (String v : new String[] { null, "0", "x" }) {
            fresh(false);
            if (v != null) P.put(HudList.PROP_KA, v);
            Sim r = new Sim(true), s = new Sim(false);
            for (Sim x : new Sim[] { r, s }) {
                x.update(70, 0, "R", 300);
                x.idle(10000);                           // 10 s, no update
                x.update(70, 0, "R", 280);
                x.idle(3000);
                x.update(65, 67, "R2", 200);
                x.idle(10000);
                x.update(8, 0, "R2", 150);               // blank
                x.idle(5000);
            }
            yes("tick, switch " + v + ": the 0.3.21 frames byte for byte (" + r.frames.size() + ")", same(r.frames, s.frames));
            eq("tick, switch " + v + ": no tick send", 0, HudList.tickSends());
        }

        // switch on: one frame, then 10 s with no update -> sent again every 2.5 s, the same bytes
        fresh(true);
        Sim s = new Sim(false);
        s.update(70, 0, "R", 300);
        long t0 = t;
        s.idle(10000);
        eq("tick on: 10 s without an update -> 4 sends again", 5, s.frames.size());
        eq("tick on: counted as tick sends", 4, HudList.tickSends());
        boolean sameBytes = true, spaced = true;
        for (int i = 1; i < s.frames.size(); i++) {
            sameBytes &= Arrays.equals(s.frames.get(0), s.frames.get(i));
            spaced &= s.at.get(i) - s.at.get(i - 1) >= HudList.KA_MS;
        }
        yes("tick on: the exact bytes of the frame", sameBytes);
        yes("tick on: 2.5 s apart or more", spaced);
        eq("tick on: the first one 2.5 s after the frame", t0 + HudList.KA_MS, (long) s.at.get(1));

        // a frame lost (a popup) with no update after it: the tick brings it back within 2.5 s; switch off: the HUD keeps the old arrow
        for (boolean on : new boolean[] { false, true }) {
            fresh(on);
            s = new Sim(false);
            s.update(64, 0, "R", 300);                   // left turn on the HUD
            byte[] left = s.hud;
            s.idle(1000);
            s.loseNext = true;
            s.update(65, 0, "R", 280);                   // straight, lost
            yes("lost (" + on + "): the HUD still shows the old arrow", Arrays.equals(left, s.hud));
            s.idle(3000);
            if (on) yes("lost, switch on: the straight arrow is back within 2.5 s, no update needed", s.hud[2] == 65);
            else yes("lost, switch off: the old arrow stays", Arrays.equals(left, s.hud));
        }

        // no tick send after a blank, the end of the route, a reset, the stock sendHudBlank or Release's clear
        String[] what = { "hudPic blank", "route ended", "stock sendHudBlank", "Release clear" };
        for (int k = 0; k < what.length; k++) {
            fresh(true);
            s = new Sim(false);
            s.update(70, 0, "R", 300);
            s.idle(3000);
            int n = s.frames.size();
            if (k == 0) s.update(8, 0, "R", 280);
            if (k == 1) s.update(70, 0, "R", ENDED);
            if (k == 2) s.stockBlank();
            if (k == 3) s.releaseClear();
            int after = s.frames.size();
            s.idle(10000);
            eq("tick on: nothing after " + what[k], after, s.frames.size());
            yes("  (" + what[k] + ": there was a tick send before)", n == 2);
        }
        // after Release's clear the next real frame starts it again
        fresh(true);
        s = new Sim(false);
        s.update(70, 0, "R", 300);
        s.releaseClear();
        s.idle(5000);
        s.update(70, 0, "R", 250);                       // a new distance: the stock sends (0.3.21 rule)
        int n = s.frames.size();
        s.idle(2500);
        eq("after a Release clear, a real frame: the tick runs again", n + 1, s.frames.size());

        // updates and ticks together: never two sends of the same frame under 2.5 s apart
        fresh(true);
        s = new Sim(false);
        s.update(70, 0, "R", 300);
        for (int i = 0; i < 20; i++) { s.idle(700); s.update(70, 0, "R", 300); }
        spaced = true;
        for (int i = 1; i < s.frames.size(); i++) spaced &= s.at.get(i) - s.at.get(i - 1) >= HudList.KA_MS;
        yes("updates every 0.7 s plus the tick: 2.5 s apart or more (" + s.frames.size() + " frames)", spaced);
        eq("  update keepalive + tick sends = all but the first", s.frames.size() - 1, HudList.kaSends() + HudList.tickSends());

        // with the third picture and the NUL on: the tick sends the bytes as they went out
        fresh(true);
        P.put(HudList.PROP_SLOT3, "1");
        P.put(HudF2Nul.PROP_ON, "1");
        HudF2Nul.setPropSource(new HudF2Nul.PropSource() { public String get(String k) { String v = P.get(k); return v == null ? "" : v; } });
        s = new Sim(false);
        HudList.cp3Begin();
        HudList.cp3(69);
        s.update(70, 67, "R", 300);
        s.idle(2500);
        eq("slot3 + f2nul: one tick send", 2, s.frames.size());
        yes("slot3 + f2nul: the same bytes as the frame (count 3, byte 4, the NUL)", Arrays.equals(s.frames.get(0), s.frames.get(1)) && s.frames.get(1)[1] == 3
                && s.frames.get(1)[4] == 69 && s.frames.get(1)[s.frames.get(1).length - 1] == 0);
        HudF2Nul.resetForTest();

        // the tick's line in the log; a failing clock gives no tick send
        fresh(true);
        android.util.Log.LINES.clear();
        s = new Sim(false);
        s.update(70, 0, "R", 300);
        s.idle(2500);
        yes("the log line counts tick sends", android.util.Log.LINES.toString().contains("tick=1"));
        HudList.env = new HudList.Env() {
            public long now() { throw new RuntimeException("x"); }
            public String prop(String key) { throw new RuntimeException("x"); }
        };
        eq("a failing clock: kaTick gives null", null, HudList.kaTick(70));
        HudList.kaSent();
        env();
        eq("kaTick under 64 (the stock shows no frame): null", null, HudList.kaTick(8));

        // review 12-16 #2a: the phone side is off (the HUD switch, or the stock navigation wins): no keepalive of the phone's last frame, tick or update
        fresh(true);
        s = new Sim(false);
        s.update(70, 0, "R", 300);
        phoneOff(true);
        s.idle(2500);
        eq("phone side off: no tick send of the phone's last frame", 1, s.frames.size());
        eq("phone side off: kaTick gives null", null, HudList.kaTick(70));
        t += HudList.KA_MS;
        eq("phone side off: force() gives no keepalive", false, HudList.force());
        phoneOff(false);
        s.idle(2500);
        eq("phone side on again: the frame from before the off period is not sent again (review M1)", 1, s.frames.size());
        s.idle(600000);
        eq("phone side on again, long after: still nothing until the phone's next frame (review M1 재현)", 1, s.frames.size());
        s.update(70, 0, "L", 200);
        eq("phone side on again: the phone's next update draws", 2, s.frames.size());
        s.idle(2500);
        eq("phone side on again: after that frame the keepalive sends again", 3, s.frames.size());

        // the same with the unit tick seeing the off period only (no force() call while off)
        fresh(true);
        s = new Sim(false);
        s.update(70, 0, "R", 300);
        phoneOff(true);
        s.idle(500);
        phoneOff(false);
        s.idle(600000);
        eq("an off period seen by the tick alone: no send of the old frame after it", 1, s.frames.size());

        // attacker review 12-17 F4: the off period seen by force() alone (CarPlay: no unit tick, the keepalive rides the phone's updates); kaDue's offSeen is what
        // forgets the frame shown before (without it, back on, force() is true at once and the old frame goes out again)
        fresh(true);
        s = new Sim(false);
        s.update(70, 0, "R", 300);
        phoneOff(true);
        t += HudList.KA_MS;
        eq("F4: phone side off, force() alone sees it: no keepalive", false, HudList.force());
        phoneOff(false);
        t += HudList.KA_MS;
        eq("F4: back on, force() alone: no keepalive of the frame from before the off period", false, HudList.force());
        t += 10 * HudList.KA_MS;
        eq("F4: back on, long after: still none until the phone's next frame", false, HudList.force());
    }

    /** PhoneGate with the HUD switch off (persist.gen5w.hud.user.off=1) or on; its own tests are test/navipri and test/phonegate */
    static void phoneOff(final boolean off) {
        PhoneGate.env = new PhoneGate.Env() {
            public String getProp(String key) { return off && PhoneGate.PROP_USER_OFF.equals(key) ? "1" : ""; }
            public String readHead(String path, int max) { return null; }
            public long nowMs() { return t; }
            public long bootSec() { return 1765000000L; }
            public void log(String line) { }
        };
        PhoneGate.resetForTest();
    }

    static boolean same(List<byte[]> a, List<byte[]> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (!Arrays.equals(a.get(i), b.get(i))) return false;
        return true;
    }

    public static void main(String[] args) throws Exception {
        env();
        yes("the switch name fits KitKat's 31 bytes", HudList.PROP_KA.getBytes("UTF-8").length <= 31);
        eq("the switch name", "persist.gen5w.hud.f2ka.on", HudList.PROP_KA);

        // ---- 1. switch off (absent, "0", junk): the frames are the 0.3.21 frames, byte for byte, at every update rate
        for (String v : new String[] { null, "0", "", "yes" }) {
            for (int gap : new int[] { 100, 1000, 3000, 9000 }) {
                fresh(false);
                if (v != null) P.put(HudList.PROP_KA, v);
                long t0 = t;
                Sim ref = new Sim(true);
                drive(ref, gap);
                t = t0;
                HudList.testReset();
                Sim s = new Sim(false);
                drive(s, gap);
                yes("off (" + v + ", every " + gap + " ms): the same frames as 0.3.21 (" + ref.frames.size() + ")", same(ref.frames, s.frames));
                eq("off (" + v + ", every " + gap + " ms): no keepalive send", 0, HudList.kaSends());
            }
        }

        // ---- 2. switch on: the extra frames are copies of the frame before, at most one in KA_MS, none while blanked or after the end
        for (int gap : new int[] { 100, 700, 1000, 2400, 3000, 9000 }) {
            fresh(true);
            long t0 = t;
            Sim ref = new Sim(true);
            drive(ref, gap);
            t = t0;
            HudList.testReset();
            P.put(HudList.PROP_KA, "1");
            Sim s = new Sim(false);
            drive(s, gap);
            yes("on, every " + gap + " ms: at least the 0.3.21 frames", s.frames.size() >= ref.frames.size());
            int extra = 0, i = 0;
            boolean copies = true, spaced = true;
            for (int k = 0; k < s.frames.size(); k++) {
                if (i < ref.frames.size() && Arrays.equals(s.frames.get(k), ref.frames.get(i)) && s.at.get(k).longValue() == ref.at.get(i).longValue()) { i++; continue; }
                extra++;
                if (k == 0 || !Arrays.equals(s.frames.get(k), s.frames.get(k - 1))) copies = false;
                if (k > 0 && s.at.get(k) - s.at.get(k - 1) < HudList.KA_MS) spaced = false;
            }
            eq("on, every " + gap + " ms: every 0.3.21 frame is there, in order", ref.frames.size(), i);
            yes("on, every " + gap + " ms: each extra frame is the frame before, byte for byte", copies);
            yes("on, every " + gap + " ms: an extra frame comes " + HudList.KA_MS + " ms or more after the one before", spaced);
            eq("on, every " + gap + " ms: the keepalive count is the extra frames", extra, HudList.kaSends());
            // nothing after the end: the last 20 updates came after the reset
            long end = t - 20L * gap;
            int after = 0;
            for (int k = 0; k < s.frames.size(); k++) if (s.at.get(k) > end) after++;
            eq("on, every " + gap + " ms: no frame after the route ended", 0, after);
            if (gap >= 1000 && gap <= 3000) yes("on, every " + gap + " ms: the keepalive did send while stopped", extra > 0);
        }

        // the period with updates every 100 ms: exact count while stopped (20 updates = 2.0 s: none; a longer stop: one per 2.5 s)
        fresh(true);
        Sim s = new Sim(false);
        s.update(70, 0, "R", 300);
        int n0 = s.frames.size();
        for (int i = 0; i < 100; i++) { t += 100; s.update(70, 0, "R", 300); }   // 10 s stopped
        eq("on, 10 s stopped, an update every 100 ms: one keepalive frame per 2.5 s (4)", 4, s.frames.size() - n0);
        for (int k = 1; k < s.at.size(); k++) yes("on, 100 ms updates: frame " + k + " is 2.5 s after the one before", s.at.get(k) - s.at.get(k - 1) >= HudList.KA_MS && s.at.get(k) - s.at.get(k - 1) < HudList.KA_MS + 100);

        // no update arrives: nothing is sent (no timer of its own)
        fresh(true);
        s = new Sim(false);
        s.update(70, 0, "R", 300);
        t += 60000L;
        eq("on, no update for a minute: nothing sent by itself", 1, s.frames.size());
        s.update(70, 0, "R", 300);
        eq("on, the first update after the gap sends the frame again", 2, s.frames.size());

        // blank, then the same picture again: the stock sends it (its last frame is -1), the keepalive starts from that send
        fresh(true);
        s = new Sim(false);
        s.update(70, 0, "R", 300);
        t += 3000; s.update(8, 0, "R", 300);
        eq("blank: the HUD list blanked twice (Out.hudPic)", "[list 2 242 0, list 2 242 0]", NavigationCluster.CALLS.toString());
        for (int i = 0; i < 5; i++) { t += 3000; s.update(8, 0, "R", 300); }
        eq("blanked: no keepalive while blanked", 1, s.frames.size());
        t += 3000; s.update(70, 0, "R", 300);
        eq("after the blank the picture goes out (stock)", 2, s.frames.size());
        eq("  that is not a keepalive", 0, HudList.kaSends());
        t += 1000; s.update(70, 0, "R", 300);
        eq("  1 s later: nothing", 2, s.frames.size());
        t += 1500; s.update(70, 0, "R", 300);
        eq("  2.5 s later: the keepalive", 3, s.frames.size());

        // ---- 3. a lost frame comes back: the cluster service drops the write of the new maneuver (another write within 10 ms); the car stops, the phone keeps sending
        for (boolean on : new boolean[] { false, true }) {
            fresh(on);
            s = new Sim(false);
            byte[] hud = null;   // what the HUD shows
            s.update(70, 0, "R", 80); hud = s.frames.get(s.frames.size() - 1);
            byte[] left = hud;
            t += 1000; s.update(65, 0, "R2", 500);                       // straight: this write is lost
            byte[] straight = s.frames.get(s.frames.size() - 1);
            int lost = s.frames.size();
            long lostAt = t;
            long backAt = -1;
            for (int i = 0; i < 10; i++) {
                t += 1000; s.update(65, 0, "R2", 500);                   // stopped, the same distance
                if (s.frames.size() > lost) { hud = s.frames.get(s.frames.size() - 1); if (backAt < 0) backAt = t; }
            }
            if (!on) {
                yes("lost frame, switch off: the HUD keeps the old left turn", Arrays.equals(left, hud));
            } else {
                yes("lost frame, switch on: the straight arrow comes back", Arrays.equals(straight, hud));
                yes("  within 2.5 s and the next update (" + (backAt - lostAt) + " ms)", backAt - lostAt <= HudList.KA_MS + 1000);
            }
        }

        // ---- 4. the switch is read again at most every 3 s
        fresh(false);
        s = new Sim(false);
        s.update(70, 0, "R", 300);
        t += 2600; s.update(70, 0, "R", 300);
        eq("switch off: no keepalive", 1, s.frames.size());
        P.put(HudList.PROP_KA, "1");
        t += 100; s.update(70, 0, "R", 300);
        eq("switch turned on: still the cached off (under 3 s)", 1, s.frames.size());
        t += 3000; s.update(70, 0, "R", 300);
        eq("switch turned on: read again after 3 s, the keepalive goes", 2, s.frames.size());
        P.put(HudList.PROP_KA, "0");
        t += 3000; s.update(70, 0, "R", 300);
        eq("switch turned off again: nothing more", 2, s.frames.size());

        // ---- 5. the 10 ms write count (log only, rate-limited)
        fresh(false);
        android.util.Log.LINES.clear();
        HudList.sent();
        t += 4; HudList.sent();
        eq("two frames 4 ms apart: one in the window", 1, HudList.wins());
        t += 4; HudList.blanked(true);
        eq("a blank 4 ms after: two", 2, HudList.wins());
        t += 11; HudList.sent();
        eq("11 ms after: not counted", 2, HudList.wins());
        HudList.blanked(false);
        t += 1; HudList.blanked(false);
        eq("a blank that wrote nothing is not a write", 2, HudList.wins());
        int lines = 0;
        for (String l : android.util.Log.LINES) if (l.contains("HudF2: ")) lines++;
        eq("one HudF2 line for all of it (one a minute)", 1, lines);
        yes("  it names the pair and the gap", android.util.Log.LINES.toString().contains("win10=1 last=frame>frame@4"));
        t += 60000L; HudList.sent(); t += 2; HudList.sent();
        lines = 0;
        for (String l : android.util.Log.LINES) if (l.contains("HudF2: ")) lines++;
        eq("a minute later, a new count: a second line", 2, lines);
        yes("  with the total so far", android.util.Log.LINES.toString().contains("win10=2"));

        // ---- 6. nothing throws into the stock code
        HudList.env = new HudList.Env() {
            public long now() { throw new RuntimeException("x"); }
            public String prop(String key) { throw new RuntimeException("x"); }
        };
        HudList.testReset();
        HudList.sent();
        HudList.blanked(true);
        HudList.dist(5);
        eq("a failing clock: force() still gives the distance rule", true, HudList.force());
        eq("a failing clock: and false after", false, HudList.force());
        env();

        tickSections();
        // ---- 7. 0.8.4 hud_turn_cfg 5th field (f2KaMs) overrides keepalive interval
        HudList.testReset();
        t = 10000L;
        HudList.env = new HudList.Env() {
            public long now() { return t; }
            public String prop(String key) {
                if (HudList.PROP_KA.equals(key)) return "1";
                if (HudList.P_TURN_CFG.equals(key)) return "22;67;112;30;1200;50";
                return "";
            }
        };
        HudList.sent();
        t += 1199; eq("turn_cfg f2KaMs=1200: 1199 ms -> not due", false, HudList.force());
        t += 1; eq("turn_cfg f2KaMs=1200: 1200 ms -> due", true, HudList.force());
        HudList.testReset();
        env();
        System.out.println("hudka: " + ok + " ok, " + bad + " bad");
    }
}

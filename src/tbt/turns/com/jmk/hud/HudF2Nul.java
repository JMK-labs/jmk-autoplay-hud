package com.jmk.hud;

import java.lang.reflect.Method;

/**
 * jmk-autoplay-hud h41 (AGPL-3.0, as this package; JMK clean-room implementation):
 * Optional UTF-16LE trailing NUL ({@code 00 00}) terminator helper for {@code 0xF2} HUD turn-list
 * frames passed to {@code com.hkmc.cluster.NavigationCluster.updateTPTurnListNew(byte[])}
 * (GitHub #8 SP2PE last-character truncation hypothesis H1').
 * Pure Java 7 (KitKat API 19 safe, zero Android compile-time links).
 *
 * <p><b>Default OFF (opt-in switch):</b>
 * Controlled by {@link #PROP_ON} ({@code "persist.gen5w.hud.f2nul.on"}, 26 UTF-8 bytes &lt;= 31 B).
 * When OFF (default for all vehicles), every method preserves the exact legacy bytes without adding
 * NUL bytes. Enable only via owner/server group flag once vehicle testing confirms H1' on a target cluster.
 *
 * <p><b>0xF2 frame layout (verified in HKMC_DiPO.bridge sendHud &amp; HKMC_GPM sendHudList):</b>
 * <ul>
 *   <li>Blank frame: {@code [0xF2, 0x00]} (2 bytes, {@code count == 0}) — never padded.</li>
 *   <li>Turn-list frame: {@code [0xF2, count(1|2), type, next, 0x00, utf16le_bytes...]}
 *       (5-byte header + up to {@link #MAX_TEXT_BYTES} = 78 bytes of UTF-16LE text = max 83 bytes).</li>
 * </ul>
 *
 * <p><b>HKMC_DiPO.delta &amp; HKMC_GPM.delta integration points (hook interface for merger;
 * do not edit delta in pure-module branch):</b>
 * <pre>
 *   1) HKMC_DiPO.bridge com.daudio.app.dipo.e.u.sendHud(ILjava/lang/Integer;Lcom/daudio/app/dipo/e/c;)V
 *      - Right before: invoke-virtual {v4, v7}, Lcom/hkmc/cluster/NavigationCluster;-&gt;updateTPTurnListNew([B)V
 *      - Insert:
 *          invoke-static {v7}, Lcom/jmk/hud/HudF2Nul;-&gt;padFrame([B)[B
 *          move-result-object v7
 *   2) HKMC_GPM com.google.android.projection.sink.navigation.GpmNaviTBTManager.sendHudList(...)V
 *      - Right before: invoke-virtual {v0, v7}, Lcom/hkmc/cluster/NavigationCluster;-&gt;updateTPTurnListNew([B)V
 *      - Insert:
 *          invoke-static {v7}, Lcom/jmk/hud/HudF2Nul;-&gt;padFrame([B)[B
 *          move-result-object v7
 *   3) Blank sends ({0xF2, 0} in sendHudBlank / Out / TbtClear / Release) do NOT need hooking
 *      (and even if passed through padFrame, count==0 frames are returned untouched).
 * </pre>
 *
 * <p>Nothing in the public API throws into caller code.
 */
public final class HudF2Nul {
    /** Opt-in enable switch (26 UTF-8 bytes &lt;= KitKat 31B limit). Default OFF; "1" or "true" enables NUL padding. */
    public static final String PROP_ON = "persist.gen5w.hud.f2nul.on";

    /** 0xF2 frame constants matching sendHud / sendHudList (5-byte header + max 78-byte UTF-16LE payload). */
    public static final int OPCODE_F2 = 0xF2;
    public static final int HEADER_LEN = 5;
    public static final int MAX_TEXT_BYTES = 78;
    public static final int MAX_FRAME_BYTES = HEADER_LEN + MAX_TEXT_BYTES;

    /** Pluggable system-property reader (tests override; production reads SystemProperties by reflection). */
    public interface PropSource {
        String get(String key);
    }

    private static final PropSource REAL_PROPS = new PropSource() {
        private Method getM;
        private boolean failed;

        public String get(String key) {
            if (failed) return "";
            try {
                if (getM == null) {
                    getM = Class.forName("android.os.SystemProperties")
                            .getMethod("get", String.class, String.class);
                }
                Object v = getM.invoke(null, key, "");
                return v == null ? "" : String.valueOf(v);
            } catch (Throwable t) {
                failed = true;
                return "";
            }
        }
    };

    private static volatile PropSource propSource = REAL_PROPS;

    private HudF2Nul() {
    }

    // ------------------------------------------------------------------------------------------------ opt-in switch

    /** Returns true ONLY when {@link #PROP_ON} is explicitly "1" or "true" (default OFF). */
    public static boolean isOn() {
        try {
            PropSource src = propSource;
            String raw = src == null ? "" : src.get(PROP_ON);
            if (raw == null) return false;
            String v = raw.trim();
            return "1".equals(v) || "true".equalsIgnoreCase(v);
        } catch (Throwable t) {
            return false;
        }
    }

    static void setPropSource(PropSource source) {
        propSource = source == null ? REAL_PROPS : source;
    }

    static void resetForTest() {
        propSource = REAL_PROPS;
    }

    // ------------------------------------------------------------------------------------------------ 0xF2 frame padding

    /**
     * Ensures a non-blank {@code 0xF2} HUD turn-list frame ends with a UTF-16LE NUL code unit
     * ({@code 0x00, 0x00}) when {@link #isOn()} is true.
     *
     * <p>Guarantees:
     * <ul>
     *   <li>Switch OFF (default): returns {@code frame} unchanged (exact same reference).</li>
     *   <li>Null, non-0xF2, blank ({@code count == 0}), shorter than header ({@code < 5}), or odd payload length:
     *       returns {@code frame} unchanged.</li>
     *   <li>Already ends with UTF-16LE NUL ({@code 00 00}) within {@link #MAX_FRAME_BYTES}: returns {@code frame}
     *       unchanged (prevents duplicate {@code 00 00}).</li>
     *   <li>Payload length {@code <= 76} bytes (including empty string, payload 0 bytes): appends {@code 00 00}
     *       (total length {@code <= 83} bytes).</li>
     *   <li>Payload length {@code >= 78} bytes (at or above the 78-byte HUD cap): preserves up to 76 bytes
     *       (avoiding splitting a UTF-16 surrogate pair) followed by {@code 00 00} so total length never exceeds
     *       {@link #MAX_FRAME_BYTES} (83 bytes).</li>
     * </ul>
     */
    public static byte[] padFrame(byte[] frame) {
        try {
            if (!isOn() || frame == null || frame.length < HEADER_LEN) {
                return frame;
            }
            if ((frame[0] & 0xFF) != OPCODE_F2 || frame[1] == 0) {
                return frame;
            }
            int payloadLen = frame.length - HEADER_LEN;
            if ((payloadLen & 1) != 0) {
                return frame;
            }
            if (payloadLen >= 2
                    && frame.length <= MAX_FRAME_BYTES
                    && frame[frame.length - 2] == 0
                    && frame[frame.length - 1] == 0) {
                return frame;
            }

            int keepPayload = payloadLen;
            int maxKeep = MAX_TEXT_BYTES - 2; // 76 bytes = 38 UTF-16LE code units + 2 bytes NUL = 78 bytes
            if (keepPayload > maxKeep) {
                keepPayload = maxKeep;
                // Do not leave a dangling UTF-16LE high surrogate (0xD800..0xDBFF) at the cut boundary
                if (keepPayload >= 2) {
                    int lo = frame[HEADER_LEN + keepPayload - 2] & 0xFF;
                    int hi = frame[HEADER_LEN + keepPayload - 1] & 0xFF;
                    int unit = (hi << 8) | lo;
                    if (unit >= 0xD800 && unit <= 0xDBFF) {
                        keepPayload -= 2;
                    }
                }
            }

            // If truncating to maxKeep already lands on a NUL code unit, keep it without duplicating NUL
            if (keepPayload >= 2
                    && frame[HEADER_LEN + keepPayload - 2] == 0
                    && frame[HEADER_LEN + keepPayload - 1] == 0) {
                byte[] out = new byte[HEADER_LEN + keepPayload];
                System.arraycopy(frame, 0, out, 0, HEADER_LEN + keepPayload);
                return out;
            }

            byte[] out = new byte[HEADER_LEN + keepPayload + 2];
            System.arraycopy(frame, 0, out, 0, HEADER_LEN + keepPayload);
            // Trailing 2 bytes are already 0x00, 0x00 in newly allocated Java byte[]
            return out;
        } catch (Throwable t) {
            return frame;
        }
    }

    /**
     * Convenience helper: encodes a road-name {@link String} into UTF-16LE bytes (capped at
     * {@link #MAX_TEXT_BYTES} = 78 bytes), appending a single UTF-16LE NUL ({@code 00 00}) only when
     * {@link #isOn()} is true and not already NUL-terminated.
     */
    public static byte[] encodeText(String text) {
        try {
            String s = text == null ? "" : text;
            byte[] raw = s.getBytes("UTF-16LE");
            if (!isOn()) {
                if (raw.length <= MAX_TEXT_BYTES) return raw;
                byte[] cut = new byte[MAX_TEXT_BYTES];
                System.arraycopy(raw, 0, cut, 0, MAX_TEXT_BYTES);
                return cut;
            }
            byte[] frame = new byte[HEADER_LEN + Math.min(raw.length, MAX_TEXT_BYTES)];
            frame[0] = (byte) OPCODE_F2;
            frame[1] = 1;
            System.arraycopy(raw, 0, frame, HEADER_LEN, Math.min(raw.length, MAX_TEXT_BYTES));
            byte[] padded = padFrame(frame);
            byte[] out = new byte[padded.length - HEADER_LEN];
            System.arraycopy(padded, HEADER_LEN, out, 0, out.length);
            return out;
        } catch (Throwable t) {
            return new byte[0];
        }
    }

    /** Builds a complete {@code 0xF2} turn-list frame from fields and applies {@link #padFrame}. */
    public static byte[] buildFrame(int count, int type, int next, String text) {
        try {
            if (count <= 0) {
                return new byte[] { (byte) OPCODE_F2, 0 };
            }
            String s = text == null ? "" : text;
            byte[] raw = s.getBytes("UTF-16LE");
            int len = Math.min(raw.length, MAX_TEXT_BYTES);
            byte[] frame = new byte[HEADER_LEN + len];
            frame[0] = (byte) OPCODE_F2;
            frame[1] = (byte) count;
            frame[2] = (byte) type;
            frame[3] = (byte) next;
            frame[4] = 0;
            System.arraycopy(raw, 0, frame, HEADER_LEN, len);
            return padFrame(frame);
        } catch (Throwable t) {
            return new byte[] { (byte) OPCODE_F2, 0 };
        }
    }
}

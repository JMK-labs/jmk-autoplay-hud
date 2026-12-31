package com.jmk.hud;

import java.lang.reflect.Method;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */





































public final class HudF2Nul {

    public static final String PROP_ON = "persist.gen5w.hud.f2nul.on";


    public static final int OPCODE_F2 = 0xF2;
    public static final int HEADER_LEN = 5;
    public static final int MAX_TEXT_BYTES = 78;
    public static final int MAX_FRAME_BYTES = HEADER_LEN + MAX_TEXT_BYTES;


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
            int maxKeep = MAX_TEXT_BYTES - 2;
            if (keepPayload > maxKeep) {
                keepPayload = maxKeep;

                if (keepPayload >= 2) {
                    int lo = frame[HEADER_LEN + keepPayload - 2] & 0xFF;
                    int hi = frame[HEADER_LEN + keepPayload - 1] & 0xFF;
                    int unit = (hi << 8) | lo;
                    if (unit >= 0xD800 && unit <= 0xDBFF) {
                        keepPayload -= 2;
                    }
                }
            }


            if (keepPayload >= 2
                    && frame[HEADER_LEN + keepPayload - 2] == 0
                    && frame[HEADER_LEN + keepPayload - 1] == 0) {
                byte[] out = new byte[HEADER_LEN + keepPayload];
                System.arraycopy(frame, 0, out, 0, HEADER_LEN + keepPayload);
                return out;
            }

            byte[] out = new byte[HEADER_LEN + keepPayload + 2];
            System.arraycopy(frame, 0, out, 0, HEADER_LEN + keepPayload);

            return out;
        } catch (Throwable t) {
            return frame;
        }
    }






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

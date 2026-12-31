package jmkhud.link;

import java.io.IOException;
import java.net.SocketTimeoutException;





public final class ReadTimeout {
    private ReadTimeout() { }


    public static IOException map(IOException e, long waitedMs, int timeoutMs) {
        if (e instanceof SocketTimeoutException) return e;
        String m = String.valueOf(e.getMessage());
        if (timeoutMs > 0 && (m.contains("Try again") || m.contains("EAGAIN") || waitedMs >= timeoutMs)) return new SocketTimeoutException(m);
        return e;
    }
}

package jmkhud.link.android;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.SocketTimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import android.net.Credentials;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;

import jmkhud.link.ReadTimeout;
import jmkhud.link.Transport;
import jmkhud.link.Wire;















public final class LocalSockets {
    private LocalSockets() { }


    public static final int WRITE_MS = 3000;


    public static Transport.Connector connector(final String name) {
        return new Transport.Connector() {
            public Transport.Conn open() throws IOException {
                LocalSocket s = new LocalSocket();
                try {
                    s.connect(new LocalSocketAddress(name, LocalSocketAddress.Namespace.ABSTRACT));
                    return new Conn(s);
                } catch (IOException e) {
                    try { s.close(); } catch (Throwable t) {  }
                    throw e;
                }
            }
        };
    }


    public static class Conn implements Transport.Conn {
        private final LocalSocket s;
        private final InputStream in;
        private final OutputStream out;
        private final int uid, pid;
        private final AtomicBoolean done = new AtomicBoolean();
        private final byte[] buf = new byte[Wire.MAX_LINE + 1];
        private int have;

        public Conn(LocalSocket s) throws IOException {
            this.s = s;
            this.in = s.getInputStream();
            this.out = s.getOutputStream();
            int u = -1, p = -1;
            try {
                Credentials c = s.getPeerCredentials();
                if (c != null) { u = c.getUid(); p = c.getPid(); }
            } catch (IOException e) {  }
            this.uid = u;
            this.pid = p;
            try { s.setSoTimeout(WRITE_MS); } catch (IOException e) {  }
        }


        protected final LocalSocket socket() { return s; }


        public synchronized void writeLine(String line) throws IOException {
            out.write((line + "\n").getBytes("UTF-8"));
        }

        public String readLine(int timeoutMs) throws IOException {
            s.setSoTimeout(timeoutMs);
            while (true) {
                for (int i = 0; i < have; i++) {
                    if (buf[i] == '\n') {
                        String line = new String(buf, 0, i, "UTF-8");
                        System.arraycopy(buf, i + 1, buf, 0, have - i - 1);
                        have -= i + 1;
                        return line;
                    }
                }
                if (have >= Wire.MAX_LINE) throw new IOException("line too long");
                int n;
                long t0 = System.nanoTime();
                try {
                    n = in.read(buf, have, buf.length - have);
                } catch (SocketTimeoutException e) {
                    throw e;
                } catch (IOException e) {
                    throw ReadTimeout.map(e, (System.nanoTime() - t0) / 1000000L, timeoutMs);
                }
                if (n < 0) return null;
                have += n;
            }
        }

        public int peerUid() { return uid; }

        public int peerPid() { return pid; }


        public final void close() {
            if (!done.compareAndSet(false, true)) return;
            try { s.shutdownInput(); } catch (Throwable t) {  }
            try { s.shutdownOutput(); } catch (Throwable t) {  }
            try { s.close(); } catch (Throwable t) {  }
            closed();
        }


        protected void closed() { }
    }
}

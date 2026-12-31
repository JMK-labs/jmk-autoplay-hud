package jmkhud.link;

import java.io.IOException;

/* AGPL-3.0 (see LICENSE and NOTICE.md). */



public interface Transport {

    interface Conn {

        void writeLine(String line) throws IOException;


        String readLine(int timeoutMs) throws IOException;


        int peerUid();


        int peerPid();


        void close();
    }


    interface Connector {
        Conn open() throws IOException;
    }
}

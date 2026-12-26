package org.qainsights.jmeter.ai.chaos;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.ServerSocket;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RemoteServersTest {
    @Test
    void readsRemoteHosts() {
        assertEquals(List.of("a", "b:2010"), RemoteServers.parse(" a, b:2010,,a"));
        assertEquals(2010, RemoteServers.address("b:2010").getPort());
        assertEquals("[::1]", RemoteServers.address("[::1]:2010").getHostString());
    }

    @Test
    void namesServersThatCannotBeReached() throws Exception {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        String server = "127.0.0.1:" + port;
        assertEquals(true, assertThrows(ChaosException.class, () -> RemoteServers.requireReachable(List.of(server)))
                .getMessage().contains(server));
    }

    @ParameterizedTest
    @CsvSource({",StrippedAsynch", "StrippedBatch,StrippedAsynch", "Batch,Asynch", "Standard,Standard",
            "asynch,asynch", "Statistical,StrippedAsynch"})
    void sendsResultsAsTheyHappen(String mode, String live) {
        assertEquals(live, RemoteLoadRun.liveMode(mode));
    }
}

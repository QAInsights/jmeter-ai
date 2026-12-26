package org.qainsights.jmeter.ai.chaos;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.rmi.Remote;
import java.rmi.registry.LocateRegistry;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.jmeter.rmi.RmiUtils;
import org.apache.jmeter.util.JMeterUtils;

/** The JMeter servers listed in {@code remote_hosts}. */
public final class RemoteServers {
    private static final String ENGINE = "JMeterEngine";
    private static final int TIMEOUT_MILLIS = 3000;

    private RemoteServers() {
    }

    public static List<String> configured() {
        return parse(JMeterUtils.getPropDefault("remote_hosts", "127.0.0.1"));
    }

    static List<String> parse(String hosts) {
        return Arrays.stream(hosts.split(",")).map(String::trim).filter(host -> !host.isEmpty()).distinct().toList();
    }

    /** Fails with a message for the user when a server cannot take a test. Blocks on the network. */
    public static void requireReachable(List<String> servers) {
        List<String> missing = servers.stream().filter(server -> {
            try {
                engine(server);
                return false;
            } catch (IOException | IllegalArgumentException e) {
                return true;
            }
        }).toList();
        if (servers.isEmpty() || !missing.isEmpty()) {
            throw new ChaosException(servers.isEmpty() ? "remote_hosts lists no JMeter servers."
                    : "These JMeter servers cannot be reached: " + String.join(", ", missing)
                            + ". Start jmeter-server there, and check remote_hosts and the server.rmi.ssl settings.");
        }
    }

    static Thread inBackground(Runnable call) {
        Thread thread = new Thread(call, "chaos-server-call");
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    /** @return a reference that differs after the server restarts */
    static Remote engine(String server) throws IOException {
        InetSocketAddress address = address(server);
        try (Socket socket = new Socket()) {
            // RMI itself has no connect timeout.
            socket.connect(new InetSocketAddress(address.getHostString(), address.getPort()), TIMEOUT_MILLIS);
        }
        // A frozen server still accepts connections, and then RMI waits for its answer without a limit.
        FutureTask<Remote> lookup = new FutureTask<>(() -> LocateRegistry.getRegistry(address.getHostString(),
                address.getPort(), RmiUtils.createClientSocketFactory()).lookup(ENGINE));
        inBackground(lookup);
        try {
            return lookup.get(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
        } catch (ExecutionException e) {
            throw new IOException(e.getCause());
        } catch (TimeoutException e) {
            throw new IOException("No answer within " + TIMEOUT_MILLIS + " ms", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        }
    }

    /** Reads {@code host}, {@code host:port} and {@code [ipv6]:port} as JMeter does. */
    static InetSocketAddress address(String server) {
        int colon = server.indexOf(':', server.indexOf(']'));
        return colon < 0 ? InetSocketAddress.createUnresolved(server, RmiUtils.DEFAULT_RMI_PORT)
                : InetSocketAddress.createUnresolved(server.substring(0, colon),
                        Integer.parseInt(server.substring(colon + 1)));
    }
}

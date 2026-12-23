package org.qainsights.jmeter.ai.daemon;

import java.io.IOException;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.concurrent.CountDownLatch;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.qainsights.jmeter.ai.mcpserver.McpServerToken;
import org.qainsights.jmeter.ai.service.session.ConversationStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * CLI entry point for the headless Feather Wand daemon used by IDE extensions
 * (VS Code Agent View, IntelliJ, and headless MCP clients).
 * <p>
 * Prints one JSON handshake line to {@code stdout} on startup:
 * {@code {"ready":true,"port":...,"token":"...","url":"...","mcpUrl":"...","version":"..."}}
 */
public final class FeatherWandDaemonMain {

    private static final Logger log = LoggerFactory.getLogger(FeatherWandDaemonMain.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    private FeatherWandDaemonMain() {
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");
        Config config = Config.parse(args);

        Path jmeterHome = config.jmeterHome();
        HeadlessJMeterBootstrap.initialize(jmeterHome, config.userProperties());
        Path userProps = HeadlessJMeterBootstrap.resolveUserPropertiesPath(jmeterHome, config.userProperties());
        String token = resolveToken(config);

        CountDownLatch exitLatch = new CountDownLatch(1);
        DaemonHttpServer server = new DaemonHttpServer(
                config.port(),
                token,
                userProps,
                ConversationStore.open(),
                exitLatch::countDown);

        if (config.plan() != null) {
            server.planSession().loadFromFile(config.plan());
        }

        server.start();
        Runtime.getRuntime().addShutdownHook(new Thread(server::close, "fw-daemon-jvm-shutdown"));

        if (config.watchStdin()) {
            startStdinWatcher(exitLatch);
        }

        ObjectNode handshake = JSON.createObjectNode();
        handshake.put("ready", true);
        handshake.put("port", server.port());
        handshake.put("token", token);
        handshake.put("url", server.url());
        handshake.put("mcpUrl", server.mcpUrl());
        handshake.put("version", server.version());
        if (config.plan() != null) {
            handshake.put("planPath", config.plan().toAbsolutePath().normalize().toString());
        }
        System.out.println(JSON.writeValueAsString(handshake));
        System.out.flush();
        log.info("Feather Wand headless daemon listening on {} (MCP: {})", server.url(), server.mcpUrl());

        exitLatch.await();
        server.close();
    }

    private static String resolveToken(Config config) throws IOException {
        if (config.token() != null && !config.token().isBlank()) {
            return config.token().trim();
        }
        if (config.tokenFile() != null) {
            return McpServerToken.loadOrCreate(config.tokenFile());
        }
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static void startStdinWatcher(CountDownLatch exitLatch) {
        Thread watcher = new Thread(() -> {
            try {
                byte[] buf = new byte[256];
                while (System.in.read(buf) != -1) {
                    // ignore input; wait for parent process EOF
                }
            } catch (IOException ignored) {
                // treat read error as EOF
            } finally {
                exitLatch.countDown();
            }
        }, "fw-daemon-stdin-watcher");
        watcher.setDaemon(true);
        watcher.start();
    }

    record Config(Path jmeterHome, Path plan, int port, Path userProperties,
                  String token, Path tokenFile, boolean watchStdin) {

        static Config parse(String[] args) {
            Path jmeterHome = envPath("JMETER_HOME");
            Path plan = null;
            int port = 0;
            Path userProperties = null;
            String token = null;
            Path tokenFile = null;
            boolean watchStdin = false;

            for (int i = 0; i < args.length; i++) {
                String arg = args[i];
                switch (arg) {
                    case "--jmeter-home" -> jmeterHome = Path.of(requireNext(args, ++i, arg));
                    case "--plan" -> plan = Path.of(requireNext(args, ++i, arg));
                    case "--port" -> port = Integer.parseInt(requireNext(args, ++i, arg));
                    case "--user-properties" -> userProperties = Path.of(requireNext(args, ++i, arg));
                    case "--token" -> token = requireNext(args, ++i, arg);
                    case "--mcp-token-file" -> tokenFile = Path.of(requireNext(args, ++i, arg));
                    case "--watch-stdin" -> watchStdin = true;
                    default -> throw new IllegalArgumentException("Unknown argument: " + arg);
                }
            }
            return new Config(jmeterHome, plan, port, userProperties, token, tokenFile, watchStdin);
        }

        private static String requireNext(String[] args, int index, String flag) {
            if (index >= args.length) {
                throw new IllegalArgumentException("Missing value for " + flag);
            }
            return args[index];
        }

        private static Path envPath(String name) {
            String value = System.getenv(name);
            return value == null || value.isBlank() ? null : Path.of(value);
        }
    }
}

package org.qainsights.jmeter.ai.chaos.cli;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.qainsights.jmeter.ai.chaos.ChaosApp;
import org.qainsights.jmeter.ai.chaos.ChaosFault;
import org.qainsights.jmeter.ai.chaos.ChaosLevels;
import org.qainsights.jmeter.ai.chaos.ChaosPlan;
import org.qainsights.jmeter.ai.chaos.ChaosPreset;
import org.qainsights.jmeter.ai.chaos.ChaosRequest;
import org.qainsights.jmeter.ai.chaos.ChaosSla;
import org.qainsights.jmeter.ai.chaos.ChaosTarget;

/**
 * The {@code chaos} command line. Nobody reviews the settings before the fault starts, so anything missing or not
 * understood is an {@link IllegalArgumentException} instead of a default.
 */
final class ChaosOptions {
    static final String USAGE = """
            Runs a JMeter test, breaks part of the app with Chaos Mesh, and checks the SLA.

            java -jar $JMETER_HOME/lib/ext/jmeter-agent-<version>.jar chaos [options]

            Required
              -t <file>             Test plan (JMX)
              --context <name>      Cluster to break; must be the one kubectl points to
              --namespace <name>    Namespace of the app; must be in jmeter.ai.chaos.namespaces
              --fault <text>        "300 ms delay on payment for 2 min, p95 under 800 ms, errors under 1%"
                                    "find the breaking point for delay on payment up to 500 ms, p95 under 800 ms"

            Load
              -r                    Run on the JMeter servers in remote_hosts
              -R <hosts>            Run on these JMeter servers
              -l <file>             Write results to a new JTL file
              -J<name>=<value>      Set a JMeter property here
              -G<name>=<value>      Set a JMeter property here and on the servers
              -q <file>             Read more JMeter properties
              -j <file>             JMeter log file (jmeter.log)

            Chaos test
              --pods <number>       Pods to hit (1)
              --container <name>    Container to stress with CPU load (needed when a pod has several)
              --warm-up <time>      Such as 30s or 2m (30s)
              --baseline <time>     (2m)
              --recovery <time>     (2m)
              --transactions        Judge each transaction instead of each request
              --stop-above <n>      Remove the fault when more than n% of requests fail (50)
              --report <file>       Write the result as Markdown
              --dry-run             Check everything and show the experiment without running it

            Exit code: 0 passed, 1 SLA broke, 2 inconclusive, 3 not started
            """;

    private static final Pattern TIME = Pattern.compile("(\\d+)\\s*(s|m|)");
    private static final Duration DEFAULT_PHASE = Duration.ofMinutes(2);

    private Path plan;
    private Path results;
    private Path report;
    private Path moreProperties;
    private Path log;
    private String context;
    private String namespace;
    private ChaosRequest request;
    private String container;
    private int pods = 1;
    private Duration warmUp = Duration.ofSeconds(30);
    private Duration baseline = DEFAULT_PHASE;
    private Duration recovery = DEFAULT_PHASE;
    private double stopAbove = 50;
    private boolean transactions;
    private boolean dryRun;
    private boolean configuredServers;
    private List<String> servers = List.of();
    private final Properties properties = new Properties();
    private final Properties serverProperties = new Properties();

    static ChaosOptions parse(List<String> args) {
        ChaosOptions options = new ChaosOptions();
        List<String> left = new ArrayList<>(args);
        while (!left.isEmpty()) {
            options.read(left.remove(0), left);
        }
        require(options.plan, "-t");
        require(options.context, "--context");
        require(options.namespace, "--namespace");
        require(options.request, "--fault");
        if (!Files.isRegularFile(options.plan)) {
            throw new IllegalArgumentException("The test plan " + options.plan + " does not exist");
        }
        options.checkFiles();
        return options;
    }

    private void checkFiles() {
        if (report != null) {
            for (Path used : Arrays.asList(plan, results, moreProperties, log)) {
                if (used != null && isSameFile(report, used)) {
                    throw new IllegalArgumentException("--report would overwrite " + used + ". Use another file.");
                }
            }
        }
    }

    private static boolean isSameFile(Path first, Path second) {
        try {
            return first.toAbsolutePath().normalize().equals(second.toAbsolutePath().normalize())
                    || Files.exists(first) && Files.exists(second) && Files.isSameFile(first, second);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void read(String name, List<String> left) {
        if (name.startsWith("-J") || name.startsWith("-G")) {
            String pair = name.length() > 2 ? name.substring(2) : value(name, left);
            int equals = pair.indexOf('=');
            if (equals < 1) {
                throw new IllegalArgumentException(name.substring(0, 2) + " needs <name>=<value>");
            }
            properties.setProperty(pair.substring(0, equals), pair.substring(equals + 1));
            if (name.startsWith("-G")) {
                serverProperties.setProperty(pair.substring(0, equals), pair.substring(equals + 1));
            }
            return;
        }
        switch (name) {
            case "-t" -> plan = Path.of(value(name, left));
            case "-l" -> results = Path.of(value(name, left)).toAbsolutePath();
            case "-q" -> moreProperties = Path.of(value(name, left));
            // Read by CommandLine, because logging starts before this class is loaded.
            case "-j" -> log = Path.of(value(name, left));
            case "-r" -> configuredServers = true;
            case "-R" -> servers = servers(value(name, left));
            case "--context" -> context = value(name, left);
            case "--namespace" -> namespace = value(name, left);
            case "--fault" -> request = fault(value(name, left));
            case "--pods" -> pods = (int) number(name, value(name, left), 1, 1000);
            case "--container" -> container = value(name, left);
            case "--warm-up" -> warmUp = time(name, value(name, left));
            case "--baseline" -> baseline = time(name, value(name, left));
            case "--recovery" -> recovery = time(name, value(name, left));
            case "--stop-above" -> stopAbove = number(name, value(name, left), 0.1, 100);
            case "--transactions" -> transactions = true;
            case "--report" -> report = Path.of(value(name, left)).toAbsolutePath();
            case "--dry-run" -> dryRun = true;
            default -> throw new IllegalArgumentException("Unknown option: " + name);
        }
    }

    private static String value(String name, List<String> left) {
        if (left.isEmpty()) {
            throw new IllegalArgumentException(name + " needs a value");
        }
        return left.remove(0);
    }

    private static List<String> servers(String hosts) {
        List<String> servers = Arrays.stream(hosts.split(",")).map(String::trim)
                .filter(server -> !server.isEmpty()).distinct().toList();
        if (servers.isEmpty()) {
            throw new IllegalArgumentException("-R names no JMeter servers");
        }
        return servers;
    }

    private static void require(Object value, String name) {
        if (value == null) {
            throw new IllegalArgumentException(name + " is missing");
        }
    }

    private static Duration time(String name, String text) {
        Matcher matcher = TIME.matcher(text.trim());
        if (!matcher.matches() || matcher.group(1).length() > 6) {
            throw new IllegalArgumentException(name + " needs a time such as 30s or 2m, not '" + text + "'");
        }
        long amount = Long.parseLong(matcher.group(1));
        return matcher.group(2).equals("m") ? Duration.ofMinutes(amount) : Duration.ofSeconds(amount);
    }

    private static double number(String name, String text, double min, double max) {
        try {
            double value = Double.parseDouble(text);
            if (value >= min && value <= max) {
                return value;
            }
        } catch (NumberFormatException e) {
            // Reported below.
        }
        throw new IllegalArgumentException(name + " must be a number from " + min + " to " + max);
    }

    private static ChaosRequest fault(String text) {
        ChaosRequest request = ChaosRequest.parse(text);
        if (!request.unread().isEmpty()) {
            throw new IllegalArgumentException("Not understood in --fault: \"" + request.unread() + "\"");
        }
        ChaosPreset preset = request.preset().orElseThrow(() -> new IllegalArgumentException(
                "--fault does not name a fault: use delay, packet loss, cpu load, pod failure or pod kill"));
        if (preset.hasAmount() && request.amount().isEmpty() && request.search().isEmpty()) {
            throw new IllegalArgumentException("--fault does not say how much " + preset.toString().toLowerCase()
                    + ", such as " + preset.defaultAmount() + " " + preset.unit());
        }
        if (request.app().isEmpty()) {
            throw new IllegalArgumentException("--fault does not name the app: add \"on <app>\"");
        }
        if (request.p95Millis().isEmpty()) {
            throw new IllegalArgumentException("--fault has no p95 limit: add \"p95 under 800 ms\"");
        }
        return request;
    }

    /** @param apps the apps running in the namespace */
    ChaosLevels levels(List<ChaosApp> apps) {
        String wanted = request.app().orElseThrow();
        List<ChaosApp> named = apps.stream().filter(running -> running.value().equalsIgnoreCase(wanted)).toList();
        if (named.isEmpty()) {
            throw new IllegalArgumentException("'" + wanted + "' is not running in '" + namespace
                    + "'. Running there: " + (apps.isEmpty() ? "nothing with an app label"
                    : String.join(", ", apps.stream().map(ChaosApp::value).toList())));
        }
        if (named.size() > 1) {
            throw new IllegalArgumentException("'" + wanted + "' matches more than one app in '" + namespace + "': "
                    + String.join(", ", named.stream().map(app -> app.key() + "=" + app.value()).toList())
                    + ". Pick one in the Chaos Test window instead.");
        }
        ChaosApp app = named.get(0);
        ChaosPreset preset = request.preset().orElseThrow();
        List<String> containers = preset == ChaosPreset.CPU ? List.of(containerOf(app)) : List.of();
        int amount = request.search().map(ChaosLevels.Range::from).orElse(request.amount().orElse(0));
        ChaosFault kind = preset.fault(amount, containers);
        ChaosPlan first = new ChaosPlan(context, new ChaosTarget(namespace, app.labels(), pods), kind,
                new ChaosSla(request.p95Millis().orElseThrow(), request.maxErrorPercent().orElse(1.0),
                        transactions ? ChaosSla.Scope.TRANSACTIONS : ChaosSla.Scope.REQUESTS),
                warmUp, baseline, request.fault().orElse(DEFAULT_PHASE), recovery, stopAbove);
        return request.search().map(range -> ChaosLevels.search(first, preset, containers, range))
                .orElseGet(() -> new ChaosLevels(List.of(first)));
    }

    private String containerOf(ChaosApp app) {
        if (container == null && app.containers().size() == 1) {
            return app.containers().get(0);
        }
        if (container == null || !app.containers().contains(container)) {
            throw new IllegalArgumentException("--container must be one of: " + String.join(", ", app.containers()));
        }
        return container;
    }

    String faultName() {
        return request.preset().orElseThrow().toString();
    }

    Path plan() {
        return plan;
    }

    Path results() {
        return results;
    }

    Path report() {
        return report;
    }

    Path moreProperties() {
        return moreProperties;
    }

    String context() {
        return context;
    }

    String namespace() {
        return namespace;
    }

    boolean dryRun() {
        return dryRun;
    }

    /** True for {@code -r} without {@code -R}: the servers come from the JMeter properties. */
    boolean configuredServers() {
        return configuredServers && servers.isEmpty();
    }

    List<String> servers() {
        return servers;
    }

    Properties properties() {
        return properties;
    }

    Properties serverProperties() {
        return serverProperties;
    }
}

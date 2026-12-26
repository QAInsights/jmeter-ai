package org.qainsights.jmeter.ai.chaos.cli;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.apache.jmeter.util.JMeterUtils;
import org.apache.jorphan.collections.HashTree;
import org.qainsights.jmeter.ai.chaos.BreakingPoint;
import org.qainsights.jmeter.ai.chaos.ChaosException;
import org.qainsights.jmeter.ai.chaos.ChaosLevels;
import org.qainsights.jmeter.ai.chaos.ChaosMesh;
import org.qainsights.jmeter.ai.chaos.ChaosPolicy;
import org.qainsights.jmeter.ai.chaos.ChaosReview;
import org.qainsights.jmeter.ai.chaos.ChaosTest;
import org.qainsights.jmeter.ai.chaos.ChaosVerdict;
import org.qainsights.jmeter.ai.chaos.GuiLoadRun;
import org.qainsights.jmeter.ai.chaos.LoadCheck;
import org.qainsights.jmeter.ai.chaos.LoadRun;
import org.qainsights.jmeter.ai.chaos.RemoteLoadRun;
import org.qainsights.jmeter.ai.chaos.RemoteServers;
import org.qainsights.jmeter.ai.daemon.HeadlessJMeterBootstrap;

/** Runs a chaos test without the JMeter window. Started by {@code org.qainsights.jmeter.ai.CommandLine}. */
public final class ChaosCommand {
    static final int PASSED = 0;
    static final int FAILED = 1;
    static final int INCONCLUSIVE = 2;
    static final int NOT_STARTED = 3;

    private static final Duration LAST_RESULTS = Duration.ofSeconds(20);
    /** Longer than removing a fault may take. */
    private static final Duration CLEANUP = Duration.ofSeconds(60);

    private final PrintStream out;
    private final ExtraClasspath classpath;

    private ChaosCommand(PrintStream out, ExtraClasspath classpath) {
        this.out = out;
        this.classpath = classpath;
    }

    /**
     * @param classLoader takes the jars that the properties and the test plan name
     * @return the exit code
     */
    public static int run(Path jmeterHome, List<String> args, Consumer<URL> classLoader) {
        if (args.isEmpty() || args.contains("--help") || args.contains("-h")) {
            System.out.println(ChaosOptions.USAGE);
            return args.isEmpty() ? NOT_STARTED : PASSED;
        }
        try {
            return new ChaosCommand(System.out, new ExtraClasspath(classLoader)).run(jmeterHome, ChaosOptions.parse(args));
        } catch (ChaosException | IllegalArgumentException | IOException e) {
            System.err.println("Not started: " + e.getMessage());
            return NOT_STARTED;
        }
    }

    private int run(Path jmeterHome, ChaosOptions options) throws IOException {
        loadProperties(jmeterHome, options);
        classpath.addConfigured();
        List<String> servers = options.configuredServers() ? RemoteServers.configured() : options.servers();
        if (options.configuredServers() && servers.isEmpty()) {
            throw new ChaosException("-r is set, but remote_hosts lists no JMeter servers.");
        }
        ChaosPolicy.fromProperties().check(options.context(), options.namespace());
        ChaosMesh mesh = new ChaosMesh();
        String selected = mesh.currentContext();
        if (!selected.equals(options.context())) {
            throw new ChaosException("kubectl points to '" + selected + "', not to '" + options.context() + "'.");
        }
        ChaosLevels levels = options.levels(mesh.apps(options.context(), options.namespace()));
        HashTree plan = PlanFile.load(options.plan(), options.results());
        classpath.addFrom(plan);
        ChaosReview review = ChaosReview.check(mesh, levels, servers);
        review.facts(options.faultName()).forEach(out::println);
        LoadCheck.plan(plan, levels.loadNeeded()).forEach(warning -> out.println("Warning: " + warning));
        if (!servers.isEmpty()) {
            out.println("Warning: " + LoadCheck.ON_SERVERS);
        }
        if (options.dryRun()) {
            out.println("\n" + review.yaml() + "\nDry run: nothing was started.");
            return PASSED;
        }

        long p95Limit = review.plan().sla().p95Millis();
        LoadRun load = servers.isEmpty() ? new LocalLoadRun(plan, GuiLoadRun.phases(levels.total(), p95Limit))
                : new RemoteLoadRun(servers, () -> plan, options.serverProperties(), levels.total(), p95Limit);
        ChaosTest test = new ChaosTest(levels, review.experiments(), mesh, load);
        ChaosVerdict verdict = runUntilDone(test, load);

        String report = levels.isSearch() && !test.steps().isEmpty() ? new BreakingPoint(levels, test.steps()).markdown()
                : verdict.markdown(review.plan());
        out.println("\n" + report);
        if (!verdict.cleanupProblem().isEmpty()) {
            System.err.println("THE FAULT MAY STILL BE ACTIVE: " + verdict.cleanupProblem());
        }
        if (options.report() != null) {
            try {
                Files.writeString(options.report(), report);
            } catch (IOException e) {
                System.err.println("The report could not be written: " + e);
            }
        }
        return load.snapshot().phases().isEmpty() ? NOT_STARTED : exitCode(verdict.outcome());
    }

    static int exitCode(ChaosVerdict.Outcome outcome) {
        return switch (outcome) {
            case PASSED -> PASSED;
            case FAILED -> FAILED;
            case INCONCLUSIVE -> INCONCLUSIVE;
        };
    }

    private ChaosVerdict runUntilDone(ChaosTest test, LoadRun load) {
        CountDownLatch done = new CountDownLatch(1);
        Thread progress = new Thread(() -> showProgress(test), "chaos-progress");
        progress.setDaemon(true);
        progress.start();
        Thread onKill = new Thread(() -> {
            System.err.println("Stopping: removing the fault first.");
            test.cancel();
            try {
                done.await(CLEANUP.toMillis(), TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "chaos-stop");
        Runtime.getRuntime().addShutdownHook(onKill);
        try {
            ChaosVerdict verdict = test.run();
            if (!verdict.cleanupProblem().isEmpty()) {
                verdict = verdict.withCleanupProblem(test.retryCleanup());
            }
            progress.interrupt();
            done.countDown();
            load.awaitEnd(LAST_RESULTS);
            Runtime.getRuntime().removeShutdownHook(onKill);
            return verdict;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ChaosException("The chaos test was interrupted.", e);
        } finally {
            done.countDown();
        }
    }

    private void showProgress(ChaosTest test) {
        String shown = "";
        while (true) {
            String activity = test.activity();
            if (!activity.equals(shown)) {
                out.println(LocalTime.now().truncatedTo(ChronoUnit.SECONDS) + "  " + activity);
                shown = activity;
            }
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private static void loadProperties(Path jmeterHome, ChaosOptions options) throws IOException {
        HeadlessJMeterBootstrap.initialize(jmeterHome, null);
        if (options.moreProperties() != null && !Files.isRegularFile(options.moreProperties())) {
            throw new IllegalArgumentException("The properties file " + options.moreProperties() + " does not exist");
        }
        HeadlessJMeterBootstrap.mergeProperties(options.moreProperties());
        options.properties().forEach((name, value) -> JMeterUtils.setProperty((String) name, (String) value));
        String file = JMeterUtils.getPropDefault("system.properties", "");
        Path system = jmeterHome.resolve("bin").resolve(file);
        if (!file.isEmpty() && Files.isRegularFile(system)) {
            try (InputStream in = Files.newInputStream(system)) {
                System.getProperties().load(in);
            }
        }
    }
}

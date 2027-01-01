package org.qainsights.jmeter.ai.chaos;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.qainsights.jmeter.ai.cli.CliProcessResult;
import org.qainsights.jmeter.ai.cli.CliProcessRunner;
import org.qainsights.jmeter.ai.cli.CliProviderException;
import org.qainsights.jmeter.ai.cli.DefaultCliProcessRunner;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs Chaos Mesh experiments through the user's own {@code kubectl} login. Every call blocks on
 * the cluster, so keep them off the Swing thread.
 */
public final class ChaosMesh {

    static final String API_GROUP = "chaos-mesh.org";
    public static final String KUBECTL_KEY = "jmeter.ai.chaos.kubectl.executable";

    private static final Logger log = LoggerFactory.getLogger(ChaosMesh.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int REQUEST_SECONDS = 10;
    private static final Duration PROCESS_TIMEOUT = Duration.ofSeconds(20);
    private static final int RECOVERY_SECONDS = 30;
    /** The longest that {@link #stop} waits for Chaos Mesh to undo a fault. */
    public static final Duration STOP_TIMEOUT = PROCESS_TIMEOUT.plusSeconds(RECOVERY_SECONDS);

    private final CliProcessRunner runner;
    private final String kubectl;
    private final ChaosPolicy policy;
    private final Set<ChaosExperiment> active = ConcurrentHashMap.newKeySet();
    private boolean hooked;

    public ChaosMesh() {
        this(new DefaultCliProcessRunner(), executable(), ChaosPolicy.fromProperties());
    }

    ChaosMesh(CliProcessRunner runner, String kubectl, ChaosPolicy policy) {
        this.runner = runner;
        this.kubectl = kubectl;
        this.policy = policy;
    }

    private static String executable() {
        String configured = AiConfig.getProperty(KUBECTL_KEY, "").trim();
        return configured.isEmpty() ? "kubectl" : configured;
    }

    public String currentContext() {
        return require(run(null, "config", "current-context"), "No cluster is selected in kubectl").strip();
    }

    /** Everything that would stop this fault from running or being cleaned up; empty when ready. */
    public List<String> problems(String context, String namespace, ChaosFault fault) {
        try {
            policy.check(context, namespace);
            String installed = require(kubectl(context, null, "api-resources", "--api-group=" + API_GROUP,
                    "--output=name"), "Could not reach the cluster '" + context + "'");
            String resource = ChaosExperiment.resource(fault);
            if (installed.lines().noneMatch(resource::equals)) {
                return List.of("Chaos Mesh is not installed in the cluster '" + context + "'.");
            }
            List<String> problems = new ArrayList<>();
            // kubectl lists and watches the fault to see its deletion finish.
            for (String verb : List.of("create", "get", "delete", "list", "watch")) {
                requirePermission(context, namespace, verb, resource, problems);
            }
            requirePermission(context, namespace, "list", "pods", problems);
            return problems;
        } catch (ChaosException e) {
            return List.of(e.getMessage());
        }
    }

    private void requirePermission(String context, String namespace, String verb, String resource,
                                   List<String> problems) {
        CliProcessResult result = kubectl(context, null, "auth", "can-i", verb, resource, "--namespace=" + namespace);
        String answer = result.getStdout().strip();
        if (answer.startsWith("no")) {
            problems.add("Your cluster login cannot " + verb + " " + resource + " in '" + namespace + "'.");
        } else if (!result.isSuccess()) {
            throw failure("Could not check cluster permissions", result);
        }
    }

    /** Names of the running pods the target's labels match, before the pod limit is applied. */
    public List<String> matchingPods(String context, ChaosTarget target) {
        String names = require(kubectl(context, null, "get", "pods", "--namespace=" + target.namespace(),
                "--selector=" + target.selector(), "--field-selector=status.phase=Running",
                "--output=jsonpath={.items[*].metadata.name}"), "Could not list the matching pods");
        return Arrays.stream(names.strip().split("\\s+")).filter(name -> !name.isEmpty()).toList();
    }

    /** The apps running in a namespace, told apart by their usual name label. */
    public List<ChaosApp> apps(String context, String namespace) {
        String body = require(kubectl(context, null, "get", "pods", "--namespace=" + namespace,
                "--field-selector=status.phase=Running", "--output=json"), "Could not list the pods");
        try {
            return ChaosApp.group(JSON.readTree(body).path("items"));
        } catch (JsonProcessingException e) {
            throw new ChaosException("Could not list the pods: unexpected output from kubectl", e);
        }
    }

    /** Has the cluster and Chaos Mesh check the experiment without running it. */
    public void validate(ChaosExperiment experiment) {
        require(kubectl(experiment.context(), experiment.yaml(), "create", "--dry-run=server", "--output=name",
                "--filename=-"), "The cluster rejected this experiment");
    }

    /**
     * Asks for the fault. Returning means the cluster accepted it, not that it landed: poll
     * {@link #status} for that.
     */
    public void start(ChaosExperiment experiment) {
        policy.check(experiment.context(), experiment.target().namespace());
        stopOnExit();
        active.add(experiment);
        try {
            require(kubectl(experiment.context(), experiment.yaml(), "create", "--output=name", "--filename=-"),
                    "Could not start the fault");
        } catch (ChaosException e) {
            // A timeout or dropped connection does not tell whether the fault was created.
            try {
                stop(experiment);
            } catch (ChaosException cleanup) {
                e.addSuppressed(cleanup);
                throw new ChaosException(e.getMessage() + " " + cleanup.getMessage(), e);
            }
            throw e;
        }
    }

    public ChaosStatus status(ChaosExperiment experiment) {
        CliProcessResult result = kubectl(experiment.context(), null, "get", experiment.resource(), experiment.name(),
                "--namespace=" + experiment.target().namespace(), "--ignore-not-found", "--output=json");
        String body = require(result, "Could not read the fault's status");
        if (body.isBlank()) {
            return ChaosStatus.gone();
        }
        ChaosStatus status;
        try {
            JsonNode resource = JSON.readTree(body);
            status = ChaosStatus.parse(resource);
        } catch (JsonProcessingException e) {
            throw new ChaosException("Could not read the fault's status: unexpected output from kubectl", e);
        }
        if (status.state() == ChaosStatus.State.PENDING && status.problem().isEmpty()) {
            return status.withProblem(lastWarning(experiment));
        }
        return status;
    }

    /** Selection failures, such as no matching pod, only show up as Kubernetes events. */
    private String lastWarning(ChaosExperiment experiment) {
        CliProcessResult result = kubectl(experiment.context(), null, "get", "events",
                "--namespace=" + experiment.target().namespace(),
                "--field-selector=type=Warning,involvedObject.name=" + experiment.name(),
                "--output=jsonpath={.items[-1:].message}");
        return result.isSuccess() ? result.getStdout().strip()
                : failure("The fault has not landed yet, and the reason could not be read", result).getMessage();
    }

    /**
     * Removes the fault and waits until Chaos Mesh has undone it on every pod. Safe to call again.
     *
     * @throws ChaosException when recovery is not confirmed, so the fault may still be active
     */
    public void stop(ChaosExperiment experiment) {
        // A cancelled run arrives here interrupted, which would make the runner give up at once.
        boolean interrupted = Thread.interrupted();
        try {
            delete(experiment, true);
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void delete(ChaosExperiment experiment, boolean waitForRecovery) {
        List<String> args = new ArrayList<>(List.of("delete", experiment.resource(), experiment.name(),
                "--namespace=" + experiment.target().namespace(), "--ignore-not-found", "--output=name"));
        args.add("--wait=" + waitForRecovery);
        Duration timeout = PROCESS_TIMEOUT;
        if (waitForRecovery) {
            // Chaos Mesh holds the deletion back with a finalizer until the fault is undone.
            args.add("--timeout=" + RECOVERY_SECONDS + "s");
            timeout = STOP_TIMEOUT;
        }
        // --request-timeout would also cut the wait short.
        List<String> command = new ArrayList<>(List.of(kubectl, "--context=" + experiment.context()));
        command.addAll(args);
        require(execute(command, null, timeout), "Recovery is not confirmed, so the fault may still be active. Check "
                + experiment.resource() + "/" + experiment.name() + " in '" + experiment.target().namespace() + "'");
        active.remove(experiment);
    }

    private synchronized void stopOnExit() {
        if (!hooked) {
            Runtime.getRuntime().addShutdownHook(new Thread(this::requestStopAll, "chaos-shutdown"));
            hooked = true;
        }
    }

    /** Requests removal without waiting for recovery, so closing JMeter is not held up. */
    void requestStopAll() {
        for (ChaosExperiment experiment : active) {
            try {
                delete(experiment, false);
            } catch (ChaosException e) {
                log.warn("Could not remove the fault on exit: {}", e.getMessage());
            }
        }
    }

    private CliProcessResult kubectl(String context, String stdin, String... args) {
        List<String> command = new ArrayList<>(List.of("--context=" + context,
                "--request-timeout=" + REQUEST_SECONDS + "s"));
        command.addAll(List.of(args));
        return run(stdin, command.toArray(String[]::new));
    }

    private CliProcessResult run(String stdin, String... args) {
        List<String> command = new ArrayList<>(List.of(kubectl));
        command.addAll(List.of(args));
        return execute(command, stdin, PROCESS_TIMEOUT);
    }

    private CliProcessResult execute(List<String> command, String stdin, Duration timeout) {
        try {
            return runner.run(command, stdin, timeout);
        } catch (CliProviderException e) {
            throw new ChaosException(e.getMessage(), e);
        }
    }

    private static String require(CliProcessResult result, String problem) {
        if (!result.isSuccess()) {
            throw failure(problem, result);
        }
        return result.getStdout();
    }

    private static ChaosException failure(String problem, CliProcessResult result) {
        String reason = result.isTimedOut() ? "kubectl did not answer in time" : result.getStderr().strip();
        return new ChaosException(reason.isEmpty() ? problem + "." : problem + ": " + reason);
    }
}

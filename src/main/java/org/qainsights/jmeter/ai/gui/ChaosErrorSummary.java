package org.qainsights.jmeter.ai.gui;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Turns verbose {@code kubectl}, cluster, and remote-runner error dumps into a calm one-line
 * summary for subtle inline banners while preserving the full raw message for inspection and copy.
 */
record ChaosErrorSummary(String summary, String details, boolean clusterUnreachable) {

    enum Source {
        CLUSTER,
        GENERAL
    }

    private static final int MAX_INLINE_LENGTH = 110;
    private static final int TRUNCATE_LENGTH = 96;
    private static final Pattern KLOG_PREFIX = Pattern.compile("^[EWI]\\d{4}\\s+\\d{2}:\\d{2}:\\d{2}\\.\\d+\\s+.*");
    private static final Pattern INLINE_KLOG = Pattern.compile(":\\s*[EWI]\\d{4}\\s+\\d{2}:\\d{2}:\\d{2}\\.\\d+\\s+.*");

    boolean hasDetails() {
        return !details.isEmpty();
    }

    static ChaosErrorSummary summarize(String raw, String context) {
        return summarize(raw, context, Source.GENERAL, "");
    }

    static ChaosErrorSummary summarize(String raw, String context, Source source, String kubectlExecutable) {
        if (raw == null) {
            return new ChaosErrorSummary("", "", false);
        }
        String trimmed = raw.replace("\r\n", "\n").replace('\r', '\n').trim();
        if (trimmed.isEmpty()) {
            return new ChaosErrorSummary("", "", false);
        }
        String ctx = context == null ? "" : context.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);

        // 1. Missing kubectl executable (restricted to kubectl-originated errors or explicit kubectl mentions)
        if (isMissingKubectl(lower, source, kubectlExecutable)) {
            return new ChaosErrorSummary(
                    "kubectl was not found. Configure the kubectl path in Settings \u2192 Chaos Test.",
                    trimmed, true);
        }

        // 2. No kubectl context selected
        if (containsAny(lower, "no cluster is selected in kubectl", "current-context is not set")) {
            String summary = "No Kubernetes cluster is selected in kubectl.";
            String details = trimmed.equalsIgnoreCase(summary) ? "" : trimmed;
            return new ChaosErrorSummary(summary, details, true);
        }

        // 3. Cluster unreachable / connection errors (Docker Desktop stopped, minikube down, timeout, TLS)
        String reachabilityCause = reachabilityCause(lower);
        if (reachabilityCause != null) {
            String target = ctx.isEmpty() ? "Kubernetes cluster" : "Cluster '" + ctx + "'";
            return new ChaosErrorSummary(
                    target + " is not reachable (" + reachabilityCause + ").",
                    trimmed, true);
        }

        // 4. Authentication failures
        if (containsAny(lower,
                "the server has asked for the client to provide credentials",
                "must be logged in to the server",
                "unauthorized")) {
            String summary = ctx.isEmpty()
                    ? "Cluster authentication failed. Check your kubeconfig credentials."
                    : "Authentication failed for cluster '" + ctx + "'. Check your kubeconfig.";
            return new ChaosErrorSummary(summary, trimmed, false);
        }

        // 5. Short single-line messages (form validation, empty namespace notices) need no details drawer
        if (!trimmed.contains("\n") && trimmed.length() <= MAX_INLINE_LENGTH) {
            return new ChaosErrorSummary(trimmed, "", false);
        }

        // 6. Multiline or long errors: keep the first meaningful line and offer full details + Copy
        List<String> nonEmptyLines = trimmed.lines()
                .map(String::trim)
                .filter(line -> !line.isEmpty())
                .toList();
        boolean hasKlogNoise = nonEmptyLines.stream().anyMatch(line -> KLOG_PREFIX.matcher(line).matches())
                || INLINE_KLOG.matcher(trimmed).find();

        String first = nonEmptyLines.stream()
                .filter(line -> !KLOG_PREFIX.matcher(line).matches())
                .findFirst()
                .orElse(nonEmptyLines.get(0));
        first = INLINE_KLOG.matcher(first).replaceFirst("").trim();
        if (first.endsWith(":")) {
            first = first.substring(0, first.length() - 1).trim();
        }
        String compact = truncate(first, TRUNCATE_LENGTH);
        if (!hasKlogNoise && nonEmptyLines.size() > 1) {
            compact = compact + " (+" + (nonEmptyLines.size() - 1) + " more)";
        }
        return new ChaosErrorSummary(compact, trimmed, false);
    }

    private static boolean isMissingKubectl(String lower, Source source, String kubectlExecutable) {
        String configured = kubectlExecutable == null ? "" : kubectlExecutable.trim().toLowerCase(Locale.ROOT);
        boolean mentionsKubectl = lower.contains("kubectl")
                || (!configured.isEmpty() && lower.contains(configured));

        // DefaultCliProcessRunner format: "Could not start '<executable>'. Check that it is installed and on your PATH."
        if (lower.contains("could not start '") && lower.contains("check that it is installed and on your path")) {
            return source == Source.CLUSTER || mentionsKubectl;
        }
        if (containsAny(lower, "executable file not found", "cannot run program", "no such file or directory")) {
            return mentionsKubectl;
        }
        return false;
    }

    private static String reachabilityCause(String lower) {
        if (containsAny(lower, "connection refused", "actively refused")) {
            return "connection refused";
        }
        if (lower.contains("no such host")) {
            return "host not found";
        }
        if (containsAny(lower, "i/o timeout", "did not answer in time", "context deadline exceeded",
                "tls handshake timeout", "timed out")) {
            return "timed out";
        }
        if (containsAny(lower, "x509:", "certificate signed by unknown authority", "tls:")) {
            return "TLS/certificate error";
        }
        if (containsAny(lower, "unable to connect to the server", "could not reach the cluster")
                || (lower.contains("connection reset by peer") && containsAny(lower, "dial tcp", "server", "kubectl"))) {
            return "unable to connect";
        }
        return null;
    }

    private static boolean containsAny(String haystack, String... needles) {
        for (String needle : needles) {
            if (haystack.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private static String truncate(String text, int max) {
        if (text.length() <= max) {
            return text;
        }
        int cut = text.lastIndexOf(' ', max - 1);
        if (cut < max / 2) {
            cut = max - 1;
        }
        return text.substring(0, cut).trim() + "\u2026";
    }
}

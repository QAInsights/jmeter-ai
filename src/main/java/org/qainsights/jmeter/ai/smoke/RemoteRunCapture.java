package org.qainsights.jmeter.ai.smoke;

import java.time.Duration;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import org.apache.jmeter.control.TransactionController;
import org.apache.jmeter.engine.util.NoThreadClone;
import org.apache.jmeter.samplers.Remoteable;
import org.apache.jmeter.samplers.SampleEvent;
import org.apache.jmeter.samplers.SampleListener;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.testelement.AbstractTestElement;
import org.apache.jmeter.testelement.TestStateListener;
import org.apache.jmeter.threads.JMeterContextService;

/**
 * Feeds the results of remote JMeter servers into {@link RunPhases}. It stays on this machine: JMeter sends the servers
 * a stub, so they do not need Feather Wand.
 *
 * <p>Results carry the server's clock. The fastest delivery seen from a server shows how far its clock is off, and its
 * results are moved by that much.
 */
public final class RemoteRunCapture extends AbstractTestElement
        implements SampleListener, TestStateListener, Remoteable, NoThreadClone {
    private final List<String> servers;
    private final RunPhases phases;
    private final LongSupplier clock;
    private final IntSupplier activeUsers;
    private final Set<String> waitingFor;
    private final Map<String, Long> clockShift = new HashMap<>();
    private final Map<String, Long> heardAt = new HashMap<>();
    private final Set<String> answered = new HashSet<>();
    private final CountDownLatch running;
    private boolean stopping;
    private String problem = "";

    /** @param servers as in {@code remote_hosts}, which is how the servers identify themselves */
    public RemoteRunCapture(List<String> servers, RunPhases phases) {
        this(servers, phases, System::currentTimeMillis, JMeterContextService::getNumberOfThreads);
    }

    RemoteRunCapture(List<String> servers, RunPhases phases, LongSupplier clock, IntSupplier activeUsers) {
        // Longest first, because users are matched to a server by the start of their thread name.
        this.servers = servers.stream().sorted(Comparator.comparingInt(String::length).reversed()).toList();
        this.phases = phases;
        this.clock = clock;
        this.activeUsers = activeUsers;
        this.waitingFor = new HashSet<>(servers);
        this.running = new CountDownLatch(servers.size());
    }

    /** JMeter copies the plan for every server; all copies report here. */
    @Override
    public Object clone() {
        return this;
    }

    @Override
    public void testStarted() {
        // Servers report testStarted(host).
    }

    @Override
    public void testEnded() {
        // Servers report testEnded(host).
    }

    /** The run begins once every server has started. */
    @Override
    public synchronized void testStarted(String host) {
        if (waitingFor.remove(host)) {
            heardAt.put(host, clock.getAsLong());
            if (waitingFor.isEmpty() && problem.isEmpty()) {
                phases.begin();
            }
        }
    }

    @Override
    public void testEnded(String host) {
        synchronized (this) {
            if (!stopping) {
                fail("The JMeter server " + host + " finished before the chaos test did.");
            }
        }
        running.countDown();
    }

    @Override
    public synchronized void sampleOccurred(SampleEvent event) {
        SampleResult result = event.getResult();
        if (result == null) {
            return;
        }
        String user = result.getThreadName();
        String server = servers.stream().filter(name -> user.startsWith(name + "-")).findFirst()
                .orElse(event.getHostname());
        long now = clock.getAsLong();
        heardAt.put(server, now);
        long shift = clockShift.merge(server, now - result.getEndTime(), Math::min);
        answered.add(user);
        if (waitingFor.isEmpty() && problem.isEmpty()) {
            record(result, shift);
        }
    }

    private boolean record(SampleResult result, long shift) {
        String label = SmokeRunCapture.clean(result.getSampleLabel());
        if (!TransactionController.isFromTransactionController(result)) {
            phases.record(label, result, !result.isSuccessful(), false, shift);
            return !result.isSuccessful();
        }
        boolean failed = !result.isSuccessful();
        for (SampleResult child : result.getSubResults()) {
            failed |= record(child, shift);
        }
        phases.recordTransaction(label, result, failed, shift);
        return failed;
    }

    /** Waits until every server has finished and sent its last results. */
    public void awaitEnd(Duration limit) throws InterruptedException {
        running.await(limit.toMillis(), TimeUnit.MILLISECONDS);
    }

    /** Users who have had no answer since {@link #expectAnswers}. */
    public synchronized int silentUsers() {
        return Math.max(0, activeUsers.getAsInt() - answered.size());
    }

    /** Starts counting {@link #silentUsers} from now. */
    public synchronized void expectAnswers() {
        answered.clear();
    }

    /** Servers that started but sent nothing for {@code millis}. */
    public synchronized List<String> silentServers(long millis) {
        long now = clock.getAsLong();
        return servers.stream().filter(server -> heardAt.containsKey(server) && now - heardAt.get(server) >= millis)
                .toList();
    }

    /** Ends the run because its load is no longer what was asked for. */
    public synchronized void fail(String reason) {
        if (problem.isEmpty()) {
            problem = reason;
        }
        phases.end();
    }

    /** Ends the run as planned: servers finishing from now on is not a problem. */
    public synchronized void end() {
        stopping = true;
        phases.end();
    }

    /** @return why the run ended by itself or did not start, or empty */
    public synchronized String problem() {
        return !problem.isEmpty() || waitingFor.isEmpty() ? problem
                : "These JMeter servers did not start the test: " + String.join(", ", waitingFor) + ".";
    }

    @Override
    public void sampleStarted(SampleEvent event) {
        // Never sent by a server.
    }

    @Override
    public void sampleStopped(SampleEvent event) {
        // Never sent by a server.
    }
}

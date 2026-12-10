package org.qainsights.jmeter.ai.fix;

import java.io.File;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;

import org.apache.jmeter.sampler.DebugSampler;
import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jorphan.collections.HashTree;
import org.apache.jorphan.collections.ListedHashTree;
import org.apache.jmeter.samplers.SampleResult;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunSummary;
import org.qainsights.jmeter.ai.agent.tool.ToolRegistry;
import org.qainsights.jmeter.ai.agent.tool.handlers.UpdateElementPropertyHandler;
import org.qainsights.jmeter.ai.agent.jmeter.ElementIdResolver;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.service.session.TestPlanContext;
import org.qainsights.jmeter.ai.smoke.SmokeRunEvents;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Source;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

class FixLoopTest {
    @Test
    void repairContinuesAfterItsOwnRollbackReplacesTheUnsavedPlanRoot() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(new JMeterTreeModel());
            try (var guiLookup = mockStatic(GuiPackage.class); var listeners = mockStatic(FixListeners.class)) {
                guiLookup.when(GuiPackage::getInstance).thenReturn(gui);
                var original = TestPlanContext.currentForRun();
                var expected = new AtomicReference<>(original);
                var restores = new AtomicInteger();
                var backups = spy(noOpBackups());
                doAnswer(invocation -> {
                    when(gui.getTreeModel()).thenReturn(new JMeterTreeModel());
                    assertNotEquals(original.key(), TestPlanContext.currentForRun().key());
                    restores.incrementAndGet();
                    return null;
                }).when(backups).restore(any(File.class));
                var samplerCount = new AtomicInteger(1);
                var rounds = new AtomicInteger();
                var loop = new FixLoop(timeout -> summary(1, 1), backups, () -> census(samplerCount.get()),
                        ignored -> {
                            if (rounds.incrementAndGet() == 1) {
                                samplerCount.set(0);
                            }
                            return null;
                        }, () -> false, () -> expected.get().matchesOpenPlan(),
                        () -> expected.set(TestPlanContext.currentForRun()));

                var result = loop.run(new FixRequest(2, 120, false), null);

                assertEquals(1, restores.get());
                assertEquals(2, rounds.get(), result.reason());
                assertEquals(1, result.guardRollbacks());
                assertNotEquals(FixLoop.PLAN_CHANGED, result.reason());
            }
        });
    }

    @Test
    void switchingPlansDuringARepairRoundBlocksAnEditWithTheSameElementId() {
        var cardPlan = TestPlanContext.fromFilePath("/plans/card.jmx");
        var otherPlan = TestPlanContext.fromFilePath("/plans/other.jmx");
        var openPlan = new AtomicReference<>(cardPlan);
        var root = new JMeterTreeNode(new TestPlan(), null);
        var plan = new JMeterTreeNode(new TestPlan(), null);
        plan.getTestElement().setName("Test Plan");
        root.add(plan);
        var sampler = new JMeterTreeNode(new HTTPSamplerProxy(), null);
        sampler.getTestElement().setName("Request");
        plan.add(sampler);
        var edits = new AtomicInteger();
        var registry = new ToolRegistry();
        registry.register(new UpdateElementPropertyHandler(() -> root, new ElementIdResolver(),
                (node, property, value) -> {
                    assertTrue(SwingUtilities.isEventDispatchThread());
                    edits.incrementAndGet();
                    return true;
                }).tool());
        var guarded = FixTools.guardEdits(registry, () -> cardPlan.equals(openPlan.get()));
        var tool = guarded.get(UpdateElementPropertyHandler.UPDATE_ELEMENT_PROPERTY);
        assertEquals("unsupported_java_client_edit", tool.execute(Map.of("element_id", "Test Plan",
                "property", "TestPlan.user_define_classpath", "value", "/custom.jar")).getErrorCode());
        assertEquals(0, edits.get());
        var arguments = Map.<String, Object>of("element_id", "Test Plan/Request",
                "property", "HTTPSampler.path", "value", "/new");
        var runs = new AtomicInteger();
        var restored = new AtomicReference<File>();
        var loop = new FixLoop(timeout -> {
            runs.incrementAndGet();
            return summary(1, 1);
        }, trackingBackups(new File("round.jmx"), restored), stableCensus(), ignored -> {
            assertTrue(tool.execute(arguments).isSuccess());
            openPlan.set(otherPlan);
            assertEquals("plan_changed", tool.execute(arguments).getErrorCode());
            return null;
        }, () -> false, () -> cardPlan.equals(openPlan.get()), () -> fail("Must not rebase after a user plan switch"));

        FixResult result = loop.run(new FixRequest(1, 120, false), null);

        assertEquals(1, edits.get());
        assertEquals(2, runs.get());
        assertNull(restored.get());
        assertEquals(FixLoop.PLAN_CHANGED, result.reason());
    }

    @Test
    void labelsTheDecisiveCheckFinalEvenWhenAFallbackRanLater() {
        var initial = smokeSummary(1);
        var skippedInitial = smokeSummary(0);
        var decisive = smokeSummary(1);
        var skippedFinal = smokeSummary(0);
        var checks = new ArrayDeque<>(List.of(initial, skippedInitial, decisive, skippedFinal));
        var loop = new FixLoop(timeout -> checks.remove(), noOpBackups(), stableCensus(),
                ignored -> null, () -> false, new FixPrompt(), assertionInstaller(ignored -> List.of()));
        var events = new ArrayList<SmokeRunSnapshot>();

        try (var ignored = SmokeRunEvents.subscribe(events::add)) {
            assertEquals(FixResult.Status.ALREADY_PASSING, loop.run(new FixRequest(1, 120, true), null).status());
        }

        assertTrue(checks.isEmpty());
        assertEquals(List.of(initial.smokeRun(), skippedInitial.smokeRun(), decisive.smokeRun().asFinalFixCheck(),
                skippedFinal.smokeRun()), events);
    }

    private static TestRunSummary smokeSummary(int samples) {
        var run = spy(summary(samples, 0));
        var latency = new SmokeRunSnapshot.Latency(OptionalLong.empty(), OptionalLong.empty(),
                Optional.empty(), false);
        doReturn(new SmokeRunSnapshot(UUID.randomUUID(), TestPlanContext.NONE, Source.FIX_INTERMEDIATE,
                Instant.now(), samples, 1, 1, 0, 0, false, false, latency, List.of(), List.of(), 0,
                List.of(), 0, false)).when(run).smokeRun();
        return run;
    }

    @Test
    void alreadyPassingReturnsWithoutAgentRounds() {
        AtomicInteger rounds = new AtomicInteger();
        FixResult result = loop(List.of(summary(1, 0)), rounds, stableCensus(), () -> false)
                .run(new FixRequest(5, 120), null);
        assertEquals(FixResult.Status.ALREADY_PASSING, result.status());
        assertEquals(0, rounds.get());
    }

    @Test
    void alreadyPassingPlanStillInstallsAndVerifiesAssertions() {
        AtomicInteger assertions = new AtomicInteger();
        AtomicInteger checks = new AtomicInteger();
        FixLoop loop = new FixLoop(timeout -> {
            checks.incrementAndGet();
            return summary(1, 0);
        }, noOpBackups(), stableCensus(), ignored -> null, () -> false, new FixPrompt(),
                assertionInstaller(observations -> {
                    assertions.incrementAndGet();
                    return List.of();
                }));

        FixResult result = loop.run(new FixRequest(1, 120, false), null);

        assertEquals(FixResult.Status.ALREADY_PASSING, result.status());
        assertEquals(1, assertions.get());
        assertEquals(2, checks.get());
    }

    @Test
    void aSoftFailureExposedByVerificationContinuesIntoRepairRounds() throws Exception {
        org.apache.jmeter.protocol.http.sampler.HTTPSampleResult soft =
                new org.apache.jmeter.protocol.http.sampler.HTTPSampleResult();
        soft.setSampleLabel("Request");
        soft.setSuccessful(true);
        soft.setResponseCode("200");
        soft.setContentType("text/html");
        soft.setResponseData("<title>Not Found</title>", "UTF-8");
        AtomicInteger checks = new AtomicInteger();
        AtomicInteger rounds = new AtomicInteger();
        FixLoop loop = new FixLoop(timeout -> switch (checks.getAndIncrement()) {
            case 0 -> summary(1, 0);
            case 1 -> TestRunSummary.of(List.of(soft), false, 0);
            default -> summary(1, 0);
        }, noOpBackups(), stableCensus(), ignored -> {
            rounds.incrementAndGet();
            return null;
        }, () -> false, new FixPrompt(), assertionInstaller(ignored -> List.of()));

        FixResult result = loop.run(new FixRequest(1, 120, false), null);

        assertEquals(FixResult.Status.FIXED, result.status());
        assertEquals(1, rounds.get());
    }

    @Test
    void fixesInTwoRoundsWhenRealRunsPass() {
        AtomicInteger rounds = new AtomicInteger();
        FixResult result = loop(List.of(summary(3, 2), summary(3, 2), summary(3, 1),
                summary(3, 0), summary(3, 0)),
                rounds, stableCensus(), () -> false).run(new FixRequest(5, 120), null);
        assertEquals(FixResult.Status.FIXED, result.status());
        assertEquals(2, result.roundsUsed());
        assertEquals(0, result.afterFailed());
        assertEquals(List.of("Round 1 targeted 2 of 3 failures; 1 of 3 remained.",
                "Round 2 targeted 1 of 3 failures; 0 of 3 remained."), result.roundSummaries());
        assertEquals(2, result.roundDiffs().size());
    }

    @Test
    void passingFirstRoundIsRecordedWithPostRoundSummary() {
        FixResult result = loop(List.of(summary(3, 2), summary(3, 2), summary(3, 0)),
                new AtomicInteger(), stableCensus(), () -> false).run(new FixRequest(5, 120), null);

        assertEquals(FixResult.Status.FIXED, result.status());
        assertEquals(1, result.roundSummaries().size());
        assertTrue(result.roundSummaries().get(0).endsWith("0 of 3 remained."));
        assertEquals(1, result.roundDiffs().size());
    }

    @Test
    void softFailureKeepsRepairLoopRunning() throws Exception {
        org.apache.jmeter.protocol.http.sampler.HTTPSampleResult soft =
                new org.apache.jmeter.protocol.http.sampler.HTTPSampleResult();
        soft.setSampleLabel("Request");
        soft.setSuccessful(true);
        soft.setResponseCode("200");
        soft.setContentType("text/html");
        soft.setResponseData("<html><title>Not Found</title></html>", "UTF-8");
        AtomicInteger runs = new AtomicInteger();
        AtomicInteger rounds = new AtomicInteger();
        FixLoop loop = new FixLoop(timeout -> runs.getAndIncrement() == 0
                ? TestRunSummary.of(List.of(soft), false, 0) : summary(1, 0),
                noOpBackups(), stableCensus(), ignored -> {
                    rounds.incrementAndGet();
                    return null;
                }, () -> false, new FixPrompt(), assertionInstaller(ignored -> List.of()));

        FixResult result = loop.run(new FixRequest(1, 120), null);

        assertEquals(FixResult.Status.FIXED, result.status());
        assertEquals(1, rounds.get());
    }

    @Test
    void partialProgressContinuesThroughRoundLimit() {
        AtomicInteger rounds = new AtomicInteger();
        FixResult result = loop(List.of(summary(6, 6), summary(6, 6), summary(6, 5), summary(6, 4),
                summary(6, 3), summary(6, 2), summary(6, 1)),
                rounds, stableCensus(), () -> false).run(new FixRequest(5, 120), null);
        assertEquals(FixResult.Status.PARTLY_FIXED, result.status());
        assertEquals(5, result.roundsUsed());
        assertEquals(5, result.roundSummaries().size());
        assertEquals(5, result.roundSummaries().stream().distinct().count());
    }

    @Test
    void stopsAfterTwoConsecutiveNonImprovingRounds() {
        AtomicInteger rounds = new AtomicInteger();
        FixResult result = loop(List.of(summary(2, 2), summary(2, 2), summary(2, 2), summary(2, 3)),
                rounds, stableCensus(), () -> false).run(new FixRequest(5, 120), null);
        assertEquals(FixResult.Status.NOT_FIXED, result.status());
        assertEquals(2, result.roundsUsed());
        assertEquals(2, result.roundSummaries().size());
        assertEquals(2, result.roundSummaries().stream().distinct().count());
    }

    @Test
    void guardViolationRestoresRoundAndCountsRollback() {
        AtomicInteger censusCalls = new AtomicInteger();
        PlanCensus before = census(1);
        PlanCensus after = census(0);
        AtomicInteger restores = new AtomicInteger();
        AtomicInteger discards = new AtomicInteger();
        FixLoop.BackupStore backups = new FixLoop.BackupStore() {
            private int count;
            @Override public File backup() { return new File("backup-" + (++count) + ".jmx"); }
            @Override public File roundBackup() { return new File("round-" + (++count) + ".jmx"); }
            @Override public void restore(File file) { restores.incrementAndGet(); }
            @Override public void discard(File file) { discards.incrementAndGet(); }
        };
        FixLoop fixLoop = new FixLoop(timeout -> summary(1, 1), backups,
                () -> censusCalls.incrementAndGet() == 1 ? before : after,
                ignored -> null, () -> false);

        FixResult result = fixLoop.run(new FixRequest(1, 120), null);

        assertEquals(1, result.guardRollbacks());
        assertEquals(1, restores.get());
        assertEquals(1, discards.get());
    }

    @Test
    void cancellationBetweenRunsReturnsCancelled() {
        AtomicInteger checks = new AtomicInteger();
        FixResult result = loop(List.of(summary(2, 1)), new AtomicInteger(), stableCensus(),
                () -> checks.incrementAndGet() >= 2).run(new FixRequest(5, 120), null);
        assertEquals(FixResult.Status.CANCELLED, result.status());
    }

    @Test
    void zeroSamplesReturnsNothingRan() {
        FixResult result = loop(List.of(summary(0, 0)), new AtomicInteger(), stableCensus(), () -> false)
                .run(new FixRequest(5, 120), null);
        assertEquals(FixResult.Status.NOTHING_RAN, result.status());
        assertFalse(result.reason().isBlank());
    }

    @Test
    void firstCheckTimedOutWithNoFailuresIsNotPassing() {
        FixResult result = loop(List.of(summary(2, 0, true)), new AtomicInteger(), stableCensus(), () -> false)
                .run(new FixRequest(5, 17), null);

        assertEquals(FixResult.Status.NOT_FIXED, result.status());
        assertEquals(0, result.afterFailed());
        assertEquals(2, result.afterTotal());
        assertEquals("The check run timed out after 17 s before every request ran. "
                + "Raise jmeter.ai.fix.timeout.seconds.", result.reason());
    }

    @Test
    void firstCheckTimeoutKeepsPartialFailures() {
        FixResult result = loop(List.of(summary(3, 1, true)), new AtomicInteger(), stableCensus(), () -> false)
                .run(new FixRequest(5, 19), null);

        assertEquals(FixResult.Status.NOT_FIXED, result.status());
        assertEquals(1, result.afterFailed());
        assertEquals(1, result.remainingFailures().size());
        assertTrue(result.reason().contains("timed out after 19 s"));
    }

    @Test
    void timedOutPostRoundCheckIsNotProgress() {
        FixResult result = loop(List.of(summary(3, 3), summary(3, 3), summary(2, 1, true)),
                new AtomicInteger(), stableCensus(), () -> false).run(new FixRequest(1, 120), null);

        assertEquals(FixResult.Status.NOT_FIXED, result.status());
        assertEquals(3, result.afterFailed());
        assertEquals(3, result.afterTotal());
    }

    @Test
    void zeroSamplePostRoundCheckIsNotProgress() {
        FixResult result = loop(List.of(summary(3, 3), summary(3, 3), summary(0, 0)),
                new AtomicInteger(), stableCensus(), () -> false).run(new FixRequest(1, 120), null);

        assertEquals(FixResult.Status.NOT_FIXED, result.status());
        assertEquals(3, result.afterFailed());
        assertEquals(3, result.afterTotal());
    }

    @Test
    void zeroSampleAfterProgressComparesWithLastCheckThatHadSamples() {
        FixResult result = loop(List.of(summary(3, 3), summary(3, 3), summary(3, 1), summary(0, 0)),
                new AtomicInteger(), stableCensus(), () -> false).run(new FixRequest(2, 120), null);

        assertEquals(FixResult.Status.PARTLY_FIXED, result.status());
        assertEquals(1, result.afterFailed());
        assertEquals(3, result.afterTotal());
    }

    @Test
    void failingPageAssertionIsRemovedAndReportedInsteadOfBlockingRepair() {
        Deque<TestRunSummary> runs = new ArrayDeque<>(List.of(
                summary(2, 1), summary(2, 1), summary(2, 0), summary(2, 1), summary(2, 0)));
        AtomicInteger rounds = new AtomicInteger();
        AtomicInteger assertionCalls = new AtomicInteger();
        AtomicInteger removed = new AtomicInteger();
        FixLoop fixLoop = new FixLoop(timeout -> runs.removeFirst(), noOpBackups(), stableCensus(),
                ignored -> {
                    rounds.incrementAndGet();
                    return null;
                }, () -> false, new FixPrompt(), new FixLoop.AssertionInstaller() {
                    @Override
                    public List<String> addMissing(List<TestRunSummary.Observation> observations) {
                        return assertionCalls.getAndIncrement() == 1 ? List.of("Request 0") : List.of();
                    }

                    @Override
                    public void removeAdded(java.util.Collection<String> labels) {
                        removed.addAndGet(labels.size());
                    }
                });

        FixResult result = fixLoop.run(new FixRequest(3, 120), null);

        assertEquals(FixResult.Status.FIXED, result.status());
        assertEquals(1, rounds.get());
        assertEquals(2, assertionCalls.get());
        assertEquals(1, removed.get());
        assertEquals(0, result.afterFailed());
        assertEquals(List.of("Skipped page check for Request 0: the page changes between runs."),
                result.skippedPageChecks());
    }

    @Test
    void repairsMultiUserFailuresAndRequiresBothChecksToPass() {
        AtomicInteger rounds = new AtomicInteger();
        FixLoop loop = multiUserLoop(List.of(summary(2, 0), summary(2, 0), summary(2, 0), summary(2, 0)),
                List.of(summary(4, 2), summary(4, 2), summary(4, 0), summary(4, 0)),
                rounds, new AtomicInteger());

        FixResult result = loop.run(new FixRequest(3, 120, true), null);

        assertEquals(FixResult.Status.FIXED, result.status());
        assertEquals(1, rounds.get());
        assertEquals(2, result.concurrencyBeforeFailed());
        assertEquals(0, result.concurrencyAfterFailed());
        assertEquals(1, result.roundSummaries().size());
        assertTrue(result.roundSummaries().get(0).endsWith("0 of 4 remained."));
    }

    @Test
    void stagnantMultiUserFailuresReturnPartlyFixed() {
        AtomicInteger rounds = new AtomicInteger();
        FixLoop loop = multiUserLoop(List.of(summary(2, 0), summary(2, 0), summary(2, 0), summary(2, 0)),
                List.of(summary(4, 2), summary(4, 2), summary(4, 2), summary(4, 2)),
                rounds, new AtomicInteger());

        FixResult result = loop.run(new FixRequest(5, 120, true), null);

        assertEquals(FixResult.Status.PARTLY_FIXED, result.status());
        assertEquals(FixLoop.CONCURRENCY_PARTIAL_REASON, result.reason());
        assertEquals(2, rounds.get());
        assertEquals(2, result.afterFailed());
    }

    @Test
    void multiUserRepairThatRegressesSingleUserIsRolledBack() {
        AtomicInteger rounds = new AtomicInteger();
        AtomicInteger restores = new AtomicInteger();
        FixLoop loop = multiUserLoop(List.of(summary(2, 0), summary(2, 0), summary(2, 1)),
                List.of(summary(4, 2), summary(4, 2)), rounds, restores);

        FixResult result = loop.run(new FixRequest(1, 120, true), null);

        assertEquals(FixResult.Status.PARTLY_FIXED, result.status());
        assertEquals(1, result.guardRollbacks());
        assertEquals(1, restores.get());
    }

    @Test
    void disablingConcurrencyCheckPreservesSingleUserBehavior() {
        AtomicInteger multiRuns = new AtomicInteger();
        FixLoop.SingleIterationRunner runner = new FixLoop.SingleIterationRunner() {
            @Override public TestRunSummary run(long timeout) { return summary(1, 0); }
            @Override public TestRunSummary runIterations(long timeout, int threads, int loops) {
                multiRuns.incrementAndGet();
                return summary(4, 4);
            }
        };
        FixLoop loop = new FixLoop(runner, noOpBackups(), stableCensus(), ignored -> null, () -> false);

        FixResult result = loop.run(new FixRequest(1, 120, false), null);

        assertEquals(FixResult.Status.ALREADY_PASSING, result.status());
        assertEquals(0, multiRuns.get());
    }

    @Test
    void timedOutMultiUserCheckKeepsTheSingleUserPass() {
        AtomicInteger rounds = new AtomicInteger();
        FixLoop loop = multiUserLoop(List.of(summary(2, 0), summary(2, 0)),
                List.of(summary(4, 0, true), summary(4, 0, true)), rounds, new AtomicInteger());

        FixResult result = loop.run(new FixRequest(1, 120, true), null);

        assertEquals(FixResult.Status.ALREADY_PASSING, result.status());
        assertEquals(0, rounds.get());
        assertEquals(2, result.afterTotal());
        assertTrue(result.concurrencyReason().contains("did not finish within 120 s"));
        assertFalse(result.concurrencyReason().contains("sent no requests"));
    }

    @Test
    void multiUserCheckWithoutSamplesKeepsTheSingleUserPass() {
        AtomicInteger rounds = new AtomicInteger();
        FixLoop loop = multiUserLoop(List.of(summary(2, 0), summary(2, 0)),
                List.of(summary(0, 0), summary(0, 0)), rounds, new AtomicInteger());

        FixResult result = loop.run(new FixRequest(1, 120, true), null);

        assertEquals(FixResult.Status.ALREADY_PASSING, result.status());
        assertEquals(0, rounds.get());
        assertEquals(2, result.afterTotal());
        assertEquals("The multi-user check sent no requests. The single-user result is shown.",
                result.concurrencyReason());
    }

    @Test
    void requestClampsRoundAndTimeoutLimits() {
        FixRequest request = new FixRequest(99, 1);
        assertEquals(10, request.maxRounds());
        assertEquals(10, request.timeoutSeconds());
    }

    @Test
    void literalPasswordHintsNameSamplerAndNeverExposeValues() {
        HTTPSamplerProxy literal = samplerWithArgument("Login", "password", "literal-secret");
        HTTPSamplerProxy variable = samplerWithArgument("Profile", "pwd", "${userPassword}");
        HashTree tree = new ListedHashTree();
        HashTree plan = tree.add(new TestPlan("Test Plan"));
        plan.add(literal);
        plan.add(variable);

        List<String> hints = FixLoop.literalPasswordHints(tree);

        assertEquals(1, hints.size());
        assertTrue(hints.get(0).contains("Login"));
        assertFalse(hints.get(0).contains("literal-secret"));
        assertFalse(hints.get(0).contains("Profile"));
    }

    @Test
    void literalPasswordHintsMatchWholeNamePartsOnly() {
        HashTree nonSensitiveTree = new ListedHashTree();
        HashTree nonSensitivePlan = nonSensitiveTree.add(new TestPlan("Test Plan"));
        for (String name : List.of("passenger_name", "bypass", "compass")) {
            nonSensitivePlan.add(samplerWithArgument(name, name, "literal"));
        }
        assertTrue(FixLoop.literalPasswordHints(nonSensitiveTree).isEmpty());

        HashTree sensitiveTree = new ListedHashTree();
        HashTree sensitivePlan = sensitiveTree.add(new TestPlan("Test Plan"));
        for (String name : List.of("password", "user_pass", "pwd")) {
            sensitivePlan.add(samplerWithArgument(name, name, "literal"));
        }
        assertEquals(3, FixLoop.literalPasswordHints(sensitiveTree).size());
    }

    @Test
    void undoabilityFollowsOnlyTheOverallPlanDiff() {
        PlanDiff changed = PlanDiff.between(Map.of(), Map.of("Listener",
                new PlanDiff.ElementSnapshot("Listener", Map.of())));
        FixResult alreadyPassing = new FixResult(FixResult.Status.ALREADY_PASSING, 0, 1, 0, 1,
                0, 0, null, List.of(), List.of(), "", changed, List.of());
        FixResult noChanges = new FixResult(FixResult.Status.NOTHING_RAN, 0, 0, 0, 0,
                0, 0, null, List.of(), List.of(), "", PlanDiff.between(Map.of(), Map.of()), List.of());

        assertTrue(alreadyPassing.hasUndoableChanges());
        assertFalse(noChanges.hasUndoableChanges());
    }

    @Test
    void firstCheckFailureReturnsNothingRanWithReason() {
        FixLoop fixLoop = new FixLoop(timeout -> {
            throw new org.qainsights.jmeter.ai.agent.jmeter.TestPlanRunner.TestExecutionException(
                    "engine unavailable");
        }, noOpBackups(), stableCensus(), ignored -> null, () -> false);

        FixResult result = fixLoop.run(new FixRequest(1, 120), null);

        assertEquals(FixResult.Status.NOTHING_RAN, result.status());
        assertTrue(result.reason().contains("engine unavailable"));
    }

    @Test
    void missingJDBCPoolStopsBeforeAnyRepair() {
        var tree = new org.apache.jorphan.collections.ListedHashTree();
        var jdbc = new org.apache.jmeter.protocol.jdbc.sampler.JDBCSampler();
        jdbc.setName("Query");
        jdbc.setProperty("dataSource", "missing");
        tree.add(new org.apache.jmeter.testelement.TestPlan("Plan")).add(jdbc);
        var runner = new org.qainsights.jmeter.ai.agent.jmeter.TestPlanRunner();
        FixLoop fixLoop = new FixLoop(timeout -> runner.runSubtree(tree, timeout, 1, 1),
                noOpBackups(), stableCensus(), ignored -> fail("No repair should be attempted"), () -> false);

        FixResult result = fixLoop.run(new FixRequest(1, 120), null);

        assertEquals(FixResult.Status.NOTHING_RAN, result.status());
        assertTrue(result.reason().contains("Plan / Query: No enabled JDBC Connection Configuration"));
        assertEquals("missing", jdbc.getPropertyAsString("dataSource"));
    }

    @Test
    void providerFailureRestoresRoundAndReturnsReason() {
        AtomicInteger restores = new AtomicInteger();
        AtomicInteger discards = new AtomicInteger();
        FixLoop.BackupStore backups = new FixLoop.BackupStore() {
            private int count;
            @Override public File backup() { return new File("backup-" + (++count) + ".jmx"); }
            @Override public File roundBackup() { return new File("round-" + (++count) + ".jmx"); }
            @Override public void restore(File file) { restores.incrementAndGet(); }
            @Override public void discard(File file) { discards.incrementAndGet(); }
        };
        FixLoop fixLoop = new FixLoop(timeout -> summary(2, 1), backups, stableCensus(),
                ignored -> { throw new IllegalStateException("provider unavailable"); }, () -> false);

        FixResult result = fixLoop.run(new FixRequest(1, 120), null);

        assertEquals(FixResult.Status.NOT_FIXED, result.status());
        assertTrue(result.reason().contains("provider unavailable"));
        assertEquals(1, restores.get());
        assertEquals(1, discards.get());
    }

    @Test
    void checkFailureAfterRoundRestoresAndReturnsReason() {
        AtomicInteger runs = new AtomicInteger();
        AtomicInteger restores = new AtomicInteger();
        AtomicInteger discards = new AtomicInteger();
        FixLoop.BackupStore backups = new FixLoop.BackupStore() {
            private int count;
            @Override public File backup() { return new File("backup-" + (++count) + ".jmx"); }
            @Override public File roundBackup() { return new File("round-" + (++count) + ".jmx"); }
            @Override public void restore(File file) { restores.incrementAndGet(); }
            @Override public void discard(File file) { discards.incrementAndGet(); }
        };
        FixLoop fixLoop = new FixLoop(timeout -> {
            if (runs.incrementAndGet() <= 2) {
                return summary(2, 1);
            }
            throw new org.qainsights.jmeter.ai.agent.jmeter.TestPlanRunner.TestExecutionException(
                    "engine failed");
        }, backups, stableCensus(), ignored -> null, () -> false);

        FixResult result = fixLoop.run(new FixRequest(1, 120), null);

        assertEquals(FixResult.Status.NOT_FIXED, result.status());
        assertTrue(result.reason().contains("engine failed"));
        assertEquals(1, restores.get());
        assertEquals(1, discards.get());
    }

    @Test
    void interruptionDuringRoundRestoresAndReturnsCancelled() throws Exception {
        CountDownLatch enteredRound = new CountDownLatch(1);
        AtomicBoolean cancelled = new AtomicBoolean();
        AtomicInteger restores = new AtomicInteger();
        AtomicInteger discards = new AtomicInteger();
        AtomicReference<FixResult> result = new AtomicReference<>();
        AtomicBoolean interruptRestored = new AtomicBoolean();
        FixLoop.BackupStore backups = new FixLoop.BackupStore() {
            private int count;
            @Override public File backup() { return new File("backup-" + (++count) + ".jmx"); }
            @Override public File roundBackup() { return new File("round-" + (++count) + ".jmx"); }
            @Override public void restore(File file) { restores.incrementAndGet(); }
            @Override public void discard(File file) { discards.incrementAndGet(); }
        };
        FixLoop fixLoop = new FixLoop(timeout -> summary(2, 1), backups, stableCensus(), ignored -> {
            enteredRound.countDown();
            try {
                new CountDownLatch(1).await();
                return null;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }, cancelled::get);
        Thread worker = new Thread(() -> {
            result.set(fixLoop.run(new FixRequest(1, 120), null));
            interruptRestored.set(Thread.currentThread().isInterrupted());
        });

        worker.start();
        assertTrue(enteredRound.await(2, TimeUnit.SECONDS));
        cancelled.set(true);
        worker.interrupt();
        worker.join(2000);

        assertFalse(worker.isAlive());
        assertEquals(FixResult.Status.CANCELLED, result.get().status());
        assertTrue(interruptRestored.get());
        assertEquals(1, restores.get());
        assertEquals(1, discards.get());
        assertEquals(1, result.get().roundSummaries().size());
    }

    @Test
    void checkedInterruptionDuringCancelledRoundRestoresBackup() {
        AtomicBoolean cancelled = new AtomicBoolean();
        AtomicReference<File> restored = new AtomicReference<>();
        File roundBackup = new File("round-backup.jmx");
        FixLoop fixLoop = new FixLoop(timeout -> summary(1, 1), trackingBackups(roundBackup, restored),
                stableCensus(), ignored -> {
                    cancelled.set(true);
                    sneakyThrow(new InterruptedException("sleep interrupted"));
                    return null;
                }, cancelled::get, new FixPrompt(), assertionInstaller(ignored -> List.of()));

        FixResult result = assertDoesNotThrow(() -> fixLoop.run(new FixRequest(1, 120), null));

        assertEquals(FixResult.Status.CANCELLED, result.status());
        assertEquals(roundBackup, restored.get());
        assertEquals(1, result.roundSummaries().size());
    }

    @Test
    void checkedInterruptionWithoutCancellationReturnsCancelledAndRestoresBackup() {
        AtomicReference<File> restored = new AtomicReference<>();
        File roundBackup = new File("round-backup.jmx");
        FixLoop fixLoop = new FixLoop(timeout -> summary(1, 1), trackingBackups(roundBackup, restored),
                stableCensus(), ignored -> {
                    sneakyThrow(new InterruptedException("sleep interrupted"));
                    return null;
                }, () -> false, new FixPrompt(), assertionInstaller(ignored -> List.of()));

        FixResult result = assertDoesNotThrow(() -> fixLoop.run(new FixRequest(1, 120), null));

        assertEquals(FixResult.Status.CANCELLED, result.status());
        assertEquals(roundBackup, restored.get());
        assertEquals(1, result.roundSummaries().size());
    }

    private static FixLoop loop(List<TestRunSummary> runs, AtomicInteger rounds,
                                java.util.function.Supplier<PlanCensus> census, java.util.function.BooleanSupplier cancel) {
        Deque<TestRunSummary> pending = new ArrayDeque<>(runs);
        AtomicReference<TestRunSummary> last = new AtomicReference<>(runs.get(0));
        return new FixLoop(timeout -> {
            if (!pending.isEmpty()) {
                last.set(pending.removeFirst());
            }
            return last.get();
        }, new FixLoop.BackupStore() {
            private int backups;
            @Override public File backup() { return new File("backup-" + (++backups) + ".jmx"); }
            @Override public File roundBackup() { return new File("round-" + (++backups) + ".jmx"); }
            @Override public void restore(File file) { }
            @Override public void discard(File file) { }
        }, census, message -> { rounds.incrementAndGet(); return null; }, cancel);
    }

    private static java.util.function.Supplier<PlanCensus> stableCensus() {
        return () -> census(1);
    }

    private static FixLoop.BackupStore noOpBackups() {
        return new FixLoop.BackupStore() {
            private int count;
            @Override public File backup() { return new File("backup-" + (++count) + ".jmx"); }
            @Override public File roundBackup() { return new File("round-" + (++count) + ".jmx"); }
            @Override public void restore(File file) { }
            @Override public void discard(File file) { }
        };
    }

    private static FixLoop.BackupStore trackingBackups(File roundBackup, AtomicReference<File> restored) {
        return new FixLoop.BackupStore() {
            private int count;
            @Override public File backup() { return new File("backup-" + (++count) + ".jmx"); }
            @Override public File roundBackup() { return roundBackup; }
            @Override public void restore(File file) { restored.set(file); }
            @Override public void discard(File file) { }
        };
    }

    @SuppressWarnings("unchecked")
    private static <E extends Throwable> void sneakyThrow(Throwable throwable) throws E {
        throw (E) throwable;
    }

    private static FixLoop multiUserLoop(List<TestRunSummary> singles, List<TestRunSummary> multis,
                                         AtomicInteger rounds, AtomicInteger restores) {
        Deque<TestRunSummary> singleRuns = new ArrayDeque<>(singles);
        Deque<TestRunSummary> multiRuns = new ArrayDeque<>(multis);
        AtomicReference<TestRunSummary> lastSingle = new AtomicReference<>(singles.get(0));
        AtomicReference<TestRunSummary> lastMulti = new AtomicReference<>(multis.get(0));
        FixLoop.SingleIterationRunner runner = new FixLoop.SingleIterationRunner() {
            @Override public TestRunSummary run(long timeout) {
                if (!singleRuns.isEmpty()) {
                    lastSingle.set(singleRuns.removeFirst());
                }
                return lastSingle.get();
            }
            @Override public TestRunSummary runIterations(long timeout, int threads, int loops) {
                if (!multiRuns.isEmpty()) {
                    lastMulti.set(multiRuns.removeFirst());
                }
                return lastMulti.get();
            }
        };
        FixLoop.BackupStore backups = new FixLoop.BackupStore() {
            private int count;
            @Override public File backup() { return new File("backup-" + (++count) + ".jmx"); }
            @Override public File roundBackup() { return new File("round-" + (++count) + ".jmx"); }
            @Override public void restore(File file) { restores.incrementAndGet(); }
            @Override public void discard(File file) { }
        };
        return new FixLoop(runner, backups, stableCensus(), ignored -> {
            rounds.incrementAndGet();
            return null;
        }, () -> false, new FixPrompt(), assertionInstaller(ignored -> List.of()));
    }

    private static PlanCensus census(int requests) {
        TestPlan plan = new TestPlan("Test Plan");
        HashTree tree = new ListedHashTree();
        HashTree planTree = tree.add(plan);
        if (requests > 0) {
            planTree.add(new DebugSampler());
        }
        return PlanCensus.capture(tree);
    }

    private static TestRunSummary summary(int total, int failed) {
        return summary(total, failed, false);
    }

    private static TestRunSummary summary(int total, int failed, boolean timedOut) {
        java.util.ArrayList<SampleResult> samples = new java.util.ArrayList<>();
        for (int i = 0; i < total; i++) {
            SampleResult result = new SampleResult();
            result.setSampleLabel("Request " + i);
            result.setSuccessful(i >= failed);
            if (i < failed) {
                result.setResponseCode("500");
                result.setResponseMessage("Failure");
            }
            samples.add(result);
        }
        return TestRunSummary.of(samples, timedOut, 1);
    }

    private static HTTPSamplerProxy samplerWithArgument(String samplerName, String argumentName, String value) {
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setName(samplerName);
        Arguments arguments = new Arguments();
        arguments.addArgument(argumentName, value);
        sampler.setArguments(arguments);
        return sampler;
    }

    private static FixLoop.AssertionInstaller assertionInstaller(
            java.util.function.Function<List<TestRunSummary.Observation>, List<String>> adder) {
        return new FixLoop.AssertionInstaller() {
            @Override
            public List<String> addMissing(List<TestRunSummary.Observation> observations) {
                return adder.apply(observations);
            }

            @Override
            public void removeAdded(java.util.Collection<String> samplerLabels) {
            }
        };
    }
}

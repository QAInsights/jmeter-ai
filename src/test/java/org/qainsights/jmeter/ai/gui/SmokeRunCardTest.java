package org.qainsights.jmeter.ai.gui;

import com.github.weisj.darklaf.LafManager;
import com.github.weisj.darklaf.theme.DarculaTheme;
import com.github.weisj.darklaf.theme.IntelliJTheme;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import org.apache.jmeter.assertions.ResponseAssertion;
import org.apache.jmeter.samplers.SampleEvent;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jorphan.collections.ListedHashTree;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.fix.FixResult;
import org.qainsights.jmeter.ai.gui.ds.DsCard;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsPill;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.sla.SlaParser;
import org.qainsights.jmeter.ai.service.session.TestPlanContext;
import org.qainsights.jmeter.ai.smoke.SmokeRunProbe;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Latency;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.FailingRequest;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Percentiles;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Sampler;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Source;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Transaction;

import static org.junit.jupiter.api.Assertions.*;

class SmokeRunCardTest {
    private static final Font FONT = new Font(Font.DIALOG, Font.PLAIN, 13);
    static final TestPlanContext PLAN = new TestPlanContext("plan", "Checkout");

    @Test
    void partialRunWithZeroErrorsDoesNotPassWhenStopped() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var run = example(PLAN, false, true);
            String text = text(card(run));
            assertTrue(text.contains("Stopped\nJMeter error rate:"));
            assertFalse(text.contains("Passed"));
        });
    }

    @Test
    void failuresLeadWithSeparateRatesAndAssertionDetails() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Locale previous = Locale.getDefault(Locale.Category.FORMAT);
            try {
                Locale.setDefault(Locale.Category.FORMAT, Locale.US);
                var card = card(example(PLAN, true));
                String text = text(card);
                assertEquals(DsCard.Variant.SUBTLE, card.variant());
                var pills = Arrays.stream(card.body().getComponents()).filter(DsPill.class::isInstance)
                        .map(DsPill.class::cast).toList();
                assertEquals(List.of(DsPill.Tone.ERROR, DsPill.Tone.NEUTRAL),
                        pills.stream().map(DsPill::tone).toList());
                assertTrue(text.startsWith("Smoke run · 2 users · 120 samples"));
                assertTrue(text.contains("Make it pass\nIntermediate"));
                assertTrue(text.contains("JMeter error rate: 5.00% (6/120)"));
                assertTrue(text.contains("\nFailed\n"));
                assertTrue(text.contains("Feather Wand soft failures: 2"));
                assertTrue(text.contains("Response 503 · Expected status 200 from the checkout service."));
                assertTrue(text.indexOf("Top failing samplers") < text.indexOf("Sampler response times"));
                assertTrue(text.contains("p50 74 ms · p95 262 ms · p99 481 ms"));
                assertTrue(text.contains("Median 118 ms · Max 510 ms"));
            } finally {
                Locale.setDefault(Locale.Category.FORMAT, previous);
            }
        });
    }

    @Test
    void allPassOmitsSoftFailuresAndUnavailablePercentiles() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String text = text(card(example(PLAN, false)));
            assertTrue(text.contains("Passed\nJMeter error rate:"));
            assertTrue(text.contains("Smoke check only. Not load test results."));
            assertFalse(text.contains("Top failing samplers"));
            assertFalse(text.contains("soft failures"));
            assertFalse(text.contains("p95"));
        });
    }

    @Test
    void transactionsShowSeparateOutcomeTimingAndFailingRequest() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String text = text(card(example(PLAN, true, false, transactions())));
            assertTrue(text.contains("Transactions"));
            assertTrue(text.contains("Checkout journey · Failed (1/2 failed)"));
            assertTrue(text.contains("Median 214 ms · Max 641 ms"));
            assertTrue(text.contains("Failing request: Submit checkout · Response 503 · Expected status 200"));
            assertTrue(text.contains("Sign-in journey · Passed (0/2 failed)"));
        });
    }

    @Test
    void failedTransactionFailsRunWithoutChangingRequestErrorRate() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var transaction = new Transaction("Checkout SLA", 1, 1, latency(214, 214), Optional.empty());
            String text = text(card(example(PLAN, false, false, List.of(transaction))));
            assertTrue(text.contains("Failed\nJMeter error rate:"));
            assertTrue(text.contains("(0/80)"));
            assertTrue(text.contains("Checkout SLA · Failed"));
        });
    }

    @Test
    void narrowCardWrapsTitleAndKeepsCheckPhaseVisibleAfterResize() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var intermediate = example(PLAN, true);
            for (var run : List.of(intermediate, intermediate.asFinalFixCheck())) {
                var card = card(run);
                var title = (JTextArea) card.body().getComponent(0);
                render(card);
                int titleHeight = title.getHeight();
                render(card, 160, 2);
                assertTrue(title.getHeight() > titleHeight);
                assertTrue(title.getText().endsWith("2 users · 120 samples"));
                assertTextFits(card);
                var phase = Arrays.stream(card.body().getComponents()).filter(DsPill.class::isInstance)
                        .map(DsPill.class::cast).skip(1).findFirst().orElseThrow();
                assertEquals(run == intermediate ? "Intermediate" : "Final", phase.getText());
                assertTrue(phase.getWidth() >= phase.getPreferredSize().width);
            }
        });
    }

    @Test
    void explainUsesSnapshotMetadataWithoutRequestOrResponseContent() {
        var probe = SmokeRunProbe.attach(new ListedHashTree(new TestPlan()), PLAN, Source.MANUAL);
        var sample = new SampleResult();
        sample.setSampleLabel("Checkout API");
        sample.setResponseCode("503");
        sample.setSuccessful(false);
        sample.setSamplerData("private request body");
        sample.setResponseData("private response body", "UTF-8");
        sample.setRequestHeaders("X-Request: private request header");
        sample.setResponseHeaders("X-Response: private response header");
        probe.sampleOccurred(new SampleEvent(sample, "Users"));

        String prompt = SmokeRunActions.explainPrompt(probe.snapshot(false));
        assertTrue(prompt.contains("Failing sampler: Checkout API"));
        assertTrue(prompt.contains("Response code: 503"));
        assertFalse(prompt.contains("private"));
    }

    @Test
    void explainExcludesTheReceivedValueFromAResponseEqualsAssertion() {
        var probe = SmokeRunProbe.attach(new ListedHashTree(new TestPlan()), PLAN, Source.MANUAL);
        var sample = new SampleResult();
        sample.setSampleLabel("Customer lookup");
        sample.setResponseCode("200");
        sample.setResponseData("person@example.test", "UTF-8");
        var assertion = new ResponseAssertion();
        assertion.setTestFieldResponseData();
        assertion.setToEqualsType();
        assertion.addTestString("expected response");
        var result = assertion.getResult(sample);
        assertTrue(result.isFailure());
        assertTrue(result.getFailureMessage().contains("person@example.test"));
        sample.addAssertionResult(result);
        sample.setSuccessful(false);
        probe.sampleOccurred(new SampleEvent(sample, "Users"));

        String prompt = SmokeRunActions.explainPrompt(probe.snapshot(false));
        assertTrue(prompt.contains("Failing sampler: Customer lookup"));
        assertTrue(prompt.contains("Assertion message: Test failed: text expected to equal"));
        assertFalse(prompt.contains("person@example.test"));
        assertFalse(prompt.contains("expected response"));
    }

    @Test
    void actionsReflectOutcomeAndDraftAReviewablePerSampleLimit() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var intermediate = example(PLAN, true);
            assertEquals(List.of("Suggest SLAs"), actionNames(card(example(PLAN, false))));
            assertEquals(List.of("Explain", "Suggest SLAs"), actionNames(card(intermediate)));
            assertEquals(List.of("Explain", "Fix failures", "Suggest SLAs"),
                    actionNames(card(intermediate.asFinalFixCheck())));
            var draft = new AtomicReference<String>();
            var card = new SmokeRunCard(intermediate, FONT, () -> fail("Explain invoked"),
                    () -> fail("Fix invoked"), draft::set);
            action(card, "Suggest SLAs").doClick(0);
            assertTrue(draft.get().contains("A Duration Assertion checks each sample, not p95."));
            var spec = SlaParser.parse(draft.get());
            assertEquals(510, spec.maxMillis());
            assertEquals("", spec.statistic());
            assertTrue(spec.unrecognized().isEmpty());
        });
    }

    @Test
    void paintsMedianAndMaxAtSharedScaleInBothThemes() throws Exception {
        Path screenshots = Optional.ofNullable(System.getProperty("smoke.card.screenshots")).map(Path::of).orElse(null);
        if (screenshots != null) {
            Files.createDirectories(screenshots);
        }
        SwingUtilities.invokeAndWait(() -> {
            var previousLaf = UIManager.getLookAndFeel();
            var previousTheme = LafManager.getTheme();
            Object previousPanelBackground = UIManager.put("Panel.background", null);
            try {
                for (boolean dark : new boolean[]{true, false}) {
                    LafManager.install(dark ? new DarculaTheme() : new IntelliJTheme());
                    assertEquals(dark, ThemeColors.isDark());
                    String theme = dark ? "darcula-" : "light-";
                    for (String variant : List.of("all-pass", "failures", "transactions")) {
                        var snapshot = example(PLAN, !variant.equals("all-pass"), false,
                                variant.equals("transactions") ? transactions() : List.of());
                        SmokeRunCard card = card(variant.equals("failures") ? snapshot.asFinalFixCheck() : snapshot);
                        var image = render(card);
                        assertTextFits(card);
                        Component strip = Arrays.stream(card.body().getComponents())
                                .filter(JPanel.class::isInstance).findFirst().orElseThrow();
                        var origin = SwingUtilities.convertPoint(strip, 0, strip.getHeight() / 2, card);
                        int y = origin.y;
                        int x = origin.x;
                        assertEquals(ThemeColors.accent().getRGB(), image.getRGB(x + 10, y));
                        assertNotEquals(image.getRGB(x + 10, y), image.getRGB(x + strip.getWidth() / 2, y));
                        if (screenshots != null) {
                            ImageIO.write(image, "png", screenshots.resolve(theme + variant + ".png").toFile());
                            if (variant.equals("transactions")) {
                                ImageIO.write(render(card, 160, 2), "png",
                                        screenshots.resolve(theme + "narrow-transactions.png").toFile());
                                var finalCard = card(snapshot.asFinalFixCheck());
                                ImageIO.write(render(finalCard, 160, 2), "png",
                                        screenshots.resolve(theme + "narrow-final-transactions.png").toFile());
                            }
                        }
                        card.setSize(160, 1);
                        assertTrue(card.getPreferredSize().height > image.getHeight());
                    }
                    if (screenshots != null) {
                        var result = new FixResult(FixResult.Status.FIXED, 1, 3, 0, 3,
                                1, 0, null, List.of(), List.of(), "");
                        var fix = new FixResultCard(result, () -> true, () -> { }, () -> { });
                        fix.applyFont(FONT);
                        ImageIO.write(render(fix), "png", screenshots.resolve(theme + "fix-result.png").toFile());
                    }
                }
            } catch (Exception e) {
                throw new AssertionError(e);
            } finally {
                LafManager.setTheme(previousTheme);
                if (!(previousLaf instanceof com.github.weisj.darklaf.DarkLaf)) {
                    assertDoesNotThrow(() -> UIManager.setLookAndFeel(previousLaf));
                }
                UIManager.put("Panel.background", previousPanelBackground);
            }
        });
    }

    private static BufferedImage render(JPanel card) {
        return render(card, 420, 1);
    }

    private static void assertTextFits(SmokeRunCard card) {
        for (Component child : card.body().getComponents()) {
            if (child instanceof JTextArea area) {
                assertDoesNotThrow(() -> assertTrue(area.modelToView2D(area.getDocument().getLength()).getMaxY()
                        <= area.getHeight() - area.getInsets().bottom, area.getText()));
            }
        }
    }

    private static BufferedImage render(JPanel card, int width, int scale) {
        card.setSize(width, 1);
        int height = card.getPreferredSize().height;
        card.setSize(width, height);
        layout(card);
        var image = new BufferedImage(width * scale, height * scale, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        try {
            graphics.scale(scale, scale);
            graphics.setColor(ThemeColors.surface());
            graphics.fillRect(0, 0, width, height);
            card.printAll(graphics);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static void layout(Container container) {
        container.doLayout();
        for (Component child : container.getComponents()) {
            if (child instanceof Container nested) {
                layout(nested);
            }
        }
    }

    private static String text(SmokeRunCard card) {
        return Arrays.stream(card.body().getComponents())
                .map(child -> child instanceof JTextArea area ? area.getText()
                        : child instanceof JLabel label ? label.getText() : "")
                .filter(label -> !label.isEmpty())
                .collect(java.util.stream.Collectors.joining("\n"));
    }

    private static SmokeRunCard card(SmokeRunSnapshot run) {
        return new SmokeRunCard(run, FONT, () -> { }, () -> { }, draft -> { });
    }

    static DsButton action(SmokeRunCard card, String name) {
        return actions(card).filter(button -> button.getText().equals(name)).findFirst().orElseThrow();
    }

    private static List<String> actionNames(SmokeRunCard card) {
        return actions(card).map(DsButton::getText).toList();
    }

    private static java.util.stream.Stream<DsButton> actions(SmokeRunCard card) {
        return Arrays.stream(card.body().getComponents()).filter(JPanel.class::isInstance).map(JPanel.class::cast)
                .flatMap(panel -> Arrays.stream(panel.getComponents())).filter(DsButton.class::isInstance)
                .map(DsButton.class::cast);
    }

    static SmokeRunSnapshot example(TestPlanContext plan, boolean failures) {
        return example(plan, failures, false);
    }

    static SmokeRunSnapshot exampleWithTransactions(TestPlanContext plan) {
        return example(plan, true, false, transactions());
    }

    private static SmokeRunSnapshot example(TestPlanContext plan, boolean failures, boolean stopped) {
        return example(plan, failures, stopped, List.of());
    }

    private static SmokeRunSnapshot example(TestPlanContext plan, boolean failures, boolean stopped,
                                            List<Transaction> transactions) {
        Sampler auth = new Sampler("Sign in", 40, 0, 0, latency(42, 96), "", "");
        Sampler cart = new Sampler("Load cart", 40, 0, 0, latency(74, 262), "", "");
        Sampler checkout = new Sampler("Submit checkout", 40, 6, 2, latency(118, 510),
                "503", "Expected status 200 from the checkout service.");
        return new SmokeRunSnapshot(UUID.randomUUID(), plan, failures ? Source.FIX_INTERMEDIATE : Source.MANUAL,
                Instant.EPOCH, failures ? 120 : 80, 2, 2, failures ? 6 : 0, failures ? 2 : 0, false, stopped,
                new Latency(OptionalLong.of(74), OptionalLong.of(failures ? 510 : 262),
                        failures ? Optional.of(new Percentiles(74, 262, 481)) : Optional.empty(), false),
                failures ? List.of(auth, cart, checkout) : List.of(auth, cart),
                failures ? List.of(checkout) : List.of(), 0, transactions, 0,
                transactions.stream().anyMatch(transaction -> transaction.failed() > 0));
    }

    private static List<Transaction> transactions() {
        return List.of(new Transaction("Checkout journey", 2, 1, latency(214, 641),
                        Optional.of(new FailingRequest("Submit checkout", "503", "Expected status 200"))),
                new Transaction("Sign-in journey", 2, 0, latency(52, 111), Optional.empty()));
    }

    private static Latency latency(long median, long max) {
        return new Latency(OptionalLong.of(median), OptionalLong.of(max), Optional.empty(), false);
    }
}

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
import javax.imageio.ImageIO;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.service.session.TestPlanContext;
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
            String text = text(new SmokeRunCard(run, FONT));
            assertTrue(text.contains("Stopped · JMeter error rate:"));
            assertFalse(text.contains("Passed"));
        });
    }

    @Test
    void failuresLeadWithSeparateRatesAndAssertionDetails() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Locale previous = Locale.getDefault(Locale.Category.FORMAT);
            try {
                Locale.setDefault(Locale.Category.FORMAT, Locale.US);
                String text = text(new SmokeRunCard(example(PLAN, true), FONT));
                assertTrue(text.startsWith("Smoke run · 2 users · 120 samples"));
                assertTrue(text.contains("Make it pass · Intermediate check"));
                assertTrue(text.contains("Failed · JMeter error rate: 5.00% (6/120)"));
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
            String text = text(new SmokeRunCard(example(PLAN, false), FONT));
            assertTrue(text.contains("Passed · JMeter error rate:"));
            assertTrue(text.contains("Smoke check only. Not load test results."));
            assertFalse(text.contains("Top failing samplers"));
            assertFalse(text.contains("soft failures"));
            assertFalse(text.contains("p95"));
        });
    }

    @Test
    void transactionsShowSeparateOutcomeTimingAndFailingRequest() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String text = text(new SmokeRunCard(example(PLAN, true, false, transactions()), FONT));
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
            String text = text(new SmokeRunCard(example(PLAN, false, false, List.of(transaction)), FONT));
            assertTrue(text.contains("Failed · JMeter error rate:"));
            assertTrue(text.contains("(0/80)"));
            assertTrue(text.contains("Checkout SLA · Failed"));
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
                    for (String variant : List.of("all-pass", "failures", "transactions")) {
                        SmokeRunCard card = new SmokeRunCard(example(PLAN, !variant.equals("all-pass"), false,
                                variant.equals("transactions") ? transactions() : List.of()), FONT);
                        int width = 420;
                        card.setSize(width, 1);
                        int height = card.getPreferredSize().height;
                        card.setSize(width, height);
                        card.doLayout();
                        for (Component child : card.getComponents()) {
                            if (child instanceof JTextArea area) {
                                assertTrue(area.modelToView2D(area.getDocument().getLength()).getMaxY()
                                        <= area.getHeight() - area.getInsets().bottom, area.getText());
                            }
                        }
                        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
                        var graphics = image.createGraphics();
                        try {
                            card.printAll(graphics);
                        } finally {
                            graphics.dispose();
                        }
                        Component strip = Arrays.stream(card.getComponents())
                                .filter(javax.swing.JPanel.class::isInstance).findFirst().orElseThrow();
                        int y = strip.getY() + strip.getHeight() / 2;
                        int x = strip.getX();
                        assertEquals(ThemeColors.accent().getRGB(), image.getRGB(x + 10, y));
                        assertNotEquals(image.getRGB(x + 10, y), image.getRGB(x + strip.getWidth() / 2, y));
                        if (screenshots != null) {
                            ImageIO.write(image, "png", screenshots.resolve((dark ? "darcula-" : "light-")
                                    + variant + ".png").toFile());
                        }
                        card.setSize(160, 1);
                        assertTrue(card.getPreferredSize().height > height);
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

    private static String text(Container card) {
        return Arrays.stream(card.getComponents()).filter(JTextArea.class::isInstance)
                .map(JTextArea.class::cast).map(JTextArea::getText)
                .collect(java.util.stream.Collectors.joining("\n"));
    }

    static SmokeRunSnapshot example(TestPlanContext plan, boolean failures) {
        return example(plan, failures, false);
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

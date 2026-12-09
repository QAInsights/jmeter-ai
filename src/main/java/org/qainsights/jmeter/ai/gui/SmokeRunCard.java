package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.text.View;
import org.qainsights.jmeter.ai.gui.ds.DsCard;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsPill;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Sampler;

final class SmokeRunCard extends DsCard {
    private enum Style { HEADING, BODY, CAPTION }

    private final SmokeRunSnapshot run;
    private final List<CardText> text = new ArrayList<>();
    private final List<DsPill> pills = new ArrayList<>();
    private final List<DsButton> buttons = new ArrayList<>();
    private Font baseFont;
    private int measuredWidth;

    SmokeRunCard(SmokeRunSnapshot run, Font font, Runnable explain, Runnable fix, Consumer<String> suggestSla) {
        super(Variant.SUBTLE);
        this.run = run;
        setBodyLayout(new BoxLayout(body(), BoxLayout.Y_AXIS));

        line("Smoke run · " + count(run.usersStarted(), "user") + " · " + count(run.samples(), "sample"),
                Style.HEADING);
        gap(UiTokens.SPACE_2);
        pill(outcome(), outcomeTone()).withStatusDot(true);
        if (run.source() == SmokeRunSnapshot.Source.FIX_INTERMEDIATE
                || run.source() == SmokeRunSnapshot.Source.FIX_FINAL) {
            gap(UiTokens.SPACE_1);
            line("Make it pass", Style.CAPTION);
            pill(run.source() == SmokeRunSnapshot.Source.FIX_INTERMEDIATE ? "Intermediate" : "Final",
                    DsPill.Tone.NEUTRAL);
        }
        gap(UiTokens.SPACE_2);
        NumberFormat rate = NumberFormat.getPercentInstance();
        rate.setMaximumFractionDigits(2);
        rate.setMinimumFractionDigits(2);
        String errorRate = run.jmeterErrors() > 0 && run.errorRate() < 0.0001
                ? "< " + rate.format(0.0001) : rate.format(run.errorRate());
        line("JMeter error rate: " + (run.samples() == 0 ? "—" : errorRate)
                + " (" + run.jmeterErrors() + "/" + run.samples() + ")", Style.BODY);
        if (run.softFailures() > 0) {
            line("Feather Wand soft failures: " + run.softFailures(), Style.BODY);
        }
        if (!run.topFailures().isEmpty()) {
            gap(UiTokens.SPACE_2);
            line("Top failing samplers", Style.HEADING);
            for (Sampler sampler : run.topFailures()) {
                gap(UiTokens.SPACE_1);
                line(sampler.label() + " · " + count(sampler.failures(), "failure"), Style.BODY);
                String code = sampler.responseCode();
                String assertion = sampler.firstAssertionMessage();
                if (!code.isBlank() || !assertion.isBlank()) {
                    line((code.isBlank() ? "" : "Response " + code)
                            + (!code.isBlank() && !assertion.isBlank() ? " · " : "") + assertion, Style.CAPTION);
                }
            }
        }
        run.latency().percentiles().ifPresent(p -> {
            gap(UiTokens.SPACE_2);
            line("Overall: p50 " + p.p50Millis() + " ms · p95 " + p.p95Millis()
                    + " ms · p99 " + p.p99Millis() + " ms"
                    + (run.latency().estimated() ? " (estimated)" : ""), Style.BODY);
        });
        if (!run.samplers().isEmpty()) {
            gap(UiTokens.SPACE_3);
            line("Sampler response times", Style.HEADING);
            line("Median and max on a shared scale", Style.CAPTION);
            long scale = run.samplers().stream().mapToLong(s -> s.latency().maxMillis().orElse(0)).max().orElse(0);
            for (Sampler sampler : run.samplers()) {
                gap(UiTokens.SPACE_1);
                line(sampler.label(), Style.BODY);
                var latency = sampler.latency();
                line(latencyText(latency), Style.CAPTION);
                if (latency.maxMillis().isPresent()) {
                    body().add(new ResponseTimeStrip(latency.medianMillis().orElse(0),
                            latency.maxMillis().getAsLong(), scale));
                }
            }
        }
        if (run.untrackedSamplerSamples() > 0) {
            gap(UiTokens.SPACE_1);
            line(count(run.untrackedSamplerSamples(), "sample") + " not shown in sampler breakdown.", Style.CAPTION);
        }
        if (!run.transactions().isEmpty()) {
            gap(UiTokens.SPACE_3);
            line("Transactions", Style.HEADING);
            for (var transaction : run.transactions()) {
                gap(UiTokens.SPACE_1);
                String status = transaction.failed() == 0 ? "Passed" : "Failed";
                line(transaction.label() + " · " + status + " (" + transaction.failed() + "/"
                        + transaction.samples() + " failed)", Style.BODY);
                line(latencyText(transaction.latency()), Style.CAPTION);
                transaction.failingRequest().ifPresent(failure -> line("Failing request: " + failure.label()
                        + (failure.responseCode().isBlank() ? "" : " · Response " + failure.responseCode())
                        + (failure.firstAssertionMessage().isBlank() ? "" : " · " + failure.firstAssertionMessage()),
                        Style.CAPTION));
            }
        }
        if (run.untrackedTransactionSamples() > 0) {
            gap(UiTokens.SPACE_1);
            line(count(run.untrackedTransactionSamples(), "transaction sample") + " not shown.", Style.CAPTION);
        }
        gap(UiTokens.SPACE_2);
        line("Smoke check only. Not load test results.", Style.CAPTION);
        addActions(explain, fix, suggestSla);
        applyFont(font);
        applyTheme();
    }

    private void addActions(Runnable explain, Runnable fix, Consumer<String> suggestSla) {
        if (failed()) {
            button("Explain", explain);
            if (run.source() != SmokeRunSnapshot.Source.FIX_INTERMEDIATE) {
                button("Fix failures", fix);
            }
        }
        String draft = SmokeRunActions.slaDraft(run);
        if (!draft.isEmpty()) {
            button("Suggest SLAs", () -> suggestSla.accept(draft));
        }
        if (buttons.isEmpty()) {
            return;
        }
        WrapLayout layout = new WrapLayout();
        JPanel actions = new JPanel(layout) {
            @Override
            public Dimension getPreferredSize() {
                return new Dimension(0, layout.preferredLayoutSizeForWidth(this, contentWidth()).height);
            }

            @Override
            public Dimension getMaximumSize() {
                return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
            }
        };
        actions.setOpaque(false);
        actions.setAlignmentX(Component.LEFT_ALIGNMENT);
        buttons.forEach(actions::add);
        gap(UiTokens.SPACE_2);
        body().add(actions);
    }

    private void button(String text, Runnable action) {
        DsButton button = new DsButton(text, DsButton.Kind.OUTLINED).compact();
        button.addActionListener(event -> action.run());
        buttons.add(button);
    }

    String planKey() {
        return run.plan().key();
    }

    private String outcome() {
        if (run.timedOut()) return "Timed out";
        if (run.stopped()) return "Stopped";
        if (failed()) return "Failed";
        return run.samples() == 0 ? "No samples" : "Passed";
    }

    private boolean failed() {
        return run.jmeterErrors() > 0 || run.softFailures() > 0 || run.hasTransactionFailures();
    }

    private DsPill.Tone outcomeTone() {
        if (run.timedOut() || run.stopped()) return DsPill.Tone.WARNING;
        if (failed()) return DsPill.Tone.ERROR;
        return run.samples() == 0 ? DsPill.Tone.WARNING : DsPill.Tone.SUCCESS;
    }

    private static String count(long value, String singular) {
        return value + " " + singular + (value == 1 ? "" : "s");
    }

    private static String millis(OptionalLong value) {
        return value.isPresent() ? value.getAsLong() + " ms" : "—";
    }

    private static String latencyText(SmokeRunSnapshot.Latency latency) {
        return "Median " + (latency.estimated() ? "≈" : "") + millis(latency.medianMillis())
                + " · Max " + millis(latency.maxMillis());
    }

    private void gap(int height) {
        body().add(Box.createVerticalStrut(height));
    }

    private DsPill pill(String label, DsPill.Tone tone) {
        DsPill pill = new DsPill(label, tone);
        pill.setAlignmentX(Component.LEFT_ALIGNMENT);
        pills.add(pill);
        body().add(pill);
        return pill;
    }

    private void line(String content, Style style) {
        CardText line = new CardText(content, style);
        text.add(line);
        body().add(line);
    }

    void applyFont(Font font) {
        baseFont = font;
        for (DsPill pill : pills) {
            pill.setFont(UiTokens.caption(font));
        }
        for (DsButton button : buttons) {
            button.setFont(UiTokens.caption(font));
        }
        for (CardText line : text) {
            line.setFont(switch (line.style) {
                case HEADING -> UiTokens.label(font);
                case BODY -> UiTokens.body(font);
                case CAPTION -> UiTokens.caption(font);
            });
        }
        revalidate();
    }

    void applyTheme() {
        refreshTheme();
        for (DsPill pill : pills) {
            pill.setTone(pill.tone());
        }
        applyFont(baseFont);
        for (CardText line : text) {
            line.setForeground(line.style == Style.CAPTION ? ThemeColors.secondaryText(ThemeColors.surface())
                    : ThemeColors.foreground());
        }
        repaint();
    }

    private int contentWidth() {
        int width = getWidth() > 0 ? getWidth() : UiTokens.WELCOME_DEFAULT_WIDTH;
        if (getParent() != null && getParent().getWidth() > 0) {
            var parentInsets = getParent().getInsets();
            width = getParent().getWidth() - parentInsets.left - parentInsets.right;
        }
        var insets = getInsets();
        return Math.max(1, width - insets.left - insets.right);
    }

    @Override
    public Dimension getPreferredSize() {
        int width = contentWidth();
        if (width != measuredWidth) {
            measuredWidth = width;
            body().invalidate();
        }
        int height = getInsets().top + getInsets().bottom;
        for (Component child : body().getComponents()) {
            height += child.getPreferredSize().height;
        }
        return new Dimension(0, height);
    }

    @Override
    public Dimension getMaximumSize() {
        return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
    }

    private final class CardText extends JTextArea {
        private final Style style;

        CardText(String content, Style style) {
            super(content);
            this.style = style;
            setEditable(false);
            setFocusable(false);
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder());
            setMargin(new Insets(0, 0, 0, 0));
            setLineWrap(true);
            setWrapStyleWord(true);
            setAlignmentX(Component.LEFT_ALIGNMENT);
        }

        @Override
        public Dimension getPreferredSize() {
            var view = getUI().getRootView(this);
            var insets = getInsets();
            // Leave room for glyph advances to round differently when Swing paints at HiDPI.
            view.setSize(Math.max(1, contentWidth() - insets.left - insets.right - UiTokens.SPACE_2),
                    Integer.MAX_VALUE);
            return new Dimension(0, (int) Math.ceil(view.getPreferredSpan(View.Y_AXIS)) + insets.top + insets.bottom);
        }

        @Override
        public Dimension getMinimumSize() {
            return getPreferredSize();
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }
    }

    private static final class ResponseTimeStrip extends JPanel {
        private final long median;
        private final long max;
        private final long scale;

        ResponseTimeStrip(long median, long max, long scale) {
            this.median = median;
            this.max = max;
            this.scale = scale;
            setAlignmentX(Component.LEFT_ALIGNMENT);
            setOpaque(false);
            setPreferredSize(new Dimension(0, UiTokens.SPACE_2));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, UiTokens.SPACE_2));
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int thickness = UiTokens.SPACE_1;
                int y = (getHeight() - thickness) / 2;
                g.setColor(ThemeColors.separator());
                g.fillRoundRect(0, y, getWidth(), thickness, thickness, thickness);
                g.setColor(ThemeColors.blend(ThemeColors.accent(), ThemeColors.surface(), 0.45f));
                g.fillRoundRect(0, y, length(max), thickness, thickness, thickness);
                g.setColor(ThemeColors.accent());
                g.fillRoundRect(0, y, length(median), thickness, thickness, thickness);
            } finally {
                g.dispose();
            }
        }

        private int length(long value) {
            return scale == 0 ? 0 : (int) Math.round(getWidth() * (value / (double) scale));
        }
    }
}

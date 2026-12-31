package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JCheckBox;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

import org.qainsights.jmeter.ai.agent.tool.UserQuestionGate.Answer;
import org.qainsights.jmeter.ai.agent.tool.UserQuestionGate.Question;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsCard;
import org.qainsights.jmeter.ai.gui.ds.DsCheckBox;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.gui.ds.DsPill;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

/**
 * Transcript card for the Agent's {@code ask_user} tool: one or more questions with
 * option buttons (single select), checkboxes (multi select) and a free-form text
 * field. Once answered, skipped or stopped it collapses to a read-only summary.
 */
final class QuestionCard extends DsCard {

    private static final String SELECTED_MARK = "\u2713 ";

    private final List<Question> questions;
    private final Consumer<List<Answer>> onAnswer;
    private final List<QuestionRow> rows = new ArrayList<>();
    private final JPanel column = column();
    private final JPanel actions = new JPanel(new WrapLayout(FlowLayout.LEFT, UiTokens.SPACE_1, UiTokens.SPACE_1)) {
        @Override
        public Dimension getPreferredSize() {
            return ((WrapLayout) getLayout()).preferredLayoutSizeForWidth(this, contentWidth());
        }
    };
    private final DsButton skip = new DsButton("Skip", DsButton.Kind.GHOST).compact();
    private final DsButton submit = new DsButton("Submit", DsButton.Kind.PRIMARY).compact();
    private final DsPill status = new DsPill("Waiting for you", DsPill.Tone.ACCENT);
    private final List<WrapText> primaryTexts = new ArrayList<>();
    private final List<WrapText> secondaryTexts = new ArrayList<>();
    private final List<Runnable> settledListeners = new ArrayList<>();
    private Font baseFont;
    private boolean pending = true;

    QuestionCard(List<Question> questions, Consumer<List<Answer>> onAnswer) {
        super(Variant.SUBTLE, questions.size() == 1 ? "Question" : "Questions", null);
        this.questions = List.copyOf(questions);
        this.onAnswer = onAnswer;
        setHeaderTrailing(status);
        body().add(column, BorderLayout.CENTER);
        boolean submitOnPick = questions.size() == 1;
        for (int i = 0; i < this.questions.size(); i++) {
            QuestionRow row = new QuestionRow(this.questions.get(i), submitOnPick);
            rows.add(row);
            if (i > 0) {
                column.add(Box.createVerticalStrut(UiTokens.SPACE_3));
            }
            column.add(row);
        }
        actions.setOpaque(false);
        skip.setToolTipText("Let the Agent continue with its best guess");
        skip.addActionListener(event -> resolve(skipAll(), "Skipped", DsPill.Tone.NEUTRAL,
                TelemetryFeature.ASK_USER_SKIPPED));
        submit.addActionListener(event -> submit());
        actions.add(skip);
        actions.add(submit);
        footer().add(actions, BorderLayout.CENTER);
        updateSubmit();
        applyTheme();
    }

    boolean isPending() {
        return pending;
    }

    void onSettled(Runnable listener) {
        if (listener == null) {
            return;
        }
        if (!pending) {
            listener.run();
        } else {
            settledListeners.add(listener);
        }
    }

    private void notifySettled() {
        if (settledListeners.isEmpty()) {
            return;
        }
        List<Runnable> listeners = List.copyOf(settledListeners);
        settledListeners.clear();
        listeners.forEach(Runnable::run);
    }

    /** Uses text typed in the chat composer as the free-form answer and submits the card. */
    boolean answerWithText(String text) {
        if (!pending || text == null || text.isBlank()) {
            return false;
        }
        QuestionRow target = rows.stream().filter(row -> row.field != null && row.answer().skipped())
                .findFirst().orElse(null);
        if (target == null) {
            return false;
        }
        target.composerText = text.trim();
        submit();
        return true;
    }

    /** The run was stopped while the card was waiting. */
    void stopped() {
        if (pending) {
            collapse(skipAll(), "Stopped", DsPill.Tone.NEUTRAL);
            Telemetry.record(TelemetryFeature.ASK_USER_STOPPED);
            notifySettled();
        }
    }

    /** No transcript is available to show the card; the Agent continues as if skipped. */
    void unavailable() {
        if (pending) {
            pending = false;
            onAnswer.accept(skipAll());
            notifySettled();
        }
    }

    private void submit() {
        if (!pending) {
            return;
        }
        List<Answer> answers = rows.stream().map(QuestionRow::answer).toList();
        boolean allSkipped = answers.stream().allMatch(Answer::skipped);
        if (allSkipped) {
            return;
        }
        resolve(answers, "Answered", DsPill.Tone.SUCCESS, TelemetryFeature.ASK_USER_ANSWERED);
    }

    private void resolve(List<Answer> answers, String label, DsPill.Tone tone, TelemetryFeature feature) {
        if (!pending) {
            return;
        }
        collapse(answers, label, tone);
        Telemetry.record(feature);
        onAnswer.accept(answers);
        notifySettled();
    }

    private void collapse(List<Answer> answers, String label, DsPill.Tone tone) {
        pending = false;
        status.setText(label);
        status.setTone(tone);
        column.removeAll();
        primaryTexts.clear();
        secondaryTexts.clear();
        for (int i = 0; i < questions.size(); i++) {
            if (i > 0) {
                column.add(Box.createVerticalStrut(UiTokens.SPACE_2));
            }
            WrapText question = new WrapText(questions.get(i).question());
            secondaryTexts.add(question);
            column.add(question);
            WrapText answer = new WrapText("Stopped".equals(label) && answers.get(i).skipped()
                    ? "Not answered" : describe(answers.get(i)));
            primaryTexts.add(answer);
            column.add(answer);
        }
        footer().setVisible(false);
        applyTheme();
        resized();
    }

    private static String describe(Answer answer) {
        if (answer.skipped()) {
            return "Skipped";
        }
        String picked = String.join(", ", answer.selected());
        if (picked.isEmpty()) {
            return answer.text();
        }
        return answer.text().isEmpty() ? picked : picked + " (" + answer.text() + ")";
    }

    private List<Answer> skipAll() {
        return questions.stream().map(question -> Answer.skip()).toList();
    }

    private void updateSubmit() {
        submit.setEnabled(pending && rows.stream().anyMatch(row -> !row.answer().skipped()));
    }

    private void resized() {
        revalidate();
        repaint();
        if (getParent() != null) {
            setMaximumSize(new Dimension(Integer.MAX_VALUE, getPreferredSize().height));
            getParent().revalidate();
        }
    }

    void applyFont(Font font) {
        baseFont = font;
        applyTheme();
        revalidate();
    }

    void applyTheme() {
        refreshTheme();
        Font base = baseFont != null ? baseFont : javax.swing.UIManager.getFont("Label.font");
        titleLabel().setFont(UiTokens.button(base));
        for (WrapText text : primaryTexts) {
            text.setFont(UiTokens.body(base));
            text.setForeground(ThemeColors.foreground());
        }
        for (WrapText text : secondaryTexts) {
            text.setFont(UiTokens.caption(base));
            text.setForeground(ThemeColors.secondaryText());
        }
        for (QuestionRow row : rows) {
            row.applyFont(base);
        }
        skip.setFont(UiTokens.body(base));
        submit.setFont(UiTokens.body(base));
        repaint();
    }

    @Override
    public void updateUI() {
        super.updateUI();
        if (rows != null) {
            applyTheme();
        }
    }

    @Override
    public Dimension getMaximumSize() {
        return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
    }

    private int contentWidth() {
        int width = getWidth();
        if (getParent() != null && getParent().getWidth() > 0) {
            var insets = getParent().getInsets();
            width = getParent().getWidth() - insets.left - insets.right;
        }
        if (width <= 0) {
            width = UiTokens.WELCOME_DEFAULT_WIDTH;
        }
        return Math.max(1, width - getInsets().left - getInsets().right - UiTokens.SPACE_3);
    }

    List<DsButton> optionButtons(int question) {
        return List.copyOf(rows.get(question).buttons);
    }

    List<JCheckBox> checkBoxes(int question) {
        return List.copyOf(rows.get(question).checks);
    }

    PlaceholderTextField textField(int question) {
        return rows.get(question).field;
    }

    DsButton submitButton() {
        return submit;
    }

    DsButton skipButton() {
        return skip;
    }

    String statusText() {
        return status.getText();
    }

    /** The collapsed summary lines (question, answer, question, answer, ...); empty while pending. */
    List<String> summaryLines() {
        List<String> lines = new ArrayList<>();
        if (!pending) {
            for (Component child : column.getComponents()) {
                if (child instanceof WrapText text) {
                    lines.add(text.getText());
                }
            }
        }
        return lines;
    }

    private static JPanel column() {
        JPanel panel = new JPanel();
        panel.setOpaque(false);
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        return panel;
    }

    /** Read-only text that wraps to the card's content width. */
    private final class WrapText extends JTextArea {
        WrapText(String text) {
            super(text);
            setEditable(false);
            setFocusable(false);
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder());
            setLineWrap(true);
            setWrapStyleWord(true);
            setAlignmentX(Component.LEFT_ALIGNMENT);
        }

        @Override
        public Dimension getPreferredSize() {
            setSize(contentWidth(), Short.MAX_VALUE);
            return new Dimension(contentWidth(), super.getPreferredSize().height);
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }
    }

    private final class QuestionRow extends JPanel {
        private final Question question;
        private final WrapText text;
        private final List<DsButton> buttons = new ArrayList<>();
        private final List<JCheckBox> checks = new ArrayList<>();
        private final PlaceholderTextField field;
        private int picked = -1;
        /** Answer sent from the chat composer; kept apart from the single-line field so line breaks survive. */
        private String composerText;

        QuestionRow(Question question, boolean submitOnPick) {
            this.question = question;
            setOpaque(false);
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
            setAlignmentX(Component.LEFT_ALIGNMENT);
            text = new WrapText(question.question());
            add(text);
            List<String> options = question.options();
            if (!options.isEmpty() && question.allowMultiple()) {
                for (String option : options) {
                    JCheckBox check = new DsCheckBox();
                    check.putClientProperty("html.disable", Boolean.TRUE);
                    check.setText(option);
                    check.setOpaque(false);
                    check.setAlignmentX(Component.LEFT_ALIGNMENT);
                    check.addActionListener(event -> updateSubmit());
                    checks.add(check);
                    add(Box.createVerticalStrut(UiTokens.SPACE_1));
                    add(check);
                }
            } else if (!options.isEmpty()) {
                JPanel choices = new JPanel(new WrapLayout(FlowLayout.LEFT, UiTokens.SPACE_1, UiTokens.SPACE_1)) {
                    @Override
                    public Dimension getPreferredSize() {
                        return ((WrapLayout) getLayout()).preferredLayoutSizeForWidth(this, contentWidth());
                    }

                    @Override
                    public Dimension getMaximumSize() {
                        return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
                    }
                };
                choices.setOpaque(false);
                choices.setAlignmentX(Component.LEFT_ALIGNMENT);
                for (int i = 0; i < options.size(); i++) {
                    int index = i;
                    DsButton button = new DsButton("", DsButton.Kind.OUTLINED).compact();
                    button.putClientProperty("html.disable", Boolean.TRUE);
                    button.setText(options.get(i));
                    button.addActionListener(event -> pick(index, submitOnPick));
                    buttons.add(button);
                    choices.add(button);
                }
                add(Box.createVerticalStrut(UiTokens.SPACE_1));
                add(choices);
            }
            if (question.allowFreeText()) {
                field = new PlaceholderTextField();
                field.setPlaceholder(options.isEmpty() ? "Type your answer" : "Or type your own answer");
                field.getAccessibleContext().setAccessibleName("Answer: " + question.question());
                field.addActionListener(event -> submit());
                field.getDocument().addDocumentListener(new DocumentListener() {
                    @Override public void insertUpdate(DocumentEvent event) { updateSubmit(); }
                    @Override public void removeUpdate(DocumentEvent event) { updateSubmit(); }
                    @Override public void changedUpdate(DocumentEvent event) { updateSubmit(); }
                });
                DsField shell = new DsField(field) {
                    @Override
                    public Dimension getMaximumSize() {
                        return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
                    }
                };
                shell.setAlignmentX(Component.LEFT_ALIGNMENT);
                add(Box.createVerticalStrut(UiTokens.SPACE_2));
                add(shell);
            } else {
                field = null;
            }
        }

        private void pick(int index, boolean submitNow) {
            picked = picked == index && !submitNow ? -1 : index;
            for (int i = 0; i < buttons.size(); i++) {
                String label = question.options().get(i);
                buttons.get(i).setText(i == picked ? SELECTED_MARK + label : label);
            }
            updateSubmit();
            if (submitNow) {
                submit();
            } else {
                resized();
            }
        }

        Answer answer() {
            List<String> selected = new ArrayList<>();
            if (picked >= 0) {
                selected.add(question.options().get(picked));
            }
            for (int i = 0; i < checks.size(); i++) {
                if (checks.get(i).isSelected()) {
                    selected.add(question.options().get(i));
                }
            }
            return Answer.of(selected, composerText != null ? composerText : field == null ? "" : field.getText());
        }

        void applyFont(Font base) {
            text.setFont(UiTokens.body(base));
            text.setForeground(ThemeColors.foreground());
            for (DsButton button : buttons) {
                button.setFont(UiTokens.body(base));
            }
            for (JCheckBox check : checks) {
                check.setFont(UiTokens.body(base));
                check.setForeground(ThemeColors.foreground());
            }
            if (field != null) {
                field.setFont(UiTokens.body(base));
            }
        }
    }
}

package org.qainsights.jmeter.ai.gui;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import javax.accessibility.AccessibleAction;
import javax.accessibility.AccessibleContext;
import javax.accessibility.AccessibleRole;
import javax.accessibility.AccessibleState;
import javax.accessibility.AccessibleStateSet;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsCard;
import org.qainsights.jmeter.ai.gui.ds.DsDescription;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.gui.ds.DsPill;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiElevation;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.service.firstrun.FirstRunTarget;

/**
 * H3-styled inline 3-step guided first-run card mounted inside {@link WelcomePanel}
 * so new users can build and run their first JMeter plan with Agent Mode in 60 seconds.
 */
final class FirstRunWizardCard extends DsCard {

    enum Step {
        PROVIDER,
        TARGET
    }

    enum ProviderChoice {
        FREE_AGENT,
        CONNECTED_AGENT
    }

    record State(
            Step step,
            boolean providerReady,
            boolean agentCapableProvider,
            String activeProviderLabel,
            boolean starterEnabled,
            boolean starterAgentRunUsed,
            FirstRunTarget demoTarget) {
    }

    private final State state;
    private final Runnable onConnectProvider;
    private final Runnable onSkip;
    private final Consumer<Step> onStepChanged;
    private final BiConsumer<ProviderChoice, FirstRunTarget> onBuildAndRun;

    private Step currentStep;
    private Font baseFont;
    private FirstRunTarget selectedCustomTarget;

    private final DsButton skipButton;
    private final JPanel bodyStack = new JPanel();
    private final JPanel stepperStrip = new JPanel(new WrapLayout(FlowLayout.LEFT, UiTokens.SPACE_1, UiTokens.SPACE_1));
    private final DsPill step1Pill = new DsPill("1 Provider");
    private final DsPill step2Pill = new DsPill("2 Target");
    private final DsPill step3Pill = new DsPill("3 Build & Run");
    private final JPanel stepContainer = new JPanel(new BorderLayout());

    // Step 1 controls
    private SelectableOptionCard freeOptionCard;
    private SelectableOptionCard connectOptionCard;
    private SelectableOptionCard connectedProviderCard;
    private DsButton step1PrimaryButton;
    private DsButton switchProviderButton;
    private JPanel step1ActionsRow;

    // Step 2 controls
    private DsPill modeSummaryPill;
    private DsButton changeModeButton;
    private JPanel modeSummaryRow;
    private SelectableOptionCard demoTargetCard;
    private JLabel urlSectionLabel;
    private JTextField urlTextField;
    private DsField urlField;
    private DsButton clearUrlButton;
    private JTextArea urlFeedbackArea;
    private DsButton backButton;
    private DsButton buildAndRunButton;
    private JPanel step2ActionsRow;

    FirstRunWizardCard(
            State state,
            Font baseFont,
            Runnable onConnectProvider,
            Runnable onSkip,
            Consumer<Step> onStepChanged,
            BiConsumer<ProviderChoice, FirstRunTarget> onBuildAndRun) {
        super(Variant.ELEVATED, "First plan in 60 seconds", null);
        this.state = state;
        this.baseFont = baseFont != null ? baseFont : UIManager.getFont("Label.font");
        this.onConnectProvider = onConnectProvider != null ? onConnectProvider : () -> { };
        this.onSkip = onSkip != null ? onSkip : () -> { };
        this.onStepChanged = onStepChanged != null ? onStepChanged : ignored -> { };
        this.onBuildAndRun = onBuildAndRun != null ? onBuildAndRun : (c, t) -> { };
        this.currentStep = state.step() == null ? Step.PROVIDER : state.step();

        setRadius(UiTokens.RADIUS_MEDIUM);
        titleLabel().putClientProperty("html.disable", Boolean.TRUE);

        skipButton = new DsButton("Skip", DsButton.Kind.GHOST).compact();
        skipButton.getAccessibleContext().setAccessibleName("Skip guided first run");
        skipButton.addActionListener(e -> this.onSkip.run());
        setHeaderTrailing(skipButton);

        bodyStack.setLayout(new BoxLayout(bodyStack, BoxLayout.Y_AXIS));
        bodyStack.setOpaque(false);

        stepperStrip.setOpaque(false);
        stepperStrip.setAlignmentX(Component.LEFT_ALIGNMENT);
        step1Pill.onClick(() -> {
            if (currentStep == Step.TARGET) {
                switchStep(Step.PROVIDER);
            }
        });
        stepperStrip.add(step1Pill);
        stepperStrip.add(step2Pill);
        stepperStrip.add(step3Pill);
        bodyStack.add(stepperStrip);
        bodyStack.add(Box.createVerticalStrut(UiTokens.SPACE_3));

        stepContainer.setOpaque(false);
        stepContainer.setAlignmentX(Component.LEFT_ALIGNMENT);
        buildStep1();
        buildStep2();
        bodyStack.add(stepContainer);

        body().add(bodyStack, BorderLayout.CENTER);
        renderCurrentStep();
        applyFont(this.baseFont);
        applyTheme();
    }

    private void buildStep1() {
        JPanel step1 = new JPanel();
        step1.setOpaque(false);
        step1.setLayout(new BoxLayout(step1, BoxLayout.Y_AXIS));

        if (state.agentCapableProvider()) {
            String providerName = state.activeProviderLabel() == null || state.activeProviderLabel().isBlank()
                    ? "Connected provider" : state.activeProviderLabel();
            connectedProviderCard = new SelectableOptionCard(
                    "Use " + providerName,
                    "Agent Mode",
                    DsPill.Tone.SUCCESS,
                    "Build, assert, and verify a test plan live using Agent Mode.",
                    true,
                    true,
                    () -> switchStep(Step.TARGET));

            switchProviderButton = new DsButton("Switch provider…", DsButton.Kind.OUTLINED).compact();
            switchProviderButton.addActionListener(e -> onConnectProvider.run());
            step1PrimaryButton = new DsButton("Continue", DsButton.Kind.PRIMARY).compact();
            step1PrimaryButton.addActionListener(e -> switchStep(Step.TARGET));

            step1ActionsRow = new JPanel(new WrapLayout(FlowLayout.RIGHT, UiTokens.SPACE_2, UiTokens.SPACE_1));
            step1ActionsRow.setOpaque(false);
            step1ActionsRow.setAlignmentX(Component.LEFT_ALIGNMENT);
            step1ActionsRow.add(switchProviderButton);
            step1ActionsRow.add(step1PrimaryButton);

            step1.add(connectedProviderCard);
            step1.add(Box.createVerticalStrut(UiTokens.SPACE_3));
            step1.add(step1ActionsRow);
        } else {
            boolean freeAvailable = state.starterEnabled() && !state.starterAgentRunUsed();
            String freeDesc;
            String freeBadge;
            DsPill.Tone freeTone;
            if (freeAvailable) {
                freeBadge = "No API key";
                freeTone = DsPill.Tone.ACCENT;
                freeDesc = "Watch real Agent Mode build, assert, and run one test plan using your separate 10-turn Guided First Run allowance, without spending your 25 monthly free chat messages.";
            } else if (!state.starterEnabled()) {
                freeBadge = "Disabled";
                freeTone = DsPill.Tone.NEUTRAL;
                freeDesc = "Free mode is disabled in settings. Connect a provider to use Agent Mode.";
            } else {
                freeBadge = "Used";
                freeTone = DsPill.Tone.NEUTRAL;
                freeDesc = "Your 1 free Agent run has been used. Connect a provider for unlimited Agent Mode.";
            }

            freeOptionCard = new SelectableOptionCard(
                    "Start Free (1 Agent run included)",
                    freeBadge,
                    freeTone,
                    freeDesc,
                    freeAvailable,
                    freeAvailable,
                    () -> {
                        if (freeAvailable) {
                            switchStep(Step.TARGET);
                        }
                    });

            connectOptionCard = new SelectableOptionCard(
                    "Connect a provider",
                    "Agent Mode",
                    DsPill.Tone.NEUTRAL,
                    "Use Claude, OpenAI, Gemini, DeepSeek, Grok, OpenRouter, Meta Muse, or CLI tools.",
                    false,
                    true,
                    onConnectProvider);

            step1PrimaryButton = new DsButton(
                    freeAvailable ? "Continue Free" : "Connect a provider",
                    DsButton.Kind.PRIMARY).compact();
            step1PrimaryButton.addActionListener(e -> {
                if (freeAvailable) {
                    switchStep(Step.TARGET);
                } else {
                    onConnectProvider.run();
                }
            });

            step1ActionsRow = new JPanel(new WrapLayout(FlowLayout.RIGHT, UiTokens.SPACE_2, UiTokens.SPACE_1));
            step1ActionsRow.setOpaque(false);
            step1ActionsRow.setAlignmentX(Component.LEFT_ALIGNMENT);
            step1ActionsRow.add(step1PrimaryButton);

            step1.add(freeOptionCard);
            step1.add(Box.createVerticalStrut(UiTokens.SPACE_2));
            step1.add(connectOptionCard);
            step1.add(Box.createVerticalStrut(UiTokens.SPACE_3));
            step1.add(step1ActionsRow);
        }
        step1Panel = step1;
    }

    private JPanel step1Panel;
    private JPanel step2Panel;

    private void buildStep2() {
        JPanel step2 = new JPanel();
        step2.setOpaque(false);
        step2.setLayout(new BoxLayout(step2, BoxLayout.Y_AXIS));

        modeSummaryRow = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        modeSummaryRow.setOpaque(false);
        modeSummaryRow.setAlignmentX(Component.LEFT_ALIGNMENT);

        String modeLabel = state.agentCapableProvider()
                ? safeProviderLabel() + " · Agent Mode"
                : "Free · 1 Agent run";
        modeSummaryPill = new DsPill(
                modeLabel,
                state.agentCapableProvider() ? DsPill.Tone.SUCCESS : DsPill.Tone.ACCENT)
                .withStatusDot(true);
        modeSummaryPill.putClientProperty("html.disable", Boolean.TRUE);
        changeModeButton = new DsButton("Change", DsButton.Kind.GHOST).compact();
        changeModeButton.addActionListener(e -> switchStep(Step.PROVIDER));

        JPanel pillHolder = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        pillHolder.setOpaque(false);
        pillHolder.add(modeSummaryPill);
        modeSummaryRow.add(pillHolder, BorderLayout.CENTER);
        modeSummaryRow.add(changeModeButton, BorderLayout.EAST);

        FirstRunTarget demo = demoTarget();
        demoTargetCard = new SelectableOptionCard(
                "Demo target (" + demo.host() + ")",
                "Click to run",
                DsPill.Tone.SUCCESS,
                "Click to watch Agent build and test " + demo.displayUrl() + " in seconds.",
                true,
                true,
                () -> {
                    if (urlTextField.getText().isEmpty()) {
                        triggerBuildAndRun();
                    } else {
                        urlTextField.setText("");
                    }
                });

        urlSectionLabel = new JLabel("Or paste any HTTP(S) URL");
        urlSectionLabel.putClientProperty("html.disable", Boolean.TRUE);
        urlSectionLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        urlTextField = new JTextField();
        urlTextField.putClientProperty("html.disable", Boolean.TRUE);
        urlTextField.putClientProperty("JTextField.placeholderText", "https://example.com/api");
        urlTextField.getAccessibleContext().setAccessibleName("Target HTTP or HTTPS URL");

        clearUrlButton = new DsButton("Clear", DsButton.Kind.GHOST).compact();
        clearUrlButton.setVisible(false);
        clearUrlButton.addActionListener(e -> {
            urlTextField.setText("");
            urlTextField.requestFocusInWindow();
        });

        urlField = new DsField(urlTextField, clearUrlButton);
        urlField.setAlignmentX(Component.LEFT_ALIGNMENT);

        urlFeedbackArea = new DsDescription("");
        urlFeedbackArea.setAlignmentX(Component.LEFT_ALIGNMENT);

        urlTextField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                onUrlChanged();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                onUrlChanged();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                onUrlChanged();
            }
        });
        urlTextField.addActionListener(e -> triggerBuildAndRun());

        backButton = new DsButton("Back", DsButton.Kind.OUTLINED).compact();
        backButton.addActionListener(e -> switchStep(Step.PROVIDER));

        buildAndRunButton = new DsButton("Run demo", DsButton.Kind.PRIMARY);
        buildAndRunButton.addActionListener(e -> triggerBuildAndRun());

        step2ActionsRow = new JPanel(new WrapLayout(FlowLayout.RIGHT, UiTokens.SPACE_2, UiTokens.SPACE_1));
        step2ActionsRow.setOpaque(false);
        step2ActionsRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        step2ActionsRow.add(backButton);
        step2ActionsRow.add(buildAndRunButton);

        step2.add(modeSummaryRow);
        step2.add(Box.createVerticalStrut(UiTokens.SPACE_2));
        step2.add(demoTargetCard);
        step2.add(Box.createVerticalStrut(UiTokens.SPACE_3));
        step2.add(urlSectionLabel);
        step2.add(Box.createVerticalStrut(UiTokens.SPACE_1));
        step2.add(urlField);
        step2.add(Box.createVerticalStrut(UiTokens.SPACE_1));
        step2.add(urlFeedbackArea);
        step2.add(Box.createVerticalStrut(UiTokens.SPACE_3));
        step2.add(step2ActionsRow);
        step2Panel = step2;

        onUrlChanged();
    }

    private void onUrlChanged() {
        String raw = urlTextField.getText();
        boolean empty = raw == null || raw.isEmpty();
        boolean blank = raw == null || raw.isBlank();
        demoTargetCard.setAccessibleActionMode(
                empty ? AccessibleRole.PUSH_BUTTON : AccessibleRole.RADIO_BUTTON,
                empty ? "Run demo" : "Select option");
        clearUrlButton.setVisible(!blank);
        buildAndRunButton.setText(blank ? "Run demo" : "Build & Run");
        if (blank) {
            selectedCustomTarget = null;
            demoTargetCard.setSelected(true);
            urlField.setInvalid(false);
            urlFeedbackArea.setForeground(ThemeColors.secondaryText(ThemeColors.elevatedSurface()));
            urlFeedbackArea.setText("Running the demo sends 2 lightweight HTTP GET requests to "
                    + demoTarget().host() + ".");
            buildAndRunButton.setEnabled(true);
        } else {
            demoTargetCard.setSelected(false);
            FirstRunTarget.ValidationResult result = FirstRunTarget.parseCustomUrl(raw);
            if (result.isValid()) {
                selectedCustomTarget = result.target();
                urlField.setInvalid(false);
                urlFeedbackArea.setForeground(ThemeColors.secondaryText(ThemeColors.elevatedSurface()));
                urlFeedbackArea.setText(state.agentCapableProvider()
                        ? "You will confirm sending requests to " + result.target().host() + " before Agent runs."
                        : "Clicking Build & Run will send 2 lightweight HTTP GET requests to "
                                + result.target().host() + ".");
                buildAndRunButton.setEnabled(true);
            } else {
                selectedCustomTarget = null;
                urlField.setInvalid(true);
                urlFeedbackArea.setForeground(ThemeColors.error());
                urlFeedbackArea.setText(result.error());
                buildAndRunButton.setEnabled(false);
            }
        }
        revalidate();
        repaint();
    }

    private void triggerBuildAndRun() {
        if (currentStep != Step.TARGET || !buildAndRunButton.isEnabled()) {
            return;
        }
        FirstRunTarget target = selectedCustomTarget != null ? selectedCustomTarget : demoTarget();
        if (urlTextField.getText() != null && !urlTextField.getText().isBlank() && selectedCustomTarget == null) {
            return;
        }
        ProviderChoice choice = state.agentCapableProvider()
                ? ProviderChoice.CONNECTED_AGENT : ProviderChoice.FREE_AGENT;
        if (choice == ProviderChoice.FREE_AGENT
                && (!state.starterEnabled() || state.starterAgentRunUsed())) {
            onConnectProvider.run();
            return;
        }
        onBuildAndRun.accept(choice, target);
    }

    private void switchStep(Step next) {
        if (next == null || next == currentStep) {
            return;
        }
        if (next == Step.TARGET && !state.agentCapableProvider()
                && (!state.starterEnabled() || state.starterAgentRunUsed())) {
            onConnectProvider.run();
            return;
        }
        currentStep = next;
        renderCurrentStep();
        onStepChanged.accept(next);
        if (next == Step.TARGET && urlTextField != null && urlTextField.isShowing()) {
            urlTextField.requestFocusInWindow();
        }
    }

    private void renderCurrentStep() {
        stepContainer.removeAll();
        if (currentStep == Step.PROVIDER) {
            step1Pill.setTone(DsPill.Tone.ACCENT).withStatusDot(true);
            step1Pill.setCursor(Cursor.getDefaultCursor());
            step1Pill.setToolTipText(null);
            step2Pill.setTone(DsPill.Tone.NEUTRAL).withStatusDot(false);
            step3Pill.setTone(DsPill.Tone.NEUTRAL).withStatusDot(false);
            stepContainer.add(step1Panel, BorderLayout.CENTER);
        } else {
            step1Pill.setTone(DsPill.Tone.SUCCESS).withStatusDot(false);
            step1Pill.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            step1Pill.setToolTipText("Return to step 1");
            step2Pill.setTone(DsPill.Tone.ACCENT).withStatusDot(true);
            step3Pill.setTone(DsPill.Tone.NEUTRAL).withStatusDot(false);
            stepContainer.add(step2Panel, BorderLayout.CENTER);
        }
        revalidate();
        repaint();
    }

    private FirstRunTarget demoTarget() {
        return state.demoTarget() != null ? state.demoTarget() : FirstRunTarget.demoTarget();
    }

    private String safeProviderLabel() {
        return state.activeProviderLabel() == null || state.activeProviderLabel().isBlank()
                ? "Connected" : state.activeProviderLabel();
    }

    Step currentStep() {
        return currentStep;
    }

    State state() {
        return state;
    }

    DsButton skipButton() {
        return skipButton;
    }

    DsButton buildAndRunButton() {
        return buildAndRunButton;
    }

    DsButton step1PrimaryButton() {
        return step1PrimaryButton;
    }

    JTextField urlTextField() {
        return urlTextField;
    }

    DsField urlField() {
        return urlField;
    }

    JTextArea urlFeedbackArea() {
        return urlFeedbackArea;
    }

    String urlFeedbackText() {
        return urlFeedbackArea == null ? "" : urlFeedbackArea.getText();
    }

    @Override
    public Dimension getPreferredSize() {
        if (getParent() != null && getParent().getWidth() > 0) {
            Insets parentInsets = getParent().getInsets();
            int avail = getParent().getWidth() - parentInsets.left - parentInsets.right;
            applyContentWidth(avail);
        }
        return super.getPreferredSize();
    }

    @Override
    public Dimension getMaximumSize() {
        return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
    }

    void updateContentWidth(int totalWidth) {
        applyContentWidth(totalWidth);
        revalidate();
    }

    private void applyContentWidth(int totalWidth) {
        Insets insets = getInsets();
        int innerWidth = Math.max(UiTokens.WELCOME_MIN_WIDTH, totalWidth - insets.left - insets.right);
        updateWrapSize(stepperStrip, innerWidth);
        updateWrapSize(step1ActionsRow, innerWidth);
        updateWrapSize(step2ActionsRow, innerWidth);
        for (SelectableOptionCard card : new SelectableOptionCard[] {
                connectedProviderCard, freeOptionCard, connectOptionCard, demoTargetCard }) {
            if (card != null) {
                card.applyContentWidth(innerWidth);
            }
        }
        if (urlFeedbackArea != null) {
            urlFeedbackArea.setPreferredSize(null);
            urlFeedbackArea.setSize(innerWidth, Short.MAX_VALUE);
            Dimension fbPref = urlFeedbackArea.getPreferredSize();
            urlFeedbackArea.setPreferredSize(new Dimension(innerWidth, fbPref.height));
        }
        ((BoxLayout) bodyStack.getLayout()).invalidateLayout(bodyStack);
    }

    private static void updateWrapSize(JPanel row, int availableWidth) {
        if (row != null && row.getLayout() instanceof WrapLayout layout) {
            Dimension pref = layout.preferredLayoutSizeForWidth(row, availableWidth);
            Dimension min = layout.minimumLayoutSize(row);
            min.height = pref.height;
            row.setPreferredSize(pref);
            row.setMinimumSize(min);
            row.setMaximumSize(new Dimension(Integer.MAX_VALUE, pref.height));
        }
    }

    void applyTheme() {
        refreshTheme();
        if (urlField != null) {
            urlField.refreshTheme();
        }
        if (urlTextField != null) {
            urlTextField.setForeground(ThemeColors.foreground());
            urlTextField.setCaretColor(ThemeColors.foreground());
        }
        if (urlSectionLabel != null) {
            urlSectionLabel.setForeground(ThemeColors.foreground());
        }
        if (urlFeedbackArea != null) {
            urlFeedbackArea.setForeground(urlField != null && urlField.isInvalid()
                    ? ThemeColors.error()
                    : ThemeColors.secondaryText(ThemeColors.elevatedSurface()));
        }
        for (SelectableOptionCard card : new SelectableOptionCard[] {
                connectedProviderCard, freeOptionCard, connectOptionCard, demoTargetCard }) {
            if (card != null) {
                card.applyTheme();
            }
        }
        if (modeSummaryPill != null) {
            modeSummaryPill.updateUI();
        }
        step1Pill.updateUI();
        step2Pill.updateUI();
        step3Pill.updateUI();
        repaint();
    }

    void applyFont(Font font) {
        if (font == null) {
            return;
        }
        this.baseFont = font;
        titleLabel().setFont(UiTokens.heading(font));
        skipButton.setFont(UiTokens.caption(font));
        Font captionFont = UiTokens.caption(font);
        step1Pill.setFont(captionFont);
        step2Pill.setFont(captionFont);
        step3Pill.setFont(captionFont);
        if (modeSummaryPill != null) {
            modeSummaryPill.setFont(captionFont);
        }
        if (changeModeButton != null) {
            changeModeButton.setFont(captionFont);
        }
        if (step1PrimaryButton != null) {
            step1PrimaryButton.setFont(captionFont);
        }
        if (switchProviderButton != null) {
            switchProviderButton.setFont(captionFont);
        }
        if (backButton != null) {
            backButton.setFont(captionFont);
        }
        if (buildAndRunButton != null) {
            buildAndRunButton.setFont(UiTokens.label(font));
        }
        if (urlSectionLabel != null) {
            urlSectionLabel.setFont(UiTokens.label(font));
        }
        if (urlTextField != null) {
            urlTextField.setFont(UiTokens.body(font));
        }
        if (clearUrlButton != null) {
            clearUrlButton.setFont(captionFont);
        }
        if (urlFeedbackArea != null) {
            urlFeedbackArea.setFont(captionFont);
        }
        for (SelectableOptionCard card : new SelectableOptionCard[] {
                connectedProviderCard, freeOptionCard, connectOptionCard, demoTargetCard }) {
            if (card != null) {
                card.applyFont(font);
            }
        }
        revalidate();
        repaint();
    }

    @Override
    public void updateUI() {
        super.updateUI();
        if (step1Pill != null) {
            applyTheme();
        }
    }

    private static final class SelectableOptionCard extends JPanel {
        private final RadioDot radioDot = new RadioDot();
        private final JLabel titleLabel;
        private final DsPill badgePill;
        private final JPanel topRow;
        private final JPanel leftGroup;
        private final JTextArea descriptionArea;
        private final Runnable onActivate;
        private boolean selected;
        private boolean hovered;
        private boolean keyboardFocus;
        private AccessibleRole accessibleRole = AccessibleRole.RADIO_BUTTON;
        private String accessibleActionDescription = "Select option";

        SelectableOptionCard(
                String title,
                String badgeText,
                DsPill.Tone badgeTone,
                String description,
                boolean initialSelected,
                boolean enabled,
                Runnable onActivate) {
            super(new BorderLayout(UiTokens.SPACE_2, UiTokens.SPACE_1));
            this.selected = initialSelected;
            this.onActivate = onActivate != null ? onActivate : () -> { };

            setOpaque(false);
            setAlignmentX(Component.LEFT_ALIGNMENT);
            setEnabled(enabled);
            setFocusable(enabled);
            setCursor(enabled ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : Cursor.getDefaultCursor());
            setBorder(BorderFactory.createEmptyBorder(
                    UiTokens.SPACE_3, UiTokens.SPACE_3, UiTokens.SPACE_3, UiTokens.SPACE_3));

            titleLabel = new JLabel(title);
            titleLabel.putClientProperty("html.disable", Boolean.TRUE);
            badgePill = new DsPill(badgeText, badgeTone);

            topRow = new JPanel(new WrapLayout(FlowLayout.LEFT, UiTokens.SPACE_2, UiTokens.SPACE_1));
            topRow.setOpaque(false);
            leftGroup = new JPanel(new FlowLayout(FlowLayout.LEFT, UiTokens.SPACE_2, 0));
            leftGroup.setOpaque(false);
            leftGroup.add(radioDot);
            leftGroup.add(titleLabel);
            topRow.add(leftGroup);
            if (badgeText != null && !badgeText.isBlank()) {
                topRow.add(badgePill);
            }

            descriptionArea = new DsDescription(description, UiTokens.SPACE_5);

            add(topRow, BorderLayout.NORTH);
            add(descriptionArea, BorderLayout.CENTER);

            getAccessibleContext().setAccessibleName(title);
            getAccessibleContext().setAccessibleDescription(description);

            installMouseHandlers(this);
            addFocusListener(new FocusAdapter() {
                @Override
                public void focusGained(FocusEvent e) {
                    keyboardFocus = e.getCause() == FocusEvent.Cause.TRAVERSAL
                            || e.getCause() == FocusEvent.Cause.TRAVERSAL_FORWARD
                            || e.getCause() == FocusEvent.Cause.TRAVERSAL_BACKWARD;
                    repaint();
                }

                @Override
                public void focusLost(FocusEvent e) {
                    keyboardFocus = false;
                    repaint();
                }
            });
            addKeyListener(new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent e) {
                    if (isEnabled() && (e.getKeyCode() == KeyEvent.VK_ENTER
                            || e.getKeyCode() == KeyEvent.VK_SPACE)) {
                        e.consume();
                        SelectableOptionCard.this.onActivate.run();
                    }
                }
            });

            applyTheme();
        }

        void applyContentWidth(int cardWidth) {
            Insets insets = getInsets();
            int innerWidth = Math.max(80, cardWidth - insets.left - insets.right);
            if (topRow.getLayout() instanceof WrapLayout layout) {
                Dimension topPref = layout.preferredLayoutSizeForWidth(topRow, innerWidth);
                topRow.setPreferredSize(topPref);
            }
            descriptionArea.setPreferredSize(null);
            descriptionArea.setSize(innerWidth, Short.MAX_VALUE);
            Dimension descPref = descriptionArea.getPreferredSize();
            descriptionArea.setPreferredSize(new Dimension(innerWidth, descPref.height));
        }

        void setSelected(boolean selected) {
            if (this.selected != selected) {
                boolean old = this.selected;
                this.selected = selected;
                if (accessibleContext != null) {
                    accessibleContext.firePropertyChange(
                            AccessibleContext.ACCESSIBLE_STATE_PROPERTY,
                            old ? AccessibleState.SELECTED : null,
                            selected ? AccessibleState.SELECTED : null);
                }
                applyTheme();
            }
        }

        void applyFont(Font font) {
            if (font == null) {
                return;
            }
            titleLabel.setFont(UiTokens.label(font));
            badgePill.setFont(UiTokens.caption(font));
            descriptionArea.setFont(UiTokens.caption(font));
            revalidate();
        }

        void applyTheme() {
            Color bg = cardBackground();
            radioDot.selected = selected;
            radioDot.enabled = isEnabled();
            titleLabel.setForeground(isEnabled() ? ThemeColors.foreground() : ThemeColors.secondaryText(bg));
            descriptionArea.setForeground(ThemeColors.secondaryText(bg));
            badgePill.updateUI();
            repaint();
        }

        private Color cardBackground() {
            if (!isEnabled()) {
                return ThemeColors.subtleSurface();
            }
            if (selected) {
                return ThemeColors.selectedBackground();
            }
            if (hovered) {
                return ThemeColors.hoverBackground();
            }
            return ThemeColors.surface();
        }

        private Color cardBorder() {
            if (!isEnabled()) {
                return ThemeColors.separator();
            }
            if (selected) {
                return ThemeColors.accent();
            }
            if (hovered) {
                return ThemeColors.border();
            }
            return ThemeColors.separator();
        }

        private void setHovered(boolean next) {
            if (hovered != next) {
                hovered = next;
                applyTheme();
            }
        }

        private void installMouseHandlers(Component target) {
            MouseAdapter adapter = new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    if (isEnabled()) {
                        setHovered(true);
                    }
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    var pt = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), SelectableOptionCard.this);
                    setHovered(contains(pt));
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    if (isEnabled() && SwingUtilities.isLeftMouseButton(e)) {
                        onActivate.run();
                    }
                }
            };
            target.addMouseListener(adapter);
            if (target instanceof java.awt.Container container) {
                for (Component child : container.getComponents()) {
                    installMouseHandlers(child);
                }
            }
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g2 = (Graphics2D) graphics.create();
            try {
                UiElevation.paintSurface(
                        g2, getWidth(), getHeight(), UiTokens.RADIUS_MEDIUM,
                        cardBackground(), cardBorder());
                if (isFocusOwner() && keyboardFocus && getWidth() > 3 && getHeight() > 3) {
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                    g2.setColor(ThemeColors.focusRing());
                    g2.setStroke(new BasicStroke(1.6f));
                    float arc = Math.min(UiTokens.RADIUS_MEDIUM, Math.min(getWidth(), getHeight()));
                    g2.draw(new RoundRectangle2D.Float(1f, 1f, getWidth() - 2f, getHeight() - 2f, arc, arc));
                }
            } finally {
                g2.dispose();
            }
            super.paintComponent(graphics);
        }

        @Override
        public AccessibleContext getAccessibleContext() {
            if (accessibleContext == null) {
                accessibleContext = new AccessibleOptionCard();
            }
            return accessibleContext;
        }

        void setAccessibleActionMode(AccessibleRole role, String actionDescription) {
            this.accessibleRole = role != null ? role : AccessibleRole.RADIO_BUTTON;
            this.accessibleActionDescription = actionDescription != null ? actionDescription : "Select option";
        }

        private final class AccessibleOptionCard extends AccessibleJPanel implements AccessibleAction {
            @Override
            public AccessibleRole getAccessibleRole() {
                return accessibleRole;
            }

            @Override
            public AccessibleStateSet getAccessibleStateSet() {
                AccessibleStateSet states = super.getAccessibleStateSet();
                if (selected && accessibleRole == AccessibleRole.RADIO_BUTTON) {
                    states.add(AccessibleState.SELECTED);
                    states.add(AccessibleState.CHECKED);
                }
                return states;
            }

            @Override
            public AccessibleAction getAccessibleAction() {
                return this;
            }

            @Override
            public int getAccessibleActionCount() {
                return 1;
            }

            @Override
            public String getAccessibleActionDescription(int i) {
                return i == 0 ? accessibleActionDescription : null;
            }

            @Override
            public boolean doAccessibleAction(int i) {
                if (i == 0 && isEnabled()) {
                    onActivate.run();
                    return true;
                }
                return false;
            }
        }
    }

    private static final class RadioDot extends JComponent {
        boolean selected;
        boolean enabled = true;

        RadioDot() {
            Dimension size = new Dimension(14, 14);
            setPreferredSize(size);
            setMinimumSize(size);
            setMaximumSize(size);
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g2 = (Graphics2D) graphics.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                float d = Math.min(getWidth(), getHeight()) - 2f;
                g2.setColor(selected && enabled ? ThemeColors.accent() : ThemeColors.border());
                g2.setStroke(new BasicStroke(1.4f));
                g2.draw(new java.awt.geom.Ellipse2D.Float(1f, 1f, d, d));
                if (selected) {
                    float inner = 6f;
                    float offset = (getWidth() - inner) / 2f;
                    g2.setColor(enabled ? ThemeColors.accent() : ThemeColors.secondaryText(ThemeColors.subtleSurface()));
                    g2.fill(new java.awt.geom.Ellipse2D.Float(offset, offset, inner, inner));
                }
            } finally {
                g2.dispose();
            }
        }
    }
}

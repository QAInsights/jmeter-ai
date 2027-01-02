package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.accessibility.AccessibleContext;
import javax.accessibility.AccessibleRole;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.SwingConstants;
import javax.swing.KeyStroke;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.Timer;
import javax.swing.JToggleButton;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.border.Border;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import org.qainsights.jmeter.ai.gui.ds.DsCheckBox;
import org.qainsights.jmeter.ai.gui.ds.DsConfirm;
import org.qainsights.jmeter.ai.gui.ds.DsDialog;
import org.qainsights.jmeter.ai.gui.ds.DsMnemonics;
import org.qainsights.jmeter.ai.gui.ds.DsScrollPane;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.apple.AppleFoundationHelper;
import org.qainsights.jmeter.ai.agent.AgentJudgmentConfig;
import org.qainsights.jmeter.ai.agent.AgentRoutingConfig;
import org.qainsights.jmeter.ai.agent.AgentTriageConfig;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.utils.ProviderErrors;
import org.qainsights.jmeter.ai.cli.CliProviderException;
import org.qainsights.jmeter.ai.opencode.OpenCodeAuthStatus;
import org.qainsights.jmeter.ai.service.OllamaEmbeddingClient;
import org.qainsights.jmeter.ai.service.ProviderConnectionTester;
import org.qainsights.jmeter.ai.service.ProviderSetupOption;
import org.qainsights.jmeter.ai.service.ProviderStatus;
import org.qainsights.jmeter.ai.opencode.OpenCodeCliProvider;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.qainsights.jmeter.ai.utils.SafeText;
import org.qainsights.jmeter.ai.utils.UserPropertiesWriter;

final class ProviderSetupDialog extends DsDialog {
    @FunctionalInterface
    interface SaveListener {
        void saved(ProviderSetupOption option, boolean verified);
    }

    interface OpenCodeSetupProbe {
        String detect(String executableOverride);
        String test(String executableOverride);
    }

    private static final String DEFAULT_OLLAMA_HOST = "http://localhost";
    private static final String DEFAULT_OLLAMA_PORT = "11434";
    private static final String DEFAULT_OLLAMA_MODEL = "deepseek-r1:1.5b";
    private static final String SAVED_KEY_PLACEHOLDER =
            "Saved key. Paste a replacement.";

    private final SaveListener onSaved;
    private Runnable onKeyRemoved = () -> { };
    private final ProviderConnectionTester connectionTester;
    private final Path propertiesPath;
    private final Runnable testCompletionCallback;
    private final JPanel contentCard = new JPanel(new BorderLayout());
    private final JPanel providerRows = new JPanel();
    private final JPanel routingRows = new JPanel();
    private JPanel providerNavigation;
    private JScrollPane navigationScrollPane;
    private final JTextArea statusText = createStatusText();
    private JPanel statusPanel;
    private final QuietButton testButton = new QuietButton("Test connection", QuietButton.Kind.OUTLINED);
    private final QuietButton saveButton = new QuietButton("Save and connect", QuietButton.Kind.PRIMARY);
    private final QuietButton closeButton = new QuietButton("Close", QuietButton.Kind.GHOST);
    private final QuietButton copySettingsButton = new QuietButton("Copy settings", QuietButton.Kind.OUTLINED);
    private final List<ProviderRow> rows;
    private final BooleanSupplier appleSupportedPlatform;
    private final Supplier<AppleFoundationHelper.Status> appleStatusSupplier;
    private final OpenCodeSetupProbe openCodeSetupProbe;

    private ProviderSetupOption selectedOption;
    private PlaceholderPasswordField keyField;
    private GatewayEndpointSection gatewaySection;
    private CliSubscriptionSetupPane cliSubscriptionPane;
    private JTextField openCodeExecutableField;
    private JTextArea openCodeDetectionStatus;
    private JLabel openCodeAlreadyEnabledHint;
    private Timer openCodeDetectionTimer;
    private String openCodeDetectedPath;
    private String openCodeLastDetectedOverride;
    private long openCodeRequestGeneration;
    private boolean openCodeDetecting;
    private boolean openCodeDetected;
    private boolean openCodeTestResultCurrent;
    private boolean openCodeTestVerified;
    private JTextField ollamaHostField;
    private JTextField ollamaPortField;
    private JComboBox<String> ollamaModelCombo;
    private String prefilledOllamaModel;
    private boolean resultCurrent;
    private boolean testing;
    private ProviderConnectionTester.Result lastResult;
    private LinkedHashMap<String, String> lastSettings = new LinkedHashMap<>();
    private String smartBackend;
    private boolean routingSelection;
    private boolean lastTriageChoice = true;
    private JCheckBox routingEnabled;
    private JCheckBox triageEnabled;
    private JLabel triageHint;
    private JLabel savedOpenAiKeyHint;
    private final Map<String, PlaceholderPasswordField> smartKeyFields = new LinkedHashMap<>();
    private boolean appleAvailable;
    private boolean appleStatusReady;

    private static SaveListener adapt(Consumer<ProviderSetupOption> consumer) {
        return consumer == null ? (option, verified) -> { } : (option, verified) -> consumer.accept(option);
    }

    static JTextArea createStatusText() {
        JTextArea text = new JTextArea(" ");
        text.setFont(UiTokens.body(UIManager.getFont("Label.font")));
        return text;
    }

    ProviderSetupDialog(Window owner, Consumer<ProviderSetupOption> onSaved, boolean ollamaDetected) {
        this(owner, onSaved, ollamaDetected, null);
    }

    ProviderSetupDialog(Window owner, SaveListener onSaved, boolean ollamaDetected) {
        this(owner, onSaved, ollamaDetected, null);
    }

    ProviderSetupDialog(Window owner, Consumer<ProviderSetupOption> onSaved, boolean ollamaDetected,
            ProviderSetupOption initialOption) {
        this(owner, adapt(onSaved), ollamaDetected, new ProviderConnectionTester(), UserPropertiesWriter.resolve(),
                () -> { }, () -> AppleFoundationHelper.isSupportedPlatform(
                        System.getProperty("os.name", ""), System.getProperty("os.arch", "")),
                AppleFoundationHelper::status, null, initialOption);
    }

    ProviderSetupDialog(Window owner, SaveListener onSaved, boolean ollamaDetected,
            ProviderSetupOption initialOption) {
        this(owner, onSaved, ollamaDetected, new ProviderConnectionTester(), UserPropertiesWriter.resolve(),
                () -> { }, () -> AppleFoundationHelper.isSupportedPlatform(
                        System.getProperty("os.name", ""), System.getProperty("os.arch", "")),
                AppleFoundationHelper::status, null, initialOption);
    }

    ProviderSetupDialog(
            Window owner,
            Consumer<ProviderSetupOption> onSaved,
            boolean ollamaDetected,
            ProviderConnectionTester connectionTester,
            Path propertiesPath) {
        this(owner, onSaved, ollamaDetected, connectionTester, propertiesPath, () -> { });
    }

    ProviderSetupDialog(
            Window owner,
            Consumer<ProviderSetupOption> onSaved,
            boolean ollamaDetected,
            ProviderConnectionTester connectionTester,
            Path propertiesPath,
            Runnable testCompletionCallback) {
        this(owner, onSaved, ollamaDetected, connectionTester, propertiesPath, testCompletionCallback,
                () -> AppleFoundationHelper.isSupportedPlatform(
                        System.getProperty("os.name", ""), System.getProperty("os.arch", "")),
                AppleFoundationHelper::status);
    }

    ProviderSetupDialog(
            Window owner,
            Consumer<ProviderSetupOption> onSaved,
            boolean ollamaDetected,
            ProviderConnectionTester connectionTester,
            Path propertiesPath,
            Runnable testCompletionCallback,
            BooleanSupplier appleSupportedPlatform,
            Supplier<AppleFoundationHelper.Status> appleStatusSupplier) {
        this(owner, onSaved, ollamaDetected, connectionTester, propertiesPath, testCompletionCallback,
                appleSupportedPlatform, appleStatusSupplier, null);
    }

    ProviderSetupDialog(
            Window owner,
            Consumer<ProviderSetupOption> onSaved,
            boolean ollamaDetected,
            ProviderConnectionTester connectionTester,
            Path propertiesPath,
            Runnable testCompletionCallback,
            BooleanSupplier appleSupportedPlatform,
            Supplier<AppleFoundationHelper.Status> appleStatusSupplier,
            OpenCodeSetupProbe openCodeSetupProbe) {
        this(owner, adapt(onSaved), ollamaDetected, connectionTester, propertiesPath, testCompletionCallback,
                appleSupportedPlatform, appleStatusSupplier, openCodeSetupProbe, null);
    }

    private ProviderSetupDialog(
            Window owner,
            SaveListener onSaved,
            boolean ollamaDetected,
            ProviderConnectionTester connectionTester,
            Path propertiesPath,
            Runnable testCompletionCallback,
            BooleanSupplier appleSupportedPlatform,
            Supplier<AppleFoundationHelper.Status> appleStatusSupplier,
            OpenCodeSetupProbe openCodeSetupProbe,
            ProviderSetupOption initialOption) {
        super(owner,
                "Connect a provider",
                "Connect an AI provider or local model for Chat and Agent Mode",
                null,
                true,
                true);
        this.onSaved = onSaved == null ? (option, verified) -> { } : onSaved;
        this.connectionTester = connectionTester;
        this.propertiesPath = propertiesPath;
        this.testCompletionCallback = testCompletionCallback == null ? () -> { } : testCompletionCallback;
        this.appleSupportedPlatform = appleSupportedPlatform == null ? () -> false : appleSupportedPlatform;
        this.appleStatusSupplier = appleStatusSupplier == null ? AppleFoundationHelper::status : appleStatusSupplier;
        this.openCodeSetupProbe = openCodeSetupProbe == null
                ? defaultOpenCodeSetupProbe() : openCodeSetupProbe;
        smartBackend = configuredSmartBackend();
        routingSelection = initialRoutingSelection(
                smartBackend, configuredFlag(AgentRoutingConfig.ROUTING_ENABLED_KEY, false));
        lastTriageChoice = initialTriageChoice(
                smartBackend, configuredFlag(AgentTriageConfig.TRIAGE_ENABLED_KEY, false));
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        JPanel content = new JPanel(new BorderLayout(UiTokens.SPACE_4, UiTokens.SPACE_4));
        content.setOpaque(false);
        content.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_4, UiTokens.SPACE_5, UiTokens.SPACE_4, UiTokens.SPACE_5));
        content.add(buildBody(), BorderLayout.CENTER);
        content.add(buildFooter(), BorderLayout.SOUTH);
        bodyPanel().add(content, BorderLayout.CENTER);
        getRootPane().setDefaultButton(saveButton);

        providerRows.setLayout(new BoxLayout(providerRows, BoxLayout.Y_AXIS));
        routingRows.setLayout(new BoxLayout(routingRows, BoxLayout.Y_AXIS));
        List<ProviderRow> allRows = new java.util.ArrayList<>();
        int rowIndex = 0;
        for (ProviderSetupOption option : navigationProviderOptions(this.appleSupportedPlatform)) {
            int index = rowIndex++;
            ProviderRow row = new ProviderRow(option);
            row.setAlignmentX(Component.LEFT_ALIGNMENT);
            row.setActionHandlers(
                    () -> selectOption(option),
                    () -> focusProviderRow(index - 1),
                    () -> focusProviderRow(index + 1));
            providerRows.add(row);
            providerRows.add(Box.createVerticalStrut(UiTokens.SPACE_2));
            allRows.add(row);
        }
        ProviderRow routingRow = new ProviderRow(ProviderSetupOption.SMART_ROUTING);
        routingRow.setHintText(smartRoutingHint());
        int routingIndex = rowIndex;
        routingRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        routingRow.setActionHandlers(
                () -> selectOption(ProviderSetupOption.SMART_ROUTING),
                () -> focusProviderRow(routingIndex - 1),
                () -> focusProviderRow(routingIndex + 1));
        routingRows.add(routingRow);
        allRows.add(routingRow);
        rows = List.copyOf(allRows);
        Dimension navigationSize = providerNavigation.getPreferredSize();
        providerNavigation.setPreferredSize(new Dimension(
                Math.max(236, navigationSize.width), navigationSize.height));
        Rectangle usableScreen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        int maxNavigationHeight = Math.max(UiTokens.SPACE_4 * 4, usableScreen.height - UiTokens.SPACE_4 * 6);
        int preferredNavigationHeight = Math.min(navigationSize.height, maxNavigationHeight);
        navigationScrollPane.setPreferredSize(new Dimension(
                Math.max(236, navigationSize.width),
                preferredNavigationHeight));
        providerNavigation.setPreferredSize(new Dimension(
                Math.max(236, navigationSize.width), preferredNavigationHeight));

        copySettingsButton.setVisible(false);
        copySettingsButton.addActionListener(e -> copySettings());
        testButton.addActionListener(e -> startTest(false));
        saveButton.addActionListener(e -> saveOrTest());
        closeButton.addActionListener(e -> dispose());

        ProviderSetupOption defaultOption = ollamaDetected ? ProviderSetupOption.OLLAMA : ProviderSetupOption.ANTHROPIC;
        selectOption(rows.stream().anyMatch(row -> row.option() == initialOption) ? initialOption : defaultOption);
        pack();
        setMinimumSize(new Dimension(790, 500));
        setSize(Math.min(Math.max(850, getPreferredSize().width), usableScreen.width),
                Math.min(Math.max(550, getPreferredSize().height), usableScreen.height));
        setLocationRelativeTo(owner);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent event) {
                pack();
                setSize(Math.min(getWidth(), usableScreen.width), Math.min(getHeight(), usableScreen.height));
                setLocationRelativeTo(owner);
                focusSelectedRow();
            }
        });
        if (ollamaDetected && selectedOption == ProviderSetupOption.OLLAMA) {
            startTest(false, true);
        }
    }

    private JPanel buildBody() {
        JPanel body = new JPanel(new BorderLayout(UiTokens.SPACE_4, 0));
        body.setOpaque(false);
        JPanel navigation = new JPanel(new BorderLayout());
        providerNavigation = navigation;
        navigation.setOpaque(false);
        JPanel navigationContent = new JPanel();
        navigationContent.setOpaque(false);
        navigationContent.setLayout(new BoxLayout(navigationContent, BoxLayout.Y_AXIS));
        providerRows.setOpaque(false);
        navigationContent.add(providerRows);
        routingRows.setOpaque(false);
        routingRows.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, ThemeColors.separator()),
                BorderFactory.createEmptyBorder(UiTokens.SPACE_2, 0, 0, 0)));
        navigationContent.add(routingRows);
        navigationScrollPane = DsScrollPane.style(new JScrollPane(navigationContent), false);
        navigationScrollPane.setOpaque(false);
        navigationScrollPane.getViewport().setOpaque(false);
        navigationScrollPane.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        navigationScrollPane.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED);
        navigation.add(navigationScrollPane, BorderLayout.CENTER);

        contentCard.setOpaque(false);
        contentCard.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 1, 0, 0, ThemeColors.separator()),
                BorderFactory.createEmptyBorder(0, UiTokens.SPACE_4, 0, 0)));
        body.add(navigation, BorderLayout.WEST);
        body.add(contentCard, BorderLayout.CENTER);
        return body;
    }

    static List<ProviderSetupOption> navigationProviderOptions(BooleanSupplier appleSupported) {
        java.util.ArrayList<ProviderSetupOption> options = new java.util.ArrayList<>();
        for (ProviderSetupOption option : ProviderSetupOption.values()) {
            if (option == ProviderSetupOption.FREE
                    && !org.qainsights.jmeter.ai.service.StarterAiService.isEnabled()) {
                continue;
            }
            if (option.isChatProvider()) {
                options.add(option);
            } else if (option == ProviderSetupOption.APPLE_ON_DEVICE
                    && appleSupported != null && appleSupported.getAsBoolean()) {
                options.add(option);
            }
        }
        return List.copyOf(options);
    }

    private JPanel buildFooter() {
        JPanel footer = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        footer.setOpaque(false);
        JLabel note = new JLabel("For AWS Bedrock and advanced gateway setup:");
        note.setForeground(ThemeColors.secondaryText());
        JButton quickstart = new JButton("Setup guide");
        quickstart.setBorderPainted(false);
        quickstart.setContentAreaFilled(false);
        quickstart.setFocusPainted(false);
        quickstart.setForeground(ThemeColors.accentText());
        quickstart.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        quickstart.addActionListener(e -> openLink(WelcomeMessages.QUICKSTART_URL));
        JPanel noteLine = new JPanel(new FlowLayout(FlowLayout.LEFT, UiTokens.SPACE_1, 0));
        noteLine.setOpaque(false);
        noteLine.add(note);
        noteLine.add(quickstart);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_2, 0));
        buttons.setOpaque(false);
        buttons.add(copySettingsButton);
        buttons.add(closeButton);
        buttons.add(saveButton);
        footer.add(noteLine, BorderLayout.CENTER);
        footer.add(buttons, BorderLayout.EAST);
        return footer;
    }

    private void focusSelectedRow() {
        for (ProviderRow row : rows) {
            if (row.option() == selectedOption) {
                row.scrollRectToVisible(new Rectangle(row.getSize()));
                row.requestFocusInWindow();
                return;
            }
        }
    }

    private void focusProviderRow(int index) {
        if (index >= 0 && index < rows.size()) {
            ProviderRow row = rows.get(index);
            row.requestFocusInWindow();
            row.activate();
        }
    }

    void selectOption(ProviderSetupOption option) {
        selectedOption = option;
        if (openCodeDetectionTimer != null) {
            openCodeDetectionTimer.stop();
        }
        openCodeRequestGeneration++;
        openCodeDetecting = false;
        openCodeDetected = false;
        openCodeDetectedPath = null;
        openCodeLastDetectedOverride = null;
        openCodeTestResultCurrent = false;
        openCodeTestVerified = false;
        resultCurrent = false;
        lastResult = null;
        for (ProviderRow row : rows) {
            row.setSelected(option == row.option());
        }
        contentCard.removeAll();
        cliSubscriptionPane = null;
        if (option == ProviderSetupOption.SMART_ROUTING) {
            contentCard.add(buildSmartRoutingPane(), BorderLayout.CENTER);
            updateSmartBackendControls();
        } else if (option == ProviderSetupOption.APPLE_ON_DEVICE) {
            contentCard.add(buildApplePane(), BorderLayout.CENTER);
        } else if (option == ProviderSetupOption.OPENCODE) {
            contentCard.add(buildOpenCodePane(), BorderLayout.CENTER);
        } else if (CliSubscriptionSetupPane.supports(option)) {
            cliSubscriptionPane = new CliSubscriptionSetupPane(option);
            contentCard.add(cliSubscriptionPane, BorderLayout.CENTER);
        } else {
            contentCard.add(buildProviderPane(option), BorderLayout.CENTER);
        }
        setStatus(" ", ThemeColors.secondaryText());
        copySettingsButton.setVisible(false);
        updateActionButtons();
        if (option == ProviderSetupOption.APPLE_ON_DEVICE) {
            probeAppleStatus();
        } else if (option == ProviderSetupOption.OPENCODE) {
            probeOpenCodeStatus();
        }
        contentCard.revalidate();
        contentCard.repaint();
        DsMnemonics.install(getRootPane());
    }

    private JPanel buildSmartRoutingPane() {
        JPanel pane = new JPanel(new BorderLayout());
        pane.setOpaque(false);
        JPanel content = new JPanel();
        content.setOpaque(false);
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        JPanel heading = new JPanel();
        heading.setOpaque(false);
        heading.setLayout(new BoxLayout(heading, BoxLayout.Y_AXIS));
        JLabel title = new JLabel("Smart routing");
        title.setFont(UiTokens.heading(title.getFont()));
        title.setForeground(ThemeColors.foreground());
        JTextArea intro = new JTextArea(
                "Smart routing can speed up Agent Mode requests. Failure triage groups failed samples by likely cause.",
                3, 58);
        intro.setEditable(false);
        intro.setFocusable(false);
        intro.setOpaque(false);
        intro.setLineWrap(true);
        intro.setWrapStyleWord(true);
        intro.setForeground(ThemeColors.secondaryText());
        intro.setFont(UiTokens.body(intro.getFont()));
        intro.setMaximumSize(new Dimension(Integer.MAX_VALUE, intro.getPreferredSize().height));
        addLeftAligned(heading, title);
        addLeftAligned(heading, Box.createVerticalStrut(UiTokens.SPACE_1));
        addLeftAligned(heading, intro);
        heading.setMaximumSize(new Dimension(Integer.MAX_VALUE, heading.getPreferredSize().height));
        addLeftAligned(content, heading);
        addLeftAligned(content, Box.createVerticalStrut(UiTokens.SPACE_4));

        JPanel choices = new JPanel();
        choices.setOpaque(false);
        choices.setLayout(new BoxLayout(choices, BoxLayout.Y_AXIS));
        ButtonGroup group = new ButtonGroup();
        addBackendChoice(group, choices, "off", "Off", "Off");
        addBackendChoice(group, choices, AgentJudgmentConfig.TYPESAFE,
                "Jev by TypeSafe", "Jev by TypeSafe");
        addBackendChoice(group, choices, AgentJudgmentConfig.OPENAI,
                "OpenAI Decisions", "OpenAI Decisions");
        addBackendChoice(group, choices, AgentJudgmentConfig.OPENROUTER,
                "<html>OpenRouter Decisions<br>(Microsoft-Decision-1)</html>",
                "OpenRouter Decisions (Microsoft-Decision-1)");
        addBackendChoice(group, choices, AgentJudgmentConfig.LOCAL,
                "EmbeddingGemma on this machine", "EmbeddingGemma on this machine");
        addBackendChoice(group, choices, AgentJudgmentConfig.OLLAMA,
                "Ollama embeddings", "Ollama embeddings");
        choices.setAlignmentX(Component.LEFT_ALIGNMENT);
        choices.setMaximumSize(new Dimension(Integer.MAX_VALUE, choices.getPreferredSize().height));
        addLeftAligned(content, choices);
        addLeftAligned(content, Box.createVerticalStrut(UiTokens.SPACE_2));

        JPanel details = new JPanel();
        details.setOpaque(false);
        details.setLayout(new BoxLayout(details, BoxLayout.Y_AXIS));
        details.add(smartKeyPanel(AgentJudgmentConfig.TYPESAFE,
                AgentRoutingConfig.API_KEY, "Jev by TypeSafe"));
        details.add(smartKeyPanel(AgentJudgmentConfig.OPENAI,
                AgentJudgmentConfig.OPENAI_API_KEY, "OpenAI Decisions"));
        details.add(smartKeyPanel(AgentJudgmentConfig.OPENROUTER,
                AgentJudgmentConfig.OPENROUTER_API_KEY, "OpenRouter Decisions"));
        JTextArea localHint = new JTextArea(
                "No API key. Downloads about 217 MB the first time it runs.", 2, 36);
        localHint.setEditable(false);
        localHint.setFocusable(false);
        localHint.setOpaque(false);
        localHint.setLineWrap(true);
        localHint.setWrapStyleWord(true);
        localHint.setForeground(ThemeColors.secondaryText());
        localHint.setFont(UiTokens.body(localHint.getFont()));
        details.add(detailPanel(AgentJudgmentConfig.LOCAL, localHint));
        JLabel ollamaHint = new JLabel("Uses the Ollama host already configured.");
        ollamaHint.setForeground(ThemeColors.secondaryText());
        details.add(detailPanel(AgentJudgmentConfig.OLLAMA, ollamaHint));
        details.setAlignmentX(Component.LEFT_ALIGNMENT);
        details.setMaximumSize(new Dimension(Integer.MAX_VALUE, details.getPreferredSize().height));
        addLeftAligned(content, details);

        routingEnabled = new DsCheckBox("Route Agent Mode requests", routingSelection);
        triageEnabled = new DsCheckBox(
                "Failure triage", triageSelectedForBackend(smartBackend, lastTriageChoice));
        JPanel toggles = new JPanel();
        toggles.setOpaque(false);
        toggles.setLayout(new BoxLayout(toggles, BoxLayout.Y_AXIS));
        addLeftAligned(toggles, routingEnabled);
        addLeftAligned(toggles, triageEnabled);
        triageHint = new JLabel("Not available with local embeddings");
        triageHint.setForeground(ThemeColors.secondaryText());
        triageHint.setBorder(BorderFactory.createEmptyBorder(0, UiTokens.SPACE_4, 0, 0));
        addLeftAligned(toggles, triageHint);
        toggles.setAlignmentX(Component.LEFT_ALIGNMENT);
        toggles.setMaximumSize(new Dimension(Integer.MAX_VALUE, toggles.getPreferredSize().height));
        addLeftAligned(content, Box.createVerticalStrut(UiTokens.SPACE_2));
        addLeftAligned(content, toggles);
        routingEnabled.addActionListener(e -> {
            routingSelection = routingEnabled.isSelected();
            inputChanged();
        });
        triageEnabled.addActionListener(e -> {
            lastTriageChoice = triageEnabled.isSelected();
            inputChanged();
        });

        JPanel bottom = buildStatusActions(true);
        addLeftAligned(content, Box.createVerticalStrut(UiTokens.SPACE_3));
        addLeftAligned(content, bottom);
        addLeftAligned(content, Box.createVerticalGlue());
        pane.add(content, BorderLayout.NORTH);
        return pane;
    }

    private static void addLeftAligned(JPanel parent, Component component) {
        if (component instanceof JComponent swingComponent) {
            swingComponent.setAlignmentX(Component.LEFT_ALIGNMENT);
        }
        parent.add(component);
    }

    private void addBackendChoice(
            ButtonGroup group,
            JPanel choices,
            String backend,
            String labelText,
            String accessibleName) {
        JRadioButton choice = new JRadioButton("", backend.equals(smartBackend));
        choice.setOpaque(false);
        choice.setAlignmentX(Component.LEFT_ALIGNMENT);
        choice.setForeground(ThemeColors.foreground());
        choice.setFont(UiTokens.body(choice.getFont()));
        choice.getAccessibleContext().setAccessibleName(accessibleName);
        group.add(choice);
        JLabel label = new JLabel(labelText, BrandLogo.icon(BrandLogo.logoForBackend(backend), 16),
                SwingConstants.LEFT);
        if (label.getIcon() == null) {
            label.setIcon(spacerIcon(16));
        }
        label.setIconTextGap(UiTokens.SPACE_2);
        label.setForeground(ThemeColors.foreground());
        label.setFont(UiTokens.body(label.getFont()));
        label.setLabelFor(choice);
        label.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                if (event.getButton() == MouseEvent.BUTTON1) {
                    choice.doClick();
                }
            }
        });
        JPanel row = new JPanel(new BorderLayout(UiTokens.SPACE_1, 0));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.add(choice, BorderLayout.WEST);
        row.add(label, BorderLayout.CENTER);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
        choices.add(row);
        choice.addActionListener(e -> {
            if (!backend.equals(smartBackend)) {
                String previousBackend = smartBackend;
                smartBackend = backend;
                routingSelection = routingSelectionAfterBackendChange(
                        previousBackend, backend, routingSelection);
                routingEnabled.setSelected(routingSelection);
                triageEnabled.setSelected(triageSelectedForBackend(backend, lastTriageChoice));
                inputChanged();
                updateSmartBackendControls();
            }
        });
    }

    private static Icon spacerIcon(int size) {
        return new Icon() {
            @Override
            public void paintIcon(Component component, Graphics graphics, int x, int y) {
            }

            @Override
            public int getIconWidth() {
                return size;
            }

            @Override
            public int getIconHeight() {
                return size;
            }
        };
    }

    private JPanel smartKeyPanel(String backend, String property, String label) {
        JPanel panel = new JPanel();
        panel.setOpaque(false);
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        JLabel name = new JLabel(label);
        name.setForeground(ThemeColors.foreground());
        name.setFont(UiTokens.label(name.getFont()));
        name.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(name);
        if (AgentJudgmentConfig.OPENAI.equals(backend)
                && ProviderStatus.isApiKeyConfigured(property)) {
            savedOpenAiKeyHint = new JLabel("Uses your saved OpenAI key");
            savedOpenAiKeyHint.setForeground(ThemeColors.secondaryText());
            savedOpenAiKeyHint.setAlignmentX(Component.LEFT_ALIGNMENT);
            panel.add(savedOpenAiKeyHint);
        } else {
            JPanel field = new JPanel(new BorderLayout());
            field.setOpaque(false);
            field.setAlignmentX(Component.LEFT_ALIGNMENT);
            JLabel keyLabel = new JLabel("API key");
            keyLabel.setForeground(ThemeColors.secondaryText());
            PlaceholderPasswordField input = new PlaceholderPasswordField();
            input.setPlaceholder(ProviderStatus.isApiKeyConfigured(property)
                    ? SAVED_KEY_PLACEHOLDER : "Paste your API key");
            styleInput(input);
            keyLabel.setLabelFor(input);
            field.add(keyLabel, BorderLayout.NORTH);
            field.add(input, BorderLayout.CENTER);
            smartKeyFields.put(backend, input);
            input.getDocument().addDocumentListener(new DocumentListener() {
                @Override public void insertUpdate(DocumentEvent event) { inputChanged(); }
                @Override public void removeUpdate(DocumentEvent event) { inputChanged(); }
                @Override public void changedUpdate(DocumentEvent event) { inputChanged(); }
            });
            panel.add(field);
            if (AgentJudgmentConfig.OPENROUTER.equals(backend)) {
                JButton getKey = new JButton("Get a key");
                getKey.setBorderPainted(false);
                getKey.setContentAreaFilled(false);
                getKey.setFocusPainted(false);
                getKey.setMargin(new Insets(0, 0, 0, 0));
                getKey.setForeground(ThemeColors.accentText());
                getKey.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                getKey.setAlignmentX(Component.LEFT_ALIGNMENT);
                getKey.addActionListener(e -> openLink("https://openrouter.ai/settings/keys"));
                panel.add(getKey);
            }
        }
        return detailPanel(backend, panel);
    }

    private JPanel detailPanel(String backend, Component detail) {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setOpaque(false);
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(detail, BorderLayout.CENTER);
        panel.putClientProperty("backend", backend);
        panel.setMaximumSize(new Dimension(Integer.MAX_VALUE, panel.getPreferredSize().height));
        return panel;
    }

    private JPanel buildApplePane() {
        JPanel pane = new JPanel(new BorderLayout());
        pane.setOpaque(false);
        JPanel content = new JPanel();
        content.setOpaque(false);
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        JPanel heading = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        heading.setOpaque(false);
        JLabel title = new JLabel("Apple on-device");
        title.setFont(UiTokens.heading(title.getFont()));
        title.setForeground(ThemeColors.foreground());
        JLabel description = new JLabel("No key, runs on this Mac");
        description.setForeground(ThemeColors.secondaryText());
        description.setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_1, 0, 0, 0));
        JPanel titleCopy = new JPanel();
        titleCopy.setOpaque(false);
        titleCopy.setLayout(new BoxLayout(titleCopy, BoxLayout.Y_AXIS));
        addLeftAligned(titleCopy, title);
        addLeftAligned(titleCopy, description);
        heading.add(new JLabel(BrandLogo.tile(BrandLogo.logoFor(
                ProviderSetupOption.APPLE_ON_DEVICE), 36, 24)), BorderLayout.WEST);
        heading.add(titleCopy, BorderLayout.CENTER);
        heading.setAlignmentX(Component.LEFT_ALIGNMENT);
        heading.setMaximumSize(new Dimension(Integer.MAX_VALUE, heading.getPreferredSize().height));
        addLeftAligned(content, heading);
        if (!Boolean.parseBoolean(AiConfig.getProperty("apple.enabled", "true"))) {
            JLabel disabled = new JLabel("Apple on-device is turned off. This button will turn it back on.");
            disabled.setForeground(ThemeColors.info());
            disabled.setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_3, 0, 0, 0));
            addLeftAligned(content, disabled);
        }
        addLeftAligned(content, Box.createVerticalStrut(UiTokens.SPACE_3));
        addLeftAligned(content, buildStatusActions(false));
        JLabel requirements = new JLabel(
                "Requires Apple silicon, macOS 26 or later, and Apple Intelligence turned on.");
        requirements.setForeground(ThemeColors.secondaryText());
        requirements.setAlignmentX(Component.LEFT_ALIGNMENT);
        addLeftAligned(content, requirements);
        addLeftAligned(content, Box.createVerticalGlue());
        pane.add(content, BorderLayout.NORTH);
        return pane;
    }

    private JPanel buildStatusActions(boolean includeTestButton) {
        JPanel bottom = new JPanel(new BorderLayout(UiTokens.SPACE_2, UiTokens.SPACE_2));
        bottom.setOpaque(false);
        statusText.setEditable(false);
        statusText.setFocusable(false);
        statusText.setOpaque(true);
        statusText.setBackground(ThemeColors.surface());
        statusText.setLineWrap(true);
        statusText.setWrapStyleWord(true);
        statusText.setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_1, 0, 0, 0));
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        actions.setOpaque(false);
        testButton.setVisible(includeTestButton);
        if (includeTestButton) {
            actions.add(testButton);
        }
        bottom.add(actions, BorderLayout.NORTH);
        bottom.add(statusText, BorderLayout.CENTER);
        bottom.setAlignmentX(Component.LEFT_ALIGNMENT);
        statusPanel = bottom;
        return bottom;
    }

    private void updateSmartBackendControls() {
        boolean local = AgentJudgmentConfig.LOCAL.equals(smartBackend)
                || AgentJudgmentConfig.OLLAMA.equals(smartBackend);
        boolean off = "off".equals(smartBackend);
        routingEnabled.setEnabled(!off);
        routingEnabled.setSelected(routingSelection);
        triageEnabled.setEnabled(triageSelectedForBackend(smartBackend, true));
        triageEnabled.setSelected(triageSelectedForBackend(smartBackend, lastTriageChoice));
        triageHint.setVisible(local);
        if (contentCard.getComponentCount() > 0) {
            setBackendPanelVisibility((Container) contentCard.getComponent(0), smartBackend);
        }
        updateActionButtons();
    }

    static boolean triageSelectedForBackend(String backend, boolean selected) {
        boolean supportsTriage = !"off".equals(backend)
                && !AgentJudgmentConfig.LOCAL.equals(backend)
                && !AgentJudgmentConfig.OLLAMA.equals(backend);
        return selected && supportsTriage;
    }

    static boolean initialRoutingSelection(String backend, boolean storedValue) {
        return !"off".equals(backend) && storedValue;
    }

    static boolean initialTriageChoice(String backend, boolean storedValue) {
        return "off".equals(backend) || storedValue;
    }

    static boolean routingSelectionAfterBackendChange(
            String previousBackend, String backend, boolean currentSelection) {
        if ("off".equals(backend)) {
            return false;
        }
        return "off".equals(previousBackend) || currentSelection;
    }

    private static void setBackendPanelVisibility(Container parent, String backend) {
        for (Component component : parent.getComponents()) {
            if (component instanceof JPanel panel
                    && panel.getClientProperty("backend") instanceof String panelBackend) {
                panel.setVisible(panelBackend.equals(backend));
            }
            if (component instanceof Container child) {
                setBackendPanelVisibility(child, backend);
            }
        }
    }

    private void updateSmartRoutingRow() {
        for (ProviderRow row : rows) {
            if (row.option() == ProviderSetupOption.SMART_ROUTING) {
                row.setHintText(smartRoutingHint());
                row.setConfigured(isConfigured(ProviderSetupOption.SMART_ROUTING));
                break;
            }
        }
    }

    private String smartRoutingHint() {
        if (!Boolean.parseBoolean(AiConfig.getProperty(AgentRoutingConfig.TYPESAFE_ENABLED_KEY, "false"))
                || (!Boolean.parseBoolean(AiConfig.getProperty(AgentRoutingConfig.ROUTING_ENABLED_KEY, "false"))
                        && !Boolean.parseBoolean(AiConfig.getProperty(
                                "jmeter.ai.typesafe.agent.triage.enabled", "false")))) {
            return "Off";
        }
        return switch (AgentJudgmentConfig.provider()) {
            case AgentJudgmentConfig.OPENAI -> "OpenAI Decisions";
            case AgentJudgmentConfig.OPENROUTER -> "Microsoft Decision via OpenRouter";
            case AgentJudgmentConfig.LOCAL -> "EmbeddingGemma, on this machine";
            case AgentJudgmentConfig.OLLAMA -> AgentJudgmentConfig.brand() + ", via Ollama";
            default -> "Jev";
        };
    }

    static String configuredSmartBackend() {
        boolean active = Boolean.parseBoolean(AiConfig.getProperty(AgentRoutingConfig.TYPESAFE_ENABLED_KEY, "false"))
                && (Boolean.parseBoolean(AiConfig.getProperty(AgentRoutingConfig.ROUTING_ENABLED_KEY, "false"))
                        || Boolean.parseBoolean(AiConfig.getProperty(
                                "jmeter.ai.typesafe.agent.triage.enabled", "false")));
        return active ? AgentJudgmentConfig.provider() : "off";
    }

    private static boolean configuredFlag(String property, boolean defaultValue) {
        return Boolean.parseBoolean(AiConfig.getProperty(property, Boolean.toString(defaultValue)));
    }

    static String appleReasonCopy(String reason) {
        return switch (reason == null ? "" : reason) {
            case "deviceNotEligible" -> "This Mac doesn't support Apple Intelligence";
            case "appleIntelligenceNotEnabled" -> "Turn on Apple Intelligence in System Settings";
            case "modelNotReady" -> "The on-device model is still downloading. Try again in a few minutes";
            default -> "Not available right now";
        };
    }

    static String appleStatusCopy(AppleFoundationHelper.Status status) {
        return status != null && status.isAvailable()
                ? "Available on this Mac" : appleReasonCopy(status == null ? null : status.getReason());
    }

    private void probeAppleStatus() {
        appleAvailable = false;
        appleStatusReady = false;
        setStatus("Checking…", ThemeColors.info());
        updateActionButtons();
        new SwingWorker<AppleFoundationHelper.Status, Void>() {
            @Override protected AppleFoundationHelper.Status doInBackground() {
                return appleStatusSupplier.get();
            }

            @Override protected void done() {
                if (!isDisplayable() || selectedOption != ProviderSetupOption.APPLE_ON_DEVICE) {
                    return;
                }
                try {
                    AppleFoundationHelper.Status status = get();
                    appleStatusReady = true;
                    appleAvailable = status != null && status.isAvailable();
                    setStatus(appleStatusCopy(status),
                            appleAvailable ? ThemeColors.success() : ThemeColors.warning());
                } catch (Exception e) {
                    appleStatusReady = true;
                    setStatus("Not available right now", ThemeColors.warning());
                }
                updateActionButtons();
            }
        }.execute();
    }

    private JPanel buildProviderPane(ProviderSetupOption option) {
        if (option == ProviderSetupOption.OPENCODE) {
            return buildOpenCodePane();
        }
        JPanel pane = new JPanel();
        pane.setOpaque(false);
        pane.setLayout(new BoxLayout(pane, BoxLayout.Y_AXIS));
        JPanel heading = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0)) {
            @Override
            public Dimension getMaximumSize() {
                return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
            }
        };
        heading.setOpaque(false);
        JLabel name = new JLabel(option.displayName());
        name.setFont(UiTokens.heading(name.getFont()));
        name.setForeground(ThemeColors.foreground());
        JTextArea hint = new JTextArea(option.description());
        hint.setName("providerDescription");
        hint.setEditable(false);
        hint.setFocusable(false);
        hint.setOpaque(false);
        hint.setLineWrap(true);
        hint.setWrapStyleWord(true);
        hint.setFont(UiTokens.body(name.getFont()));
        hint.setForeground(ThemeColors.secondaryText());
        hint.setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_1, 0, 0, 0));
        JPanel titleCopy = new JPanel();
        titleCopy.setOpaque(false);
        titleCopy.setLayout(new BoxLayout(titleCopy, BoxLayout.Y_AXIS));
        addLeftAligned(titleCopy, name);
        addLeftAligned(titleCopy, hint);
        JLabel logo = new JLabel(BrandLogo.tile(BrandLogo.logoFor(option), 36, 24));
        logo.setVerticalAlignment(SwingConstants.TOP);
        heading.add(logo, BorderLayout.WEST);
        heading.add(titleCopy, BorderLayout.CENTER);
        heading.setAlignmentX(Component.LEFT_ALIGNMENT);
        pane.add(heading);
        pane.add(Box.createVerticalStrut(UiTokens.SPACE_4));
        testButton.setVisible(true);

        JPanel fields = new JPanel();
        fields.setOpaque(false);
        fields.setLayout(new BoxLayout(fields, BoxLayout.Y_AXIS));
        gatewaySection = null;
        if (option.requiresKey()) {
            fields.add(buildKeyFields(option));
            if (GatewayEndpointSection.supports(option)) {
                fields.add(Box.createVerticalStrut(UiTokens.SPACE_2));
                gatewaySection = new GatewayEndpointSection(option, this::inputChanged);
                fields.add(gatewaySection);
            }
        } else if (option != ProviderSetupOption.FREE) {
            fields.add(buildOllamaFields());
        }
        fields.setAlignmentX(Component.LEFT_ALIGNMENT);
        pane.add(fields);
        pane.add(Box.createVerticalStrut(UiTokens.SPACE_3));

        JPanel bottom = new JPanel(new BorderLayout(UiTokens.SPACE_2, UiTokens.SPACE_2));
        bottom.setOpaque(false);
        statusText.setEditable(false);
        statusText.setFocusable(false);
        statusText.setOpaque(false);
        statusText.setLineWrap(true);
        statusText.setWrapStyleWord(true);
        statusText.setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_1, 0, 0, 0));
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        actions.setOpaque(false);
        actions.add(testButton);
        bottom.add(actions, BorderLayout.NORTH);
        bottom.add(statusText, BorderLayout.CENTER);
        statusPanel = bottom;
        bottom.setAlignmentX(Component.LEFT_ALIGNMENT);
        bottom.setMaximumSize(new Dimension(Integer.MAX_VALUE, bottom.getPreferredSize().height));
        pane.add(bottom);
        if (option.requiresKey()) {
            pane.add(Box.createVerticalStrut(UiTokens.SPACE_5));
            pane.add(buildSetupSteps(option));
        }
        return pane;
    }

    /** Numbered next steps under the form, so the pane guides instead of ending in blank space. */
    private JPanel buildSetupSteps(ProviderSetupOption option) {
        JPanel steps = new JPanel();
        steps.setName("providerSetupSteps");
        steps.setOpaque(false);
        steps.setLayout(new BoxLayout(steps, BoxLayout.Y_AXIS));
        steps.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, ThemeColors.separator()),
                BorderFactory.createEmptyBorder(UiTokens.SPACE_3, 0, 0, 0)));
        JLabel title = new JLabel("How to connect");
        title.setFont(UiTokens.label(title.getFont()));
        title.setForeground(ThemeColors.foreground());
        addLeftAligned(steps, title);
        for (String step : setupSteps(option, propertiesPath)) {
            addLeftAligned(steps, Box.createVerticalStrut(UiTokens.SPACE_2));
            JLabel line = new JLabel(step);
            line.setForeground(ThemeColors.secondaryText());
            addLeftAligned(steps, line);
        }
        steps.setAlignmentX(Component.LEFT_ALIGNMENT);
        steps.setMaximumSize(new Dimension(Integer.MAX_VALUE, steps.getPreferredSize().height));
        return steps;
    }

    static List<String> setupSteps(ProviderSetupOption option, Path propertiesPath) {
        java.util.ArrayList<String> steps = new java.util.ArrayList<>();
        steps.add(option.consoleUrl() != null
                ? "Create a key with \"Get a key\", then paste it above."
                : "Paste your " + option.displayName() + " API key above.");
        steps.add("Run \"Test connection\" to check the key before saving.");
        Path file = propertiesPath == null ? null : propertiesPath.getFileName();
        steps.add("Choose \"Save and connect\". The key is stored on this machine"
                + (file == null ? "." : " in " + file + "."));
        for (int i = 0; i < steps.size(); i++) {
            steps.set(i, (i + 1) + ".  " + steps.get(i));
        }
        return List.copyOf(steps);
    }

    private JPanel buildOpenCodePane() {
        JPanel pane = new JPanel();
        pane.setOpaque(false);
        pane.setLayout(new BoxLayout(pane, BoxLayout.Y_AXIS));

        JPanel heading = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        heading.setOpaque(false);
        JLabel name = new JLabel(ProviderSetupOption.OPENCODE.displayName());
        name.setFont(UiTokens.heading(name.getFont()));
        name.setForeground(ThemeColors.foreground());
        JLabel hint = new JLabel(ProviderSetupOption.OPENCODE.listHint());
        hint.setForeground(ThemeColors.secondaryText());
        hint.setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_1, 0, 0, 0));
        JPanel titleCopy = new JPanel();
        titleCopy.setOpaque(false);
        titleCopy.setLayout(new BoxLayout(titleCopy, BoxLayout.Y_AXIS));
        addLeftAligned(titleCopy, name);
        addLeftAligned(titleCopy, hint);
        heading.add(new JLabel(BrandLogo.tile(BrandLogo.logoFor(ProviderSetupOption.OPENCODE), 36, 24)),
                BorderLayout.WEST);
        heading.add(titleCopy, BorderLayout.CENTER);
        heading.setAlignmentX(Component.LEFT_ALIGNMENT);
        heading.setMaximumSize(new Dimension(Integer.MAX_VALUE, heading.getPreferredSize().height));
        pane.add(heading);
        pane.add(Box.createVerticalStrut(UiTokens.SPACE_4));

        openCodeDetectionStatus = new JTextArea("Checking for OpenCode…");
        openCodeDetectionStatus.setEditable(false);
        openCodeDetectionStatus.setFocusable(false);
        openCodeDetectionStatus.setOpaque(true);
        openCodeDetectionStatus.setBackground(ThemeColors.surface());
        openCodeDetectionStatus.setLineWrap(true);
        openCodeDetectionStatus.setWrapStyleWord(true);
        openCodeDetectionStatus.setRows(2);
        openCodeDetectionStatus.setFont(UiTokens.body(openCodeDetectionStatus.getFont()));
        openCodeDetectionStatus.setForeground(ThemeColors.info());
        openCodeDetectionStatus.setMargin(new Insets(0, 0, 0, 0));
        openCodeDetectionStatus.setAlignmentX(Component.LEFT_ALIGNMENT);
        openCodeDetectionStatus.setMaximumSize(new Dimension(
                Integer.MAX_VALUE, openCodeDetectionStatus.getPreferredSize().height));
        pane.add(openCodeDetectionStatus);
        if (Boolean.parseBoolean(AiConfig.getProperty(OpenCodeCliProvider.ENABLED_KEY, "false"))) {
            openCodeAlreadyEnabledHint = new JLabel(
                    "OpenCode is already on. Saving keeps it on and refreshes its models.");
            openCodeAlreadyEnabledHint.setForeground(ThemeColors.info());
            openCodeAlreadyEnabledHint.setAlignmentX(Component.LEFT_ALIGNMENT);
            openCodeAlreadyEnabledHint.setBorder(
                    BorderFactory.createEmptyBorder(UiTokens.SPACE_1, 0, 0, 0));
            openCodeAlreadyEnabledHint.setMaximumSize(new Dimension(
                    Integer.MAX_VALUE, openCodeAlreadyEnabledHint.getPreferredSize().height));
            pane.add(openCodeAlreadyEnabledHint);
        } else {
            openCodeAlreadyEnabledHint = null;
        }
        pane.add(Box.createVerticalStrut(UiTokens.SPACE_3));

        JPanel executableFields = new JPanel(new BorderLayout(0, UiTokens.SPACE_1));
        executableFields.setOpaque(false);
        executableFields.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel executableLabel = new JLabel("OpenCode executable (optional)");
        executableLabel.setFont(UiTokens.label(executableLabel.getFont()));
        executableLabel.setForeground(ThemeColors.foreground());
        openCodeExecutableField = new PlaceholderTextField(
                AiConfig.getProperty(OpenCodeCliProvider.EXECUTABLE_KEY, ""));
        ((PlaceholderTextField) openCodeExecutableField)
                .setPlaceholder("Found on PATH or enter /path/to/opencode");
        openCodeExecutableField.setToolTipText("Found on PATH, or enter /path/to/opencode");
        styleInput(openCodeExecutableField);
        executableLabel.setLabelFor(openCodeExecutableField);
        executableFields.add(executableLabel, BorderLayout.NORTH);
        executableFields.add(openCodeExecutableField, BorderLayout.CENTER);
        executableFields.setMaximumSize(new Dimension(
                Integer.MAX_VALUE, executableFields.getPreferredSize().height));
        pane.add(executableFields);
        openCodeExecutableField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent event) {
                openCodeInputChanged();
            }

            @Override
            public void removeUpdate(DocumentEvent event) {
                openCodeInputChanged();
            }

            @Override
            public void changedUpdate(DocumentEvent event) {
                openCodeInputChanged();
            }
        });
        openCodeExecutableField.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent event) {
                String override = openCodeExecutableField.getText().trim();
                if (!Objects.equals(override, openCodeLastDetectedOverride)) {
                    scheduleOpenCodeDetection();
                }
            }
        });

        JTextArea note = new JTextArea(
                "Its free models need no sign-in. To add other providers, run "
                        + "'opencode auth login' in the AI CLI terminal tab.");
        note.setEditable(false);
        note.setFocusable(false);
        note.setOpaque(true);
        note.setBackground(ThemeColors.surface());
        note.setLineWrap(true);
        note.setWrapStyleWord(true);
        note.setFont(UiTokens.body(note.getFont()));
        note.setForeground(ThemeColors.secondaryText());
        note.setMargin(new Insets(0, 0, 0, 0));
        note.setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_3, 0, 0, 0));
        note.setAlignmentX(Component.LEFT_ALIGNMENT);
        note.setMaximumSize(new Dimension(Integer.MAX_VALUE, note.getPreferredSize().height));
        pane.add(note);
        pane.add(Box.createVerticalStrut(UiTokens.SPACE_3));

        JPanel statusActions = buildStatusActions(true);
        statusActions.setMaximumSize(new Dimension(
                Integer.MAX_VALUE, statusActions.getPreferredSize().height));
        pane.add(statusActions);
        pane.add(Box.createVerticalGlue());
        return pane;
    }

    static OpenCodeSetupProbe defaultOpenCodeSetupProbe() {
        return new OpenCodeSetupProbe() {
            @Override
            public String detect(String executableOverride) {
                OpenCodeCliProvider provider = OpenCodeCliProvider.forExecutable(executableOverride);
                return provider.getAuthStatus() == OpenCodeAuthStatus.READY
                        ? provider.executable() : null;
            }

            @Override
            public String test(String executableOverride) {
                return OpenCodeCliProvider.forExecutable(executableOverride)
                        .execute("Reply with the single word OK.", "");
            }
        };
    }

    private void openCodeInputChanged() {
        openCodeTestResultCurrent = false;
        openCodeTestVerified = false;
        openCodeDetected = false;
        openCodeDetectedPath = null;
        openCodeLastDetectedOverride = null;
        copySettingsButton.setVisible(false);
        setStatus(" ", ThemeColors.secondaryText());
        scheduleOpenCodeDetection();
    }

    private void scheduleOpenCodeDetection() {
        if (selectedOption != ProviderSetupOption.OPENCODE || openCodeExecutableField == null) {
            return;
        }
        long generation = ++openCodeRequestGeneration;
        openCodeDetecting = true;
        openCodeDetected = false;
        openCodeDetectionStatus.setText("Checking for OpenCode…");
        openCodeDetectionStatus.setForeground(ThemeColors.info());
        updateActionButtons();
        if (openCodeDetectionTimer != null) {
            openCodeDetectionTimer.stop();
        }
        openCodeDetectionTimer = new Timer(300, event -> {
            if (isDisplayable()) {
                startOpenCodeDetection(generation);
            }
        });
        openCodeDetectionTimer.setRepeats(false);
        openCodeDetectionTimer.start();
    }

    private void probeOpenCodeStatus() {
        long generation = ++openCodeRequestGeneration;
        openCodeDetecting = true;
        openCodeDetected = false;
        openCodeDetectionStatus.setText("Checking for OpenCode…");
        openCodeDetectionStatus.setForeground(ThemeColors.info());
        updateActionButtons();
        startOpenCodeDetection(generation);
    }

    private void startOpenCodeDetection(long generation) {
        if (selectedOption != ProviderSetupOption.OPENCODE || openCodeExecutableField == null) {
            return;
        }
        String override = openCodeExecutableField.getText().trim();
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() {
                return openCodeSetupProbe.detect(override);
            }

            @Override
            protected void done() {
                if (!isDisplayable() || selectedOption != ProviderSetupOption.OPENCODE
                        || generation != openCodeRequestGeneration
                        || !override.equals(openCodeExecutableField.getText().trim())) {
                    return;
                }
                String path = null;
                try {
                    path = get();
                } catch (Exception ignored) {
                }
                openCodeLastDetectedOverride = override;
                openCodeDetectedPath = path == null || path.isBlank() ? null : path;
                openCodeDetected = openCodeDetectedPath != null;
                openCodeDetecting = false;
                if (openCodeDetected) {
                    openCodeDetectionStatus.setText("OpenCode CLI found: " + openCodeDetectedPath);
                    openCodeDetectionStatus.setForeground(ThemeColors.success());
                } else {
                    openCodeDetectionStatus.setText(
                            "OpenCode CLI not found. Install it with 'npm install -g opencode-ai', "
                                    + "or enter its path below.");
                    openCodeDetectionStatus.setForeground(ThemeColors.warning());
                }
                updateActionButtons();
            }
        }.execute();
    }

    boolean hasAppleRow() {
        return rows.stream().anyMatch(row -> row.option() == ProviderSetupOption.APPLE_ON_DEVICE);
    }

    private JPanel buildKeyFields(ProviderSetupOption option) {
        JPanel fields = new JPanel(new BorderLayout(UiTokens.SPACE_2, UiTokens.SPACE_2));
        fields.setOpaque(false);
        JLabel keyLabel = new JLabel("API key");
        keyLabel.setFont(UiTokens.label(keyLabel.getFont()));
        keyLabel.setForeground(ThemeColors.foreground());
        fields.add(keyLabel, BorderLayout.NORTH);

        keyField = new PlaceholderPasswordField();
        keyLabel.setLabelFor(keyField);
        keyField.setPlaceholder(keyPlaceholder(option));
        styleInput(keyField);
        Dimension keySize = keyField.getPreferredSize();
        keyField.setPreferredSize(new Dimension(420, Math.max(UiTokens.CONTROL_HEIGHT, keySize.height)));
        JToggleButton show = new JToggleButton("Show");
        show.setFocusPainted(false);
        show.setContentAreaFilled(false);
        show.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        show.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemeColors.separator(), 1, true),
                BorderFactory.createEmptyBorder(UiTokens.SPACE_1, UiTokens.SPACE_3,
                        UiTokens.SPACE_1, UiTokens.SPACE_3)));
        show.setForeground(ThemeColors.foreground());
        char echoChar = keyField.getEchoChar();
        show.addActionListener(e -> {
            boolean visible = show.isSelected();
            keyField.setEchoChar(visible ? (char) 0 : echoChar);
            show.setText(visible ? "Hide" : "Show");
        });
        JPanel inputLine = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        inputLine.setOpaque(false);
        inputLine.add(keyField, BorderLayout.CENTER);
        inputLine.add(show, BorderLayout.EAST);
        fields.add(inputLine, BorderLayout.CENTER);
        keyField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent event) {
                inputChanged();
            }

            @Override
            public void removeUpdate(DocumentEvent event) {
                inputChanged();
            }

            @Override
            public void changedUpdate(DocumentEvent event) {
                inputChanged();
            }
        });

        JPanel links = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        links.setOpaque(false);
        if (option.consoleUrl() != null) {
            JButton getKey = new JButton("Get a key");
            getKey.setBorderPainted(false);
            getKey.setContentAreaFilled(false);
            getKey.setFocusPainted(false);
            getKey.setMargin(new Insets(0, 0, 0, 0));
            getKey.setForeground(ThemeColors.accentText());
            getKey.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
            getKey.addActionListener(e -> openLink(option.consoleUrl()));
            links.add(getKey);
        }
        if (ProviderStatus.isApiKeyConfigured(option.keyProperty())) {
            if (links.getComponentCount() > 0) {
                links.add(Box.createHorizontalStrut(UiTokens.SPACE_4));
            }
            JButton removeKey = new JButton("Remove key");
            removeKey.setBorderPainted(false);
            removeKey.setContentAreaFilled(false);
            removeKey.setFocusPainted(false);
            removeKey.setMargin(new Insets(0, 0, 0, 0));
            removeKey.setForeground(ThemeColors.error());
            removeKey.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
            removeKey.addActionListener(e -> removeConfiguredKey(option));
            links.add(removeKey);
        }
        fields.add(links, BorderLayout.SOUTH);
        fields.setAlignmentX(Component.LEFT_ALIGNMENT);
        fields.setMaximumSize(new Dimension(Integer.MAX_VALUE, fields.getPreferredSize().height));
        return fields;
    }

    private void removeConfiguredKey(ProviderSetupOption option) {
        if (!DsConfirm.ask(this, "Remove key",
                "Remove the saved API key for " + option.displayName() + "?", "Remove key", "Cancel", true)) {
            return;
        }
        persistKeyRemoval(option);
    }

    void setOnKeyRemoved(Runnable onKeyRemoved) {
        this.onKeyRemoved = onKeyRemoved;
    }

    void persistKeyRemoval(ProviderSetupOption option) {
        var properties = org.apache.jmeter.util.JMeterUtils.getJMeterProperties();
        Object previous = properties.get(option.keyProperty());
        try {
            LinkedHashMap<String, String> cleared = new LinkedHashMap<>();
            cleared.put(option.keyProperty(), "");
            UserPropertiesWriter.apply(propertiesPath, cleared);
            for (ProviderRow row : rows) {
                row.setConfigured(isConfigured(row.option()));
            }
            selectOption(option);
            setStatus("Removed saved key for " + option.displayName() + ".", ThemeColors.info());
            onKeyRemoved.run();
        } catch (IOException e) {
            if (previous == null) {
                properties.remove(option.keyProperty());
            } else {
                properties.put(option.keyProperty(), previous);
            }
            setStatus("Could not remove key: " + e.getMessage(), ThemeColors.error());
        }
    }

    private JPanel buildOllamaFields() {
        JPanel fields = new JPanel(new BorderLayout(UiTokens.SPACE_3, UiTokens.SPACE_3));
        fields.setOpaque(false);
        JPanel hostRow = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        hostRow.setOpaque(false);
        JPanel hostBox = new JPanel(new BorderLayout(0, UiTokens.SPACE_1));
        hostBox.setOpaque(false);
        JLabel hostLabel = new JLabel("Host");
        hostLabel.setFont(UiTokens.label(hostLabel.getFont()));
        hostLabel.setForeground(ThemeColors.foreground());
        ollamaHostField = new JTextField(AiConfig.getProperty("ollama.host", DEFAULT_OLLAMA_HOST));
        hostLabel.setLabelFor(ollamaHostField);
        styleInput(ollamaHostField);
        hostBox.add(hostLabel, BorderLayout.NORTH);
        hostBox.add(ollamaHostField, BorderLayout.CENTER);
        JPanel portBox = new JPanel(new BorderLayout(0, UiTokens.SPACE_1));
        portBox.setOpaque(false);
        JLabel portLabel = new JLabel("Port");
        portLabel.setFont(UiTokens.label(portLabel.getFont()));
        portLabel.setForeground(ThemeColors.foreground());
        ollamaPortField = new JTextField(AiConfig.getProperty("ollama.port", DEFAULT_OLLAMA_PORT), 6);
        portLabel.setLabelFor(ollamaPortField);
        styleInput(ollamaPortField);
        portBox.add(portLabel, BorderLayout.NORTH);
        portBox.add(ollamaPortField, BorderLayout.CENTER);
        hostRow.add(hostBox, BorderLayout.CENTER);
        hostRow.add(portBox, BorderLayout.EAST);
        fields.add(hostRow, BorderLayout.NORTH);

        JLabel modelLabel = new JLabel("Default model");
        modelLabel.setFont(UiTokens.label(modelLabel.getFont()));
        modelLabel.setForeground(ThemeColors.foreground());
        ollamaModelCombo = new FieldComboBox<>(Function.identity());
        modelLabel.setLabelFor(ollamaModelCombo);
        ollamaModelCombo.setEditable(true);
        DsField modelField = new DsField(ollamaModelCombo);
        Dimension modelSize = modelField.getPreferredSize();
        modelField.setPreferredSize(new Dimension(420, modelSize.height));
        String configuredModel = AiConfig.getProperty("ollama.default.model", DEFAULT_OLLAMA_MODEL);
        prefilledOllamaModel = configuredModel;
        ollamaModelCombo.addItem(configuredModel);
        JPanel modelBox = new JPanel(new BorderLayout(0, UiTokens.SPACE_1));
        modelBox.setOpaque(false);
        modelBox.add(modelLabel, BorderLayout.NORTH);
        modelBox.add(modelField, BorderLayout.CENTER);
        fields.add(modelBox, BorderLayout.CENTER);
        DocumentListener ollamaChanged = new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent event) {
                inputChanged();
            }

            @Override
            public void removeUpdate(DocumentEvent event) {
                inputChanged();
            }

            @Override
            public void changedUpdate(DocumentEvent event) {
                inputChanged();
            }
        };
        ollamaHostField.getDocument().addDocumentListener(ollamaChanged);
        ollamaPortField.getDocument().addDocumentListener(ollamaChanged);
        fields.setMaximumSize(new Dimension(Integer.MAX_VALUE, fields.getPreferredSize().height));
        return fields;
    }

    private void startTest(boolean saveAfterTest) {
        startTest(saveAfterTest, false);
    }

    private void startTest(boolean saveAfterTest, boolean restoreInitialFocus) {
        if (selectedOption == ProviderSetupOption.OPENCODE) {
            startOpenCodeTest(saveAfterTest);
            return;
        }
        if (testing) {
            return;
        }
        boolean smart = selectedOption == ProviderSetupOption.SMART_ROUTING;
        String backend = smart ? smartBackend : null;
        boolean keyedSmartBackend = smart && isKeyedSmartBackend(backend);
        String key = smart ? (keyedSmartBackend ? smartKeyForRequest(backend) : null)
                : selectedOption.requiresKey() ? readKey() : null;
        boolean savedKeyUsed = !smart && selectedOption.requiresKey()
                && key.isBlank()
                && ProviderStatus.isApiKeyConfigured(selectedOption.keyProperty());
        if (savedKeyUsed) {
            key = AiConfig.getProperty(selectedOption.keyProperty(), "");
        }
        boolean hasPendingGatewayCreds = gatewaySection != null && gatewaySection.hasGatewayCredentials();
        if ((keyedSmartBackend || (selectedOption.requiresKey()
                && !hasGatewayCredentials(selectedOption) && !hasPendingGatewayCreds))
                && (key == null || key.isBlank())) {
            setStatus("Paste an API key before testing the connection.", ThemeColors.error());
            return;
        }
        int resolvedPort = -1;
        String host = null;
        if (selectedOption == ProviderSetupOption.OLLAMA) {
            ProviderConnectionTester.OllamaEndpoint endpoint;
            try {
                endpoint = ProviderConnectionTester.normalizeOllamaHost(ollamaHostField.getText());
            } catch (IllegalArgumentException e) {
                setStatus("Enter an Ollama server URL, e.g. http://localhost:11434.",
                        ThemeColors.error());
                return;
            }
            host = endpoint.host();
            String portValue = endpoint.port() == null
                    ? ollamaPortField.getText().trim() : endpoint.port();
            if (portValue.isBlank()) {
                portValue = DEFAULT_OLLAMA_PORT;
            }
            try {
                resolvedPort = Integer.parseInt(portValue);
                if (resolvedPort < 1 || resolvedPort > 65535) {
                    throw new NumberFormatException();
                }
            } catch (NumberFormatException e) {
                setStatus("Enter a valid Ollama port.", ThemeColors.error());
                return;
            }
        }
        if (smart && AgentJudgmentConfig.OLLAMA.equals(backend)) {
            host = AiConfig.getProperty("ollama.host", DEFAULT_OLLAMA_HOST);
            try {
                resolvedPort = Integer.parseInt(AiConfig.getProperty("ollama.port", DEFAULT_OLLAMA_PORT));
            } catch (NumberFormatException e) {
                resolvedPort = -1;
            }
        }
        ProviderSetupOption option = selectedOption;
        String hostForRequest = host;
        int portForRequest = resolvedPort;
        String keyForRequest = key;
        String backendForRequest = backend;
        boolean useGatewayOverrides = gatewaySection != null && gatewaySection.hasOverrides();
        String gatewayBaseUrl = useGatewayOverrides ? gatewaySection.baseUrl() : null;
        String gatewayHeaders = useGatewayOverrides ? gatewaySection.extraHeaders() : null;
        boolean triageForRequest = smart && triageEnabled.isSelected();
        boolean savedKeyUsedForRequest = savedKeyUsed;
        resultCurrent = false;
        lastResult = null;
        testing = true;
        setStatus("Testing connection...", ThemeColors.info());
        updateActionButtons();
        for (ProviderRow row : rows) {
            row.setEnabled(false);
        }
        new SwingWorker<ProviderConnectionTester.Result, Void>() {
            @Override
            protected ProviderConnectionTester.Result doInBackground() {
                if (option == ProviderSetupOption.SMART_ROUTING) {
                    return AgentJudgmentConfig.OLLAMA.equals(backendForRequest)
                            ? connectionTester.testOllamaEmbeddings()
                            : connectionTester.testSmartRouting(
                                    backendForRequest, keyForRequest, triageForRequest);
                }
                if (useGatewayOverrides) {
                    return connectionTester.test(option, keyForRequest, hostForRequest, portForRequest,
                            gatewayBaseUrl, gatewayHeaders);
                }
                return connectionTester.test(option, keyForRequest, hostForRequest, portForRequest);
            }

            @Override
            protected void done() {
                if (!isDisplayable()) {
                    return;
                }
                try {
                    if (!requestInputsMatch(
                            option, keyForRequest, hostForRequest, portForRequest,
                            backendForRequest, triageForRequest, savedKeyUsedForRequest)) {
                        resultCurrent = false;
                        setStatus("Inputs changed during the test. Test again before saving.",
                                ThemeColors.info());
                        return;
                    }
                    presentResult(option, get(), keyForRequest);
                    resultCurrent = true;
                    if (saveAfterTest && (lastResult.outcome() == ProviderConnectionTester.Outcome.OK
                            || lastResult.outcome() == ProviderConnectionTester.Outcome.RATE_LIMITED)) {
                        saveSettings();
                    }
                } catch (Exception e) {
                    resultCurrent = false;
                    setStatus("The connection test could not be completed.", ThemeColors.error());
                } finally {
                    testing = false;
                    Component focusOwner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
                    boolean restoreFocus = focusOwner == null || !focusOwner.isEnabled()
                            || focusOwner == ProviderSetupDialog.this || focusOwner == getRootPane()
                            || focusOwner instanceof ProviderRow row && !row.isEnabled();
                    for (ProviderRow row : rows) {
                        row.setEnabled(true);
                    }
                    updateActionButtons();
                    if (restoreInitialFocus && restoreFocus) {
                        focusSelectedRow();
                    }
                    testCompletionCallback.run();
                }
            }
        }.execute();
    }

    private void startOpenCodeTest(boolean saveAfterTest) {
        if (testing || openCodeDetecting || !openCodeDetected || openCodeExecutableField == null) {
            return;
        }
        String override = openCodeExecutableField.getText().trim();
        long generation = ++openCodeRequestGeneration;
        openCodeTestResultCurrent = false;
        openCodeTestVerified = false;
        testing = true;
        setStatus("Testing OpenCode… this can take up to a minute.", ThemeColors.info());
        updateActionButtons();
        for (ProviderRow row : rows) {
            row.setEnabled(false);
        }
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() {
                return openCodeSetupProbe.test(override);
            }

            @Override
            protected void done() {
                if (!isDisplayable()) {
                    return;
                }
                try {
                    String reply = get();
                    if (selectedOption != ProviderSetupOption.OPENCODE
                            || generation != openCodeRequestGeneration
                            || !override.equals(openCodeExecutableField.getText().trim())) {
                        if (selectedOption == ProviderSetupOption.OPENCODE) {
                            setStatus("Inputs changed during the test. Test again before saving.",
                                    ThemeColors.info());
                        }
                        return;
                    }
                    if (reply == null || reply.isBlank()) {
                        throw new CliProviderException("OpenCode returned an empty response.");
                    }
                    openCodeTestResultCurrent = true;
                    openCodeTestVerified = true;
                    Telemetry.recordSetupTest(ProviderSetupOption.OPENCODE.name(), "ok");
                    setStatus("Connected. OpenCode replied.", ThemeColors.success());
                    if (saveAfterTest) {
                        saveSettings();
                    }
                } catch (Exception e) {
                    if (selectedOption == ProviderSetupOption.OPENCODE
                            && generation == openCodeRequestGeneration
                            && override.equals(openCodeExecutableField.getText().trim())) {
                        openCodeTestResultCurrent = true;
                        openCodeTestVerified = false;
                        Telemetry.recordSetupTest(ProviderSetupOption.OPENCODE.name(),
                                openCodeOutcome(e));
                        setStatus("OpenCode failed: " + openCodeFailureMessage(e)
                                + " You can save anyway.", ThemeColors.error());
                    }
                } finally {
                    testing = false;
                    for (ProviderRow row : rows) {
                        row.setEnabled(true);
                    }
                    updateActionButtons();
                    testCompletionCallback.run();
                }
            }
        }.execute();
    }

    private static String openCodeFailureMessage(Throwable throwable) {
        CliProviderException cliFailure = null;
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof CliProviderException cliProviderException) {
                cliFailure = cliProviderException;
            }
            current = current.getCause();
        }
        String message = cliFailure == null ? throwable.getMessage() : cliFailure.getMessage();
        if (message == null || message.isBlank()) {
            message = throwable.getClass().getSimpleName();
        }
        return java.util.Arrays.stream(message.split("\\R"))
                .limit(3)
                .map(String::trim)
                .filter(line -> !line.isBlank())
                .collect(java.util.stream.Collectors.joining(" "));
    }

    private static String openCodeOutcome(Throwable throwable) {
        String category = ProviderErrors.category(throwable);
        if ("auth".equals(category) || "forbidden".equals(category)) {
            return "auth_rejected";
        }
        if ("rate_limit".equals(category)) {
            return "rate_limited";
        }
        if ("server".equals(category) || "bad_request".equals(category)
                || "not_found".equals(category)) {
            return "http_error";
        }
        return "network_error";
    }

    private boolean requestInputsMatch(
            ProviderSetupOption option,
            String key,
            String host,
            int port,
            String backend,
            boolean triage,
            boolean savedKeyUsed) {
        if (selectedOption != option) {
            return false;
        }
        if (option == ProviderSetupOption.OPENCODE) {
            return openCodeDetected && openCodeExecutableField != null
                    && Objects.equals(openCodeLastDetectedOverride, openCodeExecutableField.getText().trim());
        }
        if (option == ProviderSetupOption.SMART_ROUTING) {
            if (!java.util.Objects.equals(backend, smartBackend)) {
                return false;
            }
            if (triage != triageEnabled.isSelected()) {
                return false;
            }
            if (isKeyedSmartBackend(backend)
                    && !java.util.Objects.equals(key, smartKeyForRequest(backend))) {
                return false;
            }
            return !AgentJudgmentConfig.OLLAMA.equals(backend)
                    || (java.util.Objects.equals(host, AiConfig.getProperty("ollama.host", DEFAULT_OLLAMA_HOST))
                            && port == parsePort(AiConfig.getProperty("ollama.port", DEFAULT_OLLAMA_PORT)));
        }
        if (option.requiresKey()) {
            if (savedKeyUsed) {
                return readKey().isBlank()
                        && ProviderStatus.isApiKeyConfigured(option.keyProperty())
                        && key.equals(AiConfig.getProperty(option.keyProperty(), ""));
            }
            return key.equals(readKey()) && (!key.isBlank()
                    || hasGatewayCredentials(option)
                    || (gatewaySection != null && gatewaySection.hasGatewayCredentials()));
        }
        try {
            ProviderConnectionTester.OllamaEndpoint endpoint =
                    ProviderConnectionTester.normalizeOllamaHost(ollamaHostField.getText());
            String portValue = endpoint.port() == null
                    ? ollamaPortField.getText().trim() : endpoint.port();
            if (portValue.isBlank()) {
                portValue = DEFAULT_OLLAMA_PORT;
            }
            return host.equals(endpoint.host()) && port == Integer.parseInt(portValue);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static int parsePort(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    void presentResult(
            ProviderSetupOption option, ProviderConnectionTester.Result result, String testedKey) {
        if (option != selectedOption) {
            return;
        }
        Telemetry.recordSetupTest(option.name(), result.outcome().name());
        lastResult = result;
        resultCurrent = true;
        copySettingsButton.setVisible(false);
        if (option == ProviderSetupOption.SMART_ROUTING) {
            presentSmartRoutingResult(result);
            updateActionButtons();
            return;
        }
        if (option == ProviderSetupOption.OLLAMA) {
            if (result.outcome() == ProviderConnectionTester.Outcome.OK) {
                updateOllamaModels(result.ollamaModelNames());
                setStatus("Ollama is running at " + SafeText.redactUrls(ollamaUrl())
                        + " with " + result.modelCount() + " models", ThemeColors.success());
            } else {
                setStatus(ollamaTestFailure(result, selectedOllamaModel()), ThemeColors.error());
            }
        } else {
            switch (result.outcome()) {
                case OK -> setStatus(option == ProviderSetupOption.OPENROUTER
                        ? "Connected. Key accepted."
                        : "Connected. " + result.modelCount() + " models available.",
                        ThemeColors.success());
                case AUTH_REJECTED -> setStatus(
                        "Authentication was rejected. Check the key and try again.", ThemeColors.error());
                case RATE_LIMITED -> setStatus(
                        "Rate limited. The key can still be saved and connected.", ThemeColors.info());
                case HTTP_ERROR -> setStatus(
                        "The provider returned HTTP " + result.httpCode()
                                + ". You can save anyway if a proxy is blocking the test.",
                        ThemeColors.error());
                case NETWORK_ERROR -> setStatus(
                        "Could not reach the provider: " + safeReason(result.reason(), testedKey)
                                + " You can save anyway if a proxy is blocking the test.",
                        ThemeColors.error());
            }
        }
        updateActionButtons();
    }

    static String ollamaTestFailure(ProviderConnectionTester.Result result, String selectedModel) {
        return switch (result.outcome()) {
            case REFUSED -> "Connection refused. Start Ollama (ollama serve) and check the host and port.";
            case TIMEOUT -> "Ollama did not respond in time. Check the host, port and any firewall or proxy.";
            case HTTP_ERROR -> result.httpCode() == 404
                    ? "Got HTTP 404: this URL isn't an Ollama server endpoint. Check the host and port."
                    : "Got HTTP " + result.httpCode() + " from the Ollama URL. Check the server or proxy.";
            case INVALID_BODY -> "This URL did not return an Ollama model list. Check the host, port and proxy.";
            case NO_MODELS -> "Ollama is running but has no models. Run ollama pull "
                    + (selectedModel.isBlank() ? DEFAULT_OLLAMA_MODEL : selectedModel) + ", then test again.";
            case AUTH_REJECTED -> "The Ollama server or proxy rejected the request. Check its access settings.";
            case RATE_LIMITED -> "The Ollama server or proxy is rate limiting requests. Try again shortly.";
            default -> "Could not reach Ollama. Check the host, port and network, and make sure Ollama is running.";
        };
    }

    private void saveOrTest() {
        if (selectedOption == ProviderSetupOption.FREE) {
            Telemetry.recordSetupSave(selectedOption.name());
            onSaved.saved(selectedOption, true);
            dispose();
            return;
        }
        if (selectedOption == ProviderSetupOption.OPENCODE) {
            if (openCodeDetecting || testing || !openCodeDetected) {
                return;
            }
            if (!openCodeTestResultCurrent) {
                startOpenCodeTest(true);
            } else {
                saveSettings();
            }
            return;
        }
        if (selectedOption == ProviderSetupOption.APPLE_ON_DEVICE) {
            if (appleAvailable) {
                saveSettings();
            }
            return;
        }
        if (CliSubscriptionSetupPane.supports(selectedOption)) {
            saveSettings();
            return;
        }
        if (selectedOption == ProviderSetupOption.SMART_ROUTING
                && smartRoutingFeaturesDisabled(routingEnabled.isSelected(), triageEnabled.isSelected())) {
            saveSettings();
            return;
        }
        if (selectedOption == ProviderSetupOption.SMART_ROUTING
                && ("off".equals(smartBackend)
                        || AgentJudgmentConfig.LOCAL.equals(smartBackend))) {
            saveSettings();
            return;
        }
        if (!resultCurrent) {
            startTest(true);
            return;
        }
        if (lastResult == null) {
            return;
        }
        if (lastResult.outcome() == ProviderConnectionTester.Outcome.AUTH_REJECTED) {
            return;
        }
        if (lastResult.outcome() == ProviderConnectionTester.Outcome.OK
                || lastResult.outcome() == ProviderConnectionTester.Outcome.RATE_LIMITED
                || lastResult.outcome() == ProviderConnectionTester.Outcome.HTTP_ERROR
                || lastResult.outcome() == ProviderConnectionTester.Outcome.NETWORK_ERROR
                || lastResult.outcome() == ProviderConnectionTester.Outcome.REFUSED
                || lastResult.outcome() == ProviderConnectionTester.Outcome.TIMEOUT
                || lastResult.outcome() == ProviderConnectionTester.Outcome.INVALID_BODY) {
            saveSettings();
        }
    }

    private void saveSettings() {
        LinkedHashMap<String, String> settings = new LinkedHashMap<>();
        if (selectedOption == ProviderSetupOption.SMART_ROUTING) {
            PlaceholderPasswordField entered = smartKeyFields.get(smartBackend);
            String key = entered == null ? null : entered.getText();
            settings = smartRoutingSettings(smartBackend, routingEnabled.isSelected(),
                    triageEnabled.isSelected(), key);
        } else if (selectedOption == ProviderSetupOption.APPLE_ON_DEVICE) {
            if (!appleAvailable) {
                return;
            }
            settings.putAll(appleSettings());
        } else if (CliSubscriptionSetupPane.supports(selectedOption) && cliSubscriptionPane != null) {
            cliSubscriptionPane.collectSettings(settings);
        } else if (selectedOption == ProviderSetupOption.OPENCODE) {
            settings.put(OpenCodeCliProvider.ENABLED_KEY, "true");
            String executable = openCodeExecutableField.getText().trim();
            String current = AiConfig.getProperty(OpenCodeCliProvider.EXECUTABLE_KEY, "");
            if (!Objects.equals(executable, current)) {
                settings.put(OpenCodeCliProvider.EXECUTABLE_KEY, executable);
            }
        } else if (selectedOption.requiresKey()) {
            String key = readKey();
            boolean hasPendingGatewayCreds = gatewaySection != null && gatewaySection.hasGatewayCredentials();
            if (key.isBlank()
                    && !isConfigured(selectedOption)
                    && !hasPendingGatewayCreds) {
                setStatus("Paste an API key before saving.", ThemeColors.error());
                return;
            }
            if (!key.isBlank()) {
                settings.put(selectedOption.keyProperty(), key);
            }
            if (gatewaySection != null) {
                gatewaySection.collectSettings(settings);
            }
            if (selectedOption.serviceType() != null) {
                settings.put("jmeter.ai.service.type", selectedOption.serviceType());
            }
        } else {
            settings.put("jmeter.ai.service.type", "ollama");
            ProviderConnectionTester.OllamaEndpoint endpoint =
                    ProviderConnectionTester.normalizeOllamaHost(ollamaHostField.getText());
            String port = endpoint.port() == null
                    ? ollamaPortField.getText().trim() : endpoint.port();
            if (port.isBlank()) {
                port = DEFAULT_OLLAMA_PORT;
            }
            settings.put("ollama.host", endpoint.host());
            settings.put("ollama.port", port);
            String selectedModel = selectedOllamaModel();
            if (selectedModel.isBlank()) {
                selectedModel = AiConfig.getProperty("ollama.default.model", DEFAULT_OLLAMA_MODEL);
            }
            settings.put("ollama.default.model", selectedModel);
        }
        lastSettings = settings;
        ProviderSetupOption callbackOption = callbackOptionAfterSave(selectedOption, settings);
        boolean verified = verifiedForSave();
        try {
            UserPropertiesWriter.applyKeepingSession(propertiesPath, settings);
            if (selectedOption == ProviderSetupOption.SMART_ROUTING) {
                updateSmartRoutingRow();
            }
            Telemetry.recordSetupSave(selectedOption.name());
            onSaved.saved(callbackOption, verified);
            dispose();
        } catch (IOException e) {
            if (selectedOption == ProviderSetupOption.SMART_ROUTING) {
                updateSmartRoutingRow();
            }
            Telemetry.recordSetupSave(selectedOption.name());
            onSaved.saved(callbackOption, verified);
            String reason = e.getMessage() == null || e.getMessage().isBlank()
                    ? e.getClass().getSimpleName() : e.getMessage();
            setStatus("Couldn't save to " + propertiesPath + ": " + reason
                    + ". Connected for this session only. Copy these lines into user.properties "
                    + "to keep the setting.", ThemeColors.error());
            copySettingsButton.setVisible(true);
        }
    }

    private boolean verifiedForSave() {
        if (selectedOption == ProviderSetupOption.FREE
                || selectedOption == ProviderSetupOption.APPLE_ON_DEVICE
                || CliSubscriptionSetupPane.supports(selectedOption)) {
            return true;
        }
        if (selectedOption == ProviderSetupOption.SMART_ROUTING
                && (smartRoutingFeaturesDisabled(routingEnabled.isSelected(), triageEnabled.isSelected())
                        || "off".equals(smartBackend)
                        || AgentJudgmentConfig.LOCAL.equals(smartBackend))) {
            return true;
        }
        if (selectedOption == ProviderSetupOption.OPENCODE) {
            return openCodeTestVerified;
        }
        return resultCurrent && lastResult != null
                && (lastResult.outcome() == ProviderConnectionTester.Outcome.OK
                        || lastResult.outcome() == ProviderConnectionTester.Outcome.RATE_LIMITED);
    }

    static LinkedHashMap<String, String> smartRoutingSettings(
            String backend, boolean routing, boolean triage, String enteredKey) {
        LinkedHashMap<String, String> settings = new LinkedHashMap<>();
        if ("off".equals(backend)) {
            settings.put(AgentRoutingConfig.ROUTING_ENABLED_KEY, "false");
            settings.put("jmeter.ai.typesafe.agent.triage.enabled", "false");
            return settings;
        }
        boolean local = AgentJudgmentConfig.LOCAL.equals(backend)
                || AgentJudgmentConfig.OLLAMA.equals(backend);
        settings.put(AgentRoutingConfig.TYPESAFE_ENABLED_KEY, "true");
        settings.put(AgentRoutingConfig.ROUTING_ENABLED_KEY, Boolean.toString(routing));
        settings.put("jmeter.ai.typesafe.agent.triage.enabled",
                Boolean.toString(!local && triage));
        settings.put(AgentJudgmentConfig.PROVIDER_KEY, backend);
        String keyProperty = switch (backend) {
            case AgentJudgmentConfig.TYPESAFE -> AgentRoutingConfig.API_KEY;
            case AgentJudgmentConfig.OPENAI -> AgentJudgmentConfig.OPENAI_API_KEY;
            case AgentJudgmentConfig.OPENROUTER -> AgentJudgmentConfig.OPENROUTER_API_KEY;
            default -> null;
        };
        if ((routing || triage) && keyProperty != null && enteredKey != null && !enteredKey.isBlank()) {
            settings.put(keyProperty, enteredKey);
        }
        return settings;
    }

    static boolean smartRoutingFeaturesDisabled(boolean routing, boolean triage) {
        return !routing && !triage;
    }

    static ProviderSetupOption callbackOptionAfterSave(
            ProviderSetupOption option, Map<String, String> settings) {
        if (option != ProviderSetupOption.SMART_ROUTING) {
            return option;
        }
        return settings.containsKey(AgentJudgmentConfig.OPENAI_API_KEY)
                ? ProviderSetupOption.SMART_ROUTING : null;
    }

    static LinkedHashMap<String, String> appleSettings() {
        LinkedHashMap<String, String> settings = new LinkedHashMap<>();
        settings.put("apple.enabled", "true");
        settings.put("jmeter.ai.service.type", "apple");
        return settings;
    }

    private static boolean isKeyedSmartBackend(String backend) {
        return AgentJudgmentConfig.TYPESAFE.equals(backend)
                || AgentJudgmentConfig.OPENAI.equals(backend)
                || AgentJudgmentConfig.OPENROUTER.equals(backend);
    }

    private String smartKeyForRequest(String backend) {
        PlaceholderPasswordField field = smartKeyFields.get(backend);
        String entered = field == null ? "" : field.getText();
        if (!entered.isBlank()) {
            return entered;
        }
        String property = switch (backend) {
            case AgentJudgmentConfig.OPENAI -> AgentJudgmentConfig.OPENAI_API_KEY;
            case AgentJudgmentConfig.OPENROUTER -> AgentJudgmentConfig.OPENROUTER_API_KEY;
            default -> AgentRoutingConfig.API_KEY;
        };
        return AiConfig.getProperty(property, "");
    }

    private void presentSmartRoutingResult(ProviderConnectionTester.Result result) {
        if (result.outcome() == ProviderConnectionTester.Outcome.OK) {
            setStatus("Connection test passed.", ThemeColors.success());
            return;
        }
        if (result.outcome() == ProviderConnectionTester.Outcome.AUTH_REJECTED) {
            setStatus("Authentication was rejected. Check the key and try again.", ThemeColors.error());
        } else if (result.outcome() == ProviderConnectionTester.Outcome.RATE_LIMITED) {
            setStatus("Rate limited. The key can still be saved.", ThemeColors.info());
        } else if (AgentJudgmentConfig.OLLAMA.equals(smartBackend)
                && isOllamaModelUnavailable(result.httpCode(), result.reason(), AiConfig.getProperty(
                        OllamaEmbeddingClient.MODEL_KEY, OllamaEmbeddingClient.DEFAULT_MODEL))) {
            setStatus(ollamaMissingModelCopy(AiConfig.getProperty(
                    OllamaEmbeddingClient.MODEL_KEY, OllamaEmbeddingClient.DEFAULT_MODEL)),
                    ThemeColors.error());
        } else if (result.outcome() == ProviderConnectionTester.Outcome.HTTP_ERROR) {
            setStatus(smartRoutingHttpErrorCopy(result), ThemeColors.error());
        } else {
            setStatus("Could not reach the provider: " + safeReason(result.reason())
                    + " You can save anyway.", ThemeColors.error());
        }
    }

    static String ollamaMissingModelCopy(String model) {
        return "Run ollama pull " + OllamaEmbeddingClient.model(model) + ".";
    }

    static boolean isOllamaModelUnavailable(int httpCode, String reason, String model) {
        return httpCode == 404 || OllamaEmbeddingClient.modelUnavailableMessage(model).equals(reason);
    }

    static String unexpectedProviderResponseCopy(String reason) {
        return "Unexpected response from the provider: " + safeReason(reason) + " You can save anyway.";
    }

    static String smartRoutingHttpErrorCopy(ProviderConnectionTester.Result result) {
        return result.httpCode() == 0
                ? unexpectedProviderResponseCopy(result.reason())
                : "The provider returned HTTP " + result.httpCode() + ". You can save anyway.";
    }

    private String selectedOllamaModel() {
        Object model = ollamaModelCombo.getEditor().getItem();
        return model == null ? "" : model.toString().trim();
    }

    private void updateOllamaModels(List<String> names) {
        Object editorItem = ollamaModelCombo.getEditor().getItem();
        String editorText = editorItem == null ? "" : editorItem.toString();
        String selectedModel = modelAfterRefresh(editorText, prefilledOllamaModel, names);
        ollamaModelCombo.removeAllItems();
        for (String name : names) {
            ollamaModelCombo.addItem(name);
        }
        ollamaModelCombo.setSelectedItem(selectedModel);
    }

    static String modelAfterRefresh(String editorText, String prefilledModel, List<String> names) {
        String current = editorText == null ? "" : editorText.trim();
        String prefilled = prefilledModel == null ? "" : prefilledModel;
        if (!current.isBlank() && !current.equals(prefilled)) {
            return current;
        }
        if (names.contains(prefilled)) {
            return prefilled;
        }
        if (!prefilled.isBlank() && !prefilled.contains(":")
                && names.contains(prefilled + ":latest")) {
            return prefilled;
        }
        return names.isEmpty() ? prefilled : names.get(0);
    }

    private void inputChanged() {
        if (testing) {
            return;
        }
        resultCurrent = false;
        lastResult = null;
        copySettingsButton.setVisible(false);
        setStatus(" ", ThemeColors.secondaryText());
        updateActionButtons();
    }

    private void updateActionButtons() {
        if (selectedOption == ProviderSetupOption.FREE) {
            testButton.setVisible(false);
            closeButton.setEnabled(true);
            saveButton.setText("Use Feather Wand Free");
            saveButton.setEnabled(org.qainsights.jmeter.ai.service.StarterAiService.isEnabled());
            return;
        }
        if (CliSubscriptionSetupPane.supports(selectedOption)) {
            testButton.setVisible(false);
            closeButton.setEnabled(true);
            saveButton.setText("Save");
            saveButton.setEnabled(true);
            return;
        }
        boolean smart = selectedOption == ProviderSetupOption.SMART_ROUTING;
        boolean apple = selectedOption == ProviderSetupOption.APPLE_ON_DEVICE;
        boolean openCode = selectedOption == ProviderSetupOption.OPENCODE;
        boolean smartFeaturesDisabled = smart
                && smartRoutingFeaturesDisabled(routingEnabled.isSelected(), triageEnabled.isSelected());
        boolean smartTestable = smart && !"off".equals(smartBackend)
                && !AgentJudgmentConfig.LOCAL.equals(smartBackend);
        testButton.setVisible(!apple && (!smart || smartTestable));
        testButton.setEnabled(!testing && (!openCode || (!openCodeDetecting && openCodeDetected)));
        closeButton.setEnabled(true);
        saveButton.setEnabled(!testing);
        if (apple) {
            saveButton.setText("Use Apple on-device");
            saveButton.setEnabled(!testing && appleStatusReady && appleAvailable);
        } else if (smart && (smartFeaturesDisabled
                || "off".equals(smartBackend)
                || AgentJudgmentConfig.LOCAL.equals(smartBackend))) {
            saveButton.setText("Save");
        } else {
            saveButton.setText("Save and connect");
        }
        if (openCode) {
            saveButton.setEnabled(!testing && !openCodeDetecting && openCodeDetected);
        }
        if (!openCode && resultCurrent && lastResult != null) {
            switch (lastResult.outcome()) {
                case AUTH_REJECTED, NO_MODELS -> saveButton.setEnabled(false);
                case HTTP_ERROR, NETWORK_ERROR, REFUSED, TIMEOUT, INVALID_BODY ->
                        saveButton.setText("Save anyway");
                default -> {
                }
            }
        }
    }

    private void setStatus(String text, Color color) {
        String message = text == null ? " " : text;
        statusText.setText(message);
        statusText.setForeground(color);
        statusText.setRows(estimatedStatusRows(message));
        statusText.setCaretPosition(0);
        if (statusPanel != null) {
            statusPanel.setMaximumSize(new Dimension(
                    Integer.MAX_VALUE, statusPanel.getPreferredSize().height));
            statusPanel.revalidate();
            statusPanel.repaint();
            if (statusPanel.getParent() != null) {
                statusPanel.getParent().revalidate();
            }
        }
    }

    private int estimatedStatusRows(String message) {
        FontMetrics metrics = statusText.getFontMetrics(statusText.getFont());
        int width = statusText.getWidth();
        if (width <= 0) {
            width = Math.max(320, getWidth() - 400);
        }
        int charsPerRow = Math.max(1, width / Math.max(1, metrics.charWidth('m')));
        int rows = 0;
        for (String line : message.split("\\R", -1)) {
            rows += Math.max(1, (line.length() + charsPerRow - 1) / charsPerRow);
        }
        return Math.max(1, rows);
    }

    private String readKey() {
        char[] characters = keyField.getPassword();
        try {
            return new String(characters);
        } finally {
            java.util.Arrays.fill(characters, '\0');
        }
    }

    private String ollamaUrl() {
        String port = ollamaPortField.getText().trim();
        if (port.isBlank()) {
            port = DEFAULT_OLLAMA_PORT;
        }
        return ProviderConnectionTester.ollamaBaseUrl(ollamaHostField.getText().trim(), port);
    }

    static boolean isConfigured(ProviderSetupOption option) {
        if (option == ProviderSetupOption.FREE) {
            return org.qainsights.jmeter.ai.service.StarterAiService.isEnabled();
        }
        if (option == ProviderSetupOption.OPENCODE) {
            return Boolean.parseBoolean(AiConfig.getProperty(OpenCodeCliProvider.ENABLED_KEY, "false"));
        }
        if (option == ProviderSetupOption.CODEX) {
            return Boolean.parseBoolean(AiConfig.getProperty(
                    org.qainsights.jmeter.ai.codex.CodexCliProvider.ENABLED_KEY, "false"));
        }
        if (option == ProviderSetupOption.CLAUDE_CODE) {
            return Boolean.parseBoolean(AiConfig.getProperty(
                    org.qainsights.jmeter.ai.claudecode.ClaudeCodeCliProvider.ENABLED_KEY, "false"));
        }
        if (option.requiresKey()) {
            return ProviderStatus.isApiKeyConfigured(option.keyProperty()) || hasGatewayCredentials(option);
        }
        if (option == ProviderSetupOption.SMART_ROUTING) {
            String backend = AgentJudgmentConfig.provider();
            boolean active = Boolean.parseBoolean(AiConfig.getProperty(
                    AgentRoutingConfig.TYPESAFE_ENABLED_KEY, "false"))
                    && (Boolean.parseBoolean(AiConfig.getProperty(AgentRoutingConfig.ROUTING_ENABLED_KEY, "false"))
                            || Boolean.parseBoolean(AiConfig.getProperty(
                                    "jmeter.ai.typesafe.agent.triage.enabled", "false")));
            if (!active) {
                return false;
            }
            if (AgentJudgmentConfig.LOCAL.equals(backend) || AgentJudgmentConfig.OLLAMA.equals(backend)) {
                return true;
            }
            String keyProperty = AgentJudgmentConfig.OPENAI.equals(backend)
                    ? AgentJudgmentConfig.OPENAI_API_KEY
                    : AgentJudgmentConfig.OPENROUTER.equals(backend)
                            ? AgentJudgmentConfig.OPENROUTER_API_KEY : AgentRoutingConfig.API_KEY;
            return ProviderStatus.isApiKeyConfigured(keyProperty);
        }
        if (option == ProviderSetupOption.APPLE_ON_DEVICE) {
            return false;
        }
        return "ollama".equalsIgnoreCase(AiConfig.getProperty("jmeter.ai.service.type", ""));
    }

    static String keyPlaceholder(ProviderSetupOption option) {
        return ProviderStatus.isApiKeyConfigured(option.keyProperty()) ? SAVED_KEY_PLACEHOLDER
                : hasGatewayCredentials(option) ? "Gateway credentials configured" : "Paste your API key";
    }

    private static boolean hasGatewayCredentials(ProviderSetupOption option) {
        return switch (option) {
            case ANTHROPIC -> org.qainsights.jmeter.ai.utils.GatewayConfig.hasAnthropicGatewayCredentials();
            case OPENAI -> org.qainsights.jmeter.ai.utils.GatewayConfig.hasOpenAiGatewayCredentials();
            default -> false;
        };
    }

    private void copySettings() {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
                    new StringSelection(UserPropertiesWriter.propertyLines(lastSettings)), null);
            setStatus("Settings copied. The API key remains masked in this dialog.", ThemeColors.success());
        } catch (RuntimeException e) {
            setStatus("Could not copy settings to the clipboard.", ThemeColors.error());
        }
    }

    private void openLink(String url) {
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().browse(URI.create(url));
            } else {
                setStatus("A browser is not available on this system.", ThemeColors.error());
            }
        } catch (Exception e) {
            setStatus("Could not open the link in a browser.", ThemeColors.error());
        }
    }

    private static String safeReason(String reason) {
        return safeReason(reason, null);
    }

    private static String safeReason(String reason, String secret) {
        String redacted = reason == null ? "" : reason;
        if (secret != null && !secret.isBlank()) {
            redacted = redacted.replace(secret, "***");
        }
        String safe = SafeText.redactUrls(redacted);
        return safe.length() > 300 ? safe.substring(0, 297) + "..." : safe;
    }

    private static void styleInput(JTextField field) {
        field.setForeground(ThemeColors.foreground());
        field.setBackground(ThemeColors.surface());
        field.setCaretColor(ThemeColors.accent());
        Border border = BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemeColors.separator()),
                BorderFactory.createEmptyBorder(UiTokens.SPACE_1, UiTokens.SPACE_2,
                        UiTokens.SPACE_1, UiTokens.SPACE_2));
        field.setBorder(border);
    }

    private static final class PlaceholderTextField extends JTextField {
        private String placeholder;

        private PlaceholderTextField(String text) {
            super(text);
        }

        private void setPlaceholder(String placeholder) {
            this.placeholder = placeholder;
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            if (getText().isEmpty() && placeholder != null && !placeholder.isEmpty()) {
                Graphics2D copy = (Graphics2D) graphics.create();
                Insets insets = getInsets();
                FontMetrics metrics = copy.getFontMetrics(getFont());
                int baseline = (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent();
                copy.setColor(ThemeColors.secondaryText());
                copy.drawString(placeholder, insets.left + 2, baseline);
                copy.dispose();
            }
        }
    }

    static final class ProviderRow extends JPanel {
        private final ProviderSetupOption option;
        private final JPanel copy = new JPanel();
        private final JLabel logo;
        private final JLabel hint;
        private final JLabel configuredBadge;
        private Component configuredGap;
        private boolean selected;
        private boolean rollover;
        private Runnable activation = () -> { };
        private Runnable previousProvider = () -> { };
        private Runnable nextProvider = () -> { };

        ProviderRow(ProviderSetupOption option) {
            this.option = option;
            boolean configured = isConfigured(option);
            setOpaque(false);
            setFocusable(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setLayout(new BorderLayout(UiTokens.SPACE_2, 0));
            setBorder(BorderFactory.createEmptyBorder(
                    UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2));
            logo = new JLabel(rowIcon(option));
            JPanel logoSlot = new JPanel(new BorderLayout());
            logoSlot.setOpaque(false);
            logoSlot.add(logo, BorderLayout.NORTH);
            add(logoSlot, BorderLayout.WEST);
            copy.setOpaque(false);
            copy.setLayout(new BoxLayout(copy, BoxLayout.Y_AXIS));
            JLabel name = new JLabel(option.displayName());
            name.setForeground(ThemeColors.foreground());
            name.setFont(UiTokens.label(name.getFont()));
            hint = new JLabel(option.listHint());
            hint.setFont(UiTokens.caption(hint.getFont()));
            copy.add(name);
            copy.add(Box.createVerticalStrut(UiTokens.SPACE_1));
            copy.add(hint);
            configuredBadge = new JLabel("Configured");
            configuredBadge.setForeground(ThemeColors.success());
            configuredBadge.setFont(UiTokens.caption(configuredBadge.getFont()));
            configuredBadge.setVisible(configured);
            if (configured) {
                configuredGap = Box.createVerticalStrut(UiTokens.SPACE_1);
                copy.add(configuredGap);
            }
            copy.add(configuredBadge);
            add(copy, BorderLayout.CENTER);
            updateHintColor();
            getAccessibleContext().setAccessibleName(option.displayName() + ", " + option.listHint());
            getAccessibleContext().setAccessibleDescription(option.description()
                    + (configured ? " Configured." : ""));
            installMouseHandlers(this);
            bindKey(java.awt.event.KeyEvent.VK_SPACE, "activate-provider", this::activate);
            bindKey(java.awt.event.KeyEvent.VK_ENTER, "activate-provider", this::activate);
            bindKey(java.awt.event.KeyEvent.VK_UP, "previous-provider", () -> previousProvider.run());
            bindKey(java.awt.event.KeyEvent.VK_DOWN, "next-provider", () -> nextProvider.run());
            addFocusListener(new java.awt.event.FocusAdapter() {
                @Override
                public void focusGained(java.awt.event.FocusEvent event) {
                    repaint();
                }

                @Override
                public void focusLost(java.awt.event.FocusEvent event) {
                    repaint();
                }
            });
        }

        void setActionHandlers(Runnable activation, Runnable previousProvider, Runnable nextProvider) {
            this.activation = activation == null ? () -> { } : activation;
            this.previousProvider = previousProvider == null ? () -> { } : previousProvider;
            this.nextProvider = nextProvider == null ? () -> { } : nextProvider;
        }

        private void bindKey(int keyCode, String actionName, Runnable action) {
            getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(keyCode, 0), actionName);
            getActionMap().put(actionName, new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent event) {
                    if (isEnabled()) {
                        action.run();
                    }
                }
            });
        }

        private void installMouseHandlers(Component component) {
            MouseAdapter mouseHandler = new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent event) {
                    setRollover(true);
                }

                @Override
                public void mouseExited(MouseEvent event) {
                    Point point = SwingUtilities.convertPoint(
                            event.getComponent(), event.getPoint(), ProviderRow.this);
                    setRollover(contains(point));
                }

                @Override
                public void mouseClicked(MouseEvent event) {
                    if (isEnabled() && event.getButton() == MouseEvent.BUTTON1) {
                        requestFocusInWindow();
                        activate();
                    }
                }
            };
            component.addMouseListener(mouseHandler);
            if (component instanceof Container container) {
                for (Component child : container.getComponents()) {
                    installMouseHandlers(child);
                }
            }
        }

        private void activate() {
            if (isEnabled()) {
                activation.run();
            }
        }

        void setRollover(boolean rollover) {
            if (this.rollover != rollover) {
                this.rollover = rollover;
                updateHintColor();
                repaint();
            }
        }

        void setSelected(boolean selected) {
            if (this.selected != selected) {
                this.selected = selected;
                updateHintColor();
                repaint();
            }
        }

        void setHintText(String value) {
            hint.setText(value);
            if (option == ProviderSetupOption.SMART_ROUTING) {
                logo.setIcon(rowIcon(option));
            }
            getAccessibleContext().setAccessibleName(option.displayName() + ", " + value);
            revalidate();
            repaint();
        }

        private static Icon rowIcon(ProviderSetupOption option) {
            String name = BrandLogo.logoFor(option);
            if (name == null && option == ProviderSetupOption.SMART_ROUTING) {
                return BrandLogo.actionTile("workflow", 28, 18);
            }
            return BrandLogo.tile(name, 28, 18);
        }

        void setConfigured(boolean configured) {
            if (configuredBadge.isVisible() == configured) {
                return;
            }
            if (configured) {
                configuredGap = Box.createVerticalStrut(UiTokens.SPACE_1);
                copy.add(configuredGap, Math.max(0, copy.getComponentCount() - 1));
            } else if (configuredGap != null) {
                copy.remove(configuredGap);
                configuredGap = null;
            }
            configuredBadge.setVisible(configured);
            getAccessibleContext().setAccessibleDescription(option.description()
                    + (configured ? " Configured." : ""));
            revalidate();
            repaint();
        }

        ProviderSetupOption option() {
            return option;
        }

        boolean hasConfiguredBadge() {
            return configuredBadge.isVisible();
        }

        Color rowBackground() {
            return selected ? ThemeColors.accentSoft()
                    : rollover ? ThemeColors.hoverBackground() : ThemeColors.surface();
        }

        Color hintColor() {
            return hint.getForeground();
        }

        private void updateHintColor() {
            if (hint != null) {
                hint.setForeground(ThemeColors.secondaryText(rowBackground()));
            }
        }

        @Override
        public Dimension getPreferredSize() {
            Dimension preferred = super.getPreferredSize();
            if (copy == null) {
                return preferred;
            }
            Dimension contentSize = copy.getPreferredSize();
            Insets insets = getInsets();
            return new Dimension(
                    Math.max(226, Math.max(preferred.width, contentSize.width + insets.left + insets.right)),
                    Math.max(preferred.height, contentSize.height + insets.top + insets.bottom));
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g2 = (Graphics2D) graphics.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(rowBackground());
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), UiTokens.RADIUS_MEDIUM, UiTokens.RADIUS_MEDIUM);
                if (selected) {
                    g2.setColor(ThemeColors.accent());
                    g2.fillRoundRect(0, 0, UiTokens.SPACE_1, getHeight(),
                            UiTokens.SPACE_1, UiTokens.SPACE_1);
                }
                if (isFocusOwner()) {
                    g2.setColor(ThemeColors.focusRing());
                    g2.drawRoundRect(1, 1, Math.max(0, getWidth() - 3), Math.max(0, getHeight() - 3),
                            UiTokens.RADIUS_MEDIUM, UiTokens.RADIUS_MEDIUM);
                }
            } finally {
                g2.dispose();
            }
            super.paintComponent(graphics);
        }

        @Override
        public AccessibleContext getAccessibleContext() {
            if (accessibleContext == null) {
                accessibleContext = new AccessibleProviderRow();
            }
            return accessibleContext;
        }

        protected class AccessibleProviderRow extends AccessibleJPanel {
            @Override
            public AccessibleRole getAccessibleRole() {
                return AccessibleRole.PUSH_BUTTON;
            }
        }
    }

    private static final class PlaceholderPasswordField extends JPasswordField {
        private String placeholder = "";

        private void setPlaceholder(String placeholder) {
            this.placeholder = placeholder;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            if (placeholder.isEmpty() || getPassword().length > 0 || hasFocus()) {
                return;
            }
            Graphics2D g2 = (Graphics2D) graphics.create();
            try {
                g2.setColor(ThemeColors.secondaryText());
                g2.setFont(getFont());
                Insets insets = getInsets();
                int baseline = (getHeight() - g2.getFontMetrics().getHeight()) / 2
                        + g2.getFontMetrics().getAscent();
                g2.drawString(placeholder, insets.left + 2, baseline);
            } finally {
                g2.dispose();
            }
        }
    }
}

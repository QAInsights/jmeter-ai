package org.qainsights.jmeter.ai.gui;

import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.MainFrame;
import org.apache.jmeter.gui.util.JMeterToolBar;
import com.google.genai.Client;
import org.qainsights.jmeter.ai.service.AiService;
import org.qainsights.jmeter.ai.service.AiServiceHolder;
import org.qainsights.jmeter.ai.service.GrokAiService;
import org.qainsights.jmeter.ai.service.OpenRouterAiService;
import org.qainsights.jmeter.ai.service.MetaMuseAiService;
import org.qainsights.jmeter.ai.service.BedrockAiService;
import org.qainsights.jmeter.ai.service.CodexAiService;
import org.qainsights.jmeter.ai.service.ClaudeCodeAiService;
import org.qainsights.jmeter.ai.service.OpenCodeAiService;
import org.qainsights.jmeter.ai.apple.AppleFoundationHelper;
import org.qainsights.jmeter.ai.service.AppleFoundationAiService;
import org.qainsights.jmeter.ai.service.OpenAiService;
import org.qainsights.jmeter.ai.service.ClaudeService;
import org.qainsights.jmeter.ai.service.OllamaAiService;
import org.qainsights.jmeter.ai.service.DeepseekAiService;
import org.qainsights.jmeter.ai.service.GoogleAiService;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.qainsights.jmeter.ai.utils.GatewayConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.Objects;

public class AiMenuItem extends JMenuItem implements ActionListener {
    private static final Logger log = LoggerFactory.getLogger(AiMenuItem.class);
    static final String OPEN_LABEL = "Open Feather Wand";
    private static final Action ai = new AI();
    private static volatile AiMenuItem liveInstance;
    private AiChatPanel currentChatPanel;
    private FeatherWandWindow chatWindow;
    private final JComponent parent;
    private Icon icon;

    public AiMenuItem(JComponent parent) {
        super(ai);
        liveInstance = this;
        this.parent = parent;
        addActionListener(this);
        addHierarchyListener(event -> {
            if ((event.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing()) {
                setText(panelLabel());
            }
        });
        addToolbarIcon();

        // Initialize the JSR223 context menu
        try {
            // Create AI service for the context menu based on JMeter properties
            String aiServiceType = AiConfig.getProperty("jmeter.ai.service.type", "openai");
            AiService aiService = createAiService(aiServiceType);

            if (aiService != null) {
                JSR223ContextMenu.initialize(aiService);
                log.info("Initialized JSR223 context menu with {} service", aiServiceType);
            } else {
                log.info("No AI provider configured; JSR223 AI refactor menu stays disabled until JMeter restarts with one set");
                // Still initialize context menu, but it will show the disabled state
                JSR223ContextMenu.initialize(null);
            }

            org.qainsights.jmeter.ai.extract.ExtractThisMenu.install();
            org.qainsights.jmeter.ai.param.ParameterizeThisMenu.install();

            // Add tree selection listener to detect when components are selected in JMeter
            // tree
            addTreeSelectionListener();
        } catch (Exception e) {
            log.error("Failed to initialize JSR223 context menu", e);
        }
    }

    /**
     * Creates an appropriate AI service based on configuration
     * 
     * @param serviceType the type of AI service to create
     * @return the AI service instance, or null if configuration is invalid
     */
    static AiService createAiService(String serviceType) {
        try {
            if ("openai".equalsIgnoreCase(serviceType)) {
                // Check if OpenAI API key is configured
                String apiKey = AiConfig.getProperty("openai.api.key", "");
                String model = AiConfig.getProperty("openai.default.model", OpenAiService.DEFAULT_MODEL);
                boolean apiKeyOk = apiKey != null && !apiKey.isEmpty() && !apiKey.equals("YOUR_API_KEY");
                if ((apiKeyOk || GatewayConfig.hasOpenAiGatewayCredentials())
                        && model != null && !model.isEmpty()) {
                    return new OpenAiService();
                }
            } else if ("anthropic".equalsIgnoreCase(serviceType)) {
                // Check if Anthropic API key is configured
                String apiKey = AiConfig.getProperty("anthropic.api.key", "");
                String model = firstConfigured(
                        AiConfig.getProperty("anthropic.default.model", ""),
                        AiConfig.getProperty("claude.default.model", ""),
                        AiConfig.getProperty("anthropic.model", "claude-sonnet-4-6"));
                boolean apiKeyOk = apiKey != null && !apiKey.isEmpty() && !apiKey.equals("YOUR_API_KEY");
                if ((apiKeyOk || GatewayConfig.hasAnthropicGatewayCredentials())
                        && model != null && !model.isEmpty()) {
                    return new ClaudeService();
                }
            } else if ("ollama".equalsIgnoreCase(serviceType)) {
                String model = AiConfig.getProperty("ollama.default.model", "llama3.1");
                if (model != null && !model.isEmpty()) {
                    return new OllamaAiService();
                }
            } else if ("deepseek".equalsIgnoreCase(serviceType)) {
                String apiKey = AiConfig.getProperty("deepseek.api.key", "");
                String model = AiConfig.getProperty("deepseek.default.model", "deepseek-chat");
                if (apiKey != null && !apiKey.isEmpty() && !apiKey.equals("YOUR_API_KEY")
                        && model != null && !model.isEmpty()) {
                    return new DeepseekAiService();
                }
            } else if ("google".equalsIgnoreCase(serviceType)) {
                String apiKey = AiConfig.getProperty("google.api.key", "");
                String model = AiConfig.getProperty("google.default.model", GoogleAiService.DEFAULT_MODEL);
                if (apiKey != null && !apiKey.isEmpty() && !apiKey.equals("YOUR_GOOGLE_API_KEY")
                        && !apiKey.equals("YOUR_API_KEY") && model != null && !model.isEmpty()) {
                    Client googleClient = Client.builder().apiKey(apiKey).build();
                    return new GoogleAiService(googleClient);
                }
            } else if ("apple".equalsIgnoreCase(serviceType)) {
                boolean enabled = Boolean.parseBoolean(AiConfig.getProperty("apple.enabled", "true"));
                if (enabled && AppleFoundationHelper.status().isAvailable()) {
                    return new AppleFoundationAiService();
                }
            }
        } catch (Exception e) {
            log.error("Error creating AI service", e);
        }
        return null;
    }

    private static String firstConfigured(String... values) {
        for (String value : values) {
            if (value != null && !value.isEmpty()) {
                return value;
            }
        }
        return "";
    }

    public static ImageIcon getButtonIcon(int pixelSize) {
        String sizedImage = String.format("/org/qainsights/jmeter/ai/featherwand-%dx%d.png", pixelSize, pixelSize);
        return new ImageIcon(Objects.requireNonNull(AiMenuItem.class.getResource(sizedImage)));
    }

    private void addToolbarIcon() {
        GuiPackage instance = GuiPackage.getInstance();
        if (instance != null) {
            final MainFrame mf = instance.getMainFrame();
            // Register the global toggle shortcut independently of the toolbar
            // search below, so the shortcut does not depend on toolbar discovery.
            SwingUtilities.invokeLater(() -> registerToggleShortcut(mf));
            SwingUtilities.invokeLater(() -> {
                log.debug("Searching for toolbar ... ");
                ComponentFinder.whenFound(mf, JMeterToolBar.class, 500, 120, toolbar -> {
                    int pos = getPositionForIcon(toolbar.getComponents());
                    log.debug("validate rootPos: " + String.valueOf(pos));
                    Component toolbarButton = getToolbarButton();
                    toolbarButton.setSize(toolbar.getComponent(pos).getSize());
                    toolbar.add(toolbarButton, pos);
                });
            });
        }
    }

    private JButton getToolbarButton() {
        JButton button = new JButton(getButtonIcon(22));
        button.getAccessibleContext().setAccessibleName("Feather Wand");
        button.setToolTipText(FeatherWandToolbar.toggleTooltip());
        button.addActionListener(this);
        button.setActionCommand(FeatherWandToolbar.TOGGLE_ACTION);
        return button;
    }

    /**
     * Registers Ctrl/⌘+Shift+A on the main frame so users can toggle the panel
     * without hunting for the toolbar icon. The former Alt+V works too. The
     * menus show the shortcut, and this root-pane binding handles it first.
     * Safe no-op when the root pane is missing.
     */
    private void registerToggleShortcut(MainFrame mainFrame) {
        if (mainFrame == null) {
            return;
        }
        FeatherWandToolbar.installToggleBinding(mainFrame.getRootPane(), this::toggleFromShortcut);
        FeatherWandToolbar.installViewBinding(mainFrame.getRootPane(), this::toggleViewFromShortcut);
        org.qainsights.jmeter.ai.gui.desktop.EnhancedUi.install(mainFrame, this::showSettings);
        CommandCenterController.install(
                mainFrame,
                this::commandCenterChatCommands,
                this::toggleFromShortcut,
                this::toggleViewFromShortcut);
    }

    private java.util.List<CommandPalette.Command> commandCenterChatCommands() {
        if (currentChatPanel != null) {
            AiChatPanel panel = currentChatPanel;
            return panel.paletteCommands().stream()
                    .map(cmd -> {
                        if (cmd.action() == null) {
                            return cmd;
                        }
                        Runnable original = cmd.action();
                        return new CommandPalette.Command(
                                cmd.title(),
                                cmd.shortcut(),
                                cmd.icon(),
                                () -> {
                                    if (!panel.isShowing()) {
                                        openAiChatPanel();
                                        SwingUtilities.invokeLater(original);
                                    } else {
                                        original.run();
                                    }
                                },
                                cmd.kind(),
                                cmd.category(),
                                cmd.aliases(),
                                cmd.elementClassName(),
                                cmd.elementAction(),
                                cmd.primaryAliases());
                    })
                    .toList();
        }
        javax.swing.JPopupMenu prefs = new javax.swing.JPopupMenu();
        prefs.add(PreferencesMenuBuilder.build(null));
        return CommandPalette.fromMenu(prefs);
    }

    /** Opens Settings over JMeter without opening the chat panel. */
    private void showSettings() {
        showSettings(null);
    }

    private void showSettings(SettingsDialog.Section section) {
        GuiPackage gui = GuiPackage.getInstance();
        if (gui == null || gui.getMainFrame() == null) {
            return;
        }
        // Creating the panel loads providers, models and sessions, which Settings does not need.
        if (currentChatPanel != null) {
            currentChatPanel.showSettings(gui.getMainFrame(), section);
        } else {
            SettingsLauncher.open(gui.getMainFrame(), section);
        }
    }

    private void toggleFromShortcut() {
        Telemetry.record(TelemetryFeature.PANEL_TOGGLE_SHORTCUT);
        openAiChatPanel();
    }

    private void toggleViewFromShortcut() {
        FeatherWandWindow window = chatWindow();
        if (window != null) {
            window.toggleView();
        }
    }

    private int getPositionForIcon(Component[] toolbarComponents) {
        int index = 0;
        for (Component item : toolbarComponents) {
            String itemClassName = item.getClass().getName();
            if (itemClassName.contains("javax.swing.JButton")) {
                String actionCommandText = ((JButton) item).getModel().getActionCommand();
                log.debug("Running for iteration: " + index + ", " + actionCommandText);
                if (actionCommandText != null && actionCommandText.equals("start")) {
                    break;
                }
            }
            index++;
        }
        return index;
    }

    @Override
    public void actionPerformed(ActionEvent e) {
        Telemetry.record(TelemetryFeature.PANEL_OPEN);
        log.debug("Clicked" + e.getActionCommand());
        try {
            log.info("Calling AI panel");
            openAiChatPanel();
        } catch (Exception err) {
            log.debug("Error while AI action performed: " + err);
        }
    }

    /** What choosing the chat entry in a menu does right now. */
    static String panelLabel() {
        AiMenuItem item = liveInstance;
        return item != null && item.currentChatPanel != null && item.currentChatPanel.isShowing()
                ? "Close Feather Wand" : OPEN_LABEL;
    }

    static void togglePanel() {
        AiMenuItem item = liveInstance;
        if (item != null) {
            Telemetry.record(TelemetryFeature.PANEL_OPEN);
            item.openAiChatPanel();
        }
    }

    static void toggleAgentView() {
        AiMenuItem item = liveInstance;
        if (item != null) {
            item.toggleViewFromShortcut();
        }
    }

    static void openSettings() {
        AiMenuItem item = liveInstance;
        if (item != null) {
            item.showSettings();
        }
    }

    static void openRecordSetup() {
        AiMenuItem item = liveInstance;
        if (item != null && item.ensureAiChatPanelOpen()) {
            item.currentChatPanel.openRecordSetup();
        }
    }

    static void startGuidedFirstRun() {
        AiMenuItem item = liveInstance;
        if (item != null && item.ensureAiChatPanelOpen()) {
            item.currentChatPanel.startGuidedFirstRun();
        }
    }

    public static void runInChat(String command) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> runInChat(command));
            return;
        }
        AiMenuItem item = liveInstance;
        if (item != null && item.ensureAiChatPanelOpen()) {
            item.currentChatPanel.runCommand(command);
        }
    }

    public static void prefillInChat(String prompt) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> prefillInChat(prompt));
            return;
        }
        AiMenuItem item = liveInstance;
        if (item != null && item.ensureAiChatPanelOpen()) {
            item.currentChatPanel.prefillPrompt(prompt);
        }
    }

    /** Opens the chat and asks {@code prompt}, shown there as {@code title}. */
    static void explainInChat(String title, String prompt) {
        AiMenuItem item = liveInstance;
        if (item != null && item.ensureAiChatPanelOpen()) {
            item.currentChatPanel.explain(title, prompt);
        }
    }

    static void parameterizationApplied() {
        AiMenuItem item = liveInstance;
        if (item != null && item.currentChatPanel != null) {
            item.currentChatPanel.setLastCommandType("PARAMETERIZE");
        }
    }

    /** Shows what the Workload Designer did in the chat. */
    static void showWorkloadResult(String result, boolean applied) {
        AiMenuItem item = liveInstance;
        if (item != null && item.ensureAiChatPanelOpen()) {
            item.currentChatPanel.showWorkloadResult(result, applied);
        }
    }

    /** True while the chat is replying or an agent is changing the plan. */
    static boolean isChatWorking() {
        AiMenuItem item = liveInstance;
        return item != null && item.currentChatPanel != null && item.currentChatPanel.isWorking();
    }

    /** Ask AI in the Workload Designer, which uses the model last picked in the chat even before the chat opens. */
    static java.util.function.Function<String, String> workloadAiCall() {
        AiMenuItem item = liveInstance;
        AiChatPanel panel = item == null ? null : item.currentChatPanel;
        if (item == null || panel != null && panel.wasOpened() && panel.getPickerModel() != null) {
            return sampleRowsAiCall(panel);
        }
        java.util.List<String> recent =
                org.qainsights.jmeter.ai.service.prefs.ModelSelectorPreferences.load().recents();
        if (recent.isEmpty()) {
            return sampleRowsAiCall(panel);
        }
        return prompt -> {
            java.util.function.Function<String, String> call =
                    CommandDispatcher.workloadAiCall(recent.get(0), item.chatOnEdt()::resolveAiService);
            if (call == null) {
                throw new IllegalArgumentException("Connect a provider in Feather Wand first.");
            }
            return call.apply(prompt);
        };
    }

    /** The chat holds the provider services. Building it takes a moment, so it waits until a service is needed. */
    private AiChatPanel chatOnEdt() {
        if (!SwingUtilities.isEventDispatchThread()) {
            try {
                SwingUtilities.invokeAndWait(this::chatWindow);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Ask AI was interrupted.", e);
            } catch (java.lang.reflect.InvocationTargetException e) {
                throw new IllegalStateException("Feather Wand could not start.", e.getCause());
            }
        } else {
            chatWindow();
        }
        return currentChatPanel;
    }

    static java.util.function.Function<String, String> sampleRowsAiCall() {
        AiMenuItem item = liveInstance;
        return sampleRowsAiCall(item == null ? null : item.currentChatPanel);
    }

    static java.util.function.Function<String, String> sampleRowsAiCall(AiChatPanel panel) {
        if (panel != null && panel.wasOpened()) {
            java.util.function.Function<String, String> selected =
                    CommandDispatcher.workloadAiCall(panel.getPickerModel(), panel::resolveAiService);
            if (selected != null) {
                return selected;
            }
        }
        AiService service = configuredSampleService(AiConfig.getProperty("jmeter.ai.service.type", "openai"));
        if (service != null) {
            service.setUsageStats(new org.qainsights.jmeter.ai.service.usage.UsageStats(
                    org.qainsights.jmeter.ai.service.usage.SpendLedger.getInstance()));
        }
        return service == null ? null : prompt -> {
            if (!org.qainsights.jmeter.ai.service.usage.SpendGuard.getInstance().permit()) {
                throw new IllegalStateException(
                        "Not sent: " + org.qainsights.jmeter.ai.agent.loop.AgentLoop.SPEND_LIMIT_NOTICE);
            }
            return service.generateResponse(java.util.List.of(prompt));
        };
    }

    static AiService configuredSampleService(String type) {
        AiService basic = createAiService(type);
        if (basic != null) {
            return basic;
        }
        AiServiceHolder holder = new AiServiceHolder();
        String model;
        switch (type.toLowerCase(java.util.Locale.ROOT)) {
            case "grok":
                if (!sampleApiKey("grok")) {
                    return null;
                }
                GrokAiService grok = new GrokAiService();
                holder.setGrokService(grok);
                model = "grok:" + grok.getCurrentModel();
                break;
            case "openrouter":
                if (!sampleApiKey("openrouter")) {
                    return null;
                }
                OpenRouterAiService openRouter = new OpenRouterAiService();
                holder.setOpenRouterService(openRouter);
                model = OpenRouterAiService.MODEL_PREFIX + openRouter.getCurrentModel();
                break;
            case "meta":
                if (!sampleApiKey("meta")) {
                    return null;
                }
                MetaMuseAiService meta = new MetaMuseAiService();
                holder.setMetaMuseService(meta);
                model = "meta:" + meta.getCurrentModel();
                break;
            case "bedrock":
                BedrockAiService bedrock = new BedrockAiService();
                holder.setBedrockService(bedrock);
                model = "bedrock:" + bedrock.getCurrentModel();
                break;
            case "codex":
                CodexAiService codex = new CodexAiService();
                if (!codex.getProvider().isEnabled()) {
                    return null;
                }
                holder.setCodexService(codex);
                model = "codex:" + codex.getCurrentModel();
                break;
            case "claude-code":
                ClaudeCodeAiService claudeCode = new ClaudeCodeAiService();
                if (!claudeCode.getProvider().isEnabled()) {
                    return null;
                }
                holder.setClaudeCodeService(claudeCode);
                model = "claude-code:" + claudeCode.getCurrentModel();
                break;
            case "opencode":
                OpenCodeAiService openCode = new OpenCodeAiService();
                if (!openCode.getProvider().isEnabled()) {
                    return null;
                }
                holder.setOpenCodeService(openCode);
                model = "opencode:" + openCode.getCurrentModel();
                break;
            default:
                return null;
        }
        return new AiResponseRouter(holder).resolveAiService(model);
    }

    private static boolean sampleApiKey(String provider) {
        String key = AiConfig.getProperty(provider + ".api.key", "");
        return !key.isBlank() && !key.startsWith("YOUR_");
    }

    private void openAiChatPanel() {
        FeatherWandWindow window = chatWindow();
        if (window != null) {
            window.toggle();
        }
    }

    private boolean ensureAiChatPanelOpen() {
        FeatherWandWindow window = chatWindow();
        return window != null && window.open();
    }

    private FeatherWandWindow chatWindow() {
        GuiPackage guiPackage = GuiPackage.getInstance();
        if (guiPackage == null || guiPackage.getMainFrame() == null) {
            return null;
        }
        if (chatWindow == null) {
            currentChatPanel = new AiChatPanel();
            chatWindow = new FeatherWandWindow(guiPackage.getMainFrame(), currentChatPanel,
                    this::toggleFromShortcut);
            log.info("Created new AI Chat Panel");
        }
        return chatWindow;
    }

    /**
     * Adds a tree selection listener to detect when components are selected in
     * JMeter tree.
     * This allows us to add context menus to JSR223 components when they're
     * selected.
     */
    private void addTreeSelectionListener() {
        try {
            GuiPackage guiPackage = GuiPackage.getInstance();
            if (guiPackage != null && guiPackage.getTreeListener() != null) {
                guiPackage.getTreeListener().getJTree().addTreeSelectionListener(e -> {
                    // Use SwingUtilities.invokeLater to avoid blocking the UI
                    SwingUtilities.invokeLater(() -> {
                        // Add context menu to the current JSR223 editor if one exists
                        JSR223ContextMenu.addContextMenuToCurrentEditor();
                    });
                });
                log.info("Added tree selection listener for JSR223 context menu");
            } else {
                log.warn("GuiPackage or TreeListener is null, context menu may not be added automatically");
            }
        } catch (Exception e) {
            log.error("Failed to add tree selection listener", e);
        }
    }
}

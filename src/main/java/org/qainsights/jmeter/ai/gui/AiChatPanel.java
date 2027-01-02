package org.qainsights.jmeter.ai.gui;

import java.awt.*;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.event.ActionEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.InputMethodEvent;
import java.awt.event.InputMethodListener;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.io.IOException;
import java.net.URI;
import java.text.AttributedCharacterIterator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.*;
import javax.swing.event.TreeModelEvent;
import javax.swing.event.TreeModelListener;
import javax.swing.text.JTextComponent;
import org.apache.jmeter.control.TransactionController;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.testelement.TestPlan;
import org.qainsights.jmeter.ai.agent.AgentRequestRouter;
import org.qainsights.jmeter.ai.agent.AgentReviewMode;
import org.qainsights.jmeter.ai.agent.JMeterAgent;
import org.qainsights.jmeter.ai.agent.TriageNotice;
import org.qainsights.jmeter.ai.apple.AppleFoundationHelper;
import org.qainsights.jmeter.ai.claudecode.ClaudeCodeCliProvider;
import org.qainsights.jmeter.ai.codex.CodexCliProvider;
import org.qainsights.jmeter.ai.gui.composer.ComposerToken;
import org.qainsights.jmeter.ai.gui.composer.LinkTokenFactory;
import org.qainsights.jmeter.ai.gui.composer.RichComposerPane;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsConfirm;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.gui.ds.DsMessage;
import org.qainsights.jmeter.ai.gui.ds.DsPill;
import org.qainsights.jmeter.ai.gui.theme.MotionTokens;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.gui.ds.DsToast;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.qainsights.jmeter.ai.utils.JMeterElementRequestHandler;
import org.qainsights.jmeter.ai.intellisense.CommandIntellisenseProvider;
import org.qainsights.jmeter.ai.intellisense.InputBoxIntellisense;
import org.qainsights.jmeter.ai.intellisense.JMeterElementIntellisenseProvider;
import org.qainsights.jmeter.ai.intellisense.JMeterElementNavigator;
import org.qainsights.jmeter.ai.service.prompts.NextStep;
import org.qainsights.jmeter.ai.service.AiService;
import org.qainsights.jmeter.ai.service.ProviderSetupOption;
import org.qainsights.jmeter.ai.service.ProviderStatus;
import org.qainsights.jmeter.ai.service.ClaudeService;
import org.qainsights.jmeter.ai.service.OllamaAiService;
import org.qainsights.jmeter.ai.service.DeepseekAiService;
import org.qainsights.jmeter.ai.service.GoogleAiService;
import org.qainsights.jmeter.ai.service.GrokAiService;
import org.qainsights.jmeter.ai.service.OpenRouterAiService;
import org.qainsights.jmeter.ai.service.OpenAiService;
import org.qainsights.jmeter.ai.service.MetaMuseAiService;
import org.qainsights.jmeter.ai.service.BedrockAiService;
import org.qainsights.jmeter.ai.service.AiServiceHolder;
import org.qainsights.jmeter.ai.cli.CliProviderException;
import org.qainsights.jmeter.ai.cli.SubscriptionCliProvider;
import org.qainsights.jmeter.ai.service.ClaudeCodeAiService;
import org.qainsights.jmeter.ai.service.CliSubscriptionAiService;
import org.qainsights.jmeter.ai.service.CodexAiService;
import org.qainsights.jmeter.ai.service.OpenCodeAiService;
import org.qainsights.jmeter.ai.opencode.OpenCodeCliProvider;
import org.qainsights.jmeter.ai.service.AppleFoundationAiService;
import org.qainsights.jmeter.ai.service.StarterAiService;
import org.qainsights.jmeter.ai.service.attach.Attachment;
import org.qainsights.jmeter.ai.service.attach.AttachmentMarkerParser;
import org.qainsights.jmeter.ai.service.attach.AttachmentRegistry;
import org.qainsights.jmeter.ai.service.attach.FileContentPreparer;
import org.qainsights.jmeter.ai.service.firstrun.FirstRunState;
import org.qainsights.jmeter.ai.service.firstrun.FirstRunTarget;
import org.qainsights.jmeter.ai.service.firstrun.FirstRunTools;
import org.qainsights.jmeter.ai.service.prefs.ModelSelectorPreferences;
import org.qainsights.jmeter.ai.service.session.ConversationSession;
import org.qainsights.jmeter.ai.service.session.ConversationStore;
import org.qainsights.jmeter.ai.service.session.ConversationTracker;
import org.qainsights.jmeter.ai.service.session.TestPlanContext;
import org.qainsights.jmeter.ai.agent.jmeter.PlanPreview;
import org.qainsights.jmeter.ai.service.usage.ContextEstimator;
import org.qainsights.jmeter.ai.service.usage.SpendGuard;
import org.qainsights.jmeter.ai.service.usage.SpendLedger;
import org.qainsights.jmeter.ai.service.usage.UsageStats;
import org.qainsights.jmeter.ai.service.reasoning.ModelCapabilityCatalog;
import org.qainsights.jmeter.ai.service.reasoning.ReasoningSettings;
import org.qainsights.jmeter.ai.smoke.SmokeRunEvents;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;
import org.qainsights.jmeter.ai.utils.Constants;
import org.qainsights.jmeter.ai.utils.Models;
import org.qainsights.jmeter.ai.utils.VersionUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URL;

/**
 * Panel for interacting with AI to generate and modify JMeter test plans.
 * This class has been refactored to improve composability, readability, and
 * reusability
 * by delegating responsibilities to specialized component classes.
 */
public class AiChatPanel
    extends JPanel
    implements PropertyChangeListener, CommandCallback
{

    enum WorkspaceView {
        AGENT("Agent"),
        IDE("IDE");

        private final String label;

        WorkspaceView(String label) {
            this.label = label;
        }

        String label() {
            return label;
        }
    }

    private static final Logger log = LoggerFactory.getLogger(
        AiChatPanel.class
    );

    // UI components (kept for backward compatibility)
    private TranscriptView transcript;
    private SelectionQuoteLayer quoteLayer;
    private SmokeRunEvents.Subscription smokeRuns;

    /**
     * Built on first use rather than in the constructor: it reads
     * {@code ~/.jmeter-ai/prompts.json}, which tests don't want touched.
     * Shared by the {@code @prompts} intellisense mode and the MessageCard
     * "Save prompt" action so both see the same prompts.
     */
    private org.qainsights.jmeter.ai.service.prompts.PromptLibrary promptLibrary;
    private org.qainsights.jmeter.ai.service.skills.SkillLibrary skillLibrary;
    private JTextComponent messageField;
    private String finishedSessionId;
    private String finishedStatus = "";
    private InputBoxIntellisense intellisense;
    private JTree planTree;
    private final PropertyChangeListener planTreeModelListener = event -> {
        refreshSidebarPlan();
        refreshPeekPlanAvailability();
    };
    private JMeterTreeModel peekAvailabilityModel;
    private final TreeModelListener peekAvailabilityListener = new TreeModelListener() {
        @Override
        public void treeNodesChanged(TreeModelEvent event) {
            refreshPeekPlanAvailability();
        }

        @Override
        public void treeNodesInserted(TreeModelEvent event) {
            refreshPeekPlanAvailability();
        }

        @Override
        public void treeNodesRemoved(TreeModelEvent event) {
            refreshPeekPlanAvailability();
        }

        @Override
        public void treeStructureChanged(TreeModelEvent event) {
            refreshPeekPlanAvailability();
        }
    };
    private InputOptionsRow inputOptionsRow;
    private QueueStrip queueStrip;
    private InteractionModeSelector interactionModeSelector;
    private Runnable currentCancelHandle;
    private boolean streamingChat;
    private boolean inputBlocked;
    private boolean confirmingQueueDiscard;
    private final SubmissionQueue<Submission> submissions = new SubmissionQueue<>();
    static final int IMMEDIATE_CHAT_LIMIT = 3;
    private final LinkedHashMap<Long, RunningChat> immediateChats = new LinkedHashMap<>();
    private long nextChatId;
    private Submission stopAndSend;
    private boolean waitForTestRun;
    private PlanReviewCard activePlanReview;
    private QuestionCard activeQuestion;
    private String queueNotice = "";
    private volatile Submission activeSubmission;
    private boolean modelSelectionDeferred;
    private final SentMessages sentMessages = new SentMessages();
    private String shownSentMessage;
    private RetryPrompt retryPrompt;

    private record RetryPrompt(String display, String model) {
    }

    private record ChatSnapshot(AiResponseRouter.ChatStream stream, List<String> priorTurns, long sentAt,
                                TestPlanContext plan) {
    }

    private static final class RunningChat {
        final Submission submission;
        final MessageCard card;
        final StringBuilder answer = new StringBuilder();
        final NextStep.StreamFilter shown = new NextStep.StreamFilter();
        final StringBuilder visible = new StringBuilder();
        int historyIndex;
        Runnable cancel;
        boolean stopped;

        RunningChat(Submission submission, MessageCard card, int historyIndex) {
            this.submission = submission;
            this.card = card;
            this.historyIndex = historyIndex;
        }
    }

    private record Submission(String session, Object planRoot,
                              String display, String prompt, List<Attachment> attachments,
                              String model, boolean agent, AgentReviewMode review, String recordingDirectory,
                              JMeterTreeNode slaTarget, ChatSnapshot chat, Runnable dispatch) {
        boolean recording() {
            return recordingDirectory != null;
        }
    }
    private final java.util.concurrent.atomic.AtomicInteger streamGeneration =
            new java.util.concurrent.atomic.AtomicInteger();
    /** History size when the running request started; Stop adds a reply only if none was saved since. */
    private int requestHistorySize = -1;
    private ModelSelectorPanel modelSelectorPanel;
    private ClaudeService claudeService;
    private OpenAiService openAiService;
    private OllamaAiService ollamaService;
    private DeepseekAiService deepseekService;
    private GoogleAiService googleService;
    private GrokAiService grokService;
    private OpenRouterAiService openRouterService;
    private MetaMuseAiService metaMuseService;
    private BedrockAiService bedrockService;
    private CodexAiService codexService;
    private ClaudeCodeAiService claudeCodeService;
    private OpenCodeAiService openCodeService;
    private AppleFoundationAiService appleFoundationAiService;
    private StarterAiService starterService;
    private TreeNavigationButtons treeNavigationButtons;
    private ComposerRow modelFooter;
    private JPanel headerPanel;
    private JPanel headerIdentity;
    private JPanel headerActions;
    private JPanel bottomPanel;
    private JPanel titleStack;
    private JLabel titleLabel;
    private JLabel versionLabel;
    private Component updateBadgeGap;
    private DsPill updateBadge;
    private Component compactUpdateGap;
    private DsPill compactUpdateBadge;
    private WelcomeCardStore.UpdateInfo availableUpdate;
    private JSeparator headerSeparator;
    private JComponent recordingControl;
    private boolean recordingEnabled;
    private GeminiBorderPanel geminiBorderPanel;
    private final ReasoningSettings reasoningSettings = new ReasoningSettings();
    private ReasoningControls reasoningControls;
    private final AttachmentRegistry attachmentRegistry = new AttachmentRegistry();
    private AttachmentBar attachmentBar;

    // Conversation persistence (F5 / H4): the tracker owns history + session id and
    // autosaves after every turn; restored on open when jmeter.ai.session.restore=true.
    static final String SIDEBAR_OPEN_PROPERTY = "jmeter.ai.sessions.sidebar.open";
    static final String SIDEBAR_WIDTH_PROPERTY = "jmeter.ai.sessions.sidebar.width";
    static final int SIDEBAR_AUTO_OPEN_WIDTH = 640;
    private final ConversationStore sessionStore = ConversationStore.open();
    private final ConversationTracker conversationTracker = new ConversationTracker(sessionStore);
    private static final java.util.concurrent.ExecutorService SIDEBAR_PREF_WRITER =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "feather-wand-sidebar-prefs");
                t.setDaemon(true);
                return t;
            });
    private static final java.util.concurrent.ExecutorService SESSION_IO_EXECUTOR =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "feather-wand-session-io");
                t.setDaemon(true);
                return t;
            });
    private SessionSidebarPanel sessionSidebar;
    private QuietButton sidebarToggleButton;
    private final AtomicInteger sidebarLoadGeneration = new AtomicInteger();
    private boolean sidebarUserToggled;
    private int sidebarAutoWidenedDelta;
    private int sidebarAutoWidenedTargetDivider = -1;
    private int sidebarAutoWidenedOriginalDivider = -1;
    /** Model carried by a restored session; reselected once the model list loads. */
    private String restoredSessionModel;
    private String lastShownWelcome;
    private boolean lastWelcomeHasConnectButton;
    private final WelcomeCardStore welcomeCardStore;
    private final java.util.function.Consumer<String> welcomeImpression;
    private long welcomeGeneration;
    private boolean welcomeRefreshPending;
    private List<WelcomeCardSpec> activeWelcomeCards;
    private final java.util.Set<String> recordedWelcomeImpressions = new java.util.HashSet<>();
    private boolean ollamaDetected;
    private volatile boolean cliProviderReady;
    private volatile boolean modelsDiscovered;
    /** An Explain click waiting for the model list, or null. EDT only. */
    private Runnable pendingExplanation;
    private boolean ollamaProbeStarted;
    private ProviderSetupOption pendingProviderSelection;
    private boolean pendingProviderVerified = true;
    private final AtomicInteger modelLoadGeneration = new AtomicInteger();
    private final FirstRunState firstRunState = new FirstRunState();
    private boolean firstRunWizardActive;
    private boolean firstRunShownRecorded;
    private FirstRunWizardCard.Step firstRunStep = FirstRunWizardCard.Step.PROVIDER;
    private boolean autoAdvanceFirstRunOnConnect;
    private GuidedFirstRunRunner guidedFirstRunRunner;

    // Context stats (F9): session token/cost accumulator injected into every
    // service; the label renders in the input options row.
    private final UsageStats usageStats = new UsageStats(SpendLedger.getInstance());
    private final ContextStatsLabel contextStatsLabel = new ContextStatsLabel();

    // Component managers
    private final ElementInfoProvider elementInfoProvider;
    private AiResponseRouter aiResponseRouter;
    private final CommandDispatcher commandDispatcher;
    private final UndoRedoDispatcher undoRedoDispatcher;

    // Track the last command type for undo/redo operations
    private enum LastCommandType {
        NONE,
        LINT,
        WRAP,
        SLA,
        LOAD,
        PARAMETERIZE,
        AGENT,
    }

    private BooleanSupplier lastAgentUndo;
    private Runnable releaseAgentBackup;
    private QuietButton agentUndoButton;
    private long agentUndoScope;
    private int agentUndoRequestIndex = -1;
    private boolean preservingUndoOnRemoval;
    private boolean opened;
    private boolean jsr223UpdatePending;
    private Runnable togglePanelPlacement;
    private Runnable switchWorkspaceView;
    private SessionMenuButton sessionMenu;
    private JScrollPane transcriptScrollPane;
    private JPanel viewOnlyBanner;
    private JLabel viewOnlyBannerLabel;
    private QuietButton returnToRunningButton;
    private QuietButton openPreviewedButton;
    private ConversationSession previewSession;
    private TranscriptView previewTranscript;
    private AttachmentRegistry previewAttachmentRegistry;
    private int previewLoadGeneration;
    private final QuickReplyStore quickReplyStore = new QuickReplyStore(
            java.nio.file.Path.of(System.getProperty("user.home"), ".jmeter-ai", "quick-replies.json"));
    private QuietButton panelPlacementButton;
    private final KeyEventDispatcher newConversationKey = this::dispatchNewConversation;
    private QuietButton agentViewButton;
    private JComboBox<WorkspaceView> workspaceViewModel;
    private SegmentedControl<WorkspaceView> workspaceViewSelector;
    private QuietButton peekPlanButton;
    private PlanPeekPanel planPeekPanel;
    private boolean reopenPinnedPeek;
    private JPanel mainContentPanel;
    private boolean agentView;
    private boolean workspaceViewSwitchPending;
    private boolean sidebarVisibleBeforeAgentView;

    private LastCommandType lastCommandType =
            org.qainsights.jmeter.ai.param.ParameterPlacement.hasUndo()
                    ? LastCommandType.PARAMETERIZE : LastCommandType.NONE;

    /**
     * Tracks whether the system IME (Input Method Editor) is currently composing
     * a character sequence. Used to avoid intercepting ENTER key presses that
     * are meant to confirm an IME candidate (e.g. Chinese Pinyin on Windows).
     */
    private volatile boolean imeComposing = false;

    /**
     * Constructs a new AiChatPanel.
     */
    public AiChatPanel() {
        this(new WelcomeCardStore(), Telemetry::recordWelcomeCardImpression);
    }

    AiChatPanel(WelcomeCardStore welcomeCardStore, java.util.function.Consumer<String> welcomeImpression) {
        this.welcomeCardStore = welcomeCardStore;
        this.welcomeImpression = welcomeImpression;
        initProviderServices();

        elementInfoProvider = new ElementInfoProvider();
        commandDispatcher = new CommandDispatcher(this);
        guidedFirstRunRunner = new GuidedFirstRunRunner(
                this, JMeterAgent::forService, firstRunState, commandDispatcher.glowController());
        undoRedoDispatcher = new UndoRedoDispatcher(this);

        // Initialize tree navigation buttons with action listeners
        treeNavigationButtons = new TreeNavigationButtons();
        treeNavigationButtons.setUpButtonActionListener();
        treeNavigationButtons.setDownButtonActionListener();

        // Register for UI refresh events (for zoom functionality)
        UIManager.addPropertyChangeListener(this);

        // Set up the panel layout
        setLayout(new BorderLayout());
        setPreferredSize(new Dimension(500, 600));
        setMinimumSize(new Dimension(350, 400));
        setBorder(BorderFactory.createEmptyBorder());
        setBackground(ThemeColors.canvas());

        // Compute shared font once - used by both chat area and message field.
        // Use deriveFont() instead of new Font(family, ...) so that the JVM's
        // composite-font (CJK fallback) chain is preserved. Creating a brand-new
        // Font object from a physical family name (e.g. "Segoe UI") produces a
        // non-composite font that cannot render Chinese / Japanese / Korean glyphs
        // and instead shows empty boxes on Windows.
        Font contentFont = chatFont();

        reasoningControls = new ReasoningControls(reasoningSettings);
        modelSelectorPanel = new ModelSelectorPanel(
                ModelSelectorPreferences.load(), ModelCapabilityCatalog.getInstance());
        modelSelectorPanel.setSelectionListener(this::onModelSelected);
        modelSelectorPanel.setConnectProviderAction(this::openProviderSetup);
        modelSelectorPanel.setCliProviders(enabledCliProviders());
        loadModelsInBackground();
        sessionSidebar = createSessionSidebar();
        mainContentPanel = new JPanel(new BorderLayout());
        mainContentPanel.setOpaque(false);
        mainContentPanel.add(createChatPanel(contentFont), BorderLayout.CENTER);
        mainContentPanel.add(createBottomPanel(contentFont), BorderLayout.SOUTH);
        add(sessionSidebar, BorderLayout.WEST);
        add(mainContentPanel, BorderLayout.CENTER);
        applyInitialSidebarVisibility();
        refreshPanelMinimum();
        conversationTracker.setOnChange(this::refreshSessionsSidebarAsync);
        if (!providerStatus().isReady() && starterService != null) {
            modelSelectorPanel.setModels(List.of(StarterAiService.MODEL_ID), StarterAiService.MODEL_ID);
        }

        // Display welcome message (skipped when a previous session is restored)
        if (!restoreLastSessionIfEnabled()) {
            displayWelcomeMessage();
        } else {
            refreshUpdateBadge();
            welcomeCardStore.refreshAsync(ignored -> SwingUtilities.invokeLater(this::refreshUpdateBadge));
        }
        refreshSessionsSidebarAsync();
        addHierarchyListener(event -> {
            if ((event.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing()) {
                focusComposer();
                maybeAutoOpenProviderSetup();
                applyWidthBasedSidebarDefault();
                if (isSessionsSidebarVisible() && sidebarAutoWidenedDelta == 0) {
                    adjustDockedSplitForSidebar(true);
                }
                refreshSessionsSidebarAsync();
            }
        });
    }

    void focusComposer() {
        SwingUtilities.invokeLater(() -> {
            if (messageField != null && messageField.isEnabled() && messageField.isShowing()) {
                messageField.requestFocusInWindow();
            }
        });
    }

    private static final AtomicBoolean SETUP_AUTO_OPENED = new AtomicBoolean();

    static boolean shouldAutoOpenProviderSetup(boolean providerReady, boolean welcomeShowing,
                                              boolean interactive, boolean modelsDiscovered,
                                              AtomicBoolean alreadyOpened) {
        return interactive && modelsDiscovered && welcomeShowing && !providerReady
                && alreadyOpened.compareAndSet(false, true);
    }

    private boolean canChatNow() {
        return providerStatus().isReady() || starterService != null;
    }

    private void maybeAutoOpenProviderSetup() {
        SwingUtilities.invokeLater(() -> {
            if (transcript != null && !firstRunWizardActive
                    && shouldAutoOpenProviderSetup(canChatNow(), transcript.isWelcomeShowing(),
                            isShowing() && !GraphicsEnvironment.isHeadless() && GuiPackage.getInstance() != null,
                            modelsDiscovered, SETUP_AUTO_OPENED)) {
                Telemetry.record(TelemetryFeature.SETUP_AUTO_OPEN);
                openProviderSetup();
            }
        });
    }

    private void initProviderServices() {
        claudeService = new ClaudeService();
        openAiService = new OpenAiService();
        ollamaService = new OllamaAiService();
        deepseekService = new DeepseekAiService();
        grokService = new GrokAiService();
        openRouterService = new OpenRouterAiService();
        metaMuseService = new MetaMuseAiService();
        bedrockService = new BedrockAiService();
        codexService = new CodexAiService();
        claudeCodeService = new ClaudeCodeAiService();
        openCodeService = new OpenCodeAiService();
        appleFoundationAiService = new AppleFoundationAiService();
        starterService = StarterAiService.isEnabled() ? new StarterAiService() : null;

        String googleApiKey = AiConfig.getProperty("google.api.key", "");
        googleService = null;
        if (googleApiKey != null && !googleApiKey.isEmpty() && !googleApiKey.equals("YOUR_API_KEY")) {
            googleService = GoogleAiService.forApiKey(googleApiKey);
        }

        injectReasoningSettings();
        injectUsageStats();
        SpendGuard.getInstance().setPrompter(this::confirmContinuePastSpendLimit);

        aiResponseRouter = new AiResponseRouter(getServiceHolder());
        aiResponseRouter.setAttachmentRegistry(attachmentRegistry);
    }

    /**
     * Reloads the most recently saved session into history, transcript and the
     * attachment registry when {@code jmeter.ai.session.restore=true}. The
     * restored session keeps its id, so autosaves continue the same file.
     *
     * @return true when a session was restored (and the welcome message should
     * be skipped)
     */
    private boolean restoreLastSessionIfEnabled() {
        if (!Boolean.parseBoolean(
                AiConfig.getProperty(ConversationStore.RESTORE_PROPERTY, "false"))) {
            return false;
        }
        java.util.Optional<ConversationSession> loaded = sessionStore.loadMostRecent();
        if (loaded.isEmpty()) {
            return false;
        }
        restoreSession(loaded.get());
        return true;
    }

    void restoreSession(ConversationSession session) {
        if (session == null || session.id().equals(conversationTracker.sessionId())
                || isRequestBusy() || !confirmQueueDiscard()) {
            return;
        }
        if (isViewingOtherSession()) {
            clearViewOnlySession(true);
        }
        log.info("Restoring conversation session {} ({} turns)", session.id(), session.turns().size());
        interactionModeSelector.resetReviewMode();
        transcript.clearTranscript();
        attachmentBar.clear();
        attachmentRegistry.clear();
        usageStats.reset();
        lastCommandType = LastCommandType.NONE;
        onUserSubmission(null);

        conversationTracker.adopt(session);
        restoredSessionModel = null;
        if (!session.model().isEmpty()) {
            restoredSessionModel = session.model();
            if (modelSelectorPanel != null) {
                modelSelectorPanel.applyIfAvailable(session.model());
            }
        }
        populateTranscriptFromSession(session, transcript, attachmentRegistry, true);
        refreshContextStats();
        syncRunningSessionIndicators();
    }

    private void populateTranscriptFromSession(ConversationSession session, TranscriptView targetTranscript,
            AttachmentRegistry targetAttachments, boolean recordSentMessages) {
        for (ConversationSession.AttachmentSnapshot snapshot : session.attachments()) {
            if (snapshot.image()) {
                targetAttachments.restoreImage(snapshot.id(), snapshot.fileName(),
                        snapshot.mimeType(), snapshot.content());
            } else {
                targetAttachments.restore(snapshot.id(), snapshot.fileName(), snapshot.content(),
                        FileContentPreparer.Mode.parse(snapshot.mode()));
            }
        }
        for (ConversationSession.Turn turn : session.displayTurns()) {
            if ("user".equals(turn.role())) {
                targetTranscript.addUserMessage(turn.text());
                if (recordSentMessages) {
                    sentMessages.add(turn.text());
                }
            } else if (turn.completed() != null) {
                targetTranscript.addAssistantMessage(turn.text(), turn.completed());
            } else {
                targetTranscript.restoreAssistantMessage(turn.text());
            }
        }
    }

    void openRecentSession(String id) {
        if (id == null) {
            return;
        }
        int generation = ++previewLoadGeneration;
        String origin = conversationTracker.sessionId();
        if (id.equals(origin)) {
            if (isViewingOtherSession()) {
                exitViewOnlySession();
            }
            return;
        }
        if (previewSession != null && id.equals(previewSession.id())) {
            if (!isRequestBusy() && !submissions.hasPending()) {
                openPreviewedSessionExplicitly();
            }
            return;
        }
        CompletableFuture.supplyAsync(() -> sessionStore.load(id).orElse(null), SESSION_IO_EXECUTOR)
                .whenComplete((session, error) -> SwingUtilities.invokeLater(() -> {
                    if (error != null) {
                        log.warn("Could not open recent conversation {}", id, error);
                        return;
                    }
                    if (generation != previewLoadGeneration || session == null
                            || !origin.equals(conversationTracker.sessionId())) {
                        return;
                    }
                    if (isRequestBusy()) {
                        enterViewOnlySession(session);
                        Telemetry.record(TelemetryFeature.SESSION_REOPEN);
                        return;
                    }
                    if (attachmentBar.hasAttachments() && !DsConfirm.ask(AiChatPanel.this, "Open recent chat",
                            "You have attached files not yet sent. Clear them and open this chat?",
                            "Clear and open", "Cancel", false)) {
                        return;
                    }
                    if (origin.equals(conversationTracker.sessionId())) {
                        restoreSession(session);
                        Telemetry.record(TelemetryFeature.SESSION_REOPEN);
                    }
                }));
    }

    private void enterViewOnlySession(ConversationSession session) {
        log.info("Opening session {} in read-only view while session {} is running",
                session.id(), conversationTracker.sessionId());
        previewSession = session;
        previewAttachmentRegistry = new AttachmentRegistry();
        TranscriptView readOnly = new TranscriptView(chatFont());
        readOnly.setBackground(ThemeColors.canvas());
        readOnly.setOpaque(true);
        readOnly.setAttachmentLookup(previewAttachmentRegistry::find);
        populateTranscriptFromSession(session, readOnly, previewAttachmentRegistry, false);
        previewTranscript = readOnly;
        if (transcriptScrollPane != null) {
            transcriptScrollPane.setViewportView(previewTranscript);
            transcriptScrollPane.revalidate();
            transcriptScrollPane.repaint();
        }
        updateViewOnlyBanner();
        setInputEnabled(!inputBlocked, false);
        syncRunningSessionIndicators();
    }

    void exitViewOnlySession() {
        if (!isViewingOtherSession()) {
            return;
        }
        clearViewOnlySession(true);
        setInputEnabled(!inputBlocked, false);
        syncRunningSessionIndicators();
    }

    private void clearViewOnlySession(boolean restoreViewport) {
        previewLoadGeneration++;
        previewSession = null;
        previewTranscript = null;
        previewAttachmentRegistry = null;
        if (restoreViewport && transcriptScrollPane != null) {
            transcriptScrollPane.setViewportView(transcript);
            transcriptScrollPane.revalidate();
            transcriptScrollPane.repaint();
        }
        updateViewOnlyBanner();
    }

    private boolean hasPendingRunUndo() {
        return lastAgentUndo != null || (transcript != null && transcript.hasAvailablePlanReviewUndo());
    }

    private boolean hasUnsentDraft() {
        return (attachmentBar != null && attachmentBar.hasAttachments())
                || (messageField != null && !composerText().isBlank());
    }

    void openPreviewedSessionExplicitly() {
        if (!isViewingOtherSession() || isRequestBusy() || submissions.hasPending()) {
            return;
        }
        int scrollY = transcriptScrollPane != null
                ? transcriptScrollPane.getVerticalScrollBar().getValue() : 0;
        promotePreviewSessionAsync(previewSession.id(), scrollY, true);
    }

    private void onBackgroundRunSettled() {
        if (!isRequestBusy() && !submissions.hasPending() && isViewingOtherSession()) {
            if (!hasPendingRunUndo() && !hasUnsentDraft()) {
                int scrollY = transcriptScrollPane != null
                        ? transcriptScrollPane.getVerticalScrollBar().getValue() : 0;
                promotePreviewSessionAsync(previewSession.id(), scrollY, false);
                syncRunningSessionIndicators();
                return;
            }
        }
        syncRunningSessionIndicators();
    }

    private void promotePreviewSessionAsync(String targetId, int scrollY, boolean confirmAttachments) {
        String origin = conversationTracker.sessionId();
        int generation = ++previewLoadGeneration;
        CompletableFuture.supplyAsync(() -> sessionStore.load(targetId).orElse(null), SESSION_IO_EXECUTOR)
                .whenComplete((fresh, error) -> SwingUtilities.invokeLater(() -> {
                    if (error != null) {
                        log.debug("Could not reload previewed session {} before promotion", targetId, error);
                    }
                    if (generation != previewLoadGeneration
                            || !origin.equals(conversationTracker.sessionId())
                            || isRequestBusy()
                            || submissions.hasPending()
                            || previewSession == null
                            || !targetId.equals(previewSession.id())) {
                        return;
                    }
                    if (!confirmAttachments && (hasPendingRunUndo() || hasUnsentDraft())) {
                        syncRunningSessionIndicators();
                        return;
                    }
                    if (confirmAttachments && attachmentBar.hasAttachments()
                            && !DsConfirm.ask(AiChatPanel.this, "Open recent chat",
                                    "You have attached files not yet sent. Clear them and open this chat?",
                                    "Clear and open", "Cancel", false)) {
                        return;
                    }
                    if (generation != previewLoadGeneration
                            || !origin.equals(conversationTracker.sessionId())
                            || isRequestBusy()
                            || submissions.hasPending()
                            || previewSession == null
                            || !targetId.equals(previewSession.id())) {
                        return;
                    }
                    ConversationSession toRestore = fresh != null ? fresh : previewSession;
                    clearViewOnlySession(true);
                    restoreSession(toRestore);
                    if (transcriptScrollPane != null && scrollY > 0) {
                        SwingUtilities.invokeLater(() -> {
                            if (transcriptScrollPane != null) {
                                transcriptScrollPane.getVerticalScrollBar().setValue(scrollY);
                            }
                        });
                    }
                    setInputEnabled(!inputBlocked, false);
                    syncRunningSessionIndicators();
                }));
    }

    private boolean isRunningNeedsInput() {
        return (activePlanReview != null && activePlanReview.isPending())
                || (activeQuestion != null && activeQuestion.isPending());
    }

    private void syncRunningSessionIndicators() {
        if (sessionSidebar != null) {
            sessionSidebar.setActiveSessionId(displayedSessionId());
            sessionSidebar.setRunningSession(
                    isRequestBusy() ? conversationTracker.sessionId() : "",
                    isRequestBusy() && isRunningNeedsInput());
        }
        if (messageField instanceof RichComposerPane composer) {
            composer.setStatus(requestStatus());
        }
        updateViewOnlyBanner();
    }

    private void rememberOutcome(String sessionId, boolean successful) {
        finishedSessionId = sessionId;
        finishedStatus = successful ? "Feather Wand has finished." : "Feather Wand didn't finish the request.";
    }

    private String requestStatus() {
        if (isViewingOtherSession()) {
            return "";
        }
        if (isRequestBusy()) {
            return isRunningNeedsInput() ? "Feather Wand is waiting for your answer." : "Feather Wand is working.";
        }
        return conversationTracker.sessionId().equals(finishedSessionId) ? finishedStatus : "";
    }

    private void updateViewOnlyBanner() {
        if (viewOnlyBanner == null || viewOnlyBannerLabel == null) {
            return;
        }
        boolean show = isViewingOtherSession();
        if (show) {
            String runningTitle = conversationTracker.title();
            String runningName = runningTitle == null || runningTitle.isBlank()
                    ? "another chat" : "\"" + runningTitle + "\"";
            boolean finishedIdle = !isRequestBusy() && !submissions.hasPending();
            if (finishedIdle) {
                String suffix = hasPendingRunUndo() ? " (Undo available)" : "";
                viewOnlyBannerLabel.setText("Read-only \u00B7 Finished in " + runningName + suffix);
                if (returnToRunningButton != null) {
                    returnToRunningButton.setText("Return to chat");
                }
                if (openPreviewedButton != null) {
                    openPreviewedButton.setVisible(true);
                }
            } else {
                String prefix = isRunningNeedsInput()
                        ? "Read-only \u00B7 Waiting for your input in "
                        : "Read-only \u00B7 Running in ";
                viewOnlyBannerLabel.setText(prefix + runningName);
                if (returnToRunningButton != null) {
                    returnToRunningButton.setText("Return to running chat");
                }
                if (openPreviewedButton != null) {
                    openPreviewedButton.setVisible(false);
                }
            }
            viewOnlyBannerLabel.setToolTipText(viewOnlyBannerLabel.getText());
        }
        viewOnlyBanner.setVisible(show);
        viewOnlyBanner.revalidate();
        viewOnlyBanner.repaint();
    }

    boolean isViewingOtherSession() {
        return previewSession != null;
    }

    /** The id of the session currently shown in the viewport (previewed or active). */
    String displayedSessionId() {
        return previewSession != null ? previewSession.id() : conversationTracker.sessionId();
    }

    /** Snapshots the current conversation for saving/exporting (package-private for tests). */
    ConversationSession buildSession() {
        return conversationTracker.snapshot(modelSelectorPanel.getSelectedModel(), attachmentRegistry.all());
    }

    /** Returns the session currently displayed in the viewport for header export actions. */
    ConversationSession buildDisplayedSession() {
        if (previewSession != null) {
            return sessionStore.load(previewSession.id()).orElse(previewSession);
        }
        return buildSession();
    }

    /** The model id carried by a restored session, or null (package-private for tests). */
    String restoredSessionModel() {
        return restoredSessionModel;
    }

    /** The id of the active session (package-private for tests). */
    String currentSessionId() {
        return conversationTracker.sessionId();
    }

    private SessionSidebarPanel createSessionSidebar() {
        SessionSidebarPanel sidebar = new SessionSidebarPanel(new SessionSidebarPanel.Callbacks() {
            @Override
            public void onSelectSession(String sessionId) {
                openRecentSession(sessionId);
            }

            @Override
            public void onNewChat() {
                requestNewConversation();
            }

            @Override
            public void onTogglePin(String sessionId, boolean pinned) {
                handleSidebarTogglePin(sessionId, pinned);
            }

            @Override
            public void onToggleArchive(String sessionId, boolean archived) {
                handleSidebarToggleArchive(sessionId, archived);
            }

            @Override
            public void onRenameSession(String sessionId, String newTitle) {
                handleSidebarRename(sessionId, newTitle);
            }

            @Override
            public void onForkSession(String sessionId) {
                handleSidebarFork(sessionId);
            }

            @Override
            public void onLinkToCurrentPlan(String sessionId) {
                handleSidebarLinkToCurrentPlan(sessionId);
            }

            @Override
            public void onExportSession(String sessionId,
                    org.qainsights.jmeter.ai.service.session.ConversationExporter.Format format) {
                handleSidebarExport(sessionId, format);
            }

            @Override
            public void onDeleteSession(String sessionId) {
                handleSidebarDelete(sessionId);
            }

            @Override
            public void onRestoreFromTrash(String sessionId) {
                handleSidebarRestoreFromTrash(sessionId);
            }

            @Override
            public void onDeletePermanently(String sessionId) {
                handleSidebarDeletePermanently(sessionId);
            }

            @Override
            public void onEmptyTrash(List<String> confirmedIds) {
                handleSidebarEmptyTrash(confirmedIds);
            }
        }, () -> org.qainsights.jmeter.ai.service.session.TestPlanContext.current().key());
        sidebar.setPreferredWidth(loadSidebarWidth());
        sidebar.setResizeListener(this::onSidebarResized);
        return sidebar;
    }

    private static int loadSidebarWidth() {
        String configured = AiConfig.getProperty(SIDEBAR_WIDTH_PROPERTY, "");
        if (configured == null || configured.isBlank()) {
            return SessionSidebarPanel.PREFERRED_WIDTH;
        }
        try {
            return SessionSidebarPanel.clampWidth(Integer.parseInt(configured.trim()));
        } catch (NumberFormatException ex) {
            return SessionSidebarPanel.PREFERRED_WIDTH;
        }
    }

    void onSidebarResized(int width, boolean finished) {
        refreshPanelMinimum();
        SwingUtilities.invokeLater(this::trackMinimumDrivenDivider);
        if (finished) {
            persistSidebarWidth();
        }
    }

    private void applyInitialSidebarVisibility() {
        String configured = AiConfig.getProperty(SIDEBAR_OPEN_PROPERTY, "");
        if (configured != null && !configured.isBlank()) {
            sidebarUserToggled = true;
            setSessionsSidebarVisible(Boolean.parseBoolean(configured.trim()), false);
        } else {
            setSessionsSidebarVisible(false, false);
        }
    }

    private void applyWidthBasedSidebarDefault() {
        if (sidebarUserToggled || sessionSidebar == null || getWidth() <= 0) {
            return;
        }
        setSessionsSidebarVisible(getWidth() >= SIDEBAR_AUTO_OPEN_WIDTH, false);
    }

    void toggleSessionsSidebar() {
        if (sessionSidebar == null) {
            return;
        }
        boolean next = !sessionSidebar.isVisible();
        Telemetry.record(TelemetryFeature.SESSIONS_SIDEBAR_TOGGLE);
        Telemetry.record(TelemetryFeature.SIDEBAR_TOGGLE);
        setSessionsSidebarVisible(next, true);
        if (next) {
            refreshSessionsSidebarAsync();
        }
    }

    private static final int MIN_JMETER_LEFT_PANE_WIDTH = 420;

    void setSessionsSidebarVisible(boolean visible, boolean persist) {
        if (sessionSidebar == null) {
            return;
        }
        boolean wasVisible = sessionSidebar.isVisible();
        sessionSidebar.setVisible(visible);
        if (sidebarToggleButton != null) {
            sidebarToggleButton.setSelected(visible);
            sidebarToggleButton.setToolTipText(
                    PanelShortcut.SESSIONS.tooltip(visible ? "Hide sessions sidebar" : "Show sessions sidebar"));
        }
        if (persist) {
            sidebarUserToggled = true;
            if (agentView) {
                sidebarVisibleBeforeAgentView = visible;
            }
            persistSidebarVisibility();
        }
        if (wasVisible != visible) {
            refreshPanelMinimum();
            adjustDockedSplitForSidebar(visible);
            if (visible) {
                SwingUtilities.invokeLater(this::trackMinimumDrivenDivider);
            }
        }
        revalidate();
        repaint();
        if (headerPanel != null) {
            SwingUtilities.invokeLater(() -> {
                if (headerPanel != null && headerPanel.getWidth() > 0) {
                    updateHeaderDensity(headerPanel.getWidth());
                }
            });
        }
    }

    private void adjustDockedSplitForSidebar(boolean opening) {
        Container parent = getParent();
        if (!(parent instanceof JSplitPane split) || split.getRightComponent() != this) {
            clearAutoWidenedState();
            return;
        }
        int divider = split.getDividerLocation();
        if (opening) {
            if (getWidth() >= SIDEBAR_AUTO_OPEN_WIDTH || divider <= MIN_JMETER_LEFT_PANE_WIDTH) {
                clearAutoWidenedState();
                return;
            }
            int desired = sessionSidebar.getPreferredSize().width;
            int availableToGive = Math.max(0, divider - MIN_JMETER_LEFT_PANE_WIDTH);
            int delta = Math.min(desired, availableToGive);
            if (delta > 0) {
                sidebarAutoWidenedDelta = delta;
                sidebarAutoWidenedOriginalDivider = divider;
                sidebarAutoWidenedTargetDivider = divider - delta;
                split.setDividerLocation(sidebarAutoWidenedTargetDivider);
            } else {
                clearAutoWidenedState();
            }
        } else if (sidebarAutoWidenedDelta > 0) {
            int delta = sidebarAutoWidenedDelta;
            int original = sidebarAutoWidenedOriginalDivider;
            int expected = sidebarAutoWidenedTargetDivider;
            clearAutoWidenedState();
            // Respect manual user resizing if the divider moved since our last adjustment.
            if (expected >= 0 && Math.abs(divider - expected) <= 4) {
                int maxDivider = Math.max(divider,
                        split.getWidth() - split.getDividerSize() - getMinimumSize().width);
                int restoreTo = original >= 0 ? original : divider + delta;
                int restored = Math.min(maxDivider, Math.max(divider, restoreTo));
                split.setDividerLocation(restored);
            }
        }
    }

    private void clearAutoWidenedState() {
        sidebarAutoWidenedDelta = 0;
        sidebarAutoWidenedTargetDivider = -1;
        sidebarAutoWidenedOriginalDivider = -1;
    }

    /** Updates the close target when minimum-width enforcement moves the outer divider. */
    void trackMinimumDrivenDivider() {
        if (sidebarAutoWidenedDelta <= 0 || !isSessionsSidebarVisible()) {
            return;
        }
        Container parent = getParent();
        if (!(parent instanceof JSplitPane split) || split.getRightComponent() != this) {
            return;
        }
        int maxDivider = Math.max(split.getInsets().left,
                split.getWidth() - split.getInsets().right - split.getDividerSize()
                        - getMinimumSize().width);
        if (Math.abs(split.getDividerLocation() - maxDivider) <= 1) {
            sidebarAutoWidenedTargetDivider = maxDivider;
        }
    }

    boolean isSessionsSidebarVisible() {
        return sessionSidebar != null && sessionSidebar.isVisible();
    }

    SessionSidebarPanel sessionSidebar() {
        return sessionSidebar;
    }

    private void persistSidebarWidth() {
        if (sessionSidebar == null) {
            return;
        }
        LinkedHashMap<String, String> settings = new LinkedHashMap<>();
        settings.put(SIDEBAR_WIDTH_PROPERTY, Integer.toString(sessionSidebar.getPreferredSize().width));
        writeSidebarPreferences(settings);
    }

    private void persistSidebarVisibility() {
        LinkedHashMap<String, String> settings = new LinkedHashMap<>();
        settings.put(SIDEBAR_OPEN_PROPERTY, Boolean.toString(isSessionsSidebarVisible()));
        writeSidebarPreferences(settings);
    }

    private void writeSidebarPreferences(LinkedHashMap<String, String> settings) {
        java.nio.file.Path propertiesPath = org.qainsights.jmeter.ai.utils.UserPropertiesWriter.resolve();
        SIDEBAR_PREF_WRITER.execute(() -> {
            try {
                org.qainsights.jmeter.ai.utils.UserPropertiesWriter.apply(propertiesPath, settings);
            } catch (IOException ex) {
                log.debug("Could not persist sessions sidebar preference", ex);
            }
        });
    }

    private record SidebarSnapshot(
            List<org.qainsights.jmeter.ai.service.session.SessionSummary> sessions,
            List<org.qainsights.jmeter.ai.service.session.SessionSummary> trash) {
    }

    void refreshSessionsSidebarAsync() {
        if (sessionSidebar == null) {
            return;
        }
        int generation = sidebarLoadGeneration.incrementAndGet();
        CompletableFuture.supplyAsync(
                () -> new SidebarSnapshot(sessionStore.listSummaries(), sessionStore.listTrash()),
                SESSION_IO_EXECUTOR)
                .whenComplete((snapshot, error) -> SwingUtilities.invokeLater(() -> {
                    if (generation != sidebarLoadGeneration.get()) {
                        return;
                    }
                    if (error != null) {
                        log.debug("Could not refresh sessions sidebar", error);
                        return;
                    }
                    String activeId = displayedSessionId();
                    String planKey = org.qainsights.jmeter.ai.service.session.TestPlanContext.current().key();
                    sessionSidebar.setSessions(snapshot.sessions(), snapshot.trash(), activeId, planKey);
                    sessionSidebar.setRunningSession(
                            isRequestBusy() ? conversationTracker.sessionId() : "",
                            isRequestBusy() && isRunningNeedsInput());
                }));
    }

    private void handleSidebarTogglePin(String sessionId, boolean pinned) {
        conversationTracker.syncPinnedIfActive(sessionId, pinned);
        CompletableFuture.supplyAsync(() -> sessionStore.setPinned(sessionId, pinned), SESSION_IO_EXECUTOR)
                .whenComplete((ok, err) -> SwingUtilities.invokeLater(this::refreshSessionsSidebarAsync));
    }

    private void handleSidebarToggleArchive(String sessionId, boolean archived) {
        conversationTracker.syncArchivedIfActive(sessionId, archived);
        CompletableFuture.supplyAsync(() -> sessionStore.setArchived(sessionId, archived), SESSION_IO_EXECUTOR)
                .whenComplete((ok, err) -> SwingUtilities.invokeLater(this::refreshSessionsSidebarAsync));
    }

    private void handleSidebarRename(String sessionId, String newTitle) {
        conversationTracker.syncTitleIfActive(sessionId, newTitle);
        updateViewOnlyBanner();
        CompletableFuture.supplyAsync(() -> sessionStore.rename(sessionId, newTitle), SESSION_IO_EXECUTOR)
                .whenComplete((ok, err) -> SwingUtilities.invokeLater(this::refreshSessionsSidebarAsync));
    }

    private void handleSidebarFork(String sessionId) {
        String origin = conversationTracker.sessionId();
        CompletableFuture.supplyAsync(() -> sessionStore.fork(sessionId).orElse(null), SESSION_IO_EXECUTOR)
                .whenComplete((forked, error) -> SwingUtilities.invokeLater(() -> {
                    if (error != null) {
                        log.debug("Could not fork session {}", sessionId, error);
                    } else if (forked != null
                            && origin.equals(conversationTracker.sessionId())
                            && !isRequestBusy()) {
                        boolean proceed = !attachmentBar.hasAttachments()
                                || DsConfirm.ask(AiChatPanel.this, "Fork chat",
                                        "You have attached files not yet sent. Clear them and open the forked chat?",
                                        "Clear and open", "Cancel", false);
                        if (proceed && origin.equals(conversationTracker.sessionId())) {
                            restoreSession(forked);
                        }
                    }
                    refreshSessionsSidebarAsync();
                }));
    }

    private void handleSidebarLinkToCurrentPlan(String sessionId) {
        org.qainsights.jmeter.ai.service.session.TestPlanContext ctx =
                org.qainsights.jmeter.ai.service.session.TestPlanContext.current();
        if (!ctx.isPresent()) {
            return;
        }
        conversationTracker.syncTestPlanIfActive(sessionId, ctx.key(), ctx.displayName());
        CompletableFuture.supplyAsync(
                () -> sessionStore.setTestPlan(sessionId, ctx.key(), ctx.displayName()),
                SESSION_IO_EXECUTOR)
                .whenComplete((ok, err) -> SwingUtilities.invokeLater(this::refreshSessionsSidebarAsync));
    }

    private void handleSidebarExport(String sessionId,
            org.qainsights.jmeter.ai.service.session.ConversationExporter.Format format) {
        if (sessionId.equals(conversationTracker.sessionId())) {
            SessionMenuButton.exportSessionWithDialog(this, buildSession(), format);
            return;
        }
        CompletableFuture.supplyAsync(() -> sessionStore.load(sessionId).orElse(null), SESSION_IO_EXECUTOR)
                .whenComplete((loaded, error) -> SwingUtilities.invokeLater(() -> {
                    if (error != null) {
                        log.debug("Could not load session {} for export", sessionId, error);
                    } else if (loaded != null) {
                        SessionMenuButton.exportSessionWithDialog(AiChatPanel.this, loaded, format);
                    }
                }));
    }

    private void handleSidebarDelete(String sessionId) {
        if (previewSession != null && sessionId.equals(previewSession.id())) {
            exitViewOnlySession();
        }
        boolean deletingActive = sessionId.equals(conversationTracker.sessionId());
        if (deletingActive) {
            if (isRequestBusy()) {
                appendVisibleBusyMessage("Wait for the current chat action to finish first.");
                return;
            }
            if (!confirmQueueDiscard()) {
                return;
            }
            stopCurrentResponse();
            conversationTracker.discardAndRotate();
            usageStats.reset();
            refreshContextStats();
            interactionModeSelector.resetReviewMode();
            transcript.clearTranscript();
            attachmentBar.clear();
            attachmentRegistry.clear();
            lastCommandType = LastCommandType.NONE;
            onUserSubmission(null);
            displayWelcomeMessage();
        }
        CompletableFuture.supplyAsync(() -> sessionStore.delete(sessionId), SESSION_IO_EXECUTOR)
                .whenComplete((deleted, error) -> SwingUtilities.invokeLater(() -> {
                    if (error == null && Boolean.TRUE.equals(deleted) && sessionSidebar != null) {
                        sessionSidebar.showUndoTrashBanner(sessionId);
                    }
                    refreshSessionsSidebarAsync();
                }));
    }

    private void handleSidebarRestoreFromTrash(String sessionId) {
        CompletableFuture.supplyAsync(() -> sessionStore.restoreFromTrash(sessionId), SESSION_IO_EXECUTOR)
                .whenComplete((ok, err) -> SwingUtilities.invokeLater(this::refreshSessionsSidebarAsync));
    }

    private void handleSidebarDeletePermanently(String sessionId) {
        CompletableFuture.supplyAsync(() -> sessionStore.deletePermanently(sessionId), SESSION_IO_EXECUTOR)
                .whenComplete((ok, err) -> SwingUtilities.invokeLater(this::refreshSessionsSidebarAsync));
    }

    private void handleSidebarEmptyTrash(List<String> confirmedIds) {
        CompletableFuture.supplyAsync(() -> sessionStore.deletePermanentlyAll(confirmedIds), SESSION_IO_EXECUTOR)
                .whenComplete((ok, err) -> SwingUtilities.invokeLater(this::refreshSessionsSidebarAsync));
    }

    /** Shares the session usage accumulator with every service (context-stats label). */
    private void injectUsageStats() {
        if (starterService != null) starterService.setUsageStats(usageStats);
        claudeService.setUsageStats(usageStats);
        openAiService.setUsageStats(usageStats);
        ollamaService.setUsageStats(usageStats);
        deepseekService.setUsageStats(usageStats);
        grokService.setUsageStats(usageStats);
        openRouterService.setUsageStats(usageStats);
        metaMuseService.setUsageStats(usageStats);
        bedrockService.setUsageStats(usageStats);
        codexService.setUsageStats(usageStats);
        claudeCodeService.setUsageStats(usageStats);
        openCodeService.setUsageStats(usageStats);
        if (googleService != null) {
            googleService.setUsageStats(usageStats);
        }
    }

    /**
     * Re-renders the context-stats label. The context numerator is the last
     * server-reported prompt size when available, else an estimate over the
     * (attachment-resolved) history marked with {@code ~}. Runs on the EDT.
     */
    /**
     * Asks whether to continue past a reached spend limit. Safe from any thread;
     * an agent run calls it between turns from its worker.
     */
    private boolean confirmContinuePastSpendLimit(SpendGuard.Verdict verdict) {
        boolean[] answer = {false};
        Runnable ask = () -> answer[0] = DsConfirm.ask(this, "Spend limit reached",
                "Estimated spend is " + verdict.describe() + ".\n\n"
                        + "Continue past the limit for the rest of this conversation? "
                        + "Choose Stop to switch to a cheaper model or raise the limit in Settings.",
                "Continue past limit", "Stop", false);
        if (SwingUtilities.isEventDispatchThread()) {
            ask.run();
        } else {
            try {
                SwingUtilities.invokeAndWait(ask);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (java.lang.reflect.InvocationTargetException e) {
                log.warn("Could not show the spend limit prompt", e);
            }
        }
        refreshContextStats();
        return answer[0];
    }

    private void refreshContextStats() {
        runOnEdt(() -> {
            UsageStats.Snapshot snapshot = usageStats.snapshot();
            long contextTokens;
            boolean estimated;
            if (snapshot.calls() > 0 && snapshot.lastInputTokens() > 0) {
                contextTokens = snapshot.lastInputTokens();
                estimated = false;
            } else {
                contextTokens = ContextEstimator.estimateTokens(
                        resolveAttachmentMarkers(conversationTracker.historyCopy()));
                estimated = true;
            }
            String model = modelSelectorPanel.getSelectedModel();
            long contextWindow = model == null ? 0 : ModelCapabilityCatalog.getInstance()
                    .capabilities(model)
                    .map(ModelCapabilityCatalog.CapabilityInfo::getContextWindow)
                    .orElse(0L);
            SpendGuard guard = SpendGuard.getInstance();
            contextStatsLabel.showStats(contextTokens, estimated, contextWindow, snapshot, guard.evaluate());
            SpendGuard.Verdict warning = guard.takeWarning();
            if (warning != null) {
                transcript.addSystemMessage("Estimated spend is " + warning.describe()
                        + ". Requests stop at the limit unless you choose to continue.", ThemeColors.warning());
            }
        });
    }

    /**
     * Routes a model selection from the selector panel into the owning
     * provider service (via {@link AiResponseRouter#resolveAiService}, which
     * also sets the bare id on that service), refreshes the reasoning
     * controls, and (for Ollama) kicks off the live capability probe.
     */
    private void onModelSelected(String selectedModel) {
        log.info("Model selected: {}", selectedModel);
        if (interactionModeSelector != null) {
            interactionModeSelector.setModelSupportsAgent(
                    supportsAgent(selectedModel));
        }
        refreshQueueControls();
        if (activeSubmission != null) {
            modelSelectionDeferred = true;
            return;
        }
        AiService resolved = resolveAiService(selectedModel);
        if (opened) {
            updateJsr223Service(selectedModel);
        } else {
            jsr223UpdatePending = true;
        }
        reasoningControls.updateForModel(selectedModel);
        refreshContextStats();
        if (resolved != null && selectedModel != null && selectedModel.startsWith("ollama:")) {
            // Probe the local model's real capabilities in the background
            // and refresh the controls when the answer arrives.
            String ollamaModelId = selectedModel.substring(7);
            ollamaService.resolveThinkingCapability(ollamaModelId,
                    () -> reasoningControls.updateForModel(selectedModel));
        }
    }

    private void updateJsr223Service(String selectedModel) {
        jsr223UpdatePending = false;
        AiService resolved = resolveAiService(selectedModel);
        if (selectedModel != null && !selectedModel.isBlank() && resolved != null
                && !selectedModel.startsWith(StarterAiService.MODEL_PREFIX)) {
            int colon = selectedModel.indexOf(':');
            String bareModel = colon >= 0 ? selectedModel.substring(colon + 1) : selectedModel;
            JSR223ContextMenu.updateService(resolved, bareModel);
        } else {
            JSR223ContextMenu.updateService(null, null);
        }
    }

    /**
     * Shares the user's reasoning (thinking/effort) choices with every service.
     * Providers without reasoning support ignore the settings via the
     * {@link AiService#setReasoningSettings} default no-op. Also registers the
     * live Ollama capability probe with the capability registry.
     */
    private void injectReasoningSettings() {
        claudeService.setReasoningSettings(reasoningSettings);
        openAiService.setReasoningSettings(reasoningSettings);
        ollamaService.setReasoningSettings(reasoningSettings);
        deepseekService.setReasoningSettings(reasoningSettings);
        grokService.setReasoningSettings(reasoningSettings);
        metaMuseService.setReasoningSettings(reasoningSettings);
        bedrockService.setReasoningSettings(reasoningSettings);
        if (googleService != null) {
            googleService.setReasoningSettings(reasoningSettings);
        }
        org.qainsights.jmeter.ai.service.reasoning.ReasoningCapabilities
                .setOllamaThinkingProbe(ollamaService::probeThinkingCapability);
    }

    /**
     * Creates the chat panel containing the header, chat area and undo/redo keybindings.
     *
     * @param font the font to apply to the chat area
     * @return the assembled chat panel
     */
    private JPanel createChatPanel(Font font) {
        JPanel chatPanel = new JPanel(new BorderLayout());
        chatPanel.setBorder(BorderFactory.createEmptyBorder());
        // The chat behind it has the canvas color and keeps it after a theme change.
        chatPanel.setOpaque(false);
        chatPanel.add(createHeaderPanel(), BorderLayout.NORTH);

        transcript = new TranscriptView(font);
        transcript.setWelcomeUseCaseHandler(this::onWelcomeUseCaseSelected);
        transcript.setFollowUpHandler(suggestion -> loadPromptIntoComposer(suggestion.prompt()));
        transcript.setQuickReplies(quickReplyStore.load(), this::quickReply);
        transcript.setNextStepSink(suggestion -> {
            if (messageField instanceof RichComposerPane composer) {
                composer.setSuggestion(suggestion);
            }
        });
        transcript.setEditPromptHandler(this::loadPromptIntoComposer);
        transcript.setAssistantMetadataSupplier(this::currentAssistantMetadata);
        transcript.setBackground(ThemeColors.canvas());
        transcript.setOpaque(true);

        registerUndoRedoKeyBindings();
        registerPanelShortcuts();

        transcriptScrollPane = new JScrollPane(transcript);
        transcriptScrollPane.setBorder(BorderFactory.createEmptyBorder(
                0, UiTokens.SPACE_2, 0, UiTokens.SPACE_2));
        transcriptScrollPane.getViewport().setBackground(ThemeColors.canvas());
        org.qainsights.jmeter.ai.gui.ds.DsScrollPane.thinBar(transcriptScrollPane.getVerticalScrollBar());
        org.qainsights.jmeter.ai.gui.ds.DsScrollPane.thinBar(transcriptScrollPane.getHorizontalScrollBar());

        JPanel centerStack = new JPanel(new BorderLayout());
        centerStack.setOpaque(false);
        centerStack.add(createViewOnlyBanner(font), BorderLayout.NORTH);
        TranscriptScrollContainer scrollContainer = new TranscriptScrollContainer(transcriptScrollPane);
        quoteLayer = scrollContainer.quoteLayer();
        quoteLayer.setHandler(this::quoteIntoComposer,
                () -> messageField != null && messageField.isEnabled());
        centerStack.add(scrollContainer, BorderLayout.CENTER);
        chatPanel.add(centerStack, BorderLayout.CENTER);
        return chatPanel;
    }

    private JPanel createViewOnlyBanner(Font font) {
        viewOnlyBanner = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        viewOnlyBanner.setOpaque(true);
        viewOnlyBanner.setBackground(ThemeColors.elevatedSurface());
        viewOnlyBanner.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ThemeColors.separator()),
                BorderFactory.createEmptyBorder(
                        UiTokens.SPACE_1, UiTokens.SPACE_3, UiTokens.SPACE_1, UiTokens.SPACE_2)));

        viewOnlyBannerLabel = new JLabel();
        viewOnlyBannerLabel.putClientProperty("html.disable", Boolean.TRUE);
        viewOnlyBannerLabel.setFont(UiTokens.caption(font));
        viewOnlyBannerLabel.setForeground(ThemeColors.foreground());
        viewOnlyBanner.add(viewOnlyBannerLabel, BorderLayout.CENTER);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_1, 0));
        actions.setOpaque(false);

        openPreviewedButton = new QuietButton("Open this chat");
        openPreviewedButton.setFont(UiTokens.caption(font));
        openPreviewedButton.setForeground(ThemeColors.secondaryText());
        openPreviewedButton.setToolTipText("Switch to this chat and enable editing");
        openPreviewedButton.addActionListener(e -> openPreviewedSessionExplicitly());
        openPreviewedButton.setVisible(false);
        actions.add(openPreviewedButton);

        returnToRunningButton = new QuietButton("Return to running chat");
        returnToRunningButton.setFont(UiTokens.caption(font).deriveFont(Font.BOLD));
        returnToRunningButton.setForeground(ThemeColors.accentText());
        returnToRunningButton.setToolTipText("Switch back to the chat that is currently running");
        returnToRunningButton.addActionListener(e -> exitViewOnlySession());
        actions.add(returnToRunningButton);

        viewOnlyBanner.add(actions, BorderLayout.EAST);

        viewOnlyBanner.setVisible(false);
        return viewOnlyBanner;
    }

    private void appendVisibleBusyMessage(String message) {
        runOnEdt(() -> {
            TranscriptView visible = previewTranscript != null ? previewTranscript : transcript;
            visible.addSystemMessage(message, ThemeColors.error());
        });
    }

    /**
     * Registers undo and redo keyboard shortcuts on the chat area.
     */
    private void registerUndoRedoKeyBindings() {
        InputMap inputMap = transcript.getInputMap(
            JComponent.WHEN_IN_FOCUSED_WINDOW
        );
        ActionMap actionMap = transcript.getActionMap();

        inputMap.put(Constants.UNDO_KEY_STROKE, "undoAction");
        actionMap.put(
            "undoAction",
            new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    if (MessageDelivery.configured() == MessageDelivery.IMMEDIATE && isRequestBusy()) {
                        return;
                    }
                    switch (lastCommandType) {
                        case WRAP:
                            undoLastWrap();
                            break;
                        case SLA:
                            undoRedoDispatcher.undoLastSla();
                            break;
                        case LOAD:
                            undoRedoDispatcher.undoLastLoad();
                            break;
                        case PARAMETERIZE:
                            undoRedoDispatcher.undoLastParameterize();
                            break;
                        case AGENT:
                            undoAgentChanges();
                            break;
                        case LINT:
                            undoLastRename();
                            break;
                        default:
                            GuiPackage guiPackage = GuiPackage.getInstance();
                            if (guiPackage != null) {
                                JMeterTreeNode currentNode = guiPackage
                                    .getTreeListener()
                                    .getCurrentNode();
                                if (
                                    currentNode != null &&
                                    currentNode.getTestElement() instanceof
                                        TransactionController
                                ) {
                                    undoLastWrap();
                                } else {
                                    undoLastRename();
                                }
                            }
                            break;
                    }
                }
            }
        );

        inputMap.put(Constants.REDO_KEY_STROKE, "redoAction");
        actionMap.put(
            "redoAction",
            new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    if (MessageDelivery.configured() == MessageDelivery.IMMEDIATE && isRequestBusy()) {
                        return;
                    }
                    switch (lastCommandType) {
                        case WRAP:
                            showWrapRedoNotSupported();
                            break;
                        case SLA:
                            appendMessageToChat("Redo isn't available for `@sla`. Run the command again instead.");
                            break;
                        case LOAD:
                            appendMessageToChat("Redo isn't available for `@load`. Run the command again instead.");
                            break;
                        case PARAMETERIZE:
                            appendMessageToChat("Redo isn't available for Parameterize. Open the dialog again instead.");
                            break;
                        case AGENT:
                            appendMessageToChat("Redo isn't available for agent changes.");
                            break;
                        case LINT:
                            redoLastUndo();
                            break;
                        default:
                            GuiPackage guiPackage = GuiPackage.getInstance();
                            if (guiPackage != null) {
                                JMeterTreeNode currentNode = guiPackage
                                    .getTreeListener()
                                    .getCurrentNode();
                                if (
                                    currentNode != null &&
                                    currentNode.getTestElement() instanceof
                                        TransactionController
                                ) {
                                    showWrapRedoNotSupported();
                                } else {
                                    redoLastUndo();
                                }
                            }
                            break;
                    }
                }
            }
        );
    }

    /**
     * Creates the bottom panel containing the model selector row, navigation panel
     * and input panel.
     *
     * @param font the font to apply to the message input field
     * @return the assembled bottom panel
     */
    private JPanel createBottomPanel(Font font) {
        bottomPanel = new JPanel(new BorderLayout(0, UiTokens.SPACE_1)) {
            @Override
            public void doLayout() {
                boolean compact = getWidth() <= UiTokens.COMPOSER_COMPACT_WIDTH;
                int inset = compact ? UiTokens.SPACE_2 : UiTokens.COMPOSER_INSET;
                if (getInsets().left != inset) {
                    setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_2, inset, UiTokens.SPACE_2, inset));
                }
                inputOptionsRow.setCompact(compact);
                reasoningControls.setCompact(compact);
                super.doLayout();
            }
        };
        bottomPanel.setBackground(ThemeColors.canvas());
        bottomPanel.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_2, UiTokens.COMPOSER_INSET, UiTokens.SPACE_2, UiTokens.COMPOSER_INSET));

        attachmentBar = new AttachmentBar(attachmentRegistry,
                message -> runOnEdt(() -> transcript.addSystemMessage(message, ThemeColors.warning())));
        attachmentBar.setSelectedModelSupplier(modelSelectorPanel::getSelectedModel);
        transcript.setAttachmentLookup(attachmentRegistry::find);
        transcript.setSavePromptHandler(body -> PromptEditDialog
                .forNew(javax.swing.SwingUtilities.getWindowAncestor(this), promptLibrary(), body)
                .setVisible(true));

        queueStrip = new QueueStrip(this::resumeQueue, this::clearQueue);
        queueStrip.applyFont(font);
        bottomPanel.add(queueStrip, BorderLayout.NORTH);
        bottomPanel.add(createInputPanel(font), BorderLayout.CENTER);
        modelFooter = new ComposerRow(modelSelectorPanel, reasoningControls, contextStatsLabel);
        modelFooter.setBorder(BorderFactory.createEmptyBorder(0, UiTokens.SPACE_1, 0, UiTokens.SPACE_2));
        bottomPanel.add(modelFooter, BorderLayout.SOUTH);
        return bottomPanel;
    }

    /**
     * Creates the input panel containing the message text area and send button.
     *
     * @param font the font to apply to the message field
     * @return the assembled input panel
     */
    private JPanel createInputPanel(Font font) {
        geminiBorderPanel = new GeminiBorderPanel();

        RichComposerPane input = new RichComposerPane(2, 6, 20);
        input.setUndoRedoFallbacks(transcript.getActionMap().get("undoAction"),
                transcript.getActionMap().get("redoAction"));
        input.putClientProperty(javax.accessibility.AccessibleContext.ACCESSIBLE_NAME_PROPERTY, "Message Feather Wand");
        messageField = input;
        input.addPropertyChangeListener("enabled", event -> quoteLayer.availabilityChanged());
        messageField.setFont(font);
        
        // Remove line border and set empty border for messageField
        messageField.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_1 / 2, UiTokens.SPACE_2, UiTokens.SPACE_1 / 2, UiTokens.SPACE_2));
        messageField.setOpaque(false); // Make it non-opaque to use GeminiBorderPanel's background
        messageField.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusGained(java.awt.event.FocusEvent event) {
                geminiBorderPanel.setFocused(true);
            }

            @Override
            public void focusLost(java.awt.event.FocusEvent event) {
                geminiBorderPanel.setFocused(false);
            }
        });
        
        intellisense = new InputBoxIntellisense(messageField);
        intellisense.applyZoom(font, UiTokens.zoom());
        intellisense.setPromptLibrary(promptLibrary());
        intellisense.setSkillLibrary(skillLibrary());
        intellisense.setSkillsAvailableSupplier(() -> CommandDispatcher.shouldUseAgent(
                JMeterAgent.isEnabled(),
                interactionModeSelector != null && interactionModeSelector.isAgentSelected(),
                getSelectedModel()));
        intellisense.setSubmitAction(this::sendMessage);
        JMeterElementIntellisenseProvider elementProvider = JMeterElementIntellisenseProvider.live();
        intellisense.setElementProvider(elementProvider);
        input.setExactMentionResolver(typed -> {
            String token = "@" + (typed == null ? "" : typed.trim());
            return CommandIntellisenseProvider.isCommand(token)
                    ? java.util.Optional.empty()
                    : elementProvider.exactMatch(typed);
        });
        input.setTokenClickHandler(this::handleComposerTokenClick);

        // -----------------------------------------------------------------------
        // IME (Input Method Editor) awareness – fixes Chinese / Japanese / Korean
        // input on Windows 11.
        //
        // When the user types with an IME (e.g. Pinyin for Simplified Chinese)
        // the keyPressed ENTER event fires twice:
        //   1. While the candidate popup is open  → should confirm the character
        //   2. After the character is committed    → should send the message
        //
        // Without tracking composition state, the first ENTER is swallowed by
        // the KeyAdapter below and sendMessage() is called prematurely, breaking
        // Chinese input entirely.
        // -----------------------------------------------------------------------
        messageField.addInputMethodListener(
            new InputMethodListener() {
                @Override
                public void inputMethodTextChanged(InputMethodEvent event) {
                    AttributedCharacterIterator text = event.getText();
                    if (text != null) {
                        int composingChars =
                            (text.getEndIndex() - text.getBeginIndex()) -
                            event.getCommittedCharacterCount();
                        imeComposing = composingChars > 0;
                    } else {
                        imeComposing = false;
                    }
                }

                @Override
                public void caretPositionChanged(InputMethodEvent event) {
                    // no-op – only composition changes matter
                }
            }
        );

        messageField.addKeyListener(
            new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent e) {
                    if (e.isConsumed() || !queueKeysAvailable()) {
                        return;
                    }
                    if (KeyStroke.getKeyStrokeForEvent(e).getModifiers() == Constants.REDO_KEY_STROKE.getModifiers()) {
                        if (e.getKeyCode() == KeyEvent.VK_ENTER && canResumeQueue()) {
                            e.consume();
                            resumeQueue();
                        } else if (e.getKeyCode() == KeyEvent.VK_BACK_SPACE && submissions.hasPending()) {
                            e.consume();
                            clearQueue();
                        }
                        return;
                    }
                    // Only send on ENTER when:
                    //  - Shift is NOT held (plain Enter, not Shift+Enter newline)
                    //  - IME is NOT composing (avoid swallowing IME confirm key)
                    if (
                        e.getKeyCode() == KeyEvent.VK_ENTER &&
                        e.getModifiersEx() == 0
                    ) {
                        e.consume();
                        sendMessage();
                    } else if (
                        (e.getKeyCode() == KeyEvent.VK_UP || e.getKeyCode() == KeyEvent.VK_DOWN) &&
                        e.getModifiersEx() == 0 &&
                        steppingThroughSentMessages()
                    ) {
                        boolean up = e.getKeyCode() == KeyEvent.VK_UP;
                        if (up && messageField.getText().isEmpty() && submissions.hasPending()) {
                            e.consume();
                            editLastQueued();
                        } else if (showSentMessage(up ? sentMessages.older() : sentMessages.newer())) {
                            e.consume();
                        }
                    }
                }
            }
        );

        ComposerViewport composerViewport = new ComposerViewport(input, this::availableComposerHeight, attachmentBar);
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                // The composer budget uses the chat panel's height, even when the editor hasn't changed.
                composerViewport.revalidate();
                if (isShowing()) {
                    applyWidthBasedSidebarDefault();
                }
            }
        });
        input.setContentResizeListener(() -> {
            refreshDraftActions();
            composerViewport.revalidate();
            geminiBorderPanel.revalidate();
            bottomPanel.revalidate();
            revalidate();
        });
        geminiBorderPanel.add(composerViewport, BorderLayout.CENTER);

        messageField.setTransferHandler(new AttachmentTransferHandler(
                messageField.getTransferHandler(), attachmentBar::addFileAsync,
                pastedText -> input.tokenizePastedLinks(), attachmentBar::addImageAsync));

        interactionModeSelector = new InteractionModeSelector(JMeterAgent.isEnabled());
        interactionModeSelector.addModeChangeListener(this::refreshQueueControls);
        String selectedModel = modelSelectorPanel.getSelectedModel();
        if (selectedModel != null) {
            interactionModeSelector.setModelSupportsAgent(
                    supportsAgent(selectedModel));
        }
        inputOptionsRow = new InputOptionsRow(
                this, attachmentBar, interactionModeSelector, intellisense::insertMention, this::sendMessage);
        attachmentBar.setChangeListener(this::refreshDraftActions);
        refreshDraftActions();
        refreshQueueHint();
        geminiBorderPanel.add(inputOptionsRow, BorderLayout.SOUTH);

        return geminiBorderPanel;
    }

    private int availableComposerHeight() {
        int panelHeight = getHeight();
        if (panelHeight == 0) {
            return 0;
        }
        // Reserve space for the transcript as well as the controls above and below the editor.
        int reserved = UiTokens.SPACE_8
                + headerPanel.getPreferredSize().height
                + inputOptionsRow.getPreferredSize().height
                + modelFooter.getPreferredSize().height
                + ((BorderLayout) bottomPanel.getLayout()).getVgap() * (queueStrip.isVisible() ? 2 : 1)
                + verticalInsets(bottomPanel) + verticalInsets(geminiBorderPanel);
        if (attachmentBar.isVisible()) {
            reserved += attachmentBar.getPreferredSize().height;
        }
        if (queueStrip.isVisible()) {
            reserved += queueStrip.getPreferredSize().height;
        }
        return Math.max(1, Math.min(panelHeight / 2, panelHeight - reserved));
    }

    private static int verticalInsets(JComponent component) {
        Insets insets = component.getInsets();
        return insets.top + insets.bottom;
    }

    int preferredFloatingWidth() {
        RichComposerPane input = (RichComposerPane) messageField;
        Font placeholderFont = input.getFont().deriveFont(Font.PLAIN);
        int width = input.getFontMetrics(placeholderFont).stringWidth(input.getPlaceholder());
        for (JComponent component : java.util.List.of(input, geminiBorderPanel, bottomPanel)) {
            Insets insets = component.getInsets();
            width += insets.left + insets.right;
        }
        width = Math.max(getPreferredSize().width, width + UiTokens.SPACE_8);
        if (isSessionsSidebarVisible() || (!sidebarUserToggled && width >= SIDEBAR_AUTO_OPEN_WIDTH)) {
            width += sessionSidebar.getPreferredSize().width;
        }
        return width;
    }

    /**
     * Creates the header panel with title and new chat button.
     *
     * @return The header panel
     */
    private JPanel createHeaderPanel() {
        headerPanel = new JPanel(new BorderLayout());
        headerPanel.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                updateHeaderDensity(headerPanel.getWidth());
            }
        });
        headerPanel.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_2, UiTokens.SPACE_3, 0, UiTokens.SPACE_3));
        headerPanel.setBackground(ThemeColors.surface());

        JPanel titleRow = new JPanel(new BorderLayout(UiTokens.SPACE_3, 0));
        titleRow.setOpaque(false);
        titleRow.setBorder(BorderFactory.createEmptyBorder(0, 0, UiTokens.SPACE_2, 0));

        JPanel identityPanel = new JPanel();
        headerIdentity = identityPanel;
        identityPanel.setLayout(new BoxLayout(identityPanel, BoxLayout.X_AXIS));
        identityPanel.setOpaque(false);

        sidebarToggleButton = createStyledButton("", 16);
        sidebarToggleButton.iconOnly(UiTokens.HEADER_CONTROL_HEIGHT);
        sidebarToggleButton.setIcon(new ZoomIcon(SettingsIcon.SIDEBAR.at(UiTokens.SPACE_4)));
        sidebarToggleButton.setToolTipText(PanelShortcut.SESSIONS.tooltip("Show sessions sidebar"));
        sidebarToggleButton.getAccessibleContext().setAccessibleName("Toggle sessions sidebar");
        sidebarToggleButton.setAlignmentY(Component.CENTER_ALIGNMENT);
        sidebarToggleButton.addActionListener(e -> toggleSessionsSidebar());
        identityPanel.add(sidebarToggleButton);
        identityPanel.add(Box.createRigidArea(new Dimension(UiTokens.SPACE_2, 0)));

        JLabel mark = new JLabel(new ZoomIcon(BrandLogo.headerMark()));
        mark.setAlignmentY(Component.CENTER_ALIGNMENT);
        mark.getAccessibleContext().setAccessibleName("Feather Wand");
        identityPanel.add(mark);
        identityPanel.add(Box.createRigidArea(new Dimension(UiTokens.SPACE_2, 0)));

        titleStack = new JPanel();
        titleStack.setLayout(new BoxLayout(titleStack, BoxLayout.Y_AXIS));
        titleStack.setOpaque(false);
        titleLabel = new JLabel("Feather Wand");
        titleLabel.setFont(UiTokens.title(titleLabel.getFont()));
        titleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        versionLabel = new JLabel("JMeter Agent · v" + VersionUtils.getVersion());
        versionLabel.setFont(UiTokens.caption(versionLabel.getFont()));
        versionLabel.setForeground(ThemeColors.secondaryText());
        versionLabel.setAlignmentY(Component.CENTER_ALIGNMENT);
        updateBadge = new DsPill("", DsPill.Tone.ACCENT);
        updateBadge.putClientProperty("html.disable", Boolean.TRUE);
        updateBadge.setAlignmentY(Component.CENTER_ALIGNMENT);
        updateBadge.setVisible(false);
        updateBadge.onClick(this::openUpdateReleaseLink);
        updateBadgeGap = Box.createHorizontalStrut(UiTokens.SPACE_2);
        updateBadgeGap.setVisible(false);
        JPanel versionRow = new JPanel();
        versionRow.setLayout(new BoxLayout(versionRow, BoxLayout.X_AXIS));
        versionRow.setOpaque(false);
        versionRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        versionRow.add(versionLabel);
        versionRow.add(updateBadgeGap);
        versionRow.add(updateBadge);
        titleStack.add(titleLabel);
        titleStack.add(versionRow);
        titleStack.setAlignmentY(Component.CENTER_ALIGNMENT);
        identityPanel.add(titleStack);
        compactUpdateGap = Box.createHorizontalStrut(UiTokens.SPACE_2);
        compactUpdateGap.setVisible(false);
        compactUpdateBadge = new DsPill("", DsPill.Tone.ACCENT);
        compactUpdateBadge.putClientProperty("html.disable", Boolean.TRUE);
        compactUpdateBadge.setAlignmentY(Component.CENTER_ALIGNMENT);
        compactUpdateBadge.setVisible(false);
        compactUpdateBadge.onClick(this::openUpdateReleaseLink);
        identityPanel.add(compactUpdateGap);
        identityPanel.add(compactUpdateBadge);
        titleRow.add(identityPanel, BorderLayout.WEST);
        recordingEnabled = Boolean.parseBoolean(
                AiConfig.getProperty("jmeter.ai.record.enabled", "false"));
        if (recordingEnabled) {
            org.qainsights.jmeter.ai.record.RecordingSessionController recController =
                org.qainsights.jmeter.ai.record.RecordingSessionController.getInstance();
            org.qainsights.jmeter.ai.record.RecordingArtifactStore recStore =
                new org.qainsights.jmeter.ai.record.RecordingArtifactStore();
            recordingControl =
                new org.qainsights.jmeter.ai.record.RecordingControlPanel(recController, recStore);
            recordingControl.addPropertyChangeListener("recordingStatus",
                    event -> updateHeaderDensity(headerPanel.getWidth()));
        } else {
            // Discovery-only chip when recording is off; does not start sessions
            recordingControl = org.qainsights.jmeter.ai.record.DisabledRecordChip.create();
        }

        headerActions = createHeaderActionsPanel();
        titleRow.add(headerActions, BorderLayout.EAST);

        headerPanel.add(titleRow, BorderLayout.CENTER);
        headerSeparator = new JSeparator();
        headerSeparator.setForeground(ThemeColors.separator());
        headerPanel.add(headerSeparator, BorderLayout.SOUTH);
        return headerPanel;
    }

    private void openDonateLink() {
        Telemetry.record(TelemetryFeature.DONATE_CLICK);
        openLink(Constants.DONATE_LINK, "donate");
    }

    private void openWhatsNewLink() {
        Telemetry.record(TelemetryFeature.WHATS_NEW_CLICK);
        openLink(Constants.WHATS_NEW_LINK, "what's new");
    }

    private void openUpdateReleaseLink() {
        WelcomeCardStore.UpdateInfo info = availableUpdate;
        if (info == null) {
            return;
        }
        Telemetry.record(TelemetryFeature.UPDATE_BANNER_CLICK);
        openLink(info.releaseUrl(), "update");
    }

    DsPill updateBadge() {
        return updateBadge;
    }

    DsPill compactUpdateBadge() {
        return compactUpdateBadge;
    }

    private void syncCompactUpdateBadgeVisibility() {
        boolean showCompact = availableUpdate != null && titleStack != null && !titleStack.isVisible();
        if (compactUpdateGap != null) {
            compactUpdateGap.setVisible(showCompact);
        }
        if (compactUpdateBadge != null) {
            compactUpdateBadge.setVisible(showCompact);
        }
    }

    private void refreshUpdateBadge() {
        Optional<WelcomeCardStore.UpdateInfo> maybe = welcomeCardStore == null
                ? Optional.empty() : welcomeCardStore.availableUpdate();
        availableUpdate = maybe != null ? maybe.orElse(null) : null;
        if (updateBadge == null) {
            return;
        }
        boolean hasUpdate = availableUpdate != null;
        if (hasUpdate) {
            String tooltip = "Feather Wand " + availableUpdate.latestVersion()
                    + " is available. Click for release notes and update instructions.";
            String accessible = "Update available: version " + availableUpdate.latestVersion();
            updateBadge.setText("Update v" + availableUpdate.latestVersion());
            updateBadge.setToolTipText(tooltip);
            updateBadge.getAccessibleContext().setAccessibleName(accessible);
            if (compactUpdateBadge != null) {
                compactUpdateBadge.setText("v" + availableUpdate.latestVersion());
                compactUpdateBadge.setToolTipText(tooltip);
                compactUpdateBadge.getAccessibleContext().setAccessibleName(accessible);
            }
        }
        if (sessionMenu != null) {
            sessionMenu.setAvailableUpdate(
                    hasUpdate ? availableUpdate.latestVersion() : null,
                    hasUpdate ? this::openUpdateReleaseLink : null);
        }
        if (updateBadgeGap != null) {
            updateBadgeGap.setVisible(hasUpdate);
        }
        updateBadge.setVisible(hasUpdate);
        syncCompactUpdateBadgeVisibility();
        if (headerPanel != null && headerActions != null && headerIdentity != null
                && titleStack != null && sessionSidebar != null) {
            updateHeaderDensity(headerPanel.getWidth());
            refreshPanelMinimum();
        }
        revalidate();
        repaint();
    }

    private void openHelpLink() {
        openLink(Constants.HELP_LINK, "help");
    }

    private void openTestimonialLink() {
        Telemetry.record(TelemetryFeature.TESTIMONIAL_CLICK);
        openLink(Constants.TESTIMONIAL_LINK, "testimonial");
    }

    private void openWelcomeCard(WelcomeCardSpec card) {
        if (card == null) {
            return;
        }
        recordWelcomeImpressions(List.of(card));
        Telemetry.recordWelcomeCardClick(card.id());
        openLink(card.action().url(), card.id());
    }

    private void handleComposerTokenClick(ComposerToken token) {
        if (token.kind() == ComposerToken.Kind.ELEMENT) {
            JMeterElementNavigator.selectLive(token.element());
        } else if (token.kind() == ComposerToken.Kind.LINK) {
            String url = LinkTokenFactory.normalizeUrl(token.serialized());
            if (url.startsWith("http://") || url.startsWith("https://")) {
                openLink(url, "composer");
            }
        }
    }

    private void openLink(String url, String description) {
        openLink(this, url, description);
    }

    /** Opens a web link, or shows it over {@code parent} to copy when no browser can be started. */
    static void openLink(Component parent, String url, String description) {
        openLinkWithFallback(url,
                uri -> openWithSystemBrowser(uri, description),
                (failedUrl, failure) -> {
                    log.error("Failed to open {} link", description, failure);
                    requestOpenLinkFailureDialog(parent, failedUrl);
                });
    }

    @FunctionalInterface
    interface LinkOpener {
        CompletionStage<Void> open(URI uri) throws Exception;
    }

    static void openLinkWithFallback(String url, LinkOpener opener,
                                     BiConsumer<String, Throwable> failureHandler) {
        try {
            opener.open(new URI(url)).whenComplete((ignored, failure) -> {
                if (failure != null) {
                    failureHandler.accept(url, failure);
                }
            });
        } catch (Exception e) {
            failureHandler.accept(url, e);
        }
    }

    private static CompletionStage<Void> openWithSystemBrowser(URI uri, String description) throws Exception {
        boolean linux = "Linux".equals(System.getProperty("os.name"));
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
            try {
                Desktop.getDesktop().browse(uri);
                return CompletableFuture.completedFuture(null);
            } catch (IOException | UnsupportedOperationException e) {
                if (!linux) {
                    throw e;
                }
                log.debug("Desktop browsing failed for {}, trying xdg-open", description, e);
            }
        }
        if (!linux) {
            throw new UnsupportedOperationException("Desktop browsing is unavailable");
        }
        Process process = new ProcessBuilder("xdg-open", uri.toASCIIString())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
        return process.onExit().thenApply(completed -> {
            if (completed.exitValue() != 0) {
                throw new CompletionException(
                        new IOException("xdg-open exited with status " + completed.exitValue()));
            }
            return null;
        });
    }

    private static void requestOpenLinkFailureDialog(Component parent, String url) {
        if (!GraphicsEnvironment.isHeadless()) {
            SwingUtilities.invokeLater(() -> showOpenLinkFailureDialog(parent, url));
        }
    }

    static void showOpenLinkFailureDialog(Component parent, String url) {
        JPanel content = new JPanel(new BorderLayout(UiTokens.SPACE_2, UiTokens.SPACE_2));
        content.add(new JLabel("Couldn't open your browser. Open this link manually:"), BorderLayout.NORTH);
        JTextField linkField = new JTextField(url, 42);
        linkField.setEditable(false);
        linkField.setCaretPosition(0);
        DsButton copyButton = new DsButton("Copy link", DsButton.Kind.OUTLINED);
        copyButton.getAccessibleContext().setAccessibleName("Copy link");
        copyButton.addActionListener(event -> Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new java.awt.datatransfer.StringSelection(url), null));
        JPanel linkRow = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        linkRow.add(new DsField(linkField), BorderLayout.CENTER);
        linkRow.add(copyButton, BorderLayout.EAST);
        content.add(linkRow, BorderLayout.CENTER);
        DsMessage.show(parent, "Open link", content);
    }

    private JPanel createHeaderActionsPanel() {
        JPanel panel = new JPanel(new FlowLayout(
                FlowLayout.RIGHT, UiTokens.HEADER_ACTION_GAP, 0));
        panel.setOpaque(false);
        panel.add(recordingControl);

        sessionMenu = new SessionMenuButton(
                this, this::buildDisplayedSession, this::openProviderSetup,
                new SessionMenuButton.ExtraActions(
                        this::openHelpLink,
                        this::openWhatsNewLink,
                        this::openTestimonialLink,
                        this::openDonateLink,
                        this::startGuidedFirstRun,
                        () -> McpServerMenuItem.showDialogFor(this)));
        panel.add(sessionMenu);

        QuietButton newChatButton = createStyledButton("", 16);
        newChatButton.iconOnly(UiTokens.HEADER_CONTROL_HEIGHT);
        newChatButton.setIcon(new ZoomIcon(SettingsIcon.NEW_CHAT.at(UiTokens.SPACE_4)));
        newChatButton.setToolTipText(PanelShortcut.NEW_CONVERSATION.tooltip("Start a new conversation"));
        newChatButton.getAccessibleContext().setAccessibleName("Start a new conversation");
        newChatButton.addActionListener(e -> requestNewConversation());
        panel.add(newChatButton);
        agentViewButton = createStyledButton("", 16);
        agentViewButton.iconOnly(UiTokens.HEADER_CONTROL_HEIGHT);
        agentViewButton.setIcon(new ZoomIcon(ActionIcons.agentView(16)));
        agentViewButton.setToolTipText("Agent view (" + FeatherWandToolbar.viewShortcutHint() + ")");
        agentViewButton.getAccessibleContext().setAccessibleName("Open Agent view");
        agentViewButton.addActionListener(e -> {
            if (switchWorkspaceView != null) {
                switchWorkspaceView.run();
            }
        });
        agentViewButton.setVisible(false);
        panel.add(agentViewButton);
        workspaceViewModel = new JComboBox<>(WorkspaceView.values());
        workspaceViewSelector = new SegmentedControl<>(
                workspaceViewModel, WorkspaceView::label, FlowLayout.RIGHT,
                UiTokens.SPACE_2, 2, UiTokens.HEADER_CONTROL_HEIGHT - 4);
        workspaceViewSelector.setAnimatedSelection(true);
        workspaceViewSelector.setItemToolTipText(WorkspaceView.AGENT, "Show Feather Wand Agent view");
        workspaceViewSelector.setItemToolTipText(WorkspaceView.IDE, "Return to the JMeter IDE");
        workspaceViewSelector.setVisible(false);
        workspaceViewModel.addActionListener(event -> {
            if (agentView && workspaceViewModel.getSelectedItem() == WorkspaceView.IDE
                    && switchWorkspaceView != null) {
                workspaceViewSwitchPending = true;
                Runnable switchWhenSettled = () -> {
                    boolean shouldSwitch = workspaceViewSwitchPending
                            && agentView
                            && switchWorkspaceView != null
                            && workspaceViewModel.getSelectedItem() == WorkspaceView.IDE;
                    workspaceViewSwitchPending = false;
                    if (shouldSwitch) {
                        switchWorkspaceView.run();
                    }
                };
                if (workspaceViewSelector.isShowing() && !MotionTokens.isReduceMotionEnabled()) {
                    SwingUtilities.invokeLater(() -> {
                        if (workspaceViewSwitchPending) {
                            workspaceViewSelector.whenSelectionSettled(switchWhenSettled);
                        }
                    });
                } else {
                    workspaceViewSelector.whenSelectionSettled(switchWhenSettled);
                }
            } else if (workspaceViewModel.getSelectedItem() == WorkspaceView.AGENT) {
                workspaceViewSwitchPending = false;
            }
        });
        panel.add(workspaceViewSelector);
        peekPlanButton = createStyledButton("", 16);
        peekPlanButton.iconOnly(UiTokens.HEADER_CONTROL_HEIGHT);
        peekPlanButton.setIcon(new ZoomIcon(ActionIcons.peekPlan(16)));
        peekPlanButton.setDisabledIcon(ActionIcons.mutedIcon(peekPlanButton.getIcon()));
        peekPlanButton.setToolTipText("Peek plan");
        peekPlanButton.getAccessibleContext().setAccessibleName("Peek plan");
        peekPlanButton.setVisible(false);
        peekPlanButton.addActionListener(event -> togglePlanPeek());
        panel.add(peekPlanButton);
        panelPlacementButton = createStyledButton("", 16);
        panelPlacementButton.iconOnly(UiTokens.HEADER_CONTROL_HEIGHT);
        panelPlacementButton.addActionListener(e -> togglePanelPlacement.run());
        panelPlacementButton.setVisible(false);
        panel.add(panelPlacementButton);
        return panel;
    }

    @Override
    public Component dialogParent() {
        return isShowing() ? this : CommandCallback.super.dialogParent();
    }

    void configurePanelPlacement(Runnable toggle, boolean floating) {
        configurePanelPlacement(toggle, switchWorkspaceView, floating);
    }

    void configurePanelPlacement(Runnable toggle, Runnable switchView, boolean floating) {
        togglePanelPlacement = toggle;
        switchWorkspaceView = switchView;
        String label = floating ? "Dock" : "Pop out";
        panelPlacementButton.setIcon(new ZoomIcon(
                (floating ? SettingsIcon.DOCK : SettingsIcon.POP_OUT).at(UiTokens.SPACE_4)));
        panelPlacementButton.setToolTipText(PanelShortcut.PLACEMENT.tooltip(label));
        panelPlacementButton.getAccessibleContext().setAccessibleName(label);
        panelPlacementButton.setVisible(!agentView);
        agentViewButton.setVisible(!agentView);
        peekPlanButton.setVisible(agentView);
        refreshPeekPlanAvailability();
        refreshPanelMinimum();
    }

    void setAgentView(boolean on, Runnable switchView) {
        if (on == agentView) {
            if (on) {
                switchWorkspaceView = switchView;
                refreshPeekPlanAvailability();
            }
            return;
        }
        if (on) {
            sidebarVisibleBeforeAgentView = isSessionsSidebarVisible();
            agentView = true;
            switchWorkspaceView = switchView;
            setSessionsSidebarVisible(true, false);
            panelPlacementButton.setVisible(false);
            agentViewButton.setVisible(false);
            workspaceViewModel.setSelectedItem(WorkspaceView.AGENT);
            workspaceViewSelector.setVisible(true);
            peekPlanButton.setVisible(true);
            refreshPeekPlanAvailability();
            if (reopenPinnedPeek && peekPlanButton.isEnabled()) {
                showPlanPeek();
            }
        } else {
            reopenPinnedPeek = isPlanPeekOpen() && planPeekPanel.isPinned();
            closePlanPeek(false);
            agentView = false;
            observePeekModel(null);
            workspaceViewSwitchPending = false;
            switchWorkspaceView = null;
            workspaceViewSelector.setVisible(false);
            peekPlanButton.setVisible(false);
            panelPlacementButton.setVisible(togglePanelPlacement != null);
            agentViewButton.setVisible(togglePanelPlacement != null);
            setSessionsSidebarVisible(sidebarVisibleBeforeAgentView, false);
        }
        refreshPanelMinimum();
        updateHeaderDensity(headerPanel.getWidth());
    }

    private boolean hasOpenTestPlan(JMeterTreeModel model) {
        if (model == null || !(model.getRoot() instanceof JMeterTreeNode root)) {
            return false;
        }
        if (root.getTestElement() instanceof TestPlan) {
            return true;
        }
        for (int index = 0; index < root.getChildCount(); index++) {
            if (((JMeterTreeNode) root.getChildAt(index)).getTestElement() instanceof TestPlan) {
                return true;
            }
        }
        return false;
    }

    private void observePeekModel(JMeterTreeModel model) {
        if (peekAvailabilityModel == model) {
            return;
        }
        if (peekAvailabilityModel != null) {
            peekAvailabilityModel.removeTreeModelListener(peekAvailabilityListener);
        }
        peekAvailabilityModel = model;
        if (model != null) {
            model.addTreeModelListener(peekAvailabilityListener);
        }
    }

    private void refreshPeekPlanAvailability() {
        if (!agentView || peekPlanButton == null) {
            return;
        }
        GuiPackage gui = GuiPackage.getInstance();
        JMeterTreeModel model = gui == null ? null : gui.getTreeModel();
        observePeekModel(model);
        boolean available = hasOpenTestPlan(model);
        peekPlanButton.setEnabled(available);
        peekPlanButton.setToolTipText(available ? "Peek plan" : "Open a test plan to peek");
        if (isPlanPeekOpen()) {
            if (available) {
                planPeekPanel.bindModel();
            } else {
                closePlanPeek(false);
            }
        }
    }

    private void togglePlanPeek() {
        refreshPeekPlanAvailability();
        if (!agentView || !peekPlanButton.isEnabled()) {
            return;
        }
        if (isPlanPeekOpen()) {
            closePlanPeek(true);
            return;
        }
        showPlanPeek();
        planPeekPanel.open();
    }

    private void showPlanPeek() {
        PlanPeekPanel panel = ensurePlanPeekPanel();
        panel.setVisible(true);
        if (panel.getParent() != this) {
            add(panel, BorderLayout.EAST);
        }
        peekPlanButton.setSelected(true);
        peekPlanButton.setIcon(new ZoomIcon(ActionIcons.peekPlanSelected(16)));
        revalidate();
        repaint();
    }

    private PlanPeekPanel ensurePlanPeekPanel() {
        if (planPeekPanel == null) {
            planPeekPanel = new PlanPeekPanel(
                    () -> closePlanPeek(true),
                    () -> {
                        if (switchWorkspaceView != null) {
                            switchWorkspaceView.run();
                        }
                    },
                    this::planPeekReservedWidth,
                    this::focusComposer);
            planPeekPanel.setElementMentionHandler(mention -> {
                if (messageField instanceof RichComposerPane composer) {
                    composer.requestFocusInWindow();
                    composer.insertElementMentionAtCaret(mention);
                } else if (messageField != null) {
                    messageField.requestFocusInWindow();
                    messageField.replaceSelection("[" + mention.name() + "] ");
                }
                focusComposer();
            });
            commandDispatcher.glowController().setPeekActivityListener(node -> {
                if (planPeekPanel != null) {
                    planPeekPanel.highlightAgentActivity(node);
                }
            });
        }
        return planPeekPanel;
    }

    private boolean isPlanPeekOpen() {
        return planPeekPanel != null && planPeekPanel.getParent() == this;
    }

    private int planPeekReservedWidth() {
        int sidebarWidth = 0;
        if (sessionSidebar != null && sessionSidebar.isVisible()) {
            sidebarWidth = sessionSidebar.getWidth();
            if (sidebarWidth <= 0) {
                sidebarWidth = sessionSidebar.getPreferredSize().width;
            }
        }
        return sidebarWidth + (mainContentPanel == null ? 0 : mainContentPanel.getMinimumSize().width);
    }

    private void closePlanPeek(boolean returnFocus) {
        if (planPeekPanel != null) {
            planPeekPanel.unbindModel();
            if (planPeekPanel.getParent() == this) {
                remove(planPeekPanel);
            }
        }
        if (peekPlanButton != null) {
            peekPlanButton.setSelected(false);
            peekPlanButton.setIcon(new ZoomIcon(ActionIcons.peekPlan(16)));
        }
        revalidate();
        repaint();
        if (returnFocus) {
            focusComposer();
        }
    }

    private void closePlanPeekIfUnpinned() {
        if (isPlanPeekOpen() && !planPeekPanel.isPinned()) {
            closePlanPeek(false);
        }
    }

    @Override
    protected boolean processKeyBinding(KeyStroke key, KeyEvent event, int condition, boolean pressed) {
        // Swing gives the focused reply first chance. Hovering alone leaves focus in the composer.
        if (condition == WHEN_ANCESTOR_OF_FOCUSED_COMPONENT && pressed && QuickReplyStrip.EDIT_KEY.equals(key)
                && messageField.isEnabled() && QuickReplyStrip.editAt(transcript, transcript.getMousePosition(true))) {
            return true;
        }
        return super.processKeyBinding(key, event, condition, pressed);
    }

    private void registerPanelShortcuts() {
        InputMap windowInputs = getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        ActionMap actions = getActionMap();

        windowInputs.put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "stopResponse");
        actions.put("stopResponse", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                stopCurrentResponse();
            }
        });

        InputMap panelInputs = getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
        panelInputs.put(PanelShortcut.RESUME_QUEUE.keyStroke(), "resumeQueue");
        actions.put("resumeQueue", new AbstractAction() {
            @Override
            public boolean isEnabled() {
                return queueKeysAvailable() && canResumeQueue();
            }

            @Override
            public void actionPerformed(ActionEvent e) {
                resumeQueue();
            }
        });
        panelInputs.put(PanelShortcut.CLEAR_QUEUE.keyStroke(), "clearQueue");
        actions.put("clearQueue", new AbstractAction() {
            @Override
            public boolean isEnabled() {
                return queueKeysAvailable() && submissions.hasPending();
            }

            @Override
            public void actionPerformed(ActionEvent e) {
                clearQueue();
            }
        });
        panelInputs.put(PanelShortcut.PLACEMENT.keyStroke(), "togglePanelPlacement");
        actions.put("togglePanelPlacement", new AbstractAction() {
            @Override
            public boolean isEnabled() {
                return togglePanelPlacement != null && !agentView;
            }

            @Override
            public void actionPerformed(ActionEvent e) {
                if (togglePanelPlacement != null && !agentView) {
                    togglePanelPlacement.run();
                }
            }
        });
        panelInputs.put(PanelShortcut.SESSIONS.keyStroke(), "toggleSessionsSidebar");
        actions.put("toggleSessionsSidebar", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                toggleSessionsSidebar();
            }
        });
        panelInputs.put(PanelShortcut.PALETTE.keyStroke(), "commandPalette");
        actions.put("commandPalette", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                CommandCenterController controller = CommandCenterController.current();
                if (controller != null && controller.isEnabled()) {
                    controller.open(AiChatPanel.this);
                } else {
                    CommandPalette.open(AiChatPanel.this, paletteCommands());
                }
            }
        });
        panelInputs.put(PanelShortcut.MODEL.keyStroke(), "openModelPicker");
        actions.put("openModelPicker", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (modelSelectorPanel != null) {
                    modelSelectorPanel.openPopup();
                }
            }
        });
        // JMeter binds the former keys to Start no pauses and Debug on. Name the new key instead of
        // letting a habit start a test.
        showNewKey(panelInputs, actions, KeyEvent.VK_N, PanelShortcut.NEW_CONVERSATION);
        showNewKey(panelInputs, actions, KeyEvent.VK_D, PanelShortcut.PLACEMENT);
    }

    /**
     * Every Swing text field uses Ctrl+Shift+O itself, to flip its writing direction, so the key would never
     * reach the panel from the composer.
     */
    private boolean dispatchNewConversation(KeyEvent event) {
        if (event.getID() != KeyEvent.KEY_PRESSED
                || !PanelShortcut.NEW_CONVERSATION.keyStroke().equals(KeyStroke.getKeyStrokeForEvent(event))
                || PanelShortcut.NEW_CONVERSATION.takenBySuperKey()
                || !SwingUtilities.isDescendingFrom(event.getComponent(), this)) {
            return false;
        }
        requestNewConversation();
        return true;
    }

    private void showNewKey(InputMap inputs, ActionMap actions, int formerKey, PanelShortcut shortcut) {
        String name = "moved-" + shortcut;
        inputs.put(PanelShortcut.withShift(formerKey), name);
        actions.put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                DsToast.info(AiChatPanel.this, shortcut.takenBySuperKey()
                        ? "Super Key uses " + shortcut.keyText() + ", so " + shortcut.label() + " has no key."
                        : shortcut.label() + " is now " + shortcut.hint() + ".");
            }
        });
    }

    /** Panel actions first, then everything in the More menu, collected fresh so toggles show their state. */
    List<CommandPalette.Command> paletteCommands() {
        List<CommandPalette.Command> commands = new ArrayList<>();
        commands.add(new CommandPalette.Command(
                "New conversation", PanelShortcut.NEW_CONVERSATION.hint(), SettingsIcon.NEW_CHAT, this::requestNewConversation));
        commands.add(new CommandPalette.Command(
                "Toggle sessions sidebar", PanelShortcut.SESSIONS.hint(), SettingsIcon.SIDEBAR, this::toggleSessionsSidebar));
        if (modelSelectorPanel != null) {
            commands.add(new CommandPalette.Command(
                    "Switch model", PanelShortcut.MODEL.hint(), SettingsIcon.MODEL, modelSelectorPanel::openPopup));
        }
        if (togglePanelPlacement != null && !agentView) {
            commands.add(new CommandPalette.Command(
                    "Pop out / dock Feather Wand", PanelShortcut.PLACEMENT.hint(), SettingsIcon.POP_OUT, togglePanelPlacement));
        }
        if (sessionMenu != null) {
            commands.addAll(sessionMenu.commands());
        }
        return commands;
    }

    static String shortcutHint(String key) {
        boolean mac = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("mac");
        return mac ? "\u2318\u21E7" + key : "Ctrl+Shift+" + key;
    }

    private void onWelcomeUseCaseSelected(WelcomeUseCaseGrid.UseCase useCase) {
        if (useCase == null) {
            return;
        }
        Telemetry.record(TelemetryFeature.CHAT_STARTER_PICK);
        if ("record_flow".equals(useCase.id()) && openRecordSetup()) {
            return;
        }
        loadPromptIntoComposer(useCase.prompt());
    }

    /** Opens recording setup, as the Record button does. */
    boolean openRecordSetup() {
        if (recordingControl instanceof org.qainsights.jmeter.ai.record.RecordingControlPanel recPanel) {
            recPanel.openSetupIfOff();
            return true;
        }
        if (recordingControl instanceof AbstractButton recordBtn) {
            recordBtn.doClick();
            return true;
        }
        return false;
    }

    public void prefillPrompt(String text) {
        runOnEdt(() -> loadPromptIntoComposer(text));
    }

    private void loadPromptIntoComposer(String text) {
        if (text == null || !messageField.isEnabled()) {
            return;
        }
        messageField.setText(text);
        messageField.setCaretPosition(messageField.getDocument().getLength());
        messageField.requestFocusInWindow();
    }

    /** Appends selected chat text to the draft as a quote, leaving the caret ready for the question. */
    void quoteIntoComposer(String selection) {
        if (!messageField.isEnabled() || selection.isBlank()) {
            return;
        }
        String appendix = SelectionQuoteLayer.quoteAppendix(composerText(), selection);
        messageField.setCaretPosition(messageField.getDocument().getLength());
        messageField.replaceSelection(appendix);
        messageField.requestFocusInWindow();
    }

    void showSettings(java.awt.Window owner) {
        showSettings(owner, null);
    }

    void showSettings(java.awt.Window owner, SettingsDialog.Section section) {
        if (section == null) {
            sessionMenu.showSettingsDialog(owner);
        } else {
            SettingsLauncher.open(owner, this, section);
        }
    }

    void editQuickReplies(java.awt.Window owner) {
        new QuickReplyDialog(owner, messageField.getFont(), quickReplyStore,
                replies -> transcript.setQuickReplies(replies, this::quickReply)).setVisible(true);
    }

    private void quickReply(String prompt, boolean edit) {
        if (edit) {
            if (messageField.isEnabled()) {
                int end = messageField.getDocument().getLength();
                messageField.setCaretPosition(end);
                messageField.replaceSelection(end == 0 ? prompt : "\n" + prompt);
                messageField.requestFocusInWindow();
            }
            return;
        }
        if (!canSubmit()) {
            return;
        }
        if ((activePlanReview != null && activePlanReview.isPending())
                || (activeQuestion != null && activeQuestion.isPending())) {
            DsToast.info(this, "Answer the pending Agent question or review before sending a quick reply.");
            return;
        }
        if (armedRecordingDirectory() != null) {
            DsToast.info(this, "Finish or cancel recording before sending a quick reply.");
            return;
        }
        if (!SpendGuard.getInstance().permit()) {
            refreshContextStats();
            return;
        }
        // Submit independently of any draft, rich mentions or pending attachments.
        submit(captureSubmission(prompt, prompt, List.of(), null));
    }

    private void retryChat(RetryPrompt prompt) {
        if (prompt == retryPrompt && !isRequestBusy() && !confirmingQueueDiscard
                && (!submissions.hasPending() || submissions.isPaused())) {
            Submission retry = captureSubmission("", "", List.of(),
                    () -> commandDispatcher.submitChat(prompt.display(), prompt.model()));
            submissions.begin(retry);
            dispatchSubmission(retry);
        }
    }

    @Override
    public void onUserSubmission(String displayMessage) {
        if (displayMessage != null) {
            closePlanPeekIfUnpinned();
        }
        agentUndoScope++;
        if (displayMessage == null) {
            releaseAgentUndo(false);
        }
        shownSentMessage = null;
        if (displayMessage == null) {
            sentMessages.clear();
        } else {
            sentMessages.add(displayMessage);
        }
        retryPrompt = null;
        transcript.setRetryHandler(null);
    }

    @Override
    public void onRetryableChat(String displayMessage, String modelMessage) {
        RetryPrompt prompt = new RetryPrompt(displayMessage, modelMessage);
        retryPrompt = prompt;
        transcript.setRetryHandler(() -> retryChat(prompt));
    }

    private String currentAssistantMetadata() {
        String selected = modelSelectorPanel == null ? null : getSelectedModel();
        if (selected == null || selected.isBlank()) {
            return null;
        }
        String displayModel = ModelDisplay.parse(selected)[0];
        String mode = isAgentModeSelected() ? "Agent" : "Chat";
        return displayModel + " \u00B7 " + mode;
    }

    /** True when the input is empty or still holds, unedited, the sent message last put there. */
    private boolean steppingThroughSentMessages() {
        String text = messageField.getText();
        if (text.isEmpty()) {
            sentMessages.rewind();
            return true;
        }
        return composerText().equals(shownSentMessage);
    }

    private boolean showSentMessage(String message) {
        if (message == null) {
            return false;
        }
        RichComposerPane composer = messageField instanceof RichComposerPane pane ? pane : null;
        String suggestion = composer == null ? null : composer.getSuggestion();
        intellisense.withoutSuggestions(() -> {
            messageField.setText(message);
            messageField.setCaretPosition(messageField.getDocument().getLength());
        });
        if (composer != null) {
            // stepping back down to the empty input shows the suggested next message again
            composer.setSuggestion(suggestion);
        }
        shownSentMessage = composerText();
        return true;
    }

    private boolean requestNewConversation() {
        if (isRequestBusy() && !canSwitchDuringStream()) {
            appendVisibleBusyMessage("Wait for the current chat action to finish first.");
            return false;
        }
        boolean busy = currentCancelHandle != null;
        boolean hasPendingFiles = attachmentBar != null && attachmentBar.hasAttachments();
        if (busy || hasPendingFiles) {
            String message = busy
                    ? "A response is still running. Stop it and start a new conversation?"
                    : "You have attached files not yet sent. Clear them and start a new conversation?";
            String confirmLabel = busy ? "Stop and start new" : "Clear and start new";
            if (!DsConfirm.ask(this, "Start new conversation", message, confirmLabel, "Cancel", false)) {
                return false;
            }
        }
        if (!confirmQueueDiscard()) {
            return false;
        }
        startNewConversation();
        return true;
    }

    void updateHeaderDensity(int width) {
        if (recordingControl == null && titleStack == null) {
            return;
        }
        int requiredFullWidth = Math.max(UiTokens.HEADER_COMPACT_WIDTH, measureFullHeaderWidth());
        boolean narrow = width < requiredFullWidth;
        if (recordingControl != null) {
            if (recordingControl instanceof org.qainsights.jmeter.ai.record.RecordingControlPanel recordingPanel) {
                recordingPanel.setCompact(narrow);
            }
        }
        if (titleStack != null) {
            int compactWithTitle = measureCompactHeaderWidthWithTitle();
            boolean ultraNarrow = width > 0 && width < compactWithTitle;
            titleStack.setVisible(!ultraNarrow && (!narrow || !recordingEnabled));
            syncCompactUpdateBadgeVisibility();
            refreshPanelMinimum();
        }
    }

    private int measureFullHeaderWidth() {
        if (headerPanel == null || headerPanel.getComponentCount() == 0
                || !(headerPanel.getComponent(0) instanceof JPanel titleRow)) {
            return UiTokens.HEADER_COMPACT_WIDTH;
        }
        Insets insets = headerPanel.getInsets();
        int total = insets.left + insets.right + UiTokens.SPACE_3;
        total += headerIdentity.getPreferredSize().width + headerActions.getPreferredSize().width
                - compactUpdateVisibleWidth();
        if (titleStack != null && !titleStack.isVisible()) {
            total += titleStack.getPreferredSize().width;
        }
        if (recordingControl instanceof org.qainsights.jmeter.ai.record.RecordingControlPanel recordingPanel) {
            total += recordingPanel.expandedPreferredWidth() - recordingPanel.getPreferredSize().width;
        }
        return total;
    }

    private int measureCompactHeaderWidthWithTitle() {
        if (headerPanel == null || headerPanel.getComponentCount() == 0
                || !(headerPanel.getComponent(0) instanceof JPanel titleRow)) {
            return UiTokens.HEADER_COMPACT_WIDTH;
        }
        Insets insets = headerPanel.getInsets();
        int total = insets.left + insets.right + UiTokens.SPACE_3 - compactUpdateVisibleWidth();
        for (Component child : titleRow.getComponents()) {
            total += child.getPreferredSize().width;
        }
        if (titleStack != null && !titleStack.isVisible()) {
            total += titleStack.getPreferredSize().width;
        }
        return total;
    }

    private int compactUpdateVisibleWidth() {
        if (compactUpdateBadge == null || !compactUpdateBadge.isVisible()) {
            return 0;
        }
        int gapWidth = compactUpdateGap != null && compactUpdateGap.isVisible()
                ? compactUpdateGap.getPreferredSize().width : 0;
        return gapWidth + compactUpdateBadge.getPreferredSize().width;
    }

    private void refreshPanelMinimum() {
        if (headerPanel == null || headerActions == null || headerIdentity == null
                || titleStack == null || sessionSidebar == null) {
            return;
        }
        Insets headerInsets = headerPanel.getInsets();
        Insets actionsInsets = headerActions.getInsets();
        int gap = ((FlowLayout) headerActions.getLayout()).getHgap();
        int width = headerInsets.left + headerInsets.right + UiTokens.SPACE_3
                + actionsInsets.left + actionsInsets.right + gap + headerIdentity.getPreferredSize().width;
        if (titleStack.isVisible()) {
            width -= titleStack.getPreferredSize().width;
        }
        for (Component action : headerActions.getComponents()) {
            if (action.isVisible()) {
                width += gap + (action instanceof org.qainsights.jmeter.ai.record.RecordingControlPanel recordingPanel
                        ? recordingPanel.compactPreferredWidth() : action.getPreferredSize().width);
            }
        }
        if (isSessionsSidebarVisible()) {
            width += sessionSidebar.getPreferredSize().width;
        }
        Dimension minimum = new Dimension(Math.max(350, width), 400);
        if (!minimum.equals(getMinimumSize())) {
            setMinimumSize(minimum);
            revalidate();
        }
    }

    /**
     * Creates a quiet rounded button with the requested label size.
     *
     * @param text     the button label
     * @param fontSize the bold font size
     * @return the configured JButton
     */
    private QuietButton createStyledButton(String text, int fontSize) {
        QuietButton button = new QuietButton(text);
        button.setFont(button.getFont().deriveFont(Font.BOLD, fontSize));
        if (text == null || text.isEmpty()) {
            button.iconOnly();
        }

        // Subtle theme-aware hover tint and focus treatment are supplied
        // by the shared quiet button primitive for every look-and-feel.
        return button;
    }

    private AiServiceHolder getServiceHolder() {
        AiServiceHolder holder = new AiServiceHolder();
        holder.setClaudeService(claudeService);
        holder.setOpenAiService(openAiService);
        holder.setOllamaService(ollamaService);
        holder.setDeepseekService(deepseekService);
        holder.setGoogleService(googleService);
        holder.setGrokService(grokService);
        holder.setOpenRouterService(openRouterService);
        holder.setMetaMuseService(metaMuseService);
        holder.setBedrockService(bedrockService);
        holder.setCodexService(codexService);
        holder.setClaudeCodeService(claudeCodeService);
        holder.setOpenCodeService(openCodeService);
        holder.setAppleFoundationAiService(appleFoundationAiService);
        holder.setStarterService(starterService);
        return holder;
    }

    /**
     * Loads the available models in the background.
     */
    private void loadModelsInBackground() {
        loadModelsInBackground(null);
    }

    private void loadModelsInBackground(String modelToPreserve) {
        int generation = modelLoadGeneration.incrementAndGet();
        modelsDiscovered = false;
        new SwingWorker<List<String>, Void>() {
            @Override
            protected List<String> doInBackground() {
                return Models.loadAllModels(getServiceHolder());
            }

            @Override
            protected void done() {
                if (generation != modelLoadGeneration.get()) {
                    return;
                }
                try {
                    List<String> models = get();
                    cliProviderReady = models.stream().anyMatch(model ->
                            model.startsWith(CodexCliProvider.MODEL_PREFIX)
                                    || model.startsWith(ClaudeCodeCliProvider.MODEL_PREFIX)
                                    || model.startsWith(OpenCodeCliProvider.MODEL_PREFIX));
                    // Get the default model ID
                    String defaultModelId = Models.defaultChatModel(models, claudeService.getCurrentModel());
                    log.info("Default model ID: {}", defaultModelId);
                    List<String> featuredModels = new ArrayList<>(openRouterService == null
                            ? List.of() : openRouterService.featuredModelIds());
                    if (openCodeService != null) {
                        featuredModels.addAll(openCodeService.getOpenCodeProvider().featuredModelIds());
                    }
                    modelSelectorPanel.setFeaturedModels(featuredModels);
                    modelSelectorPanel.setModels(models, defaultModelId);
                    // A restored session carries its model; reselect it now that
                    // the list is available (no-op when the model is gone).
                    if (restoredSessionModel != null) {
                        modelSelectorPanel.applyIfAvailable(restoredSessionModel);
                    }
                    if (modelToPreserve != null) {
                        modelSelectorPanel.applyIfAvailable(modelToPreserve);
                    }
                    selectFirstModelForPendingProvider(models);
                    refreshWelcomeIfReady();
                } catch (Exception e) {
                    log.error("Failed to load models", e);
                } finally {
                    if (generation == modelLoadGeneration.get()) {
                        modelsDiscovered = true;
                        maybeAutoOpenProviderSetup();
                        runPendingExplanation();
                    }
                }
            }
        }
            .execute();
    }

    /**
     * The subscription CLI providers offered in the model picker footer. A
     * provider that is switched off in the properties is hidden entirely.
     */
    void reloadProviders() {
        reloadProviders(null);
    }

    private void reloadProviders(String modelToPreserve) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> reloadProviders(modelToPreserve));
            return;
        }
        initProviderServices();
        modelSelectorPanel.setCliProviders(enabledCliProviders());
        loadModelsInBackground(modelToPreserve);
    }

    void reloadProvidersAfterSave(ProviderSetupOption option) {
        reloadProvidersAfterSave(option, true);
    }

    void reloadProvidersAfterSave(ProviderSetupOption option, boolean verified) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> reloadProvidersAfterSave(option, verified));
            return;
        }
        if (option == null) {
            return;
        }
        if (option == ProviderSetupOption.SMART_ROUTING) {
            pendingProviderSelection = null;
            pendingProviderVerified = true;
            reloadProviders(modelSelectorPanel.getSelectedModel());
            return;
        }
        pendingProviderSelection = option;
        pendingProviderVerified = verified;
        reloadProviders();
    }

    void openProviderSetup() {
        openProviderSetup(null);
    }

    private void openProviderSetup(ProviderSetupOption initialOption) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> openProviderSetup(initialOption));
            return;
        }
        Telemetry.record(TelemetryFeature.SETUP_OPEN);
        ProviderSetupDialog dialog = new ProviderSetupDialog(
                SwingUtilities.getWindowAncestor(this),
                (option, verified) -> reloadProvidersAfterSave(option, verified),
                ollamaDetected,
                initialOption);
        dialog.setOnKeyRemoved(() -> {
            pendingProviderSelection = null;
            pendingProviderVerified = true;
            reloadProviders(modelSelectorPanel.getSelectedModel());
        });
        dialog.setVisible(true);
    }

    AiResponseRouter aiResponseRouter() {
        return aiResponseRouter;
    }

    private void selectFirstModelForPendingProvider(List<String> models) {
        if (pendingProviderSelection == null) {
            return;
        }
        ProviderSetupOption connected = pendingProviderSelection;
        String firstMatch = null;
        int matchCount = 0;
        for (String model : models) {
            if (modelBelongsToProvider(model, connected)) {
                if (firstMatch == null) {
                    firstMatch = model;
                }
                matchCount++;
            }
        }
        if (firstMatch != null) {
            modelSelectorPanel.select(firstMatch);
            pendingProviderSelection = null;
            String confirmation = providerSaveNotice(
                    connected.displayName(), matchCount, pendingProviderVerified);
            pendingProviderVerified = true;
            boolean welcomeShowing = transcript != null && transcript.isWelcomeShowing();
            boolean advanceWizard = firstRunWizardActive && autoAdvanceFirstRunOnConnect
                    && welcomeShowing && providerStatus().hasAgentCapableProvider();
            if (advanceWizard || (firstRunWizardActive && autoAdvanceFirstRunOnConnect && !welcomeShowing)) {
                autoAdvanceFirstRunOnConnect = false;
            }
            if (advanceWizard) {
                firstRunStep = FirstRunWizardCard.Step.TARGET;
            }
            if (transcript != null) {
                transcript.showInlineNotice(confirmation);
                if (advanceWizard) {
                    showWelcomeForCurrentConfig();
                    return;
                }
            }
            focusComposer();
        }
    }

    static String providerSaveNotice(String providerName, int modelCount, boolean verified) {
        if (!verified) {
            return providerName + " saved - couldn't verify the connection";
        }
        return providerName + " connected - "
                + modelCount + (modelCount == 1 ? " model" : " models");
    }

    private static boolean modelBelongsToProvider(String model, ProviderSetupOption option) {
        return switch (option) {
            case FREE -> model.startsWith(StarterAiService.MODEL_PREFIX);
            case ANTHROPIC -> !model.contains(":");
            case OPENAI -> model.startsWith("openai:");
            case GEMINI -> model.startsWith("google:");
            case DEEPSEEK -> model.startsWith("deepseek:");
            case GROK -> model.startsWith("grok:");
            case OPENROUTER -> model.startsWith(OpenRouterAiService.MODEL_PREFIX);
            case META_MUSE -> model.startsWith("meta:");
            case OLLAMA -> model.startsWith("ollama:");
            case APPLE_ON_DEVICE -> model.startsWith(AppleFoundationAiService.MODEL_PREFIX);
            case OPENCODE -> model.startsWith(OpenCodeCliProvider.MODEL_PREFIX);
            case CODEX -> model.startsWith(CodexCliProvider.MODEL_PREFIX);
            case CLAUDE_CODE -> model.startsWith(ClaudeCodeCliProvider.MODEL_PREFIX);
            case SMART_ROUTING -> false;
        };
    }

    private List<SubscriptionCliProvider> enabledCliProviders() {
        List<SubscriptionCliProvider> providers = new ArrayList<>();
        for (CliSubscriptionAiService service : List.of(codexService, claudeCodeService, openCodeService)) {
            if (service.getProvider().isEnabled()) {
                providers.add(service.getProvider());
            }
        }
        return providers;
    }

    /**
     * Displays a welcome message in the chat area.
     */
    private void displayWelcomeMessage() {
        log.info("Displaying welcome message");
        long generation = ++welcomeGeneration;
        recordedWelcomeImpressions.clear();
        welcomeRefreshPending = welcomeCardStore.refreshAsync(updated ->
                SwingUtilities.invokeLater(() -> applyRemoteWelcomeCards(generation, updated)));
        activeWelcomeCards = welcomeCardStore.currentCards();
        refreshUpdateBadge();
        firstRunWizardActive = firstRunState.shouldAutoShow(
                sessionStore.hasAnySavedSessions(), providerStatus().isReady());
        autoAdvanceFirstRunOnConnect = false;
        firstRunStep = defaultFirstRunStep();
        showWelcomeForCurrentConfig();
        if (!providerStatus().isReady()) {
            probeOllamaAvailability();
        }
    }

    private FirstRunWizardCard.Step defaultFirstRunStep() {
        boolean canLaunchTargetImmediately = providerStatus().hasAgentCapableProvider()
                || (StarterAiService.isEnabled() && !firstRunState.isStarterAgentRunUsed());
        return canLaunchTargetImmediately
                ? FirstRunWizardCard.Step.TARGET
                : FirstRunWizardCard.Step.PROVIDER;
    }

    private void applyRemoteWelcomeCards(long generation, List<WelcomeCardSpec> updated) {
        if (generation != welcomeGeneration) {
            return;
        }
        welcomeRefreshPending = false;
        refreshUpdateBadge();
        boolean changed = !updated.equals(activeWelcomeCards);
        activeWelcomeCards = updated;
        if (!transcript.isWelcomeShowing()) {
            return;
        }
        if (changed) {
            FirstRunWizardCard wizardCard = null;
            if (firstRunWizardActive) {
                WelcomePanel existingWelcome = transcript.welcomePanel();
                FirstRunWizardCard existingWizard = existingWelcome != null ? existingWelcome.wizardCard() : null;
                wizardCard = existingWizard != null ? existingWizard : createFirstRunWizardCard();
            }
            transcript.showWelcome(lastShownWelcome,
                    lastWelcomeHasConnectButton ? this::openProviderSetup : null,
                    activeWelcomeCards, this::openWelcomeCard, wizardCard);
        }
        recordWelcomeImpressions(activeWelcomeCards);
    }

    private void recordWelcomeImpressions(List<WelcomeCardSpec> cards) {
        if (cards == null) {
            return;
        }
        for (WelcomeCardSpec card : cards) {
            if (recordedWelcomeImpressions.add(card.id())) {
                welcomeImpression.accept(card.id());
            }
        }
    }

    private ProviderStatus providerStatus() {
        return ProviderStatus.fromConfig(() -> AppleFoundationHelper.cachedStatus()
                .map(AppleFoundationHelper.Status::isAvailable)
                .orElse(false), cliProviderReady);
    }

    private void refreshWelcomeIfReady() {
        if (!transcript.isWelcomeShowing()) {
            return;
        }
        if (firstRunWizardActive) {
            WelcomePanel wp = transcript.welcomePanel();
            FirstRunWizardCard existing = wp != null ? wp.wizardCard() : null;
            String preservedUrl = existing != null && existing.urlTextField() != null
                    ? existing.urlTextField().getText() : "";
            if (autoAdvanceFirstRunOnConnect && providerStatus().hasAgentCapableProvider()) {
                autoAdvanceFirstRunOnConnect = false;
                firstRunStep = FirstRunWizardCard.Step.TARGET;
                showWelcomeForCurrentConfig();
                restoreWizardUrl(preservedUrl);
                return;
            }
            if (existing != null) {
                FirstRunWizardCard.State prev = existing.state();
                ProviderStatus currentStatus = providerStatus();
                boolean currentStarterEnabled = StarterAiService.isEnabled();
                boolean currentStarterUsed = firstRunState.isStarterAgentRunUsed();
                String currentProviderLabel = activeProviderDisplayName();
                if (prev.providerReady() != currentStatus.isReady()
                        || prev.agentCapableProvider() != currentStatus.hasAgentCapableProvider()
                        || prev.starterEnabled() != currentStarterEnabled
                        || prev.starterAgentRunUsed() != currentStarterUsed
                        || !java.util.Objects.equals(prev.activeProviderLabel(), currentProviderLabel)) {
                    if (firstRunStep == FirstRunWizardCard.Step.TARGET
                            && !currentStatus.hasAgentCapableProvider()
                            && (!currentStarterEnabled || currentStarterUsed)) {
                        firstRunStep = FirstRunWizardCard.Step.PROVIDER;
                    }
                    showWelcomeForCurrentConfig();
                    restoreWizardUrl(preservedUrl);
                }
            }
            return;
        }
        boolean showConnect = !providerStatus().isReady();
        String welcome = showConnect && StarterAiService.isEnabled() ? WelcomeMessages.freeWelcome()
                : WelcomeMessages.forCurrentConfig(ollamaDetected, cliProviderReady);
        if (!welcome.equals(lastShownWelcome) || showConnect != lastWelcomeHasConnectButton) {
            if (showConnect) {
                Telemetry.record(TelemetryFeature.WELCOME_NO_PROVIDER);
            }
            transcript.showWelcome(welcome, showConnect ? this::openProviderSetup : null,
                    currentWelcomeCards(), this::openWelcomeCard, null);
            if (!welcomeRefreshPending) {
                recordWelcomeImpressions(currentWelcomeCards());
            }
            WelcomeMessages.onShown(welcome);
            lastShownWelcome = welcome;
            lastWelcomeHasConnectButton = showConnect;
        }
    }

    private void restoreWizardUrl(String preservedUrl) {
        if (preservedUrl == null || preservedUrl.isEmpty()) {
            return;
        }
        WelcomePanel wp = transcript.welcomePanel();
        FirstRunWizardCard rebuilt = wp != null ? wp.wizardCard() : null;
        if (rebuilt != null && rebuilt.urlTextField() != null) {
            rebuilt.urlTextField().setText(preservedUrl);
        }
    }

    private void showWelcomeForCurrentConfig() {
        boolean showConnect = !providerStatus().isReady();
        String welcome = showConnect && StarterAiService.isEnabled() ? WelcomeMessages.freeWelcome()
                : WelcomeMessages.forCurrentConfig(ollamaDetected, cliProviderReady);
        if (showConnect) {
            Telemetry.record(TelemetryFeature.WELCOME_NO_PROVIDER);
        }
        FirstRunWizardCard wizardCard = firstRunWizardActive ? createFirstRunWizardCard() : null;
        if (wizardCard != null && !firstRunShownRecorded) {
            firstRunShownRecorded = true;
            Telemetry.record(TelemetryFeature.FIRST_RUN_SHOWN);
        }
        transcript.showWelcome(welcome, showConnect ? this::openProviderSetup : null,
                currentWelcomeCards(), this::openWelcomeCard, wizardCard);
        if (!welcomeRefreshPending) {
            recordWelcomeImpressions(currentWelcomeCards());
        }
        if (wizardCard == null) {
            WelcomeMessages.onShown(welcome);
        }
        lastShownWelcome = welcome;
        lastWelcomeHasConnectButton = showConnect;
    }

    private FirstRunWizardCard createFirstRunWizardCard() {
        ProviderStatus status = providerStatus();
        FirstRunWizardCard.State wizardState = new FirstRunWizardCard.State(
                firstRunStep,
                status.isReady(),
                status.hasAgentCapableProvider(),
                activeProviderDisplayName(),
                StarterAiService.isEnabled(),
                firstRunState.isStarterAgentRunUsed(),
                FirstRunTarget.demoTarget());
        Font cardBaseFont = messageField != null ? messageField.getFont() : UIManager.getFont("Label.font");
        return new FirstRunWizardCard(
                wizardState,
                cardBaseFont,
                () -> {
                    autoAdvanceFirstRunOnConnect = true;
                    openProviderSetup();
                },
                () -> {
                    firstRunState.markDismissed();
                    firstRunWizardActive = false;
                    autoAdvanceFirstRunOnConnect = false;
                    Telemetry.record(TelemetryFeature.FIRST_RUN_SKIPPED);
                    showWelcomeForCurrentConfig();
                },
                step -> firstRunStep = step,
                (choice, target) -> launchGuidedFirstRun(choice, target));
    }

    private void launchGuidedFirstRun(FirstRunWizardCard.ProviderChoice choice, FirstRunTarget target) {
        if (isRequestBusy() || submissions.hasPending()) {
            return;
        }
        firstRunWizardActive = false;
        autoAdvanceFirstRunOnConnect = false;
        if (choice == FirstRunWizardCard.ProviderChoice.CONNECTED_AGENT) {
            String agentModel = resolveAgentCapableModel();
            if (agentModel != null && modelSelectorPanel != null
                    && !agentModel.equals(modelSelectorPanel.getSelectedModel())) {
                modelSelectorPanel.applyIfAvailable(agentModel);
            }
            if (interactionModeSelector != null) {
                interactionModeSelector.selectAgentIfSupported();
            }
        }
        String prompt = FirstRunTools.buildUserPrompt(target);
        onUserSubmission(prompt);
        addUserToConversationHistory(prompt);
        appendUserMessage(prompt);
        TestPlanContext plan = TestPlanContext.currentForRun();
        startDirectSubmission(() -> guidedFirstRunRunner.run(choice, target, this::openProviderSetup,
                () -> retryGuidedFirstRun(choice, target, plan)));
    }

    /** The button stays in the chat, so by now another plan may be open or messages may be waiting. */
    void retryGuidedFirstRun(FirstRunWizardCard.ProviderChoice choice, FirstRunTarget target, TestPlanContext plan) {
        if (isRequestBusy()) {
            appendRedMessage("Wait for the current chat action to finish first.");
        } else if (submissions.hasPending()) {
            appendRedMessage("Resume or clear the queued messages first, then try again.");
        } else if (plan.isPresent() && !plan.matchesOpenPlan() && !plan.matchesFirstSave()) {
            appendRedMessage("Another test plan is open now. Open the earlier plan to try again there.");
        } else {
            launchGuidedFirstRun(choice, target);
        }
    }

    void startGuidedFirstRun() {
        if (isRequestBusy()) {
            return;
        }
        if (!transcript.isWelcomeShowing() && !requestNewConversation()) {
            return;
        }
        firstRunWizardActive = true;
        autoAdvanceFirstRunOnConnect = false;
        firstRunStep = defaultFirstRunStep();
        Telemetry.record(TelemetryFeature.FIRST_RUN_REPLAYED);
        showWelcomeForCurrentConfig();
    }

    boolean isFirstRunWizardActive() {
        return firstRunWizardActive;
    }

    @Override
    public String resolveAgentCapableModel() {
        String selected = modelSelectorPanel == null ? null : modelSelectorPanel.getSelectedModel();
        if (selected != null && !selected.isBlank() && CommandDispatcher.isAgentCapableModel(selected)) {
            return selected;
        }
        if (modelSelectorPanel != null) {
            for (String candidate : modelSelectorPanel.availableModels()) {
                if (CommandDispatcher.isAgentCapableModel(candidate)) {
                    return candidate;
                }
            }
        }
        return null;
    }

    private String activeProviderDisplayName() {
        String modelToInspect = resolveAgentCapableModel();
        if (modelToInspect == null || modelToInspect.isBlank()) {
            modelToInspect = modelSelectorPanel == null ? "" : modelSelectorPanel.getSelectedModel();
        }
        if (modelToInspect != null && !modelToInspect.isBlank()) {
            for (ProviderSetupOption option : ProviderSetupOption.values()) {
                if (option != ProviderSetupOption.SMART_ROUTING && option != ProviderSetupOption.FREE
                        && modelBelongsToProvider(modelToInspect, option)) {
                    return option.displayName();
                }
            }
        }
        return providerStatus().hasAgentCapableProvider() ? "Connected provider" : "Free";
    }

    private List<WelcomeCardSpec> currentWelcomeCards() {
        if (activeWelcomeCards == null) {
            activeWelcomeCards = welcomeCardStore.currentCards();
        }
        return activeWelcomeCards;
    }

    @Override
    public void addNotify() {
        super.addNotify();
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(newConversationKey);
        if (!opened) {
            opened = true;
            if (jsr223UpdatePending) {
                updateJsr223Service(getPickerModel());
            }
        }
        GuiPackage gui = GuiPackage.getInstance();
        if (smokeRuns == null) {
            smokeRuns = SmokeRunEvents.subscribe(this::appendSmokeRun);
        }
        if (gui != null && planTree == null) {
            planTree = gui.getTreeListener().getJTree();
            if (planTree != null) {
                planTree.addPropertyChangeListener("model", planTreeModelListener);
                refreshSidebarPlan();
            }
        }
        refreshPeekPlanAvailability();
    }

    @Override
    public void removeNotify() {
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(newConversationKey);
        observePeekModel(null);
        if (smokeRuns != null) {
            smokeRuns.close();
            smokeRuns = null;
        }
        if (!preservingUndoOnRemoval) {
            agentUndoScope++;
            releaseAgentUndo(false);
        }
        if (planTree != null) {
            planTree.removePropertyChangeListener("model", planTreeModelListener);
            planTree = null;
        }
        refreshSidebarPlan();
        super.removeNotify();
    }

    void preserveUndoOnRemoval(Runnable remove) {
        preservingUndoOnRemoval = true;
        try {
            remove.run();
        } finally {
            preservingUndoOnRemoval = false;
        }
    }

    void hideFromDock(javax.swing.JSplitPane splitPane) {
        preserveUndoOnRemoval(() -> {
            SidePanelDock.undock(splitPane);
            splitPane.setRightComponent(null);
        });
    }

    private void refreshSidebarPlan() {
        if (sessionSidebar != null) {
            sessionSidebar.setCurrentTestPlanKey(
                    org.qainsights.jmeter.ai.service.session.TestPlanContext.current().key());
        }
    }

    private void probeOllamaAvailability() {
        if (ollamaProbeStarted) {
            return;
        }
        ollamaProbeStarted = true;
        OllamaAiService service = ollamaService;
        new SwingWorker<Boolean, Void>() {
            @Override
            protected Boolean doInBackground() {
                return service.isReachable();
            }

            @Override
            protected void done() {
                try {
                    if (get() && !providerStatus().isReady()) {
                        ollamaDetected = true;
                        refreshWelcomeIfReady();
                    }
                } catch (Exception ignored) {
                    // Keep the setup welcome when the local probe fails.
                }
            }
        }.execute();
    }

    /** The session attachment registry (package-private for tests). */
    AttachmentRegistry attachmentRegistry() {
        return attachmentRegistry;
    }

    /** The shared prompt library, loaded on first use (package-private for tests). */
    org.qainsights.jmeter.ai.service.prompts.PromptLibrary promptLibrary() {
        if (promptLibrary == null) {
            promptLibrary = org.qainsights.jmeter.ai.service.prompts.PromptLibrary.load();
        }
        return promptLibrary;
    }

    /** The shared skill library, loaded on first use (package-private for tests). */
    org.qainsights.jmeter.ai.service.skills.SkillLibrary skillLibrary() {
        if (skillLibrary == null) {
            skillLibrary = org.qainsights.jmeter.ai.service.skills.SkillLibrary.load();
        }
        return skillLibrary;
    }

    /**
     * Starts a new conversation by clearing the chat area and conversation history.
     */
    void startNewConversation() {
        if ((isRequestBusy() && !canSwitchDuringStream()) || !confirmQueueDiscard()) {
            return;
        }
        if (isViewingOtherSession()) {
            clearViewOnlySession(true);
        }
        log.info("Starting new conversation");
        Telemetry.record(TelemetryFeature.NEW_CHAT);
        // a reply still streaming belongs to the outgoing session, not the new one
        stopCurrentResponse();

        // Archive the outgoing session (autosave keeps it current), then start a fresh id
        conversationTracker.rotate(modelSelectorPanel.getSelectedModel(), attachmentRegistry.all());
        usageStats.reset();
        refreshContextStats();

        // Clear the transcript
        interactionModeSelector.resetReviewMode();
        transcript.clearTranscript();

        // Clear pending attachments and the registry
        attachmentBar.clear();
        attachmentRegistry.clear();

        // Reset the last command type
        lastCommandType = LastCommandType.NONE;
        onUserSubmission(null);

        // Display welcome message
        displayWelcomeMessage();
    }

    /**
     * Sends the message from the input field to the chat.
     */
    private void sendMessage() {
        if (!canSubmit()) {
            return;
        }
        String text = composerText().trim();
        String displayText = composerDisplayText().trim();
        if (attachmentRegistry.hasPendingImages() && !attachmentBar.checkImageSupportedForCurrentModel()) {
            return;
        }
        if (text.isEmpty() && !attachmentBar.hasAttachments()) {
            return;
        }
        if (!"@usage".equals(CommandDispatcher.getCommand(text)) && !SpendGuard.getInstance().permit()) {
            refreshContextStats();
            return;
        }
        closePlanPeekIfUnpinned();
        if (activeQuestion != null && activeQuestion.isPending() && !attachmentBar.hasAttachments()
                && CommandDispatcher.getCommand(text).isEmpty() && activeQuestion.answerWithText(text)) {
            clearMessageField();
            return;
        }
        List<Attachment> attachments = attachmentRegistry.detachPending();
        attachmentBar.clear();
        clearMessageField();
        submit(captureSubmission(displayText, text, attachments, null));
    }

    private boolean isRequestBusy() {
        return isSerialRequestBusy() || !immediateChats.isEmpty();
    }

    private boolean isSerialRequestBusy() {
        return activeSubmission != null || inputBlocked || currentCancelHandle != null;
    }

    private boolean canSwitchDuringStream() {
        return currentCancelHandle != null && (streamingChat || activeSubmission == null);
    }

    private boolean canSubmit() {
        if (isViewingOtherSession() || confirmingQueueDiscard
                || (MessageDelivery.configured() == MessageDelivery.WAIT
                        && (isRequestBusy() || submissions.hasPending()))) {
            return false;
        }
        if (submissions.isFull()) {
            appendRedMessage("The message queue is full (" + SubmissionQueue.LIMIT
                    + " pending). Remove a message or wait for it to send.");
            return false;
        }
        return true;
    }

    private Submission captureSubmission(String display, String prompt, List<Attachment> attachments,
                                         Runnable dispatch) {
        return captureSubmission(display, prompt, attachments, dispatch, true);
    }

    private Submission captureSubmission(String display, String prompt, List<Attachment> attachments,
                                         Runnable dispatch, boolean mayBeRecordingBrief) {
        String model = getPickerModel();
        boolean agent = interactionModeSelector != null && interactionModeSelector.isAgentSelected();
        String recording = mayBeRecordingBrief && dispatch == null
                && (activeSubmission == null || !activeSubmission.recording())
                && submissions.pending().stream().noneMatch(Submission::recording) ? armedRecordingDirectory() : null;
        ChatSnapshot chat = null;
        if (MessageDelivery.configured() == MessageDelivery.IMMEDIATE && AiConfig.isStreamingEnabled()
                && dispatch == null && !agent && recording == null
                && CommandDispatcher.getCommand(prompt).isEmpty()
                && !JMeterElementRequestHandler.mayEditPlan(prompt)) {
            var stream = aiResponseRouter.concurrentChatStream(model);
            if (stream != null) {
                chat = new ChatSnapshot(stream,
                        List.copyOf(conversationTracker.historyBeforeConcurrentPrompt(
                                isSerialRequestBusy() && conversationTracker.lastTurnIsUser(),
                                immediateChats.values().stream().map(run -> run.historyIndex)
                                        .collect(java.util.stream.Collectors.toSet()))),
                        System.currentTimeMillis(), TestPlanContext.current());
            }
        }
        return new Submission(conversationTracker.sessionId(), currentPlanRoot(),
                display, prompt, attachments, model, agent,
                interactionModeSelector == null ? AgentReviewMode.configured() : interactionModeSelector.reviewMode(),
                recording,
                "@sla".equals(CommandDispatcher.getCommand(prompt))
                        ? org.qainsights.jmeter.ai.sla.SlaCommandHandler.selectedNode() : null,
                chat,
                dispatch);
    }

    private static Object currentPlanRoot() {
        GuiPackage gui = GuiPackage.getInstance();
        if (gui == null || gui.getTreeModel() == null) {
            return null;
        }
        var roots = gui.getTreeModel().getTestPlan().list();
        return roots.isEmpty() ? null : roots.iterator().next();
    }

    private void submit(Submission item) {
        if (item.chat() != null && !submissions.hasPending() && canStartImmediateChat()) {
            startImmediateChat(item);
        } else if (isRequestBusy() || submissions.hasPending()) {
            submissions.enqueue(item);
            if (MessageDelivery.configured() == MessageDelivery.IMMEDIATE) {
                if (activeSubmission != null && !streamingChat && stopAndSend == null
                        && (activeSubmission.agent() || activeSubmission.recording()
                                || activeSubmission.dispatch() != null || !CommandDispatcher.getCommand(
                                        activeSubmission.prompt()).isEmpty())) {
                    if (activePlanReview != null && activePlanReview.isPending()) {
                        queueNotice = "Waiting for the Plan Review decision.";
                    } else if (activeQuestion != null && activeQuestion.isPending()) {
                        queueNotice = "Waiting for your answer to the Agent's question.";
                    } else if (testRunActive()) {
                        waitForTestRun = true;
                        queueNotice = "Waiting for the active test run.";
                    } else if (currentCancelHandle != null) {
                        stopAndSend = activeSubmission;
                        queueNotice = "Stopping the current request before sending.";
                        stopCurrentResponse();
                    } else {
                        queueNotice = "The current action cannot be stopped safely.";
                    }
                } else if (stopAndSend == null && !waitForTestRun) {
                    if (item.chat() != null) {
                        queueNotice = "Waiting for an available Chat slot.";
                    } else if (!item.agent() && !item.recording()
                            && JMeterElementRequestHandler.mayEditPlan(item.prompt())) {
                        queueNotice = "Chat mode can't change the test plan; a read-only reply is queued.";
                    } else if (item.agent() || item.recording() || item.dispatch() != null
                            || !CommandDispatcher.getCommand(item.prompt()).isEmpty()) {
                        queueNotice = "Plan actions run one at a time.";
                    } else {
                        queueNotice = "This provider or setting sends one reply at a time.";
                    }
                }
            }
            refreshQueueControls();
        } else {
            submissions.begin(item);
            dispatchSubmission(item);
        }
    }

    private boolean canStartImmediateChat() {
        return !isSerialRequestBusy() && immediateChats.size() < IMMEDIATE_CHAT_LIMIT;
    }

    private void startImmediateChat(Submission item) {
        attachmentRegistry.registerDispatched(item.attachments());
        String markers = attachmentMarkers(item);
        long id = ++nextChatId;
        onUserSubmission(item.display() + markers);
        Telemetry.noteModel(item.model());
        Telemetry.record(TelemetryFeature.CHAT_MESSAGE);
        Telemetry.recordChatProvider(item.model());
        transcript.addUserMessage(item.display() + markers);
        MessageCard card = transcript.beginImmediateReply(ModelDisplay.parse(item.model())[0] + " · Chat",
                () -> stopImmediateChat(id));
        int historyIndex = conversationTracker.addConcurrentPrompt(item.prompt() + markers,
                item.chat().sentAt(), item.chat().plan(), getPickerModel(), attachmentRegistry.all());
        var run = new RunningChat(item, card, historyIndex);
        immediateChats.put(id, run);
        ArrayList<String> history = new ArrayList<>(item.chat().priorTurns());
        history.add(item.prompt() + markers);
        boolean includeImages = org.qainsights.jmeter.ai.service.attach.ImageAttachmentCodec
                .supportsImageInput(item.model());
        List<String> requestHistory = item.agent() ? history : PlanOutline.attach(history, PlanOutline.current());
        List<String> request = NextStep.withInstruction(requestHistory.stream()
                .map(turn -> attachmentRegistry.resolveInlineMarkers(turn, includeImages)).toList());
        try {
            run.cancel = item.chat().stream().start(request,
                    token -> SwingUtilities.invokeLater(() -> appendImmediateToken(id, token)),
                    () -> SwingUtilities.invokeLater(() -> finishImmediateChat(id, null)),
                    error -> SwingUtilities.invokeLater(() -> finishImmediateChat(id, error)));
        } catch (RuntimeException error) {
            SwingUtilities.invokeLater(() -> finishImmediateChat(id, error));
        }
        refreshDeliveryPreference();
    }

    private void appendImmediateToken(long id, String token) {
        RunningChat run = immediateChats.get(id);
        if (run != null && !run.stopped && token != null && !token.isEmpty()) {
            if (run.answer.length() == 0) {
                run.card.setPlainContent("");
            }
            run.answer.append(token);
            String visible = run.shown.accept(token);
            if (!visible.isEmpty()) {
                run.visible.append(visible);
                transcript.appendImmediateReply(run.card, visible);
            }
        }
    }

    private void stopImmediateChat(long id) {
        RunningChat run = immediateChats.get(id);
        if (run == null || run.stopped) {
            return;
        }
        run.stopped = true;
        Telemetry.record(TelemetryFeature.OUTCOME_CANCELLED);
        transcript.finishImmediateReply(run.card, immediateAnswer(run, false), false);
        if (run.cancel != null) {
            try {
                run.cancel.run();
            } catch (RuntimeException error) {
                log.warn("Could not cancel the Chat stream", error);
            }
        }
        refreshQueueControls();
    }

    /** An unfinished reply keeps only what was shown, so a half-written tag stays hidden. */
    private static String immediateAnswer(RunningChat run, boolean complete) {
        String answer = complete ? NextStep.parse(run.answer.toString()).text() : run.visible.toString();
        if (!answer.isBlank()) {
            return answer;
        }
        return run.stopped ? STOPPED_REPLY : org.qainsights.jmeter.ai.service.HistoryWindow.FAILED_REPLY;
    }

    private void finishImmediateChat(long id, Exception error) {
        RunningChat run = immediateChats.remove(id);
        if (run == null) {
            return;
        }
        String answer = immediateAnswer(run, error == null && !run.stopped);
        boolean completed = error == null && !run.stopped
                && !org.qainsights.jmeter.ai.service.HistoryWindow.FAILED_REPLY.equals(answer);
        if (!run.stopped) {
            String rendered = error == null ? answer : answer + "\n\n"
                    + org.qainsights.jmeter.ai.utils.ProviderErrors.describe(error);
            transcript.finishImmediateReply(run.card, rendered, completed);
            if (error != null) {
                submissions.pause();
            } else {
                playResponseChime();
                List<String> next = NextStep.parse(run.answer.toString()).suggestions();
                if (!next.isEmpty() && immediateChats.isEmpty()) {
                    transcript.offerNextStep(next.get(0));
                }
            }
        }
        Object planRoot = run.submission.planRoot();
        TestPlanContext currentPlan = planRoot != null && planRoot == currentPlanRoot()
                ? TestPlanContext.current() : TestPlanContext.NONE;
        conversationTracker.addConcurrentAnswer(run.historyIndex, answer, run.submission.chat().plan(), currentPlan,
                getPickerModel(), attachmentRegistry.all(), completed);
        rememberOutcome(run.submission.session(), completed);
        immediateChats.forEach((laterId, later) -> {
            if (laterId > id) {
                later.historyIndex++;
            }
        });
        refreshDeliveryPreference();
        refreshContextStats();
        sendNextQueued();
        onBackgroundRunSettled();
    }

    private static String attachmentMarkers(Submission item) {
        return item.attachments().stream().map(attachment -> " " + attachment.marker())
                .collect(java.util.stream.Collectors.joining());
    }

    private boolean startDirectSubmission(Runnable dispatch) {
        if (isRequestBusy() || submissions.hasPending() || confirmingQueueDiscard) {
            return false;
        }
        submit(captureSubmission("", "", List.of(), dispatch));
        return true;
    }

    private void dispatchSubmission(Submission item) {
        activeSubmission = item;
        setInputEnabled(false);
        attachmentRegistry.registerDispatched(item.attachments());
        try {
            if (item.dispatch() != null) {
                item.dispatch().run();
            } else {
                String markers = attachmentMarkers(item);
                commandDispatcher.dispatch(item.display() + markers, item.prompt() + markers, item.slaTarget());
            }
        } catch (RuntimeException error) {
            hideStopButton();
            onWorkerError("Could not submit message", error, "Could not send the message: " + error.getMessage());
        }
    }

    private void sendNextQueued() {
        while (dispatchNextQueuedChat()) {
            // Fill available Chat slots without bypassing the head of the queue.
        }
        refreshQueueControls();
        if (!isRequestBusy() && !submissions.hasPending() && isViewingOtherSession()) {
            onBackgroundRunSettled();
        }
    }

    private boolean dispatchNextQueuedChat() {
        if (isSerialRequestBusy() || confirmingQueueDiscard || submissions.isPaused() || !submissions.hasPending()) {
            return false;
        }
        Submission next = submissions.pending().get(0);
        if (waitForTestRun && testRunActive()) {
            submissions.pause();
            queueNotice = "A test is still running. Resume after it stops.";
            return false;
        }
        waitForTestRun = false;
        if (next.chat() == null ? !immediateChats.isEmpty() : !canStartImmediateChat()) {
            return false;
        }
        if (!"@usage".equals(CommandDispatcher.getCommand(next.prompt())) && !SpendGuard.getInstance().permit()) {
            submissions.pause();
            queueNotice = "The spend limit was reached. Resume to continue past it.";
            return false;
        }
        String error = null;
        if (!next.session().equals(conversationTracker.sessionId())
                || next.planRoot() != currentPlanRoot()) {
            error = "The queued message belongs to a different test plan or chat.";
        } else if (next.model() == null || !modelSelectorPanel.availableModels().contains(next.model())
                || (next.chat() == null ? resolveAiService(next.model()) == null
                        : !next.chat().stream().equals(aiResponseRouter.concurrentChatStream(next.model())))) {
            error = "The queued model is no longer available: " + next.model() + ".";
        } else if (next.agent() && !CommandDispatcher.shouldUseAgent(
                JMeterAgent.isEnabled(), true, next.model())) {
            error = "Agent Mode is no longer available for the queued message.";
        } else if (next.recording() && !next.recordingDirectory().equals(armedRecordingDirectory())) {
            submissions.pause();
            appendRedMessage("The recording changed after this message was queued. Remove the message and send a new brief.");
            return false;
        }
        if (error == null) {
            if (next.chat() == null) {
                dispatchSubmission(submissions.next());
            } else {
                submissions.remove(next);
                startImmediateChat(next);
                return true;
            }
        } else {
            submissions.pause();
            appendRedMessage(error + " Remove the message or restore its settings and resume.");
        }
        return false;
    }

    private void refreshQueueControls() {
        if (queueStrip == null || interactionModeSelector == null) {
            return;
        }
        refreshQueueHint();
        String selectedModel = modelSelectorPanel.getSelectedModel();
        boolean agent = interactionModeSelector.isAgentSelected();
        queueStrip.update(submissions.pending().stream().map(item -> {
            List<String> details = new ArrayList<>();
            if (item.model() != null && !item.model().equals(selectedModel)) {
                details.add(ModelDisplay.parse(item.model())[0]);
            }
            if (item.agent() != agent) {
                details.add(item.agent() ? "Agent" : "Chat");
            }
            String preview = item.display();
            if (!item.attachments().isEmpty()) {
                String names = item.attachments().stream().map(Attachment::getFileName)
                        .collect(java.util.stream.Collectors.joining(", "));
                preview = preview.isBlank() ? names : preview + " · " + names;
            }
            return new QueueStrip.Item(preview.replaceAll("\\s+", " ").strip(),
                    String.join(" · ", details), () -> {
                        submissions.remove(item);
                        refreshQueueControls();
                        sendNextQueued();
                        focusComposer();
                    });
        }).toList(), submissions.isPaused(), isRequestBusy());
        if (!submissions.hasPending()) {
            queueNotice = "";
            waitForTestRun = false;
        }
        queueStrip.showNotice(queueNotice);
    }

    private void refreshDraftActions() {
        if (inputOptionsRow != null) {
            boolean hasDraft = attachmentBar.hasAttachments() || !messageField.getText().isBlank();
            inputOptionsRow.setDraftState(messageField.isEnabled(), hasDraft);
        }
    }

    private void refreshQueueHint() {
        if (inputOptionsRow != null) {
            boolean queue = (isRequestBusy() || submissions.hasPending())
                    && MessageDelivery.configured() == MessageDelivery.QUEUE;
            inputOptionsRow.setQueueHint(queue);
            RichComposerPane input = (RichComposerPane) messageField;
            input.setPlaceholder(queue ? "Queue a follow-up…"
                    : interactionModeSelector.isAgentSelected()
                            ? "Describe a change to your test plan…" : "Ask about your test plan…");
        }
    }

    private boolean queueKeysAvailable() {
        return !imeComposing && intellisense != null && !intellisense.isPopupVisible();
    }

    private boolean canResumeQueue() {
        return submissions.isPaused() && submissions.hasPending() && !isRequestBusy() && !confirmingQueueDiscard;
    }

    private void resumeQueue() {
        if (canResumeQueue()) {
            submissions.resume();
            sendNextQueued();
            focusComposer();
        }
    }

    private void clearQueue() {
        if (submissions.hasPending() && confirmQueueDiscard()) {
            focusComposer();
        }
    }

    private void editLastQueued() {
        List<Submission> pending = submissions.pending();
        Submission last = pending.get(pending.size() - 1);
        if (!attachmentRegistry.restorePending(last.attachments())) {
            attachmentBar.showInlineNotice("Remove some attachments before editing the queued message.");
            return;
        }
        submissions.remove(last);
        messageField.setText(last.prompt());
        messageField.setCaretPosition(messageField.getDocument().getLength());
        last.attachments().forEach(attachmentBar::addChip);
        refreshQueueControls();
        sendNextQueued();
    }

    void refreshDeliveryPreference() {
        setInputEnabled(!inputBlocked, false);
        if (currentCancelHandle != null) {
            showStopButton();
        }
    }

    private static String armedRecordingDirectory() {
        var recording = org.qainsights.jmeter.ai.record.RecordingSessionController.getInstance().getSnapshot();
        return recording.state() == org.qainsights.jmeter.ai.record.RecordingSessionState.ARMED
                ? recording.artifactDirectory() : null;
    }

    @Override
    public boolean skipRecording() {
        Submission item = activeSubmission;
        return item != null && !item.recording();
    }

    @Override
    public void requestFinished(boolean successful) {
        Submission completed = activeSubmission;
        // Read now: stopping for a new chat changes the session before the code below runs.
        String sessionId = conversationTracker.sessionId();
        SwingUtilities.invokeLater(() -> {
            if (completed == null ? activeSubmission != null : !submissions.finish(completed, successful)) {
                return;
            }
            activeSubmission = null;
            rememberOutcome(sessionId, successful);
            streamingChat = false;
            activePlanReview = null;
            activeQuestion = null;
            if (completed != null && stopAndSend == completed) {
                stopAndSend = null;
                if (testRunActive()) {
                    submissions.pause();
                    waitForTestRun = true;
                    queueNotice = "A test is still running. Resume after it stops.";
                } else {
                    queueNotice = "";
                    submissions.resume();
                }
            }
            if (modelSelectionDeferred) {
                modelSelectionDeferred = false;
                onModelSelected(modelSelectorPanel.getSelectedModel());
            }
            setInputEnabled(true, !hasFocusedTranscriptSelection());
            refreshQueueControls();
            onBackgroundRunSettled();
            SwingUtilities.invokeLater(this::sendNextQueued);
        });
    }

    boolean confirmQueueDiscard() {
        if (!submissions.hasPending()) {
            return true;
        }
        if (confirmingQueueDiscard) {
            return false;
        }
        confirmingQueueDiscard = true;
        try {
            if (!DsConfirm.ask(this, "Clear queue", "Clear all queued messages? This cannot be undone.",
                    "Clear queue", "Keep", true)) {
                return false;
            }
            submissions.clear();
            refreshQueueControls();
            return true;
        } finally {
            confirmingQueueDiscard = false;
            SwingUtilities.invokeLater(this::sendNextQueued);
        }
    }

    /** Visual text with rich link/mention pills expanded to deterministic model context. */
    private String composerText() {
        return messageField instanceof RichComposerPane composer
                ? composer.serializedText()
                : messageField.getText();
    }

    /** Transcript text with mention pills shown in their familiar @name form. */
    private String composerDisplayText() {
        return messageField instanceof RichComposerPane composer
                ? composer.displayText()
                : messageField.getText();
    }

    /**
     * Gets information about the currently selected element.
     *
     * @return Information about the currently selected element, or null if no
     * element is selected
     */
    public String getCurrentElementInfo() {
        return elementInfoProvider.getCurrentElementInfo();
    }

    /**
     * Removes the loading indicator from the chat area.
     */
    @Override
    public void removeLoadingIndicator() {
        runOnEdt(() -> {
            log.info("Removing loading indicator");
            transcript.hideThinking();
        });
    }

    /**
     * Processes an AI response and displays it in the chat area.
     *
     * @param response The AI response to process
     */
    @Override
    public void processAiResponse(String response) {
        processAiResponse(response, false);
    }

    @Override
    public void processAiResponse(String response, boolean accepted) {
        runOnEdt(() -> {
            if (response == null || response.isEmpty()) {
                transcript.addSystemMessage(
                    "No response from AI. Please try again.",
                    ThemeColors.error()
                );
                log.warn("Empty AI response");
                return;
            }

            log.info(
                "Processing AI response: {}",
                response.substring(0, Math.min(100, response.length()))
            );

            // Add the AI response to the chat
            log.info("Appending AI response to chat");
            transcript.addAssistantMessage(takeNextSteps(response), accepted);

            SwingUtilities.invokeLater(() -> {
                playResponseChime();
                refreshContextStats();
            });
        });
    }

    // -------------------------------------------------------------------------
    // CommandCallback implementation
    // -------------------------------------------------------------------------

    @Override
    public void setInputEnabled(boolean enabled) {
        runOnEdt(() -> setInputEnabled(enabled, true));
    }

    private void setInputEnabled(boolean enabled, boolean focusComposer) {
        inputBlocked = !enabled;
        boolean busy = isRequestBusy();
        boolean viewingOther = isViewingOtherSession();
        boolean allowCompose = !viewingOther && (!busy || MessageDelivery.configured() != MessageDelivery.WAIT);
        messageField.setEnabled(allowCompose);
        if (interactionModeSelector != null) {
            interactionModeSelector.setBusy(viewingOther || (busy && !allowCompose));
        }
        if (inputOptionsRow != null) {
            refreshDraftActions();
            refreshQueueHint();
        }
        if (geminiBorderPanel != null) {
            geminiBorderPanel.setThinking(!enabled || !immediateChats.isEmpty());
        }
        syncRunningSessionIndicators();
        if (enabled && focusComposer && !viewingOther) {
            messageField.requestFocusInWindow();
        }
    }

    private boolean hasFocusedTranscriptSelection() {
        return KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() instanceof JTextComponent text
                && (SwingUtilities.isDescendingFrom(text, transcript)
                        || (previewTranscript != null && SwingUtilities.isDescendingFrom(text, previewTranscript)))
                && text.getSelectionStart() != text.getSelectionEnd();
    }

    /** Lets the pet know the AI is (or is no longer) thinking; no-op when the pet is off. */
    private void setPetBusy(boolean busy) {
        org.qainsights.jmeter.ai.pet.PetBootstrap.setChatBusy(busy);
    }

    @Override
    public void showStopButton() {
        setPetBusy(true);
        runOnEdt(() -> inputOptionsRow.showStop(this::stopCurrentResponse,
                MessageDelivery.configured() != MessageDelivery.WAIT));
    }

    /** History entry for a reply stopped before any text arrived. */
    static final String STOPPED_REPLY = "(Response stopped by the user.)";

    /**
     * Stops the running response. Late tokens, completion and the interrupted
     * stream's error are dropped, and the history keeps alternating user and
     * assistant turns, which providers rely on.
     */
    void stopCurrentResponse() {
        if (!immediateChats.isEmpty()) {
            long mostRecent = immediateChats.entrySet().stream().filter(entry -> !entry.getValue().stopped)
                    .mapToLong(java.util.Map.Entry::getKey).max().orElse(0L);
            stopImmediateChat(mostRecent);
            return;
        }
        if (currentCancelHandle == null) {
            return;
        }
        Telemetry.record(TelemetryFeature.OUTCOME_CANCELLED);
        submissions.pause();
        streamGeneration.incrementAndGet();
        currentCancelHandle.run();
        String partial = transcript.abandonStream(true);
        firstTokenReceived = false;
        if (conversationTracker.history().size() == requestHistorySize && conversationTracker.lastTurnIsUser()) {
            addToConversationHistory(partial.isBlank() ? STOPPED_REPLY : partial, false);
        }
        appendMessageToChat("\nResponse stopped.");
        hideStopButton();
        if (streamingChat || activeSubmission == null) {
            requestFinished(false);
        }
        refreshQueueControls();
        removeLoadingIndicator();
    }

    /** Starts a new stream generation; callbacks from older ones are ignored. */
    int beginStream() {
        firstTokenReceived = false;
        requestHistorySize = conversationTracker.history().size();
        return streamGeneration.incrementAndGet();
    }

    <T> java.util.function.Consumer<T> ifStreamCurrent(int generation, java.util.function.Consumer<T> delegate) {
        return value -> {
            if (streamGeneration.get() == generation) {
                delegate.accept(value);
            }
        };
    }

    Runnable runIfStreamCurrent(int generation, Runnable delegate) {
        return () -> {
            if (streamGeneration.get() == generation) {
                delegate.run();
            }
        };
    }

    @Override
    public void setCancelHandle(Runnable cancelHandle) {
        streamingChat = false;
        requestHistorySize = conversationTracker.history().size();
        currentCancelHandle = cancelHandle;
    }

    @Override
    public void hideStopButton() {
        setPetBusy(false);
        runOnEdt(() -> {
            inputOptionsRow.hideStop();
            currentCancelHandle = null;
            onBackgroundRunSettled();
        });
    }

    private boolean firstTokenReceived = false;
    private NextStep.StreamFilter nextStepFilter = new NextStep.StreamFilter();
    private int nextStepFilterGeneration = -1;

    /** Hands the reply's suggested next messages to the transcript and returns the reply without them. */
    /** Removes a suggestion already on offer, for when suggestions are switched off. */
    void clearNextStepSuggestion() {
        if (messageField instanceof RichComposerPane composer) {
            composer.setSuggestion(null);
        }
    }

    private String takeNextSteps(String response) {
        NextStep.Reply reply = NextStep.parse(response);
        transcript.setNextSteps(reply.suggestions());
        return reply.text();
    }

    @Override
    public void appendStreamToken(String token) {
        int generation = streamGeneration.get();
        SwingUtilities.invokeLater(() -> {
            if (generation != streamGeneration.get()) {
                return;
            }
            if (!firstTokenReceived) {
                removeLoadingIndicator();
                firstTokenReceived = true;
            }
            if (nextStepFilterGeneration != generation) {
                nextStepFilterGeneration = generation;
                nextStepFilter = new NextStep.StreamFilter();
            }
            String shown = nextStepFilter.accept(token);
            if (!shown.isEmpty()) {
                transcript.appendStreamToken(shown);
            }
        });
    }

    @Override
    public void onStreamComplete(String fullResponse) {
        finishStream(fullResponse, true);
    }

    @Override
    public void onStreamIncomplete(String fullResponse) {
        finishStream(fullResponse, false);
    }

    private void finishStream(String fullResponse, boolean successful) {
        int generation = streamGeneration.get();
        Runnable finish = () -> {
            if (generation != streamGeneration.get()) {
                return;
            }
            playResponseChime();
            // Re-render the streamed card with full markdown so code blocks
            // get their styled panel with the Copy button.
            nextStepFilter = new NextStep.StreamFilter();
            transcript.completeStream(takeNextSteps(fullResponse), successful);
            firstTokenReceived = false;
            hideStopButton();
            setInputEnabled(true, !hasFocusedTranscriptSelection());
            refreshContextStats();
            requestFinished(successful);
        };
        if (streamingChat && SwingUtilities.isEventDispatchThread()) {
            finish.run();
        } else {
            SwingUtilities.invokeLater(finish);
        }
    }

    @Override
    public void onStreamError(
        String logMessage,
        Exception e,
        String userMessage
    ) {
        onStreamError(logMessage, e, userMessage, getSelectedModel());
    }

    @Override
    public void onStreamError(String logMessage, Exception e, String userMessage, String failedModel) {
        int generation = streamGeneration.get();
        SwingUtilities.invokeLater(() -> {
            if (generation != streamGeneration.get()) {
                return;
            }
            firstTokenReceived = false;
            nextStepFilter = new NextStep.StreamFilter();
            hideStopButton();
            String partial = transcript.abandonStream(false);
            if (!partial.isBlank() && conversationTracker.lastTurnIsUser()) {
                addToConversationHistory(partial, false);
            }
            onWorkerError(logMessage, e, userMessage, failedModel);
        });
    }

    @Override
    public Runnable getAiStreamResponse(
        String message,
        java.util.function.Consumer<String> tokenConsumer,
        Runnable onComplete,
        java.util.function.Consumer<Exception> onError
    ) {
        int generation = beginStream();
        AiResponseRouter router = aiResponseRouter;
        String selectedModel = getSelectedModel();
        AiService service = router.resolveAiService(selectedModel);
        StarterAiService freeService = service instanceof StarterAiService ? (StarterAiService) service : null;
        showFreePrivacyNotice(freeService);
        java.util.function.Consumer<String> reasoning = this::appendReasoningToken;
        Runnable cancelHandle = router.generateStreamResponse(
            selectedModel,
            NextStep.withInstructions(providerHistoryForChatRequest(selectedModel)),
            ifStreamCurrent(generation, tokenConsumer),
            ifStreamCurrent(generation, reasoning),
            () -> SwingUtilities.invokeLater(runIfStreamCurrent(generation, () -> {
                onComplete.run();
                showFreeConnectAction(freeService);
            })),
            error -> SwingUtilities.invokeLater(runIfStreamCurrent(generation, () -> onError.accept(error)))
        );
        streamingChat = true;
        currentCancelHandle = cancelHandle;
        return cancelHandle;
    }

    /** Routes a streamed reasoning token into the transcript's thinking card (on the EDT). */
    @Override
    public void appendReasoningToken(String token) {
        int generation = streamGeneration.get();
        SwingUtilities.invokeLater(() -> {
            if (generation != streamGeneration.get()) {
                return;
            }
            if (!firstTokenReceived) {
                removeLoadingIndicator();
                firstTokenReceived = true;
            }
            transcript.appendReasoningToken(token);
        });
    }

    @Override
    public void clearMessageField() {
        messageField.setText("");
        if (messageField instanceof RichComposerPane composer) {
            composer.discardUndoHistory();
        }
    }

    /** True while a reply or an agent run is under way, in this chat or another one. */
    boolean isWorking() {
        return isRequestBusy();
    }

    /**
     * Adds a Workload Designer result to the active chat and its history. Providers take roles from the
     * position of a turn, so the reply needs its request, @load, before it.
     */
    void showWorkloadResult(String result, boolean applied) {
        exitViewOnlySession();
        addUserToConversationHistory("@load");
        appendUserMessage("@load");
        addToConversationHistory(result, true);
        if (applied) {
            setLastCommandType("LOAD");
        }
        processAiResponse(result, true);
    }

    /** Runs a command chosen from a menu, icon or button. It is never taken as a recording brief. */
    public void runCommand(String command) {
        if (command == null || command.isBlank()) {
            return;
        }
        runOnEdt(() -> {
            if (isViewingOtherSession()) {
                appendVisibleBusyMessage("Return to the running chat before running commands.");
                return;
            }
            if (canSubmit()) {
                submit(captureSubmission(command.trim(), command.trim(), List.of(), null, false));
            }
        });
    }

    @Override
    public void appendUserMessage(String message) {
        runOnEdt(() -> {
            // Render as a user bubble; strip the legacy "You: " prefix that
            // CommandDispatcher still prepends (the card shows its own header).
            String body = message.startsWith("You: ")
                ? message.substring(5)
                : message;
            transcript.addUserMessage(body);
        });
    }

    @Override
    public void appendLoadingIndicator() {
        runOnEdt(() -> {
            transcript.showThinking();
        });
    }

    @Override
    public void appendRedMessage(String message) {
        runOnEdt(() -> {
            transcript.addSystemMessage(message, ThemeColors.error());
        });
    }

    @Override
    public String getSelectedModel() {
        Submission item = activeSubmission;
        return item == null ? getPickerModel() : item.model();
    }

    /** False while the panel exists only to back Settings and the user has not seen its model picker. */
    boolean wasOpened() {
        return opened;
    }

    String getPickerModel() {
        return modelSelectorPanel.getSelectedModel();
    }

    @Override
    public boolean isAgentModeSelected() {
        Submission item = activeSubmission;
        if (item != null) {
            return item.agent();
        }
        return interactionModeSelector != null && interactionModeSelector.isAgentSelected();
    }

    @Override
    public AgentReviewMode getAgentReviewMode() {
        Submission item = activeSubmission;
        if (item != null) {
            return item.review();
        }
        return interactionModeSelector == null ? AgentReviewMode.configured() : interactionModeSelector.reviewMode();
    }

    @Override
    public void appendPlanReview(PlanReviewCard card) {
        PlanPreview preview = card.preview();
        if (preview != null && card.isPending()) {
            PlanPeekPanel peek = ensurePlanPeekPanel();
            peek.showChanges(preview);
            card.onSettled(() -> peek.clearChanges(preview));
        }
        activePlanReview = card;
        card.onSettled(this::syncRunningSessionIndicators);
        transcript.addPlanReview(card);
        syncRunningSessionIndicators();
    }

    @Override
    public void appendQuestionCard(QuestionCard card) {
        activeQuestion = card;
        card.onSettled(this::syncRunningSessionIndicators);
        transcript.addQuestionCard(card);
        syncRunningSessionIndicators();
    }

    private static boolean testRunActive() {
        return org.qainsights.jmeter.ai.agent.jmeter.TestPlanRunner.hasActiveRun()
                || org.apache.jmeter.threads.JMeterContextService.getNumberOfThreads() > 0;
    }

    @Override
    public boolean canUndoPlanReview() {
        return !isRequestBusy();
    }

    @Override
    public List<String> getConversationHistory() {
        return conversationTracker.history();
    }

    @Override
    public List<String> getPriorProviderHistory() {
        return conversationTracker.providerHistory(true);
    }

    @Override
    public String getAgentUndoReminder() {
        return conversationTracker.agentUndoReminder();
    }

    @Override
    public void addUserToConversationHistory(String entry) {
        addConversationTurn("user", entry);
    }

    @Override
    public void addToConversationHistory(String entry) {
        addConversationTurn("assistant", NextStep.parse(entry).text());
    }

    @Override
    public void addToConversationHistory(String entry, boolean completed) {
        conversationTracker.addTurn("assistant", NextStep.parse(entry).text(), modelSelectorPanel.getSelectedModel(),
                attachmentRegistry.all(), completed);
        refreshContextStats();
    }

    private void addConversationTurn(String role, String entry) {
        conversationTracker.addTurn(role, entry, modelSelectorPanel.getSelectedModel(), attachmentRegistry.all());
        refreshContextStats();
    }

    @Override
    public org.qainsights.jmeter.ai.service.apiimport.ApiSource findAttachedApiSource(String fileName) {
        return attachmentRegistry.findApiSource(fileName);
    }

    @Override
    public List<String> resolveAttachmentMarkers(List<String> turns) {
        boolean includeImages = org.qainsights.jmeter.ai.service.attach.ImageAttachmentCodec
                .supportsImageInput(getSelectedModel());
        return turns.stream()
                .map(turn -> attachmentRegistry.resolveInlineMarkers(turn, includeImages))
                .collect(java.util.stream.Collectors.toList());
    }

    @Override
    public void setLastCommandType(String type) {
        switch (type) {
            case "LINT":
                lastCommandType = LastCommandType.LINT;
                break;
            case "WRAP":
                lastCommandType = LastCommandType.WRAP;
                break;
            case "SLA":
                lastCommandType = LastCommandType.SLA;
                break;
            case "LOAD":
                lastCommandType = LastCommandType.LOAD;
                break;
            case "PARAMETERIZE":
                lastCommandType = LastCommandType.PARAMETERIZE;
                break;
            default:
                lastCommandType = LastCommandType.NONE;
                break;
        }
    }

    /**
     * Gets an AI response for a message.
     *
     * @param message The message to get a response for
     * @return The AI response
     */
    @Override
    public String getAiResponse(String message, String model) {
        nonStreamFreeResponse.set(null);
        AiResponseRouter router = aiResponseRouter;
        AiService service = router.resolveAiService(model);
        StarterAiService freeService = service instanceof StarterAiService ? (StarterAiService) service : null;
        showFreePrivacyNotice(freeService);
        log.info("Getting AI response for message: {}", message);
        String response = router.getAiResponse(
            model,
            NextStep.withInstructions(providerHistoryForChatRequest(model))
        );
        nonStreamFreeResponse.set(freeService);
        return response;
    }

    private List<String> providerHistoryForChatRequest(String model) {
        List<String> history = conversationTracker.providerHistory(false);
        if (CommandDispatcher.shouldUseAgent(JMeterAgent.isEnabled(), isAgentModeSelected(), model)) {
            return history;
        }
        return PlanOutline.attach(history, PlanOutline.current());
    }

    private void undoLastRename() {
        Telemetry.record(TelemetryFeature.UNDO);
        undoRedoDispatcher.undoLastRename();
    }

    private void redoLastUndo() {
        Telemetry.record(TelemetryFeature.REDO);
        undoRedoDispatcher.redoLastUndo();
    }

    private void undoLastWrap() {
        Telemetry.record(TelemetryFeature.UNDO);
        undoRedoDispatcher.undoLastWrap();
    }

    /**
     * Cleans up resources when the panel is no longer needed.
     */
    public void cleanup() {
        // Unregister property change listener
        UIManager.removePropertyChangeListener(this);
    }

    private static Font chatFont() {
        Font enhanced = UiTokens.interfaceFont();
        if (enhanced != null) return UiTokens.body(enhanced);
        Font base = UIManager.getFont("TextField.font");
        if (base == null) base = new Font(Font.DIALOG, Font.PLAIN, 12);
        return base.deriveFont(base.getSize2D() + 2f);
    }

    private void updateFontSizes() {
        float scale = UiTokens.zoom();
        Font base = UIManager.getFont("Label.font");
        titleLabel.setFont(UiTokens.title(base));
        versionLabel.setFont(UiTokens.caption(base));
        Font newMessageFont = chatFont();
        transcript.applyFont(newMessageFont);
        if (previewTranscript != null) {
            previewTranscript.applyFont(newMessageFont);
        }
        if (viewOnlyBannerLabel != null) {
            viewOnlyBannerLabel.setFont(UiTokens.caption(newMessageFont));
        }
        if (returnToRunningButton != null) {
            returnToRunningButton.setFont(UiTokens.caption(newMessageFont).deriveFont(Font.BOLD));
        }
        if (openPreviewedButton != null) {
            openPreviewedButton.setFont(UiTokens.caption(newMessageFont));
        }
        messageField.setFont(newMessageFont);
        queueStrip.applyFont(newMessageFont);
        contextStatsLabel.setFont(UiTokens.caption(newMessageFont));
        intellisense.applyZoom(newMessageFont, scale);
        if (sessionSidebar != null) {
            sessionSidebar.applyZoom(scale);
        }
        if (planPeekPanel != null) {
            planPeekPanel.applyFont(newMessageFont);
        }
    }

    /**
     * Handles property change events, specifically for UI refresh events triggered
     * by zoom actions
     */
    @Override
    public void propertyChange(PropertyChangeEvent evt) {
        // Check if this is a UI refresh event
        if ("lookAndFeel".equals(evt.getPropertyName())) {
            SwingUtilities.invokeLater(() -> {
                // A hidden dock is outside the frame's Swing UI refresh.
                if (!isDisplayable()) SwingUtilities.updateComponentTreeUI(this);
                updateFontSizes();
                refreshChatColors();
                refreshPanelMinimum();
            });
        }
    }

    /**
     * Appends a plain response message to the chat area.
     *
     * @param message the text to display
     */
    @Override
    public void appendMessageToChat(String message) {
        runOnEdt(() -> {
            transcript.addSystemMessage(message, null);
        });
    }

    @Override
    public void appendAskReadOnlyNotice(String message, Runnable switchToAct) {
        runOnEdt(() -> {
            Object plan = currentPlanRoot();
            Runnable guardedSwitchToAct = switchToAct == null ? null : () -> {
                if (currentPlanRoot() != plan) {
                    transcript.addSystemMessage(
                            "The open test plan changed, so this request wasn't sent. Send it again in Agent mode.",
                            ThemeColors.warning());
                    return;
                }
                switchToAct.run();
            };
            transcript.addAskReadOnlyNotice(message, guardedSwitchToAct);
        });
    }

    @Override
    public void switchToActAndResend(String displayMessage, String modelMessage) {
        runOnEdt(() -> {
            if (interactionModeSelector == null) {
                return;
            }
            interactionModeSelector.selectAgentIfSupported();
            if (!CommandDispatcher.shouldUseAgent(
                    JMeterAgent.isEnabled(), interactionModeSelector.isAgentSelected(), getSelectedModel())
                    || !canSubmit()) {
                return;
            }
            if (!"@usage".equals(CommandDispatcher.getCommand(modelMessage))
                    && !SpendGuard.getInstance().permit()) {
                refreshContextStats();
                return;
            }
            closePlanPeekIfUnpinned();
            submit(captureSubmission(displayMessage, modelMessage, List.of(), null));
        });
    }

    @Override
    public void appendToolActivity(String message) {
        runOnEdt(() -> transcript.addToolActivity(message));
    }

    @Override
    public void appendJevRoute(AgentRequestRouter.Notice notice, String modelId) {
        runOnEdt(() -> transcript.addJevRoute(notice, modelId));
    }

    @Override
    public void appendJevTriage(TriageNotice notice, String modelId) {
        runOnEdt(() -> transcript.addJevTriage(notice, modelId));
    }

    private void appendSmokeRun(SmokeRunSnapshot run) {
        runOnEdt(() -> {
            if (smokeRuns != null) {
                transcript.addSmokeRun(run, () -> explainSmokeRun(run), () -> fixSmokeRun(run),
                        this::loadPromptIntoComposer);
            }
        });
    }

    private void explainSmokeRun(SmokeRunSnapshot run) {
        if (smokeActionReady()) {
            startDirectSubmission(() -> commandDispatcher.submitChat(
                    "Explain this smoke run's failures", SmokeRunActions.explainPrompt(run)));
        }
    }

    /** Uses the agent in Agent mode, so the answer can draw on connectors. */
    void explain(String title, String prompt) {
        if (!smokeActionReady()) {
            return;
        }
        String shown = getPickerModel();
        if (!modelsDiscovered && (shown == null || StarterAiService.MODEL_ID.equals(shown))) {
            // The picker does not hold the user's model yet, and the report would go to another provider.
            if (pendingExplanation == null) {
                transcript.addSystemMessage("Loading models. The explanation starts when they are ready.",
                        ThemeColors.secondaryText());
            }
            String chat = conversationTracker.sessionId();
            pendingExplanation = () -> {
                if (chat.equals(conversationTracker.sessionId())) {
                    explain(title, prompt);
                } else {
                    appendRedMessage("The chat changed while models were loading, so nothing was sent. "
                            + "Click Explain again.");
                }
            };
            return;
        }
        if (shown == null) {
            appendRedMessage("No AI model is available. Connect a provider, then click Explain again.");
            return;
        }
        if (!SpendGuard.getInstance().permit()) {
            refreshContextStats();
            return;
        }
        boolean agent = CommandDispatcher.shouldUseAgent(JMeterAgent.isEnabled(), isAgentModeSelected(),
                getSelectedModel());
        // Normal routing could take the prompt for a recording brief or a request to change the plan.
        String safePrompt = AttachmentMarkerParser.neutralizeMarkers(prompt);
        submit(captureSubmission(title, safePrompt, List.of(), agent
                ? () -> commandDispatcher.submitAgent(title, safePrompt)
                : () -> commandDispatcher.submitChat(title, safePrompt)));
    }

    private void runPendingExplanation() {
        Runnable pending = pendingExplanation;
        pendingExplanation = null;
        if (pending != null) {
            pending.run();
        }
    }

    private void fixSmokeRun(SmokeRunSnapshot run) {
        if (!run.plan().matchesOpenPlan()) {
            appendRedMessage("Fix failures can only run on the plan that produced this card. "
                    + "Open that plan or rerun the smoke check on the current plan.");
            return;
        }
        if (smokeActionReady()) {
            startDirectSubmission(() -> commandDispatcher.submitFix(run.plan()));
        }
    }

    private boolean smokeActionReady() {
        if (isRequestBusy() || submissions.hasPending()) {
            appendRedMessage("Wait for the current chat action to finish first.");
            return false;
        }
        return true;
    }

    @Override
    public void appendFixResult(org.qainsights.jmeter.ai.fix.FixResult result, Runnable undo, Runnable saveAs) {
        appendFixResult(result, undo, saveAs, () -> { });
    }

    @Override
    public void appendFixResult(org.qainsights.jmeter.ai.fix.FixResult result, Runnable undo, Runnable saveAs,
                                Runnable keep) {
        runOnEdt(() -> transcript.addFixResult(result, undo, saveAs, keep));
    }

    @Override
    public void appendFixResult(org.qainsights.jmeter.ai.fix.FixResult result, BooleanSupplier undo,
                                Runnable saveAs, Runnable keep) {
        appendFixResult(result, undo, saveAs, keep, null);
    }

    @Override
    public void appendFixResult(org.qainsights.jmeter.ai.fix.FixResult result, BooleanSupplier undo,
                                Runnable saveAs, Runnable keep, Runnable connectProvider) {
        String reportLabel = result.customTitle() != null && !result.customTitle().isBlank()
                ? "Guided First Run report" : "Make it pass report";
        runOnEdt(() -> transcript.addFixResult(result, undo, saveAs, keep,
                path -> transcript.addSystemMessage("Open the " + reportLabel + " at: " + path,
                        ThemeColors.error()),
                connectProvider));
    }

    @Override
    public void appendConnectProviderAction(Runnable connectProvider) {
        runOnEdt(() -> transcript.addConnectProviderAction(
                connectProvider != null ? connectProvider : this::openProviderSetup));
    }

    @Override
    public void appendFirstRunRecovery(Runnable tryAgain, Runnable connectProvider) {
        List<Map.Entry<String, Runnable>> actions = new ArrayList<>();
        actions.add(Map.entry("Try again", tryAgain));
        if (connectProvider != null) {
            actions.add(Map.entry("Connect a provider", connectProvider));
        }
        runOnEdt(() -> transcript.addErrorRecoveryActions(actions));
    }

    @Override
    public void offerMakeItPass() {
        runOnEdt(() -> transcript.addMakeItPassOffer(() -> runCommand("@fix")));
    }

    @Override
    public BooleanSupplier beginAgentUndoScope() {
        releaseAgentUndo(false);
        agentUndoRequestIndex = conversationTracker.currentUserTurnIndex();
        long scope = ++agentUndoScope;
        return () -> agentUndoScope == scope;
    }

    @Override
    public void appendAgentUndoFooter(String summary, BooleanSupplier undoAction, Runnable releaseBackup) {
        offerAgentUndo(undoAction, releaseBackup);
        agentUndoButton = transcript.addAgentUndoFooter(summary, this::undoAgentChanges);
    }

    @Override
    public void appendAgentRunSummary(int changes, String summary, BooleanSupplier undoAction,
                                      Runnable releaseBackup) {
        offerAgentUndo(undoAction, releaseBackup);
        agentUndoButton = transcript.addAgentRunSummary(changes, summary, this::undoAgentChanges);
    }

    private void offerAgentUndo(BooleanSupplier undoAction, Runnable releaseBackup) {
        int requestIndex = agentUndoRequestIndex;
        releaseAgentUndo(false);
        agentUndoRequestIndex = requestIndex;
        lastAgentUndo = undoAction;
        releaseAgentBackup = releaseBackup;
        lastCommandType = LastCommandType.AGENT;
    }

    private void undoAgentChanges() {
        BooleanSupplier undo = lastAgentUndo;
        if (undo == null || isRequestBusy()) {
            return;
        }
        Runnable backup = releaseAgentBackup;
        lastAgentUndo = null;
        boolean undone = undo.getAsBoolean();
        if (backup != releaseAgentBackup) {
            return;
        }
        if (undone) {
            int requestIndex = agentUndoRequestIndex;
            releaseAgentUndo(true);
            conversationTracker.revertAgentRun(requestIndex, getSelectedModel(), attachmentRegistry.all());
            refreshContextStats();
        } else if (lastAgentUndo == null && releaseAgentBackup != null) {
            lastAgentUndo = undo;
        }
    }

    private void releaseAgentUndo(boolean undone) {
        agentUndoRequestIndex = -1;
        lastAgentUndo = null;
        if (agentUndoButton != null) {
            agentUndoButton.setEnabled(false);
            agentUndoButton.setText(undone ? "Undone" : "Undo unavailable");
            agentUndoButton = null;
        }
        Runnable release = releaseAgentBackup;
        releaseAgentBackup = null;
        if (release != null) {
            release.run();
        }
    }

    /**
     * Appends a red error message to the chat area and logs the exception.
     *
     * @param context a short description of the operation that failed (used for logging and the displayed message)
     * @param e       the exception that was caught
     */
    @Override
    public void appendErrorMessageToChat(String context, Exception e) {
        log.error(context, e);
        runOnEdt(() -> {
            transcript.addSystemMessage(
                context + ": " + e.getMessage(),
                ThemeColors.error()
            );
        });
    }

    /**
     * Resolves the appropriate AiService based on the selected model ID prefix.
     *
     * @param selectedModel the model ID string from the model selector
     * @return the matching AiService
     */
    @Override
    public AiService resolveAiService(String selectedModel) {
        return aiResponseRouter.resolveAiService(selectedModel);
    }

    @Override
    public AiService resolveCommandAiService(String selectedModel) {
        AiService service = aiResponseRouter.resolveAiService(selectedModel);
        if (!(service instanceof StarterAiService)) return service;
        StarterAiService starter = (StarterAiService) service;
        return new AiService() {
            public String getName() { return starter.getName(); }
            public String generateResponse(List<String> history) { return generateResponse(history, null); }
            public String generateResponse(List<String> history, String model) {
                showFreePrivacyNotice(starter);
                nonStreamFreeResponse.set(starter);
                return starter.generateResponse(history, model);
            }
        };
    }

    /**
     * Displays a message indicating that redo is not supported for wrap operations.
     */
    private void showWrapRedoNotSupported() {
        runOnEdt(() -> {
            transcript.addSystemMessage(
                "Redo isn't supported for @wrap. Run @wrap again if needed.",
                ThemeColors.info()
            );
        });
    }

    /**
     * Common success handler for all SwingWorker done() callbacks.
     * Removes the loading indicator, displays the response, and re-enables input.
     *
     * @param response the result string from the worker
     */
    @Override
    public void onWorkerSuccess(String response) {
        // Several non-streaming adapters return a formatted error instead of throwing.
        boolean success = isSuccessfulResponse(response);
        showWorkerResponse(response, success);
        requestFinished(success);
    }

    static boolean isSuccessfulResponse(String response) {
        return response != null && !response.isBlank()
                && !response.startsWith("Error:") && !response.startsWith("Error generating response:");
    }

    @Override
    public void onCommandRejected(String response) {
        showWorkerResponse(response, false);
        requestFinished(false);
    }

    private void showWorkerResponse(String response, boolean accepted) {
        removeLoadingIndicator();
        runOnEdt(() -> transcript.finishReasoning());
        showNonStreamReasoning();
        processAiResponse(response, accepted);
        StarterAiService freeService = nonStreamFreeResponse.getAndSet(null);
        runOnEdt(() -> showFreeConnectAction(freeService));
    }

    /**
     * Renders the reasoning captured by the service from a non-streaming
     * response (Claude thinking block, Ollama thinking, DeepSeek
     * reasoning_content) as an already-collapsed thinking card.
     */
    private void showNonStreamReasoning() {
        AiService service = resolveAiService(getSelectedModel());
        if (service == null) {
            return;
        }
        String reasoning = service.consumeLastReasoning();
        if (reasoning != null && !reasoning.isBlank()) {
            runOnEdt(() -> transcript.addReasoningBlock(reasoning));
        }
    }

    static boolean supportsAgent(String model) {
        return model != null && !model.isEmpty() && CommandDispatcher.isAgentCapableModel(model);
    }

    private final java.util.concurrent.atomic.AtomicReference<StarterAiService> nonStreamFreeResponse =
            new java.util.concurrent.atomic.AtomicReference<>();

    private void showFreePrivacyNotice(StarterAiService service) {
        if (service != null && service.showPrivacyNotice()) {
            runOnEdt(() -> transcript.addSystemMessage(StarterAiService.PRIVACY_NOTICE, null));
        }
    }

    private void showFreeConnectAction(StarterAiService service) {
        if (service != null) {
            if (!service.getRemainingMessage().isEmpty()) {
                transcript.addSystemMessage(service.getRemainingMessage(), null);
            }
            transcript.addConnectProviderAction(this::openProviderSetup);
        }
    }

    /**
     * Common error handler for all SwingWorker done() callbacks.
     * Logs the error, removes the loading indicator, shows a red error message, and re-enables input.
     *
     * @param logMessage  the message to log
     * @param e           the exception that was caught
     * @param userMessage the human-readable message to display in the chat
     */
    @Override
    public void onWorkerError(
        String logMessage,
        Exception e,
        String userMessage
    ) {
        onWorkerError(logMessage, e, userMessage, getSelectedModel());
    }

    @Override
    public void onWorkerError(String logMessage, Exception e, String userMessage, String failedModel) {
        nonStreamFreeResponse.set(null);
        CliProviderException cliProviderException = findCliProviderException(e);
        if (cliProviderException == null) {
            log.error(logMessage, e);
        } else {
            log.warn("{}: {}", logMessage, cliProviderException.getMessage());
        }
        runOnEdt(() -> {
            if (conversationTracker.lastTurnIsUser()) {
                addToConversationHistory(org.qainsights.jmeter.ai.service.HistoryWindow.FAILED_REPLY);
            }
            removeLoadingIndicator();
            transcript.abandonStream(false);
            transcript.addSystemMessage(userMessage, ThemeColors.error());
            boolean showedFreeConnect = false;
            for (Throwable cause = e; cause != null; cause = cause.getCause()) {
                if (cause instanceof StarterAiService.Failure) {
                    transcript.addConnectProviderAction(this::openProviderSetup);
                    showedFreeConnect = true;
                    break;
                }
            }
            if (!showedFreeConnect) {
                transcript.addErrorRecoveryActions(recoveryActionsFor(e, failedModel));
            }
            requestFinished(false);
        });
    }

    private List<java.util.Map.Entry<String, Runnable>> recoveryActionsFor(Exception error, String failedModel) {
        List<java.util.Map.Entry<String, Runnable>> actions = new ArrayList<>();
        RetryPrompt prompt = retryPrompt;
        ProviderSetupOption initialOption = failedModel == null || failedModel.isBlank() ? null
                : Arrays.stream(ProviderSetupOption.values())
                        .filter(option -> modelBelongsToProvider(failedModel, option))
                        .findFirst().orElse(null);
        Runnable setup = () -> openProviderSetup(initialOption);
        if (findCliProviderException(error) != null) {
            actions.add(java.util.Map.entry("Open provider setup", setup));
        } else {
            String category = org.qainsights.jmeter.ai.utils.ProviderErrors.category(error);
            switch (category) {
                case "auth", "forbidden", "credentials" -> {
                    actions.add(java.util.Map.entry("Open provider setup", setup));
                    return actions;
                }
                case "not_found" -> {
                    actions.add(java.util.Map.entry("Switch model", () -> modelSelectorPanel.openPopup()));
                    return actions;
                }
                case "rate_limit" -> actions.add(java.util.Map.entry("New chat", this::requestNewConversation));
                default -> { }
            }
        }
        if (prompt != null) {
            actions.add(java.util.Map.entry("Retry", () -> retryChat(prompt)));
        }
        return actions;
    }

    private static CliProviderException findCliProviderException(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof CliProviderException cliProviderException) {
                return cliProviderException;
            }
            current = current.getCause();
        }
        return null;
    }

    /**
     * Gets a color from the current UIManager theme, falling back to a default if not available.
     *
     * @param key      The UIManager color key
     * @param fallback The fallback color if the key is not found
     * @return The theme color or the fallback
     */

    private void playResponseChime() {
        if (AiConfig.isResponseChimeEnabled()) {
            ChimeSound.configured().play();
        }
    }

    private static Color getThemeColor(String key, Color fallback) {
        Color color = UIManager.getColor(key);
        return color != null ? color : fallback;
    }

    private void refreshChatColors() {
        Color newBg = ThemeColors.canvas();
        setBackground(newBg);
        transcript.setBackground(newBg);
        if (bottomPanel != null) {
            bottomPanel.setBackground(newBg);
        }
        if (headerPanel != null) {
            headerPanel.setBackground(ThemeColors.surface());
        }
        if (versionLabel != null) {
            versionLabel.setForeground(ThemeColors.secondaryText());
        }
        if (updateBadge != null) {
            updateBadge.setTone(DsPill.Tone.ACCENT);
        }
        if (compactUpdateBadge != null) {
            compactUpdateBadge.setTone(DsPill.Tone.ACCENT);
        }
        if (headerSeparator != null) {
            headerSeparator.setForeground(ThemeColors.separator());
        }
        if (transcriptScrollPane != null) {
            transcriptScrollPane.getViewport().setBackground(newBg);
        }
        transcript.refreshTheme();
        transcript.repaint();
        if (previewTranscript != null) {
            previewTranscript.setBackground(newBg);
            previewTranscript.refreshTheme();
            previewTranscript.repaint();
        }
        if (viewOnlyBanner != null) {
            viewOnlyBanner.setBackground(ThemeColors.elevatedSurface());
            viewOnlyBanner.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, ThemeColors.separator()),
                    BorderFactory.createEmptyBorder(
                            UiTokens.SPACE_1, UiTokens.SPACE_3, UiTokens.SPACE_1, UiTokens.SPACE_2)));
        }
        if (viewOnlyBannerLabel != null) {
            viewOnlyBannerLabel.setForeground(ThemeColors.foreground());
        }
        if (returnToRunningButton != null) {
            returnToRunningButton.setForeground(ThemeColors.accentText());
        }
        if (openPreviewedButton != null) {
            openPreviewedButton.setForeground(ThemeColors.secondaryText());
        }

        // Re-theme the composer and its animated border so they never keep
        // stale colors after a light/dark theme switch.
        if (geminiBorderPanel != null) {
            geminiBorderPanel.applyThemeBackground();
        }
        if (inputOptionsRow != null) {
            inputOptionsRow.applyTheme();
            modelSelectorPanel.refreshLogo();
            refreshContextStats();
        }
        if (queueStrip != null) {
            queueStrip.applyTheme();
        }
        if (interactionModeSelector != null) {
            interactionModeSelector.applyTheme();
        }
        if (reasoningControls != null) {
            reasoningControls.applyTheme();
        }
        if (attachmentBar != null) {
            attachmentBar.applyTheme();
        }
        if (intellisense != null) {
            intellisense.refreshTheme();
        }
        if (sessionSidebar != null) {
            sessionSidebar.applyTheme();
        }
        if (messageField != null) {
            messageField.setBackground(ThemeColors.elevatedSurface());
            Color textColor = getThemeColor("TextArea.foreground", ThemeColors.foreground());
            messageField.setForeground(textColor);
            messageField.setCaretColor(textColor);
        }
    }

    private void runOnEdt(Runnable runnable) {
        if (SwingUtilities.isEventDispatchThread()) {
            runnable.run();
        } else {
            SwingUtilities.invokeLater(runnable);
        }
    }
}

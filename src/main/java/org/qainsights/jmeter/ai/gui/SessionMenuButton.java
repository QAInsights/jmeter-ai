package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.HeadlessException;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Year;
import java.util.LinkedHashMap;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.SwingConstants;
import javax.swing.filechooser.FileNameExtensionFilter;

import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsConfirm;
import org.qainsights.jmeter.ai.gui.ds.DsDialog;
import org.qainsights.jmeter.ai.gui.ds.DsPopup;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.service.session.ConversationExporter;
import org.qainsights.jmeter.ai.service.session.ConversationSession;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryConfig;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;
import org.qainsights.jmeter.ai.utils.Constants;
import org.qainsights.jmeter.ai.utils.ShareAttribution;
import org.qainsights.jmeter.ai.utils.UserPropertiesWriter;
import org.qainsights.jmeter.ai.utils.VersionUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.qainsights.jmeter.ai.gui.ds.DsToast;

/**
 * Header overflow menu for provider setup and conversation export actions.
 * The heavy lifting lives in {@link ConversationExporter}; this class is
 * dialog plumbing only.
 */
class SessionMenuButton extends QuietButton {

    private static final Logger log = LoggerFactory.getLogger(SessionMenuButton.class);
    private static final int COPYRIGHT_START_YEAR = 2025;
    private static final String CREATOR = "NaveenKumar Namachivayam";
    private static final String PROJECT_URL = "https://github.com/QAInsights/jmeter-ai";
    private static final String TEAM_INSTALL_SNIPPET = """
            Try Feather Wand for Apache JMeter: a free, open-source AI agent with 25 free AI messages/month (no API key required).

            Install in one command:
            - Windows (PowerShell): irm https://jmeter.ai/install.ps1 | iex
            - macOS / Linux: curl -fsSL https://jmeter.ai/install.sh | sh

            Or in JMeter: Options → Plugins Manager → Available Plugins → Feather Wand → Apply Changes and Restart JMeter.

            """ + ShareAttribution.SITE_URL;

    private final transient Component dialogParent;
    private final transient Supplier<ConversationSession> sessionSupplier;
    private final JPopupMenu menu;
    private JMenuItem updateItem;
    private JPopupMenu.Separator updateSeparator;
    private SettingsDialog settingsDialog;

    record ExtraActions(Runnable help, Runnable whatsNew, Runnable testimonial, Runnable donate,
                        Runnable guidedFirstRun, Runnable mcpServer) {
        static final ExtraActions NONE = new ExtraActions(null, null, null, null, null, null);

        ExtraActions(Runnable help, Runnable whatsNew, Runnable testimonial, Runnable donate) {
            this(help, whatsNew, testimonial, donate, null, null);
        }

        ExtraActions(Runnable help, Runnable whatsNew, Runnable testimonial, Runnable donate,
                     Runnable guidedFirstRun) {
            this(help, whatsNew, testimonial, donate, guidedFirstRun, null);
        }
    }

    SessionMenuButton(
            Component dialogParent,
            Supplier<ConversationSession> sessionSupplier,
            Runnable connectProvider) {
        this(dialogParent, sessionSupplier, connectProvider, ExtraActions.NONE);
    }

    SessionMenuButton(
            Component dialogParent,
            Supplier<ConversationSession> sessionSupplier,
            Runnable connectProvider,
            ExtraActions extraActions) {
        super("");
        this.dialogParent = dialogParent;
        this.sessionSupplier = sessionSupplier;
        iconOnly(UiTokens.HEADER_CONTROL_HEIGHT);
        setIcon(ActionIcons.more(16));
        setToolTipText("More actions");
        getAccessibleContext().setAccessibleName("More actions");

        menu = new JPopupMenu();
        menu.putClientProperty(DsPopup.ACCENT_SELECTION, true);
        JMenuItem connect = new JMenuItem("Connect a provider…", SettingsIcon.PROVIDER);
        connect.addActionListener(e -> {
            if (connectProvider != null) {
                connectProvider.run();
            }
        });
        menu.add(connect);
        menu.addSeparator();
        menu.add(exportItem("Export chat as Markdown…", ConversationExporter.Format.MARKDOWN));
        menu.add(exportItem("Export chat as HTML…", ConversationExporter.Format.HTML));
        menu.addSeparator();
        JMenuItem connectors = new JMenuItem("Connectors…", SettingsIcon.CONNECTORS);
        connectors.addActionListener(e -> new ConnectorsDialog(resolveOwnerWindow()).setVisible(true));
        menu.add(connectors);
        JMenuItem settings = new JMenuItem("Settings…", SettingsIcon.SETTINGS);
        settings.addActionListener(e -> showSettingsDialog(resolveOwnerWindow()));
        menu.add(settings);
        addExtraActions(extraActions == null ? ExtraActions.NONE : extraActions);
        addActionListener(e -> {
            DsPopup.styleMenu(menu);
            menu.show(this, menuX(getWidth(), menu.getPreferredSize().width, leftRoom()), getHeight());
        });
    }

    /** How far the menu may reach to the left of this button and still be inside the JMeter window. */
    private int leftRoom() {
        java.awt.Window window = javax.swing.SwingUtilities.getWindowAncestor(this);
        return window == null ? Integer.MAX_VALUE
                : javax.swing.SwingUtilities.convertPoint(this, 0, 0, window).x - window.getInsets().left;
    }

    /**
     * Where the menu opens, relative to the button: its right edge under the button's right edge, so a
     * button at the right of the window keeps the menu inside it, moved right only when the window has
     * less room than that on the left.
     */
    static int menuX(int buttonWidth, int menuWidth, int leftRoom) {
        return Math.min(0, Math.max(buttonWidth - menuWidth, -leftRoom));
    }

    void setAvailableUpdate(String version, Runnable action) {
        if (version == null || version.isBlank() || action == null) {
            if (updateItem != null) {
                menu.remove(updateItem);
                updateItem = null;
            }
            if (updateSeparator != null) {
                menu.remove(updateSeparator);
                updateSeparator = null;
            }
            DsPopup.styleMenu(menu);
            return;
        }
        if (updateItem == null) {
            updateItem = new JMenuItem("", SettingsIcon.UPDATE);
            updateSeparator = new JPopupMenu.Separator();
            menu.insert(updateItem, 0);
            menu.insert(updateSeparator, 1);
        }
        for (java.awt.event.ActionListener existing : updateItem.getActionListeners()) {
            updateItem.removeActionListener(existing);
        }
        updateItem.addActionListener(e -> action.run());
        updateItem.setText("Update available (v" + version.trim() + ")…");
        updateItem.setMnemonic(0);
        updateItem.setDisplayedMnemonicIndex(-1);
        DsPopup.styleMenu(menu);
    }

    private JCheckBoxMenuItem telemetryToggleItem(Component noticeParent) {
        TelemetryConfig config = new TelemetryConfig();
        boolean environmentOptOut = config.isEnvironmentOptOut();
        JCheckBoxMenuItem item = new JCheckBoxMenuItem(
                "Send anonymous usage telemetry", SettingsIcon.PRIVACY, config.isEnabled());
        item.setEnabled(!environmentOptOut);
        item.setToolTipText(environmentOptOut
                ? "Disabled by DO_NOT_TRACK or FEATHER_WAND_TELEMETRY."
                : "Anonymous daily usage counts only; never prompts, API keys, or test plans. Saved to user.properties.");
        item.addActionListener(e -> applyTelemetryPreference(item.isSelected(), noticeParent));
        return item;
    }

    private void applyTelemetryPreference(boolean enabled, Component noticeParent) {
        if (!enabled) {
            Telemetry.setEnabled(false);
        }
        LinkedHashMap<String, String> values = new LinkedHashMap<>();
        values.put(TelemetryConfig.ENABLED_PROPERTY, String.valueOf(enabled));
        boolean saved = true;
        try {
            UserPropertiesWriter.apply(UserPropertiesWriter.resolve(), values);
        } catch (IOException ex) {
            log.warn("Could not persist telemetry preference to user.properties", ex);
            saved = false;
        }
        if (enabled) {
            Telemetry.setEnabled(true);
        }
        if (!saved) {
            DsToast.warning(noticeParent,
                    "The telemetry preference applies to this session but could not be saved to user.properties.");
        }
    }

    /** Every enabled action in this menu, for the command palette. */
    java.util.List<CommandPalette.Command> commands() {
        java.util.List<CommandPalette.Command> commands = new java.util.ArrayList<>(CommandPalette.fromMenu(menu));
        // Settings live in a dialog now; the palette still offers each one directly.
        JPopupMenu settings = new JPopupMenu();
        settings.add(PreferencesMenuBuilder.build(dialogParent));
        settings.add(telemetryToggleItem(dialogParent));
        commands.addAll(CommandPalette.fromMenu(settings));
        return commands;
    }

    void showSettingsDialog(java.awt.Window owner) {
        if (settingsDialog != null && settingsDialog.isShowing()) {
            settingsDialog.toFront();
            return;
        }
        settingsDialog = new SettingsDialog(owner, dialog -> {
            java.util.List<SettingsDialog.Setting> rows = new java.util.ArrayList<>(SettingsDialog.fromMenu(
                    PreferencesMenuBuilder.build(dialogParent, dialog, UserPropertiesWriter.resolve()),
                    telemetryToggleItem(dialog)));
            var desktop = org.qainsights.jmeter.ai.gui.desktop.EnhancedUi.current();
            int topIndex = 0;
            if (desktop != null) {
                rows.add(topIndex++, new SettingsDialog.Setting("Enhanced UI",
                        "Refresh JMeter’s workspace, editors and menus immediately.",
                        "appearance theme font zoom dark light accent density", desktop.controls(), SettingsIcon.SCREEN));
            }
            rows.add(topIndex, SettingsDialog.commandCenter(dialog, UserPropertiesWriter.resolve()));
            if (dialogParent instanceof AiChatPanel chat) {
                rows.add(SettingsDialog.quickReplies(() -> chat.editQuickReplies((java.awt.Window) dialog)));
            }
            rows.add(SettingsDialog.customInstructions(
                    () -> new AgentsMdEditDialog((java.awt.Window) dialog).setVisible(true)));
            rows.add(SettingsDialog.skills(() -> {
                org.qainsights.jmeter.ai.service.skills.SkillLibrary lib = dialogParent instanceof AiChatPanel chat
                        ? chat.skillLibrary()
                        : org.qainsights.jmeter.ai.service.skills.SkillLibrary.load();
                new SkillsDialog((java.awt.Window) dialog, lib).setVisible(true);
            }));
            rows.addAll(SettingsDialog.spendLimits(dialog, UserPropertiesWriter.resolve()));
            return rows;
        });
        settingsDialog.setVisible(true);
    }

    private void addExtraActions(ExtraActions actions) {
        menu.addSeparator();
        if (actions.guidedFirstRun() != null) {
            JMenuItem guided = new JMenuItem("Guided first run", SettingsIcon.RUN);
            guided.addActionListener(e -> actions.guidedFirstRun().run());
            menu.add(guided);
        }
        if (actions.mcpServer() != null) {
            JMenuItem mcp = new JMenuItem("MCP Server…", SettingsIcon.SERVER);
            mcp.addActionListener(e -> actions.mcpServer().run());
            menu.add(mcp);
        }
        if (actions.help() != null) {
            JMenuItem help = new JMenuItem("Help & docs", SettingsIcon.BOOK);
            help.addActionListener(e -> actions.help().run());
            menu.add(help);
        }
        JMenuItem shortcuts = new JMenuItem("Keyboard shortcuts", SettingsIcon.KEYBOARD);
        shortcuts.addActionListener(e -> showShortcutsDialog());
        menu.add(shortcuts);
        if (actions.whatsNew() != null) {
            JMenuItem whatsNew = new JMenuItem("What's new", SettingsIcon.NEWS);
            whatsNew.addActionListener(e -> actions.whatsNew().run());
            menu.add(whatsNew);
        }
        if (actions.testimonial() != null || actions.donate() != null) {
            menu.addSeparator();
        }
        if (actions.testimonial() != null) {
            JMenuItem testimonial = new JMenuItem("Share a testimonial", SettingsIcon.QUOTE);
            testimonial.setToolTipText(
                    "Submit a testimonial to enter a raffle for a free 1-year JetBrains license.");
            testimonial.addActionListener(e -> actions.testimonial().run());
            menu.add(testimonial);
        }
        if (actions.donate() != null) {
            JMenuItem donate = new JMenuItem("Support Feather Wand", SettingsIcon.HEART);
            donate.addActionListener(e -> actions.donate().run());
            menu.add(donate);
        }
        JMenuItem about = new JMenuItem("About Feather Wand", SettingsIcon.INFO);
        about.addActionListener(e -> showAboutDialog());
        menu.add(about);
        menu.add(shareWithTeamItem(dialogParent == null ? this : dialogParent,
                text -> Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null)));
        DsPopup.styleMenu(menu);
    }

    static JMenuItem shareWithTeamItem(Component parent, Consumer<String> copyText) {
        JMenuItem share = new JMenuItem("Share with team", SettingsIcon.TEAM);
        share.addActionListener(event -> {
            try {
                copyText.accept(TEAM_INSTALL_SNIPPET);
            } catch (HeadlessException | IllegalStateException | SecurityException e) {
                DsToast.warning(parent, "Could not copy the install instructions to the clipboard.");
                return;
            }
            Telemetry.record(TelemetryFeature.SHARE_TEAM_CLICK);
            DsToast.success(parent, "Install instructions copied. Paste them into Slack or Teams.");
        });
        return share;
    }

    java.awt.Window resolveOwnerWindow() {
        java.awt.Component anchor = dialogParent != null ? dialogParent : this;
        if (anchor instanceof java.awt.Window window) {
            return window;
        }
        java.awt.Window ancestor = javax.swing.SwingUtilities.getWindowAncestor(anchor);
        if (ancestor != null) {
            return ancestor;
        }
        org.apache.jmeter.gui.GuiPackage gui = org.apache.jmeter.gui.GuiPackage.getInstance();
        return gui == null ? null : gui.getMainFrame();
    }

    private void showShortcutsDialog() {
        java.awt.Window owner = resolveOwnerWindow();
        org.qainsights.jmeter.ai.gui.ds.DsDialog dialog = new org.qainsights.jmeter.ai.gui.ds.DsDialog(
                owner,
                "Keyboard shortcuts",
                "Quick actions inside Feather Wand",
                BrandLogo.icon("featherwand", 20),
                false,
                false);
        String mod = AiChatPanel.shortcutHint("");
        javax.swing.JPanel content = new javax.swing.JPanel(new java.awt.BorderLayout(0, UiTokens.SPACE_3));
        content.setOpaque(false);
        content.setBorder(javax.swing.BorderFactory.createEmptyBorder(
                UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_3, UiTokens.SPACE_4));

        javax.swing.JPanel grid = new javax.swing.JPanel(new java.awt.GridLayout(0, 1, 0, UiTokens.SPACE_2));
        grid.setOpaque(false);
        addShortcutRow(grid, "Super Key", CommandCenterConfig.shortcutHint());
        addShortcutRow(grid, "Command palette", mod + "P");
        addShortcutRow(grid, "Toggle Feather Wand", mod + "A");
        addShortcutRow(grid, "Toggle sessions sidebar", mod + "B");
        addShortcutRow(grid, "Pop out / dock Feather Wand", mod + "D");
        addShortcutRow(grid, "Send message", "Enter");
        addShortcutRow(grid, "New line in composer", "Shift+Enter");
        addShortcutRow(grid, "Recall last prompt (empty input)", "Up");
        addShortcutRow(grid, "Stop response / close popup", "Esc");
        addShortcutRow(grid, "New conversation", mod + "N");
        addShortcutRow(grid, "Switch model", mod + "M");
        addShortcutRow(grid, "Commands, elements, and saved prompts", "@");
        content.add(grid, java.awt.BorderLayout.CENTER);

        javax.swing.JPanel footer = new javax.swing.JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 0, 0));
        footer.setOpaque(false);
        org.qainsights.jmeter.ai.gui.ds.DsButton done =
                new org.qainsights.jmeter.ai.gui.ds.DsButton("Close", org.qainsights.jmeter.ai.gui.ds.DsButton.Kind.PRIMARY)
                        .compact();
        done.addActionListener(e -> dialog.dispose());
        footer.add(done);
        content.add(footer, java.awt.BorderLayout.SOUTH);

        dialog.bodyPanel().add(content, java.awt.BorderLayout.CENTER);
        dialog.getRootPane().setDefaultButton(done);
        dialog.pack();
        int width = Math.max(440, dialog.getWidth());
        dialog.setMinimumSize(new java.awt.Dimension(440, dialog.getPreferredSize().height));
        dialog.setSize(width, dialog.getHeight());
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
    }

    private static void addShortcutRow(javax.swing.JPanel container, String description, String shortcut) {
        javax.swing.JPanel row = new javax.swing.JPanel(new java.awt.BorderLayout(UiTokens.SPACE_4, 0));
        row.setOpaque(false);
        javax.swing.JLabel label = new javax.swing.JLabel(description);
        label.setFont(UiTokens.body(label.getFont()));
        label.setForeground(ThemeColors.foreground());
        org.qainsights.jmeter.ai.gui.ds.DsPill keycap =
                new org.qainsights.jmeter.ai.gui.ds.DsPill(shortcut, org.qainsights.jmeter.ai.gui.ds.DsPill.Tone.NEUTRAL)
                        .monoFont();
        row.add(label, java.awt.BorderLayout.WEST);
        row.add(keycap, java.awt.BorderLayout.EAST);
        container.add(row);
    }

    private void showAboutDialog() {
        Telemetry.record(TelemetryFeature.ABOUT_OPEN);
        var owner = resolveOwnerWindow();
        DsDialog dialog = new DsDialog(owner, "About Feather Wand", null, null, false, false);
        dialog.dialogHeader().setIcon(null);
        dialog.dialogHeader().setTitleText("About");
        DsButton close = new DsButton("Close", DsButton.Kind.PRIMARY);
        close.addActionListener(e -> dialog.dispose());
        dialog.bodyPanel().add(aboutContent(VersionUtils.getVersion(), () -> Year.now().getValue(),
                MarkdownLinkSupport::openUrl, text -> Toolkit.getDefaultToolkit().getSystemClipboard()
                        .setContents(new StringSelection(text), null), close), BorderLayout.CENTER);
        dialog.getRootPane().setDefaultButton(close);
        dialog.pack();
        dialog.centerOnOwnerWhenOpened();
        dialog.setVisible(true);
    }

    static JPanel aboutContent(String version, IntSupplier currentYear, Consumer<String> openLink,
                               Consumer<String> copyText, DsButton close) {
        JPanel content = new JPanel(new BorderLayout());
        content.setOpaque(false);
        JPanel details = aboutStack();
        details.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_5, UiTokens.SPACE_5, UiTokens.SPACE_4, UiTokens.SPACE_5));
        JPanel identity = new JPanel(new BorderLayout(UiTokens.SPACE_3, 0));
        identity.setOpaque(false);
        identity.add(new JLabel(BrandLogo.icon("featherwand", 36)), BorderLayout.WEST);
        JPanel name = aboutStack();
        JLabel title = aboutLabel("Feather Wand");
        title.setFont(UiTokens.title(title.getFont()));
        name.add(title);
        name.add(Box.createVerticalStrut(UiTokens.SPACE_1));
        JLabel versionLabel = aboutLabel("Version " + version);
        versionLabel.setFont(UiTokens.mono(versionLabel.getFont()));
        versionLabel.setForeground(ThemeColors.secondaryText(ThemeColors.canvas()));
        name.add(versionLabel);
        identity.add(name, BorderLayout.CENTER);
        identity.setAlignmentX(Component.LEFT_ALIGNMENT);
        details.add(identity);
        details.add(Box.createVerticalStrut(UiTokens.SPACE_4));
        details.add(aboutLabel("AI agent for Apache JMeter"));
        details.add(Box.createVerticalStrut(UiTokens.SPACE_1));
        JLabel creator = aboutLabel("Created by " + CREATOR);
        creator.setForeground(ThemeColors.secondaryText(ThemeColors.canvas()));
        details.add(creator);
        details.add(Box.createVerticalStrut(UiTokens.SPACE_4));

        JLabel resources = aboutLabel("Project links");
        resources.setFont(UiTokens.label(resources.getFont()));
        details.add(resources);
        details.add(Box.createVerticalStrut(UiTokens.SPACE_2));
        JPanel links = new JPanel(new GridLayout(0, 2, UiTokens.SPACE_2, UiTokens.SPACE_2));
        links.setOpaque(false);
        links.setAlignmentX(Component.LEFT_ALIGNMENT);
        links.add(aboutLink("jmeter.ai", "https://jmeter.ai", TelemetryFeature.ABOUT_PROJECT_SITE_CLICK, openLink));
        links.add(aboutSiteLink(openLink));
        links.add(aboutLink("GitHub", PROJECT_URL, TelemetryFeature.ABOUT_GITHUB_CLICK, openLink));
        links.add(aboutLink("Donate", Constants.DONATE_LINK, TelemetryFeature.ABOUT_DONATE_CLICK, openLink));
        details.add(links);
        details.add(Box.createVerticalStrut(UiTokens.SPACE_4));

        JPanel legal = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        legal.setOpaque(false);
        legal.setAlignmentX(Component.LEFT_ALIGNMENT);
        legal.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, ThemeColors.separator()),
                BorderFactory.createEmptyBorder(UiTokens.SPACE_2, 0, 0, 0)));
        legal.add(aboutSecondaryLabel("License:"));
        DsButton license = new DsButton("MIT", DsButton.Kind.GHOST).compact();
        license.setForeground(ThemeColors.accent());
        license.getAccessibleContext().setAccessibleName("MIT license");
        configureAboutLink(license, PROJECT_URL + "/blob/main/LICENSE", TelemetryFeature.ABOUT_LICENSE_CLICK, openLink);
        legal.add(license);
        int endYear = currentYear.getAsInt();
        String years = endYear <= COPYRIGHT_START_YEAR ? Integer.toString(COPYRIGHT_START_YEAR)
                : COPYRIGHT_START_YEAR + "–" + endYear;
        legal.add(aboutSecondaryLabel("·  © " + years + " " + CREATOR));
        details.add(legal);
        content.add(details, BorderLayout.CENTER);

        JPanel footer = new JPanel(new BorderLayout(UiTokens.SPACE_3, 0));
        footer.setBackground(ThemeColors.subtleSurface());
        footer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, ThemeColors.separator()),
                BorderFactory.createEmptyBorder(
                        UiTokens.SPACE_3, UiTokens.SPACE_5, UiTokens.SPACE_3, UiTokens.SPACE_5)));
        DsButton copy = new DsButton("Copy version info", DsButton.Kind.OUTLINED);
        copy.setIcon(ActionIcons.copy(14));
        JLabel feedback = aboutSecondaryLabel(" ");
        feedback.setForeground(ThemeColors.secondaryText(footer.getBackground()));
        copy.addActionListener(e -> {
            try {
                copyText.accept("Feather Wand " + version);
                feedback.setText("Copied");
            } catch (IllegalStateException | SecurityException ex) {
                feedback.setText("Copy failed");
            }
        });
        footer.add(copy, BorderLayout.WEST);
        footer.add(feedback, BorderLayout.CENTER);
        footer.add(close, BorderLayout.EAST);
        content.add(footer, BorderLayout.SOUTH);
        Dimension preferred = content.getPreferredSize();
        content.setPreferredSize(new Dimension(Math.max(448, preferred.width), preferred.height));
        return content;
    }

    private static JPanel aboutStack() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.PAGE_AXIS));
        panel.setOpaque(false);
        return panel;
    }

    private static JLabel aboutLabel(String text) {
        JLabel label = new JLabel(text);
        label.setFont(UiTokens.body(label.getFont()));
        label.setForeground(ThemeColors.foreground());
        return label;
    }

    private static JLabel aboutSecondaryLabel(String text) {
        JLabel label = aboutLabel(text);
        label.setFont(UiTokens.caption(label.getFont()));
        label.setForeground(ThemeColors.secondaryText(ThemeColors.canvas()));
        return label;
    }

    static DsButton aboutSiteLink(Consumer<String> openLink) {
        return aboutLink("QAInsights.com", "https://qainsights.com", TelemetryFeature.ABOUT_SITE_CLICK, openLink);
    }

    private static DsButton aboutLink(String label, String url, TelemetryFeature event, Consumer<String> openLink) {
        // Same text-link treatment as the welcome links and the licence link below.
        DsButton link = new DsButton(label, DsButton.Kind.GHOST).bodyFont();
        link.setForeground(ThemeColors.accent());
        link.setIcon(ActionIcons.externalLink(14));
        link.setHorizontalTextPosition(SwingConstants.LEADING);
        link.setHorizontalAlignment(SwingConstants.LEADING);
        configureAboutLink(link, url, event, openLink);
        return link;
    }

    private static void configureAboutLink(DsButton button, String url, TelemetryFeature event,
                                           Consumer<String> openLink) {
        button.setToolTipText(url);
        button.addActionListener(e -> {
            Telemetry.record(event);
            openLink.accept(url);
        });
    }

    private JMenuItem exportItem(String label, ConversationExporter.Format format) {
        JMenuItem item = new JMenuItem(label, format == ConversationExporter.Format.MARKDOWN
                ? SettingsIcon.MARKDOWN : SettingsIcon.HTML);
        item.addActionListener(e -> exportWithDialog(format));
        return item;
    }

    /** Number of items in the popup (for tests). */
    int menuItemCount() {
        return menu.getComponentCount();
    }

    String menuItemLabel(int index) {
        java.awt.Component component = menu.getComponent(index);
        return component instanceof JMenuItem item ? item.getText() : null;
    }

    void activateMenuItem(int index) {
        if (menu.getComponent(index) instanceof JMenuItem item) {
            item.doClick();
        }
    }

    private void exportWithDialog(ConversationExporter.Format format) {
        exportSessionWithDialog(dialogParent, sessionSupplier.get(), format);
    }

    static void exportSessionWithDialog(
            Component dialogParent, ConversationSession session, ConversationExporter.Format format) {
        if (session == null || session.turns().isEmpty()) {
            DsToast.info(dialogParent, "Nothing to export yet. Send a message first.");
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new java.io.File("feather-wand-chat-" + session.id() + format.extension()));
        chooser.setFileFilter(new FileNameExtensionFilter(
                format == ConversationExporter.Format.HTML ? "HTML files" : "Markdown files",
                format.extension().substring(1)));
        if (chooser.showSaveDialog(dialogParent) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path target = chooser.getSelectedFile().toPath();
        if (!target.getFileName().toString().endsWith(format.extension())) {
            target = target.resolveSibling(target.getFileName() + format.extension());
        }
        if (java.nio.file.Files.exists(target) && !DsConfirm.ask(dialogParent, "Export chat",
                "Replace the existing file?\n" + target.getFileName(), "Replace", "Cancel", true)) {
            return;
        }
        try {
            ConversationExporter.write(session, target, format);
            Telemetry.record(format == ConversationExporter.Format.HTML
                    ? TelemetryFeature.EXPORT_HTML : TelemetryFeature.EXPORT_MD);
            DsToast.success(dialogParent, "Chat exported to " + target.getFileName() + ".");
        } catch (IOException e) {
            log.warn("Could not export conversation to {}", target, e);
            DsToast.error(dialogParent, "Could not write the export file:\n" + e.getMessage());
        }
    }
}

package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import javax.swing.JCheckBoxMenuItem;
import javax.swing.JFileChooser;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.SwingWorker;
import javax.swing.filechooser.FileNameExtensionFilter;

import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.service.session.ConversationExporter;
import org.qainsights.jmeter.ai.service.session.ConversationSession;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryConfig;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;
import org.qainsights.jmeter.ai.utils.UserPropertiesWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Header overflow menu for provider setup and conversation export actions.
 * The heavy lifting lives in {@link ConversationExporter}; this class is
 * dialog plumbing only.
 */
class SessionMenuButton extends QuietButton {

    private static final Logger log = LoggerFactory.getLogger(SessionMenuButton.class);

    private final transient Component dialogParent;
    private final transient Supplier<ConversationSession> sessionSupplier;
    private final transient Supplier<List<ConversationSession>> recentSessionsSupplier;
    private final transient Consumer<String> onRestoreSession;
    private final JPopupMenu menu;
    private JMenu recentChatsMenu;

    record ExtraActions(Runnable help, Runnable whatsNew, Runnable testimonial, Runnable donate) {
        static final ExtraActions NONE = new ExtraActions(null, null, null, null);
    }

    SessionMenuButton(
            Component dialogParent,
            Supplier<ConversationSession> sessionSupplier,
            Runnable connectProvider) {
        this(dialogParent, sessionSupplier, connectProvider, null, null, ExtraActions.NONE);
    }

    SessionMenuButton(
            Component dialogParent,
            Supplier<ConversationSession> sessionSupplier,
            Runnable connectProvider,
            Supplier<List<ConversationSession>> recentSessionsSupplier,
            Consumer<String> onRestoreSession) {
        this(dialogParent, sessionSupplier, connectProvider,
                recentSessionsSupplier, onRestoreSession, ExtraActions.NONE);
    }

    SessionMenuButton(
            Component dialogParent,
            Supplier<ConversationSession> sessionSupplier,
            Runnable connectProvider,
            Supplier<List<ConversationSession>> recentSessionsSupplier,
            Consumer<String> onRestoreSession,
            ExtraActions extraActions) {
        super("");
        this.dialogParent = dialogParent;
        this.sessionSupplier = sessionSupplier;
        this.recentSessionsSupplier = recentSessionsSupplier;
        this.onRestoreSession = onRestoreSession;
        iconOnly(UiTokens.HEADER_CONTROL_HEIGHT);
        setIcon(ActionIcons.more(16));
        setToolTipText("More actions");
        getAccessibleContext().setAccessibleName("More actions");

        menu = new JPopupMenu();
        JMenuItem connect = new JMenuItem("Connect a provider…");
        connect.addActionListener(e -> {
            if (connectProvider != null) {
                connectProvider.run();
            }
        });
        menu.add(connect);
        if (recentSessionsSupplier != null && onRestoreSession != null) {
            recentChatsMenu = new JMenu("Recent chats");
            menu.add(recentChatsMenu);
        }
        menu.addSeparator();
        menu.add(exportItem("Export chat as Markdown…", ConversationExporter.Format.MARKDOWN));
        menu.add(exportItem("Export chat as HTML…", ConversationExporter.Format.HTML));
        menu.addSeparator();
        menu.add(PreferencesMenuBuilder.build(dialogParent));
        menu.add(telemetryToggleItem());
        addExtraActions(extraActions == null ? ExtraActions.NONE : extraActions);
        addActionListener(e -> {
            org.qainsights.jmeter.ai.gui.ds.DsPopup.styleMenu(menu);
            loadRecentChats();
            menu.show(this, 0, getHeight());
        });
    }

    void loadRecentChats() {
        if (recentChatsMenu == null || !recentChatsMenu.isEnabled()) {
            return;
        }
        recentChatsMenu.setEnabled(false);
        recentChatsMenu.setText("Loading recent chats…");
        new SwingWorker<List<ConversationSession>, Void>() {
            @Override
            protected List<ConversationSession> doInBackground() {
                return recentSessionsSupplier.get();
            }

            @Override
            protected void done() {
                try {
                    populateRecentChats(get());
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (java.util.concurrent.ExecutionException ex) {
                    log.warn("Could not list recent conversations", ex);
                    populateRecentChats(List.of());
                } finally {
                    recentChatsMenu.setText("Recent chats");
                    recentChatsMenu.setEnabled(true);
                }
            }
        }.execute();
    }

    private void populateRecentChats(List<ConversationSession> recent) {
        recentChatsMenu.removeAll();
        if (recent == null || recent.isEmpty()) {
            JMenuItem empty = new JMenuItem("No saved chats yet");
            empty.setEnabled(false);
            recentChatsMenu.add(empty);
        } else {
            for (ConversationSession session : recent) {
                JMenuItem item = new JMenuItem(sessionLabel(session));
                String id = session.id();
                item.addActionListener(e -> onRestoreSession.accept(id));
                recentChatsMenu.add(item);
            }
        }
        org.qainsights.jmeter.ai.gui.ds.DsPopup.styleMenu(recentChatsMenu.getPopupMenu());
    }

    static String sessionLabel(ConversationSession session) {
        var displayTurns = session.displayTurns();
        String preview = displayTurns.stream()
                .filter(t -> "user".equals(t.role()))
                .map(ConversationSession.Turn::text)
                .map(org.qainsights.jmeter.ai.service.attach.AttachmentMarkerParser::stripMarkers)
                .map(s -> s.replace('\n', ' ').trim())
                .filter(s -> !s.isEmpty())
                .findFirst()
                .orElse(session.id());
        if (preview.length() > 42) {
            preview = preview.substring(0, 42) + "\u2026";
        }
        int turns = displayTurns.size();
        return preview + " (" + turns + (turns == 1 ? " msg)" : " msgs)");
    }

    private JCheckBoxMenuItem telemetryToggleItem() {
        TelemetryConfig config = new TelemetryConfig();
        boolean environmentOptOut = config.isEnvironmentOptOut();
        JCheckBoxMenuItem item = new JCheckBoxMenuItem(
                "Send anonymous usage telemetry", config.isEnabled());
        item.setEnabled(!environmentOptOut);
        item.setToolTipText(environmentOptOut
                ? "Disabled by DO_NOT_TRACK or FEATHER_WAND_TELEMETRY."
                : "Anonymous daily usage counts only — never prompts, API keys, or test plans. Saved to user.properties.");
        item.addActionListener(e -> applyTelemetryPreference(item.isSelected()));
        return item;
    }

    private void applyTelemetryPreference(boolean enabled) {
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
            JOptionPane.showMessageDialog(dialogParent,
                    "The telemetry preference applies to this session but could not be saved to user.properties.",
                    "Telemetry preference not saved", JOptionPane.WARNING_MESSAGE);
        }
    }

    private void addExtraActions(ExtraActions actions) {
        menu.addSeparator();
        if (actions.help() != null) {
            JMenuItem help = new JMenuItem("Help & docs");
            help.addActionListener(e -> actions.help().run());
            menu.add(help);
        }
        JMenuItem shortcuts = new JMenuItem("Keyboard shortcuts");
        shortcuts.addActionListener(e -> showShortcutsDialog());
        menu.add(shortcuts);
        if (actions.whatsNew() != null) {
            JMenuItem whatsNew = new JMenuItem("What's new");
            whatsNew.addActionListener(e -> actions.whatsNew().run());
            menu.add(whatsNew);
        }
        if (actions.testimonial() != null) {
            JMenuItem testimonial = new JMenuItem("Share a testimonial");
            testimonial.addActionListener(e -> actions.testimonial().run());
            menu.add(testimonial);
        }
        if (actions.donate() != null) {
            JMenuItem donate = new JMenuItem("Support Feather Wand");
            donate.addActionListener(e -> actions.donate().run());
            menu.add(donate);
        }
        JMenuItem about = new JMenuItem("About Feather Wand");
        about.addActionListener(e -> showAboutDialog());
        menu.add(about);
        org.qainsights.jmeter.ai.gui.ds.DsPopup.styleMenu(menu);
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
        addShortcutRow(grid, "Toggle Feather Wand", mod + "A");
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
                new org.qainsights.jmeter.ai.gui.ds.DsButton("Done", org.qainsights.jmeter.ai.gui.ds.DsButton.Kind.PRIMARY)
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
        String version = org.qainsights.jmeter.ai.utils.VersionUtils.getVersion();
        java.awt.Window owner = resolveOwnerWindow();
        org.qainsights.jmeter.ai.gui.ds.DsDialog dialog = new org.qainsights.jmeter.ai.gui.ds.DsDialog(
                owner,
                "About Feather Wand",
                "Version " + version,
                BrandLogo.icon("featherwand", 20),
                false,
                false);
        javax.swing.JPanel content = new javax.swing.JPanel(new java.awt.BorderLayout(0, UiTokens.SPACE_3));
        content.setOpaque(false);
        content.setBorder(javax.swing.BorderFactory.createEmptyBorder(
                UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_3, UiTokens.SPACE_4));
        javax.swing.JLabel info = new javax.swing.JLabel(
                "<html>AI Agent for Apache JMeter by QAInsights<br>https://jmeter.ai</html>");
        info.setFont(UiTokens.body(info.getFont()));
        info.setForeground(ThemeColors.foreground());
        content.add(info, java.awt.BorderLayout.CENTER);

        javax.swing.JPanel footer = new javax.swing.JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 0, 0));
        footer.setOpaque(false);
        org.qainsights.jmeter.ai.gui.ds.DsButton close =
                new org.qainsights.jmeter.ai.gui.ds.DsButton("Close", org.qainsights.jmeter.ai.gui.ds.DsButton.Kind.PRIMARY)
                        .compact();
        close.addActionListener(e -> dialog.dispose());
        footer.add(close);
        content.add(footer, java.awt.BorderLayout.SOUTH);

        dialog.bodyPanel().add(content, java.awt.BorderLayout.CENTER);
        dialog.getRootPane().setDefaultButton(close);
        dialog.pack();
        int width = Math.max(360, dialog.getWidth());
        dialog.setMinimumSize(new java.awt.Dimension(360, dialog.getPreferredSize().height));
        dialog.setSize(width, dialog.getHeight());
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
    }

    private JMenuItem exportItem(String label, ConversationExporter.Format format) {
        JMenuItem item = new JMenuItem(label);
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
        ConversationSession session = sessionSupplier.get();
        if (session == null || session.turns().isEmpty()) {
            JOptionPane.showMessageDialog(dialogParent,
                    "There's nothing to export yet - send a message first.",
                    "Export chat", JOptionPane.INFORMATION_MESSAGE);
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
        if (java.nio.file.Files.exists(target) && JOptionPane.showConfirmDialog(dialogParent,
                "Replace the existing file?\n" + target.getFileName(),
                "Export chat", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
            return;
        }
        try {
            ConversationExporter.write(session, target, format);
            Telemetry.record(format == ConversationExporter.Format.HTML
                    ? TelemetryFeature.EXPORT_HTML : TelemetryFeature.EXPORT_MD);
        } catch (IOException e) {
            log.warn("Could not export conversation to {}", target, e);
            JOptionPane.showMessageDialog(dialogParent,
                    "Could not write the export file:\n" + e.getMessage(),
                    "Export chat", JOptionPane.ERROR_MESSAGE);
        }
    }
}

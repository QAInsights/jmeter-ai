package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Desktop;
import java.awt.FlowLayout;
import java.awt.HeadlessException;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.function.Consumer;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.KeyStroke;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.text.BadLocationException;

import org.apache.jmeter.gui.GuiPackage;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsDialog;
import org.qainsights.jmeter.ai.gui.ds.DsScrollPane;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/** Displays a Make it pass Markdown report inside JMeter. */
final class FixReportDialog extends DsDialog {
    private static final String READ_ERROR = "The report file could not be read.";

    private final File reportFile;
    private final Consumer<String> reportFallback;
    private final JTextPane reportPane = MarkdownLinkSupport.createPane();
    private final JButton copyButton = new DsButton("Copy", DsButton.Kind.OUTLINED).compact();
    private final String markdown;
    private JTextField pathField;

    FixReportDialog(File reportFile, Consumer<String> reportFallback) {
        super(mainFrame(), "Make it pass report", null, null, false, true);
        this.reportFile = reportFile;
        this.reportFallback = reportFallback == null ? ignored -> { } : reportFallback;

        String path = reportPath();
        String content;
        boolean readable = false;
        try {
            if (reportFile == null) {
                throw new IOException("No report file");
            }
            content = Files.readString(reportFile.toPath(), StandardCharsets.UTF_8);
            readable = true;
        } catch (IOException | SecurityException e) {
            content = READ_ERROR + "\n\n" + path;
        }
        markdown = content;
        copyButton.setEnabled(readable);

        bodyPanel().add(buildContent(path), BorderLayout.CENTER);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(780, 640);
        setLocationRelativeTo(getOwner());
    }

    private JPanel buildContent(String path) {
        JPanel root = new JPanel(new BorderLayout(0, UiTokens.SPACE_3));
        root.setOpaque(false);
        root.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_3, UiTokens.SPACE_4, UiTokens.SPACE_3, UiTokens.SPACE_4));

        reportPane.setEditable(false);
        reportPane.setBackground(ThemeColors.canvas());
        reportPane.setForeground(ThemeColors.foreground());
        reportPane.setCaretColor(reportPane.getBackground());
        java.awt.Font textFont = UIManager.getFont("TextPane.font");
        if (textFont != null) {
            reportPane.setFont(textFont);
        }
        try {
            new MarkdownRenderer().process(reportPane.getStyledDocument(), markdown);
        } catch (BadLocationException e) {
            reportPane.setText(markdown);
        }
        reportPane.setCaretPosition(0);

        JScrollPane scrollPane = DsScrollPane.style(new JScrollPane(reportPane));
        root.add(scrollPane, BorderLayout.CENTER);

        pathField = new JTextField(path);
        pathField.setEditable(false);
        pathField.setOpaque(false);
        pathField.setBorder(BorderFactory.createEmptyBorder());
        pathField.setFont(UiTokens.caption(pathField.getFont()));
        pathField.setForeground(ThemeColors.secondaryText());
        pathField.setToolTipText(path);

        JButton openButton = new DsButton("Open file", DsButton.Kind.OUTLINED).compact();
        openButton.addActionListener(event -> openFile());
        JButton closeButton = new DsButton("Close", DsButton.Kind.PRIMARY).compact();
        closeButton.addActionListener(event -> dispose());

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_2, 0));
        actions.setOpaque(false);
        actions.add(copyButton);
        actions.add(openButton);
        actions.add(closeButton);

        JPanel footer = new JPanel(new BorderLayout(UiTokens.SPACE_3, 0));
        footer.setOpaque(false);
        footer.add(pathField, BorderLayout.CENTER);
        footer.add(actions, BorderLayout.EAST);
        root.add(footer, BorderLayout.SOUTH);

        copyButton.addActionListener(event -> copyMarkdown());
        return root;
    }

    @Override
    public void refreshTheme() {
        super.refreshTheme();
        if (reportPane != null) {
            reportPane.setBackground(ThemeColors.canvas());
            reportPane.setForeground(ThemeColors.foreground());
            reportPane.setCaretColor(ThemeColors.canvas());
            if (markdown != null) {
                int caret = reportPane.getCaretPosition();
                reportPane.setText("");
                try {
                    new MarkdownRenderer().process(reportPane.getStyledDocument(), markdown);
                } catch (BadLocationException e) {
                    reportPane.setText(markdown);
                }
                reportPane.setCaretPosition(Math.min(caret, reportPane.getDocument().getLength()));
            }
        }
        if (pathField != null) {
            pathField.setForeground(ThemeColors.secondaryText());
        }
    }

    private void copyMarkdown() {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new StringSelection(markdown), null);
            copyButton.setText("Copied");
            Timer timer = new Timer(1500, event -> copyButton.setText("Copy"));
            timer.setRepeats(false);
            timer.start();
        } catch (HeadlessException | IllegalStateException | SecurityException ignored) {
            // Clipboard access is not available in every desktop environment.
        }
    }

    private void openFile() {
        if (reportFile == null) {
            reportFallback.accept(reportPath());
            return;
        }
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(reportFile);
                return;
            }
        } catch (IOException | UnsupportedOperationException | IllegalArgumentException | SecurityException ignored) {
            // Fall back to the existing report-opening handler.
        }
        reportFallback.accept(reportPath());
    }

    private String reportPath() {
        return reportFile == null ? "" : reportFile.getAbsolutePath();
    }

    private static java.awt.Frame mainFrame() {
        GuiPackage gui = GuiPackage.getInstance();
        return gui == null ? null : gui.getMainFrame();
    }
}

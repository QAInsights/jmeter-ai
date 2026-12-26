package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Desktop;
import java.awt.FlowLayout;
import java.awt.HeadlessException;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.text.BadLocationException;
import javax.swing.text.Caret;
import javax.swing.text.Element;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;

import org.apache.jmeter.gui.GuiPackage;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsDialog;
import org.qainsights.jmeter.ai.gui.ds.DsScrollPane;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.utils.ShareAttribution;

/** Displays a Make it pass Markdown report inside JMeter. */
final class FixReportDialog extends DsDialog {
    private static final String READ_ERROR = "The report file could not be read.";

    private final File reportFile;
    private final Consumer<String> reportFallback;
    private final JTextPane reportPane = MarkdownLinkSupport.createPane();
    private final JButton copyButton = new DsButton("Copy", DsButton.Kind.OUTLINED).compact();
    private final String markdown;
    private JScrollPane reportScrollPane;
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
        if (reportPane.getFont() != null) {
            reportPane.getStyledDocument().putProperty("featherwand.baseFont", reportPane.getFont());
        }
        try {
            new MarkdownRenderer().process(reportPane.getStyledDocument(), markdown);
        } catch (BadLocationException e) {
            reportPane.setText(markdown);
        }
        reportPane.setCaretPosition(0);

        reportScrollPane = DsScrollPane.style(new JScrollPane(reportPane));
        root.add(reportScrollPane, BorderLayout.CENTER);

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
            // DsDialog refreshes its root before Swing visits its children.
            // Darklaf's old text delegate is already detached at that point.
            reportPane.updateUI();
            reportPane.setBackground(ThemeColors.canvas());
            reportPane.setForeground(ThemeColors.foreground());
            reportPane.setCaretColor(ThemeColors.canvas());
            if (markdown != null) {
                rebuildReportPreservingSelectionAndScroll();
            }
        }
        if (pathField != null) {
            pathField.setForeground(ThemeColors.secondaryText());
        }
    }

    private void rebuildReportPreservingSelectionAndScroll() {
        Point viewPos = reportScrollPane != null
                ? reportScrollPane.getViewport().getViewPosition() : null;
        StyledDocument doc = reportPane.getStyledDocument();
        int dot = reportPane.getCaret().getDot();
        int mark = reportPane.getCaret().getMark();
        List<Selection> codeSelections = embeddedTextAreas(doc).stream()
                .map(area -> new Selection(area.getCaret())).toList();
        reportPane.setText("");
        if (reportPane.getFont() != null) {
            doc.putProperty("featherwand.baseFont", reportPane.getFont());
        }
        try {
            new MarkdownRenderer().process(doc, markdown);
        } catch (BadLocationException e) {
            reportPane.setText(markdown);
        }
        int len = doc.getLength();
        reportPane.getCaret().setDot(Math.min(mark, len));
        reportPane.getCaret().moveDot(Math.min(dot, len));
        List<JTextArea> codeAreas = embeddedTextAreas(doc);
        for (int i = 0; i < Math.min(codeSelections.size(), codeAreas.size()); i++) {
            codeSelections.get(i).restore(codeAreas.get(i).getCaret());
        }
        restoreScrollPosition(viewPos);
    }

    private void restoreScrollPosition(Point viewPos) {
        if (viewPos == null || reportScrollPane == null) {
            return;
        }
        SwingUtilities.invokeLater(() -> {
            if (reportScrollPane != null) {
                var vp = reportScrollPane.getViewport();
                int maxX = Math.max(0, reportPane.getPreferredSize().width - vp.getExtentSize().width);
                int maxY = Math.max(0, reportPane.getPreferredSize().height - vp.getExtentSize().height);
                vp.setViewPosition(new Point(Math.min(viewPos.x, maxX), Math.min(viewPos.y, maxY)));
            }
        });
    }

    private record Selection(int dot, int mark, boolean visible) {
        Selection(Caret caret) {
            this(caret.getDot(), caret.getMark(), caret.isSelectionVisible());
        }

        void restore(Caret caret) {
            caret.setDot(mark);
            caret.moveDot(dot);
            caret.setSelectionVisible(visible);
        }
    }

    private static List<JTextArea> embeddedTextAreas(StyledDocument doc) {
        List<JTextArea> areas = new ArrayList<>();
        for (int offset = 0; offset < doc.getLength();) {
            Element run = doc.getCharacterElement(offset);
            collectTextAreas(StyleConstants.getComponent(run.getAttributes()), areas);
            offset = run.getEndOffset();
        }
        return areas;
    }

    private static void collectTextAreas(Component component, List<JTextArea> areas) {
        if (component instanceof JTextArea area) {
            areas.add(area);
        } else if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                collectTextAreas(child, areas);
            }
        }
    }

    private void copyMarkdown() {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new StringSelection(ShareAttribution.refreshMarkdown(markdown)), null);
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

package org.qainsights.jmeter.ai.gui;

import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Point;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.net.URI;
import javax.swing.JTextPane;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.Element;
import javax.swing.text.Position;
import javax.swing.text.StyledDocument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Makes styled markdown links inside read-only {@link JTextPane} views
 * interactive: shows a hand cursor and URL tooltip on hover, and opens
 * {@code http://} / {@code https://} URLs on click.
 */
final class MarkdownLinkSupport {

    private static final Logger log = LoggerFactory.getLogger(MarkdownLinkSupport.class);

    private MarkdownLinkSupport() {
    }

    static JTextPane createPane() {
        JTextPane pane = new JTextPane() {
            @Override
            public String getToolTipText(MouseEvent event) {
                return urlAt(this, event.getPoint());
            }

            @Override
            public String getSelectedText() {
                // The renderer stores no-break spaces at styled-run edges so they keep a
                // visible width; copied text must use ordinary spaces so shells split it.
                String selected = super.getSelectedText();
                return selected == null ? null : selected.replace('\u00A0', ' ');
            }
        };
        ToolTipManager.sharedInstance().registerComponent(pane);
        MouseAdapter handler = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent event) {
                String url = urlAt(pane, event.getPoint());
                pane.setCursor(url != null
                        ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                        : Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
            }

            @Override
            public void mouseExited(MouseEvent event) {
                pane.setCursor(Cursor.getDefaultCursor());
            }

            @Override
            public void mouseClicked(MouseEvent event) {
                if (!SwingUtilities.isLeftMouseButton(event) || event.getClickCount() != 1) {
                    return;
                }
                String url = urlAt(pane, event.getPoint());
                if (url != null) {
                    openUrl(url);
                }
            }
        };
        pane.addMouseListener(handler);
        pane.addMouseMotionListener(handler);
        pane.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent event) {
                if (event.getKeyCode() == KeyEvent.VK_ENTER || event.getKeyCode() == KeyEvent.VK_SPACE) {
                    String url = urlAtCaretOrFirst(pane);
                    if (url != null) {
                        event.consume();
                        openUrl(url);
                    }
                }
            }
        });
        return pane;
    }

    static String urlAtCaretOrFirst(JTextPane pane) {
        if (pane == null) {
            return null;
        }
        StyledDocument doc = pane.getStyledDocument();
        if (doc == null || doc.getLength() == 0) {
            return null;
        }
        int caret = Math.max(0, Math.min(pane.getCaretPosition(), doc.getLength() - 1));
        String atCaret = urlAtOffset(doc, caret);
        if (atCaret != null) {
            return atCaret;
        }
        for (int offset = 0; offset < doc.getLength();) {
            Element element = doc.getCharacterElement(offset);
            String url = urlFromElement(element);
            if (url != null) {
                return url;
            }
            offset = Math.max(offset + 1, element.getEndOffset());
        }
        return null;
    }

    private static String urlAtOffset(StyledDocument doc, int offset) {
        return urlFromElement(doc.getCharacterElement(offset));
    }

    private static String urlFromElement(Element element) {
        if (element == null) {
            return null;
        }
        AttributeSet attrs = element.getAttributes();
        Object raw = attrs.getAttribute(MarkdownRenderer.LINK_URL_ATTRIBUTE);
        return raw instanceof String url && isWebUrl(url) ? url : null;
    }

    static String urlAt(JTextPane pane, Point point) {
        if (pane == null || point == null) {
            return null;
        }
        StyledDocument doc = pane.getStyledDocument();
        if (doc == null || doc.getLength() == 0) {
            return null;
        }
        int offset = pane.viewToModel2D(point);
        if (offset < 0) {
            return null;
        }
        if (offset == doc.getLength() || !isPointOnCharacter(pane, offset, point)) {
            offset--;
            if (offset < 0 || !isPointOnCharacter(pane, offset, point)) {
                return null;
            }
        }
        Element element = doc.getCharacterElement(offset);
        AttributeSet attrs = element.getAttributes();
        Object raw = attrs.getAttribute(MarkdownRenderer.LINK_URL_ATTRIBUTE);
        if (raw instanceof String url && isWebUrl(url)) {
            return url;
        }
        return null;
    }

    private static boolean isPointOnCharacter(JTextPane pane, int offset, Point point) {
        try {
            Rectangle2D start = pane.modelToView2D(offset);
            Rectangle2D end = pane.getUI().modelToView2D(pane, offset + 1, Position.Bias.Backward);
            if (start == null || end == null) {
                return false;
            }
            if (point.y < start.getY() || point.y > start.getMaxY()) {
                return false;
            }
            double left = Math.min(start.getX(), end.getX());
            double right = Math.max(start.getX(), end.getX());
            return end.getY() == start.getY() && point.x >= left && point.x < right;
        } catch (BadLocationException e) {
            return false;
        }
    }

    static boolean isWebUrl(String url) {
        if (url == null) {
            return false;
        }
        String trimmed = url.trim();
        return trimmed.regionMatches(true, 0, "http://", 0, 7)
                || trimmed.regionMatches(true, 0, "https://", 0, 8);
    }

    static void openUrl(String url) {
        try {
            URI uri = new URI(url.trim());
            boolean linux = "Linux".equals(System.getProperty("os.name"));
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                try {
                    Desktop.getDesktop().browse(uri);
                    return;
                } catch (IOException | UnsupportedOperationException e) {
                    if (!linux) {
                        throw e;
                    }
                    log.debug("Desktop browsing failed for markdown link, trying xdg-open", e);
                }
            }
            if (!linux) {
                throw new UnsupportedOperationException("Desktop browsing is unavailable");
            }
            new ProcessBuilder("xdg-open", uri.toASCIIString())
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
        } catch (Exception e) {
            log.error("Failed to open markdown link", e);
        }
    }
}

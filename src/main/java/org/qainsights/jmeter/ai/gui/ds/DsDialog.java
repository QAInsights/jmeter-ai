package org.qainsights.jmeter.ai.gui.ds;

import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.GraphicsConfiguration;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;

/**
 * Base design-system dialog that removes the duplicate OS title bar via
 * {@code setUndecorated(true)} while preserving {@link #setTitle(String)} for
 * accessibility, taskbars, and window managers.
 * <p>
 * Includes a single {@link DsDialogHeader}, 1px theme-aware outer border,
 * Escape-to-close key binding, double-click maximize/restore, and 8-edge resize
 * handles when constructed with {@code resizable == true}.
 */
public class DsDialog extends JDialog {

    private static final int RESIZE_MARGIN = 6;

    private final JPanel chromeRoot = new JPanel(new BorderLayout());
    private final JPanel bodyContainer = new JPanel(new BorderLayout());
    private final DsDialogHeader header;
    private final boolean edgeResizable;
    private Rectangle restoredBounds;

    public DsDialog(Window owner, String title, String subtitle, Icon icon, boolean modal, boolean resizable) {
        super(owner, title, modal ? ModalityType.APPLICATION_MODAL : ModalityType.MODELESS);
        this.edgeResizable = resizable;
        setUndecorated(true);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        header = new DsDialogHeader(title, subtitle, icon, resizable, this::handleCloseRequested);
        header.setOnToggleMaximize(this::toggleMaximize);

        chromeRoot.setOpaque(true);
        bodyContainer.setOpaque(true);
        chromeRoot.add(header, BorderLayout.NORTH);
        chromeRoot.add(bodyContainer, BorderLayout.CENTER);
        super.setContentPane(chromeRoot);

        installEscapeToClose();
        if (resizable) {
            installEdgeResize();
        }
        refreshTheme();
    }

    public DsDialogHeader dialogHeader() {
        return header;
    }

    /** Returns the inner content panel beneath {@link DsDialogHeader}. */
    public JPanel bodyPanel() {
        return bodyContainer;
    }

    public boolean isEdgeResizable() {
        return edgeResizable;
    }

    public boolean isMaximized() {
        return restoredBounds != null;
    }

    @Override
    public void setTitle(String title) {
        super.setTitle(title);
        if (header != null) {
            header.setTitleText(title);
        }
    }

    public void toggleMaximize() {
        if (!edgeResizable) {
            return;
        }
        if (restoredBounds != null) {
            setBounds(restoredBounds);
            restoredBounds = null;
            return;
        }
        restoredBounds = getBounds();
        GraphicsConfiguration gc = getGraphicsConfiguration();
        if (gc != null) {
            Rectangle screen = gc.getBounds();
            Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(gc);
            setBounds(
                    screen.x + insets.left,
                    screen.y + insets.top,
                    Math.max(320, screen.width - insets.left - insets.right),
                    Math.max(240, screen.height - insets.top - insets.bottom));
        }
    }

    public void refreshTheme() {
        chromeRoot.setBackground(ThemeColors.canvas());
        chromeRoot.setBorder(BorderFactory.createLineBorder(ThemeColors.border(), 1));
        bodyContainer.setBackground(ThemeColors.canvas());
        if (header != null) {
            header.refreshTheme();
        }
    }

    /** Override in subclasses that need to veto or intercept close/Escape actions. */
    protected void handleCloseRequested() {
        dispose();
    }

    private void installEscapeToClose() {
        getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "dsDialogEscape");
        getRootPane().getActionMap().put("dsDialogEscape", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                handleCloseRequested();
            }
        });
    }

    private void installEdgeResize() {
        EdgeResizeListener listener = new EdgeResizeListener();
        chromeRoot.addMouseListener(listener);
        chromeRoot.addMouseMotionListener(listener);
    }

    private final class EdgeResizeListener extends MouseAdapter {
        private int activeEdge;
        private Point startScreen;
        private Rectangle startBounds;

        @Override
        public void mouseMoved(MouseEvent e) {
            int edge = detectEdge(e.getPoint());
            chromeRoot.setCursor(Cursor.getPredefinedCursor(cursorFor(edge)));
        }

        @Override
        public void mousePressed(MouseEvent e) {
            activeEdge = detectEdge(e.getPoint());
            if (activeEdge != 0) {
                restoredBounds = null;
                startScreen = e.getLocationOnScreen();
                startBounds = getBounds();
            }
        }

        @Override
        public void mouseDragged(MouseEvent e) {
            if (activeEdge == 0 || startScreen == null || startBounds == null) {
                return;
            }
            Point current = e.getLocationOnScreen();
            int dx = current.x - startScreen.x;
            int dy = current.y - startScreen.y;
            Dimension min = getMinimumSize();
            int minW = Math.max(280, min != null ? min.width : 280);
            int minH = Math.max(180, min != null ? min.height : 180);

            int x = startBounds.x;
            int y = startBounds.y;
            int w = startBounds.width;
            int h = startBounds.height;

            if ((activeEdge & 1) != 0) { // West
                int nextW = Math.max(minW, w - dx);
                x += (w - nextW);
                w = nextW;
            }
            if ((activeEdge & 2) != 0) { // East
                w = Math.max(minW, w + dx);
            }
            if ((activeEdge & 4) != 0) { // North
                int nextH = Math.max(minH, h - dy);
                y += (h - nextH);
                h = nextH;
            }
            if ((activeEdge & 8) != 0) { // South
                h = Math.max(minH, h + dy);
            }
            setBounds(x, y, w, h);
        }

        @Override
        public void mouseReleased(MouseEvent e) {
            activeEdge = 0;
            startScreen = null;
            startBounds = null;
        }

        private int detectEdge(Point p) {
            int edge = 0;
            if (p.x < RESIZE_MARGIN) {
                edge |= 1;
            } else if (p.x >= chromeRoot.getWidth() - RESIZE_MARGIN) {
                edge |= 2;
            }
            if (p.y < RESIZE_MARGIN) {
                edge |= 4;
            } else if (p.y >= chromeRoot.getHeight() - RESIZE_MARGIN) {
                edge |= 8;
            }
            return edge;
        }

        private int cursorFor(int edge) {
            return switch (edge) {
                case 1 -> Cursor.W_RESIZE_CURSOR;
                case 2 -> Cursor.E_RESIZE_CURSOR;
                case 4 -> Cursor.N_RESIZE_CURSOR;
                case 8 -> Cursor.S_RESIZE_CURSOR;
                case 5 -> Cursor.NW_RESIZE_CURSOR;
                case 6 -> Cursor.NE_RESIZE_CURSOR;
                case 9 -> Cursor.SW_RESIZE_CURSOR;
                case 10 -> Cursor.SE_RESIZE_CURSOR;
                default -> Cursor.DEFAULT_CURSOR;
            };
        }
    }
}

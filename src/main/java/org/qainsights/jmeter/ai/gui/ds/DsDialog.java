package org.qainsights.jmeter.ai.gui.ds;

import java.awt.BorderLayout;
import java.awt.Component;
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
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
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

    private final JPanel chromeRoot = new JPanel(new BorderLayout()) {
        @Override
        public void updateUI() {
            super.updateUI();
            if (bodyContainer != null && header != null) {
                refreshTheme();
            }
        }
    };
    private final JPanel bodyWrapper = new JPanel(new BorderLayout()) {
        @Override
        public void updateUI() {
            super.updateUI();
            setBackground(ThemeColors.canvas());
        }
    };
    private final JPanel bodyContainer = new JPanel(new BorderLayout()) {
        @Override
        public void updateUI() {
            super.updateUI();
            setBackground(ThemeColors.canvas());
        }
    };
    private final DsDialogHeader header;
    private final boolean edgeResizable;
    private final EdgeResizeListener edgeResizeListener;
    private Rectangle restoredBounds;

    public DsDialog(Window owner, String title, String subtitle, Icon icon, boolean modal, boolean resizable) {
        super(owner, title, modal ? ModalityType.APPLICATION_MODAL : ModalityType.MODELESS);
        this.edgeResizable = resizable;
        setResizable(resizable);
        setUndecorated(true);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        header = new DsDialogHeader(title, subtitle, icon, resizable, this::handleCloseRequested);
        header.setOnToggleMaximize(this::toggleMaximize);

        chromeRoot.setOpaque(true);
        bodyWrapper.setOpaque(true);
        bodyContainer.setOpaque(true);
        if (resizable) {
            // Reserve a thin resize margin on west/east/south outside body children
            // so side and bottom edge drags work even when bodyContainer is full.
            int pad = RESIZE_MARGIN - 1;
            bodyWrapper.setBorder(BorderFactory.createEmptyBorder(0, pad, pad, pad));
        }
        bodyWrapper.add(bodyContainer, BorderLayout.CENTER);
        chromeRoot.add(header, BorderLayout.NORTH);
        chromeRoot.add(bodyWrapper, BorderLayout.CENTER);
        super.setContentPane(chromeRoot);

        installEscapeToClose();
        installBodyFirstFocusPolicy();
        if (resizable) {
            edgeResizeListener = new EdgeResizeListener();
            chromeRoot.addMouseListener(edgeResizeListener);
            chromeRoot.addMouseMotionListener(edgeResizeListener);
            bodyWrapper.addMouseListener(edgeResizeListener);
            bodyWrapper.addMouseMotionListener(edgeResizeListener);
        } else {
            edgeResizeListener = null;
        }
        refreshTheme();
    }

    /**
     * Keeps {@link DsDialogHeader} buttons in the normal Tab traversal order,
     * but chooses the first focusable component inside {@link #bodyPanel()} as
     * the dialog's default/initial focus target when opening so forms don't
     * open with focus stuck on Maximize or Close.
     */
    private void installBodyFirstFocusPolicy() {
        java.awt.FocusTraversalPolicy base = getFocusTraversalPolicy();
        if (base == null) {
            base = new javax.swing.LayoutFocusTraversalPolicy();
        }
        final java.awt.FocusTraversalPolicy delegate = base;
        setFocusTraversalPolicy(new java.awt.FocusTraversalPolicy() {
            @Override
            public Component getComponentAfter(java.awt.Container aContainer, Component aComponent) {
                return delegate.getComponentAfter(aContainer, aComponent);
            }

            @Override
            public Component getComponentBefore(java.awt.Container aContainer, Component aComponent) {
                return delegate.getComponentBefore(aContainer, aComponent);
            }

            @Override
            public Component getFirstComponent(java.awt.Container aContainer) {
                return delegate.getFirstComponent(aContainer);
            }

            @Override
            public Component getLastComponent(java.awt.Container aContainer) {
                return delegate.getLastComponent(aContainer);
            }

            @Override
            public Component getDefaultComponent(java.awt.Container aContainer) {
                Component first = delegate.getFirstComponent(aContainer);
                if (first != null) {
                    Component current = first;
                    do {
                        if (SwingUtilities.isDescendingFrom(current, bodyContainer)) {
                            return current;
                        }
                        current = delegate.getComponentAfter(aContainer, current);
                    } while (current != null && current != first);
                }
                return delegate.getDefaultComponent(aContainer);
            }

            @Override
            public Component getInitialComponent(Window window) {
                return getDefaultComponent(window);
            }
        });
    }

    public DsDialogHeader dialogHeader() {
        return header;
    }

    /** Returns the inner content panel beneath {@link DsDialogHeader}. */
    public JPanel bodyPanel() {
        return bodyContainer;
    }

    /** Call after packing. Native placement can override the initial position on first show. */
    public void centerOnOwnerWhenOpened() {
        setLocationRelativeTo(getOwner());
        addWindowListener(new WindowAdapter() {
            @Override public void windowOpened(WindowEvent event) {
                setLocationRelativeTo(getOwner());
            }
        });
    }

    @Override
    public void setVisible(boolean visible) {
        if (visible) {
            DsMnemonics.install(getRootPane());
        }
        super.setVisible(visible);
    }

    public boolean isEdgeResizable() {
        return edgeResizable;
    }

    public boolean isMaximized() {
        return restoredBounds != null;
    }

    /** Returns the pre-maximize size when maximized, or {@link #getSize()} otherwise. */
    public Dimension restoredSize() {
        return restoredBounds != null ? restoredBounds.getSize() : getSize();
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

    /**
     * Restores normal bounds and clears maximized state before dragging a
     * maximized dialog, positioning the restored header under the pointer.
     */
    Point prepareForDrag(Point dragScreenPoint) {
        if (restoredBounds == null) {
            return getLocation();
        }
        Rectangle normal = restoredBounds;
        restoredBounds = null;
        int currentWidth = Math.max(1, getWidth());
        double anchorRatio = dragScreenPoint != null
                ? Math.max(0.0, Math.min(1.0, (dragScreenPoint.x - getX()) / (double) currentWidth))
                : 0.5;
        int nextX = dragScreenPoint != null
                ? dragScreenPoint.x - (int) Math.round(normal.width * anchorRatio)
                : normal.x;
        int nextY = dragScreenPoint != null
                ? dragScreenPoint.y - Math.min(header.getHeight() / 2, 16)
                : normal.y;
        Point clamped = DsDialogHeader.clampToScreen(this, nextX, nextY, dragScreenPoint);
        setBounds(clamped.x, clamped.y, normal.width, normal.height);
        return getLocation();
    }

    /** Updates cursor on a child (e.g. header) when hovering over an edge resize zone. */
    boolean updateResizeCursor(Component source, Point localPoint) {
        if (edgeResizeListener == null) {
            return false;
        }
        Point rootPoint = SwingUtilities.convertPoint(source, localPoint, chromeRoot);
        int edge = edgeResizeListener.detectEdge(rootPoint);
        source.setCursor(Cursor.getPredefinedCursor(edgeResizeListener.cursorFor(edge)));
        return edge != 0;
    }

    /** Starts an edge resize from a child component if the press is inside a resize zone. */
    boolean beginEdgeResize(Component source, Point localPoint, Point screenPoint) {
        if (edgeResizeListener == null) {
            return false;
        }
        Point rootPoint = SwingUtilities.convertPoint(source, localPoint, chromeRoot);
        return edgeResizeListener.beginAt(rootPoint, screenPoint);
    }

    /** Continues an active edge resize started from a child component. */
    boolean dragEdgeResize(Point screenPoint) {
        if (edgeResizeListener == null || !edgeResizeListener.isResizing()) {
            return false;
        }
        edgeResizeListener.dragTo(screenPoint);
        return true;
    }

    /** Finishes an active edge resize started from a child component. */
    void endEdgeResize() {
        if (edgeResizeListener != null) {
            edgeResizeListener.end();
        }
    }

    public void refreshTheme() {
        chromeRoot.setBackground(ThemeColors.canvas());
        chromeRoot.setBorder(BorderFactory.createLineBorder(ThemeColors.border(), 1));
        bodyWrapper.setBackground(ThemeColors.canvas());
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

    private final class EdgeResizeListener extends MouseAdapter {
        private int activeEdge;
        private Point startScreen;
        private Rectangle startBounds;

        @Override
        public void mouseMoved(MouseEvent e) {
            Point rootPoint = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), chromeRoot);
            int edge = detectEdge(rootPoint);
            e.getComponent().setCursor(Cursor.getPredefinedCursor(cursorFor(edge)));
        }

        @Override
        public void mousePressed(MouseEvent e) {
            if (!SwingUtilities.isLeftMouseButton(e)) {
                return;
            }
            Point rootPoint = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), chromeRoot);
            beginAt(rootPoint, e.getLocationOnScreen());
        }

        @Override
        public void mouseDragged(MouseEvent e) {
            dragTo(e.getLocationOnScreen());
        }

        @Override
        public void mouseReleased(MouseEvent e) {
            end();
        }

        boolean beginAt(Point rootPoint, Point screenPoint) {
            activeEdge = detectEdge(rootPoint);
            if (activeEdge != 0) {
                restoredBounds = null;
                startScreen = screenPoint;
                startBounds = getBounds();
                return true;
            }
            return false;
        }

        boolean isResizing() {
            return activeEdge != 0 && startScreen != null && startBounds != null;
        }

        void dragTo(Point current) {
            if (!isResizing() || current == null) {
                return;
            }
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

        void end() {
            activeEdge = 0;
            startScreen = null;
            startBounds = null;
        }

        int detectEdge(Point p) {
            if (p == null || chromeRoot.getWidth() <= 0 || chromeRoot.getHeight() <= 0) {
                return 0;
            }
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

        int cursorFor(int edge) {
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

package org.qainsights.jmeter.ai.gui.ds;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.ComponentListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.accessibility.AccessibleContext;
import javax.accessibility.AccessibleRole;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRootPane;
import javax.swing.JTextArea;
import javax.swing.RootPaneContainer;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;
import org.qainsights.jmeter.ai.gui.ActionIcons;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiElevation;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * Non-modal notice for outcomes that need no decision, shown over the surface that raised it.
 * <p>
 * Info and success notices dismiss themselves; warnings stay longer and errors stay until dismissed,
 * so a failure is never missed. One notice is shown per window: a new one replaces the previous.
 */
public final class DsToast extends JPanel {

    public enum Tone {
        INFO(4000),
        SUCCESS(4000),
        WARNING(8000),
        ERROR(0);

        private final int visibleMillis;

        Tone(int visibleMillis) {
            this.visibleMillis = visibleMillis;
        }

        /** Milliseconds before the notice dismisses itself; {@code 0} means it stays until dismissed. */
        public int visibleMillis() {
            return visibleMillis;
        }
    }

    static final int MAX_WIDTH = 420;
    /** Below this an owner is too narrow to read a wrapped notice in, so the window hosts it instead. */
    static final int MIN_ANCHOR_WIDTH = 280;
    private static final String CURRENT_KEY = "featherWand.dsToast";

    private final Tone tone;
    private final String message;
    private final JTextArea text;
    private final DsButton dismiss;
    private final Timer timer;
    private JLayeredPane host;
    private Component anchor;
    private ComponentListener hostListener;

    private DsToast(Tone tone, String message) {
        super(new BorderLayout(UiTokens.SPACE_2, 0));
        this.tone = tone;
        this.message = message;
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_2, UiTokens.SPACE_3, UiTokens.SPACE_2, UiTokens.SPACE_1));

        JLabel dot = new JLabel(ActionIcons.statusDot(8, this::toneColor));
        dot.setVerticalAlignment(SwingConstants.TOP);
        dot.setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_2 + 1, 0, 0, 0));
        add(dot, BorderLayout.WEST);

        text = new JTextArea(message);
        text.setEditable(false);
        text.setFocusable(false);
        text.setOpaque(false);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_1, 0, UiTokens.SPACE_1, 0));
        text.setFont(UiTokens.body(UIManager.getFont("Label.font")));
        text.setForeground(ThemeColors.foreground());
        add(text, BorderLayout.CENTER);

        dismiss = new DsButton("Dismiss", DsButton.Kind.GHOST).compact();
        dismiss.addActionListener(event -> dismiss());
        JPanel action = new JPanel(new BorderLayout());
        action.setOpaque(false);
        action.add(dismiss, BorderLayout.NORTH);
        add(action, BorderLayout.EAST);

        timer = new Timer(Math.max(1, tone.visibleMillis()), event -> dismiss());
        timer.setRepeats(false);
        MouseAdapter pauseWhileHovered = new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent event) {
                timer.stop();
            }

            @Override
            public void mouseExited(MouseEvent event) {
                if (tone.visibleMillis() > 0 && host != null && !contains(
                        SwingUtilities.convertPoint(event.getComponent(), event.getPoint(), DsToast.this))) {
                    timer.restart();
                }
            }
        };
        addMouseListener(pauseWhileHovered);
        text.addMouseListener(pauseWhileHovered);
        dismiss.addMouseListener(pauseWhileHovered);
    }

    /**
     * Shows a notice in the window that contains {@code owner}, or the active window when the owner
     * has none. Falls back to a message dialog when no window can host it, so the notice is never lost.
     * Must be called on the event dispatch thread.
     */
    public static DsToast show(Component owner, Tone tone, String message) {
        Tone resolved = tone == null ? Tone.INFO : tone;
        String body = message == null ? "" : message.strip();
        JRootPane root = rootPaneFor(owner);
        if (root == null) {
            if (!GraphicsEnvironment.isHeadless()) {
                JOptionPane.showMessageDialog(owner, body, "Feather Wand", resolved == Tone.ERROR
                        ? JOptionPane.ERROR_MESSAGE
                        : resolved == Tone.WARNING ? JOptionPane.WARNING_MESSAGE : JOptionPane.INFORMATION_MESSAGE);
            }
            return null;
        }
        Object previous = root.getClientProperty(CURRENT_KEY);
        if (previous instanceof DsToast toast) {
            toast.dismiss();
        }
        DsToast toast = new DsToast(resolved, body);
        toast.anchor = owner;
        toast.attach(root);
        return toast;
    }

    public static DsToast info(Component owner, String message) {
        return show(owner, Tone.INFO, message);
    }

    public static DsToast success(Component owner, String message) {
        return show(owner, Tone.SUCCESS, message);
    }

    public static DsToast warning(Component owner, String message) {
        return show(owner, Tone.WARNING, message);
    }

    public static DsToast error(Component owner, String message) {
        return show(owner, Tone.ERROR, message);
    }

    private static JRootPane rootPaneFor(Component owner) {
        JRootPane root = owner == null ? null : SwingUtilities.getRootPane(owner);
        if (root != null && root.isShowing()) {
            return root;
        }
        Window active = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
        if (active instanceof RootPaneContainer container && active.isShowing()) {
            return container.getRootPane();
        }
        return root;
    }

    private void attach(JRootPane root) {
        host = root.getLayeredPane();
        root.putClientProperty(CURRENT_KEY, this);
        host.add(this, JLayeredPane.POPUP_LAYER);
        hostListener = new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                place();
            }
        };
        host.addComponentListener(hostListener);
        place();
        if (tone.visibleMillis() > 0) {
            timer.start();
        }
        AccessibleContext context = getAccessibleContext();
        context.firePropertyChange(AccessibleContext.ACCESSIBLE_VISIBLE_DATA_PROPERTY, null, message);
    }

    private void place() {
        if (host == null) {
            return;
        }
        int margin = UiTokens.SPACE_4;
        // Sit over the surface that raised the notice (for example the chat panel), not the middle of the window.
        java.awt.Rectangle area = new java.awt.Rectangle(0, 0, host.getWidth(), host.getHeight());
        boolean anchored = false;
        if (anchor != null && anchor.isShowing() && SwingUtilities.isDescendingFrom(anchor, host.getParent())) {
            area = area.intersection(SwingUtilities.convertRectangle(
                    anchor.getParent(), anchor.getBounds(), host));
        }
        if (area.width < MIN_ANCHOR_WIDTH || area.height < 160) {
            area = new java.awt.Rectangle(0, 0, host.getWidth(), host.getHeight());
        } else if (area.width < host.getWidth() || area.height < host.getHeight()) {
            anchored = true;
        }
        int width = Math.max(1, Math.min(MAX_WIDTH, area.width - 2 * margin));
        java.awt.Insets insets = getInsets();
        int textWidth = Math.max(1, width - insets.left - insets.right
                - 8 - dismiss.getPreferredSize().width - 2 * UiTokens.SPACE_2);
        text.setSize(textWidth, Short.MAX_VALUE);
        int height = Math.max(text.getPreferredSize().height, dismiss.getPreferredSize().height)
                + insets.top + insets.bottom;
        // A panel keeps its input and actions along the bottom edge, so a notice anchored to one sits at its top.
        int y = anchored ? area.y + margin : Math.max(area.y, area.y + area.height - height - margin);
        y = Math.max(0, Math.min(y, host.getHeight() - height - margin));
        setBounds(area.x + (area.width - width) / 2, y, width, height);
        revalidate();
        repaint();
    }

    @Override
    public void updateUI() {
        super.updateUI();
        if (text != null) {
            // Zoom and theme changes arrive here; an explicitly set font is otherwise kept at its old size.
            text.setFont(UiTokens.body(UIManager.getFont("Label.font")));
            text.setForeground(ThemeColors.foreground());
            // The tree refresh reaches children after this panel, and the button's new width decides the wrap.
            dismiss.updateUI();
            place();
        }
    }

    /** Removes the notice. Safe to call more than once. */
    public void dismiss() {
        timer.stop();
        JLayeredPane current = host;
        if (current == null) {
            return;
        }
        host = null;
        current.removeComponentListener(hostListener);
        JRootPane root = SwingUtilities.getRootPane(current);
        if (root != null && root.getClientProperty(CURRENT_KEY) == this) {
            root.putClientProperty(CURRENT_KEY, null);
        }
        java.awt.Rectangle bounds = getBounds();
        current.remove(this);
        current.repaint(bounds);
    }

    public Tone tone() {
        return tone;
    }

    public String message() {
        return message;
    }

    public boolean isDismissed() {
        return host == null;
    }

    private Color toneColor() {
        return switch (tone) {
            case INFO -> ThemeColors.info();
            case SUCCESS -> ThemeColors.success();
            case WARNING -> ThemeColors.warning();
            case ERROR -> ThemeColors.error();
        };
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        UiElevation.POPUP.paintSurface((Graphics2D) graphics, getWidth(), getHeight(), UiTokens.RADIUS_MEDIUM);
    }

    @Override
    public AccessibleContext getAccessibleContext() {
        if (accessibleContext == null) {
            accessibleContext = new AccessibleJPanel() {
                @Override
                public AccessibleRole getAccessibleRole() {
                    return AccessibleRole.ALERT;
                }

                @Override
                public String getAccessibleName() {
                    String prefix = switch (tone) {
                        case INFO -> "Notice";
                        case SUCCESS -> "Done";
                        case WARNING -> "Warning";
                        case ERROR -> "Error";
                    };
                    return prefix + ": " + message;
                }
            };
        }
        return accessibleContext;
    }
}

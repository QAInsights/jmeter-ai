package org.qainsights.jmeter.ai.claudecode;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.FlowLayout;
import java.awt.GraphicsEnvironment;
import java.awt.GridLayout;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.function.Predicate;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.gui.FieldComboBox;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.gui.ds.DsPill;

import static org.junit.jupiter.api.Assertions.*;

class ClaudeCodePanelTest {

    @Test
    void cliDropdownUsesFieldComboBoxInsideDsFieldWithoutFlowLayoutCollapse() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        org.junit.jupiter.api.Assumptions.assumeFalse(
                hasAvailableCli(), "A configured CLI would start during panel construction");
        SwingUtilities.invokeAndWait(() -> {
            ClaudeCodePanel panel = new ClaudeCodePanel();
            try {
                AiCliAdapter cli = new ClaudeCodeCliAdapter();
                setField(panel, "availableClis", List.of(cli));
                setField(panel, "selectedCli", cli);
                Method createHeader = ClaudeCodePanel.class.getDeclaredMethod("createHeaderPanel");
                createHeader.setAccessible(true);
                createHeader.invoke(panel);
                Field comboField = ClaudeCodePanel.class.getDeclaredField("cliComboBox");
                comboField.setAccessible(true);
                JComboBox<?> combo = (JComboBox<?>) comboField.get(panel);

                assertTrue(combo instanceof FieldComboBox<?>
                        && combo.getParent() instanceof DsField);

                DsField field = (DsField) combo.getParent();
                JPanel identity = (JPanel) field.getParent();
                identity.setSize(identity.getPreferredSize());
                identity.doLayout();
                assertTrue(field.getWidth() >= combo.getPreferredSize().width);
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
        });
    }

    @Test
    void withoutACliThePanelOffersTheInstallGuideAndASecondLook() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                ClaudeCodePanel panel = new ClaudeCodePanel();
                setField(panel, "availableClis", List.of());
                Method rebuild = ClaudeCodePanel.class.getDeclaredMethod("rebuildBody");
                rebuild.setAccessible(true);
                rebuild.invoke(panel);
                assertEquals("Not found", find(panel, DsPill.class, pill -> true).getText());
                assertNotNull(find(panel, JButton.class, button -> "Install guide".equals(button.getText())));

                find(panel, JButton.class, button -> "Check again".equals(button.getText())).doClick(0);
                assertEquals("Checking", find(panel, DsPill.class, pill -> true).getText());
                panel.stopClaudeCode();
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    private static <T extends Component> T find(Container parent, Class<T> type, Predicate<T> wanted) {
        for (Component child : parent.getComponents()) {
            if (type.isInstance(child) && wanted.test(type.cast(child))) {
                return type.cast(child);
            }
            T nested = child instanceof Container container ? find(container, type, wanted) : null;
            if (nested != null) {
                return nested;
            }
        }
        return null;
    }

    @Test
    void stacksActionsAtNarrowWidthsAndReturnsThemToTheHeaderRowWhenWidened() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JPanel identity = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
            identity.add(new JComboBox<>(new String[]{"Claude Code"}));
            JLabel status = new JLabel("● Running");
            status.setFont(status.getFont().deriveFont(24f));
            identity.add(status);
            JPanel actions = new JPanel(new GridLayout(1, 0, 4, 0));
            JButton reload = new JButton("Reload");
            actions.add(reload);
            actions.add(new JButton("Context"));
            actions.add(new JButton("Restart"));
            actions.add(new JButton("Stop"));
            JPanel header = ClaudeCodePanel.layoutHeader(identity, actions);
            int wideWidth = header.getPreferredSize().width;
            JPanel terminal = new JPanel(new BorderLayout());
            terminal.add(header, BorderLayout.NORTH);

            layout(terminal, header, identity, actions, wideWidth);
            int wideHeight = header.getHeight();
            assertTrue(identity.getX() + identity.getWidth() <= actions.getX());

            layout(terminal, header, identity, actions, wideWidth - 1);
            assertTrue(header.getHeight() > wideHeight);
            assertTrue(identity.getY() + identity.getHeight() <= actions.getY());
            assertTrue(identity.contains(status.getX(), status.getY()));
            assertTrue(actions.contains(reload.getX() + reload.getWidth() - 1, reload.getY()));

            layout(terminal, header, identity, actions, wideWidth);
            assertEquals(wideHeight, header.getHeight());
            assertTrue(identity.getX() + identity.getWidth() <= actions.getX());
        });
    }

    private static void layout(JPanel terminal, JPanel header, JPanel identity, JPanel actions, int width) {
        terminal.setSize(width, 400);
        terminal.doLayout();
        header.doLayout();
        identity.doLayout();
        actions.doLayout();
    }

    private static boolean hasAvailableCli() {
        return List.of(
                new ClaudeCodeCliAdapter(),
                new OpenAiCodexCliAdapter(),
                new OpenCodeCliAdapter(),
                new CopilotCliAdapter(),
                new AntigravityCliAdapter(),
                new GrokCliAdapter())
                .stream()
                .anyMatch(adapter -> adapter.isEnabled() && adapter.detect());
    }

    private static void setField(ClaudeCodePanel panel, String fieldName, Object value)
            throws ReflectiveOperationException {
        Field field = ClaudeCodePanel.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(panel, value);
    }
}

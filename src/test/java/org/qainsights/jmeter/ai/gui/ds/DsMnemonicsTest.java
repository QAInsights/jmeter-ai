package org.qainsights.jmeter.ai.gui.ds;

import java.awt.GraphicsEnvironment;
import java.awt.event.KeyEvent;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class DsMnemonicsTest {

    private boolean originalEnabled;

    @BeforeEach
    void enableMnemonics() {
        originalEnabled = DsMnemonics.enabled;
        DsMnemonics.enabled = true;
    }

    @AfterEach
    void restoreMnemonics() {
        DsMnemonics.enabled = originalEnabled;
    }

    @Test
    void assignsWordInitialsAndFallsBackToUnusedLetters() {
        assertPair("Clear queue", "Keep", 'C', 'K');
        assertPair("Cancel", "Close", 'C', 'L');
        assertPair("Export chat as Markdown…", "Export chat as HTML…", 'E', 'H');
    }

    @Test
    void preservesExistingMnemonicAndDoesNotReuseItsLetter() {
        JButton existing = new JButton("Keep");
        existing.setMnemonic(KeyEvent.VK_K);
        JButton unassigned = new JButton("Keep");

        DsMnemonics.assign(List.of(existing, unassigned));

        assertEquals(KeyEvent.VK_K, existing.getMnemonic());
        assertEquals(KeyEvent.VK_E, unassigned.getMnemonic());
    }

    @Test
    void leavesRowActionsThatOptOutWithoutALetter() {
        JPanel root = new JPanel();
        JButton add = new JButton("Add");
        JButton edit = new JButton("Edit");
        edit.putClientProperty(DsMnemonics.SKIP, Boolean.TRUE);
        root.add(add);
        root.add(edit);

        DsMnemonics.install(root);

        assertEquals(KeyEvent.VK_A, add.getMnemonic());
        assertEquals(0, edit.getMnemonic());
    }

    @Test
    void skipsIconOnlyBlankAndHtmlButtons() {
        JButton iconOnly = new JButton();
        JButton blank = new JButton("  \t");
        JButton html = new JButton("<HTML><b>Save</b></HTML>");

        DsMnemonics.assign(List.of(iconOnly, blank, html));

        assertEquals(0, iconOnly.getMnemonic());
        assertEquals(0, blank.getMnemonic());
        assertEquals(0, html.getMnemonic());
    }

    @Test
    void displayedMnemonicIndexPointsToTheChosenWordInitial() {
        JButton first = new JButton("Export chat as Markdown…");
        first.setMnemonic(KeyEvent.VK_E);
        JButton html = new JButton("Export chat as HTML…");

        DsMnemonics.assign(List.of(first, html));

        assertEquals(KeyEvent.VK_H, html.getMnemonic());
        assertEquals(html.getText().indexOf('H'), html.getDisplayedMnemonicIndex());
    }

    @Test
    void disabledAssignmentLeavesButtonsUnchanged() {
        DsMnemonics.enabled = false;
        JButton button = new JButton("Save");
        JPanel root = new JPanel();
        JButton rootButton = new JButton("Open");
        root.add(rootButton);
        JPopupMenu menu = new JPopupMenu();
        JMenuItem item = new JMenuItem("Exit");
        menu.add(item);

        DsMnemonics.assign(List.of(button));
        DsMnemonics.install(root);
        DsMnemonics.installMenu(menu);

        assertEquals(0, button.getMnemonic());
        assertEquals(0, rootButton.getMnemonic());
        assertEquals(0, item.getMnemonic());
    }

    @Test
    void submenuItemsUseTheirOwnMnemonicScope() {
        JPopupMenu menu = new JPopupMenu();
        JMenu tools = new JMenu("Tools");
        JMenuItem test = new JMenuItem("Test");
        tools.add(test);
        menu.add(tools);

        DsMnemonics.installMenu(menu);

        assertEquals(KeyEvent.VK_T, tools.getMnemonic());
        assertEquals(KeyEvent.VK_T, test.getMnemonic());
    }

    @Test
    void installIgnoresMenuItemsAndIncludesInvisibleButtons() {
        JPanel root = new JPanel();
        JButton invisible = new JButton("Open file");
        invisible.setVisible(false);
        JMenuItem menuItem = new JMenuItem("Other item");
        root.add(invisible);
        root.add(menuItem);

        DsMnemonics.install(root);

        assertEquals(KeyEvent.VK_O, invisible.getMnemonic());
        assertEquals(0, menuItem.getMnemonic());
    }

    @Test
    void styleMenuAssignsItemMnemonics() {
        JPopupMenu menu = new JPopupMenu();
        JMenuItem copy = new JMenuItem("Copy");
        menu.add(copy);

        assertSame(menu, DsPopup.styleMenu(menu));

        assertEquals(KeyEvent.VK_C, copy.getMnemonic());
    }

    @Test
    void dialogAssignsDistinctButtonMnemonicsWhenShown() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Requires a display for JDialog");
        SwingUtilities.invokeAndWait(() -> {
            DsDialog dialog = new DsDialog(null, "Mnemonics", null, null, false, false);
            DsButton apply = new DsButton("Apply changes", DsButton.Kind.PRIMARY);
            DsButton cancel = new DsButton("Cancel", DsButton.Kind.OUTLINED);
            JPanel body = new JPanel();
            body.add(apply);
            body.add(cancel);
            dialog.bodyPanel().add(body);
            try {
                dialog.pack();
                dialog.setVisible(true);

                assertNotEquals(0, apply.getMnemonic());
                assertNotEquals(0, cancel.getMnemonic());
                assertNotEquals(apply.getMnemonic(), cancel.getMnemonic());
            } finally {
                dialog.dispose();
            }
        });
    }

    private static void assertPair(String firstText, String secondText, char first, char second) {
        JButton firstButton = new JButton(firstText);
        JButton secondButton = new JButton(secondText);

        DsMnemonics.assign(List.of(firstButton, secondButton));

        assertEquals(first, Character.toUpperCase((char) firstButton.getMnemonic()));
        assertEquals(second, Character.toUpperCase((char) secondButton.getMnemonic()));
    }
}

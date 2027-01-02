package org.qainsights.jmeter.ai.gui.ds;

import java.awt.Component;
import java.awt.Container;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.swing.AbstractButton;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;

/** Assigns unique Alt-key mnemonics within a dialog or popup menu. */
public final class DsMnemonics {

    static boolean enabled = !isMac(System.getProperty("os.name", ""));

    private DsMnemonics() {
    }

    /** Client property for buttons that repeat on every row of a list, where a letter for some would only confuse. */
    public static final String SKIP = "FeatherWand.mnemonic.skip";

    public static void install(Container root) {
        if (!enabled || root == null) {
            return;
        }
        List<AbstractButton> buttons = new ArrayList<>();
        collectButtons(root, buttons);
        assign(buttons);
    }

    public static void installMenu(JPopupMenu menu) {
        if (!enabled || menu == null) {
            return;
        }
        List<JMenuItem> items = new ArrayList<>();
        for (Component component : menu.getComponents()) {
            if (component instanceof JMenuItem item) {
                items.add(item);
            }
        }
        assign(items);
        for (JMenuItem item : items) {
            if (item instanceof JMenu submenu) {
                installMenu(submenu.getPopupMenu());
            }
        }
    }

    static void assign(List<? extends AbstractButton> buttons) {
        if (!enabled || buttons == null || buttons.isEmpty()) {
            return;
        }
        Set<Character> used = new HashSet<>();
        for (AbstractButton button : buttons) {
            if (button != null) {
                Character mnemonic = mnemonicCharacter(button.getMnemonic());
                if (mnemonic != null) {
                    used.add(mnemonic);
                }
            }
        }

        for (AbstractButton button : buttons) {
            if (button == null || button.getMnemonic() != 0) {
                continue;
            }
            String text = button.getText();
            if (text == null || text.isBlank() || text.regionMatches(true, 0, "<html>", 0, 6)) {
                continue;
            }
            for (Candidate candidate : candidates(text)) {
                if (used.add(Character.toUpperCase(candidate.character()))) {
                    button.setMnemonic(KeyEvent.getExtendedKeyCodeForChar(candidate.character()));
                    button.setDisplayedMnemonicIndex(candidate.index());
                    break;
                }
            }
        }
    }

    private static void collectButtons(Component component, List<AbstractButton> buttons) {
        if (component instanceof AbstractButton button && !(button instanceof JMenuItem)
                && !Boolean.TRUE.equals(button.getClientProperty(SKIP))) {
            buttons.add(button);
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                collectButtons(child, buttons);
            }
        }
    }

    private static List<Candidate> candidates(String text) {
        List<Candidate> uppercaseInitials = new ArrayList<>();
        List<Candidate> otherInitials = new ArrayList<>();
        List<Candidate> remaining = new ArrayList<>();

        int index = 0;
        while (index < text.length()) {
            while (index < text.length() && isWordSeparator(text.charAt(index))) {
                index++;
            }
            if (index == text.length()) {
                break;
            }
            int wordStart = index;
            while (index < text.length() && !isWordSeparator(text.charAt(index))) {
                index++;
            }
            char initial = text.charAt(wordStart);
            if (isAsciiLetterOrDigit(initial)) {
                Candidate candidate = new Candidate(initial, wordStart);
                if (isUppercaseLetterOrDigit(initial)) {
                    uppercaseInitials.add(candidate);
                } else {
                    otherInitials.add(candidate);
                }
            }
        }
        for (int i = 0; i < text.length(); i++) {
            char character = text.charAt(i);
            if (isAsciiLetterOrDigit(character)) {
                remaining.add(new Candidate(character, i));
            }
        }

        List<Candidate> result = new ArrayList<>(
                uppercaseInitials.size() + otherInitials.size() + remaining.size());
        result.addAll(uppercaseInitials);
        result.addAll(otherInitials);
        result.addAll(remaining);
        return result;
    }

    private static boolean isWordSeparator(char character) {
        if (Character.isWhitespace(character) || Character.isSpaceChar(character)) {
            return true;
        }
        return switch (Character.getType(character)) {
            case Character.CONNECTOR_PUNCTUATION,
                    Character.DASH_PUNCTUATION,
                    Character.START_PUNCTUATION,
                    Character.END_PUNCTUATION,
                    Character.INITIAL_QUOTE_PUNCTUATION,
                    Character.FINAL_QUOTE_PUNCTUATION,
                    Character.OTHER_PUNCTUATION -> true;
            default -> false;
        };
    }

    private static boolean isAsciiLetterOrDigit(char character) {
        return character >= 'A' && character <= 'Z'
                || character >= 'a' && character <= 'z'
                || character >= '0' && character <= '9';
    }

    private static boolean isUppercaseLetterOrDigit(char character) {
        return character >= 'A' && character <= 'Z'
                || character >= '0' && character <= '9';
    }

    private static Character mnemonicCharacter(int mnemonic) {
        if (mnemonic >= KeyEvent.VK_A && mnemonic <= KeyEvent.VK_Z) {
            return (char) mnemonic;
        }
        if (mnemonic >= KeyEvent.VK_0 && mnemonic <= KeyEvent.VK_9) {
            return (char) mnemonic;
        }
        return null;
    }

    private static boolean isMac(String operatingSystem) {
        return operatingSystem.toLowerCase(Locale.ROOT).contains("mac");
    }

    private record Candidate(char character, int index) {
    }
}

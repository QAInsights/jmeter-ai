package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.HierarchyEvent;
import java.awt.event.KeyEvent;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsCard;
import org.qainsights.jmeter.ai.gui.ds.DsConfirm;
import org.qainsights.jmeter.ai.gui.ds.DsDescription;
import org.qainsights.jmeter.ai.gui.ds.DsMnemonics;
import org.qainsights.jmeter.ai.gui.ds.DsPill;
import org.qainsights.jmeter.ai.gui.ds.DsToast;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.pet.CustomPets;
import org.qainsights.jmeter.ai.pet.CustomPets.CustomPet;
import org.qainsights.jmeter.ai.pet.PetBootstrap;
import org.qainsights.jmeter.ai.pet.PetConfig;

/** The list of the user's own pets in Settings: create one on the web, add, edit and remove. */
final class CustomPetsPanel extends JPanel {

    static final String CREATE_LINK = "https://robots.dosa.dev/";

    private final Component dialog;
    private final Path propertiesPath;
    private final Runnable onChange;
    private final Predicate<CustomPet> confirmRemove;
    private final DsDescription count = new DsDescription("");
    private final DsButton create = new DsButton("Create a pet", DsButton.Kind.OUTLINED).compact();
    private final DsButton add = new DsButton("Add pet", DsButton.Kind.OUTLINED).compact();
    private final JPanel list = new JPanel();
    /** The last look at each file, by path, so a row that is built again shows its picture at once. */
    private final Map<String, PetPicture> pictures = new HashMap<>();
    private SwingWorker<Void, Map.Entry<String, PetPicture>> check;

    /** {@code onChange} runs after a pet was added, edited or removed. */
    CustomPetsPanel(Component dialog, Path propertiesPath, Runnable onChange) {
        this(dialog, propertiesPath, onChange, pet -> DsConfirm.ask(dialog, "Remove pet",
                "Remove " + pet.name() + " from your custom pets? The PNG file stays on your computer.",
                "Remove", "Cancel", true));
    }

    CustomPetsPanel(Component dialog, Path propertiesPath, Runnable onChange, Predicate<CustomPet> confirmRemove) {
        super(new BorderLayout(0, UiTokens.SPACE_2));
        this.dialog = dialog;
        this.propertiesPath = propertiesPath;
        this.onChange = onChange;
        this.confirmRemove = confirmRemove;
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_2, 0, 0, 0));

        create.setIcon(new ZoomIcon(ActionIcons.externalLink(UiTokens.SPACE_3)));
        create.setHorizontalTextPosition(SwingConstants.LEADING);
        create.setIconTextGap(UiTokens.SPACE_2);
        create.setToolTipText(CREATE_LINK);
        create.getAccessibleContext().setAccessibleName("Create a pet (opens in your browser)");
        create.addActionListener(event -> AiChatPanel.openLink(dialog, CREATE_LINK, "create a pet"));
        add.addActionListener(event -> addPet());
        pressWithEnter(create);
        pressWithEnter(add);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        buttons.setOpaque(false);
        buttons.add(create);
        buttons.add(Box.createHorizontalStrut(UiTokens.SPACE_2));
        buttons.add(add);
        JPanel countSlot = new JPanel(new BorderLayout());
        countSlot.setOpaque(false);
        countSlot.add(count, BorderLayout.SOUTH);
        JPanel heading = new JPanel(new BorderLayout(UiTokens.SPACE_3, 0));
        heading.setOpaque(false);
        heading.add(countSlot, BorderLayout.CENTER);
        heading.add(buttons, BorderLayout.EAST);
        add(heading, BorderLayout.NORTH);

        list.setOpaque(false);
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        add(list, BorderLayout.CENTER);
        refresh();
        addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing()) {
                checkFiles();
            }
        });
    }

    /** Reads the files in the background and shows a picture, or what is wrong, on each row. */
    void checkFiles() {
        if (check != null) {
            check.cancel(false);
        }
        List<String> paths = CustomPets.load().stream().map(CustomPet::path).toList();
        pictures.keySet().retainAll(paths);
        check = new SwingWorker<>() {
            @Override protected Void doInBackground() {
                for (String path : paths) {
                    if (isCancelled()) {
                        break;
                    }
                    publish(Map.entry(path, PetPicture.load(path)));
                }
                return null;
            }

            @Override protected void process(List<Map.Entry<String, PetPicture>> checked) {
                if (isCancelled()) {
                    return;
                }
                for (Map.Entry<String, PetPicture> entry : checked) {
                    pictures.put(entry.getKey(), entry.getValue());
                    for (Component row : list.getComponents()) {
                        if (row instanceof PetRow petRow && petRow.pet.path().equals(entry.getKey())) {
                            petRow.show(entry.getValue());
                        }
                    }
                }
            }
        };
        check.execute();
    }

    private void addPet() {
        String id = CustomPets.freeId(CustomPets.load());
        if (id != null) {
            open(CustomPetDialog.forNew(window(), propertiesPath, id));
        }
    }

    private void open(CustomPetDialog editor) {
        editor.setVisible(true);
        CustomPet saved = editor.saved();
        if (saved != null) {
            changed(saved.id());
            if (PetConfig.fromJMeterProperties().getPetName().equals(saved.id())
                    && !PetConfig.fromJMeterProperties().isEnabled()) {
                DsToast.info(dialog, saved.name() + " is saved. Turn on JMeter pet to see it.");
            }
        }
    }

    private void removePet(CustomPet pet) {
        if (!confirmRemove.test(pet)) {
            return;
        }
        int index = CustomPets.load().indexOf(pet);
        LinkedHashMap<String, String> values = new LinkedHashMap<>();
        values.put(CustomPets.pathKey(pet.id()), "");
        values.put(CustomPets.nameKey(pet.id()), "");
        if (PetConfig.fromJMeterProperties().getPetName().equals(pet.id())) {
            values.put(PetSettings.NAME_KEY, PetConfig.DEFAULT_PET);
        }
        if (SettingsControls.save(dialog, propertiesPath, values)) {
            PetBootstrap.applyConfig();
            List<CustomPet> left = CustomPets.load();
            changed(left.isEmpty() ? null : left.get(Math.min(index, left.size() - 1)).id());
        }
    }

    /** Shows the saved pets again and moves focus to the pet {@code focusId}, or to Add pet when null. */
    private void changed(String focusId) {
        refresh();
        onChange.run();
        Component target = add;
        for (Component row : list.getComponents()) {
            if (row instanceof PetRow petRow && petRow.pet.id().equals(focusId)) {
                target = petRow.edit;
            }
        }
        target.requestFocusInWindow();
    }

    private void refresh() {
        List<CustomPet> pets = CustomPets.load();
        boolean full = pets.size() == CustomPets.LIMIT;
        count.setText(pets.isEmpty() ? "" : pets.size() + " of " + CustomPets.LIMIT + "."
                + (full ? " Remove one to add another." : ""));
        add.setEnabled(!full);
        list.removeAll();
        if (pets.isEmpty()) {
            list.add(emptyState());
        }
        for (int index = 0; index < pets.size(); index++) {
            list.add(new PetRow(pets.get(index), index > 0));
        }
        list.revalidate();
        list.repaint();
        SettingsDialog.queueContentReflow(this);
        if (isShowing()) {
            checkFiles();
        }
    }

    private static JComponent emptyState() {
        DsCard card = new DsCard(DsCard.Variant.SUBTLE);
        card.body().add(new Caption("No custom pets yet", false), BorderLayout.NORTH);
        card.body().add(new DsDescription("Create one on the site and use Download for Feather Wand, "
                + "then add the PNG here. You can save up to " + CustomPets.LIMIT + "."), BorderLayout.CENTER);
        return card;
    }

    private Window window() {
        return dialog instanceof Window window ? window
                : dialog == null ? null : SwingUtilities.getWindowAncestor(dialog);
    }

    /** Presses {@code button} with Enter as well, in look and feels that keep Enter for a default button. */
    private static void pressWithEnter(DsButton button) {
        button.getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0, false), "pressed");
        button.getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0, true), "released");
    }

    /** One line of text that is cut with an ellipsis and never read as HTML. */
    private static final class Caption extends JLabel {
        private final boolean secondary;

        Caption(String text, boolean secondary) {
            this.secondary = secondary;
            putClientProperty("html.disable", Boolean.TRUE);
            setText(text);
            style();
        }

        @Override public void updateUI() {
            super.updateUI();
            style();
        }

        private void style() {
            setFont(secondary ? UiTokens.caption(UIManager.getFont("Label.font"))
                    : UiTokens.label(UIManager.getFont("Label.font")));
            setForeground(secondary ? ThemeColors.secondaryText() : ThemeColors.foreground());
        }
    }

    private final class PetRow extends JPanel {
        final CustomPet pet;
        final DsButton edit = new DsButton("Edit", DsButton.Kind.OUTLINED).compact();
        final DsButton remove = new DsButton("Remove", DsButton.Kind.OUTLINED).compact();
        private final PetPicture.Tile tile = new PetPicture.Tile(UiTokens.ICON_BUTTON_SIZE);
        private final DsPill problem = new DsPill("", DsPill.Tone.WARNING);
        private final boolean divided;

        PetRow(CustomPet pet, boolean divided) {
            super(new BorderLayout(UiTokens.SPACE_3, 0));
            this.pet = pet;
            this.divided = divided;
            setOpaque(false);
            setAlignmentX(Component.LEFT_ALIGNMENT);
            updateDivider();
            getAccessibleContext().setAccessibleName(pet.name());

            Caption file = new Caption(shortPath(pet.path()), true);
            file.setToolTipText(pet.path());
            JPanel words = new JPanel(new BorderLayout(0, UiTokens.SPACE_1));
            words.setOpaque(false);
            words.add(new Caption(pet.name(), false), BorderLayout.NORTH);
            words.add(file, BorderLayout.CENTER);
            add(tile, BorderLayout.WEST);
            add(words, BorderLayout.CENTER);

            edit.getAccessibleContext().setAccessibleName("Edit " + pet.name());
            edit.addActionListener(event -> open(CustomPetDialog.forEdit(window(), propertiesPath, pet)));
            remove.getAccessibleContext().setAccessibleName("Remove " + pet.name());
            remove.addActionListener(event -> removePet(pet));
            edit.putClientProperty(DsMnemonics.SKIP, Boolean.TRUE);
            remove.putClientProperty(DsMnemonics.SKIP, Boolean.TRUE);
            pressWithEnter(edit);
            pressWithEnter(remove);
            JPanel buttons = new JPanel();
            buttons.setOpaque(false);
            buttons.setLayout(new BoxLayout(buttons, BoxLayout.X_AXIS));
            problem.setAlignmentY(CENTER_ALIGNMENT);
            edit.setAlignmentY(CENTER_ALIGNMENT);
            remove.setAlignmentY(CENTER_ALIGNMENT);
            buttons.add(problem);
            buttons.add(Box.createHorizontalStrut(UiTokens.SPACE_2));
            buttons.add(edit);
            buttons.add(Box.createHorizontalStrut(UiTokens.SPACE_2));
            buttons.add(remove);
            add(buttons, BorderLayout.EAST);
            show(pictures.get(pet.path()));
        }

        /** {@code picture} is null until the file was read once. */
        private void show(PetPicture picture) {
            tile.show(picture);
            String reason = picture == null ? null : picture.reason();
            problem.setText(reason == null ? "" : picture.problem());
            problem.setToolTipText(reason);
            problem.setVisible(reason != null);
            getAccessibleContext().setAccessibleDescription(reason == null ? pet.path() : reason);
            // Focus lands on the buttons, so Edit, which fixes it, says what is wrong.
            edit.getAccessibleContext().setAccessibleDescription(reason);
            revalidate();
            repaint();
        }

        @Override public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }

        @Override public void updateUI() {
            super.updateUI();
            updateDivider();
        }

        private void updateDivider() {
            setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(divided ? 1 : 0, 0, 0, 0, ThemeColors.separator()),
                    BorderFactory.createEmptyBorder(UiTokens.SPACE_2, 0, UiTokens.SPACE_2, 0)));
        }
    }

    /** The folder and file, the part that tells two atlases apart. The tooltip has the whole path. */
    static String shortPath(String path) {
        try {
            Path file = Path.of(path);
            int names = file.getNameCount();
            return names <= 2 ? path : file.subpath(names - 2, names).toString();
        } catch (InvalidPathException e) {
            return path;
        }
    }
}

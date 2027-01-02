package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Window;
import java.io.File;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.ExecutionException;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsDescription;
import org.qainsights.jmeter.ai.gui.ds.DsDialog;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.pet.CustomPets;
import org.qainsights.jmeter.ai.pet.CustomPets.CustomPet;
import org.qainsights.jmeter.ai.pet.PetBootstrap;
import org.qainsights.jmeter.ai.pet.PetConfig;
import org.qainsights.jmeter.ai.pet.PetSpriteSheet;

/**
 * Adds or edits one custom pet. Nothing is saved until the file and the name are both fine; a
 * problem is shown under the fields and the dialog stays open.
 */
final class CustomPetDialog extends DsDialog {

    private static final int FILE_COLUMNS = 30;
    private static final int PREVIEW_SIZE = 96;
    /** Long enough to skip the paths in between while someone types one. */
    private static final int PREVIEW_DELAY_MILLIS = 250;

    private final Path propertiesPath;
    private final String id;
    /** The pet being edited, or null when adding one. */
    private final CustomPet edited;
    private final PlaceholderTextField file = new PlaceholderTextField();
    private final PlaceholderTextField name = new PlaceholderTextField();
    private final DsField fileField;
    private final DsField nameField = new DsField(name);
    private final DsDescription error = new DsDescription("");
    private final PetPicture.Tile preview = new PetPicture.Tile(PREVIEW_SIZE);
    private final Timer previewDelay = new Timer(PREVIEW_DELAY_MILLIS, event -> loadPreview());
    private CustomPet saved;

    static CustomPetDialog forNew(Window owner, Path propertiesPath, String id) {
        return new CustomPetDialog(owner, propertiesPath, id, null);
    }

    static CustomPetDialog forEdit(Window owner, Path propertiesPath, CustomPet pet) {
        return new CustomPetDialog(owner, propertiesPath, pet.id(), pet);
    }

    private CustomPetDialog(Window owner, Path propertiesPath, String id, CustomPet edited) {
        super(owner, edited == null ? "Add pet" : "Edit pet",
                "Use a transparent PNG sprite atlas.", null, true, true);
        this.propertiesPath = propertiesPath;
        this.id = id;
        this.edited = edited;

        file.setColumns(FILE_COLUMNS);
        file.setPlaceholder("/path/to/spritesheet.png");
        DsButton choose = new DsButton("Choose...", DsButton.Kind.OUTLINED).compact();
        choose.getAccessibleContext().setAccessibleName("Choose the PNG file");
        choose.addActionListener(event -> chooseFile());
        fileField = new DsField(file, choose);
        if (edited != null) {
            file.setText(edited.path());
            file.setCaretPosition(0);
            name.setText(edited.named() ? edited.name() : "");
        }

        JPanel form = new JPanel();
        form.setOpaque(false);
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
        form.add(labeled("PNG file", file, fileField));
        form.add(Box.createVerticalStrut(UiTokens.SPACE_3));
        form.add(labeled("Name (" + CustomPets.MAX_NAME_LENGTH + " characters max)", name, nameField));
        form.add(Box.createVerticalStrut(UiTokens.SPACE_2));
        error.setAlignmentX(Component.LEFT_ALIGNMENT);
        form.add(error);

        DsButton cancel = new DsButton("Cancel", DsButton.Kind.OUTLINED);
        cancel.addActionListener(event -> dispose());
        // Enter saves from the fields, but a focused button does its own job.
        CustomPetsPanel.pressWithEnter(cancel);
        CustomPetsPanel.pressWithEnter(choose);
        DsButton save = new DsButton("Save", DsButton.Kind.PRIMARY);
        save.addActionListener(event -> save());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_2, 0));
        buttons.setOpaque(false);
        buttons.add(cancel);
        buttons.add(save);

        JPanel content = new JPanel(new BorderLayout(0, UiTokens.SPACE_3));
        content.setOpaque(false);
        content.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_4));
        JPanel previewSlot = new JPanel(new BorderLayout());
        previewSlot.setOpaque(false);
        previewSlot.add(preview, BorderLayout.NORTH);
        JPanel top = new JPanel(new BorderLayout(UiTokens.SPACE_4, 0));
        top.setOpaque(false);
        top.add(previewSlot, BorderLayout.WEST);
        top.add(form, BorderLayout.CENTER);
        content.add(top, BorderLayout.NORTH);
        content.add(buttons, BorderLayout.SOUTH);
        bodyPanel().add(content, BorderLayout.CENTER);

        previewDelay.setRepeats(false);
        suggestName();
        loadPreview();
        onChange(file, () -> {
            clearError();
            suggestName();
            previewDelay.restart();
        });
        onChange(name, this::clearError);
        getRootPane().setDefaultButton(save);
        pack();
        setMinimumSize(getSize());
        setLocationRelativeTo(owner);
    }

    /** The pet as saved, or null while the dialog is open and after Cancel. */
    CustomPet saved() {
        return saved;
    }

    PlaceholderTextField fileInput() {
        return file;
    }

    PlaceholderTextField nameInput() {
        return name;
    }

    String errorText() {
        return error.getText();
    }

    private void chooseFile() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileFilter(new FileNameExtensionFilter("PNG images", "png"));
        String current = file.getText().trim();
        if (!current.isEmpty()) {
            chooser.setSelectedFile(new File(current));
        }
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            file.setText(chooser.getSelectedFile().getAbsolutePath());
            name.requestFocusInWindow();
        }
    }

    /** Shows the pet in the file, or an empty square while there is none to show. */
    private void loadPreview() {
        String path = file.getText().trim();
        if (path.isEmpty()) {
            preview.show(null);
            return;
        }
        new SwingWorker<PetPicture, Void>() {
            @Override protected PetPicture doInBackground() {
                return PetPicture.load(path);
            }

            @Override protected void done() {
                // A later path has its own preview on the way.
                if (path.equals(file.getText().trim())) {
                    try {
                        preview.show(get());
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } catch (ExecutionException e) {
                        preview.show(null);
                    }
                }
            }
        }.execute();
    }

    @Override public void dispose() {
        previewDelay.stop();
        super.dispose();
    }

    PetPicture.Tile preview() {
        return preview;
    }

    /** Shows the name the pet gets when the field is left blank. */
    private void suggestName() {
        String path = file.getText().trim();
        name.setPlaceholder(path.isEmpty() ? "" : CustomPets.suggestedName(path, id, CustomPets.load()));
    }

    void save() {
        List<CustomPet> pets = CustomPets.load();
        String path = file.getText().trim();
        if (path.isEmpty()) {
            fail(fileField, file, "Choose a PNG file first.");
            return;
        }
        for (CustomPet pet : pets) {
            if (!pet.id().equals(id) && sameFile(pet.path(), path)) {
                fail(fileField, file, pet.name() + " already uses this file.");
                return;
            }
        }
        PetSpriteSheet sheet;
        try {
            sheet = PetSpriteSheet.loadCustom(path);
        } catch (IOException e) {
            fail(fileField, file, e.getMessage());
            return;
        } catch (RuntimeException e) {
            fail(fileField, file, "Pet atlas could not be validated.");
            return;
        }
        String problem = CustomPets.nameError(name.getText(), id, pets);
        if (problem != null) {
            fail(nameField, name, problem);
            return;
        }
        String chosen = name.getText().trim();
        String petName = chosen.isEmpty() ? CustomPets.suggestedName(path, id, pets) : chosen;

        boolean active = PetConfig.fromJMeterProperties().getPetName().equals(id);
        LinkedHashMap<String, String> values = new LinkedHashMap<>();
        values.put(CustomPets.pathKey(id), path);
        values.put(CustomPets.nameKey(id), petName);
        if (edited == null) {
            values.put(PetSettings.NAME_KEY, id);
        }
        if (!SettingsControls.save(this, propertiesPath, values)) {
            return;
        }
        saved = new CustomPet(id, petName, true, path);
        if (edited == null) {
            PetBootstrap.applyConfig(sheet);
        } else if (active && !(edited.path().equals(path) && !edited.name().equals(petName))) {
            // Only a new name leaves the artwork alone; saving without changes reloads an edited file.
            PetBootstrap.reloadConfig(sheet);
        }
        dispose();
    }

    private static boolean sameFile(String left, String right) {
        try {
            return Path.of(left).normalize().equals(Path.of(right).normalize());
        } catch (InvalidPathException e) {
            return left.equals(right);
        }
    }

    private void fail(DsField field, JComponent input, String message) {
        error.setForeground(ThemeColors.error());
        error.setText(message);
        field.setInvalid(true);
        input.getAccessibleContext().setAccessibleDescription(message);
        input.requestFocusInWindow();
        // The message can wrap, so make room for it instead of cutting it off.
        validate();
        int needed = getPreferredSize().height;
        if (needed > getHeight()) {
            setSize(getWidth(), needed);
            validate();
        }
    }

    private void clearError() {
        error.setText("");
        fileField.setInvalid(false);
        nameField.setInvalid(false);
        file.getAccessibleContext().setAccessibleDescription(null);
        name.getAccessibleContext().setAccessibleDescription(null);
    }

    private static JComponent labeled(String text, JComponent input, JComponent field) {
        JLabel label = new JLabel(text) {
            @Override public void updateUI() {
                super.updateUI();
                setFont(UiTokens.label(UIManager.getFont("Label.font")));
                setForeground(ThemeColors.foreground());
            }
        };
        label.setLabelFor(input);
        JPanel group = new JPanel(new BorderLayout(0, UiTokens.SPACE_1));
        group.setOpaque(false);
        group.setAlignmentX(Component.LEFT_ALIGNMENT);
        group.add(label, BorderLayout.NORTH);
        group.add(field, BorderLayout.CENTER);
        return group;
    }

    private static void onChange(PlaceholderTextField field, Runnable action) {
        field.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) {
                action.run();
            }

            @Override public void removeUpdate(DocumentEvent event) {
                action.run();
            }

            @Override public void changedUpdate(DocumentEvent event) {
                action.run();
            }
        });
    }
}

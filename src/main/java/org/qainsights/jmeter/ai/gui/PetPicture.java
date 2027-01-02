package org.qainsights.jmeter.ai.gui;

import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import javax.swing.JComponent;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.pet.PetSpriteSheet;

/**
 * What a custom pet's file holds: a small picture of the pet, or a {@code problem} of two or three
 * words with the {@code reason} behind it. Reading an atlas takes a moment, so {@link #load} belongs
 * on a background thread.
 */
record PetPicture(BufferedImage image, String problem, String reason) {

    static final String MISSING = "File missing";
    static final String UNUSABLE = "Can't use file";

    /** Sharp at twice the largest tile; a whole atlas would keep more than 10 MB for a thumbnail. */
    private static final int MAX_SIZE = 192;

    static PetPicture load(String path) {
        try {
            if (!Files.isRegularFile(Path.of(path))) {
                return new PetPicture(null, MISSING, "Pet atlas file does not exist: " + path);
            }
            return new PetPicture(PetSpriteSheet.loadCustom(path).idlePicture(MAX_SIZE), null, null);
        } catch (InvalidPathException e) {
            return new PetPicture(null, UNUSABLE, "Pet atlas path is invalid.");
        } catch (IOException e) {
            return new PetPicture(null, UNUSABLE, e.getMessage());
        } catch (RuntimeException e) {
            return new PetPicture(null, UNUSABLE, "Pet atlas could not be validated.");
        }
    }

    /** A square that shows the pet, and stays empty until there is a picture. */
    static final class Tile extends JComponent {
        private final int size;
        private BufferedImage image;

        /** {@code size} is in pixels at 100% zoom. */
        Tile(int size) {
            this.size = size;
        }

        void show(PetPicture picture) {
            image = picture == null ? null : picture.image();
            repaint();
        }

        BufferedImage image() {
            return image;
        }

        @Override public Dimension getPreferredSize() {
            int side = Math.round(size * UiTokens.zoom());
            return new Dimension(side, side);
        }

        @Override public Dimension getMinimumSize() {
            return getPreferredSize();
        }

        @Override public Dimension getMaximumSize() {
            return getPreferredSize();
        }

        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                int side = getPreferredSize().width;
                int left = (getWidth() - side) / 2;
                int y = (getHeight() - side) / 2;
                g.setColor(ThemeColors.subtleSurface());
                g.fillRoundRect(left, y, side, side, UiTokens.RADIUS_SMALL, UiTokens.RADIUS_SMALL);
                if (image != null) {
                    int room = side - 2 * Math.round(size / 16f * UiTokens.zoom());
                    double scale = Math.min(room / (double) image.getWidth(), room / (double) image.getHeight());
                    int width = Math.max(1, (int) Math.round(image.getWidth() * scale));
                    int height = Math.max(1, (int) Math.round(image.getHeight() * scale));
                    g.drawImage(image, left + (side - width) / 2, y + (side - height) / 2, width, height, null);
                }
            } finally {
                g.dispose();
            }
        }
    }
}

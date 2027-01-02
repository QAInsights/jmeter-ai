package org.qainsights.jmeter.ai.pet;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link PetSpriteSheet}.
 */
class PetSpriteSheetTest {

    @TempDir
    Path tempDir;

    @Test
    void should_deriveCellSizeFromAtlas_when_sliced() throws IOException {
        PetSpriteSheet sheet = PetSpriteSheet.fromImage(PetTestSupport.uniformAtlas(3));
        assertEquals(PetTestSupport.CELL_W, sheet.cellWidth());
        assertEquals(PetTestSupport.CELL_H, sheet.cellHeight());
    }

    @Test
    void should_detectFrameCountsPerRow_when_rowsDiffer() throws IOException {
        BufferedImage atlas = PetTestSupport.atlasWithFrameCounts(6, 8, 8, 4, 5, 4, 4, 6, 6);
        PetSpriteSheet sheet = PetSpriteSheet.fromImage(atlas);
        assertEquals(6, sheet.frameCount(PetState.IDLE));
        assertEquals(8, sheet.frameCount(PetState.RUNNING_RIGHT));
        assertEquals(8, sheet.frameCount(PetState.RUNNING_LEFT));
        assertEquals(4, sheet.frameCount(PetState.WAVING));
        assertEquals(5, sheet.frameCount(PetState.JUMPING));
        assertEquals(4, sheet.frameCount(PetState.FAILED));
        assertEquals(4, sheet.frameCount(PetState.WAITING));
        assertEquals(6, sheet.frameCount(PetState.RUNNING));
        assertEquals(6, sheet.frameCount(PetState.REVIEW));
    }

    @Test
    void should_reportZeroFrames_when_rowIsFullyTransparent() throws IOException {
        BufferedImage atlas = PetTestSupport.atlasWithFrameCounts(2, 0, 0, 0, 0, 0, 0, 0, 0);
        PetSpriteSheet sheet = PetSpriteSheet.fromImage(atlas);
        assertEquals(2, sheet.frameCount(PetState.IDLE));
        assertEquals(0, sheet.frameCount(PetState.RUNNING_RIGHT));
    }

    @Test
    void should_returnCellSizedFrames_when_requested() throws IOException {
        PetSpriteSheet sheet = PetTestSupport.uniformSheet(4);
        BufferedImage frame = sheet.frame(PetState.IDLE, 0);
        assertEquals(PetTestSupport.CELL_W, frame.getWidth());
        assertEquals(PetTestSupport.CELL_H, frame.getHeight());
    }

    @Test
    void should_wrapFrameIndex_when_beyondFrameCount() throws IOException {
        PetSpriteSheet sheet = PetTestSupport.uniformSheet(3);
        BufferedImage direct = sheet.frame(PetState.RUNNING, 1);
        BufferedImage wrapped = sheet.frame(PetState.RUNNING, 4);
        assertEquals(direct.getRGB(3, 3), wrapped.getRGB(3, 3));
    }

    @Test
    void should_throw_when_frameRequestedFromEmptyRow() throws IOException {
        BufferedImage atlas = PetTestSupport.atlasWithFrameCounts(1, 0, 0, 0, 0, 0, 0, 0, 0);
        PetSpriteSheet sheet = PetSpriteSheet.fromImage(atlas);
        assertThrows(IllegalArgumentException.class, () -> sheet.frame(PetState.WAVING, 0));
    }

    @Test
    void should_throw_when_imageIsNullOrTooSmall() {
        assertThrows(IOException.class, () -> PetSpriteSheet.fromImage(null));
        BufferedImage tiny = new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB);
        assertThrows(IOException.class, () -> PetSpriteSheet.fromImage(tiny));
    }

    @Test
    void should_throw_when_bundledSpritesheetMissing() {
        assertThrows(IOException.class, () -> PetSpriteSheet.load("no-such-pet"));
    }

    @Test
    void should_loadBundledQuillSpritesheet_when_requestedByName() throws IOException {
        PetSpriteSheet sheet = PetSpriteSheet.load("quill");
        assertEquals(192, sheet.cellWidth());
        assertEquals(208, sheet.cellHeight());
        assertEquals(6, sheet.frameCount(PetState.IDLE));
        assertEquals(8, sheet.frameCount(PetState.RUNNING_RIGHT));
        assertEquals(8, sheet.frameCount(PetState.RUNNING_LEFT));
        assertEquals(4, sheet.frameCount(PetState.WAVING));
        assertEquals(5, sheet.frameCount(PetState.JUMPING));
        assertEquals(8, sheet.frameCount(PetState.FAILED));
        assertEquals(6, sheet.frameCount(PetState.WAITING));
        assertEquals(6, sheet.frameCount(PetState.RUNNING));
        assertEquals(6, sheet.frameCount(PetState.REVIEW));
    }

    @Test
    void should_loadBundledMonkeySpritesheet_when_requestedByName() throws IOException {
        PetSpriteSheet sheet = PetSpriteSheet.load("monkey");
        assertEquals(192, sheet.cellWidth());
        assertEquals(208, sheet.cellHeight());
        assertEquals(6, sheet.frameCount(PetState.IDLE));
        assertEquals(8, sheet.frameCount(PetState.RUNNING_RIGHT));
        assertEquals(8, sheet.frameCount(PetState.RUNNING_LEFT));
        assertEquals(4, sheet.frameCount(PetState.WAVING));
        assertEquals(5, sheet.frameCount(PetState.JUMPING));
        assertEquals(8, sheet.frameCount(PetState.FAILED));
        assertEquals(6, sheet.frameCount(PetState.WAITING));
        assertEquals(6, sheet.frameCount(PetState.RUNNING));
        assertEquals(6, sheet.frameCount(PetState.REVIEW));
    }

    @Test
    void should_loadBundledGlimSpritesheet_when_requestedByName() throws IOException {
        PetSpriteSheet sheet = PetSpriteSheet.load("glim");
        assertEquals(192, sheet.cellWidth());
        assertEquals(208, sheet.cellHeight());
        assertEquals(6, sheet.frameCount(PetState.IDLE));
        assertEquals(8, sheet.frameCount(PetState.RUNNING_RIGHT));
        assertEquals(8, sheet.frameCount(PetState.RUNNING_LEFT));
        assertEquals(4, sheet.frameCount(PetState.WAVING));
        assertEquals(5, sheet.frameCount(PetState.JUMPING));
        assertEquals(8, sheet.frameCount(PetState.FAILED));
        assertEquals(6, sheet.frameCount(PetState.WAITING));
        assertEquals(6, sheet.frameCount(PetState.RUNNING));
        assertEquals(6, sheet.frameCount(PetState.REVIEW));
    }

    @Test
    void should_loadBundledPeacockSpritesheet_when_requestedByName() throws IOException {
        PetSpriteSheet sheet = PetSpriteSheet.load("peacock");
        assertEquals(192, sheet.cellWidth());
        assertEquals(208, sheet.cellHeight());
        assertEquals(6, sheet.frameCount(PetState.IDLE));
        assertEquals(8, sheet.frameCount(PetState.RUNNING_RIGHT));
        assertEquals(8, sheet.frameCount(PetState.RUNNING_LEFT));
        assertEquals(4, sheet.frameCount(PetState.WAVING));
        assertEquals(5, sheet.frameCount(PetState.JUMPING));
        assertEquals(8, sheet.frameCount(PetState.FAILED));
        assertEquals(6, sheet.frameCount(PetState.WAITING));
        assertEquals(6, sheet.frameCount(PetState.RUNNING));
        assertEquals(6, sheet.frameCount(PetState.REVIEW));
    }

    @Test
    void should_loadCustomAtlas_when_fileMatchesPetContract() throws IOException {
        Path file = writePng(PetTestSupport.atlasWithFrameCounts(6, 8, 8, 4, 5, 4, 4, 6, 6));
        PetSpriteSheet sheet = PetSpriteSheet.loadCustom(file.toString());
        assertEquals(PetTestSupport.CELL_W, sheet.cellWidth());
        assertEquals(PetTestSupport.CELL_H, sheet.cellHeight());
        assertEquals(6, sheet.frameCount(PetState.IDLE));
        assertEquals(8, sheet.frameCount(PetState.RUNNING_LEFT));
    }

    @Test
    void should_loadCustomAtlas_when_configurationSelectsCustomPet() throws IOException {
        Path file = writePng(PetTestSupport.uniformAtlas(3));
        PetConfig config = PetConfig.parse("true", "custom", "0.5", file.toString());
        PetSpriteSheet sheet = PetSpriteSheet.load(config);
        assertEquals(3, sheet.frameCount(PetState.IDLE));
    }

    @Test
    void should_normalizeDisplaySize_when_customAtlasResolutionDiffers() throws IOException {
        BufferedImage source = PetTestSupport.uniformAtlas(3);
        BufferedImage scaled = new BufferedImage(
                source.getWidth() * 2, source.getHeight() * 2, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = scaled.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            graphics.drawImage(source, 0, 0, scaled.getWidth(), scaled.getHeight(), null);
        } finally {
            graphics.dispose();
        }
        Path file = writePng(scaled);
        PetSpriteSheet sheet = PetSpriteSheet.loadCustom(file.toString());

        assertEquals(32, sheet.cellWidth());
        assertEquals(144.0, sheet.displayContentWidth(), 0.001);
        assertEquals(166.4, sheet.displayContentHeight(), 0.001);
        PetView view = new PetView(sheet, new PetAnimator(sheet::frameCount), 0.5);
        assertEquals(72, view.getPreferredSize().width);
        assertEquals(83, view.getPreferredSize().height);
    }

    @Test
    void should_rejectCustomAtlas_when_pathIsBlankRelativeOrMissing() {
        assertThrows(IOException.class, () -> PetSpriteSheet.loadCustom(""));
        assertThrows(IOException.class, () -> PetSpriteSheet.loadCustom("atlas.png"));
        assertThrows(IOException.class, () -> PetSpriteSheet.loadCustom(tempDir.resolve("missing.png").toString()));
    }

    @Test
    void should_rejectCustomAtlas_when_fileIsNotReadableImage() throws IOException {
        Path file = tempDir.resolve("not-an-image.png");
        Files.writeString(file, "not a png");
        assertThrows(IOException.class, () -> PetSpriteSheet.loadCustom(file.toString()));
    }

    @Test
    void should_rejectCustomAtlas_when_imageIsNotPng() throws IOException {
        BufferedImage image = PetTestSupport.uniformAtlas(2);
        Path file = tempDir.resolve("atlas.gif");
        assertTrue(ImageIO.write(image, "gif", file.toFile()));
        IOException error = assertThrows(IOException.class, () -> PetSpriteSheet.loadCustom(file.toString()));
        assertTrue(error.getMessage().contains("PNG"));
    }

    @Test
    void should_rejectCustomAtlas_when_dimensionsDoNotDivideIntoGrid() throws IOException {
        BufferedImage image = new BufferedImage(
                PetSpriteSheet.COLS * 16 + 1, PetState.ROW_COUNT * 20, BufferedImage.TYPE_INT_ARGB);
        Path file = writePng(image);
        IOException error = assertThrows(IOException.class, () -> PetSpriteSheet.loadCustom(file.toString()));
        assertTrue(error.getMessage().contains("8 columns and 9 rows"));
    }

    @Test
    void should_rejectCustomAtlas_when_imageHasNoTransparency() throws IOException {
        BufferedImage image = new BufferedImage(
                PetSpriteSheet.COLS * 16, PetState.ROW_COUNT * 20, BufferedImage.TYPE_INT_RGB);
        Path file = writePng(image);
        IOException error = assertThrows(IOException.class, () -> PetSpriteSheet.loadCustom(file.toString()));
        assertTrue(error.getMessage().contains("transparency"));
    }

    @Test
    void should_rejectCustomAtlas_when_pixelsAreOnlySemiTransparent() throws IOException {
        BufferedImage image = new BufferedImage(
                PetSpriteSheet.COLS * 16, PetState.ROW_COUNT * 20, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(new java.awt.Color(20, 40, 60, 200));
            graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
        } finally {
            graphics.dispose();
        }
        Path file = writePng(image);
        IOException error = assertThrows(IOException.class, () -> PetSpriteSheet.loadCustom(file.toString()));
        assertTrue(error.getMessage().contains("transparency"));
    }

    @Test
    void should_rejectCustomAtlas_when_cellsAreBelowMinimumSize() throws IOException {
        BufferedImage image = new BufferedImage(
                PetSpriteSheet.COLS * 15, PetState.ROW_COUNT * 15, BufferedImage.TYPE_INT_ARGB);
        Path file = writePng(image);
        IOException error = assertThrows(IOException.class, () -> PetSpriteSheet.loadCustom(file.toString()));
        assertTrue(error.getMessage().contains("at least 16 x 16"));
    }

    @Test
    void should_rejectCustomAtlas_when_idleRowIsEmpty() throws IOException {
        BufferedImage image = PetTestSupport.atlasWithFrameCounts(0, 0, 0, 0, 0, 0, 0, 0, 0);
        Path file = writePng(image);
        IOException error = assertThrows(IOException.class, () -> PetSpriteSheet.loadCustom(file.toString()));
        assertTrue(error.getMessage().contains("idle frame"));
    }

    private Path writePng(BufferedImage image) throws IOException {
        Path file = tempDir.resolve("atlas-" + System.nanoTime() + ".png");
        assertTrue(ImageIO.write(image, "png", file.toFile()));
        return file;
    }

    @Test
    void should_giveATrimmedPicture_when_askedForTheIdlePose() throws IOException {
        // Cells of 16 x 20 with a 12 x 16 figure; on screen a cell is always 192 x 208.
        Path file = tempDir.resolve("small.png");
        assertTrue(ImageIO.write(PetTestSupport.uniformAtlas(3), "png", file.toFile()));
        PetSpriteSheet sheet = PetSpriteSheet.loadCustom(file.toString());

        BufferedImage full = sheet.idlePicture(1000);
        assertEquals(144, full.getWidth());
        assertEquals(166, full.getHeight());
        assertEquals(255, full.getRGB(72, 83) >>> 24);

        BufferedImage small = sheet.idlePicture(83);
        assertEquals(72, small.getWidth());
        assertEquals(83, small.getHeight());
    }

    @Test
    void should_detectContentBounds_when_artworkHasPadding() throws IOException {
        PetSpriteSheet sheet = PetTestSupport.uniformSheet(4);
        // test atlas fills (2,2)-(CELL_W-2, CELL_H-2) within each cell
        assertEquals(2, sheet.contentX());
        assertEquals(2, sheet.contentY());
        assertEquals(PetTestSupport.CELL_W - 4, sheet.contentWidth());
        assertEquals(PetTestSupport.CELL_H - 4, sheet.contentHeight());
    }

    @Test
    void should_contentSmallerThanCell_when_paddingExists() throws IOException {
        PetSpriteSheet sheet = PetTestSupport.uniformSheet(4);
        assertTrue(sheet.contentWidth() < sheet.cellWidth(),
                "content should be narrower than cell due to padding");
        assertTrue(sheet.contentHeight() < sheet.cellHeight(),
                "content should be shorter than cell due to padding");
    }

    @Test
    void should_defaultToFullCell_when_atlasIsEmpty() throws IOException {
        BufferedImage atlas = PetTestSupport.atlasWithFrameCounts(0, 0, 0, 0, 0, 0, 0, 0, 0);
        PetSpriteSheet sheet = PetSpriteSheet.fromImage(atlas);
        assertEquals(0, sheet.contentX());
        assertEquals(0, sheet.contentY());
        assertEquals(sheet.cellWidth(), sheet.contentWidth());
        assertEquals(sheet.cellHeight(), sheet.contentHeight());
    }
}

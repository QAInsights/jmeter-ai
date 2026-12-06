package org.qainsights.jmeter.ai.gui;

import java.awt.Image;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.io.File;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.TransferHandler;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

/**
 * {@link TransferHandler} for the message field that turns file drops,
 * clipboard file pastes, and OS-agnostic clipboard image pastes into attachments
 * (via the {@link AttachmentBar}), while delegating every other flavor (notably
 * plain text) to the field's original handler so normal paste keeps working.
 */
class AttachmentTransferHandler extends TransferHandler {

    private final TransferHandler delegate;
    private final Consumer<File> fileConsumer;
    private final Consumer<String> textImportConsumer;
    private final Consumer<Image> imageConsumer;

    AttachmentTransferHandler(TransferHandler delegate, Consumer<File> fileConsumer) {
        this(delegate, fileConsumer, null, null);
    }

    AttachmentTransferHandler(
            TransferHandler delegate, Consumer<File> fileConsumer, Consumer<String> textImportConsumer) {
        this(delegate, fileConsumer, textImportConsumer, null);
    }

    AttachmentTransferHandler(
            TransferHandler delegate,
            Consumer<File> fileConsumer,
            Consumer<String> textImportConsumer,
            Consumer<Image> imageConsumer) {
        this.delegate = delegate;
        this.fileConsumer = fileConsumer;
        this.textImportConsumer = textImportConsumer;
        this.imageConsumer = imageConsumer;
    }

    @Override
    public boolean canImport(TransferSupport support) {
        return support.isDataFlavorSupported(DataFlavor.javaFileListFlavor)
                || (imageConsumer != null && support.isDataFlavorSupported(DataFlavor.imageFlavor))
                || (delegate != null && delegate.canImport(support));
    }

    @Override
    public boolean importData(TransferSupport support) {
        Transferable transferable = support.getTransferable();
        if (support.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
            boolean imported = importFiles(transferable);
            if (imported && support.isDrop()) {
                Telemetry.record(TelemetryFeature.ATTACH_DROP);
            }
            return imported;
        }
        if (imageConsumer != null && support.isDataFlavorSupported(DataFlavor.imageFlavor)) {
            return importImage(transferable);
        }
        String importedText = stringData(transferable);
        boolean imported = delegate != null && delegate.importData(support);
        if (imported && importedText != null && textImportConsumer != null) {
            textImportConsumer.accept(importedText);
        }
        return imported;
    }

    boolean importImage(Transferable transferable) {
        try {
            Object data = transferable.getTransferData(DataFlavor.imageFlavor);
            if (data instanceof Image image) {
                imageConsumer.accept(image);
                return true;
            }
        } catch (Exception e) {
            // Clipboard image disappeared or unsupported native representation.
        }
        return false;
    }

    private static String stringData(Transferable transferable) {
        try {
            if (transferable.isDataFlavorSupported(DataFlavor.stringFlavor)) {
                Object data = transferable.getTransferData(DataFlavor.stringFlavor);
                return data instanceof String text ? text : null;
            }
        } catch (Exception e) {
            // Clipboard contents can disappear between paste dispatch and flavor resolution.
        }
        return null;
    }

    /** Extracts the file list from a drop/paste and feeds each file to the consumer. */
    boolean importFiles(Transferable transferable) {
        try {
            Object data = transferable.getTransferData(DataFlavor.javaFileListFlavor);
            if (data instanceof List<?>) {
                int accepted = 0;
                for (Object item : (List<?>) data) {
                    if (item instanceof File) {
                        fileConsumer.accept((File) item);
                        accepted++;
                    }
                }
                return accepted > 0;
            }
        } catch (Exception e) {
            // fall through: not a file list
        }
        return false;
    }
}

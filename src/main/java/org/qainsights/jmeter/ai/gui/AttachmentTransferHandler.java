package org.qainsights.jmeter.ai.gui;

import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.io.File;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.TransferHandler;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

/**
 * {@link TransferHandler} for the message field that turns file drops and
 * clipboard file pastes into attachments (via the {@link AttachmentBar}),
 * while delegating every other flavor (notably plain text) to the field's
 * original handler so normal paste keeps working.
 */
class AttachmentTransferHandler extends TransferHandler {

    private final TransferHandler delegate;
    private final Consumer<File> fileConsumer;
    private final Consumer<String> textImportConsumer;

    AttachmentTransferHandler(TransferHandler delegate, Consumer<File> fileConsumer) {
        this(delegate, fileConsumer, null);
    }

    AttachmentTransferHandler(
            TransferHandler delegate, Consumer<File> fileConsumer, Consumer<String> textImportConsumer) {
        this.delegate = delegate;
        this.fileConsumer = fileConsumer;
        this.textImportConsumer = textImportConsumer;
    }

    @Override
    public boolean canImport(TransferSupport support) {
        return support.isDataFlavorSupported(DataFlavor.javaFileListFlavor)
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
        String importedText = stringData(transferable);
        boolean imported = delegate != null && delegate.importData(support);
        if (imported && importedText != null && textImportConsumer != null) {
            textImportConsumer.accept(importedText);
        }
        return imported;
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

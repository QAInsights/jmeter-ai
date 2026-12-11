package org.qainsights.jmeter.ai.gui.ds;

import java.awt.Component;
import java.awt.Container;
import javax.swing.Icon;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import org.apache.jorphan.gui.JMeterUIDefaults;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.gui.BrandLogo;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class DsDialogHeaderTest {

    @Test
    void featherWandReturnsNullForNonPositiveSizes() {
        assertNull(BrandLogo.featherWand(0));
        assertNull(BrandLogo.featherWand(-1));
    }

    @Test
    void nullIconUsesZoomScaledFeatherWandMark() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DsDialogHeader header = new DsDialogHeader("Settings", null, null, false, () -> { });
            int expectedSize = Math.round(
                    UiTokens.DIALOG_HEADER_ICON_SIZE * JMeterUIDefaults.INSTANCE.getScale());

            assertNotNull(header.icon());
            assertEquals(expectedSize, header.icon().getIconWidth());
            assertEquals(expectedSize, header.icon().getIconHeight());
        });
    }

    @Test
    void explicitIconIsKept() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Icon explicit = BrandLogo.featherWand(14);
            DsDialogHeader header = new DsDialogHeader("Workload Designer", null, explicit, true, () -> { });

            assertSame(explicit, header.icon());
        });
    }

    @Test
    void settingIconToNullHidesIt() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DsDialogHeader header = new DsDialogHeader("About", null, null, false, () -> { });
            JLabel iconLabel = findIconLabel(header);

            assertNotNull(iconLabel);
            header.setIcon(null);

            assertNull(header.icon());
            assertFalse(iconLabel.isVisible());
        });
    }

    private static JLabel findIconLabel(Container container) {
        for (Component component : container.getComponents()) {
            if (component instanceof JLabel label && label.getIcon() != null) {
                return label;
            }
            if (component instanceof Container nested) {
                JLabel found = findIconLabel(nested);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}

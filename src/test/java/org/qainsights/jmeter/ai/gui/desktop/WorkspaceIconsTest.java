package org.qainsights.jmeter.ai.gui.desktop;

import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import org.apache.jmeter.config.CSVDataSet;
import org.apache.jmeter.gui.action.ActionNames;
import org.apache.jmeter.gui.util.MenuFactory;
import org.apache.jmeter.protocol.http.control.CookieManager;
import org.apache.jmeter.protocol.http.control.HeaderManager;
import org.apache.jmeter.protocol.http.gui.CookiePanel;
import org.apache.jmeter.protocol.http.gui.HeaderPanel;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WorkspaceIconsTest {
    @Test
    void nativeAndTestBeanEntriesMatchTreeIcons() {
        assertEquals("filecsv", WorkspaceIcons.element(new CSVDataSet()));
        assertEquals("cookie", WorkspaceIcons.element(new CookieManager()));
        assertEquals("listbullets", WorkspaceIcons.element(new HeaderManager()));
        assertEquals("plus", WorkspaceIcons.action(ActionNames.ADD));
        assertEquals("copy", WorkspaceIcons.menuItem(ActionNames.COPY, HeaderPanel.class.getName(), null));
    }

    @Test
    void decorateAllRowsBeforeScrollingAndRestoreOriginalMenu() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var icons = new WorkspaceIcons(16);
            var editors = new NativeEditors(Appearance.defaults(false), icons);
            var add = new JPopupMenu();
            var config = new JMenu(JMeterUtils.getResString(MenuFactory.CONFIG_ELEMENTS));
            add.add(config);
            var csv = entry(config, CSVDataSet.class.getName());
            var header = entry(config, HeaderPanel.class.getName());
            var cookie = entry(config, CookiePanel.class.getName());
            var plugin = entry(config, "example.PluginGui");
            var custom = entry(config, "example.CustomGui");
            custom.setIcon(icons.get("flask"));
            cookie.setEnabled(false);
            var clicks = new AtomicInteger();
            csv.addActionListener(event -> clicks.incrementAndGet());

            editors.decorateMenu(add);
            editors.decorateMenu(config.getPopupMenu());
            assertNotNull(config.getIcon());
            assertSame(icons.get("slidershorizontal"), config.getIcon());
            assertSame(config.getIcon(), plugin.getIcon());
            assertNotNull(csv.getIcon());
            assertSame(icons.get("filecsv"), csv.getIcon());
            assertSame(icons.get("listbullets"), header.getIcon());
            assertNotNull(cookie.getIcon());
            assertSame(icons.get("cookie"), cookie.getIcon());
            assertFalse(cookie.isEnabled());
            assertSame(icons.get("flask"), custom.getIcon());
            assertEquals(CSVDataSet.class.getName(), csv.getName());
            assertEquals(ActionNames.ADD, csv.getActionCommand());
            csv.doClick(0);
            assertEquals(1, clicks.get());

            editors.close();
            assertNull(config.getIcon());
            assertNull(csv.getIcon());
            assertNull(cookie.getIcon());
            assertSame(icons.get("flask"), custom.getIcon());
        });
    }

    private static JMenuItem entry(JMenu category, String name) {
        var item = new JMenuItem("Localized label");
        item.setName(name);
        item.setActionCommand(ActionNames.ADD);
        return category.add(item);
    }
}

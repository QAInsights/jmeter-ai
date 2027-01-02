package org.qainsights.jmeter.ai.gui;

import org.qainsights.jmeter.ai.mcpserver.FeatherWandMcpServer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.apache.jmeter.gui.plugin.MenuCreator;
import org.qainsights.jmeter.ai.agent.dev.AddElementDevMenuItem;
import org.qainsights.jmeter.ai.agent.dev.DeleteElementDevMenuItem;
import org.qainsights.jmeter.ai.agent.dev.MoveElementDevMenuItem;
import org.qainsights.jmeter.ai.agent.dev.ToggleElementDevMenuItem;
import org.qainsights.jmeter.ai.agent.dev.UpdateElementPropertyDevMenuItem;
import org.qainsights.jmeter.ai.pet.PetBootstrap;
import org.qainsights.jmeter.ai.smoke.GuiSmokeRuns;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.utils.AiConfig;

import javax.swing.*;
import java.util.List;

public class AiMenuCreator implements MenuCreator {
    private static final Logger log = LoggerFactory.getLogger(AiMenuCreator.class);

    /** Property that shows the AI Dev tool-exercise items in the Feather Wand menu. Default false. */
    public static final String DEV_MENU_PROPERTY = "jmeter.ai.dev.menu";

    public AiMenuCreator() {
        try {
            GuiSmokeRuns.initialize();
        } catch (ReflectiveOperationException | RuntimeException e) {
            log.warn("Failed to initialize JMeter GUI smoke run capture", e);
        }
        try {
            PetBootstrap.initialize();
            org.qainsights.jmeter.ai.connect.RunWindow.install();
        } catch (Throwable e) {
            log.warn("Failed to initialize the JMeter pet", e);
        }
        try {
            Telemetry.start();
        } catch (Throwable e) {
            log.warn("Failed to start telemetry", e);
        }
        try {
            FeatherWandMcpServer.startIfEnabled();
        } catch (Throwable e) {
            log.warn("Failed to start the Feather Wand MCP server", e);
        }
    }

    /**
     * True when the AI Dev menu items should appear in the Feather Wand menu.
     * Default is off so the menu stays clean for most users.
     */
    static boolean isDevMenuEnabled() {
        return Boolean.parseBoolean(AiConfig.getProperty(DEV_MENU_PROPERTY, "false"));
    }

    @Override
    public JMenuItem[] getMenuItemsAtLocation(MENU_LOCATION location) {
        if (location != MENU_LOCATION.RUN) {
            return new JMenuItem[0];
        }
        try {
            // Run keeps this one entry, where the README and earlier versions sent people.
            return new JMenuItem[] { new AiMenuItem(new JMenu("AI")) };
        } catch (Throwable e) {
            log.error("Failed to build the Feather Wand Run-menu item", e);
            return new JMenuItem[0];
        }
    }

    @Override
    public JMenu[] getTopLevelMenus() {
        try {
            List<JMenuItem> developerItems = isDevMenuEnabled()
                    ? List.of(new AddElementDevMenuItem(), new UpdateElementPropertyDevMenuItem(),
                            new DeleteElementDevMenuItem(), new ToggleElementDevMenuItem(),
                            new MoveElementDevMenuItem())
                    : List.of();
            return new JMenu[] { new FeatherWandMenu(developerItems) };
        } catch (Throwable e) {
            log.error("Failed to build the Feather Wand menu", e);
            return new JMenu[0];
        }
    }

    @Override
    public boolean localeChanged(MenuElement menu) {
        return false;
    }

    @Override
    public void localeChanged() {
    }
}

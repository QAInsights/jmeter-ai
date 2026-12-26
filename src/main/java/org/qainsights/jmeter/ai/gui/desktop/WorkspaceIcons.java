package org.qainsights.jmeter.ai.gui.desktop;

import java.awt.Color;
import java.awt.image.BaseMultiResolutionImage;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import org.apache.jmeter.config.ConfigElement;
import org.apache.jmeter.assertions.Assertion;
import org.apache.jmeter.control.Controller;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerBase;
import org.apache.jmeter.samplers.Sampler;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.threads.AbstractThreadGroup;
import org.apache.jmeter.timers.Timer;
import org.qainsights.jmeter.ai.gui.BrandLogo;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;

final class WorkspaceIcons {
    private final Map<String, Icon> cache = new HashMap<>();
    private final int size;

    WorkspaceIcons(int size) {
        this.size = size;
    }

    Icon get(String name) {
        return cache.computeIfAbsent(name, key -> {
            Icon vector = BrandLogo.workspaceIcon(key, size, tint(key));
            if (vector == null) return null;
            return new ImageIcon(new BaseMultiResolutionImage(render(vector, 1), render(vector, 2)));
        });
    }

    // A scrolling tree repaints the same glyph dozens of times per frame.
    private BufferedImage render(Icon vector, int scale) {
        var image = new BufferedImage(size * scale, size * scale, BufferedImage.TYPE_INT_ARGB_PRE);
        var g = image.createGraphics();
        try {
            g.scale(scale, scale);
            vector.paintIcon(null, g, 0, 0);
        } finally {
            g.dispose();
        }
        return image;
    }

    private static Color tint(String name) {
        return switch (name) {
            case "play", "eye", "checkcircle", "shieldcheck", "globehemispherewest", "table", "filecsv" ->
                    ThemeColors.success();
            case "folderopen", "lightning", "timer", "warning", "clipboardtext", "clock" -> ThemeColors.warning();
            case "xcircle", "eyeslash", "trash", "stop", "stopcircle" -> ThemeColors.danger();
            case "listbullets", "listmagnifyingglass", "paperplanetilt", "database", "arrowsleftright" ->
                    ThemeColors.info();
            case "scissors", "toggleleft", "broom", "arrowsinlinevertical", "arrowsoutlinevertical" ->
                    ThemeColors.foreground();
            default -> ThemeColors.accent();
        };
    }

    static String element(TestElement element) {
        if (element instanceof TestPlan) return "flask";
        if (element instanceof AbstractThreadGroup) return "usersthree";
        if (element instanceof HTTPSamplerBase) return "globehemispherewest";
        if (element instanceof Controller) return "treestructure";
        if (element instanceof Assertion) return "shieldcheck";
        if (element instanceof Timer) return "timer";
        if (element instanceof Sampler) return "paperplanetilt";
        if (element instanceof ConfigElement) return "slidershorizontal";
        return switch (element.getPropertyAsString(TestElement.GUI_CLASS)) {
            case "org.apache.jmeter.visualizers.ViewResultsFullVisualizer" -> "listmagnifyingglass";
            case "org.apache.jmeter.visualizers.StatVisualizer" -> "chartbar";
            case "org.apache.jmeter.visualizers.SummaryReport" -> "table";
            default -> "bracketscurly";
        };
    }

    static String action(String command) {
        if (command == null) return null;
        return switch (command) {
            case "close" -> "fileplus";
            case "templates" -> "squaresfour";
            case "open" -> "folderopen";
            case "save", "save_as", "save_all_as" -> "floppydisk";
            case "Cut", "cut" -> "scissors";
            case "Copy", "copy" -> "copy";
            case "Paste", "paste" -> "clipboardtext";
            case "expand all" -> "arrowsoutlinevertical";
            case "collapse all" -> "arrowsinlinevertical";
            case "toggle" -> "toggleleft";
            case "toggle_claude_code_panel", "logger_panel_enable_disable" -> "terminalwindow";
            case "open_workload_designer" -> "chartlineup";
            case "start", "run_threadgroup" -> "play";
            case "start_no_timers" -> "lightning";
            case "stop" -> "stop";
            case "shutdown" -> "stopcircle";
            case "action.clear" -> "broom";
            case "action.clear_all", "remove" -> "trash";
            case "search_tree" -> "magnifyingglass";
            case "search_reset" -> "arrowcounterclockwise";
            case "functions" -> "function";
            case "help" -> "question";
            case "enable" -> "eye";
            case "disable" -> "eyeslash";
            case "Add", "add" -> "plus";
            case "0" -> "warning";
            default -> null;
        };
    }
}

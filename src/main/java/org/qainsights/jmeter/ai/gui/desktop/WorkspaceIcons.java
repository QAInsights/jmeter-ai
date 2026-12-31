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
import org.apache.jmeter.gui.action.ActionNames;
import org.apache.jmeter.gui.util.MenuFactory;
import org.apache.jmeter.processor.PostProcessor;
import org.apache.jmeter.processor.PreProcessor;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerBase;
import org.apache.jmeter.samplers.SampleListener;
import org.apache.jmeter.samplers.Sampler;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.threads.AbstractThreadGroup;
import org.apache.jmeter.timers.Timer;
import org.apache.jmeter.util.JMeterUtils;
import org.qainsights.jmeter.ai.gui.BrandLogo;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;

public final class WorkspaceIcons {
    private static final Map<String, String> CATEGORIES = Map.ofEntries(
            Map.entry(MenuFactory.THREADS, "usersthree"),
            Map.entry(MenuFactory.FRAGMENTS, "gitbranch"),
            Map.entry(MenuFactory.CONTROLLERS, "treestructure"),
            Map.entry(MenuFactory.SAMPLERS, "paperplanetilt"),
            Map.entry(MenuFactory.CONFIG_ELEMENTS, "slidershorizontal"),
            Map.entry(MenuFactory.TIMERS, "timer"),
            Map.entry(MenuFactory.ASSERTIONS, "shieldcheck"),
            Map.entry(MenuFactory.PRE_PROCESSORS, "arrowlineup"),
            Map.entry(MenuFactory.POST_PROCESSORS, "arrowlinedown"),
            Map.entry(MenuFactory.LISTENERS, "chartlineup"),
            Map.entry(MenuFactory.NON_TEST_ELEMENTS, "gearsix"));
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
            case "folderopen", "lightning", "timer", "warning", "clipboardtext", "clock", "cookie", "key" ->
                    ThemeColors.warning();
            case "xcircle", "eyeslash", "trash", "stop", "stopcircle" -> ThemeColors.danger();
            case "listbullets", "listmagnifyingglass", "paperplanetilt", "database", "arrowsleftright" ->
                    ThemeColors.info();
            case "scissors", "toggleleft", "broom", "arrowsinlinevertical", "arrowsoutlinevertical" ->
                    ThemeColors.foreground();
            default -> ThemeColors.accent();
        };
    }

    private static final java.util.concurrent.ConcurrentHashMap<String, Icon> STATIC_ICON_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static Icon cachedWorkspaceIcon(String iconName, int size) {
        Color tint = tint(iconName);
        String key = iconName + ":" + size + ":" + ThemeColors.isDark() + ":" + tint.getRGB();
        return STATIC_ICON_CACHE.computeIfAbsent(key,
                k -> BrandLogo.workspaceIcon(iconName, size, tint));
    }

    /** Resolves a themed vector icon for a JMeter element class and MenuFactory category key. */
    public static Icon forElementClass(String className, String categoryKey, int size) {
        String iconName = elementIcon(className);
        if (iconName == null && categoryKey != null) {
            iconName = CATEGORIES.get(categoryKey);
        }
        if (iconName == null) {
            iconName = "gearsix";
        }
        return cachedWorkspaceIcon(iconName, size);
    }

    /** Resolves a themed vector icon for a live JMeter TestElement. */
    public static Icon forTestElement(TestElement element, int size) {
        String iconName = element == null ? "gearsix" : element(element);
        return cachedWorkspaceIcon(iconName, size);
    }

    /** Resolves a themed vector icon for a JMeter ActionNames command, or null if none is mapped. */
    public static Icon forActionCommand(String command, int size) {
        String iconName = action(command);
        return iconName == null ? null : cachedWorkspaceIcon(iconName, size);
    }

    static String element(TestElement element) {
        String gui = element.getPropertyAsString(TestElement.GUI_CLASS);
        String icon = elementIcon(gui);
        if (icon == null) icon = elementIcon(element.getClass().getName());
        if (icon != null) return icon;
        if (element instanceof TestPlan) return "flask";
        if (element instanceof AbstractThreadGroup) return "usersthree";
        if (element instanceof HTTPSamplerBase) return "globehemispherewest";
        if (element instanceof Controller) return "treestructure";
        if (element instanceof Assertion) return "shieldcheck";
        if (element instanceof Timer) return "timer";
        if (element instanceof Sampler) return "paperplanetilt";
        if (element instanceof ConfigElement) return "slidershorizontal";
        if (element instanceof PreProcessor) return "arrowlineup";
        if (element instanceof PostProcessor) return "arrowlinedown";
        if (element instanceof SampleListener) return "chartlineup";
        return "gearsix";
    }

    // MenuFactory only labels category submenus with their localized title.
    static String category(String title) {
        for (var entry : CATEGORIES.entrySet()) {
            if (JMeterUtils.getResString(entry.getKey()).equals(title)) return entry.getValue();
        }
        return null;
    }

    static String menuItem(String command, String className, String category) {
        if (className != null && (ActionNames.ADD.equals(command) || ActionNames.ADD_PARENT.equals(command)
                || ActionNames.CHANGE_PARENT.equals(command))) {
            String icon = elementIcon(className);
            if (icon != null) return icon;
            if (category != null) return category;
        }
        return action(command);
    }

    // MenuInfo stores the GUI class for native editors and the model class for TestBeans.
    // Resolve both without constructing an editor or loading plugin classes on the EDT.
    private static String elementIcon(String type) {
        if (type == null) return null;
        return switch (type.substring(type.lastIndexOf('.') + 1)) {
            case "CSVDataSet", "RandomCSVDataSetConfig", "RandomCSVDataSetConfigGui" -> "filecsv";
            case "HeaderPanel", "HeaderManager" -> "listbullets";
            case "CookiePanel", "CookieManager" -> "cookie";
            case "CacheManagerGui", "CacheManager" -> "harddrives";
            case "HttpDefaultsGui" -> "globehemispherewest";
            case "BoltConnectionElement", "BoltSampler" -> "lightning";
            case "CounterConfigGui", "CounterConfig" -> "hash";
            case "DNSCachePanel", "DNSCacheManager" -> "network";
            case "FtpConfigGui", "FtpTestSamplerGui", "IncludeControllerGui" -> "folderopen";
            case "AuthPanel", "AuthManager" -> "key";
            case "DataSourceElement", "JDBCSampler", "JDBCPostProcessor", "JDBCPreProcessor" -> "database";
            case "JavaConfigGui", "JavaTestSamplerGui" -> "filecode";
            case "KeystoreConfig" -> "lockkey";
            case "LdapExtConfigGui", "LdapExtTestSamplerGui" -> "gitbranch";
            case "LdapConfigGui" -> "treestructure";
            case "LoginConfigGui", "LoginConfig" -> "signin";
            case "RandomVariableConfig", "RandomControlGui", "RandomOrderControllerGui",
                    "UniformRandomTimerGui", "GaussianRandomTimerGui", "PoissonRandomTimerGui" -> "shuffle";
            case "TCPConfigGui", "TCPSamplerGui" -> "plugsconnected";
            case "ArgumentsPanel", "Arguments", "JSONPostProcessorGui", "JSONPathAssertionGui",
                    "JMESPathAssertionGui", "JMESPathExtractorGui" -> "bracketscurly";
            case "HttpTestSampleGui", "GraphQLHTTPSamplerGui", "AjpSamplerGui" -> "globehemispherewest";
            case "JSR223Sampler", "BeanShellSamplerGui", "JSR223PreProcessor", "JSR223PostProcessor",
                    "JSR223Timer", "JSR223Assertion", "JSR223Listener", "BeanShellAssertionGui",
                    "BeanShellTimer", "BeanShellPreProcessor", "BeanShellPostProcessor", "BeanShellListener" -> "code";
            case "HTMLAssertionGui", "XMLAssertionGui", "XPathAssertionGui", "XPath2AssertionGui",
                    "HtmlExtractorGui", "XPathExtractorGui", "XPath2ExtractorGui" -> "filecode";
            case "SystemSamplerGui" -> "terminalwindow";
            case "IfControllerPanel", "SwitchControllerGui", "TestFragmentControllerGui" -> "gitbranch";
            case "WhileControllerGui", "LoopControlPanel", "ForeachControlPanel" -> "repeat";
            case "TransactionControllerGui", "DurationAssertionGui", "RunTimeGui" -> "clock";
            case "ConstantThroughputTimer", "ThroughputControllerGui" -> "pulse";
            case "SyncTimer", "InterleaveControlGui" -> "arrowsleftright";
            case "CriticalSectionControllerGui" -> "lockkey";
            case "SizeAssertionGui" -> "hash";
            case "ResultSaverGui" -> "floppydisk";
            case "BackendListenerGui" -> "database";
            case "RegexExtractorGui", "BoundaryExtractorGui" -> "magnifyingglass";
            case "ViewResultsFullVisualizer" -> "listmagnifyingglass";
            case "StatVisualizer", "StatGraphVisualizer" -> "chartbar";
            case "SummaryReport", "TableVisualizer" -> "table";
            case "GraphVisualizer", "RespTimeGraphVisualizer" -> "pulse";
            default -> null;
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

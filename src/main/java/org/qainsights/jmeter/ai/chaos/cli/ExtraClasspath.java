package org.qainsights.jmeter.ai.chaos.cli;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.util.JMeterUtils;
import org.apache.jorphan.collections.HashTree;
import org.apache.jorphan.collections.SearchByClass;

/**
 * The jars named in JMeter's properties and in the test plan. JMeter adds them to the class loader of its own launcher,
 * which is not the one in use here.
 */
final class ExtraClasspath {
    private final Consumer<URL> loader;

    ExtraClasspath(Consumer<URL> loader) {
        this.loader = loader;
    }

    void addConfigured() throws IOException {
        add(JMeterUtils.getPropDefault("search_paths", ""), ";", true);
        add(JMeterUtils.getPropDefault("user.classpath", ""), File.pathSeparator, true);
        add(JMeterUtils.getPropDefault("plugin_dependency_paths", ""), ";", false);
    }

    void addFrom(HashTree plan) throws IOException {
        SearchByClass<TestPlan> plans = new SearchByClass<>(TestPlan.class);
        plan.traverse(plans);
        for (TestPlan found : plans.getSearchResults()) {
            add(found.getTestPlanClasspath(), ",", false);
        }
    }

    /** @param scanned whether JMeter also looks for plugins there */
    private void add(String paths, String separator, boolean scanned) throws IOException {
        for (String text : paths.split(separator)) {
            if (text.isBlank()) {
                continue;
            }
            Path path = Path.of(text.trim());
            List<Path> found = new ArrayList<>(List.of(path));
            if (Files.isDirectory(path)) {
                try (DirectoryStream<Path> jars = Files.newDirectoryStream(path, "*.jar")) {
                    jars.forEach(found::add);
                }
            }
            for (Path entry : found) {
                loader.accept(entry.toUri().toURL());
                if (scanned) {
                    System.setProperty("java.class.path",
                            System.getProperty("java.class.path") + File.pathSeparator + entry);
                }
            }
        }
    }
}

package org.qainsights.jmeter.ai;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.zip.ZipFile;

/**
 * Starts Feather Wand commands with {@code java -jar}. This class must not use anything outside the JDK: JMeter's jars
 * are only available to the class loader it creates.
 */
public final class CommandLine {
    private static final int NOT_STARTED = 3;

    private CommandLine() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 0 || !args[0].equals("chaos")) {
            System.err.println("Usage: java -jar jmeter-agent-<version>.jar chaos --help");
            System.exit(NOT_STARTED);
        }
        Path home = jmeterHome();
        if (home == null) {
            System.err.println("Not started: put this jar in JMeter's lib/ext folder, or set JMETER_HOME.");
            System.exit(NOT_STARTED);
        }
        List<String> options = Arrays.asList(args).subList(1, args.length);
        System.setProperty("java.awt.headless", "true");
        System.setProperty("jmeter.home", home.toString());
        int log = options.indexOf("-j");
        System.setProperty("jmeter.logfile", log >= 0 && log + 1 < options.size() ? options.get(log + 1) : "jmeter.log");
        if (System.getProperty("log4j2.configurationFile") == null) {
            System.setProperty("log4j2.configurationFile", home.resolve("bin/log4j2.xml").toUri().toString());
        }
        JMeterClasses loader = jmeterClasses(home);
        Thread.currentThread().setContextClassLoader(loader);
        try {
            Object code = loader.loadClass("org.qainsights.jmeter.ai.chaos.cli.ChaosCommand")
                    .getMethod("run", Path.class, List.class, Consumer.class)
                    .invoke(null, home, List.copyOf(options), (Consumer<URL>) loader::addURL);
            System.exit((Integer) code);
        } catch (InvocationTargetException e) {
            e.getCause().printStackTrace();
            System.exit(NOT_STARTED);
        }
    }

    private static Path jmeterHome() throws URISyntaxException {
        Path jar = Path.of(CommandLine.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Path ext = jar.toAbsolutePath().normalize().getParent();
        if (ext.endsWith(Path.of("lib", "ext")) && isJMeter(ext.getParent().getParent())) {
            return ext.getParent().getParent();
        }
        String configured = System.getenv("JMETER_HOME");
        Path home = configured == null || configured.isBlank() ? null : Path.of(configured).toAbsolutePath().normalize();
        return home != null && isJMeter(home) ? home : null;
    }

    private static boolean isJMeter(Path home) {
        return Files.isRegularFile(home.resolve("bin/ApacheJMeter.jar"));
    }

    /** The same jars JMeter's own launcher uses, with JMeter told about them for its class scans. */
    private static JMeterClasses jmeterClasses(Path home) throws IOException, URISyntaxException {
        Path self = Path.of(CommandLine.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        List<Path> jars = new ArrayList<>(List.of(home.resolve("bin/ApacheJMeter.jar")));
        for (String folder : List.of("lib", "lib/ext", "lib/junit")) {
            if (Files.isDirectory(home.resolve(folder))) {
                try (DirectoryStream<Path> found = Files.newDirectoryStream(home.resolve(folder), "*.jar")) {
                    for (Path jar : found) {
                        // Another version there must not run instead of the one that was started.
                        if (!isFeatherWand(jar)) {
                            jars.add(jar);
                        }
                    }
                }
            }
        }
        jars.add(self);
        List<URL> urls = new ArrayList<>();
        for (Path jar : jars) {
            urls.add(jar.toUri().toURL());
        }
        System.setProperty("java.class.path", String.join(File.pathSeparator, jars.stream().map(Path::toString).toList()));
        return new JMeterClasses(urls.toArray(URL[]::new));
    }

    /** Looks inside, as the file may have been renamed. */
    private static boolean isFeatherWand(Path jar) {
        try (ZipFile file = new ZipFile(jar.toFile())) {
            return file.getEntry("org/qainsights/jmeter/ai/gui/AiMenuItem.class") != null;
        } catch (IOException e) {
            return false;
        }
    }

    /** Can take more jars later, as test plans and JMeter properties may name their own. */
    private static final class JMeterClasses extends URLClassLoader {
        JMeterClasses(URL[] urls) {
            super(urls, ClassLoader.getPlatformClassLoader());
        }

        @Override
        protected void addURL(URL url) {
            super.addURL(url);
        }
    }
}

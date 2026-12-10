package org.qainsights.jmeter.ai.agent.jmeter;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.TreeSet;

import org.apache.jmeter.config.Argument;
import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.java.sampler.JavaSampler;
import org.apache.jmeter.protocol.java.sampler.JavaSamplerClient;
import org.apache.jmeter.protocol.java.test.JavaTest;
import org.apache.jmeter.protocol.java.test.SleepTest;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.util.JMeterUtils;
import org.apache.jorphan.reflect.ClassFinder;

public final class JavaSamplerClients {
    public static final String DEFAULT_CLIENT = JavaTest.class.getName();
    public static final String TEST_PLAN_CLASSPATH = "TestPlan.user_define_classpath";

    @FunctionalInterface
    public interface Configurator {
        void configure(JMeterTreeNode node, JavaSampler sampler, String classname);
    }

    private JavaSamplerClients() {
    }

    public static boolean isClientConfigurationProperty(Object property) {
        return property instanceof String key && (JavaSampler.CLASSNAME.equalsIgnoreCase(key.trim())
                || TEST_PLAN_CLASSPATH.equalsIgnoreCase(key.trim())
                || "TestPlan.user_classpath".equalsIgnoreCase(key.trim()));
    }

    public static List<String> list(JMeterTreeNode node) throws IOException {
        String[] paths = planPaths(node);
        try (URLClassLoader loader = loader(paths)) {
            TreeSet<String> clients = new TreeSet<>(List.of(DEFAULT_CLIENT, SleepTest.class.getName()));
            var providers = ServiceLoader.load(JavaSamplerClient.class, loader).stream().iterator();
            while (true) {
                try {
                    if (!providers.hasNext()) {
                        break;
                    }
                    String candidate = providers.next().type().getName();
                    if (loadable(candidate, loader)) {
                        clients.add(candidate);
                    }
                } catch (ServiceConfigurationError | LinkageError ignored) {
                    // An invalid provider need not prevent discovery of other clients.
                }
            }
            try (var ignored = ClassFinder.skipJarsWithJmeterSkipClassScanningAttribute()) {
                clients.addAll(ClassFinder.findClasses(JMeterUtils.getSearchPaths(), name -> loadable(name, loader)));
            }
            // ClassFinder computes loose class names relative to the absolute directory path.
            String[] absolutePaths = Arrays.stream(paths).map(path -> new File(path).getAbsolutePath())
                    .toArray(String[]::new);
            clients.addAll(ClassFinder.findClasses(absolutePaths, name -> loadable(name, loader)));
            return List.copyOf(clients);
        }
    }

    public static void configure(JMeterTreeNode node, JavaSampler sampler, String classname) {
        configure(sampler, classname, planPaths(node));
    }

    static void configure(JavaSampler sampler, String classname, String[] paths) {
        String name = classname.trim();
        Arguments merged;
        try (URLClassLoader loader = loader(paths)) {
            Constructor<? extends JavaSamplerClient> constructor = clientConstructor(name, loader);
            Thread thread = Thread.currentThread();
            ClassLoader previous = thread.getContextClassLoader();
            thread.setContextClassLoader(loader);
            try {
                Arguments defaults = constructor.newInstance().getDefaultParameters();
                merged = defaults == null ? new Arguments() : (Arguments) defaults.clone();
                Arguments existing = sampler.getArguments();
                Map<String, String> overrides = existing == null ? Map.of() : existing.getArgumentsAsMap();
                for (int i = 0; i < merged.getArgumentCount(); i++) {
                    Argument argument = merged.getArgument(i);
                    if (overrides.containsKey(argument.getName())) {
                        argument.setValue(overrides.get(argument.getName()));
                    }
                }
            } finally {
                thread.setContextClassLoader(previous);
            }
        } catch (ClassNotFoundException e) {
            throw missing(name);
        } catch (ReflectiveOperationException | IOException | LinkageError | RuntimeException e) {
            if (e instanceof InvalidClientException invalid) {
                throw invalid;
            }
            throw invalid("Could not load Java Request client '" + name + "' or read its defaults ("
                    + e.getClass().getSimpleName() + "). Check the client JAR and its dependencies.");
        }
        sampler.setClassname(name);
        sampler.setArguments(merged);
    }

    public static void validate(JMeterTreeNode node, String classname) {
        validate(classname, planPaths(node));
    }

    static void validate(String classname, String[] paths) {
        String name = classname.trim();
        try (URLClassLoader loader = loader(paths)) {
            clientConstructor(name, loader);
        } catch (ClassNotFoundException e) {
            throw missing(name);
        } catch (IOException | LinkageError | SecurityException e) {
            throw invalid("Could not load Java Request client '" + name + "'. Check the client JAR and its dependencies.");
        }
    }

    private static InvalidClientException missing(String name) {
        return invalid("Java Request client '" + name + "' is not on JMeter's classpath.");
    }

    static boolean loadable(String name, TestPlan plan) {
        return loadable(name, plan.getTestPlanClasspathArray());
    }

    static boolean loadable(String name, String[] paths) {
        try (URLClassLoader loader = loader(paths)) {
            return loadable(name, loader);
        } catch (IOException e) {
            return false;
        }
    }

    private static boolean loadable(String name, ClassLoader loader) {
        try {
            clientConstructor(name, loader);
            return true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return false;
        }
    }

    private static Constructor<? extends JavaSamplerClient> clientConstructor(String name, ClassLoader loader)
            throws ClassNotFoundException {
        Class<?> type = Class.forName(name, false, loader);
        if (!JavaSamplerClient.class.isAssignableFrom(type)) {
            throw invalid("'" + name + "' does not implement JavaSamplerClient.");
        }
        if (Modifier.isAbstract(type.getModifiers()) || !Modifier.isPublic(type.getModifiers())) {
            throw invalid("Java Request client '" + name + "' must be public and concrete.");
        }
        try {
            return type.asSubclass(JavaSamplerClient.class).getConstructor();
        } catch (NoSuchMethodException e) {
            throw invalid("Java Request client '" + name + "' needs a public no-arg constructor.");
        }
    }

    private static String[] planPaths(JMeterTreeNode node) {
        if (node != null && node.getRoot() instanceof JMeterTreeNode root) {
            for (int i = 0; i < root.getChildCount(); i++) {
                if (root.getChildAt(i) instanceof JMeterTreeNode child && child.getTestElement() instanceof TestPlan plan) {
                    return plan.getTestPlanClasspathArray();
                }
            }
            if (root.getTestElement() instanceof TestPlan plan) {
                return plan.getTestPlanClasspathArray();
            }
        }
        return new String[0];
    }

    // Mirror NewDriver.addURL's directory expansion without changing the JVM loader during discovery or staging.
    static URLClassLoader loader(String[] paths) throws IOException {
        List<URL> urls = new ArrayList<>();
        for (String path : paths) {
            File file = new File(path);
            if (!file.exists()) {
                continue;
            }
            urls.add(file.toURI().toURL());
            File[] jars = file.listFiles(entry -> entry.getName().endsWith(".jar") && entry.isFile()
                    && entry.canRead());
            if (jars != null) {
                for (File jar : jars) {
                    urls.add(jar.toURI().toURL());
                }
            }
        }
        ClassLoader parent = Thread.currentThread().getContextClassLoader();
        return new URLClassLoader(urls.toArray(URL[]::new),
                parent == null ? JavaSamplerClient.class.getClassLoader() : parent);
    }

    private static InvalidClientException invalid(String reason) {
        return new InvalidClientException(reason + " Use list_java_sampler_clients. For a custom client, ask for "
                + "the trusted JAR path, add it to Test Plan > Add directory or jar to classpath ("
                + TEST_PLAN_CLASSPATH + "), then validate again; new plan entries do not need a restart. "
                + "Alternatively install into lib/ext or search_paths and restart JMeter. If replacing an already-loaded "
                + "class, restart JMeter. Do not switch to JavaTest, SleepTest or JSR223 without user consent.");
    }

    public static final class InvalidClientException extends IllegalArgumentException {
        private InvalidClientException(String message) {
            super(message);
        }
    }
}

package org.qainsights.jmeter.ai.agent.jmeter;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.config.CSVDataSet;
import org.apache.jmeter.config.ConfigTestElement;
import org.apache.jmeter.config.RandomVariableConfig;
import org.apache.jmeter.control.Controller;
import org.apache.jmeter.control.ModuleController;
import org.apache.jmeter.control.ReplaceableController;
import org.apache.jmeter.control.TestFragmentController;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.modifiers.CounterConfig;
import org.apache.jmeter.modifiers.UserParameters;
import org.apache.jmeter.engine.util.ConfigMergabilityIndicator;
import org.apache.jmeter.engine.util.NoConfigMerge;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerBase;
import org.apache.jmeter.protocol.java.sampler.JavaSampler;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.apache.jmeter.testelement.property.MultiProperty;
import org.apache.jmeter.threads.AbstractThreadGroup;
import org.apache.jmeter.visualizers.backend.BackendListener;
import org.apache.jmeter.visualizers.backend.BackendListenerClient;
import org.apache.jorphan.collections.HashTree;
import org.apache.jorphan.collections.ListedHashTree;

/** Read-only, static checks. Never evaluate a JMeter expression or instantiate a plugin client. */
public final class PlanReadiness {
    private static final Pattern VARIABLE = Pattern.compile("(?<!\\\\)\\$\\{([\\p{L}\\p{N}_. -]+)}");
    private static final String JDBC_POOL = "org.apache.jmeter.protocol.jdbc.config.DataSourceElement";
    private static final String JDBC_REQUEST = "org.apache.jmeter.protocol.jdbc.sampler.JDBCSampler";
    private static final Pattern EXTRACTOR_SUFFIX = Pattern.compile("(?:matchNr|ALL|\\d+(?:_g\\d+)?|g\\d+)");
    private static final Set<String> BUILT_INS = Set.of("START.MS", "START.YMD", "START.HMS", "TESTSTART.MS",
            "JMeterThread.last_sample_ok", "JMeterThread.pack", "JMeterThread.tmp_sample_result");
    private static final List<String> EXTRACTOR_NAMES = List.of("RegexExtractor.refname", "XPathExtractor.refname",
            "XPathExtractor2.refname", "BoundaryExtractor.refname", "HtmlExtractor.refname",
            "JSONPostProcessor.referenceNames", "JMESExtractor.referenceName");

    public record Result(List<String> blockers, List<String> warnings) {
        public Result {
            blockers = List.copyOf(blockers);
            warnings = List.copyOf(warnings);
        }

        public String blockedMessage() {
            return "Test not started. Fix the following:\n- " + String.join("\n- ", blockers) + warningText();
        }

        public String warningText() {
            return formatWarnings(warnings);
        }
    }

    public static String formatWarnings(Collection<String> warnings) {
        return warnings.isEmpty() ? "" : "\nReadiness warnings:\n- " + String.join("\n- ", warnings);
    }

    private record Node(Object key, TestElement element, List<Node> children) {
        boolean enabled() {
            return element.isEnabled();
        }
    }

    private record Dependency(String path, String name) { }
    private record Reference(String path, String name, Node threadGroup) { }

    private final Map<List<String>, Node> moduleTargets = new HashMap<>();
    private final Map<Object, Node> attachedTargets = new IdentityHashMap<>();
    private final Set<String> blockers = new LinkedHashSet<>();
    private final Set<String> warnings = new LinkedHashSet<>();
    private final Set<String> poolNames = new LinkedHashSet<>();
    private final Set<String> globalVariables = new LinkedHashSet<>();
    private final Map<Node, Set<String>> threadVariables = new HashMap<>();
    private final List<Dependency> jdbcRequests = new ArrayList<>();
    private final Set<Reference> references = new LinkedHashSet<>();
    private boolean hasExternalSubtree;

    private PlanReadiness() { }

    public static Result inspect(HashTree tree) {
        List<Node> roots = nodes(tree);
        PlanReadiness check = new PlanReadiness();
        check.indexTargets(roots, List.of());
        check.walk(roots, "", null, null, new ArrayDeque<>(), new ArrayDeque<>());
        check.checkDependencies();
        return new Result(new ArrayList<>(check.blockers), new ArrayList<>(check.warnings));
    }

    public static Result inspect(JMeterTreeNode root) {
        HashTree tree = new ListedHashTree();
        if (root.getTestElement() instanceof TestPlan) {
            copyBranch(root, tree);
        } else {
            for (int i = 0; i < root.getChildCount(); i++) {
                JMeterTreeNode child = (JMeterTreeNode) root.getChildAt(i);
                if (child.getTestElement() instanceof TestPlan) {
                    copyBranch(child, tree);
                }
            }
        }
        return inspect(tree);
    }

    private static void copyBranch(JMeterTreeNode node, HashTree parent) {
        HashTree children = parent.add(node);
        for (int i = 0; i < node.getChildCount(); i++) {
            copyBranch((JMeterTreeNode) node.getChildAt(i), children);
        }
    }

    static Result requireReady(HashTree tree) {
        Result result = inspect(tree);
        if (!result.blockers().isEmpty()) {
            throw new TestPlanRunner.TestExecutionException(result.blockedMessage());
        }
        return result;
    }

    private static List<Node> nodes(HashTree tree) {
        List<Node> result = new ArrayList<>();
        if (tree != null) {
            for (Object key : tree.list()) {
                TestElement element = key instanceof JMeterTreeNode node ? node.getTestElement()
                        : key instanceof TestElement testElement ? testElement : null;
                if (element != null) {
                    result.add(new Node(key, element, nodes(tree.getTree(key))));
                }
            }
        }
        return result;
    }

    private void indexTargets(List<Node> level, List<String> parent) {
        for (Node node : level) {
            if (node.element() instanceof ModuleController) {
                continue;
            }
            List<String> path = new ArrayList<>(parent);
            path.add(node.element().getName());
            if (node.element() instanceof Controller) {
                moduleTargets.put(path, node);
                attachedTargets.put(node.key(), node);
            }
            indexTargets(node.children(), path);
        }
    }

    private void walk(List<Node> level, String parent, TestPlan plan, Node threadGroup,
                      Deque<List<ConfigTestElement>> scopes, Deque<Node> activeModules) {
        for (Node node : level) {
            String path = parent.isEmpty() ? node.element().getName() : parent + " / " + node.element().getName();
            if (!node.enabled()) {
                if (!node.children().isEmpty() && !(node.element() instanceof TestFragmentController)) {
                    warnings.add(path + ": Disabled; its children won't run here. Enable it if they should run.");
                }
                continue;
            }
            if (!(node.element() instanceof TestFragmentController)) {
                visit(node, path, plan, threadGroup, scopes, activeModules);
            }
        }
    }

    private void visit(Node node, String path, TestPlan plan, Node threadGroup,
                       Deque<List<ConfigTestElement>> scopes, Deque<Node> activeModules) {
        TestElement element = node.element();
        if (element instanceof TestPlan testPlan) {
            plan = testPlan;
            if (testPlan.getUserDefinedVariablesAsProperty().getObjectValue() instanceof Arguments arguments
                    && arguments.getArguments() != null) {
                globalVariables.addAll(arguments.getArgumentsAsMap().keySet());
            }
        }
        if (element instanceof AbstractThreadGroup) {
            threadGroup = node;
        }
        collectVariables(element, path, threadGroup);
        if (element instanceof ModuleController module) {
            Node target = moduleTarget(module);
            if (target == null || activeModules.contains(target)) {
                blockers.add(path + ": Module Controller target is missing or recursive. Select an existing controller "
                        + "or Test Fragment that doesn't reference this module.");
            } else {
                // JMeter enables the referenced root even when disabled in its original location.
                activeModules.push(target);
                visit(target, path + " / " + target.element().getName(), plan, threadGroup, scopes, activeModules);
                activeModules.pop();
            }
            return;
        }
        if (element instanceof ReplaceableController) {
            hasExternalSubtree = true;
            warnings.add(path + ": Readiness can't inspect this controller's external subtree. Check the referenced plan.");
            return;
        }
        scopes.push(node.children().stream().filter(Node::enabled).map(Node::element)
                .filter(ConfigTestElement.class::isInstance).map(ConfigTestElement.class::cast).toList());
        if (element instanceof HTTPSamplerBase http) {
            checkHttp(http, scopes, path);
        } else if (JDBC_POOL.equals(element.getClass().getName())) {
            String name = element.getPropertyAsString("dataSource");
            if (name.isBlank()) {
                blockers.add(path + ": Set the JDBC Connection Configuration's pool name.");
            } else {
                poolNames.add(name);
            }
        } else if (JDBC_REQUEST.equals(element.getClass().getName())) {
            jdbcRequests.add(new Dependency(path, effective(element, "dataSource", scopes,
                    ((ConfigMergabilityIndicator) element)::applies)));
        } else if (element instanceof JavaSampler java) {
            String name = effective(java, JavaSampler.CLASSNAME, scopes, java::applies);
            if (canCheckClient(name, path, "Java Request")) {
                try {
                    JavaSamplerClients.validate(name, plan == null ? new String[0] : plan.getTestPlanClasspathArray());
                } catch (JavaSamplerClients.InvalidClientException e) {
                    blockers.add(path + ": " + e.getMessage());
                }
            }
        } else if (element instanceof BackendListener backend) {
            String name = backend.getClassname();
            if (canCheckClient(name, path, "Backend Listener")
                    && !backendClientLoadable(name, plan == null ? new String[0] : plan.getTestPlanClasspathArray())) {
                blockers.add(path + ": Backend Listener client can't load. Select an installed public "
                        + "BackendListenerClient with a public no-argument constructor, or install its JAR and "
                        + "dependencies in JMeter and restart.");
            }
        }
        walk(node.children(), path, plan, threadGroup, scopes, activeModules);
        scopes.pop();
    }

    private Node moduleTarget(ModuleController module) {
        // A nonempty replacement means the selection is already cached, so the getter won't resolve or change it.
        if (!module.getReplacementSubTree().isEmpty()) {
            JMeterTreeNode cached = module.getSelectedNode();
            Node attached = attachedTargets.get(cached);
            if (attached == null) {
                attached = attachedTargets.get(cached.getTestElement());
            }
            if (attached != null) {
                return attached;
            }
        }
        List<?> savedPath = module.getNodePath();
        return savedPath == null || savedPath.size() < 2 ? null
                : moduleTargets.get(savedPath.subList(1, savedPath.size()).stream().map(Object::toString).toList());
    }

    private void checkHttp(HTTPSamplerBase sampler, Deque<List<ConfigTestElement>> scopes, String path) {
        String domain = effective(sampler, HTTPSamplerBase.DOMAIN, scopes, sampler::applies);
        String protocol = effective(sampler, HTTPSamplerBase.PROTOCOL, scopes, sampler::applies);
        String requestPath = effective(sampler, HTTPSamplerBase.PATH, scopes, sampler::applies);
        if (!domain.isBlank() || "file".equalsIgnoreCase(protocol)
                || requestPath.startsWith("http://") || requestPath.startsWith("https://")) {
            return;
        }
        String fix = path + ": Set the HTTP Server Name or IP on the request or in an enabled HTTP Request Defaults in scope.";
        if (dynamic(protocol) || dynamic(requestPath)) {
            warnings.add(path + ": HTTP domain is blank; verify that the expression supplies a complete URL "
                    + "or resolves to the file protocol.");
        } else {
            blockers.add(fix);
        }
    }

    private static String effective(TestElement element, String key, Deque<List<ConfigTestElement>> scopes,
                                    Predicate<ConfigTestElement> applies) {
        String value = element.getPropertyAsString(key);
        if (!value.isEmpty()) {
            return value;
        }
        return scopes.stream().flatMap(List::stream).filter(config -> !(config instanceof NoConfigMerge)).filter(applies)
                .map(config -> config.getPropertyAsString(key)).filter(v -> !v.isEmpty()).findFirst().orElse("");
    }

    private boolean canCheckClient(String name, String path, String type) {
        if (dynamic(name)) {
            warnings.add(path + ": " + type + " client is an expression. Verify it resolves to an installed class.");
            return false;
        }
        return true;
    }

    private static boolean backendClientLoadable(String name, String[] paths) {
        try (var loader = JavaSamplerClients.loader(paths)) {
            Class<?> client = Class.forName(name.trim(), false, loader);
            client.getConstructor();
            return BackendListenerClient.class.isAssignableFrom(client) && Modifier.isPublic(client.getModifiers())
                    && !Modifier.isAbstract(client.getModifiers());
        } catch (ReflectiveOperationException | IOException | LinkageError | SecurityException e) {
            return false;
        }
    }

    private void collectVariables(TestElement element, String path, Node threadGroup) {
        if (element instanceof Arguments arguments && arguments.getArguments() != null) {
            globalVariables.addAll(arguments.getArgumentsAsMap().keySet());
        }
        Set<String> local = threadVariables.computeIfAbsent(threadGroup, ignored -> new LinkedHashSet<>());
        if (element instanceof UserParameters parameters) {
            parameters.getNames().forEach(name -> local.add(name.getStringValue()));
        } else if (element instanceof CSVDataSet || JDBC_REQUEST.equals(element.getClass().getName())) {
            addNames(local, element.getPropertyAsString("variableNames"), ",");
        } else if (element instanceof RandomVariableConfig) {
            addNames(local, element.getPropertyAsString("variableName"), ",");
        } else if (element instanceof CounterConfig counter) {
            addNames(local, counter.getVarName(), ",");
        }
        for (String property : EXTRACTOR_NAMES) {
            addNames(local, element.getPropertyAsString(property), ";");
        }
        element.propertyIterator().forEachRemaining(property -> collectReferences(property, path, threadGroup));
    }

    private static void addNames(Set<String> into, String names, String separator) {
        for (String name : names.split(separator)) {
            if (!name.isBlank() && !dynamic(name)) {
                into.add(name.trim());
            }
        }
    }

    private void collectReferences(JMeterProperty property, String path, Node threadGroup) {
        if (property instanceof MultiProperty children) {
            children.forEach(child -> collectReferences(child, path, threadGroup));
        } else if (!TestElement.NAME.equals(property.getName()) && !TestElement.COMMENTS.equals(property.getName())) {
            var matcher = VARIABLE.matcher(property.getStringValue());
            while (matcher.find()) {
                if (!matcher.group(1).isBlank()) {
                    references.add(new Reference(path, matcher.group(1), threadGroup));
                }
            }
        }
    }

    private void checkDependencies() {
        // JMeter registers JDBC pools in the engine's variables before starting any thread group.
        boolean dynamicPools = poolNames.stream().anyMatch(PlanReadiness::dynamic);
        for (Dependency request : jdbcRequests) {
            String name = request.name();
            if (!name.isBlank() && poolNames.contains(name) && !dynamic(name)) {
                continue;
            }
            if (!name.isBlank() && (dynamicPools || hasExternalSubtree || dynamic(name) && !poolNames.isEmpty())) {
                warnings.add(request.path() + ": Verify the JDBC pool name matches an enabled JDBC Connection "
                        + "Configuration at run time.");
            } else {
                blockers.add(request.path() + ": " + (name.isBlank()
                        ? "Set the JDBC Request pool name to match an enabled JDBC Connection Configuration."
                        : "No enabled JDBC Connection Configuration matches this JDBC Request's pool name. "
                                + "Add a matching configuration or select an existing pool."));
            }
        }
        for (Reference reference : references) {
            String name = reference.name();
            if (!BUILT_INS.contains(name) && !globalVariables.contains(name) && !defined(name, null)
                    && !defined(name, reference.threadGroup())) {
                warnings.add(reference.path() + ": No extractor or configuration in this plan was found for ${"
                        + name + "}. Define it or verify it is supplied at run time.");
            }
        }
    }

    private boolean defined(String name, Node group) {
        return threadVariables.getOrDefault(group, Set.of()).stream().anyMatch(base -> name.equals(base)
                || name.startsWith(base + "_") && EXTRACTOR_SUFFIX.matcher(name.substring(base.length() + 1)).matches());
    }

    private static boolean dynamic(String value) {
        return value.contains("${");
    }
}

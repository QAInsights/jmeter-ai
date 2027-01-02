package org.qainsights.jmeter.ai.agent.jmeter;

import org.apache.jmeter.config.ConfigTestElement;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.testelement.TestPlan;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link ElementIdResolver}. Uses real {@link JMeterTreeNode}s
 * wrapping lightweight {@link ConfigTestElement}s (no running JMeter needed).
 */
class ElementIdResolverTest {

    private ElementIdResolver resolver;
    private JMeterTreeNode root;
    private JMeterTreeNode threadGroup;
    private JMeterTreeNode http1;
    private JMeterTreeNode http2;
    private JMeterTreeNode timer;

    private static JMeterTreeNode node(String name) {
        ConfigTestElement element = new ConfigTestElement();
        element.setName(name);
        return new JMeterTreeNode(element, null);
    }

    @BeforeEach
    void setUp() {
        resolver = new ElementIdResolver();
        root = node("Test Plan");
        threadGroup = node("Thread Group");
        http1 = node("HTTP Request");
        http2 = node("HTTP Request");
        timer = node("Constant Timer");
        root.add(threadGroup);
        threadGroup.add(http1);
        threadGroup.add(http2);
        threadGroup.add(timer);
        // Mirror JMeter's live tree: the real Test Plan is the child of an internal
        // wrapper root, which the resolver treats as the (excluded) origin.
        JMeterTreeNode wrapperRoot = new JMeterTreeNode();
        wrapperRoot.add(root);
    }

    @Test
    void idOf_rootIsJustItsName() {
        assertEquals("Test Plan", resolver.idOf(root));
    }

    @Test
    void idOf_buildsNestedPath() {
        assertEquals("Test Plan/Thread Group", resolver.idOf(threadGroup));
    }

    @Test
    void idOf_uniqueSibling_hasNoIndexSuffix() {
        assertEquals("Test Plan/Thread Group/Constant Timer", resolver.idOf(timer));
    }

    @Test
    void idOf_duplicateSiblings_getOneBasedIndices() {
        assertEquals("Test Plan/Thread Group/HTTP Request[1]", resolver.idOf(http1));
        assertEquals("Test Plan/Thread Group/HTTP Request[2]", resolver.idOf(http2));
    }

    @Test
    void idOf_nullOrElementlessNode_returnsNull() {
        assertNull(resolver.idOf(null));
        assertNull(resolver.idOf(new JMeterTreeNode()));
    }

    @Test
    void resolve_roundTripsEveryNode() {
        for (JMeterTreeNode n : new JMeterTreeNode[]{root, threadGroup, http1, http2, timer}) {
            assertSame(n, resolver.resolve(root, resolver.idOf(n)));
        }
    }

    @Test
    void resolve_unknownId_returnsNull() {
        assertNull(resolver.resolve(root, "Test Plan/Nope"));
    }

    @Test
    void resolve_acceptsCopiedIdsWithCanonicalIndices() {
        assertSame(http2, resolver.resolve(root, "  id= /Test Plan/Thread Group/HTTP Request[2]/  "));
        assertNull(resolver.resolve(root, "Test Plan/Thread Group/Constant Timer[1]"));
        assertNull(resolver.resolve(root, "Test Plan/Thread Group/Constant Timer[2]"));
        assertNull(resolver.resolve(root, " id=/// "));
    }

    @Test
    void resolve_rejectsStaleFirstIndexAfterItsSiblingIsDeleted() {
        TestPlan plan = new TestPlan();
        plan.setName("Test Plan");
        root.setUserObject(plan);
        JMeterTreeNode wrapper = (JMeterTreeNode) root.getParent();
        String oldId = resolver.idOf(http1);
        assertSame(http1, resolver.resolve(wrapper, oldId));

        threadGroup.remove(http1);

        assertNull(resolver.resolve(wrapper, oldId));
        assertNull(resolver.resolve(wrapper, "Thread Group/HTTP Request[1]"));
        assertSame(http2, resolver.resolve(wrapper, resolver.idOf(http2)));
    }

    @Test
    void resolve_preservesLiteralTrailingSlashInCopiedId() {
        JMeterTreeNode withoutSlash = node("GET /api");
        JMeterTreeNode withSlash = node("GET /api/");
        threadGroup.add(withoutSlash);
        threadGroup.add(withSlash);

        assertSame(withSlash, resolver.resolve(root, "  id=" + resolver.idOf(withSlash) + "  "));
        assertSame(withoutSlash, resolver.resolve(root, "id=" + resolver.idOf(withoutSlash)));
    }

    @Test
    void resolve_relativePathRequiresASoleTestPlanAndUnambiguousSegments() {
        TestPlan plan = new TestPlan();
        plan.setName("Renamed Plan");
        root.setUserObject(plan);
        JMeterTreeNode wrapper = (JMeterTreeNode) root.getParent();

        assertSame(http2, resolver.resolve(wrapper, "Thread Group/HTTP Request[2]"));
        assertNull(resolver.resolve(wrapper, "Thread Group/HTTP Request"));
        assertNull(resolver.resolve(wrapper, "Renamed Plan/Thread Group/HTTP Request"));
        wrapper.add(node("Other"));
        assertNull(resolver.resolve(wrapper, "Thread Group/HTTP Request[2]"));
    }

    @Test
    void resolve_canonicalIdCollisionDoesNotPickAChild() {
        threadGroup.add(node("HTTP Request[1]"));
        assertNull(resolver.resolve(root, resolver.idOf(http1)));
        assertNull(resolver.resolve(root, "id=" + resolver.idOf(http1)));
        assertSame(http2, resolver.resolve(root, resolver.idOf(http2)));
    }

    @Test
    void resolve_relativeIdMatchesWholeCanonicalPathAndRejectsCollisions() {
        TestPlan plan = new TestPlan();
        plan.setName("Renamed Plan");
        root.setUserObject(plan);
        JMeterTreeNode wrapper = (JMeterTreeNode) root.getParent();
        JMeterTreeNode withSlash = node("GET /api/");
        JMeterTreeNode withoutSlash = node("GET /api");
        threadGroup.add(withoutSlash);
        threadGroup.add(withSlash);

        assertSame(withSlash, resolver.resolve(wrapper, " id=Thread Group/GET /api/ "));
        assertSame(withoutSlash, resolver.resolve(wrapper, "/Thread Group/GET /api/"));
        root.add(node("Thread Group/GET /api/"));
        assertNull(resolver.resolve(wrapper, "id=Thread Group/GET /api/"));
    }

    @Test
    void resolve_nullArguments_returnNull() {
        assertNull(resolver.resolve(null, "Test Plan"));
        assertNull(resolver.resolve(root, null));
        assertNull(resolver.resolve(root, ""));
    }
}

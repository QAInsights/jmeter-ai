package org.qainsights.jmeter.ai.chaos.cli;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.apache.jmeter.JMeter;
import org.apache.jmeter.control.ReplaceableController;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.reporters.ResultCollector;
import org.apache.jmeter.save.SaveService;
import org.apache.jmeter.services.FileServer;
import org.apache.jmeter.threads.RemoteThreadsListenerTestElement;
import org.apache.jorphan.collections.HashTree;
import org.apache.jorphan.collections.SearchByClass;
import org.qainsights.jmeter.ai.chaos.ChaosException;

/** Reads a JMX file into the tree that {@code jmeter -n} would run. */
final class PlanFile {

    private PlanFile() {
    }

    /** @param results file for the results, or null */
    static HashTree load(Path file, Path results) {
        try {
            FileServer.getFileServer().setBaseForScript(file.toFile().getAbsoluteFile());
            HashTree saved = SaveService.loadTree(file.toFile());
            resolveModuleControllers(saved);
            HashTree plan = JMeter.convertSubTree(saved, true);
            Object root = plan.getArray()[0];
            if (results != null) {
                if (Files.exists(results) && Files.size(results) > 0) {
                    throw new ChaosException("The results file " + results + " already exists. Use another -l file.");
                }
                ResultCollector collector = new ResultCollector();
                collector.setFilename(results.toString());
                plan.add(root, collector);
            }
            plan.add(root, new RemoteThreadsListenerTestElement());
            return plan;
        } catch (IOException | IllegalArgumentException e) {
            throw new ChaosException("The test plan " + file + " could not be read: " + e.getMessage(), e);
        }
    }

    @SuppressWarnings("deprecation") // The other constructors need a display.
    private static void resolveModuleControllers(HashTree plan) {
        JMeterTreeModel model = new JMeterTreeModel(new Object());
        JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
        try {
            model.addSubTree(plan, root);
        } catch (org.apache.jmeter.exceptions.IllegalUserActionException e) {
            throw new IllegalArgumentException(e.getMessage(), e);
        }
        SearchByClass<ReplaceableController> controllers = new SearchByClass<>(ReplaceableController.class);
        plan.traverse(controllers);
        controllers.getSearchResults().forEach(controller -> controller.resolveReplacementSubTree(root));
    }
}

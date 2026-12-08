package org.qainsights.jmeter.ai.fix;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.SwingUtilities;

import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.sampler.DebugSampler;
import org.apache.jmeter.save.SaveService;
import org.apache.jmeter.services.FileServer;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.util.JMeterUtils;
import org.apache.jorphan.collections.HashTree;
import org.apache.jorphan.collections.ListedHashTree;
import org.apache.jmeter.exceptions.IllegalUserActionException;
import org.qainsights.jmeter.ai.agent.jmeter.ElementLoader;
import org.qainsights.jmeter.ai.service.session.TestPlanContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PlanBackupTest {
    @TempDir
    Path directory;

    private String originalBaseDirectory;
    private String priorBaseDirectory;

    @Test
    void roundRollbackKeepsTheUnsavedPlanIdentityAcrossRootReplacement() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var gui = mock(GuiPackage.class);
            var original = new JMeterTreeModel();
            ((JMeterTreeNode) original.getTestPlan().getArray()[0]).setName("Checkout");
            when(gui.getTreeModel()).thenReturn(original);
            try (var lookup = mockStatic(GuiPackage.class)) {
                lookup.when(GuiPackage::getInstance).thenReturn(gui);
                var plan = TestPlanContext.currentForRun();
                var replacement = new JMeterTreeModel();
                ((JMeterTreeNode) replacement.getTestPlan().getArray()[0]).setName("Checkout");
                ElementLoader loader = new ElementLoader() {
                    @Override public void validate(File file) { }
                    @Override public boolean load(File file) {
                        when(gui.getTreeModel()).thenReturn(replacement);
                        assertNotEquals(plan.key(), TestPlanContext.currentForRun().key());
                        return true;
                    }
                };
                var backups = new PlanBackup(loader, directory,
                        (tree, file) -> Files.writeString(file.toPath(), "plan"));
                backups.restore(backups.roundBackup());
                assertSame(replacement, gui.getTreeModel());
                assertEquals(plan, TestPlanContext.currentForRun());
            }
        });
    }

    @BeforeAll
    static void initSaveService() throws Exception {
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties("nonexistent.properties");
        }
        SaveService.loadProperties();
    }

    @AfterEach
    void restoreFileServerBaseDirectory() {
        if (priorBaseDirectory != null) {
            FileServer.getFileServer().setBasedir(priorBaseDirectory);
        }
    }

    @Test
    void backupHashMatchesSerializedPlanAndDetectsSiblingOrderAndSensitiveChanges() {
        var first = new DebugSampler();
        first.setName("First");
        first.setProperty("credentials.password", "first-placeholder");
        var second = new DebugSampler();
        second.setName("Second");
        var original = new ListedHashTree();
        var root = new TestPlan("Test Plan");
        original.add(root).add(first);
        original.getTree(root).add(second);
        PlanBackup backups = new PlanBackup(() -> original, f -> true, directory);
        File backup = backups.backup();
        try {
            String originalHash = PlanBackup.backupTreeHash(backup);
            assertEquals(PlanBackup.treeHash(original), originalHash);
            var reversed = new ListedHashTree();
            reversed.add(root).add(second);
            reversed.getTree(root).add(first);
            assertNotEquals(originalHash, PlanBackup.treeHash(reversed));
            first.setProperty("credentials.password", "changed-placeholder");
            assertNotEquals(originalHash, PlanBackup.treeHash(original));
        } finally {
            backups.unpin(backup);
        }
    }

    @Test
    void restoreResetsFileServerBaseDirectoryCapturedAtBackup() throws Exception {
        Path originalBase = Files.createDirectories(directory.resolve("original-base"));
        originalBaseDirectory = originalBase.toString();
        FileServer fileServer = FileServer.getFileServer();
        priorBaseDirectory = fileServer.getBaseDir();
        fileServer.setBasedir(originalBaseDirectory);
        PlanBackup backups = new PlanBackup(PlanBackupTest::plan, file -> {
            fileServer.setBaseForScript(file);
            return true;
        }, directory.resolve("fix-backups"),
                (tree, file) -> Files.writeString(file.toPath(), "snapshot"));

        File backup = backups.backup();
        try {
            fileServer.setBasedir(Files.createDirectories(directory.resolve("other-base")).toString());
            backups.restore(backup);
            assertEquals(originalBaseDirectory, fileServer.getBaseDir());
        } finally {
            backups.unpin(backup);
        }
    }

    @Test
    void keepsPinnedOverallBackupsAndDiscardsRoundFilesSeparately() throws Exception {
        Path backupDirectory = directory.resolve("backups");
        PlanBackup backups = new PlanBackup(PlanBackupTest::plan, file -> true, backupDirectory,
                (tree, file) -> Files.writeString(file.toPath(), "snapshot"));
        List<File> overall = new ArrayList<>();
        for (int i = 0; i < 11; i++) {
            overall.add(backups.backup());
        }
        File round = null;
        try {
            Path unrelated = Files.writeString(backupDirectory.resolve("other.jmx"), "keep");
            round = backups.roundBackup();

            assertTrue(overall.get(0).isFile());
            assertTrue(round.toPath().startsWith(backupDirectory.resolve("rounds")));
            backups.unpin(overall.get(0));

            assertFalse(overall.get(0).exists());
            assertTrue(round.exists());
            assertTrue(Files.exists(unrelated));
            backups.discard(round);
            assertFalse(round.exists());
        } finally {
            if (round != null) {
                backups.discard(round);
            }
            overall.forEach(backups::unpin);
        }
    }

    @Test
    void restoresSafetySnapshotWhenLoaderClearsPlanThenThrows() throws Exception {
        Path backupDirectory = directory.resolve("fix-backups");
        File requestedBackup = Files.writeString(directory.resolve("requested.jmx"), "requested").toFile();
        java.util.concurrent.atomic.AtomicReference<String> livePlan =
                new java.util.concurrent.atomic.AtomicReference<>("original plan");
        List<File> loadedFiles = new ArrayList<>();
        ElementLoader loader = new ElementLoader() {
            @Override
            public boolean load(File file) throws IllegalUserActionException {
                loadedFiles.add(file);
                if (file.equals(requestedBackup)) {
                    livePlan.set("");
                    throw new IllegalStateException("insertion failed");
                }
                livePlan.set(read(file));
                return true;
            }

            @Override
            public void validate(File file) {
            }

            private String read(File file) {
                try {
                    return Files.readString(file.toPath());
                } catch (java.io.IOException e) {
                    throw new IllegalStateException(e);
                }
            }
        };
        PlanBackup backups = new PlanBackup(PlanBackupTest::plan, loader, backupDirectory,
                (tree, file) -> Files.writeString(file.toPath(), "original plan"));

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> backups.restore(requestedBackup));

        assertTrue(failure.getMessage().contains("Could not restore"));
        assertEquals("original plan", livePlan.get());
        assertEquals(2, loadedFiles.size());
        assertEquals(requestedBackup, loadedFiles.get(0));
        assertTrue(loadedFiles.get(1).toPath().startsWith(backupDirectory.resolve("rounds")));
        try (var files = Files.list(backupDirectory.resolve("rounds"))) {
            assertEquals(0, files.count());
        }
    }

    @Test
    void savedFileHashDetectsExternalSaveWithoutChangingFile() throws Exception {
        Path savedPlan = Files.writeString(directory.resolve("saved.jmx"), "original plan");
        String originalHash = PlanBackup.sha256(savedPlan.toString());
        assertFalse(PlanBackup.savedFileChanged(savedPlan.toString(), originalHash));

        Files.writeString(savedPlan, "saved Make it pass changes");

        assertTrue(PlanBackup.savedFileChanged(savedPlan.toString(), originalHash));
        assertEquals("saved Make it pass changes", Files.readString(savedPlan));
    }

    @Test
    void treeHashIsStableAndChangesWithPlanProperties() {
        HashTree tree = plan();
        String originalHash = PlanBackup.treeHash(tree);

        assertEquals(originalHash, PlanBackup.treeHash(tree));

        Object plan = tree.list().iterator().next();
        DebugSampler sampler = (DebugSampler) tree.getTree(plan).list().iterator().next();
        sampler.setName("Changed sampler");

        assertNotEquals(originalHash, PlanBackup.treeHash(tree));
    }

    @Test
    void samePlanRequiresMatchingPathOrMatchingUnsavedRootName() {
        assertTrue(PlanBackup.samePlan("/plans/a.jmx", "A", "/plans/a.jmx", "Other"));
        assertFalse(PlanBackup.samePlan("/plans/a.jmx", "A", "/plans/b.jmx", "A"));
        assertTrue(PlanBackup.samePlan(null, "Unsaved", "", "Unsaved"));
        assertFalse(PlanBackup.samePlan(null, "Unsaved", null, "Another"));
    }

    private static HashTree plan() {
        HashTree tree = new ListedHashTree();
        tree.add(new TestPlan("Test Plan")).add(new DebugSampler());
        return tree;
    }
}

package org.qainsights.jmeter.ai.gui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import javax.swing.*;
import java.awt.event.ActionEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class AITest {

    @Test
    void testAIActionProperties() {
        AI aiAction = new AI();

        assertEquals("Open Feather Wand", aiAction.getValue(Action.NAME));
        assertEquals("ai", aiAction.getValue(Action.ACTION_COMMAND_KEY));
        assertEquals(FeatherWandToolbar.toggleKeyStroke(), aiAction.getValue(Action.ACCELERATOR_KEY));
        assertNotNull(aiAction.getValue(Action.SMALL_ICON));
    }

    @Test
    void testActionPerformed() {
        AI aiAction = new AI();
        ActionEvent event = new ActionEvent(this, ActionEvent.ACTION_PERFORMED, "ai");
        
        // This should run without throwing any exceptions
        assertDoesNotThrow(() -> aiAction.actionPerformed(event));
    }

    /** What the headless daemon does after it parameterizes a plan. It must not need a screen or a menu. */
    @Test
    void parameterizationIsReportedWithoutAScreen(@TempDir Path temp) throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        Path log = temp.resolve("headless.log");
        Process process = new ProcessBuilder(java, "-Djava.awt.headless=true", "-cp", classpath, AITest.class.getName())
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(process.waitFor(30, TimeUnit.SECONDS), "timed out");
            assertEquals(0, process.exitValue(), Files.readString(log));
        } finally {
            process.destroyForcibly();
        }
    }

    public static void main(String[] args) {
        ParameterDialogControls.parameterizationApplied();
    }
}

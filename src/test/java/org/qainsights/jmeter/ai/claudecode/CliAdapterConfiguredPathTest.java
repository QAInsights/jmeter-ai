package org.qainsights.jmeter.ai.claudecode;

import java.nio.file.Files;
import java.nio.file.Path;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The configured {@code jmeter.ai.terminal.<cli>.path} wins over the PATH lookup. */
class CliAdapterConfiguredPathTest {

    @TempDir
    Path tempDir;

    /** Exposes the protected resolver with a binary name that cannot exist on any PATH. */
    private static final class ProbeAdapter extends BaseCliAdapter {
        String resolve(String pathKey) {
            return findConfiguredOrOnPath("definitely-not-a-real-binary-xyz", pathKey);
        }

        @Override
        public String getName() {
            return "probe";
        }

        @Override
        public boolean detect() {
            return false;
        }
    }

    private void ensureProperties() throws Exception {
        if (JMeterUtils.getJMeterProperties() == null) {
            Path props = tempDir.resolve("user.properties");
            Files.writeString(props, "");
            JMeterUtils.loadJMeterProperties(props.toString());
        }
    }

    private static void removeProp(String key) {
        if (JMeterUtils.getJMeterProperties() != null) {
            JMeterUtils.getJMeterProperties().remove(key);
        }
    }

    @Test
    void should_useConfiguredPath_when_fileExists() throws Exception {
        ensureProperties();
        Path fakeBinary = tempDir.resolve("claude");
        Files.writeString(fakeBinary, "");
        try {
            JMeterUtils.setProperty(ClaudeCodeCliAdapter.PATH_KEY, fakeBinary.toString());
            ClaudeCodeCliAdapter adapter = new ClaudeCodeCliAdapter();

            assertTrue(adapter.detect());
            assertEquals(fakeBinary.toAbsolutePath().normalize().toString(),
                    Path.of(adapter.getBinaryPath()).toAbsolutePath().normalize().toString());
        } finally {
            removeProp(ClaudeCodeCliAdapter.PATH_KEY);
        }
    }

    @Test
    void should_fallBackToPathLookup_when_configuredPathIsMissing() throws Exception {
        ensureProperties();
        try {
            JMeterUtils.setProperty(ClaudeCodeCliAdapter.PATH_KEY,
                    tempDir.resolve("no-such-file").toString());
            // The PATH lookup for a nonexistent binary name finds nothing.
            assertNull(new ProbeAdapter().resolve(ClaudeCodeCliAdapter.PATH_KEY));
        } finally {
            removeProp(ClaudeCodeCliAdapter.PATH_KEY);
        }
    }

    @Test
    void should_usePathLookupOnly_when_pathKeyUnset() throws Exception {
        ensureProperties();
        removeProp(ClaudeCodeCliAdapter.PATH_KEY);
        assertNull(new ProbeAdapter().resolve(ClaudeCodeCliAdapter.PATH_KEY));
    }
}

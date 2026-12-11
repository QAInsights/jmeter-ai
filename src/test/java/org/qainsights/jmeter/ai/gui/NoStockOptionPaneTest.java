package org.qainsights.jmeter.ai.gui;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class NoStockOptionPaneTest {

    @Test
    void pluginUiDoesNotShowStockOptionPanes() throws IOException {
        Path sourceRoot = Path.of("src/main/java");
        List<String> violations = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(sourceRoot)) {
            var files = paths.filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".java"))
                    .iterator();
            while (files.hasNext()) {
                Path file = files.next();
                String relative = sourceRoot.relativize(file).toString().replace('\\', '/');
                if (relative.startsWith("org/qainsights/jmeter/ai/agent/dev/")
                        || relative.equals("org/qainsights/jmeter/ai/gui/ds/DsToast.java")) {
                    continue;
                }
                if (Files.readString(file).contains("JOptionPane.show")) {
                    violations.add(relative);
                }
            }
        }
        assertTrue(violations.isEmpty(), () -> "Unexpected JOptionPane.show calls: " + violations);
    }
}

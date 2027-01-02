package org.qainsights.jmeter.ai.gui;

import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FirstOpenWarmupTest {

    static boolean initialized;

    static final class Probe {
        static {
            initialized = true;
        }
    }

    /** When this fails, a class was renamed or removed: fix or drop its line in first-open-classes.list. */
    @Test
    void should_nameOnlyClassesThatExist_when_theyAreOurs() throws Exception {
        List<String> names = FirstOpenWarmup.classNames();
        List<String> missing = names.stream().filter(name -> name.startsWith("org.qainsights."))
                .filter(name -> FirstOpenWarmup.load(List.of(name), getClass().getClassLoader()) == 0).toList();
        assertEquals(List.of(), missing);
        assertFalse(names.isEmpty());
        assertEquals(names.size(), new HashSet<>(names).size(), "each class is listed once");
    }

    @Test
    void should_loadWithoutRunningStaticCode() {
        int loaded = FirstOpenWarmup.load(
                List.of("org.qainsights.NoSuchClass", getClass().getName() + "$Probe"), getClass().getClassLoader());
        assertEquals(1, loaded);
        assertFalse(initialized, "Swing code must not run off the interface thread");
    }

    @Test
    void should_finishQuietly_when_run() {
        assertDoesNotThrow(FirstOpenWarmup::run);
    }
}

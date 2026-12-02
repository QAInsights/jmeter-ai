package org.qainsights.jmeter.ai.agent.jmeter;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.apache.jmeter.engine.StandardJMeterEngine;
import org.apache.jmeter.gui.action.ActionNames;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OwnedGuiTestRunTest {
    private final AtomicReference<StandardJMeterEngine> current = new AtomicReference<>();
    private final StandardJMeterEngine owned = mock(StandardJMeterEngine.class);
    private final List<String> actions = new ArrayList<>();
    private final OwnedGuiTestRun run = new OwnedGuiTestRun(() -> true, () -> false, current::get, action -> {
        actions.add(action);
        if (ActionNames.ACTION_START.equals(action)) {
            current.set(owned);
        }
    });

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void cancellingDoesNotStopACompletedOrSupersededRun(boolean superseded) throws Exception {
        when(owned.isActive()).thenReturn(superseded);
        assertTrue(run.dispatch(ActionNames.ACTION_START));
        SwingUtilities.invokeAndWait(() -> {
            if (superseded) {
                var replacement = mock(StandardJMeterEngine.class);
                when(replacement.isActive()).thenReturn(true);
                current.set(replacement);
            }
            run.stopOwnedRun();
        });
        SwingUtilities.invokeAndWait(() -> assertEquals(List.of(ActionNames.ACTION_START), actions));
    }

    @Test
    void cancellingStopsTheActiveOwnedRunOnlyOnce() throws Exception {
        when(owned.isActive()).thenReturn(true);
        assertTrue(run.dispatch(ActionNames.ACTION_START));
        SwingUtilities.invokeAndWait(() -> {
            run.stopOwnedRun();
            run.stopOwnedRun();
        });
        SwingUtilities.invokeAndWait(() ->
                assertEquals(List.of(ActionNames.ACTION_START, ActionNames.ACTION_STOP), actions));
    }

    @Test
    void cancellationWhileStartingStillStopsTheOwnedRun() throws Exception {
        when(owned.isActive()).thenReturn(true);
        var holder = new AtomicReference<OwnedGuiTestRun>();
        holder.set(new OwnedGuiTestRun(() -> true, () -> false, current::get, action -> {
            actions.add(action);
            if (ActionNames.ACTION_START.equals(action)) {
                holder.get().stopOwnedRun();
                current.set(owned);
            }
        }));
        assertTrue(holder.get().dispatch(ActionNames.ACTION_START));
        SwingUtilities.invokeAndWait(() ->
                assertEquals(List.of(ActionNames.ACTION_START, ActionNames.ACTION_STOP), actions));
    }
}

package org.qainsights.jmeter.ai.agent.jmeter;

import java.awt.event.ActionEvent;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;
import org.apache.jmeter.engine.StandardJMeterEngine;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.action.ActionNames;
import org.apache.jmeter.gui.action.ActionRouter;
import org.apache.jmeter.gui.action.Start;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Tracks the exact local engine launched by one agent run. */
public final class OwnedGuiTestRun implements TestRunController {
    private static final Logger log = LoggerFactory.getLogger(OwnedGuiTestRun.class);

    private final BooleanSupplier guiAvailable;
    private final BooleanSupplier running;
    private final Supplier<StandardJMeterEngine> currentEngine;
    private final Consumer<String> dispatchNow;
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private StandardJMeterEngine ownedEngine;

    public static OwnedGuiTestRun live() {
        return new OwnedGuiTestRun(() -> GuiPackage.getInstance() != null,
                TestRunController.live()::isRunning, OwnedGuiTestRun::guiEngine,
                action -> ActionRouter.getInstance().doActionNow(
                        new ActionEvent(OwnedGuiTestRun.class, ActionEvent.ACTION_PERFORMED, action)));
    }

    OwnedGuiTestRun(BooleanSupplier guiAvailable, BooleanSupplier running,
                    Supplier<StandardJMeterEngine> currentEngine, Consumer<String> dispatchNow) {
        this.guiAvailable = guiAvailable;
        this.running = running;
        this.currentEngine = currentEngine;
        this.dispatchNow = dispatchNow;
    }

    @Override
    public boolean dispatch(String actionName) {
        if (cancelled.get() || !guiAvailable.getAsBoolean()) {
            return false;
        }
        SwingUtilities.invokeLater(() -> {
            if (cancelled.get()) {
                return;
            }
            if (!ActionNames.ACTION_START.equals(actionName)) {
                dispatchNow.accept(actionName);
                return;
            }
            var before = currentEngine.get();
            if (before != null && before.isActive()) {
                return;
            }
            dispatchNow.accept(actionName);
            var after = currentEngine.get();
            if (after != before) {
                ownedEngine = after;
            }
            if (cancelled.get()) {
                stopIfStillOwned();
            }
        });
        return true;
    }

    @Override
    public boolean isRunning() {
        return running.getAsBoolean();
    }

    @Override
    public void stopOwnedRun() {
        cancelled.set(true);
        SwingUtilities.invokeLater(this::stopIfStillOwned);
    }

    private void stopIfStillOwned() {
        var engine = ownedEngine;
        ownedEngine = null;
        if (engine != null && engine == currentEngine.get() && engine.isActive()) {
            dispatchNow.accept(ActionNames.ACTION_STOP);
        }
    }

    private static StandardJMeterEngine guiEngine() {
        // JMeter 5.6 has no public accessor for the local Start action's engine.
        // The global engine can also point at a private validation run.
        try {
            var start = ActionRouter.getInstance().getAction(ActionNames.ACTION_START, Start.class);
            if (start == null) {
                log.warn("Cannot track the local JMeter engine: the Start action is unavailable.");
                return null;
            }
            var engine = Start.class.getDeclaredField("engine");
            if (!engine.trySetAccessible()) {
                log.warn("Cannot track the local JMeter engine: the Start action's engine field is inaccessible.");
                return null;
            }
            return (StandardJMeterEngine) engine.get(start);
        } catch (ReflectiveOperationException | RuntimeException e) {
            log.warn("Cannot track the local JMeter engine.", e);
            return null;
        }
    }
}

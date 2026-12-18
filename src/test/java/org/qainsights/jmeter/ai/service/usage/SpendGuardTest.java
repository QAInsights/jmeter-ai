package org.qainsights.jmeter.ai.service.usage;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.service.usage.SpendGuard.Level;
import org.qainsights.jmeter.ai.service.usage.SpendGuard.Scope;

import static org.junit.jupiter.api.Assertions.*;

/** Unit tests for {@link SpendGuard}: thresholds, the continue choice and reset. */
class SpendGuardTest {

    private static final String PRICED = "openai:gpt-5.1";

    @TempDir
    Path dir;

    private SpendLedger ledger;
    private SpendGuard guard;

    @BeforeEach
    void setUp() {
        ledger = new SpendLedger(dir.resolve("spend.json"), () -> LocalDate.of(2026, 3, 30));
        guard = new SpendGuard(ledger);
    }

    /** Spends $1.25 per unit. */
    private void spend(int units) {
        ledger.record(PRICED, units * 1_000_000L, 0);
    }

    @Test
    void noLimitsNeverWarnOrBlock() {
        spend(100);
        SpendGuard.Verdict verdict = guard.evaluate(0, 0, 0);
        assertEquals(Level.OK, verdict.level());
        assertNull(verdict.scope());
    }

    @Test
    void warnsAtEightyPercentAndBlocksAtTheLimit() {
        spend(3);
        assertEquals(Level.OK, guard.evaluate(0, 6.00, 0).level());
        spend(1);
        assertEquals(Level.WARN, guard.evaluate(0, 6.00, 0).level());
        spend(1);
        SpendGuard.Verdict verdict = guard.evaluate(0, 6.25, 0);
        assertEquals(Level.BLOCK, verdict.level());
        assertEquals(Scope.DAY, verdict.scope());
        assertEquals("$6.25 of the $6.25 limit for today", verdict.describe());
    }

    @Test
    void reportsTheLimitClosestToBeingReached() {
        spend(4);
        SpendGuard.Verdict verdict = guard.evaluate(100, 50, 5.50);
        assertEquals(Scope.MONTH, verdict.scope());
        assertEquals(Level.WARN, verdict.level());
        ledger.resetConversation();
        assertEquals(Scope.DAY, guard.evaluate(1, 10, 100).scope());
    }

    @Test
    void permitAsksOnceAndContinueLastsUntilReset() {
        AtomicInteger asked = new AtomicInteger();
        SpendGuard limited = new SpendGuard(ledger) {
            @Override
            public Verdict evaluate() {
                return evaluate(1.00, 0, 0);
            }
        };
        assertTrue(limited.permit());
        spend(1);
        assertTrue(limited.isBlocked());
        assertFalse(limited.permit(), "no prompter refuses the call");

        limited.setPrompter(verdict -> {
            asked.incrementAndGet();
            return false;
        });
        assertFalse(limited.permit());
        limited.setPrompter(verdict -> {
            asked.incrementAndGet();
            return true;
        });
        assertTrue(limited.permit());
        assertTrue(limited.permit());
        assertEquals(2, asked.get());
        assertTrue(limited.continuingPastLimit());
        assertFalse(limited.isBlocked());

        ledger.resetConversation();
        limited.reset();
        spend(1);
        assertTrue(limited.isBlocked(), "a new conversation blocks again at its limit");
    }

    @Test
    void warningIsTakenOncePerLimit() {
        SpendGuard limited = new SpendGuard(ledger) {
            @Override
            public Verdict evaluate() {
                return evaluate(0, 1.50, 0);
            }
        };
        assertNull(limited.takeWarning());
        spend(1);
        assertNotNull(limited.takeWarning());
        assertNull(limited.takeWarning());
        limited.reset();
        assertNotNull(limited.takeWarning());
    }

    @Test
    void reportListsTotalsAndModels() {
        spend(1);
        String report = guard.report();
        assertTrue(report.contains("- Today: $1.25 (no limit)"), report);
        assertTrue(report.contains("`openai:gpt-5.1`: $1.25"), report);
    }

    @Test
    void usdShowsSubCentAmounts() {
        assertEquals("$0.0042", SpendGuard.usd(0.0042));
        assertEquals("$1.50", SpendGuard.usd(1.5));
        assertEquals("$0.00", SpendGuard.usd(0));
    }

    @Test
    void descriptionShowsSubCentAmounts() {
        SpendGuard.Verdict verdict = new SpendGuard.Verdict(Level.WARN, Scope.DAY, 0.0035, 0.0038);
        assertEquals("$0.0035 of the $0.0038 limit for today", verdict.describe());
    }
}

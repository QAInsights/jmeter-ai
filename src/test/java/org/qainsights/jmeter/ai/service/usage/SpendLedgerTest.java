package org.qainsights.jmeter.ai.service.usage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/** Unit tests for {@link SpendLedger}: pricing, persistence, period totals and reset. */
class SpendLedgerTest {

    // gpt-5.1: $1.25/Mtok in, $10/Mtok out in the vendored catalog
    private static final String PRICED = "openai:gpt-5.1";

    @TempDir
    Path dir;

    private final AtomicReference<LocalDate> today = new AtomicReference<>(LocalDate.of(2026, 3, 30));

    private SpendLedger ledger() {
        return new SpendLedger(dir.resolve("spend.json"), today::get);
    }

    @Test
    void recordsPricedCallInEveryTotal() {
        SpendLedger ledger = ledger();
        assertEquals(2.25, ledger.record(PRICED, 1_000_000, 100_000).getAsDouble(), 0.0001);
        assertEquals(2.25, ledger.conversationUsd(), 0.0001);
        assertEquals(2.25, ledger.todayUsd(), 0.0001);
        assertEquals(2.25, ledger.monthUsd(), 0.0001);
    }

    @Test
    void unpricedAndLocalModelsAddNoCost() {
        SpendLedger ledger = ledger();
        assertTrue(ledger.record("ollama:llama3", 1000, 1000).isEmpty());
        assertTrue(ledger.record("codex:gpt-5.1", 1000, 1000).isEmpty());
        assertEquals(0, ledger.todayUsd(), 0.0001);
        assertEquals(2, ledger.unpricedCalls());
        assertFalse(Files.exists(dir.resolve("spend.json")));
    }

    @Test
    void dayAndMonthTotalsSurviveARestartButConversationDoesNot() {
        ledger().record(PRICED, 1_000_000, 0);
        SpendLedger reopened = ledger();
        assertEquals(1.25, reopened.todayUsd(), 0.0001);
        assertEquals(1.25, reopened.monthUsd(), 0.0001);
        assertEquals(0, reopened.conversationUsd(), 0.0001);
    }

    @Test
    void newDayResetsTodayAndNewMonthResetsMonth() {
        SpendLedger ledger = ledger();
        ledger.record(PRICED, 1_000_000, 0);
        today.set(LocalDate.of(2026, 3, 31));
        ledger.record(PRICED, 2_000_000, 0);
        assertEquals(2.50, ledger.todayUsd(), 0.0001);
        assertEquals(3.75, ledger.monthUsd(), 0.0001);
        today.set(LocalDate.of(2026, 4, 1));
        assertEquals(0, ledger.todayUsd(), 0.0001);
        assertEquals(0, ledger.monthUsd(), 0.0001);
    }

    @Test
    void resetConversationKeepsPeriodTotals() {
        SpendLedger ledger = ledger();
        ledger.record(PRICED, 1_000_000, 0);
        ledger.resetConversation();
        assertEquals(0, ledger.conversationUsd(), 0.0001);
        assertEquals(1.25, ledger.todayUsd(), 0.0001);
    }

    @Test
    void monthByModelListsHighestSpendFirst() {
        SpendLedger ledger = ledger();
        ledger.record(PRICED, 1_000_000, 0);
        ledger.record("openai:gpt-4o", 4_000_000, 0);
        assertEquals(List.of("openai:gpt-4o", PRICED), List.copyOf(ledger.monthByModel().keySet()));
    }

    @Test
    void twoInstancesSharingTheFileKeepEachOthersSpend() {
        SpendLedger first = ledger();
        SpendLedger second = ledger();
        first.record(PRICED, 1_000_000, 0);
        second.record(PRICED, 1_000_000, 0);
        first.record(PRICED, 1_000_000, 0);
        assertEquals(3.75, first.todayUsd(), 0.0001);
        assertEquals(3.75, second.todayUsd(), 0.0001);
        assertEquals(2.50, first.conversationUsd(), 0.0001);
    }

    @Test
    void corruptFileIsTreatedAsEmpty() throws Exception {
        Files.writeString(dir.resolve("spend.json"), "{not json");
        SpendLedger ledger = ledger();
        assertEquals(0, ledger.todayUsd(), 0.0001);
        ledger.record(PRICED, 1_000_000, 0);
        assertEquals(1.25, ledger().todayUsd(), 0.0001);
    }

    @Test
    void concurrentRecordsAreAllCounted() throws Exception {
        SpendLedger ledger = ledger();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        for (int i = 0; i < 200; i++) {
            pool.submit(() -> ledger.record(PRICED, 1_000_000, 0));
        }
        pool.shutdown();
        assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS));
        assertEquals(250.0, ledger.todayUsd(), 0.001);
        assertEquals(250.0, ledger().todayUsd(), 0.001);
    }

    @Test
    void agentTurnsArePricedOnlyInsideARun() throws Exception {
        double before = SpendLedger.getInstance().conversationUsd();
        SpendLedger.recordRunTurn(1_000_000, 0);
        assertEquals(before, SpendLedger.getInstance().conversationUsd(), 0.0001);
        try (AutoCloseable run = SpendLedger.pricingRunAs(PRICED)) {
            SpendLedger.recordRunTurn(1_000_000, 0);
        }
        SpendLedger.recordRunTurn(1_000_000, 0);
        assertEquals(before + 1.25, SpendLedger.getInstance().conversationUsd(), 0.0001);
    }

    @Test
    void usageStatsFeedsTheLedgerAndResetsItsConversation() {
        SpendLedger ledger = ledger();
        UsageStats stats = new UsageStats(ledger);
        stats.record(PRICED, 1_000_000, 0);
        assertEquals(1.25, stats.snapshot().costUsd(), 0.0001);
        assertEquals(1.25, ledger.conversationUsd(), 0.0001);
        stats.reset();
        assertEquals(0, ledger.conversationUsd(), 0.0001);
        assertEquals(1.25, ledger.todayUsd(), 0.0001);
    }
}
